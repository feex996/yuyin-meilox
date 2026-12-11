'use strict';
// Offline regressions execute the script inside the final shipped ZIP. No network requests.
// Usage: node --test scripts/test-gd-playback.cjs (python3 reads the ZIP).
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { execFileSync } = require('node:child_process');
const { resolve } = require('node:path');
const vm = require('node:vm');
const asset = process.env.GD_TEST_ASSET || resolve(__dirname, '../app/src/main/assets/music-sources/gd-music.meisource');
const bundle = JSON.parse(execFileSync('python3', ['-c',
  'import json,sys,zipfile;z=zipfile.ZipFile(sys.argv[1]);print(json.dumps({"script":z.read("index.js").decode(),"manifest":json.loads(z.read("manifest.json"))}))',
  asset], { encoding: 'utf8' }));
const context = { config: {}, storage: {}, readOnlyStorage: true, secureRandomBase64: Buffer.alloc(256, 42).toString('base64') };
const searchArgs = { query: '夏夜最后的烟火 颜人中', type: 'track', limit: 10 };
const trackId = ['gd', 'netease', '123', '123', '', '夏夜最后的烟火', '颜人中', '夏夜最后的烟火']
  .map((s, i) => i < 2 ? s : encodeURIComponent(s)).join('|');
const playbackArgs = { trackId, quality: 'exhigh' };
const song = { id: 123, name: '夏夜最后的烟火', artists: [{ name: '颜人中' }], album: { name: '夏夜最后的烟火' } };
const detail = { code: 200, songs: [{ ...song, duration: 279000, album: { name: song.name, picUrl: 'http://p1.music.126.net/cover.jpg' } }] };
const blocked = { status: 403, body: '<html>verification required</html>' };
const reply = body => ({ status: 200, body: JSON.stringify(body) });
function source() {
  const sandbox = {};
  vm.createContext(sandbox);
  vm.runInContext(bundle.script, sandbox);
  return sandbox.sourcePlugin;
}
function respond(p, operation, frame, response) { return p.onResponse(operation, response, frame.state, context); }
function searchFallback(p) {
  const first = p['catalog.search'](searchArgs, context);
  assert.equal(new URL(first.request.url).host, 'music-api.gdstudio.xyz');
  const next = respond(p, 'catalog.search', first, blocked);
  assert.equal(next.state.step, 'nsearch');
  assert.equal(new URL(next.request.url).host, 'music.163.com');
  assert.equal(next.state.seg, 2);
  return next;
}
function playbackFallback(p) {
  const first = p['playback.resolve'](playbackArgs, context);
  const next = respond(p, 'playback.resolve', first, blocked);
  assert.equal(next.state.step, 'nurl');
  assert.equal(new URL(next.request.url).host, 'music.163.com');
  return next;
}
function terminal(frame, error) {
  assert.equal(frame.error, error, JSON.stringify(frame));
  assert.equal(frame.request, undefined);
  assert.equal(frame.hostEffect, undefined);
  assert.equal(frame.items, undefined);
}
function finishFailedPlayback(p, frame, response) {
  let hops = 0;
  while (frame.request) {
    assert.ok(++hops <= 4, 'Playback recovery must remain bounded');
    frame = respond(p, 'playback.resolve', frame, response);
  }
  return frame;
}

test('GD HTTP 403 falls back to independent NetEase search and enriches the track duration', () => {
  const p = source();
  let frame = respond(p, 'catalog.search', searchFallback(p), reply({ code: 200, result: { songCount: 1, songs: [song] } }));
  assert.equal(frame.state.step, 'nenrich');
  assert.equal(frame.state.seg, 3);
  assert.match(new URL(frame.request.url).pathname, /\/api\/song\/detail\//);
  frame = respond(p, 'catalog.search', frame, reply(detail));
  assert.equal(frame.items.length, 1);
  assert.equal(frame.items[0].track.title, song.name);
  assert.equal(frame.items[0].track.artists[0], '颜人中');
  assert.equal(frame.items[0].track.durationMs, 279000);
  assert.equal(frame.items[0].track.artworkUrl, 'https://p1.music.126.net/cover.jpg?param=500y500');
  assert.equal(frame.hasMore, false);
});
for (const result of [{ songs: [] }, { songCount: 0 }, { songCount: 0, songs: [] }]) {
  test(`a valid NetEase zero-result response remains successful: ${JSON.stringify(result)}`, () => {
    const p = source();
    const frame = respond(p, 'catalog.search', searchFallback(p), reply({ code: 200, result }));
    assert.equal(frame.error, undefined);
    assert.equal(frame.items.length, 0);
    assert.equal(frame.hasMore, false);
    assert.equal(frame.request, undefined);
  });
}
for (const [code, error] of [[-462, 'VERIFICATION_REQUIRED'], [301, 'AUTH_REQUIRED'], [401, 'AUTH_REQUIRED'], [403, 'AUTH_REQUIRED'], [500, 'NETWORK'], [503, 'NETWORK']]) {
  test(`NetEase search business code ${code} is ${error}, never an empty success`, () => {
    const p = source();
    terminal(respond(p, 'catalog.search', searchFallback(p), reply({ code, result: { songs: [song] } })), error);
  });
}
for (const body of [null, [], {}, { code: 200 }, { code: 200, result: {} },
  { code: 200, result: { songs: {} } }, { code: 200, result: { songCount: 0, songs: null } },
  { code: 200, result: { songs: [null] } }, { code: 200, result: { songs: [{ id: 123 }] } }]) {
  test(`malformed NetEase search envelope is not an empty success: ${JSON.stringify(body)}`, () => {
    const p = source();
    terminal(respond(p, 'catalog.search', searchFallback(p), reply(body)), 'INVALID_RESPONSE');
  });
}
test('invalid JSON in NetEase search retains INVALID_RESPONSE', () => {
  const p = source();
  terminal(respond(p, 'catalog.search', searchFallback(p), { status: 200, body: '<html>error</html>' }), 'INVALID_RESPONSE');
});
for (const error of ['TIMEOUT', 'NETWORK', 'CANCELLED', 'PERMISSION_DENIED']) {
  test(`NetEase search retains status-0 ${error} without another request`, () => {
    const p = source();
    terminal(respond(p, 'catalog.search', searchFallback(p), { status: 0, error, body: '' }), error);
  });
}
for (const operation of ['catalog.search', 'playback.resolve']) {
  for (const error of ['CANCELLED', 'PERMISSION_DENIED', 'VERIFICATION_REQUIRED']) {
    test(`${operation} stops before fallback after explicit ${error}`, () => {
      const p = source(), args = operation === 'catalog.search' ? searchArgs : playbackArgs;
      const frame = p[operation](args, context);
      terminal(respond(p, operation, frame, { status: 0, error, body: '' }), error);
    });
  }
}
test('NetEase playback still resolves a valid full resource after GD HTTP 403', () => {
  const p = source();
  const frame = respond(p, 'playback.resolve', playbackFallback(p), reply({ code: 200, data: [
    { id: 123, code: 200, url: 'http://m8.music.126.net/recording.mp3', br: 320000, size: 11160000, freeTrialInfo: null },
  ] }));
  assert.equal(frame.uri, 'https://m8.music.126.net/recording.mp3');
  assert.equal(frame.quality, 'exhigh');
  assert.equal(frame.request, undefined);
});
for (const [code, error] of [[-462, 'VERIFICATION_REQUIRED'], [301, 'AUTH_REQUIRED'], [401, 'AUTH_REQUIRED'], [403, 'AUTH_REQUIRED']]) {
  test(`NetEase playback business code ${code} stops with ${error}`, () => {
    const p = source();
    terminal(respond(p, 'playback.resolve', playbackFallback(p), reply({ code, data: [] })), error);
  });
}
for (const [name, response, expected] of [
  ['API 500', reply({ code: 500 }), 'NETWORK'],
  ['invalid JSON', { status: 200, body: '<html>error</html>' }, 'INVALID_RESPONSE'],
  ['invalid data', reply({ code: 200, data: {} }), 'INVALID_RESPONSE'],
  ['timeout', { status: 0, error: 'TIMEOUT', body: '' }, 'TIMEOUT'],
  ['network failure', { status: 0, error: 'NETWORK', body: '' }, 'NETWORK'],
]) {
  test(`NetEase playback ${name} remains classified when cross-source recovery is exhausted`, () => {
    const p = source();
    let frame = respond(p, 'playback.resolve', playbackFallback(p), response);
    frame = finishFailedPlayback(p, frame, reply([]));
    terminal(frame, expected);
  });
}
for (const error of ['CANCELLED', 'PERMISSION_DENIED']) {
  test(`NetEase playback status-0 ${error} stops before cross-source matching`, () => {
    const p = source();
    terminal(respond(p, 'playback.resolve', playbackFallback(p), { status: 0, error }), error);
  });
}
test('an unavailable direct resource does not erase a GD HTTP 403 network failure', () => {
  const p = source();
  let frame = respond(p, 'playback.resolve', playbackFallback(p), reply({ code: 200, data: [] }));
  frame = finishFailedPlayback(p, frame, reply([]));
  terminal(frame, 'NETWORK');
});
for (const error of ['CANCELLED', 'PERMISSION_DENIED', 'VERIFICATION_REQUIRED']) {
  test(`cross-source playback stops after explicit ${error}`, () => {
    const p = source();
    const frame = respond(p, 'playback.resolve', playbackFallback(p), reply({ code: 200, data: [] }));
    assert.equal(frame.state.step, 'xsearch');
    terminal(respond(p, 'playback.resolve', frame, { status: 0, error }), error);
  });
}
test('the existing four-request segment budget continues before a fifth HTTP request', () => {
  const p = source();
  let frame = p['playback.resolve'](playbackArgs, context);
  const steps = [];
  let requests = 0;
  while (frame.request) {
    assert.ok(++requests <= 4, 'A fifth request must use source.continue');
    steps.push(frame.state.step);
    const data = frame.state.step === 'url' ? { url: '' } : frame.state.step === 'nurl' ? { code: 200, data: [] } :
      frame.state.step === 'xsearch' ? [{ id: 'jx-123', name: song.name, artist: ['颜人中'], source: 'joox' }] : { url: '' };
    frame = respond(p, 'playback.resolve', frame, reply(data));
  }
  assert.equal(requests, 4);
  assert.deepEqual(steps, ['url', 'nurl', 'xsearch', 'xurl']);
  terminal(frame, 'UNAVAILABLE');
  // The same pending-request path must retain the counter when a segment is already full.
  frame = p['playback.resolve'](playbackArgs, context);
  frame.state.seg = 4;
  frame = respond(p, 'playback.resolve', frame, blocked);
  assert.equal(frame.request, undefined);
  assert.equal(frame.hostEffect.type, 'source.continue');
  assert.equal(frame.continuation.pending.state.seg, 0);
  frame = p['playback.resolve']({ ...playbackArgs, $continuation: { state: frame.continuation, effect: { ok: true } } }, context);
  assert.equal(frame.state.step, 'nurl');
  assert.equal(frame.state.seg, 1);
});
for (const operation of ['catalog.search', 'playback.resolve']) {
  test(`${operation} never replays a cancelled continuation`, () => {
    const p = source(), args = operation === 'catalog.search' ? searchArgs : playbackArgs;
    let frame = p[operation](args, context);
    frame.state.seg = 4;
    frame = respond(p, operation, frame, blocked);
    assert.equal(frame.hostEffect.type, 'source.continue');
    terminal(p[operation]({ ...args, $continuation: { state: frame.continuation, effect: { ok: false, code: 'CANCELLED' } } }, context), 'CANCELLED');
  });
}
test('the bundle retains its identity and declares only the patch-version upgrade', () => {
  assert.equal(bundle.manifest.id, 'xyz.gdstudio.music');
  assert.equal(bundle.manifest.providerId, 'xyz.gdstudio.music');
  assert.equal(bundle.manifest.version, '1.6.1');
  assert.equal(bundle.manifest.apiVersion, 2);
});
