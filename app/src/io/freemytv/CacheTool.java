package io.freemytv;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;

import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Clears one app's cache, as the TV's App info does. Not run by the app: AppActions starts it through the TV's own ADB
 * (`CLASSPATH=<this apk> app_process /system/bin io.freemytv.CacheTool <package>`), because the call needs
 * DELETE_CACHE_FILES, which the shell has and the app doesn't, and Android 8 to 13 have no shell command for one app
 * (`pm clear --cache-only` came with 14). It has no Context and touches nothing else of the app.
 *
 * Output: `cache|ok`, or `cache|failed` (also when the package manager never answers).
 */
public final class CacheTool {
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][\\w.]*");
    private static final String OBSERVER = "android.content.pm.IPackageDataObserver";

    public static void main(String[] args) {
        boolean ok = false;
        try {
            if (args.length == 1 && PACKAGE.matcher(args[0]).matches()) ok = clear(args[0]);
        } catch (Throwable e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            System.out.println("cache|error " + c.getClass().getSimpleName());
        }
        System.out.println(ok ? "cache|ok" : "cache|failed");
        System.exit(ok ? 0 : 1);
    }

    private static boolean clear(String pkg) throws Exception {
        IBinder service = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                .invoke(null, "package");
        Object pm = Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", IBinder.class)
                .invoke(null, service);
        // The answer comes back as IPackageDataObserver.onRemoveCompleted(String, boolean): a one-way call this
        // Binder reads by hand (the interface itself is hidden).
        final CountDownLatch done = new CountDownLatch(1);
        final boolean[] result = new boolean[1];
        Binder answer = new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                if (code != IBinder.FIRST_CALL_TRANSACTION) return false;
                data.enforceInterface(OBSERVER);
                data.readString();
                result[0] = data.readInt() != 0;
                done.countDown();
                return true;
            }
        };
        answer.attachInterface(null, OBSERVER);   // asInterface reads the descriptor (and, finding no local owner, wraps it)
        Class<?> observerClass = Class.forName(OBSERVER);
        Object observer = Class.forName(OBSERVER + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, answer);
        // From the public interface: pm is IPackageManager.Stub.Proxy, a private class, whose own Method
        // isn't accessible from here on every runtime.
        Method delete = Class.forName("android.content.pm.IPackageManager")
                .getMethod("deleteApplicationCacheFiles", String.class, observerClass);
        delete.invoke(pm, pkg, observer);
        return done.await(15, TimeUnit.SECONDS) && result[0];
    }
}
