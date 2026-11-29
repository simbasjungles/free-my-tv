package io.freemytv;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;

/**
 * Asks Android for screen-capture consent (its own dialog, every time), then starts ScreenRecordService with the
 * answer. Shown without a window of its own (translucent theme), so the screen behind it stays as it is.
 */
public class RecordConsentActivity extends Activity {
    private static final int REQUEST = 581;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {   // recreated: the consent was already asked; do not ask again
            finish();
            return;
        }
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQUEST);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        RemoteKeyService.consentPending = false;   // answered, cancelled or gone: the next REC asks again
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST && resultCode == RESULT_OK && data != null) {
            Intent start = new Intent(this, ScreenRecordService.class).setAction(ScreenRecordService.ACTION_START)
                    .putExtra(ScreenRecordService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(ScreenRecordService.EXTRA_DATA, data);
            startForegroundService(start);
        }
        finish();
    }
}
