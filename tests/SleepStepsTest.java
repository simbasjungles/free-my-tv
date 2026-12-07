package io.freemytv;

public final class SleepStepsTest {
    public static void main(String[] args) {
        // From off, one press per time, and the press after the last turns it off (#401).
        int left = 0;
        int[] want = {5, 10, 15, 30, 60, 90, 0, 5};
        for (int w : want) {
            left = SleepSteps.after(left);
            check(left == w, "press gives " + left + ", not " + w);
        }
        // A timer that ran down a little, or one set on the Sleep Timer screen: the next time after what's left.
        check(SleepSteps.after(4) == 5, "4 min left");
        check(SleepSteps.after(8) == 10, "8 min left");
        check(SleepSteps.after(20) == 30, "20 min left");
        check(SleepSteps.after(45) == 60, "45 min left");
        check(SleepSteps.after(89) == 90, "89 min left");
        check(SleepSteps.after(120) == 0, "2 h left");
        check(SleepSteps.after(240) == 0, "4 h left");
        System.out.println("SleepSteps tests passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
