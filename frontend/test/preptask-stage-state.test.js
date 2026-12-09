'use strict';
const test = require('node:test');
const assert = require('node:assert');
const pt = require('../js/preptask.js');
function stepOf(id) { return pt.STEPS.filter(function (s) { return s.id === id; })[0]; }
function idxOf(id) { return pt.STEPS.indexOf(stepOf(id)); }
function stg(o) { return Object.assign({ hold_cd: 'TARGET', state: 'OPEN', sections: { date: true, mat_check: false, result: false, cells: false }, done_stale: false }, o || {}); }
function v(stages) { return { state_cd: 'IN_PROGRESS', stages: stages }; }

test('stepState(5·6·7단계): 서버 stages가 정본 — 비대상·완료·대상(완료 n/k)·확인 필요', function () {
  const s = stepOf('BOARD_DOC');
  const na = pt.stepState(s, v({ BOARD: stg({ hold_cd: 'NON_TARGET', state: 'NA' }) }), null, []);
  assert.deepStrictEqual([na.glyph, na.text, na.closed, na.sr], ['na', '비대상', true, '비대상']);
  const done = pt.stepState(s, v({ BOARD: stg({ state: 'DONE' }) }), null, []);
  assert.deepStrictEqual([done.glyph, done.closed, done.cnt, done.sr], ['done', true, '', '완료']);
  const open = pt.stepState(s, v({ BOARD: stg() }), null, []);
  assert.deepStrictEqual([open.glyph, open.cnt, open.closed, open.hideCnt], ['prog', '완료 1/4', false, true]);
  assert.strictEqual(open.sr, '대상, 꼭 끝낼 구획 4개 중 1개 끝남');
  const stale = pt.stepState(s, v({ BOARD: stg({ done_stale: true }) }), null, []);
  assert.ok(stale.sr.indexOf('완료 표시 뒤 다시 열림') > 0 && stale.glyph === 'prog');
  const unk = pt.stepState(s, v({ BOARD: stg({ hold_cd: 'UNKNOWN' }) }), null, []);
  assert.deepStrictEqual([unk.glyph, unk.cnt, unk.closed, unk.sr], ['', '', false, '확인 필요']);
  const c = pt.stepState(stepOf('FIN_COMMITTEE'), v({ FIN_COMMITTEE: stg({ sections: { date: true, result: false } }) }), null, []);
  assert.strictEqual(c.cnt, '완료 1/2');
});

test('stepState: stages가 없으면 옛 계산(손 칸·이사회 과제+4칸) 그대로', function () {
  const r = { cells: { FIN_COMMITTEE: { mark_cd: 'IN_PROGRESS' } } };
  const o = pt.stepState(stepOf('FIN_COMMITTEE'), { state_cd: 'IN_PROGRESS' }, r, [{ mark_cd: 'IN_PROGRESS', name: '진행' }]);
  assert.deepStrictEqual(o, { glyph: 'prog', text: '진행', cnt: '', closed: false });
  assert.strictEqual(pt.stepState(stepOf('BOARD_DOC'), { state_cd: 'IN_PROGRESS' }, r, []).cnt, '완료 0/5');
});

test('stepsModel·stepsHtml: 5·6·7단계는 숫자를 aria-hidden으로 두고 sr 글을 따로, 확인 필요는 글리프·숫자 없이 (확인 필요)', function () {
  const view = v({ BOARD: stg(), FIN_COMMITTEE: stg({ hold_cd: 'UNKNOWN' }), BIZ_COMMITTEE: stg({ hold_cd: 'NON_TARGET', state: 'NA' }) });
  const m = pt.stepsModel(view, null, [], idxOf('FIN_COMMITTEE'));
  const h = pt.stepsHtml(m);
  assert.ok(h.indexOf('<span class="ts-cnt" aria-hidden="true">완료 1/4</span><span class="sr-only"> (대상, 꼭 끝낼 구획 4개 중 1개 끝남)</span>') > 0);
  assert.ok(h.indexOf('<span class="sr-only"> (확인 필요)</span>') > 0 && h.indexOf('<span class="sr-only"> (비대상)</span>') > 0);
  assert.ok(/<span class="ts-cnt"><\/span>/.test(h), '숫자 없는 단계는 aria-hidden 없음');
  const legacy = pt.stepsModel({ state_cd: 'IN_PROGRESS' }, null, [], idxOf('PROFIT'));
  assert.ok(legacy.every(function (x) { return x.hideCnt === false; }));
});

test('구간 숫자·지금 할 단계는 서버 stages의 끝남(완료·비대상)을 쓴다', function () {
  const view = v({ BOARD: stg({ state: 'DONE' }), FIN_COMMITTEE: stg({ hold_cd: 'NON_TARGET', state: 'NA' }), BIZ_COMMITTEE: stg({ state: 'DONE' }) });
  const pm = pt.phaseModel(view, null, [], idxOf('BOARD_DOC'));
  assert.ok(pm[0].done >= 3, '세 단계가 모두 끝남으로 센다');
});
