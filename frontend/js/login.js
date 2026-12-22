(function (root) {
  'use strict';
  // 로그인(프로토타입) — 임시 계정 고정 목록과 세션 규칙. DOM을 모르는 순수 함수만 둔다.
  //
  // **진짜 인증이 아니다.** 비밀번호는 확인하지 않고, 서버도 이 로그인을 모른다.
  // 로그인은 기존 프로필(`store.saveProfile({name, team})`)을 채우는 입구일 뿐이라
  // 쪽지함·결재자 기본값·`/menus?role=` 같은 소비처는 그대로다.
  // 역할 문자열은 roles.compose가 만든다 — 여기서 손으로 적으면 서버(teams.py)와 갈라진다.
  const roles = (typeof require === 'function' && typeof module !== 'undefined')
    ? require('./roles.js') : root.roles;

  const login = {};

  // 계정 = 사람 한 명. 같은 역할의 계정이 둘 이상일 수 있어(master·대리 B 모두 전산팀장)
  // 드롭다운은 역할이 아니라 계정을 고른다.
  function acct(id, empNo, name, affiliation, position, extra) {
    return Object.assign({
      id: id,
      empNo: empNo || '',
      name: name,
      affiliation: affiliation,
      position: position,
      role: roles.compose(affiliation, position),
      unit: roles.ORG_BY_EMP[empNo] || ''     // 소속 코드(L01) — 없으면 옛 3팀 묶음
    }, extra || {});
  }

  login.MASTER_ID = 'master';

  login.ACCOUNTS = [
    acct('exec.ceo', '1290574', '대표 A', roles.EXEC, '대표'),        // L01 — 화면 '기관영업그룹 대표 A'
    acct('exec.head', '1473958', '본부장 A', roles.EXEC, '본부장'),     // L01 — 열람 부서 기관영업부·기관IT개발부
    acct('sales.member', '3918264', '대리 A', '영업팀', roles.MEMBER),
    acct('sales.lead', '5047192', '과장 A', '영업팀', roles.LEAD),
    acct('sales.lead2', '5640327', '팀장 C', '영업팀', roles.LEAD),   // 두 번째 영업팀장 — 개설 신청 '승인할 팀장' 칸 시험용(009 시드에 이미 있음, 11-19 저녁 fa)
    acct('sales.head', '2674805', '부장 A', '영업팀', roles.HEAD),
    acct('designer', '7130526', '사원 A', '영업팀', roles.DESIGNER),
    acct('biz.head', '3806152', '부장 B', '영업팀', roles.HEAD),                      // 기관사업부 부장(L01)
    acct('biz.court.lead', '4159283', '팀장 A', '영업팀', roles.LEAD),
    acct('biz.hosp.lead', '5823617', '팀장 B', '영업팀', roles.LEAD),
    acct('biz.court.member', '9164830', '대리 D', '영업팀', roles.MEMBER),
    acct('biz.hosp.member', '2537194', '대리 E', '영업팀', roles.MEMBER),
    acct('biz.hosp.member2', '6942815', '계장 A', '영업팀', roles.MEMBER),
    acct('it.member', '4482971', '대리 B', '전산팀', roles.MEMBER),
    acct('it.lead', '6295038', '과장 B', '전산팀', roles.LEAD),
    acct('it.head', '6731049', '부장 C', '전산팀', roles.LEAD, { positionLabel: '부장' }),   // 역할 '전산팀장', 직위 부장(L01) — 기관IT개발부
    acct('it.lead2', '8892046', '팀장 D', '전산팀', roles.LEAD),                           // 009 시드 — 기관IT개발부 법원팀장(L01 소속 UPDATE)
    acct('budget.member', '1857403', '대리 C', '예산팀', roles.MEMBER),
    acct('budget.lead', '9026715', '과장 C', '예산팀', roles.LEAD),
    // 마스터 — **권한관리 탭은 '전산팀'(팀원) 역할에만 열린다**(server/menus.py의
    // ADMIN_MENU). 전산팀장은 결재함은 열리지만 권한관리는 안 열려서 마스터 역할로 못 쓴다.
    // 다른 메뉴가 필요하면 마스터가 권한관리 화면에서 그 역할의 메뉴를 켠다.
    acct(login.MASTER_ID, '8203417', '마스터', '전산팀', roles.MEMBER, { master: true })
  ];

  // 계정 ID(별칭) 또는 사번 7자리로 찾는다. 사번은 DB 시드(009)의 가상 사번과 같다.
  login.EMP_NO = /^[0-9]{7}$/;
  login.isEmpNo = function (v) { return login.EMP_NO.test(String(v == null ? '' : v).trim()); };

  login.byId = function (id) {
    const key = String(id || '').trim().toLowerCase();
    if (!key) return null;
    for (let i = 0; i < login.ACCOUNTS.length; i += 1) {
      if (login.ACCOUNTS[i].id === key || (login.ACCOUNTS[i].empNo && login.ACCOUNTS[i].empNo === key)) {
        return login.ACCOUNTS[i];
      }
    }
    return null;
  };

  // 비밀번호는 보지 않는다(프로토타입). 모르는 ID면 null.
  login.authenticate = function (id /* , password */) {
    return login.byId(id);
  };

  // 드롭다운 라벨: "기관영업부 지자체팀 · 팀장 (과장 A)". 소속 없는 계정(예산팀)은 옛 소속명. 마스터는 "관리자 · 마스터".
  login.label = function (a) {
    if (a.master) return '관리자 · 마스터';
    if (a.remote) return a.group + ' · ' + (a.position ? a.position + ' ' : '') + '(' + a.name + ')';   // 직위가 비면 role 원문 코드는 쓰지 않는다
    return login.groupTitle(a) + ' · ' + (a.positionLabel || a.position) + ' (' + a.name + ')';
  };

  login.groupTitle = function (a) { return roles.orgLabelOf(a.unit) || roles.roleLabel(a.affiliation); };

  // 조직 묶음(그룹·부서·팀, 조직표 순서) — <optgroup>용. 소속 없는 계정은 옛 소속(예산팀)으로, 마스터는 마지막 "관리자" 묶음.
  login.groups = function () {
    const out = [];
    const used = {};
    roles.ORG_UNITS.forEach(function (u) {
      const items = login.ACCOUNTS.filter(function (a) { return !a.master && a.unit === u.cd; });
      items.forEach(function (a) { used[a.id] = true; });
      if (items.length) out.push({ title: roles.orgLabelOf(u.cd), accounts: items });
    });
    const rest = login.ACCOUNTS.filter(function (a) { return !a.master && !used[a.id]; });
    roles.AFFILIATIONS.forEach(function (aff) {
      const items = rest.filter(function (a) { return a.affiliation === aff; });
      items.forEach(function (a) { used[a.id] = true; });
      if (items.length) out.push({ title: aff, accounts: items });
    });
    const other = rest.filter(function (a) { return !used[a.id]; });
    if (other.length) out.push({ title: '기타', accounts: other });
    const masters = login.ACCOUNTS.filter(function (a) { return a.master; });
    if (masters.length) out.push({ title: '관리자', accounts: masters });
    return out;
  };

  // ── 서버 사용자(DB) 덧붙이기 — GET /auth/directory 의 items 를 고정 임시 계정에 합집합으로 더한다.
  // 고정 계정(ACCOUNTS)은 건드리지 않는다. 서버 사람은 REMOTE 에만 쌓는다.
  login.REMOTE = [];

  function remoteTitle(it) {
    const unit = String(it.org_unit_cd == null ? '' : it.org_unit_cd).trim();
    const byUnit = unit ? roles.orgLabelOf(unit) : '';   // 고정 계정 묶음과 같은 글자로 합쳐지게 조직표 이름 먼저
    if (byUnit) return byUnit;
    const label = String(it.org_label == null ? '' : it.org_label).trim();
    if (label) return label;
    const sp = roles.split(it.role);
    if (sp) return roles.roleLabel(sp.affiliation);
    return '기타';
  }

  // 순수 함수. 비배열·null 이면 REMOTE 를 바꾸지 않는다. 호출할 때마다 REMOTE 를 새로 채운다(다시 불러와도 중복 없음).
  login.mergeDirectory = function (items) {
    if (!Array.isArray(items)) return login.REMOTE;
    const fixed = {};
    login.ACCOUNTS.forEach(function (a) { if (a.empNo) fixed[a.empNo] = true; });
    const seen = {};
    const out = [];
    items.forEach(function (it) {
      if (!it || typeof it !== 'object') return;
      const emp = String(it.emp_no == null ? '' : it.emp_no).trim();
      const name = String(it.name == null ? '' : it.name).trim();
      if (!login.isEmpNo(emp) || !name) return;
      if (fixed[emp] || seen[emp]) return;
      seen[emp] = true;
      const role = String(it.role == null ? '' : it.role).trim();
      out.push({
        id: emp, empNo: emp, name: name,
        position: String(it.position_title == null ? '' : it.position_title).trim(),
        role: role,
        unit: String(it.org_unit_cd == null ? '' : it.org_unit_cd).trim(),
        orgLabel: String(it.org_label == null ? '' : it.org_label).trim(),
        group: remoteTitle(it),
        remote: true
      });
    });
    login.REMOTE.length = 0;
    out.forEach(function (a) { login.REMOTE.push(a); });
    return login.REMOTE;
  };

  // 묶음 정렬 순위: 조직표 순서 → 옛 소속(영업·전산·재무) → 표에 없는 제목 → 기타 → 관리자.
  function groupRank(title) {
    const t = roles.roleLabel(title);
    if (title === '관리자') return 2000;
    if (title === '기타') return 1000;
    for (let i = 0; i < roles.ORG_UNITS.length; i += 1) {
      if (roles.orgLabelOf(roles.ORG_UNITS[i].cd) === t) return i;
    }
    for (let j = 0; j < roles.AFFILIATIONS.length; j += 1) {
      if (roles.roleLabel(roles.AFFILIATIONS[j]) === t) return 100 + j;
    }
    return 900;
  }

  // 고정 묶음 + 서버 사람. 같은 제목이면 고정 뒤에 이름순으로 이어 붙인다. 고정 묶음 객체·배열은 바꾸지 않는다.
  login.mergedGroups = function () {
    const out = login.groups().map(function (g) { return { title: g.title, accounts: g.accounts.slice() }; });
    const extra = {};
    const order = [];
    login.REMOTE.forEach(function (a) {
      const key = roles.roleLabel(a.group);
      if (!extra[key]) { extra[key] = []; order.push({ key: key, title: a.group }); }
      extra[key].push(a);
    });
    order.forEach(function (o) {
      const list = extra[o.key].slice().sort(function (x, y) { return x.name.localeCompare(y.name, 'ko'); });
      const hit = out.filter(function (g) { return roles.roleLabel(g.title) === o.key; })[0];
      if (hit) hit.accounts = hit.accounts.concat(list);
      else out.push({ title: o.title, accounts: list });
    });
    return out
      .map(function (g, i) { return { g: g, i: i, r: groupRank(g.title) }; })
      .sort(function (a, b) { return a.r - b.r || a.i - b.i; })
      .map(function (x) { return x.g; });
  };

  // 서버에 보낼 사번 — 입력이 사번이면 그대로, 아니면 임시 계정의 사번. 모르면 ''.
  login.empNoFor = function (input) {
    const v = String(input == null ? '' : input).trim();
    if (login.isEmpNo(v)) return v;
    const a = login.byId(v);
    return a ? a.empNo : '';
  };

  // 같은 출처 요청에 붙일 신원 헤더(X-Emp-No). 자기신고 값이라 서버는 "검증 안 됨"으로 기록한다.
  // 입력(headers)은 바꾸지 않고 새 객체를 돌려준다. Headers 인스턴스·평범한 객체·배열·undefined 모두 받는다.
  login.withIdentity = function (headers, empNo) {
    const out = {};
    if (headers && typeof headers.forEach === 'function' && !Array.isArray(headers)) {
      headers.forEach(function (v, k) { out[k] = v; });
    } else if (Array.isArray(headers)) {
      headers.forEach(function (p) { out[p[0]] = p[1]; });
    } else if (headers && typeof headers === 'object') {
      Object.keys(headers).forEach(function (k) { out[k] = headers[k]; });
    }
    if (login.isEmpNo(empNo)) out['X-Emp-No'] = String(empNo).trim();
    return out;
  };

  // 로그아웃 때 로그인 화면의 사번·계정 입력을 비운다 — 프로토타입은 비밀번호를 보지 않으므로
  // 남겨 두면 '로그인'만 눌러도 직전 사람으로 들어간다. 각 요소는 value만 가진 것이면 된다(없으면 건너뜀).
  login.resetFields = function (idEl, roleEl) {
    if (idEl) idEl.value = '';
    if (roleEl) roleEl.value = '';
  };

  // 헤더 칩에 보일 글자.
  login.chipText = function (session, profile) {
    if (!session || session.mode !== 'account') return '로그인';
    const name = (profile && profile.name) || '';
    const team = roles.roleLabel((profile && profile.team) || '');
    return [name, team].filter(Boolean).join(' · ') || '로그인';
  };

  // 로그인 상태 헤더 우측의 "{부서 팀} {이름}" 글자(칩과 달리 누르는 것이 아니다). 임원은 "기관영업그룹 대표 A".
  // 소속 글자 우선순위: 서버가 준 orgLabel > 사번 정적 지도(L01) > 옛 역할 글자. 인자 2·3개는 선택(없으면 옛 동작).
  login.userLabel = function (profile, session, orgLabel) {
    const name = ((profile && profile.name) || '').trim();
    const org = String(orgLabel || '').trim() || roles.orgLabelOfEmp(session && session.emp);
    const team = org || roles.roleLabel(((profile && profile.team) || '').trim());
    return [team, name].filter(Boolean).join(' ');
  };

  // 세션은 탭끼리 공유된다(localStorage 'tbd.session') — 다른 탭에서 사람이 바뀌면 이 탭의 화면과 X-Emp-No가 어긋난다.
  function who(raw) {
    try {
      const s = JSON.parse(raw);
      return s && s.mode ? s.mode + '|' + (s.emp || s.id || '') : '';
    } catch (e) { return ''; }
  }
  // 로그인 화면이 /auth/directory 를 부를지 판정. 서버 목록(bootstrap) 도착 전에도 http(s) 페이지면 부른다. file:// 은 고정 목록만.
  login.directoryFetchOk = function (location) {
    const p = location && location.protocol;
    return p === 'http:' || p === 'https:';
  };
  login.otherTabChanged = function (ev) {
    return !!ev && ev.key === 'tbd.session' && who(ev.oldValue) !== who(ev.newValue);
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = login;
  else root.login = login;
})(typeof self !== 'undefined' ? self : this);
