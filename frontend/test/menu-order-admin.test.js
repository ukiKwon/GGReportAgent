const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const admin = require('../js/admin.js');
const nav = require('../js/nav.js');

const CATALOG = JSON.parse(fs.readFileSync(path.join(__dirname, '..', '..', 'kgi-ggreport-web', 'src', 'main', 'resources', 'menu-order-catalog.json'), 'utf8'));
const GROUPS = CATALOG.groups.map(function (g) { return { group_id: g.id, default_ids: g.default_ids.slice(), item_ids: g.default_ids.slice(), custom: false, rev: 0 }; });
function find(secs, gid) { let hit = null; secs.forEach(function (s) { s.groups.forEach(function (g) { if (g.group_id === gid) hit = g; }); }); return hit; }

test('UI: 순서 저장·되돌리기 식별자(서버 AdminUiIds 와 같다), GET 은 헤더 없음, DELETE 는 식별자만', function () {
  assert.deepStrictEqual(admin.UI.menuOrderSave, { screen: 'admin_menus', button: 'menu_order_save' });
  assert.deepStrictEqual(admin.UI.menuOrderReset, { screen: 'admin_menus', button: 'menu_order_reset' });
  assert.deepStrictEqual(admin.headersFor(admin.UI.menuOrderSave, true),
    { 'Content-Type': 'application/json', 'X-Screen-Id': 'admin_menus', 'X-Button-Id': 'menu_order_save' });
  assert.deepStrictEqual(admin.headersFor(admin.UI.menuOrderReset, false), { 'X-Screen-Id': 'admin_menus', 'X-Button-Id': 'menu_order_reset' });
  assert.strictEqual(admin.headersFor(undefined, false), null);
});

test('orderMove: 한 칸 교환, 묶음 끝·준비중 경계·모르는 id 는 null, 입력 불변', function () {
  const soon = function (id) { return id === 'b'; };
  const ids = ['a', 'c', 'b'];
  assert.deepStrictEqual(admin.orderMove(ids, 'c', -1, soon), ['c', 'a', 'b']);
  assert.deepStrictEqual(ids, ['a', 'c', 'b']);
  assert.strictEqual(admin.orderMove(ids, 'a', -1, soon), null);   // 맨 위
  assert.strictEqual(admin.orderMove(ids, 'b', 1, soon), null);    // 맨 아래
  assert.strictEqual(admin.orderMove(ids, 'c', 1, soon), null);    // 만들어진 메뉴가 준비중을 넘지 못한다
  assert.strictEqual(admin.orderMove(ids, 'b', -1, soon), null);   // 준비중이 만들어진 메뉴 위로 못 간다
  assert.strictEqual(admin.orderMove(ids, 'zz', 1, soon), null);
});

test('orderSections: 카탈로그 묶음 7개가 사이드바 위계로, 마스터에게 안 보이는 제안팀도 나온다(권한과 무관하게 정의 전체)', function () {
  const secs = admin.orderSections(GROUPS, null, nav);
  assert.deepStrictEqual(secs.map(function (s) { return s.cat_id; }), ['scan', 'plan', 'manage', 'relate', 'tools']);   // 12-06: scan.inst → plan.relate(연관 업무) — 서버 카탈로그가 같아야 통과
  assert.deepStrictEqual(secs.reduce(function (n, s) { return n + s.groups.length; }, 0), 7);
  const work = find(secs, 'manage.work');
  const team = work.items.filter(function (i) { return i.id === 'soon:제안팀'; })[0];
  assert.deepStrictEqual([team.label, team.badge], ['제안팀 구성·배정', '']);
  assert.strictEqual(find(secs, 'relate').sub_title, '');
});

test('orderSections: 준비중 경계(split)·끝/경계 단추 끔·옮김 표시', function () {
  const g = find(admin.orderSections(GROUPS, null, nav), 'scan.notice');   // 대시보드(옛 입찰 공고 현황), 예상 공고현황(map, 12-12 이동), 공고 자동 수집(준비중)
  assert.strictEqual(g.split, 2);
  assert.strictEqual(g.items[0].upOff, true); assert.strictEqual(g.items[0].downOff, false);   // 만들어진 두 항목끼리는 자리를 바꿀 수 있다
  assert.strictEqual(g.items[1].upOff, false);
  assert.strictEqual(g.items[1].downOff, true); assert.strictEqual(g.items[1].downWhy, true);   // 준비중 경계
  assert.strictEqual(g.items[2].upOff, true); assert.strictEqual(g.items[2].upWhy, true);
  assert.strictEqual(g.items[2].downOff, true);
  assert.ok(g.items.every(function (i) { return i.moved === false; }));
  const draft = { 'scan.notice': ['soon:공고 자동 수집', 'soon:입찰 공고 현황', 'map'] };
  const g2 = find(admin.orderSections(GROUPS, draft, nav), 'scan.notice');
  assert.deepStrictEqual(g2.items.map(function (i) { return i.moved; }), [true, true, true]);
  assert.strictEqual(g2.dirty, true);
});

test('orderHtml: ol·role=group·aria-labelledby·단추 이름·막힌 단추 aria-describedby·이스케이프', function () {
  const html = admin.orderHtml(admin.orderSections(GROUPS, null, nav));
  assert.ok(html.indexOf('<ol class="mo-items">') > 0 && html.indexOf('role="group" aria-labelledby="mo-sub-scan.notice"') > 0);
  assert.ok(html.indexOf('aria-label="대시보드 아래로"') > 0);   // 이름 + 방향
  assert.ok(html.indexOf('disabled aria-describedby="mo-split-scan.notice"') > 0);
  assert.ok(html.indexOf('여기부터 준비중 — 만들어진 메뉴 위로 올릴 수 없습니다') > 0);
  assert.ok(html.indexOf('aria-labelledby="mo-cat-relate"') > 0);   // 소제목 없는 묶음은 대분류 제목으로
  const fake = { ORDER_GROUPS: [{ id: 'g1', cat: 'c1', sub: '소<b>' }], CATEGORIES: [{ id: 'c1', title: '대<i>' }],
    orderItemIndex: function () { return { a: { label: '<b>A</b>', badge: '' }, b: { label: 'B', badge: '준비중' } }; } };
  const h2 = admin.orderHtml(admin.orderSections([{ group_id: 'g1', default_ids: ['a', 'b'], item_ids: ['a', 'b'], rev: 0 }], null, fake));
  assert.ok(h2.indexOf('<b>A</b>') < 0 && h2.indexOf('&lt;b&gt;A&lt;/b&gt;') > 0 && h2.indexOf('<i>') < 0 && h2.indexOf('소<b>') < 0);
});

test('orderDirty: 바뀐 묶음만, 기본 순서와 같으면 toDefault, rev 를 싣는다', function () {
  const groups = GROUPS.map(function (g) { return Object.assign({}, g); });
  groups[0].rev = 3; groups[0].item_ids = ['soon:공고 자동 수집', 'soon:입찰 공고 현황']; groups[0].custom = true;
  const draft = {};
  groups.forEach(function (g) { draft[g.group_id] = g.item_ids.slice(); });
  assert.deepStrictEqual(admin.orderDirty(groups, draft), []);
  draft['scan.notice'] = groups[0].default_ids.slice();   // 기본으로 되돌림
  draft['relate'] = ['soon:협약 성과 관리', 'soon:협약 이력', 'soon:입찰 결과 등록'];
  const d = admin.orderDirty(groups, draft);
  assert.deepStrictEqual(d.map(function (x) { return [x.group_id, x.rev, x.toDefault]; }), [['scan.notice', 3, true], ['relate', 0, false]]);
});

test('문구: 옮김·저장 실패(마침표 겹침 없음)', function () {
  assert.strictEqual(admin.orderMovedText('지식 검색', '검색·AI', 1, 3), '지식 검색을(를) 검색·AI 1번째로 옮겼습니다(3개 중).');
  assert.strictEqual(admin.orderSaveFailText('이 기능을 쓸 권한이 없습니다.'), '메뉴 순서를 저장하지 못했습니다. 이 기능을 쓸 권한이 없습니다. 다시 [저장]을 누르세요.');
  assert.strictEqual(admin.orderSaveFailText(''), '메뉴 순서를 저장하지 못했습니다. 다시 [저장]을 누르세요.');
});

test('이력: menu_order:* 항목·값 라벨, 대상은 전 직원 공통, 다른 항목은 거른다, 기존 라벨은 그대로', function () {
  assert.strictEqual(admin.permItemLabel('menu_order:scan.notice', nav), '메뉴 순서 — 기관 입찰 현황 / 입찰 공고');
  assert.strictEqual(admin.permItemLabel('menu_order:zzz', nav), '메뉴 순서 — zzz');
  assert.strictEqual(admin.permItemLabel('user:APPROVER'), '상위 결재자');
  assert.strictEqual(admin.permValueLabel('menu_order:scan.notice', 'v1:DEFAULT', true), '기본 순서');
  assert.strictEqual(admin.permValueLabel('menu_order:scan.notice', 'v1:2,1,3', true), '기본 순서의 2, 1, 3번째 순');
  const html = admin.orderHistoryHtml([
    { item: 'perm:approvals:CAN_VIEW', actor_emp_no: '1', changed_at: '2026-11-29T01:00:00' },
    { item: 'menu_order:scan.notice', actor_emp_no: '<x>', emp_verified: false, screen_id: 'admin_menus', button_id: 'menu_order_save',
      before_value: 'v1:DEFAULT', after_value: 'v1:2,1,3', changed_at: '2026-11-29T01:00:00' }], nav);
  assert.ok(html.indexOf('perm:approvals') < 0 && html.indexOf('<x>') < 0 && html.indexOf('순서 저장') > 0 && html.indexOf('기본 순서') > 0);
  assert.ok(html.indexOf('전 직원 공통') > 0);
  assert.ok(admin.orderHistoryHtml([], nav).indexOf('아직 순서 변경 이력이 없습니다') > 0);
});

test('orderDirtyCount·discardOrderDraft: 불러온 것이 없으면 0, 버려도 던지지 않고 leaveGuard는 더 없다', function () {
  assert.strictEqual(admin.orderDirtyCount(), 0);
  admin.discardOrderDraft();
  assert.strictEqual(admin.orderDirtyCount(), 0);
  assert.strictEqual(admin.leaveGuard, undefined);
});

test('머리말: 메뉴 순서 탭이면 순서 설명, 그 밖에는 기존 문구(qa 11-30 P3-3)', function () {
  assert.strictEqual(admin.viewHint('menus', 'order'), '모든 직원의 왼쪽 메뉴 순서를 정합니다.');
  assert.strictEqual(admin.viewHint('menus', 'roles'), admin.VIEW_HINTS.menus);
  assert.strictEqual(admin.viewHint('users', 'order'), admin.VIEW_HINTS.users);
});

test('discardOrderDraft: draft·loaded·menusTab을 비운다(소스) + 이력 표는 칸 줄바꿈(CSS)', function () {
  const m = /admin\.discardOrderDraft = function \(\) \{([^}]*)\}/.exec(SRC);
  assert.ok(m && m[1].indexOf('orderDraft = null') >= 0 && m[1].indexOf('orderLoaded = null') >= 0 && m[1].indexOf("menusTab = 'roles'") >= 0);
  const css = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(/\.mo-hist \.ad-table th, \.mo-hist \.ad-table td \{ white-space:normal/.test(css));
});

test('문구: 일부 저장(저장한 소제목·남은 변경)', function () {
  assert.strictEqual(admin.orderPartialText(1, 2), '일부는 저장되었습니다(저장한 소제목 1곳, 남은 변경 2곳).');
});

const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'admin.js'), 'utf8');
test('배선(소스 문자열): 탭 두 개·rev 전송·409 안내·DELETE 는 되돌리기 식별자·저장 뒤 본인 사이드바·확인창·네이티브 confirm 없음', function () {
  assert.ok(SRC.indexOf("label: '역할별 보이기'") > 0 && SRC.indexOf("label: '메뉴 순서'") > 0);
  assert.ok(/api\('PUT', url, \{ item_ids: d\.item_ids, rev: d\.rev \}, admin\.UI\.menuOrderSave\)/.test(SRC));
  assert.ok(/api\('DELETE', url \+ '\?rev=' \+ d\.rev, undefined, admin\.UI\.menuOrderReset\)/.test(SRC));
  assert.ok(SRC.indexOf('e.status === 409') > 0 && SRC.indexOf('다른 관리자가 먼저 바꿨습니다') > 0);
  assert.ok(SRC.indexOf('root.app.applyMenuOrder(orderLoaded)') > 0);
  assert.ok(SRC.indexOf('id="menu_order_save"') > 0 && SRC.indexOf('id="menu_order_reset"') > 0);
  // 사용자 11-29: 메뉴·탭 전환에는 확인창이 없고 draft가 남는다. 묻는 곳은 탭 [×]뿐(app.tabCloseGuard)
  const sv = SRC.slice(SRC.indexOf('admin.showView = function'), SRC.indexOf('function myEmp'));
  assert.ok(sv.indexOf('confirm') < 0 && sv.indexOf('leaveGuard') < 0 && sv.indexOf('orderDraft =') < 0);
  const sw = SRC.slice(SRC.indexOf('function switchMenusTab'), SRC.indexOf('function paintMenusPanel'));
  assert.ok(sw.indexOf('confirm') < 0 && sw.indexOf('discard') < 0 && sw.indexOf('askLeave') < 0);
  const pm = SRC.slice(SRC.indexOf('  function paintMenus() {'), SRC.indexOf('  function paintRoles'));
  assert.ok(pm.indexOf('orderDraft = null') < 0 && pm.indexOf('orderLoaded = null') < 0 && pm.indexOf("menusTab = 'roles'") < 0);
  assert.ok(/admin\.discardOrderDraft = function \(\) \{ orderDraft = null;/.test(SRC) && /admin\.orderDirtyCount = orderDirtyCount/.test(SRC));
  // 저장 중 잠금·늦은 응답 null 가드
  const so = SRC.slice(SRC.indexOf('  function saveOrder'), SRC.indexOf('// ── 사용자 관리'));
  assert.ok(so.indexOf('orderSaving = on') > 0 && so.indexOf("el('mo-list').querySelectorAll('button')") > 0);
  assert.ok(/function moveOrder[\s\S]*?orderSaving/.test(SRC));
  assert.ok(/function paintMenusGrid\(\) \{\s*if \(!el\('ad-grid'\)/.test(SRC) && /if \(el\('ad-grid'\)\) el\('ad-grid'\)\.innerHTML/.test(SRC));
  assert.ok(/function paintOrderList[\s\S]*?!el\('mo-list'\)/.test(SRC));
  // 부분 저장: 409는 어긋난 묶음만 새로 불러오고 나머지 변경은 남긴다, 안내에 일부 저장 문구
  assert.ok(so.indexOf('paintOrder(bad)') > 0 && so.indexOf('admin.orderPartialText(saved, left == null ? orderDirtyCount() : left)') > 0);
  // P3-4: 충돌 묶음 draft를 버리기 전에 남은 수를 센다
  assert.ok(so.indexOf('const left = orderDirtyCount()') > 0 && so.indexOf('const left = orderDirtyCount()') < so.indexOf('paintOrder(bad)') && so.indexOf('partial(left)') > 0);
  assert.ok(/function paintOrder\(refresh\)/.test(SRC) && SRC.indexOf('keep[g.group_id]') > 0);
  const body = SRC.slice(SRC.indexOf('// 메뉴 관리 = 밑줄 탭 둘'), SRC.indexOf('// ── 사용자 관리'));
  assert.ok(!/(^|[^.\w])confirm\(/.test(body.replace(/root\.dlg\.confirm\(/g, '')));
});
