package io.freemytv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * A remote button set to Sleep Timer was pressed (RemoteKeys, #401). The key service's process (:keys) only sends this:
 * the timer, its settings and the pill's are :home's, and SharedPreferences written from another process would put back
 * the settings that process read when it started. Not exported.
 */
public class SleepKey extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        try {
            SleepTimer.next(context.getApplicationContext());
        } catch (RuntimeException e) {   // never a crash here: :home's watchdog counts it as the home screen's
            AppLog.w("Sleep timer button: " + e);
        }
    }
}
