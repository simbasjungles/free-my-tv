package io.freemytv;

/**
 * Philips' Google TV remotes send the same six buttons as one of two sets of key codes. Remote Buttons has one row per
 * button, keyed by TP Vision's own numbers (65OLED910, "Philips Google TV TA5", Android 14). The 32PHG6918's remote
 * (MStar IR receiver, Vendor_3697_Product_0001.kl, Android 14, #437) sends Android's codes for them instead.
 */
final class PhilipsRemote {
    private PhilipsRemote() {}

    static final int SETTINGS = 811, APPS = 816, GUIDE = 172, NETFLIX = 475, YOUTUBE = 781, PRIME = 788;

    /** The row's key for a key from either remote (TV Guide is GUIDE on both); any other key as it came. */
    static int row(int key) {
        switch (key) {
            case 83: return SETTINGS;    // NOTIFICATION, the gear
            case 284: return APPS;       // ALL_APPS, the grid
            case 265: return NETFLIX;    // STEM_1
            case 190: return YOUTUBE;    // BUTTON_3
            case 206: return PRIME;      // 3D_MODE
            default: return key;
        }
    }
}
