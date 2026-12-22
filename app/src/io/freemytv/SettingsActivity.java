package io.freemytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Free My TV's settings (the app's icon, "All Apps", or the gear on the home screen), in the style of Apple TV's
 * settings: the big symbol and title on the left, the list on the right with the focused row in white. "Home screen"
 * opens the Free My TV / Original choice (with a check on the current one); the switch runs in the main process
 * (HomeMode) and this screen only asks for it and follows the state file.
 */
public class SettingsActivity extends Activity {
    /**
     * Opens these settings on Fire TV: the app's icon and Launcher Manager start the home screen there, so only this
     * extra (the gear on the home screen) keeps the settings themselves open.
     */
    static final String EXTRA_SETTINGS = "io.freemytv.SETTINGS";

    private SettingsView view;
    private DreamView preview;   // "Screensaver": the screensaver right here, without changing the system setting

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (openFireHome(getIntent())) return;
        Watchdog.install(this);
        AppUpdates.schedule(this);   // the update checks, once (a fresh install has had no boot or update yet)
        Ui.init(this);
        SleepTimer.listen(this);   // :home may start here, from the launcher icon
        SleepTimer.check(this);
        view = new SettingsView(this);
        setContentView(view);
    }

    /**
     * Fire TV: Amazon keeps the Home button, so the app's icon and Launcher Manager open the home screen
     * (FireHomeActivity) directly. Launcher Manager may start this activity by name, without a launcher category, so
     * every launch goes to the home screen unless it comes from our gear (EXTRA_SETTINGS) or asks for the preview.
     */
    private boolean openFireHome(Intent intent) {
        if (!HomeMode.AMAZON || intent == null) return false;
        if (intent.getBooleanExtra("screensaver", false) || intent.getBooleanExtra(EXTRA_SETTINGS, false)) return false;
        startActivity(new Intent(this, FireHomeActivity.class));
        finish();
        return true;
    }

    /** The CVTE sources arriving (#577), told on the read's thread: judge the rows again and draw them. */
    private final Runnable cvteArrived = () -> { if (view != null) view.post(view::sourcesArrived); };

    @Override protected void onResume() {
        super.onResume();
        if (view == null) return;
        view.resume();
        HomeApps.whenCvteArrives(cvteArrived);
        // From ADB: am start -n io.freemytv/.SettingsActivity --ez screensaver true (straight to the preview).
        if (preview == null && getIntent().getBooleanExtra("screensaver", false)) {
            getIntent().removeExtra("screensaver");
            view.pause();
            showPreview();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (openFireHome(intent)) return;
        setIntent(intent);
    }

    @Override protected void onPause() {
        HomeApps.forgetCvteArrives(cvteArrived);
        closePreview();     // before pausing the view: closing the preview resumes it (view.resume)
        if (view != null) view.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (view != null) view.stopKeyPage();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (preview != null) {
            // Like the real screensaver: arrows, OK or Back close it (other keys go on to the system); with Watch from the
            // screensaver on, OK opens the title first.
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_BACK:
                    if (event.getAction() == KeyEvent.ACTION_UP) {
                        boolean ok = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER || event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                        if (ok && Prefs.saverWatch()) preview.watch();
                        closePreview();
                    }
                    return true;
                default:
                    return super.dispatchKeyEvent(event);
            }
        }
        if (view.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    void showPreview() {
        preview = new DreamView(this);
        setContentView(preview);
        preview.start();
    }

    private void closePreview() {
        if (preview == null) return;
        preview.stop();
        preview = null;
        setContentView(view);
        view.resume();
    }

    static final class SettingsView extends View implements Choreographer.FrameCallback {
        private static final int MAIN = 0, HOME_CHOICE = 1, HOME_SETTINGS = 2, REMOTE_KEYS = 3, PICKER = 4, SHELF_EDIT = 5,
                POWER = 6, TMDB_KEY = 7, PICKS = 8, PICK_FROM = 9, WATCH_APPS = 10, QUOTES = 11,
                NOTES = 12, UPDATES = 13;
        private static final float LIST_ROW_H = 68, LIST_ROW_GAP = 6;
        private static final int PICK_VISIBLE = 9;
        private static final float LIST_X = 1000, LIST_R = 1824, LIST_TOP = 186, ROW_GAP = 8, CHOICE_H = 104;
        // The main menu: ten rows, then the comparison, the picks (with the Watchmode credit) and two notices, all on
        // one 1080 px screen: the rows share the 462 px that seven took.
        private static final float MAIN_TOP = 140, ROW_H = 42.2f, MAIN_GAP = 4;
        /** Updates, just above TV Settings (the last row). */
        private static final int MAIN_UPDATES = 8;
        private static final int AMBER = 0xFFFFC266, INK = 0xFF1C1C1E;

        private final SettingsActivity activity;
        private final Scene scene = new Scene();
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Spring[] pop = new Spring[12];
        private final List<String> appPkgs = new ArrayList<>(), appLabels = new ArrayList<>();
        // The list picker (the app of a remote button): what it shows, which one is in use, where we are.
        private final List<String> pickLabels = new ArrayList<>();
        // The shelf editor (also the top buttons' one, with editingTop): what it can hold (selected ones first, in
        // order) and the selection.
        private final List<String[]> shelfRows = new ArrayList<>();
        private boolean someServicesOff;   // is a streaming service on the TV switched off in Picks from (counted when the screen opens)
        private final List<String[]> services = new ArrayList<>();   // {key, name} of the streaming services on the TV (Picks from)
        private final List<String> shelfOrder = new ArrayList<>();
        private boolean editingTop;
        private boolean editingInputs;   // the editor edits the drawer's inputs instead of the shelf or top buttons
        /** The shelf editor's first row: the order set here or the last one opened first (Prefs.shelfRecent). */
        private static final String ORDER_ROW = "#order";
        private int pickFor, pickCurrent, pickScroll;   // pickFor: the remote button (index + 1)
        private float touchX, touchY;
        private static final int PICK_CITY = 0, PICK_LANGUAGE = -1, PICK_SLEEP = -2, PICK_PLACE = -3, PICK_PHOTOS = -4,
                PICK_ALBUM = -5, PICK_UPDATES = -6;
        /**
         * The pickers from PICK_SLEEP down (Sleep Timer's, then My Photos' with Immich): their choices as {value, name},
         * and the value now.
         */
        private final List<String[]> choices = new ArrayList<>();
        private String choiceNow = "";
        private final List<String[]> cities = new ArrayList<>();
        private String cityStatus = "";
        private JSONObject updates = new JSONObject();   // Updates' file (the main process writes it), read in poll
        private long checkAskedAt, installAskedAt;       // OK on Updates, on the wall clock as the file's "at"
        private String installed = "";                   // this app's version (an update starts a new process)
        /** App Updates (the Updates screen): the setting, the picked apps, the known apps on this TV and the last check. */
        private String updMode = AppUpdates.OFF;
        private Set<String> updPicked = new HashSet<>();
        private List<AppUpdates.Source> updApps = new ArrayList<>();
        private JSONObject updStatus = new JSONObject();
        // TMDB key: the page a phone opens (KeyPage), its QR code and what the screen says, all made when they change,
        // never while drawing.
        private KeyPage keyPage;
        private boolean keyWatchmode;   // the screen is the Watchmode key's, else TMDB's
        private Bitmap keyQr;
        private boolean keyChecking;
        private int[] keyRowIds = new int[0];
        private StaticLayout keyPurpose, keySteps, keyStatus;
        private String keyHelp;   // the purpose and the steps, for TalkBack
        private Paint keyHeading, keyUrl, qrPaint, qrSlot;
        // Continue Watching apps: {package, name}, null until the background scan is done; hidden items when opened.
        private List<String[]> watchApps;
        private int watchScan, watchHiddenCount;
        private final RectF tmp = new RectF(), rowRect = new RectF(), focusBox = new RectF();
        private JSONObject state = new JSONObject(), recs = new JSONObject();
        private boolean hasKey;
        private int screen = MAIN, focus;
        private boolean running, okDown, backDown, wasBusy, framePending;
        private String pollStamp = "";
        private StaticLayout errorLayout;   // the last error, wrapped (rebuilt only when it changes)
        private StaticLayout fireLayout;    // Fire TV: where to turn the service on (rebuilt with the size or language)
        private String fireShown;
        private Toast whyToast;   // why the focused option is unavailable
        private String[] whyRows;  // each row's reason, worked out once per screen (null: again on the next frame)
        private int whyScreen = -1, whyScroll = -1;
        private boolean whyDollar;
        private String liveButtonText;   // Home Settings > Live TV button's value (liveButtonValue)
        private int liveButtonAt;
        private String powerOnText;   // Home Settings > At power-on's value (powerOnValue)
        private int powerOnAt;
        private int sleepLeft;     // the sleep timer's minutes left, read with the state, not on every frame
        private int whyState = -1;
        private String errorShown;
        private final Spoken spoken;
        private long startedAt, lastNanos, pendingAt, lastSky;
        // The aurora's own clock, which runs only in the frames drawn: it rests with the screen, and the next key or the
        // minute's redraw doesn't jump it ahead (at this speed, a minute moves it a whole noise cell).
        private float skySeconds;
        private long requestedAt;   // the switch asked for: its stamp, to tell whether its job ever started
        private boolean stalled;    // it didn't: a TV maker's background blocker (stalledText says what to do)
        private boolean homeTaken;  // Free My TV mode, but Home opens a launcher they installed (read when Home Screen opens)
        private boolean fireService;   // Fire TV: RemoteKeyService is on, so Home brings Free My TV back
        private final boolean phone;   // installed on a phone: the settings say where it goes (HomeMode.phone)
        private int w, h;
        private float k = 1;
        // Burn-in: where the text and rows are drawn this minute (BurnIn); the background stays.
        private int burnX, burnY;
        private Paint title, subtitle, version, rowLabel, rowValue, rowSub, header, cellLabel, cellValue, warn, spinner, white, shadow;
        private TextPaint notice, rowValueFit;

        private final Runnable poll = new Runnable() {
            @Override public void run() {
                if (!running) return;
                clampHomeScroll();
                state = HomeMode.state(getContext());
                checkDebugging();
                fireService = HomeMode.fireServiceOn(getContext());
                sleepLeft = SleepTimer.minutesLeft(getContext());
                hasKey = Recs.hasKey(getContext());
                recs = Recs.status(getContext());
                updates = Updates.state(getContext());
                String hintWas = screen == UPDATES ? updateHint() : "";
                readUpdates();   // two small files, for the Updates screen
                readNotes();
                if (screen == UPDATES && !hintWas.equals(updateHint())) {
                    spoken.focusMoved();   // TalkBack reads what the check found
                }
                boolean nowBusy = !busyText().isEmpty();
                if (nowBusy) {
                    pendingAt = 0;
                    stalled = false;
                } else if (pendingAt != 0 && SystemClock.uptimeMillis() - pendingAt >= 10_000) {
                    // Asked 10 s ago and its job never ran: say why, rather than quietly showing Original again (#364).
                    pendingAt = 0;
                    if (!ModeJob.started(getContext(), requestedAt)) {
                        stalled = true;
                        AppLog.w("the switch's job didn't start" + (RemoteKeys.TCL ? " (TCL's AUTO_START not allowed?)" : ""));
                        announceForAccessibility(stalledText());
                    }
                }
                // What can change the reasons away from a key: a switch (or the watchdog's revert), the overlay's and the
                // listener's checks, and on Home Settings the Dollar row coming or going with a price fetch (only there:
                // the other screens don't load HomeData for it).
                int whyNow = (freeActive() ? 1 : 0) | (Capabilities.refused(getContext(), Capabilities.OVERLAY) ? 2 : 0)
                        | (Capabilities.refused(getContext(), Capabilities.LISTENER) ? 4 : 0)
                        | ((screen == HOME_SETTINGS || screen == QUOTES) && dollar() ? 8 : 0);
                if (whyNow != whyState) whyRows = null;
                whyState = whyNow;
                // A switch just ended: TalkBack reads how it went (the newest notice).
                JSONArray notices = state.optJSONArray("notices");
                if (wasBusy && !nowBusy && notices != null && notices.length() > 0) {
                    JSONObject newest = notices.optJSONObject(0);
                    if (newest != null) announceForAccessibility(newest.optString("text"));
                }
                wasBusy = nowBusy;
                // Redrawn only when something shown changed: also My Photos' count (Immich's arrive while it shows) and
                // the minute (the notices' "{n} min ago").
                String stamp = state.toString() + recs.toString() + updates.toString() + ":" + notesVersion + notesUnread + ":" + sleepLeft + ":" + whyNow
                        + ":" + hasKey + ":" + pendingAt + ":" + stalled + ":" + busy() + ":" + updatesValue()
                        + ":" + updMode + updPicked + updStatus
                        + ":" + (Trakt.available() ? traktValue() : "") + ":" + (Plex.available() ? watchValue(Plex.PKG) : "")
                        + ":" + System.currentTimeMillis() / 60_000
                        + ":" + (screen == HOME_SETTINGS ? Photos.files(getContext()).size() : 0) + ":" + BurnIn.step() + ":" + fireService;
                if (!stamp.equals(pollStamp)) invalidate();
                pollStamp = stamp;
                handler.postDelayed(this, busy() || updating() ? 500 : 2000);
            }
        };

        SettingsView(SettingsActivity a) {
            super(a);
            activity = a;
            for (int i = 0; i < pop.length; i++) pop[i] = new Spring(0.28f, 0.85f, 0);
            Shaders.settings(scene.palette);
            scene.setMotion(0.5f, 0.2f);
            phone = HomeMode.phone(a);
            fireService = HomeMode.fireServiceOn(a);
            scene.applyPalette();
            setFocusable(true);
            setContentDescription("Free My TV");
            installed = Updates.installedVersion(a);
            readNotes();
            // TalkBack: one item per row, id = row + 1.
            spoken = new Spoken(this, new Spoken.Source() {
                @Override public void items(List<Integer> out) { for (int i = 1; i <= rowCount(); i++) out.add(i); }
                @Override public String text(int id) { return id >= 1 && id <= rowCount() ? rowText(id - 1) : ""; }
                @Override public boolean bounds(int id, Rect out) {
                    if (id < 1 || id > rowCount()) return false;
                    rowBox(id - 1).round(out);
                    return true;
                }
                @Override public int focused() { return focus + 1; }
                @Override public void focus(int id) {
                    if (screen == HOME_SETTINGS && full(pickScroll + focus) == TOP_ROW && id - 1 != focus) commitWatch();
                    focus = id - 1;
                    invalidate();
                }
                @Override public void click(int id) { activate(); }
            });
        }

        @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
            return spoken;
        }

        /** A row as TalkBack reads it: its name and its value, as on screen, and why where it's unavailable. */
        private String rowText(int row) {
            String why = unavailable(row);
            return why == null ? rowValueText(row) : rowValueText(row) + ", " + Ui.tr("Unavailable") + ". " + why;
        }

        private String rowValueText(int row) {
            switch (screen) {
                case MAIN: {
                    if (row == 0) {
                        String busyText = busyText();
                        String value = busy() ? (busyText.isEmpty() ? Ui.tr("Starting…") : busyText)
                                : freeActive() ? "Free My TV" : Ui.tr("Original");
                        return Ui.trf("Home Screen, {mode}", "mode", value);
                    }
                    String[] names = {Ui.tr("Screensaver, preview"), Ui.tr("Home Settings"),
                            Ui.tr("Shelf"), Ui.tr("Top Buttons"), Ui.tr("Inputs"), Ui.tr("Remote Buttons"),
                            Ui.tr("Sleep Timer"), Ui.tr("Updates") + ", " + updateModeName(updMode), Ui.tr("TV Settings")};
                    return row - 1 < names.length ? names[row - 1] : "";
                }
                case HOME_CHOICE: {
                    String name = row == 0 ? "Free My TV, " + (Capabilities.screensaver(getContext()) && !HomeMode.AMAZON
                            ? Ui.tr("no ads, with the new screensaver") : Ui.tr("no ads"))
                            : "Original, " + Ui.tr("the TV's factory home screen");
                    boolean inUse = row == 0 ? freeActive() && !homeTaken : !freeActive();
                    return name + (inUse ? Ui.tr(". In use") : "") + ", " + Ui.trf("{i} of {n}", "i", row + 1, "n", 2);
                }
                case HOME_SETTINGS:
                case REMOTE_KEYS:
                case PICKS:
                case QUOTES:
                case POWER:
                case UPDATES: {
                    boolean keys = screen == REMOTE_KEYS || screen == UPDATES;
                    String[] labels = listLabels(), values = listValues();
                    int at = keys ? row : pickScroll + row;
                    return at >= labels.length || at >= values.length ? "" : values[at].equals("›") ? labels[at] : labels[at] + ", " + values[at];   // "›" is only drawn
                }
                case PICKER: {
                    int at = pickScroll + row;
                    if (at >= pickLabels.size()) return "";
                    // "›" (Immich albums opens a list) is only drawn, as in Home Settings
                    return pickLabels.get(at).replace("›", "").trim() + (at == pickCurrent ? Ui.tr(", selected") : "")
                            + ", " + Ui.trf("{i} of {n}", "i", at + 1, "n", pickLabels.size());
                }
                case PICK_FROM: {
                    int at = pickScroll + row;
                    if (at >= services.size()) return "";
                    return services.get(at)[1] + ", " + onOff(!Prefs.serviceOff(services.get(at)[0])) + ", " + Ui.trf("{i} of {n}", "i", at + 1, "n", services.size());
                }
                case WATCH_APPS: {
                    int at = pickScroll + row;
                    if (watchApps == null || at >= listSize()) return "";
                    if (at == watchApps.size()) return hiddenLabel();
                    String[] app = watchApps.get(at);
                    return app[1] + ", " + watchValue(app[0]) + ", "
                            + Ui.trf("{i} of {n}", "i", at + 1, "n", watchApps.size());
                }
                case SHELF_EDIT: {
                    int at = pickScroll + row;
                    if (at >= shelfRows.size()) return "";
                    String[] app = shelfRows.get(at);
                    if (app[0].equals(ORDER_ROW)) return app[1] + ", " + shelfOrderValue();
                    int place = shelfOrder.indexOf(app[0]);
                    if (editingTop) {
                        return app[1] + ", " + (place >= 0 ? Ui.trf("in the top buttons, place {n}", "n", place + 1)
                                : Ui.tr("not in the top buttons"));
                    }
                    if (editingInputs) {
                        return app[1] + ", " + (place >= 0 ? Ui.trf("in the inputs, place {n}", "n", place + 1)
                                : Ui.tr("not in the inputs"));
                    }
                    return app[1] + ", " + (place >= 0 ? Ui.trf("on the shelf, place {n}", "n", place + 1)
                            : Ui.tr("not on the shelf"));
                }
                case TMDB_KEY:
                    if (row >= keyRowIds.length) return "";
                    // TalkBack can't see the drawn text: the first row also says what the key is for and how to get one.
                    return row == 0 && keyHelp != null ? keyLabel(keyRowIds[0]) + ". " + keyHelp : keyLabel(keyRowIds[row]);
                case NOTES: return notesSpoken();
                default:
                    return "";
            }
        }

        private RectF rowBox(int row) {
            float top, height;
            if (screen == NOTES) {   // one item: the whole text
                focusBox.set(LIST_X * k, LIST_TOP * k, LIST_R * k, NOTES_BOTTOM * k);
                return focusBox;
            }
            if (screen == MAIN) {
                top = MAIN_TOP + row * (ROW_H + MAIN_GAP);
                height = ROW_H;
            } else if (screen == HOME_CHOICE) {
                top = LIST_TOP + 20 + row * (CHOICE_H + ROW_GAP);
                height = CHOICE_H;
            } else {
                top = LIST_TOP + 20 + row * (LIST_ROW_H + LIST_ROW_GAP);
                height = LIST_ROW_H;
            }
            focusBox.set(LIST_X * k, top * k, LIST_R * k, (top + height) * k);
            return focusBox;
        }

        void resume() {
            if (running) return;
            running = true;
            whyRows = null;
            clampHomeScroll();
            liveButtonText = powerOnText = null;   // the device on the port may have another name by now
            startedAt = SystemClock.uptimeMillis();
            lastNanos = 0;
            handler.post(poll);
            if (watchGrantPending) handler.postDelayed(askWatch, WATCH_GRANT_MS);
            invalidate();
            spoken.readAgain();
            Photos.importInbox(getContext(), this::invalidate);   // photos a computer just sent
        }

        void pause() {
            commitWatch();
            Plex.cancelSignIn();   // leaving Settings ends a sign-in still waiting for its code
            if (running && !busy() && memoryMissing()) {   // measured once the home screen is back in front
                AppLog.w("memory of " + state.optString("mode") + " missing: measuring again");
                ModeJob.schedule(getContext(), ModeJob.MEMORY, state.optString("mode"), 5_000);
            }
            running = false;
            handler.removeCallbacks(poll);
            handler.removeCallbacks(askWatch);
            Choreographer.getInstance().removeFrameCallback(this);
            framePending = false;
            if (keyPage != null) {   // the phone's page answers only while its code shows (not after Home, standby, another app)
                stopKeyPage();
                setKeyStatus(Ui.tr("This code has expired."), false);
                keyRowsChanged();
            }
        }

        @Override public void doFrame(long frameTimeNanos) {
            framePending = false;
            if (!running) return;
            invalidate();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            w = width;
            h = height;
            k = w / 1920f;
            scene.setSize(w, h);
            Symbols.warm(getContext(), "sparkles", 150 * k);
            Symbols.warm(getContext(), "chevron_right", 22 * k);
            Symbols.warm(getContext(), "check", 26 * k);
            title = Ui.text(Ui.displaySemibold, 50 * k, 0xFFFFFFFF);
            title.setTextAlign(Paint.Align.CENTER);
            subtitle = Ui.text(Ui.regular, 26 * k, 0x99FFFFFF);
            subtitle.setTextAlign(Paint.Align.CENTER);
            version = Ui.text(Ui.regular, 22 * k, 0x66FFFFFF);
            version.setTextAlign(Paint.Align.CENTER);
            rowLabel = Ui.text(Ui.medium, 30 * k, 0xF2FFFFFF);
            rowValue = Ui.text(Ui.regular, 28 * k, 0x8CFFFFFF);
            rowValue.setTextAlign(Paint.Align.RIGHT);
            rowValueFit = new TextPaint(rowValue);
            rowSub = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            header = Ui.text(Ui.semibold, 21 * k, 0x73FFFFFF);
            header.setLetterSpacing(0.06f);
            cellLabel = Ui.text(Ui.regular, 25 * k, 0xD9FFFFFF);
            cellValue = Ui.numbers(Ui.regular, 25 * k, 0xD9FFFFFF);
            cellValue.setTextAlign(Paint.Align.RIGHT);
            warn = Ui.text(Ui.regular, 23 * k, AMBER);
            notice = new TextPaint(Ui.text(Ui.regular, 23 * k, 0xB3FFFFFF));
            spinner = new Paint(Paint.ANTI_ALIAS_FLAG);
            spinner.setStyle(Paint.Style.STROKE);
            spinner.setStrokeCap(Paint.Cap.ROUND);
            spinner.setStrokeWidth(3.5f * k);
            white = new Paint(Paint.ANTI_ALIAS_FLAG);
            white.setColor(0xFFF5F5F7);
            shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
            shadow.setMaskFilter(new BlurMaskFilter(22 * k, BlurMaskFilter.Blur.NORMAL));
            keyHeading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            keyUrl = Ui.text(Ui.medium, 27 * k, 0xF2FFFFFF);
            qrPaint = new Paint();   // no filtering: each module stays a sharp square
            qrPaint.setFilterBitmap(false);
            qrSlot = new Paint(Paint.ANTI_ALIAS_FLAG);
            qrSlot.setColor(0x14FFFFFF);
        }

        private boolean busy() {
            return !busyText().isEmpty() || (pendingAt != 0 && SystemClock.uptimeMillis() - pendingAt < 10_000);
        }

        private String busyText() {
            long at = state.optLong("busyAt"), now = SystemClock.elapsedRealtime();
            boolean stale = now < at || now - at > 10 * 60_000L;
            return stale ? "" : state.optString("busy");
        }

        private boolean freeActive() {
            return HomeMode.FREE.equals(state.optString("mode")) && !state.optBoolean("homeReverted");
        }

        /** Memory is measured two minutes after a switch: until then its cells say it's coming. */
        private boolean memorySoon() {
            return System.currentTimeMillis() - state.optLong("since") < 180_000;
        }

        /**
         * The mode in use was measured at its switch, but its memory wasn't, well after it should have been (the job
         * didn't run, ADB was away, or its home screen wasn't in front then). Only after a switch: before one, asking
         * would bring up the TV's ADB prompt.
         */
        private boolean memoryMissing() {
            String mode = state.optString("mode");
            JSONObject metrics = state.optJSONObject("metrics");
            JSONObject m = metrics == null ? null : metrics.optJSONObject(mode);
            if (m == null || !state.has("since") || memorySoon()) return false;
            if (HomeMode.FREE.equals(mode) ? !freeActive() : state.optString("originalHome").isEmpty()) return false;
            return !m.has("memAvailableMB") || !m.has("homePssMB");
        }

        /**
         * Why a switch never started, and what to do. TCL's TclAppBoot blocks the job until its permission is allowed
         * from a computer, and an uninstall takes that back (#364, #375): the README's command, for both of its names.
         */
        private static String stalledText() {
            return RemoteKeys.TCL
                    ? Ui.trf("TCL blocks Free My TV from running in the background, so nothing changed. From a computer, "
                            + "run this, then try again: {command}", "command",
                            "adb shell \"appops set io.freemytv AUTO_START allow || appops set io.freemytv APP_AUTO_START allow\"")
                    : Ui.tr("The TV didn't let Free My TV run in the background, so nothing changed. Try again in a minute.");
        }

        private int rowCount() {
            switch (screen) {
                case MAIN: return 10;
                case HOME_CHOICE: return 2;
                case HOME_SETTINGS: return Math.min(SETTINGS_VISIBLE, settingLabels().length);
                case PICKER: return Math.min(PICK_VISIBLE, pickLabels.size());
                case SHELF_EDIT: return Math.min(PICK_VISIBLE, shelfRows.size());
                case POWER: return powerRows().length;
                case TMDB_KEY: return keyRowIds.length;
                case PICKS: return picksLabels().length;
                case QUOTES: return quotesLabels().length;
                case PICK_FROM: return Math.min(PICK_VISIBLE, services.size());
                case WATCH_APPS: return Math.min(PICK_VISIBLE, listSize());
                case UPDATES: return updateLabels().length;
                case NOTES: return 1;
                default: return Prefs.KEYS.length;
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (w == 0) return;
            long now = System.nanoTime();
            float dt = lastNanos == 0 ? 1 / 60f : Math.min(0.05f, (now - lastNanos) / 1e9f);
            lastNanos = now;
            boolean moving = screen == MAIN && busy(); // Only the main list draws the switch spinner.
            for (int i = 0; i < pop.length; i++) {
                pop[i].target = i == focus && i < rowCount() ? 1 : 0;
                moving |= pop[i].step(dt);
            }
            if (screen == NOTES) moving |= notesScroll.step(dt);
            // Frames only while something moves; whatever changes the screen calls invalidate(), which starts them again.
            if (running && moving && !framePending) {
                framePending = true;
                Choreographer.getInstance().postFrameCallback(this);
            }
            long up = SystemClock.uptimeMillis();
            float seconds = (up - startedAt) / 1000f;   // the spinner's
            skySeconds += dt;
            if (up - lastSky >= 100) {
                lastSky = up;
                scene.advance(skySeconds);
            }
            scene.drawBackground(c);

            // Burn-in: the title, rows and pictures step a few pixels off their resting place (the background stays).
            int burn = BurnIn.step();
            burnX = BurnIn.x(burn, k);
            burnY = BurnIn.y(burn, k);
            int save = c.save();
            c.translate(burnX, burnY);

            // On the left: big symbol, title, description.
            float cx = 500 * k;
            Symbols.draw(getContext(), c, "sparkles", cx, 400 * k, 150 * k, 0xEBFFFFFF);
            c.drawText("Free My TV", cx, 612 * k, title);
            c.drawText(Ui.tr("Your TV's home screen and screensaver"), cx, 660 * k, subtitle);
            c.drawText(versionName(getContext()), cx, 704 * k, version);

            if (screen == MAIN) drawMain(c, seconds); else if (screen == HOME_CHOICE) drawChoice(c); else if (screen == PICKER) drawPicker(c); else if (screen == SHELF_EDIT) drawShelfEditor(c);
            else if (screen == TMDB_KEY) drawKey(c);
            else if (screen == PICK_FROM) drawServices(c);
            else if (screen == WATCH_APPS) drawWatchApps(c);
            else if (screen == NOTES) drawNotes(c);
            else drawList(c);
            c.restoreToCount(save);
        }

        private void drawMain(Canvas c, float seconds) {
            boolean working = busy();
            String busyText = busyText();
            String mode = freeActive() ? "Free My TV" : Ui.tr("Original");
            String[] labels = {Ui.tr("Home Screen"), Ui.tr("Screensaver"),
                    Ui.tr("Home Settings"), Ui.tr("Shelf"), Ui.tr("Top Buttons"), Ui.tr("Inputs"),
                    Ui.tr("Remote Buttons"), Ui.tr("Sleep Timer"), Ui.tr("Updates"), Ui.tr("TV Settings")};
            String[] values = {working ? "" : mode, Ui.tr("Preview"), "", "", "", "", "", "", "", ""};
            for (int i = 0; i < labels.length; i++) {
                float y = (MAIN_TOP + i * (ROW_H + MAIN_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + ROW_H * k);
                float f = drawRowBackground(c, i);
                boolean off = unavailable(i) != null;
                int ink = off ? blend(0x73FFFFFF, 0x731C1C1E, f) : blend(0xF2FFFFFF, INK, f);
                rowLabel.setColor(ink);
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                c.drawText(labels[i], rowRect.left + 30 * k, base, rowLabel);
                float right = rowRect.right - 30 * k;
                if (off) {
                    rowValue.setColor(blend(0x59FFFFFF, 0x591C1C1E, f));
                    c.drawText(Ui.tr("Unavailable"), right, base, rowValue);
                } else if (i >= 2) {
                    float cw = Symbols.width(getContext(), "chevron_right", 22 * k);
                    Symbols.draw(getContext(), c, "chevron_right", right - cw / 2, rowRect.centerY(), 22 * k, blend(0x66FFFFFF, 0x991C1C1E, f));
                    if (i == 2 && notesUnread) drawDot(c, right - cw - 22 * k);   // What's new is in Home Settings
                } else if (i == 0 && working) {
                    // Switching: the current step in place of the value, with the spinning arc.
                    String text = busyText.isEmpty() ? Ui.tr("Starting…") : busyText;
                    rowValue.setColor(blend(0xB3FFFFFF, 0xB31C1C1E, f));
                    String shown = TextUtils.ellipsize(text, new TextPaint(rowValue), 470 * k, TextUtils.TruncateAt.END).toString();
                    c.drawText(shown, right, base, rowValue);
                    float sx = right - rowValue.measureText(shown) - 26 * k;
                    spinner.setColor(blend(0xFFFFFFFF, INK, f));
                    Ui.spinner(c, sx, rowRect.centerY(), 12 * k, seconds * 1.3f, spinner);
                } else {
                    rowValue.setColor(blend(0x8CFFFFFF, 0x8C1C1C1E, f));
                    c.drawText(values[i], right, base, rowValue);
                }
            }

            float y = (MAIN_TOP + labels.length * (ROW_H + MAIN_GAP) + 20) * k;
            String error = phone ? HomeMode.phoneText() : stalled ? stalledText() : state.optString("error");
            if (working && busyText.equals(Ui.tr("Accept “Allow USB debugging?” on the TV (tick “Always allow”)."))) {
                c.drawText(Ui.tr("On the TV: tick “Always allow” and press OK."),
                        LIST_X * k + 30 * k, y, warn);
                y += 46 * k;
            } else if (!working && !error.isEmpty()) {
                // The whole message, on up to five lines: some say what to do (the Wi-Fi one, #14). A stalled switch's
                // ends with a command, which must never be cut: eight there.
                int width = Math.round(760 * k);
                if (errorLayout == null || !error.equals(errorShown) || errorLayout.getWidth() != width) {
                    errorShown = error;
                    errorLayout = StaticLayout.Builder.obtain(error, 0, error.length(), new TextPaint(warn), width)
                            .setMaxLines(stalled ? 8 : 5).setEllipsize(TextUtils.TruncateAt.END).build();
                }
                c.save();
                c.translate(LIST_X * k + 30 * k, y - errorLayout.getLineBaseline(0));
                errorLayout.draw(c);
                c.restore();
                y += errorLayout.getLineBaseline(errorLayout.getLineCount() - 1) - errorLayout.getLineBaseline(0) + 46 * k;
            }
            y = drawComparison(c, y);
            y = drawRecs(c, y + 26 * k);
            drawNotices(c, y + 40 * k);
        }

        /** Home screen picks: status, and the credit TMDB asks for. */
        private float drawRecs(Canvas c, float y) {
            float x = LIST_X * k + 30 * k;
            c.drawText(Ui.tr("RECOMMENDATIONS"), x, y, header);
            String line;
            String error = recs.optString("error");
            int count = recs.optInt("count");
            if (!hasKey) line = Ui.tr("No TMDB key: add yours in Home Settings > TMDB key.");
            else if (error.equals(Recs.NO_KNOWN_APPS)) line = Ui.tr("None of the TV's streaming apps can give picks.");
            else if (error.equals(Recs.NO_APPS)) line = Ui.trf("TMDB has none of the TV's apps for tmdb_region={region}.", "region", Recs.REGION);
            else if (!error.isEmpty()) line = Ui.trf("Error: {error}.", "error", error);
            else if (count > 0) line = Ui.trf("On · {n} titles from the TV's apps, new ones every hour.", "n", count);
            else line = Ui.tr("Fetching titles…");
            c.drawText(TextUtils.ellipsize(line, notice, 790 * k, TextUtils.TruncateAt.END).toString(), x, y + 42 * k, notice);
            version.setTextAlign(Paint.Align.LEFT);
            c.drawText(Ui.tr("This product uses the TMDB API but is not endorsed or certified by TMDB."), x, y + 78 * k, version);
            if (!Recs.watchmodeKey().isEmpty()) {
                c.drawText(Ui.tr("Links to the titles by Watchmode."), x, y + 108 * k, version);
            }
            version.setTextAlign(Paint.Align.CENTER);
            return y + (Recs.watchmodeKey().isEmpty() ? 78 : 108) * k;
        }

        /** List row: no background; focused, white with a shadow (the Apple TV focus). Returns how focused it is. */
        private float drawRowBackground(Canvas c, int i) {
            float f = Ui.clamp(pop[i].value);
            if (f > 0.01f) {
                float s = 1 + 0.02f * f;
                float cx = rowRect.centerX(), cy = rowRect.centerY();
                tmp.set(cx - rowRect.width() * s / 2, cy - rowRect.height() * s / 2, cx + rowRect.width() * s / 2, cy + rowRect.height() * s / 2);
                float r = 18 * k * s;
                tmp.offset(0, 10 * k * f);
                shadow.setColor(Ui.alpha(0xFF000000, 0.4f * f));
                c.drawRoundRect(tmp, r, r, shadow);
                tmp.offset(0, -10 * k * f);
                white.setAlpha(Math.round(255 * f));
                c.drawRoundRect(tmp, r, r, white);
                rowRect.set(tmp);
            }
            return f;
        }

        private float drawComparison(Canvas c, float y) {
            float x = LIST_X * k + 30 * k, colA = LIST_R * k - 220 * k, colB = LIST_R * k - 30 * k;
            c.drawText(Ui.tr("COMPARISON"), x, y, header);
            JSONObject metrics = state.optJSONObject("metrics");
            JSONObject a = metrics == null ? null : metrics.optJSONObject(HomeMode.ORIGINAL);
            JSONObject b = metrics == null ? null : metrics.optJSONObject(HomeMode.FREE);
            if (a == null && b == null) {   // before the first switch: what the table will hold, not six dashes
                String line = Ui.tr("Measured at each switch, for both home screens.");
                c.drawText(TextUtils.ellipsize(line, notice, 790 * k, TextUtils.TruncateAt.END).toString(), x, y + 42 * k, notice);
                return y + 82 * k;
            }
            cellValue.setColor(0x73FFFFFF);
            c.drawText(Ui.tr("Original"), colA, y, cellValue);
            c.drawText("Free My TV", colB, y, cellValue);
            cellValue.setColor(0xD9FFFFFF);
            // The mode just switched to: its memory comes two minutes later, so its cells wait with "…", not "—".
            boolean soon = !busy() && memorySoon();
            JSONObject current = HomeMode.FREE.equals(state.optString("mode")) ? b : a;
            String[][] rows = {{Ui.tr("Home button"), "homeMs"}, {Ui.tr("Free memory"), "memAvailableMB"},
                    {Ui.tr("Home screen memory"), "homePssMB"}};
            for (int i = 0; i < rows.length; i++) {
                float base = y + (46 + 40 * i) * k;
                c.drawText(rows[i][0], x, base, cellLabel);
                boolean waits = soon && i > 0;
                c.drawText(metric(a, rows[i][1], waits && current == a), colA, base, cellValue);
                c.drawText(metric(b, rows[i][1], waits && current == b), colB, base, cellValue);
            }
            return y + (46 + 40 * rows.length) * k;
        }

        private void drawNotices(Canvas c, float y) {
            float x = LIST_X * k + 30 * k;
            c.drawText(Ui.tr("NOTICES"), x, y, header);
            JSONArray notices = state.optJSONArray("notices");
            int shown = 0;
            for (int i = 0; notices != null && i < notices.length() && shown < 2; i++) {
                JSONObject o = notices.optJSONObject(i);
                if (o == null) continue;
                String line = ago(o.optLong("at")) + " · " + o.optString("text");
                c.drawText(TextUtils.ellipsize(line, notice, 790 * k, TextUtils.TruncateAt.END).toString(), x, y + (42 + 38 * shown) * k, notice);
                shown++;
            }
            if (shown == 0) c.drawText(Ui.tr("None yet."), x, y + 42 * k, notice);
        }

        /** Home screen choice: Free My TV or the original, with a check on the one in use. */
        private void drawChoice(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(Ui.tr("Home Screen"), LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            // Fire TV keeps Amazon's screensaver, and its switch measures nothing.
            String free = Capabilities.screensaver(getContext()) && !HomeMode.AMAZON ? Ui.tr("No ads, with the new screensaver") : Ui.tr("No ads");
            String[][] options = {{"Free My TV", free},
                    {Ui.tr("Original"), Ui.tr("The TV's factory home screen")}};
            int current = !freeActive() ? 1 : homeTaken ? -1 : 0;   // neither: Home opens a launcher they installed
            for (int i = 0; i < 2; i++) {
                float y = (LIST_TOP + 20 + i * (CHOICE_H + ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + CHOICE_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                rowSub.setColor(blend(0x8CFFFFFF, 0x991C1C1E, f));
                c.drawText(options[i][0], rowRect.left + 30 * k, rowRect.top + 44 * k, rowLabel);
                c.drawText(options[i][1], rowRect.left + 30 * k, rowRect.top + 80 * k, rowSub);
                if (i == current) {
                    float cw = Symbols.width(getContext(), "check", 26 * k);
                    Symbols.draw(getContext(), c, "check", rowRect.right - 30 * k - cw / 2, rowRect.centerY(), 26 * k, blend(0xFFFFFFFF, INK, f));
                }
            }
            float hy = (LIST_TOP + 20 + 2 * (CHOICE_H + ROW_GAP) + 40) * k;
            if (!HomeMode.AMAZON) {
                Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
                c.drawText(Ui.tr("Switching takes a few seconds; the screen blinks while it measures."), LIST_X * k + 30 * k, hy, hint);
            } else if (freeActive() && !fireService) {
                // Fire TV: Free My TV mode is only complete with the accessibility service, turned on by hand where the
                // switch has no ADB. Said here, where the choice is made, not only in the notice after the switch.
                String text = Ui.tr("Free My TV is on. Turn on Free My TV in Settings > Accessibility, so the Home button brings it back.");
                int width = Math.round((LIST_R - LIST_X - 60) * k);
                if (fireLayout == null || !text.equals(fireShown) || fireLayout.getWidth() != width) {
                    fireShown = text;
                    fireLayout = StaticLayout.Builder.obtain(text, 0, text.length(), new TextPaint(warn), width).build();
                }
                c.save();
                c.translate(LIST_X * k + 30 * k, hy - fireLayout.getLineBaseline(0));
                fireLayout.draw(c);
                c.restore();
            }
        }

        private static int blend(int a, int b, float f) {
            int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
            int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
            return (Math.round(aa + (ba - aa) * f) << 24) | (Math.round(ar + (br - ar) * f) << 16)
                    | (Math.round(ag + (bg - ag) * f) << 8) | Math.round(ab + (bb - ab) * f);
        }

        private static String metric(JSONObject m, String key, boolean soon) {
            if (m == null || !m.has(key)) return soon ? "…" : "—";
            long v = m.optLong(key);
            if (key.equals("homeMs")) return Ui.trf("{n} ms", "n", v);
            if (key.equals("memAvailableMB") && v >= 1024) return Ui.trf("{n} GB", "n", String.format(Ui.locale(), "%.2f", v / 1024.0));
            return Ui.trf("{n} MB", "n", v);
        }

        private static String ago(long at) {
            long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60_000);
            if (minutes < 1) return Ui.tr("now");
            if (minutes < 60) return Ui.trf("{n} min ago", "n", minutes);
            if (minutes < 48 * 60) return Ui.trf("{n} h ago", "n", minutes / 60);
            return Ui.plural("plural|one:{n} day ago|other:{n} days ago", minutes / 1440);
        }

        private static String versionName(Context c) {
            try {
                return "Free My TV " + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                return "Free My TV";
            }
        }

        /** A mouse (or a touch screen) clicks a row; the wheel and hover work too. */
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touchX = e.getX();
                    touchY = e.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (Math.hypot(e.getX() - touchX, e.getY() - touchY) < 24 * k) {
                        int row = rowAt(e.getX(), e.getY());
                        if (row >= 0) {
                            leaveTopRow(row);
                            focus = row - pickScroll;
                            activate();
                            whyRows = null;   // as after OK
                            invalidate();
                            spoken.focusMoved();
                        }
                    }
                    return true;
                default:
                    return true;
            }
        }

        /** The row the pointer was last over (screen * 1000 + row, -1: none): only a new one moves the focus. */
        private int hoveredRow = -1;

        /** As on the home screen: the focus moves when the pointer comes onto another row, not at every nudge. */
        @Override public boolean onHoverEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE) {
                int row = rowAt(e.getX(), e.getY()), at = row - pickScroll, code = row < 0 ? -1 : screen * 1000 + row;
                boolean entered = code != hoveredRow;
                hoveredRow = code;
                if (entered && row >= 0 && at != focus) {
                    leaveTopRow(row);
                    focus = at;
                    invalidate();
                    spoken.focusMoved();
                }
            }
            return true;
        }

        @Override public boolean onGenericMotionEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (v != 0) {
                    wheel(v < 0 ? 1 : -1);
                    return true;
                }
            }
            return super.onGenericMotionEvent(e);
        }

        /** The row under the pointer, counted from the list's first row (pickScroll's offset included). */
        private int rowAt(float x, float y) {
            x -= burnX;   // the rows are drawn that far from their resting places (BurnIn)
            y -= burnY;
            if (x < LIST_X * k || x > LIST_R * k) return -1;
            for (int i = 0; i < rowCount(); i++) {
                RectF r = rowBox(i);
                if (!r.isEmpty() && r.contains(x, y)) return pickScroll + i;
            }
            return -1;
        }

        /** As the arrows and TalkBack do: leaving "Top of the screen" on Continue Watching asks for its permission. */
        private void leaveTopRow(int row) {
            if (screen == HOME_SETTINGS && full(pickScroll + focus) == TOP_ROW && row != shownRow(TOP_ROW)) commitWatch();
        }

        private void wheel(int dir) {
            if (screen == NOTES) {
                scrollNotes(dir);
                return;
            }
            int before = pickScroll + focus;
            if (scrolling()) {
                if (dir > 0 && pickScroll + rowCount() < listSize()) pickScroll++;
                else if (dir < 0 && pickScroll > 0) pickScroll--;
            } else if (dir > 0 && focus < rowCount() - 1) {
                focus++;
            } else if (dir < 0 && focus > 0) {
                focus--;
            }
            if (screen == HOME_SETTINGS && before == shownRow(TOP_ROW) && pickScroll + focus != shownRow(TOP_ROW)) commitWatch();
            invalidate();
            spoken.focusMoved();
        }

        boolean onKey(KeyEvent e) {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            if (screen == NOTES && (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP || e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (down) scrollNotes(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                return true;
            }
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down && screen == HOME_SETTINGS && full(pickScroll + focus) == TOP_ROW) commitWatch();
                    if (down && focus > 0) focus--;
                    else if (down && scrolling() && pickScroll > 0) pickScroll--;
                    invalidate();
                    spoken.focusMoved();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down && screen == HOME_SETTINGS && full(pickScroll + focus) == TOP_ROW) commitWatch();
                    if (down && focus < rowCount() - 1) focus++;
                    else if (down && scrolling() && pickScroll + rowCount() < listSize()) pickScroll++;
                    invalidate();
                    spoken.focusMoved();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (down && screen == SHELF_EDIT) {
                        moveShelfApp(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                        spoken.focusMoved();   // TalkBack reads the new value or place
                    } else if (down && (screen == HOME_SETTINGS || screen == REMOTE_KEYS || screen == POWER || screen == PICKS || screen == QUOTES
                            || screen == PICK_FROM || screen == UPDATES)) {
                        adjust(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                    }
                    whyRows = null;   // a value or the rows' order changed: what each row needs may have too
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (down) {
                        if (e.getRepeatCount() == 0) okDown = true;
                    } else {
                        if (okDown && !e.isCanceled() && spoken.keyClick()) {
                            activate();
                            whyRows = null;   // the same after OK
                        }
                        okDown = false;
                    }
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    if (screen == MAIN) return false;   // leaves the settings
                    if (down) {
                        if (e.getRepeatCount() == 0) backDown = true;
                    } else {
                        if (backDown && !e.isCanceled()) {
                            if (screen == HOME_SETTINGS) commitWatch();
                            if (screen == PICKER && pickFor == PICK_UPDATES) {
                                focus = U_MODE;
                                pickScroll = 0;
                                screen = UPDATES;
                            } else if (screen == UPDATES) {
                                focus = MAIN_UPDATES;
                                pickScroll = 0;
                                screen = MAIN;
                            } else if (screen == PICKER && pickFor == PICK_ALBUM) {
                                openPhotoSources();
                            } else if (screen == PICKER && pickFor == PICK_PHOTOS) {
                                showSettingsRow(shownRow(PHOTOS_ROW));
                            } else if (screen == PICKER && pickFor <= PICK_SLEEP) {
                                focus = powerFocus(pickFor == PICK_SLEEP ? P_SLEEP : P_WHERE);
                                pickScroll = 0;   // the picker's scroll isn't this short list's
                                screen = POWER;
                            } else if (screen == PICKER && (pickFor == PICK_CITY || pickFor == PICK_LANGUAGE)) {
                                showSettingsRow(pickFor == PICK_CITY ? shownRow(CITY_ROW) : 0);
                            } else if (screen == PICKER) {
                                focus = pickFor - 1;
                                screen = REMOTE_KEYS;
                            } else if (screen == TMDB_KEY) {
                                closeKeyScreen();
                            } else if (screen == PICKS) {
                                showSettingsRow(shownRow(PICKS_ROW));
                            } else if (screen == QUOTES) {
                                showSettingsRow(shownRow(QUOTES_ROW));
                            } else if (screen == PICK_FROM) {
                                countServicesOff();
                                pickScroll = 0;   // the Picks screen has a few rows
                                focus = 1;
                                screen = PICKS;
                            } else if (screen == WATCH_APPS) {
                                showSettingsRow(shownRow(WATCH_ROW));
                            } else if (screen == NOTES) {
                                showSettingsRow(notesRow());
                            } else {
                                focus = screen == HOME_SETTINGS ? 2 : screen == SHELF_EDIT
                                        ? (editingTop ? 4 : editingInputs ? 5 : 3)
                                        : screen == REMOTE_KEYS ? 6 : screen == POWER ? 7 : 0;
                                screen = MAIN;
                            }
                        }
                        backDown = false;
                    }
                    invalidate();
                    spoken.focusMoved();
                    return true;
                default:
                    return false;
            }
        }

        // MARK: - Home Settings and Remote Buttons

        private static final String[] UNITS = {"auto", "C", "F"}, THEMES = {"auto", "light", "dark", "schedule"},
                CLOCKS = {"auto", "24", "12"};
        /** Home Settings: language, temperature, theme, its two times (only with the Schedule theme), background blur,
         *  clock, my photos, sounds, top of the screen, picks, Continue Watching's apps, watch from the screensaver,
         *  Android apps, folders in All Apps, app options, status icons, Bluetooth audio, Recent Apps, at power-on, Live TV button,
         *  burn-in protection, thick focus frame, weather, city, forecast, now playing, Home Assistant (only on builds with its address),
         *  quotes (its coins are on a screen of their own, QUOTES), then the small clock, export and import settings, the
         *  TMDB and Watchmode keys and, once a check has brought a release's notes, What's new (the last row).
         *  These are the full list's numbers: `full` and `shownRow` convert from and to the rows on screen (the rows
         *  after the quotes are counted from the end of the list on screen: smallClockRow, exportRow, keyRow...). */
        private static final int DARK_FROM_ROW = 3, DARK_UNTIL_ROW = 4, BLUR_ROW = 5, CLOCK_ROW = 6, PHOTOS_ROW = 7,
                SOUNDS_ROW = 8, TOP_ROW = 9, PICKS_ROW = 10, WATCH_ROW = 11, SAVER_ROW = 12, ANDROID_APPS_ROW = 13,
                FOLDERS_ROW = 14, APP_OPTIONS_ROW = 15, STATUS_ICONS_ROW = 16, BLUETOOTH_ROW = 17, RECENTS_ROW = 18,
                POWER_ON_ROW = 19, LIVE_BUTTON_ROW = 20, BURN_IN_ROW = 21, FOCUS_ROW = 22, WEATHER_ROW = 23, CITY_ROW = 24,
                FORECAST_ROW = 25, PLAYING_ROW = 26, HOME_ROW = Config.HOME_ASSISTANT ? 27 : -1,
                QUOTES_ROW = Config.HOME_ASSISTANT ? 28 : 27;
        /** No "home" on Xiaomi TVs: their remote sends one Home press as a burst of presses (HomeView.BURST_MS). */
        private static final String[] RECENTS = RemoteKeys.XIAOMI ? new String[] {"off", "drawer"}
                : new String[] {"off", "drawer", "home"};
        /** Home Settings rows on screen at once (what fits above the hints at 1080p); a longer list scrolls. */
        private static final int SETTINGS_VISIBLE = 10;

        /** The Dollar row is there when the Dollar card can show; HomeData reads that from its cache when it's built. */
        private boolean dollar() {
            HomeData.get(getContext());
            return HomeData.dollarRow();
        }

        /** A list got shorter under the focus (the Dollar row went): the scroll and the focus stay inside the list. */
        private void clampHomeScroll() {
            if (screen == QUOTES && focus >= quotesLabels().length) focus = quotesLabels().length - 1;
            if (screen != HOME_SETTINGS) return;
            int rows = settingLabels().length;
            int maxScroll = Math.max(0, rows - SETTINGS_VISIBLE);
            if (pickScroll > maxScroll) pickScroll = maxScroll;
            int visible = Math.min(SETTINGS_VISIBLE, rows);
            if (focus >= visible) focus = Math.max(0, visible - 1);
        }

        private static boolean schedule() {
            return Prefs.theme().equals("schedule");
        }

        /** Dark from and Dark until are on the list only with the Schedule theme: the number of a shown row, in the full list. */
        private static int full(int shown) {
            return schedule() || shown < DARK_FROM_ROW ? shown : shown + 2;
        }

        private static int shownRow(int full) {
            return schedule() || full < DARK_FROM_ROW ? full : full - 2;
        }

        /** The values, filled by the full list's numbers, as the rows on screen. */
        private static String[] shown(String[] all) {
            if (schedule()) return all;
            List<String> l = new ArrayList<>(java.util.Arrays.asList(all));
            l.subList(DARK_FROM_ROW, DARK_UNTIL_ROW + 1).clear();
            return l.toArray(new String[0]);
        }

        /** "7:00 PM" or "19:00", as the Clock row says. One fixed instant per time: Ui.time keeps a text for each. */
        private static String minutes(int m) {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.clear();
            c.set(2000, 0, 1, m / 60, m % 60);
            return Ui.time(c.getTimeInMillis());
        }

        private String[] settingLabels() {
            List<String> l = new ArrayList<>();
            l.add(Ui.tr("Language"));
            l.add(Ui.tr("Temperature"));
            l.add(Ui.tr("Theme"));
            if (schedule()) {
                l.add(Ui.tr("Dark from"));
                l.add(Ui.tr("Dark until"));
            }
            l.add(Ui.tr("Background blur"));
            l.add(Ui.tr("Clock"));
            l.add(Ui.tr("My Photos"));
            l.add(Ui.tr("Navigation sounds"));
            l.add(Ui.tr("Top of the screen"));
            l.add(Ui.tr("Picks"));
            l.add(Ui.tr("Continue Watching apps"));
            l.add(Ui.tr("Watch from the screensaver"));
            l.add(Ui.tr("Android apps"));
            l.add(Ui.tr("Folders in All Apps"));
            l.add(Ui.tr("App options"));
            l.add(Ui.tr("Status icons"));   // before the weather widget: City and Forecast are the widget's
            l.add(Ui.tr("Bluetooth audio"));
            l.add(Ui.tr("Recent Apps"));
            l.add(Ui.tr("At power-on"));
            l.add(Ui.tr("Live TV button"));
            l.add(Ui.tr("Burn-in protection"));
            l.add(Ui.tr("Thick focus frame"));
            l.add(Ui.tr("Weather widget"));
            l.add(Ui.tr("City"));
            l.add(Ui.tr("Forecast"));
            l.add(Ui.tr("Now Playing widget"));
            if (HOME_ROW >= 0) l.add("Home Assistant");
            l.add(Ui.tr("Quotes widget"));   // OK opens its screen: on or off, and its coins
            l.add(Ui.tr("Small clock"));
            l.add(Ui.tr("Export settings"));
            l.add(Ui.tr("Import settings"));
            l.add(Ui.tr("TMDB key"));
            l.add(Ui.tr("Watchmode key"));
            if (!notes.isEmpty()) l.add(Ui.tr("What's new"));
            return l.toArray(new String[0]);
        }

        /** What's new, the last row; -1 while no check has brought a release's notes. */
        private int notesRow() {
            return notes.isEmpty() ? -1 : settingLabels().length - 1;
        }

        /** The TMDB key's row: before the Watchmode key's, which is the last one until there are notes to read. */
        private int keyRow() {
            return watchmodeRow() - 1;
        }

        /** The two Backup rows, just before the keys: OK writes or reads freemytv-settings.json. */
        private int exportRow() {
            return keyRow() - 2;
        }

        private int importRow() {
            return keyRow() - 1;
        }

        private int watchmodeRow() {
            return settingLabels().length - (notes.isEmpty() ? 1 : 2);
        }

        /** The small clock's row: after the Quotes widget, before the Backup rows. */
        private int smallClockRow() {
            return exportRow() - 1;
        }

        /** A key's row: "Not set", or the key's last 4 characters (all that's ever shown of it). */
        private static String keyValue(String key) {
            return key.length() < 4 ? Ui.tr("Not set") : "•••• " + key.substring(key.length() - 4);
        }

        private String[] picksLabels() {
            return Trakt.available() ? new String[] {Ui.tr("Picks per tab"), Ui.tr("Picks from"), Ui.tr("Cartoons and anime"), "Trakt"}
                    : new String[] {Ui.tr("Picks per tab"), Ui.tr("Picks from"), Ui.tr("Cartoons and anime")};
        }

        private String[] picksValues() {
            String from = someServicesOff ? Ui.tr("services|Some") : Ui.tr("services|All");
            String animation = onOff(!Prefs.hideAnimation());
            return Trakt.available() ? new String[] {String.valueOf(Prefs.cards()), from, animation, traktValue()}
                    : new String[] {String.valueOf(Prefs.cards()), from, animation};
        }

        /** The Quotes widget's screen: the widget on or off, then one row per coin (the Dollar only where it can show). */
        private String[] quotesLabels() {
            return dollar() ? new String[] {Ui.tr("Quotes widget"), "Bitcoin", "Ethereum", "Solana", Ui.tr("Dollar")}
                    : new String[] {Ui.tr("Quotes widget"), "Bitcoin", "Ethereum", "Solana"};
        }

        /** No quotes widget, nowhere to show prices: the coins read as off (and stay locked) until it is back on. */
        private String[] quotesValues() {
            String[] v = new String[quotesLabels().length];
            v[0] = onOff(Prefs.quotes());
            for (int k = 0; k < v.length - 1; k++) {
                v[k + 1] = !Prefs.quotes() || !Prefs.coin(k) ? Ui.tr("Off")
                        : HomeData.unitUsd(k) ? Ui.tr("On, in dollars") : Ui.tr("On");
            }
            return v;
        }

        /** The Quotes widget's row in Home Settings: Off, or the coins it shows (BTC · ETH…, "$" for one in dollars). */
        private String quotesValue() {
            if (!Prefs.quotes()) return Ui.tr("Off");
            StringBuilder b = new StringBuilder();
            for (int k = 0; k < quotesLabels().length - 1; k++) {
                if (!Prefs.coin(k)) continue;
                if (b.length() > 0) b.append(" · ");
                b.append(k < 3 ? HomeData.COINS[k] : Ui.tr("Dollar"));
                if (HomeData.unitUsd(k)) b.append(" $");
            }
            return b.length() == 0 ? Ui.tr("On") : b.toString();
        }

        /** The Trakt row on the Picks screen (the last one), only with a Trakt API app in config.properties; else -1. */
        private static int traktRow() {
            return Trakt.available() ? 3 : -1;
        }

        private String traktValue() {
            Context c = getContext();
            String code = Trakt.code();
            if (code != null) return Ui.trf("{url}, code {code}", "url", Trakt.url(), "code", code);
            if (Trakt.busy()) return Ui.tr("Connecting…");
            if (Trakt.signedIn(c)) return Trakt.user(c).isEmpty() ? Ui.tr("Signed in") : Trakt.user(c);
            return Trakt.message().isEmpty() ? Ui.tr("Sign in") : Trakt.message();
        }

        /** OK on the Trakt row: shows a code to sign in with, or asks before signing out. */
        private void traktOk() {
            Context c = getContext();
            if (!Trakt.signedIn(c)) {
                // TalkBack reads the row again at each step: the code as it appears, then signed in (or why not).
                Trakt.signIn(c, () -> handler.post(() -> {
                    invalidate();
                    spoken.focusMoved();
                }));
                return;
            }
            String user = Trakt.user(c).isEmpty() ? "Trakt" : Trakt.user(c);
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Trakt")
                    .setMessage(Ui.trf("Sign out of {name}? The picks go back to TMDB's alone.", "name", user))
                    .setPositiveButton(Ui.tr("Sign out"), (d, which) -> { Trakt.signOut(c); invalidate(); })
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
        }

        private String[] settingValues() {
            String[] v = new String[settingLabels().length + (schedule() ? 0 : 2)];
            String lang = Prefs.language();
            v[0] = lang.equals("auto") ? Ui.tr("Automatic") : Ui.languageName(lang);
            String unit = Prefs.temperature();
            v[1] = unit.equals("C") ? "°C" : unit.equals("F") ? "°F" : Ui.tr("unit|Automatic");
            String theme = Prefs.theme();
            v[2] = theme.equals("light") ? Ui.tr("Light") : theme.equals("dark") ? Ui.tr("Dark")
                    : theme.equals("schedule") ? Ui.tr("Schedule") : Ui.tr("Automatic");
            if (schedule()) {
                v[DARK_FROM_ROW] = minutes(Prefs.darkFrom());
                v[DARK_UNTIL_ROW] = minutes(Prefs.darkUntil());
            }
            int blur = Prefs.blur();
            v[BLUR_ROW] = blur == 0 ? Ui.tr("blur|Low") : blur == 2 ? Ui.tr("blur|High") : blur == Backdrop.SHARP ? Ui.tr("Off") : Ui.tr("blur|Medium");
            int photos = Photos.files(getContext()).size();
            v[PHOTOS_ROW] = photos == 0 ? Ui.tr("photos|None")
                    : Prefs.photos() ? Ui.plural("plural|one:{n} photo|other:{n} photos", photos) : Ui.tr("Off");
            if (ImmichPhotos.configured(getContext())) v[PHOTOS_ROW] = immichPhotosValue(photos);
            String clock = Prefs.clockFormat();
            v[CLOCK_ROW] = clock.equals("24") ? Ui.tr("24 hours") : clock.equals("12") ? Ui.tr("12 hours") : Ui.tr("Automatic");
            v[SOUNDS_ROW] = onOff(Prefs.sounds());
            v[PICKS_ROW] = "›";   // opens its own screen: Picks per tab and Picks from
            v[SAVER_ROW] = onOff(Prefs.saverWatch());
            String top = Prefs.topContent();
            v[TOP_ROW] = top.equals(Prefs.TOP_CONTINUE) ? Ui.tr("Continue Watching")
                    : top.equals(Prefs.TOP_NONE) ? Ui.tr("Clock")
                    : Ui.tr("Picks");
            v[WATCH_ROW] = watchCount();
            String rec = Prefs.recents();
            v[RECENTS_ROW] = rec.equals("home") ? Ui.tr("recents|Drawer and Home twice") : rec.equals("drawer") ? Ui.tr("recents|In the drawer") : Ui.tr("Off");
            String power = Prefs.powerOn();
            v[POWER_ON_ROW] = power.equals("home") ? Ui.tr("power|Home screen") : power.equals("live") ? liveButtonValue()
                    : power.equals("input") ? powerOnValue() : Ui.tr("TV's choice");
            v[LIVE_BUTTON_ROW] = liveButtonValue();
            v[ANDROID_APPS_ROW] = onOff(Prefs.androidApps());
            v[FOLDERS_ROW] = onOff(Prefs.appFolders());
            String options = Prefs.appOptions();
            v[APP_OPTIONS_ROW] = options.equals("all") ? Ui.tr("options|In All Apps and on the shelf")
                    : options.equals("apps") ? Ui.tr("options|In All Apps") : Ui.tr("Off");
            v[STATUS_ICONS_ROW] = onOff(Prefs.statusIcons());
            v[BURN_IN_ROW] = onOff(Prefs.burnIn());
            v[FOCUS_ROW] = onOff(Prefs.thickFocus());
            v[BLUETOOTH_ROW] = onOff(Prefs.bluetoothAudio());
            v[WEATHER_ROW] = onOff(Prefs.weather());
            v[CITY_ROW] = !cityStatus.isEmpty() ? cityStatus : Prefs.city().isEmpty() ? "—" : Prefs.city();
            v[FORECAST_ROW] = Prefs.forecast().equals("days") ? Ui.tr("Next days") : Ui.tr("Next hours");
            v[PLAYING_ROW] = onOff(Prefs.nowPlaying());
            if (HOME_ROW >= 0) v[HOME_ROW] = onOff(HomeAssistant.on(getContext()));
            v[QUOTES_ROW] = quotesValue();   // OK opens its screen
            // v is the full list (shown() takes the two Schedule rows out): the rows counted from the end go through full().
            v[full(smallClockRow())] = !Prefs.cornerClock() ? Ui.tr("Off")
                    : Prefs.cornerWeather() ? Ui.tr("On, with the weather") : Ui.tr("On");
            v[full(exportRow())] = "›";
            v[full(importRow())] = "›";
            v[full(keyRow())] = keyValue(Recs.key());
            v[full(watchmodeRow())] = keyValue(Recs.watchmodeKey());
            if (notesRow() >= 0) v[full(notesRow())] = notesVersion;
            return shown(v);
        }

        /**
         * The Live TV button's row: Live TV, or the input it opens under its name. Naming it asks the TV for its inputs,
         * and the list is drawn at every frame while the focus moves: read again only when a setting changed or the
         * screen came back.
         */
        private String liveButtonValue() {
            if (liveButtonText == null || liveButtonAt != Prefs.version) {
                HomeApps.Item box = HomeApps.liveButtonInput(getContext());
                liveButtonText = box != null ? box.label : Ui.tr("Live TV");
                liveButtonAt = Prefs.version;
            }
            return liveButtonText;
        }

        /** At power-on's own HDMI input, by its name, read as liveButtonValue is. Not listed now: nothing would open. */
        private String powerOnValue() {
            if (powerOnText == null || powerOnAt != Prefs.version) {
                HomeApps.Item box = HomeApps.powerOnItem(getContext());
                powerOnText = box != null ? box.label : Ui.tr("TV's choice");
                powerOnAt = Prefs.version;
            }
            return powerOnText;
        }

        /**
         * At power-on's next choice: the TV's, our home screen, what the Live TV button opens, then each HDMI input the TV
         * lists (#598), without the one the Live TV button already names there.
         */
        private void stepPowerOn(int dir) {
            Context c = getContext();
            List<String[]> choices = new ArrayList<>();
            choices.add(new String[] {"tv", ""});
            choices.add(new String[] {"home", ""});
            String power = Prefs.powerOn();
            boolean live = Capabilities.missing(c, Capabilities.NEED_LIVE_BUTTON) == null || power.equals("live");
            if (live) choices.add(new String[] {"live", ""});
            for (HomeApps.Item it : HomeApps.allInputs(c)) {
                if (it.inputId == null || live && it.inputId.equals(Prefs.liveButton()) && !it.inputId.equals(Prefs.powerOnInput())) continue;
                choices.add(new String[] {"input", it.inputId});
            }
            int at = 0;
            for (int i = 0; i < choices.size(); i++) {
                String[] x = choices.get(i);
                if (x[0].equals(power) && (!power.equals("input") || x[1].equals(Prefs.powerOnInput()))) at = i;
            }
            String[] next = choices.get((at + dir + choices.size()) % choices.size());
            Prefs.setPowerOn(next[0], next[1]);
        }

        /** "auto", then English and every language with a catalogue. */
        private static String[] languageChoices() {
            String[] all = Ui.languages();
            String[] v = new String[all.length + 1];
            v[0] = "auto";
            System.arraycopy(all, 0, v, 1, all.length);
            return v;
        }

        /**
         * What the focused screen's row `i` needs from the TV (Capabilities.NEED_…), or null. A new option that needs
         * something adds its line here; drawing, keys and TalkBack then treat it as unavailable where the TV lacks it.
         */
        private String need(int i) {
            switch (screen) {
                case MAIN:
                    return i == 0 ? Capabilities.NEED_SWITCH : i == 1 ? Capabilities.NEED_SCREENSAVER
                            : i == 5 ? Capabilities.NEED_INPUTS
                            : i == 6 ? Capabilities.NEED_REMOTE_BUTTONS
                            : i == 7 ? Capabilities.NEED_ADB : null;
                case HOME_SETTINGS:
                    return full(pickScroll + i) == PLAYING_ROW ? Capabilities.NEED_LISTENER
                            : full(pickScroll + i) == HOME_ROW ? Capabilities.NEED_HOME_ASSISTANT
                            : full(pickScroll + i) == BLUETOOTH_ROW ? Capabilities.NEED_BLUETOOTH
                            : full(pickScroll + i) == POWER_ON_ROW ? Capabilities.NEED_POWER_ON
                            : full(pickScroll + i) == LIVE_BUTTON_ROW ? Capabilities.NEED_HDMI
                            : full(pickScroll + i) == SAVER_ROW ? Capabilities.NEED_SCREENSAVER : null;
                case POWER: {
                    int id = powerRows()[i];
                    return id == P_WHERE ? Capabilities.NEED_OVERLAY : null;
                }
                case UPDATES:   // the other apps install through ADB; Free My TV, in Original, through Android's installer
                    return i >= U_APPS && updatePkg(i) != null ? Capabilities.NEED_ADB : null;
                case SHELF_EDIT: {   // only to add it: one already among the buttons can still move or go
                    String key = shelfRows.get(pickScroll + i)[0];
                    if (editingInputs || !editingTop || shelfOrder.contains(key)) return null;
                    return HomeApps.TOP_LIVE.equals(key) ? Capabilities.NEED_LIVE_BUTTON
                            : HomeApps.TOP_STORE.equals(key) ? Capabilities.NEED_APP_STORE
                            : HomeApps.TOP_BLUETOOTH.equals(key) ? Capabilities.NEED_BLUETOOTH_SCREEN : null;
                }
                default:
                    return null;
            }
        }

        /** The CVTE sources arrived (#577): forget what the rows were judged by, so this frame sees them. */
        void sourcesArrived() {
            whyRows = null;
            liveButtonText = powerOnText = null;
            postInvalidate();
        }

        /** Why row `i` can't be used here, for the person to read; null where it works. */
        private String unavailable(int i) {
            int n = rowCount();
            if (i < 0 || i >= n) return null;
            boolean d = (screen == HOME_SETTINGS || screen == QUOTES) && dollar();
            if (whyRows == null || whyRows.length != n || whyScreen != screen || whyScroll != pickScroll || whyDollar != d) {
                whyRows = new String[n];
                whyScreen = screen;
                whyScroll = pickScroll;
                whyDollar = d;
                for (int r = 0; r < n; r++) {
                    String need = need(r);
                    whyRows[r] = screen == QUOTES && r > 0 && !Prefs.quotes()
                            ? Ui.tr("Turn on the Quotes widget to pick its coins.")
                            : need == null ? null : Capabilities.missing(getContext(), need);
                }
            }
            return whyRows[i];
        }

        /** OK on Export settings: writes the file and says where it is. */
        private void exportSettings() {
            Context c = getContext().getApplicationContext();
            new Thread(() -> {   // the file is synced to the flash, which can take a moment on a slow TV
                int n = Backup.export(c);
                handler.post(() -> say(n < 0 ? Ui.tr("Couldn't save the settings.")
                        : Ui.trf("Saved {n} settings. Take the file with tools/settings.py.", "n", n)));
            }, "export-settings").start();
        }

        /** OK on Import settings: asks first, since it changes what the screens show right now. */
        private void askImport() {
            File f = Backup.file(getContext());
            if (!f.isFile()) {
                say(Ui.tr("There is no settings file. Export first, or send one with tools/settings.py."));
                return;
            }
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Ui.tr("Import settings"))
                    .setMessage(Ui.tr("Replace your choices with the ones in the settings file? Keys and photos stay as they are."))
                    .setPositiveButton(Ui.tr("Import"), (d, which) -> importSettings())
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // one stray OK keeps what is there
        }

        /** The file is read on a worker thread; its choices are applied here, followed by what each row does after a change. */
        private void importSettings() {
            Context c = getContext().getApplicationContext();
            new Thread(() -> {
                JSONObject file = Backup.read(Backup.file(c));
                handler.post(() -> {
                    boolean icons = Prefs.statusIcons(), recent = Prefs.shelfRecent();
                    int n = Backup.apply(c, file);
                    if (n >= 0) {
                        HomeData.get(c).settingsChanged();
                        SleepOverlay.update(c);   // the pill's place, glass and language
                        if (Prefs.statusIcons() && !icons) requestBluetooth();
                        if (recent && !Prefs.shelfRecent()) Recent.clear(c);   // back to "My order": the list goes, as from its row
                        watchPickPending = true;   // Continue Watching may have come on: its permission, as from its row
                        commitWatch();
                        whyRows = null;   // the Quotes widget may have changed, and the language
                    }
                    say(n < 0 ? Ui.tr("That isn't a Free My TV settings file.") : Ui.trf("Restored {n} settings.", "n", n));
                    invalidate();
                    spoken.focusMoved();
                });
            }, "import-settings").start();
        }

        private void say(String text) {
            if (whyToast != null) whyToast.cancel();
            whyToast = Toast.makeText(getContext(), text, Toast.LENGTH_LONG);
            whyToast.show();
        }

        /** OK on an unavailable row: a toast says why; false if it isn't unavailable. */
        private boolean tellWhy() {
            String why = unavailable(focus);
            if (whyToast != null) whyToast.cancel();
            whyToast = why == null ? null : Toast.makeText(getContext(), why, Toast.LENGTH_LONG);
            if (whyToast != null) whyToast.show();
            return why != null;
        }

        /**
         * Sleep Timer's rows, by what they set: the timer, whether it shows on screen and (where it shows over other
         * apps) where. Values are picked from lists (OK), as on the TV's own settings; ← → step them.
         */
        private static final int P_SLEEP = 0, P_SHOW = 1, P_WHERE = 2;

        private int[] powerRows() {
            return Prefs.sleepShown() ? new int[] {P_SLEEP, P_SHOW, P_WHERE} : new int[] {P_SLEEP, P_SHOW};
        }

        private int powerRow() {
            int[] rows = powerRows();
            return rows[Math.min(focus, rows.length - 1)];
        }

        private int powerFocus(int id) {
            int[] rows = powerRows();
            for (int i = 0; i < rows.length; i++) if (rows[i] == id) return i;
            return 0;
        }

        private String[] powerLabels() {
            int[] rows = powerRows();
            String[] out = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                switch (rows[i]) {
                    case P_SLEEP: out[i] = Ui.tr("Sleep Timer"); break;
                    case P_SHOW: out[i] = Ui.tr("Show Time Left"); break;
                    default: out[i] = Ui.tr("Position");
                }
            }
            return out;
        }

        private String[] powerValues() {
            int[] rows = powerRows();
            String[] out = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                switch (rows[i]) {
                    case P_SLEEP: out[i] = sleepLeft == 0 ? Ui.tr("Off") : Ui.trf("{time} left", "time", SleepTimer.duration(sleepLeft)); break;
                    case P_SHOW: out[i] = onOff(Prefs.sleepShown()); break;
                    default: out[i] = SleepOverlay.placeName(Prefs.sleepPlace());
                }
            }
            return out;
        }

        /** OK on a Sleep Timer row: its list of choices, or (on a switch) the other value. */
        private void activatePower() {
            Context c = getContext();
            List<String[]> list = new ArrayList<>();
            switch (powerRow()) {
                case P_SLEEP:
                    list.add(new String[] {"0", Ui.tr("Off")});
                    for (int m : new int[] {5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240}) {
                        list.add(new String[] {String.valueOf(m), SleepTimer.duration(m)});
                    }
                    int left = SleepTimer.minutesLeft(c);
                    openChoices(PICK_SLEEP, list, String.valueOf(left));
                    return;
                case P_WHERE:
                    for (int i = 0; i < SleepOverlay.PLACES; i++) list.add(new String[] {String.valueOf(i), SleepOverlay.placeName(i)});
                    openChoices(PICK_PLACE, list, String.valueOf(Prefs.sleepPlace()));
                    return;
                default:
                    adjust(1);
            }
        }

        private void openChoices(int which, List<String[]> list, String now) {
            choices.clear();
            choices.addAll(list);
            choiceNow = now;
            openPicker(which);
        }

        /** OK in a Sleep Timer picker: applied, and back to its row. */
        private void pickPower() {
            Context c = getContext();
            String[] choice = choices.get(pickScroll + focus);
            int row = pickFor == PICK_SLEEP ? P_SLEEP : P_WHERE;
            if (pickFor == PICK_SLEEP) {
                SleepTimer.set(c, Integer.parseInt(choice[0]));
                sleepLeft = SleepTimer.minutesLeft(c);
            } else {
                Prefs.setSleepPlace(Integer.parseInt(choice[0]));
                SleepOverlay.update(c);
            }
            pickScroll = 0;
            screen = POWER;
            focus = powerFocus(row);
        }

        private String[] listLabels() {
            return screen == REMOTE_KEYS ? keyLabels() : screen == POWER ? powerLabels() : screen == PICKS ? picksLabels()
                    : screen == QUOTES ? quotesLabels() : screen == UPDATES ? updateLabels() : settingLabels();
        }

        private String[] listValues() {
            return screen == REMOTE_KEYS ? keyValues() : screen == POWER ? powerValues() : screen == PICKS ? picksValues()
                    : screen == QUOTES ? quotesValues() : screen == UPDATES ? updateValues() : settingValues();
        }

        // MARK: - The Updates screen: one setting for Free My TV and the apps from GitHub (AppUpdates, Updates)

        /**
         * Its rows: the setting first, then Free My TV, the known apps on this TV (not those a store installed) and Check
         * Now. With the setting off they stay, dimmed, as the coins do without the quotes widget.
         */
        private static final int U_MODE = 0, U_FMT = 1, U_APPS = 2;

        private void readUpdates() {
            Context c = getContext();
            updMode = AppUpdates.mode(c);
            updPicked = AppUpdates.picked(c);
            updStatus = AppUpdates.status(c);
        }

        private boolean updatesOn() {
            return !AppUpdates.OFF.equals(updMode);
        }

        /** The package a row updates (Free My TV's or an app's), else null. */
        private String updatePkg(int row) {
            if (row == U_FMT) return HomeMode.PKG;
            int app = row - U_APPS;
            return app >= 0 && app < updApps.size() ? updApps.get(app).pkg : null;
        }

        /** Dimmed: every row under the setting while it's off. */
        private boolean updateDimmed(int row) {
            return screen == UPDATES && row != U_MODE && !updatesOn();
        }

        private String[] updateLabels() {
            List<String> l = new ArrayList<>();
            l.add(Ui.tr("Automatic Updates"));
            l.add("Free My TV");
            for (AppUpdates.Source app : updApps) l.add(app.name);
            l.add(Ui.tr("Check Now"));
            return l.toArray(new String[0]);
        }

        private String[] updateValues() {
            String[] v = new String[updateLabels().length];
            v[U_MODE] = updateModeName(updMode);
            for (int row = U_FMT; row < v.length - 1; row++) {
                String pkg = updatePkg(row);
                v[row] = onOff(AppUpdates.ALL.equals(updMode) || (AppUpdates.CUSTOM.equals(updMode) && updPicked.contains(pkg)));
            }
            long at = updStatus.optLong("checkedAt");
            v[v.length - 1] = at == 0 ? "—" : ago(at);
            return v;
        }

        private static String updateModeName(String mode) {
            return AppUpdates.ALL.equals(mode) ? Ui.tr("All Apps") : AppUpdates.CUSTOM.equals(mode) ? Ui.tr("updates|Custom")
                    : Ui.tr("Off");
        }

        /** Free My TV's own update is ready and waits for OK: Original mode, where Android's installer asks. */
        private boolean selfWaitsForOk() {
            return Updates.ready(updates, installed) && !Capabilities.adb(getContext());
        }

        /** The hint under the Updates screen: what the focused row does, or what the last check said about the app. */
        private String updateHint() {
            if (focus == U_MODE) return Ui.tr("Updates apps installed from GitHub, only while the home screen is open.");
            String pkg = updatePkg(focus);
            if (pkg != null) {
                if (!updatesOn()) return Ui.tr("Choose Custom to pick the apps.");
                String result;
                if (focus == U_FMT) {
                    // Updates' own words, but "Check now" is what its row used to offer, not a result.
                    result = selfWaitsForOk() ? Ui.tr("OK installs it; Android asks first.")
                            : Updates.ready(updates, installed) ? Ui.trf("{version} is ready: it installs on the home screen.",
                                    "version", updates.optString("version"))
                            : Updates.summary(updates, installed);
                    if (result.equals(Ui.tr("Check now"))) result = "";
                } else {
                    result = AppUpdates.result(getContext(), pkg);
                }
                if (!result.isEmpty()) return result;
                return AppUpdates.ALL.equals(updMode) ? Ui.tr("Choose Custom to pick the apps.") : Ui.tr("OK or the arrows change the value.");
            }
            String error = updStatus.optString("error");
            return !updatesOn() ? Ui.tr("Choose Custom to pick the apps.")
                    : !error.isEmpty() ? error : Ui.tr("OK checks now. It also checks every 6 hours.");
        }

        /** The apps it knows how to update, by name, once per repository (SmartTube, not also SmartTube Beta). */
        private static String knownNames() {
            List<String> names = new ArrayList<>(), repos = new ArrayList<>();
            names.add("Free My TV");
            for (AppUpdates.Source app : AppUpdates.KNOWN) {
                if (repos.contains(app.repo)) continue;
                repos.add(app.repo);
                names.add(app.name);
            }
            return TextUtils.join(", ", names);
        }

        private void openUpdates() {
            updApps = AppUpdates.installed(getContext());
            readUpdates();
            pickScroll = 0;
            focus = U_MODE;
            screen = UPDATES;
        }

        private void stepUpdateMode(int dir) {
            String[] modes = {AppUpdates.OFF, AppUpdates.ALL, AppUpdates.CUSTOM};
            int at = java.util.Arrays.asList(modes).indexOf(updMode);
            AppUpdates.setMode(getContext(), modes[(at + dir + modes.length) % modes.length]);
            readUpdates();
        }

        /** OK on the Updates screen. */
        private void activateUpdates() {
            Context c = getContext();
            if (focus == U_MODE) {
                List<String[]> list = new ArrayList<>();
                for (String m : new String[] {AppUpdates.OFF, AppUpdates.ALL, AppUpdates.CUSTOM}) list.add(new String[] {m, updateModeName(m)});
                openChoices(PICK_UPDATES, list, updMode);
            } else if (updateDimmed(focus)) {
                return;   // the hint says to choose a setting first
            } else if (focus == U_FMT && selfWaitsForOk()) {
                updateNow();   // Android's installer asks
            } else if (updatePkg(focus) != null) {
                adjust(1);
            } else {
                AppUpdates.checkSoon(c, 0);
                Toast.makeText(c, Ui.tr("Checking for updates…"), Toast.LENGTH_SHORT).show();
            }
        }

        private static String onOff(boolean on) {
            return on ? Ui.tr("On") : Ui.tr("Off");
        }

        /** Android 12 and newer only let an app see Bluetooth connections with this permission. */
        private void requestBluetooth() {
            if (android.os.Build.VERSION.SDK_INT >= 31
                    && activity.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[] {"android.permission.BLUETOOTH_CONNECT"}, 1);
            }
        }

        private String[] keyLabels() {
            if (RemoteKeys.CHROMECAST_SABRINA) return new String[] {Ui.tr("YouTube button")};
            if (RemoteKeys.GOOGLE_STREAMER) return new String[] {Ui.tr("YouTube button"), Ui.tr("Netflix button"),
                    Ui.tr("Custom button") + " \u2605"};
            if (RemoteKeys.ONN) return new String[] {Ui.tr("YouTube button"), Ui.tr("Netflix button"),
                    Ui.tr("Disney+ button"), Ui.tr("Paramount+ button"), Ui.tr("Free TV button")};
            if (RemoteKeys.JVC_SKYWORTH) return new String[] {Ui.tr("Inputs"), Ui.tr("Settings button")};
            if (RemoteKeys.PHILIPS_GTV) return new String[] {Ui.tr("Settings button"), Ui.tr("All Apps button"), Ui.tr("TV Guide button"),
                    Ui.tr("Netflix button"), Ui.tr("YouTube button"), Ui.tr("Prime Video button")};
            if (RemoteKeys.HAIER) return new String[] {Ui.tr("Settings button")};
            if (RemoteKeys.HISENSE) return new String[] {Ui.tr("Prime Video button"), Ui.tr("YouTube button"),
                    Ui.tr("Disney+ button"), Ui.tr("All Apps button"), Ui.tr("Settings button"), Ui.tr("Profile button")};
            if (RemoteKeys.VESTEL) return new String[] {Ui.tr("Netflix button"), Ui.tr("YouTube button"),
                    Ui.tr("Prime Video button"), Ui.tr("Google Play button")};
            if (RemoteKeys.STEM_NETFLIX) return new String[] {Ui.tr("Netflix button")};
            if (RemoteKeys.KTC) return new String[] {Ui.tr("Tabii button")};
            if (RemoteKeys.XIAOMI_PATCHWALL_ONLY) return new String[] {Ui.tr("PatchWall button")};
            if (RemoteKeys.XIAOMI_AFKR0) return new String[] {Ui.tr("PatchWall button"), Ui.tr("Netflix button"),
                    Ui.tr("Prime Video button"), Ui.tr("YouTube button")};
            if (RemoteKeys.XIAOMI) return new String[] {Ui.tr("Mi button"), Ui.tr("YouTube button"), Ui.tr("PatchWall button"),
                    Ui.tr("Okko button"), Ui.tr("VK button"), Ui.tr("Rutube button"), Ui.tr("KION button"),
                    Ui.tr("Wink button"), Ui.tr("IVI button")};
            if (RemoteKeys.SONY) return new String[] {Ui.tr("BRAVIA CORE button"),
                    Ui.tr("Netflix button"), Ui.tr("Disney+ button"),
                    Ui.tr("Prime Video button"), Ui.tr("YouTube button"),
                    Ui.tr("Crunchyroll button"), Ui.tr("Google Play button"), Ui.tr("SonyLIV button"),
                    Ui.tr("Settings button")};
            return new String[] {Ui.tr("Netflix button"), Ui.tr("YouTube button"),
                    Ui.tr("Prime Video button"), Ui.tr("TCL Channel button"), Ui.tr("Settings button")};
        }

        private String[] keyValues() {
            String[] v = new String[Prefs.KEYS.length];
            for (int i = 0; i < v.length; i++) {
                int at = appPkgs.indexOf(Prefs.keyApp(Prefs.KEYS[i]));
                v[i] = at >= 0 ? appLabels.get(at) : Ui.tr("Not installed");
            }
            return v;
        }

        /** Installed TV apps, by name, after "Nothing": what a remote button can open. */
        private void loadApps() {
            List<String[]> found = new ArrayList<>();
            for (String[] app : HomeApps.launchable(getContext())) {
                if (!app[0].equals(getContext().getPackageName())) found.add(app);
            }
            Collections.sort(found, (a, b) -> a[1].toLowerCase(Locale.ROOT).compareTo(b[1].toLowerCase(Locale.ROOT)));
            appPkgs.clear();
            appLabels.clear();
            appPkgs.add("");
            // An empty choice leaves the key to the system's receiver.
            appLabels.add(RemoteKeys.GOOGLE_STREAMER ? Ui.tr("Google default") : RemoteKeys.ONN ? Ui.tr("onn default")
                    : RemoteKeys.SONY ? Ui.tr("Sony default") : RemoteKeys.VESTEL ? Ui.tr("Vestel default") : RemoteKeys.XIAOMI || RemoteKeys.XIAOMI_AFKR0
                    ? Ui.tr("Xiaomi default") : RemoteKeys.PHILIPS_GTV ? Ui.tr("Philips default") : Ui.tr("Nothing"));
            if (RemoteKeys.JVC_SKYWORTH) {
                appPkgs.add(Prefs.TV_SHORTCUTS);
                appLabels.add(Ui.tr("Inputs"));
                appPkgs.add(Prefs.QUICK_SETTINGS);
                appLabels.add(Ui.tr("Quick Settings"));
            }
            if (RemoteKeys.TCL || RemoteKeys.PHILIPS_GTV || RemoteKeys.SONY || RemoteKeys.HAIER) {
                if (!RemoteKeys.SONY) {
                    appPkgs.add(Prefs.QUICK_PANEL);
                    appLabels.add(Ui.tr("Quick Settings"));
                }
                // The Settings button's default, listed even where TV Settings has no launcher entry.
                boolean listed = false;
                for (String[] f : found) listed |= f[0].equals("com.android.tv.settings");
                if (!listed) {
                    appPkgs.add("com.android.tv.settings");
                    appLabels.add(Ui.tr("TV Settings"));
                }
            }
            // On Xiaomi's MiTV-AFKR0 the Mi TV+ button can open this home screen too, like the Mi button elsewhere; so
            // can onn's buttons.
            if (RemoteKeys.XIAOMI || RemoteKeys.XIAOMI_AFKR0 || RemoteKeys.ONN) {
                appPkgs.add(HomeMode.PKG);
                appLabels.add("Free My TV");
            }
            if (RemoteKeys.HISENSE || RemoteKeys.GOOGLE_STREAMER || RemoteKeys.ONN || RemoteKeys.PHILIPS_GTV) {
                appPkgs.add(Prefs.ALL_APPS);
                appLabels.add(Ui.tr("All Apps"));
            }
            // Not a brand's button: any of them can step the sleep timer (SleepSteps: 5 to 90 minutes, then off).
            appPkgs.add(Prefs.SLEEP_TIMER);
            appLabels.add(Ui.tr("Sleep Timer"));
            for (String[] f : found) {
                appPkgs.add(f[0]);
                appLabels.add(f[1]);
            }
        }

        /** Changes the focused row's value one step (OK and → go forward, ← goes back). */
        private void adjust(int dir) {
            if (screen == UPDATES) {
                if (unavailable(focus) != null) return;
                String pkg = updatePkg(focus);
                if (focus == U_MODE) {
                    stepUpdateMode(dir);
                } else if (pkg != null && AppUpdates.CUSTOM.equals(updMode)) {
                    AppUpdates.setPicked(getContext(), pkg, !updPicked.contains(pkg));
                    readUpdates();
                }
                return;
            }
            // Refused or without Free My TV mode, Now Playing can still be turned off (and the refusal is then forgotten).
            boolean turnOff = screen == HOME_SETTINGS && full(pickScroll + focus) == PLAYING_ROW && Prefs.nowPlaying();
            if (unavailable(focus) != null && !turnOff) return;
            if (screen == PICKS) {
                if (focus == 0) {
                    int n = Prefs.cards() - 3, span = Recs.MAX_CARDS - 3 + 1;
                    Prefs.setCards(3 + (n + dir + span) % span);
                } else if (focus == 2) {
                    Prefs.setHideAnimation(!Prefs.hideAnimation());
                }
                return;
            }
            if (screen == QUOTES) {
                if (focus == 0) {
                    Prefs.setQuotes(!Prefs.quotes());
                } else {
                    int coin = focus - 1;
                    // A coin row has three values: Off, on in the TV's currency, on in dollars (#486). Dollars are not
                    // offered where the card is in dollars already, and never on the dollar row.
                    int states = coin < 3 && HomeData.dollarsApart(getContext()) ? 3 : 2;
                    int state = !Prefs.coin(coin) ? 0 : HomeData.unitUsd(coin) ? 2 : 1;
                    int next = (state + dir + states) % states;
                    String unit = next == 2 ? "USD" : "";
                    if (Prefs.coin(coin) != next > 0) Prefs.setCoin(coin, next > 0);
                    if (coin < 3 && !unit.equals(Prefs.coinUnit(coin))) Prefs.setCoinUnit(coin, unit);
                }
                HomeData.get(getContext()).settingsChanged();
                spoken.focusMoved();   // TalkBack reads the row's new value
                return;
            }
            if (screen == POWER) {
                int row = powerRow();
                if (row == P_SLEEP) {
                    SleepTimer.step(getContext(), dir);
                    sleepLeft = SleepTimer.minutesLeft(getContext());
                } else if (row == P_SHOW) {
                    Prefs.setSleepShown(!Prefs.sleepShown());
                    SleepOverlay.update(getContext());
                } else if (row == P_WHERE) {
                    Prefs.setSleepPlace((Prefs.sleepPlace() + dir + SleepOverlay.PLACES) % SleepOverlay.PLACES);
                    SleepOverlay.update(getContext());
                }
                focus = powerFocus(row);   // rows come and go with the switches above them
                return;
            }
            if (screen == PICK_FROM) {
                toggleService();
                return;
            }
            if (screen == REMOTE_KEYS) {
                int n = appPkgs.size();
                int at = appPkgs.indexOf(Prefs.keyApp(Prefs.KEYS[focus]));
                int next = at < 0 ? (dir > 0 ? 0 : n - 1) : (at + dir + n) % n;
                Prefs.setKeyApp(Prefs.KEYS[focus], appPkgs.get(next));
                HomeMode.ensureRemoteService(getContext(), 3_000);   // all on Nothing: the service goes off
                return;
            }
            int row = full(pickScroll + focus);
            if (pickScroll + focus == smallClockRow()) {   // after the Quotes widget, before the Backup rows
                // Off, On, On with the weather (the weather beside the time, while the weather widget is on).
                int at = !Prefs.cornerClock() ? 0 : Prefs.cornerWeather() ? 2 : 1, to = (at + dir + 3) % 3;
                Prefs.setCornerClock(to > 0);
                Prefs.setCornerWeather(to == 2);
                spoken.focusMoved();   // TalkBack reads the row's new value
                return;
            }
            switch (row) {
                case 0: break;   // OK opens the language picker.
                case 1: {
                    int at = java.util.Arrays.asList(UNITS).indexOf(Prefs.temperature());
                    Prefs.setTemperature(UNITS[(at + dir + UNITS.length) % UNITS.length]);
                    break;
                }
                case 2: {
                    int at = java.util.Arrays.asList(THEMES).indexOf(Prefs.theme());
                    Prefs.setTheme(THEMES[(at + dir + THEMES.length) % THEMES.length]);
                    SleepOverlay.update(getContext());   // the pill's glass follows
                    whyRows = null;   // the two time rows come or go, so the rows below change places
                    break;
                }
                case PHOTOS_ROW:
                    if (ImmichPhotos.configured(getContext())) return;   // OK opens the choice of source
                    if (Photos.files(getContext()).isEmpty()) return;
                    Prefs.setPhotos(!Prefs.photos());
                    return;
                case DARK_FROM_ROW:
                    Prefs.setDarkFrom((Prefs.darkFrom() + dir * 30 + 1440) % 1440);
                    SleepOverlay.update(getContext());   // the pill has its own copy of the two times
                    break;
                case DARK_UNTIL_ROW:
                    Prefs.setDarkUntil((Prefs.darkUntil() + dir * 30 + 1440) % 1440);
                    SleepOverlay.update(getContext());
                    break;
                case BLUR_ROW: Prefs.setBlur((Prefs.blur() + dir + 4) % 4); break;
                case CLOCK_ROW: {
                    int at = java.util.Arrays.asList(CLOCKS).indexOf(Prefs.clockFormat());
                    Prefs.setClockFormat(CLOCKS[(at + dir + CLOCKS.length) % CLOCKS.length]);
                    break;
                }
                case SOUNDS_ROW: Prefs.setSounds(!Prefs.sounds()); break;
                case PICKS_ROW: return;
                case SAVER_ROW: Prefs.setSaverWatch(!Prefs.saverWatch()); break;
                case TOP_ROW: {
                    int at = java.util.Arrays.asList(Prefs.TOP_CONTENT).indexOf(Prefs.topContent());
                    String next = Prefs.TOP_CONTENT[(at + dir + Prefs.TOP_CONTENT.length) % Prefs.TOP_CONTENT.length];
                    Prefs.setTopContent(next);
                    handler.removeCallbacks(askWatch);
                    watchGrantPending = false;
                    watchPickPending = true;
                    break;
                }
                case WATCH_ROW: return;   // a list of its own (OK)
                case RECENTS_ROW: {
                    int at = java.util.Arrays.asList(RECENTS).indexOf(Prefs.recents());
                    Prefs.setRecents(RECENTS[(at + dir + RECENTS.length) % RECENTS.length]);
                    break;
                }
                case POWER_ON_ROW:   // read at the next full start (HomeMode.bootCheck, HomeActivity)
                    stepPowerOn(dir);
                    return;
                case LIVE_BUTTON_ROW: {   // Live TV, then every HDMI input the TV lists (the drawer's, dimmed ones too)
                    List<String> ids = new ArrayList<>();
                    ids.add("");
                    for (HomeApps.Item it : HomeApps.allInputs(getContext())) if (it.inputId != null) ids.add(it.inputId);
                    int at = Math.max(0, ids.indexOf(Prefs.liveButton()));
                    Prefs.setLiveButton(ids.get((at + dir + ids.size()) % ids.size()));
                    return;   // nothing the weather or the prices depend on
                }
                case ANDROID_APPS_ROW: Prefs.setAndroidApps(!Prefs.androidApps()); break;
                case FOCUS_ROW:
                    Prefs.setThickFocus(!Prefs.thickFocus());
                    return;   // nothing the weather or the prices depend on
                case BURN_IN_ROW:
                    Prefs.setBurnIn(!Prefs.burnIn());
                    return;   // nothing the weather or the prices depend on
                case FOLDERS_ROW:   // off: the folders made are kept for when it's on again
                    Prefs.setAppFolders(!Prefs.appFolders());
                    return;   // nothing the weather or the prices depend on
                case APP_OPTIONS_ROW: {
                    int at = java.util.Arrays.asList(Prefs.APP_OPTIONS).indexOf(Prefs.appOptions());
                    Prefs.setAppOptions(Prefs.APP_OPTIONS[(at + dir + Prefs.APP_OPTIONS.length) % Prefs.APP_OPTIONS.length]);
                    return;   // nothing the weather or the prices depend on
                }
                case STATUS_ICONS_ROW: {
                    boolean on = !Prefs.statusIcons();
                    Prefs.setStatusIcons(on);
                    if (on) requestBluetooth();
                    break;
                }
                case BLUETOOTH_ROW:   // the drawer reads the paired speakers while it's open
                    Prefs.setBluetoothAudio(!Prefs.bluetoothAudio());
                    return;
                case WEATHER_ROW: Prefs.setWeather(!Prefs.weather()); break;
                case CITY_ROW: return;
                case FORECAST_ROW:   // both are in memory: nothing to fetch
                    Prefs.setForecast(Prefs.forecast().equals("days") ? "hours" : "days");
                    return;
                case PLAYING_ROW:   // the listener follows the widget: allowed while it's on, taken back when it goes off
                    Prefs.setNowPlaying(!Prefs.nowPlaying());
                    HomeMode.nowPlayingAccess(getContext());
                    break;
                case HOME_ROW:   // off: what it read is forgotten, and nothing is asked of the server until it's on again
                    Prefs.setHomeAssistant(!Prefs.homeAssistant());
                    if (!Prefs.homeAssistant()) HomeAssistant.forget(getContext());
                    return;
                case QUOTES_ROW: return;   // a screen of its own (OK)
                default: return;   // Backup, the keys and What's new act on OK only
            }
            HomeData.get(getContext()).settingsChanged();
        }

        private void askCity() {
            if (Ui.tr("Searching…").equals(cityStatus)) return;
            EditText field = new EditText(activity);
            field.setSingleLine(true);
            field.setHint(Ui.tr("Type the city's name"));
            field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Ui.tr("City"))
                    .setView(field)
                    .setPositiveButton(Ui.tr("Search"), (d, which) -> searchCity(field.getText().toString()))
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .create();
            field.setOnEditorActionListener((v, action, event) -> {
                dialog.dismiss();
                searchCity(field.getText().toString());
                return true;
            });
            dialog.show();
        }

        // MARK: - Updates (GitHub's releases)

        /**
         * OK on Updates: installs one that's ready, else checks now. Both run as jobs in the main process, as the week's
         * check does, so one process writes the state; this screen reads it in poll.
         */
        private void updateNow() {
            Context c = getContext();
            updates = Updates.state(c);
            long now = System.currentTimeMillis();
            if (Updates.ready(updates, installed)) {
                if (now - installAskedAt < 5000) return;   // Android's installer is on its way
                installAskedAt = now;
                ModeJob.schedule(c, ModeJob.INSTALL, "", 0);
            } else {
                if (Updates.busy(updates) || checkAsked()) return;
                checkAskedAt = now;
                ModeJob.schedule(c, ModeJob.UPDATE, "", 0);
            }
            handler.removeCallbacks(poll);
            handler.postDelayed(poll, 500);
            invalidate();
            spoken.focusMoved();
        }

        /** OK asked for a check that hasn't started yet (the job writes "checking" as it starts). */
        private boolean checkAsked() {
            long now = System.currentTimeMillis();
            return now - checkAskedAt < 10_000 && updates.optLong("at") < checkAskedAt;
        }

        /** The Updates row: what the last check found, or "Checking…" from OK until the check starts. */
        private String updatesValue() {
            return checkAsked() ? Ui.tr("Checking…") : Updates.summary(updates, installed);
        }

        /** A check or an install on its way or under way: poll reads the file more often. */
        private boolean updating() {
            return Updates.busy(updates) || System.currentTimeMillis() - Math.max(checkAskedAt, installAskedAt) < 10_000;
        }

        // MARK: - What's new (the latest release's notes, #631)

        private static final float NOTES_BOTTOM = 960, NOTES_STEP = 220;
        private List<String> notes = new ArrayList<>();   // ReleaseNotes.lines: empty until a check brought them
        private String notesVersion = "";
        private boolean notesUnread;    // a newer version's, not opened yet: a small dot, nothing that moves
        private long notesAt = -1;      // the file's time when it was last read
        private StaticLayout notesLayout;
        private final Spring notesScroll = new Spring(0.32f, 1, 0);

        /** Read again only when the file changed (poll runs every 2 s). */
        private void readNotes() {
            Context c = getContext();
            long at = Updates.notesFile(c).lastModified();
            if (at == notesAt) return;
            notesAt = at;
            JSONObject o = Updates.notes(c);
            List<String> lines = ReleaseNotes.lines(o.optString("body"));
            if (lines.isEmpty() && screen == NOTES) return;   // never an empty page under the person's eyes
            notes = lines;
            notesVersion = o.optString("version");
            notesUnread = !notes.isEmpty() && Updates.notesUnread(c, notesVersion, installed);
            notesLayout = null;
            whyRows = null;   // a row more, or less
        }

        private void openNotes() {
            screen = NOTES;
            focus = 0;
            pickScroll = 0;
            notesScroll.snap(0);
            if (notesUnread) Updates.notesRead(getContext(), notesVersion);
            notesUnread = false;
        }

        /** The text, built once per size and version: titles stronger, the list hanging from its dots. */
        private StaticLayout notesLayout() {
            int width = Math.round((LIST_R - LIST_X - 60) * k);
            if (notesLayout != null && notesLayout.getWidth() == width) return notesLayout;
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
            for (String line : notes) {
                char kind = line.charAt(0);
                int from = b.length();
                b.append(kind == '-' ? "•\t" : "").append(line, 1, line.length()).append('\n');
                if (kind == '-') {
                    int hang = Math.round(26 * k);
                    b.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, hang), from, b.length(), 0);
                    b.setSpan(new android.text.style.TabStopSpan.Standard(hang), from, b.length(), 0);
                }
                if (kind == '#') b.setSpan(new android.text.style.ForegroundColorSpan(0xF2FFFFFF), from, b.length(), 0);
                int gap = b.length();   // half a line between paragraphs
                b.append('\n');
                b.setSpan(new android.text.style.RelativeSizeSpan(kind == '#' ? 0.3f : 0.5f), gap, b.length(), 0);
            }
            notesLayout = StaticLayout.Builder.obtain(b, 0, b.length(), notice, width).setLineSpacing(4 * k, 1).build();
            return notesLayout;
        }

        private float notesMax() {
            return Math.max(0, notesLayout().getHeight() - (NOTES_BOTTOM - LIST_TOP - 20) * k);
        }

        private void scrollNotes(int dir) {
            notesScroll.target = Math.max(0, Math.min(notesMax(), notesScroll.target + dir * NOTES_STEP * k));
            invalidate();
        }

        private String notesSpoken() {
            StringBuilder b = new StringBuilder(Ui.tr("What's new")).append(' ').append(notesVersion);
            for (String line : notes) b.append(". ").append(line, 1, line.length());
            return b.toString();
        }

        private void drawNotes(Canvas c) {
            float x = LIST_X * k + 30 * k, top = (LIST_TOP + 20) * k, bottom = NOTES_BOTTOM * k;
            c.drawText(Ui.tr("What's new") + "  " + notesVersion, x, (LIST_TOP - 24) * k, keyHeading);
            StaticLayout text = notesLayout();
            c.save();
            c.clipRect(x, top, LIST_R * k, bottom);
            c.translate(x, top - notesScroll.value);
            text.draw(c);
            c.restore();
            float max = notesMax();
            if (max > 0) {   // where we are in it
                float bar = (LIST_R - 6) * k, tall = bottom - top, thumb = Math.max(60 * k, tall * tall / text.getHeight());
                float at = top + (tall - thumb) * Ui.clamp(notesScroll.value / max);
                white.setAlpha(38);
                c.drawRoundRect(bar, top, bar + 5 * k, bottom, 2.5f * k, 2.5f * k, white);
                white.setAlpha(150);
                c.drawRoundRect(bar, at, bar + 5 * k, at + thumb, 2.5f * k, 2.5f * k, white);
                white.setAlpha(255);
            }
            String hint = (max > 0 ? "▲ ▼  ·  " : "") + (Updates.ready(updates, installed)
                    ? Ui.tr("OK installs it; Android asks first.") + "  ·  " : "") + Ui.tr("Back closes.");
            c.drawText(hint, x, bottom + 48 * k, rowSub);
        }

        private void drawDot(Canvas c, float cx) {
            dot.setColor(0xFF0A84FF);
            c.drawCircle(cx, rowRect.centerY(), 7 * k, dot);
        }

        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

        // MARK: - TMDB key (from a phone through KeyPage's QR code, or typed with the remote)

        private static final int K_NEW = 0, K_TYPE = 1, K_REMOVE = 2;
        private static final float QR_SIDE = 300;

        private static String keyLabel(int id) {
            return id == K_NEW ? Ui.tr("New code") : id == K_TYPE ? Ui.tr("Type it with the remote") : Ui.tr("Remove the key");
        }

        private void openKeyScreen(boolean watchmode) {
            keyWatchmode = watchmode;
            screen = TMDB_KEY;
            pickScroll = 0;
            focus = 0;
            keyStatus = null;
            keyRowIds = new int[0];
            // The steps, in the TV's language, beside the code; the phone's page says the same.
            String steps = Ui.tr("Free, and it takes two minutes:") + (watchmode
                    ? "\n1. " + Ui.tr("Create an account at api.watchmode.com.")
                    + "\n2. " + Ui.tr("Copy the API key it gives you.")
                    + "\n3. " + Ui.tr("Scan this code with your phone and paste the key there.")
                    : "\n1. " + Ui.tr("Create an account at themoviedb.org.")
                    + "\n2. " + Ui.tr("Open Settings → API and request a developer key.")
                    + "\n3. " + Ui.tr("Scan this code with your phone and paste the API Read Access Token (or the API Key) there."));
            int width = Math.round((LIST_R - LIST_X - 60 - QR_SIDE - 40) * k);
            keySteps = StaticLayout.Builder.obtain(steps, 0, steps.length(), notice, width).setLineSpacing(6 * k, 1).build();
            String purpose = watchmode ? Ui.tr("The key makes a pick open the title's page in its app, where the app allows it.")
                    : Ui.tr("The key brings the picks: what's trending on your streaming apps, with their photos on the screensaver.");
            keyPurpose = StaticLayout.Builder.obtain(purpose, 0, purpose.length(), notice, Math.round((LIST_R - LIST_X - 60) * k))
                    .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).build();
            keyHelp = purpose + " " + steps.replace('\n', ' ');
            startKeyPage();
        }

        private void closeKeyScreen() {
            stopKeyPage();
            showSettingsRow(keyWatchmode ? watchmodeRow() : keyRow());
        }

        /**
         * Back on Home Settings with the focus on `row`, scrolled so it shows: City, past the first screen since Continue
         * Watching's rows, came back with the focus off screen (and the picker's scroll isn't this list's).
         */
        private void showSettingsRow(int row) {
            screen = HOME_SETTINGS;
            int rows = settingLabels().length, visible = Math.min(SETTINGS_VISIBLE, rows);
            pickScroll = row < visible ? 0 : Math.max(0, Math.min(row - 3, rows - visible));
            focus = row - pickScroll;
        }

        /** A new page and its code (a new port and token); the old one stops. */
        private void startKeyPage() {
            stopKeyPage();
            InetAddress lan = KeyPage.lanAddress(getContext());
            if (lan == null) {
                setKeyStatus(Ui.tr("The TV isn't on a network: connect it, or type the key."), true);
            } else {
                try {
                    keyPage = new KeyPage(lan, keyWatchmode, keyListener);
                    keyQr = qrBitmap(Qr.encode(keyPage.url));
                    // While the code waits (5 minutes at most), the TV's screensaver doesn't cover it.
                    activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    setKeyStatus(Ui.tr("Waiting for your phone. The code works for 5 minutes."), false);
                } catch (IOException | RuntimeException e) {
                    stopKeyPage();
                    setKeyStatus(Ui.trf("Error: {error}.", "error", e.getMessage()), true);
                }
            }
            keyRowsChanged();
        }

        void stopKeyPage() {
            if (keyPage != null) keyPage.close();
            keyPage = null;
            keyQr = null;
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        /** The QR code's modules as a bitmap, one pixel each, with the light margin readers need (4 modules). */
        private static Bitmap qrBitmap(boolean[][] modules) {
            int quiet = 4, n = modules.length + 2 * quiet;
            int[] pixels = new int[n * n];
            java.util.Arrays.fill(pixels, 0xFFFFFFFF);
            for (int y = 0; y < modules.length; y++) {
                for (int x = 0; x < modules.length; x++) if (modules[y][x]) pixels[(y + quiet) * n + x + quiet] = 0xFF000000;
            }
            return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888);
        }

        private final KeyPage.Listener keyListener = new KeyPage.Listener() {
            @Override public void checking() {
                handler.post(() -> {
                    keyChecking = true;
                    setKeyStatus(keyWatchmode ? Ui.tr("Checking the key with Watchmode…") : Ui.tr("Checking the key with TMDB…"), false);
                    keyRowsChanged();
                });
            }

            @Override public String accept(String key, boolean watchmode) {
                return watchmode ? saveWatchmodeKey(key) : saveKey(key);
            }

            @Override public void closed(KeyPage page, boolean expired) {
                handler.post(() -> {
                    if (page != keyPage) return;   // an older page, or the key came another way
                    stopKeyPage();
                    if (expired) setKeyStatus(Ui.tr("This code has expired."), false);
                    keyRowsChanged();
                });
            }
        };

        /** Off the UI thread: checks the key with TMDB and saves it if it works. Null when it's saved, else why not. */
        private String saveKey(String pasted) {
            String key = Recs.cleanKey(pasted);
            String why = key.isEmpty() ? Ui.tr("That doesn't look like a TMDB key.") : Recs.checkKey(key);
            if (why == null) Prefs.setTmdbKey(key);
            keyChecked(why, false, Ui.tr("Saved. The picks arrive in a moment."));
            return why;
        }

        /** As saveKey, for the Watchmode key. */
        private String saveWatchmodeKey(String pasted) {
            String key = Recs.cleanKey(pasted);
            String why = key.isEmpty() ? Ui.tr("That doesn't look like a Watchmode key.") : Recs.checkWatchmodeKey(key);
            if (why == null) Prefs.setWatchmodeKey(key);
            keyChecked(why, true, Ui.tr("Saved. The picks' pages arrive in a moment."));
            return why;
        }

        private void keyChecked(String why, boolean watchmode, String saved) {
            handler.post(() -> {
                keyChecking = false;
                if (why == null) Recs.get(getContext()).refreshIfStale();
                if (watchmode == keyWatchmode) {   // not if the other key's screen opened meanwhile
                    if (why == null) {
                        stopKeyPage();   // typed: the phone's page has nothing left to do
                        setKeyStatus(saved, false);
                    } else {
                        setKeyStatus(why, true);
                    }
                }
                keyRowsChanged();
            });
        }

        /** The rows for now: a new code once the last one is used up, typing, and removing a key given on the TV. */
        private void keyRowsChanged() {
            int was = focus < keyRowIds.length ? keyRowIds[focus] : K_TYPE;
            int[] ids = new int[3];
            int n = 0;
            if (keyPage == null && !keyChecking) ids[n++] = K_NEW;
            ids[n++] = K_TYPE;
            if (!(keyWatchmode ? Prefs.watchmodeKey() : Prefs.tmdbKey()).isEmpty()) ids[n++] = K_REMOVE;
            boolean added = n > 0 && ids[0] == K_NEW && (keyRowIds.length == 0 || keyRowIds[0] != K_NEW);
            keyRowIds = java.util.Arrays.copyOf(ids, n);
            if (screen != TMDB_KEY) return;
            focus = 0;   // a new code just became possible: there first
            if (!added) for (int i = 0; i < n; i++) if (ids[i] == was) focus = i;
            invalidate();
            spoken.focusMoved();   // the rows changed under TalkBack: it reads the focused one again
        }

        private void setKeyStatus(String text, boolean error) {
            int width = Math.round((LIST_R - LIST_X - 60) * k);
            TextPaint paint = error ? new TextPaint(warn) : notice;
            keyStatus = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                    .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).build();
            if (screen == TMDB_KEY && running) announceForAccessibility(text);   // not over another app
            invalidate();
        }

        private void activateKey() {
            if (focus >= keyRowIds.length) return;
            switch (keyRowIds[focus]) {
                case K_NEW: startKeyPage(); break;
                case K_TYPE: askKey(); break;
                default: askRemoveKey();
            }
        }

        /** The fallback: the key typed with the remote (the on-screen keyboard), then checked as a phone's would be. */
        private void askKey() {
            if (keyChecking) return;
            EditText field = new EditText(activity);
            field.setSingleLine(true);
            field.setHint(keyWatchmode ? Ui.tr("Watchmode key") : Ui.tr("API Read Access Token or API Key"));
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setImeOptions(EditorInfo.IME_ACTION_DONE);
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(keyWatchmode ? Ui.tr("Watchmode key") : Ui.tr("TMDB key"))
                    .setView(field)
                    .setPositiveButton(Ui.tr("Save"), (d, which) -> typedKey(field.getText().toString()))
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .create();
            field.setOnEditorActionListener((v, action, event) -> {
                dialog.dismiss();
                typedKey(field.getText().toString());
                return true;
            });
            dialog.show();
        }

        private void typedKey(String text) {
            if (text.trim().isEmpty() || keyChecking) return;
            keyChecking = true;
            boolean watchmode = keyWatchmode;
            setKeyStatus(watchmode ? Ui.tr("Checking the key with Watchmode…") : Ui.tr("Checking the key with TMDB…"), false);
            keyRowsChanged();
            new Thread(() -> {
                if (watchmode) saveWatchmodeKey(text);
                else saveKey(text);
            }, "Key").start();
        }

        /** Asks, then forgets the key given on the TV (one built in from config.properties is used again). */
        private void askRemoveKey() {
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(keyWatchmode ? Ui.tr("Remove the Watchmode key?") : Ui.tr("Remove the TMDB key?"))
                    .setPositiveButton(Ui.tr("Remove"), (d, which) -> {
                        if (keyWatchmode) Prefs.setWatchmodeKey("");
                        else Prefs.setTmdbKey("");
                        keyStatus = null;   // the row and Home Settings say it
                        keyRowsChanged();
                        spoken.focusMoved();
                    })
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // one stray OK keeps it
        }

        /** The rows, the code with the steps beside it, the address under it for a phone without a camera, and the status. */
        private void drawKey(Canvas c) {
            float x = LIST_X * k + 30 * k, pitch = LIST_ROW_H + LIST_ROW_GAP;
            c.drawText(keyWatchmode ? Ui.tr("Watchmode key") : Ui.tr("TMDB key"), x, (LIST_TOP - 24) * k, keyHeading);
            int rows = rowCount();
            for (int i = 0; i < rows; i++) {
                float y = (LIST_TOP + 20 + i * pitch) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                c.drawText(keyLabel(keyRowIds[i]), rowRect.left + 30 * k, rowRect.centerY() + Ui.halfCap(rowLabel), rowLabel);
            }
            float top = (LIST_TOP + 20 + rows * pitch + 16) * k;
            if (keyPurpose != null) {   // what the key is for, then how to get one
                c.save();
                c.translate(x, top);
                keyPurpose.draw(c);
                c.restore();
                top += keyPurpose.getHeight() + 26 * k;
            }
            Bitmap qr = keyQr;
            if (qr != null) {
                int n = qr.getWidth();
                float side = Math.max(1, (int) (QR_SIDE * k / n)) * n;   // whole pixels per module
                tmp.set(x, top, x + side, top + side);
                c.drawBitmap(qr, null, tmp, qrPaint);
            } else {   // used up or expired: where the code goes, until New code
                tmp.set(x, top, x + QR_SIDE * k, top + QR_SIDE * k);
                c.drawRoundRect(tmp, 12 * k, 12 * k, qrSlot);
            }
            float below = top + QR_SIDE * k;
            if (keySteps != null) {
                c.save();
                c.translate(x + (QR_SIDE + 40) * k, top);
                keySteps.draw(c);
                c.restore();
                below = Math.max(below, top + keySteps.getHeight());
            }
            below += 44 * k;
            KeyPage page = keyPage;
            if (page != null) {
                c.drawText(Ui.tr("No camera? On a phone on the same network, open:"), x, below, notice);
                c.drawText(page.url, x, below + 38 * k, keyUrl);
                below += 90 * k;
            }
            StaticLayout status = keyStatus;
            if (status != null) {
                c.save();
                c.translate(x, below - status.getLineBaseline(0));
                status.draw(c);
                c.restore();
            }
        }

        // MARK: - My Photos (sent from a computer: tools/photos.py)

        // MARK: - My Photos from an Immich server (ImmichPhotos)

        private boolean albumsAsked;

        /** My Photos with an Immich server: where they come from, and how many came. */
        private String immichPhotosValue(int photos) {
            if (!albumsAsked) {
                albumsAsked = true;
                ImmichPhotos.loadAlbums(getContext(), this::invalidate);
            }
            String source = Prefs.photoSource();
            if ("default".equals(source)) return Ui.tr("photos|Default");
            if (!Prefs.photos()) return Ui.tr("Off");   // nothing syncs: OK on a choice turns it on again
            String from = "album".equals(source) ? Ui.trf("Immich: {album}", "album", Prefs.photoAlbumName()) : Ui.tr("Immich: all");
            return photos == 0 ? from : from + " · " + Ui.plural("plural|one:{n} photo|other:{n} photos", photos);
        }

        /** OK on My Photos with an Immich server: the picks' photos, all of Immich, or one of its albums. */
        private void openPhotoSources() {
            List<String[]> list = new ArrayList<>();
            list.add(new String[] {"default", Ui.tr("photos|Default")});
            list.add(new String[] {"immich", Ui.tr("Immich: all photos")});
            list.add(new String[] {"album", Ui.tr("Immich albums") + "  ›"});
            openChoices(PICK_PHOTOS, list, Prefs.photoSource());
        }

        private void openAlbums() {
            List<String[]> list = new ArrayList<>();
            for (ImmichPhotos.Album a : ImmichPhotos.albums) list.add(new String[] {a.id, a.name});
            openChoices(PICK_ALBUM, list, "album".equals(Prefs.photoSource()) ? Prefs.photoAlbum() : "");
        }

        /** OK in My Photos' lists: applied (the sync starts now), and back to its row. */
        private void pickPhotoSource() {
            String[] choice = choices.get(pickScroll + focus);
            if (pickFor == PICK_PHOTOS && "album".equals(choice[0])) {
                if (!ImmichPhotos.albums.isEmpty()) {
                    openAlbums();
                    return;
                }
                // Not read yet: the list opens when they come
                ImmichPhotos.loadAlbums(getContext(), () -> {
                    if (screen == PICKER && pickFor == PICK_PHOTOS && !ImmichPhotos.albums.isEmpty()) {
                        openAlbums();
                        spoken.focusMoved();
                    }
                    invalidate();
                });
                return;
            }
            boolean album = pickFor == PICK_ALBUM;
            String source = album ? "album" : choice[0], id = album ? choice[0] : "", name = album ? choice[1] : "";
            if (!source.equals(Prefs.photoSource()) || !id.equals(Prefs.photoAlbum())) {
                Prefs.setPhotoSource(source, id, name);
                ImmichPhotos.sourceChanged(getContext());
            }
            // Also when it's the same choice: My Photos turned off earlier (before the key came) is on again
            Prefs.setPhotos(!"default".equals(source));
            ImmichPhotos.syncIfDue(getContext(), null);   // the new source starts coming now, not at the next home screen
            showSettingsRow(shownRow(PHOTOS_ROW));
        }

        private void searchCity(String name) {
            if (name.trim().isEmpty()) return;
            cityStatus = Ui.tr("Searching…");
            invalidate();
            new Thread(() -> {
                List<String[]> found;
                String error;
                try {
                    found = HomeData.findCity(name);
                    error = found.isEmpty() ? Ui.tr("No city with that name.") : "";
                } catch (Exception e) {
                    found = new ArrayList<>();
                    error = Ui.trf("Couldn't search now: {error}", "error", e.getMessage());
                    AppLog.w("city search: " + e.getMessage());
                }
                List<String[]> result = found;
                String message = error;
                handler.post(() -> {
                    cityStatus = message;
                    if (!result.isEmpty() && screen == HOME_SETTINGS) {
                        cities.clear();
                        cities.addAll(result);
                        openPicker(PICK_CITY);
                        spoken.focusMoved();
                    }
                    invalidate();
                    if (!message.isEmpty()) handler.postDelayed(() -> { cityStatus = ""; invalidate(); }, 4000);
                });
            }).start();
        }

        private boolean scrolling() {
            return screen == PICKER || screen == SHELF_EDIT || screen == HOME_SETTINGS || screen == PICK_FROM || screen == WATCH_APPS;
        }

        private int listSize() {
            if (screen == WATCH_APPS) return watchApps == null ? 0 : watchApps.size() + (watchHiddenCount > 0 ? 1 : 0);
            return screen == SHELF_EDIT ? shelfRows.size() : screen == HOME_SETTINGS ? settingLabels().length : screen == PICK_FROM ? services.size() : pickLabels.size();
        }

        // MARK: - Continue Watching apps

        /** How long the ADB grant gets before Android's permission dialog asks instead. */
        private static final long WATCH_GRANT_MS = 10_000;

        private final Runnable askWatch = this::askWatch;
        private boolean watchPickPending, watchGrantPending;

        /** Stepping through the values only saves them: leaving the row with Continue Watching on asks for the permission. */
        private void commitWatch() {
            if (!watchPickPending) return;
            watchPickPending = false;
            handler.removeCallbacks(askWatch);
            if (Prefs.topContent().equals(Prefs.TOP_CONTINUE) && !WatchNext.allowed(getContext())) {
                HomeMode.requestWatchGrant(getContext());
                watchGrantPending = true;
                handler.postDelayed(askWatch, WATCH_GRANT_MS);
            }
        }

        /** The ADB grant didn't come through (yet): Android's own permission dialog asks instead. */
        private void askWatch() {
            if (!running) return;
            watchGrantPending = false;
            if (Prefs.topContent().equals(Prefs.TOP_CONTINUE) && !WatchNext.allowed(getContext())) {
                activity.requestPermissions(new String[] {WatchNext.PERMISSION}, 1);
            }
        }

        private boolean watchLocked() {
            return !Prefs.topContent().equals(Prefs.TOP_CONTINUE);
        }

        /** Looks for the apps that can feed Continue Watching, in the background (only here, never on the home screen). */
        private void scanWatchApps() {
            final int scan = ++watchScan;
            final Context c = getContext().getApplicationContext();
            new Thread(() -> {
                final List<String[]> found = WatchNext.sources(c);
                handler.post(() -> {
                    if (scan != watchScan) return;
                    watchApps = found;
                    if (screen == WATCH_APPS) {
                        pickScroll = 0;
                        focus = 0;
                        spoken.focusMoved();
                    }
                    invalidate();
                });
            }, "watch-apps").start();
        }

        /** "5 of 7": the apps on, of those found. */
        private String watchCount() {
            if (watchApps == null) return "…";
            Set<String> off = Prefs.watchOff();
            int on = 0;
            for (String[] app : watchApps) if (!off.contains(app[0])) on++;
            return Ui.trf("{on} of {total}", "on", on, "total", watchApps.size());
        }

        private String hiddenLabel() {
            return Ui.trf("Show hidden items ({n})", "n", watchHiddenCount);
        }

        /** Plex's row also holds its sign-in (Plex.java), only in :home where the account is. */
        private static boolean isPlex(String pkg) {
            return Plex.PKG.equals(pkg) && Plex.available();
        }

        /**
         * An app row's value: On or Off; Plex's also says who is signed in ("On · chase"), "Sign in" when no one is,
         * and the code while signing in.
         */
        private String watchValue(String pkg) {
            boolean on = !Prefs.watchOff().contains(pkg);
            if (!isPlex(pkg)) return onOff(on);
            Context c = getContext();
            String code = Plex.code();
            if (code != null) return Ui.trf("{url}, code {code}", "url", Plex.url(), "code", code);
            if (Plex.busy()) return Ui.tr("Connecting…");
            if (!Plex.message().isEmpty()) return Plex.message();
            if (!on) return onOff(false);
            String who = Plex.signedIn(c) ? (Plex.user(c).isEmpty() ? Ui.tr("Signed in") : Plex.user(c)) : Ui.tr("Sign in");
            return Ui.trf("{state} · {account}", "state", onOff(true), "account", who);
        }

        /** OK on Plex: sign in (or out), and on or off in Continue Watching, in one small menu. */
        private void plexMenu() {
            Context c = getContext();
            boolean signedIn = Plex.signedIn(c), signingIn = Plex.busy(), on = !Prefs.watchOff().contains(Plex.PKG);
            // Signed in wins: once the code is typed the account is saved, and only Sign out undoes it.
            String first = signedIn ? Ui.tr("Sign out") : signingIn ? Ui.tr("Cancel sign-in") : Ui.tr("Sign in");
            String[] items = {first, on ? Ui.tr("Turn off") : Ui.tr("Turn on")};
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Plex")   // the row behind it already says who is signed in
                    .setItems(items, (d, which) -> {
                        // Each choice does what its label said, if it still applies (a sign-in may have finished
                        // while the menu was open): Sign in never starts a second account, Sign out only signs out.
                        if (which == 0 && signedIn) {
                            if (Plex.signedIn(c)) Plex.signOut(c);
                        } else if (which == 0 && signingIn) {
                            Plex.cancelSignIn();
                        } else if (which == 0) {
                            // TalkBack reads the row again at each step: the code as it appears, then who signed in.
                            if (!Plex.signedIn(c)) Plex.signIn(c, () -> handler.post(() -> {
                                invalidate();
                                spoken.focusMoved();
                            }));
                        } else {
                            Set<String> off = Prefs.watchOff();
                            if (!off.remove(Plex.PKG)) off.add(Plex.PKG);
                            Prefs.setWatchOff(off);
                        }
                        invalidate();
                        spoken.focusMoved();
                    })
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
        }

        private void openWatchApps() {
            watchHiddenCount = Prefs.watchHidden().size();
            pickScroll = 0;
            focus = 0;
            screen = WATCH_APPS;
        }

        /** OK: an app on or off, or the hidden items back. */
        private void toggleWatchApp() {
            int at = pickScroll + focus;
            if (watchApps == null || at >= listSize()) return;
            if (at == watchApps.size()) {
                Prefs.setWatchHidden(new HashSet<>());
                watchHiddenCount = 0;
                int size = listSize();
                if (pickScroll > 0 && pickScroll + PICK_VISIBLE > size) pickScroll = Math.max(0, size - PICK_VISIBLE);
                focus = Math.max(0, Math.min(size - pickScroll, PICK_VISIBLE) - 1);
                announceForAccessibility(Ui.tr("Hidden items are back"));
                spoken.focusMoved();
                return;
            }
            String pkg = watchApps.get(at)[0];
            if (isPlex(pkg)) {
                plexMenu();
                return;
            }
            Set<String> off = Prefs.watchOff();
            if (!off.remove(pkg)) off.add(pkg);
            Prefs.setWatchOff(off);
            spoken.focusMoved();
        }

        private void drawWatchApps(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(Ui.tr("Continue Watching apps"),
                    LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            if (watchApps == null || watchApps.isEmpty() && watchHiddenCount == 0) {
                c.drawText(watchApps == null ? Ui.tr("Looking for the apps…")
                        : Ui.tr("No app on this TV shares what you watch."), LIST_X * k + 30 * k, (LIST_TOP + 56) * k, hint);
                return;
            }
            Set<String> off = Prefs.watchOff();
            int rows = rowCount();
            for (int i = 0; i < rows; i++) {
                int at = pickScroll + i;
                boolean hiddenRow = at == watchApps.size();
                boolean on = hiddenRow || !off.contains(watchApps.get(at)[0]);
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(on ? 0xF2FFFFFF : 0x80FFFFFF, on ? INK : 0x801C1C1E, f));
                rowValue.setColor(blend(0xB3FFFFFF, 0xB31C1C1E, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                boolean plex = !hiddenRow && isPlex(watchApps.get(at)[0]);
                String label = hiddenRow ? hiddenLabel() : watchApps.get(at)[1];
                c.drawText(TextUtils.ellipsize(label, new TextPaint(rowLabel), plex ? 260 * k : 560 * k, TextUtils.TruncateAt.END).toString(), rowRect.left + 30 * k, base, rowLabel);
                if (!hiddenRow) {
                    String value = watchValue(watchApps.get(at)[0]);
                    c.drawText(TextUtils.ellipsize(value, new TextPaint(rowValue), plex ? 500 * k : 260 * k, TextUtils.TruncateAt.END).toString(),
                            rowRect.right - 30 * k, base, rowValue);
                }
            }
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            c.drawText(Ui.tr("OK turns an app on or off in Continue Watching."), LIST_X * k + 30 * k, hy, hint);
        }

        // MARK: - Shelf editor

        private void openShelfEditor(boolean top) {
            editingTop = top;
            editingInputs = false;
            shelfOrder.clear();
            if (top) {
                shelfOrder.addAll(HomeApps.topButtonKeys());
                rebuildShelfRows(HomeApps.topCandidates());
            } else {
                // Only what the shelf shows: one that was uninstalled would hold a place (and count toward the
                // limit) without a row to take it off. An input the TV lists counts as shown too (see ShelfKeys).
                PackageManager pm = getContext().getPackageManager();
                Set<String> inputs = HomeApps.inputKeys(getContext());
                for (String pkg : HomeApps.shelfPackages(getContext())) {
                    if (HomeApps.launchIntent(pm, pkg) != null || inputs.contains(pkg)) shelfOrder.add(pkg);
                }
                rebuildShelfRows(HomeApps.shelfCandidates(getContext()));
            }
            pickScroll = 0;
            focus = 0;
            screen = SHELF_EDIT;
        }

        private void openInputsEditor() {
            editingTop = false;
            editingInputs = true;
            shelfOrder.clear();
            for (HomeApps.Item it : HomeApps.orderedInputs(getContext())) shelfOrder.add(it.key);
            rebuildShelfRows(HomeApps.inputCandidates(getContext()));
            pickScroll = 0;
            focus = 0;
            screen = SHELF_EDIT;
        }

        /** The order row (shelf only), then selected apps, in shelf order, then the rest in the order they came. */
        private void rebuildShelfRows(List<String[]> candidates) {
            shelfRows.clear();
            if (!editingTop && !editingInputs) shelfRows.add(new String[] {ORDER_ROW, Ui.tr("Shelf order")});
            for (String pkg : shelfOrder) {
                for (String[] cand : candidates) if (cand[0].equals(pkg)) { shelfRows.add(cand); break; }
            }
            for (String[] cand : candidates) {
                if (!shelfOrder.contains(cand[0]) && !cand[0].equals(ORDER_ROW)) shelfRows.add(cand);
            }
        }

        /** The shelf puts the last app opened first, so the places set here don't apply (and can't be changed). */
        private boolean shelfOrderLocked() {
            return !editingTop && !editingInputs && Prefs.shelfRecent();
        }

        /** "My order" deletes the list of apps opened: nothing is kept while the shelf doesn't use it. */
        private void switchShelfOrder() {
            boolean on = !Prefs.shelfRecent();
            Prefs.setShelfRecent(on);
            if (!on) Recent.clear(getContext());
        }

        private String shelfOrderValue() {
            return Prefs.shelfRecent() ? Ui.tr("Last opened first") : Ui.tr("My order");
        }

        /** Same rows after a change: keeps the focus on the app that was focused. */
        private void refreshShelfRows(String focusedPkg) {
            List<String[]> all = new ArrayList<>(shelfRows);
            rebuildShelfRows(all);
            for (int i = 0; i < shelfRows.size(); i++) {
                if (!shelfRows.get(i)[0].equals(focusedPkg)) continue;
                int visible = rowCount();
                if (i < pickScroll) pickScroll = i;
                else if (i >= pickScroll + visible) pickScroll = i - visible + 1;
                focus = i - pickScroll;
                break;
            }
            if (editingTop) Prefs.setTopButtons(shelfOrder);
            else if (editingInputs) saveInputsOrder();
            else Prefs.setShelf(shelfOrder);
        }

        /** The order keeps the place of inputs the TV no longer lists; a hidden one stays hidden until it's shown. */
        private void saveInputsOrder() {
            List<String> saved = Prefs.inputsOrder();
            Prefs.setInputsOrder(VisibleOrder.replace(saved == null ? shelfOrder : saved, shelfOrder));
            List<String> hidden = new ArrayList<>(Prefs.inputsHidden());
            hidden.removeAll(shelfOrder);
            for (String[] row : shelfRows) {
                if (!shelfOrder.contains(row[0]) && !hidden.contains(row[0])) hidden.add(row[0]);
            }
            Prefs.setInputsHidden(hidden);
        }

        /** OK: puts the app on the shelf (at the end) or takes it off. */
        private void toggleShelfApp() {
            if (pickScroll + focus >= shelfRows.size()) return;   // an empty list has no row under OK
            String pkg = shelfRows.get(pickScroll + focus)[0];
            if (pkg.equals(ORDER_ROW)) {
                switchShelfOrder();
                return;
            }
            if (shelfOrder.contains(pkg)) shelfOrder.remove(pkg);
            else if (editingTop || editingInputs || shelfOrder.size() < HomeApps.maxShelf(getContext())) shelfOrder.add(pkg);
            else return;
            refreshShelfRows(pkg);
        }

        /** ← → : moves a shelf app one place earlier or later. */
        private void moveShelfApp(int dir) {
            if (pickScroll + focus >= shelfRows.size()) return;
            String pkg = shelfRows.get(pickScroll + focus)[0];
            if (pkg.equals(ORDER_ROW)) {   // two values: either arrow switches
                switchShelfOrder();
                return;
            }
            if (shelfOrderLocked()) return;
            int at = shelfOrder.indexOf(pkg), to = at + dir;
            if (at < 0 || to < 0 || to >= shelfOrder.size()) return;
            shelfOrder.remove(at);
            shelfOrder.add(to, pkg);
            refreshShelfRows(pkg);
        }

        private void drawShelfEditor(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(editingTop ? Ui.tr("Top Buttons") : editingInputs ? Ui.tr("Inputs") : Ui.tr("Shelf"),
                    LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            int rows = rowCount();
            boolean locked = shelfOrderLocked();
            for (int i = 0; i < rows; i++) {
                String[] app = shelfRows.get(pickScroll + i);
                int place = shelfOrder.indexOf(app[0]);
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                if (app[0].equals(ORDER_ROW)) {
                    rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                    rowValue.setColor(blend(0xB3FFFFFF, 0xB31C1C1E, f));
                    float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                    c.drawText(app[1], rowRect.left + 30 * k, base, rowLabel);
                    c.drawText(shelfOrderValue(), rowRect.right - 30 * k, base, rowValue);
                    continue;
                }
                boolean off = unavailable(i) != null;
                rowLabel.setColor(off ? blend(0x73FFFFFF, 0x731C1C1E, f)
                        : blend(place >= 0 ? 0xF2FFFFFF : 0x80FFFFFF, place >= 0 ? INK : 0x801C1C1E, f));
                // The places are greyed while the shelf puts the last app opened first: they don't apply then.
                rowValue.setColor(off ? blend(0x59FFFFFF, 0x591C1C1E, f)
                        : locked && place >= 0 ? blend(0x4DFFFFFF, 0x4D1C1C1E, f) : blend(0xB3FFFFFF, 0xB31C1C1E, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                c.drawText(TextUtils.ellipsize(app[1], new TextPaint(rowLabel), 520 * k, TextUtils.TruncateAt.END).toString(), rowRect.left + 30 * k, base, rowLabel);
                float right = rowRect.right - 30 * k;
                if (place >= 0 && !off) {
                    // On the shelf: a check, as in the pickers, after its place.
                    float cw = Symbols.width(getContext(), "check", 26 * k);
                    Symbols.draw(getContext(), c, "check", right - cw / 2, rowRect.centerY(), 26 * k, blend(0xFFFFFFFF, INK, f));
                    right -= cw + 16 * k;
                }
                c.drawText(off ? Ui.tr("Unavailable") : place >= 0 ? "#" + (place + 1) : Ui.tr("shelf|Off"), right, base, rowValue);
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            if (!editingTop && !editingInputs && HomeApps.lowRam(getContext())) {
                c.drawText(Ui.tr("This TV has little memory, so the shelf holds fewer apps."), LIST_X * k + 30 * k, hy + 38 * k, hint);
            }
            int max = HomeApps.maxShelf(getContext());
            c.drawText(editingTop ? Ui.tr("OK adds or removes a button. ← → change the order.")
                    : editingInputs ? Ui.tr("OK shows or hides an input. ← → change the order.")
                    : locked && max == Integer.MAX_VALUE ? Ui.tr("OK adds or removes an app. The last one opened comes first.")
                    : locked ? Ui.trf("OK adds or removes (up to {n}). The last one opened comes first.", "n", max)
                    : max == Integer.MAX_VALUE ? Ui.tr("OK adds or removes an app. ← → change the order.")
                    : Ui.trf("OK adds or removes (up to {n}). ← → change the order.", "n", max),
                    LIST_X * k + 30 * k, hy, hint);
        }

        private void openPicker(int which) {
            pickFor = which;
            pickLabels.clear();
            if (which == PICK_CITY) {
                for (String[] city : cities) pickLabels.add(city[0]);
                pickCurrent = -1;
            } else if (which == PICK_LANGUAGE) {
                String[] choices = languageChoices();
                for (String code : choices) {
                    pickLabels.add(code.equals("auto") ? Ui.tr("Automatic") : Ui.languageName(code));
                }
                pickCurrent = java.util.Arrays.asList(choices).indexOf(Prefs.language());
            } else if (which <= PICK_SLEEP) {
                pickCurrent = -1;
                for (int i = 0; i < choices.size(); i++) {
                    pickLabels.add(choices.get(i)[1]);
                    if (choices.get(i)[0].equals(choiceNow)) pickCurrent = i;
                }
            } else {
                pickLabels.addAll(appLabels);
                pickCurrent = appPkgs.indexOf(Prefs.keyApp(Prefs.KEYS[which - 1]));
            }
            int visible = Math.min(PICK_VISIBLE, pickLabels.size());
            int at = Math.max(0, pickCurrent);
            pickScroll = Math.max(0, Math.min(at - 3, pickLabels.size() - visible));
            focus = at - pickScroll;
            screen = PICKER;
        }

        /** A long list (the apps): nine rows at a time, the one in use checked. */
        private void drawPicker(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            String title = pickFor == PICK_CITY ? Ui.tr("City")
                    : pickFor == PICK_LANGUAGE ? Ui.tr("Language")
                    : pickFor == PICK_SLEEP ? Ui.tr("Sleep Timer") : pickFor == PICK_PLACE ? Ui.tr("Position")
                    : pickFor == PICK_PHOTOS ? Ui.tr("My Photos") : pickFor == PICK_ALBUM ? Ui.tr("Immich albums")
                    : pickFor == PICK_UPDATES ? Ui.tr("Automatic Updates")
                    : keyLabels()[pickFor - 1];
            c.drawText(title, LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            int rows = rowCount();
            for (int i = 0; i < rows; i++) {
                int at = pickScroll + i;
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                boolean off = unavailable(i) != null;
                rowLabel.setColor(off ? blend(0x73FFFFFF, 0x731C1C1E, f) : blend(0xF2FFFFFF, INK, f));
                // A long name (an Immich album) stops short of the check mark.
                c.drawText(TextUtils.ellipsize(pickLabels.get(at), new TextPaint(rowLabel), rowRect.width() - 130 * k,
                        TextUtils.TruncateAt.END).toString(), rowRect.left + 30 * k, rowRect.centerY() + Ui.halfCap(rowLabel), rowLabel);
                if (off) {
                    rowValue.setColor(blend(0x59FFFFFF, 0x591C1C1E, f));
                    c.drawText(Ui.tr("Unavailable"), rowRect.right - 30 * k, rowRect.centerY() + Ui.halfCap(rowLabel), rowValue);
                } else if (at == pickCurrent) {
                    float cw = Symbols.width(getContext(), "check", 26 * k);
                    Symbols.draw(getContext(), c, "check", rowRect.right - 30 * k - cw / 2, rowRect.centerY(), 26 * k, blend(0xFFFFFFFF, INK, f));
                }
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            c.drawText((pickScroll + focus + 1) + " / " + pickLabels.size() + "  ·  " + Ui.tr("OK picks, Back cancels."),
                    LIST_X * k + 30 * k, hy, hint);
        }

        /** "Some" only when one of the services the TV has is off (one it doesn't have, a typo in hide_services, or one found by name that starts off, doesn't count). */
        private void countServicesOff() {
            someServicesOff = false;
            for (String[] service : Recs.installedServices(getContext())) someServicesOff |= service[0].indexOf('.') < 0 && Prefs.serviceOff(service[0]);
        }

        private void toggleService() {
            int at = pickScroll + focus;
            if (at >= services.size()) return;
            String key = services.get(at)[0];
            Prefs.setServiceOff(key, !Prefs.serviceOff(key));
        }

        /** Picks from: one row per streaming service on the TV, On or Off. */
        private void drawServices(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(Ui.tr("Picks from"), LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            int rows = Math.min(PICK_VISIBLE, services.size());
            for (int i = 0; i < rows; i++) {
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                rowValue.setColor(blend(0xB3FFFFFF, 0xB31C1C1E, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                String[] service = services.get(pickScroll + i);   // the list scrolls past 9 services, like the pickers
                c.drawText(service[1], rowRect.left + 30 * k, base, rowLabel);
                c.drawText(onOff(!Prefs.serviceOff(service[0])), rowRect.right - 30 * k, base, rowValue);
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            c.drawText(services.isEmpty() ? Ui.tr("No streaming apps on this TV.")
                    : Ui.tr("Titles from a service that is off are left out of the picks."),
                    LIST_X * k + 30 * k, hy, hint);
        }

        private void drawList(Canvas c) {
            clampHomeScroll();
            boolean keys = screen == REMOTE_KEYS || screen == UPDATES;   // short lists, drawn from their first row
            String[] labels = listLabels();
            String[] values = listValues();
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(screen == UPDATES ? Ui.tr("Updates") : keys ? Ui.tr("Remote Buttons") : screen == POWER ? Ui.tr("Sleep Timer") : screen == PICKS ? Ui.tr("Picks")
                    : screen == QUOTES ? Ui.tr("Quotes widget") : Ui.tr("Home Settings"),
                    LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            float pitch = LIST_ROW_H + LIST_ROW_GAP;
            int from = keys ? 0 : Math.min(pickScroll, Math.max(0, labels.length - rowCount()));
            int rows = keys ? Math.min(labels.length, values.length)
                    : Math.min(rowCount(), Math.min(labels.length, values.length) - from);
            for (int i = 0; i < rows; i++) {
                float y = (LIST_TOP + 20 + i * pitch) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                boolean locked = unavailable(i) != null, watchOff = !keys && full(from + i) == WATCH_ROW && watchLocked()
                        || updateDimmed(from + i);
                if (locked) values[from + i] = Ui.tr("Unavailable");
                rowValue.setColor(blend(locked ? 0x59FFFFFF : 0xB3FFFFFF, locked ? 0x591C1C1E : 0xB31C1C1E, f));
                if (watchOff) rowValue.setColor(blend(0x59FFFFFF, 0x591C1C1E, f));
                if (locked || watchOff) rowLabel.setColor(blend(0x73FFFFFF, 0x731C1C1E, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                c.drawText(labels[from + i], rowRect.left + 30 * k, base, rowLabel);
                float right = rowRect.right - 30 * k;
                boolean opens = screen == HOME_SETTINGS && (full(from + i) == WATCH_ROW || full(from + i) == QUOTES_ROW);
                if (!keys && !locked && opens) {
                    float cw = Symbols.width(getContext(), "chevron_right", 22 * k);
                    Symbols.draw(getContext(), c, "chevron_right", right - cw / 2, rowRect.centerY(), 22 * k,
                            blend(watchOff ? 0x33FFFFFF : 0x66FFFFFF, watchOff ? 0x331C1C1E : 0x991C1C1E, f));
                    right -= cw + 16 * k;
                }
                if (notesUnread && screen == HOME_SETTINGS && from + i == notesRow()) {
                    drawDot(c, right - 7 * k);
                    right -= 30 * k;
                }
                // A long value (an update that failed, a city) stops short of its label.
                float room = right - rowRect.left - 70 * k - rowLabel.measureText(labels[from + i]);
                c.drawText(TextUtils.ellipsize(values[from + i], rowValueFit, room, TextUtils.TruncateAt.END).toString(),
                        right, base, rowValue);
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * pitch + 36) * k;
            // A list longer than the screen says where we are in it, as the app picker does. Photos say where they come
            // from; on the Sleep Timer screen, the timer and Position open a list on OK.
            String where = rows < labels.length ? (from + focus + 1) + " / " + labels.length + "  ·  " : "";
            if (screen == UPDATES) {
                c.drawText(TextUtils.ellipsize(updateHint(), new TextPaint(hint), 820 * k, TextUtils.TruncateAt.END).toString(),
                        LIST_X * k + 30 * k, hy, hint);
                if (focus == U_MODE) {
                    // The list doesn't fit one line: break it after a comma, and only cut the second line.
                    String apps = Ui.trf("Supported apps: {apps}.", "apps", knownNames());
                    int cut = hint.breakText(apps, true, 820 * k, null);
                    if (cut < apps.length()) {
                        int comma = apps.lastIndexOf(", ", cut);
                        if (comma > 0) cut = comma + 1;
                    }
                    c.drawText(apps.substring(0, cut).trim(), LIST_X * k + 30 * k, hy + 38 * k, hint);
                    if (cut < apps.length()) {
                        c.drawText(TextUtils.ellipsize(apps.substring(cut).trim(), new TextPaint(hint), 820 * k,
                                TextUtils.TruncateAt.END).toString(), LIST_X * k + 30 * k, hy + 76 * k, hint);
                    }
                }
                return;
            }
            c.drawText(where + (screen == HOME_SETTINGS && full(from + focus) == PHOTOS_ROW ? (ImmichPhotos.configured(getContext())
                    ? Ui.tr("OK chooses where they come from: default, Immich or an album.")
                    : Photos.files(getContext()).isEmpty()
                    ? Ui.tr("OK: send them from your phone.")
                    : Ui.tr("OK opens them; the arrows turn them on or off."))
                    : screen == POWER && powerRow() != P_SHOW && unavailable(focus) == null ? Ui.tr("OK opens the list. ← → change the value.")
                    : screen == HOME_SETTINGS && full(from + focus) == POWER_ON_ROW && unavailable(focus) == null
                    ? Ui.tr("Only after a full start, not from standby.")
                    : screen == HOME_SETTINGS && full(from + focus) == FOLDERS_ROW ? Ui.tr("In All Apps, hold OK on an app or a folder.")
                    : screen == HOME_SETTINGS && full(from + focus) == APP_OPTIONS_ROW
                    ? Ui.tr("Hold OK on an app to stop, clear or uninstall it.")
                    : screen == HOME_SETTINGS && full(from + focus) == BURN_IN_ROW
                    ? Ui.tr("For OLED TVs: the screen shifts a few pixels every 90 seconds.")
                    : screen == HOME_SETTINGS && from + focus == exportRow() ? Ui.tr("OK saves your choices to a file. No keys go in it.")
                    : screen == HOME_SETTINGS && from + focus == importRow() ? Ui.tr("OK restores your choices from that file.")
                    : screen == HOME_SETTINGS && (from + focus == keyRow() || from + focus == watchmodeRow()) ? Ui.tr("OK: send it from your phone, or type it.")
                    : screen == HOME_SETTINGS && from + focus == notesRow() ? Ui.tr("OK opens it.")
                    : Ui.tr("OK or the arrows change the value.")), LIST_X * k + 30 * k, hy, hint);
            if (screen == REMOTE_KEYS) {
                c.drawText(RemoteKeys.KTC ? Ui.tr("Netflix, YouTube and Prime Video: the TV itself controls those buttons.")
                        : RemoteKeys.SONY ? Ui.tr("Sony default: the button opens what it always did.")
                        : RemoteKeys.VESTEL ? Ui.tr("Vestel default: the button opens what it always did.")
                        : RemoteKeys.PHILIPS_GTV ? Ui.tr("Philips default: the button opens what it always did.")
                        : RemoteKeys.STEM_NETFLIX || RemoteKeys.JVC_SKYWORTH || RemoteKeys.XIAOMI_AFKR0 || RemoteKeys.HAIER
                        ? Ui.tr("The other buttons: the TV itself controls them.")
                        : RemoteKeys.XIAOMI ? Ui.tr("Xiaomi default: the button opens what it always did.")
                        : RemoteKeys.HISENSE ? Ui.tr("Netflix: the TV itself controls that button.")
                        : RemoteKeys.GOOGLE_STREAMER ? Ui.tr("The other buttons: the TV itself controls them.")
                        : RemoteKeys.ONN ? Ui.tr("onn default: the button opens what it always did.")
                        : RemoteKeys.supported() ? Ui.tr("Disney and Globoplay: the TV itself controls those buttons.")
                        : Ui.tr("TCL remote buttons: on this TV they work as always."), LIST_X * k + 30 * k, hy + 38 * k, hint);
                // No key service on this TV (RemoteKeys.FILTER_SAFE): inside other apps the buttons do nothing.
                if (!RemoteKeys.FILTER_SAFE) c.drawText(Ui.tr("On this TV they work on Free My TV's home screen only."),
                        LIST_X * k + 30 * k, hy + 76 * k, hint);
            }
        }

        /**
         * USB or wireless debugging is on (Developer options); an unreadable setting counts as on, so it never blocks.
         * Wireless alone is enough where `adb tcpip 5555` opened the port (Chromecast with Google TV, #195).
         */
        private static boolean debuggingOn(Context c) {
            android.content.ContentResolver r = c.getContentResolver();
            return android.provider.Settings.Global.getInt(r, android.provider.Settings.Global.ADB_ENABLED, 1) != 0
                    || android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0) != 0;
        }

        private boolean probing;   // one look at the port at a time: a second OK meanwhile opens no second dialog

        /**
         * The settings say debugging is off: the dialog only if port 5555 is closed too (firmware whose ADB listens
         * with the setting off still switches, and *Original* must never be held back by a setting). Off the UI thread.
         */
        private void switchOrAsk(String mode) {
            if (probing) return;
            probing = true;
            new Thread(() -> {
                boolean open = Adb.listening();
                post(() -> {
                    probing = false;
                    if (!isAttachedToWindow()) return;   // the screen closed meanwhile: no dialog on a gone window
                    if (!open) askDebugging();
                    else if (screen == HOME_CHOICE && !busy()) startSwitch(mode);
                });
            }, "AdbPort").start();
        }

        private boolean debuggingAsked; // once per Settings screen: Cancel isn't asked again until it opens anew

        /**
         * In Free My TV mode with debugging off and port 5555 closed, the boot check, an update's check, *Original*
         * and the watchdog can't reach the TV's ADB: offered here too, not only when a mode is chosen (a Yandex TV
         * updated with it off got only "Couldn't check Free My TV").
         */
        private void checkDebugging() {
            Context c = getContext();
            if (debuggingAsked || HomeMode.AMAZON || HomeMode.phone(c) || busy() || debuggingOn(c)) return;
            if (!HomeMode.FREE.equals(state.optString("mode"))) return;
            debuggingAsked = true;
            new Thread(() -> {
                boolean open = Adb.listening();
                post(() -> {
                    if (!open && isAttachedToWindow() && running) askDebugging(Ui.tr("Free My TV checks the home screen and brings back the original through the TV's own debugging. Turn on USB debugging in Developer options."));
                });
            }, "AdbPort").start();
        }

        private void startSwitch(String mode) {
            requestedAt = HomeMode.request(getContext(), mode);
            pendingAt = SystemClock.uptimeMillis();
            stalled = false;
            screen = MAIN;
            focus = 0;
            for (Spring s : pop) s.snap(0);
            invalidate();
            spoken.focusMoved();
        }

        /** Debugging is off: offers the TV's Developer options, where it is turned on. */
        private void askDebugging() {
            askDebugging(Ui.tr("Free My TV changes the home screen through the TV's own debugging. Turn on USB debugging in Developer options, then come back and choose again."));
        }

        private void askDebugging(String message) {
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Ui.tr("USB debugging is off"))
                    .setMessage(message)
                    .setPositiveButton(Ui.tr("Developer options"), (d, which) -> openDeveloperOptions())
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
        }

        /**
         * The TV's Developer options. Some hide them in their settings and still open them by the standard request (a
         * Yandex TV, YNDX-00092); where nothing answers, About, where pressing Build seven times shows them.
         */
        private void openDeveloperOptions() {
            Context c = getContext();
            try {
                c.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                AppLog.w("no Developer options to open: " + e.getMessage());
            }
            try {
                c.startActivity(new Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Toast.makeText(c, Ui.tr("Press Build seven times to show Developer options."), Toast.LENGTH_LONG).show();
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                Toast.makeText(c, Ui.tr("This TV doesn't open its Developer options."), Toast.LENGTH_LONG).show();
            }
        }

        private void activate() {
            Context c = getContext();
            if (tellWhy()) return;
            if (screen == HOME_CHOICE) {
                boolean wantFree = focus == 0;
                // Free My TV again while a launcher they installed holds Home: the switch takes it back.
                boolean already = wantFree ? freeActive() && !homeTaken
                        : HomeMode.ORIGINAL.equals(state.optString("mode", HomeMode.ORIGINAL));
                // Fire TV's switch needs no ADB (the key service and the state file, #539): never this dialog there.
                if (!already && !busy() && !HomeMode.AMAZON && !debuggingOn(c)) {
                    // Both ways go through the TV's own debugging: with it off the switch can only fail.
                    switchOrAsk(wantFree ? HomeMode.FREE : HomeMode.ORIGINAL);
                    return;
                }
                if (!already && !busy()) {
                    requestedAt = HomeMode.request(c, wantFree ? HomeMode.FREE : HomeMode.ORIGINAL);
                    pendingAt = SystemClock.uptimeMillis();
                    stalled = false;
                }
                screen = MAIN;
                focus = 0;
            } else if (screen == PICKER && pickFor == PICK_CITY) {
                String[] city = cities.get(pickScroll + focus);
                Prefs.setCity(city[1], city[2], city[3]);
                HomeData.get(c).settingsChanged();
                showSettingsRow(shownRow(CITY_ROW));
            } else if (screen == PICKER && pickFor == PICK_UPDATES) {
                AppUpdates.setMode(c, choices.get(pickScroll + focus)[0]);
                readUpdates();
                pickScroll = 0;
                focus = U_MODE;
                screen = UPDATES;
            } else if (screen == UPDATES) {
                activateUpdates();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == PICKER && (pickFor == PICK_PHOTOS || pickFor == PICK_ALBUM)) {
                pickPhotoSource();
            } else if (screen == PICKER && pickFor <= PICK_SLEEP) {
                pickPower();
            } else if (screen == PICKER && pickFor == PICK_LANGUAGE) {
                Prefs.setLanguage(languageChoices()[pickScroll + focus]);
                SleepOverlay.update(c);   // the pill speaks it too
                focus = 0;
                pickScroll = 0;
                screen = HOME_SETTINGS;
            } else if (screen == PICKER) {
                int at = pickScroll + focus;
                Prefs.setKeyApp(Prefs.KEYS[pickFor - 1], appPkgs.get(at));
                HomeMode.ensureRemoteService(c, 3_000);
                focus = pickFor - 1;
                screen = REMOTE_KEYS;
            } else if (screen == SHELF_EDIT) {
                toggleShelfApp();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == WATCH_APPS) {
                toggleWatchApp();
                invalidate();
                return;
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == WATCH_ROW) {
                if (watchLocked()) return;
                openWatchApps();
            } else if (screen == REMOTE_KEYS) {
                openPicker(focus + 1);
            } else if (screen == HOME_SETTINGS && pickScroll + focus == 0) {
                openPicker(PICK_LANGUAGE);
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == CITY_ROW) {
                askCity();
                return;
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == PHOTOS_ROW && ImmichPhotos.configured(getContext())) {
                openPhotoSources();
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == PHOTOS_ROW) {
                // My Photos: each one, its place, in the screensaver or not, the home screen's (PhotosActivity); with none
                // yet, its Import photos button
                activity.startActivity(new Intent(activity, PhotosActivity.class));
                return;
            } else if (screen == HOME_SETTINGS && pickScroll + focus == exportRow()) {
                exportSettings();
                return;
            } else if (screen == HOME_SETTINGS && pickScroll + focus == importRow()) {
                askImport();
                return;
            } else if (screen == HOME_SETTINGS && pickScroll + focus == notesRow()) {
                openNotes();
            } else if (screen == NOTES) {
                if (Updates.ready(updates, installed)) updateNow();
                return;
            } else if (screen == HOME_SETTINGS && (pickScroll + focus == keyRow() || pickScroll + focus == watchmodeRow())) {
                openKeyScreen(pickScroll + focus == watchmodeRow());
            } else if (screen == TMDB_KEY) {
                activateKey();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == PICKS_ROW) {
                countServicesOff();
                screen = PICKS;
                pickScroll = 0;   // this list is short: it draws from row 0
                focus = 0;
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == QUOTES_ROW) {
                screen = QUOTES;
                pickScroll = 0;   // a short list: it draws from row 0
                focus = 0;
            } else if (screen == QUOTES) {
                adjust(1);
                invalidate();
                return;
            } else if (screen == PICKS && focus == 1) {
                services.clear();
                services.addAll(Recs.installedServices(c));
                screen = PICK_FROM;
                pickScroll = 0;
                focus = 0;
            } else if (screen == PICK_FROM) {
                toggleService();
                invalidate();
                return;
            } else if (screen == POWER) {
                activatePower();
            } else if (screen == PICKS && focus == traktRow()) {
                traktOk();
                invalidate();
                return;
            } else if (screen == PICKS) {
                adjust(1);
                invalidate();
                return;
            } else if (screen == HOME_SETTINGS) {
                adjust(1);
                invalidate();
                return;
            } else if (focus == 0) {
                if (busy()) return;
                screen = HOME_CHOICE;
                focus = freeActive() ? 0 : 1;
                homeTaken = freeActive() && HomeMode.homeIsTheirs(getContext());
            } else if (focus == 1) {
                pause();
                activity.showPreview();
            } else if (focus == 2) {
                screen = HOME_SETTINGS;
                focus = 0;
                pickScroll = 0;
                watchApps = null;
                scanWatchApps();
            } else if (focus == 3) {
                openShelfEditor(false);
            } else if (focus == 4) {
                openShelfEditor(true);
            } else if (focus == 5) {
                openInputsEditor();
            } else if (focus == 6) {
                HomeMode.ensureRemoteService(c, 0);   // the buttons work from inside other apps through this service
                loadApps();
                screen = REMOTE_KEYS;
                focus = 0;
            } else if (focus == 7) {
                pickScroll = 0;
                screen = POWER;
                focus = 0;
            } else if (focus == MAIN_UPDATES) {
                openUpdates();   // Free My TV's own update, then the apps from GitHub
            } else {
                // As the drawer's TV Settings: where nothing answers the standard request (an HY300 Pro+ in Free My TV
                // mode, #379), Android TV's own settings, and never a crash.
                HomeApps.open(activity, HomeApps.tvSettings(), null);
            }
            for (Spring s : pop) s.snap(0);
            invalidate();
            spoken.focusMoved();
        }
    }
}
