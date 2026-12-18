const test = require('node:test'); const assert = require('node:assert');
const logic = require('../js/logic.js');
test('setAsOf: 고정하면 todayDate가 그 날 자정, 잘못된 값은 무시, null이면 해제', function () {
  logic.setAsOf('2026-12-23');
  assert.strictEqual(logic.localDateStr(logic.todayDate()), '2026-12-23');
  assert.strictEqual(logic.todayStr(), '2026-12-23');
  logic.setAsOf('2026-13-40'); assert.strictEqual(logic.asOf(), '2026-12-23');
  logic.setAsOf(null); assert.strictEqual(logic.asOf(), null);
});
test('setAsOf 2027-01-05: 2026 목표는 지난해(kbboard isPastGoal과 같은 판정 tc.isPastYear)', function () {
  const tc = require('../js/tchange.js');
  logic.setAsOf('2027-01-05');
  try {
    assert.strictEqual(tc.isPastYear(2026, logic.todayDate().getFullYear()), true);
    assert.strictEqual(tc.isPastYear(2027, logic.todayDate().getFullYear()), false);
  } finally { logic.setAsOf(null); }
});
test('?asof= 는 localhost·127.0.0.1에서만 읽고 운영 주소에서는 무시', function () {
  const p = require.resolve('../js/logic.js'), keep = require.cache[p], had = Object.getOwnPropertyDescriptor(globalThis, 'location');
  const load = function (host) {
    delete require.cache[p];
    Object.defineProperty(globalThis, 'location', { value: { hostname: host, search: '?asof=2026-12-23' }, configurable: true, writable: true });
    const origWarn = console.warn; console.warn = function () {};
    try { return require('../js/logic.js').asOf(); } finally { console.warn = origWarn; }
  };
  try {
    assert.strictEqual(load('localhost'), '2026-12-23');
    assert.strictEqual(load('127.0.0.1'), '2026-12-23');
    assert.strictEqual(load('report.example.co.kr'), null);
  } finally {
    if (had) Object.defineProperty(globalThis, 'location', had); else delete globalThis.location;
    delete require.cache[p]; if (keep) require.cache[p] = keep;
  }
});
test('daysUntil: 낮 시각이 섞여도 달력 날짜 차이(내일=1)', function () {
  assert.strictEqual(logic.daysUntil('2026-12-24', new Date(2026, 11, 23, 15, 0)), 1);
  assert.strictEqual(logic.daysUntil('2026-12-23', new Date(2026, 11, 23, 23, 59)), 0);
  assert.strictEqual(logic.daysUntil('2026-12-22', new Date(2026, 11, 23, 0, 1)), -1);
});
test('ddayLabel', function () {
  assert.deepStrictEqual([3, 0, -2, null, Infinity].map(logic.ddayLabel), ['D-3', 'D-day', 'D+2', '미상', '미상']);
});
test('dueState: 세 종류 판정표', function () {
  const P = function (k, d) { return logic.dueState(k, d).phase; };
  assert.deepStrictEqual([-2, 0, 1, 7, 8].map(function (d) { return P('notice', d); }), ['past', 'today', 'soon', 'soon', 'ahead']);
  assert.deepStrictEqual([-1, 0, 1, 3, 4].map(function (d) { return P('deadline', d); }), ['past', 'today', 'soon', 'soon', 'ahead']);
  assert.strictEqual(P('term', 182), 'soon'); assert.strictEqual(P('term', 183), 'ahead');
  assert.strictEqual(logic.dueState('deadline', 3).hot, true); assert.strictEqual(logic.dueState('deadline', 4).hot, false);
  assert.strictEqual(logic.dueState('notice', Infinity).phase, 'unknown'); assert.strictEqual(logic.dueState('x', 1), null);
});
test('12-23 시연 기준: 마감 D-3까지만 임박 칩', function () {
  const t = logic.noticeText({ phase: 'receiving', deadlineDays: 3, receiveTo: '2026-12-26' });
  assert.strictEqual(t.chip.soon, true);
  assert.strictEqual(logic.noticeText({ phase: 'receiving', deadlineDays: 4, receiveTo: '2026-12-27' }).chip.soon, false);
});
