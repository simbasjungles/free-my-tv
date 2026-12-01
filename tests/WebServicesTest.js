/*
 * Picks from (web/ on LG and Samsung): which of the TV's apps count as a streaming service, which of TMDB's services
 * go into the list's request, and the app a pick is given. TMDB is a stand-in here. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

var PROVIDERS = [
  {provider_id: 8, provider_name: 'Netflix'},
  {provider_id: 381, provider_name: 'Canal+'},
  {provider_id: 345, provider_name: 'Canal+ Séries'},
  {provider_id: 58, provider_name: 'Canal VOD'},                 // CANAL+'s store: rent and buy
  {provider_id: 2100, provider_name: 'Canal+ Amazon Channel'},   // sold inside Prime Video
  {provider_id: 192, provider_name: 'YouTube'},                  // a store too
  {provider_id: 10, provider_name: 'Amazon Video'}
];
var TITLES = {
  1: {title: 'Only on CANAL+', flatrate: [PROVIDERS[1]], rent: [PROVIDERS[5]]},
  2: {title: 'Only to rent', rent: [PROVIDERS[3], PROVIDERS[5]]},
  3: {title: 'On Netflix', flatrate: [PROVIDERS[0]]},
  4: {title: 'Inside Prime Video', flatrate: [PROVIDERS[4]]}
};

/*
 * The picks turn with the hour (Data.picks starts further into the list each hour), so data.js gets a clock that
 * stands still: with the real one, the two picks below came in the other order every second hour.
 */
var NOON = Date.UTC(2026, 10, 30, 12), HOUR = 3600000;

/** data.js with a TMDB key, a TV in France with `apps`, TMDB answering from the tables above, and the time `at`. */
function run(apps, stored, at) {
  var requests = [], timers = [];
  at = at || NOON;
  function Clock(a, b, c, d, e, f, g) {
    if (!arguments.length) return new Date(at);
    return arguments.length === 1 ? new Date(a) : new Date(a, b, c === undefined ? 1 : c, d || 0, e || 0, f || 0, g || 0);
  }
  Clock.now = function () { return at; };
  Clock.UTC = Date.UTC;
  Clock.parse = Date.parse;
  function XHR() {}
  XHR.prototype.open = function (method, url) { this.url = url; };
  XHR.prototype.setRequestHeader = function () {};
  XHR.prototype.send = function () {
    var x = this, url = x.url, body = null, m;
    requests.push(url);
    if (url.indexOf('api.tmdb.org') < 0) body = null;
    else if (url.indexOf('/watch/providers/movie') >= 0) body = {results: PROVIDERS};
    else if (url.indexOf('/trending/') >= 0) body = {results: []};
    else if (url.indexOf('/discover/movie') >= 0) {
      body = {results: [1, 2, 3, 4].map(function (id) { return {id: id, title: TITLES[id].title, backdrop_path: '/b' + id + '.jpg'}; })};
    } else if (url.indexOf('/discover/tv') >= 0) body = {results: []};
    else if ((m = /\/3\/movie\/(\d+)\?/.exec(url))) {
      var t = TITLES[m[1]];
      body = {title: t.title, original_title: t.title, original_language: 'en', genres: [], runtime: 100,
        'watch/providers': {results: {FR: {flatrate: t.flatrate, rent: t.rent}}}};
    }
    timers.push(function () {
      x.readyState = 4;
      x.status = body ? 200 : 404;
      x.responseText = JSON.stringify(body);
      x.onreadystatechange();
    });
  }
  var saved = {'fmtv.prefs': JSON.stringify(stored || {})};
  var sandbox = {
    window: {CONFIG: {tmdbKey: 'k', tmdbRegion: 'FR', showCrypto: false}},
    navigator: {language: 'fr-FR'},
    localStorage: {
      getItem: function (k) { return saved.hasOwnProperty(k) ? saved[k] : null; },
      setItem: function (k, v) { saved[k] = v; }
    },
    I18N: {lang: 'fr', base: 'fr', locale: function () { return 'fr-FR'; }, name: function (s) { return s; }, digits: String},
    TV: {zone: function () { return 'Europe/Paris'; }},
    // Trakt (web/trakt.js) isn't what's tested here: never signed in.
    Trakt: {available: function () { return false; }, signedIn: function () { return false; }, stamp: function () { return ''; }},
    tr: function (s) { return s; },
    trf: function (s, v) { return s.replace(/\{(\w+)\}/g, function (all, k) { return v[k]; }); },
    plural: function (s) { return s; },
    XMLHttpRequest: XHR,
    Date: Clock
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8');
  vm.runInNewContext(code, sandbox, {filename: 'web/data.js'});
  sandbox.Data.setApps(apps);
  // The list, then the details of this hour's picks; a title that turns out to be on no app makes room for the next one,
  // detailed at the following refresh (the home screen's 30-second tick).
  for (var round = 0; round < 4; round++) {
    sandbox.Data.refresh();
    for (var guard = 0; timers.length && guard < 500; guard++) timers.shift()();
  }
  var discover = requests.filter(function (u) { return u.indexOf('/discover/movie') >= 0; })[0] || '';
  var m = /with_watch_providers=([^&]*)/.exec(discover), mt = /with_watch_monetization_types=([^&]*)/.exec(discover);
  return {
    Data: sandbox.Data,
    Prefs: sandbox.Prefs,
    ids: m ? decodeURIComponent(m[1]) : '',
    types: mt ? decodeURIComponent(mt[1]) : '',
    services: sandbox.Data.services().map(function (s) { return s.key + '=' + s.name; }).join(','),
    picks: sandbox.Data.picks('movie').map(function (p) { return p.title + ' @' + p.app + ' (' + p.meta + ')'; }).join('; ')
  };
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

var NETFLIX = {id: 'netflix', title: 'Netflix'}, YOUTUBE = {id: 'youtube.leanback.v4', title: 'YouTube'};

// An LG with the CANAL+ app (its id there is canalplus) and YouTube.
var lg = run([NETFLIX, YOUTUBE, {id: 'canalplus', title: 'CANAL+'}]);
expect(lg.services, 'netflix=Netflix,canalplus=CANAL+', 'CANAL+ is a service; YouTube is not');
expect(lg.ids, '8|381|345', 'CANAL+ and its series, not its store, a channel sold inside another app, or YouTube');
expect(lg.types, 'flatrate', 'by subscription only');
expect(lg.picks, 'Only on CANAL+ @canalplus (1h 40m · CANAL+); On Netflix @netflix (1h 40m · Netflix)', 'the picks and their apps');
expect(lg.Data.appFor('canalplus').id, 'canalplus', 'the app a CANAL+ pick opens');
expect(run([NETFLIX, YOUTUBE, {id: 'canalplus', title: 'CANAL+'}], null, NOON + HOUR).picks,
  'On Netflix @netflix (1h 40m · Netflix); Only on CANAL+ @canalplus (1h 40m · CANAL+)', 'the same picks an hour later, the other one first');

// Found by its name too, where the id says nothing (Samsung's ids are random): "myCANAL", "CANAL+", "Canal Plus".
expect(run([NETFLIX, {id: 'AbCdEf1234.app', title: 'myCANAL'}]).services, 'netflix=Netflix,canalplus=CANAL+', 'myCANAL by name');
expect(run([{id: 'x.y', title: 'Canal Plus'}]).ids, '381|345', 'Canal Plus by name, alone');
expect(run([{id: 'com.canal.plus.tv', title: 'TV'}]).services, 'canalplus=CANAL+', 'by id with a dot');

// Not on the TV: nothing changes. Other "canal" apps aren't it.
var none = run([NETFLIX, YOUTUBE, {id: 'canalsur', title: 'Canal Sur'}, {id: 'x', title: 'Canal 13'}]);
expect(none.services, 'netflix=Netflix', 'no CANAL+ app');
expect(none.ids, '8', 'only Netflix asked');
expect(none.picks, 'On Netflix @netflix (1h 40m · Netflix)', 'CANAL+ titles stay out');

// Switched off in Picks from, and hide_services' key.
var off = run([NETFLIX, {id: 'canalplus', title: 'CANAL+'}], {servicesOff: ['canalplus']});
expect(off.services, 'netflix=Netflix,canalplus=CANAL+', 'still listed, to switch back on');
expect(off.ids, '8', 'switched off: not asked');
expect(off.picks, 'On Netflix @netflix (1h 40m · Netflix)', 'switched off: its titles stay out');

if (failures) process.exit(1);
console.log('WebServicesTest: all checks passed.');
