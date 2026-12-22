/*
 * Broadcasters' apps on Samsung (samsung_hbbtv, web/tv.js): in a build that asks for it, an app whose package names an
 * HbbTV address opens that address in the TV's viewer; every other app, and every other build, opens as before. Run by
 * tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

var KEY = 'http://samsung.com/tv/metadata/hbbtv.link', PLAYER = 'DqEoaplKlw.bbchybrid', LINK = 'https://example.org/tv?a=1';

/** web/tv.js on a stand-in Samsung: `data` is what getAppMetaData answers (a function to throw), `viewer` how it opens. */
function tv(config, data, viewer) {
  var out = {launched: [], viewed: [], asked: 0, asks: []};
  var application = {
    getCurrentApplication: function () { return {appInfo: {id: 'FreeMyTVio.FreeMyTV'}}; },
    getAppMetaData: function (id) { out.asked++; if (typeof data === 'function') return data(id); return data; },
    getAppsContext: function (ok) { ok([]); },
    launch: function (id, ok) { out.launched.push(id); ok(); },
    launchAppControl: function (control, id, ok, failed) {
      if (viewer === 'throws') throw new Error('no');
      out.viewed.push(id + ' ' + control.data.map(function (d) { return d.key + '=' + d.value.join(','); }).join('&'));
      if (viewer === 'refuses') failed(new Error('no')); else ok();
    }
  };
  var sandbox = {
    window: {CONFIG: config, tizen: {application: application,
      ApplicationControl: function (operation, uri, mime, category, list) { this.data = list; },
      ApplicationControlData: function (key, value) { this.key = key; this.value = value; }}},
    navigator: {userAgent: 'Mozilla/5.0 (SMART-TV; Linux; Tizen 9.0) Chrome/120', language: 'en-GB'},
    document: out.page = {documentElement: {className: ''}, hidden: false, addEventListener: function () {}},
    localStorage: {getItem: function () { return null; }, setItem: function () {}},
    XMLHttpRequest: function () { this.open = function (m, url) { out.asks.push(url); }; this.send = function () {}; },
    setTimeout: function () { return 0; },
    clearInterval: function () {},
    setInterval: function (tick) { out.tick = tick; return 1; }
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8') + '\nthis.TV = TV;', sandbox,
      {filename: 'web/tv.js'});
  out.TV = sandbox.TV;
  out.open = function (id) { var ok = null; out.TV.launch(id, null, function (r) { ok = r; }); return ok; };
  return out;
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

var meta = [{key: 'http://samsung.com/tv/metadata/use.preview', value: 'x'}, {key: KEY, value: LINK}];

var t = tv({hbbtv: true}, meta);
expect(t.open(PLAYER), true, 'the viewer opened it');
expect(t.viewed.join('|'), 'org.tizen.hbbtv hbbtv=' + LINK, 'the address, and only it, to the TV\'s viewer');
expect(t.launched.length, 0, 'the app itself is not started too');

// The release, and any build without the setting: the metadata isn't even read (the privilege isn't there).
[{}, {hbbtv: false}, {hbbtv: 'true'}].forEach(function (config) {
  t = tv(config, meta);
  t.open(PLAYER);
  expect(t.launched.join() + '/' + t.asked, PLAYER + '/0', 'without samsung_hbbtv: ' + JSON.stringify(config));
});

// Apps without an address, one that isn't a web address, and a TV that won't tell: as before.
[[], null, [{key: KEY, value: ''}], [{key: KEY, value: 'javascript:alert(1)'}], [{key: KEY, value: 'https:// x'}],
  function () { throw new Error('SecurityError'); }].forEach(function (data, i) {
  t = tv({hbbtv: true}, data);
  expect(t.open('rJeHak5zRg.Spotify'), true, 'opened, case ' + i);
  expect(t.launched.join() + '/' + t.viewed.length, 'rJeHak5zRg.Spotify/0', 'no address, case ' + i);
});

// A pick from that app, whose title no address opens (TV.takesTitle): its HbbTV service too.
t = tv({hbbtv: true}, meta);
t.TV.launch(PLAYER, {service: 'iplayer', link: 'https://www.bbc.co.uk/iplayer/episode/x'}, function () {});
expect(t.viewed.length + '/' + t.launched.length, '1/0', 'a pick from a broadcaster\'s app');

// The viewer refuses or isn't there: the app itself, as before.
['refuses', 'throws'].forEach(function (how) {
  t = tv({hbbtv: true}, meta, how);
  expect(t.open(PLAYER), true, 'viewer ' + how + ': opened');
  expect(t.launched.join(), PLAYER, 'viewer ' + how + ': the app itself');
});

// With the Home button's watch on, what it watches is the viewer, the app that is really in front.
t = tv({hbbtv: true, homeButton: true}, meta);
t.TV.returnHome(true);
t.open(PLAYER);
t.page.hidden = true;
t.tick();
expect(t.asks.join(), 'http://127.0.0.1:8001/api/v2/applications/org.tizen.hbbtv', 'the Home button watches the viewer');

if (failures) process.exit(1);
console.log('WebHbbtvTest: all checks passed.');
