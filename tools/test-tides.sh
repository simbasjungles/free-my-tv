#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/tides-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/tides-tests \
  app/src/io/freemytv/Tides.java tests/TidesTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/tides-tests io.freemytv.TidesTest
