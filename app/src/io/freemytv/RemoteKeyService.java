package io.freemytv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.List;

/**
 * Sees the remote's keys before any app does, so the app buttons work from inside Netflix, Disney and the rest. The
 * system waits for it on every key (up to half a second), so it runs in a process of its own and does next to nothing.
 * On Fire TV it also keeps Free My TV on screen: Amazon's launcher starts itself on every Home press (an explicit
 * intent, so the default home screen is never asked), and the app comes back over it.
 */
public class RemoteKeyService extends AccessibilityService {
    /** The last time the home screen was shown: one Home press can report its window more than once. */
    private long lastHome;
    /** Right after a power-on this service may start after Amazon's launcher is already up: no window change to see. */
    private static final long BOOT_SETTLE = 180_000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PlaybackAwake playback;

    /**
     * Amazon's launcher broadcasts this on every Home press (#616), also where no window change of its shows it: a
     * second press within a second of the first, or Home inside TV Settings (the launcher's own window). Not held
     * like the window changes (homeHeld): it is a real press, never TV Settings opening.
     */
    private static final String HOME_PRESSED = "com.amazon.tv.launcher.HOME_PRESSED";
    private BroadcastReceiver homePressed;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        if (RemoteKeys.HISENSE && "hengshan".equals(android.os.Build.DEVICE) && playback == null) {
            playback = new PlaybackAwake(this);
            playback.start();
        }
        if (!HomeMode.AMAZON) return;
        if (homePressed == null) {
            homePressed = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (!HomeMode.fireHome(RemoteKeyService.this)) return;
                    lastHome = SystemClock.uptimeMillis();
                    showHome();   // the window change may bring it too: moving a task already in front changes nothing
                }
            };
            try {
                IntentFilter f = new IntentFilter(HOME_PRESSED);
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(homePressed, f, Context.RECEIVER_EXPORTED);
                else registerReceiver(homePressed, f);
            } catch (RuntimeException e) {
                homePressed = null;
                AppLog.w("Home: no launcher broadcast: " + e);
            }
        }
        // No remote button is ours on Fire TV, so the key filter goes: the system never waits for this service on a key
        // there, and no volume key is filtered (on TCL's Android 11 a filter alone made one press move two steps, #325).
        if (!RemoteKeys.supported()) {
            try {
                AccessibilityServiceInfo info = getServiceInfo();
                if (info != null && (info.flags & AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0) {
                    info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
                    setServiceInfo(info);
                }
            } catch (RuntimeException e) {
                AppLog.w("key filter: " + e);
            }
        }
        // At a power-on the launcher can be up before this service, so its window change is never seen: bring the home
        // screen up once, after the TV has settled. Only then: connected later (turned on in the TV's settings, or
        // started again by the system), it waits for the next Home press and never comes up over what's playing.
        handler.postDelayed(() -> {
            if (SystemClock.elapsedRealtime() < BOOT_SETTLE && HomeMode.fireHome(this)) showHome();
        }, 3000);
    }

    @Override public boolean onUnbind(Intent intent) {
        if (playback != null) playback.stop();
        playback = null;
        return super.onUnbind(intent);
    }

    @Override protected boolean onKeyEvent(KeyEvent event) {
        return RemoteKeys.onKey(this, event);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!HomeMode.AMAZON || event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || !"com.amazon.tv.launcher".contentEquals(pkg)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastHome < 1000) return;
        // Only now the two small files (the mode, and the hold below): every other app's windows cost nothing.
        if (!HomeMode.fireHome(this)) return;
        // TV Settings is part of Amazon's launcher (the same home window, with navigate_node=l_settings): the app holds
        // the Home button for a moment when it opens it, so the settings are not covered by our home screen at once.
        if (HomeMode.homeHeld(this)) return;
        lastHome = now;
        showHome();
    }

    /**
     * Brings Free My TV's own task back to the front. Fire OS stops a background app's activity starts for a few
     * seconds after Home, but moving a task the app owns is not an activity start, so this is immediate. Nothing may
     * escape: this process has no watchdog, and a service that keeps crashing is one the system stops binding.
     */
    private void showHome() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            List<ActivityManager.AppTask> tasks = am == null ? null : am.getAppTasks();
            if (tasks != null) {
                for (ActivityManager.AppTask task : tasks) {
                    ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                    if (info.id < 0) continue;   // one still being created
                    android.content.ComponentName top = info.topActivity != null ? info.topActivity : info.baseActivity;
                    String cls = top == null ? "" : top.getClassName();
                    // The settings task is ours too: Home must come back to the home screen, never to the settings. If
                    // no home task is there yet (the settings were opened first), start one instead of moving another.
                    if (!cls.endsWith("HomeActivity")) continue;
                    task.moveToFront();
                    AppLog.w("Home: task " + info.id + " back to the front");
                    return;
                }
            }
        } catch (RuntimeException e) {   // a task that went away meanwhile: start the home screen instead
            AppLog.w("Home: couldn't bring the home screen's task back: " + e);
        }
        AppLog.w("Home: no home task of ours, starting the home screen");
        try {
            startActivity(new Intent(this, FireHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (RuntimeException e) {
            AppLog.w("Home: couldn't start the home screen: " + e);
        }
    }

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        if (homePressed != null) {
            try {
                unregisterReceiver(homePressed);
            } catch (RuntimeException ignored) {
            }
            homePressed = null;
        }
        super.onDestroy();
    }
}
