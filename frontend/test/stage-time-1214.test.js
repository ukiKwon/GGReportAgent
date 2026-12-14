'use strict';
// 12-14 기관 상세 금리승인(FIN_COMMITTEE)·출연금심의위원회(BIZ_COMMITTEE)·이사회(BOARD) 개최 시작 시각
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const prep = require('../js/prep.js');
const read = function (f) { return fs.readFileSync(path.join(__dirname, '..', 'js', f), 'utf8').replace(/\r\n/g, '\n'); };
const PREP_SRC = read('prep.js');

const step = function (cd) { return pt.STEPS.filter(function (s) { return s.cd === cd; })[0]; };

test('화면 이름 금리승인 = FIN_COMMITTEE — 시각 칸 대상 세 구획', function () {
  assert.strictEqual(step('FIN_COMMITTEE').label, '금리승인');
  assert.strictEqual(step('BIZ_COMMITTEE').label, '출연금심의위원회');
  assert.ok(pt.STEPS.some(function (s) { return s.id === 'BOARD_DOC'; }));
});

test('hasStageTime: 서버가 event_rev(숫자)를 줄 때만, 금리 승인(RATE_PRE)은 없음', function () {
  const s = step('FIN_COMMITTEE');
  assert.strictEqual(pt.hasStageTime(s, { meeting: { date: '2026-12-18', tbd: false, rev: 1, event_rev: 0, start_time: null } }), true);
  assert.strictEqual(pt.hasStageTime(s, { meeting: { date: '2026-12-18', tbd: false, rev: 1 } }), false);
  assert.strictEqual(pt.hasStageTime(s, {}), false);
  assert.strictEqual(pt.hasStageTime({ id: 'RATE_PRE' }, { meeting: { event_rev: 0 } }), false);
});

test('stageTimeOf·stageTimePartial', function () {
  assert.strictEqual(pt.stageTimeOf({ start_time: '14:30', tbd: false }), '14:30');
  assert.strictEqual(pt.stageTimeOf({ start_time: '14:30', tbd: true }), '');
  assert.strictEqual(pt.stageTimeOf({ start_time: null }), '');
  assert.strictEqual(pt.stageTimePartial(''), false);
  assert.strictEqual(pt.stageTimePartial('14:30'), false);
  assert.strictEqual(pt.stageTimePartial('14:'), true);
  assert.strictEqual(pt.stageTimePartial(':30'), true);
});

test('dateDirty: 시각 인자가 있고 서버가 시각을 주면 저장값과 다를 때 변경으로 본다', function () {
  const m = { date: '2026-12-18', tbd: false, rev: 1, event_rev: 2, start_time: '14:30' };
  assert.strictEqual(pt.dateDirty(m, '2026-12-18', false, '14:30'), false);
  assert.strictEqual(pt.dateDirty(m, '2026-12-18', false, '15:00'), true);
  assert.strictEqual(pt.dateDirty(m, '2026-12-18', false, ''), true);
  assert.strictEqual(pt.dateDirty(m, '2026-12-18', false), false, '시각 인자가 없으면 기존 판정');
  assert.strictEqual(pt.dateDirty({ date: '2026-12-18', tbd: false }, '2026-12-18', false, '09:00'), false, '시각 정보가 없는 응답은 시각을 보지 않는다');
});

test('dateDraftDirty: 시각 초안만 바뀌어도 변경, 안 바뀐 쪽은 저장값으로 채운다', function () {
  const m = { date: '2026-12-18', tbd: false, event_rev: 1, start_time: '14:30' };
  assert.strictEqual(pt.dateDraftDirty(m, { 'ts-st-time-h': '15' }), true);
  assert.strictEqual(pt.dateDraftDirty(m, { 'ts-st-time-m': '30' }), false);
  assert.strictEqual(pt.dateDraftDirty(m, {}), false);
});

test('오류 문구: BAD_TIME·TIME_NEEDS_DATE·STALE_EVENT', function () {
  assert.ok(/시와 분 모두/.test(pt.stageErrText('date', 400, 'BAD_TIME', {}, { kind: 'COMMITTEE' })));
  assert.ok(/개최일자를 먼저/.test(pt.stageErrText('date', 400, 'TIME_NEEDS_DATE', {}, { kind: 'COMMITTEE' })));
  assert.strictEqual(pt.stageErrText('date', 409, 'STALE_EVENT', {}, { kind: 'COMMITTEE' }), pt.stageErrText('date', 409, 'STALE_STAGE', {}, { kind: 'COMMITTEE' }));
});

test('초안 목록에 시각 select 둘', function () {
  ['ts-st-time-h', 'ts-st-time-m'].forEach(function (id) { assert.ok(prep.BOARD_DRAFT_IDS.indexOf(id) >= 0, id); });
});

test('배선(정적): 시각 저장 끝점·버튼 이름표·미정/날짜 없음 비활성', function () {
  assert.ok(/'\/stage-events\/' \+ encodeURIComponent\(n\.s\.cd\) \+ '\/time'/.test(PREP_SRC));
  assert.ok(/ui\('prep_detail', 'stage_time_save'\)/.test(PREP_SRC));
  assert.ok(/function syncStageTimeEnable\(\)/.test(PREP_SRC));
  assert.ok(/ui\('prep_detail', 'plan_set'\)/.test(PREP_SRC), '날짜 저장은 그대로 plan_set');
  const PT_SRC = read('preptask.js');
  assert.ok(/timeSel\.html\('ts-st-time'/.test(PT_SRC));
});
