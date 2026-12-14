'use strict';
// 담당 건 진입(전산·디자이너, 시나리오 결함 ③)과 PROPOSAL_ASSIGNEE 상세(1구간 값 빔)
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pa = require('../js/proposalaccess.js');
const pt = require('../js/preptask.js');
const prep = require('../js/prep.js');

const read = function (f) { return fs.readFileSync(path.join(__dirname, '..', f), 'utf8').replace(/\r\n/g, '\n'); };
const APP = read('js/app.js');
const PREP = read('js/prep.js');

test('gateOf: 담당 건 진입(direct)만 역할 관문을 지난다. 서버 없음·로그인 관문은 그대로', function () {
  assert.strictEqual(prep.gateOf({ serverMode: true, emp: '1', role: '디자이너', direct: true }), null);
  assert.strictEqual(prep.gateOf({ serverMode: true, emp: '1', role: '디자이너', roleLabel: '디자이너' }).kind, 'forbidden');
  assert.strictEqual(prep.gateOf({ serverMode: false, emp: '1', role: '디자이너', direct: true }).kind, 'file');
  assert.strictEqual(prep.gateOf({ serverMode: true, emp: '', role: '디자이너', direct: true }).kind, 'login');
});

test('배선(정적): openScreenDirect 는 주소를 쓰지 않고, 뒤로 단추는 작업함으로', function () {
  assert.ok(/routeQuiet \+= 1;[^\n]*\n\s*try \{ app\.showSoon\(found\.id, found\.label, found\.tag, found\.note\); \} finally \{ routeQuiet -= 1; \}/.test(APP));
  assert.ok(PREP.indexOf("S.direct = !openHistory && openDirect && !(") > 0 && PREP.indexOf('direct: S.direct === true') > 0);
  assert.ok(PREP.indexOf("if (S.direct) { if (root.app && root.app.openNavItem) root.app.openNavItem('tasks'); return; }") > 0);
  assert.ok(PREP.indexOf("S.direct ? '← 작업함으로' : '← 제안 준비 현황으로'") > 0);
});

test('wantPlanDue: 제안서 담당자는 plan-dates 를 부르지 않는다', function () {
  assert.strictEqual(prep.wantPlanDue({ view_basis: 'PROPOSAL_ASSIGNEE' }, 'PREP_PLAN', null), false);
});

test('작성기한: 제안서 담당자는 상세의 proposal_due 를 읽기용으로, 오류·다시 시도·입력 칸 없음', function () {
  const h = pt.dueBoxHtml({ view: { view_basis: 'PROPOSAL_ASSIGNEE', proposal_due: '2026-12-22' }, pd: null });
  assert.ok(h.indexOf('2026-12-22') > 0);
  assert.ok(h.indexOf('pd-retry') < 0 && h.indexOf('<input') < 0 && h.indexOf('role="alert"') < 0);
  assert.ok(pt.dueBoxHtml({ view: { view_basis: 'PROPOSAL_ASSIGNEE', proposal_due: null } }).indexOf(pt.T.p4.dueNone) > 0);
});

test('12-12 access 응답이 없어도(null) 담당자 상세는 2구간으로 열리고 1·3구간은 가려진다', function () {
  const view = { view_basis: 'PROPOSAL_ASSIGNEE' };
  const idx = pa.accessFallbackIdx(pt, 0, view, null, []);
  assert.strictEqual(pt.phaseOf(idx), 'prep');
  assert.strictEqual(pa.accessFallbackIdx(pt, idx, view, null, []), idx);   // 이미 2구간이면 그대로
  assert.strictEqual(pa.accessFallbackIdx(pt, 0, null, null, []), 0);
  assert.strictEqual(pa.accessFallbackIdx(pt, 0, { view_basis: 'SALES' }, null, []), 0);
  assert.strictEqual(pa.grantVeil(view, 'bid'), true);
  assert.strictEqual(pa.grantVeil(view, 'agree'), true);
  assert.strictEqual(pa.grantVeil(view, 'prep'), false);
  assert.ok(PREP.indexOf('accessFallbackIdx(pt, S.stepIdx, d.view, model.row, model.marks)') > 0);
});

test('1구간 값이 빈 응답: 상세가 그려지고 2구간만 보인다', function () {
  const view = { bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', view_basis: 'PROPOSAL_ASSIGNEE',
    tasks: [], stages: {}, progress: null, viewer: {} };
  const access = pa.parseAccess({ access: { basis: 'PROPOSAL_ASSIGNEE', sections: { prep: 'NONE', proposal: 'WRITE', after: 'NONE' }, view_requests: null, proposal_assign: null } });
  const idx = pa.accessibleIdx(pt, pt.defaultIdx(view, null, []), access, view, null, []);
  assert.strictEqual(pt.phaseOf(idx), 'prep');
  pt.STEPS.forEach(function (s, i) {
    if (s.ph !== 'prep') return;
    const h = pt.caseHtml({ view: view, history: [], attach: null, access: access, idx: i, row: null, marks: [], rowState: 'none', markBusy: {}, role: '디자이너', meEmp: '1' });
    assert.ok(h.indexOf('가람시') > 0 && h.indexOf('id="ts-body"') > 0, s.id);
    assert.ok(h.indexOf('필수 과제를 모두 마쳤습니다.') < 0, s.id);
  });
});
