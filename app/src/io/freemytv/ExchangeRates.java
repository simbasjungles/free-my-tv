package io.freemytv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional daily FX reference rates from frankfurter.dev (no API key). Completely dormant unless the user configures
 * currencies in config.properties (`rates=USD,EUR,GBP`) or Settings -> Home Settings -> Exchange rates.
 */
final class ExchangeRates {
    private ExchangeRates() {}

    static final class Rate {
        final String code;
        final double price;
        final double changePct;

        Rate(String code, double price, double changePct) {
            this.code = code;
            this.price = price;
            this.changePct = changePct;
        }
    }

    private static final long REFRESH_MS = 6 * 60 * 60_000L;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static volatile List<Rate> rates = Collections.emptyList();
    private static volatile String loadedFor = "";
    private static volatile long fetchedAt;
    private static volatile boolean fetching;

    static String[] codes() {
        String raw = Prefs.rates();
        if (raw.isEmpty()) return new String[0];
        List<String> out = new ArrayList<>();
        for (String part : raw.split("[,\\s]+")) {
            String code = part.trim().toUpperCase(Locale.ROOT);
            if (code.matches("[A-Z]{3}") && !out.contains(code) && out.size() < 4) out.add(code);
        }
        return out.toArray(new String[0]);
    }

    static boolean active() {
        return codes().length > 0;
    }

    static List<Rate> current() {
        return active() ? rates : Collections.<Rate>emptyList();
    }

    static void refreshIfStale(Context c, Runnable onUpdated) {
        String[] list = codes();
        if (list.length == 0) {
            rates = Collections.emptyList();
            loadedFor = "";
            return;
        }
        String base = Place.currency();
        String sig = String.join(",", list) + ">" + base;
        SharedPreferences sp = c.getApplicationContext().getSharedPreferences("fx_rates", Context.MODE_PRIVATE);
        if (!sig.equals(loadedFor)) {
            loadedFor = sig;
            fetchedAt = sp.getLong("at_" + sig, 0);
            String cached = sp.getString("body_" + sig, "");
            if (!cached.isEmpty()) parse(cached, list, base);
        }
        long now = System.currentTimeMillis();
        if (fetching || (now - fetchedAt < REFRESH_MS && now >= fetchedAt)) return;
        fetching = true;
        final String fSig = sig;
        final String[] fList = list;
        IO.execute(() -> {
            try {
                SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                String from = day.format(new Date(System.currentTimeMillis() - 10L * 24 * 60 * 60_000L));
                JSONObject all = new JSONObject();
                for (String code : fList) {
                    if (code.equalsIgnoreCase(base)) continue;
                    String json = get("https://api.frankfurter.dev/v1/" + from + "..?base=" + code + "&symbols=" + base);
                    all.put(code, new JSONObject(json));
                }
                String body = all.toString();
                parse(body, fList, base);
                fetchedAt = System.currentTimeMillis();
                sp.edit().putString("body_" + fSig, body).putLong("at_" + fSig, fetchedAt).apply();
                if (onUpdated != null) onUpdated.run();
            } catch (Exception e) {
                fetchedAt = System.currentTimeMillis() - REFRESH_MS + 5 * 60_000L;   // retry in 5 min
                AppLog.w("fx rates: " + e.getMessage());
            } finally {
                fetching = false;
            }
        });
    }

    static void invalidate() {
        loadedFor = "";
        fetchedAt = 0;
    }

    private static void parse(String body, String[] list, String base) {
        try {
            JSONObject all = new JSONObject(body);
            List<Rate> out = new ArrayList<>();
            for (String code : list) {
                JSONObject o = all.optJSONObject(code);
                JSONObject map = o == null ? null : o.optJSONObject("rates");
                if (map == null) continue;
                List<String> days = new ArrayList<>();
                Iterator<String> it = map.keys();
                while (it.hasNext()) days.add(it.next());
                if (days.isEmpty()) continue;
                Collections.sort(days);
                JSONObject latestObj = map.optJSONObject(days.get(days.size() - 1));
                double price = latestObj == null ? Double.NaN : latestObj.optDouble(base, Double.NaN);
                if (Double.isNaN(price)) continue;
                double pct = 0;
                if (days.size() >= 2) {
                    JSONObject prevObj = map.optJSONObject(days.get(days.size() - 2));
                    double prev = prevObj == null ? Double.NaN : prevObj.optDouble(base, Double.NaN);
                    if (!Double.isNaN(prev) && prev > 0) pct = 100.0 * (price - prev) / prev;
                }
                out.add(new Rate(code, price, pct));
            }
            if (!out.isEmpty()) rates = out;
        } catch (Exception ignored) {
        }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(8000);
        try {
            if (conn.getResponseCode() != 200) throw new java.io.IOException("HTTP " + conn.getResponseCode());
            try (InputStream is = conn.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) >= 0) bos.write(buf, 0, n);
                return bos.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            conn.disconnect();
        }
    }
}
