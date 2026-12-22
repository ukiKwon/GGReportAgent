(function (root) {
  'use strict';
  // 영업 추진 준비 › 제안 준비 현황 › 기관 상세의 '구간·단계' 틀(NEXT 113 2단계, 사용자 11-25).
  // 기관을 누르면 화면은 하나다 — 옛 '사전준비 상세'(담당자 지정·준비 과제·승인)와 '23단계 틀'을 합쳤다.
  //   구간 3개(제안 사전준비 → 제안서 작성 → 협약 및 사후 관리) 안에 단계가 순서대로 놓이고, 단계 본문에서 그 단계의 일을 바로 한다.
  //   · 담당자 지정·준비 과제·승인·작성 시작 = prep.js의 조각(endHtml·taskItemHtml)을 그 단계 본문에 그대로 싣는다(동작은 prep.js가 처리).
  //   · 손으로 체크하는 칸 = 본문의 상태 단추(data-act="mark") — 제안 준비 현황 표와 같은 주소로 저장한다(prep.js onMark).
  // 이 파일은 순수 함수만 둔다(node 시험 대상). 상태·요청·이벤트는 prep.js가 가진다(paintCase가 caseHtml을 부른다).
  const pt = {};
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const pb = isNode ? require('./prepboard.js') : root.prepboard;
  const prep = isNode ? require('./prep.js') : root.prep;
  const te = isNode ? require('./tblempty.js') : root.tblEmpty;
  const timeSel = isNode ? require('./timesel.js') : root.timeSel;   // 시작 시각은 24시 시·분 select(type=time 은 오전/오후로 보일 수 있다, 사용자 12-14)
  const errtext = isNode ? require('./errtext.js') : root.errtext;
  const pxa = isNode ? require('./proposalaccess.js') : root.proposalaccess;   // 제안서 담당자 가리기·열람 요청(12-07) — 없거나 m.access가 없으면 지금 화면 그대로
  const guide = isNode ? require('./guide.js') : root.guide;   // 완료 조건 [내용 보기] 팝업(NEXT 176 2차)
  const skel = isNode ? require('./skel.js') : root.skel;   // 상세 로딩 스켈레톤(12-16)

  function esc(s) { return logic.esc(s == null ? '' : s); }
  function str(v) { return v == null ? '' : String(v); }
  // 주제 조사: 받침이 있으면 '은', 없으면 '는'(dlg.withObj의 을/를과 같은 방식)
  function scriptEunNeun(w) {
    const s = String(w == null ? '' : w);
    const c = s.charCodeAt(s.length - 1) - 0xAC00;
    return c >= 0 && c < 11172 && c % 28 ? '은' : '는';
  }

  // ── 구간·단계 정본 ───────────────────────────────────────────────
  // 구간 이름은 "제안 사전준비 · 제안서 작성 · 협약 및 사후 관리"(사용자 11-27, 띄어쓰기 11-30)(옛 이름 입찰 자료확인·제안 준비·협약 이행 준비, 11-25.담당자 지정~이사회 / 제안서~PT / 결과발표~협약식 — 제안서를 쓰려면 앞 단계가 모두 끝나야 하고, 결과 발표가 나야 협약 이행을 준비한다). 단계 순서는 엑셀 칸 순서 그대로(협약식이 맨 끝 — 사용자 11-25 확정).
  // 어느 단계가 어느 구간인지는 아래 ph 값으로 바꾼다.
  pt.PHASES = [
    { key: 'bid', label: '제안 사전준비' },
    { key: 'prep', label: '제안서 작성' },
    { key: 'agree', label: '협약 및 사후 관리' },
  ];
  // cd = 서버 PrepBoardColumns 칸 코드(묶음은 묶음 코드, 칸이 아닌 단계는 ''). tasks = 이 단계 본문에 싣는 사전준비 과제 코드.
  // kind: start(담당자 지정)·notice(읽기만)·auto(과제가 채움)·board(이사회 한 단계: 과제 T5 + 부서별 칸)·proposal(제안서)·manual(담당 영업 체크)·group(묶음 체크)
  // 사용자 11-30: 이사회는 한 단계 '이사회 개최 준비 및 결과'(자료 준비·추가 자료·발표 대본·일정·결과·결과 문서·부서별 확인), ATM~금리승인은 한 단계 '사후 관리'.
  // markLabel = 부서별 칸의 접근 이름·저장 알림에 쓰는 짧은 묶음 이름(제안 준비 현황 표의 묶음 이름과 같다).
  function step(cd, label, kind, ph, o) {
    return Object.assign({ cd: cd, id: cd, label: label, kind: kind, ph: ph, tasks: [], subs: null, cells: [] }, o || {});
  }
  function sub(cd, label) { return { cd: cd, label: label }; }
  // 제안서 작성 구간 4단계(사용자 12-07): 옛 6단계의 서버 칸(cells)은 화면에 그리지 않는다 — 옛 칸 코드·이름·묶음(grp)을 대응·데이터용으로만 둔다(colLabel·시험이 본다).
  function cell(cd, label, grp) { return { cd: cd, label: label, grp: grp || '' }; }
  const CELL_GRP_LABEL = { SUBMIT_APPR: '제안서제출품의' };
  pt.STEPS = [
    step('', '담당자 지정', 'start', 'bid', { id: 'START' }),
    step('NOTICE_CHECK', '입찰공고확인', 'notice', 'bid'),
    step('INST_ANALYSIS', '기관 정보 분석', 'auto', 'bid', { tasks: ['T1', 'T2'] }),
    step('PROFIT', '수익성분석', 'auto', 'bid', { tasks: ['T3'] }),
    step('FIN_COMMITTEE', '금리승인', 'manual', 'bid'),
    step('BIZ_COMMITTEE', '출연금심의위원회', 'manual', 'bid'),
    step('BOARD', '이사회 개최 준비 및 결과', 'board', 'bid', { id: 'BOARD_DOC', markLabel: '이사회', tasks: ['T5', 'T6'], subs: [
      sub('BOARD_SECRETARIAT', '이사회 사무국'), sub('BOARD_AUDIT', '일상감사'), sub('BOARD_MONITOR', '일상감시'), sub('BOARD_COMPLIANCE', '준법추진부'),
    ] }),
    step('', '담당자 및 마감일정', 'plan', 'prep', { id: 'PREP_PLAN' }),
    step('', '제안서 및 서류', 'write', 'prep', { id: 'PREP_WRITE', tasks: ['T4'], cells: [cell('PROPOSAL', '제안서'), cell('PRESENT_DOC', '발표자료'), cell('SUBMIT_DOCS', '제출서류')] }),
    step('', '제안서 품의', 'appr', 'prep', { id: 'PREP_APPR', cells: [cell('SUBMIT_MONITOR', '감시', 'SUBMIT_APPR'), cell('SUBMIT_PROPERTY', '재산상이익', 'SUBMIT_APPR'), cell('PROPOSAL_SUBMIT', '제안서 제출')] }),
    step('', '제안발표(PT)', 'manual', 'prep', { id: 'PT', cells: [cell('PT', 'PT')] }),
    step('RESULT', '결과발표', 'manual', 'agree'),
    step('PRIORITY_NEGO', '우선협상', 'manual', 'agree'),
    // 협약체결품의(7-a, 12-11): 단계 목록에는 없고 협약서 단계 안 '1 협약 체결 품의'로 그린다. 서버 칸 코드·순서는 그대로.
    step('AGREE_LEGAL', '협약서', 'manual', 'agree', { contract: step('CONTRACT_APPR', '협약체결품의', 'group', 'agree', { subs: [
      sub('CONTRACT_AUDIT', '일상감사'), sub('CONTRACT_MONITOR', '일상감시'), sub('CONTRACT_STRATEGY', '전략기획부'),
      sub('CONTRACT_PROPERTY', '준법추진부'), sub('CONTRACT_LEGAL', '법률지원부'), sub('CONTRACT_BRANCH', '영업점 안내'),
    ] }) }),
    step('AFTER_CARE', '사후 관리', 'group', 'agree', { subs: [sub('ATM', 'ATM'), sub('KB_CARD', 'KB카드'), sub('IT_BUILD', '전산구축'), sub('VIP', 'VIP 지정'), sub('RATE_APPROVAL', '적용 금리 확인')] }),
    step('CEREMONY', '협약식', 'manual', 'agree'),
  ];
  pt.clampIdx = function (i) {
    const n = Number(i);
    return n >= 0 && n < pt.STEPS.length ? Math.floor(n) : 0;
  };
  pt.phaseOf = function (idx) { return pt.STEPS[pt.clampIdx(idx)].ph; };
  pt.phaseLabel = function (key) {
    const p = pt.PHASES.filter(function (x) { return x.key === key; })[0];
    return p ? p.label : '';
  };
  // 그 구간에 든 단계 번호(전체 순번) 목록
  pt.phaseIdxs = function (key) {
    const out = [];
    pt.STEPS.forEach(function (s, i) { if (s.ph === key) out.push(i); });
    return out;
  };
  // 화면에 보이는 단계 번호는 주제(구간)마다 1부터 다시 센다(사용자 12-04 안 A). 내부 코드·STEPS 순서는 그대로.
  // stepNo(전체 순번) → 그 구간 안 순번(1부터), phaseSize(구간 키) → 그 구간 단계 수, stepRef(단계 id) → '제안 사전준비 4단계'(모르는 id는 '')
  pt.stepNo = function (idx) {
    const i = pt.clampIdx(idx);
    return pt.phaseIdxs(pt.STEPS[i].ph).indexOf(i) + 1;
  };
  pt.phaseSize = function (key) { return pt.phaseIdxs(key).length; };
  // 옛 6단계 id → 새 4단계 id(12-07). 옛 id로 부르는 곳(문구·기록)이 새 단계를 가리키게 한다.
  pt.LEGACY_STEP = { PROPOSAL: 'PREP_WRITE', PRESENT_DOC: 'PREP_WRITE', SUBMIT_DOCS: 'PREP_WRITE', SUBMIT_APPR: 'PREP_APPR', PROPOSAL_SUBMIT: 'PREP_APPR', PT: 'PT' };
  pt.stepRef = function (id0) {
    const id = Object.prototype.hasOwnProperty.call(pt.LEGACY_STEP, id0) ? pt.LEGACY_STEP[id0] : id0;
    const at = pt.STEPS.findIndex(function (s) { return s.id === id; });
    return at < 0 ? '' : pt.phaseLabel(pt.STEPS[at].ph) + ' ' + pt.stepNo(at) + '단계';
  };

  // 칸 코드 → 사람이 읽는 이름('묶음 › 칸'). 저장 알림·오류 문구에 쓴다.
  pt.colLabel = function (cd) {
    for (let i = 0; i < pt.STEPS.length; i += 1) {
      const s = pt.STEPS[i];
      if (s.cd && s.cd === cd && !s.subs) return s.label;
      const x = (s.subs || []).filter(function (y) { return y.cd === cd; })[0];
      if (x) return (s.markLabel || s.label) + ' › ' + x.label;
      const k = ((s.contract || {}).subs || []).filter(function (y) { return y.cd === cd; })[0];
      if (k) return s.contract.label + ' › ' + k.label;
      const y = (s.cells || []).filter(function (z) { return z.cd === cd; })[0];   // 제안서 작성 구간의 옛 서버 칸(12-07)
      if (y) return y.grp ? (CELL_GRP_LABEL[y.grp] || y.grp) + ' › ' + y.label : y.label;
    }
    return str(cd);
  };

  // ── 문구 ─────────────────────────────────────────────────────────
  const T = {
    phasesNav: '진행 구간',
    stepsNav: function (phaseLabel) { return phaseLabel + ' 단계'; },
    prev: function (label) { return '이전: ' + label; },
    next: function (label) { return '다음: ' + label; },
    prevNone: '이전 단계 없음',
    nextNone: '마지막 단계',
    startHint: '이 기관을 맡을 담당자를 정합니다. 담당자가 정해지면 준비 과제와 체크 칸이 열립니다.',
    startHintWatch: '관심 기관 건은 ♥를 켠 사람이 혼자 준비합니다. [사전준비 시작]을 누르면 준비 과제와 체크 칸이 바로 열립니다.',
    changeAssigneeNoteWatch: '관심 기관 건은 ♥를 켠 사람이 혼자 준비합니다. 다른 담당자는 목표 기관으로 옮긴 뒤에 지정할 수 있고, ♥를 켠 사람은 담당에서 뺄 수 없습니다.',
    startDone: '담당자 지정이 끝났습니다.',
    startEnded: '끝난 건이라 담당자를 지정하지 않습니다.',
    // 단계마다 같은 자리(제목 바로 아래)의 '완료 조건' 줄 문안(design-reviewer 11-27 0003 F7) — 옛 manualHint·groupHint를 대신한다
    cond: {
      lead: '완료 조건',
      done: '완료로 표시됨',
      na: '비대상으로 표시됨',
      start: '담당자를 지정하면 완료로 표시됩니다.',
      startOpen: '개설 신청이 승인되어 담당자가 정해지면 완료로 표시됩니다.',
      notice: '공고 자료에 빠진 것이 없을 때 담당 영업이 [다음]을 누르면 \'확인 완료\'로 표시됩니다. 누가·언제 확인했는지 남습니다.',
      inst: '아래 두 준비 과제에서 모두 [완료로 표시]를 누르면 이 단계도 완료로 표시됩니다.',
      profit: '수익성 분석표를 올린 뒤 [확정본으로 지정]을 누르면 완료로 표시됩니다. 올리기만 해서는 완료되지 않습니다.',
      manual: '담당 영업이 아래에서 \'완료\'를 고르면 완료로 표시됩니다(해당 없으면 \'비대상\'). 고르는 즉시 저장되고 제안 준비 현황 표에도 보입니다.',
      agree: '담당 영업이 협약서 상태와 \'협약 체결 품의\' 6칸을 모두 \'완료\'나 \'비대상\'으로 고르면 완료로 표시됩니다.',
      result: '담당 영업이 아래에서 \'선정\'이나 \'탈락\'을 고르면 완료로 표시됩니다(아직 발표 전이면 \'발표 대기\'). 고르는 즉시 저장되고 제안 준비 현황 표에도 보입니다.',
      submitDocs: '담당 영업이 아래 \'완료 체크\'에서 \'완료\'를 고르면 완료로 표시됩니다(해당 없으면 \'비대상\'). 서류 목록의 체크는 \'필수 n/m\' 숫자만 바꾸고 완료 표시는 바꾸지 않습니다.',
      proposal: '디자이너가 제안서 최종본을 완료하면 자동으로 완료로 표시됩니다. 이 화면에서는 체크하지 않습니다.',
      group: function (n) { return '담당 영업이 아래 ' + n + '칸을 모두 \'완료\'나 \'비대상\'으로 고르면 완료로 표시됩니다. 고르는 즉시 저장되고 제안 준비 현황 표에도 보입니다.'; },
    },
    // 이사회 구획 안 상시 안내(boardHint·scriptHint·agendaHint·dateNoneNote·date.noteBoard·date.next·mat.note)는 12-07에 화면에서 뺐다 — 원문은 보고서·docs/화면규칙 '화면 안내문 원문 보관'
    proposalHint: '필수 준비 과제를 마친 뒤 제안서 작성을 시작합니다. 작성은 [작업함]에서 영업·전산·디자이너가 함께 합니다.',
    proposalLater: '담당자 지정이 끝나면 여기에서 제안서 작성을 시작합니다.',
    openBefore: function (names) { return '제안 사전준비 구간에 아직 안 끝난 단계가 있습니다: ' + names.join(', ') + '. 작성 시작을 막지는 않으니 확인만 하세요.'; },
    openBoard: '이사회 자료 작성 열기',
    openBoardMat: '이사회 자료 열기',
    boardGoCheck: '표별 확인·제출하러 가기',
    boardCheckHint: '아래는 수익성 분석표로 채운 지금 버전입니다. 표마다 원본과 대조해 확인하고 제출하는 일은 [표별 확인·제출하러 가기]에서 합니다.',
    boardConfirmed: '확정된 이사회 자료입니다. 확정본 워드는 이사회 자료 화면에서 내려받습니다.',
    get boardNone() { return '아직 이 기관의 이사회 자료가 없습니다. ' + pt.stepRef('PROFIT') + '에서 수익성 분석표(xlsx)를 올리면 초안이 자동으로 만들어집니다.'; },
    boardErr: '이사회 자료를 불러오지 못했습니다. 이사회 자료 작성 화면에서 확인하세요.',
    // 이사회 준비 단계의 번호·이름은 STEPS에서 가져온다(이름이 바뀌어도 안내가 어긋나지 않게)
    get profitHint() {
      const at = pt.STEPS.findIndex(function (s) { return s.id === 'BOARD_DOC'; });
      return '수익성 분석표(xlsx)를 올리면 이사회 자료 초안이 자동으로 만들어집니다. 표별 확인은 ' + pt.stepRef('BOARD_DOC') + ' \'' + pt.STEPS[at].label + '\'에서 합니다.';
    },
    draftSaved: function (n) { return '이사회 자료 초안을 버전 ' + n + '(으)로 저장했습니다. ' + pt.stepRef('BOARD_DOC') + '에서 표별로 확인하세요.'; },
    draftSame: '이사회 자료는 지금 버전과 값이 같아 새로 만들지 않았습니다.',
    draftLocked: '이사회 자료가 이미 제출·확정되어 초안은 바꾸지 않았습니다.',
    get draftFail() { return '이사회 자료 초안은 자동으로 만들지 못했습니다. ' + pt.stepRef('BOARD_DOC') + '에서 이사회 자료 작성을 열어 엑셀을 직접 올려 주세요.'; },
    noRow: '제안 준비 현황 표의 체크 기록을 불러오지 못했습니다. [← 제안 준비 현황으로] 돌아가 다시 여세요.',
    rowLoading: '체크 기록을 불러오는 중…',
    ended: '끝난 건이라 체크할 수 없습니다.',
    saving: '저장 중…',
    lastCheck: function (date, by) { return '마지막 체크 ' + date + (by ? ' ' + by : ''); },
    taskNone: '이 단계에 걸린 준비 과제가 없습니다.',
    foldHint: '아래 내용을 읽고, 비어 있으면 [작성 시작], 고칠 것이 있으면 [수정하기]로 고칩니다.',
    foldCheckHint: '내용을 확인했으면 [완료로 표시]를 누르세요.',
    foldNeedConfirm: '요약을 확정해야 완료로 표시할 수 있습니다.',
    docEdit: '수정하기',
    docWrite: '작성 시작',
    docWriteNote: '누르면 원본 자료로 기관명·기관장·현 거래 은행·주요 사업을 채운 첫 판이 바로 저장됩니다.',
    docView: '보기',
    docShow: '다시 보기',
    docFold: '접기',
    docLoading: '내용을 불러오는 중…',
    docErr: '내용을 불러오지 못했습니다. [수정하기]로 열어 확인하세요.',
    sumEmpty: '아직 작성하지 않았습니다. [작성 시작]을 누르면 첫 판이 저장되고 작성 창이 열립니다.',
    sumNone: '적은 내용 없음',
    sumOff: '빠짐',
    changeAssignee: '담당자 변경…',
    changeAssigneeNoteApproval: '이 건은 다른 팀 담당자가 있어 담당자 변경은 팀장 결재 뒤에 반영됩니다.',   // 목표 건(viewer.assignee_change_mode APPROVAL) — 긴 설명은 화면 설명서
    changeAssigneePending: '담당자 변경 결재 대기 중 — 팀장 결재 뒤 반영됩니다.',
    changeAssigneeNoteDirect: '담당자 변경은 바로 반영됩니다.',
    changeAssigneeView: '담당자 변경은 지금 담당자나 영업팀장이 요청합니다.',
    assigneeCount: function (n) { return '담당 ' + n + '명'; },
    // 2단계 확인 항목(사용자 11-25: 공고 진행·원본 파일을 확인, 마감 같은 사실은 붉은 글씨 + 체크 모양)
    chkHead: '확인 항목',
    chkProgress: '공고 진행',
    chkFile: '공고 원본 파일',
    fileHas: function (n) { return '있음 · ' + n + '개'; },
    fileNone: '없음 — 아래에서 올려 주세요.',
    fileNoneView: '없음 — 이 기관의 담당 영업이 올립니다.',
    fileUnknown: '담당자 지정 뒤에 올릴 수 있습니다.',
    chkBank: '금고 은행',
    chkTerm: '약정 기간',
    chkChief: '기관장',
    instUnknown: '미확인',   // 기관 정보 팝업의 '미확인' 칩(dashboard chip())과 같은 말
    progReceiving: function (to, dd) { return '접수 중' + (to ? ' · 마감 ' + to : '') + (dd ? ' (' + dd + ')' : ''); },
    progUnknown: function (since) { return '공고 진행 중 · 접수 마감일 미확인(공고 후 ' + since + '일)'; },
    progPast: function (to) { return '마감 — 접수 마감이 지났습니다' + (to ? '(마감 ' + to + ')' : '') + '.'; },
    progLate: function (since) { return '마감일을 모르는 채로 공고 후 ' + since + '일이 지났습니다. 결과 공고를 확인하세요.'; },
    progNone: '진행 중인 공고가 없습니다.',
    progRec: { CLOSED: '마감 — 이번 회차 공고가 끝난 것으로 기록돼 있습니다.', NO_BID: '입찰 없음으로 기록돼 있습니다.', DELAYED: '미정(지연·재공고 대기)로 기록돼 있습니다.' },
    noticeFilesTitle: '공고 원본 파일',
    noticeFilesHint: '공고문·제안요청서(RFP) 원본을 올려 둡니다. PDF·HWPX·DOCX·XLSX (HWP는 HWPX나 PDF로 저장해 올립니다).',
    noticeFilesEmpty: '아직 올린 공고 원본 파일이 없습니다.',
    // 7단계 이사회 개최 준비 및 결과의 구획 제목
    secDoc: '이사회 자료 준비',
    secAdd: '이사회 추가 자료 등록',
    secScript: '이사회 발표 자료 생성',
    secMarks: '부서별 확인',
    schedNeedDoc: '이사회 자료가 확정된 뒤에 결과를 등록합니다.',
    // 7단계 이사회 발표 대본 Word(NEXT 113 ⑤, design-reviewer 11-26 1107_a6e734b8) — 서버에 저장하지 않고 만들어 바로 내려받는다
    scriptTaskNote: '대본을 다 쓰고 나면 아래 과제에서 [완료로 표시]를 누르세요.',
    scriptOpen: '대본 Word 만들기…',
    scriptLater: '담당자 지정 뒤에 만들 수 있습니다.',
    scriptViewNote: '이사회 숫자(승인 금액·순이익)는 담당 영업과 영업부장에게만 채워집니다. 지금 만들면 그 자리가 〔확인 필요〕로 남습니다.',
    scriptBoardOk: function (n) { return '숫자는 확정된 이사회 자료(버전 ' + n + ')에서 가져옵니다.'; },
    scriptBoardDraft: function (n) { return '이사회 자료가 아직 확정 전이라, 지금 버전(' + n + ')의 숫자로 \'[확정 전 초안]\' 대본이 만들어집니다.'; },
    scriptBoardNone: '이사회 자료가 없어 승인 금액·순이익 자리는 〔이사회 자료 없음 — 확인 필요〕로 남습니다.',
    scriptBoardErr: '이사회 자료 상태를 불러오지 못했습니다. 만들 수는 있지만 숫자 자리가 비어 나올 수 있습니다.',
    scriptTitle: function (name) { return '발표 대본 Word 만들기 — ' + name; },
    scriptGo: 'Word 만들기',
    scriptBusy: '만드는 중…',
    scriptCancel: '취소',
    scriptHint1: '모든 칸은 선택입니다. 비운 칸은 Word에 〔… 입력 필요〕로 남아 Word에서 채울 수 있습니다.',
    scriptHint2: '적은 내용은 저장되지 않습니다. 이 건을 보는 동안만 창에 남아 있습니다.',
    scriptAutoHead: '만들 때 자동으로 들어가는 값',
    scriptAutoNote: '값이 없거나 볼 수 없으면 숫자를 지어내지 않고 〔… 확인 필요〕로 남깁니다.',
    scriptBusyLine: '대본 Word를 만드는 중…',
    scriptDone: '대본 Word를 내려받았습니다. 〔…〕로 남은 자리는 Word에서 채우세요.',
    scriptDoneDraft: '대본 Word를 [확정 전 초안]으로 만들었습니다. 이사회 자료나 기관 선정 입찰참여 관련 요약이 아직 확정 전입니다. 확정한 뒤 다시 만들면 \'[확정 전 초안]\'이 빠집니다.',
    scriptErrRound: '차수는 1~999 사이 숫자로 적으세요.',
    scriptErrTerm: '약정기간은 1~30 사이 숫자(년)로 적으세요.',
    scriptErrAmount: '승인 금액 기준을 다시 고르세요.',
    scriptErrShort: function (label, max) { return label + scriptEunNeun(label) + ' ' + max + '자까지 적을 수 있습니다.'; },
    scriptErrArea: function (label) { return label + ' 칸은 12줄, 한 줄 300자, 합계 1,000자까지 적을 수 있습니다.'; },
    scriptErrLines: function (n) { return '12줄까지 적을 수 있습니다(지금 ' + n + '줄).'; },
    scriptErrLineLen: function (k, n) { return '한 줄은 300자까지입니다(' + k + '번째 줄이 ' + n + '자).'; },
    scriptErrTotal: '1,000자까지 적을 수 있습니다.',
    scriptErr400: '대본 Word를 만들지 못했습니다. 보낸 값을 서버가 받지 않았습니다. 창을 닫았다가 다시 여세요.',
    scriptErr401: '로그인이 풀렸습니다. 다시 로그인한 뒤 만드세요.',
    scriptErr403: '대본 Word를 만들지 못했습니다. 이 사번은 지금 쓸 수 없습니다(비활성·미등록). 시스템 관리자에게 문의하세요.',
    scriptErr404: '대본 Word를 만들지 못했습니다. 이 건을 볼 수 없거나 없어진 건입니다. [← 제안 준비 현황으로] 돌아가 다시 여세요.',
    scriptErr413: '대본 Word를 만들지 못했습니다. 적은 글이 너무 깁니다. 기관별 서술 칸을 줄인 뒤 다시 누르세요.',
    scriptErr500: '대본 Word를 만들지 못했습니다. 서버에서 오류가 났습니다. 잠시 뒤 다시 누르고, 계속되면 개발부서에 알려 주세요.',
    // 발표 대본 'AI 초안'(NEXT 129, design-reviewer 11-27 0028_a50813cc 5절) — 공통 AI 초안 표시의 첫 사례
    aiGo: 'AI 초안 만들기',
    aiAgain: 'AI 초안 다시 만들기',
    aiBusy: 'AI 초안 만드는 중…',
    aiHelp: '보고 전 사전 설명과 기대효과 2칸의 초안을 함께 만듭니다. 몇 분 걸리고(최대 8분), 그동안 다른 칸을 계속 적을 수 있습니다.',
    aiHelpAgain: '같은 자료로 다시 만들면 같은 글이 나옵니다. 이사회 자료나 요약서를 고친 뒤에 누르세요.',
    aiStop: '그만두기', aiShow: '초안 보기', aiPut: '칸에 넣기', aiAppend: '뒤에 붙이기', aiDrop: '버리기', aiUndo: '되돌리기', aiDismiss: '알림 닫기',
    aiTitle: 'AI 초안', aiChipCheck: '사실 확인 필요', aiChipPre: '확정 전 자료 기준',
    aiChars: function (n) { return n + '자'; },
    aiMark: 'AI 초안을 넣은 칸입니다. 초안이므로 발표자가 사실을 확인하고 고쳐 씁니다.',
    aiOverTotal: function (cur, add) { return '붙이면 1,000자를 넘습니다(칸 ' + cur + '자 + 초안 ' + add + '자). 칸의 글을 줄인 뒤 다시 누르세요.'; },
    aiOverLines: '붙이면 12줄을 넘습니다. 칸의 줄을 줄인 뒤 다시 누르세요.',
    aiBasisHead: '근거 자료: ',
    aiModelLegend: 'AI 모델(시범)', aiModelDefault: '(기본)', aiModelOff: '(설치 안 됨)',
    aiModelLine: '생성 모델: ',
    // 공고 파일 사용 여부 줄(5-5, 서버 basis.notice). USED는 aiNoticeUsed가 만든다.
    // NONE은 '읽지 않음'일 수도 있어 기존 안내를 유지한다. OFF·NOT_SENT·모르는 코드도 NONE 문구(pt.aiNoticeLine).
    aiNoticeText: {
      NONE: '공고 파일 내용은 이번 초안에 쓰지 않았습니다.',
      NO_FILE: '올린 공고 파일이 없어 공고 내용 없이 썼습니다.',
      PII_UNCHECKED: '공고 파일의 글자를 읽지 못해 개인정보 검사를 하지 못한 파일이라, 공고 내용 없이 썼습니다. HWPX·Word(DOCX)·글자가 있는 PDF로 다시 올리면 읽을 수 있습니다.',
      SCANNED: '공고 파일에서 글자를 읽지 못해(스캔본이거나 지원하지 않는 형식) 공고 내용 없이 썼습니다. HWPX·Word(DOCX)·글자가 있는 PDF로 올리면 읽을 수 있습니다.',
      UNREADABLE: '공고 파일에서 글자를 읽지 못해(스캔본이거나 지원하지 않는 형식) 공고 내용 없이 썼습니다. HWPX·Word(DOCX)·글자가 있는 PDF로 올리면 읽을 수 있습니다.',
      UNSUPPORTED: '공고 파일에서 글자를 읽지 못해(스캔본이거나 지원하지 않는 형식) 공고 내용 없이 썼습니다. HWPX·Word(DOCX)·글자가 있는 PDF로 올리면 읽을 수 있습니다.',
      TOO_LARGE: '공고 파일이 너무 커서 읽지 않고 공고 내용 없이 썼습니다. 필요한 쪽만 남긴 파일로 다시 올리면 읽을 수 있습니다.',
      TIMEOUT: '공고 파일을 읽는 데 시간이 오래 걸려 공고 내용 없이 썼습니다. 공고 내용을 넣으려면 잠시 뒤 [AI 초안 다시 만들기]를 누르세요.',
      BUSY: '다른 작업이 공고 파일을 읽는 중이라 공고 내용 없이 썼습니다. 공고 내용을 넣으려면 잠시 뒤 [AI 초안 다시 만들기]를 누르세요.',
      FILE_MISSING: '올려 둔 공고 파일을 찾지 못해 공고 내용 없이 썼습니다. 파일을 다시 올리세요.',
      NOTHING_FOUND: '공고 파일에서 개요·배점 같은 내용을 찾지 못해 공고 내용 없이 썼습니다.',
      ERROR: '공고 파일을 읽는 중 문제가 생겨 공고 내용 없이 썼습니다. 잠시 뒤 다시 누르세요.'
    },
    aiNoticeNameMax: 40,
    // 공고 파일에서 읽은 갈래 코드(서버 NoticePicker.PARTS 순서) → 이름. 모르는 코드는 건너뛴다.
    aiNoticePartName: { OVERVIEW: '개요', TYPE: '사업 형태', SCORING: '평가 배점', SERVICE: '요구 금융 서비스', TERMS: '거래 조건', LIMIT: '제약 요건' },
    // names: 읽은 갈래 이름 배열(받은 순서). 비면 '내용을'. 마지막 말의 받침으로 을/를을 고른다.
    aiNoticeUsed: function (name, names, trimmed) {
      let what = '내용을 ';
      if (names && names.length) {
        const last = names[names.length - 1], c = last.charCodeAt(last.length - 1) - 0xAC00;
        what = names.join(', ') + ((c >= 0 && c % 28 !== 0) ? '을 ' : '를 ');
      }
      return '공고 파일' + (name ? ' \'' + name + '\'' : '') + '에서 ' + what + '읽어 썼습니다.' + (trimmed ? ' 길어서 일부만 읽었습니다.' : '');
    },
    aiSrStart: 'AI 초안을 만들기 시작했습니다. 최대 8분 걸립니다.',
    aiSrTick: function (m) { return m + '분 지났습니다. 아직 만드는 중입니다.'; },
    aiWordDone: '대본 Word를 내려받았습니다. 칸에 넣지 않은 AI 초안은 Word에 들어가지 않았습니다.',
    aiDirtyBusy: 'AI 초안을 만드는 중입니다. 닫으면 만들던 초안이 사라지고, 다시 만들면 처음부터 기다려야 합니다.',
    aiDirtyDraft: '칸에 넣지 않은 AI 초안이 있습니다. 닫으면 초안이 사라집니다(저장되지 않음). 칸에 적은 글은 남습니다.',
    // 고정 줄 #bs-ai-line — [앞, (경과 시간), 뒤] 조각. 경과 시간만 --mono로 감싼다
    aiLn: {
      busy: ['AI 초안을 만드는 중입니다(', ' 지남). 8분 안에 끝나지 않으면 멈춥니다. 다른 칸은 계속 적으세요.'],
      long: '8분이 지났습니다. 곧 끝나지 않으면 멈춥니다.',
      arrived2: ['AI 초안 2칸이 왔습니다(', '). 칸 아래 초안을 읽고 [칸에 넣기]를 눌러야 대본에 들어갑니다.'],
      arrived1: ['AI 초안이 1칸만 왔습니다(', '). ', ' 비어 왔습니다. 칸 아래 이유를 보세요.'],
      allBlank: '두 칸 모두 비어 왔습니다. 칸 아래 이유를 보세요.',
      stopped: 'AI 초안 만들기를 그만두었습니다. 적은 내용은 그대로입니다.'
    },
    // 요청 전체 실패(5-3) — 고정 줄에 한 번만
    aiErrBusy: 'AI 초안을 만들지 못했습니다. 다른 요청이 지금 AI를 쓰고 있습니다. 몇 분 뒤 다시 누르세요.',
    aiErrCooldown: 'AI 초안을 만들지 못했습니다. 방금 요청해서 1분쯤 지나야 다시 만들 수 있습니다. 잠시 뒤 다시 누르세요.',
    aiErrTimeout: 'AI 초안을 만들지 못했습니다. 8분 안에 끝나지 않아 멈췄습니다. 잠시 뒤 다시 누르거나 칸에 직접 적으세요.',
    aiErrConnect: 'AI 초안을 만들지 못했습니다. AI에 연결되지 않았습니다. 이 PC의 AI 프로그램이 켜져 있는지 확인한 뒤 다시 누르고, 계속되면 개발부서에 알려 주세요.',
    aiErrBasis: 'AI 초안을 만들지 못했습니다. 그 사이 이사회 자료의 확정 상태가 바뀌었습니다. 창을 닫았다가 다시 열어 만드세요.',
    aiErrTooLong: 'AI 초안을 만들지 못했습니다. 이사회 자료·요약서·기관 정보를 합친 글이 AI가 한 번에 받을 수 있는 양을 넘었습니다. 같은 자료로는 다시 눌러도 같으니 칸에 직접 적고, 자주 생기면 개발부서에 알려 주세요.',
    aiErr403: 'AI 초안을 만들지 못했습니다. 담당 영업과 영업부장만 만들 수 있습니다.',
    aiErr404: 'AI 초안을 만들지 못했습니다. 이 건을 볼 수 없거나 없어진 건입니다. [← 제안 준비 현황으로] 돌아가 다시 여세요.',
    aiErr409: 'AI 초안을 만들지 못했습니다. 이 건은 지금 단계에서 만들 수 없습니다(확정·중단·개설 대기). 창을 닫았다가 다시 여세요.',
    aiErr500: 'AI 초안을 만들지 못했습니다. 서버에서 오류가 났습니다. 잠시 뒤 다시 누르고, 계속되면 개발부서에 알려 주세요.',
    aiErrModel: 'AI 초안을 만들지 못했습니다. 고를 수 있는 모델 목록이 바뀌었습니다. 창을 닫았다가 다시 열어 주세요.',
    // 칸별 사유(5-4) — 숫자·개인정보·빈 답에는 '다시 누르세요'를 쓰지 않는다(같은 자료면 같은 글)
    aiWhy: {
      NO_BASIS: '근거로 쓸 자료가 없어 비웠습니다. 요약서나 이사회 자료를 채운 뒤 다시 만들거나 직접 적으세요.',
      NUMBER_NOT_IN_BASIS: '자료에 없는 숫자가 나와 비웠습니다. 직접 적으세요.',
      PII: '개인정보로 보이는 글이 섞여 비웠습니다. 직접 적으세요.',
      EMPTY_OUTPUT: 'AI가 빈 답을 돌려주었습니다. 직접 적으세요.',
      PERIOD_MISMATCH: '공고에 적힌 기간과 다른 연도가 나와 비웠습니다. 직접 적으세요.'
    },
    aiWhyDefault: 'AI가 이 칸을 비워 두었습니다. 직접 적으세요.',
    // 3단계 선정 평가표(공고 원본에서 글자 그대로 옮겨 옴 — LLM 없음)
    secScoring: '선정 평가표 (공고 원본에서 옮겨 옴)',
    scLoading: '공고 원본에서 선정 평가표를 찾는 중…',
    scErr: '선정 평가표를 불러오지 못했습니다. 잠시 뒤 화면을 다시 여세요.',
    get scNoFile() { return '아직 읽을 공고 원본이 없습니다. ' + pt.stepRef('NOTICE_CHECK') + ' \'입찰공고확인\'에서 공고문·제안요청서를 HWPX나 PDF로 올리면 여기에 평가표가 나타납니다.'; },
    scNotFound: function (n) { return '올려 둔 파일 ' + n + '개에서 배점 표를 찾지 못했습니다. 평가표가 든 파일(신청 안내서·제안요청서)을 HWPX로 올려 보세요. 그림으로 된(스캔) PDF는 읽지 못합니다.'; },
    scFrom: function (file, page) { return '출처: ' + file + (page ? ' · ' + page + '쪽' : ''); },
    scTotal: function (n) { return '총점 ' + n + '점'; },
    scCheck: '파일의 글자를 그대로 옮긴 것입니다. 원문과 대조해 확인하세요.',
    scLines: '이 파일(PDF)은 표의 칸 구분을 알 수 없어 줄 단위로 옮겼습니다. HWPX로 올리면 표 모양 그대로 나옵니다.',
    scHidden: '선정 평가표는 담당 영업·영업팀장·영업부장에게 보입니다.',
    schedNoMat: '이사회 자료가 만들어진 뒤에 등록합니다.',
    schedView: '결과는 이 기관의 담당 영업이 등록합니다.',
    schedDate: '이사회 날짜',
    resNone: '아직 등록한 결과가 없습니다.',
    resSave: '결과 등록',
    resLabel: '의결 결과',
    resDate: '실제 개최일',
    agendaNo: '안건 번호',
    agendaPh: '제2026-12호',
    resNames: { SCHEDULED: '의결 예정', PASSED: '가결', REJECTED: '부결' },
    addFilesHint: 'PDF·HWPX·DOCX·XLSX',   // 파일 형식만 남긴다(12-07)
    addFilesEmpty: '아직 올린 추가 자료가 없습니다.',
    resFilesHint: 'PDF·HWPX·DOCX·XLSX',
    resFilesEmpty: '아직 올린 결과 문서가 없습니다.',
    filesLater: '담당자 지정이 끝나면 담당 영업이 올리고, 담당 영업·영업팀장·영업부장이 봅니다.',
    // [다음] 확인 창 제목은 모두 '<지금 단계 이름> 확인'(사용자 12-06). 이름은 화면 제목에 보이는 단계 이름(STEPS label) 그대로.
    // 위원회는 괄호 부서 표기를 뺀 이름('가격결정위원회 확인' — 사용자 예시), 그 밖은 단계 이름(label) 그대로.
    nextAskTitle: function (cur) { return (cur && pt.stageKind(cur) === 'COMMITTEE' ? pt.meetingName(cur) : str(cur && cur.label)) + ' 확인'; },
    // 넘어가는 것만으로는 완료로 표시되지 않는다 — 2단계(입찰공고확인)만 넘어가면서 '확인 완료'를 기록한다(prep.js closeNextAsk)
    nextAsk: function (label, closed) { return '\'' + label + '\' 단계로 넘어갑니다.' + (closed ? '' : ' 넘어가는 것만으로는 지금 단계가 완료로 표시되지 않습니다.'); },
    nextAskNotice: function (label) { return '\'' + label + '\' 단계로 넘어가면서 입찰공고확인을 \'확인 완료\'로 기록합니다. 누가·언제 확인했는지 남습니다.'; },
    nextNo: '닫기',
    nextOk: '넘어가기',
    nextOkNotice: '확인하고 넘어가기',
    // 4단계 [다음]: 확정본 지정 확인(F4)
    askSetOne: function (f) { return '\'' + f + '\' 파일을 수익성 분석표 확정본으로 지정하시겠습니까?'; },
    askSetMany: function (n) { return '올린 수익성 분석표 ' + n + '개 중 확정본으로 지정할 파일을 고르세요.'; },
    askSetLegend: '확정본으로 지정할 파일',
    askSetNote: '확정본을 지정해야 \'수익성분석\' 단계가 완료로 표시됩니다. 지정하지 않고 넘어가도 나중에 이 단계의 파일 목록에서 지정할 수 있습니다.',
    askSetPii: function (n) { return '개인정보 경고: ' + n; },
    askSetSkip: '지정하지 않고 넘어가기',
    askSetGo: '지정하고 넘어가기',
    askSetBusy: '지정하는 중…',
    askSetFail: function (why) { return '확정본으로 지정하지 못했습니다. ' + why; },
    // 7단계 [다음]: 이사회 일정 확인(F6)
    askSchedQ: '이사회 일정 전인가요?',
    askSchedNote: '일정 전이면 \'1 이사회 개최일자\'에서 \'미정\'에 체크해 두세요. 적지 않아도 다음 단계로 넘어갈 수 있지만 완료로 표시되지 않습니다.',
    askSchedSkip: '일정 전이라 넘어가기',
    askSchedGo: '개최일자 적기',
    // 이사회 결과 문서 밑 개최일 줄(F8). 안건 번호는 후속(서버 저장 자리가 없다 — planner Q2)
    dateHeld: '개최일',
    dateSched: '이사회 날짜(예정)',
    dateNone: '등록 전',
    noticeGuide: '이 화면에서는 고치지 않습니다. 고칠 것이 있으면 아래 화면 중 한 곳에서 고친 뒤 돌아오세요.',
    noticeNav: [['board', '목표/관심 기관 설정'], ['notice', '입찰 공고 현황']],
    // [다음]·기록에 관한 설명은 제목 아래 '완료 조건' 줄(T.cond.notice)로 옮겼다
    noticeOk: '공고 자료(입찰 예정일·공고일·접수 마감일·공고 링크)에 빠진 것이 없습니다.',
    noticeOkView: '공고 자료(입찰 예정일·공고일·접수 마감일·공고 링크)에 빠진 것이 없습니다.',
    noticeNote: function (n) { return '공고 자료(입찰 예정일·공고일·접수 마감일·공고 링크)에 빠진 것은 없습니다. 위에 붉게 표시한 ' + n + '건은 확인만 하면 됩니다.'; },
    noticeNoteView: function (n) { return '공고 자료(입찰 예정일·공고일·접수 마감일·공고 링크)에 빠진 것은 없습니다. 위에 붉게 표시한 ' + n + '건을 확인하세요.'; },
    noticeGapsNo: '이 항목들이 남아 있으면 [다음]으로 넘어가도 확인으로 기록되지 않습니다.',
    noticeUndo: '확인 취소',
    stNoticeTodo: '확인 전',
    noticeGapsHead: function (n) { return '확인이 필요한 항목 ' + n + '건'; },
    // 3단계 [다음] 확인 창의 빈칸·미완료 알림(사용자 12-15, 막지 않고 알리기만 — 시안 docs/design/2026-12-15_요약빈칸알림_시안.html ①·④)
    sumAskLead: '아래 내용이 비어 있습니다. 그래도 다음 단계로 넘어갈 수 있습니다.',
    sumAskTaskHead: '끝내지 않은 준비 과제',
    sumAskT1Conf: '1 기관 선정 입찰참여 관련 요약 — 아직 확정 전',
    sumAskT1Mark: '1 기관 선정 입찰참여 관련 요약 — [완료로 표시] 전',
    sumAskT2: '2 기관장 정보 — [완료로 표시] 전',
    sumAskGapHead: function (n) { return '1 기관 선정 입찰참여 관련 요약 — 비어 있는 칸 ' + n + '개'; },
    sumAskMore: function (n) { return '외 ' + n + '개'; },
    sumAskAll: '모두 보기',
    sumAskTail: '쓰지 않는 칸은 요약의 [수정하기]에서 빼 두면 다음부터 알리지 않습니다.',
    sumAskShow: 5,   // 처음 보이는 빈칸 줄 수(나머지는 [모두 보기]로 접음)
    noticeNoRec: '이 기관의 입찰 공고 자료를 찾지 못했습니다. 입찰 공고 현황에서 기관을 확인하세요.',
    noticeLoading: '입찰 공고 자료를 불러오는 중…',
    stNoticeOk: '확인 완료',
    stNoticeGap: '확인 필요',
    stTodo: '할 일',
    stWait: '승인 대기',
    stDone: '완료',
    stWriting: '작성 중',
    resultRecheck: '추가 확인 필요, 선정·탈락을 골라 주세요',
  };
  pt.T = T;

  // ════════════════════════════════════════════════════════════════
  // 제안서 작성 구간 4단계(사용자 12-07, 시안 docs/design/2026-12-07_제안서작성_4단계_시안.html 3판, design-reviewer 2026-12-07_1114_ab87f688·1053_a7745ab7)
  //   1 담당자 및 마감일정(PREP_PLAN) · 2 제안서 및 서류(PREP_WRITE) · 3 제안서 품의(PREP_APPR) · 4 제안 발표(PT)
  //   단계마다 본문 맨 위(제목 바로 아래)에는 완료 조건 체크 목록만 둔다(위원회와 같은 .ts-chk.ts-cond). 손으로 고르는 완료/비대상 단추·표 칸 목록(.ts-subs)·[제안서 작성하기]는 그리지 않는다.
  //   끝남 판정에 쓰는 사실은 prep.js paintCase가 view.prep4에 적어 둔다(pt.prep4Facts). 읽을 수 없으면 -1·null·'unknown'으로 두고 완료로 세지 않는다('확인할 수 없음').
  // ════════════════════════════════════════════════════════════════
  // (가) 영업 담당도 '제안서 담당자'로 셀지 = salesCounts · (다) 품의 자료 몇 건이면 끝인지 = apprMin — 답에 따라 이 한 줄만 바꾼다.
  pt.PREP4 = { salesCounts: false, apprMin: 1, apprKind: 'PROP_APPR' };
  pt.P4_IDS = ['PREP_PLAN', 'PREP_WRITE', 'PREP_APPR', 'PT'];
  pt.isPrep4 = function (s) { return !!s && pt.P4_IDS.indexOf(s.id) >= 0; };
  T.p4 = {
    unknown: '확인할 수 없음', retry: '다시 시도',
    asgLbl: '제안서 담당자', asgN: function (n) { return '배정 ' + n + '명'; }, asgNone: '아직 배정 없음',
    dueLbl: '제출 마감일', dueNone: '아직 정하지 않음',
    noticeDueLbl: '공고 마감일', noticeDueOnlyPlan: '작성기한만 있고 공고 마감일이 없음',
    finalLbl: '제안서 확정본', finalN: function (n) { return '결재 마친 ' + n + '건 들어옴'; }, finalNone: '결재 마친 확정본 아직 없음',
    docsLbl: '제출서류 준비', docsSome: function (m, n) { return '필수 ' + m + '개 중 ' + n + '개 준비'; }, docsAll: function (m) { return '필수 ' + m + '개 모두 준비됨'; }, docsNone: '필수 서류 없음',
    apprLbl: '품의 자료', apprN: function (n) { return n + '건 올림'; }, apprNone: '아직 올리지 않음',
    ptLbl: '발표 일시·장소', ptNone: '아직 적지 않음', ptAtOnly: '일시만 적음', ptPlaceOnly: '장소만 적음', ptMarked: '완료로 표시됨',
    finalHead: '제안서 확정본', finalNote: '작업함에서 결재까지 마친 확정본이 여기에 자동으로 들어옵니다. 이 목록에서는 올리거나 지울 수 없습니다.',
    finalCols: ['파일 이름', '결재 완료일', '결재자'], goTasks: '내 작업함으로 가기',
    dueHead: '제안서 작성기한', dueSave: '저장', dueSaving: '저장 중…', dueSaved: '제안서 작성기한을 저장했습니다.', dueNeed: '제안서 작성기한을 입력하세요.',
    dueLoading: '마감일을 불러오는 중입니다…', dueFail: '마감일을 확인할 수 없습니다.',
    finalDueHead: '제안서 공고 마감일', finalDueNone: '공고 마감일 미확인', finalDueManual: '공고 마감일 직접 입력됨',
    finalDueNeed: '제안서 공고 마감일을 입력하세요.', finalDueSaved: '제안서 공고 마감일을 저장했습니다.',
    dueLate: '제안서 작성기한이 공고 마감일보다 앞서야 합니다. 작성기한을 앞당기세요.',
    dueAfterOfficial: '제안서 작성기한은 공고 마감일보다 앞선 날짜여야 합니다.',
    finalDueRecord: '공고 상태 기록의 마감일', finalDueNoticeIs: '공고 자료', finalDueClear: '공고 값으로 돌아가기', finalDueCleared: '직접 입력을 지우고 공고 값으로 돌아갔습니다.',
    apprHead: '제안서 품의 자료', filesHidden: '담당자 화면에서는 파일 이름만 볼 수 있습니다.',
    ptAt: '발표 일시', ptPlace: '발표 장소', ptEmpty: '—',
    // 12-11 A안: 발표 일시·장소 입력 + 발표 자료 두 칸(design-reviewer 2026-12-11_0156_aa99a44c, 서버 PUT …/prep/presentation). 시각도 필수(사용자 12-11).
    ptDate: '날짜', ptTime: '시각', ptWhere: '장소', ptNeed: function (list) { return '아직 적지 않은 칸: ' + list.join('·'); },
    ptHead: '발표 일시·장소', ptDateLbl: '발표 일자', ptTimeLbl: '시작 시각', ptPlaceLbl: '장소', ptPlaceHolder: '예: 기관 본관 3층 중회의실', ptPlaceMax: 100,
    ptSave: '저장', ptSaving: '저장 중…', ptSaved: '발표 일시·장소를 저장했습니다.', ptDirty: '저장하지 않은 변경이 있습니다.',
    ptSame: '주요 일정의 제안발표(PT)와 같은 값입니다. 어느 쪽에서 고쳐도 두 곳에 함께 보입니다.',
    ptDocHead: '발표용 제안서 (선택)', ptScriptHead: '발표 스크립트 (선택)', ptFilesN: function (n) { return n + '건 올라와 있습니다.'; },
    ptDateNeed: '발표 일자를 고르세요.', ptTimeBad: '시작 시각은 00:00~23:59 사이로 적으세요.', ptPlaceBad: '장소는 100자 이하로, 줄바꿈 없이 적으세요.',
    ptErr: {
      net: '연결이 끊겨 저장하지 못했습니다. 연결을 확인하고 다시 누르세요.',
      perm: '발표 일시·장소는 이 건의 담당 영업·영업팀장·영업부장만 고칠 수 있습니다.',
      gone: '이 건을 찾을 수 없습니다. 목록에서 다시 여세요.',
      dateNeed: '발표 일자를 고르세요. 처음 저장할 때는 날짜가 꼭 있어야 합니다.', tbd: '발표 일자는 미정으로 둘 수 없습니다.',
      ui: '화면을 새로 고친 뒤 다시 시도하세요.',
      stale: '다른 곳에서 먼저 고쳤습니다. 최신 값을 불러왔으니 적은 값을 확인하고 다시 저장하세요.',
      changed: '이 건의 상태가 바뀌었습니다. 화면을 새로 읽었으니 확인하고 다시 저장하세요.',
      closed: '끝난 건이라 고칠 수 없습니다.',
      nonTarget: '제안발표(PT)가 비대상이라 고칠 수 없습니다. 제안 준비 현황에서 PT 칸을 확인하세요.',
    },
    // 12-20 PT 담당자(선택) 구획 — design-reviewer 2026-12-20_2137 ①④. 본문에 안내 문장은 두지 않는다(한도 문구는 누를 때 오류 줄로만).
    ptoHead: 'PT 담당자 (선택)', ptoMax: 10, ptoCount: function (n, max) { return n + ' / ' + max + '명'; }, ptoEmpty: 'PT 담당자가 없습니다.',
    ptoNoName: '(이름 없음)', ptoOpen: '+ 담당자 추가', ptoDel: '빼기', ptoCap: 'PT 담당자', ptoColOrg: '소속', ptoColName: '이름', ptoColAct: '동작',
    ptoFull: 'PT 담당자는 한 건에 최대 10명입니다. 먼저 한 명을 빼세요.', ptoUnknown: 'PT 담당자를 불러오지 못했습니다.',
    ptoAdded: function (n) { return n + '명을 PT 담당자로 추가했습니다.'; }, ptoSame: '고른 직원은 이미 PT 담당자입니다.',
    ptoRemoved: function (name) { return name + ' 님을 PT 담당자에서 뺐습니다.'; }, ptoDelLbl: function (name) { return name + ' 빼기'; },
    ptoErr: {
      badTarget: '추가하지 못했습니다. 고른 직원 중 지금은 고를 수 없는 사람(퇴직·잠금 등)이 있습니다. 명단을 새로 불러왔으니 오른쪽 명단을 확인하고 다시 누르세요.',
      tooMany: '추가하지 못했습니다. PT 담당자는 한 건에 최대 10명입니다. 오른쪽 명단을 줄이거나 먼저 기존 담당자를 빼세요.',
      changed: '저장하지 못했습니다. 그 사이 이 건의 상태가 바뀌었습니다. 화면을 새로 읽었으니 확인한 뒤 다시 하세요.',
      closed: '끝난 건이라 PT 담당자를 바꿀 수 없습니다.',
      nonTarget: '제안발표(PT)가 비대상이라 PT 담당자를 바꿀 수 없습니다. 제안 준비 현황에서 PT 칸을 확인하세요.',
      perm: 'PT 담당자는 이 건의 담당 영업만 바꿀 수 있습니다.',
      gone: '이미 빠진 담당자입니다. 명단을 새로 읽었습니다.', notFound: '이 건을 찾을 수 없습니다. 목록에서 다시 여세요.',
      badValue: '명단을 확인하지 못했습니다. 창을 닫았다가 다시 열어 고르세요.',
      ui: '화면을 새로 고친 뒤 다시 시도하세요.', login: '로그인이 풀렸습니다. 다시 로그인한 뒤 누르세요.',
      net: '연결이 끊겨 저장하지 못했습니다. 연결을 확인하고 다시 누르세요.',
      openFail: '담당자 명단을 불러오지 못했습니다. 잠시 뒤 다시 누르세요.',
    },
    // [제안 준비완료]로 영업팀장 확인을 요청한다.
    subGo: '제안 준비완료', subBusy: '제출하는 중…', subCancel: '요청 취소',
    subNot: '아직 제출하지 않았습니다.', subDone: function (d) { return d ? '제출함 · ' + d : '제출함'; }, subPend: '영업팀장 확인 대기',
    subOk: '영업팀장 확인을 올렸습니다.', subCancelOk: '제출 요청을 취소했습니다.',
    subFail: '제출하지 못했습니다. 아래 과정을 먼저 끝내세요.', subFailGeneric: '제출하지 못했습니다. 끝나지 않은 과정이 있습니다. 화면을 새로 고쳐 확인하세요.',
    subErrWatchGoal: '관심 기관 건은 목표 기관이 된 뒤에 제안 준비완료를 올릴 수 있습니다. 목표 기관 결재를 요청하고, 승인되면 [제안 준비완료]를 다시 누르세요.',   // 팝업을 못 열 때만 쓰는 상태 줄(NEXT 179)
    subErrPerm: '제출은 이 건의 담당 영업만 할 수 있습니다.', subErrGone: '이 건의 제출 상태가 바뀌었습니다. 화면을 새로 고쳐 확인하세요.',
    subErr400: '제출하지 못했습니다. 화면을 새로 고쳐 다시 시도하세요.', subErrNet: '연결이 끊겨 제출하지 못했습니다. 연결을 확인하고 다시 누르세요.',
  };
  function dayOf(iso) { const m = /^(\d{4}-\d{2}-\d{2})/.exec(str(iso)); return m ? m[1] : ''; }
  // 제안서 담당자 수. pa = prep.js의 S.pa(배정 상자 현황). 목록을 못 받았으면 -1(영업 담당을 세는 설정이면 영업 담당 수).
  pt.assignCount = function (pa, sales, view) {
    const d = pa && pa.assign && pa.assign.state === 'ok' && pa.assign.d && Array.isArray(pa.assign.d.assignees) ? pa.assign.d : null;
    const sl = sales && view && Array.isArray(view.assignees) ? view.assignees.filter(function (a) { return a && str(a.name); }).length : 0;
    if (!d) return sl > 0 ? sl : -1;
    return d.assignees.length + sl;
  };
  // 제안서 확정본(서버가 view.proposal_final 배열로 줌, 행 = name·kind·approved_at·approver_name·task_id). 확정본 연계 원천은 이 한 함수만 본다.
  pt.proposalFinalOf = function (view) {
    const a = view && view.proposal_final;
    if (view && view.proposal_final_state === 'unknown') return { state: 'unknown', list: [] };   // 서버가 파일 목록을 못 읽었다 = '아직 없음'이 아니라 '확인할 수 없음'(12-07 서버 proposal_final_state)
    return Array.isArray(a) ? { state: 'ok', list: a.filter(function (x) { return x && typeof x === 'object'; }) } : { state: 'unknown', list: [] };
  };
  // 발표 일시·장소(서버 계약 view.presentation { date 'yyyy-MM-dd'|null, start_time 'HH:mm'|null, place|null } — 읽기만, 입력·저장은 일정관리가 맡는다)
  // 서버가 못 읽었거나(presentation 이 null·없음, presentation_state 'unknown') 열람 허가 경로면 state 'unknown'. at = 화면 표시용 '날짜[ 시간]'.
  pt.ptInfoOf = function (view) {
    const p = view && view.presentation;
    if (!p || typeof p !== 'object' || view.presentation_state === 'unknown') return { state: 'unknown', date: '', start_time: '', hm: '', place: '', at: '', rev: 0, planRev: 0, canEdit: false };
    const date = dayOf(p.date), hm = /^(\d{2}:\d{2})/.exec(str(p.start_time).trim()), time = date && hm ? hm[1] : '';
    // hm = 날짜와 상관없이 서버 시각(입력 칸용) · rev/planRev = 저장 때 되돌려 보내는 개정 번호 · canEdit = 서버 can_edit_presentation(12-11)
    return { state: 'ok', date: date, start_time: time, hm: hm ? hm[1] : '', place: str(p.place).trim(), at: date ? date + (time ? ' ' + time : '') : '',
      rev: Number(p.base_rev) || 0, planRev: Number(p.plan_base_rev) || 0, canEdit: view.can_edit_presentation === true };
  };
  // 발표 일시·장소 저장 본문(PUT …/prep/presentation, 서버 계약 backend-dev 2026-12-11_0219 4절). vals = { date, time, place }(칸 값) → { err, focus } | { body }.
  // 시각·장소는 항상 둘 다 보낸다(한쪽만 보내면 다른 쪽이 비워진다). 날짜가 그대로면 plan_base_rev·plan_date를 함께 생략. tbd(미정)는 보내지 않는다.
  pt.ptSaveBody = function (info, vals) {
    const K = T.p4, p = info || {}, v = vals || {};
    const date = str(v.date).trim(), time = str(v.time).trim(), place = str(v.place).trim();
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) return { err: K.ptDateNeed, focus: '#pt-date' };
    if (time && !/^([01]\d|2[0-3]):[0-5]\d$/.test(time)) return { err: K.ptTimeBad, focus: '#pt-time-h' };
    if (place.length > K.ptPlaceMax || /[\u0000-\u001f\u007f]/.test(place)) return { err: K.ptPlaceBad, focus: '#pt-place' };
    const body = { base_rev: p.rev || 0, start_time: time, place: place };
    if (date !== p.date) { body.plan_base_rev = p.planRev || 0; body.plan_date = date; }
    return { body: body };
  };
  // 칸 값이 저장값과 다른가([저장] 강조·'저장하지 않은 변경')
  pt.ptDirty = function (info, vals) {
    const p = info || {}, v = vals || {};
    return str(v.date).trim() !== str(p.date) || str(v.time).trim() !== str(p.hm) || str(v.place).trim() !== str(p.place);
  };
  pt.ptErrText = function (status, code) {
    const E = T.p4.ptErr, st = Number(status) || 0, c = str(code);
    if (!st || st >= 500) return E.net;
    if (st === 403) return E.perm;
    if (st === 404) return E.gone;
    if (st === 400) return c === 'BAD_TIME' ? T.p4.ptTimeBad : c === 'BAD_PLACE' ? T.p4.ptPlaceBad : c === 'DATE_REQUIRED' ? E.dateNeed : c === 'TBD_NOT_ALLOWED' ? E.tbd : c === 'UI_ID_REQUIRED' ? E.ui : '저장하지 못했습니다 (400). ' + E.ui;
    if (st === 409) return c === 'STALE_EVENT' || c === 'STALE_PLAN' ? E.stale : c === 'STATE_CHANGED' ? E.changed : c === 'CASE_CLOSED' ? E.closed : c === 'STAGE_NON_TARGET' ? E.nonTarget : '저장하지 못했습니다 (409). ' + E.ui;
    return '저장하지 못했습니다 (' + st + '). ' + E.ui;
  };
  pt.ptErrReload = function (status) { return [403, 404, 409].indexOf(Number(status)) >= 0; };   // 상태·권한·개정이 바뀐 오류는 상세를 다시 읽는다
  // PT 담당자(12-20): 상세 응답 pt_owners[{emp_no,name,org_label}]·pt_owners_state·can_edit_pt_owners → { state: 'none'|'unknown'|'ok', list, canEdit }.
  // 'none' = 구획을 그리지 않는다(허가 열람 pt_owners null · 서버가 키를 주지 않음). 'unknown' = 서버가 못 읽음(0명으로 오독 금지). emp_no는 가려져 빈 값일 수 있다.
  pt.ptoInfoOf = function (view) {
    const v = view && typeof view === 'object' ? view : {};
    if (v.pt_owners_state === 'unknown') return { state: 'unknown', list: [], canEdit: false };
    if (!Array.isArray(v.pt_owners)) return { state: 'none', list: [], canEdit: false };
    // 이름이 비어도 줄·인원에 센다(서버 상한 10명과 맞춘다) — '(이름 없음)'으로 그린다.
    const list = v.pt_owners.filter(function (x) { return x && typeof x === 'object'; }).map(function (x) { return { emp_no: str(x.emp_no), name: str(x.name) || T.p4.ptoNoName, org_label: str(x.org_label) }; });
    return { state: 'ok', list: list, canEdit: v.can_edit_pt_owners === true };
  };
  // PT 담당자 오류 → { text, to: 'dlg'(창 오류 줄)|'sec'(구획 오류 줄), reload(상세를 다시 읽는다), refetch=창 명단을 다시 받는다, note(오류색 없이 상태 줄에) }.
  // where = 'open'(창 열기 GET) | 'add' | 'del'. 서버 문장은 쓰지 않는다(403의 '담당자만'은 제안서 담당자와 헷갈려 화면 문구로 덮는다).
  pt.ptoErr = function (status, code, where) {
    const E = T.p4.ptoErr, st = Number(status) || 0, c = str(code), dlg = where === 'add';
    const mk = function (text, to, o) { return Object.assign({ text: text, to: to, reload: false, refetch: false, note: false }, o || {}); };
    const here = function (text, o) { return mk(text, dlg ? 'dlg' : 'sec', o); };
    if (where === 'open') return mk(st === 403 ? E.perm : st === 401 ? E.login : E.openFail, 'sec');
    if (!st || st >= 500) return here(E.net);
    if (st === 401) return here(E.login);
    if (st === 403) return mk(E.perm, 'sec', { reload: true });
    if (st === 404) return where === 'del' ? mk(E.gone, 'sec', { reload: true, note: true }) : mk(E.notFound, 'sec', { reload: true });
    if (st === 400) return c === 'BAD_TARGET' && dlg ? mk(E.badTarget, 'dlg', { refetch: true }) : here(c === 'BAD_VALUE' ? E.badValue : E.ui);
    if (st === 409) {
      if (c === 'TOO_MANY') return here(E.tooMany);
      return mk(c === 'CASE_CLOSED' ? E.closed : c === 'STAGE_NON_TARGET' ? E.nonTarget : E.changed, 'sec', { reload: true });
    }
    return here(E.ui);
  };
  // 제출 마감일(제안서 단계의 목표일: GET …/prep/plan-dates 의 steps[PROPOSAL]). pd = prep.js의 S.pd { state, d, busy, err }
  pt.planDueOf = function (pd) {
    const p = pd && typeof pd === 'object' ? pd : {};
    const base = { busy: !!p.busy, err: str(p.err) };
    if (p.state === 'ok' && p.d && typeof p.d === 'object') {
      const st = arr(p.d.steps).filter(function (x) { return x && x.step_cd === 'PROPOSAL'; })[0];
      if (st) return Object.assign(base, { state: 'ok', date: str(st.plan_date).slice(0, 10), rev: Number(st.rev_no) || 0, canEdit: p.d.can_edit === true });
    }
    return Object.assign(base, { state: p.state === 'loading' ? 'loading' : 'unknown', date: '', rev: 0, canEdit: false });
  };
  // 제안서 공고 마감일(12-16): 직접 입력 > 공고 상태 기록 > 공고 자료. 서버가 effective_date·effective_basis(manual|record|notice)를 주고, 없으면(옛 응답) 같은 순서로 센다.
  // 공고 자료가 있어도 직접 입력할 수 있다(can_edit). 직접 입력이 있으면 can_clear — [공고 값으로 돌아가기]는 plan_date:null을 보낸다.
  pt.finalDueOf = function (pd, row) {
    const d = pd && pd.state === 'ok' && pd.d;
    const final = d && d.final_submit_due;
    const proposal = row && row.proposal_prep;
    const notice = dayOf(final ? final.notice_date : proposal && proposal.submit && proposal.submit.due_notice);
    const manual = final ? dayOf(final.plan_date) : '';
    const record = final ? dayOf(final.record_date) : '';
    const eff = final ? dayOf(final.effective_date) : '';
    const b0 = final ? str(final.effective_basis) : '';
    const date = eff || manual || record || notice;
    const basis = !date ? '' : (b0 === 'manual' || b0 === 'record' || b0 === 'notice') && eff ? b0 : manual ? 'manual' : record ? 'record' : 'notice';
    return { date: date, notice: notice, record: record, manual: manual, basis: basis, differs: !!notice && !!date && notice !== date,
      rev: final ? Number(final.rev_no) || 0 : 0,
      canEdit: !!final && final.can_edit === true && !(row && row.ended),
      canClear: !!final && final.can_clear === true && !(row && row.ended),
      busy: !!(pd && pd.busy), err: str(pd && pd.finalErr) };
  };
  // 필수 제출서류 { m(필수 수), n(준비된 수) } | null. 살아 있는 목록(S.sd)이 있으면 그 값, 없으면 현황 줄의 서버 칸.
  pt.docsOf = function (x) {
    const sd = x && x.sd;
    if (sd && sd.state === 'ok' && sd.d) { const mdl = pt.sdModel(sd.d); return { m: mdl.req.m, n: mdl.req.n }; }
    const c = x && x.row && x.row.cells && x.row.cells.SUBMIT_DOCS;
    if (c && typeof c === 'object' && c.docs_required != null && c.docs_ready != null) return { m: Number(c.docs_required) || 0, n: Number(c.docs_ready) || 0 };
    return null;
  };
  // 품의 자료(PROP_APPR 유효 파일) 수. 첨부 목록을 못 받았으면 -1.
  pt.apprCount = function (attach) {
    if (!Array.isArray(attach)) return -1;
    return attach.filter(function (r) { return r && r.valid && r.task_cd === pt.PREP4.apprKind; }).length;
  };
  // o = { pa, pd, sd, row, marks, attach } → prep.js paintCase가 view.prep4에 적는다
  // 서버 상세 숫자(12-07): proposal_assignee_count·prop_appr_count(int|null)·proposal_due(문자열|null). number·문자열이면 그 값, 키가 없으면(undefined = 옛 서버) 기존 방식.
  // 화면에서 방금 읽은 살아 있는 값(배정 상자·첨부 목록·plan-dates)이 있으면 그 값이 먼저다 — 배정·업로드·저장 뒤 상세를 다시 받기 전의 낡은 서버 숫자를 피한다.
  function cnt0(n) { return typeof n === 'number' && isFinite(n) && n >= 0 ? Math.floor(n) : -1; }
  pt.prep4Facts = function (view, o) {
    const x = o || {}, v = view && typeof view === 'object' ? view : {};
    const liveAsg = pt.assignCount(x.pa, pt.PREP4.salesCounts, view), liveAppr = pt.apprCount(x.attach);
    let due = pt.planDueOf(x.pd);
    if (due.state !== 'ok') {
      if (typeof v.proposal_due === 'string' && dayOf(v.proposal_due)) due = Object.assign({}, due, { state: 'ok', date: dayOf(v.proposal_due), rev: 0, canEdit: false });
      else if (v.proposal_due === null && v.view_basis !== 'PROPOSAL_GRANT_PREP') due = Object.assign({}, due, { state: 'ok', date: '', rev: 0, canEdit: false });   // 서버가 '정하지 않음'으로 답함(허가 열람의 null은 값 없음이라 제외)
    }
    // 공고 마감일(제안서 공식 제출 마감, 12-15 1단계 완료 조건): 상세 plan-dates의 final_submit_due·현황 줄의 공고 일자. 어느 쪽도 못 읽었으면 모름(null)
    const fd = pt.finalDueOf(x.pd, x.row), finOk = !!(x.pd && x.pd.state === 'ok' && x.pd.d) || !!fd.date;
    return { asg: liveAsg >= 0 ? liveAsg : cnt0(v.proposal_assignee_count), due: due, finalDue: finOk ? fd.date : null, docs: pt.docsOf(x), apprN: liveAppr >= 0 ? liveAppr : cnt0(v.prop_appr_count),
      ptMark: pt.cellState(x.row, 'PT', x.marks).mark };
  };
  // 새 4단계의 완료 조건 → [{ label, text, done }]. 줄 글자는 design-reviewer 1114.
  pt.p4Checks = function (s, view) {
    const K = T.p4, f = view && view.prep4 && typeof view.prep4 === 'object' ? view.prep4 : {};
    const known = function (n) { return typeof n === 'number' && n >= 0; };
    switch (s && s.id) {
      case 'PREP_PLAN': {
        const asg = known(f.asg) ? f.asg : -1, due = f.due && f.due.state === 'ok' ? f.due : null;
        const fin = typeof f.finalDue === 'string' ? f.finalDue : null, hasDue = !!(due && due.date);
        // 완료 = 제안서 작성기한 ∧ 공고 마감일(배정은 선택 — 사용자 12-15, docs/화면규칙/00_업무흐름.md:66). 서버 Prep4Stages.plan과 같은 규칙.
        return [{ label: K.asgLbl, text: asg < 0 ? K.unknown : asg > 0 ? K.asgN(asg) : K.asgNone, done: asg > 0, opt: true },
          { label: K.dueLbl, text: !due ? K.unknown : due.date ? due.date : K.dueNone, done: hasDue },
          { label: K.noticeDueLbl, text: fin === null ? K.unknown : fin ? fin : hasDue ? K.noticeDueOnlyPlan : K.finalDueNone, done: !!fin }];
      }
      case 'PREP_WRITE': {
        const fin = pt.proposalFinalOf(view), nf = fin.list.length, dm = f.docs && typeof f.docs === 'object' ? f.docs : null;
        const docsDone = !!dm && dm.m > 0 && dm.n >= dm.m;
        return [{ label: K.finalLbl, text: fin.state !== 'ok' ? K.unknown : nf ? K.finalN(nf) : K.finalNone, done: fin.state === 'ok' && nf > 0 },
          { label: K.docsLbl, text: !dm ? K.unknown : dm.m < 1 ? K.docsNone : docsDone ? K.docsAll(dm.m) : K.docsSome(dm.m, dm.n), done: docsDone }];
      }
      case 'PREP_APPR': {
        const n = known(f.apprN) ? f.apprN : -1;
        return [{ label: K.apprLbl, text: n < 0 ? K.unknown : n > 0 ? K.apprN(n) : K.apprNone, done: n >= pt.PREP4.apprMin && n > 0 }];
      }
      case 'PT': {
        const p = pt.ptInfoOf(view), marked = str(f.ptMark) === 'DONE', both = p.state === 'ok' && !!p.date && !!p.hm && !!p.place;   // 완료 = 날짜 + 시각 + 장소(사용자 12-11: 시각도 필수)
        const need = [!p.date && K.ptDate, !p.hm && K.ptTime, !p.place && K.ptWhere].filter(Boolean);
        const text = both ? p.at + ' · ' + p.place : marked ? K.ptMarked : p.state !== 'ok' ? K.unknown : need.length === 3 ? K.ptNone
          : p.date && p.hm ? K.ptAtOnly : !p.date && !p.hm && p.place ? K.ptPlaceOnly : K.ptNeed(need);
        return [{ label: K.ptLbl, text: text, done: both || marked }];
      }
      default: return [];
    }
  };
  pt.p4All = function (checks) { const need = arr(checks).filter(function (c) { return !c.opt; }); return need.length > 0 && need.every(function (c) { return c.done; }); };   // opt(선택) 줄은 끝남에 세지 않는다(사용자 12-15)
  pt.p4Done = function (s, view) { return pt.p4All(pt.p4Checks(s, view)); };

  // ════════════════════════════════════════════════════════════════
  // 5·6·7단계(가격결정위원회·출연금심의위원회·이사회) — NEXT 143 단계 5, design-reviewer 2026-12-04_0928_a13a58ac.
  // 판정의 정본은 서버 view.stages[x]다 — 화면은 다시 계산하지 않는다(J2). 단계 번호·전체 수는 문구·코드에 쓰지 않는다(J19).
  // 금리 승인(RATE_PRE)도 이 묶음이 위원회와 같은 4구획으로 그린다(사용자 12-06, 2026-12-06_2307 design-reviewer) — 다른 점(승인일자 '미정' 없음·구획 4는 승인 문서만)은 pt.isRatePre와 G.rt로 가른다.
  // ════════════════════════════════════════════════════════════════
  function josaOf(label, withB, without) { return prep.josa(str(label).replace(/\s*\([^)]*\)\s*$/, ''), withB, without); }
  const G = {
    hold: { lead: '대상여부', TARGET: '대상', NON_TARGET: '비대상', UNKNOWN: '확인 필요' },
    noStage: '이 단계의 상태를 불러오지 못했습니다. [← 제안 준비 현황으로] 돌아가 다시 여세요.',
    // rate = 금리 승인(RATE_PRE): '여는지·열지'는 회의에만 맞아 '받는지·받지'로 바꾼다(design 12-06 4절)
    unknownGuide: function (meet, rate) { return '이 건에서 ' + meet + josaOf(meet, '을', '를') + (rate ? ' 받는지' : ' 여는지') + ' 고르세요. 대상을 고르면 아래에 구획 1이 열리고, 비대상을 고르면 이 단계는 닫힙니다.'; },
    closedLine: function (meet, rate) { return '이 건에서 ' + meet + josaOf(meet, '을', '를') + (rate ? ' 받지 않습니다.' : ' 열지 않습니다.'); },
    closedCells: function (n) { return '제안 준비 현황 표의 부서별 칸 ' + n + '개도 비대상으로 보입니다.'; },
    closedWho: function (who, at) { return '비대상으로 바꾼 사람: ' + who + (at ? ' · ' + at : ''); },
    closedBack: '나중에 대상으로 바꾸면 전에 적은 구획 기록이 그대로 돌아옵니다.',
    // 12-07: 완료 때 상단 줄 '완료로 표시됨 / 꼭 끝낼 구획 k개를 모두 끝내고 [다음]을 눌렀습니다.'(G.doneLine)를 체크 목록 아래 한 줄(G.ck.allDone)로 바꿨다.
    doneLegacy: '예전 체크로 완료 처리된 건입니다. 구획 기록은 비어 있을 수 있습니다.',
    lastSave: function (who, at) { return '마지막 저장: ' + [at, who].filter(Boolean).join(' '); },
    // '완료 표시 뒤 다시 열린 구획이 있습니다' 안내 묶음(staleHead/staleTail)은 위원회(12-06)에 이어 이사회(12-07)에서도 뺐다. 왼쪽 목록 낭독(progress)은 그대로.
    progress: function (k, n) { return '꼭 끝낼 구획 ' + k + '개 중 ' + n + '개 끝남'; },
    none: '이 위원회에는 없음',
    opt: '선택',
    pending: '아직 끝나지 않음',
    secDirty: '변경사항 있음',   // 접힌 구획 머리(위원회, 사용자 12-06 — 구획은 한 번에 하나만 펼치고, 접혀도 적던 값은 남긴다)
    // 완료 조건 목록(사용자 12-06, design-reviewer 2026-12-06_0107 4·6-①) — 위원회 5·6단계부터. 끝남·남음은 서버 sections, 값 글자는 meeting·sheets로 만든다.
    // 상시 안내 문장(완료 조건 문장·구획 안내)은 화면에서 뺐다 — 원문은 docs/화면규칙/제안 준비 현황 - 기관 상세.md '화면 안내문 원문 보관'.
    ck: {
      group: function (k, n) { return '완료 조건, 꼭 끝낼 ' + k + '개 중 ' + n + '개 끝남'; },
      srDone: ' (끝남)', srOpen: ' (아직 안 끝남)',
      allDone: '체크표시 모두 완료됨 (*필수 항목)',   // 필수가 모두 끝난 완료 상태에서만 목록 아래에 한 줄(사용자 12-07)
      dateLabel: '개최일자', done: '끝남', dateNone: '적지 않음',
      // 이사회 필수 구획 1·2·5(사용자 12-07 — 5 개최 결과 확인 안에 결과 등록과 부서별 확인이 함께 있다)
      bd: {
        matOk: function (n) { return n ? '숫자 확인함(버전 ' + n + ')' : '숫자 확인함'; }, matStale: '확인 뒤 자료가 바뀜, 다시 확인', matNone: '숫자 확인 전',
        // 결과 등록은 구획 5, 부서별 확인은 구획 2에 표시한다.
        resOk: '결과 등록함', resNone: '결과 등록 전',
        cellsOk: '부서별 확인 완료', cellsNone: '부서별 확인 전', cellsPart: function (t, k) { return '부서별 확인 ' + t + '칸 중 ' + k + '칸'; },
      },
      shNone: '만든 승인안 없음',
      shRows: { RATE: '기준·가산금리를 모두 적은 줄 없음', AMOUNT: '금액을 적은 줄 없음' },
      shOk: { RATE: function (s, r) { return '승인안 ' + s + '개, 기준·가산금리를 적은 줄 ' + r + '개'; }, AMOUNT: function (s, r) { return '승인안 ' + s + '개, 금액을 적은 줄 ' + r + '개'; } },
    },
    // [다음] '아직 끝나지 않은 곳' 창(사용자 12-06, design-reviewer 2026-12-06_0107 4·6-③) — 위원회만. 단추 [닫기](첫 커서)·[완료 없이 넘어가기] 둘 다 보통 단추.
    ask: {
      body: function (cur) { return '\'' + cur + '\'' + josaOf(cur, '을', '를') + ' 완료로 표시하려면 아래를 채우세요. 지금 넘어가면 이 단계는 완료로 표시되지 않습니다.'; },
      bodyDone: function (cur) { return '\'' + cur + '\'에 저장하지 않은 변경이 있습니다. 아래를 [저장]하지 않고 넘어가면 반영되지 않습니다.'; },
      list: '끝나지 않은 곳',
      dateNone: '개최 예정일을 적지 않았습니다.',
      dateTbd: '\'미정\'으로 저장돼 있습니다. 날짜가 정해지면 적고 [저장]을 누르세요.',
      // 날짜 초안은 단계를 옮기면 버려진다(prep.putBoardDraft가 건|단계가 다르면 버림) — 그래서 사라진다고 말한다. 승인안 초안은 건을 떠나기 전까지 남는다.
      dateDirty: '변경사항이 있습니다. 저장하지 않고 넘어가면 사라집니다.',
      shNone: { RATE: '만든 승인안이 없습니다. [항목 추가]로 상품마다 하나씩 만드세요.', AMOUNT: '만든 승인안이 없습니다. [항목 추가]로 항목마다 하나씩 만드세요.' },
      shRows: { RATE: '기준금리(A)와 가산금리(B)를 모두 적은 줄이 없습니다.', AMOUNT: '금액을 적은 줄이 없습니다.' },
      shDirty: '변경사항이 있습니다. [저장]을 누르세요.',
      other: '아직 끝나지 않았습니다.',
      // 이사회(사용자 12-07): 구획 안 상시 안내를 이 창 줄로 옮겼다. 줄 이름은 구획 번호·이름, 글은 무엇이 비었는지.
      bdDateNone: '개최 예정일을 적지 않았습니다. 일정 전이면 \'미정\'에 체크하고 [저장]을 누르세요.',   // 옛 C4 창 안내 '일정 전이면 1 이사회 개최일자에서 미정에 체크해 두세요'를 이어받는다
      bdMat: '수익성 분석표에서 옮겨 온 숫자를 원본과 맞춰 본 뒤 [확인]을 누르세요.',
      bdMatStale: '확인한 뒤 이사회 자료가 바뀌었습니다. 바뀐 숫자를 보고 다시 [확인]을 누르세요.',
      bdResult: '의결 결과(가결·부결)를 등록하지 않았습니다.',
      bdCells: '부서별 칸을 모두 기록하지 않았습니다.',
    },
    block: {
      BOARD_DOC_DRAFT: '작성 중인 이사회 자료가 있어 비대상으로 바꿀 수 없습니다. 이 건에서 이사회를 열지 않는다면 이사회 자료 작성 화면에서 그 자료를 먼저 정리하세요.',
      BOARD_DOC_IN_FLIGHT: '제출했거나 확정된 이사회 자료가 있어 비대상으로 바꿀 수 없습니다.',
      BOARD_DOC_DONE: '이사회 자료 과제가 완료되어 비대상으로 바꿀 수 없습니다.',
      COMMITTEE_RESULT_SET: '가결·부결 결과가 등록돼 있어 비대상으로 바꿀 수 없습니다. 결과를 지운 뒤 바꾸세요.',
      SHEETS_EXIST: '승인안이 있어 비대상으로 바꿀 수 없습니다. 승인안을 모두 삭제한 뒤 바꾸세요.',
      RATE_DOC_EXISTS: '담당자 파일이 있어 비대상으로 바꿀 수 없습니다. 3 담당자 파일 등록에서 파일을 모두 지운 뒤 바꾸세요.',   // 금리 승인(RATE_PRE)
    },
    blockDefault: '지금은 비대상으로 바꿀 수 없습니다.',
    // 12-15 서버: 이사회 자료가 결재 중(SUBMITTED)이면 개최일·시작 시간·일정 등록이 409 BOARD_DOC_IN_FLIGHT. 비대상 전환(hold)은 G.block 문구를 그대로 쓴다.
    dateInFlight: '이사회 자료가 결재 중이라 개최일·시간을 바꿀 수 없습니다. 결재를 회수한 뒤 고치세요.',
    noUnknown: '결과·승인안·자료 확인·완료 기록이 있어 확인 필요로 되돌릴 수 없습니다.',
    planLocked: '결재 중이거나 제안서 작성으로 넘어간 건이라 이사회 개최 여부를 바꿀 수 없습니다.',
    secBoard: { date: '이사회 개최일자', doc: '이사회 자료 준비', add: '이사회 추가 자료 등록', script: '이사회 발표 자료 생성', result: '개최 결과 확인' },
    // 위원회 4구획(사용자 12-05): 1 개최일자 → 2 승인안(가격결정위원회 금리·출연금심의위원회 금액) → 3 담당자 파일 등록 → 4 개최 결과 확인
    secCommittee: function (meet, sk, rate) { return { date: rate ? G.rt.sec.date : meet + ' 개최일자', sheet: G.sh.secTitle[shk(sk)], add: '담당자 파일 등록', result: rate ? G.rt.sec.result : '개최 결과 확인' }; },
    errSec: { date: '1 개최일자', mat_check: '2 이사회 자료 준비', sheet: '2 승인안', result: '5 개최 결과 확인', cells: '2 이사회 자료 준비(부서별 확인)' },
    date: {
      label: '개최 예정일', heldLabel: '개최일', tbd: '미정', save: '저장',
      ariaSave: function (meet) { return meet + ' 개최일자 저장'; },
      cal: '달력',
      ariaCal: function (meet) { return meet + ' 개최일자 달력 열기'; },
      needInput: '날짜를 적거나 \'미정\'에 체크하세요.',
      locked: '결과를 등록한 뒤에는 개최일을 결과 등록의 실제 개최일에서 고칩니다.',
      time: '시작 시각', timeBad: '시작 시각을 시와 분 모두 고르세요.', timeNeedDate: '개최일자를 먼저 저장해 주세요.', liveTime: '시작 시각을 저장했습니다.',
    },
    mat: {
      btn: '확인',
      aria: function (n) { return '이사회 자료 숫자 확인(버전 ' + n + ')'; },
      sumOk: function (n, confirmed) { return '숫자 확인함(버전 ' + n + '), 팀장 확정 ' + (confirmed ? '됨' : '전'); },
      stale: function (n) { return '확인 뒤 이사회 자료가 바뀜(버전 ' + n + ') — 다시 확인하세요'; },
      noSaved: '저장한 이사회 자료가 없어 아직 확인할 수 없습니다. 이사회 자료 작성에서 먼저 저장하세요.',
    },
    cm: {   // 4 개최 결과 확인(선택, 사용자 12-05 — 날짜 입력 없음, 개최일은 구획 1이 정본)
      resLabel: '의결 결과', pass: '가결', rej: '부결', agenda: '의안번호', agendaPh: '제2026-12호',
      save: '결과 등록', clear: '결과 지우기', none: '등록한 결과 없음',
      ariaSave: function (meet) { return meet + ' 결과 등록'; },
      ariaClear: function (meet) { return meet + ' 결과 지우기'; },
      resNeed: '의결 결과(가결·부결)를 고르세요.',
    },
    c1Title: function (meet) { return meet + ' 비대상'; },
    c1Body: function (meet) { return '이 건에서 ' + meet + josaOf(meet, '을', '를') + ' 열지 않는 것으로 기록합니다. 이 단계가 닫히고, 나중에 대상으로 바꾸면 적어 둔 기록이 돌아옵니다.'; },
    c1Go: '비대상으로 바꾸기',
    c2Body: function (cur, nxt) { return '\'' + cur + '\'' + josaOf(cur, '을', '를') + ' 완료로 표시하고 \'' + nxt + '\' 단계로 넘어갑니다. 누가·언제 완료했는지 남습니다.'; },
    c2Go: '완료하고 넘어가기',
    c3List: function (names) { return '아직 끝내지 않은 구획: ' + names.join(', ') + '.'; },
    c3Go: '완료 없이 넘어가기',
    c4Note: '일정 전이면 \'1 이사회 개최일자\'에서 \'미정\'에 체크해 두세요. 적지 않아도 다음 단계로 넘어갈 수 있지만 완료로 표시되지 않습니다.',
    live: {
      hold: function (meet, v, rate) { const w = G.hold[v] || ''; return meet + ' 대상여부를 ' + w + josaOf(w, '으로', '로') + ' 저장했습니다.' + (v === 'TARGET' ? (rate ? G.rt.live.holdTail : ' 구획 1 개최일자가 열렸습니다.') : ''); },
      date: function (nextName) { return '개최일자를 저장했습니다. ' + nextName + josaOf(nextName, '이', '가') + ' 열렸습니다.'; },
      dateOnly: '개최일자를 저장했습니다.',
      mat: function (n) { return '이사회 자료 숫자를 확인했습니다(버전 ' + n + ').'; },
      result: function (meet, name) { return meet + ' 결과를 ' + name + '로 등록했습니다.'; },
      cleared: '결과를 지웠습니다.',
      done: function (label) { return label + josaOf(label, '을', '를') + ' 완료로 표시했습니다.'; },
      same: '바뀐 것이 없습니다.',
    },
    err: {
      ui: '저장하지 못했습니다. 화면을 새로 고친 뒤 다시 누르세요.',
      stale: '그사이 다른 담당자가 이 단계를 바꿨습니다. 최신 내용을 불러왔으니 다시 확인하세요.',
      stateChanged: '건 상태가 바뀌어 저장하지 못했습니다. 최신 내용을 불러왔습니다.',
      closed: '끝난 건이라 바꿀 수 없습니다.',
      holdUnknown: '먼저 대상여부에서 \'대상\'을 고르세요.',
      nonTarget: '비대상인 단계라 저장하지 않았습니다. 대상으로 바꾼 뒤 다시 하세요.',
      resultSet: '결과를 등록한 뒤에는 개최일을 여기서 바꾸지 않습니다. 결과 등록의 실제 개최일에서 고치세요.',
      meetDate: '실제 개최일을 적어야 결과를 등록할 수 있습니다.',
      meetDateCm: '개최일자를 먼저 적어야 결과를 등록할 수 있습니다. 1 개최일자에서 날짜를 저장하세요.',   // 위원회 RESULT_SET·MEETING_DATE_REQUIRED(결과 등록에 날짜 칸 없음 — design 12-05 P2-1)
      badDate: '날짜를 다시 확인하세요(예: 2026-12-18).',
      agenda: '의안번호는 30자까지, 줄바꿈 없이 적습니다.',
      pii: '의안번호에 주민등록번호처럼 개인정보로 보이는 값이 있어 저장하지 않았습니다. 그 부분을 지우고 다시 저장하세요.',
      badMat: '이 건의 지금 이사회 자료가 아니라 확인하지 못했습니다. 최신 내용을 불러왔습니다.',
      staleMat: '그사이 이사회 자료가 새 버전으로 바뀌었습니다. 바뀐 숫자를 보고 다시 [확인]을 누르세요.',
      sectionsOpen: function (names) { return '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다' + (names.length ? ': ' + names.join(', ') : '') + '.'; },
      tooLong: '보낸 내용이 너무 깁니다. 의안번호를 줄인 뒤 다시 저장하세요.',
      net: '저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 누르고, 계속되면 개발부서에 알려 주세요.',
      piiSheet: '주민등록번호처럼 개인정보로 보이는 값이 있어 저장하지 않았습니다. 그 부분을 지우고 다시 저장하세요.',
      sheetBad: '승인안을 저장하지 못했습니다. 적은 값을 다시 확인하세요.',
      staleSheet: '그사이 다른 담당자가 이 승인안을 바꿨습니다. 최신 내용을 불러왔으니 다시 확인하세요.',
      sheetGone: '이미 삭제된 승인안입니다. 최신 내용을 불러왔습니다.',
      // [저장]에서 난 두 오류는 화면이 초안을 버린다(qa 12-05 P3-1) — 적던 값이 사라진다는 것을 말한다
      staleSheetSave: '그사이 다른 담당자가 이 승인안을 바꿔 저장하지 못했습니다. 적고 있던 값은 지워졌습니다. 최신 내용을 불러왔으니 다시 적어 저장하세요.',
      sheetGoneSave: '이미 삭제된 승인안이라 저장하지 못했습니다. 적고 있던 값은 지워졌습니다. 최신 내용을 불러왔습니다.',
      memoBad: '메모를 남기지 못했습니다. 적은 내용을 다시 확인하세요.',
      planRequired: '항목을 만들지 못했습니다. 개최일자가 저장돼 있지 않습니다. 1 개최일자에서 날짜나 미정을 저장하세요.',   // 승인안 생성 409 PLAN_REQUIRED(서버 12-05)
      tooManySheets: '승인안은 20개까지 만들 수 있습니다. 쓰지 않는 승인안을 삭제한 뒤 추가하세요.',
      tooManyMemos: '메모를 남기지 못했습니다. 승인안 하나에 300개까지 남길 수 있습니다.',
      tooLongSheet: '보낸 내용이 너무 깁니다. 줄 수나 글자 수를 줄인 뒤 다시 저장하세요.',
    },
    // 위원회 구획 2 승인안(사용자 12-05). 키 = 승인안 종류: RATE(가격결정위원회 금리, 연 %) · AMOUNT(출연금심의위원회 금액, 억원)
    sh: {
      title: { RATE: '금리 승인안', AMOUNT: '금액 승인안' },
      secTitle: { RATE: '금리 승인안', AMOUNT: '금액 승인(안)' },   // 구획 2 이름(사용자 12-11) — 항목 이름·저장 안내는 title 그대로
      nameLabel: { RATE: '상품 명', AMOUNT: '항목' },
      nameEdit: { RATE: '상품 명 수정', AMOUNT: '항목명 수정' },
      defaultName: { RATE: '', AMOUNT: '금액승인(안)' },
      namePh: { RATE: '예: MMDA', AMOUNT: '예: 출연금' },
      kindPh: { RATE: '', AMOUNT: '예: 협력사업비' },
      unit: { RATE: '단위: 연 %, 소수 둘째 자리까지', AMOUNT: '단위: 억원, 소수 둘째 자리까지' },
      empty: { RATE: '아직 만든 금리 승인안이 없습니다.', AMOUNT: '아직 만든 금액 승인안이 없습니다.' },
      sumHead: '제안금리(A+B)', auto: '자동 계산', totalHead: '합계(약정 기간 총액)', rowDelHead: '줄 삭제', emptyRow: '입력한 줄이 없습니다.',
      sum: function (n) { return n ? '승인안 ' + n + '개' : '만든 승인안 없음'; },
      noName: function (k) { return '이름 없는 ' + G.sh.title[shk(k)]; },
      add: '항목 추가', del: '항목 삭제', rowAdd: '행 추가', rowDel: '삭제', save: '저장',
      dirty: '변경사항 있음',
      saved: function (who, at) { const w = [who, at].filter(Boolean).join(', '); return '저장했습니다' + (w ? ' (' + w + ')' : ''); },
      fail: function (k) { return G.sh.title[shk(k)] + '을 저장하지 못했습니다. '; },
      needName: function (k) { return G.sh.nameLabel[shk(k)] + '을 적으세요.'; },
      badRate: function (n, label) { return n + '번째 줄 ' + label + '는 숫자만 적으세요(예: 0.25, -0.10). 소수 둘째 자리까지, -99.99~99.99입니다.'; },
      badAmt: function (n, label) { return n + '번째 줄 ' + label + '은 0 이상 숫자만 적으세요(예: 12.5, 1,200). 소수 둘째 자리까지, 99,999,999.99까지입니다.'; },
      rowsMax: '표의 줄은 50개까지 적을 수 있습니다.',
      staleScreen: '화면이 바뀌었습니다. Ctrl+F5로 새로 고친 뒤 다시 저장해 주세요.',
      setsMax: '승인안은 20개까지 만들 수 있습니다. 쓰지 않는 승인안을 삭제한 뒤 추가하세요.',
      memoHead: '담당자 메모', memoNew: '메모 새로 쓰기', memoGo: '메모 등록', memoNone: '남긴 메모가 없습니다.', memoLater: '저장한 뒤에 메모를 남길 수 있습니다.',
      memoNeed: '메모를 남기지 못했습니다. 메모를 적으세요.', memoMax: '메모를 남기지 못했습니다. 메모는 500자까지 적을 수 있습니다.',
      older: function (n) { return '이전 메모 ' + n + '개'; },
      // 담당자 메모 확인(사용자 12-06, planner 2026-12-06_0008 4절): 표 위 상시 안내 + [저장]·[항목 삭제] 때 남이 새로 쓴 메모 확인 창(409 MEMO_UNSEEN)
      memoGuide: '담당자 메모는 이 항목에 대한 지시 사항입니다. 값을 고치기 전에 최신 메모를 확인하세요.',
      unseenTitle: '저장하기 전에 새 메모를 확인하세요', unseenTitleDel: '삭제하기 전에 새 메모를 확인하세요',
      unseenLead: function (n) { return '이 화면을 연 뒤 다른 담당자가 메모 ' + n + '개를 남겼습니다.'; },
      unseenMore: function (n) { return '그 밖의 메모 ' + n + '개는 항목의 이전 메모에서 볼 수 있습니다.'; },
      unseenGo: '확인했습니다, 저장', unseenGoDel: '확인했습니다, 삭제',
      delTitle: function (k) { return G.sh.title[shk(k)] + ' 삭제'; },
      delBody: function (title) { return '\'' + title + '\'을 삭제합니다. 이 화면에서 사라지고 되살릴 수 없습니다.\n삭제한 사람과 시각, 그동안 남긴 메모는 기록에 남습니다.'; },
      delGo: '삭제',
      live: { saved: function (t) { return t + '을 저장했습니다.'; }, deleted: function (t) { return t + '을 삭제했습니다.'; }, memo: '메모를 남겼습니다.' },
    },
  };
  // 금리 승인(RATE_PRE) 전용 문구(사용자 12-06, design-reviewer 2026-12-06_2307 4절) — 위원회와 다른 것만. 승인일은 실제로 승인받은 날이라 '미정'이 없다.
  G.rt = {
    none: '이 단계에는 없음',
    noUnknown: '승인안이나 완료 기록이 있어 확인 필요로 되돌릴 수 없습니다.',
    sec: { date: '승인일자', result: '승인 결과 확인' },
    errSecDate: '1 승인일자',
    date: { label: '승인일', ariaSave: '승인일자 저장', ariaCal: '승인일자 달력 열기', needInput: '승인일을 적으세요.', sum: ' 승인' },
    ck: { dateLabel: '승인일자', suffix: ' 승인' },
    askDateNone: '승인일을 적지 않았습니다.',
    badDate: '승인일을 다시 확인하세요. 오늘이나 그 전 1년 안의 날짜만 적을 수 있습니다(예: 2026-12-04).',
    planRequired: '항목을 만들지 못했습니다. 승인일자가 저장돼 있지 않습니다. 1 승인일자에서 날짜를 저장하세요.',
    res: { sum: function (n) { return n ? '승인 문서 ' + n + '개' : '올린 승인 문서 없음'; } },
    live: { holdTail: ' 구획 1 승인일자가 열렸습니다.', dateOnly: '승인일자를 저장했습니다.', cleared: '승인일자를 지웠습니다.' },
  };
  T.stg = G;
  T.cond.stageRate = '꼭 끝낼 구획 2개(1 승인일자 · 2 금리 승인안)를 끝내고 [다음]을 누르면 완료로 표시됩니다. 3 담당자 파일·4 승인 결과 확인은 선택입니다.';
  T.cond.stageBoard = '꼭 끝낼 구획 3개(1 개최일자 · 2 이사회 자료 준비 · 5 개최 결과 확인)를 끝내고 [다음]을 누르면 완료로 표시됩니다. 3·4는 선택입니다.';
  T.cond.stageCommittee = '꼭 끝낼 구획 2개(1 개최일자 · 2 승인안)를 끝내고 [다음]을 누르면 완료로 표시됩니다. 개최일자가 \'미정\'이면 끝나지 않습니다. 3 담당자 파일·4 개최 결과 확인은 선택입니다.';

  pt.SEC_ORDER = ['date', 'doc', 'add', 'script', 'result'];
  pt.SEC_ORDER_CM = ['date', 'sheet', 'add', 'result'];   // 위원회 4구획(사용자 12-05) — 'add' = 담당자 파일 등록(위원회 자료 올리기 블록 그대로)
  pt.secOrder = function (kind) { return kind === 'BOARD' ? pt.SEC_ORDER : pt.SEC_ORDER_CM; };
  pt.SERVER_SEC = { date: 'date', mat_check: 'doc', sheet: 'sheet', result: 'result', cells: 'doc' };
  // 금리 승인(RATE_PRE): 담당자 파일 RATE_DOC · 승인 결과 문서(기존 승인 문서 종류) RATE_PRE
  pt.COMMITTEE_FILES = { FIN_COMMITTEE: { doc: 'FIN_DOC', res: 'FIN_RES' }, BIZ_COMMITTEE: { doc: 'BIZ_DOC', res: 'BIZ_RES' }, RATE_PRE: { doc: 'RATE_DOC', res: 'RATE_PRE' } };
  // 분기는 id로 한다(순번·인덱스 금지, J1). STEPS의 kind·순서는 그대로 둔다. 금리 승인(RATE_PRE)도 위원회 경로(사용자 12-06) — 다른 점은 pt.isRatePre로 가른다.
  pt.isRatePre = function (s) { return !!s && s.id === 'RATE_PRE'; };
  pt.stageKind = function (s) {
    const id = s && s.id;
    return id === 'BOARD_DOC' ? 'BOARD' : (id === 'FIN_COMMITTEE' || id === 'BIZ_COMMITTEE' || id === 'RATE_PRE') ? 'COMMITTEE' : '';
  };
  // 구획 1의 날짜 저장값 → { date, tbd, rev }. 위원회는 stage.meeting, 금리 승인은 stage.approved_on('미정' 없음).
  pt.planDate = function (s, st) {
    const x = st && typeof st === 'object' ? st : {};
    if (pt.isRatePre(s)) return { date: str(x.approved_on).slice(0, 10), tbd: false, rev: 0 };
    return x.meeting && typeof x.meeting === 'object' ? x.meeting : {};
  };
  // 12-14 개최 시작 시각(금리승인·출연금심의위원회·이사회): 서버가 meeting.event_rev(숫자)를 주면 시각 칸을 그린다(없으면 숨김). 금리 승인(RATE_PRE)은 없다.
  pt.hasStageTime = function (s, st) {
    if (pt.isRatePre(s)) return false;
    const m = pt.planDate(s, st);
    return !!m && typeof m.event_rev === 'number' && isFinite(m.event_rev);
  };
  // 저장된 시각 'HH:mm' — 미정이면 칸에 보이지 않으므로 '' (화면과 같은 기준으로 변경 여부를 본다)
  pt.stageTimeOf = function (m) {
    const x = m && typeof m === 'object' ? m : {};
    if (x.tbd === true) return '';
    const r = /^(\d{2}:\d{2})/.exec(str(x.start_time));
    return r ? r[1] : '';
  };
  // 시각 칸이 부분 입력인가(시만·분만) — 보내기 전에 막는다
  pt.stageTimePartial = function (t) { const v = str(t); return v !== '' && !/^\d{2}:\d{2}$/.test(v); };
  // 오늘(이 PC의 날짜) 'YYYY-MM-DD' — 승인일 입력의 max. 서버가 미래 날짜를 400 BAD_DATE로 거절한다.
  pt.todayStr = function () {
    const d = new Date(), p = function (n) { return (n < 10 ? '0' : '') + n; };
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate());
  };
  pt.stageOf = function (view, s) {
    if (!pt.stageKind(s)) return null;
    const all = view && view.stages;
    const st = all && typeof all === 'object' ? all[s.cd] : null;
    return st && typeof st === 'object' ? st : null;
  };
  pt.meetingName = function (s) {
    if (pt.stageKind(s) === 'BOARD') return '이사회';
    return str(s && s.label).trim();   // 단계 이름에 부서 괄호가 없다(사용자 12-06) — 이름 그대로가 위원회 이름
  };
  // sk = 위원회 승인안 종류(RATE·AMOUNT) — 구획 2 이름에만 쓴다(이사회는 무시)
  // rate = 금리 승인(구획 1·4 이름이 다르다)
  pt.secNames = function (kind, meet, sk, rate) { return kind === 'BOARD' ? G.secBoard : G.secCommittee(meet, sk, rate); };
  pt.secFull = function (kind, meet, key, sk, rate) { return (pt.secOrder(kind).indexOf(key) + 1) + ' ' + pt.secNames(kind, meet, sk, rate)[key]; };
  // 서버 sections → 어느 구획이 열렸나(규칙집: 이사회 1→2, 2→3·4·5, 5→6 / 위원회 1→2·3·4, 사용자 12-05). 뒤 구획이 이미 끝났으면 닫지 않는다.
  // 위원회는 개최일자를 '미정'으로 저장해도 뒤 구획을 연다(mt = stage.meeting) — 미정이면 구획 1은 끝나지 않지만 승인안은 날짜 전에 만든다.
  // 금리 승인(rate)은 날짜 없이도 대상이면 구획 1~4가 모두 열린다(사용자 12-06 — 승인안은 승인받기 전에 쓰는 문서).
  pt.stageOpenSecs = function (kind, sec, mt, rate) {
    if (rate === true && kind !== 'BOARD') return { date: true, sheet: true, add: true, result: true };
    const s = sec || {};
    if (kind === 'BOARD') {
      const doc = s.mat_check === true, result = s.result === true, cells = s.cells === true, date = s.date === true;
      const o345 = doc || result || cells;
      return { date: true, doc: date || o345, add: o345, script: o345, result: o345 };
    }
    const m = mt || {}, o = s.date === true || s.sheet === true || s.result === true || m.tbd === true || !!str(m.date);
    return { date: true, sheet: o, add: o, result: o };
  };
  // 3값 선택에서 막힌 값과 이유 → { TARGET, NON_TARGET, UNKNOWN } (빈 글자 = 막히지 않음)
  pt.holdLocks = function (kind, st, v, rate) {
    const out = { TARGET: '', NON_TARGET: '', UNKNOWN: '' }, x = st || {}, hold = str(x.hold_cd);
    if (hold !== 'NON_TARGET' && x.block_non_target) out.NON_TARGET = G.block[str(x.block_non_target)] || G.blockDefault;
    const hasRec = x.done === true || !!(x.result && str(x.result.result_cd)) || !!(x.mat_check && x.mat_check.material_id != null) || arr(x.sheets).length > 0;
    if (hold !== 'UNKNOWN' && hasRec) out.UNKNOWN = rate === true ? G.rt.noUnknown : G.noUnknown;
    if (kind === 'BOARD' && str(v && v.state_cd) !== 'IN_PROGRESS') {
      if (hold === 'NON_TARGET') { out.TARGET = G.planLocked; out.UNKNOWN = G.planLocked; }
      else out.NON_TARGET = G.planLocked;
    }
    return out;
  };
  pt.RATE_HOLD_BLOCK = '금리 승인 결과와 승인자료가 등록돼 있어 변경할 수 없습니다.';
  pt.deferHoldWarning = function (s, st) { return !!s && s.cd === 'FIN_COMMITTEE' && !!st && st.hold_cd === 'TARGET'; };
  // 승인안 400 BAD_VALUE → 화면 문구(design 12-05 P2-2: 서버 문장 대신 detail.field·row로 G.sh 문구를 다시 만든다). 못 고르면 ''.
  // 숫자 칸(금리·금액)과 줄 수만 고른다 — 이름·구분·비고·메모는 서버 사유(빈 값·문자·길이)가 여럿이라 기본 문구로 둔다.
  function sheetBadText(op, d, sk) {
    if (op !== 'sheet') return '';
    const f = str(d.field), n = Number(d.row) || 0;
    const k = f === 'base_rate' || f === 'add_rate' ? 'RATE' : f === 'amount' ? 'AMOUNT' : (sk === 'RATE' || sk === 'AMOUNT') ? sk : '';
    if (!k) return '';
    const H = G.sh, col = pt.SHEET_COLS[k].filter(function (x) { return x[0] === f; })[0];
    if (f === 'rows') return H.fail(k) + H.rowsMax;
    if (f === 'amount' && n <= 0) return H.fail(k) + H.staleScreen;   // 옛 화면(1~4년 칸)이 보낸 금액 — 줄 번호가 없다
    if (col && n > 0 && f !== 'kind' && f !== 'note') return H.fail(k) + (k === 'RATE' ? H.badRate : H.badAmt)(n, col[1]);
    return '';
  }
  // 서버 오류 → 문구(J15). op: hold·date·mat·result·done, 위원회 승인안 sheet·sheetDel·memo. 입력값을 되풀이하지 않는다.
  // ctx = { kind: 'BOARD'|'COMMITTEE', sk: 승인안 종류 } — 위원회 전용 문구를 고를 때만 쓴다(없으면 이사회와 같은 문구).
  pt.stageErrText = function (op, status, code, detail, ctx) {
    const E = G.err, c = str(code), d = detail && typeof detail === 'object' ? detail : {}, st = Number(status) || 0;
    const x = ctx && typeof ctx === 'object' ? ctx : {}, cm = x.kind === 'COMMITTEE', xsk = x.sk === 'RATE' || x.sk === 'AMOUNT' ? x.sk : '', rate = cm && x.rate === true;   // rate = 금리 승인
    if (!st || st >= 500) return E.net;
    if (st === 401) return prep.T.login;
    if (st === 403) return pb.T.infoNotMine;
    const sh = op === 'sheet' || op === 'sheetDel' || op === 'memo';
    if (st === 413) return sh ? E.tooLongSheet : E.tooLong;
    if (st === 422) return op === 'result' ? E.pii : sh ? E.piiSheet : '처리하지 못했습니다 (422)';
    if (st === 404 && c === 'SHEET_NOT_FOUND') return op === 'sheet' ? E.sheetGoneSave : E.sheetGone;
    if (st === 400) {
      if (c === 'UI_ID_REQUIRED') return E.ui;
      if (c === 'MEETING_DATE_REQUIRED') return cm ? E.meetDateCm : E.meetDate;
      if (c === 'DUE_AFTER_OFFICIAL') return str(d.message) || T.p4.dueAfterOfficial;   // 12-14: 작성기한은 공고 마감일보다 앞서야 한다(서버 문구 우선)
      if (c === 'BAD_DATE') return rate ? G.rt.badDate : E.badDate;
      if (c === 'BAD_TIME') return G.date.timeBad;   // 12-14 개최 시작 시각
      if (c === 'TIME_NEEDS_DATE') return G.date.timeNeedDate;
      if (c === 'BAD_MATERIAL') return E.badMat;
      if (op === 'consultation' && c === 'BAD_VALUE') return '협의대상을 다시 선택해 주세요.';
      if (sh && c === 'BAD_VALUE') return sheetBadText(op, d, xsk) || (op === 'memo' ? E.memoBad : E.sheetBad);
      if (op === 'result' && (c === 'BAD_VALUE' || c === 'AGENDA_NO_NOT_ALLOWED')) return E.agenda;
      return '처리하지 못했습니다 (400)';
    }
    if (st === 409) {
      if (op === 'hold' && x.deferHold && ['COMMITTEE_RESULT_SET', 'SHEETS_EXIST', 'HAS_RECORDS'].includes(c)) return pt.RATE_HOLD_BLOCK;
      switch (c) {
        case 'LEAD_LOCKED': return str(d.message) || prep.LOCK.text;
        case 'STALE_STAGE': case 'STALE_PLAN': case 'STALE_EVENT': return E.stale;
        case 'STATE_CHANGED': return E.stateChanged;
        case 'CASE_CLOSED': return E.closed;
        case 'PLAN_LOCKED': return G.planLocked;
        case 'HAS_RECORDS': return rate ? G.rt.noUnknown : G.noUnknown;
        case 'HOLD_UNKNOWN': return E.holdUnknown;
        case 'STAGE_NON_TARGET': return E.nonTarget;
        case 'RESULT_SET': return cm ? E.meetDateCm : E.resultSet;
        case 'STALE_MATERIAL': return E.staleMat;
        case 'STALE_SHEET': return op === 'sheet' ? E.staleSheetSave : E.staleSheet;
        case 'TOO_MANY_SHEETS': return E.tooManySheets;
        case 'PLAN_REQUIRED': return rate ? G.rt.planRequired : E.planRequired;
        case 'TOO_MANY_MEMOS': return E.tooManyMemos;
        case 'SECTIONS_OPEN': {
          const keys = Array.isArray(d.open_sections) ? d.open_sections : [];
          // 위원회 구획 2는 종류별 제목('2 금리 승인안'·'2 금액 승인(안)' — design 12-05 P3-1), 종류를 모르면 '2 승인안'
          return E.sectionsOpen(keys.map(function (k) { return str(k) === 'sheet' && xsk ? '2 ' + G.sh.secTitle[xsk] : str(k) === 'date' && rate ? G.rt.errSecDate : G.errSec[str(k)] || ''; }).filter(function (x, i, a) { return x && a.indexOf(x) === i; }));
        }
        case 'BOARD_DOC_IN_FLIGHT': return op === 'hold' ? G.block[c] : G.dateInFlight;   // 개최일·시간 저장(date)·일정 등록은 날짜 문구, 비대상 전환(hold)만 기존 문구
        default: return G.block[c] || '처리하지 못했습니다 (409)';
      }
    }
    return '처리하지 못했습니다 (' + st + ')';
  };
  // 비대상 확인 창 C1(J12). askBox·askBtn은 아래에 있는 함수 선언이다.
  pt.holdAskHtml = function (s) {
    const meet = pt.meetingName(s);
    return askBox(G.c1Title(meet), G.c1Body(meet), '', askBtn('pp-nx-no', T.nextNo) + askBtn('pp-st-hold', G.c1Go, true));
  };
  // 3값 선택(라디오 묶음, J3). 다른 단계에도 쓰도록 이름 배열을 인자로 받는다.
  // o = { name, labelledBy, describedBy, opts: [[값, 이름]…], value, disabled: { 값: true }, busy, act }
  pt.segHtml = function (o) {
    const dis = o.disabled || {};
    return '<div class="ts-seg" role="radiogroup"' + (o.labelledBy ? ' aria-labelledby="' + esc(o.labelledBy) + '"' : '') +
      (o.describedBy ? ' aria-describedby="' + esc(o.describedBy) + '"' : '') + (o.busy ? ' aria-busy="true"' : '') + '>' +
      (Array.isArray(o.opts) ? o.opts : []).map(function (x) {
        const id = esc(o.name + '-' + x[0]);
        return '<label for="' + id + '"><input type="radio" id="' + id + '" name="' + esc(o.name) + '" value="' + esc(x[0]) + '"' +
          (o.act ? ' data-act="' + esc(o.act) + '"' : '') + (x[0] === o.value ? ' checked' : '') + (o.busy || dis[x[0]] === true ? ' disabled' : '') + '>' + esc(x[1]) + '</label>';
      }).join('') + '</div>';
  };
  // 구획 한 칸(J4). d = { key, n, title, opt, open, sum, glyph('done'|'prog'|'na'|''), done, dirty, body(마크업) }
  // 접힌 구획도 본문을 그리되 hidden으로 둔다(고치던 입력값이 남고 id가 사라지지 않게).
  // dirty = 저장하지 않은 변경이 있음 — 접혀 있을 때만 머리 요약 뒤에 글자로 보인다(색만으로 알리지 않는다, 사용자 12-06).
  pt.accHtml = function (d) {
    const k = esc(d.key), open = d.open === true;
    const dirty = d.dirty === true && !open ? '<span class="ts-acc-dirty"><span class="sr-only">, </span>' + esc(G.secDirty) + '</span>' : '';
    return '<section class="ts-acc' + (open ? ' is-open' : '') + '" aria-labelledby="ts-acc-h-' + k + '"><h4 class="ts-acc-h">' +
      '<button type="button" id="ts-acc-h-' + k + '" data-act="' + esc(d.act || 'st-sec') + '" data-sec="' + k + '" aria-expanded="' + (open ? 'true' : 'false') + '" aria-controls="ts-acc-b-' + k + '">' +
      '<svg class="ts-chev" viewBox="0 0 12 12" aria-hidden="true"><path d="M4 2.5 7.5 6 4 9.5"/></svg>' +
      '<span class="ts-acc-n">' + esc(d.n) + '</span><span>' + esc(d.title) + (d.opt ? '<span class="ts-opt">' + esc(G.opt) + '</span>' : '') + '</span>' +
      '<span class="ts-acc-sum">' + (d.glyph ? pb.glyphSvg(d.glyph) : '') + '<span>' + esc(d.sum) + '</span>' + (d.done ? '<span class="sr-only">, 끝남</span>' : '') + dirty + '</span></button></h4>' +
      '<div class="ts-acc-b" id="ts-acc-b-' + k + '"' + (open ? '' : ' hidden') + '>' + str(d.body) + '</div></section>';
  };
  // 위원회: 펼칠 구획 하나(사용자 12-06). shown = 보이는 구획 [{ key, opt, done }], mem = 기억한 키(undefined = 기억 없음, '' = 모두 접음).
  pt.stageOneOpen = function (shown, mem) {
    const list = Array.isArray(shown) ? shown : [];
    if (mem === '') return '';
    if (typeof mem === 'string' && list.some(function (d) { return d.key === mem; })) return mem;
    const first = list.filter(function (d) { return !d.opt && !d.done; })[0];
    return first ? first.key : '';
  };
  // 위원회에 없는 구획(점선·회색, 단추 아님)
  pt.accNoneHtml = function (d) {
    return '<section class="ts-acc is-none"><h4 class="ts-acc-h"><span class="ts-acc-hd"><span></span><span class="ts-acc-n">' + esc(d.n) + '</span><span>' + esc(d.title) +
      '</span><span class="ts-acc-sum">' + esc(d.sum || G.none) + '</span></span></h4></section>';
  };
  function fileCount(attach, kind) { return arr(attach).filter(function (r) { return r && r.valid && str(r.task_cd) === kind; }).length; }
  function whoWhen(st) { return { who: str(st.by_name).trim(), at: st.saved_at ? prep.stamp(st.saved_at).slice(0, 5) : '' }; }
  // 확인 필요일 때 보여 주는 구획 미리보기(이사회 6구획 · 위원회 4구획, 사용자 12-05 — 회색 '없음' 구획 없음)
  pt.previewHtml = function (kind, meet, sk, rate) {
    const names = pt.secNames(kind, meet, sk, rate), opt = kind === 'BOARD' ? ['add', 'script'] : ['add', 'result'];
    return '<ol class="ts-preview">' + pt.secOrder(kind).map(function (k) {
      return '<li>' + esc(names[k]) + (opt.indexOf(k) >= 0 ? ' (' + esc(G.opt) + ')' : '') + '</li>';
    }).join('') + '</ol>';
  };
  // 제목 바로 밑 한 줄: 비대상·완료·완료 조건(J6). 비대상과 완료는 한 낱말(비대상)로 통일 — 이 세 단계만의 닫힘 문구 분기는 두지 않는다.
  pt.stageOkHtml = function (s, v, st) {
    const kind = pt.stageKind(s), meet = pt.meetingName(s), hold = str(st.hold_cd), sec = st.sections || {};
    const p = function (glyph, lead, text) { return '<p class="ts-okline is-note" role="note">' + (glyph ? pb.glyphSvg(glyph) : '') + '<span><b>' + esc(lead) + '</b> ' + esc(text) + '</span></p>'; };
    const rate = pt.isRatePre(s);
    if (hold === 'NON_TARGET' || str(st.state) === 'NA') return p('na', G.hold.NON_TARGET, G.closedLine(meet, rate) + (kind === 'BOARD' ? ' ' + G.closedCells((s.subs || []).length) : ''));
    // 사용자 12-07: 위원회·이사회 모두 완료 때 긴 문장('완료로 표시됨 …')과 '완료 조건 …' 문장을 그리지 않는다.
    // 완료·진행은 체크 목록(condChecksHtml)이, 필수가 모두 끝난 완료 상태의 한 줄은 pt.condAllDone이 맡는다. 여기는 예전 체크로 완료 처리돼 구획 기록이 빈 건만 그린다.
    if (str(st.state) === 'DONE') {
      const open = Object.keys(sec).some(function (k) { return sec[k] !== true; });
      return open && st.done_stale !== true ? p('done', T.cond.done, G.doneLegacy) : '';
    }
    return '';
  };
  // 필수 구획이 모두 끝난 완료 상태인가(서버 sections 그대로) — 이때만 체크 목록 아래에 '체크표시 모두 완료됨 (*필수 항목)' 한 줄.
  pt.condAllDone = function (st) {
    const sec = st && st.sections && typeof st.sections === 'object' ? st.sections : {}, ks = Object.keys(sec);
    return !!st && str(st.state) === 'DONE' && ks.length > 0 && ks.every(function (k) { return sec[k] === true; });
  };
  // 쓸 수 없는 사람인가 — 본문(읽기 전용 글자)과 [다음] 창(완료 단추 없음)이 같은 식을 쓴다. gate = pt.markGate 결과.
  pt.stageReadOnly = function (st, gate) { return !st || st.can_edit !== true || !(gate && gate.can); };
  // ── 위원회 구획 2 승인안(사용자 12-05) ─────────────────────────────
  // 규격 design-reviewer 2026-12-05_2236_a7b92735 5·6절, 시안 docs/design/2026-12-05_가격결정위원회_금리승인안_시안.html, 끝점·응답 backend-dev 2026-12-05_2312_ad231e20 0절.
  // 정본은 서버 stages.<위원회>.sheets다. 저장 전 고친 값(초안)은 화면 상태 ui.sh[단계] = { d: { sid: { name, rows } }, order: [새 항목 sid…] }에만 있다(prep.js가 채운다).
  // sid = 저장된 항목은 set_no, 새 항목은 'n'+번호. 행 칸 이름은 서버 필드 이름 그대로(오류 detail.field와 맞춘다). 금리는 천분의 1 정수로 더한다(부동소수 오차 없음).
  // 사용자·서버 글(이름·구분·비고·메모·작성자)은 모두 esc() 뒤에 넣는다 — 메모 줄바꿈은 CSS pre-wrap(<br>로 바꾸지 않는다, security 12-05).
  const ICO_PLUS = '<svg class="ts-ico" viewBox="0 0 12 12" aria-hidden="true"><path d="M6 2v8M2 6h8"/></svg>';
  const ICO_PENCIL = '<svg class="ts-ico" viewBox="0 0 12 12" aria-hidden="true"><path d="M2 8.5 8.5 2l1.5 1.5L3.5 10H2zm5-5 1.5 1.5"/></svg>';
  const ICO_CAL = '<svg class="ts-ico" viewBox="0 0 12 12" aria-hidden="true"><rect x="1.5" y="2.5" width="9" height="8" rx="1"/><path d="M1.5 5h9M4 1.2v2.3M8 1.2v2.3"/></svg>';
  const ICO_CHEV = '<svg class="ts-chev" viewBox="0 0 12 12" aria-hidden="true"><path d="M4 2.5 7.5 6 4 9.5"/></svg>';
  const RATE_RX = /^-?\d{1,2}(\.\d{1,2})?$/;   // 소수 둘째 자리까지(사용자 12-06) — '%'·앞 '+'는 rateClean으로 뗀 뒤 검사
  const AMT_RX = /^(?:\d{1,8}|\d{1,3}(?:,\d{3}){1,2})(?:\.\d{1,2})?$/;
  pt.SHEET_COLS = {
    RATE: [['kind', '구분'], ['base_rate', '기준금리(A)'], ['add_rate', '가산금리(B)'], ['note', '비고']],
    AMOUNT: [['kind', '구분'], ['amount', '금액']],   // 사용자 12-11 — 약정 기간 총액 한 칸(옛 1~4년 칸은 서버가 400으로 거절)
  };
  pt.SHEET_MAX_ROWS = 50;
  pt.SHEET_MAX_SETS = 20;
  pt.MEMO_MAX = 500;
  function shk(sk) { return sk === 'AMOUNT' ? 'AMOUNT' : 'RATE'; }
  // 승인안 종류: 서버 sheet_kind가 정본, 없으면 단계 id로
  pt.sheetKind = function (s, st) {
    const k = str(st && st.sheet_kind);
    if (k === 'RATE' || k === 'AMOUNT') return k;
    return s && s.id === 'BIZ_COMMITTEE' ? 'AMOUNT' : s && (s.id === 'FIN_COMMITTEE' || s.id === 'RATE_PRE') ? 'RATE' : '';
  };
  // 금리 표기(사용자 12-06): 값 뒤 '%', 가산금리(B)는 양수 앞 '+'. 입력칸은 커서가 빠지면 '2.15%'·'+0.5%'로 보이고, 들어오면 숫자만 고친다(prep.js focusin·focusout).
  // 붙여넣기로 '%'·'+'가 들어와도 받아 주고, 서버로는 기호를 뗀 숫자 문자열만 보낸다(sheetBody).
  pt.rateClean = function (v) { return str(v).trim().replace(/\s*[%％]$/, '').trim().replace(/^\+(?=\d)/, ''); };
  // 서버 값(옛 소수 셋째 자리 '2.150')은 끝 0 하나를 떼어 둘째 자리로 맞춘다 — 초안·보기 전용이 같은 글자를 쓴다(손대지 않은 줄이 검사에 걸리지 않게)
  pt.rateNorm = function (v) { const c = pt.rateClean(v), m = /^(-?\d{1,2}\.\d{2})0$/.exec(c); return m ? m[1] : c; };
  // 금리 → { empty } | { bad } | { v: 백분의 1 정수 }
  pt.rateCenti = function (v) {
    const t = pt.rateClean(v);
    if (t === '') return { empty: true };
    if (!RATE_RX.test(t)) return { bad: true };
    const neg = t.charAt(0) === '-', p = (neg ? t.slice(1) : t).split('.');
    const n = Number(p[0]) * 100 + Number(((p[1] || '') + '00').slice(0, 2));
    return { v: neg ? -n : n };
  };
  // 백분의 1 정수 → 글자(소수 둘째 자리 고정: 3.25, 3.20, -0.05)
  pt.rateFmt = function (c) {
    const a = Math.abs(c);
    let f = String(a % 100);
    if (f.length < 2) f = '0' + f;
    return (c < 0 ? '-' : '') + Math.floor(a / 100) + '.' + f;
  };
  // 제안금리(A+B) — '+'는 붙이지 않는다. 둘 중 하나라도 비었거나 형식 밖이면 ''.
  pt.rateSum = function (a, b) { const x = pt.rateCenti(a), y = pt.rateCenti(b); return x.v == null || y.v == null ? '' : pt.rateFmt(x.v + y.v) + '%'; };
  // 보기 전용 글자: 둘째 자리로 맞추고 '%'(plus면 양수 앞 '+'). 읽을 수 없으면 받은 그대로.
  pt.rateShow = function (v, plus) { const x = pt.rateCenti(pt.rateNorm(v)); return x.v == null ? str(v) : (plus && x.v > 0 ? '+' : '') + pt.rateFmt(x.v) + '%'; };
  // 입력칸에 커서가 없을 때 보일 글자: 적은 자릿수 그대로 + '%'(가산금리 양수는 앞 '+'). 빈 값·형식 밖은 적은 그대로(오류 표시가 그 글자를 가리킨다).
  pt.rateInputShow = function (f, v) {
    const c = pt.rateClean(v), x = pt.rateCenti(c);
    if (x.v == null) return str(v);
    return (f === 'add_rate' && x.v > 0 && c.charAt(0) !== '-' ? '+' : '') + c + '%';
  };
  pt.RATE_FIELDS = ['base_rate', 'add_rate'];
  // 금액(억원): 0 이상, 소수 둘째 자리, 99,999,999.99까지(쉼표를 지운 정수부 8자리 — 서버 상한과 같다, qa 12-12)
  pt.amtOk = function (v) {
    const t = str(v).trim();
    return AMT_RX.test(t) && t.split('.')[0].replace(/,/g, '').length <= 8;
  };
  // 합계 행(약정 기간 총액): 형식이 맞는 칸만 백분의 1 정수로 더해 소수 둘째 자리 글자로. 더할 칸이 없으면 ''.
  pt.amtSum = function (rows) {
    let c = 0, any = false;
    arr(rows).forEach(function (r) {
      const t = str(r && r.amount).trim();
      if (!pt.amtOk(t)) return;
      const p = t.replace(/,/g, '').split('.');
      c += Number(p[0]) * 100 + Number(((p[1] || '') + '00').slice(0, 2)); any = true;
    });
    return any ? Math.floor(c / 100) + '.' + (c % 100 < 10 ? '0' : '') + (c % 100) : '';
  };
  pt.amtShow = function (v) {
    const t = str(v).trim(), m = /^(\d+)(\.\d+)?$/.exec(t);
    return m ? m[1].replace(/\B(?=(\d{3})+(?!\d))/g, ',') + (m[2] || '') : t;
  };
  // 서버 시각(UTC ISO, 마이크로초 가능) → 한국 시각 'YYYY-MM-DD HH:mm'. 읽을 수 없으면 ''.
  pt.kstMin = function (iso) {
    const t = Date.parse(str(iso).replace(/(\.\d{3})\d+/, '$1'));
    return isFinite(t) ? new Date(t + 9 * 3600000).toISOString().replace('T', ' ').slice(0, 16) : '';
  };
  pt.sheetEmptyRow = function (sk) { const r = {}; pt.SHEET_COLS[shk(sk)].forEach(function (c) { r[c[0]] = ''; }); return r; };
  pt.sheetDraftOf = function (sk, set) {
    const cols = pt.SHEET_COLS[shk(sk)];
    return { name: str(set && set.set_name), rows: arr(set && set.rows).map(function (r) {
      const o = {}; cols.forEach(function (c) { const v = str(r && r[c[0]]); o[c[0]] = pt.RATE_FIELDS.indexOf(c[0]) >= 0 ? pt.rateNorm(v) : v; }); return o;
    }) };
  };
  pt.sheetDirty = function (sk, d, set) { return !set || JSON.stringify(d) !== JSON.stringify(pt.sheetDraftOf(sk, set)); };
  pt.sheetTitle = function (sk, name) {
    const nm = str(name).trim(), k = shk(sk);
    return nm ? { text: nm === G.sh.defaultName[k] ? nm : nm + ' ' + G.sh.title[k], blank: false } : { text: G.sh.needName(k).replace(/\.$/, ''), blank: true };
  };
  pt.sheetStatus = function (set, dirty) { return dirty ? G.sh.dirty : set ? G.sh.saved(str(set.by_name).trim(), pt.kstMin(set.saved_at)) : ''; };
  // 저장 전 검사 → null | { field(서버 필드 이름), row(1부터, 이름은 0), text }. 줄 번호는 화면 순서(빈 줄 포함 — 서버 detail.row와 같다).
  pt.sheetCheck = function (sk, d) {
    const k = shk(sk), H = G.sh, fail = H.fail(k), rows = arr(d && d.rows), cols = pt.SHEET_COLS[k];
    if (!str(d && d.name).trim()) return { field: 'set_name', row: 0, text: fail + H.needName(k) };
    if (rows.length > pt.SHEET_MAX_ROWS) return { field: 'rows', row: 0, text: fail + H.rowsMax };
    for (let j = 0; j < rows.length; j += 1) {
      for (let i = 1; i < cols.length; i += 1) {
        const f = cols[i][0], v = str(rows[j] && rows[j][f]).trim();
        if (f === 'note' || v === '') continue;
        if (!(k === 'RATE' ? pt.rateCenti(v).v != null : pt.amtOk(v))) return { field: f, row: j + 1, text: fail + (k === 'RATE' ? H.badRate : H.badAmt)(j + 1, cols[i][1]) };
      }
    }
    return null;
  };
  // 보내는 본문 { set_name, rows } — 빈 줄도 보낸다(서버가 빼고, 오류 줄 번호가 화면과 맞는다). 빈 칸은 null. 금리는 '%'·앞 '+'를 뗀 숫자 문자열만(사용자 12-06).
  pt.sheetBody = function (sk, d) {
    const cols = pt.SHEET_COLS[shk(sk)];
    return { set_name: str(d && d.name).trim(), rows: arr(d && d.rows).map(function (r) {
      const o = {}; cols.forEach(function (c) { const v = pt.RATE_FIELDS.indexOf(c[0]) >= 0 ? pt.rateClean(r && r[c[0]]) : str(r && r[c[0]]).trim(); o[c[0]] = v === '' ? null : v; }); return o;
    }) };
  };
  pt.memoCheck = function (text) {
    const t = str(text).replace(/\r\n/g, '\n').trim();
    if (!t) return G.sh.memoNeed;
    return Array.from(t).length > pt.MEMO_MAX ? G.sh.memoMax : '';
  };
  // ── 담당자 메모 확인(사용자 12-06) ── [저장]·[항목 삭제] 본문의 seen_memo_no = 이 화면이 그 항목을 처음 그렸을 때(또는 확인 창에서 마지막으로 확인했을 때)의 최대 memo_no.
  // 서버가 그보다 큰, 남이 쓴 메모를 찾으면 409 MEMO_UNSEEN { memos:[{memo_no,text,by_name,at}], max_memo_no } → 확인 창 → seen을 max_memo_no로 올려 같은 요청을 다시 보낸다(prep.js shMemoAsk).
  pt.memoMax = function (set) {
    return arr(set && set.memos).reduce(function (a, m) { const n = Number(m && m.memo_no); return n > a && isFinite(n) ? n : a; }, 0);
  };
  pt.MEMO_UNSEEN_SHOW = 10;   // 확인 창에 늘어놓는 새 메모 수(최신부터) — 나머지는 항목의 이전 메모에서 본다
  // 409 detail → { memos(최신부터), max }. max는 서버 max_memo_no, 없으면 받은 메모 중 최대.
  pt.memoUnseen = function (det) {
    const d = det && typeof det === 'object' ? det : {};
    const ms = arr(d.memos).filter(function (m) { return m && typeof m === 'object'; }).slice().sort(function (a, b) { return (Number(b.memo_no) || 0) - (Number(a.memo_no) || 0); });
    const mx = Number(d.max_memo_no);
    return { memos: ms, max: Math.max(isFinite(mx) && mx > 0 ? Math.floor(mx) : 0, pt.memoMax({ memos: ms })) };
  };
  // 확인 창 본문(글자 — 공통 확인 창이 textContent로 넣고 pre-line으로 줄을 살린다, 그래서 esc하지 않는다)
  pt.memoUnseenText = function (info) {
    const H = G.sh, ms = arr(info && info.memos), show = ms.slice(0, pt.MEMO_UNSEEN_SHOW);
    const lines = [H.unseenLead(ms.length)];
    show.forEach(function (m) {
      const who = str(m.by_name).trim(), at = pt.kstMin(m.at);
      lines.push('', [who, at].filter(Boolean).join(', '), str(m.text).replace(/\r\n/g, '\n').trim());
    });
    if (ms.length > show.length) lines.push('', H.unseenMore(ms.length - show.length));
    return lines.join('\n');
  };
  // 그릴 항목 목록: 서버 항목(초안이 있으면 초안) + 새 항목(order 순). → [{ sid, set|null, d, dirty }]
  pt.sheetItems = function (st, sk, shUi) {
    const u = shUi || {}, dd = u.d || {};
    const out = arr(st && st.sheets).filter(function (x) { return x && /^\d+$/.test(str(x.set_no)); }).map(function (x) {
      const sid = str(x.set_no), dr = dd[sid];
      return { sid: sid, set: x, d: dr || pt.sheetDraftOf(sk, x), dirty: !!dr && pt.sheetDirty(sk, dr, x) };
    });
    arr(u.order).forEach(function (sid) { if (/^n\d+$/.test(str(sid)) && dd[sid]) out.push({ sid: str(sid), set: null, d: dd[sid], dirty: true }); });
    return out;
  };
  function memoItemHtml(m) {
    const x = m || {}, at = pt.kstMin(x.at), who = str(x.by_name).trim();
    return '<div class="ts-memo-item"><p class="ts-memo-t">' + esc(x.text) + '</p><span class="by">' + esc(who) + (who && at ? ', ' : '') + (at ? '<time>' + esc(at) + '</time>' : '') + '</span></div>';
  }
  // 구획 2 본문. o = { st, sk, key(단계 cd), ui(stUi), ro, busy, err }. 번호는 2-1·2-2…(구획 번호 2는 고정).
  pt.sheetSecHtml = function (o) {
    const k = shk(o.sk), H = G.sh, cols = pt.SHEET_COLS[k], key = str(o.key), ro = o.ro === true, ui = o.ui || {};
    const busy = str(o.busy), err = o.err && typeof o.err === 'object' ? o.err : null, isRate = k === 'RATE';
    const canMemo = o.st && typeof o.st.can_memo === 'boolean' ? o.st.can_memo : !ro;
    const sheetUi = ro ? null : (ui.sh || {})[key];
    const items = pt.sheetItems(o.st, k, sheetUi);
    const dis = function (op) { return busy === op ? ' aria-disabled="true"' : ''; };
    const saving = function (op) { return busy === op ? '<span class="ts-saving">' + esc(T.saving) + '</span>' : ''; };
    const id = function (sid, tail) { return 'ts-sh-' + sid + (tail ? '-' + tail : ''); };
    const at = function (sid, f, j) { return ' data-sid="' + esc(sid) + '"' + (f ? ' data-sh="' + esc(f) + '"' : '') + (j != null ? ' data-row="' + j + '"' : ''); };
    const nCol = cols.length + (isRate ? 1 : 0) + (ro ? 0 : 1);
    const colgroup = '<colgroup><col class="c-k">' + (isRate ? '<col class="c-n"><col class="c-n"><col class="c-s"><col>' : '<col class="c-n">') +
      (ro ? '' : '<col class="c-x">') + '</colgroup>';
    const ths = cols.map(function (c) { return '<th scope="col">' + esc(c[1]) + '</th>'; });
    if (isRate) ths.splice(3, 0, '<th scope="col">' + esc(H.sumHead) + '<span class="u">' + esc(H.auto) + '</span></th>');
    const thead = '<thead><tr>' + ths.join('') + (ro ? '' : '<th scope="col"><span class="sr-only">' + esc(H.rowDelHead) + '</span></th>') + '</tr></thead>';
    function sumTd(sid, r, j) {
      const v = pt.rateSum(r.base_rate, r.add_rate);
      return '<td class="sum"><output id="' + id(sid, 'r' + j + '-sum') + '"' + (v ? '' : ' class="is-none"') + ' aria-label="' + esc((j + 1) + '번째 줄 제안금리') + '">' + esc(v || '—') + '</output></td>';
    }
    function rowHtml(sid, r, j, inv) {
      const tds = cols.map(function (c) {
        const f = c[0], num = f !== 'kind' && f !== 'note';
        const ml = f === 'kind' ? 30 : f === 'note' ? 100 : isRate ? 7 : 13;
        const ph = f === 'kind' && H.kindPh[k] ? ' placeholder="' + esc(H.kindPh[k]) + '"' : '';
        return '<td' + (num ? ' class="num"' : f === 'note' ? ' class="memo"' : '') + '><input type="text" id="' + id(sid, 'r' + j + '-' + f) + '"' + at(sid, f, j) +
          (num ? ' inputmode="decimal"' : '') + ' maxlength="' + ml + '"' + ph + ' aria-label="' + esc((j + 1) + '번째 줄 ' + c[1]) + '" value="' + esc(isRate && num ? pt.rateInputShow(f, r[f]) : r[f]) + '"' + inv(f, j) + '></td>';
      });
      if (isRate) tds.splice(3, 0, sumTd(sid, r, j));
      return '<tr>' + tds.join('') + '<td class="x"><button type="button" data-act="sh-row-del"' + at(sid, '', j) + ' aria-label="' + esc((j + 1) + '번째 줄 삭제') + '">' + esc(H.rowDel) + '</button></td></tr>';
    }
    function roRow(sid, r, j) {
      const tds = cols.map(function (c) {
        const f = c[0], v = str(r[f]);
        if (f === 'kind') return '<td>' + esc(v) + '</td>';
        if (f === 'note') return '<td class="ro-memo">' + esc(v) + '</td>';
        return '<td class="ro-num">' + esc(isRate ? pt.rateShow(v, f === 'add_rate') : pt.amtShow(v)) + '</td>';
      });
      if (isRate) tds.splice(3, 0, sumTd(sid, r, j));
      return '<tr>' + tds.join('') + '</tr>';
    }
    function memoHtml(it, lbl) {
      const sid = it.sid;
      if (!it.set) return ro ? '' : '<div class="ts-memo">' + note(H.memoLater) + '</div>';
      const ms = arr(it.set.memos), cnt = Math.max(Number(it.set.memo_count) || 0, ms.length), mid = id(sid, 'merr');
      const me = err && err.op === 'memo:' + sid && err.text ? err : null;
      // 순서(사용자 12-06): 제목 → 상시 안내(값을 고칠 수 있는 사람만) → 최신 메모 → [이전 메모 n개] → 메모 입력. 블록 전체가 표·[저장] 줄 아래에 온다(itemHtml).
      // 입력칸은 서버 can_memo(팀장 포함)를 따르고, 없으면 값 고치기 권한(ro)을 따른다.
      // 상시 안내 문장은 화면에서 뺐다(사용자 12-06) — 제목 옆 (i) 말풍선으로(값을 고칠 수 있는 사람에게만).
      let s = '<div class="ts-memo"><div class="ts-memo-hd"><p class="ts-memo-h">' + esc(H.memoHead) + '</p>' + (ro ? '' : pt.tipHtml(id(sid, 'mg'), H.memoGuide, lbl + ' ' + H.memoHead + ' 설명')) + '</div>';
      s += ms.length ? memoItemHtml(ms[0]) : note(H.memoNone);
      if (ms.length > 1) {
        const open = (ui.open || {})[key + '|memo-' + sid] === true, oid = id(sid, 'old');
        s += '<button type="button" class="ts-memo-tg" data-act="sh-memo-tg"' + at(sid) + ' aria-expanded="' + (open ? 'true' : 'false') + '" aria-controls="' + oid + '">' + ICO_CHEV + '<span>' + esc(H.older(cnt - 1)) + '</span></button>' +
          '<ol class="ts-memo-old" id="' + oid + '"' + (open ? '' : ' hidden') + '>' + ms.slice(1).map(function (x) { return '<li>' + memoItemHtml(x) + '</li>'; }).join('') + '</ol>';
      }
      if (canMemo) {
        s += '<div class="ts-memo-in"><textarea id="' + id(sid, 'memo') + '"' + at(sid, 'memo') + ' maxlength="' + pt.MEMO_MAX + '" rows="2" aria-label="' + esc(lbl + ' ' + H.memoNew) + '"' +
          (me ? ' aria-invalid="true" aria-describedby="' + mid + '"' : '') + '>' + esc((ui.memo || {})[key + '|' + sid] || '') + '</textarea>' +
          '<button type="button" data-act="sh-memo"' + at(sid) + dis('memo:' + sid) + '>' + esc(H.memoGo) + '</button>' + saving('memo:' + sid) + '</div>' +
          (me ? '<p class="ts-rt-err" id="' + mid + '" role="alert">' + esc(me.text) + '</p>' : '');
      }
      return s + '</div>';
    }
    function itemHtml(it, i) {
      const sid = it.sid, no = '2-' + (i + 1), t = pt.sheetTitle(k, it.d.name), hid = id(sid, 'h'), eid = id(sid, 'err');
      const lbl = no + ' ' + (t.blank ? H.noName(k) : t.text);
      const e = err && (err.op === 'sheet:' + sid || err.op === 'sheetDel:' + sid) ? err : null;
      const nameOpen = (sheetUi && sheetUi.editName === sid) || (e && e.field === 'set_name');
      const inv = function (f, j) {
        const hit = !!e && str(e.field) === f && (j == null ? !(Number(e.row) > 0) : Number(e.row) === j + 1);
        return hit ? ' aria-invalid="true" aria-describedby="' + eid + '"' : '';
      };
      const rows = arr(it.d.rows);
      const body = rows.length ? rows.map(function (r, j) { return ro ? roRow(sid, r, j) : rowHtml(sid, r, j, inv); }).join('')
        : te.rowHtml(nCol, { text: H.emptyRow });
      let s = '<section class="ts-rset" id="' + id(sid) + '" aria-labelledby="' + hid + '"><div class="ts-rset-h"><h5 id="' + hid + '" tabindex="-1"><span class="ts-rset-n">' + no + '</span>' +
        '<span class="ts-rset-t' + (t.blank ? ' is-blank' : '') + '">' + esc(t.text) + '</span></h5>' +
        (!ro && !nameOpen ? '<button type="button" class="ts-rset-edit end" data-act="sh-name-edit"' + at(sid) +
          ' aria-label="' + esc(no + ' ' + H.nameEdit[k]) + '" aria-controls="' + id(sid, 'name') + '" aria-expanded="false">' + ICO_PENCIL + '</button>' : '') +
        (ro ? '' : '<button type="button" class="end" data-act="sh-del"' + at(sid) + ' aria-label="' + esc(lbl + ' ' + H.del) + '"' + dis('sheetDel:' + sid) + '>' + esc(H.del) + '</button>' + saving('sheetDel:' + sid)) + '</div>';
      if (!ro) s += '<div class="ts-rset-name" id="' + id(sid, 'name') + '"' + (nameOpen ? '' : ' hidden') + '><label for="' + id(sid, 'nm') + '">' + esc(H.nameLabel[k]) + '</label><input type="text" id="' + id(sid, 'nm') + '"' + at(sid, 'set_name') +
        ' maxlength="30" placeholder="' + esc(H.namePh[k]) + '" value="' + esc(it.d.name) + '"' + inv('set_name') + '></div>';
      // 금액 표 마지막 합계 행(약정 기간 총액) — 저장본이면 서버 total, 고치는 중이면 화면 초안 합(서버와 같은 셈)
      let tfoot = '';
      if (!isRate) {
        const tv = it.dirty || !it.set || it.set.total == null ? pt.amtSum(rows) : str(it.set.total);
        tfoot = '<tfoot><tr class="tb-total"><th scope="row">' + esc(H.totalHead) + '</th><td class="sum"><output id="' + id(sid, 'total') + '"' + (tv ? '' : ' class="is-none"') + ' aria-label="' + esc(H.totalHead) + '">' +
          esc(tv ? pt.amtShow(tv) : '—') + '</output></td>' + (ro ? '' : '<td></td>') + '</tr></tfoot>';
      }
      s += '<table class="ts-rt' + (ro ? ' is-ro' : '') + '" aria-labelledby="' + hid + '"><caption>' + esc(H.unit[k]) + '</caption>' + colgroup + thead + '<tbody>' + body + '</tbody>' + tfoot + '</table>';
      if (e && e.text) s += '<p class="ts-rt-err" id="' + eid + '" role="alert">' + esc(e.text) + '</p>';
      if (ro) s += it.set && (it.set.by_name || it.set.saved_at) ? note(G.lastSave(str(it.set.by_name).trim(), pt.kstMin(it.set.saved_at))) : '';
      else s += '<div class="ts-row"><button type="button" data-act="sh-row-add"' + at(sid) + ' aria-label="' + esc(lbl + ' ' + H.rowAdd) + '">' + ICO_PLUS + esc(H.rowAdd) + '</button>' +
        '<span class="st' + (it.dirty ? ' is-dirty' : '') + '" id="' + id(sid, 'st') + '" aria-live="polite">' + esc(pt.sheetStatus(it.set, it.dirty)) + '</span>' +
        // 저장하지 않은 변경이 있을 때만 [저장] 강조(사용자 12-06, design 6-②) — 색만으로 알리지 않게 옆 상태 글자를 aria-describedby로 잇는다. 입력 중에는 prep.onSheetInput이 class를 맞춘다.
        '<button type="button"' + (it.dirty ? ' class="is-unsaved"' : '') + ' data-act="sh-save"' + at(sid) + ' aria-label="' + esc(lbl + ' ' + H.save) + '" aria-describedby="' + id(sid, 'st') + '"' + dis('sheet:' + sid) + '>' + esc(H.save) + '</button>' + saving('sheet:' + sid) + '</div>';
      return s + memoHtml(it, lbl) + '</section>';   // 담당자 메모는 표·[저장] 줄 아래(사용자 12-06 오후 — 오전의 '표 위' 배치를 되돌림)
    }
    const addErr = err && err.op === 'sh-add' && err.text ? '<p class="ts-rt-err" id="ts-sh-add-err" role="alert">' + esc(err.text) + '</p>' : '';
    // 상시 안내(구획 설명·빈 상태 방법)는 뺐다(사용자 12-06). 빈 상태면 [항목 추가]를 .ts-empty 상자 안에 둔다(design 12-06 5절).
    const addBtn = ro ? '' : '<button type="button" data-act="sh-add"' + (addErr ? ' aria-describedby="ts-sh-add-err"' : '') + '>' + ICO_PLUS + esc(H.add) + '</button>';
    if (!items.length) return '<div class="ts-empty"><p>' + esc(H.empty[k]) + '</p>' + addBtn + '</div>' + addErr;
    return '<div class="ts-rsets">' + items.map(itemHtml).join('') + '</div>' + (ro ? '' : '<div class="ts-acts">' + addBtn + '</div>' + addErr);
  };
  pt.CONSULTATION_OPTIONS = [['LEAD_DEPT', '주무부서'], ['PRICE_COMMITTEE', '가격결정위원회'], ['SUB_ALCO', 'Sub-alco']];
  // 5·6·7단계 본문(J1~J13). m = bodyHtml과 같은 모델 + { stUi, cmDoc, cmRes }. gate = markGate 결과. 쪽 넘김은 bodyHtml이 붙인다.
  pt.stageBodyHtml = function (m, s, kind, gate) {
    const v = m.view || {}, key = s.cd, st = pt.stageOf(v, s), ui = m.stUi || {};
    if (m.rowState === 'loading') return note(T.rowLoading);
    if (!st) return note(G.noStage);
    const meet = pt.meetingName(s), hold = str(st.hold_cd) || 'UNKNOWN', isB = kind === 'BOARD', sk = isB ? '' : pt.sheetKind(s, st);
    const rate = !isB && pt.isRatePre(s);   // 금리 승인: 승인일자('미정' 없음)·승인 결과 문서만 있는 구획 4
    const sec = st.sections && typeof st.sections === 'object' ? st.sections : {}, mt = pt.planDate(s, st);
    const busy = (ui.busy || {})[key] || '', err = (ui.err || {})[key] || null;
    const ro = pt.stageReadOnly(st, gate);
    // 잠긴 단계(gate.open = 잠금이 없을 때의 판정)에서도 위원회·이사회 개최일은 고칠 수 있다. 금리 승인일자는 잠긴다.
    const dateRo = gate.open && !rate ? pt.stageReadOnly(st, gate.open) : ro;
    const errP = function (op) {
      if (!err || err.op !== op || !err.text) return '';
      const id = key === 'FIN_COMMITTEE' && op === 'hold' && err.text === pt.RATE_HOLD_BLOCK ? ' id="ts-rate-hold-warning"' : '';
      return '<p class="ap-err" role="alert"' + id + '>' + esc(err.text) + '</p>';
    };
    const saving = function (op) { return busy === op ? '<span class="ts-saving">' + esc(T.saving) + '</span>' : ''; };
    const aria = function (op) { return busy === op ? ' aria-disabled="true"' : ''; };
    let h = '';
    if (ro) {   // 읽기 전용: 3값 선택 대신 글자(J6)
      h += '<dl class="ts-facts"><div><dt>' + esc(G.hold.lead) + '</dt><dd>' + esc(G.hold[hold] || G.hold.UNKNOWN) + '</dd></div></dl>' + note(gate.can ? pb.T.infoNotMine : gate.why);
    } else {
      const lk = pt.deferHoldWarning(s, st) ? {} : pt.holdLocks(kind, st, v, rate), dis = {};
      ['TARGET', 'NON_TARGET', 'UNKNOWN'].forEach(function (c) { if (lk[c]) dis[c] = true; });
      const why = [lk.NON_TARGET, lk.UNKNOWN, lk.TARGET].filter(function (x, i, a) { return x && a.indexOf(x) === i; });
      h += '<div class="ts-markrow ts-hold"><span class="ts-hold-l" id="ts-hold-l">' + esc(G.hold.lead) + '</span>' +
        pt.segHtml({ name: 'ts-hold', labelledBy: 'ts-hold-l', describedBy: why.length ? 'ts-hold-why' : '', act: 'stage-hold', value: hold, disabled: dis, busy: busy === 'hold',
          opts: [['TARGET', G.hold.TARGET], ['NON_TARGET', G.hold.NON_TARGET], ['UNKNOWN', G.hold.UNKNOWN]] }) +
        // 'n개 중 k개 끝남' 글자는 완료 조건 목록의 묶음 이름(aria-label)이 대신한다(위원회 12-06, 이사회 12-07)
        saving('hold') + '</div>' +
        (why.length ? '<div id="ts-hold-why">' + why.map(function (x) { return note(x); }).join('') + '</div>' : '') + errP('hold');
    }
    if (key === 'FIN_COMMITTEE') {
      if (ro) {
        const choice = pt.CONSULTATION_OPTIONS.find(function (x) { return x[0] === st.consultation_cd; });
        h += '<dl class="ts-facts"><div><dt>협의대상</dt><dd>' + esc(choice ? choice[1] : '미선택') + '</dd></div></dl>';
      } else {
        const disabled = {};
        if (busy) pt.CONSULTATION_OPTIONS.forEach(function (x) { disabled[x[0]] = true; });
        h += '<div class="ts-markrow ts-hold"><span class="ts-hold-l" id="ts-consultation-l">협의대상</span>' +
          pt.segHtml({ name: 'ts-consultation', labelledBy: 'ts-consultation-l', act: 'stage-consultation',
            value: st.consultation_cd, disabled: disabled, busy: busy === 'consultation', opts: pt.CONSULTATION_OPTIONS }) + saving('consultation') + '</div>' + errP('consultation');
      }
    }
    h += errP('done');   // [다음] 창에서 완료 저장이 막힌 오류 — 읽기 전용이어도 보인다
    // 위원회(사용자 12-06)·이사회(12-07): 완료 조건 문장 대신 자동 체크 목록(대상일 때. 완료 뒤에도 그대로 두고, 필수가 모두 끝난 완료 상태에서만 아래 한 줄을 더한다).
    // 상시 안내 문장은 그리지 않는다. 비대상 줄(상태 사실)은 stageOkHtml이 그린다.
    const chkOn = hold === 'TARGET' && str(v.state_cd) !== 'CANCELLED';
    const cond = chkOn ? pt.condChecksHtml(pt.condChecks(s, st, { row: m.row }), pt.condAllDone(st) ? G.ck.allDone : '') + pt.stageOkHtml(s, v, st)
      : hold === 'UNKNOWN' ? '' : pt.condHtml(s, v, m.row, m.marks);
    // 이사회도 위원회처럼 확인 필요 안내(G.unknownGuide)·비대상 되돌림 안내(G.closedBack)를 그리지 않는다(팀 결정 12-07). 문구 정의는 남겨 둔다.
    if (hold === 'UNKNOWN') return h + pt.previewHtml(kind, meet, sk, rate) + cond;
    if (hold === 'NON_TARGET') {
      const w = whoWhen(st);
      return h + cond + (w.who ? note(G.closedWho(w.who, w.at)) : '');
    }
    h += cond;
    if (str(st.state) === 'DONE') { const w = whoWhen(st); if (w.who) h += note(G.lastSave(w.who, w.at)); }
    // '완료 표시 뒤 다시 열린 구획이 있습니다' 안내는 위원회(12-06)·이사회(12-07) 모두 그리지 않는다(체크 목록의 빈 네모가 대신한다).
    const names = pt.secNames(kind, meet, sk, rate), open = pt.stageOpenSecs(kind, sec, mt, rate), b = m.board || { state: 'loading' };
    const defs = [];
    const add = function (k, o) { o.key = k; defs.push(o); };
    const cmHas = !isB && !!(st.result && str(st.result.result_cd));   // 위원회 결과(선택)가 등록돼 있나
    // 1 개최일자(J7). 위원회는 결과가 있어도 여기서 고치고(사용자 12-05 — 결과 등록에 날짜 없음), 직접 입력 옆에 [달력](showPicker)을 둔다.
    const dateBody = (function () {
      const locked = isB && sec.result === true;
      const dLbl = rate ? G.rt.date.label : G.date.label;
      const hasT = pt.hasStageTime(s, st), hm = hasT ? pt.stageTimeOf(mt) : '';
      const fact = '<dl class="ts-facts"><div><dt>' + esc(locked ? G.date.heldLabel : dLbl) + '</dt><dd><span class="m">' + esc((mt.tbd ? G.date.tbd : str(mt.date) || '—') + (mt.date && hm ? ' ' + hm : '')) + '</span></dd></div></dl>';
      if (locked) return fact + note(G.date.locked);
      if (dateRo) return fact;
      const eDate = err && err.op === 'date' && err.text;
      const cal = isB ? '' : '<button type="button" id="ts-st-cal" data-act="stage-cal" aria-label="' + esc(rate ? G.rt.date.ariaCal : G.date.ariaCal(meet)) + '"' + (mt.tbd ? ' disabled' : '') + '>' + ICO_CAL + esc(G.date.cal) + '</button>';
      // 위원회(사용자 12-06)·이사회(12-07): 상시 안내·다음 구획 안내(.ts-next)를 빼고 한 줄 입력만. [저장] 옆 상태 글자 자리를 두고 prep.syncDateDirty가 저장값과 다를 때 채운다(is-unsaved).
      // 금리 승인: '미정' 체크 없음, 오늘 이하만(max) — 서버가 미래 날짜를 거절한다
      // 12-14 시작 시각(24시 시·분 select, 행사 일정과 같은 timesel) — 날짜가 없거나 미정이면 끈다. 서버가 시각 정보를 주지 않으면 그리지 않는다.
      // 12-15 이사회 자료가 결재 중(SUBMITTED)이면 서버가 개최일·시간 저장을 막는다 — 자료 상태를 이미 읽은 경우에만 입력을 끄고 title로 이유를 보인다(본문 안내 문구는 두지 않는다).
      const inF = isB && b.state === 'ok' && b.statusCd === 'SUBMITTED', fT = inF ? ' disabled title="' + esc(G.dateInFlight) + '"' : '';
      const tm = hasT ? '<label id="ts-st-time-l">' + esc(G.date.time) + '</label>' +
        timeSel.html('ts-st-time', hm, { labelledby: 'ts-st-time-l', attr: inF ? fT : (mt.tbd || !str(mt.date)) ? ' disabled' : '' }) : '';
      return '<div class="ts-form"><label for="ts-st-date">' + esc(dLbl) + '</label>' +
        '<input type="date" id="ts-st-date" value="' + esc(mt.tbd ? '' : str(mt.date)) + '"' + (rate ? ' max="' + esc(pt.todayStr()) + '"' : '') + (inF ? fT : mt.tbd ? ' disabled' : '') + (eDate ? ' aria-describedby="ts-st-err"' : '') + '>' + cal + tm +
        (rate ? '' : '<label class="chk"><input type="checkbox" id="ts-st-tbd" data-act="stage-tbd"' + (mt.tbd ? ' checked' : '') + (inF ? fT : '') + '>' + esc(G.date.tbd) + '</label>') +
        '<button type="button" data-act="stage-date" aria-label="' + esc(rate ? G.rt.date.ariaSave : G.date.ariaSave(meet)) + '" aria-describedby="ts-st-date-st"' + aria('date') + fT + '>' + esc(G.date.save) + '</button>' + saving('date') +
        '<span class="st" id="ts-st-date-st" aria-live="polite"></span></div>' +
        (eDate ? '<p class="ap-err" id="ts-st-err" role="alert">' + esc(err.text) + '</p>' : '');
    })();
    const dDone = sec.date === true;
    const dSum = isB ? (dDone ? (mt.tbd ? G.date.tbd : mt.date ? str(mt.date) + (pt.hasStageTime(s, st) && pt.stageTimeOf(mt) ? ' ' + pt.stageTimeOf(mt) : '') + (sec.result === true ? ' 개최' : ' 예정') : G.date.tbd) : G.pending)
      : rate ? (mt.date ? str(mt.date) + G.rt.date.sum : G.pending)
      : (mt.tbd ? G.date.tbd : mt.date ? str(mt.date) + (pt.hasStageTime(s, st) && pt.stageTimeOf(mt) ? ' ' + pt.stageTimeOf(mt) : '') + (cmHas ? ' 개최' : ' 예정') : G.pending);
    // dirty(위원회·이사회): 날짜 초안은 prep.paintCase가 그리기 전에 담아 stUi.dateDirty[단계]로 넘긴다(DOM 값이라 여기서는 모른다). 이사회는 결과 등록 뒤 날짜 칸이 잠기므로 제외.
    add('date', { show: true, done: dDone, glyph: dDone ? 'done' : '', sum: dSum, body: dateBody, dirty: !dateRo && !(isB && sec.result === true) && (ui.dateDirty || {})[key] === true });
    if (isB) {
      // 2 이사회 자료 준비: 부서별 확인 → 자료 준비와 숫자 확인
      const mc = st.mat_check || {}, mDone = sec.mat_check === true, cDone = sec.cells === true, stale = st.mat_check_stale === true;
      const B = G.ck.bd, g = pt.groupCount(m.row, s);
      const cellPart = cDone ? B.cellsOk : m.row && g.total ? B.cellsPart(g.total, g.done + g.na) : B.cellsNone;
      const snap = b.state === 'ok' ? b.snapNo : (Number(mc.snap_no) || 0);
      const matRow = !ro && b.state === 'ok' && !mDone
        ? (Number(b.snapNo) > 0
          ? '<div class="ts-acts"><button type="button" id="ts-mat-ok" data-act="stage-mat" aria-label="' + esc(G.mat.aria(b.snapNo)) + '"' + aria('mat') + '>' + esc(G.mat.btn) + '</button>' + saving('mat') + '</div>'
          : note(G.mat.noSaved))   // 12-11 (10)-5 — 버전 0이면 [확인] 대신 안내(서버도 409 MATERIAL_NOT_SAVED)
        : '';
      const matPart = stale ? G.mat.stale(snap) : mDone ? G.mat.sumOk(Number(mc.snap_no) || snap, b.state === 'ok' && b.confirmed === true) : G.pending;
      add('doc', { show: open.doc, done: mDone && cDone, glyph: mDone && cDone ? 'done' : (mDone || cDone || stale) ? 'prog' : '',
        sum: matPart + ', ' + cellPart,
        body: '<div class="ts-subsec" role="group" aria-labelledby="ts-marks-h"><h5 class="ts-subh" id="ts-marks-h">' + esc(T.secMarks) + '</h5>' +
          markBlock(m, s, { can: gate.can && !ro, why: gate.why }) + '</div>' +
          (tasksBlock(m, { tasks: ['T5'] }) || '') + pt.boardBlockHtml(b) + matRow + errP('mat') });
      // 3·4 선택 구획
      const nAdd = fileCount(m.attach, 'BOARD_ADD'), t6 = tasksOf(v, { tasks: ['T6'] })[0], t6done = !!t6 && t6.state === 'DONE';
      add('add', { show: open.add, opt: true, sum: nAdd ? '파일 ' + nAdd + '개' : '올린 파일 없음', body: m.addFiles ? str(m.addFiles) : later(v, T.filesLater) });
      add('script', { show: open.script, opt: true, glyph: t6done ? 'done' : '', sum: t6done ? '완료로 표시함' : '필요할 때 만듭니다', body: pt.scriptBlockHtml(m) });
      // 5 개최 결과 확인: 결과 등록·결과 문서·실제 개최일
      const rDone = sec.result === true, bR = Object.assign({}, b, { canResult: b.canResult === true && !ro, canMeeting: false });
      const resPart = rDone ? ([T.resNames[str(b.resultCd)] || '', b.meeting ? b.meeting + ' 개최' : '', str(b.agendaNo)].filter(Boolean).join(', ') || B.resOk) : B.resNone;
      add('result', { show: open.result, done: rDone, glyph: rDone ? 'done' : '', sum: resPart,
        body: pt.boardResultHtml(bR, { early: true }) + (m.resFiles ? str(m.resFiles) : later(v, T.filesLater)) + pt.resDateHtml(bR) });
    } else {
      const cf = pt.COMMITTEE_FILES[s.id] || {}, nDoc = fileCount(m.attach, cf.doc), shDone = sec.sheet === true;
      // 2 승인안(사용자 12-05) — 가격결정위원회 금리·출연금심의위원회 금액. 필수 구획(서버 sections.sheet).
      add('sheet', { show: open.sheet, done: shDone, glyph: shDone ? 'done' : '', sum: G.sh.sum(arr(st.sheets).length),
        dirty: !ro && pt.sheetItems(st, sk, (ui.sh || {})[key]).some(function (it) { return it.dirty; }),
        body: pt.sheetSecHtml({ st: st, sk: sk, key: key, ui: ui, ro: ro, busy: busy, err: err }) });
      // 3 담당자 파일 등록(선택) — 위원회 자료 올리기 블록 그대로
      add('add', { show: open.add, opt: true, sum: nDoc ? '파일 ' + nDoc + '개' : '올린 파일 없음', body: m.cmDoc ? str(m.cmDoc) : later(v, T.filesLater) });
      // 4 개최 결과 확인(선택, 날짜 없음 — 개최일은 구획 1이 정본)
      const rs = st.result || {}, cur = str(rs.result_cd), resName = cur === 'PASSED' ? G.cm.pass : G.cm.rej;
      const picked = ui.res && ui.res[key] != null ? str(ui.res[key]) : cur;
      const resBody = ro
        ? (cmHas ? '<dl class="ts-facts"><div><dt>' + esc(G.cm.resLabel) + '</dt><dd>' + esc(resName) + '</dd></div>' +
            '<div><dt>' + esc(G.cm.agenda) + '</dt><dd>' + (str(rs.agenda_no) ? '<span class="m">' + esc(rs.agenda_no) + '</span>' : esc(T.dateNone)) + '</dd></div></dl>' : note(T.resNone))
        : '<div class="ts-form is-row"><span class="ts-lbl" id="ts-cm-res-l">' + esc(G.cm.resLabel) + '</span>' +
          pt.segHtml({ name: 'ts-cm-res', labelledBy: 'ts-cm-res-l', act: 'stage-res-pick', value: picked, busy: busy === 'result', opts: [['PASSED', G.cm.pass], ['REJECTED', G.cm.rej]] }) + '</div>' +
          '<div class="ts-form is-row"><label for="ts-cm-agenda">' + esc(G.cm.agenda) + '</label><input type="text" id="ts-cm-agenda" maxlength="30" placeholder="' + esc(G.cm.agendaPh) +
            '" value="' + esc(str(rs.agenda_no)) + '"></div>' +
          '<div class="ts-form is-row"><span></span><button type="button" data-act="stage-result" aria-label="' + esc(G.cm.ariaSave(meet)) + '"' + aria('result') + '>' + esc(G.cm.save) + '</button>' +
          (cmHas ? '<button type="button" data-act="stage-result-clear" aria-label="' + esc(G.cm.ariaClear(meet)) + '"' + aria('result') + '>' + esc(G.cm.clear) + '</button>' : '') + saving('result') + '</div>' +
          errP('result');
      // 금리 승인: 입력(의결 결과·의안번호)은 하나도 없고 승인 문서 올리기만 둔다(선택). 문서가 1개 이상이면 ✓.
      const nRes = rate ? fileCount(m.attach, cf.res) : 0, rDone = rate ? nRes > 0 : cmHas;
      add('result', { show: open.result, opt: true, done: rDone, glyph: rDone ? 'done' : '',
        sum: rate ? G.rt.res.sum(nRes) : cmHas ? [resName, str(rs.agenda_no)].filter(Boolean).join(', ') : G.cm.none,
        body: (rate ? '' : resBody) + (m.cmRes ? str(m.cmRes) : later(v, T.filesLater)) });
    }
    const order = pt.secOrder(kind), shown = defs.filter(function (d) { return d.show; });
    // 위원회(사용자 12-06)·이사회(12-07)는 구획을 한 번에 하나만 펼친다: 기억은 stUi.open['단계|one'] = 구획 키('' = 모두 접힘) 하나. 없거나 보이지 않는 구획이면 처음 남은 필수 구획.
    // '남은 구획 n개는 앞 구획을 끝내면 …' 안내(G.rest)는 이사회에서도 뺐다(12-07).
    const one = pt.stageOneOpen(shown, (ui.open || {})[key + '|one']);
    return h + '<div class="ts-secs">' + shown.map(function (d) {
      return pt.accHtml({ key: d.key, n: order.indexOf(d.key) + 1, title: names[d.key], opt: d.opt, open: d.key === one, sum: d.sum, glyph: d.glyph, done: d.done, dirty: d.dirty, body: d.body });
    }).join('') + '</div>';
  };
  // [stage-block-end]

  // ── 칸 값 읽기 ───────────────────────────────────────────────────
  const MARK_CODES = ['DONE', 'IN_PROGRESS', 'NA', 'NONE', 'WON', 'LOST'];
  // 결과발표(RESULT) 칸은 완료·진행이 아니라 선정·탈락을 고른다(NEXT 125 S3a). 서버가 RESULT에 DONE을 보내면 400 BAD_MARK.
  const RESULT_ORDER = ['WON', 'LOST', 'NA', 'NONE'];
  // → { mark, name, glyph, date(YYYY-MM-DD), by, notice, revNo }
  pt.cellState = function (row, cd, marks) {
    const c = row && row.cells && row.cells[cd] && typeof row.cells[cd] === 'object' ? row.cells[cd] : {};
    const m = MARK_CODES.indexOf(c.mark_cd) >= 0 ? c.mark_cd : 'NONE';
    return { mark: m, name: pb.markNameAt(marks, m, cd), glyph: pb.glyphKind(m), date: pb.fullDate(c.marked_on), by: str(c.by_name).trim(),
             notice: str(c.notice_status_name).trim(), revNo: Number(c.rev_no) || 0 };
  };
  // 결과발표 '탈락' 마무리(12-13): 서버 view.lost_finish {finished, finished_on, by_name, can_finish} · view.lost_finish_cols.
  // 마무리면 그 칸들은 '-'(탈락으로 마침)로 읽기만 한다 — 값은 서버가 그대로 두고 화면이 가린다. 칸 이름·문구는 규격 5절.
  pt.FIN = { name: '탈락으로 마침', last: '제안 준비 마침' };
  pt.finCols = function (view) {
    const v = view || {}, lf = v.lost_finish;
    return lf && lf.finished === true && Array.isArray(v.lost_finish_cols) ? v.lost_finish_cols : [];
  };
  pt.finCell = function (view, cd) { return pt.finCols(view).indexOf(cd) >= 0; };
  // 단계 전체가 마무리 칸인가(우선협상·협약서·사후 관리·협약식). 이사회처럼 마무리 칸이 아닌 부속 칸을 가진 단계는 아니다.
  pt.finStep = function (view, s) {
    if (!pt.finCols(view).length || !s) return false;
    const cds = s.subs ? s.subs.map(function (x) { return x.cd; }) : s.cd ? [s.cd] : [];
    return cds.length > 0 && cds.every(function (cd) { return pt.finCell(view, cd); });
  };
  // 결과발표 단계 본문의 마지막 줄(마무리면 기존 '마지막 체크' 대신): '제안 준비 마침 · {MM-DD} {이름}', 올해가 아니면 'YY년'을 붙인다.
  pt.finLastLine = function (view) {
    const lf = (view && view.lost_finish) || {};
    const on = pb.fullDate(lf.finished_on), yy = on ? pb.yearText(on, '') : '', by = str(lf.by_name).trim();
    const when = on ? (yy ? yy + ' ' : '') + pb.dateText(on) + (by ? ' ' + by : '') : by;
    return pt.FIN.last + (when ? ' · ' + when : '');
  };
  pt.groupCount = function (row, s) {
    const subs = s && s.subs ? s.subs : [];
    const st = subs.map(function (x) { return pt.cellState(row, x.cd).mark; });
    return { done: st.filter(function (k) { return k === 'DONE'; }).length, na: st.filter(function (k) { return k === 'NA'; }).length,
             touched: st.filter(function (k) { return k !== 'NONE'; }).length, total: subs.length };
  };
  function tasksOf(view, s) {
    const by = prep.tasksByCd((view && view.tasks) || []);
    return (s.tasks || []).map(function (cd) { return by[cd]; }).filter(Boolean);
  }
  // 체크할 수 있는가 — 서버 can_check(담당 영업)·끝난 건·개설 전을 그대로 따른다. → { can, why }
  pt.markGate = function (view, row, rowState) {
    if (!row) return { can: false, why: rowState === 'loading' ? T.rowLoading : T.noRow };
    if (row.ended || (view && view.state_cd === 'CANCELLED')) return { can: false, why: T.ended };
    const sc = view && view.state_cd ? str(view.state_cd) : str(row.state_cd);
    if (pb.PRE_OPEN_STATES.indexOf(sc) >= 0) return { can: false, why: pb.T.infoPre };
    if (row.can_check !== true) return { can: false, why: pb.T.infoNotMine };
    return { can: true, why: '' };
  };

  // [제안 준비완료] 뒤 잠기는 단계인가(12-11) — 1·2구간. 담당자 지정(변경은 열림)·제안발표(PT)·3구간은 아니다.
  pt.stepLocked = function (view, idx) {
    const s = pt.STEPS[pt.clampIdx(idx)];
    return !!prep.leadLockReason(view) && (s.ph === 'bid' || s.ph === 'prep') && s.id !== 'PT' && s.id !== 'START';
  };
  // 잠긴 단계의 과제에는 [완료로 표시]·[완료 취소]를 그리지 않는다.
  function lockTasks(view) {
    if (!Array.isArray(view.tasks)) return view;
    return Object.assign({}, view, { tasks: view.tasks.map(function (t) { return Object.assign({}, t, { can_check: false, can_uncheck: false, disabled_reason: '' }); }) });
  }

  // 입찰공고확인 판정: true(누락 없음)·false(확인 필요)·undefined(아직 모름 — 공고 자료를 못 봄)
  pt.noticeOk = function (row) {
    const c = row && row.cells && row.cells.NOTICE_CHECK;
    return c && typeof c.notice_ok === 'boolean' ? c.notice_ok : undefined;
  };
  // 표의 그 줄을 못 받았으면 입찰공고확인 단계를 '지금 할 단계'·구간 숫자·안내에서 뺀다(확인했는지 알 수 없다).
  function skipNotice(s, row) { return s.kind === 'notice' && !row; }
  // [다음]을 누를 때 '확인'을 적어야 하는가 — 입찰공고확인 단계이고, 체크할 수 있는 담당이고, 누락·미확인이 없고, 아직 확인 전일 때만.
  pt.noticeConfirmDue = function (idx, view, row, rowState, notice) {
    const s = pt.STEPS[pt.clampIdx(idx)];
    if (s.kind !== 'notice' || !notice || notice.state !== 'ok' || (notice.gaps || []).length) return false;
    if (pt.stepLocked(view, idx)) return false;   // 잠긴 건은 넘어가면서 '확인'을 적지 않는다
    return pt.markGate(view, row, rowState).can && pt.cellState(row, s.cd).mark !== 'DONE';
  };
  // 공고 자료(dashboard.js의 항목 it)에서 누락·미확인 항목 이름을 뽑는다. o: { hasLink, unhandled(예정일이 지났는데 공고 상태 기록이 없음) }
  pt.noticeGaps = function (it, o) {
    const x = o || {};
    if (!it) return ['입찰 공고 자료 없음'];
    const g = [];
    if (it.unknown) g.push('입찰 예정일 미상');
    if (it.check) g.push('공고일 확인 필요');
    if (it.notice && !it.receiveTo) g.push('접수 마감일 미확인');
    if (it.notice && !x.hasLink) g.push('공고 링크 없음');
    if (x.unhandled) g.push('예정일이 지났는데 공고 상태 기록이 없음');
    return g;
  };

  // 2단계 '확인 항목' 줄(사용자 11-25): 공고 진행과 공고 원본 파일. 마감·입찰 없음처럼 꼭 알아야 하는 사실과 원본 파일 없음은 bad(붉은 글씨).
  //   ns = logic.noticeState 결과(없으면 null), recCd = 담당자가 적은 공고 상태 기록 코드, files = { known, n }, o = { canUpload }
  // → [{ label, text, bad }]. bad는 '확인 필요'(gaps)와 다르다 — 넘어가는 것을 막지 않고 사실만 알린다.
  //   inst = { bank, term, chief } — 기관 정보의 값이 있으면 true, '미확인'이면 false, 아직 못 불러왔으면 undefined(셈에서 뺀다). false인 것만 붉은 줄을 더한다(값이 있으면 줄 없음).
  pt.noticeChecks = function (ns, recCd, files, o, inst) {
    const x = o || {}, fl = files || {};
    const out = [];
    const rec = T.progRec[str(recCd)];
    if (rec) out.push({ label: T.chkProgress, text: rec, bad: true });
    else if (!ns) out.push({ label: T.chkProgress, text: T.progNone, bad: false });
    else if (ns.phase === 'receiving') {
      const dl = Number(ns.deadlineDays);
      out.push({ label: T.chkProgress, text: T.progReceiving(str(ns.receiveTo), dl === 0 ? 'D-day' : dl > 0 ? 'D-' + dl : ''), bad: false });
    } else if (ns.phase === 'awaiting') out.push({ label: T.chkProgress, text: T.progPast(str(ns.receiveTo)), bad: true });
    else if (ns.late) out.push({ label: T.chkProgress, text: T.progLate(Number(ns.since) || 0), bad: true });
    else out.push({ label: T.chkProgress, text: T.progUnknown(Number(ns.since) || 0), bad: false });
    if (!fl.known) out.push({ label: T.chkFile, text: T.fileUnknown, bad: false });
    else if (Number(fl.n) > 0) out.push({ label: T.chkFile, text: T.fileHas(Number(fl.n)), bad: false });
    else out.push({ label: T.chkFile, text: x.canUpload ? T.fileNone : T.fileNoneView, bad: true });
    const ii = inst || {};
    if (ii.bank === false) out.push({ label: T.chkBank, text: T.instUnknown, bad: true });
    if (ii.term === false) out.push({ label: T.chkTerm, text: T.instUnknown, bad: true });
    if (ii.chief === false) out.push({ label: T.chkChief, text: T.instUnknown, bad: true });
    return out;
  };
  // 작은 설명 단추 (i) + 말풍선(공통, 사용자 12-06) — 사용 설명 문장을 상시로 두지 않고 제목 옆에 둔다. id = 말풍선 id(화면 안에서 하나), text = 설명, label = 단추 이름('… 설명').
  // 열기: 마우스 올림·키보드 포커스(CSS)·누르기(prep.onTipClick이 aria-expanded 전환), 닫기: Esc(prep.onTipKey). 설명 글자는 esc()한다.
  pt.tipHtml = function (id, text, label) {
    return '<span class="ts-tip-w"><button type="button" class="ts-tip" data-act="tip" aria-expanded="false" aria-describedby="' + esc(id) + '" aria-label="' + esc(label) + '"><span aria-hidden="true">i</span></button>' +
      '<span class="ts-tip-b" id="' + esc(id) + '" role="tooltip">' + esc(text) + '</span></span>';
  };
  // 체크 모양(네모 안의 ✓) — 글자색을 따른다.
  pt.CK_SVG = '<svg class="ts-ck" viewBox="0 0 16 16" width="15" height="15" aria-hidden="true"><rect x="1.5" y="1.5" width="13" height="13" rx="2" fill="none" stroke="currentColor" stroke-width="1.4"/><path d="M4.4 8.3l2.4 2.4 4.8-5.3" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>';
  // 확인할 것 모양(네모 안의 !) — 붉은 사실 줄과 '미확인' 줄은 ✓를 달지 않는다(체크된 것처럼 읽혔다, 12-11).
  pt.CK_WARN_SVG = '<svg class="ts-ck" viewBox="0 0 16 16" width="15" height="15" aria-hidden="true"><rect x="1.5" y="1.5" width="13" height="13" rx="2" fill="none" stroke="currentColor" stroke-width="1.4"/><path d="M8 4.4v4.4M8 11.3v.2" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>';
  pt.noticeChecksHtml = function (checks) {
    const list = Array.isArray(checks) ? checks : [];
    if (!list.length) return '';
    return '<div class="ts-chk" role="group" aria-label="' + esc(T.chkHead) + '"><ul>' + list.map(function (c) {
      const warn = c.bad || str(c.text).indexOf(T.instUnknown) >= 0;
      return '<li' + (c.bad ? ' class="is-bad"' : '') + '>' + (warn ? pt.CK_WARN_SVG : pt.CK_SVG) + '<span class="ts-chk-l">' + esc(c.label) + '</span><span class="ts-chk-t">' + esc(c.text) +
        (c.bad ? '<span class="sr-only"> (확인하세요)</span>' : '') + '</span></li>';
    }).join('') + '</ul></div>';
  };

  // ── 완료 조건 목록(사용자 12-06, design-reviewer 2026-12-06_0107 6-①) — 위원회 5·6단계부터 ──
  // 끝남 = ✓(CK_SVG), 남음 = 빈 네모(CK_OPEN_SVG)와 굵은 라벨. 빨강(is-bad)은 2단계 사실 경고에만 쓴다(안 끝난 칸은 오류가 아니라 할 일).
  pt.CK_OPEN_SVG = '<svg class="ts-ck" viewBox="0 0 16 16" width="15" height="15" aria-hidden="true"><rect x="1.5" y="1.5" width="13" height="13" rx="2" fill="none" stroke="currentColor" stroke-width="1.4"/></svg>';
  // 승인안에서 값이 든 줄 수 — 금리는 기준·가산금리 둘 다, 금액은 금액 칸이 든 줄(사용자 12-05 완료 조건과 같은 식). 글자에만 쓰고 끝남 판정은 서버 sections가 한다(J2).
  pt.sheetFilledRows = function (sk, sets) {
    const k = shk(sk), has = function (v) { return str(v).trim() !== ''; };
    return arr(sets).reduce(function (a, x) {
      return a + arr(x && x.rows).filter(function (r) {
        if (!r || typeof r !== 'object') return false;
        return k === 'RATE' ? has(r.base_rate) && has(r.add_rate) : has(r.amount);
      }).length;
    }, 0);
  };
  // 이사회 필수 구획(1 개최일자 · 2 이사회 자료 준비 · 5 개최 결과 확인, 사용자 12-07) → [{ label, text, done }]. o = { row }(부서별 확인 칸 수에만 쓴다).
  // 끝남은 서버 sections 그대로, 글자는 meeting·mat_check로 만든다(결과 값은 서버 stages에 없어 '등록함/등록 전').
  function boardChecks(s, st, o) {
    const C = G.ck, B = C.bd, sec = st.sections && typeof st.sections === 'object' ? st.sections : {}, mt = pt.planDate(s, st), mc = st.mat_check && typeof st.mat_check === 'object' ? st.mat_check : {};
    const no = function (k) { return pt.SEC_ORDER.indexOf(k) + 1; }, name = G.secBoard;
    const dDone = sec.date === true, mDone = sec.mat_check === true, rDone = sec.result === true, cDone = sec.cells === true;
    const dTxt = mt.tbd ? G.date.tbd : str(mt.date) ? str(mt.date) + (rDone ? ' 개최' : ' 예정') : dDone ? C.done : C.dateNone;
    const mTxt = mDone ? B.matOk(Number(mc.snap_no) || 0) : st.mat_check_stale === true ? B.matStale : B.matNone;
    let cTxt = cDone ? B.cellsOk : B.cellsNone;
    if (!cDone && o && o.row) { const g = pt.groupCount(o.row, s), kk = g.done + g.na; if (g.total) cTxt = kk === g.total ? B.cellsOk : B.cellsPart(g.total, kk); }
    return [{ label: no('date') + ' ' + name.date, text: dTxt, done: dDone },
      { label: no('doc') + ' ' + name.doc, text: mTxt + ', ' + cTxt, done: mDone && cDone },
      { label: no('result') + ' ' + name.result, text: rDone ? B.resOk : B.resNone, done: rDone }];
  }
  // 위원회 필수 구획(1 개최일자 · 2 승인안) → [{ label, text, done }]. 목록은 서버 값만 보인다 — 저장 안 한 변경은 [저장] 옆 글자가 맡는다.
  pt.condChecks = function (s, st, o) {
    if (!st || typeof st !== 'object') return [];
    if (pt.stageKind(s) === 'BOARD') return boardChecks(s, st, o);
    if (pt.stageKind(s) !== 'COMMITTEE') return [];
    const C = G.ck, sec = st.sections && typeof st.sections === 'object' ? st.sections : {}, mt = pt.planDate(s, st), sk = shk(pt.sheetKind(s, st)), rate = pt.isRatePre(s);
    const no = function (k) { return pt.SEC_ORDER_CM.indexOf(k) + 1; };
    const cmHas = !!(st.result && str(st.result.result_cd)), dDone = sec.date === true, shDone = sec.sheet === true;
    const dTxt = rate ? (str(mt.date) ? str(mt.date) + G.rt.ck.suffix : dDone ? C.done : C.dateNone)
      : mt.tbd ? G.date.tbd : str(mt.date) ? str(mt.date) + (cmHas ? ' 개최' : ' 예정') : dDone ? C.done : C.dateNone;
    const sets = arr(st.sheets).filter(function (x) { return x && typeof x === 'object'; });
    let n = pt.sheetFilledRows(sk, sets);
    // 서버가 끝남이라 했는데 엄격한 셈(금리: 기준·가산 둘 다)이 0이면 글자가 '끝남'만 남아 출연금 화면과 모양이 갈린다 — 한 칸이라도 적은 줄 수로 다시 센다(판정은 그대로 서버).
    if (shDone && !n && sets.length) n = arr(sets).reduce(function (a, x) { return a + arr(x.rows).filter(function (r) { return r && typeof r === 'object' && ['base_rate', 'add_rate', 'amount'].some(function (f) { return str(r[f]).trim() !== ''; }); }).length; }, 0);
    const shTxt = shDone ? (n ? C.shOk[sk](sets.length, n) : C.done) : sets.length ? C.shRows[sk] : C.shNone;   // 서버가 끝남인데 센 줄이 0이면(옛 기록) '끝남'만
    return [{ label: no('date') + ' ' + (rate ? G.rt.ck.dateLabel : C.dateLabel), text: dTxt, done: dDone }, { label: no('sheet') + ' ' + G.sh.secTitle[sk], text: shTxt, done: shDone }];
  };
  // foot = 목록 아래 한 줄(필수가 모두 끝난 완료 상태일 때만 G.ck.allDone, 사용자 12-07). 빈 글자면 줄 없음.
  pt.condChecksHtml = function (checks, foot) {
    const list = Array.isArray(checks) ? checks : [];
    if (!list.length) return '';
    const n = list.filter(function (c) { return c.done; }).length;
    return '<div class="ts-chk ts-cond" role="group" aria-label="' + esc(G.ck.group(list.length, n)) + '"><ul>' + list.map(function (c) {
      return '<li class="' + (c.done ? 'is-done' : 'is-open') + '">' + (c.done ? pt.CK_SVG : pt.CK_OPEN_SVG) + '<span class="ts-chk-l">' + esc(c.label) + (c.opt ? '<span class="ts-chk-opt"> (선택)</span>' : '') + '</span><span class="ts-chk-t">' + esc(c.text) +
        '<span class="sr-only">' + esc(c.done ? G.ck.srDone : G.ck.srOpen) + '</span></span></li>';
    }).join('') + '</ul>' + (foot ? '<p class="ts-chk-all">' + esc(foot) + '</p>' : '') + '</div>';
  };
  // 위원회 구획 1 날짜가 저장값과 다른가(사용자 12-06 [저장] 강조). date = 날짜 칸 값, tbd = 미정 체크. 미정이면 날짜 칸은 비우므로 보지 않는다.
  // time(선택, 12-14) = 시각 칸 값 'HH:mm'|'' — undefined면 시각은 보지 않는다. 서버가 시각 정보(event_rev)를 줄 때만 비교한다.
  pt.dateDirty = function (mt, date, tbd, time) {
    const m = mt || {}, on = tbd === true;
    if (on !== (m.tbd === true)) return true;
    if (!on && str(date).trim() !== str(m.tbd ? '' : m.date).trim()) return true;
    return typeof time === 'string' && typeof m.event_rev === 'number' && str(time) !== pt.stageTimeOf(m);
  };
  // 다시 그리기 전에 담아 둔 날짜 초안(prep.takeBoardDraft의 vals — 바뀐 칸만 있다)이 저장값과 다른가. 접힌 구획 머리 '저장하지 않은 변경 있음'에 쓴다.
  pt.dateDraftDirty = function (mt, vals) {
    const v = vals || {}, m = mt || {}, has = function (k) { return Object.prototype.hasOwnProperty.call(v, k); };
    const hasTime = has('ts-st-time-h') || has('ts-st-time-m');
    if (!has('ts-st-date') && !has('ts-st-tbd') && !hasTime) return false;
    const tbd = has('ts-st-tbd') ? v['ts-st-tbd'] === '1' : m.tbd === true;
    let time;
    if (hasTime) {   // 바뀐 칸만 담겨 있다 — 안 바뀐 쪽은 저장값에서 채운다
      const cur = timeSel.parts(pt.stageTimeOf(m));
      time = timeSel.join(has('ts-st-time-h') ? v['ts-st-time-h'] : cur.h, has('ts-st-time-m') ? v['ts-st-time-m'] : cur.m);
    }
    return pt.dateDirty(m, has('ts-st-date') ? v['ts-st-date'] : (m.tbd ? '' : str(m.date)), tbd, time);
  };
  // [다음] '아직 끝나지 않은 곳' 줄(위원회만). o = { dateDirty(화면 날짜가 저장값과 다름), stUi(prep의 S.st — 승인안 초안) }. 빈 배열이면 기존 C2 창.
  // 순서: 구획 번호 순 필수 구획(서버 판정) → 저장 안 한 승인안(2-1, 2-2…).
  // 이사회(사용자 12-07)도 같은 줄 형식: 구획 번호·이름 + 무엇이 비었는지, 저장 안 한 변경(개최일자)은 맨 앞 구획에서. 옛 구획 안 상시 안내(자료 확인 안내 등)는 이 줄 글로 옮겼다.
  function boardAskLines(s, st, o) {
    const x = o || {}, A = G.ask, sec = st.sections && typeof st.sections === 'object' ? st.sections : {}, meet = pt.meetingName(s);
    const lab = function (k) { return pt.secFull('BOARD', meet, pt.SERVER_SEC[k]); };
    const out = [];
    if (x.dateDirty === true) out.push({ label: lab('date'), text: A.dateDirty });
    else if (sec.date !== true) out.push({ label: lab('date'), text: A.bdDateNone });
    const has = function (k) { return Object.prototype.hasOwnProperty.call(sec, k); };
    const pending = [];
    if (sec.mat_check !== true && has('mat_check')) pending.push(st.mat_check_stale === true ? A.bdMatStale : A.bdMat);
    if (sec.cells !== true && has('cells')) pending.push(A.bdCells);
    if (pending.length) out.push({ label: lab('mat_check'), text: pending.join(' ') });
    if (sec.result !== true && has('result')) out.push({ label: lab('result'), text: A.bdResult });
    return out;
  }
  pt.cmAskLines = function (s, st, o) {
    if (pt.stageKind(s) === 'BOARD' && st) return boardAskLines(s, st, o);
    if (pt.stageKind(s) !== 'COMMITTEE' || !st) return [];
    const x = o || {}, A = G.ask, sec = st.sections && typeof st.sections === 'object' ? st.sections : {}, mt = pt.planDate(s, st), sk = shk(pt.sheetKind(s, st)), meet = pt.meetingName(s), rate = pt.isRatePre(s);
    const no = function (k) { return pt.SEC_ORDER_CM.indexOf(k) + 1; };
    const out = [], dLbl = no('date') + ' ' + (rate ? G.rt.ck.dateLabel : G.ck.dateLabel);
    if (x.dateDirty === true) out.push({ label: dLbl, text: A.dateDirty });
    else if (sec.date !== true) out.push({ label: dLbl, text: rate ? G.rt.askDateNone : mt.tbd ? A.dateTbd : A.dateNone });
    if (Object.prototype.hasOwnProperty.call(sec, 'sheet') && sec.sheet !== true) out.push({ label: no('sheet') + ' ' + G.sh.secTitle[sk], text: arr(st.sheets).length ? A.shRows[sk] : A.shNone[sk] });
    Object.keys(sec).forEach(function (k) {   // 그 밖에 서버가 열렸다고 한 구획(지금은 없음 — 생기면 이름만)
      if (k === 'date' || k === 'sheet' || sec[k] === true || !pt.SERVER_SEC[k]) return;
      out.push({ label: pt.secFull('COMMITTEE', meet, pt.SERVER_SEC[k], sk, rate), text: A.other });
    });
    const u = x.stUi && x.stUi.sh ? x.stUi.sh[s.cd] : null;
    pt.sheetItems(st, sk, u).forEach(function (it, i) {
      if (!it.dirty) return;
      const t = pt.sheetTitle(sk, it.d && it.d.name);
      out.push({ label: '2-' + (i + 1) + ' ' + (t.blank ? G.sh.noName(sk) : t.text), text: A.shDirty });
    });
    return out;
  };
  // 3단계 [다음] 창 재료: { tasks:[끝내지 않은 과제 줄], gaps:[{text…}] } — 요약을 못 불러왔으면(sum.state≠ok) null(공통 창).
  // sum = prep.js S.sum({ state, view }). 과제 줄: 요약은 확정 전/확정했으나 [완료로 표시] 전, 기관장은 [완료로 표시] 전. 쓰기 권한과 무관하게 같은 목록.
  pt.sumAskModel = function (view, sum) {
    const isn = isNode ? require('./instsummary.js') : root.instSummary;
    if (!isn || !sum || sum.state !== 'ok' || !sum.view || !isn.summaryGaps) return null;
    const ts = arr(view && view.tasks);
    const open = function (cd) { return ts.some(function (t) { return t && t.task_cd === cd && t.state === 'TODO'; }); };
    const tasks = [];
    if (open('T1')) tasks.push(sum.view.confirmed ? T.sumAskT1Mark : T.sumAskT1Conf);
    if (open('T2')) tasks.push(T.sumAskT2);
    return { tasks: tasks, gaps: isn.summaryGaps(sum.view) };
  };
  pt.sumAskHtml = function (m) {
    const li = function (a) { return a.map(function (g) { return '<li>' + esc(g) + '</li>'; }).join(''); };
    let h = '<div class="ts-gaps" id="ts-ask-gaps">';
    if (m.tasks.length) h += '<b>' + esc(T.sumAskTaskHead) + '</b><ul>' + li(m.tasks) + '</ul>';
    if (m.gaps.length) {
      const txt = m.gaps.map(function (g) { return g.text; }), head = txt.slice(0, T.sumAskShow), rest = txt.slice(T.sumAskShow);
      h += '<b>' + esc(T.sumAskGapHead(txt.length)) + '</b><ul>' + li(head) +
        (rest.length ? '<li class="ts-more"><details><summary>' + esc(T.sumAskMore(rest.length)) + ' <span class="ts-more-b">' + esc(T.sumAskAll) + '</span></summary><ul>' + li(rest) + '</ul></details></li>' : '') + '</ul>' +
        '<p class="ts-gaps-tail">' + esc(T.sumAskTail) + '</p>';
    }
    return h + '</div>';
  };
  pt.askListHtml = function (lines) {
    return '<div class="modal-scroll tm-m-body"><div class="ts-chk is-stack" id="ts-ask-list" role="group" aria-label="' + esc(G.ask.list) + '"><ul>' + arr(lines).map(function (l) {
      return '<li class="is-open">' + pt.CK_OPEN_SVG + '<span class="ts-chk-l">' + esc(l.label) + '</span><span class="ts-chk-t">' + esc(l.text) + '</span></li>';
    }).join('') + '</ul></div></div>';
  };

  // ── 단계 상태(왼쪽 목록의 글리프·구간 숫자·'지금 할 단계') ────────────
  // 5·6·7단계: 서버 stages[x]를 그대로 쓴다(J2). sr = 화면낭독 글, hideCnt = 보이는 숫자를 aria-hidden으로(sr가 대신 읽는다).
  function stageState(out, st) {
    const sec = st.sections && typeof st.sections === 'object' ? st.sections : {};
    const keys = Object.keys(sec), k = keys.length, n = keys.filter(function (x) { return sec[x] === true; }).length;
    const hold = str(st.hold_cd), state = str(st.state);
    if (hold === 'NON_TARGET' || state === 'NA') { out.glyph = 'na'; out.text = G.hold.NON_TARGET; out.closed = true; out.sr = G.hold.NON_TARGET; return; }
    if (state === 'DONE') { out.glyph = 'done'; out.text = T.stDone; out.closed = true; out.sr = T.stDone; return; }
    if (hold === 'TARGET') {
      out.glyph = 'prog'; out.cnt = '완료 ' + n + '/' + k; out.text = out.cnt; out.hideCnt = true;
      out.sr = '대상, ' + (st.done_stale === true ? '완료 표시 뒤 다시 열림, ' : '') + G.progress(k, n);
      return;
    }
    out.text = G.hold.UNKNOWN; out.sr = G.hold.UNKNOWN;
  }
  // → { glyph: 'done'|'prog'|'na'|'', text, cnt, closed(끝났거나 대상 아님) } (5·6·7단계는 sr·hideCnt가 더 붙는다)
  pt.stepState = function (s, view, row, marks) {
    const v = view || {};
    const out = { glyph: '', text: '', cnt: '', closed: false };
    if (pt.finStep(v, s)) { out.glyph = 'na'; out.text = pt.FIN.name; out.closed = true; return out; }   // 탈락으로 마침(12-13) — 숫자 없이 낱말만
    function fromCell(cd) {
      const c = pt.cellState(row, cd, marks);
      out.glyph = c.glyph; out.text = c.name;
      // 결과발표: 옛 완료·진행 값은 '다시 고르기' 전이라 끝난 것으로 치지 않는다
      out.closed = cd === 'RESULT' ? c.mark === 'WON' || c.mark === 'LOST' || c.mark === 'NA' : c.mark === 'DONE' || c.mark === 'NA';
      const endedCase = !!(row && row.ended) || str(v.state_cd) === 'CANCELLED';   // 끝난 건은 '추가 확인' 문구를 붙이지 않는다(사용자 11-27)
      if (cd === 'RESULT' && !endedCase && (c.mark === 'DONE' || c.mark === 'IN_PROGRESS')) out.text = c.name + ' — ' + T.resultRecheck;
      return c;
    }
    const stg = pt.stageOf(v, s);
    if (stg) { stageState(out, stg); return out; }
    if (pt.isPrep4(s)) {   // 제안서 작성 구간 4단계(12-07): 완료 조건 목록(v.prep4 사실)이 끝남을 정한다. 4단계는 옛 PT 칸을 완료로 표시했거나 대상 아님으로 고른 건도 인정한다.
      const ck = pt.p4Checks(s, v), k = ck.filter(function (c) { return c.done; }).length;
      let done = pt.p4All(ck), na = false;
      if (s.id === 'PT') { const c = pt.cellState(row, 'PT', marks); if (c.mark === 'DONE') done = true; na = c.mark === 'NA'; }
      out.closed = done || na;
      out.glyph = done ? 'done' : na ? 'na' : k > 0 ? 'prog' : '';
      out.text = done ? T.stDone : na ? G.hold.NON_TARGET : T.stTodo;
      if (!out.closed && ck.length > 1) out.cnt = '완료 ' + k + '/' + ck.length;
      return out;
    }
    if (s.kind === 'start') {
      const sc = str(v.state_cd);
      if (sc === 'CONFIRMED' || sc === '') out.text = T.stTodo;
      else if (sc === 'OPEN_PENDING') { out.glyph = 'prog'; out.text = T.stWait; }
      else if (sc === 'CANCELLED') out.text = '';
      else { out.glyph = 'done'; out.text = T.stDone; out.closed = true; }
    } else if (s.kind === 'notice') {
      // 입찰 공고 자료에 누락·미확인이 없으면 완료(사용자 11-25). 판정(notice_ok)은 prep.js가 공고 자료를 보고 그 줄에 적어 둔다 — 모르면 상태 없음.
      // 완료 = 담당 영업이 [다음]으로 확인을 적은 것(서버 칸 mark DONE — 누가·언제 이력). 누락·미확인이 있으면 '확인 필요'.
      const ok = pt.noticeOk(row);
      const cs = pt.cellState(row, s.cd, marks), nm = cs.notice;
      if (cs.mark === 'DONE') { out.glyph = 'done'; out.closed = true; out.text = (nm ? nm + ', ' : '') + T.stNoticeOk; }
      else if (ok === false) out.text = (nm ? nm + ', ' : '') + T.stNoticeGap;
      else out.text = (nm ? nm + ', ' : '') + T.stNoticeTodo;
    } else if (s.kind === 'group') {
      const g = pt.groupCount(row, s);
      out.cnt = '완료 ' + g.done + '/' + g.total;
      out.closed = g.total > 0 && g.done + g.na === g.total;
      out.glyph = out.closed ? (g.done > 0 ? 'done' : 'na') : g.touched > 0 ? 'prog' : '';
      out.text = out.cnt;
    } else if (s.kind === 'board') {
      // 이사회 한 단계: 이사회 자료 과제(T5) + 부서별 칸. 분모는 늘 1 + 칸 수(과제가 아직 없으면 T5는 0). 선택 과제(T6 발표 대본)는 세지 않는다.
      const t5 = tasksOf(v, { tasks: ['T5'] })[0];
      const docDone = !!t5 && t5.state === 'DONE';
      const docClosed = docDone || (!!t5 && t5.state === 'NOT_APPLICABLE');
      const g = pt.groupCount(row, s);
      const done = g.done + (docDone ? 1 : 0);
      out.cnt = '완료 ' + done + '/' + (g.total + 1);
      out.closed = docClosed && g.done + g.na === g.total;
      out.glyph = out.closed ? (done > 0 ? 'done' : 'na') : docDone || g.touched > 0 ? 'prog' : '';
      out.text = out.cnt;
    } else if (s.kind === 'manual' && s.contract) {   // 협약서: 협약서 칸 + 협약 체결 품의 6칸이 모두 닫혀야 끝(협약 자료는 선택이라 세지 않는다)
      const c = pt.cellState(row, s.cd, marks), g = pt.groupCount(row, s.contract);
      const done = g.done + (c.mark === 'DONE' ? 1 : 0);
      out.cnt = '완료 ' + done + '/' + (g.total + 1);
      out.closed = (c.mark === 'DONE' || c.mark === 'NA') && g.done + g.na === g.total;
      out.glyph = out.closed ? (done > 0 ? 'done' : 'na') : c.mark !== 'NONE' || g.touched > 0 ? 'prog' : '';
      out.text = out.cnt;
    } else if (s.kind === 'manual') {
      fromCell(s.cd);
    } else if (s.kind === 'proposal') {
      const c = fromCell(s.cd);
      if (c.mark === 'NONE' && v.state_cd === 'WRITING') { out.glyph = 'prog'; out.text = T.stWriting; }
    } else {   // auto — 과제 상태가 먼저, 과제가 아직 없으면(담당자 지정 전) 표의 칸
      // 선택 과제는 필수 과제와 한 단계에 있을 때 단계의 끝남을 막지 않는다.
      const live = tasksOf(v, s).filter(function (t) { return t.state !== 'PREPARING'; });
      const must = live.filter(function (t) { return t.kind_cd !== 'OPTIONAL'; });
      const ts = must.length ? must : live;
      if (ts.length) {
        const done = ts.filter(function (t) { return t.state === 'DONE'; }).length;
        const na = ts.filter(function (t) { return t.state === 'NOT_APPLICABLE'; }).length;
        out.closed = done + na === ts.length;
        out.glyph = out.closed ? (done > 0 ? 'done' : 'na') : done > 0 ? 'prog' : '';
        out.text = out.closed ? (done > 0 ? T.stDone : prep.T.na) : T.stTodo;
        if (ts.length > 1) out.cnt = '완료 ' + done + '/' + ts.length;
      } else if (s.cd) fromCell(s.cd);
    }
    return out;
  };
  // 처음 열 때 보일 단계 = 순서대로 가다 처음 만나는 '안 끝난 단계'(읽기만 하는 입찰공고확인은 건너뛴다). 다 끝났으면 마지막 단계.
  pt.defaultIdx = function (view, row, marks) {
    if (view && view.state_cd === 'CANCELLED') return 0;
    for (let i = 0; i < pt.STEPS.length; i += 1) {
      const s = pt.STEPS[i];
      if (skipNotice(s, row)) continue;
      if (!pt.stepState(s, view, row, marks).closed) return i;
    }
    return pt.STEPS.length - 1;
  };
  // 제안서 작성 전에 끝나 있어야 하는 '제안 사전준비' 구간의 안 끝난 단계 이름(사용자 11-25: 업무상 그렇게 되므로 시스템은 막지 않고 알리기만 한다).
  // 표의 그 줄을 못 받았으면 손 칸의 값을 모르므로 빈 목록(잘못 알리지 않는다). 읽기만 하는 입찰공고확인과 선택 과제인 이사회 발표 대본은 뺀다.
  pt.openBefore = function (view, row, marks) {
    if (!row) return [];
    return pt.STEPS.filter(function (s) { return s.ph === 'bid' && !skipNotice(s, row) && s.kind !== 'script' && !pt.stepState(s, view, row, marks).closed; })
      .map(function (s) { return s.label; });
  };
  // 구간 단추를 눌렀을 때 갈 단계 = 그 구간의 첫 '안 끝난 단계', 없으면 구간 첫 단계
  pt.phaseEntryIdx = function (key, view, row, marks) {
    const ids = pt.phaseIdxs(key);
    if (!ids.length) return 0;
    for (let k = 0; k < ids.length; k += 1) {
      const s = pt.STEPS[ids[k]];
      if (!skipNotice(s, row) && !pt.stepState(s, view, row, marks).closed) return ids[k];
    }
    return ids[0];
  };

  // ── 구간 줄 ──────────────────────────────────────────────────────
  // → [{ key, label, no, done, total, current }] — 숫자는 '끝난 단계 / 구간 단계'(읽기만 하는 입찰공고확인은 세지 않는다)
  pt.phaseModel = function (view, row, marks, idx) {
    const cur = pt.phaseOf(idx);
    return pt.PHASES.map(function (p, n) {
      const steps = pt.STEPS.filter(function (s) { return s.ph === p.key && !skipNotice(s, row); });
      return { key: p.key, label: p.label, no: n + 1, total: steps.length, current: p.key === cur,
               done: steps.filter(function (s) { return pt.stepState(s, view, row, marks).closed; }).length };
    });
  };
  pt.phasesHtml = function (model) {
    return '<div class="ts-phases" role="group" aria-label="' + esc(T.phasesNav) + '">' + model.map(function (p) {
      return '<button type="button" class="ts-phase" data-act="ts-phase" data-ph="' + esc(p.key) + '" aria-pressed="' + (p.current ? 'true' : 'false') + '">' +
        '<span class="ts-pno">' + p.no + '</span><span class="ts-pname">' + esc(p.label) + '</span>' +
        (p.veil ? '<span class="sr-only">' + esc(pxa.T.veiled) + '</span>' : '<span class="ts-cnt">' + p.done + '/' + p.total + '<span class="sr-only"> 단계 완료</span></span>') + '</button>';   // 가려진 구간은 진행 숫자도 보이지 않는다
    }).join('') + '</div>';
  };

  // ── 단계 목록(지금 구간만) ────────────────────────────────────────
  // → [{ i, no, id, label, ro, glyph, sr, cnt, current }]
  pt.stepsModel = function (view, row, marks, idx) {
    const cur = pt.clampIdx(idx);
    return pt.phaseIdxs(pt.phaseOf(cur)).map(function (i) {
      const s = pt.STEPS[i];
      const st = pt.stepState(s, view, row, marks);
      return { i: i, no: pt.stepNo(i), id: s.id, label: s.label, ro: s.kind === 'notice', glyph: st.glyph, sr: st.sr !== undefined ? st.sr : (st.cnt ? '' : st.text), cnt: st.cnt, hideCnt: st.hideCnt === true, current: i === cur };
    });
  };
  // 목록은 탭 정지 1개(roving) — 지금 단계가 탭 정지다.
  pt.stepsHtml = function (model) {
    return '<ol>' + model.map(function (m) {
      return '<li><button type="button" class="ts-step' + (m.ro ? ' is-ro' : '') + '" data-i="' + m.i + '" tabindex="' + (m.current ? '0' : '-1') + '"' + (m.current ? ' aria-current="step"' : '') + '>' +
        '<span class="ts-no">' + m.no + '</span><span class="ts-gl">' + pb.glyphSvg(m.glyph) + '</span><span class="ts-name">' + esc(m.label) + '</span>' +
        '<span class="ts-cnt"' + (m.hideCnt ? ' aria-hidden="true"' : '') + '>' + esc(m.cnt) + '</span>' + (m.sr ? '<span class="sr-only"> (' + esc(m.sr) + ')</span>' : '') + '</button></li>';
    }).join('') + '</ol>';
  };
  // ↑↓·Home·End → 포커스를 옮길 단계 번호(같은 구간 안). 그 밖의 키는 null.
  pt.stepKey = function (i, key) {
    const ids = pt.phaseIdxs(pt.phaseOf(i));
    const k = ids.indexOf(pt.clampIdx(i));
    switch (key) {
      case 'ArrowDown': return ids[Math.min(ids.length - 1, k + 1)];
      case 'ArrowUp': return ids[Math.max(0, k - 1)];
      case 'Home': return ids[0];
      case 'End': return ids[ids.length - 1];
      default: return null;
    }
  };
  // 바뀐 단계 알림(sr-only role=status): "{기관}, {구간} {n}단계 {이름}, {상태}"
  pt.liveText = function (view, row, marks, idx) {
    const i = pt.clampIdx(idx);
    const s = pt.STEPS[i];
    const st = pt.stepState(s, view, row, marks);
    const name = str(view && view.institution_name) || str(row && row.institution_name);
    return name + ', ' + pt.phaseLabel(s.ph) + ' ' + pt.stepNo(i) + '단계 ' + s.label + (st.text ? ', ' + st.text : '');
  };

  // ── 본문 조각 ────────────────────────────────────────────────────
  function note(text, extraCls, id) { return text ? '<p' + (id ? ' id="' + esc(id) + '"' : '') + ' class="ts-note' + (extraCls ? ' ' + extraCls : '') + '">' + esc(text) + '</p>' : ''; }
  function later(v, text) { const sc = str(v && v.state_cd); return pb.PRE_OPEN_STATES.indexOf(sc) >= 0 || sc === 'CANCELLED' ? '' : note(text); }   // 담당자 지정 전 문장은 상단 띠가, 확정 취소 건은 취소 띠가 한다(NEXT 176 2차)
  function stateSpan(c) {
    return '<span class="ts-cell">' + pb.glyphSvg(c.glyph) + '<span>' + esc(c.name) + '</span></span>';
  }
  function lastLine(c) {
    return c.mark !== 'NONE' && c.date ? T.lastCheck(c.date, c.by) : pb.T.infoNoCheck;
  }
  // 상태 단추 한 줄. o: { can, busy }
  pt.marksHtml = function (cd, label, c, marks, o) {
    const x = o || {};
    if (!x.can) return stateSpan(c);
    const order = (cd === 'RESULT' ? RESULT_ORDER : Array.isArray(marks) && marks.length ? marks.map(function (k) { return k.mark_cd; }) : pb.MARK_ORDER)
      .filter(function (k) { return MARK_CODES.indexOf(k) >= 0 && (cd === 'RESULT' || (k !== 'WON' && k !== 'LOST')); });
    return '<div class="ts-marks" role="group" aria-label="' + esc(label + ' 상태') + '">' + order.map(function (k) {
      return '<button type="button" class="ts-mk" data-act="mark" data-col="' + esc(cd) + '" data-mk="' + k + '" aria-pressed="' + (k === c.mark ? 'true' : 'false') + '"' +
        (x.busy ? ' aria-disabled="true"' : '') + '>' + pb.glyphSvg(pb.glyphKind(k)) + '<span>' + esc(pb.markNameAt(marks, k, cd)) + '</span></button>';
    }).join('') + (x.busy ? '<span class="ts-saving">' + esc(T.saving) + '</span>' : '') + '</div>';
  };
  function markBlock(m, s, gate) {
    const busy = m.markBusy || {};
    const fin = function (cd, c) { return pt.finCell(m.view, cd) ? Object.assign({}, c, { mark: 'NA', glyph: 'na', name: pt.FIN.name }) : null; };   // 탈락으로 마침(12-13) — 단추 없이 '-'와 낱말만, 마지막 체크 줄 없음
    if (s.subs) {
      return '<ul class="ts-subs">' + s.subs.map(function (x) {
        const c = pt.cellState(m.row, x.cd, m.marks), f = fin(x.cd, c);
        return '<li data-col="' + esc(x.cd) + '"><span class="ts-sl">' + esc(x.label) + '</span>' +
          pt.marksHtml(x.cd, pt.colLabel(x.cd), f || c, m.marks, { can: f ? false : gate.can, busy: !!busy[x.cd] }) +
          '<span class="ts-last">' + (f ? '' : esc(lastLine(c))) + '</span></li>';
      }).join('') + '</ul>';
    }
    const c = pt.cellState(m.row, s.cd, m.marks), f = fin(s.cd, c);
    const last = f ? '' : s.cd === 'RESULT' && pt.finCols(m.view).length ? pt.finLastLine(m.view) : lastLine(c);   // 결과발표는 마무리면 '제안 준비 마침 · 날짜 이름'
    return '<div class="ts-markrow" data-col="' + esc(s.cd) + '">' + pt.marksHtml(s.cd, s.label, f || c, m.marks, { can: f ? false : gate.can, busy: !!busy[s.cd] }) +
      '<span class="ts-last">' + esc(last) + '</span></div>';
  }
  // 협약서 단계 안(7-a, 시안 ⑤): '1 협약 체결 품의'(옛 협약체결품의 단계 화면 그대로) + '2 협약 자료(선택)'. m.agreeFiles = prep.js가 만든 AGREE_DOC 목록 표.
  function agreeHtml(m, s, gate) {
    const v = m.view || {}, shut = m.wrShut || {}, g = pt.groupCount(m.row, s.contract);
    const part = function (key, n, title, opt, sum, body) { return pt.accHtml({ act: 'wr-sec', key: key, n: n, title: title, opt: opt, open: shut[key] !== true, sum: sum, body: body }); };
    const files = m.agreeFiles ? str(m.agreeFiles) : later(v, T.p4.filesHidden);
    const cnt = typeof v.agree_doc_count === 'number' ? v.agree_doc_count + '건' : '';
    return '<div class="ts-wr">' + part('agrappr', '1', '협약 체결 품의', false, pt.finStep(v, s.contract) ? pt.FIN.name : '완료 ' + g.done + '/' + g.total, markBlock(m, s.contract, gate)) +
      part('agrdoc', '2', '협약 자료', true, cnt, files) + '</div>';
  }
  // 협약식 일시·장소(7-b): 세 칸 한 행. 서버 view.ceremony·ceremony_state·can_edit_ceremony, 저장 PUT …/prep/ceremony.
  // ceremony_state 가 없으면(옛 서버·열람 허가 경로) 아무것도 그리지 않는다. 협약식을 완료로 표시한 뒤에는 서버가 409라 읽기용 줄로 둔다.
  pt.cerInfoOf = function (view) {
    const v = view || {};
    return pt.ptInfoOf({ presentation: v.ceremony, presentation_state: v.ceremony_state, can_edit_presentation: v.can_edit_ceremony });
  };
  pt.cerSaveBody = function (info, vals) {
    const r = pt.ptSaveBody(info, vals);
    if (!r.err) return r;
    return { err: r.focus === '#pt-date' ? CER.dateNeed : r.err, focus: r.focus.replace('#pt-', '#cer-') };
  };
  const CER = {
    date: '협약 일자', time: '시작 시각', place: '장소', ph: '예: 기관 본관 3층 대회의실', saved: '협약식 일시·장소를 저장했습니다.', dateNeed: '협약 일자를 고르세요.',
    perm: '협약식 일시·장소는 이 건의 담당 영업·영업팀장·영업부장만 고칠 수 있습니다.', tbd: '협약 일자는 미정으로 둘 수 없습니다.',
    closed: '협약식이 완료되었거나 끝난 건이라 고칠 수 없습니다.', nonTarget: '협약식이 비대상이라 고칠 수 없습니다.',
    lostFin: '탈락으로 제안 준비를 마쳐 협약식 일시·장소를 적을 수 없습니다. [새로 고침]으로 최신 상태를 확인하세요.',
  };
  pt.CER = CER;
  pt.cerErrText = function (status, code) {
    const st = Number(status) || 0, c = str(code);
    if (st === 403) return CER.perm;
    if (st === 400 && c === 'DATE_REQUIRED') return CER.dateNeed;
    if (st === 400 && c === 'TBD_NOT_ALLOWED') return CER.tbd;
    if (st === 409 && c === 'CASE_CLOSED') return CER.closed;
    if (st === 409 && c === 'STAGE_NON_TARGET') return CER.nonTarget;
    if (st === 409 && c === 'LOST_FINISHED') return CER.lostFin;
    return pt.ptErrText(status, code);
  };
  pt.ceremonyHtml = function (view, m, done) {
    const v = view || {};
    if (v.ceremony_state !== 'ok' && v.ceremony_state !== 'unknown') return '';
    const K = T.p4, p = pt.cerInfoOf(v), st = (m && m.cerSave) || {};
    const fin = pt.finCell(v, 'CEREMONY');   // 결과발표 '탈락' 마무리(12-14): 칸은 그대로 두고 모두 비활성 — 저장된 값만 읽는다. 안내 문장 없이 말풍선(title)만
    if (fin && p.state === 'ok') {
      const dis = ' disabled aria-disabled="true"', tt = ' title="' + esc(pt.FIN.name) + '"';
      const fcell = function (id, label, input, cls) { return '<div class="cer-f' + (cls || '') + '"><label class="pt-lbl" for="' + id + '">' + label + '</label>' + input + '</div>'; };
      return '<div class="ts-sec ts-pt ts-cer is-fin"' + tt + '><div class="cer-row">' +
        fcell('cer-date', CER.date, '<input id="cer-date" type="date" value="' + esc(p.date) + '"' + dis + '>') +
        fcell('cer-time-h', CER.time, timeSel.html('cer-time', p.hm, { label: CER.time, attr: dis })) +
        fcell('cer-place', CER.place, '<input id="cer-place" type="text" maxlength="' + K.ptPlaceMax + '" value="' + esc(p.place) + '" autocomplete="off"' + dis + '>', ' grow') +
        '<button type="button" id="cer-save" data-act="cer-save"' + dis + tt + '>' + esc(K.ptSave) + '</button></div>' +
        '<p class="pa-err" id="cer-err" role="alert">' + esc(str(st.err)) + '</p></div>';
    }
    if (p.state !== 'ok' || !p.canEdit || done) {
      const val = function (y) { return y ? esc(y) : esc(K.ptEmpty); };
      return (p.state !== 'ok' ? note(K.unknown) : '') + '<dl class="ts-facts"><div><dt>' + CER.date + '</dt><dd>' + val(p.date) + '</dd></div><div><dt>' + CER.time + '</dt><dd>' + val(p.hm) +
        '</dd></div><div><dt>' + CER.place + '</dt><dd>' + val(p.place) + '</dd></div></dl>';
    }
    const busy = st.busy === true, ro = busy ? ' readonly' : '';
    const cell = function (id, label, input, cls) { return '<div class="cer-f' + (cls || '') + '"><label class="pt-lbl" for="' + id + '">' + label + '</label>' + input + '</div>'; };
    return '<div class="ts-sec ts-pt ts-cer"><div class="cer-row">' +
      cell('cer-date', CER.date, '<input id="cer-date" type="date" value="' + esc(p.date) + '"' + ro + '>') +
      cell('cer-time-h', CER.time, timeSel.html('cer-time', p.hm, { label: CER.time, attr: busy ? ' disabled' : '' })) +
      cell('cer-place', CER.place, '<input id="cer-place" type="text" maxlength="' + K.ptPlaceMax + '" value="' + esc(p.place) + '" placeholder="' + esc(CER.ph) + '" autocomplete="off" aria-describedby="cer-err"' + ro + '>', ' grow') +
      '<button type="button" id="cer-save" data-act="cer-save"' + (busy ? ' aria-disabled="true" aria-busy="true"' : '') + '>' + esc(busy ? K.ptSaving : K.ptSave) + '</button></div>' +
      '<span class="st" id="cer-st" aria-live="polite"></span><p class="pa-err" id="cer-err" role="alert">' + esc(str(st.err)) + '</p></div>';
  };
  function tasksBlock(m, s) {
    const v = m.view || {};
    const all = Array.isArray(v.tasks) ? v.tasks : [];
    const by = prep.tasksByCd(all);
    const mine = (s.tasks || []).filter(function (cd) { return !!by[cd]; });
    if (!all.length) return '';   // 담당자 지정 전·개설 승인 대기 문장은 상단 띠가 한다(NEXT 176 2차)
    if (!mine.length) return '';
    const vw = v.viewer || {};
    return '<ol class="pp-tasks" aria-label="준비 과제">' + mine.map(function (cd) {
      return prep.taskItemHtml(prep.taskModel(by[cd], by, vw, all.indexOf(by[cd])), m);
    }).join('') + '</ol>';
  }
  // ── 3단계 기관 정보 분석: 펼침형(사용자 11-25 시안 B) ──────────────────
  // 과제마다 내용을 본문에 펼쳐 보이고(길면 그 안에서 스크롤), [수정하기]로 고친 뒤 [완료로 표시]. 완료한 과제는 한 줄로 접히고 [다시 보기]로 편다.
  // '기관 정보 요약' 양식(서버 GET …/prep/forms/INST_SUMMARY 응답)을 읽기용 표로. 값은 모두 이스케이프한다.
  pt.summaryHtml = function (view) {
    const isn = isNode ? require('./instsummary.js') : root.instSummary;
    if (!isn || !view || !view.tpl) return '';
    if (!(Number(view.cur_ver) > 0)) return note(T.sumEmpty);
    const m = isn.modelFromView(view);
    const f = (view.content && view.content.fields) || {};
    let h = '', rows = [];
    function flush() {
      if (rows.length) h += '<table class="ts-doc"><tbody>' + rows.join('') + '</tbody></table>';
      rows = [];
    }
    function lines(a) { return a.filter(function (x) { return str(x).trim() !== ''; }).map(function (x) { return '<li>' + esc(x) + '</li>'; }).join(''); }
    (Array.isArray(view.tpl.keys) ? view.tpl.keys : []).forEach(function (k) {
      if (!k || !k.key) return;
      const label = str(k.label) || str(k.key);
      if (isn.isOff(m, k.key)) {   // 뺀 칸은 내용을 열어 보이지 않고 '빠짐'만 — 일부러 뺀 것과 비워 둔 것을 구별
        if (k.kind === 'LIST' || k.kind === 'TABLE') { flush(); h += '<h4 class="ts-doc-h">' + esc(label) + '</h4>' + note(T.sumOff); }
        else rows.push('<tr><th scope="row">' + esc(label) + '</th><td><span class="ts-note">' + esc(T.sumOff) + '</span></td></tr>');
        return;
      }
      if (k.key === 'biz') {
        flush();
        const body = m.biz.map(function (r) { return '<tr><th scope="row">' + esc(r.group) + '</th><td>' + esc(r.sub) + '</td><td><ul>' + lines(r.lines) + '</ul></td></tr>'; }).join('');
        h += '<h4 class="ts-doc-h">' + esc(label) + '</h4>' + (body ? '<table class="ts-doc"><tbody>' + body + '</tbody></table>' : note(T.sumNone));
      } else if (k.key === 'fund') {
        flush();
        const body = m.fund.map(function (r) {
          return '<tr><th scope="row">' + esc(r.kind) + '</th><td><ul>' + lines(r.lines.map(function (x) { return (x.lv === 1 ? '- ' : '') + x.text; })) + '</ul></td></tr>';
        }).join('');
        h += '<h4 class="ts-doc-h">' + esc(label) + '</h4>' + (body ? '<table class="ts-doc"><tbody>' + body + '</tbody></table>' : note(T.sumNone));
      } else if (k.key === 'years') {
        flush();
        const y = m.years;
        h += '<h4 class="ts-doc-h">' + esc(label) + '</h4>';
        if (!y) { h += note(T.sumNone); return; }
        const ys = Object.keys(Object.assign({}, y.mmda, y.income)).sort();
        h += ys.length ? '<table class="ts-doc ts-doc-y"><thead><tr><th scope="col">(' + esc(y.unit) + ')</th>' + ys.map(function (yy) { return '<th scope="col">' + esc(yy) + '</th>'; }).join('') + '</tr></thead><tbody>' +
          [['mmda', 'MMDA 연평잔'], ['income', '자금수익']].map(function (r) {
            return '<tr><th scope="row">' + r[1] + '</th>' + ys.map(function (yy) { return '<td class="m">' + esc(y[r[0]][yy] || '') + '</td>'; }).join('') + '</tr>';
          }).join('') + '</tbody></table>' : note(T.sumNone);
        const nt = lines(y.notes);
        if (nt) h += '<ul class="ts-doc-l">' + nt + '</ul>';
      } else if (k.kind === 'LIST') {
        flush();
        const li = lines(m.lists[k.key] || []);
        h += '<h4 class="ts-doc-h">' + esc(label) + '</h4>' + (li ? '<ul class="ts-doc-l">' + li + '</ul>' : note(T.sumNone));
      } else {   // TEXT·FACT — 이름표와 값 한 줄
        const x = f[k.key] && typeof f[k.key] === 'object' ? f[k.key] : {};
        const val = str(x.val).trim(), nt = str(x.note).trim();
        rows.push('<tr><th scope="row">' + esc(label) + '</th><td>' + (val ? esc(val) : '<span class="ts-note">' + esc(T.sumNone) + '</span>') +
          (nt ? ' <span class="ts-note">(' + esc(nt) + ')</span>' : '') + '</td></tr>');
      }
    });
    flush();
    return h;
  };
  // m.docs = { T1: { state: 'loading'|'ok'|'err', html }, T2: {…} } — prep.js가 채운다. m.foldOpen = { T1: true } — 완료한 과제를 다시 편 상태.
  function foldBlock(m, s) {
    const v = m.view || {};
    const all = Array.isArray(v.tasks) ? v.tasks : [];
    const by = prep.tasksByCd(all);
    const mine = (s.tasks || []).filter(function (cd) { return !!by[cd]; });
    if (!all.length || !mine.length) return tasksBlock(m, s);
    const vw = v.viewer || {};
    const docs = m.docs || {}, fo = m.foldOpen || {};
    let h = prep.TASK_STATES.indexOf(v.state_cd) >= 0 && !vw.is_assignee ? '' : note(T.foldHint);
    return h + '<ol class="pp-tasks ts-folds" aria-label="준비 과제">' + mine.map(function (cd) {
      const t = prep.taskModel(by[cd], by, vw, all.indexOf(by[cd]));
      const d = docs[cd] || {};
      if (t.act === 'check') {
        if (cd === 'T1' && d.confirmed !== true) { t.act = ''; t.sub = d.state === 'ok' ? T.foldNeedConfirm : ''; }   // 12-11 (10)-6 — 확정 전에는 [완료로 표시]를 그리지 않는다(서버 409 SUMMARY_NOT_CONFIRMED). 읽는 중·실패면 확정 여부를 모르니 안내하지 않는다
        else t.sub = T.foldCheckHint;   // 옛 문구('작성 화면은 준비 중')를 대신한다
      }
      const live = t.state === 'TODO' || t.state === 'DONE';
      const open = live && (t.state !== 'DONE' || !!fo[cd]);
      let acts = '';
      const wnote = live && vw.is_assignee && !m.leadLocked && d.empty && cd === 'T1';   // 판이 없을 때만 — [작성 시작]이 첫 판을 바로 저장한다고 알린다
      const wnId = 'ts-wn-' + cd;
      if (live && vw.is_assignee && !m.leadLocked) acts += '<button type="button" class="pp-act" data-act="doc-edit" data-task="' + esc(cd) + '"' + (wnote ? ' aria-describedby="' + wnId + '"' : '') + ' aria-label="\'' + esc(t.name) + '\' ' + esc(d.empty ? T.docWrite : T.docEdit) + '">' + esc(d.empty ? T.docWrite : T.docEdit) + '</button>';
      if (t.state === 'DONE') acts += '<button type="button" class="pp-act" data-act="doc-toggle" data-task="' + esc(cd) + '" aria-expanded="' + (open ? 'true' : 'false') + '">' + esc(open ? T.docFold : T.docShow) + '</button>';
      const wn = wnote ? '<p class="ts-note" id="' + wnId + '">' + esc(T.docWriteNote) + '</p>' : '';
      const body = wn + (!open ? '' : '<div class="ts-fold" tabindex="0" role="region" aria-label="' + esc(t.name + ' 내용') + '">' +
        (d.state === 'ok' ? str(d.html) || note(T.sumNone) : note(d.state === 'err' ? T.docErr : T.docLoading)) + '</div>');
      return prep.taskItemHtml(t, m, { acts: acts, tail: body });
    }).join('') + '</ol>';
  }

  // ── 7단계 이사회 자료 작성: 이 건의 이사회 자료(수익성 분석표가 채운 결과)를 읽기용으로 ──
  // b = { state: 'loading'|'ok'|'none'|'err', id, statusName, snapNo, saved, confirmed, html } — prep.js stepBoard가 만든다(html은 board-material.js readOnlyHtml).
  pt.boardBlockHtml = function (b) {
    const x = b || {};
    const go = function (label, id, strong) {
      return '<div class="ts-acts"><button type="button"' + (strong ? ' class="pp-next-btn"' : '') + ' data-act="to-board-doc"' + (id != null ? ' data-mat="' + esc(id) + '"' : '') + '>' + esc(label) + '</button></div>';
    };
    if (x.history) {   // 이력 화면(12-14): 읽기 전용 — 올리기·확인 안내와 [이사회 자료 작성 열기] 단추 없이 자료만. 자료가 없으면 머리줄+빈 행 1줄(안내 문장 없음)
      if (x.state === 'ok') {
        return '<dl class="ts-facts"><div><dt>자료 상태</dt><dd>' + esc(x.statusName || '') + '</dd></div>' +
          '<div><dt>버전</dt><dd><span class="m">' + (Number(x.snapNo) || 0) + '</span></dd></div>' +
          (x.saved ? '<div><dt>마지막 저장</dt><dd>' + esc(x.saved) + '</dd></div>' : '') + '</dl>' +
          '<div class="ts-fold ts-board" tabindex="0" role="region" aria-label="이사회 자료 내용">' + (str(x.html) || note(T.sumNone)) + '</div>';
      }
      if (x.state === 'none') return '<table class="ts-rt is-ro ts-board-none"><caption>이사회 자료</caption><thead><tr><th scope="col">자료 상태</th><th scope="col">버전</th><th scope="col">마지막 저장</th></tr></thead>' +
        '<tbody>' + te.rowHtml(3, { text: '이사회 자료가 없습니다.' }) + '</tbody></table>';
      if (x.state === 'err') return '<p class="ts-note" role="alert">이사회 자료를 불러오지 못했습니다.</p>';
      return note(T.docLoading);
    }
    if (x.state === 'ok') {
      return '<dl class="ts-facts"><div><dt>자료 상태</dt><dd>' + esc(x.statusName || '') + '</dd></div>' +
        '<div><dt>버전</dt><dd><span class="m">' + (Number(x.snapNo) || 0) + '</span></dd></div>' +
        (x.saved ? '<div><dt>마지막 저장</dt><dd>' + esc(x.saved) + '</dd></div>' : '') + '</dl>' +
        note(x.confirmed ? T.boardConfirmed : T.boardCheckHint) +
        go(x.confirmed ? T.openBoardMat : T.boardGoCheck, x.id, !x.confirmed) +
        '<div class="ts-fold ts-board" tabindex="0" role="region" aria-label="이사회 자료 내용">' + (str(x.html) || note(T.sumNone)) + '</div>';
    }
    if (x.state === 'none') return note(T.boardNone) + go(T.openBoard, null, false);
    if (x.state === 'err') return note(T.boardErr) + go(T.openBoard, null, false);
    return note(T.docLoading);
  };

  // 3단계 선정 평가표: sc = { state: 'loading'|'ok'|'err'|'hidden', data: GET …/prep/notice-scoring 응답 }. 값은 모두 이스케이프한다.
  // 응답 cells({r,c,rs,cs,text}) → <tr> 문자열 배열. cells가 없거나 TABLE이 아니면 null(rows로 그린다).
  // 0행은 th(가운데), 병합 칸·짧은 값(배점 등)은 가운데·세로 가운데, 긴 글은 왼쪽·위.
  pt.scoringGrid = function (d) {
    if (!d || d.kind !== 'TABLE' || !Array.isArray(d.cells) || !d.cells.length) return null;
    let cs = d.cells.filter(function (x) { return x && Number(x.r) >= 0 && Number(x.c) >= 0; });
    if (!cs.length) return null;
    // 행 수는 row_count(양수)가 정한다. 없을 때만 칸의 r+rs 최대값. rowspan·colspan 은 표 밖으로 나가지 않게 자른다.
    const rc = Math.floor(Number(d.row_count)) || 0, cc = Math.floor(Number(d.col_count)) || 0;
    let n = rc;
    if (n <= 0) cs.forEach(function (x) { n = Math.max(n, Number(x.r) + Math.max(1, Number(x.rs) || 1)); });
    cs = cs.filter(function (x) { return Number(x.r) < n; });
    const out = [];
    for (let r = 0; r < n; r += 1) {
      const cells = cs.filter(function (x) { return Number(x.r) === r; }).sort(function (a, b) { return Number(a.c) - Number(b.c); });
      out.push('<tr>' + cells.map(function (x) {
        let rs = Math.max(1, Math.floor(Number(x.rs)) || 1), cl = Math.max(1, Math.floor(Number(x.cs)) || 1);
        rs = Math.min(rs, n - r);
        if (cc > 0) cl = Math.max(1, Math.min(cl, cc - Number(x.c)));
        const t = str(x.text);
        const sp = (rs > 1 ? ' rowspan="' + rs + '"' : '') + (cl > 1 ? ' colspan="' + cl + '"' : '');
        const v = esc(t).replace(/\n/g, '<br>');
        if (r === 0) return '<th scope="col"' + sp + '>' + v + '</th>';
        const mid = rs > 1 || cl > 1 || t.replace(/\s/g, '').length <= 6;
        return '<td' + sp + (mid ? ' style="text-align:center;vertical-align:middle"' : '') + '>' + v + '</td>';
      }).join('') + '</tr>');
    }
    return out;
  };
  pt.scoringHtml = function (sc) {
    const x = sc || {};
    if (x.state === 'hidden') return note(T.scHidden);
    if (x.state === 'err') return note(T.scErr);
    if (x.state !== 'ok' || !x.data) return note(T.scLoading);
    const d = x.data;
    if (d.found !== true) return note(d.reason === 'NO_FILE' ? T.scNoFile : T.scNotFound(Number(d.files) || 0));
    const rows = (Array.isArray(d.rows) ? d.rows : []).filter(Array.isArray);
    const cell = function (v) { return esc(str(v)).replace(/\n/g, '<br>'); };
    const lines = d.kind !== 'TABLE';
    const grid = pt.scoringGrid(d);   // 칸 정보(cells)가 있으면 병합(rowspan·colspan)을 살려 그린다. rows는 병합된 칸이 빠져 왼쪽으로 당겨진다.
    const body = grid || rows.map(function (r, i) {
      const tag = !lines && i === 0 ? 'th scope="col"' : 'td';
      return '<tr>' + r.map(function (c) { return '<' + tag + '>' + cell(c) + '</' + tag.slice(0, 2) + '>'; }).join('') + '</tr>';
    });
    const head = !lines && body.length ? '<thead>' + body.shift() + '</thead>' : '';
    return '<dl class="ts-facts"><div><dd>' + esc(T.scFrom(str(d.file), Number(d.page) || 0)) + '</dd></div>' +
      (d.total != null ? '<div><dd><b>' + esc(T.scTotal(Number(d.total))) + '</b></dd></div>' : '') + '</dl>' +
      note(T.scCheck) + (lines ? note(T.scLines) : '') +
      '<div class="ts-fold ts-score" tabindex="0" role="region" aria-label="선정 평가표"><table class="ts-doc' + (lines ? ' ts-score-l' : '') + '">' + head + '<tbody>' + body.join('') + '</tbody></table></div>';
  };
  function sec(title, inner) { return '<div class="ts-sec"><h4 class="ts-sec-h">' + esc(title) + '</h4>' + inner + '</div>'; }
  // 이사회 일정·결과(이사회 자료의 '의결 결과·개최일' 칸을 그대로 쓴다 — 서버 규칙: 확정된 자료에만, 담당 영업만).
  // b = stepBoard 결과 + { resultCd, meeting(YYYY-MM-DD), canResult, resBusy, resErr }
  function resultFact(b) {
    const nm = T.resNames[str(b.resultCd)] || '';
    return '<dl class="ts-facts"><div><dt>' + esc(T.schedDate) + '</dt><dd><span class="m">' + esc(b.meeting || '—') + '</span></dd></div>' +
      '<div><dt>' + esc(T.resLabel) + '</dt><dd>' + esc(nm || '—') + '</dd></div></dl>';
  }
  function resultGate(b) {
    if (!b || b.state === 'loading') return note(T.docLoading);
    if (b.state !== 'ok') return note(b.state === 'err' ? T.boardErr : T.schedNoMat);
    if (!b.confirmed) return note(T.schedNeedDoc);
    return '';
  }
  // o.early = true(단계 화면 구획 5): 자료가 확정되기 전에도 입력 칸을 그린다 — 안내 한 줄만 두고 칸을 숨겨 '의결 결과·의안번호가 안 보인다'는 지적이 났다(사용자 12-07).
  pt.boardResultHtml = function (b, o) {
    const early = !!(o && o.early) && !!b && b.state === 'ok' && !b.confirmed;
    const g = early ? '' : resultGate(b);
    if (g) return g;
    const cur = str(b.resultCd);
    // 확정 전(early): 서버가 409 NOT_CONFIRMED로 거절하므로 칸을 보이되 모두 disabled, 이유 안내는 aria-describedby로 잇는다.
    const dis = early ? ' disabled aria-describedby="ts-res-why"' : '';
    let h = (early ? '<p class="ts-note" id="ts-res-why">' + esc(T.schedNeedDoc) + '</p>' : '') + (cur ? resultFact(b) : note(T.resNone));
    if (!b.canResult) return h + note(T.schedView);
    return h + '<div class="ts-form"><label for="ts-res-cd">' + esc(T.resLabel) + '</label><select id="ts-res-cd"' + dis + '>' +
      // 등록된 결과가 없으면 '의결 예정'이 기본 — 날짜만 적으려다 가결로 기록되지 않게(11-30, 이사회 자료 화면의 기본값과 같다).
      ['SCHEDULED', 'PASSED', 'REJECTED'].map(function (k) { return '<option value="' + k + '"' + (k === (cur || 'SCHEDULED') ? ' selected' : '') + '>' + esc(T.resNames[k]) + '</option>'; }).join('') + '</select>' +
      '<label for="ts-res-date">' + esc(T.resDate) + '</label><input type="date" id="ts-res-date" value="' + esc(b.meeting || '') + '"' + dis + '>' +
      '<label for="ts-res-agenda">' + esc(T.agendaNo) + '</label><input type="text" id="ts-res-agenda" maxlength="30" placeholder="' + esc(T.agendaPh) + '" value="' + esc(b.agendaNo || '') + '"' +
        ((cur || 'SCHEDULED') === 'SCHEDULED' || early ? ' disabled' : '') + (early ? ' aria-describedby="ts-res-why"' : '') + '>' +
      '<button type="button" data-act="board-result"' + (b.resBusy ? ' aria-disabled="true"' : '') + dis + '>' + esc(T.resSave) + '</button>' +
      (b.resBusy ? '<span class="ts-saving">' + esc(T.saving) + '</span>' : '') + '</div>' +
      (b.resErr ? '<p class="ap-err" role="alert">' + esc(b.resErr) + '</p>' : '');
  };

  // ── 7단계 이사회 발표 대본 Word(NEXT 113 ⑤, design-reviewer 11-26 1107_a6e734b8) ──
  // 서버(POST …/prep/board-script-docx)는 아무것도 저장하지 않고 docx를 돌려준다. 칸은 모두 선택이다.
  // 칸 id ↔ 서버 본문 키의 짝은 SCRIPT_FIELDS 하나가 정본이다(400 key → 칸 id도 여기서 찾는다).
  const SCRIPT_AREA_MAX = { lines: 12, line: 300, total: 1000 };
  function sf(key, id, kind, label, o) { return Object.assign({ key: key, id: id, kind: kind, label: label }, o || {}); }
  pt.SCRIPT_FIELDS = [
    // 회의 이름은 '이사회' 고정(사용자 11-26) — 칸을 두지 않고 본문에도 싣지 않는다(서버 기본값 BOARD가 쓰인다).
    sf('round', 'bs-round', 'affix', '차수', { pre: '제', post: '차', max: 3, ph: '12', aria: '차수, 숫자', help: '숫자만 적습니다.' }),
    sf('agenda_no', 'bs-agenda', 'text', '의안번호', { max: 30, ph: '제 2026-○○-○○호', help: '공문에 적힌 그대로 \'의안번호\' 뒤에 들어갑니다.' }),
    sf('speaker_dept', 'bs-sdept', 'text', '소속', { max: 40, ph: '예: ○○영업본부', help: '시스템에 소속이 없어 직접 적습니다.' }),
    sf('speaker_name', 'bs-sname', 'text', '이름', { max: 30, ph: '비우면 내 이름', help: '비우면 대본을 만드는 사람의 이름이 들어갑니다.' }),
    sf('speaker_title', 'bs-stitle', 'text', '직함', { max: 30, ph: '비우면 내 직위', help: '비우면 대본을 만드는 사람의 직위가 들어갑니다.' }),
    sf('term_years', 'bs-term', 'affix', '약정기간', { pre: '총', post: '년', max: 2, ph: '4', aria: '약정기간, 숫자(년)', help: '1~30 사이 숫자. 공고문의 약정기간을 적습니다. 약정 시작일은 협약 개시일에서 자동으로 들어갑니다.' }),
    sf('review_when', 'bs-when', 'text', '심의·평가 예상 시기', { max: 40, ph: '10월 중', help: '문장에 그대로 들어갑니다. \'10월 중\'처럼 끝까지 적으세요.' }),
    sf('amount_mode', 'bs-amt', 'radio', '승인 금액 기준', { def: 'TOTAL', opts: [['TOTAL', '표 합계(전산 구축·운영비 포함)'], ['EXCL_IT', '출연금+예비비']], help: '이사회 자료 첫 표 \'재산상 이익제공 및 기부금(안)\'에서 어느 합을 쓸지 고릅니다.' }),
    sf('accounting', 'bs-acct', 'text', '회계처리 방식', { max: 40, ph: '무형자산', help: '비우면 \'무형자산\'으로 들어갑니다.' }),
    sf('intro', 'bs-intro', 'area', '보고 전 사전 설명', { ph: '예: 신설 구로 행정구역이 바뀐 배경', help: '인사 뒤, 의안 소개 앞에 들어갑니다. 비우면 이 문단을 뺍니다.', ai: true }),
    sf('status_note', 'bs-status', 'area', '기관 현황 덧붙임', { ph: '예: 과거 우리 은행이 금고였던 이력', help: '임직원 수·예산·현 거래 은행 문장 뒤에 이어 붙습니다.' }),
    sf('effect', 'bs-effect', 'area', '기대효과', { ph: '비우면 요약서의 \'당행 기대효과\'', help: '비우면 \'기관 선정 입찰참여 관련 요약\'의 기대효과가 들어갑니다. 그것도 비었으면 〔기대효과 입력 필요〕로 남습니다.', ai: true }),
    sf('profit_note', 'bs-profit', 'area', '수익성 덧붙임', { ph: '예: 보수적으로 잡은 산출 근거', help: '순이익 문장 뒤에 이어 붙습니다.' }),
  ];
  pt.SCRIPT_GROUPS = [
    { name: '회의', keys: ['round', 'agenda_no'] },
    { name: '발표자', keys: ['speaker_dept', 'speaker_name', 'speaker_title'] },
    { name: '약정·일정', keys: ['term_years', 'review_when'] },
    { name: '금액·회계', keys: ['amount_mode', 'accounting'] },
    { name: '기관별 서술', keys: ['intro', 'status_note', 'effect', 'profit_note'], ai: true },
  ];
  function scriptField(key) {
    for (let i = 0; i < pt.SCRIPT_FIELDS.length; i += 1) if (pt.SCRIPT_FIELDS[i].key === key) return pt.SCRIPT_FIELDS[i];
    return null;
  }
  // 400 BAD_VALUE의 key → 칸 id(모르는 key는 '')
  pt.scriptKeyToId = function (key) { const f = scriptField(str(key)); return f ? f.id : ''; };
  pt.scriptCountText = function (n) { return (Number(n) || 0) + '/1,000'; };

  // 구간(단계 본문 안): 설명 · 이사회 자료 상태 한 줄 · 숫자 안내 · [대본 Word 만들기…] · 결과 줄 · T6
  // m.script = { line, err }(결과 줄 — prep.js가 가진다). 단추는 끝난 건·담당자 지정 전 건에서는 감춘다(서버는 막지 않음 — 기획 확인 대기).
  pt.scriptBlockHtml = function (m) {
    const v = m.view || {}, vw = v.viewer || {}, sc = str(v.state_cd);
    const t6 = tasksBlock(m, { tasks: ['T6'] });
    if (sc === 'CANCELLED' || sc === 'CONFIRMED' || sc === 'OPEN_PENDING') return later(v, T.scriptLater) + (t6 || note(T.taskNone));
    const b = m.board || {};
    // 이사회 자료는 담당 영업·영업부장만 목록에서 볼 수 있다 — 그 밖의 사람에게 '없음'은 '볼 수 없음'일 수 있어 없다고 말하지 않는다(불러오지 못함 문구로).
    const canSee = vw.is_assignee === true || vw.is_head === true;
    let state;
    if (b.state === 'loading' || !b.state) state = T.docLoading;
    else if (!canSee && b.state !== 'ok') state = T.scriptBoardErr;
    else if (b.state === 'ok') state = b.confirmed ? T.scriptBoardOk(b.snapNo) : T.scriptBoardDraft(b.snapNo);
    else if (b.state === 'none') state = T.scriptBoardNone;
    else state = T.scriptBoardErr;
    const s = m.script || {};
    return (t6 && vw.is_assignee === true ? note(T.scriptTaskNote) : '') + note(state) +
      (canSee ? '' : note(T.scriptViewNote)) +
      '<div class="ts-acts"><button type="button" data-act="script-open">' + esc(T.scriptOpen) + '</button></div>' +
      '<p class="st-line' + (s.line && s.err ? ' st-err' : '') + '" id="ts-script-line" role="' + (s.line && s.err ? 'alert' : 'status') + '">' + esc(s.line || '') + '</p>' +
      (t6 || note(T.taskNone));
  };

  function scriptRadio(f, cur) {
    return '<fieldset class="dlg-f bs-wide" id="' + f.id + '-g" aria-describedby="' + f.id + '-h"><legend>' + esc(f.label) + '</legend><div class="bs-radios">' +
      f.opts.map(function (o) {
        return '<label><input type="radio" name="' + f.id + '" value="' + o[0] + '"' + (cur === o[0] ? ' checked' : '') + '> ' + esc(o[1]) + '</label>';
      }).join('') + '</div><p class="tm-note" id="' + f.id + '-h">' + esc(f.help) + '</p></fieldset>';
  }
  function scriptInput(f, val) {
    const input = '<input type="text" id="' + f.id + '"' + (f.kind === 'affix' ? ' inputmode="numeric" aria-label="' + esc(f.aria) + '"' : '') +
      ' maxlength="' + f.max + '" placeholder="' + esc(f.ph) + '" value="' + esc(val) + '" aria-describedby="' + f.id + '-h">';
    const field = f.kind === 'affix' ? '<span class="bs-affix"><span aria-hidden="true">' + esc(f.pre) + '</span>' + input + '<span aria-hidden="true">' + esc(f.post) + '</span></span>' : input;
    return '<div class="dlg-f"><label for="' + f.id + '">' + esc(f.label) + '</label>' + field + '<p class="tm-note" id="' + f.id + '-h">' + esc(f.help) + '</p></div>';
  }
  function scriptArea(f, val, slot) {
    return '<div class="dlg-f bs-wide"><div class="bs-lrow"><label for="' + f.id + '">' + esc(f.label) + '</label><span id="' + f.id + '-n" class="tm-count">' + esc(pt.scriptCountText(val.length)) + '</span></div>' +
      '<textarea id="' + f.id + '" rows="3" maxlength="1000" placeholder="' + esc(f.ph) + '" aria-describedby="' + f.id + '-h ' + f.id + '-n">' + esc(val) + '</textarea>' +
      '<p class="tm-note" id="' + f.id + '-h">' + esc(f.help) + '</p>' +
      (f.ai && slot ? '<div class="bs-ai-slot" id="' + f.id + '-ai-s"></div>' : '') + '</div>';
  }
  // 입력 창 전체(덮개 포함, 숨김 상태). o = { name(기관명), vals(건별로 간직한 값 — 없으면 기본값) }. prep.js가 body 직계로 붙이고 dlg.open으로 연다.
  pt.scriptDialogHtml = function (o) {
    const x = o || {}, vals = x.vals || {}, aiOn = !!(x.ai && x.ai.on), slots = !!(x.ai && x.ai.slots);
    const auto = ['기관명·지역(시·도): 기관 정보', '임직원 수·예산·현 거래 은행: 기관 선정 입찰참여 관련 요약(볼 수 있는 사람에게만)',
      '승인 금액·순이익·연도: 이사회 자료(담당 영업·영업부장에게만)', '약정 시작일: 협약 개시일'];
    const groups = pt.SCRIPT_GROUPS.map(function (g) {
      return '<fieldset class="bs-grp"><legend>' + esc(g.name) + '</legend>' + (g.ai && aiOn ? pt.aiBlockHtml(x.ai) : '') + '<div class="bs-grid">' + g.keys.map(function (k) {
        const f = scriptField(k), val = str(vals[k]);
        if (f.kind === 'radio') return scriptRadio(f, val || f.def);
        return f.kind === 'area' ? scriptArea(f, val, slots) : scriptInput(f, val);
      }).join('') + '</div></fieldset>';
    }).join('');
    return '<div id="bs-dlg" class="modal-overlay" style="display:none"><div class="dlg dlg--wide" role="dialog" aria-modal="true" aria-labelledby="bs-t" aria-describedby="bs-hint">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="bs-t" tabindex="-1">' + esc(T.scriptTitle(str(x.name))) + '</h2>' +
      '<div class="dlg-acts"><button type="button" id="bs-cancel">' + esc(T.scriptCancel) + '</button><button type="button" id="bs-go" class="dlg-go">' + esc(T.scriptGo) + '</button></div></header>' +
      '<div class="dlg-note"><p class="dlg-hint" id="bs-hint">' + esc(T.scriptHint1) + '<br>' + esc(T.scriptHint2) + '</p>' +
      '<p class="dlg-hint" id="bs-busy" role="status"></p><p class="dlg-err" id="bs-err" role="alert"></p>' +
      (aiOn ? '<p class="dlg-hint" id="bs-ai-line"></p><p class="sr-only" id="bs-ai-sr" role="status"></p>' : '') + '</div>' +
      '<div class="dlg-body"><section class="bs-auto" aria-labelledby="bs-auto-h"><h3 id="bs-auto-h">' + esc(T.scriptAutoHead) + '</h3><ul>' +
      auto.map(function (a) { return '<li>' + esc(a) + '</li>'; }).join('') + '</ul><p>' + esc(T.scriptAutoNote) + '</p></section>' + groups + '</div></div></div>';
  };
  // 여러 줄 칸 사전 검사(서버 규칙과 같음: 12줄·줄당 300자·합계 1,000자). → [{ key, id, msg }] (칸마다 첫 문제 하나)
  pt.scriptCheck = function (vals) {
    const out = [];
    pt.SCRIPT_FIELDS.forEach(function (f) {
      if (f.kind !== 'area') return;
      const val = str(vals && vals[f.key]).replace(/\r\n?/g, '\n');
      if (!val.trim()) return;
      const lines = val.split('\n');
      while (lines.length && !lines[lines.length - 1].trim()) lines.pop();
      let msg = '';
      if (lines.length > SCRIPT_AREA_MAX.lines) msg = T.scriptErrLines(lines.length);
      else {
        for (let i = 0; i < lines.length; i += 1) {
          if (lines[i].length > SCRIPT_AREA_MAX.line) { msg = T.scriptErrLineLen(i + 1, lines[i].length); break; }
        }
      }
      if (!msg && val.length > SCRIPT_AREA_MAX.total) msg = T.scriptErrTotal;
      if (msg) out.push({ key: f.key, id: f.id, msg: msg });
    });
    return out;
  };
  // 입력값 → 요청 본문. 비운 칸은 키를 뺀다(서버 기본값·생략 규칙이 살도록). 라디오는 늘 값이 있다. 숫자 칸은 숫자 모양이면 숫자로 보낸다.
  pt.scriptBody = function (vals) {
    const body = {};
    pt.SCRIPT_FIELDS.forEach(function (f) {
      const v = str(vals && vals[f.key]).trim();
      if (f.kind === 'radio') { body[f.key] = v || f.def; return; }
      if (!v) return;
      body[f.key] = f.kind === 'affix' && /^\d+$/.test(v) ? Number(v) : v;
    });
    return body;
  };
  // 실패 응답 → { id(칸 id, 없으면 ''), msg }. detail = 응답 JSON의 detail. 400 BAD_VALUE만 칸을 가리킨다.
  pt.scriptError = function (status, detail) {
    const d = detail && typeof detail === 'object' ? detail : {};
    if (status === 400 && str(d.code) === 'BAD_VALUE') {
      const f = scriptField(str(d.key));
      if (f) {
        let msg;
        if (f.key === 'round') msg = T.scriptErrRound;
        else if (f.key === 'term_years') msg = T.scriptErrTerm;
        else if (f.key === 'amount_mode') msg = T.scriptErrAmount;
        else if (f.kind === 'area') msg = T.scriptErrArea(f.label);
        else msg = T.scriptErrShort(f.label, f.max);
        return { id: f.id, msg: msg };
      }
    }
    if (status === 400) return { id: '', msg: T.scriptErr400 };
    if (status === 401) return { id: '', msg: T.scriptErr401 };
    if (status === 403) return { id: '', msg: T.scriptErr403 };
    if (status === 404) return { id: '', msg: T.scriptErr404 };
    if (status === 413) return { id: '', msg: T.scriptErr413 };
    return { id: '', msg: T.scriptErr500 };
  };
  pt.scriptDoneText = function (draft) { return draft ? T.scriptDoneDraft : T.scriptDone; };

  // ── 발표 대본 'AI 초안'(NEXT 129, design-reviewer 11-27 0028_a50813cc) — 공통 AI 초안 표시. 상태·요청은 prep.js가 가진다 ──
  pt.AI_FIELDS = pt.SCRIPT_FIELDS.filter(function (f) { return f.ai === true; });
  pt.AI_KEEP_AFTER_EDIT = true;   // 사용자 결정 11-27: [칸에 넣기]/[뒤에 붙이기]를 한 칸은 사람이 고쳐 써도 ai_fields에 남긴다(되돌리기·완전히 비움만 뺀다)
  pt.AI_FETCH_MS = 540000;        // 브라우저가 기다리는 한계 9분 = 서버 마감 480초 + 60초
  pt.AI_LONG_SEC = 480;           // 이 시간이 지나면 '8분이 지났습니다' 줄

  // 단추를 그릴지(상태 조회 전 1차 판정) — 서버 규칙(담당 영업·영업부장, 4상태)과 같은 근거: viewer.is_assignee·is_head, state_cd
  pt.aiGate = function (view) {
    const v = view || {}, vw = v.viewer || {};
    return (vw.is_assignee === true || vw.is_head === true) && prep.TASK_STATES.indexOf(str(v.state_cd)) >= 0;
  };
  pt.aiElapsed = function (sec) {
    const s = Math.max(0, Math.floor(Number(sec) || 0)), m = Math.floor(s / 60), r = s % 60;
    return m ? m + '분' + (r ? ' ' + r + '초' : '') : r + '초';
  };
  pt.aiGoText = function (busy, again) { return busy ? T.aiBusy : again ? T.aiAgain : T.aiGo; };
  // 상태 응답 models → [{ id, def, off }]. 2개 이상일 때만(그 밖은 [] = 고르기 칸 없음). off = ready === false 일 때만
  pt.aiModels = function (j) {
    const src = j && Array.isArray(j.models) ? j.models : [], seen = {}, out = [];
    src.forEach(function (m) {
      const id = m && typeof m === 'object' && typeof m.id === 'string' ? m.id.trim() : '';
      if (!id || id.length > 80 || seen[id]) return;
      seen[id] = true;
      out.push({ id: id, def: m.default === true, off: m.ready === false });
    });
    return out.length >= 2 ? out : [];
  };
  // 선택할 id: 지금 값(쓸 수 있으면) → 기본(쓸 수 있으면) → 쓸 수 있는 첫 항목 → ''
  pt.aiModelPick = function (models, cur) {
    const l = models || [], ok = function (m) { return !m.off; };
    const keep = l.filter(function (m) { return m.id === cur && ok(m); })[0];
    if (keep) return keep.id;
    const d = l.filter(function (m) { return m.def && ok(m); })[0] || l.filter(ok)[0];
    return d ? d.id : '';
  };
  pt.aiModelHtml = function (models, cur, busy) {
    const l = models || [];
    if (l.length < 2) return '';
    const pick = pt.aiModelPick(l, cur);
    return '<fieldset class="bs-ai-model" id="bs-ai-model"' + (busy ? ' disabled' : '') + '><legend>' + esc(T.aiModelLegend) + '</legend><div class="bs-radios">' +
      l.map(function (m) {
        return '<label' + (m.off ? ' class="bs-off"' : '') + '><input type="radio" name="bs-ai-model" value="' + esc(m.id) + '"' + (m.id === pick ? ' checked' : '') + (m.off ? ' disabled' : '') + '> ' +
          esc(m.id + (m.def ? ' ' + T.aiModelDefault : '') + (m.off ? ' ' + T.aiModelOff : '')) + '</label>';
      }).join('') + '</div></fieldset>';
  };
  pt.aiModelQuery = function (id) { const s = str(id); return s ? '?model=' + encodeURIComponent(s) : ''; };   // amount_mode 등 다른 쿼리가 생기면 '&'로 잇는다

  // 서버 응답 → 'ok'(칸 글이 하나라도 있음) | 'blank'(전부 빔 — 칸별 사유) | 'fail'(요청 전체 실패: BUSY·COOLDOWN·BASIS_CHANGED·시간 초과·연결·모양 이상)
  pt.aiOutcome = function (res) {
    const r = res && typeof res === 'object' ? res : {}, f = r.fields && typeof r.fields === 'object' ? r.fields : {};
    if (pt.AI_FIELDS.some(function (x) { return str(f[x.key]).trim() !== ''; })) return 'ok';
    const why = str(r.reason);
    return why === 'ALL_BLANKED' || why === 'NO_BASIS' ? 'blank' : 'fail';
  };
  pt.aiReasonText = function (code) { return T.aiWhy[str(code)] || T.aiWhyDefault; };
  // → { 칸key: { text, pre } | { text:'', why } } — pre = 확정 전 자료 기준(요청 단위 basis.draft)
  pt.aiBoxes = function (res) {
    const r = res || {}, f = r.fields || {}, why = r.empty_reasons || {}, pre = !!(r.basis && r.basis.draft === true), out = {};
    pt.AI_FIELDS.forEach(function (x) {
      const text = str(f[x.key]).trim();
      out[x.key] = text ? { text: text, pre: pre } : { text: '', why: pt.aiReasonText(why[x.key]) };
    });
    return out;
  };
  // 공고 파일 사용 여부 줄 하나. USED는 파일명·읽은 갈래 이름·잘림으로 조립, 나머지는 T.aiNoticeText 표, 표에 없는 코드(NONE·OFF·NOT_SENT 포함)는 NONE 문구.
  pt.aiNoticeLine = function (basis) {
    const b = basis || {}, code = str(b.notice);
    if (code !== 'USED') return T.aiNoticeText[code] || T.aiNoticeText.NONE;
    const nm = str(b.notice_file && b.notice_file.name).trim(), max = T.aiNoticeNameMax;
    const name = nm.length > max ? nm.slice(0, max) + '…' : nm;
    const names = (Array.isArray(b.notice_parts) ? b.notice_parts : []).map(function (c) { return T.aiNoticePartName[str(c)]; }).filter(Boolean);
    return T.aiNoticeUsed(name, names, b.notice_trimmed === true);
  };
  // 근거 줄들(쓰지 않은 자료는 뺀다). 공고 파일 줄은 pt.aiNoticeLine이 만든다(5-5) — 줄은 aiBasisHtml에서 esc.
  pt.aiBasisLines = function (res) {
    const r = res || {}, b = r.basis || {}, f = r.fields || {}, lab = { CONFIRMED: '(확정)', CURRENT: '(확정 전)' }, used = [], out = [];
    if (str(f.intro).trim()) used.push('기관 정보');   // 사전 설명 글이 왔다 = 기관 정보를 근거로 삼았다(서버 askable 규칙)
    if (lab[b.summary]) used.push('요약서' + lab[b.summary]);
    if (lab[b.board]) used.push('이사회 자료' + lab[b.board]);
    if (used.length) out.push(T.aiBasisHead + used.join(', '));
    const nl = pt.aiNoticeLine(b);
    if (nl) out.push(nl);
    const mdl = str(r.model).trim();   // 서버가 실제로 쓴 모델(esc는 aiBasisHtml)
    if (mdl) out.push(T.aiModelLine + (mdl.length > 60 ? mdl.slice(0, 60) + '…' : mdl));
    return out;
  };
  pt.aiBasisHtml = function (lines) { return (lines || []).map(function (l) { return '<p class="tm-note">' + esc(l) + '</p>'; }).join(''); };
  // 요청 전체 실패 → 고정 줄 문장. status: HTTP 상태(네트워크·시간 초과는 0), reason: 200 본문의 reason 또는 클라이언트가 정한 TIMEOUT·UNREACHABLE
  pt.aiFailText = function (status, reason, detail) {
    const s = Number(status) || 0, why = str(reason);
    if (s === 400 && detail && typeof detail === 'object' && str(detail.key) === 'model') return T.aiErrModel;
    if (s === 401) return T.scriptErr401;
    if (s === 403) return T.aiErr403;
    if (s === 404) return T.aiErr404;
    if (s === 409) return T.aiErr409;
    if (s === 503) return T.aiErrConnect;
    if (why === 'BUSY') return T.aiErrBusy;
    if (why === 'COOLDOWN') return T.aiErrCooldown;
    if (why === 'TIMEOUT') return T.aiErrTimeout;
    if (why === 'BASIS_CHANGED') return T.aiErrBasis;
    if (why === 'TOO_LONG') return T.aiErrTooLong;
    if (why === 'UNREACHABLE' || why === 'MODEL_MISSING') return T.aiErrConnect;
    return T.aiErr500;   // LLM_ERROR·BAD_OUTPUT·그 밖
  };
  // 고정 줄 모델 { a, t, b, btn:'stop'|'show'|'', err } — t는 경과 시간(--mono로 감싼다). st.kind = busy|long|arrived|allblank|stopped|fail
  pt.aiLine = function (st) {
    const x = st || {}, ln = T.aiLn;
    if (x.kind === 'busy') return { a: ln.busy[0], t: pt.aiElapsed(x.sec), b: ln.busy[1], btn: 'stop', err: false };
    if (x.kind === 'long') return { a: ln.long, t: '', b: '', btn: 'stop', err: false };
    if (x.kind === 'arrived') {
      const blanks = x.blanks || [], t = pt.aiElapsed(x.sec);
      if (!blanks.length) return { a: ln.arrived2[0], t: t, b: ln.arrived2[1], btn: 'show', err: false };
      return { a: ln.arrived1[0], t: t, b: ln.arrived1[1] + blanks[0] + scriptEunNeun(blanks[0]) + ln.arrived1[2], btn: 'show', err: false };   // 칸이 2개라 빈 칸은 하나
    }
    if (x.kind === 'allblank') return { a: ln.allBlank, t: '', b: '', btn: '', err: false };
    if (x.kind === 'stopped') return { a: ln.stopped, t: '', b: '', btn: '', err: false };
    if (x.kind === 'fail') return { a: str(x.msg), t: '', b: '', btn: '', err: true };
    return null;
  };
  pt.aiLinePlain = function (l) { return l ? str(l.a) + str(l.t) + str(l.b) : ''; };
  pt.aiLineHtml = function (l) {
    if (!l) return '';
    const btn = l.btn === 'stop' ? '<button type="button" data-ai-act="stop">' + esc(T.aiStop) + '</button>'
      : l.btn === 'show' ? '<button type="button" data-ai-act="show">' + esc(T.aiShow) + '</button>' : '';
    return '<span class="bs-ai-lt">' + esc(l.a) + (l.t ? '<span class="m" id="bs-ai-time">' + esc(l.t) + '</span>' : '') + esc(l.b) + '</span>' + btn;
  };
  // 묶음 머리 아래 단추 블록. o = { busy, again, basis[] }
  pt.aiBlockHtml = function (o) {
    const x = o || {}, basis = x.basis || [];
    return '<div class="bs-ai" id="bs-ai"><button type="button" id="bs-ai-go" aria-describedby="bs-ai-h"' + (x.busy ? ' aria-disabled="true"' : '') + '>' + esc(pt.aiGoText(x.busy, x.again)) + '</button>' +
      '<p class="tm-note" id="bs-ai-h">' + esc(x.again ? T.aiHelpAgain : T.aiHelp) + '</p>' +
      pt.aiModelHtml(x.models, x.model, x.busy) +
      '<div class="bs-ai-basis" id="bs-ai-basis"' + (basis.length ? '' : ' hidden') + '>' + pt.aiBasisHtml(basis) + '</div></div>';
  };
  pt.aiPutLabel = function (f, append) {
    return { text: append ? T.aiAppend : T.aiPut, aria: f.label + (append ? ' 칸 뒤에 AI 초안 붙이기' : ' 칸에 AI 초안 넣기') };
  };
  // 칸 아래 자리 안쪽: [넣은 뒤 표시 줄] + [초안 상자 | 사유 상자]. st = { box:{text,pre}|{text:'',why}|null, mark:{undo}|null, append }. 본문은 esc 뒤 CSS pre-wrap
  pt.aiSlotHtml = function (f, st) {
    const x = st || {}, b = x.box, id = f.id, key = esc(f.key);
    let h = '';
    if (x.mark) {
      h += '<p class="tm-note bs-ai-mark" id="' + id + '-aim">' + esc(T.aiMark) +
        (x.mark.undo != null ? '<button type="button" data-ai-act="undo" data-key="' + key + '" aria-label="' + esc(f.label + ' 칸 되돌리기') + '">' + esc(T.aiUndo) + '</button>' : '') + '</p>';
    }
    if (!b) return h;
    const head = '<div class="bs-draft-h"><h3 id="' + id + '-ai-h" tabindex="-1">' + esc(T.aiTitle) + '<span class="sr-only">, ' + esc(f.label) + '</span></h3>';
    if (b.text) {
      const put = pt.aiPutLabel(f, !!x.append);
      return h + '<section class="bs-draft" id="' + id + '-ai" aria-labelledby="' + id + '-ai-h">' + head +
        '<span class="bs-tag">' + esc(T.aiChipCheck) + '</span>' + (b.pre ? '<span class="bs-tag bs-tag-pre">' + esc(T.aiChipPre) + '</span>' : '') + '</div>' +
        '<p class="bs-draft-txt">' + esc(b.text) + '</p>' +
        '<p class="tm-note bs-draft-err" id="' + id + '-ai-e" role="status"></p>' +
        '<div class="bs-draft-acts"><button type="button" data-ai-act="put" data-key="' + key + '" aria-label="' + esc(put.aria) + '" aria-describedby="' + id + '-ai-e">' + esc(put.text) + '</button>' +
        '<button type="button" data-ai-act="drop" data-key="' + key + '" aria-label="' + esc(f.label + ' AI 초안 버리기') + '">' + esc(T.aiDrop) + '</button>' +
        '<span class="tm-count">' + esc(T.aiChars(b.text.length)) + '</span></div></section>';
    }
    return h + '<section class="bs-draft bs-draft--empty" id="' + id + '-ai" aria-labelledby="' + id + '-ai-h">' + head + '</div>' +
      '<p class="bs-draft-txt">' + esc(b.why) + '</p>' +
      '<div class="bs-draft-acts"><button type="button" data-ai-act="dismiss" data-key="' + key + '" aria-label="' + esc(f.label + ' AI 초안 알림 닫기') + '">' + esc(T.aiDismiss) + '</button></div></section>';
  };
  // 칸 글 뒤에 빈 줄 하나를 두고 초안을 붙인다(칸이 비면 초안만). 한도(SCRIPT_AREA_MAX 12줄·줄당 300자·합계 1,000자)를 넘으면 err를 돌려주고 넣지 않는다.
  pt.aiMerge = function (cur, draft) {
    const c = str(cur).replace(/\r\n?/g, '\n').replace(/\s+$/, ''), d = str(draft).replace(/\r\n?/g, '\n').trim();
    const append = c.trim() !== '', value = append ? c + '\n\n' + d : d;
    const lines = value.split('\n');
    while (lines.length && !lines[lines.length - 1].trim()) lines.pop();
    let err = '';
    if (value.length > SCRIPT_AREA_MAX.total) err = append ? T.aiOverTotal(c.length, d.length) : T.scriptErrTotal;
    else if (lines.length > SCRIPT_AREA_MAX.lines) err = append ? T.aiOverLines : T.scriptErrLines(lines.length);
    else {
      for (let i = 0; i < lines.length; i += 1) {
        if (lines[i].length > SCRIPT_AREA_MAX.line) { err = T.scriptErrLineLen(i + 1, lines[i].length); break; }
      }
    }
    return { value: value, append: append, err: err };
  };
  // 'AI 칸'으로 시스템 기록에 남길 키들(Word 요청의 ai_fields — Word에는 표시하지 않는다). marks = { key: { after } }
  pt.aiFieldsOf = function (marks, vals, keep) {
    const k = keep === undefined ? pt.AI_KEEP_AFTER_EDIT : keep, out = [];
    pt.AI_FIELDS.forEach(function (f) {
      const m = marks && marks[f.key];
      if (!m) return;
      const v = str(vals && vals[f.key]).trim();
      if (!v) return;                                   // 비운 칸은 뺀다
      if (k || v === str(m.after).trim()) out.push(f.key);
    });
    return out;
  };
  // 닫기 확인: '' | 'busy'(만드는 중) | 'draft'(넣지 않은 초안). ai = prep.js의 sc.ai { busy, boxes }
  pt.aiDirtyKind = function (ai) {
    if (!ai) return '';
    if (ai.busy) return 'busy';
    const boxes = ai.boxes || {};
    return Object.keys(boxes).some(function (k) { return boxes[k] && boxes[k].text; }) ? 'draft' : '';
  };
  pt.aiHold = function (ai) { return pt.aiDirtyKind(ai) !== ''; };   // Word 성공 뒤에도 창을 유지할 조건 = 닫기 확인 조건
  pt.aiDirtyText = function (kind) { return kind === 'busy' ? T.aiDirtyBusy : T.aiDirtyDraft; };
  // Content-Disposition의 filename*=UTF-8''… → 파일 이름(읽을 수 없거나 경로·제어 문자가 있으면 기본 이름)
  pt.SCRIPT_FILE_DEFAULT = '발표대본.docx';
  pt.scriptFileName = function (disposition) {
    const m = /filename\*\s*=\s*UTF-8''([^;\s]+)/i.exec(str(disposition));
    let n = '';
    if (m) { try { n = decodeURIComponent(m[1]); } catch (e) { n = ''; } }
    n = n.replace(/[\\\/:*?"<>|\u0000-\u001f]/g, '_').trim();
    return n || pt.SCRIPT_FILE_DEFAULT;
  };

  const PROPOSAL_STATES = ['IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING'];

  // ── 단계별 '완료 조건' 줄(design-reviewer 11-27 0003 F7) ──
  // 문안: 단계 코드별 정본은 T.cond. 모르는 단계면 빈 문자열.
  pt.condText = function (s, view) {
    const C = T.cond;
    switch (s.id) {
      case 'START': return (view && view.state_cd === 'OPEN_PENDING') || !prep.isNewStartFlow((view || {}).viewer) ? C.startOpen : C.start;
      case 'NOTICE_CHECK': return C.notice;
      case 'INST_ANALYSIS': return C.inst;
      case 'PROFIT': return C.profit;
      case 'BOARD_DOC': return C.stageBoard;
      case 'FIN_COMMITTEE': case 'BIZ_COMMITTEE': return C.stageCommittee;
      case 'RATE_PRE': return C.stageRate;
      case 'PROPOSAL': return C.proposal;
      case 'SUBMIT_DOCS': return C.submitDocs;
      case 'RESULT': return C.result;
      case 'AGREE_LEGAL': return C.agree;
      default: break;
    }
    if (s.kind === 'group') return C.group((s.subs || []).length);
    if (s.kind === 'manual') return C.manual;
    return '';
  };
  // 제목 바로 아래 한 줄. 끝난 건(CANCELLED)이면 그리지 않는다. 완료·대상 아님으로 닫혔으면 같은 줄이 '표시됨'으로 바뀐다.
  pt.condHtml = function (s, view, row, marks) {
    const v = view || {};
    if (str(v.state_cd) === 'CANCELLED') return '';
    if (pt.isPrep4(s)) return '';   // 새 4단계는 완료 조건 체크 목록(pt.p4BodyHtml)이 대신한다(12-07)
    if (pt.finStep(v, s)) return '';   // 탈락으로 마친 단계 — '비대상으로 표시됨'이 아니라 아래 칸 줄의 '탈락으로 마침'이 말한다(12-13)
    const stg = pt.stageOf(v, s);
    if (stg) return pt.stageOkHtml(s, v, stg);   // 5·6·7단계는 서버 stages로 그린다
    const text = pt.condText(s, v);
    if (!text) return '';
    const st = pt.stepState(s, v, row, marks);
    if (st.closed && st.glyph === 'done') return '<p class="ts-okline is-note" role="note">' + pb.glyphSvg('done') + '<span><b>' + esc(T.cond.done) + '</b></span></p>';   // 닫힌 단계는 상태 낱말만
    if (st.closed && st.glyph === 'na') return '<p class="ts-okline is-note" role="note">' + pb.glyphSvg('na') + '<span><b>' + esc(s.cd === 'RESULT' ? pb.RESULT_NA_NAME + '로 표시됨' : T.cond.na) + '</b></span></p>';
    return '<p class="ts-okline is-note" role="note"><span><b>' + esc(T.cond.lead) + '</b></span>' + guide.helpBtn('ts-cond', '완료 조건 보기') + '</p>' +
      '<template id="ts-cond-tpl" data-title="' + esc(s.label + ' ' + T.cond.lead) + '"><p>' + esc(text) + '</p></template>';
  };

  // ── 이사회 결과 문서 밑의 개최일 줄(F8). b = stepBoard 결과. 자료 상태가 ok가 아니면 그리지 않는다(오독 방지). ──
  // 결과(가결·부결)가 있고 날짜가 있으면 '개최일', 일정만 있으면 '이사회 날짜(예정)', 날짜가 없으면 '등록 전' + 누가 적는지.
  pt.resDateHtml = function (b) {
    if (!b || b.state !== 'ok') return '';
    const res = str(b.resultCd) === 'PASSED' || str(b.resultCd) === 'REJECTED';
    const date = str(b.meeting);
    // 안건 번호: 결과(가결·부결)가 있을 때만 같은 dl에 더한다. 번호가 없으면 '등록 전'.
    const ag = str(b.agendaNo);
    const agDiv = res ? '<div><dt>' + esc(T.agendaNo) + '</dt><dd>' + (ag ? '<span class="m">' + esc(ag) + '</span>' : esc(T.dateNone)) + '</dd></div>' : '';
    const dl = function (dt, dd) { return '<dl class="ts-facts"><div><dt>' + esc(dt) + '</dt><dd>' + dd + '</dd></div>' + agDiv + '</dl>'; };
    if (date) return dl(res ? T.dateHeld : T.dateSched, '<span class="m">' + esc(date) + '</span>');
    return dl(T.dateHeld, esc(T.dateNone)) + (b.canResult === true ? '' : note(T.schedView));
  };

  // ════════════════════════════════════════════════════════════════
  // 제출서류 단계(id SUBMIT_DOCS) — design-reviewer 2026-12-03_0018_a90671f8 (시안 C + D2 합본), 서버 PrepSubmitDocService.list()/snap().
  // 단계 번호는 문구·코드에 쓰지 않는다(단계 id·이름만). 공고에서 온 모든 글(이름·부수·비고·서식·묶음·원문 줄·안내·파일 이름)은 esc()로만 넣는다.
  // 이 아래는 순수 함수다(노드 시험 대상). 요청·창·키보드는 prep.js가 맡는다.
  // ════════════════════════════════════════════════════════════════
  function stepName(id) { const s = pt.STEPS.filter(function (x) { return x.id === id; })[0]; return s ? s.label : ''; }
  function fileRef(name) { return name ? '공고 파일 \'' + name + '\'' : '공고 파일'; }
  function arr(v) { return Array.isArray(v) ? v : []; }
  function bn(text) {   // 숫자만 굵게(이름·파일이 든 글에는 쓰지 않는다). 이스케이프 문자(&#39; 등)의 숫자는 건드리지 않는다
    return esc(text).replace(/&#\d+;|\d+/g, function (s) { return s.charAt(0) === '&' ? s : '<b>' + s + '</b>'; });
  }
  const SD_FAIL_VIEW = '아직 제출서류 목록이 없습니다. 공고 파일을 읽을 수 없어 담당 영업이 직접 적습니다.';
  T.sd = {
    secList: '제출서류 목록', secMark: '완료 체크', noGroup: '묶음 없음',
    importBtn: 'AI-서류 목록 확인하기', add: '서류 추가',
    rowAdd: '행 추가', drCap: '직접 적는 서류 (저장 전)', drDel: '삭제', drDelHead: '줄 삭제', drSave: '저장', drSaving: '저장하는 중…',
    drNameEmpty: function (j) { return (j + 1) + '번째 줄의 서류 이름을 적으세요.'; },
    drStopped: function (done, left) { return '서류 ' + done + '개를 추가했습니다. 나머지 ' + left + '개는 저장하지 못해 표에 남겼습니다. '; },
    drNone: '저장할 서류가 없습니다. 서류 이름을 적으세요.',
    loading: '제출서류 목록을 불러오는 중…',
    loadErr: '제출서류 목록을 불러오지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 이 단계를 다시 여세요.',
    noView: '이 건의 제출서류 목록을 볼 권한이 없습니다.',
    later: '담당자 지정이 끝나면 제출서류 목록을 만들 수 있습니다.',
    cols: ['번호', '준비됨', '서류 이름', '부수', '구분'],
    noUpload: '이 화면에는 파일을 올리지 않습니다.',
    noUploadView: '이 화면에는 파일을 올리지 않습니다. 목록과 체크는 이 건의 담당 영업이 합니다.',
    roEnded: '끝난 건이라 서류 목록을 고치지 않습니다.',
    roState: '담당자 지정이 끝나 사전준비가 진행 중일 때 서류 목록을 고칠 수 있습니다.',
    full: function (max) { return '서류가 ' + max + '개라 더 추가할 수 없습니다. 쓰지 않는 서류는 [미사용으로] 옮겨도 ' + max + '개에 그대로 들어갑니다.'; },
    reqSum: function (m, n) { return '필수 ' + m + '개 중 ' + n + '개 준비됨'; },
    reqAll: function (m) { return '필수 ' + m + '개 모두 준비됨'; },
    goMark: '완료 체크로 가기',
    markByOwner: '완료 표시는 담당 영업이 합니다.',
    warnMarked: function (k) { return '완료로 표시됐지만 필수 서류 ' + k + '개가 아직 체크되지 않았습니다.'; },
    reqNone: '필수로 정한 서류가 없어 제안 준비 현황 표에는 숫자가 나오지 않습니다.',
    subSum: function (o) {
      const p = [];
      if (o.optTotal > 0) p.push('선택 ' + o.optTotal + '개 중 ' + o.optReady + '개 준비됨');
      if (o.na > 0) p.push('해당 없음 ' + o.na + '개');
      if (o.unused > 0) p.push('미사용 ' + o.unused + '개');
      return p.length ? p.join(', ') + ' (숫자에 넣지 않음)' : '';
    },
    grpSum: function (m, n) { return '필수 ' + m + '개 중 ' + n + '개'; },
    grpAll: function (m) { return '필수 ' + m + '개 모두 준비됨'; },
    grpNone: '필수 서류 없음',
    srcDone: function (when, file, page, n, g, same) {
      return (when ? when + '에 ' : '') + fileRef(file) + (page ? ' (p.' + page + ')' : '') + '에서 불러온 서류 ' + n + '개가 목록에 있습니다.' + (g > 0 ? ' 묶음 ' + g + '개로 나눴습니다.' : '') + (same > 0 ? ' 이름이 같은 ' + same + '개는 건너뛰었습니다.' : '');
    },
    srcHave: function (file, edit) {   // 담당은 본문에 안내를 두지 않는다(12-12). 보기 전용만 한 줄
      return edit ? '' : fileRef(file) + '이 있습니다. 목록은 이 건의 담당 영업이 만듭니다.';
    },
    // 막힌 [AI-서류 목록 확인하기]를 눌렀을 때 상태 줄에 한 줄
    cantImport: function (reason, blockReason) {
      if (blockReason === 'LEAD_LOCKED') return '확인 결재 중이거나 확인이 끝나 지금은 반영할 수 없습니다.';
      return reason === 'NO_NOTICE'
        ? '공고 파일이 아직 없어 불러올 수 없습니다. \'' + stepName('NOTICE_CHECK') + '\' 단계에서 공고문을 올린 뒤 다시 누르세요.'
        : '지금은 서류 목록을 불러올 수 없습니다. 결재가 진행 중이면 끝난 뒤 다시 누르세요.';
    },
    srcReading: function (file) { return fileRef(file) + '을 읽는 중…'; },
    newB: '새 공고 있음',
    newEdit: function (file) { return (file ? fileRef(file) + '가 새로 올라왔습니다.' : '새 공고 파일이 올라왔습니다.') + ''; },
    newView: function (file) { return (file ? fileRef(file) + '가 새로 올라왔습니다.' : '새 공고 파일이 올라왔습니다.') + ' 목록은 이 건의 담당 영업이 고칩니다.'; },
    caution: '공고문 주의 문구', refB: '공고문 안내', refNote: '(서류로 넣지 않음)',
    refEdit: '공고문이 다른 문서에서 정하는 서류가 있다고 적고 있습니다. 그 문서를 보고 필요한 서류를 [서류 추가]로 적으세요.',
    refView: '공고문이 다른 문서에서 정하는 서류가 있다고 적고 있습니다. 그 문서의 서류는 이 건의 담당 영업이 목록에 더합니다.',
    from: function (file, grp, page) { return '출처: ' + fileRef(file) + ', 제출서류 표 \'' + grp + '\' 칸' + (page ? ' (p.' + page + ')' : ''); },
    origShow: function (n) { return n == null ? '원문 보기' : '원문 ' + n + '줄 보기'; },
    origHide: function (n) { return n == null ? '원문 접기' : '원문 ' + n + '줄 접기'; },
    origLoading: '원문을 불러오는 중…',
    origErr: '원문을 불러오지 못했습니다. 잠시 뒤 다시 누르세요.',
    origLabel: function (g) { return g + ' 묶음 원문'; },
    toItem: function (pos) { return pos + '번'; },
    toItemTail: ' 서류', toUnusedTail: ' (미사용)',
    toRole: { GROUP: '묶음 제목', FORM: '서식', MEMO: '비고', CAUTION: '주의 문구', REF: '안내', PARENT: '하위 서류의 윗줄', OTHER: '서류 아님', PII: '표시 안 함' },
    toSkipped: '건너뜀(같은 이름)', textHidden: '(개인정보로 보여 표시하지 않음)',
    kindReq: '필수', kindOpt: '선택', kindNa: '해당 없음', naNone: '사유 미입력',
    stReady: '준비됨', stNot: '준비 전',
    metaMemo: function (v) { return '비고: ' + v; }, metaForm: function (v) { return '서식: ' + v; }, metaManual: '직접 추가', metaFrom: function (v) { return '원래 묶음: ' + v; },
    unusedSum: function (k) { return '미사용 서류 ' + k + '개'; },
    unusedHintEdit: '[미사용으로] 옮긴 서류입니다. 숫자에 넣지 않고, 공고에서 다시 불러와도 후보에서 고를 수 없습니다. 줄을 누르면 준비 서류로 되돌릴 수 있습니다.',
    unusedHintView: '[미사용으로] 옮긴 서류입니다. 숫자에 넣지 않고, 공고에서 다시 불러와도 후보에서 고를 수 없습니다.',
    srOff: ' (해당 없음이라 체크하지 않음)', srUnused: ' (미사용 서류)',
    capGrp: function (g, txt) { return g + ' 묶음 서류 (' + txt + ')'; },
    capAll: function (txt) { return '제출서류 목록 (' + txt + ')'; },
    capEmpty: '제출서류 목록 (비어 있음)', capUnused: '미사용 서류',
    emptyUnused: '준비 서류가 없습니다.',
    emptyEdit: '서류 목록이 비어 있습니다. [서류 추가]로 적으세요. 여러 줄을 한 번에 붙여 넣을 수 있습니다.',
    emptyEditRow: '제출서류 목록이 없습니다.',
    emptyView: '아직 제출서류 목록이 없습니다.',
    failHead: '제출서류 목록을 읽지 못했습니다', failHeadView: '제출서류 목록이 아직 없습니다', capFail: '제출서류 목록 (확인하지 못함)', failRow: '제출서류 목록을 확인하지 못했습니다.',
    // 못 가져온 사유(서버 import.last_run.result·import.reason_now) → 담당·보기만 문장
    fail: function (code, file, edit) {
      const f = fileRef(file);
      switch (code) {
        case 'NO_NOTICE': return edit
          ? ''
          :'아직 제출서류 목록이 없습니다. 공고 파일이 올라오면 이 건의 담당 영업이 목록을 만듭니다.';
        case 'PII_UNCHECKED': return edit
          ? f + '은 아직 개인정보 검사를 지나지 않아 읽지 않았습니다. 검사가 끝난 파일이면 [AI-서류 목록 확인하기]를 다시 누르고, 검사하지 못한 파일이면 hwpx·docx·글자 있는 pdf로 다시 올리세요. 그동안 [서류 추가]로 적을 수 있습니다.'
          : '아직 제출서류 목록이 없습니다. 공고 파일의 개인정보 검사가 끝나면 담당 영업이 목록을 만듭니다.';
        case 'NO_TEXT_PDF': return edit
          ? f + '에서 글자를 꺼낼 수 없습니다(스캔본이거나 글꼴이 그림으로 들어간 PDF). 같은 공고의 hwpx·docx 파일을 올리거나 [서류 추가]로 적으세요.'
          : SD_FAIL_VIEW;
        case 'NO_SECTION': return edit
          ? f + '에서 \'제출서류\'나 \'구비서류\' 제목을 찾지 못했습니다. 공고문의 제출서류 부분을 보고 [행 추가]나 [서류 추가]로 적으세요. 여러 줄을 한 번에 붙여 넣을 수 있습니다.'
          : SD_FAIL_VIEW;
        default: return edit   // READ_FAILED·모르는 코드
          ? f + '을 읽지 못했습니다. 시간이 오래 걸려 끊긴 것일 수 있으니 잠시 뒤 [AI-서류 목록 확인하기]를 다시 눌러 보세요. 그래도 되지 않으면 같은 공고의 hwpx·docx·pdf 파일을 올리거나 [서류 추가]로 적으세요.'
          : SD_FAIL_VIEW;
      }
    },
    // 반영 뒤 상태 줄(design-reviewer 2026-12-12_1756_ac335665 6-4)
    okImport: function (n, same, pii) {
      const piiTail = pii > 0 ? ' 개인정보로 보여 넣지 않은 서류가 ' + pii + '개 있습니다.' : '';
      return n > 0
        ? '서류 ' + n + '개를 제출 서류에 반영했습니다.' + (same > 0 ? ' 이미 목록이나 미사용에 있는 ' + same + '개는 건너뛰었습니다.' : '') + piiTail
        : '반영한 서류가 없습니다.' + (same > 0 ? ' 고른 서류 ' + same + '개가 그사이 목록이나 미사용에 들어가 있었습니다.' : '') + piiTail;
    },
    // AI-서류 목록 확인하기 팝업(.dlg.dlg--wide #sdi-dlg)
    sdiTitle: 'AI-서류 목록 확인하기', sdiGo: '제출 서류 반영', sdiGoBusy: '반영하는 중…', sdiAll: '모두 선택', sdiNone: '모두 해제', sdiRetry: '다시 확인',
    sdiOrigShow: '원문 줄 보기', sdiOrigHide: '원문 줄 접기',
    sdiHint: function (file) { return fileRef(file) + '에서 읽은 서류 후보입니다. 넣을 서류를 고른 뒤 [' + T.sd.sdiGo + ']을 누르세요. 고른 서류는 구분 \'필수\'로 들어갑니다.'; },
    sdiLoading: '서류 목록을 불러오는 중…',
    sdiReading: '공고에서 서류 목록을 읽는 중입니다. 잠시 뒤 다시 눌러 주세요.',   // status READING(서버가 미리 읽는 중) — 기다리는 스피너 없이 [다시 확인]
    sdiLive: function (n, k) { return '서류 후보 ' + n + '개를 읽었습니다. 고를 수 있는 서류는 ' + k + '개입니다.'; },
    sdiCols: ['고름', '서류 이름', '부수'],
    sdiGrpCap: function (g, n) { return g + ' 묶음 후보 (' + n + '개)'; },
    sdiGrpN: function (n) { return '서류 ' + n + '개'; },
    sdiChipLive: '이미 목록에 있음', sdiChipUnused: '미사용에 있음',
    sdiCopies: function (v) { return '부수: ' + v; },
    sdiSrc: function (page, line, note) { return '원문 ' + (page > 0 ? page + '쪽 ' : '') + line + '번째 줄 「' + note + '」'; },
    sdiCount: function (s, can) { return (s > 0 ? '고른 서류 ' + s + '개, ' : '') + '더 넣을 수 있는 서류 ' + can + '개'; },
    sdiOver: function (s, can) { return '더 넣을 수 있는 서류는 ' + can + '개입니다. 고른 서류 ' + s + '개 중 ' + (s - can) + '개를 빼야 반영할 수 있습니다.'; },
    sdiFull: function (max) { return '서류가 ' + max + '개라 더 넣을 수 없습니다. 쓰지 않는 서류를 [미사용으로] 옮겨도 ' + max + '개에 그대로 들어갑니다.'; },
    sdiZero: '넣을 서류를 고르세요.',
    sdiAllHave: '공고의 서류가 모두 목록이나 미사용에 있어 더 넣을 서류가 없습니다.',
    sdiNoCand: '공고에서 읽은 서류가 없습니다. 창을 닫고 [행 추가]나 [서류 추가]로 적으세요.',
    sdiUnusedNote: '미사용에 있는 서류는 창을 닫고 목록 아래 \'미사용 서류\'에서 다시 올릴 수 있습니다.',
    sdiPii: function (n) { return '개인정보로 보이는 글이 있어 후보에서 뺀 서류가 ' + n + '개 있습니다. 공고 원문을 보고 필요하면 창을 닫고 [서류 추가]로 적으세요.'; },
    sdiSame: function (n) { return '공고 안에서 이름이 겹친 서류 ' + n + '개는 한 번만 보입니다.'; },
    sdiDirty: '닫으면 고른 내용이 사라집니다.',
    sdiFail: function (code, file) {
      const f = fileRef(file);
      switch (code) {
        case 'NO_NOTICE': return '올린 공고 파일이 없어 불러올 서류가 없습니다. \'' + stepName('NOTICE_CHECK') + '\' 단계에서 공고문을 올린 뒤 다시 누르세요. 지금은 창을 닫고 [행 추가]나 [서류 추가]로 직접 적을 수 있습니다.';
        case 'PII_UNCHECKED': return f + '은 아직 개인정보 검사를 지나지 않아 읽지 않았습니다. 검사가 끝나면 다시 누르세요. 검사할 수 없는 파일이면 hwpx·docx·글자가 있는 pdf로 다시 올리세요.';
        case 'NO_TEXT_PDF': return f + '에서 글자를 꺼낼 수 없습니다(스캔본이거나 글자가 그림으로 들어간 PDF). 같은 공고의 hwpx·docx 파일을 올리거나, 창을 닫고 [행 추가]나 [서류 추가]로 적으세요.';
        case 'NO_SECTION': return f + '에서 \'제출서류\'나 \'구비서류\' 제목을 찾지 못했습니다. 공고문의 제출서류 부분을 보고, 창을 닫은 뒤 [행 추가]나 [서류 추가]로 적으세요.';
        default: return f + '을 읽지 못했습니다. 시간이 오래 걸려 끊겼을 수 있으니 잠시 뒤 [' + T.sd.sdiRetry + ']을 누르세요. 그래도 되지 않으면 같은 공고를 hwpx·docx·pdf로 다시 올리거나 [행 추가]나 [서류 추가]로 적으세요.';
      }
    },
    sdiErrConn: '후보를 불러오지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 [다시 확인]을 누르세요.',
    sdiErrBusy: '후보를 불러오지 못했습니다. 다른 담당자가 지금 공고 파일을 읽는 중입니다. 잠시 뒤 [다시 확인]을 누르세요.',
    sdiPostConn: '반영하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 누르세요.',
    sdiPostBusy: '반영하지 못했습니다. 다른 담당자가 지금 공고 파일을 읽는 중입니다. 잠시 뒤 다시 누르세요.',
    sdiPost400: '반영하지 못했습니다. 창을 닫고 [AI-서류 목록 확인하기]를 다시 누르세요.',
    sdiStale: '그사이 목록이나 공고 파일이 바뀌어 반영하지 않았습니다. 후보를 다시 읽었으니 다시 고른 뒤 [제출 서류 반영]을 누르세요.',
    sdiLimit: function (can) { return '그사이 서류가 늘어 더 넣을 수 있는 서류가 ' + can + '개입니다. 고른 서류를 ' + can + '개 이하로 줄인 뒤 다시 누르세요.'; },
    okAdd: function (k) { return '서류 ' + k + '개를 추가했습니다.'; },
    okEdit: function (nm, renamed) { return renamed ? '\'' + nm + '\'으로 바꿨습니다. 이름이 바뀌어 \'준비됨\' 체크가 풀렸습니다.' : '\'' + nm + '\'을 수정했습니다.'; },
    okUnuse: function (nm) { return '\'' + nm + '\'을 미사용 서류로 옮겼습니다. 목록 아래 \'미사용 서류\'에서 다시 올릴 수 있습니다.'; },
    okRestore: function (nm) { return '\'' + nm + '\'을 준비 서류로 다시 올렸습니다.'; },
    listFail: '최신 목록을 불러오지 못했습니다. 잠시 뒤 이 단계를 다시 여세요.',
    // 창
    dlgEditTitle: '제출서류 수정', dlgUnusedTitle: '미사용 서류', dlgAddTitle: '제출서류 추가',
    btnClose: '닫기', btnCancel: '취소', btnSave: '저장', btnSaving: '저장하는 중…', btnUnuse: '미사용으로', btnRestore: '준비 서류로 올리기',
    cfUnuse: '고친 내용은 저장하지 않고 미사용으로 옮깁니다.', cfGo: '저장하지 않고 옮기기', cfKeep: '계속 작성',
    fName: '서류 이름', fNameHelp: '이름을 바꾸면 \'준비됨\' 체크가 풀립니다. 바뀐 서류를 다시 확인한 뒤 체크하세요.',
    fNameEmpty: '서류 이름을 적으세요.',
    fGroup: '묶음', fCopies: '부수', fCopiesPh: '예) 각 1부, 13부(원본 1, 사본 12)', fCopiesHelp: '공고문에 적힌 대로 적습니다. 비워 두면 표에 \'—\'로 보입니다.',
    fKind: '구분', fNa: '해당 없음 사유', fNaPick: '사유를 고르세요', fNaEmpty: '해당 없음 사유를 고르세요.',
    fMemo: '비고', fMemoPh: '예) 대리인 접수 시, 최근 3개월 이내 발행', fMemoHelp: '조건이 붙은 서류는 \'필수\'로 두고 조건을 여기에 적습니다. 해당이 없으면 구분을 \'해당 없음\'으로 바꾸세요.',
    fForm: '서식',
    fLines: '서류 이름', fLinesPh: '예)\n사업자등록증 사본\n법인 인감증명서\n사용인감계',
    fLinesHelp: '한 줄에 서류 하나씩 적습니다. 공고문에서 여러 줄을 복사해 붙여 넣어도 됩니다. 줄 앞 번호(1. ① 가. -)는 떼고 저장합니다.',
    fLinesCount: function (k, left) { return '서류 ' + k + '개를 추가합니다.' + (left != null ? ' 더 적을 수 있는 서류는 ' + left + '개입니다.' : ''); },
    fLinesEmpty: '서류 이름을 적으세요.',
    fromRo: function (file, page) { return file ? '가져온 곳: ' + fileRef(file) + (page ? ' (p.' + page + ')' : '') : '가져온 곳: 공고 파일'; },
    fromManual: '가져온 곳: 직접 추가',
    restoreNote: '되돌리면 원래 묶음의 원래 자리로 돌아가고, 체크는 옮기기 전과 같습니다.',
    kvName: '서류 이름', kvGroup: '원래 묶음', kvCopies: '부수', kvKind: '구분', kvMemo: '비고', kvForm: '서식', kvFrom: '가져온 곳',
    kvBy: '옮긴 사람', byUnknown: '시스템(일괄 정리)',
  };

  // 구분 칸 글자(표·창이 함께 쓴다). 사유가 코드는 있는데 이름이 없으면 '해당 없음'만.
  function sdKindText(it) {
    const k = str(it && it.kind_cd);
    if (k === 'REQ') return T.sd.kindReq;
    if (k === 'OPT') return T.sd.kindOpt;
    const nm = str(it && it.na_reason_name).trim();
    if (str(it && it.na_reason_cd)) return nm ? T.sd.kindNa + ' · ' + nm : T.sd.kindNa;
    return T.sd.kindNa + ' · ' + T.sd.naNone;
  }
  function sdReq(list) {
    let m = 0, n = 0;
    list.forEach(function (it) { if (str(it.kind_cd) === 'REQ') { m += 1; if (str(it.status) === 'READY') n += 1; } });
    return { m: m, n: n };
  }
  // 서버 list 응답 → 그리기 모델. 필드 이름은 PrepSubmitDocService.snap()·importBlock() 그대로.
  pt.sdModel = function (d) {
    const x = d && typeof d === 'object' ? d : {};
    const items = arr(x.items), unused = arr(x.unused_items);
    const imp = x.import && typeof x.import === 'object' ? x.import : {};
    const sm = x.summary && typeof x.summary === 'object' ? x.summary : {};
    const lim = x.limits && typeof x.limits === 'object' ? x.limits : {};
    const all = items.concat(unused);
    const order = [], by = new Map();
    items.forEach(function (it) {
      const k = str(it.group_name).trim();
      if (!by.has(k)) { by.set(k, []); order.push(k); }
      by.get(k).push(it);
    });
    const hasGroups = order.some(function (k) { return k !== ''; });
    const groups = hasGroups
      ? order.map(function (k, i) { return { n: i + 1, key: k, title: k || T.sd.noGroup, items: by.get(k), req: sdReq(by.get(k)) }; })
      : (items.length ? [{ n: 1, key: '', title: '', items: items, req: sdReq(items) }] : []);
    const extract = all.filter(function (it) { return str(it.src_cd) === 'EXTRACT'; });
    let runId = 0;
    extract.forEach(function (it) { const r = Number(it.src_run_id); if (r > runId) runId = r; });
    const all0 = sdReq(items);
    return { canEdit: x.can_edit === true, canCheck: x.can_check == null ? x.can_edit === true : x.can_check === true,
      noSrc: str(x.view_basis) === 'PROPOSAL_ASSIGNEE' || str(x.view_basis) === 'PROPOSAL_HISTORY' || str(x.view_basis) === 'PROPOSAL_TEAM', editBlock: str(x.edit_block), items: items, unused: unused, all: all, imp: imp, sm: sm, lim: lim,
      groups: groups, hasGroups: hasGroups, extract: extract, runId: runId, naReasons: arr(x.na_reasons),
      req: { m: sm.req_total != null ? Number(sm.req_total) || 0 : all0.m, n: sm.req_ready != null ? Number(sm.req_ready) || 0 : all0.n } };
  };
  // 공고 파일 이름 — import.source_files({attach_id → 이름})에서. 모르면 ''.
  pt.sdFileName = function (imp, id) {
    const f = imp && imp.source_files && typeof imp.source_files === 'object' && id != null ? imp.source_files[String(id)] : '';
    return str(f);
  };
  function sdNewestFile(imp) {   // 가장 번호가 큰 공고 파일 이름
    const f = imp && imp.source_files && typeof imp.source_files === 'object' ? imp.source_files : {};
    let best = -1;
    Object.keys(f).forEach(function (k) { const n = Number(k); if (n > best) best = n; });
    return best < 0 ? '' : str(f[String(best)]);
  }
  // 못 가져온 사유 코드 — 마지막 가져오기가 실패했거나 공고가 없을 때. ''이면 사유 없음.
  pt.sdFailCode = function (imp) {
    const i = imp || {}, lr = i.last_run && typeof i.last_run === 'object' ? i.last_run : null;
    if (str(i.reason_now)) return str(i.reason_now);
    return lr && str(lr.result) && str(lr.result) !== 'OK' ? str(lr.result) : '';
  };
  // 원문 줄(GET …/import/{runId}/lines의 lines) → Map<묶음 이름, [{ text, role, to, cls }]>. 서버가 줄마다 서류 하나(item_id)만 단다.
  // 서류가 없는 줄은 가장 가까운 앞의 묶음 제목(GROUP)이 연 묶음에 속한다. 첫 묶음 제목 앞 줄(TITLE 등)은 묶음에 넣지 않는다.
  pt.sdOrigGroups = function (lines, all) {
    const byId = new Map();
    arr(all).forEach(function (it) { byId.set(Number(it.item_id), it); });
    const ls = arr(lines).map(function (l) {
      const it = l && l.item_id != null ? byId.get(Number(l.item_id)) : null;
      return { l: l || {}, it: it || null, g: it ? str(it.group_name).trim() : null };
    });
    // 묶음 제목(GROUP) 줄이 자기 묶음을 연다 — 그 묶음은 뒤따르는 첫 서류의 묶음 이름(없으면 제목 글). 그 뒤 줄은 다음 GROUP 전까지 같은 묶음(서류 없는 줄 포함).
    // 첫 GROUP 앞의 줄(TITLE 등)은 어느 묶음에도 넣지 않는다.
    let cur = null, i, j;
    for (i = 0; i < ls.length; i += 1) {
      const o = ls[i];
      if (str(o.l.role) === 'GROUP') {
        let k = null;
        for (j = i + 1; j < ls.length; j += 1) {
          if (str(ls[j].l.role) === 'GROUP') break;
          if (ls[j].it) { k = str(ls[j].it.group_name).trim(); break; }
        }
        cur = k !== null ? k : str(o.l.text).trim();
        o.g = cur;
      } else if (o.it) {
        cur = str(o.it.group_name).trim();
        o.g = cur;
      } else {
        o.g = cur;
      }
    }
    const out = new Map(), All = [];
    ls.forEach(function (o) {
      if (o.g === null) return;
      const role = str(o.l.role), text = o.l.text == null ? '' : str(o.l.text);
      let to;
      if (o.it) to = '<b>' + esc(T.sd.toItem(o.it.position)) + '</b>' + esc(o.it.unused === true ? T.sd.toUnusedTail : T.sd.toItemTail);
      else if (role === 'ITEM') to = esc(T.sd.toSkipped);
      else to = esc(T.sd.toRole[role] || T.sd.toRole.OTHER);
      const row = { text: text || T.sd.textHidden, role: role, to: to, cls: role === 'GROUP' ? 'is-h' : o.it ? '' : 'is-aux' };
      if (!out.has(o.g)) out.set(o.g, []);
      out.get(o.g).push(row);
      All.push(row);
    });
    out.set('\u0000all', All);   // 묶음이 없는 목록은 전체를 한 상자로
    return out;
  };
  pt.sdLater = function (view) { return pb.PRE_OPEN_STATES.indexOf(str(view && view.state_cd)) >= 0; };

  function sdColsHtml() {
    return '<colgroup><col class="c-no"><col class="c-ck"><col><col class="c-cnt"><col class="c-kind"></colgroup>';
  }
  function sdTheadHtml() {
    return '<thead><tr>' + T.sd.cols.map(function (c) { return '<th scope="col">' + esc(c) + '</th>'; }).join('') + '</tr></thead>';
  }
  // 표 한 줄. o: { edit, busy, openId, imported, rowMark } — 보기만이면 .sd-row·tabindex·표시가 없다.
  function sdRowHtml(it, o) {
    const id = str(it.item_id), name = str(it.name);
    const na = str(it.kind_cd) === 'NA', un = it.unused === true;
    const busy = !!(o.busy && o.busy[id]);
    const cls = (o.edit ? 'sd-row' : '') + (na || un ? ' is-na' : '') + (o.edit && str(o.openId) === id ? ' is-open' : '');
    let ck;
    if (un || na) {
      ck = '<td><span aria-hidden="true">—</span><span class="sr-only">' + esc(un ? T.sd.srUnused : T.sd.srOff) + '</span></td>';
    } else if (o.check) {
      ck = '<td class="sd-ckc"><label class="sd-ck"><input type="checkbox" data-act="sd-check" data-item="' + esc(id) + '"' + (it.checked === true ? ' checked' : '') +
        (busy ? ' aria-disabled="true"' : '') + ' aria-label="' + esc(name + ' ' + T.sd.stReady) + '"></label></td>';
    } else {
      const ready = str(it.status) === 'READY';
      const need = str(it.kind_cd) === 'REQ';
      ck = '<td><span class="sd-st ' + (ready ? 'ok' : need ? 'miss' : 'off') + '">' + (ready ? pb.glyphSvg('done') : '') + esc(ready ? T.sd.stReady : T.sd.stNot) + '</span></td>';
    }
    const meta = [];
    if (un && str(it.group_name).trim()) meta.push(T.sd.metaFrom(str(it.group_name).trim()));
    if (str(it.memo).trim()) meta.push(T.sd.metaMemo(str(it.memo).trim()));
    if (str(it.form_note).trim()) meta.push(T.sd.metaForm(str(it.form_note).trim()));
    if (o.imported && str(it.src_cd) === 'MANUAL' && !un) meta.push(T.sd.metaManual);
    const kind = str(it.kind_cd);
    const kindTd = kind === 'NA' && !str(it.na_reason_cd) ? '<td>' + esc(T.sd.kindNa + ' · ') + '<span class="is-warn">' + esc(T.sd.naNone) + '</span></td>'
      : '<td' + (kind === 'REQ' ? ' class="sd-req"' : '') + '>' + esc(sdKindText(it)) + '</td>';
    return '<tr' + (cls.trim() ? ' class="' + cls.trim() + '"' : '') + (o.edit ? ' tabindex="0"' : '') + ' data-item="' + esc(id) + '"' + (un ? ' data-unused="1"' : '') + (busy ? ' aria-busy="true"' : '') + '>' +
      '<td class="sd-no">' + esc(str(it.position)) + '</td>' + ck +
      '<th scope="row">' + esc(name) + (meta.length ? '<span class="sd-meta">' + meta.map(function (t) { return '<span>' + esc(t) + '</span>'; }).join('') + '</span>' : '') + '</th>' +
      '<td class="sd-cnt">' + esc(str(it.copies_text).trim() || '—') + '</td>' + kindTd + '</tr>';
  }
  function sdTableHtml(rows, o) {
    return '<div class="sd-wrap"><table class="ad-table sd-tbl"' + (o.desc ? ' aria-describedby="' + o.desc + '"' : '') + '><caption class="sr-only">' + esc(o.caption) + '</caption>' +
      sdColsHtml() + sdTheadHtml() + '<tbody>' + (rows.length ? rows.map(function (it) { return sdRowHtml(it, o); }).join('') : te.rowHtml(5, { text: '넣은 서류가 없습니다.' })) + '</tbody></table></div>';
  }
  // [행 추가] 초안 표(담당만) — 출연금심의위원회 행 추가(sheetSecHtml)와 같은 .ts-rt 표·.ts-row 줄. rows = sd.draft [{nm,cnt,memo}], left = 더 넣을 수 있는 수(null이면 제한 없음),
  // errRow = 이름이 빈 줄 번호(없으면 null), busy = 저장 중. 표는 줄이 있을 때만, [행 추가]는 늘 그린다.
  pt.sdDraftHtml = function (rows0, left, errRow, busy) {
    const K = T.sd, rows = Array.isArray(rows0) ? rows0 : [];
    const full = left !== null && left !== undefined && rows.length >= left;
    const hasErr = typeof errRow === 'number' && errRow >= 0 && errRow < rows.length;
    const inp = function (j, f, ml, lbl) {
      return '<td' + (f === 'memo' ? ' class="memo"' : '') + '><input type="text" id="sd-dr' + j + '-' + f + '" data-sd-draft="' + f + '" data-row="' + j + '" maxlength="' + ml + '" aria-label="' + esc((j + 1) + '번째 줄 ' + lbl) + '" value="' + esc(rows[j][f]) + '"' +
        (hasErr && errRow === j && f === 'nm' ? ' aria-invalid="true" aria-describedby="sd-dr-err"' : '') + '></td>';
    };
    const body = rows.map(function (r, j) {
      return '<tr>' + inp(j, 'nm', 200, K.cols[2]) + inp(j, 'cnt', 30, K.cols[3]) + inp(j, 'memo', 100, K.fMemo) +
        '<td class="x"><button type="button" data-act="sd-row-del" data-row="' + j + '" aria-label="' + esc((j + 1) + '번째 줄 ' + K.drDel) + '">' + esc(K.drDel) + '</button></td></tr>';
    }).join('');
    const table = rows.length
      ? '<table class="ts-rt sd-draft"><caption>' + esc(K.drCap) + '</caption><colgroup><col><col class="c-n"><col><col class="c-x"></colgroup><thead><tr><th scope="col">' + esc(K.cols[2]) + '</th><th scope="col">' + esc(K.cols[3]) + '</th><th scope="col">' + esc(K.fMemo) + '</th><th scope="col"><span class="sr-only">' + esc(K.drDelHead) + '</span></th></tr></thead><tbody>' + body + '</tbody></table>'
      : '';
    const err = hasErr ? '<p class="ts-rt-err" id="sd-dr-err" role="alert">' + esc(K.drNameEmpty(errRow)) + '</p>' : '';
    const dis = busy ? ' aria-disabled="true"' : '';
    return table + err + '<div class="ts-row"><button type="button" data-act="sd-row-add"' + (full || busy ? ' aria-disabled="true"' : '') + '>' + ICO_PLUS + esc(K.rowAdd) + '</button>' +
      (rows.length ? '<button type="button" data-act="sd-row-save"' + dis + '>' + esc(busy ? K.drSaving : K.drSave) + '</button>' : '') + '</div>';
  };
  function sdGlyphText(txt, done) { return done ? pb.glyphSvg('done') + bn(txt) : bn(txt); }

  // 단계 본문의 '제출서류 목록' 절 전체(.ts-sec.sd). sd = { state: 'loading'|'err'|'later'|'ok', status, d(list 응답), open{묶음번호:bool}, src{state,lines}, line, lineErr,
  // importing, busy{item_id:true}, openItem, unusedOpen }. ctx = { marked(손 표시 DONE·NA·…), ended }. '완료 체크' 절은 호출하는 쪽(bodyHtml)이 잇는다.
  pt.submitDocsHtml = function (sd, ctx) {
    const x = ctx || {}, K = T.sd;
    const box = function (inner) { return '<div class="ts-sec sd" data-step="SUBMIT_DOCS">' + inner + '</div>'; };
    const headOnly = '<div class="sd-head"><h4 class="ts-sec-h" id="sd-h">' + esc(K.secList) + '</h4></div>';
    if (sd && sd.state === 'later') return box(headOnly);
    if (!sd || sd.state === 'loading') return box(headOnly + '<p class="ts-note" role="status">' + esc(K.loading) + '</p>');
    if (sd.state === 'err') return box(headOnly + note(sd.status === 403 || sd.status === 404 ? K.noView : K.loadErr));
    const mdl = pt.sdModel(sd.d), edit = mdl.canEdit && !x.locked, imp = mdl.imp;
    const lr = imp.last_run && typeof imp.last_run === 'object' ? imp.last_run : null;
    const noFile = edit && imp.can_import === false;   // 공고 파일이 없으면 단추는 aria-disabled이고, 누르면 상태 줄(#sd-line)에 이유를 말한다(prep.js). 필드가 없는 옛 응답은 그대로 누를 수 있다
    const listed = mdl.items.length > 0;
    const left = mdl.lim.items_left == null ? null : Number(mdl.lim.items_left);
    const full = edit && ((left !== null && left <= 0) || (mdl.lim.rows_left != null && Number(mdl.lim.rows_left) <= 0));
    const dleft = full ? 0 : left;   // 초안 줄이 더 넣을 수 있는 수를 넘지 않게 [행 추가]를 막는다
    const marked = str(x.marked);
    const open = !!edit && !x.noMark && (marked !== 'DONE' && marked !== 'NA');   // x.noMark: 새 4단계는 손 체크 칸이 없어 [완료 체크로 가기]도 없다(12-07)
    const m = mdl.req.m, n = mdl.req.n;
    // ① 머리: 제목 + 요약 + 단추
    let sum = '';
    if (listed && m >= 1) {
      const all = n >= m;
      sum = '<span class="sd-sum' + (all ? ' is-full' : '') + '"><span>' + sdGlyphText(all ? K.reqAll(m) : K.reqSum(m, n), all) + '</span>' +
        '<span class="sd-pg" aria-hidden="true"><i style="width:' + Math.max(0, Math.min(100, Math.round(n * 100 / m))) + '%"></i></span>' +
        (all && open ? '<button type="button" data-act="sd-gomark">' + esc(K.goMark) + '</button>' : '') +
        (all && !edit && !x.noMark && marked !== 'DONE' && marked !== 'NA' ?'<span class="ts-note">' + esc(K.markByOwner) + '</span>' : '') + '</span>';
    }
    const acts = edit ? '<div class="ts-acts"><button type="button" data-act="sd-import"' + (noFile ? ' aria-disabled="true"' : '') + '>' +
      esc(K.importBtn) + '</button><button type="button" data-act="sd-add"' + (full ? ' aria-disabled="true"' : '') + '>' + esc(K.add) + '</button></div>' : '';
    let h = '<div class="sd-head"><h4 class="ts-sec-h" id="sd-h">' + esc(K.secList) + '</h4>' + sum + acts + '</div>';
    // ② 보조 숫자 · 부족 경고 · 필수 0개 · 50개 가득
    if (listed && m === 0) h += '<p class="sd-sum2">' + esc(K.reqNone) + '</p>';
    const sub = K.subSum({ optTotal: Number(mdl.sm.opt_total) || 0, optReady: Number(mdl.sm.opt_ready) || 0, na: Number(mdl.sm.na_total) || 0, unused: Number(mdl.sm.unused_total) || mdl.unused.length });
    if (sub) h += '<p class="sd-sum2">' + esc(sub) + '</p>';
    if (listed && marked === 'DONE' && m >= 1 && n < m) h += '<p class="sd-warn">' + esc(K.warnMarked(m - n)) + '</p>';
    if (full) h += '<p class="sd-sum2">' + esc(K.full(Number(mdl.lim.max_items) || 50)) + '</p>';
    // ③ 안내 줄은 본문에 두지 않는다(12-12) — 막힌 이유는 단추를 눌렀을 때 상태 줄, 후보 안내는 팝업 안
    const newest = sdNewestFile(imp);
    const ex0 = mdl.extract[0];
    if (mdl.extract.length > 0) {
      const file = pt.sdFileName(imp, ex0.src_attach_id);
      const page = !mdl.hasGroups && /\.pdf$/i.test(file) && Number(ex0.src_page) > 0 ? Number(ex0.src_page) : 0;
      const when = lr && str(lr.result) === 'OK' && Number(lr.added) > 0 ? sdMmdd(lr.run_at) : '';
      const gset = new Set();
      mdl.extract.forEach(function (it) { if (str(it.group_name).trim()) gset.add(str(it.group_name).trim()); });
      h += '<p class="sd-src">' + esc(K.srcDone(when, file, page, mdl.extract.length, gset.size, lr ? Number(lr.skipped_same) || 0 : 0)) + '</p>';
    } else if (!lr && Number(imp.notice_count) > 0 && listed && !edit) {
      h += '<p class="sd-src">' + esc(K.srcHave(newest, false)) + '</p>';
    }
    // ④ 새 공고 알림
    if (imp.new_notice === true) {
      h += '<div class="sd-box is-new"><b>' + esc(K.newB) + '</b><span id="sd-newtxt">' + esc(edit ? K.newEdit(newest) : K.newView(newest)) + '</span>' +
        (edit ? '<div class="ts-acts"><button type="button" data-act="sd-import" data-where="new" aria-describedby="sd-newtxt"' + (noFile ? ' aria-disabled="true"' : '') + '>' + esc(K.importBtn) + '</button></div>' : '') + '</div>';
    }
    // ⑤ 주의 문구
    const notes = arr(imp.notes);
    notes.forEach(function (k) {
      if (k && str(k.kind) === 'CAUTION' && str(k.text).trim()) h += '<p class="sd-box"><b>' + esc(K.caution) + '</b><q>' + esc(str(k.text).trim()) + '</q></p>';
    });
    // ⑦ 파일 안내 · 읽기 이유 · ⑧ 상태 줄
    h += '<p class="ts-note">' + esc(edit ? K.noUpload : K.noUploadView) + '</p>';
    if (!edit && !x.locked) {   // 잠금 이유는 머리의 잠금 상자가 말한다
      const why = x.ended ? K.roEnded : mdl.editBlock === 'STATE' ? K.roState : '';
      if (why) h += note(why);
    }
    h += '<p class="st-line' + (sd.line && sd.lineErr ? ' st-err' : '') + '" id="sd-line" role="' + (sd.line && sd.lineErr ? 'alert' : 'status') + '">' + esc(sd.line || '') + '</p>';
    const busy = sd.busy || {};
    const rowO = { edit: edit, check: mdl.canCheck && !x.locked, busy: busy, openId: sd.openItem, imported: mdl.extract.length > 0 };
    // ⑨ 묶음 상자들 / 목록 0건
    if (!listed) {
      // 빈 줄에는 사실 한 문장만, 못 가져온 사유(K.fail)는 오류를 0건처럼 보이지 않게 위쪽 띠(.gd-band.is-warn)로 둔다.
      // 담당(edit)이 읽지 못한 경우만 '실패'(띠 제목·줄 문구·캡션이 같은 말). 보기 전용은 담당 영업이 아직 목록을 만들지 않은 것이라 사실대로 '아직 없음'(띠 제목도 같은 말).
      let rowText = edit ? K.emptyEditRow : K.emptyView, band = '', cap = K.capEmpty;
      const fc = pt.sdFailCode(imp);
      if (fc && fc !== 'NO_NOTICE') {
        const why = K.fail(fc, pt.sdFileName(imp, lr && lr.attach_id) || newest, edit);
        if (why) band = guide.bandHtml({ head: edit ? K.failHead : K.failHeadView, text: why, tone: 'warn', role: 'status' });
        if (edit) { rowText = K.failRow; cap = K.capFail; }
      } else if (!fc && mdl.unused.length) rowText = K.emptyUnused;
      h += band + '<div class="sd-wrap"><table class="ad-table sd-tbl"><caption class="sr-only">' + esc(cap) + '</caption>' + sdColsHtml() + sdTheadHtml() +
        '<tbody>' + te.rowHtml(5, { text: rowText }) + '</tbody></table></div>' + (edit ? pt.sdDraftHtml(sd.draft, dleft, sd.draftErr, sd.draftBusy) : '');
    } else {
      const srcOk = sd.src && sd.src.state === 'ok' ? pt.sdOrigGroups(sd.src.lines, mdl.all) : null;
      mdl.groups.forEach(function (g) {
        const q = g.req;
        const capTxt = q.m ? K.reqSum(q.m, q.n) : K.grpNone;
        const gsum = !q.m ? esc(K.grpNone) : q.n >= q.m ? pb.glyphSvg('done') + bn(K.grpAll(q.m)) : bn(K.grpSum(q.m, q.n));
        const isOpen = !!(sd.open && sd.open[g.n]);
        let btn = '', orig = '';
        if (mdl.runId > 0 && !mdl.noSrc) {   // 담당자 경로는 원문 줄이 404 — 단추를 그리지 않는다
          const rows = srcOk ? (srcOk.get(mdl.hasGroups ? g.key : '\u0000all') || []) : null;
          const oid = 'sd-g' + g.n + '-o';
          const label = isOpen ? K.origHide(rows ? rows.length : null) : K.origShow(rows ? rows.length : null);
          const title = mdl.hasGroups ? g.title : K.secList;
          if (isOpen && !(sd.src && sd.src.state === 'ok')) {
            const err = sd.src && sd.src.state === 'err';
            orig = '<p class="sd-from" id="' + oid + '" role="' + (err ? 'alert' : 'status') + '">' + esc(err ? K.origErr : K.origLoading) + '</p>';
          } else if (rows) {
            orig = '<ol class="sd-orig" id="' + oid + '" aria-label="' + esc(K.origLabel(title)) + '"' + (isOpen ? '' : ' hidden') + '>' + rows.map(function (r) {
              return '<li' + (r.cls ? ' class="' + r.cls + '"' : '') + '><span>' + esc(r.text) + '</span><span class="sd-to">' + r.to + '</span></li>';
            }).join('') + '</ol>';
          }
          btn = '<button type="button" class="sd-orig-btn" data-act="sd-orig" data-grp="' + g.n + '" aria-expanded="' + (isOpen ? 'true' : 'false') + '"' + (orig ? ' aria-controls="' + oid + '"' : '') +
            (sd.src && sd.src.state === 'loading' ? ' aria-disabled="true"' : '') + '><span>' + esc(label) + '</span><svg viewBox="0 0 12 12" aria-hidden="true"><path d="M2 4 L6 8 L10 4"/></svg></button>';
        }
        const exG = g.items.filter(function (it) { return str(it.src_cd) === 'EXTRACT'; })[0];
        const from = mdl.hasGroups && exG && g.key ? '<p class="sd-from">' + esc(K.from(pt.sdFileName(imp, exG.src_attach_id), g.key, Number(exG.src_page) > 0 && /\.pdf$/i.test(pt.sdFileName(imp, exG.src_attach_id)) ? Number(exG.src_page) : 0)) + '</p>' : '';
        const table = sdTableHtml(g.items, Object.assign({ caption: mdl.hasGroups ? K.capGrp(g.title, capTxt) : K.capAll(capTxt) }, rowO));
        if (mdl.hasGroups) {
          h += '<section class="sd-grp" aria-labelledby="sd-g' + g.n + '-h" data-grp="' + g.n + '"><div class="sd-grp-head"><h5 class="sd-grp-h" id="sd-g' + g.n + '-h">' + esc(g.title) + '</h5>' +
            '<span class="sd-gsum">' + gsum + '</span>' + btn + '</div>' + from + orig + table + '</section>';
        } else {
          h += (btn ? '<div class="sd-grp-head">' + btn + '</div>' : '') + orig + table;
        }
      });
    }
    if (edit && listed) h += pt.sdDraftHtml(sd.draft, dleft, sd.draftErr, sd.draftBusy);   // [행 추가] 초안 표(담당만, 목록 아래)
    // ⑩ 묶음에 속하지 않는 참조 안내
    notes.forEach(function (k) {
      if (k && str(k.kind) === 'REF' && str(k.text).trim()) {
        h += '<div class="sd-box is-ref"><b>' + esc(K.refB) + '</b>' + esc(K.refNote) + ' <q>' + esc(str(k.text).trim()) + '</q><p>' + esc(edit ? K.refEdit : K.refView) + '</p></div>';
      }
    });
    // ⑪ 미사용 서류(접힘)
    if (mdl.unused.length) {
      h += '<details class="sd-unused"' + (sd.unusedOpen ? ' open' : '') + '><summary>' + bn(K.unusedSum(mdl.unused.length)) + '</summary>' +
        '<p class="sd-hint" id="sd-uhint">' + esc(edit ? K.unusedHintEdit : K.unusedHintView) + '</p>' +
        sdTableHtml(mdl.unused, Object.assign({ desc: 'sd-uhint', caption: K.capUnused }, rowO)) + '</details>';
    }
    return box(h);
  };
  function sdMmdd(iso) {
    const mm = /^\d{4}-(\d{2}-\d{2})/.exec(str(iso));
    return mm ? mm[1] : '';
  }

  // 오류 → 문구·자리·뒤 동작. op: list|import|check|add|edit|unuse|restore. o: { name }.
  // → { text, where: 'line'(상태 줄)|'dlg'(창 맨 위 오류)|'field'(칸 아래), after: ''|'reload'(목록 다시)|'closeReload'(창 닫고 상세·목록 다시), rev(새 판 번호), line(줄 번호), code }
  pt.sdError = function (op, status, detail, o) {
    const x = o || {}, p = errtext.parse(detail), d = detail && typeof detail === 'object' && !Array.isArray(detail) ? detail : {};
    const code = p.code, nm = str(x.name);
    const q = nm ? '\'' + nm + '\'' : '이 서류';
    const dlgOp = op === 'add' || op === 'edit' || op === 'unuse' || op === 'restore' || op === 'cand' || op === 'import';   // cand = 후보 보기 GET, import = 고른 것 반영 POST (둘 다 팝업 위쪽 오류 줄)
    const out = function (text, e) { return Object.assign({ text: text, where: dlgOp ? 'dlg' : 'line', after: '', code: code }, e || {}); };
    if (!status) {
      switch (op) {
        case 'cand': return out(T.sd.sdiErrConn, { retry: true });
        case 'import': return out(T.sd.sdiPostConn);
        case 'check': return out(q + ' 체크를 저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 하세요.', { where: 'line' });
        case 'add': return out('서류 추가를 저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 하세요.');
        case 'edit': return out(q + ' 수정을 저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 하세요.');
        case 'unuse': case 'restore': return out(q + '을 옮기지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 누르세요.');
        default: return out(T.sd.loadErr, { where: 'line' });
      }
    }
    if (code === 'STATE_CHANGED') return out(prep.ERR_BY_CODE.STATE_CHANGED.text, { where: 'line', after: 'closeReload' });
    if (status === 409 && code === 'LEAD_LOCKED') return out(p.message || prep.LOCK.text, { where: 'line', after: 'closeReload' });
    if (status === 403) return out('이 건의 담당 영업만 서류 목록을 고칠 수 있습니다. 담당이 바뀌었을 수 있어 최신 상태를 불러왔습니다.', { where: 'line', after: 'closeReload' });
    if (status === 404 && (op === 'cand' || op === 'import')) return out('이 건의 제출서류를 찾을 수 없습니다. 최신 상태를 불러왔습니다.', { where: 'line', after: 'closeReload' });
    if (status === 404) return out('이 서류를 찾을 수 없습니다. 최신 목록을 불러왔습니다.', { where: 'line', after: 'reload' });
    if (op === 'cand' || op === 'import') {   // 팝업이 열린 채 보이는 오류(창 위쪽 줄)
      if (code === 'BUSY') return out(op === 'cand' ? T.sd.sdiErrBusy : T.sd.sdiPostBusy, op === 'cand' ? { retry: true } : {});
      if (code === 'STALE_IMPORT') return out(T.sd.sdiStale, { stale: true });
      if (code === 'ITEM_LIMIT') { const can = Number(d.can_add) || 0; return out(T.sd.sdiLimit(can), { can: can, limit: true }); }
      if (status === 400) return out(op === 'cand' ? '후보를 불러오지 못했습니다. 화면을 새로 고친 뒤 다시 누르세요.' : T.sd.sdiPost400);
    }
    if (code === 'STALE_IMPORT') return out('그사이 다른 담당자가 공고에서 불러왔거나 공고 파일이 바뀌었습니다. 최신 목록을 불러왔습니다.', { where: 'line', after: 'reload' });
    if (code === 'BUSY') return out('다른 담당자가 지금 공고 파일을 읽는 중입니다. 잠시 뒤 다시 누르세요.', { where: 'line' });
    if (code === 'STALE') {
      if (op === 'edit') return out('그사이 다른 담당자가 이 서류를 바꿨습니다. 내 입력으로 덮어쓰려면 다시 [저장]을 누르세요.', { rev: Number(d.rev_no) || 0 });
      const verb = op === 'check' ? '체크를 저장하지' : op === 'unuse' ? '옮기지' : '다시 올리지';
      return out(q + '을 그사이 다른 담당자가 바꿔 ' + verb + ' 못했습니다. 최신 목록을 불러왔으니 다시 확인하세요.', { where: 'line', after: 'reload' });
    }
    if (code === 'UNUSED') return out('미사용 서류는 먼저 \'준비 서류로 올리기\'를 누르세요. 최신 목록을 불러왔습니다.', { where: 'line', after: 'reload' });
    if (code === 'ITEM_LIMIT') {
      const max = Number(d.max) || 50, cur = Number(d.current) || 0, can = Number(d.can_add) || 0;
      if (op === 'add') return out('한 건에 서류는 ' + max + '개까지 적을 수 있습니다. 지금 ' + cur + '개가 있어 ' + can + '개까지 더할 수 있습니다.', { where: 'field', after: 'reload' });
      if (op === 'restore') return out('서류가 ' + max + '개라 준비 서류로 올릴 수 없습니다. 쓰지 않는 서류를 [미사용으로] 옮긴 뒤 다시 하세요.', { after: 'reload' });
      return out('서류가 ' + max + '개를 넘었습니다. 최신 목록을 불러왔습니다.', { where: 'line', after: 'reload' });
    }
    if (status === 422) {
      if (op === 'add' && Number(d.line) > 0) return out(Number(d.line) + '번째 줄에 주민등록번호처럼 개인정보로 보이는 값이 있습니다. 서류 이름에는 개인정보를 적지 않습니다. 그 부분을 지우고 저장하세요.', { where: 'field', line: Number(d.line) });
      return out('서류 이름이나 비고에 주민등록번호처럼 개인정보로 보이는 값이 있어 저장하지 않았습니다. 그 부분을 지우고 다시 저장하세요.');
    }
    if (status === 400) {
      const msg = p.message;
      const safe = !!msg && !/base_rev|checked|[A-Za-z]+_[A-Za-z]+/.test(msg);
      if (op === 'check') return out(q + ' 체크를 저장하지 못했습니다. 화면을 새로 고친 뒤 다시 누르세요.', { where: 'line' });
      if (op === 'add' && Number(d.line) > 0 && safe) return out(Number(d.line) + '번째 줄을 저장하지 못했습니다. ' + msg, { where: 'field', line: Number(d.line) });
      return out('저장하지 못했습니다. ' + (safe ? msg : '화면을 새로 고친 뒤 다시 저장하세요.'));
    }
    if (status === 401) return out(prep.T.login, { where: 'line' });
    return out('처리하지 못했습니다 (' + status + ')', { where: dlgOp ? 'dlg' : 'line' });
  };

  // ── [AI-서류 목록 확인하기] 팝업(.dlg.dlg--wide #sdi-dlg) — 서버가 공고를 올릴 때 미리 읽어 저장해 둔 후보를 GET …/import/candidates로 바로 받는다.
  // 가정(backend가 정함): 응답 status = READY | READING | NONE | FAILED(없으면 result로 판단). 모든 공고 글은 esc().
  // 후보 응답 → 모델. kind: 'ok'(표) | 'reading'(READING) | 'fail'(code = NO_NOTICE·PII_UNCHECKED·NO_TEXT_PDF·NO_SECTION·READ_FAILED)
  pt.sdCandModel = function (res) {
    const x = res && typeof res === 'object' ? res : {}, lim = x.limits && typeof x.limits === 'object' ? x.limits : {};
    const status = str(x.status), result = str(x.result);
    let kind = 'ok', code = '';
    if (status === 'READING') kind = 'reading';
    else if (status === 'NONE' || status === 'FAILED' || (result && result !== 'OK')) {
      kind = 'fail';
      code = result && result !== 'OK' ? result : status === 'NONE' ? 'NO_NOTICE' : 'READ_FAILED';
    }
    const cands = arr(x.candidates).map(function (c) {
      const o = c || {};
      return { no: Number(o.cand_no), group: str(o.group_name).trim(), name: str(o.doc_name), copies: str(o.copies_text).trim(), memo: str(o.memo).trim(), form: str(o.form_note).trim(),
        page: Number(o.src_page) || 0, line: Number(o.src_line) || 0, note: str(o.src_note).trim(), exists: str(o.exists) === 'LIVE' ? 'LIVE' : str(o.exists) === 'UNUSED' ? 'UNUSED' : 'NONE' };
    }).filter(function (c) { return c.no >= 0 && c.no === Math.floor(c.no); });
    const order = [], by = new Map();
    cands.forEach(function (c) {
      if (!by.has(c.group)) { by.set(c.group, []); order.push(c.group); }
      by.get(c.group).push(c);
    });
    return { kind: kind, code: code, baseRun: x.base_run_id, attachId: x.attach_id, listKey: str(x.list_key), file: str(x.source_name), cands: cands,
      groups: order.map(function (k) { return { key: k, title: k || T.sd.noGroup, items: by.get(k) }; }),
      selectable: cands.filter(function (c) { return c.exists === 'NONE'; }).length, hasUnused: cands.some(function (c) { return c.exists === 'UNUSED'; }),
      skippedPii: Number(x.skipped_pii) || 0, skippedSame: Number(x.skipped_same_in_file) || 0,
      canAdd: lim.can_add == null ? 50 : Math.max(0, Number(lim.can_add) || 0), maxItems: Number(lim.max_items) || 50,
      notes: arr(x.notes) };
  };
  // 고른 수·한도 줄 글자와 초과(또는 가득) 줄 글자. 고른 수 s는 호출하는 쪽이 센다.
  pt.sdImportCount = function (m, s) {
    const K = T.sd;
    return { count: K.sdiCount(s, m.canAdd), over: m.canAdd <= 0 ? K.sdiFull(m.maxItems) : s > m.canAdd ? K.sdiOver(s, m.canAdd) : '' };
  };
  pt.sdImportBlocked = function (m, s) { return !m || m.kind !== 'ok' || m.canAdd <= 0 || s > m.canAdd; };   // [제출 서류 반영]을 막는 경우(0개는 막지 않고 눌렀을 때 알린다)
  pt.sdImportActsHtml = function (m, st) {
    const K = T.sd, s = st || {};
    const b = function (id, label, cls, extra) { return '<button type="button" id="' + id + '"' + (cls ? ' class="' + cls + '"' : '') + (extra || '') + '>' + esc(label) + '</button>'; };
    if (m && !(m.kind === 'ok' && m.selectable > 0)) return b('sdi-close', K.btnClose);
    const n = s.picked ? Object.keys(s.picked).filter(function (k) { return s.picked[k]; }).length : 0;
    const blocked = !m || s.busy || pt.sdImportBlocked(m, n);
    return b('sdi-close', K.btnCancel) + b('sdi-go', s.busy ? K.sdiGoBusy : K.sdiGo, 'dlg-go', (blocked ? ' aria-disabled="true"' : '') + ' aria-describedby="sdi-over"');
  };
  function sdiRow(c, st) {
    const K = T.sd, have = c.exists !== 'NONE', id = String(c.no);
    const subs = [];
    if (c.memo) subs.push('<span class="sdi-sub">' + esc(K.metaMemo(c.memo)) + '</span>');
    if (c.form) subs.push('<span class="sdi-sub">' + esc(K.metaForm(c.form)) + '</span>');
    if (c.copies) subs.push('<span class="sdi-sub sdi-cp-sm">' + esc(K.sdiCopies(c.copies)) + '</span>');
    if (c.line > 0 && c.note) subs.push('<span class="sdi-sub sdi-src"' + (st.orig ? '' : ' hidden') + '>' + esc(K.sdiSrc(c.page, c.line, c.note)) + '</span>');
    const nm = '<span id="sdi-n' + id + '">' + esc(c.name) + '</span>';
    const chip = have ? '<span class="sdi-chip" id="sdi-x' + id + '">' + esc(c.exists === 'LIVE' ? K.sdiChipLive : K.sdiChipUnused) + '</span>' : '';
    const ck = '<input type="checkbox" id="sdi-c' + id + '" data-cand="' + id + '" aria-labelledby="sdi-n' + id + '"' + (have ? ' disabled aria-describedby="sdi-x' + id + '"' : '') +
      (!have && st.picked && st.picked[id] ? ' checked' : '') + (st.busy ? ' disabled' : '') + '>';
    const name = have ? nm + chip + subs.join('') : '<label for="sdi-c' + id + '">' + nm + subs.join('') + '</label>';
    return '<tr' + (have ? ' class="is-have"' : '') + '><td class="sdi-c">' + ck + '</td><td class="sdi-nm">' + name + '</td><td class="sdi-cp">' + esc(c.copies || '—') + '</td></tr>';
  }
  // 몸통. m = pt.sdCandModel 결과(없으면 읽는 중), st = { picked{cand_no:true}, orig, busy, zero }
  pt.sdImportBodyHtml = function (m, st) {
    const K = T.sd, s = st || {};
    const retry = '<div class="ts-row"><button type="button" id="sdi-retry">' + esc(K.sdiRetry) + '</button></div>';
    if (!m) return '<p class="sdi-state" id="sdi-state" role="status">' + esc(K.sdiLoading) + '</p>';
    if (m.kind === 'error') return retry;   // 후보를 받지 못함 — 이유는 창 위쪽 오류 줄(#sdi-err)이 말한다
    if (m.kind === 'reading') return '<p class="sdi-state" id="sdi-state" role="status">' + esc(K.sdiReading) + '</p>' + retry;
    if (m.kind === 'fail') return '<p class="sdi-state" id="sdi-state" role="status">' + esc(K.sdiFail(m.code, m.file)) + '</p>' + (m.code === 'NO_NOTICE' || m.code === 'PII_UNCHECKED' || m.code === 'NO_TEXT_PDF' || m.code === 'NO_SECTION' ? '' : retry);
    if (!m.cands.length) return '<p class="sdi-state" id="sdi-state" role="status">' + esc(K.sdiNoCand) + '</p>';
    const n = Object.keys(s.picked || {}).filter(function (k) { return s.picked[k]; }).length, cv = pt.sdImportCount(m, n);
    let h = '<p class="sr-only" id="sdi-live" role="status">' + esc(K.sdiLive(m.cands.length, m.selectable)) + '</p>';
    if (m.selectable > 0) {
      h += '<div class="sdi-tools" id="sdi-tools"><button type="button" id="sdi-all">' + esc(K.sdiAll) + '</button><button type="button" id="sdi-none">' + esc(K.sdiNone) + '</button>' +
        '<button type="button" id="sdi-orig" aria-pressed="' + (s.orig ? 'true' : 'false') + '">' + esc(s.orig ? K.sdiOrigHide : K.sdiOrigShow) + '</button>' +
        '<span class="sdi-cnt" id="sdi-count" aria-live="polite">' + esc(cv.count) + '</span><p class="sdi-over" id="sdi-over" role="alert">' + esc(cv.over) + '</p></div>' +
        '<p class="sdi-zero" id="sdi-zero" role="alert">' + esc(s.zero ? K.sdiZero : '') + '</p>';
    } else {
      h += '<p class="sdi-state" id="sdi-state" role="status">' + esc(K.sdiAllHave) + '</p>';
    }
    m.groups.forEach(function (g, i) {
      h += '<section class="sdi-grp" aria-labelledby="sdi-g' + i + '"><h3 class="sdi-grp-h" id="sdi-g' + i + '">' + esc(g.title) + ' <span>' + esc(K.sdiGrpN(g.items.length)) + '</span></h3>' +
        '<table class="ad-table sdi-tbl"><caption class="sr-only">' + esc(K.sdiGrpCap(g.title, g.items.length)) + '</caption><colgroup><col class="c-c"><col><col class="c-cp"></colgroup>' +
        '<thead><tr>' + K.sdiCols.map(function (c) { return '<th scope="col">' + esc(c) + '</th>'; }).join('') + '</tr></thead><tbody>' + g.items.map(function (c) { return sdiRow(c, s); }).join('') + '</tbody></table></section>';
    });
    if (m.hasUnused) h += '<p class="sd-sum2">' + esc(K.sdiUnusedNote) + '</p>';
    if (m.skippedPii > 0) h += '<p class="sd-sum2">' + esc(K.sdiPii(m.skippedPii)) + '</p>';
    if (m.skippedSame > 0) h += '<p class="sd-sum2">' + esc(K.sdiSame(m.skippedSame)) + '</p>';
    m.notes.forEach(function (k) {
      const t = k && str(k.text).trim();
      if (!t) return;
      if (str(k.kind) === 'CAUTION') h += '<p class="sd-box"><b>' + esc(K.caution) + '</b><q>' + esc(t) + '</q></p>';
      else if (str(k.kind) === 'REF') h += '<p class="sd-box is-ref"><b>' + esc(K.refB) + '</b>' + esc(K.refNote) + ' <q>' + esc(t) + '</q></p>';
    });
    return h;
  };
  // 창 뼈대. 머리 단추·안내·몸통은 prep.js가 받은 뒤 채운다.
  pt.sdImportDialogHtml = function () {
    const K = T.sd;
    return '<div id="sdi-dlg" class="modal-overlay" style="display:none"><div class="dlg dlg--wide sdi-dlg" role="dialog" aria-modal="true" aria-labelledby="sdi-t" aria-describedby="sdi-hint">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="sdi-t" tabindex="-1">' + esc(K.importBtn) + '</h2><div class="dlg-acts" id="sdi-acts">' + pt.sdImportActsHtml(null, {}) + '</div></header>' +
      '<div class="dlg-note"><p class="dlg-err" id="sdi-err" role="alert"></p><p class="dlg-hint" id="sdi-hint"></p></div>' +
      '<div class="dlg-body" id="sdi-body">' + pt.sdImportBodyHtml(null, {}) + '</div></div></div>';
  };

  // ── 제출서류 창(수정·미사용·추가). 덮개 포함 숨김 상태 — prep.js가 body 직계로 붙이고 dlg.open으로 연다. 모든 값은 esc().
  // o: { kind: 'edit'|'unused'|'add', item, groups:[이름], naReasons:[{code,name}], file, left }
  pt.sdDialogHtml = function (o) {
    const x = o || {}, K = T.sd, kind = x.kind, it = x.item || {};
    const b = function (id, label, cls) { return '<button type="button" id="' + id + '"' + (cls ? ' class="' + cls + '"' : '') + '>' + esc(label) + '</button>'; };
    const sep = '<span class="dlg-sep" aria-hidden="true"></span>';
    const title = kind === 'add' ? K.dlgAddTitle : kind === 'unused' ? K.dlgUnusedTitle : K.dlgEditTitle;
    const acts = kind === 'add' ? b('sd-m-close', K.btnCancel) + b('sd-m-go', K.btnSave, 'dlg-go')
      : kind === 'unused' ? b('sd-m-close', K.btnClose) + sep + b('sd-m-restore', K.btnRestore, 'dlg-go')
      : b('sd-m-close', K.btnClose) + sep + b('sd-m-unuse', K.btnUnuse) + sep + b('sd-m-go', K.btnSave, 'dlg-go');
    const curKind = str(it.kind_cd) || 'REQ';
    const radios = '<fieldset class="sd-fs"><legend>' + esc(K.fKind) + '</legend>' + [['REQ', K.kindReq], ['OPT', K.kindOpt], ['NA', K.kindNa]].map(function (k) {
      return '<label><input type="radio" name="sd-kind" value="' + k[0] + '"' + (curKind === k[0] ? ' checked' : '') + '> ' + esc(k[1]) + '</label>';
    }).join('') + '</fieldset>';
    const reasons = arr(x.naReasons).slice();
    const cur = str(it.na_reason_cd);
    if (cur && !reasons.some(function (r) { return str(r.code) === cur; })) reasons.push({ code: cur, name: str(it.na_reason_name) || cur });
    const naField = '<div class="dlg-f" id="sd-na-f"' + (curKind === 'NA' ? '' : ' hidden') + '><label for="sd-na">' + esc(K.fNa) + '<span class="dlg-req" aria-hidden="true">*</span></label>' +
      '<select id="sd-na" class="sd-short" aria-required="true" aria-describedby="sd-na-e"><option value="">' + esc(K.fNaPick) + '</option>' + reasons.map(function (r) {
        return '<option value="' + esc(str(r.code)) + '"' + (str(r.code) === cur ? ' selected' : '') + '>' + esc(str(r.name)) + '</option>';
      }).join('') + '</select><p class="dlg-ferr" id="sd-na-e"></p></div>';
    const cnt = '<div class="dlg-f"><label for="sd-cnt">' + esc(K.fCopies) + '</label><input id="sd-cnt" type="text" class="sd-short" maxlength="50" placeholder="' + esc(K.fCopiesPh) + '" value="' + esc(str(it.copies_text)) + '" aria-describedby="sd-cnt-h"><p class="sd-help" id="sd-cnt-h">' + esc(K.fCopiesHelp) + '</p></div>';
    const memo = '<div class="dlg-f"><label for="sd-memo">' + esc(K.fMemo) + '</label><input id="sd-memo" type="text" maxlength="100" placeholder="' + esc(K.fMemoPh) + '" value="' + esc(str(it.memo)) + '" aria-describedby="sd-memo-h"><p class="sd-help" id="sd-memo-h">' + esc(K.fMemoHelp) + '</p></div>';
    let body;
    if (kind === 'unused') {
      const row = function (dt, dd) { return '<dt>' + esc(dt) + '</dt><dd>' + esc(dd || '—') + '</dd>'; };
      const from = str(it.src_cd) === 'EXTRACT' ? K.fromRo(x.file, Number(it.src_page) > 0 ? Number(it.src_page) : 0).replace(/^가져온 곳: /, '') : '직접 추가';
      body = '<dl class="sd-kv">' + row(K.kvName, str(it.name)) + row(K.kvGroup, str(it.group_name).trim()) + row(K.kvCopies, str(it.copies_text).trim()) +
        row(K.kvKind, sdKindText(it)) + row(K.kvMemo, str(it.memo).trim()) + row(K.kvForm, str(it.form_note).trim()) + row(K.kvFrom, from) +
        (it.unused_by_system === true ? row(K.kvBy, K.byUnknown) : '') + '</dl>' +   // 시스템(일괄 정리)이 옮긴 항목만 줄을 그린다. 사람 이름은 싣지 않는다(11-29 결정, 서버는 unused_by_system만 보낸다)
        '<p class="sd-help">' + esc(K.restoreNote) + '</p>';
    } else if (kind === 'add') {
      const gs = arr(x.groups);
      const gsel = gs.length ? '<div class="dlg-f"><label for="sd-grp">' + esc(K.fGroup) + '</label><select id="sd-grp" class="sd-short">' + gs.map(function (g) {
        return '<option value="' + esc(g) + '">' + esc(g) + '</option>';
      }).join('') + '<option value="">' + esc(K.noGroup) + '</option></select></div>' : '';
      body = '<div class="dlg-f"><label for="sd-lines">' + esc(K.fLines) + '<span class="dlg-req" aria-hidden="true">*</span></label>' +
        '<textarea id="sd-lines" rows="5" aria-required="true" aria-describedby="sd-lines-h sd-lines-n sd-lines-e" placeholder="' + esc(K.fLinesPh) + '"></textarea>' +
        '<p class="sd-help" id="sd-lines-h">' + esc(K.fLinesHelp) + '</p><p class="sd-help" id="sd-lines-n" aria-live="polite"></p><p class="dlg-ferr" id="sd-lines-e"></p></div>' +
        gsel + radios + naField + cnt + memo;
    } else {
      const ro = [];
      if (str(it.group_name).trim()) ro.push(K.metaFrom(str(it.group_name).trim()).replace('원래 묶음', K.fGroup));
      if (str(it.form_note).trim()) ro.push(K.metaForm(str(it.form_note).trim()));
      ro.push(str(it.src_cd) === 'EXTRACT' ? K.fromRo(x.file, Number(it.src_page) > 0 ? Number(it.src_page) : 0) : K.fromManual);
      body = '<div class="dlg-f"><label for="sd-nm">' + esc(K.fName) + '<span class="dlg-req" aria-hidden="true">*</span></label>' +
        '<input id="sd-nm" type="text" maxlength="100" aria-required="true" aria-describedby="' + (it.checked === true ? 'sd-nm-h ' : '') + 'sd-nm-e" value="' + esc(str(it.name)) + '">' +
        (it.checked === true ? '<p class="sd-help is-warn" id="sd-nm-h">' + esc(K.fNameHelp) + '</p>' : '') + '<p class="dlg-ferr" id="sd-nm-e"></p></div>' +
        cnt + radios + naField + memo + ro.map(function (t) { return '<p class="sd-from-ro">' + esc(t) + '</p>'; }).join('');
    }
    return '<div id="sd-dlg" class="modal-overlay" style="display:none"><div class="dlg sd-dlg" role="dialog" aria-modal="true" aria-labelledby="sd-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="sd-t" tabindex="-1">' + esc(title) + '</h2><div class="dlg-acts">' + acts + '</div></header>' +
      '<div class="dlg-note"><p class="dlg-err" id="sd-err" role="alert"></p></div><div class="dlg-body">' + body + '</div></div></div>';
  };

  // ── 제안서 작성 구간 4단계 본문(12-07) ──
  // 제안서 확정본 표(읽기 전용) — 확정본 연계 목록을 그리는 유일한 곳. 머리값·칸 모두 가운데, 비어 있어도 머리줄 + 빈 행 1줄.
  // 0건(또는 확인 불가)일 때만 표 아래에 [내 작업함으로 가기]. 내려받기 단추는 없다.
  pt.finalDocsHtml = function (r) {
    const K = T.p4, ok = !!r && r.state === 'ok', list = ok ? r.list : [];
    const rows = list.map(function (x) {
      return '<tr><td>' + esc(str(x.name)) + '</td><td>' + esc(dayOf(x.approved_at)) + '</td><td>' + esc(str(x.approver_name)) + '</td></tr>';
    }).join('');
    return '<div class="ts-sec"><h4 class="ts-sec-h">' + esc(K.finalHead) + '</h4>' + note(K.finalNote) +
      '<table class="pa-tbl"><caption class="sr-only">' + esc(K.finalHead) + '</caption><thead><tr>' + K.finalCols.map(function (c) { return '<th>' + esc(c) + '</th>'; }).join('') +
      '</tr></thead><tbody>' + (rows || te.rowHtml(3, { text: ok ? '결재를 마친 확정본이 없습니다.' : '확정본 목록을 확인하지 못했습니다.',
        actionHtml: '<button type="button" data-act="go-nav" data-nav="tasks">' + esc(K.goTasks) + '</button>' })) + '</tbody></table></div>';
  };
  // 작성기한과 공고 마감일은 별도 저장한다. 공고가 확인되면 해당 값을 우선한다.
  function prevDay(ymd) {
    const t = new Date(ymd + 'T00:00:00Z');
    if (isNaN(t.getTime())) return '';
    t.setUTCDate(t.getUTCDate() - 1);
    return t.toISOString().slice(0, 10);
  }
  pt.prevDay = prevDay;
  pt.dueBoxHtml = function (m) {
    const d = pt.planDueOf(m && m.pd), K = T.p4;
    const v = m && m.view;
    if (v && (v.view_basis === 'PROPOSAL_ASSIGNEE' || v.view_basis === 'PROPOSAL_HISTORY' || v.view_basis === 'PROPOSAL_TEAM') && !m.pd) {   // 제안서 담당자: plan-dates 를 읽지 않는다 — 상세의 작성기한만 읽기용(최종 제출기한 칸 없음)
      return '<div class="pa-due"><div class="ts-form"><span class="pa-sub">' + esc(K.dueHead) + '</span><span>' + esc(dayOf(v.proposal_due) || K.dueNone) + '</span></div></div>';
    }
    const f = pt.finalDueOf(m && m.pd, m && m.row);
    const maxDay = /^\d{4}-\d{2}-\d{2}$/.test(f.date) ? prevDay(f.date) : '';   // 작성기한은 공고 마감일 전날까지(같은 날 불가, 12-14)
    const star = '<span class="dlg-req" aria-hidden="true">*</span>';   // 필수 칸(고칠 수 있을 때만, 12-15)
    const badDue = !!(m && m.pd && m.pd.dueBad && d.err);   // 칸을 가리키는 오류만 빨간 테두리(서버 연결 오류는 문장만)
    let b;
    if (d.state === 'loading') b = '<p class="pa-note" role="status">' + esc(K.dueLoading) + '</p>';
    else if (d.state !== 'ok') b = '<p class="pa-note" role="alert">' + esc(K.dueFail) + '</p><div class="pa-row"><button type="button" id="pd-retry" data-act="pd-retry">' + esc(K.retry) + '</button></div>';
    else if (d.canEdit && !(m && m.leadLocked)) {   // 잠기면 작성기한은 읽기, 아래 최종 제출 기한은 그대로
      b = '<div class="ts-form"><label class="pa-sub" for="pd-date">' + esc(K.dueHead) + star + '</label><input id="pd-date" type="date" value="' + esc(d.date) + '"' + (maxDay ? ' max="' + maxDay + '"' : '') + (d.busy ? ' readonly' : '') + ' aria-required="true"' + (badDue ? ' aria-invalid="true"' : '') + ' aria-describedby="pd-err">' +
        '<button type="button" data-act="pd-save"' + (d.busy ? ' aria-disabled="true"' : '') + '>' + esc(d.busy ? K.dueSaving : K.dueSave) + '</button></div>';
    } else b = '<div class="ts-form"><span class="pa-sub">' + esc(K.dueHead) + '</span><span>' + esc(d.date || K.dueNone) + '</span></div>';
    const loading = d.state === 'loading' || (!f.canEdit && m && m.rowState === 'loading');
    // 직접 입력·공고 상태 기록 값은 파란 글(사용자 12-15), 공고 자료 값은 힌트 없음. 공고 자료와 다르면 그 값도 함께 보인다(12-16).
    const own = !loading && (f.basis === 'manual' || f.basis === 'record');
    const badFinal = !!(m && m.pd && m.pd.finalBad && f.err);   // 작성기한 badDue와 같은 규칙
    const hintTxt = loading ? K.dueLoading : f.basis === 'manual' ? K.finalDueManual : f.basis === 'record' ? K.finalDueRecord : K.finalDueNone;
    const hint = f.basis === 'notice' && !loading ? '' : '<span class="' + (own ? 'pa-info' : loading || f.err ? 'pa-note' : 'pa-err') + '" id="pd-final-hint">' + esc(hintTxt) +
      (own && f.differs ? ' · ' + K.finalDueNoticeIs + ' ' + f.notice : '') + '</span>';
    const clearBtn = f.canClear ? '<button type="button" data-act="pd-final-clear"' + (f.busy ? ' aria-disabled="true"' : '') + '>' + esc(K.finalDueClear) + '</button>' : '';
    const finalInput = '<div class="ts-form"><label class="pa-sub" for="pd-final-date">' + esc(K.finalDueHead) + (f.canEdit ? star : '') +
      '</label><input id="pd-final-date" type="date" value="' + esc(f.date) + '"' + (f.canEdit && !f.busy ? '' : ' readonly') +
      (f.notice ? ' data-notice="1"' : '') + (f.canEdit ? ' aria-required="true"' : '') + (badFinal ? ' aria-invalid="true"' : '') +
      ' aria-describedby="pd-final-err' + (hint ? ' pd-final-hint' : '') + '">' +
      (f.canEdit ? '<button type="button" data-act="pd-final-save"' + (f.busy ? ' aria-disabled="true"' : '') + '>' +
        esc(K.dueSave) + '</button>' : '') + clearBtn + hint + '</div><p class="pa-err" id="pd-final-err" role="alert">' + esc(f.err) + '</p>';
    // 이미 저장된 작성기한이 공고 마감일과 같거나 늦으면(공고 정정 등) 알린다. 날짜는 YYYY-MM-DD라 글자 비교(12-14: 같은 날도 경고).
    const late = d.state === 'ok' && d.date && f.date && d.date >= f.date
      ? '<p class="pa-err" id="pd-late" role="status">' + esc(K.dueLate) + '</p>' : '';
    return '<div class="pa-due">' + b + '<p class="pa-err" id="pd-err" role="alert">' + esc(d.err) + '</p>' +
      finalInput + late + '</div>';
  };
  // 1단계: 배정 상자(+ 맨 아래 마감일) → (12-11 사전준비 승인 요청 줄 삭제) 옛 건의 승인 대기 안내·WRITABLE [제안서 작성하기]만 남는다. 작성 중 줄은 그리지 않는다. [제안서 작성하기]는 없다(12-13, NEXT 178).
  pt.p4PlanHtml = function (m, v) {
    const due = pt.dueBoxHtml(m);
    let box = pxa && m.access ? pxa.assignBoxHtml(m.access, m.pa, due, v) : '';
    if (!box || box.indexOf('class="pa-due"') < 0) box += '<div class="pa-sec" id="pd-sec"><div class="pa-sec-b">' + due + '</div></div>';   // 배정 상자가 없거나 꺼진 건: 마감일은 따로 한 상자
    const sc = str(v.state_cd);
    const end = PROPOSAL_STATES.indexOf(sc) >= 0 ? prep.endHtml(v, { confirm: m.confirm, withdrawing: m.withdrawing }, { noStart: true }) : (sc === 'CANCELLED' ? '' : later(v, T.proposalLater));
    return box + end;
  };
  // 2단계: 제안서 확정본(자동 연계, 읽기 전용) → 제출서류 목록
  pt.p4WriteHtml = function (m, v) {
    const sdm = pt.sdLater(v) ? { state: 'later' } : m.submitDocs;
    // 항목별 접기/펼치기(8-a, 시안 ⑥): 접어도 본문은 hidden으로 남아 입력이 지워지지 않는다. m.wrShut[key] = true 면 접힘.
    const shut = m.wrShut || {}, fin = pt.proposalFinalOf(v);
    const part = function (key, n, title, sum, body) { return pt.accHtml({ act: 'wr-sec', key: key, n: n, title: title, open: shut[key] !== true, sum: sum, body: body }); };
    return '<div class="ts-wr">' +
      part('wrfinal', '1', T.p4.finalHead, fin.state === 'ok' ? fin.list.length + '건' : T.p4.unknown, pt.finalDocsHtml(fin)) +
      part('wrdocs', '2', T.sd.secList, sdm && sdm.state === 'ok' ? pt.sdModel(sdm.d).items.length + '건' : '',
        pt.submitDocsHtml(sdm, { marked: '', noMark: true, locked: m.leadLocked === true, ended: str(v.state_cd) === 'CANCELLED' || !!(m.row && m.row.ended) })) +
      '</div>';
  };
  // 3단계 아래 [제출] 상자(12-07). 서버 view.proposal_submit = { status NONE|PENDING|SUBMITTED, submitted_on, pending_req_id, can_submit, can_cancel }.
  // 키가 없거나(옛 서버) null(열람 허가 경로)이면 상자를 아예 그리지 않는다.
  pt.WARN_SVG = '<svg class="ts-ic" viewBox="0 0 16 16" aria-hidden="true"><path d="M8 2 15 14H1Z"/><path d="M8 6.5v3.4M8 11.8v.1"/></svg>';
  pt.submitOf = function (view, f) {
    const v = view && typeof view === 'object' ? view : {};
    const ps = v.proposal_submit && typeof v.proposal_submit === 'object' ? v.proposal_submit : null;
    if (!ps) return { state: 'hidden' };
    const st = str(ps.status);
    if (st === 'SUBMITTED') return { state: 'done', at: dayOf(ps.submitted_on), canReopen: ps.can_reopen === true,
      reopenReqId: str(ps.reopen_pending_req_id), canCancelReopen: ps.can_cancel_reopen === true };
    if (st === 'PENDING') return { state: 'pending', reqId: str(ps.pending_req_id), canCancel: ps.can_cancel === true && !!str(ps.pending_req_id) };
    if (st !== 'NONE') return { state: 'hidden' };
    if (ps.can_submit !== true) return { state: 'view' };
    const n = f && typeof f.apprN === 'number' ? f.apprN : -1;
    return { state: n >= pt.PREP4.apprMin && n > 0 ? 'on' : 'off' };
  };
  pt.submitErrText = function (status, code) {
    const K = T.p4;
    if (status === 400) return K.subErr400;
    if (status === 403) return K.subErrPerm;
    if (status === 409) return code === 'SUBMIT_INCOMPLETE' ? K.subFailGeneric : (code === 'WATCH_GOAL_REQUIRED' ? K.subErrWatchGoal : K.subErrGone);
    if (status === 404) return K.subErrGone;
    return K.subErrNet;
  };
  pt.submitErrHtml = function (sb) {
    const K = T.p4, miss = arr(sb && sb.missing);
    const list = miss.filter(function (x) { return x && typeof x === 'object' && str(x.label).trim(); });
    const err = str(sb && sb.err);
    let head = '';
    if (list.length) head = K.subFail;
    else if (miss.length) head = K.subFailGeneric;   // 과정은 있다는데 이름이 없다 — 빈 상자·무표시로 두지 않는다
    else if (err) head = err;
    else return '';
    return '<div class="ts-sub-err" id="ts-sub-err" role="alert">' + pt.WARN_SVG + '<div><p class="ts-sub-h">' + esc(head) + '</p>' +
      (list.length ? '<ul>' + list.map(function (x) { const d = str(x.detail).trim(); return '<li>' + esc(str(x.label).trim()) + (d ? '<span class="ts-sub-d"> — ' + esc(d) + '</span>' : '') + '</li>'; }).join('') + '</ul>' : '') +
      '</div></div>';
  };
  pt.submitBoxHtml = function (m, v) {
    const K = T.p4, s = pt.submitOf(v, v && v.prep4), sb = m && m.sub && typeof m.sub === 'object' ? m.sub : {};
    const wrap = function (inner) { return '<div class="ts-sub">' + inner + '</div>'; };
    if (s.state === 'hidden') return '';
    if (s.state === 'done') {
      const ro = m && m.reopen && typeof m.reopen === 'object' ? m.reopen : {};
      const pending = !!s.reopenReqId;
      const form = ro.open && !pending ? '<div class="ts-reopen-form"><label for="ts-reopen-reason">취소 사유</label>' +
        '<textarea id="ts-reopen-reason" maxlength="200" aria-required="true"' + (ro.err ? ' aria-invalid="true" aria-describedby="ts-reopen-error"' : '') + '>' + esc(ro.reason || '') + '</textarea>' +
        (ro.err ? '<p id="ts-reopen-error" role="alert">' + esc(ro.err) + '</p>' : '') +
        '<div class="ts-acts"><button type="button" data-act="reopen-close">닫기</button><button type="button" class="pa-pri" data-act="reopen-go"' + (ro.busy ? ' aria-disabled="true" aria-busy="true"' : '') + '>취소 요청 보내기</button></div></div>' : '';
      return wrap('<p class="ts-sub-done" id="ts-sub-state" tabindex="-1">' + pt.CK_SVG + '<span>' + esc(K.subDone(s.at)) + '</span></p>' +
        (pending ? '<p class="ts-sub-pend">취소 대기 · 영업팀장 확인 중</p>' +
          (s.canCancelReopen ? '<div class="ts-acts"><button type="button" data-act="reopen-cancel" data-req="' + esc(s.reopenReqId) + '">요청 취소</button></div>' : '') :
          (s.canReopen ? '<div class="ts-acts"><button type="button" data-act="reopen-open">확정 취소 요청</button></div>' + form : '')));
    }
    if (s.state === 'pending') {
      return wrap('<p class="ts-sub-pend" id="ts-sub-state" tabindex="-1">' + pt.CK_OPEN_SVG + '<span>' + esc(K.subPend) + '</span></p>' +
        (s.canCancel ? '<div class="ts-acts"><button type="button" data-act="sub-cancel" data-req="' + esc(s.reqId) + '"' + (m && m.withdrawing ? ' aria-disabled="true"' : '') + '>' + esc(K.subCancel) + '</button></div>' : ''));
    }
    if (s.state === 'view') return wrap('<p class="ts-note">' + esc(K.subNot) + '</p>');
    const busy = sb.busy === true, err = pt.submitErrHtml(sb);
    return wrap('<div class="ts-acts"><button type="button" class="pa-pri ts-sub-go" data-act="sub-go"' + (busy || s.state === 'off' ? ' aria-disabled="true"' : '') +
      (busy ? ' aria-busy="true"' : '') + (err ? ' aria-describedby="ts-sub-err"' : '') + '>' + esc(busy ? K.subBusy : K.subGo) + '</button></div>' + err);
  };
  // 3단계: 제안서 품의 자료 올리기(m.apprFiles = prep.js가 만든 목록 표) + 그 아래 [제출] 상자
  pt.p4ApprHtml = function (m, v) {
    const K = T.p4;
    const pre = pb.PRE_OPEN_STATES.indexOf(str(v.state_cd)) >= 0;
    const files = m.apprFiles ? str(m.apprFiles) : (pre ? '' : note(K.filesHidden));
    return sec(K.apprHead, files + (pre || str(v.state_cd) === 'CANCELLED' ? '' : pt.submitBoxHtml(m, v)));
  };
  // 4단계(12-11 A안): 발표 일시·장소 — 고칠 수 있는 사람(can_edit_presentation)은 입력 칸 + [저장], 그 밖은 읽기용 줄만 / 그 아래 발표 자료 두 칸(발표용 제안서 PT_DOC·발표 스크립트 PT_SCRIPT).
  // m = 모델 { ptSave: { busy, err }, ptDocFiles, ptScriptFiles(prep.js가 만든 목록 표 HTML) }. m이 없으면(옛 호출) 읽기용 줄만 — 발표 자료 구획도 없다.
  pt.p4PtHtml = function (v, m) {
    const K = T.p4, p = pt.ptInfoOf(v), x = m && typeof m === 'object' ? m : null, st = x && x.ptSave && typeof x.ptSave === 'object' ? x.ptSave : {};
    let h;
    if (p.state === 'ok' && p.canEdit) {
      const busy = st.busy === true, ro = busy ? ' readonly' : '';
      h = '<div class="ts-sec ts-pt" id="pt-sec"><h4 class="ts-sec-h">' + esc(K.ptHead) + '</h4><div class="pt-grid">' +
        '<label class="pt-lbl" for="pt-date">' + esc(K.ptDateLbl) + '</label><div class="pt-in"><input id="pt-date" type="date" value="' + esc(p.date) + '"' + ro + '></div>' +
        '<label class="pt-lbl" for="pt-time-h">' + esc(K.ptTimeLbl) + '</label><div class="pt-in">' + timeSel.html('pt-time', p.hm, { label: K.ptTimeLbl, attr: busy ? ' disabled' : '' }) + '</div>' +
        '<label class="pt-lbl" for="pt-place">' + esc(K.ptPlaceLbl) + '</label><div class="pt-in"><input id="pt-place" type="text" maxlength="' + K.ptPlaceMax + '" value="' + esc(p.place) + '" placeholder="' + esc(K.ptPlaceHolder) +
        '" autocomplete="off" aria-describedby="pt-cnt pt-err"' + ro + '><span class="pt-cnt" id="pt-cnt">' + p.place.length + '/' + K.ptPlaceMax + '</span></div></div>' +
        '<div class="ts-form"><button type="button" id="pt-save" data-act="pt-save"' + (busy ? ' aria-disabled="true" aria-busy="true"' : '') + '>' + esc(busy ? K.ptSaving : K.ptSave) + '</button>' +
        '<span class="st" id="pt-st" aria-live="polite"></span></div><p class="pa-err" id="pt-err" role="alert">' + esc(str(st.err)) + '</p>' + note(K.ptSame) + '</div>';
    } else {
      const val = function (y) { return y ? '<span class="m">' + esc(y) + '</span>' : esc(K.ptEmpty); };
      h = '<dl class="ts-facts"><div><dt>' + esc(K.ptAt) + '</dt><dd>' + val(p.at) + '</dd></div><div><dt>' + esc(K.ptPlace) + '</dt><dd>' + val(p.place) + '</dd></div></dl>';   // 읽지 못했을 때의 '확인할 수 없음'은 위 체크 목록 한 곳에만(12-07 qa) — 본문은 '—'
    }
    if (!x || pb.PRE_OPEN_STATES.indexOf(str(v && v.state_cd)) >= 0) return h;
    const one = function (head, files, n) { return sec(head, files ? str(files) : (typeof n === 'number' && n >= 0 ? note(K.ptFilesN(n)) : note(K.filesHidden))); };
    return h + pt.p4PtOwnersHtml(v, x) + one(K.ptDocHead, x.ptDocFiles, v && v.pt_doc_count) + one(K.ptScriptHead, x.ptScriptFiles, v && v.pt_script_count);
  };
  // 4단계 'PT 담당자 (선택)' 구획(12-20, design-reviewer 2026-12-20_2137 ①): 발표 일시·장소 아래, 발표 자료 위. m.pto = { busy, err, st }(prep.js S.pto).
  // 개시 전 상태·허가 열람(pt_owners null)·키 없음이면 ''. 읽을 수만 있으면 소속·이름 두 열(단추 없음). 이름·소속은 esc()만 거친다.
  pt.p4PtOwnersHtml = function (v, m) {
    const K = T.p4, o = pt.ptoInfoOf(v);
    if (o.state === 'none' || pb.PRE_OPEN_STATES.indexOf(str(v && v.state_cd)) >= 0) return '';
    const x = m && m.pto && typeof m.pto === 'object' ? m.pto : {};
    const head = '<h4 class="ts-sec-h">' + esc(K.ptoHead) + (o.state === 'ok' ? ' <span class="pa-xn" id="pto-n"><span class="m">' + o.list.length + '</span>' + (o.canEdit ? ' / ' + K.ptoMax : '') + '명</span>' : '') + '</h4>';
    const tbl = function (cols, body) {
      return '<table class="pa-tbl"><caption class="sr-only">' + esc(K.ptoCap) + '</caption><colgroup><col style="width:40%"><col>' + (cols === 3 ? '<col style="width:72px">' : '') + '</colgroup><thead><tr><th>' + esc(K.ptoColOrg) + '</th><th>' + esc(K.ptoColName) + '</th>' +
        (cols === 3 ? '<th><span class="sr-only">' + esc(K.ptoColAct) + '</span></th>' : '') + '</tr></thead><tbody>' + body + '</tbody></table>';
    };
    if (o.state === 'unknown') return '<div class="ts-sec" id="pto-sec">' + head + tbl(2, '<tr><td colspan="2">' + esc(K.ptoUnknown) + '</td></tr>') + '</div>';   // 빈 표로 그리지 않는다 — 0명으로 읽히면 안 된다
    const edit = o.canEdit, cols = edit ? 3 : 2;
    const rows = o.list.map(function (p) {
      return '<tr><td>' + (p.org_label ? esc(p.org_label) : '—') + '</td><td>' + esc(p.name) + '</td>' +
        (edit ? '<td>' + (p.emp_no ? '<button type="button" data-act="pto-del" data-emp="' + esc(p.emp_no) + '" aria-label="' + esc(K.ptoDelLbl(p.name)) + '">' + esc(K.ptoDel) + '</button>' : '') + '</td>' : '') + '</tr>';
    }).join('');
    let h = '<div class="ts-sec" id="pto-sec">' + head + tbl(cols, rows || te.rowHtml(cols, { text: K.ptoEmpty }));
    if (edit) {
      const full = o.list.length >= K.ptoMax, busy = x.busy === true;
      h += '<div class="ts-form"><button type="button" id="pto-open" data-act="pto-open" aria-haspopup="dialog"' + (full || busy ? ' aria-disabled="true"' : '') + (busy ? ' aria-busy="true"' : '') + '>' + esc(K.ptoOpen) + '</button>' +
        '<span class="st" id="pto-st" aria-live="polite">' + esc(str(x.st)) + '</span></div><p class="pa-err" id="pto-err" role="alert">' + esc(str(x.err)) + '</p>';
    } else if (str(x.err)) {
      h += '<p class="pa-err" id="pto-err" role="alert">' + esc(str(x.err)) + '</p>';   // 403·409로 읽기 전용이 돼도 방금 누른 동작의 결과 문장은 남긴다
    }
    return h + '</div>';
  };
  // 새 4단계 본문: 완료 조건 체크 목록(끝난 조건은 ✓ + 초록) → 단계 본문
  pt.p4BodyHtml = function (m, s) {
    const v = m.view || {}, ck = pt.p4Checks(s, v);
    const top = pt.condChecksHtml(ck, pt.p4All(ck) ? G.ck.allDone : '');
    switch (s.id) {
      case 'PREP_PLAN': return top + pt.p4PlanHtml(m, v);
      case 'PREP_WRITE': return top + pt.p4WriteHtml(m, v);
      case 'PREP_APPR': return top + pt.p4ApprHtml(m, v);
      default: return top + pt.p4PtHtml(v, m);
    }
  };

  // m: prep.caseHtml과 같은 모델 + { row, marks, rowState, idx, markBusy }
  pt.bodyHtml = function (m) {
    const idx = pt.clampIdx(m.idx);
    const locked = pt.stepLocked(m.view, idx);
    if (locked) m = Object.assign({}, m, { leadLocked: true, view: lockTasks(m.view || {}) });
    const v = m.view || {};
    const s = pt.STEPS[idx];
    const n = pt.STEPS.length;
    const realGate = pt.markGate(v, m.row, m.rowState);
    const gate = locked ? { can: false, why: '', open: realGate } : realGate;
    const ctx = { confirm: m.confirm, withdrawing: m.withdrawing };
    const sk = pt.stageKind(s);   // 5·6·7단계 — 본문과 완료 조건 줄은 stageBodyHtml이 상태 줄 뒤에 그린다
    const p4 = pt.isPrep4(s);     // 제안서 작성 구간 4단계(12-07) — 본문 맨 위 완료 조건 체크 목록은 p4BodyHtml이 그린다
    let h = '<div class="ts-pos">' + esc(pt.phaseLabel(s.ph)) + ' · ' + pt.stepNo(idx) + ' / ' + pt.phaseSize(s.ph) + '</div>' +
      (locked ? '<div class="ts-titlerow">' : '') +
      '<h3 class="ts-step-title" id="ts-step-title" tabindex="-1">' + esc(s.label) + '</h3>' +
      (locked ? '<span class="ts-locktag">' + prep.LOCK_SVG + esc(prep.LOCK.tag) + '</span></div>' : '') +
      (sk || p4 ? '' : pt.condHtml(s, v, m.row, m.marks));
    if (s.kind === 'start') {
      const sc = str(v.state_cd);
      if (sc === 'CONFIRMED' || sc === 'OPEN_PENDING') h += note((v.viewer && v.viewer.assignee_locked === true) ? T.startHintWatch : T.startHint) + prep.endHtml(v, ctx);
      else if (sc === 'CANCELLED') h += note(T.startEnded);
      else {
        // 담당자는 여러 명일 수 있다. 변경은 이 화면에서(사용자 11-25) — 담당자 고르기 창을 지금 담당자가 골라진 채로 연다.
        const as = (Array.isArray(v.assignees) ? v.assignees : []).filter(function (a) { return a && str(a.name); });
        const vw = v.viewer || {};
        // 기획 승인 대기 중에는 서버가 막는다(409) — 단추도 내지 않는다. 팀장은 이 건의 팀장일 때만 서버가 받아 준다.
        const chgPending = vw.assignee_change_pending_req_id != null && vw.assignee_change_pending_req_id !== '' && vw.assignee_change_pending_req_id !== 0;   // 담당자 변경 결재 진행 중 — 서버가 CHANGE_PENDING 409 로 막는다
        const lockedSolo = vw.assignee_locked === true;  // 관심 건 — 담당이 혼자뿐이면 바꿀 것이 없다(추가 불가·주인 빼기 불가)
        const canChange = ['IN_PROGRESS', 'WRITABLE', 'WRITING'].indexOf(sc) >= 0 && (vw.is_assignee === true || m.role === prep.LEAD) && (!lockedSolo || as.length > 1);
        h += note(T.startDone) + '<div class="ts-sec"><h4 class="ts-sec-h">' + esc(T.assigneeCount(as.length)) + '</h4>' +
          (as.length ? '<ul class="ts-people">' + as.map(function (a) {
            return '<li><b>' + esc(a.name) + '</b>' + (str(a.position) ? '<span class="ts-note">' + esc(a.position) + '</span>' : '') + '</li>';
          }).join('') + '</ul>' : note(prep.T.noAssignees)) +
          (canChange ? '<div class="ts-acts"><button type="button" data-act="assignee-change"' + (chgPending ? ' disabled aria-describedby="ts-asg-pending"' : '') + '>' + esc(T.changeAssignee) + '</button></div>' : '') +
          (chgPending ? note(T.changeAssigneePending, 'ts-note-pending', 'ts-asg-pending') : note(lockedSolo ? T.changeAssigneeNoteWatch : canChange ? (vw.assignee_change_mode === 'APPROVAL' ? T.changeAssigneeNoteApproval : T.changeAssigneeNoteDirect) : T.changeAssigneeView)) + '</div>';
      }
    } else if (s.kind === 'notice') {
      // 기관정보 팝업과 같은 내용을 읽기 전용으로(m.notice = { state: 'ok'|'none'|'loading', html, gaps } — prep.js가 dashboard.js로 만든다)
      const ni = m.notice || {};
      // 확인 기록(누가·언제) — 서버 칸의 mark DONE. 확인 취소는 체크할 수 있는 담당만.
      const nc = pt.cellState(m.row, s.cd, m.marks);
      const craw = m.row && m.row.cells && m.row.cells[s.cd] ? m.row.cells[s.cd] : {};
      const done = nc.mark === 'DONE';
      if (done) {
        h += '<div class="ts-markrow" data-col="' + esc(s.cd) + '"><span class="ts-cell">' + pb.glyphSvg('done') + '<span>' + esc(T.stNoticeOk) + '</span></span>' +
          '<span class="ts-last">' + esc([nc.by, pb.fullDate(craw.confirmed_on) || nc.date].filter(Boolean).join(' ')) + '</span>' +
          (gate.can ? '<button type="button" data-act="mark" data-col="' + esc(s.cd) + '" data-mk="NONE"' + ((m.markBusy || {})[s.cd] ? ' aria-disabled="true"' : '') + '>' + esc(T.noticeUndo) + '</button>' : '') + '</div>';
      }
      h += pt.noticeChecksHtml(ni.checks);
      if (ni.state === 'ok') {
        const gaps = Array.isArray(ni.gaps) ? ni.gaps : [];
        const nBad = (Array.isArray(ni.checks) ? ni.checks : []).filter(function (c) { return c && c.bad; }).length;
        h += gaps.length
          ? '<div class="ts-gaps" role="note"><b>' + esc(T.noticeGapsHead(gaps.length)) + '</b><ul>' + gaps.map(function (g) { return '<li>' + esc(g) + '</li>'; }).join('') + '</ul>' +
            (done ? '' : '<p>' + esc(T.noticeGapsNo) + '</p>') + '</div>'
          : (done ? '' : (nBad > 0
            ? '<p class="ts-okline is-note" role="note"><span>' + esc(gate.can ? T.noticeNote(nBad) : T.noticeNoteView(nBad)) + '</span></p>'
            : '<p class="ts-okline" role="note">' + pt.CK_SVG + '<span>' + esc(gate.can ? T.noticeOk : T.noticeOkView) + '</span></p>'));
        h += '<div class="ts-notice">' + str(ni.html) + '</div>';   // dashboard.js가 이스케이프해 만든 마크업
      } else {
        h += note(ni.state === 'loading' ? T.noticeLoading : T.noticeNoRec);
      }
      h += '<div class="ts-sec"><h4 class="ts-sec-h">' + esc(T.noticeFilesTitle) + '</h4>' + (m.noticeFiles ? str(m.noticeFiles) : later(v, T.filesLater)) + '</div>';
      h += note(T.noticeGuide) + '<div class="ts-acts">' + T.noticeNav.map(function (n) {
        return '<button type="button" data-act="go-nav" data-nav="' + n[0] + '">' + esc(n[1]) + '</button>';
      }).join('') + '</div>';
    } else if (p4) {
      h += pt.p4BodyHtml(m, s);
    } else if (s.id === 'SUBMIT_DOCS') {
      // (옛 6단계 분기 — 12-07부터 새 4단계에서는 도달하지 않는다. 정리는 cleaner 몫)
      // 제출서류: 서류 목록 절(.ts-sec.sd는 submitDocsHtml이 스스로 그린다) + 완료 체크 절. 준비 과제 카드(tasksBlock)는 쓰지 않는다.
      const sdm = pt.sdLater(v) ? { state: 'later' } : m.submitDocs;
      h += pt.submitDocsHtml(sdm, { marked: pt.cellState(m.row, s.cd, m.marks).mark, ended: str(v.state_cd) === 'CANCELLED' || !!(m.row && m.row.ended) }) +
        sec(T.sd.secMark, markBlock(m, s, gate) + note(gate.why));
    } else if (sk) {
      h += pt.stageBodyHtml(m, s, sk, gate);
    } else if (s.id === 'AGREE_LEGAL') {
      h += markBlock(m, s, gate) + note(gate.why) + agreeHtml(m, s, gate);
    } else if (s.id === 'CEREMONY') {
      const cc = pt.cellState(m.row, s.cd, m.marks).mark;
      h += pt.ceremonyHtml(v, m, cc === 'DONE') + markBlock(m, s, gate) + note(gate.why);
    } else if (s.kind === 'manual' || s.kind === 'group') {
      h += markBlock(m, s, gate) + note(gate.why) + tasksBlock(m, s);
    } else if (s.kind === 'proposal') {
      const open = v.state_cd === 'CANCELLED' ? [] : pt.openBefore(v, m.row, m.marks);
      h += note(T.proposalHint) + (open.length ? '<p class="pp-next" role="note">' + esc(T.openBefore(open)) + '</p>' : '') + '<dl class="ts-facts"><div><dt>제안서(디자인 최종)</dt><dd>' + stateSpan(pt.cellState(m.row, s.cd, m.marks)) + '</dd></div></dl>' +
        (PROPOSAL_STATES.indexOf(str(v.state_cd)) >= 0 ? prep.endHtml(v, ctx) : (v.state_cd === 'CANCELLED' ? '' : later(v, T.proposalLater)));
    } else {   // auto — 준비 과제를 여기에서 처리한다
      if (s.id === 'PROFIT') h += note(T.profitHint);
      const tb = s.id === 'INST_ANALYSIS' ? foldBlock(m, s) : tasksBlock(m, s);
      h += tb || note(T.taskNone);
      if (s.id === 'INST_ANALYSIS') h += sec(T.secScoring, pt.scoringHtml(m.scoring));
    }
    const prev = idx > 0 ? { label: T.prev(pt.STEPS[idx - 1].label), off: false } : { label: T.prevNone, off: true };
    const next = idx < n - 1 ? { label: T.next(pt.STEPS[idx + 1].label), off: false } : { label: T.nextNone, off: true };
    return h + '<div class="ts-pager"><button type="button" data-act="ts-prev"' + (prev.off ? ' disabled' : '') + '>' + esc(prev.label) + '</button>' +
      '<button type="button" class="ts-go" data-act="ts-next"' + (next.off ? ' disabled' : '') + '>' + esc(next.label) + '</button></div>';
  };
  // 4단계 [다음]에서 확정본 지정을 물을 파일들(최근에 올린 순). 묻지 않는 경우는 null.
  // 조건: 4단계(PROFIT)·담당자(viewer.is_assignee)·끝난 건 아님·첨부 목록을 받음·유효한 T3 파일 1개 이상·그중 확정본 없음.
  pt.confirmAskFiles = function (idx, view, attach) {
    const s = pt.STEPS[pt.clampIdx(idx)];
    const v = view || {};
    if (s.id !== 'PROFIT' || !(v.viewer && v.viewer.is_assignee === true) || str(v.state_cd) === 'CANCELLED' || !Array.isArray(attach)) return null;
    const rows = attach.filter(function (r) { return r && r.valid && (!r.task_cd || r.task_cd === 'T3'); });
    if (!rows.length || rows.some(function (r) { return !!r.confirmed; })) return null;
    const at = function (r) { const t = Date.parse(str(r.uploaded_at)); return isNaN(t) ? 0 : t; };
    return rows.slice().sort(function (a, b) { return at(b) - at(a) || (Number(b.attach_id) || 0) - (Number(a.attach_id) || 0); });
  };
  // 7단계 [다음]에서 이사회 일정을 물을 때: 7단계·자료 있음·일정 등록을 허락받은 사람(담당자)·일정 비어 있음·결과(가결·부결) 전.
  pt.schedAsk = function (idx, board, stage) {
    const s = pt.STEPS[pt.clampIdx(idx)], b = board || {}, g = stage || {};
    return s.id === 'BOARD_DOC' && b.state === 'ok' && str(g.hold_cd) === 'TARGET' && g.can_edit === true && !(g.sections && g.sections.date === true);
  };
  function askBox(title, desc, mid, acts, moreDesc) {   // moreDesc = 본문 뒤에 함께 읽힐 id(예: 남은 곳 목록)
    return '<div class="modal-box tm-modal-box ts-ask" role="dialog" aria-modal="true" aria-labelledby="ts-ask-t" aria-describedby="ts-ask-d' + (moreDesc ? ' ' + moreDesc : '') + '">' +
      '<h3 id="ts-ask-t">' + esc(title) + '</h3><p id="ts-ask-d" class="ts-ask-d">' + esc(desc) + '</p>' + mid +
      '<div class="tm-m-actions">' + acts + '</div></div>';
  }
  function askBtn(id, label, go, extra) {
    return '<button type="button" id="' + id + '"' + (go ? ' class="ts-go"' : '') + (extra || '') + '>' + esc(label) + '</button>';
  }
  function piiBadge(r) { return r.pii_note ? '<span class="wf-badge gap">' + esc(T.askSetPii(str(r.pii_note))) + '</span>' : ''; }
  // [다음] 확인 팝업(사용자 11-25: 단계마다 공통). 첫 포커스는 창이 권하는 동작.
  //   o(선택) = { view, row, marks, attach, board, noticeDue, dateDirty, stUi } — dateDirty·stUi는 위원회 '아직 끝나지 않은 곳' 창(사용자 12-06)에만 쓴다. 4단계 확정본 지정 확인·7단계 일정 확인·2단계 확인 기록 문안에 쓴다.
  //   확정본 지정 확인·일정 확인이 뜨면 공통 팝업은 뜨지 않는다(두 창을 잇달아 띄우지 않는다).
  pt.nextAskHtml = function (idx, o) {
    const x = o || {};
    const i = pt.clampIdx(idx);
    const s = pt.STEPS[i + 1];
    if (!s) return '';
    const cur = pt.STEPS[i], title = T.nextAskTitle(cur);   // 모든 [다음] 확인 창 제목: '<지금 단계 이름> 확인'(사용자 12-06)
    if (pt.stepLocked(x.view, i)) return askBox(title, T.nextAsk(s.label, true), '', askBtn('pp-nx-no', T.nextNo) + askBtn('pp-nx-ok', T.nextOk, true));   // 잠긴 단계: 확정본 지정·완료 표시를 묻지 않는다
    const files = pt.confirmAskFiles(i, x.view, x.attach);
    if (files) {
      const one = files.length === 1;
      const err = '<p id="ts-ask-err" class="ap-err" role="alert"></p>';
      const tail = '<p class="tm-note">' + esc(T.askSetNote) + '</p>';
      const acts = askBtn('pp-nx-no', T.nextNo) + askBtn('pp-nx-skip', T.askSetSkip) +
        askBtn('pp-nx-set', T.askSetGo, true, ' data-attach="' + esc(str(files[0].attach_id)) + '"');
      if (one) return askBox(title,T.askSetOne(str(files[0].name)), (piiBadge(files[0]) ? '<p class="tm-note">' + piiBadge(files[0]) + '</p>' : '') + tail + err, acts);
      const list = '<div class="modal-scroll tm-m-body"><fieldset class="tm-fs"><legend>' + esc(T.askSetLegend) + '</legend>' + files.map(function (r, k) {
        const who = r.uploaded_by && r.uploaded_by.name ? r.uploaded_by.name : '';
        return '<div><label><input type="radio" name="ts-ask-file" value="' + esc(str(r.attach_id)) + '"' + (k === 0 ? ' checked' : '') + '> ' + esc(str(r.name)) + '</label><br>' +
          '<span class="pp-fsize">' + esc(prep.stamp(r.uploaded_at)) + (who ? ' · ' + esc(who) : '') + '</span>' + (piiBadge(r) ? ' ' + piiBadge(r) : '') + '</div>';
      }).join('') + '</fieldset></div>';
      return askBox(title, T.askSetMany(files.length), list + tail + err, acts);
    }
    const stg = pt.stageOf(x.view, cur);
    // 위원회(12-06)·이사회(12-07)는 이미 '완료 표시(DONE)'인 단계에서도 저장 안 한 변경·다시 열린 구획이 있으면 목록 창을 띄운다(사용자 12-06 지적: DONE이면 공통 창으로 빠져 줄이 안 보였다).
    const cmDone = !!pt.stageKind(cur) && str(stg && stg.state) === 'DONE';
    if (stg && str(stg.hold_cd) === 'TARGET' && (str(stg.state) !== 'DONE' || cmDone) && !pt.stageReadOnly(stg, pt.markGate(x.view, x.row, x.rowState))) {   // 쓸 수 없는 사람은 아래 공통 창(완료 단추 없음)
      // 옛 이사회 C4 창('이사회 일정 전인가요?' + [일정 전이라 넘어가기]·[개최일자 적기])은 12-07에 아래 목록 창의 '1 이사회 개최일자' 줄로 합쳤다(pt.schedAsk는 남겨 둔다).
      const kind = pt.stageKind(cur), meet = pt.meetingName(cur), sc = stg.sections || {};
      if (kind === 'COMMITTEE' || kind === 'BOARD') {   // 위원회(사용자 12-06)·이사회(12-07): 필수 구획이 남았거나 저장 안 한 변경(날짜·승인안 초안)이 있으면 '아직 끝나지 않은 곳' 창. 첫 커서 [닫기], 두 단추 모두 보통 단추.
        const lines = pt.cmAskLines(cur, stg, { dateDirty: x.dateDirty === true, stUi: x.stUi });
        if (lines.length) {
          const stillDone = cmDone && stg.done_stale !== true;   // 완료 표시가 그대로인 채 저장 안 한 변경만 있음 — '완료로 표시되지 않습니다' 문구는 틀리다
          return askBox(title, stillDone ? G.ask.bodyDone(cur.label) : G.ask.body(cur.label), pt.askListHtml(lines),
            askBtn('pp-nx-no', T.nextNo, false, ' data-first="1"') + askBtn('pp-nx-ok', stillDone ? T.nextOk : G.c3Go), 'ts-ask-list');
        }
      }
      if (cmDone) return askBox(title, T.nextAsk(s.label, true), '', askBtn('pp-nx-no', T.nextNo) + askBtn('pp-nx-ok', T.nextOk, true));   // 변경 없는 완료 단계 = 공통 창
      const openKeys = Object.keys(sc).filter(function (k) { return sc[k] !== true && pt.SERVER_SEC[k]; });
      if (!openKeys.length) {   // C2: 필수 구획을 다 끝냄
        return askBox(title, G.c2Body(cur.label, s.label), '<p id="ts-ask-err" class="ap-err" role="alert"></p>',
          askBtn('pp-nx-no', T.nextNo) + askBtn('pp-st-done', G.c2Go, true));
      }
      // C3: 필수 구획이 남음 — 기존 문장 + 남은 구획 이름
      return askBox(title, T.nextAsk(s.label, false) + ' ' + G.c3List(openKeys.map(function (k) { return pt.secFull(kind, meet, pt.SERVER_SEC[k], pt.sheetKind(cur, stg), pt.isRatePre(cur)); })), '',
        askBtn('pp-nx-no', T.nextNo) + askBtn('pp-nx-ok', G.c3Go, true));
    }
    if (cur.id === 'INST_ANALYSIS') {   // 3단계(사용자 12-15): 끝내지 않은 과제·요약의 빈칸을 알린다. 막지 않는다. 없거나 요약을 못 불러왔으면 아래 공통 창
      const sm = pt.sumAskModel(x.view, x.sum);
      if (sm && (sm.tasks.length || sm.gaps.length)) {
        return askBox(title, T.sumAskLead, pt.sumAskHtml(sm), askBtn('pp-nx-no', T.nextNo, false, ' data-first="1"') + askBtn('pp-nx-ok', T.nextOk), 'ts-ask-gaps');
      }
    }
    const gaps = cur.kind === 'notice' ? arr(x.noticeGaps) : [];
    if (gaps.length) {   // 2단계에 빠진 항목이 있으면 이름을 알려 준다(12-06 규칙). 아직 확인 전이면 넘어가도 기록되지 않는다고 함께 말한다.
      const done = pt.cellState(x.row, cur.cd, x.marks).mark === 'DONE';
      return askBox(title, T.nextAsk(s.label, true) + (done ? '' : ' ' + T.noticeGapsNo),
        '<div class="ts-gaps" id="ts-ask-gaps"><b>' + esc(T.noticeGapsHead(gaps.length)) + '</b><ul>' + gaps.map(function (g) { return '<li>' + esc(g) + '</li>'; }).join('') + '</ul></div>',
        askBtn('pp-nx-no', T.nextNo) + askBtn('pp-nx-ok', T.nextOk, true), 'ts-ask-gaps');
    }
    if (x.noticeDue === true) return askBox(title,T.nextAskNotice(s.label), '', askBtn('pp-nx-no', T.nextNo) + askBtn('pp-nx-ok', T.nextOkNotice, true));
    const closed = pt.stepState(pt.STEPS[i], x.view, x.row, x.marks).closed;
    return askBox(title, T.nextAsk(s.label, closed), '', askBtn('pp-nx-no', T.nextNo) + askBtn('pp-nx-ok', T.nextOk, true));
  };

  // ── 상세 전체 ────────────────────────────────────────────────────
  // 머리(기관·상태·확정 취소/중단)와 알림 줄은 prep.js 것을 그대로 쓰고, 옛 5칸 단계 막대·과제 목록 자리에 구간·단계 틀이 들어간다.
  pt.caseHtml = function (m) {
    const v = m.view || {};
    const idx = pt.clampIdx(m.idx);
    // 제안서 담당자 가리기(12-07): 권한은 역할이 아니라 m.access(서버 /bidcases/{id}/access)만 본다. m.access가 없으면(응답 없음·404) 아래 분기는 모두 건너뛴다.
    const acc = pxa && m.access ? m.access : null, phk = pt.phaseOf(idx), lvl = acc ? pxa.level(acc, phk) : '';
    if (acc && pxa.noneAll(acc)) return prep.caseHeadHtml(m) + pxa.noAssignHtml();
    const pm = pt.phaseModel(v, m.row, m.marks, idx);
    if (acc) pm.forEach(function (p) { p.veil = pxa.level(acc, p.key) === 'NONE'; });
    const grantVeil = !acc && !!pxa && pxa.grantVeil(v, phk);   // 1구간 열람 허가자 + 응답 없음 → 2구간은 가림(12-07 qa P2-5, veilHtml 은 열람 요청 길 없이 '확인할 수 없습니다')
    if (grantVeil) pm.forEach(function (p) { if (p.key === phk) p.veil = true; });
    if (lvl === 'NONE' || grantVeil) {   // 실제 단계·값은 DOM에 넣지 않는다 — 자리표시 막대와 요청 단추뿐
      return prep.caseHeadHtml(m) + pt.phasesHtml(pm) + pxa.veilHtml(phk, pt.phaseLabel(phk), acc) + '<div id="ts-live" class="sr-only" role="status"></div>';
    }
    // 접근 응답이 없어도 view_basis 가 담당자(PROPOSAL_ASSIGNEE)면 2구간 위에 같은 읽기 전용 안내(12-12 qa F5, 잠금은 pa.afterPaintGrant)
    const asgRo = !!pxa && phk === 'prep' && (acc ? pxa.isAssigneeOnly(acc) : v.view_basis === pxa.ASSIGNEE);   // PROPOSAL_HISTORY 는 이 안내(작업함으로 가기)를 쓰지 않고 읽기 전용 띠(roItem)
    const ro = asgRo ? pxa.asgRoItem() : (acc && lvl === 'READ' ? pxa.roItem(acc, phk, v, pt.phaseLabel(phk)) : null);   // 읽기 전용 알림은 상단 띠 한 곳에서만
    return prep.caseHeadHtml(m) + prep.caseNoticeHtml(Object.assign({}, m, { ro: ro })) +
      pt.phasesHtml(pm) +
      '<div class="ts-detail"><nav class="ts-steps" id="ts-steps" aria-label="' + esc(T.stepsNav(pt.phaseLabel(pt.phaseOf(idx)))) + '">' +
      pt.stepsHtml(pt.stepsModel(v, m.row, m.marks, idx)) + '</nav>' +
      '<section class="ts-body" id="ts-body" aria-labelledby="ts-step-title">' + pt.bodyHtml(m) + '</section></div>' +
      '<div id="ts-live" class="sr-only" role="status"></div>';
  };

  // ── 상세 로딩 스켈레톤(사용자 12-16) ─────────────────────────────
  // 서버 상세 응답이 오기 전의 caseHtml 모양: 기관 이름 + 뱃지 막대, 구간 3칸(진짜 이름), 단계 목록 틀, 본문 카드. 모두 aria-hidden — 낭독은 skel.sync(#pp-case)가 맡는다.
  // 기관 이름은 아는 값이라 진짜 글자(호출 쪽이 id="pp-case-title" 머리를 그린다). 값 자리만 막대.
  pt.SK_STEPS = 6;   // 단계 목록 줄 수(실제 구간별 5~9개 중 보통 값)
  pt.caseSkeletonHtml = function (name) {
    const phases = '<div class="ts-phases" aria-hidden="true">' + pt.PHASES.map(function (p, n) {
      return '<div class="ts-phase sk-item"><span class="ts-pno">' + (n + 1) + '</span><span class="ts-pname">' + esc(p.label) + '</span>' + skel.line('28px', n) + '</div>';
    }).join('') + '</div>';
    const steps = '<nav class="ts-steps" aria-hidden="true">' + skel.listHtml(pt.SK_STEPS, { listTag: 'ol', itemTag: 'li', itemCls: 'ts-step' }, function (i) {
      return '<span class="ts-no">' + skel.line('12px', i) + '</span><span class="ts-gl">' + skel.line('12px', i) + '</span><span class="ts-name">' + skel.line(0.8, i) + '</span><span class="ts-cnt">' + skel.line('24px', i) + '</span>';
    }) + '</nav>';
    const body = '<section class="ts-body sk-body" aria-hidden="true"><div class="ts-step-title">' + skel.line(0.35, 0) + '</div>' +
      [0.9, 0.78, 0.66, 0.84].map(function (w, i) { return '<div>' + skel.line(w, i) + '</div>'; }).join('') +
      '<div>' + skel.chipsHtml([96, 96]) + '</div></section>';
    return '<div class="tm-case-head"><div><div class="pp-titlerow"><h2 id="pp-case-title" class="tm-title" tabindex="-1">' + esc(str(name)) + '</h2>' +
      '<span class="pp-badges" aria-hidden="true">' + skel.chip(64) + '</span></div></div></div>' +
      phases + '<div class="ts-detail sk-detail">' + steps + body + '</div>';
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = pt;
  else root.preptask = pt;
})(typeof self !== 'undefined' ? self : this);
