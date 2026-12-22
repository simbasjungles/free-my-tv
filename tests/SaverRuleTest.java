package io.freemytv;

public final class SaverRuleTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        // Supported firmware, not kept awake: the screensaver can start (identical to before #588).
        check(SaverRule.state(true, false, true) == SaverRule.OK, "supported, awake-able must be OK");

        // Firmware with dreams off: FIRMWARE, whatever else says, when the TV is not kept awake.
        check(SaverRule.state(true, false, false) == SaverRule.FIRMWARE, "dreams off must be FIRMWARE");

        // Kept awake: STAY_AWAKE, and it wins over the firmware reason (the first reason the person can act on).
        check(SaverRule.state(true, true, true) == SaverRule.STAY_AWAKE, "kept awake must be STAY_AWAKE");
        check(SaverRule.state(true, true, false) == SaverRule.STAY_AWAKE, "kept awake wins over dreams off");

        // This build has no screensaver: STAY_AWAKE, as the code always answered there.
        check(SaverRule.state(false, false, true) == SaverRule.STAY_AWAKE, "config off must be STAY_AWAKE");
        check(SaverRule.state(false, false, false) == SaverRule.STAY_AWAKE, "config off wins over dreams off");

        // The two reasons are different codes.
        check(SaverRule.STAY_AWAKE != SaverRule.FIRMWARE, "the two reasons must differ");
        check(SaverRule.OK != SaverRule.STAY_AWAKE && SaverRule.OK != SaverRule.FIRMWARE, "OK must differ from both");

        System.out.println("SaverRuleTest: " + assertions + " assertions passed");
    }
}
