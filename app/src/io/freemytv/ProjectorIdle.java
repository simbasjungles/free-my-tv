package io.freemytv;

import android.content.Context;
import android.os.Build;

import java.io.IOException;

/**
 * Projector lamp protection. Android's screen timeout turns off the display and lamp without powering the projector
 * down; the system wakes it immediately on the next remote key.
 */
final class ProjectorIdle {
    private ProjectorIdle() {}

    static boolean available(Context c) {
        String text = (Build.MANUFACTURER + " " + Build.BRAND + " " + Build.MODEL + " "
                + Build.DEVICE + " " + Build.PRODUCT).toLowerCase(java.util.Locale.ROOT);
        for (String word : new String[] {"projector", "hy300", "hy320", "wanbo", "xgimi", "formovie",
                "fengmi", "jmgo", "nebula", "h713", "txhd2", "t950s"}) {
            if (text.contains(word)) return true;
        }
        return false;
    }

    static void apply(Context context) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try (Adb adb = Adb.connect(app, 10_000, null)) {
                int minutes = Prefs.projectorIdleMinutes();
                if (minutes == 0) {
                    int previous = Prefs.projectorIdlePreviousTimeout();
                    if (previous > 0) adb.shell("settings put system screen_off_timeout " + previous);
                    Prefs.setProjectorIdlePreviousTimeout(0);
                    return;
                }
                int current = parse(adb.shell("settings get system screen_off_timeout"));
                if (current > 0 && Prefs.projectorIdlePreviousTimeout() == 0) {
                    Prefs.setProjectorIdlePreviousTimeout(current);
                }
                adb.shell("settings put system screen_off_timeout " + (minutes * 60_000L));
            } catch (IOException ignored) {
                // The setting remains unchanged when ADB is unavailable.
            }
        }, "projector-idle").start();
    }

    private static int parse(String value) {
        try {
            int n = Integer.parseInt(value.trim());
            return n > 0 ? n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
