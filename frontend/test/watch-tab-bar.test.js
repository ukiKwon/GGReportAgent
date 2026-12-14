'use strict';
// 입찰 현황판 '내 관심 기관' 탭 단추 정리(사용자 12-06, design-reviewer 2026-12-05_2322_aabdad53 6-5).
// 위쪽 큰 단추 = 지금 탭에 넣기, 하단 띠 = 고른 줄 처리. 줄 안 단추·동작 칸 없음. 화면 실동작(포커스·확인 창)은 qa 실측.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const tc = require('../js/tchange.js');
const kbb = require('../js/kbboard.js');
const ROOT = path.join(__dirname, '..');
// kbboard.js·index.html 은 줄 끝이 CRLF 다 — fnSrc 가 '\n  }\n' 로 함수 끝을 찾고 줄 끝 주석을 정규식($)으로 떼므로 LF 로 맞춘다
const K = fs.readFileSync(path.join(ROOT, 'js/kbboard.js'), 'utf8').replace(/\r\n/g, '\n');
const HTML = fs.readFileSync(path.join(ROOT, 'index.html'), 'utf8').replace(/\r\n/g, '\n');

function sel(list) { const s = tc.newSel(); list.forEach(function (e) { tc.pick(s, e); }); return s; }
const W = function (id, o) { return Object.assign({ id: id, name: id + '기관', regionName: '경남', kind: 'WATCH', targetNo: 1, revNo: 1, year: 0, moveYear: 0, pend: false }, o || {}); };
const G = function (id) { return { id: id, name: id + '구청', regionName: '서울', kind: 'GOAL', targetNo: 2, revNo: 1, year: 2026, moveYear: 0, pend: false }; };

test('관심 탭 띠 판정은 지금 탭(관심) 줄만 본다 — 목표 줄이 섞여 있어도 개수·켜짐에 들어가지 않는다', function () {
  const s = sel([G('G1'), W('A', { moveYear: 2027 }), W('B')]);
  const tog = tc.toGoalBulkState(s, { hasMode: true, y0: 2026 }), unw = tc.unwatchBulkState(s);
  assert.deepStrictEqual([tog.on, tog.send.length, tog.skip.length], [true, 1, 1]);
  assert.deepStrictEqual([unw.on, unw.send.length, unw.skip.length], [true, 2, 0]);
});

test('띠 note: 옮길 시기 아닌 줄 수와 이유 문장(올해~올해+2년)', function () {
  assert.strictEqual(tc.TOGOAL_NOTE(1, 2026), '고른 1곳은 목표로 옮길 수 없습니다. 다음 협약 종료가 2026~2028년인 기관만 [목표 기관으로]를 쓸 수 있습니다.');
  assert.strictEqual(tc.TOGOAL_NONE(2027), '고른 관심 기관은 지금 목표로 옮길 수 없습니다. 다음 협약 종료가 2027~2029년인 기관만 옮길 수 있습니다.');
});

test('배선: 탭별 띠 단추 hidden — 관심 탭은 목표 기관으로·관심 기관에서 제외만, 목표 탭은 기존 셋만', function () {
  assert.ok(K.indexOf("['hb-seledit', 'hb-seltow', 'hb-seldel'].forEach(function (id) { const b = $(id); if (b) b.hidden = wt; });") > 0);
  assert.ok(K.indexOf("['hb-seltog', 'hb-selunw'].forEach(function (id) { const b = $(id); if (b) b.hidden = !wt; });") > 0);
  assert.ok(K.indexOf('function unwNow() { return tc.unwatchBulkState(gs.sel); }') > 0);
  // 관심 탭 note: 구분 대기 알림은 [수정하기]가 없어 관심 탭에서는 뺀다. 옮길 시기 아님 문장은 띠에 미리 띄우지 않고 여는 창에 싣는다(12-11)
  assert.ok(K.indexOf('const dn = wt ? 0 : tc.draftCount(gs.draft, gs.sel);') > 0 && K.indexOf('if (wt && !note) { const tg = togNow()') < 0);
  assert.ok(K.indexOf('const note = s.skip.length ? tc.TOGOAL_NOTE(s.skip.length, sp.y0, sp.y1, s.skip.length + s.send.length)') > 0);
});

// ── 소스에서 함수를 떼어 가짜 값으로 실행하는 도우미(IIFE 안 함수라 소스에서 자른다) ──────────
function fnSrc(name) {
  const a = K.indexOf('  function ' + name + '(');
  assert.ok(a >= 0, name + ' 없음');
  const eol = K.indexOf('\n', a), first = K.slice(a, eol).replace(/\s*\/\/.*$/, '').trimEnd();
  if (first.slice(-1) !== '{') return K.slice(a, eol);   // 한 줄 함수
  return K.slice(a, K.indexOf('\n  }\n', a) + 4);
}
function fake(id) {
  return { id: id, hidden: null, title: '', textContent: '', attrs: {}, setAttribute: function (k, v) { this.attrs[k] = v; }, removeAttribute: function (k) { delete this.attrs[k]; } };
}

test('연도 범위 문구: 옮길 시기 문장은 연도 목록의 최소~최대를 쓴다(y1이 없으면 y0+2)', function () {
  assert.strictEqual(tc.TOGOAL_NOTE(1, 2026, 2027), '고른 1곳은 목표로 옮길 수 없습니다. 다음 협약 종료가 2026~2027년인 기관만 [목표 기관으로]를 쓸 수 있습니다.');
  assert.strictEqual(tc.TOGOAL_NONE(2026, 2029), '고른 관심 기관은 지금 목표로 옮길 수 없습니다. 다음 협약 종료가 2026~2029년인 기관만 옮길 수 있습니다.');
  const none = tc.toGoalBulkState(sel([W('B')]), { hasMode: true, y0: 2026, y1: 2027 });
  assert.strictEqual(none.on, false);
  assert.ok(none.why.indexOf('2026~2027년') > 0);
  const f = new Function('gs', 'tc', 'U', 'goalMode', fnSrc('selYears') + '\n' + fnSrc('yearSpan') + '\n' + fnSrc('togNow') + '\nreturn { span: yearSpan, tog: togNow };');
  const U = { todayDate: function () { return new Date(2026, 5, 1); } };
  const g1 = { sel: sel([W('B')]), data: { selectable_years: [2026, 2027] } };
  const r1 = f(g1, tc, U, function () { return 'APPROVAL'; });
  assert.deepStrictEqual(r1.span(), { y0: 2026, y1: 2027 });
  assert.ok(r1.tog().why.indexOf('2026~2027년') > 0);
  const r2 = f({ sel: tc.newSel(), data: null }, tc, U, function () { return 'APPROVAL'; });
  assert.deepStrictEqual(r2.span(), { y0: 2026, y1: 2028 });   // 서버 목록이 없으면 올해~올해+2
});

test('paintBulk: 탭별 띠 단추 hidden — 관심 탭은 목표 기관으로·제외만, 목표 탭은 수정하기·관심 기관으로·목표 기관에서 제외만', function () {
  const ids = ['hb-seledit', 'hb-seltow', 'hb-seldel', 'hb-seltog', 'hb-selunw'], els = {};
  ids.forEach(function (i) { els[i] = fake(i); els[i + '-why'] = fake(i + '-why'); });
  const on = function () { return { on: true, why: '' }; }, off = function () { return { on: false, why: '이유 문장' }; };
  const run = function (tab, togState) {
    const f = new Function('gs', '$', 'togNow', 'unwNow', 'editNow', 'towNow', 'delNow', fnSrc('paintBulk') + '\nreturn paintBulk;');
    f({ tab: tab }, function (id) { return els[id] || null; }, togState, on, on, on, on)();
  };
  run('watch', off);
  assert.deepStrictEqual(['hb-seledit', 'hb-seltow', 'hb-seldel'].map(function (i) { return els[i].hidden; }), [true, true, true]);
  assert.deepStrictEqual(['hb-seltog', 'hb-selunw'].map(function (i) { return els[i].hidden; }), [false, false]);
  assert.strictEqual(els['hb-seltog'].attrs['aria-disabled'], 'true');   // 꺼짐: 이유는 title·sr 문장
  assert.strictEqual(els['hb-seltog'].title, '이유 문장');
  assert.strictEqual(els['hb-seltog-why'].textContent, '이유 문장');
  assert.strictEqual(els['hb-selunw'].attrs['aria-disabled'], 'false');
  run('goal', on);
  assert.deepStrictEqual(['hb-seledit', 'hb-seltow', 'hb-seldel'].map(function (i) { return els[i].hidden; }), [false, false, false]);
  assert.deepStrictEqual(['hb-seltog', 'hb-selunw'].map(function (i) { return els[i].hidden; }), [true, true]);
});

test('renderTop: 위쪽 큰 단추 글자 — 관심 탭이면 [관심 기관 추가], 목표 탭·옛 서버(관심 없음)면 [목표 기관 추가]', function () {
  const add = fake('hb-add');
  const run = function (gs) {
    const f = new Function('gs', '$', fnSrc('noWatchNow') + '\n' + fnSrc('watchTabNow') + '\n' + fnSrc('renderTop') + '\nreturn renderTop;');
    f(gs, function (id) { return id === 'hb-add' ? add : null; })();
  };
  run({ tab: 'watch', st: 'ok', data: { can_edit: true, watch_items: [] } });
  assert.strictEqual(add.textContent, '관심 기관 추가'); assert.strictEqual(add.hidden, false);
  run({ tab: 'goal', st: 'ok', data: { can_edit: true, watch_items: [] } });
  assert.strictEqual(add.textContent, '목표 기관 추가');
  run({ tab: 'watch', st: 'ok', data: { can_edit: true } });   // watch_items가 배열이 아니다 = 옛 서버
  assert.strictEqual(add.textContent, '목표 기관 추가');
  run({ tab: 'watch', st: 'ok', data: { can_edit: false, watch_items: [] } });
  assert.strictEqual(add.hidden, true);
});

test('watchRowHtml: 5셀(기관 th + td 4), 옮길 수 있음은 둘째 줄 표시 하나(2년 안 없음), 아니면 sr 문장', function () {
  const base = { id: 'I1', key: 'k', fkey: 'id:I1', name: '가나', regionName: '경남', kind: 'WATCH', targetNo: 1, revNo: 1, tagCd: 'NEW', tagName: '신규유치 도전', memo: '', nextDate: '', next: {}, movable: 0, canCancel: false, rec: null, bank: { name: '', unknown: true } };
  const yes = kbb.watchRowHtml(Object.assign({}, base, { movable: 2027, nextDate: '2027-06-30', next: { src: 'contract' } }), { canEdit: true });
  assert.strictEqual((yes.match(/<td/g) || []).length, 4);
  assert.strictEqual((yes.match(/<th scope="row"/g) || []).length, 1);
  assert.strictEqual((yes.match(/목표로 옮길 수 있음/g) || []).length, 1);
  assert.ok(yes.indexOf('hb-q hb-mv') > 0 && yes.indexOf('2년 안') < 0);
  const no = kbb.watchRowHtml(Object.assign({}, base, { movable: 0 }), { canEdit: true });
  assert.ok(no.indexOf('<span class="sr-only">. 목표로 옮길 시기 아님</span>') > 0 && no.indexOf('목표로 옮길 수 있음') < 0);
  const withCk = kbb.watchRowHtml(Object.assign({}, base, { movable: 0 }), { canEdit: true, selCol: true });
  assert.strictEqual((withCk.match(/<td/g) || []).length, 5);   // 고르기 칸 +1
  assert.ok(HTML.indexOf('.hb-tt .hb-q.hb-mv { display:block; margin-left:0; line-height:1.3; }') > 0);
});

test('빈 상태 문장: 문구 한 줄 + 단추 하나만(사용자 12-14 A안), 설명 줄 없음', function () {
  const h = kbb.watchEmptyHtml({ canEdit: true, canNotice: true });
  assert.ok(h.indexOf('대시보드에서 넣습니다') < 0 && h.indexOf('id="hb-watch-notice"') < 0 && h.indexOf('id="hb-watch-add2"') > 0, '둘 다 가능하면 편집 우선');
  assert.ok(h.indexOf('줄을 골라') < 0 && h.indexOf('[목표 기관으로]') < 0);
  assert.ok(kbb.watchEmptyHtml({ canEdit: true, canNotice: false }).indexOf('hb-watch-notice') < 0);
  assert.ok(kbb.watchEmptyHtml({ canEdit: false, canNotice: true }).indexOf('id="hb-watch-notice"') > 0);
  assert.ok(kbb.watchEmptyHtml({ canEdit: false, canNotice: false }).indexOf('<button') < 0);
  assert.ok(/case 'hb-to-notice': case 'hb-watch-notice': openNotice\(''\)/.test(K));
});

// openChange를 떼어 실행: tc.dialogHtml만 가짜로 바꿔 항목 묶음(m.items)을 붙잡는다
function runOpenChange(selList, o, dataOver) {
  const s = sel(selList), seen = { items: null, say: [], hints: [], chd: null };
  const fakeTc = Object.assign({}, tc, { dialogHtml: function (m) { seen.items = m.items; return '<div id="ov"></div>'; } });
  const ovEl = { addEventListener: function () {}, id: 'ov' };
  const dn = { appendChild: function (p) { seen.hints.push(p.textContent); } };
  const doc = {
    body: { appendChild: function () {}, contains: function () { return false; } },
    createElement: function (tag) { return { tag: tag, className: '', id: '', textContent: '', set innerHTML(v) { this.firstChild = ovEl; }, querySelector: function () { return dn; } }; } };
  const rootStub = { dlg: { open: function () {}, requestClose: function () {}, close: function () {} } };
  const f = new Function('gs', 'tc', 'root', 'document', 'canEditNow', 'goalMode', 'closeMenu', 'modeAvail', 'say', 'syncPickDom', 'paintSel', 'chCtx', 'roleNow', 'dlgFallback', 'chClosed', 'chd', 'trm', 'pnd', 'mmd', 'dlg',
    fnSrc('openChange') + '\nreturn openChange;');
  const gs = { sel: s, data: Object.assign({}, dataOver || {}), draft: {} };
  f(gs, fakeTc, rootStub, doc, function () { return true; }, function () { return 'APPROVAL'; }, function () {}, function () { return {}; },
    function (m, e) { seen.say.push([m, !!e]); }, function () {}, function () {}, function () { return {}; }, function () { return ''; }, null, function () {}, null, null, null, null, null)(o);
  seen.sel = s;
  return seen;
}

test('openChange only: 지정한 줄만 항목으로 담는다(다른 탭에서 고른 목표 줄은 섞이지 않는다)', function () {
  const r = runOpenChange([G('G1'), W('A', { moveYear: 2027 })], { rows: [], op: 'TO_GOAL', yearByRow: true, only: ['A'] });
  assert.deepStrictEqual(r.items.map(function (x) { return x.id; }), ['A']);
  assert.strictEqual(r.items[0].op, 'TO_GOAL'); assert.strictEqual(r.items[0].year, 2027);
  assert.deepStrictEqual(r.hints, []);
});

test('openChange(only 없음, qa 12-06 P2-1 회귀): 옮길 시기 아닌 관심 줄은 항목에서 빠지고 안내가 한 줄 붙는다 — 옮길 수 있는 관심 줄·목표 줄은 그대로', function () {
  const add = { id: 'N1', name: '새기관', regionName: '서울', year: 2026, tag: 'NEW', tagName: '신규', memo: '' };
  const r = runOpenChange([G('G1'), W('B', { moveYear: 0 }), W('A', { moveYear: 2027 })], { add: add });
  const ids = r.items.map(function (x) { return x.id; });
  assert.ok(ids.indexOf('B') < 0, '옮길 시기 아닌 관심 줄이 항목에 들어갔다');
  assert.deepStrictEqual(ids, ['G1', 'A', 'N1']);
  assert.deepStrictEqual(r.hints, ['옮길 시기 아닌 관심 기관 1곳은 담지 않았습니다.']);
  assert.ok(r.sel.ids.indexOf('B') >= 0);   // 선택 자체는 남는다(그 줄을 빼는 것은 사용자 몫)
  // 빠진 줄이 없으면 안내도 없다
  assert.deepStrictEqual(runOpenChange([G('G1')], { add: add }).hints, []);
  // 담을 줄이 하나도 없고 추가 항목도 없으면 창을 열지 않고 상태 줄에 알린다
  const none = runOpenChange([W('B', { moveYear: 0 })], {});
  assert.strictEqual(none.items, null);
  assert.deepStrictEqual(none.say, [['옮길 시기 아닌 관심 기관 1곳은 담지 않았습니다.', true]]);
});

test('finishChange(only 창): 담았던 줄만 선택에서 빼고 다른 선택은 남긴다', function () {
  const s = sel([G('G1'), W('A', { moveYear: 2027 })]);
  const fakeTc = Object.assign({}, tc, { resultOf: function () { return { text: '반영', mode: 'DIRECT' }; } });
  const f = new Function('gs', 'tc', 'dropDraftChips', 'root', 'say', 'loadGoals', '$', fnSrc('finishChange') + '\nreturn finishChange;');
  const gs = { sel: s, selMsg: 'x', selNote: 'y' };
  f(gs, fakeTc, function () {}, {}, function () {}, function () {}, function () { return null; })({ items: [{ id: 'A' }], only: true, gone: true }, {});
  assert.deepStrictEqual(gs.sel.ids, ['G1']);
  const s2 = sel([G('G1'), W('A', { moveYear: 2027 })]), gs2 = { sel: s2 };
  f(gs2, fakeTc, function () {}, {}, function () {}, function () {}, function () { return null; })({ items: [{ id: 'A' }], only: false, gone: true }, {});
  assert.deepStrictEqual(gs2.sel.ids, []);   // only가 아니면 예전처럼 전부 비운다
});

// doUnwatchMany를 떼어 실행: 서버 응답을 가짜로
function runUnwatch(sels, list, codes, loadFails) {
  const s = sel(sels), log = { say: [], loads: 0, busy: [] };
  const fakeKbb = Object.assign({}, kbb, { unwatch: function (id) { log.busy.push(gs.unwBusy); return Promise.resolve(codes[id]); } });
  const gs = { sel: s, wrows: [], unwBusy: false };
  const f = new Function('gs', 'kbb', 'tc', 'say', 'host', 'syncPickDom', 'paintSel', 'loadGoals', fnSrc('doUnwatchMany') + '\nreturn doUnwatchMany;');
  const p = f(gs, fakeKbb, tc, function (m, e) { log.say.push([m, !!e]); }, true, function () {}, function () {}, function () { log.loads += 1; return Promise.resolve(loadFails ? { status: 'error' } : { status: 'ok' }); })(list);   // 다시 읽기 실패여도 선택 정리는 그 전에 끝나 있어야 한다(목록·reconcile은 가짜라 선택을 건드리지 않는다)
  log.busyAfterStart = gs.unwBusy; log.gs = gs;
  return p.then(function () { return log; });
}

test('doUnwatchMany: 시작 문구·끝나면 unwBusy 해제·성공한 줄은 바로 선택에서 빠진다(목록 다시 읽기 실패와 무관)', function () {
  const A = W('A'), B = W('B');
  return runUnwatch([A, B, G('G1')], [A, B], { A: { status: 200, body: { changed: true } }, B: { status: 500, body: null } }, true).then(function (log) {
    assert.deepStrictEqual(log.say[0], ['관심 기관 2곳을 제외하는 중…', false]);
    assert.strictEqual(log.busyAfterStart, true);
    assert.strictEqual(log.gs.unwBusy, false);
    assert.deepStrictEqual(log.gs.sel.ids, ['B', 'G1']);   // 성공한 A만 빠졌다, 실패한 B·다른 탭 선택 G1은 남는다
    const msg = log.say[1];
    assert.strictEqual(msg[1], true);
    assert.ok(msg[0].indexOf('관심 기관 2곳 중 1곳 제외, 남은 곳: B기관') === 0, msg[0]);
    assert.strictEqual(log.loads, 1);
  });
});

test('doUnwatchMany: 전부 성공이면 알림 한 문장, 이미 제외된 곳(nochange)은 따로 밝힌다, 전부 실패하면 못 했다고 알린다', function () {
  const A = W('A'), B = W('B');
  return runUnwatch([A, B], [A, B], { A: { status: 200, body: { changed: true } }, B: { status: 200, body: { changed: true } } }).then(function (log) {
    assert.deepStrictEqual(log.say[1], ['관심 기관 2곳을 제외했습니다.', false]);
    assert.deepStrictEqual(log.gs.sel.ids, []);
    return runUnwatch([A, B], [A, B], { A: { status: 200, body: { changed: true } }, B: { status: 200, body: { changed: false } } });
  }).then(function (log) {
    assert.deepStrictEqual(log.say[1], ['관심 기관 2곳을 제외했습니다. (이미 제외된 1곳 포함)', false]);
    return runUnwatch([A, B], [A, B], { A: { status: 500, body: null }, B: { status: 500, body: null } });
  }).then(function (log) {
    assert.ok(log.say[1][0].indexOf('관심 기관 2곳을 제외하지 못했습니다.') === 0 && log.say[1][1] === true);
    assert.deepStrictEqual(log.gs.sel.ids, ['A', 'B']);
    assert.strictEqual(log.gs.unwBusy, false);
  });
});

test('배선: [목표 기관으로] — 꺼짐이면 이유만, 1곳은 기존 흐름, 여러 곳은 openChange only(다른 탭 선택은 건드리지 않음)', function () {
  const a = K.indexOf('function togClick(btn) {'), b = K.indexOf('function unwClick(btn) {');
  assert.ok(a > 0 && b > a);
  const f = K.slice(a, b);
  assert.ok(f.indexOf("if (!s.on) { flash(s.why, '', 'info'); return; }") > 0);
  assert.ok(f.indexOf('rows.length === 1') > 0 && f.indexOf("openChange({ rows: rows, op: 'TO_GOAL', yearByRow: true, opener: btn, only: only, note: note });") > 0);
  // openChange: only에 든 줄만 항목, 성공하면 그 줄만 선택에서 뺀다
  assert.ok(K.indexOf('const useIds = o.only ? gs.sel.ids.filter(function (id) { return o.only.indexOf(id) >= 0; })') > 0 && K.indexOf('const items = useIds.map(') > 0);
  assert.ok(K.indexOf("if (e.kind === 'WATCH' && !(Number(e.moveYear) > 0)) { dropped += 1; return false; }") > 0);   // only 없는 경로: 옮길 시기 아닌 관심 줄은 뺀다
  assert.ok(K.indexOf("if (d.only) ids.forEach(function (id) { tc.unpick(gs.sel, id); }); else tc.clearSel(gs.sel);") > 0);
  assert.ok(K.indexOf('only: !!o.only || dropped > 0 };') > 0);   // 빠진 줄이 있으면 담았던 줄만 뺀다
});

test('배선: [관심 기관에서 제외] — 1곳은 기존 빼기 창, 여러 곳은 확인 창 뒤 차례로 제외·일부 실패는 남은 곳을 알린다', function () {
  const a = K.indexOf('function unwClick(btn) {'), b = K.indexOf('function blockedOf(s) {');
  const f = K.slice(a, b);
  assert.ok(f.indexOf('if (s.send.length === 1) { openCancel(watchRowOfEntry(s.send[0]), btn); return; }') > 0);
  assert.ok(f.indexOf("title: '관심 기관에서 제외 — ' + n + '곳'") > 0 && f.indexOf("go: n + '곳 제외'") > 0 && f.indexOf('danger: true') > 0);
  assert.ok(f.indexOf('kbb.unwatch(e.id)') > 0);   // 문구·선택 정리·unwBusy는 아래 doUnwatchMany 동작 시험이 본다
  assert.ok(f.indexOf('gs.unwBusy = true') > 0 && f.indexOf('gs.unwBusy = false') > 0 && f.indexOf('loadGoals();') > 0);   // 끝나면 목록을 다시 읽는다
});

test('머리 단추: 같은 노드(#hb-add)의 글자·동작이 탭 따라 — 관심 탭은 [관심 기관 추가], SKELETON은 그대로', function () {
  assert.ok(K.indexOf("const lab = watchTabNow() ? '관심 기관 추가' : '목표 기관 추가';") > 0 && K.indexOf('if (add.textContent !== lab) add.textContent = lab;') > 0);
  assert.ok(K.indexOf("case 'hb-add': openAdd(watchTabNow() ? { id: '', kind: 'WATCH', opener: btn } : null); break;") > 0);
  assert.ok(K.indexOf('<button type="button" id="hb-add" hidden>목표 기관 추가</button>') > 0);
  assert.ok(K.indexOf("function watchTabNow() { return gs.tab === 'watch' && !noWatchNow(); }") > 0);
});

test('관심 탭 도구 줄에는 [관심 기관 추가]가 없고(#hb-watch-add), 빈 상태 단추 #hb-watch-add2는 남는다', function () {
  assert.ok(K.indexOf('id="hb-watch-add"') < 0 && K.indexOf('id="hb-watch-add2"') > 0);
});

test('제안 사전준비: 관심 탭에서도 숨기지 않는다(prepState에 탭별 hidden 없음) — 줄 세기는 탭별 동작 시험(hb-prep-1125)', function () {
  const a = K.indexOf('  function prepState() {'), b = K.indexOf('  function paintPrep() {');
  const f = K.slice(a, b);
  assert.ok(f.indexOf("gs.tab === 'watch') return { hidden: true }") < 0);
});

// ── 꺼진 단추를 누르면 안내 창(사용자 12-06) ──────────
test('tc.blockNotice: 옮길·뺄 줄이 하나도 없어 꺼진 경우만 창 문구, 그 밖의 꺼짐은 null', function () {
  const c = { y0: 2026, y1: 2028, hasMode: true };
  const none = tc.blockNotice('tog', tc.toGoalBulkState(sel([W('A'), W('B')]), c), c);
  assert.deepStrictEqual(none, { title: '목표로 옮길 수 없습니다', text: '고른 2곳은 목표로 옮길 수 없습니다. 다음 협약 종료가 2026~2028년인 기관만 [목표 기관으로]를 쓸 수 있습니다.' });
  assert.strictEqual(tc.blockNotice('tog', tc.toGoalBulkState(sel([W('A', { moveYear: 2027 }), W('B')]), c), c), null);   // 일부만 못 옮김 = 켜짐 → 창 아님
  assert.strictEqual(tc.blockNotice('tog', tc.toGoalBulkState(tc.newSel(), c), c), null);   // 고른 줄 없음 → 상태 줄
  assert.strictEqual(tc.blockNotice('tog', tc.toGoalBulkState(sel([W('A')]), { hasMode: false, y0: 2026 }), { hasMode: false }), null);   // 결재 못 올림 → 상태 줄
  const un = tc.blockNotice('unw', tc.unwatchBulkState(sel([W('A', { pend: true })])), {});
  assert.strictEqual(un.text, tc.UNW_NONE);
  assert.strictEqual(tc.blockNotice('unw', tc.unwatchBulkState(sel([W('A')])), {}), null);
});

function clickEnv(makeSel, opts) {
  opts = opts || {};
  const calls = { confirm: [], flash: [], focus: 0, opened: [] };
  const cancelBtn = { style: {} }, ov = { dlgState: { cancel: cancelBtn } };
  let resolve; const p = new Promise(function (r) { resolve = r; });
  const root = { dlg: { confirm: function (o) { calls.confirm.push(o); calls.cancelHiddenAtOpen = cancelBtn.style.display; return p; } } };
  const doc = { getElementById: function (id) { return id === 'dlg-confirm' ? ov : null; }, body: { contains: function () { return true; } } };
  const btn = { focus: function () { calls.focus += 1; } };
  const f = new Function('chd', 'trm', 'pnd', 'mmd', 'dlg', 'tc', 'gs', 'U', 'root', 'document', 'goalMode', 'flash', 'openMove', 'openChange', 'isApproval', 'openCancel', 'canEditNow', 'doUnwatchMany', 'moveChange',
    fnSrc('watchRowOfEntry') + '\n' + fnSrc('selYears') + '\n' + fnSrc('yearSpan') + '\n' + fnSrc('togNow') + '\n' + fnSrc('unwNow') + '\n' + fnSrc('blockNotice') + '\n' + fnSrc('togClick') + '\n' + fnSrc('unwClick') + '\nreturn { tog: togClick, unw: unwClick };');
  const U = { todayDate: function () { return new Date(2026, 5, 1); } };
  const r = f(false, false, false, false, null, tc, { sel: makeSel(), data: null }, U, root, doc, function () { return 'APPROVAL'; },
    function (t, why) { calls.flash.push(t); }, function () { calls.opened.push('move'); }, function () { calls.opened.push('change'); }, function () { return true; }, function () { calls.opened.push('cancel'); }, function () { return true; }, function () { calls.opened.push('unwatchMany'); }, function () { return {}; });
  return { calls: calls, btn: btn, cancelBtn: cancelBtn, resolve: resolve, p: p, r: r };
}

test('꺼진 [목표 기관으로]를 누르면 안내 창: 제목·문구·[확인] 하나, 상태 줄은 생략, 닫으면 그 단추로 포커스', function () {
  const e = clickEnv(function () { return sel([W('A'), W('B')]); });
  e.r.tog(e.btn);
  assert.strictEqual(e.calls.confirm.length, 1);
  const o = e.calls.confirm[0];
  assert.strictEqual(o.title, '목표로 옮길 수 없습니다');
  assert.strictEqual(o.text, '고른 2곳은 목표로 옮길 수 없습니다. 다음 협약 종료가 2026~2028년인 기관만 [목표 기관으로]를 쓸 수 있습니다.');
  assert.strictEqual(o.go, '확인'); assert.strictEqual(o.focusGo, true); assert.strictEqual(o.cancel, '');
  assert.strictEqual(e.cancelBtn.style.display, 'none');   // [취소]는 숨김
  assert.deepStrictEqual(e.calls.flash, []);                 // 같은 문장을 상태 줄에 또 내지 않는다
  assert.deepStrictEqual(e.calls.opened, []);
  e.resolve(false);
  return e.p.then(function () { return Promise.resolve(); }).then(function () {
    assert.strictEqual(e.calls.focus, 1);                    // 닫으면 [목표 기관으로]로 돌아온다
    assert.strictEqual(e.cancelBtn.style.display, '');       // 다음 확인 창을 위해 [취소]를 되돌린다
  });
});

test('켜진 [목표 기관으로]·고른 줄 없음은 창이 아니다 — 기존 흐름·상태 줄', function () {
  const e = clickEnv(function () { return sel([W('A', { moveYear: 2027 })]); });
  e.r.tog(e.btn);
  assert.strictEqual(e.calls.confirm.length, 0);
  assert.strictEqual(e.calls.opened.length, 1);       // openChange(결재 모드) — 안내 창 아님
  const n = clickEnv(function () { return tc.newSel(); });
  n.r.tog(n.btn);
  assert.strictEqual(n.calls.confirm.length, 0);
  assert.deepStrictEqual(n.calls.flash, ['고른 관심 기관이 없습니다.']);
});

test('꺼진 [관심 기관에서 제외](고른 줄이 모두 결재 중)도 같은 창, 켜져 있으면 창이 아니다', function () {
  const e = clickEnv(function () { return sel([W('A', { pend: true })]); });
  e.r.unw(e.btn);
  assert.strictEqual(e.calls.confirm.length, 1);
  assert.strictEqual(e.calls.confirm[0].text, tc.UNW_NONE);
  assert.deepStrictEqual(e.calls.flash, []);
  const k = clickEnv(function () { return sel([W('A')]); });
  k.r.unw(k.btn);
  assert.strictEqual(k.calls.confirm.length, 0);
  assert.deepStrictEqual(k.calls.opened, ['cancel']);
});

test('CSS: 동작 칸·줄 단추 규칙 없음, 새 띠 단추 둘은 [목표 기관에서 제외]와 같은 보통 단추', function () {
  assert.ok(HTML.indexOf('.hb-wacts') < 0 && HTML.indexOf('col.c-act') < 0);
  assert.ok(HTML.indexOf('.hb-tt.wt tbody td:last-child { text-align:left; }') > 0);
  assert.ok(HTML.indexOf('.hb-selbar #hb-seltow, .hb-selbar #hb-seltog, .hb-selbar #hb-selunw {') > 0);
});
