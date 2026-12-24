package io.freemytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.InetAddress;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen dark-glass CCTV management dialog for Settings -> CCTV Cameras:
 *  - Multi-camera list (add via phone QR code or TV keyboard, refresh all, 2x2 grid preview)
 *  - Per-camera editor (name, enable, main URL, sub-stream URL, HTTP snapshot URL, rotation, player,
 *    connection test with codec/auth/latency probe, live preview, QR edit, set primary, delete)
 *  - Global CCTV options (shelf mode, still refresh interval, auto-close timeout, default viewer, badges, names)
 */
final class CctvSettingsDialog {
    private static final int VIEW_LIST = 0, VIEW_EDIT = 1, VIEW_OPTIONS = 2, VIEW_QR = 3;

    private final Activity activity;
    private final Dialog dialog;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float k;

    private final LinearLayout headerBox;
    private final TextView titleView;
    private final TextView subtitleView;
    private final ScrollView scroll;
    private final LinearLayout listBox;
    private final LinearLayout qrBox;
    private final TextView hintView;

    private int mode = VIEW_LIST;
    private String editingId;
    private CameraPage qrPage;
    private CameraPopup livePopup;
    private volatile RtspClient probeClient;
    private String probeResult = "";
    private boolean probeBusy;
    private boolean deleteArmed;
    private final Runnable clearDelete = () -> { deleteArmed = false; render(); };

    static void show(Activity a) {
        new CctvSettingsDialog(a).open();
    }

    private CctvSettingsDialog(Activity a) {
        activity = a;
        int sw = a.getResources().getDisplayMetrics().widthPixels;
        k = sw / 1920f;

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xF50B0E15);
        root.setPadding(Math.round(96 * k), Math.round(60 * k), Math.round(96 * k), Math.round(48 * k));

        headerBox = new LinearLayout(a);
        headerBox.setOrientation(LinearLayout.VERTICAL);
        titleView = label(a, "", 48 * k, 0xFFF5F5F7, true);
        subtitleView = label(a, "", 24 * k, 0x99FFFFFF, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Math.round(8 * k);
        headerBox.addView(titleView);
        headerBox.addView(subtitleView, slp);
        root.addView(headerBox);

        FrameLayout content = new FrameLayout(a);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        clp.topMargin = Math.round(32 * k);
        clp.bottomMargin = Math.round(20 * k);
        root.addView(content, clp);

        scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        listBox = new LinearLayout(a);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        qrBox = new LinearLayout(a);
        qrBox.setOrientation(LinearLayout.VERTICAL);
        qrBox.setGravity(Gravity.CENTER);
        qrBox.setVisibility(View.GONE);
        content.addView(qrBox, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        hintView = label(a, "", 22 * k, 0x80FFFFFF, false);
        root.addView(hintView);

        dialog = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dialog.setOnKeyListener((d, code, e) -> {
            if ((code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) && e.getAction() == KeyEvent.ACTION_UP) {
                if (mode != VIEW_LIST) {
                    closeQr();
                    cancelProbe();
                    mode = VIEW_LIST;
                    editingId = null;
                    deleteArmed = false;
                    probeResult = "";
                    render();
                    return true;
                }
            }
            return false;
        });
        dialog.setOnDismissListener(d -> {
            closeQr();
            cancelProbe();
            if (livePopup != null && livePopup.isShowing()) livePopup.dismiss();
            main.removeCallbacksAndMessages(null);
        });
    }

    private void open() {
        render();
        dialog.show();
    }

    private void render() {
        main.removeCallbacks(clearDelete);
        if (mode == VIEW_QR) {
            scroll.setVisibility(View.GONE);
            qrBox.setVisibility(View.VISIBLE);
            return;
        }
        qrBox.setVisibility(View.GONE);
        scroll.setVisibility(View.VISIBLE);
        listBox.removeAllViews();

        if (mode == VIEW_LIST) renderList();
        else if (mode == VIEW_EDIT) renderEdit();
        else if (mode == VIEW_OPTIONS) renderOptions();

        if (listBox.getChildCount() > 0) listBox.getChildAt(0).requestFocus();
    }

    private void renderList() {
        List<CameraConfig.Camera> cams = CameraConfig.list(activity);
        boolean on = CameraConfig.enabled(activity);
        titleView.setText(Ui.tr("CCTV Cameras"));
        subtitleView.setText(cams.isEmpty()
                ? Ui.tr("Add up to 8 RTSP cameras to view live from your home screen.")
                : Ui.trf("{n} configured · Credentials stay private on this TV.", "n", cams.size()));
        hintView.setText(Ui.tr("OK  select      Back  close"));

        addRow(Ui.tr("CCTV cameras"), on ? Ui.tr("On") : Ui.tr("Off"), () -> {
            CameraConfig.setEnabled(activity, !on);
            render();
        });
        if (cams.size() < CameraConfig.MAX_CAMERAS) {
            addRow(Ui.tr("Add camera (QR code)"), Ui.tr("Phone setup"), () -> openQr(null));
            addRow(Ui.tr("Add camera (type URL)"), Ui.tr("Manual"), this::askAddCamera);
        }
        for (int i = 0; i < cams.size(); i++) {
            final CameraConfig.Camera cam = cams.get(i);
            CameraThumb.Status st = CameraThumb.statusOf(cam.id);
            String state = !cam.enabled ? Ui.tr("Off")
                    : st.checked ? (st.online ? "● " + Ui.tr("Online") : "● " + Ui.tr("Offline"))
                    : Ui.tr("Ready");
            String sub = cam.maskedHost() + " · " + state;
            addRow(cam.displayName(), sub, () -> {
                editingId = cam.id;
                probeResult = "";
                deleteArmed = false;
                mode = VIEW_EDIT;
                render();
            });
        }
        if (CameraConfig.active(activity).size() >= 2) {
            addRow(Ui.tr("Open 2x2 grid view"), Ui.tr("All cameras"), () -> {
                livePopup = CameraPopup.open(activity, CameraConfig.active(activity), 0, true, null);
            });
        }
        addRow(Ui.tr("Global CCTV settings"), CameraConfig.shelfModeLabel(CameraConfig.shelfMode(activity)), () -> {
            mode = VIEW_OPTIONS;
            render();
        });
        if (!cams.isEmpty()) {
            addRow(Ui.tr("Refresh all stills now"), "", () -> {
                int count = 0;
                for (CameraConfig.Camera cam : CameraConfig.active(activity)) {
                    count++;
                    final CameraThumb t = new CameraThumb(activity, cam);
                    t.refresh(true, bmp -> main.post(this::render));
                }
                Toast.makeText(activity, Ui.trf("Refreshing {n} camera(s)…", "n", count), Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void renderEdit() {
        final CameraConfig.Camera cam = CameraConfig.find(activity, editingId);
        if (cam == null) {
            mode = VIEW_LIST;
            render();
            return;
        }
        titleView.setText(cam.displayName());
        subtitleView.setText(cam.maskedHost() + (probeResult.isEmpty() ? "" : "   ·   " + probeResult));
        hintView.setText(Ui.tr("OK  edit / run      Back  camera list"));

        addRow(Ui.tr("Camera name"), cam.displayName(), () ->
                askText(Ui.tr("Camera name"), "Front Door", cam.name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, v -> {
                    cam.name = v.isEmpty() ? "Camera" : v;
                    CameraConfig.upsert(activity, cam);
                    render();
                }));

        addRow(Ui.tr("Enabled"), cam.enabled ? Ui.tr("On") : Ui.tr("Off"), () -> {
            cam.enabled = !cam.enabled;
            CameraConfig.upsert(activity, cam);
            render();
        });

        addRow(Ui.tr("Main RTSP URL"), cam.maskedHost(), () ->
                askText(Ui.tr("Main RTSP URL"), "rtsp://user:password@192.168.1.20:554/stream0", cam.url,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, v -> {
                            String norm = CameraConfig.normalizeUrl(v);
                            if (norm.isEmpty() || !CameraConfig.isValidStreamUrl(norm)) {
                                Toast.makeText(activity, Ui.tr("URL must start with rtsp:// or rtsps://"), Toast.LENGTH_SHORT).show();
                                return;
                            }
                            cam.url = norm;
                            CameraConfig.upsert(activity, cam);
                            CameraThumb.deleteCache(activity, cam.id);
                            render();
                        }));

        String subVal = cam.subUrl.isEmpty() ? Ui.tr("Auto") : RtspClient.displayHost(cam.subUrl);
        addRow(Ui.tr("Sub-stream URL"), subVal, () ->
                askText(Ui.tr("Sub-stream URL (blank = auto-detect)"), RtspClient.maskUrl(RtspClient.guessSubStream(cam.url)), cam.subUrl,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, v -> {
                            String norm = v.isEmpty() ? "" : CameraConfig.normalizeUrl(v);
                            if (!norm.isEmpty() && !CameraConfig.isValidStreamUrl(norm)) {
                                Toast.makeText(activity, Ui.tr("URL must start with rtsp:// or rtsps://"), Toast.LENGTH_SHORT).show();
                                return;
                            }
                            cam.subUrl = norm;
                            CameraConfig.upsert(activity, cam);
                            render();
                        }));

        String snapVal = cam.snapshotUrl.isEmpty() ? Ui.tr("Off") : RtspClient.displayHost(cam.snapshotUrl);
        addRow(Ui.tr("HTTP Snapshot URL"), snapVal, () ->
                askText(Ui.tr("HTTP Snapshot URL (optional)"), "http://192.168.1.20/snap.jpg", cam.snapshotUrl,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, v -> {
                            if (!CameraConfig.isValidSnapshotUrl(v)) {
                                Toast.makeText(activity, Ui.tr("Snapshot URL must start with http:// or https://"), Toast.LENGTH_SHORT).show();
                                return;
                            }
                            cam.snapshotUrl = v.trim();
                            CameraConfig.upsert(activity, cam);
                            render();
                        }));

        addRow(Ui.tr("Rotation"), cam.rotate + "°", () -> {
            int next = 0;
            for (int i = 0; i < CameraConfig.ROTATIONS.length; i++) {
                if (CameraConfig.ROTATIONS[i] == cam.rotate) {
                    next = CameraConfig.ROTATIONS[(i + 1) % CameraConfig.ROTATIONS.length];
                    break;
                }
            }
            cam.rotate = next;
            CameraConfig.upsert(activity, cam);
            render();
        });

        String viewerLabel = cam.player.isEmpty() ? Ui.tr("Global default") : CameraConfig.playerLabel(cam.player);
        addRow(Ui.tr("Viewer"), viewerLabel, () -> {
            String[] opts = {"", CameraConfig.PLAYER_POPUP, CameraConfig.PLAYER_FULLSCREEN, CameraConfig.PLAYER_VLC, CameraConfig.PLAYER_SYSTEM};
            int cur = 0;
            for (int i = 0; i < opts.length; i++) if (opts[i].equals(cam.player)) { cur = i; break; }
            cam.player = opts[(cur + 1) % opts.length];
            CameraConfig.upsert(activity, cam);
            render();
        });

        addRow(Ui.tr("Test connection"), probeBusy ? Ui.tr("Testing…") : Ui.tr("Run probe"), () -> runProbe(cam));

        addRow(Ui.tr("Preview live"), CameraConfig.playerLabel(cam.effectivePlayer(activity)), () -> {
            List<CameraConfig.Camera> one = new java.util.ArrayList<>();
            one.add(cam);
            livePopup = CameraPopup.open(activity, one, 0, false, null);
        });

        addRow(Ui.tr("Edit via QR code"), Ui.tr("Phone"), () -> openQr(cam));

        addRow(Ui.tr("Set as primary camera"), Ui.tr("Move first"), () -> {
            CameraConfig.moveToFirst(activity, cam.id);
            Toast.makeText(activity, Ui.tr("Moved to primary slot."), Toast.LENGTH_SHORT).show();
            mode = VIEW_LIST;
            render();
        });

        addRow(deleteArmed ? Ui.tr("Press OK again to delete") : Ui.tr("Delete camera"), "", () -> {
            if (!deleteArmed) {
                deleteArmed = true;
                main.postDelayed(clearDelete, 4000);
                render();
                return;
            }
            deleteArmed = false;
            CameraConfig.delete(activity, cam.id);
            mode = VIEW_LIST;
            editingId = null;
            render();
        }, true);
    }

    private void renderOptions() {
        titleView.setText(Ui.tr("Global CCTV settings"));
        subtitleView.setText(Ui.tr("Applies to all cameras unless overridden individually."));
        hintView.setText(Ui.tr("OK  cycle option      Back  camera list"));

        String shelfMode = CameraConfig.shelfMode(activity);
        addRow(Ui.tr("Shelf display"), CameraConfig.shelfModeLabel(shelfMode), () -> {
            String next = nextIn(CameraConfig.SHELF_MODES, shelfMode);
            CameraConfig.setShelfMode(activity, next);
            render();
        });

        int ref = CameraConfig.refreshSec(activity);
        addRow(Ui.tr("Still refresh interval"), CameraConfig.refreshLabel(ref), () -> {
            CameraConfig.setRefreshSec(activity, nextInt(CameraConfig.REFRESH_OPTIONS, ref));
            render();
        });

        int autoClose = CameraConfig.autoCloseSec(activity);
        addRow(Ui.tr("Live popup auto-close"), CameraConfig.autoCloseLabel(autoClose), () -> {
            CameraConfig.setAutoCloseSec(activity, nextInt(CameraConfig.AUTO_CLOSE_OPTIONS, autoClose));
            render();
        });

        String defPlayer = CameraConfig.defaultPlayer(activity);
        addRow(Ui.tr("Default viewer"), CameraConfig.playerLabel(defPlayer), () -> {
            CameraConfig.setDefaultPlayer(activity, nextIn(CameraConfig.PLAYERS, defPlayer));
            render();
        });

        boolean badge = CameraConfig.showStatusBadge(activity);
        addRow(Ui.tr("Status badge on tile"), badge ? Ui.tr("On") : Ui.tr("Off"), () -> {
            CameraConfig.setShowStatusBadge(activity, !badge);
            render();
        });

        boolean names = CameraConfig.showNameOnTile(activity);
        addRow(Ui.tr("Camera name on tile"), names ? Ui.tr("On") : Ui.tr("Off"), () -> {
            CameraConfig.setShowNameOnTile(activity, !names);
            render();
        });
    }

    private void runProbe(CameraConfig.Camera cam) {
        if (probeBusy) return;
        cancelProbe();
        probeBusy = true;
        probeResult = Ui.tr("Testing…");
        render();
        new Thread(() -> {
            RtspClient client = new RtspClient(cam.url);
            probeClient = client;
            RtspClient.ProbeResult r = client.probe(12_000);
            probeClient = null;
            CameraThumb.Status st = CameraThumb.statusOf(cam.id);
            st.checked = true;
            st.online = r.ok;
            if (r.ok) {
                st.updatedAt = System.currentTimeMillis();
                st.lastError = "";
            } else {
                st.lastError = r.error;
            }
            String summary = r.ok
                    ? String.format(Locale.ROOT, "OK · %s · %s · %d ms",
                        r.codec + (r.resolution.isEmpty() ? "" : " " + r.resolution), r.authType, r.latencyMs)
                    : Ui.tr("Failed") + ": " + r.error;
            main.post(() -> {
                probeBusy = false;
                probeResult = summary;
                if (dialog.isShowing() && mode == VIEW_EDIT) render();
                Toast.makeText(activity, summary, Toast.LENGTH_LONG).show();
            });
        }, "cctv-probe").start();
    }

    private void cancelProbe() {
        RtspClient c = probeClient;
        if (c != null) c.cancel();
        probeClient = null;
        probeBusy = false;
    }

    private void openQr(CameraConfig.Camera editing) {
        closeQr();
        InetAddress lan = KeyPage.lanAddress(activity);
        if (lan == null) {
            Toast.makeText(activity, Ui.tr("No local Wi-Fi or Ethernet address found."), Toast.LENGTH_LONG).show();
            return;
        }
        try {
            qrPage = new CameraPage(lan, editing, new CameraPage.Listener() {
                @Override public String accept(CameraConfig.Camera camera) {
                    CameraConfig.upsert(activity, camera);
                    main.post(() -> {
                        Toast.makeText(activity, Ui.trf("Saved {name}.", "name", camera.displayName()), Toast.LENGTH_SHORT).show();
                        closeQr();
                        mode = VIEW_LIST;
                        editingId = null;
                        render();
                    });
                    return null;
                }

                @Override public void closed(CameraPage page, boolean expired) {
                    if (expired) {
                        main.post(() -> {
                            if (dialog.isShowing() && mode == VIEW_QR) {
                                mode = VIEW_LIST;
                                render();
                            }
                        });
                    }
                }
            });
        } catch (Exception e) {
            Toast.makeText(activity, Ui.tr("Could not start setup page."), Toast.LENGTH_SHORT).show();
            return;
        }
        mode = VIEW_QR;
        titleView.setText(editing == null ? Ui.tr("Add camera via phone") : Ui.tr("Edit camera via phone"));
        subtitleView.setText(Ui.tr("Scan with your phone camera on the same Wi-Fi."));
        hintView.setText(Ui.tr("Back  cancel"));

        qrBox.removeAllViews();
        Bitmap qrBmp = renderQr(qrPage.url, Math.round(380 * k));
        if (qrBmp != null) {
            FrameLayout frame = new FrameLayout(activity);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFFFFFFFF);
            bg.setCornerRadius(24 * k);
            frame.setBackground(bg);
            int pad = Math.round(22 * k);
            frame.setPadding(pad, pad, pad, pad);
            ImageView iv = new ImageView(activity);
            iv.setImageBitmap(qrBmp);
            frame.addView(iv, new FrameLayout.LayoutParams(Math.round(380 * k), Math.round(380 * k)));
            qrBox.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        TextView urlTv = label(activity, qrPage.url, 26 * k, 0xE6FFFFFF, true);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = Math.round(26 * k);
        qrBox.addView(urlTv, ulp);
        render();
    }

    private void closeQr() {
        if (qrPage != null) {
            qrPage.close();
            qrPage = null;
        }
    }

    private void askAddCamera() {
        askText(Ui.tr("Camera RTSP URL"), "rtsp://admin:password@192.168.1.20:554/stream0", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, v -> {
                    String url = CameraConfig.normalizeUrl(v);
                    if (url.isEmpty() || !CameraConfig.isValidStreamUrl(url)) {
                        Toast.makeText(activity, Ui.tr("URL must start with rtsp:// or rtsps://"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String name = Ui.trf("Camera {n}", "n", CameraConfig.list(activity).size() + 1);
                    CameraConfig.Camera cam = new CameraConfig.Camera(CameraConfig.newId(), name, url);
                    CameraConfig.upsert(activity, cam);
                    editingId = cam.id;
                    mode = VIEW_EDIT;
                    probeResult = "";
                    render();
                });
    }

    private void askText(String title, String hint, String initial, int inputType, java.util.function.Consumer<String> onSave) {
        final EditText et = new EditText(activity);
        et.setInputType(inputType);
        et.setHint(hint);
        et.setText(initial == null ? "" : initial);
        et.setSelection(et.getText().length());
        et.setSingleLine(true);
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(et)
                .setPositiveButton(Ui.tr("Save"), (d, w) -> onSave.accept(et.getText().toString().trim()))
                .setNegativeButton(Ui.tr("Cancel"), null)
                .show();
    }

    private void addRow(String title, String value, Runnable action) {
        addRow(title, value, action, false);
    }

    private void addRow(String title, String value, Runnable action, boolean danger) {
        final LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setPadding(Math.round(32 * k), Math.round(20 * k), Math.round(32 * k), Math.round(20 * k));

        final TextView t = label(activity, title, 28 * k, danger ? 0xFFFF6B6B : 0xF2FFFFFF, true);
        final TextView v = label(activity, value, 24 * k, 0x99FFFFFF, false);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable paint = () -> {
            boolean f = row.hasFocus();
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(16 * k);
            bg.setColor(f ? (danger ? 0xFFFF453A : 0xFFF5F5F7) : 0x1AFFFFFF);
            row.setBackground(bg);
            t.setTextColor(f ? (danger ? 0xFFFFFFFF : 0xFF141416) : (danger ? 0xFFFF6B6B : 0xF2FFFFFF));
            v.setTextColor(f ? (danger ? 0xE6FFFFFF : 0x99141416) : 0x99FFFFFF);
        };
        paint.run();
        row.setOnFocusChangeListener((view, has) -> paint.run());
        row.setOnClickListener(view -> action.run());

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Math.round(10 * k);
        listBox.addView(row, lp);
    }

    private static TextView label(Activity a, String text, float px, int color, boolean bold) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        if (bold && Ui.displaySemibold != null) tv.setTypeface(Ui.displaySemibold);
        else if (Ui.regular != null) tv.setTypeface(Ui.regular);
        return tv;
    }

    private static String nextIn(String[] arr, String cur) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(cur)) return arr[(i + 1) % arr.length];
        return arr[0];
    }

    private static int nextInt(int[] arr, int cur) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == cur) return arr[(i + 1) % arr.length];
        return arr[0];
    }

    private static Bitmap renderQr(String text, int size) {
        try {
            boolean[][] m = Qr.encode(text);
            int n = m.length, quiet = 4, total = n + quiet * 2;
            int cell = Math.max(1, size / total);
            int dim = cell * total;
            Bitmap bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(bmp);
            c.drawColor(Color.WHITE);
            android.graphics.Paint p = new android.graphics.Paint();
            p.setColor(Color.BLACK);
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    if (m[y][x]) {
                        int left = (x + quiet) * cell;
                        int top = (y + quiet) * cell;
                        c.drawRect(left, top, left + cell, top + cell, p);
                    }
                }
            }
            return bmp;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
