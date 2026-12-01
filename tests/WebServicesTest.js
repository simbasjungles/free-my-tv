/*
 * Which installed app a service's picks open (Data.appFor, web/ on LG and Samsung), and which app takes a service's
 * place on the shelf (SHELF in home.js): Prime Video, never another Amazon app (#515). Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

function source(name) { return fs.readFileSync(path.join(__dirname, '..', 'web', name), 'utf8'); }

function data() {
  var sandbox = {
    window: {CONFIG: {}},
    navigator: {language: 'en-US'},
    localStorage: {getItem: function () { return null; }, setItem: function () {}},
    I18N: {},
    TV: {zone: function () { return ''; }},
    XMLHttpRequest: function () {}
  };
  vm.runInNewContext(source('data.js'), sandbox, {filename: 'web/data.js'});
  return sandbox.Data;
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

function app(id, title) { return {id: id, title: title, icon: '', color: ''}; }

/** The id of the app Prime Video's picks open among these, or '' when none is Prime Video. */
function prime(apps) {
  var d = data();
  d.setApps(apps);
  var found = d.appFor('prime');
  return found ? found.id : '';
}

// Samsung lists its apps by name, so every other Amazon app comes before Prime Video (a 2025 QE50LS03F, Tizen 9).
// Only Prime Video's ids are the TVs' own; the others stand in.
var alexa = app('sample0001.AmazonAlexa', 'Amazon Alexa'), music = app('sample0002.AmazonMusic', 'Amazon Music');
var netflix = app('RN1MCdNq8t.Netflix', 'Netflix'), video = app('evKhCgZelL.AmazonIgnitionLauncher2', 'Prime Video');
expect(prime([alexa, music, netflix, video]), video.id, 'Prime Video after Amazon Alexa and Amazon Music');
expect(prime([alexa, music, netflix]), '', 'no Prime Video: Alexa is not it');
expect(prime([app('org.tizen.primevideo', 'Prime Video')]), 'org.tizen.primevideo', 'the built-in Prime Video');
expect(prime([app('sample0003.PrimeVideo', 'Amazon Prime Video')]), 'sample0003.PrimeVideo', 'its longer name');
expect(prime([app('111299001578.Amazon_Video', 'Amazon Video')]), '111299001578.Amazon_Video', 'its 2015 name');
expect(prime([app('sample0004.Amazon', 'Amazon Instant Video')]), 'sample0004.Amazon', 'its oldest name');
// LG: by id, whatever the name.
expect(prime([app('sample.alexa', 'Amazon Alexa'), app('amazon', 'Prime Video')]), 'amazon', 'LG, Alexa first');
expect(prime([app('amazon', 'Amazon')]), 'amazon', 'LG by id alone');
expect(prime([app('sample.alexa', 'Amazon Alexa')]), '', 'LG, only Alexa');

var services = data();
services.setApps([alexa, netflix]);
expect(services.services().map(function (s) { return s.key; }).join(','), 'netflix', 'Picks from lists no Prime Video');

// The shelf finds apps with its own list: its Prime Video patterns are the picks' ones.
function patterns(text, list, key) {
  var at = text.indexOf('var ' + list + ' = ['), line = at < 0 ? null : new RegExp("\\['" + key + "', (/.*?/i?), (/.*?/i?),").exec(text.slice(at));
  return line ? line[1] + ' ' + line[2] : list + ' has no ' + key;
}
var picks = /\['prime video', 'prime', (\/.*?\/i?), (\/.*?\/i?),/.exec(source('data.js'));
expect(patterns(source('home.js'), 'SHELF', 'prime'), picks ? picks[1] + ' ' + picks[2] : 'SERVICES has no prime',
    'home.js SHELF and data.js SERVICES find Prime Video the same way');

if (failures) process.exit(1);
console.log('WebServicesTest: all checks passed.');
