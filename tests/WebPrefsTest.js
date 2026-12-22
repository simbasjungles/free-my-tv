/*
 * The first top button's setting (Home Settings > Live TV button, web/ on LG and Samsung): the choice kept on the TV
 * is checked, and anything unexpected falls back to Live TV. And the Dollar row (#530): there when the Dollar card can
 * show (reais, or a currency converted from USDT), gone once the prices fall back to dollars. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');
var dataCode = fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8');

function loadData(store, config, respond) {
  var mem = store || {};
  var sandbox = {
    window: {CONFIG: config || {}},
    navigator: {language: 'en-US'},
    localStorage: {
      getItem: function (k) { return Object.prototype.hasOwnProperty.call(mem, k) ? mem[k] : null; },
      setItem: function (k, v) { mem[k] = String(v); }
    },
    I18N: {},
    TV: {zone: function () { return ''; }},
    XMLHttpRequest: function () {
      var x = {open: function (m, u) { this.url = u; }, setRequestHeader: function () {}};
      x.send = function () {
        var r = respond ? respond(x.url) : {status: 500, body: {}};
        x.readyState = 4;
        x.status = r.status;
        x.responseText = JSON.stringify(r.body);
        if (x.onreadystatechange) x.onreadystatechange();
      };
      return x;
    }
  };
  vm.runInNewContext(dataCode, sandbox, {filename: 'web/data.js'});
  return sandbox;
}

/** data.js with these Prefs kept on the TV (undefined: none). */
function web(stored, config) {
  return loadData(stored === undefined ? {} : {'fmtv.prefs': JSON.stringify(stored)}, config);
}

function prefs(stored, config) { return web(stored, config).Prefs; }

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

expect(prefs({}).boxInput(), 'live', 'nothing picked yet');
expect(prefs({boxInput: 'live'}).boxInput(), 'live', 'Live TV');
expect(prefs({boxInput: 'hdmi2'}).boxInput(), 'hdmi2', 'an HDMI port');
expect(prefs({boxInput: 'HDMI3'}).boxInput(), 'hdmi3', 'case does not matter');
expect(prefs({boxInput: 'hdmi0'}).boxInput(), 'live', 'no port 0');
expect(prefs({boxInput: 'hdmi5'}).boxInput(), 'live', 'no port 5');
expect(prefs({boxInput: 'apple'}).boxInput(), 'live', 'not an input');
expect(prefs({boxInput: 2}).boxInput(), 'live', 'not a string');
expect(prefs({boxInput: 'tvplus'}).boxInput(), 'tvplus', 'Samsung TV Plus (home.js offers it only where the TV has it)');
expect(prefs({boxInput: 'TVPlus'}).boxInput(), 'tvplus', 'case does not matter there either');
expect(prefs({boxInput: 'tvplus2'}).boxInput(), 'live', 'nothing after it');

expect(prefs({}).liveInput(), true, 'Live TV in the inputs until hidden');
expect(prefs({liveInput: false}).liveInput(), false, 'Live TV hidden');
expect(prefs({liveInput: 'off'}).liveInput(), true, 'not a boolean');

expect(prefs({}).inputsOrder(), null, 'the TV inputs order until the editor is used');
expect(prefs({inputsOrder: ['hdmi2', 'live']}).inputsOrder().join(','), 'hdmi2,live', 'the saved inputs order');
expect(prefs({inputsOrder: 'hdmi2'}).inputsOrder(), null, 'an order that is not a list');
expect(prefs({}).inputsHidden().join(','), '', 'no input hidden until picked');
expect(prefs({liveInput: false}).inputsHidden().join(','), 'live', 'the Live TV switch until the editor is used');
expect(prefs({liveInput: false, inputsHidden: []}).inputsHidden().join(','), '', 'the editor carries the switch over');
expect(prefs({inputsHidden: ['hdmi3']}).inputsHidden().join(','), 'hdmi3', 'a hidden input');
expect(prefs({inputsHidden: 'none'}).inputsHidden().join(','), '', 'hidden inputs that are not a list');

expect(prefs({}).clockFormat(), 'auto', 'the clock of the language until picked');
expect(prefs({}, {clockFormat: '24'}).clockFormat(), '24', 'clock_format from the build');
expect(prefs({clockFormat: '12'}, {clockFormat: '24'}).clockFormat(), '12', 'the choice on the TV wins');
expect(prefs({clockFormat: 'auto'}, {clockFormat: '24'}).clockFormat(), 'auto', 'Automatic picked on the TV');
expect(prefs({clockFormat: 'noon'}).clockFormat(), 'auto', 'not a clock');

// Home Settings > Small clock: off until turned on on the TV.
expect(prefs({}).cornerClock(), false, 'no small clock until picked');
expect(prefs({cornerClock: true}).cornerClock(), true, 'the small clock turned on');
expect(prefs({cornerClock: 'on'}).cornerClock(), false, 'not a boolean');
expect(prefs({}).topClock(), false, 'the picks on top until the clock is picked');
expect(prefs({topClock: true}).topClock(), true, 'the clock on top');
expect(prefs({}).thickFocus(), false, 'no thick focus frame until picked');
expect(prefs({thickFocus: true}).thickFocus(), true, 'the thick focus frame turned on');

// hide_services is where the Picks from switches start; a switch changed on the TV wins from then on.
var hide = {hideServices: ['netflix', 'appletv']};
expect(prefs({}).serviceOff('netflix'), false, 'every service on without hide_services');
expect(prefs({}, hide).serviceOff('netflix'), true, 'hide_services until switched on the TV');
expect(prefs({}, hide).serviceOff('prime'), false, 'a service hide_services leaves alone');
expect(prefs({servicesOff: []}, hide).serviceOff('netflix'), false, 'all switched on on the TV wins');
expect(prefs({servicesOff: ['prime']}, hide).serviceOff('appletv'), false, 'the list kept on the TV wins');
expect(prefs({servicesOff: ['prime']}, hide).serviceOff('prime'), true, 'switched off on the TV');
var switched = prefs({}, hide);
switched.setServiceOff('netflix', false);
expect(switched.serviceOff('netflix'), false, 'switched on on the TV');
expect(switched.serviceOff('appletv'), true, 'the rest of hide_services stays off');
expect(hide.hideServices.length, 2, 'the build\'s list is not changed');
// Samsung's Home button row: on in a build made with samsung_home_button, until turned off on the TV.
expect(prefs({}).homeReturns(), false, 'Home stays with the TV');
expect(prefs({}, {homeButton: true}).homeReturns(), true, 'samsung_home_button from the build');
expect(prefs({homeReturns: false}, {homeButton: true}).homeReturns(), false, 'turned off on the TV');
expect(prefs({homeReturns: 'yes'}).homeReturns(), false, 'not a boolean');

// Samsung's Watchmode key row: the key typed on the TV wins over the build's, and Remove goes back to the build's.
expect(prefs({}).watchmodeKey(), '', 'no Watchmode key');
expect(prefs({}, {watchmodeKey: ' build-key '}).watchmodeKey(), 'build-key', 'watchmode_key from the build');
expect(prefs({}, {watchmodeKey: 'build-key'}).watchmodeKeyOnTV(), false, 'the build\'s key was not typed on the TV');
expect(prefs({watchmodeKey: 'tv-key'}, {watchmodeKey: 'build-key'}).watchmodeKey(), 'tv-key', 'the key typed on the TV wins');
var typed = prefs({watchmodeKey: 'tv-key'}, {watchmodeKey: 'build-key'});
expect(typed.watchmodeKeyOnTV(), true, 'typed on the TV');
typed.set('watchmodeKey', undefined);
expect(typed.watchmodeKey(), 'build-key', 'removed on the TV: the build\'s key again');
expect(typed.watchmodeKeyOnTV(), false, 'removed on the TV');

// The lookups use the key typed on the TV; a key Watchmode refuses stops them until another is typed.
(function () {
  var asked = [], status = 401;
  function Request() {}
  Request.prototype.open = function (method, url) { this.url = url; };
  Request.prototype.setRequestHeader = function () {};
  Request.prototype.send = function () {
    asked.push(this.url);
    this.readyState = 4;
    this.status = status;
    this.responseText = '{"title_results": []}';
    this.onreadystatechange();
  };
  var kept = {'fmtv.prefs': JSON.stringify({watchmodeKey: 'tv-key'})};
  var sandbox = {
    window: {CONFIG: {watchmodeKey: 'build-key'}},
    navigator: {language: 'en-US'},
    localStorage: {getItem: function (k) { return k in kept ? kept[k] : null; }, setItem: function (k, v) { kept[k] = v; }},
    I18N: {},
    TV: {zone: function () { return ''; }},
    XMLHttpRequest: Request,
    setTimeout: function () { return 0; }
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8'), sandbox, {filename: 'web/data.js'});
  var link = null;
  function open(id) { sandbox.Data.titleLink({kind: 'movie', id: id, app: 'prime'}, function (l) { link = l; }); }
  var refused = null;
  sandbox.Data.checkWatchmodeKey('made up', function (e) { refused = e; });
  expect(!!refused && refused.rejected === true, true, 'Watchmode refuses a key: not kept');
  expect(asked[0], 'https://api.watchmode.com/v1/status/?apiKey=made%20up', 'the key is checked with /status/');
  expect(String(refused.message).indexOf('made') < 0, true, 'the error does not carry the key');
  asked = [];
  open(603);
  expect(asked.length === 1 && /&apiKey=tv-key$/.test(asked[0]), true, 'a lookup carries the key typed on the TV');
  expect(link, '', 'a refused key opens the app at home');
  open(604);
  expect(asked.length, 1, 'no lookups after a refused key');
  sandbox.Prefs.set('watchmodeKey', 'new-key');
  sandbox.Data.watchmodeKeyChanged();
  status = 200;
  open(604);
  expect(asked.length === 2 && /&apiKey=new-key$/.test(asked[1]), true, 'another key typed: the lookups start again with it');
})();

// Home Settings > Posters with ratings: off until picked (RPDB is never asked), or Custom in a build with an rpdb_key.
expect(prefs({}).rpdbStyle(), 'off', 'posters with ratings off until picked');
expect(prefs({}, {rpdbKey: 't1-mine-0123456789'}).rpdbStyle(), 'custom', 'rpdb_key from the build');
expect(prefs({rpdbStyle: 'off'}, {rpdbKey: 't1-mine-0123456789'}).rpdbStyle(), 'off', 'turned off on the TV');
expect(prefs({rpdbStyle: 'boxes'}).rpdbStyle(), 'boxes', 'a free style');
expect(prefs({rpdbStyle: 'stripes'}).rpdbStyle(), 'off', 'not a style');
expect(prefs({rpdbStyle: 4}).rpdbStyle(), 'off', 'a style that is not a string');
expect(prefs({rpdbKey: ' t1-typed-0123456789 '}, {rpdbKey: 't1-mine-0123456789'}).rpdbKey(), 't1-typed-0123456789', 'the key typed on the TV wins');

var film = {id: 603, kind: 'movie', poster: '/matrix.jpg'}, show = {id: 1399, kind: 'tv', poster: '/got.jpg'};
var tmdbFilm = 'https://image.tmdb.org/t/p/w342/matrix.jpg', rpdb = 'https://api.ratingposterdb.com/';
var off = web({}).Data;
expect(off.poster(film, 'w342'), tmdbFilm, 'off: the poster is from TMDB');
expect(off.poster({id: 1, kind: 'movie'}, 'w342'), '', 'off: no poster without one');
expect(off.rated(off.poster(film, 'w342')), false, 'a poster from TMDB is not a rated one');
var boxes = web({rpdbStyle: 'boxes'}).Data;
expect(boxes.poster(film, 'w342'), rpdb + 't0-free-rpdb-boxes/tmdb/poster-default/movie-603.jpg?fallback=true', 'a free style: a film by its TMDB id');
expect(boxes.poster(show, 'w342'), rpdb + 't0-free-rpdb-boxes/tmdb/poster-default/series-1399.jpg?fallback=true', 'a free style: a show by its TMDB id');
expect(boxes.rated(boxes.poster(film, 'w342')), true, 'a poster from RPDB is a rated one');
expect(boxes.poster({id: 0, kind: 'movie', poster: '/x.jpg'}, 'w342'), 'https://image.tmdb.org/t/p/w342/x.jpg', 'no TMDB id: the poster from TMDB');
expect(web({rpdbStyle: 'custom'}).Data.poster(film, 'w342'), tmdbFilm, 'Custom without a key: the poster from TMDB');
expect(web({rpdbStyle: 'custom', rpdbKey: 't1 mine/0123456789'}).Data.poster(film, 'w342'),
  rpdb + 't1%20mine%2F0123456789/tmdb/poster-default/movie-603.jpg?fallback=true', 'Custom: the key typed on the TV, escaped');
// A poster RPDB didn't give (no such title, a refused key, out of reach): TMDB's instead, until the setting changes.
boxes.posterFailed(boxes.poster(film, 'w342'));
expect(boxes.poster(film, 'w342'), tmdbFilm, 'a rated poster that failed: the poster from TMDB');
expect(boxes.rated(boxes.poster(show, 'w342')), true, 'the other posters stay rated');
boxes.rpdbChanged();
expect(boxes.rated(boxes.poster(film, 'w342')), true, 'asked again once the setting changes');

// Dollar toggle & live Data.currency across FX conversion and dollar fallback.
var br = loadData({}, {currency: 'BRL'});
expect(br.Data.currency, 'BRL', 'BRL starts in BRL');
expect(br.Data.dollarRow(), true, 'BRL exposes Dollar row');
expect(br.Data.activeCoins().join(','), '0,1,2,3', 'BRL activates Dollar card');

var usd = loadData({}, {currency: 'USD'});
expect(usd.Data.currency, 'USD', 'USD starts in USD');
expect(usd.Data.dollarRow(), false, 'USD has no Dollar row');
expect(usd.Data.activeCoins().join(','), '0,1,2', 'USD omits Dollar card');

var fxCached = loadData({'fmtv.fxFor': JSON.stringify('COP')}, {currency: 'COP'});
expect(fxCached.Data.currency, 'COP', 'cached FX keeps COP');
expect(fxCached.Data.dollarRow(), true, 'cached FX exposes Dollar row');
expect(fxCached.Data.activeCoins().join(','), '0,1,2,3', 'cached FX activates Dollar card');
fxCached.Prefs.setCoin(3, false);
expect(fxCached.Data.dollarRow(), true, 'hiding Dollar card keeps Dollar toggle');
expect(fxCached.Data.activeCoins().join(','), '0,1,2', 'toggling Dollar off drops Dollar card');

var fxLive = loadData({}, {currency: 'COP'}, function (url) {
  if (url.indexOf('USDTCOP') >= 0) {
    return {status: 200, body: [
      {symbol: 'BTCUSDT', lastPrice: '90000', openPrice: '89000'},
      {symbol: 'ETHUSDT', lastPrice: '3000', openPrice: '2900'},
      {symbol: 'SOLUSDT', lastPrice: '200', openPrice: '190'},
      {symbol: 'USDTCOP', lastPrice: '4000', openPrice: '3950'}
    ]};
  }
  return {status: 400, body: {msg: 'Invalid symbol.'}};
});
expect(fxLive.Data.dollarRow(), false, 'COP has no Dollar row before FX discovery');
fxLive.Data.settingsChanged();
expect(fxLive.Data.currency, 'COP', 'FX discovery keeps COP');
expect(fxLive.Data.dollarRow(), true, 'FX discovery exposes Dollar row');
expect(fxLive.Data.activeCoins().join(','), '0,1,2,3', 'FX discovery activates Dollar card');

var inrFallback = loadData({}, {currency: 'INR'}, function (url) {
  if (url.indexOf('INR') < 0) {
    return {status: 200, body: [
      {symbol: 'BTCUSDT', lastPrice: '90000', openPrice: '89000'},
      {symbol: 'ETHUSDT', lastPrice: '3000', openPrice: '2900'},
      {symbol: 'SOLUSDT', lastPrice: '200', openPrice: '190'}
    ]};
  }
  return {status: 400, body: {msg: 'Invalid symbol.'}};
});
inrFallback.Data.settingsChanged();
expect(inrFallback.Data.currency, 'USD', '400 on direct and FX pairs moves Data.currency to USD');
expect(inrFallback.Data.dollarRow(), false, 'dollar fallback drops Dollar row');
expect(inrFallback.Data.activeCoins().join(','), '0,1,2', 'dollar fallback omits Dollar card');

var haltedBr = loadData({}, {currency: 'BRL'}, function (url) {
  if (url.indexOf('BRL') >= 0) {
    return {status: 200, body: [
      {symbol: 'BTCBRL', lastPrice: '500000', openPrice: '500000', closeTime: 1}
    ]};
  }
  return {status: 200, body: [
    {symbol: 'BTCUSDT', lastPrice: '90000', openPrice: '89000', closeTime: Date.now()},
    {symbol: 'ETHUSDT', lastPrice: '3000', openPrice: '2900', closeTime: Date.now()},
    {symbol: 'SOLUSDT', lastPrice: '200', openPrice: '190', closeTime: Date.now()}
  ]};
});
haltedBr.Data.settingsChanged();
expect(haltedBr.Data.currency, 'USD', 'halted market moves Data.currency to USD');
expect(haltedBr.Data.dollarRow(), false, 'halted BRL market drops Dollar row');
expect(haltedBr.Data.activeCoins().join(','), '0,1,2', 'halted BRL market omits Dollar card');

// Theme > Schedule: dark from "Dark from" up to (not at) "Dark until", in minutes of the day, also across midnight.
expect(prefs({}).darkFrom(), 1140, 'dark from 19:00 until picked');
expect(prefs({}).darkUntil(), 390, 'dark until 6:30 until picked');
expect(prefs({darkFrom: 0, darkUntil: 1410}).darkFrom(), 0, 'midnight is a time');
expect(prefs({darkFrom: 0, darkUntil: 1410}).darkUntil(), 1410, 'the last half hour');
expect(prefs({darkFrom: '1200'}).darkFrom(), 1140, 'not a number');
expect(prefs({darkUntil: 1440}).darkUntil(), 390, 'past the day');
expect(prefs({darkFrom: -30}).darkFrom(), 1140, 'before the day');
function nightAt(stored, hour, minute, config) {
  return web(stored, config).Data.isNight(new Date(2026, 5, 15, hour, minute).getTime());
}
var across = {theme: 'schedule', darkFrom: 1320, darkUntil: 420};   // 22:00 to 7:00
expect(nightAt(across, 21, 59), false, 'schedule: a minute before it starts');
expect(nightAt(across, 22, 0), true, 'schedule: dark from its first minute');
expect(nightAt(across, 0, 0), true, 'schedule: dark across midnight');
expect(nightAt(across, 6, 59), true, 'schedule: its last minute');
expect(nightAt(across, 7, 0), false, 'schedule: light again at the end');
expect(nightAt(across, 13, 0), false, 'schedule: light by day');
var sameDay = {theme: 'schedule', darkFrom: 780, darkUntil: 1020};   // 13:00 to 17:00
expect(nightAt(sameDay, 12, 59), false, 'schedule in one day: before');
expect(nightAt(sameDay, 13, 0), true, 'schedule in one day: from');
expect(nightAt(sameDay, 16, 59), true, 'schedule in one day: until');
expect(nightAt(sameDay, 17, 0), false, 'schedule in one day: after');
expect(nightAt(sameDay, 23, 0), false, 'schedule in one day: not at night');
expect(nightAt({theme: 'schedule', darkFrom: 600, darkUntil: 600}, 10, 0), false, 'the same time twice: never dark');
expect(nightAt({theme: 'schedule'}, 20, 0), true, 'schedule: 19:00 to 6:30 until the times are picked');
expect(nightAt({theme: 'schedule'}, 12, 0), false, 'schedule: light at noon until the times are picked');
expect(nightAt({}, 12, 0, {theme: 'schedule'}), false, 'theme=schedule from the build');
expect(nightAt({}, 23, 0, {theme: 'schedule'}), true, 'theme=schedule from the build, at night');
expect(nightAt({theme: 'dark', darkFrom: 780, darkUntil: 1020}, 12, 0), true, 'Dark ignores the times');
expect(nightAt({theme: 'light', darkFrom: 780, darkUntil: 1020}, 14, 0), false, 'Light ignores the times');
expect(nightAt({theme: 'auto', darkFrom: 780, darkUntil: 1020}, 14, 0), false, 'Automatic ignores the times (6:00 and 18:00 without a forecast)');

// Background blur: low, medium (the canvas as it always was), high or off; anything else is medium.
expect(prefs({}).blur(), 1, 'medium until picked');
expect(prefs({blur: 0}).blur(), 0, 'low');
expect(prefs({blur: 2}).blur(), 2, 'high');
expect(prefs({blur: 3}).blur(), 3, 'off');
expect(prefs({blur: 4}).blur(), 1, 'no fifth level');
expect(prefs({blur: -1}).blur(), 1, 'no negative level');
expect(prefs({blur: 'high'}).blur(), 1, 'not a number');
// The canvas the photo is stretched from (home.js): 96, 48 or 24 wide, 16:9.
expect([0, 1, 2].map(function (b) { var w = 96 >> b; return w + 'x' + Math.round(w * 9 / 16); }).join(' '),
  '96x54 48x27 24x14', 'the canvas sizes; medium is index.html\'s 48x27');

// The shelf: each saved id once, in order (an LG with a site pinned to its home screen had saved 2065 copies, #534).
expect(prefs({}).shelf(), null, 'the default shelf until the editor is used');
expect(prefs({shelf: []}).shelf().join(','), '', 'a shelf emptied on the TV');
expect(prefs({shelf: ['a', 'b']}).shelf().join(','), 'a,b', 'the saved shelf');
expect(prefs({shelf: ['b', 'a', 'b', 'b', 'c', 'a']}).shelf().join(','), 'b,a,c', 'repeats come back once, in order');
expect(prefs({shelf: ['a', 7, null, 'b']}).shelf().join(','), 'a,b', 'only ids');
expect(prefs({shelf: 'a'}).shelf(), null, 'a shelf that is not a list');

// Open picks in (LG): the streaming apps, Nuvio or Litefin; config.properties' choice until one is made on the TV.
expect(prefs({}).openPicks(), 'apps', 'the streaming apps by default');
expect(prefs({}, {openPicksIn: 'nuvio'}).openPicks(), 'nuvio', 'open_picks_in=nuvio');
expect(prefs({}, {openPicksIn: 'litefin'}).openPicks(), 'litefin', 'open_picks_in=litefin');
expect(prefs({}, {openPicksIn: 'stremio'}).openPicks(), 'apps', 'an app it cannot open picks in');
expect(prefs({openPicks: 'apps'}, {openPicksIn: 'litefin'}).openPicks(), 'apps', 'the choice made on the TV wins');

if (failures) process.exit(1);
console.log('WebPrefsTest: all checks passed.');
