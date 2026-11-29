package io.freemytv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Screen recording for the CVTE remote's REC key (issue #581). It runs in the key service's process, so the REC key
 * that starts a recording is the same one that stops it. Android asks for consent first (RecordConsentActivity).
 * The file goes straight to Movies/FreeMyTV through MediaStore; a second REC press stops it.
 */
public class ScreenRecordService extends Service {
    static final String ACTION_START = "io.freemytv.RECORD_START", ACTION_STOP = "io.freemytv.RECORD_STOP";
    static final String EXTRA_RESULT_CODE = "resultCode", EXTRA_DATA = "data";
    private static final String CHANNEL = "screen-recording";
    private static final int NOTIFICATION = 581;

    /** True while a recording runs in this process (the key service's). */
    static volatile boolean recording;

    private MediaProjection projection;
    private MediaRecorder recorder;
    private VirtualDisplay display;
    private ParcelFileDescriptor pfd;
    private Uri uri;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        if (ACTION_STOP.equals(intent.getAction())) {
            stopRecording();
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(intent.getAction())) return START_NOT_STICKY;
        startForegroundCompat();   // first thing: Android requires it within seconds of a foreground start
        if (recording) return START_NOT_STICKY;
        if (Build.VERSION.SDK_INT < 29) {
            Log.w("FreeMyTV", "screen recording needs Android 10 or later");
            stopRecording();
            return START_NOT_STICKY;
        }
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(intent.getIntExtra(EXTRA_RESULT_CODE, 0),
                    (Intent) intent.getParcelableExtra(EXTRA_DATA));
            startRecording();
        } catch (Exception e) {
            Log.w("FreeMyTV", "screen recording did not start: " + e);
            stopRecording();
        }
        return START_NOT_STICKY;
    }

    private void startRecording() throws Exception {
        DisplayMetrics metrics = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(metrics);
        int width = metrics.widthPixels, height = metrics.heightPixels;
        String name = "FreeMyTV-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".mp4";
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FreeMyTV");
        uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
        pfd = getContentResolver().openFileDescriptor(uri, "rw");
        recorder = new MediaRecorder();
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoSize(width, height);
        recorder.setVideoFrameRate(30);
        recorder.setVideoEncodingBitRate(8_000_000);
        recorder.setOutputFile(pfd.getFileDescriptor());
        recorder.prepare();
        display = projection.createVirtualDisplay("FreeMyTV-record", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, null);
        recorder.start();
        recording = true;
    }

    /** Stops and keeps the file; a recording that never started leaves no empty file behind. */
    private void stopRecording() {
        boolean started = recording;
        recording = false;
        boolean clean = false;
        try {
            if (recorder != null && started) {
                recorder.stop();
                clean = true;
            }
        } catch (RuntimeException e) {
            Log.w("FreeMyTV", "screen recording stopped early: " + e);
        }
        if (recorder != null) recorder.release();
        if (display != null) display.release();
        if (projection != null) projection.stop();
        recorder = null;
        display = null;
        projection = null;
        try {
            if (pfd != null) pfd.close();
        } catch (java.io.IOException ignored) {
            // already closed
        }
        pfd = null;
        if (!clean && uri != null) getContentResolver().delete(uri, null, null);   // nothing usable: no empty file
        uri = null;
        stopForeground(true);
        stopSelf();
    }

    private void startForegroundCompat() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Screen recording",
                    NotificationManager.IMPORTANCE_LOW));
        }
        Notification n = (Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this))
                .setContentTitle("Free My TV")
                .setContentText("Screen recording")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIFICATION, n);
        }
    }
}
