package io.freemytv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;

import org.json.JSONObject;

import java.util.List;

/**
 * On the Hisense L9Q (hengshan), Spotify keeps only the CPU awake. Android can start the
 * screensaver and enter standby mid-track. The remote service is already bound across apps
 * in Free My TV mode, so it can watch local playback without reading media titles.
 */
final class PlaybackAwake extends AudioManager.AudioPlaybackCallback implements Runnable {
    private static final long CHECK_MS = 15_000;
    private final Context context;
    private final AudioManager audio;
    private final PowerManager power;
    private final HandlerThread thread = new HandlerThread("PlaybackAwake");
    private Handler handler;
    private PowerManager.WakeLock screen;
    private boolean running;
    private final BroadcastReceiver display = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            run();
        }
    };

    PlaybackAwake(Context context) {
        this.context = context;
        audio = context.getSystemService(AudioManager.class);
        power = context.getSystemService(PowerManager.class);
    }

    // Keep audio queries and the mode file off the remote's key dispatch thread.
    @SuppressWarnings("deprecation")
    void start() {
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(() -> {
            try {
                // No window of our own during playback. Never wake the projector on acquisition.
                screen = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE,
                        "FreeMyTV:Playback");
                screen.setReferenceCounted(false);
                IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
                filter.addAction(Intent.ACTION_SCREEN_ON);
                context.registerReceiver(display, filter, null, handler);
                audio.registerAudioPlaybackCallback(this, handler);
                running = true;
                run();  // service reconnect or app update in the middle of a track
            } catch (RuntimeException e) {
                AppLog.w("Playback monitor unavailable: " + e);
                close();
            }
        });
    }

    @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
        run();
    }

    private boolean mediaActive() {
        // Without privileged audio access Android gives us anonymized active players only.
        for (AudioPlaybackConfiguration player : audio.getActivePlaybackConfigurations()) {
            if (player.getAudioAttributes().getUsage() == AudioAttributes.USAGE_MEDIA) return true;
        }
        return false;
    }

    @Override public void run() {
        if (!running) return;
        handler.removeCallbacks(this);
        try {
            if (power.isInteractive() && mediaActive()) {
                // Recheck even if the track has just started and the mixer isn't active yet.
                handler.postDelayed(this, CHECK_MS);
                JSONObject state = HomeMode.state(context);
                if (HomeMode.FREE.equals(state.optString("mode")) && !state.optBoolean("homeReverted")
                        && audio.isMusicActive()) {
                    screen.acquire(3 * CHECK_MS);
                    return;
                }
            }
        } catch (RuntimeException e) {
            AppLog.w("Playback check failed: " + e);
        }
        release();
    }

    private void release() {
        if (screen != null && screen.isHeld()) screen.release();
    }

    void stop() {
        handler.post(this::close);
    }

    private void close() {
        running = false;
        handler.removeCallbacks(this);
        release();
        try { audio.unregisterAudioPlaybackCallback(this); } catch (RuntimeException ignored) {}
        try { context.unregisterReceiver(display); } catch (RuntimeException ignored) {}
        thread.quitSafely();
    }
}
