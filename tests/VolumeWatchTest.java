package io.freemytv;

/** Checks VolumeWatch's script as text and prints it for tools/test-volume.sh, which runs it. */
public final class VolumeWatchTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        String service = "io.freemytv/io.freemytv.RemoteKeyService";
        String loop = VolumeWatch.loop(service);
        if (args.length > 0) {   // the script alone
            System.out.println(loop);
            return;
        }
        check(loop.indexOf('\'') < 0, "goes inside sh -c '...': no single quote");
        check(loop.indexOf('\n') < 0, "one line");
        check(loop.contains(VolumeWatch.NAME), "pgrep finds it by its name");
        String pattern = VolumeWatch.MATCH.replace("'", "");
        check(VolumeWatch.NAME.matches(pattern), "the pattern matches the name");
        check(!java.util.regex.Pattern.compile(pattern).matcher("pgrep -f " + VolumeWatch.MATCH).find(),
                "and not the command line that asks for it");
        check(loop.contains("*" + service + "*)"), "every hold checks the key service");
        check(loop.contains("-lt " + VolumeWatch.MAX + " ]") && VolumeWatch.MAX <= 60, "a lost key-up stops by itself");
        check(VolumeWatch.FLAGS.startsWith("/data/local/tmp/"), "flags where only adb's shell writes");
        System.out.println("VolumeWatch: " + assertions + " assertions passed");
    }
}
