/*
 * Picks without a TMDB key (web/data.js, fetchMaze; LG and Samsung): nothing is asked of TVmaze until Home Settings >
 * Picks without a key is on, never with a key, and what comes back is checked before it reaches the screen. Answers
 * here are made up in the shape of TVmaze's. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

var IMG = 'https://static.tvmaze.com/uploads/images/original_untouched/1/';

function show(id, name, channel, weight, more) {
  var sh = {id: id, name: name, type: 'Scripted', genres: ['Drama'], weight: weight,
    webChannel: channel ? {name: channel} : null, network: null,
    image: {medium: 'https://static.tvmaze.com/uploads/images/medium_portrait/1/' + id + '.jpg'}};
  for (var k in more || {}) sh[k] = more[k];
  return {_embedded: {show: sh}};
}

function background(width, url) {
  return {type: 'background', resolutions: {original: {url: url || IMG + width + '.jpg', width: width, height: Math.round(width * 9 / 16)}}};
}

/** What TVmaze answers: the worldwide channels' week (an empty country), the country's own, and each show's images. */
var WORLD = [
  show(1, 'Everywhere', 'Netflix', 100),
  show(2, 'Belgian', 'VRT MAX', 99),                       // not Max
  show(3, 'Australian', '9Now', 99),                       // not NOW
  show(4, 'Cable', null, 99, {network: {name: 'Disney Channel'}}),   // not a streaming channel: not Disney+
  show(5, 'Headlines', 'Netflix', 99, {type: 'News'}),
  show(6, 'No app', 'Peacock', 99),                        // Peacock isn't on this TV
  show(7, 'Switched off', 'Prime Video', 99),              // Prime Video is off in Picks from
  show(8, 'Drawn', 'Netflix', 98, {type: 'Animation'}),
  show(9, 'Only 4K', 'Apple TV', 97),
  show(10, 'Too big', 'Disney+', 96),
  show(11, 'Elsewhere', 'Disney+', 95),
  show(12, 'Old name', 'HBO Max', 94),
  show(13, 'No art', 'Netflix', 93),
  show(14, 'Soft or sharp', 'Netflix', 92)
];
var LOCAL = [show(20, 'Local', 'Hulu', 90), show(1, 'Everywhere', 'Netflix', 100)];
var IMAGES = {
  1: [{type: 'poster', resolutions: {original: {url: IMG + 'p.jpg', width: 680}}}, background(3840), background(1280), background(1920), background(960)],
  8: [background(1920)],
  9: [background(3840), background(4288)],
  10: [background(5220)],
  11: [background(1920, 'https://example.com/a.jpg'), background(1600, 'http://static.tvmaze.com/b.jpg'),
    background(1400, 'https://static.tvmaze.com/c.jpg);background:url(https://example.com/x')],
  12: [background(2560), background(3000)],
  13: [{type: 'poster', resolutions: {original: {url: IMG + 'p13.jpg', width: 680}}}],
  14: [{type: 'background', resolutions: {}}, {type: 'background'}, null, background(1200), background(3000)],
  20: [background(1000)]
};

function run(opt) {
  var asked = [], kept = {};
  if (opt.prefs) kept['fmtv.prefs'] = JSON.stringify(opt.prefs);
  if (opt.recs) kept['fmtv.recs'] = JSON.stringify(opt.recs);
  function Xhr() {}
  Xhr.prototype.open = function (method, url) { this.url = url; };
  Xhr.prototype.setRequestHeader = function () {};
  Xhr.prototype.send = function () {
    asked.push(this.url);
    var m, body = null;
    if ((m = /^https:\/\/api\.tvmaze\.com\/schedule\/web\?date=\d{4}-\d\d-\d\d&country=([A-Z]*)$/.exec(this.url))) body = m[1] ? LOCAL : WORLD;
    else if ((m = /^https:\/\/api\.tvmaze\.com\/shows\/(\d+)\/images$/.exec(this.url))) body = IMAGES[m[1]] || [];
    if (opt.offline) body = null;
    this.readyState = 4;
    this.status = body ? 200 : 500;
    this.responseText = JSON.stringify(body);
    this.onreadystatechange();
  };
  function plain(key) { return key.replace(/^[a-z]+\|/, ''); }
  var sandbox = {
    window: {CONFIG: {tmdbRegion: 'US', tmdbKey: opt.key || '', showCrypto: false}},
    navigator: {language: 'en-US'},
    localStorage: {
      getItem: function (k) { return kept.hasOwnProperty(k) ? kept[k] : null; },
      setItem: function (k, v) { kept[k] = v; }
    },
    I18N: {lang: opt.lang || 'en', base: opt.lang || 'en', locale: function () { return 'en-US'; },
      name: function (s) { return s; }, digits: function (s) { return String(s); }},
    tr: opt.lang === 'pt' ? function (key) { return key === 'Series' ? 'Série' : plain(key); } : plain,
    trf: plain, plural: plain, formatDate: function () { return ''; },
    TV: {zone: function () { return ''; }, lite: !!opt.lite},
    // Trakt (web/trakt.js) only matters with a TMDB key; here it's never signed in.
    Trakt: {available: function () { return false; }, signedIn: function () { return false; }, stamp: function () { return ''; }},
    XMLHttpRequest: Xhr, setTimeout: setTimeout, clearTimeout: clearTimeout
  };
  vm.runInNewContext(fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8'), sandbox, {filename: 'web/data.js'});
  var Data = sandbox.Data;
  Data.setApps(opt.apps || [{id: 'netflix', title: 'Netflix'}, {id: 'amazon', title: 'Prime Video'},
    {id: 'com.disney.disneyplus', title: 'Disney+'}, {id: 'com.apple.appletv', title: 'Apple TV'},
    {id: 'hbo.max', title: 'HBO Max'}, {id: 'hulu', title: 'Hulu'}]);
  Data.refresh();
  var maze = asked.filter(function (u) { return /tvmaze/.test(u); });
  return {Data: Data, Prefs: sandbox.Prefs, asked: asked, maze: maze,
    /** The list as fetched, in its order (what shows this hour starts at another place in it each hour). */
    titles: function () {
      var recs = JSON.parse(kept['fmtv.recs'] || '{}').picks || [];
      return Data.showsOnly() ? recs.map(function (p) { return p.title; }).join(',') : '';
    },
    pick: function (title) { return Data.showcase().filter(function (p) { return p.title === title; })[0]; },
    more: function () { asked.length = 0; Data.keyChanged(); return asked.filter(function (u) { return /tvmaze/.test(u); }); }};
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

var ON = {keylessPicks: true, cards: 6, servicesOff: ['prime']};

// Off until switched on, and never with a key.
var off = run({});
expect(off.maze.length, 0, 'nothing asked of TVmaze until it is switched on');
expect(off.Data.showsOnly(), false, 'no picks without a key by default');
expect(off.Data.picks(null).length, 0, 'no picks without a key by default (list)');
var keyed = run({key: 'k'.repeat(32), prefs: ON});
expect(keyed.maze.length, 0, 'nothing asked of TVmaze with a TMDB key');
expect(keyed.asked.some(function (u) { return u.indexOf('https://api.tmdb.org/3/') === 0; }), true, 'with a key the picks are TMDB\'s');
expect(keyed.Data.showsOnly(), false, 'with a key the tabs stay');

// Switched on: the country's channels and the worldwide ones, never every country's.
var on = run({prefs: ON});
var week = on.maze.filter(function (u) { return /schedule/.test(u); });
expect(week.length, 14, 'a week, asked twice');
expect(week.filter(function (u) { return /&country=US$/.test(u); }).length, 7, 'the country\'s own channels');
expect(week.filter(function (u) { return /&country=$/.test(u); }).length, 7, 'the worldwide channels');
expect(on.maze.filter(function (u) { return u.indexOf('https://api.tvmaze.com/') !== 0; }).length, 0, 'only TVmaze\'s API over https');
expect(on.maze.filter(function (u) { return /images$/.test(u); }).length, 9, 'images asked only for the shows kept, each once');
expect(on.titles(), 'Everywhere,Drawn,Only 4K,Old name,Soft or sharp,Local', 'by popularity; other channels, news, missing or switched off apps and shows without art left out');
expect(on.Data.showsOnly(), true, 'shows only');
expect(on.Data.picks('movie').length, 0, 'no movies from TVmaze');
var first = on.pick('Everywhere');
expect(first.id, 'maze1', 'an id that is no TMDB id');
expect(first.source, 'tvmaze', 'marked as TVmaze\'s');
expect(first.kind, 'tv', 'a show');
expect(first.app, 'netflix', 'opens its streaming app');
expect(first.meta, 'Series · Drama · Netflix', 'meta in English');
expect(first.backdrop, IMG + '1920.jpg', 'the widest background up to 1920');
expect(on.Data.image(first.backdrop, 'w300'), IMG + '1920.jpg', 'TVmaze\'s picture as it is');
expect(on.Data.image(first.poster, 'w342'), 'https://static.tvmaze.com/uploads/images/medium_portrait/1/1.jpg', 'TVmaze\'s poster');
expect(on.pick('Only 4K').backdrop, IMG + '3840.jpg', 'the narrowest above 1920 when that is all there is');
expect(on.pick('Soft or sharp').backdrop, IMG + '3000.jpg', 'above 1920 rather than under 1280');
expect(on.pick('Old name').backdrop, IMG + '2560.jpg', 'the narrowest above 1920');
expect(on.pick('Old name').app, 'max', 'HBO Max is Max');
expect(on.pick('Local').backdrop, IMG + '1000.jpg', 'a smaller one when that is all there is');
expect(on.pick('Too big'), undefined, 'nothing past 4K');
expect(on.pick('Elsewhere'), undefined, 'pictures only from TVmaze\'s own host, over https, as a plain address');

// A TV with little memory: nothing past 1920.
var lite = run({prefs: ON, lite: true});
expect(lite.titles(), 'Everywhere,Drawn,Soft or sharp,Local', 'no 4K pictures on a TV with little memory');
expect(lite.pick('Soft or sharp').backdrop, IMG + '1200.jpg', 'the smaller one on a TV with little memory');

// Cartoons and anime off, another language, no connection.
expect(run({prefs: {keylessPicks: true, cards: 6, hideAnimation: true}}).titles().indexOf('Drawn'), -1, 'Cartoons and anime off');
expect(run({prefs: ON, lang: 'pt'}).pick('Everywhere').meta, 'Série · Netflix', 'no English genre on a screen in another language');
var offline = run({prefs: ON, offline: true});
expect(offline.Data.showsOnly(), false, 'no connection: no picks');
expect(offline.Data.recsError(), 'HTTP 500', 'no connection: the error says so');

// Data.image: TMDB's paths as before, and nothing but TVmaze's host otherwise.
expect(on.Data.image('/abc.jpg', 'w780'), 'https://image.tmdb.org/t/p/w780/abc.jpg', 'a TMDB path');
expect(on.Data.image('/abc.jpg'), 'https://image.tmdb.org/t/p/w1280/abc.jpg', 'a TMDB path at the default size');
expect(on.Data.image('https://example.com/a.jpg'), '', 'another host');
expect(on.Data.image(''), '', 'no picture');

// Switched off again: the picks go, and nothing more is asked.
on.Prefs.set('keylessPicks', false);
expect(on.more().length, 0, 'switched off: nothing asked');
expect(on.Data.showsOnly(), false, 'switched off: the picks go');
expect(on.Data.picks(null).length, 0, 'switched off: the picks go (list)');

// One source's kept list never shows as the other's.
var tmdbKept = {picks: [{id: 603, kind: 'movie', title: 'Kept', backdrop: '/k.jpg', poster: '', meta: '', app: 'netflix', detailed: true}],
  listAt: Date.now(), period: 0, lang: 'en', stamp: 'x'};
expect(run({prefs: ON, recs: tmdbKept, offline: true}).Data.picks(null).length, 0, 'TMDB\'s kept picks don\'t show without the key');
var mazeKept = {picks: [{id: 'maze1', source: 'tvmaze', kind: 'tv', title: 'Kept', backdrop: IMG + '1920.jpg', poster: '', meta: '', app: 'netflix', detailed: true}],
  listAt: Date.now(), period: 0, lang: 'en', stamp: 'x'};
expect(run({key: 'k'.repeat(32), recs: mazeKept, offline: true}).Data.picks(null).length, 0, 'TVmaze\'s kept picks don\'t show with a key');

if (failures) process.exit(1);
console.log('WebMazeTest: all checks passed.');
