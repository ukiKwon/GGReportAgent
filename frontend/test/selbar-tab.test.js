'use strict';
const test = require('node:test');
const assert = require('node:assert');
const kbb = require('../js/kbboard.js');

test('선택 띠: 목표 줄만 고른 채 관심 탭이면 숨고, 목표 탭으로 오면 나온다', () => {
  const k = { goal: 2, watch: 0 };
  assert.strictEqual(kbb.selBarVisible('watch', k, 'DIRECT'), false);
  assert.strictEqual(kbb.selBarVisible('goal', k, 'DIRECT'), true);
});

test('선택 띠: 관심 줄만 고른 채 목표 탭이면 숨고, 관심 탭에서는 나온다', () => {
  const k = { goal: 0, watch: 1 };
  assert.strictEqual(kbb.selBarVisible('goal', k, 'DIRECT'), false);
  assert.strictEqual(kbb.selBarVisible('watch', k, 'DIRECT'), true);
});

test('선택 띠: 섞어 골랐으면 두 탭 모두 나오고, 0곳이거나 모드가 없으면 숨는다', () => {
  assert.strictEqual(kbb.selBarVisible('goal', { goal: 1, watch: 1 }, 'DIRECT'), true);
  assert.strictEqual(kbb.selBarVisible('watch', { goal: 1, watch: 1 }, 'DIRECT'), true);
  assert.strictEqual(kbb.selBarVisible('goal', { goal: 0, watch: 0 }, 'DIRECT'), false);
  assert.strictEqual(kbb.selBarVisible('goal', { goal: 1, watch: 0 }, null), false);
});
