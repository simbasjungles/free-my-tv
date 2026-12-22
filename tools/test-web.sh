#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
node tests/WebPrefsTest.js
node tests/WebMazeTest.js
node tests/WebServicesTest.js
node tests/WebPrimeTest.js
node tests/WebTvPlusTest.js
node tests/WebTraktTest.js
node tests/WebJellyfinTest.js
node tests/WebosAppListTest.js
node tests/WebInputsTest.js
node tests/WebKidsTest.js
node tests/WebHomeButtonTest.js
node tests/WebHubTest.js
node tests/WebosHomeButtonTest.js
node tests/WebTitleLinkTest.js
node tests/WebHbbtvTest.js
node tests/WebReturnTest.js
