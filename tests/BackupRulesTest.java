package io.freemytv;

import java.util.Arrays;
import java.util.List;

public final class BackupRulesTest {
    private static int assertions;
    private static final List<String> LANGUAGES = Arrays.asList("en", "de", "hu");

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    private static boolean ok(String key, Object value) {
        return BackupRules.ok(key, value, LANGUAGES, 6, 9);
    }

    public static void main(String[] args) {
        check(ok("theme", "dark") && !ok("theme", "banana") && !ok("theme", 3), "theme takes its three words");
        check(ok("clock", "12") && ok("clock", "24") && !ok("clock", 12), "clock is a word, not a number");
        check(ok("language", "auto") && ok("language", "hu") && !ok("language", "xx") && !ok("language", ""),
                "language is auto or a catalogue");
        check(ok("cards", 3) && ok("cards", 6) && !ok("cards", 2) && !ok("cards", 7) && !ok("cards", "4"), "cards stay in range");
        check(ok("sleepPlace", 0) && ok("sleepPlace", 8) && !ok("sleepPlace", 9) && !ok("sleepPlace", -1),
                "sleep place stays in range");
        check(ok("sounds", true) && ok("powerOnWake", false) && !ok("sounds", "true") && !ok("sounds", 1), "booleans are booleans");
        check(ok("coin0", false) && ok("coin9", true) && !ok("coin10", true) && !ok("coin", true), "coins are coin0 to coin9");
        check(ok("shelf", "netflix,youtube") && ok("shelf", "") && !ok("shelf", "a b") && !ok("shelf", "a;rm"),
                "lists are plain words");
        check(!ok("shelf", new String(new char[2001]).replace((char) 0, 'a')), "a list is cut at 2000 characters");
        check(ok("topContent", "continue") && !ok("topContent", "all") && ok("forecast", "days") && !ok("forecast", "weeks"),
                "words of top content and forecast");
        check(ok("recents", "home") && ok("powerOn", "live") && ok("powerOn", "last")
                && !ok("powerOn", "off") && !ok("powerOn", "input"), "words of recents and power-on");
        check(ok("powerOnDelay", 0) && ok("powerOnDelay", 5) && ok("powerOnDelay", 10)
                && !ok("powerOnDelay", 1) && !ok("powerOnDelay", "10"), "power-on delay is 0, 5 or 10 seconds");
        check(ok("appOptions", "off") && ok("appOptions", "all") && !ok("appOptions", true) && !ok("appOptions", "shelf"),
                "App options is off, apps or all");
        for (String secret : new String[] {"tmdbKey", "watchmodeKey", "access", "refresh", "nowPlaying", "homeAssistant",
                "liveButton", "powerOnInput", "photoSource", "photoAlbum", "sleepAt", "sleepFrom", "watchHidden", "key"}) {
            check(!ok(secret, "x") && !ok(secret, true) && !ok(secret, 1), secret + " must never be in a file");
        }
        check(BackupRules.managed().contains("shelf") && BackupRules.managed().contains("watchOff")
                && BackupRules.managed().size() == 17 + 6 + 14 + 10 + 3 + 2, "the managed list");
        check(ok("theme", "schedule") && ok("darkFrom", 1140) && ok("darkUntil", 0) && !ok("darkUntil", 1440)
                && !ok("darkFrom", -30) && !ok("darkFrom", "1140"), "the Schedule theme and its two times");
        check(ok("blur", 0) && ok("blur", 3) && !ok("blur", 4) && !ok("blur", "high"), "background blur is 0 to 3");
        check(ok("cornerclock", true) && ok("cornerweather", true) && !ok("cornerweather", 1) && ok("burnin", false) && ok("bluetoothaudio", true) && ok("appFolders", true) && ok("thickFocus", true) && !ok("thickFocus", 1) && !ok("shelfMenu", true)
                && !ok("burnin", "true") && !ok("folders", "[]"),
                "the small clock, burn-in protection and Bluetooth audio are switches");
        check(ok("coinunit0", "USD") && ok("coinunit2", "") && !ok("coinunit3", "USD") && !ok("coinunit1", "EUR")
                && BackupRules.managed().contains("coinunit1"), "a coin in dollars: Bitcoin, Ethereum and Solana only");
        check(BackupRules.city("Harka", "47.6", "16.6") && !BackupRules.city("Harka", "95", "16.6")
                && !BackupRules.city("Harka", "47.6", "181") && !BackupRules.city("Harka", "NaN", "16.6")
                && !BackupRules.city("Harka", "x", "16.6") && !BackupRules.city(null, "47.6", "16.6")
                && !BackupRules.city("a\nb", "47.6", "16.6"), "a city comes with real coordinates");
        check(BackupRules.packageName("com.netflix.ninja") && !BackupRules.packageName("a b") && !BackupRules.packageName(""),
                "package names");
        check(BackupRules.keyApp("") && BackupRules.keyApp("com.netflix.ninja") && BackupRules.keyApp("io.freemytv#panel")
                && !BackupRules.keyApp("a b") && !BackupRules.keyApp(null), "what a remote button may open");
        int[] streamer = {190, 191, 313}, xiaomi = {191, 190, 192, 200, 188, 203, 198, 197, 199};
        check(BackupRules.sameRemote(Arrays.asList("190", "191", "313"), streamer)
                && BackupRules.sameRemote(new java.util.HashSet<>(Arrays.asList("313", "191", "190")), streamer)
                && !BackupRules.sameRemote(Arrays.asList("190", "191", "313"), xiaomi)
                && !BackupRules.sameRemote(Arrays.asList("190", "191"), streamer)
                && !BackupRules.sameRemote(Arrays.asList("190", "191", "313", "4062"), streamer)
                && !BackupRules.sameRemote(Arrays.asList("190", "191", "x"), streamer)
                && !BackupRules.sameRemote(Arrays.<String>asList(), streamer), "remote buttons only from the same remote");
        System.out.println("BackupRules: " + assertions + " assertions passed");
    }
}
