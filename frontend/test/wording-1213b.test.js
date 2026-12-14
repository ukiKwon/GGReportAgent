'use strict';
// 문구 정리(사용자 12-13): 제안 준비 중단 확인 창 본문·대체 제목, 내 관심 기관 빈 상태의 설명 줄 삭제.
const test = require('node:test');
const assert = require('node:assert');
const prep = require('../js/prep.js');
const kbb = require('../js/kbboard.js');

test('제안 준비 중단 확인 창: 본문 문장과 옛 응답 대체 제목', function () {
  const old = prep.modalHtml({ kind: 'abort', reason: '' }, { name: '노원구청', assignees: 1 });
  assert.ok(old.indexOf('제안 준비를 중단하시겠습니까? 중단된 제안 준비 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
  assert.ok(old.indexOf('제안 준비 중단 — 노원구청') > 0);
  assert.ok(old.indexOf('사전 준비') < 0 && old.indexOf('사전준비 중단') < 0);
  const p = prep.modalHtml({ kind: 'abort', reason: '', stopKind: 'PREP_STOP' }, { name: '노원구청', assignees: 1 });
  assert.ok(p.indexOf('제안 준비를 중단하시겠습니까? 중단된 제안 준비 내용은 제안 이력 메뉴에서') > 0);
});

test('제안 준비 외 세 종류 문장은 그대로', function () {
  const h = function (k) { return prep.modalHtml({ kind: 'abort', reason: '', stopKind: k, endReason: '' }, { name: '노원구청', assignees: 1 }); };
  assert.ok(h('SUBMIT_END').indexOf('제안을 종료하시겠습니까? 종료된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
  assert.ok(h('WON_UNSIGNED').indexOf('협약 무산으로 처리하시겠습니까? 처리된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
  assert.ok(h('LOST_END').indexOf('탈락 건을 종료하시겠습니까? 종료된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
});

test('내 관심 기관 빈 상태: 문구 한 줄과 단추 하나만, 설명 줄 없음(12-14 A안)', function () {
  const h = kbb.watchEmptyHtml({ canEdit: true, canNotice: true });
  assert.ok(h.indexOf('<span class="tb-empty-t">내 관심 기관이 없습니다.</span>') > 0 && h.indexOf('hb-eh') < 0);
  assert.ok(h.indexOf('대시보드에서 넣습니다') < 0);
  assert.ok(h.indexOf('id="hb-watch-add2"') > 0 && h.indexOf('id="hb-watch-notice"') < 0);
  assert.strictEqual((h.match(/<button/g) || []).length, 1);
  assert.strictEqual((h.match(/<p>/g) || []).length, 0);
});
