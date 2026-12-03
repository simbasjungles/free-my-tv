package io.freemytv;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
    private HomeView home;
    private int prefsVersion = Prefs.version;   // settings changed while we were away: start over

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        // At power-on an HDMI input opens before the home is built: the player takes the screen at once.
        boolean firstStart = HomeMode.noteHomeShown(this) && SystemClock.elapsedRealtime() < 240_000;
        if (firstStart && Prefs.powerOnInput() != null) {
            startLaunch = true;
            openPowerOnInput();
        }
        Ui.init(this);
        home = new HomeView(this);
        setContentView(home);
        getWindow().setBackgroundDrawable(null);
        if (getIntent().getBooleanExtra(EXTRA_ALL_APPS, false)) home.showAllApps();
        // At power-on "Live TV" (#346): the first time the home screen comes up after a full start, in Free My TV mode.
        if (firstStart && "live".equals(Prefs.powerOn())) {
            org.json.JSONObject s = HomeMode.state(this);
            if (HomeMode.FREE.equals(s.optString("mode")) && !s.optBoolean("homeReverted")) home.postDelayed(powerOnLive, 10_000);
        }
        if (Prefs.powerOnInput() != null) {
            // Waking from standby (or from the screen's timeout): the display comes back on, and the input follows.
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            try {
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenCallback, f, Context.RECEIVER_NOT_EXPORTED);
                else registerReceiver(screenCallback, f);
                screenRegistered = true;
            } catch (RuntimeException ignored) {
            }
        }
    }

    private boolean resumed, keyPressed;
    private boolean screenOff, wakePending, screenRegistered, startLaunch;
    private boolean screenEvents;   // the display's broadcasts do arrive here: trust them, not the pause fallback
    private long wokeAt;   // when the display came back on (elapsedRealtime)
    private long ignoreKeysUntil;   // the key that woke the TV isn't a "cancel" (uptimeMillis)
    /** A wake opens the input a moment after the display is back; a start opens it as the home comes up. */
    private static final long WAKE_DELAY_MS = 300;

    /** The display went off (standby) and came back: an HDMI input at power-on opens, as after a full start. */
    private final BroadcastReceiver screenCallback = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            screenEvents = true;   // this TV tells us: the pause fallback below would only add false wakes
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                screenOff = true;
                if (home != null) home.removeCallbacks(powerOnInput);
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction()) && screenOff) {
                screenOff = false;
                wokeAt = SystemClock.elapsedRealtime();
                if (resumed) wakePowerOnInput(); else wakePending = true;
            }
        }
    };

    private void wakePowerOnInput() {
        wakePending = false;
        if (home == null || Prefs.powerOnInput() == null) return;
        home.removeCallbacks(powerOnInput);
        keyPressed = false;
        // The key that woke the TV (OK, a direction) isn't a request for the home screen.
        ignoreKeysUntil = SystemClock.uptimeMillis() + 700;
        home.postDelayed(powerOnInput, WAKE_DELAY_MS);
    }

    /** The chosen HDMI input, unless a key came first or we're behind another app. */
    private final Runnable powerOnInput = this::openPowerOnInput;

    private void openPowerOnInput() {
        String id = Prefs.powerOnInput();
        if (id == null || keyPressed) return;
        boolean fromStart = startLaunch;
        startLaunch = false;
        if (!fromStart && (!resumed || home == null)) return;   // a start may launch before the home is built
        String number = Prefs.powerOnInputNumber();
        AppLog.w("at power-on: " + (number.isEmpty() ? id : "HDMI " + number));
        if (HomeApps.openInput(this, id, number)) return;
        for (HomeApps.Item it : HomeApps.hdmiInputs(this)) {   // Fire TV, Xiaomi: the list knows the port
            if (id.equals(it.inputId)) {
                HomeApps.open(this, it, null);
                return;
            }
        }
    }

    /** Live TV, unless a key came first or something else is in front by then. */
    private final Runnable powerOnLive = () -> {
        if (!resumed || keyPressed) return;
        AppLog.w("at power-on: Live TV");
        HomeApps.open(this, HomeApps.action(HomeApps.LIVE_TV, HomeApps.TOP_LIVE, Ui.tr("Live TV"), "live_tv"), null);
    };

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
        Updates.tellOnce(this);   // an update the week's check got ready: said once
        if (!screenEvents && screenOff) {   // the display came back while we weren't paused by another app
            screenOff = false;
            wakePowerOnInput();
        }
        if (wakePending) {   // the screen came on before we were in front
            boolean fresh = SystemClock.elapsedRealtime() - wokeAt < 3_000;
            wakePending = false;
            if (fresh) wakePowerOnInput();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        if (home != null) {
            home.removeCallbacks(powerOnInput);   // not from behind another app
            home.pause();
        }
        startLaunch = false;
        // The display going off takes us here first on some TVs, and ACTION_SCREEN_OFF may not come at all: only then
        // is the power state a sign of standby (leaving for another app can find it off for a moment).
        if (!screenEvents) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) screenOff = true;
        }
        super.onPause();
    }

    /** Home button pressed on the home screen: back to the entry state (focus on the first app, sheet closed). */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (home == null) return;
        if (intent.getBooleanExtra(EXTRA_ALL_APPS, false)) {
            home.showAllApps();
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
            home.removeCallbacks(powerOnInput);
            home.destroy();
        }
        if (screenRegistered) {
            try {
                unregisterReceiver(screenCallback);
            } catch (RuntimeException ignored) {
            }
            screenRegistered = false;
        }
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_COMPLETE) Recs.get(this).trim();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (SystemClock.uptimeMillis() >= ignoreKeysUntil) keyPressed = true;
        if (RemoteKeys.onKey(this, event)) return true;
        if (home != null && home.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

}
