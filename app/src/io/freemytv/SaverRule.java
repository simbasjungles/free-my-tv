package io.freemytv;

/**
 * Whether the screensaver can start on this TV, and why not. Pure Java, with no Android in it, so tests/SaverRuleTest.java
 * runs it on a computer (tools/test-saver.sh); Capabilities reads the three facts and asks here.
 */
final class SaverRule {
    private SaverRule() {}

    /** The screensaver can start. */
    static final int OK = 0;
    /** The TV is kept awake (stay_on_while_plugged_in, #451), or this build has no screensaver: none ever starts. */
    static final int STAY_AWAKE = 1;
    /** The firmware has dreams off (config_dreamsSupported=false, #588 on a CVTE): no app's screensaver starts. */
    static final int FIRMWARE = 2;

    /**
     * The TV's own choice first (the build's switch, then stay awake), then the firmware. Every argument is a fact read
     * by Capabilities, and an unknown framework counts as supported (Capabilities reads it fail-open).
     */
    static int state(boolean configOn, boolean stayAwake, boolean dreamsSupported) {
        if (!configOn || stayAwake) return STAY_AWAKE;
        return dreamsSupported ? OK : FIRMWARE;
    }
}
