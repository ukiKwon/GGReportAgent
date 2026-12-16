'use strict';
// 12-15: 작성기한·공고 마감일 필수 표시 + 입력 오류 흔들기
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const pt = require('../js/preptask.js');
const dlg = require('../js/dlg.js');
const SRC = fs.readFileSync(path.join(__dirname, '../js/prep.js'), 'utf8');
const STAR = '<span class="dlg-req" aria-hidden="true">*</span>';

function pd(over, can, notice) {
  return Object.assign({ state: 'ok', d: { can_edit: can, steps: [{ step_cd: 'PROPOSAL', plan_date: '2026-12-10', rev_no: 1 }],
    final_submit_due: { notice_date: notice || null, plan_date: '2026-12-20', rev_no: 1, can_edit: can } } }, over);
}

test('고칠 수 있는 칸만 * 와 aria-required', function () {
  const h = pt.dueBoxHtml({ pd: pd({}, true) });
  assert.strictEqual(h.split(STAR).length - 1, 2);
  assert.strictEqual(h.split('aria-required="true"').length - 1, 2);
  const n = pt.dueBoxHtml({ pd: pd({}, true, '2026-12-22') });
  assert.strictEqual(n.split(STAR).length - 1, 2);   // 12-16: 공고 자료가 있어도 직접 입력할 수 있다(NOTICE_DUE_EXISTS 폐지)
  assert.ok(pt.dueBoxHtml({ pd: pd({}, false) }).indexOf(STAR) < 0);
});

test('작성기한 빨간 테두리는 칸 오류일 때만', function () {
  assert.ok(/id="pd-date"[^>]*aria-invalid="true"/.test(pt.dueBoxHtml({ pd: pd({ err: 'x', dueBad: true }, true) })));
  assert.ok(!/id="pd-date"[^>]*aria-invalid/.test(pt.dueBoxHtml({ pd: pd({ err: 'x' }, true) })));
});

function harness(nodes, state, reqFn) {
  const flags = [], calls = [];
  const src = SRC.slice(SRC.indexOf('function flagPlanDue('), SRC.indexOf('// ── 제안서 작성 4단계'));
  const ready = SRC.slice(SRC.indexOf('function readyFinalDue('), SRC.indexOf('function loadPlanDue('));
  const root = { preptask: pt, dlg: { dateBadMsg: dlg.dateBadMsg, flag: function (n, o) { flags.push(o); } } };
  const fns = new Function('pdNow', 'root', 'S', 'el', 'str', 'req', 'base', 'ui', 'atPlanStep', 'paintCase', 'openNextAsk',
    ready + '\n' + src + '\nreturn { onPlanDue: onPlanDue, readyFinalDue: readyFinalDue };')(
    function () { return state; }, root, { selected: 'B1', pd: state, board: null }, function (id) { return nodes[id] || null; },
    function (v) { return v == null ? '' : String(v); },
    function () { calls.push('req'); return reqFn(); }, function () { return ''; }, function () {}, function () { return true; }, function () {}, function () {});
  return { fns: fns, flags: flags, calls: calls };
}
function run(final, input, reqFn) {
  const state = pd({ bid: 'B1' }, true), err = { textContent: '' };
  const h = harness({ 'pd-date': input, 'pd-final-date': input, 'pd-err': err, 'pd-final-err': err }, state, reqFn);
  h.fns.onPlanDue(final);
  return { state: state, flags: h.flags, calls: h.calls, err: err };
}
const node = function (value, bad) { return { value: value, validity: { badInput: !!bad }, addEventListener: function () {} }; };

test('빈 값·일부 입력은 요청 없이 칸 오류 + 포커스', function () {
  const a = run(false, node(''));
  assert.deepStrictEqual([a.calls.length, a.err.textContent, a.flags], [0, pt.T.p4.dueNeed, [{ by: 'pd-err', focus: true }]]);
  const b = run(true, node('', true));
  assert.strictEqual(b.err.textContent, '제안서 공고 마감일을 연·월·일까지 모두 입력하세요.');
  assert.deepStrictEqual(b.flags, [{ by: 'pd-final-err', focus: true }]);
});

test('[다음]: 작성기한이 비면 막는다 — 두 칸 다 비면 문장은 둘 다, 커서는 작성기한만. 칸이 없으면(고칠 수 없음·잠김) 막지 않는다', function () {
  const e1 = { textContent: '' }, e2 = { textContent: '' };
  const both = harness({ 'pd-date': node(''), 'pd-final-date': node(''), 'pd-err': e1, 'pd-final-err': e2 }, pd({ bid: 'B1' }, true));
  assert.strictEqual(both.fns.readyFinalDue(), false);
  assert.deepStrictEqual([e1.textContent, e2.textContent, both.calls.length], [pt.T.p4.dueNeed, pt.T.p4.finalDueNeed, 0]);
  assert.deepStrictEqual(both.flags, [{ by: 'pd-final-err', focus: false }, { by: 'pd-err', focus: true }]);
  // 공고 마감일이 저장돼 있어도 작성기한이 비면 막는다
  const one = harness({ 'pd-date': node(''), 'pd-final-date': node('2026-12-20'), 'pd-err': { textContent: '' } }, pd({ bid: 'B1' }, true));
  assert.strictEqual(one.fns.readyFinalDue(), false);
  assert.deepStrictEqual(one.flags, [{ by: 'pd-err', focus: true }]);
  const locked = harness({ 'pd-final-date': node('2026-12-20') }, pd({ bid: 'B1' }, true));
  assert.strictEqual(locked.fns.readyFinalDue(), true);
  assert.strictEqual(locked.flags.length, 0);
});

test('[다음]: 저장 안 한 날짜는 공고 마감일 → 작성기한 순으로 저장하고 넘어간다. 거절되면 머물고, 저장값과 같으면 다시 저장하지 않는다', async function () {
  const tick = function () { return new Promise(function (r) { setImmediate(r); }); };
  const slice = function (a, b) { return SRC.slice(SRC.indexOf(a), SRC.indexOf(b)); };
  const src = slice('function readyFinalDue(', 'function loadPlanDue(') + '\n' + slice('function flagPlanDue(', '// ── 제안서 작성 4단계');
  async function next(dueValue, finalValue, reject) {
    const state = pd({ bid: 'B1' }, true), puts = [], flags = [];
    let passed = 0, fns = null;
    const nodes = { 'pd-date': node(dueValue), 'pd-final-date': node(finalValue), 'pd-err': { textContent: '' }, 'pd-final-err': { textContent: '' } };
    const openNextAsk = function () { if (fns.readyFinalDue()) passed++; };
    const req = function (method, url, body) {
      const step = url.split('/').pop();
      puts.push(step);
      if (step === reject) return Promise.reject({ status: 400, detail: { code: 'DUE_AFTER_OFFICIAL' } });
      (step === 'PROPOSAL' ? state.d.steps[0] : state.d.final_submit_due).plan_date = body.plan_date;
      return Promise.resolve({});
    };
    const root = { preptask: pt, dlg: { dateBadMsg: dlg.dateBadMsg, flag: function (n, o) { flags.push(o); } } };
    const params = { pdNow: function () { return state; }, root: root, S: { selected: 'B1', pd: state, board: null },
      el: function (id) { return nodes[id] || null; }, str: function (v) { return v == null ? '' : String(v); },
      req: req, base: function () { return ''; }, ui: function () {}, atPlanStep: function () { return true; }, paintCase: function () {},
      openNextAsk: openNextAsk, invalidateCache: function () {}, setFlash: function () {},
      loadPlanDue: function (id, o) { state.busy = false; if (o.done) o.done(); } };
    fns = new Function(Object.keys(params).join(','), src + '\nreturn { readyFinalDue: readyFinalDue };')
      .apply(null, Object.keys(params).map(function (k) { return params[k]; }));
    openNextAsk();
    for (let i = 0; i < 4; i++) await tick();
    return { puts: puts, passed: passed, flags: flags };
  }
  const ok = await next('2026-12-11', '2026-12-21');
  assert.deepStrictEqual([ok.puts, ok.passed], [['FINAL_SUBMIT_DUE', 'PROPOSAL'], 1]);
  const no = await next('2026-12-25', '2026-12-20', 'PROPOSAL');
  assert.deepStrictEqual([no.puts, no.passed, no.flags], [['PROPOSAL'], 0, [{ by: 'pd-err', focus: true }]]);
  const same = await next('2026-12-10', '2026-12-20');
  assert.deepStrictEqual([same.puts, same.passed], [[], 1]);
});

test('400 DUE_AFTER_OFFICIAL 은 칸 오류, 500 은 문장만', async function () {
  const tick = function () { return new Promise(function (r) { setImmediate(r); }); };
  const a = run(false, node('2026-12-25'), function () { return Promise.reject({ status: 400, detail: { code: 'DUE_AFTER_OFFICIAL' } }); });
  await tick();
  assert.strictEqual(a.flags.length, 1);
  assert.strictEqual(a.state.dueBad, true);
  const b = run(false, node('2026-12-15'), function () { return Promise.reject({ status: 500 }); });
  await tick();
  assert.strictEqual(b.flags.length, 0);
});
