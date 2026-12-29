package io.freemytv;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Live CCTV viewer over the home screen or Settings:
 *  - Rounded 16:9 floating popup OR edge-to-edge built-in fullscreen (no VLC required)
 *  - Automatic reconnect with backoff when a stream drops
 *  - Left/Right switches between configured cameras with indicator dots
 *  - Up/Down or Menu toggles a 2x2 overview grid when 2+ cameras are enabled
 *  - OK toggles popup <-> fullscreen (long OK or Menu opens VLC/external player)
 *  - Live HUD badge with camera name, codec, resolution, elapsed time, and auto-fading hint bar
 *  - Saves the last displayed frame back to CameraThumb on switch or close
 */
final class CameraPopup implements TextureView.SurfaceTextureListener {
    interface FrameListener {
        void onFrame(String cameraId, Bitmap frame);
    }

    static final String VLC_PKG = "org.videolan.vlc";
    private static final long HUD_HIDE_MS = 5000;
    private static final int[] RETRY_MS = {1000, 2000, 4000, 8000};

    private final Activity activity;
    private final List<CameraConfig.Camera> cameras;
    private final FrameListener frameListener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Dialog dialog;
    private final float k;

    private final FrameLayout root;
    private final LinearLayout singleColumn;
    private final FrameLayout videoFrame;
    private final TextureView video;
    private final TextView status;
    private final TextView nameLabel;
    private final TextView metaLabel;
    private final TextView dotsLabel;
    private final TextView hint;
    private final LinearLayout hudTop;
    private final LiveBadge liveBadge;
    private final LinearLayout gridContainer;
    private final GridLayout grid;
    private final List<FrameLayout> gridCells = new ArrayList<>();
    private final List<CameraThumb> gridThumbs = new ArrayList<>();

    private int index;
    private int gridFocus;
    private boolean fullscreen;
    private boolean gridMode;
    private boolean okLongHandled;

    private Surface surface;
    private Thread playThread;
    private volatile RtspClient rtsp;
    private volatile int streamGen;
    private volatile boolean dismissed;
    private volatile boolean shown;
    private volatile boolean offline;
    private long startedAtMs;
    private String codecInfo = "";
    private String resInfo = "";

    private final Runnable autoCloseTask = this::dismiss;
    private final Runnable hudHideTask = this::fadeHint;
    private final Runnable tickTask = new Runnable() {
        @Override public void run() {
            if (dismissed || gridMode) return;
            updateMeta();
            main.postDelayed(this, 1000);
        }
    };

    /** Launches a camera using its configured player (or opens the built-in viewer). */
    static CameraPopup open(Activity a, List<CameraConfig.Camera> cameras, int startIndex, boolean forceGrid, FrameListener listener) {
        if (cameras == null || cameras.isEmpty()) return null;
        int idx = Math.max(0, Math.min(startIndex, cameras.size() - 1));
        CameraConfig.Camera cam = cameras.get(idx);
        if (!forceGrid) {
            String player = cam.effectivePlayer(a);
            if (CameraConfig.PLAYER_VLC.equals(player) || CameraConfig.PLAYER_SYSTEM.equals(player)) {
                if (openExternal(a, cam, CameraConfig.PLAYER_VLC.equals(player))) return null;
                Toast.makeText(a, Ui.tr("No external player found; opening built-in viewer."), Toast.LENGTH_SHORT).show();
            }
        }
        boolean startFull = !forceGrid && CameraConfig.PLAYER_FULLSCREEN.equals(cam.effectivePlayer(a));
        CameraPopup popup = new CameraPopup(a, cameras, idx, startFull, forceGrid, listener);
        popup.show();
        return popup;
    }

    static boolean openExternal(Activity a, CameraConfig.Camera cam, boolean preferVlc) {
        Uri uri = Uri.parse(cam.url);
        List<Intent> tries = new ArrayList<>();
        if (preferVlc) {
            tries.add(new Intent(Intent.ACTION_VIEW, uri).setPackage(VLC_PKG));
            tries.add(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*").setPackage(VLC_PKG));
            tries.add(new Intent(Intent.ACTION_VIEW, uri).setComponent(new ComponentName(VLC_PKG, "org.videolan.vlc.gui.video.VideoPlayerActivity")));
        }
        tries.add(new Intent(Intent.ACTION_VIEW, uri));
        tries.add(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*"));
        for (Intent i : tries) {
            i.putExtra("title", cam.displayName());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                a.startActivity(i);
                AppLog.w("camera opened externally: " + (i.getPackage() != null ? i.getPackage() : "system"));
                return true;
            } catch (ActivityNotFoundException | SecurityException ignored) {
            }
        }
        return false;
    }

    private CameraPopup(Activity a, List<CameraConfig.Camera> cameras, int startIndex, boolean startFullscreen, boolean startGrid, FrameListener listener) {
        this.activity = a;
        this.cameras = new ArrayList<>(cameras);
        this.index = Math.max(0, Math.min(startIndex, this.cameras.size() - 1));
        this.gridFocus = this.index;
        this.fullscreen = startFullscreen;
        this.gridMode = startGrid && this.cameras.size() > 1;
        this.frameListener = listener;

        int sw = a.getResources().getDisplayMetrics().widthPixels;
        k = sw / 1920f;

        root = new FrameLayout(a);

        // Single-camera view
        singleColumn = new LinearLayout(a);
        singleColumn.setOrientation(LinearLayout.VERTICAL);
        singleColumn.setGravity(Gravity.CENTER);

        videoFrame = new FrameLayout(a);
        video = new TextureView(a);
        video.setSurfaceTextureListener(this);
        video.setAlpha(0f);
        videoFrame.addView(video, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        status = text(a, Ui.tr("Connecting to the camera…"), 30 * k, 0xCCFFFFFF);
        status.setGravity(Gravity.CENTER);
        videoFrame.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Top HUD bar inside video frame
        hudTop = new LinearLayout(a);
        hudTop.setOrientation(LinearLayout.HORIZONTAL);
        hudTop.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable hudBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xB8000000, 0x00000000});
        hudTop.setBackground(hudBg);
        hudTop.setPadding(Math.round(28 * k), Math.round(24 * k), Math.round(28 * k), Math.round(36 * k));

        liveBadge = new LiveBadge(a, k);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Math.round(118 * k), Math.round(44 * k));
        hudTop.addView(liveBadge, blp);

        nameLabel = text(a, current().displayName(), 28 * k, 0xF5FFFFFF);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = Math.round(20 * k);
        hudTop.addView(nameLabel, nlp);

        metaLabel = text(a, "", 22 * k, 0xCCFFFFFF);
        hudTop.addView(metaLabel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        videoFrame.addView(hudTop, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        dotsLabel = text(a, "", 24 * k, 0xCCFFFFFF);
        hint = text(a, "", 24 * k, 0xB3FFFFFF);

        singleColumn.addView(videoFrame);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Math.round(18 * k);
        singleColumn.addView(dotsLabel, dlp);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Math.round(10 * k);
        singleColumn.addView(hint, hlp);

        root.addView(singleColumn, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        // 2x2 grid overview container
        gridContainer = new LinearLayout(a);
        gridContainer.setOrientation(LinearLayout.VERTICAL);
        gridContainer.setGravity(Gravity.CENTER);
        gridContainer.setPadding(Math.round(80 * k), Math.round(48 * k), Math.round(80 * k), Math.round(48 * k));
        TextView gridTitle = text(a, Ui.tr("All cameras"), 38 * k, 0xF5FFFFFF);
        LinearLayout.LayoutParams gtlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gtlp.bottomMargin = Math.round(28 * k);
        gridContainer.addView(gridTitle, gtlp);
        grid = new GridLayout(a);
        grid.setColumnCount(2);
        gridContainer.addView(grid);
        TextView gridHint = text(a, Ui.tr("OK  live view      Back  close"), 24 * k, 0x99FFFFFF);
        LinearLayout.LayoutParams ghlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ghlp.topMargin = Math.round(24 * k);
        gridContainer.addView(gridHint, ghlp);
        root.addView(gridContainer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        dialog = new Dialog(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            win.setDimAmount(0.76f);
            win.setWindowAnimations(android.R.style.Animation_Dialog);
        }
        dialog.setOnKeyListener((d, code, e) -> handleKey(code, e));
        dialog.setOnDismissListener(d -> shutdown());

        applyLayout();
        updateHints();
        updateDots();
    }

    private CameraConfig.Camera current() {
        return cameras.get(index);
    }

    void show() {
        dialog.show();
        int autoSec = CameraConfig.autoCloseSec(activity);
        if (autoSec > 0) main.postDelayed(autoCloseTask, autoSec * 1000L);
        if (gridMode) {
            enterGrid();
        } else {
            showHintBriefly();
            main.postDelayed(tickTask, 1000);
        }
    }

    boolean isShowing() {
        return dialog.isShowing();
    }

    void dismiss() {
        if (!gridMode) keepLastFrame();
        if (dialog.isShowing()) dialog.dismiss();
        else shutdown();
    }

    private void applyLayout() {
        if (gridMode) {
            singleColumn.setVisibility(View.GONE);
            gridContainer.setVisibility(View.VISIBLE);
            return;
        }
        gridContainer.setVisibility(View.GONE);
        singleColumn.setVisibility(View.VISIBLE);

        int sw = activity.getResources().getDisplayMetrics().widthPixels;
        int sh = activity.getResources().getDisplayMetrics().heightPixels;
        int w = fullscreen ? sw : Math.round(1280 * k);
        int h = fullscreen ? sh : Math.round(w * 9f / 16f);
        final int radius = fullscreen ? 0 : Math.round(28 * k);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0A0D12);
        bg.setCornerRadius(radius);
        if (!fullscreen) bg.setStroke(Math.max(1, Math.round(2 * k)), 0x33FFFFFF);
        videoFrame.setBackground(bg);
        videoFrame.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        videoFrame.setClipToOutline(radius > 0);
        videoFrame.setElevation(fullscreen ? 0 : 24 * k);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(w, h);
        videoFrame.setLayoutParams(vlp);

        dotsLabel.setVisibility(fullscreen || cameras.size() <= 1 ? View.GONE : View.VISIBLE);
        hint.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        applyVideoRotation(current().rotate, w, h);
    }

    private void applyVideoRotation(int degrees, int vw, int vh) {
        int d = CameraConfig.normalizeRotation(degrees);
        if (vw <= 0 || vh <= 0) return;
        Matrix m = new Matrix();
        float cx = vw / 2f, cy = vh / 2f;
        if (d == 90 || d == 270) {
            float sx = (float) vh / vw;
            float sy = (float) vw / vh;
            m.postScale(sx, sy, cx, cy);
        }
        m.postRotate(d, cx, cy);
        video.setTransform(m);
    }

    private void updateHints() {
        StringBuilder b = new StringBuilder();
        b.append(fullscreen ? Ui.tr("OK  popup") : Ui.tr("OK  fullscreen"));
        if (cameras.size() > 1) b.append("      ").append(Ui.tr("◀ ▶  switch"));
        if (cameras.size() > 1) b.append("      ").append(Ui.tr("▲  grid"));
        b.append("      ").append(Ui.tr("Menu  VLC"));
        b.append("      ").append(Ui.tr("Back  close"));
        hint.setText(b.toString());
    }

    private void updateDots() {
        if (cameras.size() <= 1) {
            dotsLabel.setText("");
            return;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cameras.size(); i++) {
            if (i > 0) b.append("  ");
            b.append(i == index ? "●" : "○");
        }
        dotsLabel.setText(b.toString());
    }

    private void updateMeta() {
        StringBuilder b = new StringBuilder();
        if (!codecInfo.isEmpty()) b.append(codecInfo);
        if (!resInfo.isEmpty()) {
            if (b.length() > 0) b.append(" · ");
            b.append(resInfo);
        }
        if (startedAtMs > 0 && shown) {
            long sec = Math.max(0, (System.currentTimeMillis() - startedAtMs) / 1000);
            if (b.length() > 0) b.append(" · ");
            b.append(String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60));
        }
        metaLabel.setText(b.toString());
    }

    private void showHintBriefly() {
        main.removeCallbacks(hudHideTask);
        hudTop.animate().alpha(1f).setDuration(180).start();
        if (!fullscreen) hint.animate().alpha(1f).setDuration(180).start();
        main.postDelayed(hudHideTask, HUD_HIDE_MS);
    }

    private void fadeHint() {
        if (shown && !offline) {
            hudTop.animate().alpha(0.35f).setDuration(400).start();
            hint.animate().alpha(0.28f).setDuration(400).start();
        }
    }

    // MARK: - Keys

    private boolean handleKey(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (gridMode && cameras.size() > 1 && shown) {
                    exitGridTo(index);
                } else {
                    dismiss();
                }
            }
            return true;
        }
        if (gridMode) return handleGridKey(code, e);

        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;
        if (ok) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() == 0) okLongHandled = false;
                if (e.getRepeatCount() > 0 && e.isLongPress() && !okLongHandled) {
                    okLongHandled = true;
                    openCurrentInVlc();
                }
            } else if (e.getAction() == KeyEvent.ACTION_UP && !okLongHandled) {
                fullscreen = !fullscreen;
                applyLayout();
                updateHints();
                showHintBriefly();
            }
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && cameras.size() > 1) {
                switchCamera((index - 1 + cameras.size()) % cameras.size());
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT && cameras.size() > 1) {
                switchCamera((index + 1) % cameras.size());
                return true;
            }
            if ((code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) && cameras.size() > 1) {
                enterGrid();
                return true;
            }
            if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO) {
                openCurrentInVlc();
                return true;
            }
            showHintBriefly();
        }
        return true;
    }

    private void openCurrentInVlc() {
        CameraConfig.Camera cam = current();
        keepLastFrame();
        dismiss();
        if (!openExternal(activity, cam, true)) {
            Toast.makeText(activity, Ui.tr("Install VLC to open this camera externally."), Toast.LENGTH_SHORT).show();
        }
    }

    private void switchCamera(int nextIndex) {
        if (nextIndex == index) return;
        keepLastFrame();
        stopStream();
        index = nextIndex;
        gridFocus = nextIndex;
        shown = false;
        offline = false;
        codecInfo = "";
        resInfo = "";
        startedAtMs = 0;
        nameLabel.setText(current().displayName());
        status.setText(Ui.tr("Connecting to the camera…"));
        status.setVisibility(View.VISIBLE);
        video.setAlpha(0f);
        liveBadge.setOffline(false);
        updateDots();
        updateMeta();
        applyVideoRotation(current().rotate, videoFrame.getWidth(), videoFrame.getHeight());
        showHintBriefly();
        if (surface != null) startStream();
    }

    // MARK: - 2x2 Grid Overview

    private void enterGrid() {
        if (cameras.size() <= 1) return;
        keepLastFrame();
        stopStream();
        gridMode = true;
        gridFocus = index;
        applyLayout();
        buildGridCells();
    }

    private void exitGridTo(int target) {
        stopGridThumbs();
        gridMode = false;
        index = Math.max(0, Math.min(target, cameras.size() - 1));
        shown = false;
        offline = false;
        codecInfo = "";
        resInfo = "";
        startedAtMs = 0;
        nameLabel.setText(current().displayName());
        status.setText(Ui.tr("Connecting to the camera…"));
        status.setVisibility(View.VISIBLE);
        video.setAlpha(0f);
        liveBadge.setOffline(false);
        updateDots();
        updateHints();
        updateMeta();
        applyLayout();
        showHintBriefly();
        main.removeCallbacks(tickTask);
        main.postDelayed(tickTask, 1000);
        if (surface != null) startStream();
    }

    private void buildGridCells() {
        stopGridThumbs();
        grid.removeAllViews();
        gridCells.clear();
        int count = Math.min(cameras.size(), 4);
        int cw = Math.round(740 * k);
        int ch = Math.round(cw * 9f / 16f);
        int margin = Math.round(16 * k);
        final int radius = Math.round(20 * k);

        for (int i = 0; i < count; i++) {
            final int ci = i;
            CameraConfig.Camera cam = cameras.get(i);
            FrameLayout cell = new FrameLayout(activity);
            cell.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                }
            });
            cell.setClipToOutline(true);

            ImageView img = new ImageView(activity);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            CameraThumb thumb = new CameraThumb(activity, cam);
            gridThumbs.add(thumb);
            Bitmap cached = thumb.cached();
            img.setImageBitmap(cached != null ? cached : CameraThumb.placeholder(cam.displayName(), CameraThumb.statusOf(cam.id)));
            cell.addView(img, new FrameLayout.LayoutParams(cw, ch));

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cw;
            lp.height = ch;
            lp.setMargins(margin, margin, margin, margin);
            grid.addView(cell, lp);
            gridCells.add(cell);

            thumb.refresh(true, bmp -> {
                if (!dismissed && gridMode && bmp != null) img.setImageBitmap(bmp);
            });
            cell.setOnClickListener(v -> exitGridTo(ci));
        }
        paintGridFocus();
    }

    private void paintGridFocus() {
        for (int i = 0; i < gridCells.size(); i++) {
            FrameLayout cell = gridCells.get(i);
            boolean f = i == gridFocus;
            cell.setScaleX(f ? 1.035f : 1f);
            cell.setScaleY(f ? 1.035f : 1f);
            cell.setElevation(f ? 18 * k : 4 * k);
            GradientDrawable border = new GradientDrawable();
            border.setCornerRadius(20 * k);
            border.setColor(Color.TRANSPARENT);
            border.setStroke(Math.round((f ? 5 : 2) * k), f ? 0xFFFFFFFF : 0x33FFFFFF);
            cell.setForeground(border);
        }
    }

    private boolean handleGridKey(int code, KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_UP) return true;
        int n = gridCells.size();
        if (n == 0) return true;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (gridFocus > 0) gridFocus--;
            paintGridFocus();
        } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (gridFocus + 1 < n) gridFocus++;
            paintGridFocus();
        } else if (code == KeyEvent.KEYCODE_DPAD_UP) {
            if (gridFocus >= 2) gridFocus -= 2;
            paintGridFocus();
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (gridFocus + 2 < n) gridFocus += 2;
            paintGridFocus();
        } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A) {
            exitGridTo(gridFocus);
        }
        return true;
    }

    private void stopGridThumbs() {
        for (CameraThumb t : gridThumbs) t.forget();
        gridThumbs.clear();
    }

    // MARK: - Surface & Stream Lifecycle

    private void keepLastFrame() {
        if (!shown || dismissed || frameListener == null) return;
        try {
            Bitmap b = video.getBitmap(640, 360);
            if (b != null) frameListener.onFrame(current().id, b);
        } catch (Exception e) {
            AppLog.w("camera popup snapshot: " + RtspClient.safeError(e));
        }
    }

    private void startStream() {
        stopStream();
        final int gen = ++streamGen;
        final CameraConfig.Camera cam = current().copy();
        playThread = new Thread(() -> playLoop(gen, cam), "camera-live");
        playThread.start();
    }

    private void stopStream() {
        streamGen++;
        RtspClient r = rtsp;
        if (r != null) r.cancel();
        Thread t = playThread;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1200);
            } catch (InterruptedException ignored) {
            }
        }
        playThread = null;
    }

    private void shutdown() {
        if (dismissed) return;
        dismissed = true;
        main.removeCallbacksAndMessages(null);
        stopGridThumbs();
        stopStream();
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        if (dismissed) return;
        surface = new Surface(st);
        applyVideoRotation(current().rotate, w, h);
        if (!gridMode) startStream();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        applyVideoRotation(current().rotate, w, h);
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        stopStream();
        if (surface != null) {
            surface.release();
            surface = null;
        }
        return true;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
        if (shown || gridMode) return;
        shown = true;
        offline = false;
        startedAtMs = System.currentTimeMillis();
        CameraThumb.Status cst = CameraThumb.statusOf(current().id);
        cst.online = true;
        cst.checked = true;
        cst.updatedAt = startedAtMs;
        cst.lastError = "";
        liveBadge.setOffline(false);
        video.animate().alpha(1f).setDuration(220).start();
        status.setVisibility(View.GONE);
        updateMeta();
        showHintBriefly();
    }

    /** Connects and streams with automatic reconnect/backoff until stopped or camera switched. */
    private void playLoop(int gen, CameraConfig.Camera cam) {
        int attempt = 0;
        while (!dismissed && gen == streamGen) {
            MediaCodec codec = null;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long[] first = {-1};
            try {
                RtspClient client = new RtspClient(cam.url);
                rtsp = client;
                final MediaCodec[] holder = {null};
                client.stream((data, ts, key) -> {
                    if (dismissed || gen != streamGen) return false;
                    if (holder[0] == null) {
                        MediaFormat f = MediaFormat.createVideoFormat(client.mime(), 1920, 1080);
                        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4 * 1024 * 1024);
                        f.setInteger(MediaFormat.KEY_MAX_WIDTH, 3840);
                        f.setInteger(MediaFormat.KEY_MAX_HEIGHT, 2160);
                        holder[0] = MediaCodec.createDecoderByType(client.mime());
                        holder[0].configure(f, surface, null, 0);
                        holder[0].start();
                        first[0] = ts;
                        final String cName = client.codecName();
                        final String rName = client.sdpResolution();
                        main.post(() -> {
                            if (gen != streamGen || dismissed) return;
                            codecInfo = cName;
                            if (!rName.isEmpty()) resInfo = rName;
                            updateMeta();
                        });
                    }
                    MediaCodec c = holder[0];
                    long pts = ((ts - first[0]) & 0xFFFFFFFFL) * 1_000_000L / 90_000L;
                    while (!dismissed && gen == streamGen) {
                        drain(c, info);
                        int i = c.dequeueInputBuffer(20_000);
                        if (i < 0) continue;
                        ByteBuffer buf = c.getInputBuffer(i);
                        buf.clear();
                        if (data.length > buf.capacity()) {
                            c.queueInputBuffer(i, 0, 0, pts, 0);
                            break;
                        }
                        buf.put(data);
                        c.queueInputBuffer(i, 0, data.length, pts, 0);
                        break;
                    }
                    drain(c, info);
                    return !dismissed && gen == streamGen;
                });
                codec = holder[0];
                attempt = 0;
            } catch (Exception e) {
                if (dismissed || gen != streamGen) break;
                final String err = RtspClient.safeError(e);
                AppLog.w("camera live (" + cam.id + "): " + err);
                CameraThumb.Status cst = CameraThumb.statusOf(cam.id);
                cst.online = false;
                cst.checked = true;
                cst.lastError = err;
                int wait = RETRY_MS[Math.min(attempt, RETRY_MS.length - 1)];
                attempt++;
                final int waitSec = Math.max(1, wait / 1000);
                main.post(() -> {
                    if (dismissed || gen != streamGen) return;
                    offline = true;
                    liveBadge.setOffline(true);
                    status.setText(Ui.trf("Reconnecting in {n} s…", "n", waitSec) + "\n" + err);
                    status.setVisibility(View.VISIBLE);
                    video.setAlpha(0f);
                });
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ignored) {
                    break;
                }
            } finally {
                if (codec != null) {
                    try { codec.stop(); } catch (Exception ignored) {}
                    codec.release();
                }
            }
        }
    }

    private static void drain(MediaCodec c, MediaCodec.BufferInfo info) {
        while (true) {
            int o = c.dequeueOutputBuffer(info, 0);
            if (o >= 0) c.releaseOutputBuffer(o, info.size > 0);
            else if (o != MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && o != MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) return;
        }
    }

    private static TextView text(Activity a, String s, float px, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        if (Ui.medium != null) t.setTypeface(Ui.medium);
        return t;
    }

    private static final class LiveBadge extends View {
        private final float k;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint t;
        private boolean offline;

        LiveBadge(Activity a, float k) {
            super(a);
            this.k = k;
            t = Ui.text(Ui.displaySemibold != null ? Ui.displaySemibold : Ui.semibold, 24 * k, 0xFFFFFFFF);
        }

        void setOffline(boolean off) {
            if (this.offline == off) return;
            this.offline = off;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setColor(offline ? 0xDD3A3A3C : 0xFFC5221F);
            c.drawRoundRect(new RectF(0, 0, w, h), 10 * k, 10 * k, p);
            p.setColor(offline ? 0xFFFF9F0A : 0xFFFFFFFF);
            c.drawCircle(22 * k, h / 2, 6.5f * k, p);
            c.drawText(offline ? "OFF" : "LIVE", 38 * k, h / 2 + Ui.halfCap(t), t);
        }
    }
}
