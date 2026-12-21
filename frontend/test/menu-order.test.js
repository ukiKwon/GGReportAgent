const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const nav = require('../js/nav.js');

const ALL_ON = { map: true, workflow: true, tasks: true, chat: true, knowledge: true, approvals: true, admin: true };
function sub(built, cat, s) {
  const c = built.filter(function (x) { return x.id === cat; })[0];
  return c ? c.items.filter(function (i) { return (i.sub || '') === s; }).map(function (i) { return i.id; }) : [];
}
function allIds(built) { const o = []; built.forEach(function (c) { c.items.forEach(function (i) { o.push(i.id); }); }); return o; }

test('applyOrder: 서버 순서를 따른다 — 그 소제목 안에서만, 소제목·대분류·showSubs 불변, 입력 불변', function () {
  const built = nav.build(ALL_ON, { role: '전산팀' });   // 공고 자동 수집까지 보인다
  assert.deepStrictEqual(sub(built, 'scan', '입찰 공고'), ['soon:입찰 공고 현황', 'map', 'soon:공고 자동 수집']);   // 12-12: 예상 공고현황(map)이 입찰 공고 소제목으로
  const snap = JSON.stringify(built);
  const out = nav.applyOrder(built, [{ group_id: 'scan.notice', item_ids: ['soon:공고 자동 수집', 'soon:입찰 공고 현황'] }]);
  assert.deepStrictEqual(sub(out, 'scan', '입찰 공고'), ['soon:공고 자동 수집', 'map', 'soon:입찰 공고 현황']);   // 서버 순서에 없는 map 은 가운데 제 자리
  assert.deepStrictEqual(sub(out, 'scan', '기관 선정'), sub(built, 'scan', '기관 선정'));
  assert.deepStrictEqual(sub(out, 'scan', '보유 현황'), [nav.BANK_HOLDINGS_ID]);
  assert.deepStrictEqual(out.map(function (c) { return c.id + ':' + c.showSubs; }), built.map(function (c) { return c.id + ':' + c.showSubs; }));
  assert.deepStrictEqual(out.map(function (c) { return c.items.map(function (i) { return i.sub; }); }),
    built.map(function (c) { return c.items.map(function (i) { return i.sub; }); }));   // 소제목 자리 배열이 그대로
  assert.strictEqual(JSON.stringify(built), snap);
});

test('applyOrder: 서버 순서에 없는 항목은 코드 기본 자리에 남는다', function () {
  const built = nav.build(ALL_ON, { role: '전산팀' });   // 12-21 입찰 결과 등록·협약 이력은 전산팀·관리자만 보인다
  assert.deepStrictEqual(sub(built, 'relate', ''), ['soon:협약 성과 관리', 'soon:입찰 결과 등록', 'soon:협약 이력']);
  const out = nav.applyOrder(built, [{ group_id: 'relate', item_ids: ['soon:협약 이력', 'soon:협약 성과 관리'] }]);   // 입찰 결과 등록 누락
  assert.deepStrictEqual(sub(out, 'relate', ''), ['soon:협약 이력', 'soon:입찰 결과 등록', 'soon:협약 성과 관리']);   // 누락 항목은 제 자리(가운데)에 남는다
});

test('applyOrder: 안 보이는 항목은 서버 순서에 있어도 나타나지 않고, 보이고 숨기는 판정은 그대로다', function () {
  const built = nav.build(ALL_ON, { role: '영업팀장' });   // 공고 자동 수집은 전산팀만
  const out = nav.applyOrder(built, [{ group_id: 'scan.notice', item_ids: ['soon:공고 자동 수집', 'soon:입찰 공고 현황'] }]);
  assert.deepStrictEqual(sub(out, 'scan', '입찰 공고'), ['soon:입찰 공고 현황', 'map']);
  assert.deepStrictEqual(allIds(out).sort(), allIds(built).sort());
});

test('applyOrder: 다른 묶음의 id·중복·문자열 아닌 값·모르는 묶음·시스템 관리는 무시한다', function () {
  const built = nav.build(ALL_ON, { role: '전산팀' });
  const out = nav.applyOrder(built, [
    { group_id: 'scan.inst', item_ids: ['map', 'soon:기관 사업계획'] },   // 없어진 묶음(12-06) — 무시한다
    { group_id: 'scan.notice', item_ids: ['map', 'map', 5, null, 'soon:공고 자동 수집', 'soon:입찰 공고 현황'] },   // map 중복은 처음 것만(12-12: map 은 이 소제목 항목)
    { group_id: 'sys', item_ids: ['admin:menus', 'admin:users'] },
    { group_id: 'nope', item_ids: ['x'] }]);
  assert.deepStrictEqual(sub(out, 'scan', '입찰 공고'), ['map', 'soon:공고 자동 수집', 'soon:입찰 공고 현황']);   // 서버 순서대로 다시 놓인다
  assert.deepStrictEqual(sub(out, 'scan', '보유 현황'), [nav.BANK_HOLDINGS_ID]);
  assert.deepStrictEqual(sub(out, 'plan', '연관 업무'), sub(built, 'plan', '연관 업무'));   // plan.relate 묶음은 보내지 않았으니 그대로
  assert.deepStrictEqual(allIds(out).sort(), allIds(built).sort());
  assert.deepStrictEqual(out.filter(function (c) { return c.id === 'sys'; })[0].items, built.filter(function (c) { return c.id === 'sys'; })[0].items);
});

test('applyOrder: 조회 실패·꺼짐·모양이 틀린 입력이면 코드 순서 그대로(폴백)', function () {
  const built = nav.build(ALL_ON, { role: '영업팀장' });
  [undefined, null, [], 'x', {}, [{}], [{ group_id: 'scan.notice' }], [{ group_id: 'scan.notice', item_ids: 'map' }]].forEach(function (bad) {
    assert.deepStrictEqual(nav.applyOrder(built, bad), built);
  });
  assert.strictEqual(nav.applyOrder(null, []), null);
});

test('relate: 기본은 협약 성과 관리 → 입찰 결과 등록 → 협약 이력, 서버 순서를 따른다(소제목 없는 묶음)', function () {
  const built = nav.build(ALL_ON, { role: '전산팀' });   // 12-21 입찰 결과 등록·협약 이력은 전산팀·관리자만 보인다
  assert.deepStrictEqual(sub(built, 'relate', ''), ['soon:협약 성과 관리', 'soon:입찰 결과 등록', 'soon:협약 이력']);
  const out = nav.applyOrder(built, [{ group_id: 'relate', item_ids: ['soon:협약 성과 관리','soon:협약 이력', 'soon:입찰 결과 등록'] }]);
  assert.deepStrictEqual(sub(out, 'relate', ''), ['soon:협약 성과 관리', 'soon:협약 이력', 'soon:입찰 결과 등록']);
});

test('orderItemIndex: 권한과 무관하게 모든 항목의 이름·배지(마스터에게 안 보이는 제안팀 포함)', function () {
  const idx = nav.orderItemIndex();
  assert.deepStrictEqual(idx['soon:제안팀'], { label: '제안팀 구성·배정', badge: '', cat: 'manage', sub: '진행·작성' });
  assert.strictEqual(idx['soon:공고 자동 수집'].badge, '준비중');
  assert.strictEqual(idx['chat'].badge, '');   // 12-18 기관 아카이브 검색 — 열리는 화면(서버 카탈로그 v5 chat = IMPL)이라 준비중 배지 없음
  assert.strictEqual(idx['chat'].label, '기관 아카이브 검색');
  assert.strictEqual(idx['knowledge'], undefined);
  assert.strictEqual(idx['map'].badge, '');
});

const APP = fs.readFileSync(path.join(__dirname, '..', 'js', 'app.js'), 'utf8');
test('app.js 연결: /menus 와 /menu-order 는 나란히 보내되 사이드바 첫 그리기를 막지 않고, 순서는 limitToRole 뒤에만 얹는다', function () {
  assert.ok(/app\.fetchMenuOrder\(\)\.then\(function \(groups\)/.test(APP));
  assert.ok(!/Promise\.all\(\[menusReq/.test(APP));   // /menus 응답을 순서 응답이 붙잡지 않는다
  assert.ok(APP.indexOf("fetch('/menu-order')") > 0 && /MENU_ORDER_WAIT_MS = \d+/.test(APP));   // 시간 제한
  assert.ok(/clearTimeout\(timer\)/.test(APP));
  assert.ok(APP.indexOf('root.nav.applyOrder(root.nav.limitToRole(root.nav.build(visible, navContext()), navContext()), menuOrderGroups)') > 0);
  assert.ok(/app\.applyMenuOrder = function[\s\S]*?app\.paintNav\(navVisible\)/.test(APP));
  const f = APP.slice(APP.indexOf('app.fetchMenuOrder = '), APP.indexOf('app.applyMenuOrder = '));
  assert.ok(f.indexOf('done(null)') > 0 && f.indexOf('throw new Error') > 0);   // 실패·비정상 응답은 null
});

test('app.js 연결: 계정 전환 때 앞 사용자의 권한을 버리고, 저장하면 늦은 조회를 무효화하고, 조회 오류는 삼킨다', function () {
  const apply = APP.slice(APP.indexOf('app.applyMenuOrder = '), APP.indexOf('app.applyMenuPermissions = '));
  assert.ok(/menuOrderSeq \+= 1/.test(apply));   // 저장한 순서를 옛 조회가 덮지 못한다
  const perm = APP.slice(APP.indexOf('app.applyMenuPermissions = '), APP.indexOf('app.paintTabs = '));
  assert.ok(/profKey !== navProfileKey\) \{ navProfileKey = profKey; navVisible = null;/.test(perm));   // 프로필이 바뀌면 navVisible 비움
  assert.ok(/if \(navVisible && navProfileKey === profKey\) app\.paintNav\(navVisible\)/.test(perm));   // 현재 프로필의 권한일 때만 다시 그림
  assert.ok(/\.catch\(function \(e\) \{[^}]*console\.error\('menu-order'/.test(perm));   // 처리 안 된 rejection 없음
});

test('fetchMenuOrder: 500·!ok·빈 groups·모양 이상·네트워크 오류는 null, 정상 groups 는 그대로', async function () {
  const src = APP.slice(APP.indexOf('const MENU_ORDER_WAIT_MS'), APP.indexOf('// 메뉴 관리에서 저장한 직후'));
  function make(fetchImpl) {
    return new Function('fetch', 'const app = {};\n' + src + '\nreturn app.fetchMenuOrder;')(fetchImpl);
  }
  const ok = function (body) { return function () { return Promise.resolve({ ok: true, status: 200, json: function () { return Promise.resolve(body); } }); }; };
  const groups = [{ group_id: 'scan.notice', item_ids: ['map'] }];
  assert.deepStrictEqual(await make(ok({ groups: groups }))(), groups);
  assert.strictEqual(await make(function () { return Promise.resolve({ ok: false, status: 500, json: function () { return Promise.resolve({}); } }); })(), null);
  assert.strictEqual(await make(ok({ groups: [] }))(), null);
  assert.strictEqual(await make(ok({ groups: 'x' }))(), null);
  assert.strictEqual(await make(ok(null))(), null);
  assert.strictEqual(await make(function () { return Promise.reject(new Error('net')); })(), null);
  assert.strictEqual(await make(function () { throw new Error('sync'); })(), null);
});
