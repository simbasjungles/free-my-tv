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

/** A client's frame (text unless op says otherwise): masked, as the protocol asks. */
function frame(text, op) {
  var data = buffer(text), n = data.length;
  var mask = buffer([Math.random() * 256 | 0, Math.random() * 256 | 0, Math.random() * 256 | 0, Math.random() * 256 | 0]);
  for (var i = 0; i < n; i++) data[i] ^= mask[i % 4];
  var head = 0x80 | (op || 0x1);
  return Buffer.concat([buffer(n < 126 ? [head, 0x80 | n] : [head, 0xfe, n >> 8, n & 0xff]), mask, data]);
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
        if (op === 9) { socket.write(frame(data, 0xa)); continue; }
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
 * own home screen, and the page is suspended by then. This service isn't, so while such an app is open the remote
 * control API tells it which app is in front, and when that's the TV's home screen it opens Free My TV again.
 * Some TVs never send an update (webOS 7.6, tested in #432): until the first one comes it also asks every 2 s.
 */
var FRONT = 'com.webos.applicationManager/getForegroundAppInfo', RUNNING = 'READ_RUNNING_APPS';
var SERVICE_ID = String(require('./package.json').name), SELF = SERVICE_ID.replace(/\.service$/, '');
var TV_HOME = 'com.webos.app.home', HOME_ACTIVITY = SELF + '.home';
var UPDATES = 'updates', QUESTION = 'question';
var ASK_MS = 2000;
var APP_OPENS_MS = 15000;
var SETTLE_MS = 3000;
var OPENS_MAX = 5;
var OPENS_WINDOW_MS = 30000;
var RECONNECT_MS = 5000;
var CONNECT_TRIES = 12;

var watch = null;
var tvSendsUpdates = false;

/** {ask, clientKey}: may it read the app in front? {appId, clientKey}: watches that app. {}: stops. */
service.register('returnWatch', function (message) {
  var p = message.payload || {};
  if (watch && watch.app) stopWatch();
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
  if (!watch && p.appId && p.clientKey) startWatch(p.clientKey, p.appId);
  message.respond({returnValue: true});
});

/** {on: true, clientKey}: the Home button, a watch for every app and across power-off. {hold}: leaves the TV's home until an app opens. */
service.register('returnHome', function (message) {
  var p = message.payload || {};
  if (message.activity) service.activityManager.complete(message.activity, {restart: true}, function () {});
  if (p.on !== true) {
    if (watch && !watch.app) stopWatch();
    service.call('luna://com.webos.service.activitymanager/cancel', {activityName: HOME_ACTIVITY}, function () {});
    message.respond({returnValue: true});
    return;
  }

  if (watch && watch.app) stopWatch();
  if (!watch) startWatch(p.clientKey, null);
  if (p.hold) watch.held = true;
  if (watch.ready) message.respond({returnValue: true, clientKey: watch.key});
  else watch.waiting.push(message);
});

function startWatch(clientKey, app) {
  var w = watch = {key: clientKey, app: app, startedAt: Date.now(), seen: false, front: null, ready: false, tries: 0, link: null,
    asking: true, askTimer: null, waiting: [], held: false, openedAt: 0, opens: [], keepAlive: null};
  service.activityManager.create(SELF + '.watch', function (activity) {
    if (watch === w) w.keepAlive = activity;
    else service.activityManager.complete(activity, function () {});
  });
  if (!tvSendsUpdates) w.askTimer = setInterval(function () { askFront(w); }, ASK_MS);
  connectWatch(w);
}

function connectWatch(w) {
  var subscribed = false;
  w.asking = true;
  w.link = connect(w.key, ['READ_INSTALLED_APPS', RUNNING], {
    registered: function (key) {
      w.key = key;
      w.link.send({type: 'subscribe', id: UPDATES, uri: 'ssap://' + FRONT});
    },
    message: function (m) {
      var app = m.payload && m.payload.appId;
      if (m.id === QUESTION) {
        w.asking = false;
        if (typeof app === 'string' && app !== w.front) onForeground(w, app);
        return;
      }
      if (m.id !== UPDATES) return;
      if (m.type === 'error') { giveUp(w, {returnValue: true, refused: true}); return; }
      if (subscribed && app !== w.front) stopAsking(w);
      subscribed = true;
      if (!w.ready) onReady(w);
      w.asking = false;
      if (typeof app === 'string') onForeground(w, app);
    },
    refused: function () { giveUp(w, {returnValue: true, refused: true}); },
    closed: function () {
      if (watch !== w) return;
      if (!w.ready && ++w.tries >= CONNECT_TRIES) {
        giveUp(w, {returnValue: false, errorText: 'No answer from the remote control API'});
        return;
      }
      setTimeout(function () { if (watch === w) connectWatch(w); }, RECONNECT_MS);
    }
  });
}

function onReady(w) {
  w.ready = true;
  if (!w.app) keepAtPowerOn(w.key);
  answerWaiting(w, {returnValue: true, clientKey: w.key});
}

function keepAtPowerOn(clientKey) {
  service.call('luna://com.webos.service.activitymanager/create', {
    activity: {name: HOME_ACTIVITY, description: 'Free My TV: Home button', type: {persist: true, background: true},
      schedule: {interval: '5m'},
      callback: {method: 'luna://' + SERVICE_ID + '/returnHome', params: {on: true, clientKey: clientKey}}},
    start: true, replace: true
  }, function () {});
}

function giveUp(w, answer) {
  answerWaiting(w, answer);
  stopWatch();
}

function answerWaiting(w, answer) {
  var waiting = w.waiting;
  w.waiting = [];
  for (var i = 0; i < waiting.length; i++) waiting[i].respond(answer);
}

function askFront(w) {
  if (w.asking) return;

  w.asking = true;
  w.link.send({type: 'request', id: QUESTION, uri: 'ssap://' + FRONT});
}

function stopAsking(w) {
  tvSendsUpdates = true;
  clearInterval(w.askTimer);
}

function onForeground(w, app) {
  w.front = app;
  if (w.app && isOver(w, app)) { stopWatch(); return; }
  if (!shouldOpen(w, app)) return;

  w.seen = true;
  w.openedAt = Date.now();
  w.opens.push(w.openedAt);
  service.call('luna://com.webos.applicationManager/launch', {id: SELF}, function () {});
}

function isOver(w, app) {
  if (app === w.app) {
    w.seen = true;
    return false;
  }
  if (app !== SELF && app !== TV_HOME && app !== '') return true;
  if (!w.seen) return Date.now() - w.startedAt > APP_OPENS_MS;
  return app === SELF;
}

function shouldOpen(w, app) {
  if (app !== TV_HOME && app !== '') {
    w.openedAt = 0;
    if (app !== SELF) {
      w.held = false;
      w.opens = [];
    }
    return false;
  }
  if (w.held || (app === '' && w.app && !w.seen)) return false;

  var now = Date.now();
  if (now - w.openedAt < SETTLE_MS) return false;
  w.opens = w.opens.filter(function (at) { return now - at < OPENS_WINDOW_MS; });
  return w.opens.length < OPENS_MAX;
}

function stopWatch() {
  var w = watch;
  if (!w) return;

  watch = null;
  clearInterval(w.askTimer);
  if (w.link) w.link.close();
  if (w.keepAlive) service.activityManager.complete(w.keepAlive, function () {});
}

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
