#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/remote-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/remote-tests \
  app/src/io/freemytv/SabrinaRemote.java app/src/io/freemytv/SkyworthRemote.java app/src/io/freemytv/TclRemote.java \
  app/src/io/freemytv/SleepSteps.java app/src/io/freemytv/PhilipsRemote.java \
  tests/SabrinaRemoteTest.java tests/SkyworthRemoteTest.java tests/TclRemoteTest.java tests/SleepStepsTest.java tests/PhilipsRemoteTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/remote-tests io.freemytv.SabrinaRemoteTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/remote-tests io.freemytv.SkyworthRemoteTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/remote-tests io.freemytv.TclRemoteTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/remote-tests io.freemytv.SleepStepsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/remote-tests io.freemytv.PhilipsRemoteTest
