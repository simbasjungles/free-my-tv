'use strict';
var webos = require('./webos-service.js');
var fs = require('fs'), path = require('path'), vm = require('vm'), events = require('events');


var failures = 0;
function expect(actual, want, label) {
  if (JSON.stringify(actual) === JSON.stringify(want)) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

var service = webos.service, steps = webos.steps, SELF = webos.SELF, LG_HOME = webos.LG_HOME;

function on(tv, extra) {
  return function (next) {
    var payload = {on: true, clientKey: 'old-key'};
    for (var k in extra || {}) payload[k] = extra[k];
    tv.call('returnHome', payload, function (answer) { tv.answer = answer; next(); });
  };
}

function off(tv) { return function (next) { tv.call('returnHome', {on: false}, function () { next(); }); }; }

function returnWatch(tv, payload) { return function (next) { tv.call('returnWatch', payload, function () { next(); }); }; }

var SECOND = 1000;

var tests = [
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, 10 * SECOND, 'netflix', 10 * SECOND, LG_HOME], function () {
      expect(tv.launched, [SELF], 'Home pressed in an app: Free My TV comes back');
      expect(tv.answer, {returnValue: true, clientKey: 'tv-key'}, 'on: the key the TV gave');
      expect(tv.sockets[0].key, 'old-key', 'on: the saved key goes along');
      expect(tv.permissions, ['READ_INSTALLED_APPS', 'READ_RUNNING_APPS'], 'on: the same as Return to Free My TV, nothing more');
      expect(tv.unexpected, [], 'on: nothing else is asked of the TV');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, 10 * SECOND, 'org.litefin.app', 10 * SECOND, ''], function () {
      expect(tv.launched, [SELF], 'Back out of an app: Free My TV as the app goes, before LG\'s home shows');
      steps(tv, [SECOND, LG_HOME], function () {
        expect(tv.launched, [SELF], 'Back out of an app: and not again when LG\'s home follows');
        next();
      });
    });
  },
  function (next) {
    var tv = service({showing: LG_HOME});
    steps(tv, [on(tv)], function () {
      expect(tv.launched, [SELF], 'power-on, LG\'s home in front: Free My TV opens');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, 10 * SECOND, 'com.webos.app.livetv', 10 * SECOND, 'com.webos.app.hdmi1', 10 * SECOND, 'netflix'],
        function () {
          expect(tv.launched, [], 'inputs and apps opened: Free My TV stays out of the way');
          next();
        });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, 10 * SECOND, on(tv, {hold: true}), LG_HOME, 10 * SECOND, '', 10 * SECOND, LG_HOME], function () {
      expect(tv.launched, [], 'TV home screen opened from Free My TV: LG\'s home stays');
      steps(tv, [10 * SECOND, 'netflix', 10 * SECOND, LG_HOME], function () {
        expect(tv.launched, [SELF], 'an app opened from LG\'s home, then Home: Free My TV again');
        next();
      });
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, 10 * SECOND, off(tv),
      'netflix', 10 * SECOND, LG_HOME], function () {
      expect(tv.launched, [], 'turned off: LG\'s home stays');
      expect(tv.sockets[0].destroyed, true, 'turned off: the connection closes');
      expect(tv.alive(), 0, 'turned off: the service may stop');
      expect(tv.luna[tv.luna.length - 1], {uri: 'luna://com.webos.service.activitymanager/cancel',
        params: {activityName: 'io.freemytv.home'}}, 'turned off: nothing starts it at power-on');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv)], function () {
      var create = tv.luna.filter(function (c) { return /\/create$/.test(c.uri); })[0] || {params: {}};
      var activity = create.params.activity || {};
      expect(activity.name, 'io.freemytv.home', 'on: a job the TV keeps');
      expect(activity.type && activity.type.persist, true, 'on: kept across power-off');
      expect(activity.callback, {method: 'luna://io.freemytv.service/returnHome', params: {on: true, clientKey: 'tv-key'}},
          'on: it starts the service with the TV\'s key');
      expect(tv.alive(), 1, 'on: the service stays running');
      next();
    });
  },
  function (next) {
    var tv = service({showing: LG_HOME});
    var job = {activityId: 7, name: 'io.freemytv.home'};
    tv.call('returnHome', {on: true, clientKey: 'tv-key'}, function () {
      expect(tv.completed, [{name: 'io.freemytv.home', restart: true}], 'power-on: the job stays for the next power-on');
      next();
    }, job);
  },
  function (next) {
    var tv = service();
    var loop = [on(tv)];
    for (var i = 0; i < 8; i++) loop.push(LG_HOME, SECOND, SELF, SECOND);
    steps(tv, loop, function () {
      expect(tv.launched.length, 5, 'Free My TV doesn\'t stay: at most 5 times in 30 seconds');
      steps(tv, [30 * SECOND, LG_HOME], function () {
        expect(tv.launched.length, 6, 'and again after those 30 seconds');
        next();
      });
    });
  },
  function (next) {
    var tv = service();
    var litefin = 'org.litefin.app';
    steps(tv, [on(tv), SELF, 13 * SECOND, LG_HOME, SELF, SECOND, LG_HOME, SELF, 6 * SECOND, litefin, 4 * SECOND, '', SELF,
      7 * SECOND, litefin, 2 * SECOND, LG_HOME], function () {
      expect(tv.launched.length, 4, 'Home twice, Back out of Litefin, Home in Litefin, all in 21 seconds: back every time');
      next();
    });
  },
  function (next) {
    var tv = service();
    var hops = [on(tv)];
    for (var i = 0; i < 8; i++) hops.push('netflix', SECOND, LG_HOME, SELF, SECOND);
    steps(tv, hops, function () {
      expect(tv.launched.length, 8, 'in and out of apps 8 times in 16 seconds: back every time');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, 10 * SECOND, 'netflix', 10 * SECOND, LG_HOME, SELF, SECOND, LG_HOME], function () {
      expect(tv.launched, [SELF, SELF], 'Home, and Home again a second later: Free My TV both times');
      next();
    });
  },
  function (next) {
    var tv = service({showing: LG_HOME, downFor: 3});
    steps(tv, [on(tv)], function () {
      expect(tv.launched, [SELF], 'power-on before the TV\'s API answers: it tries again, then Free My TV opens');
      expect(tv.answer, {returnValue: true, clientKey: 'tv-key'}, 'power-on, API late: on');
      next();
    });
  },
  function (next) {
    var tv = service({downFor: 1000});
    steps(tv, [on(tv)], function () {
      expect(tv.answer && tv.answer.returnValue, false, 'the TV\'s API never answers: said so');
      expect(tv.sockets.length, 12, 'the TV\'s API never answers: a minute of tries, then it stops');
      expect(tv.alive(), 0, 'the TV\'s API never answers: the service may stop');
      next();
    });
  },
  function (next) {
    var tv = service({listOnly: true});
    steps(tv, [on(tv)], function () {
      expect(tv.answer, {returnValue: true, refused: true}, 'a key the TV allowed less: said so, as a "no"');
      expect(tv.luna.filter(function (c) { return /\/create$/.test(c.uri); }).length, 0, 'a key allowed less: no job at power-on');
      expect(tv.alive(), 0, 'a key allowed less: the service may stop');
      next();
    });
  },
  function (next) {
    var tv = service({refuses: true});
    steps(tv, [on(tv)], function () {
      expect(tv.answer, {returnValue: true, refused: true}, 'a "no" on the TV: said so');
      expect(tv.luna.filter(function (c) { return /\/create$/.test(c.uri); }).length, 0, 'a "no": no job at power-on');
      expect(tv.alive(), 0, 'a "no": the service may stop');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), on(tv), SELF], function () {
      expect(tv.sockets.length, 1, 'on twice: one connection');
      expect(tv.answer, {returnValue: true, clientKey: 'tv-key'}, 'on twice: the key again');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, function (done) { tv.ping(); done(); }], function () {
      expect(tv.pongs(), 1, 'the TV\'s ping is answered, so it keeps the connection');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, function (done) { tv.drop(); done(); }, 10 * SECOND, 'netflix',
      10 * SECOND, LG_HOME], function () {
      expect(tv.sockets.length, 2, 'connection lost: connects again');
      expect(tv.launched, [SELF], 'connection lost: still brings Free My TV back');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [on(tv), SELF, returnWatch(tv, {appId: 'netflix', clientKey: 'k'}), 'netflix', LG_HOME, SELF, returnWatch(tv, {}),
      'youtube.leanback.v4', LG_HOME], function () {
      expect([tv.launched, tv.sockets.length], [[SELF, SELF], 1], 'Return to Free My TV starts and stops: the Home button keeps its watch');
      steps(tv, [off(tv)], function () {
        expect([tv.connected(), tv.alive(), tv.polling()], [0, 0, 0], 'and still turns off');
        next();
      });
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [returnWatch(tv, {appId: 'netflix', clientKey: 'k'}), 'netflix', on(tv), 'youtube.leanback.v4', LG_HOME], function () {
      expect([tv.launched, tv.connected(), tv.alive()], [[SELF], 1, 1], 'turned on during Return to Free My TV: one watch, the Home button\'s');
      next();
    });
  },
  function (next) {
    var tv = service();
    steps(tv, [returnWatch(tv, {appId: 'netflix', clientKey: 'k'}), 'netflix', off(tv), LG_HOME], function () {
      expect(tv.launched, [SELF], 'the Home button turned off: Return to Free My TV goes on');
      next();
    });
  },
  function (next) {
    var tv = service({quiet: true});
    steps(tv, [on(tv), SELF, 2 * SECOND, 'netflix', 2 * SECOND, LG_HOME, 2 * SECOND], function () {
      expect(tv.launched, [SELF], 'a TV that sends no updates: asked, and Free My TV comes back');
      steps(tv, [SELF, 10 * SECOND, on(tv, {hold: true}), LG_HOME, 2 * SECOND, 10 * SECOND], function () {
        expect(tv.launched, [SELF], 'a TV that sends no updates, TV home screen: LG\'s home stays');
        next();
      });
    });
  }
];

function settle(done) { setTimeout(done, 5); }

function page(answers, stored) {
  var out = {luna: [], store: stored || {}};
  var window = {CONFIG: {}};
  window.PalmServiceBridge = function () {
    var bridge = this;
    this.call = function (uri, params) {
      out.luna.push({uri: uri, params: JSON.parse(params)});
      var answer = answers[uri] || {returnValue: true};
      setTimeout(function () { bridge.onservicecallback(JSON.stringify(answer)); }, 0);
    };
  };
  var sandbox = {
    window: window,
    navigator: {userAgent: 'Mozilla/5.0 (Web0S; Linux/SmartTV) Chrome/108', language: 'en-US', deviceMemory: 4},
    document: {documentElement: {className: ''}, hidden: false, addEventListener: function () {}},
    Prefs: {returnApp: function () { return true; }},
    localStorage: {getItem: function (k) { return out.store.hasOwnProperty(k) ? out.store[k] : null; },
      setItem: function (k, v) { out.store[k] = String(v); }, removeItem: function (k) { delete out.store[k]; }},
    XMLHttpRequest: function () {},
    setTimeout: setTimeout, clearTimeout: clearTimeout, setInterval: function () { return 1; }, clearInterval: function () {}
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8') + '\nthis.TV = TV;', sandbox,
      {filename: 'web/tv.js'});
  out.TV = sandbox.TV;
  return out;
}

var RETURN = 'luna://io.freemytv.service/returnWatch';
var SERVICE = 'luna://io.freemytv.service/returnHome', LAUNCH = 'luna://com.webos.applicationManager/launch';

tests.push(
  function (next) {
    var p = page({});
    expect(p.TV.canReturnHome, true, 'LG: Home Settings has the Home button');
    expect(p.TV.canOpenHub, true, 'LG: the drawer can open LG\'s home');
    next();
  },
  function (next) {
    var p = page({}, {'fmtv.homeKey': 'old-key', 'fmtv.ssapKey': 'list-key'}), answer;
    p.luna = [];
    p.TV.returnHome(true, function (ok) { answer = ok; });
    settle(function () {
      expect(p.luna, [{uri: SERVICE, params: {on: true, clientKey: 'old-key'}}], 'on: the service, with its own saved key');
      expect(answer, true, 'on: done');
      next();
    });
  },
  function (next) {
    var p = page({}, {'fmtv.ssapKey': 'list-key'});
    p.luna = [];
    p.TV.returnHome(true, function () {});
    settle(function () {
      expect(p.luna, [{uri: SERVICE, params: {on: true}}], 'first time: not the app list\'s key, so the TV asks');
      next();
    });
  },
  function (next) {
    var answers = {};
    answers[SERVICE] = {returnValue: true, clientKey: 'tv-key'};
    var p = page(answers, {'fmtv.ssapKey': 'list-key'});
    p.TV.returnHome(true, function () {});
    settle(function () {
      expect(p.store['fmtv.homeKey'], 'tv-key', 'on: the TV\'s key is kept');
      expect(p.store['fmtv.ssapKey'], 'list-key', 'on: the app list keeps its own');
      next();
    });
  },
  function (next) {
    var answers = {}, answer;
    answers[SERVICE] = {returnValue: true, refused: true};
    var p = page(answers, {'fmtv.homeKey': 'old-key'});
    p.TV.returnHome(true, function (ok) { answer = ok; });
    settle(function () {
      expect(answer, false, 'a "no" on the TV: not on');
      expect(p.store['fmtv.homeKey'], undefined, 'a "no": the key goes, so the next try asks again');
      expect(p.store['fmtv.ssapRefused'], undefined, 'a "no" here doesn\'t stop the app list from asking');
      next();
    });
  },
  function (next) {
    var p = page({});
    p.TV.returnHome(true, function () {});
    settle(function () {
      p.luna = [];
      p.TV.returnHome(false);
      settle(function () {
        expect(p.luna, [{uri: SERVICE, params: {on: false}}], 'turned off: the service stops watching');
        next();
      });
    });
  },
  function (next) {
    var p = page({}), answer;
    p.luna = [];
    p.TV.returnHome(false, function (on) { answer = on; });
    settle(function () {
      expect(p.luna, [], 'Free My TV starts with the Home button off: the service isn\'t started');
      expect(answer, false, 'Free My TV starts with the Home button off: off');
      next();
    });
  },
  function (next) {
    var p = page({}, {'fmtv.homeKey': 'k'}), answer;
    p.TV.returnHome(true, function () {});
    settle(function () {
      p.luna = [];
      p.TV.smartHub(function (ok) { answer = ok; });
      settle(function () {
        expect(p.luna, [{uri: SERVICE, params: {on: true, clientKey: 'k', hold: true}},
          {uri: LAUNCH, params: {id: LG_HOME}}], 'TV home screen, Home button on: held, then LG\'s home');
        expect(answer, true, 'TV home screen: opened');
        next();
      });
    });
  },
  function (next) {
    var p = page({});
    p.luna = [];
    p.TV.smartHub(function () {});
    settle(function () {
      expect(p.luna, [{uri: LAUNCH, params: {id: LG_HOME}}], 'TV home screen, Home button off: just LG\'s home');
      next();
    });
  },
  function (next) {
    var p = page({}, {'fmtv.ssapKey': 'list-key'});
    p.TV.returnHome(true, function () {});
    settle(function () {
      p.luna = [];
      p.TV.launch('netflix');
      settle(function () {
        expect(p.luna, [{uri: LAUNCH, params: {id: 'netflix'}}], 'an app opened, Home button on: only the Home button watches');
        next();
      });
    });
  },
  function (next) {
    var p = page({}, {'fmtv.ssapKey': 'list-key'});
    p.TV.returnHome(true, function () {});
    settle(function () {
      p.TV.returnHome(false);
      settle(function () {
        p.luna = [];
        p.TV.launch('netflix');
        settle(function () {
          expect(p.luna.map(function (c) { return c.uri; }), [RETURN, LAUNCH],
              'an app opened, Home button off again: Return to Free My TV watches');
          next();
        });
      });
    });
  }
);

process.exitCode = 1;
(function run(i) {
  if (i < tests.length) { tests[i](function () { run(i + 1); }); return; }
  if (failures) process.exit(1);
  console.log('WebosHomeButtonTest: ' + tests.length + ' cases passed.');
  process.exit(0);
})(0);
