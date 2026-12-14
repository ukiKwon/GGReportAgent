'use strict';
// 제안서 담당자 가리기·구간 열람 요청·배정 상자·내가 담당인 건(사용자 12-07) — proposalaccess.js 순수 함수 + preptask.caseHtml 연결 + prep.js·designer.js·index.html 배선(정적).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pa = require('../js/proposalaccess.js');
const pt = require('../js/preptask.js');

const ROOT = path.join(__dirname, '..');
function src(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n'); }
const PREP_SRC = src('js/prep.js');
const DES_SRC = src('js/designer.js');
const HTML = src('index.html');

const SENTINEL_TASK = '비밀수익성확정본과제';
function view() {
  return { bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', state_name: '', progress: { done: 1, total: 3 },
    assignees: [{ emp_no: '1', name: '1대리' }],
    tasks: [{ task_cd: 'T3', name: SENTINEL_TASK, kind_cd: 'REQUIRED', judge_cd: 'FACT', state: 'TODO', can_check: false }],
    viewer: { is_assignee: false, is_head: false, can_unconfirm: false, can_request_open: false, can_withdraw_open: false, can_request_plan_approval: false, can_start_writing: false, can_cancel: false, can_upload: false } };
}
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }
function model(idx, access, extra) {
  return Object.assign({ view: view(), history: [], attach: null, role: '전산팀', meEmp: '9', row: null, marks: [], rowState: 'none', idx: idx, markBusy: {}, access: access }, extra || {});
}
function accRaw(sec, vr, asg) { return { bid_case_id: 'B1', access: { basis: 'PROPOSAL_ASSIGNEE', sections: sec, view_requests: vr, proposal_assign: asg } }; }
const REQ = function (status, o) { return Object.assign({ status: status, req_id: 'R7', approver_name: '한결재', can_request: true, approval_skip_available: false }, o || {}); };
function acc(sec, vr, asg) { return pa.parseAccess(accRaw(sec, vr, asg)); }
const MEMBER = { prep: 'NONE', proposal: 'WRITE', after: 'NONE' };

test('parseAccess: 모양이 다르면 null(= 판정하지 않는다), 맞으면 구간·요청 상태를 정리한다', function () {
  [null, undefined, {}, { access: {} }, { access: { sections: 5 } }, 'x'].forEach(function (j) { assert.strictEqual(pa.parseAccess(j), null); });
  const a = acc(MEMBER, { prep: REQ('NONE'), after: REQ('PENDING') }, null);
  assert.deepStrictEqual(a.sections, MEMBER);
  assert.strictEqual(a.view.prep.status, 'NONE');
  assert.strictEqual(a.view.after.status, 'PENDING');
  assert.strictEqual(a.view.after.req_id, 'R7');
  assert.strictEqual(a.assign, null);
  assert.strictEqual(pa.level(a, 'bid'), 'NONE');
  assert.strictEqual(pa.level(a, 'prep'), 'WRITE');
  assert.strictEqual(pa.level(a, 'agree'), 'NONE');
});

test('가림: NONE 구간은 실제 단계·과제 값이 DOM에 없고 자리표시 막대·문구·[결재 요청]만 있다', function () {
  const h = pt.caseHtml(model(0, acc(MEMBER, { prep: REQ('NONE'), after: REQ('NONE') }, null)));
  assert.ok(h.indexOf('id="pa-veil"') > 0);
  assert.ok(h.indexOf('상세 내용 확인이 필요하시면') > 0);
  assert.ok(/<button type="button" class="pa-pri" data-act="pa-view" data-sec="PREP"[^>]*>결재 요청<\/button>/.test(h));
  assert.ok(h.indexOf('<div class="pa-inner" aria-hidden="true">') > 0 && h.indexOf('pa-bar') > 0);
  assert.ok(h.indexOf(SENTINEL_TASK) < 0, '과제 이름 없음');
  ['입찰공고확인','기관 정보 분석', '수익성분석'].forEach(function (n) { assert.ok(h.indexOf(n) < 0, n + ' 없음'); });
  assert.ok(h.indexOf('ts-steps') < 0 && h.indexOf('ts-body') < 0, '단계 목록·본문 틀 없음');
});

test('가림: 가려진 구간 단추는 진행 숫자(done/total)를 내지 않고, 열린 구간은 그대로 낸다', function () {
  const h = pt.caseHtml(model(0, acc(MEMBER, { prep: REQ('NONE'), after: REQ('NONE') }, null)));
  assert.strictEqual((h.match(/class="ts-cnt"/g) || []).length, 1, '열린 구간(제안서 작성) 1곳만');
  assert.ok(h.indexOf('상세 내용 가려짐') > 0);
});

test('구간별 상태 3종: 없음 = [결재 요청], 대기 = 검정 문구 + [결재 요청 취소], 허가 = 읽기 전용 안내(가림 없음)', function () {
  const none = pt.caseHtml(model(0, acc(MEMBER, { prep: REQ('NONE'), after: REQ('NONE') }, null)));
  assert.ok(none.indexOf('data-act="pa-view"') > 0 && none.indexOf('pa-view-cancel') < 0);
  const wait = pt.caseHtml(model(0, acc(MEMBER, { prep: REQ('PENDING'), after: REQ('NONE') }, null)));
  assert.ok(/<p class="pa-ov-t">상세 내용 확인<span class="sr-only"> 결재 대기 중<\/span><\/p><button type="button" class="pa-wait" data-act="pa-view-cancel" data-req="R7" data-sec="PREP">결재 요청 취소<\/button>/.test(wait));
  assert.ok(wait.indexOf('상세 내용 확인이 필요하시면') < 0 && wait.indexOf('data-act="pa-view"') < 0);
  const ok = pt.caseHtml(model(0, acc({ prep: 'READ', proposal: 'WRITE', after: 'NONE' }, { prep: REQ('APPROVED'), after: REQ('NONE') }, null)));
  assert.ok(ok.indexOf('id="pa-veil"') < 0 && ok.indexOf('ts-detail') > 0);
  assert.ok(ok.indexOf('<b>열람 허가됨</b> — 제안 사전준비 구간은 읽기만 할 수 있습니다(승인: 한결재)') > 0 && ok.indexOf('class="gd-band"') > 0);   // 상단 띠 한 개(NEXT 176 2차)
  // 3번 구간은 구간마다 따로 — 대기
  const after = pt.caseHtml(model(idxOf('RESULT'), acc(MEMBER, { prep: REQ('NONE'), after: REQ('PENDING', { req_id: 'R9' }) }, null)));
  assert.ok(after.indexOf('data-req="R9" data-sec="AFTER"') > 0);
});

test('결재 요청 권한이 없으면(can_request false·요청 길 없음) 단추 없이 안내 한 줄', function () {
  const h = pt.caseHtml(model(0, acc({ prep: 'NONE', proposal: 'WRITE', after: 'NONE' }, { prep: REQ('NONE', { can_request: false }), after: null }, null)));
  assert.ok(h.indexOf('id="pa-veil"') > 0 && h.indexOf('data-act="pa-view"') < 0 && h.indexOf('이 구간의 상세 내용은 확인할 수 없습니다.') > 0);
});

test('담당 아님(세 구간 모두 NONE이고 요청 길 없음): 담당자 배정 후 확인할 수 있습니다. 한 줄만', function () {
  const h = pt.caseHtml(model(0, acc({ prep: 'NONE', proposal: 'NONE', after: 'NONE' }, null, null)));
  assert.ok(h.indexOf('담당자 배정 후 확인할 수 있습니다.') > 0);
  assert.ok(h.indexOf('ts-detail') < 0 && h.indexOf('ts-phases') < 0 && h.indexOf(SENTINEL_TASK) < 0);
});

test('판정은 역할이 아니라 access: 영업부장이어도 NONE이면 가려지고, 전산팀이어도 WRITE면 가려지지 않는다', function () {
  const veil = pt.caseHtml(model(0, acc(MEMBER, { prep: REQ('NONE'), after: REQ('NONE') }, null), { role: '영업부장' }));
  assert.ok(veil.indexOf('id="pa-veil"') > 0);
  const open = pt.caseHtml(model(0, acc({ prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, null, null), { role: '전산팀' }));
  assert.ok(open.indexOf('id="pa-veil"') < 0 && open.indexOf('ts-detail') > 0 && open.indexOf('class="pa-ro"') < 0);
  const own = fs.readFileSync(path.join(ROOT, 'js', 'proposalaccess.js'), 'utf8');
  assert.ok(own.indexOf('m.role') < 0 && own.indexOf('myRole') < 0 && own.indexOf('.team') < 0, '판정 코드에 역할 없음');
});

test('폴백: access가 없으면(응답 없음·404) 화면은 access 키가 없을 때와 똑같다(블러·상자 없음)', function () {
  const base = model(0, undefined); delete base.access;
  const a = pt.caseHtml(base), b = pt.caseHtml(model(0, null));
  assert.strictEqual(a, b);
  assert.ok(a.indexOf('pa-veil') < 0 && a.indexOf('pa-assign') < 0 && a.indexOf('ts-detail') > 0);
  // 제안서 작성 구간에도 상자 없음
  assert.ok(pt.caseHtml(model(idxOf('PREP_PLAN'), null)).indexOf('pa-assign') < 0);
});

test('ctl.load: 404·오류·모양이 다른 응답은 모두 null', async function () {
  const mk = function (fn) { return pa.ctl({ req: fn, ui: function (s, b) { return { screen: s, button: b }; } }); };
  assert.strictEqual(await mk(function () { return Promise.reject(Object.assign(new Error('x'), { status: 404 })); }).load('B1'), null);
  assert.strictEqual(await mk(function () { return Promise.resolve({}); }).load('B1'), null);
  const calls = [];
  const ok = await mk(function (m, u, b, ui) { calls.push([m, u, ui]); return Promise.resolve(accRaw(MEMBER, {}, null)); }).load('B 1');
  assert.strictEqual(ok.sections.proposal, 'WRITE');
  assert.strictEqual(calls[0][1], '/bidcases/B%201/access');
});

test('요청 body·주소·화면 id: 서버 계약대로', function () {
  assert.deepStrictEqual(pa.viewBody('PREP', '  근거 확인 ', true), { section_cd: 'PREP', reason: '근거 확인', skip_approval: true });
  assert.deepStrictEqual(pa.viewBody('AFTER', '', false), { section_cd: 'AFTER' });
  assert.deepStrictEqual(pa.assignBody('E1', '', true), { emp_no: 'E1', skip_approval: true });
  assert.deepStrictEqual(pa.assignBody('E1'), { emp_no: 'E1' });
  assert.strictEqual(pa.viewUrl('B1'), '/bidcases/B1/view-requests');
  assert.strictEqual(pa.assignUrl('B1'), '/bidcases/B1/proposal-assignees/requests');
  assert.strictEqual(pa.releaseUrl('B1', 'E 1'), '/bidcases/B1/proposal-assignees/E%201');
  assert.deepStrictEqual(pa.UI, { screen: 'prep_detail', list: 'proposal_assign', assign: 'proposal_assign', release: 'proposal_release', view: 'view_request' });
  const J = path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'ItAssignUiIds.java');
  if (fs.existsSync(J)) {
    const j = fs.readFileSync(J, 'utf8');
    ['"prep_detail"', '"proposal_assign"', '"proposal_release"', '"view_request"'].forEach(function (s) { assert.ok(j.indexOf(s) > 0, s + ' 서버 허용 목록'); });
  }
});

test('오류 코드 문구: 10개 코드 모두 사용자 문구, 그 밖은 상태별 기본 문구', function () {
  ['NOT_PROPOSAL_MEMBER', 'TOO_MANY_PROPOSAL_ASSIGNEES', 'APPROVER_NOT_RESOLVED', 'APPROVAL_SKIP_NOT_NEEDED', 'APPROVAL_SKIP_OFF', 'STATE_CHANGED',
    'PROPOSAL_REQ_PENDING', 'ASSIGNED_ALREADY', 'WATCH_APPROVAL_BLOCKED', 'VIEW_REQ_OPEN'].forEach(function (c) {
    const t = pa.errText(c, 400);
    assert.ok(/[가-힣]/.test(t) && t.indexOf(c) < 0 && t !== pa.errText('', 500), c);
  });
  assert.ok(pa.errText('', 403).indexOf('권한') > 0);
  assert.ok(pa.errText('', 500).indexOf('다시 시도') > 0);
});

const ASG = {
  assignees: [{ emp_no: 'E1', name: '김전산', org_label: '전산팀', kind_cd: 'IT' }], pending: [{ req_id: 'R5', subject_name: '박정보', kind_cd: 'IT', approver_name: '오부장' }],
  candidates: [{ emp_no: 'E1', name: '김전산', kind_cd: 'IT', approver_name: '박정보', approver_resolved: true },
    { emp_no: 'E2', name: '박정보', kind_cd: 'IT', approver_name: '오부장', approver_resolved: true },
    { emp_no: 'E3', name: '이디자', kind_cd: 'DS', approver_name: '한결재', approver_resolved: true },
    { emp_no: 'E4', name: '최무결', kind_cd: 'DS', approver_name: '', approver_resolved: false }],
  can_request: true, approval_skip_available: false, max_assignees: 10 };

test('배정 상자: 영업 개설 팀(access.proposal_assign)에게만, 관심 건은 비활성 문구', function () {
  const on = acc({ prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, null, { enabled: true, reason: '' });
  const asg = { assign: { id: 'B1', state: 'ok', d: pa.parseAssignees(ASG) }, sel: [], skip: false };
  const h = pt.caseHtml(model(idxOf('PREP_PLAN'), on, { pa: asg }));
  assert.ok(h.indexOf('id="pa-assign"') > 0 && h.indexOf('작성 담당자 배정') > 0);
  // 12-07: 배정 상자는 구간 머리가 아니라 1단계 본문 안에 있고, 상자 맨 아래에 제출 마감일 칸이 붙는다
  assert.ok(h.indexOf('id="ts-body"') < h.indexOf('id="pa-assign"') && h.indexOf('id="pa-assign"') < h.indexOf('class="pa-due"'), '배정 상자는 본문 안, 마감일은 그 아래');
  // 다른 단계 본문에는 상자가 없다
  assert.ok(pt.caseHtml(model(idxOf('PREP_WRITE'), on, { pa: asg })).indexOf('id="pa-assign"') < 0);
  const none = pt.caseHtml(model(idxOf('PREP_PLAN'), acc({ prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, null, null), { pa: asg }));
  assert.ok(none.indexOf('pa-assign') < 0, 'proposal_assign 없으면 상자 없음');
  assert.ok(none.indexOf('id="pd-sec"') > 0 && none.indexOf('class="pa-due"') > 0, '상자가 없으면 마감일은 따로 한 상자');
  const off = pa.assignBoxHtml(acc({ prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, null, { enabled: false, reason: 'WATCH' }), null);
  assert.ok(off.indexOf('목표 기관이 되면 지정할 수 있습니다.') > 0 && off.indexOf('pa-off') > 0 && off.indexOf('disabled') > 0 && off.indexOf('pa-asg-req') < 0);
});

test('배정 상자 3상태: 후보 고르기·대기·배정됨 + 상한 10·결재자·건너뛰기', function () {
  const on = acc({ prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, null, { enabled: true, reason: '' });
  const d = pa.parseAssignees(ASG);
  const box = function (dd, extra) { return pa.assignBoxHtml(on, Object.assign({ assign: { id: 'B1', state: 'ok', d: dd }, sel: [], skip: false }, extra || {})); };
  const h = box(d, { sel: ['E3'] });
  assert.ok(h.indexOf('배정 1 / 10명 · 대기 1건') > 0);
  assert.ok(h.indexOf('결재 대기 중') > 0 && h.indexOf('data-act="pa-asg-cancel" data-req="R5"') > 0, '대기');
  assert.ok(h.indexOf('현재 배정된 사람') > 0 && h.indexOf('data-act="pa-asg-rel" data-emp="E1"') > 0, '배정됨');
  assert.ok(h.indexOf('data-emp="E1" aria-label="김전산 선택"') < 0, '이미 배정된 사람은 후보에서 뺀다');
  assert.ok(h.indexOf('id="pa-asg-open"') > 0 && h.indexOf('+ 담당자 추가') > 0 && h.indexOf('pa-cand') < 0 && h.indexOf('data-act="pa-x-lpick"') < 0, '상자에는 후보 표 대신 [+ 담당자 추가]');
  assert.ok(h.indexOf('pa-skip') < 0, '건너뛰기 불가 환경에서는 체크 없음');
  assert.ok(box(pa.parseAssignees(Object.assign({}, ASG, { approval_skip_available: true }))).indexOf('pa-skip') < 0, '건너뛰기 체크는 창 안으로 옮김');
  const ten = [];
  for (let i = 0; i < 10; i += 1) ten.push({ emp_no: 'X' + i, name: 'n' + i, org_label: '', kind_cd: 'IT' });
  const full = box(pa.parseAssignees(Object.assign({}, ASG, { assignees: ten })));
  assert.ok(full.indexOf('10명까지 지정할 수 있습니다') > 0 && full.indexOf('pa-asg-req') < 0, '상한');
  const ro = box(pa.parseAssignees(Object.assign({}, ASG, { can_request: false })));
  assert.ok(ro.indexOf('pa-asg-rel') < 0 && ro.indexOf('pa-asg-req') < 0 && ro.indexOf('pa-asg-cancel') < 0, '요청 권한 없으면 단추 없음');
  assert.ok(pa.assignBoxHtml(on, { assign: { id: 'B1', state: 'loading' } }).indexOf('불러오는 중') > 0);
  assert.ok(pa.assignBoxHtml(on, { assign: { id: 'B1', state: 'err' } }).indexOf('data-act="pa-asg-retry"') > 0);
});

test('열람 요청 창: 결재자·사유·건너뛰기(approval_skip_available일 때만)·제출·닫기', function () {
  const h = pa.viewDialogHtml({ inst: '가람시', secName: '제안 사전준비', approver: '한결재', skip: false });
  assert.ok(h.indexOf('열람 결재 요청') > 0 && h.indexOf('role="dialog"') > 0 && h.indexOf('aria-modal="true"') > 0);
  assert.ok(h.indexOf('<b>한결재</b>') > 0 && h.indexOf('(이 건의 영업팀장)') > 0 && h.indexOf('요청 사유 (선택)') > 0);
  assert.ok(h.indexOf('pa-dlg-skip') < 0);
  assert.ok(/id="pa-dlg-close"[^>]*>닫기<\/button><button type="button" class="pa-pri" id="pa-dlg-go"[^>]*>제출<\/button>/.test(h));
  const sk = pa.viewDialogHtml({ inst: '', secName: '협약 및 사후 관리', approver: '', skip: true });
  assert.ok(sk.indexOf('id="pa-dlg-skip"') > 0 && sk.indexOf('처리자는 요청자(나)로 기록됩니다.') > 0 && sk.indexOf('결재자:') < 0);
  assert.ok(pa.viewDialogHtml({ inst: '<b>x</b>', secName: 's', approver: '', skip: false }).indexOf('<b>x</b>') < 0, '이스케이프');
});

test('accessibleIdx: 처음 보일 단계가 가려진 구간이면 열린 구간 입구로 옮긴다', function () {
  const a = acc(MEMBER, { prep: REQ('NONE'), after: REQ('NONE') }, null);
  const i = pa.accessibleIdx(pt, 0, a, view(), null, []);
  assert.strictEqual(pt.phaseOf(i), 'prep');
  assert.strictEqual(pa.accessibleIdx(pt, idxOf('PREP_PLAN'), a, view(), null, []), idxOf('PREP_PLAN'));
  assert.strictEqual(pa.accessibleIdx(pt, 0, null, view(), null, []), 0, 'access 없으면 그대로');
});

test('읽기 전용: 단추·입력을 없애고 보기 단추는 남긴다(lockReadOnly)', function () {
  function node(attrs, tag) {
    const n = { tagName: tag, attrs: attrs || {}, parentNode: null, classList: { contains: function (c) { return (attrs.class || '') === c; } }, type: attrs.type || '',
      getAttribute: function (k) { return k in n.attrs ? n.attrs[k] : null; } };
    return n;
  }
  const btns = [node({ 'data-act': 'upload' }, 'BUTTON'), node({ 'data-act': 'ts-next' }, 'BUTTON'), node({ 'data-act': 'download' }, 'BUTTON'), node({ 'data-act': 'sh-save' }, 'BUTTON')];
  const inputs = [node({ type: 'text' }, 'INPUT'), node({ type: 'checkbox' }, 'INPUT'), node({}, 'TEXTAREA')];
  const removed = [];
  btns.forEach(function (b) { b.parentNode = { removeChild: function (x) { removed.push(x.attrs['data-act']); } }; });
  const box = { querySelectorAll: function (sel) { return sel === 'button' ? btns : inputs; } };
  pa.lockReadOnly(box);
  assert.deepStrictEqual(removed, ['upload', 'sh-save']);
  assert.strictEqual(inputs[0].readOnly, true);
  assert.strictEqual(inputs[1].disabled, true);
  assert.strictEqual(inputs[2].readOnly, true);
});

test('내가 담당인 건 카드: 건마다 [제안서 작성으로 이동], 없으면 한 줄, 응답 없으면 카드 없음', async function () {
  const items = [{ bid_case_id: 'B1', institution_name: '가람시청', state_name: '작성 중', kind_cd: 'IT', assigned_at: '2026-12-07T10:00:00+09:00' },
    { bid_case_id: 'B2', institution_name: '<i>나래</i>', state_name: '', kind_cd: 'DS', assigned_at: '' }];
  const h = pa.myCasesHtml(items, false);
  assert.ok(h.indexOf('내가 담당인 건') > 0 && h.indexOf('2건') > 0 && h.indexOf('data-act="pa-go-case" data-bid="B1"') > 0 && h.indexOf('data-bid="B2"') > 0);
  assert.ok(h.indexOf('2026-12-07') > 0 && h.indexOf('<i>나래</i>') < 0 && h.indexOf('>전산<') > 0 && h.indexOf('>디자인<') > 0);
  assert.strictEqual(pa.myCasesHtml([], false), '');
  assert.ok(pa.myCasesHtml([], true).indexOf('담당으로 배정된 건이 없습니다.') > 0);
  assert.ok(pa.myCasesHtml([], true).indexOf('class="tb-empty"') > 0 && pa.myCasesHtml([], true).indexOf('<th scope="col">') > 0);   // 12-12 빈 표
  const em = pa.myCasesHtml([], true);   // 12-14 사용자 A안 — 칸마다 '—' 대신 colspan 한 칸 + 문구
  const emRow = em.slice(em.indexOf('<tr class="tb-empty">'), em.indexOf('</tr>', em.indexOf('<tr class="tb-empty">')));
  assert.strictEqual((emRow.match(/<td/g) || []).length, 1);
  assert.ok(emRow.indexOf('<td colspan="5">') >= 0 && emRow.indexOf('담당으로 배정된 건이 없습니다.') > 0 && emRow.indexOf('—') < 0);
  assert.ok(em.indexOf('class="pa-note"') < 0, '표 아래 문장 없음');
  assert.strictEqual((em.match(/<th(?:>| (?!scope="col"))/g) || []).length, 0, '모든 th 에 scope=col');
  const host = function () { return { innerHTML: 'x', hidden: false, onclick: null, querySelector: function () { return null; } }; };
  const h1 = host();
  await pa.mountMyCases(h1, { fetch: function () { return Promise.resolve({ ok: false }); } });
  assert.strictEqual(h1.hidden, true); assert.strictEqual(h1.innerHTML, '');
  const h2 = host();
  await pa.mountMyCases(h2, { fetch: function () { return Promise.reject(new Error('net')); } });
  assert.strictEqual(h2.hidden, true);
  const h3 = host();
  await pa.mountMyCases(h3, { fetch: function (u) { assert.strictEqual(u, '/me/proposal-cases'); return Promise.resolve({ ok: true, json: function () { return Promise.resolve({ items: items }); } }); } });
  assert.strictEqual(h3.hidden, false); assert.ok(h3.innerHTML.indexOf('pa-go-case') > 0);
});

test('배선(정적): prep.js·designer.js·index.html', function () {
  assert.ok(/PA\(\) \? PA\(\)\.load\(id\) : Promise\.resolve\(null\)/.test(PREP_SRC), 'loadDetail이 access를 상세보다 먼저 받는다');
  assert.ok(/access: r\[2\] \|\| null/.test(PREP_SRC), '응답 없으면 null');
  assert.ok(/act\.indexOf\('pa-'\) === 0/.test(PREP_SRC) && /\^pa-\//.test(PREP_SRC), '클릭·변경 위임');
  assert.ok(/kind === 'pa'/.test(PREP_SRC), 'Esc로 닫힐 때 포커스 복귀');
  assert.ok(HTML.indexOf('<script src="js/proposalaccess.js"></script>') > 0 && HTML.indexOf('js/proposalaccess.js') < HTML.indexOf('js/preptask.js'), '스크립트 순서');
  assert.ok(HTML.indexOf('id="dg-mycases"') > 0 && /mountMyCases\(\);/.test(DES_SRC));
  ['.pa-veil', '.pa-ov', '.pa-wait', '.pa-pri', '.pa-sec', '.pa-ro'].forEach(function (c) { assert.ok(HTML.indexOf(c.replace('.pa-veil', '.pa-inner')) > 0, c + ' CSS'); });
  assert.ok(/\.pa-inner \{[^}]*filter:blur\(6px\)/.test(HTML));
});
