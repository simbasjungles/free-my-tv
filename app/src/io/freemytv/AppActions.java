package io.freemytv;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Force stop, clear cache and clear data for one app, from the app menu (holding OK in All Apps, or on the shelf when
 * Home Settings says so). Through the TV's own ADB, so only where it is allowed (Free My TV mode). Each runs off the UI
 * thread and returns the text of a toast.
 */
final class AppActions {
    private AppActions() {}

    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][\\w.]*");

    /** `pm clear --cache-only` came with Android 14; before it, CacheTool makes the same call as the shell. */
    static final int CACHE_SDK = 34;

    /** Force stop and clear cache: what Recent Apps may close (never the TV's own pieces), and never ourselves. */
    static boolean mayStop(Context c, String pkg) {
        return pkg != null && Capabilities.adb(c) && PACKAGE.matcher(pkg).matches()
                && !pkg.equals(c.getPackageName()) && HomeMode.mayStop(pkg);
    }

    static boolean mayClearCache(Context c, String pkg) {
        return mayStop(c, pkg);
    }

    /** Clear data: only an app the person installed. A system app's data is never cleared (CLAUDE.md). */
    static boolean mayClearData(Context c, String pkg) {
        return mayStop(c, pkg) && installedByPerson(c, pkg);
    }

    /**
     * Uninstall: only an app the person installed, never ourselves. No ADB: Android's own uninstall screen asks first.
     * Not a preinstalled app with updates either, where the same request would offer to remove the updates.
     */
    static boolean mayUninstall(Context c, String pkg) {
        return pkg != null && PACKAGE.matcher(pkg).matches() && !pkg.equals(c.getPackageName()) && installedByPerson(c, pkg);
    }

    /** Asks the package manager: not on the UI thread. */
    private static boolean installedByPerson(Context c, String pkg) {
        try {
            ApplicationInfo info = c.getPackageManager().getApplicationInfo(pkg, 0);
            return (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static String forceStop(Context c, String pkg, String label) {
        if (!mayStop(c, pkg)) return Ui.trf("Couldn't stop {app}.", "app", label);
        try (Adb adb = Adb.connect(c.getApplicationContext(), 10_000, null)) {
            String kept = kept(adb, pkg, label);
            if (kept != null) return kept;
            adb.shell("am force-stop " + pkg);
            return Ui.trf("Stopped {app}.", "app", label);
        } catch (IOException | RuntimeException e) {
            AppLog.w("force stop: " + e);
            return Ui.trf("Couldn't stop {app}.", "app", label);
        }
    }

    static String clearCache(Context c, String pkg, String label) {
        if (!mayClearCache(c, pkg)) return Ui.trf("Couldn't clear the cache of {app}.", "app", label);
        try (Adb adb = Adb.connect(c.getApplicationContext(), 10_000, null)) {
            if (Build.VERSION.SDK_INT >= CACHE_SDK ? adb.shell("pm clear --cache-only " + pkg).contains("Success")
                    : cacheTool(c, adb, pkg)) {
                return Ui.trf("Cleared the cache of {app}.", "app", label);
            }
        } catch (IOException | RuntimeException e) {
            AppLog.w("clear cache: " + e);
        }
        return Ui.trf("Couldn't clear the cache of {app}.", "app", label);
    }

    static String clearData(Context c, String pkg, String label) {
        if (!mayClearData(c, pkg)) return Ui.trf("Couldn't clear the data of {app}.", "app", label);
        try (Adb adb = Adb.connect(c.getApplicationContext(), 10_000, null)) {
            String kept = kept(adb, pkg, label);
            if (kept != null) return kept;
            // Android deletes the Wi-Fi networks an app saved along with its data: never clear one that saved any,
            // nor any app while the Wi-Fi service doesn't say.
            Set<String> wifi = HomeMode.wifiOwners(adb);
            if (wifi == null || wifi.contains(pkg)) {
                return Ui.trf("{app} keeps its data: clearing it could delete this TV's Wi-Fi network.", "app", label);
            }
            if (adb.shell("pm clear " + pkg).contains("Success")) {
                return Ui.trf("Cleared the data of {app}.", "app", label);
            }
        } catch (IOException | RuntimeException e) {
            AppLog.w("clear data: " + e);
        }
        return Ui.trf("Couldn't clear the data of {app}.", "app", label);
    }

    /** CacheTool, run as the shell from this app's APK (as BluetoothAudio runs BtTool). */
    private static boolean cacheTool(Context c, Adb adb, String pkg) throws IOException {
        String apk = c.getPackageCodePath();
        if (apk.indexOf('\'') >= 0) return false;
        return adb.shell("CLASSPATH='" + apk + "' app_process /system/bin io.freemytv.CacheTool " + pkg + " 2>&1")
                .contains("cache|ok");
    }

    /**
     * Why this app must keep running, or null. As in Recent Apps: Android turns a stopped app's accessibility service
     * off for good, the keyboard is the only way to type, and the TV's inputs and the remote's Input key need theirs.
     */
    private static String kept(Adb adb, String pkg, String label) throws IOException {
        Set<String> keep = new HashSet<>();
        for (String s : adb.shell("settings get secure enabled_accessibility_services").split(":")) keep.add(owner(s));
        keep.add(owner(adb.shell("settings get secure default_input_method")));
        if (keep.contains(pkg)) return Ui.trf("The TV needs {app}, so it keeps running.", "app", label);
        Set<String> needed = HomeMode.neededByTv(adb, Collections.singleton(pkg));
        if (needed == null || needed.contains(pkg)) return Ui.trf("The TV needs {app}, so it keeps running.", "app", label);
        return null;
    }

    /** "com.app/.Service" → "com.app"; empty for "null" or nothing. */
    private static String owner(String component) {
        String s = component.trim();
        int slash = s.indexOf('/');
        return slash > 0 ? s.substring(0, slash) : "";
    }
}
