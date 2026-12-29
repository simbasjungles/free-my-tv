package io.freemytv;

import java.util.Arrays;

/**
 * The sea level Open-Meteo models for the city, hour by hour, and what the tide card says of it: the next high and low
 * and today's curve. Plain Java, so tests/TidesTest.java can run it on a computer.
 */
final class Tides {
    private static final long HOUR = 3_600_000L, DAY = 24 * HOUR;
    /** A rise or fall smaller than this (metres) is the model's ripple, not a tide. */
    private static final double RIPPLE = 0.05;

    /** Hours from the city's midnight (epoch ms) and the level at each, in metres from the mean sea level. */
    final long[] at;
    final double[] level;
    /** The turning points, in time order: when, how high, and whether each is a high. */
    final long[] turnAt;
    final double[] turnLevel;
    final boolean[] turnHigh;
    private final long offset;

    private Tides(long[] at, double[] level, long offset) {
        this.at = at;
        this.level = level;
        this.offset = offset;
        int n = level.length, turns = 0;
        long[] when = new long[n];
        double[] height = new double[n];
        boolean[] high = new boolean[n];
        int top = 0, bottom = 0, way = 0;   // the extremes since the last turn, and which way the sea goes (0: not known yet)
        for (int i = 1; i < n; i++) {
            if (level[i] > level[top]) top = i;
            if (level[i] < level[bottom]) bottom = i;
            boolean fell = way >= 0 && level[top] - level[i] >= RIPPLE, rose = way <= 0 && level[i] - level[bottom] >= RIPPLE;
            if (!fell && !rose) continue;
            int turn = fell ? top : bottom;
            if (turn > 0) {   // the first hour isn't a turn: nothing says what came before it
                double a = level[turn - 1], b = level[turn], c = level[turn + 1], bend = a - 2 * b + c;
                double shift = bend == 0 ? 0 : 0.5 * (a - c) / bend;   // the top of the parabola through the three hours
                when[turns] = at[turn] + Math.round(shift * HOUR);
                height[turns] = b - 0.25 * (a - c) * shift;
                high[turns++] = fell;
            }
            way = fell ? -1 : 1;
            top = bottom = i;
        }
        turnAt = Arrays.copyOf(when, turns);
        turnLevel = Arrays.copyOf(height, turns);
        turnHigh = Arrays.copyOf(high, turns);
    }

    /** From the answer's hours (epoch seconds; NaN where it has none); null where there is no sea. */
    static Tides of(long[] seconds, double[] level, int offsetSeconds) {
        int from = 0, to;
        while (from < level.length && Double.isNaN(level[from])) from++;
        for (to = from; to < level.length && !Double.isNaN(level[to]); ) to++;
        if (to - from < 3) return null;
        long[] at = new long[to - from];
        for (int i = 0; i < at.length; i++) at[i] = seconds[from + i] * 1000;
        return new Tides(at, Arrays.copyOfRange(level, from, to), offsetSeconds * 1000L);
    }

    /** The next high (or low) after `now`: its place in the turn arrays, or -1. */
    int next(boolean high, long now) {
        for (int i = 0; i < turnAt.length; i++) if (turnHigh[i] == high && turnAt[i] > now) return i;
        return -1;
    }

    /** The city's midnight before `now`. */
    long dayStart(long now) {
        return Math.floorDiv(now + offset, DAY) * DAY - offset;
    }

    /** The hour the city's day of `now` starts at (24 more follow it), or -1 when the forecast hasn't the whole day. */
    int day(long now) {
        int i = Arrays.binarySearch(at, dayStart(now));
        return i >= 0 && i + 24 < at.length ? i : -1;
    }

    /** How the level changes per hour at `i`: the curve's slope there. */
    double slope(int i) {
        int a = Math.max(0, i - 1), b = Math.min(level.length - 1, i + 1);
        return (level[b] - level[a]) / (b - a);
    }

    /** The level at `now`, on the same curve the card draws (`now` within the forecast). */
    double levelAt(long now) {
        int i = (int) Math.max(0, Math.min(level.length - 2, (now - at[0]) / HOUR));
        double t = Math.max(0, Math.min(1, (now - at[i]) / (double) HOUR)), u = 1 - t;
        double c1 = level[i] + slope(i) / 3, c2 = level[i + 1] - slope(i + 1) / 3;
        return u * u * u * level[i] + 3 * u * u * t * c1 + 3 * u * t * t * c2 + t * t * t * level[i + 1];
    }

    /** To the nearest 10 minutes: hourly numbers say no more than that. */
    static long around(long at) {
        long step = 10 * 60_000L;
        return Math.floorDiv(at + step / 2, step) * step;
    }
}
