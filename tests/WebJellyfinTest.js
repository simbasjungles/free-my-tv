/*
 * Jellyfin picks on LG (web/jellyfin.js and the picks in web/data.js), against a stand-in for a Jellyfin server and
 * TMDB: the server's address, the Quick Connect sign-in, and picks that are only titles the server has while they
 * open in Litefin. Nothing leaves this computer. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm'), crypto = require('crypto');

var failures = 0, checks = 0;
function expect(actual, want, label) {
  checks++;
  if (JSON.stringify(actual) === JSON.stringify(want)) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

function page(config, store, server) {
  var now = 1800000000000, timers = [], requests = [];
  function XHR() { this.headers = {}; this.readyState = 0; this.status = 0; this.responseText = ''; }
  XHR.prototype.open = function (method, url) { this.method = method; this.url = url; };
  XHR.prototype.setRequestHeader = function (name, value) { this.headers[name.toLowerCase()] = value; };
  XHR.prototype.getResponseHeader = function () { return null; };
  XHR.prototype.send = function (body) {
    var x = this, request = {method: x.method, url: x.url, headers: x.headers, body: body ? JSON.parse(body) : null};
    requests.push(request);
    timers.push({at: now, fn: function () {
      x.answer = server(request);
      x.readyState = 4;
      if (!x.answer) { if (x.onerror) x.onerror(); return; }
      x.status = x.answer.status;
      x.responseText = x.answer.json === undefined ? '' : JSON.stringify(x.answer.json);
      x.onreadystatechange();
    }});
  };
  var sandbox = {
    CONFIG: config,
    navigator: {language: 'en-US'},
    localStorage: {
      getItem: function (k) { return store.hasOwnProperty(k) ? store[k] : null; },
      setItem: function (k, v) { store[k] = String(v); }
    },
    TV: {name: 'webos', zone: function () { return 'America/New_York'; }},
    document: {documentElement: {}, body: {}},
    XMLHttpRequest: XHR,
    btoa: function (s) { return Buffer.from(s, 'binary').toString('base64'); },
    crypto: {getRandomValues: function (a) { return crypto.randomFillSync(a); }},
    setTimeout: function (fn, ms) { timers.push({at: now + (ms || 0), fn: fn}); return timers.length; },
    clearTimeout: function () {},
    clock: function () { return now; }
  };
  sandbox.window = sandbox;
  var context = vm.createContext(sandbox);
  vm.runInContext('Date.now = function () { return clock(); };', context);
  ['strings.js', 'sha256.js', 'trakt.js', 'jellyfin.js', 'data.js'].forEach(function (name) {
    vm.runInContext(fs.readFileSync(path.join(__dirname, '..', 'web', name), 'utf8'), context, {filename: 'web/' + name});
  });
  return {
    Jellyfin: vm.runInContext('Jellyfin', context),
    Data: vm.runInContext('Data', context),
    Prefs: vm.runInContext('Prefs', context),
    requests: requests,
    advance: function (ms) {
      var until = now + ms;
      for (;;) {
        var next = -1;
        for (var i = 0; i < timers.length; i++) if (timers[i].at <= until && (next < 0 || timers[i].at < timers[next].at)) next = i;
        if (next < 0) break;
        var t = timers.splice(next, 1)[0];
        if (t.at > now) now = t.at;
        t.fn();
      }
      now = until;
    },
    to: function (part) { return requests.filter(function (r) { return r.url.indexOf(part) >= 0; }); }
  };
}

var SERVER = 'http://192.168.1.20:8096';
var SIGNED_IN = JSON.stringify({device: 'fmtv-device', server: SERVER, token: 'TOKEN', userId: 'U1', user: 'daniel'});
var NETFLIX = {id: 'netflix', title: 'Netflix'}, LITEFIN = {id: 'org.litefin.app', title: 'Litefin'};
var ANIMATION = 16;

function jellyfin(r) { return r.url.indexOf(SERVER) === 0 ? r.url.slice(SERVER.length) : null; }
function keys(picks) { return picks.map(function (x) { return x.kind + ':' + x.id; }).sort(); }

/** TMDB: `trending` ids for movies and shows alike on the first page; only `onNetflix` ids stream on Netflix. */
function tmdb(r, trending, onNetflix, animated) {
  var u = r.url.slice('https://api.tmdb.org/3'.length), m = /^\/(movie|tv)\/(\d+)\?/.exec(u);
  function list(ids) { return {status: 200, json: {results: ids.map(function (id) { return {id: id, title: 'Movie ' + id, name: 'Show ' + id, backdrop_path: '/b' + id + '.jpg', poster_path: '/p.jpg', genre_ids: []}; })}}; }
  if (u.indexOf('/watch/providers/') === 0) return {status: 200, json: {results: [{provider_name: 'Netflix', provider_id: 8}]}};
  if (u.indexOf('/trending/') === 0) return list(/[?&]page=([2-9])/.test(u) ? [] : trending);
  if (u.indexOf('/discover/') === 0) return list([]);
  if (m) {
    var id = +m[2], cartoon = (animated || []).indexOf(m[1] + ':' + id) >= 0;
    return {status: 200, json: {id: id, title: 'Movie ' + id, name: 'Show ' + id, original_title: 'x', original_name: 'x', original_language: 'en',
      poster_path: '/p.jpg', genres: [cartoon ? {id: ANIMATION, name: 'Animation'} : {id: 18, name: 'Drama'}], runtime: 100, number_of_seasons: 2,
      images: {backdrops: [{file_path: '/b' + id + '.jpg', width: 1920, iso_639_1: null}]},
      'watch/providers': {results: {US: {flatrate: onNetflix.indexOf(id) >= 0 ? [{provider_name: 'Netflix', provider_id: 8}] : []}}}}};
  }
  return {status: 404};
}

/** The server's movies and shows, newest first: [kind, tmdb id, item id]. */
function library(items) {
  return {status: 200, json: {Items: items.map(function (x) {
    return {Name: x[0] + ' ' + x[1], Id: x[2], Type: x[0] === 'movie' ? 'Movie' : 'Series', ProviderIds: {Tmdb: String(x[1]), Imdb: 'tt' + x[1]}};
  })}};
}

// MARK: - The server's address

(function () {
  var p = page({}, {}, function () { return null; });
  [
    ['192.168.1.20:8096', 'http://192.168.1.20:8096', 'an address without http'],
    ['http://192.168.1.20:8096/', 'http://192.168.1.20:8096', 'a trailing slash'],
    ['  http://10.0.43.7:8096 ', 'http://10.0.43.7:8096', 'spaces around it'],
    ['http://172.20.1.1', 'http://172.20.1.1', 'the 172.16/12 range'],
    ['http://nas.local:8096', 'http://nas.local:8096', 'a .local name'],
    ['http://nas:8096', 'http://nas:8096', 'a one-word name'],
    ['https://jf.example.com/jellyfin', 'https://jf.example.com/jellyfin', 'https anywhere, with a base path'],
    ['http://jf.example.com', '', 'plain http off the home network'],
    ['http://172.32.0.1', '', 'plain http just past 172.16/12'],
    ['192.168.1.20:80960', '', 'a port past 65535'],
    ['192.168.1.256', '', 'a number past 255 in the address'],
    ['192.168.1', '', 'three numbers'],
    ['http://8.8.8.8:8096', '', 'plain http to a public address'],
    ['ftp://192.168.1.20', '', 'not http'],
    ['not a server', '', 'words']
  ].forEach(function (c) { expect(p.Jellyfin.address(c[0]), c[1], 'address: ' + c[2]); });

  expect(page({jellyfinServer: SERVER}, {}, function () { return null; }).Jellyfin.server(), SERVER, 'config.properties gives the first address');
  expect(page({jellyfinServer: 'http://jf.example.com'}, {}, function () { return null; }).Jellyfin.server(), '', 'a plain http address off the home network is no address');
  expect(page({jellyfinServer: SERVER}, {'fmtv.prefs': JSON.stringify({jellyfinServer: 'http://10.0.0.9:8096'})}, function () { return null; }).Jellyfin.server(),
    'http://10.0.0.9:8096', 'the address typed on the TV wins');
})();

(function () {
  var answers = {
    jellyfin: {status: 200, json: {ProductName: 'Jellyfin Server', Version: '10.11.5', Id: 'abc'}},
    other: {status: 200, json: {name: 'some other server'}}
  };
  var said = {};
  ['jellyfin', 'other', 'down'].forEach(function (kind) {
    var p = page({}, {}, function (r) { return jellyfin(r) === '/System/Info/Public' ? answers[kind] || null : null; });
    p.Jellyfin.checkServer(SERVER, function (err) { said[kind] = err ? {rejected: !!err.rejected} : 'ok'; });
    p.advance(1000);
  });
  expect(said, {jellyfin: 'ok', other: {rejected: true}, down: {rejected: false}}, 'the address is checked with the server');
})();

// MARK: - Sign in with Quick Connect

(function () {
  var store = {'fmtv.prefs': JSON.stringify({jellyfinServer: SERVER})}, polls = 0, changes = 0;
  var p = page({}, store, function (r) {
    switch (jellyfin(r)) {
      case '/QuickConnect/Enabled': return {status: 200, json: true};
      case '/QuickConnect/Initiate': return {status: 200, json: {Authenticated: false, Secret: 'SECRET', Code: '989130'}};
      case '/QuickConnect/Connect?secret=SECRET': return {status: 200, json: {Authenticated: ++polls >= 3, Secret: 'SECRET', Code: '989130'}};
      case '/Users/AuthenticateWithQuickConnect': return {status: 200, json: {AccessToken: 'TOKEN', User: {Id: 'U1', Name: 'daniel'}}};
      case '/Sessions/Logout': return {status: 204};
    }
    return {status: 404};
  });
  p.Jellyfin.onChange(function () { changes++; });
  expect(p.Jellyfin.signedIn(), false, 'not signed in yet');
  p.Jellyfin.signIn();
  expect(p.Jellyfin.busy(), true, 'signing in');
  p.advance(100);
  expect(p.Jellyfin.code, '989130', 'the code to approve in Jellyfin');
  expect(p.to('/QuickConnect/Initiate')[0].method, 'POST', 'Quick Connect starts with a POST');
  var auth = p.to('/QuickConnect/Initiate')[0].headers.authorization;
  expect(/^MediaBrowser Client="Free My TV", Device="LG TV", DeviceId="[^"]+", Version="[^"]+"$/.test(auth), true, 'the TV names itself to the server');
  p.advance(4000);
  expect(polls, 0, 'not asked before 5 seconds');
  p.advance(20000);
  expect(p.Jellyfin.signedIn(), true, 'signed in once the code is approved');
  expect(p.Jellyfin.user(), 'daniel', 'the account name');
  expect(p.Jellyfin.busy(), false, 'no longer signing in');
  expect(p.Jellyfin.code, '', 'the code is gone');
  expect(p.to('/Users/AuthenticateWithQuickConnect')[0].body, {Secret: 'SECRET'}, 'the approved secret becomes a token');
  expect(changes >= 3, true, 'the row hears each step');
  var kept = JSON.parse(store['fmtv.jellyfin']);
  expect([kept.server, kept.token, kept.userId], [SERVER, 'TOKEN', 'U1'], 'the token is kept on the TV with its server');
  var before = p.requests.length;
  p.advance(3600000);
  expect(p.requests.length, before, 'nothing more is asked once signed in');

  p.Jellyfin.signOut();
  p.advance(100);
  expect(p.Jellyfin.signedIn(), false, 'signed out');
  expect(JSON.parse(store['fmtv.jellyfin']).token, undefined, 'the token is gone');
  expect(JSON.parse(store['fmtv.jellyfin']).device, kept.device, 'the TV keeps its device id');
  var logout = p.to('/Sessions/Logout')[0] || {headers: {}};
  expect([logout.method, /Token="TOKEN"$/.test(logout.headers.authorization)], ['POST', true], 'the token is ended on the server');
})();

(function () {
  var p = page({}, {'fmtv.prefs': JSON.stringify({jellyfinServer: SERVER})}, function (r) {
    return jellyfin(r) === '/QuickConnect/Enabled' ? {status: 200, json: false} : {status: 200, json: {}};
  });
  p.Jellyfin.signIn();
  p.advance(1000);
  expect(p.Jellyfin.busy(), false, 'Quick Connect off: not waiting');
  expect(p.Jellyfin.message(), 'Quick Connect is off on this server.', 'Quick Connect off: said');
  expect(p.to('/QuickConnect/Initiate').length, 0, 'Quick Connect off: no code asked for');
})();

[['nobody approves it', {status: 200, json: {Authenticated: false}}, 610000], ['the server forgot it', {status: 404}, 6000]].forEach(function (c) {
  var p = page({}, {'fmtv.prefs': JSON.stringify({jellyfinServer: SERVER})}, function (r) {
    var j = jellyfin(r);
    if (j === '/QuickConnect/Enabled') return {status: 200, json: true};
    if (j === '/QuickConnect/Initiate') return {status: 200, json: {Authenticated: false, Secret: 'SECRET', Code: '989130'}};
    return c[1];
  });
  p.Jellyfin.signIn();
  p.advance(c[2]);
  expect(p.Jellyfin.busy(), false, c[0] + ': no longer waiting');
  expect(p.Jellyfin.message(), 'The code expired. Press OK for a new one.', c[0] + ': the code expired');
  expect(p.Jellyfin.code, '', c[0] + ': the code is not shown');
  var asked = p.requests.length;
  p.advance(24 * 3600000);
  expect(p.requests.length, asked, c[0] + ': the server is asked nothing more');
  p.Jellyfin.signIn();
  p.advance(100);
  expect(p.to('/QuickConnect/Initiate').length, 2, c[0] + ': OK asks for a new code');
});

(function () {
  var p = page({}, {'fmtv.prefs': JSON.stringify({jellyfinServer: SERVER})}, function () { return null; });
  p.Jellyfin.signIn();
  p.advance(1000);
  expect(p.Jellyfin.message(), "Couldn't sign in: No connection", 'no connection: said');
  expect(p.Jellyfin.busy(), false, 'no connection: not waiting');

  p = page({}, {}, function () { return {status: 200, json: true}; });
  p.Jellyfin.signIn();
  p.advance(1000);
  expect(p.requests.length, 0, 'no address: nothing is asked');
})();

(function () {
  var store = {'fmtv.jellyfin': SIGNED_IN, 'fmtv.prefs': JSON.stringify({jellyfinServer: 'http://192.168.1.30:8096'})};
  expect(page({}, store, function () { return null; }).Jellyfin.signedIn(), false, 'a token for another address is no sign-in');
})();

// Another server typed while a code shows: that code goes, and OK asks the new server for one.
(function () {
  var other = 'http://192.168.1.30:8096';
  var p = page({}, {'fmtv.prefs': JSON.stringify({jellyfinServer: SERVER})}, function (r) {
    if (/\/QuickConnect\/Enabled$/.test(r.url)) return {status: 200, json: true};
    if (/\/QuickConnect\/Initiate$/.test(r.url)) return {status: 200, json: {Secret: 'S', Code: r.url.indexOf(other) === 0 ? '222222' : '111111'}};
    return {status: 200, json: {Authenticated: false}};
  });
  p.Jellyfin.signIn();
  p.advance(100);
  expect(p.Jellyfin.code, '111111', 'the first server\'s code');
  p.Prefs.set('jellyfinServer', other);
  p.advance(5000);
  expect([p.Jellyfin.busy(), p.Jellyfin.code], [false, ''], 'another server: the old code goes');
  p.Jellyfin.signIn();
  p.advance(100);
  expect(p.Jellyfin.code, '222222', 'another server: its own code');
})();

// MARK: - The picks

function picksPage(options) {
  var o = options || {}, prefs = {openPicks: 'litefin', jellyfinServer: SERVER, cards: 6};
  for (var k in o.prefs || {}) prefs[k] = o.prefs[k];
  var store = {'fmtv.prefs': JSON.stringify(prefs)};
  if (o.signedIn !== false) store['fmtv.jellyfin'] = SIGNED_IN;
  var state = {
    server: o.server || function () { return library(o.library || []); },
    resume: o.resume || function () { return {status: 200, json: {Items: []}}; },
    nextUp: o.nextUp || function () { return {status: 200, json: {Items: []}}; }
  };
  var p = page({tmdbKey: 'k', tmdbRegion: 'US'}, store, function (r) {
    var j = jellyfin(r);
    if (j !== null) {
      if (j.indexOf('/Items?') === 0) return state.server(r);
      if (j.indexOf('/UserItems/Resume?') === 0) return state.resume(r);
      if (j.indexOf('/Shows/NextUp?') === 0) return state.nextUp(r);
      return {status: 404};
    }
    if (r.url.indexOf('https://api.tmdb.org/3') === 0) return tmdb(r, o.trending || [], o.onNetflix || [], o.animated);
    return {status: 404};
  });
  p.store = store;
  p.state = state;
  p.Data.setApps(o.apps || [NETFLIX, LITEFIN]);
  p.load = function () { p.Data.refresh(); p.advance(60000); return p.Data.showcase(); };
  return p;
}

var WORLD = {
  trending: [1, 2, 3, 4],
  onNetflix: [1, 2],
  library: [['movie', 20, 'm20'], ['tv', 21, 't21'], ['movie', 2, 'm2'], ['movie', 3, 'm3'], ['tv', 4, 't4']]
};

(function () {
  var p = picksPage(WORLD);
  var shown = p.load();
  expect(keys(shown), ['movie:2', 'movie:20', 'movie:3', 'tv:21', 'tv:4'], 'only what the server has: trending first, its newest filling up');
  expect(keys(shown).indexOf('movie:1') < 0, true, 'trending on Netflix but not on the server: left out');
  expect(keys(shown).indexOf('movie:3') >= 0, true, 'on the server but on none of the TV\'s apps: in');
  expect(shown.map(function (x) { return x.kind + ':' + x.id + '=' + x.jellyfinId; }).sort(),
    ['movie:20=m20', 'movie:2=m2', 'movie:3=m3', 'tv:21=t21', 'tv:4=t4'], 'each pick knows its item on the server');
  expect(shown.every(function (x) { return /· Jellyfin$/.test(x.meta); }), true, 'each pick says it is on Jellyfin');
  expect(shown.every(function (x) { return !!x.backdrop && !!x.title; }), true, 'the newest have their photo and title');
  var items = p.to(SERVER + '/Items?')[0];
  expect([/[?&]userId=U1(&|$)/.test(items.url), /Token="TOKEN"$/.test(items.headers.authorization)], [true, true], 'the library is read as the signed-in user');
  expect(/IncludeItemTypes=Movie%2CSeries|IncludeItemTypes=Movie,Series/.test(items.url), true, 'movies and shows only');
})();

// A big library comes in pages; one that fails leaves the newest, and a first one that fails leaves the picks from before.
(function () {
  var movies = [];
  for (var i = 0; i < 1100; i++) movies.push(['movie', 1000 + i, 'm' + i]);
  var hot = [];
  for (var h = 1; h <= 30; h++) { hot.push(h); movies[1050 + h] = ['movie', h, 'last' + h]; }   // the week's, all on the last page
  function paged(failAt) {
    return function (r) {
      var from = +/StartIndex=(\d+)/.exec(r.url)[1], many = +/Limit=(\d+)/.exec(r.url)[1];
      return from === failAt ? null : library(movies.slice(from, from + many));
    };
  }
  var p = picksPage({trending: hot, server: paged(-1)});
  var shown = p.load();
  expect(p.to(SERVER + '/Items?').length, 3, 'a big library: three pages');
  expect([shown.length, shown.every(function (x) { return x.jellyfinId === 'last' + x.id; })], [6, true], 'a big library: its last page counts');
  p = picksPage({trending: [2], onNetflix: [2], server: paged(500)});
  expect(p.load().length > 0, true, 'the second page fails: the newest are enough');

  p = picksPage({trending: [1, 2], onNetflix: [1, 2], server: function () { return null; }, prefs: {openPicks: 'apps'}});
  var before = keys(p.load());
  expect(before.length > 0, true, 'streaming apps first');
  p.Prefs.set('openPicks', 'litefin');
  p.Data.jellyfinChanged();
  p.advance(60000);
  expect(keys(p.Data.showcase()), before, 'the server\'s first list fails: the picks from before stay');
  p.state.server = function () { return library([['movie', 2, 'm2']]); };
  p.advance(11 * 60000);
  expect(keys(p.load()), ['movie:2'], 'the server answers later: its own');
})();

(function () {
  var many = [];
  for (var i = 101; i <= 140; i++) many.push(i);
  var p = picksPage({trending: many.concat([2, 3]), onNetflix: many, library: [['movie', 2, 'm2'], ['movie', 3, 'm3']]});
  expect(keys(p.load()), ['movie:2', 'movie:3'], 'many trending titles the server lacks don\'t crowd out the ones it has');
})();

(function () {
  var p = picksPage({trending: [1, 2], onNetflix: [1, 2], library: [['tv', 30, 't30'], ['movie', 2, 'm2']], animated: ['tv:30'], prefs: {hideAnimation: true}});
  expect(keys(p.load()), ['movie:2'], 'cartoons and anime off: the server\'s newest cartoon stays out');
})();

(function () {
  var p = picksPage(WORLD);
  expect(keys(p.load()).length, 5, 'Litefin: the server\'s');
  p.Prefs.set('openPicks', 'apps');
  p.Data.jellyfinChanged();
  expect(p.Data.showcase().filter(function (x) { return x.source === 'jellyfin'; }), [], 'streaming apps: the server\'s list goes at once, before the new one comes');
  var apps = p.load();
  expect(keys(apps), ['movie:1', 'movie:2', 'tv:1', 'tv:2'], 'streaming apps: what streams on them, as before');
  expect(apps.every(function (x) { return x.source !== 'jellyfin'; }), true, 'streaming apps: no server picks left');
  p.Prefs.set('openPicks', 'litefin');
  p.Data.jellyfinChanged();
  expect(p.Data.showcase().filter(function (x) { return x.source !== 'jellyfin'; }), [], 'Litefin again: the streaming apps\' list goes at once, before the server\'s comes');
  expect(keys(p.load()), ['movie:2', 'movie:20', 'movie:3', 'tv:21', 'tv:4'], 'Litefin again: the server\'s again');
})();

[
  ['not signed in', {signedIn: false}],
  ['Litefin not on the TV', {apps: [NETFLIX]}],
  ['picks open in the streaming apps', {prefs: {openPicks: 'apps'}}]
].forEach(function (c) {
  var o = {trending: WORLD.trending, onNetflix: WORLD.onNetflix, library: WORLD.library};
  for (var k in c[1]) o[k] = c[1][k];
  var p = picksPage(o);
  expect(keys(p.load()), ['movie:1', 'movie:2', 'tv:1', 'tv:2'], c[0] + ': the picks as before');
  expect(p.to(SERVER).length, 0, c[0] + ': the server is asked nothing');
});

(function () {
  var p = picksPage(WORLD);
  expect(keys(p.load()).length, 5, 'signed in: the server\'s picks');
  p.state.server = function () { return {status: 401}; };
  p.advance(7 * 3600000);
  var after = p.load();
  expect(p.Jellyfin.signedIn(), false, 'the server refused the token: signed out here too');
  expect(JSON.parse(p.store['fmtv.jellyfin']).token, undefined, 'and the token is forgotten');
  p.advance(60000);
  after = p.load();
  expect(keys(after), ['movie:1', 'movie:2', 'tv:1', 'tv:2'], 'signed out: the picks as before');
})();

(function () {
  var p = picksPage({trending: WORLD.trending, onNetflix: WORLD.onNetflix, server: function () { return null; }});
  expect(p.load(), [], 'the server out of reach from the start: no picks, rather than titles it may not have');
  expect(p.Data.recsError() !== '', true, 'and the error is kept');
  expect(p.Jellyfin.signedIn(), true, 'still signed in');

  p = picksPage(WORLD);
  expect(keys(p.load()).length, 5, 'a list from the server');
  p.state.server = function () { return null; };
  p.advance(7 * 3600000);
  expect(keys(p.load()), ['movie:2', 'movie:20', 'movie:3', 'tv:21', 'tv:4'], 'the server out of reach later: its last list stays');
})();

// MARK: - Continue watching

function movieItem(tmdbId, id) { return {Type: 'Movie', Id: id, Name: 'Movie ' + tmdbId, ProviderIds: {Tmdb: String(tmdbId)}}; }
function episodeItem(seriesId, season, episode, id) {
  return {Type: 'Episode', Id: id, Name: 'Episode', SeriesId: seriesId, ParentIndexNumber: season, IndexNumber: episode, ProviderIds: {Tmdb: '999' + episode}};
}
function items(list) { return function () { return {status: 200, json: {Items: list}}; }; }
function byKey(picks, key) { return picks.filter(function (x) { return x.kind + ':' + x.id === key; })[0] || null; }
function progress(p) {
  return p ? {tag: p.tag, mine: p.mine, item: p.jellyfinId, play: p.play === true} : null;
}

(function () {
  var p = picksPage({
    trending: WORLD.trending, onNetflix: WORLD.onNetflix, library: WORLD.library.concat([['tv', 50, 't50']]),
    resume: items([movieItem(3, 'm3'), episodeItem('t4', 1, 3, 'e4-1-3'), episodeItem('t-gone', 2, 2, 'e-gone')]),
    nextUp: items([episodeItem('t50', 2, 1, 'e50-2-1'), episodeItem('t4', 1, 4, 'e4-1-4')])
  });
  var shown = p.load();
  expect(progress(byKey(shown, 'movie:3')), {tag: 'Continue watching', mine: 'progress', item: 'm3', play: true}, 'a movie stopped partway: picked up where it was left');
  expect(progress(byKey(shown, 'tv:4')), {tag: 'Continue: S1 E3', mine: 'progress', item: 'e4-1-3', play: true}, 'an episode stopped partway: that episode');
  expect(progress(byKey(shown, 'tv:50')), {tag: 'Up next: S2 E1', mine: 'progress', item: 'e50-2-1', play: true}, 'a show watched up to an episode: the next one');
  expect(shown.filter(function (x) { return x.jellyfinId === 'e-gone'; }), [], 'an episode of a show the server no longer lists: left out');
  expect(p.Data.picks(null).slice(0, 2).every(function (x) { return x.mine === 'progress'; }), true, 'what was stopped partway comes first');
  var resume = p.to(SERVER + '/UserItems/Resume?')[0] || {url: '', headers: {}};
  expect([/[?&]userId=U1(&|$)/.test(resume.url), /Token="TOKEN"$/.test(resume.headers.authorization)], [true, true], 'continue watching is read as the signed-in user');
})();

(function () {
  var resume = [movieItem(3, 'm3')];
  var p = picksPage({trending: WORLD.trending, onNetflix: WORLD.onNetflix, library: WORLD.library, resume: function () { return {status: 200, json: {Items: resume}}; }});
  expect(progress(byKey(p.load(), 'movie:3')).tag, 'Continue watching', 'stopped partway: continue watching');
  var lists = p.to(SERVER + '/Items?').length;
  p.advance(10 * 60000);
  p.load();
  expect(p.to(SERVER + '/Items?').length, lists, 'nothing changed on the server: the picks aren\'t made again');
  resume = [];
  p.advance(60000);
  var after = p.load();
  expect(byKey(after, 'movie:3') && byKey(after, 'movie:3').mine, undefined, 'watched to the end: within a minute it is no longer a continue pick');
  resume = [movieItem(20, 'm20')];
  p.advance(60000);
  expect(progress(byKey(p.load(), 'movie:20')).tag, 'Continue watching', 'another one started: it comes within a minute');
})();

(function () {
  var p = picksPage({trending: WORLD.trending, onNetflix: WORLD.onNetflix, library: WORLD.library, resume: function () { return {status: 500}; }, nextUp: function () { return null; }});
  var shown = p.load();
  expect(keys(shown), ['movie:2', 'movie:20', 'movie:3', 'tv:21', 'tv:4'], 'continue watching out of reach: the server\'s other picks still come');
  expect(shown.filter(function (x) { return x.mine === 'progress'; }), [], 'and none is a continue pick');
})();

if (failures) process.exit(1);
console.log('WebJellyfinTest: all ' + checks + ' checks passed.');
