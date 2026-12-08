(function (root) {
  'use strict';
  // 소속·직책 어휘 — server/teams.py의 화면 쪽 짝.
  //
  // **소속은 3그룹뿐이다**(영업팀·전산팀·예산팀). 팀장·부장은 소속이 아니라 그 안의
  // 직책이다 — 예전에는 프로필 '소속' 목록에 `전산팀장`이 섞여 있었고, 사용자가
  // "잘못된 표기"라고 짚었다.
  //
  // 저장·전송은 여전히 **합쳐진 문자열 하나**다(`영업팀`·`영업팀장`·`영업부장`·
  // `디자이너`). 프로필을 둘로 쪼개 저장하면 이미 쌓인 알림 수신자와 role_menus의
  // 키가 전부 갈라진다. 화면에서만 두 칸으로 고르고 compose/split이 그 사이를 잇는다.
  const roles = {};

  roles.AFFILIATIONS = ['영업팀', '전산팀', '예산팀'];
  roles.DESIGNER = '디자이너';
  roles.DESIGNER_HOME = '영업팀';          // 디자이너는 영업팀 소속(사용자 확정)
  roles.MEMBER = '팀원';
  roles.LEAD = '팀장';
  roles.HEAD = '부장';
  roles.FINAL_APPROVER = '영업부장';       // 흐름의 마지막 결재자
roles.EXEC = '임원';                      // 조직 개편(2026-12) — 대표·본부장의 역할 문자열. roles.ALL(권한 격자 행)에는 넣지 않는다(서버 Teams.ROLES 동결)
roles.EXEC_POSITIONS = ['대표', '본부장'];

  // 접미사를 떼는 **순서가 규칙의 전부다** — `영업팀장`에서 `팀`을 먼저 떼면
  // `영업장`이라는 없는 팀이 된다. 긴 것부터 본다(server/teams.py의 team_of와 같음).
  const SUFFIXES = [roles.LEAD, roles.HEAD, '팀'];

  roles.teamOf = function (role) {
    const text = (role || '').trim();
    for (let i = 0; i < SUFFIXES.length; i += 1) {
      const s = SUFFIXES[i];
      if (text.length > s.length && text.slice(-s.length) === s) return text.slice(0, -s.length);
    }
    return text;
  };

  // 부장과 디자이너는 **영업팀에만** 둔다 — 사용자가 말한 조직에 `전산부장`은 없고,
  // 있지도 않은 자리를 고를 수 있게 두면 그 사람의 결재가 갈 곳을 잃는다.
  roles.positionsFor = function (affiliation) {
    if (affiliation === roles.DESIGNER_HOME) {
      return [roles.MEMBER, roles.DESIGNER, roles.LEAD, roles.HEAD];
    }
    return [roles.MEMBER, roles.LEAD];
  };

  roles.compose = function (affiliation, position) {
    const team = roles.teamOf(affiliation);
    if (position === roles.DESIGNER) return roles.DESIGNER;
    if (roles.EXEC_POSITIONS.indexOf(position) >= 0) return roles.EXEC;
    if (position === roles.LEAD) return team + roles.LEAD;
    if (position === roles.HEAD) return team + roles.HEAD;
    return team + '팀';
  };

  // 역할 문자열 → {affiliation, position}. 모르는 값이면 null — **지어내지 않는다.**
  // 화면은 null을 받으면 저장된 값을 그대로 보여줘야 한다. 임의로 `영업팀/팀원`을
  // 끼워 넣으면 사용자의 신원이 조용히 바뀐다(옛 `본부장` 프로필이 그런 값이다).
  roles.split = function (role) {
    const text = (role || '').trim();
    if (text === roles.DESIGNER) {
      return { affiliation: roles.DESIGNER_HOME, position: roles.DESIGNER };
    }
    const team = roles.teamOf(text);
    const affiliation = team + '팀';
    if (roles.AFFILIATIONS.indexOf(affiliation) < 0) return null;
    const allowed = roles.positionsFor(affiliation);
    if (text === affiliation) return { affiliation: affiliation, position: roles.MEMBER };
    for (let i = 0; i < allowed.length; i += 1) {
      const p = allowed[i];
      if (p !== roles.MEMBER && p !== roles.DESIGNER && text === team + p) {
        return { affiliation: affiliation, position: p };
      }
    }
    return null;
  };

  // 작성 3팀. **AFFILIATIONS에서 파생**한다 — 예전에는 아래 approverOf가
  // `['영업', '전산', '예산']`을 따로 갖고 있었다. 이름이 맞아서 동작에는 문제가
  // 없었지만, 서버(server/teams.py)에서 팀이 바뀌면 **화면만 조용히 옛 목록을 쓴다.**
  // 실제로 그 모양의 결함이 두 번 났다(server/assembler.py·agent_adapter.py의 옛 이름
  // `IT` — 2026-08-28). 이 파일 안에서는 AFFILIATIONS 하나만 손으로 적고,
  // 서버와 같은지는 test_roles_js_matches_server_teams.py가 대조한다.
  roles.TEAMS = roles.AFFILIATIONS.map(function (a) { return roles.teamOf(a); });

  // 그 역할의 작업물을 1차로 결재하는 사람. server/teams.py의 lead_of와 같은 규칙이다.
  // **디자이너도 영업팀장**이 받는다 — 영업팀 소속이기 때문이다.
  roles.approverOf = function (role) {
    const team = roles.teamOf(role);
    if (roles.TEAMS.indexOf(team) >= 0) return team + roles.LEAD;
    if (team === roles.DESIGNER) return roles.teamOf(roles.DESIGNER_HOME) + roles.LEAD;
    return null;                            // 모르면 지어내지 않는다
  };

  // 전체 역할 목록(권한관리 표의 행 순서) — server/teams.py의 ROLES와 같아야 한다.
  roles.ALL = roles.AFFILIATIONS
    .concat(roles.AFFILIATIONS.map(function (a) { return roles.teamOf(a) + roles.LEAD; }))
    .concat([roles.DESIGNER, roles.FINAL_APPROVER]);

  // 화면 표기 전용 — 예산팀은 '재무팀'으로 부른다(2026-11 개명). **값은 그대로 둔다**:
  // 서버 전송·저장·권한 키는 여전히 '예산팀'·'예산팀장'이고(동결 계약), 이 함수는
  // 사용자에게 보이는 글자에만 쓴다. 그 밖의 값은 그대로 돌려준다.
  const DISPLAY = { '예산팀': '재무팀', '예산팀장': '재무팀장' };
  roles.roleLabel = function (role) {
    const text = role == null ? '' : String(role);
    return Object.prototype.hasOwnProperty.call(DISPLAY, text) ? DISPLAY[text] : text;
  };

  // 작업함 표시 전용(2026-12-08 사용자) — 영업·전산은 '파트'로 부른다. 저장·API 값은 그대로다. 모르는 값은 그대로 돌려준다.
  const PARTS = {
    '영업': '영업 추진 및 마케팅 파트', '영업팀': '영업 추진 및 마케팅 파트',
    '전산': '전산 파트', '전산팀': '전산 파트'
  };
  roles.partLabel = function (value) {
    const text = value == null ? '' : String(value);
    return Object.prototype.hasOwnProperty.call(PARTS, text) ? PARTS[text] : text;
  };

  // ── 조직표(2026-12 개편) — 서버 081_org_units.sql 의 화면 쪽 짝. 값은 L01·081 과 같아야 한다.
  // 화면 표기용이다(권한 판단에 쓰지 않는다). 서버가 org_label 을 주면 서버 값이 이긴다.
  roles.ORG_UNITS = [
    { cd: 'GRP_INST',       name: '기관영업그룹',   level: 'GROUP', parent: null },
    { cd: 'D_INST_SALES',   name: '기관영업부',     level: 'DEPT',  parent: 'GRP_INST' },
    { cd: 'T_SALES_LOCAL',  name: '지자체팀',       level: 'TEAM',  parent: 'D_INST_SALES' },
    { cd: 'T_SALES_PUBLIC', name: '공공기관팀',     level: 'TEAM',  parent: 'D_INST_SALES' },
    { cd: 'D_INST_BIZ',     name: '기관사업부',     level: 'DEPT',  parent: 'GRP_INST' },
    { cd: 'T_BIZ_COURT',    name: '법원팀',         level: 'TEAM',  parent: 'D_INST_BIZ' },
    { cd: 'T_BIZ_HOSP',     name: '대학병원팀',     level: 'TEAM',  parent: 'D_INST_BIZ' },
    { cd: 'D_INST_IT',      name: '기관IT개발부',   level: 'DEPT',  parent: 'GRP_INST' },
    { cd: 'T_IT_LOCAL',     name: '지자체팀',       level: 'TEAM',  parent: 'D_INST_IT' },
    { cd: 'T_IT_COURT',     name: '법원팀',         level: 'TEAM',  parent: 'D_INST_IT' }
  ];
  // 사번 → 소속 코드(L01_org_users.sql 과 같다). 예산팀(1857403·9026715)은 소속이 없다.
  roles.ORG_BY_EMP = {
    '1290574': 'GRP_INST', '1473958': 'GRP_INST',
    '2674805': 'D_INST_SALES', '7130526': 'D_INST_SALES', '1625983': 'D_INST_SALES',
    '5047192': 'T_SALES_LOCAL', '3918264': 'T_SALES_LOCAL', '3361829': 'T_SALES_LOCAL', '7742059': 'T_SALES_LOCAL',
    '5640327': 'T_SALES_PUBLIC', '2189346': 'T_SALES_PUBLIC', '5934710': 'T_SALES_PUBLIC',
    '3806152': 'D_INST_BIZ',
    '4159283': 'T_BIZ_COURT', '9164830': 'T_BIZ_COURT', '8470251': 'T_BIZ_COURT',
    '5823617': 'T_BIZ_HOSP', '2537194': 'T_BIZ_HOSP', '6942815': 'T_BIZ_HOSP',
    '6731049': 'D_INST_IT',
    '6295038': 'T_IT_LOCAL', '4482971': 'T_IT_LOCAL', '4907362': 'T_IT_LOCAL', '8203417': 'T_IT_LOCAL',
    '8892046': 'T_IT_COURT', '6513840': 'T_IT_COURT', '2748195': 'T_IT_COURT'
  };
  // 소속 코드 → 화면 글자. 그룹·부서는 이름, 팀은 "부서 팀"(예: '기관영업부 지자체팀'). 모르면 ''.
  roles.orgLabelOf = function (cd) {
    const u = roles.ORG_UNITS.filter(function (x) { return x.cd === cd; })[0];
    if (!u) return '';
    if (u.level !== 'TEAM') return u.name;
    const p = roles.ORG_UNITS.filter(function (x) { return x.cd === u.parent; })[0];
    return (p ? p.name + ' ' : '') + u.name;
  };
  roles.orgLabelOfEmp = function (emp) {
    const key = String(emp == null ? '' : emp).trim();
    return Object.prototype.hasOwnProperty.call(roles.ORG_BY_EMP, key) ? roles.orgLabelOf(roles.ORG_BY_EMP[key]) : '';
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = roles;
  else root.roles = roles;
})(typeof self !== 'undefined' ? self : this);
