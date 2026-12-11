// 작업 읽기 401·403(NEXT 162) — 못 본 것을 '없음'으로 보이지 않고, 요청 주소·상태 숫자를 내지 않는다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const dg = require('../js/designer.js');
const wf = require('../js/workflow.js');

const src = function (name) { return fs.readFileSync(path.join(__dirname, '..', 'js', name), 'utf8'); };
const DENIED = '이 작업은 볼 수 있는 범위가 아닙니다.';

function res(status, body) {
  return function () {
    return Promise.resolve({ ok: status < 300, status: status, json: function () { return Promise.resolve(body); } });
  };
}

test('팀 로그 실패 문구: 403은 범위 문구, 401은 서버 detail, 그 밖은 숫자·주소 없는 안내', function () {
  assert.strictEqual(wf.logFailText(403, '이 작업을 볼 수 있는 사람이 아닙니다.'), DENIED);
  assert.strictEqual(wf.logFailText(401, '로그인이 필요합니다.'), '로그인이 필요합니다.');
  assert.strictEqual(wf.logFailText(401, { code: 'X', message: '사번을 확인하세요.' }), '사번을 확인하세요.');
  assert.strictEqual(wf.logFailText(401, undefined), '로그인이 필요합니다. 다시 로그인하세요.');
  [500, 404, undefined].forEach(function (s) {
    const t = wf.logFailText(s);
    assert.strictEqual(t, '로그를 불러오지 못했습니다. 잠시 뒤 카드를 다시 눌러 주세요.');
    assert.doesNotMatch(t, /\/tasks|\d{3}/);
  });
});

test('작업함 읽기: 401·403은 denied, 다른 실패는 정한 문구, 정상 빈 값은 오류 아님', async function () {
  assert.deepStrictEqual(await dg.readTask('/x', '실패', res(403, { detail: 'a' })), { data: null, denied: true, error: DENIED });
  assert.deepStrictEqual(await dg.readTask('/x', '실패', res(401, { detail: '로그인이 필요합니다.' })),
    { data: null, denied: true, error: '로그인이 필요합니다.' });
  assert.deepStrictEqual(await dg.readTask('/x', '실패', res(401, null)), { data: null, denied: true, error: '로그인이 필요합니다. 다시 로그인하세요.' });
  assert.deepStrictEqual(await dg.readTask('/x', '실패', res(500, null)), { data: null, denied: false, error: '실패' });
  assert.deepStrictEqual(await dg.readTask('/x', '실패', res(200, [])), { data: [], denied: false, error: '' });
});

test('받은 산출물: 안내 글이 있으면 없음 문구를 내지 않고, 정말 비었을 때만 낸다', function () {
  const box = {};
  dg.renderHandoff(box, null, DENIED);
  assert.ok(box.innerHTML.indexOf(DENIED) >= 0);
  assert.ok(box.innerHTML.indexOf('아직 받은 산출물이 없습니다.') < 0);
  dg.renderHandoff(box, { teams: [] }, '');
  assert.ok(box.innerHTML.indexOf('아직 받은 산출물이 없습니다.') >= 0);
});

test('작업물 목록: 안내 글이 있으면 없음 문구 대신 그 글만', function () {
  const had = global.document;
  global.document = { createElement: function () { return {}; } };
  try {
    const rows = [];
    const box = { appendChild: function (n) { rows.push(n.textContent); } };
    dg.renderFiles(box, [], null, DENIED);
    assert.deepStrictEqual(rows, [DENIED]);
    rows.length = 0;
    dg.renderFiles(box, [], null, '');
    assert.deepStrictEqual(rows, ['업로드한 작업물이 없습니다.']);
  } finally { global.document = had; }
});

test('배선(정적): 작업함 상세는 readTask로 읽고, 팀 로그는 요청 주소를 화면에 싣지 않는다', function () {
  const des = src('designer.js'), flow = src('workflow.js');
  assert.match(des, /designer\.readTask\(base \+ '\/handoff', PKG_FAIL\)/);
  assert.match(des, /designer\.readTask\(base \+ '\/files', FILES_FAIL\)/);
  assert.doesNotMatch(des, /r\.ok \? r\.json\(\) : \[\]/);
  assert.match(flow, /esc\(workflow\.logFailText\(e\.status, e\.detail\)\)/);
  assert.doesNotMatch(flow, /로그를 불러오지 못했습니다 — /);
});
