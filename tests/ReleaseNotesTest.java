package io.freemytv;

import java.util.Arrays;
import java.util.List;

/** Plain Java checks for ReleaseNotes (tools/test-notes.sh): what the What's new screen keeps of a release's notes. */
public final class ReleaseNotesTest {
    private static int checks;

    private static void is(Object got, Object want, String what) {
        if (!want.equals(got)) throw new AssertionError(what + "\n  got  " + got + "\n  want " + want);
        checks++;
    }

    public static void main(String[] args) {
        String notes = "Free My TV 9.9: a summary, [with a link](https://example.com/x?y=1).\r\n\r\n"
                + "**Install**\r\n- **Google TV:** *Home Settings* → *Updates*, or `adb install -r FreeMyTV.apk`.\r\n\r\n"
                + "**On every TV**\r\n- **Small clock:** *Home Settings* → *Small clock* puts the time at the top right. (#508 by @midas)\r\n"
                + "- 3 * 4 stays, and so does a (plain) aside; `code` too.\r\n\r\n"
                + "**Google TV, Android TV and Fire TV**\r\n- **Bluetooth:** in the drawer (Android 14 and newer, #562 by @a), and a button (#575 by @b).\r\n\r\n"
                + "**LG and Samsung**\r\n- **Trakt** on LG. (#518 by @c)\r\n\r\n"
                + "**For contributors:** notes (#532 by @d).\r\n\r\nThanks to everyone.\r\n";
        List<String> got = ReleaseNotes.lines(notes);
        is(got, Arrays.asList(
                " Free My TV 9.9: a summary, with a link.",
                "#On every TV",
                "-Small clock: Home Settings → Small clock puts the time at the top right.",
                "-3 * 4 stays, and so does a (plain) aside; code too.",
                "#Google TV, Android TV and Fire TV",
                "-Bluetooth: in the drawer, and a button.",
                " Thanks to everyone."), "a release's notes, without Install, LG and Samsung, contributors and credits");
        is(ReleaseNotes.lines("## What changed\n* one\n+ two\n## Samsung\n- three\n### Fixes\n- four"),
                Arrays.asList("#What changed", "-one", "-two", "#Fixes", "-four"), "headings with #, any list mark");
        is(ReleaseNotes.lines("**Empty**\n\n**Full**\n- x"), Arrays.asList("#Full", "-x"), "a title with nothing under it goes");
        is(ReleaseNotes.lines("<!-- hidden -->a <b>bold</b> <img src=x onerror=y>![pic](https://x/y.png)"), Arrays.asList(" a bold"),
                "no comments, tags or pictures");
        is(ReleaseNotes.lines(null).size() + ReleaseNotes.lines("").size() + ReleaseNotes.lines("\n \n").size(), 0, "nothing");
        StringBuilder long_ = new StringBuilder();
        for (int i = 0; i < 500; i++) long_.append("- line ").append(i).append('\n');
        is(ReleaseNotes.lines(long_.toString()).size(), 80, "never more than 80 lines");
        StringBuilder wide = new StringBuilder("- ");
        for (int i = 0; i < 40_000; i++) wide.append('x');
        is(ReleaseNotes.lines(wide.toString()).get(0).length(), 701, "a line is cut at 700");
        System.out.println("ReleaseNotesTest: ok (" + checks + " checks)");
    }
}
