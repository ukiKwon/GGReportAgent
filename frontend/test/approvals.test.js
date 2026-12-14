const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const ap = require('../js/approvals.js');

// 결재함 (계획 I Task 5). 영업부장 화면에는 워크플로가 없으므로, 결재에 필요한 맥락이
// 카드 하나에 다 있어야 한다 — 그 카드 모델을 여기서 고정한다.

const PAYLOAD = {
  role: '영업부장',
  items: [
    { kind: 'task', task_id: 't-design', team: '디자이너', status: '1차완료',
      assignee: '최 디자이너', approver: null, draft_content: '표지 시안 설명',
      institution_id: 'nowon', institution_name: '노원구', stage: 8,
      files: [{ name: '표지.pptx', size: 2048, uploaded_at: '2026-08-05T01:00:00+00:00' }] },
    { kind: 'gate', gate: '최종결재', institution_id: 'dobong',
      institution_name: '도봉구', stage: 8 },
  ],
};

test('rows: 작업과 게이트를 같은 카드 모양으로 만든다', function () {
  const rows = ap.rows(PAYLOAD);
  assert.strictEqual(rows.length, 2);
  assert.strictEqual(rows[0].kind, 'task');
  assert.strictEqual(rows[0].title, '노원구 · 디자이너');
  assert.strictEqual(rows[1].title, '도봉구 · 최종결재');
});

test('rows: 작성자와 본문·파일이 카드에 실린다', function () {
  const r = ap.rows(PAYLOAD)[0];
  assert.strictEqual(r.author, '최 디자이너');
  assert.strictEqual(r.content, '표지 시안 설명');
  assert.strictEqual(r.files[0].sizeText, '2.0 KB');
});

test('rows: 게이트에는 작성자도 본문도 없다', function () {
  const r = ap.rows(PAYLOAD)[1];
  assert.strictEqual(r.author, null);
  assert.strictEqual(r.content, '');
  assert.deepStrictEqual(r.files, []);
});

test('rows: 빈 입력도 안전하다', function () {
  assert.deepStrictEqual(ap.rows(null), []);
  assert.deepStrictEqual(ap.rows({ items: [] }), []);
});

// 첫 개설 승인(BID_OPEN) 카드의 지명 줄
test('nomineeText: 이름(직급) 목록과 의견, 사번은 없다', function () {
  const t = ap.nomineeText({ req_type: 'BID_OPEN', payload: { comment: '급합니다' },
    nominees: [{ emp_no: '1001', name: '김하나', position: '과장' }, { emp_no: '1002', name: '이둘', position: '차장' }] });
  assert.strictEqual(t, '지명: 김하나(과장), 이둘(차장) · 의견: 급합니다');
  assert.ok(t.indexOf('1001') < 0);
});

test('nomineeText: 직급이 비면 괄호를, 의견이 비면 의견 부분을 뺀다', function () {
  assert.strictEqual(ap.nomineeText({ req_type: 'BID_OPEN', payload: { comment: '  ' },
    nominees: [{ emp_no: '1', name: '김하나', position: '' }, { emp_no: '2', name: '이둘' }] }), '지명: 김하나, 이둘');
  assert.strictEqual(ap.nomineeText({ req_type: 'BID_OPEN', nominees: [{ name: '김하나', position: '과장' }] }), '지명: 김하나(과장)');
});

test('nomineeText: 지명자가 없거나 다른 유형이면 빈 글', function () {
  assert.strictEqual(ap.nomineeText({ req_type: 'BID_OPEN', payload: { comment: 'x' }, nominees: [] }), '');
  assert.strictEqual(ap.nomineeText({ req_type: 'BID_OPEN' }), '');
  assert.strictEqual(ap.nomineeText({ req_type: 'ROLE_REQUEST', nominees: [{ name: 'a' }] }), '');
  assert.strictEqual(ap.nomineeText(null), '');
});

test('nomineesHtml: dg-who 줄로 그리고 값을 esc 한다, 빈 글이면 줄이 없다', function () {
  const t = ap.nomineeText({ req_type: 'BID_OPEN', payload: { comment: '<img onerror=1>' },
    nominees: [{ name: '<b>김</b>', position: '과"장' }] });
  const h = ap.nomineesHtml(t);
  assert.ok(h.indexOf('class="dg-who') >= 0);
  assert.ok(h.indexOf('<b>') < 0 && h.indexOf('<img') < 0);
  assert.ok(h.indexOf('&lt;b&gt;') >= 0);
  assert.strictEqual(ap.nomineesHtml(''), '');
});

test('requestRows: BID_OPEN 만 nomineeLine 을 채운다', function () {
  const rows = ap.requestRows([
    { req_id: 'a', req_type: 'BID_OPEN', status: 'PENDING', nominees: [{ name: '김하나', position: '과장' }], payload: {} },
    { req_id: 'b', req_type: 'ROLE_REQUEST', status: 'PENDING', nominees: [{ name: '김하나' }], payload: {} },
  ], []);
  assert.strictEqual(rows[0].nomineeLine, '지명: 김하나(과장)');
  assert.strictEqual(rows[1].nomineeLine, '');
});

test('kindLabel: 무엇을 결재하는지 한마디로', function () {
  assert.strictEqual(ap.kindLabel(PAYLOAD.items[0]), '작업물 결재');
  assert.strictEqual(ap.kindLabel(PAYLOAD.items[1]), '최종결재');
});

test('endpoint: 작업과 게이트는 부르는 곳이 다르다', function () {
  assert.strictEqual(ap.endpoint(ap.rows(PAYLOAD)[0]), '/tasks/t-design/approve');
  assert.strictEqual(ap.endpoint(ap.rows(PAYLOAD)[1]), '/institutions/dobong/checkpoint');
});

test('canDecide: 결재자 이름이 없으면 누를 수 없다', function () {
  // approver로 남을 이름이 없으면 "누가 봤는지"가 기록에서 사라진다.
  assert.strictEqual(ap.canDecide({ name: '' }), false);
  assert.strictEqual(ap.canDecide({ name: '이 팀장' }), true);
  assert.strictEqual(ap.canDecide(null), false);
});

test('summary: 몇 건이 밀려 있는지', function () {
  assert.strictEqual(ap.summary(PAYLOAD), '결재 대기 2건');
  assert.strictEqual(ap.summary({ items: [] }), '결재할 것이 없습니다.');
});

// ── 결재 요청(권한 신청) 탭 — 서버 /approval-requests ─────────────────────

const CATS = [{ title: '업무', items: [{ key: 'knowledge', label: '지식' }, { key: 'approvals', label: '결재함' }] }];
const REQ = {
  req_id: 7, type_label: '권한 신청', title: '권한 신청 — 2개 메뉴', status: 'PENDING',
  requester_name: '1대리', requester_position: '대리', created_at: '2026-10-29T01:40:00Z',
  payload: { reason: '업무상 필요', changes: [
    { menu: 'knowledge', view: true, write: true, edit: false, approve: false },
    { menu: 'admin', view: true, write: false, edit: false, approve: false }] },
  steps: [
    { step_no: 1, kind: 'LINE', approver_name: '2과장', status: 'PENDING' },
    { step_no: 2, kind: 'ADMIN', approver_name: '시스템 관리자', status: 'PENDING' }],
  can_decide: true, acting_as_deputy: false, can_cancel: true,
};

test('탭: 내가 올린 요청이 맨 앞이고, 모르는 키는 맨 앞으로 되돌린다', function () {
  assert.deepStrictEqual(ap.TABS.map(function (t) { return t.key; }), ['mine', 'inbox']);
  assert.strictEqual(ap.normTab('inbox'), 'inbox');
  assert.strictEqual(ap.normTab('nope'), 'mine');
  assert.strictEqual(ap.normTab(undefined), 'mine');
});

test('defaultTab·focusAfterDecide: 결재할 건이 있으면 받은 결재로 열고, 결재 뒤 포커스는 다음 카드나 탭', function () {
  assert.strictEqual(ap.defaultTab([{ canDecide: false }, { canDecide: true }]), 'inbox');
  assert.strictEqual(ap.defaultTab([{ canDecide: false }]), 'mine');
  assert.strictEqual(ap.defaultTab([]), 'mine');
  assert.strictEqual(ap.defaultTab(undefined), 'mine');
  // 12-12: 결재 자격이 있거나 작업물 결재가 있으면 건이 0이어도 받은 결재
  assert.strictEqual(ap.defaultTab([], { rank_can_approve: true }), 'inbox');
  assert.strictEqual(ap.defaultTab([], { can_approve: true }), 'inbox');
  assert.strictEqual(ap.defaultTab([], { rank_can_approve: false, can_approve: false }), 'mine');
  assert.strictEqual(ap.defaultTab([], null, 2), 'inbox');
  assert.strictEqual(ap.defaultTab([], null, 0), 'inbox');   // 12-12(qa F8): 권한 응답 실패(null)는 canApproveOf(null)=true 와 같이 자격 있음
  assert.strictEqual(ap.canApproveOf(null), true);
  assert.strictEqual(ap.defaultTab([], undefined, 0), 'mine');
  assert.strictEqual(ap.focusAfterDecide([{ canDecide: true, isBoard: false }]), 'card');
  assert.strictEqual(ap.focusAfterDecide([{ canDecide: true, isBoard: true, materialId: '7' }]), 'card');
  assert.strictEqual(ap.focusAfterDecide([{ canDecide: true, isBoard: true, materialId: '' }]), 'tab', '버튼이 없는 이사회 카드는 건너뛴다');
  assert.strictEqual(ap.focusAfterDecide([{ canDecide: false }]), 'tab');
  assert.strictEqual(ap.focusAfterDecide(null), 'tab');
});

test('statusInfo: 요청 상태마다 이름과 색 단계', function () {
  assert.deepStrictEqual(ap.statusInfo('PENDING'), { label: '결재 대기', tone: 'warn' });
  assert.deepStrictEqual(ap.statusInfo('APPROVED'), { label: '승인·반영됨', tone: 'ok' });
  assert.deepStrictEqual(ap.statusInfo('REJECTED'), { label: '반려', tone: 'bad' });
  assert.deepStrictEqual(ap.statusInfo('CANCELLED'), { label: '취소됨', tone: 'muted' });
  assert.strictEqual(ap.statusInfo('???').label, '???');
});

test('stepChips: 결재선을 "누가 · 상태"로, 대결 처리면 처리자를 덧붙인다', function () {
  const chips = ap.stepChips([
    { approver_name: '2과장', status: 'APPROVED', acted_as_deputy: true, acted_by_name: '3부장' },
    { approver_name: '시스템 관리자', status: 'PENDING' },
    { approver_name: '10본부장', status: 'SKIPPED' }]);
  assert.strictEqual(chips[0].text, '2과장 (대결 3부장) · 승인');
  assert.strictEqual(chips[0].tone, 'ok');
  assert.strictEqual(chips[1].text, '시스템 관리자 · 대기');
  assert.strictEqual(chips[1].tone, 'warn');
  assert.strictEqual(chips[2].tone, 'muted');
  assert.deepStrictEqual(ap.stepChips(null), []);
});

test('menuName: 사이드바 이름을 따르고, 시스템 관리는 고정, 모르면 키', function () {
  assert.strictEqual(ap.menuName('knowledge', CATS), '지식');
  assert.strictEqual(ap.menuName('admin', CATS), '시스템 관리');
  assert.strictEqual(ap.menuName('zzz', CATS), 'zzz');
  assert.strictEqual(ap.menuName('knowledge', null), 'knowledge');
});

test('requestRows: 카드 모델 — 제목·상태·신청 내용·결재선·버튼 가능 여부', function () {
  const r = ap.requestRows([REQ], CATS)[0];
  assert.strictEqual(r.id, 7);
  assert.strictEqual(r.requester, '1대리(대리)');
  assert.strictEqual(r.statusLabel, '결재 대기');
  assert.strictEqual(r.when, '2026-10-29 10:40');          // UTC → KST
  assert.strictEqual(r.reason, '업무상 필요');
  assert.deepStrictEqual(r.changes[0], { menu: '지식', view: true, write: true, edit: false, approve: false });
  assert.strictEqual(r.changes[1].menu, '시스템 관리');
  assert.strictEqual(r.chips.length, 2);
  assert.strictEqual(r.canDecide, true);
  assert.strictEqual(r.canCancel, true);
  assert.strictEqual(r.note, '');                           // 대기 중에는 결과 메모가 없다
});

test('requestRows: 반려·취소만 결과 메모를 보이고, 비어 있으면 빈 목록', function () {
  const rej = ap.requestRows([Object.assign({}, REQ, { status: 'REJECTED', result_note: '반려', can_decide: false, can_cancel: false })], CATS)[0];
  assert.strictEqual(rej.note, '반려');
  assert.strictEqual(rej.canDecide, false);
  const ok = ap.requestRows([Object.assign({}, REQ, { status: 'APPROVED', result_note: '반영됨' })], CATS)[0];
  assert.strictEqual(ok.note, '');
  assert.deepStrictEqual(ap.requestRows(null, CATS), []);
});

test('inboxNotice: 결재 권한이 없으면 숨기지 않고 안내, 있으면 비었을 때만 문구', function () {
  assert.strictEqual(ap.inboxNotice(true, 3), '');
  assert.strictEqual(ap.inboxNotice(false, 3), '');
  assert.strictEqual(ap.inboxNotice(true, 0), '결재할 것이 없습니다.');
  assert.ok(ap.inboxNotice(false, 0).indexOf('결재 권한이 없어') === 0);
  assert.ok(ap.inboxNotice(false, 0).indexOf('내 정보') > 0);
});

test('canApproveOf: 직급 자격 또는 메뉴 권한이 있으면 자격, 모르면 자격 있음(안내 없음)', function () {
  assert.strictEqual(ap.canApproveOf({ can_approve: false, rank_can_approve: true }), true);   // 팀장
  assert.strictEqual(ap.canApproveOf({ can_approve: true, rank_can_approve: false }), true);   // 기존 권한자 유지
  assert.strictEqual(ap.canApproveOf({ can_approve: true }), true);                            // 구서버
  assert.strictEqual(ap.canApproveOf({ can_approve: false, rank_can_approve: false }), false);
  assert.strictEqual(ap.canApproveOf({ can_approve: false }), false);                          // 구서버, 권한 없음
  assert.strictEqual(ap.canApproveOf(null), true);                                             // 오류·미수신
  assert.strictEqual(ap.canApproveOf(undefined), true);
  assert.strictEqual(ap.inboxNotice(ap.canApproveOf({ can_approve: false, rank_can_approve: true }), 0), '결재할 것이 없습니다.');
});

test('decisionBody·decisionError: 승인은 의견 선택, 반려는 사유 필수', function () {
  assert.deepStrictEqual(ap.decisionBody(true, ''), { decision: 'APPROVE', comment: null });
  assert.deepStrictEqual(ap.decisionBody(false, ' 사유 '), { decision: 'REJECT', comment: '사유' });
  assert.strictEqual(ap.decisionError(true, ''), '');
  assert.strictEqual(ap.decisionError(false, '   '), '반려 사유를 입력하세요.');
  assert.strictEqual(ap.decisionError(false, '근거 부족'), '');
});

test('changeCells: before 없으면 기존 표시(✓/–), 있으면 켜짐·꺼짐·유지 구분', function () {
  const none = ap.changeCells({ menu: 'm', view: true, write: false, edit: false, approve: false });
  assert.deepStrictEqual(none.map(function (c) { return c.state; }), ['none', 'none', 'none', 'none']);
  assert.strictEqual(none[0].mark, '✓');
  assert.strictEqual(none[1].mark, '–');
  const cells = ap.changeCells({ menu: 'm',
    view: true, write: true, edit: false, approve: false,
    before: { view: true, write: false, edit: true, approve: false } });
  assert.deepStrictEqual(cells.map(function (c) { return c.state; }), ['same', 'on', 'off', 'same']);
  assert.strictEqual(cells[0].mark, '✓');
  assert.strictEqual(cells[1].mark, '＋');
  assert.strictEqual(cells[2].mark, '－');
  assert.strictEqual(cells[3].mark, '–');
  assert.strictEqual(cells[1].text, '켜짐');
  assert.strictEqual(cells[2].text, '꺼짐');
  assert.strictEqual(cells[0].text, '유지');
});

test('changeRows: before가 있을 때만 before 키를 싣는다', function () {
  const rows = ap.changeRows({ changes: [
    { menu: 'a', view: true, write: false, edit: false, approve: false },
    { menu: 'b', view: true, write: false, edit: false, approve: false,
      before: { view: false, write: false, edit: false, approve: false } }] }, []);
  assert.ok(!('before' in rows[0]));
  assert.deepStrictEqual(rows[1].before, { view: false, write: false, edit: false, approve: false });
});

test('changeCells: before 일부가 빠져도 불리언으로 취급', function () {
  const c = ap.changeCells({ view: true, write: false, edit: false, approve: false, before: { view: true } });
  assert.deepStrictEqual(c.map(function (x) { return x.state; }), ['same', 'same', 'same', 'same']);
});

test('emptyCardHtml(12-12 안 A): 빈 결재함은 표가 아니라 빈 카드 한 장 안에 안내 한 줄(.ap-empty-t, 12-14)', function () {
  const h = ap.emptyCardHtml('올린 요청이 없습니다. <x>');
  assert.ok(h.indexOf('<div class="ap-empty-card"><p class="ap-empty-t">올린 요청이 없습니다. &lt;x&gt;</p></div>') === 0);
  assert.ok(h.indexOf('<table') < 0);
  const css = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  const m = css.match(/\.ap-empty-card \{([^}]*)\}/);
  assert.ok(m && /min-height:\s*52px/.test(m[1]) && /1px solid var\(--line\)/.test(m[1]) && /var\(--r\)/.test(m[1]));
  const src = fs.readFileSync(path.join(__dirname, '..', 'js', 'approvals.js'), 'utf8');
  assert.ok(src.indexOf('class="wf-empty">\' + esc(notice)') < 0 && src.indexOf('emptyTableHtml') < 0, '받은 결재 안내도 .ap-empty-t');
  assert.ok(src.indexOf('tb-empty-note') < 0 && /\.ap-empty-t \{[^}]*font-size:\s*14px/.test(css));
});

test('mineEmptyText: 권한 신청과 담당자 변경 신청을 둘 다 안내한다', function () {
  const t = ap.mineEmptyText();
  assert.ok(t.indexOf('올린 요청이 없습니다.') === 0);
  assert.ok(t.indexOf('[내 정보 › 내 권한]') > 0);
  assert.ok(t.indexOf('담당자 변경') > 0 && t.indexOf('[제안팀 구성·배정]') > 0);
});

// ── 담당자 변경 요청: 카드에 추가·해제 대상 (qa 2026-11-10 P2-1·P2-2) ──
const ACH = {
  req_id: 9, req_type: 'ASSIGNEE_CHANGE', type_label: '담당자 변경', title: '담당자 변경 — 노원구',
  status: 'PENDING', requester_name: '2과장', requester_position: '팀장', created_at: '2026-11-10T01:00:00Z',
  payload: { bid_case_id: 'bc-1', group_ver: 1, add_emp_nos: ['5640327'], remove_emp_nos: [], reason: '휴직' },
  people: [{ emp_no: '5640327', name: '배지아', position_title: '계장' },
           { emp_no: '5047192', name: '11부부장', position_title: '대리' }],
  steps: [], can_decide: true, can_cancel: false,
};

test('assigneeLines: 추가 1명만 있으면 추가 줄만(해제 줄은 생략)', function () {
  assert.deepStrictEqual(ap.assigneeLines(ACH), [{ kind: '추가', text: '배지아(계장)' }]);
});

test('assigneeLines: 해제 1명만 있으면 해제 줄만', function () {
  const it = Object.assign({}, ACH, { payload: Object.assign({}, ACH.payload, { add_emp_nos: [], remove_emp_nos: ['5047192'] }) });
  assert.deepStrictEqual(ap.assigneeLines(it), [{ kind: '해제', text: '11부부장(대리)' }]);
});

test('assigneeLines: 추가·해제가 함께 있으면 추가 먼저, 사람을 못 찾으면 사번 표시', function () {
  const it = Object.assign({}, ACH, { payload: Object.assign({}, ACH.payload, { add_emp_nos: ['5640327', '9999999'], remove_emp_nos: ['5047192'] }) });
  assert.deepStrictEqual(ap.assigneeLines(it), [
    { kind: '추가', text: '배지아(계장), 9999999' },
    { kind: '해제', text: '11부부장(대리)' }]);
});

test('targetsHtml: 이름의 HTML은 이스케이프한다', function () {
  const it = Object.assign({}, ACH, { people: [{ emp_no: '5640327', name: '<b>배지아</b>', position_title: '계장' }] });
  const html = ap.targetsHtml(ap.assigneeLines(it));
  assert.ok(html.indexOf('&lt;b&gt;배지아&lt;/b&gt;') > 0);
  assert.ok(html.indexOf('<b>') < 0);
  assert.ok(html.indexOf('추가: ') > 0);
});

test('assigneeLines: ASSIGNEE_CHANGE가 아닌 유형은 줄이 없다(권한 신청 카드 모델에도 빈 targets)', function () {
  assert.deepStrictEqual(ap.assigneeLines(Object.assign({}, ACH, { req_type: 'PERMISSION' })), []);
  assert.deepStrictEqual(ap.assigneeLines(REQ), []);
  assert.strictEqual(ap.targetsHtml([]), '');
  assert.deepStrictEqual(ap.requestRows([REQ], CATS)[0].targets, []);
  assert.deepStrictEqual(ap.requestRows([ACH], CATS)[0].targets, [{ kind: '추가', text: '배지아(계장)' }]);
});

test('받은 결재 소제목은 유형 중립 "결재 요청"', function () {
  const src = require('node:fs').readFileSync(require('node:path').join(__dirname, '../js/approvals.js'), 'utf8');
  assert.ok(src.indexOf('<div class="ap-sec">결재 요청</div>') > 0);
  assert.ok(src.indexOf('권한 신청 요청') < 0);
});

test('020b: 결재함 화면·버튼 헤더, BOARD_SUBMIT 카드 모델(자료 번호·버전)', function () {
  assert.deepStrictEqual(ap.headers('approvals_inbox', 'approve', true), { 'X-Screen-Id': 'approvals_inbox', 'X-Button-Id': 'approve', 'Content-Type': 'application/json' });
  assert.deepStrictEqual(ap.headers('approvals_mine', 'cancel_request', false), { 'X-Screen-Id': 'approvals_mine', 'X-Button-Id': 'cancel_request' });
  assert.strictEqual(ap.UI.INBOX, 'approvals_inbox');
  assert.strictEqual(ap.BTN.REVIEW, 'review_open');
  const b = ap.requestRows([{ req_id: 9, req_type: 'BOARD_SUBMIT', status: 'PENDING', title: '이사회 자료 제출 — 노원구 2026', payload: { material_id: 7, snap_no: 6 },
    can_decide: true, can_cancel: false, steps: [] }], CATS)[0];
  assert.strictEqual(b.isBoard, true);
  assert.strictEqual(b.materialId, '7');
  assert.strictEqual(b.snapNo, 6);
  assert.strictEqual(ap.requestRows([REQ], CATS)[0].isBoard, false);
});

test('020b: approvals.js 는 확인창 없이 결재 줄에서 처리하고, 결재 요청은 화면·버튼 헤더를 싣는다', function () {
  const src = require('node:fs').readFileSync(require('node:path').join(__dirname, '../js/approvals.js'), 'utf8');
  assert.ok(src.indexOf("AP_UI.INBOX, approve ? AP_BTN.APPROVE : AP_BTN.REJECT") > 0);
  assert.ok(src.indexOf('AP_UI.MINE, AP_BTN.CANCEL') > 0);
  assert.ok(src.indexOf('aria-selected') > 0 && src.indexOf('tabindex') > 0);
});
