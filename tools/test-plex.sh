#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/plex-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/plex-tests \
  app/src/io/freemytv/PlexPhotos.java tests/PlexPhotosTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/plex-tests io.freemytv.PlexPhotosTest
