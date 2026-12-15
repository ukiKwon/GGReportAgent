'use strict';
// 12-15 잠금 안내 — 끝난 건(협약 완료·탈락)은 [확정 취소 요청…]이 없는 이유 한 줄을 보인다.
const test = require('node:test');
const assert = require('node:assert');
const prep = require('../js/prep.js');

const DONE = '협약까지 끝난 건이라 확정 취소를 요청할 수 없습니다.';
const LOST = '탈락한 건이라 확정 취소를 요청할 수 없습니다.';
const WHY = '확정 취소를 요청할 수 없습니다.';
const EDITABLE = '※ 수정 가능: 위원회·이사회 일시와 장소, 제안 발표, 최종 제출 기한, 메모, 이사회 회의록';

function view(caseStatus, reason, canReopen) {
  return { bid_case_id: 'B1', state_cd: 'IN_PROGRESS', case_status: caseStatus,
    proposal_submit: { status: 'CHECKED', lead_locked: true, lead_lock_reason: reason || 'CHECKED', can_reopen: canReopen === true },
    viewer: { is_assignee: true } };
}
const count = function (h, s) { return h.split(s).length - 1; };

test('협약 완료: 이유 한 줄, 수정 가능 줄은 그대로, 단추 없음, 역할 무관', function () {
  ['영업팀', '팀장', '부장', '디자이너', undefined].forEach(function (role) {
    const h = prep.lockBannerHtml({ view: view('CONTRACTED'), role: role });
    assert.strictEqual(count(h, '<p class="lk-p">' + DONE + '</p>'), 1, String(role));
    assert.strictEqual(h.indexOf(LOST), -1);
    assert.ok(h.indexOf(EDITABLE) > h.indexOf(DONE));
    assert.strictEqual(h.indexOf('<button'), -1);
  });
});

test('탈락: 탈락 문구 한 줄', function () {
  const h = prep.lockBannerHtml({ view: view('DROPPED') });
  assert.strictEqual(count(h, '<p class="lk-p">' + LOST + '</p>'), 1);
  assert.strictEqual(h.indexOf(DONE), -1);
  assert.ok(h.indexOf(EDITABLE) > 0);
});

test('진행 중인 건, 다른 잠금 이유, 단추가 있는 경우에는 줄을 더하지 않는다', function () {
  assert.strictEqual(prep.lockBannerHtml({ view: view('ACTIVE') }).indexOf(WHY), -1, '담당자가 아닌 것처럼 다른 이유');
  assert.strictEqual(prep.lockBannerHtml({ view: view(undefined) }).indexOf(WHY), -1);
  ['CHECK_PENDING', 'REOPEN_PENDING'].forEach(function (r) {
    assert.strictEqual(prep.lockBannerHtml({ view: view('CONTRACTED', r) }).indexOf(WHY), -1, r);
  });
  const h = prep.lockBannerHtml({ view: view('ACTIVE', 'CHECKED', true) });
  assert.ok(h.indexOf('data-act="reopen-open"') > 0);
  assert.strictEqual(h.indexOf(WHY), -1);
});

test('이력 화면에서는 보이지 않는다', function () {
  ['CONTRACTED', 'DROPPED'].forEach(function (s) {
    const h = prep.lockBannerHtml({ view: view(s), fromHistory: true });
    assert.ok(h.indexOf('>상태 잠김<') > 0);
    assert.strictEqual(h.indexOf(WHY), -1, s);
  });
});
