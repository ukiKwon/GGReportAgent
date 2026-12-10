'use strict';
// 제안서 작성 3단계 아래 [제출] 상자(12-07): 영업팀장 확인을 올리는 단추 — 상태 판정·마크업·실패 상자·오류 문구·배치·배선(정적).
// 서버 계약: view.proposal_submit = { status NONE|PENDING|SUBMITTED, submitted_on, pending_req_id, can_submit, can_cancel }, 키 없음·null 이면 상자를 그리지 않는다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
require('../js/proposalaccess.js');
const prep = require('../js/prep.js');

const ROOT = path.join(__dirname, '..');
function src(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n'); }
const PREP_SRC = src('js/prep.js');
const PA_SRC = src('js/proposalaccess.js');
const HTML = src('index.html');

function view(over) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', progress: { done: 1, total: 3 },
    assignees: [], tasks: [], open_request: null, viewer: { is_assignee: true } }, over || {});
}
function ps(over) { return Object.assign({ status: 'NONE', submitted_on: null, pending_req_id: null, can_submit: true, can_cancel: false, submit_block: null, approval_skip_available: false }, over || {}); }
function withSub(p, apprN, over) { return view(Object.assign({ proposal_submit: p, prep4: { apprN: apprN } }, over || {})); }
function box(p, apprN, m) { return pt.submitBoxHtml(m || {}, withSub(p, apprN)); }

test('submitOf: 키 없음·null·이상한 status 는 hidden(상자를 그리지 않음)', function () {
  assert.strictEqual(pt.submitOf(view(), { apprN: 1 }).state, 'hidden', '키 없음 = 서버 미적용');
  assert.strictEqual(pt.submitOf(view({ proposal_submit: null }), { apprN: 1 }).state, 'hidden', 'null = 열람 허가 경로');
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps({ status: 'REJECTED' }) }), { apprN: 1 }).state, 'hidden');
  assert.strictEqual(pt.submitOf(null, null).state, 'hidden');
});

test('submitOf: NONE — can_submit 거짓은 view, 참이면 품의 1건 이상 on·0건·모름 off', function () {
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps({ can_submit: false }) }), { apprN: 3 }).state, 'view');
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps() }), { apprN: 1 }).state, 'on');
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps() }), { apprN: 0 }).state, 'off');
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps() }), { apprN: -1 }).state, 'off', '품의 건수를 모르면 켜지 않는다');
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps() }), null).state, 'off');
});

test('submitOf: PENDING — can_cancel 참이고 pending_req_id 가 있을 때만 취소 가능, SUBMITTED 는 제출일', function () {
  const a = pt.submitOf(view({ proposal_submit: ps({ status: 'PENDING', pending_req_id: 'R9', can_cancel: true }) }), { apprN: 1 });
  assert.deepStrictEqual([a.state, a.reqId, a.canCancel], ['pending', 'R9', true]);
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps({ status: 'PENDING', pending_req_id: 'R9', can_cancel: false }) }), {}).canCancel, false);
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps({ status: 'PENDING', pending_req_id: null, can_cancel: true }) }), {}).canCancel, false);
  const d = pt.submitOf(view({ proposal_submit: ps({ status: 'SUBMITTED', submitted_on: '2026-12-07' }) }), {});
  assert.deepStrictEqual([d.state, d.at], ['done', '2026-12-07']);
  // 대기 중이면 can_submit 이 참이어도 대기가 먼저
  assert.strictEqual(pt.submitOf(view({ proposal_submit: ps({ status: 'PENDING', can_submit: true }) }), { apprN: 1 }).state, 'pending');
});

test('submitBoxHtml: 키 없음·null → 빈 문자열(화면 변화 없음)', function () {
  assert.strictEqual(pt.submitBoxHtml({}, view()), '');
  assert.strictEqual(pt.submitBoxHtml({}, view({ proposal_submit: null })), '');
});

test('submitBoxHtml: 켜짐 — [제안 준비완료] 단추, 사전 설명 문구 없음', function () {
  const h = box(ps(), 1);
  assert.ok(h.indexOf('data-act="sub-go"') > 0 && h.indexOf('class="pa-pri ts-sub-go"') > 0);
  assert.ok(h.indexOf('aria-disabled') < 0 && h.indexOf('aria-busy') < 0);
  assert.ok(h.indexOf('<p ') < 0 && h.indexOf('ts-note') < 0, '단추 옆·위에 설명 문구 없음');
  assert.ok(h.indexOf('>제안 준비완료</button>') > 0);
});

test('submitBoxHtml: 꺼짐(품의 0건)·누르는 중', function () {
  const off = box(ps(), 0);
  assert.ok(off.indexOf('data-act="sub-go"') > 0 && off.indexOf('aria-disabled="true"') > 0 && off.indexOf('<p ') < 0);
  const busy = box(ps(), 1, { sub: { busy: true } });
  assert.ok(busy.indexOf('aria-busy="true"') > 0 && busy.indexOf('aria-disabled="true"') > 0 && busy.indexOf('제출하는 중…') > 0);
});

test('submitBoxHtml: can_submit 거짓 → 한 줄 문구만(단추 없음)', function () {
  const h = box(ps({ can_submit: false }), 3);
  assert.ok(h.indexOf('아직 제출하지 않았습니다.') > 0 && h.indexOf('<button') < 0);
});

test('submitBoxHtml: 이사회 가결 전 요청을 막고 사유를 표시한다', function () {
  const h = box(ps({ can_submit: false, submit_block: 'BOARD_NOT_PASSED' }), 3);
  assert.match(h, /이사회 가결 후에 제출 결재를 요청할 수 있습니다/);
  assert.doesNotMatch(h, /data-act="sub-go"/);
  assert.match(pt.submitErrText(409, 'BOARD_NOT_PASSED'), /이사회 가결/);
});

test('submitBoxHtml: 영업팀장 확인 대기 — 한 줄 + (can_cancel 일 때만) [요청 취소]', function () {
  const on = box(ps({ status: 'PENDING', pending_req_id: 'R9', can_cancel: true }), 1);
  assert.ok(on.indexOf('id="ts-sub-state"') > 0 && on.indexOf('tabindex="-1"') > 0 && on.indexOf('영업팀장 확인 대기') > 0);
  assert.ok(on.indexOf('data-act="sub-cancel" data-req="R9"') > 0 && on.indexOf('>요청 취소</button>') > 0);
  assert.ok(on.indexOf('data-act="withdraw"') < 0 && on.indexOf('sub-go') < 0);
  const off = box(ps({ status: 'PENDING', pending_req_id: 'R9', can_cancel: false }), 1);
  assert.ok(off.indexOf('영업팀장 확인 대기') > 0 && off.indexOf('<button') < 0 && off.indexOf('sub-cancel') < 0);
  const nores = box(ps({ status: 'PENDING', pending_req_id: null, can_cancel: true }), 1);
  assert.ok(nores.indexOf('<button') < 0, 'req_id 없으면 취소 단추 없음');
  const wd = pt.submitBoxHtml({ withdrawing: true }, withSub(ps({ status: 'PENDING', pending_req_id: 'R9', can_cancel: true }), 1));
  assert.ok(wd.indexOf('data-act="sub-cancel"') > 0 && wd.indexOf('aria-disabled="true"') > 0, '취소하는 중에는 연속 누름 막음');
});

test('submitBoxHtml: 제출함 — ✓ + 제출일, 포커스 대상 id·tabindex, 단추 없음', function () {
  const h = box(ps({ status: 'SUBMITTED', submitted_on: '2026-12-07' }), 1);
  assert.ok(h.indexOf('제출함 · 2026-12-07') > 0 && h.indexOf('id="ts-sub-state"') > 0 && h.indexOf('tabindex="-1"') > 0);
  assert.ok(h.indexOf('ts-ck') > 0 && h.indexOf('<button') < 0);
  assert.ok(box(ps({ status: 'SUBMITTED', submitted_on: null }), 1).indexOf('제출함') > 0, '날짜가 없어도 죽지 않는다');
});

test('submitBoxHtml: 반려 상자·시연 건너뛰기는 그리지 않는다(서버가 반려 상태를 주지 않음)', function () {
  const all = ['켜짐', '꺼짐'].map(function () { return box(ps({ approval_skip_available: true }), 1); }).join('') + pt.submitBoxHtml({}, withSub(ps(), 1));
  assert.ok(all.indexOf('반려') < 0 && all.indexOf('ts-sub-rej') < 0 && all.indexOf('skip') < 0 && all.indexOf('건너') < 0);
  const css = HTML.indexOf('.ts-sub-rej');
  assert.ok(css < 0, 'CSS 도 없다');
});

test('submitErrHtml: 부족한 과정 2건 — 받은 순서, role=alert, 경고 아이콘, detail 은 " — " 뒤', function () {
  const h = pt.submitErrHtml({ missing: [{ code: 'A', label: '구비서류 준비', detail: '필수 8건 중 3건 준비' }, { code: 'B', label: '제안서 확정본' }] });
  assert.ok(h.indexOf('role="alert"') > 0 && h.indexOf('class="ts-ic"') > 0 && h.indexOf('id="ts-sub-err"') > 0);
  assert.ok(h.indexOf('제출하지 못했습니다. 아래 과정을 먼저 끝내세요.') > 0);
  assert.strictEqual((h.match(/<li>/g) || []).length, 2);
  assert.ok(h.indexOf('구비서류 준비') < h.indexOf('제안서 확정본'));
  assert.ok(h.indexOf('<span class="ts-sub-d"> — 필수 8건 중 3건 준비</span>') > 0);
  assert.ok(h.indexOf('제안서 확정본</li>') > 0, 'detail 없으면 뒤에 붙이지 않는다');
});

test('submitErrHtml: label·detail 이스케이프', function () {
  const evil = '<img src=x onerror=alert(1)>';
  const h = pt.submitErrHtml({ missing: [{ label: evil, detail: evil }] });
  assert.ok(h.indexOf('<img') < 0 && h.indexOf('&lt;img src=x onerror=alert(1)&gt;') > 0);
  assert.ok(pt.submitErrHtml({ err: evil }).indexOf('<img') < 0);
});

test('submitErrHtml: missing 이 있는데 label 이 하나도 없으면 일반 문구(빈 상자·무표시 금지)', function () {
  const h = pt.submitErrHtml({ missing: [{ code: 'A' }, { code: 'B', label: '  ' }, null] });
  assert.ok(h.indexOf('role="alert"') > 0 && h.indexOf(pt.T.p4.subFailGeneric) > 0 && h.indexOf('<li>') < 0 && h.indexOf('<ul>') < 0);
  // label 있는 항목만 목록에 — 없는 항목은 건너뜀
  const two = pt.submitErrHtml({ missing: [{ code: 'A' }, { code: 'B', label: '품의 자료' }] });
  assert.strictEqual((two.match(/<li>/g) || []).length, 1);
});

test('submitErrHtml: missing 없이 err 만 → 그 문장만, 둘 다 없으면 빈 문자열', function () {
  const h = pt.submitErrHtml({ missing: [], err: '권한 문구' });
  assert.ok(h.indexOf('권한 문구') > 0 && h.indexOf('<ul>') < 0);
  assert.strictEqual(pt.submitErrHtml({ missing: [], err: '' }), '');
  assert.strictEqual(pt.submitErrHtml(null), '');
});

test('submitBoxHtml: 실패 상자는 단추 아래, 단추에 aria-describedby', function () {
  const h = box(ps(), 1, { sub: { busy: false, missing: [{ label: '구비서류' }] } });
  assert.ok(h.indexOf('aria-describedby="ts-sub-err"') > 0);
  assert.ok(h.indexOf('data-act="sub-go"') < h.indexOf('id="ts-sub-err"'));
  assert.ok(box(ps(), 1).indexOf('aria-describedby') < 0);
});

test('submitErrText: 400·403·409 각 코드·404·네트워크', function () {
  const K = pt.T.p4;
  assert.strictEqual(pt.submitErrText(400, 'UI_ID_REQUIRED'), K.subErr400);
  assert.strictEqual(pt.submitErrText(400, 'APPROVER_NOT_RESOLVED'), K.subErr400);
  assert.ok(K.subErr400.indexOf('연결') < 0, '400 을 연결 끊김으로 안내하지 않는다');
  assert.strictEqual(pt.submitErrText(403, ''), K.subErrPerm);
  assert.strictEqual(pt.submitErrText(409, 'SUBMIT_INCOMPLETE'), K.subFailGeneric);
  assert.strictEqual(pt.submitErrText(409, 'SUBMIT_PENDING'), K.subErrGone);
  assert.strictEqual(pt.submitErrText(409, 'ALREADY_SUBMITTED'), K.subErrGone);
  assert.strictEqual(pt.submitErrText(409, ''), K.subErrGone);
  assert.strictEqual(pt.submitErrText(404, ''), K.subErrGone);
  assert.strictEqual(pt.submitErrText(undefined, ''), K.subErrNet);
  assert.strictEqual(pt.submitErrText(500, ''), K.subErrNet);
});

test('배치: p4ApprHtml — 품의 자료 목록 뒤·같은 구획(ts-sec) 안, 사전준비 전·CANCELLED 에서는 없음', function () {
  const files = '<div class="pp-files" data-kind="PROP_APPR">FILES</div>';
  const m = { apprFiles: files };
  const h = pt.p4ApprHtml(m, withSub(ps(), 1));
  assert.ok(h.indexOf('<h4 class="ts-sec-h">제안서 품의 자료</h4>' + files + '<div class="ts-sub">') === h.indexOf('<h4'), '</h4>+FILES 바로 뒤에 상자');
  assert.ok(h.indexOf('data-act="sub-go"') > h.indexOf('FILES'));
  assert.ok(h.indexOf('<div class="ts-sec">') === 0 && h.lastIndexOf('</div>') === h.length - 6 && (h.match(/class="ts-sec"/g) || []).length === 1, '같은 구획 안');
  ['CONFIRMED', 'OPEN_PENDING', 'CANCELLED'].forEach(function (s) {
    const x = pt.p4ApprHtml(m, withSub(ps(), 1, { state_cd: s }));
    assert.ok(x.indexOf('ts-sub') < 0 && x.indexOf('sub-go') < 0, s + ' 에서는 없음');
  });
  // 키 없음 → 구조는 예전과 같다(…</h4>FILES</div>)
  const old = pt.p4ApprHtml(m, view({ prep4: { apprN: 1 } }));
  assert.strictEqual(old, '<div class="ts-sec"><h4 class="ts-sec-h">제안서 품의 자료</h4>' + files + '</div>');
});

test('정적: prep.js 배선 — sub-go·sub-cancel 분기, /proposal-submit, busy 가드, 건 전환 시 비움, 성공·실패 포커스', function () {
  assert.ok(PREP_SRC.indexOf("case 'sub-go'") > 0 && PREP_SRC.indexOf("case 'sub-cancel'") > 0);
  assert.ok(PREP_SRC.indexOf("/proposal-submit'") > 0 && PREP_SRC.indexOf("ui('prep_detail', 'proposal_submit')") > 0);
  assert.ok(/S\.sub && S\.sub\.bid === id && S\.sub\.busy/.test(PREP_SRC), '연속 누름 가드');
  assert.ok(/S\.sc = null; S\.pd = null; S\.sub = null;/.test(PREP_SRC), 'resetSteps 가 건을 바꾸면 비움');
  assert.ok(PREP_SRC.indexOf('model.sub = S.sub && S.sub.bid === S.selected') > 0);
  assert.ok(PREP_SRC.indexOf("S.refocus = '#ts-sub-state'") > 0 && PREP_SRC.indexOf("S.refocus = '[data-act=\"sub-go\"]'") > 0);
  ['SUBMIT_PENDING', 'ALREADY_SUBMITTED', 'SUBMIT_INCOMPLETE'].forEach(function (c) { assert.ok(PREP_SRC.indexOf(c) > 0, c); });
  assert.ok(PREP_SRC.indexOf('subCancelOk') > 0, '요청 취소 성공 문구');
});

test('정적: onWithdraw — 기존 호출은 예전 문구·제목 포커스 그대로, 선택 인자일 때만 바꿈', function () {
  assert.ok(PREP_SRC.indexOf('function onWithdraw(reqId, o)') > 0);
  assert.ok(PREP_SRC.indexOf('x.okText || T.okWithdraw') > 0);
  assert.ok(PREP_SRC.indexOf("{ focusTitle: true, where: 'withdraw' }") > 0);
  assert.ok(PREP_SRC.indexOf("case 'withdraw': onWithdraw(t.getAttribute('data-req')); return;") > 0, '기존 호출부 그대로');
  assert.ok(prep.T.okWithdraw.indexOf('개설 신청을 회수했습니다') === 0);
  assert.ok(pt.T.p4.subCancelOk === '제출 요청을 취소했습니다.' && pt.T.p4.subCancelOk.indexOf('개설') < 0);
});

test('정적: proposalaccess.js 읽기 전용 잠금 KEEP_ACT 에 sub-go·sub-cancel 없음(→ 읽기 전용에서 단추가 지워짐)', function () {
  const line = PA_SRC.split('\n').filter(function (l) { return l.indexOf('const KEEP_ACT') >= 0; })[0] || '';
  assert.ok(line.length > 0);
  assert.ok(line.indexOf('sub-go') < 0 && line.indexOf('sub-cancel') < 0 && line.indexOf('withdraw') < 0);
});

test('정적: CSS — C2 규칙과 대기 줄만, 반려 상자 없음, 새 hex 없음', function () {
  ['.ts-sub {', '.ts-sub-done {', '.ts-sub-pend {', '.ts-sub-err {', '.ts-sub-h {', '.ts-sub-d {'].forEach(function (c) { assert.ok(HTML.indexOf(c) > 0, c); });
  const lines = HTML.split('\n').filter(function (l) { return /^\s*\.ts-sub[\w-]*[ ,.{:]/.test(l) || /^\s*\.ts-sub-err/.test(l); });
  assert.ok(lines.length >= 8);
  lines.forEach(function (l) { assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(l), '새 색 값 없음: ' + l); });
});
