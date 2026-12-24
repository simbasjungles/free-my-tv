package io.freemytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Full-screen dark-glass TV Status, Care Actions, Control Page (LAN Dashboard), and Extras dialog (Greeting name,
 * offline Prayer times with 6 methods + Hanafi Asr, optional daily Exchange rates).
 */
final class TvStatusDialog {
    private final Activity activity;
    private final Dialog dialog;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float k;

    private final LinearLayout statsRow;
    private final LinearLayout listBox;
    private boolean rebootArmed;
    private final Runnable clearReboot = () -> { rebootArmed = false; renderRows(); };
    private final Runnable refreshTask = new Runnable() {
        @Override public void run() {
            if (!dialog.isShowing()) return;
            TvStatus.sampleCpu(activity);
            renderStats();
            main.postDelayed(this, 3000);
        }
    };

    static void show(Activity a) {
        new TvStatusDialog(a).open();
    }

    private TvStatusDialog(Activity a) {
        activity = a;
        int sw = a.getResources().getDisplayMetrics().widthPixels;
        k = sw / 1920f;

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xF50B0E15);
        root.setPadding(Math.round(96 * k), Math.round(56 * k), Math.round(96 * k), Math.round(44 * k));

        TextView title = label(a, Ui.tr("TV Status"), 48 * k, 0xFFF5F5F7, true);
        TextView sub = label(a, Build.MODEL + " · Android " + Build.VERSION.RELEASE, 24 * k, 0x99FFFFFF, false);
        root.addView(title);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Math.round(6 * k);
        root.addView(sub, slp);

        statsRow = new LinearLayout(a);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = Math.round(28 * k);
        stlp.bottomMargin = Math.round(24 * k);
        root.addView(statsRow, stlp);

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        listBox = new LinearLayout(a);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = label(a, Ui.tr("OK  run / edit      Back  close"), 22 * k, 0x80FFFFFF, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Math.round(16 * k);
        root.addView(hint, hlp);

        dialog = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(root);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        dialog.setOnDismissListener(d -> main.removeCallbacksAndMessages(null));
    }

    private void open() {
        TvStatus.sampleCpu(activity);
        renderStats();
        renderRows();
        dialog.show();
        main.postDelayed(refreshTask, 2500);
    }

    private void renderStats() {
        statsRow.removeAllViews();
        TvStatus.Stats st = TvStatus.read(activity);
        int memPct = st.memTotal > 0 ? (int) Math.round(100.0 * st.memUsed / st.memTotal) : 0;
        int diskPct = st.diskTotal > 0 ? (int) Math.round(100.0 * (st.diskTotal - st.diskFree) / st.diskTotal) : 0;
        addStatCard(Ui.tr("Memory"), memPct + "% · " + TvStatus.gb(st.memUsed),
                Ui.trf("App share: {mb} MB", "mb", Math.round(st.memOurs / 1048576.0)), memPct, memPct >= 85);
        addStatCard(Ui.tr("Storage"), TvStatus.gb(st.diskFree) + " " + Ui.tr("free"),
                diskPct + "% " + Ui.tr("used"), diskPct, diskPct >= 90);
        addStatCard(Ui.tr("Uptime"), TvStatus.upFor(st.uptime),
                st.cpuPercent >= 0 ? Ui.trf("CPU: {n}%", "n", st.cpuPercent) : Ui.tr("CPU: sampling…"), -1, false);
        addStatCard(Ui.tr("Network"), TvStatus.signalLabel(st),
                st.wired ? "Ethernet" : (st.signalBars + "/4"), -1, false);
    }

    private void addStatCard(String head, String value, String sub, int pct, boolean warn) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x1AFFFFFF);
        bg.setCornerRadius(18 * k);
        bg.setStroke(Math.max(1, Math.round(1 * k)), 0x22FFFFFF);
        card.setBackground(bg);
        card.setPadding(Math.round(24 * k), Math.round(20 * k), Math.round(24 * k), Math.round(20 * k));
        card.addView(label(activity, head.toUpperCase(), 18 * k, 0x80FFFFFF, true));
        TextView v = label(activity, value, 26 * k, 0xFFF5F5F7, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Math.round(6 * k);
        card.addView(v, vlp);
        TextView s = label(activity, sub, 19 * k, 0x99FFFFFF, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Math.round(4 * k);
        card.addView(s, slp);
        if (pct >= 0) {
            View barTrack = new View(activity);
            GradientDrawable tb = new GradientDrawable();
            tb.setColor(0x33FFFFFF);
            tb.setCornerRadius(4 * k);
            barTrack.setBackground(tb);
            LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(6 * k));
            btlp.topMargin = Math.round(10 * k);
            card.addView(barTrack, btlp);
            // Simple visual indicator via bar color on track border/fill using weighted child
            LinearLayout track = new LinearLayout(activity);
            track.setOrientation(LinearLayout.HORIZONTAL);
            track.setBackground(tb);
            View fill = new View(activity);
            GradientDrawable fb = new GradientDrawable();
            fb.setColor(warn ? 0xFFFF9F0A : 0xFF30D158);
            fb.setCornerRadius(4 * k);
            fill.setBackground(fb);
            int p = Math.max(0, Math.min(100, pct));
            track.addView(fill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, p));
            track.addView(new View(activity), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100 - p));
            card.removeView(barTrack);
            card.addView(track, btlp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Math.round(14 * k);
        statsRow.addView(card, lp);
    }

    private void renderRows() {
        main.removeCallbacks(clearReboot);
        listBox.removeAllViews();

        // Care actions
        addSection(Ui.tr("TV CARE"));
        addRow(Ui.tr("Free memory"), Ui.tr("Stop background apps"), () -> {
            TvStatus.runCare(activity, "free", res -> {
                String msg = res.startsWith("!") ? Ui.tr("ADB unavailable") : Ui.trf("Stopped {n} background apps.", "n", res);
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
                renderStats();
            });
        }, false);
        addRow(Ui.tr("Clear caches"), Ui.tr("Keep sign-ins"), () -> {
            TvStatus.runCare(activity, "cache", res -> {
                Toast.makeText(activity, res.startsWith("!") ? Ui.tr("ADB unavailable") : Ui.tr("Caches cleared."), Toast.LENGTH_SHORT).show();
                renderStats();
            });
        }, false);
        addRow(Ui.tr("Restart home screen"), "", () -> TvStatus.runCare(activity, "home", null), false);
        addRow(rebootArmed ? Ui.tr("Press OK again to reboot TV") : Ui.tr("Reboot TV"), Ui.tr("About 40 s"), () -> {
            if (!rebootArmed) {
                rebootArmed = true;
                main.postDelayed(clearReboot, 4000);
                renderRows();
                return;
            }
            rebootArmed = false;
            TvStatus.runCare(activity, "reboot", null);
        }, true);

        // LAN Control Dashboard
        addSection(Ui.tr("CONTROL PAGE"));
        boolean dashOn = Prefs.dashboard();
        String addr = Dashboard.address(activity);
        addRow(Ui.tr("Phone control page"), dashOn ? (addr.isEmpty() ? Ui.tr("No Wi-Fi") : addr) : Ui.tr("Off"), () -> {
            Prefs.setDashboard(!dashOn);
            if (!dashOn) Toast.makeText(activity, Ui.tr("Open the address on your phone after returning home."), Toast.LENGTH_LONG).show();
            else Dashboard.stopServer();
            renderRows();
        }, false);
        if (dashOn) {
            addRow(Ui.tr("Pairing code"), Dashboard.code(activity) + " · " + Ui.tr("OK resets"), () -> {
                String next = Dashboard.resetPairing(activity);
                Toast.makeText(activity, Ui.trf("New pairing code: {code}", "code", next), Toast.LENGTH_LONG).show();
                renderRows();
            }, false);
        }

        // Extras from weatherglass-tv
        addSection(Ui.tr("EXTRAS"));
        String gName = Prefs.greetingName();
        addRow(Ui.tr("Greeting name"), gName.isEmpty() ? Ui.tr("None") : gName, () ->
                askText(Ui.tr("Greeting name"), "Alex", gName, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, v -> {
                    Prefs.setGreetingName(v);
                    renderRows();
                }), false);

        boolean pOn = Prefs.prayerTimes();
        addRow(Ui.tr("Prayer times"), pOn ? PrayerTimes.methodLabel(Prefs.prayerMethod()) : Ui.tr("Off"), () -> {
            Prefs.setPrayerTimes(!pOn);
            renderRows();
        }, false);
        if (pOn) {
            String method = Prefs.prayerMethod();
            addRow(Ui.tr("Prayer method"), PrayerTimes.methodLabel(method), () -> {
                String next = PrayerTimes.METHODS[0];
                for (int i = 0; i < PrayerTimes.METHODS.length; i++) {
                    if (PrayerTimes.METHODS[i].equals(method)) {
                        next = PrayerTimes.METHODS[(i + 1) % PrayerTimes.METHODS.length];
                        break;
                    }
                }
                Prefs.setPrayerMethod(next);
                renderRows();
            }, false);
            boolean hanafi = Prefs.prayerHanafi();
            addRow(Ui.tr("Asr calculation"), hanafi ? Ui.tr("Hanafi") : Ui.tr("Shafi'i / Standard"), () -> {
                Prefs.setPrayerHanafi(!hanafi);
                renderRows();
            }, false);
        }

        String rates = Prefs.rates();
        addRow(Ui.tr("Exchange rates"), rates.isEmpty() ? Ui.tr("Off") : rates, () ->
                askText(Ui.tr("Currencies (comma separated)"), "USD,EUR,GBP,JPY", rates,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, v -> {
                            Prefs.setRates(v);
                            ExchangeRates.invalidate();
                            renderRows();
                        }), false);

        if (listBox.getChildCount() > 1) listBox.getChildAt(1).requestFocus();
    }

    private void addSection(String name) {
        TextView tv = label(activity, name, 18 * k, 0x73FFFFFF, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(18 * k);
        lp.bottomMargin = Math.round(8 * k);
        lp.leftMargin = Math.round(8 * k);
        listBox.addView(tv, lp);
    }

    private void addRow(String title, String value, Runnable action, boolean danger) {
        final LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setPadding(Math.round(30 * k), Math.round(16 * k), Math.round(30 * k), Math.round(16 * k));

        final TextView t = label(activity, title, 26 * k, danger ? 0xFFFF6B6B : 0xF2FFFFFF, true);
        final TextView v = label(activity, value, 22 * k, 0x99FFFFFF, false);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable paint = () -> {
            boolean f = row.hasFocus();
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(14 * k);
            bg.setColor(f ? (danger ? 0xFFFF453A : 0xFFF5F5F7) : 0x1AFFFFFF);
            row.setBackground(bg);
            t.setTextColor(f ? (danger ? 0xFFFFFFFF : 0xFF141416) : (danger ? 0xFFFF6B6B : 0xF2FFFFFF));
            v.setTextColor(f ? (danger ? 0xE6FFFFFF : 0x99141416) : 0x99FFFFFF);
        };
        paint.run();
        row.setOnFocusChangeListener((view, has) -> paint.run());
        row.setOnClickListener(view -> action.run());

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Math.round(8 * k);
        listBox.addView(row, lp);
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

    private static TextView label(Activity a, String text, float px, int color, boolean bold) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        if (bold && Ui.displaySemibold != null) tv.setTypeface(Ui.displaySemibold);
        else if (Ui.regular != null) tv.setTypeface(Ui.regular);
        return tv;
    }
}
