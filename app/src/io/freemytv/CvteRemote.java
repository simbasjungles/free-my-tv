package io.freemytv;

/**
 * The HQ LE-7404 remote on CVTE boards (issue #581). Its keys arrive on the "Hi keyboard" input device with no key
 * layout, so Android sees each one only by its scan code. Pure Java, so it can be tested on its own.
 */
final class CvteRemote {
    static final int NETFLIX_SCAN = 0x045f, YOUTUBE_SCAN = 0x045e, PRIME_SCAN = 0x0461, SPOTIFY_SCAN = 0x046c,
            SOURCE_SCAN = 0x043b, ZOOM_SCAN = 0x043d, POINTER_SCAN = 0x0475, EPG_SCAN = 362, REC_SCAN = 167;

    /** Prefs keys for the remote's keys: their own range, clear of Sony's (SONY_KEY = 100_000). */
    static final int KEY_OFFSET = 200_000;
    static final int KEY_NETFLIX = KEY_OFFSET + NETFLIX_SCAN, KEY_YOUTUBE = KEY_OFFSET + YOUTUBE_SCAN,
            KEY_PRIME = KEY_OFFSET + PRIME_SCAN, KEY_SPOTIFY = KEY_OFFSET + SPOTIFY_SCAN,
            KEY_SOURCE = KEY_OFFSET + SOURCE_SCAN, KEY_ZOOM = KEY_OFFSET + ZOOM_SCAN,
            KEY_POINTER = KEY_OFFSET + POINTER_SCAN, KEY_EPG = KEY_OFFSET + EPG_SCAN, KEY_REC = KEY_OFFSET + REC_SCAN;

    /** The keys of this remote that Free My TV can take, in Remote Buttons order. */
    static final int[] KEYS = {KEY_NETFLIX, KEY_YOUTUBE, KEY_PRIME, KEY_SPOTIFY, KEY_SOURCE, KEY_EPG, KEY_ZOOM, KEY_REC,
            KEY_POINTER};

    private CvteRemote() {}

    /** The Prefs key for this scan code, or 0 when the key is not one of this remote's keys. */
    static int keyFor(int scanCode) {
        switch (scanCode) {
            case NETFLIX_SCAN: return KEY_NETFLIX;
            case YOUTUBE_SCAN: return KEY_YOUTUBE;
            case PRIME_SCAN: return KEY_PRIME;
            case SPOTIFY_SCAN: return KEY_SPOTIFY;
            case SOURCE_SCAN: return KEY_SOURCE;
            case ZOOM_SCAN: return KEY_ZOOM;
            case POINTER_SCAN: return KEY_POINTER;
            case EPG_SCAN: return KEY_EPG;
            case REC_SCAN: return KEY_REC;
            default: return 0;
        }
    }

    /** A CVTE board: the firmware's TV API library is present and the maker is HiSilicon (#581, decision D1). */
    static boolean isBoard(boolean firmwareLibraryPresent, String manufacturer) {
        return firmwareLibraryPresent && "Hisilicon".equalsIgnoreCase(manufacturer);
    }
}
