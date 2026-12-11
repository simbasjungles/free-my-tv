package io.freemytv;

import android.content.Context;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Projector lamp protection. Android's screen timeout turns off the display and lamp without powering the projector
 * down; the system wakes it immediately on the next remote key.
 */
final class ProjectorIdle {
    private ProjectorIdle() {}
    static final String ACTION = HomeMode.PKG + ".PROJECTOR_IDLE";
    private static final int CHECK_MS = 5_000;
    private static final Pattern LAST_ACTIVITY = Pattern.compile("mLastUserActivityTime=(\\d+)");
    private static final Pattern FOREGROUND = Pattern.compile("mResumedActivity:.*\\s([A-Za-z0-9_.]+)/");

    static boolean available(Context c) {
        String text = (Build.MANUFACTURER + " " + Build.BRAND + " " + Build.MODEL + " "
                + Build.DEVICE + " " + Build.PRODUCT).toLowerCase(java.util.Locale.ROOT);
        for (String word : new String[] {"projector", "hy300", "hy320", "wanbo", "xgimi", "formovie",
                "fengmi", "jmgo", "nebula", "h713", "txhd2", "t950s"}) {
            if (text.contains(word)) return true;
        }
        return false;
    }

    static String label(int value) {
        return value == 0 ? Ui.tr("Off") : value == -30 ? Ui.tr("30 seconds") : SleepTimer.duration(value);
    }

    static void apply(Context context) {
        Context app = context.getApplicationContext();
        if (!available(app)) return;
        if (Prefs.projectorIdleMinutes() == 0) {
            cancel(app);
            return;
        }
        schedule(app, CHECK_MS);
    }

    /** Disabled until the HY320 exposes a lamp-only command; KEYCODE_SLEEP also stops the projector fan. */
    static void disable(Context context) {
        Prefs.setProjectorIdleMinutes(0);
        cancel(context.getApplicationContext());
    }

    private static PendingIntent alarm(Context c, int flags) {
        Intent i = new Intent(ACTION).setClass(c, HomeReceiver.class);
        return PendingIntent.getBroadcast(c, 3, i, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void schedule(Context c, long delay) {
        AlarmManager manager = c.getSystemService(AlarmManager.class);
        PendingIntent pending = alarm(c, 0);
        long at = SystemClock.elapsedRealtime() + Math.max(1_000, delay);
        try {
            manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
        } catch (SecurityException e) {
            manager.setWindow(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, 60_000, pending);
        }
    }

    private static void cancel(Context c) {
        PendingIntent old = alarm(c, PendingIntent.FLAG_NO_CREATE);
        if (old != null) {
            c.getSystemService(AlarmManager.class).cancel(old);
            old.cancel();
        }
    }

    static void fire(Context context) {
        Context app = context.getApplicationContext();
        disable(app);
        AppLog.w("Projector display: lamp-only control unavailable; timer disabled");
    }
}
