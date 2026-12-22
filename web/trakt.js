/*
 * Trakt (trakt.tv) on LG and Samsung, as Trakt.java on Android: only for someone who signs in with their own account,
 * and it only reads. The picks start with what they're in the middle of (a paused title, a show's next episode), bring
 * in their watchlist and Trakt's recommendations, and leave out what they've watched (data.js). Needs the person's own
 * API app (config.properties "trakt_client_id"); without it, or until they sign in, nothing here runs.
 *
 * Signing in is Trakt's device code with PKCE: Home Settings > Trakt shows a short code to type at trakt.tv/activate
 * on a phone. Only the Client ID is needed, so no secret is built into the package. The tokens stay in this app's
 * localStorage (fmtv.trakt), only sent to api.trakt.tv, never logged.
 */
var Trakt = (function () {
  'use strict';
  var API = 'https://api.trakt.tv', ID = String((window.CONFIG || {}).traktClientId || '').trim(), KEY = 'fmtv.trakt';
  // As on Android: watchlist titles and recommendations read per kind, and the shows watched most recently whose next
  // episode is looked up (one request each).
  var WATCHLIST_MAX = 12, RECOMMENDED_MAX = 10, UP_NEXT_SHOWS = 8;
  // Trakt's sync lists come in pages: 100 by default, 250 at most however many are asked, and it may apply fewer than
  // asked (a long history was cut at its first 100). Every page is read, up to PAGES_MAX.
  var PAGE = 250, PAGES_MAX = 40;
  var state = {code: '', url: '', message: ''}, busy = false, listeners = [];

  function load() { try { return JSON.parse(localStorage.getItem(KEY)) || {}; } catch (e) { return {}; } }
  function save(v) { try { localStorage.setItem(KEY, JSON.stringify(v)); } catch (e) {} }
  function changed() { for (var i = 0; i < listeners.length; i++) listeners[i](); }

  function base64url(bytes) {
    var s = '';
    for (var i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
    return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }

  /** n random bytes: the TV's crypto where it has one (the PKCE secret), else Math.random. */
  function random(n) {
    var out = [], i;
    try {
      var a = new Uint8Array(n);
      window.crypto.getRandomValues(a);
      for (i = 0; i < n; i++) out.push(a[i]);
    } catch (e) {
      for (i = 0; i < n; i++) out.push(Math.floor(Math.random() * 256));
    }
    return out;
  }

  /** One request: done(status, json or null, pages); 0 when it never answered. pages: Trakt's page count, 0 unknown. */
  function send(method, path, body, token, done) {
    var x = new XMLHttpRequest(), over = false;
    x.open(method, API + path, true);
    x.timeout = 15000;
    x.setRequestHeader('Content-Type', 'application/json');
    x.setRequestHeader('trakt-api-version', '2');
    x.setRequestHeader('trakt-api-key', ID);
    if (token) x.setRequestHeader('Authorization', 'Bearer ' + token);
    x.onreadystatechange = function () {
      if (x.readyState !== 4 || over) return;
      over = true;
      var json = null, pages = 0;
      try { json = x.responseText ? JSON.parse(x.responseText) : null; } catch (e) {}
      try { pages = parseInt(x.getResponseHeader('X-Pagination-Page-Count'), 10) || 0; } catch (e2) {}
      done(x.status, json, pages);
    };
    x.ontimeout = x.onerror = function () { if (!over) { over = true; done(0, null, 0); } };
    x.send(body ? JSON.stringify(body) : null);
  }

  function keep(t, user) {
    var v = load(), created = t.created_at || Math.floor(Date.now() / 1000);
    v.access = t.access_token;
    v.refresh = t.refresh_token;
    v.expires = (created + (t.expires_in || 86400)) * 1000;
    if (user !== undefined) v.user = user;
    save(v);
  }

  // MARK: - Sign in and out

  /**
   * Asks Trakt for a code (state.code, to type at state.url), then waits for it. As on Android, a code that expired
   * (10 minutes) ends it with a message, and OK asks for a new one: asking again by itself would keep a TV left on
   * that screen calling Trakt every 5 seconds for as long as it's on.
   */
  function signIn() {
    if (!ID || busy || signedIn()) return;
    busy = true;
    state.message = '';
    state.code = '';
    changed();
    // PKCE: a one-time secret for this sign-in; Trakt gets its hash now and the secret itself with the code.
    var verifier = base64url(random(48)), challenge = base64url(sha256(verifier));
    send('POST', '/oauth/device/code', {client_id: ID, code_challenge: challenge, code_challenge_method: 'S256'}, '', function (status, start) {
      if (status !== 200 || !start) {
        busy = false;
        state.message = trf("Couldn't sign in: {error}", {error: status ? 'HTTP ' + status : tr('No connection')});
        changed();
        return;
      }
      state.code = start.user_code;
      state.url = String(start.verification_url || 'https://trakt.tv/activate').replace(/^https?:\/\//, '');
      changed();
      var interval = Math.max(5, start.interval || 5) * 1000, until = Date.now() + (start.expires_in || 600) * 1000;
      function stop(message) { busy = false; state.code = ''; state.message = message; changed(); }
      (function poll() {
        if (!busy) return;   // signed out (or cancelled) meanwhile
        if (Date.now() > until) { stop(tr('The code expired. Press OK for a new one.')); return; }
        setTimeout(function () {
          send('POST', '/oauth/device/token', {code: start.device_code, client_id: ID, code_verifier: verifier}, '', function (s, t) {
            if (!busy) return;
            if (s === 200 && t) {
              keep(t, '');
              state.code = '';
              send('GET', '/users/settings', null, t.access_token, function (s2, me) {
                var v = load();
                v.user = s2 === 200 && me && me.user ? me.user.username || '' : '';
                save(v);
                busy = false;
                changed();
              });
              return;
            }
            if (s === 429) interval += 1000;   // slow down
            if (s === 418) { stop(tr('Sign-in declined on Trakt.')); return; }
            if (s === 410) until = 0;   // expired
            // Trakt doesn't know the code, or it was used already: waiting won't change that.
            if (s === 404 || s === 409) { stop(trf("Couldn't sign in: {error}", {error: 'HTTP ' + s})); return; }
            poll();   // 400: not typed yet (and no answer or a busy server: the next one may come)
          });
        }, interval);
      })();
    });
  }

  function signedIn() { return !!ID && !!load().refresh; }

  /** Signed out here, and the token revoked on Trakt (best effort: offline, it just lapses). */
  function signOut() {
    var v = load();
    busy = false;
    state.code = '';
    state.message = '';
    save({});
    if (v.access) send('POST', '/oauth/revoke', {token: v.access, client_id: ID}, '', function () {});
    changed();
  }

  // A renewal in flight: the requests that need a token wait for it, so the refresh token is spent once (two renewals
  // at a time would send the same one twice, and Trakt would refuse the second and sign the TV out).
  var renewing = null;

  /** A valid access token, renewed when it's about to expire (Trakt's last a day); done(error, token). */
  function token(done) {
    var v = load();
    if (!v.refresh) { done(new Error('not signed in')); return; }
    if (Date.now() < v.expires - 3600000) { done(null, v.access); return; }
    if (renewing) { renewing.push(done); return; }
    renewing = [done];
    var refresh = v.refresh;
    send('POST', '/oauth/token', {refresh_token: refresh, client_id: ID, redirect_uri: 'urn:ietf:wg:oauth:2.0:oob',
        grant_type: 'refresh_token'}, '', function (s, t) {
      var waiting = renewing, err = null, access = '';
      renewing = null;
      if (load().refresh !== refresh) err = new Error('not signed in');   // signed out (or in again) meanwhile
      else if (s === 400 || s === 401) {
        // Trakt refused the refresh token (the app was disconnected on trakt.tv): signed out here too. Only an answer
        // can say so: no answer (the network down as the TV wakes) leaves the tokens for next time.
        save({});
        err = new Error('Trakt signed this TV out');
        changed();
      } else if (s !== 200 || !t) err = new Error('Trakt returned HTTP ' + s);
      else { keep(t); access = t.access_token; }
      for (var i = 0; i < waiting.length; i++) waiting[i](err, access);
    });
  }

  function get(path, done) {
    token(function (err, access) {
      if (err) { done(err); return; }
      send('GET', path, null, access, function (s, json, pages) { done(s === 200 ? null : new Error('Trakt returned HTTP ' + s), json, pages); });
    });
  }

  /**
   * Every page of a sync list; done(error, items): with an error, the items are the pages that came before it. The last
   * page is the one Trakt's page count names, not the first short one: Trakt may apply a smaller limit than asked.
   * Where the browser hides that header, a page shorter than the first ends it, or an empty one, or the same page
   * again (a list that isn't paged).
   */
  function getAll(path, done) {
    var all = [], page = 1, size = 0, last = '', sep = path.indexOf('?') >= 0 ? '&' : '?';
    (function one() {
      get(path + sep + 'limit=' + PAGE + '&page=' + page, function (err, a, pages) {
        if (err || !(a instanceof Array)) { done(err || new Error('Trakt returned no list'), all); return; }
        var head = a.length ? JSON.stringify(a[0]) : '';
        if (!a.length || head === last) { done(null, all); return; }
        last = head;
        if (page === 1) size = a.length;
        all = all.concat(a);
        if ((pages ? page >= pages : a.length < size) || ++page > PAGES_MAX) { done(null, all); return; }
        one();
      });
    })();
  }

  /** {"movie": {"ids": {"tmdb": 603}}} or {"ids": …} → "movie:603" (Trakt's show is TMDB's tv); '' without one. */
  function key(item, type) {
    var o = item && item[type] ? item[type] : item, tmdb = o && o.ids ? o.ids.tmdb : 0;
    return tmdb > 0 ? (type === 'show' ? 'tv' : 'movie') + ':' + tmdb : '';
  }

  function byDate(field) { return function (x, y) { return x[field] < y[field] ? 1 : x[field] > y[field] ? -1 : 0; }; }

  /** A list's items, [] for an answer that isn't a list: a throw in these callbacks would end the chain, and data.js
   *  would wait for the picks until the app restarts. */
  function itemsOf(a) {
    return a instanceof Array ? a.filter(function (x) { return !!x && typeof x === 'object'; }) : [];
  }

  // MARK: - Lists

  /**
   * done(error, lists): {watched: {key: true}, progress: [{key, season, episode, paused}], watchlistMovies,
   * watchlistShows, recommendedMovies, recommendedShows: [keys], activity}. One part failing leaves the others, as on
   * Android; the watched titles failing (any page of them) fails the whole: the picks would bring back what was seen.
   */
  function lists(done) {
    var out = {watched: {}, progress: [], watchlistMovies: [], watchlistShows: [], recommendedMovies: [], recommendedShows: [], activity: ''};
    var at = {}, shows = [];
    function has(k) { for (var i = 0; i < out.progress.length; i++) if (out.progress[i].key === k) return true; return false; }
    // When each was last watched or marked watched: marking a show watched "on its release date" leaves
    // last_watched_at in the past, but last_updated_at is when it was marked (as Trakt.java's watched).
    function watched(path, type, next) {
      getAll(path, function (err, a) {
        if (err) { done(err); return; }
        for (var i = 0; i < a.length; i++) {
          var k = key(a[i], type);
          if (!k) continue;
          var w = a[i].last_watched_at || '', u = a[i].last_updated_at || '';
          out.watched[k] = true;
          at[k] = w > u ? w : u;
          if (type === 'show' && a[i].show && a[i].show.ids) shows.push({key: k, at: at[k], trakt: a[i].show.ids.trakt});
        }
        next();
      });
    }
    // Movies and episodes stopped partway, newest first; one watched since it was paused is left out.
    function playback(next) {
      get('/sync/playback?limit=20', function (err, a) {
        a = err ? [] : itemsOf(a).sort(byDate('paused_at'));
        for (var i = 0; i < a.length; i++) {
          var movie = a[i].type === 'movie', k = key(a[i], movie ? 'movie' : 'show'), ep = movie ? null : a[i].episode;
          if (!k || has(k) || (at[k] && at[k] >= a[i].paused_at)) continue;
          out.progress.push({key: k, season: ep ? ep.season : 0, episode: ep ? ep.number : 0, paused: true});
        }
        next();
      });
    }
    // The next episode of the shows watched most recently, when one is out and not seen yet.
    function upNext(next) {
      var list = shows.sort(byDate('at')).filter(function (s) { return s.trakt > 0 && !has(s.key); }).slice(0, UP_NEXT_SHOWS), i = 0;
      (function one() {
        if (i >= list.length) { next(); return; }
        var s = list[i++];
        get('/shows/' + s.trakt + '/progress/watched?specials=false&count_specials=false', function (err, p) {
          var n = !err && p && p.next_episode;
          if (n && p.completed < p.aired) out.progress.push({key: s.key, season: n.season, episode: n.number, paused: false});
          one();
        });
      })();
    }
    // The watchlist, newest first (every page, then the first WATCHLIST_MAX).
    function listed(path, type, into, max, next) {
      var paged = path.indexOf('/sync/') === 0;
      (paged ? getAll : get)(path, function (err, a) {
        a = paged || !err ? itemsOf(a) : [];   // a watchlist page failing leaves the ones before it
        if (a.length && a[0].listed_at) a.sort(byDate('listed_at'));
        for (var i = 0; i < a.length && into.length < max; i++) {
          var k = key(a[i], type);
          if (k && !out.watched[k] && into.indexOf(k) < 0) into.push(k);
        }
        next();
      });
    }
    get('/sync/last_activities', function (err, acts) {
      out.activity = !err && acts ? acts.all || '' : '';
      watched('/sync/watched/movies', 'movie', function () {
        watched('/sync/watched/shows?extended=noseasons', 'show', function () {
          playback(function () {
            upNext(function () {
              listed('/sync/watchlist/movies', 'movie', out.watchlistMovies, WATCHLIST_MAX, function () {
                listed('/sync/watchlist/shows', 'show', out.watchlistShows, WATCHLIST_MAX, function () {
                  listed('/recommendations/movies?ignore_collected=true&limit=' + RECOMMENDED_MAX * 2, 'movie', out.recommendedMovies, RECOMMENDED_MAX, function () {
                    listed('/recommendations/shows?ignore_collected=true&limit=' + RECOMMENDED_MAX * 2, 'show', out.recommendedShows, RECOMMENDED_MAX, function () {
                      done(null, out);
                    });
                  });
                });
              });
            });
          });
        });
      });
    });
  }

  /** When the account last changed on Trakt (ISO 8601, one small request): done(error, activity). */
  function activity(done) {
    get('/sync/last_activities', function (err, acts) { done(err, !err && acts ? acts.all || '' : ''); });
  }

  return {
    /** The person put their own Trakt API app in config.properties. */
    available: function () { return !!ID; },
    signedIn: signedIn,
    /** The account's name ('' if not signed in or unknown). */
    user: function () { return signedIn() ? load().user || '' : ''; },
    /** Changes when the account does: the picks are fetched again. */
    stamp: function () { return signedIn() ? 'trakt:' + (load().user || '') : ''; },
    /** Signing in: the code to type at url, or '' while it's asked for. */
    get code() { return busy ? state.code : ''; },
    get url() { return state.url; },
    busy: function () { return busy; },
    /** How the last sign-in went ('' when there's nothing to say). */
    message: function () { return state.message; },
    signIn: signIn,
    signOut: signOut,
    lists: lists,
    activity: activity,
    onChange: function (fn) { listeners.push(fn); }
  };
})();
