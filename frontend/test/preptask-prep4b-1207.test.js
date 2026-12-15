'use strict';
// 제안서 작성 4단계 후속(12-07): 서버 숫자 우선(A)·실화면 qa 지적(B)·불필요한 호출 줄이기(C)·마감일 저장 포커스(D)
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const pa = require('../js/proposalaccess.js');
const prep = require('../js/prep.js');

const PREP_SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');

function stepOf(id) { return pt.STEPS.filter(function (s) { return s.id === id; })[0]; }
function view(over) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', progress: { done: 1, total: 3 },
    assignees: [], tasks: [], open_request: null, viewer: { is_assignee: true } }, over || {});
}
function acc(basis, secs, vr, assign) {
  return pa.parseAccess({ access: { basis: basis, sections: secs || { prep: 'READ', proposal: 'READ', after: 'READ' }, view_requests: vr || null, proposal_assign: assign || null } });
}

// ── A. 서버 숫자 우선 ──
test('A 담당자 수: 화면 상자가 없으면 서버 proposal_assignee_count, 키가 없으면(옛 서버) 모름(-1), null(허가 열람)도 모름', function () {
  assert.strictEqual(pt.prep4Facts(view({ proposal_assignee_count: 2 }), {}).asg, 2);
  assert.strictEqual(pt.prep4Facts(view({ proposal_assignee_count: 0 }), {}).asg, 0);
  assert.strictEqual(pt.prep4Facts(view(), {}).asg, -1, 'undefined = 옛 서버');
  assert.strictEqual(pt.prep4Facts(view({ proposal_assignee_count: null }), {}).asg, -1, 'null = 값 없음');
  // 방금 읽은 배정 상자가 있으면 그 값(배정 직후 상세를 다시 받기 전의 낡은 서버 숫자를 쓰지 않는다)
  const pa1 = { assign: { state: 'ok', d: { assignees: [{ emp_no: 'E1' }, { emp_no: 'E2' }, { emp_no: 'E3' }] } } };
  assert.strictEqual(pt.prep4Facts(view({ proposal_assignee_count: 1 }), { pa: pa1 }).asg, 3);
  // 1단계 체크 줄: 서버 숫자만으로 판정
  assert.strictEqual(pt.p4Checks(stepOf('PREP_PLAN'), view({ prep4: pt.prep4Facts(view({ proposal_assignee_count: 2 }), {}) }))[0].text, '배정 2명');
});

test('A 품의 자료 수: 첨부 목록이 없으면 서버 prop_appr_count, 있으면 목록', function () {
  assert.strictEqual(pt.prep4Facts(view({ prop_appr_count: 2 }), {}).apprN, 2);
  assert.strictEqual(pt.prep4Facts(view({ prop_appr_count: null }), {}).apprN, -1);
  assert.strictEqual(pt.prep4Facts(view(), {}).apprN, -1);
  const rows = [{ valid: true, task_cd: 'PROP_APPR' }];
  assert.strictEqual(pt.prep4Facts(view({ prop_appr_count: 5 }), { attach: rows }).apprN, 1, '방금 읽은 목록이 먼저');
  const v = view({ prep4: pt.prep4Facts(view({ prop_appr_count: 2 }), {}) });
  assert.deepStrictEqual([pt.p4Checks(stepOf('PREP_APPR'), v)[0].text, pt.p4Checks(stepOf('PREP_APPR'), v)[0].done], ['2건 올림', true]);
});

test('A 제출 마감일: proposal_due 문자열이면 1단계 조건을 그 값으로(plan-dates 를 안 읽어도), pd 가 읽혔으면 pd, 허가 열람의 null 은 모름', function () {
  const f = pt.prep4Facts(view({ proposal_due: '2026-12-18T00:00:00' }), {});
  assert.deepStrictEqual([f.due.state, f.due.date], ['ok', '2026-12-18']);
  const v = view({ proposal_due: '2026-12-18', proposal_assignee_count: 1 });
  v.prep4 = pt.prep4Facts(v, {});
  assert.strictEqual(pt.p4Done(stepOf('PREP_PLAN'), v), false, '12-15: 작성기한만으로는 1단계 완료 아님(공고 마감일도 있어야 함)');
  const pdFin = { state: 'ok', d: { can_edit: true, steps: [{ step_cd: 'PROPOSAL', plan_date: '2026-12-18', rev_no: 1 }], final_submit_due: { notice_date: '2026-12-20', rev_no: 0 } } };
  v.prep4 = pt.prep4Facts(v, { pd: pdFin });
  assert.strictEqual(pt.p4Done(stepOf('PREP_PLAN'), v), true, '작성기한 + 공고 마감일 = 완료');
  // 서버가 '정하지 않음'(null, 허가 열람 아님) → 정하지 않음, 허가 열람 null → 확인할 수 없음
  const nul = pt.prep4Facts(view({ proposal_due: null }), {});
  assert.deepStrictEqual([nul.due.state, nul.due.date], ['ok', '']);
  assert.strictEqual(pt.prep4Facts(view({ proposal_due: null, view_basis: 'PROPOSAL_GRANT_PREP' }), {}).due.state, 'unknown');
  assert.strictEqual(pt.prep4Facts(view(), {}).due.state, 'unknown', '키 없음 = 옛 서버');
  // 방금 읽은 plan-dates 가 있으면 그 값(저장 직후 낡은 서버 값을 쓰지 않는다)
  const pd = { state: 'ok', d: { can_edit: true, steps: [{ step_cd: 'PROPOSAL', plan_date: '2026-12-25', rev_no: 3 }] } };
  assert.strictEqual(pt.prep4Facts(view({ proposal_due: '2026-12-18' }), { pd: pd }).due.date, '2026-12-25');
});

test('A 확정본: proposal_final_state unknown 이면 확인할 수 없음(아직 없음 아님)·완료로 세지 않음, ok 는 기존대로', function () {
  const v = view({ proposal_final: [], proposal_final_state: 'unknown' });
  assert.strictEqual(pt.proposalFinalOf(v).state, 'unknown');
  const l = pt.p4Checks(stepOf('PREP_WRITE'), v)[0];
  assert.deepStrictEqual([l.text, l.done], ['확인할 수 없음', false]);
  assert.ok(pt.finalDocsHtml(pt.proposalFinalOf(v)).indexOf('확정본 목록을 확인하지 못했습니다.') > 0, '빈 줄 안에도(12-14)');
  const fin = [{ name: 'a.pdf', approved_at: '2026-12-15T10:00:00', approver_name: '최' }];
  const ok = view({ proposal_final: fin, proposal_final_state: 'ok' });
  assert.strictEqual(pt.proposalFinalOf(ok).state, 'ok');
  assert.strictEqual(pt.p4Checks(stepOf('PREP_WRITE'), ok)[0].done, true);
  assert.strictEqual(pt.proposalFinalOf(view({ proposal_final: [] })).state, 'ok', '키 없음 = 옛 서버, 기존대로');
});

// ── B. 실화면 qa ──
test('B1 담당자 추가 창 표: 선택|소속|이름|업무|승인할 사람, 소속은 org_label(없으면 dept_name, 둘 다 없으면 —)', function () {
  const d = pa.parseAssignees({ assignees: [], pending: [], max_assignees: 10, can_request: true,
    candidates: [{ emp_no: 'E3', name: '이디자', org_label: '디자인팀', kind_cd: 'DS', approver_name: '한결재', approver_resolved: true },
      { emp_no: 'E4', name: '<b>최</b>', kind_cd: 'IT', approver_name: '오', approver_resolved: true }] });
  const h = pa.addDialogHtml(d, pa.newAdd());
  assert.ok(/<th>소속<\/th><th>이름<\/th><th>업무<\/th><th>승인할 사람<\/th>/.test(h));
  assert.ok(h.indexOf('<td>디자인팀</td><td>이디자</td>') > 0);
  assert.ok(h.indexOf('<td>—</td><td>&lt;b&gt;최&lt;/b&gt;</td>') > 0, '소속 없으면 —, 이름은 이스케이프');
});

test('B2 배정 상자 배치: 상자에는 [+ 담당자 추가]만(결재자 문구 없음, 12-15), 후보 표·[배정 요청]은 없다', function () {
  const a = acc('SALES_ASSIGNEE', null, null, { enabled: true, reason: '' });
  const d = pa.parseAssignees({ assignees: [], pending: [], max_assignees: 10, can_request: true,
    candidates: [{ emp_no: 'E3', name: '이디자', kind_cd: 'DS', approver_name: '한결재', approver_resolved: true }] });
  const h = pa.assignBoxHtml(a, { assign: { id: 'B1', state: 'ok', d: d }, sel: [], skip: false });
  assert.ok(h.indexOf('id="pa-asg-open"') > 0 && h.indexOf('결재자:') < 0, '[+ 담당자 추가]만, 결재자 문구 없음');
  assert.ok(h.indexOf('id="pa-cand"') < 0 && h.indexOf('id="pa-asg-go"') < 0);
  assert.strictEqual((h.match(/작성 담당자 배정/g) || []).length, 1, '상자 머리 한 번뿐');
});

test('B3 꺼진 배정 상자 사유별 문구: NOT_OPENING_TEAM · WATCH_CASE · 그 밖', function () {
  const box = function (reason) { return pa.assignBoxHtml(acc('HEAD', null, null, { enabled: false, reason: reason }), null); };
  assert.ok(box('NOT_OPENING_TEAM').indexOf('담당자 배정은 이 건을 연 영업팀에서 합니다.') > 0);
  assert.ok(box('NOT_OPENING_TEAM').indexOf('목표 기관이 되면') < 0);
  assert.ok(box('WATCH_CASE').indexOf('목표 기관이 되면 지정할 수 있습니다.') > 0);
  assert.ok(box('STATE').indexOf('지금은 지정할 수 없습니다.') > 0);
  assert.ok(box('SOMETHING_NEW').indexOf('지금은 지정할 수 없습니다.') > 0);
  assert.ok(box('').indexOf('지금은 지정할 수 없습니다.') > 0);
  assert.ok(box('이미 정한 한글 사유').indexOf('이미 정한 한글 사유') > 0);
  assert.strictEqual(pa.offText('NOT_OPENING_TEAM'), pa.T.asgOffTeam);
});

test('B4 읽기 안내: 열람 허가(승인된 요청)일 때만 열람 허가됨, 역할 열람(HEAD 등)은 읽기만', function () {
  const REQ = function (s) { return { status: s, req_id: 'R1', approver_name: '한결재', can_request: false }; };
  const grant = acc('SALES_LEAD', { prep: 'READ', proposal: 'WRITE', after: 'NONE' }, { prep: REQ('APPROVED'), after: REQ('NONE') });
  assert.ok(pa.roHtml(grant, 'bid').indexOf('열람 허가됨 — 이 구간은 읽기만 할 수 있습니다. (승인: 한결재)') > 0);
  ['HEAD', 'DEPT_HEAD', 'SALES_LEAD', 'SALES_DEPT_READ'].forEach(function (b) {
    const r = acc(b, { prep: 'READ', proposal: 'READ', after: 'READ' }, null);
    const h = pa.roHtml(r, 'prep');
    assert.ok(h.indexOf('열람 허가됨') < 0 && h.indexOf('ⓘ 이 구간은 읽기만 할 수 있습니다.') > 0, b);
  });
  assert.ok(pa.roHtml(acc('HEAD', null, null), 'bid').indexOf('열람 허가됨') < 0, '요청 길이 없는 역할');
});

test('B5 4단계: 확인할 수 없음은 체크 목록에만, 본문은 —', function () {
  assert.ok(pt.p4PtHtml(view()).indexOf('확인할 수 없음') < 0);
  assert.strictEqual((pt.p4PtHtml(view()).match(/—/g) || []).length, 2);
  assert.strictEqual(pt.p4Checks(stepOf('PT'), view())[0].text, '확인할 수 없음');
  assert.ok(pt.p4PtHtml(view({ presentation: { date: '2026-12-20', start_time: '14:00', place: '3층' } })).indexOf('2026-12-20 14:00') > 0);
});

test('B6 발표 일시·장소 계약 모양(date·start_time·place): 날짜+장소 완료, 날짜만 미완, 시간 없으면 날짜만, null·unknown 은 확인할 수 없음', function () {
  const s = stepOf('PT');
  const txt = function (v) { return pt.p4Checks(s, v)[0].text; };
  assert.strictEqual(pt.p4Done(s, view({ presentation: { date: '2026-12-20', start_time: null, place: '시청' } })), false, '시각도 필수(사용자 12-11)');
  assert.strictEqual(pt.p4Done(s, view({ presentation: { date: '2026-12-20', start_time: '14:00', place: '시청' } })), true);
  assert.strictEqual(pt.p4Done(s, view({ presentation: { date: '2026-12-20', start_time: '14:00', place: null } })), false);
  assert.strictEqual(txt(view({ presentation: { date: '2026-12-20', start_time: null, place: '시청' } })), '아직 적지 않은 칸: 시각');
  assert.strictEqual(txt(view({ presentation: { date: '2026-12-20', start_time: '14:00', place: '시청' } })), '2026-12-20 14:00 · 시청');
  const h = pt.p4PtHtml(view({ presentation: { date: '2026-12-20', start_time: null, place: '시청' } }));
  assert.ok(h.indexOf('<span class="m">2026-12-20</span>') > 0 && h.indexOf('20 ') < 0);
  assert.strictEqual(txt(view({ presentation: null })), '확인할 수 없음');
  assert.strictEqual(txt(view({ presentation: { date: '2026-12-20', start_time: '14:00', place: '시청' }, presentation_state: 'unknown' })), '확인할 수 없음');
  assert.strictEqual(pt.ptInfoOf(view({ presentation: null })).state, 'unknown');
});

// ── C. 불필요한 호출 줄이기 ──
test('C wantBoardRow·wantInstExtras: 제안서 담당자(PROPOSAL_ASSIGNEE)·열람 허가자(PROPOSAL_GRANT_PREP)는 부르지 않고, 그 밖은 지금처럼', function () {
  ['PROPOSAL_ASSIGNEE', 'PROPOSAL_GRANT_PREP'].forEach(function (b) {
    assert.strictEqual(prep.wantBoardRow({ view_basis: b }), false, b);
    assert.strictEqual(prep.wantInstExtras({ view_basis: b }), false, b);
  });
  ['SALES_ASSIGNEE', 'HEAD', 'SALES_LEAD', undefined, null].forEach(function (b) {
    assert.strictEqual(prep.wantBoardRow({ view_basis: b }), true, String(b));
    assert.strictEqual(prep.wantInstExtras({ view_basis: b }), true, String(b));
  });
  assert.strictEqual(prep.wantBoardRow(null), true);
  assert.strictEqual(prep.wantBoardRow(undefined), true);
  // 배선(정적): 호출부가 이 함수를 거친다
  assert.ok(/if \(!prep\.wantBoardRow\(d\.view\)\)/.test(PREP_SRC), 'loadDetail 의 board 호출');
  assert.ok(/if \(d && d\.view === 'IT'\) \{ S\.boardLoading = false; repaintKeep\(\); return; \}/.test(PREP_SRC), 'loadBoardRow 의 전산 응답 가드');
  assert.ok(/prep\.wantInstExtras\(d\.view\) && hcm && hcm\.gate/.test(PREP_SRC), '기관장 조회');
  assert.ok(/const extras = prep\.wantInstExtras\(v\);/.test(PREP_SRC) && /extras && hc && hc\.paneSection/.test(PREP_SRC), '요약 양식·기관장 카드');
});

// ── D. 마감일 저장 뒤 포커스 ──
test('D 저장 뒤 다시 읽는 동안 입력칸을 유지(비활성)하고 끝나면 포커스, 409 는 초안을 버리고 최신 값 + 오류 줄', function () {
  // 화면 모양: 저장 중에는 입력칸이 readonly 로 남고 [저장]은 aria-disabled
  const pd = { state: 'ok', busy: true, err: '', d: { can_edit: true, steps: [{ step_cd: 'PROPOSAL', plan_date: '2026-12-18', rev_no: 2 }] } };
  const h = pt.dueBoxHtml({ pd: pd });
  assert.ok(/id="pd-date" type="date" value="2026-12-18" readonly/.test(h) && /aria-disabled="true">저장 중…<\/button>/.test(h));
  // 배선(정적)
  const lp = PREP_SRC.slice(PREP_SRC.indexOf('function loadPlanDue('), PREP_SRC.indexOf('function onPlanDue('));
  assert.ok(/x\.keep === true && S\.pd && S\.pd\.bid === id && S\.pd\.state === 'ok' && S\.pd\.d/.test(lp), 'keep: 지금 칸을 남긴다');
  assert.ok(lp.includes("state: keep ? 'ok' : 'loading', d: keep || null, busy: !!keep"), 'keep 동안 비활성');
  assert.ok(lp.indexOf('pd.busy = false;') < lp.indexOf('if (x.refocus) S.refocus = x.refocus;'), '끝나면 포커스');
  const op = PREP_SRC.slice(PREP_SRC.indexOf('function onPlanDue('), PREP_SRC.indexOf('function onSubmit()'));
  assert.ok(op.includes('loadPlanDue(id, { force: true, keep: true, refocus: sel, done: afterSave })'), '저장 성공 뒤');
  assert.ok(/status === 409\) \{[\s\S]+current\.value = current\.defaultValue;[\s\S]+loadPlanDue\(id, \{ force: true, keep: true, refocus: sel, \[errKey\]: msg \}\)/.test(op), '409: 해당 초안 버림 + 최신 값 + 오류 줄');
});
