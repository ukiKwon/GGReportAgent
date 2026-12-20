(function (root) {
  'use strict';
  // 제안서 담당자 가리기·구간 열람 요청·담당자 배정 상자(사용자 12-07, 시안 docs/design/2026-12-07_제안서담당자_가리기_열람요청_시안.html).
  // 서버 계약: GET /bidcases/{id}/access · GET·POST·DELETE /bidcases/{id}/proposal-assignees… · POST /bidcases/{id}/view-requests · GET /me/proposal-cases.
  // 권한 판정은 역할이 아니라 access 응답(sections·view_requests·proposal_assign)만 쓴다. access를 못 받으면(404·오류·모양이 다름) 판정하지 않고 지금 화면 그대로 둔다.
  // 위쪽(순수 함수)은 node 시험 대상, pa.ctl·pa.mountMyCases는 DOM 배선이다(prep.js·designer.js가 부른다).
  const pa = {};
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const tblEmpty = isNode ? require('./tblempty.js') : root.tblEmpty;

  function esc(s) { return logic.esc(s == null ? '' : s); }
  function str(v) { return v == null ? '' : String(v); }
  function arr(v) { return Array.isArray(v) ? v : []; }
  function enc(x) { return encodeURIComponent(x); }

  // ── 문구 ─────────────────────────────────────────────────────────
  pa.T = {
    veilAsk: '상세 내용 확인이 필요하시면', veilWait: '상세 내용 확인', veilWaitSr: ' 결재 대기 중', veilNo: '이 구간의 상세 내용은 확인할 수 없습니다.',
    btnReq: '결재 요청', btnCancel: '결재 요청 취소', veiled: '상세 내용 가려짐',
    noAssign: '담당자 배정 후 확인할 수 있습니다.',
    roRole: 'ⓘ 이 구간은 읽기만 할 수 있습니다.',   // 역할로 연 열람(부장·팀장 등) — '허가'가 아니다
    roWatchStart: 'ⓘ 관심 기관 건입니다. [사전준비 시작]을 누르면 바로 쓸 수 있습니다.',
    roRejoin: 'ⓘ 지금은 읽기만 할 수 있습니다. 위쪽 [내가 다시 맡기]를 누르면 바로 쓸 수 있습니다.',
    ro: function (who) { return 'ⓘ 열람 허가됨 — 이 구간은 읽기만 할 수 있습니다.' + (who ? ' (승인: ' + who + ')' : ''); },
    vdTitle: '열람 결재 요청',
    vdBody: function (inst, sec) { return (inst ? inst + ' — ' : '') + sec + ' 구간을 읽기만 할 수 있도록 요청합니다. (구간마다 따로 요청합니다.)'; },
    vdApprover: '결재자', vdLead: '(이 건의 영업팀장)', vdReason: '요청 사유 (선택)', close: '닫기', submit: '제출', submitBusy: '제출하는 중…',
    skipLbl: '결재 건너뛰기', skipDemo: '시연용', skipView: '켜면 바로 승인된 것으로 처리됩니다. 처리자는 요청자(나)로 기록됩니다.', skipAsg: '켜면 바로 배정됩니다. 처리자는 요청자로 기록됩니다.',
    okViewReq: '열람 결재 요청을 올렸습니다. 승인되면 볼 수 있습니다.', okViewAuto: '열람이 허가되었습니다.', okCancel: '결재 요청을 취소했습니다.',
    asgTitle: '작성 담당자 배정', asgOff: '목표 기관이 되면 지정할 수 있습니다.', asgOffTeam: '담당자 배정은 이 건을 연 영업팀에서 합니다.', asgOffOther: '지금은 지정할 수 없습니다.', asgOffSum: '사용할 수 없음', asgLoading: '배정 현황을 불러오는 중입니다…',
    asgFail: '배정 현황을 불러오지 못했습니다.', retry: '다시 시도',
    asgPending: '결재 대기 중', asgCur: '현재 배정된 사람', asgAdd: '후보 추가', asgFull: function (n) { return '제안서 담당자는 한 건에 ' + n + '명까지 지정할 수 있습니다. 더 지정하려면 먼저 해제하세요.'; },
    asgNoCand: '지정할 수 있는 후보가 없습니다.', asgWaiting: '대기 중', asgNoLead: '승인할 사람 없음',
    asgReq: function (n) { return '배정 요청 (' + n + '명)'; }, asgReqNote: '요청하면 승인할 사람에게 결재가 갑니다.', asgReqNoteSkip: '바로 배정됩니다.',
    release: '해제', releaseOk: '해제 확인', releaseNo: '취소', pickMax: function (n) { return '한 건에 ' + n + '명까지 고를 수 있습니다.'; },
    okAsgReq: function (n) { return n + '명의 배정 결재 요청을 올렸습니다.'; }, okAsgNow: function (n) { return n + '명을 배정했습니다.'; }, okRelease: '배정을 해제했습니다.',
    asgOpen: '+ 담당자 추가', xTitle: '담당자 추가', xFind: '담당자 찾기', xDept: '부서', xDeptAll: '전체 부서', xDeptNone: '소속 정보 없음', xName: '이름', xNamePh: '이름 검색',
    xLeft: '검색 결과', xRight: '배정 요청 명단', xAdd: '추가', xRemove: '제외', xCancel: '취소', xRightEmpty: '왼쪽에서 고른 뒤 [추가]를 누르세요.',
    xNoMatch: function (q) { return q ? "'" + q + "' 검색 결과가 없습니다." : '조건에 맞는 사람이 없습니다.'; },
    xAdded: '추가됨', xDup: '이미 추가되었습니다.',
    xDiscard: '담당자 추가를 저장하지 않고 닫습니다.', xOk: '확인', xKeep: '취소',
    mcTitle: '내가 담당인 건', mcEmpty: '담당으로 배정된 건이 없습니다.', mcGo: '제안서 작성으로 이동', mcFail: '제안 준비 화면을 열 수 없습니다. 메뉴 권한을 확인해 주세요.',
    asgRo: 'ⓘ 제안서 작성은 작업함에서 진행해 주세요.', asgRo2: '작업 상황 확인과 파일 공유도 작업함에서 합니다. 이 구간은 읽기만 할 수 있습니다.', asgGo: '작업함으로 이동',
    // 상단 띠 전용 문안(NEXT 176 2차, design-reviewer 12-13): '굵은 상태 낱말 — 이유 한 줄', 마침표 없음. 옛 roHtml 경로 문구(위)는 그대로 둔다.
    band: {
      roRole: function (sec) { return (sec || '이') + ' 구간의 입력·저장은 담당자가 합니다'; },
      roRejoin: '위쪽 [내가 다시 맡기]를 누르면 바로 쓸 수 있습니다',
      roWatchStart: '[사전준비 시작]을 누르면 바로 쓸 수 있습니다',
      ro: function (sec, who) { return (sec || '이') + ' 구간은 읽기만 할 수 있습니다' + (who ? '(승인: ' + who + ')' : ''); },
      asgRo: '제안서 작성·파일 공유는 작업함에서 합니다'
    },
    cols: { kind: '업무', org: '소속', name: '이름', lead: '승인할 사람', inst: '기관', role: '내 역할', state: '상태', at: '배정일', target: '대상', approver: '결재자' },
    // PT 담당자 추가 창(12-20, design-reviewer 2026-12-20_2137 ①): 같은 좌우 두 목록 창을 kind 'pt'로 다시 쓴다. 결재·건너뛰기·구분 없음. 구획 쪽 문구는 preptask T.p4.pto*.
    pto: {
      title: 'PT 담당자 추가', right: '추가할 명단', go: function (n) { return 'PT 담당자로 추가 (' + n + '명)'; },
      discard: 'PT 담당자 추가를 저장하지 않고 닫습니다.', noCand: '고를 수 있는 직원이 없습니다.',
      pickMax: function (max, room) { return 'PT 담당자는 한 건에 최대 ' + max + '명입니다. 지금 ' + Math.max(0, room) + '명까지 더 고를 수 있습니다.'; },
    },
  };
  pa.KIND = { IT: '전산', DS: '디자인' };
  pa.PHASE_SEC = { bid: 'prep', prep: 'proposal', agree: 'after' };   // 구간 키(preptask.PHASES) → access.sections 키
  pa.VIEW_CD = { bid: 'PREP', agree: 'AFTER' };                          // 열람 요청 body의 section_cd
  pa.MAX_DEFAULT = 10;

  const CODE_TEXT = {
    NOT_PROPOSAL_MEMBER: '제안서 담당자는 사용 중인 전산팀·전산팀장·디자이너만 지정할 수 있습니다.',
    TOO_MANY_PROPOSAL_ASSIGNEES: '제안서 담당자는 한 건에 10명까지 지정할 수 있습니다.',
    APPROVER_NOT_RESOLVED: '승인할 사람을 찾지 못했습니다. 조직 정보를 확인한 뒤 다시 요청해 주세요.',
    APPROVAL_SKIP_NOT_NEEDED: '이 요청은 결재 건너뛰기가 필요 없습니다. 체크를 풀고 다시 요청해 주세요.',
    APPROVAL_SKIP_OFF: '이 환경에서는 결재 건너뛰기를 쓸 수 없습니다. 체크를 풀고 다시 요청해 주세요.',
    STATE_CHANGED: '그 사이 건의 상태가 바뀌었습니다. 화면을 새로 연 뒤 다시 시도해 주세요.',
    PROPOSAL_REQ_PENDING: '같은 사람에 대한 배정 요청이 이미 결재 중입니다.',
    ASSIGNED_ALREADY: '이미 제안서 담당자로 배정된 사람입니다.',
    WATCH_APPROVAL_BLOCKED: '관심 기관은 결재를 올릴 수 없습니다. 목표 기관이 되면 지정할 수 있습니다.',
    VIEW_REQ_OPEN: '이 구간은 이미 열람을 요청했거나 허가받았습니다.',
  };
  pa.errText = function (code, status) {
    const c = str(code);
    if (CODE_TEXT[c]) return CODE_TEXT[c];
    if (status === 401) return '로그인이 필요합니다.';
    if (status === 403) return '이 작업을 할 권한이 없습니다.';
    if (status === 404) return '건을 찾을 수 없습니다.';
    return '처리하지 못했습니다. 잠시 뒤 다시 시도해 주세요.';
  };

  // ── 주소·본문 ────────────────────────────────────────────────────
  pa.accessUrl = function (id) { return '/bidcases/' + enc(id) + '/access'; };
  pa.listUrl = function (id) { return '/bidcases/' + enc(id) + '/proposal-assignees'; };
  pa.assignUrl = function (id) { return '/bidcases/' + enc(id) + '/proposal-assignees/requests'; };
  pa.releaseUrl = function (id, emp) { return '/bidcases/' + enc(id) + '/proposal-assignees/' + enc(emp); };
  pa.viewUrl = function (id) { return '/bidcases/' + enc(id) + '/view-requests'; };
  pa.MY_CASES_URL = '/me/proposal-cases';
  // PT 담당자(12-20): GET·POST 같은 주소, 빼기는 …/remove(사번은 경로가 아니라 본문 {"emp_no":…}). 화면 prep_detail + 버튼 pt_owner_open|pt_owner_add|pt_owner_del.
  pa.ptOwnersUrl = function (id) { return '/bidcases/' + enc(id) + '/prep/pt-owners'; };
  pa.ptOwnersRemoveUrl = function (id) { return '/bidcases/' + enc(id) + '/prep/pt-owners/remove'; };
  pa.PTO_UI = { open: 'pt_owner_open', add: 'pt_owner_add', del: 'pt_owner_del' };
  pa.ptAddBody = function (emps) { return { emp_nos: arr(emps).map(str) }; };
  pa.ptDelBody = function (emp) { return { emp_no: str(emp) }; };
  // 화면 id 짝(서버 ItAssignUiIds): 화면 prep_detail + 버튼 proposal_assign(목록·요청)·proposal_release·view_request
  pa.UI = { screen: 'prep_detail', list: 'proposal_assign', assign: 'proposal_assign', release: 'proposal_release', view: 'view_request' };
  pa.viewBody = function (secCd, reason, skip) {
    const b = { section_cd: str(secCd) };
    const r = str(reason).trim();
    if (r) b.reason = r;
    if (skip === true) b.skip_approval = true;
    return b;
  };
  pa.assignBody = function (emp, reason, skip) {
    const b = { emp_no: str(emp) };
    const r = str(reason).trim();
    if (r) b.reason = r;
    if (skip === true) b.skip_approval = true;
    return b;
  };

  // ── 응답 정리 ────────────────────────────────────────────────────
  // → { basis, sections:{prep,proposal,after}, view:{prep,after}, assign } | null(모양이 다르면 null = 판정하지 않는다)
  pa.parseAccess = function (j) {
    const a = j && typeof j === 'object' ? j.access : null;
    if (!a || typeof a !== 'object' || !a.sections || typeof a.sections !== 'object') return null;
    const lv = function (x) { const s = str(x).toUpperCase(); return s === 'NONE' || s === 'READ' || s === 'WRITE' ? s : ''; };
    const vr = a.view_requests && typeof a.view_requests === 'object' ? a.view_requests : {};
    const norm = function (x) {
      if (!x || typeof x !== 'object') return null;
      const s = str(x.status).toUpperCase();
      return { status: s === 'PENDING' || s === 'APPROVED' ? s : 'NONE', req_id: x.req_id == null ? '' : str(x.req_id), approver_name: str(x.approver_name),
        can_request: x.can_request === true, skip: x.approval_skip_available === true };
    };
    const pas = a.proposal_assign && typeof a.proposal_assign === 'object' ? { enabled: a.proposal_assign.enabled === true, reason: str(a.proposal_assign.reason) } : null;
    return { basis: str(a.basis), sections: { prep: lv(a.sections.prep), proposal: lv(a.sections.proposal), after: lv(a.sections.after) },
      view: { prep: norm(vr.prep), after: norm(vr.after) }, assign: pas };
  };
  // 구간(bid·prep·agree)의 열람 수준 NONE|READ|WRITE, 모르면 ''(= 지금 그대로)
  pa.level = function (acc, phaseKey) {
    const k = pa.PHASE_SEC[phaseKey];
    return acc && acc.sections && k ? str(acc.sections[k]) : '';
  };
  // 세 구간이 모두 NONE이고 열람 요청 길도 없다 = 이 건의 담당이 아님 → 안내 한 줄
  pa.noneAll = function (acc) {
    return !!acc && acc.sections.prep === 'NONE' && acc.sections.proposal === 'NONE' && acc.sections.after === 'NONE' && !acc.view.prep && !acc.view.after;
  };
  // 자동으로 열 단계가 가려진 구간이면 가려지지 않은 첫 구간의 입구 단계로 옮긴다. 모두 가려졌으면 그대로.
  pa.accessibleIdx = function (pt, idx, acc, view, row, marks) {
    if (!acc || pa.level(acc, pt.phaseOf(idx)) !== 'NONE') return idx;
    for (let i = 0; i < pt.PHASES.length; i += 1) {
      const key = pt.PHASES[i].key;
      if (pa.level(acc, key) !== 'NONE') return pt.phaseEntryIdx(key, view, row, marks);
    }
    return idx;
  };
  pa.parseAssignees = function (j) {
    if (!j || typeof j !== 'object' || !Array.isArray(j.assignees)) return null;
    const max = Number(j.max_assignees);
    return {
      assignees: arr(j.assignees).filter(function (x) { return x && x.emp_no != null; }).map(function (x) { return { emp_no: str(x.emp_no), name: str(x.name), org_label: str(x.org_label), kind_cd: str(x.kind_cd) }; }),
      pending: arr(j.pending).filter(Boolean).map(function (x) { return { req_id: x.req_id == null ? '' : str(x.req_id), subject_name: str(x.subject_name), kind_cd: str(x.kind_cd), approver_name: str(x.approver_name) }; }),
      candidates: arr(j.candidates).filter(function (x) { return x && x.emp_no != null; }).map(function (x) { return { emp_no: str(x.emp_no), name: str(x.name), org_label: str(x.org_label), kind_cd: str(x.kind_cd), approver_name: str(x.approver_name), resolved: x.approver_resolved !== false, dept_cd: str(x.dept_cd), dept_name: str(x.dept_name) }; }),   // org_label·dept_name: 서버 후보 응답에 없으면 빈 값(소속 칸 '—', 부서 목록은 '소속 정보 없음'만)
      can_request: j.can_request === true, skip: j.approval_skip_available === true, max: max > 0 ? Math.floor(max) : pa.MAX_DEFAULT,
    };
  };
  // PT 담당자 창 응답 GET …/prep/pt-owners { owners[{emp_no,name,org_label}], candidates[…], max } → 담당자 창이 쓰는 d 모양. 모양이 다르면 null.
  // 결재가 없어 pending은 비고, 모두 고를 수 있다(resolved). 후보에 부서가 따로 없어 부서 거르기는 소속(org_label) 글자로 한다.
  pa.parsePtOwners = function (j) {
    if (!j || typeof j !== 'object' || !Array.isArray(j.owners) || !Array.isArray(j.candidates)) return null;
    const max = Number(j.max);
    const one = function (x) { return { emp_no: str(x.emp_no), name: str(x.name), org_label: str(x.org_label), kind_cd: '', approver_name: '', resolved: true, dept_cd: '', dept_name: str(x.org_label) }; };
    return {
      assignees: j.owners.filter(function (x) { return x && x.emp_no != null; }).map(one),
      pending: [],
      candidates: j.candidates.filter(function (x) { return x && x.emp_no != null; }).map(one),
      can_request: true, skip: false, max: max > 0 ? Math.floor(max) : pa.MAX_DEFAULT,
    };
  };
  // 고를 수 있는 후보: 이미 배정된 사람·결재 대기 중(이름 대조)인 사람·승인할 사람이 없는 사람은 고르지 못한다.
  // → [{ c, off: ''|'wait'|'nolead' }] (이미 배정된 사람은 목록에서 뺀다)
  pa.candidateRows = function (d) {
    const have = {};
    d.assignees.forEach(function (a) { have[a.emp_no] = true; });
    const wait = {};
    d.pending.forEach(function (p) { if (p.subject_name) wait[p.subject_name] = true; });
    return d.candidates.filter(function (c) { return !have[c.emp_no]; }).map(function (c) {
      return { c: c, off: wait[c.name] ? 'wait' : (c.resolved ? '' : 'nolead') };
    });
  };

  // ── 담당자 추가 창(좌우 두 목록, 12-11) 상태·규칙 ───────────────────
  // add = { q, dept, lsel(왼쪽 체크), right(오른쪽 명단 emp_no, 옮긴 순서), rsel(오른쪽 체크), confirm, skip, err, d }
  pa.DEPT_NONE = '__none__';
  pa.newAdd = function (kind) { return { q: '', dept: '', lsel: [], right: [], rsel: [], confirm: false, skip: false, err: '', d: null, kind: kind === 'pt' ? 'pt' : '' }; };
  pa.deptList = function (d) {
    const seen = {}, names = []; let none = false;
    pa.candidateRows(d).forEach(function (r) {
      const n = r.c.dept_name;
      if (!n) { none = true; return; }
      if (!seen[n]) { seen[n] = true; names.push(n); }
    });
    names.sort(function (x, y) { return x.localeCompare(y, 'ko'); });
    return { names: names, none: none };
  };
  // 왼쪽 목록: 이미 배정된 사람은 빠지고, 부서·이름(부분 일치)으로 거른다. 오른쪽 명단에 있는 사람도 남는다(added: true — 같은 사람만 또 못 넣는다, 12-11).
  // 결재 대기·승인할 사람 없음은 꺼진 줄(off)로 남는다.
  pa.leftRows = function (d, add) {
    const inR = {};
    arr(add.right).forEach(function (e) { inR[e] = true; });
    const q = str(add.q).trim().toLowerCase(), dp = str(add.dept);
    return pa.candidateRows(d).filter(function (r) {
      if (dp === pa.DEPT_NONE) { if (r.c.dept_name) return false; } else if (dp && r.c.dept_name !== dp) return false;
      return !q || r.c.name.toLowerCase().indexOf(q) >= 0;
    }).map(function (r) { return { c: r.c, off: r.off, added: !!inR[r.c.emp_no] }; });
  };
  pa.rightRows = function (d, add) {
    const by = {};
    d.candidates.forEach(function (c) { by[c.emp_no] = c; });
    return arr(add.right).filter(function (e) { return by[e]; }).map(function (e) { return { c: by[e], off: '' }; });
  };
  // 왼쪽에서 체크했고 지금 보이는(꺼지지 않은) 사람, 화면 순서
  pa.pickedLeft = function (d, add) {
    const on = {};
    arr(add.lsel).forEach(function (e) { on[e] = true; });
    return pa.leftRows(d, add).filter(function (r) { return !r.off && on[r.c.emp_no]; }).map(function (r) { return r.c.emp_no; });
  };
  // [추가]: 체크한 새 사람을 오른쪽 맨 아래로. 이미 오른쪽에 있는 사람은 옮기지 않고 '이미 추가되었습니다.'를 남긴다(새 사람은 함께 옮김).
  // 한 건 상한(max − 이미 배정 − 오른쪽)을 넘는 만큼은 옮기지 않고 안내를 남긴다. 같은 업무 인원 수는 막지 않는다(사용자 12-11).
  pa.moveRight = function (d, add) {
    const inR = {};
    arr(add.right).forEach(function (e) { inR[e] = true; });
    const pick = pa.pickedLeft(d, add);
    const fresh = pick.filter(function (e) { return !inR[e]; });
    const dup = fresh.length < pick.length;
    const room = Math.max(0, d.max - d.assignees.length - arr(add.right).length);
    const take = fresh.slice(0, room);
    add.right = arr(add.right).concat(take);
    add.lsel = [];
    add.err = dup ? pa.T.xDup : (take.length < fresh.length ? (add.kind === 'pt' ? pa.T.pto.pickMax(d.max, room) : pa.T.pickMax(d.max)) : '');
    return take.length;
  };
  pa.moveLeft = function (add) {
    const rm = arr(add.rsel);
    add.right = arr(add.right).filter(function (e) { return rm.indexOf(e) < 0; });
    add.rsel = []; add.err = '';
  };
  // [취소]·Esc: 오른쪽 명단에 사람이 있으면 확인 창, 없으면 바로 닫기
  pa.cancelAction = function (add) { return add && arr(add.right).length ? 'confirm' : 'close'; };

  // ── 마크업 ───────────────────────────────────────────────────────
  function kindChip(k) { const t = pa.KIND[str(k)] || str(k); return '<span class="pa-chip' + (str(k) === 'DS' ? ' blue' : '') + '">' + esc(t) + '</span>'; }
  function bars() {   // 자리표시 막대 — 실제 값은 없다
    let h = '';
    for (let i = 0; i < 4; i += 1) h += '<div class="pa-st"><span class="pa-bar s"></span><span class="pa-bar l"></span><span class="pa-bar m"></span></div>';
    return h;
  }
  pa.noAssignHtml = function () { return '<p class="pa-none" role="note">' + esc(pa.T.noAssign) + '</p>'; };
  // 가려진 구간: 막대 + 가운데 문구와 [결재 요청] / [결재 요청 취소]. 막대 영역은 aria-hidden.
  pa.veilHtml = function (phaseKey, label, acc) {
    const T = pa.T, cd = pa.VIEW_CD[phaseKey] || '';
    const vr = acc && acc.view ? acc.view[pa.PHASE_SEC[phaseKey]] : null;
    let ov;
    if (vr && vr.status === 'PENDING') {
      ov = '<p class="pa-ov-t">' + esc(T.veilWait) + '<span class="sr-only">' + esc(T.veilWaitSr) + '</span></p>' +
        (vr.req_id ? '<button type="button" class="pa-wait" data-act="pa-view-cancel" data-req="' + esc(vr.req_id) + '" data-sec="' + esc(cd) + '">' + esc(T.btnCancel) + '</button>' : '');
    } else if (vr && vr.can_request && cd) {
      ov = '<p class="pa-ov-t">' + esc(T.veilAsk) + '</p><button type="button" class="pa-pri" data-act="pa-view" data-sec="' + esc(cd) + '" data-ph="' + esc(phaseKey) + '">' + esc(T.btnReq) + '</button>';
    } else {
      ov = '<p class="pa-ov-t">' + esc(T.veilNo) + '</p>';
    }
    return '<section class="pa-ph pa-veil" id="pa-veil" data-ph="' + esc(phaseKey) + '" aria-labelledby="pa-veil-t">' +
      '<div class="pa-ph-h"><h3 id="pa-veil-t" tabindex="-1">' + esc(label) + '</h3></div>' +
      '<div class="pa-inner" aria-hidden="true">' + bars() + '</div>' +
      '<div class="pa-ov" role="group" aria-labelledby="pa-veil-t">' + ov + '</div></section>';
  };
  // 허가된(읽기 전용) 구간 머리 안내 — 파란 글, 테두리 없음
  pa.roHtml = function (acc, phaseKey, view) {
    const vr = acc && acc.view ? acc.view[pa.PHASE_SEC[phaseKey]] : null;
    return '<p class="pa-ro" role="note">' + esc(pa.isGrantRead(acc, vr) ? pa.T.ro(vr ? vr.approver_name : '') : (pa.watchRoText(view) || pa.T.roRole)) + '</p>';
  };
  // 관심 건 주인의 읽기 안내(12-11): 시작 전이면 [사전준비 시작], 담당에서 빠진 옛 건이면 [내가 다시 맡기]로 안내. 역할이 아니라 서버 viewer 필드만 본다.
  pa.watchRoText = function (view) {
    const v = view || {}, vw = v.viewer || {};
    if (vw.can_owner_rejoin === true) return pa.T.roRejoin;
    if (vw.is_watch_owner === true && vw.can_start_prep === true && v.state_cd === 'CONFIRMED') return pa.T.roWatchStart;
    return '';
  };
  // 열람 '허가'(구간별 열람 결재가 승인됨)로 읽는 중인가. 부장·팀장 같은 역할 열람(HEAD 등)은 허가가 아니다.
  pa.isGrantRead = function (acc, vr) {
    return !!vr && vr.status === 'APPROVED' || !!acc && /GRANT/.test(str(acc.basis));
  };
  // 제안서 담당자(전산·디자이너) 화면의 상단 안내 안 A(12-07): 구간 막대 바로 아래에 한 번만. 올리기·체크 단추가 없고 작업은 작업함에서 한다.
  pa.isAssigneeOnly = function (acc) { return !!acc && acc.basis === 'PROPOSAL_ASSIGNEE'; };
  pa.asgRoHtml = function () {
    const T = pa.T;
    return '<div class="pa-asg-ro"><p class="pa-ro" role="note">' + esc(T.asgRo) + ' ' + esc(T.asgRo2) + '</p>' +
      '<button type="button" data-act="go-nav" data-nav="tasks">' + esc(T.asgGo) + '</button></div>';
  };
  // 상단 띠 후보(NEXT 176 2차): prep.caseNoticeHtml 이 m.ro 로 받는다. 글은 pa.T 그대로, 앞의 ⓘ 만 뗀다.
  // 띠 글은 띠 전용 문안(pa.T.band)을 쓴다. '이 구간' 대신 구간 이름 — 띠가 구간 막대 위에 있어 '이 구간'이 가리킬 곳이 없다.
  const secName = function (phaseKey) { const pt = root.preptask; return pt && pt.phaseLabel ? pt.phaseLabel(phaseKey) : ''; };
  pa.asgRoItem = function () {
    const T = pa.T;
    return { head: '읽기 전용', text: T.band.asgRo,
      acts: '<button type="button" data-act="go-nav" data-nav="tasks">' + esc(T.asgGo) + '</button>' };
  };
  // label = 호출자가 넘긴 구간 이름(로드 순서·root.preptask 에 기대지 않기 위함). 없을 때만 secName 으로 찾는다.
  pa.roItem = function (acc, phaseKey, view, label) {
    const B = pa.T.band, vr = acc && acc.view ? acc.view[pa.PHASE_SEC[phaseKey]] : null;
    const nm = typeof label === 'string' && label ? label : secName(phaseKey);
    if (pa.isGrantRead(acc, vr)) return { head: '열람 허가됨', text: B.ro(nm, vr ? vr.approver_name : '') };
    const w = pa.watchRoText(view);
    return { head: '읽기 전용', text: w === pa.T.roRejoin ? B.roRejoin : w === pa.T.roWatchStart ? B.roWatchStart : B.roRole(nm) };
  };
  // 읽기 전용 구간: 입력·저장·삭제 단추를 없애고 칸을 잠근다. 보기 전용 단추(이전·다음·펼침·내려받기·안내 등)는 남긴다.
  const KEEP_ACT = ['ts-prev', 'ts-next', 'ts-phase', 'go-nav', 'tip', 'doc-toggle', 'download', 'st-sec', 'wr-sec','toggle-void', 'sd-orig', 'sh-memo-tg', 'pd-retry'];
  // keep = 서버가 이 사람에게 허용한 단추(data-act) 목록 — pa.grantedActs
  pa.lockReadOnly = function (box, keep) {
    if (!box || !box.querySelectorAll) return;
    Array.prototype.slice.call(box.querySelectorAll('button')).forEach(function (b) {
      const a = b.getAttribute('data-act') || '';
      if (KEEP_ACT.indexOf(a) >= 0 || arr(keep).indexOf(a) >= 0 || (b.classList && b.classList.contains('ts-step'))) return;
      if (b.parentNode) b.parentNode.removeChild(b);
    });
    Array.prototype.slice.call(box.querySelectorAll('input, textarea, select')).forEach(function (x) {
      if (x.tagName === 'SELECT' || x.type === 'checkbox' || x.type === 'radio' || x.type === 'file') x.disabled = true; else x.readOnly = true;
    });
  };
  // 제안서 담당자(basis PROPOSAL_ASSIGNEE)는 열린 구간을 모두 읽기만 한다(사용자 12-07). 서버 sections가 WRITE여도 화면은 잠근다. 서버가 READ로 바꾸면 같은 결과.
  pa.lockLevel = function (acc, phaseKey) {
    const lv = pa.level(acc, phaseKey);
    return acc && (acc.basis === 'PROPOSAL_ASSIGNEE' || acc.basis === 'PROPOSAL_HISTORY' || acc.basis === 'PROPOSAL_TEAM') && lv && lv !== 'NONE' ? 'READ' : lv;
  };
  // 담당자를 정하는 일은 '아직 담당이 아니라서 읽기만'인 사람이 한다(새로 확정한 건의 확정자·팀장, NEXT 165 ①). 이 단추만은 서버 값이 허용하면 남긴다.
  //   viewer.can_start_prep·can_request_open·can_withdraw_open = 사전준비 시작·옛 개설 신청·회수, access.basis SALES_LEAD = 이 건의 팀장(담당자 변경),
  //   access.proposal_assign.enabled = 배정 상자(상자 안 단추는 목록 응답의 can_request가 있어야 그려진다).
  pa.grantedActs = function (acc, view) {
    const vw = (view && view.viewer) || {}, out = [];
    if (vw.can_start_prep === true) out.push('prep-start-open');
    if (vw.can_request_open === true) out.push('open-request-open');
    if (vw.can_withdraw_open === true) out.push('withdraw');
    if (acc && acc.basis === 'SALES_LEAD') out.push('assignee-change');
    if (acc && acc.assign && acc.assign.enabled === true) out.push('pa-add-open', 'pa-asg-rel', 'pa-asg-rel-no', 'pa-asg-cancel', 'pa-asg-retry');
    else if (acc && acc.assign && pa.watchGoalViewer(view)) out.push('pa-add-open');   // 관심 건 [+ 담당자 추가](NEXT 179)
    return out;
  };
  pa.afterPaint = function (box, acc, phaseKey, view) {
    if (box && acc && pa.lockLevel(acc, phaseKey) === 'READ') pa.lockReadOnly(box.querySelector('#ts-body'), pa.grantedActs(acc, view));
  };
  pa.GRANT_PREP = 'PROPOSAL_GRANT_PREP';
  // 허가로 연 상세(view.view_basis)는 어느 구간이든 읽기 전용 — access 응답을 못 받았을 때의 안전장치
  // acc 가 없을 때(응답 없음) 제안서 담당자(view_basis PROPOSAL_ASSIGNEE)의 2구간도 읽기 전용으로 잠근다(12-12 qa F5). acc 가 있으면 afterPaint(lockLevel)가 이미 잠갔고 서버가 허용한 단추를 남겼으므로 건드리지 않는다.
  // fromHistory = 이력 화면에서 열었음(prep S.history). 이력에서 연 상세는 연 사람이 누구든(팀장·부장·옛/활성 담당 포함) view_basis 와 무관하게 읽기 전용(qa P2-1, 규칙 33행).
  pa.afterPaintGrant = function (box, view, acc, fromHistory) {
    if (!box || !view) return;
    if (fromHistory || view.view_basis === pa.GRANT_PREP || view.view_basis === pa.HISTORY || view.view_basis === pa.PROPOSAL_HISTORY || view.view_basis === pa.PROPOSAL_TEAM || (!acc && view.view_basis === pa.ASSIGNEE)) pa.lockReadOnly(box.querySelector('#ts-body'));
  };
  pa.HISTORY = 'CASE_HISTORY';   // 184 이력 화면에서 연 끝난 건 — 서버가 viewer.* 를 모두 false 로 주고, 화면도 어느 구간이든 읽기 전용으로 잠근다
  // 1구간(제안 사전준비) 열람 허가자는 2구간(phaseKey 'prep' = 제안서 작성) 본문을 보지 못한다 — access 응답이 없어도(null) view_basis만으로 가린다(12-07 qa P2-5).
  // 제안서 담당자(전산·디자이너, view_basis PROPOSAL_ASSIGNEE)는 1·3구간('bid'·'agree')을 보지 못한다 — 같은 방식.
  pa.ASSIGNEE = 'PROPOSAL_ASSIGNEE';
  pa.PROPOSAL_HISTORY = 'PROPOSAL_HISTORY';   // 12-14 끝난 건 같은 팀 옛 제안서 담당(전산·디자이너) — 2구간만 읽기, 이름 가림, 확정본 단서(task_id) 없음
  pa.PROPOSAL_TEAM = 'PROPOSAL_TEAM';   // 12-15 전산팀장이 팀원의 진행 중 IT 배정 건 상세를 2구간만 읽기 전용으로 여는 근거 — PROPOSAL_HISTORY 와 같은 취급
  pa.grantVeil = function (view, phaseKey) {
    if (!view) return false;
    if (view.view_basis === pa.GRANT_PREP) return phaseKey === 'prep';
    return (view.view_basis === pa.ASSIGNEE || view.view_basis === pa.PROPOSAL_HISTORY || view.view_basis === pa.PROPOSAL_TEAM) && (phaseKey === 'bid' || phaseKey === 'agree');
  };
  // access 응답이 없을 때(null) 담당자 상세가 처음 여는 단계 — 가려질 구간이면 2구간(제안서 작성) 입구로.
  pa.accessFallbackIdx = function (pt, idx, view, row, marks) {
    if (!view || view.view_basis !== pa.ASSIGNEE) return idx;
    return pt.phaseOf(idx) === 'prep' ? idx : pt.phaseEntryIdx('prep', view, row, marks);
  };

  // 배정 상자가 꺼진 사유(서버 proposal_assign.reason: WATCH_CASE | NOT_OPENING_TEAM | STATE)별 문구. 한글이 든 사유는 그대로, 모르는 코드는 일반 문구.
  pa.offText = function (reason) {
    const r = str(reason), T = pa.T;
    if (/[가-힣]/.test(r)) return r;
    if (r.indexOf('WATCH') === 0) return T.asgOff;           // 관심 기관(WATCH_CASE) = 목표 기관이 아님
    if (r === 'NOT_OPENING_TEAM') return T.asgOffTeam;
    return T.asgOffOther;
  };
  // 제안서 담당자 배정 상자(영업 개설 팀) — acc.assign이 없으면 상자 자체가 없다. st = prep 상태의 pa 조각 { assign:{state,d}, sel, skip, relAsk, busy, err }
  // extra = 상자 맨 아래에 붙일 마크업(호출자가 이미 이스케이프한 것 — 1단계의 제출 마감일 칸). 켜진 상자의 불러오는 중·오류·정상 상태에만 붙는다.
  // 관심 건(목표 기관 아님)의 안쪽 사람(♥ 주인·활성 담당)이면 viewer 의 goal_request·can_request_goal 을 돌려준다(NEXT 179). 그 밖은 null.
  pa.watchGoalViewer = function (view) {
    const vw = (view && view.viewer) || {}, st = str(vw.goal_request);
    if (!st || !(vw.is_watch_owner === true || vw.is_assignee === true)) return null;
    return { goal_request: st, can_request_goal: vw.can_request_goal === true };
  };
  pa.assignBoxHtml = function (acc, st, extra, view) {
    const T = pa.T, a = acc && acc.assign;
    const ex = extra ? String(extra) : '';
    if (!a) return '';
    const head = function (sum) { return '<div class="pa-sec-h"><span class="pa-n">1</span><span>' + esc(T.asgTitle) + '</span><span class="pa-sum">' + sum + '</span></div>'; };
    if (!a.enabled && str(a.reason).indexOf('WATCH') === 0 && pa.watchGoalViewer(view)) {   // 관심 건: 상자와 [+ 담당자 추가]를 보인다 — 누르면 목표 기관 결재 먼저 팝업(후보 목록은 목표 건만 받는다)
      return '<div class="pa-sec" id="pa-assign">' + head('') + '<div class="pa-sec-b"><div class="pa-row"><button type="button" class="pa-pri" id="pa-asg-open" data-act="pa-add-open" aria-haspopup="dialog">' + esc(T.asgOpen) + '</button></div>' +
        '<p class="pa-err" id="pa-asg-err" role="alert">' + esc(st && st.err || '') + '</p></div></div>';
    }
    if (!a.enabled) {
      const why = pa.offText(a.reason);
      return '<div class="pa-sec pa-off" id="pa-assign">' + head(esc(T.asgOffSum)) + '<div class="pa-sec-b"><p class="pa-strong">' + esc(why) + '</p>' +
        '<div class="pa-row"><button type="button" disabled aria-disabled="true">배정 요청</button></div></div></div>';
    }
    const p = st || {}, as = p.assign;
    if (!as || as.state === 'loading') return '<div class="pa-sec" id="pa-assign">' + head('') + '<div class="pa-sec-b"><p class="pa-note" role="status">' + esc(T.asgLoading) + '</p>' + ex + '</div></div>';
    if (as.state === 'err' || !as.d) {
      return '<div class="pa-sec" id="pa-assign">' + head('') + '<div class="pa-sec-b"><p class="pa-note" role="alert">' + esc(T.asgFail) + '</p>' +
        '<div class="pa-row"><button type="button" data-act="pa-asg-retry">' + esc(T.retry) + '</button></div>' + ex + '</div></div>';
    }
    const d = as.d, n = d.assignees.length, full = n >= d.max;
    const sum = (n > 0 ? '<span class="pa-ok" aria-hidden="true">✓</span> ' : '') + esc('배정 ' + n + ' / ' + d.max + '명' + (d.pending.length ? ' · 대기 ' + d.pending.length + '건' : ''));
    let b = '';
    if (d.pending.length) {
      b += '<p class="pa-sub">' + esc(T.asgPending) + '</p><table class="pa-tbl"><caption class="sr-only">' + esc(T.asgPending) + '</caption><thead><tr><th>' + esc(T.cols.target) + '</th><th>' + esc(T.cols.kind) + '</th><th>' + esc(T.cols.approver) + '</th><th class="pa-act-c"><span class="sr-only">동작</span></th></tr></thead><tbody>' +
        d.pending.map(function (x) {
          return '<tr><td>' + esc(x.subject_name) + '</td><td>' + kindChip(x.kind_cd) + '</td><td>' + esc(x.approver_name) + '</td><td class="pa-act-c">' +
            (d.can_request && x.req_id ? '<button type="button" data-act="pa-asg-cancel" data-req="' + esc(x.req_id) + '" aria-label="' + esc(x.subject_name + ' ' + T.btnCancel) + '">' + esc(T.btnCancel) + '</button>' : '') + '</td></tr>';
        }).join('') + '</tbody></table>';
    }
    if (n) {
      b += '<p class="pa-sub">' + esc(T.asgCur) + '</p><table class="pa-tbl"><caption class="sr-only">' + esc(T.asgCur) + '</caption><thead><tr><th>' + esc(T.cols.org) + '</th><th>' + esc(T.cols.name) + '</th><th>' + esc(T.cols.kind) + '</th><th class="pa-act-c"><span class="sr-only">동작</span></th></tr></thead><tbody>' +
        d.assignees.map(function (x) {
          const asking = p.relAsk === x.emp_no;
          const act = !d.can_request ? '' : (asking
            ? '<button type="button" class="pa-danger" data-act="pa-asg-rel" data-emp="' + esc(x.emp_no) + '">' + esc(T.releaseOk) + '</button> <button type="button" data-act="pa-asg-rel-no" data-emp="' + esc(x.emp_no) + '">' + esc(T.releaseNo) + '</button>'
            : '<button type="button" class="pa-danger" data-act="pa-asg-rel" data-emp="' + esc(x.emp_no) + '" aria-label="' + esc(x.name + ' ' + T.release) + '">' + esc(T.release) + '</button>');
          return '<tr><td>' + esc(x.org_label) + '</td><td>' + esc(x.name) + '</td><td>' + kindChip(x.kind_cd) + '</td><td class="pa-act-c">' + act + '</td></tr>';
        }).join('') + '</tbody></table>';
    }
    if (d.can_request) {
      if (full) b += '<p class="pa-note">' + esc(T.asgFull(d.max)) + '</p>';
      else {
        const pickable = pa.candidateRows(d).filter(function (r) { return !r.off; }).length;   // 후보 표·체크·[배정 요청]은 [+ 담당자 추가] 창 안으로 옮겼다(12-11)
        b += '<div class="pa-row"><button type="button" class="pa-pri" id="pa-asg-open" data-act="pa-add-open" aria-haspopup="dialog"' + (pickable ? '' : ' disabled') + '>' + esc(T.asgOpen) + '</button>' +
          (pickable ? '' : '<span class="pa-note">' + esc(T.asgNoCand) + '</span>') + '</div>';   // 결재자 안내 문구는 화면에서 뺐다(12-15, 규칙은 화면규칙에)
      }
    }
    b += '<p class="pa-err" id="pa-asg-err" role="alert">' + esc(p.err || '') + '</p>';
    return '<div class="pa-sec" id="pa-assign">' + head(sum) + '<div class="pa-sec-b">' + b + ex + '</div></div>';
  };

  // 열람 결재 요청 창. m = { inst, secName, approver, skip }, v = { reason, skipOn }
  pa.viewDialogHtml = function (m) {
    const T = pa.T;
    return '<div class="modal-box tm-modal-box pa-dlg" role="dialog" aria-modal="true" aria-labelledby="pa-dlg-t" aria-describedby="pa-dlg-d">' +
      '<h3 id="pa-dlg-t">' + esc(T.vdTitle) + '</h3>' +
      '<p id="pa-dlg-d" class="pa-note">' + esc(T.vdBody(m.inst, m.secName)) + '</p>' +
      (m.approver ? '<p class="pa-box">' + esc(T.vdApprover) + ': <b>' + esc(m.approver) + '</b> <span class="pa-note">' + esc(T.vdLead) + '</span></p>' : '') +
      '<label for="pa-reason">' + esc(T.vdReason) + '</label><input type="text" id="pa-reason" maxlength="200" autocomplete="off">' +
      (m.skip ? '<label class="pa-skip"><input type="checkbox" id="pa-dlg-skip"><span><b>' + esc(T.skipLbl) + '</b><span class="pa-demo">' + esc(T.skipDemo) + '</span><small>' + esc(T.skipView) + '</small></span></label>' : '') +
      '<p class="pa-err" id="pa-dlg-err" role="alert"></p>' +
      '<div class="pa-acts"><button type="button" id="pa-dlg-close" data-act="pa-dlg-close">' + esc(T.close) + '</button><button type="button" class="pa-pri" id="pa-dlg-go" data-act="pa-dlg-go">' + esc(T.submit) + '</button></div></div>';
  };

  // ── 담당자 추가 창(좌우 두 목록) 마크업 ──
  function xLead(r) { return r.off === 'wait' ? '<span class="pa-gray">' + esc(pa.T.asgWaiting) + '</span>' : (r.off === 'nolead' ? '<span class="pa-gray">' + esc(pa.T.asgNoLead) + '</span>' : esc(r.c.approver_name)); }
  function xRow(r, act, on, isPt) {
    const c = r.c, off = !!r.off, cls = off ? 'is-off' : ((on ? 'is-on' : '') + (r.added ? ' is-added' : '')).trim();
    return '<tr' + (cls ? ' class="' + cls + '"' : '') + '><td class="pa-chk-c"><input type="checkbox" data-act="' + act + '" data-emp="' + esc(c.emp_no) + '" aria-label="' + esc(c.name + ' 선택') + '"' + (off ? ' disabled' : '') + (on && !off ? ' checked' : '') + '></td>' +
      '<td>' + (c.org_label || c.dept_name ? esc(c.org_label || c.dept_name) : '—') + '</td><td>' + esc(c.name) + (r.added ? ' <span class="pa-gray pa-xadded">' + esc(pa.T.xAdded) + '</span>' : '') + '</td>' +
      (isPt ? '' : '<td>' + kindChip(c.kind_cd) + '</td><td>' + xLead(r) + '</td>') + '</tr>';   // PT 담당자 창은 구분·승인할 사람 열이 없다(결재 없음)
  }
  function xTable(label, allId, allAct, allOn, allDis, body, isPt) {
    const T = pa.T;
    return '<div class="pa-xscroll"><table class="pa-tbl" aria-label="' + esc(label) + '"><caption class="sr-only">' + esc(label) + '</caption><thead><tr><th class="pa-chk-c"><input type="checkbox" id="' + allId + '" data-act="' + allAct + '" aria-label="' + esc(label + ' 모두 선택') + '"' + (allOn ? ' checked' : '') + (allDis ? ' disabled' : '') + '></th>' +
      '<th>' + esc(T.cols.org) + '</th><th>' + esc(T.cols.name) + '</th>' + (isPt ? '' : '<th>' + esc(T.cols.kind) + '</th><th>' + esc(T.cols.lead) + '</th>') + '</tr></thead><tbody>' + body + '</tbody></table></div>';
  }
  function mapOf(list) { const m = {}; arr(list).forEach(function (e) { m[e] = true; }); return m; }
  pa.leftColHtml = function (d, add) {
    const T = pa.T, isPt = add.kind === 'pt', cs = isPt ? 3 : 5, rows = pa.leftRows(d, add), on = mapOf(add.lsel), pickable = rows.filter(function (r) { return !r.off; });
    let body;
    if (rows.length) body = rows.map(function (r) { return xRow(r, 'pa-x-lpick', !!on[r.c.emp_no], isPt); }).join('');
    else {
      const q = str(add.q).trim();
      let msg;
      if (!pa.candidateRows(d).length) msg = '<p>' + esc(isPt ? T.pto.noCand : T.asgNoCand) + '</p>';
      else msg = '<p>' + esc(T.xNoMatch(q)) + '</p>';
      body = '<tr class="pa-xempty"><td colspan="' + cs + '">' + msg + '</td></tr>';
    }
    return '<h4 class="pa-xh" id="pa-xl-h">' + esc(T.xLeft) + ' <span class="pa-xn" aria-live="polite">' + rows.length + '명</span></h4>' +
      xTable(T.xLeft, 'pa-xl-all', 'pa-x-lall', pickable.length > 0 && pickable.every(function (r) { return on[r.c.emp_no]; }), pickable.length === 0, body, isPt);
  };
  pa.rightColHtml = function (d, add) {
    const T = pa.T, isPt = add.kind === 'pt', rows = pa.rightRows(d, add), on = mapOf(add.rsel), head = isPt ? T.pto.right : T.xRight;
    const body = rows.length ? rows.map(function (r) { return xRow(r, 'pa-x-rpick', !!on[r.c.emp_no], isPt); }).join('') : '<tr class="pa-xempty"><td colspan="' + (isPt ? 3 : 5) + '">' + esc(T.xRightEmpty) + '</td></tr>';
    return '<h4 class="pa-xh" id="pa-xr-h">' + esc(head) + ' <span class="pa-xn" aria-live="polite">' + rows.length + '명</span></h4>' +
      xTable(head, 'pa-xr-all', 'pa-x-rall', rows.length > 0 && rows.every(function (r) { return on[r.c.emp_no]; }), rows.length === 0, body, isPt);
  };
  // 담당자 추가 창. d = parseAssignees 결과, add = pa.newAdd() 상태
  pa.addDialogHtml = function (d, add) {
    const T = pa.T, isPt = add.kind === 'pt', dl = pa.deptList(d), cur = str(add.dept), nR = arr(add.right).length;
    const opt = function (v, t) { return '<option value="' + esc(v) + '"' + (cur === v ? ' selected' : '') + '>' + esc(t) + '</option>'; };
    const sel = '<select id="pa-x-dept" data-act="pa-x-dept">' + opt('', T.xDeptAll) + dl.names.map(function (n) { return opt(n, n); }).join('') + (dl.none ? opt(pa.DEPT_NONE, T.xDeptNone) : '') + '</select>';
    const addOn = pa.pickedLeft(d, add).length > 0, rmOn = arr(add.rsel).length > 0, skipOn = add.skip === true && d.skip && !isPt;
    const skip = d.skip && !isPt ? '<label class="pa-skip"><input type="checkbox" data-act="pa-skip"' + (add.skip ? ' checked' : '') + '><span><b>' + esc(T.skipLbl) + '</b><span class="pa-demo">' + esc(T.skipDemo) + '</span><small>' + esc(T.skipAsg) + '</small></span></label>' : '';
    return '<div class="modal-box pa-dlg pa-xdlg" role="dialog" aria-modal="true" aria-labelledby="pa-x-t">' +
      '<h3 id="pa-x-t">' + esc(isPt ? T.pto.title : T.xTitle) + '</h3>' +
      '<div class="pa-find" role="search" aria-label="' + esc(T.xFind) + '"><label>' + esc(T.xDept) + ' ' + sel + '</label>' +
      '<label>' + esc(T.xName) + ' <input type="search" id="pa-x-q" data-act="pa-x-q" placeholder="' + esc(T.xNamePh) + '" autocomplete="off" maxlength="40" value="' + esc(add.q) + '"></label></div>' +
      '<div class="pa-xfer"><section class="pa-xcol" id="pa-xl" aria-labelledby="pa-xl-h">' + pa.leftColHtml(d, add) + '</section>' +
      '<section class="pa-xcol" id="pa-xr" aria-labelledby="pa-xr-h">' + pa.rightColHtml(d, add) + '</section></div>' +
      '<div class="pa-xmove"><button type="button" class="pa-xb pa-xb-add' + (addOn ? ' is-on' : '') + '" id="pa-x-add" data-act="pa-x-add"' + (addOn ? '' : ' disabled') + '>' + esc(T.xAdd) + '</button>' +
      '<button type="button" class="pa-xb pa-xb-rm' + (rmOn ? ' is-on' : '') + '" id="pa-x-rm" data-act="pa-x-rm"' + (rmOn ? '' : ' disabled') + '>' + esc(T.xRemove) + '</button></div>' +
      '<p class="pa-err" id="pa-x-err" role="alert">' + esc(add.err || '') + '</p>' +
      '<div class="pa-xfoot"><div class="pa-xnote">' + (isPt ? '' : skip + '<p class="pa-note" id="pa-asg-note">' + esc(skipOn ? T.asgReqNoteSkip : T.asgReqNote) + '</p>') + '</div>' +
      '<button type="button" id="pa-x-cancel" data-act="pa-x-cancel">' + esc(T.xCancel) + '</button>' +
      (isPt ? '<button type="button" class="pa-pri" id="pa-asg-go" data-act="pto-add"' + (nR ? '' : ' disabled') + '>' + esc(T.pto.go(nR)) + '</button></div></div>'   // 확정 단추 이름은 옮기기 [추가]와 달라야 한다
        : '<button type="button" class="pa-pri" id="pa-asg-go" data-act="pa-asg-req"' + (nR ? '' : ' disabled') + '>' + esc(T.asgReq(nR)) + '</button></div></div>');
  };
  // 오른쪽 명단이 있는 채 닫으려 할 때의 확인 창([확인]=닫기, [취소]=창으로 돌아가기). 첫 커서는 [취소](DESIGN 111). kind 'pt'면 PT 담당자 문구.
  pa.addConfirmHtml = function (kind) {
    const T = pa.T;
    return '<div class="modal-box pa-dlg" role="alertdialog" aria-modal="true" aria-labelledby="pa-xc-t">' +
      '<p id="pa-xc-t" class="pa-strong">' + esc(kind === 'pt' ? T.pto.discard : T.xDiscard) + '</p>' +
      '<div class="pa-acts"><button type="button" class="pa-pri" id="pa-x-discard" data-act="pa-x-discard">' + esc(T.xOk) + '</button>' +
      '<button type="button" id="pa-x-keep" data-act="pa-x-keep">' + esc(T.xKeep) + '</button></div></div>';
  };

  // '내가 담당인 건' 카드(작업함). st: 'ok' | 'empty'(showEmpty일 때만)
  function dayOf(iso) { const m = /^(\d{4}-\d{2}-\d{2})/.exec(str(iso)); return m ? m[1] : ''; }
  pa.myCasesHtml = function (items, showEmpty) {
    const T = pa.T, list = arr(items).filter(function (x) { return x && x.bid_case_id != null; });
    if (!list.length) {
      if (!showEmpty) return '';
      return '<div class="pa-sec" role="region" aria-labelledby="dg-mc-h"><div class="pa-sec-h"><span class="pa-n"></span><span id="dg-mc-h">' + esc(T.mcTitle) + '</span><span class="pa-sum">0건</span></div>' +
        '<div class="pa-sec-b"><table class="pa-tbl"><caption class="sr-only">' + esc(T.mcTitle) + '</caption><thead><tr><th scope="col">' + esc(T.cols.inst) + '</th><th scope="col">' + esc(T.cols.role) + '</th><th scope="col">' + esc(T.cols.state) + '</th><th scope="col">' + esc(T.cols.at) + '</th><th scope="col" class="pa-act-c"><span class="sr-only">동작</span></th></tr></thead>' +
        '<tbody>' + tblEmpty.rowHtml(5, { text: T.mcEmpty }) + '</tbody></table></div></div>';
    }
    return '<div class="pa-sec" role="region" aria-labelledby="dg-mc-h"><div class="pa-sec-h"><span class="pa-n"></span><span id="dg-mc-h">' + esc(T.mcTitle) + '</span><span class="pa-sum">' + list.length + '건</span></div>' +
      '<div class="pa-sec-b"><table class="pa-tbl"><caption class="sr-only">' + esc(T.mcTitle) + '</caption><thead><tr><th scope="col">' + esc(T.cols.inst) + '</th><th scope="col">' + esc(T.cols.role) + '</th><th scope="col">' + esc(T.cols.state) + '</th><th scope="col">' + esc(T.cols.at) + '</th><th scope="col" class="pa-act-c"><span class="sr-only">동작</span></th></tr></thead><tbody>' +
      list.map(function (x) {
        return '<tr><td>' + esc(x.institution_name) + '</td><td>' + esc(pa.KIND[str(x.kind_cd)] || str(x.kind_cd)) + '</td><td>' + esc(x.state_name) + '</td><td>' + esc(dayOf(x.assigned_at)) + '</td><td class="pa-act-c">' +
          '<button type="button" class="pa-pri" data-act="pa-go-case" data-bid="' + esc(str(x.bid_case_id)) + '" aria-label="' + esc(str(x.institution_name) + ' ' + T.mcGo) + '">' + esc(T.mcGo) + '</button></td></tr>';
      }).join('') + '</tbody></table><p class="pa-note" id="dg-mc-msg" role="status"></p></div></div>';
  };

  // ── DOM 배선(브라우저 전용) ──────────────────────────────────────
  // env = { S(), req, ui, doc, repaint(), reload(id), flash(text), err(text) } — prep.js가 준다.
  pa.ctl = function (env) {
    const c = {};
    function S() { return env.S(); }
    function st() {
      const s = S();
      if (!s.pa) s.pa = { assign: null, sel: [], skip: false, relAsk: '', busy: false, err: '', dlg: null };
      return s.pa;
    }
    function code(e) { const d = e && e.detail; return d && typeof d === 'object' ? str(d.code) : ''; }
    function msg(e) { return pa.errText(code(e), e && e.status); }
    function el(id) { return env.doc.getElementById(id); }
    function uiOf(btn) { return env.ui(pa.UI.screen, btn); }

    c.load = function (id) {
      return env.req('GET', pa.accessUrl(id), undefined, env.ui('prep_detail', 'open')).then(pa.parseAccess).catch(function () { return null; });
    };
    function loadAssign(id) {
      const s = S(), p = st();
      p.assign = { id: id, state: 'loading', d: null };
      env.repaint();
      env.req('GET', pa.listUrl(id), undefined, uiOf(pa.UI.list)).then(function (j) {
        if (S() !== s || s.pa !== p || s.selected !== id) return;
        const d = pa.parseAssignees(j);
        p.assign = { id: id, state: d ? 'ok' : 'err', d: d };
        if (d && p.add && p.add.kind !== 'pt') {   // (PT 담당자 창은 자기 명단을 쓴다) 열려 있는 담당자 추가 창: 더는 고를 수 없게 된 사람(결재 대기·배정됨)은 명단·체크에서 뺀다
          const ok = {};
          pa.candidateRows(d).forEach(function (r) { if (!r.off) ok[r.c.emp_no] = true; });
          const keep = function (x) { return ok[x]; };
          p.add.d = d; p.add.right = p.add.right.filter(keep); p.add.rsel = p.add.rsel.filter(keep); p.add.lsel = p.add.lsel.filter(keep);
          syncAdd();
        }
        env.repaint();
      }).catch(function () {
        if (S() !== s || s.pa !== p || s.selected !== id) return;
        p.assign = { id: id, state: 'err', d: null };
        env.repaint();
      });
    }
    // 상세를 받은 뒤: 배정 상자가 켜져 있으면 현황을 받는다(같은 건을 이미 받았으면 다시 받지 않는다)
    c.afterDetail = function (id, acc) {
      const p = st();
      if (!acc || !acc.assign || !acc.assign.enabled) { p.assign = null; return; }
      if (p.assign && p.assign.id === id && p.assign.state === 'ok') return;
      loadAssign(id);
    };

    // ── 열람 요청 창(#pp-modal을 [다음] 창과 같은 방식으로 쓴다: S.nextAsk·S.askKind='pa') ──
    function openView(t) {
      const s = S(), p = st(), acc = s.detail && s.detail.access, phase = t.getAttribute('data-ph') || '', cd = t.getAttribute('data-sec') || '';
      if (!acc || !cd || s.nextAsk || s.modal || s.nb) return;
      const vr = acc.view[pa.PHASE_SEC[phase]] || {};
      const pt = root.preptask, v = (s.detail && s.detail.view) || {};
      p.dlg = { cd: cd, phase: phase, opener: env.doc.activeElement, skip: vr.skip === true };
      s.nextAsk = true; s.nextBusy = false; s.nextSeq = 0; s.askKind = 'pa';
      const box = el('pp-modal');
      box.innerHTML = pa.viewDialogHtml({ inst: str(v.institution_name), secName: pt ? pt.phaseLabel(phase) : '', approver: vr.approver_name, skip: vr.skip === true });
      box.style.display = '';
      const f = el('pa-reason'); if (f) f.focus();
    }
    function hideDlg() {
      const s = S();
      s.nextAsk = false; s.nextBusy = false; s.askKind = '';
      const box = el('pp-modal'); box.style.display = 'none'; box.innerHTML = '';
    }
    function refocusOpener() {
      const p = st(), o = p.dlg && p.dlg.opener;
      p.dlg = null;
      const t = o && env.doc.body.contains(o) ? o : (el('pa-veil-t') || el('pp-case-title'));
      if (t && t.focus) t.focus();
    }
    c.dlgClosed = refocusOpener;   // Esc·바깥 클릭으로 닫힐 때(prep.closeNextAsk)
    function submitView() {
      const s = S(), p = st(), dl = p.dlg;
      if (!dl || s.nextBusy || !s.selected) return;
      const id = s.selected, skipEl = el('pa-dlg-skip'), skip = dl.skip && !!skipEl && skipEl.checked;
      const body = pa.viewBody(dl.cd, (el('pa-reason') || {}).value, skip);
      const go = el('pa-dlg-go'), er = el('pa-dlg-err');
      s.nextBusy = true;
      if (go) { go.setAttribute('aria-disabled', 'true'); go.textContent = pa.T.submitBusy; }
      if (er) er.textContent = '';
      env.req('POST', pa.viewUrl(id), body, uiOf(pa.UI.view)).then(function (res) {
        if (S() !== s) return;
        hideDlg(); st().dlg = null;
        env.flash(skip || (res && str(res.mode) === 'AUTO') ? pa.T.okViewAuto : pa.T.okViewReq);
        s.focusTitle = true;
        env.reload(id);
      }).catch(function (e) {
        if (S() !== s) return;
        s.nextBusy = false;
        const g = el('pa-dlg-go'); if (g) { g.removeAttribute('aria-disabled'); g.textContent = pa.T.submit; }
        const x = el('pa-dlg-err'); if (x) x.textContent = msg(e);
      });
    }

    function withdraw(reqId, done) {
      const p = st();
      if (!reqId || p.busy) return;
      const s = S();
      p.busy = true;
      env.req('POST', '/approval-requests/' + enc(reqId) + '/cancel', {}, env.ui('prep_detail', 'withdraw')).then(function () {
        if (S() !== s) return;
        p.busy = false; env.flash(pa.T.okCancel); done(null);
      }).catch(function (e) {
        if (S() !== s) return;
        p.busy = false; done(msg(e));
      });
    }

    // ── 담당자 추가 창(12-11): #pp-modal을 열람 요청 창과 같은 방식으로 쓴다(S.nextAsk·S.askKind='pa', p.dlg.kind='add') ──
    function addOf() { const p = st(); return p.dlg && p.dlg.kind === 'add' && p.add ? p.add : null; }
    function dOf() { const p = st(); if (p.add && p.add.kind === 'pt') return p.add.d || null; return (p.assign && p.assign.d) || (p.add && p.add.d) || null; }   // 목록을 다시 받는 사이에도 창이 멈추지 않게 열 때의 사본을 쓴다
    function toggleIn(list, emp, on) { const i = list.indexOf(emp); if (on && i < 0) list.push(emp); else if (!on && i >= 0) list.splice(i, 1); }
    function syncAddBtns() {   // 단추·건수·오류만 맞춘다(목록·검색 칸을 다시 그리지 않아 포커스가 유지된다)
      const p = st(), a = addOf(), d = dOf();
      if (!a || !d || a.confirm) return;
      const busy = p.busy === true, nl = pa.pickedLeft(d, a).length, nr = arr(a.rsel).length;
      const add = el('pa-x-add'), rm = el('pa-x-rm'), go = el('pa-asg-go'), er = el('pa-x-err');
      if (add) { add.disabled = busy || nl === 0; add.classList.toggle('is-on', !add.disabled); }
      if (rm) { rm.disabled = busy || nr === 0; rm.classList.toggle('is-on', !rm.disabled); }
      if (go) { go.disabled = busy || a.right.length === 0; go.textContent = busy ? pa.T.submitBusy : (a.kind === 'pt' ? pa.T.pto.go(a.right.length) : pa.T.asgReq(a.right.length)); }
      if (er) er.textContent = a.err || '';
    }
    function syncAdd() {   // 두 목록만 다시 그린다(부서·이름 칸은 그대로)
      const a = addOf(), d = dOf();
      if (!a || !d || a.confirm || !el('pa-xl') || !el('pa-xr')) return;
      el('pa-xl').innerHTML = pa.leftColHtml(d, a);
      el('pa-xr').innerHTML = pa.rightColHtml(d, a);
      syncAddBtns();
    }
    function openAdd() {
      const s = S(), p = st(), d = p.assign && p.assign.d;
      const wv = pa.watchGoalViewer(s.detail && s.detail.view);   // 관심 건: 사람을 고르는 창 대신 '목표 기관 결재 먼저' 팝업(NEXT 179) — 이름을 다 고른 뒤 막히지 않게
      if (wv) { if (!p.busy && !s.nextAsk && !s.modal && !s.nb && typeof env.watchGoal === 'function') env.watchGoal(wv); return; }
      if (!d || !d.can_request || p.busy || s.nextAsk || s.modal || s.nb) return;
      if (!pa.candidateRows(d).some(function (r) { return !r.off; })) return;
      p.err = ''; p.add = pa.newAdd(); p.add.d = d; p.dlg = { kind: 'add', opener: env.doc.activeElement };
      s.nextAsk = true; s.nextBusy = false; s.nextSeq = 0; s.askKind = 'pa';
      const box = el('pp-modal');
      box.innerHTML = pa.addDialogHtml(d, p.add); box.style.display = '';
      syncAddBtns();
      const f = el('pa-x-q'); if (f && f.focus) f.focus();
    }
    function moveAdd(toRight) {
      const p = st(), a = addOf(), d = dOf();
      if (!a || !d || p.busy || a.confirm) return;
      if (toRight) pa.moveRight(d, a); else pa.moveLeft(a);
      syncAdd();
      const b = el(toRight ? 'pa-x-add' : 'pa-x-rm');
      if (b && b.disabled) { const f = el('pa-x-q'); if (f && f.focus) f.focus(); }   // 방금 누른 단추가 꺼져도 포커스가 사라지지 않게
    }
    function showConfirm() {
      const a = addOf(); if (!a) return;
      a.confirm = true; el('pp-modal').innerHTML = pa.addConfirmHtml(a.kind);
      const k = el('pa-x-keep'); if (k && k.focus) k.focus();
    }
    function backToAdd() {
      const a = addOf(), d = dOf(); if (!a || !d || !a.confirm) return;
      a.confirm = false; el('pp-modal').innerHTML = pa.addDialogHtml(d, a); syncAddBtns();
      const b = el('pa-x-cancel'); if (b && b.focus) b.focus();
    }
    function closeAdd() { st().add = null; hideDlg(); refocusOpener(); }
    function cancelAdd() { const a = addOf(); if (!a || S().nextBusy) return; if (pa.cancelAction(a) === 'confirm') showConfirm(); else closeAdd(); }
    function discardAdd() { if (addOf() && !S().nextBusy) closeAdd(); }
    // Esc·바깥 클릭(prep.closeNextAsk가 먼저 부른다): true면 창을 닫지 않고 여기서 처리했다(확인 창 띄우기 / 확인 창에서 돌아가기)
    c.beforeClose = function () {
      const a = addOf(); if (!a) return false;
      if (a.confirm) { backToAdd(); return true; }
      if (pa.cancelAction(a) === 'confirm') { showConfirm(); return true; }
      st().add = null;
      return false;
    };

    function submitAssign() {
      const s = S(), p = st(), a = addOf(), d = dOf(), id = s.selected;
      if (!a || !d || p.busy || !id || a.confirm || !a.right.length) return;
      const emps = a.right.slice(), by = {}, modes = [];
      d.candidates.forEach(function (x) { by[x.emp_no] = x; });
      p.busy = true; s.nextBusy = true; a.err = ''; p.err = '';
      const skip = a.skip && d.skip;
      syncAddBtns();
      (function next(k) {
        if (k >= emps.length) { finish(''); return; }
        env.req('POST', pa.assignUrl(id), pa.assignBody(emps[k], '', skip), uiOf(pa.UI.assign)).then(function (res) {
          if (S() !== s) return;
          modes.push(str(res && res.mode));
          a.right = a.right.filter(function (x) { return x !== emps[k]; }); a.rsel = a.rsel.filter(function (x) { return x !== emps[k]; });
          next(k + 1);
        }).catch(function (e) {
          if (S() !== s) return;
          if (e && e.status === 409 && code(e) === 'WATCH_GOAL_REQUIRED' && typeof env.watchGoal === 'function') {   // 화면 자료가 낡았다 — 보낼 수 없는 내용이라 확인 없이 고르는 창을 닫고 팝업(NEXT 179)
            p.busy = false; s.nextBusy = false; p.add = null; hideDlg(); p.dlg = null;
            if (!env.watchGoal(e)) { p.err = msg(e); env.repaint(); }
            return;
          }
          finish((by[emps[k]] ? by[emps[k]].name : '') + ': ' + msg(e));   // 실패한 사람부터는 오른쪽 명단에 그대로 남긴다
        });
      })(0);
      function finish(errText) {
        p.busy = false; s.nextBusy = false;
        if (modes.length) {
          const now = modes.every(function (m) { return m === 'AUTO' || m === 'DIRECT'; });
          env.flash(now ? pa.T.okAsgNow(modes.length) : pa.T.okAsgReq(modes.length));
        }
        if (errText) { a.err = errText; syncAdd(); loadAssign(id); return; }   // 창은 열어 둔 채 서버 문구를 보인다
        p.add = null; hideDlg(); p.dlg = null;
        s.refocus = '#pa-assign';
        loadAssign(id);
      }
    }
    function release(emp) {
      const s = S(), p = st(), id = s.selected;
      if (!id || p.busy) return;
      p.busy = true; p.err = ''; p.relAsk = '';
      env.req('DELETE', pa.releaseUrl(id, emp), undefined, uiOf(pa.UI.release)).then(function () {
        if (S() !== s) return;
        p.busy = false; env.flash(pa.T.okRelease); loadAssign(id);
      }).catch(function (e) {
        if (S() !== s) return;
        p.busy = false; p.err = msg(e); loadAssign(id);
      });
    }

    // ── PT 담당자(12-20, design-reviewer 2026-12-20_2137 ①④): 기관 상세 4단계 구획의 [+ 담당자 추가]·[빼기] ──
    // 상태 S.pto = { bid, busy, err, st } 는 구획(preptask.p4PtOwnersHtml)이 그린다 — 상세를 다시 읽어 다시 그려도 문장이 남는다. 성공 문장은 8초 뒤 접는다.
    // 이름·소속은 모두 esc()를 지난 마크업으로만 들어간다(textContent 아닌 innerHTML 경로 없음). 서버 오류 글은 쓰지 않고 고정 문구만.
    let ptoTimer = 0;
    function ptoK() { return root.preptask && root.preptask.T ? root.preptask.T.p4 : null; }
    function ptoState(id) { const s = S(); if (!s.pto || s.pto.bid !== id) s.pto = { bid: id, busy: false, err: '', st: '' }; return s.pto; }
    function ptoSay(id, text, isErr) {   // 상태 줄·오류 줄만 고친다(구획을 다시 그리지 않아 커서가 그대로)
      const o = ptoState(id), s = S();
      o.st = isErr ? '' : text; o.err = isErr ? text : '';
      const a = el('pto-st'), b = el('pto-err');
      if (a) a.textContent = o.st; if (b) b.textContent = o.err;
      if (ptoTimer) { clearTimeout(ptoTimer); ptoTimer = 0; }
      if (!isErr && text) {
        ptoTimer = setTimeout(function () {
          ptoTimer = 0;
          if (S() !== s || s.pto !== o || o.st !== text) return;
          o.st = ''; const x = el('pto-st'); if (x) x.textContent = '';
        }, 8000);
      }
    }
    function ptoFree(t) { if (t && t.removeAttribute) { t.removeAttribute('aria-busy'); t.removeAttribute('aria-disabled'); } }
    function ptoOpen(t) {
      const s = S(), p = st(), id = s.selected, K = ptoK();
      if (!id || !K || !root.preptask.ptoErr) return;
      if (t && t.getAttribute('aria-disabled') === 'true' && t.getAttribute('aria-busy') !== 'true') { ptoSay(id, K.ptoFull, true); return; }   // 10명이 찼다 — 눌렀을 때만 이유를 말한다
      if (p.busy || s.nextAsk || s.modal || s.nb) return;
      p.busy = true; ptoSay(id, '', true);
      if (t) { t.setAttribute('aria-busy', 'true'); t.setAttribute('aria-disabled', 'true'); }
      env.req('GET', pa.ptOwnersUrl(id), undefined, env.ui(pa.UI.screen, pa.PTO_UI.open)).then(function (j) {
        if (S() !== s || s.selected !== id) return;
        p.busy = false; ptoFree(t);
        const d = pa.parsePtOwners(j);
        if (!d) { ptoSay(id, K.ptoErr.openFail, true); return; }
        if (s.nextAsk || s.modal || s.nb) return;
        p.err = ''; p.add = pa.newAdd('pt'); p.add.d = d; p.dlg = { kind: 'add', opener: env.doc.activeElement };
        s.nextAsk = true; s.nextBusy = false; s.nextSeq = 0; s.askKind = 'pa';
        const box = el('pp-modal');
        box.innerHTML = pa.addDialogHtml(d, p.add); box.style.display = '';
        syncAddBtns();
        const f = el('pa-x-q'); if (f && f.focus) f.focus();
      }).catch(function (e) {
        if (S() !== s || s.selected !== id) return;
        p.busy = false; ptoFree(t);
        ptoSay(id, root.preptask.ptoErr(e && e.status, code(e), 'open').text, true);
      });
    }
    function ptoRefetch(a, id, s) {   // BAD_TARGET: 명단을 새로 받아 더는 고를 수 없는 사람을 오른쪽에서 뺀다
      env.req('GET', pa.ptOwnersUrl(id), undefined, env.ui(pa.UI.screen, pa.PTO_UI.open)).then(function (j) {
        if (S() !== s || s.selected !== id || addOf() !== a) return;
        const d = pa.parsePtOwners(j); if (!d) return;
        const ok = {}; pa.candidateRows(d).forEach(function (r) { ok[r.c.emp_no] = true; });
        const keep = function (x) { return ok[x]; };
        a.d = d; a.right = a.right.filter(keep); a.rsel = a.rsel.filter(keep); a.lsel = a.lsel.filter(keep);
        syncAdd();
      }).catch(function () { /* 창 오류 줄에 이미 안내가 있다 */ });
    }
    function ptoSubmit() {
      const s = S(), p = st(), a = addOf(), d = dOf(), id = s.selected, K = ptoK();
      if (!a || a.kind !== 'pt' || !d || !K || p.busy || !id || a.confirm || !a.right.length) return;
      const emps = a.right.slice();
      const po = ptoState(id);
      p.busy = true; po.busy = true; s.nextBusy = true; a.err = '';
      syncAddBtns();
      env.req('POST', pa.ptOwnersUrl(id), pa.ptAddBody(emps), env.ui(pa.UI.screen, pa.PTO_UI.add)).then(function (res) {
        po.busy = false;
        if (S() !== s || s.selected !== id) return;
        p.busy = false; s.nextBusy = false; p.add = null; hideDlg(); p.dlg = null;
        const n = Number(res && res.added);
        s.refocus = '[data-act="pto-open"]';
        ptoSay(id, n > 0 ? K.ptoAdded(n) : K.ptoSame, false);
        env.reload(id);
      }).catch(function (e) {
        po.busy = false;
        if (S() !== s || s.selected !== id) return;
        p.busy = false; s.nextBusy = false;
        const r = root.preptask.ptoErr(e && e.status, code(e), 'add');
        if (r.to === 'dlg' && addOf() === a) { a.err = r.text; syncAdd(); if (r.refetch) ptoRefetch(a, id, s); return; }
        p.add = null; hideDlg(); p.dlg = null;
        s.refocus = '[data-act="pto-open"]';
        ptoSay(id, r.text, !r.note);
        if (r.reload) env.reload(id);
      });
    }
    function ptoDel(t) {
      const s = S(), p = st(), id = s.selected, K = ptoK(), emp = t.getAttribute('data-emp') || '';
      if (!id || !K || !emp || p.busy || t.getAttribute('aria-disabled') === 'true') return;
      const list = arr(s.detail && s.detail.view && s.detail.view.pt_owners).filter(function (x) { return x && x.emp_no; });
      let i = -1; list.forEach(function (x, k) { if (str(x.emp_no) === emp) i = k; });
      const name = (i >= 0 ? str(list[i].name) : '') || K.ptoNoName;
      const nx = i >= 0 && list[i + 1] ? str(list[i + 1].emp_no) : '';
      const after = /^[0-9A-Za-z]{1,7}$/.test(nx) ? '[data-act="pto-del"][data-emp="' + nx + '"]' : '[data-act="pto-open"]';   // 빼면 다음 줄의 [빼기]로, 없으면 [+ 담당자 추가]로
      const po = ptoState(id);
      p.busy = true; po.busy = true; ptoSay(id, '', true);
      t.setAttribute('aria-busy', 'true'); t.setAttribute('aria-disabled', 'true');
      env.req('POST', pa.ptOwnersRemoveUrl(id), pa.ptDelBody(emp), env.ui(pa.UI.screen, pa.PTO_UI.del)).then(function () {
        po.busy = false;
        if (S() !== s || s.selected !== id) return;
        p.busy = false; s.refocus = after;
        ptoSay(id, K.ptoRemoved(name), false);
        env.reload(id);
      }).catch(function (e) {
        po.busy = false;
        if (S() !== s || s.selected !== id) return;
        p.busy = false; ptoFree(t);
        const r = root.preptask.ptoErr(e && e.status, code(e), 'del');
        if (r.reload) s.refocus = r.note ? after : '[data-act="pto-open"]';
        ptoSay(id, r.text, !r.note);
        if (r.reload) env.reload(id);
      });
    }
    c.onPtAct = function (act, t) {
      switch (act) {
        case 'pto-open': ptoOpen(t); return;
        case 'pto-add': if (t.getAttribute('aria-disabled') !== 'true' && !t.disabled) ptoSubmit(); return;
        case 'pto-del': ptoDel(t); return;
        default: return;
      }
    };

    c.onAct = function (act, t) {
      const s = S(), p = st(), id = s.selected;
      switch (act) {
        case 'pa-view': openView(t); return;
        case 'pa-view-cancel':
          withdraw(t.getAttribute('data-req'), function (er) { if (er) env.err(er); s.focusTitle = true; env.reload(id); });
          return;
        case 'pa-dlg-close': if (!s.nextBusy) { hideDlg(); refocusOpener(); } return;
        case 'pa-dlg-go': if (t.getAttribute('aria-disabled') !== 'true') submitView(); return;
        case 'pa-asg-retry': if (id) loadAssign(id); return;
        case 'pa-asg-cancel':
          withdraw(t.getAttribute('data-req'), function (er) { p.err = er || ''; if (id) loadAssign(id); });
          return;
        case 'pa-asg-rel': {
          const emp = t.getAttribute('data-emp') || '';
          if (p.relAsk === emp) { release(emp); return; }
          p.relAsk = emp; p.err = ''; s.refocus = '[data-act="pa-asg-rel"][data-emp="' + emp + '"]'; env.repaint();
          return;
        }
        case 'pa-asg-rel-no': { const emp = t.getAttribute('data-emp') || ''; p.relAsk = ''; s.refocus = '[data-act="pa-asg-rel"][data-emp="' + emp + '"]'; env.repaint(); return; }
        case 'pa-asg-req': if (!t.disabled) submitAssign(); return;
        case 'pa-add-open': openAdd(); return;
        case 'pa-x-add': moveAdd(true); return;
        case 'pa-x-rm': moveAdd(false); return;
        case 'pa-x-cancel': cancelAdd(); return;
        case 'pa-x-discard': discardAdd(); return;
        case 'pa-x-keep': backToAdd(); return;
        default: return;
      }
    };
    // 체크칸·부서 고르기 — 목록을 통째로 다시 그리지 않고 단추 상태만 맞춘다(모두 선택·부서 바꾸기만 목록을 다시 그린다)
    c.onChange = function (act, t) {
      const a = addOf(), d = dOf();
      if (act === 'pa-skip') {
        if (a) a.skip = !!t.checked;
        const n = el('pa-asg-note'); if (n && d) n.textContent = a && a.skip && d.skip ? pa.T.asgReqNoteSkip : pa.T.asgReqNote;
        return;
      }
      if (!a || !d || a.confirm) return;
      const emp = t.getAttribute ? (t.getAttribute('data-emp') || '') : '';
      switch (act) {
        case 'pa-x-lpick': toggleIn(a.lsel, emp, !!t.checked); a.err = ''; syncAddBtns(); return;
        case 'pa-x-rpick': toggleIn(a.rsel, emp, !!t.checked); syncAddBtns(); return;
        case 'pa-x-lall': {
          a.lsel = t.checked ? pa.leftRows(d, a).filter(function (r) { return !r.off; }).map(function (r) { return r.c.emp_no; }) : [];
          syncAdd(); const f = el('pa-xl-all'); if (f && f.focus) f.focus(); return;
        }
        case 'pa-x-rall': {
          a.rsel = t.checked ? a.right.slice() : [];
          syncAdd(); const f = el('pa-xr-all'); if (f && f.focus) f.focus(); return;
        }
        case 'pa-x-dept': a.dept = str(t.value); a.lsel = []; syncAdd(); return;   // 부서·이름을 바꾸면 왼쪽 체크만 비운다(오른쪽 명단은 그대로)
        default: return;
      }
    };
    c.onInput = function (act, t) {
      const a = addOf();
      if (act !== 'pa-x-q' || !a || a.confirm) return;
      a.q = str(t.value); a.lsel = [];
      syncAdd();
    };
    return c;
  };

  // 작업함 '내가 담당인 건' 카드. host = 카드를 둘 자리(비어 있으면 숨김), o = { showEmpty, open(bid)→bool, fetch? }
  // 응답이 없거나(404·오류·모양이 다름) 건이 없고 showEmpty가 아니면 카드를 그리지 않는다 = 지금 화면 그대로.
  pa.mountMyCases = function (host, o) {
    if (!host) return Promise.resolve();
    const opt = o || {}, f = opt.fetch || (typeof fetch === 'function' ? fetch : null);
    host.innerHTML = ''; host.hidden = true;
    if (!f) return Promise.resolve();
    host.onclick = function (e) {
      const b = e.target && e.target.closest ? e.target.closest('button[data-act="pa-go-case"]') : null;
      if (!b) return;
      const ok = typeof opt.open === 'function' ? opt.open(b.getAttribute('data-bid')) : false;
      if (!ok) { const m = host.querySelector('#dg-mc-msg'); if (m) m.textContent = pa.T.mcFail; }
    };
    return f(pa.MY_CASES_URL).then(function (r) { return r && r.ok ? r.json() : null; }).then(function (j) {
      if (!j || !Array.isArray(j.items)) return;
      const html = pa.myCasesHtml(j.items, opt.showEmpty === true);
      host.innerHTML = html; host.hidden = !html;
    }).catch(function () { host.innerHTML = ''; host.hidden = true; });
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = pa;
  else root.proposalaccess = pa;
})(typeof self !== 'undefined' ? self : this);
