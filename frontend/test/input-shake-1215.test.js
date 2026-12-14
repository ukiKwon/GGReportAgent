'use strict';
// 입력 오류 흔들기(사용자 12-15, design-reviewer 12-14) — dlg.shake·invalid·flag·dateState, 대결·사용자 등록 검사, 로그인 연결·CSS.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const read = function (p) { return fs.readFileSync(path.join(__dirname, '..', p), 'utf8'); };
const HTML = read('index.html'), APP = read('js/app.js');
function freshDlg() { delete require.cache[require.resolve('../js/dlg.js')]; return require('../js/dlg.js'); }

function mkWin(reduce) {
  const w = { raf: [], timers: [], reduce: !!reduce };
  w.requestAnimationFrame = function (f) { w.raf.push(f); };
  w.setTimeout = function (f, ms) { w.timers.push({ f: f, ms: ms }); };
  w.matchMedia = function () { return { matches: w.reduce }; };
  w.flushRaf = function () { w.raf.splice(0).forEach(function (f) { f(); }); };
  w.flushTimers = function () { w.timers.splice(0).forEach(function (t) { t.f(); }); };
  return w;
}
function mkDoc(win) {
  const ids = {}, doc = { defaultView: win, getElementById: function (id) { return ids[id] || null; }, createElement: function (t) { return mkEl(doc, t); } };
  doc._ids = ids; return doc;
}
function mkEl(doc, tag) {
  const cls = {}, attrs = {}, l = {};
  const e = {
    tagName: String(tag).toUpperCase(), ownerDocument: doc, dataset: {}, parentNode: null, offsetWidth: 0, focused: 0, textContent: '', l: l,
    classList: { add: function (c) { cls[c] = 1; }, remove: function (c) { delete cls[c]; }, contains: function (c) { return !!cls[c]; } },
    setAttribute: function (k, v) { attrs[k] = String(v); }, getAttribute: function (k) { return k in attrs ? attrs[k] : null; },
    removeAttribute: function (k) { delete attrs[k]; },
    addEventListener: function (t, f) { (l[t] = l[t] || []).push(f); },
    focus: function () { e.focused += 1; }, scrollIntoView: function () {},
    insertAdjacentElement: function (pos, c) { return c; }, closest: function () { return e.groupNode || null; }
  };
  Object.defineProperty(e, 'id', { get: function () { return attrs.id || ''; }, set: function (v) { attrs.id = v; doc._ids[v] = e; } });
  return e;
}

test('shake: 다음 프레임에 붙이고 400ms 타이머로 떼며, 그 안에는 다시 시작하지 않는다', function () {
  const D = freshDlg(), win = mkWin(false), f = mkEl(mkDoc(win), 'input');
  assert.strictEqual(D.shake(f), true);
  assert.ok(!f.classList.contains('is-shake'), 'rAF 전에는 붙지 않는다');
  win.flushRaf(); assert.ok(f.classList.contains('is-shake'));
  assert.strictEqual(D.shake(f), false, '흔드는 중 재시작 없음');
  assert.deepStrictEqual(win.timers.map(function (t) { return t.ms; }), [400]);
  win.flushTimers(); assert.ok(!f.classList.contains('is-shake'));
  assert.strictEqual(D.shake(f), true, '끝난 뒤에는 다시 흔든다');
});
test('shake: 감소 설정이면 650ms 뒤에 뗀다', function () {
  const D = freshDlg(), win = mkWin(true), f = mkEl(mkDoc(win), 'input');
  D.shake(f);
  assert.deepStrictEqual(win.timers.map(function (t) { return t.ms; }), [650]);
});
test('shake: 묶음 칸은 묶음 틀을 흔들고, 흔들 수 없는 요소·null은 false', function () {
  const D = freshDlg(), win = mkWin(false), doc = mkDoc(win), g = mkEl(doc, 'span'), sel = mkEl(doc, 'select');
  sel.groupNode = g;
  D.shake(sel); win.flushRaf();
  assert.ok(g.classList.contains('is-shake') && !sel.classList.contains('is-shake'));
  assert.strictEqual(D.shake({}), false); assert.strictEqual(D.shake(null), false);
});
test('invalid: focus:true 로 실제 포커스를 옮겼을 때만 흔든다(포커스 없으면 안 흔든다)', function () {
  const D = freshDlg(), win = mkWin(false), doc = mkDoc(win), a = mkEl(doc, 'input'), b = mkEl(doc, 'input');
  a.id = 'a'; b.id = 'b';
  a.parentNode = {}; b.parentNode = {};
  D.invalid(a, '첫 칸', {}); win.flushRaf();
  assert.strictEqual(a.focused, 0); assert.ok(!a.classList.contains('is-shake'));
  D.invalid(b, '둘째', { focus: true }); win.flushRaf();
  assert.strictEqual(b.focused, 1); assert.ok(b.classList.contains('is-shake'));
  assert.strictEqual(b.getAttribute('aria-invalid'), 'true');
});
test('flag: 칸 표시·describedby, 고치면 걷고 문장 요소를 비운다, focus 때만 흔든다', function () {
  const D = freshDlg(), win = mkWin(false), doc = mkDoc(win), f = mkEl(doc, 'input'), msg = mkEl(doc, 'span');
  msg.id = 'dp-msg'; msg.textContent = '문장';
  doc.querySelector = function (s) { return s.indexOf('dp-msg') >= 0 && f.getAttribute('aria-invalid') === 'true' ? f : null; };
  D.flag(f, { by: 'dp-msg' }); win.flushRaf();
  assert.strictEqual(f.getAttribute('aria-invalid'), 'true'); assert.strictEqual(f.getAttribute('aria-describedby'), 'dp-msg'); assert.ok(!f.classList.contains('is-shake'));
  D.flag(f, { by: 'dp-msg', focus: true }); win.flushRaf();
  assert.strictEqual(f.focused, 1); assert.ok(f.classList.contains('is-shake'));
  f.l.input[0]();
  assert.strictEqual(f.getAttribute('aria-invalid'), null); assert.strictEqual(f.getAttribute('aria-describedby'), null); assert.strictEqual(msg.textContent, '');
});
test('dateState·dateBadMsg: 일부만 입력 / 빈 칸 / 정상 / 꺼진 칸', function () {
  const D = freshDlg();
  assert.strictEqual(D.dateState({ validity: { badInput: true }, value: '' }), 'bad');
  assert.strictEqual(D.dateState({ value: '' }), 'empty');
  assert.strictEqual(D.dateState({ value: '2026-12-20' }), '');
  assert.strictEqual(D.dateState({ value: '', disabled: true }), '');
  assert.strictEqual(D.dateState(null), '');
  assert.strictEqual(D.dateBadMsg('시작일'), '시작일을 연·월·일까지 모두 입력하세요.');
  assert.strictEqual(D.dateBadMsg('협약 개시일'), '협약 개시일을 연·월·일까지 모두 입력하세요.');
});

test('deputy.formChecks: 칸별 문장, 날짜 순서는 종료일, 적다 만 날짜는 연·월·일 문장', function () {
  const deputy = require('../js/deputy.js');
  const ok = { deputy_emp_no: '5640327', start_date: '2026-11-02', end_date: '2026-11-05' };
  assert.deepStrictEqual(deputy.formChecks(ok, '2026-11-01'), []);
  assert.deepStrictEqual(deputy.formChecks({}, '2026-11-01').map(function (c) { return c.field; }), ['deputy_emp_no', 'start_date', 'end_date']);
  assert.deepStrictEqual(deputy.formChecks(Object.assign({}, ok, { end_date: '2026-11-01' }), '2026-11-01'), [{ field: 'end_date', msg: '종료일은 시작일 이후여야 합니다.' }]);
  assert.strictEqual(deputy.formChecks(Object.assign({}, ok, { start_date: '' }), '2026-11-01', { start: true })[0].msg, '시작일을 연·월·일까지 모두 입력하세요.');
  assert.strictEqual(deputy.formChecks(Object.assign({}, ok, { end_date: '' }), '2026-11-01', { end: true })[0].msg, '종료일을 연·월·일까지 모두 입력하세요.');
  assert.strictEqual(deputy.formChecks(ok, '2026-11-03')[0].field, 'start_date');
  assert.strictEqual(deputy.formError(ok, '2026-11-03'), '시작일은 오늘 이후여야 합니다.');
});
test('admin.userFormErrors: 사번·이름·역할 칸별로 모두 돌려주고 formError는 첫 문장', function () {
  const admin = require('../js/admin.js');
  assert.deepStrictEqual(admin.userFormErrors({ emp_no: '12', name: '', role: '' }, true).map(function (c) { return c.field; }), ['emp_no', 'name', 'role']);
  assert.deepStrictEqual(admin.userFormErrors({ emp_no: '', name: '가', role: '영업팀' }, false), []);
  assert.strictEqual(admin.userFormError({ emp_no: '12', name: '', role: '' }, true), '사번은 숫자 7자리여야 합니다.');
});
test('eventsched.rangeError: 일부만 적은 날짜는 연·월·일 문장, 2인자 호출은 그대로', function () {
  const es = require('../js/eventsched.js');
  assert.strictEqual(es.rangeError('', '2026-12-31', { from: true }), '시작일을 연·월·일까지 모두 입력하세요.');
  assert.strictEqual(es.rangeError('2026-12-01', '', { to: true }), '종료일을 연·월·일까지 모두 입력하세요.');
  assert.strictEqual(es.rangeError('', '2026-12-31'), '시작일과 종료일을 고르세요.');
});

// 로그인 연결부(app.js)를 가짜 화면에서 실제로 돌린다 — 구현 글자가 아니라 동작을 본다(qa 4절).
function mkLogin() {
  const D = freshDlg(), win = mkWin(false), doc = mkDoc(win), els = {};
  ['login-id', 'login-role', 'login-pw', 'login-msg', 'login-go', 'login-view'].forEach(function (id) {
    const n = mkEl(doc, id === 'login-id' || id === 'login-pw' ? 'input' : 'div'); n.id = id; n.value = ''; els[id] = n;
  });
  const root = {
    dlg: D, logic: { esc: String }, roles: { roleLabel: String },
    login: {
      groups: function () { return []; }, label: String,
      byId: function (v) { return v === 'tmp1' ? { id: 'tmp1', empNo: '5640327' } : null; },
      empNoFor: function (v) { return /^\d{7}$/.test(v) ? v : ''; },
      authenticate: function (v) { return v === 'tmp1' ? { id: 'tmp1', empNo: '5640327', name: 'x', role: 'r' } : null; }
    },
    store: { isServerMode: function () { return false; } }
  };
  const app = { enterApp: function () { app.entered = true; }, setBehindInert: function () {} };
  const s = APP.indexOf("const idEl = byId('login-id');"), e = APP.indexOf('// 둘러보기 = ', s);
  assert.ok(s > 0 && e > s, '로그인 연결부 조각을 찾는다');
  new Function('byId', 'root', 'app', 'fetch', APP.slice(s, e))(function (id) { return els[id]; }, root, app, function () { return new Promise(function () {}); });
  return { D: D, win: win, els: els, doc: doc, app: app, root: root };
}
const MSG_ID = '사번(숫자 7자리) 또는 임시 계정을 입력하세요.', MSG_PW = '비밀번호를 입력하세요.', MSG_BOTH = '사번(숫자 7자리) 또는 임시 계정과 비밀번호를 입력하세요.';
test('로그인: 둘 다 비우면 both 문장·두 칸 표시·사번 칸만 포커스·흔들기, 고치면 문장이 남은 칸에 맞게 바뀐다', function () {
  const t = mkLogin(), id = t.els['login-id'], pw = t.els['login-pw'], msg = t.els['login-msg'];
  t.els['login-go'].l.click[0](); t.win.flushRaf();
  assert.strictEqual(msg.textContent, MSG_BOTH);
  assert.strictEqual(id.getAttribute('aria-invalid'), 'true'); assert.strictEqual(pw.getAttribute('aria-invalid'), 'true');
  assert.strictEqual(id.getAttribute('aria-describedby'), 'login-msg');
  assert.strictEqual(id.focused, 1); assert.strictEqual(pw.focused, 0);
  assert.ok(id.classList.contains('is-shake') && !pw.classList.contains('is-shake'));
  id.value = '5640327'; id.l.input[0]();
  assert.strictEqual(msg.textContent, MSG_PW); assert.strictEqual(id.getAttribute('aria-invalid'), null);
  pw.value = 'a'; pw.l.input[0]();
  assert.strictEqual(msg.textContent, ''); assert.strictEqual(pw.getAttribute('aria-invalid'), null);
});
test('로그인: 비밀번호만 비면 문장은 비밀번호 안내, 사번이 틀리면 사번 안내(첫 칸 하나만 흔든다)', function () {
  const t = mkLogin(), id = t.els['login-id'], pw = t.els['login-pw'];
  id.value = '5640327'; t.els['login-go'].l.click[0](); t.win.flushRaf();
  assert.strictEqual(t.els['login-msg'].textContent, MSG_PW);
  assert.strictEqual(pw.focused, 1); assert.ok(pw.classList.contains('is-shake'));
  const u = mkLogin(); u.els['login-id'].value = 'abc'; u.els['login-pw'].value = 'x'; u.els['login-go'].l.click[0]();
  assert.strictEqual(u.els['login-msg'].textContent, MSG_ID);
});
test('로그인 F11: 사번 칸 Enter — 사번이 맞고 비밀번호가 비었으면 오류·흔들기 없이 비밀번호 칸으로 커서만', function () {
  const t = mkLogin(), id = t.els['login-id'], pw = t.els['login-pw'];
  id.value = '5640327'; id.l.keydown[0]({ key: 'Enter' }); t.win.flushRaf();
  assert.strictEqual(pw.focused, 1); assert.strictEqual(id.focused, 0);
  assert.strictEqual(id.getAttribute('aria-invalid'), null); assert.strictEqual(pw.getAttribute('aria-invalid'), null);
  assert.strictEqual(t.els['login-msg'].textContent, ''); assert.ok(!pw.classList.contains('is-shake'));
  id.value = 'tmp1'; id.l.keydown[0]({ key: 'Enter' });   // 임시 계정도 같다
  assert.strictEqual(pw.focused, 2); assert.strictEqual(pw.getAttribute('aria-invalid'), null);
  // 비밀번호 칸 Enter·사번이 틀린 Enter는 그대로 검사한다
  pw.l.keydown[0]({ key: 'Enter' }); t.win.flushRaf();
  assert.strictEqual(pw.getAttribute('aria-invalid'), 'true'); assert.strictEqual(t.els['login-msg'].textContent, MSG_PW);
  const u = mkLogin(); u.els['login-id'].value = 'abc'; u.els['login-id'].l.keydown[0]({ key: 'Enter' });
  assert.strictEqual(u.els['login-id'].getAttribute('aria-invalid'), 'true');
  const v = mkLogin(); v.els['login-id'].l.keydown[0]({ key: 'a' });
  assert.strictEqual(v.els['login-id'].getAttribute('aria-invalid'), null, 'Enter 아닌 키는 무시');
});
test('showLogin: 사번·비밀번호 칸의 aria-invalid를 모두 지운다(F5)', function () {
  const els = {}, doc = mkDoc(mkWin(false));
  ['login-view', 'login-msg', 'login-id', 'login-pw'].forEach(function (id) { const n = mkEl(doc, 'div'); n.id = id; n.value = ''; els[id] = n; });
  els['login-id'].setAttribute('aria-invalid', 'true'); els['login-pw'].setAttribute('aria-invalid', 'true');
  const s = APP.indexOf('app.showLogin = function'), e = APP.indexOf('app.enterApp = function', s);
  const app = { setBehindInert: function () {} };
  new Function('byId', 'root', 'app', APP.slice(s, e))(function (id) { return els[id]; }, {}, app);
  app.showLogin('');
  assert.strictEqual(els['login-id'].getAttribute('aria-invalid'), null); assert.strictEqual(els['login-pw'].getAttribute('aria-invalid'), null);
  assert.strictEqual(els['login-pw'].value, ''); assert.strictEqual(els['login-id'].focused, 1);
});
test('unflag: 같은 문장을 가리키는 틀린 칸이 둘이면 하나만 고쳐도 문장은 남고, 둘 다 고치면 비운다', function () {
  const D = freshDlg(), doc = mkDoc(mkWin(false)), a = mkEl(doc, 'input'), b = mkEl(doc, 'input'), msg = mkEl(doc, 'span');
  msg.id = 'm'; msg.textContent = '두 문장';
  doc.querySelector = function (sel) {
    const by = (/data-dlg-by="([^"]+)"/.exec(sel) || [])[1];
    return [a, b].filter(function (f) { return f.getAttribute('aria-invalid') === 'true' && f.dataset.dlgBy === by; })[0] || null;
  };
  D.flag(a, { by: 'm' }); D.flag(b, { by: 'm' });
  a.l.input[0]();
  assert.strictEqual(msg.textContent, '두 문장'); assert.strictEqual(a.getAttribute('aria-invalid'), null); assert.strictEqual(b.getAttribute('aria-invalid'), 'true');
  b.l.change[0]();
  assert.strictEqual(msg.textContent, '');
});
test('invalid: {shake:false}면 포커스는 하되 흔들지 않는다(서버 409), 기본은 흔든다', function () {
  const D = freshDlg(), win = mkWin(false), doc = mkDoc(win), a = mkEl(doc, 'input'), b = mkEl(doc, 'input');
  a.id = 'a'; b.id = 'b'; a.parentNode = {}; b.parentNode = {};
  D.invalid(a, '이미 등록', { focus: true, shake: false }); win.flushRaf();
  assert.strictEqual(a.focused, 1); assert.ok(!a.classList.contains('is-shake')); assert.strictEqual(a.getAttribute('aria-invalid'), 'true');
  assert.strictEqual(win.timers.length, 0, '흔들기 타이머도 없다');
  D.invalid(b, '문장', { focus: true }); win.flushRaf();
  assert.ok(b.classList.contains('is-shake'));
});
test('shakeTarget: 시·분(.tsel)·날짜 줄(.evs-dline)은 묶음이 아니라 칸 하나를 흔든다(F3, 오류 줄이 틀 안에 있다)', function () {
  const dlgSrc = read('js/dlg.js'), m = /const SHAKE_GROUP = '([^']*)'/.exec(dlgSrc);
  assert.ok(m && m[1].indexOf('.tsel') < 0 && m[1].indexOf('.evs-dline') < 0);
  assert.ok(m[1].indexOf('.evs-depts') >= 0 && m[1].indexOf('radiogroup') >= 0 && m[1].indexOf('fieldset.ie-radio') >= 0);
});
test('index.html: 로그인 비밀번호 describedby, .login-msg 14px, 흔들기 CSS(키프레임 하나씩·감소 설정·.ad-toolbar 칸 오류, 사용자 폼은 팝업으로 옮겨 .ad-form 없음)', function () {
  assert.ok(/id="login-pw"[^>]*aria-describedby="login-msg"/.test(HTML));
  assert.ok(/\.login-msg \{[^}]*font-size:14px/.test(HTML) && !/\.login-msg \{[^}]*font-size:13px/.test(HTML));
  assert.strictEqual((HTML.match(/@keyframes ferrShake/g) || []).length, 1);
  assert.strictEqual((HTML.match(/@keyframes ferrTint/g) || []).length, 1);
  assert.ok(/\.is-shake \{ animation:ferrShake 320ms cubic-bezier\(\.36,\.07,\.19,\.97\) 1; \}/.test(HTML));
  assert.ok(/@media \(prefers-reduced-motion:reduce\) \{ \.is-shake \{ animation:ferrTint 600ms steps\(1, end\) 1; \} \}/.test(HTML));
  assert.ok(/\.ad-toolbar \[aria-invalid="true"\] \{[^}]*var\(--red\)/.test(HTML) && HTML.indexOf('.ad-form') < 0);
  assert.ok(!/@keyframes (skSweep|sk-)[^{]*\{[^}]*ferr/.test(HTML));
});
test('연결: dlg.js 가 dlg.shake·flag·dateState 를 내고, 화면은 dlg 를 거쳐 흔든다', function () {
  const D = freshDlg();
  ['shake', 'shakeTarget', 'flag', 'unflag', 'dateState', 'dateBadMsg'].forEach(function (k) { assert.strictEqual(typeof D[k], 'function', k); });
  assert.ok(/focusField\(ov, Object\.keys\(v\.errors\)\[0\], firstN, true\)/.test(read('js/eventsched.js')));
  assert.ok(/dateState\(inp\) === 'bad'/.test(read('js/kbboard.js')));
  assert.ok(/root\.dlg\.flag\(el\(FIELD_ID\[c\.field\]\)/.test(read('js/deputy.js')));
  assert.ok(/root\.dlg\.invalid\(el\(IDS\[c\.field\]\), c\.msg, \{ focus: i === 0 \}\)/.test(read('js/admin.js')));
  assert.ok(/root\.dlg\.flag\(f, \{ focus: true \}\)/.test(read('js/board.js')) && !/by: 'bd-editerr'/.test(read('js/board.js')), 'F2: [고치러 가기] 도착 칸에 칸 표시도 붙인다(띠 문장은 건드리지 않는다)');
  assert.ok(/shake: false/.test(read('js/app.js')), 'F4: 기관 추가 409는 흔들지 않는다');
});
