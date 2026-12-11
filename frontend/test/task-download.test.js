const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const dg = require('../js/designer.js');

const src = function (name) { return fs.readFileSync(path.join(__dirname, '..', 'js', name), 'utf8'); };

function fakeEnv(response) {
  const log = { urls: [], clicked: [], revoked: [] };
  const env = {
    fetch: function (url) { log.urls.push(url); return response(); },
    URL: {
      createObjectURL: function () { return 'blob:x'; },
      revokeObjectURL: function (u) { log.revoked.push(u); },
    },
    document: {
      createElement: function () {
        const a = { click: function () { log.clicked.push({ href: a.href, download: a.download }); }, remove: function () {} };
        return a;
      },
      body: { appendChild: function () {} },
    },
    setTimeout: function (fn) { fn(); },
  };
  return { env: env, log: log };
}

function fail(status, body) {
  return function () {
    return Promise.resolve({ ok: false, status: status, json: function () { return Promise.resolve(body); } });
  };
}

test('내려받기: fetch로 받아 파일 이름 그대로 저장한다', async function () {
  const f = fakeEnv(function () { return Promise.resolve({ ok: true, blob: function () { return Promise.resolve({}); } }); });
  const errors = [];
  await dg.downloadFile('t 1', '제안서 #2.pptx', function (t) { errors.push(t); }, f.env);
  assert.deepStrictEqual(f.log.urls, ['/tasks/t%201/files/' + encodeURIComponent('제안서 #2.pptx')]);
  assert.deepStrictEqual(f.log.clicked, [{ href: 'blob:x', download: '제안서 #2.pptx' }]);
  assert.deepStrictEqual(f.log.revoked, ['blob:x']);
  assert.deepStrictEqual(errors, []);
});

test('내려받기 실패(401·403·404): 서버 문구를 보여 주고 저장하지 않는다', async function () {
  const cases = [
    [401, { detail: '로그인이 필요합니다.' }, '로그인이 필요합니다.'],
    [403, { detail: { code: 'FORBIDDEN', message: '볼 권한이 없습니다.' } }, '볼 권한이 없습니다.'],
    [404, null, '파일을 내려받지 못했습니다. (404)'],
  ];
  for (const c of cases) {
    const f = fakeEnv(fail(c[0], c[1]));
    const errors = [];
    await dg.downloadFile('t1', 'a.pdf', function (t) { errors.push(t); }, f.env);
    assert.deepStrictEqual(errors, [c[2]]);
    assert.deepStrictEqual(f.log.clicked, []);
  }
});

test('내려받기: 연결 실패는 연결 문구', async function () {
  const f = fakeEnv(function () { return Promise.reject(new TypeError('Failed to fetch')); });
  const errors = [];
  await dg.downloadFile('t1', 'a.pdf', function (t) { errors.push(t); }, f.env);
  assert.deepStrictEqual(errors, ['파일을 내려받지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 시도하세요.']);
});

test('배선(정적): 결재함·작업함은 window.open 대신 downloadFile 을 쓴다', function () {
  const ap = src('approvals.js'), des = src('designer.js');
  assert.ok(ap.indexOf('window.open(') < 0 && des.indexOf('window.open(') < 0);
  assert.match(ap, /designer\.downloadFile\(row\.taskId, a\.dataset\.name/);
  assert.match(des, /designer\.downloadFile\(a\.dataset\.task, a\.dataset\.name/);
  assert.match(des, /designer\.downloadFile\(selectedId, a\.dataset\.name/);
});
