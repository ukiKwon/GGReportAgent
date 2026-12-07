(function (root) {
  'use strict';
  // 제안서 담당자 가리기·구간 열람 요청·담당자 배정 상자(사용자 12-07, 시안 docs/design/2026-12-07_제안서담당자_가리기_열람요청_시안.html).
  // 서버 계약: GET /bidcases/{id}/access · GET·POST·DELETE /bidcases/{id}/proposal-assignees… · POST /bidcases/{id}/view-requests · GET /me/proposal-cases.
  // 권한 판정은 역할이 아니라 access 응답(sections·view_requests·proposal_assign)만 쓴다. access를 못 받으면(404·오류·모양이 다름) 판정하지 않고 지금 화면 그대로 둔다.
  // 위쪽(순수 함수)은 node 시험 대상, pa.ctl·pa.mountMyCases는 DOM 배선이다(prep.js·designer.js가 부른다).
  const pa = {};
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;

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
    ro: function (who) { return 'ⓘ 열람 허가됨 — 이 구간은 읽기만 할 수 있습니다.' + (who ? ' (승인: ' + who + ')' : ''); },
    vdTitle: '열람 결재 요청',
    vdBody: function (inst, sec) { return (inst ? inst + ' — ' : '') + sec + ' 구간을 읽기만 할 수 있도록 요청합니다. (구간마다 따로 요청합니다.)'; },
    vdApprover: '결재자', vdLead: '(이 건의 영업팀장)', vdReason: '요청 사유 (선택)', close: '닫기', submit: '제출', submitBusy: '제출하는 중…',
    skipLbl: '결재 건너뛰기', skipDemo: '시연용', skipView: '켜면 바로 승인된 것으로 처리됩니다. 처리자는 요청자(나)로 기록됩니다.', skipAsg: '켜면 바로 배정됩니다. 처리자는 요청자로 기록됩니다.',
    okViewReq: '열람 결재 요청을 올렸습니다. 승인되면 볼 수 있습니다.', okViewAuto: '열람이 허가되었습니다.', okCancel: '결재 요청을 취소했습니다.',
    asgTitle: '제안서 담당자 배정', asgOff: '목표 기관이 되면 지정할 수 있습니다.', asgOffTeam: '담당자 배정은 이 건을 연 영업팀에서 합니다.', asgOffOther: '지금은 지정할 수 없습니다.', asgOffSum: '사용할 수 없음', asgLoading: '배정 현황을 불러오는 중입니다…',
    asgFail: '배정 현황을 불러오지 못했습니다.', retry: '다시 시도',
    asgNote: '결재자: 대상이 속한 팀의 팀장이 승인합니다. 대상이 전산팀장이면 그 직속 상위자인 부장이 승인합니다(전산팀원은 전산팀장, 디자이너는 그 건의 영업팀장 승인).',
    asgPending: '결재 대기 중', asgCur: '현재 배정된 사람', asgAdd: '후보 추가', asgFull: function (n) { return '제안서 담당자는 한 건에 ' + n + '명까지 지정할 수 있습니다. 더 지정하려면 먼저 해제하세요.'; },
    asgNoCand: '지정할 수 있는 후보가 없습니다.', asgWaiting: '대기 중', asgNoLead: '승인할 사람 없음',
    asgReq: function (n) { return '배정 요청 (' + n + '명)'; }, asgReqNote: '요청하면 승인할 사람에게 결재가 갑니다.', asgReqNoteSkip: '바로 배정됩니다.',
    release: '해제', releaseOk: '해제 확인', releaseNo: '취소', pickMax: function (n) { return '한 건에 ' + n + '명까지 고를 수 있습니다.'; },
    okAsgReq: function (n) { return n + '명의 배정 결재 요청을 올렸습니다.'; }, okAsgNow: function (n) { return n + '명을 배정했습니다.'; }, okRelease: '배정을 해제했습니다.',
    mcTitle: '내가 담당인 건', mcEmpty: '담당으로 배정된 건이 없습니다.', mcGo: '제안서 작성으로 이동', mcFail: '제안 준비 화면을 열 수 없습니다. 메뉴 권한을 확인해 주세요.',
    asgRo: 'ⓘ 제안서 작성은 작업함에서 진행해 주세요.', asgRo2: '작업 상황 확인과 파일 공유도 작업함에서 합니다. 이 구간은 읽기만 할 수 있습니다.', asgGo: '작업함으로 이동',
    cols: { kind: '업무', org: '소속', name: '이름', lead: '승인할 사람', inst: '기관', role: '내 역할', state: '상태', at: '배정일', target: '대상', approver: '결재자' },
  };
  pa.KIND = { IT: 'IT', DS: '디자인' };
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
      candidates: arr(j.candidates).filter(function (x) { return x && x.emp_no != null; }).map(function (x) { return { emp_no: str(x.emp_no), name: str(x.name), org_label: str(x.org_label), kind_cd: str(x.kind_cd), approver_name: str(x.approver_name), resolved: x.approver_resolved !== false }; }),   // org_label: 서버 후보 응답에 아직 없음([이관: 백엔드]) — 오면 소속 칸이 채워진다
      can_request: j.can_request === true, skip: j.approval_skip_available === true, max: max > 0 ? Math.floor(max) : pa.MAX_DEFAULT,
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
  pa.roHtml = function (acc, phaseKey) {
    const vr = acc && acc.view ? acc.view[pa.PHASE_SEC[phaseKey]] : null;
    return '<p class="pa-ro" role="note">' + esc(pa.isGrantRead(acc, vr) ? pa.T.ro(vr ? vr.approver_name : '') : pa.T.roRole) + '</p>';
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
  // 읽기 전용 구간: 입력·저장·삭제 단추를 없애고 칸을 잠근다. 보기 전용 단추(이전·다음·펼침·내려받기·안내 등)는 남긴다.
  const KEEP_ACT = ['ts-prev', 'ts-next', 'ts-phase', 'go-nav', 'tip', 'doc-toggle', 'download', 'st-sec', 'toggle-void', 'sd-orig', 'sh-memo-tg', 'pd-retry'];
  pa.lockReadOnly = function (box) {
    if (!box || !box.querySelectorAll) return;
    Array.prototype.slice.call(box.querySelectorAll('button')).forEach(function (b) {
      const a = b.getAttribute('data-act') || '';
      if (KEEP_ACT.indexOf(a) >= 0 || (b.classList && b.classList.contains('ts-step'))) return;
      if (b.parentNode) b.parentNode.removeChild(b);
    });
    Array.prototype.slice.call(box.querySelectorAll('input, textarea, select')).forEach(function (x) {
      if (x.tagName === 'SELECT' || x.type === 'checkbox' || x.type === 'radio' || x.type === 'file') x.disabled = true; else x.readOnly = true;
    });
  };
  // 제안서 담당자(basis PROPOSAL_ASSIGNEE)는 열린 구간을 모두 읽기만 한다(사용자 12-07). 서버 sections가 WRITE여도 화면은 잠근다. 서버가 READ로 바꾸면 같은 결과.
  pa.lockLevel = function (acc, phaseKey) {
    const lv = pa.level(acc, phaseKey);
    return acc && acc.basis === 'PROPOSAL_ASSIGNEE' && lv && lv !== 'NONE' ? 'READ' : lv;
  };
  pa.afterPaint = function (box, acc, phaseKey) {
    if (box && acc && pa.lockLevel(acc, phaseKey) === 'READ') pa.lockReadOnly(box.querySelector('#ts-body'));
  };
  pa.GRANT_PREP = 'PROPOSAL_GRANT_PREP';
  // 허가로 연 상세(view.view_basis)는 어느 구간이든 읽기 전용 — access 응답을 못 받았을 때의 안전장치
  pa.afterPaintGrant = function (box, view) {
    if (box && view && view.view_basis === pa.GRANT_PREP) pa.lockReadOnly(box.querySelector('#ts-body'));
  };
  // 1구간(제안 사전준비) 열람 허가자는 2구간(phaseKey 'prep' = 제안서 작성) 본문을 보지 못한다 — access 응답이 없어도(null) view_basis만으로 가린다(12-07 qa P2-5).
  pa.grantVeil = function (view, phaseKey) {
    return !!view && view.view_basis === pa.GRANT_PREP && phaseKey === 'prep';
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
  pa.assignBoxHtml = function (acc, st, extra) {
    const T = pa.T, a = acc && acc.assign;
    const ex = extra ? String(extra) : '';
    if (!a) return '';
    const head = function (sum) { return '<div class="pa-sec-h"><span class="pa-n">1</span><span>' + esc(T.asgTitle) + '</span><span class="pa-sum">' + sum + '</span></div>'; };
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
    let b = '';   // 결재자 안내(asgNote)는 시안대로 후보 표 아래·[배정 요청] 위(12-07 qa)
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
        const rows = pa.candidateRows(d);
        const sel = arr(p.sel);
        const cnt = rows.filter(function (r) { return !r.off && sel.indexOf(r.c.emp_no) >= 0; }).length;
        b += '<p class="pa-sub">' + esc(T.asgAdd) + '</p>';   // 상자 머리와 같은 '제안서 담당자 배정'을 소제목으로 또 쓰지 않는다
        if (!rows.length) b += '<p class="pa-note">' + esc(T.asgNoCand) + '</p>';
        else {
          b += '<table class="pa-tbl" id="pa-cand"><caption class="sr-only">' + esc(T.asgAdd) + '</caption><thead><tr><th class="pa-chk-c"><span class="sr-only">선택</span></th><th>' + esc(T.cols.org) + '</th><th>' + esc(T.cols.name) + '</th><th>' + esc(T.cols.kind) + '</th><th>' + esc(T.cols.lead) + '</th></tr></thead><tbody>' +
            rows.map(function (r) {
              const c = r.c, off = !!r.off;
              return '<tr' + (off ? ' class="is-off"' : '') + '><td class="pa-chk-c"><input type="checkbox" data-act="pa-asg-pick" data-emp="' + esc(c.emp_no) + '" aria-label="' + esc(c.name + ' 선택') + '"' + (off ? ' disabled' : '') + (!off && sel.indexOf(c.emp_no) >= 0 ? ' checked' : '') + '></td>' +
                '<td>' + (c.org_label ? esc(c.org_label) : '—') + '</td><td>' + esc(c.name) + '</td><td>' + kindChip(c.kind_cd) + '</td><td>' + (r.off === 'wait' ? '<span class="pa-gray">' + esc(T.asgWaiting) + '</span>' : (r.off === 'nolead' ? '<span class="pa-gray">' + esc(T.asgNoLead) + '</span>' : esc(c.approver_name))) + '</td></tr>';
            }).join('') + '</tbody></table>' +
            '<p class="pa-note">' + esc(T.asgNote) + '</p>';
          if (d.skip) {
            b += '<label class="pa-skip"><input type="checkbox" data-act="pa-skip"' + (p.skip ? ' checked' : '') + '><span><b>' + esc(T.skipLbl) + '</b><span class="pa-demo">' + esc(T.skipDemo) + '</span><small>' + esc(T.skipAsg) + '</small></span></label>';
          }
          b += '<div class="pa-row"><button type="button" class="pa-pri" id="pa-asg-go" data-act="pa-asg-req"' + (cnt === 0 || p.busy ? ' disabled' : '') + '>' + esc(T.asgReq(cnt)) + '</button>' +
            '<span class="pa-note" id="pa-asg-note">' + esc(p.skip && d.skip ? T.asgReqNoteSkip : T.asgReqNote) + '</span></div>';
        }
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

  // '내가 담당인 건' 카드(작업함). st: 'ok' | 'empty'(showEmpty일 때만)
  function dayOf(iso) { const m = /^(\d{4}-\d{2}-\d{2})/.exec(str(iso)); return m ? m[1] : ''; }
  pa.myCasesHtml = function (items, showEmpty) {
    const T = pa.T, list = arr(items).filter(function (x) { return x && x.bid_case_id != null; });
    if (!list.length) {
      return showEmpty ? '<div class="pa-sec"><div class="pa-sec-h"><span class="pa-n"></span><span id="dg-mc-h">' + esc(T.mcTitle) + '</span><span class="pa-sum">0건</span></div><div class="pa-sec-b"><p class="pa-note">' + esc(T.mcEmpty) + '</p></div></div>' : '';
    }
    return '<div class="pa-sec" role="region" aria-labelledby="dg-mc-h"><div class="pa-sec-h"><span class="pa-n"></span><span id="dg-mc-h">' + esc(T.mcTitle) + '</span><span class="pa-sum">' + list.length + '건</span></div>' +
      '<div class="pa-sec-b"><table class="pa-tbl"><caption class="sr-only">' + esc(T.mcTitle) + '</caption><thead><tr><th>' + esc(T.cols.inst) + '</th><th>' + esc(T.cols.role) + '</th><th>' + esc(T.cols.state) + '</th><th>' + esc(T.cols.at) + '</th><th class="pa-act-c"><span class="sr-only">동작</span></th></tr></thead><tbody>' +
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
        if (d) { const ok = {}; pa.candidateRows(d).forEach(function (r) { if (!r.off) ok[r.c.emp_no] = true; }); p.sel = arr(p.sel).filter(function (x) { return ok[x]; }); }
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

    function submitAssign() {
      const s = S(), p = st(), d = p.assign && p.assign.d, id = s.selected;
      if (!d || p.busy || !id) return;
      const rows = pa.candidateRows(d).filter(function (r) { return !r.off && p.sel.indexOf(r.c.emp_no) >= 0; });
      if (!rows.length) return;
      p.busy = true; p.err = '';
      const skip = p.skip && d.skip, modes = [];
      env.repaint();
      (function next(k) {
        if (k >= rows.length) { finish(); return; }
        env.req('POST', pa.assignUrl(id), pa.assignBody(rows[k].c.emp_no, '', skip), uiOf(pa.UI.assign)).then(function (res) {
          if (S() !== s) return;
          modes.push(str(res && res.mode));
          p.sel = p.sel.filter(function (x) { return x !== rows[k].c.emp_no; });
          next(k + 1);
        }).catch(function (e) {
          if (S() !== s) return;
          p.err = rows[k].c.name + ': ' + msg(e);
          finish();
        });
      })(0);
      function finish() {
        p.busy = false;
        if (modes.length) {
          const now = modes.every(function (m) { return m === 'AUTO' || m === 'DIRECT'; });
          env.flash(now ? pa.T.okAsgNow(modes.length) : pa.T.okAsgReq(modes.length));
        }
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
        default: return;
      }
    };
    // 체크칸(후보 고르기·건너뛰기) — 상자를 다시 그리지 않고 단추 글자만 맞춘다
    c.onChange = function (act, t) {
      const p = st(), d = p.assign && p.assign.d;
      if (act === 'pa-skip') {
        p.skip = !!t.checked;
        const n = el('pa-asg-note'); if (n && d) n.textContent = p.skip && d.skip ? pa.T.asgReqNoteSkip : pa.T.asgReqNote;
        return;
      }
      if (act !== 'pa-asg-pick' || !d) return;
      const emp = t.getAttribute('data-emp') || '', at = p.sel.indexOf(emp);
      if (t.checked && at < 0) {
        if (d.assignees.length + p.sel.length >= d.max) { t.checked = false; p.err = pa.T.pickMax(d.max); const er = el('pa-asg-err'); if (er) er.textContent = p.err; return; }
        p.sel.push(emp);
      } else if (!t.checked && at >= 0) p.sel.splice(at, 1);
      p.err = ''; const er2 = el('pa-asg-err'); if (er2) er2.textContent = '';
      const go = el('pa-asg-go');
      if (go) {
        const cnt = pa.candidateRows(d).filter(function (r) { return !r.off && p.sel.indexOf(r.c.emp_no) >= 0; }).length;
        go.textContent = pa.T.asgReq(cnt); go.disabled = cnt === 0 || p.busy;
      }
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
