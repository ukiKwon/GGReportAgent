'use strict';
// NEXT 176 2차(사용자 12-12 확정): 기관 상세 상단 알림은 띠 한 개 + [다른 알림 n건] 팝업, 완료 조건 문장은 [내용 보기] 팝업.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const prep = require('../js/prep.js');
const pt = require('../js/preptask.js');
const pa = require('../js/proposalaccess.js');
const pb = require('../js/prepboard.js');

const PT_SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'preptask.js'), 'utf8');
const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'IN_PROGRESS', name: '진행' }, { mark_cd: 'NA', name: '비대상' }, { mark_cd: 'NONE', name: '시작 전' }];
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }

function nb(over) {
  return Object.assign({ applicable: true, mode: 'fact_only', institution_id: 'I1', round_seq: 3, rev_no: 2, status_cd: 'NO_BID',
    handled_at: null, handler_name: null, can_ack: false }, over || {});
}
function view(state, over) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '청주시', state_cd: state, state_name: '', progress: { done: 0, total: 0 },
    confirmed_by: null, assignees: [], tasks: [], open_request: null, viewer: { is_assignee: true } }, over || {});
}
function notice(v, extra) { return prep.caseNoticeHtml(Object.assign({ view: v, history: [] }, extra || {})); }
function bands(h) { return (String(h).match(/class="(?:gd-band|pp-banner)[ "]/g) || []).length; }

test('우선순위: 잠금 > 입찰 없음 > 읽기 전용, 1순위만 띠로 그리고 나머지는 [다른 알림 2건] 팝업', function () {
  const v = view('IN_PROGRESS', { viewer: { is_assignee: false }, proposal_submit: { lead_locked: true, lead_lock_reason: 'CHECKED' }, nobid_notice: nb() });
  const h = notice(v);
  assert.ok(h.indexOf('<div class="pp-banner is-lock"') === 0);
  assert.ok(h.indexOf('data-gd-pop="pp-more"') > 0 && h.indexOf('다른 알림 2건') > 0);
  assert.ok(h.indexOf('<template id="pp-more-tpl" data-title="다른 알림">') > 0);
  assert.ok(h.indexOf('<li><b>입찰 없음</b>') > 0 && h.indexOf('<li><b>읽기 전용</b>') > 0);
});

test('우선순위: 입찰 없음 > 취소', function () {
  const v = view('CANCELLED', { state_name: '중단(미참여)', nobid_notice: nb() });
  const h = notice(v);
  assert.ok(h.indexOf('<div class="pp-banner is-nobid"') === 0);
  assert.ok(h.indexOf('<li><b>중단(미참여)</b>') > h.indexOf('<template id="pp-more-tpl"'));
});

test('하나뿐이면 [다른 알림] 단추·template 없음, 알림이 없으면 빈 문자열', function () {
  assert.strictEqual(notice(view('IN_PROGRESS')), '');
  const only = notice(view('IN_PROGRESS', { nobid_notice: nb() }));
  assert.ok(only.indexOf('pp-more') < 0 && only.indexOf('<template') < 0);
});

test('읽기 전용만: 띠 하나, 정확한 모양', function () {
  const h = notice(view('IN_PROGRESS', { viewer: { is_assignee: false } }));
  assert.strictEqual(h, '<div class="gd-band" role="note"><span class="gd-t"><b>읽기 전용</b> — 과제 체크와 파일 올리기는 담당자만 합니다</span></div>');
});

test('담당자 지정 전(CONFIRMED·OPEN_PENDING): 띠 하나, 다음 한 걸음 줄 함수는 없다', function () {
  const h = notice(view('CONFIRMED'));
  assert.ok(h.indexOf('<b>담당자 지정 전</b> — 지정이 끝나면 파일 올리기·제안서 작성·제출서류를 시작합니다') > 0);
  assert.ok(h.indexOf('pp-next') < 0 && h.indexOf('다음 한 걸음') < 0);
  assert.ok(notice(view('OPEN_PENDING')).indexOf('<b>담당자 지정 전</b>') > 0);
  assert.strictEqual(prep.nextLine, undefined);
});

test('취소 사유: 사유가 있으면 줄표와 함께, 없으면(null) 줄표 없이', function () {
  const v = view('CANCELLED', { state_name: '중단(미참여)' });
  const h = notice(v, { history: [{ event_cd: 'CANCEL', from_state: 'IN_PROGRESS', reason: '입찰 불참', logged_at: '2026-11-11T10:00:00+09:00' }] });
  assert.ok(h.indexOf('<b>중단(미참여)</b> — 사유: 입찰 불참') > 0 && h.indexOf('is-warn') < 0 && h.indexOf('class="gd-band"') >= 0);   // 취소는 끝난 사실 — 주황이 아니라 중립 띠(design-reviewer B-1)
  const n = notice(v, { history: [{ event_cd: 'CANCEL', from_state: 'IN_PROGRESS', reason: null, logged_at: '2026-11-11T10:00:00+09:00' }] });
  assert.ok(n.indexOf('<b>중단(미참여)</b></span>') > 0 && n.indexOf(' — ') < 0);
});

test('한 번에 하나: 상태 × 잠금 × 입찰 없음 × 담당자 조합마다 띠는 최대 1개', function () {
  ['CONFIRMED', 'OPEN_PENDING', 'IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING', 'CANCELLED'].forEach(function (st) {
    [false, true].forEach(function (lock) {
      [false, true].forEach(function (nbOn) {
        [false, true].forEach(function (asg) {
          const v = view(st, { viewer: { is_assignee: asg }, nobid_notice: nbOn ? nb() : null,
            proposal_submit: lock ? { lead_locked: true, lead_lock_reason: 'CHECKED' } : null });
          const h = notice(v);
          assert.ok(bands(h) <= 1, st + ' ' + lock + ' ' + nbOn + ' ' + asg);
        });
      });
    });
  });
});

test('구간 읽기 전용 연결: 제안서 담당자 화면은 상단 띠 한 개 + [작업함으로 이동], 옛 pa-ro 줄은 없다', function () {
  const acc = pa.parseAccess({ access: { basis: 'PROPOSAL_ASSIGNEE', sections: { prep: 'NONE', proposal: 'WRITE', after: 'NONE' }, view_requests: null, proposal_assign: null } });
  const m = { view: view('IN_PROGRESS', { viewer: { is_assignee: false } }), history: [], attach: null, role: '영업팀', meEmp: '1', row: null, marks: MARKS, rowState: 'none', idx: idxOf('PREP_PLAN'), markBusy: {}, access: acc };
  const h = pt.caseHtml(m);
  assert.strictEqual((h.match(/class="gd-band"/g) || []).length, 1);
  const bi = h.indexOf('class="gd-band"'), ai = h.indexOf('class="gd-acts"');
  assert.ok(ai > bi && h.indexOf('data-nav="tasks"') > ai && h.indexOf('data-nav="tasks"') < h.indexOf('class="ts-detail"'));
  assert.ok(h.indexOf('class="pa-ro"') < 0 && h.indexOf('class="pa-asg-ro"') < 0);
});

test('완료 조건: 열린 단계는 [내용 보기] 팝업, 본문에는 문장이 없고 닫힌 단계는 상태 낱말만', function () {
  const v = view('IN_PROGRESS');
  const s = pt.STEPS[idxOf('CEREMONY')];
  const h = pt.condHtml(s, v, { bid_case_id: 'B1', state_cd: 'IN_PROGRESS', ended: false, can_check: true, cells: {} }, MARKS);
  assert.ok(h.indexOf('data-gd-pop="ts-cond"') > 0 && h.indexOf('<template id="ts-cond-tpl" data-title="' + s.label + ' 완료 조건"><p>') > 0 && h.indexOf('완료 조건 보기') > 0);
  const outside = h.slice(0, h.indexOf('<template'));
  assert.ok(outside.indexOf(pt.condText(s, v)) < 0 && outside.indexOf('<b>완료 조건</b>') > 0);
  const row = { bid_case_id: 'B1', state_cd: 'IN_PROGRESS', ended: false, can_check: true, cells: { CEREMONY: { mark_cd: 'DONE' } } };
  const done = pt.condHtml(s, v, row, MARKS);
  assert.ok(done.indexOf('<b>완료로 표시됨</b></span></p>') > 0 && done.indexOf('<template') < 0);
});

test('prep.PRE_OPEN 은 prepboard.PRE_OPEN_STATES 와 같다', function () {
  assert.deepStrictEqual(prep.PRE_OPEN, pb.PRE_OPEN_STATES);
});

test('소스 확인: preptask.js 본문에서 읽기 전용·담당자 지정 전 문장을 note 로 그리지 않는다', function () {
  assert.ok(!/note\([^)]*T\.readonly/.test(PT_SRC) && !/note\(T\.proposalLater\)/.test(PT_SRC) && !/note\(T\.scriptLater\)/.test(PT_SRC));
  assert.ok(prep.T.readonly === undefined && prep.T.cancelBanner === undefined);
});
