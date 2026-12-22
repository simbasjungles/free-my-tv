/*
 * LG's and Samsung's inputs (web/tv.js, TV.inputs): which HDMI ports the drawer shows as live, from what the TV's
 * getAllInputStatus (LG) or VIDEOSOURCE (Samsung) answers, and the names the TV has for them. Run by tools/test-web.sh.
 */
'use strict';
var fs = require('fs'), path = require('path'), vm = require('vm');

/** TV.inputs on an LG whose getAllInputStatus answers `reply` (null: the call fails). */
function inputs(reply) {
  function Bridge() {}
  Bridge.prototype.call = function (uri) {
    var message = /getAllInputStatus$/.test(uri) && reply ? reply : {returnValue: false};
    if (this.onservicecallback) this.onservicecallback(JSON.stringify(message));
  };
  var window = {PalmServiceBridge: Bridge};
  var sandbox = {
    window: window,
    navigator: {userAgent: 'Mozilla/5.0 (Web0S; Linux/SmartTV) Chrome/53.0.2785.34', deviceMemory: 2},
    document: {documentElement: {className: ''}, hidden: false},
    setTimeout: setTimeout
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8');
  vm.runInNewContext(code + '\nthis.TV = TV;', sandbox, {filename: 'web/tv.js'});
  var list = null;
  sandbox.TV.inputs(function (l) { list = l; });
  return list;
}

function port(n, more) {
  var d = {id: 'HDMI_' + n, label: 'HDMI ' + n, port: n, appId: 'com.webos.app.hdmi' + n};
  for (var k in more) d[k] = more[k];
  return d;
}

/** "live,hdmi1,…": the inputs shown as connected. */
function live(list) {
  var out = [];
  for (var i = 0; i < list.length; i++) if (list[i].connected) out.push(list[i].key);
  return out.join(',');
}

var failures = 0;
function expect(actual, want, label) {
  if (actual === want) return;
  failures++;
  console.error('FAIL ' + label + ': got ' + JSON.stringify(actual) + ', want ' + JSON.stringify(want));
}

// A 2019 55SM8100 (webOS 4.5, #550): connected for every port, hdmiPlugIn only where a cable is in.
expect(live(inputs({returnValue: true, devices: [
  port(1, {connected: true, hdmiPlugIn: true}), port(2, {connected: true, hdmiPlugIn: false}),
  port(3, {connected: true, hdmiPlugIn: false}), port(4, {connected: true, hdmiPlugIn: false})
]})), 'live,hdmi1', 'hdmiPlugIn decides where the TV gives it');

// No hdmiPlugIn (older firmware): connected decides, and a port that says nothing shows as live.
expect(live(inputs({returnValue: true, devices: [
  port(1, {connected: true}), port(2, {connected: false}), port(3, {})
]})), 'live,hdmi1,hdmi3,hdmi4', 'connected decides without hdmiPlugIn');

// Only a boolean hdmiPlugIn counts.
expect(live(inputs({returnValue: true, devices: [
  port(1, {connected: false, hdmiPlugIn: 'true'}), port(2, {connected: true, hdmiPlugIn: null}),
  port(3, {connected: false, hdmiPlugIn: true}), port(4, {connected: false, hdmiPlugIn: 0})
]})), 'live,hdmi2,hdmi3', 'an hdmiPlugIn that is not a boolean is ignored');

// The TV doesn't tell: every input shows as live, and the antenna always does.
expect(live(inputs(null)), 'live,hdmi1,hdmi2,hdmi3,hdmi4', 'the call fails');
expect(live(inputs({returnValue: true})), 'live,hdmi1,hdmi2,hdmi3,hdmi4', 'no devices in the answer');
expect(live(inputs({returnValue: true, devices: [{appId: 'com.webos.app.livetv', connected: false, hdmiPlugIn: false}]})),
    'live,hdmi1,hdmi2,hdmi3,hdmi4', 'the antenna is never dimmed');

// The name the person gave the input still comes through.
var named = inputs({returnValue: true, devices: [port(1, {label: 'PS5', hdmiPlugIn: true}), port(2, {label: 'HDMI 2'})]});
expect(named[1].label, 'PS5', 'a name given on the TV');
expect(named[2].label, 'HDMI 2', 'the TV\'s own name');

/** TV.inputs on a Samsung whose VIDEOSOURCE answers `reply` (null: the call fails). */
function samsungInputs(reply) {
  var window = {tizen: {
    application: {},
    systeminfo: {getPropertyValue: function (name, ok, fail) { if (reply) ok(reply); else fail(new Error('no')); }}
  }};
  var sandbox = {
    window: window,
    navigator: {userAgent: 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 9.0) AppleWebKit/537.36 TV Safari/537.36', deviceMemory: 2},
    document: {documentElement: {className: ''}, hidden: false},
    setTimeout: setTimeout
  };
  var code = fs.readFileSync(path.join(__dirname, '..', 'web', 'tv.js'), 'utf8');
  vm.runInNewContext(code + '\nthis.TV = TV;', sandbox, {filename: 'web/tv.js'});
  var list = null;
  sandbox.TV.inputs(function (l) { list = l; });
  return list;
}

function source(n, editName) { return {type: 'HDMI', number: n, signal: null, editName: editName || null}; }

// A 2023 UN58CU7700 (Tizen 9.0): the PS5's name comes from the TV, with a gamepad; the other ports stay as they were.
var cu = samsungInputs({connected: [{type: 'TV', number: 1, signal: null, editName: null}, source(3, 'PlayStation 5')],
  disconnected: [source(1), source(2)]});
expect(live(cu), 'live,hdmi3', 'Samsung: connected ports');
expect(cu[3].label + '/' + cu[3].symbol, 'PlayStation 5/gamepad', 'Samsung: the name the TV has, and a gamepad for a console');
expect(cu[1].label + '/' + cu[1].symbol, 'HDMI 1/hdmi', 'Samsung: a port without a name');

// A console in rest mode is listed as disconnected: still named, still dimmed.
var rest = samsungInputs({connected: [], disconnected: [source(2, 'Xbox Series X')]});
expect(rest[2].label + '/' + rest[2].symbol + '/' + rest[2].connected, 'Xbox Series X/gamepad/false', 'Samsung: a disconnected console');

// A name that only repeats the port's, and a device that isn't a console.
var plain = samsungInputs({connected: [source(1, 'HDMI1'), source(2, 'Cable Box')]});
expect(plain[1].label, 'HDMI 1', 'Samsung: "HDMI1" is no name');
expect(plain[2].label + '/' + plain[2].symbol, 'Cable Box/hdmi', 'Samsung: a named device that isn\'t a console');

// The TV doesn't tell: the ports as before.
expect(live(samsungInputs(null)), 'live,hdmi1,hdmi2,hdmi3,hdmi4', 'Samsung: VIDEOSOURCE fails');

if (failures) process.exit(1);
console.log('WebInputsTest: all checks passed.');
