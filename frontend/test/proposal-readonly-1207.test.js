'use strict';
// 제안서 담당자 2구간 읽기만(A)·허가 열람 view_basis(B) — 사용자 12-07, NEXT 150
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pa = require('../js/proposalaccess.js');
const pt = require('../js/preptask.js');
const prep = require('../js/prep.js');

const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
function item(o) { return Object.assign({ item_id: 11, position: 1, name: '사업자등록증', kind_cd: 'REQ', group_name: null, memo: null, form_note: null, copies_text: '각 1부',
  src_cd: 'EXTRACT', src_attach_id: 7, src_page: 3, src_run_id: 5, rev_no: 1, status: 'MISSING', checked: false, unused: false, na_reason_cd: null }, o || {}); }
function list(o) { const items = [item()]; return Object.assign({ bid_case_id: 'B1', can_edit: true, edit_block: null, items: items, unused_items: [],
  summary: { listed: 1, unused_total: 0, req_total: 1, req_ready: 0, opt_total: 0, opt_ready: 0, na_total: 0 }, limits: { max_items: 50, items_left: 49, max_rows: 100, rows_left: 99 },
  na_reasons: [], import: { base_run_id: 5, last_run: null, notice_count: 1, new_notice: false, auto_ready: false, notes: [], source_files: { 7: 'a.pdf' } } }, o || {}); }
function st(d) { return { state: 'ok', status: 0, d: d, open: {}, src: null, line: '', lineErr: false, importing: false, busy: {}, openItem: 0, unusedOpen: false }; }
const CTX = { marked: 'NONE', ended: false };
const ASSIGNEE = { can_edit: false, can_check: false, edit_block: 'NOT_ASSIGNEE', import: null, view_basis: 'PROPOSAL_ASSIGNEE' };

test('sdModel.canCheck: can_check가 없는 옛 응답은 can_edit로 대체, 있으면 그 값', function () {
  assert.strictEqual(pt.sdModel(list({ can_edit: true })).canCheck, true);
  assert.strictEqual(pt.sdModel(list({ can_edit: false })).canCheck, false);
  assert.strictEqual(pt.sdModel(list({ can_edit: true, can_check: false })).canCheck, false);
  assert.strictEqual(pt.sdModel(list({ can_edit: false, can_check: true })).canCheck, true);
  assert.strictEqual(pt.sdModel(list({ can_edit: true, can_check: null })).canCheck, true);
});

test('담당자 응답(can_edit·can_check false, import null, view_basis PROPOSAL_ASSIGNEE): 쓰기 단추·체크칸·원문 단추가 없고 표는 그대로', function () {
  const h = pt.submitDocsHtml(st(list(ASSIGNEE)), CTX);
  ['data-act="sd-import"', 'data-act="sd-add"', 'data-act="sd-row-add"', 'type="checkbox"', 'data-act="sd-orig"', 'sd-row'].forEach(function (s) { assert.ok(h.indexOf(s) < 0, s + ' 없음'); });
  assert.ok(h.indexOf('사업자등록증') > 0 && h.indexOf('목록과 체크는 이 건의 담당 영업이 합니다.') > 0);
});

test('회귀: 담당 아닌 영업 같은 읽기 열람자(view_basis 없음, can_edit false)는 원문 단추가 그대로 있다', function () {
  const h = pt.submitDocsHtml(st(list({ can_edit: false, edit_block: 'NOT_ASSIGNEE' })), CTX);
  assert.ok(h.indexOf('data-act="sd-orig"') > 0 && h.indexOf('data-act="sd-import"') < 0 && h.indexOf('type="checkbox"') < 0);
});

test('회귀: 옛 응답(can_edit true, can_check 없음)은 체크칸·가져오기·추가 단추가 그대로', function () {
  const h = pt.submitDocsHtml(st(list()), CTX);
  assert.ok(h.indexOf('data-act="sd-check"') > 0 && h.indexOf('data-act="sd-import"') > 0 && h.indexOf('data-act="sd-add"') > 0);
});

test('lockLevel: 담당자는 열린 구간이 WRITE여도 READ, NONE은 그대로, 영업 담당 WRITE는 그대로', function () {
  const mk = function (basis, sec) { return pa.parseAccess({ access: { basis: basis, sections: sec, view_requests: null, proposal_assign: null } }); };
  const a = mk('PROPOSAL_ASSIGNEE', { prep: 'NONE', proposal: 'WRITE', after: 'READ' });
  assert.strictEqual(pa.lockLevel(a, 'prep'), 'READ');    // sections.proposal WRITE → READ
  assert.strictEqual(pa.lockLevel(a, 'bid'), 'NONE');     // sections.prep NONE 유지
  assert.strictEqual(pa.lockLevel(a, 'agree'), 'READ');   // sections.after READ 유지
  const s = mk('SALES_ASSIGNEE', { prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' });
  assert.strictEqual(pa.lockLevel(s, 'prep'), 'WRITE');
  assert.strictEqual(pa.lockLevel(null, 'prep'), '');
  assert.strictEqual(pa.level(a, 'prep'), 'WRITE', 'level()은 바꾸지 않는다(roHtml 문구 보호)');
});

function node(attrs, tag) {
  const n = { tagName: tag, attrs: attrs || {}, parentNode: null, classList: { contains: function () { return false; } }, type: (attrs || {}).type || '',
    getAttribute: function (k) { return k in n.attrs ? n.attrs[k] : null; } };
  return n;
}
function fakeBox(removed) {
  const b = [node({ 'data-act': 'upload' }, 'BUTTON'), node({ 'data-act': 'download' }, 'BUTTON'), node({ 'data-act': 'mark' }, 'BUTTON')];
  b.forEach(function (x) { x.parentNode = { removeChild: function (y) { removed.push(y.attrs['data-act']); } }; });
  const body = { querySelectorAll: function (sel) { return sel === 'button' ? b : []; } };
  return { querySelector: function (s) { return s === '#ts-body' ? body : null; } };
}

test('afterPaint: 담당자(WRITE 응답)는 쓰기 단추가 지워지고 download는 남는다. 영업 담당은 그대로', function () {
  const acc = pa.parseAccess({ access: { basis: 'PROPOSAL_ASSIGNEE', sections: { prep: 'NONE', proposal: 'WRITE', after: 'NONE' }, view_requests: null, proposal_assign: null } });
  const rm = [];
  pa.afterPaint(fakeBox(rm), acc, 'prep');
  assert.deepStrictEqual(rm, ['upload', 'mark']);
  const rm2 = [];
  pa.afterPaint(fakeBox(rm2), pa.parseAccess({ access: { basis: 'SALES_ASSIGNEE', sections: { prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, view_requests: null, proposal_assign: null } }), 'prep');
  assert.deepStrictEqual(rm2, []);
});

// NEXT 165 ① — 새로 확정한 건의 확정자는 아직 담당이 아니라 READ다. 서버가 허용한 담당 배정 단추는 남긴다.
function lockedActs(basis, viewer, assign) {
  const acc = pa.parseAccess({ access: { basis: basis, sections: { prep: basis === 'PROPOSAL_ASSIGNEE' ? 'WRITE' : 'READ', proposal: 'READ', after: 'READ' }, view_requests: null, proposal_assign: assign || null } });
  const kept = ['prep-start-open', 'open-request-open', 'withdraw', 'assignee-change', 'pa-add-open', 'pa-asg-rel', 'pd-save', 'mark'];
  const btns = kept.map(function (a) { return node({ 'data-act': a }, 'BUTTON'); });
  const left = kept.slice();
  btns.forEach(function (x) { x.parentNode = { removeChild: function (y) { left.splice(left.indexOf(y.attrs['data-act']), 1); } }; });
  const body = { querySelectorAll: function (sel) { return sel === 'button' ? btns : []; } };
  pa.afterPaint({ querySelector: function () { return body; } }, acc, 'bid', { viewer: viewer });
  return left;
}

test('읽기 전용이어도 담당 배정 권한(서버 값)이 있는 단추는 남는다(NEXT 165 ①)', function () {
  assert.deepStrictEqual(lockedActs('SALES_DEPT_READ', { can_start_prep: true }), ['prep-start-open']);
  assert.deepStrictEqual(lockedActs('SALES_DEPT_READ', { can_request_open: true }), ['open-request-open']);
  assert.deepStrictEqual(lockedActs('SALES_DEPT_READ', { can_withdraw_open: true }), ['withdraw']);
  assert.deepStrictEqual(lockedActs('SALES_LEAD', { can_start_prep: true }, { enabled: true }), ['prep-start-open', 'assignee-change', 'pa-add-open', 'pa-asg-rel']);
});

test('읽기 전용 열람자(권한 값 없음)에게는 배정 단추가 계속 숨는다', function () {
  const no = { can_start_prep: false, can_request_open: false, can_withdraw_open: false };
  ['SALES_DEPT_READ', 'HEAD', 'DEPT_HEAD', 'PROPOSAL_ASSIGNEE'].forEach(function (b) {
    assert.deepStrictEqual(lockedActs(b, no, { enabled: false, reason: 'NOT_OPENING_TEAM' }), [], b);
  });
});

test('afterPaintGrant: view_basis가 허가면 access 없이도 잠그고, 아니면 그대로', function () {
  const rm = [];
  pa.afterPaintGrant(fakeBox(rm), { view_basis: 'PROPOSAL_GRANT_PREP' });
  assert.deepStrictEqual(rm, ['upload', 'mark']);
  const rm2 = [];
  pa.afterPaintGrant(fakeBox(rm2), { view_basis: 'PROPOSAL_ASSIGNEE' }, { basis: 'PROPOSAL_ASSIGNEE' }); pa.afterPaintGrant(fakeBox(rm2), {}); pa.afterPaintGrant(fakeBox(rm2), null);
  assert.deepStrictEqual(rm2, [], 'acc 가 있으면 afterPaint(lockLevel)가 맡는다 — 여기서 서버가 허용한 단추를 지우지 않는다');
  const rm3 = [];
  pa.afterPaintGrant(fakeBox(rm3), { view_basis: 'PROPOSAL_ASSIGNEE' });   // 12-12 qa F5: 접근 응답이 없으면 담당자 2구간도 읽기 전용
  assert.deepStrictEqual(rm3, ['upload', 'mark']);
});

test('nobidOf: 허가 열람(view_basis)이면 알림이 있어도 null, 서버가 null을 줘도 null, 일반은 그대로', function () {
  const n = { applicable: true, mode: 'popup', can_ack: true, round_seq: 1, rev_no: 1 };
  assert.strictEqual(prep.nobidOf({ view_basis: 'PROPOSAL_GRANT_PREP', nobid_notice: n }), null);
  assert.strictEqual(prep.nobidPopup({ view_basis: 'PROPOSAL_GRANT_PREP', nobid_notice: n }), false);
  assert.strictEqual(prep.nobidOf({ view_basis: 'PROPOSAL_GRANT_PREP', nobid_notice: null }), null);
  assert.strictEqual(prep.nobidOf({ nobid_notice: n }), n);
});

test('사번 null·open_request null·nobid_notice null 상세도 caseHtml이 깨지지 않는다', function () {
  const v = { bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', progress: { done: 1, total: 3 },
    view_basis: 'PROPOSAL_GRANT_PREP', open_request: null, nobid_notice: null, confirmed_by: { emp_no: null, name: '한확정' }, confirmed_at: '2026-12-07T10:00:00',
    assignees: [{ emp_no: null, name: '1대리' }],
    tasks: [{ task_cd: 'T3', name: '수익성', kind_cd: 'REQUIRED', judge_cd: 'FACT', state: 'DONE', done_by: { emp_no: null, name: '이완료' }, done_at: '2026-12-07T09:00:00', can_check: false }],
    viewer: { is_assignee: false, is_head: false, can_upload: false } };
  const idx = pt.STEPS.map(function (s) { return s.id; }).indexOf('START');   // 1구간(열람 허가가 연 구간) 단계 — 2구간은 아래 시험에서 가려진다(qa P2-5)
  const h = pt.caseHtml({ view: v, history: [], attach: null, role: '전산팀', meEmp: '9', row: null, marks: [], rowState: 'none', idx: idx, markBusy: {}, access: null });
  assert.ok(typeof h === 'string' && h.indexOf('ts-detail') > 0);
  assert.ok(h.indexOf('[object Object]') < 0 && h.indexOf('null') < 0);
});

test('grantVeil·caseHtml(qa P2-5): 1구간 열람 허가 + access null 이면 2구간 단계 본문(배정 상자·제출서류·확정본 표·품의 자료)을 그리지 않고 가리개만', function () {
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_GRANT_PREP' }, 'prep'), true);
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_GRANT_PREP' }, 'bid'), false, '1구간은 그대로');
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_ASSIGNEE' }, 'prep'), false);
  assert.strictEqual(pa.grantVeil({}, 'prep'), false);
  assert.strictEqual(pa.grantVeil(null, 'prep'), false);
  const v = { bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', progress: { done: 1, total: 3 }, view_basis: 'PROPOSAL_GRANT_PREP',
    open_request: null, assignees: [{ emp_no: '1', name: '1대리' }], tasks: [], viewer: { is_assignee: false, is_head: false, can_upload: false } };
  ['PREP_PLAN', 'PREP_WRITE', 'PREP_APPR', 'PT'].forEach(function (id) {
    const idx = pt.STEPS.map(function (s) { return s.id; }).indexOf(id);
    const h = pt.caseHtml({ view: v, history: [], attach: null, role: '전산팀', meEmp: '9', row: null, marks: [], rowState: 'none', idx: idx, markBusy: {}, access: null, pd: { state: 'ok', d: { can_edit: true, steps: [] } } });
    assert.ok(h.indexOf('id="pa-veil"') > 0 && h.indexOf('이 구간의 상세 내용은 확인할 수 없습니다.') > 0, id + ' — 가리개');
    ['pa-assign', 'pa-due', 'pd-date', 'class="ts-sec sd"', 'class="ts-body"', 'ts-detail', 'pa-tbl', 'data-act="pa-view"'].forEach(function (x) {
      assert.ok(h.indexOf(x) < 0, id + ' — ' + x + ' 없음');
    });
  });
});

test('wantPlanDue(qa P2-3): 1단계(PREP_PLAN)를 열었을 때만, 허가 열람·2구간 NONE 은 부르지 않는다', function () {
  const some = { sections: { prep: 'WRITE', proposal: 'WRITE', after: 'NONE' } };
  assert.strictEqual(prep.wantPlanDue({ state_cd: 'IN_PROGRESS' }, 'PREP_PLAN', null), true, '응답 없음 = 지금 그대로');
  assert.strictEqual(prep.wantPlanDue({ state_cd: 'IN_PROGRESS' }, 'PREP_PLAN', some), true);
  ['START', 'PREP_WRITE', 'PREP_APPR', 'PT', 'PROFIT', ''].forEach(function (id) { assert.strictEqual(prep.wantPlanDue({ state_cd: 'IN_PROGRESS' }, id, some), false, id + ' — 다른 단계'); });
  assert.strictEqual(prep.wantPlanDue({ view_basis: 'PROPOSAL_GRANT_PREP' }, 'PREP_PLAN', some), false);
  assert.strictEqual(prep.wantPlanDue({ view_basis: 'PROPOSAL_GRANT_PREP' }, 'PREP_PLAN', null), false);
  assert.strictEqual(prep.wantPlanDue({ state_cd: 'IN_PROGRESS' }, 'PREP_PLAN', { sections: { prep: 'WRITE', proposal: 'NONE', after: 'NONE' } }), false);
  assert.strictEqual(prep.wantPlanDue(null, 'PREP_PLAN', some), false);
});

test('배선(정적, qa P2-3·P2-5): 마감일은 상세 열 때가 아니라 paintCase 가, 가려진 구간은 제출서류 목록을 받지 않는다', function () {
  assert.ok(!/loadPlanDue\(id\);\s*\/\/ 제안서 작성 1단계/.test(SRC), 'loadDetail 의 무조건 호출 없음');
  assert.ok(/prep\.wantPlanDue\(d\.view, curStep\.id, model\.access\)/.test(SRC) && /if \(!pdNow\(\) && /.test(SRC), '1단계 + 아직 안 받은 때만');
  assert.ok(/curStep\.id === 'PREP_WRITE' && !paVeil\) model\.submitDocs = stepSubmitDocs\(\)/.test(SRC), '가려진 구간은 submit-docs 조회 없음');
});

test('배선(정적): prep.js 가드', function () {
  assert.ok(/!mdl\.noSrc/.test(SRC) && /if \(mdl\.noSrc\) return;/.test(SRC), '원문 호출 가드');
  assert.ok(/canCheck\) return;/.test(SRC), '체크 가드');
  assert.ok(/wantAttach = [^\n]*PROPOSAL_GRANT_PREP/.test(SRC), '첨부 목록 가드');
  assert.ok(/afterPaintGrant\(box, d\.view, model\.access, !!S\.history\)/.test(SRC), '허가 열람 잠금 호출');
});
