package io.freemytv;

/**
 * The rules of the CVTE boot home (#574): no Android classes, so they run in a plain JVM test
 * (tests/BootHomeTest.java). HomeMode asks these before it turns anything off.
 */
final class BootHome {
    private BootHome() {}

    /** `getprop ro.CVT_EN_COMMON_HOME_INTENT` answered 1: this firmware starts its Home as MAIN + HOME + COMMON_HOME. */
    static boolean flagged(String getprop) {
        return getprop != null && getprop.trim().equals("1");
    }

    /** On such a TV, with the stock launcher off, nothing of ours would answer the boot: it would stop at its logo. */
    static boolean stalls(String getprop, String queryOutput, String homeActivity) {
        return flagged(getprop) && !ready(queryOutput, homeActivity);
    }

    /**
     * True when `cmd package query-activities -a MAIN -c HOME -c COMMON_HOME` lists this app's home activity and that
     * activity is direct-boot-aware. The flags come a few lines below the name (`enabled=... directBootAware=...`).
     */
    static boolean ready(String queryOutput, String homeActivity) {
        if (queryOutput == null || homeActivity == null) return false;
        String[] lines = queryOutput.split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().equals("name=" + homeActivity)) continue;
            // After packageName, the labels and processName, before the ApplicationInfo block: read until that block
            // or the next activity.
            for (int j = i + 1; j < lines.length; j++) {
                String line = lines[j].trim();
                if (line.startsWith("ApplicationInfo:") || line.startsWith("Activity #") || line.startsWith("name=")) break;
                if (line.contains("directBootAware=true")) return true;
            }
            return false;
        }
        return false;
    }
}
