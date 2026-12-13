'use strict';
// 12-13: 중단 단추 비활성 이유에 동사를 넣는다(종류별), 확인 창 본문은 <p>, 대표 화면 '협약 무산' 라벨.
const test = require('node:test');
const assert = require('node:assert');
const prep = require('../js/prep.js');
const eh = require('../js/exechome.js');

function head(kind, blocked) {
  return prep.headActionHtml({ state_cd: 'IN_PROGRESS', viewer: { stop_kind: kind, cancel_blocked_reason: blocked, can_cancel: false } }, '영업팀');
}

test('1 결재 중 이유: 단추 종류별 동사', function () {
  [['PREP_STOP', '중단할 수 없습니다.'], ['SUBMIT_END', '종료할 수 없습니다.'], ['LOST_END', '종료할 수 없습니다.'], ['WON_UNSIGNED', '무산 처리할 수 없습니다.']].forEach(function (x) {
    assert.ok(head(x[0], 'SUBMIT_PENDING').indexOf('>제출 확인 결재 중에는 ' + x[1] + '</span>') > 0, x[0]);
    assert.ok(head(x[0], 'REOPEN_PENDING').indexOf('>확정 취소 결재 중에는 ' + x[1] + '</span>') > 0, x[0]);
  });
  assert.ok(head('PREP_STOP', 'PLAN_PENDING').indexOf('>사전준비 승인 요청 중에는 중단할 수 없습니다.</span>') > 0);
});

test('2 확인 창 본문은 <p class="tm-note"> 한 문장', function () {
  const b = prep.modalBodyHtml({ kind: 'abort', reason: '', stopKind: 'LOST_END', endReason: '' }, { assignees: 0 });
  assert.ok(b.indexOf('<p class="tm-note">탈락 건을 종료하시겠습니까?') === 0);
  assert.ok(b.indexOf('<ul class="tm-note">') < 0);
});

test('3 대표 화면: 협약 무산 건은 라벨 협약 무산', function () {
  assert.strictEqual(eh.CASE_LABEL.UNSIGNED, '협약 무산');
  assert.strictEqual(eh.stageText({ case_status: 'UNSIGNED', step_cd: 'SOMETHING' }), '협약 무산');
});
