'use strict';
// 관심(♥) 건 담당자 규칙(사용자 12-11) — ♥를 켠 사람이 늘 담당, 혼자 준비한다. 서버 viewer 필드(assignee_locked·can_owner_rejoin 등)가 있을 때만 켜지는 분기를 확인한다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const prep = require('../js/prep.js');
const pa = require('../js/proposalaccess.js');
const pt = require('../js/preptask.js');
const tm = require('../js/team.js');

const PREP_SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');

test('1 시작 잠금: 사람 고르기 없이 본인 고정, 버튼은 늘 켜짐', function () {
  const m = { kind: 'open', direct: true, locked: true, sel: ['9'], candState: 'ok', cands: [], reason: '' };
  const h = prep.modalHtml(m, { name: '노원구청', meEmp: '9' });
  assert.ok(h.indexOf('사전준비 시작 — 노원구청') > 0);
  assert.ok(h.indexOf('담당: 본인 (♥를 켠 사람)') > 0);
  assert.ok(h.indexOf('pp-open-q') < 0 && h.indexOf('pp-open-picks') < 0 && h.indexOf('1~10명') < 0);
  assert.strictEqual(prep.modalState(m, false).canGo, true);
  assert.strictEqual(prep.modalState(Object.assign({}, m, { sel: [] }), false).canGo, true);
  assert.strictEqual(prep.modalState(m, true).canGo, false);
});

test('2 변경 잠금: 주인 줄은 체크된 채 잠기고 다른 담당은 뺄 수 있다', function () {
  const base = { kind: 'open', change: true, locked: true, owner: '9', cur: ['9', '2'], sel: ['9', '2'],
    curList: [{ emp_no: '9', name: '주인' }, { emp_no: '2', name: '동료' }], candState: 'ok', reason: '' };
  const h = prep.modalBodyHtml(base, { meEmp: '9' });
  assert.ok(h.indexOf('pp-open-q') < 0);
  assert.ok(h.indexOf('data-emp="9" checked disabled data-lock="1"') > 0);
  assert.ok(/data-emp="2" checked>/.test(h), '다른 담당 줄은 잠기지 않는다');
  assert.ok(h.indexOf('♥를 켠 사람 · 뺄 수 없음') > 0);
  assert.ok(h.indexOf(prep.T.changeNoteWatch) > 0);
  assert.ok(h.indexOf(prep.T.lockedNoOwner) < 0);
  const gone = prep.modalBodyHtml(Object.assign({}, base, { cur: ['2'], sel: ['2'], curList: [{ emp_no: '2', name: '동료' }] }), { meEmp: '9' });
  assert.ok(gone.indexOf(prep.T.lockedNoOwner) > 0);
  // 회귀: 잠금 없는 변경 모달은 기존 그대로
  const plain = prep.modalBodyHtml({ kind: 'open', change: true, cur: ['1'], sel: ['1'], reason: '', candState: 'ok', cands: [] }, {});
  assert.ok(plain.indexOf('pp-open-q') > 0 && plain.indexOf(prep.T.changeNote) > 0);
});

test('3 상세 상단 단추: [내가 다시 맡기]가 [중단…]보다 앞', function () {
  const h = prep.headActionHtml({ state_cd: 'IN_PROGRESS', viewer: { can_owner_rejoin: true, can_cancel: true } });
  const a = h.indexOf('data-act="owner-rejoin"'), b = h.indexOf('data-act="abort-open"');
  assert.ok(a >= 0 && b > a);
  assert.ok(h.indexOf('>내가 다시 맡기<') > 0);
  const old = prep.headActionHtml({ state_cd: 'IN_PROGRESS', viewer: { can_cancel: true } });
  assert.ok(old.indexOf('owner-rejoin') < 0 && old.indexOf('data-act="abort-open"') > 0);
  assert.strictEqual(prep.headActionHtml({ state_cd: 'IN_PROGRESS', viewer: {} }), '');
});

test('3b 머리 [중단…] 단추에 붉은 배경 클래스(활성·꺼짐 모두)', function () {
  const on = prep.headActionHtml({ state_cd: 'IN_PROGRESS', viewer: { can_cancel: true } });
  assert.ok(/<button[^>]*data-act="abort-open"[^>]*class="pp-abort-btn"/.test(on) && on.indexOf(' disabled') < 0);
  const off = prep.headActionHtml({ state_cd: 'APPROVAL_PENDING', viewer: {} }, prep.LEAD);
  assert.ok(/data-act="abort-open" class="pp-abort-btn" disabled/.test(off));
});

test('4 시작 단추 이름: 관심 건은 사전준비 시작', function () {
  const on = prep.endHtml({ state_cd: 'CONFIRMED', viewer: { can_start_prep: true, can_request_open: false, assignee_locked: true } }, {});
  assert.ok(on.indexOf('>사전준비 시작<') > 0 && on.indexOf('>담당자 지정<') < 0);
  const off = prep.endHtml({ state_cd: 'CONFIRMED', viewer: { can_start_prep: true, can_request_open: false } }, {});
  assert.ok(off.indexOf('>담당자 지정<') > 0);
});

test('5 오류: 관심 건 코드는 서버 문구 우선, 없으면 화면 문구, 닫고 다시 읽는다', function () {
  const a = prep.errorInfo(400, { code: 'WATCH_SOLO_ASSIGNEE', message: '서버 문구' }, [], 'prepstart');
  assert.strictEqual(a.text, '서버 문구');
  assert.strictEqual(a.after, 'closeReload');
  assert.strictEqual(prep.errorInfo(400, { code: 'WATCH_SOLO_ASSIGNEE' }, [], 'prepstart').text, prep.T.errWatchSolo);
  const c = prep.errorInfo(400, { code: 'WATCH_OWNER_FIXED' }, [], 'change');
  assert.strictEqual(c.text, prep.T.errWatchOwner);
  assert.strictEqual(c.after, 'closeReload');
  assert.strictEqual(prep.errorInfo(400, { message: '담당자는 1~10명입니다.' }, [], 'prepstart').text, '담당자는 1~10명입니다.');
});

test('6 읽기 안내: 관심 건 주인에게만 시작·복귀 안내, 열람 허가가 우선', function () {
  const acc = { basis: 'SALES_DEPT_READ', sections: { prep: 'READ' } };
  const s = pa.roHtml(acc, 'prep', { state_cd: 'CONFIRMED', viewer: { is_watch_owner: true, can_start_prep: true } });
  assert.ok(s.indexOf('[사전준비 시작]을 누르면 바로 쓸 수 있습니다') > 0);
  assert.ok(s.indexOf('이 구간은 읽기만 할 수 있습니다.') < 0);
  assert.ok(pa.roHtml(acc, 'prep', { state_cd: 'IN_PROGRESS', viewer: { can_owner_rejoin: true } }).indexOf('[내가 다시 맡기]') > 0);
  assert.ok(pa.roHtml(acc, 'prep', { viewer: {} }).indexOf(pa.T.roRole) > 0);
  assert.ok(pa.roHtml(acc, 'prep').indexOf(pa.T.roRole) > 0);
  const grant = pa.roHtml({ basis: 'PROPOSAL_GRANT_PREP', sections: { prep: 'READ' } }, 'prep', { state_cd: 'IN_PROGRESS', viewer: { can_owner_rejoin: true } });
  assert.ok(grant.indexOf('[내가 다시 맡기]') < 0 && grant.indexOf('열람 허가됨') > 0);
});

test('7 소스 배선: 주인 복귀는 즉시 변경 끝점을 쓴다', function () {
  assert.ok(/req\('POST', base\(S\.selected\) \+ '\/assignees\/change', \{ add_emp_nos: \[me\], remove_emp_nos: \[\], reason: T\.rejoinReason \}, ui\('prep_detail', 'assignee_change'\)\)/.test(PREP_SRC));
  assert.strictEqual(prep.T.rejoinReason, '관심 건 주인 담당 복귀');
});

test('8 담당 변경 단추: 관심 건은 담당이 혼자면 숨기고 둘 이상이면 보인다', function () {
  const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'NONE', name: '시작 전' }];
  const row = { bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', state_name: '사전준비 중', ended: false,
    assignee_names: ['1대리'], can_view: true, can_check: true, is_mine: true, cells: {} };
  function mk(as) {
    return { view: { bid_case_id: 'B1', institution_id: 'I1', institution_name: '청주시', state_cd: 'IN_PROGRESS', progress: { done: 0, total: 0 },
      confirmed_by: { emp_no: '1', name: '1대리' }, assignees: as, tasks: [], open_request: null, plan_request: null,
      viewer: { is_assignee: true, assignee_locked: true } },
      history: [], attach: null, role: '영업팀', meEmp: '1', row: row, marks: MARKS, rowState: 'none', idx: 0, markBusy: {} };
  }
  const one = pt.bodyHtml(mk([{ emp_no: '1', name: '1대리' }]));
  assert.ok(one.indexOf('data-act="assignee-change"') < 0);
  assert.ok(one.indexOf(pt.T.changeAssigneeNoteWatch) > 0);
  const two = pt.bodyHtml(mk([{ emp_no: '1', name: '1대리' }, { emp_no: '2', name: '배지아' }]));
  assert.ok(two.indexOf('data-act="assignee-change"') > 0);
});

test('9 담당자 변경 상태 문구: 결재형·즉시형·결재 대기 중', function () {
  const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'NONE', name: '시작 전' }];
  const row = { bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', state_name: '사전준비 중', ended: false,
    assignee_names: ['1대리'], can_view: true, can_check: true, is_mine: true, cells: {} };
  function mk(vw) {
    return { view: { bid_case_id: 'B1', institution_id: 'I1', institution_name: '청주시', state_cd: 'IN_PROGRESS', progress: { done: 0, total: 0 },
      confirmed_by: { emp_no: '1', name: '1대리' }, assignees: [{ emp_no: '1', name: '1대리' }], tasks: [], open_request: null, plan_request: null,
      viewer: Object.assign({ is_assignee: true }, vw) },
      history: [], attach: null, role: '영업팀', meEmp: '1', row: row, marks: MARKS, rowState: 'none', idx: 0, markBusy: {} };
  }
  const appr = pt.bodyHtml(mk({ assignee_change_mode: 'APPROVAL' }));
  assert.ok(appr.indexOf(pt.T.changeAssigneeNoteApproval) > 0 && appr.indexOf(pt.T.changeAssigneeNoteDirect) < 0);
  assert.ok(appr.indexOf('data-act="assignee-change"') > 0 && appr.indexOf('aria-disabled') < 0);
  const dir = pt.bodyHtml(mk({ assignee_change_mode: 'DIRECT' }));
  assert.ok(dir.indexOf(pt.T.changeAssigneeNoteDirect) > 0 && dir.indexOf(pt.T.changeAssigneeNoteApproval) < 0);
  const pend = pt.bodyHtml(mk({ assignee_change_mode: 'APPROVAL', assignee_change_pending_req_id: 77 }));
  assert.ok(pend.indexOf(pt.T.changeAssigneePending) > 0);
  assert.ok(/data-act="assignee-change" disabled aria-describedby="ts-asg-pending">/.test(pend));
  assert.ok(pend.indexOf('aria-disabled') < 0 && !/data-act="assignee-change"[^>]*title=/.test(pend));
  assert.ok(pend.indexOf(pt.T.changeAssigneeNoteApproval) < 0);
  assert.ok(pt.T.changeAssigneePending.indexOf('결재') > 0 && pt.T.changeAssigneePending.indexOf('승인') < 0);
  // 결재 대기 문구만 빨강 클래스(ts-note-pending) — 다른 상태에는 붙지 않는다
  assert.ok(pend.indexOf('<p id="ts-asg-pending" class="ts-note ts-note-pending">' + pt.T.changeAssigneePending + '</p>') > 0);
  assert.ok(appr.indexOf('ts-note-pending') < 0 && dir.indexOf('ts-note-pending') < 0);
});

test('9 줄 잠금 옵션: lock을 안 주면 출력이 바뀌지 않는다', function () {
  const list = [{ emp_no: '1', name: '가' }];
  const a = tm.picksHtml(list, ['1'], { max: 10 });
  assert.ok(a.indexOf('data-lock') < 0 && a.indexOf(' lock') < 0);
  const b = tm.picksHtml(list, ['1'], { max: 10, lock: ['1'], lockText: '뺄 수 없음!' });
  assert.ok(b.indexOf('data-lock="1"') > 0 && b.indexOf('뺄 수 없음!') > 0);
});
