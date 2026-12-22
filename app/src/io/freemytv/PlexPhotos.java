package io.freemytv;

/**
 * What My Photos may ask of a Plex server, and what it takes from it. Pure Java, with no Android in it, so
 * tests/PlexPhotosTest.java runs it on a computer (tools/test-plex.sh); Plex does the asking.
 */
final class PlexPhotos {
    private PlexPhotos() {}

    /** Why a server's photos aren't used, or null when they are: only the account's own, and never through Plex's relay. */
    static String refused(boolean owned, boolean relay) {
        return !owned ? "it isn't your own" : relay ? "only Plex's relay answered" : null;
    }

    /** The photos of a choice (Prefs.photoAlbum): "s" and a library's key, or "a" and an album's; null for any other. */
    static String path(String choice) {
        if (!choice.matches("[sa][0-9]{1,18}")) return null;
        String id = choice.substring(1);
        return choice.charAt(0) == 's' ? "/library/sections/" + id + "/all?type=13" : "/library/metadata/" + id + "/children";
    }

    /** The server's resized photo is a JPEG: anything else (the original of a kind it can't resize) is skipped. */
    static boolean jpeg(byte[] b) {
        return b.length > 2 && b[0] == (byte) 0xFF && b[1] == (byte) 0xD8 && b[2] == (byte) 0xFF;
    }
}
