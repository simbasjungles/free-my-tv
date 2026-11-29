package io.freemytv;

public class CvteRemoteTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check(CvteRemote.keyFor(0x045f) == CvteRemote.KEY_NETFLIX, "Netflix scan code");
        check(CvteRemote.keyFor(0x045e) == CvteRemote.KEY_YOUTUBE, "YouTube scan code");
        check(CvteRemote.keyFor(0x0461) == CvteRemote.KEY_PRIME, "Prime Video scan code");
        check(CvteRemote.keyFor(0x0475) == 0, "pointer is not in this slice");
        check(CvteRemote.keyFor(28) == 0, "Enter is not ours");
        check(CvteRemote.KEY_NETFLIX > 100_000, "keys stay clear of Sony's range");
        check(CvteRemote.isBoard(true, "Hisilicon"), "CVTE board");
        check(CvteRemote.isBoard(true, "HISILICON"), "maker match ignores case");
        check(!CvteRemote.isBoard(false, "Hisilicon"), "no library, no CVTE");
        check(!CvteRemote.isBoard(true, "Sony"), "other maker");
        System.out.println("CvteRemoteTest: ok");
    }
}
