package io.freemytv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.view.KeyEvent;
import android.widget.Toast;

import java.lang.reflect.Proxy;

/**
 * The remote's keys on CVTE boards (issue #581). The firmware's hotkey module calls the global key listeners before
 * its own rules, and a listener that answers "handled" keeps the rules from running. The listener is the TV API's
 * own (TV_API_SERVICE), used as an input channel only: Free My TV decides what each key does.
 *
 * Every key of the remote on this channel is a shortcut, in any screen. A key with no app set shows a toast; a key
 * whose app is not installed shows a toast too. Both are consumed, so the firmware does not run its own rule (the
 * CVTE store) for them.
 */
final class CvteKeyChannel {
    private static final String TAG = "FreeMyTV";
    private static final String LISTENER = "com.cvte.tv.api.aidl.INotifyGlobalKeyListener";
    private static final String ACTION = "com.cvte.tv.api.TV_API_SERVICE", PACKAGE = "com.cvte.tv.api.impl";
    private static final int TRANSACTION_HANDLE_KEY_EVENT = 1;

    private static ServiceConnection connection;
    private static Context appContext;
    /** The scan code of the key-down we consumed, so its key-up and repeats are consumed too. */
    private static int consumedScan;

    private CvteKeyChannel() {}

    /** Registers the listener once per process. Does nothing on boards that are not CVTE. */
    static synchronized void start(Context c) {
        if (!RemoteKeys.CVTE || connection != null) return;
        appContext = c.getApplicationContext();
        connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                try {
                    Class<?> stub = Class.forName("com.cvte.tv.api.aidl.ITvApiManager$Stub");
                    final Object manager = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
                    final Binder self = new Binder() {
                        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                                throws RemoteException {
                            if (code == INTERFACE_TRANSACTION) {
                                reply.writeString(LISTENER);
                                return true;
                            }
                            if (code == TRANSACTION_HANDLE_KEY_EVENT) {
                                data.enforceInterface(LISTENER);
                                KeyEvent e = data.readInt() != 0 ? KeyEvent.CREATOR.createFromParcel(data) : null;
                                boolean handled = e != null && handle(e);
                                reply.writeNoException();
                                reply.writeInt(handled ? 1 : 0);
                                return true;
                            }
                            return super.onTransact(code, data, reply, flags);
                        }
                    };
                    Class<?> iface = Class.forName(LISTENER);
                    Object listener = Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface},
                            (proxy, method, args) -> method.getName().equals("asBinder") ? self : null);
                    manager.getClass().getMethod("addGlobalKeyListener", iface).invoke(manager, listener);
                } catch (Throwable t) {
                    android.util.Log.w(TAG, "key channel unavailable: " + t);
                }
            }

            @Override public void onServiceDisconnected(ComponentName name) {
                android.util.Log.w(TAG, "key channel: TV API disconnected");
            }
        };
        try {
            c.bindService(new Intent(ACTION).setPackage(PACKAGE), connection, Context.BIND_AUTO_CREATE);
        } catch (Throwable t) {
            android.util.Log.w(TAG, "key channel bind failed: " + t);
        }
    }

    /** True when the key is ours and was consumed here. Called on the binder thread. */
    private static boolean handle(KeyEvent e) {
        int scan = e.getScanCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (!down) {
            boolean mine = scan == consumedScan && consumedScan != 0;
            if (mine) consumedScan = 0;   // the key-up ends the press
            return mine;
        }
        if (e.getRepeatCount() > 0) return scan == consumedScan && consumedScan != 0;
        int key = CvteRemote.keyFor(scan);
        if (key == 0 || appContext == null || !HomeMode.FREE.equals(HomeMode.state(appContext).optString("mode"))) {
            return false;
        }
        String target = Prefs.keyApp(key);
        if (Prefs.CVTE_CURSOR.equals(target)) return false;   // the firmware's own pointer
        consumedScan = scan;
        act(target);
        return true;
    }

    /** Does what the user chose for the key: an app, one of Free My TV's functions, or a TV function. */
    private static void act(String target) {
        if (target.isEmpty()) {
            toastNoApp();
            return;
        }
        switch (target) {
            case Prefs.CVTE_INPUTS:
                appContext.startActivity(new Intent(appContext, HomeActivity.class)
                        .putExtra(HomeActivity.EXTRA_INPUTS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            case Prefs.CVTE_TV_INPUTS:
                startComponent("com.cvte.tv.globalui", "com.cvte.tv.globalui.InputSourceActivity", Ui.tr("TV inputs"));
                return;
            case Prefs.CVTE_SCREENSHOT:
                appContext.startService(new Intent(appContext, RemoteKeyService.class)
                        .setAction(RemoteKeyService.SCREENSHOT));
                return;
            case Prefs.CVTE_RECORD:
                if (ScreenRecordService.recording) {
                    appContext.startService(new Intent(appContext, ScreenRecordService.class)
                            .setAction(ScreenRecordService.ACTION_STOP));
                } else {
                    appContext.startActivity(new Intent(appContext, RecordConsentActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                return;
            case Prefs.CVTE_TV_SETTINGS:
                startComponent("com.cvte.tv.setting", "com.cvte.tv.setting.TvSettingActivity", Ui.tr("TV settings"));
                return;
            default:
                launchApp(target);
        }
    }

    private static void startComponent(String pkg, String cls, String name) {
        try {
            appContext.startActivity(new Intent().setComponent(new ComponentName(pkg, cls))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ex) {
            toastCouldNotOpen(name);
        }
    }

    private static void launchApp(String pkg) {
        Intent intent = launchIntent(appContext.getPackageManager(), pkg);
        if (intent == null) {
            toastNotInstalled();
            return;
        }
        try {
            appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ex) {
            toastNotInstalled();
        }
    }

    /** TV apps often have only the leanback entry point (as RemoteKeys does). */
    private static Intent launchIntent(PackageManager pm, String pkg) {
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        return intent != null ? intent : pm.getLaunchIntentForPackage(pkg);
    }

    private static void toastCouldNotOpen(String name) {
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(appContext, Ui.trf("Couldn't open {app}.", "app", name), Toast.LENGTH_SHORT).show());
    }

    private static void toastNoApp() {
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(appContext, Ui.tr("No app set for this button"), Toast.LENGTH_SHORT).show());
    }

    private static void toastNotInstalled() {
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(appContext, Ui.tr("App not installed"), Toast.LENGTH_SHORT).show());
    }
}
