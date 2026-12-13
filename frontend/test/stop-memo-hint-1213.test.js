'use strict';
// 12-13: 중단 계열 확인 창(제안 준비 중단·제안 종료·협약 무산 처리·탈락 건 종료)의 사유 칸 아래 안내 문구 삭제.
const test = require('node:test');
const assert = require('node:assert');
const prep = require('../js/prep.js');

const KINDS = ['PREP_STOP', 'SUBMIT_END', 'WON_UNSIGNED', 'LOST_END', undefined];

test('1 중단 계열 창 본문에 개인정보 안내·pp-rhint 가 없고 사유 칸은 남는다', function () {
  KINDS.forEach(function (k) {
    const b = prep.modalBodyHtml({ kind: 'abort', reason: '', stopKind: k, endReason: '' }, { assignees: 0 });
    assert.ok(b.indexOf('개인정보') < 0, String(k));
    assert.ok(b.indexOf('pp-rhint') < 0, String(k));
    assert.ok(b.indexOf('id="pp-reason"') > 0 && b.indexOf('id="pp-rcount"') > 0, String(k));
    assert.ok(b.indexOf('aria-describedby="pp-rcount"') > 0, String(k));
  });
});

test('2 확정 취소 창도 개인정보 안내가 없다(12-13 밤 확대)', function () {
  const u = prep.modalBodyHtml({ kind: 'unconfirm', reason: '' }, {});
  assert.ok(u.indexOf('개인정보') < 0 && u.indexOf('pp-rhint') < 0);
  assert.ok(u.indexOf('aria-describedby="pp-rcount"') > 0);
});
