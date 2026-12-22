#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/notes-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/notes-tests \
  app/src/io/freemytv/ReleaseNotes.java tests/ReleaseNotesTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/notes-tests io.freemytv.ReleaseNotesTest
