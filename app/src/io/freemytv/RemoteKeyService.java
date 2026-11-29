package io.freemytv;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Display;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sees the remote's keys before any app does, so the app buttons work from inside Netflix, Disney and the rest. The
 * system waits for it on every key (up to half a second), so it runs in a process of its own and does next to nothing.
 *
 * On CVTE boards the keys come through CvteKeyChannel, which forwards each key here (ACTION_KEY): this service then
 * does what the user chose. It is an accessibility service, so it may open screens while another app is in front,
 * which the channel's own process may not (#581).
 */
public class RemoteKeyService extends AccessibilityService {
    static final String ACTION_KEY = "io.freemytv.KEY", EXTRA_KEY = "key";
    private static final ExecutorService SCREENSHOTS = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @Override protected boolean onKeyEvent(KeyEvent event) {
        return RemoteKeys.onKey(this, event);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_KEY.equals(intent.getAction())) {
            perform(intent.getIntExtra(EXTRA_KEY, 0));
        }
        return START_NOT_STICKY;
    }

    /** Does what the user chose for a CVTE key (see Prefs.CVTE_*). */
    private void perform(int key) {
        if (key == 0) return;
        String target = Prefs.keyApp(key);
        if (target.isEmpty()) {
            toast(Ui.tr("No app set for this button"));
            return;
        }
        switch (target) {
            case Prefs.CVTE_INPUTS:
                startActivity(new Intent(this, HomeActivity.class)
                        .putExtra(HomeActivity.EXTRA_INPUTS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            case Prefs.CVTE_TV_INPUTS:
                startComponent("com.cvte.tv.globalui", "com.cvte.tv.globalui.InputSourceActivity", Ui.tr("TV inputs"));
                return;
            case Prefs.CVTE_SCREENSHOT:
                screenshot();
                return;
            case Prefs.CVTE_RECORD:
                if (ScreenRecordService.recording) {
                    startService(new Intent(this, ScreenRecordService.class).setAction(ScreenRecordService.ACTION_STOP));
                } else {
                    startActivity(new Intent(this, RecordConsentActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                return;
            case Prefs.CVTE_TV_SETTINGS:
                startComponent("com.cvte.tv.setting", "com.cvte.tv.setting.TvSettingActivity", Ui.tr("TV settings"));
                return;
            default:
                launch(target);
        }
    }

    private void launch(String pkg) {
        PackageManager pm = getPackageManager();
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (intent == null) intent = pm.getLaunchIntentForPackage(pkg);
        if (intent == null) {
            toast(Ui.tr("App not installed"));
            return;
        }
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            toast(Ui.tr("App not installed"));
        }
    }

    private void startComponent(String pkg, String cls, String name) {
        try {
            startActivity(new Intent().setComponent(new ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            toast(Ui.trf("Couldn't open {app}.", "app", name));
        }
    }

    /** The whole screen, saved to Pictures/FreeMyTV (Android 11 and later: the accessibility screenshot API). */
    private void screenshot() {
        if (Build.VERSION.SDK_INT < 30) {
            toast(Ui.tr("Screenshot needs Android 11"));
            return;
        }
        takeScreenshot(Display.DEFAULT_DISPLAY, SCREENSHOTS, new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult result) {
                HardwareBuffer buffer = result.getHardwareBuffer();
                try {
                    Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                    Bitmap bitmap = hardware.copy(Bitmap.Config.ARGB_8888, false);
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, "FreeMyTV-" + System.currentTimeMillis() + ".png");
                    values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FreeMyTV");
                    Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                    }
                    toast(Ui.tr("Screenshot saved to Pictures"));
                } catch (Exception e) {
                    AppLog.w("screenshot not saved: " + e);
                } finally {
                    buffer.close();
                }
            }

            @Override public void onFailure(int errorCode) {
                AppLog.w("screenshot failed: " + errorCode);
            }
        });
    }

    private void toast(final String text) {
        MAIN.post(() -> Toast.makeText(this, text, Toast.LENGTH_SHORT).show());
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override public void onInterrupt() {}
}
