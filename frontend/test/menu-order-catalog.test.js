const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const nav = require('../js/nav.js');

// 서버 카탈로그(정본)와 nav.CATEGORIES 가 같은 묶음·항목 id·준비중 구분·기본 순서인지 고정한다(security C7).
// 어긋나면 저장이 400으로 실패하거나 편집 화면이 틀린다 — 사이드바가 깨지기 전에 여기서 잡는다.
const CATALOG = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '..', 'kgi-ggreport-web', 'src', 'main', 'resources', 'menu-order-catalog.json'), 'utf8'));
const ALL_ON = { map: true, regions: true, workflow: true, tasks: true, chat: true, knowledge: true, approvals: true, admin: true };

function itemId(it) { return it.key ? (it.view ? it.key + ':' + it.view : it.key) : (it.id || 'soon:' + it.label); }
function catOf(id) { return nav.CATEGORIES.filter(function (c) { return c.id === id; })[0]; }
// nav.build 가 한 소제목 안에서 놓는 순서: front → 만들어진(key, pending 아님) → 나머지(준비중·pending), 각각 정의 순서.
function defaultOrder(cat, sub) {
  const items = cat.items.filter(function (i) { return (i.sub || '') === sub; });
  const front = items.filter(function (i) { return i.front; });
  const live = items.filter(function (i) { return !i.front && i.key && !i.pending; });
  const rest = items.filter(function (i) { return !i.front && !(i.key && !i.pending); });
  return front.concat(live, rest).map(itemId);
}

test('묶음: nav.ORDER_GROUPS 와 카탈로그의 묶음 id 집합이 같다', function () {
  assert.deepStrictEqual(nav.ORDER_GROUPS.map(function (m) { return m.id; }).sort(),
    CATALOG.groups.map(function (g) { return g.id; }).sort());
});

test('묶음마다: 제목·기본 순서(default_ids)·준비중 구분(tier)이 nav 와 같다', function () {
  nav.ORDER_GROUPS.forEach(function (m) {
    const g = CATALOG.groups.filter(function (x) { return x.id === m.id; })[0];
    const cat = catOf(m.cat);
    assert.ok(g && cat, m.id);
    assert.strictEqual(g.title, m.sub || cat.title, m.id + ' 제목');
    assert.deepStrictEqual(defaultOrder(cat, m.sub), g.default_ids, m.id + ' 기본 순서');
    cat.items.filter(function (i) { return (i.sub || '') === m.sub; }).forEach(function (i) {
      assert.strictEqual(g.tier[itemId(i)], i.tag ? 'SOON' : 'IMPL', m.id + ' ' + itemId(i) + ' tier');   // 배지가 있으면 준비중
    });
    assert.deepStrictEqual(Object.keys(g.tier).sort(), g.default_ids.slice().sort(), m.id + ' tier 키 = 항목');
  });
});

test('카탈로그 기본 순서는 서버 검증 규칙을 스스로 지킨다(준비중이 구현 앞에 없다)', function () {
  CATALOG.groups.forEach(function (g) {
    let soon = false;
    g.default_ids.forEach(function (id) {
      if (g.tier[id] === 'SOON') soon = true;
      else assert.strictEqual(soon, false, g.id + ' ' + id);
    });
  });
});

test('빠짐 방지: 항목이 2개 이상인 소제목(시작화면·결재함·시스템 관리·순서 고정 소제목 제외)은 모두 묶음이다', function () {
  nav.CATEGORIES.forEach(function (cat) {
    if (cat.headOnly || cat.last) return;
    const subs = {};
    cat.items.forEach(function (i) { subs[i.sub || ''] = (subs[i.sub || ''] || 0) + 1; });
    Object.keys(subs).forEach(function (s) {
      const covered = nav.ORDER_GROUPS.some(function (m) { return m.cat === cat.id && m.sub === s; });
      if ((cat.fixedSubs || []).indexOf(s) >= 0) { assert.ok(!covered, cat.id + '/' + s + ' 는 순서 고정이라 묶음이 아니다'); return; }   // 12-07 plan/일정관리: 서버 카탈로그에 넣지 않는다(서버 변경 없이)
      if (subs[s] >= 2) assert.ok(covered, cat.id + '/' + s + ' 가 카탈로그 묶음에 없다');
      else assert.ok(!covered, cat.id + '/' + s + ' 항목 1개는 묶음이 아니다');
    });
  });
});

test('실제 build 결과의 소제목 순서 = 카탈로그 기본 순서에서 보이는 것만(영업팀장)', function () {
  const built = nav.build(ALL_ON, { role: '영업팀장' });
  const shown = [];
  built.forEach(function (c) { c.items.forEach(function (i) { shown.push(i.id); }); });
  nav.ORDER_GROUPS.forEach(function (m) {
    const g = CATALOG.groups.filter(function (x) { return x.id === m.id; })[0];
    const c = built.filter(function (x) { return x.id === m.cat; })[0];
    const got = c.items.filter(function (i) { return (i.sub || '') === m.sub; }).map(function (i) { return i.id; });
    assert.deepStrictEqual(got, g.default_ids.filter(function (id) { return shown.indexOf(id) >= 0; }), m.id);
  });
});
