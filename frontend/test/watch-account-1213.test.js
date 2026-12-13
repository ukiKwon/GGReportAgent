// 계정이 바뀌면 앞 계정의 내 관심(♥) 목록이 새 계정에 새지 않는다 (12-13): render.resetWatch + owner(받을 때의 사번) 방어.
const test = require('node:test');
const assert = require('node:assert');
const logic = require('../js/logic.js');
const store = require('../js/store.js');
const render = require('../js/render.js');
const dash = require('../js/dashboard.js');

async function withSession(emp, fn) {   // fn이 Promise여도 끝날 때까지 가짜 저장소를 유지한다
  const mem = {};
  const fake = { getItem: (k) => (k in mem ? mem[k] : null), setItem: (k, v) => { mem[k] = String(v); }, removeItem: (k) => { delete mem[k]; } };
  const prev = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
  Object.defineProperty(globalThis, 'localStorage', { value: fake, configurable: true, writable: true });
  try {
    store.saveSession({ mode: 'account', id: 'x', emp: emp });
    return await fn(function (e) { store.saveSession({ mode: 'account', id: 'x', emp: e }); });
  } finally { if (prev) Object.defineProperty(globalThis, 'localStorage', prev); else delete globalThis.localStorage; }
}

const REC = { name: '가람시청', institutionId: 'I1', region: '11', type: '지자체' };
const DATA = { year: 2026, can_edit: true, goal_change_mode: 'APPROVAL', items: [], watch_items: [], pending_goal_items: [] };

test('resetWatch: ready+mine이 idle·size 0으로 돌아가고, 새 계정의 빈 응답이면 단추는 add', () => {
  render.watch = { st: 'ready', mine: new Set(['I1']) };
  render._watchBusy = { I1: true };
  render.resetWatch();
  assert.strictEqual(render.watch.st, 'idle');
  assert.strictEqual(render.watch.mine.size, 0);
  assert.deepStrictEqual(render._watchBusy, {});
  assert.strictEqual(dash.goalBtnModel(REC, { data: DATA, watch: null }).watch, 'add');
});

test('owner: 받을 때의 사번이 지금과 다르면 idle로 본다(초기화를 놓쳐도 새지 않는다)', async () => {
  await withSession('1111111', (setEmp) => {
    store.setServerData([]);
    try {
      render.watch = { st: 'ready', owner: '1111111', mine: new Set(['I1']) };
      assert.strictEqual(render.watchState().st, 'ready');
      assert.strictEqual(render.hearted({ name: 'A', institutionId: 'I1' }), true);
      setEmp('3806152');
      assert.strictEqual(render.hearted({ name: 'A', institutionId: 'I1' }), false);
      assert.strictEqual(render.watchState().st, 'idle');
      assert.strictEqual(render.watch.mine.size, 0);
    } finally { store.clearServerData(); render.resetWatch(); }
  });
});

test('syncWatch: 받은 목록에 owner를 담고, 요청 중 계정이 바뀌면 늦은 응답을 버린다', async () => {
  await withSession('1111111', async (setEmp) => {
    store.setServerData([]);
    try {
      render.resetWatch();
      render.env.fetch = () => Promise.resolve({ status: 200, json: () => Promise.resolve({ items: [{ institution_id: 'I1' }] }) });
      assert.strictEqual(await render.syncWatch(null), true);
      assert.strictEqual(render.watch.owner, '1111111');
      render.resetWatch();
      render.env.fetch = () => { setEmp('3806152'); return Promise.resolve({ status: 200, json: () => Promise.resolve({ items: [{ institution_id: 'I1' }] }) }); };
      assert.strictEqual(await render.syncWatch(null), false);
      assert.strictEqual(render.watch.mine.size, 0);
    } finally { store.clearServerData(); render.env.fetch = null; render.resetWatch(); }
  });
});

test('토글 직전 흐름: owner A ready(mine 빈) → 사번 B가 되면 idle이라 syncWatch가 다시 받고, B의 I1을 보고 DELETE를 보낸다', async () => {
  await withSession('1111111', async (setEmp) => {
    store.setServerData([]);
    try {
      render.resetWatch();
      render.watch = { st: 'ready', owner: '1111111', mine: new Set() };
      setEmp('3806152');
      assert.notStrictEqual(render.watchState().st, 'ready');   // 토글 경로가 보는 값: ready가 아니므로 먼저 GET을 보낸다
      const calls = [];
      render.env.fetch = (url, init) => {
        init = init || {}; calls.push((init.method || 'GET') + ' ' + url);
        const body = (init.method || 'GET') === 'GET' ? { items: [{ institution_id: 'I1' }] } : {};
        return Promise.resolve({ status: 200, json: () => Promise.resolve(body) });
      };
      await render.syncWatch(null);
      assert.strictEqual(render.watchState().mine.has('I1'), true);
      const o = await render.toggleWatch({ name: '가람시청', institutionId: 'I1' }, null);
      assert.strictEqual(o.ok, true);
      assert.strictEqual(calls[0], 'GET /my-watch');
      assert.ok(calls.some(c => c === 'DELETE /institutions/I1/my-watch'));
    } finally { store.clearServerData(); render.env.fetch = null; render.resetWatch(); }
  });
});

test('배선: dashboard.onProfileChange(사번 변경)가 render.resetWatch를 부른다', () => {
  const fs = require('fs'), path = require('path');
  const src = fs.readFileSync(path.join(__dirname, '..', 'js', 'dashboard.js'), 'utf8');
  assert.match(src, /btnX\.seq \+= 1; btnX\.data = null;[^\n]*\n\s*if \(root\.render && typeof root\.render\.resetWatch === 'function'\) root\.render\.resetWatch\(\)/);
  // 토글 경로도 owner 검사(watchState)를 거친다 — R.watch를 직접 보고 건너뛰지 않는다(qa P3-1). node에서는 root가 모듈 객체라 동작 시험 대신 소스로 고정한다.
  const tg = src.slice(src.indexOf('function gbToggleWatch'), src.indexOf('function gbOpenAdd'));
  assert.match(tg, /R\.watchState === 'function' \? R\.watchState\(\) : R\.watch/);
  assert.ok(!/R\.watch && R\.watch\.st === 'ready'/.test(tg));
  assert.ok(logic);
});
