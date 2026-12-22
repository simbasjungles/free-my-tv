/*
 * LG's Return to Free My TV (webos/service/service.js, #432): the service watches the app in front through a stand-in
 * for the TV's remote control API and opens Free My TV again when that app is closed. No real sockets, and the clock
 * is ours. Run by tools/test-web.sh.
 */
'use strict';
var webos = require('./webos-service.js');
var service = webos.service, steps = webos.steps, SELF = webos.SELF, LG_HOME = webos.LG_HOME;

var SECOND = 1000, MINUTE = 60 * SECOND;

var failures = 0;
function expect(actual, want, label) {
  if (JSON.stringify(actual) === JSON.stringify(want)) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

function returnWatch(tv, payload) {
  return function (next) { tv.call('returnWatch', payload, function (answer) { tv.answer = answer; next(); }); };
}

function open(tv, app) { return returnWatch(tv, {appId: app, clientKey: 'k'}); }

var tests = [
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 'netflix', MINUTE], function () {
      expect([tv.launched, tv.alive()], [[], 1], 'while the app is in front: nothing opens, the service stays up');
      expect(tv.permissions, ['READ_INSTALLED_APPS', 'READ_RUNNING_APPS'], 'the watch asks to read the app in front');
      expect(tv.luna, [], 'nothing stays behind for the next power-on');
      steps(tv, [LG_HOME], function () {
        expect(tv.launched, [SELF], 'the app closed: Free My TV opens');
        steps(tv, [SELF], function () {
          expect([tv.alive(), tv.connected()], [0, 0], 'back in front: the watch ends and the service may rest');
          next();
        });
      });
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 'netflix', 120 * MINUTE, LG_HOME], function () {
      expect(tv.launched, [SELF], 'a two-hour film, then closed: Free My TV opens');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 'netflix', function (done) { tv.ping(); done(); }], function () {
      expect(tv.pongs(), 1, 'the TV checks the connection during a film: answered, or it hangs up');
      steps(tv, [function (done) { tv.drop(); done(); }, LG_HOME], function () {
        expect([tv.sockets.length, tv.launched], [2, [SELF]], 'connection lost during a film: made again, and Free My TV opens');
        next();
      });
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 5 * SECOND, LG_HOME, SELF], function () {
      expect([tv.launched, tv.alive()], [[SELF], 0], 'closed before it was seen in front: Free My TV opens');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 'netflix', 10 * SECOND, ''], function () {
      expect(tv.launched, [SELF], 'no app in front yet: Free My TV opens before the TV\'s home shows');
      steps(tv, [SECOND, LG_HOME], function () {
        expect(tv.launched, [SELF], 'the TV\'s home a second later: already opening, not opened twice');
        next();
      });
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), '', 'netflix'], function () {
      expect([tv.launched, tv.alive()], [[], 1], 'no app in front while the app opens: left to open');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 'netflix', 4 * SECOND, 'youtube.leanback.v4', 2 * SECOND, LG_HOME], function () {
      expect([tv.launched, tv.alive()], [[], 0], 'another app: they moved on');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 20 * SECOND, LG_HOME], function () {
      expect([tv.launched, tv.alive()], [[], 0], 'the app never came up, then Home: the TV\'s home stays');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), 'netflix', 2 * SECOND, 2 * SECOND], function () {
      expect([tv.polling(), tv.asked], [0, 0], 'a TV that sends updates: never asked');
      next();
    });
  },
  function (next) {
    var tv = service({quiet: true});
    steps(tv, [open(tv, 'netflix'), 'netflix', 2 * SECOND, 120 * MINUTE, LG_HOME, 2 * SECOND], function () {
      expect(tv.launched, [SELF], 'a TV that sends no updates, a two-hour film: asked, and Free My TV opens');
      steps(tv, [2 * SECOND, 2 * SECOND], function () {
        expect(tv.launched, [SELF], 'still opening: once is enough');
        steps(tv, [SELF, 2 * SECOND], function () {
          expect([tv.alive(), tv.polling(), tv.sockets.length], [0, 0, 1], 'back in front: no more questions, all on one connection');
          next();
        });
      });
    });
  },
  function (next) {
    var tv = service({quiet: true, silent: true});
    steps(tv, [open(tv, 'netflix'), 2 * SECOND, 2 * SECOND, 2 * SECOND], function () {
      expect(tv.asked, 1, 'no answer yet: not asked again meanwhile');
      next();
    });
  },
  function (next) {
    var tv = service({quiet: true});
    function questionWhileConnecting(done) {
      tv.drop();
      (function wait() {
        if (tv.sockets.length < 2) { setImmediate(wait); return; }
        tv.pass(2 * SECOND);
        done();
      })();
    }
    steps(tv, [open(tv, 'netflix'), 'netflix', 2 * SECOND, questionWhileConnecting, LG_HOME, 2 * SECOND], function () {
      expect(tv.launched, [SELF], 'connection lost on a TV that sends no updates: asked again on the new one');
      next();
    });
  },
  function (next) {
    var tv = service({quiet: true});
    steps(tv, [open(tv, 'netflix'), function (done) { tv.show('netflix'); tv.drop(); done(); }, LG_HOME, 2 * SECOND], function () {
      expect(tv.launched, [SELF], 'another app in front after a lost connection is no update: still asked');
      next();
    });
  },
  function (next) {
    var tv = service({refuses: true});
    steps(tv, [open(tv, 'netflix'), 10 * SECOND], function () {
      expect([tv.sockets.length, tv.alive()], [1, 0], 'a "no" on the TV ends the watch');
      next();
    });
  },
  function (next) {
    var tv = service({listOnly: true});
    steps(tv, [open(tv, 'netflix'), 10 * SECOND], function () {
      expect([tv.sockets.length, tv.alive()], [1, 0], 'a TV that only answers errors: it lets go');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [open(tv, 'netflix'), returnWatch(tv, {})], function () {
      expect([tv.alive(), tv.polling()], [0, 0], 'stopped by the page');
      steps(tv, [returnWatch(tv, {appId: 'netflix'})], function () {
        expect(tv.alive(), 0, 'no key: no watch');
        next();
      });
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [returnWatch(tv, {ask: true, clientKey: 'k'})], function () {
      expect(tv.answer, {returnValue: true, clientKey: 'tv-key'}, 'turning it on: the TV allowed it');
      var no = service({refuses: true});
      steps(no, [returnWatch(no, {ask: true, clientKey: 'k'})], function () {
        expect(no.answer.returnValue, false, 'turning it on: the TV didn\'t allow it');
        next();
      });
    });
  },
  function (next) {
    var tv = service({listKey: 'old-key'});
    steps(tv, [returnWatch(tv, {ask: true, clientKey: 'old-key'})], function () {
      expect([tv.answer, tv.sockets.map(function (s) { return s.key || ''; })],
          [{returnValue: true, clientKey: 'tv-key'}, ['old-key', '']], 'an old key refused at once: the person is asked');
      next();
    });
  }
];

process.exitCode = 1;
(function run(i) {
  if (i < tests.length) { tests[i](function () { run(i + 1); }); return; }
  if (failures) process.exit(1);
  console.log('WebReturnTest: ' + tests.length + ' cases passed.');
  process.exit(0);
})(0);
