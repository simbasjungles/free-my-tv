/*
 * Samsung TV Plus as a Live TV button choice (web/tv.js, #516): offered only where the TV has the app, asked once, and
 * opened as an app, never through the viewer or the tuner. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

var TV_PLUS = 'HEPsqFNie0.tvplusstandalone';

/** web/tv.js on a stand-in TV: kind is 'tizen', 'webos' or 'browser'; installed lists the Samsung's app ids. */
function tv(kind, installed) {
  var log = {asked: 0, launched: [], tuned: 0, sources: 0};
  var window = {CONFIG: {}};
  if (kind === 'webos') window.PalmServiceBridge = function () {};
  if (kind === 'tizen') {
    window.tizen = {
      application: {
        getCurrentApplication: function () { return {appInfo: {id: 'FreeMyTVio.FreeMyTV'}, hide: function () {}}; },
        getAppInfo: function (id) {
          log.asked++;
          if (installed === 'null') return null;   // firmware that answers nothing instead of throwing
          if (installed.indexOf(id) < 0) throw new Error('NotFoundError');
          return {id: id, name: 'Samsung TV Plus', show: false};
        },
        launch: function (id, ok) { log.launched.push(id); if (ok) ok(); }
      },
      tvchannel: {
        getChannelList: function () { log.tuned++; }, tune: function () { log.tuned++; },
        getCurrentChannel: function () { return null; }
      },
      tvwindow: {setSource: function () { log.sources++; }},
      systeminfo: {getPropertyValue: function () { log.sources++; }}
    };
  }
  var sandbox = {
    window: window,
    navigator: {userAgent: 'Mozilla/5.0 (SMART-TV; Linux; Tizen 9.0) AppleWebKit/537.36 Chrome/120.0', language: 'en-US'},
    document: {documentElement: {className: ''}, hidden: false},
    localStorage: {getItem: function () { return null; }, setItem: function () {}},
    setTimeout: function () {}, clearTimeout: function () {}, setInterval: function () { return 0; }, clearInterval: function () {},
    XMLHttpRequest: function () {}
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8');
  vm.runInNewContext(code, sandbox, {filename: 'web/tv.js'});
  return {TV: sandbox.TV, log: log};
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

var has = tv('tizen', [TV_PLUS]);
expect(has.TV.name, 'tizen', 'the stand-in is a Samsung');
expect(has.TV.tvPlus(), TV_PLUS, 'a Samsung with the app');
has.TV.tvPlus();
has.TV.tvPlus();
expect(has.log.asked, 1, 'the TV is asked once');
var opened = null;
has.TV.launch(has.TV.tvPlus(), null, function (ok) { opened = ok; });
expect(has.log.launched.join(','), TV_PLUS, 'opened as an app, and only it (not the viewer)');
expect(opened, true, 'the launch answers');
expect(has.log.tuned, 0, 'the antenna is not tuned for it');
expect(has.log.sources, 0, 'no source is changed for it');

var without = tv('tizen', ['com.samsung.tv.tvplus', 'com.samsung.tv.tvPlusDeeplinker']);
expect(without.TV.tvPlus(), '', 'the other two TV Plus ids alone do not count');
without.TV.tvPlus();
expect(without.log.asked, 1, 'a TV without it is asked once too');

expect(tv('tizen', 'null').TV.tvPlus(), '', 'an empty answer is no app');
expect(tv('webos').TV.tvPlus(), '', 'never on LG');
expect(tv('browser').TV.tvPlus(), '', 'nor in the preview');

if (failures) process.exit(1);
console.log('WebTvPlusTest: all checks passed.');
