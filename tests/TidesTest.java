package io.freemytv;

/** The tide card's numbers: turning points from hourly levels, the city's day, and places without a sea. */
public final class TidesTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static final long MIDNIGHT = 1798426800L;   // 2026-12-28 00:00 in Santos (UTC-3)
    private static final int SANTOS = -3 * 3600;

    private static Tides tides(double... level) {
        long[] at = new long[level.length];
        for (int i = 0; i < at.length; i++) at[i] = MIDNIGHT + i * 3600L;
        return Tides.of(at, level, SANTOS);
    }

    private static long hour(double h) {
        return MIDNIGHT * 1000 + Math.round(h * 3_600_000);
    }

    public static void main(String[] args) {
        double nan = Double.NaN;
        check(tides(nan, nan, nan, nan) == null && tides() == null && tides(nan, 0.1, 0.2, nan) == null, "no sea");

        // A 12-hour tide with its high at 3:20: the hourly numbers peak at 3:00.
        double[] wave = new double[72];
        for (int i = 0; i < wave.length; i++) wave[i] = Math.cos((i - 10 / 3.0) * Math.PI / 6);
        Tides t = tides(wave);
        check(t.turnAt.length == 12, "twelve turns in three days, not " + t.turnAt.length);
        for (int i = 0; i < t.turnAt.length; i++) {
            check(t.turnHigh[i] == (i % 2 == 0), "highs and lows alternate");
            check(Math.abs(t.turnAt[i] - hour(10 / 3.0 + 6 * i)) < 5 * 60_000, "turn " + i + " within 5 minutes");
            check(Math.abs(Math.abs(t.turnLevel[i]) - 1) < 0.02, "turn " + i + " at its height");
        }
        check(t.next(true, hour(3)) == 0 && t.next(true, hour(4)) == 2 && t.next(false, hour(4)) == 1, "the next ones");
        check(t.next(true, hour(71)) == -1, "none left");

        // Santos as Open-Meteo gave it: two equal hours at a high (4:30), and a small second high at 9:00.
        Tides s = tides(-0.60, -0.48, -0.15, 0.21, 0.42, 0.42, 0.31, 0.24, 0.28, 0.32, 0.23, 0.02, -0.17, -0.16, 0.09);
        check(s.turnAt.length == 4 && s.turnHigh[0] && !s.turnHigh[1] && s.turnHigh[2] && !s.turnHigh[3], "Santos' turns");
        check(s.turnAt[0] == hour(4.5), "between two equal hours");

        check(tides(0.30, 0.32, 0.30, 0.31, 0.29, 0.31).turnAt.length == 0, "ripples aren't tides");
        check(tides(0.9, 0.5, 0.1, 0.5).turnAt.length == 1, "the first hour isn't a high");

        check(t.day(hour(0)) == 0 && t.day(hour(23.9)) == 0 && t.day(hour(24)) == 24, "the city's day");
        check(t.day(hour(48)) == -1 && t.day(hour(-1)) == -1, "only whole days");
        check(Math.abs(t.levelAt(hour(5)) - wave[5]) < 1e-9 && Math.abs(t.levelAt(hour(5.5)) - Math.cos((5.5 - 10 / 3.0) * Math.PI / 6)) < 0.02,
                "the level now");

        check(Tides.around(hour(3.4)) == hour(3 + 20 / 60.0) && Tides.around(hour(3.43)) == hour(3.5), "to 10 minutes");
        System.out.println("Tides: OK");
    }
}
