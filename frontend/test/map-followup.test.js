// 예상 공고현황 후속(qa 122 P2-1·P2-2·P3, design 119 P2-1·P3, security 하): 머리 줄 링크 재판정·마커 구간 색·0곳 면 커서·♥ 단추·알림.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const logic = require('../js/logic.js');
const store = require('../js/store.js');
const render = require('../js/render.js');

const ROOT = path.join(__dirname, '..');
function read(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8'); }
const TODAY = new Date('2026-08-21T00:00:00');
function dateAfter(days) { return logic.localDateStr(new Date(2026, 7, 21 + days)); }
function pub(days, name) {
  return { name: name, region: '11', type: '공공기관', contractEnd: dateAfter(days), confirmed: true, lng: 127, lat: 37 };
}

test('A: 머리 줄 링크는 paintMapOut이 부를 때마다 메뉴를 다시 판정하고, app.paintNav가 그것을 부른다', () => {
  const out = { hidden: true }, btn = { addEventListener() {} };
  const prevDoc = global.document, prev = render.noticeMenuOn;
  global.document = { getElementById: id => ({ 'map-out': out, 'map-to-notice': btn })[id] || null };
  try {
    render.noticeMenuOn = () => true;  render.paintMapOut(); assert.strictEqual(out.hidden, false);   // 메뉴가 생기면 보인다
    render.noticeMenuOn = () => false; render.paintMapOut(); assert.strictEqual(out.hidden, true);    // 권한이 없어지면 숨는다
  } finally {
    render.noticeMenuOn = prev;
    if (prevDoc === undefined) delete global.document; else global.document = prevDoc;
  }
  const app = read('js/app.js');
  const body = app.slice(app.indexOf('app.paintNav = function'), app.indexOf('app.wireNav = function'));
  assert.ok(body.includes('root.render.paintMapOut()'));
  assert.ok(/id="map-out" class="map-out" hidden>/.test(read('index.html')));   // 권한을 모를 때는 닫는 쪽
});

test('B: 드릴인 마커 색은 면·범례와 같은 구간(30일 r3 · 120일 r2 · 200일 p · 400일 b2 · 800일 b3)', () => {
  const fills = {}; let cur = null;
  const sel = {
    size: () => 1, select: () => sel, selectAll: () => sel, remove: () => sel, append: () => sel,
    attr: (k, v) => { if (k === 'data-name') cur = v; else if (k === 'fill' && cur && fills[cur] === undefined) fills[cur] = v; return sel; },
    style: () => sel, on: () => sel, text: () => sel, node: () => ({}),
  };
  const list = [pub(30, 'm30'), pub(120, 'm120'), pub(200, 'm200'), pub(400, 'm400'), pub(800, 'm800')];
  const o = { d3: global.d3, inst: render.institutionsByRegion, defs: render._ensureDefs, proj: render._regionProjection,
    today: render.state.today, types: render.state.enabledTypes };
  global.d3 = { select: () => sel };
  render._ensureDefs = () => {}; render._regionProjection = () => [10, 10];
  render.institutionsByRegion = () => list; render.state.today = TODAY; render.state.enabledTypes = new Set(['공공기관']);
  try { render.drawMarkers('11'); } finally {
    if (o.d3 === undefined) delete global.d3; else global.d3 = o.d3;
    render.institutionsByRegion = o.inst; render._ensureDefs = o.defs; render._regionProjection = o.proj;
    render.state.today = o.today; render.state.enabledTypes = o.types;
  }
  const want = { m30: 'r3', m120: 'r2', m200: 'p', m400: 'b2', m800: 'b3' };
  Object.keys(want).forEach(n => assert.strictEqual(fills[n], render.mixColor({ band: want[n] }), n));
  assert.strictEqual(new Set(Object.values(fills)).size, 5);            // 5구간이 모두 다른 색
  assert.strictEqual(render.mixColor({ band: 'unknown' }), render.mixColor({ band: 'gray' }));
  assert.strictEqual(typeof logic.urgencyOf, 'function');               // 옛 함수는 logic.test가 쓰므로 남긴다
  assert.ok(!/markerColor\(logic\.urgencyOf/.test(read('js/render.js')));
});

test('C: 드릴인 면의 커서는 공고 전 기관이 있는 면만 pointer', () => {
  assert.ok(/\.style\('cursor', function \(d\) \{\s*return subMix\[d\.properties\.code\]\.total > 0 \? 'pointer' : 'default';/.test(read('js/render.js')));
});

test('D: ♥는 24px button — aria-pressed·고정 aria-label(기관 이름 + 관심 기관)·이스케이프, 다시 그린 뒤 포커스 복귀', () => {
  const off = render.heartHtml('수원"시청<', false);
  assert.ok(off.startsWith('<button type="button" class="heart"'));
  assert.ok(off.includes('aria-pressed="false"') && off.includes('aria-label="수원&quot;시청&lt; 내 관심"'));
  assert.ok(off.includes('data-name="수원&quot;시청&lt;"') && !off.includes('수원"시청<'));
  const on = render.heartHtml('동작구청', true);
  assert.ok(on.includes('aria-pressed="true"') && on.includes('aria-label="동작구청 내 관심"'));
  const html = read('index.html');
  assert.ok(/button\.heart \{[^}]*width:24px;[^}]*height:24px;[^}]*transition:none/.test(html));
  assert.ok(/button\.heart:focus-visible \{[^}]*outline:2px solid var\(--accent-color\)/.test(html));
  const src = read('js/render.js');
  assert.ok(!src.includes('<span class="heart"') && src.includes('render.heartHtml(r.name, hearted)'));
  assert.ok(src.includes('keepHeart') && src.includes("querySelectorAll('button.heart')"));
});

// 가짜 DOM으로 buildCard를 꺼내 쓴다 — drawRankingPanel이 _rkBuildGroup에 넘기는 함수를 가로챈다.
function fakeEl(tag) {
  const el = { tag: tag, className: '', dataset: {}, children: [], attrs: {}, ls: {}, heart: null, innerHTML: '', title: '', style: {},
    appendChild(c) { this.children.push(c); c.parent = this; return c; },
    insertAdjacentHTML(pos, h) { if (/class="heart"/.test(h)) { this.heart = fakeEl('button'); this.heart.className = 'heart'; this.appendChild(this.heart); } },
    querySelector(s) { return s === 'button.heart' ? this.heart : null; },
    addEventListener(t, f) { (this.ls[t] = this.ls[t] || []).push(f); },
    setAttribute(k, v) { this.attrs[k] = v; }, getBoundingClientRect() { return { left: 0, top: 0 }; } };
  return el;
}
function captureBuildCard(rec) {
  const panel = fakeEl('div'), byId = { 'rank-panel': panel, 'rank-sort': fakeEl('select'), 'rank-more': fakeEl('button'), 'rank-list': fakeEl('div') };
  panel.querySelector = () => null; panel.querySelectorAll = () => [];
  const prev = { doc: global.document, rl: render.rankedList, gd: render.rankGroupDefs, rg: logic.rankGroups, rb: render._rkBuildGroup, oc: render.rankOutCount, sel: render._selectedName, sg: render._selectedGroup };
  let build = null;
  global.document = { getElementById: id => byId[id] || null, createElement: fakeEl };
  render.rankedList = () => [rec]; render.rankGroupDefs = () => []; logic.rankGroups = () => [{ code: 'x', faceCodes: [] }];
  render._rkBuildGroup = (g, b) => { build = b; return fakeEl('section'); }; render.rankOutCount = () => 0;
  render._selectedName = null; render._selectedGroup = null;
  try { render.drawRankingPanel('11'); } finally {
    if (prev.doc === undefined) delete global.document; else global.document = prev.doc;
    render.rankedList = prev.rl; render.rankGroupDefs = prev.gd; logic.rankGroups = prev.rg; render._rkBuildGroup = prev.rb; render.rankOutCount = prev.oc;
    render._selectedName = prev.sel; render._selectedGroup = prev.sg;
  }
  return build;
}

test('D2: ♥ 단추는 .rank-card 밖 형제(.rank-row 안) — ♥ click은 관심 토글만, 행 click·Enter와 섞이지 않는다', () => {
  const rec = { name: '동작구청', type: '지자체', region: '11', lastBid: '2023-02-01', term: 4 };
  const build = captureBuildCard(rec);
  assert.strictEqual(typeof build, 'function');
  const prevDoc = global.document, pt = store.toggleInterest, pd = render.drawRankingPanel, po = render.openRecord, ps = render.showOnMap, psi = render.selectInstitution;
  global.document = { createElement: fakeEl };
  const calls = { toggle: 0, draw: 0, open: 0, show: 0 };
  let row;
  try {
    store.toggleInterest = () => { calls.toggle++; }; render.drawRankingPanel = () => { calls.draw++; };
    render.openRecord = () => { calls.open++; }; render.showOnMap = () => { calls.show++; }; render.selectInstitution = () => {};
    row = build(rec);
    assert.strictEqual(row.className, 'rank-row');
    const card = row.children.find(c => c.className === 'rank-card');
    const heart = row.children.find(c => c.className === 'heart');
    assert.ok(card && heart && heart.parent === row && card.parent === row);   // 둘은 형제
    assert.ok(!card.children.length && !card.innerHTML.includes('class="heart"'));   // 카드 안에 ♥ 없음
    assert.ok(!card.innerHTML.includes('<button'));   // 카드(role=button) 안에 <button>이 없다(단추 안 단추 금지)
    assert.strictEqual(card.attrs.role, 'button');
    let stopped = 0;
    heart.ls.click.forEach(f => f({ stopPropagation() { stopped++; } }));
    assert.deepStrictEqual([calls.toggle, calls.draw, calls.show, stopped], [1, 1, 0, 1]);   // 토글 1회, 행 click 0회
    heart.ls.dblclick.forEach(f => f({ stopPropagation() { stopped++; } }));
    assert.strictEqual(stopped, 2);
    // ♥ 단추에서 keydown Enter가 올라와도 카드 핸들러는 상세를 열지 않는다(target이 카드가 아니므로)
    card.ls.keydown.forEach(f => f({ target: heart, key: 'Enter', preventDefault() {} }));
    assert.strictEqual(calls.open, 0);
    card.ls.keydown.forEach(f => f({ target: card, key: 'Enter', preventDefault() {} }));
    assert.strictEqual(calls.open, 1);   // 카드 자체의 Enter는 그대로 연다
    card.ls.click.forEach(f => f());
    assert.strictEqual(calls.show, 1);
  } finally {
    store.toggleInterest = pt; render.drawRankingPanel = pd; render.openRecord = po; render.showOnMap = ps; render.selectInstitution = psi;
    if (prevDoc === undefined) delete global.document; else global.document = prevDoc;
  }
  const html = read('index.html');
  assert.ok(/\.rank-row \{[^}]*position:relative/.test(html));
  assert.ok(/\.rank-row > button\.heart \{[^}]*position:absolute;[^}]*top:8px;[^}]*right:8px/.test(html));
  assert.ok(!/\.heart \{[^}]*float/.test(html));   // 옛 float ♥ 규칙은 없다
  assert.ok(/\.rank-row > \.rank-card \{[^}]*padding-right:14px/.test(html));
  assert.ok(/\.rank-row > \.rank-card::before \{[^}]*content:"";[^}]*float:right;[^}]*width:18px;[^}]*height:1px/.test(html));   // ♥ 자리는 첫 줄만(18px)
  assert.ok(/\.rk-note \{[^}]*line-height:1\.5/.test(html));
});

test('D3: paintMapOut은 빈 목록 안내의 #rk-to-notice도 메뉴 판정으로 다시 숨기고 보인다', () => {
  const out = { hidden: true }, go = { hidden: true }, btn = { addEventListener() {} };
  const prevDoc = global.document, prev = render.noticeMenuOn;
  global.document = { getElementById: id => ({ 'map-out': out, 'map-to-notice': btn, 'rk-to-notice': go })[id] || null };
  try {
    render.noticeMenuOn = () => true;  render.paintMapOut(); assert.strictEqual(go.hidden, false);
    render.noticeMenuOn = () => false; render.paintMapOut(); assert.strictEqual(go.hidden, true);
  } finally {
    render.noticeMenuOn = prev;
    if (prevDoc === undefined) delete global.document; else global.document = prevDoc;
  }
});

test('E: 실패 줄은 role=alert·keep-all, 문구는 무엇을 못 했는지 말한다', () => {
  const made = [];
  const card = { nextSibling: null, parentNode: { insertBefore: p => made.push(p) } };
  const prevDoc = global.document;
  global.document = { querySelector: () => null, createElement: () => ({ attrs: {}, className: '', textContent: '', setAttribute(k, v) { this.attrs[k] = v; } }) };
  try { render._rkNote(card, '내 관심에 담지 못했습니다.'); } finally {
    if (prevDoc === undefined) delete global.document; else global.document = prevDoc;
  }
  assert.strictEqual(made.length, 1);
  assert.strictEqual(made[0].attrs.role, 'alert'); assert.strictEqual(made[0].className, 'rk-note');
  assert.strictEqual(made[0].textContent, '내 관심에 담지 못했습니다.');
  assert.ok(/\.rk-note \{[^}]*word-break:keep-all/.test(read('index.html')));
  assert.strictEqual(logic.watchOutcome(0, null, 'put').message, '내 관심에 담지 못했습니다. 서버 응답이 없습니다. 잠시 뒤 다시 눌러 주세요.');
  assert.strictEqual(logic.watchOutcome(500, null, 'delete').message, '내 관심에서 빼지 못했습니다. 잠시 뒤 다시 눌러 주세요.');
});

test('F: .ov-open은 transition:none', () => {
  assert.ok(/\.ov-item \.ov-open \{[^}]*transition:none/.test(read('index.html')));
});

test('G: 지역 카드 마크업은 코드·이름을 이스케이프하고, 포커스 복귀에 셀렉터 문자열 연결이 없다', () => {
  const h = render.regionCardHtml('1"><img src=x onerror=1>', { drillable: true, on: false, count: 2 });
  assert.ok(!h.includes('<img') && h.includes('&lt;img') && h.includes('&quot;'));
  assert.ok(!/querySelector\('\.star\[data-code="' \+ focusCode/.test(read('js/render.js')));
});
