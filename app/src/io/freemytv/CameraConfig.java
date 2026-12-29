package io.freemytv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Multi-camera CCTV configuration and global preferences, stored in a private SharedPreferences file ("cctv") so
 * credentials stay out of unencrypted Backup exports. Seeds automatically from config.properties (cctv_url, cctv_name,
 * cctv_sub_url, cctv_snapshot_url) until the user edits cameras on the TV.
 */
final class CameraConfig {
    static final int MAX_CAMERAS = 8;

    static final String PLAYER_POPUP = "popup";
    static final String PLAYER_FULLSCREEN = "fullscreen";
    static final String PLAYER_VLC = "vlc";
    static final String PLAYER_SYSTEM = "system";
    static final String[] PLAYERS = {PLAYER_POPUP, PLAYER_FULLSCREEN, PLAYER_VLC, PLAYER_SYSTEM};

    static final String SHELF_SINGLE = "single";
    static final String SHELF_ALL = "all";
    static final String SHELF_OFF = "off";
    static final String[] SHELF_MODES = {SHELF_SINGLE, SHELF_ALL, SHELF_OFF};

    static final int[] REFRESH_OPTIONS = {0, 30, 60, 120, 300, 900};        // seconds; 0 = manual
    static final int[] AUTO_CLOSE_OPTIONS = {60, 300, 600, 1800, 0};        // seconds; 0 = never
    static final int[] ROTATIONS = {0, 90, 180, 270};

    /** Bumped whenever cameras or CCTV settings change so screens redraw and thumbnails reset. */
    static volatile int version;

    static final class Camera {
        String id;
        String name;
        String url;          // Main RTSP stream URL (required)
        String subUrl;       // Optional RTSP sub-stream URL for thumbnails (empty = auto-detect)
        String snapshotUrl;  // Optional HTTP(S) JPEG snapshot URL (fastest tile preview)
        boolean enabled = true;
        String player = "";  // "" = use global default; else one of PLAYERS
        int rotate;          // 0, 90, 180, 270
        int refreshSec;      // 0 = use global default; >0 = override in seconds

        Camera(String id, String name, String url) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.subUrl = "";
            this.snapshotUrl = "";
        }

        Camera copy() {
            Camera c = new Camera(id, name, url);
            c.subUrl = subUrl;
            c.snapshotUrl = snapshotUrl;
            c.enabled = enabled;
            c.player = player;
            c.rotate = rotate;
            c.refreshSec = refreshSec;
            return c;
        }

        /** The effective sub-stream URL for thumbnail grabs (explicit override, else vendor auto-detect). */
        String effectiveSubUrl() {
            String s = subUrl == null ? "" : subUrl.trim();
            return s.isEmpty() ? RtspClient.guessSubStream(url) : s;
        }

        /** The effective viewer mode for this camera (per-camera override, else global default). */
        String effectivePlayer(Context ctx) {
            String p = player == null ? "" : player.trim();
            return isValidPlayer(p) ? p : defaultPlayer(ctx);
        }

        /** Safe display string with no credentials. */
        String maskedHost() {
            String h = RtspClient.displayHost(url);
            return h.isEmpty() ? RtspClient.maskUrl(url) : h;
        }

        String displayName() {
            String n = name == null ? "" : name.trim();
            return n.isEmpty() ? Ui.tr("Camera") : n;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name == null ? "" : name.trim());
            o.put("url", url == null ? "" : url.trim());
            o.put("subUrl", subUrl == null ? "" : subUrl.trim());
            o.put("snapshotUrl", snapshotUrl == null ? "" : snapshotUrl.trim());
            o.put("enabled", enabled);
            o.put("player", player == null ? "" : player);
            o.put("rotate", normalizeRotation(rotate));
            o.put("refreshSec", Math.max(0, refreshSec));
            return o;
        }

        static Camera fromJson(JSONObject o) {
            String id = o.optString("id", "").trim();
            String url = o.optString("url", "").trim();
            if (id.isEmpty() || url.isEmpty()) return null;
            Camera c = new Camera(id, o.optString("name", "CCTV").trim(), url);
            c.subUrl = o.optString("subUrl", "").trim();
            c.snapshotUrl = o.optString("snapshotUrl", "").trim();
            c.enabled = o.optBoolean("enabled", true);
            String p = o.optString("player", "");
            c.player = isValidPlayer(p) ? p : "";
            c.rotate = normalizeRotation(o.optInt("rotate", 0));
            c.refreshSec = Math.max(0, o.optInt("refreshSec", 0));
            return c;
        }
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("cctv", Context.MODE_PRIVATE);
    }

    static String newId() {
        byte[] b = new byte[4];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder(8);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        return sb.toString();
    }

    static boolean isValidPlayer(String p) {
        for (String v : PLAYERS) if (v.equals(p)) return true;
        return false;
    }

    static int normalizeRotation(int deg) {
        int d = ((deg % 360) + 360) % 360;
        if (d == 90 || d == 180 || d == 270) return d;
        return 0;
    }

    static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (!s.contains("://")) s = "rtsp://" + s;
        return s;
    }

    static boolean isValidStreamUrl(String raw) {
        if (raw == null) return false;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        return s.startsWith("rtsp://") || s.startsWith("rtsps://");
    }

    static boolean isValidSnapshotUrl(String raw) {
        if (raw == null || raw.trim().isEmpty()) return true;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        return s.startsWith("http://") || s.startsWith("https://");
    }

    // MARK: - Camera list CRUD

    static synchronized List<Camera> list(Context c) {
        SharedPreferences p = sp(c);
        List<Camera> out = new ArrayList<>();
        if (!p.contains("cameras")) {
            // Seed from config.properties on first run
            String cfgUrl = Config.CCTV_URL == null ? "" : Config.CCTV_URL.trim();
            if (!cfgUrl.isEmpty()) {
                Camera seed = new Camera("cfg", Config.CCTV_NAME.isEmpty() ? "CCTV" : Config.CCTV_NAME, normalizeUrl(cfgUrl));
                seed.subUrl = Config.CCTV_SUB_URL == null ? "" : Config.CCTV_SUB_URL.trim();
                seed.snapshotUrl = Config.CCTV_SNAPSHOT_URL == null ? "" : Config.CCTV_SNAPSHOT_URL.trim();
                out.add(seed);
            }
            return out;
        }
        String raw = p.getString("cameras", "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Camera cam = Camera.fromJson(o);
                if (cam != null) out.add(cam);
            }
        } catch (JSONException e) {
            AppLog.w("cctv config parse failed");
        }
        return out;
    }

    /** Only enabled cameras (if master toggle is on). */
    static List<Camera> active(Context c) {
        if (!enabled(c)) return new ArrayList<>();
        List<Camera> out = new ArrayList<>();
        for (Camera cam : list(c)) if (cam.enabled && !cam.url.isEmpty()) out.add(cam);
        return out;
    }

    static Camera find(Context c, String id) {
        if (id == null) return null;
        for (Camera cam : list(c)) if (id.equals(cam.id)) return cam;
        return null;
    }

    static synchronized void saveAll(Context c, List<Camera> cameras) {
        JSONArray arr = new JSONArray();
        int count = 0;
        for (Camera cam : cameras) {
            if (count >= MAX_CAMERAS) break;
            try {
                arr.put(cam.toJson());
                count++;
            } catch (JSONException ignored) {
            }
        }
        sp(c).edit().putString("cameras", arr.toString()).apply();
        version++;
    }

    static synchronized void upsert(Context c, Camera cam) {
        List<Camera> all = list(c);
        boolean found = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(cam.id)) {
                all.set(i, cam.copy());
                found = true;
                break;
            }
        }
        if (!found && all.size() < MAX_CAMERAS) all.add(cam.copy());
        saveAll(c, all);
    }

    static synchronized void delete(Context c, String id) {
        List<Camera> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id.equals(id)) all.remove(i);
        }
        saveAll(c, all);
        CameraThumb.deleteCache(c, id);
    }

    static synchronized void moveToFirst(Context c, String id) {
        List<Camera> all = list(c);
        for (int i = 1; i < all.size(); i++) {
            if (all.get(i).id.equals(id)) {
                Camera cam = all.remove(i);
                all.add(0, cam);
                saveAll(c, all);
                return;
            }
        }
    }

    // MARK: - Global CCTV Settings

    static boolean enabled(Context c) {
        return sp(c).getBoolean("enabled", true);
    }

    static void setEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean("enabled", on).apply();
        version++;
    }

    static String shelfMode(Context c) {
        String v = sp(c).getString("shelf_mode", SHELF_SINGLE);
        for (String m : SHELF_MODES) if (m.equals(v)) return v;
        return SHELF_SINGLE;
    }

    static void setShelfMode(Context c, String mode) {
        sp(c).edit().putString("shelf_mode", mode).apply();
        version++;
    }

    static int refreshSec(Context c) {
        return sp(c).getInt("refresh_sec", 300);
    }

    static void setRefreshSec(Context c, int sec) {
        sp(c).edit().putInt("refresh_sec", Math.max(0, sec)).apply();
        version++;
    }

    static int autoCloseSec(Context c) {
        return sp(c).getInt("auto_close_sec", 600);
    }

    static void setAutoCloseSec(Context c, int sec) {
        sp(c).edit().putInt("auto_close_sec", Math.max(0, sec)).apply();
        version++;
    }

    static String defaultPlayer(Context c) {
        String v = sp(c).getString("default_player", PLAYER_POPUP);
        return isValidPlayer(v) ? v : PLAYER_POPUP;
    }

    static void setDefaultPlayer(Context c, String player) {
        sp(c).edit().putString("default_player", isValidPlayer(player) ? player : PLAYER_POPUP).apply();
        version++;
    }

    static boolean showStatusBadge(Context c) {
        return sp(c).getBoolean("status_badge", true);
    }

    static void setShowStatusBadge(Context c, boolean on) {
        sp(c).edit().putBoolean("status_badge", on).apply();
        version++;
    }

    static boolean showNameOnTile(Context c) {
        return sp(c).getBoolean("tile_name", true);
    }

    static void setShowNameOnTile(Context c, boolean on) {
        sp(c).edit().putBoolean("tile_name", on).apply();
        version++;
    }

    // MARK: - Human labels for Settings

    static String playerLabel(String player) {
        if (PLAYER_FULLSCREEN.equals(player)) return Ui.tr("Fullscreen");
        if (PLAYER_VLC.equals(player)) return "VLC";
        if (PLAYER_SYSTEM.equals(player)) return Ui.tr("System player");
        return Ui.tr("Live popup");
    }

    static String shelfModeLabel(String mode) {
        if (SHELF_ALL.equals(mode)) return Ui.tr("All cameras");
        if (SHELF_OFF.equals(mode)) return Ui.tr("Hidden");
        return Ui.tr("Single tile");
    }

    static String refreshLabel(int sec) {
        if (sec <= 0) return Ui.tr("Manual");
        if (sec < 60) return Ui.trf("{n} s", "n", sec);
        return Ui.trf("{n} min", "n", sec / 60);
    }

    static String autoCloseLabel(int sec) {
        if (sec <= 0) return Ui.tr("Never");
        return Ui.trf("{n} min", "n", sec / 60);
    }
}
