package io.freemytv;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * Shows a short message on screen. Android blocks toasts from a process that is not in front (the key service, when
 * another app is playing), so the key service opens this translucent screen for a moment instead (#581).
 */
public class NoticeActivity extends Activity {
    static final String EXTRA_TEXT = "text";

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Toast.makeText(this, getIntent().getStringExtra(EXTRA_TEXT), Toast.LENGTH_SHORT).show();
        new Handler(Looper.getMainLooper()).postDelayed(this::finish, 1500);
    }
}
