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
import android.provider.MediaStore;
import android.view.Display;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sees the remote's keys before any app does, so the app buttons work from inside Netflix, Disney and the rest. The
 * system waits for it on every key (up to half a second), so it runs in a process of its own and does next to nothing.
 *
 * It is also where the CVTE remote's keys are acted on (issue #581): CvteKeyChannel receives them in this process and
 * calls perform(). An accessibility service may open screens and show notices while another app is in front, which
 * the home screen's process may not.
 */
public class RemoteKeyService extends AccessibilityService {
    /** True while a REC consent dialog is open, so a second REC press does not open another one. */
    static volatile boolean consentPending;

    private static final ExecutorService SCREENSHOTS = Executors.newSingleThreadExecutor();

    @Override protected boolean onKeyEvent(KeyEvent event) {
        return RemoteKeys.onKey(this, event);
    }

    @Override protected void onServiceConnected() {
        CvteKeyChannel.start(this);   // no-op on boards that are not CVTE
    }

    /** Free My TV mode is on: the firmware's keys belong to us for the CVTE remote (the service is off in Original). */
    boolean inFreeMode() {
        return HomeMode.FREE.equals(HomeMode.state(this).optString("mode"));
    }

    /** Does what the user chose for a CVTE key (see Prefs.CVTE_*). False only if it could not be done. */
    boolean perform(int key) {
        try {
            String target = Prefs.keyApp(key);
            if (target.isEmpty()) {
                notice(Ui.tr("No app set for this button"));
                return true;
            }
            switch (target) {
                case Prefs.CVTE_INPUTS:
                    startActivity(new Intent(this, HomeActivity.class)
                            .putExtra(HomeActivity.EXTRA_INPUTS, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return true;
                case Prefs.CVTE_TV_INPUTS:
                    startComponent("com.cvte.tv.globalui", "com.cvte.tv.globalui.InputSourceActivity", Ui.tr("Original inputs"));
                    return true;
                case Prefs.CVTE_SCREENSHOT:
                    screenshot();
                    return true;
                case Prefs.CVTE_RECORD:
                    record();
                    return true;
                case Prefs.CVTE_TV_SETTINGS:
                    // The same intent as the drawer's TV Settings (HomeApps.tvSettings). The firmware's own
                    // TvSettingActivity opens the channel list instead, so it is not used here.
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (RuntimeException e) {
                        notice(Ui.trf("Couldn't open {app}.", "app", Ui.tr("TV settings")));
                    }
                    return true;
                default:
                    return launch(target);
            }
        } catch (RuntimeException e) {
            AppLog.w("remote key " + key + " not performed: " + e);
            return false;
        }
    }

    private void record() {
        if (ScreenRecordService.recording) {
            startService(new Intent(this, ScreenRecordService.class).setAction(ScreenRecordService.ACTION_STOP));
        } else if (Build.VERSION.SDK_INT < 29) {
            notice(Ui.tr("Screen recording needs Android 10"));
        } else if (!consentPending) {
            consentPending = true;
            try {
                startActivity(new Intent(this, RecordConsentActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                consentPending = false;   // not shown: the next REC press asks again
                throw e;
            }
        }
    }

    private boolean launch(String pkg) {
        PackageManager pm = getPackageManager();
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (intent == null) intent = pm.getLaunchIntentForPackage(pkg);
        if (intent == null) {
            notice(Ui.tr("App not installed"));
            return true;
        }
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            notice(Ui.tr("App not installed"));
        }
        return true;
    }

    private void startComponent(String pkg, String cls, String name) {
        try {
            startActivity(new Intent().setComponent(new ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            notice(Ui.trf("Couldn't open {app}.", "app", name));
        }
    }

    /** The whole screen, saved to Pictures/FreeMyTV (Android 11 and later: the accessibility screenshot API). */
    private void screenshot() {
        if (Build.VERSION.SDK_INT < 30) {
            notice(Ui.tr("Screenshot needs Android 11"));
            return;
        }
        takeScreenshot(Display.DEFAULT_DISPLAY, SCREENSHOTS, new TakeScreenshotCallback() {
            @Override public void onSuccess(ScreenshotResult result) {
                HardwareBuffer buffer = result.getHardwareBuffer();
                Uri uri = null;
                try {
                    Bitmap bitmap = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace())
                            .copy(Bitmap.Config.ARGB_8888, false);
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, "FreeMyTV-" + System.currentTimeMillis() + ".png");
                    values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FreeMyTV");
                    uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                    }
                    uri = null;   // written: keep it
                    notice(Ui.tr("Screenshot saved to Pictures"));
                } catch (Throwable t) {
                    AppLog.w("screenshot not saved: " + t);
                    if (uri != null) getContentResolver().delete(uri, null, null);   // no empty file left behind
                } finally {
                    buffer.close();
                }
            }

            @Override public void onFailure(int errorCode) {
                AppLog.w("screenshot failed: " + errorCode);
                notice(Ui.tr("Screenshot failed"));
            }
        });
    }

    /** Shown through NoticeActivity: a toast from this process is blocked while another app is in front. */
    private void notice(String text) {
        startActivity(new Intent(this, NoticeActivity.class).putExtra(NoticeActivity.EXTRA_TEXT, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override public boolean onUnbind(android.content.Intent intent) {
        CvteKeyChannel.stop();   // Original turns this service off: release the TV API listener
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        CvteKeyChannel.stop();
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override public void onInterrupt() {}
}
