package io.freemytv;

import android.app.Activity;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeProvider;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * The headphones and speakers paired with this TV, one press to connect, like a
 * phone's Bluetooth list. The top Bluetooth button opens it where the TV has no Bluetooth screen another app can open
 * (Android TV 9's "Remotes & accessories" isn't exported), so a paired set no longer has to be paired again after it
 * was used with a phone. Connecting asks A2DP through BluetoothA2dp's hidden connect and setActiveDevice, which
 * Android 8 to 11 let an ordinary app call (tested on a Vu HiSmartTV A4, Android 9). Nothing is paired, unpaired or
 * changed in settings: the last row opens the TV's own pairing screen for a new device.
 * The look is the quick panel's (QuickPanelActivity): painted glass at the top right, under the round buttons.
 */
public class BluetoothPanelActivity extends Activity {
    /** Android 8 to 11 with Bluetooth: from 12 these calls need a permission only system apps get. */
    static boolean available(Context c) {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.R
                && c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
                && BluetoothAdapter.getDefaultAdapter() != null;
    }

    private static final String ACTIVE_CHANGED = "android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED";
    private static final String TV_SETTINGS = "com.android.tv.settings";
    /** Where the TV pairs a new device: Android TV's "Add accessory", else its settings. */
    private static final Intent[] PAIR = {
        new Intent("com.google.android.intent.action.CONNECT_INPUT").setPackage(TV_SETTINGS),
        new Intent(Settings.ACTION_SETTINGS),
    };
    /** When each device last connected from here: the list starts with the ones in use. */
    private static final String RECENT = "bluetooth_recent";
    private static final long CONNECT_TIMEOUT = 25_000, CLOSE_AFTER = 1_400;
    /** The panel in a 1920×1080 space: its width, the margin to the corner, a row and the header. */
    private static final float W = 660, MARGIN = 40, PAD = 36, HEADER = 132, ROW_H = 82, ROW_GAP = 10;
    private static final int ROWS_VISIBLE = 7;

    /** A row: a paired device (dev != null) or "Pair a new device". */
    private static final class Row {
        final BluetoothDevice dev;
        final String name;
        int state = -1;              // BluetoothProfile.STATE_*, -1 until A2DP answers
        boolean trying, failed;      // a connect asked from here and not answered yet; or one that didn't happen
        int attempt;                 // which connect the timeout belongs to: an earlier one's never ends a later one
        long recent;

        Row(BluetoothDevice dev, String name) {
            this.dev = dev;
            this.name = name;
        }
    }

    private BluetoothAdapter adapter;
    private BluetoothA2dp a2dp;
    /** What getProfileProxy gave, kept even after the service went (a2dp is null then): closed once, in onDestroy. */
    private BluetoothProfile proxyHeld;
    private boolean destroyed;
    private Method connect, disconnect, setActive;
    private final List<Row> rows = new ArrayList<>();
    private PanelView view;
    private Click click;
    private SharedPreferences recent;
    private boolean receiving;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        click = new Click(this);
        // Android 12+ answers these calls with a SecurityException, in the home screen's own process: never there.
        if (!available(this)) {
            finish();
            return;
        }
        recent = getSharedPreferences(RECENT, MODE_PRIVATE);
        adapter = BluetoothAdapter.getDefaultAdapter();
        try {
            connect = BluetoothA2dp.class.getMethod("connect", BluetoothDevice.class);
            disconnect = BluetoothA2dp.class.getMethod("disconnect", BluetoothDevice.class);
            setActive = BluetoothA2dp.class.getMethod("setActiveDevice", BluetoothDevice.class);
        } catch (NoSuchMethodException | RuntimeException e) {
            AppLog.w("bluetooth panel: " + e.getClass().getSimpleName());
        }
        loadRows();

        DisplayMetrics dm = getResources().getDisplayMetrics();
        float k = dm.widthPixels / 1920f;
        int shown = Math.max(1, Math.min(rows.size(), ROWS_VISIBLE));
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = Math.round(MARGIN * k);
        lp.y = Math.round(MARGIN * k);
        lp.width = Math.round(W * k);
        lp.height = Math.round((HEADER + shown * (ROW_H + ROW_GAP) + PAD) * k);
        getWindow().setAttributes(lp);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        overridePendingTransition(0, 0);
        view = new PanelView(this, k);
        setContentView(view);

        IntentFilter f = new IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(ACTIVE_CHANGED);
        registerReceiver(events, f);
        receiving = true;
        if (adapter != null && adapter.isEnabled()) {
            // The app's context, not this screen's: Android 9 keeps the listener's context for as long as the proxy lives.
            adapter.getProfileProxy(getApplicationContext(), new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    if (destroyed) {   // the panel closed before Bluetooth answered
                        adapter.closeProfileProxy(BluetoothProfile.A2DP, proxy);
                        return;
                    }
                    proxyHeld = proxy;
                    a2dp = (BluetoothA2dp) proxy;
                    readStates();
                }

                @Override public void onServiceDisconnected(int profile) {
                    a2dp = null;
                }
            }, BluetoothProfile.A2DP);
        }
    }

    /** Paired headphones and speakers (not remotes or keyboards), then "Pair a new device". */
    private void loadRows() {
        rows.clear();
        Set<BluetoothDevice> bonded = null;
        try {
            if (adapter != null) bonded = adapter.getBondedDevices();
        } catch (SecurityException e) {
            AppLog.w("bluetooth panel: " + e.getMessage());
        }
        if (bonded != null) {
            for (BluetoothDevice d : bonded) {
                BluetoothClass c = d.getBluetoothClass();
                int major = c == null ? -1 : c.getMajorDeviceClass();
                // Phones and computers also offer audio services (an iPhone paired with a Mi Box did): not headphones.
                boolean audio = c == null || major == BluetoothClass.Device.Major.AUDIO_VIDEO
                        || major != BluetoothClass.Device.Major.PHONE && major != BluetoothClass.Device.Major.COMPUTER
                        && (c.hasService(BluetoothClass.Service.AUDIO) || c.hasService(BluetoothClass.Service.RENDER));
                if (!audio || d.getType() == BluetoothDevice.DEVICE_TYPE_LE) continue;
                String name = d.getName();
                Row r = new Row(d, TextUtils.isEmpty(name) ? d.getAddress() : name);
                r.recent = recent.getLong(d.getAddress(), 0);
                rows.add(r);
            }
        }
        sortRows();
        rows.add(new Row(null, Ui.tr("Pair a new device")));
    }

    /** The one playing first, then the ones connected from here most recently, then by name. */
    private void sortRows() {
        Collections.sort(rows, (a, b) -> {
            if (a.dev == null || b.dev == null) return a.dev == null ? 1 : -1;
            boolean ac = a.state == BluetoothProfile.STATE_CONNECTED, bc = b.state == BluetoothProfile.STATE_CONNECTED;
            if (ac != bc) return ac ? -1 : 1;
            if (a.recent != b.recent) return Long.compare(b.recent, a.recent);
            return a.name.compareToIgnoreCase(b.name);
        });
    }

    private boolean statesRead;

    private void readStates() {
        if (a2dp == null) return;
        for (Row r : rows) if (r.dev != null) r.state = a2dp.getConnectionState(r.dev);
        Row focused = view.focusedRow();
        sortRows();
        // The first time, the list starts at the top (the set in use); later, the focus stays on its row.
        view.refocus(statesRead ? focused : rows.get(0));
        statesRead = true;
        view.invalidate();
    }

    @Override protected void onStop() {
        super.onStop();
        if (!isFinishing()) finish();
    }

    @Override public void finish() {
        super.finish();
        overridePendingTransition(0, 0);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (receiving) unregisterReceiver(events);
        if (adapter != null && proxyHeld != null) adapter.closeProfileProxy(BluetoothProfile.A2DP, proxyHeld);
        proxyHeld = null;
        a2dp = null;
        click.release();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (view != null && view.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    /** OK on a row: connect it, or disconnect the one playing; the last row opens the TV's pairing screen. */
    private void choose(Row r) {
        if (r.dev == null) {
            // Amazon's settings are its launcher's own window: without this our home screen comes back over them.
            HomeMode.holdHome(this, 6_000);
            for (Intent intent : PAIR) {
                try {
                    startActivity(new Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    finish();
                    return;
                } catch (ActivityNotFoundException | SecurityException e) {
                    AppLog.w("bluetooth panel: couldn't open " + intent.getAction());
                }
            }
            return;
        }
        if (a2dp == null || r.trying) return;
        r.failed = false;
        if (r.state == BluetoothProfile.STATE_CONNECTED) {
            // Refused (or the TV doesn't allow it): the row stays as it is, not "Disconnecting…" for good.
            if (Boolean.TRUE.equals(call(disconnect, r.dev))) r.state = BluetoothProfile.STATE_DISCONNECTING;
        } else {
            r.trying = true;
            r.state = BluetoothProfile.STATE_CONNECTING;
            if (!Boolean.TRUE.equals(call(connect, r.dev))) {
                r.trying = false;
                r.failed = true;
                r.state = BluetoothProfile.STATE_DISCONNECTED;
            } else {
                int attempt = ++r.attempt;
                view.postDelayed(() -> {
                    if (!r.trying || r.attempt != attempt) return;
                    r.trying = false;
                    r.failed = true;
                    r.state = BluetoothProfile.STATE_DISCONNECTED;   // else the row keeps reading "Connecting…"
                    view.invalidate();
                }, CONNECT_TIMEOUT);
            }
        }
        view.invalidate();
    }

    /** A hidden BluetoothA2dp method: its answer, or null when the TV doesn't allow it. */
    private Object call(Method m, BluetoothDevice d) {
        if (m == null || a2dp == null) return null;
        try {
            return m.invoke(a2dp, d);
        } catch (Exception e) {
            AppLog.w("bluetooth panel: " + m.getName() + " " + e.getClass().getSimpleName());
            return null;
        }
    }

    private Row rowOf(BluetoothDevice d) {
        if (d == null) return null;
        for (Row r : rows) if (r.dev != null && r.dev.getAddress().equals(d.getAddress())) return r;
        return null;
    }

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (ACTIVE_CHANGED.equals(i.getAction())) {
                view.invalidate();
                return;
            }
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            Row r = rowOf(d);
            if (r == null) return;
            int state = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            boolean mine = r.trying;
            r.state = state;
            if (state == BluetoothProfile.STATE_CONNECTED) {
                r.trying = false;
                r.failed = false;
                r.recent = System.currentTimeMillis();
                recent.edit().putLong(r.dev.getAddress(), r.recent).apply();
                if (mine) {
                    // The TV plays on one set: the one just chosen becomes the output, the others let go.
                    call(setActive, r.dev);
                    for (Row other : rows) {
                        if (other != r && other.dev != null && other.state == BluetoothProfile.STATE_CONNECTED) {
                            call(disconnect, other.dev);
                        }
                    }
                    click.open();
                    view.postDelayed(view::close, CLOSE_AFTER);
                }
            } else if (state == BluetoothProfile.STATE_DISCONNECTED && mine) {
                r.trying = false;
                r.failed = true;
            }
            Row focused = view.focusedRow();
            sortRows();
            view.refocus(focused);
            view.invalidate();
        }
    };

    private static int mix(int a, int b, float f) {
        f = Math.max(0, Math.min(1, f));
        return Color.argb(
                Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f),
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    private final class PanelView extends View {
        private static final float CARD_R = 44, ROW_R = 24, CHIP_R = 24, SYMBOL = 22;
        private static final int BLUE = 0xFF3F7CFF, GREEN = 0xFF30D158, ORANGE = 0xFFFF9F0A, GREY = 0xFF8E8E9A;

        private final float k;
        private int focus;
        private boolean closing;
        private final Spring show = new Spring(0.5f, 0.78f, 0);
        private final Spring lensY = new Spring(0.36f, 0.72f, 0);
        private final Spring press = new Spring(0.22f, 0.6f, 0);
        private long lastFrame;

        private final boolean night;
        private final int ink, focusInk, rowFill;
        private final String title = Ui.tr("Bluetooth"), subtitle = Ui.tr("Headphones and speakers"),
                none = Ui.tr("No headphones paired yet"), connected = Ui.tr("Connected"),
                connecting = Ui.tr("Connecting…"), disconnecting = Ui.tr("Disconnecting…"),
                notConnected = Ui.tr("Not connected"), failed = Ui.tr("Is it on and nearby?");
        private final Paint titleP, subP, nameP, statusP;
        private final android.text.TextPaint nameFit;   // measures long names for the ellipsis
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint layer = new Paint(), atop = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF(), card = new RectF();
        private LinearGradient tint, sheen, cardRim, rowRim, lens;
        private RadialGradient[] glows;
        private final float[] glowX = {0.85f, 0.1f, 0.6f}, glowY = {0.1f, 0.6f, 1f};
        private final Spoken spoken;

        private final Runnable frame = this::invalidate;

        PanelView(Context c, float k) {
            super(c);
            this.k = k;
            night = HomeData.get(c).isNight(System.currentTimeMillis());
            ink = night ? 0xFFFFFFFF : 0xFF1D1D1F;
            focusInk = night ? 0xFF1D1D1F : 0xFFFFFFFF;
            rowFill = night ? 0x17FFFFFF : 0x0D000000;
            titleP = Ui.text(Ui.semibold, 34 * k, ink);
            subP = Ui.text(Ui.medium, 22 * k, Ui.alpha(ink, 0.7f));
            nameP = Ui.text(Ui.semibold, 25 * k, ink);
            statusP = Ui.text(Ui.medium, 21 * k, ink);
            nameFit = new android.text.TextPaint(nameP);
            rim.setStyle(Paint.Style.STROKE);
            atop.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
            for (String s : new String[] {"bluetooth", "check", "sync", "settings"}) Symbols.warm(c, s, SYMBOL * k);
            setFocusable(true);
            show.target = 1;
            spoken = new Spoken(this, new Spoken.Source() {
                @Override public void items(List<Integer> out) {
                    int first = firstRow();
                    for (int i = first; i < Math.min(rows.size(), first + ROWS_VISIBLE); i++) out.add(i + 1);
                }
                @Override public String text(int id) {
                    int i = id - 1;
                    if (i < 0 || i >= rows.size()) return "";
                    Row r = rows.get(i);
                    String s = status(r);
                    return s.isEmpty() ? r.name : r.name + ", " + s;
                }
                @Override public boolean bounds(int id, Rect out) {
                    int i = id - 1;
                    if (i < 0 || i >= rows.size()) return false;
                    float y = rowTop(i);
                    out.set(Math.round(PAD * k), Math.round(y), Math.round(getWidth() - PAD * k), Math.round(y + ROW_H * k));
                    return true;
                }
                @Override public int focused() { return focus + 1; }
                @Override public void focus(int id) {
                    focus = Math.max(0, Math.min(rows.size() - 1, id - 1));
                    aimLens(false);
                    invalidate();
                }
                @Override public void click(int id) { choose(rows.get(focus)); }
            });
        }

        @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
            return spoken;
        }

        Row focusedRow() {
            return focus < rows.size() ? rows.get(focus) : null;
        }

        /** Keeps the focus on the same row when the list reorders (a device connected or let go). */
        void refocus(Row r) {
            int i = r == null ? -1 : rows.indexOf(r);
            if (i >= 0 && i != focus) {
                focus = i;
                aimLens(true);
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            card.set(0, 0, w, h);
            // Nearly solid: it opens over the home screen's own top buttons and clock, which mustn't read through.
            tint = night ? new LinearGradient(0, 0, 0, h, 0xFC2C2C30, 0xFE1C1C1E, Shader.TileMode.CLAMP)
                    : new LinearGradient(0, 0, 0, h, 0xFEFBFBFD, 0xFCEBEBF0, Shader.TileMode.CLAMP);
            sheen = new LinearGradient(0, 0, 0, h * 0.42f, night ? 0x1FFFFFFF : 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
            cardRim = new LinearGradient(0, 0, w, h, new int[] {0xB3FFFFFF, 0x1AFFFFFF, 0x14FFFFFF, 0x66FFFFFF},
                    new float[] {0, 0.35f, 0.65f, 1}, Shader.TileMode.CLAMP);
            rowRim = night ? new LinearGradient(0, 0, 0, ROW_H * k, 0x40FFFFFF, 0x0AFFFFFF, Shader.TileMode.CLAMP)
                    : new LinearGradient(0, 0, 0, ROW_H * k, 0x0A000000, 0x1A000000, Shader.TileMode.CLAMP);
            lens = night ? new LinearGradient(0, 0, 0, ROW_H * k, 0xFFFFFFFF, 0xFFE4E8F4, Shader.TileMode.CLAMP)
                    : new LinearGradient(0, 0, 0, ROW_H * k, 0xFF3A3A3C, 0xFF1D1D1F, Shader.TileMode.CLAMP);
            float r = 360 * k;
            glows = new RadialGradient[] {
                new RadialGradient(0, 0, r, 0x263F7CFF, 0x003F7CFF, Shader.TileMode.CLAMP),
                new RadialGradient(0, 0, r, 0x2022C4FF, 0x0022C4FF, Shader.TileMode.CLAMP),
                new RadialGradient(0, 0, r * 0.85f, 0x1A30D158, 0x0030D158, Shader.TileMode.CLAMP),
            };
            aimLens(true);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            spoken.readAgain();
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(frame);
            super.onDetachedFromWindow();
        }

        void close() {
            if (closing) return;
            closing = true;
            show.target = 0;
            invalidate();
        }

        private int firstRow() {
            return Math.max(0, Math.min(focus - ROWS_VISIBLE + 1, rows.size() - ROWS_VISIBLE));
        }

        private float rowTop(int i) {
            return HEADER * k + (i - firstRow()) * (ROW_H + ROW_GAP) * k;
        }

        private void aimLens(boolean snap) {
            float y = rowTop(focus);
            if (snap) lensY.snap(y);
            else lensY.target = y;
        }

        private boolean busy() {
            for (Row r : rows) {
                if (r.trying || r.state == BluetoothProfile.STATE_DISCONNECTING) return true;
            }
            return false;
        }

        private String status(Row r) {
            if (r.dev == null) return "";
            if (r.trying || r.state == BluetoothProfile.STATE_CONNECTING) return connecting;
            if (r.state == BluetoothProfile.STATE_CONNECTED) return connected;
            if (r.state == BluetoothProfile.STATE_DISCONNECTING) return disconnecting;
            if (r.failed) return failed;
            return r.state < 0 ? "" : notConnected;
        }

        @Override protected void onDraw(Canvas c) {
            long now = SystemClock.uptimeMillis();
            float dt = lastFrame == 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
            lastFrame = now;
            boolean moving = show.step(dt) | lensY.step(dt) | press.step(dt);
            if (closing && show.value < 0.03f) {
                finish();
                return;
            }
            float s = Math.max(0, show.value);
            c.save();
            c.translate((1 - s) * (getWidth() + MARGIN * k), 0);   // slides in from the right edge
            c.saveLayerAlpha(card, Math.round(255 * Math.min(1, s * 1.4f)));
            drawGlass(c);
            c.drawText(title, PAD * k, (PAD + 30) * k, titleP);
            c.drawText(rows.size() > 1 ? subtitle : none, PAD * k, (PAD + 66) * k, subP);
            drawRows(c, now);
            c.restore();
            c.restore();
            if (moving || busy()) {
                postOnAnimation(frame);   // the spinner turns while a set connects
            } else {
                lastFrame = 0;
            }
        }

        private void drawGlass(Canvas c) {
            float r = CARD_R * k;
            c.saveLayer(card, layer);
            fill.setAlpha(255);
            fill.setShader(tint);
            c.drawRoundRect(card, r, r, fill);
            fill.setShader(null);
            float w = card.width(), h = card.height();
            for (int i = 0; i < glows.length; i++) {
                c.save();
                c.translate(glowX[i] * w, glowY[i] * h);
                atop.setShader(glows[i]);
                c.drawCircle(0, 0, 380 * k, atop);
                c.restore();
            }
            atop.setShader(null);
            c.restore();
            fill.setShader(sheen);
            c.drawRoundRect(card, r, r, fill);
            fill.setShader(null);
            rim.setStrokeWidth(1.6f * k);
            rim.setShader(cardRim);
            rect.set(card);
            rect.inset(0.8f * k, 0.8f * k);
            c.drawRoundRect(rect, r, r, rim);
            rim.setShader(null);
        }

        private void drawRows(Canvas c, long now) {
            float r = ROW_R * k, x = PAD * k, w = getWidth() - 2 * PAD * k;
            int first = firstRow(), last = Math.min(rows.size(), first + ROWS_VISIBLE);
            for (int i = first; i < last; i++) {
                float y = rowTop(i);
                rect.set(x, y, x + w, y + ROW_H * k);
                fill.setColor(rowFill);
                c.drawRoundRect(rect, r, r, fill);
                c.save();
                c.translate(x, y);
                rim.setStrokeWidth(1.2f * k);
                rim.setShader(rowRim);
                rect.set(0.6f * k, 0.6f * k, w - 0.6f * k, ROW_H * k - 0.6f * k);
                c.drawRoundRect(rect, r, r, rim);
                rim.setShader(null);
                c.restore();
            }
            drawLens(c, x, w, r);
            for (int i = first; i < last; i++) {
                Row row = rows.get(i);
                float y = rowTop(i), cy = y + ROW_H * k / 2;
                float on = Math.max(0, 1 - Math.abs(lensY.value - y) / (ROW_H * k));
                boolean isOn = row.state == BluetoothProfile.STATE_CONNECTED && !row.trying;
                int chip = row.dev == null ? GREY : isOn ? GREEN : BLUE;
                drawChip(c, x + (20 + CHIP_R) * k, cy, chip, row.dev == null ? "settings" : isOn ? "check" : "bluetooth");
                int text = mix(ink, focusInk, on);
                nameP.setColor(text);
                String st = status(row);
                float statusW = st.isEmpty() ? 0 : statusP.measureText(st) + (row.trying ? 34 * k : 0);
                float nameX = x + (20 + 2 * CHIP_R + 18) * k, room = x + w - 22 * k - statusW - 18 * k - nameX;
                String name = TextUtils.ellipsize(row.name, nameFit, room,
                        TextUtils.TruncateAt.END).toString();
                c.drawText(name, nameX, cy + Ui.halfCap(nameP), nameP);
                if (st.isEmpty()) continue;
                int tone = row.failed ? ORANGE : isOn ? GREEN : Ui.alpha(text, 0.7f);
                if (on > 0.5f && !row.failed) tone = Ui.alpha(text, 0.75f);
                statusP.setColor(tone);
                float sx = x + w - 22 * k - statusP.measureText(st);
                c.drawText(st, sx, cy + Ui.halfCap(statusP), statusP);
                if (row.trying) {
                    c.save();
                    c.rotate((now % 1000) * 0.36f, sx - 20 * k, cy);
                    Symbols.draw(getContext(), c, "sync", sx - 20 * k, cy, SYMBOL * k, tone);
                    c.restore();
                }
            }
        }

        /** The bright focus lens on the focused row, with a soft glow, squashing a little on OK. */
        private void drawLens(Canvas c, float x, float w, float radius) {
            float stretch = Math.min(0.14f, Math.abs(lensY.velocity) / (9000 * k));
            float h = ROW_H * k * (1 + stretch) * (1 - 0.04f * press.value);
            float ww = w * (1 - stretch * 0.4f) * (1 - 0.04f * press.value);
            float cx = x + w / 2, cy = lensY.value + ROW_H * k / 2;
            for (int i = 3; i >= 1; i--) {
                float g = i * 7 * k;
                rect.set(cx - ww / 2 - g, cy - h / 2 - g, cx + ww / 2 + g, cy + h / 2 + g);
                fill.setColor(Ui.alpha(BLUE, 0.10f));
                c.drawRoundRect(rect, radius + g, radius + g, fill);
            }
            rect.set(cx - ww / 2, 0, cx + ww / 2, h);
            c.save();
            c.translate(0, cy - h / 2);
            fill.setAlpha(255);
            fill.setShader(lens);
            c.drawRoundRect(rect, radius, radius, fill);
            fill.setShader(null);
            rim.setStrokeWidth(1.4f * k);
            rim.setColor(night ? 0xFFFFFFFF : 0x33000000);
            c.drawRoundRect(rect, radius, radius, rim);
            c.restore();
        }

        private void drawChip(Canvas c, float cx, float cy, int color, String symbol) {
            float r = CHIP_R * k;
            fill.setAlpha(255);
            fill.setShader(null);
            fill.setColor(color);
            c.drawCircle(cx, cy, r, fill);
            rim.setStrokeWidth(1f * k);
            rim.setColor(Ui.alpha(0xFFFFFFFF, 0.4f));
            c.drawCircle(cx, cy, r - 0.5f * k, rim);
            Symbols.draw(getContext(), c, symbol, cx, cy, SYMBOL * k, 0xFFFFFFFF);
        }

        boolean onKey(KeyEvent e) {
            if (closing) return true;
            int code = e.getKeyCode();
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            switch (code) {
                case KeyEvent.KEYCODE_BACK:
                    if (!down) close();
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down) {
                        int before = focus;
                        focus = code == KeyEvent.KEYCODE_DPAD_UP ? Math.max(0, focus - 1) : Math.min(rows.size() - 1, focus + 1);
                        if (focus != before) {
                            click.move();
                            aimLens(false);
                            invalidate();
                            spoken.focusMoved();
                        }
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    if (down && e.getRepeatCount() == 0) {
                        press.target = 1;
                        invalidate();
                    } else if (!down) {
                        press.target = 0;
                        invalidate();
                        if (spoken.keyClick() && focus < rows.size()) {
                            click.open();
                            choose(rows.get(focus));
                        }
                    }
                    return true;
                default:
                    return false;
            }
        }
    }
}
