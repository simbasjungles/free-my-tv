package io.freemytv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SimpleTimeZone;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional crypto prices (Binance, every 5 min) and weather/sunrise/sunset (Open-Meteo, every 30 min), cached
 * so the screen opens with numbers. The tides (Open-Meteo's marine forecast, hourly) only with Home Settings > Tides on. Only fetched while the home screen or the screensaver is visible (the screen asks).
 * Neither source needs a key. Location and currency come from config.properties.
 */
final class HomeData {
    static final String[] COINS = {"BTC", "ETH", "SOL", "USDT"};
    static final String[] COIN_NAMES = {"Bitcoin", "Ethereum", "Solana", "Dollar"};
    private static final String CURRENCY = Place.currency();
    /** Binance has no pairs in some currencies (INR...) and then refuses the whole request: prices go in dollars instead. */
    private static volatile boolean inDollars;
    /**
     * A currency Binance lists no pairs in (COP, MXN...): the coins are fetched in USDT and converted with the local
     * USDT pair (USDTCOP), which also gives the dollar card its rate. Dollars only when that pair is missing too.
     */
    private static volatile boolean inFx;

    /** Binance quotes dollars as USDT. */
    private static String quote() {
        return CURRENCY.equals("USD") || inFx || inDollars ? "USDT" : CURRENCY;
    }

    /** The pair that turns USDT into the local currency (USDTCOP for Colombia). */
    private static String fxSymbol() { return "USDT" + CURRENCY; }

    /** Home Settings asked for this coin row in dollars (never the dollar row). */
    private static boolean wantsUsd(int i) {
        return i < 3 && "USD".equals(Prefs.coinUnit(i));
    }

    /** The coin rows asked for in dollars, one bit each. */
    private static int wanted() {
        return (wantsUsd(0) ? 1 : 0) | (wantsUsd(1) ? 2 : 0) | (wantsUsd(2) ? 4 : 0);
    }

    /**
     * Whether a coin row can be in dollars on its own: not where the whole card is in dollars already (the TV's
     * currency, or one Binance lists no pairs in), where it would change nothing (#486).
     */
    static boolean dollarsApart(Context c) {
        get(c);   // inDollars comes from the cache
        return !CURRENCY.equals("USD") && !inDollars;
    }

    /** True when the coin row's own unit is dollars (Binance's USDT) and the card's isn't. */
    static boolean unitUsd(int i) {
        return wantsUsd(i) && !CURRENCY.equals("USD") && !inDollars;
    }

    /** The rows in dollars ("U.." is Bitcoin alone); empty when none is, so the cache's key stays the one from before. */
    private static String units() {
        if (!unitUsd(0) && !unitUsd(1) && !unitUsd(2)) return "";
        StringBuilder units = new StringBuilder();
        for (int i = 0; i < 3; i++) units.append(unitUsd(i) ? 'U' : '.');
        return units.toString();
    }

    /** The currency, the fallback mode and the rows' units: a cached body from another one must be fetched again,
     *  not shown. */
    private static String currencyKey() {
        return CURRENCY + (inFx ? "#fx" : inDollars ? "#usd" : "") + units();
    }

    // Both forecasts in one answer, the next 48 hours and today plus 5 days: Home Settings → Forecast switches without
    // asking again, and offline too.
    private static final String WEATHER_QUERY = "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code"
            + "&hourly=temperature_2m,weather_code,is_day&timezone=auto&forecast_days=6&forecast_hours=48";

    private static String weatherPlace() {
        return Prefs.latitude() + "," + Prefs.longitude();
    }

    private static String weatherUrl() {
        return "https://api.open-meteo.com/v1/forecast?latitude=" + Prefs.latitude() + "&longitude=" + Prefs.longitude() + WEATHER_QUERY;
    }
    private static final long PRICES_EVERY = 5 * 60_000L, WEATHER_EVERY = 30 * 60_000L, TIDES_EVERY = 60 * 60_000L;
    /** A place without a sea still has none in an hour: asked again only once a day. */
    private static final long INLAND_EVERY = 24 * 60 * 60_000L;
    interface Listener { void onData(); }

    /** BTC, ETH and SOL; in Brazilian reais or converted from USDT, also the dollar (USDT in local currency). */
    static int coinCount() {
        return Prefs.quotes() ? active().length : 0;
    }

    /** The dollar card shows the USDT rate when there is one to show (reais, or a currency converted from USDT). */
    static boolean dollarRow() {
        return !inDollars && (CURRENCY.equals("BRL") || inFx);
    }

    private static volatile int[] activeCoins;
    private static volatile int activeVersion = -1;
    private static volatile boolean activeInDollars, activeInFx;

    /** Indexes in COINS of the coins the user has on (and that Binance lists in this currency). */
    static int[] active() {
        int[] a = activeCoins;
        boolean dollars = inDollars, fx = inFx;
        if (a != null && activeVersion == Prefs.version && activeInDollars == dollars && activeInFx == fx) return a;
        int n = 0;
        int[] tmp = new int[COINS.length];
        // The dollar only where there's a rate for it, not in dollars: USDTUSDT isn't a pair, and Binance would
        // refuse the whole request.
        boolean dollar = dollarRow();
        for (int i = 0; i < COINS.length; i++) if (Prefs.coin(i) && (i < 3 || dollar)) tmp[n++] = i;
        a = java.util.Arrays.copyOf(tmp, n);
        activeCoins = a;
        activeVersion = Prefs.version;
        activeInDollars = dollars;
        activeInFx = fx;
        return a;
    }

    /** The units (`wanted`) the numbers in memory were asked in. */
    private int heldUnits;

    /**
     * A row whose unit changed (Home Settings; on Android 11 to 12L the screensaver hears of it in another process)
     * holds a number in the other unit: it goes until the new one comes, and never shows under the wrong symbol.
     */
    private void checkUnits() {
        int now = wanted(), changed = now ^ heldUnits;
        if (changed == 0) return;
        heldUnits = now;
        for (int k = 0; k < 3; k++) {
            if ((changed >> k & 1) == 0) continue;
            prices[k] = Double.NaN;
            changes[k] = Double.NaN;
        }
        pricesAt = 0;
    }

    /** Settings changed (city, coins): fetch again now. */
    void settingsChanged() {
        checkUnits();
        pricesAt = 0;
        weatherAt = 0;
        pricesFailedAt = 0;
        weatherFailedAt = 0;
    }

    static String coinName(int i) {
        return i == 3 ? Ui.tr("Dollar") : COIN_NAMES[i];
    }

    /** 0 = raining now, > 0 = hours until the next rain, -1 = none in the next hours. */
    static int rainInHours(Weather w, long now) {
        if (isRain(w.code)) return 0;
        for (int i = 0; i < w.hourCode.size() && i < w.hours.size(); i++) {
            if (!isRain(w.hourCode.get(i))) continue;
            return Math.max(1, Math.round((w.hours.get(i) - now) / 3_600_000f));
        }
        return -1;
    }

    /** WMO drizzle, rain, showers and thunderstorms (snow is not rain). */
    private static boolean isRain(int code) {
        return (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
    }

    /**
     * Binance.com refuses the US (HTTP 451); Binance.US answers the same call in dollars. data-api.binance.vision is
     * Binance's own address for public market data, with Binance.com's pairs on another domain and certificate chain: it
     * answers where a network blocks or intercepts api.binance.com (a TCL and a Mi Box on one network: "Trust anchor for
     * certification path not found", #375). A refusal skips it: the US keeps Binance.US's dollars.
     */
    private static final String VISION = "https://data-api.binance.vision", US = "https://api.binance.us";
    private static final String[] PRICE_HOSTS = {"https://api.binance.com", VISION, US};

    private static String pricesPath() {
        StringBuilder symbols = new StringBuilder();
        int[] coins = active();
        for (int i = 0; i < coins.length; i++) {
            if (inFx && coins[i] == 3) continue;   // the USDT rate below is the dollar's price
            // A row with its own unit in dollars quotes the USDT pair, the one pair every coin lists everywhere;
            // the others quote the card's currency as before.
            symbols.append(symbols.length() == 0 ? "" : ",").append("%22").append(COINS[coins[i]])
                    .append(unitUsd(coins[i]) ? "USDT" : quote()).append("%22");
        }
        if (inFx) symbols.append(symbols.length() == 0 ? "" : ",").append("%22").append(fxSymbol()).append("%22");
        return "/api/v3/ticker/24hr?type=MINI&symbols=%5B" + symbols + "%5D";
    }

    private static String getPrices() throws IOException {
        IOException failed = null;
        for (String host : PRICE_HOSTS) {
            boolean refused = failed != null && "HTTP 451".equals(failed.getMessage());
            if (refused && host.equals(VISION)) continue;
            try {
                return get(host + pricesPath());
            } catch (IOException e) {
                boolean unlisted = "HTTP 400".equals(e.getMessage());
                // Binance.US has only dollar pairs: its error counts only where Binance.com refuses the US (HTTP 451).
                // After a timeout or a 5xx there, its HTTP 400 would put the prices in dollars for good. The other two
                // list the same pairs, so their 400 counts.
                if (failed == null || refused || (unlisted && !host.equals(US))) failed = e;
                // A pair Binance doesn't list (HTTP 400) isn't a refusal: the caller falls back to dollars instead.
                if (unlisted) break;
            }
        }
        throw failed;
    }

    static final class Weather {
        double temp = Double.NaN, max = Double.NaN, min = Double.NaN;
        int code = -1;
        boolean isDay = true;
        long sunrise, sunset;   // today's, in epoch ms
        // Next hours (starting at the next full hour): time, temperature, code and day/night.
        final List<Long> hours = new ArrayList<>();
        final List<Double> hourTemp = new ArrayList<>();
        final List<Integer> hourCode = new ArrayList<>();
        final List<Boolean> hourDay = new ArrayList<>();
        // The next 5 days (from tomorrow): noon of each day on the TV's clock, high, low and code.
        final List<Long> days = new ArrayList<>();
        final List<Double> dayMax = new ArrayList<>();
        final List<Double> dayMin = new ArrayList<>();
        final List<Integer> dayCode = new ArrayList<>();
    }

    private static HomeData instance;

    static synchronized HomeData get(Context c) {
        if (instance == null) instance = new HomeData(c.getApplicationContext());
        return instance;
    }

    final double[] prices = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    /** 24 h change (%), in the same order. */
    final double[] changes = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    volatile long pricesAt, weatherAt;
    volatile Weather weather = new Weather();

    volatile long tidesAt;
    /** The last answer of the marine forecast: null where it had no sea, or failed. `tidesFor` is the place it's for. */
    private volatile Tides tides;
    private volatile String tidesFor = "";
    private volatile boolean fetchingTides;
    private volatile long tidesFailedAt;

    private final SharedPreferences cache;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private volatile boolean fetchingPrices, fetchingWeather;
    private volatile long pricesFailedAt, weatherFailedAt;
    /** The city of the forecast in memory: another process (ScreensaverAlone) can see the city change under it. */
    private volatile String weatherFor = "";

    private HomeData(Context c) {
        cache = c.getSharedPreferences("homedata", Context.MODE_PRIVATE);
        inDollars = CURRENCY.equals(cache.getString("dollarsFor", ""));
        inFx = !inDollars && CURRENCY.equals(cache.getString("fxFor", ""));
        heldUnits = wanted();   // the cache below is for these units, or isn't read
        try {
            if (Prefs.quotes() && currencyKey().equals(cache.getString("pricesFor", ""))) {
                String p = cache.getString("prices", null);
                if (p != null) parsePrices(p);
                pricesAt = cache.getLong("pricesAt", 0);
            }
            String w = cache.getString("weather", null);
            // The cached forecast is for the city it was fetched for; another city means fetch again.
            if (w != null && weatherPlace().equals(cache.getString("weatherPlace", ""))) {
                weather = parseWeather(w);
                // Fetched with another query (an older version): shown, and fetched again now.
                weatherAt = WEATHER_QUERY.equals(cache.getString("weatherQuery", "")) ? cache.getLong("weatherAt", 0) : 0;
                weatherFor = weatherPlace();
            }
        } catch (Exception ignored) {}
        try {
            String t = cache.getString("tides", null);
            if (t != null) {
                tides = parseTides(t);
                tidesAt = cache.getLong("tidesAt", 0);
                tidesFor = cache.getString("tidesPlace", "");
            }
        } catch (Exception ignored) {}
        // As for the picks: a fetch made before the Wi-Fi is up (the TV just started) is tried again when it comes.
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            if (cm != null) cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    tidesFailedAt = 0;   // the home screen asks again within the minute
                    if (pricesFailedAt == 0 && weatherFailedAt == 0) return;
                    pricesFailedAt = 0;
                    weatherFailedAt = 0;
                    main.postDelayed(HomeData.this::refreshIfStale, 2000);
                }
            });
        } catch (RuntimeException e) {
            AppLog.w("weather: no network callback: " + e.getMessage());
        }
    }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    /** Fetches whatever is stale. The screen calls this when it appears and every minute while it's visible. */
    void refreshIfStale() {
        checkUnits();
        long now = System.currentTimeMillis();
        // A negative age (the TV's clock went back) counts as stale: otherwise the data would freeze.
        if (!fetchingPrices && coinCount() > 0 && (now - pricesAt > PRICES_EVERY || now < pricesAt) && !failedRecently(pricesFailedAt, now)) {
            fetchingPrices = true;
            io.execute(() -> {
                try {
                    String body;
                    int asked = wanted();
                    // Binance refuses the whole request for a currency it lists no pairs in (HTTP 400): the coins are
                    // fetched in USDT and converted with USDT<currency> first, and only in dollars when that's missing too.
                    while (true) {
                        try {
                            body = getPrices();
                            break;
                        } catch (IOException e) {
                            if (inDollars || CURRENCY.equals("USD") || !"HTTP 400".equals(e.getMessage())) throw e;
                            if (!inFx) {
                                inFx = true;
                                AppLog.w("prices: no " + CURRENCY + " pairs, converting from USDT (" + fxSymbol() + ")");
                            } else {
                                inFx = false;   // dollars: the next request no longer asks for USDT<currency>
                                inDollars = true;
                                cache.edit().putString("dollarsFor", CURRENCY).apply();
                                AppLog.w("prices: no " + CURRENCY + " or " + fxSymbol() + " pairs, using dollars");
                            }
                        }
                    }
                    if (!inDollars && !inFx && !CURRENCY.equals("USD") && halted(body, System.currentTimeMillis())) {
                        // Not saved, unlike a currency Binance doesn't list: the market may open again (next start).
                        inDollars = true;
                        AppLog.w("prices: Binance has halted its " + CURRENCY + " pairs, using dollars");
                        body = getPrices();
                    }
                    parsePrices(body);
                    // A row's unit changed while Binance answered: this answer has its other pair, so ask again.
                    pricesAt = asked == wanted() ? System.currentTimeMillis() : 0;
                    cache.edit().putString("prices", body).putLong("pricesAt", pricesAt)
                            .putString("pricesFor", currencyKey())
                            .putString("fxFor", inFx ? CURRENCY : cache.getString("fxFor", "")).apply();
                    notifyListeners();
                } catch (Exception e) {
                    pricesFailedAt = System.currentTimeMillis();
                    AppLog.w("prices: " + e.getMessage());
                } finally {
                    fetchingPrices = false;
                }
            });
        }
        boolean moved = !weatherPlace().equals(weatherFor);
        if (!fetchingWeather && (moved || now - weatherAt > WEATHER_EVERY || now < weatherAt) && !failedRecently(weatherFailedAt, now)) {
            fetchingWeather = true;
            io.execute(() -> {
                try {
                    String place = weatherPlace();
                    String body = get(weatherUrl());
                    weather = parseWeather(body);
                    weatherAt = System.currentTimeMillis();
                    weatherFor = place;
                    cache.edit().putString("weather", body).putLong("weatherAt", weatherAt).putString("weatherPlace", place)
                            .putString("weatherQuery", WEATHER_QUERY).apply();
                    notifyListeners();
                } catch (Exception e) {
                    weatherFailedAt = System.currentTimeMillis();
                    AppLog.w("weather: " + e.getMessage());
                } finally {
                    fetchingWeather = false;
                }
            });
        }
    }

    /** The tides to show: null while off, for another city, after an answer that failed or without a sea. */
    Tides tides() {
        return Prefs.tides() && tidesFor.equals(weatherPlace()) ? tides : null;
    }

    /** The marine forecast has no sea at this city (known only once it was asked). */
    boolean inland() {
        return Prefs.tides() && tidesAt != 0 && tidesFailedAt == 0 && tides == null && tidesFor.equals(weatherPlace());
    }

    /**
     * The marine forecast, only with Home Settings > Tides on, once an hour at most (settings changes don't ask again, only
     * another city does). Apart from the weather: whatever comes back, or doesn't, changes nothing but the tide card.
     */
    void refreshTides() {
        long now = System.currentTimeMillis();
        String place = weatherPlace();
        long age = now - tidesAt;
        boolean stale = !place.equals(tidesFor) || age < 0 || age > (inland() ? INLAND_EVERY : TIDES_EVERY);
        if (!Prefs.tides() || fetchingTides || !stale || failedRecently(tidesFailedAt, now)) return;
        fetchingTides = true;
        String url = "https://marine-api.open-meteo.com/v1/marine?latitude=" + Prefs.latitude() + "&longitude=" + Prefs.longitude()
                + "&hourly=sea_level_height_msl&timezone=auto&timeformat=unixtime&forecast_days=3";
        io.execute(() -> {
            try {
                String body = get(url);
                tides = parseTides(body);
                tidesAt = System.currentTimeMillis();
                tidesFailedAt = 0;
                tidesFor = place;
                cache.edit().putString("tides", body).putLong("tidesAt", tidesAt).putString("tidesPlace", place).apply();
            } catch (Exception e) {
                tides = null;
                tidesAt = 0;
                tidesFailedAt = System.currentTimeMillis();
                AppLog.w("tides: " + e.getMessage());
            } finally {
                fetchingTides = false;
            }
            notifyListeners();
        });
    }

    private static Tides parseTides(String body) throws Exception {
        JSONObject o = new JSONObject(body), hourly = o.getJSONObject("hourly");
        JSONArray times = hourly.getJSONArray("time"), levels = hourly.getJSONArray("sea_level_height_msl");
        long[] at = new long[times.length()];
        double[] level = new double[at.length];
        for (int i = 0; i < at.length; i++) {
            at[i] = times.getLong(i);
            level[i] = levels.isNull(i) ? Double.NaN : levels.getDouble(i);
        }
        return Tides.of(at, level, o.getInt("utc_offset_seconds"));
    }

    private static boolean failedRecently(long at, long now) {
        return at != 0 && now >= at && now - at < 2 * 60_000L;
    }

    private void notifyListeners() {
        main.post(() -> { for (Listener l : new ArrayList<>(listeners)) l.onData(); });
    }

    /**
     * A pair with no trade for a day: Binance halted it and keeps answering with the frozen last price (its AUD pairs
     * since 2026-10-06, BTC at AUD 37,000 for AUD 115,000).
     */
    static boolean halted(String body, long now) throws Exception {
        JSONArray list = new JSONArray(body);
        for (int i = 0; i < list.length(); i++) {
            long close = list.getJSONObject(i).optLong("closeTime", 0);
            if (close > 0 && now - close > 24 * 60 * 60_000L) return true;
        }
        return false;
    }

    private void parsePrices(String body) throws Exception {
        JSONArray list = new JSONArray(body);
        String quote = quote();
        int found = 0;
        double fx = Double.NaN, fxOpen = Double.NaN;
        boolean[] got = new boolean[COINS.length];
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.getJSONObject(i);
            String symbol = o.getString("symbol");
            if (inFx && symbol.equals(fxSymbol())) {
                fx = Double.parseDouble(o.optString("lastPrice", o.optString("price", "NaN")));
                fxOpen = Double.parseDouble(o.optString("openPrice", "NaN"));
                continue;
            }
            for (int k = 0; k < COINS.length; k++) {
                if (!symbol.equals(COINS[k] + (unitUsd(k) ? "USDT" : quote))) continue;
                found++;
                double last = Double.parseDouble(o.optString("lastPrice", o.optString("price", "NaN")));
                double open = Double.parseDouble(o.optString("openPrice", "NaN"));
                prices[k] = last;
                changes[k] = open > 0 ? (last - open) / open * 100 : Double.NaN;
                got[k] = true;
            }
        }
        if (inFx) {
            // The coins came in USDT: the local pair turns them into the currency (and is the dollar card's rate).
            // A row whose own unit is dollars stays at its USDT price: that is the dollars it asks for.
            if (Double.isNaN(fx) || fx <= 0) throw new Exception("no " + fxSymbol() + " rate");
            for (int k = 0; k < 3; k++) if (got[k] && !unitUsd(k)) prices[k] *= fx;
            prices[3] = fx;
            changes[3] = fxOpen > 0 ? (fx - fxOpen) / fxOpen * 100 : Double.NaN;
        } else if (found == 0) {
            pricesAt = 0;   // cached in another currency (config changed): fetch again
        }
    }

    private static Weather parseWeather(String body) throws Exception {
        JSONObject o = new JSONObject(body);
        // Open-Meteo writes every time at the place's offset of now, even past a DST change (Berlin's sunrise after the
        // change still reads 07:51 at GMT+2): read them at that offset, as LG and Samsung do, not by the zone's rules.
        TimeZone zone = o.has("utc_offset_seconds") ? new SimpleTimeZone(o.getInt("utc_offset_seconds") * 1000, "GMT")
                : TimeZone.getTimeZone(o.optString("timezone", TimeZone.getDefault().getID()));
        Weather w = new Weather();
        JSONObject current = o.getJSONObject("current");
        w.temp = current.getDouble("temperature_2m");
        w.code = current.getInt("weather_code");
        w.isDay = current.optInt("is_day", 1) == 1;
        JSONObject daily = o.getJSONObject("daily");
        w.max = daily.getJSONArray("temperature_2m_max").getDouble(0);
        w.min = daily.getJSONArray("temperature_2m_min").getDouble(0);
        w.sunrise = localTime(daily.getJSONArray("sunrise").getString(0), zone);
        w.sunset = localTime(daily.getJSONArray("sunset").getString(0), zone);
        JSONObject hourly = o.optJSONObject("hourly");
        if (hourly != null) {
            JSONArray times = hourly.getJSONArray("time");
            JSONArray temps = hourly.getJSONArray("temperature_2m");
            JSONArray codes = hourly.getJSONArray("weather_code");
            JSONArray days = hourly.optJSONArray("is_day");
            long now = System.currentTimeMillis();
            for (int i = 0; i < times.length() && w.hours.size() < 6; i++) {
                long at = localTime(times.getString(i), zone);
                if (at <= now) continue;
                w.hours.add(at);
                w.hourTemp.add(temps.getDouble(i));
                w.hourCode.add(codes.getInt(i));
                w.hourDay.add(days == null || days.optInt(i, 1) == 1);
            }
        }
        JSONArray dates = daily.getJSONArray("time"), highs = daily.getJSONArray("temperature_2m_max"),
                lows = daily.getJSONArray("temperature_2m_min"), codes = daily.optJSONArray("weather_code");
        long now = System.currentTimeMillis();
        for (int i = 0; codes != null && i < dates.length() && w.days.size() < 5; i++) {
            String date = dates.getString(i);
            // Only days that haven't started at the city: today, and past days in a forecast kept offline, are left out.
            if (localTime(date + "T12:00", zone) - 12 * 3600_000L <= now) continue;
            w.days.add(localTime(date + "T12:00", TimeZone.getDefault()));   // its noon on the TV's clock: named right anywhere
            w.dayMax.add(highs.optDouble(i));
            w.dayMin.add(lows.optDouble(i));
            w.dayCode.add(codes.optInt(i, -1));
        }
        return w;
    }

    private static long localTime(String iso, TimeZone zone) throws ParseException {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
        f.setTimeZone(zone);
        return f.parse(iso).getTime();
    }

    static List<String[]> findCity(String name) throws Exception {
        String lang = Ui.language.replaceAll("-.*", "");   // Open-Meteo takes the language without the country
        JSONObject o = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=10&format=json&language=" + lang
                + "&name=" + URLEncoder.encode(name.trim(), "UTF-8")));
        JSONArray results = o.optJSONArray("results");
        List<String[]> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();   // places with the same name, state and country read the same
        for (int i = 0; results != null && i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String city = r.optString("name", "");
            if (city.isEmpty() || !r.has("latitude") || !r.has("longitude")) continue;
            StringBuilder label = new StringBuilder(city);
            for (String part : new String[] {r.optString("admin1", ""), r.optString("country", "")}) {
                if (!part.isEmpty() && !part.equals(city)) label.append(", ").append(part);
            }
            if (!seen.add(label.toString())) continue;
            out.add(new String[] {label.toString(), city,
                    String.format(Locale.US, "%.4f", r.getDouble("latitude")), String.format(Locale.US, "%.4f", r.getDouble("longitude"))});
        }
        return out;
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(6000);
        c.setRequestProperty("User-Agent", "FreeMyTV");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            c.disconnect();
        }
    }

    /**
     * Night at your location: from sunset to sunrise (like Apple's "Automatic" appearance: the light design darkens).
     * Uses the last weather fetched (it moves ~1 min a day); without data, 6:00 and 18:00.
     */
    boolean isNight(long now) {
        return isNight(Prefs.theme(), now, weather.sunrise, weather.sunset, Prefs.darkFrom(), Prefs.darkUntil());
    }

    /** The same from what it depends on (SleepOverlay gets these in its Intent). */
    static boolean isNight(String theme, long now, long sunrise, long sunset, int darkFrom, int darkUntil) {
        if (theme.equals("dark")) return true;
        if (theme.equals("light")) return false;
        if (theme.equals("schedule")) {
            int m = (int) (Shaders.timeOfDay(now, 0) / 60_000L);
            return darkFrom <= darkUntil ? m >= darkFrom && m < darkUntil : m >= darkFrom || m < darkUntil;
        }
        long t = Shaders.timeOfDay(now, 0);
        long rise = Shaders.timeOfDay(sunrise, 6 * 60 * 60_000L);
        long set = Shaders.timeOfDay(sunset, 18 * 60 * 60_000L);
        return t < rise || t >= set;
    }

    // MARK: - Formatting

    private static Locale locale() {
        return Ui.locale();
    }

    /** 4.15M · 580.4k · 21.0k · 1.04k · 5.61 (as short as possible; the dollar always with cents). */
    static String price(double v) {
        if (Double.isNaN(v)) return "—";
        if (v >= 1_000_000) return String.format(locale(), "%.2fM", v / 1_000_000);
        if (v >= 10_000) return String.format(locale(), "%.1fk", v / 1000);
        if (v >= 1000) return String.format(locale(), "%.2fk", v / 1000);
        return String.format(locale(), "%.2f", v);
    }

    /** 4.15M · 416.3k · 12.2k · 1.04k · 531 · 5.05: abbreviated, for the price row on the home screen. */
    static String compact(double v) {
        if (Double.isNaN(v)) return "—";
        if (v >= 1_000_000) return String.format(locale(), "%.2fM", v / 1_000_000);   // Bitcoin in rubles…
        if (v >= 10_000) return String.format(locale(), "%.1fk", v / 1000);
        if (v >= 1000) return String.format(locale(), "%.2fk", v / 1000);
        if (v >= 100) return String.format(locale(), "%.0f", v);
        return String.format(locale(), "%.2f", v);
    }

    /**
     * $108,234 · $185.20 · R$ 581.234 · 74 264 € (cents only below a thousand), in the configured currency, with the
     * symbol and spaces where the language puts them.
     */
    static String brl(double v) {
        return money(v, currencySymbol());
    }

    /** A coin row's price in its own unit: dollars where the row says so, the TV's currency elsewhere (#486). */
    static String coinPrice(int i, double v) {
        return money(v, unitUsd(i) ? "$" : currencySymbol());
    }

    private static String money(double v, String symbol) {
        if (Double.isNaN(v)) return symbol + "—";
        return Ui.once("money" + symbol, v, () -> {
            DecimalFormat f = (DecimalFormat) NumberFormat.getCurrencyInstance(locale());
            DecimalFormatSymbols s = f.getDecimalFormatSymbols();
            s.setCurrencySymbol(symbol.trim());   // our symbols: ICU would write "US$" outside the US
            f.setDecimalFormatSymbols(s);
            f.setMinimumFractionDigits(v >= 1000 ? 0 : 2);
            f.setMaximumFractionDigits(v >= 1000 ? 0 : 2);
            return f.format(v);
        });
    }

    /** The weather in words, from Open-Meteo's WMO code. */
    static String condition(int code, boolean day) {
        if (code < 0) return "";
        if (code == 0) return day ? Ui.tr("Clear") : Ui.tr("night|Clear");
        if (code == 1) return day ? Ui.tr("Mostly Sunny") : Ui.tr("Mostly Clear");
        if (code == 2) return Ui.tr("Partly Cloudy");
        if (code == 3) return Ui.tr("Cloudy");
        if (code == 45 || code == 48) return Ui.tr("Fog");
        if (code >= 51 && code <= 57) return Ui.tr("Drizzle");
        if (code == 65 || code == 67 || code == 82) return Ui.tr("Heavy Rain");
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return Ui.tr("Snow");
        if (code >= 95) return Ui.tr("Thunderstorms");
        return Ui.tr("Rain");
    }

    /** "H:24°  L:15°" (in Portuguese, "Máx. 24°  Mín. 15°"), with the given space between the two. */
    static String highLow(Weather wx, String space) {
        return Ui.trf("H:{max}", "max", degrees(wx.max)) + space + Ui.trf("L:{min}", "min", degrees(wx.min));
    }

    private static String currencySymbol() {
        switch (inDollars ? "USD" : CURRENCY) {
            case "USD": return "$";
            case "BRL": return "R$ ";
            case "EUR": return "€";
            case "GBP": return "£";
            case "JPY": return "¥";
            default: return CURRENCY + " ";
        }
    }

    /** Celsius or Fahrenheit (config.properties "temperature": C, F, or auto = Fahrenheit in the US). */
    static String degrees(double v) {
        if (Double.isNaN(v)) return "—";
        return Math.round(fahrenheit() ? v * 9 / 5 + 32 : v) + "°";
    }

    /** "0.6 m", "−0.4 m", from the mean sea level; in feet where the temperature is in Fahrenheit. */
    static String seaLevel(double metres) {
        boolean feet = fahrenheit();
        double v = Math.round((feet ? metres / 0.3048 : metres) * 10) / 10.0;
        String n = (v < 0 ? "−" : "") + String.format(locale(), "%.1f", Math.abs(v));
        return feet ? Ui.trf("{n} ft", "n", n) : Ui.trf("{n} m", "n", n);
    }

    private static boolean fahrenheit() {
        String unit = Prefs.temperature();
        if (unit.equals("F")) return true;
        if (unit.equals("C")) return false;
        return "US".equals(Locale.getDefault().getCountry());
    }

    /** "+1.2%" / "−0.8%" (a real minus sign); "+1,2 %" in the languages that space the percent sign. */
    static String change(double v) {
        if (Double.isNaN(v)) return "";
        return Ui.once("change", v, () -> {
            NumberFormat f = NumberFormat.getPercentInstance(locale());
            f.setMinimumFractionDigits(1);
            f.setMaximumFractionDigits(1);
            return (v >= 0 ? "+" : "−") + f.format(Math.abs(v) / 100);
        });
    }

    static String hour(long at) {
        return Ui.hour(at);
    }

    /** "Seg", "Mon", "Lun", "Mo", "Пн": the short day of the week, capitalized and without the abbreviation's dot. */
    static String weekday(long at) {
        return Ui.once("weekday", at, () -> {
            String s = Ui.datePattern("format|EEE").format(at);
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
            return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Ui.locale()) + s.substring(1);
        });
    }

    /** "Sunday", "domingo", "Sonntag": a day's full name, for TalkBack. */
    static String weekdayName(long at) {
        return Ui.once("weekdayName", at, () -> new SimpleDateFormat("EEEE", Ui.locale()).format(new java.util.Date(at)));
    }

    /** How long ago the data was fetched, if it's stale (no internet): "12 min ago". */
    static String staleness(long at, long every) {
        if (at == 0) return "";
        long age = System.currentTimeMillis() - at;
        if (age < every * 2) return "";
        long minutes = age / 60_000;
        return minutes < 60 ? Ui.trf("{n} min ago", "n", minutes) : Ui.trf("{n} h ago", "n", minutes / 60);
    }
}
