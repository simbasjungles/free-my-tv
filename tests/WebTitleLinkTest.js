/*
 * A pick opened on its title (web/tv.js, with a watchmode_key or Wikidata for Netflix): what each TV's launch call is
 * sent for the title's address, and which services are looked up at all (TV.takesTitle). Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');
var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8');

function base() {
  var w = {CONFIG: {}, addEventListener: function () {}};
  return {
    window: w,
    navigator: {userAgent: 'Mozilla/5.0 Chrome/79.0', deviceMemory: 2},
    document: {documentElement: {className: ''}, hidden: false, addEventListener: function () {}},
    localStorage: {getItem: function () { return null; }, setItem: function () {}, removeItem: function () {}},
    setTimeout: setTimeout, clearTimeout: clearTimeout, setInterval: function () { return 0; }, clearInterval: function () {},
    XMLHttpRequest: function () {}, WebSocket: function () {}
  };
}

/** LG: every Luna call goes through a PalmServiceBridge; `calls` gets each one's address and parameters. */
function lg(calls) {
  var s = base();
  s.window.PalmServiceBridge = function () {
    this.call = function (uri, params) { calls.push({uri: uri, params: JSON.parse(params)}); };
  };
  s.window.PalmSystem = {identifier: 'io.freemytv-webos 1001'};
  vm.runInNewContext(code, s, {filename: 'web/tv.js'});
  return s.TV;
}

/** Samsung: `calls` gets each launchAppControl's PAYLOAD (or 'plain' for a launch without one). */
function samsungTv(calls) {
  var s = base();
  s.navigator.userAgent = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 9.0) Chrome/120.0';
  s.window.tizen = {
    application: {
      launch: function (id, ok) { calls.push('plain'); ok(); },
      launchAppControl: function (control, id, ok) { calls.push(control.data[0].value[0]); ok(); },
      getCurrentApplication: function () { return {appInfo: {id: 'FreeMyTVio.FreeMyTV'}}; }
    },
    ApplicationControl: function (operation, uri, mime, category, data) { this.operation = operation; this.data = data; },
    ApplicationControlData: function (key, value) { this.key = key; this.value = value; }
  };
  vm.runInNewContext(code, s, {filename: 'web/tv.js'});
  return s.TV;
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

/** What LG's launch is sent as contentTarget for this pick's address (undefined: the app opens plainly). */
function target(id, service, link) {
  var calls = [];
  lg(calls).launch(id, {link: link, service: service});
  var launch = calls.filter(function (c) { return /applicationManager\/launch$/.test(c.uri); })[0];
  if (!launch || launch.params.id !== id) return 'no launch';
  var keys = Object.keys(launch.params.params || {});
  if (keys.length > 1 || (keys.length === 1 && keys[0] !== 'contentTarget')) return 'unexpected ' + keys.join(',');
  return (launch.params.params || {}).contentTarget;
}

var GTI = 'amzn1.dv.gti.0cb5f2b6-6c1c-4a34-9d6f-0123456789ab';
var SHOW = 'umc.cmc.1srk2goyh2q2zdxcx605w8vtx', EPISODE = 'umc.cmc.1e6fy1ckjk4a7zvpd2ktirkxn';

// LG (#585, a 2021 webOS 6 TV): Prime Video takes the bare GTI, Apple TV the show's or the film's own address.
var tv = lg([]);
expect(tv.takesTitle('prime'), true, 'LG looks up Prime Video');
expect(tv.takesTitle('appletv'), true, 'LG looks up Apple TV');
expect(tv.takesTitle('disney'), false, 'LG leaves Disney+ alone');
expect(tv.takesTitle('netflix'), true, 'LG looks up Netflix');
expect(tv.takesTitle('constructor'), false, 'not a service');
expect(tv.takesTitle(undefined), false, 'no service');

expect(target('amazon', 'prime', 'https://watch.amazon.de/detail?gti=' + GTI), GTI, 'Prime Video: the GTI alone');
expect(target('amazon', 'prime', 'https://watch.amazon.com/detail?gti=' + GTI + '&territory=US'), GTI, 'Prime Video: nothing after the GTI');
expect(target('amazon', 'prime', 'https://www.amazon.com/gp/video/detail/B0ABCDEF'), undefined, 'Prime Video: no GTI, at home');
expect(target('com.apple.appletv', 'appletv', 'https://tv.apple.com/de/episode/good-news-about-hell/' + EPISODE + '?showId=' + SHOW),
    'https://tv.apple.com/de/show/' + SHOW, 'Apple TV: an episode becomes its show');
expect(target('com.apple.appletv', 'appletv', 'https://tv.apple.com/us/episode/pilot/' + EPISODE + '?at=1&showId=' + SHOW + '&ct=2'),
    'https://tv.apple.com/us/show/' + SHOW, 'Apple TV: showId among other parameters');
expect(target('com.apple.appletv', 'appletv', 'https://tv.apple.com/us/show/severance/' + SHOW),
    'https://tv.apple.com/us/show/' + SHOW, 'Apple TV: a show by its id');
expect(target('com.apple.appletv', 'appletv', 'https://tv.apple.com/br/movie/cha-cha-real-smooth/' + EPISODE + '?itsct=x'),
    'https://tv.apple.com/br/movie/cha-cha-real-smooth/' + EPISODE, "Apple TV: a film's address");
expect(target('com.apple.appletv', 'appletv', 'https://tv.apple.com/us/episode/pilot/' + EPISODE), undefined, 'Apple TV: an episode with no show, at home');
expect(target('com.apple.appletv', 'appletv', 'https://tv.apple.com/us/person/someone/umc.cpc.1'), undefined, 'Apple TV: not a title, at home');
expect(target('com.apple.appletv', 'appletv', 'https://example.com/us/show/' + SHOW + '?showId=' + SHOW), undefined, "Apple TV: not Apple's address");
expect(target('com.apple.appletv', 'appletv', 'https://tv.apple.com.example.com/us/show/' + SHOW), undefined, "Apple TV: not Apple's host");
expect(target('com.apple.appletv', 'appletv', ''), undefined, 'Apple TV: no address');
expect(target('com.disney.disneyplus-prod', 'disney', 'https://www.disneyplus.com/series/x/abc'), undefined, 'Disney+: never sent an address');

// LG Netflix: m=<title page>&source_type=4, tested on a webOS 11.2 TV (opens the exact title page).
expect(target('netflix', 'netflix', 'https://www.netflix.com/title/80057281'),
    'm=https://www.netflix.com/title/80057281&source_type=4', 'Netflix: the title id in its m= form');
expect(target('netflix', 'netflix', 'https://www.netflix.com/es/title/70136118?locale=es'),
    'm=https://www.netflix.com/title/70136118&source_type=4', 'Netflix: region path and query dropped');
expect(target('netflix', 'netflix', 'http://netflix.com/title/80057281'),
    'm=https://www.netflix.com/title/80057281&source_type=4', 'Netflix: plain http and bare host');
expect(target('netflix', 'netflix', 'https://www.netflix.com/watch/80057281'), undefined, 'Netflix: a watch link is not a title id');
expect(target('netflix', 'netflix', 'https://www.netflix.com/title/notanid'), undefined, 'Netflix: not a numeric id');
expect(target('netflix', 'netflix', 'https://netflix.com.evil/title/80057281'), undefined, "Netflix: not Netflix's host");
expect(target('netflix', 'netflix', ''), undefined, 'Netflix: no address');

// What home.js sends for Nuvio (its own contentTarget) goes through as it is.
var nuvio = [];
lg(nuvio).launch('com.nuvio.tv', {contentTarget: 'nuvio://tmdb/movie/603'});
expect(JSON.stringify(nuvio[nuvio.length - 1].params), '{"id":"com.nuvio.tv","params":{"contentTarget":"nuvio://tmdb/movie/603"}}', 'Nuvio as before');
var plain = [];
lg(plain).launch('netflix', null);
expect(JSON.stringify(plain[plain.length - 1].params), '{"id":"netflix"}', 'a plain launch as before');

// Samsung keeps Prime Video only, as eden_resume's PAYLOAD.
var sent = [], samsung = samsungTv(sent);
expect(samsung.takesTitle('prime'), true, 'Samsung looks up Prime Video');
expect(samsung.takesTitle('appletv'), false, 'Samsung leaves Apple TV alone');
expect(samsung.takesTitle('netflix'), false, 'Samsung leaves Netflix alone');
samsung.launch('org.tizen.primevideo', {link: 'https://watch.amazon.com/detail?gti=' + GTI, service: 'prime'});
expect(sent[0], JSON.stringify({values: GTI}), 'Samsung: the GTI under PAYLOAD');
samsung.launch('com.apple.appletv', {link: 'https://tv.apple.com/us/show/severance/' + SHOW, service: 'appletv'});
expect(sent[1], 'plain', 'Samsung: Apple TV opens plainly');

if (failures) process.exit(1);
console.log('WebTitleLinkTest: all checks passed.');
