package io.freemytv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional local-network TV control dashboard (OFF by default; toggle in Settings -> TV Status / Control page).
 * Binds strictly to the TV's private LAN IPv4 address (KeyPage.lanAddress) on port 8765. Phones pair once with a
 * 4-digit code shown on the TV. Supports remote keys, text typing, TV status, app launching, multi-camera CCTV
 * launching + authenticated thumbnail preview, and care actions.
 */
final class Dashboard {
    static final int PORT = 8765;
    private static final String[] KEYS = {
        "HOME", "BACK", "MENU", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_CENTER",
        "VOLUME_UP", "VOLUME_DOWN", "VOLUME_MUTE", "MEDIA_PLAY_PAUSE", "MEDIA_REWIND", "MEDIA_FAST_FORWARD",
        "POWER", "CHANNEL_UP", "CHANNEL_DOWN", "SLEEP"
    };
    private static final String[][] APPS = {
        {"netflix", "Netflix", "com.netflix.ninja"},
        {"youtube", "YouTube", "com.google.android.youtube.tv"},
        {"prime", "Prime Video", "com.amazon.amazonvideo.livingroom"},
        {"disney", "Disney+", "com.disney.disneyplus"},
        {"appletv", "Apple TV", "com.apple.atve.androidtv.appletv"},
        {"max", "Max", "com.wbd.stream"},
        {"stremio", "Stremio", "com.stremio.one"},
        {"spotify", "Spotify", "com.spotify.tv.android"},
    };

    interface Host {
        void openInputs();
        void openCamera(String cameraId);
    }

    private static Dashboard instance;

    static synchronized void sync(Activity a, Host host) {
        if (!Prefs.dashboard()) {
            stopServer();
            return;
        }
        if (instance == null) instance = new Dashboard(a.getApplicationContext());
        instance.activity = a;
        instance.host = host;
        instance.ensureRunning();
    }

    static synchronized void detach(Activity a) {
        if (instance != null && instance.activity == a) {
            instance.activity = null;
            instance.host = null;
        }
    }

    static synchronized void stopServer() {
        if (instance != null) {
            instance.shutdown();
            instance = null;
        }
    }

    static String address(Context c) {
        InetAddress lan = KeyPage.lanAddress(c);
        return lan == null ? "" : "http://" + lan.getHostAddress() + ":" + PORT;
    }

    static String code(Context c) {
        SharedPreferences sp = c.getApplicationContext().getSharedPreferences("dashboard", Context.MODE_PRIVATE);
        String code = sp.getString("code", "");
        if (code.length() != 4) {
            code = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
            sp.edit().putString("code", code).apply();
        }
        return code;
    }

    static String resetPairing(Context c) {
        SharedPreferences sp = c.getApplicationContext().getSharedPreferences("dashboard", Context.MODE_PRIVATE);
        String next = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
        sp.edit().putString("code", next).remove("tokens").apply();
        return next;
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private volatile Activity activity;
    private volatile Host host;
    private volatile ServerSocket server;
    private volatile boolean stopped;
    private String frontLabel = "";
    private long frontAt;
    private long sleepAt;
    private final Runnable sleepTask;

    private Dashboard(Context c) {
        context = c;
        prefs = c.getSharedPreferences("dashboard", Context.MODE_PRIVATE);
        sleepTask = () -> TvStatus.adbShell(context, "input keyevent KEYCODE_SLEEP");
    }

    private synchronized void ensureRunning() {
        if (server != null && !server.isClosed()) return;
        stopped = false;
        Thread t = new Thread(this::serve, "dashboard");
        t.setDaemon(true);
        t.start();
    }

    private synchronized void shutdown() {
        stopped = true;
        main.removeCallbacks(sleepTask);
        if (server != null) {
            try { server.close(); } catch (IOException ignored) {}
            server = null;
        }
    }

    private void serve() {
        InetAddress lan = KeyPage.lanAddress(context);
        if (lan == null) return;
        try (ServerSocket ss = new ServerSocket(PORT, 8, lan)) {
            ss.setReuseAddress(true);
            server = ss;
            AppLog.w("dashboard listening on " + lan.getHostAddress() + ":" + PORT);
            while (!stopped) {
                Socket s = ss.accept();
                io.execute(() -> handle(s));
            }
        } catch (IOException e) {
            if (!stopped) AppLog.w("dashboard: " + e.getMessage());
        }
    }

    private void handle(Socket s) {
        try (Socket socket = s) {
            socket.setSoTimeout(5000);
            BufferedReader r = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String request = r.readLine();
            if (request == null) return;
            String[] parts = request.split(" ");
            if (parts.length < 2) return;
            String method = parts[0], path = parts[1], query = "";
            int q = path.indexOf('?');
            if (q >= 0) {
                query = path.substring(q + 1);
                path = path.substring(0, q);
            }
            int length = 0;
            String token = "";
            String line;
            while ((line = r.readLine()) != null && !line.isEmpty()) {
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.startsWith("content-length:")) {
                    try { length = Math.max(0, Math.min(4096, Integer.parseInt(line.substring(15).trim()))); }
                    catch (NumberFormatException ignored) {}
                }
                if (lower.startsWith("x-token:")) token = line.substring(8).trim();
            }
            char[] body = new char[length];
            int read = 0;
            while (read < body.length) {
                int n = r.read(body, read, body.length - read);
                if (n < 0) break;
                read += n;
            }
            String content = new String(body, 0, read);
            OutputStream out = socket.getOutputStream();
            if (path.equals("/") || path.equals("/index.html")) {
                send(out, 200, "text/html; charset=utf-8", page().getBytes(StandardCharsets.UTF_8));
            } else if (path.startsWith("/api/")) {
                api(out, method, path.substring(5), query, content, token);
            } else {
                send(out, 404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            if (!stopped) AppLog.w("dashboard req: " + e.getMessage());
        }
    }

    private static void send(OutputStream out, int status, String type, byte[] data) throws IOException {
        String reason = status == 200 ? "OK" : status == 401 ? "Unauthorized" : status == 404 ? "Not Found" : "Error";
        String head = "HTTP/1.1 " + status + " " + reason
                + "\r\nContent-Type: " + type + "\r\nContent-Length: " + data.length
                + "\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(data);
        out.flush();
    }

    private static String param(String query, String name) {
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String k = eq < 0 ? pair : pair.substring(0, eq);
            if (!k.equals(name)) continue;
            try { return URLDecoder.decode(eq < 0 ? "" : pair.substring(eq + 1), "UTF-8"); }
            catch (IOException e) { return ""; }
        }
        return "";
    }

    private boolean validToken(String token) {
        if (token == null || token.isEmpty()) return false;
        Set<String> tokens = prefs.getStringSet("tokens", Collections.<String>emptySet());
        return tokens.contains(token);
    }

    private void api(OutputStream out, String method, String what, String query, String body, String token) throws IOException {
        JSONObject reply = new JSONObject();
        try {
            if (what.equals("pair")) {
                if (!param(query, "code").equals(code(context))) {
                    SystemClock.sleep(1000);
                    send(out, 401, "application/json", reply.put("error", "wrong code").toString().getBytes(StandardCharsets.UTF_8));
                    return;
                }
                byte[] bytes = new byte[18];
                new SecureRandom().nextBytes(bytes);
                String t = Base64.encodeToString(bytes, Base64.NO_WRAP | Base64.URL_SAFE);
                Set<String> tokens = new HashSet<>(prefs.getStringSet("tokens", Collections.<String>emptySet()));
                tokens.add(t);
                prefs.edit().putStringSet("tokens", tokens).apply();
                send(out, 200, "application/json", reply.put("token", t).toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (what.equals("camera/still")) {
                String tok = token.isEmpty() ? param(query, "token") : token;
                if (!validToken(tok)) {
                    send(out, 401, "application/json", reply.put("error", "pair first").toString().getBytes(StandardCharsets.UTF_8));
                    return;
                }
                File f = CameraThumb.cacheFile(context, param(query, "id"));
                if (!f.exists() || f.length() <= 0 || f.length() > 2 * 1024 * 1024) {
                    send(out, 404, "text/plain", "no still".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                byte[] jpg = new byte[(int) f.length()];
                try (FileInputStream fis = new FileInputStream(f)) {
                    int off = 0, n;
                    while (off < jpg.length && (n = fis.read(jpg, off, jpg.length - off)) >= 0) off += n;
                }
                send(out, 200, "image/jpeg", jpg);
                return;
            }
            if (!validToken(token)) {
                send(out, 401, "application/json", reply.put("error", "pair first").toString().getBytes(StandardCharsets.UTF_8));
                return;
            }
            switch (what) {
                case "status":
                    send(out, 200, "application/json", statusJson().toString().getBytes(StandardCharsets.UTF_8));
                    return;
                case "key": {
                    String key = param(query, "code");
                    if (!Arrays.asList(KEYS).contains(key)) throw new IOException("unknown key");
                    TvStatus.adbShell(context, "input keyevent KEYCODE_" + key);
                    break;
                }
                case "text": {
                    String text = body.trim();
                    if (text.isEmpty() || text.length() > 200) throw new IOException("no text");
                    TvStatus.adbShell(context, "input text " + shellText(text));
                    break;
                }
                case "open": {
                    String id = param(query, "id");
                    if (!open(id)) throw new IOException("cannot open");
                    reply.put("opened", id);
                    break;
                }
                case "care": {
                    String action = param(query, "what");
                    care(action, reply);
                    break;
                }
                default:
                    send(out, 404, "application/json", reply.put("error", "unknown").toString().getBytes(StandardCharsets.UTF_8));
                    return;
            }
            send(out, 200, "application/json", reply.put("ok", true).toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            try {
                send(out, 500, "application/json",
                        new JSONObject().put("error", e.getMessage() == null ? "error" : e.getMessage()).toString().getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
        }
    }

    private static String shellText(String text) {
        StringBuilder s = new StringBuilder("'");
        for (char ch : text.toCharArray()) {
            if (ch == ' ') s.append("%s");
            else if (Character.isLetterOrDigit(ch) && ch < 128) s.append(ch);
            else if (".,-_@!?:#+=".indexOf(ch) >= 0) s.append(ch);
        }
        return s.append("'").toString();
    }

    private JSONObject statusJson() throws Exception {
        TvStatus.sampleCpu(context);
        TvStatus.Stats st = TvStatus.read(context);
        JSONObject o = new JSONObject();
        o.put("memTotal", st.memTotal).put("memUsed", st.memUsed).put("memOurs", st.memOurs);
        o.put("diskTotal", st.diskTotal).put("diskFree", st.diskFree);
        o.put("uptime", st.uptime).put("cpu", st.cpuPercent);
        o.put("signal", TvStatus.signalLabel(st));
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        o.put("on", pm == null || pm.isInteractive());
        String brand = Build.BRAND == null || Build.BRAND.isEmpty() ? "" : Build.BRAND.substring(0, 1).toUpperCase(Locale.ROOT) + Build.BRAND.substring(1);
        o.put("model", (brand + " " + Build.MODEL).trim());
        o.put("android", Build.VERSION.RELEASE);
        o.put("front", frontApp());
        o.put("sleepAt", sleepAt);

        JSONArray apps = new JSONArray();
        PackageManager pm2 = context.getPackageManager();
        Set<String> seen = new HashSet<>();
        for (String[] a : APPS) {
            if (HomeApps.launchIntent(pm2, a[2]) != null && seen.add(a[2])) {
                apps.put(new JSONObject().put("id", a[0]).put("label", a[1]));
            }
        }
        for (HomeApps.Item it : HomeApps.shelf(context, false)) {
            if (it.kind == HomeApps.APP && it.pkg != null && seen.add(it.pkg)) {
                apps.put(new JSONObject().put("id", "pkg:" + it.pkg).put("label", it.label));
            }
        }
        if (HomeApps.liveTv(context) != null) apps.put(new JSONObject().put("id", "live").put("label", Ui.tr("Live TV")));
        apps.put(new JSONObject().put("id", "inputs").put("label", Ui.tr("Inputs")));
        apps.put(new JSONObject().put("id", "settings").put("label", Ui.tr("TV Settings")));
        o.put("apps", apps);

        JSONArray cams = new JSONArray();
        for (CameraConfig.Camera cam : CameraConfig.active(context)) {
            CameraThumb.Status cst = CameraThumb.statusOf(cam.id);
            cams.put(new JSONObject()
                    .put("id", cam.id)
                    .put("name", cam.displayName())
                    .put("online", cst.online)
                    .put("checked", cst.checked)
                    .put("hasStill", CameraThumb.cacheFile(context, cam.id).exists()));
        }
        o.put("cameras", cams);
        return o;
    }

    private String frontApp() {
        long now = SystemClock.uptimeMillis();
        if (now - frontAt < 5000) return frontLabel;
        frontAt = now;
        try {
            String dump = TvStatus.adbShell(context, "dumpsys activity activities | grep -m1 -E 'ResumedActivity|topResumedActivity'");
            int slash = dump.indexOf('/');
            if (slash > 0) {
                int start = dump.lastIndexOf(' ', slash) + 1;
                String pkg = dump.substring(start, slash);
                frontLabel = pkg.equals(context.getPackageName()) ? "Free My TV"
                        : context.getPackageManager().getApplicationLabel(context.getPackageManager().getApplicationInfo(pkg, 0)).toString();
            }
        } catch (Exception e) {
            frontLabel = "";
        }
        return frontLabel;
    }

    private boolean open(String id) {
        final Activity a = activity;
        final Host h = host;
        if (id.startsWith("cam:")) {
            if (a == null || h == null) return false;
            final String camId = id.substring(4);
            main.post(() -> {
                Intent home = new Intent(a, HomeActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                a.startActivity(home);
                main.postDelayed(() -> h.openCamera(camId), 550);
            });
            return true;
        }
        if (id.equals("inputs")) {
            if (a == null || h == null) return false;
            main.post(() -> {
                Intent home = new Intent(a, HomeActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                a.startActivity(home);
                main.postDelayed(h::openInputs, 550);
            });
            return true;
        }
        Intent intent = null;
        String pkg = null;
        for (String[] app : APPS) if (app[0].equals(id)) pkg = app[2];
        if (id.startsWith("pkg:")) pkg = id.substring(4);
        if (pkg != null) intent = HomeApps.launchIntent(context.getPackageManager(), pkg);
        else if (id.equals("live")) intent = HomeApps.liveTv(context);
        else if (id.equals("settings")) intent = new Intent(Settings.ACTION_SETTINGS);
        if (intent == null) return false;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        final Intent go = intent;
        main.post(() -> {
            try { context.startActivity(go); } catch (RuntimeException ignored) {}
        });
        return true;
    }

    private void care(String action, JSONObject reply) throws Exception {
        switch (action) {
            case "free": {
                int before = TvStatus.runningProcesses(context);
                TvStatus.adbShell(context, "am kill-all");
                SystemClock.sleep(500);
                reply.put("stopped", Math.max(0, before - TvStatus.runningProcesses(context)));
                break;
            }
            case "cache":
                TvStatus.adbShell(context, "pm trim-caches 100G");
                break;
            case "home":
                main.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 300);
                break;
            case "sleep30":
            case "sleep60": {
                long minutes = action.equals("sleep30") ? 30 : 60;
                main.removeCallbacks(sleepTask);
                main.postDelayed(sleepTask, minutes * 60_000L);
                sleepAt = System.currentTimeMillis() + minutes * 60_000L;
                reply.put("sleepAt", sleepAt);
                break;
            }
            case "sleepOff":
                main.removeCallbacks(sleepTask);
                sleepAt = 0;
                break;
            case "reboot":
                TvStatus.adbShell(context, "reboot");
                break;
            default:
                throw new IOException("unknown action");
        }
    }

    private String page() throws IOException {
        StringBuilder s = new StringBuilder();
        try (InputStream in = context.getAssets().open("dashboard/index.html")) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) s.append(new String(buf, 0, n, StandardCharsets.UTF_8));
        }
        return s.toString();
    }
}
