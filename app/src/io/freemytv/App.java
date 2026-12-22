package io.freemytv;

import android.app.Application;
import android.content.ComponentName;
import android.content.pm.PackageManager;

/** Gives Prefs a context in every process. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Prefs.init(this);
        Place.init(this);
        fireHome();
        // The home screen's fonts (seven of them, read from the APK) load while Android is still bringing its window
        // up; HomeActivity's own Ui.init waits for them if they aren't done yet.
        if (Trakt.inHome()) new Thread(() -> Ui.init(this), "fonts").start();
    }

    /**
     * FireHomeActivity answers HOME on Fire TV, so it's turned on there. Everywhere else the manifest keeps it off and
     * nothing is written: with it on, the app would have two home screens and Android could be left without a default
     * one (a ZTE Google TV box stayed on FallbackHome, #467). Only a copy turned on by an earlier build goes off again.
     */
    private void fireHome() {
        try {
            ComponentName fire = new ComponentName(this, FireHomeActivity.class);
            PackageManager pm = getPackageManager();
            boolean on = pm.getComponentEnabledSetting(fire) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            if (on == HomeMode.AMAZON) return;
            pm.setComponentEnabledSetting(fire, HomeMode.AMAZON ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        } catch (RuntimeException e) {   // never a reason for a process not to start
            AppLog.w("Fire TV home screen: " + e);
        }
    }
}
