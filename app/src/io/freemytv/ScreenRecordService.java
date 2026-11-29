package io.freemytv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.MediaStore;
import android.content.ContentValues;
import android.net.Uri;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import java.io.File;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Screen recording for the CVTE remote's REC key (issue #581). Android shows its own consent dialog before this
 * starts (RecordConsentActivity); the recording goes to Movies/FreeMyTV. A second press stops it.
 */
public class ScreenRecordService extends Service {
    private static final String TAG = "FreeMyTV";
    static final String ACTION_START = "io.freemytv.RECORD_START", ACTION_STOP = "io.freemytv.RECORD_STOP";
    static final String EXTRA_RESULT_CODE = "resultCode", EXTRA_DATA = "data";
    private static final String CHANNEL = "screen-recording";
    private static final int NOTIFICATION = 581;

    /** True while a recording runs in this process. */
    static volatile boolean recording;

    private MediaProjection projection;
    private MediaRecorder recorder;
    private VirtualDisplay display;
    private Uri savedUri;
    private ContentValues values;
    private OutputStream out;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        if (ACTION_STOP.equals(intent.getAction())) {
            stopRecording();
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(intent.getAction()) || recording || Build.VERSION.SDK_INT < 29) return START_NOT_STICKY;
        startForegroundCompat();
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(intent.getIntExtra(EXTRA_RESULT_CODE, 0),
                    (Intent) intent.getParcelableExtra(EXTRA_DATA));
            startRecording();
        } catch (Throwable t) {
            Log.w(TAG, "screen recording failed to start: " + t);
            stopRecording();
        }
        return START_NOT_STICKY;
    }

    private void startRecording() throws Exception {
        DisplayMetrics metrics = new DisplayMetrics();
        ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(metrics);
        int width = metrics.widthPixels, height = metrics.heightPixels;
        String name = "FreeMyTV-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".mp4";
        values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FreeMyTV");
        savedUri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
        out = getContentResolver().openOutputStream(savedUri);
        // MediaRecorder writes to a file descriptor: the MediaStore entry is written through a pipe-free temp file.
        File temp = new File(getCacheDir(), name);
        recorder = new MediaRecorder();
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoSize(width, height);
        recorder.setVideoFrameRate(30);
        recorder.setVideoEncodingBitRate(8_000_000);
        recorder.setOutputFile(temp.getAbsolutePath());
        recorder.prepare();
        display = projection.createVirtualDisplay("FreeMyTV-record", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, null);
        recorder.start();
        recording = true;
        Log.w(TAG, "PROBE recording started " + name);
    }

    private void stopRecording() {
        boolean wasRecording = recording;
        recording = false;
        try {
            if (recorder != null) recorder.stop();
        } catch (RuntimeException ignored) {
            // stopped too early: the file is dropped below
        }
        if (recorder != null) recorder.release();
        if (display != null) display.release();
        if (projection != null) projection.stop();
        recorder = null;
        display = null;
        projection = null;
        if (wasRecording && values != null && savedUri != null) {
            try {
                // The file was written to the cache; copy it into the MediaStore entry.
                File temp = new File(getCacheDir(), values.getAsString(MediaStore.Video.Media.DISPLAY_NAME));
                try (java.io.InputStream in = new java.io.FileInputStream(temp)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                out.close();
                temp.delete();
                Log.w(TAG, "PROBE recording saved " + savedUri);
            } catch (Exception e) {
                Log.w(TAG, "PROBE recording copy failed: " + e);
            }
        }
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
