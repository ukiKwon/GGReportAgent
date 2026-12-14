'use strict';
// 12-15 서버: 이사회 자료가 결재 중(SUBMITTED)이면 개최일·시작 시간·일정 등록이 409 BOARD_DOC_IN_FLIGHT.
const test = require('node:test');
const assert = require('node:assert');
const pt = require('../js/preptask.js');
const mat = require('../js/board-material.js');

const MSG = '이사회 자료가 결재 중이라 개최일·시간을 바꿀 수 없습니다. 결재를 회수한 뒤 고치세요.';
const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'IN_PROGRESS', name: '진행' }, { mark_cd: 'NA', name: '비대상' }, { mark_cd: 'NONE', name: '시작 전' }];
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }
function bst(o) { return Object.assign({ hold_cd: 'TARGET', hold_inferred: false, rev: 2, state: 'OPEN', sections: { date: true, mat_check: false, result: false, cells: false }, done: false, done_stale: false,
  meeting: { date: '2026-12-18', tbd: false, rev: 1 }, mat_check_stale: false, mat_check: { material_id: null, snap_no: null }, can_edit: true, block_non_target: null, by_name: null, saved_at: null }, o || {}); }
const BOARD_OK = { state: 'ok', id: 12, statusName: '작성 중', statusCd: 'DRAFT', snapNo: 4, confirmed: false, html: 'x', resultCd: '', meeting: '', canResult: true, canMeeting: true };
function body(board) {
  const v = { bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', tasks: [], assignees: [], stages: { BOARD: bst() }, viewer: { is_assignee: true, is_head: false, can_upload: true } };
  return pt.bodyHtml({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: { bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', ended: false, can_check: true, cells: {} }, marks: MARKS, rowState: 'none', idx: idxOf('BOARD_DOC'), markBusy: {}, board: board });
}

test('개최일·시간 저장 409 BOARD_DOC_IN_FLIGHT 는 날짜 문구, 비대상 전환(hold)은 기존 문구', function () {
  assert.strictEqual(pt.stageErrText('date', 409, 'BOARD_DOC_IN_FLIGHT', {}, { kind: 'BOARD' }), MSG);
  assert.strictEqual(pt.stageErrText('date', 409, 'BOARD_DOC_IN_FLIGHT', {}, null), MSG);
  assert.strictEqual(pt.stageErrText('hold', 409, 'BOARD_DOC_IN_FLIGHT', {}, { kind: 'BOARD' }), '제출했거나 확정된 이사회 자료가 있어 비대상으로 바꿀 수 없습니다.');
  assert.ok(pt.stageErrText('date', 409, 'BOARD_DOC_IN_FLIGHT', {}, null).indexOf('비대상') < 0);
});

test('이사회 자료 쪽 일정 등록(result) 409 BOARD_DOC_IN_FLIGHT 는 결재 중 안내 상자', function () {
  const a = mat.actError('result', { status: 409, body: { detail: { code: 'BOARD_DOC_IN_FLIGHT' } } });
  assert.strictEqual(a.type, 'box');
  assert.strictEqual(a.title, '이사회 자료가 결재 중이라 개최일·시간을 바꿀 수 없습니다.');
  assert.strictEqual(a.hint, '결재를 회수한 뒤 고치세요.');
  assert.strictEqual(mat.actError('result', { status: 409, body: { detail: { code: 'X' } } }).title, '다른 담당자가 먼저 의결 결과를 바꿨습니다.');
});

test('자료가 SUBMITTED 로 읽혔을 때만 개최일·시간·미정·저장을 끄고 title 로 이유를 보인다', function () {
  const t = 'disabled title="' + MSG + '"';
  const h = body(Object.assign({}, BOARD_OK, { statusCd: 'SUBMITTED' }));
  assert.ok(h.indexOf('id="ts-st-date" value="2026-12-18" ' + t) > 0, '날짜');
  assert.ok(h.indexOf('id="ts-st-tbd" data-act="stage-tbd" ' + t) > 0, '미정');
  assert.ok(h.indexOf('data-act="stage-date" aria-label="이사회 개최일자 저장" aria-describedby="ts-st-date-st" ' + t) > 0, '저장');
  const h2 = body(BOARD_OK);
  assert.ok(h2.indexOf(MSG) < 0 && /<input type="date" id="ts-st-date" value="2026-12-18">/.test(h2), '결재 중이 아니면 그대로');
  assert.ok(body({ state: 'loading' }).indexOf(MSG) < 0, '상태를 모르면 건드리지 않는다');
});
