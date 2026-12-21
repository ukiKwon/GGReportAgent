const test = require('node:test');
const assert = require('node:assert');
const admin = require('../js/admin.js');

// 권한 관리 (계획 I Task 7) — 전산팀이 역할×메뉴를 켜고 끈다.

const PAYLOAD = {
  menus: [
    { key: 'map', label: '전국 지도', server_only: false },
    { key: 'approvals', label: '결재함', server_only: true },
    { key: 'admin', label: '권한관리', server_only: true },
  ],
  roles: {
    '영업팀': { map: true, approvals: false, admin: false },
    '전산팀': { map: true, approvals: false, admin: true },
  },
};

test('grid: 역할 행 × 메뉴 열로 편다', function () {
  const g = admin.grid(PAYLOAD);
  assert.deepStrictEqual(g.menus.map(function (m) { return m.key; }), ['map', 'approvals', 'admin']);
  assert.deepStrictEqual(g.rows.map(function (r) { return r.role; }), ['영업팀', '전산팀']);
  assert.strictEqual(g.rows[1].cells.admin, true);
});

test('grid: 빈 입력도 안전하다', function () {
  assert.deepStrictEqual(admin.grid(null), { menus: [], rows: [] });
});

test('diff: 바뀐 것만 보낸다', function () {
  // 전체를 덮어쓰면 두 사람이 같은 화면을 열었을 때 나중 저장이 상대 변경을 지운다.
  const after = { '영업팀': { map: true, approvals: true, admin: false },
                  '전산팀': { map: true, approvals: false, admin: true } };
  assert.deepStrictEqual(admin.diff(PAYLOAD.roles, after),
    [{ role: '영업팀', menu: 'approvals', enabled: true }]);
});

test('diff: 바뀐 게 없으면 빈 배열', function () {
  assert.deepStrictEqual(admin.diff(PAYLOAD.roles, PAYLOAD.roles), []);
});

test('lockCheck: 권한관리를 아무도 못 보게 되면 막는다', function () {
  // 서버도 400으로 막지만, 저장을 누르기 전에 화면에서 먼저 알려준다.
  const locked = { '영업팀': { admin: false }, '전산팀': { admin: false } };
  assert.ok(admin.lockCheck(locked));
  assert.strictEqual(admin.lockCheck({ '전산팀': { admin: true } }), '');
});

test('lockCheck: 담당자를 바꾸는 것은 정상이다', function () {
  const moved = { '영업팀': { admin: true }, '전산팀': { admin: false } };
  assert.strictEqual(admin.lockCheck(moved), '');
});

// ── 시스템 관리(사용자·권한·메뉴·접근 이력) 순수 규칙 ──────────────────────────

const nav = require('../js/nav.js');

test('isEmpNo / userFormError: 사번은 숫자 7자리, 이름·역할 필수', function () {
  assert.strictEqual(admin.isEmpNo('8203417'), true);
  ['820341', '82034178', '82034a7', '', null, "1234567' OR '1"].forEach(function (v) {
    assert.strictEqual(admin.isEmpNo(v), false, String(v));
  });
  assert.strictEqual(admin.userFormError({ emp_no: '1234567', name: '가', role: '영업팀' }, true), '');
  assert.ok(admin.userFormError({ emp_no: '12', name: '가', role: '영업팀' }, true).indexOf('7자리') >= 0);
  assert.ok(admin.userFormError({ emp_no: '1234567', name: '  ', role: '영업팀' }, true).indexOf('이름') >= 0);
  assert.ok(admin.userFormError({ emp_no: '1234567', name: 'x'.repeat(51), role: '영업팀' }, true).indexOf('이름') >= 0);
  assert.ok(admin.userFormError({ emp_no: '1234567', name: '가', role: '' }, true).indexOf('역할') >= 0);
  // 수정 화면은 사번을 바꾸지 않으므로 사번 검사를 건너뛴다
  assert.strictEqual(admin.userFormError({ emp_no: '', name: '가', role: '영업팀' }, false), '');
});

const ROW = { menu_key: 'approvals', label: '결재함', approvable: true, source: 'role', view: false, write: false, edit: false, approve: false };

test('togglePerm: 작성·수정·결재를 켜면 조회가 따라 켜진다', function () {
  ['write', 'edit', 'approve'].forEach(function (f) {
    const r = admin.togglePerm(ROW, f, true);
    assert.strictEqual(r[f], true, f);
    assert.strictEqual(r.view, true, f + ' → view');
  });
});

test('togglePerm: 조회를 끄면 작성·수정·결재도 꺼진다', function () {
  const on = { ...ROW, view: true, write: true, edit: true, approve: true };
  const r = admin.togglePerm(on, 'view', false);
  assert.deepStrictEqual([r.view, r.write, r.edit, r.approve], [false, false, false, false]);
});

test('togglePerm: 결재 기능이 없는 메뉴는 결재를 켤 수 없고, 입력은 바뀌지 않는다', function () {
  const map = { ...ROW, menu_key: 'map', label: '전국 지도', approvable: false, view: true };
  const r = admin.togglePerm(map, 'approve', true);
  assert.strictEqual(r.approve, false);
  assert.strictEqual(map.approve, false);
  assert.notStrictEqual(r, map);
});

test('permChanges: 바뀐 메뉴만 서버 형식으로 돌려준다', function () {
  const before = [ROW, { ...ROW, menu_key: 'map', label: '전국 지도', approvable: false, view: true }];
  const after = [admin.togglePerm(ROW, 'approve', true), before[1]];
  assert.deepStrictEqual(admin.permChanges(before, after),
    [{ menu: 'approvals', view: true, write: false, edit: false, approve: true }]);
  assert.deepStrictEqual(admin.permChanges(before, before), []);
  assert.deepStrictEqual(admin.permChanges(null, null), []);
});

test('menuColumns: 사이드바의 대표 메뉴 순서·이름으로 열을 만든다(옛 라벨을 쓰지 않는다)', function () {
  const server = [
    { key: 'map', label: '전국 지도', server_only: false },
    { key: 'workflow', label: '워크플로', server_only: true }, { key: 'chat', label: '대화', server_only: true },
    { key: 'knowledge', label: '지식', server_only: true }, { key: 'tasks', label: '작업함', server_only: true },
    { key: 'approvals', label: '결재함', server_only: true }, { key: 'admin', label: '권한관리', server_only: true }];
  const cols = admin.menuColumns(server, nav.CATEGORIES);
  // 12-11: workflow 는 메뉴 항목에서 뺀 숨김 화면 — 항목이 없어 서버 목록의 '기타' 열로 맨 뒤에 남는다(열이 사라지지 않음 → 권한 칸을 켤 수 있다)
  // 12-18: '지식 검색' 항목은 기관 아카이브 검색(chat)으로 합쳐 메뉴에서 빠졌다 — 서버 키 knowledge 는 항목이 없어 workflow 와 함께 '기타' 열로 맨 뒤에 남는다(서버 목록 순서)
  assert.deepStrictEqual(cols.map(function (c) { return c.key; }),
    ['map', 'tasks', 'chat', 'approvals', 'admin', 'workflow', 'knowledge']);   // 결재함은 머리 띠 단독 항목(공통 도구 뒤, 11-23)
  assert.strictEqual(cols.filter(function (c) { return c.key === 'chat'; })[0].label, '기관 아카이브 검색');   // 옛 서버 라벨 '대화'가 아니라 사이드바 이름
  assert.strictEqual(cols.filter(function (c) { return c.key === 'knowledge'; })[0].group, '기타');
  assert.strictEqual(cols.filter(function (c) { return c.key === 'workflow'; })[0].label, '워크플로');   // 숨김 화면: 서버 라벨 그대로(옛 '제안서 진행 현황' 아님)
  assert.strictEqual(cols.filter(function (c) { return c.key === 'admin'; })[0].label, '시스템 관리');   // 4개 보기가 한 열
  assert.strictEqual(cols.filter(function (c) { return c.key === 'admin'; })[0].group, '시스템 관리');
  assert.deepStrictEqual(admin.groupSpans(cols).map(function (s) { return s.group + ':' + s.span; }),
    ['기관 입찰 현황:1', '제안서 작성·관리:1', '공통 도구:1', '결재함:1', '시스템 관리:1', '기타:2']);   // 결재함은 머리 띠 단독 항목(11-23). 12-18 공통 도구 2 → 1, 기타 1 → 2(knowledge)
});

test('menuColumns: 사이드바에 없는 새 메뉴 키도 빠지지 않는다', function () {
  const cols = admin.menuColumns([{ key: 'map', label: '전국 지도' }, { key: 'newone', label: '신규' }], nav.CATEGORIES);
  assert.deepStrictEqual(cols.map(function (c) { return c.key + '/' + c.group; }), ['map/기관 입찰 현황', 'newone/기타']);
});

const SERVER7 = [
  { key: 'map', label: '전국 지도', server_only: false },
  { key: 'workflow', label: '워크플로', server_only: true }, { key: 'chat', label: '대화', server_only: true },
  { key: 'knowledge', label: '지식', server_only: true }, { key: 'tasks', label: '작업함', server_only: true },
  { key: 'approvals', label: '결재함', server_only: true }, { key: 'admin', label: '권한관리', server_only: true }];

test('menuMatrix: 왼쪽 메뉴의 모든 항목이 열로 나온다 — 서버 키 7개는 체크, 나머지는 읽기 전용(준비중 표시 포함)', function () {
  const cols = admin.menuMatrix(SERVER7, nav.CATEGORIES);
  assert.deepStrictEqual(cols.filter(function (c) { return c.kind === 'key'; }).map(function (c) { return c.key; }).sort(),
    ['admin', 'approvals', 'chat', 'knowledge', 'map', 'tasks', 'workflow']);
  const byKey = {};
  cols.forEach(function (c) { byKey[c.key] = c; });
  // 서버 키가 없는 항목은 준비중·코드 고정 항목까지 전부 열이 된다
  [nav.HOME_ID, nav.DASH_ID, nav.NOTICE_ID, nav.COLLECT_NOTICE_ID, nav.PREP_ID, nav.BOARD_ID, nav.PLANS_ID, nav.TEAM_ID, nav.RESULTS_ID,
    'soon:협약 이력', 'soon:입찰 결과 등록', 'soon:사내 업무 키워드 조회'].forEach(function (id) {
    assert.ok(byKey[id] && byKey[id].kind === 'code', id);
  });
  assert.strictEqual(byKey['soon:협약 이력'].badge, '준비중');
  assert.strictEqual(byKey[nav.NOTICE_ID].badge, '');          // 이미 열리는 화면은 배지 없음
  assert.strictEqual(byKey[nav.NOTICE_ID].rule, '서버 키 map에 묶임');
  assert.strictEqual(byKey[nav.PLANS_ID].rule, '서버 키 map에 묶임 + 코드 고정(팀)');
  assert.strictEqual(byKey[nav.HOME_ID].rule, '서버 키 map에 묶임 + 코드 고정(역할)');
  assert.strictEqual(byKey[nav.COLLECT_NOTICE_ID].rule, '코드 고정(역할)');
  assert.strictEqual(byKey['soon:협약 이력'].rule, '코드 고정(역할)');   // 12-21 준비중 배지 항목은 전산팀·전산팀장·관리자만
  // map 열은 항목 하나가 아니라 묶음임이 이름에 드러난다
  assert.ok(byKey.map.label.indexOf('기관 입찰 현황 묶음(') === 0);
  ['시작화면', '대시보드', '목표/관심 기관 설정', '은행별 선정', '기관 사업계획', '협약 성과 관리'].forEach(function (n) {
    assert.ok(byKey.map.label.indexOf(n) >= 0, n);
  });
  assert.strictEqual(byKey.admin.label, '시스템 관리');
});

test('menuMatrix: 서버에 없는 키는 체크 열을 만들지 않고, 새 서버 키는 기타로 남는다', function () {
  const cols = admin.menuMatrix([{ key: 'map', label: '전국 지도' }, { key: 'newone', label: '신규' }], nav.CATEGORIES);
  const keys = cols.filter(function (c) { return c.kind === 'key'; }).map(function (c) { return c.key + '/' + c.group; });
  assert.deepStrictEqual(keys, ['map/기관 입찰 현황', 'newone/기타']);
});

test('visibleIdsFor: nav.build·limitToRole 규칙 그대로 역할별 실제 노출을 읽는다', function () {
  const sales = admin.visibleIdsFor({ map: true, tasks: true }, '영업팀', nav);
  assert.ok(sales[nav.NOTICE_ID] && sales[nav.PLANS_ID] && sales[nav.PREP_ID] && sales[nav.HOME_ID]);
  assert.ok(!sales[nav.COLLECT_NOTICE_ID]);                        // 공고 자동 수집은 전산팀 계열만
  const it = admin.visibleIdsFor({ map: true }, '전산팀', nav);
  assert.ok(it[nav.COLLECT_NOTICE_ID] && it[nav.PLANS_ID]);
  assert.ok(it[nav.PREP_ID]);                                      // 제안 준비 대시보드는 영업 계열 + 전산팀·전산팀장(12-15 NEXT 200, 전산은 짧은 표)
  const fin = admin.visibleIdsFor({ map: true, tasks: true }, '예산팀', nav);
  assert.ok(fin[nav.BOARD_ID] && !fin[nav.PLANS_ID] && !fin[nav.NOTICE_ID]);   // ROLE_CATS: 재무는 영업추진 준비만, 기관 사업계획은 팀 제외
  assert.deepStrictEqual(admin.visibleIdsFor({ map: false }, '영업팀', nav)[nav.NOTICE_ID], undefined);   // 키를 끄면 묶인 항목이 같이 빠진다
  assert.deepStrictEqual(admin.visibleIdsFor({ map: true }, '영업팀', null), {});
});

test('render: 서버 키 열만 체크 칸이 있고 회색 열은 읽기 전용 노출만 보인다', function () {
  const box = { innerHTML: '' };
  admin.render(box, { menus: SERVER7, roles: {
    '영업팀': { map: true, workflow: true, chat: false, knowledge: false, tasks: true, approvals: false, admin: false },
    '전산팀': { map: false, workflow: false, chat: false, knowledge: false, tasks: false, approvals: false, admin: true } } }, {});
  const html = box.innerHTML;
  assert.strictEqual((html.match(/type="checkbox"/g) || []).length, 2 * 7);          // 역할 2 × 서버 키 7
  assert.ok(html.indexOf('기관 입찰 현황 묶음(') >= 0 && html.indexOf('mg-code-note') >= 0);
  assert.ok(html.indexOf('data-code-role="영업팀" data-code-id="' + nav.NOTICE_ID + '"') >= 0);
  assert.ok(html.indexOf('>보임</td>') >= 0);
  assert.ok(html.indexOf('>안 보임</td>') >= 0);                                     // 전산팀은 map 이 꺼져 묶인 항목이 안 보인다
  assert.ok(html.indexOf('준비중') >= 0);
});

test('formatTime: UTC ISO(마이크로초 포함)를 한국시간으로', function () {
  assert.strictEqual(admin.formatTime('2026-10-28T00:00:00.000000+00:00'), '2026-10-28 09:00:00');
  assert.strictEqual(admin.formatTime('2026-10-28T20:30:05.481000+00:00'), '2026-10-29 05:30:05');
  assert.strictEqual(admin.formatTime('garbage'), 'garbage');
  assert.strictEqual(admin.formatTime(null), '');
});

test('maskIp: IPv4 마지막 자리, IPv6 앞 두 묶음만', function () {
  assert.strictEqual(admin.maskIp('10.20.30.40'), '10.20.30.*');
  assert.strictEqual(admin.maskIp('0:0:0:0:0:0:0:1'), '0:0:*');
  assert.strictEqual(admin.maskIp(''), '');
});

test('csvCell: 따옴표를 겹치고, 수식으로 시작하는 칸은 무력화한다(CSV 인젝션)', function () {
  assert.strictEqual(admin.csvCell('a"b'), '"a""b"');
  assert.strictEqual(admin.csvCell('=HYPERLINK("http://x")'), '"\'=HYPERLINK(""http://x"")"');
  ['+1', '-1', '@x'].forEach(function (v) { assert.strictEqual(admin.csvCell(v), '"\'' + v + '"', v); });
  assert.strictEqual(admin.csvCell(null), '""');
  assert.strictEqual(admin.csvCell(200), '"200"');
});

test('auditCsv: 머리글 + 행, IP는 마스킹, 신원은 검증됨/자기신고', function () {
  const csv = admin.auditCsv([{ occurred_at: '2026-10-28T00:00:00.000000+00:00', emp_no: '5047192', emp_verified: false,
    event_type: 'LOGIN_OK', http_method: 'POST', req_path: '/auth/login', status_code: 200, client_ip: '10.1.2.3', detail: null }]);
  const lines = csv.split('\r\n');
  assert.strictEqual(lines.length, 2);
  assert.ok(lines[0].indexOf('시각(KST)') === 1);
  assert.ok(lines[1].indexOf('"2026-10-28 09:00:00","5047192","자기신고","로그인 성공"') === 0);
  assert.ok(lines[1].indexOf('10.1.2.*') > 0 && lines[1].indexOf('10.1.2.3') < 0);
});

test('VIEWS: 5개 보기와 안내 문구가 짝을 이룬다', function () {
  assert.deepStrictEqual(Object.keys(admin.VIEWS), ['users', 'perms', 'menus', 'audit', 'collect']);
  Object.keys(admin.VIEWS).forEach(function (k) { assert.ok(admin.VIEW_HINTS[k], k); });
  assert.strictEqual(admin.currentView(), 'users');
});

test('pageSlice: 쪽 자르기·범위 보정·잘못된 쪽 크기', function () {
  const list = Array.from({ length: 23 }, function (_, i) { return i; });
  assert.deepStrictEqual(admin.PAGE_SIZES, [5, 10, 30, 50, 100]);
  let r = admin.pageSlice(list, 0, 10);
  assert.strictEqual(r.items.length, 10); assert.strictEqual(r.pages, 3); assert.strictEqual(r.total, 23);
  r = admin.pageSlice(list, 2, 10);
  assert.deepStrictEqual(r.items, [20, 21, 22]);
  assert.strictEqual(admin.pageSlice(list, 99, 10).page, 2);      // 넘치면 마지막 쪽
  assert.strictEqual(admin.pageSlice(list, -3, 10).page, 0);
  assert.strictEqual(admin.pageSlice(list, 0, 7).size, 10);        // 선택지 밖은 기본 10
  assert.strictEqual(admin.pageSlice(list, 0, 100).pages, 1);
  const empty = admin.pageSlice([], 0, 10);
  assert.strictEqual(empty.pages, 1); assert.strictEqual(empty.items.length, 0);
  assert.strictEqual(admin.pageSlice(null, 0, 5).total, 0);
});

// ── 결재라인(상위 결재자) ─────────────────────────────────────────────

function au(emp, extra) {
  return Object.assign({ emp_no: emp, name: 'n' + emp, role: '영업팀', position_title: '과장', status: 'ACTIVE',
    approval_grade: 'NONE', approver_mode: 'AUTO', approver_state: 'AUTO_OK', approver_emp_no: null, chain: [] }, extra || {});
}

test('chainText: 체인을 이름(직위) → … 로, 최상위·지정 필요·잠긴 결재자 표시', function () {
  const u = au('1', { chain: [{ emp_no: '2', name: '2과장', position_title: '과장', status: 'ACTIVE' },
    { emp_no: '3', name: '3부장', position_title: '부장', status: 'LOCKED' }] });
  assert.strictEqual(admin.chainText(u), '2과장(과장) → 3부장(부장) [잠김]');
  assert.ok(admin.chainText(au('9', { approver_state: 'TOP' })).indexOf('최상위') === 0);
  assert.strictEqual(admin.chainText(au('8', { approver_state: 'NEEDS', approver_note: '후보가 2명' })), '후보가 2명');
});

test('approverCandidates: 사용 중·결재 등급 있음·자기 제외·고리 방지', function () {
  const lead = au('2', { approval_grade: 'TEAM_LEAD' });
  const head = au('3', { approval_grade: 'DEPT_HEAD' });
  const retired = au('4', { approval_grade: 'TEAM_LEAD', status: 'RETIRED' });
  const plain = au('5');
  const me = au('1', { approval_grade: 'TEAM_LEAD' });
  const under = au('6', { approval_grade: 'TEAM_LEAD', chain: [{ emp_no: '1' }] });   // 내 아래 사람 → 고리
  const got = admin.approverCandidates([me, lead, head, retired, plain, under], me).map(function (c) { return c.emp_no; });
  assert.deepStrictEqual(got, ['2', '3']);
});

test('approverChange: 자동↔지정 변경만 서버에 보낸다', function () {
  const auto = au('1');
  const manual = au('2', { approver_mode: 'MANUAL', approver_emp_no: '9', approver_state: 'MANUAL_OK' });
  assert.strictEqual(admin.approverChange(auto, ''), null);
  assert.deepStrictEqual(admin.approverChange(auto, '9'), { mode: 'MANUAL', approver_emp_no: '9' });
  assert.strictEqual(admin.approverChange(manual, '9'), null);
  assert.deepStrictEqual(admin.approverChange(manual, '8'), { mode: 'MANUAL', approver_emp_no: '8' });
  assert.deepStrictEqual(admin.approverChange(manual, ''), { mode: 'AUTO', approver_emp_no: null });
});

test('approverAttention: 지정 필요·재지정 필요만(퇴직·최상위 제외)', function () {
  const list = [au('1', { approver_state: 'NEEDS' }), au('2', { approver_state: 'MANUAL_INVALID' }),
    au('3', { approver_state: 'NEEDS', status: 'RETIRED' }), au('4', { approver_state: 'TOP' }), au('5')];
  assert.strictEqual(admin.approverAttention(list), 2);
});

test('RANKS: 회사 직급 순서', function () {
  assert.deepStrictEqual(admin.RANKS, ['계장', '대리', '과장', '차장', '수석차장', '팀장', '부장', '본부장', '대표']);
});

test('permItemLabel/permValueLabel: 결재자 이력은 한글로, 나머지는 원문', function () {
  assert.strictEqual(admin.permItemLabel('user:APPROVER_RELEASED'), '직급 변경으로 결재자 지정 해제');
  assert.strictEqual(admin.permItemLabel('user:APPROVER'), '상위 결재자');
  assert.strictEqual(admin.permItemLabel('user:APPROVER_MODE'), '결재자 지정 방식');
  assert.strictEqual(admin.permItemLabel('perm:approvals:CAN_VIEW'), 'perm:approvals:CAN_VIEW');   // 모르는 항목은 원문
  assert.strictEqual(admin.permItemLabel(null), '');
  assert.strictEqual(admin.permValueLabel('user:APPROVER_RELEASED', 'RANK', true), '직급 변경');
  assert.strictEqual(admin.permValueLabel('user:APPROVER_RELEASED', '2000001', false), '2000001');   // 사번은 그대로
  assert.strictEqual(admin.permValueLabel('user:APPROVER_MODE', 'MANUAL', true), '수동 지정');
  assert.strictEqual(admin.permValueLabel('user:APPROVER_MODE', 'AUTO', false), '자동');
  assert.strictEqual(admin.permValueLabel('user:APPROVER', 'RANK', true), 'RANK');
  assert.strictEqual(admin.permValueLabel('user:APPROVER_RELEASED', null, true), '');
});

// ── 2026-11-16 사용자 결정 ⓑ: 관리자 본인 정보·권한·자기 역할 줄은 다른 관리자가 + 화면·버튼 식별자 ──
const SELF = '8203417';
const U = function (emp, extra) { return Object.assign({ emp_no: emp, name: 'N' + emp, role: '영업팀', status: 'ACTIVE', approval_grade: 'TEAM_LEAD', chain: [] }, extra || {}); };

test('UI 대응표: 쓰기 화면·버튼 식별자(서버 AdminUiIds 와 같다)', function () {
  assert.deepStrictEqual(admin.UI.menuSave, { screen: 'admin_menus', button: 'menu_save' });
  assert.deepStrictEqual(admin.UI.userCreate, { screen: 'admin_users', button: 'user_create' });
  assert.deepStrictEqual(admin.UI.userSave, { screen: 'admin_users', button: 'user_save' });
  assert.deepStrictEqual(admin.UI.approverSave, { screen: 'admin_users', button: 'approver_save' });
  assert.deepStrictEqual(admin.UI.permSave, { screen: 'admin_perms', button: 'perm_save' });
  assert.deepStrictEqual(Object.keys(admin.UI.status).sort(), ['lock', 'retire-yes', 'restore', 'unlock'].sort());
  assert.strictEqual(admin.UI.status.unlock.button, 'user_unlock');
  assert.strictEqual(admin.UI.status.restore.button, 'user_restore');
  assert.strictEqual(admin.UI.status['retire-yes'].button, 'user_retire');
  assert.strictEqual(admin.UI.status.lock.button, 'user_lock');
});

test('headersFor: 쓰기만 식별자를 붙이고 GET 은 아무것도 없다', function () {
  assert.strictEqual(admin.headersFor(undefined, false), null);
  assert.deepStrictEqual(admin.headersFor(admin.UI.permSave, true),
    { 'Content-Type': 'application/json', 'X-Screen-Id': 'admin_perms', 'X-Button-Id': 'perm_save' });
  assert.deepStrictEqual(admin.headersFor(undefined, true), { 'Content-Type': 'application/json' });
});

test('userRow: 본인 행은 배지·안내만, 버튼 없음. 남의 행은 버튼', function () {
  const me = admin.userRow(U(SELF), { self: true });
  assert.ok(me.indexOf('<span class="ad-badge">본인</span>') >= 0);
  assert.ok(me.indexOf('<span class="ad-note">다른 관리자가 바꿉니다</span>') >= 0);
  assert.ok(me.indexOf('<button') < 0);
  assert.ok(me.indexOf('is-self') >= 0);
  assert.ok(admin.userRow(U(SELF, { status: 'RETIRED' }), { self: true }).indexOf('<button') < 0);
  const other = admin.userRow(U('1111111'), { self: false });
  assert.ok(other.indexOf('data-op="edit"') >= 0 && other.indexOf('본인') < 0);
  assert.ok(admin.userRow(U('1111111', { status: 'RETIRED' }), {}).indexOf('data-op="restore"') >= 0);
});

test('퇴직 12-15: 행에는 [퇴직] 하나뿐(2단계 정말 퇴직·취소 단추 없음), 확인 창 본문은 기본 정보 + 한 문장 질문', function () {
  const fs = require('node:fs'), path = require('node:path');
  const row = admin.userRow(U('1111111'), { self: false, retiring: true });
  assert.ok(row.indexOf('data-op="retire"') >= 0 && row.indexOf('정말 퇴직') < 0 && row.indexOf('retire-yes') < 0 && row.indexOf('retire-no') < 0);
  const src = fs.readFileSync(path.join(__dirname, '..', 'js', 'admin.js'), 'utf8');
  assert.ok(src.indexOf('정말 퇴직') < 0 && src.indexOf('confirmRetire') < 0);
  assert.ok(/root\.dlg\.confirm\(\{ title: '퇴직 처리', text: '이 사용자를 퇴직 처리할까요\?', rows: admin\.retireConfirmRows\([^)]*\)[^)]*\), go: '퇴직 처리', cancel: '취소', danger: true \}\)/.test(src));
  assert.ok(/if \(ok\) changeStatus\('retire-yes', emp\)/.test(src), '확인했을 때만 기존 상태 변경 호출');
  const r = admin.retireConfirmRows(U('1111111', { name: '홍길동', org_label: '기관영업부 지자체팀', position_title: '과장' }), {});
  assert.strictEqual(r.length, 5);
  assert.deepStrictEqual(r.map(function (x) { return x[0]; }), ['사번', '이름', '소속', '역할', '직위']);
  assert.strictEqual(r[0][1], '1111111'); assert.ok(r[0][2] && r[0][2].mono);
  assert.strictEqual(r[1][1], '홍길동'); assert.strictEqual(r[2][1], '기관영업부 지자체팀'); assert.strictEqual(r[4][1], '과장');
  const e = admin.retireConfirmRows({ emp_no: '2222222' }, {});   // 값이 없어도 늘 5줄, 소속은 '미지정'
  assert.strictEqual(e.length, 5); assert.strictEqual(e[2][1], ''); assert.strictEqual(e[2][2].emptyText, '미지정');
});

test('사용자 등록 폼 12-15: 필수 칸(사번은 새 등록만·이름·역할)에 빨간 * 와 aria-required, 선택 칸에는 없다', function () {
  const fs = require('node:fs'), path = require('node:path');
  const src = fs.readFileSync(path.join(__dirname, '..', 'js', 'admin.js'), 'utf8');
  assert.ok(src.indexOf('const REQ_MARK = \'<span class="dlg-req" aria-hidden="true">*</span>\'') >= 0);
  const REQ = '<span class="dlg-req" aria-hidden="true">*</span>';
  const nw = admin.userFormHtml({ emp_no: '', name: '', role: '', position_title: '', approval_grade: 'NONE' }, true);
  // 필수 * 는 항목 이름 바로 뒤(같은 이름표 안, 사이에 다른 글자 없음) — 사번(새 등록만)·이름·역할
  assert.ok(nw.indexOf('<label for="uf-emp">사번' + REQ + '</label>') >= 0);
  assert.ok(nw.indexOf('<label for="uf-name">이름' + REQ + '</label>') >= 0);
  assert.ok(nw.indexOf('<label for="uf-role">역할' + REQ + '</label>') >= 0);
  assert.ok(/<input id="uf-emp"[^>]*aria-required="true"/.test(nw) && !/<input id="uf-emp"[^>]*readonly/.test(nw));
  assert.ok(/<input id="uf-name"[^>]*aria-required="true"/.test(nw) && /<select id="uf-role" aria-required="true">/.test(nw));
  assert.ok(nw.indexOf('<label for="uf-pos">직위</label>') >= 0 && nw.indexOf('<label for="uf-grade">결재 등급</label>') >= 0, '선택 칸에는 * 없음');
  assert.ok(nw.indexOf('uf-appr') < 0, '등록 팝업에는 상위 결재자 칸이 없다(자동 결정, 안내 줄로 설명)');
  const ed = admin.userFormHtml({ emp_no: '1234567', name: '홍', role: '영업팀', position_title: '', approval_grade: 'NONE', approver_value: '' }, false);
  assert.ok(ed.indexOf('<label for="uf-emp">사번</label>') >= 0 && /<input id="uf-emp"[^>]*readonly/.test(ed), '수정의 사번은 읽기 전용·필수 표기 없음');
  assert.ok(ed.indexOf('<label for="uf-appr">상위 결재자</label>') >= 0 && ed.indexOf('id="uf-chain"') >= 0, '결재선 미리보기는 상위 결재자 칸 안(아래 한 줄)');
  assert.ok(ed.indexOf('<select id="uf-appr"') < ed.indexOf('id="uf-chain"'));
  assert.ok(src.indexOf('const REQ_MARK = \'<span class="dlg-req" aria-hidden="true">*</span>\'') >= 0);
});

test('사용자 등록·수정 팝업 12-15: 제목·단추 순서·안내 문구·완료 문장·첫 포커스', function () {
  const fs = require('node:fs'), path = require('node:path');
  const src = fs.readFileSync(path.join(__dirname, '..', 'js', 'admin.js'), 'utf8');
  const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.strictEqual(admin.userDlgTitle(true, ''), '사용자 등록');
  assert.strictEqual(admin.userDlgTitle(false, '임도현'), '사용자 정보 수정 — 임도현');
  assert.strictEqual(admin.userDoneText(true, '임도현'), '임도현 님을 등록했습니다.');
  assert.strictEqual(admin.userDoneText(false, '임도현'), '임도현 님의 정보를 저장했습니다.');
  assert.strictEqual(admin.USER_NEW_HINT, '상위 결재자는 팀·직위로 자동 결정됩니다. 바꿀 일이 있으면 등록한 뒤 목록의 [수정]에서 지정하세요.');
  assert.strictEqual(admin.USER_SELF_HINT, '본인은 결재자 목록에 없습니다 — 본인을 결재자로 정하는 일은 다른 관리자가 합니다.');
  // 마크업: 머리 줄 [취소][확정], 확정은 .dlg-go(채움 없음 — primary 아님), 아래 foot 없음, hint·err 가 .dlg-note 안
  const m = HTML.match(/<div id="uf-modal"[\s\S]*?<div class="dlg-body"><div class="uf-grid" id="uf-fields"><\/div><\/div>\s*<\/div>\s*<\/div>/);
  assert.ok(m, '#uf-modal 마크업');
  const box = m[0];
  assert.ok(box.indexOf('id="uf-cancel"') > 0 && box.indexOf('id="uf-cancel"') < box.indexOf('id="uf-save"'), '[취소]가 [등록|저장]보다 앞');
  assert.ok(/<button type="button" id="uf-save" class="dlg-go">/.test(box) && box.indexOf('primary') < 0);
  assert.ok(box.indexOf('dlg-foot') < 0);
  assert.ok(/<div class="dlg-note"><p class="dlg-hint" id="uf-hint"><\/p><p class="dlg-err" id="uf-err" role="alert"><\/p><\/div>/.test(box));
  // 인라인 폼 제거
  assert.ok(src.indexOf('ad-form') < 0 && src.indexOf('function userForm') < 0 && src.indexOf('id="uf-save" class="primary"') < 0);
  assert.ok(HTML.indexOf('.ad-form') < 0);
  // 동작 연결: 등록=사번·수정=이름 첫 포커스, 닫을 때 확인(isDirty), 저장 중 잠금, 닫고 상태 줄 → 목록 재조회
  assert.ok(/focus: el\(isNew \? 'uf-emp' : 'uf-name'\)/.test(src));
  assert.ok(/isDirty: function \(\) \{ return ufSnapshot\(\) !== ufBase; \}/.test(src));
  assert.ok(/root\.dlg\.setDisabled\(saveBtn, true\)/.test(src) && /root\.dlg\.setDisabled\(saveBtn, false\)/.test(src));
  assert.ok(/root\.dlg\.close\(modal\);[^\n]*\n\s*say\(admin\.userDoneText\(isNew, form\.name\.trim\(\)\)\);\s*return loadUsers\(\);/.test(src));
  assert.ok(/el\('us-new'\)\.onclick = function \(\) \{[\s\S]*?openUserForm\(\);/.test(src) && /if \(op === 'edit' && u\) \{[\s\S]*?openUserForm\(\);/.test(src));
  // 오류: 사번 중복 409 는 사번 칸(흔들지 않음), 그 밖은 팝업 .dlg-err
  assert.ok(/isNew && e && e\.status === 409 && !e\.partial/.test(src));
  assert.ok(/root\.dlg\.invalid\(el\('uf-emp'\), admin\.USER_EMP_DUP_TEXT, \{ focus: true, shake: false \}\)/.test(src));
  assert.ok(/errLine\.textContent = fail\(e\)/.test(src));
  // 칸 높이: 입력·선택·읽기 전용 사번 모두 32px · box-sizing, 이름표 줄 20px 고정
  assert.ok(/#uf-modal \.uf-f input, #uf-modal \.uf-f select \{[^}]*box-sizing:border-box[^}]*height:32px/.test(HTML));
  assert.ok(/#uf-modal \.uf-f > label \{[^}]*height:20px/.test(HTML));
  assert.ok(/#uf-modal \.uf-grid \{[^}]*grid-template-columns:1fr 1fr/.test(HTML));
});

test('행사 예정 날짜 오류 문구 12-15: 일부만 적으면 \'미정\' 선택을 안내(기관 상세 안내 없음)', function () {
  const es = require('../js/eventsched.js');
  assert.strictEqual(es.DATE_REQ_MSG, "예정 날짜를 연·월·일까지 모두 적어 주세요. 또는 '미정'을 선택하세요.");
  assert.ok(require('node:fs').readFileSync(require('node:path').join(__dirname, '..', 'js', 'eventsched.js'), 'utf8').indexOf('> 미정</label>') > 0, '체크칸 이름표는 미정');
});

test('소속 열: 서버가 org_label 키를 줄 때만, 값은 이스케이프', function () {
  assert.strictEqual(admin.hasOrg([U('1111111')]), false);
  assert.strictEqual(admin.hasOrg([U('1111111', { org_label: null })]), true);
  const row = admin.userRow(U('1111111', { org_label: '<b>기관영업부 지자체팀</b>' }), { org: true });
  assert.ok(row.indexOf('&lt;b&gt;기관영업부 지자체팀') >= 0 && row.indexOf('<b>기관') < 0);
  assert.ok(admin.userRow(U('1111111', { org_label: null }), { org: true }).indexOf('미지정') >= 0);
  assert.ok(admin.userRow(U('1111111', { org_label: 'x' }), {}).indexOf('x</td>') < 0);   // org 옵션 없으면 칸을 안 그린다
  const cell = admin.orgCell(U('1473958', { org_label: '기관영업그룹', org_warning: 'EXEC_SCOPE_EMPTY', org_scope: ['D_INST_SALES', 'D_INST_IT'] }), { D_INST_SALES: '기관영업부', D_INST_IT: '기관IT개발부' });
  assert.ok(cell.indexOf('열람: 기관영업부, 기관IT개발부') >= 0 && cell.indexOf('열람 부서 없음') >= 0);
});

test('조직 단위 목록: 키 이름 변형·팀 라벨·형식 거름·옵션', function () {
  const us = admin.normUnits([
    { unit_cd: 'D_INST_IT', unit_name: '기관IT개발부', unit_level: 'DEPT' },
    { unit_cd: 'T_IT_COURT', unit_name: '법원팀', unit_level: 'TEAM', parent_cd: 'D_INST_IT', enabled: 1 },
    { unit_cd: 'T_OLD', unit_name: '폐기팀', unit_level: 'TEAM', enabled: 0 },
    { unit_cd: "x'><", unit_name: '악성' }]);
  assert.deepStrictEqual(us.map(function (u) { return u.cd; }), ['D_INST_IT', 'T_IT_COURT', 'T_OLD']);
  assert.strictEqual(us[1].label, '기관IT개발부 법원팀');
  assert.strictEqual(us[2].enabled, false);
  assert.ok(admin.orgOptions(us, '').indexOf('value="T_OLD"') < 0);                 // 폐기 단위는 고를 수 없다
  assert.ok(admin.orgOptions(us, 'T_OLD').indexOf('value="T_OLD" selected') >= 0);   // 이미 그 값이면 보존
  assert.ok(admin.orgOptions(us, '').indexOf('소속 선택') >= 0);
  assert.deepStrictEqual(admin.normUnits(null), []);
});

test('approverChoices: 본인은 후보에서 빠지고 안내 대상이 된다', function () {
  const target = U('1111111'), me = U(SELF), peer = U('2222222');
  const ch = admin.approverChoices([target, me, peer], target, '', SELF);
  assert.deepStrictEqual(ch.candidates.map(function (c) { return c.emp_no; }), ['2222222']);
  assert.strictEqual(ch.selfOmitted, true);
  assert.strictEqual(ch.kept, null);
  const noGrade = admin.approverChoices([target, U(SELF, { approval_grade: 'NONE' }), peer], target, '', SELF);
  assert.strictEqual(noGrade.selfOmitted, false);
  assert.strictEqual(admin.approverCandidates([target, me, peer], target).length, 2);
});

test('approverChoices: 현재 지정값이 후보 밖이어도 남겨 저장해도 자동으로 안 바뀐다', function () {
  const target = U('1111111', { approver_mode: 'MANUAL', approver_emp_no: SELF });
  const me = U(SELF), retired = U('3333333', { status: 'RETIRED', name: '퇴직자' });
  const s = admin.approverChoices([target, me], target, SELF, SELF);
  assert.deepStrictEqual(s.kept, { emp_no: SELF, name: 'N' + SELF, isSelf: true });
  assert.ok(admin.keptApproverLabel(s.kept).indexOf('본인, 현재 지정(바꾸지 않으면 그대로)') > 0);
  const r = admin.approverChoices([target, retired], target, '3333333', SELF);
  assert.strictEqual(r.kept.isSelf, false);
  assert.ok(admin.keptApproverLabel(r.kept).indexOf('현재 지정, 지금은 고를 수 없음') > 0);
  const ok = admin.approverChoices([target, U('2222222')], target, '2222222', SELF);
  assert.strictEqual(ok.kept, null);
});

test('render: 자기 역할 줄은 배지·안내·disabled, 역할을 모르면 잠그지 않는다', function () {
  const box = { innerHTML: '' };
  const role = Object.keys(PAYLOAD.roles)[0];
  admin.render(box, PAYLOAD, { selfRole: role });
  assert.ok(box.innerHTML.indexOf('id="mg-self-note"') >= 0);
  assert.ok(box.innerHTML.indexOf('<span class="ad-badge">본인 역할</span>') >= 0);
  const sec = box.innerHTML.split('data-role="' + role + '"');
  assert.ok(sec.length > 1 && sec.slice(1).every(function (x) { return x.slice(0, 200).indexOf('disabled aria-describedby="mg-self-note"') >= 0; }));
  const none = { innerHTML: '' };
  admin.render(none, PAYLOAD);
  assert.ok(none.innerHTML.indexOf('disabled') < 0 && none.innerHTML.indexOf('mg-self-note') < 0);
});

test('uiHtml: 라벨 맵·UNKNOWN·기록 없음·이스케이프', function () {
  assert.strictEqual(admin.uiHtml('admin_users', 'user_lock'), '사용자 관리 [잠금]');
  assert.strictEqual(admin.uiHtml('admin_users', 'approver_save'), '사용자 관리 [저장·결재자]');
  assert.ok(admin.uiHtml('admin_users', 'UNKNOWN').indexOf('알 수 없음') > 0);
  assert.ok(admin.uiHtml('UNKNOWN', 'UNKNOWN').indexOf('기록 없음') > 0);
  assert.ok(admin.uiHtml(null, undefined).indexOf('기록 없음') > 0);
  assert.strictEqual(admin.uiHtml('x_screen', 'x_btn'), 'x_screen [x_btn]');
  assert.ok(admin.uiHtml('<b>', 'b').indexOf('<b>') < 0);
});

test('approverChoices: 현재 지정이 본인이면 안내 문구를 겹치지 않고, 그대로 저장하면 변경 없음', function () {
  const target = U('1111111', { approver_mode: 'MANUAL', approver_emp_no: SELF });
  const s = admin.approverChoices([target, U(SELF)], target, SELF, SELF);
  assert.strictEqual(s.kept.isSelf, true);
  assert.strictEqual(s.selfOmitted, false);
  assert.strictEqual(admin.approverChange(target, SELF), null);
});
