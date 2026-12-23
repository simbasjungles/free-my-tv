package io.freemytv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Plex, for someone who signs in on the TV (Home Settings > Continue Watching apps > Plex): Continue Watching reads what
 * they're in the middle of from their own Plex Media Server (paused titles and the next episode, as Plex's own row
 * has them), then their Plex Watchlist, and OK opens the title in Plex. Plex only shares its own row through Google
 * TV's Engage service, so Android TV models (a Sony BRAVIA on Android 12) never get it in Watch Next; this asks Plex.
 *
 * Signing in is Plex's own TV code: the TV shows four characters, they type them at plex.tv/link. The token stays in
 * :home's private "plex" preferences (as Trakt's), only travels in the X-Plex-Token header, never follows a redirect
 * and never goes to the log. Until they sign in, nothing here talks to Plex.
 *
 * My Photos can come from that server's photo libraries too, once picked there (PhotoServer; ImmichPhotos imports them).
 */
final class Plex {
    private Plex() {}

    static final String PKG = "com.plexapp.android";
    /** Continue Watching's picture key for a Plex picture (WatchArt asks Plex for it). */
    static final String PICTURE = "plex:";
    /** Titles kept from each list. */
    static final int CONTINUE_MAX = 8, WATCHLIST_MAX = 8;
    private static final String TV = "https://plex.tv/api/v2";
    private static final String DISCOVER = "https://discover.provider.plex.tv";
    private static final long EVERY = 60_000L;
    /** A watchlist title's place on your server is looked up again after this (it may have been added since). */
    private static final long LINKS_EVERY = 6 * 3600_000L;
    /** A picture, and an answer: lists of 20 titles are well under this, and a huge one must not take :home down. */
    private static final int MAX_BYTES = 8 << 20, MAX_JSON = 2 << 20;

    /** What Continue Watching shows from Plex: in progress first (Plex's order), then the watchlist. */
    static final class Lists {
        final List<WatchNext.Item> watching = new ArrayList<>(), watchlist = new ArrayList<>();
    }

    // Sign-in in progress (Settings shows it in the Plex row); null when none.
    private static volatile String code, message = "";
    private static volatile boolean signingIn;
    /** Which sign-in is the current one: cancelling (or leaving Settings) moves it on, and the old one stops asking. */
    private static volatile int signInRun;
    /** The run whose code was typed and whose token is saved: from then on it can't be cancelled, only signed out. */
    private static volatile int claimedRun;
    /** The token whose lists are being fetched now, or null: another account's slow fetch doesn't hold up a new one. */
    private static volatile String fetchingFor;
    private static volatile long fetchedAt;
    /** The server didn't answer: it (and plex.tv, for where it is) rests until then, longer each time, 8 minutes at most. */
    private static volatile long serverRestUntil;
    private static volatile int serverFailures;
    /** A server's pictures failed to connect: until then, its others don't wait for it (WatchArt shows banners). */
    private static volatile long picturesDownUntil;
    private static volatile String picturesDown = "";   // that server's id
    private static volatile Runnable listener;
    private static final Object SIGN_IN = new Object();

    /** Only :home has the account (see Trakt: on Android 11 to 12L the screensaver runs in the main process). */
    static boolean available() {
        return Trakt.inHome();
    }

    /** Plex is on the TV and can be opened: without it, nothing is fetched or shown (signing out still works). */
    static boolean installed(Context c) {
        return HomeApps.launchIntent(c.getPackageManager(), PKG) != null;
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("plex", Context.MODE_PRIVATE);
    }

    static boolean signedIn(Context c) {
        return available() && !sp(c).getString("token", "").isEmpty();
    }

    /** "chase · Living Room" (the account and its server), "" if not signed in. */
    static String user(Context c) {
        if (!signedIn(c)) return "";
        String user = sp(c).getString("user", ""), server = sp(c).getString("serverName", "");
        return server.isEmpty() ? user : user.isEmpty() ? server : Ui.trf("{user} · {server}", "user", user, "server", server);
    }

    static String code() { return signingIn ? code : null; }
    static String url() { return "plex.tv/link"; }
    static boolean busy() { return signingIn; }
    static String message() { return message; }

    /** Runs (on Plex's thread) when a fetch brought a different list: the home screen reads Continue Watching again. */
    static void setListener(Runnable r) {
        listener = r;
    }

    // MARK: - Sign in and out

    /** Starts the code sign-in in the background; `changed` runs (on that thread) at every step. */
    static void signIn(Context c, Runnable changed) {
        final int run;
        synchronized (SIGN_IN) {
            if (signingIn || !available() || signedIn(c)) return;   // one account at a time: sign out first
            signingIn = true;
            run = ++signInRun;
        }
        code = null;
        message = "";
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                JSONObject pin = new JSONObject(request(app, "POST", TV + "/pins?strong=false", null, 8000));
                if (run != signInRun) return;   // cancelled meanwhile
                code = pin.getString("code");
                changed.run();
                long until = System.currentTimeMillis() + pin.optLong("expiresIn", 900) * 1000L, id = pin.getLong("id");
                long wait = 2000;
                while (System.currentTimeMillis() < until) {
                    Thread.sleep(wait);
                    if (run != signInRun) return;   // cancelled: the code on plex.tv just expires unused
                    String token;
                    try {
                        token = new JSONObject(request(app, "GET", TV + "/pins/" + id, null, 8000)).optString("authToken");
                    } catch (PlexError e) {
                        // The Wi-Fi blinked, or Plex said "slower": the code on screen is still good. Any other "no" ends it.
                        boolean slower = "Plex returned HTTP 429".equals(e.getMessage());
                        if (!slower && !e.getMessage().startsWith("can't reach Plex")) throw e;
                        if (slower) wait = Math.min(wait + 1000, 10_000);
                        continue;
                    }
                    if (token.isEmpty() || "null".equals(token)) continue;   // not typed yet
                    code = null;   // typed: the row says Connecting… while the account and its server are read
                    changed.run();
                    String name = "";
                    try {
                        name = new JSONObject(request(app, "GET", TV + "/user", token, 8000)).optString("username");
                    } catch (Exception e) {
                        AppLog.w("plex user: " + why(e));
                    }
                    // The check and the save together: a cancel lands before them (that token is never kept) or after them
                    // (the code was typed: signed in, and the menu offers Sign out).
                    synchronized (SIGN_IN) {
                        if (run != signInRun) return;
                        synchronized (Plex.class) {
                            // A new account starts clean: no server or lists of an earlier one can be mixed in.
                            String client = sp(app).getString("client", "");
                            sp(app).edit().clear().putString("client", client).putString("token", token).putString("user", name).apply();
                        }
                        claimedRun = run;
                    }
                    try {
                        findServer(app, token);
                    } catch (Exception e) {
                        AppLog.w("plex server: " + why(e));
                    }
                    fetchedAt = 0;
                    serverRestUntil = 0;
                    serverFailures = 0;
                    AppLog.w("plex: signed in");
                    return;
                }
                if (run == signInRun) message = Ui.tr("The code expired. Press OK for a new one.");
            } catch (Exception | OutOfMemoryError e) {
                if (run == signInRun) message = Ui.trf("Couldn't sign in: {error}", "error", why(e));
                AppLog.w("plex sign-in: " + why(e));
            } finally {
                synchronized (SIGN_IN) {
                    if (run == signInRun) signingIn = false;
                }
                changed.run();
            }
        }, "plex").start();
    }

    /** Stops a sign-in that's waiting for its code (Cancel in the Plex menu, or leaving Settings). */
    static void cancelSignIn() {
        synchronized (SIGN_IN) {
            if (!signingIn || claimedRun == signInRun) return;   // already typed: it finishes, and Sign out undoes it
            signInRun++;
            signingIn = false;
            code = null;
            message = "";
        }
    }

    /**
     * Forgets the account and its server here (the client id stays: it's this TV), and asks plex.tv to drop the
     * token in the background, best effort (as Trakt's sign-out does): the TV leaves the account's devices.
     */
    static void signOut(Context c) {
        final String token;
        synchronized (Plex.class) {
            token = sp(c).getString("token", "");
            String client = sp(c).getString("client", "");
            sp(c).edit().clear().putString("client", client).apply();
        }
        if (!token.isEmpty()) {
            Context app = c.getApplicationContext();
            new Thread(() -> {
                try {
                    request(app, "DELETE", TV + "/users/signout", token, 8000);
                } catch (Exception | OutOfMemoryError e) {
                    AppLog.w("plex sign-out: " + why(e));
                }
            }, "plex").start();
        }
        // Its photos go with the account, and another one that signs in doesn't bring its own unasked
        photosMessage = "";
        if (Prefs.photosFromPlex()) {
            Prefs.setPhotoSource("default", "", "");
            ImmichPhotos.sourceChanged(c);
        }
        message = "";
        fetchedAt = 0;
        picturesDownUntil = 0;
        serverRestUntil = 0;
        serverFailures = 0;
        Runnable l = listener;
        if (l != null) l.run();
    }

    private static synchronized String clientId(Context c) {
        String id = sp(c).getString("client", "");
        if (id.isEmpty()) {
            id = "freemytv-" + UUID.randomUUID();
            sp(c).edit().putString("client", id).apply();
        }
        return id;
    }

    // MARK: - Your server

    /**
     * Your Plex Media Server and the first of its https addresses that answers: local, then remote, then Plex's
     * relay. Saved, so the next fetches go straight to it. A server someone shares with the account is used only
     * when the account owns none (yours being off for a night must not move Continue Watching to a friend's), and
     * only with the token Plex made for that server: the account's own token never goes to someone else's.
     */
    private static void findServer(Context c, String token) throws Exception {
        JSONArray list = new JSONArray(request(c, "GET", TV + "/resources?includeHttps=1&includeRelay=1", token, 8000));
        List<JSONObject> servers = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.getJSONObject(i);
            if (!r.optString("provides").contains("server")) continue;
            if (r.optBoolean("owned")) servers.add(0, r); else servers.add(r);
        }
        if (servers.isEmpty()) throw new PlexError("no Plex Media Server on this account");
        boolean own = servers.get(0).optBoolean("owned");
        for (JSONObject s : servers) {
            if (own && !s.optBoolean("owned")) break;
            String serverToken = s.optString("accessToken", own ? token : "");
            if (serverToken.isEmpty()) continue;
            JSONArray connections = s.optJSONArray("connections");
            List<String> uris = new ArrayList<>();
            int direct = 0;   // how many of them aren't Plex's relay
            for (int pass = 0; pass < 3 && connections != null; pass++) {
                if (pass == 2) direct = uris.size();
                for (int i = 0; i < connections.length(); i++) {
                    JSONObject cn = connections.getJSONObject(i);
                    int rank = cn.optBoolean("relay") ? 2 : cn.optBoolean("local") ? 0 : 1;
                    String uri = rank == pass ? origin(cn.optString("uri")) : null;
                    if (uri != null) uris.add(uri);
                }
            }
            for (String uri : uris) {
                try {
                    request(c, "GET", uri + "/identity", serverToken, 4000);
                } catch (Exception e) {
                    continue;
                }
                synchronized (Plex.class) {
                    if (!token.equals(sp(c).getString("token", ""))) throw new PlexError("signed out meanwhile");
                    sp(c).edit().putString("serverUri", uri).putString("serverId", s.optString("clientIdentifier"))
                            .putString("serverToken", serverToken).putString("serverName", s.optString("name"))
                            .putBoolean("serverOwned", s.optBoolean("owned")).putBoolean("serverRelay", uris.indexOf(uri) >= direct).apply();
                }
                AppLog.w("plex: server found, " + (uris.indexOf(uri) == 0 ? "first address" : "a later address"));
                return;
            }
        }
        throw new PlexError("couldn't reach your Plex server");
    }

    /**
     * "https://host:port" of a server's address, or null when it isn't https or has more to it (a name before an @,
     * a path, a query): the paths asked of it are added to exactly this.
     */
    private static String origin(String uri) {
        try {
            URL u = new URL(uri);
            if (!"https".equals(u.getProtocol()) || u.getHost().isEmpty() || u.getUserInfo() != null) return null;
            if (!u.getPath().isEmpty() && !u.getPath().equals("/") || u.getQuery() != null || u.getRef() != null) return null;
            return "https://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** A GET on your server; if the saved address stopped answering, the server is found again (once). */
    private static JSONObject server(Context c, String token, String path) throws Exception {
        if (sp(c).getString("serverUri", "").isEmpty()) findServer(c, token);
        try {
            return new JSONObject(request(c, "GET", sp(c).getString("serverUri", "") + path, sp(c).getString("serverToken", ""), 6000));
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Plex returned HTTP")) throw e;
            findServer(c, token);
            return new JSONObject(request(c, "GET", sp(c).getString("serverUri", "") + path, sp(c).getString("serverToken", ""), 6000));
        }
    }

    // MARK: - Lists

    /**
     * The last lists fetched (from this process's preferences, quick), and a fetch in the background when they're over
     * a minute old; the listener runs if it brings something new. Empty when not signed in.
     */
    static Lists lists(Context c) {
        Lists out = new Lists();
        if (!signedIn(c) || !installed(c) || off()) return out;
        String saved = sp(c).getString("lists", "");
        try {
            if (!saved.isEmpty()) {
                JSONObject o = new JSONObject(saved);
                String server = sp(c).getString("serverId", "");
                parse(o.optJSONArray("watching"), server, out.watching);
                parse(o.optJSONArray("watchlist"), server, out.watchlist);
            }
        } catch (Exception ignored) {
        }
        refreshIfStale(c);
        return out;
    }

    /** Turned off in Continue Watching apps (signed in or not): nothing is shown, so nothing is asked of Plex. */
    private static boolean off() {
        return Prefs.watchOff().contains(PKG);
    }

    static void refreshIfStale(Context c) {
        long age = System.currentTimeMillis() - fetchedAt;
        if (!signedIn(c) || age >= 0 && age < EVERY || off()) return;
        Context app = c.getApplicationContext();
        // The account this fetch is for: signed out (or into another one) meanwhile, its result is dropped.
        final String token = sp(app).getString("token", "");
        if (token.equals(fetchingFor)) return;
        fetchingFor = token;
        fetchedAt = System.currentTimeMillis();
        new Thread(() -> {
            try {
                if (!installed(app)) return;
                // Each list on its own: no server reachable still leaves the watchlist, and the other way round.
                JSONObject saved = savedLists(app);
                JSONArray watching = saved.optJSONArray("watching"), watchlist = saved.optJSONArray("watchlist");
                boolean got = false;
                // Watchlist titles are looked up on your server only while it answers this refresh: a server that's
                // down would otherwise be waited on again for every title.
                boolean[] serverUp = {System.currentTimeMillis() >= serverRestUntil};
                if (serverUp[0]) {
                    try {
                        watching = watching(app, token);
                        got = true;
                        serverFailures = 0;
                    } catch (Exception e) {
                        serverUp[0] = false;
                        // Tried again at the next refresh, then every 2nd, 4th and 8th (half a minute short, to land on one).
                        serverRestUntil = System.currentTimeMillis() + (EVERY << Math.min(serverFailures++, 3)) - EVERY / 2;
                        AppLog.w("plex continue watching: " + why(e));
                        // The server refused its token (401 or 403: a share taken back, its token renewed): its list and the server
                        // are forgotten, and a later refresh looks for a server again. Silence keeps both.
                        if ("Plex returned HTTP 401".equals(e.getMessage()) || "Plex returned HTTP 403".equals(e.getMessage())) {
                            synchronized (Plex.class) {
                                if (token.equals(sp(app).getString("token", ""))) {
                                    sp(app).edit().remove("serverUri").remove("serverId").remove("serverToken")
                                            .remove("serverName").remove("links").apply();
                                }
                            }
                            watching = new JSONArray();
                            got = true;
                        }
                    }
                }
                try {
                    watchlist = watchlist(app, token, serverUp);
                    got = true;
                } catch (Exception e) {
                    AppLog.w("plex watchlist: " + why(e));
                    // Plex refused the account's token (this TV removed from the account, or every session signed
                    // out): signed out here too, so the row drops its titles and Sign in is offered again. A network
                    // failure keeps everything.
                    if (e.getMessage() != null && e.getMessage().startsWith("Plex returned HTTP 401")) {
                        synchronized (Plex.class) {
                            if (token.equals(sp(app).getString("token", ""))) signOut(app);
                        }
                        return;
                    }
                }
                if (!got) return;
                String json = new JSONObject().put("watching", watching == null ? new JSONArray() : watching)
                        .put("watchlist", watchlist == null ? new JSONArray() : watchlist).toString();
                synchronized (Plex.class) {
                    if (!token.equals(sp(app).getString("token", "")) || json.equals(sp(app).getString("lists", ""))) return;
                    sp(app).edit().putString("lists", json).apply();
                }
                Runnable l = listener;
                if (l != null) l.run();
            } catch (Exception | OutOfMemoryError e) {   // nothing escapes: :home's watchdog counts a crash
                AppLog.w("plex: " + why(e));
            } finally {
                if (token.equals(fetchingFor)) fetchingFor = null;
            }
        }, "plex").start();
    }

    private static JSONObject savedLists(Context c) {
        try {
            return new JSONObject(sp(c).getString("lists", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** Continue Watching from your server, in Plex's order: newer servers have the hub, older ones On Deck. */
    private static JSONArray watching(Context c, String token) throws Exception {
        JSONArray list = null;
        for (String path : new String[] {"/hubs/continueWatching/items", "/hubs/home/continueWatching", "/library/onDeck"}) {
            try {
                list = metadata(server(c, token, path + "?X-Plex-Container-Start=0&X-Plex-Container-Size=20"));
                break;
            } catch (IOException e) {
                if (e.getMessage() == null || !e.getMessage().startsWith("Plex returned HTTP 404")) throw e;
            }
        }
        JSONArray out = new JSONArray();
        String id = sp(c).getString("serverId", "");
        // Plex lists them newest first; a next episode has no time of its own, so it takes the one before it (just
        // under), and the row mixes them with the other apps' titles without losing Plex's order.
        long last = System.currentTimeMillis();
        for (int i = 0; list != null && i < list.length() && out.length() < CONTINUE_MAX; i++) {
            JSONObject m = list.getJSONObject(i);
            String type = m.optString("type");
            boolean episode = type.equals("episode");
            if (!episode && !type.equals("movie")) continue;
            String art = episode ? first(m, "grandparentArt", "art", "thumb") : first(m, "art", "thumb");
            String link = link(id, m.optString("key"));
            if (link == null) continue;
            long viewed = m.optLong("lastViewedAt") * 1000;
            last = viewed > 0 && viewed < last ? viewed : last - 1;
            out.put(new JSONObject().put("title", episode ? first(m, "grandparentTitle", "title") : m.optString("title"))
                    .put("season", episode ? m.optInt("parentIndex") : 0).put("episode", episode ? m.optInt("index") : 0)
                    .put("duration", m.optLong("duration")).put("position", m.optLong("viewOffset"))
                    .put("engaged", last).put("picture", art).put("intent", link));
        }
        return out;
    }

    /**
     * The Plex Watchlist, newest first: the one on your server opens there (it plays), else its page in Plex. Where
     * each title is on the server is remembered for LINKS_EVERY, so a refresh asks the server only about new titles.
     */
    private static JSONArray watchlist(Context c, String token, boolean[] serverUp) throws Exception {
        JSONArray list = metadata(new JSONObject(request(c, "GET", DISCOVER
                + "/library/sections/watchlist/all?X-Plex-Container-Start=0&X-Plex-Container-Size=20", token, 8000)));
        JSONObject known = links(c), kept = new JSONObject();
        long now = System.currentTimeMillis();
        JSONArray out = new JSONArray();
        for (int i = 0; list != null && i < list.length() && out.length() < WATCHLIST_MAX; i++) {
            JSONObject m = list.getJSONObject(i);
            String type = m.optString("type");
            if (!type.equals("movie") && !type.equals("show")) continue;
            String art = first(m, "art", "thumb"), slug = m.optString("slug"), guid = m.optString("guid");
            // {link ("" = not on the server), when, which server}: fresh, or the server can't be asked now.
            JSONObject seen = guid.isEmpty() ? null : known.optJSONObject(guid);
            boolean sameServer = seen != null && seen.optString("s").equals(sp(c).getString("serverId", ""));
            boolean fresh = sameServer && now - seen.optLong("at") >= 0 && now - seen.optLong("at") < LINKS_EVERY;
            String link;
            if (fresh || sameServer && !serverUp[0]) {
                link = seen.optString("l").isEmpty() ? null : seen.optString("l");
                kept.put(guid, seen);
            } else {
                link = serverUp[0] ? libraryLink(c, token, guid, serverUp) : null;
                if (serverUp[0] && !guid.isEmpty()) {   // the server answered: remember it, found or not
                    kept.put(guid, new JSONObject().put("l", link == null ? "" : link).put("at", now)
                            .put("s", sp(c).getString("serverId", "")));
                }
            }
            if (link == null && !slug.isEmpty()) link = "https://watch.plex.tv/" + (type.equals("show") ? "show/" : "movie/") + slug;
            if (!art.startsWith("https://")) art = "";   // the watchlist's artwork is Plex's own https address
            out.put(new JSONObject().put("title", m.optString("title")).put("picture", art)
                    .put("intent", link == null ? "" : link).put("watchlist", true));
        }
        synchronized (Plex.class) {   // only this watchlist's titles are kept; another account's never are
            if (token.equals(sp(c).getString("token", ""))) sp(c).edit().putString("links", kept.toString()).apply();
        }
        return out;
    }

    private static JSONObject links(Context c) {
        try {
            return new JSONObject(sp(c).getString("links", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** The link to the title on your server, found by Plex's guid; null if it isn't there or the server is down. */
    private static String libraryLink(Context c, String token, String guid, boolean[] serverUp) {
        if (guid.isEmpty() || sp(c).getString("serverUri", "").isEmpty()) return null;
        try {
            JSONArray list = metadata(server(c, token, "/library/all?guid=" + URLEncoder.encode(guid, "UTF-8")));
            String key = list != null && list.length() > 0 ? list.getJSONObject(0).optString("key", "") : "";
            // The server that answered (a lookup may have moved to another one), not the one saved before it.
            return key.isEmpty() ? null : link(sp(c).getString("serverId", ""), key);
        } catch (IOException e) {
            // Plex answered "no" (an HTTP error): only this title. No answer at all: the server is down for this refresh.
            if (e.getMessage() == null || !e.getMessage().startsWith("Plex returned HTTP")) serverUp[0] = false;
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Plex's own link to a title on your server (the one its Continue Watching row uses). */
    private static String link(String serverId, String key) {
        if (key.isEmpty() || serverId.isEmpty()) return null;
        try {
            return "plex://watch/video?uri=" + URLEncoder.encode("server://" + serverId + "/com.plexapp.plugins.library" + key, "UTF-8");
        } catch (IOException e) {
            return null;
        }
    }

    private static void parse(JSONArray a, String server, List<WatchNext.Item> out) {
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optString("title").isEmpty()) continue;
            WatchNext.Item it = WatchNext.Item.plex(o.optString("picture"), server);
            it.title = o.optString("title");
            int season = o.optInt("season"), episode = o.optInt("episode");
            if (o.optBoolean("watchlist")) it.episode = Ui.tr("On your watchlist");
            else if (season > 0 || episode > 0) it.episode = Ui.trf("S{season} E{episode}", "season", season, "episode", episode);
            it.duration = o.optLong("duration");
            it.position = o.optLong("position");
            it.engaged = o.optLong("engaged");
            it.intent = o.optString("intent").isEmpty() ? null : o.optString("intent");
            out.add(it);
        }
    }

    /** The items of a reply: MediaContainer.Metadata, or the first hub's. */
    private static JSONArray metadata(JSONObject o) {
        JSONObject mc = o.optJSONObject("MediaContainer");
        if (mc == null) return null;
        JSONArray list = mc.optJSONArray("Metadata");
        if (list != null) return list;
        JSONArray hubs = mc.optJSONArray("Hub");
        for (int i = 0; hubs != null && i < hubs.length(); i++) {
            JSONArray m = hubs.optJSONObject(i) == null ? null : hubs.optJSONObject(i).optJSONArray("Metadata");
            if (m != null) return m;
        }
        return null;
    }

    private static String first(JSONObject m, String... keys) {
        for (String k : keys) if (!m.optString(k).isEmpty()) return m.optString(k);
        return "";
    }

    // MARK: - Pictures

    /**
     * A card's picture: your server's, made 1280×720 by the server (with its token, at the address Plex named for it),
     * or Plex's artwork, an https address that isn't ours: fetched as any app's is, through NetPicture's checks and
     * without a token. Off the UI thread (WatchArt's network thread).
     */
    static byte[] picture(Context c, String key) throws IOException {
        // The key is PICTURE + server + "|" + the picture (WatchNext.Item.plex).
        int bar = key.startsWith(PICTURE) ? key.indexOf('|') : -1;
        String image = bar > 0 ? key.substring(bar + 1) : "", serverId = bar > 0 ? key.substring(PICTURE.length(), bar) : "";
        if (!signedIn(c) || image.isEmpty()) throw new PlexError("no Plex picture");
        if (image.startsWith("https://")) return NetPicture.get(image);
        HttpURLConnection conn;
        if (serverId.equals(picturesDown) && System.currentTimeMillis() < picturesDownUntil) {
            throw new PlexError("Plex server down");
        }
        try {
            String url = sp(c).getString("serverUri", "") + "/photo/:/transcode?width=1280&height=720&minSize=1&upscale=1&url="
                    + URLEncoder.encode(image, "UTF-8");
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestProperty("X-Plex-Token", sp(c).getString("serverToken", ""));
        } catch (IOException | RuntimeException e) {
            throw new PlexError("no Plex picture (" + e.getClass().getSimpleName() + ")");
        }
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(4000);
        conn.setReadTimeout(8000);
        try {
            int status;
            try {
                status = conn.getResponseCode();
            } catch (IOException e) {
                picturesDown = serverId;   // no answer: a minute's rest for this server's pictures
                picturesDownUntil = System.currentTimeMillis() + EVERY;
                // WatchArt logs this: without the address (the server's has the home's IP in it).
                throw new PlexError("can't reach Plex (" + e.getClass().getSimpleName() + ")");
            }
            if (status != 200) throw new PlexError("Plex picture: HTTP " + status);
            try (InputStream in = conn.getInputStream()) {
                return readAll(in, MAX_BYTES);
            } catch (PlexError e) {
                throw e;
            } catch (IOException e) {
                throw new PlexError("can't reach Plex (" + e.getClass().getSimpleName() + ")");
            }
        } finally {
            conn.disconnect();
        }
    }

    // MARK: - My Photos

    /** Why the last sync got no photos from Plex ("" when it could ask): this file's own words, for My Photos' row. */
    static volatile String photosMessage = "";
    /** shortcut: the first albums of a library, by Plex's own order; read them in pages if someone has more. */
    private static final int ALBUMS_MAX = 500;

    /**
     * The photo libraries and their albums as {choice, name} (PlexPhotos.path), or why there are none, on Plex's
     * thread. Asked only when the list is opened: nothing is asked of Plex for photos before that.
     */
    static void loadPhotoAlbums(Context c, BiConsumer<List<String[]>, String> done) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            List<String[]> out = new ArrayList<>();
            String error = "";
            try {
                PhotoServer server = photoServer(app);
                for (String[] library : server.libraries) {
                    out.add(library);
                    JSONArray albums = items(server.get("/library/sections/" + library[0].substring(1) + "/all?type=14", 0, ALBUMS_MAX));
                    for (int i = 0; albums != null && i < albums.length(); i++) {
                        JSONObject a = albums.getJSONObject(i);
                        String choice = "a" + a.optString("ratingKey");
                        if (a.has("Media") || PlexPhotos.path(choice) == null) continue;   // a photo, where type= is ignored
                        out.add(new String[] {choice, a.optString("title")});
                    }
                }
            } catch (Exception | OutOfMemoryError e) {
                out.clear();
                error = why(e);
                AppLog.w("plex photos: " + error);
            }
            done.accept(out, error);
        }, "plex").start();
    }

    /** The account's own server at a direct address, looked for again when the saved one isn't that or doesn't answer. */
    static PhotoServer photoServer(Context c) throws IOException {
        try {
            String account = sp(c).getString("token", "");
            if (account.isEmpty()) throw new PlexError("signed out");
            for (boolean looked = false; ; looked = true) {
                if (looked) findServer(c, account);
                String uri, token, refused;
                synchronized (Plex.class) {
                    SharedPreferences s = sp(c);
                    uri = s.getString("serverUri", "");
                    token = s.getString("serverToken", "");
                    // A server saved by an older version doesn't say: it's looked for again
                    refused = PlexPhotos.refused(s.getBoolean("serverOwned", false), s.getBoolean("serverRelay", true));
                }
                if (uri.isEmpty() || refused != null) {
                    if (looked) throw new PlexError(refused == null ? "signed out" : refused);
                    continue;
                }
                try {
                    PhotoServer server = new PhotoServer(c, uri, token);
                    photosMessage = "";
                    return server;
                } catch (IOException e) {
                    if (looked) throw e;
                }
            }
        } catch (Exception e) {
            photosMessage = why(e);
            throw new PlexError(photosMessage);
        }
    }

    /** One photo of the server's: where its resized JPEG is, and what the screensaver says of it ("" where Plex doesn't know). */
    static final class Photo {
        String path, taken, album;
        private int near, turn;
    }

    /**
     * shortcut: at most 2,000 pages (an album takes at least one) are read for the photos around today; ask Plex for each
     * year's dates instead if someone has more.
     */
    private static final int SCAN_PAGE = 200, SCAN_PAGES = 2000;

    /** The server's photos for one sync, read only. Its address and token are kept, so nothing moves it to a relay midway. */
    static final class PhotoServer {
        /** {choice, name} of each photo library. */
        final List<String[]> libraries = new ArrayList<>();
        private final Context c;
        private final String uri, token;
        private final Map<String, Integer> counts = new HashMap<>();
        private final Set<String> seen = new HashSet<>();
        private final Set<String> drawn = new HashSet<>();   // places in the lists already drawn
        private final Random random = new Random();
        private List<String> left;   // the choices that still have photos to draw
        private int turn;
        private List<Photo> around;   // those from around today, in the order they're given
        private boolean season;       // around had some

        private PhotoServer(Context c, String uri, String token) throws IOException {
            this.c = c;
            this.uri = uri;
            this.token = token;
            JSONArray all = items(get("/library/sections", -1, 0));
            for (int i = 0; all != null && i < all.length(); i++) {
                JSONObject s = all.optJSONObject(i);
                if (s == null || !"photo".equals(s.optString("type")) || PlexPhotos.path("s" + s.optString("key")) == null) continue;
                libraries.add(new String[] {"s" + s.optString("key"), s.optString("title")});
            }
            if (libraries.isEmpty()) throw new PlexError("no photo library on it");
        }

        /** `size` items of a list from `start` on, or all of it (start < 0). */
        private JSONObject get(String path, int start, int size) throws IOException {
            String page = start < 0 ? "" : (path.indexOf('?') < 0 ? "?" : "&") + "X-Plex-Container-Start=" + start + "&X-Plex-Container-Size=" + size;
            try {
                return new JSONObject(request(c, "GET", uri + path + page, token, 10_000));
            } catch (JSONException e) {
                throw new PlexError("Plex's answer isn't JSON");
            }
        }

        private int count(String path) throws IOException {
            Integer known = counts.get(path);
            if (known != null) return known;
            JSONObject mc = get(path, 0, 0).optJSONObject("MediaContainer");
            int n = mc == null ? 0 : mc.optInt("totalSize", mc.optInt("size"));
            counts.put(path, n);
            return n;
        }

        /** A library's photos, or its top albums on a server that lists none by type=13 (pick goes on inside them). */
        private String library(String choice) throws IOException {
            String path = PlexPhotos.path(choice);
            return path == null || count(path) > 0 ? path : path.substring(0, path.indexOf('?'));
        }

        /**
         * pickFrom each of the choices in turn (Prefs.photoAlbum), so a small album isn't lost beside a big one. One
         * with nothing left to draw, or no longer on the server, leaves its turns to the others.
         */
        Photo pick(String choices, int minSide, int w, int h) throws IOException {
            if (left == null) {
                left = new ArrayList<>(Arrays.asList(choices.split(",")));
                Collections.shuffle(left, random);   // with more choices than photos in a sync, not always the same ones
            }
            if (left.isEmpty()) return null;
            String choice = left.get(turn++ % left.size());
            try {
                Photo photo = pickFrom(choice, minSide, w, h);
                if (allDrawn(choice)) left.remove(choice);
                return photo;
            } catch (Gone e) {
                if (left.size() == 1) throw e;
                left.remove(choice);
                return null;
            }
        }

        /** pick, only from around today's date in any year; at random as ever when the choices have none within a month. */
        Photo pickAround(String choices, int minSide, int w, int h) throws IOException {
            if (around == null) {
                around = aroundToday(choices, minSide, w, h);
                season = !around.isEmpty();
            }
            if (!season) return pick(choices, minSide, w, h);
            return around.isEmpty() ? null : around.remove(0);
        }

        /**
         * Plex can't be asked for a day of any year, so the choices' lists are read whole, albums within albums too: the
         * photos taken within a month of today, from each choice in turn as pick does, with its nearest dates first.
         */
        private List<Photo> aroundToday(String choices, int minSide, int w, int h) throws IOException {
            Calendar today = Calendar.getInstance();
            int month = today.get(Calendar.MONTH) + 1, day = today.get(Calendar.DAY_OF_MONTH);
            List<String> paths = new ArrayList<>();
            List<Integer> from = new ArrayList<>();   // the choice each path came with
            String[] chosen = choices.split(",");
            for (int i = 0; i < chosen.length; i++) {
                String choice = chosen[i];
                if (choice.isEmpty()) for (String[] l : libraries) paths.add(library(l[0]));
                else if (PlexPhotos.path(choice) != null) paths.add(choice.startsWith("s") ? library(choice) : PlexPhotos.path(choice));
                while (from.size() < paths.size()) from.add(i);
            }
            List<Photo> found = new ArrayList<>();
            int pages = 0, read = 0;
            AppLog.w("plex photos: reading the dates");   // minutes, with a large library
            for (int i = 0; i < paths.size(); i++) {   // grows with the albums found on the way
                String path = paths.get(i);
                for (int start = 0; pages < SCAN_PAGES; ) {
                    pages++;
                    JSONObject answer;
                    try {
                        answer = get(path, start, SCAN_PAGE);
                    } catch (Gone e) {
                        break;   // a deleted album: the others go on
                    }
                    JSONArray list = items(answer);
                    int n = list == null ? 0 : list.length();
                    for (int j = 0; j < n; j++) {
                        JSONObject m = list.optJSONObject(j);
                        if (m == null) continue;
                        if (!m.has("Media")) {
                            String album = PlexPhotos.path("a" + m.optString("ratingKey"));
                            if (album != null && !paths.contains(album)) {
                                paths.add(album);
                                from.add(from.get(i));
                            }
                            continue;
                        }
                        int days = PlexPhotos.daysApart(m.optString("originallyAvailableAt"), month, day);
                        if (days < 0 || days > 30) continue;
                        Photo p = photo(answer, path, m, minSide, w, h);
                        if (p == null) continue;
                        p.near = days <= 7 ? 0 : days <= 14 ? 1 : 2;
                        p.turn = from.get(i);
                        found.add(p);
                    }
                    start += n;
                    read += n;
                    // n > SCAN_PAGE: a server that ignores the page gave the whole list
                    if (n == 0 || n > SCAN_PAGE || start >= answer.optJSONObject("MediaContainer").optInt("totalSize", n < SCAN_PAGE ? 0 : Integer.MAX_VALUE)) break;
                }
            }
            AppLog.w("plex photos: " + found.size() + " of " + read + " from this time of year");
            Collections.shuffle(found, random);
            Collections.sort(found, (a, b) -> Integer.compare(a.near, b.near));
            int[] turns = new int[chosen.length];
            for (Photo p : found) p.turn = turns[p.turn]++;   // from its choice to its place among that choice's
            Collections.sort(found, (a, b) -> Integer.compare(a.turn, b.turn));
            return found;
        }

        private boolean allDrawn(String choice) throws IOException {
            String path = choice.startsWith("s") ? library(choice) : PlexPhotos.path(choice);
            int n = path == null ? 1 : count(path);
            for (int i = 0; i < n; i++) if (!drawn.contains(path + "@" + i)) return false;
            return true;
        }

        /**
         * The address of a photo at random from the choice ("": every library), as the server resizes it to cover w × h;
         * null when this draw gave none (one already drawn, a video, one under `minSide`). A draw that lands on an album goes on inside it: albums hold
         * albums, and a server that ignores type=13 lists a library's folders.
         */
        private Photo pickFrom(String choice, int minSide, int w, int h) throws IOException {
            String path = choice.startsWith("s") ? library(choice) : PlexPhotos.path(choice);
            if (choice.isEmpty()) {
                int all = 0;
                for (String[] l : libraries) all += count(library(l[0]));
                int at = all > 0 ? random.nextInt(all) : 0;
                for (String[] l : libraries) {
                    path = library(l[0]);
                    if ((at -= count(path)) < 0) break;
                }
            }
            for (int depth = 0; path != null && depth < 8; depth++) {
                int total = count(path);
                if (total <= 0) return null;
                // Again while it's one already drawn: an album of 45 gives its 40
                int at = random.nextInt(total);
                for (int i = 0; i < 50 && drawn.contains(path + "@" + at); i++) at = random.nextInt(total);
                if (drawn.contains(path + "@" + at)) return null;
                JSONObject answer = get(path, at, 1);
                JSONArray list = items(answer);
                // One item, or the whole list from a server that ignores the page
                JSONObject m = list == null ? null : list.optJSONObject(list.length() > at ? at : 0);
                if (m == null) return null;
                if (!m.has("Media")) {
                    path = PlexPhotos.path("a" + m.optString("ratingKey"));
                    continue;
                }
                drawn.add(path + "@" + at);
                return photo(answer, path, m, minSide, w, h);
            }
            return null;
        }

        /** An item of a list as a photo to download; null for a video, one under `minSide` or one already given. */
        private Photo photo(JSONObject answer, String path, JSONObject m, int minSide, int w, int h) throws IOException {
            if (!"photo".equals(m.optString("type")) || !seen.add(m.optString("ratingKey"))) return null;
            JSONArray media = m.optJSONArray("Media");
            JSONObject first = media == null ? null : media.optJSONObject(0);
            JSONArray parts = first == null ? null : first.optJSONArray("Part");
            JSONObject part = parts == null ? null : parts.optJSONObject(0);
            String key = part == null ? "" : part.optString("key");
            int pw = first == null ? 0 : first.optInt("width"), ph = first == null ? 0 : first.optInt("height");
            if (!key.startsWith("/library/") || pw > 0 && ph > 0 && Math.min(pw, ph) < minSide) return null;
            int box = PlexPhotos.box(pw, ph, w, h);
            Photo p = new Photo();
            p.path = "/photo/:/transcode?width=" + box + "&height=" + box + "&minSize=0&upscale=0&url=" + URLEncoder.encode(key, "UTF-8");
            p.taken = m.optString("originallyAvailableAt");
            p.album = m.optString("parentTitle");
            // An album's own list may name it only once, for all of them
            if (p.album.isEmpty() && path.startsWith("/library/metadata/")) p.album = answer.optJSONObject("MediaContainer").optString("title2");
            return p;
        }

        /** The photo pick chose, as the JPEG the server made: never the original. */
        void download(Photo photo, File to) throws IOException {
            byte[] b = fetch(c, "GET", uri + photo.path, token, "image/jpeg", 30_000, MAX_BYTES);
            if (!PlexPhotos.jpeg(b)) throw new PlexError("not a JPEG");
            try (OutputStream out = new FileOutputStream(to)) {
                out.write(b);
            }
        }
    }

    /** A photo library's lists: Metadata, or Directory for libraries (and folders, on some servers). */
    private static JSONArray items(JSONObject o) {
        JSONObject mc = o.optJSONObject("MediaContainer");
        if (mc == null) return null;
        JSONArray list = mc.optJSONArray("Metadata");
        return list != null ? list : mc.optJSONArray("Directory");
    }

    // MARK: - HTTP

    /**
     * What the log and the Plex row may say about a failure: only this file's own messages. A JSONException's text
     * holds the answer it couldn't read (a pin's or a server list's has tokens in it), and a network error's names the
     * server's address.
     */
    private static String why(Throwable e) {
        return e instanceof PlexError ? e.getMessage() : e.getClass().getSimpleName();
    }

    /** This file's own failures: their text never has an address, a token or a piece of an answer. */
    private static class PlexError extends IOException {
        PlexError(String message) { super(message); }
    }

    /** What was asked for isn't on the server any more. */
    private static final class Gone extends PlexError {
        Gone() { super("Plex returned HTTP 404"); }
    }

    /** Errors never carry the URL; the token is only ever in the header, which a redirect would not get either. */
    private static String request(Context c, String method, String url, String token, int timeout) throws IOException {
        return new String(fetch(c, method, url, token, "application/json", timeout, MAX_JSON), StandardCharsets.UTF_8);
    }

    private static byte[] fetch(Context c, String method, String url, String token, String accept, int timeout, int max) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setRequestMethod(method);
        conn.setConnectTimeout(timeout);
        conn.setReadTimeout(timeout);
        conn.setRequestProperty("Accept", accept);
        conn.setRequestProperty("X-Plex-Product", "Free My TV");
        conn.setRequestProperty("X-Plex-Version", "1.0");
        conn.setRequestProperty("X-Plex-Platform", "Android");
        conn.setRequestProperty("X-Plex-Device-Name", "Free My TV");
        conn.setRequestProperty("X-Plex-Client-Identifier", clientId(c));
        if (token != null) conn.setRequestProperty("X-Plex-Token", token);
        try {
            int status;
            try {
                status = conn.getResponseCode();
            } catch (IOException e) {
                throw new PlexError("can't reach Plex (" + e.getClass().getSimpleName() + ")");
            }
            if (status == 404) throw new Gone();
            if (status < 200 || status >= 300) throw new PlexError("Plex returned HTTP " + status);
            try (InputStream in = conn.getInputStream()) {
                return readAll(in, max);
            } catch (PlexError e) {
                throw e;
            } catch (IOException e) {
                throw new PlexError("can't reach Plex (" + e.getClass().getSimpleName() + ")");
            }
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
            if (out.size() > max) throw new PlexError("Plex's answer is too large");
        }
        return out.toByteArray();
    }
}
