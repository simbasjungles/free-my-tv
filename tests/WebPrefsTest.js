/*
 * The first top button's setting (Home Settings > Live TV button, web/ on LG and Samsung): the choice kept on the TV
 * is checked, and anything unexpected falls back to Live TV. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

function prefs(stored, config) {
  return load(stored, config).Prefs;
}

function load(stored, config) {
  var sandbox = {
    window: {CONFIG: config || {}},
    navigator: {language: 'en-US'},
    localStorage: {
      getItem: function () { return stored === undefined ? null : JSON.stringify(stored); },
      setItem: function () {}
    },
    I18N: {},
    TV: {zone: function () { return ''; }},
    XMLHttpRequest: function () {}
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'data.js'), 'utf8');
  vm.runInNewContext(code, sandbox, {filename: 'web/data.js'});
  return sandbox;
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

expect(prefs({}).boxInput(), 'live', 'nothing picked yet');
expect(prefs({boxInput: 'live'}).boxInput(), 'live', 'Live TV');
expect(prefs({boxInput: 'hdmi2'}).boxInput(), 'hdmi2', 'an HDMI port');
expect(prefs({boxInput: 'HDMI3'}).boxInput(), 'hdmi3', 'case does not matter');
expect(prefs({boxInput: 'hdmi0'}).boxInput(), 'live', 'no port 0');
expect(prefs({boxInput: 'hdmi5'}).boxInput(), 'live', 'no port 5');
expect(prefs({boxInput: 'apple'}).boxInput(), 'live', 'not an input');
expect(prefs({boxInput: 2}).boxInput(), 'live', 'not a string');

expect(prefs({}).liveInput(), true, 'Live TV in the inputs until hidden');
expect(prefs({liveInput: false}).liveInput(), false, 'Live TV hidden');
expect(prefs({liveInput: 'off'}).liveInput(), true, 'not a boolean');

expect(prefs({}).inputsOrder(), null, 'the TV inputs order until the editor is used');
expect(prefs({inputsOrder: ['hdmi2', 'live']}).inputsOrder().join(','), 'hdmi2,live', 'the saved inputs order');
expect(prefs({inputsOrder: 'hdmi2'}).inputsOrder(), null, 'an order that is not a list');
expect(prefs({}).inputsHidden().join(','), '', 'no input hidden until picked');
expect(prefs({liveInput: false}).inputsHidden().join(','), 'live', 'the Live TV switch until the editor is used');
expect(prefs({liveInput: false, inputsHidden: []}).inputsHidden().join(','), '', 'the editor carries the switch over');
expect(prefs({inputsHidden: ['hdmi3']}).inputsHidden().join(','), 'hdmi3', 'a hidden input');
expect(prefs({inputsHidden: 'none'}).inputsHidden().join(','), '', 'hidden inputs that are not a list');

expect(prefs({}).clockFormat(), 'auto', 'the clock of the language until picked');
expect(prefs({}, {clockFormat: '24'}).clockFormat(), '24', 'clock_format from the build');
expect(prefs({clockFormat: '12'}, {clockFormat: '24'}).clockFormat(), '12', 'the choice on the TV wins');
expect(prefs({clockFormat: 'auto'}, {clockFormat: '24'}).clockFormat(), 'auto', 'Automatic picked on the TV');
expect(prefs({clockFormat: 'noon'}).clockFormat(), 'auto', 'not a clock');

// hide_services is where the Picks from switches start; a switch changed on the TV wins from then on.
var hide = {hideServices: ['netflix', 'appletv']};
expect(prefs({}).serviceOff('netflix'), false, 'every service on without hide_services');
expect(prefs({}, hide).serviceOff('netflix'), true, 'hide_services until switched on the TV');
expect(prefs({}, hide).serviceOff('prime'), false, 'a service hide_services leaves alone');
expect(prefs({servicesOff: []}, hide).serviceOff('netflix'), false, 'all switched on on the TV wins');
expect(prefs({servicesOff: ['prime']}, hide).serviceOff('appletv'), false, 'the list kept on the TV wins');
expect(prefs({servicesOff: ['prime']}, hide).serviceOff('prime'), true, 'switched off on the TV');
var switched = prefs({}, hide);
switched.setServiceOff('netflix', false);
expect(switched.serviceOff('netflix'), false, 'switched on on the TV');
expect(switched.serviceOff('appletv'), true, 'the rest of hide_services stays off');
expect(hide.hideServices.length, 2, 'the build\'s list is not changed');
// Samsung's Home button row: on in a build made with samsung_home_button, until turned off on the TV.
expect(prefs({}).homeReturns(), false, 'Home stays with the TV');
expect(prefs({}, {homeButton: true}).homeReturns(), true, 'samsung_home_button from the build');
expect(prefs({homeReturns: false}, {homeButton: true}).homeReturns(), false, 'turned off on the TV');
expect(prefs({homeReturns: 'yes'}).homeReturns(), false, 'not a boolean');

// Theme > Schedule: dark from "Dark from" up to (not at) "Dark until", in minutes of the day, also across midnight.
expect(prefs({}).darkFrom(), 1140, 'dark from 19:00 until picked');
expect(prefs({}).darkUntil(), 390, 'dark until 6:30 until picked');
expect(prefs({darkFrom: 0, darkUntil: 1410}).darkFrom(), 0, 'midnight is a time');
expect(prefs({darkFrom: 0, darkUntil: 1410}).darkUntil(), 1410, 'the last half hour');
expect(prefs({darkFrom: '1200'}).darkFrom(), 1140, 'not a number');
expect(prefs({darkUntil: 1440}).darkUntil(), 390, 'past the day');
expect(prefs({darkFrom: -30}).darkFrom(), 1140, 'before the day');
function nightAt(stored, hour, minute, config) {
  return load(stored, config).Data.isNight(new Date(2026, 5, 15, hour, minute).getTime());
}
var across = {theme: 'schedule', darkFrom: 1320, darkUntil: 420};   // 22:00 to 7:00
expect(nightAt(across, 21, 59), false, 'schedule: a minute before it starts');
expect(nightAt(across, 22, 0), true, 'schedule: dark from its first minute');
expect(nightAt(across, 0, 0), true, 'schedule: dark across midnight');
expect(nightAt(across, 6, 59), true, 'schedule: its last minute');
expect(nightAt(across, 7, 0), false, 'schedule: light again at the end');
expect(nightAt(across, 13, 0), false, 'schedule: light by day');
var sameDay = {theme: 'schedule', darkFrom: 780, darkUntil: 1020};   // 13:00 to 17:00
expect(nightAt(sameDay, 12, 59), false, 'schedule in one day: before');
expect(nightAt(sameDay, 13, 0), true, 'schedule in one day: from');
expect(nightAt(sameDay, 16, 59), true, 'schedule in one day: until');
expect(nightAt(sameDay, 17, 0), false, 'schedule in one day: after');
expect(nightAt(sameDay, 23, 0), false, 'schedule in one day: not at night');
expect(nightAt({theme: 'schedule', darkFrom: 600, darkUntil: 600}, 10, 0), false, 'the same time twice: never dark');
expect(nightAt({theme: 'schedule'}, 20, 0), true, 'schedule: 19:00 to 6:30 until the times are picked');
expect(nightAt({theme: 'schedule'}, 12, 0), false, 'schedule: light at noon until the times are picked');
expect(nightAt({}, 12, 0, {theme: 'schedule'}), false, 'theme=schedule from the build');
expect(nightAt({}, 23, 0, {theme: 'schedule'}), true, 'theme=schedule from the build, at night');
expect(nightAt({theme: 'dark', darkFrom: 780, darkUntil: 1020}, 12, 0), true, 'Dark ignores the times');
expect(nightAt({theme: 'light', darkFrom: 780, darkUntil: 1020}, 14, 0), false, 'Light ignores the times');
expect(nightAt({theme: 'auto', darkFrom: 780, darkUntil: 1020}, 14, 0), false, 'Automatic ignores the times (6:00 and 18:00 without a forecast)');

if (failures) process.exit(1);
console.log('WebPrefsTest: all checks passed.');
