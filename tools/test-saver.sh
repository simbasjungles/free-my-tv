#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/saver-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/saver-tests \
  app/src/io/freemytv/SaverRule.java tests/SaverRuleTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/saver-tests io.freemytv.SaverRuleTest
