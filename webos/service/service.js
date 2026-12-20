/*
 * Free My TV's service on LG webOS: one call to the TV's remote control API for the web app.
 * Newer webOS gives each app's page its own origin (file://io.freemytv-webos), and the API closes any connection
 * that isn't from file:// ("invalid origin"); from here the handshake says file://.
 * The API listens on ws://127.0.0.1:3000, and some newer firmware resets plain connections there: the same API
 * answers over TLS on 3001 (a 2025 UA84), so a plain attempt that fails is tried again there.
 * Plain ES5 with Node's net and tls only: older webOS ships an old Node.
 */
var net = require('net');
var tls = require('tls');
var Service = require('webos-service');

var service = new Service(require('./package.json').name);

function buffer(x) {   // Buffer.from is missing before Node 4.5
  return Buffer.from ? Buffer.from(x) : new Buffer(x);
}

/** A client's text frame: masked, as the protocol asks. */
function frame(text) {
  var data = buffer(text), n = data.length;
  var mask = buffer([Math.random() * 256 | 0, Math.random() * 256 | 0, Math.random() * 256 | 0, Math.random() * 256 | 0]);
  for (var i = 0; i < n; i++) data[i] ^= mask[i % 4];
  return Buffer.concat([buffer(n < 126 ? [0x81, 0x80 | n] : [0x81, 0xfe, n >> 8, n & 0xff]), mask, data]);
}

/**
 * done({clientKey, payload}), {refused: true} when the person said no on the TV, or null. `permission`: what the key is
 * asked for, the app list's unless given.
 */
function call(uri, clientKey, done, permission) {
  var finished = false;
  var timer = setTimeout(function () { finish(null); }, 90000);   // time to answer the TV's prompt
  var link = connect(clientKey, ['READ_INSTALLED_APPS'].concat(permission || []), {
    registered: function (key) {
      clientKey = key;
      link.send({type: 'request', id: 'call', uri: 'ssap://' + uri});
    },
    message: function (m) {
      if (m.id === 'call' || m.type === 'error') finish(m.type === 'error' ? null : {clientKey: clientKey, payload: m.payload});
    },
    refused: function () { finish({refused: true}); },
    closed: function () { finish(null); }
  });
  function finish(result) {
    if (finished) return;
    finished = true;
    clearTimeout(timer);
    link.close();
    done(result);
  }
}

function connect(clientKey, permissions, on) {
  var socket = null, over = false;
  function end(handler) {
    if (over) return;
    over = true;
    if (socket) socket.destroy();
    handler();
  }
  function onMessage(m) {
    if (m.type === 'registered') on.registered(m.payload['client-key']);
    else if (m.type === 'error' && m.id === 'register') end(on.refused);
    else on.message(m);
  }
  /** One attempt: plain 3000, or the same API over TLS 3001 where newer firmware resets plain connections. */
  function attempt(secure) {
    var sock = secure
        ? tls.connect({host: '127.0.0.1', port: 3001, rejectUnauthorized: false})
        : net.connect(3000, '127.0.0.1');
    var buf = buffer([]), open = false, text = '', moved = false;
    socket = sock;
    function next() {
      if (over || moved) return;
      moved = true;
      sock.destroy();
      if (secure) end(on.closed);
      else attempt(true);
    }
    function start() {
      sock.write('GET / HTTP/1.1\r\nHost: 127.0.0.1:' + (secure ? 3001 : 3000) +
          '\r\nOrigin: file://\r\nUpgrade: websocket\r\n' +
          'Connection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: ZnJlZW15dHYtd2Vib3MtYXBp\r\n\r\n');
    }
    if (secure) sock.on('secureConnect', start);
    else sock.on('connect', start);
    sock.on('data', function (chunk) {
      buf = Buffer.concat([buf, chunk]);
      if (!open) {
        var headEnd = buf.toString('binary').indexOf('\r\n\r\n');
        if (headEnd < 0) return;
        if (!/^HTTP\/1\.1 101/.test(buf.toString('utf8', 0, 12))) { next(); return; }
        open = true;
        buf = buf.slice(headEnd + 4);
        var payload = {forcePairing: false, pairingType: 'PROMPT',
          manifest: {manifestVersion: 1, appVersion: '1.0', permissions: permissions}};
        if (clientKey) payload['client-key'] = clientKey;
        send({type: 'register', id: 'register', payload: payload});
      }
      // The server's frames: unmasked, a message possibly in several (continuation frames until FIN).
      while (!over && buf.length >= 2) {
        var fin = buf[0] & 0x80, op = buf[0] & 0x0f, n = buf[1] & 0x7f, off = 2;
        if (n === 126) {
          if (buf.length < 4) return;
          n = buf.readUInt16BE(2);
          off = 4;
        } else if (n === 127) {
          if (buf.length < 10) return;
          n = buf.readUInt32BE(6);
          off = 10;
        }
        if (buf.length < off + n) return;
        var data = buf.slice(off, off + n);
        buf = buf.slice(off + n);
        if (op === 8) { end(on.closed); return; }
        if (op !== 1 && op !== 0) continue;
        text += data.toString('utf8');
        if (!fin) continue;
        var m = null;
        try { m = JSON.parse(text); } catch (e) {}
        text = '';
        if (m) onMessage(m);
      }
    });
    sock.on('error', function () { if (open) end(on.closed); else next(); });
    sock.on('close', function () { if (open) end(on.closed); else next(); });
  }
  function send(obj) {
    if (!over) socket.write(frame(JSON.stringify(obj)));
  }
  attempt(false);
  return {send: send, close: function () { end(function () {}); }};
}

/*
 * Home Settings > Return to Free My TV (#432, off until turned on): closing an app opened from Free My TV shows the TV's
 * own home screen, and the page is suspended by then. This service isn't, so while such an app is open it asks the
 * remote control API every 2 s which app is in front, and when that's the TV's home screen it opens Free My TV again.
 * It ends when Free My TV is back in front, when the person moves on to another app, at a third try within a minute
 * (they want the TV's own home), or 15 minutes after the app was opened. It asks instead of subscribing:
 * getForegroundAppInfo answers `subscribed: true` and never sends an update (webOS 7.6, tested in #432).
 */
var FRONT = 'com.webos.applicationManager/getForegroundAppInfo', RUNNING = 'READ_RUNNING_APPS';
var TV_HOME = 'com.webos.app.home', SELF = String(require('./package.json').name).replace(/\.service$/, '');
var watch = null;

function stopWatch() {
  if (!watch) return;
  var activity = watch.activity;
  clearInterval(watch.timer);
  watch = null;
  if (activity) try { service.activityManager.complete(activity, function () {}); } catch (e) {}
}

function look() {
  var w = watch;
  if (!w || w.asking) return;   // one question at a time: the TV may be asking the person to allow it
  if (Date.now() > w.until) { stopWatch(); return; }
  w.asking = true;
  call(FRONT, w.key, function (result) {
    w.asking = false;
    if (watch !== w) return;
    if (result && result.refused) { stopWatch(); return; }
    if (!result || !result.payload || result.payload.returnValue === false) {
      if (++w.missed >= 5) stopWatch();   // the TV won't say: not asked every 2 s for 15 minutes
      return;
    }
    w.missed = 0;
    var front = result.payload.appId;
    if (!front) return;
    if (front === w.app) w.seen = true;
    else if (front === SELF) {   // back, or the app never came up (15 s for it to open)
      if (w.seen || Date.now() - w.at > 15000) stopWatch();
    } else if (front === TV_HOME) {
      w.tries = Date.now() - w.last < 60000 ? w.tries + 1 : 1;
      w.last = Date.now();
      if (w.tries > 2) { stopWatch(); return; }
      w.seen = true;
      w.until = Date.now() + 30000;   // enough for the page to come up
      service.call('luna://com.webos.applicationManager/launch', {id: SELF}, function () {});
    } else stopWatch();   // another app: they moved on
  }, RUNNING);
}

/** {ask, clientKey}: may it read the app in front? {appId, clientKey}: watches that app. {}: stops. */
service.register('returnWatch', function (message) {
  var p = message.payload || {};
  stopWatch();
  if (p.ask) {
    // The key was given for the app list. A TV that holds it to that says no by itself, at once and with nothing on
    // screen: asked again without the key, it asks the person. A "no" that took longer was the person's, and stands.
    var at = Date.now();
    (function ask(key) {
      call(FRONT, key, function (result) {
        var ok = !!(result && result.payload && result.payload.returnValue !== false);
        if (!ok && key && Date.now() - at < 1500) { ask(''); return; }
        message.respond(ok ? {returnValue: true, clientKey: result.clientKey} : {returnValue: false, errorText: 'Not allowed'});
      }, RUNNING);
    })(p.clientKey);
    return;
  }
  if (p.appId && p.clientKey) {
    var w = watch = {app: p.appId, key: p.clientKey, at: Date.now(), until: Date.now() + 15 * 60000, last: 0, tries: 0, missed: 0,
      seen: false, asking: false, activity: null, timer: setInterval(look, 2000)};
    // The TV ends an idle service after a few seconds; an open activity keeps it.
    try {
      service.activityManager.create('returnWatch', function (activity) {
        if (watch === w) w.activity = activity;
        else service.activityManager.complete(activity, function () {});
      });
    } catch (e) {}
  }
  message.respond({returnValue: true});
});

service.register('ssap', function (message) {
  var p = message.payload || {};
  // Only the app list, the one call the page makes: nothing else goes to the TV's API, nor gets its client key.
  if (p.uri !== 'com.webos.applicationManager/listLaunchPoints') {
    message.respond({returnValue: false, errorText: 'Only listLaunchPoints'});
    return;
  }
  call(p.uri, p.clientKey, function (result) {
    if (!result) message.respond({returnValue: false, errorText: 'No answer from the remote control API'});
    else {
      result.returnValue = true;
      message.respond(result);
    }
  });
});
