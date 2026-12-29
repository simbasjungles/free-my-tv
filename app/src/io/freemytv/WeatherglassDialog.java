package io.freemytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Full-screen dark-glass Theme & Sky Preview settings dialog porting Weatherglass TV's visual controls:
 *  - Theme: Original (Free My TV) / Live wallpaper (Ink mountains) / Lite (low-RAM static aurora)
 *  - Motion (clouds, rain, lightning, raindrops on glass)
 *  - Sky preview: Weather & Time of day
 *  - Wallpaper look (Auto / Light / Dark)
 *  - Glass style (Frosted / Transparent)
 *  - Clock widget size (Small / Medium / Large)
 *  - Greeting name, Prayer times (6 methods + Hanafi Asr), Exchange rates
 */
final class WeatherglassDialog {
    private final Activity activity;
    private final Dialog dialog;
    private final float k;
    private final LinearLayout listBox;
    private final TextView subtitleView;

    static void show(Activity a) {
        new WeatherglassDialog(a).open();
    }

    private WeatherglassDialog(Activity a) {
        activity = a;
        int sw = a.getResources().getDisplayMetrics().widthPixels;
        k = sw / 1920f;

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xF50B0E15);
        root.setPadding(Math.round(96 * k), Math.round(56 * k), Math.round(96 * k), Math.round(44 * k));

        root.addView(label(a, Ui.tr("Weatherglass Theme"), 48 * k, 0xFFF5F5F7, true));
        subtitleView = label(a, "", 24 * k, 0x99FFFFFF, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Math.round(6 * k);
        slp.bottomMargin = Math.round(24 * k);
        root.addView(subtitleView, slp);

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        listBox = new LinearLayout(a);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = label(a, Ui.tr("OK  cycle / edit      Back  close"), 22 * k, 0x80FFFFFF, false);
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
    }

    private void open() {
        render();
        dialog.show();
    }

    private void render() {
        listBox.removeAllViews();
        String wp = Prefs.wallpaper();
        subtitleView.setText("ink".equals(wp)
                ? Ui.tr("Painted ink mountains that follow your real weather and sun.")
                : "lite".equals(wp)
                ? Ui.tr("Low-memory static aurora with live RAM, storage, and CPU stats.")
                : Ui.tr("Classic Free My TV home screen with picks and backdrops."));

        addSection(Ui.tr("THEME"));
        addRow(Ui.tr("Home screen theme"), wallpaperLabel(wp), () -> {
            Prefs.setWallpaper(nextIn(Prefs.WALLPAPERS, wp));
            render();
        });

        if ("ink".equals(wp)) {
            boolean motion = Prefs.wallpaperMotion();
            addRow(Ui.tr("Sky motion"), motion ? Ui.tr("On") : Ui.tr("Off"), () -> {
                Prefs.setWallpaperMotion(!motion);
                render();
            });
            String look = Prefs.liveLook();
            addRow(Ui.tr("Wallpaper look"), lookLabel(look), () -> {
                Prefs.setLiveLook(nextIn(Prefs.LIVE_LOOKS, look));
                render();
            });
            String glass = Prefs.glassStyle();
            addRow(Ui.tr("Glass style"), "clear".equals(glass) ? Ui.tr("Transparent") : Ui.tr("Frosted"), () -> {
                Prefs.setGlassStyle(nextIn(Prefs.GLASS_STYLES, glass));
                render();
            });

            addSection(Ui.tr("SKY PREVIEW"));
            String sw = Prefs.skyWeather();
            addRow(Ui.tr("Preview weather"), weatherLabel(sw), () -> {
                Prefs.setSkyWeather(nextIn(Prefs.SKY_WEATHERS, sw));
                render();
            });
            String st = Prefs.skyTime();
            addRow(Ui.tr("Preview time of day"), timeLabel(st), () -> {
                Prefs.setSkyTime(nextIn(Prefs.SKY_TIMES, st));
                render();
            });
        }

        if (!"original".equals(wp)) {
            String cs = Prefs.clockWidgetSize();
            addRow(Ui.tr("Clock widget size"), sizeLabel(cs), () -> {
                Prefs.setClockWidgetSize(nextIn(Prefs.CLOCK_SIZES, cs));
                render();
            });
        }

        addSection(Ui.tr("WIDGETS & PERSONAL"));
        String gName = Prefs.greetingName();
        addRow(Ui.tr("Greeting name"), gName.isEmpty() ? Ui.tr("None") : gName, () ->
                askText(Ui.tr("Greeting name"), "Alex", gName, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, v -> {
                    Prefs.setGreetingName(v);
                    render();
                }));

        boolean pOn = Prefs.prayerTimes();
        addRow(Ui.tr("Prayer times"), pOn ? PrayerTimes.methodLabel(Prefs.prayerMethod()) : Ui.tr("Off"), () -> {
            Prefs.setPrayerTimes(!pOn);
            render();
        });
        if (pOn) {
            String method = Prefs.prayerMethod();
            addRow(Ui.tr("Prayer method"), PrayerTimes.methodLabel(method), () -> {
                Prefs.setPrayerMethod(nextIn(PrayerTimes.METHODS, method));
                render();
            });
            boolean hanafi = Prefs.prayerHanafi();
            addRow(Ui.tr("Asr calculation"), hanafi ? Ui.tr("Hanafi") : Ui.tr("Shafi'i / Standard"), () -> {
                Prefs.setPrayerHanafi(!hanafi);
                render();
            });
        }

        String rates = Prefs.rates();
        addRow(Ui.tr("Exchange rates"), rates.isEmpty() ? Ui.tr("Off") : rates, () ->
                askText(Ui.tr("Currencies (comma separated)"), "USD,EUR,GBP,JPY", rates,
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, v -> {
                            Prefs.setRates(v);
                            ExchangeRates.invalidate();
                            render();
                        }));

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

    private void addRow(String title, String value, Runnable action) {
        final LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setPadding(Math.round(30 * k), Math.round(16 * k), Math.round(30 * k), Math.round(16 * k));

        final TextView t = label(activity, title, 26 * k, 0xF2FFFFFF, true);
        final TextView v = label(activity, value, 22 * k, 0x99FFFFFF, false);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable paint = () -> {
            boolean f = row.hasFocus();
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(14 * k);
            bg.setColor(f ? 0xFFF5F5F7 : 0x1AFFFFFF);
            row.setBackground(bg);
            t.setTextColor(f ? 0xFF141416 : 0xF2FFFFFF);
            v.setTextColor(f ? 0x99141416 : 0x99FFFFFF);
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

    private static String wallpaperLabel(String wp) {
        if ("ink".equals(wp)) return Ui.tr("Live wallpaper");
        if ("lite".equals(wp)) return Ui.tr("Lite (low memory)");
        return Ui.tr("Original");
    }

    private static String lookLabel(String v) {
        if ("light".equals(v)) return Ui.tr("Light");
        if ("dark".equals(v)) return Ui.tr("Dark");
        return Ui.tr("Auto");
    }

    private static String sizeLabel(String v) {
        if ("small".equals(v)) return Ui.tr("Small");
        if ("medium".equals(v)) return Ui.tr("Medium");
        return Ui.tr("Large");
    }

    private static String weatherLabel(String v) {
        if ("clear".equals(v)) return Ui.tr("Clear");
        if ("partly".equals(v)) return Ui.tr("Partly cloudy");
        if ("cloudy".equals(v)) return Ui.tr("Cloudy");
        if ("drizzle".equals(v)) return Ui.tr("Drizzle");
        if ("rain".equals(v)) return Ui.tr("Rain");
        if ("storm".equals(v)) return Ui.tr("Thunderstorm");
        if ("haze".equals(v)) return Ui.tr("Haze");
        return Ui.tr("Live weather");
    }

    private static String timeLabel(String v) {
        if ("sunrise".equals(v)) return Ui.tr("Sunrise");
        if ("morning".equals(v)) return Ui.tr("Morning");
        if ("noon".equals(v)) return Ui.tr("Noon");
        if ("afternoon".equals(v)) return Ui.tr("Afternoon");
        if ("golden".equals(v)) return Ui.tr("Golden hour");
        if ("sunset".equals(v)) return Ui.tr("Sunset");
        if ("dusk".equals(v)) return Ui.tr("Dusk");
        if ("night".equals(v)) return Ui.tr("Night");
        return Ui.tr("Live time");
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
}
