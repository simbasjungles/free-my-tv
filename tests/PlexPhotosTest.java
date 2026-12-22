package io.freemytv;

public final class PlexPhotosTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        check(PlexPhotos.refused(true, false) == null, "the account's own server, directly, is used");
        check(PlexPhotos.refused(false, false) != null, "a shared server is never used");
        check(PlexPhotos.refused(true, true) != null, "Plex's relay is never used");
        check(!PlexPhotos.refused(false, true).equals(PlexPhotos.refused(true, true)), "shared is said before the relay");

        check("/library/sections/3/all?type=13".equals(PlexPhotos.path("s3")), "a library's photos");
        check("/library/metadata/1234/children".equals(PlexPhotos.path("a1234")), "an album's photos");
        for (String bad : new String[] {"", "s", "3", "x3", "s3/../4", "a1?b=2", "s-1", "a1\n"}) {
            check(PlexPhotos.path(bad) == null, "not a choice: " + bad);
        }

        check(PlexPhotos.jpeg(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}), "a JPEG");
        check(!PlexPhotos.jpeg(new byte[] {(byte) 0x89, 'P', 'N', 'G'}) && !PlexPhotos.jpeg(new byte[0]), "anything else isn't");

        System.out.println("PlexPhotosTest: " + assertions + " assertions passed");
    }
}
