'use strict';
// Offline tests execute the real bundled ZIP; all account values below are synthetic fixtures.
// Usage: node --test scripts/test-netease-discovery.cjs (requires python3).
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { execFileSync } = require('node:child_process');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { createHash } = require('node:crypto');
const vm = require('node:vm');
const root = resolve(__dirname, '..');
const asset = process.env.NETEASE_TEST_ASSET || resolve(root, 'app/src/main/assets/music-sources/netease.meisource');
const archive = JSON.parse(execFileSync('python3', ['-c',
  'import json,sys,zipfile;z=zipfile.ZipFile(sys.argv[1]);print(json.dumps({n:z.read(n).decode("utf-8") for n in z.namelist()}))', asset], { encoding: 'utf8' }));
const manifest = JSON.parse(archive['manifest.json']);
const plain = value => JSON.parse(JSON.stringify(value));
const reply = body => ({ status: 200, body: JSON.stringify(body) });
const playlist = (id = '123', extra = {}) => ({ id, name: 'Listener playlist', picUrl: 'http://p1.music.126.net/cover.jpg',
  copywriter: '为你推荐', playCount: 43210, trackCount: 24, creator: { userId: '88', nickname: 'Listener' }, ...extra });
function context(kind = 'anonymous') {
  const result = { config: {}, storage: {}, readOnlyStorage: true, device: { installationId: 'netease-discovery-regression' },
    secureRandomBase64: Buffer.alloc(256, 42).toString('base64') };
  if (kind === 'mobile' || kind === 'web') {
    result.config = { cookie: 'MUSIC_U=fixture-discovery-session; __csrf=fixture-csrf', sessionType: kind };
  } else if (kind === 'storage') {
    result.storage = { cookie: 'MUSIC_U=fixture-stored-session; __csrf=fixture-stored-csrf', sessionType: 'Mobile' };
  }
  return result;
}
function source() { const sandbox = {}; vm.createContext(sandbox); vm.runInContext(archive['index.js'], sandbox); return sandbox.sourcePlugin; }
function begin(p, params = {}, ctx = context()) { return p['feed.discover'](params, ctx); }
function respond(p, frame, body, ctx = context()) { return p.onResponse('feed.discover', reply(body), frame.state, ctx); }
function assertCategories(page) {
  assert.equal(page.categories[0].id, 'recommend');
  assert.equal(page.categories[0].title, '推荐');
  assert.equal(page.categories.find(value => value.id === '全部').title, '精选');
  for (const name of ['华语', '欧美', '日语', '韩语', '粤语', '流行', '摇滚', '民谣', '电子', '说唱', 'R&B/Soul',
    '古典', 'ACG', '影视原声', '学习', '工作', '放松', '夜晚', '轻音乐', '怀旧', '治愈']) {
    assert.equal(page.categories.find(value => value.id === name).title, name);
  }
  assert.equal(page.categories.find(value => value.id === 'charts').title, '排行榜');
  assert.equal(page.categories.length, 24);
  assert.equal(new Set(page.categories.map(value => value.id)).size, page.categories.length);
}
function assertRecommendation(frame) {
  assert.equal(frame.error, undefined);
  assert.equal(frame.request, undefined);
  const page = frame.result;
  assert.equal(page.sections.length, 1);
  assert.equal(page.sections[0].id, 'recommend');
  assert.equal(page.sections[0].title, '推荐歌单');
  assert.equal(page.sections[0].layout, 'PLAYLISTS');
  assert.ok(page.sections[0].items.every(value => value.type === 'playlist'));
  assert.equal(page.sections[0].cards, undefined);
  assert.equal(page.hasMore, false);
  assert.equal(page.nextCursor, null);
  assertCategories(page);
  return plain(page.sections[0].items.map(value => value.playlist));
}

for (const [name, params] of [['missing', {}], ['null', { categoryId: null }], ['empty', { categoryId: '' }],
  ['explicit', { categoryId: 'recommend' }]]) {
  test(`${name} recommendation category uses the official public endpoint`, () => {
    const p = source(), ctx = context(), frame = begin(p, params, ctx);
    assert.equal(frame.request.url, 'https://interface.music.163.com/api/personalized/playlist');
    assert.equal(frame.request.method, 'POST');
    assert.equal(frame.request.sdk, 'netease.transport');
    assert.equal(frame.request.sdkConfig.mode, 'api');
    assert.deepEqual(plain(JSON.parse(frame.request.body)), { limit: 30, total: true, n: 1000 });
    const rows = assertRecommendation(respond(p, frame, { code: 200, result: [playlist()] }, ctx));
    assert.equal(rows[0].playlistId, '123');
    assert.equal(rows[0].artworkUrl, 'https://p1.music.126.net/cover.jpg');
    assert.equal(rows[0].creatorName, 'Listener');
    assert.equal(rows[0].subtitle, '为你推荐');
    assert.equal(rows[0].playCount, 43210);
    assert.equal(rows[0].trackCount, 24);
    assert.deepEqual(plain(rows[0].editableActions), []);
  });
}
for (const kind of ['anonymous', 'mobile', 'web', 'storage']) {
  test(`${kind} request retains its original account context without a preliminary login`, () => {
    const p = source(), ctx = context(kind), frame = begin(p, { categoryId: 'recommend' }, ctx);
    assert.equal(frame.error, undefined);
    assert.match(frame.request.url, /\/api\/personalized\/playlist$/);
    const cookie = frame.request.headers.Cookie;
    if (kind === 'anonymous') assert.doesNotMatch(cookie, /MUSIC_U=/);
    else assert.match(cookie, new RegExp(kind === 'storage' ? 'MUSIC_U=fixture-stored-session' : 'MUSIC_U=fixture-discovery-session'));
    assertRecommendation(respond(p, frame, { code: 200, result: [playlist()] }, ctx));
    assert.deepEqual(ctx.config, context(kind).config);
    assert.deepEqual(ctx.storage, context(kind).storage);
  });
}
test('recommendations stay single-page and respect limit even when server advertises more', () => {
  const p = source(), frame = begin(p, { limit: 2, offset: 30, cursor: 'stale-highquality-cursor' });
  assert.equal(JSON.parse(frame.request.body).limit, 2);
  assert.equal(JSON.parse(frame.request.body).lasttime, undefined);
  assert.equal(JSON.parse(frame.request.body).offset, undefined);
  const rows = assertRecommendation(respond(p, frame, { code: 200, result: [playlist('1'), playlist('2'), playlist('3')], more: true, lasttime: 999 }));
  assert.deepEqual(rows.map(value => value.playlistId), ['1', '2']);
});
test('recommendations do not invent official creators or ownership', () => {
  const p = source(), ctx = context('mobile'); ctx.account = { userId: '99' };
  const rows = assertRecommendation(respond(p, begin(p, {}, ctx), { code: 200, result: [playlist('1'), playlist('2', { creator: undefined })] }, ctx));
  assert.equal(rows[0].creatorName, 'Listener');
  assert.equal(rows[1].creatorName, '');
  assert.ok(rows.every(value => value.editableActions.length === 0));
});
for (const [name, params, category] of [['精选', { categoryId: '全部' }, '全部'], ['genre', { categoryId: '华语' }, '华语'],
  ['opaque category fallback', { categoryId: 'not-a-category' }, '全部']]) {
  test(`${name} keeps the original highquality endpoint and cursor pagination`, () => {
    const p = source(), ctx = context('mobile'), frame = begin(p, { ...params, limit: 3 }, ctx);
    assert.equal(frame.request.url, 'https://interface.music.163.com/api/playlist/highquality/list');
    assert.match(frame.request.headers.Cookie, /MUSIC_U=fixture-discovery-session/);
    assert.deepEqual(plain(JSON.parse(frame.request.body)), { cat: category, limit: 3, lasttime: '0', total: true });
    const page = respond(p, frame, { code: 200, playlists: [playlist('10')], more: true, lasttime: 1765851334000 }, ctx).result;
    assertCategories(page);
    assert.equal(page.hasMore, true);
    assert.equal(page.nextCursor, '1765851334000');
    assert.equal(page.sections[0].id, `playlists-${category}`);
    const second = begin(p, { ...params, limit: 3, offset: 3, cursor: page.nextCursor }, ctx);
    assert.equal(JSON.parse(second.request.body).lasttime, page.nextCursor);
    const end = respond(p, second, { code: 200, playlists: [playlist('11')], more: false }, ctx).result;
    assert.equal(end.hasMore, false);
    assert.equal(end.nextCursor, null);
  });
}
test('charts remain a public playlist feed with all categories available', () => {
  const p = source(), frame = begin(p, { categoryId: 'charts' });
  assert.equal(frame.request.url, 'https://interface.music.163.com/api/toplist');
  const page = respond(p, frame, { code: 200, list: [playlist('42')] }).result;
  assertCategories(page);
  assert.equal(page.sections[0].id, 'charts');
  assert.equal(page.sections[0].items[0].playlist.playlistId, '42');
  assert.equal(page.hasMore, false);
});
for (const [name, cursor] of [['repeat', '123'], ['missing', undefined], ['invalid', 'bad']]) {
  test(`highquality ${name} continuation is rejected`, () => {
    const p = source(), frame = begin(p, { categoryId: '全部', cursor: '123' });
    const result = respond(p, frame, { code: 200, playlists: [playlist()], more: true, lasttime: cursor });
    assert.equal(result.error, 'INVALID_RESPONSE');
    assert.equal(result.request, undefined);
  });
}
test('highquality rejects invalid request cursors before network work', () => {
  const frame = begin(source(), { categoryId: '华语', cursor: 'not-a-timestamp' });
  assert.equal(frame.error, 'INVALID_RESPONSE');
  assert.equal(frame.request, undefined);
});
test('raw JSON preserves 64-bit playlist IDs exactly and deduplicates number/string forms', () => {
  const p = source(), frame = begin(p);
  const result = p.onResponse('feed.discover', { status: 200, body: '{"code":200,"result":[{"id":9223372036854775806,"name":"Long"},{"id":"9223372036854775806","name":"Duplicate"},{"id":"456","name":"Next"}]}' }, frame.state, context());
  const rows = assertRecommendation(result);
  assert.deepEqual(rows.map(value => value.playlistId), ['9223372036854775806', '456']);
  assert.equal(rows[0].title, 'Long');
});
test('malformed playlist rows are filtered before deduplication and limit', () => {
  const p = source(), frame = begin(p, { limit: 3 });
  const rows = assertRecommendation(respond(p, frame, { code: 200, result: [null, [], 'bad', {}, playlist('0'),
    playlist('-1'), playlist('1.5'), playlist('12345678901234567890'), playlist({ id: '1' }), playlist(true),
    playlist('1', { name: null }), playlist('1', { name: 123 }), playlist('1', { name: '   ' }),
    playlist('1', { name: {} }), playlist('1', { name: ' '.repeat(1001) + 'Hidden title' }), playlist('1'), playlist(1, { name: 'Duplicate' }), playlist('2'), playlist('3')] }));
  assert.deepEqual(rows.map(value => value.playlistId), ['1', '2', '3']);
});
test('unsafe already-parsed numeric IDs are never silently rounded into playlist routes', () => {
  const p = source(), frame = begin(p);
  const result = p.onResponse('feed.discover', { status: 200, body: { code: 200, result: [playlist(9007199254740992), playlist('9007199254740993')] } }, frame.state, context());
  assert.deepEqual(assertRecommendation(result).map(value => value.playlistId), ['9007199254740993']);
});
for (const [name, rows] of [['empty', []], ['all malformed', [null, {}, playlist('bad')]]]) {
  test(`${name} result is a successful empty recommendation page`, () => {
    const p = source(), frame = begin(p);
    assert.equal(assertRecommendation(respond(p, frame, { code: 200, result: rows })).length, 0);
  });
}
for (const [name, body] of [['missing result', { code: 200 }], ['null result', { code: 200, result: null }],
  ['object result', { code: 200, result: {} }], ['missing code', { result: [] }], ['boolean code', { code: true, result: [] }],
  ['array code', { code: [200], result: [] }], ['other success code', { code: 201, result: [] }], ['array envelope', []], ['null envelope', null]]) {
  test(`${name} is rejected rather than treated as an empty success`, () => {
    const p = source(), result = respond(p, begin(p), body);
    assert.equal(result.error, 'INVALID_RESPONSE');
    assert.equal(result.request, undefined);
  });
}
for (const [name, response, expected] of [
  ['malformed JSON', { status: 200, body: '<html>error</html>' }, 'INVALID_RESPONSE'],
  ['HTTP 503', { status: 503, body: 'unavailable' }, 'NETWORK'],
  ['HTTP 401', { status: 401, body: '' }, 'AUTH_EXPIRED'],
  ['HTTP 403', { status: 403, body: '' }, 'AUTH_EXPIRED'],
  ['expired account', reply({ code: 301 }), 'AUTH_EXPIRED'],
  ['forbidden API', reply({ code: 403 }), 'AUTH_EXPIRED'],
  ['upstream API error', reply({ code: 500 }), 'UNAVAILABLE'],
  ['timeout', { status: 0, error: 'TIMEOUT', body: '' }, 'NETWORK'],
]) {
  test(`${name} is surfaced once without third-party or anonymous retry`, () => {
    const p = source(), ctx = context('mobile'), frame = begin(p, {}, ctx);
    const result = p.onResponse('feed.discover', response, frame.state, ctx);
    assert.equal(result.error, expected);
    assert.equal(result.request, undefined);
    assert.deepEqual(ctx.config, context('mobile').config);
  });
}
test('string API code 200 remains compatible', () => {
  const p = source(); assertRecommendation(respond(p, begin(p), { code: '200', result: [] }));
});
test('home still starts its original official homepage endpoint', () => {
  const p = source(), frame = p['feed.home']({}, context());
  assert.equal(frame.request.url, 'https://interface3.music.163.com/eapi/link/page/rcmd/resource/show');
  assert.equal(frame.state.step, 'home');
});
test('shipped plugin version and archive fingerprint agree with the provisioner', () => {
  assert.equal(manifest.id, 'org.meilox.source.netease');
  assert.equal(manifest.providerId, 'netease');
  assert.equal(manifest.version, '0.1.18+yuyin.3');
  assert.deepEqual(Object.keys(archive).sort(), ['LICENSE', 'NOTICE', 'index.js', 'manifest.json']);
  const path = resolve(root, 'app/src/main/java/com/ljyh/mei/source/script/BundledSourceProvisioner.kt');
  const pin = readFileSync(path, 'utf8').match(/NETEASE_SHA256\s*=\s*"([0-9a-f]{64})"/)[1];
  assert.equal(createHash('sha256').update(readFileSync(asset)).digest('hex'), pin);
});
