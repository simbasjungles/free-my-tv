package io.freemytv;

/** The CVTE boot-home rules (BootHome), run in a plain JVM: tools/test-boot-home.sh. */
public class BootHomeTest {
    static int failures = 0;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        String home = "io.freemytv.HomeActivity";
        String ready = "    name=io.freemytv.HomeActivity\n"
                + "      enabled=true exported=true directBootAware=true\n"
                + "        name=io.freemytv.App\n";
        String notAware = "    name=io.freemytv.HomeActivity\n"
                + "      enabled=true exported=true directBootAware=false\n";
        // In the shape of the listing below: an HQ Screen HQS32NKHM with its own launcher on, and with nothing left.
        String stockOnly = "1 activities found:\n  Activity #0:\n    priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\n"
                + "    ActivityInfo:\n      name=com.cvte.tv.launcher.brhq.module.home.LaunchActivity\n"
                + "      packageName=com.cvte.tv.launcher.brhq\n      enabled=true exported=true directBootAware=true\n";
        String none = "No activities found\n";

        check("ready when HomeActivity answers with directBootAware=true", BootHome.ready(ready, home));
        check("not ready without directBootAware", !BootHome.ready(notAware, home));
        check("not ready when only the stock launcher answers", !BootHome.ready(stockOnly, home));
        check("not ready when nothing answers", !BootHome.ready(none, home));
        check("not ready with no output", !BootHome.ready("", home));
        check("not ready with null", !BootHome.ready(null, home));
        check("a longer name of ours is not HomeActivity", !BootHome.ready(ready.replace("HomeActivity", "HomeActivityAlias"), home));
        check("another name doesn't match by prefix", !BootHome.ready(ready, "io.freemytv.Home"));
        String real = "  Activity #1:\n    priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\n"
                + "    ActivityInfo:\n      name=io.freemytv.HomeActivity\n      packageName=io.freemytv\n"
                + "      labelRes=0x0 nonLocalizedLabel=Free My TV icon=0x0 banner=0x0\n      processName=io.freemytv:home\n"
                + "      enabled=true exported=true directBootAware=true\n      taskAffinity=null targetActivity=null\n"
                + "      ApplicationInfo:\n        name=io.freemytv.App\n";
        check("ready with the TV's real output (flags 4 lines below the name)", BootHome.ready(real, home));
        check("not ready with the real output and directBootAware=false",
                !BootHome.ready(real.replace("directBootAware=true", "directBootAware=false"), home));
        check("the stock launcher's flag isn't read as ours", !BootHome.ready(stockOnly + real.replace("directBootAware=true", "directBootAware=false"), home));
        check("nor when it comes after ours", !BootHome.ready(real.replace("directBootAware=true", "directBootAware=false") + stockOnly, home));
        check("ready with other lines before", BootHome.ready("Activity #0:\n" + ready, home));

        check("flagged: getprop answers 1", BootHome.flagged("1\n"));
        check("not flagged: the property isn't there (an empty line)", !BootHome.flagged("\n"));
        check("not flagged: 0", !BootHome.flagged("0\n"));
        check("not flagged: no answer", !BootHome.flagged(null));
        check("not flagged: another value that starts with 1", !BootHome.flagged("10\n"));

        check("a flagged TV stalls while only its own launcher answers", BootHome.stalls("1\n", stockOnly, home));
        check("a flagged TV stalls once nothing answers", BootHome.stalls("1\n", none, home));
        check("a flagged TV stalls when the query gave nothing", BootHome.stalls("1\n", "", home));
        check("a flagged TV doesn't stall once ours answers before the unlock", !BootHome.stalls("1\n", stockOnly + real, home));
        check("any other TV never stalls, whatever the query says", !BootHome.stalls("\n", none, home));
        check("any other TV never stalls without a query", !BootHome.stalls("", null, home));

        if (failures > 0) {
            System.out.println(failures + " failed");
            System.exit(1);
        }
        System.out.println("BootHomeTest: all checks passed.");
    }
}
