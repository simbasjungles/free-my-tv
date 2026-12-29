package io.freemytv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One-time local HTTP page opened from a QR code in CCTV Settings, so the user can add or edit a camera (including
 * long RTSP URLs with credentials) from their phone instead of typing with the TV remote. Modeled on KeyPage: listens
 * strictly on the TV's private LAN IPv4 address with a random port and path token, closes after saving or 5 minutes,
 * and never logs credentials.
 */
final class CameraPage {
    interface Listener {
        /** Returns null on success, or a human-readable error shown on the phone. */
        String accept(CameraConfig.Camera camera);
        void closed(CameraPage page, boolean expired);
    }

    static final long OPEN_FOR = 5 * 60_000L;
    private static final int MAX_HEAD = 8192, MAX_BODY = 8192, MAX_REQUESTS = 80, MAX_ANSWERING = 4;
    private static final long READ_FOR_NS = 15_000_000_000L;

    final String url;
    private final ServerSocket server;
    private final String path;
    private final CameraConfig.Camera editing;
    private final Listener listener;
    private final AtomicBoolean taken = new AtomicBoolean();
    private final AtomicInteger answering = new AtomicInteger();
    private volatile boolean closed;

    CameraPage(InetAddress lan, CameraConfig.Camera editing, Listener listener) throws IOException {
        this.editing = editing == null ? null : editing.copy();
        this.listener = listener;
        byte[] random = new byte[12];
        new SecureRandom().nextBytes(random);
        path = "/" + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        server = new ServerSocket(0, 4, lan);
        url = "http://" + lan.getHostAddress() + ":" + server.getLocalPort() + path;
        Thread t = new Thread(this::serve, "CameraPage");
        t.setDaemon(true);
        t.start();
    }

    void close() {
        closed = true;
        try { server.close(); } catch (IOException ignored) {}
    }

    private void serve() {
        long until = System.currentTimeMillis() + OPEN_FOR;
        boolean expired = false;
        int requests = 0;
        try {
            while (!closed && !taken.get()) {
                long left = until - System.currentTimeMillis();
                if (left <= 0 || requests >= MAX_REQUESTS) {
                    expired = left <= 0;
                    break;
                }
                server.setSoTimeout((int) Math.min(left, 60_000));
                final Socket s;
                try {
                    s = server.accept();
                } catch (SocketTimeoutException e) {
                    continue;
                }
                requests++;
                if (answering.incrementAndGet() > MAX_ANSWERING) {
                    answering.decrementAndGet();
                    try { s.close(); } catch (IOException ignored) {}
                    continue;
                }
                Thread t = new Thread(() -> answer(s), "CameraPage-req");
                t.setDaemon(true);
                t.start();
            }
        } catch (IOException ignored) {
        } catch (Throwable t) {
            AppLog.w("camera page: " + t.getClass().getSimpleName());
        } finally {
            close();
            try { listener.closed(this, expired); } catch (Throwable ignored) {}
        }
    }

    private void answer(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(3000);
            if (handle(sock.getInputStream(), sock.getOutputStream(), System.nanoTime() + READ_FOR_NS)) close();
        } catch (Throwable ignored) {
        } finally {
            answering.decrementAndGet();
        }
    }

    private boolean handle(InputStream in, OutputStream out, long deadline) throws IOException {
        String head = readHead(in, deadline);
        if (head == null) return false;
        String[] lines = head.split("\r\n");
        if (lines.length == 0) return false;
        String[] req = lines[0].split(" ");
        if (req.length < 2) return false;
        String method = req[0], target = req[1];
        if (!target.equals(path)) {
            respond(out, "404 Not Found", "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
            return false;
        }
        if (method.equals("GET")) {
            respond(out, "200 OK", "text/html; charset=utf-8", formHtml("").getBytes(StandardCharsets.UTF_8));
            return false;
        }
        if (!method.equals("POST")) {
            respond(out, "405 Method Not Allowed", "text/plain; charset=utf-8", "Method not allowed".getBytes(StandardCharsets.UTF_8));
            return false;
        }
        int contentLen = 0;
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i].toLowerCase(Locale.ROOT);
            if (l.startsWith("content-length:")) {
                try { contentLen = Integer.parseInt(lines[i].substring(15).trim()); } catch (NumberFormatException ignored) {}
            }
        }
        if (contentLen <= 0 || contentLen > MAX_BODY) {
            respond(out, "400 Bad Request", "text/html; charset=utf-8", formHtml("Invalid submission.").getBytes(StandardCharsets.UTF_8));
            return false;
        }
        byte[] body = readBody(in, contentLen, deadline);
        if (body == null) return false;
        Map<String, String> fields = parseForm(new String(body, StandardCharsets.UTF_8));
        String name = trim(fields.get("name"));
        String mainUrl = CameraConfig.normalizeUrl(trim(fields.get("url")));
        String subUrl = trim(fields.get("subUrl"));
        if (!subUrl.isEmpty()) subUrl = CameraConfig.normalizeUrl(subUrl);
        String snapshotUrl = trim(fields.get("snapshotUrl"));
        String player = trim(fields.get("player"));
        int rotate = 0;
        try { rotate = CameraConfig.normalizeRotation(Integer.parseInt(trim(fields.get("rotate")))); } catch (NumberFormatException ignored) {}

        if (mainUrl.isEmpty() || !CameraConfig.isValidStreamUrl(mainUrl)) {
            respond(out, "400 Bad Request", "text/html; charset=utf-8",
                    formHtml("Main URL must start with rtsp:// or rtsps://").getBytes(StandardCharsets.UTF_8));
            return false;
        }
        if (!subUrl.isEmpty() && !CameraConfig.isValidStreamUrl(subUrl)) {
            respond(out, "400 Bad Request", "text/html; charset=utf-8",
                    formHtml("Sub-stream URL must start with rtsp:// or rtsps://").getBytes(StandardCharsets.UTF_8));
            return false;
        }
        if (!CameraConfig.isValidSnapshotUrl(snapshotUrl)) {
            respond(out, "400 Bad Request", "text/html; charset=utf-8",
                    formHtml("Snapshot URL must start with http:// or https://").getBytes(StandardCharsets.UTF_8));
            return false;
        }
        if (!taken.compareAndSet(false, true)) {
            respond(out, "409 Conflict", "text/html; charset=utf-8", doneHtml(true).getBytes(StandardCharsets.UTF_8));
            return false;
        }
        CameraConfig.Camera cam = editing != null ? editing.copy() : new CameraConfig.Camera(CameraConfig.newId(), name, mainUrl);
        cam.name = name.isEmpty() ? "Camera" : name;
        cam.url = mainUrl;
        cam.subUrl = subUrl;
        cam.snapshotUrl = snapshotUrl;
        cam.rotate = rotate;
        cam.player = CameraConfig.isValidPlayer(player) ? player : "";
        cam.enabled = true;

        String err = listener.accept(cam);
        if (err != null) {
            taken.set(false);
            respond(out, "400 Bad Request", "text/html; charset=utf-8", formHtml(err).getBytes(StandardCharsets.UTF_8));
            return false;
        }
        respond(out, "200 OK", "text/html; charset=utf-8", doneHtml(false).getBytes(StandardCharsets.UTF_8));
        return true;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static Map<String, String> parseForm(String raw) {
        Map<String, String> map = new HashMap<>();
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            try {
                String k = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                map.put(k, v);
            } catch (IOException ignored) {}
        }
        return map;
    }

    private static String readHead(InputStream in, long deadline) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int match = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        while (buf.size() < MAX_HEAD && System.nanoTime() < deadline) {
            int b = in.read();
            if (b < 0) return null;
            buf.write(b);
            match = (b == end[match]) ? match + 1 : (b == '\r' ? 1 : 0);
            if (match == 4) return buf.toString("UTF-8");
        }
        return null;
    }

    private static byte[] readBody(InputStream in, int len, long deadline) throws IOException {
        byte[] data = new byte[len];
        int at = 0;
        while (at < len && System.nanoTime() < deadline) {
            int n = in.read(data, at, len - at);
            if (n < 0) return null;
            at += n;
        }
        return at == len ? data : null;
    }

    private static void respond(OutputStream out, String status, String type, byte[] body) throws IOException {
        String head = "HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private String formHtml(String error) {
        String title = editing == null ? Ui.tr("Add CCTV Camera") : Ui.tr("Edit CCTV Camera");
        String curName = editing == null ? "" : editing.name;
        String curSub = editing == null ? "" : editing.subUrl;
        String curSnap = editing == null ? "" : editing.snapshotUrl;
        String curPlayer = editing == null ? "" : editing.player;
        int curRot = editing == null ? 0 : editing.rotate;
        // Never pre-fill password into plain HTTP HTML; show masked placeholder when editing
        String urlNote = editing == null ? "" : "Current: " + RtspClient.maskUrl(editing.url);

        StringBuilder b = new StringBuilder();
        b.append("<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>")
                .append("<title>").append(esc(title)).append("</title>")
                .append("<style>")
                .append("body{font-family:-apple-system,system-ui,sans-serif;background:#0e1116;color:#f5f5f7;margin:0;padding:24px}")
                .append(".card{max-width:460px;margin:0 auto;background:#191d26;border:1px solid rgba(255,255,255,.1);border-radius:18px;padding:24px}")
                .append("h1{font-size:22px;margin:0 0 8px}p{font-size:14px;color:#a0a8b8;margin:0 0 18px;line-height:1.45}")
                .append("label{display:block;font-size:13px;color:#c8cfdd;margin:14px 0 6px;font-weight:600}")
                .append("input,select{width:100%;box-sizing:border-box;padding:12px 14px;border-radius:10px;border:1px solid #303746;background:#0f131a;color:#fff;font-size:15px}")
                .append(".err{background:#471c1e;color:#ffb4b4;padding:10px 12px;border-radius:10px;font-size:14px;margin-bottom:14px}")
                .append(".note{font-size:12px;color:#7f8899;margin-top:4px;word-break:break-all}")
                .append("button{width:100%;margin-top:20px;padding:13px;border:0;border-radius:12px;background:#fff;color:#111;font-size:16px;font-weight:700}")
                .append("</style></head><body><div class=card>")
                .append("<h1>").append(esc(title)).append("</h1>")
                .append("<p>Sent straight to your TV over your home Wi-Fi. Credentials stay on the TV only.</p>");
        if (error != null && !error.isEmpty()) b.append("<div class=err>").append(esc(error)).append("</div>");
        b.append("<form method=POST action='").append(esc(path)).append("'>")
                .append("<label>Camera name</label>")
                .append("<input name=name placeholder='Front Door' maxlength=40 value='").append(esc(curName)).append("'>")
                .append("<label>Main RTSP stream URL *</label>")
                .append("<input name=url type=url required placeholder='rtsp://admin:password@192.168.1.20:554/stream0'>");
        if (!urlNote.isEmpty()) b.append("<div class=note>").append(esc(urlNote)).append("</div>");
        b.append("<label>Sub-stream URL (optional, lighter tile still)</label>")
                .append("<input name=subUrl type=url placeholder='Auto-detected if blank' value='").append(esc(curSub)).append("'>")
                .append("<div class=note>Supports auto-detect for Eyesec, Hikvision, Dahua, Reolink, and Tapo.</div>")
                .append("<label>HTTP Snapshot URL (optional, fastest preview)</label>")
                .append("<input name=snapshotUrl type=url placeholder='http://192.168.1.20/snap.jpg' value='").append(esc(curSnap)).append("'>")
                .append("<label>Default viewer</label><select name=player>")
                .append(opt("", "Use global default", curPlayer))
                .append(opt(CameraConfig.PLAYER_POPUP, "Live popup", curPlayer))
                .append(opt(CameraConfig.PLAYER_FULLSCREEN, "Fullscreen", curPlayer))
                .append(opt(CameraConfig.PLAYER_VLC, "VLC", curPlayer))
                .append(opt(CameraConfig.PLAYER_SYSTEM, "System player", curPlayer))
                .append("</select>")
                .append("<label>Rotation</label><select name=rotate>")
                .append(opt("0", "0°", String.valueOf(curRot)))
                .append(opt("90", "90°", String.valueOf(curRot)))
                .append(opt("180", "180°", String.valueOf(curRot)))
                .append(opt("270", "270°", String.valueOf(curRot)))
                .append("</select>")
                .append("<button type=submit>Save to TV</button></form></div></body></html>");
        return b.toString();
    }

    private static String opt(String val, String label, String cur) {
        return "<option value='" + esc(val) + "'" + (val.equals(cur) ? " selected" : "") + ">" + esc(label) + "</option>";
    }

    private static String doneHtml(boolean already) {
        return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>body{font-family:-apple-system,system-ui,sans-serif;background:#0e1116;color:#f5f5f7;padding:48px 24px;text-align:center}"
                + "h1{font-size:24px}p{color:#a0a8b8}</style></head><body><h1>"
                + (already ? "Already saved" : "Saved to your TV")
                + "</h1><p>You can close this tab now.</p></body></html>";
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
