'use strict';
// 12-11 시나리오 시험 발견 ⑦⑨⑩⑱ 고침. ⑱의 역할 판정은 overdue.test.js '팀 게이트'가 본다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const mat = require('../js/board-material.js');
const nav = require('../js/nav.js');

function src(rel) { return fs.readFileSync(path.join(__dirname, '..', rel), 'utf8').replace(/\r\n/g, '\n'); }

function pd(plan, final) {
  return { state: 'ok', d: { can_edit: true, steps: [{ step_cd: 'PROPOSAL', plan_date: plan, rev_no: 1 }],
    final_submit_due: { plan_date: final, rev_no: 1, can_edit: true } } };
}

test('⑦ 작성기한이 공고 마감일보다 늦으면 경고하고 [저장]은 그대로 둔다', function () {
  const late = pt.dueBoxHtml({ pd: pd('2026-12-18', '2026-12-15') });
  assert.ok(late.indexOf('id="pd-late" role="status"') > 0 && late.indexOf(pt.T.p4.dueLate) > 0);
  assert.strictEqual(pt.T.p4.dueLate, '제안서 작성기한이 공고 마감일보다 앞서야 합니다. 작성기한을 앞당기세요.');
  assert.ok(late.indexOf('data-act="pd-save">') > 0 && late.indexOf('data-act="pd-final-save">') > 0);
  // 12-14: 같은 날도 경고(작성기한은 공고 마감일보다 엄격히 이전)
  assert.ok(pt.dueBoxHtml({ pd: pd('2026-12-15', '2026-12-15') }).indexOf('pd-late') > 0);
  [['2026-12-10', '2026-12-15'], ['2026-12-18', ''], ['', '2026-12-15']].forEach(function (c) {
    assert.ok(pt.dueBoxHtml({ pd: pd(c[0], c[1]) }).indexOf('pd-late') < 0, c.join(' / '));
  });
});

test('⑨ 아직 지나지 않은 개최일의 가결·부결만 확인 창, 의결 예정·오늘·지난 날짜는 바로 등록', function () {
  const ask = mat.futureResultAsk('PASSED', '2026-12-21', '2026-12-11');
  assert.strictEqual(ask.go, '계속');
  assert.strictEqual(ask.cancel, '취소');
  assert.ok(ask.text.indexOf('2026-12-21') >= 0 && ask.text.indexOf('가결') >= 0);
  assert.ok(mat.futureResultAsk('REJECTED', '2026-12-12', '2026-12-11'));
  [['SCHEDULED', '2026-12-21'], ['PASSED', '2026-12-11'], ['PASSED', '2026-12-01'], ['PASSED', '']].forEach(function (c) {
    assert.strictEqual(mat.futureResultAsk(c[0], c[1], '2026-12-11'), null, c.join(' / '));
  });
  const prepSrc = src('js/prep.js');
  assert.ok(prepSrc.indexOf('mat.futureResultAsk(') > 0 && prepSrc.indexOf("setFlash(S.live); S.live = '';") > 0, '기관 상세: 확인 창과 보이는 완료 안내');
  assert.ok(src('js/board-material.js').indexOf('mat.futureResultAsk(p.result, p.date') > 0, '이사회 자료 화면도 같은 확인');
});

test('⑩ 미확인 줄에는 ✓를 달지 않는다', function () {
  const h = pt.noticeChecksHtml([
    { label: '공고 진행', text: pt.T.progUnknown(14), bad: false },
    { label: '금고 은행', text: pt.T.instUnknown, bad: true },
    { label: '공고 원본 파일', text: '있음 · 1개', bad: false },
  ]);
  const li = h.match(/<li[^>]*>.*?<\/li>/g);
  assert.ok(li[0].indexOf(pt.CK_WARN_SVG) > 0 && li[1].indexOf(pt.CK_WARN_SVG) > 0 && li[2].indexOf(pt.CK_SVG) > 0);
});

test('⑩ 2단계 [다음] 창이 빠진 항목 이름을 알려 준다', function () {
  const row = { cells: { NOTICE_CHECK: {} } };
  const h = pt.nextAskHtml(1, { row: row, noticeGaps: ['접수 마감일 미확인'] });
  assert.ok(h.indexOf('<li>접수 마감일 미확인</li>') > 0 && h.indexOf(pt.T.noticeGapsHead(1)) > 0 && h.indexOf(pt.T.noticeGapsNo) > 0);
  assert.ok(h.indexOf('id="pp-nx-ok"') > 0, '넘어가기는 막지 않는다');
  const done = pt.nextAskHtml(1, { row: { cells: { NOTICE_CHECK: { mark_cd: 'DONE' } } }, noticeGaps: ['공고 링크 없음'] });
  assert.ok(done.indexOf('<li>공고 링크 없음</li>') > 0 && done.indexOf(pt.T.noticeGapsNo) < 0, '이미 확인한 건에는 기록 안 됨 문구가 없다');
  assert.ok(pt.nextAskHtml(1, { row: row, noticeGaps: [] }).indexOf('ts-ask-gaps') < 0);
  assert.ok(src('js/prep.js').indexOf("noticeGaps: ni && ni.state === 'ok' ? ni.gaps : []") > 0);
});

test('⑱ nav.isSales는 그대로 — 디자이너는 메뉴 판정에서 여전히 영업 계열', function () {
  assert.strictEqual(nav.isSales({ role: '디자이너' }), true);
});
