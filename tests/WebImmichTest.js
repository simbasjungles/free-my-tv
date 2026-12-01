/*
 * My Photos from an Immich server on LG and Samsung (web/data.js, Immich): which typed addresses are taken (plain
 * http:// only on the home network, as build.sh's lan_server), that the key only travels in a header, which photos of
 * the server's answer are listed, and that an answer from another address (a redirect) isn't used. Run by
 * tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

/** data.js in a sandbox whose requests are answered by `server(request)` → {status, body, url}. */
function load(stored, server) {
  var store = {'fmtv.prefs': JSON.stringify(stored || {})}, sent = [];
  function XHR() { this.headers = {}; }
  XHR.prototype.open = function (method, url) { this.method = method; this.url = url; };
  XHR.prototype.setRequestHeader = function (name, value) { this.headers[name.toLowerCase()] = value; };
  XHR.prototype.send = function (body) {
    sent.push({method: this.method, url: this.url, headers: this.headers, body: body});
    var answer = server ? server(this) : {status: 0};
    this.readyState = 4;
    this.status = answer.status;
    this.responseText = answer.body === undefined ? '' : JSON.stringify(answer.body);
    this.responseURL = answer.url || this.url;
    this.onreadystatechange();
  };
  var sandbox = {
    window: {CONFIG: {}},
    navigator: {language: 'en-US'},
    localStorage: {
      getItem: function (k) { return store.hasOwnProperty(k) ? store[k] : null; },
      setItem: function (k, v) { store[k] = String(v); },
      removeItem: function (k) { delete store[k]; }
    },
    I18N: {},
    TV: {zone: function () { return ''; }},
    XMLHttpRequest: XHR
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8');
  vm.runInNewContext(code + '\nthis.Immich = Immich; this.Prefs = Prefs;', sandbox, {filename: 'web/data.js'});
  return {Immich: sandbox.Immich, Prefs: sandbox.Prefs, sent: sent, store: store};
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

// The address: https anywhere, plain http only on the home network.
var address = load().Immich.address;
expect(address('https://photos.example.com'), 'https://photos.example.com', 'https');
expect(address(' HTTPS://Photos.Example.com/ '), 'https://photos.example.com', 'tidied');
expect(address('https://photos.example.com:443'), 'https://photos.example.com', 'the default port goes');
expect(address('https://photos.example.com:8443/immich/'), 'https://photos.example.com:8443/immich', 'a port and a path');
expect(address('https://photos.example.com/api'), 'https://photos.example.com', '/api as the app shows it');
expect(address('http://192.168.1.20:2283'), 'http://192.168.1.20:2283', 'http on the home network');
expect(address('http://10.0.0.5:02283/'), 'http://10.0.0.5:2283', 'the port as a number');
expect(address('http://172.16.4.2:2283'), 'http://172.16.4.2:2283', '172.16/12');
expect(address('http://nas:2283'), 'http://nas:2283', 'a one-word name');
expect(address('http://immich.local:2283'), 'http://immich.local:2283', '.local');
expect(address('http://photos.home.arpa'), 'http://photos.home.arpa', '.home.arpa');
expect(address('http://photos.example.com'), '', 'plain http on the internet');
expect(address('http://8.8.8.8:2283'), '', 'plain http to a public address');
expect(address('http://172.32.0.1'), '', 'outside 172.16/12');
expect(address('http://100.64.0.3:2283'), '', 'Tailscale addresses need https');
expect(address('photos.example.com'), '', 'no scheme');
expect(address('ftp://192.168.1.20'), '', 'another scheme');
expect(address('https://user:secret@photos.example.com'), '', 'no credentials in the address');
expect(address('https://photos.example.com/?apiKey=abc'), '', 'no query');
expect(address('https://photos.example.com:99999'), '', 'not a port');
expect(address('https://'), '', 'no host');
expect(address(''), '', 'nothing typed');

// Nothing is asked of any server until an address and a key are on the TV.
var idle = load({});
idle.Immich.refresh(true);
idle.Immich.load('00000000-0000-4000-8000-000000000001', function () {});
expect(idle.sent.length, 0, 'no request without a server and a key');
expect(idle.Immich.photos().length, 0, 'no photos without a server');
expect(load({immichServer: 'https://photos.example.com'}).Immich.configured(), false, 'a server without its key');

// The list: photos only, big enough for the screen, ids that are ids; the key in a header, never in the address.
var KEY = 'k'.repeat(43);
function found() {
  return [
    {id: '11111111-1111-4111-8111-111111111111', type: 'IMAGE', exifInfo: {exifImageWidth: 4000, exifImageHeight: 3000}},
    {id: '22222222-2222-4222-8222-222222222222', type: 'VIDEO'},
    {id: '33333333-3333-4333-8333-333333333333', type: 'IMAGE', exifInfo: {exifImageWidth: 800, exifImageHeight: 600}},
    {id: '../../admin', type: 'IMAGE'},
    {id: '44444444-4444-4444-8444-444444444444', type: 'IMAGE'},
    null
  ];
}
var set = load({immichServer: 'https://photos.example.com', immichKey: KEY}, function () { return {status: 200, body: found()}; });
set.Immich.refresh();
expect(set.Immich.photos().join(','), '11111111-1111-4111-8111-111111111111,44444444-4444-4444-8444-444444444444', 'the photos listed');
expect(set.sent.length, 1, 'one request for the list');
expect(set.sent[0].method + ' ' + set.sent[0].url, 'POST https://photos.example.com/api/search/random', 'the search');
expect(set.sent[0].headers['x-api-key'], KEY, 'the key in its header');
expect(JSON.parse(set.sent[0].body).type, 'IMAGE', 'photos are asked for');
set.Immich.refresh();
expect(set.sent.length, 1, 'not asked again before it is due');
expect(JSON.parse(set.store['fmtv.immich']).ids.length, 2, 'the list is kept on the TV');
expect(set.store['fmtv.immich'].indexOf(KEY), -1, 'the key is not kept with the list');
for (var i = 0; i < set.sent.length; i++) expect(set.sent[i].url.indexOf(KEY), -1, 'the key is never in an address');

// The server's list belongs to that server: another address typed later starts empty.
set.Prefs.set('immichServer', 'https://other.example.com');
expect(set.Immich.photos().length, 0, 'another server has no list yet');

// The ping carries no key, and tells an Immich server from anything else that answers.
var pinged = load({}, function (x) { return {status: 200, body: /ping$/.test(x.url) ? {res: 'pong'} : {}}; }), said;
pinged.Immich.ping('https://photos.example.com', function (err) { said = err; });
expect(said, null, 'an Immich server');
expect(pinged.sent[0].headers['x-api-key'], undefined, 'the ping carries no key');
load({}, function () { return {status: 200, body: {hello: 'world'}}; }).Immich.ping('https://x.example.com', function (err) { said = err; });
expect(!!said, true, 'something else answered');

// A key the server refuses, and a server that answers from another address.
load({}, function () { return {status: 401, body: {}}; }).Immich.checkKey('https://photos.example.com', KEY, function (err) { said = err; });
expect(said && said.rejected, true, 'a refused key');
load({}, function () { return {status: 200, body: [], url: 'https://elsewhere.example.net/api/search/random'}; })
  .Immich.checkKey('https://photos.example.com', KEY, function (err) { said = err; });
expect(!!said && !said.rejected, true, 'an answer from another address is not used');
var moved = load({immichServer: 'https://photos.example.com', immichKey: KEY},
  function () { return {status: 200, body: found(), url: 'https://photos.example.com.evil.example/api/search/random'}; });
moved.Immich.refresh();
expect(moved.Immich.photos().length, 0, 'a list from another address is not kept');

// Removed on the TV: the list goes too.
set.Prefs.set('immichServer', 'https://photos.example.com');
expect(set.Immich.photos().length, 2, 'the first server again');
set.Immich.forget();
expect(set.Immich.photos().length, 0, 'forgotten');
expect(set.store['fmtv.immich'], undefined, 'nothing left on the TV');

if (failures) process.exit(1);
console.log('WebImmichTest: ok');
