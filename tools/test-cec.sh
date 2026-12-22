#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/cec-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/cec-tests \
  app/src/io/freemytv/Cec.java tests/CecTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/cec-tests io.freemytv.CecTest
