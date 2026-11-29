package io.freemytv;

/**
 * The HQ LE-7404 remote on CVTE boards (issue #581). Its keys arrive on the "Hi keyboard" input device with no key
 * layout, so Android sees each one only by its scan code. Pure Java, so it can be tested on its own.
 */
final class CvteRemote {
    static final int NETFLIX_SCAN = 0x045f, YOUTUBE_SCAN = 0x045e, PRIME_SCAN = 0x0461;

    /** Prefs keys for the remote's keys: their own range, clear of Sony's (SONY_KEY = 100_000). */
    static final int KEY_OFFSET = 200_000;
    static final int KEY_NETFLIX = KEY_OFFSET + NETFLIX_SCAN, KEY_YOUTUBE = KEY_OFFSET + YOUTUBE_SCAN,
            KEY_PRIME = KEY_OFFSET + PRIME_SCAN;

    private CvteRemote() {}

    /** The Prefs key for this scan code, or 0 when the key is not one of this remote's keys. */
    static int keyFor(int scanCode) {
        switch (scanCode) {
            case NETFLIX_SCAN: return KEY_NETFLIX;
            case YOUTUBE_SCAN: return KEY_YOUTUBE;
            case PRIME_SCAN: return KEY_PRIME;
            default: return 0;
        }
    }

    /** A CVTE board: the firmware's TV API library is present and the maker is HiSilicon (#581, decision D1). */
    static boolean isBoard(boolean firmwareLibraryPresent, String manufacturer) {
        return firmwareLibraryPresent && "Hisilicon".equalsIgnoreCase(manufacturer);
    }
}
