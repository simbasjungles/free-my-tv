package io.freemytv;

import android.accessibilityservice.AccessibilityService;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Display;
import android.widget.Toast;
import java.io.OutputStream;
import java.util.concurrent.Executors;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Sees the remote's keys before any app does, so the app buttons work from inside Netflix, Disney and the rest. The
 * system waits for it on every key (up to half a second), so it runs in a process of its own and does next to nothing.
 */
public class RemoteKeyService extends AccessibilityService {
    @Override protected boolean onKeyEvent(KeyEvent event) {
        return RemoteKeys.onKey(this, event);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override public void onInterrupt() {}

    /** Takes a screenshot of the whole screen and saves it to Pictures/FreeMyTV (#581, the CVTE remote's ZOOM key). */
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && SCREENSHOT.equals(intent.getAction()) && Build.VERSION.SDK_INT >= 30) {
            takeScreenshot(Display.DEFAULT_DISPLAY, Executors.newSingleThreadExecutor(),
                    new TakeScreenshotCallback() {
                        @Override public void onSuccess(ScreenshotResult result) {
                            try {
                                Bitmap hardware = Bitmap.wrapHardwareBuffer(result.getHardwareBuffer(), result.getColorSpace());
                                Bitmap bitmap = hardware.copy(Bitmap.Config.ARGB_8888, false);
                                String name = "FreeMyTV-" + System.currentTimeMillis() + ".png";
                                ContentValues values = new ContentValues();
                                values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FreeMyTV");
                                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                                }
                                new Handler(Looper.getMainLooper()).post(() ->
                                        Toast.makeText(RemoteKeyService.this, Ui.tr("Screenshot saved to Pictures"),
                                                Toast.LENGTH_SHORT).show());
                            } catch (Exception e) {
                                AppLog.w("screenshot not saved: " + e);
                            }
                        }

                        @Override public void onFailure(int errorCode) {
                            AppLog.w("screenshot failed: " + errorCode);
                        }
                    });
        }
        return START_NOT_STICKY;
    }

    static final String SCREENSHOT = "io.freemytv.SCREENSHOT";
}
