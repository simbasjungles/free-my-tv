#!/usr/bin/env bash
# The manifest is the same on every TV: nothing in it that is on by default may start before the first unlock
# (directBootAware) or answer a CVTE board's Home intent (COMMON_HOME). See tests/ManifestTest.java and #578.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p out/manifest-tests
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d out/manifest-tests tests/ManifestTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp out/manifest-tests io.freemytv.ManifestTest app/AndroidManifest.xml
