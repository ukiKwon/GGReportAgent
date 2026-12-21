const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const nav = require('../js/nav.js');
const menuRules = require('../js/menu_rules.js');

const ALL_ON = { map: true, workflow: true, chat: true, knowledge: true,
                 tasks: true, approvals: true, admin: true };
const GUEST = { map: true, workflow: false, chat: false, knowledge: false,
                tasks: false, approvals: false, admin: false };

function ids(built) { return built.map(function (c) { return c.id; }); }
function items(built, catId) {
  return built.filter(function (c) { return c.id === catId; })[0].items;
}

// 12-11 사용자 결정: '제안서 진행 현황'(workflow) 메뉴 항목을 빼 숨김 화면으로 둔다(화면·권한 키는 유지).
// knowledge: 12-18 chat(기관 아카이브 검색)으로 통합, 화면 없음(서버 Menus.java 는 아직 키를 내보냄)
const HIDDEN_MENU_KEYS = ['workflow', 'knowledge'];

test('MENU_KEYS 7개(전국 지역별 regions는 12-06 삭제)는 숨김 화면(workflow, 12-11)을 뺀 나머지가 어딘가의 항목으로 재배치돼 있다(빠진 화면이 없다)', function () {
  const placed = new Set();
  nav.CATEGORIES.forEach(function (c) { c.items.forEach(function (i) { if (i.key) placed.add(i.key); }); });
  const shown = menuRules.MENU_KEYS.filter(function (k) { return HIDDEN_MENU_KEYS.indexOf(k) < 0; });
  assert.deepStrictEqual(Array.from(placed).sort(), shown.slice().sort());
  HIDDEN_MENU_KEYS.forEach(function (k) { assert.strictEqual(placed.has(k), false, k + ' 는 메뉴 항목에 없어야 한다(숨김 화면)'); });
});

test('같은 화면을 두 항목에 걸지 않는다(화면 = key + view)', function () {
  const ids = [];
  nav.CATEGORIES.forEach(function (c) {
    c.items.forEach(function (i) { if (i.key) ids.push(i.key + ':' + (i.view || '')); });
  });
  assert.strictEqual(new Set(ids).size, ids.length);
});

test('시스템 관리: 사용자·권한·메뉴·접근 이력·사업계획 수집 요청 5항목이 admin 키 하나를 나눠 쓴다', function () {
  const built = nav.build(ALL_ON, { role: '전산팀', master: true });
  const sys = built.filter(function (c) { return c.id === 'sys'; })[0];
  assert.strictEqual(sys.title, '시스템 관리');
  assert.deepStrictEqual(sys.items.map(function (i) { return i.id; }),
    ['admin:users', 'admin:perms', 'admin:menus', 'admin:audit', 'admin:collect']);
  assert.deepStrictEqual(sys.items.map(function (i) { return i.label; }),
    ['사용자 관리', '권한 관리', '메뉴 관리', '접근 이력', '사업계획 수집 요청']);
  sys.items.forEach(function (i) { assert.strictEqual(i.key, 'admin'); assert.strictEqual(i.soon, false); });
  assert.strictEqual(nav.categoryOf(built, 'admin:audit'), 'sys');
});

test('admin 권한이 꺼지면 시스템 관리 전체가 사라진다', function () {
  const v = Object.assign({}, ALL_ON, { admin: false });
  assert.ok(!nav.build(v, { role: '영업팀' }).some(function (c) { return c.id === 'sys'; }));
});

test('영업팀장: 5개 업무 대분류(시스템은 권한관리 꺼짐이면 빠짐) — 업무 순서 1→5 고정', function () {
  const v = Object.assign({}, ALL_ON, { admin: false });
  const built = nav.build(v, { role: '영업팀장' });
  assert.deepStrictEqual(ids(built), ['home', 'scan', 'plan', 'manage', 'relate', 'tools', 'apprbox']);   // apprbox = 머리 띠 결재함(headOnly, 11-23)
});

test('서버가 끈 화면은 하위 항목에서도 사라진다', function () {
  const v = Object.assign({}, ALL_ON, { approvals: false, admin: false });
  const built = nav.build(v, { role: '영업팀장' });
  const labels = items(built, 'manage').map(function (i) { return i.label; });
  assert.ok(labels.indexOf('결재함') < 0);
  assert.ok(labels.indexOf('제안서 진행 현황') < 0);   // 12-11 메뉴에서 뺐다(화면은 숨겨 둠)
  assert.ok(items(built, 'manage').some(function (i) { return i.label === '작업함'; }));
});

test('협약·관계 관리: 영업 계열·마스터 + 협약 성과 관리 때문에 전산팀도 보이고, 재무·역할 없음은 안 보인다(NEXT 104, 11-20)', function () {
  ['영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장'].forEach(function (role) {
    assert.ok(nav.build(ALL_ON, { role: role }).some(function (c) { return c.id === 'relate'; }), role);
  });
  assert.ok(nav.build(ALL_ON, { role: '전산팀', master: true }).some(function (c) { return c.id === 'relate'; }));
  ['예산팀', '예산팀장', ''].forEach(function (role) {
    assert.ok(!nav.build(ALL_ON, { role: role }).some(function (c) { return c.id === 'relate'; }), role);
  });
});

test('둘러보기(역할 없음): 대시보드·목표/관심 기관 설정(서버 map 키 전원)·은행별 선정 현황만, 그 밖의 준비중 없음', function () {
  const built = nav.build(GUEST, { role: '' });
  assert.deepStrictEqual(ids(built), ['scan']);
  assert.deepStrictEqual(items(built, 'scan').map(function (i) { return i.id; }), ['soon:입찰 공고 현황', 'map', 'soon:현황판', nav.BANK_HOLDINGS_ID]);   // 12-12: 예상 공고현황(map)은 입찰 공고 소제목 안
});

test('비영업 팀: 구현 화면 + 예외(이사회 부의·pending 키) 외 준비중은 없다', function () {
  const v = Object.assign({}, ALL_ON, { approvals: false, admin: false });
  const built = nav.build(v, { role: '예산팀' });
  assert.deepStrictEqual(ids(built), ['scan', 'plan', 'manage', 'tools']);
  const EXCEPT = ['soon:이사회 자료', 'soon:현황판', 'soon:입찰 공고 현황'];
  built.forEach(function (c) {
    c.items.filter(function (i) { return EXCEPT.indexOf(i.id) < 0 && !i.pending; })
      .forEach(function (i) { assert.strictEqual(i.soon, false, i.id); });
  });
});

test('준비중 id: 명시 id 외에는 soon:라벨, 전부 서로 다르고 16개(시작화면·협약 성과 관리·제안 준비이력 포함)', function () {
  const built = nav.build(ALL_ON, { role: '영업팀장' });
  const all = [];
  built.forEach(function (c) { c.items.forEach(function (i) { all.push(i.id); }); });
  assert.strictEqual(new Set(all).size, all.length);
  assert.deepStrictEqual(items(built, 'relate').map(function (i) { return i.id; }),
    ['soon:협약 성과 관리']);   // 12-21 입찰 결과 등록·협약 이력은 관리자(전산팀·마스터)만 — 영업팀장에게는 협약 성과 관리 하나
  const soonIds = all.filter(function (id) { return id.indexOf('soon:') === 0; });
  assert.strictEqual(soonIds.length, 11);   // 12-21 준비중 5개(입찰 결과 등록·협약 이력·일정·마감 알림·요청 이력·소통·사내 업무 키워드 조회)도 관리자만(16−5). 12-08 공동 작성·내부 검토 의견은 관리자만(−2). 12-07 행사 일정 관리(영업팀원·팀장·부장·임원) 추가 — 영업팀장도 본다. 36 − 협약준비 task 19 − 이사회 발표 대본 1 (plan은 제안 준비 현황·이사회 자료 작성 2개, 사용자 11-24)
  // 이사회 부의: 라벨은 바뀌어도 id는 고정(board.SOON_ID)
  const board = items(built, 'plan').filter(function (i) { return i.id === 'soon:이사회 자료'; })[0];
  assert.ok(board && board.label === '이사회 자료 작성');
});

test('이사회 부의는 영업추진 준비 > 연관 업무 아래"구현 예정(배지 없음)", 다른 대분류에는 없다', function () {
  const built = nav.build(ALL_ON, { role: '영업팀' });
  assert.strictEqual(built.filter(function (c) { return c.id === 'plan'; })[0].title, '영업추진 준비');
  const board = items(built, 'plan').filter(function (i) { return i.id === 'soon:이사회 자료'; })[0];
  assert.ok(board && board.soon);
  assert.strictEqual(board.sub, '연관 업무');
  assert.strictEqual(board.tag, '');
  assert.ok(board.note.indexOf('이사회') >= 0);
  assert.ok(!items(built, 'scan').some(function (i) { return i.id === 'soon:이사회 자료'; }));
  // 12-21 준비중 5개는 전산팀·마스터에게만 — 영업팀 relate 항목은 협약 성과 관리 하나(배지 없음)
  assert.deepStrictEqual(items(built, 'relate').map(function (i) { return i.id; }), ['soon:협약 성과 관리']);
  assert.strictEqual(items(built, 'relate')[0].tag, '');
  const dev = nav.build(ALL_ON, { role: '전산팀' });
  const bidResult = items(dev, 'relate').filter(function (i) { return i.label === '입찰 결과 등록'; })[0];
  assert.ok(bidResult);
  assert.strictEqual(bidResult.tag, '준비중');
  assert.deepStrictEqual(items(built, 'scan').map(function (i) { return i.label; }),
    ['대시보드', '예상 공고현황', '목표/관심 기관 설정', '은행별 선정 현황']);   // 12-12: 옛 지도는 '예상 공고현황'(입찰 공고 소제목), 새 화면이 '은행별 선정 현황'
  assert.deepStrictEqual(items(built, 'plan').map(function (i) { return i.label; }),
    ['대시보드', '주요 일정', '이사회 자료 작성', '기관 사업계획', '제안 준비이력']);   // 12-08 일정관리 › 주요 일정(영업팀도 본다). 기관 사업계획은 12-06 기관·입찰 현황에서 연관 업무로 옮겼다. 제안 준비이력은 12-14(NEXT 184) 연관 업무 맨 뒤
});

test('showSubs: 영업팀은 scan·plan(소제목 2개, 11-27)·manage true, 평평한 relate·tools(소제목 1개)·시스템 관리는 false, 예산팀 제안서 작성·관리·둘러보기 기관·입찰 현황은 false', function () {
  const sales = nav.build(ALL_ON, { role: '영업팀' });
  ['scan', 'plan', 'manage'].forEach(function (id) {
    assert.strictEqual(sales.filter(function (c) { return c.id === id; })[0].showSubs, true, id);   // plan = 제안 준비·연관 업무 소제목 2개(soloSubs, 11-27)
  });
  // 12-21 알림·소통이 관리자만 보여 영업팀 tools 는 '검색·AI' 소제목 1개뿐
  assert.strictEqual(sales.filter(function (c) { return c.id === 'tools'; })[0].showSubs, false);
  assert.strictEqual(sales.filter(function (c) { return c.id === 'relate'; })[0].showSubs, false);
  assert.strictEqual(sales.filter(function (c) { return c.id === 'sys'; })[0].showSubs, false);
  const budget = nav.build(ALL_ON, { role: '예산팀' });
  assert.strictEqual(budget.filter(function (c) { return c.id === 'manage'; })[0].showSubs, false);
  assert.strictEqual(nav.build(GUEST, { role: '' })[0].showSubs, true);   // scan은 soloSubs(11-23)
});

test('기관 아카이브 검색(12-18, 옛 AI 대화·지식 검색을 하나로): 서버 chat 키를 따라 보이고, 열리는 화면이라 준비중 배지 없음', function () {
  const built = nav.build(ALL_ON, { role: '예산팀' });
  const chat = items(built, 'tools').filter(function (i) { return i.id === 'chat'; })[0];
  assert.ok(chat);
  assert.strictEqual(chat.key, 'chat');
  assert.strictEqual(chat.label, '기관 아카이브 검색');
  assert.strictEqual(chat.soon, false);
  assert.ok(!chat.pending);
  assert.strictEqual(nav.badgeOf(chat), '');
  assert.deepStrictEqual(items(built, 'tools').map(function (i) { return i.id; }), ['chat']);   // 지식 검색(knowledge) 항목은 없다 — 서버 키 knowledge 가 켜져 있어도 메뉴에 나오지 않는다
  const off = nav.build(Object.assign({}, ALL_ON, { chat: false }), { role: '예산팀' });
  assert.ok(!off.some(function (c) { return c.id === 'tools'; }));
  const onlyKnowledge = nav.build(Object.assign({}, ALL_ON, { chat: false, knowledge: true }), { role: '예산팀' });
  assert.ok(!onlyKnowledge.some(function (c) { return c.id === 'tools'; }), 'knowledge 키만 켜져도 메뉴 항목은 없다');
});

// 결재함이 머리 띠로 가며(11-23) 제안서 작성·관리는 '진행·작성'·'검토·제출' 두 중분류 — 결재함 권한과 관계없이 영업팀·영업팀장 모양이 같다.
test('showSubs: 결재함 권한과 관계없이 영업팀·영업팀장의 제안서 작성·관리 소제목이 같다(결재함 머리 띠, 11-23)', function () {
  const noApprovals = Object.assign({}, ALL_ON, { approvals: false, admin: false });
  const built = nav.build(noApprovals, { role: '영업팀' });
  assert.strictEqual(built.filter(function (c) { return c.id === 'manage'; })[0].showSubs, true);
  assert.strictEqual(nav.build(ALL_ON, { role: '영업팀장' }).filter(function (c) { return c.id === 'manage'; })[0].showSubs, true);
  assert.ok(!built.some(function (c) { return c.id === 'apprbox'; }));   // 결재함 권한이 꺼지면 머리 띠 항목도 없다
});

test('결재함은 사이드바가 아니라 머리 띠 단독 항목(apprbox, headOnly) — id·권한·탭 판정은 그대로(사용자 11-23)', function () {
  const built = nav.build(ALL_ON, { role: '영업팀장' });
  const ab = built.filter(function (c) { return c.id === 'apprbox'; })[0];
  assert.ok(ab && ab.headOnly === true);
  assert.deepStrictEqual(ab.items.map(function (i) { return i.id; }), ['approvals']);
  assert.strictEqual(nav.categoryOf(built, 'approvals'), 'apprbox');
  assert.strictEqual(nav.accordionOf(built, 'approvals'), null);
  assert.ok(!items(built, 'manage').some(function (i) { return i.id === 'approvals'; }));
  assert.deepStrictEqual(nav.limitToRole(nav.build(ALL_ON, { role: '예산팀장' }), { role: '예산팀장' }).map(function (c) { return c.id; }), ['plan', 'apprbox', 'sys']);
  assert.ok(nav.limitToRole(nav.build(ALL_ON, { role: '예산팀' }), { role: '예산팀' }).some(function (c) { return c.id === 'apprbox'; }));
  assert.ok(nav.limitToRole(nav.build(ALL_ON, { role: '디자이너' }), { role: '디자이너' }).some(function (c) { return c.id === 'apprbox'; }));
});

test('openTab: 새 탭은 뒤에 붙고 활성이 된다, 이미 있으면 활성만 이동', function () {
  let r = nav.openTab([], { id: 'map', label: '전국 지도' }, null);
  assert.deepStrictEqual(r.tabs.map(function (t) { return t.id; }), ['map']);
  assert.strictEqual(r.activeId, 'map');
  r = nav.openTab(r.tabs, { id: 'chat', label: '대화' }, r.activeId);
  r = nav.openTab(r.tabs, { id: 'map', label: '전국 지도' }, r.activeId);
  assert.deepStrictEqual(r.tabs.map(function (t) { return t.id; }), ['map', 'chat']);
  assert.strictEqual(r.activeId, 'map');
  assert.strictEqual(r.full, false);
});

test('openTab: 10개가 차면 새 탭은 못 열고 full, 기존 탭으로의 이동은 가능', function () {
  assert.strictEqual(nav.MAX_TABS, 10);
  let tabs = [];
  let active = null;
  for (let i = 0; i < 10; i += 1) {
    const r = nav.openTab(tabs, { id: 't' + i, label: 'T' + i }, active);
    tabs = r.tabs; active = r.activeId;
  }
  assert.strictEqual(tabs.length, 10);
  const over = nav.openTab(tabs, { id: 'extra', label: 'X' }, active);
  assert.strictEqual(over.full, true);
  assert.strictEqual(over.tabs.length, 10);
  assert.strictEqual(over.activeId, 't9');
  const again = nav.openTab(tabs, { id: 't3', label: 'T3' }, active);
  assert.strictEqual(again.full, false);
  assert.strictEqual(again.activeId, 't3');
});

test('closeTab: 활성을 닫으면 오른쪽 → 왼쪽 이웃, 비활성을 닫으면 활성 유지, 마지막이면 null', function () {
  const tabs = [{ id: 'a' }, { id: 'b' }, { id: 'c' }];
  assert.strictEqual(nav.closeTab(tabs, 'b', 'b').activeId, 'c');
  assert.strictEqual(nav.closeTab(tabs, 'c', 'c').activeId, 'b');
  assert.strictEqual(nav.closeTab(tabs, 'a', 'c').activeId, 'c');
  assert.deepStrictEqual(nav.closeTab(tabs, 'a', 'c').tabs.map(function (t) { return t.id; }), ['b', 'c']);
  assert.strictEqual(nav.closeTab([{ id: 'a' }], 'a', 'a').activeId, null);
  assert.strictEqual(nav.closeTab(tabs, 'zzz', 'a').activeId, 'a');
  assert.strictEqual(tabs.length, 3);   // 입력은 바뀌지 않는다
});

test('pruneTabs: 권한이 사라진 항목의 탭만 걷어 낸다', function () {
  const built = nav.build(Object.assign({}, ALL_ON, { chat: false }), { role: '영업팀' });
  const kept = nav.pruneTabs([{ id: 'map' }, { id: 'chat' }, { id: 'soon:이사회 자료' }], built);
  assert.deepStrictEqual(kept.map(function (t) { return t.id; }), ['map', 'soon:이사회 자료']);
});

test('categoryOf / showsMapControls', function () {
  const built = nav.build(ALL_ON, { role: '영업팀' });
  assert.strictEqual(nav.categoryOf(built, 'approvals'), 'apprbox');   // 결재함 = 머리 띠 단독 항목(11-23)
  assert.strictEqual(nav.categoryOf(built, 'nope'), null);
  assert.strictEqual(nav.showsMapControls('map'), true);
  assert.strictEqual(nav.showsMapControls('regions'), false);   // 전국 지역별은 12-06 삭제 — 옛 탭 이름은 더 이상 지도 도구줄을 켜지 않는다
  assert.strictEqual(nav.showsMapControls('workflow'), false);
  assert.strictEqual(nav.showsMapControls('designer'), false);
});

// ── 메뉴 재편(NEXT 32): 구조·정렬 ─────────────────────────────────────────
test('3단 구조: 대분류 7개 이름·소속(시작화면 단독 + 정의 순서 = 업무 순서 1→5, 시스템 관리 마지막)', function () {
  assert.deepStrictEqual(nav.CATEGORIES.map(function (c) { return c.id + ':' + c.title; }),
    ['home:시작화면', 'scan:기관 입찰 현황', 'plan:영업추진 준비', 'manage:제안서 작성·관리',
     'relate:협약·관계 관리', 'tools:공통 도구', 'apprbox:결재함', 'sys:시스템 관리']);
  const by = {};
  nav.CATEGORIES.forEach(function (c) { by[c.id] = c.items.map(function (i) { return (i.sub || '') + '>' + i.label; }); });
  assert.deepStrictEqual(by.scan, ['기관 선정>목표/관심 기관 설정', '입찰 공고>예상 공고현황', '보유 현황>은행별 선정 현황',
    '입찰 공고>대시보드', '입찰 공고>공고 자동 수집']);   // 12-06 메뉴 개편
  assert.deepStrictEqual(by.plan, ['제안 준비>대시보드', '일정관리>주요 일정', '일정관리>기관별 일정','연관 업무>이사회 자료 작성', '연관 업무>기관 사업계획', '연관 업무>제안 준비이력']);   // 협약준비 task 21칸은 메뉴에서 삭제(11-24), 일정관리는 12-07, 12-08 통합
  assert.deepStrictEqual(by.manage, ['진행·작성>제안팀 구성·배정', '진행·작성>작업함',
    '진행·작성>공동 작성·버전 관리', '검토·제출>내부 검토 의견', '검토·제출>제안서 작업이력']);
  assert.deepStrictEqual(by.apprbox, ['>결재함']);
  assert.deepStrictEqual(by.relate, ['>입찰 결과 등록', '>협약 이력', '>협약 성과 관리']);
  assert.deepStrictEqual(by.tools, ['알림·소통>일정·마감 알림', '알림·소통>요청 이력·소통',
    '검색·AI>기관 아카이브 검색', '검색·AI>사내 업무 키워드 조회']);   // 12-18: AI 대화·지식 검색 → 기관 아카이브 검색 하나
  // 서버 키·view는 동결
  const keys = {};
  nav.CATEGORIES.forEach(function (c) { c.items.forEach(function (i) { if (i.key) keys[i.key + ':' + (i.view || '')] = c.id; }); });
  assert.strictEqual(keys['workflow:'], undefined);   // 12-11 메뉴 항목 삭제(서버 키 workflow 는 menu_rules 에 그대로)
  assert.strictEqual(keys['tasks:'], 'manage');
  assert.strictEqual(keys['chat:'], 'tools');
  assert.strictEqual(nav.CATEGORIES.filter(function (c) { return c.id === 'sys'; })[0].subs, undefined);
  assert.strictEqual(keys[nav.BANK_HOLDINGS_ID], 'scan');
  assert.strictEqual(keys['knowledge:'], undefined);   // 12-18 지식 검색 항목 삭제(서버 키 knowledge 는 menu_rules 에 그대로)
  assert.strictEqual(Object.keys(keys).length, 10);   // 12-18: 지식 검색 항목이 빠져 11 → 10
});

test('영업 계열 표시 순서: 정의 순서 고정, 시스템 관리 맨 아래, 중분류 안에서 구현이 위', function () {
  const built = nav.build(ALL_ON, { role: '영업팀' });
  assert.deepStrictEqual(ids(built), ['home', 'scan', 'plan', 'manage', 'relate', 'tools', 'apprbox', 'sys']);
  built.forEach(function (c) {
    const bySub = {};
    c.items.forEach(function (i) { (bySub[i.sub] = bySub[i.sub] || []).push(i); });
    Object.keys(bySub).forEach(function (s) {
      // front(목표/관심 기관 설정)는 같은 중분류의 맨 앞에 놓이므로 '구현 → 준비중' 순서 검사에서 뺀다
      const rest = bySub[s].filter(function (i) { return !i.front; });
      const firstSoon = rest.findIndex(function (i) { return i.soon; });
      if (firstSoon >= 0) rest.slice(firstSoon).forEach(function (i) { assert.strictEqual(i.soon, true, c.id + s); });
    });
  });
});

test('서버가 켠 키가 달라도 대분류 순서는 바뀌지 않는다', function () {
  const v = { map: false, workflow: false, chat: false, knowledge: true,
              tasks: false, approvals: false, admin: true };
  assert.deepStrictEqual(ids(nav.build(v, { role: '영업팀' })),
    ['plan', 'manage', 'sys']);   // map이 꺼지면 영업팀에게 기관·입찰 현황은 빈 묶음(공고 자동 수집은 전산팀만, 11-23). 12-21: 협약·관계 관리(협약 성과 관리가 map 키)·공통 도구(준비중은 관리자만, chat 꺼짐)도 빈 묶음
});

test('비영업 역할: 준비중이 숨겨지고 시스템 관리가 맨 아래', function () {
  assert.deepStrictEqual(ids(nav.build(ALL_ON, { role: '예산팀' })), ['scan', 'plan', 'manage', 'tools', 'apprbox', 'sys']);
  assert.deepStrictEqual(ids(nav.build(ALL_ON, { role: '전산팀' })), ['home', 'scan', 'plan', 'manage', 'relate', 'tools', 'apprbox', 'sys']);   // 전산팀은 시작화면을 본다(보기 전용, 11-19)·협약 성과 관리(11-20)로 relate도
});

test('이사회 자료 작성(12-15): 전산팀·전산팀장에게는 안 보이고 영업팀·예산팀·마스터에게는 보인다', function () {
  function hasBoard(ctx) {
    return nav.build(ALL_ON, ctx).some(function (c) {
      return c.items.some(function (i) { return i.id === 'soon:이사회 자료'; });
    });
  }
  assert.strictEqual(hasBoard({ role: '전산팀' }), false);
  assert.strictEqual(hasBoard({ role: '전산팀장' }), false);
  assert.strictEqual(hasBoard({ role: '전산팀장', grade: 'DEPT_HEAD' }), false);
  assert.strictEqual(hasBoard({ role: '영업팀' }), true);
  assert.strictEqual(hasBoard({ role: '예산팀' }), true);
  assert.strictEqual(hasBoard({ role: '전산팀', master: true }), true);
});

test('이사회 자료 작성: 영업 계열이 아니어도 tasks 조회 권한이 있으면 보이고, tasks가 꺼지면 영업팀 외에는 안 보인다', function () {
  function hasBoard(v, ctx) {
    return nav.build(v, ctx).some(function (c) {
      return c.items.some(function (i) { return i.id === 'soon:이사회 자료'; });
    });
  }
  const noTasks = Object.assign({}, ALL_ON, { tasks: false });
  assert.ok(!hasBoard(ALL_ON, { role: '전산팀' }));    // 12-15 전산 직원에게는 숨김
  assert.ok(!hasBoard(ALL_ON, { role: '전산팀장' }));
  assert.ok(hasBoard(ALL_ON, { role: '전산팀', master: true }));
  assert.ok(hasBoard(ALL_ON, { role: '예산팀' }));
  assert.ok(!hasBoard(noTasks, { role: '전산팀' }));
  assert.ok(!hasBoard(noTasks, { role: '예산팀' }));
  assert.ok(!hasBoard(GUEST, { role: '' }));
  // 영업팀은 기존대로(tasks 여부와 무관하게 보임)
  assert.ok(hasBoard(ALL_ON, { role: '영업팀' }));
  assert.ok(hasBoard(noTasks, { role: '영업팀' }));
  // 다른 준비중 항목은 영업 계열이 아니면 tasks가 있어도 안 보인다(예외: 이사회 부의, pending 키 항목,
  // 서버 map 키로 보이는 입찰 현황판·입찰 공고 현황 — 11-16 공고 현황도 타팀 공유, map 키 AND 영업·전산팀인 기관 사업계획 — 11-17,
  // 관리자 전용 공동 작성·내부 검토 의견, 작업함 권한으로 보는 제안서 확인)
  const ADMIN_ONLY = ['soon:공동 작성·버전 관리', 'soon:내부 검토 의견', 'soon:입찰 결과 등록', 'soon:협약 이력',
    'soon:일정·마감 알림', 'soon:요청 이력·소통', 'soon:사내 업무 키워드 조회'];   // 12-21 준비중 5개 추가
  const others = nav.build(ALL_ON, { role: '전산팀' }).reduce(function (n, c) {
    return n + c.items.filter(function (i) {
      return i.soon && !i.pending && ADMIN_ONLY.indexOf(i.id) < 0 && i.id !== 'soon:이사회 자료' && i.id !== nav.DASH_ID && i.id !== nav.NOTICE_ID && i.id !== nav.PLANS_ID && i.id !== nav.HOME_ID && i.id !== nav.RESULTS_ID && i.id !== nav.COLLECT_NOTICE_ID && i.id !== 'soon:최종 확인·제출' && i.id !== nav.PREP_ID;   // 12-15 제안 준비 대시보드는 전산도 본다(NEXT 200)
    }).length;
  }, 0);
  assert.strictEqual(others, 0);
});

test('준비중 항목의 실제 id(명시 id 또는 soon:라벨)는 정의 전체에서 유일하다', function () {
  const labels = [];
  nav.CATEGORIES.forEach(function (c) { c.items.forEach(function (i) { if (!i.key) labels.push(i.id || 'soon:' + i.label); }); });
  assert.strictEqual(new Set(labels).size, labels.length);
  assert.strictEqual(labels.length, 20);   // 12-08 일정관리 2항목(행사별 일정·기관별 일정). home 1·scan 3(목표/관심 기관 설정·대시보드·공고 자동 수집)·plan 3(12-06 기관 사업계획 이동)·manage 4·relate 3(협약 성과 관리 11-20)·tools 3
});

test('입찰 공고 현황: id는 soon:입찰 공고 현황 고정(NOTICE_ID), 배지 없음(실제 화면 — 11-16)', function () {
  assert.strictEqual(nav.NOTICE_ID, 'soon:입찰 공고 현황');
  const it = nav.CATEGORIES.filter(function (c) { return c.id === 'scan'; })[0].items
    .filter(function (i) { return i.id === nav.NOTICE_ID; })[0];
  assert.ok(it, 'NOTICE_ID 항목이 scan에 있다');
  assert.strictEqual(it.label, '대시보드');   // 옛 '입찰 공고 현황'(12-06 개편, id 고정)
  assert.strictEqual(it.sub, '입찰 공고');
  assert.strictEqual(it.withKey, 'map');   // 영업 계열 제한 없이 서버 map 키가 켜진 사람 전원(현황판과 같음)
  assert.ok(nav.build(ALL_ON, { role: '예산팀' }).some(function (c) { return c.items.some(function (i) { return i.id === nav.NOTICE_ID; }); }));
  assert.ok(!nav.build(Object.assign({}, ALL_ON, { map: false }), { role: '영업팀' }).some(function (c) { return c.items.some(function (i) { return i.id === nav.NOTICE_ID; }); }));
  assert.strictEqual(nav.badgeOf(it), '');
});

function allItems(ctx) {
  const out = [];
  nav.build(ALL_ON, ctx).forEach(function (c) { c.items.forEach(function (i) { out.push(i); }); });
  return out;
}

test('탭 이름 분리(12-11): 두 대시보드 메뉴 이름은 그대로, 열린 탭 이름은 tabLabel, 없으면 label', function () {
  const items = allItems({ role: '영업팀장' });
  const notice = items.filter(function (i) { return i.id === nav.NOTICE_ID; })[0];
  const prepIt = items.filter(function (i) { return i.id === nav.PREP_ID; })[0];
  assert.ok(notice && prepIt, '두 항목이 보인다');
  assert.strictEqual(notice.label, '대시보드');
  assert.strictEqual(prepIt.label, '대시보드');
  assert.strictEqual(notice.tabLabel, '입찰 공고 현황');
  assert.strictEqual(prepIt.tabLabel, '제안 준비 현황');
  assert.strictEqual(nav.openTab([], notice, null).tabs[0].label, '입찰 공고 현황');
  assert.strictEqual(nav.openTab([], prepIt, null).tabs[0].label, '제안 준비 현황');
  const plain = { id: 'soon:행사별 일정', label: '행사별 일정' };
  assert.strictEqual(nav.openTab([], plain, null).tabs[0].label, '행사별 일정');
});

test('nav.resumeOf(12-11): 열려 있는 다른 탭으로 돌아올 때만 true', function () {
  const tabs = [{ id: 'A', label: 'a' }, { id: 'B', label: 'b' }];
  assert.strictEqual(nav.resumeOf(tabs, 'A', 'B', false), true);
  assert.strictEqual(nav.resumeOf(tabs, 'A', 'A', false), false);
  assert.strictEqual(nav.resumeOf(tabs, 'C', 'B', false), false);
  assert.strictEqual(nav.resumeOf(tabs, 'A', 'B', true), false);
  assert.strictEqual(nav.resumeOf(null, 'A', null, false), false);
});

test('app.js 소스(12-11): 제목은 tabLabel, isResuming 노출, 머리 띠 제목은 fresh로 연다', function () {
  const src = require('fs').readFileSync(require('path').join(__dirname, '..', 'js', 'app.js'), 'utf8');
  assert.ok(src.indexOf('item.tabLabel || item.label') > 0);
  assert.ok(src.indexOf('app.isResuming = function') > 0);
  assert.ok(src.indexOf('openNavItem(item, true)') > 0);
});

test('badgeOf: 이사회 자료는 배지 없음, 준비중 항목은 "준비중"(F4)', function () {
  assert.strictEqual(nav.badgeOf({ soon: true, tag: '' }), '');
  assert.strictEqual(nav.badgeOf({ soon: true, tag: '준비중' }), '준비중');
  assert.strictEqual(nav.badgeOf({ soon: false }), '');
  assert.strictEqual(nav.badgeOf(null), '');
});

test('screenName: 이사회 자료는 tasks:board, 다른 준비중 화면은 기록하지 않고, 나머지는 그대로', function () {
  const B = 'soon:이사회 자료';
  assert.strictEqual(nav.screenName(B, B), 'tasks:board');
  assert.strictEqual(nav.screenName('soon:다른 화면', B), null);
  assert.strictEqual(nav.screenName('soon:이사회 자료', undefined), null);
  assert.strictEqual(nav.screenName('', B), null);
  assert.strictEqual(nav.screenName(null, B), null);
  assert.strictEqual(nav.screenName('map', B), 'map');
  assert.strictEqual(nav.screenName('admin:users', B), 'admin:users');
  assert.ok(/^[a-z]{2,20}(:[a-z_]{2,20})?$/.test(nav.screenName(B, B)));
});

test('제안팀 구성·배정: 영업팀·영업팀장·영업부장에게만 보이고 디자이너·마스터·타 팀에는 숨는다, 배지 없음, 고정 id', function () {
  function find(v, ctx) {
    const hit = [];
    nav.build(v, ctx).forEach(function (c) { c.items.forEach(function (i) { if (i.label === '제안팀 구성·배정') hit.push(i); }); });
    return hit[0] || null;
  }
  ['영업팀', '영업팀장', '영업부장'].forEach(function (role) {
    const it = find(ALL_ON, { role: role });
    assert.ok(it, role);
    assert.strictEqual(it.id, 'soon:제안팀');
    assert.strictEqual(nav.badgeOf(it), '');
  });
  // 서버 메뉴 키(approvals 등)가 꺼져도 영업팀에는 보인다(열람은 서버가 역할로 정한다)
  assert.ok(find(Object.assign({}, ALL_ON, { approvals: false, tasks: false, admin: false }), { role: '영업팀' }));
  // 숨김: 디자이너, 마스터(역할이 영업팀이어도), 타 팀, 역할 없음
  assert.strictEqual(find(ALL_ON, { role: '디자이너' }), null);
  assert.strictEqual(find(ALL_ON, { role: '영업팀', master: true }), null);
  assert.strictEqual(find(ALL_ON, { role: '전산팀', master: true }), null);
  ['전산팀', '예산팀', '예산팀장', ''].forEach(function (role) { assert.strictEqual(find(ALL_ON, { role: role }), null, role); });
  // 디자이너는 검토·제출의 제안서 확인을 본다
  assert.ok(items(nav.build(ALL_ON, { role: '디자이너' }), 'manage').some(function (i) { return i.id === 'soon:최종 확인·제출'; }));
  assert.ok(nav.roleIn(nav.TEAM_ROLES, { role: ' 영업팀 ' }));
  assert.ok(!nav.roleIn(nav.TEAM_ROLES, undefined));
});

test('제안팀 구성·배정: 영업팀·디자이너 모두 제안서 작성·관리 소제목 유지(검토·제출이 한 항목이어도 soloSubs, showSubs)', function () {
  const built = nav.build(ALL_ON, { role: '영업팀' });
  assert.strictEqual(built.filter(function (c) { return c.id === 'manage'; })[0].showSubs, true);
  const designer = nav.build(ALL_ON, { role: '디자이너' });
  assert.strictEqual(designer.filter(function (c) { return c.id === 'manage'; })[0].showSubs, true);   // 검토·제출은 제안서 확인 하나(soloSubs)
});

// ── 메뉴 재편(NEXT 69): 추가 검증 ─────────────────────────────────────────
test('재편으로 지운 7개 라벨은 정의 어디에도 없다', function () {
  const removed = ['협약 대상 선정', '배점표 확인 검색', '기관 공식 질의', '팀 간 지원 요청',
                   '협약 등록·이행 관리', '영업 메모·활동 이력', '탈락 기관 대응'];
  const labels = [];
  nav.CATEGORIES.forEach(function (c) { c.items.forEach(function (i) { labels.push(i.label); }); });
  removed.forEach(function (l) { assert.ok(labels.indexOf(l) < 0, l); });
  assert.ok(!nav.CATEGORIES.some(function (c) { return c.id === 'write'; }));
});

test('PREP_ID: soon:사전준비로 고정, 영업 추진 준비(plan)의 제안 준비 현황(옛 제안서 사전준비 프로세스)에 붙는다', function () {
  assert.strictEqual(nav.PREP_ID, 'soon:사전준비');
  const built = nav.build(ALL_ON, { role: '영업팀' });
  const it = items(built, 'plan').filter(function (i) { return i.id === nav.PREP_ID; })[0];
  assert.ok(it);
  assert.strictEqual(it.label, '대시보드');
  assert.strictEqual(it.sub, '제안 준비');
  assert.strictEqual(nav.categoryOf(built, nav.PREP_ID), 'plan');
});

test('제안서 작업이력(옛 제안서 확인)은 배지 없이 기존 ID로 열리며 영업·전산·디자이너에게 표시된다', function () {
  function find(role, visible) {
    return nav.build(visible || ALL_ON, { role: role }).flatMap(function (c) { return c.items; })
      .find(function (item) { return item.label === '제안서 작업이력'; });
  }
  ['영업팀', '영업팀장', '영업부장', '임원', '전산팀', '전산팀장', '디자이너'].forEach(function (role) {   // 임원(대표·본부장) 추가: 12-14 qa P3-5
    const it = find(role);
    assert.strictEqual(it.id, 'soon:최종 확인·제출', role);
    assert.strictEqual(nav.badgeOf(it), '', role);
  });
  ['예산팀', '예산팀장', ''].forEach(function (role) {
    assert.strictEqual(find(role), undefined, role);
  });
  const noTasks = Object.assign({}, ALL_ON, { tasks: false });
  ['전산팀', '전산팀장', '디자이너'].forEach(function (role) {
    assert.strictEqual(find(role, noTasks), undefined, role);
  });
  assert.ok(find('영업부장', noTasks));
});

test('plan·manage의 중분류(subs) 정의와 협약·관계 관리의 평평한 구조', function () {
  const by = {};
  nav.CATEGORIES.forEach(function (c) { by[c.id] = c; });
  assert.deepStrictEqual(by.plan.subs, ['제안 준비', '일정관리', '연관 업무']);   // 12-07: 일정관리(임원·영업부장 전용, 순서 고정 소제목)
  assert.deepStrictEqual(by.plan.fixedSubs, ['일정관리']);
  assert.strictEqual(by.plan.soloSubs, true);   // 항목 하나씩인 소제목도 그린다(11-27)
  assert.deepStrictEqual(by.manage.subs, ['진행·작성', '검토·제출']);   // 결재함 머리 띠로(11-23)
  assert.strictEqual(by.relate.subs, undefined);
  assert.deepStrictEqual(by.relate.items.map(function (i) { return i.label; }), ['입찰 결과 등록', '협약 이력', '협약 성과 관리']);
});

// qa 69 후속: 실서버 키 조합·경계값·줄바꿈 CSS 고정
test('영업부장(작업함 키 없음): 진행·작성 소분류에 제안팀과 읽기 전용 작업함(12-12)이 남아 소제목 유지', function () {
  const built = nav.build({ map: true, workflow: true, approvals: true, chat: true }, { role: '영업부장' });
  const manage = built.filter(function (c) { return c.id === 'manage'; })[0];
  assert.strictEqual(manage.showSubs, true);
  assert.deepStrictEqual(manage.items.filter(function (i) { return i.sub === '진행·작성'; }).map(function (i) { return i.id; }),
    ['soon:제안팀', 'tasks']);   // 영업부장·임원은 서버 tasks 키 없이도 작업함을 읽기 전용으로 본다
});

test('디자이너는 작업함·제안서 확인만 있어도 소제목 유지', function () {
  const built = nav.build(Object.assign({}, ALL_ON, { workflow: false }), { role: '디자이너' });
  assert.strictEqual(built.filter(function (c) { return c.id === 'manage'; })[0].showSubs, true);
});

test('제안서 작성·관리 역할별 노출: 공동 작성·내부 검토 의견은 관리자만, 제안서 확인은 영업·전산·디자이너', function () {
  function manage(ctx) { return nav.build(ALL_ON, ctx).filter(function (c) { return c.id === 'manage'; })[0]; }
  function labels(ctx) { return manage(ctx).items.map(function (i) { return i.label; }); }
  assert.deepStrictEqual(labels({ role: '전산팀', master: true }),
    ['작업함', '공동 작성·버전 관리', '내부 검토 의견']);
  ['전산팀', '전산팀장'].forEach(function (role) {
    assert.deepStrictEqual(labels({ role: role }), ['작업함', '공동 작성·버전 관리', '제안서 작업이력', '내부 검토 의견'], role);
  });
  assert.deepStrictEqual(labels({ role: '영업팀' }), ['제안팀 구성·배정', '작업함', '제안서 작업이력']);
  assert.deepStrictEqual(labels({ role: '디자이너' }), ['작업함', '제안서 작업이력']);
  [{ role: '', master: true }, { role: '전산팀' }, { role: '전산팀장' }, { role: '영업팀' }, { role: '디자이너' }].forEach(function (ctx) {
    assert.strictEqual(manage(ctx).showSubs, true, ctx.role || '마스터');
    manage(ctx).items.filter(function (i) { return i.label === '공동 작성·버전 관리' || i.label === '내부 검토 의견'; })
      .forEach(function (i) { assert.strictEqual(nav.badgeOf(i), '준비중', i.label); });
  });
});

test('영업팀: 영업추진 준비는 소제목 2개(제안 준비 › 대시보드, 연관 업무 › 이사회 자료 작성·기관 사업계획)를 그린다 (11-27, 12-06)', function () {
  const plan = nav.build(ALL_ON, { role: '영업팀' }).filter(function (c) { return c.id === 'plan'; })[0];
  assert.deepStrictEqual(plan.items.map(function (i) { return i.sub + '>' + i.label; }),
    ['제안 준비>대시보드', '일정관리>주요 일정', '연관 업무>이사회 자료 작성', '연관 업무>기관 사업계획', '연관 업무>제안 준비이력']);   // 12-08: 영업팀원은 일정관리 아래 주요 일정 하나만
  assert.strictEqual(plan.showSubs, true);
  assert.deepStrictEqual(plan.items.map(function (i) { return i.id; }), [nav.PREP_ID, nav.EXEC_EVENTS_ID, nav.BOARD_ID, nav.PLANS_ID, nav.HISTORY_PREP_ID]);
});

test('제안 준비 대시보드(12-15 NEXT 200): 전산팀·전산팀장에게도 늘 보이고 소제목 제안 준비·연관 업무가 함께 그려진다, 이사회 자료 작성은 없다', function () {
  ['전산팀', '전산팀장'].forEach(function (role) {
    const plan = nav.build(ALL_ON, { role: role }).filter(function (c) { return c.id === 'plan'; })[0];
    assert.deepStrictEqual(plan.items.map(function (i) { return i.sub + '>' + i.label; }), ['제안 준비>대시보드', '연관 업무>기관 사업계획'], role);
    assert.strictEqual(plan.showSubs, true, role + ': 소제목 둘이 함께');
    assert.strictEqual(plan.items[0].id, nav.PREP_ID, role);
  });
  const head = nav.build(ALL_ON, { role: '전산팀장', grade: 'DEPT_HEAD' }).filter(function (c) { return c.id === 'plan'; })[0];
  assert.deepStrictEqual(head.items.map(function (i) { return i.sub + '>' + i.label; }), ['제안 준비>대시보드', '일정관리>주요 일정', '연관 업무>기관 사업계획'], '부장급 전산팀장');
  // 서버 map 키와 무관하게 보인다(영업 3역할과 같다) — 배정 건이 없어도 메뉴는 늘 보인다
  const noMap = nav.build(Object.assign({}, ALL_ON, { map: false }), { role: '전산팀' }).filter(function (c) { return c.id === 'plan'; })[0];
  assert.ok(noMap.items.some(function (i) { return i.id === nav.PREP_ID; }));
  // 영업 3역할은 그대로, 디자이너·예산팀은 여전히 못 본다
  ['영업팀', '영업팀장', '영업부장'].forEach(function (role) {
    assert.ok(items(nav.build(ALL_ON, { role: role }), 'plan').some(function (i) { return i.id === nav.PREP_ID; }), role);
  });
  ['디자이너', '예산팀', '예산팀장', ''].forEach(function (role) {
    assert.ok(!items(nav.build(ALL_ON, { role: role }), 'plan').some(function (i) { return i.id === nav.PREP_ID; }), role || '역할 없음');
  });
});

test('디자이너·마스터: 대시보드가 없어 연관 업무(이사회 자료 작성·기관 사업계획)만이면 소제목 없음 (11-27, 12-06)', function () {
  [{ role: '디자이너' }, { master: true }].forEach(function (ctx) {
    const plan = nav.build(ALL_ON, ctx).filter(function (c) { return c.id === 'plan'; })[0];
    assert.deepStrictEqual(plan.items.map(function (i) { return i.id; }), ['soon:이사회 자료', nav.PLANS_ID]);
    assert.strictEqual(plan.showSubs, false);
  });
});

test('재무(예산)팀: 영업추진 준비에는 이사회 자료 작성 하나만, 소제목 없음', function () {
  const plan = nav.build(ALL_ON, { role: '예산팀' }).filter(function (c) { return c.id === 'plan'; })[0];
  assert.deepStrictEqual(plan.items.map(function (i) { return i.id; }), ['soon:이사회 자료']);
  assert.strictEqual(plan.showSubs, false);
});

test('사이드바 라벨은 말줄임 대신 어절 단위 줄바꿈(index.html CSS)', function () {
  const html = require('fs').readFileSync(require('path').join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(/\.nav-item \.nav-label \{[^}]*white-space:normal[^}]*word-break:keep-all/.test(html));
});

test('기관 사업계획: map 키 AND 영업팀·전산팀 소속(디자이너·마스터 포함)에게만, 예산팀 제외 (11-17)', function () {
  function has(v, ctx) {
    return nav.build(v, ctx).some(function (c) {
      return c.items.some(function (i) { return i.id === nav.PLANS_ID; });
    });
  }
  ['영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장'].forEach(function (role) {
    assert.ok(has(ALL_ON, { role: role }), role);
  });
  assert.ok(has(ALL_ON, { role: '전산팀', master: true }));
  assert.ok(has(ALL_ON, { role: '예산팀', master: true }));   // 마스터는 팀 무관
  ['예산팀', '예산팀장', ''].forEach(function (role) {
    assert.ok(!has(ALL_ON, { role: role }), role);
  });
  // map 키가 꺼지면 팀이 맞아도 숨긴다(서버가 403을 내는 사람에게 메뉴를 보이지 않는다)
  const noMap = Object.assign({}, ALL_ON, { map: false });
  ['영업팀', '디자이너', '전산팀', '전산팀장'].forEach(function (role) {
    assert.ok(!has(noMap, { role: role }), role);
  });
  assert.ok(!has(noMap, { role: '전산팀', master: true }));
});

test('nav.teamIn 경계: 공백 낀 소속은 보이고, 다른 팀·직급만 있는 역할·ctx 없음은 숨긴다 (11-17)', function () {
  const T = ['영업', '전산'];
  assert.strictEqual(nav.teamIn(T, { role: ' 전산팀 ' }), true);      // trim 후 전산
  assert.strictEqual(nav.teamIn(T, { role: '디자이너' }), true);      // 디자이너는 영업팀 소속
  assert.strictEqual(nav.teamIn(T, { role: '재무팀' }), false);       // 목록에 없는 팀
  assert.strictEqual(nav.teamIn(T, { role: '본부장' }), false);       // 접미사 규칙에 안 걸리는 직급
  assert.strictEqual(nav.teamIn(T, { role: '' }), false);
  assert.strictEqual(nav.teamIn(T, undefined), false);                 // ctx 없음
  assert.strictEqual(nav.teamIn(T, { role: '예산팀', master: true }), true);   // 마스터는 통과
  function hasPlans(v, ctx) {
    return nav.build(v, ctx).some(function (c) { return c.items.some(function (i) { return i.id === nav.PLANS_ID; }); });
  }
  assert.ok(hasPlans(ALL_ON, { role: ' 전산팀 ' }));
  assert.ok(!hasPlans(ALL_ON, { role: '재무팀' }));
  assert.ok(!hasPlans(ALL_ON, { role: '본부장' }));
  assert.ok(!hasPlans(ALL_ON));                                        // ctx 없음(nav.build(ALL_ON))
});

test('기관 사업계획: 전산팀은 기관 입찰 현황에 대시보드·공고 자동 수집·목표/관심 기관 설정·은행별 선정 현황이, 영업추진 준비에 기관 사업계획이 보이고 다른 준비중은 없다', function () {
  const built = nav.build(ALL_ON, { role: '전산팀' });
  assert.deepStrictEqual(items(built, 'scan').map(function (i) { return i.label; }),
    ['대시보드', '예상 공고현황', '공고 자동 수집', '목표/관심 기관 설정', '은행별 선정 현황']);
  assert.ok(items(built, 'plan').some(function (i) { return i.id === nav.PLANS_ID; }));
  assert.strictEqual(nav.PLANS_ID, 'soon:기관 사업계획');
});

test('시작화면 고정 탭: pin을 명시해 보관해도 맨 앞에 붙는다(ensureHomeTab 경로, 반환 activeId는 app이 쓰지 않는다)', function () {
  const home = { id: nav.HOME_ID, label: '시작화면' };
  const r = nav.openTab([{ id: 'map', label: '전국 지도' }], home, 'map', undefined, nav.HOME_ID);
  assert.deepStrictEqual(r.tabs.map(function (t) { return t.id; }), [nav.HOME_ID, 'map']);
});

test('시작화면 고정 탭: 맨 앞에 붙고 개수 제한(10)에 세지 않으며 닫을 수 없다', function () {
  const home = { id: nav.HOME_ID, label: '시작화면' };
  let r = nav.openTab([{ id: 'map', label: '전국 지도' }], home, 'map');
  assert.deepStrictEqual(r.tabs.map(function (t) { return t.id; }), [nav.HOME_ID, 'map']);
  assert.strictEqual(r.activeId, nav.HOME_ID);
  let tabs = [];
  for (let i = 0; i < 10; i += 1) tabs = nav.openTab(tabs, { id: 't' + i, label: 'T' + i }, null).tabs;
  assert.strictEqual(nav.openTab(tabs, { id: 'x', label: 'X' }, 't0').full, true);   // 일반 탭은 10개까지
  r = nav.openTab(tabs, home, 't0');                                                  // 가득 차도 시작화면은 열린다
  assert.strictEqual(r.full, false); assert.strictEqual(r.tabs[0].id, nav.HOME_ID); assert.strictEqual(r.tabs.length, 11);
  assert.strictEqual(nav.openTab(r.tabs, { id: 'x', label: 'X' }, nav.HOME_ID).full, true);   // 시작화면이 있어도 일반 탭 한도는 10
  assert.strictEqual(nav.openTab(r.tabs, home, 't3').activeId, nav.HOME_ID);          // 이미 있으면 활성만 옮김
  assert.strictEqual(nav.closeTab(r.tabs, nav.HOME_ID, nav.HOME_ID).tabs.length, 11);  // 닫기 거부
  assert.strictEqual(nav.closeTab(r.tabs, nav.HOME_ID, 't0').activeId, 't0');
});

test('시작화면: headOnly 표시, 역할 목록은 한 곳(HOME_ROLES ⊇ VIEW_ONLY_ROLES), 보기 전용은 전산팀·전산팀장뿐', function () {
  assert.strictEqual(nav.build(ALL_ON, { role: '영업팀' })[0].headOnly, true);
  ['전산팀', '전산팀장'].forEach(function (r) {
    assert.strictEqual(nav.isViewOnly({ role: r }), true, r);
    assert.strictEqual(nav.isHomeRole({ role: r }), true, r);
    assert.strictEqual(nav.build(ALL_ON, { role: r })[0].id, 'home', r);
  });
  nav.VIEW_ONLY_ROLES.forEach(function (r) { assert.ok(nav.isHomeRole({ role: r }), r); });
  ['영업팀', '영업팀장', '영업부장', '예산팀', '예산팀장', ''].forEach(function (r) { assert.strictEqual(nav.isViewOnly({ role: r }), false, r || '(없음)'); });
  assert.strictEqual(nav.isViewOnly({ role: '전산팀', master: true }), false);
  const built = nav.build(ALL_ON, { role: '예산팀' });
  assert.deepStrictEqual(nav.pruneTabs([{ id: nav.HOME_ID }, { id: 'map' }], built).map(function (t) { return t.id; }), ['map']);   // 대상이 아닌 계정으로 바뀌면 시작화면 탭이 걷힌다
  assert.strictEqual(nav.homeItemId(nav.build(ALL_ON, { role: '영업팀' }), nav.HOME_ID, [{ id: nav.HOME_ID }, { id: 'map' }], { role: '영업팀' }), null);   // 이미 시작화면
});

test('공고 자동 수집: 전산팀·전산팀장·관리자(마스터)에게만 보이고 준비중 배지, 그 밖(영업 계열·디자이너·재무·역할 없음)은 숨김(11-23)', function () {
  function find(ctx) {
    const hit = [];
    nav.build(ALL_ON, ctx).forEach(function (c) { c.items.forEach(function (i) { if (i.id === nav.COLLECT_NOTICE_ID) hit.push(i); }); });
    return hit[0] || null;
  }
  assert.strictEqual(nav.COLLECT_NOTICE_ID, 'soon:공고 자동 수집');
  ['전산팀', '전산팀장'].forEach(function (r) {
    const it = find({ role: r });
    assert.ok(it, r);
    assert.strictEqual(it.sub, '입찰 공고');
    assert.strictEqual(nav.badgeOf(it), '준비중');
  });
  ['영업팀', '영업팀장', '영업부장', '디자이너', '예산팀', '예산팀장', ''].forEach(function (r) {
    assert.strictEqual(find({ role: r }), null, r);
  });
  assert.ok(find({ role: '전산팀', master: true }), '관리자에게도 보인다(사용자 11-23)');
  assert.ok(find({ role: '', master: true }), '관리자는 역할과 무관하게 보인다');
});

test('기관 입찰 현황 소제목: 입찰 공고 → 기관 선정 → 보유 현황 순(12-06 개편), 항목이 하나뿐인 소제목도 켜진다(soloSubs, 11-23)', function () {
  const built = nav.build(ALL_ON, { role: '영업팀' });
  const scan = built.filter(function (c) { return c.id === 'scan'; })[0];
  assert.strictEqual(scan.showSubs, true);
  assert.deepStrictEqual(scan.items.map(function (i) { return i.sub + '>' + i.label; }),
    ['입찰 공고>대시보드', '입찰 공고>예상 공고현황', '기관 선정>목표/관심 기관 설정', '보유 현황>은행별 선정 현황']);
  const map = scan.items.filter(function (i) { return i.id === 'map'; })[0];
  assert.strictEqual(map.key, 'map');
  assert.strictEqual(map.label, '예상 공고현황');
  assert.strictEqual(scan.items.filter(function (i) { return i.id === 'map:holdings'; })[0].label, '은행별 선정 현황');
  assert.strictEqual(nav.build(ALL_ON, { role: '예산팀' }).filter(function (c) { return c.id === 'plan'; })[0].showSubs, false);
});

// ── 12-06 메뉴 개편: 입찰 공고 → 기관 선정 → 보유 현황. id·key·권한 판정은 그대로 ──
function scanLabels(ctx, v) {
  return items(nav.build(v || ALL_ON, ctx), 'scan').map(function (i) { return i.label; });
}
function sameSet(a, b) { assert.deepStrictEqual(a.slice().sort(), b.slice().sort()); }

test('기관 입찰 현황 순서(12-06): 영업팀·팀장·부장은 대시보드 → 목표/관심 기관 설정 → 은행별 선정 현황, 공고 자동 수집은 없다', function () {
  ['영업팀', '영업팀장', '영업부장'].forEach(function (role) {
    assert.deepStrictEqual(scanLabels({ role: role }),
      ['대시보드', '예상 공고현황', '목표/관심 기관 설정', '은행별 선정 현황'], role);
  });
});

test('기관 입찰 현황 순서(12-06): 전산팀·전산팀장·관리자만 공고 자동 수집이 입찰 공고 소제목 끝에 더 보인다', function () {
  const want = ['대시보드', '예상 공고현황', '공고 자동 수집', '목표/관심 기관 설정', '은행별 선정 현황'];
  assert.deepStrictEqual(scanLabels({ role: '전산팀' }), want);
  assert.deepStrictEqual(scanLabels({ role: '전산팀장' }), want);
  assert.deepStrictEqual(scanLabels({ role: '', master: true }), want);
});

test('기관 입찰 현황: 디자이너·재무·역할 없음도 같은 지도 항목을 쓴다', function () {
  const expected = ['목표/관심 기관 설정', '예상 공고현황', '은행별 선정 현황', '대시보드'];
  sameSet(scanLabels({ role: '디자이너' }), expected);
  ['예산팀', '예산팀장'].forEach(function (role) { sameSet(scanLabels({ role: role }), expected); });
  sameSet(scanLabels({ role: '' }, GUEST), expected);
  assert.deepStrictEqual(scanLabels({ role: '' }, GUEST), ['대시보드', '예상 공고현황', '목표/관심 기관 설정', '은행별 선정 현황']);
});

test('작업함 읽기 전용(12-12, NEXT 163): 영업부장·임원은 서버 tasks 키가 꺼져도 작업함이 보이고 영업팀·마스터는 그대로 숨는다', function () {
  const off = { map: true, tasks: false };
  function has(ctx) { return nav.build(off, ctx).some(function (c) { return c.items.some(function (i) { return i.key === 'tasks'; }); }); }
  assert.strictEqual(has({ role: '임원' }), true);
  assert.strictEqual(has({ role: '영업부장' }), true);
  assert.strictEqual(has({ role: '영업팀' }), false);
  assert.strictEqual(has({ role: '임원', master: true }), false);
  assert.deepStrictEqual(nav.TASKS_VIEWER_ROLES, ['영업부장', '임원']);
  // qa F6: /menus 응답을 못 받았거나 file:// 이면(menusKnown === false) 우회도 닫는다. 값이 없으면 응답을 받은 것으로 본다.
  assert.strictEqual(has({ role: '임원', menusKnown: false }), false);
  assert.strictEqual(has({ role: '영업부장', menusKnown: false }), false);
  assert.strictEqual(has({ role: '영업부장', menusKnown: true }), true);
  assert.ok(fs.readFileSync(path.join(__dirname, '..', 'js', 'app.js'), 'utf8').indexOf('menusKnown = !!menus && !!serverMode') > 0);
});

test('기관 입찰 현황(12-06): 소제목 순서·목표/관심 기관 설정 소속·고정 id', function () {
  const scanDef = nav.CATEGORIES.filter(function (c) { return c.id === 'scan'; })[0];
  assert.deepStrictEqual(scanDef.subs, ['입찰 공고', '기관 선정', '보유 현황']);
  assert.strictEqual(nav.DASH_ID, 'soon:현황판');
  assert.strictEqual(nav.NOTICE_ID, 'soon:입찰 공고 현황');
  const dash = scanDef.items.filter(function (i) { return i.id === nav.DASH_ID; })[0];
  assert.strictEqual(dash.label, '목표/관심 기관 설정');
  assert.strictEqual(dash.sub, '기관 선정');
  assert.strictEqual(dash.withKey, 'map');
  assert.strictEqual(dash.front, true);
  const notice = scanDef.items.filter(function (i) { return i.id === nav.NOTICE_ID; })[0];
  assert.strictEqual(notice.front, true);   // 같은 소제목의 준비중 항목(공고 자동 수집)보다 앞
  const map = scanDef.items.filter(function (i) { return i.key === 'map'; })[0];
  assert.strictEqual(map.sub, '입찰 공고');   // 12-12: 예상 공고현황
  assert.strictEqual(scanDef.items.filter(function (i) { return i.view === 'holdings'; })[0].sub, '보유 현황');
  assert.ok(!scanDef.items.some(function (i) { return i.key === 'regions' || i.id === nav.PLANS_ID; }));   // 전국 지역별 삭제·기관 사업계획 이동
  // 소제목마다 한 묶음으로 이어진다(app.drawNav가 sub가 바뀔 때 묶음을 나눈다 — 같은 sub가 흩어지면 소제목이 두 번 그려진다)
  const subs = items(nav.build(ALL_ON, { role: '전산팀' }), 'scan').map(function (i) { return i.sub; });
  assert.deepStrictEqual(subs.filter(function (s, n) { return n === 0 || subs[n - 1] !== s; }), ['입찰 공고', '기관 선정', '보유 현황']);
});

// ── 경계: map 키만 꺼지면 map에 매인 항목(목표/관심 기관 설정·대시보드·은행별 선정)이 빠지고 공고 자동 수집(역할 판정)만 남는다 ──
function mapOff() { return Object.assign({}, ALL_ON, { map: false }); }
function scanSubs(built) {
  const c = built.filter(function (x) { return x.id === 'scan'; })[0];
  const seq = c.items.map(function (i) { return i.sub; });
  return { showSubs: c.showSubs, order: seq.filter(function (s, n) { return n === 0 || seq[n - 1] !== s; }) };
}

test('기관 입찰 현황 경계(12-06): map 키가 꺼진 영업팀은 기관 입찰 현황 대분류 자체가 없다', function () {
  assert.ok(!ids(nav.build(mapOff(), { role: '영업팀' })).includes('scan'));
});

test('기관 입찰 현황 경계(12-06): map 키가 꺼진 전산팀은 공고 자동 수집 하나, 소제목 없음', function () {
  const built = nav.build(mapOff(), { role: '전산팀' });
  assert.deepStrictEqual(scanLabels({ role: '전산팀' }, mapOff()), ['공고 자동 수집']);
  assert.strictEqual(scanSubs(built).showSubs, false);
});

test('기관 입찰 현황 경계(12-06): map 키가 꺼진 마스터도 공고 자동 수집만', function () {
  assert.deepStrictEqual(scanLabels({ role: '', master: true }, mapOff()), ['공고 자동 수집']);
});

test('기관 입찰 현황 경계(12-06): 역할 없음(GUEST)은 소제목 입찰 공고 → 기관 선정 → 보유 현황을 그린다(항목 하나씩이어도 soloSubs)', function () {
  const s = scanSubs(nav.build(GUEST, { role: '' }));
  assert.strictEqual(s.showSubs, true);
  assert.deepStrictEqual(s.order, ['입찰 공고', '기관 선정', '보유 현황']);
});

test('기관 입찰 현황 경계(11-29): 시험이 쓰는 ALL_ON은 복사본만 바꾼다(원본 map 유지)', function () {
  mapOff();
  assert.strictEqual(ALL_ON.map, true);
});

test('일정관리 소제목: 모든 직급이 \'주요 일정\' — 대표·본부장·영업부장은 뒤에 기관별 일정이 붙는다(12-11)', function () {
  ['임원', '영업부장'].forEach(function (role) {
    const plan = nav.build({ map: true }, { role: role }).filter(function (c) { return c.id === 'plan'; })[0];   // map 키만(이사회 자료 작성 등 tasks 항목 없음) — 일정관리가 유일한 소제목
    const sched = plan.items.filter(function (i) { return i.sub === '일정관리'; });
    assert.deepStrictEqual(sched.map(function (i) { return i.label; }), ['주요 일정', '기관별 일정'], role);
    assert.strictEqual(plan.showSubs, true, role + ': 소제목 일정관리가 보인다');
  });
  const exec = nav.build({ map: true }, { role: '임원' }).filter(function (c) { return c.id === 'plan'; })[0];
  assert.deepStrictEqual(exec.items.map(function (i) { return i.sub; }), ['일정관리', '일정관리', '연관 업무']);
  // 영업팀원·영업팀장은 일정관리 아래 주요 일정 하나만(서버 manageViewer = 쓰기 후보 영업 3역할 + 대표·본부장)
  ['영업팀', '영업팀장'].forEach(function (role) {
    const sales = nav.build({ map: true }, { role: role }).filter(function (c) { return c.id === 'plan'; })[0];
    assert.deepStrictEqual(sales.items.filter(function (i) { return i.sub === '일정관리'; }).map(function (i) { return [i.id, i.label]; }), [[nav.EXEC_EVENTS_ID, '주요 일정']], role);
    assert.strictEqual(sales.showSubs, true, role);
  });
  ['디자이너', '전산팀', '전산팀장', '예산팀', '예산팀장', ''].forEach(function (role) {
    const c = nav.build(ALL_ON, { role: role }).filter(function (x) { return x.id === 'plan'; })[0];
    assert.ok(!c || !c.items.some(function (i) { return i.id === nav.EXEC_EVENTS_ID; }), role || '(역할 없음)');
  });
  assert.ok(!nav.build(ALL_ON, { role: '임원', master: true }).some(function (c) { return c.items.some(function (i) { return i.id === nav.EXEC_EVENTS_ID; }); }), '마스터는 서버가 막는다');
  assert.ok(!nav.build({ map: false }, { role: '영업팀' }).some(function (c) { return c.items.some(function (i) { return i.id === nav.EXEC_EVENTS_ID; }); }), 'map 키 꺼짐');
});

test('주요 일정: IT 부장(역할 전산팀장 + 부장급)에게만 더 보인다 — IT 팀장·타 역할·마스터는 그대로(12-13)', function () {
  const has = function (ctx) { return nav.build(ALL_ON, ctx).some(function (c) { return c.items.some(function (i) { return i.id === nav.EXEC_EVENTS_ID; }); }); };
  assert.strictEqual(has({ role: '전산팀장', grade: 'DEPT_HEAD' }), true, '결재 등급 부장급');
  assert.strictEqual(has({ role: '전산팀장', title: '부장' }), true, '직위 부장');
  assert.strictEqual(has({ role: '전산팀장', grade: 'TEAM_LEAD', title: '팀장' }), false, 'IT 팀장');
  assert.strictEqual(has({ role: '전산팀장' }), false, '등급 정보 없음');
  assert.strictEqual(has({ role: '전산팀', grade: 'DEPT_HEAD' }), false, '역할이 전산팀장이 아니면 등급만으로 열지 않는다');
  assert.strictEqual(has({ role: '전산팀장', grade: 'DEPT_HEAD', master: true }), false, '마스터는 서버가 막는다');
  assert.strictEqual(nav.build({ map: false }, { role: '전산팀장', grade: 'DEPT_HEAD' }).some(function (c) { return c.items.some(function (i) { return i.id === nav.EXEC_EVENTS_ID; }); }), false, 'map 키 꺼짐');
});

test('dropSeedTab: 자동으로 심긴 탭만 걷어 낸다(고정 탭·빈 seed·없는 id는 그대로, 원본은 바꾸지 않는다)', function () {
  const tabs = [{ id: 'soon:시작화면' }, { id: 'map' }];
  assert.deepStrictEqual(nav.dropSeedTab(tabs, 'map', 'soon:시작화면'), [{ id: 'soon:시작화면' }]);
  assert.deepStrictEqual(tabs, [{ id: 'soon:시작화면' }, { id: 'map' }], '원본 불변');
  const one = [{ id: 'map' }];
  const same = nav.dropSeedTab(one, null, null);
  assert.deepStrictEqual(same, one);
  assert.notStrictEqual(same, one, '복사본');
  assert.deepStrictEqual(nav.dropSeedTab([{ id: 'map' }], 'map', 'map'), [{ id: 'map' }], '고정 탭은 그대로');
  assert.deepStrictEqual(nav.dropSeedTab([{ id: 'a' }], 'map', null), [{ id: 'a' }]);
});
