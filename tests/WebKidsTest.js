/*
 * kids_picks (web/ on LG and Samsung): with it on, only titles TMDB rates L or 10 for Brazil reach the picks and the
 * screensaver, whatever list they came from; with it off, nothing about the requests or the picks changes.
 * A stand-in answers for TMDB (the shapes of its /discover, /trending and details answers). Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

var DAY = 86400000;
var FAMILY = 10751, HORROR = 27, THRILLER = 53, CRIME = 80, ANIMATION = 16;

/** A title as the stand-in knows it: br is its Brazilian ratings (none: TMDB has no rating for Brazil). */
function title(id, kind, name, br, more) {
  var t = {id: id, kind: kind, name: name, br: br || [], genres: [FAMILY], adult: false, lists: []};
  for (var k in more) t[k] = more[k];
  return t;
}

var TITLES = [
  title(1, 'movie', 'Free', ['L'], {lists: ['trending', 'discover']}),
  title(2, 'movie', 'Twelve', ['12'], {lists: ['trending']}),
  title(3, 'movie', 'Unrated', [], {lists: ['trending', 'discover']}),
  title(4, 'movie', 'Horror Rated Free', ['L'], {lists: ['trending', 'discover'], genres: [FAMILY, HORROR]}),
  title(5, 'movie', 'Ten And Fourteen', ['10', '14'], {lists: ['discover']}),
  title(6, 'movie', 'Lowercase', [' l '], {lists: ['discover']}),
  title(7, 'movie', 'Adult', ['L'], {lists: ['discover'], adult: true}),
  title(8, 'movie', 'Ten', ['10'], {lists: ['discover']}),
  title(9, 'movie', 'Crime In Its Details', ['L'], {lists: ['discover'], detailGenres: [FAMILY, CRIME]}),
  title(10, 'movie', 'Cartoon', ['L'], {lists: ['discover'], genres: [ANIMATION]}),
  title(11, 'movie', 'Sixteen', ['16'], {lists: ['discover']}),
  title(12, 'movie', 'Adult In Its Details', ['L'], {lists: ['discover'], detailAdult: true}),
  title(21, 'tv', 'Show Ten', ['10'], {lists: ['trending']}),
  title(22, 'tv', 'Show Sixteen', ['16'], {lists: ['trending', 'discover']}),
  title(23, 'tv', 'Show Free', ['L'], {lists: ['discover']}),
  title(24, 'tv', 'Show Unrated', [], {lists: ['discover']}),
  title(25, 'tv', 'Show Thriller', ['L'], {lists: ['discover'], genres: [THRILLER]}),
  title(26, 'tv', 'Show Self Rated', ['AL'], {lists: ['discover']}),
  title(27, 'tv', 'Show Eighteen And Free', ['L', '18'], {lists: ['discover']})
];
var ALLOWED = ['movie:1', 'movie:6', 'movie:8', 'movie:10', 'tv:21', 'tv:23', 'tv:26'];

function param(url, name) {
  var m = new RegExp('[?&]' + name.replace(/\./g, '\\.') + '=([^&]*)').exec(url);
  return m ? decodeURIComponent(m[1]) : null;
}

/** TMDB's answer for a path, or null for a 500. */
function tmdb(url, world) {
  var path = url.replace(/^https:\/\/api\.tmdb\.org\/3/, '').replace(/\?.*$/, '');
  if (world.down) return null;
  if (path === '/watch/providers/movie') return {results: [{provider_name: 'Netflix', provider_id: 8}]};
  var list = /^\/(trending|discover)\/(movie|tv)/.exec(path);
  if (list) {
    var without = (param(url, 'without_genres') || '').split(','), out = [];
    for (var i = 0; i < TITLES.length; i++) {
      var t = TITLES[i], skip = t.kind !== list[2] || t.lists.indexOf(list[1]) < 0;
      for (var g = 0; g < t.genres.length && list[1] === 'discover'; g++) skip = skip || without.indexOf(String(t.genres[g])) >= 0;
      // certification.lte=10 in Brazil: L or 10. Like TMDB, the stand-in leaves a title's other ratings to the caller.
      if (list[1] === 'discover' && param(url, 'certification.lte') === '10' && param(url, 'certification_country') === 'BR') {
        var low = false;
        for (var b = 0; b < t.br.length; b++) low = low || /^\s*(l|10)\s*$/i.test(t.br[b]);
        skip = skip || !low;
      }
      if (!skip) out.push({id: t.id, title: t.name, name: t.name, backdrop_path: '/b' + t.id + '.jpg', poster_path: '/p' + t.id + '.jpg', genre_ids: t.genres, adult: t.adult});
    }
    return {results: out};
  }
  var one = /^\/(movie|tv)\/(\d+)$/.exec(path);
  if (!one) return null;
  for (var j = 0; j < TITLES.length; j++) {
    var d = TITLES[j];
    if (d.kind !== one[1] || String(d.id) !== one[2]) continue;
    if (world.failing[d.kind + ':' + d.id]) return null;
    var o = {id: d.id, title: d.name, name: d.name, original_title: d.name, original_name: d.name, original_language: 'en',
      adult: d.adult || !!d.detailAdult, genres: (d.detailGenres || d.genres).map(function (id) { return {id: id, name: 'Genre ' + id}; }),
      runtime: 95, number_of_seasons: 2, poster_path: '/p' + d.id + '.jpg', images: {backdrops: []},
      'watch/providers': {results: {BR: {flatrate: [{provider_name: 'Netflix', provider_id: 8}]}}}};
    var parts = (param(url, 'append_to_response') || '').split(',');
    if (parts.indexOf('release_dates') >= 0 && d.kind === 'movie') {
      o.release_dates = {results: [
        {iso_3166_1: 'US', release_dates: [{certification: 'R', type: 3}]},
        {iso_3166_1: 'BR', release_dates: d.br.map(function (c) { return {certification: c, type: 3}; }).concat([{certification: '', type: 4}])}
      ]};
    }
    if (parts.indexOf('content_ratings') >= 0 && d.kind === 'tv') {
      o.content_ratings = {results: [{iso_3166_1: 'US', rating: 'TV-MA', descriptors: []}]
          .concat(d.br.map(function (c) { return {iso_3166_1: 'BR', rating: c, descriptors: []}; }))};
    }
    return o;
  }
  return null;
}

/** The web app's data.js on a TV with Netflix: {Data, urls (what it asked TMDB), world, storage, clock}. */
function start(config, storage, world) {
  var tv = {urls: [], world: world || {failing: {}}, storage: storage || {}, clock: {now: Date.UTC(2026, 10, 30, 15)}};
  function Clock(a) { return arguments.length ? new Date(a) : new Date(tv.clock.now); }
  Clock.now = function () { return tv.clock.now; };
  function Request() {}
  Request.prototype.open = function (method, url) { this.url = url; };
  Request.prototype.setRequestHeader = function () {};
  Request.prototype.send = function () {
    var body = null;
    if (this.url.indexOf('https://api.tmdb.org/3/') === 0) { tv.urls.push(this.url.replace(/[?&]api_key=[^&]*/, '')); body = tmdb(this.url, tv.world); }
    this.readyState = 4;
    this.status = body ? 200 : 500;
    this.responseText = JSON.stringify(body);
    this.onreadystatechange();
  };
  var conf = {tmdbKey: 'k', tmdbRegion: 'BR', latitude: '-23.55', longitude: '-46.63', city: 'São Paulo', showCrypto: false};
  for (var k in config) conf[k] = config[k];
  var sandbox = {
    window: {CONFIG: conf},
    navigator: {language: 'pt-BR'},
    localStorage: {
      getItem: function (key) { return tv.storage.hasOwnProperty(key) ? tv.storage[key] : null; },
      setItem: function (key, value) { tv.storage[key] = String(value); }
    },
    I18N: {lang: 'en', base: 'en', locale: function () { return 'en-US'; }, name: function (s) { return s; }, digits: String},
    TV: {zone: function () { return ''; }},
    // Trakt (web/trakt.js) isn't what's tested here: never signed in.
    Trakt: {available: function () { return false; }, signedIn: function () { return false; }, stamp: function () { return ''; }},
    XMLHttpRequest: Request,
    Date: Clock,
    tr: function (s) { return s; },
    trf: function (s) { return s; },
    plural: function (s) { return s; },
    formatDate: function () { return ''; }
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8');
  vm.runInNewContext(code, sandbox, {filename: 'web/data.js'});
  tv.Data = sandbox.Data;
  tv.Data.setApps([{id: 'netflix', title: 'Netflix'}]);
  return tv;
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}
function keys(list) { return list.map(function (p) { return p.kind + ':' + p.id; }).sort().join(' '); }
function kept(tv) { return keys(JSON.parse(tv.storage['fmtv.recs'] || '{}').picks || []); }
/** Everything the home screen and the screensaver can show, over a day's hours. */
function shown(tv) {
  var seen = {}, out = [];
  for (var h = 0; h < 24; h++) {
    var list = tv.Data.showcase().concat(tv.Data.picks(null), tv.Data.picks('movie'), tv.Data.picks('tv'));
    for (var i = 0; i < list.length; i++) if (!seen[list[i].kind + ':' + list[i].id]) { seen[list[i].kind + ':' + list[i].id] = true; out.push(list[i]); }
    tv.clock.now += 3600000;
  }
  tv.clock.now -= 24 * 3600000;
  return keys(out);
}
function asked(tv, what) { return tv.urls.filter(function (u) { return u.indexOf(what) >= 0; }).length; }
/** The requests that only look up a rating (the details ask in the TV's language). */
function checks(tv) { return tv.urls.filter(function (u) { return /\/(movie|tv)\/\d+\?/.test(u) && u.indexOf('language=') < 0; }).length; }

// Off (the release, and every build that doesn't ask): nothing is asked about ratings, and nothing is left out.
var off = start({});
off.Data.refresh();
expect(asked(off, 'certification'), 0, 'off: no rating filter');
expect(asked(off, 'release_dates') + asked(off, 'content_ratings'), 0, 'off: no ratings asked');
expect(asked(off, 'without_genres'), 0, 'off: no genre left out');
expect(checks(off), 0, 'off: no extra request per title');
expect(off.storage.hasOwnProperty('fmtv.ratings'), false, 'off: nothing remembered');
expect(kept(off), keys(TITLES), 'off: every title');

// On: only L or 10 in Brazil, from trending and from the new releases, movies and shows.
var on = start({kidsPicks: true});
on.Data.refresh();
expect(kept(on), ALLOWED.slice().sort().join(' '), 'on: the list');
expect(shown(on), ALLOWED.slice().sort().join(' '), 'on: what shows');
var movies = on.urls.filter(function (u) { return u.indexOf('/discover/movie') >= 0; })[0] || '';
expect(param(movies, 'certification_country'), 'BR', 'on: TMDB filters the new movies by Brazil\'s rating');
expect(param(movies, 'certification.lte'), '10', 'on: up to 10');
expect(param(movies, 'without_genres'), '27,53,80', 'on: no horror, thriller or crime');
expect(param(movies, 'include_adult'), 'false', 'on: no adult titles');
var series = on.urls.filter(function (u) { return u.indexOf('/discover/tv') >= 0; })[0] || '';
expect(param(series, 'without_genres'), '27,53,80', 'on: the same genres out of the shows');
expect(param(series, 'certification.lte'), null, 'on: TMDB has no rating filter for shows');

// With Cartoons and anime off as well, both lists of genres go.
var both = start({kidsPicks: true, hideAnimation: true});
both.Data.refresh();
expect(param(both.urls.filter(function (u) { return u.indexOf('/discover/movie') >= 0; })[0] || '', 'without_genres'), '16,27,53,80', 'with hide_animation');
expect(shown(both), 'movie:1 movie:6 movie:8 tv:21 tv:23 tv:26', 'with hide_animation: what shows');

// The answers are remembered: the next list (6 hours later) asks about no title again, and 31 days later about all.
var before = checks(on), ratings = Object.keys(JSON.parse(on.storage['fmtv.ratings'])).length;
on.clock.now += 7 * 3600000;
on.Data.refresh();
expect(checks(on), before, 'remembered for the next list');
expect(shown(on), ALLOWED.slice().sort().join(' '), 'the next list shows the same');
on.clock.now += 31 * DAY;
on.Data.refresh();
expect(checks(on) > before, true, 'asked again after 30 days');
expect(Object.keys(JSON.parse(on.storage['fmtv.ratings'])).length, ratings, 'one answer per title');

// The app opened again (the TV's storage): the remembered answers still decide, with TMDB out of reach.
var again = start({kidsPicks: true}, on.storage, {failing: {}, down: true});
again.Data.refresh();
expect(shown(again), ALLOWED.slice().sort().join(' '), 'opened again without TMDB');

// A rating that can't be read leaves the title out, and isn't remembered as a no.
var flaky = start({kidsPicks: true}, {}, {failing: {'movie:8': true, 'tv:23': true}});
flaky.Data.refresh();
expect(kept(flaky), 'movie:1 movie:10 movie:6 tv:21 tv:26', 'a failed check leaves it out of the list');
expect(shown(flaky), 'movie:1 movie:10 movie:6 tv:21 tv:26', 'and off the screen');
flaky.world.failing = {};
flaky.clock.now += 7 * 3600000;
flaky.Data.refresh();
expect(shown(flaky), ALLOWED.slice().sort().join(' '), 'and it comes once TMDB answers');

// A list kept by a build without kids_picks (an update): nothing of it shows before it's checked.
var update = start({kidsPicks: true}, JSON.parse(JSON.stringify(off.storage)), {failing: {}, down: true});
expect(shown(update), '', 'an older list, before any check');
update.Data.refresh();
expect(shown(update), '', 'an older list, TMDB out of reach');
update.world.down = false;
update.clock.now += 11 * 60000;   // a failed fetch waits 10 minutes
update.Data.refresh();
expect(shown(update), ALLOWED.slice().sort().join(' '), 'an older list, once checked');

// Turned off again in a later build: the full list comes back.
var back = start({}, JSON.parse(JSON.stringify(on.storage)));
back.Data.refresh();
expect(asked(back, 'certification'), 0, 'off again: no rating filter');
expect(kept(back), kept(off), 'off again: the full list');

if (failures) process.exit(1);
console.log('WebKidsTest: all checks passed.');
