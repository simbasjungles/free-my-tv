package io.freemytv;

import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Debug;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Live TV diagnostics (RAM, storage, uptime, Wi-Fi/Ethernet signal, CPU usage via ADB /proc/stat) and care actions
 * (free background memory, trim caches, restart home screen, reboot TV). Used by both Settings -> TV Status and the
 * optional LAN Control Dashboard.
 */
final class TvStatus {
    private TvStatus() {}

    static final class Stats {
        long memTotal, memUsed, memOurs, diskTotal, diskFree, uptime;
        int signalBars, rssi;
        boolean wired;
        int cpuPercent = -1;
        double wifiGhz;
    }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final ExecutorService ADB_IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Adb adb;

    private static volatile int cpuPercent = -1;
    private static long cpuBusy, cpuTotal, cpuAt;
    private static volatile boolean cpuSampling;

    static Stats read(Context c) {
        Stats st = new Stats();
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            st.memTotal = mi.totalMem;
            st.memUsed = Math.max(0, mi.totalMem - mi.availMem);
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs != null && !procs.isEmpty()) {
                int[] pids = new int[procs.size()];
                for (int i = 0; i < pids.length; i++) pids[i] = procs.get(i).pid;
                for (Debug.MemoryInfo info : am.getProcessMemoryInfo(pids)) {
                    st.memOurs += info.getTotalPss() * 1024L;
                }
            }
        }
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            st.diskTotal = fs.getTotalBytes();
            st.diskFree = fs.getAvailableBytes();
        } catch (RuntimeException ignored) {
        }
        st.uptime = SystemClock.elapsedRealtime();
        int[] sig = signal(c);
        st.signalBars = sig[0];
        st.wired = sig[1] == 1;
        st.rssi = sig[2];
        st.wifiGhz = sig[3] == 5 ? 5 : (sig[3] == 24 ? 2.4 : 0);
        st.cpuPercent = cpuPercent;
        return st;
    }

    /** Returns {bars 0..4, wired 1/0, rssi, band (5 or 24 or 0)}. */
    static int[] signal(Context c) {
        int bars = 0, wired = 0, rssi = 0, band = 0;
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network net = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = net == null ? null : cm.getNetworkCapabilities(net);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                wired = 1;
                bars = 4;
            } else if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wifi = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wifi != null && wifi.getConnectionInfo() != null) {
                    rssi = wifi.getConnectionInfo().getRssi();
                    int freq = wifi.getConnectionInfo().getFrequency();
                    band = freq >= 5000 ? 5 : (freq > 0 ? 24 : 0);
                    bars = rssi >= -55 ? 4 : rssi >= -65 ? 3 : rssi >= -75 ? 2 : 1;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return new int[] {bars, wired, rssi, band};
    }

    static String signalLabel(Stats st) {
        if (st.wired) return Ui.tr("Wired");
        if (st.signalBars <= 0) return Ui.tr("No network");
        String word = st.signalBars == 4 ? Ui.tr("Strong")
                : st.signalBars == 3 ? Ui.tr("Good")
                : st.signalBars == 2 ? Ui.tr("Fair") : Ui.tr("Weak");
        if (st.rssi < 0 && st.wifiGhz > 0) {
            return word + " · " + st.rssi + " dBm · " + (st.wifiGhz == 5 ? "5 GHz" : "2.4 GHz");
        }
        return word;
    }

    static int cpu() {
        return cpuPercent;
    }

    static void sampleCpu(Context c) {
        long now = SystemClock.uptimeMillis();
        if (cpuSampling || now - cpuAt < 8_000) return;
        cpuSampling = true;
        final Context app = c.getApplicationContext();
        IO.execute(() -> {
            try {
                String line = adbShell(app, "head -1 /proc/stat").trim();
                String[] f = line.split("\\s+");
                if (f.length < 5 || !f[0].equals("cpu")) return;
                long total = 0;
                long idle = Long.parseLong(f[4]) + (f.length > 5 ? Long.parseLong(f[5]) : 0);
                for (int i = 1; i < f.length; i++) total += Long.parseLong(f[i]);
                if (cpuTotal > 0 && total > cpuTotal) {
                    long dTotal = total - cpuTotal;
                    long dBusy = (total - idle) - cpuBusy;
                    cpuPercent = (int) Math.max(0, Math.min(100, Math.round(100.0 * dBusy / dTotal)));
                }
                cpuBusy = total - idle;
                cpuTotal = total;
                cpuAt = SystemClock.uptimeMillis();
            } catch (RuntimeException ignored) {
            } finally {
                cpuSampling = false;
            }
        });
    }

    static String gb(long bytes) {
        return String.format(Locale.ROOT, "%.2f GB", bytes / 1073741824.0);
    }

    static String upFor(long ms) {
        long minutes = ms / 60_000, d = minutes / 1440, h = (minutes % 1440) / 60, m = minutes % 60;
        if (d > 0) return Ui.trf("{d} d {h} h", "d", d, "h", String.format(Locale.ROOT, "%02d", h));
        if (h > 0) return Ui.trf("{h} h {m} min", "h", h, "m", String.format(Locale.ROOT, "%02d", m));
        return Ui.trf("{n} min", "n", m);
    }

    static int runningProcesses(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> procs = am == null ? null : am.getRunningAppProcesses();
        return procs == null ? 0 : procs.size();
    }

    /** Executes one fixed care action ("free", "cache", "home", "reboot") on a background thread. */
    static void runCare(Context c, String action, Consumer<String> done) {
        final Context app = c.getApplicationContext();
        IO.execute(() -> {
            String result = "";
            try {
                if ("free".equals(action)) {
                    int before = runningProcesses(app);
                    adbShell(app, "am kill-all");
                    SystemClock.sleep(500);
                    int stopped = Math.max(0, before - runningProcesses(app));
                    result = String.valueOf(stopped);
                } else if ("cache".equals(action)) {
                    adbShell(app, "pm trim-caches 100G");
                } else if ("home".equals(action)) {
                    MAIN.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 300);
                } else if ("reboot".equals(action)) {
                    adbShell(app, "reboot");
                } else {
                    result = "!unknown";
                }
            } catch (Exception e) {
                result = "!" + (e.getMessage() == null ? e.toString() : e.getMessage());
            }
            final String out = result;
            if (done != null) MAIN.post(() -> done.accept(out));
        });
    }

    /** Runs a fixed shell command over a single persistent local ADB connection. */
    static String adbShell(Context c, String command) {
        final Context app = c.getApplicationContext();
        try {
            return ADB_IO.submit(() -> {
                for (int attempt = 0; attempt < 2; attempt++) {
                    try {
                        if (adb == null) adb = Adb.connect(app, 0, null);
                        return adb.shell(command);
                    } catch (IOException e) {
                        if (adb != null) {
                            adb.close();
                            adb = null;
                        }
                        if (attempt == 1) throw e;
                    }
                }
                return "";
            }).get();
        } catch (Exception e) {
            AppLog.w("tvstatus: " + command.split(" ")[0] + ": " + e.getMessage());
            return "";
        }
    }
}
