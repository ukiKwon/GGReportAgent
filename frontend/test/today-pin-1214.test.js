'use strict';
// 시작화면 '오늘 할 일' 별(고정)·소제목 띠·그 자리 펼치기·급한 줄 깜빡임 (시안 A-2, 사용자 12-14).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const portal = require('../js/portal.js');
const ROOT = path.join(__dirname, '..');
function src(f) { return fs.readFileSync(path.join(ROOT, f), 'utf8'); }
const T = portal.T.today;
const P = src('js/portal.js'), HTML = src('index.html');

function it(o) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '강남구', step_cd: 'FIN_COMMITTEE', date: '2026-12-17', days: 3,
    date_source: 'OWN', date_ms: null, date_tbd: false, date_estimated: false, next_cd: 'DO_STEP', docs_ready: null, docs_required: null, pinned: false, pin_order: null }, o || {});
}
function many(n, o) { const a = []; for (let i = 0; i < n; i += 1) a.push(it(Object.assign({ bid_case_id: 'B' + i, institution_name: '기관' + i }, typeof o === 'function' ? o(i) : o))); return a; }
function pd(items, extra) {
  return Object.assign({ view_cd: 'MEMBER', total: items.length, items: items, pin_max: 3,
    pin_n: items.filter(function (x) { return x.pinned === true; }).length }, extra || {});
}

test('별 기능 판정: 루트 pin_max 가 양의 숫자일 때만', function () {
  assert.strictEqual(portal.todayPinOn({ pin_max: 3 }), true);
  assert.strictEqual(portal.todayPinOn({ pin_max: '3' }), true);
  [null, {}, { pin_max: null }, { pin_max: 0 }, { pin_max: '' }, { pin_max: 'x' }].forEach(function (d) { assert.strictEqual(portal.todayPinOn(d), false, JSON.stringify(d)); });
});

test('펼치기: 접힘 5줄·extra, 펼침은 받은 줄 모두, 50건 밖은 more', function () {
  const d = pd(many(12));
  const a = portal.todayList(d, '', false);
  assert.strictEqual(a.rows.length, 5); assert.strictEqual(a.extra, 7); assert.strictEqual(a.more, 7); assert.strictEqual(a.open, false);
  const b = portal.todayList(d, '', true);
  assert.strictEqual(b.rows.length, 12); assert.strictEqual(b.extra, 7); assert.strictEqual(b.more, 0); assert.strictEqual(b.open, true);
  const big = pd(many(50), { total: 60 });
  assert.strictEqual(portal.todayList(big, '', true).more, 10); assert.strictEqual(portal.todayList(big, '', true).extra, 45);
  assert.strictEqual(portal.todayList(pd(many(5)), '', false).extra, 0);
  assert.strictEqual(portal.todayList(d, '').rows.length, 5, '세 번째 인자를 안 주면 접힘');
  const w = { view_cd: 'DESIGNER', total: 8, undated_n: 1, items: many(7).concat(many(1, { date: null, days: null })), pin_max: 3 };
  const wc = portal.todayList(w, '', false), wo = portal.todayList(w, '', true);
  assert.strictEqual(wc.rows.length, 5); assert.strictEqual(wc.group, 0); assert.strictEqual(wc.extra, 3);
  assert.strictEqual(wo.rows.length, 7); assert.strictEqual(wo.group, 1); assert.strictEqual(wo.more, 0);
  const lead = { view_cd: 'LEAD', team_resolved: true, total: 12, members: [{ key: 'a', name: '김', count: 7 }, { key: 'b', name: '박', count: 5 }],
    items: many(12, function (i) { return { member_keys: [i < 7 ? 'a' : 'b'] }; }), pin_max: 3 };
  assert.strictEqual(portal.todayList(lead, 'a', false).extra, 2); assert.strictEqual(portal.todayList(lead, 'a', true).rows.length, 7);
});

test('줄 마크업: 별 단추는 줄 단추의 형제, aria-pressed·이름, 고정이 있을 때만 띠', function () {
  const items = many(7, function (i) { return { pinned: i < 2, pin_order: i < 2 ? i + 1 : null }; });
  const h = portal.todayListHtml(pd(items), '', { year: 2026 });
  assert.ok(h.indexOf('<li class="pt-sub" role="presentation">고정 <b>2</b></li>') === 0, '맨 앞 고정 띠');
  const iRest = h.indexOf('<li class="pt-sub" role="presentation">할 일</li>');
  assert.ok(iRest > h.indexOf('data-pt-case="B1"') && iRest < h.indexOf('data-pt-case="B2"'), '고정 2줄 뒤, 일반 첫 줄 앞');
  assert.strictEqual((h.match(/class="pt-pin"/g) || []).length, 5);
  assert.ok(h.indexOf('<li class="has-pin is-pinned" style="--i:2"><button type="button" class="pt-pin" data-pt-pin="B0" aria-pressed="true" aria-label="기관0 고정 풀기" title="기관0 고정 풀기">') > 0);
  assert.ok(h.indexOf('data-pt-pin="B2" aria-pressed="false" aria-label="기관2 위로 고정" title="기관2 위로 고정"') > 0);
  assert.ok(h.indexOf('</button><button type="button" class="pt-trow" data-pt-case="B0">') > 0, '별 다음에 줄 단추');
  assert.strictEqual(h.indexOf('<button type="button" class="pt-pin"') < h.indexOf('class="pt-trow"'), true);
  const none = portal.todayListHtml(pd(many(7)), '', { year: 2026 });
  assert.ok(none.indexOf('pt-sub') < 0 && none.indexOf('class="pt-pin"') > 0);
  const full = portal.todayListHtml(pd(many(7, { pinned: true })), '', {});
  assert.ok(full.indexOf('고정 <b>5</b>') > 0 && full.indexOf('>할 일<') < 0);
  const old = portal.todayListHtml({ view_cd: 'MEMBER', total: 7, items: many(7) }, '', { year: 2026 });
  assert.ok(old.indexOf('pt-pin') < 0 && old.indexOf('has-pin') < 0 && old.indexOf('pt-sub') < 0 && old.indexOf('<li style="--i:2"><button type="button" class="pt-trow"') === 0);
  assert.strictEqual((old.match(/<li /g) || []).length, 5);
});

test('별 단추·줄의 사용자 입력은 이스케이프, 건 번호 없는 줄은 별 자리만 비운다', function () {
  const h = portal.todayListHtml(pd([it({ bid_case_id: 'B"<x>', institution_name: '<b>x</b>' })]), '', {});
  assert.ok(h.indexOf('<b>x</b>') < 0 && h.indexOf('B"<x>') < 0);
  const nb = portal.todayListHtml(pd([it({ bid_case_id: null })]), '', {});
  assert.ok(nb.indexOf('class="pt-pin"') < 0 && nb.indexOf('<span class="pt-pin-gap" aria-hidden="true"></span>') > 0);
  const w = portal.todayListHtml({ view_cd: 'DESIGNER', total: 3, undated_n: 2, items: [it({ pinned: false })], pin_max: 3 }, '', {});
  assert.ok(w.indexOf('class="pt-pin"') > 0 && w.indexOf('<li class="has-pin" style="--i:3"><span class="pt-pin-gap" aria-hidden="true"></span>') > 0);
});

test('디자이너·전산 줄: 날짜 이름이 없으면 빈 둘째 줄(.l2)을 그리지 않는다', function () {
  const h = portal.todayRowHtml(it({ state_name: '작성 중', date_ms: 'BOARD' }), { work: true });
  assert.ok(h.indexOf('class="l2"') < 0 && h.indexOf('class="stp">작성 중') > 0);
  assert.ok(portal.todayRowHtml(it({ state_name: '작성 중', date_ms: 'PT' }), { work: true }).indexOf('<span class="l2"><span class="say">제안발표</span></span>') > 0);
});

test('깜빡임: D-day~D-3 줄만, blink 가 켜진 그리기에서만', function () {
  [0, 1, 2, 3].forEach(function (n) { assert.strictEqual(portal.todayIsHot(it({ days: n })), true, 'D-' + n); });
  [-1, 4, null, '', undefined].forEach(function (n) { assert.strictEqual(portal.todayIsHot(it({ days: n })), false, String(n)); });
  assert.ok(portal.todayRowHtml(it({ days: 2 }), { blink: true }).indexOf('<li class="is-blink" style="--i:0">') === 0);
  assert.ok(portal.todayRowHtml(it({ days: 2 }), {}).indexOf('<li style="--i:0">') === 0, 'blink 없으면 클래스 없음');
  assert.ok(portal.todayRowHtml(it({ days: -2 }), { blink: true }).indexOf('is-blink') < 0);
  assert.ok(portal.todayRowHtml(it({ days: 2, pinned: true }), { blink: true, pin: true }).indexOf('<li class="has-pin is-pinned is-blink"') === 0);
  assert.ok(portal.todayRowHtml(it({ days: 0, state_name: '작성 중', date_ms: 'PT' }), { work: true, blink: true }).indexOf('is-blink') > 0);
  const h = portal.todayListHtml(pd(many(5, function (i) { return { days: i - 1 }; })), '', { blink: true });
  assert.strictEqual((h.match(/is-blink/g) || []).length, 4, 'D-1(지남) 빼고 D-day·1·2·3');
  assert.strictEqual((portal.todayListHtml(pd(many(5, function (i) { return { days: i }; })), '', {}).match(/is-blink/g) || []).length, 0);
});

test('바닥 띠: 펼치기 단추·접어 두기·링크는 오른쪽, 5건 이하면 단추 없음', function () {
  const link = '<button type="button" class="link-btn" data-pt-go="prep">제안 준비 현황 열기</button>';
  const c = portal.todayFootHtml(portal.todayList(pd(many(12)), '', false), link);
  assert.ok(c.indexOf('<button type="button" class="pt-tog" data-pt-tog="1" aria-expanded="false" aria-controls="pt-todo">') === 0);
  assert.ok(c.indexOf('나머지 <b>7</b>건 펼치기') > 0 && c.slice(-link.length) === link);
  const o = portal.todayFootHtml(portal.todayList(pd(many(12)), '', true), link);
  assert.ok(o.indexOf('aria-expanded="true"') > 0 && o.indexOf('접어 두기') > 0 && o.indexOf('나머지') < 0);
  assert.strictEqual(portal.todayFootHtml(portal.todayList(pd(many(3)), '', false), link), '');
  assert.strictEqual(portal.todayFootHtml({ extra: 0, more: 3, rows: [] }, '<button>x</button>'), '<span><b class="pt-dd">3</b>건 더</span><button>x</button>');
  assert.strictEqual(portal.todayFootHtml({ extra: 0, more: 0, rows: [] }, '<button>x</button>'), '');
});

test('펼친 목록 끝 안내: 50건 밖이 있을 때만', function () {
  const big = pd(many(50), { total: 60 });
  assert.ok(portal.todayListHtml(big, '', { open: true }).indexOf('<li class="pt-tnote">그 밖의 10건은 [제안 준비 현황]에서 보세요.</li>') > 0);
  assert.ok(portal.todayListHtml(big, '', {}).indexOf('pt-tnote') < 0, '접힘에는 없음');
  assert.ok(portal.todayListHtml(pd(many(12)), '', { open: true }).indexOf('pt-tnote') < 0);
  const w = { view_cd: 'IT', total: 60, undated_n: 0, items: many(50), pin_max: 3 };
  assert.ok(portal.todayListHtml(w, '', { open: true }).indexOf('그 밖의 10건은 [작업함]에서 보세요.') > 0);
});

test('문구 표: 별·띠·펼치기·한도 문구 — AI 낱말 없음', function () {
  assert.strictEqual(T.pinOn('도봉구'), '도봉구 위로 고정'); assert.strictEqual(T.pinOff('도봉구'), '도봉구 고정 풀기');
  assert.strictEqual(T.livePin('도봉구', 2), '도봉구 위로 고정함. 고정 2건'); assert.strictEqual(T.liveUnpin('도봉구'), '도봉구 고정 풀림');
  assert.strictEqual(T.pinFull(3), '고정은 3건까지입니다. 하나를 풀고 다시 누르세요.');
  assert.strictEqual(T.bandPin, '고정'); assert.strictEqual(T.bandRest, '할 일'); assert.strictEqual(T.fold, '접어 두기');
  assert.deepStrictEqual(T.unfold, ['나머지 ', '건 펼치기']);
  assert.ok(!/AI/.test(JSON.stringify(T)));
  ['별표', '즐겨찾기'].forEach(function (w) { assert.ok(JSON.stringify(T).indexOf(w) < 0, w + ' 금지'); });
});

test('pinRequest: PUT/DELETE /me/today-pins/{건 번호}, 헤더, 오류 detail 은 문자열일 때만', async function () {
  const calls = [], keep = portal.env.fetch;
  try {
    portal.env.fetch = function (u, init) { calls.push({ u: u, init: init }); return Promise.resolve({ ok: true, status: 200, json: function () { return Promise.resolve({ bid_case_id: 'B 1/x', pinned: true, pin_n: 1, pin_max: 3, pin_ids: ['B 1/x'] }); } }); };
    const x = await portal.pinRequest('PUT', 'B 1/x');
    assert.strictEqual(calls[0].u, '/me/today-pins/B%201%2Fx'); assert.strictEqual(calls[0].init.method, 'PUT');
    assert.strictEqual(calls[0].init.headers['X-Screen-Id'], 'home_portal');
    assert.strictEqual(x.status, 'ok'); assert.strictEqual(x.data.pin_n, 1);
    await portal.pinRequest('DELETE', 'B1'); assert.strictEqual(calls[1].init.method, 'DELETE');
    portal.env.fetch = function () { return Promise.resolve({ ok: false, status: 409, json: function () { return Promise.resolve({ detail: '고정은 3건까지입니다.' }); } }); };
    const y = await portal.pinRequest('PUT', 'B1');
    assert.strictEqual(y.status, 'error'); assert.strictEqual(y.code, 409); assert.strictEqual(y.detail, '고정은 3건까지입니다.');
    portal.env.fetch = function () { return Promise.resolve({ ok: false, status: 400, json: function () { return Promise.resolve({ detail: { errors: [1] } }); } }); };
    assert.strictEqual((await portal.pinRequest('PUT', 'B1')).detail, '');
    portal.env.fetch = function () { return Promise.resolve({ ok: false, status: 500, json: function () { return Promise.reject(new Error('x')); } }); };
    const z = await portal.pinRequest('PUT', 'B1'); assert.strictEqual(z.code, 500); assert.strictEqual(z.detail, '');
    portal.env.fetch = function () { return Promise.resolve({ ok: false, status: 403, json: function () { return Promise.resolve({}); } }); };
    assert.strictEqual((await portal.pinRequest('PUT', 'B1')).status, 'denied');
    portal.env.fetch = function () { return Promise.reject(new Error('net')); };
    const n = await portal.pinRequest('PUT', 'B1'); assert.strictEqual(n.status, 'error'); assert.strictEqual(n.code, 0);
  } finally { portal.env.fetch = keep; }
});

test('소스 규칙: 별·펼치기 연결, 서명, 깜빡임은 첫 그리기 한 번, 다시 읽기로 순서를 받는다', function () {
  assert.ok(/const pn = t\.closest\('\[data-pt-pin\]'\);\s*if \(pn && host\.contains\(pn\)\) \{ togglePin\(pn\); return; \}/.test(P));
  assert.ok(/const tg = t\.closest\('\[data-pt-tog\]'\);/.test(P));
  assert.ok(/'data-pt-open', 'data-pt-pin', 'data-pt-tog'\]/.test(P));
  assert.ok(/S\.chipMore \? 1 : 0, S\.tOpen \? 1 : 0, pinSig,/.test(P));
  assert.ok(/let blink = false;[^\n]*\n\s*if \(S\.enterNext\) \{[\s\S]*?S\.enterDone = true; blink = true;/.test(P));
  assert.strictEqual((P.match(/blink = true/g) || []).length, 1);
  assert.strictEqual((P.match(/blink: blink/g) || []).length, 1);
  assert.ok(/S\.chip = \(key && S\.chip !== key\) \? key : '';\s*S\.tOpen = false;/.test(P));
  const fn = P.slice(P.indexOf('function togglePin('), P.indexOf('function paintAll('));
  assert.ok(fn.indexOf('T.pinFull(max)') > 0 && /pinRequest\(on \? 'DELETE' : 'PUT', bid\)/.test(fn));
  assert.ok(/loadToday\('after_action'\)/.test(fn) && fn.indexOf('.sort(') < 0);
  assert.ok(/if \(!on && nz\(d\.pin_n, 0\) >= max\) \{ flash\(T\.pinFull\(max\)\); return; \}/.test(fn));
  const listFn = P.slice(P.indexOf('P.todayListHtml = function'), P.indexOf('P.todayChipsOn = function'));
  assert.ok(listFn.indexOf('.sort(') < 0);
});

test('qa 12-14: 안내는 패널 안 겹침 한 줄, 서버 409도 같은 문구, 5초·동작 때 지움, 펼치기 글자는 한 덩어리, 팝업 중 깜빡임 미룸', function () {
  const pane = portal.todayPaneHtml();
  assert.ok(pane.indexOf('id="pt-flash"') > pane.indexOf('pt-ph') && pane.indexOf('id="pt-flash"') < pane.indexOf('id="pt-hello"'), '패널 머리 아래');
  assert.ok(portal.skeletonHtml('영업팀').split('id="pt-flash"').length === 2, '안내 칸은 하나');
  assert.ok(/\.pt-flashw \{ position:relative; flex:none; height:0;/.test(HTML) && /\.pt-flashw #pt-flash \{ position:absolute;/.test(HTML));
  assert.ok(P.indexOf("else if (x.code === 409) { flash(T.pinFull(max));") > 0 && P.indexOf('x.detail || T.pinFull') < 0);
  assert.ok(/flashTimer = setTimeout\([^]*?, 5000\)/.test(P));
  assert.ok(P.indexOf("if (button !== 'after_action') flash('');") > 0 && P.indexOf("flash(''); S.tOpen = !S.tOpen;") > 0);
  const f = portal.todayFootHtml({ extra: 7, more: 0, open: false }, '');
  assert.ok(f.indexOf('<span>나머지 <b>7</b>건 펼치기</span>') > 0);
  assert.ok(/if \(popupOpen\(\)\) \{ blink = false; S\.blinkWait = true; \}/.test(P) && P.indexOf('function blinkWhenFree()') > 0);
});

test('CSS: 별 32×32·포커스, 띠, 깜빡임 1.6초×2회·감소 설정에서 끔, 펼치면 결재 240, 새 색·그림자 없음', function () {
  assert.ok(/\.pt-pin \{[^}]*width:32px;/.test(HTML));
  assert.ok(/\.pt-pin:focus-visible \{ outline:2px solid var\(--accent-color\); outline-offset:-2px; \}/.test(HTML));
  assert.ok(/\.pt-pin svg \{ width:14px; height:14px; \}/.test(HTML));
  assert.ok(/\.pt-pin\[aria-pressed="true"\] path \{ fill:currentColor; \}/.test(HTML));
  assert.ok(/\.pt-sub \{[^}]*height:28px;/.test(HTML));
  assert.ok(/\.pt-side \{ display:flex; flex-direction:column; gap:12px; min-height:0; overflow-y:auto; \}/.test(HTML));
  assert.ok(/\.pt-side\.is-todo-open \.pt-pane\.todo \{ flex:none; \}/.test(HTML) && /\.pt-side\.is-todo-open \.pt-pane\.wait \{ flex:none; height:240px; \}/.test(HTML));
  assert.ok(/\.pt-pane\.todo\.is-open \.pt-sc \{ flex:none; overflow:visible; \}/.test(HTML));
  const m = /\.pt-todo > li\.is-blink \{ animation:ptBlinkHot ([\d.]+)s ease-in-out (\d+); \}/.exec(HTML);
  assert.ok(m, '깜빡임 규칙');
  assert.ok(Number(m[1]) * Number(m[2]) <= 5, '5초 안에 멈춘다');
  assert.ok(/@keyframes ptBlinkHot \{[^@]*color-mix\(in srgb, var\(--red\) 10%, var\(--panel\)\)/.test(HTML));
  assert.ok(/@media \(prefers-reduced-motion: reduce\) \{ \.pt-todo > li\.is-blink \{ animation:none; \} \}/.test(HTML));
  const block = HTML.slice(HTML.indexOf('/* 별(고정)·소제목 띠'), HTML.indexOf('.pt-ph { flex:none;'));
  assert.ok(block.length > 800 && block.indexOf('box-shadow') < 0 && !/#[0-9a-f]{3,6}\b/i.test(block));
  assert.ok(block.indexOf('translate') < 0 && block.indexOf('scale') < 0, 'hover 이동 없음');
});
