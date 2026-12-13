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

test('2 중단 창이 아닌 사유 창(확정 취소·파일 삭제)은 안내가 그대로다', function () {
  const u = prep.modalBodyHtml({ kind: 'unconfirm', reason: '' }, {});
  assert.ok(u.indexOf('사유에는 개인정보를 적지 마세요.') > 0 && u.indexOf('id="pp-rhint"') > 0);
  assert.ok(u.indexOf('aria-describedby="pp-rhint pp-rcount"') > 0);
});
