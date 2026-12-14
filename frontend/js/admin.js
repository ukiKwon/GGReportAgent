(function (root) {
  'use strict';
  // 시스템 관리 — 사용자(사번)·권한·메뉴·접근 이력. 같은 'admin' 탭 안의 네 보기다.
  //   · 사용자 관리 : 사번 7자리로 등록·수정, 잠금·퇴직(삭제 없음)      → /sysadmin/users
  //   · 권한 관리   : 사용자별 메뉴 권한(조회·작성·수정·결재)          → /sysadmin/perms
  //   · 메뉴 관리   : 역할×메뉴 격자 — 어느 역할이 어떤 화면을 볼지    → /menus (기존 계약 그대로)
  //   · 접근 이력   : 로그인·화면 열람·API 기록                        → /sysadmin/access-log
  // (예전 '권한 관리 (계획 I Task 7)' 가 지금의 '메뉴 관리'다.)
  //
  // ⚠️ **권한은 화면 노출 제어이지 보안 경계가 아니다.** 프로필이 자기신고
  // (localStorage)라 서버가 신원을 확인할 방법이 없다. 실제 차단은 폐쇄망 +
  // nginx Basic Auth가 맡는다(계획 G).
  const admin = {};
  // 역할 표시 글(예산팀→재무팀). 값·data-role은 원본 유지, 보이는 글자만 바꾼다. roles.js가 없으면 원본.
  function rl(role) { return root.roles ? root.roles.roleLabel(role) : role; }
  const tblEmpty = (typeof require === 'function' && typeof module !== 'undefined') ? require('./tblempty.js') : root.tblEmpty;

  const ADMIN_MENU = 'admin';
  admin.ADMIN_MENU = ADMIN_MENU;

  admin.grid = function (payload) {
    const p = payload || {};
    const menus = (p.menus || []).map(function (m) {
      return { key: m.key, label: m.label, serverOnly: !!m.server_only };
    });
    const rows = Object.keys(p.roles || {}).map(function (role) {
      return { role: role, cells: Object.assign({}, p.roles[role]) };
    });
    return { menus: menus, rows: rows };
  };

  // 바뀐 것만 보낸다 — 전체를 덮어쓰면 두 사람이 같은 화면을 열었을 때 나중에
  // 저장한 쪽이 상대의 변경을 통째로 지운다.
  admin.diff = function (before, after) {
    const out = [];
    Object.keys(after || {}).forEach(function (role) {
      Object.keys(after[role] || {}).forEach(function (menu) {
        const was = ((before || {})[role] || {})[menu];
        const now = after[role][menu];
        if (!!was !== !!now) out.push({ role: role, menu: menu, enabled: !!now });
      });
    });
    return out;
  };

  // 저장을 누르기 전에 화면에서 먼저 알려준다(서버도 400으로 막는다).
  admin.lockCheck = function (after) {
    const anyone = Object.keys(after || {}).some(function (role) {
      return !!(after[role] || {})[ADMIN_MENU];
    });
    if (anyone) return '';
    return '시스템 관리를 모든 역할에서 끄면 아무도 이 화면에 들어올 수 없습니다 — ' +
      '먼저 다른 역할에 시스템 관리를 켜 주세요.';
  };

  // ── 순수 규칙(테스트 대상) ─────────────────────────────────────────────

  // 시스템 관리 쓰기 요청의 화면·버튼 식별자(서버 AdminUiIds 와 같은 값). GET 에는 붙이지 않는다.
  admin.UI = {
    menuSave:    { screen: 'admin_menus', button: 'menu_save' },
    menuOrderSave:  { screen: 'admin_menus', button: 'menu_order_save' },    // 서버 AdminUiIds.BUTTONS 와 같다
    menuOrderReset: { screen: 'admin_menus', button: 'menu_order_reset' },
    userCreate:  { screen: 'admin_users', button: 'user_create' },
    userSave:    { screen: 'admin_users', button: 'user_save' },
    approverSave:{ screen: 'admin_users', button: 'approver_save' },
    permSave:    { screen: 'admin_perms', button: 'perm_save' },
    // 상태 변경은 status 값이 아니라 op 로 고른다(unlock·restore 가 둘 다 ACTIVE).
    status: {
      lock:         { screen: 'admin_users', button: 'user_lock' },
      unlock:       { screen: 'admin_users', button: 'user_unlock' },
      restore:      { screen: 'admin_users', button: 'user_restore' },
      'retire-yes': { screen: 'admin_users', button: 'user_retire' }
    }
  };
  admin.headersFor = function (ui, hasBody) {
    const h = {};
    if (hasBody) h['Content-Type'] = 'application/json';
    if (ui && ui.screen) { h['X-Screen-Id'] = ui.screen; h['X-Button-Id'] = ui.button; }
    return Object.keys(h).length ? h : null;
  };
  // 권한 변경 이력의 '화면·버튼' 칸 라벨. 맵에 없는 값은 원문, UNKNOWN·빈 값은 '알 수 없음', 둘 다면 '기록 없음'.
  admin.UI_LABELS = {
    screens: { admin_users: '사용자 관리', admin_perms: '권한 관리', admin_menus: '메뉴 관리', approvals_inbox: '결재함' },
    buttons: { approve: '승인', reject: '반려', menu_save: '저장', menu_order_save: '순서 저장', menu_order_reset: '기본 순서로', user_create: '등록', user_save: '저장', approver_save: '저장·결재자',
               user_lock: '잠금', user_unlock: '잠금 해제', user_retire: '퇴직 처리', user_restore: '복직', perm_save: '저장' }
  };
  function uiKnown(v) { return v != null && String(v) !== '' && String(v) !== 'UNKNOWN'; }
  admin.uiHtml = function (screen, button) {
    const hs = uiKnown(screen), hb = uiKnown(button);
    if (!hs && !hb) return '<span class="ad-note">기록 없음</span>';
    const unk = '<span class="ad-note">알 수 없음</span>';
    const sc = hs ? esc(admin.UI_LABELS.screens[screen] || screen) : unk;
    const bt = hb ? esc(admin.UI_LABELS.buttons[button] || button) : unk;
    return sc + ' [' + bt + ']';
  };
  // 로그인한 사람 본인인가(서버 SelfChange 와 같은 기준 = 세션 사번).
  // ⚠️ 화면은 본인 행의 버튼을 숨기기만 한다 — 실제 차단은 서버 SelfChange·MenuService(사번은 자기신고).
  admin.isSelf = function (u, emp) { return !!emp && !!u && String(u.emp_no) === String(emp); };

  admin.VIEWS = { users: '사용자 관리', perms: '권한 관리', menus: '메뉴 관리', audit: '접근 이력', collect: '사업계획 수집 요청' };
  admin.VIEW_HINTS = {
    users: '사번(숫자 7자리)으로 사용자를 등록·수정합니다. 삭제하지 않고 퇴직 처리해 이력을 남깁니다.',
    perms: '메뉴 권한을 주면 조회가 기본입니다. 결재는 결재 기능이 확인된 메뉴에서만 줄 수 있습니다.',
    menus: '역할별로 어떤 화면을 볼 수 있는지 정합니다 — 화면 노출만 정합니다(보안 경계가 아닙니다).',
    audit: '로그인·화면 열람·API 호출 기록입니다. 사번이 "자기신고"인 행은 위조될 수 있습니다.',
    collect: "영업부서가 요청한 기관을 기관 단위로 묶어 보여 줍니다. 개발부서 팀장이 목록을 내려받아 수집하고, 보낸 기관은 '수집 중'으로 표시합니다. 수집한 파일을 반입하면 그 기관의 요청은 '반영됨'이 됩니다. 사업계획을 찾지 못해 관련 뉴스 파일을 반입하면 그 요청은 '뉴스로 대체'가 됩니다."
  };
  admin.EVENT_LABELS = {
    LOGIN_OK: '로그인 성공', LOGIN_FAIL: '로그인 실패', LOGOUT: '로그아웃',
    SCREEN_VIEW: '화면 열람', API: 'API 호출', DENIED: '접근 거부'
  };
  admin.STATUS_LABELS = { ACTIVE: '사용', LOCKED: '잠김', RETIRED: '퇴직' };
  // 권한 변경 이력(PERM_CHANGE_LOG)의 항목·값 라벨 — 모르는 값은 원문을 그대로 보인다.
  admin.PERM_ITEM_LABELS = {
    'user:APPROVER': '상위 결재자',
    'user:APPROVER_MODE': '결재자 지정 방식',
    'user:APPROVER_RELEASED': '직급 변경으로 결재자 지정 해제',
  };
  admin.permItemLabel = function (item, navApi) {
    const k = String(item == null ? '' : item);
    if (k.indexOf('menu_order:') === 0) return '메뉴 순서 — ' + admin.orderGroupTitle(k.slice('menu_order:'.length), navApi);
    return admin.PERM_ITEM_LABELS[k] || k;
  };
  // 값 라벨 — APPROVER_MODE 의 AUTO/MANUAL, 해제 이력의 이후 값 RANK(= 직급이 바뀌어 풀림). 사번 등은 그대로 둔다.
  admin.permValueLabel = function (item, value, isAfter) {
    const v = value == null ? '' : String(value);
    if (String(item || '').indexOf('menu_order:') === 0) {   // 'v1:2,1,3'(카탈로그 판 + 기본 순서 기준 위치) · 'v1:DEFAULT'
      const m = /^v\d+:(.*)$/.exec(v);
      const body = m ? m[1] : v;
      return body === 'DEFAULT' ? '기본 순서' : (body ? '기본 순서의 ' + body.split(',').join(', ') + '번째 순' : '');
    }
    if (item === 'user:APPROVER_MODE') return v === 'AUTO' ? '자동' : (v === 'MANUAL' ? '수동 지정' : v);
    return item === 'user:APPROVER_RELEASED' && isAfter && v === 'RANK' ? '직급 변경' : v;
  };
  const FIELD_KO = { view: '조회', write: '작성', edit: '수정', approve: '결재' };   // 체크박스 접근성 이름용
  const DEFAULT_GRADES = { NONE: '해당 없음', TEAM_LEAD: '팀장급', DEPT_HEAD: '부장급', EXECUTIVE: '대표급' };

  // 쪽 크기 — 사용자 관리·접근 이력이 같은 선택지를 쓴다(서버 접근 이력의 상한 200 이내).
  admin.PAGE_SIZES = [5, 10, 30, 50, 100];
  admin.DEFAULT_PAGE_SIZE = 10;
  admin.normPageSize = function (n) {
    const v = Number(n);
    return admin.PAGE_SIZES.indexOf(v) >= 0 ? v : admin.DEFAULT_PAGE_SIZE;
  };
  // 목록을 쪽으로 자른다(0부터). 쪽 번호가 범위를 벗어나면 가장 가까운 쪽으로 맞춘다.
  admin.pageSlice = function (items, page, size) {
    const list = items || [];
    const sz = admin.normPageSize(size);
    const pages = Math.max(1, Math.ceil(list.length / sz));
    const p = Math.min(Math.max(0, Number(page) || 0), pages - 1);
    return { items: list.slice(p * sz, p * sz + sz), page: p, pages: pages, total: list.length, size: sz };
  };

  // ── 결재라인(상위 결재자) ────────────────────────────────────────────
  admin.APPROVER_STATE_LABELS = {
    AUTO_OK: '자동', TOP: '최상위', NEEDS: '지정 필요', MANUAL_OK: '지정', MANUAL_INVALID: '재지정 필요'
  };

  function who(u) { return u.name + (u.position_title ? '(' + u.position_title + ')' : ''); }

  // 결재 체인 문장. 서버가 준 chain(가까운 결재자부터)을 그대로 잇는다.
  admin.chainText = function (u) {
    if (!u) return '';
    if (u.approver_state === 'TOP') return '최상위 — 위로 올라갈 결재자가 없습니다';
    const chain = u.chain || [];
    if (!chain.length) return u.approver_note || '결재자가 정해지지 않았습니다';
    return chain.map(function (c) { return who(c) + (c.status !== 'ACTIVE' ? ' [' + (admin.STATUS_LABELS[c.status] || c.status) + ']' : ''); }).join(' → ');
  };

  // 결재자로 고를 수 있는 사람 — 사용 중이고, 결재 등급이 있고, 자기 자신이 아니고, 고리를 만들지 않는 사람.
  // 서버가 같은 검사를 다시 한다(화면 검사는 선택지를 줄여 줄 뿐).
  admin.approverCandidates = function (users, user, selfEmp) {
    return (users || []).filter(function (c) {
      if (c.emp_no === user.emp_no || c.status !== 'ACTIVE' || c.approval_grade === 'NONE') return false;
      if (selfEmp && c.emp_no === selfEmp) return false;   // 로그인한 사람은 결재자로 정하지 못한다(다른 관리자가 한다)
      return !(c.chain || []).some(function (x) { return x.emp_no === user.emp_no; });
    });
  };

  // 결재자 select 구성. candidates=고를 수 있는 사람, kept=현재 지정값이 후보 밖일 때 남겨 둘 사람(없으면 null),
  // selfOmitted=본인이 원래 후보 조건을 만족하는데 본인이라 빠졌는가(안내 문구를 보일지 결정).
  admin.approverChoices = function (users, user, current, selfEmp) {
    const list = users || [];
    const cands = admin.approverCandidates(list, user, selfEmp);
    const out = { candidates: cands, kept: null, selfOmitted: false };
    if (selfEmp) out.selfOmitted = admin.approverCandidates(list, user).some(function (c) { return c.emp_no === selfEmp; });
    if (current && !cands.some(function (c) { return c.emp_no === current; })) {
      const p = list.filter(function (x) { return x.emp_no === current; })[0];
      out.kept = { emp_no: current, name: p ? p.name : '', isSelf: !!selfEmp && current === selfEmp };
      if (out.kept.isSelf) out.selfOmitted = false;   // '본인, 현재 지정' 옵션이 이미 설명하므로 안내를 겹치지 않는다(qa 11-16 P2-2)
    }
    return out;
  };
  // 반환값은 HTML 이 아니라 글자다 — 호출처에서 반드시 esc() 로 감싼다(이름은 관리자가 입력한 값).
  admin.keptApproverLabel = function (k) {
    return (k.name ? k.name + ' (' + k.emp_no + ')' : k.emp_no) +
      (k.isSelf ? ' — 본인, 현재 지정(바꾸지 않으면 그대로)' : ' — 현재 지정, 지금은 고를 수 없음');
  };

  // 지정 필요·재지정 필요인 사용 중 사용자 수(퇴직자는 세지 않는다).
  admin.approverAttention = function (users) {
    return (users || []).filter(function (u) {
      return u.status !== 'RETIRED' && (u.approver_state === 'NEEDS' || u.approver_state === 'MANUAL_INVALID');
    }).length;
  };

  // 폼의 select 값('' = 자동) → 서버에 보낼 변경. 바뀐 게 없으면 null.
  admin.approverChange = function (u, value) {
    const v = String(value || '');
    if (!v) return u.approver_mode === 'AUTO' ? null : { mode: 'AUTO', approver_emp_no: null };
    if (u.approver_mode === 'MANUAL' && u.approver_emp_no === v) return null;
    return { mode: 'MANUAL', approver_emp_no: v };
  };

  // 회사 직급(낮은 쪽부터). 팀장 아래는 모두 팀원급. 서버 Ranks.LIST 와 같다(/sysadmin/meta 가 주면 그쪽을 쓴다).
  admin.RANKS = ['계장', '대리', '과장', '차장', '수석차장', '팀장', '부장', '본부장', '대표'];

  admin.isEmpNo = function (v) { return /^[0-9]{7}$/.test(String(v == null ? '' : v).trim()); };

  // 등록·수정 폼 검사 — 서버도 다시 검사한다(화면 검사를 믿지 않는다). 문제가 없으면 ''.
  // 틀린 칸마다 하나씩 [{field: 'emp_no'|'name'|'role', msg}] — 칸 오류로 표시하고 첫 칸만 커서·흔들기(사용자 12-15).
  admin.userFormErrors = function (f, isNew) {
    const form = f || {}, out = [];
    if (isNew && !admin.isEmpNo(form.emp_no)) out.push({ field: 'emp_no', msg: '사번은 숫자 7자리여야 합니다.' });
    const name = String(form.name == null ? '' : form.name).trim();
    if (!name || name.length > 50) out.push({ field: 'name', msg: '이름은 1~50자로 입력하세요.' });
    if (!form.role) out.push({ field: 'role', msg: '역할을 선택하세요.' });
    return out;
  };
  admin.userFormError = function (f, isNew) {   // 첫 문장(기존 시험용)
    const e = admin.userFormErrors(f, isNew);
    return e.length ? e[0].msg : '';
  };

  // 체크 한 칸을 바꿨을 때의 새 행. 조회를 끄면 나머지가 꺼지고, 작성·수정·결재를 켜면 조회가 따라 켜진다.
  // 결재는 결재 기능이 없는 메뉴(approvable=false)에서는 켤 수 없다.
  admin.togglePerm = function (row, field, checked) {
    const r = { menu_key: row.menu_key, label: row.label, approvable: !!row.approvable, source: row.source,
                view: !!row.view, write: !!row.write, edit: !!row.edit, approve: !!row.approve };
    if (field === 'approve' && !r.approvable) return r;
    r[field] = !!checked;
    if (field === 'view' && !r.view) { r.write = false; r.edit = false; r.approve = false; }
    else if (r.write || r.edit || r.approve) r.view = true;
    return r;
  };

  // 서버로 보낼 것 — 바뀐 메뉴만(통째로 덮어쓰면 동시 수정이 서로를 지운다).
  admin.permChanges = function (before, after) {
    const was = {};
    (before || []).forEach(function (r) { was[r.menu_key] = r; });
    const out = [];
    (after || []).forEach(function (r) {
      const b = was[r.menu_key] || {};
      if (!!b.view !== !!r.view || !!b.write !== !!r.write || !!b.edit !== !!r.edit || !!b.approve !== !!r.approve) {
        out.push({ menu: r.menu_key, view: !!r.view, write: !!r.write, edit: !!r.edit, approve: !!r.approve });
      }
    });
    return out;
  };

  // 메뉴 관리 격자의 열 — 사이드바의 대표 메뉴 순서·이름을 따른다(서버의 옛 라벨 '권한관리' 등을 쓰지 않는다).
  admin.menuColumns = function (serverMenus, categories) {
    const have = {};
    (serverMenus || []).forEach(function (m) { have[m.key] = m; });
    const used = {};
    const cols = [];
    (categories || []).forEach(function (cat) {
      cat.items.forEach(function (it) {
        if (!it.key || !have[it.key] || used[it.key]) return;
        used[it.key] = true;
        const label = it.key === ADMIN_MENU ? '시스템 관리' : it.label;
        cols.push({ key: it.key, label: label, group: cat.title, serverOnly: !!have[it.key].server_only });
      });
    });
    (serverMenus || []).forEach(function (m) {
      if (!used[m.key]) cols.push({ key: m.key, label: m.label, group: '기타', serverOnly: !!m.server_only });
    });
    return cols;
  };

  // 메뉴 관리 '역할별 보이기' 표의 열(12-07) — 왼쪽 메뉴(nav.CATEGORIES)의 모든 항목을 보인다(준비중 포함).
  //  · kind 'key'  : 서버 메뉴 키가 있는 항목 — 체크로 켜고 끈다(menuColumns 와 같은 규칙, 키 하나에 열 하나).
  //                  map 키는 여러 메뉴가 같이 쓰므로 이름을 '기관 입찰 현황 묶음(…)'으로 하고 members 에 묶인 항목 이름을 둔다.
  //  · kind 'code' : 서버 키가 없는 항목(soon) — 현재 역할별 실제 노출만 읽기 전용으로 보인다(체크 칸 없음).
  //                  rule = '정하는 것' 짧은 글. 노출 계산은 nav.build·limitToRole 을 그대로 쓴다(새 규칙 없음).
  admin.codeRule = function (it) {
    if (it.withKey) return '서버 키 ' + it.withKey + '에 묶임' + ((it.onlyTeams || it.onlyRoles) ? ' + 코드 고정(' + (it.onlyTeams ? '팀' : '역할') + ')' : '');
    if (it.onlyRoles) return '코드 고정(역할)';
    return it.visibleWithTasks ? '코드 고정(영업 계열 또는 작업함)' : '코드 고정(영업 계열)';
  };
  admin.menuMatrix = function (serverMenus, categories) {
    const have = {};
    (serverMenus || []).forEach(function (m) { have[m.key] = m; });
    const members = {};   // 서버 키 → 그 키에 묶인 항목 이름(nav 순서)
    (categories || []).forEach(function (cat) {
      cat.items.forEach(function (it) {
        const k = it.key || it.withKey;
        if (!k) return;
        members[k] = members[k] || [];
        if (members[k].indexOf(it.label) < 0) members[k].push(it.label);
      });
    });
    const used = {};
    const cols = [];
    (categories || []).forEach(function (cat) {
      cat.items.forEach(function (it) {
        if (it.key) {
          if (!have[it.key] || used[it.key]) return;
          used[it.key] = true;
          let label = it.key === ADMIN_MENU ? '시스템 관리' : it.label;
          const grp = members[it.key] || [];
          if (it.key === 'map') label = '기관 입찰 현황 묶음(' + grp.join('·') + ')';
          cols.push({ kind: 'key', key: it.key, label: label, group: cat.title, serverOnly: !!have[it.key].server_only,
            members: it.key === 'map' ? grp : [] });
          return;
        }
        const id = it.id || 'soon:' + it.label;
        if (used[id]) return;
        used[id] = true;
        cols.push({ kind: 'code', key: id, label: it.label, group: cat.title, serverOnly: false,
          badge: it.tag === '' ? '' : (it.tag || '준비중'), rule: admin.codeRule(it) });
      });
    });
    (serverMenus || []).forEach(function (m) {
      if (!used[m.key]) cols.push({ kind: 'key', key: m.key, label: m.label, group: '기타', serverOnly: !!m.server_only, members: [] });
    });
    return cols;
  };
  // 한 역할의 현재 노출 — 서버 키 칸(cells)으로 nav.build + limitToRole 을 돌려 보이는 항목 id 집합을 만든다.
  admin.visibleIdsFor = function (cells, role, navApi) {
    const ids = {};
    if (!navApi) return ids;
    const ctx = { role: role, master: false };
    const built = navApi.limitToRole(navApi.build(cells || {}, ctx), ctx);
    built.forEach(function (cat) { cat.items.forEach(function (i) { ids[i.id] = true; }); });
    return ids;
  };
  function navOf() {
    if (root.nav) return root.nav;
    return (typeof require === 'function' && typeof module !== 'undefined') ? require('./nav.js') : null;
  }

  // 같은 그룹이 이어지는 구간을 묶는다(표 머리글의 colspan).
  admin.groupSpans = function (cols) {
    const out = [];
    (cols || []).forEach(function (c) {
      const last = out[out.length - 1];
      if (last && last.group === c.group) last.span += 1;
      else out.push({ group: c.group, span: 1 });
    });
    return out;
  };

  admin.gradeLabel = function (g, grades) { return (grades || DEFAULT_GRADES)[g] || '해당 없음'; };

  // ── 소속(조직 개편 U3) — 서버가 org_label 키를 주기 시작하면 켜진다 ──
  admin.ORG_WARNINGS = { ORG_ROLE_MISMATCH: '역할과 소속이 안 맞음', APPROVER_OTHER_UNIT: '결재자가 다른 부서', EXEC_SCOPE_EMPTY: '열람 부서 없음' };
  // 서버가 소속 칸을 주는가(키가 한 번이라도 있으면 true; null 값도 '키 있음'이다).
  admin.hasOrg = function (users) {
    return (users || []).some(function (u) { return !!u && Object.prototype.hasOwnProperty.call(u, 'org_label'); });
  };
  // GET /sysadmin/org-units 의 units[] → [{cd,label,level,enabled}]. 키 이름이 확정 전이라 unit_cd|cd, unit_name|name, label 을 모두 받는다.
  admin.normUnits = function (list) {
    const arr = (Array.isArray(list) ? list : []).filter(Boolean);
    const nameOf = {};
    arr.forEach(function (u) { nameOf[u.unit_cd || u.cd] = u.unit_name || u.name || ''; });
    return arr.map(function (u) {
      const cd = String(u.unit_cd || u.cd || '');
      const lv = u.unit_level || u.level || '';
      const pre = lv === 'TEAM' && u.parent_cd && nameOf[u.parent_cd] ? nameOf[u.parent_cd] + ' ' : '';
      return { cd: cd, level: lv, label: String(u.label || (pre + (u.unit_name || u.name || '')) || cd),
        enabled: !(u.enabled === 0 || u.enabled === false) };
    }).filter(function (u) { return /^[A-Z_]{1,30}$/.test(u.cd); });
  };
  admin.unitMap = function (units) { const m = {}; (units || []).forEach(function (u) { m[u.cd] = u.label; }); return m; };
  admin.orgOptions = function (units, selected) {
    const list = (units || []).filter(function (u) { return u.enabled || u.cd === selected; });
    const has = list.some(function (u) { return u.cd === selected; });
    return (selected ? '' : '<option value="">소속 선택</option>') +
      (selected && !has ? '<option value="' + esc(selected) + '" selected>' + esc(selected) + '</option>' : '') +
      list.map(function (u) {
        return '<option value="' + esc(u.cd) + '"' + (u.cd === selected ? ' selected' : '') + '>' + esc(u.label) + '</option>';
      }).join('');
  };
  // 소속 칸: 글자 + (있으면) 경고 배지 + (본부장이면) 열람 부서. org_scope 는 단위 코드 배열이라고 가정한다.
  admin.orgCell = function (u, map) {
    const label = u.org_label ? esc(u.org_label) : '<span class="ad-note">미지정</span>';
    const warn = u.org_warning ? ' <span class="ad-badge warn">' + esc(admin.ORG_WARNINGS[u.org_warning] || u.org_warning) + '</span>' : '';
    const scope = Array.isArray(u.org_scope) && u.org_scope.length ? '<div class="ad-note">열람: ' + u.org_scope.map(function (x) {
      const cd = x && typeof x === 'object' ? (x.unit_cd || x.cd || '') : String(x);
      return esc((map && map[cd]) || (x && x.label) || cd);
    }).join(', ') + '</div>' : '';
    return label + warn + scope;
  };

  // UTC ISO → 한국시간 'YYYY-MM-DD HH:mm:ss'. 읽을 수 없으면 원문.
  admin.formatTime = function (iso) {
    const t = Date.parse(String(iso || ''));
    if (isNaN(t)) return String(iso || '');
    return new Date(t + 9 * 3600 * 1000).toISOString().replace('T', ' ').slice(0, 19);
  };

  admin.maskIp = function (ip) {
    const v = String(ip || '');
    const m = v.match(/^(\d+\.\d+\.\d+)\.\d+$/);
    return m ? m[1] + '.*' : (v.indexOf(':') >= 0 ? v.split(':').slice(0, 2).join(':') + ':*' : v);
  };

  // CSV — 엑셀에서 열 때 수식으로 실행되지 않게 = + - @ 로 시작하는 칸 앞에 ' 를 붙인다(CSV 인젝션 방어).
  admin.csvCell = function (v) {
    let t = v == null ? '' : String(v);
    if (/^[=+\-@\t\r]/.test(t)) t = "'" + t;
    return '"' + t.replace(/"/g, '""') + '"';
  };
  admin.auditCsv = function (items) {
    const head = ['시각(KST)', '사번', '신원', '이벤트', '메서드', '경로', '결과', 'IP', '상세'];
    const lines = [head.map(admin.csvCell).join(',')];
    (items || []).forEach(function (r) {
      lines.push([admin.formatTime(r.occurred_at), r.emp_no || '', r.emp_verified ? '검증됨' : '자기신고',
        admin.EVENT_LABELS[r.event_type] || r.event_type, r.http_method || '', r.req_path || '',
        r.status_code == null ? '' : r.status_code, admin.maskIp(r.client_ip), r.detail || ''].map(admin.csvCell).join(','));
    });
    return lines.join('\r\n');
  };

  // ── 렌더·배선 ───────────────────────────────────────────────────────
  function esc(s) {
    if (root.logic && root.logic.esc) return root.logic.esc(s);
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function el(id) { return document.getElementById(id); }

  let view = 'users';
  admin.currentView = function () { return view; };
  // 사이드바 항목이 부른다. 이미 열려 있으면 바로 다시 그리고, 아니면 mount가 그린다.
  admin.showView = function (v) {
    if (!admin.VIEWS[v]) return;
    // 메뉴 순서의 저장 안 한 변경(orderDraft)은 보기를 옮겨도 남는다 — 묻는 곳은 탭 [×] 닫기뿐(app.tabCloseGuard, 사용자 11-29)
    view = v;
    if (el('ad-body')) paint();
  };

  function myEmp() {
    try { return String(((root.store && root.store.loadSession && root.store.loadSession()) || {}).emp || ''); } catch (e) { return ''; }
  }
  function api(method, url, body, ui) {
    const init = { method: method };
    const hdr = admin.headersFor(ui, body !== undefined);
    if (hdr) init.headers = hdr;
    if (body !== undefined) init.body = JSON.stringify(body);
    return fetch(url, init).then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (j) {
        if (!r.ok) {
          const e = new Error(j.detail || ('요청에 실패했습니다 (' + r.status + ')'));
          e.status = r.status;
          throw e;
        }
        return j;
      });
    });
  }
  function fail(e) {
    if (e && (e.status === 401 || e.status === 403)) {
      return e.status === 401 ? '로그인이 필요합니다. 사번으로 다시 로그인해 주세요.' : '이 기능을 쓸 권한이 없습니다.';
    }
    return (e && e.message) || '서버에 연결하지 못했습니다.';
  }
  function say(text, bad) {
    const m = el('ad-flash');
    if (!m) return;
    m.textContent = text || '';
    m.className = 'ad-flash' + (bad ? ' bad' : '');
  }

  // ── 메뉴 순서(전 직원 공통) — 순수 규칙. 규격: handoff/agents/design-reviewer/2026-11-29_2018_adbfaeb5.md ──
  admin.orderSame = function (a, b) {
    if (!Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false;
    return a.every(function (x, i) { return x === b[i]; });
  };
  // ids 에서 id 를 dir(-1 위로, +1 아래로) 한 칸 옮긴 새 배열. 묶음 끝이거나 준비중↔만들어진 메뉴 경계를 넘으면 null.
  admin.orderMove = function (ids, id, dir, isSoon) {
    const list = ids || [];
    const i = list.indexOf(id);
    const j = i + dir;
    if (i < 0 || j < 0 || j >= list.length) return null;
    if (!!isSoon(list[i]) !== !!isSoon(list[j])) return null;
    const out = list.slice();
    out[i] = list[j];
    out[j] = list[i];
    return out;
  };
  // 저장할 묶음 = 화면 순서가 서버 순서와 다른 것. 기본 순서와 같으면 toDefault(DELETE 로 되돌린다).
  admin.orderDirty = function (groups, draftMap) {
    const out = [];
    (groups || []).forEach(function (g) {
      const d = draftMap && draftMap[g.group_id];
      if (!d || admin.orderSame(d, g.item_ids)) return;
      out.push({ group_id: g.group_id, item_ids: d, rev: g.rev, toDefault: admin.orderSame(d, g.default_ids) });
    });
    return out;
  };
  admin.orderGroupTitle = function (gid, navApi) {
    const n = navApi || root.nav;
    const m = n && n.ORDER_GROUPS ? n.ORDER_GROUPS.filter(function (x) { return x.id === gid; })[0] : null;
    if (!m) return gid;
    const cat = n.CATEGORIES.filter(function (c) { return c.id === m.cat; })[0];
    return (cat ? cat.title : m.cat) + (m.sub ? ' / ' + m.sub : '');
  };
  // 화면 모델: 서버 groups(+화면 순서 draftMap) → 대분류별 묶음별 항목. 이름·배지는 nav 전체 색인(권한과 무관 — 마스터에게 안 보이는 항목도 나온다).
  // 배지가 있으면 준비중. split = 준비중이 시작되는 줄 번호(없으면 -1). upOff/downOff = 묶음 끝이거나 준비중 경계.
  admin.orderSections = function (groups, draftMap, navApi) {
    const n = navApi || root.nav;
    if (!n || !n.ORDER_GROUPS) return [];
    const idx = n.orderItemIndex();
    const soonOf = function (id) { return !!(idx[id] && idx[id].badge); };
    const byId = {};
    (groups || []).forEach(function (g) { if (g && g.group_id) byId[g.group_id] = g; });
    const out = [];
    n.ORDER_GROUPS.forEach(function (m) {
      const g = byId[m.id];
      if (!g || !Array.isArray(g.item_ids)) return;
      const cat = n.CATEGORIES.filter(function (c) { return c.id === m.cat; })[0];
      let sec = out.length && out[out.length - 1].cat_id === m.cat ? out[out.length - 1] : null;
      if (!sec) { sec = { cat_id: m.cat, cat_title: cat ? cat.title : m.cat, groups: [] }; out.push(sec); }
      const cur = (draftMap && draftMap[m.id]) || g.item_ids;
      let split = -1;
      const items = cur.map(function (id, i) {
        const info = idx[id] || { label: id, badge: '' };
        const upSplit = i > 0 && soonOf(cur[i - 1]) !== soonOf(id);
        const downSplit = i < cur.length - 1 && soonOf(cur[i + 1]) !== soonOf(id);
        if (upSplit && soonOf(id)) split = i;
        return { id: id, label: info.label, badge: info.badge, moved: g.item_ids.indexOf(id) !== i,
                 upOff: i === 0 || upSplit, upWhy: upSplit, downOff: i === cur.length - 1 || downSplit, downWhy: downSplit };
      });
      sec.groups.push({ group_id: m.id, sub_title: m.sub, items: items, split: split, dirty: !admin.orderSame(cur, g.item_ids) });
    });
    return out;
  };
  admin.ORDER_SPLIT_TEXT = '여기부터 준비중 — 만들어진 메뉴 위로 올릴 수 없습니다';
  admin.orderHtml = function (sections) {
    function mv(it, dir, off, why, splitId) {
      const name = dir < 0 ? '위로' : '아래로';
      return '<button type="button" data-mv="' + dir + '" aria-label="' + esc(it.label + ' ' + name) + '"' + (off ? ' disabled' : '') +
        (off && why ? ' aria-describedby="' + esc(splitId) + '"' : '') + '>' + name + '</button>';
    }
    return (sections || []).map(function (s) {
      const catId = 'mo-cat-' + s.cat_id;
      return '<h4 class="mo-cat" id="' + esc(catId) + '">' + esc(s.cat_title) + '</h4>' + s.groups.map(function (g) {
        const subId = 'mo-sub-' + g.group_id;
        const splitId = 'mo-split-' + g.group_id;
        let html = '<div class="mo-group" role="group" aria-labelledby="' + esc(g.sub_title ? subId : catId) + '">' +
          (g.sub_title ? '<div class="mo-sub" id="' + esc(subId) + '">' + esc(g.sub_title) + '</div>' : '') + '<ol class="mo-items">';
        g.items.forEach(function (it, i) {
          if (i === g.split) html += '<li class="mo-split" role="none" id="' + esc(splitId) + '">' + esc(admin.ORDER_SPLIT_TEXT) + '</li>';
          html += '<li class="mo-row" data-g="' + esc(g.group_id) + '" data-id="' + esc(it.id) + '"><span class="mo-name">' + esc(it.label) +
            (it.badge ? ' <span class="ad-badge muted">' + esc(it.badge) + '</span>' : '') + '</span>' +
            mv(it, -1, it.upOff, it.upWhy, splitId) + mv(it, 1, it.downOff, it.downWhy, splitId) +
            '<span class="mo-moved">' + (it.moved ? '옮김' : '') + '</span></li>';
        });
        return html + '</ol></div>';
      }).join('');
    }).join('');
  };
  admin.orderMovedText = function (label, where, k, n) { return label + '을(를) ' + where + ' ' + k + '번째로 옮겼습니다(' + n + '개 중).'; };
  admin.orderSaveFailText = function (cause) {
    const c = String(cause == null ? '' : cause).replace(/[.\s]+$/, '');
    return '메뉴 순서를 저장하지 못했습니다. ' + (c ? c + '. ' : '') + '다시 [저장]을 누르세요.';
  };
  admin.orderPartialText = function (saved, left) { return '일부는 저장되었습니다(저장한 소제목 ' + saved + '곳, 남은 변경 ' + left + '곳).'; };
  // 변경 이력(PERM_CHANGE_LOG 중 menu_order:*). 서버 변경 없이 /sysadmin/perm-changes(emp 없음, 최근 100건)에서 화면이 거른다.
  // 대상 사번이 없는 행이라 '전 직원 공통'으로 보인다.
  admin.orderHistoryHtml = function (items, navApi) {
    const rows = (items || []).filter(function (h) { return String(h.item || '').indexOf('menu_order:') === 0; }).slice(0, 10);
    const head = '<h4 class="ad-sub">변경 이력</h4>';
    return head + '<table class="ad-table"><thead><tr><th>시각</th><th>변경자</th><th>대상</th><th>화면·버튼</th><th>묶음</th><th>이전</th><th>이후</th></tr></thead><tbody>' +
      (rows.length ? '' : tblEmpty.rowHtml(7, { text: '아직 순서 변경 이력이 없습니다.' })) +
      rows.map(function (h) {
        return '<tr><td>' + esc(admin.formatTime(h.changed_at)) + '</td><td><span class="mono">' + esc(h.actor_emp_no || '-') + '</span> ' +
          (h.emp_verified ? '<span class="ad-badge ok">검증됨</span>' : '<span class="ad-badge muted">자기신고</span>') + '</td><td>전 직원 공통</td><td>' +
          admin.uiHtml(h.screen_id, h.button_id) + '</td><td>' + esc(admin.permItemLabel(h.item, navApi)) + '</td><td>' +
          esc(admin.permValueLabel(h.item, h.before_value, false)) + '</td><td>' + esc(admin.permValueLabel(h.item, h.after_value, true)) + '</td></tr>';
      }).join('') + '</tbody></table>';
  };

  function sizeSelect(id, size) {
    return '<label class="ad-inline">쪽당 <select id="' + id + '">' + admin.PAGE_SIZES.map(function (n) {
      return '<option value="' + n + '"' + (n === size ? ' selected' : '') + '>' + n + '개</option>';
    }).join('') + '</select></label>';
  }
  function pagerHtml(prefix, page, pages) {
    return '<div class="ad-pager"><button id="' + prefix + '-prev"' + (page <= 0 ? ' disabled' : '') + '>이전</button><span>' +
      (page + 1) + ' / ' + pages + '</span><button id="' + prefix + '-next"' + (page + 1 >= pages ? ' disabled' : '') + '>다음</button></div>';
  }

  // ── 메뉴 관리(역할×메뉴 격자) — 예전 '권한관리' ─────────────────────────
  let loaded = null;      // 서버에서 받은 원본(diff의 기준)
  let draft = null;       // 화면에서 만진 값

  admin.render = function (container, payload, opts) {
    const g = admin.grid(payload);
    if (!g.rows.length) {
      container.innerHTML = '<p class="wf-empty">역할 정보를 불러오지 못했습니다.</p>';
      return;
    }
    const navApi = navOf();
    const cols = admin.menuMatrix(payload.menus, navApi && navApi.CATEGORIES);
    const selfRole = (opts && opts.selfRole) || '';
    const hasSelf = !!selfRole && g.rows.some(function (r) { return r.role === selfRole; });
    const hasCode = cols.some(function (c) { return c.kind === 'code'; });
    container.innerHTML =
      (hasSelf ? '<p class="ad-note" id="mg-self-note" style="margin:0 0 8px">본인 역할(' + esc(rl(selfRole)) + ') 줄은 다른 역할의 관리자가 바꿉니다.</p>' : '') +
      '<table class="ad-grid"' + (hasSelf ? ' aria-describedby="mg-self-note"' : '') + '><thead><tr><th rowspan="2" scope="col">역할</th>' +
      admin.groupSpans(cols).map(function (s) { return '<th colspan="' + s.span + '" scope="colgroup">' + esc(s.group) + '</th>'; }).join('') +
      '</tr><tr>' + cols.map(function (m) {
        if (m.kind === 'code') {
          return '<th scope="col" class="mg-code" style="background:var(--panel2);color:var(--muted);font-weight:normal">' + esc(m.label) +
            (m.badge ? ' <span class="ad-badge muted">' + esc(m.badge) + '</span>' : '') +
            '<br><span class="ad-so" style="font-size:13px">' + esc(m.rule) + ' · 읽기 전용</span></th>';
        }
        return '<th scope="col"' + (m.serverOnly ? ' title="서버 모드에서만 열립니다"' : '') + '>' +
          esc(m.label) + (m.serverOnly ? ' <span class="ad-so">*</span>' : '') + '</th>';
      }).join('') + '</tr></thead><tbody>' +
      g.rows.map(function (r) {
        const mine = hasSelf && r.role === selfRole;
        const vis = admin.visibleIdsFor(r.cells, r.role, navApi);
        return '<tr><th scope="row">' + esc(rl(r.role)) + (mine ? ' <span class="ad-badge">본인 역할</span>' : '') + '</th>' + cols.map(function (m) {
          if (m.kind === 'code') {
            return '<td class="mg-code" data-code-role="' + esc(r.role) + '" data-code-id="' + esc(m.key) +
              '" style="background:var(--panel2);color:var(--muted)">' + (vis[m.key] ? '보임' : '안 보임') + '</td>';
          }
          const on = r.cells[m.key] ? ' checked' : '';
          return '<td><input type="checkbox" data-role="' + esc(r.role) +
            '" data-menu="' + esc(m.key) + '"' + on + (mine ? ' disabled aria-describedby="mg-self-note"' : '') +
            ' aria-label="' + esc(rl(r.role) + ' ' + m.label) + '"></td>';
        }).join('') + '</tr>';
      }).join('') + '</tbody></table>' +
      '<p class="ad-note"><span class="ad-so">*</span> 표시는 서버 모드 전용입니다 — ' +
      'file://로 열면 켜져 있어도 보이지 않습니다.</p>' +
      (hasCode ? '<p class="ad-note" id="mg-code-note">회색 열은 서버 키가 없는 메뉴입니다 — 체크로 바꿀 수 없고, 위 체크 상태와 코드에 정해 둔 역할·팀 규칙으로 지금 보이는지만 나타냅니다. ' +
        '준비중 메뉴도 왼쪽 메뉴에는 보입니다.</p>' : '');
  };

  // 체크가 바뀌면 회색 열(읽기 전용 노출)을 새 값으로 다시 계산한다.
  function refreshCodeCells(container, roles) {
    const navApi = navOf();
    if (!navApi) return;
    const cache = {};
    container.querySelectorAll('td[data-code-role]').forEach(function (td) {
      const role = td.dataset.codeRole;
      if (!cache[role]) cache[role] = admin.visibleIdsFor((roles || {})[role], role, navApi);
      td.textContent = cache[role][td.dataset.codeId] ? '보임' : '안 보임';
    });
  }

  function collect() {
    const out = {};
    el('ad-grid').querySelectorAll('input[type=checkbox]').forEach(function (box) {
      const role = box.dataset.role;
      out[role] = out[role] || {};
      out[role][box.dataset.menu] = box.checked;
    });
    return out;
  }

  function paintMenusGrid() {
    if (!el('ad-grid') || !loaded) return;   // 응답이 늦게 와서 화면이 이미 바뀐 경우
    admin.render(el('ad-grid'), { menus: loaded.menus, roles: draft }, { selfRole: selfRole });
    el('ad-grid').querySelectorAll('input[type=checkbox]').forEach(function (box) {
      box.onchange = function () {
        draft = collect();
        refreshCodeCells(el('ad-grid'), draft);
        say(admin.lockCheck(draft), true);
      };
    });
    say('');
  }

  // 로그인한 사람의 역할 — 사용자 목록의 본인 행. 목록이 없으면 한 번 불러온다. 모르면 '' (줄을 잠그지 않는다).
  let selfRole = '';
  function ensureSelfRole() {
    const emp = myEmp();
    if (!emp) { selfRole = ''; return Promise.resolve(''); }
    function pick() {
      const me = users.filter(function (u) { return admin.isSelf(u, emp); })[0];
      selfRole = (me && me.role) || '';
      return selfRole;
    }
    if (users.length) return Promise.resolve(pick());
    return api('GET', '/sysadmin/users').then(function (res) { users = res.users || []; return pick(); })
      .catch(function () { selfRole = ''; return ''; });
  }

  function loadMenus() {
    return ensureSelfRole().then(function () { return fetch('/menus'); }).then(function (r) {
      if (!r.ok) throw new Error('menus ' + r.status);
      return r.json();
    }).then(function (body) {
      loaded = body;
      draft = JSON.parse(JSON.stringify(body.roles || {}));
      paintMenusGrid();
    }).catch(function () {
      if (el('ad-grid')) el('ad-grid').innerHTML = '<p class="wf-empty">메뉴 정보를 불러오지 못했습니다.</p>';
    });
  }

  function saveMenus() {
    const warn = admin.lockCheck(draft);
    if (warn) { say(warn, true); return; }
    const changes = admin.diff(loaded.roles, draft);
    if (!changes.length) { say('바뀐 것이 없습니다.'); return; }
    api('PUT', '/menus', { changes: changes }, admin.UI.menuSave).then(function () {
      // 내 소속의 권한이 바뀌었을 수 있다 — 탭을 즉시 다시 계산한다.
      if (root.app && root.app.applyMenuPermissions) root.app.applyMenuPermissions();
      return loadMenus().then(function () { say(changes.length + '건을 저장했습니다.'); });
    }).catch(function (e) { say(fail(e), true); });
  }

  // 메뉴 관리 = 밑줄 탭 둘 [역할별 보이기][메뉴 순서](규격 adbfaeb5 ①). 탭마다 저장 줄이 따로다.
  let menusTab = 'roles';
  let orderLoaded = null;    // 서버 GET /menu-order 의 groups(rev 포함)
  let orderDraft = null;     // {group_id: [id…]} 화면에서 만진 순서
  let orderHist = [];
  let orderSeq = 0;          // 늦게 온 응답이 새 화면을 덮지 않게
  const MENUS_TABS = [{ key: 'roles', label: '역할별 보이기' }, { key: 'order', label: '메뉴 순서' }];

  let orderSaving = false;   // 저장 요청이 오가는 동안 목록을 잠근다

  function orderDirtyCount() { return orderLoaded && orderDraft ? admin.orderDirty(orderLoaded, orderDraft).length : 0; }
  // 저장 안 한 순서 변경의 소제목 묶음 수. 탭 [×] 닫기 확인(app.tabCloseGuard)이 쓴다. 화면을 다시 그리거나 보기·탭을 옮겨도 draft는 남는다(사용자 11-29).
  admin.orderDirtyCount = orderDirtyCount;
  // 변경을 버린다 — 탭을 [버리고 닫기] 했을 때만 부른다. 다음에 열면 서버 최신으로 시작한다.
  // 로그아웃(app.resetScreens)에서도 조용히 부른다 — 다음 로그인(다른 마스터)에 이어지지 않게 보기 탭도 처음('역할별 보이기')으로.
  admin.discardOrderDraft = function () { orderDraft = null; orderLoaded = null; orderSeq += 1; menusTab = 'roles'; };
  admin.ORDER_HINT = '모든 직원의 왼쪽 메뉴 순서를 정합니다.';
  // 화면 머리말 — 메뉴 관리는 탭에 따라 설명이 다르다.
  admin.viewHint = function (v, tab) { return v === 'menus' && tab === 'order' ? admin.ORDER_HINT : admin.VIEW_HINTS[v]; };
  function paintHead() {
    if (el('ad-head')) el('ad-head').innerHTML = esc(admin.VIEWS[view]) + ' <span class="dg-hint">— ' + esc(admin.viewHint(view, menusTab)) + '</span>';
  }

  function menusTabsHtml() {
    return MENUS_TABS.map(function (t) {
      const on = t.key === menusTab;
      return '<button type="button" role="tab" id="mg-tab-' + t.key + '" class="' + (on ? 'on' : '') + '" aria-selected="' + on +
        '" aria-controls="mg-panel" tabindex="' + (on ? 0 : -1) + '" data-t="' + t.key + '">' + esc(t.label) + '</button>';
    }).join('');
  }
  function paintMenusShell() {
    el('ad-body').innerHTML = '<div id="mg-tabs" class="ap-tabs" role="tablist" aria-label="메뉴 관리 보기">' + menusTabsHtml() + '</div>' +
      '<div id="mg-panel" role="tabpanel" aria-labelledby="mg-tab-' + menusTab + '"></div>';
    const tabs = el('mg-tabs');
    tabs.querySelectorAll('button').forEach(function (b) {
      b.onclick = function () { switchMenusTab(b.dataset.t); };
      b.onkeydown = function (e) {   // 화살표는 포커스만 옮긴다(누르면 전환)
        if (['ArrowRight', 'ArrowLeft', 'Home', 'End'].indexOf(e.key) < 0) return;
        const list = Array.prototype.slice.call(tabs.querySelectorAll('button'));
        const at = e.key === 'Home' ? 0 : e.key === 'End' ? list.length - 1 : (list.indexOf(b) + (e.key === 'ArrowRight' ? 1 : list.length - 1)) % list.length;
        list[at].focus();
        e.preventDefault();
      };
    });
  }
  function switchMenusTab(next) {
    if (next === menusTab) return;
    menusTab = next;   // 순서 변경(orderDraft)은 탭을 옮겨도 남는다 — 확인창 없음
    paintHead();
    paintMenusShell();
    paintMenusPanel();
    const b = el('mg-tab-' + next);
    if (b) b.focus();
  }
  function paintMenusPanel() {
    say('');
    if (menusTab === 'order') paintOrder(); else paintRoles();
  }
  function paintMenus() {
    loaded = null; draft = null;   // 역할 격자는 서버 값으로 새로. 메뉴 순서의 orderDraft·menusTab은 남긴다(저장·[변경 취소]·탭 닫아 버림 때만 비움)
    orderSeq += 1;
    paintMenusShell();
    paintMenusPanel();
  }

  function paintRoles() {   // 옛 paintMenus 본문 — 격자는 그대로
    el('mg-panel').innerHTML = '<div id="ad-grid"></div>' +
      '<div id="ad-actions"><button id="ad-save">저장</button><button id="ad-reset">변경 취소</button></div>';
    el('ad-save').onclick = saveMenus;
    el('ad-reset').onclick = function () {
      draft = JSON.parse(JSON.stringify(loaded.roles || {}));
      paintMenusGrid();
    };
    loadMenus();
  }

  // ── 메뉴 순서 탭 ───────────────────────────────────────────────────
  function orderSoonOf() {
    const idx = root.nav.orderItemIndex();
    return function (id) { return !!(idx[id] && idx[id].badge); };
  }
  function resetOrderDraft() {
    orderDraft = {};
    orderLoaded.forEach(function (g) { orderDraft[g.group_id] = (g.item_ids || []).slice(); });
  }
  // refresh = 서버 최신으로 바꿀 묶음 id(409로 어긋난 묶음). 그 밖에 저장 안 한 묶음은 draft와 불러온 rev를 그대로 둔다 —
  // 그대로 저장하면 다른 관리자가 먼저 바꾼 경우 서버가 409로 알려 준다.
  function paintOrder(refresh) {
    if (view !== 'menus' || menusTab !== 'order' || !el('mg-panel')) return Promise.resolve();
    const seq = (orderSeq += 1);
    el('mg-panel').innerHTML = '<p class="wf-empty">메뉴 순서를 불러오는 중입니다.</p>';
    return Promise.all([api('GET', '/menu-order'),
      api('GET', '/sysadmin/perm-changes').catch(function () { return { items: [] }; })]).then(function (res) {   // 이력은 못 불러와도 편집은 된다
      if (seq !== orderSeq || view !== 'menus' || menusTab !== 'order' || !el('mg-panel')) return;
      const fresh = (res[0] && res[0].groups) || [];
      const oldLoaded = orderLoaded || [];
      const oldDraft = orderDraft || {};
      const keep = {};
      if (orderLoaded && orderDraft) {
        admin.orderDirty(orderLoaded, orderDraft).forEach(function (d) {
          if ((refresh || []).indexOf(d.group_id) < 0) keep[d.group_id] = true;
        });
      }
      orderDraft = {};
      orderLoaded = fresh.map(function (g) {
        const old = keep[g.group_id] ? oldLoaded.filter(function (x) { return x.group_id === g.group_id; })[0] : null;
        orderDraft[g.group_id] = old ? (oldDraft[g.group_id] || []).slice() : (g.item_ids || []).slice();
        return old || g;
      });
      orderHist = (res[1] && res[1].items) || [];
      paintOrderShell();
    }).catch(function () {
      if (seq !== orderSeq || view !== 'menus' || menusTab !== 'order' || !el('mg-panel')) return;
      el('mg-panel').innerHTML = '<p class="wf-empty">메뉴 순서를 불러오지 못했습니다. 서버 연결을 확인한 뒤 새로 고침하세요.</p>';
    });
  }
  function paintOrderShell() {
    if (!admin.orderSections(orderLoaded, orderDraft).length) {   // 서버 카탈로그가 꺼져 있으면 groups 가 빈 배열
      el('mg-panel').innerHTML = '<p class="wf-empty">메뉴 순서를 바꿀 수 없습니다. 왼쪽 메뉴는 기본 순서로 보입니다.</p>';
      return;
    }
    el('mg-panel').innerHTML = '<div class="mo-wrap">' +
      '<p class="ad-note">모든 직원의 왼쪽 메뉴 순서를 정합니다. 같은 소제목 안에서만 옮길 수 있습니다.</p>' +
      '<p class="ad-note">역할에 따라 일부 메뉴는 보이지 않지만, 보이는 메뉴의 순서는 모두 같습니다.</p>' +
      '<div id="mo-list"></div>' +
      '<div id="mo-actions"><span id="mo-dirty" class="ad-note"></span><button type="button" id="menu_order_save">저장</button>' +
      '<button type="button" id="mo-cancel">변경 취소</button><span class="mo-sep" aria-hidden="true"></span>' +
      '<button type="button" id="menu_order_reset">기본 순서로 되돌리기</button></div>' +
      '</div><div class="mo-hist">' + admin.orderHistoryHtml(orderHist) + '</div>';
    el('mo-list').onclick = function (e) {
      const b = e.target.closest ? e.target.closest('button[data-mv]') : null;
      const row = b ? b.closest('li.mo-row') : null;
      if (!b || !row || b.disabled) return;
      moveOrder(row.dataset.g, row.dataset.id, Number(b.dataset.mv));
    };
    el('menu_order_save').onclick = saveOrder;
    el('mo-cancel').onclick = function () {
      const had = orderDirtyCount() > 0;
      resetOrderDraft();
      paintOrderList();
      say(had ? '마지막으로 저장한 순서로 되돌렸습니다.' : '바뀐 것이 없습니다.');
    };
    el('menu_order_reset').onclick = function () {   // 목록만 기본값으로 — 반영은 [저장](DESIGN '초기화는 칸만 채우고 반영은 저장')
      const before = orderDirtyCount();
      orderLoaded.forEach(function (g) { orderDraft[g.group_id] = (g.default_ids || []).slice(); });
      paintOrderList();
      const changed = orderDirtyCount();
      say(before === 0 && changed === 0 ? '바뀐 것이 없습니다.' : '기본 순서로 바꿨습니다. [저장]을 눌러야 모든 직원에게 적용됩니다.');
    };
    paintOrderList();
  }
  // 목록만 다시 그린다. focus = {gid, id, dir} 이면 옮겨진 줄의 같은 단추로(경계에 닿아 꺼졌으면 같은 줄의 반대쪽) 포커스를 되돌린다.
  function paintOrderList(focus) {
    if (!el('mo-list') || !el('mo-dirty') || !orderLoaded || !orderDraft) return;   // 화면이 이미 바뀌었으면 조용히 끝낸다
    el('mo-list').innerHTML = admin.orderHtml(admin.orderSections(orderLoaded, orderDraft));
    const n = orderDirtyCount();
    el('mo-dirty').textContent = n ? '저장하지 않은 변경 ' + n + '건' : '';
    if (!focus) return;
    Array.prototype.some.call(el('mo-list').querySelectorAll('li.mo-row'), function (row) {
      if (row.dataset.g !== focus.gid || row.dataset.id !== focus.id) return false;
      let b = row.querySelector('button[data-mv="' + focus.dir + '"]');
      if (!b || b.disabled) b = row.querySelector('button:not([disabled])');
      if (b) b.focus();
      return true;
    });
  }
  function moveOrder(gid, id, dir) {
    if (orderSaving || !orderLoaded || !orderDraft) return;   // 저장 중에는 옮기지 않는다
    const g =(orderLoaded || []).filter(function (x) { return x.group_id === gid; })[0];
    if (!g) return;
    const cur = orderDraft[gid] || g.item_ids;
    const next = admin.orderMove(cur, id, dir, orderSoonOf());
    if (!next) return;
    orderDraft[gid] = next;
    paintOrderList({ gid: gid, id: id, dir: dir });
    const idx = root.nav.orderItemIndex();
    const m = root.nav.ORDER_GROUPS.filter(function (x) { return x.id === gid; })[0];
    const cat = root.nav.CATEGORIES.filter(function (c) { return c.id === (m && m.cat); })[0];
    say(admin.orderMovedText((idx[id] || { label: id }).label, (m && m.sub) || (cat && cat.title) || '', next.indexOf(id) + 1, next.length));
  }
  function saveOrder() {
    if (orderSaving || !orderLoaded || !orderDraft) return;
    const dirty = admin.orderDirty(orderLoaded, orderDraft);
    if (!dirty.length) { say('바뀐 것이 없습니다.'); return; }
    function lock(on) {
      orderSaving = on;
      ['menu_order_save', 'mo-cancel', 'menu_order_reset'].forEach(function (id) { if (el(id)) el(id).disabled = on; });
      if (el('mo-list')) el('mo-list').querySelectorAll('button').forEach(function (b) { if (on) b.disabled = true; });   // 풀 때는 목록을 다시 그려 경계 규칙대로 되돌린다
    }
    lock(true);
    let saved = 0;   // 저장이 끝난 소제목 묶음 수
    let p = Promise.resolve();
    dirty.forEach(function (d) {   // 묶음마다 요청 1건 = 이력 1행. 기본 순서로 돌아가는 묶음은 DELETE(버튼 menu_order_reset)
      p = p.then(function () {
        const url = '/menu-order/' + encodeURIComponent(d.group_id);
        return d.toDefault ? api('DELETE', url + '?rev=' + d.rev, undefined, admin.UI.menuOrderReset)
                           : api('PUT', url, { item_ids: d.item_ids, rev: d.rev }, admin.UI.menuOrderSave);
      }).then(function (g) {   // 저장된 묶음은 새 rev·순서로 바꿔 둔다 — 뒤 묶음이 실패해 다시 [저장]해도 이 묶음은 건너뛴다
        saved += 1;
        if (g && g.group_id && orderLoaded) orderLoaded = orderLoaded.map(function (x) { return x.group_id === g.group_id ? g : x; });
      });
    });
    function partial(left) { return saved > 0 ? ' ' + admin.orderPartialText(saved, left == null ? orderDirtyCount() : left) : ''; }
    p.then(function () {
      orderSaving = false;
      return paintOrder().then(function () {
        say('메뉴 순서를 저장했습니다. 다른 직원에게는 다음 접속 때 바뀝니다.');
        if (root.app && root.app.applyMenuOrder) root.app.applyMenuOrder(orderLoaded);   // 본인 사이드바는 바로
        if (el('menu_order_save')) el('menu_order_save').focus();
      });
    }).catch(function (e) {
      orderSaving = false;
      if (e && e.status === 409) {   // 다른 관리자가 먼저 바꿨다 — 어긋난 묶음만 최신으로 다시 불러온다. 앞서 저장한 묶음은 반영됐고, 뒤 묶음의 변경은 draft로 남는다
        const bad = dirty[saved] ? [dirty[saved].group_id] : [];
        const left = orderDirtyCount();   // 충돌한 묶음의 draft를 버리기 전에 센다(충돌 묶음도 '남은 변경')
        return paintOrder(bad).then(function () {
          say('다른 관리자가 먼저 바꿨습니다. 최신 순서를 다시 불러왔습니다. 옮길 내용을 확인한 뒤 [저장]을 누르세요.' + partial(left), true);
          if (root.app && root.app.applyMenuOrder && orderLoaded) root.app.applyMenuOrder(orderLoaded);
          if (el('menu_order_save')) el('menu_order_save').focus();
        });
      }
      lock(false);
      paintOrderList();
      if (el('menu_order_save')) el('menu_order_save').focus();
      say(admin.orderSaveFailText(fail(e)) + partial(), true);
      if (root.app && root.app.applyMenuOrder && orderLoaded) root.app.applyMenuOrder(orderLoaded);   // 앞 묶음이 저장됐을 수 있다
    });
  }

  // ── 사용자 관리 ───────────────────────────────────────────────────────
  let meta = null;
  let orgUnits = [];             // GET /sysadmin/org-units. 못 불러오면 비어 있고, 그러면 폼에 소속 선택을 그리지 않는다
  let users = [];
  let userQuery = '';
  let showRetired = false;
  let editing = null;            // null | {isNew, form}
  const usersPage = { page: 0, size: admin.DEFAULT_PAGE_SIZE };

  function loadMeta() {
    return meta ? Promise.resolve(meta) : api('GET', '/sysadmin/meta').then(function (m) { meta = m; return m; });
  }

  function loadOrgUnits() {
    if (orgUnits.length) return Promise.resolve(orgUnits);
    return api('GET', '/sysadmin/org-units').then(function (r) { orgUnits = admin.normUnits(r && r.units); return orgUnits; })
      .catch(function () { return []; });   // 서버에 아직 없거나 권한이 없으면 소속 선택만 빠진다
  }

  function roleOptions(selected) {
    return '<option value="">선택</option>' + ((meta && meta.roles) || []).map(function (r) {
      return '<option value="' + esc(r) + '"' + (r === selected ? ' selected' : '') + '>' + esc(rl(r)) + '</option>';
    }).join('');
  }
  function gradeOptions(selected) {
    const g = (meta && meta.grades) || DEFAULT_GRADES;
    return Object.keys(g).map(function (k) {
      return '<option value="' + esc(k) + '"' + (k === (selected || 'NONE') ? ' selected' : '') + '>' + esc(g[k]) + '</option>';
    }).join('');
  }

  function userById(emp) { return users.filter(function (x) { return x.emp_no === emp; })[0]; }

  // 본인은 목록에서 뺀다. 단 현재 지정값이 후보 밖이면 selected option 으로 남겨, 저장해도 '자동'으로 바뀌지 않게 한다.
  function approverChoicesFor(emp, selected) {
    const u = userById(emp);
    return admin.approverChoices(users, u || { emp_no: emp }, selected, myEmp());
  }
  function approverOptions(emp, selected) {
    const ch = approverChoicesFor(emp, selected);
    return '<option value="">자동 (팀·직위 기준)</option>' +
      (ch.kept ? '<option value="' + esc(ch.kept.emp_no) + '" selected>' + esc(admin.keptApproverLabel(ch.kept)) + '</option>' : '') +
      ch.candidates.map(function (c) {
        return '<option value="' + esc(c.emp_no) + '"' + (c.emp_no === selected ? ' selected' : '') + '>' +
          esc(c.name + ' (' + c.emp_no + ') · ' + rl(c.role) + (c.position_title ? ' ' + c.position_title : '')) + '</option>';
      }).join('');
  }

  // 고른 결재자 기준의 체인 미리보기. 자동이면 현재 자동 결과(또는 왜 못 정했는지)를 보여 준다.
  function chainPreview(emp, value) {
    const u = userById(emp);
    if (!u) return '';
    if (value) {
      const c = userById(value);
      return c ? '결재선: ' + who(u) + ' → ' + who(c) + (c.chain && c.chain.length ? ' → ' + admin.chainText(c) : '') : '';
    }
    if (u.approver_mode === 'AUTO') return '현재 자동 결과: ' + admin.chainText(u);
    return '자동으로 되돌리면 팀·직위 규칙대로 다시 정해집니다(후보가 없거나 여럿이면 "지정 필요"로 남습니다).';
  }

  // 회사 직급 순(낮은 쪽부터). 목록에 없는 기존 값은 그대로 보이게 하나 더 둔다(저장하면 서버가 거절한다).
  function rankOptions(selected) {
    const list = (meta && meta.ranks) || admin.RANKS;
    const extra = selected && list.indexOf(selected) < 0 ? [selected] : [];
    return '<option value="">선택 안 함</option>' + list.concat(extra).map(function (r) {
      return '<option value="' + esc(r) + '"' + (r === selected ? ' selected' : '') + '>' + esc(r) + '</option>';
    }).join('');
  }

  // 필수 표시: 저장소 공통 .dlg-req(빨강 *, 스크린 리더는 aria-required 로 안내). 항목 이름 바로 뒤(같은 줄)에 붙는다.
  const REQ_MARK = '<span class="dlg-req" aria-hidden="true">*</span>';

  // 퇴직 확인 창 표: 그 사용자의 기본 정보 5줄(늘 같은 줄 수, 화면이 이미 가진 값만 — dlg.confirm 이 textContent 로 그린다).
  admin.retireConfirmRows = function (u, unitMap) {
    const unit = u.org_label || (u.org_unit_cd && unitMap && unitMap[u.org_unit_cd]) || '';
    const role = u.role ? (root.roles ? root.roles.roleLabel(u.role) : u.role) : '';
    return [
      ['사번', u.emp_no || '', { mono: true }],
      ['이름', u.name || ''],
      ['소속', unit, { emptyText: '미지정' }],
      ['역할', role],
      ['직위', u.position_title || '']
    ];
  };

  // 사용자 등록·수정 팝업(#uf-modal, 12-15 A안) 문구 — 여는 단추·창 제목·확정 단추·완료 문장이 같은 동사로 이어진다.
  admin.USER_NEW_HINT = '상위 결재자는 팀·직위로 자동 결정됩니다. 바꿀 일이 있으면 등록한 뒤 목록의 [수정]에서 지정하세요.';
  admin.USER_SELF_HINT = '본인은 결재자 목록에 없습니다 — 본인을 결재자로 정하는 일은 다른 관리자가 합니다.';
  admin.USER_EMP_DUP_TEXT = '이미 등록된 사번입니다. 목록에서 찾아 수정하세요.';
  admin.userDlgTitle = function (isNew, name) { return isNew ? '사용자 등록' : '사용자 정보 수정 — ' + (name || ''); };
  admin.userDoneText = function (isNew, name) { return (name || '') + (isNew ? ' 님을 등록했습니다.' : ' 님의 정보를 저장했습니다.'); };

  // 칸 하나 = 이름표(높이 20px 고정, 필수 * 는 이름 바로 뒤) + 입력(높이 32px). 2열 격자라 줄마다 윗선·아랫선이 맞는다.
  function ufField(id, label, ctl, wide) {
    return '<div class="uf-f' + (wide ? ' uf-w' : '') + '"><label for="' + id + '">' + label + '</label>' + ctl + '</div>';
  }

  admin.userFormHtml = function (f, isNew) {
    const ch = isNew ? null : approverChoicesFor(f.emp_no, f.approver_value);
    return ufField('uf-emp', '사번' + (isNew ? REQ_MARK : ''),
        '<input id="uf-emp" maxlength="7" inputmode="numeric" autocomplete="off" value="' + esc(f.emp_no) + '"' +
        (isNew ? ' aria-required="true"' : ' readonly') + ' placeholder="숫자 7자리">') +
      ufField('uf-name', '이름' + REQ_MARK, '<input id="uf-name" maxlength="50" autocomplete="off" aria-required="true" value="' + esc(f.name) + '">') +
      ufField('uf-role', '역할' + REQ_MARK, '<select id="uf-role" aria-required="true">' + roleOptions(f.role) + '</select>') +
      ufField('uf-pos', '직위', '<select id="uf-pos">' + rankOptions(f.position_title) + '</select>') +
      (orgUnits.length ? ufField('uf-org', '소속', '<select id="uf-org">' + admin.orgOptions(orgUnits, f.org_unit_cd || '') + '</select>', true) : '') +
      ufField('uf-grade', '결재 등급', '<select id="uf-grade">' + gradeOptions(f.approval_grade) + '</select>') +
      (isNew ? '' : ufField('uf-appr', '상위 결재자',
        '<select id="uf-appr" aria-describedby="' + (ch.selfOmitted ? 'uf-hint ' : '') + 'uf-chain">' + approverOptions(f.emp_no, f.approver_value) + '</select>' +
        '<p class="uf-chain" id="uf-chain">' + esc(chainPreview(f.emp_no, f.approver_value)) + '</p>', true));
  };

  // 팝업을 채워 연다. 첫 포커스: 등록=사번, 수정=이름. 안내 줄은 등록의 자동 결재자 안내 / 수정의 본인 안내(해당할 때만).
  let ufBase = '';
  const UF_IDS = ['uf-emp', 'uf-name', 'uf-role', 'uf-pos', 'uf-org', 'uf-grade', 'uf-appr'];
  function ufSnapshot() {
    return JSON.stringify(UF_IDS.map(function (id) { const n = el(id); return n ? n.value : ''; }));
  }
  function openUserForm() {
    const m = el('uf-modal');
    if (!m || !editing) return;
    const f = editing.form, isNew = editing.isNew;
    el('uf-title').textContent = admin.userDlgTitle(isNew, f.name);
    el('uf-fields').innerHTML = admin.userFormHtml(f, isNew);
    el('uf-hint').textContent = isNew ? admin.USER_NEW_HINT
      : (approverChoicesFor(f.emp_no, f.approver_value).selfOmitted ? admin.USER_SELF_HINT : '');
    el('uf-err').textContent = '';
    const save = el('uf-save');
    save.textContent = isNew ? '등록' : '저장';
    root.dlg.setDisabled(save, false);
    wireApproverSelect();
    ufBase = ufSnapshot();
    el('uf-cancel').onclick = function () { root.dlg.requestClose(m); };
    save.onclick = saveUser;
    root.dlg.open(m, {
      isDirty: function () { return ufSnapshot() !== ufBase; },
      focus: el(isNew ? 'uf-emp' : 'uf-name'),
      restoreFallback: function () { return el('us-new'); },
      onClose: function () { editing = null; }
    });
  }

  function approverCell(u) {
    const st = u.approver_state;
    const bad = st === 'NEEDS' || st === 'MANUAL_INVALID';
    const badge = '<span class="ad-badge ' + (bad ? 'warn' : st === 'MANUAL_OK' ? 'ok' : 'muted') + '">' +
      esc(admin.APPROVER_STATE_LABELS[st] || st) + '</span>';
    return (u.approver_name ? esc(u.approver_name) + ' ' : '') + badge;
  }

  // 사용자 한 행. 본인 행은 조작 버튼 대신 안내 한 줄(복직 포함 — 본인 상태 변경은 서버가 막는다, 사용자 11-16 ⓑ).
  admin.userRow = function (u, o) {
    const self = !!(o && o.self), grades = (o && o.grades) || DEFAULT_GRADES;
    const emp = esc(u.emp_no);
    const orgTd = o && o.org ? '<td>' + admin.orgCell(u, o.units) + '</td>' : '';
    const ops = self ? '<span class="ad-note">다른 관리자가 바꿉니다</span>' :
      (u.status === 'RETIRED' ? '<button data-op="restore" data-emp="' + emp + '">복직</button>' :
        '<button data-op="edit" data-emp="' + emp + '">수정</button>' +
        (u.status === 'LOCKED' ? '<button data-op="unlock" data-emp="' + emp + '">잠금 해제</button>' :
          '<button data-op="lock" data-emp="' + emp + '">잠금</button>') +
        '<button class="retire" data-op="retire" data-emp="' + emp + '">퇴직</button>');
    return '<tr class="st-' + esc((u.status || '').toLowerCase()) + (self ? ' is-self' : '') + '"><td class="mono">' + emp + '</td><td>' + esc(u.name) +
      (self ? ' <span class="ad-badge">본인</span>' : '') +
      '</td>' + orgTd + '<td>' + esc(rl(u.role)) + '</td><td>' + esc(u.position_title || '') + '</td><td>' +
      esc(admin.gradeLabel(u.approval_grade, grades)) + '</td><td title="' + esc(admin.chainText(u)) + '">' + approverCell(u) +
      '</td><td><span class="ad-badge ' + esc((u.status || '').toLowerCase()) + '">' +
      esc(admin.STATUS_LABELS[u.status] || u.status) + '</span></td><td>' +
      esc(u.last_login_at ? admin.formatTime(u.last_login_at) : '-') + '</td><td class="ad-ops">' + ops + '</td></tr>';
  };

  function paintUsers() {
    const q = userQuery.trim().toLowerCase();
    const orgOn = admin.hasOrg(users);
    const unitNames = admin.unitMap(orgUnits);
    let rows = users.filter(function (u) {
      if (!showRetired && u.status === 'RETIRED') return false;
      return !q || (u.name || '').toLowerCase().indexOf(q) >= 0 || u.emp_no.indexOf(q) >= 0 ||
        (u.role || '').toLowerCase().indexOf(q) >= 0 || (u.org_label || '').toLowerCase().indexOf(q) >= 0;
    });
    const grades = (meta && meta.grades) || DEFAULT_GRADES;
    const total = rows.length;
    const pg = admin.pageSlice(rows, usersPage.page, usersPage.size);
    usersPage.page = pg.page;
    rows = pg.items;
    el('ad-body').innerHTML =
      '<div class="ad-toolbar"><input id="us-q" placeholder="' + (orgOn ? '이름·사번·역할·소속 검색' : '이름·사번·역할 검색') + '" value="' + esc(userQuery) + '">' +
      '<label class="ad-inline"><input type="checkbox" id="us-retired"' + (showRetired ? ' checked' : '') + '> 퇴직 포함</label>' +
      sizeSelect('us-size', usersPage.size) + '<span class="ad-count">총 ' + total + '명</span>' +
      '<button id="us-new" class="primary">사용자 등록</button></div>' +
      (admin.approverAttention(users) ? '<div class="ad-warn">상위 결재자 지정이 필요한 사용자가 ' + admin.approverAttention(users) + '명 있습니다 — 상태가 "지정 필요"·"재지정 필요"인 행의 수정에서 지정하세요.</div>' : '') +
      '<table class="ad-table"><thead><tr><th>사번</th><th>이름</th>' + (orgOn ? '<th>소속</th>' : '') + '<th>역할</th><th>직위</th><th>결재 등급</th><th>상위 결재자</th><th>상태</th><th>최근 로그인</th><th></th></tr></thead><tbody>' +
      (rows.length ? rows.map(function (u) {
        return admin.userRow(u, { self: admin.isSelf(u, myEmp()), grades: grades, org: orgOn, units: unitNames });
      }).join('') : tblEmpty.rowHtml(orgOn ? 10 : 9, { text: '조건에 맞는 사용자가 없습니다.' })) + '</tbody></table>' +
      pagerHtml('us', pg.page, pg.pages);
    el('us-size').onchange = function (e) { usersPage.size = admin.normPageSize(e.target.value); usersPage.page = 0; paintUsers(); };
    el('us-prev').onclick = function () { usersPage.page -= 1; paintUsers(); };
    el('us-next').onclick = function () { usersPage.page += 1; paintUsers(); };

    el('us-q').oninput = function (e) {
      userQuery = e.target.value;
      usersPage.page = 0;
      const pos = e.target.selectionStart;
      paintUsers();
      const q2 = el('us-q'); q2.focus(); q2.setSelectionRange(pos, pos);
    };
    el('us-retired').onchange = function (e) { showRetired = e.target.checked; usersPage.page = 0; paintUsers(); };
    el('us-new').onclick = function () {
      editing = { isNew: true, form: { emp_no: '', name: '', role: '', position_title: '', approval_grade: 'NONE' } };
      openUserForm();
    };
    el('ad-body').querySelectorAll('button[data-op]').forEach(function (b) {
      b.onclick = function () { userOp(b.dataset.op, b.dataset.emp); };
    });
  }

  function wireApproverSelect() {
    const sel = el('uf-appr');
    if (!sel) return;
    sel.onchange = function () { el('uf-chain').textContent = chainPreview(editing.form.emp_no, sel.value); };
  }

  function saveUser() {
    const form = {
      emp_no: el('uf-emp').value.trim(), name: el('uf-name').value, role: el('uf-role').value,
      position_title: el('uf-pos').value, approval_grade: el('uf-grade').value
    };
    const errs = admin.userFormErrors(form, editing.isNew);
    const modal = el('uf-modal'), saveBtn = el('uf-save'), errLine = el('uf-err');
    errLine.textContent = '';
    if (errs.length) {   // 틀린 칸마다 테두리 + 칸 아래 문장, 첫 칸만 커서·흔들기
      const IDS = { emp_no: 'uf-emp', name: 'uf-name', role: 'uf-role' };
      errs.forEach(function (c, i) { root.dlg.invalid(el(IDS[c.field]), c.msg, { focus: i === 0 }); });
      return;
    }
    const apprEl = el('uf-appr');
    const change = !editing.isNew && apprEl ? admin.approverChange(userById(form.emp_no), apprEl.value) : null;
    // 소속: 선택이 있고 현재 값과 다를 때만 저장한다. 본문은 org_unit_cd 하나뿐 — scope_unit_cds 는 보내지 않는다(서버는 생략 시 열람 부서 변경 없음으로 처리해야 한다).
    const orgEl = el('uf-org');
    const prevOrg = editing.isNew ? '' : String((userById(form.emp_no) || {}).org_unit_cd || '');
    const orgChange = orgEl && orgEl.value && orgEl.value !== prevOrg ? { org_unit_cd: orgEl.value } : null;
    const empUrl = '/sysadmin/users/' + encodeURIComponent(form.emp_no);
    function putOrg() {
      if (!orgChange) return null;
      return api('PUT', empUrl + '/org', orgChange, admin.UI.userSave).catch(function (e) {
        e.message = '사용자 정보는 저장됐지만 소속은 저장하지 못했습니다. ' + fail(e);   // 앞 단계는 이미 반영됐다
        e.partial = true;
        throw e;
      });
    }
    const isNew = editing.isNew;
    root.dlg.setDisabled(saveBtn, true);   // 두 번 눌러 중복 등록(409)되지 않게
    const req = editing.isNew ? api('POST', '/sysadmin/users', form, admin.UI.userCreate).then(putOrg)
      : api('PUT', empUrl, form, admin.UI.userSave).then(putOrg).then(function () {
        // 역할·등급·소속을 바꾼 뒤에 결재자를 정한다(자동 모드 사용자는 서버가 이미 다시 계산했다).
        return change ? api('PUT', empUrl + '/approver', change, admin.UI.approverSave) : null;
      });
    req.then(function () {
      root.dlg.close(modal);   // onClose 가 editing 을 비운다
      say(admin.userDoneText(isNew, form.name.trim()));
      return loadUsers();
    }).catch(function (e) {
      if (isNew && e && e.status === 409 && !e.partial) {   // 사번 중복 — 서버 응답이라 흔들지 않고 칸 오류로
        root.dlg.invalid(el('uf-emp'), admin.USER_EMP_DUP_TEXT, { focus: true, shake: false });
      } else {
        errLine.textContent = fail(e);   // 창 전체 오류(서버·연결)는 팝업 안 .dlg-err
      }
      root.dlg.setDisabled(saveBtn, false);   // 닫기 확인 상자가 떠 있으면 상자를 접을 때 풀린다
    });
  }

  function userOp(op, emp) {
    const u = users.filter(function (x) { return x.emp_no === emp; })[0];
    if (op === 'edit' && u) {
      editing = { isNew: false, form: { emp_no: u.emp_no, name: u.name, role: u.role,
        position_title: u.position_title || '', approval_grade: u.approval_grade, org_unit_cd: u.org_unit_cd || '',
        approver_value: u.approver_mode === 'MANUAL' ? (u.approver_emp_no || '') : '' } };
      openUserForm();
      return;
    }
    if (op === 'retire') {
      // 되돌리기 어려운 동작 → 확인 창(DESIGN 확인 창·상태 줄). 첫 커서는 [취소], 실행 단추는 위험 모양.
      root.dlg.confirm({ title: '퇴직 처리', text: '이 사용자를 퇴직 처리할까요?', rows: admin.retireConfirmRows(u || { emp_no: emp }, admin.unitMap(orgUnits)), go: '퇴직 처리', cancel: '취소', danger: true })
        .then(function (ok) { if (ok) changeStatus('retire-yes', emp); });
      return;
    }
    changeStatus(op, emp);
  }

  function changeStatus(op, emp) {
    const status = { lock: 'LOCKED', unlock: 'ACTIVE', restore: 'ACTIVE', 'retire-yes': 'RETIRED' }[op];
    if (!status) return;
    api('PUT', '/sysadmin/users/' + encodeURIComponent(emp) + '/status', { status: status }, admin.UI.status[op])
      .then(function () { say('변경했습니다.'); return loadUsers(); })
      .catch(function (e) { say(fail(e), true); paintUsers(); });
  }

  function loadUsers() {
    return Promise.all([loadMeta(), api('GET', '/sysadmin/users'), loadOrgUnits()]).then(function (res) {
      users = res[1].users || [];
      paintUsers();
    }).catch(function (e) {
      el('ad-body').innerHTML = '<p class="wf-empty">' + esc(fail(e)) + '</p>';
    });
  }

  // ── 권한 관리(사용자별) ───────────────────────────────────────────────
  let permEmp = '';
  let permLoaded = [];
  let permDraft = [];
  let permHistory = [];

  function paintPerms() {
    const grades = (meta && meta.grades) || DEFAULT_GRADES;
    const active = users.filter(function (u) { return u.status !== 'RETIRED'; });
    const me = users.filter(function (u) { return u.emp_no === permEmp; })[0];
    const isSelfPerm = !!permEmp && admin.isSelf({ emp_no: permEmp }, myEmp());
    const changes = admin.permChanges(permLoaded, permDraft);
    // 메뉴 이름은 사이드바의 현재 이름을 따른다(서버의 옛 라벨 '지식'·'권한관리' 대신).
    const names = {};
    admin.menuColumns((meta && meta.menus) || [], root.nav && root.nav.CATEGORIES).forEach(function (c) { names[c.key] = c.label; });
    el('ad-body').innerHTML =
      '<div class="ad-toolbar"><label class="ad-inline">사용자 <select id="pm-user"><option value="">선택</option>' +
      active.map(function (u) {
        return '<option value="' + esc(u.emp_no) + '"' + (u.emp_no === permEmp ? ' selected' : '') + '>' +
          esc(u.name + ' (' + u.emp_no + ') · ' + rl(u.role) + (admin.isSelf(u, myEmp()) ? ' — 본인' : '')) + '</option>';
      }).join('') + '</select></label>' +
      (me ? '<span class="ad-badge grade">결재 등급 · ' + esc(admin.gradeLabel(me.approval_grade, grades)) + '</span>' : '') + '</div>' +
      (permEmp ? (isSelfPerm ? '<p class="ad-note" id="pm-self-note" style="margin:0 0 8px">본인 권한은 다른 관리자가 바꿉니다 — 여기서는 볼 수만 있습니다.</p>' : '') +
        '<table class="ad-table ad-perms"' + (isSelfPerm ? ' aria-describedby="pm-self-note"' : '') + '><thead><tr><th>메뉴</th><th>조회</th><th>작성</th><th>수정</th><th>결재</th><th>기준</th></tr></thead><tbody>' +
        permDraft.map(function (r, i) {
          function box(field, disabled, tip) {
            return '<td><input type="checkbox" data-i="' + i + '" data-f="' + field + '"' + (r[field] ? ' checked' : '') +
              (disabled || isSelfPerm ? ' disabled' : '') + (isSelfPerm ? ' aria-describedby="pm-self-note"' : '') +
              (tip ? ' title="' + esc(tip) + '"' : '') +
              ' aria-label="' + esc(r.label + ' ' + FIELD_KO[field]) + '"></td>';
          }
          return '<tr><th scope="row">' + esc(names[r.menu_key] || r.label) + '</th>' + box('view') + box('write') + box('edit') +
            box('approve', !r.approvable, r.approvable ? '' : '이 메뉴에는 결재 기능이 없습니다') +
            '<td><span class="ad-badge ' + (r.source === 'user' ? 'warn' : 'muted') + '">' +
            (r.source === 'user' ? '개별 설정' : '역할 기본') + '</span></td></tr>';
        }).join('') + '</tbody></table>' +
        (isSelfPerm ? '' : '<div id="ad-actions"><button id="pm-save" class="primary"' + (changes.length ? '' : ' disabled') + '>저장' +
          (changes.length ? ' (' + changes.length + '개 메뉴)' : '') + '</button><button id="pm-reset">되돌리기</button></div>') +
        '<h4 class="ad-sub">변경 이력</h4>' +
        '<table class="ad-table"><thead><tr><th>시각</th><th>변경자</th><th>화면·버튼</th><th>항목</th><th>이전</th><th>이후</th></tr></thead><tbody>' +
        (permHistory.length ?
          permHistory.map(function (h) {
            return '<tr><td>' + esc(admin.formatTime(h.changed_at)) + '</td><td><span class="mono">' + esc(h.actor_emp_no || '-') + '</span> ' +
              (h.emp_verified ? '<span class="ad-badge ok">검증됨</span>' : '<span class="ad-badge muted">자기신고</span>') +
              '</td><td>' + admin.uiHtml(h.screen_id, h.button_id) +
              '</td><td>' + esc(admin.permItemLabel(h.item)) + '</td><td>' + esc(admin.permValueLabel(h.item, h.before_value, false)) + '</td><td>' +
              esc(admin.permValueLabel(h.item, h.after_value, true)) + '</td></tr>';
          }).join('') : tblEmpty.rowHtml(6, { text: '아직 변경 이력이 없습니다.' })) + '</tbody></table>'
        : '<p class="ad-empty">권한을 볼 사용자를 선택하세요.</p>');
    el('pm-user').onchange = function (e) { permEmp = e.target.value; loadPerms(); };
    if (!permEmp) return;
    el('ad-body').querySelectorAll('input[data-f]').forEach(function (box) {
      box.onchange = function () {
        const i = Number(box.dataset.i);
        permDraft[i] = admin.togglePerm(permDraft[i], box.dataset.f, box.checked);
        paintPerms();
      };
    });
    if (isSelfPerm) return;   // 본인 권한은 보기만 — 저장·되돌리기 버튼이 없다
    el('pm-reset').onclick = function () { permDraft = JSON.parse(JSON.stringify(permLoaded)); paintPerms(); };
    el('pm-save').onclick = function () {
      api('PUT', '/sysadmin/perms/' + encodeURIComponent(permEmp), { changes: changes }, admin.UI.permSave)
        .then(function (r) { say(r.saved + '개 메뉴의 권한을 저장했습니다.'); return loadPerms(); })
        .catch(function (e) { say(fail(e), true); });
    };
  }

  function loadPerms() {
    if (!permEmp) { paintPerms(); return Promise.resolve(); }
    return Promise.all([api('GET', '/sysadmin/perms/' + encodeURIComponent(permEmp)),
      api('GET', '/sysadmin/perm-changes?emp=' + encodeURIComponent(permEmp))]).then(function (res) {
      permLoaded = (res[0].menus || []).map(function (m) {
        return { menu_key: m.menu_key, label: m.label, approvable: m.approvable, source: m.source,
                 view: m.view, write: m.write, edit: m.edit, approve: m.approve };
      });
      permDraft = JSON.parse(JSON.stringify(permLoaded));
      permHistory = res[1].items || [];
      paintPerms();
    }).catch(function (e) { say(fail(e), true); });
  }

  function loadPermsScreen() {
    return Promise.all([loadMeta(), api('GET', '/sysadmin/users')]).then(function (res) {
      users = res[1].users || [];
      return loadPerms();
    }).catch(function (e) { el('ad-body').innerHTML = '<p class="wf-empty">' + esc(fail(e)) + '</p>'; });
  }

  // ── 접근 이력 ─────────────────────────────────────────────────────────
  const audit = { from: '', to: '', emp: '', event: '', page: 0, size: admin.DEFAULT_PAGE_SIZE, data: null };

  function paintAudit() {
    const d = audit.data || { items: [], total: 0, page: 0, size: audit.size };
    const pages = Math.max(1, Math.ceil(d.total / d.size));
    const fails = d.items.filter(function (r) { return r.event_type === 'LOGIN_FAIL' || r.event_type === 'DENIED'; }).length;
    el('ad-body').innerHTML =
      '<div class="ad-toolbar">' +
      '<label class="ad-inline">시작 <input type="date" id="au-from" value="' + esc(audit.from) + '"></label>' +
      '<label class="ad-inline">끝 <input type="date" id="au-to" value="' + esc(audit.to) + '"></label>' +
      '<label class="ad-inline">사번 <input id="au-emp" maxlength="7" inputmode="numeric" value="' + esc(audit.emp) + '" style="width:92px"></label>' +
      '<label class="ad-inline">이벤트 <select id="au-event"><option value="">전체</option>' +
      Object.keys(admin.EVENT_LABELS).map(function (k) {
        return '<option value="' + k + '"' + (audit.event === k ? ' selected' : '') + '>' + esc(admin.EVENT_LABELS[k]) + '</option>';
      }).join('') + '</select></label>' +
      sizeSelect('au-size', audit.size) + '<button id="au-go" class="primary">조회</button><button id="au-csv">CSV 내보내기</button>' +
      '<span class="ad-count">총 ' + d.total + '건' + (fails ? ' · 이 쪽의 실패·거부 ' + fails + '건' : '') + '</span></div>' +
      '<table class="ad-table ad-audit"><thead><tr><th>시각(KST)</th><th>사번</th><th>신원</th><th>이벤트</th><th>요청</th><th>결과</th><th>IP</th><th>상세</th></tr></thead><tbody>' +
      (d.items.length ? d.items.map(function (r) {
        const bad = r.event_type === 'LOGIN_FAIL' || r.event_type === 'DENIED' || (r.status_code >= 400);
        return '<tr class="' + (bad ? 'bad' : '') + '"><td>' + esc(admin.formatTime(r.occurred_at)) + '</td><td class="mono">' +
          esc(r.emp_no || '-') + '</td><td>' + (r.emp_verified ? '<span class="ad-badge ok">검증됨</span>' :
            '<span class="ad-badge muted">자기신고</span>') + '</td><td>' + esc(admin.EVENT_LABELS[r.event_type] || r.event_type) +
          '</td><td class="mono">' + esc((r.http_method || '') + ' ' + (r.req_path || '')) + '</td><td>' +
          esc(r.status_code == null ? '' : r.status_code) + '</td><td class="mono">' + esc(r.client_ip || '') + '</td><td>' +
          esc(r.detail || '') + '</td></tr>';
      }).join('') : tblEmpty.rowHtml(8, { text: '기록이 없습니다.' })) + '</tbody></table>' +
      pagerHtml('au', d.page, pages);
    el('au-size').onchange = function (e) { audit.size = admin.normPageSize(e.target.value); audit.page = 0; loadAudit(); };
    el('au-go').onclick = function () { readAuditFilters(); audit.page = 0; loadAudit(); };
    el('au-prev').onclick = function () { audit.page = Math.max(0, audit.page - 1); loadAudit(); };
    el('au-next').onclick = function () { audit.page += 1; loadAudit(); };
    el('au-csv').onclick = function () { downloadCsv(admin.auditCsv(d.items)); };
  }

  function readAuditFilters() {
    audit.from = el('au-from').value;
    audit.to = el('au-to').value;
    audit.emp = el('au-emp').value.trim();
    audit.event = el('au-event').value;
  }

  function downloadCsv(text) {
    // BOM을 붙여 엑셀이 한글을 깨뜨리지 않게 한다.
    const blob = new Blob(['﻿' + text], { type: 'text/csv;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = 'access-log.csv';
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(function () { URL.revokeObjectURL(a.href); }, 1000);
  }

  function loadAudit() {
    const q = ['page=' + audit.page, 'size=' + audit.size];
    if (audit.from) q.push('from=' + encodeURIComponent(audit.from));
    if (audit.to) q.push('to=' + encodeURIComponent(audit.to));
    if (audit.emp) q.push('emp=' + encodeURIComponent(audit.emp));
    if (audit.event) q.push('event=' + encodeURIComponent(audit.event));
    return api('GET', '/sysadmin/access-log?' + q.join('&')).then(function (d) {
      audit.data = d;
      paintAudit();
    }).catch(function (e) { el('ad-body').innerHTML = '<p class="wf-empty">' + esc(fail(e)) + '</p>'; });
  }

  // ── 보기 전환 ─────────────────────────────────────────────────────────
  function paint() {
    paintHead();
    say('');
    editing = null;
    if (view !== 'collect' && root.plancollect && root.plancollect.unmount) root.plancollect.unmount();   // 다른 보기로 가면 수집 요청 화면의 이벤트·늦은 응답을 걷는다
    if (view === 'users') { el('ad-body').innerHTML = ''; loadUsers(); }
    else if (view === 'perms') { el('ad-body').innerHTML = ''; loadPermsScreen(); }
    else if (view === 'menus') paintMenus();
    else if (view === 'collect') {
      el('ad-body').innerHTML = '';
      if (root.plancollect) root.plancollect.mount({ head: el('ad-head'), body: el('ad-body'), say: say });
      else say('수집 요청 화면을 불러오지 못했습니다.', true);
    }
    else { el('ad-body').innerHTML = ''; loadAudit(); }
  }

  admin.mount = function () { paint(); };

  admin.unmount = function () { if (root.plancollect && root.plancollect.unmount) root.plancollect.unmount(); };

  if (typeof module !== 'undefined' && module.exports) module.exports = admin;
  else root.admin = admin;
})(typeof self !== 'undefined' ? self : this);
