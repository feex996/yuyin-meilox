'use strict';
// Offline regression tests run against the shipped ZIP, not a hand-copied script.
// Usage: node --test scripts/test-netease-playback.cjs (requires python3 to read ZIPs).
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { execFileSync } = require('node:child_process');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const vm = require('node:vm');
const asset = process.env.NETEASE_TEST_ASSET || resolve(__dirname, '../app/src/main/assets/music-sources/netease.meisource');
const script = execFileSync('python3', ['-c', 'import zipfile,sys;sys.stdout.buffer.write(zipfile.ZipFile(sys.argv[1]).read("index.js"))', asset], { encoding: 'utf8' });
const context = {
  config: { cookie: 'MUSIC_U=fixture-session', sessionType: 'mobile' }, storage: {},
  readOnlyStorage: true, device: { installationId: 'netease-playback-regression' },
  secureRandomBase64: Buffer.alloc(256, 42).toString('base64'),
};
function source() { const sandbox = {}; vm.createContext(sandbox); vm.runInContext(script, sandbox); return sandbox.sourcePlugin; }
const args = quality => ({ trackId: '29897918', quality });
const reply = body => ({ status: 200, body: JSON.stringify(body) });
const audio = extra => ({ code: 200, data: [{ id: 29897918, code: 200, url: 'http://m8.music.126.net/song.mp3', br: 320000, type: 'mp3', size: 9000, expi: 1200, ...extra }] });
function begin(plugin, quality = 'exhigh') { return plugin['playback.resolve'](args(quality), context); }
function respond(plugin, frame, response) { return plugin.onResponse('playback.resolve', response, frame.state, context); }
function assertFallback(frame) {
  assert.ok(frame.request, JSON.stringify(frame));
  assert.equal(frame.request.url, 'https://interface.music.163.com/eapi/song/enhance/player/url');
  assert.equal(frame.request.sdk, 'netease.transport');
  assert.equal(frame.request.sdkConfig.signingPath, '/api/song/enhance/player/url');
  assert.equal(frame.request.timeoutMs, 4000);
  assert.equal(frame.request.errorResponse, true);
  const body = JSON.parse(frame.request.body);
  assert.deepEqual(JSON.parse(body.ids), ['29897918']);
  assert.match(frame.request.headers.Cookie, /MUSIC_U=fixture-session/);
  assert.equal(frame.request.headers['x-music-u'], 'fixture-session');
  return body;
}

test('normal full resource uses primary endpoint without extra requests', () => {
  const p = source(), first = begin(p);
  assert.equal(first.request.errorResponse, true);
  assert.equal(first.request.timeoutMs, 4000);
  const result = respond(p, first, reply(audio({ level: 'exhigh' })));
  assert.equal(result.result.uri, 'https://m8.music.126.net/song.mp3');
  assert.equal(result.result.quality, 'exhigh');
  assert.equal(result.request, undefined);
});
for (const [name, response] of [
  ['DNS/TLS/connect failure', { status: 0, error: 'NETWORK', body: '' }],
  ['request timeout', { status: 0, error: 'TIMEOUT', body: '' }],
  ['HTTP 503', { status: 503, body: 'upstream unavailable' }],
  ['API 500', reply({ code: 500 })],
  ['malformed response', { status: 200, body: '<html>error</html>' }],
]) test(`${name} changes endpoint once, retains account, and can recover`, () => {
  const p = source(), next = respond(p, begin(p), response);
  assertFallback(next);
  const result = respond(p, next, reply(audio({ level: 'exhigh' })));
  assert.equal(result.result.uri, 'https://m8.music.126.net/song.mp3');
  assert.equal(result.request, undefined);
});
for (const [name, response, expected] of [
  ['HTTP 401', { status: 401, body: '' }, 'AUTH_EXPIRED'],
  ['HTTP 403', { status: 403, body: '' }, 'AUTH_EXPIRED'],
  ['expired account', reply({ code: 301 }), 'AUTH_EXPIRED'],
  ['cancelled operation', { status: 0, error: 'CANCELLED' }, 'CANCELLED'],
  ['permission denial', { status: 0, error: 'PERMISSION_DENIED' }, 'PERMISSION_DENIED'],
]) test(`${name} stops without an anonymous retry`, () => {
  const p = source(), result = respond(p, begin(p), response);
  assert.equal(result.error, expected);
  assert.equal(result.request, undefined);
});
test('backup failure terminates instead of looping and preserves timeout classification', () => {
  const p = source(), failure = { status: 0, error: 'TIMEOUT' };
  const backup = respond(p, begin(p), failure);
  assertFallback(backup);
  const result = respond(p, backup, failure);
  assert.equal(result.error, 'TIMEOUT');
  assert.equal(result.request, undefined);
});
test('quality degradation still runs on successful no-resource responses', () => {
  const p = source(), first = begin(p), next = respond(p, first, reply({ code: 200, data: [] }));
  assert.match(next.request.url, /\/url\/v1$/);
  assert.equal(JSON.parse(next.request.body).level, 'higher');
  assert.equal(next.request.timeoutMs, 4000);
  const result = respond(p, next, reply(audio({ level: 'higher', br: 192000 })));
  assert.equal(result.result.quality, 'higher');
});
for (const br of [128000, 192000, 320000]) test(`legacy response without level reports actual bitrate ${br}`, () => {
  const p = source(), backup = respond(p, begin(p, 'jymaster'), { status: 0, error: 'NETWORK' });
  assertFallback(backup);
  const result = respond(p, backup, reply(audio({ br })));
  assert.equal(result.result.quality, br === 320000 ? 'exhigh' : br === 192000 ? 'higher' : 'standard');
});
test('standard quality never requests a higher legacy bitrate', () => {
  const p = source(), backup = respond(p, begin(p, 'standard'), { status: 0, error: 'NETWORK' });
  assert.equal(assertFallback(backup).br, 128000);
});
for (const [name, data] of [
  ['preview', audio({ freeTrialInfo: { start: 0, end: 30 } })],
  ['wrong track', audio({ id: 42 })],
  ['restricted track', audio({ code: 404, url: null })],
  ['missing resource', { code: 200, data: [] }],
]) test(`${name} is never accepted from either endpoint`, () => {
  const p = source(), backup = respond(p, begin(p, 'standard'), reply(data));
  assertFallback(backup);
  const result = respond(p, backup, reply(data));
  assert.equal(result.error, 'UNAVAILABLE');
  assert.equal(result.request, undefined);
});
test('continuations retain the playback timeout and backup step across the four-request segment boundary', () => {
  const p = source();
  let frame = begin(p, 'standard');
  frame.state.segmentRequests = 4;
  frame = respond(p, frame, { status: 0, error: 'NETWORK' });
  const continuation = frame.result.continuation;
  assert.equal(frame.result.hostEffect.type, 'source.continue');
  frame = p['playback.resolve']({ ...args('standard'), $continuation: { state: continuation, effect: { ok: true } } }, context);
  assertFallback(frame);
  assert.equal(respond(p, frame, reply(audio({ level: 'standard', br: 128000 }))).result.quality, 'standard');
});
test('bundled upgrade fingerprint matches the actual shipped asset', () => {
  const { createHash } = require('node:crypto');
  const provisioner = readFileSync(resolve(__dirname, '../app/src/main/java/com/ljyh/mei/source/script/BundledSourceProvisioner.kt'), 'utf8');
  const pin = provisioner.match(/NETEASE_SHA256\s*=\s*"([0-9a-f]{64})"/)[1];
  assert.equal(createHash('sha256').update(readFileSync(asset)).digest('hex'), pin);
});
