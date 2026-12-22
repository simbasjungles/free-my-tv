package io.freemytv;

/**
 * The times a remote button set to Sleep Timer steps through (Settings > Remote Buttons, #401): shorter than the
 * Sleep Timer screen's list, since every press is one step, and the press after the last turns the timer off.
 */
final class SleepSteps {
    private SleepSteps() {}

    static final int[] MINUTES = {5, 10, 15, 30, 60, 90};

    /** The first time longer than the minutes left (0 when the timer is off); 0, off, when none is. */
    static int after(int left) {
        for (int m : MINUTES) if (m > left) return m;
        return 0;
    }
}
