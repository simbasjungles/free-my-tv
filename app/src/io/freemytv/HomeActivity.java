package io.freemytv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.TextView;

/**
 * The Free My TV home screen (Android's "Home" role in Free My TV mode). It runs in the :home process: if it crashes,
 * the safety net in the main process keeps working. On the 3rd crash within 5 min, the Watchdog gives the home screen
 * back to the TV's original one.
 */
public class HomeActivity extends Activity {
    /** Opens All Apps (a remote's All Apps button, RemoteKeys). */
    static final String EXTRA_ALL_APPS = "io.freemytv.ALL_APPS";
    /** Opens the inputs drawer (the remote's Input key while the stock inputs panel is off, RemoteKeys). */
    static final String EXTRA_INPUTS = "io.freemytv.INPUTS";

    /** The Apps key reaches us as ACTION_ALL_APPS (the system's way) or as our extra (RemoteKeys). */
    private static boolean wantsAllApps(Intent intent) {
        return intent != null && (intent.getBooleanExtra(EXTRA_ALL_APPS, false)
                || Intent.ACTION_ALL_APPS.equals(intent.getAction()));
    }
    private HomeView home;
    private int prefsVersion = Prefs.version;   // settings changed while we were away: start over

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Fire TV: HomeActivity answers HOME too, but its manifest entry keeps resumeWhilePausing, which on Fire OS
        // leaves window focus on Amazon's paused launcher. Hand every launch to FireHomeActivity, the Fire TV home.
        if (HomeMode.AMAZON && !(this instanceof FireHomeActivity)) {
            startActivity(new Intent(this, FireHomeActivity.class));
            finish();
            return;
        }
        Watchdog.install(this);
        SleepTimer.listen(this);
        SleepTimer.check(this);
        if (Watchdog.crashedTooOften(this)) {
            // Don't try to draw again: only show a notice while the main process restores the original home screen.
            HomeMode.requestRevertHome(this);
            TextView t = new TextView(this);
            t.setText(Ui.tr("Free My TV's home screen ran into a problem.\nGoing back to the TV's original home screen…"));
            t.setTextColor(Color.WHITE);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            t.setGravity(Gravity.CENTER);
            t.setBackgroundColor(Color.rgb(7, 11, 30));
            setContentView(t);
            return;
        }
        Ui.init(this);
        home = new HomeView(this);
        setContentView(home);
        getWindow().setBackgroundDrawable(null);
        if (wantsAllApps(getIntent())) home.showAllApps();
        else if (getIntent().getBooleanExtra(EXTRA_INPUTS, false)) home.showInputs();
        // At power-on "Live TV" or an HDMI input (#346, #598): the first time the home screen comes up after a full start,
        // in Free My TV mode.
        if (HomeMode.noteHomeShown(this) && SystemClock.elapsedRealtime() < 240_000 && Prefs.powerOnOpens()) {
            org.json.JSONObject s = HomeMode.state(this);
            liveWaits = HomeMode.FREE.equals(s.optString("mode")) && !s.optBoolean("homeReverted");
            if (liveWaits) startPowerOnLive();
        }
    }

    /**
     * liveWaits: At power-on "Live TV" is still to come in this start. liveDark: the screen went off while it waited (a
     * TV that starts in standby after a power cut, as Android's quiescent boot does, #489): the configured delay starts again when
     * the screen comes on with the home screen in front. Volatile: cec_wake's thread reads them.
     */
    private volatile boolean resumed, liveWaits, liveDark;
    private boolean powerOnWakePending;

    /** Live TV, unless a key came first or something else is in front by then. */
    private final Runnable powerOnLive = () -> {
        if (!liveWaits) return;
        if (!resumed) {
            if (liveDark) {
                AppLog.w("at power-on: the screen is off, Live TV " + powerOnDelayDescription() + " after it comes on");
                return;
            }
            liveWaits = false;
            hideSplash();
            AppLog.w("at power-on: another screen is in front, no Live TV");
            return;
        }
        liveWaits = false;
        HomeApps.Item target = HomeApps.powerOnItem(this);   // Live TV, the Live TV button's HDMI input or the one picked there
        if (target == null) {
            hideSplash();
            AppLog.w("at power-on: the TV doesn't list the input picked, the home screen stays");
            return;
        }
        AppLog.w("at power-on: " + (target.inputId == null ? "Live TV" : "HDMI " + target.number));
        HomeApps.open(this, target, null);
        if (home != null) home.postDelayed(this::hideSplash, 2_000);   // gone behind the input, not flashed before it
    };

    private long powerOnDelayMs() {
        return Prefs.powerOnDelay() * 1_000L;
    }

    private String powerOnDelayDescription() {
        int seconds = Prefs.powerOnDelay();
        return seconds == 0 ? "immediately" : seconds + " s";
    }

    /**
     * At power-on "Live TV" (or an HDMI input): after the configured delay once the home screen comes up, unless a key comes first. With cec_wake (their own
     * build), the box behind the input is woken at once instead, a "Turning on…" screen stays over the home screen
     * so it doesn't come up and then vanish, and the input opens when the box answers (30 s at most). Not while the
     * screen is off (a start in standby, #489): the box would turn the TV on; it's woken when the screen comes on.
     */
    private void startPowerOnLive() {
        if (HomeMode.cecWakeFrame() == null) {
            AppLog.w("at power-on: Live TV " + powerOnDelayDescription() + ", unless a key comes first");
            home.postDelayed(powerOnLive, powerOnDelayMs());
            return;
        }
        PowerManager power = getSystemService(PowerManager.class);
        if (power != null && !power.isInteractive()) {
            liveDark = true;
            AppLog.w("at power-on: the screen is off, waking the box when it comes on");
            return;
        }
        showSplash();
        AppLog.w("at power-on: waking the box at " + Config.CEC_WAKE.trim() + ", then Live TV, unless a key comes first");
        android.content.Context app = getApplicationContext();
        int run = ++wakeRun;
        new Thread(() -> {
            boolean up = HomeMode.wakeCecBox(app, 30_000, () -> liveWaits && !liveDark && run == wakeRun);
            if (!liveWaits || liveDark || run != wakeRun) return;   // a key (said there), or the screen went off
            AppLog.w(up ? "at power-on: the box answered on CEC" : "at power-on: the box didn't answer in 30 s, Live TV anyway");
            HomeView h = home;
            if (h != null) h.postDelayed(powerOnLive, powerOnDelayMs());
        }, "power-on-wake").start();
    }

    /** The newest of cec_wake's threads: an older one (the screen went off and came back) stops. */
    private volatile int wakeRun;

    private android.view.View splash;

    private void showSplash() {
        if (splash != null) return;
        HomeApps.Item target = HomeApps.powerOnItem(this);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.rgb(7, 11, 30));
        TextView title = new TextView(this);
        // With cec_wake, the box's own name (what it last said over CEC), not the port's: the port is named after the
        // first device on it, a soundbar here ("HW-T5 Series"), while what turns on is the box behind it.
        String cecName = HomeMode.cecWakeFrame() != null ? HomeMode.cecBoxName(this) : null;
        title.setText(Ui.trf("Turning on {name}…", "name", cecName != null ? cecName : target != null ? target.label : "HDMI"));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        title.setGravity(Gravity.CENTER);
        TextView hint = new TextView(this);
        hint.setText(Ui.tr("Press any key to stay on the home screen."));
        hint.setTextColor(Color.argb(170, 255, 255, 255));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, 32, 0, 0);
        box.addView(title);
        box.addView(hint);
        addContentView(box, new android.view.ViewGroup.LayoutParams(-1, -1));
        splash = box;
    }

    private void hideSplash() {
        if (splash == null) return;
        android.view.ViewParent parent = splash.getParent();
        if (parent instanceof android.view.ViewGroup) ((android.view.ViewGroup) parent).removeView(splash);
        splash = null;
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        // TCL's Android 11 records the home activity as translucent (occludesParent=false) whatever its theme says:
        // Android then keeps the app just left visible, and home tasks are layered under all others, so that app stays
        // on screen over ours. Opaque again on every resume (setTranslucent is public from Android 11).
        if (RemoteKeys.TCL && Build.VERSION.SDK_INT >= 30) setTranslucent(false);
        if (prefsVersion != Prefs.version) {
            prefsVersion = Prefs.version;
            HomeData.get(this).settingsChanged();
            recreate();   // a new language or city: draw everything again
            return;
        }
        if (home != null) home.resume();
        if (powerOnWakePending) {
            boolean openOnWake = Prefs.powerOnWake() && Prefs.powerOnOpens() && home != null;
            powerOnWakePending = false;
            if (openOnWake) {
                liveWaits = true;
                startPowerOnLive();
            }
        }
        if (liveDark && home != null) {   // the screen came on with the home screen in front
            liveDark = false;
            home.removeCallbacks(powerOnLive);
            if (Prefs.powerOnWake() && Prefs.powerOnOpens()) startPowerOnLive();
            else {
                liveWaits = false;
                hideSplash();
                AppLog.w("at power-on: the screen woke, but opening on wake is off");
            }
        }
        Updates.tellOnce(this);   // an update the week's check got ready: said once
    }

    @Override protected void onPause() {
        resumed = false;
        if (liveWaits) {   // the screen going off, not another screen coming to the front
            PowerManager power = getSystemService(PowerManager.class);
            liveDark = power != null && !power.isInteractive();
        }
        PowerManager power = getSystemService(PowerManager.class);
        powerOnWakePending = !liveWaits && Prefs.powerOnWake() && Prefs.powerOnOpens()
                && power != null && !power.isInteractive();
        if (home != null) home.pause();
        super.onPause();
    }

    /** Home button pressed on the home screen: back to the entry state (focus on the first app, sheet closed). */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (liveDark) {   // Home while Live TV waits for the screen: it counts as a key
            liveWaits = liveDark = false;
            hideSplash();
            AppLog.w("at power-on: Home came first, no Live TV");
        }
        if (home == null) return;
        if (wantsAllApps(intent)) {
            home.showAllApps();
            return;
        }
        if (intent.getBooleanExtra(EXTRA_INPUTS, false)) {
            home.showInputs();
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean twice = Prefs.recents().equals("home") && lastHome != 0 && now - lastHome < TWICE_MS;
        lastHome = twice ? 0 : now;
        if (twice) home.showRecents();
        else home.reset(true);
    }

    /** When Home was last pressed, and how soon the second press counts (Settings > Home Settings). */
    private long lastHome;
    private static final long TWICE_MS = 700;

    @Override protected void onDestroy() {
        if (home != null) {
            home.removeCallbacks(powerOnLive);
            home.destroy();
        }
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_COMPLETE) Recs.get(this).trim();
    }

    /** The key is one of Remote Buttons' rows on this TV. */
    private static boolean remoteButton(int keyCode) {
        if (!RemoteKeys.supported()) return false;
        if (RemoteKeys.PHILIPS_GTV) keyCode = PhilipsRemote.row(keyCode);   // ALL_APPS is its All Apps row (#437)
        for (int key : Prefs.KEYS) if (key == keyCode) return true;
        return false;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (liveWaits) {
            liveWaits = liveDark = false;
            hideSplash();
            AppLog.w("at power-on: a key came first (" + KeyEvent.keyCodeToString(event.getKeyCode())
                    + (event.getAction() == KeyEvent.ACTION_UP ? " up" : "") + "), no Live TV");
        }
        if (RemoteKeys.onKey(this, event)) return true;
        // The Apps key, unless it has a row in Remote Buttons on this TV (Hisense): there the row decides, and on
        // Nothing the key is left to the TV, so it must not open the sheet here either. Not by whether the key service
        // is on: a TCL's is on for its app buttons, and its Apps key then did nothing.
        if (event.getKeyCode() == KeyEvent.KEYCODE_ALL_APPS && !remoteButton(KeyEvent.KEYCODE_ALL_APPS)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && home != null) home.showAllApps();
            return true;
        }
        if (home != null && home.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

}
