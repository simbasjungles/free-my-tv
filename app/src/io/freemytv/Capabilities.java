package io.freemytv;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/**
 * What this TV can do, and what an option needs from it. Every option that needs something names it (SettingsActivity's
 * `need`), and the settings show it unavailable, with `missing`'s reason, wherever this TV lacks it: a new option only
 * names its need. What can be read is read here; what can only be seen at work is proven by its feature (a file per
 * proof, as the main process proves and the :home settings read).
 */
final class Capabilities {
    private Capabilities() {}

    /** Drawing over other apps (SleepOverlay): Android TV has no screen to allow it, so it's allowed through ADB. */
    static final String OVERLAY = "overlay";

    /** Reading what apps play (NowPlaying): Android hands media sessions only to an allowed notification listener. */
    static final String LISTENER = "listener";

    /** An option's needs. */
    static final String NEED_ADB = "adb", NEED_REMOTE_BUTTONS = "remote-buttons", NEED_OVERLAY = OVERLAY,
            NEED_LIVE_TV = "live-tv", NEED_LISTENER = LISTENER, NEED_SWITCH = "switch",
            NEED_HOME_ASSISTANT = "home-assistant", NEED_APP_STORE = "app-store", NEED_SCREENSAVER = "screensaver",
            NEED_INPUTS = "inputs", NEED_HDMI = "hdmi", NEED_LIVE_BUTTON = "live-button", NEED_POWER_ON = "power-on", NEED_BLUETOOTH = "bluetooth",
            NEED_BLUETOOTH_SCREEN = "bluetooth-screen", NEED_SEA = "sea";

    /** null where this TV has what `need` names; else why not, and what would change it, for the person to read. */
    static String missing(Context c, String need) {
        switch (need) {
            case NEED_ADB:
                return adb(c) ? null : needsAdb();
            case NEED_BLUETOOTH:   // Home Settings > Bluetooth audio: a Bluetooth chip, Android 14, and the TV's own ADB to connect through
                return !c.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_BLUETOOTH)
                        ? Ui.tr("This TV has no Bluetooth.")
                        : android.os.Build.VERSION.SDK_INT < BluetoothAudio.MIN_SDK ? Ui.tr("Needs Android 14 or newer.")
                        : missing(c, NEED_ADB);
            case NEED_REMOTE_BUTTONS:
                return remoteButtons() ? null : Ui.tr("This TV's remote has no app buttons that Free My TV knows.");
            case NEED_OVERLAY:
                return overlay(c) ? null : Ui.tr("This TV doesn't let apps show over other apps: the time left shows on the home screen.");
            case NEED_LISTENER:
                return !adb(c) ? needsAdb()
                        : refused(c, LISTENER) ? Ui.tr("This TV doesn't let apps see what's playing.") : null;
            case NEED_HOME_ASSISTANT:
                return !HomeAssistant.hasEntities()
                        ? Ui.tr("None of home_assistant_entities can be a button (see the README).")
                        : !HomeAssistant.hasToken(c) ? Ui.tr("Send Home Assistant's token from a computer (see the README).") : null;
            case NEED_LIVE_TV:
                return HomeApps.liveTv(c) != null ? null : Ui.tr("This TV has no live TV (antenna or cable) to open.");
            case NEED_POWER_ON:   // At power-on: something to open, Live TV or any HDMI input
                return missing(c, NEED_HDMI) == null ? null : missing(c, NEED_LIVE_BUTTON);
            case NEED_LIVE_BUTTON:   // the Live TV top button and At power-on's "Live TV": Live TV, or the button's HDMI input
                return HomeApps.liveTv(c) != null || HomeApps.liveButtonInput(c) != null ? null
                        : Ui.tr("This TV has no live TV (antenna or cable) to open.");
            case NEED_INPUTS:   // a streaming stick or box: no Live TV and no HDMI port, so Settings > Inputs has no rows
                return HomeApps.allInputs(c).isEmpty() ? Ui.tr("No inputs") : null;
            case NEED_HDMI:   // Home Settings > Live TV button: a port for the button to open instead of Live TV
                for (HomeApps.Item it : HomeApps.allInputs(c)) if (it.kind == HomeApps.INPUT) return null;
                return Ui.tr("No inputs");
            case NEED_APP_STORE:
                return HomeApps.storePackage(c) != null ? null : Ui.tr("This TV has no supported app store to open.");
            case NEED_BLUETOOTH_SCREEN:
                return HomeApps.bluetoothScreen(c) != null || BluetoothPanelActivity.available(c)
                        ? null : Ui.tr("This TV has no Bluetooth settings to open.");
            case NEED_SEA:   // Home Settings > Tides: only an answer says so, so only once it was on
                return HomeData.get(c).inland() ? Ui.tr("No sea near this city.") : null;
            case NEED_SCREENSAVER:
                switch (screensaverState(c)) {
                    case SaverRule.STAY_AWAKE: return Ui.tr("This TV stays awake, so no screensaver starts.");
                    case SaverRule.FIRMWARE: return Ui.tr("This TV's firmware doesn't run screensavers, so none starts.");
                    default: return null;
                }
            case NEED_SWITCH:   // where the switch must not run; a TV already in Free My TV mode can still go back
                return HomeMode.phone(c) ? HomeMode.phoneText() : HomeMode.BRICKS && !adb(c) ? HomeMode.bricksText() : null;
            default:
                return null;
        }
    }

    private static long stateStamp = Long.MIN_VALUE;
    private static boolean adbNow, adbNever;

    /**
     * Keys and settings through the TV's own ADB: the switch has it allowed, so in Free My TV mode. Not on a Fire TV
     * whose ADB never answered the app (most don't: the connection from the TV itself opens and stays silent): there the
     * switch is the accessibility service alone. Read again only when the state file changes, as the settings ask on
     * every frame.
     */
    static synchronized boolean adb(Context c) {
        File f = new File(c.getFilesDir(), "home-state.json");
        long stamp = f.lastModified() * 31 + f.length();
        if (stamp != stateStamp) {
            stateStamp = stamp;
            org.json.JSONObject s = HomeMode.state(c);
            adbNever = HomeMode.AMAZON && !s.optBoolean("adbAuthorized");
            adbNow = HomeMode.FREE.equals(s.optString("mode")) && !s.optBoolean("homeReverted") && !adbNever;
        }
        return adbNow;
    }

    /** Why an option that goes through the TV's ADB is unavailable (after {@link #adb} said so). */
    private static String needsAdb() {
        return adbNever ? Ui.tr("Not available on Fire TV.") : Ui.tr("Needs Free My TV mode: turn it on in Home Screen.");
    }

    /** The remote's app buttons, on the brands whose key codes RemoteKeys knows. */
    static boolean remoteButtons() {
        return RemoteKeys.supported();
    }

    private static Integer saverStateNow;

    /**
     * Android can start our screensaver here (SaverRule says why not). A TV kept awake (stay_on_while_plugged_in) never
     * idles, so none starts: a Philips TPM171E (Android 8) is set so, and runs its own from its system UI (#451). Some
     * firmwares turn dreams off for the whole system (#588, a CVTE): then no app's screensaver starts. Read once, as the
     * settings ask on every frame.
     */
    static synchronized int screensaverState(Context c) {
        if (saverStateNow == null) {
            boolean stayAwake = android.provider.Settings.Global.getInt(c.getContentResolver(),
                    android.provider.Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0) != 0;
            saverStateNow = SaverRule.state(Config.SCREENSAVER, stayAwake, dreamsSupported(c));
        }
        return saverStateNow;
    }

    static boolean screensaver(Context c) {
        return screensaverState(c) == SaverRule.OK;
    }

    private static Boolean dreamsNow;

    /**
     * The framework's config_dreamsSupported, read once, through the app's own resources: like the system's, they carry
     * every overlay that is on (Resources.getSystem() has only the ones built in). A name that doesn't resolve, or a
     * read that throws, counts as supported: an unknown framework must not make the settings claim the screensaver is
     * unavailable.
     */
    static synchronized boolean dreamsSupported(Context c) {
        if (dreamsNow == null) {
            boolean supported = true;
            try {
                android.content.res.Resources r = c.getResources();
                int id = r.getIdentifier("config_dreamsSupported", "bool", "android");
                if (id != 0) supported = r.getBoolean(id);
            } catch (RuntimeException e) {
                AppLog.w("Capability screensaver: " + e.getMessage());
            }
            dreamsNow = supported;
        }
        return dreamsNow;
    }

    /** Over other apps: allowed, or ADB can allow it and hasn't been refused on this TV. */
    static boolean overlay(Context c) {
        return android.provider.Settings.canDrawOverlays(c) || (adb(c) && !refused(c, OVERLAY));
    }

    private static File proof(Context c, String name, boolean works) {
        return new File(c.getFilesDir(), (works ? "can-" : "cannot-") + name);
    }

    /** Tried at work and failed: the option shows unavailable on this TV. */
    static boolean refused(Context c, String name) {
        return proof(c, name, false).exists();
    }

    /** Neither proven nor refused: checked again at work (Original sets back what the check depends on). */
    static void forget(Context c, String name) {
        //noinspection ResultOfMethodCallIgnored
        proof(c, name, true).delete();
        //noinspection ResultOfMethodCallIgnored
        proof(c, name, false).delete();
    }

    /** Records what a feature saw at work: it works, or it doesn't (and then its option shows unavailable). */
    static void prove(Context c, String name, boolean works) {
        try {
            //noinspection ResultOfMethodCallIgnored
            proof(c, name, !works).delete();
            if (proof(c, name, works).createNewFile()) AppLog.w("Capability " + name + ": " + (works ? "works" : "doesn't"));
        } catch (IOException e) {
            AppLog.w("Capability " + name + ": " + e.getMessage());
        }
    }
}
