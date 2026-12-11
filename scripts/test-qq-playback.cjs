'use strict';
// Offline regressions load the distributed ZIP; no network or account files are used.
// Usage: node --test scripts/test-qq-playback.cjs
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { execFileSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const { readFileSync, mkdtempSync, rmSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { resolve, join } = require('node:path');
const vm = require('node:vm');
const root = resolve(__dirname, '..');
const asset = process.env.QQ_TEST_ASSET || join(root, 'app/src/main/assets/music-sources/qq-music.meisource');
const archive = JSON.parse(execFileSync('python3', ['-c',
  'import zipfile,json,sys;z=zipfile.ZipFile(sys.argv[1]);print(json.dumps({n:z.read(n).decode("utf-8") for n in z.namelist()}))', asset], { encoding: 'utf8' }));
const fixture = JSON.parse(readFileSync(join(root, 'app/src/androidTest/assets/source-plugin/qq-music/captured-detail.json'), 'utf8'));
delete fixture._capture;
const song = fixture.detail.data.track_info;
const reply = data => ({ status: 200, body: JSON.stringify(data) });
const rows = () => ['first-recording', 'second-recording'].map(id => ({
  id, name: song.title, artist: song.singer.map(artist => artist.name), source: 'joox',
}));
const resource = (overrides = {}) => ({
  url: 'https://stream.joox.com/offline-fixture.mp3', br: 320,
  size: song.interval * 320000 / 8, ...overrides,
});
function stable(value) {
  if (Array.isArray(value)) return value.map(stable);
  if (value && typeof value === 'object') return Object.fromEntries(Object.keys(value).sort().map(key => [key, stable(value[key])]));
  return value;
}
const sha256 = value => createHash('sha256').update(value).digest('hex');
function invocation(authenticated = false, quality = 'exhigh') {
  const sandbox = {};
  vm.createContext(sandbox);
  vm.runInContext(archive['index.js'], sandbox);
  const plugin = sandbox.sourcePlugin;
  const context = {
    apiVersion: 2, config: authenticated ? { cookie: 'uin=12345678; qqmusic_key=offline-fixture-key;' } : {},
    storage: {}, readOnlyStorage: true, device: { installationId: 'qq-offline-regression' },
    secureRandomBase64: Buffer.alloc(256, 42).toString('base64'),
  };
  const requests = [];
  function record(frame) {
    if (frame.request) {
      requests.push(frame.request);
      assert.ok(requests.length <= 4, 'One QQ invocation must not exceed the four-request host limit');
      if (frame.state.stage.startsWith('joox-')) {
        assert.equal(frame.request.timeoutMs, 4000);
        assert.equal(frame.request.errorResponse, true);
        assert.equal(frame.request.method, 'GET');
        assert.equal(new URL(frame.request.url).searchParams.get('source'), 'joox');
      }
    }
    return frame;
  }
  let current = record(plugin['playback.resolve']({ trackId: song.mid, quality }, context));
  return {
    requests,
    get frame() { return current; },
    respond(response) {
      current = record(plugin.onResponse('playback.resolve', response, current.state, context));
      return current;
    },
  };
}
function searchStage(options = {}) {
  const run = invocation(options.authenticated, options.quality);
  assert.equal(run.frame.state.stage, 'playback-detail');
  run.respond(reply(fixture));
  if (options.authenticated) {
    assert.equal(run.frame.state.stage, 'playback');
    run.respond(reply({ code: 0, playback: { code: 0, data: { retcode: 0, midurlinfo: [] } } }));
  }
  assert.equal(run.frame.state.stage, 'joox-search');
  assert.equal(new URL(run.frame.request.url).searchParams.get('name'), `${song.title} ${song.singer[0].name}`);
  return run;
}
function urlStage(options) {
  const run = searchStage(options);
  run.respond(reply(rows()));
  assert.equal(run.frame.state.stage, 'joox-url');
  assert.equal(run.frame.state.rest.length, 1, 'An alternative must exist to exercise stop-on-error');
  return run;
}
function terminal(run, response, expected) {
  const before = run.requests.length;
  const result = run.respond(response);
  assert.equal(result.error, expected);
  assert.equal(result.request, undefined, 'An error must not retry, lower quality, or change candidate');
  assert.equal(run.requests.length, before);
}

test('QQ 0.3.6 changes only the manifest version, retaining identity, permissions and account contract', () => {
  const manifest = JSON.parse(archive['manifest.json']);
  assert.equal(manifest.version, '0.3.6');
  delete manifest.version;
  assert.equal(sha256(JSON.stringify(stable(manifest))), '95fda7852f85b33ee425ab94a61d33ca9070469ad1c99444518d62e3af3c07ca');
  assert.deepEqual(Object.keys(archive).sort(), ['LICENSE', 'NOTICE', 'index.js', 'manifest.json']);
  assert.equal(sha256(archive.LICENSE), '3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986');
  assert.equal(sha256(archive.NOTICE), '739c1dbaa79fc85ac69e5335c490d51d4d716dfc4d76042bed10a8acb57b0d41');
});

const failures = [
  ...['NETWORK', 'TIMEOUT', 'CANCELLED', 'PERMISSION_DENIED'].map(code => [code, { status: 0, error: code, body: '' }, code]),
  ['unknown transport error', { status: 0, error: 'OTHER', body: '' }, 'INVALID_RESPONSE'],
  ['missing transport error', { status: 0, body: '' }, 'INVALID_RESPONSE'],
  ['HTTP 401', { status: 401, body: '<html>login</html>' }, 'AUTH_REQUIRED'],
  ['HTTP 403 challenge', { status: 403, body: '<html><title>Just a moment...</title></html>' }, 'VERIFICATION_REQUIRED'],
  ...[429, 500, 502, 503, 504, 599].map(status => [`HTTP ${status}`, { status, body: '<html>upstream unavailable</html>' }, 'NETWORK']),
  ['HTML success response', { status: 200, body: '<html>unexpected challenge</html>' }, 'INVALID_RESPONSE'],
  ['malformed JSON', { status: 200, body: '{' }, 'INVALID_RESPONSE'],
  ['empty body', { status: 200, body: '' }, 'INVALID_RESPONSE'],
  ['missing body', { status: 200 }, 'INVALID_RESPONSE'],
  ['null JSON', reply(null), 'INVALID_RESPONSE'],
  ['string JSON', reply('unexpected'), 'INVALID_RESPONSE'],
  ['number JSON', reply(1), 'INVALID_RESPONSE'],
];
for (const [stage, prepare] of [['search', searchStage], ['url', urlStage]]) {
  for (const [name, response, expected] of failures) {
    test(`JOOX ${stage}: ${name} is ${expected} and stops immediately`, () => terminal(prepare(), response, expected));
  }
}
test('JOOX search requires a list rather than treating a malformed envelope as no match', () => {
  terminal(searchStage(), reply({ items: rows() }), 'INVALID_RESPONSE');
});
test('JOOX URL requires an object rather than treating a malformed envelope as missing audio', () => {
  terminal(urlStage(), reply([]), 'INVALID_RESPONSE');
});
test('a successful empty JOOX search remains UNAVAILABLE', () => terminal(searchStage(), reply([]), 'UNAVAILABLE'));
test('a successful search with no matching recording remains UNAVAILABLE', () => {
  terminal(searchStage(), reply([{ id: 'unrelated', name: 'Unrelated title', artist: ['Another artist'], source: 'joox' }]), 'UNAVAILABLE');
});
test('anonymous playback resolves the same recording in three bounded requests', () => {
  const run = urlStage();
  const result = run.respond(reply(resource()));
  assert.equal(result.uri, resource().url);
  assert.equal(result.quality, 'exhigh');
  assert.equal(result.contentId, 'joox:first-recording:320');
  assert.equal(result.request, undefined);
  assert.equal(run.requests.length, 3);
});
test('standard playback reports the actual standard resource', () => {
  const run = urlStage({ quality: 'standard' });
  assert.equal(new URL(run.frame.request.url).searchParams.get('br'), '128');
  const result = run.respond(reply(resource({ br: 128, size: song.interval * 128000 / 8 })));
  assert.equal(result.quality, 'standard');
  assert.equal(run.requests.length, 3);
});
test('missing 320k audio may lower to 128k once and still stays within four requests', () => {
  const run = urlStage();
  run.respond(reply(resource({ size: 0 })));
  assert.equal(run.frame.state.stage, 'joox-url');
  assert.equal(new URL(run.frame.request.url).searchParams.get('br'), '128');
  assert.equal(new URL(run.frame.request.url).searchParams.get('id'), 'first-recording');
  assert.equal(run.requests.length, 4);
  const result = run.respond(reply(resource({ br: 128, size: song.interval * 128000 / 8 })));
  assert.equal(result.quality, 'standard');
  assert.equal(result.request, undefined);
});
test('a second transport failure after a quality downgrade stops without trying another candidate', () => {
  const run = urlStage();
  run.respond(reply(resource({ size: 0 })));
  terminal(run, { status: 0, error: 'TIMEOUT' }, 'TIMEOUT');
  assert.equal(run.requests.length, 4);
});
test('short previews are rejected for both candidates without exceeding the request budget', () => {
  const run = urlStage();
  run.respond(reply(resource({ size: 30 * 320000 / 8 })));
  assert.equal(run.frame.state.stage, 'joox-url');
  assert.equal(new URL(run.frame.request.url).searchParams.get('id'), 'second-recording');
  terminal(run, reply(resource({ size: 30 * 320000 / 8 })), 'UNAVAILABLE');
  assert.equal(run.requests.length, 4);
});
test('successful responses with no resource exhaust candidates once and remain UNAVAILABLE', () => {
  const run = urlStage();
  run.respond(reply({}));
  terminal(run, reply({}), 'UNAVAILABLE');
  assert.equal(run.requests.length, 4);
});
test('an authorized QQ fallback uses at most four requests even when its JOOX resource is absent', () => {
  const run = urlStage({ authenticated: true });
  assert.equal(run.requests.length, 4);
  terminal(run, reply({}), 'UNAVAILABLE');
});
for (const [name, response, expected] of [
  ['HTTP 401', { status: 401, body: '' }, 'AUTH_REQUIRED'],
  ['HTTP 403', { status: 403, body: '' }, 'AUTH_REQUIRED'],
  ['expired session', reply({ code: 1000 }), 'AUTH_REQUIRED'],
  ['expired nested session', reply({ code: 0, detail: { code: 1000 } }), 'AUTH_REQUIRED'],
  ['network failure', { status: 0, error: 'NETWORK' }, 'NETWORK'],
  ['request timeout', { status: 0, error: 'TIMEOUT' }, 'TIMEOUT'],
  ['cancelled operation', { status: 0, error: 'CANCELLED' }, 'CANCELLED'],
  ['permission denial', { status: 0, error: 'PERMISSION_DENIED' }, 'PERMISSION_DENIED'],
  ['invalid JSON', { status: 200, body: '<html>error</html>' }, 'INVALID_RESPONSE'],
]) {
  test(`anonymous QQ playback-detail: ${name} retains its cause without a JOOX request`, () => {
    const run = invocation(false);
    assert.equal(run.frame.state.stage, 'playback-detail');
    terminal(run, response, expected);
    assert.equal(run.requests.length, 1);
  });
}
for (const stage of ['playback-detail', 'playback']) {
  for (const error of ['CANCELLED', 'PERMISSION_DENIED']) {
    test(`QQ ${stage}: ${error} stops before any anonymous fallback`, () => {
      const run = invocation(true);
      if (stage === 'playback') run.respond(reply(fixture));
      terminal(run, { status: 0, error, body: '' }, error);
      assert.ok(run.requests.every(request => new URL(request.url).hostname.endsWith('.qq.com')));
    });
  }
  for (const [name, response] of [
    ['HTTP 401', { status: 401, body: '' }],
    ['HTTP 403', { status: 403, body: '' }],
    ['expired session', reply({ code: 1000 })],
    ['expired nested session', reply({ code: 0, [stage === 'playback' ? 'playback' : 'detail']: { code: 1000 } })],
  ]) {
    test(`QQ ${stage}: ${name} stops without anonymous JOOX retry`, () => {
      const run = invocation(true);
      if (stage === 'playback') run.respond(reply(fixture));
      assert.equal(run.frame.state.stage, stage);
      terminal(run, response, 'AUTH_EXPIRED');
      assert.ok(run.requests.every(request => new URL(request.url).hostname.endsWith('.qq.com')));
    });
  }
}
test('the final QQ archive can be reproduced byte for byte with the checked-in packer', () => {
  const temporary = mkdtempSync(join(tmpdir(), 'qq-repack-test-'));
  try {
    execFileSync('python3', ['-c',
      'import zipfile,sys;z=zipfile.ZipFile(sys.argv[1]);z.extractall(sys.argv[2])', asset, join(temporary, 'source')]);
    const output = join(temporary, 'qq-music.meisource');
    execFileSync('python3', [join(__dirname, 'repack-qq-source.py'), join(temporary, 'source'), output]);
    assert.deepEqual(readFileSync(output), readFileSync(asset));
  } finally { rmSync(temporary, { recursive: true, force: true }); }
});
