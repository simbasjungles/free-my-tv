/*
 * LG's Return to Free My TV (webos/service/service.js, #432): the service watches the app in front through a stand-in
 * for the TV's remote control API and opens Free My TV again when that app is closed. No real sockets, and the clock
 * is ours. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm'), events = require('events');

var failures = 0;
function expect(actual, want, label) {
  if (JSON.stringify(actual) === JSON.stringify(want)) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

/** The service on a TV where `tv.front` is the app in front; tv.refuse: the person says no; tv.silent: no answer. */
function start(tv) {
  var handlers = {}, now = 1000000, timers = [];
  tv.launched = [];
  tv.asked = 0;
  tv.open = 0;
  function socket() {
    var sock = new events.EventEmitter(), buf = Buffer.alloc(0), open = false;
    function say(obj) {
      var data = Buffer.from(JSON.stringify(obj));
      if (!sock.destroyed) sock.emit('data', Buffer.concat([Buffer.from([0x81, data.length]), data]));
    }
    sock.destroy = function () { sock.destroyed = true; };
    sock.write = function (data) {
      if (!open) { open = true; sock.emit('data', Buffer.from('HTTP/1.1 101 Switching Protocols\r\n\r\n')); return; }
      buf = Buffer.concat([buf, data]);
      while (buf.length >= 6) {
        var n = buf[1] & 0x7f, off = 2;
        if (n === 126) { n = buf.readUInt16BE(2); off = 4; }
        if (buf.length < off + 4 + n) return;
        var mask = buf.slice(off, off + 4), text = Buffer.from(buf.slice(off + 4, off + 4 + n));
        for (var i = 0; i < n; i++) text[i] ^= mask[i % 4];
        buf = buf.slice(off + 4 + n);
        var m = JSON.parse(text.toString());
        if (m.type === 'register') {
          tv.permissions = m.payload.manifest.permissions;
          tv.keys = (tv.keys || []).concat(m.payload['client-key'] || '');
          if (tv.refuse || (tv.strict && m.payload['client-key'])) say({type: 'error', id: 'register', error: '403'});
          else say({type: 'registered', id: 'register', payload: {'client-key': 'tv-key'}});
        } else if (tv.broken) {
          say({type: 'error', id: m.id, error: '500'});
        } else if (!tv.silent) {
          tv.uri = m.uri;
          say({type: 'response', id: m.id, payload: {returnValue: true, appId: tv.front}});
        }
      }
    };
    return sock;
  }
  function Clock() {}
  Clock.now = function () { return now; };
  var sandbox = {
    Buffer: Buffer, Date: Clock, setTimeout: function () { return 1; }, clearTimeout: function () {},
    setInterval: function (f, ms) { timers.push({f: f, ms: ms}); return timers.length; },
    clearInterval: function (id) { timers[id - 1] = null; },
    require: function (what) {
      if (what === 'net') return {connect: function () { tv.asked++; var s = socket(); process.nextTick(function () { s.emit('connect'); }); return s; }};
      if (what === 'tls') return {connect: function () { throw new Error('3001 not needed here'); }};
      if (what === './package.json') return {name: 'io.freemytv.service'};
      return function () {
        this.register = function (name, h) { handlers[name] = h; };
        this.call = function (uri, params) { tv.launched.push(params.id); };
        this.activityManager = {
          create: function (name, done) { tv.open++; done({name: name}); },
          complete: function () { tv.open--; }
        };
      };
    }
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'webos', 'service', 'service.js'), 'utf8'), sandbox);
  tv.ask = function (payload, done) { handlers.returnWatch({payload: payload, respond: done || function () {}}); };
  tv.watching = function () { return timers.some(function (t) { return !!t; }); };
  /** `seconds` pass, with a look every 2 s, each answered before the next. */
  tv.pass = function (seconds, done) {
    if (seconds <= 0) { done(); return; }
    now += 2000;
    timers.forEach(function (t) { if (t) t.f(); });
    setImmediate(function () { tv.pass(seconds - 2, done); });
  };
  return tv;
}

var tests = [
  function (next) {
    var tv = start({front: 'netflix'});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(60, function () {
      expect([tv.launched, tv.watching(), tv.open], [[], true, 1], 'while the app is in front: nothing opens, the service stays up');
      expect(tv.permissions, ['READ_INSTALLED_APPS', 'READ_RUNNING_APPS'], 'the watch asks to read the app in front');
      tv.front = 'com.webos.app.home';
      tv.pass(2, function () {
        expect(tv.launched, ['io.freemytv'], 'the app closed: Free My TV opens');
        tv.front = 'io.freemytv';
        tv.pass(2, function () {
          expect([tv.watching(), tv.open], [false, 0], 'back in front: the watch ends and the service may rest');
          next();
        });
      });
    });
  },
  function (next) {
    var tv = start({front: 'netflix'});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(4, function () {
      tv.front = 'youtube.leanback.v4';
      tv.pass(2, function () {
        tv.front = 'com.webos.app.home';
        tv.pass(10, function () { expect([tv.launched, tv.watching()], [[], false], 'another app: they moved on'); next(); });
      });
    });
  },
  function (next) {
    var tv = start({front: 'com.webos.app.home'});   // Free My TV doesn't come up, or they press Home again
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(20, function () {
      expect([tv.launched.length, tv.watching()], [2, false], 'the TV\'s home stays in front: two tries, then it lets go');
      next();
    });
  },
  function (next) {
    var tv = start({front: 'io.freemytv'});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(10, function () {
      expect(tv.watching(), true, 'still opening');
      tv.pass(10, function () { expect([tv.launched, tv.watching()], [[], false], 'the app never came up'); next(); });
    });
  },
  function (next) {
    var tv = start({front: 'netflix'});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(15 * 60 + 4, function () { expect(tv.watching(), false, '15 minutes at most'); next(); });
  },
  function (next) {
    var tv = start({front: 'netflix', silent: true});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(30, function () { expect(tv.asked, 1, 'no answer yet: not asked again meanwhile'); next(); });
  },
  function (next) {
    var tv = start({front: 'netflix', refuse: true});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(10, function () { expect([tv.asked, tv.watching()], [1, false], 'a "no" on the TV ends the watch'); next(); });
  },
  function (next) {
    var tv = start({front: 'netflix'});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.ask({});
    expect([tv.watching(), tv.open], [false, 0], 'stopped by the page');
    tv.ask({appId: 'netflix'});
    expect(tv.watching(), false, 'no key: no watch');
    next();
  },
  function (next) {
    start({front: 'io.freemytv'}).ask({ask: true, clientKey: 'k'}, function (answer) {
      expect(answer, {returnValue: true, clientKey: 'tv-key'}, 'turning it on: the TV allowed it');
      start({refuse: true}).ask({ask: true, clientKey: 'k'}, function (no) {
        expect(no.returnValue, false, 'turning it on: the TV didn\'t allow it');
        next();
      });
    });
  },
  function (next) {
    // The key everyone has was given for the app list alone: a TV that holds it to that is asked again, without it.
    var tv = start({front: 'io.freemytv', strict: true});
    tv.ask({ask: true, clientKey: 'old-key'}, function (answer) {
      expect([answer, tv.keys], [{returnValue: true, clientKey: 'tv-key'}, ['old-key', '']], 'an old key refused at once: the person is asked');
      next();
    });
  },
  function (next) {
    var tv = start({front: 'netflix', broken: true});
    tv.ask({appId: 'netflix', clientKey: 'k'});
    tv.pass(60, function () { expect([tv.asked, tv.watching()], [5, false], 'a TV that only answers errors: five times, then it lets go'); next(); });
  }
];

(function run(i) {
  if (i < tests.length) { tests[i](function () { run(i + 1); }); return; }
  if (failures) process.exit(1);
  console.log('WebReturnTest: ' + tests.length + ' cases passed.');
})(0);
