package io.freemytv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.view.KeyEvent;

import java.lang.reflect.Proxy;

/**
 * The remote's keys on CVTE boards (issue #581). The firmware's hotkey module calls the global key listeners before
 * its own rules, and a listener that answers "handled" keeps the rules from running. The listener is the TV API's own
 * (TV_API_SERVICE), used as an input channel only. It lives in the key service's process (:keys), which stays alive
 * while Free My TV mode is on, and each key is acted on there, in any screen. Keys the user has set to the firmware's
 * pointer keep going to the firmware.
 */
final class CvteKeyChannel {
    private static final String TAG = "FreeMyTV";
    private static final String LISTENER = "com.cvte.tv.api.aidl.INotifyGlobalKeyListener";
    private static final String ACTION = "com.cvte.tv.api.TV_API_SERVICE", PACKAGE = "com.cvte.tv.api.impl";
    private static final int TRANSACTION_HANDLE_KEY_EVENT = 1;
    private static final long RETRY_MS = 3000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static RemoteKeyService service;
    private static ServiceConnection connection;
    private static int attempts;
    private static final int MAX_ATTEMPTS = 5;
    /** The scan code of the key-down we consumed, so its key-up and repeats are consumed too. */
    private static volatile int consumedScan;

    private CvteKeyChannel() {}

    /** Registers the listener from the key service. Does nothing on boards that are not CVTE. */
    static synchronized void start(RemoteKeyService s) {
        if (!RemoteKeys.CVTE) return;
        service = s;   // always the live instance, even when a binding exists
        if (connection == null) {
            attempts = 0;
            connect();
        }
    }

    /** Free My TV's key service is going away (Original, or the service disabled): release the TV API. */
    static synchronized void stop() {
        if (connection != null && service != null) {
            try {
                service.unbindService(connection);
            } catch (Throwable ignored) {
                // already unbound
            }
        }
        connection = null;
        service = null;
    }

    private static synchronized void connect() {
        final ServiceConnection[] self = new ServiceConnection[1];
        self[0] = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                try {
                    Class<?> stub = Class.forName("com.cvte.tv.api.aidl.ITvApiManager$Stub");
                    final Object manager = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
                    final Binder listenerBinder = new Binder() {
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
                            (proxy, method, args) -> method.getName().equals("asBinder") ? listenerBinder : null);
                    manager.getClass().getMethod("addGlobalKeyListener", iface).invoke(manager, listener);
                } catch (Throwable t) {
                    Log.w(TAG, "key channel: could not register with the TV API: " + t);
                    retry();
                }
            }

            @Override public void onServiceDisconnected(ComponentName name) {
                Log.w(TAG, "key channel: TV API disconnected; reconnecting");
                retry();
            }
        };
        connection = self[0];
        try {
            if (!service.bindService(new Intent(ACTION).setPackage(PACKAGE), connection, Context.BIND_AUTO_CREATE)) {
                retry();
            }
        } catch (Throwable t) {
            Log.w(TAG, "key channel: bind failed: " + t);
            retry();
        }
    }

    /** Drops the failed binding and tries again later; the key service keeps running meanwhile. */
    private static synchronized void retry() {
        if (connection != null) {
            try {
                service.unbindService(connection);
            } catch (Throwable ignored) {
                // never bound, or already gone
            }
            connection = null;
        }
        if (++attempts > MAX_ATTEMPTS) {
            Log.w(TAG, "key channel: giving up after " + MAX_ATTEMPTS + " attempts; the firmware keeps the keys");
            return;
        }
        MAIN.postDelayed(() -> {
            synchronized (CvteKeyChannel.class) {
                if (connection == null && service != null) connect();
            }
        }, RETRY_MS);
    }

    /** True when the key is ours and was consumed here. Called on a binder thread. */
    private static boolean handle(KeyEvent e) {
        int scan = e.getScanCode();
        if (e.getAction() == KeyEvent.ACTION_UP) {
            boolean mine = scan == consumedScan && consumedScan != 0;
            if (mine) consumedScan = 0;   // the key-up ends the press we took
            return mine;
        }
        if (e.getRepeatCount() > 0) return scan == consumedScan && consumedScan != 0;
        int key = CvteRemote.keyFor(scan);
        if (key == 0 || service == null || !service.inFreeMode()) return false;
        if (Prefs.CVTE_CURSOR.equals(Prefs.keyApp(key))) return false;   // the firmware's own pointer
        consumedScan = scan;
        if (!service.perform(key)) {
            consumedScan = 0;   // could not act: give the key back to the firmware
            return false;
        }
        return true;
    }
}
