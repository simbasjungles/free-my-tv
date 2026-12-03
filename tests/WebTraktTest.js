/*
 * Trakt on LG and Samsung (web/trakt.js, web/sha256.js and the picks' mix in web/data.js), against a stand-in for
 * api.trakt.tv and TMDB: the sign-in with a code (PKCE), a code that expires, the lists read page by page, one token
 * renewal at a time, and what the picks show of it. Nothing leaves this computer. Run by tools/test-web.sh.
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

/**
 * A page with web/'s scripts loaded: its own clock (advance(ms) runs the timers due), localStorage (store) and
 * requests, each answered by server(request) with {status, json, headers}, or null for no connection.
 */
function page(config, store, server) {
  var now = 1800000000000, timers = [], requests = [];
  function XHR() { this.headers = {}; this.readyState = 0; this.status = 0; this.responseText = ''; }
  XHR.prototype.open = function (method, url) { this.method = method; this.url = url; };
  XHR.prototype.setRequestHeader = function (name, value) { this.headers[name.toLowerCase()] = value; };
  XHR.prototype.getResponseHeader = function (name) { return (this.answer && this.answer.headers || {})[name] || null; };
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
    TV: {name: 'tizen', zone: function () { return 'America/New_York'; }},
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
  ['strings.js', 'sha256.js', 'trakt.js', 'data.js'].forEach(function (name) {
    vm.runInContext(fs.readFileSync(path.join(__dirname, '..', 'web', name), 'utf8'), context, {filename: 'web/' + name});
  });
  return {
    Trakt: vm.runInContext('Trakt', context),
    Data: vm.runInContext('Data', context),
    sha256: vm.runInContext('sha256', context),
    requests: requests,
    /** Lets ms pass, running every timer and answer that comes due (and the ones those start). */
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

function trakt(r) { return r.url.indexOf('https://api.trakt.tv') === 0 ? r.url.slice('https://api.trakt.tv'.length) : null; }
function b64url(buffer) { return buffer.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, ''); }
var SIGNED_IN = {access: 'ACCESS', refresh: 'REFRESH', expires: 1800000000000 + 20 * 3600000, user: 'ana'};

// MARK: - SHA-256

(function () {
  var p = page({}, {}, function () { return null; });
  ['', 'abc', 'dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk', new Array(1001).join('a'), new Array(56).join('x'), new Array(65).join('y')].forEach(function (text) {
    expect(Buffer.from(p.sha256(text)).toString('hex'), crypto.createHash('sha256').update(text, 'latin1').digest('hex'), 'sha256 of ' + text.length + ' characters');
  });
})();

// MARK: - Without a Client ID, and before the sign-in

(function () {
  var p = page({}, {}, function () { return {status: 200, json: {}}; });
  expect(p.Trakt.available(), false, 'no Client ID: no Trakt');
  p.Trakt.signIn();
  p.Trakt.activity(function () {});
  p.advance(60000);
  expect(p.requests.length, 0, 'no Client ID: nothing is asked');

  p = page({traktClientId: 'CLIENT', tmdbKey: 'k'}, {}, function () { return {status: 200, json: {}}; });
  expect(p.Trakt.available(), true, 'a Client ID: the row shows');
  expect(p.Trakt.signedIn(), false, 'not signed in yet');
  p.Trakt.activity(function () {});
  p.Trakt.lists(function () {});
  p.Data.setApps([{id: 'netflix', title: 'Netflix'}]);
  p.advance(60000);
  expect(p.to('trakt.tv').length, 0, 'until the sign-in, nothing talks to Trakt');
})();

// MARK: - Sign in with a code

(function () {
  var store = {}, polls = 0, changes = 0;
  var p = page({traktClientId: 'CLIENT'}, store, function (r) {
    switch (trakt(r)) {
      case '/oauth/device/code': return {status: 200, json: {device_code: 'DEVICE', user_code: 'AB12CD34', verification_url: 'https://trakt.tv/activate', expires_in: 600, interval: 5}};
      case '/oauth/device/token': return ++polls < 3 ? {status: 400} : {status: 200, json: {access_token: 'ACCESS', refresh_token: 'REFRESH', expires_in: 86400, created_at: 1800000000}};
      case '/users/settings': return {status: 200, json: {user: {username: 'ana'}}};
    }
    return {status: 404};
  });
  p.Trakt.onChange(function () { changes++; });
  p.Trakt.signIn();
  expect(p.Trakt.busy(), true, 'signing in');
  p.advance(100);
  expect(p.Trakt.code, 'AB12CD34', 'the code to type');
  expect(p.Trakt.url, 'trakt.tv/activate', 'where to type it');
  p.advance(4000);
  expect(polls, 0, 'not asked before the interval');
  p.advance(20000);
  expect(p.Trakt.signedIn(), true, 'signed in once the code is typed');
  expect(p.Trakt.user(), 'ana', 'the account name');
  expect(p.Trakt.busy(), false, 'no longer signing in');
  expect(p.Trakt.code, '', 'the code is gone');
  expect(changes >= 3, true, 'the row hears each step');
  var start = p.to('/oauth/device/code')[0].body, last = p.to('/oauth/device/token').pop().body;
  expect(start.code_challenge_method, 'S256', 'PKCE with SHA-256');
  expect(start.code_challenge, b64url(crypto.createHash('sha256').update(last.code_verifier).digest()), 'the challenge is the hash of the verifier sent with the code');
  expect(/^[A-Za-z0-9_-]{43,128}$/.test(last.code_verifier), true, 'a verifier of the length PKCE asks');
  expect(JSON.stringify(p.requests).indexOf('secret') < 0, true, 'no client secret anywhere');
  expect(p.to('/users/settings')[0].headers.authorization, 'Bearer ACCESS', 'the token goes as a header');
  expect(JSON.parse(store['fmtv.trakt']).refresh, 'REFRESH', 'the tokens are kept on the TV');
  var before = p.requests.length;
  p.advance(3600000);
  expect(p.requests.length, before, 'nothing more is asked once signed in');

  // Signing out forgets them and revokes the token.
  p.Trakt.signOut();
  p.advance(100);
  expect(p.Trakt.signedIn(), false, 'signed out');
  expect(store['fmtv.trakt'], '{}', 'the tokens are gone');
  expect(p.to('/oauth/revoke')[0].body.token, 'ACCESS', 'the token is revoked on Trakt');
})();

// A code nobody types expires: a message, and Trakt is left alone until OK asks for a new one.
(function () {
  var p = page({traktClientId: 'CLIENT'}, {}, function (r) {
    if (trakt(r) === '/oauth/device/code') return {status: 200, json: {device_code: 'DEVICE', user_code: 'AB12CD34', expires_in: 600, interval: 5}};
    return {status: 400};
  });
  p.Trakt.signIn();
  p.advance(599000);
  expect(p.Trakt.busy(), true, 'still waiting for the code');
  p.advance(10000);
  expect(p.Trakt.busy(), false, 'the code expired: no longer waiting');
  expect(p.Trakt.message(), 'The code expired. Press OK for a new one.', 'the expired code is said');
  expect(p.Trakt.code, '', 'the expired code is not shown');
  var asked = p.requests.length;
  expect(p.to('/oauth/device/code').length, 1, 'no new code by itself');
  p.advance(24 * 3600000);
  expect(p.requests.length, asked, 'a TV left there asks Trakt nothing more');
  p.Trakt.signIn();
  p.advance(100);
  expect(p.to('/oauth/device/code').length, 2, 'OK asks for a new code');
  expect(p.Trakt.message(), '', 'and the message goes');
})();

// Declined on Trakt, a code Trakt says is gone, a code it doesn't know, and no connection.
[[418, 'Sign-in declined on Trakt.'], [410, 'The code expired. Press OK for a new one.'], [404, "Couldn't sign in: HTTP 404"]].forEach(function (c) {
  var p = page({traktClientId: 'CLIENT'}, {}, function (r) {
    if (trakt(r) === '/oauth/device/code') return {status: 200, json: {device_code: 'DEVICE', user_code: 'AB12CD34', expires_in: 600, interval: 5}};
    return {status: c[0]};
  });
  p.Trakt.signIn();
  p.advance(6000);
  expect(p.Trakt.message(), c[1], 'HTTP ' + c[0] + ' while waiting');
  expect(p.Trakt.busy(), false, 'HTTP ' + c[0] + ' ends the wait');
  var asked = p.requests.length;
  p.advance(3600000);
  expect(p.requests.length, asked, 'HTTP ' + c[0] + ': nothing more is asked');
});
(function () {
  var p = page({traktClientId: 'CLIENT'}, {}, function () { return null; });
  p.Trakt.signIn();
  p.advance(100);
  expect(p.Trakt.message(), "Couldn't sign in: No connection", 'no connection');
  expect(p.Trakt.busy(), false, 'no connection ends it');
})();

// MARK: - The lists, page by page

function items(type, from, count) {
  var out = [];
  for (var i = from; i < from + count; i++) {
    var o = {last_watched_at: '2026-01-01T00:00:00.000Z', last_updated_at: '2026-01-01T00:00:00.000Z', listed_at: '2026-01-01T00:00:00.000Z'};
    o[type] = {ids: {tmdb: i, trakt: 100000 + i}};
    out.push(o);
  }
  return out;
}

/** Trakt with `movies` watched movies, served as it does: `applied` a page at most whatever is asked, with its headers or without. */
function paged(movies, applied, headers) {
  return function (r) {
    var p = trakt(r) || '', q = /[?&]page=(\d+)/.exec(p), pageNo = q ? +q[1] : 1;
    if (p.indexOf('/sync/last_activities') === 0) return {status: 200, json: {all: '2026-11-01T00:00:00.000Z'}};
    if (p.indexOf('/sync/watched/movies') === 0) {
      if (!applied) return {status: 200, json: items('movie', 1, movies)};   // not paged at all: `page` is ignored
      var from = (pageNo - 1) * applied, n = Math.max(0, Math.min(applied, movies - from));
      return {status: 200, json: items('movie', 1 + from, n), headers: headers ? {'X-Pagination-Page-Count': String(Math.ceil(movies / applied))} : {}};
    }
    if (p.indexOf('/sync/') === 0 || p.indexOf('/recommendations/') === 0) return {status: 200, json: [], headers: headers ? {'X-Pagination-Page-Count': '1'} : {}};
    return {status: 404};
  };
}

[[600, 250, true, 3], [600, 100, true, 6], [600, 250, false, 3], [600, 100, false, 7], [250, 250, true, 1], [250, 250, false, 2],
  [600, 0, false, 2], [40, 250, true, 1], [0, 250, true, 1]].forEach(function (c) {
  var label = c[0] + ' watched movies, ' + (c[1] ? c[1] + ' a page' : 'not paged') + (c[2] ? '' : ', the page count hidden');
  var p = page({traktClientId: 'CLIENT'}, {'fmtv.trakt': JSON.stringify(SIGNED_IN)}, paged(c[0], c[1], c[2])), got = null;
  p.Trakt.lists(function (err, L) { got = err ? String(err.message) : Object.keys(L.watched).length; });
  p.advance(60000);
  expect(got, c[0], label + ': all of them');
  expect(p.to('/sync/watched/movies').length, c[3], label + ': requests');
  expect(/[?&]limit=250&page=1$/.test(p.to('/sync/watched/movies')[0].url), true, label + ': 250 a page asked');
});

// A page of the watched titles failing fails the whole (the picks would bring back what was seen); the watchlist's
// keeps what came.
(function () {
  var p = page({traktClientId: 'CLIENT'}, {'fmtv.trakt': JSON.stringify(SIGNED_IN)}, function (r) {
    if (/sync\/watched\/movies.*page=2/.test(r.url)) return {status: 502};
    return paged(600, 250, true)(r);
  }), got = 'nothing';
  p.Trakt.lists(function (err, L) { got = err ? 'failed' : L; });
  p.advance(60000);
  expect(got, 'failed', 'half a watched list is no list');
})();

// An answer that isn't a list where one is due (a proxy's page, Trakt's error object) leaves that part out: an
// exception there would end the chain, and the picks would never be fetched again until a restart.
(function () {
  [{}, {error: 'x'}, 'text', [null, {type: 'movie'}]].forEach(function (odd) {
    var p = page({traktClientId: 'CLIENT'}, {'fmtv.trakt': JSON.stringify(SIGNED_IN)}, function (r) {
      var t = trakt(r) || '';
      if (t.indexOf('/sync/playback') === 0 || t.indexOf('/recommendations/') === 0) return {status: 200, json: odd};
      return paged(3, 250, true)(r);
    }), got = 'nothing';
    p.Trakt.lists(function (err, L) { got = err ? 'failed' : Object.keys(L.watched).length + ' watched, ' + L.progress.length + ' in progress'; });
    p.advance(60000);
    expect(got, '3 watched, 0 in progress', 'playback and recommendations answered ' + JSON.stringify(odd));
  });
})();

// MARK: - The token: one renewal at a time, kept when Trakt doesn't answer

(function () {
  var store = {'fmtv.trakt': JSON.stringify({access: 'OLD', refresh: 'REFRESH', expires: 1800000000000 + 60000, user: 'ana'})}, answers = [];
  var p = page({traktClientId: 'CLIENT'}, store, function (r) {
    if (trakt(r) === '/oauth/token') return {status: 200, json: {access_token: 'NEW', refresh_token: 'REFRESH2', expires_in: 86400, created_at: 1800000000}};
    return {status: 200, json: {all: r.headers.authorization}};
  });
  p.Trakt.activity(function (err, a) { answers.push(a); });
  p.Trakt.activity(function (err, a) { answers.push(a); });
  p.advance(1000);
  expect(p.to('/oauth/token').length, 1, 'two requests, one renewal');
  expect(p.to('/oauth/token')[0].body, {refresh_token: 'REFRESH', client_id: 'CLIENT', redirect_uri: 'urn:ietf:wg:oauth:2.0:oob', grant_type: 'refresh_token'}, 'the renewal Trakt expects, without a secret');
  expect(answers, ['Bearer NEW', 'Bearer NEW'], 'both go on with the new token');
  expect(JSON.parse(store['fmtv.trakt']).refresh, 'REFRESH2', 'the new refresh token is kept');
  expect(JSON.parse(store['fmtv.trakt']).user, 'ana', 'the account name stays');

  store = {'fmtv.trakt': JSON.stringify({access: 'OLD', refresh: 'REFRESH', expires: 0, user: 'ana'})};
  p = page({traktClientId: 'CLIENT'}, store, function () { return null; });
  var error = null;
  p.Trakt.activity(function (err) { error = err; });
  p.advance(1000);
  expect(!!error, true, 'no connection: the request fails');
  expect(p.Trakt.signedIn(), true, 'no connection: still signed in');

  var changes = 0;
  p = page({traktClientId: 'CLIENT'}, store, function () { return {status: 401}; });
  p.Trakt.onChange(function () { changes++; });
  p.Trakt.activity(function () {});
  p.advance(1000);
  expect(p.Trakt.signedIn(), false, 'Trakt refused the refresh token: signed out here too');
  expect(changes, 1, 'and the row hears it');
})();

// MARK: - The picks

/** TMDB with every title on Netflix; `trending` and `fresh` are the ids it lists (for movies and shows alike). */
function tmdb(r, trending, fresh) {
  var u = r.url.slice('https://api.tmdb.org/3'.length), m = /^\/(movie|tv)\/(\d+)\?/.exec(u);
  function list(ids) { return {status: 200, json: {results: ids.map(function (id) { return {id: id, title: 'Movie ' + id, name: 'Show ' + id, backdrop_path: '/b' + id + '.jpg', poster_path: '/p.jpg', genre_ids: []}; })}}; }
  if (u.indexOf('/watch/providers/movie') === 0) return {status: 200, json: {results: [{provider_name: 'Netflix', provider_id: 8}]}};
  if (u.indexOf('/trending/') === 0) return list(trending);
  if (u.indexOf('/discover/') === 0) return list(fresh);
  if (m) {
    return {status: 200, json: {id: +m[2], title: 'Movie ' + m[2], name: 'Show ' + m[2], original_title: 'x', original_name: 'x', original_language: 'en',
      poster_path: '/p.jpg', genres: [{name: 'Drama'}], runtime: 100, number_of_seasons: 2, images: {backdrops: [{file_path: '/b' + m[2] + '.jpg', width: 1920, iso_639_1: null}]},
      'watch/providers': {results: {US: {flatrate: [{provider_name: 'Netflix', provider_id: 8}]}}}}};
  }
  return {status: 404};
}

(function () {
  var activity = '2026-11-01T00:00:00.000Z', store = {'fmtv.trakt': JSON.stringify(SIGNED_IN), 'fmtv.prefs': JSON.stringify({cards: 5})};
  var p = page({traktClientId: 'CLIENT', tmdbKey: 'k', tmdbRegion: 'US'}, store, function (r) {
    var t = trakt(r);
    if (t === null) return r.url.indexOf('https://api.tmdb.org/3') === 0 ? tmdb(r, [1, 2, 3, 4, 5, 6], [7, 8, 9]) : {status: 404};
    var ok = {'X-Pagination-Page-Count': '1'};
    if (t.indexOf('/sync/last_activities') === 0) return {status: 200, json: {all: activity}};
    if (t.indexOf('/sync/watched/movies') === 0) return {status: 200, headers: ok, json: items('movie', 1, 2)};   // movies 1 and 2 are seen
    if (t.indexOf('/sync/watched/shows') === 0) return {status: 200, headers: ok, json: [{last_watched_at: '2026-10-01T00:00:00.000Z', show: {ids: {tmdb: 50, trakt: 500}}}]};
    if (t.indexOf('/sync/playback') === 0) return {status: 200, json: [{type: 'episode', paused_at: '2026-10-20T00:00:00.000Z', episode: {season: 3, number: 7}, show: {ids: {tmdb: 60, trakt: 600}}}]};
    if (t.indexOf('/shows/500/progress/watched') === 0) return {status: 200, json: {aired: 10, completed: 4, next_episode: {season: 2, number: 5}}};
    if (t.indexOf('/sync/watchlist/movies') === 0) return {status: 200, headers: ok, json: [{listed_at: '2026-10-02T00:00:00.000Z', movie: {ids: {tmdb: 70}}}, {listed_at: '2026-10-03T00:00:00.000Z', movie: {ids: {tmdb: 2}}}]};
    if (t.indexOf('/sync/watchlist/shows') === 0) return {status: 200, headers: ok, json: []};
    if (t.indexOf('/recommendations/movies') === 0) return {status: 200, json: [{ids: {tmdb: 80}}]};
    if (t.indexOf('/recommendations/shows') === 0) return {status: 200, json: [{ids: {tmdb: 90}}]};
    return {status: 404};
  });
  p.Data.setApps([{id: 'netflix', title: 'Netflix'}]);
  p.Data.traktChanged();
  p.advance(60000);
  var both = p.Data.picks(null), keys = both.map(function (x) { return x.kind + ':' + x.id; }), metas = both.map(function (x) { return x.meta.split(' · ')[0]; });
  expect(both.length, 5, 'five picks');
  expect(keys.slice(0, 2), ['tv:60', 'tv:50'], 'first what they are in the middle of: the paused episode, then the next one of a show');
  expect(metas.slice(0, 2), ['Continue: S3 E7', 'Up next: S2 E5'], 'tagged with the episode, first in the line');
  expect(['movie:70', 'movie:80', 'tv:90'].indexOf(keys[2]) >= 0, true, 'then one from the watchlist or the recommendations (3 in 5 with those)');
  expect(['On your watchlist', 'Recommended on Trakt'].indexOf(metas[2]) >= 0, true, 'tagged as such');
  expect(both.slice(3).every(function (x) { return !x.mine && !x.tag; }), true, 'then TMDB\'s');
  expect(keys.indexOf('movie:1') < 0 && keys.indexOf('movie:2') < 0, true, 'none of them watched');
  var every = JSON.parse(store['fmtv.recs']).picks.map(function (x) { return x.kind + ':' + x.id; });
  expect(every.indexOf('movie:1') < 0 && every.indexOf('movie:2') < 0, true, 'what was watched stays out, from TMDB\'s and from the watchlist');
  expect(every.indexOf('tv:1') >= 0, true, 'a show with a watched movie\'s number is another title');
  expect(p.Data.picks('movie').every(function (x) { return x.kind === 'movie'; }), true, 'the Movies tab holds movies');

  // Ten minutes later one small request; the list comes again only when the account changed.
  var lists = p.to('/sync/watched/movies').length, checks0 = p.to('/sync/last_activities').length;
  p.advance(11 * 60000);
  p.Data.refresh();
  p.advance(30000);
  expect(p.to('/sync/last_activities').length, checks0 + 1, 'one check after ten minutes');
  expect(p.to('/sync/watched/movies').length, lists, 'nothing changed: the lists are not read again');
  activity = '2026-11-02T00:00:00.000Z';
  p.advance(11 * 60000);
  p.Data.refresh();
  p.advance(60000);
  expect(p.to('/sync/watched/movies').length, lists + 1, 'the account changed: the lists come again');

  // Signed out: TMDB's alone again, and Trakt is asked nothing more.
  p.Trakt.onChange(function () { p.Data.traktChanged(); });
  p.Trakt.signOut();
  p.advance(60000);
  var after = p.Data.picks(null);
  expect(after.length, 5, 'signed out: still five picks');
  expect(after.every(function (x) { return !x.mine && !x.tag; }), true, 'signed out: TMDB\'s alone');
  var asked = p.to('trakt.tv').length;
  p.advance(3 * 3600000);
  p.Data.refresh();
  p.advance(60000);
  expect(p.to('trakt.tv').length, asked, 'signed out: Trakt is asked nothing more');
})();

// Never signed in: the saved list's stamp is what it was before Trakt came, so an update fetches nothing again.
(function () {
  var store = {'fmtv.prefs': JSON.stringify({cards: 3})};
  var p = page({tmdbKey: 'k', tmdbRegion: 'US'}, store, function (r) { return r.url.indexOf('https://api.tmdb.org/3') === 0 ? tmdb(r, [1, 2, 3, 4], [5, 6]) : {status: 404}; });
  p.Data.setApps([{id: 'netflix', title: 'Netflix'}]);
  p.Data.traktChanged();
  p.advance(60000);
  expect(/:trakt|::/.test(JSON.parse(store['fmtv.recs']).stamp), false, 'no Trakt in the stamp without a sign-in');
  expect(p.Data.picks(null).length, 3, 'the picks as before');
})();

if (failures) process.exit(1);
console.log('WebTraktTest: ' + checks + ' checks passed.');
