/*
 * The first top button's setting (Home Settings > Live TV button, web/ on LG and Samsung): the choice kept on the TV
 * is checked, and anything unexpected falls back to Live TV. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

function web(stored, config) {
  var sandbox = {
    window: {CONFIG: config || {}},
    navigator: {language: 'en-US'},
    localStorage: {
      getItem: function () { return stored === undefined ? null : JSON.stringify(stored); },
      setItem: function () {}
    },
    I18N: {},
    TV: {zone: function () { return ''; }},
    XMLHttpRequest: function () {}
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8');
  vm.runInNewContext(code, sandbox, {filename: 'web/data.js'});
  return sandbox;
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

if (failures) process.exit(1);
console.log('WebPrefsTest: all checks passed.');
