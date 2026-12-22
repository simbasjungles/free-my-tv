#!/usr/bin/env bash
# Runs VolumeWatch's loop (the held Volume key on TCL's Android 12 and newer, #543) against stand-ins for the TV's
# getevent, input and settings: each case below is a remote's key events, and the answer is how many steps the loop added.
# The TV's sh is mksh; TEST_SH=mksh (or dash, ksh) runs the loop with another shell than this computer's sh.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/volume-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/volume-tests \
  app/src/io/freemytv/VolumeWatch.java tests/VolumeWatchTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/volume-tests io.freemytv.VolumeWatchTest
loop="$("${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/volume-tests io.freemytv.VolumeWatchTest print)"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
service="io.freemytv/io.freemytv.RemoteKeyService"

# One case: its own folder for the flags, the stand-ins first on PATH, and "getevent" playing the lines of $2.
# key <device> <KEY> <DOWN|UP|REPEAT> prints a line as `getevent -l` does (padded columns).
run() {
  local name="$1" events="$2" services="${3:-com.example/.Other:$service}" dir="$tmp/$1"
  mkdir -p "$dir/bin" "$dir/flags"
  printf '%s' "$services" > "$dir/services"
  cat > "$dir/bin/getevent" <<STUB
#!/bin/sh
key() { printf '/dev/input/event%s: %-12.12s %-20.20s %-20.20s\n' "\$1" EV_KEY "\$2" "\$3"; printf '/dev/input/event%s: %-12.12s %-20.20s %-20.20s\n' "\$1" EV_SYN SYN_REPORT 00000000; }
steps() { wc -l < "$dir/steps" 2>/dev/null || echo 0; }
echo "add device 1: /dev/input/event3"
echo "  name:     \"A Remote Consumer Control\""
$events
sleep 0.4
STUB
  printf '#!/bin/sh\necho "$*" >> "%s/steps"\n' "$dir" > "$dir/bin/input"
  printf '#!/bin/sh\n[ "$*" = "get secure enabled_accessibility_services" ] && cat "%s/services"\n' "$dir" > "$dir/bin/settings"
  chmod +x "$dir/bin/"*
  : > "$dir/steps"
  PATH="$dir/bin:$PATH" "${TEST_SH:-sh}" -c "${loop//\/data\/local\/tmp/$dir/flags}" freemytv-volume
}
steps() { wc -l < "$tmp/$1/steps" | tr -d ' '; }
fail() { echo "test-volume: $1" >&2; exit 1; }

run tap        'key 3 KEY_VOLUMEUP DOWN; key 3 KEY_VOLUMEUP UP; sleep 0.8' &
run hold       'key 3 KEY_VOLUMEUP DOWN; sleep 1.5; key 3 KEY_VOLUMEUP UP' &
run down       'key 3 KEY_VOLUMEDOWN DOWN; sleep 1.5; key 3 KEY_VOLUMEDOWN UP' &
run otherkey   'key 3 KEY_VOLUMEUP DOWN; sleep 1; key 3 KEY_ENTER DOWN; sleep 0.4; steps > "'"$tmp"'/otherkey.then"; sleep 0.8; key 3 KEY_ENTER UP; key 3 KEY_VOLUMEUP UP' &
run arrows     'key 3 KEY_RIGHT DOWN; sleep 1; key 3 KEY_RIGHT UP; key 3 KEY_MUTE DOWN; sleep 0.8; key 3 KEY_MUTE UP' &
# A remote whose driver repeats by itself: the system gets every REPEAT, so nothing is added, now or at its next hold;
# another remote still gets its repeat, and so does that one once a remote connects (the numbers may have moved).
run repeats    'key 3 KEY_VOLUMEUP DOWN; key 3 KEY_VOLUMEUP REPEAT; sleep 1; key 3 KEY_VOLUMEUP REPEAT; key 3 KEY_VOLUMEUP UP; key 3 KEY_VOLUMEUP DOWN; sleep 1; key 3 KEY_VOLUMEUP UP' &
run tworemotes 'key 3 KEY_VOLUMEUP DOWN; key 3 KEY_VOLUMEUP REPEAT; key 3 KEY_VOLUMEUP UP; key 31 KEY_VOLUMEUP DOWN; sleep 1.5; key 31 KEY_VOLUMEUP UP' &
run reconnect  'key 3 KEY_VOLUMEUP DOWN; key 3 KEY_VOLUMEUP REPEAT; key 3 KEY_VOLUMEUP UP; echo "add device 2: /dev/input/event3"; key 3 KEY_VOLUMEUP DOWN; sleep 1.5; key 3 KEY_VOLUMEUP UP' &
# An arrow's REPEAT lines say nothing about Volume.
run arrowrepeat 'key 3 KEY_RIGHT DOWN; key 3 KEY_RIGHT REPEAT; key 3 KEY_RIGHT UP; key 3 KEY_VOLUMEUP DOWN; sleep 0.2; key 3 KEY_RIGHT REPEAT; sleep 1.3; key 3 KEY_VOLUMEUP UP' &
# Without the key service the system repeats the key itself (turned off, or the app uninstalled).
run nofilter   'key 3 KEY_VOLUMEUP DOWN; sleep 1.5; key 3 KEY_VOLUMEUP UP' 'null' &
run otherservice 'key 3 KEY_VOLUMEUP DOWN; sleep 1.5; key 3 KEY_VOLUMEUP UP' 'com.example/.Other' &
# getevent ends in the middle of a hold (it exits on a read error, as when a remote goes): the hold ends with it.
run readerends 'key 3 KEY_VOLUMEUP DOWN; sleep 0.8' &
# A key-up that never comes: 60 steps and no more.
run lost       'key 3 KEY_VOLUMEUP DOWN; i=0; while [ $(steps) -lt 60 ] && [ $i -lt 100 ]; do sleep 0.1; i=$((i+1)); done; sleep 1' &
wait

[ "$(steps tap)" = 0 ] || fail "a short press was repeated ($(steps tap) steps)"
n="$(steps hold)"; [ "$n" -ge 2 ] && [ "$n" -lt 60 ] || fail "a held Volume + added $n steps"
[ "$(sort -u "$tmp/hold/steps")" = "keyevent KEYCODE_VOLUME_UP" ] || fail "a held Volume + sent something else"
n="$(steps down)"; [ "$n" -ge 2 ] || fail "a held Volume - added $n steps"
[ "$(sort -u "$tmp/down/steps")" = "keyevent KEYCODE_VOLUME_DOWN" ] || fail "a held Volume - sent something else"
n="$(steps otherkey)"; [ "$n" -ge 1 ] || fail "nothing before the other key"
[ "$n" = "$(tr -d ' ' < "$tmp/otherkey.then")" ] || fail "steps went on after another key ($(cat "$tmp/otherkey.then") then $n)"
[ "$(steps arrows)" = 0 ] || fail "another key was repeated"
[ "$(steps repeats)" = 0 ] || fail "a remote that repeats by itself got $(steps repeats) more steps"
[ "$(steps tworemotes)" -ge 2 ] || fail "one remote's REPEAT stopped another remote's hold"
[ "$(steps reconnect)" -ge 2 ] || fail "a remembered remote wasn't forgotten when one connected"
[ "$(steps arrowrepeat)" -ge 2 ] || fail "an arrow's REPEAT stopped the Volume hold"
[ "$(steps nofilter)" = 0 ] || fail "steps added with no accessibility service on"
[ "$(steps otherservice)" = 0 ] || fail "steps added with the key service off"
[ "$(steps lost)" = 60 ] || fail "a lost key-up gave $(steps lost) steps, not 60"
n="$(steps readerends)"; sleep 0.5
[ "$n" -lt 60 ] && [ "$n" = "$(steps readerends)" ] || fail "a hold went on after getevent ended ($n steps, then $(steps readerends))"
[ -z "$(ls "$tmp/hold/flags")" ] || fail "a flag stayed after the key-up"
echo "VolumeWatch loop: 13 cases passed (a 1.5 s hold added $(steps hold) steps)"
