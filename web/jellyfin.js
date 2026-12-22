var Jellyfin = (function () {
  'use strict';
  var KEY = 'fmtv.jellyfin', CLIENT = 'Free My TV', CLIENT_VERSION = '1', DEVICE = 'LG TV';
  var POLL_MS = 5000, CODE_MS = 600000, TIMEOUT_MS = 15000, CONTINUE_MAX = 12, PAGE = 500;
  var PRIVATE_SUFFIXES = ['.local', '.lan', '.home.arpa'];
  var state = {code: '', message: ''}, busy = false, attempt = 0, listeners = [];

  function load() { try { return JSON.parse(localStorage.getItem(KEY)) || {}; } catch (e) { return {}; } }
  function save(v) { try { localStorage.setItem(KEY, JSON.stringify(v)); } catch (e) {} }
  function changed() { for (var i = 0; i < listeners.length; i++) listeners[i](); }

  function address(typed) {
    var text = String(typed || '').replace(/^\s+|\s+$/g, '');
    if (text && !/^[a-z][a-z0-9+.-]*:\/\//i.test(text)) text = 'http://' + text;
    var m = /^(https?):\/\/([a-z0-9.-]+)(:\d{1,5})?(\/[^\s?#]*)?$/i.exec(text);
    if (!m) return '';
    var scheme = m[1].toLowerCase(), host = m[2].toLowerCase();
    if (m[3] && !(+m[3].slice(1) > 0 && +m[3].slice(1) < 65536)) return '';
    if (/^[\d.]+$/.test(host) && !isIp(host)) return '';
    if (scheme === 'http' && !onHomeNetwork(host)) return '';
    return scheme + '://' + host + (m[3] || '') + (m[4] || '').replace(/\/+$/, '');
  }

  /** Four numbers up to 255: a browser throws on any other address made of digits. */
  function isIp(host) {
    var parts = host.split('.');
    for (var i = 0; i < parts.length; i++) if (!/^\d{1,3}$/.test(parts[i]) || +parts[i] > 255) return false;
    return parts.length === 4;
  }

  function onHomeNetwork(host) {
    var ip = /^(\d{1,3})\.(\d{1,3})\.\d{1,3}\.\d{1,3}$/.exec(host);
    if (ip) {
      var a = +ip[1], b = +ip[2];
      return a === 10 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168);
    }
    if (host.indexOf('.') < 0) return true;
    for (var i = 0; i < PRIVATE_SUFFIXES.length; i++) {
      var s = PRIVATE_SUFFIXES[i];
      if (host.length > s.length && host.slice(-s.length) === s) return true;
    }
    return false;
  }

  function server() { return address(Prefs.jellyfinServer()); }

  function deviceId() {
    var v = load();
    if (v.device) return v.device;
    var id = 'fmtv-';
    for (var i = 0; i < 16; i++) id += Math.floor(Math.random() * 16).toString(16);
    v.device = id;
    save(v);
    return id;
  }

  function authorization(token) {
    return 'MediaBrowser Client="' + CLIENT + '", Device="' + DEVICE + '", DeviceId="' + deviceId() + '", Version="' + CLIENT_VERSION + '"'
      + (token ? ', Token="' + token + '"' : '');
  }

  function send(base, method, path, body, token, done) {
    var x = new XMLHttpRequest(), over = false;
    try {
      x.open(method, base + path, true);
    } catch (e) {   // an address this browser doesn't take: no connection, never an exception for whoever waits
      setTimeout(function () { done(0, null); }, 0);
      return;
    }
    x.timeout = TIMEOUT_MS;
    x.setRequestHeader('Authorization', authorization(token));
    if (body) x.setRequestHeader('Content-Type', 'application/json');
    x.onreadystatechange = function () {
      if (x.readyState !== 4 || over) return;
      over = true;
      var json = null;
      try { json = x.responseText ? JSON.parse(x.responseText) : null; } catch (e) {}
      done(x.status, json);
    };
    x.ontimeout = x.onerror = function () { if (!over) { over = true; done(0, null); } };
    x.send(body ? JSON.stringify(body) : null);
  }

  function couldNot(status) {
    return trf("Couldn't sign in: {error}", {error: status ? 'HTTP ' + status : tr('No connection')});
  }

  function signIn() {
    var base = server();
    if (busy || !base || signedIn()) return;
    busy = true;
    var mine = ++attempt;
    state.code = '';
    state.message = '';
    changed();
    function stop(message) { busy = false; state.code = ''; state.message = message; changed(); }
    function current() {
      if (!busy || mine !== attempt) return false;
      if (server() === base) return true;
      stop('');   // another server was typed meanwhile: this one's code is no use there
      return false;
    }
    send(base, 'GET', '/QuickConnect/Enabled', null, '', function (s, on) {
      if (!current()) return;
      if (s !== 200) { stop(couldNot(s)); return; }
      if (on !== true) { stop(tr('Quick Connect is off on this server.')); return; }
      send(base, 'POST', '/QuickConnect/Initiate', null, '', function (s2, start) {
        if (!current()) return;
        if (s2 !== 200 || !start || !start.Secret) { stop(couldNot(s2)); return; }
        state.code = String(start.Code || '');
        changed();
        waitForApproval(base, start.Secret, Date.now() + CODE_MS, current, stop);
      });
    });
  }

  function waitForApproval(base, secret, until, current, stop) {
    var expired = tr('The code expired. Press OK for a new one.');
    setTimeout(function () {
      if (!current()) return;
      if (Date.now() > until) { stop(expired); return; }
      send(base, 'GET', '/QuickConnect/Connect?secret=' + encodeURIComponent(secret), null, '', function (s, c) {
        if (!current()) return;
        if (s === 404) { stop(expired); return; }
        if (s !== 200 || !c || c.Authenticated !== true) { waitForApproval(base, secret, until, current, stop); return; }
        send(base, 'POST', '/Users/AuthenticateWithQuickConnect', {Secret: secret}, '', function (s2, a) {
          if (!current()) return;
          if (s2 !== 200 || !a || !a.AccessToken || !a.User || !a.User.Id) { stop(couldNot(s2)); return; }
          save({device: deviceId(), server: base, token: a.AccessToken, userId: String(a.User.Id), user: String(a.User.Name || '')});
          busy = false;
          state.code = '';
          changed();
        });
      });
    }, POLL_MS);
  }

  function signedIn() {
    var v = load();
    return !!v.token && !!v.server && v.server === server();
  }

  function forget() { save({device: deviceId()}); }

  function signOut() {
    var v = load();
    busy = false;
    attempt++;
    state.code = '';
    state.message = '';
    forget();
    if (v.token && v.server) send(v.server, 'POST', '/Sessions/Logout', null, v.token, function () {});
    changed();
  }

  /** Every movie and series, newest first, a page at a time: a big library in one answer took a slow server past the limit. */
  function library(done) {
    var all = [];
    (function page(start) {
      items('/Items?Recursive=true&IncludeItemTypes=Movie,Series&Fields=ProviderIds&SortBy=DateCreated&SortOrder=Descending'
        + '&EnableTotalRecordCount=false&StartIndex=' + start + '&Limit=' + PAGE, function (err, list) {
          if (err) {   // the newest are enough until the next read, unless the server signed this TV out
            if (all.length && signedIn()) done(null, all); else done(err, null);
            return;
          }
          all = all.concat(titles(list));
          if (list.length === PAGE) page(start + PAGE); else done(null, all);
        });
    })(0);
  }

  function continuing(done) {
    var fields = '&Limit=' + CONTINUE_MAX + '&Fields=ProviderIds';
    items('/UserItems/Resume?MediaTypes=Video&IncludeItemTypes=Movie,Episode' + fields, function (err, resume) {
      if (err) { done(err); return; }
      items('/Shows/NextUp?' + fields.slice(1), function (err2, next) {
        if (err2) { done(err2); return; }
        done(null, entries(resume, true).concat(entries(next, false)));
      });
    });
  }

  function items(path, done) {
    if (!signedIn()) { done(new Error('not signed in to Jellyfin')); return; }
    var v = load(), query = path + '&userId=' + encodeURIComponent(v.userId) + '&EnableImages=false&EnableUserData=false';
    send(v.server, 'GET', query, null, v.token, function (s, json) {
      if (s === 401 && load().token === v.token) {
        forget();
        done(new Error('Jellyfin signed this TV out'));
        changed();
        return;
      }
      if (s !== 200 || !json || !(json.Items instanceof Array)) { done(new Error(s ? 'Jellyfin returned HTTP ' + s : 'no connection')); return; }
      done(null, json.Items);
    });
  }

  function entries(list, paused) {
    var out = [];
    for (var i = 0; i < list.length; i++) {
      var it = list[i] || {}, ids = it.ProviderIds || {}, tmdb = String(ids.Tmdb || ids.tmdb || '');
      if (!it.Id) continue;
      if (it.Type === 'Movie' && /^\d+$/.test(tmdb)) out.push({item: String(it.Id), movie: +tmdb, paused: paused});
      else if (it.Type === 'Episode') {
        out.push({item: String(it.Id), series: String(it.SeriesId), season: +it.ParentIndexNumber || 0, episode: +it.IndexNumber || 0, paused: paused});
      }
    }
    return out;
  }

  function titles(items) {
    var out = [];
    for (var i = 0; i < items.length; i++) {
      var it = items[i] || {}, ids = it.ProviderIds || {}, tmdb = String(ids.Tmdb || ids.tmdb || '');
      var kind = it.Type === 'Movie' ? 'movie' : it.Type === 'Series' ? 'tv' : '';
      if (kind && /^\d+$/.test(tmdb) && it.Id) out.push({kind: kind, id: +tmdb, item: String(it.Id)});
    }
    return out;
  }

  function checkServer(base, done) {
    send(base, 'GET', '/System/Info/Public', null, '', function (s, info) {
      if (s === 200 && info && /jellyfin/i.test(String(info.ProductName || ''))) { done(null); return; }
      var err = new Error(s ? 'HTTP ' + s : tr('No connection'));
      err.rejected = s === 200;
      done(err);
    });
  }

  return {
    address: address,
    server: server,
    checkServer: checkServer,
    signedIn: signedIn,
    user: function () { return signedIn() ? load().user || '' : ''; },
    stamp: function () { var v = load(); return signedIn() ? 'jellyfin:' + v.server + ':' + v.userId : ''; },
    get code() { return busy ? state.code : ''; },
    busy: function () { return busy; },
    message: function () { return state.message; },
    signIn: signIn,
    signOut: signOut,
    library: library,
    continuing: continuing,
    onChange: function (fn) { listeners.push(fn); }
  };
})();
