// 스켈레톤 로딩 qa 지적(F1~F7) 동작 시험 — 소스를 고치지 않고 함수 조각·가짜 DOM으로 확인한다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const skel = require('../js/skel.js');
const kbb = require('../js/kbboard.js');
const pb = require('../js/prepboard.js');

const K = fs.readFileSync(path.join(__dirname, '..', 'js', 'kbboard.js'), 'utf8').replace(/\r\n/g, '\n');   // 줄바꿈이 CRLF여도 앵커가 맞게

function fakeTimers() {
  let now = 0, seq = 0; const q = [];
  return {
    setT: function (fn, ms) { const id = ++seq; q.push({ id: id, at: now + ms, fn: fn }); return id; },
    clearT: function (id) { const i = q.findIndex(function (x) { return x.id === id; }); if (i >= 0) q.splice(i, 1); },
    tick: function (ms) { now += ms; q.filter(function (x) { return x.at <= now; }).sort(function (a, b) { return a.at - b.at; }).forEach(function (x) { const i = q.indexOf(x); if (i >= 0) { q.splice(i, 1); x.fn(); } }); },
    pending: function () { return q.length; } };
}
// 전역 setTimeout을 잠깐 가짜로 바꾼다(동기 구간에서만 — 시험 러너가 쓰는 타이머를 건드리지 않게 await 없이 쓴다)
function withGlobalTimers(fn) {
  const T = fakeTimers(), s0 = globalThis.setTimeout, c0 = globalThis.clearTimeout;
  globalThis.setTimeout = T.setT; globalThis.clearTimeout = T.clearT;
  try { return fn(T); } finally { globalThis.setTimeout = s0; globalThis.clearTimeout = c0; }
}
function flush() { return new Promise(function (r) { setImmediate(r); }); }

// ── ① ② kbboard loadGoals: 표시용 gs.reloading과 저장 잠금 gs.busy 분리 ──
function loadGoalsOf(env) {
  const a = K.indexOf('  function loadGoals() {'), b = K.indexOf('\n  }\n', a) + 4;
  assert.ok(a > 0 && b > a);
  const f = new Function('U', 'gs', 'skel', 'fetchJson', 'renderGoals', 'renderOurs', 'goalYear', 'BYID', 'kbb', 'dash', 'applyJustMany', 'dlg', 'paintAdd', 'maybeCarry', 'host', '$',
    K.slice(a, b) + '\nreturn loadGoals;');
  return f(env.U, env.gs, skel, env.fetchJson, env.renderGoals, function () {}, env.goalYear, {}, kbb, { setGoals: function () {} }, function () {}, null, function () {}, function () {}, {}, function () { return null; });
}
function mkEnv(over) {
  const pend = [], env = {
    U: { serverMode: function () { return true; }, hasEmp: function () { return true; } },
    gs: { st: 'ok', data: { year: 2026, items: [] }, sumSt: 'ok', seq: 0, busy: false, reloading: false, gate: null, tab: 'goal' },
    year: 2026, rendered: [], pend: pend,
    goalYear: function () { return env.year; },
    renderGoals: function () { env.rendered.push({ st: env.gs.st, reloading: env.gs.reloading, busy: env.gs.busy }); },
    fetchJson: function () { return new Promise(function (res) { pend.push(res); }); } };
  return Object.assign(env, over || {});
}

test('같은 연도 재조회: 옛 값 유지(st ok)·reloading만 켜고 gs.busy는 건드리지 않는다, 끝나면 reloading 해제', async function () {
  const e = mkEnv(), ld = withGlobalTimers(function () { return loadGoalsOf(e); });
  e.gs.busy = false;
  const p = withGlobalTimers(function () { return ld(); });   // 타이머는 가짜(8초 띠 타이머가 실제로 남지 않게)
  assert.strictEqual(e.gs.st, 'ok'); assert.ok(e.gs.data, '옛 줄 자료 유지');
  assert.strictEqual(e.gs.reloading, true); assert.strictEqual(e.gs.busy, false);
  assert.deepStrictEqual(e.rendered[e.rendered.length - 1], { st: 'ok', reloading: true, busy: false });
  e.pend[0]({ status: 'ok', data: { year: 2026, items: [] } });
  await p; await flush();
  assert.strictEqual(e.gs.reloading, false); assert.strictEqual(e.gs.busy, false); assert.strictEqual(e.gs.st, 'ok');
});

test('연도 변경(다른 조건): st loading으로 바뀌어 스켈레톤 6줄 대상, reloading 아님', function () {
  const e = mkEnv({ year: 2027 });
  withGlobalTimers(function () { loadGoalsOf(e)(); });
  assert.strictEqual(e.gs.st, 'loading'); assert.strictEqual(e.gs.reloading, false); assert.strictEqual(e.gs.busy, false);
  const KB = { year: 2027, rows: [], out: [], tab: 'goal', canEdit: true, sort: { key: 'due', dir: 'asc' }, total: 0, y0: 2026, prep: 'ok', st: 'loading' };
  ['goal', 'watch'].forEach(function (tab) {
    const h = kbb.goalTableHtml(Object.assign({}, KB, { tab: tab }));
    assert.strictEqual((h.match(/<tr class="sk-row">/g) || []).length, 6, tab);
  });
  // 같은 연도 다시 불러오기 상태(st ok, 줄 있음)의 표에는 sk-row가 없다
  const ok = kbb.goalTableHtml(Object.assign({}, KB, { st: 'ok', total: 0 }));
  assert.ok(ok.indexOf('sk-row') < 0 && ok.indexOf('data-sk-sr') < 0);
});

test('저장 잠금(gs.busy=true) 중 재조회가 끝나도 gs.busy는 그대로 — 재조회가 잠금을 풀지 않는다', async function () {
  const e = mkEnv();
  e.gs.busy = true;
  const p = withGlobalTimers(function () { return loadGoalsOf(e)(); });
  assert.strictEqual(e.gs.busy, true);
  e.pend[0]({ status: 'ok', data: { year: 2026, items: [] } });
  await p; await flush();
  assert.strictEqual(e.gs.busy, true, '저장 중 잠금 유지');
  assert.strictEqual(e.gs.reloading, false);
  // 반대로 loadGoals 소스 어디에도 gs.busy 대입이 없다
  const a = K.indexOf('  function loadGoals() {'), src = K.slice(a, K.indexOf('\n  }\n', a));
  assert.ok(!/gs\.busy\s*=/.test(src));
});

test('renderGoals 표시: 재조회는 aria-busy=true·sr 문구 없음, 처음 로딩은 sr 문구(목표 탭 \'목표 기관\'·관심 탭 \'관심 기관\')', function () {
  const m = /(const box = \$\('hb-goals'\); if \(box\) skel\.sync\([^\n]*\);)/.exec(K);
  assert.ok(m, 'skel.sync 호출 줄');
  const run = new Function('$', 'skel', 'gs', m[1]);
  function frame() {
    const f = { attrs: {}, html: [], parentNode: {}, previousElementSibling: null,
      setAttribute: function (k, v) { f.attrs[k] = v; }, insertAdjacentHTML: function (pos, h) { f.html.push(h); } };
    return f;
  }
  let f = frame();
  run(function () { return f; }, skel, { st: 'ok', reloading: true, busy: false, tab: 'goal' });
  assert.strictEqual(f.attrs['aria-busy'], 'true'); assert.deepStrictEqual(f.html, []);
  f = frame(); run(function () { return f; }, skel, { st: 'ok', reloading: false, busy: true, tab: 'goal' });   // 저장 잠금은 표시와 무관
  assert.strictEqual(f.attrs['aria-busy'], 'false'); assert.deepStrictEqual(f.html, []);
  f = frame(); run(function () { return f; }, skel, { st: 'loading', tab: 'goal' });
  assert.strictEqual(f.attrs['aria-busy'], 'true'); assert.ok(f.html.length === 1 && f.html[0].indexOf('목표 기관을 불러오는 중입니다.') > 0);
  f = frame(); run(function () { return f; }, skel, { st: 'loading', tab: 'watch' });
  assert.ok(f.html.length === 1 && f.html[0].indexOf('관심 기관을 불러오는 중입니다.') > 0);
  // 요약 띠 aria-busy도 같은 표시 상태를 본다
  assert.ok(/band\.setAttribute\('aria-busy', gs\.st === 'loading' \|\| gs\.reloading \?/.test(K));
});

test('오프라인으로 바뀌면 진행 중이던 gate를 끝내고 reloading을 푼다(타이머 0)', function () {
  withGlobalTimers(function (T) {
    const e = mkEnv(), ld = loadGoalsOf(e);
    ld();
    assert.ok(T.pending() >= 1 && e.gs.reloading === true);
    e.U.serverMode = function () { return false; };
    ld();
    assert.strictEqual(e.gs.st, 'offline'); assert.strictEqual(e.gs.reloading, false); assert.strictEqual(T.pending(), 0);
  });
});

// ── ③ skel.timedFetch 브라우저 경로 ──
function browserSkel() {
  const p = require.resolve('../js/skel.js');
  globalThis.self = { document: {} };
  delete require.cache[p];
  try { return require(p); } finally { delete globalThis.self; delete require.cache[p]; }
}
test('timedFetch(브라우저): ms가 지나면 abort되어 reject, signal이 전달된다', async function () {
  const s = browserSkel(); let seen;
  const f = function (u, i) { seen = i; return new Promise(function (res, rej) { i.signal.addEventListener('abort', function () { rej(new Error('aborted')); }); }); };
  await assert.rejects(s.timedFetch(f, '/a', { method: 'POST' }, 20), /aborted/);
  assert.ok(seen.signal && seen.signal.aborted === true); assert.strictEqual(seen.method, 'POST');
});
test('timedFetch(브라우저): 응답이 오면 타이머를 풀어 뒤늦게 abort하지 않는다 / 오류로 끝나도 정리', async function () {
  const s = browserSkel(); let sig;
  const r = await s.timedFetch(function (u, i) { sig = i.signal; return Promise.resolve({ ok: true }); }, '/a', undefined, 20);
  assert.strictEqual(r.ok, true);
  await new Promise(function (res) { setTimeout(res, 60); });
  assert.strictEqual(sig.aborted, false, '응답 뒤 타이머 정리');
  let sig2;
  await assert.rejects(s.timedFetch(function (u, i) { sig2 = i.signal; return Promise.reject(new Error('net')); }, '/a', undefined, 20), /net/);
  await new Promise(function (res) { setTimeout(res, 60); });
  assert.strictEqual(sig2.aborted, false, '오류 뒤에도 타이머 정리');
});
test('timedFetch(브라우저): 호출자가 signal을 주면 그대로 넘기고 시간 제한을 걸지 않는다', async function () {
  const s = browserSkel(), c = new AbortController(), init = { signal: c.signal }; let seen;
  await s.timedFetch(function (u, i) { seen = i; return Promise.resolve({}); }, '/a', init, 20);
  assert.strictEqual(seen, init);
  await s.timedFetch(function (u, i) { seen = i; return Promise.resolve({}); }, '/b');   // init 없이도 signal을 붙인다
  assert.ok(seen.signal);
});

// ── ④ gate 타이머 정리 ──
test('gate: start→start→end 뒤 남은 타이머 0, end를 두 번 불러도 안전', function () {
  const T = fakeTimers(), log = [];
  const g = skel.gate({ setT: T.setT, clearT: T.clearT, busy: function (on) { log.push(on); } });
  g.start('switch'); g.start('switch');
  assert.strictEqual(T.pending(), 2, '앞 타이머를 풀고 새로 건다(2개: 150ms·8초)');
  g.end();
  assert.strictEqual(T.pending(), 0);
  assert.doesNotThrow(function () { g.end(); });
  assert.strictEqual(T.pending(), 0); assert.strictEqual(g.isActive(), false);
  g.start('first'); g.start('refresh'); g.end(); g.end();
  assert.strictEqual(T.pending(), 0);
});

// ── ⑥ 12-15 qa 6절 A·B·C ──
const dgn = require('../js/designer.js');
const portal = require('../js/portal.js');
const count = function (h, s) { return h.split(s).length - 1; };
const PT = fs.readFileSync(path.join(__dirname, '..', 'js', 'portal.js'), 'utf8').replace(/\r\n/g, '\n');

test('A: skel.part lines — 막대 둘/칩 둘을 sk-stack으로 쌓고, lines가 없으면 sk-stack 없음', function () {
  const h = skel.rowsHtml([{ kind: 'line', lines: [0.5, '20px'] }, { kind: 'chip', lines: [56, 56] }, { kind: 'line', w: 0.5 }], 1);
  assert.strictEqual(count(h, 'sk-stack'), 2);
  assert.strictEqual(count(h, 'class="sk-chip"'), 2);
  assert.strictEqual(count(h, 'class="sk-line"'), 3);   // 두 줄 칸 2 + 일반 칸 1
  assert.ok(skel.rowsHtml([{ kind: 'line', w: 0.5 }, { kind: 'chip' }], 2).indexOf('sk-stack') < 0);
});
test('A: 작업함 로딩 행은 2·6·7열이 두 줄 칸(행마다 sk-stack 3개), 끝 상태에는 sk-stack 없음', function () {
  const ld = dgn.boardHtml(null, 'mine', new Date('2027-03-06T00:00:00'), null, { loading: true });
  assert.strictEqual(count(ld, '<tr class="sk-row">'), 5);
  assert.strictEqual(count(ld, 'sk-stack'), 15);
  assert.strictEqual(count(ld, 'class="sk-chip"'), 15, '칩은 부서 3열만(결재 칸은 막대 두 줄 — 칩 쌓기는 행이 12px 넘친다)');
  assert.ok(dgn.boardHtml(null, 'mine', new Date('2027-03-06T00:00:00'), null).indexOf('sk-stack') < 0);
});
test('B: 열을 모르는 첫 로드도 기본 영업 열로 전체 머리(pb-corner rowspan=2 + 모든 열)를 그린다(12-16, 기관 열만 보이던 순간 제거)', function () {
  const h = pb.skeletonHtml(null, 5);
  assert.ok(h.indexOf('<th class="pb-corner" rowspan="2" scope="col">기관</th>') > 0 && h.indexOf('sk-head') < 0);
  assert.strictEqual(count(h, '<tr class="sk-row">'), 5);
});
test('C: P.tableHtml loading — sk-row 8줄·caption 유지·tb-empty 없음, 아니면 0건 문구(tb-empty)', function () {
  const h = portal.tableHtml([], { caption: '기관별 입찰 일정', loading: true });
  assert.strictEqual(count(h, '<tr class="sk-row">'), 8);
  assert.ok(h.indexOf('tb-empty') < 0 && h.indexOf('기관별 입찰 일정</caption>') > 0);
  assert.strictEqual(count(h, '<tbody'), 1);
  const e = portal.tableHtml([], { caption: 'x' });
  assert.ok(e.indexOf('tb-empty') > 0 && e.indexOf('sk-row') < 0);
});
// paintAll의 listWait·skel.sync 두 줄을 소스에서 떼어 가짜 틀로 돌린다(portal.mount 하네스가 없어 조각 시험)
function listWaitRun(app, rowsN, frame) {
  const a = PT.indexOf('const listWait ='), b = PT.indexOf('\n', PT.indexOf("skel.sync($('pt-sc')", a));
  assert.ok(a > 0 && b > a, 'listWait 소스');
  const src = PT.slice(a, b).replace(/keep\('pt-sc', P\.tableHtml\(.*\)\);/, 'out.loading = listWait;');
  const out = {};
  new Function('root', 'v', 'skel', '$', 'P', 'S', 'month', 'shown', 'keep', 'out', src)({ app: app }, { rows: new Array(rowsN) }, skel, function () { return frame; },
    portal, { sort: null, mode: 'all', org: 'all' }, 12, [], function () {}, out);
  return out;
}
function mkFrame() {
  const f = { attrs: {}, html: [], parentNode: {}, previousElementSibling: null,
    setAttribute: function (k, v) { f.attrs[k] = v; }, insertAdjacentHTML: function (pos, h) { f.html.push(h); } };
  return f;
}
test('C: 로딩 중(bootBusy true·0건)이면 aria-busy=true·sr 문구, false/없음/목록 있음이면 스켈레톤 아님', function () {
  let f = mkFrame(), o = listWaitRun({ bootBusy: function () { return true; } }, 0, f);
  assert.strictEqual(o.loading, true); assert.strictEqual(f.attrs['aria-busy'], 'true');
  assert.ok(f.html.length === 1 && f.html[0].indexOf('기관별 입찰 일정을 불러오는 중입니다.') > 0);
  [{ bootBusy: function () { return false; } }, {}, null].forEach(function (app) {
    f = mkFrame(); o = listWaitRun(app, 0, f);
    assert.strictEqual(o.loading, false); assert.strictEqual(f.attrs['aria-busy'], 'false'); assert.deepStrictEqual(f.html, []);
  });
  assert.strictEqual(listWaitRun({ bootBusy: function () { return true; } }, 3, mkFrame()).loading, false, '줄이 있으면 스켈레톤 아님');
});
test('C: onDataReady 뒤(bootBusy false) 틀의 sr 문구·aria-busy가 풀린다', function () {
  const f = mkFrame(), sr = { hasAttribute: function (k) { return k === 'data-sk-sr'; }, parentNode: { removeChild: function () { f.removed = true; } } };
  listWaitRun({ bootBusy: function () { return true; } }, 0, f);
  f.previousElementSibling = sr;
  listWaitRun({ bootBusy: function () { return false; } }, 0, f);
  assert.strictEqual(f.attrs['aria-busy'], 'false'); assert.strictEqual(f.removed, true);
});
test('C: app.bootBusy — 요청 중 true, 서버가 없어 실패하면(file 모드) false로 돌아온다', async function () {
  const p = require.resolve('../js/app.js');
  globalThis.document = { addEventListener: function () {} };
  globalThis.fetch = function () { return Promise.reject(new Error('file mode')); };
  delete require.cache[p];
  try {
    const m = require(p), app = (m && m.app) || globalThis.app;
    assert.ok(app && typeof app.bootBusy === 'function' && app.bootBusy() === false);
    app.applyServerModeUI = function () {};   // 화면 그리기(store·DOM 필요)는 이 시험 대상이 아니다 — 끝에서 부르는 훅만 비운다
    const pr = app.bootstrapServer();
    assert.strictEqual(app.bootBusy(), true);
    await pr;
    assert.strictEqual(app.bootBusy(), false);
  } finally { delete globalThis.document; delete globalThis.fetch; delete require.cache[p]; }
});

// ── ⑤ pb.reset: 로딩 중 계정 전환 뒤 8초 띠 없음 ──
test('pb.reset을 로딩 중 부르면 옛 8초 타이머가 정리되어 8초 뒤에도 [data-sk-slow]가 생기지 않는다', function () {
  const inserted = [];
  const box = { innerHTML: '', scrollLeft: 0, scrollTop: 0, parentNode: {}, querySelectorAll: function () { return []; },
    insertAdjacentHTML: function (pos, h) { inserted.push(h); } };
  const sec = { addEventListener: function () {}, setAttribute: function () {} };
  const menu = { style: {}, innerHTML: '', setAttribute: function () {}, contains: function () { return false; }, querySelectorAll: function () { return []; }, addEventListener: function () {} };
  globalThis.document = { getElementById: function (id) { return id === 'pp-board' ? sec : id === 'pb-scroll' ? box : null; },
    createElement: function () { return menu; }, body: { appendChild: function () {}, contains: function () { return true; } }, addEventListener: function () {} };
  globalThis.window = { innerHeight: 800, innerWidth: 1200 };
  try {
    withGlobalTimers(function (T) {
      pb.reset();
      pb.show({ roleLabel: '영업', openCase: function () {}, openMap: function () {}, req: function () { return new Promise(function () {}); } }, {});
      assert.strictEqual(T.pending(), 1, '8초 타이머가 걸려 있다');
      pb.reset();
      assert.strictEqual(T.pending(), 0);
      T.tick(9000);
      assert.ok(!inserted.some(function (h) { return h.indexOf('data-sk-slow') >= 0; }), '8초 뒤에도 띠 없음');
    });
  } finally { delete globalThis.document; delete globalThis.window; }
});
