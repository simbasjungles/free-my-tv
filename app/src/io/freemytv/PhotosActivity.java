package io.freemytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * My Photos (Home Settings > My Photos > OK): every photo in a grid, in the screensaver's order. On a photo, OK opens
 * what can be done with it: in the screensaver or not, behind the home screen, move it, see it whole, remove it. The
 * row above holds Import photos (from a phone, PhotoPage), how long each one shows, whether they're shuffled, the home
 * screen's background and Remove all. The choices are Photos' (choices.txt). Thumbnails are small (RGB_565, at most about 12 MB of them), decoded one at a
 * time in the background, and all of it goes when the screen closes. TalkBack reads it (Spoken) and a mouse clicks it,
 * as in the settings it opens from. It runs in :home, whose crashes the watchdog counts: nothing may escape here.
 */
public class PhotosActivity extends Activity {
    private PhotosView view;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        view = new PhotosView(this);
        setContentView(view);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (view.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    /** Leaving (Home, another app): closed, so its thumbnails don't stay in memory behind. */
    @Override protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish();
    }

    @Override protected void onDestroy() {
        view.closePhone();   // the phone's page closes with the screen (onStop finishes it)
        view.release();
        super.onDestroy();
    }

    static final class PhotosView extends View {
        private static final int COLS = 5, VISIBLE_ROWS = 3;
        private static final float CELL_W = 328, CELL_H = 184.5f, GAP_X = 28, GAP_Y = 34, GRID_TOP = 322, OPTIONS_Y = 178;
        private static final int AMBER = 0xFFFFC266, INK = 0xFF1C1C1E;
        /** The options row's buttons. */
        private static final int O_PHONE = 0, O_SLIDE = 1, O_ORDER = 2, O_HOME = 3, O_REMOVE = 4, OPTIONS = 5;
        /** The menu on a photo. */
        private static final int M_SAVER = 0, M_HOME = 1, M_MOVE = 2, M_VIEW = 3, M_REMOVE = 4, MENU = 5;

        private final Activity activity;
        private final float k;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final LruCache<String, Thumb> thumbs = new LruCache<String, Thumb>(12 * 1024 * 1024) {
            @Override protected int sizeOf(String key, Thumb t) { return t.bitmap.getByteCount(); }
            @Override protected void entryRemoved(boolean evicted, String key, Thumb old, Thumb now) {
                if (old != null && old != now) old.bitmap.recycle();
            }
        };
        private final Set<String> loading = new HashSet<>();
        /** Photos whose thumbnail couldn't be read: not asked again at every redraw (their cell stays plain). */
        private final Set<String> unreadable = new HashSet<>();

        private List<File> photos = new ArrayList<>();
        /** -1: the options row; else the photo's index. */
        private int focus;
        private int option;
        private int scrollRow;
        private boolean menuOpen;
        private int menuFocus;
        /** Moving the focused photo: the order before (Back puts it back). */
        private List<File> moveFrom;
        private Bitmap whole;
        private boolean viewing;
        /** Counts View's requests: only the newest one's photo is shown (closed and opened again before it came). */
        private int wholeAsked;
        private boolean released;
        /** Import photos: the page the QR code opens (PhotoPage), its code, an error instead, and how many came. */
        private PhotoPage phone;
        private Bitmap qr;
        private String phoneError;
        /** First what will happen: OK starts the page, Cancel (or Back) doesn't. */
        private boolean phoneIntro, introCancel;
        private int arrived;
        private final Paint qrPaint = new Paint();   // no filtering: the modules stay sharp
        /** Where the overlay's buttons were last drawn (OK and Cancel, or the one Close/Done), and its card. */
        private final RectF[] phoneButton = {new RectF(), new RectF()};
        private final RectF phoneBox = new RectF();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint background = new Paint();
        private final Paint title, count, optionLabel, optionValue, hint, badge, menuLabel, menuValue, empty, arrivedPaint, urlPaint;
        private final RectF cell = new RectF(), rect = new RectF();
        private final Matrix matrix = new Matrix();
        /**
         * TalkBack's items: the row's buttons are 1 to OPTIONS, a photo ID_PHOTO + its index, a menu row ID_MENU + its own,
         * Import photos' buttons ID_PHONE + its own.
         */
        private static final int ID_PHOTO = 100, ID_MENU = 1000, ID_PHONE = 2000;
        private final Spoken spoken;
        /** Where the row's buttons were last drawn, and where the menu goes (layoutMenu): TalkBack and a mouse find them there. */
        private final RectF[] optionBox = new RectF[OPTIONS];
        private final RectF menuBox = new RectF(), hit = new RectF();
        private float menuRowH, menuPad;
        private float touchX, touchY;

        PhotosView(Activity a) {
            super(a);
            activity = a;
            k = getResources().getDisplayMetrics().widthPixels / 1920f;
            setFocusable(true);
            title = Ui.text(Ui.displaySemibold, 54 * k, 0xFFFFFFFF);
            count = Ui.text(Ui.regular, 28 * k, 0x99FFFFFF);
            optionLabel = Ui.text(Ui.regular, 21 * k, 0x99FFFFFF);
            optionValue = Ui.text(Ui.semibold, 26 * k, 0xF2FFFFFF);
            hint = Ui.text(Ui.regular, 24 * k, 0x8CFFFFFF);
            badge = Ui.text(Ui.semibold, 22 * k, 0xFFFFFFFF);
            menuLabel = Ui.text(Ui.medium, 28 * k, 0xF2FFFFFF);
            menuValue = Ui.text(Ui.regular, 26 * k, 0xB3FFFFFF);
            menuValue.setTextAlign(Paint.Align.RIGHT);
            empty = Ui.text(Ui.regular, 30 * k, 0xB3FFFFFF);
            empty.setTextAlign(Paint.Align.CENTER);
            arrivedPaint = Ui.text(Ui.semibold, 32 * k, 0xFF7EE08A);
            urlPaint = Ui.text(Ui.regular, 24 * k, 0xCCFFFFFF);
            ring.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < OPTIONS; i++) optionBox[i] = new RectF();
            reload();
            focus = photos.isEmpty() ? -1 : 0;
            setContentDescription(Ui.tr("My Photos"));
            spoken = new Spoken(this, new Spoken.Source() {
                @Override public void items(List<Integer> out) {
                    if (viewing) return;
                    if (phoneOpen()) {
                        out.add(ID_PHONE);
                        if (phoneIntro) out.add(ID_PHONE + 1);
                        return;
                    }
                    if (menuOpen) {
                        for (int i = 0; i < MENU; i++) out.add(ID_MENU + i);
                        return;
                    }
                    if (moveFrom == null) for (int i = 0; i < OPTIONS; i++) out.add(i + 1);
                    int last = Math.min(photos.size(), (scrollRow + VISIBLE_ROWS) * COLS);
                    for (int i = scrollRow * COLS; i < last; i++) out.add(ID_PHOTO + i);
                }
                @Override public String text(int id) { return spokenText(id); }
                @Override public boolean bounds(int id, Rect out) { return boundsOf(id, out); }
                @Override public int focused() {
                    if (phoneOpen()) return ID_PHONE + (phoneIntro && introCancel ? 1 : 0);
                    return viewing ? -1 : menuOpen ? ID_MENU + menuFocus : focus < 0 ? option + 1 : ID_PHOTO + focus;
                }
                @Override public void focus(int id) { focusOn(id); }
                @Override public void click(int id) { press(KeyEvent.KEYCODE_DPAD_CENTER, true); }
            });
        }

        @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
            return spoken;
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            spoken.readAgain();
        }

        private Context ctx() {
            return getContext();
        }

        private void reload() {
            photos = new ArrayList<>(Photos.files(ctx()));
            if (focus >= photos.size()) focus = photos.size() - 1;
        }

        void release() {
            released = true;
            worker.shutdownNow();
            thumbs.evictAll();
            if (whole != null) whole.recycle();
            whole = null;
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            background.setShader(new LinearGradient(0, 0, 0, h, 0xFF1C1C1E, 0xFF0B0B0C, Shader.TileMode.CLAMP));
        }

        // MARK: - Thumbnails

        private static final class Thumb {
            final Bitmap bitmap;
            final BitmapShader shader;

            Thumb(Bitmap b) {
                bitmap = b;
                shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
        }

        /** The thumbnail if it's ready; else it's asked for (once) and drawn when it comes. */
        private Thumb thumb(File f) {
            String key = f.getName();
            Thumb t = thumbs.get(key);
            if (t != null || loading.contains(key) || unreadable.contains(key) || released) return t;
            loading.add(key);
            final int w = Math.round(CELL_W * 1.1f * k), h = Math.round(CELL_H * 1.1f * k);
            worker.execute(() -> {
                Bitmap b = decodeCover(f, w, h);
                main.post(() -> {
                    loading.remove(key);
                    if (released) {
                        if (b != null) b.recycle();
                        return;
                    }
                    if (b != null) thumbs.put(key, new Thumb(b));
                    else unreadable.add(key);
                    invalidate();
                });
            });
            return null;
        }

        /** `f` scaled to cover w × h and cut to it, in RGB_565: half the memory, and no alpha to keep. */
        private static Bitmap decodeCover(File f, int w, int h) {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.getPath(), bounds);
                if (bounds.outWidth <= 0) return null;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                o.inSampleSize = 1;
                // Halved while it still covers w × h; the last step is a scale (createScaledBitmap)
                while (bounds.outWidth / (o.inSampleSize * 2) >= w && bounds.outHeight / (o.inSampleSize * 2) >= h) {
                    o.inSampleSize *= 2;
                }
                Bitmap src = BitmapFactory.decodeFile(f.getPath(), o);
                if (src == null) return null;
                // Only the middle the cell shows: a portrait's or a panorama's whole picture was 2 to 3 times as big,
                // and on a 4K UI 15 of them didn't fit in the cache, which then evicted what's on screen in a loop.
                float s = Math.min(1f, Math.max((float) w / src.getWidth(), (float) h / src.getHeight()));
                if (s >= 0.95f) s = 1f;
                int cw = Math.min(src.getWidth(), Math.round(w / s)), ch = Math.min(src.getHeight(), Math.round(h / s));
                if (s == 1f && cw == src.getWidth() && ch == src.getHeight()) return src;
                Matrix m = new Matrix();
                m.setScale(s, s);
                Bitmap out = Bitmap.createBitmap(src, (src.getWidth() - cw) / 2, (src.getHeight() - ch) / 2, cw, ch, m, true);
                if (out != src) src.recycle();
                return out;
            } catch (RuntimeException | OutOfMemoryError e) {
                AppLog.w("photos: thumbnail of " + f.getName() + ": " + e.getMessage());
                return null;
            }
        }

        /** The photo whole, on screen (View). */
        private void showWhole(File f) {
            viewing = true;
            final int asked = ++wholeAsked;
            final int w = getWidth(), h = getHeight();
            worker.execute(() -> {
                Bitmap b = null;
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(f.getPath(), bounds);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = bounds.outWidth >= 2 * w && bounds.outHeight >= 2 * h ? 2 : 1;
                    b = BitmapFactory.decodeFile(f.getPath(), o);
                } catch (RuntimeException | OutOfMemoryError e) {
                    AppLog.w("photos: " + f.getName() + ": " + e.getMessage());
                }
                final Bitmap done = b;
                main.post(() -> {
                    if (released || !viewing || asked != wholeAsked) {
                        if (done != null) done.recycle();
                        return;
                    }
                    whole = done;
                    if (done == null) viewing = false;
                    invalidate();
                });
            });
            invalidate();
        }

        private void closeWhole() {
            viewing = false;
            if (whole != null) whole.recycle();
            whole = null;
            invalidate();
            spoken.focusMoved();
        }

        // MARK: - Drawing

        @Override protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), background);
            if (menuOpen && (focus < 0 || focus >= photos.size())) menuOpen = false;
            if (viewing) {
                drawWhole(c);
                return;
            }
            float left = left();
            c.drawText(Ui.tr("My Photos"), left, 118 * k, title);
            c.drawText(Ui.plural("plural|one:{n} photo|other:{n} photos", photos.size()),
                    left + title.measureText(Ui.tr("My Photos")) + 28 * k, 118 * k, count);
            drawOptions(c, left);
            if (photos.isEmpty()) {
                String none = Ui.tr("No photos yet: send them from your phone with Import photos.");
                fit(empty, none, 30 * k, getWidth() - 2 * left);
                c.drawText(none, getWidth() / 2f, 620 * k, empty);
            }
            File home = Photos.homePhoto(ctx());
            int first = scrollRow * COLS, last = Math.min(photos.size(), (scrollRow + VISIBLE_ROWS) * COLS);
            for (int i = first; i < last; i++) if (i != focus) drawPhoto(c, i, home);
            if (focus >= first && focus < last) drawPhoto(c, focus, home);
            if (menuOpen) drawMenu(c);
            if (phoneOpen()) drawPhone(c);
            String h = hintText();
            fit(hint, h, 24 * k, getWidth() - 2 * left);
            c.drawText(h, left, 1040 * k, hint);
            hint.setTextSize(24 * k);
        }

        private float left() {
            return (1920 - (COLS * CELL_W + (COLS - 1) * GAP_X)) / 2 * k;
        }

        private String[] optionTexts() {
            int s = Photos.slideSeconds(ctx());
            String slide = s < 60 ? Ui.trf("{n} s", "n", s) : Ui.trf("{n} min", "n", s / 60);
            String home = Photos.homeOff(ctx()) ? Ui.tr("Off")
                    : Photos.homePhoto(ctx()) != null ? Ui.tr("This photo") : Ui.tr("Every hour");
            return new String[] {
                    "", Ui.tr("Import photos"),
                    Ui.tr("Each photo"), slide,
                    Ui.tr("Order"), Photos.shuffled(ctx()) ? Ui.tr("Shuffled") : Ui.tr("In order"),
                    Ui.tr("Home background"), home,
                    "", Ui.tr("Remove all")};
        }

        private void drawOptions(Canvas c, float left) {
            String[] t = optionTexts();
            // All in one row: in a longer language (or a wider font) the buttons and their text get smaller together.
            optionLabel.setTextSize(21 * k);
            optionValue.setTextSize(26 * k);
            float natural = 0, gaps = (OPTIONS - 1) * 20 * k, room = getWidth() - 2 * left;
            for (int i = 0; i < OPTIONS; i++) {
                natural += Math.max(optionLabel.measureText(t[i * 2]), optionValue.measureText(t[i * 2 + 1])) + 64 * k;
            }
            float shrink = natural + gaps > room ? (room - gaps) / natural : 1;
            optionLabel.setTextSize(21 * k * shrink);
            optionValue.setTextSize(26 * k * shrink);
            float x = left, top = OPTIONS_Y * k, h = 92 * k, inset = 32 * k * shrink;
            for (int i = 0; i < OPTIONS; i++) {
                String label = t[i * 2], value = t[i * 2 + 1];
                float w = Math.max(optionLabel.measureText(label), optionValue.measureText(value)) + 2 * inset;
                rect.set(x, top, x + w, top + h);
                optionBox[i].set(rect);
                boolean on = focus < 0 && option == i;
                fill.setColor(on ? 0xFFF5F5F7 : 0x1FFFFFFF);
                c.drawRoundRect(rect, 22 * k, 22 * k, fill);
                optionLabel.setColor(on ? 0x991C1C1E : 0x99FFFFFF);
                optionValue.setColor(on ? INK : 0xF2FFFFFF);
                if (label.isEmpty()) {
                    c.drawText(value, x + inset, rect.centerY() + Ui.halfCap(optionValue), optionValue);
                } else {
                    c.drawText(label, x + inset, top + 36 * k, optionLabel);
                    c.drawText(value, x + inset, top + 72 * k, optionValue);
                }
                x += w + 20 * k;
            }
            optionLabel.setTextSize(21 * k);
            optionValue.setTextSize(26 * k);
        }

        private void cellRect(int i, RectF out) {
            int row = i / COLS - scrollRow, col = i % COLS;
            float x = left() + col * (CELL_W + GAP_X) * k, y = (GRID_TOP + row * (CELL_H + GAP_Y)) * k;
            out.set(x, y, x + CELL_W * k, y + CELL_H * k);
        }

        private void drawPhoto(Canvas c, int i, File home) {
            File f = photos.get(i);
            cellRect(i, cell);
            boolean focused = i == focus && !menuOpen;
            boolean moving = i == focus && moveFrom != null;
            if (i == focus) {
                float grow = 0.06f;
                cell.inset(-cell.width() * grow / 2, -cell.height() * grow / 2);
            }
            float r = 16 * k;
            boolean out = !Photos.inSaver(ctx(), f);
            Thumb t = thumb(f);
            if (t == null) {
                fill.setColor(0x14FFFFFF);
                c.drawRoundRect(cell, r, r, fill);
            } else {
                float s = Math.max(cell.width() / t.bitmap.getWidth(), cell.height() / t.bitmap.getHeight());
                matrix.setScale(s, s);
                matrix.postTranslate(cell.centerX() - t.bitmap.getWidth() * s / 2, cell.centerY() - t.bitmap.getHeight() * s / 2);
                t.shader.setLocalMatrix(matrix);
                imagePaint.setShader(t.shader);
                imagePaint.setAlpha(out ? 90 : 255);
                c.drawRoundRect(cell, r, r, imagePaint);
                imagePaint.setShader(null);
            }
            // Its place in the screensaver's order, and a house on the home screen's own.
            String place = "#" + (i + 1);
            float bw = badge.measureText(place) + 24 * k;
            rect.set(cell.left + 12 * k, cell.bottom - 48 * k, cell.left + 12 * k + bw, cell.bottom - 12 * k);
            fill.setColor(0x99000000);
            c.drawRoundRect(rect, 18 * k, 18 * k, fill);
            c.drawText(place, rect.left + 12 * k, rect.centerY() + Ui.halfCap(badge), badge);
            if (f.equals(home)) {
                rect.set(cell.right - 60 * k, cell.top + 12 * k, cell.right - 12 * k, cell.top + 60 * k);
                fill.setColor(0xCC000000);
                c.drawRoundRect(rect, 24 * k, 24 * k, fill);
                Symbols.draw(ctx(), c, "home", rect.centerX(), rect.centerY(), 28 * k, 0xFFFFFFFF);
            }
            if (out) {
                rect.set(cell.right - (f.equals(home) ? 120 : 60) * k, cell.top + 12 * k,
                        cell.right - (f.equals(home) ? 72 : 12) * k, cell.top + 60 * k);
                fill.setColor(0xCC000000);
                c.drawRoundRect(rect, 24 * k, 24 * k, fill);
                Symbols.draw(ctx(), c, "bedtime", rect.centerX(), rect.centerY(), 26 * k, 0x80FFFFFF);
            }
            if (focused || moving) {
                ring.setStrokeWidth(5 * k);
                ring.setColor(moving ? AMBER : 0xFFFFFFFF);
                rect.set(cell);
                rect.inset(-7 * k, -7 * k);
                c.drawRoundRect(rect, r + 7 * k, r + 7 * k, ring);
            }
        }

        private String[] menuTexts() {
            File f = photos.get(focus);
            return new String[] {
                    Ui.tr("In the screensaver"), Photos.inSaver(ctx(), f) ? Ui.tr("On") : Ui.tr("Off"),
                    Ui.tr("Home background"), f.equals(Photos.homePhoto(ctx())) ? Ui.tr("On") : Ui.tr("Off"),
                    Ui.tr("Move"), "",
                    Ui.tr("View"), "",
                    Ui.tr("Remove"), ""};
        }

        /** The menu's box: as wide as its longest row needs (label, a gap, value), within the screen. */
        private void layoutMenu(String[] t) {
            float widest = 0;
            for (int i = 0; i < MENU; i++) {
                widest = Math.max(widest, menuLabel.measureText(t[i * 2]) + (t[i * 2 + 1].isEmpty() ? 0 : 48 * k + menuValue.measureText(t[i * 2 + 1])));
            }
            menuRowH = 84 * k;
            menuPad = 18 * k;
            float w = Math.min(getWidth() - 160 * k, Math.max(620 * k, widest + 2 * menuPad + 56 * k));
            float x = (getWidth() - w) / 2f, y = (getHeight() - MENU * menuRowH - 2 * menuPad) / 2f;
            menuBox.set(x, y, x + w, y + MENU * menuRowH + 2 * menuPad);
        }

        private void drawMenu(Canvas c) {
            fill.setColor(0x99000000);
            c.drawRect(0, 0, getWidth(), getHeight(), fill);
            String[] t = menuTexts();
            layoutMenu(t);
            float rowH = menuRowH, pad = menuPad, x = menuBox.left, y = menuBox.top, w = menuBox.width();
            fill.setColor(0xF2262321);
            c.drawRoundRect(menuBox, 30 * k, 30 * k, fill);
            for (int i = 0; i < MENU; i++) {
                float top = y + pad + i * rowH;
                boolean on = i == menuFocus;
                if (on) {
                    rect.set(x + pad, top + 4 * k, x + w - pad, top + rowH - 4 * k);
                    fill.setColor(0xFFF5F5F7);
                    c.drawRoundRect(rect, 20 * k, 20 * k, fill);
                }
                menuLabel.setColor(on ? INK : i == M_REMOVE ? 0xFFFF8A80 : 0xF2FFFFFF);
                menuValue.setColor(on ? 0xB31C1C1E : 0xB3FFFFFF);
                float base = top + rowH / 2 + Ui.halfCap(menuLabel);
                float valueW = t[i * 2 + 1].isEmpty() ? 0 : menuValue.measureText(t[i * 2 + 1]) + 48 * k;
                fit(menuLabel, t[i * 2], 28 * k, w - 2 * pad - 56 * k - valueW);
                c.drawText(t[i * 2], x + pad + 28 * k, base, menuLabel);
                menuLabel.setTextSize(28 * k);
                if (!t[i * 2 + 1].isEmpty()) c.drawText(t[i * 2 + 1], x + w - pad - 28 * k, base, menuValue);
            }
        }

        private void drawWhole(Canvas c) {
            fill.setColor(0xFF000000);
            c.drawRect(0, 0, getWidth(), getHeight(), fill);
            if (whole == null) return;
            float s = Math.min((float) getWidth() / whole.getWidth(), (float) getHeight() / whole.getHeight());
            float w = whole.getWidth() * s, h = whole.getHeight() * s;
            rect.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
            imagePaint.setAlpha(255);   // the grid dims the photos left out of the screensaver with this paint
            c.drawBitmap(whole, null, rect, imagePaint);
        }

        private String hintText() {
            if (phoneIntro) return Ui.tr("OK starts it, Back cancels.");
            if (phoneOpen()) return Ui.tr("OK or Back closes.");
            if (moveFrom != null) return Ui.tr("← → to move · OK to drop · Back to cancel");
            // Behind picks or Continue Watching the home screen has no place for a photo: said where it's chosen
            if ((menuOpen ? menuFocus == M_HOME : focus < 0 && option == O_HOME) && !Photos.homeShows(ctx())) {
                return Ui.trf("The home screen shows it when “{row}” is “{value}”.",
                        "row", Ui.tr("Top of the screen"), "value", Ui.tr("Clock"));
            }
            if (menuOpen) return Ui.tr("OK picks, Back cancels.");
            if (focus < 0) {   // ← → go along the row
                return option == O_REMOVE ? "" : option == O_PHONE ? Ui.tr("OK: send them from your phone.") : Ui.tr("OK changes the value.");
            }
            return Ui.tr("OK: what to do with this photo. Back: done.");
        }

        // MARK: - Import photos (PhotoPage)

        /** The overlay shows: what will happen, the code, or why there's none. */
        private boolean phoneOpen() {
            return phoneIntro || phone != null || phoneError != null;
        }

        private void openPhone() {
            closePhone();
            arrived = 0;
            java.net.InetAddress lan = KeyPage.lanAddress(ctx());
            if (lan == null) {
                phoneError = Ui.tr("The TV isn't on a network.");
                return;
            }
            try {
                phone = new PhotoPage(ctx(), lan, new PhotoPage.Listener() {
                    @Override public void received() {
                        main.post(() -> {
                            // Imported now (the home screen would on its next resume): the grid shows it at once
                            Photos.importInbox(ctx(), () -> {
                                if (released) return;
                                if (moveFrom == null) reload();   // else once the photo being moved is dropped
                                invalidate();
                            });
                            if (released) return;
                            arrived++;
                            invalidate();
                        });
                    }

                    @Override public void closed() {
                        main.post(() -> {
                            if (phone != null && phone.isClosed()) {   // its 30 minutes ran out
                                closePhone();
                                spoken.focusMoved();
                            }
                            invalidate();
                        });
                    }
                });
                qr = qrBitmap(Qr.encode(phone.url), Math.round((680 - 2 * 80 - 40) * k));
                // While the code shows, the TV's screensaver doesn't cover it.
                activity.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } catch (java.io.IOException | RuntimeException e) {
                closePhone();
                phoneError = Ui.trf("Error: {error}.", "error", String.valueOf(e.getMessage()));
            }
        }

        void closePhone() {
            PhotoPage p = phone;
            phone = null;
            phoneError = null;
            phoneIntro = false;
            if (p != null) p.close();
            if (qr != null) qr.recycle();
            qr = null;
            activity.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        /** OK, Back and the arrows while the overlay shows; any other key (volume, mute, Input) goes on to the TV. */
        private boolean phoneKey(int code, boolean ok) {
            if (phoneIntro) {
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    introCancel = code == KeyEvent.KEYCODE_DPAD_RIGHT;
                    return true;
                }
                if (ok) {
                    phoneIntro = false;
                    if (!introCancel) openPhone();
                    return true;
                }
                return arrow(code);
            }
            if (ok) {
                closePhone();
                return true;
            }
            return arrow(code);
        }

        /**
         * The QR code at its size on screen, each module a whole number of pixels (with the light margin readers need: 4
         * modules), drawn 1:1: a TV's GPU can smooth a scaled bitmap even without filtering, and the code came out blurred.
         */
        private static Bitmap qrBitmap(boolean[][] modules, int most) {
            int quiet = 4, n = modules.length + 2 * quiet, px = Math.max(1, most / n), side = n * px;
            int[] pixels = new int[side * side];
            java.util.Arrays.fill(pixels, 0xFFFFFFFF);
            for (int y = 0; y < modules.length; y++) {
                for (int x = 0; x < modules.length; x++) {
                    if (!modules[y][x]) continue;
                    for (int dy = 0; dy < px; dy++) {
                        java.util.Arrays.fill(pixels, ((y + quiet) * px + dy) * side + (x + quiet) * px,
                                ((y + quiet) * px + dy) * side + (x + quiet + 1) * px, 0xFF000000);
                    }
                }
            }
            return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.RGB_565);
        }

        /** The overlay's paragraphs, wrapped to their column (the overlay is still: drawn only when it changes). */
        private android.text.TextPaint body, small;

        private android.text.StaticLayout wrap(String text, android.text.TextPaint p, float width) {
            return android.text.StaticLayout.Builder.obtain(text, 0, text.length(), p, Math.max(1, Math.round(width)))
                    .setLineSpacing(0, 1.25f).setIncludePad(false).build();
        }

        /** Draws `text` wrapped from (x, y); returns its height. */
        private float drawWrapped(Canvas c, String text, android.text.TextPaint p, float x, float y, float width) {
            android.text.StaticLayout l = wrap(text, p, width);
            c.save();
            c.translate(x, y);
            l.draw(c);
            c.restore();
            return l.getHeight();
        }

        private String introText() {
            return Ui.tr("With OK, the TV opens a small private page on its Wi-Fi") + " "
                    + Ui.tr("and shows a code. Scan it with your phone's camera,") + " "
                    + Ui.tr("choose the photos and send them: they come straight here,") + " "
                    + Ui.tr("without the internet. The page closes when you leave this screen.");
        }

        private String codeText() {
            return Ui.tr("Scan the code with your phone's camera,") + " " + Ui.tr("choose the photos and send them.");
        }

        /** A button of the overlay at (x, bottom), as wide as its text; `on`: focused. */
        private void drawButton(Canvas c, RectF out, String label, float x, float bottom, float most, boolean on) {
            fit(optionValue, label, 26 * k, most);
            float bw = optionValue.measureText(label) + 96 * k;
            out.set(x, bottom - 76 * k, x + bw, bottom);
            fill.setColor(on ? 0xFFF5F5F7 : 0x26FFFFFF);
            c.drawRoundRect(out, 22 * k, 22 * k, fill);
            optionValue.setColor(on ? INK : 0xF2FFFFFF);
            c.drawText(label, out.left + 48 * k, out.centerY() + Ui.halfCap(optionValue), optionValue);
            optionValue.setTextSize(26 * k);
        }

        private void layoutPhone() {
            float w = 1400 * k, h = 680 * k, x = (getWidth() - w) / 2f, y = (getHeight() - h) / 2f - 20 * k;
            phoneBox.set(x, y, x + w, y + h);
        }

        private void drawPhone(Canvas c) {
            if (body == null) {
                body = new android.text.TextPaint(Ui.text(Ui.regular, 30 * k, 0xE6FFFFFF));
                small = new android.text.TextPaint(Ui.text(Ui.regular, 24 * k, 0x99FFFFFF));
            }
            fill.setColor(0xE6000000);
            c.drawRect(0, 0, getWidth(), getHeight(), fill);
            layoutPhone();
            float x = phoneBox.left, y = phoneBox.top, w = phoneBox.width(), h = phoneBox.height(), pad = 80 * k;
            fill.setColor(0xFF262321);
            c.drawRoundRect(phoneBox, 40 * k, 40 * k, fill);
            phoneButton[0].setEmpty();
            phoneButton[1].setEmpty();
            if (phone == null) {   // what will happen, or why there's no code
                float tx = x + pad, tw = w - 2 * pad, ty = y + pad + 50 * k;
                fit(title, Ui.tr("Import photos"), 54 * k, tw);
                c.drawText(Ui.tr("Import photos"), tx, ty, title);
                title.setTextSize(54 * k);
                float py = ty + 56 * k;
                if (!phoneIntro) {
                    drawWrapped(c, phoneError == null ? "" : phoneError, body, tx, py, tw);
                    drawButton(c, phoneButton[0], Ui.tr("Close"), tx, y + h - pad, tw - 96 * k, true);
                    return;
                }
                py += drawWrapped(c, introText(), body, tx, py, tw) + 36 * k;
                drawWrapped(c, Ui.tr("Your phone must be on the TV's Wi-Fi."), small, tx, py, tw);
                // OK starts it, Cancel goes back: ← → between them
                drawButton(c, phoneButton[0], "OK", tx, y + h - pad, tw / 2 - 120 * k, !introCancel);
                drawButton(c, phoneButton[1], Ui.tr("Cancel"), phoneButton[0].right + 24 * k, y + h - pad, tw / 2 - 120 * k, introCancel);
                return;
            }
            // The code on a white tile, each module a whole number of pixels: sharp, and every reader gets it.
            float tile = h - 2 * pad;
            rect.set(x + pad, y + pad, x + pad + tile, y + pad + tile);
            fill.setColor(0xFFFFFFFF);
            c.drawRoundRect(rect, 28 * k, 28 * k, fill);
            if (qr != null) {
                c.drawBitmap(qr, Math.round(rect.centerX() - qr.getWidth() / 2f), Math.round(rect.centerY() - qr.getHeight() / 2f), qrPaint);
            }
            float tx = x + pad + tile + 70 * k, tw = x + w - pad - tx, ty = y + pad + 50 * k;
            fit(title, Ui.tr("Import photos"), 54 * k, tw);
            c.drawText(Ui.tr("Import photos"), tx, ty, title);
            title.setTextSize(54 * k);
            float py = ty + 56 * k;
            py += drawWrapped(c, codeText(), body, tx, py, tw) + 30 * k;
            py += drawWrapped(c, Ui.tr("Your phone must be on the TV's Wi-Fi."), small, tx, py, tw) + 18 * k;
            // To type it where the camera can't read the code: on one line, smaller if it must.
            urlPaint.setTextSize(24 * k);
            float uw = urlPaint.measureText(phone.url);
            if (uw > tw) urlPaint.setTextSize(24 * k * tw / uw);
            c.drawText(phone.url, tx, py + 24 * k, urlPaint);
            // The one button (OK, or Back): Close while nothing came, Done once photos did
            drawButton(c, phoneButton[0], arrived > 0 ? Ui.tr("Done") : Ui.tr("Close"), tx, y + h - pad, tw - 96 * k, true);
            if (arrived > 0) {
                RectF b = phoneButton[0];
                c.drawText(Ui.trf("Arrived: {n}", "n", arrived), b.right + 36 * k, b.centerY() + Ui.halfCap(arrivedPaint), arrivedPaint);
            }
        }

        /** `p` at `size`, or smaller so `text` fits in `max` (a longer language, a wider font). */
        private static void fit(Paint p, String text, float size, float max) {
            p.setTextSize(size);
            float w = p.measureText(text);
            if (w > max && w > 0) p.setTextSize(size * max / w);
        }

        // MARK: - Keys

        boolean onKey(KeyEvent e) {
            int code = e.getKeyCode();
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
            if (viewing) {
                // Closed by the next arrow, OK or Back pressed, not by letting go of the OK that opened it (that closed
                // it at once). Any other key (volume, mute, Input) goes on to the TV, as in the screensaver's preview.
                if (!ok && code != KeyEvent.KEYCODE_BACK && !arrow(code)) return false;
                if (down && e.getRepeatCount() == 0) closeWhole();
                return true;
            }
            if (!down) return ok || code == KeyEvent.KEYCODE_BACK;
            if (ok && e.getRepeatCount() > 0) return true;
            if (code == KeyEvent.KEYCODE_BACK) {
                back();
                return true;
            }
            if (ok && !spoken.keyClick()) return true;   // TalkBack's click already came for this press
            return press(code, ok);
        }

        /** Back: Import photos closes, the photo being moved returns to its place, the menu closes, or the screen does. */
        private void back() {
            if (phoneOpen()) {
                closePhone();
            } else if (moveFrom != null) {
                File moving = photos.get(focus);
                moveFrom = null;
                reload();
                focus = Math.max(0, photos.indexOf(moving));
                follow();
            } else if (menuOpen) {
                menuOpen = false;
            } else {
                activity.finish();
            }
            invalidate();
            spoken.focusMoved();
        }

        /** An arrow or OK, in whatever is open (a move, the menu, the grid). False for any other key. */
        private boolean press(int code, boolean ok) {
            if (viewing || released) return false;
            boolean used = phoneOpen() ? phoneKey(code, ok) : moveFrom != null ? moveKey(code, ok) : menuOpen ? menuKey(code, ok) : gridKey(code, ok);
            if (used) {
                follow();
                invalidate();
                spoken.focusMoved();
            }
            return used;
        }

        private boolean gridKey(int code, boolean ok) {
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (focus < 0) option = Math.max(0, option - 1);
                    else if (focus % COLS > 0) focus--;
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (focus < 0) option = Math.min(OPTIONS - 1, option + 1);
                    else if (focus % COLS < COLS - 1 && focus + 1 < photos.size()) focus++;
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (focus >= COLS) focus -= COLS;
                    else focus = -1;
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (focus < 0 && !photos.isEmpty()) focus = 0;
                    else if (focus + COLS < photos.size()) focus += COLS;
                    else if (focus >= 0 && focus / COLS < (photos.size() - 1) / COLS) focus = photos.size() - 1;
                    return true;
                default:
                    if (!ok) return false;
                    if (focus < 0) changeOption();
                    else if (focus < photos.size()) {
                        menuOpen = true;
                        menuFocus = 0;
                    }
                    return true;
            }
        }

        private static boolean arrow(int code) {
            return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        }

        /** Scrolls so the focused photo's row shows. */
        private void follow() {
            if (focus < 0) {
                scrollRow = 0;
                return;
            }
            int row = focus / COLS;
            if (row < scrollRow) scrollRow = row;
            if (row >= scrollRow + VISIBLE_ROWS) scrollRow = row - VISIBLE_ROWS + 1;
        }

        private void changeOption() {
            Context c = ctx();
            switch (option) {
                case O_PHONE:
                    phoneIntro = true;
                    introCancel = false;
                    break;
                case O_SLIDE: {
                    int now = Photos.slideSeconds(c), next = Photos.SLIDES[0];
                    for (int i = 0; i < Photos.SLIDES.length; i++) {
                        if (Photos.SLIDES[i] == now) next = Photos.SLIDES[(i + 1) % Photos.SLIDES.length];
                    }
                    Photos.setSlideSeconds(c, next);
                    break;
                }
                case O_ORDER:
                    Photos.setShuffled(c, !Photos.shuffled(c));
                    break;
                case O_HOME:
                    // Every hour → Off → Every hour; a chosen photo goes back to every hour first.
                    if (Photos.homePhoto(c) != null) Photos.setHomePhoto(c, null);
                    else Photos.setHomeOff(c, !Photos.homeOff(c));
                    break;
                case O_REMOVE:
                    askRemove(null);
                    break;
            }
        }

        private boolean menuKey(int code, boolean ok) {
            if (code == KeyEvent.KEYCODE_DPAD_UP) menuFocus = Math.max(0, menuFocus - 1);
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN) menuFocus = Math.min(MENU - 1, menuFocus + 1);
            else if (ok) {
                Context c = ctx();
                if (focus < 0 || focus >= photos.size()) {
                    menuOpen = false;
                    return true;
                }
                File f = photos.get(focus);
                switch (menuFocus) {
                    case M_SAVER:
                        Photos.setInSaver(c, f, !Photos.inSaver(c, f));
                        break;
                    case M_HOME:
                        Photos.setHomePhoto(c, f.equals(Photos.homePhoto(c)) ? null : f);
                        break;
                    case M_MOVE:
                        menuOpen = false;
                        moveFrom = new ArrayList<>(photos);
                        break;
                    case M_VIEW:
                        menuOpen = false;
                        showWhole(f);
                        break;
                    case M_REMOVE:
                        menuOpen = false;
                        askRemove(f);
                        break;
                }
            } else if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) {
                return false;
            }
            return true;
        }

        private boolean moveKey(int code, boolean ok) {
            int to = focus;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: to = focus - 1; break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: to = focus + 1; break;
                // A row up or down, as the focus moves; on the first row and under the last one, it stays where it is
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (focus >= COLS) to = focus - COLS;
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (focus + COLS < photos.size()) to = focus + COLS;
                    else if (focus / COLS < (photos.size() - 1) / COLS) to = photos.size() - 1;
                    break;
                default:
                    if (!ok) return false;
                    moveFrom = null;
                    Photos.setOrder(ctx(), photos);
                    reload();   // with what a phone sent meanwhile
                    return true;
            }
            moveTo(to);
            return true;
        }

        /** The photo being moved goes to place `to` (the others close up behind it). */
        private void moveTo(int to) {
            to = Math.max(0, Math.min(photos.size() - 1, to));
            if (moveFrom == null || to == focus || focus < 0) return;
            File f = photos.remove(focus);
            photos.add(to, f);
            focus = to;
            follow();
        }

        // MARK: - TalkBack and a mouse

        private String spokenText(int id) {
            if (id >= ID_PHONE) {
                if (!phoneOpen()) return "";
                if (phoneIntro) return id == ID_PHONE ? "OK, " + introText() : Ui.tr("Cancel");
                if (phone == null) return (phoneError == null ? "" : phoneError) + ", " + Ui.tr("Close");
                String text = (arrived > 0 ? Ui.tr("Done") : Ui.tr("Close")) + ", " + codeText() + " "
                        + Ui.tr("Your phone must be on the TV's Wi-Fi.");
                return arrived > 0 ? text + " " + Ui.trf("Arrived: {n}", "n", arrived) : text;
            }
            if (id >= ID_MENU) {
                int i = id - ID_MENU;
                if (!menuOpen || i >= MENU || focus < 0 || focus >= photos.size()) return "";
                String[] t = menuTexts();
                return t[i * 2 + 1].isEmpty() ? t[i * 2] : t[i * 2] + ", " + t[i * 2 + 1];
            }
            if (id >= ID_PHOTO) {
                int i = id - ID_PHOTO;
                if (i >= photos.size()) return "";
                if (moveFrom != null && i == focus) {
                    return Ui.trf("Moving {app}, position {n} of {total}", "app", Ui.tr("This photo"), "n", i + 1, "total", photos.size());
                }
                File f = photos.get(i);
                String text = Ui.tr("My Photos") + ", " + Ui.trf("{i} of {n}", "i", i + 1, "n", photos.size());
                if (!Photos.inSaver(ctx(), f)) text += ", " + Ui.tr("In the screensaver") + ": " + Ui.tr("Off");
                if (f.equals(Photos.homePhoto(ctx()))) text += ", " + Ui.tr("Home background");
                return text;
            }
            int i = id - 1;
            if (i < 0 || i >= OPTIONS) return "";
            String[] t = optionTexts();
            return t[i * 2].isEmpty() ? t[i * 2 + 1] : t[i * 2] + ", " + t[i * 2 + 1];
        }

        private boolean boundsOf(int id, Rect out) {
            if (viewing || getWidth() == 0) return false;
            if (phoneOpen()) {
                int i = id - ID_PHONE;
                if (i < 0 || i > 1 || phoneButton[i].isEmpty()) return false;
                phoneButton[i].round(out);
                return true;
            }
            if (id >= ID_MENU) {
                int i = id - ID_MENU;
                if (!menuOpen || i >= MENU || focus < 0 || focus >= photos.size()) return false;
                layoutMenu(menuTexts());
                float top = menuBox.top + menuPad + i * menuRowH;
                out.set(Math.round(menuBox.left), Math.round(top), Math.round(menuBox.right), Math.round(top + menuRowH));
                return true;
            }
            if (menuOpen) return false;
            if (id >= ID_PHOTO) {
                int i = id - ID_PHOTO;
                if (i < scrollRow * COLS || i >= Math.min(photos.size(), (scrollRow + VISIBLE_ROWS) * COLS)) return false;
                cellRect(i, hit);
                hit.round(out);
                return true;
            }
            int i = id - 1;
            if (i < 0 || i >= OPTIONS || optionBox[i].isEmpty()) return false;
            optionBox[i].round(out);
            return true;
        }

        /** TalkBack moved to this item: the focus follows (a photo being moved goes there). */
        private void focusOn(int id) {
            if (viewing) return;
            if (phoneOpen()) {
                if (phoneIntro && id >= ID_PHONE) introCancel = id == ID_PHONE + 1;
            } else if (id >= ID_MENU) {
                if (menuOpen && id - ID_MENU < MENU) menuFocus = id - ID_MENU;
            } else if (menuOpen) {
                return;
            } else if (id >= ID_PHOTO) {
                int i = id - ID_PHOTO;
                if (i >= photos.size()) return;
                if (moveFrom != null) moveTo(i);
                else focus = i;
            } else if (moveFrom == null && id >= 1 && id <= OPTIONS) {
                focus = -1;
                option = id - 1;
            }
            follow();
            invalidate();
        }

        /** The item drawn at (x, y), as TalkBack numbers them, or -1. */
        private int itemAt(float x, float y) {
            if (phoneOpen()) {
                for (int i = 0; i < 2; i++) if (phoneButton[i].contains(x, y)) return ID_PHONE + i;
                return -1;
            }
            if (menuOpen) {
                if (focus < 0 || focus >= photos.size()) return -1;
                layoutMenu(menuTexts());
                int row = (int) Math.floor((y - menuBox.top - menuPad) / menuRowH);
                return menuBox.contains(x, y) && row >= 0 && row < MENU ? ID_MENU + row : -1;
            }
            for (int i = 0; i < OPTIONS; i++) if (optionBox[i].contains(x, y)) return i + 1;
            int last = Math.min(photos.size(), (scrollRow + VISIBLE_ROWS) * COLS);
            for (int i = scrollRow * COLS; i < last; i++) {
                cellRect(i, hit);
                if (hit.contains(x, y)) return ID_PHOTO + i;
            }
            return -1;
        }

        /** A mouse (or a touch screen) clicks what's under it, as OK would there; beside the menu, it closes. */
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touchX = e.getX();
                    touchY = e.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (Math.hypot(e.getX() - touchX, e.getY() - touchY) < 24 * k) click(e.getX(), e.getY());
                    return true;
                default:
                    return true;
            }
        }

        private void click(float x, float y) {
            if (viewing) {
                closeWhole();
                return;
            }
            int id = itemAt(x, y);
            if (id < 0) {
                if (menuOpen) back();
                else if (phoneOpen()) {   // beside the card it closes; on the card, nothing happens
                    layoutPhone();
                    if (!phoneBox.contains(x, y)) back();
                }
                return;
            }
            if (moveFrom != null && id < ID_PHOTO) return;   // the row's buttons wait until the photo is dropped
            focusOn(id);
            press(KeyEvent.KEYCODE_DPAD_CENTER, true);
        }

        /** The wheel moves like ▲ and ▼. */
        @Override public boolean onGenericMotionEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (v != 0) {
                    press(v < 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP, false);
                    return true;
                }
            }
            return super.onGenericMotionEvent(e);
        }

        /** Asks before removing one photo (or all of them, with null). */
        private void askRemove(File f) {
            if (f == null && photos.isEmpty()) return;
            String question = f != null ? Ui.tr("Remove this photo?")
                    : Ui.plural("plural|one:Remove {n} photo?|other:Remove {n} photos?", photos.size());
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(question)
                    .setPositiveButton(Ui.tr("Remove"), (d, which) -> {
                        if (f != null) {
                            thumbs.remove(f.getName());
                            Photos.remove(ctx(), f);
                        } else {
                            thumbs.evictAll();
                            Photos.removeAll(ctx());
                        }
                        reload();
                        if (photos.isEmpty()) focus = -1;
                        follow();
                        invalidate();
                        spoken.focusMoved();
                    })
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // one stray OK keeps them
        }
    }
}
