package io.freemytv;

import android.os.SystemClock;

/**
 * Burn-in protection for the screens that stay still: the text, icons and cards step a few pixels every minute and a
 * half, around where they rest, so no bright edge stays on the same pixels of an OLED or plasma panel for hours. The
 * backgrounds don't move: they are gradients and photos, which are large and change on their own.
 * Off until Home Settings' "Burn-in protection" turns it on (Prefs.burnIn): most TVs are LCDs, where a home screen
 * that jumps every 90 s is all there is to it, and OLED TVs shift their own picture.
 */
final class BurnIn {
    /** How long each position holds. */
    private static final long STEP_MS = 90_000;
    /** The furthest a step goes from the resting place on each axis, in 1080p pixels. */
    private static final int REACH = 5;
    /** The positions, in 1080p pixels (scaled with the screen): a small ring around the resting place, then the next
     *  step goes round it rather than back and forth. */
    private static final int[][] STEPS = {
            {0, 0}, {REACH, 0}, {REACH, REACH}, {0, REACH}, {-REACH, REACH}, {-REACH, 0}, {-REACH, -REACH}, {0, -REACH},
            {REACH, -REACH}
    };

    private BurnIn() {}

    /** Which position holds now; always the resting place (0) while the protection is off. */
    static int step() {
        return Prefs.burnIn() ? (int) ((SystemClock.uptimeMillis() / STEP_MS) % STEPS.length) : 0;
    }

    /** A step's place at this screen's scale, in whole pixels: half a pixel would blur the text and the logos, which
     *  are drawn pixel for pixel (a 720p UI scales 5 to 3.33). */
    static int x(int step, float k) {
        return Math.round(STEPS[step][0] * k);
    }

    static int y(int step, float k) {
        return Math.round(STEPS[step][1] * k);
    }

    /** The furthest a step goes on this screen, in pixels; 0 while the protection is off. */
    static int reach(float k) {
        return Prefs.burnIn() ? Math.round(REACH * k) : 0;
    }
}
