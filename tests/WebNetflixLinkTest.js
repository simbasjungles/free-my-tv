/*
 * LG Netflix without a Watchmode key: web/data.js looks the title's Netflix id up on Wikidata (P1874 by TMDB's id),
 * remembers it, and leaves the other apps and Samsung alone. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');
var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8');

/** data.js with a stand-in TV (`tv`: 'webos' by default) and XHR answering each URL from `answer(url)`. */
function load(opts) {
  opts = opts || {};
  var mem = opts.mem || {}, requests = [];
  function XHR() {}
  XHR.prototype.open = function (method, url) { this.method = method; this.url = url; };
  XHR.prototype.setRequestHeader = function () {};
  XHR.prototype.send = function () {
    requests.push(this.url);
    var answer = opts.answer ? opts.answer(this.url) : null;
    if (!answer) return;   // no answer: the 4 s timeout would end it
    this.readyState = 4;
    this.status = answer.status;
    this.responseText = JSON.stringify(answer.body);
    if (this.onreadystatechange) this.onreadystatechange();
  };
  var sandbox = {
    window: {CONFIG: {}},
    navigator: {language: 'en-US'},
    localStorage: {
      getItem: function (k) { return Object.prototype.hasOwnProperty.call(mem, k) ? mem[k] : null; },
      setItem: function (k, v) { mem[k] = String(v); }
    },
    I18N: {lang: 'en', base: 'en', locale: function () { return 'en-US'; }, name: function (s) { return s; }, digits: String},
    TV: {zone: function () { return 'Europe/Madrid'; }, name: opts.tv || 'webos'},
    XMLHttpRequest: XHR,
    setTimeout: function () { return 0; }
  };
  vm.runInNewContext(code, sandbox, {filename: 'web/data.js'});
  return {Data: sandbox.Data, requests: requests, mem: mem};
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

function lookup(Data, p) {
  var out = 'not called';
  Data.titleLink(p, function (l) { out = l; });
  return out;
}

// A series: Wikidata's P4983 (TMDB TV id) to P1874 (Netflix id), remembered.
var found = load({answer: function () {
  return {status: 200, body: {results: {bindings: [{v: {type: 'literal', value: '80057281'}}]}}};
}});
var show = {kind: 'tv', id: 66732, app: 'netflix'};
expect(lookup(found.Data, show), 'https://www.netflix.com/title/80057281', 'LG Netflix: the title page from Wikidata');
expect(found.requests.length, 1, 'one Wikidata request');
var q = decodeURIComponent(found.requests[0].split('query=')[1] || '');
expect(found.requests[0].indexOf('https://query.wikidata.org/sparql?format=json&query=') === 0, true, 'asks Wikidata SPARQL');
expect(q.indexOf('wdt:P4983 "66732"') >= 0 && q.indexOf('wdt:P1874') >= 0, true, 'TV: TMDB series id to Netflix id');
expect(lookup(found.Data, show), 'https://www.netflix.com/title/80057281', 'remembered: same answer');
expect(found.requests.length, 1, 'remembered: no second request');
var saved = JSON.parse(found.mem['fmtv.wm'] || '{}');
expect(saved['tv:66732:netflix'], 'https://www.netflix.com/title/80057281', 'kept with the links');

// A film uses TMDB's film id (P4947); no match is remembered as ''.
var miss = load({answer: function () {
  return {status: 200, body: {results: {bindings: []}}};
}});
var film = {kind: 'movie', id: 603, app: 'netflix'};
expect(lookup(miss.Data, film), '', 'no Netflix id: opens the app at home');
expect(decodeURIComponent(miss.requests[0].split('query=')[1] || '').indexOf('wdt:P4947 "603"') >= 0, true, 'film: TMDB film id');
expect(JSON.parse(miss.mem['fmtv.wm'] || '{}')['movie:603:netflix'], '', 'a miss is remembered');
lookup(miss.Data, film);
expect(miss.requests.length, 1, 'a miss is not asked again');

// A failed request is not remembered: the next pick asks again.
var fails = 0, failed = load({answer: function () {
  return ++fails === 1 ? {status: 500, body: {}} : {status: 200, body: {results: {bindings: [{v: {value: '80057281'}}]}}};
}});
expect(lookup(failed.Data, show), '', 'Wikidata out of reach: opens the app at home');
expect(failed.mem['fmtv.wm'], undefined, 'a failure is not remembered');
expect(lookup(failed.Data, show), 'https://www.netflix.com/title/80057281', 'the next try works');

// Other services and other TVs never ask Wikidata.
var other = load({answer: function () {
  return {status: 200, body: {results: {bindings: [{v: {value: '1'}}]}}};
}});
expect(lookup(other.Data, {kind: 'movie', id: 603, app: 'prime'}), '', 'Prime without a key: no Wikidata lookup');
expect(other.requests.length, 0, 'nothing asked for Prime');
var samsung = load({tv: 'tizen', answer: function () {
  return {status: 200, body: {results: {bindings: [{v: {value: '1'}}]}}};
}});
expect(lookup(samsung.Data, show), '', 'Samsung Netflix: no Wikidata lookup');
expect(samsung.requests.length, 0, 'nothing asked on Samsung');

if (failures) process.exit(1);
console.log('WebNetflixLinkTest: all checks passed.');
