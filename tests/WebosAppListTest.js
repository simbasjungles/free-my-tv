/*
 * LG's app list where the TV denies listLaunchPoints (web/tv.js and webos/service/service.js): the page asks the TV's
 * remote control API on port 3000, and hands the call to the service when that socket closes with 1008 or never
 * opens; the service tries plain 3000, then TLS on 3001 (#355). Stand-ins for the TV, no real sockets. Run by
 * tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm'), events = require('events');

var failures = 0;
function expect(actual, want, label) {
  if (JSON.stringify(actual) === JSON.stringify(want)) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

var URI = 'com.webos.applicationManager/listLaunchPoints';
var POINTS = {returnValue: true, launchPoints: [
  {id: 'netflix', title: 'Netflix', icon: 'https://127.0.0.1:3001/resources/1/icon.png'},
  {id: 'fubo', title: 'Fubo', largeIcon: 'https://127.0.0.1:3001/resources/2/large.png', bgColor: '#101010'},
  {id: 'com.webos.app.hdmi1', title: 'HDMI 1'}
]};

// MARK: - The page

/** socket: 'reset' (fails before it opens), 'origin' (opens, then 1008), 'works'. service: the service's answer. */
function page(socket, service, stored, done) {
  var seen = {service: 0, sockets: [], store: stored || {}};
  function Bridge() {}
  Bridge.prototype.call = function (uri) {
    var bridge = this, answer = {returnValue: false};
    if (/\.service\/ssap$/.test(uri)) { seen.service++; answer = service; }
    else if (/getAppLoadStatus$/.test(uri)) answer = {returnValue: true, exist: false};
    setTimeout(function () { bridge.onservicecallback(JSON.stringify(answer)); }, 0);
  };
  function Socket(url) {
    var ws = this;
    seen.sockets.push(url);
    ws.close = function () {};
    ws.send = function (text) {
      var m = JSON.parse(text);
      setTimeout(function () {
        if (m.type === 'register') ws.onmessage({data: JSON.stringify({type: 'registered', id: 'register', payload: {'client-key': 'socket-key'}})});
        else ws.onmessage({data: JSON.stringify({type: 'response', id: m.id, payload: POINTS})});
      }, 0);
    };
    setTimeout(function () {
      if (socket === 'reset') { ws.onerror({}); ws.onclose({code: 1006}); return; }
      ws.onopen();
      if (socket === 'origin') ws.onclose({code: 1008});
    }, 0);
  }
  var window = {PalmServiceBridge: Bridge, PalmSystem: {identifier: 'io.freemytv'}, CONFIG: {}, addEventListener: function () {}};
  var sandbox = {
    window: window, CONFIG: window.CONFIG, WebSocket: Socket,
    navigator: {userAgent: 'Chrome/108', deviceMemory: 4},
    document: {documentElement: {className: ''}, addEventListener: function () {}, hidden: false},
    localStorage: {
      getItem: function (k) { return k in seen.store ? seen.store[k] : null; },
      setItem: function (k, v) { seen.store[k] = String(v); }
    },
    setTimeout: function (f, ms) { return setTimeout(f, ms > 1000 ? 20 : ms); },   // the 5 s and 90 s waits, shortened
    clearTimeout: clearTimeout, setInterval: function () {}, clearInterval: function () {}
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8');
  vm.runInNewContext(code + '\nthis.TV = TV;', sandbox, {filename: 'web/tv.js'});
  sandbox.TV.apps(function (list) { seen.list = list; });
  setTimeout(function () { done(seen); }, 60);
}

// MARK: - The service

/** A stand-in for the TV's API on one port: 'reset', 'http400', 'refuse' (the person said no) or 'works'. */
function port(how) {
  var sock = new events.EventEmitter(), buf = Buffer.alloc(0), open = false;
  function later(f) { setTimeout(function () { if (!sock.destroyed) f(); }, 0); }
  function say(obj) {
    var data = Buffer.from(JSON.stringify(obj)), n = data.length;
    var head = n < 126 ? Buffer.from([0x81, n]) : Buffer.from([0x81, 126, n >> 8, n & 0xff]);
    var all = Buffer.concat([head, data]), half = all.length >> 1;
    later(function () { sock.emit('data', all.slice(0, half)); sock.emit('data', all.slice(half)); });   // in two reads
  }
  sock.destroy = function () {
    if (sock.destroyed) return;
    sock.destroyed = true;
    setTimeout(function () { sock.emit('close'); }, 0);
  };
  sock.write = function (data) {
    buf = Buffer.concat([buf, typeof data === 'string' ? Buffer.from(data) : data]);
    if (!open) {
      var end = buf.indexOf('\r\n\r\n');
      if (end < 0) return;
      sock.head = buf.slice(0, end).toString();
      buf = buf.slice(end + 4);
      if (how === 'http400') { later(function () { sock.emit('data', Buffer.from('HTTP/1.1 400 Bad Request\r\n\r\n')); }); return; }
      open = true;
      later(function () { sock.emit('data', Buffer.from('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\n\r\n')); });
    }
    while (buf.length >= 6) {   // the client's frames: masked, short or with a 16-bit length
      var n = buf[1] & 0x7f, off = 2;
      if (n === 126) { n = buf.readUInt16BE(2); off = 4; }
      if (buf.length < off + 4 + n) return;
      var mask = buf.slice(off, off + 4), data2 = Buffer.from(buf.slice(off + 4, off + 4 + n));
      for (var i = 0; i < n; i++) data2[i] ^= mask[i % 4];
      buf = buf.slice(off + 4 + n);
      var m = JSON.parse(data2.toString());
      if (m.type === 'register') {
        sock.key = m.payload['client-key'];
        if (how === 'refuse') say({type: 'error', id: 'register', error: '403 User denied access'});
        else say({type: 'registered', id: 'register', payload: {'client-key': 'tv-key'}});
      } else if (m.type === 'request') {
        sock.uri = m.uri;
        say({type: 'response', id: m.id, payload: POINTS});
      }
    }
  };
  setTimeout(function () {
    if (how === 'reset') { sock.emit('error', new Error('read ECONNRESET')); sock.destroy(); }
    else sock.emit(sock.secure ? 'secureConnect' : 'connect');
  }, 0);
  return sock;
}

function service(plain, secure, payload, done) {
  var seen = {plain: null, secure: null, options: null}, handler = null;
  var sandbox = {
    Buffer: Buffer, setTimeout: setTimeout, clearTimeout: clearTimeout,
    require: function (what) {
      if (what === 'net') return {connect: function (p, host) { seen.plain = port(plain); seen.plainAt = host + ':' + p; return seen.plain; }};
      if (what === 'tls') return {connect: function (options) {
        seen.options = options;
        seen.secure = port(secure);
        seen.secure.secure = true;
        return seen.secure;
      }};
      if (what === 'webos-service') return function () { this.register = function (name, h) { if (name === 'ssap') handler = h; }; };
      if (what === './package.json') return {name: 'io.freemytv.service'};
      throw new Error('service.js asked for ' + what);
    }
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'webos', 'service', 'service.js'), 'utf8');
  vm.runInNewContext(code, sandbox, {filename: 'webos/service/service.js'});
  handler({payload: payload, respond: function (answer) { seen.answer = answer; done(seen); }});
}

var LISTED = {clientKey: 'tv-key', payload: POINTS, returnValue: true};
var TLS = {host: '127.0.0.1', port: 3001, rejectUnauthorized: false};

var tests = [
  function (next) {
    page('reset', {returnValue: true, clientKey: 'service-key', payload: POINTS}, {}, function (seen) {
      expect(seen.sockets, ['ws://127.0.0.1:3000'], 'page, port 3000 resets: one socket');
      expect(seen.service, 1, 'page, port 3000 resets: the service is asked, once');
      expect(seen.store['fmtv.ssapKey'], 'service-key', 'page, port 3000 resets: the key is kept');
      next();
    });
  },
  function (next) {
    page('reset', {returnValue: true, clientKey: 'service-key', payload: POINTS}, {'fmtv.ssapKey': 'service-key'}, function (seen) {
      var list = seen.list || [];
      expect(list.map(function (a) { return a.id; }), ['netflix', 'fubo'], 'page, paired through the service: the TV\'s list');
      expect(list.map(function (a) { return a.logo; }), ['icons/netflix.svg', ''], 'page: our logo stands by where we have one');
      next();
    });
  },
  function (next) {
    page('reset', {returnValue: true, refused: true}, {}, function (seen) {
      expect(seen.store['fmtv.ssapRefused'], '1', 'page: a "no" on the TV is kept');
      next();
    });
  },
  function (next) {
    page('reset', {returnValue: false, errorText: 'No answer from the remote control API'}, {'fmtv.ssapKey': 'k'}, function (seen) {
      expect(seen.service, 1, 'page, nothing answers: the service is asked once');
      expect(seen.list, [], 'page, nothing answers: the known apps the TV has (none here)');
      next();
    });
  },
  function (next) {
    page('origin', {returnValue: true, clientKey: 'service-key', payload: POINTS}, {}, function (seen) {
      expect(seen.service, 1, 'page, 1008 invalid origin: the service is asked, once');
      next();
    });
  },
  function (next) {
    page('works', null, {}, function (seen) {
      expect(seen.service, 0, 'page, port 3000 works: no service');
      expect(seen.store['fmtv.ssapKey'], 'socket-key', 'page, port 3000 works: the key is kept');
      next();
    });
  },
  function (next) {
    service('works', 'works', {uri: URI, clientKey: 'old-key'}, function (seen) {
      expect(seen.plainAt, '127.0.0.1:3000', 'service: plain 3000 first');
      expect(/Host: 127\.0\.0\.1:3000\r\nOrigin: file:\/\/\r\n/.test(seen.plain.head), true, 'service: the handshake says file://');
      expect(seen.plain.key, 'old-key', 'service: the saved key goes along');
      expect(seen.plain.uri, 'ssap://' + URI, 'service: the call');
      expect(seen.secure, null, 'service, 3000 works: 3001 is never opened');
      expect(seen.answer, LISTED, 'service, 3000 works: the list');
      next();
    });
  },
  function (next) {
    service('reset', 'works', {uri: URI, clientKey: 'old-key'}, function (seen) {
      expect(seen.options, TLS, 'service, 3000 resets: TLS on 3001, the TV\'s own certificate');
      expect(/Host: 127\.0\.0\.1:3001\r\nOrigin: file:\/\/\r\n/.test(seen.secure.head), true, 'service, 3001: the handshake');
      expect(seen.secure.key, 'old-key', 'service, 3001: the saved key goes along');
      expect(seen.answer, LISTED, 'service, 3000 resets: the list from 3001');
      next();
    });
  },
  function (next) {
    service('http400', 'works', {uri: URI}, function (seen) {
      expect(seen.answer, LISTED, 'service, 3000 answers something else: the list from 3001');
      next();
    });
  },
  function (next) {
    service('reset', 'refuse', {uri: URI}, function (seen) {
      expect(seen.answer, {refused: true, returnValue: true}, 'service, 3001: a "no" on the TV');
      next();
    });
  },
  function (next) {
    service('refuse', 'works', {uri: URI}, function (seen) {
      expect(seen.secure, null, 'service: a "no" on 3000 is not asked again on 3001');
      expect(seen.answer, {refused: true, returnValue: true}, 'service, 3000: a "no" on the TV');
      next();
    });
  },
  function (next) {
    service('reset', 'reset', {uri: URI}, function (seen) {
      expect(seen.answer.returnValue, false, 'service, neither port: no answer');
      next();
    });
  },
  function (next) {
    service('works', 'works', {uri: 'system.launcher/launch', clientKey: 'old-key'}, function (seen) {
      expect(seen.plain, null, 'service: only the app list, nothing else reaches the TV');
      expect(seen.answer.returnValue, false, 'service: another call is refused');
      next();
    });
  }
];

(function run(i) {
  if (i < tests.length) { tests[i](function () { run(i + 1); }); return; }
  if (failures) process.exit(1);
  console.log('WebosAppListTest: ' + tests.length + ' cases passed.');
  process.exit(0);
})(0);
