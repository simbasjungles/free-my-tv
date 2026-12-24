package io.freemytv;

import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java RTSP 1.0 + RTP (TCP interleaved) client for CCTV cameras, plus an optional HTTP/HTTPS JPEG snapshot
 * fetcher. Supports Basic and Digest (MD5, optional qop=auth) authentication, H.264 (AVC) and H.265 (HEVC),
 * STAP-A/AP aggregation, FU-A/FU fragmentation, SPS/PPS/VPS extraction (SDP and in-band), keep-alive OPTIONS,
 * and TEARDOWN. Credentials are never logged or leaked in exception messages.
 */
final class RtspClient {
    static final class Frame {
        final String mime;    // "video/avc" or "video/hevc"
        final byte[] data;    // Annex B parameter sets + key frame

        Frame(String mime, byte[] data) {
            this.mime = mime;
            this.data = data;
        }
    }

    static final class ProbeResult {
        boolean ok;
        String codec = "";       // "H.264" or "H.265"
        String authType = "None";// "None", "Basic", "Digest"
        String resolution = "";  // e.g. "1920x1080" if SDP includes cliprect/framesize
        long latencyMs;
        int keyFrameBytes;
        String error = "";
    }

    interface Sink {
        /** Called for each Annex B access unit (key frames carry parameter sets). Return false to stop. */
        boolean frame(byte[] data, long timestamp90k, boolean key) throws Exception;
    }

    private static final byte[] START = {0, 0, 0, 1};
    private static final int DEFAULT_CONNECT_MS = 4500;
    private static final int DEFAULT_READ_MS = 6000;
    private static final int MAX_SNAPSHOT_BYTES = 4 * 1024 * 1024;
    private static final int MAX_NAL_BYTES = 4 * 1024 * 1024;
    private static final int MAX_RTP_PACKET = 128 * 1024;

    private final String url, user, password, host;
    private final int port;
    private volatile Socket socket;
    private volatile boolean cancelled;
    private DataInputStream in;
    private OutputStream out;
    private int cseq;
    private String session, authHeader, authType = "None";
    private boolean hevc;
    private String base;
    private String sdpResolution = "";
    private List<byte[]> sdpParams = new ArrayList<>();
    private ByteArrayOutputStream fu;

    RtspClient(String rtspUrl) {
        Uri u = Uri.parse(rtspUrl == null ? "" : rtspUrl.trim());
        String h = u.getHost();
        host = h == null ? "" : h;
        port = u.getPort() > 0 ? u.getPort() : 554;
        String info = u.getUserInfo() == null ? "" : u.getUserInfo();
        int colon = info.indexOf(':');
        user = Uri.decode(colon < 0 ? info : info.substring(0, colon));
        password = Uri.decode(colon < 0 ? "" : info.substring(colon + 1));
        String scheme = u.getScheme() == null ? "rtsp" : u.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("rtsp")) scheme = "rtsp";
        String path = u.getEncodedPath();
        if (path == null || path.isEmpty()) path = "/";
        String query = u.getEncodedQuery();
        // Requests omit user:password@ as required by RFC 2326.
        url = scheme + "://" + hostForUrl(host) + ":" + port + path + (query == null || query.isEmpty() ? "" : "?" + query);
    }

    /** Formats host safely for URLs (brackets IPv6 literals). */
    private static String hostForUrl(String h) {
        return h.contains(":") && !h.startsWith("[") ? "[" + h + "]" : h;
    }

    /** Masks credentials in any URL for UI display and logging. */
    static String maskUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        try {
            Uri u = Uri.parse(s);
            String scheme = u.getScheme();
            String h = u.getHost();
            if (scheme == null || h == null || h.isEmpty()) return s.replaceAll("://[^/@]+@", "://***@");
            int p = u.getPort();
            String path = u.getEncodedPath();
            String query = u.getEncodedQuery();
            StringBuilder b = new StringBuilder(scheme).append("://");
            if (u.getUserInfo() != null && !u.getUserInfo().isEmpty()) b.append("***@");
            b.append(hostForUrl(h));
            if (p > 0) b.append(':').append(p);
            if (path != null && !path.isEmpty()) b.append(path);
            if (query != null && !query.isEmpty()) b.append('?').append(query);
            return b.toString();
        } catch (RuntimeException e) {
            return s.replaceAll("://[^/@]+@", "://***@");
        }
    }

    /** Guesses a lighter sub-stream URL for common IP camera vendors, or returns mainUrl unchanged. */
    static String guessSubStream(String mainUrl) {
        if (mainUrl == null || mainUrl.isEmpty()) return "";
        // Eyesec / generic /stream0 -> /stream1
        if (mainUrl.contains("/stream0")) return mainUrl.replace("/stream0", "/stream1");
        // Hikvision: /Streaming/Channels/101 -> /102, 201 -> 202, etc.
        Matcher hik = Pattern.compile("(/Streaming/Channels/\\d+)01\\b").matcher(mainUrl);
        if (hik.find()) return hik.replaceFirst("$102");
        // Dahua / Amcrest: subtype=0 -> subtype=1
        if (mainUrl.contains("subtype=0")) return mainUrl.replace("subtype=0", "subtype=1");
        // Reolink: _main -> _sub
        if (mainUrl.contains("_main")) return mainUrl.replace("_main", "_sub");
        // TP-Link Tapo / Vigi: /stream1 -> /stream2 (only when clearly a Tapo-style path ending in /stream1)
        if (mainUrl.matches("(?i).*/stream1(\\?.*)?$")) return mainUrl.replaceAll("(?i)/stream1(\\?.*)?$", "/stream2$1");
        // Uniview / Axis / ONVIF generic
        if (mainUrl.contains("stream=0")) return mainUrl.replace("stream=0", "stream=1");
        if (mainUrl.contains("/h264/ch1/main/")) return mainUrl.replace("/h264/ch1/main/", "/h264/ch1/sub/");
        if (mainUrl.contains("/live/0/MAIN")) return mainUrl.replace("/live/0/MAIN", "/live/0/SUB");
        if (mainUrl.contains("/ch0_0.h264")) return mainUrl.replace("/ch0_0.h264", "/ch0_1.h264");
        return mainUrl;
    }

    /** Returns just host:port (or host when default port) without credentials. */
    static String displayHost(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        try {
            Uri u = Uri.parse(raw.trim());
            String h = u.getHost();
            if (h == null || h.isEmpty()) return "";
            int p = u.getPort();
            String s = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            boolean defaultPort = p <= 0 || (s.equals("rtsp") && p == 554) || (s.equals("http") && p == 80) || (s.equals("https") && p == 443);
            return defaultPort ? h : h + ":" + p;
        } catch (RuntimeException e) {
            return "";
        }
    }

    void cancel() {
        cancelled = true;
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    String mime() {
        return hevc ? "video/hevc" : "video/avc";
    }

    String codecName() {
        return hevc ? "H.265" : "H.264";
    }

    String authType() {
        return authType;
    }

    String sdpResolution() {
        return sdpResolution;
    }

    private void open(int connectMs, int readMs) throws Exception {
        if (host.isEmpty()) throw new IOException("missing camera host");
        if (cancelled) throw new IOException("cancelled");
        Socket s = new Socket();
        socket = s;
        s.connect(new InetSocketAddress(host, port), connectMs);
        s.setSoTimeout(readMs);
        if (cancelled) {
            s.close();
            throw new IOException("cancelled");
        }
        in = new DataInputStream(s.getInputStream());
        out = s.getOutputStream();

        Map<String, String> h = new HashMap<>();
        String sdp = request("DESCRIBE", url, "Accept: application/sdp\r\n", h);
        base = h.containsKey("content-base") ? stripTrailingSlash(h.get("content-base")) : url;
        String video = videoSection(sdp);
        if (video == null) throw new IOException("no video track in stream");
        hevc = video.matches("(?is).*rtpmap:\\d+\\s+(H265|HEVC)/.*");
        if (!hevc && !video.matches("(?is).*rtpmap:\\d+\\s+H264/.*")) {
            throw new IOException("unsupported codec (expected H.264 or H.265)");
        }
        sdpResolution = parseResolution(video);
        String control = find(video, "a=control:\\s*(\\S+)");
        String track = resolveTrack(base, control);
        sdpParams = sdpParams(video);

        h.clear();
        request("SETUP", track, "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n", h);
        if (h.get("session") != null) session = h.get("session").split(";")[0].trim();
        h.clear();
        request("PLAY", base, "Range: npt=0.000-\r\n", h);
    }

    private static String stripTrailingSlash(String s) {
        return s == null ? "" : s.trim();
    }

    private static String resolveTrack(String baseUrl, String control) {
        if (control == null || control.isEmpty() || control.equals("*")) return baseUrl;
        if (control.startsWith("rtsp://") || control.startsWith("rtsps://")) return control;
        if (control.startsWith("/")) {
            Uri bu = Uri.parse(baseUrl);
            int p = bu.getPort() > 0 ? bu.getPort() : 554;
            return "rtsp://" + hostForUrl(bu.getHost() == null ? "" : bu.getHost()) + ":" + p + control;
        }
        return (baseUrl.endsWith("/") ? baseUrl : baseUrl + "/") + control;
    }

    private static String parseResolution(String sdp) {
        String framesize = find(sdp, "a=framesize:\\d+\\s+(\\d+-\\d+)");
        if (framesize != null) return framesize.replace('-', 'x');
        String clip = find(sdp, "a=cliprect:\\d+,\\d+,(\\d+),(\\d+)");
        if (clip != null) {
            Matcher m = Pattern.compile("a=cliprect:\\d+,\\d+,(\\d+),(\\d+)").matcher(sdp);
            if (m.find()) return m.group(2) + "x" + m.group(1);
        }
        return "";
    }

    private void teardown() {
        try {
            if (!cancelled && out != null) send("TEARDOWN", base == null ? url : base, "");
        } catch (Exception ignored) {
        }
    }

    /** Connects, authenticates, waits for one key frame, and reports full diagnostics. */
    ProbeResult probe(int timeoutMs) {
        ProbeResult res = new ProbeResult();
        long start = System.currentTimeMillis();
        try {
            Frame f = read(timeoutMs);
            res.ok = true;
            res.codec = codecName();
            res.authType = authType;
            res.resolution = sdpResolution;
            res.latencyMs = Math.max(1, System.currentTimeMillis() - start);
            res.keyFrameBytes = f.data.length;
        } catch (Exception e) {
            res.ok = false;
            res.latencyMs = Math.max(1, System.currentTimeMillis() - start);
            res.error = safeError(e);
        }
        return res;
    }

    /** Reads a single Annex B key frame (with parameter sets) for a shelf tile thumbnail. */
    Frame read(int timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        try {
            open(Math.min(timeoutMs, DEFAULT_CONNECT_MS), Math.min(timeoutMs, DEFAULT_READ_MS));
            byte[] frame = keyFrame(sdpParams, deadline);
            teardown();
            return new Frame(mime(), frame);
        } finally {
            cancel();
        }
    }

    /** Streams live Annex B frames starting from the first key frame until sink returns false or cancel() is called. */
    void stream(Sink sink) throws Exception {
        try {
            open(DEFAULT_CONNECT_MS, DEFAULT_READ_MS);
            Map<Integer, byte[]> params = new HashMap<>();
            for (byte[] p : sdpParams) if (p.length > 0) params.put(type(p), p);
            List<byte[]> au = new ArrayList<>();
            long auTs = -1, keepAlive = System.currentTimeMillis() + 25_000;
            boolean auKey = false, started = false;
            while (!cancelled) {
                if (System.currentTimeMillis() > keepAlive) {
                    send("OPTIONS", base, "");
                    keepAlive = System.currentTimeMillis() + 25_000;
                }
                Packet pk = packet();
                if (pk == null) continue;
                if (!au.isEmpty() && pk.ts != auTs) {
                    if (auKey && hasParams(params)) started = true;
                    if (started && !sink.frame(annexB(auKey ? params : null, au), auTs, auKey)) break;
                    au.clear();
                    auKey = false;
                }
                for (byte[] nal : pk.nals) {
                    if (nal.length == 0) continue;
                    int nt = type(nal);
                    if (isParam(nt)) {
                        params.put(nt, nal);
                    } else {
                        au.add(nal);
                        if (isKey(nt)) auKey = true;
                    }
                }
                auTs = pk.ts;
                if (pk.marker && !au.isEmpty()) {
                    if (auKey && hasParams(params)) started = true;
                    if (started && !sink.frame(annexB(auKey ? params : null, au), auTs, auKey)) break;
                    au.clear();
                    auKey = false;
                }
            }
            teardown();
        } finally {
            cancel();
        }
    }

    private boolean hasParams(Map<Integer, byte[]> params) {
        for (int t : hevc ? new int[] {32, 33, 34} : new int[] {7, 8}) {
            if (!params.containsKey(t)) return false;
        }
        return true;
    }

    // MARK: - HTTP/HTTPS JPEG Snapshot

    /**
     * Fetches a JPEG snapshot from an HTTP(S) URL (plain HTTP allowed only for private LAN / local hosts).
     * Supports Basic authentication if credentials are embedded in the URL or inherited from the main camera URL.
     */
    static byte[] fetchSnapshot(String snapshotUrl, String fallbackUser, String fallbackPass, int timeoutMs) throws IOException {
        if (snapshotUrl == null || snapshotUrl.trim().isEmpty()) throw new IOException("empty snapshot url");
        URL target = new URL(snapshotUrl.trim());
        String scheme = target.getProtocol().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) throw new IOException("snapshot must be http or https");
        if (scheme.equals("http") && !isPrivateHost(target.getHost())) {
            throw new IOException("plain http snapshot allowed only on local network");
        }
        String u = fallbackUser == null ? "" : fallbackUser;
        String p = fallbackPass == null ? "" : fallbackPass;
        String info = target.getUserInfo();
        if (info != null && !info.isEmpty()) {
            int colon = info.indexOf(':');
            u = Uri.decode(colon < 0 ? info : info.substring(0, colon));
            p = Uri.decode(colon < 0 ? "" : info.substring(colon + 1));
        }
        HttpURLConnection conn = null;
        try {
            URL clean = new URL(target.getProtocol(), target.getHost(), target.getPort(), target.getFile());
            conn = (HttpURLConnection) clean.openConnection();
            conn.setConnectTimeout(Math.min(timeoutMs, 5000));
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Accept", "image/jpeg,image/*;q=0.8");
            if (!u.isEmpty() || !p.isEmpty()) {
                String basic = Base64.encodeToString((u + ":" + p).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                conn.setRequestProperty("Authorization", "Basic " + basic);
            }
            int code = conn.getResponseCode();
            if (code == 401 && (!u.isEmpty() || !p.isEmpty())) {
                String challenge = conn.getHeaderField("WWW-Authenticate");
                conn.disconnect();
                if (challenge != null && challenge.toLowerCase(Locale.ROOT).startsWith("digest")) {
                    conn = (HttpURLConnection) clean.openConnection();
                    conn.setConnectTimeout(Math.min(timeoutMs, 5000));
                    conn.setReadTimeout(timeoutMs);
                    conn.setInstanceFollowRedirects(false);
                    conn.setRequestProperty("Accept", "image/jpeg,image/*;q=0.8");
                    conn.setRequestProperty("Authorization", buildDigest(challenge, u, p, "GET", target.getFile(), 1));
                    code = conn.getResponseCode();
                } else {
                    throw new IOException("snapshot auth rejected (401)");
                }
            }
            if (code != 200) throw new IOException("snapshot HTTP " + code);
            try (InputStream is = conn.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) >= 0) {
                    if (bos.size() + n > MAX_SNAPSHOT_BYTES) throw new IOException("snapshot too large");
                    bos.write(buf, 0, n);
                }
                if (bos.size() < 64) throw new IOException("snapshot empty");
                return bos.toByteArray();
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** True for private RFC1918 IPv4 addresses and .local / .lan / .home.arpa / bare hostnames. */
    static boolean isPrivateHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        Matcher ip = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matcher(h);
        if (ip.matches()) {
            int a = Integer.parseInt(ip.group(1)), b = Integer.parseInt(ip.group(2));
            return a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168);
        }
        return h.matches("^[a-z0-9-]+$") || h.matches("^[a-z0-9.-]+\\.(local|lan|home\\.arpa)$");
    }

    /** Extracts {user, password} from a camera URL without logging them. */
    static String[] credentials(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return new String[] {"", ""};
        try {
            Uri u = Uri.parse(rawUrl.trim());
            String info = u.getUserInfo();
            if (info == null || info.isEmpty()) return new String[] {"", ""};
            int colon = info.indexOf(':');
            return new String[] {
                Uri.decode(colon < 0 ? info : info.substring(0, colon)),
                Uri.decode(colon < 0 ? "" : info.substring(colon + 1))
            };
        } catch (RuntimeException e) {
            return new String[] {"", ""};
        }
    }

    static String safeError(Throwable e) {
        if (e == null) return "error";
        String m = e.getMessage();
        if (m == null || m.isEmpty()) return e.getClass().getSimpleName();
        return m.replaceAll("://[^/@\\s]+@", "://***@");
    }

    // MARK: - RTSP Requests

    private String request(String method, String target, String extra, Map<String, String> headers) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            send(method, target, extra);
            int status = readResponse(headers);
            String body = headers.remove("\u0000body");
            if (status == 401 && attempt == 0 && headers.containsKey("www-authenticate")) {
                authHeader = headers.get("www-authenticate");
                authType = authHeader.toLowerCase(Locale.ROOT).startsWith("digest") ? "Digest" : "Basic";
                headers.clear();
                continue;
            }
            if (status != 200) {
                if (status == 401) throw new IOException("login refused (401)");
                if (status == 404) throw new IOException("stream path not found (404)");
                throw new IOException(method + " failed (" + status + ")");
            }
            return body == null ? "" : body;
        }
        throw new IOException(method + ": login refused");
    }

    private void send(String method, String target, String extra) throws Exception {
        StringBuilder s = new StringBuilder(method).append(' ').append(target).append(" RTSP/1.0\r\n")
                .append("CSeq: ").append(++cseq).append("\r\n")
                .append("User-Agent: FreeMyTV\r\n");
        if (session != null) s.append("Session: ").append(session).append("\r\n");
        if (authHeader != null) s.append("Authorization: ").append(authorization(method, target)).append("\r\n");
        s.append(extra).append("\r\n");
        out.write(s.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private int readResponse(Map<String, String> headers) throws Exception {
        String line = readLine();
        while (line.isEmpty() || line.charAt(0) == '$') line = readLine();
        Matcher m = Pattern.compile("RTSP/1\\.0\\s+(\\d+)").matcher(line);
        if (!m.find()) throw new IOException("not an RTSP reply");
        int status = Integer.parseInt(m.group(1));
        int length = 0;
        for (String l; !(l = readLine()).isEmpty(); ) {
            int colon = l.indexOf(':');
            if (colon < 0) continue;
            String name = l.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = l.substring(colon + 1).trim();
            if (name.equals("content-length")) {
                try { length = Math.max(0, Math.min(256 * 1024, Integer.parseInt(value))); } catch (NumberFormatException ignored) {}
            }
            if (name.equals("www-authenticate") && headers.containsKey(name) && !value.toLowerCase(Locale.ROOT).startsWith("digest")) {
                continue;
            }
            headers.put(name, value);
        }
        if (length > 0) {
            byte[] body = new byte[length];
            in.readFully(body);
            headers.put("\u0000body", new String(body, StandardCharsets.UTF_8));
        }
        return status;
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new IOException("connection closed");
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("header line too long");
        }
        return b.toString("UTF-8");
    }

    private String authorization(String method, String target) throws Exception {
        if (!authHeader.toLowerCase(Locale.ROOT).startsWith("digest")) {
            return "Basic " + Base64.encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        }
        try {
            return buildDigest(authHeader, user, password, method, target, cseq);
        } catch (IOException e) {
            throw e;
        }
    }

    private static String buildDigest(String challenge, String user, String password, String method, String target, int ncNum) throws IOException {
        try {
            String realm = authParam(challenge, "realm");
            String nonce = authParam(challenge, "nonce");
            String qop = authParam(challenge, "qop");
            String opaque = authParam(challenge, "opaque");
            if (realm == null) realm = "";
            if (nonce == null) nonce = "";
            String ha1 = md5(user + ":" + realm + ":" + password);
            String ha2 = md5(method + ":" + target);
            StringBuilder s = new StringBuilder("Digest username=\"").append(escapeQuoted(user))
                    .append("\", realm=\"").append(escapeQuoted(realm))
                    .append("\", nonce=\"").append(escapeQuoted(nonce))
                    .append("\", uri=\"").append(escapeQuoted(target)).append('"');
            if (qop != null && qop.toLowerCase(Locale.ROOT).contains("auth")) {
                String nc = String.format(Locale.ROOT, "%08x", Math.max(1, ncNum));
                String cnonce = Long.toHexString(System.nanoTime());
                s.append(", response=\"").append(md5(ha1 + ":" + nonce + ":" + nc + ":" + cnonce + ":auth:" + ha2))
                        .append("\", qop=auth, nc=").append(nc).append(", cnonce=\"").append(cnonce).append('"');
            } else {
                s.append(", response=\"").append(md5(ha1 + ":" + nonce + ":" + ha2)).append('"');
            }
            if (opaque != null) s.append(", opaque=\"").append(escapeQuoted(opaque)).append('"');
            return s.toString();
        } catch (Exception e) {
            throw new IOException("digest auth failed");
        }
    }

    private static String escapeQuoted(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String authParam(String header, String name) {
        Matcher m = Pattern.compile("(?i)\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|([^,\\s]*))").matcher(header);
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    private static String md5(String s) throws Exception {
        StringBuilder b = new StringBuilder(32);
        for (byte x : MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8))) {
            b.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        }
        return b.toString();
    }

    // MARK: - SDP

    private static String videoSection(String sdp) {
        int at = sdp.indexOf("m=video");
        if (at < 0) return null;
        int end = sdp.indexOf("\nm=", at + 1);
        return end < 0 ? sdp.substring(at) : sdp.substring(at, end);
    }

    private static String find(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private List<byte[]> sdpParams(String video) {
        List<byte[]> list = new ArrayList<>();
        String[] keys = hevc ? new String[] {"sprop-vps", "sprop-sps", "sprop-pps"} : new String[] {"sprop-parameter-sets"};
        for (String key : keys) {
            String v = find(video, key + "=([^;\\s]+)");
            if (v == null) continue;
            for (String part : v.split(",")) {
                try {
                    if (!part.isEmpty()) list.add(Base64.decode(part, Base64.DEFAULT));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return list;
    }

    // MARK: - RTP

    private static final class Packet {
        long ts;
        boolean marker;
        final List<byte[]> nals = new ArrayList<>();
    }

    private Packet packet() throws Exception {
        int b = in.read();
        if (b < 0) throw new IOException("connection closed");
        if (b != '$') {
            if (b == 'R') {
                readLine();
                int length = 0;
                for (String l; !(l = readLine()).isEmpty(); ) {
                    if (l.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                        try { length = Math.max(0, Math.min(256 * 1024, Integer.parseInt(l.substring(15).trim()))); }
                        catch (NumberFormatException ignored) {}
                    }
                }
                if (length > 0) in.skipBytes(length);
            }
            return null;
        }
        int channel = in.readUnsignedByte(), length = in.readUnsignedShort();
        if (length > MAX_RTP_PACKET) throw new IOException("RTP packet too large");
        byte[] packet = new byte[length];
        in.readFully(packet);
        if (channel != 0 || length < 12) return null;

        Packet pk = new Packet();
        int cc = packet[0] & 0x0F;
        boolean ext = (packet[0] & 0x10) != 0, padding = (packet[0] & 0x20) != 0;
        pk.marker = (packet[1] & 0x80) != 0;
        pk.ts = ((packet[4] & 0xFFL) << 24) | ((packet[5] & 0xFF) << 16) | ((packet[6] & 0xFF) << 8) | (packet[7] & 0xFF);
        int off = 12 + cc * 4, end = length - (padding ? packet[length - 1] & 0xFF : 0);
        if (ext && off + 4 <= end) off += 4 + (((packet[off + 2] & 0xFF) << 8) | (packet[off + 3] & 0xFF)) * 4;
        if (off >= end) return null;

        int t = hevc ? (packet[off] >> 1) & 0x3F : packet[off] & 0x1F;
        if ((!hevc && t == 24) || (hevc && t == 48)) {
            int p = off + (hevc ? 2 : 1);
            while (p + 2 <= end) {
                int n = ((packet[p] & 0xFF) << 8) | (packet[p + 1] & 0xFF);
                p += 2;
                if (n <= 0 || p + n > end) break;
                pk.nals.add(slice(packet, p, n));
                p += n;
            }
        } else if ((!hevc && t == 28) || (hevc && t == 49)) {
            int head = hevc ? 3 : 2;
            if (off + head > end) return null;
            int fuHeader = packet[off + head - 1] & 0xFF;
            boolean start = (fuHeader & 0x80) != 0, stop = (fuHeader & 0x40) != 0;
            if (start) {
                fu = new ByteArrayOutputStream();
                if (hevc) {
                    int nalType = fuHeader & 0x3F;
                    fu.write((packet[off] & 0x81) | (nalType << 1));
                    fu.write(packet[off + 1]);
                } else {
                    fu.write((packet[off] & 0xE0) | (fuHeader & 0x1F));
                }
            }
            if (fu != null) {
                if (fu.size() + (end - off - head) > MAX_NAL_BYTES) {
                    fu = null;
                    return null;
                }
                fu.write(packet, off + head, end - off - head);
            }
            if (stop && fu != null) {
                pk.nals.add(fu.toByteArray());
                fu = null;
            }
        } else {
            pk.nals.add(slice(packet, off, end - off));
        }
        return pk;
    }

    private byte[] keyFrame(List<byte[]> sdpParams, long deadline) throws Exception {
        Map<Integer, byte[]> params = new HashMap<>();
        for (byte[] p : sdpParams) if (p.length > 0) params.put(type(p), p);
        List<byte[]> frame = new ArrayList<>();
        boolean collecting = false;
        long frameTs = -1;
        while (!cancelled && System.currentTimeMillis() < deadline) {
            Packet pk = packet();
            if (pk == null) continue;
            if (collecting && pk.ts != frameTs) return annexB(params, frame);
            for (byte[] nal : pk.nals) {
                if (nal.length == 0) continue;
                int nt = type(nal);
                if (isParam(nt)) {
                    params.put(nt, nal);
                } else if (isKey(nt)) {
                    if (!collecting) {
                        collecting = true;
                        frameTs = pk.ts;
                    }
                    frame.add(nal);
                } else if (collecting && pk.ts == frameTs) {
                    frame.add(nal);
                }
            }
            if (collecting && pk.marker && pk.ts == frameTs) return annexB(params, frame);
        }
        throw new IOException("no key frame within time limit");
    }

    private int type(byte[] nal) {
        return hevc ? (nal[0] >> 1) & 0x3F : nal[0] & 0x1F;
    }

    private boolean isParam(int t) {
        return hevc ? t >= 32 && t <= 34 : t == 7 || t == 8;
    }

    private boolean isKey(int t) {
        return hevc ? t >= 16 && t <= 21 : t == 5;
    }

    private byte[] annexB(Map<Integer, byte[]> params, List<byte[]> frame) throws IOException {
        int[] order = hevc ? new int[] {32, 33, 34} : new int[] {7, 8};
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (params != null) {
            for (int t : order) {
                if (!params.containsKey(t)) throw new IOException("stream gave no parameter sets");
                b.write(START);
                b.write(params.get(t));
            }
        }
        for (byte[] nal : frame) {
            b.write(START);
            b.write(nal);
        }
        return b.toByteArray();
    }

    private static byte[] slice(byte[] a, int from, int n) {
        byte[] r = new byte[n];
        System.arraycopy(a, from, r, 0, n);
        return r;
    }
}
