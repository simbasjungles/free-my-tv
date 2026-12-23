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

        check(PlexPhotos.box(4000, 3000, 1920, 1080) == 1920, "a 4:3 photo is 1920 x 1440");
        check(PlexPhotos.box(2250, 4000, 1920, 1080) == 3414, "a phone's portrait is 1920 wide");
        check(PlexPhotos.box(2250, 4000, 1280, 720) * 2250 / 4000 >= 720, "and never under what the import takes at 720p");
        check(PlexPhotos.box(1200, 1100, 1920, 1080) == 1200, "never enlarged");
        check(PlexPhotos.box(0, 0, 1920, 1080) == 1920, "a photo whose size Plex doesn't say");

        check(PlexPhotos.daysApart("2019-12-25", 12, 23) == 2 && PlexPhotos.daysApart("2026-12-23", 12, 23) == 0, "any year");
        check(PlexPhotos.daysApart("2020-01-02", 12, 30) == 3 && PlexPhotos.daysApart("2020-12-30", 1, 2) == 3, "across New Year");
        check(PlexPhotos.daysApart("2020-02-29", 3, 1) == 1 && PlexPhotos.daysApart("2020-06-24", 12, 24) == 183, "a leap day, half a year");
        for (String none : new String[] {"", "2019", "2019-13-01", "2019-00-10", "2019-12-32", "Christmas"}) {
            check(PlexPhotos.daysApart(none, 12, 23) == -1, "no date: " + none);
        }

        check(PlexPhotos.jpeg(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}), "a JPEG");
        check(!PlexPhotos.jpeg(new byte[] {(byte) 0x89, 'P', 'N', 'G'}) && !PlexPhotos.jpeg(new byte[0]), "anything else isn't");

        System.out.println("PlexPhotosTest: " + assertions + " assertions passed");
    }
}
