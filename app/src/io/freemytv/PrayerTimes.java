package io.freemytv;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Offline daily Islamic prayer times calculator (zero network calls) supporting 6 standard calculation methods:
 * MWL, ISNA, Karachi, Umm al-Qura, Egyptian, and Kemenag (Indonesia), with optional Hanafi Asr.
 */
final class PrayerTimes {
    private PrayerTimes() {}

    static final String[] METHODS = {"karachi", "mwl", "isna", "ummalqura", "egypt", "kemenag"};
    static final String[] NAMES = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha"};

    /** {fajrAngle, ishaAngle (<=0 means fixed minutes after Maghrib), ishaMinutes, ihtiyatMinutes}. */
    private static double[] params(String method) {
        if ("mwl".equals(method)) return new double[] {18.0, 17.0, 0, 0};
        if ("isna".equals(method)) return new double[] {15.0, 15.0, 0, 0};
        if ("ummalqura".equals(method)) return new double[] {18.5, 0, 90, 0};
        if ("egypt".equals(method)) return new double[] {19.5, 17.5, 0, 0};
        if ("kemenag".equals(method)) return new double[] {20.0, 18.0, 0, 2};
        // Karachi (University of Islamic Sciences)
        return new double[] {18.0, 18.0, 0, 0};
    }

    static String methodLabel(String method) {
        if ("mwl".equals(method)) return "MWL";
        if ("isna".equals(method)) return "ISNA";
        if ("ummalqura".equals(method)) return "Umm al-Qura";
        if ("egypt".equals(method)) return "Egyptian";
        if ("kemenag".equals(method)) return "Kemenag";
        return "Karachi";
    }

    static String name(int i) {
        switch (i) {
            case 0: return Ui.tr("Fajr");
            case 1: return Ui.tr("Dhuhr");
            case 2: return Ui.tr("Asr");
            case 3: return Ui.tr("Maghrib");
            default: return Ui.tr("Isha");
        }
    }

    /** Today's five prayer times (epoch ms) at the place in the TV's time zone; `dayOffset` = 1 for tomorrow. */
    static long[] times(double lat, double lon, String method, boolean hanafi, long now, int dayOffset) {
        double[] pr = params(method);
        double fajrAngle = pr[0], ishaAngle = pr[1], ishaMin = pr[2], safety = pr[3];
        double shadowFactor = hanafi ? 2.0 : 1.0;

        TimeZone zone = TimeZone.getDefault();
        Calendar day = Calendar.getInstance(zone);
        day.setTimeInMillis(now);
        day.add(Calendar.DAY_OF_MONTH, dayOffset);
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        long midnight = day.getTimeInMillis();
        double tz = zone.getOffset(midnight + 12 * 3_600_000L) / 3_600_000.0;
        double jd = julian(day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH)) - lon / 360.0;

        double[] t = {5, 12, 15, 18, 19.5};
        for (int pass = 0; pass < 2; pass++) {
            double[] next = new double[5];
            next[0] = noon(jd, t[0], tz, lon) - arc(jd, t[0], lat, fajrAngle);
            next[1] = noon(jd, t[1], tz, lon);
            next[2] = noon(jd, t[2], tz, lon) + asrArc(jd, t[2], lat, shadowFactor);
            next[3] = noon(jd, t[3], tz, lon) + arc(jd, t[3], lat, 0.833);
            next[4] = ishaMin > 0 ? next[3] + ishaMin / 60.0 : noon(jd, t[4], tz, lon) + arc(jd, t[4], lat, ishaAngle);
            t = next;
        }
        long[] out = new long[5];
        for (int i = 0; i < 5; i++) {
            double extra = "kemenag".equals(method) && (i == 1 || i == 3) ? 3.0 : safety;
            double minutes = Math.ceil(t[i] * 60.0 + extra);
            out[i] = midnight + Math.round(minutes) * 60_000L;
        }
        return out;
    }

    /** Returns {prayerIndex (0..4), epochMs} for the next prayer from now. */
    static long[] next(double lat, double lon, String method, boolean hanafi, long now) {
        long[] today = times(lat, lon, method, hanafi, now, 0);
        for (int i = 0; i < 5; i++) if (today[i] > now) return new long[] {i, today[i]};
        return new long[] {0, times(lat, lon, method, hanafi, now, 1)[0]};
    }

    private static double julian(int year, int month, int day) {
        if (month <= 2) {
            year -= 1;
            month += 12;
        }
        double a = Math.floor(year / 100.0), b = 2 - a + Math.floor(a / 4);
        return Math.floor(365.25 * (year + 4716)) + Math.floor(30.6001 * (month + 1)) + day + b - 1524.5;
    }

    private static double[] sun(double jd) {
        double d = jd - 2451545.0;
        double g = fix(357.529 + 0.98560028 * d, 360), q = fix(280.459 + 0.98564736 * d, 360);
        double l = fix(q + 1.915 * sin(g) + 0.020 * sin(2 * g), 360);
        double e = 23.439 - 0.00000036 * d;
        double ra = fix(atan2(cos(e) * sin(l), cos(l)) / 15.0, 24);
        return new double[] {asin(sin(e) * sin(l)), q / 15.0 - ra};
    }

    private static double noon(double jd, double hour, double tz, double lon) {
        double eqt = sun(jd + hour / 24.0)[1];
        return fix(12 - eqt, 24) + tz - lon / 15.0;
    }

    private static double arc(double jd, double hour, double lat, double angle) {
        double decl = sun(jd + hour / 24.0)[0];
        double v = (-sin(angle) - sin(decl) * sin(lat)) / (cos(decl) * cos(lat));
        return acos(Math.max(-1, Math.min(1, v))) / 15.0;
    }

    private static double asrArc(double jd, double hour, double lat, double shadowFactor) {
        double decl = sun(jd + hour / 24.0)[0];
        double angle = -Math.toDegrees(Math.atan(1.0 / (shadowFactor + Math.tan(Math.toRadians(Math.abs(lat - decl))))));
        return arc(jd, hour, lat, angle);
    }

    private static double fix(double v, double range) {
        v = v - range * Math.floor(v / range);
        return v < 0 ? v + range : v;
    }

    private static double sin(double d) { return Math.sin(Math.toRadians(d)); }
    private static double cos(double d) { return Math.cos(Math.toRadians(d)); }
    private static double asin(double v) { return Math.toDegrees(Math.asin(v)); }
    private static double acos(double v) { return Math.toDegrees(Math.acos(v)); }
    private static double atan2(double y, double x) { return Math.toDegrees(Math.atan2(y, x)); }
}
