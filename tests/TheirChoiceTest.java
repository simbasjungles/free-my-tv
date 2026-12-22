package io.freemytv;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class TheirChoiceTest {
    private static final String OURS = "io.freemytv";
    private static int assertions;

    private static Set<String> set(String... pkgs) { return new HashSet<>(Arrays.asList(pkgs)); }
    private static List<String> savers(String setting) { return Arrays.asList(setting.trim().split(",")); }
    private static void same(Object got, Object expected, String what) {
        assertions++;
        if (got == null ? expected != null : !got.equals(expected)) {
            throw new AssertionError(what + ": expected " + expected + ", got " + got);
        }
    }

    public static void main(String[] args) {
        // What `pm list packages -3 -e` answered, minus what the mode turns off.
        Set<String> theirs = set(OURS, "com.omarchytv.home", "com.example.dream");

        same(TheirChoice.home("com.omarchytv.home", OURS, theirs), "com.omarchytv.home", "a launcher they installed");
        same(TheirChoice.home(OURS, OURS, theirs), null, "ours");
        same(TheirChoice.home("com.google.android.apps.tv.launcherx", OURS, theirs), null, "the TV's own (a system app)");
        same(TheirChoice.home("com.google.android.tvlauncher", OURS, theirs), null, "the TV's own, back after an update");
        same(TheirChoice.home("", OURS, theirs), null, "no holder (the chooser on Android 8 and 9)");
        same(TheirChoice.home(null, OURS, theirs), null, "no answer");
        same(TheirChoice.home("com.omarchytv.home;com.google.android.tvlauncher", OURS, theirs), null, "two holders");
        // Turned off, or one the switch turns off (the recorded home, installed in /data): not in the set.
        same(TheirChoice.home("com.vendor.home", OURS, theirs), null, "a launcher the mode turns off");
        same(TheirChoice.home("com.omarchytv.home", OURS, set()), null, "the list didn't come");

        same(TheirChoice.saver(savers("com.example.dream/.Dream"), OURS, theirs), "com.example.dream", "a screensaver they installed");
        same(TheirChoice.saver(savers("io.freemytv/io.freemytv.Screensaver"), OURS, theirs), null, "ours");
        same(TheirChoice.saver(savers("io.freemytv/io.freemytv.ScreensaverAlone"), OURS, theirs), null, "ours, the other one");
        same(TheirChoice.saver(savers("com.google.android.backdrop/.Backdrop"), OURS, theirs), null, "the TV's own");
        same(TheirChoice.saver(savers("com.google.android.backdrop/.Backdrop,com.example.dream/.Dream"), OURS, theirs),
                "com.example.dream", "theirs among several");
        same(TheirChoice.saver(savers("null"), OURS, theirs), null, "the setting was never written");
        same(TheirChoice.saver(savers(""), OURS, theirs), null, "an empty setting");
        same(TheirChoice.saver(savers("com.example.dream"), OURS, theirs), "com.example.dream", "a bare package name");
        same(TheirChoice.saver(savers("com.example.dream/.Dream"), OURS, set()), null, "the list didn't come");

        System.out.println("TheirChoice: " + assertions + " checks passed.");
    }
}
