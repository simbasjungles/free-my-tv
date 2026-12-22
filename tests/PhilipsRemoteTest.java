package io.freemytv;

public final class PhilipsRemoteTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        // The 32PHG6918's remote (#437): Android's codes become the rows read on the 65OLED910.
        check(PhilipsRemote.row(83) == 811, "gear (NOTIFICATION) is the Settings row");
        check(PhilipsRemote.row(284) == 816, "grid (ALL_APPS) is the All Apps row");
        check(PhilipsRemote.row(265) == 475, "STEM_1 is the Netflix row");
        check(PhilipsRemote.row(190) == 781, "BUTTON_3 is the YouTube row");
        check(PhilipsRemote.row(206) == 788, "206 is the Prime Video row");
        check(PhilipsRemote.row(172) == PhilipsRemote.GUIDE, "TV Guide is GUIDE on both remotes");
        // The 65OLED910's own codes stay as they are.
        for (int key : new int[] {811, 816, 172, 475, 781, 788}) {
            check(PhilipsRemote.row(key) == key, "TP Vision's code is its own row: " + key);
        }
        // Home, Back, the arrows, OK, volume, mute, power, Menu, Settings, Input and the other BUTTON_n are no row.
        int[] rows = {811, 816, 172, 475, 781, 788};
        for (int key : new int[] {3, 4, 19, 20, 21, 22, 23, 24, 25, 26, 66, 82, 164, 176, 178, 188, 189, 191, 196, 197,
                198, 203, 264, 266, 285, 288}) {
            check(PhilipsRemote.row(key) == key, "unrelated key stays as it came: " + key);
            for (int row : rows) check(PhilipsRemote.row(key) != row, "unrelated key is no row: " + key);
        }
        System.out.println("PhilipsRemote: " + assertions + " assertions passed");
    }
}
