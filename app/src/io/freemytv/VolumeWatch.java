package io.freemytv;

/**
 * A held Volume key while the remote buttons' key service is on (#543). With any key filter on, Android asks the
 * window manager about Volume up and down from inside the filter (KeyboardInterceptor.getEventDelay), and a TV's
 * window manager changes the volume right there and keeps the key: the service never sees it, and neither does the
 * input dispatcher, which is what repeats a held key. So a held key moves one step, unless the remote's driver repeats
 * by itself (getevent's REPEAT lines, as some IR receivers send): each of those is a new press, and the volume
 * keeps moving.
 *
 * Nothing inside the app can see a key the system kept, so the repeat comes from adb's shell: this loop reads the
 * remotes with getevent (it only watches; nothing is held back, stored or logged) and, about 0.4 s after a Volume key
 * goes down (the system's own delay), sends it again with `input keyevent` (through the window manager, so HDMI-CEC
 * follows) until the key-up, any other key, getevent's end or MAX steps, so a key-up that never came can't run the
 * volume to full.
 * The first step is the system's. It adds nothing where the system repeats by itself, which would double it: on a
 * remote seen to send REPEAT (remembered until a remote connects or goes), and while the key service isn't among the
 * enabled accessibility services (turned off, or the app uninstalled with the loop left behind until the restart).
 * HomeMode starts and stops it, and leaves a running one alone: a changed script reaches a TV at its next restart.
 * tools/test-volume.sh runs it against stand-ins for getevent, input and settings.
 */
final class VolumeWatch {
    private VolumeWatch() {}

    /** In the loop's command lines, so pgrep finds the shell and its subshells. */
    static final String NAME = "freemytv-volume";
    /** Matches NAME but not the command line that asks for it ("[e]" isn't "e"). */
    static final String MATCH = "'freemytv-volum[e]'";
    /** One empty file per hold, FLAGS.<n>: gone at the key-up, and the hold's subshell stops. */
    static final String FLAGS = "/data/local/tmp/" + NAME;
    static final int MAX = 60;

    /** The script, for `sh -c '...'`: no single quote in it. `service` is the key service's component name. */
    static String loop(String service) {
        return "trap \"\" HUP; F=" + FLAGS + "; n=0; h=; R=; rm -f $F.*;"
                + " getevent -l </dev/null | while read -r d t k v; do"
                + " [ \"$t\" = device ] && R=;"   // "add device 3: /dev/input/event5": numbers may have moved
                + " [ \"$t\" = EV_KEY ] || continue;"
                + " case \"$k\" in KEY_VOLUMEUP) c=KEYCODE_VOLUME_UP;; KEY_VOLUMEDOWN) c=KEYCODE_VOLUME_DOWN;; *) c=;; esac;"
                // The driver repeats this remote's Volume key: the system gets every one, so this hold and its next ones are its own.
                + " if [ \"$v\" = REPEAT ]; then [ -n \"$c\" ] || continue; case \"$R\" in *\"$d\"*) continue;; esac; R=\"$R$d\"; fi;"
                + " [ -n \"$h\" ] && { rm -f $F.*; h=; };"
                + " [ -n \"$c\" ] && [ \"$v\" = DOWN ] || continue;"
                + " case \"$R\" in *\"$d\"*) continue;; esac;"
                + " n=$((n+1)); h=1; : > $F.$n;"
                // A tap is over by now: only a hold still open asks for the key service.
                + " ( sleep 0.3; [ -f $F.$n ] || exit; case \"$(settings get secure enabled_accessibility_services)\" in *" + service + "*) ;; *) exit;; esac;"
                + " sleep 0.05; i=0; while [ -f $F.$n ] && [ $i -lt " + MAX + " ]; do input keyevent $c; i=$((i+1)); sleep 0.03; done )"
                + " </dev/null >/dev/null 2>&1 & done;"
                // getevent ended (it exits on a read error, as when a remote goes): no hold outlives the reader.
                + " rm -f $F.*";
    }
}
