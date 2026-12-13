#!/usr/bin/env bash
# Read-only integration check on the projector, separate from the host-only Android suite.
# Run during local playback, then again after pausing. No media titles or input events.
set -euo pipefail
case "${2:-}" in
  spotify) package=com.spotify.tv.android ;;
  netflix) package=com.netflix.ninja ;;
  idle) package= ;;
  *) echo "Usage: $0 serial spotify|netflix|idle" >&2; exit 2 ;;
esac
device() { adb -s "$1" shell "$2" | tr -d '\r'; }
[[ "$(device "$1" 'getprop ro.product.device')" == hengshan ]] || exit 2
if [[ -n "$package" ]]; then
  uid="$(device "$1" "pm list packages -U $package" | awk -v pkg="package:$package" '$1 == pkg {sub(/^uid:/,"",$2); print $2}')"
  [[ "$uid" =~ ^[0-9]+$ ]] || exit 2
fi
for sample in 1 2; do
  if [[ "$sample" == 2 ]]; then sleep 3; fi
  power="$(device "$1" 'dumpsys power | grep -E "^  (mWakefulness=|mLastSleepReason=|mStayOn=|lastUserActivityTime=|SCREEN_)|^[A-Za-z ]+timeout:"')"
  players="$(device "$1" 'dumpsys audio | grep -E "^PlaybackActivityMonitor|^  AudioPlaybackConfiguration "')"
  [[ "$players" == *PlaybackActivityMonitor* ]] || exit 2
  echo "$power" | grep -E 'mWakefulness=|mLastSleepReason=|lastUserActivityTime=|^  SCREEN_|^[A-Za-z ]+timeout:'
  echo "$players" | awk '/state:started/ {print substr($0,1,180)}'
  if [[ -n "$package" ]]; then
    grep -q "u/pid:$uid/.*state:started.*usage=USAGE_MEDIA" <<< "$players" || {
      echo "No active local media track for $package" >&2; exit 1;
    }
    [[ "$power" == *mWakefulness=Awake* && "$power" == *mStayOn=false* ]] || exit 1
    grep -q '^  SCREEN_BRIGHT_WAKE_LOCK .*FreeMyTV:Playback' <<< "$power"
  else
    [[ "$power" == *mWakefulness=* && "$power" != *FreeMyTV:Playback* ]] || exit 1
    if grep -q 'state:started.*usage=USAGE_MEDIA' <<< "$players"; then
      echo "A local media track is still playing" >&2; exit 1
    fi
  fi
done
echo "Playback check passed ($2)"
