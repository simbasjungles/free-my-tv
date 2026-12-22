/*
 * The drawer's Smart Hub button (samsung_hub_shortcut, web/tv.js): only on Samsung and only in a build that asks for
 * it; it opens Samsung's home, says when the TV refuses, and is never watched by the Home button's watchBack (Free My
 * TV would come back over what the person opens from Smart Hub). Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

/** web/tv.js on a stand-in TV: {TV, launched: [ids], timers: how many intervals run}. */
function tv(kind, config, refuses) {
  var out = {launched: [], timers: 0};
  var window = {CONFIG: config};
  if (kind === 'samsung') {
    window.tizen = {application: {
      getCurrentApplication: function () { return {appInfo: {id: 'FreeMyTVio.FreeMyTV'}}; },
      launch: function (id, ok, failed) { out.launched.push(id); if (refuses) failed(); else ok(); }
    }};
  }
  if (kind === 'lg') window.PalmServiceBridge = function () { this.call = function () {}; };
  var sandbox = {
    window: window,
    navigator: {userAgent: 'Mozilla/5.0 (SMART-TV; Linux; Tizen 9.0) Chrome/120', language: 'en-US'},
    document: {documentElement: {className: ''}, hidden: false, addEventListener: function () {}},
    localStorage: {getItem: function () { return null; }, setItem: function () {}},
    XMLHttpRequest: function () {},
    setTimeout: function () { return 0; },
    clearInterval: function () { out.timers--; },
    setInterval: function () { out.timers++; return 1; }
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8') + '\nthis.TV = TV;', sandbox,
      {filename: 'web/tv.js'});
  out.TV = sandbox.TV;
  return out;
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

expect(tv('samsung', {}).TV.canOpenHub, false, 'the release has no Smart Hub button');
expect(tv('samsung', {smartHub: false}).TV.canOpenHub, false, 'samsung_hub_shortcut=false');
expect(tv('samsung', {smartHub: 'true'}).TV.canOpenHub, false, 'only the build\'s own true');
expect(tv('samsung', {smartHub: true}).TV.canOpenHub, true, 'samsung_hub_shortcut=true on Samsung');
expect(tv('lg', {smartHub: true}).TV.canOpenHub, false, 'not on LG');
expect(tv('browser', {smartHub: true}).TV.canOpenHub, false, 'not in the preview');

var t = tv('samsung', {smartHub: true}), answer = null;
t.TV.smartHub(function (ok) { answer = ok; });
expect(t.launched.join(','), 'com.samsung.tv.csfs', 'opens Samsung\'s home');
expect(answer, true, 'the TV opened it');

t = tv('samsung', {smartHub: true}, true);
answer = null;
t.TV.smartHub(function (ok) { answer = ok; });
expect(answer, false, 'a TV without it: the drawer says it could not open');

// With the Home button on, an app opened from here is watched (that is what brings Free My TV back), Smart Hub is not.
t = tv('samsung', {smartHub: true, homeButton: true});
t.TV.returnHome(true);
t.TV.launch('org.tizen.netflix-app', null, function () {});
expect(t.timers, 1, 'the Home button watches an app opened from here');
t.TV.smartHub(function () {});
expect(t.timers, 0, 'Smart Hub ends that watch and starts none');

t = tv('lg', {smartHub: true});
answer = null;
t.TV.smartHub(function (ok) { answer = ok; });
expect(answer, false, 'nothing to open on LG');

if (failures) process.exit(1);
console.log('WebHubTest: all checks passed.');
