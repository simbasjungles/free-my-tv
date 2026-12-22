/*
 * Samsung's Home button (web/tv.js, watchBack): when Free My TV comes back over an app it opened, and when it must not.
 * A stand-in TV with its own clock: a hidden page's timers fire once a second, as on the TV, and the TV's server on
 * port 8001 answers 28 ms after it's asked. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

var SELF = 'FreeMyTVio.FreeMyTV', HOME_VIEW = 'com.samsung.tv.homeupdateview';

/**
 * A TV for one test. `tv.server(id, now)` is what port 8001 answers: true or false for `visible`, null for a 404,
 * undefined for no answer. `tv.homeView(now)` says whether Smart Hub's view runs (null: the list can't be read).
 */
function television(tv) {
  var now = 0, queue = [], timers = {}, nextTimer = 1;
  var out = {asked: 0, listed: 0, back: [], hidden: false};

  function later(ms, fn) { queue.push({at: now + ms, fn: fn}); }

  function XMLHttpRequest() {}
  XMLHttpRequest.prototype.open = function (method, url) { this.method = method; this.id = decodeURIComponent(url.split('/').pop()); };
  XMLHttpRequest.prototype.setRequestHeader = function () {};
  XMLHttpRequest.prototype.send = function () {
    var x = this;
    if (x.method !== 'GET') throw new Error('only questions go to the server here');
    out.asked++;
    var answer = tv.server(x.id, now);
    if (answer === undefined) { later(x.timeout, function () { x.ontimeout(); }); return; }
    later(28, function () {
      x.readyState = 4;
      x.status = answer === null ? 404 : 200;
      x.responseText = answer === null ? '{"code":404}' : JSON.stringify({id: x.id, running: true, visible: answer});
      x.onreadystatechange();
    });
  };

  var document = {documentElement: {className: ''}, addEventListener: function () {}};
  Object.defineProperty(document, 'hidden', {get: function () { return out.hidden; }});

  var application = {
    getCurrentApplication: function () { return {appInfo: {id: SELF, version: 'test'}}; },
    launch: function (id, ok) {
      if (id === SELF) { out.back.push(now); out.hidden = false; return; }
      later(1, ok);
      later(500, function () { if (tv.opens !== false) out.hidden = true; });   // the app takes the screen half a second later
      if (tv.homeAt) later(tv.homeAt, function () { out.hidden = true; });       // Home, pressed on the home screen itself
    },
    launchAppControl: function (control, id) { if (id === SELF) { out.back.push(now); out.hidden = false; } },
    getAppsContext: function (ok, failed) {
      out.listed++;
      var up = tv.homeView ? tv.homeView(now) : false;
      later(5, function () {
        if (up === null) failed(new Error('no list'));
        else ok(up ? [{appId: 'org.tizen.other'}, {appId: HOME_VIEW}] : [{appId: 'org.tizen.other'}]);
      });
    }
  };

  var sandbox = {
    window: {tizen: {application: application, ApplicationControl: function () {}}, CONFIG: {homeButton: tv.built !== false}},
    navigator: {userAgent: 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 9.0) AppleWebKit/537.36', language: 'en-US'},
    document: document,
    localStorage: {getItem: function () { return null; }, setItem: function () {}},
    XMLHttpRequest: XMLHttpRequest,
    setTimeout: function (fn, ms) { later(ms || 0, fn); return 0; },
    clearTimeout: function () {},
    // Chromium holds a hidden page's timers to once a second.
    setInterval: function (fn, ms) {
      var id = nextTimer++;
      timers[id] = true;
      (function tick() {
        later(out.hidden ? Math.max(ms, 1000) : ms, function () { if (timers[id]) { fn(); tick(); } });
      })();
      return id;
    },
    clearInterval: function (id) { delete timers[id]; }
  };
  sandbox.window.document = document;
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8');
  vm.runInNewContext(code, sandbox, {filename: 'web/tv.js'});

  out.TV = sandbox.TV;
  out.watching = function () { for (var id in timers) return true; return false; };
  /** Lets the clock run until `until` ms. */
  out.run = function (until) {
    for (;;) {
      var first = -1;
      for (var i = 0; i < queue.length; i++) if (queue[i].at <= until && (first < 0 || queue[i].at < queue[first].at)) first = i;
      if (first < 0) break;
      var next = queue.splice(first, 1)[0];
      now = next.at;
      next.fn();
    }
    now = until;
  };
  return out;
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

/** Opens an app from the home screen with the Home button row on, and lets `seconds` go by. */
function open(tv, id, seconds) {
  var t = television(tv);
  t.TV.returnHome(true);
  t.TV.launch(id, null, function () {});
  t.run(seconds * 1000);
  return t;
}

function between(from, to) { return function (id, now) { return !(now >= from && now < to); }; }

var HBO = '5b8c3eb16b.BeamCTVDev', HBO_HUB = '3202301029760', t;

expect(television({}).TV.canReturnHome, true, 'a build with samsung_home_button on Tizen 9');
expect(television({built: false}).TV.canReturnHome, false, 'the release has no Home button row');

// YouTube on that TV: not visible from the Home press on. Back within the next tick and its confirmation.
t = open({server: function (id, now) { return now < 20000; }}, '9Ur5IzDKqV.TizenYouTube', 30);
expect(t.back.length, 1, 'Home in an app that stays hidden: back once');
expect(t.back[0] >= 20000 && t.back[0] <= 21100, true, 'back within a second and its confirmation (' + t.back[0] + ')');
expect(t.watching(), false, 'nothing is watched once back');

// HBO Max and Disney+ (#566): "not visible" for one second at the Home press, then visible again behind Smart Hub.
t = open({server: function (id, now) { return id === HBO_HUB ? between(20000, 21000)(id, now) : null; }}, HBO, 30);
expect(t.back.length, 1, 'a one-second "not visible" at the Home press: back');
expect(t.back[0] < 21000, true, 'confirmed while it lasts (' + t.back[0] + ')');

// One stray answer shorter than the confirmation takes: the film stays.
t = open({server: between(20490, 20510)}, HBO, 120);
expect(t.back.length, 0, 'one stray "not visible": the film stays');
expect(t.watching(), true, 'and the watch goes on');

// The server keeps calling the app visible; Smart Hub's view starts at the Home press and ends 3 s later.
t = open({server: function () { return true; }, homeView: function (now) { return now >= 20000 && now < 23000; }}, HBO, 30);
expect(t.back.length, 1, 'Smart Hub came up over a visible app: back');
expect(t.back[0] >= 20000 && t.back[0] <= 21100, true, 'within a second of it (' + t.back[0] + ')');

// Smart Hub's view still up from the Home press that led here: only a new start counts.
t = open({server: function () { return true; }, homeView: function (now) { return now < 4000; }}, HBO, 60);
expect(t.back.length, 0, 'Smart Hub already up when the app opened: left alone');
t = open({server: function () { return true; }, homeView: function (now) { return now < 4000 || (now >= 30000 && now < 33000); }}, HBO, 60);
expect(t.back.length, 1, 'and its next start brings the home screen back');

// The list of running apps can't be read: only the server counts, and nothing breaks.
t = open({server: function (id, now) { return now < 20000; }, homeView: function () { return null; }}, HBO, 30);
expect(t.back.length, 1, 'no list of running apps: the server alone');

// An app the server doesn't know (404), or one that needs the pairing token (401, #560): left alone.
t = open({server: function () { return null; }, homeView: function (now) { return now >= 20000 && now < 23000; }}, 'abc.Unknown', 60);
expect(t.back.length, 0, 'an app the server does not know: left alone');
expect(t.watching(), false, 'and nothing is watched');
expect(t.asked, 1, 'asked once');

// An app the server never calls visible, in front or not (one installed in Developer Mode on a 2024 QN85CD): the
// server is left alone after 50 questions, and Smart Hub's view alone brings the home screen back.
var NUVIO = 'NuvioTV001.NuvioTV';
t = open({server: function () { return false; }, homeView: function (now) { return now >= 300000 && now < 303000; }}, NUVIO, 290);
expect(t.back.length, 0, 'never visible, no Home press: the film stays');
expect(t.asked, 50, 'the server is left alone after 50 questions');
expect(t.watching(), true, 'Smart Hub is still watched');
t.run(310000);
expect(t.back.length, 1, 'never visible: Smart Hub coming up brings the home screen back');
expect(t.back[0] >= 300000 && t.back[0] <= 301100, true, 'within a second of it (' + t.back[0] + ')');
expect(t.asked, 50, 'and the server was not asked again');
t = open({server: function () { return false; }, homeView: function (now) { return now >= 8000 && now < 11000; }}, NUVIO, 30);
expect(t.back.length, 1, 'never visible, Home pressed in the first seconds: back');
t = open({server: function () { return false; }, homeView: function () { return null; }}, NUVIO, 120);
expect(t.back.length, 0, 'never visible and no list of running apps: nothing comes back');
expect(t.watching(), false, 'and the watch ends');

// The app never took the screen: nothing comes back, and the watch ends by itself.
t = open({opens: false, server: function () { return false; }}, HBO, 60);
expect(t.back.length, 0, 'an app that never opened: nothing comes back');
expect(t.watching(), false, 'and the watch ends');
expect(t.asked, 0, 'nothing is asked while the home screen shows');
// ...and Home pressed on the home screen meanwhile opens Smart Hub, which stays.
t = open({opens: false, homeAt: 5000, server: function () { return false; }, homeView: function (now) { return now >= 5000 && now < 8000; }}, HBO, 30);
expect(t.back.length, 0, 'Home on the home screen itself: Smart Hub stays');

// The row off: nothing is asked at all.
t = television({server: function () { return true; }});
t.TV.returnHome(false);
t.TV.launch(HBO, null, function () {});
t.run(30000);
expect(t.asked + t.listed, 0, 'Home button on "TV home screen": nothing asked');

if (failures) process.exit(1);
console.log('WebHomeButtonTest: all checks passed.');
