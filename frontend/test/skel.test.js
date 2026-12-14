const test = require('node:test');
const assert = require('node:assert');
const skel = require('../js/skel.js');
const kbb = require('../js/kbboard.js');
const dg = require('../js/designer.js');
const pb = require('../js/prepboard.js');
const P = require('../js/portal.js');

test('width: 숫자는 열 폭 × 줄 순서 배수(순환), 문자열은 고정', function () {
  assert.strictEqual(skel.width(0.64, 0), '64%');
  assert.strictEqual(skel.width(0.64, 1), '50%');   // 0.64×0.78
  assert.strictEqual(skel.width(0.64, 6), '64%');   // 6번째부터 다시 1배
  assert.strictEqual(skel.width('56px', 3), '56px');
  assert.deepStrictEqual(skel.MULT, [1, 0.78, 0.9, 0.66, 0.84, 0.72]);
});
test('rowsHtml: sk-rows·aria-hidden, n줄, 첫 칸 th[scope=row], colspan·tb-empty·emp 없음', function () {
  const h = skel.rowsHtml([{ th: true, kind: 'line', w: 0.6 }, { kind: 'chip', w: 48 }, { kind: 'none' }, { kind: 'line', w: '40px', align: 'r', cls: 'x' }], 3);
  assert.ok(h.indexOf('<tbody class="sk-rows" aria-hidden="true">') === 0);
  assert.strictEqual((h.match(/<tr class="sk-row">/g) || []).length, 3);
  assert.strictEqual((h.match(/<th scope="row">/g) || []).length, 3);
  assert.ok(h.indexOf('colspan') < 0 && h.indexOf('tb-empty') < 0 && h.indexOf('class="emp"') < 0);
  assert.ok(h.indexOf('<td></td>') > 0 && h.indexOf('<td class="x" style="text-align:right">') > 0);
  assert.ok(h.indexOf('style="width:48px"') > 0 && h.indexOf('style="width:40px"') > 0);
});
test('listHtml·kvRows·chipsHtml·bandV: 부품 모양', function () {
  const l = skel.listHtml(2, { listTag: 'ul', itemTag: 'li', itemCls: 'db-row' }, function (i) { return 'x' + i; });
  assert.ok(l.indexOf('<ul class="sk-list" aria-hidden="true"><li class="sk-item db-row">x0</li><li class="sk-item db-row">x1</li></ul>') === 0);
  const kv = skel.kvRows(['약정 기간', '<b>']);
  assert.ok(kv.indexOf('<th scope="row">약정 기간</th><td aria-hidden="true">') > 0 && kv.indexOf('&lt;b&gt;') > 0);   // 이름표는 진짜 글자, esc
  assert.strictEqual((skel.chipsHtml([64, 56, 72]).match(/class="sk-chip"/g) || []).length, 3);   // 바깥 틀 class="sk-chips"는 세지 않는다
  assert.ok(skel.bandV().indexOf('sk-fig') > 0 && skel.bandS(0).indexOf('width:70%') > 0);
});
test('srText: 을/를 받침 판정', function () {
  assert.strictEqual(skel.srText('목표 기관'), '목표 기관을 불러오는 중입니다.');
  assert.strictEqual(skel.srText('제안 준비 현황'), '제안 준비 현황을 불러오는 중입니다.');
  assert.strictEqual(skel.srText('작업 목록'), '작업 목록을 불러오는 중입니다.');
  assert.strictEqual(skel.srText('시작화면 요약'), '시작화면 요약을 불러오는 중입니다.');
  assert.ok(skel.srHtml('목표 기관').indexOf('<p class="sr-only" data-sk-sr>') === 0);
});

// ── 표시 시점 ──
function fakeTimers() {
  let now = 0, seq = 0; const q = [];
  return {
    setT: function (fn, ms) { const id = ++seq; q.push({ id: id, at: now + ms, fn: fn }); return id; },
    clearT: function (id) { const i = q.findIndex(function (x) { return x.id === id; }); if (i >= 0) q.splice(i, 1); },
    tick: function (ms) { now += ms; q.filter(function (x) { return x.at <= now; }).sort(function (a, b) { return a.at - b.at; }).forEach(function (x) { const i = q.indexOf(x); if (i >= 0) { q.splice(i, 1); x.fn(); } }); },
    pending: function () { return q.length; } };
}
test('gate: first 바로, switch 150ms 뒤, refresh 안 그림, 8초 뒤 slow, end가 정리', function () {
  const T = fakeTimers(), log = [];
  const g = skel.gate({ setT: T.setT, clearT: T.clearT, busy: function (on) { log.push('b' + (on ? 1 : 0)); }, show: function () { log.push('show'); }, slow: function (on) { log.push('s' + (on ? 1 : 0)); } });
  g.start('first'); assert.deepStrictEqual(log, ['b1', 'show']);
  assert.strictEqual(g.end(), true); assert.strictEqual(T.pending(), 0);
  log.length = 0; g.start('switch'); T.tick(149); assert.deepStrictEqual(log, ['b1']); T.tick(1); assert.deepStrictEqual(log, ['b1', 'show']);
  T.tick(8000); assert.strictEqual(log[log.length - 1], 's1');
  assert.strictEqual(g.end(), true); assert.strictEqual(log.slice(-2).join(), 'b0,s0');
  log.length = 0; g.start('switch'); T.tick(100); assert.strictEqual(g.end(), false); T.tick(9000);   // 150ms 안에 끝나면 스켈레톤 없음·타이머 정리
  assert.deepStrictEqual(log, ['b1', 'b0', 's0']);
  log.length = 0; g.start('refresh'); T.tick(200); assert.ok(log.indexOf('show') < 0);   // 같은 조건 재조회: 그리지 않는다
  g.end();
});
test('timedFetch: node에서는 인자를 바꾸지 않고, 시간 제한 상수', function () {
  const seen = [];
  skel.timedFetch(function (u, i) { seen.push([u, i]); return Promise.resolve({}); }, '/a');
  assert.deepStrictEqual(seen, [['/a', undefined]]);
  assert.strictEqual(skel.TIMEOUT_MS, 30000); assert.strictEqual(skel.SLOW_MS, 8000); assert.strictEqual(skel.DELAY_MS, 150);
});

// ── sync·slowBand (가짜 요소) ──
function fakeFrame() {
  const kids = [], parent = { removeChild: function (n) { kids.splice(kids.indexOf(n), 1); } };
  // 진짜 DOM처럼 모든 형제 요소가 previousElementSibling·insertAdjacentHTML('beforebegin')을 가진다
  function mk(extra) {
    const n = Object.assign({ parentNode: parent,
      get previousElementSibling() { const i = kids.indexOf(n); return i > 0 ? kids[i - 1] : null; },
      insertAdjacentHTML: function (pos, h) { kids.splice(kids.indexOf(n), 0, mk({ html: h, hasAttribute: function (k) { return h.indexOf(k) >= 0; } })); } }, extra);
    return n;
  }
  const f = mk({ attrs: {}, setAttribute: function (k, v) { this.attrs[k] = v; } });
  kids.push(f);
  return { f: f, kids: kids };
}
test('sync: 로딩 중 aria-busy=true + sr 문구 하나, 끝나면 false + sr 0개(불변식)', function () {
  const x = fakeFrame();
  skel.sync(x.f, true, '목표 기관'); skel.sync(x.f, true, '목표 기관');
  assert.strictEqual(x.f.attrs['aria-busy'], 'true');
  assert.strictEqual(x.kids.filter(function (k) { return k.html && k.html.indexOf('data-sk-sr') > 0; }).length, 1);
  skel.slowBand(x.f, true); skel.slowBand(x.f, true);
  assert.strictEqual(x.kids.filter(function (k) { return k.html && k.html.indexOf('data-sk-slow') > 0; }).length, 1);
  assert.ok(x.kids[0].html.indexOf('data-sk-slow') > 0 && x.kids[1].html.indexOf('data-sk-sr') > 0 && x.kids[2] === x.f, '띠 → sr → 틀 순서');
  assert.ok(x.kids[0].html.indexOf('<b>응답 대기</b> — 서버 응답이 늦습니다.') > 0);
  skel.sync(x.f, false, ''); skel.slowBand(x.f, false);
  assert.strictEqual(x.f.attrs['aria-busy'], 'false');
  assert.strictEqual(x.kids.length, 1);
  assert.doesNotThrow(function () { skel.sync(null, true, 'x'); skel.slowBand({}, true); });   // 없는 요소는 조용히
});

// ── 불변식: 한 번에 한 종류 / 끝 상태에 스켈레톤 흔적 없음 ──
function noSk(h) { return h.indexOf('sk-row') < 0 && h.indexOf('sk-item') < 0 && h.indexOf('data-sk-sr') < 0 && h.indexOf('sk-line') < 0 && h.indexOf('sk-chip') < 0 && h.indexOf('sk-fig') < 0; }
function onlyLoading(h) { return h.indexOf('sk-rows') > 0 && h.indexOf('tb-empty') < 0 && h.indexOf('class="emp"') < 0 && h.indexOf('불러오는 중') < 0; }
const KB = { year: 2026, rows: [], out: [], tab: 'goal', canEdit: true, sort: { key: 'due', dir: 'asc' }, total: 0, y0: 2026, prep: 'ok' };
test('kbboard 목표·관심 표: 로딩은 sk-rows만, 그 밖 상태엔 흔적 없음', function () {
  ['goal', 'watch'].forEach(function (tab) {
    const ld = kbb.goalTableHtml(Object.assign({}, KB, { st: 'loading', tab: tab }));
    assert.ok(onlyLoading(ld), tab);
    assert.strictEqual((ld.match(/<tr class="sk-row">/g) || []).length, 6);
    assert.strictEqual((ld.match(/<th scope="col"/g) || []).length > 0, true, '머리는 진짜');
    ['ok', 'offline', 'error', 'denied'].forEach(function (st) { assert.ok(noSk(kbb.goalTableHtml(Object.assign({}, KB, { st: st, tab: tab, code: 500 }))), tab + st); });
  });
  assert.ok(kbb.bandHtml({}, { year: 2026, loaded: false, loading: true }).indexOf('sk-fig') > 0);
  assert.ok(noSk(kbb.bandHtml(kbb.bandModel([], {}), { year: 2026, loaded: true })));
});
test('작업함 boardHtml: 로딩 몸통은 sk-rows 5줄(머리·범례 진짜), 끝 상태엔 흔적 없음·tb-note 없음', function () {
  const ld = dg.boardHtml(null, 'mine', new Date('2027-03-06T00:00:00'), null, { loading: true });
  assert.ok(onlyLoading(ld) && (ld.match(/<tr class="sk-row">/g) || []).length === 5);
  assert.strictEqual((ld.match(/<th scope="col"/g) || []).length, 7);
  const empty = dg.boardHtml({ team: '영업', counts: { mine: 0, team: 0 }, items: [] }, 'mine', new Date('2027-03-06T00:00:00'), null);
  assert.ok(noSk(empty) && empty.indexOf('tb-note') < 0 && empty.indexOf('tb-empty') > 0);
  assert.ok(noSk(dg.boardHtml(null, 'mine', new Date('2027-03-06T00:00:00'), null)));   // 로딩 아님·못 받음 = 빈 몸통
});
test('제안 준비 현황 skeletonHtml: 열을 알면 머리 진짜 + 빈 칸, 모르면 모서리 칸만', function () {
  const cols = [{ col_cd: 'A', label: '가', group: 'G1', kind: 'MANUAL', editable: true }, { col_cd: 'B', label: '나', group: 'G1', kind: 'AUTO' }];
  const known = pb.skeletonHtml({ columns: cols, groups: { G1: '묶음' } }, 5);
  assert.ok(onlyLoading(known) && known.indexOf('>묶음<') > 0 && (known.match(/<tr class="sk-row">/g) || []).length === 5 && known.indexOf('<td></td>') > 0);
  const first = pb.skeletonHtml(null, 5);
  assert.ok(first.indexOf('pb-corner') > 0 && onlyLoading(first));
});
test('시작화면: 요약 띠 busy 칸·대기 묶음 loading은 막대, 도착하면 흔적 없음', function () {
  const busy = P.bandHtml([{ id: 'appr', label: '내 결재', kind: 'busy', n: 0, unit: '', hot: false, sub: '불러오는 중', title: '불러오는 중', pressed: null }]);
  assert.ok(busy.indexOf('sk-fig') > 0 && busy.indexOf('불러오는 중') < 0 && busy.indexOf('…') < 0);
  assert.ok(P.waitHtml({ appr: { status: 'loading', items: [] }, judge: { status: 'ok', items: [] }, assign: { status: 'ok', items: [] } }).indexOf('sk-item') > 0);
  assert.ok(noSk(P.waitHtml({ appr: { status: 'ok', n: 0, items: [] }, judge: { status: 'ok', items: [] }, assign: { status: 'ok', items: [] } })));
  assert.ok(P.todaySkHtml(4).split('sk-item').length === 5);
});
