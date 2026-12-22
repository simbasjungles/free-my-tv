'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm'), events = require('events');

var SELF = 'io.freemytv', LG_HOME = 'com.webos.app.home';
var PROMPT_MS = 60000;

function settle(tv, done) {
  setImmediate(function () { if (tv.pending) settle(tv, done); else done(); });
}

function api(tv) {
  var sock = new events.EventEmitter(), buf = Buffer.alloc(0), open = false;
  tv.sockets.push(sock);
  function say(obj) {
    var data = Buffer.from(JSON.stringify(obj)), n = data.length;
    var head = n < 126 ? Buffer.from([0x81, n]) : Buffer.from([0x81, 126, n >> 8, n & 0xff]);
    tv.later(function () { if (!sock.destroyed) sock.emit('data', Buffer.concat([head, data])); });
  }
  sock.subscribed = function () { return !!sock.foreground; };
  sock.show = function (app) {
    if (sock.foreground && !tv.quiet) say({type: 'response', id: sock.foreground, payload: {appId: app, returnValue: true}});
  };
  sock.destroy = function () {
    if (sock.destroyed) return;
    sock.destroyed = true;
    tv.later(function () { sock.emit('close'); });
  };
  sock.drop = function () { sock.emit('close'); sock.destroyed = true; };
  sock.ping = function () {
    sock.pongs = 0;
    tv.later(function () { if (!sock.destroyed) sock.emit('data', Buffer.from([0x89, 4, 0x70, 0x69, 0x6e, 0x67])); });
  };
  sock.write = function (data) {
    buf = Buffer.concat([buf, typeof data === 'string' ? Buffer.from(data) : data]);
    if (!open) {
      var end = buf.indexOf('\r\n\r\n');
      if (end < 0) return;
      buf = buf.slice(end + 4);
      open = true;
      tv.later(function () { sock.emit('data', Buffer.from('HTTP/1.1 101 Switching Protocols\r\n\r\n')); });
    }
    while (buf.length >= 6) {
      var n = buf[1] & 0x7f, off = 2;
      if (n === 126) { n = buf.readUInt16BE(2); off = 4; }
      if (buf.length < off + 4 + n) return;
      var mask = buf.slice(off, off + 4), data = Buffer.from(buf.slice(off + 4, off + 4 + n));
      for (var i = 0; i < n; i++) data[i] ^= mask[i % 4];
      var op = buf[0] & 0x0f;
      buf = buf.slice(off + 4 + n);
      if (op === 0xa) {
        if (data.toString() === 'ping') sock.pongs++;
        continue;
      }
      var m = JSON.parse(data.toString());
      if (m.type === 'register') {
        sock.key = m.payload['client-key'];
        tv.permissions = m.payload.manifest.permissions;
        if (tv.refuses || (tv.listKey && sock.key === tv.listKey)) say({type: 'error', id: 'register', error: '403 User denied access'});
        else say({type: 'registered', id: 'register', payload: {'client-key': 'tv-key'}});
      } else if (m.type === 'subscribe' && m.uri === 'ssap://com.webos.applicationManager/getForegroundAppInfo') {
        if (tv.listOnly) { say({type: 'error', id: m.id, error: '401 insufficient permissions', payload: {}}); continue; }
        sock.foreground = m.id;
        say({type: 'response', id: m.id, payload: {subscribed: true, returnValue: true, appId: tv.showing === undefined ? SELF : tv.showing}});
      } else if (m.type === 'request' && m.uri === 'ssap://com.webos.applicationManager/getForegroundAppInfo') {
        tv.asked++;
        if (!tv.silent) say({type: 'response', id: m.id, payload: {returnValue: true, appId: tv.showing === undefined ? SELF : tv.showing}});
      } else {
        tv.unexpected.push(m.uri || m.type);
      }
    }
  };
  var down = tv.sockets.length <= tv.downFor;
  tv.later(function () {
    if (down) { sock.destroyed = true; sock.emit('error', new Error('ECONNREFUSED')); sock.emit('close'); }
    else sock.emit('secureConnect');
  });
  return sock;
}

function service(options) {
  var tv = {sockets: [], launched: [], luna: [], unexpected: [], completed: [], asked: 0, clock: 1000000, downFor: 0};
  for (var k in options || {}) tv[k] = options[k];
  tv.pending = 0;
  tv.later = function (f) {
    tv.pending++;
    return setTimeout(function () { tv.pending--; f(); }, 0);
  };
  var handlers = {}, alive = 0, timers = [], activityManager;
  function Service() {
    this.register = function (name, h) { handlers[name] = h; };
    this.call = function (uri, params, done) {
      if (uri === 'luna://com.webos.applicationManager/launch') tv.launched.push(params.id);
      else tv.luna.push({uri: uri, params: params});
      if (done) done({payload: {returnValue: true}});
    };
    this.activityManager = {
      create: function (name, done) { alive++; done({id: name, isInternalActivity: true}); },
      complete: function (activity, options) {
        if (activity.completed) return;
        activity.completed = true;
        if (activity.isInternalActivity) alive--;
        else tv.completed.push({name: activity.name, restart: !!(options && options.restart)});
      }
    };
    activityManager = this.activityManager;
  }
  var sandbox = {
    Buffer: Buffer, clearTimeout: clearTimeout, setInterval: function (f) { return timers.push(f); }, clearInterval: function (id) { timers[id - 1] = null; },
    setTimeout: function (f, ms) { return ms > PROMPT_MS ? setTimeout(f, ms) : tv.later(f); },
    Date: {now: function () { return tv.clock; }},
    require: function (what) {
      if (what === 'net') return {connect: function () { var s = new events.EventEmitter(); tv.later(function () { s.emit('error', new Error('ECONNRESET')); }); s.destroy = function () {}; return s; }};
      if (what === 'tls') return {connect: function () { return api(tv); }};
      if (what === 'webos-service') return Service;
      if (what === './package.json') return {name: 'io.freemytv.service'};
      throw new Error('service.js asked for ' + what);
    }
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'webos', 'service', 'service.js'), 'utf8'), sandbox,
      {filename: 'webos/service/service.js'});
  tv.call = function (method, payload, done, activity) {
    handlers[method]({payload: payload, activity: activity, respond: function (answer) {
      if (activity) activityManager.complete(activity);
      if (done) done(answer);
    }});
  };
  tv.show = function (app) {
    var last = tv.sockets[tv.sockets.length - 1];
    tv.showing = app;
    if (last) last.show(app);
  };
  tv.connected = function () { return tv.sockets.filter(function (s) { return !s.destroyed; }).length; };
  tv.ping = function () { var last = tv.sockets[tv.sockets.length - 1]; if (last) last.ping(); };
  tv.pongs = function () { var last = tv.sockets[tv.sockets.length - 1]; return last ? last.pongs : 0; };
  tv.drop = function () { var last = tv.sockets[tv.sockets.length - 1]; if (last) last.drop(); };
  tv.alive = function () { return alive; };
  tv.polling = function () { return timers.filter(Boolean).length; };
  tv.pass = function (ms) { tv.clock += ms; timers.forEach(function (f) { if (f) f(); }); };
  return tv;
}

function steps(tv, list, done) {
  (function at(i) {
    if (i >= list.length) { done(); return; }
    var step = list[i];
    if (typeof step === 'string') { tv.show(step); settle(tv, function () { at(i + 1); }); return; }
    if (typeof step === 'number') { tv.pass(step); settle(tv, function () { at(i + 1); }); return; }
    step(function () { settle(tv, function () { at(i + 1); }); });
  })(0);
}

module.exports = {SELF: SELF, LG_HOME: LG_HOME, settle: settle, service: service, steps: steps};
