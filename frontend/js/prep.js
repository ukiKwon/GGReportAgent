(function (root) {
  'use strict';
  // 제안서 사전준비 프로세스 — 준비중 화면 자리(#tab-soon 안 #pp-root, 고정 id 'soon:사전준비')에서 열린다.
  // 입찰 현황판·지도 상세 팝업의 [제안 확정]·[제안 준비 시작]이 이 파일의 순수 함수(popoverAction 등)를 함께 쓴다.
  // 규격: handoff/agents/design-reviewer/2026-11-11_1421_a3b0ec71.md §5·§6.
  //
  // 서버 계약: GET/POST /preps · GET /bidcases/{id}/prep(상세·viewer 플래그) · .../prep/history ·
  //   POST .../prep/unconfirm|cancel|open-requests|plan-approval-requests|start-writing · POST .../prep/tasks/{cd}/check|uncheck ·
  //   PUT|DELETE .../prep/tasks/T3/confirmed-file · GET|POST .../prep/attachments · GET .../attachments/{id}/content · POST .../void ·
  //   POST /approval-requests/{id}/cancel · GET /assignment-candidates
  // 버튼을 보일지는 서버 viewer·task 플래그를 따른다(화면이 권한을 새로 해석하지 않는다).
  // 이 파일은 순수 함수(위)와 DOM 배선(아래)으로 나뉜다. 순수 함수만 node 테스트 대상이다.
  const prep = {};
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const errtext = isNode ? require('./errtext.js') : root.errtext;
  const tm = isNode ? require('./team.js') : root.tm;
  const te = isNode ? require('./tblempty.js') : root.tblEmpty;
  const timeSel = isNode ? require('./timesel.js') : root.timeSel;
  const guide = isNode ? require('./guide.js') : root.guide;   // 상단 띠·[다른 알림] 팝업(NEXT 176 2차)
  const skel = isNode ? require('./skel.js') : root.skel;   // 상세 로딩 스켈레톤(12-16)

  prep.SOON_ID = 'soon:사전준비';                      // nav.PREP_ID와 같아야 한다(테스트가 대조)
  prep.VIEW_ROLES = ['영업팀', '영업팀장', '영업부장'];   // nav.TEAM_ROLES와 같아야 한다
  prep.IT_ROLES = ['전산팀', '전산팀장'];                // 전산 짧은 표(prepboard)로 이 화면에 들어온다 — 관문만 통과, 지도 팝오버·확정은 영업 전용 그대로
  prep.CONFIRM_ROLES =['영업팀', '영업팀장'];          // 제안 확정은 영업부장이 하지 않는다
  prep.LEAD = '영업팀장';
  prep.T1_NAME = '기관 선정 입찰참여 관련 요약';
  prep.MAX = 10;
  prep.REASON_MAX = 200;
  prep.TABS = [{ key: 'active', label: '진행 중' }, { key: 'closed', label: '취소·중단' }];
  prep.STATE_ORDER = ['CONFIRMED', 'OPEN_PENDING', 'IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING', 'CANCELLED'];
  const TASK_STATES = ['IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING'];
  prep.TASK_STATES = TASK_STATES;   // preptask.js가 '읽기 전용' 안내 줄 판정에 쓴다
  const AFTER_PLAN = ['APPROVAL_PENDING', 'WRITABLE', 'WRITING'];   // 사전준비 승인 요청 뒤 — 완료 취소는 확인 줄을 한 번 거친다

  // ── 문구 (규격 §5) ───────────────────────────────────────────────
  const T = {
    loading: '불러오는 중…',
    retry: '다시 시도',
    listErr: '사전준비 목록을 불러오지 못했습니다.',
    detailErr: '이 건의 준비 과제를 불러오지 못했습니다.',
    file: '서버에 연결된 상태에서만 쓸 수 있는 화면입니다.',
    login: '로그인이 필요합니다. 사번으로 로그인해 주세요.',
    forbidden: function (roleLabel) {
      return '이 화면은 영업팀·영업팀장·영업부장이 쓰는 화면입니다. 지금 계정(' + (roleLabel || '소속 없음') + ')으로는 볼 수 없습니다.';
    },
    emptyActive: '제안 확정한 기관이 없습니다. 목표/관심 기관 설정에서 올해 목표 기관을 고르고 표 위 [제안 사전준비]를 누르면 여기에 나타납니다.',
    emptyClosed: '취소하거나 중단한 건이 없습니다.',
    emptyQuery: function (q) { return '\'' + q + '\'와 맞는 기관이 없습니다.'; },
    openMap: '목표/관심 기관 설정 열기',
    pick: '왼쪽 목록에서 기관을 고르세요. 진행 단계와 준비 과제가 여기에 보입니다.',
    noView: '이 건의 상세를 볼 수 없습니다. 영업팀장·영업부장은 모든 건을, 영업팀은 확정됨 건(승인 대기 중에는 신청자도)을, 그 밖에는 담당자(중단된 건은 옛 담당자)만 볼 수 있습니다.',
    noViewShort: '열람 권한 없음',
    notFound: '이 건을 찾을 수 없습니다. 목록을 새로 고쳐 주세요.',
    noAssignees: '담당 미정',
    roHead: '읽기 전용', roText: '과제 체크와 파일 올리기는 담당자만 합니다',
    laterHead: '담당자 지정 전', laterText: '지정이 끝나면 파일 올리기·제안서 작성·제출서류를 시작합니다',
    moreTitle: '다른 알림', moreBtn: function (n) { return '다른 알림 ' + n + '건'; },
    tasksLater: '개설 신청이 승인되면 준비 과제가 열립니다.',
    manualHint: '다 마쳤으면 [완료로 표시]를 누르세요. 작성 화면은 준비 중입니다.',
    notDone: '아직 완료되지 않았습니다.',
    autoRule: '자동으로 판정됩니다.',
    autoDone: '완료 · 자동 확인',
    naT4: '해당 없음 — RFP가 등록되지 않은 기관입니다.',
    na: '해당 없음',
    openOnlySales: '개설 신청은 영업팀·영업팀장이 합니다.',
    startOnlyOwner: '담당자 지정은 제안을 확정한 사람이나 그 팀 영업팀장이 합니다.',
    tasksLaterStart: '담당자를 지정하면 준비 과제가 열립니다.',
    startModalNote: '담당자를 정하면 결재 없이 바로 사전준비가 시작되고, 영업팀장(팀장이 직접 시작하면 영업부장)에게 알림이 갑니다.',
    okPrepStart: function (res) {
      const n = res && res.notified_count != null && isFinite(Number(res.notified_count)) ? Number(res.notified_count) : -1;
      return '사전준비를 시작했습니다. ' + (n >= 0 ? '알림 ' + n + '건을 보냈습니다.' : '알림을 보냈습니다.') +
        (res && res.can_view === false ? ' 담당자가 아니어서 이 건의 상세는 볼 수 없습니다.' : '');
    },
    errNotGoal: '목표 기관만 사전준비를 시작할 수 있습니다. 이 기관이 목표 대상인지 확인하세요.',
    errNotify: '알림을 받을 영업팀장을 찾지 못했습니다. 결재선(팀장) 지정을 확인하세요.',
    errStartOwner: '담당자 지정은 제안을 확정한 사람이나 그 팀 영업팀장만 할 수 있습니다.',
    openPending: '개설 신청이 승인을 기다리고 있습니다.',
    planPending: '영업부장 사전준비 승인을 기다리고 있습니다. 회수는 [결재함 › 내가 올린 요청]에서 합니다.',
    planOnlyAssignee: '사전준비 승인 요청은 담당자가 합니다.',
    planCannot: '지금은 사전준비 승인을 요청할 수 없습니다.',
    abortNoPlan: '사전준비 승인 요청 중에는 중단할 수 없습니다.',
    toTasks: '작업함 열기',
    planConfirm: '영업부장에게 사전준비 승인을 요청합니다. 요청 중에는 중단할 수 없습니다.',
    uncheckConfirm: '사전준비 승인 요청 뒤입니다. 완료를 취소하면 사전준비 승인·작성 시작이 막힙니다.',
    closeAsk: '적은 내용이 사라집니다. 닫을까요?',
    startBlocked: {
      NOT_GOAL_TARGET: '올해 목표 기관이 아니어서 사전준비를 시작할 수 없습니다. 목표/관심 기관 설정에서 목표 기관으로 지정한 뒤 시작하세요.',
      GOAL_CHANGE_PENDING: '목표 기관 변경 결재가 진행 중이라 사전준비를 시작할 수 없습니다. 결재가 끝난 뒤 시작하세요.',
    },
    fileHint: 'HWPX·PDF·xlsx·docx, 한 파일 30MB 이하',
    ptFileHint: 'PPTX·PDF·DOCX, 한 파일 30MB 이하, 여러 파일 가능. 올리지 않아도 이 단계는 끝납니다.',   // 제안발표(PT) 발표 자료(12-11) — 선택
    fileEmpty: '아직 올린 파일이 없습니다. 수익성 분석표를 올리고 확정본으로 지정하면 이 과제가 완료됩니다.',
    uploading: '올리는 중…',
    okChangeReq: function (res) {
      const n = Number(res && res.notified_count) || 0;
      if (res && res.mode === 'APPROVAL') return '담당자 변경을 요청했습니다. 팀장 결재 뒤에 반영됩니다.' + (n ? ' 쪽지함으로 ' + n + '명에게 알렸습니다.' : '');   // 결재 대기 — 아직 바뀌지 않았다
      return '담당자를 바꿨습니다.' + (n ? ' 쪽지함으로 ' + n + '명에게 알렸습니다.' : '');   // DIRECT(관심 건)·AUTO(시연 skip) — 바로 반영
    },
    changeNoteApproval: '담당자를 더하거나 뺍니다(여러 명 가능, 1~10명). 이 건은 다른 팀 담당자가 있거나 팀을 정할 수 없어 팀장 결재 뒤 반영되고, 결재 결과는 쪽지함으로 알립니다.',
    changeNote: '담당자를 더하거나 뺍니다(여러 명 가능, 1~10명). 바꾸면 바로 반영되고, 새 담당자·빠진 담당자·남은 담당자·영업팀장에게 쪽지함으로 알립니다.',
    changeWhySame: '바뀐 담당자가 없습니다.',
    // 관심(♥) 건(사용자 12-11): ♥를 켠 사람이 늘 담당, 혼자 준비한다
    startModalNoteWatch: '관심 기관 건은 ♥를 켠 사람이 혼자 준비합니다. [사전준비 시작]을 누르면 결재 없이 바로 시작되고, 바로 쓸 수 있습니다.',
    lockedWho: '담당: 본인 (♥를 켠 사람)',
    lockedWhoNote: '다른 담당자는 목표 기관으로 옮긴 뒤에 지정할 수 있습니다.',
    okPrepStartSolo: '사전준비를 시작했습니다. 지금부터 바로 쓸 수 있습니다.',
    changeNoteWatch: '관심 기관 건은 ♥를 켠 사람이 혼자 준비합니다. 다른 담당자는 더할 수 없고, 빼기만 할 수 있습니다. ♥를 켠 사람은 담당에서 뺄 수 없습니다. 바꾸면 바로 반영되고 쪽지함으로 알립니다.',
    lockedOwnerTag: '♥를 켠 사람 · 뺄 수 없음',
    lockedNoOwner: '♥를 켠 사람이 지금 담당에 없습니다. 그 사람이 [내가 다시 맡기]로 돌아올 수 있습니다.',
    rejoin: '내가 다시 맡기',
    rejoinReason: '관심 건 주인 담당 복귀',
    okRejoin: '다시 담당을 맡았습니다. 바로 쓸 수 있습니다.',
    errWatchSolo: '관심 기관 건은 ♥를 켠 사람 혼자 준비합니다. 다른 담당자는 목표 기관으로 옮긴 뒤 지정할 수 있습니다.',
    errWatchOwner: '관심 기관 건은 ♥를 켠 사람이 늘 담당입니다. 이 사람은 담당에서 뺄 수 없습니다.',
    okSched: '이사회 일정을 등록했습니다.',
    okResult: '이사회 결과를 등록했습니다.',
    errDate: '날짜를 고르세요.',
    errResult: '등록하지 못했습니다. 잠시 뒤 다시 하세요.',
    errAgenda: '안건 번호는 30자 이내 한 줄로 적어 주세요.',
    errAgendaNot: '안건 번호는 가결·부결을 등록할 때만 적을 수 있습니다.',
    piiOk: '이상 없음',
    piiTitle: '올린 파일에 주민등록번호·카드번호 같은 개인정보가 들어 있는지 서버가 자동으로 살핀 결과입니다.',
    uploadWait: '검사하는 데 시간이 걸릴 수 있습니다.',
    uncheckedWhy: '글자를 읽을 수 없는 파일(스캔 PDF 등)이라 개인정보 검사를 하지 못했습니다.',
    network: '서버에 연결하지 못해 처리되지 않았습니다. 잠시 뒤 다시 시도하세요.',
    noWrite: '이 작업을 할 권한이 없습니다.',
    generic: '처리하지 못했습니다. 화면을 새로 고친 뒤 다시 하세요.',
    pii: '의견(사유)에 개인정보로 보이는 내용이 있습니다. 그 부분을 지우고 다시 올리세요.',
    // 성공 문구(행위 이름과 결과 이름을 맞춘다)
    okConfirm: function (name) { return name + prep.josa(name, '을', '를') + ' 제안 확정했습니다. 담당자를 정하면 사전준비가 시작됩니다.'; },
    okRevived: '확정을 취소했던 건을 다시 확정했습니다.',
    okOpen: '개설 신청을 올렸습니다. 승인되면 지명한 담당자에게 준비 과제가 열립니다.',
    okCheck: function (n) { return '\'' + n + '\'를 완료로 표시했습니다.'; },
    okUncheck: function (n) { return '\'' + n + '\'의 완료를 취소했습니다.'; },
    okPlan: '영업부장에게 사전준비 승인을 요청했습니다.',
    okUnconfirm: '제안 확정을 취소했습니다.',
    okAbort: '사전준비를 중단했습니다. 담당 배정이 풀렸습니다.',   // stop_kind 없는 옛 응답. 종류별은 prep.okAbortText
    okAbortKind: { PREP_STOP: '제안 준비를 중단했습니다.', SUBMIT_END: '제안을 종료했습니다.', WON_UNSIGNED: '협약 무산으로 처리했습니다.', LOST_END: '탈락 건을 종료했습니다.' },
    okWithdraw: '개설 신청을 회수했습니다. 담당자를 다시 지명해 [개설 신청]을 올릴 수 있습니다.',
    okUpload: function (f) { return '\'' + f + '\'을 올렸습니다.'; },
    okSetConfirmed: function (f) { return '\'' + f + '\' 파일을 수익성 분석표 확정본으로 지정했습니다.'; },
    okClearConfirmed: function (f) { return '\'' + f + '\'의 확정본 지정을 해제했습니다.'; },
    okVoid: function (f) { return '\'' + f + '\' 파일을 삭제했습니다.'; },
    // 함께 작성(판 이력, 12-22) — 4단계 T3·5단계 FIN_DOC·6단계 BIZ_DOC·7단계 BOARD_ADD
    revNew: '고친 파일 올리기',
    revHist: '이전 파일 보기',
    revHistTitle: function (name) { return '지금까지 올린 파일 — ' + name; },
    revHistLoading: '올린 파일 목록을 불러오는 중…',
    revHistErr: '올린 파일 목록을 불러오지 못했습니다. 닫고 다시 여세요.',
    revHistEmpty: '아직 올린 파일이 없습니다.',
    revStaleTitle: '다른 분이 먼저 고친 파일을 올렸습니다',
    revStaleGo: '내 파일 올리기',
    revStaleAsk: function (name, latest) {
      const who = name || '다른 담당자';
      return who + '님이 고친 파일을 먼저 올렸습니다. 그래도 내 파일을 올릴까요? ' + who + '님 파일은 [이전 파일 보기]에 남습니다. 두 사람이 고친 내용을 모두 살리려면 Word [검토→비교→결합]으로 합친 파일을 올리세요.';
    },
    // 웹에서 함께 고치기(OnlyOffice, 12-22)
    coeditEdit: '웹에서 함께 고치기',
    coeditView: '웹에서 보기',
    coeditClose: '닫기',
    coeditTitle: function (name, mode) { return (mode === 'edit' ? '웹에서 함께 고치기' : '웹에서 보기') + ': ' + name; },
    coeditNote: '여럿이 함께 고칠 수 있습니다. 모두 닫고 10초쯤 지나면 고친 파일이 목록에 올라옵니다.',
    coeditViewNote: '보기만 할 수 있습니다. 고치려면 닫고 [고친 파일 올리기]를 쓰세요.',
    coeditSaving: '편집기를 닫았습니다. 같이 연 사람이 모두 닫고 10초쯤 지나면 고친 파일이 목록에 보입니다.',
    errCoeditOff: '지금은 웹에서 고칠 수 없습니다. [고친 파일 올리기]를 쓰세요.',
    errCoeditLoad: '편집기를 열지 못했습니다. 잠시 뒤 다시 누르거나 [고친 파일 올리기]를 쓰세요.',
    okRev: function (f, no) { return '\'' + f + '\' 파일을 올렸습니다' + (Number(no) > 1 ? '(' + (Number(no) - 1) + '번 고침)' : '') + '. 이전 파일은 [이전 파일 보기]에 있습니다.'; },
    okSetDocConfirmed: function (f) { return '\'' + f + '\' 파일을 확정본으로 지정했습니다.'; },
    errRevInUse: '확정본으로 지정한 파일에는 고친 파일을 올릴 수 없습니다. 먼저 [확정본 해제]를 하세요.',
    errRevOff: '지금은 고친 파일을 올릴 수 없습니다.',
    errRevNotEligible:'이 파일에는 고친 파일을 올릴 수 없습니다. 목록을 다시 불러왔습니다.',
    errRevStale: '그사이 다른 분이 고친 파일을 또 올렸습니다. 목록을 다시 불러왔으니 확인한 뒤 다시 올리세요.',
    warnTail: ' 필요 없는 정보면 그 부분을 지운 파일을 다시 올리고, 이 파일은 삭제하세요.',
    // 입찰 없음 알림(NEXT 98-1, design 11-19 6장). 날짜·기록자는 서버 값만, 새 부서 이름은 '영업부서'
    nbFact: '이 기관의 이번 회차 입찰 공고 상태는 \'입찰 없음(연장·지정)\'입니다',
    nbBanner: '이 기관은 이번 회차 입찰 공고가 \'입찰 없음(연장·지정)\'으로 기록되어 있습니다',
    nbWarn: '주의: ',
    nbTitle: function (name) { return '입찰 없음으로 기록된 기관' + (name ? ' — ' + name : ''); },   // 기관명이 비면 ' — 기관명' 부분을 뺀다
    nbAskWriting: '제안서를 계속 작성하시겠습니까?',
    nbAskPrep: '이 기관의 제안 준비를 계속하시겠습니까?',
    nbBtnNotice: '공고 상태 보기',
    nbBtnUnconfirm: '제안 확정 취소…',   // tidy_action UNCONFIRM(확정 단계) — 이름은 서버 tidy_action을 따른다(design 6-6)
    nbBtnAbort: '제안 준비 중단…',           // tidy_action CANCEL(개설 뒤)
    nbBtnContinue: '계속 작성',
    nbLineNotice: '공고 상태 보기: 입찰 공고 현황에서 이 기관의 기록을 엽니다. 닫힌 회차라 읽기만 됩니다.',
    nbLineNoNotice: '공고 기록이 틀렸다면 입찰 공고 현황 기록 담당에게 알려 주세요.',
    nbLineUnconfirm: '제안 확정 취소: 입찰 없음이 맞으면 제안 확정을 취소합니다. 사유를 적는 창이 열립니다.',
    nbLineCancel: '제안 중단: 입찰 없음이 맞으면 이 건을 중단(미참여)합니다. 사유를 적는 창이 열리고, 중단하면 되돌릴 수 없습니다.',
    nbLineOpenPending: '개설 신청이 승인을 기다리는 중이라 지금은 제안 확정을 취소할 수 없습니다. 신청을 회수하거나 반려된 뒤 취소하세요.',
    nbLinePlanPending: '사전준비 승인 요청 중에는 제안을 중단할 수 없습니다. 요청이 회수되거나 반려된 뒤 중단하세요.',
    nbWho: function (stateCd) { return stateCd === 'CONFIRMED' || stateCd === 'OPEN_PENDING' ? '확정한 사람이나 영업부서 팀장' : '영업부서 팀장'; },
    nbLineNoAuth: function (who) {
      return '이 건의 확정 취소·중단은 ' + who + prep.josa(who, '이', '가') + ' 합니다. 입찰 없음이 맞으면 ' + who + '에게 알려 주세요.';
    },
    nbLineContinue: '계속 작성: 다음 회차를 준비하는 중이면 누르세요. 누른 기록이 남고, 공고 기록이 바뀌기 전까지 다시 묻지 않습니다.',
    nbNoticeFail: '입찰 공고 현황을 열 수 없습니다. 왼쪽 메뉴의 [입찰 공고 현황]에서 여세요.',
    nbAckFail: '기록을 남기지 못했습니다. 다시 누르세요.',
    nbChanged: '공고 기록이 바뀌었습니다. 최신 내용으로 다시 확인합니다.',
    nbGone: '이 건은 지금 \'입찰 없음\' 알림 대상이 아닙니다. 최신 상태를 불러왔습니다.',
  };
  prep.T = T;

  // 오류 코드 → 문구·후속 동작(§5-1). after: keep(그 자리에 보임) · reload(상세 다시) · closeReload(모달 닫고 다시) · reason(사유 칸) · none
  const ERR_BY_CODE = {
    PREP_ALREADY_ACTIVE: { text: '이 기관은 이미 제안 확정되어 사전준비가 진행 중입니다. [제안 준비 시작]으로 진행 상황을 보세요.', after: 'keep' },
    PREP_ABORTED: { text: '사전준비를 중단한 건은 다시 확정할 수 없습니다. 지도에서 기관을 골라 새로 확정하세요.', after: 'keep' },
    ASSIGNED_ALREADY: { text: '이 입찰 건은 예전 방식으로 담당자가 배정되어 있어 제안 확정으로 진행할 수 없습니다. [제안팀 구성·배정]에서 담당자를 확인하세요.', after: 'keep' },
    PLAN_PENDING: { text: '사전준비 승인 요청이 진행 중이라 중단할 수 없습니다. 요청이 회수되거나 반려된 뒤 중단하세요.', after: 'closeReload' },
    STATE_CHANGED: { text: '그사이 다른 사람이 이 건의 상태를 바꿨습니다. 최신 상태를 다시 불러왔으니 확인한 뒤 다시 하세요.', after: 'closeReload' },
    // 중단 단추 종류(12-13) — 409 둘은 상세를 다시 불러온다, 400 은 창에 남아 종류를 다시 고르게 한다
    STOP_KIND_CHANGED: { text: '그사이 이 건의 진행 상황이 바뀌어 중단 종류가 달라졌습니다. 최신 상태를 다시 불러왔으니 확인한 뒤 다시 하세요.', after: 'closeReload' },
    CASE_CONTRACTED: { text: '협약까지 끝난 건은 중단하지 않습니다. 최신 상태를 다시 불러왔습니다.', after: 'closeReload' },
    BAD_END_REASON: { text: '종료 종류를 다시 고르세요.', after: 'keep' },
    NOT_MANUAL: { text: '자동으로 완료되는 과제라 직접 체크할 수 없습니다.', after: 'reload' },
    TASK_NOT_AVAILABLE: { text: '지금은 이 과제를 체크할 수 없습니다. 선행 과제나 상태가 바뀌었을 수 있어 다시 불러왔습니다.', after: 'reload' },
    SUMMARY_NOT_CONFIRMED: { text: '요약을 확정해야 완료로 표시할 수 있습니다. [수정하기]를 눌러 [확정…]으로 요약을 확정하세요.', after: 'reload' },
    NOMINEE_CHANGED: { text: '지명한 담당자 중 상태가 바뀐 사람이 있어 승인할 수 없습니다. 반려하거나, 신청자가 회수한 뒤 다시 신청해야 합니다.', after: 'reload' },
    APPROVER_NOT_RESOLVED: { text: '결재자를 정할 수 없어 신청하지 못했습니다. 시스템 관리자에게 상위 결재자 지정을 요청하세요.', after: 'keep' },
    UNSUPPORTED_FORMAT: { text: '올릴 수 있는 형식은 HWPX·PDF·xlsx·docx입니다. HWP·구형 오피스 파일은 그 형식으로 다시 저장해 올리세요.', after: 'keep' },
    FORMAT_MISMATCH: { text: '파일 내용이 확장자와 맞지 않습니다. 원래 프로그램에서 열어 HWPX·PDF·xlsx·docx로 다시 저장해 올리세요.', after: 'keep' },
    ACTIVE_CONTENT: { text: '매크로·스크립트가 들어 있는 파일은 올릴 수 없습니다. 매크로를 뺀 xlsx·docx나 일반 PDF로 저장해 올리세요.', after: 'keep' },
    ATTACH_IN_USE: { text: '확정본으로 지정한 파일은 삭제할 수 없습니다. 먼저 [확정본 해제]를 하세요.', after: 'keep' },
    ATTACH_NOT_ELIGIBLE: { text: '이 파일은 확정본으로 지정할 수 없습니다(삭제됐거나 다른 과제의 파일). 목록을 다시 불러왔습니다.', after: 'reload' },
    FILE_MISSING: { text: '파일이 서버에 없습니다. 시스템 관리자에게 알리세요.', after: 'keep' },
    // 제안 확정 창·현황 표 저장 오류(서버 PrepService.confirm·PrepBoardService.save). 서버 문구가 있으면 errorInfo가 그것을 먼저 쓴다
    REOPEN_BLOCKED: { text: '같은 목표 건에 진행 중인 새 제안 건이 있어 결과를 되돌릴 수 없습니다. 그 건을 먼저 정리하세요.', after: 'keep' },
    BAD_TARGET_NO: { text: '목표 번호가 올바르지 않습니다. 목표 번호를 확인하고 다시 하세요.', after: 'keep' },
    ITEM_INVALID: { text: '목표 번호가 올바르지 않습니다. 목표 번호를 확인하고 다시 하세요.', after: 'keep' },
    STAGE_NON_TARGET: { text: '비대상인 단계라 저장하지 않았습니다. 대상으로 바꾼 뒤 다시 하세요.', after: 'reload' },   // 위원회 파일 올리기 409
  };
  // 서버가 업무 문구(detail.message)를 함께 내는 코드 — 있으면 그 문구, 없으면 위 기본 문구
  const SERVER_TEXT_CODES = ['REOPEN_BLOCKED', 'BAD_TARGET_NO', 'ITEM_INVALID'];
  prep.SERVER_TEXT_CODES = SERVER_TEXT_CODES;
  prep.ERR_BY_CODE = ERR_BY_CODE;

  // 창을 닫을 때 '적은 내용'이 있는가 — 의견을 적었거나, 고른 담당자가 열 때의 기본값과 다를 때만(qa 11-27 P3-1).
  prep.modalTouched = function (m) {
    const x = m || {};
    if (str(x.reason).trim() || x.endReason) return true;
    const sel = Array.isArray(x.sel) ? x.sel : [];
    if (x.change) { const d = prep.assigneeDiff(x.cur, sel); return d.add.length + d.remove.length > 0; }
    const init = Array.isArray(x.selInit) ? x.selInit : [];
    return sel.length !== init.length || sel.some(function (e) { return init.indexOf(e) < 0; });
  };

  // 시작을 막은 이유 안내 문구(서버 viewer.start_blocked_reason). 모르는 값·없음이면 ''.
  prep.startBlockedText = function (viewer) {
    const vw = viewer || {};
    return vw.start_blocked_reason ? (T.startBlocked[vw.start_blocked_reason] || '') : '';
  };

  // 결재 없는 시작 흐름인가 — 서버가 can_start_prep를 주고 개설 신청 스위치가 꺼져 있을 때만(옛 흐름이면 false).
  prep.isNewStartFlow = function (viewer) {
    const vw = viewer || {};
    return !vw.can_request_open && vw.can_start_prep !== undefined;
  };

  function esc(s) { return logic.esc(s == null ? '' : s); }
  function str(v) { return v == null ? '' : String(v); }
  function has(o, k) { return Object.prototype.hasOwnProperty.call(o, k); }

  // 조사 '을/를' — 끝 글자 받침으로 고른다. 한글이 아니면 '을(를)'로 쓰지 않고 첫째 값.
  prep.josa = function (name, withBatchim, without) {
    const s = str(name).trim();
    if (!s) return withBatchim;
    const code = s.charCodeAt(s.length - 1);
    if (code < 0xAC00 || code > 0xD7A3) return withBatchim;
    return (code - 0xAC00) % 28 !== 0 ? withBatchim : without;
  };

  // ISO 시각 → 'MM-DD HH:mm'(한국 시각). 읽을 수 없으면 ''.
  prep.stamp = function (iso) {
    if (!iso || isNaN(Date.parse(String(iso)))) return '';
    return tm.kst(iso).slice(5, 16);
  };

  prep.formatSize = function (n) {
    const b = Number(n);
    if (!isFinite(b) || b < 0) return '';
    if (b < 1024) return b + 'B';
    if (b < 1024 * 1024) return Math.round(b / 1024) + 'KB';
    return (b / (1024 * 1024)).toFixed(1) + 'MB';
  };

  // ── 열람 자격·게이트 ─────────────────────────────────────────────
  prep.canView = function (role) { return prep.VIEW_ROLES.indexOf(str(role).trim()) >= 0; };
  prep.gateOf = function (ctx) {
    const c = ctx || {};
    if (!c.serverMode) return { kind: 'file', text: T.file };
    if (!c.emp) return { kind: 'login', text: T.login };
    if (c.direct !== true && !prep.canView(c.role) && prep.IT_ROLES.indexOf(str(c.role).trim()) < 0) return { kind: 'forbidden', text: T.forbidden(c.roleLabel) };
    return null;
  };

  // ── 상태 배지·꼬리표 ─────────────────────────────────────────────
  const DEFAULT_NAMES = { CONFIRMED: '확정됨', OPEN_PENDING: '개설 대기', IN_PROGRESS: '사전준비 중', APPROVAL_PENDING: '사전준비 승인 중',
                          WRITABLE: '작성 가능', WRITING: '작성 중', CANCELLED: '확정 취소' };
  const BADGE_CLS = { CONFIRMED: 'pp-neutral', OPEN_PENDING: 'gap', IN_PROGRESS: 'pp-neutral', APPROVAL_PENDING: 'gap',
                      WRITABLE: 'ok', WRITING: 'ok', CANCELLED: 'pp-cancel' };
  prep.stateBadge = function (cd, name) {
    const n = str(name).trim();
    const text = n || DEFAULT_NAMES[cd] || '';
    return { cls: has(BADGE_CLS, cd) ? BADGE_CLS[cd] : 'pp-neutral', text: text };
  };
  // 상세 머리·끝난 건 띠의 상태 이름표 — 서버 case_status 가 UNSIGNED(선정 뒤 중단)이면 '협약 무산'(12-13). 없으면 예전 그대로.
  prep.caseBadge = function (v) {
    const x = v || {};
    if (x.case_status === 'UNSIGNED') return { cls: 'pp-cancel', text: '협약 무산' };
    // 서버 stage_name(12-14): 협약까지 간 건만 '제안서 제출'·'협약 예정'·'협약 완료', 그 밖엔 null. 완료만 ok, 나머지는 pp-neutral.
    const sn = typeof x.stage_name === 'string' ? x.stage_name.trim() : '';
    if (sn) return { cls: sn === '협약 완료' ? 'ok' : 'pp-neutral', text: sn };
    return prep.stateBadge(x.state_cd, x.state_name);
  };
  prep.boardTag = function (result) {
    if (result === 'REJECTED') return { cls: 'none', text: '이사회 부결' };
    if (result === 'PASSED') return { cls: 'ok', text: '이사회 가결' };
    if (result === 'SCHEDULED') return { cls: 'pp-neutral', text: '의결 예정' };
    return null;
  };
  function badgeHtml(b) { return '<span class="wf-badge ' + b.cls + '">' + esc(b.text) + '</span>'; }
  // 협약 완료 표시(사용자 12-08) — 서버 PrepStage5 와 같은 판정을 현황 줄(m.row.cells)에 적용한다. 표시만: 상태값·권한·단추는 그대로.
  // 3구간(협약 및 사후 관리)이 가려진 사람에게는 알리지 않는다.
  prep.contractDone = function (m) {
    const x = m || {};
    if (x.access && x.access.sections && x.access.sections.after === 'NONE') return false;
    const cells = (x.row && x.row.cells) || {};
    const mark = function (cd) { return cells[cd] ? cells[cd].mark_cd : ''; };
    if (mark('RESULT') === 'LOST') return false;
    return mark('CEREMONY') === 'DONE' || (mark('CEREMONY') === 'NA' && mark('AGREE_LEGAL') === 'DONE');
  };

  // ── 목록 ─────────────────────────────────────────────────────────
  prep.listRowModel = function (row) {
    const r = row || {};
    const names = (Array.isArray(r.assignee_names) ? r.assignee_names : []).filter(Boolean);
    const pr = r.progress || {};
    return {
      id: str(r.bid_case_id), institutionId: str(r.institution_id), name: str(r.institution_name), stateCd: str(r.state_cd),
      badge: prep.caseBadge(r),
      done: Number(pr.done) || 0, total: Number(pr.total) || 0,
      assigneeText: names.length ? '담당 ' + names[0] + (names.length > 1 ? ' 외 ' + (names.length - 1) + '명' : '') : T.noAssignees,
      closed: r.state_cd === 'CANCELLED',
      canView: r.can_view !== false,          // 서버가 can_view를 주면 그 값, 없으면 열 수 있다고 본다
    };
  };

  // 정렬(임시, 정책은 기획 이관): 진행 단계가 앞인 건 → 기관명 가나다.
  prep.listRows = function (list) {
    const rows = (Array.isArray(list) ? list : []).map(prep.listRowModel);
    rows.sort(function (a, b) {
      const x = prep.STATE_ORDER.indexOf(a.stateCd), y = prep.STATE_ORDER.indexOf(b.stateCd);
      if (x !== y) return x - y;
      return a.name.localeCompare(b.name, 'ko');
    });
    return rows;
  };
  prep.tabCounts = function (rows) {
    const n = { active: 0, closed: 0 };
    (rows || []).forEach(function (r) { if (r.closed) n.closed += 1; else n.active += 1; });
    return n;
  };
  prep.filterRows = function (rows, tab, query) {
    const q = str(query).trim().toLowerCase();
    return (rows || []).filter(function (r) {
      return (tab === 'closed' ? r.closed : !r.closed) && (!q || r.name.toLowerCase().indexOf(q) >= 0);
    });
  };
  prep.emptyText = function (tab, query) {
    const q = str(query).trim();
    if (q) return T.emptyQuery(q);
    return tab === 'closed' ? T.emptyClosed : T.emptyActive;
  };
  prep.countText = function (n) { return n + '건'; };

  function pipsHtml(done, total) {
    const n = Math.min(Math.max(total, 0), 12);
    let h = '<span class="pp-pips" aria-hidden="true">';
    for (let i = 0; i < n; i += 1) h += '<span class="pp-pip' + (i < done ? ' on' : '') + '"></span>';
    return h + '</span>';
  }
  prep.pipsHtml = pipsHtml;

  prep.itemsHtml = function (rows, selectedId) {
    return '<ul class="tm-ul">' + rows.map(function (r) {
      const sub = r.canView ? r.assigneeText : T.noViewShort;
      return '<li><button type="button" class="tm-item' + (r.canView ? '' : ' pp-noview') + '" data-id="' + esc(r.id) + '"' +
        (r.canView ? '' : ' aria-disabled="true"') + (r.id === selectedId ? ' aria-current="true"' : '') + '>' +
        '<span class="tm-item-head"><b>' + esc(r.name) + '</b>' + badgeHtml(r.badge) + '</span>' +
        '<span class="tm-item-sub"><span>' + pipsHtml(r.done, r.total) + ' <span class="tm-mono">' + r.done + '/' + r.total + '</span>' +
        ' · ' + esc(sub) + '</span></span></button></li>';
    }).join('') + '</ul>';
  };

  // ── 지도 팝오버·현황판 공용: 어떤 버튼을 보일까 ───────────────────────
  // rec: 지도 레코드(institutionId), ctx: { serverMode, account, master, role }, actives: GET /preps 목록(실패면 null).
  // → { kind: 'none'|'confirm'|'open', bid }
  prep.popoverEligible = function (rec, ctx) {
    const c = ctx || {};
    if (!c.serverMode || !c.account || c.master) return false;
    if (!rec || !rec.institutionId) return false;
    return prep.canView(c.role);
  };
  prep.activeFor = function (rec, actives) {
    if (!rec || !rec.institutionId || !Array.isArray(actives)) return null;
    const hit = actives.filter(function (a) {
      return a && String(a.institution_id) === String(rec.institutionId) && a.state_cd !== 'CANCELLED';
    });
    return hit[0] || null;
  };
  prep.popoverAction = function (rec, ctx, actives) {
    const none = { kind: 'none', bid: '' };
    if (!prep.popoverEligible(rec, ctx)) return none;
    const act = prep.activeFor(rec, actives);
    if (act) return { kind: 'open', bid: str(act.bid_case_id) };           // 영업팀·영업팀장·영업부장 모두
    if (prep.CONFIRM_ROLES.indexOf(str(ctx.role).trim()) >= 0) return { kind: 'confirm', bid: '' };   // 조회 실패(null)도 여기 — 서버가 PREP_ALREADY_ACTIVE로 바로잡는다
    return none;
  };
  // 확인 줄(팝오버·현황판 공용). 첫 포커스는 [확정하기]가 아니라 호출 쪽이 정한다.
  prep.popConfirmHtml = function (name) {
    return '<div class="pop-confirm" role="group" aria-label="제안 확정 확인">' +
      '<div>' + esc(name) + esc(prep.josa(name, '을', '를')) + ' 제안 대상으로 확정합니다. 확정하면 [영업추진 준비 › 대시보드]에 이 기관의 준비 건이 생깁니다. ' +
      '담당자 지정 전까지 확정한 사람·영업팀장이 취소할 수 있습니다.</div>' +
      '<div class="tm-actions"><button type="button" data-pp-pop="cancel">취소</button>' +
      '<button type="button" class="pp-next-btn" data-pp-pop="go">확정하기</button></div>' +
      '<div class="ap-err" id="pop-prep-err" role="alert"></div></div>';
  };

  // ── 상세: 단계 막대 ───────────────────────────────────────────────
  const STEP_DEFS = [{ n: 1, label: '제안 확정', sub: '' }, { n: 2, label: '개설 승인', sub: '영업팀장' }, { n: 3, label: '사전준비', sub: '' },
                     { n: 4, label: '제안서 작성', sub: '' }];   // 12-13: '사전준비 승인' 칸 삭제(NEXT 178)
  const STEP_SR = { done: '완료', current: '현재 단계', gate: '승인 대기', todo: '' };
  const DONE_COUNT = { CONFIRMED: 1, OPEN_PENDING: 1, IN_PROGRESS: 2, APPROVAL_PENDING: 2, WRITABLE: 3, WRITING: 4 };

  // 가장 나중의 이력(이벤트 코드 목록 중). logged_at이 같으면 뒤에 있는 것.
  prep.lastEvent = function (history, codes) {
    let best = null;
    (history || []).forEach(function (h) {
      if (!h || codes.indexOf(h.event_cd) < 0) return;
      if (!best || str(h.logged_at) >= str(best.logged_at)) best = h;
    });
    return best;
  };

  prep.stepModel = function (view, history) {
    const v = view || {};
    const pr = v.progress || {};
    const cnt = pr.total != null ? (Number(pr.done) || 0) + '/' + (Number(pr.total) || 0) : '';
    let st = ['todo', 'todo', 'todo', 'todo'];
    const gate = {}, count = {}, note = {};
    switch (v.state_cd) {
      case 'CONFIRMED': st = ['done', 'current', 'todo', 'todo']; break;
      case 'OPEN_PENDING': st = ['done', 'gate', 'todo', 'todo']; gate[1] = '승인 대기'; break;
      case 'IN_PROGRESS': st = ['done', 'done', 'current', 'todo']; count[2] = cnt; break;
      case 'APPROVAL_PENDING': st = ['done', 'done', 'gate', 'todo']; gate[2] = '승인 대기'; break;   // 옛 대기 요청이 남은 건
      case 'WRITABLE': st = ['done', 'done', 'done', 'current']; break;
      case 'WRITING': st = ['done', 'done', 'done', 'done']; note[3] = '작성 중'; break;
      case 'CANCELLED': {
        const ev = prep.lastEvent(history, ['UNCONFIRM', 'CANCEL']);
        const k = ev && has(DONE_COUNT, ev.from_state) ? DONE_COUNT[ev.from_state] : 1;
        st = st.map(function (s, i) { return i < k ? 'done' : 'todo'; });
        break;
      }
      default: break;
    }
    return STEP_DEFS.map(function (d, i) {
      return { n: d.n, label: d.label, sub: d.sub, status: st[i], gate: gate[i] || '', count: count[i] || '', note: note[i] || '', sr: STEP_SR[st[i]] };
    });
  };

  prep.stepsHtml = function (steps) {
    return '<ol class="wf-stepper pp-steps" aria-label="진행 단계">' + steps.map(function (s) {
      const cls = s.status === 'todo' ? '' : ' ' + s.status;
      return '<li class="wf-step' + cls + '"' + (s.status === 'current' ? ' aria-current="step"' : '') + '>' +
        (s.status === 'done' ? '<span class="pp-ck" aria-hidden="true">✓</span>' : '') + '<b>' + s.n + '</b>' + esc(s.label) +
        (s.sub ? ' <small>· ' + esc(s.sub) + '</small>' : '') +
        (s.gate ? ' <em class="wf-gate">' + esc(s.gate) + '</em>' : '') +
        (s.count ? ' <em class="wf-cnt">' + esc(s.count) + '</em>' : '') +
        (s.note ? ' <small>' + esc(s.note) + '</small>' : '') +
        (s.sr ? '<span class="sr-only"> ' + esc(s.sr) + '</span>' : '') + '</li>';
    }).join('') + '</ol>';
  };

  // ── 상세: 과제 ────────────────────────────────────────────────────
  const KIND_TEXT = { REQUIRED: '필수', CONDITIONAL: '조건부', OPTIONAL: '선택' };
  const STATE_WORD = { DONE: '완료', TODO: '할 일', LOCKED: '잠김', NOT_APPLICABLE: '해당 없음', PREPARING: '준비중' };
  const FACT_RULES = { T3: '수익성 분석표를 올리고 확정본으로 지정하면 완료됩니다.', T5: '이사회 자료가 확정되면 완료됩니다(부결이어도 완료).' };   // 서버 done_rule이 오면 그것을 먼저 쓴다

  function tasksByCd(tasks) {
    const m = {};
    (tasks || []).forEach(function (t) { if (t) m[t.task_cd] = t; });
    return m;
  }
  prep.tasksByCd = tasksByCd;

  // → { cd, no, name, state, stateWord, kindText, glyph, counts, sub, act, preparing, cls }
  prep.taskModel = function (task, byCd, viewer, index) {
    const t = task || {};
    const v = viewer || {};
    const map = byCd || {};
    const state = str(t.state);
    const fact = t.judge_cd === 'FACT';
    const kind = KIND_TEXT[t.kind_cd] || '';
    const m = {
      cd: str(t.task_cd), no: (index || 0) + 1, name: str(t.name), state: state, stateWord: STATE_WORD[state] || '',
      kindText: kind + (fact ? (kind ? ' · ' : '') + '자동 완료' : ''),
      glyph: '', counts: state !== 'PREPARING' && state !== 'NOT_APPLICABLE', sub: '', act: '',
      preparing: state === 'PREPARING', cls: '',
    };
    switch (state) {
      case 'DONE': {
        m.glyph = 'done'; m.cls = 'done';
        const who = t.done_by && t.done_by.name;
        const when = prep.stamp(t.done_at);
        m.sub = who ? '완료 · ' + who + (when ? ' ' + when : '') : T.autoDone;
        if (t.can_uncheck) m.act = 'uncheck';
        break;
      }
      case 'LOCKED': {
        m.glyph = 'lock'; m.cls = 'locked';
        const pre = t.locked_by && map[t.locked_by] ? map[t.locked_by].name : '선행 과제';
        m.sub = '\'' + pre + '\'이 끝나야 열립니다.';
        break;
      }
      case 'NOT_APPLICABLE':
        m.glyph = 'na'; m.cls = 'na';
        m.sub = m.cd === 'T4' ? T.naT4 : T.na;
        break;
      case 'PREPARING':
        m.cls = 'prep';
        break;
      default: {   // TODO
        m.glyph = 'todo'; m.cls = 'todo';
        if (fact) m.sub = str(t.done_rule).trim() || FACT_RULES[m.cd] || T.autoRule;
        else if (t.can_check) m.sub = T.manualHint;
        else if (!v.is_assignee) m.sub = T.notDone;
        else m.sub = str(t.disabled_reason) || T.notDone;
        if (t.can_check) m.act = 'check';
        break;
      }
    }
    return m;
  };

  // 끝나지 않은 필수·조건부 과제 이름(준비중·해당 없음은 뺀다).
  prep.missingNames = function (view) {
    return ((view && view.tasks) || []).filter(function (t) {
      return (t.kind_cd === 'REQUIRED' || t.kind_cd === 'CONDITIONAL') && (t.state === 'TODO' || t.state === 'LOCKED');
    }).map(function (t) { return str(t.name); });
  };

  // 지난 개설 신청 요약 한 줄: 현재 신청(open_request)이 없고 서버가 past_open_requests를 줄 때만.
  // 지금 처리 중(PENDING)인 신청이 있으면 그것이 우선이라 그리지 않는다. 반려·회수·승인으로 끝난 신청이 보이는 권한자에게도 요약은 보인다.
  prep.pastOpenLine = function (view) {
    const v = view || {};
    const p = v.past_open_requests;
    if ((v.open_request && v.open_request.status === 'PENDING') || !p || !(Number(p.count) > 0)) return '';
    const last = p.last_status === 'REJECTED' ? '반려됨' : (p.last_status === 'WITHDRAWN' ? '회수됨' : '');
    return '지난 개설 신청 ' + Number(p.count) + '건' + (last ? ' · 마지막 ' + last : '');
  };

  const GLYPH_BODY = {
    done: '<circle cx="6" cy="6" r="5"/><path d="M3.6 6.2l1.8 1.8 3-3.6"/>',
    todo: '<circle cx="6" cy="6" r="5"/>',
    lock: '<rect x="2.5" y="5.5" width="7" height="5" rx="1"/><path d="M4 5.5V4a2 2 0 0 1 4 0v1.5"/>',
    na: '<path d="M2.5 6h7"/>',
    warn: '<path d="M6 1.4l5 9H1z"/><path d="M6 4.8v2.6"/><path d="M6 9.1v.1"/>',
  };
  function glyphHtml(g) {
    if (!has(GLYPH_BODY, g)) return '<span class="pp-glyph" aria-hidden="true"></span>';
    return '<svg class="pp-glyph" viewBox="0 0 12 12" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.3" ' +
      'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + GLYPH_BODY[g] + '</svg>';
  }

  // ── 입찰 없음 알림(NEXT 98-1, design 11-19 6장) — 서버 view.nobid_notice(PrepNobidService.view)를 읽는 순수 함수 ──
  // applicable=true일 때만 대상. mode 'popup'(팝업) | 'fact_only'(사실 줄만) | 'none'. 날짜·기록자는 서버가 map 권한자에게만 주고, 없으면 괄호를 통째로 뺀다.
  prep.nobidOf = function (view) {
    const n = view && view.view_basis !== 'PROPOSAL_GRANT_PREP' ? view.nobid_notice : null;   // 허가로 연 상세는 알림·[계속 작성] 없음(서버가 null, 한 겹 더)
    return n && typeof n === 'object' && n.applicable === true ? n : null;
  };
  prep.nobidPopup = function (view) {
    const n = prep.nobidOf(view);
    return !!n && n.mode === 'popup' && n.can_ack === true;
  };
  prep.nobidDate = function (n) {
    const s = n && n.handled_at != null ? String(n.handled_at).trim() : '';
    return s && !isNaN(Date.parse(s)) ? tm.kst(s).slice(0, 10) : '';
  };
  function nobidTail(n, who) {   // → { date, name } | null
    const d = prep.nobidDate(n);
    return d ? { date: d, name: who ? str(n.handler_name).trim() : '' } : null;
  }
  prep.nobidTailText = function (n, who) {
    const t = nobidTail(n, who);
    return t ? '(' + t.date + ' 수정됨' + (t.name ? ', 기록자 ' + t.name : '') + ')' : '';
  };
  function nobidTailHtml(n, who) {
    const t = nobidTail(n, who);
    return t ? '(<span class="pp-mono">' + esc(t.date) + '</span> 수정됨' + (t.name ? ', 기록자 ' + esc(t.name) : '') + ')' : '';
  }
  prep.nobidWarnText = function (view) {   // 확인 줄·개설 신청 창의 주의 한 줄(대상이 아니면 '')
    const n = prep.nobidOf(view);
    return n ? T.nbWarn + T.nbFact + prep.nobidTailText(n, false) + '.' : '';
  };
  function nobidWarnBlock(text) {
    return text ? '<div class="pp-cwarn">' + glyphHtml('warn') + esc(text) + '</div>' : '';
  }
  prep.nobidAsk = function (stateCd) { return stateCd === 'WRITING' ? T.nbAskWriting : T.nbAskPrep; };
  // 정리 버튼 모델: kind가 있으면 버튼을 그리고(기존 모달 종류), 없으면 line 문장만 보인다.
  prep.nobidTidy = function (view) {
    const v = view || {};
    const n = prep.nobidOf(v) || {};
    switch (n.tidy_action) {
      case 'UNCONFIRM': return { kind: 'unconfirm', btn: T.nbBtnUnconfirm, line: T.nbLineUnconfirm };
      case 'CANCEL': {
        // 12-13: 서버 viewer.stop_kind 가 있으면 그 종류로 창을 연다(제출·선정·탈락 건에서 PREP_STOP 고정이면 409 가 되풀이된다). 없으면(옛 응답) PREP_STOP.
        const vw = v.viewer || {};
        const sk = typeof vw.stop_kind === 'string' ? vw.stop_kind : '';
        const why = str(vw.cancel_blocked_reason);
        const off = !!why || (!!sk && !has(prep.STOP_BTN, sk));
        return { kind: 'abort', btn: has(prep.STOP_BTN, sk) ? prep.STOP_BTN[sk] : T.nbBtnAbort, line: T.nbLineCancel,
          stopKind: has(prep.STOP_BTN, sk) ? sk : 'PREP_STOP', disabled: off, why: prep.stopWhyText(why, sk) };
      }
      case 'OPEN_PENDING': return { kind: '', line: T.nbLineOpenPending };
      case 'PLAN_PENDING': return { kind: '', line: T.nbLinePlanPending };
      default: return { kind: '', line: T.nbLineNoAuth(T.nbWho(v.state_cd)) };
    }
  };
  // 팝업 상자(#pp-modal 안). opts.canNotice=false면 [공고 상태 보기]를 빼고 그 줄을 문장으로. 버튼은 쓸 수 있는 것만 그린다(비활성으로 남기지 않는다).
  prep.nobidPopupHtml = function (view, opts) {
    const v = view || {};
    const n = prep.nobidOf(v) || {};
    const o = opts || {};
    const tidy = prep.nobidTidy(v);
    const lines = [o.canNotice ? T.nbLineNotice : T.nbLineNoNotice, tidy.line, T.nbLineContinue];
    const bt = function (id, act, label, off) {
      return '<button type="button" id="' + id + '" data-act="' + act + '"' + (off ? ' disabled aria-describedby="pp-nb-why"' : '') + '>' + esc(label) + '</button>';
    };
    return '<div class="modal-box tm-modal-box pp-nb-box" id="pp-nb" role="alertdialog" aria-modal="true" aria-labelledby="pp-nb-t" ' +
      'aria-describedby="pp-nb-fact pp-nb-ask" tabindex="-1">' +
      '<h3 id="pp-nb-t">' + esc(T.nbTitle(str(v.institution_name).trim() || str(o.name).trim())) + '</h3>' +
      '<div class="modal-scroll tm-m-body">' +
      '<p id="pp-nb-fact">' + esc(T.nbFact) + nobidTailHtml(n, true) + '.</p>' +
      '<p id="pp-nb-ask" class="pp-nb-ask">' + esc(prep.nobidAsk(v.state_cd)) + '</p>' +
      '<ul class="tm-note">' + lines.map(function (l) { return '<li>' + esc(l) + '</li>'; }).join('') + '</ul>' +
      '<div id="pp-nb-err" class="ap-err" role="alert"></div></div>' +
      '<div class="tm-m-actions pp-nb-acts">' +
      (o.canNotice ? bt('pp-nb-notice', 'nobid-notice', T.nbBtnNotice) : '') +
      (tidy.kind ? bt('pp-nb-tidy', 'nobid-tidy', tidy.btn, tidy.disabled) : '') +
      (tidy.kind && tidy.disabled && tidy.why ? '<span class="pp-why" id="pp-nb-why">' + esc(tidy.why) + '</span>' : '') +
      bt('pp-nb-continue', 'nobid-continue', T.nbBtnContinue) + '</div></div>';
  };
  // 상세 머리 아래 상시 사실 줄(design 6-4) — 팝업과 별개로 늘 남는다.
  prep.nobidBannerHtml = function (n, canNotice, more) {
    return '<div class="pp-banner is-nobid" role="note">' + glyphHtml('warn') + '<span>' + esc(T.nbBanner) + nobidTailHtml(n, false) + '.</span>' +
      (canNotice ? '<button type="button" class="link-btn" data-act="nobid-notice">' + esc(T.nbBtnNotice) + '</button>' : '') + (more || '') + '</div>';
  };

  // warn: 알림 대상이면 확인 줄 맨 앞에 두는 '주의:' 한 줄(문장 앞 블록, 그룹 이름과 함께 읽힌다).
  function confirmHtml(text, cancelAct, okAct, okLabel, cancelLabel, task, label, warn) {
    const d = task ? ' data-task="' + esc(task) + '"' : '';
    return '<div class="pp-confirm" role="group"' + (label ? ' aria-label="' + esc(label) + '"' : '') + '>' + nobidWarnBlock(warn) + '<span>' + esc(text) + '</span>' +
      '<button type="button" data-act="' + cancelAct + '" data-first="1"' + d + '>' + esc(cancelLabel) + '</button>' +
      '<button type="button" data-act="' + okAct + '" class="pp-next-btn"' + d + '>' + esc(okLabel) + '</button></div>';
  }
  prep.confirmHtml = confirmHtml;

  // ── 상세: 첨부(T3) ────────────────────────────────────────────────
  // row: GET .../attachments 한 행. viewer: 상세 viewer. meEmp: 로그인 사번.
  // role: 로그인 역할. 무효 처리는 영업팀장, 또는 올린 본인이면서 활성 담당자(서버 규칙).
  // stateCd: 건 상태. 중단·취소(CANCELLED)면 무효 처리는 못 한다(내려받기만 유지).
  prep.attachActions = function (row, viewer, meEmp, role, stateCd) {
    const r = row || {};
    const v = viewer || {};
    if (!r.valid) return { download: false, setConfirmed: false, clearConfirmed: false, voidIt: false };
    const mine = !!meEmp && !!r.uploaded_by && r.uploaded_by.emp_no === meEmp;
    const lead = str(role).trim() === prep.LEAD;
    const ended = stateCd === 'CANCELLED';
    return {
      download: true,
      setConfirmed: !!v.is_assignee && !r.confirmed,
      clearConfirmed: !!v.is_assignee && !!r.confirmed,
      voidIt: !ended && (lead || (mine && !!v.is_assignee)) && !r.confirmed,   // 확정본 행에는 [무효 처리]를 그리지 않는다(ATTACH_IN_USE를 미리 막음)
    };
  };

  // ── 함께 작성(판 이력, 12-22) — 순수 함수. 서버 계약: backend-dev 2026-12-22_0006_aff0a96e 6절 ──
  // 판 기능이 켜진 종류: 4단계 T3, 5단계 FIN_DOC, 6단계 BIZ_DOC, 7단계 BOARD_ADD(*_RES 제외).
  prep.REV_KINDS = { T3: true, FIN_DOC: true, BIZ_DOC: true, BOARD_ADD: true };
  // 이 행에 판 단추를 그릴 수 있나 — 스위치가 꺼지면 서버가 rev_no를 안 보내거나 404 FEATURE_OFF를 준다(off).
  prep.revOn = function (row, kind, off) {
    // 서버는 스위치가 꺼지면 rev_no·root_attach_id·superseded 키를 아예 안 보낸다 — rev_no 가 '숫자'일 때만 켜진 것으로 본다.
    return !off && prep.REV_KINDS[str(kind)] === true && !!row && typeof row.rev_no === 'number' && row.rev_no >= 1 && !row.superseded;
  };
  // 판 표시 — rev_no 가 1보다 클 때만 'v2' 꼴, 아니면 ''.
  prep.revLabel = function (row) {
    const n = Number(row && row.rev_no);
    return n > 1 ? (n - 1) + '번 고침' : '';
  };
  // o: { locked, off, ended } → { newRev, history, setConfirmed, clearConfirmed }
  // setConfirmed·clearConfirmed 는 5·6·7단계(T3 아님)용 — T3 는 기존 attachActions 가 정한다.
  prep.revActions = function (row, viewer, kind, o) {
    const none = { newRev: false, history: false, setConfirmed: false, clearConfirmed: false };
    const x = o || {};
    const v = viewer || {};
    const r = row || {};
    if (!r.valid || !prep.revOn(r, kind, x.off)) return none;
    const open = !x.locked && !x.ended;
    return {
      newRev: !!v.can_upload && open && !r.confirmed,   // 확정본에는 새 판을 못 올린다(서버 ATTACH_IN_USE를 미리 막음)
      history: Number(r.rev_no) > 1,
      setConfirmed: kind !== 'T3' && !!v.is_assignee && !x.locked && !r.confirmed,
      clearConfirmed: kind !== 'T3' && !!v.is_assignee && !x.locked && !!r.confirmed,
    };
  };
  // 새 판 올리기 multipart 칸 값: rev_of(어느 판이든)·base_rev(내가 본 판 번호)·force(확인 뒤 재전송만).
  prep.revFields = function (revOf, baseRev, force) {
    const f = { rev_of: String(revOf), base_rev: String(baseRev) };
    if (force) f.force = 'true';
    return f;
  };
  // 새 판 올리기 실패 → 다음 행동. forced 면 REV_STALE 를 다시 묻지 않는다.
  // { kind: 'ask'(확인 팝업 후 force 재전송) | 'off'(판 단추 숨김) | 'inuse' | 'notEligible' | 'other', name, latest }
  prep.revNext = function (status, detail, forced) {
    const p = errtext.parse(detail);
    const d = detail && typeof detail === 'object' && !Array.isArray(detail) ? detail : {};
    if (status === 404 && p.code === 'FEATURE_OFF') return { kind: 'off' };
    if (status === 409 && p.code === 'REV_STALE' && !forced) return { kind: 'ask', name: str(d.uploaded_by_name), latest: Number(d.latest_rev) || 0 };
    if (status === 409 && p.code === 'ATTACH_IN_USE') return { kind: 'inuse' };
    if (status === 409 && (p.code === 'ATTACH_NOT_ELIGIBLE' || p.code === 'STATE_CHANGED')) return { kind: 'notEligible' };
    if (status === 409 && p.code === 'REV_STALE') return { kind: 'stale' };
    return { kind: 'other' };
  };
  // 확정본 지정·해제 주소: T3 는 기존 tasks/T3/confirmed-file, 5·6·7단계는 attachments/{id}/confirmed.
  prep.confirmedUrl = function (baseUrl, kind, attachId) {
    return kind === 'T3' ? baseUrl + '/tasks/T3/confirmed-file' : baseUrl + '/attachments/' + encodeURIComponent(attachId) + '/confirmed';
  };
  // 판 이력 팝업 본문. st: 'loading' | 'err' | 'ok'
  prep.revHistHtml = function (st, rows, name) {
    const list = Array.isArray(rows) ? rows : [];
    let body;
    if (st === 'loading') body = '<p class="wf-empty">' + esc(T.revHistLoading) + '</p>';
    else if (st === 'err') body = '<p class="wf-empty">' + esc(T.revHistErr) + '</p>';
    else if (!list.length) body = '<p class="wf-empty">' + esc(T.revHistEmpty) + '</p>';
    else {
      body = '<div class="tm-tbl-wrap"><table class="ad-table pp-ftbl"><thead><tr><th scope="col">순서</th><th scope="col">올린 사람</th><th scope="col">올린 시각</th><th scope="col"><span class="sr-only">동작</span></th></tr></thead><tbody>' +
        list.map(function (r) {
          const who = r.uploaded_by && r.uploaded_by.name ? r.uploaded_by.name : '';
          const no = Number(r.rev_no);
          const lab = no > 1 ? (no - 1) + '번 고침' : '처음 올림';
          return '<tr><td>' + esc(lab) + '</td><td>' + esc(who) + '</td><td><span class="pp-fsize">' + esc(prep.stamp(r.uploaded_at)) + '</span></td>' +
            '<td><button type="button" data-act="rev-dl" data-attach="' + esc(str(r.attach_id)) + '" aria-label="\'' + esc(lab) + '\' 파일 내려받기">내려받기</button></td></tr>';
        }).join('') + '</tbody></table></div>';
    }
    return '<div class="modal-box tm-modal-box" id="pp-rev" role="dialog" aria-modal="true" aria-labelledby="pp-rev-t">' +
      '<h3 id="pp-rev-t">' + esc(T.revHistTitle(name)) + '</h3><div class="modal-scroll tm-m-body">' + body + '<div id="pp-rev-err" class="ap-err" role="alert"></div></div>' +
      '<div class="tm-m-actions"><button type="button" data-act="rev-close" data-first="1">닫기</button></div></div>';
  };
  // ── 웹에서 함께 고치기(OnlyOffice, 12-22) — 서버: GET …/attachments/{id}/coedit-config → { doc_server_url, mode, attach_id, rev_no, config } ──
  // 서버는 공동편집이 꺼지면 coedit 키를 안 보내고, 문서 서버가 안 닿으면 false 를 보낸다 — true 일 때만 단추.
  prep.coeditOn = function (row, kind, off) {
    return !!row && row.coedit === true && !!row.valid && prep.revOn(row, kind, off);
  };
  // 단추 이름 — 고칠 수 있어 보이면 '함께 고치기', 아니면 '보기'(최종 판정은 서버 mode).
  prep.coeditLabel = function (row, viewer, o) {
    const x = o || {};
    const v = viewer || {};
    return !!v.can_upload && !x.locked && !x.ended && !(row && row.confirmed) ? T.coeditEdit : T.coeditView;
  };
  // api.js 주소 — http(s) 주소만, 끝 '/' 정리. 아니면 ''.
  prep.coeditApiSrc = function (base) {
    const b = str(base).trim().replace(/\/+$/, '');
    if (!/^https?:\/\/[A-Za-z0-9.\-]+(:\d{1,5})?(\/[A-Za-z0-9._\-\/]*)?$/.test(b)) return '';
    return b + '/web-apps/apps/api/documents/api.js';
  };
  // 전체 화면 편집기 위 띠(안내는 띠 안에만).
  prep.coeditBarHtml = function (name, mode) {
    return '<div class="pp-coedit-bar">' +
      '<b>' + esc(T.coeditTitle(name, mode)) + '</b><span class="pp-fhint" role="status">' + esc(mode === 'edit' ? T.coeditNote : T.coeditViewNote) + '</span>' +
      '<button type="button" data-act="coedit-close">' + esc(T.coeditClose) + '</button></div>';
  };

  // REV_STALE 확인 팝업.
  prep.revStaleHtml = function (name, latest) {
    return '<div class="modal-box tm-modal-box" id="pp-rev" role="alertdialog" aria-modal="true" aria-labelledby="pp-rev-t" aria-describedby="pp-rev-d">' +
      '<h3 id="pp-rev-t">' + esc(T.revStaleTitle) + '</h3><div class="modal-scroll tm-m-body"><p id="pp-rev-d" class="tm-note">' + esc(T.revStaleAsk(name, latest)) + '</p>' +
      '<div id="pp-rev-err" class="ap-err" role="alert"></div></div>' +
      '<div class="tm-m-actions"><button type="button" data-act="rev-close" data-first="1">취소</button>' +
      '<button type="button" data-act="rev-stale-go" class="pp-next-btn">' + esc(T.revStaleGo) + '</button></div></div>';
  };

  function piiCell(r) {
    if (r.pii_state === 'UNCHECKED') {
      return '<span class="pp-unchecked">검사 못 함</span><span class="pp-funch">' + esc(T.uncheckedWhy) + '</span>';
    }
    if (r.pii_note) return '<span class="wf-badge gap">개인정보 경고: ' + esc(r.pii_note) + '</span>';
    return '<span class="pp-fsize">' + esc(T.piiOk) + '</span>';
  }
  // 첨부 종류: T3(수익성 분석표 — 확정본 지정이 있다) · NOTICE(입찰공고 원본) · BOARD_ADD(이사회 추가 자료) · BOARD_RES(이사회 결과 문서)
  prep.FILE_ACCEPT = '.hwpx,.pdf,.xlsx,.docx';   // 숨은 파일 입력의 기본 형식(종류가 accept를 따로 주면 그것)
  prep.FILE_KINDS = {
    T3: { title: '수익성 분석표 파일', empty: T.fileEmpty, hint: T.fileHint, pick: true },
    NOTICE: { title: '', empty: '', hint: T.fileHint, pick: false },
    BOARD_ADD: { title: '', empty: '', hint: T.fileHint, pick: false },
    BOARD_RES: { title: '', empty: '', hint: T.fileHint, pick: false },
    FIN_DOC: { title: '', empty: '', hint: T.fileHint, pick: false },   // 위원회 자료·결과 문서(NEXT 143 단계 4, 서버 PrepAttachService 허용 종류)
    FIN_RES: { title: '', empty: '', hint: T.fileHint, pick: false },
    BIZ_DOC: { title: '', empty: '', hint: T.fileHint, pick: false },
    BIZ_RES: { title: '', empty: '', hint: T.fileHint, pick: false },
    RATE_DOC: { title: '', empty: '', hint: T.fileHint, pick: false },   // 금리 승인 담당자 파일(구획 3)
    RATE_PRE: { title: '', empty: '', hint: T.fileHint, pick: false },   // 금리 승인 결과 문서(구획 4, 기존 승인 문서 종류)
    PROP_APPR: { title: '', empty: '', hint: T.fileHint, pick: false },   // 제안서 품의 자료(제안서 작성 3단계, 12-07). 제안서 확정본(PROP_FINAL)은 올리지 않고 작업함 결재에서 자동 연계된다.
    PT_DOC: { title: '', empty: '', hint: T.ptFileHint, pick: false, accept: '.pptx,.pdf,.docx' },      // 제안발표(PT) 발표용 제안서(12-11) — 올리기·삭제만, 교체 없음
    PT_SCRIPT: { title: '', empty: '', hint: T.ptFileHint, pick: false, accept: '.pptx,.pdf,.docx' },   // 제안발표(PT) 발표 스크립트(12-11)
    AGREE_DOC: { title: '', empty: '', hint: T.fileHint, pick: false },   // 협약서 단계의 협약 자료(선택, 12-11)
  };

  function fileActions(r, a) {
    const n = esc(str(r.name));
    const id = esc(str(r.attach_id));
    function b(act, label) {
      return '<button type="button" data-act="' + act + '" data-attach="' + id + '" aria-label="\'' + n + '\' ' + label + '">' + label + '</button>';
    }
    let h = '';
    if (a.download) h += b('download', '내려받기');
    if (a.coedit) h += ' ' + b('coedit', a.coeditLabel || T.coeditView);
    if (a.newRev) h += ' ' + b('rev-new', T.revNew);
    if (a.history) h += ' ' + b('rev-hist', T.revHist);
    if (a.setConfirmed) h += ' ' + b('setconfirm', '확정본으로 지정');
    if (a.clearConfirmed) h += ' ' + b('clearconfirm', '확정본 해제');
    if (a.voidIt) h += ' ' + b('void-open', '삭제');
    return h;
  }

  // m: { rows, viewer, meEmp, uploading, showVoid, task('T3' 기본), title, empty, hint }
  // 열(사용자 11-25): 파일명 | 상태 | 개인정보 검사 | 담당자 | 수정시간 (+ 동작) — 가운데 정렬.
  prep.filesHtml = function (m) {
    // 한 영역에는 한 종류의 파일만 보인다 — 서버 목록에는 다른 종류의 첨부가 섞여 온다.
    const task = str(m.task) || 'T3';
    const K = prep.FILE_KINDS[task] || prep.FILE_KINDS.T3;
    const rows = (Array.isArray(m.rows) ? m.rows : []).filter(function (r) { return task === 'T3' ? (!r.task_cd || r.task_cd === 'T3') : r.task_cd === task; });
    const v = m.viewer || {};
    const valid = rows.filter(function (r) { return r.valid; });
    const voided = rows.filter(function (r) { return !r.valid; });
    const title = m.title !== undefined ? str(m.title) : K.title;
    const busy = !!m.uploading;
    const mineUp = m.uploading === true || m.uploading === task;   // 지금 이 종류를 올리는 중인가
    let h = '<div class="pp-files' + (task === 'T3' ? '' : ' pp-files-flat') + '" data-kind="' + esc(task) + '"><div class="pp-files-head">' + (title ? '<b>' + esc(title) + '</b>' : '');
    if (v.can_upload && !m.locked) {
      h += '<button type="button" data-act="upload" data-kind="' + esc(task) + '"' + (busy ? ' aria-disabled="true"' : '') + '>' + esc(mineUp ? T.uploading : '파일 올리기') + '</button>';
    }
    h += '<span class="pp-fhint">' + esc(str(m.hint) || K.hint) + '</span></div>';
    if (mineUp) h += '<div class="pp-fhint" role="status">' + esc(T.uploadWait) + '</div>';
    {   // 파일이 없어도 머리 줄 + 빈 행 1줄(사용자 규칙 '빈 표도 1행', J17). 빈 행은 아래 tbody 맨 앞의 te.rowHtml
      h += '<div class="tm-tbl-wrap"><table class="ad-table pp-ftbl"><thead><tr><th scope="col">파일명</th><th scope="col">상태</th>' +
        '<th scope="col" title="' + esc(T.piiTitle) + '">개인정보 검사</th><th scope="col">담당자</th><th scope="col">수정시간</th><th scope="col"><span class="sr-only">동작</span></th></tr></thead><tbody>' +
        (valid.length ? '' : te.rowHtml(6, { text: '올린 파일이 없습니다.' })) + valid.map(function (r) {
          const who = r.uploaded_by && r.uploaded_by.name ? r.uploaded_by.name : '';
          const a = prep.attachActions(r, v, m.meEmp, m.role, m.stateCd);
          const ra = prep.revActions(r, v, task, { locked: m.locked, off: m.revOff, ended: m.stateCd === 'CANCELLED' });
          if (!K.pick) { a.setConfirmed = ra.setConfirmed; a.clearConfirmed = ra.clearConfirmed; }   // 5·6·7단계 확정본은 판 기능이 켜졌을 때만
          a.newRev = ra.newRev; a.history = ra.history;
          a.coedit = prep.coeditOn(r, task, m.revOff || m.coeditOff);
          a.coeditLabel = prep.coeditLabel(r, v, { locked: m.locked, ended: m.stateCd === 'CANCELLED' });
          if (m.locked) { a.setConfirmed = false; a.clearConfirmed = false; a.voidIt = false; a.newRev = false; }   // 잠긴 단계는 내려받기(·판 이력)만
          const rl = prep.revLabel(r);
          return '<tr><td class="pp-fname">' + esc(str(r.name)) + (rl ? ' <span class="wf-badge">' + esc(rl) + '</span>' : '') + '<br><span class="pp-fsize">' + esc(prep.formatSize(r.size_bytes)) + '</span></td>' +
            '<td>' + (r.confirmed ? '<span class="wf-badge ok">확정본</span>' : '<span class="pp-fsize">' + (K.pick ? '올림' : '보관') + '</span>') + '</td>' +
            '<td>' + piiCell(r) + '</td>' +
            '<td>' + esc(who) + '</td>' +
            '<td><span class="pp-fsize">' + esc(prep.stamp(r.uploaded_at)) + '</span></td>' +
            '<td>' + fileActions(r, a) + '</td></tr>';
        }).join('') + '</tbody></table></div>';
    }
    if (voided.length && task === 'T3') {
      h += '<button type="button" class="link-btn pp-fmore" data-act="toggle-void" aria-expanded="' + (m.showVoid ? 'true' : 'false') + '">' +
        esc(m.showVoid ? '삭제한 파일 숨기기' : '삭제한 파일 ' + voided.length + '개 보기') + '</button>';
      if (m.showVoid) {
        h += '<div class="tm-tbl-wrap"><table class="ad-table"><tbody>' + voided.map(function (r) {
          const who = r.voided_by && r.voided_by.name ? r.voided_by.name : '';
          return '<tr class="pp-void"><td class="pp-fname">' + esc(str(r.name)) + '</td><td>삭제 · ' + esc(who) + ' ' + esc(prep.stamp(r.voided_at)) + '</td></tr>';
        }).join('') + '</tbody></table></div>';
      }
    }
    return h + '</div>';
  };

  // ── 상세: 머리·끝 노드 ─────────────────────────────────────────────
  function btn(act, label, o) {
    const x = o || {};
    return '<button type="button" data-act="' + act + '"' + (x.cls ? ' class="' + x.cls + '"' : '') +
      (x.disabled ? ' disabled' : '') + (x.describedBy ? ' aria-describedby="' + x.describedBy + '"' : '') + '>' + esc(label) + '</button>';
  }

  // 중단 단추 종류(서버 viewer.stop_kind, 12-13) → 단추 이름. NONE·없는 값은 단추 없음. stop_kind 가 없는 옛 응답은 아래 headActionHtml 이 예전 동작을 유지한다.
  prep.STOP_BTN = { PREP_STOP: '제안 준비 중단…', SUBMIT_END: '제안 종료…', WON_UNSIGNED: '협약 무산 처리…', LOST_END: '탈락 건 종료…' };
  // 비활성 이유(viewer.cancel_blocked_reason) → 문구. PLAN_PENDING 은 기존 문구.
  // 결재 중 이유는 '…결재 중에는' + 단추 종류별 동사(12-13): 중단 / 종료 / 무산 처리.
  prep.STOP_BLOCKED = { PLAN_PENDING: T.abortNoPlan, SUBMIT_PENDING: '제출 확인 결재 중에는', REOPEN_PENDING: '확정 취소 결재 중에는' };
  prep.STOP_VERB = { PREP_STOP: '중단할 수 없습니다.', SUBMIT_END: '종료할 수 없습니다.', LOST_END: '종료할 수 없습니다.', WON_UNSIGNED: '무산 처리할 수 없습니다.' };
  prep.stopWhyText = function (why, sk) {
    if (!has(prep.STOP_BLOCKED, why)) return '';
    if (why === 'PLAN_PENDING') return prep.STOP_BLOCKED[why];
    return prep.STOP_BLOCKED[why] + ' ' + (has(prep.STOP_VERB, sk) ? prep.STOP_VERB[sk] : prep.STOP_VERB.PREP_STOP);
  };

  prep.headActionHtml = function (view, role) {
    const v = view || {};
    const vw = v.viewer || {};
    let h = '';
    const sk = typeof vw.stop_kind === 'string' ? vw.stop_kind : '';
    if (v.state_cd === 'CONFIRMED' && vw.can_unconfirm) h = btn('unconfirm-open', '확정 취소…');
    else if (sk) {   // 서버가 단추 종류·비활성 이유를 정한다(12-13)
      if (has(prep.STOP_BTN, sk)) {
        const why = str(vw.cancel_blocked_reason);
        h = why
          ? btn('abort-open', prep.STOP_BTN[sk], { cls: 'pp-abort-btn', disabled: true, describedBy: 'pp-why-abort' }) +
            (has(prep.STOP_BLOCKED, why) ? '<span class="pp-why" id="pp-why-abort">' + esc(prep.stopWhyText(why, sk)) + '</span>' : '')
          : btn('abort-open', prep.STOP_BTN[sk], { cls: 'pp-abort-btn' });
      }
    }
    else if ((v.state_cd === 'IN_PROGRESS' || v.state_cd === 'WRITABLE' || v.state_cd === 'WRITING') && vw.can_cancel) h = btn('abort-open', '중단…', { cls: 'pp-abort-btn' });
    if (vw.can_owner_rejoin === true) h = btn('owner-rejoin', T.rejoin, { cls: 'pp-next-btn' }) + h;   // 관심 건 주인이 담당에서 빠진 건(12-11 이전 시작분)
    if (h) return '<div class="pp-headact">' + h + '</div>';
    if (!sk && v.state_cd === 'APPROVAL_PENDING' && str(role).trim() === prep.LEAD) {
      return '<div class="pp-headact">' + btn('abort-open', '중단…', { cls: 'pp-abort-btn', disabled: true, describedBy: 'pp-why-abort' }) +
        '<span class="pp-why" id="pp-why-abort">' + esc(T.abortNoPlan) + '</span></div>';
    }
    return '';
  };

  function nomineeLines(v) {
    const req = v.open_request || {};
    let h = '';
    if (Array.isArray(req.nominees) && req.nominees.length) {
      h += '<div>지명: ' + esc(req.nominees.map(function (n) {
        return str(n.name) + (n.position ? '(' + n.position + ')' : '');
      }).join(', ')) + '</div>';
    }
    if (str(req.comment).trim()) h += '<div>의견: ' + esc(str(req.comment).trim()) + '</div>';
    return h;
  }

  function disabledNext(act, label, why, whyId) {
    return '<div class="pp-end-row">' + btn(act, label, { disabled: true, describedBy: whyId }) +
      '<span class="pp-why" id="' + whyId + '">' + esc(why) + '</span></div>';
  }

  // ctx: { withdrawing }
  // o.noStart: WRITING 일 때 [작업함 열기] 줄을 그리지 않는다. [제안서 작성하기]는 없다(12-13, NEXT 178 — 작업함 작업은 제안서 담당자 배정 승인 때 서버가 만든다).
  prep.endHtml = function (view, ctx, o) {
    const v = view || {};
    const vw = v.viewer || {};
    const noStart = !!(o && o.noStart);
    switch (v.state_cd) {
      case 'CONFIRMED': {
        // 반려·회수로 끝난 지난 신청이 권한자에게 보이면 그 지명자·의견을 참고용으로 그린다(요약 줄은 caseHtml이 그린다).
        const ro = v.open_request && v.open_request.status !== 'PENDING' ? nomineeLines(v) : '';
        const newFlow = prep.isNewStartFlow(vw);   // 서버가 can_start_prep를 주면 결재 없는 시작 흐름
        return '<div class="pp-end"><div class="pp-end-row">' + (vw.can_start_prep
          ? btn('prep-start-open', vw.assignee_locked === true ? '사전준비 시작' : '담당자 지정', { cls: 'pp-next-btn' })
          : vw.can_request_open
            ? btn('open-request-open', '개설 신청', { cls: 'pp-next-btn' })
            : '<span class="pp-why">' + esc((newFlow && prep.startBlockedText(vw)) || (newFlow ? T.startOnlyOwner : T.openOnlySales)) + '</span>') + '</div>' +
          (ro ? '<div class="pp-why">지난 신청 내용(참고)</div><div class="pp-why">' + ro + '</div>' : '') + '</div>';
      }
      case 'OPEN_PENDING': {
        const rid = v.open_request && v.open_request.req_id;
        const wd = !!(ctx && ctx.withdrawing);
        return '<div class="tm-pendbox" role="note"><div>' + esc(T.openPending) + '</div>' + nomineeLines(v) + '</div>' +
          (vw.can_withdraw_open && rid != null
            ? '<div class="pp-end-row"><button type="button" data-act="withdraw" data-req="' + esc(str(rid)) + '"' + (wd ? ' aria-disabled="true"' : '') + '>' +
              (wd ? '회수하는 중…' : '신청 회수') + '</button></div>' : '');
      }
      case 'IN_PROGRESS':
      case 'WRITABLE':
        return '';   // 12-13: 새 건은 사전준비 승인·[제안서 작성하기] 없이 진행한다. 작업은 배정 승인 때 생긴다
      case 'APPROVAL_PENDING':   // 옛 대기 요청이 남은 건만 — 회수·결재는 결재함에서
        return '<div class="tm-pendbox" role="note"><div>' + esc(T.planPending) + '</div></div>';
      case 'WRITING':
        if (noStart) return '';
        return '<div class="pp-end"><div class="pp-end-row">' + btn('to-tasks', T.toTasks, { cls: 'link-btn' }) + '</div></div>';
      default:
        return '';
    }
  };

  // m: { view, history, attach, role, meEmp, confirm, uploading, showVoid }
  prep.bandHtml = function (view) {
    const watch = !!view && view.origin_cd === 'WATCH';
    const mine = watch && !!view.viewer && view.viewer.goal_request === 'MINE';   // 내가 올린 목표 결재가 진행 중(NEXT 179, 사용자 12-13) — 상태 이름표, 안내 문장 아님
    const ico = watch ? '<path d="M7 11.8C3.6 9.4 2 7.6 2 5.6a2.6 2.6 0 0 1 5-1 2.6 2.6 0 0 1 5 1c0 2-1.6 3.8-5 6.2z"/>' : '<circle cx="7" cy="7" r="5.2"/><circle class="dot" cx="7" cy="7" r="1.6"/>';
    return '<div class="gw-band ' + (watch ? 'watch' : 'goal') + '"><svg viewBox="0 0 14 14" aria-hidden="true">' + ico + '</svg>' + (watch ? (mine ? '관심 기관<span aria-hidden="true"> → </span><span class="sr-only">에서 </span>목표 결재 중' : '관심 기관') : '목표 기관') + '</div>';
  };
  // 머리: 기관 이름·상태 배지·확정 줄·[확정 취소]/[중단] (담당자 줄은 적지 않는다 — 사용자 12-11, 담당자는 1단계 본문에서 본다)
  prep.caseHeadHtml = function (m) {
    // 머리 맨 위 띠(12-11 시안 B안): origin_cd 'WATCH' = 관심 기관, 그 밖 = 목표 기관
    const v = m.view || {};
    const done = prep.contractDone(m);
    const badge = done ? { cls: 'ok', text: '협약 완료' } : prep.caseBadge(v);
    const bt = done ? null : prep.boardTag(v.board_result);
    const meta = v.confirmed_by && v.confirmed_by.name ? '확정 ' + esc(v.confirmed_by.name) + ' ' + esc(prep.stamp(v.confirmed_at)) : '';
    return prep.bandHtml(v) + '<div class="tm-case-head"><div><div class="pp-titlerow"><h2 id="pp-case-title" class="tm-title" tabindex="-1">' + esc(str(v.institution_name)) + '</h2>' +
      '<span class="pp-badges">' + badgeHtml(badge) + (bt ? badgeHtml(bt) : '') + '</span></div>' +
      (meta ? '<div class="tm-meta">' + meta + '</div>' : '') + '</div>' + (m.fromHistory ? '' : prep.headActionHtml(v, m.role)) + '</div>';   // 이력 화면에서 연 상세는 [확정 취소]·중단·[탈락 건 종료] 등 머리 단추를 그리지 않는다(qa P2-1)
  };
  // ── [제안 준비완료] 뒤 잠금 안내(12-11, 사용자 확정 문구). 판정은 서버 proposal_submit.lead_locked·lead_lock_reason 만 본다 ──
  prep.LOCK = {
    title: '상태 잠김',
    text: '제안 준비가 완료되어 작성 내용을 수정할 수 없습니다.',
    editable: '※ 수정 가능: 위원회·이사회 일시와 장소, 제안 발표, 최종 제출 기한, 메모, 이사회 회의록',
    cancel: '요청 취소',
    reopen: '확정 취소 요청…',
    closedDone: '협약까지 끝난 건이라 확정 취소를 요청할 수 없습니다.',
    closedLost: '탈락한 건이라 확정 취소를 요청할 수 없습니다.',
    tag: '잠김',
  };
  prep.LOCK_SVG = '<svg class="lk-ic" viewBox="0 0 12 12" aria-hidden="true"><rect x="2.5" y="5.5" width="7" height="5" rx="1"/><path d="M4 5.5V4a2 2 0 0 1 4 0v1.5"/></svg>';
  const LOCK_REASONS = ['CHECK_PENDING', 'CHECKED', 'REOPEN_PENDING'];
  prep.leadLockReason = function (view) {
    const ps = view && view.proposal_submit;
    return ps && ps.lead_locked === true && LOCK_REASONS.indexOf(ps.lead_lock_reason) >= 0 ? ps.lead_lock_reason : '';
  };
  prep.lockBannerHtml = function (m, more) {          // more: [다른 알림 n건] 단추 HTML(없으면 생략). 이 단추만 있어도 lk-acts 를 그린다
    const v = (m && m.view) || {};
    const reason = prep.leadLockReason(v);
    if (!reason) return '';
    const ps = v.proposal_submit, L = prep.LOCK;
    const wd = m.withdrawing ? ' aria-disabled="true"' : '';
    const cancel = function (act, req) {
      return '<button type="button" data-act="' + act + '" data-req="' + esc(str(req)) + '"' + wd + '>' + esc(L.cancel) + '</button>';
    };
    let btnHtml = '';
    if (reason === 'CHECK_PENDING' && ps.can_cancel === true && str(ps.pending_req_id)) btnHtml = cancel('sub-cancel', ps.pending_req_id);
    else if (reason === 'REOPEN_PENDING' && ps.can_cancel_reopen === true && str(ps.reopen_pending_req_id)) btnHtml = cancel('reopen-cancel', ps.reopen_pending_req_id);
    else if (reason === 'CHECKED' && ps.can_reopen === true) btnHtml = '<button type="button" data-act="reopen-open">' + esc(L.reopen) + '</button>';
    // 끝난 건(서버 PrepStage5.isFinal = case_status 'CONTRACTED'·'DROPPED')은 can_reopen 이 false 라 단추가 없다 — 이유 한 줄(역할 무관, 이력 화면 제외)
    const closed = reason === 'CHECKED' && ps.can_reopen !== true && !m.fromHistory
      ? (v.case_status === 'CONTRACTED' ? L.closedDone : v.case_status === 'DROPPED' ? L.closedLost : '') : '';
    return '<div class="pp-banner is-lock" role="note" aria-labelledby="pp-lock-h">' + prep.LOCK_SVG +
      '<div><p class="lk-h" id="pp-lock-h">' + esc(L.title) + '</p><p class="lk-p">' + esc(L.text) + '</p>' +
      (closed ? '<p class="lk-p">' + esc(closed) + '</p>' : '') +
      (m.fromHistory ? '' : '<p class="lk-p lk-open">' + esc(L.editable) + '</p>') + '</div>' +   // 이력 모드는 고칠 수 있는 칸이 없다(qa P3-2)
      (btnHtml || more ? '<div class="lk-acts">' + btnHtml + (more || '') + '</div>' : '') + '</div>';
  };
  // 알림 후보를 우선순위로 모은다(NEXT 176 2차, 사용자 12-12 확정): 잠금 > 입찰 없음 > 취소 > 읽기 전용 > 담당자 지정 전 > 지난 개설 신청.
  // 오류 줄·저장 안 됨 표시는 칸 옆·[저장] 단추가 맡아 이 띠에 오르지 않는다. m.ro = { head, text, acts } — 구간 판정은 preptask.caseHtml 이 한다.
  prep.PRE_OPEN = ['CONFIRMED', 'OPEN_PENDING'];   // prepboard.PRE_OPEN_STATES 와 같은 값(시험이 같음을 지킨다)
  // 결과발표 '탈락' 마무리(12-13): 쪽지 받을 팀장을 못 찾았을 때의 띠 문구(목록 #pb-note·상세 상단 띠 공용). 정상 저장이라 경고 모양·status.
  prep.FIN_NOTIFY_HEAD = '팀장에게 알리지 못함';
  prep.FIN_NOTIFY_TEXT = '쪽지 받을 팀장을 찾지 못했습니다. 팀장에게 건 종료를 직접 요청하세요.';
  prep.noticeItems = function (m) {
    const v = m.view || {}, vw = v.viewer || {}, out = [];
    if (m.finNotify) out.push({ key: 'notify', head: prep.FIN_NOTIFY_HEAD, text: prep.FIN_NOTIFY_TEXT, tone: 'warn', role: 'status' });   // 방금 한 일의 결과라 맨 앞. 다음 저장·건을 떠나면 사라진다
    if (prep.leadLockReason(v)) out.push({ key: 'lock', head: prep.LOCK.title, text: prep.LOCK.text });
    const nb = prep.nobidOf(v);
    if (nb) out.push({ key: 'nobid', nb: nb, head: '입찰 없음', text: T.nbBanner + prep.nobidTailText(nb, false) });
    if (v.state_cd === 'CANCELLED') {
      const ev = prep.lastEvent(m.history, ['UNCONFIRM', 'CANCEL']), why = ev ? str(ev.reason).trim() : '';   // 사유가 null(열람 권한 밖)이면 사유 칸을 생략한다
      out.push({ key: 'cancel', head: prep.caseBadge(v).text, text: why ? '사유: ' + why : '' });
    }
    if (m.ro) out.push({ key: 'ro', head: m.ro.head, text: m.ro.text, acts: m.ro.acts });
    else if (TASK_STATES.indexOf(v.state_cd) >= 0 && !vw.is_assignee) out.push({ key: 'ro', head: T.roHead, text: T.roText });
    if (prep.PRE_OPEN.indexOf(v.state_cd) >= 0) out.push({ key: 'later', head: T.laterHead, text: T.laterText });
    const past = prep.pastOpenLine(v);
    if (past) out.push({ key: 'past', head: past, text: '' });
    return out;
  };
  prep.caseNoticeHtml = function (m) {
    const items = prep.noticeItems(m);
    if (!items.length) return '';
    const top = items[0], rest = items.slice(1);
    const more = rest.length ? '<button type="button" class="gd-more" data-gd-pop="pp-more" aria-haspopup="dialog">' + esc(T.moreBtn(rest.length)) + '</button>' : '';
    let h;
    if (top.key === 'lock') h = prep.lockBannerHtml(m, more);                       // 잠금은 1·2구간 전체에 걸린다 — 모양·단추는 그대로
    else if (top.key === 'nobid') h = prep.nobidBannerHtml(top.nb, !!m.canNotice, more);
    else h = guide.bandHtml({ head: top.head, text: top.text, tone: top.tone || '', role: top.role, acts: (top.acts || '') + more });
    if (rest.length) {
      h += '<template id="pp-more-tpl" data-title="' + esc(T.moreTitle) + '"><ul>' + rest.map(function (it) {
        return '<li><b>' + esc(it.head) + '</b>' + (it.text ? ' — ' + esc(it.text) : '') + '</li>';
      }).join('') + '</ul></template>';
    }
    return h;
  };
  // 준비 과제 한 줄(<li>). t = prep.taskModel 결과.
  // x(선택): { acts: 완료 단추 앞에 둘 단추들 HTML, tail: 줄 끝에 붙일 내용 HTML } — 구간·단계 화면의 펼침형 과제가 쓴다.
  prep.taskItemHtml = function (t, m, x) {
    const xa = x && x.acts ? str(x.acts) : '';
    const v = m.view || {};
    const vw = v.viewer || {};
    let act = '';
    if (t.act === 'check') {
      act = '<button type="button" class="pp-act" data-act="check" data-task="' + esc(t.cd) + '" aria-label="\'' + esc(t.name) + '\' 완료로 표시">완료로 표시</button>';
    } else if (t.act === 'uncheck') {
      act = '<button type="button" class="pp-act" data-act="uncheck" data-task="' + esc(t.cd) + '" aria-label="\'' + esc(t.name) + '\' 완료 취소">완료 취소</button>';
    }
    const askUncheck = m.confirm && m.confirm.kind === 'uncheck' && m.confirm.task === t.cd;
    const showFiles = t.cd === 'T3' && m.attach && (t.state === 'TODO' || t.state === 'DONE');
    return '<li class="pp-task ' + t.cls + '" data-task="' + esc(t.cd) + '"><div class="pp-task-head">' + glyphHtml(t.glyph) +
      '<span class="pp-task-no">' + t.no + '</span><b>' + esc(t.name) + '</b>' +
      (t.preparing ? '<span class="pp-prep-tag">준비중</span>'
        : '<span class="pp-kind">' + esc(t.stateWord) + (t.kindText ? ' · ' + esc(t.kindText) : '') + '</span>') + (xa ? '<span class="pp-acts">' + xa + act + '</span>' : act) + '</div>' +
      (t.sub ? '<div class="pp-task-sub">' + esc(t.sub) + '</div>' : '') +
      (askUncheck ? confirmHtml(T.uncheckConfirm, 'uncheck-no', 'uncheck-ok', '완료 취소하기', '그대로 두기', t.cd, '완료 취소 확인') : '') +
      (showFiles ? prep.filesHtml({ rows: m.attach, viewer: vw, meEmp: m.meEmp, role: m.role, stateCd: v.state_cd, uploading: m.uploading, showVoid: m.showVoid, locked: m.leadLocked, revOff: m.revOff, coeditOff: m.coeditOff }) : '') + (x && x.tail ? str(x.tail) : '') + '</li>';
  };
  // 옛 한 장짜리 상세(5칸 단계 막대 + 과제 목록). 구간·단계 화면(preptask.js)이 없을 때의 대체 경로다.
  prep.caseHtml = function (m) {
    const v = m.view || {};
    const vw = v.viewer || {};
    const tasks = Array.isArray(v.tasks) ? v.tasks : [];
    const byCd = tasksByCd(tasks);
    let h = prep.caseHeadHtml(m) + prep.stepsHtml(prep.stepModel(v, m.history)) + prep.caseNoticeHtml(m);
    if (tasks.length) {
      const models = tasks.map(function (t, i) { return prep.taskModel(t, byCd, vw, i); });
      const pr = v.progress || {};
      const done = Number(pr.done) || 0, total = Number(pr.total) || 0;
      h += '<div class="pp-sec-head">준비 과제 <span class="tm-n">' + done + '/' + total + '</span>' + pipsHtml(done, total) +
        '<small>준비중·해당 없음 과제는 세지 않습니다</small></div>';
      h += '<ol class="pp-tasks" aria-label="준비 과제">' + models.map(function (t) { return prep.taskItemHtml(t, m); }).join('') + '</ol>';
    }
    return h + prep.endHtml(v, { confirm: m.confirm, withdrawing: m.withdrawing });
  };

  // ── 모달(개설 신청·확정 취소·중단·파일 무효 처리) ─────────────────────
  // m: { kind, reason, sel, q, candState: 'loading'|'ok'|'err', cands }
  // info: { name, assignees(명), writing, fileName, meEmp }
  prep.modalTitle = function (kind, info) {
    const i = info || {};
    if (kind === 'open') return (i.change ? '담당자 변경 — ' : i.direct ? (i.locked ? '사전준비 시작 — ' : '담당자 지정 — ') : '개설 신청 — ') + str(i.name);
    if (kind === 'unconfirm') return '제안 확정 취소 — ' + str(i.name);
    if (kind === 'abort') return (has(STOP_TITLE, i.stopKind) ? STOP_TITLE[i.stopKind] : '제안 준비 중단') + ' — ' + str(i.name);
    return '파일 삭제 — ' + str(i.fileName);
  };
  // 중단 창 이름·실행 단추(종류별, 12-13). stopKind 가 없으면(옛 응답) 예전 문구.
  const STOP_TITLE = { PREP_STOP: '제안 준비 중단', SUBMIT_END: '제안 종료', WON_UNSIGNED: '협약 무산 처리', LOST_END: '탈락 건 종료' };
  const STOP_GO = { PREP_STOP: '중단하기', SUBMIT_END: '종료하기', WON_UNSIGNED: '무산 처리하기', LOST_END: '종료하기' };
  // 제출 뒤 종료(SUBMIT_END) 사유 종류 — 서버 end_reason_cd 와 같은 값
  prep.END_REASONS = [['WITHDRAW', '제안 철회'], ['BID_VOID', '입찰 무산(기관 취소·유찰)'], ['ETC', '기타']];
  prep.modalGoLabel = function (kind, direct, change, stopKind, approval) {
    if (kind === 'abort' && has(STOP_GO, stopKind)) return STOP_GO[stopKind];
    return { open: change ? (approval ? '변경 결재 요청' : '담당자 변경') : direct ? '사전준비 시작' : '개설 신청 올리기', unconfirm: '확정 취소하기', abort: '중단하기', 'void': '삭제하기' }[kind] || '확인';
  };
  prep.okAbortText = function (stopKind) { return has(T.okAbortKind, stopKind) ? T.okAbortKind[stopKind] : T.okAbort; };
  prep.modalCancelLabel = function (kind) { return kind === 'open' ? '취소' : '닫기'; };

  function reasonBlock(m, label, hint) {
    return '<div class="tm-reason-row"><label for="pp-reason">' + esc(label) + '</label><span id="pp-rcount" class="tm-count">' +
      str(m.reason).length + '/' + prep.REASON_MAX + '</span></div>' +
      '<textarea id="pp-reason" rows="3" maxlength="' + prep.REASON_MAX + '" aria-describedby="' + (hint ? 'pp-rhint ' : '') + 'pp-rcount"' +
      (m.kind === 'open' || m.kind === 'void' ? '' : ' aria-required="true"') + '>' + esc(m.reason) + '</textarea>' +
      (hint ? '<p id="pp-rhint" class="tm-note">' + esc(hint) + '</p>' : '');   // hint 가 비면 안내 줄 없음(중단 계열 창, 12-13)
  }

  prep.modalBodyHtml = function (m, info) {
    const i = info || {};
    const kind = m.kind;
    if (kind === 'open') {
      let inner;
      if (m.locked && m.direct && !m.change) {   // 관심 건 시작 — 사람 고르기·후보 조회 없음, 본인 고정
        inner = '<p class="tm-lockrow"><b>' + esc(T.lockedWho) + '</b></p><p class="tm-note">' + esc(T.lockedWhoNote) + '</p>';
      } else if (m.locked && m.change) {         // 관심 건 변경 — 추가 후보 없음, 현재 담당 빼기만
        const nl = (m.sel || []).length;
        inner = ((m.owner && (m.cur || []).indexOf(m.owner) < 0) ? '<p class="tm-note">' + esc(T.lockedNoOwner) + '</p>' : '') +
          '<div class="tm-fs-top"><span id="pp-open-n" class="tm-count" aria-live="polite">' + nl + '/' + prep.MAX + '명</span></div>' +
          '<div class="tm-picks" id="pp-open-picks">' + prep.openPicksHtml(m, i.meEmp) + '</div>';
      } else if (m.candState === 'loading') inner = '<p class="wf-empty">' + esc(T.loading) + '</p>';
      else if (m.candState === 'err') inner = '<p class="wf-empty">담당자 후보를 불러오지 못했습니다. 닫고 다시 여세요.</p>';
      else {
        const n = (m.sel || []).length;
        inner = '<div class="tm-fs-top"><input type="text" id="pp-open-q" placeholder="이름 검색" aria-label="이름 검색" autocomplete="off" value="' + esc(m.q || '') + '">' +
          '<span id="pp-open-n" class="tm-count' + (n >= prep.MAX ? ' full' : '') + '" aria-live="polite">' + n + '/' + prep.MAX + '명</span></div>' +
          '<div class="tm-picks" id="pp-open-picks">' + prep.openPicksHtml(m, i.meEmp) + '</div>' +
          '<p class="tm-note" id="pp-max-note"' + (n >= prep.MAX ? '' : ' hidden') + '>' + esc(tm.T.maxNote) + '</p>';
      }
      if (m.change) {
        return '<p class="tm-note">' + esc(m.locked ? T.changeNoteWatch : m.approval ? T.changeNoteApproval : T.changeNote) + '</p>' +
          '<fieldset class="tm-fs"><legend>담당자</legend>' + inner + '</fieldset>' +
          reasonBlock(m, '변경 사유 (필수)', '');
      }
      return nobidWarnBlock(i.nobidWarn) + (m.direct
        ? '<p class="tm-note">' + (m.locked ? esc(T.startModalNoteWatch) : esc(T.startModalNote) + ' 담당자는 1~10명 지정합니다.') + '</p>'
        : '<p class="tm-note">담당자로 일할 사람을 1~10명 지명합니다. 승인되면 지명한 사람이 담당자가 되고 준비 과제가 열립니다. 신청자나 지명자에 영업팀장이 있으면 영업부장이 승인합니다.</p>') +
        '<fieldset class="tm-fs"><legend>' + (m.direct ? (m.locked ? '담당자' : '담당자 지정') : '담당자 지명') + '</legend>' + inner + '</fieldset>' +
        reasonBlock(m, '의견 (선택)', '');
    }
    if (kind === 'unconfirm') {
      return '<p class="tm-note">담당자 지정 전이라 담당자·과제 기록은 없습니다. 다시 확정하면 같은 건이 되살아납니다.</p>' +
        reasonBlock(m, '취소 사유 (필수)', '');
    }
    if (kind === 'abort') {
      const sk = str(m.stopKind);
      // 본문은 종류별 한 문장만(사용자 12-13). stopKind 가 없으면(옛 응답) 제안 준비 중단 문장.
      const first = sk === 'WON_UNSIGNED' ? '협약 무산으로 처리하시겠습니까? 처리된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.'
        : sk === 'LOST_END' ? '탈락 건을 종료하시겠습니까? 종료된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.'
        : sk === 'SUBMIT_END' ? '제안을 종료하시겠습니까? 종료된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.'
        : '제안 준비를 중단하시겠습니까? 중단된 제안 준비 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.';
      const radios = sk === 'SUBMIT_END'
        ? '<fieldset class="tm-fs"><legend>종료 종류 (필수)</legend>' + prep.END_REASONS.map(function (r) {
            return '<label class="tm-pick"><input type="radio" name="pp-endr" value="' + r[0] + '" data-act="stop-end-reason"' + (m.endReason === r[0] ? ' checked' : '') + '> ' + esc(r[1]) + '</label>';
          }).join('') + '</fieldset>' : '';
      return '<p class="tm-note">' + esc(first) + '</p>' + radios +
        reasonBlock(m, (sk === 'SUBMIT_END' || sk === 'LOST_END' ? '종료' : sk === 'WON_UNSIGNED' ? '무산' : '중단') + ' 사유 (필수)', '');
    }
    return '<p class="tm-note">삭제하면 목록에서 빠지고 확정본으로 지정할 수 없습니다. 누가·언제 삭제했는지는 기록에 남습니다.</p>' +
      reasonBlock(m, '삭제 사유 (선택)', '비워 두면 \'(사유 없음)\'으로 기록됩니다.');
  };

  prep.openPicksHtml = function (m, meEmp) {
    if (m.locked && m.change) return tm.picksHtml(m.curList || [], m.sel || [], { max: prep.MAX, meEmp: meEmp, lock: m.owner ? [m.owner] : [], lockText: T.lockedOwnerTag });
    return tm.pickListHtml(m.cands || [], m.sel || [], m.q, { max: prep.MAX, describedBy: 'pp-max-note', meEmp: meEmp }, tm.T.noCands, []);
  };

  prep.modalHtml = function (m, info) {
    const go = prep.modalGoLabel(m.kind, !!m.direct, !!m.change, m.stopKind, !!m.approval);
    const goCls = m.kind === 'abort' || m.kind === 'void' ? ' class="pp-danger"' : (m.kind === 'open' ? ' class="pp-next-btn"' : '');
    return '<div class="modal-box tm-modal-box" role="dialog" aria-modal="true" aria-labelledby="pp-m-title">' +
      '<h3 id="pp-m-title">' + esc(prep.modalTitle(m.kind, Object.assign({}, info, { direct: !!m.direct, change: !!m.change, locked: !!m.locked, stopKind: m.stopKind }))) + '</h3>' +
      '<div class="modal-scroll tm-m-body">' + prep.modalBodyHtml(m, info) + '<div id="pp-m-err" class="ap-err" role="alert"></div></div>' +
      '<div id="pp-m-confirm"></div>' +
      '<div class="tm-m-actions"><span id="pp-m-why" class="tm-why"></span><button type="button" id="pp-m-cancel">' + esc(prep.modalCancelLabel(m.kind)) + '</button>' +
      '<button type="button" id="pp-m-go"' + goCls + ' disabled aria-describedby="pp-m-why">' + esc(go) + '</button></div></div>';
  };

  // 모달 버튼 상태(순수): { canGo, why, count }
  prep.modalState = function (m, busy) {
    const reason = str(m.reason).trim();
    if (m.kind === 'open') {
      const n = (m.sel || []).length;
      if (m.locked && m.direct && !m.change) return { canGo: !busy, why: '', count: '' };   // 관심 건 시작 — 고를 것이 없다
      if (m.change) {
        const d = prep.assigneeDiff(m.cur, m.sel);
        const same = !d.add.length && !d.remove.length;
        const okReason = reason.length >= 1 && reason.length <= prep.REASON_MAX;
        return { canGo: n >= 1 && !same && okReason && m.candState === 'ok' && !busy,
                 why: n < 1 ? tm.T.assignWhy : same ? T.changeWhySame : okReason ? '' : '사유를 적으세요.', count: n + '/' + prep.MAX + '명' };
      }
      return { canGo: n >= 1 && m.candState === 'ok' && !busy, why: n < 1 ? tm.T.assignWhy : '', count: n + '/' + prep.MAX + '명' };
    }
    // 제안 종료(SUBMIT_END)는 종료 종류 라디오가 필수(12-13)
    if (m.kind === 'abort' && m.stopKind === 'SUBMIT_END' && !prep.END_REASONS.some(function (r) { return r[0] === m.endReason; })) {
      return { canGo: false, why: reason ? '종료 종류를 고르세요.' : '사유를 적고 종료 종류를 고르세요.', count: '' };
    }
    // 파일 삭제는 사유가 선택(비우면 서버가 '사유 없음'으로 기록) — 길이 상한만 본다
    if (m.kind === 'void') return { canGo: reason.length <= prep.REASON_MAX && !busy, why: '', count: '' };
    return { canGo: reason.length >= 1 && reason.length <= prep.REASON_MAX && !busy, why: reason ? '' : '사유를 적으세요.', count: '' };
  };

  // 지금 담당자(cur)와 고른 사람(sel)의 차이 → { add, remove } (사번 목록)
  prep.assigneeDiff = function (cur, sel) {
    const c = (Array.isArray(cur) ? cur : []).map(str), x = (Array.isArray(sel) ? sel : []).map(str);
    return { add: x.filter(function (e) { return c.indexOf(e) < 0; }), remove: c.filter(function (e) { return x.indexOf(e) < 0; }) };
  };

  prep.closeConfirmHtml = function () {
    return '<div class="pp-confirm" role="group" aria-label="닫기 확인"><span>' + esc(T.closeAsk) + '</span>' +
      '<button type="button" id="pp-m-keep">계속 작성</button><button type="button" id="pp-m-discard">버리고 닫기</button></div>';
  };

  // ── 오류 → { text, after, code } (§5-1). tasks: 상세 과제(NOT_READY의 missing 코드를 이름으로), where: 어디서 난 오류인가 ──
  prep.errorInfo = function (status, detail, tasks, where) {
    const p = errtext.parse(detail);
    const d = detail && typeof detail === 'object' && !Array.isArray(detail) ? detail : {};
    const code = p.code;
    if (code === 'NOT_READY') {
      const by = tasksByCd(tasks);
      const names = (Array.isArray(d.missing) ? d.missing : []).map(function (cd) { return by[cd] ? str(by[cd].name) : ''; }).filter(Boolean);
      return { text: '아직 끝나지 않은 필수 과제가 있습니다' + (names.length ? ': ' + names.join(', ') + '.' : '.'), after: 'reload', code: code };
    }
    if (code === 'WATCH_SOLO_ASSIGNEE' || code === 'WATCH_OWNER_FIXED') {   // 12-11 관심 건 — 서버 문구 우선, 화면이 낡았을 수 있어 다시 불러온다
      return { text: p.message || (code === 'WATCH_OWNER_FIXED' ? T.errWatchOwner : T.errWatchSolo), after: 'closeReload', code: code };
    }
    if (where === 'prepstart') {
      const bad = function (text, after) { return { text: text, after: after, code: code }; };
      if (code === 'NOTIFY_TARGET_NOT_RESOLVED') return bad(p.message || T.errNotify, 'keep');
      if (code === 'OPEN_APPROVAL_ON') return bad('지금은 개설 결재 방식이 켜져 있어 바로 시작할 수 없습니다. 최신 상태를 다시 불러왔습니다.', 'closeReload');
      if (code === 'OPEN_APPROVAL_CLOSED') return bad('개설 결재 방식이 닫혀 있습니다. 최신 상태를 다시 불러왔으니 확인한 뒤 다시 하세요.', 'closeReload');
      if (code === 'OPEN_PENDING') return bad('이 건에는 개설 신청이 이미 올라가 있습니다. 승인을 기다리거나 신청을 회수하세요. 최신 상태를 다시 불러왔습니다.', 'closeReload');
      if (code === 'NOT_GOAL_TARGET') return bad(T.errNotGoal, 'keep');
      if (code === 'GOAL_CHANGE_PENDING') return bad('이 기관의 목표 변경 결재가 진행 중입니다. 결재가 끝난 뒤 다시 담당자를 지정하세요.', 'keep');
      if (code === 'ASSIGNED_ALREADY') return bad('이미 담당자가 지정되어 있습니다. 화면을 다시 불러옵니다.', 'closeReload');
      if (status === 403) return bad(T.errStartOwner, 'reload');
    }
    if (where === 'change') {   // 담당자 변경(결재 없는 즉시 변경, 11-25) 409 — 서버 문구·공용 표가 상황을 못 말하는 코드만 여기서 정한다
      const ch = function (text, after) { return { text: text, after: after, code: code }; };
      if (code === 'STATE_CHANGED') return ch('지금은 담당자를 바꿀 수 없는 단계입니다. 담당자 지정이 끝나 사전준비가 진행 중인 건에서만 바꿀 수 있습니다. 최신 상태를 다시 불러왔습니다.', 'closeReload');
      if (code === 'NOT_ASSIGNED') return ch('아직 담당자가 지정되지 않은 건입니다. 담당자 지정이 끝난 뒤에 바꿀 수 있습니다. 최신 상태를 다시 불러왔습니다.', 'closeReload');
      if (code === 'PLAN_PENDING') return ch('사전준비 승인 요청이 진행 중이라 담당자를 바꿀 수 없습니다. 승인이 끝나거나 요청을 회수한 뒤 다시 하세요.', 'closeReload');
      if (code === 'PREP_CANCELLED') return ch('중단된 건이라 담당자를 바꿀 수 없습니다. 최신 상태를 다시 불러왔습니다.', 'closeReload');
      if (code === 'CHANGE_PENDING') return ch('담당자 변경 결재가 진행 중이라 지금은 바꿀 수 없습니다. 팀장 결재가 끝나면 다시 하세요.', 'closeReload');
      if (code === 'GROUP_VER_CHANGED') return ch('그사이 다른 사람이 담당자를 바꿨습니다. 최신 담당자를 다시 불러왔으니 확인한 뒤 다시 바꾸세요.', 'closeReload');
    }
    if (where === 'abort' && (code === 'SUBMIT_PENDING' || code === 'REOPEN_PENDING')) {   // 중단 409 — 비활성 이유와 같은 값(12-13)
      return { text: prep.STOP_BLOCKED[code] + ' 최신 상태를 다시 불러왔습니다.', after: 'closeReload', code: code };
    }
    if (code === 'OPEN_PENDING') {
      return where === 'unconfirm'
        ? { text: '개설 신청이 승인을 기다리는 중이라 확정을 취소할 수 없습니다. [결재함 › 내가 올린 요청]에서 신청을 먼저 회수하세요.', after: 'closeReload', code: code }
        : { text: '이 건에는 개설 신청이 이미 올라가 있습니다. 최신 상태를 다시 불러왔습니다.', after: 'closeReload', code: code };
    }
    if (code && SERVER_TEXT_CODES.indexOf(code) >= 0) return { text: p.message || ERR_BY_CODE[code].text, after: ERR_BY_CODE[code].after, code: code };
    if (code === 'PII_BLOCKED') {
      const kinds = (Array.isArray(d.kinds) ? d.kinds : []).map(function (k) { return str(k); }).filter(Boolean);
      if (where !== 'attach' && !kinds.length) {   // 파일 올리기가 아닌 곳(제안 확정의 공고명 등): 파일 문구가 아니라 서버 문구나 공고명 안내
        return { text: p.message || '공고명에 개인정보로 보이는 값이 있어 저장하지 않았습니다. 그 값을 지우고 다시 하세요.', after: 'keep', code: code };
      }
      return { text: '주민등록번호·외국인등록번호·카드번호로 보이는 값이 있어 올리지 않았습니다' + (kinds.length ? '(찾은 것: ' + kinds.join(', ') + ')' : '') +
        '. 그 값을 지운 파일을 올리세요.', after: 'keep', code: code };
    }
    if (code === 'FILE_TOO_LARGE') {
      const mb = Number(d.max_mb) || 30;
      return { text: '파일이 ' + mb + 'MB를 넘어 올리지 않았습니다. ' + mb + 'MB 이하로 나눠 올리세요.', after: 'keep', code: code };
    }
    if (code === 'FILE_REJECTED' || code === 'ATTACH_LIMIT') {
      return { text: p.message || T.generic, after: 'keep', code: code };
    }
    if (code === 'BAD_VALUE') {
      // 내부 값 이름(task_cd 등)이 든 서버 문구는 보이지 않는다. 파일 이름을 말하는 문구만 그대로 쓴다.
      const m = p.message;
      const safe = !!m && /파일/.test(m) && !/[A-Za-z]+_[A-Za-z]+/.test(m);
      return { text: safe ? m : T.generic, after: 'keep', code: code };
    }
    if (code && has(ERR_BY_CODE, code)) return { text: ERR_BY_CODE[code].text, after: ERR_BY_CODE[code].after, code: code };
    if (!status) return { text: T.network, after: 'keep', code: '' };
    if (status === 401) return { text: T.login, after: 'keep', code: code };
    if (status === 422) return { text: T.pii, after: 'reason', code: code };
    if (status === 404) {
      // 열람 문구는 상세 조회(where 'view')에만. 쓰기 동작의 404는 건이 사라졌다는 일반 문구.
      return where === 'view' ? { text: T.noView, after: 'none', code: code } : { text: T.notFound, after: 'reload', code: code };
    }
    if (status === 403) return { text: p.message || T.noWrite, after: 'reload', code: code };
    if (status === 413) return { text: '파일이 너무 큽니다. 30MB 이하로 나눠 올리세요.', after: 'keep', code: code };
    if (status === 400) return { text: p.message || T.generic, after: 'reason', code: code };
    if (status === 409) return { text: p.message || '처리하지 못했습니다 (409)', after: 'reload', code: code };
    return { text: p.message || '처리하지 못했습니다 (' + status + ')', after: 'keep', code: code };
  };

  // 업로드 성공 문구(개인정보 경고가 있으면 덧붙인다).
  prep.uploadOkText = function (fileName, res) {
    const w = res && res.pii && Array.isArray(res.pii.warnings) ? res.pii.warnings : [];
    let t = T.okUpload(fileName);
    if (w.length) {
      // 서버 원소는 { kind: '이메일', count: 2 }. 옛 모양(문자열 '이메일 2')도 받는다.
      const parts = w.map(function (x) {
        if (x && typeof x === 'object') {
          const k = str(x.kind).trim(), c = Number(x.count) || 0;
          return k ? (c > 0 ? k + ' ' + c + '건' : k) : '';
        }
        return str(x).replace(/(\d+)$/, '$1건');
      }).filter(Boolean);
      if (parts.length) t += ' ' + parts.join('·') + '이 들어 있습니다.' + T.warnTail;
    }
    return t;
  };

  // ── 이사회 일정·결과 칸의 저장 전 입력값 ──
  // 상세는 통째로 다시 그려지므로(부서별 확인 체크·업로드·저장 실패 등) 고친 값을 담았다가 되살린다.
  // draft = { key: '건|단계', vals: { 칸 id: 값 } } — find(id)는 요소 또는 null.
  prep.BOARD_DRAFT_IDS = ['ts-st-date', 'ts-st-tbd', 'ts-st-time-h', 'ts-st-time-m','ts-res-date', 'ts-res-cd', 'ts-res-agenda', 'ts-cm-date', 'ts-cm-agenda', 'pd-date', 'pd-final-date', 'pt-date', 'pt-time-h', 'pt-time-m', 'pt-place', 'cer-date', 'cer-time-h', 'cer-time-m', 'cer-place'];
  function draftNow(node) { return node.type === 'checkbox' ? (node.checked ? '1' : '') : str(node.value); }
  function draftBase(node) {   // 화면을 그릴 때의 값
    if (node.type === 'checkbox') return node.defaultChecked ? '1' : '';
    if (!node.options) return str(node.defaultValue);
    const list = Array.prototype.slice.call(node.options);
    const def = list.filter(function (o) { return o.defaultSelected; })[0] || list[0];
    return def ? str(def.value) : '';
  }
  // 다시 그리기 전: domKey = 지금 화면에 그려진 '건|단계'. 고친 칸만 담고, 화면에 없는 칸(자료를 다시 읽는 중)은 그대로 둔다.
  prep.takeBoardDraft = function (find, domKey, draft) {
    if (!domKey) return draft || null;
    const vals = Object.assign({}, draft && draft.key === domKey ? draft.vals : {});
    prep.BOARD_DRAFT_IDS.forEach(function (id) {
      const node = find(id);
      if (!node) return;
      if (draftNow(node) !== draftBase(node)) vals[id] = draftNow(node);
      else delete vals[id];
    });
    return Object.keys(vals).length ? { key: domKey, vals: vals } : null;
  };
  // 다시 그린 뒤: 같은 건·단계면 되살리고(안건 번호 잠금도 의결 결과에 맞춘다), 건·단계가 바뀌었으면 버린다. → 남길 draft
  prep.putBoardDraft = function (find, key, draft) {
    if (!draft || draft.key !== key) return null;
    Object.keys(draft.vals).forEach(function (id) {
      const node = find(id);
      if (node && !(id === 'pd-final-date' && node.dataset && node.dataset.notice)) {
        if (node.type === 'checkbox') node.checked = draft.vals[id] === '1'; else node.value = draft.vals[id];
      }
    });
    const cd = find('ts-res-cd'), ag = find('ts-res-agenda');
    if (cd && ag) ag.disabled = str(cd.value) === 'SCHEDULED';
    return draft;
  };

  // ════════════════════════════════════════════════════════════════
  // 아래는 DOM 배선 — mount()가 불릴 때만 실행된다(노드 테스트 대상 아님).
  // ════════════════════════════════════════════════════════════════
  function freshSt() { return { open: {}, busy: {}, err: {}, res: {}, sh: {}, memo: {} }; }   // 5·6·7단계 화면 상태: 연 구획 기억(건|구획)·저장 중·오류·고르는 중인 의결 결과·위원회 승인안 초안(sh)·쓰던 메모(memo)
  function freshState() {
    return { who: '', tab: 'active', query: '', selected: '', rows: [], listState: 'loading', detail: null,
             modal: null, confirm: null, showVoid: false, uploading: false, busy: false,
             seq: 0, listSeq: 0, flash: '', refocus: '', focusTitle: false, withdrawing: false,
             nb: null, nbSeen: '',   // nb: 열린 입찰 없음 팝업 { id, round, rev, sending } · nbSeen: 이미 띄운 건|회차|판정 번호
             view: 'board', fromBoard: false, pendingCase: false, boardName: '', history: '',   // history: 이력 화면(casehistory.js)에서 연 상세면 돌아갈 메뉴 항목 id
             board: null, boardLoading: false, boardSeq: 0, stepIdx: -1, stepAuto: true, markBusy: {}, live: '', sum: null, foldOpen: {}, wrShut: {}, nextAsk: false, nextBusy: false,
             boardDraft: null, draftDomKey: '', st: freshSt(), askKind: '', askKey: '', askVal: '' };   // 구간·단계 화면(preptask.js): board = { row, marks, scope }(제안 준비 현황 표의 그 줄), stepIdx -1 = '지금 할 단계'로 자동   // 제안 준비 현황 표(prepboard.js)가 있을 때: view 'board'(표) | 'case'(같은 자리 상세). fromBoard: 표에서 연 상세
  }
  let S = freshState();
  let reqSeq = 0;   // 요청 번호는 S 밖에서 단조 증가 — 계정 전환으로 S가 새로 만들어져도 옛 응답 번호와 겹치지 않는다(seq·listSeq 공용)
  let wired = false;

  function el(id) { return document.getElementById(id); }
  function myEmp() { return ((root.store.loadSession() || {}).emp) || ''; }
  function myRole() { return (root.store.loadProfile().team || '').trim(); }
  function whoNow() { return myEmp() + '|' + myRole(); }
  function clearQueryBox() { const q = el('pp-q'); if (q) q.value = ''; }
  function base(id) { return '/bidcases/' + encodeURIComponent(id) + '/prep'; }
  // 이력 화면(casehistory.js)에서 연 상세는 건을 여는 요청(open)의 화면 이름만 case_history 로 보낸다(서버 CaseHistoryUiIds, 184). 읽기 전용이라 다른 요청은 어차피 없다.
  // 12-14 ①: 이력 화면에서 이사회 자료를 읽는 요청(board_view)도 case_history 로 보낸다(서버 of-case·GET /board-materials/{id} 의 이력 근거).
  function ui(screen, button) { return { screen: S.history && (button === 'open' || button === 'board_view') && (screen === 'prep_detail' || screen === 'prep_dashboard') ? 'case_history' : screen, button: button }; }
  // 제안서 담당자 가리기·열람 요청·배정 상자(12-07) 컨트롤러 — proposalaccess.js가 없으면 null(지금 화면 그대로)
  let paCtl = null;
  let openDirect = false;   // prep.openCaseDirect가 부르는 동안만 true — 메뉴에 없어도 화면만 연다
  let openHistoryStep = '';  // prep.openHistoryCase 의 세 번째 인자: 열린 뒤 바로 고를 단계 id(없으면 지금처럼 자동)
  let openHistory = '';     //prep.openHistoryCase가 부르는 동안만 값이 있다 — 이력 화면(casehistory.js)에서 열고, 돌아갈 메뉴 항목 id
  let histFresh = false;    // openCase 가 이력 항목을 다시 열 때만 true — app.showSoon 이 historyDetailOf 로 한 번만 소비한다
  function PA() {
    const m = root.proposalaccess;
    if (!m || !m.ctl) return null;
    if (!paCtl) paCtl = m.ctl({ S: function () { return S; }, req: req, ui: ui, doc: document, repaint: repaintKeep,
      reload: function (id) { if (S.selected === id) loadDetail(id); }, flash: function (t) { setFlash(t); }, err: function (t) { setPerr(t); },
      watchGoal: function (e) { return openWatchGoalPop('assign', e); } });   // 관심 건 [+ 담당자 추가]·[배정 요청] 409 → 목표 기관 결재 먼저 팝업(NEXT 179)
    return paCtl;
  }

  // 모든 호출은 이 함수 하나로. 실패하면 Error에 status·detail을 달아 던진다(네트워크 실패는 status 없음).
  function req(method, url, body, u, form) {
    const init = { method: method, headers: {} };
    if (u) { init.headers['X-Screen-Id'] = u.screen; init.headers['X-Button-Id'] = u.button; }
    if (form) init.body = form;
    else if (body !== undefined) { init.headers['Content-Type'] = 'application/json'; init.body = JSON.stringify(body); }
    return fetch(url, init).then(function (r) {
      return r.json().catch(function () { return {}; }).then(function (j) {
        if (!r.ok) {
          const e = new Error('http ' + r.status);
          e.status = r.status;
          e.detail = j && j.detail;
          throw e;
        }
        return j;
      });
    });
  }

  // ── 현황판·지도 상세 팝업이 쓰는 '진행 중 건' 캐시 ──
  const cache = { who: '', at: 0, rows: null, pending: null };
  const CACHE_MS = 30000;
  function invalidateCache() { cache.at = 0; cache.rows = null; cache.pending = null; }
  // → Promise<GET /preps 목록 | null(조회 실패)>. 같은 계정이면 30초 안에는 다시 받지 않는다.
  prep.fetchActives = function () {
    const who = whoNow();
    if (cache.who !== who) { cache.who = who; cache.at = 0; cache.rows = null; cache.pending = null; }
    if (cache.rows && Date.now() - cache.at < CACHE_MS) return Promise.resolve(cache.rows);
    if (cache.pending) return cache.pending;
    const p = req('GET', '/preps', undefined, ui('prep_list', 'refresh')).then(function (list) {
      const rows = Array.isArray(list) ? list : [];
      if (cache.who === who) { cache.rows = rows; cache.at = Date.now(); }
      return rows;
    }).catch(function () { return null; }).then(function (r) { cache.pending = null; return r; });
    cache.pending = p;
    return p;
  };
  prep.invalidateActives = invalidateCache;
  // 현황판·지도 상세 팝업의 [확정]이 쓰는 공용 요청. 화면 머리글(X-Screen-Id·X-Button-Id)을 싣고, 성공·실패 모두 진행 중 캐시를 비운다.
  prep.postConfirm = function (institutionId, screen) {
    return req('POST', '/preps', { institution_id: institutionId }, ui(screen, 'confirm')).then(
      function (j) { invalidateCache(); return j; },
      function (e) { invalidateCache(); throw e; });
  };

  // 관심 기관 제안 준비 시작(♥ 등록 + 시작을 한 번에, 12-07). POST /preps/watch/begin { institution_id } — 201 신규 · 200 이미 있음 · 409 RETRY·WATCH_PREP_OFF 등.
  // 화면 머리글 X-Screen-Id(map_popover|bid_notice|bid_board)·X-Button-Id watch_prep. postConfirm과 같게 진행 중 캐시를 비운다. 성공 본문에 bid_case_id.
  prep.postWatchBegin = function (institutionId, screen) {
    return req('POST', '/preps/watch/begin', { institution_id: institutionId }, ui(screen, 'watch_prep')).then(
      function (j) { invalidateCache(); return j; },
      function (e) { invalidateCache(); throw e; });
  };

  // ── 목록 ──
  function paintGate(gate) {
    el('pp-gate').innerHTML = gate ? '<p class="wf-empty">' + esc(gate.text) + '</p>' : '';
    el('pp-wrap').style.display = gate ? 'none' : '';
    const bd = el('pp-board');
    if (bd) bd.style.display = gate ? 'none' : '';
  }

  // ── 제안 준비 현황 표 ↔ 상세 전환(NEXT 102). #pp-board·prepboard.js가 없으면 옛 목록+상세 화면 그대로. ──
  function boardOn() { return !!(root.prepboard && root.prepboard.show && el('pp-board')); }
  // 맨 위 제목·안내(#pb-title·#pb-hint): 이력으로 연 상세는 이력용 문구, 그 밖에는 원래 문구(qa P2-2, 12-14)
  prep.HEAD = { title: '제안 준비 현황', hint: '— 제안 확정한 기관의 준비 진행을 칸마다 봅니다. 담당 기관의 칸을 눌러 체크하세요.', histHint: '— 이력 화면입니다. 읽기만 가능합니다.' };
  prep.headTitleFor = function (history, name) {
    if (!history) return prep.HEAD.title;
    return (history === ((root.nav && root.nav.PROPOSAL_CHECK_ID) || 'soon:최종 확인·제출') ? '제안서 작업이력' : '제안 준비이력') + (name ? ' — ' + name : '');
  };
  function paintHead(view) {
    const t = el('pb-title'), h = el('pb-hint');
    if (!t) return;
    const hist = S.history && S.view === 'case' ? S.history : '';
    const name = hist ? (str(view && view.institution_name) || str(caseName())) : '';
    t.textContent = prep.headTitleFor(hist, name);
    if (h) h.textContent = hist ? prep.HEAD.histHint : prep.HEAD.hint;
  }
  function showView() {
    paintHead(null);
    const bo = boardOn();
    const inCase = !bo || S.view === 'case';
    if (bo) el('pp-board').hidden = inCase;
    el('pp-wrap').hidden = !inCase;
    const list = el('pp-list'); if (list) list.hidden = bo;      // 표가 있으면 왼쪽 목록은 쓰지 않는다
    const bk = el('pp-back'); if (bk) { bk.hidden = !bo; bk.textContent = S.history ? (S.history === root.nav.PROPOSAL_CHECK_ID ? '← 제안서 작업이력으로' : '← 제안 준비이력으로') : S.direct ? '← 작업함으로' : '← 제안 준비 현황으로'; }
  }
  function toBoardState() {
    S.view = 'board'; S.fromBoard = false; S.selected = ''; S.detail = null; S.seq = ++reqSeq; S.confirm = null; S.nbSeen = ''; S.boardName = ''; S.history = '';
    resetSteps(null);
  }
  // 건을 새로 열 때: 표가 넘긴 줄이 있으면 그것으로, 없으면 상세를 받은 뒤 loadBoardRow가 채운다.
  function resetSteps(bd) {
    S.board = bd && bd.row ? { row: bd.row, marks: Array.isArray(bd.marks) ? bd.marks : [], scope: str(bd.scope) } : null;
    S.boardLoading = false; S.boardSeq = ++reqSeq; S.stepIdx = -1; S.stepAuto = true; S.markBusy = {}; S.live = '';
    S.sum = null; S.foldOpen = {}; S.wrShut = {}; S.res = null; S.sc = null; S.pd = null; S.sub = null; S.pt = null; S.pto = null; S.cer = null;   // 3단계 펼침 내용(기관 정보 요약 응답)·다시 편 과제 / 제안서 작성 1단계 제출 마감일(12-07)
    S.mat = null;                    // 7단계 이사회 자료
    dropScript();                   // 7단계 발표 대본 입력값 — 이 건의 상세를 떠나면 비운다(화면 메모리에만 있다)
    dropSd();                       // 제출서류 단계의 목록·열린 창(단계 id SUBMIT_DOCS) — 이 건을 떠나면 비운다
    dropBoardDraft();
    clearTimeout(S.st.holdWarningTimer);
    S.st = freshSt();                // 5·6·7단계 구획 기억·저장 중·오류(시험이 보는 S.mat→dropScript 줄 순서를 깨지 않게 맨 끝에 둔다)
  }
  function boardHooks() {
    const role = myRole();
    return { req: req, roleLabel: root.roles ? root.roles.roleLabel(role) : role, openCase: enterCase,
             openMap: function () { goNav('board'); } };   // 이름은 옛 것 — 이제 입찰 현황판으로 간다(제안 확정은 현황판에서만)
  }
  // 표의 기관 이름 → 같은 자리에서 상세. 상세를 여는 요청의 화면 이름은 prep_dashboard.
  function enterCase(bid, name, bd) {
    if (root.prepboard && root.prepboard.leave) root.prepboard.leave();
    S.view = 'case'; S.fromBoard = true; S.history = ''; S.selected = String(bid); S.nbSeen = ''; S.tab = 'active'; S.query = ''; S.detail = null;
    S.boardName = typeof name === 'string' ? name : '';
    resetSteps(bd);
    S.modal = null; S.confirm = null; S.showVoid = false; S.focusTitle = true;
    clearQueryBox();
    clearNotices();
    showView();
    // 표에서 연 상세는 숨은 왼쪽 목록이 필요 없다 — GET /preps(prep_list/refresh)를 보내지 않는다(qa P3-7).
    if (!boardOn()) loadList();
    loadDetail(S.selected, { popup: true });
  }
  // [← 제안 준비 현황으로] — 거르기·스크롤은 prepboard가 간직하고, 표는 다시 불러온다(상세에서 과제를 체크하면 자동 칸이 바뀐다).
  function backToBoard() {
    if (S.history) { const h = S.history; toBoardState(); if (root.app && root.app.openNavItem) root.app.openNavItem(h); return; }   // 이력 화면에서 연 상세는 그 이력 화면으로 돌아간다
    if (S.direct) { if (root.app && root.app.openNavItem) root.app.openNavItem('tasks'); return; }   // 담당 건 진입자(전산·디자이너)에게는 현황 표 권한이 없다
    const bid = S.selected;
    if (S.nb) closeNobid(false);
    toBoardState();
    invalidateCache();
    clearNotices();
    showView();
    root.prepboard.show(boardHooks(), { reload: true, focusBid: bid });
  }
  function paintTabs() {
    const n = prep.tabCounts(S.rows);
    el('pp-tabs').innerHTML = prep.TABS.map(function (t) {
      return '<button type="button" role="tab" id="pp-tab-' + t.key + '" data-tab="' + t.key + '">' + esc(t.label) + ' ' + n[t.key] + '</button>';
    }).join('');
    markTabs();
  }
  function markTabs() {
    prep.TABS.forEach(function (t) {
      const b = el('pp-tab-' + t.key);
      if (!b) return;
      b.className = t.key === S.tab ? 'on' : '';
      b.setAttribute('aria-selected', t.key === S.tab ? 'true' : 'false');
    });
  }
  function paintList() {
    const box = el('pp-items');
    box.setAttribute('aria-busy', S.listState === 'loading' ? 'true' : 'false');
    if (S.listState === 'loading') { box.innerHTML = '<p class="wf-empty">' + esc(T.loading) + '</p>'; el('pp-count').textContent = ''; return; }
    if (S.listState === 'err') {
      box.innerHTML = '<p class="wf-empty">' + esc(T.listErr) + '</p><button type="button" id="pp-retry-list">' + esc(T.retry) + '</button>';
      el('pp-count').textContent = '';
      return;
    }
    paintTabs();
    const rows = prep.filterRows(S.rows, S.tab, S.query);
    el('pp-count').textContent = prep.countText(rows.length);
    if (rows.length) { box.innerHTML = prep.itemsHtml(rows, S.selected); return; }
    const noQuery = !S.query.trim();
    box.innerHTML = '<p class="wf-empty">' + esc(prep.emptyText(S.tab, S.query)) + '</p>' +
      (S.tab === 'active' && noQuery ? '<button type="button" data-act="open-map">' + esc(T.openMap) + '</button>' : '');
  }
  function markSelected() {
    Array.prototype.forEach.call(el('pp-items').querySelectorAll('.tm-item'), function (b) {
      if (b.getAttribute('data-id') === S.selected) b.setAttribute('aria-current', 'true'); else b.removeAttribute('aria-current');
    });
  }
  function rowOf(id) { return S.rows.filter(function (r) { return r.id === id; })[0] || null; }
  // 제목·모달 이름: 목록 행이 있으면 그 이름, 표에서 연 상세는 표가 넘긴 이름(S.boardName).
  function caseName() { const row = rowOf(S.selected); return row ? row.name : S.boardName; }
  // 표에서 연 상세는 쓰기 뒤에도 GET /preps를 생략한다(qa P3-a). 지도·현황판·옛 화면은 그대로 목록을 다시 읽는다.
  function reloadList() { if (!S.fromBoard) loadList(); }

  function loadList() {
    const token = S.listSeq = ++reqSeq;
    return req('GET', '/preps', undefined, ui('prep_list', 'refresh')).then(function (list) {
      if (token !== S.listSeq) return;
      S.rows = prep.listRows(list);
      S.listState = 'ok';
      cache.who = whoNow(); cache.rows = Array.isArray(list) ? list : []; cache.at = Date.now();
      const sel = rowOf(S.selected);
      if (sel) S.tab = sel.closed ? 'closed' : 'active';      // 선택한 건이 있는 탭을 보인다
      paintList();
    }).catch(function (e) {
      if (token !== S.listSeq) return;
      S.listState = 'err';
      if (e && e.status === 401) paintGate({ text: T.login });
      paintList();
    });
  }

  // ── 상세 ──
  function setFlash(text) { el('pp-flash').textContent = text || ''; }
  function setPerr(text) { el('pp-perr').textContent = text || ''; }
  function clearNotices() { setFlash(''); setPerr(''); if (S) S.finNotify = ''; }   // 팀장 알림 띠(탈락 마무리 12-13)도 다음 저장·건을 떠날 때 함께 사라진다

  function dropBoardDraft() { S.boardDraft = null; S.draftDomKey = ''; }
  function paintCase() {
    const box = el('pp-case');
    const d = S.detail;
    S.boardDraft = prep.takeBoardDraft(el, S.draftDomKey, S.boardDraft);   // 화면을 갈아 끼우기 전에 담는다
    if (!S.selected || !d) {
      skel.sync(box, false);
      box.innerHTML = '<h2 id="pp-case-title" class="sr-only" tabindex="-1">제안 준비 현황</h2><p class="wf-empty">' + esc(T.pick) + '</p>';
      return;
    }
    if (d.loading) {   // 스켈레톤(12-16): 기관 이름·구간 이름은 진짜 글자, 값 자리만 막대. 낭독 문구는 틀 바깥(skel.sync), 8초 넘으면 상단 띠(상세 gate)
      skel.sync(box, true, '제안 준비 상세');
      const ptk = root.preptask;
      box.innerHTML = ptk && ptk.caseSkeletonHtml ? ptk.caseSkeletonHtml(caseName())
        : '<h2 id="pp-case-title" class="tm-title" tabindex="-1">' + esc(caseName()) + '</h2><div class="sk-list" aria-hidden="true">' + skel.line(0.6, 0) + '</div>';
      return;
    }
    skel.sync(box, false);
    if (d.err) {
      const st = d.err.status;
      if (st === 401) { paintGate({ text: T.login }); return; }
      box.innerHTML = '<h2 id="pp-case-title" class="tm-title" tabindex="-1">' + esc(caseName()) + '</h2>' + (st === 404
        ? '<p class="wf-empty">' + esc(T.noView) + '</p>'
        : '<p class="wf-empty">' + esc(T.detailErr) + '</p><button type="button" id="pp-retry-detail">' + esc(T.retry) + '</button>');
      return;
    }
    const model = { view: d.view, history: d.history, attach: d.attach, role: myRole(), meEmp: myEmp(), fromHistory: !!S.history,
      confirm: S.confirm, uploading: S.uploading, showVoid: S.showVoid, withdrawing: S.withdrawing, revOff: !!S.revOff, coeditOff: !!S.coeditOff,
      canNotice: nbCanNotice(prep.nobidOf(d.view)), finNotify: S.finNotify === S.selected && !!S.selected };
    const pt = root.preptask;
    if (pt && pt.caseHtml) {   // 구간·단계 한 화면(NEXT 113 2단계)
      const bd = S.board || {};
      model.row = bd.row || null; model.marks = bd.marks || []; model.rowState = S.boardLoading ? 'loading' : 'none';
      const ni = noticeInfo(d.view, model.row);   // 입찰공고확인 판정을 그 줄에 적는다 — '지금 할 단계'보다 먼저
      model.access = d.access || null; model.pa = S.pa || null;   // 제안서 담당자 가리기(12-07): 가려진 구간의 내용은 caseHtml이 아예 그리지 않는다
      model.sub = S.sub && S.sub.bid === S.selected ? S.sub : null;   // 3단계 아래 [제출] 상자의 누르는 중·부족한 과정(12-07)
      model.reopen = S.reopen && S.reopen.bid === S.selected ? S.reopen : null;
      model.pd = pdNow();
      model.ptSave = ptNow();   // 4단계 발표 일시·장소 저장 중·오류(12-11)
      model.pto = S.pto && S.pto.bid === S.selected ? S.pto : null;   // 4단계 PT 담당자 상태·오류 줄(12-20, proposalaccess.js가 채운다)
      const setP4Facts = function () {
        if (d.view && typeof d.view === 'object' && pt.prep4Facts) {   // 제안서 작성 4단계의 끝남 판정에 쓰는 사실(12-07) — 단계 목록·구간 숫자보다 먼저
          d.view.prep4 = pt.prep4Facts(d.view, { pa: S.pa, pd: model.pd, sd: sdNow(), row: model.row, marks: model.marks, attach: d.attach });
        }
      };
      setP4Facts();
      if (S.stepIdx < 0) S.stepIdx = pt.defaultIdx(d.view, model.row, model.marks);
      if (root.proposalaccess && S.stepAuto) S.stepIdx = model.access
        ? root.proposalaccess.accessibleIdx(pt, S.stepIdx, model.access, d.view, model.row, model.marks)
        : root.proposalaccess.accessFallbackIdx(pt, S.stepIdx, d.view, model.row, model.marks);   // 처음 보일 단계가 가려진 구간이면 열린 구간으로(직접 고른 단계는 그대로)
      model.idx = S.stepIdx; model.markBusy = S.markBusy;
      const PAX = root.proposalaccess;
      const paVeil = !!(PAX && ((model.access && (PAX.level(model.access, pt.phaseOf(S.stepIdx)) === 'NONE' || PAX.noneAll(model.access))) || (!model.access && PAX.grantVeil && PAX.grantVeil(d.view, pt.phaseOf(S.stepIdx)))));
      const curStep = pt.STEPS[pt.clampIdx(S.stepIdx)];
      if (!pdNow() && prep.wantPlanDue(d.view, curStep.id, model.access)) {   // 제안서 작성 1단계 제출 마감일(12-07 qa P2-3) — 1단계를 실제로 연 때만, 같은 건은 이미 받은 값을 쓴다
        loadPlanDue(S.selected);
        model.pd = pdNow(); setP4Facts();
      }
      const lockedStep = !!(pt.stepLocked && pt.stepLocked(d.view, S.stepIdx));   // 잠긴 단계의 첨부는 올리기·삭제 없이 내려받기만(발표 단계는 잠그지 않는다)
      const filesOf = function (kind, o) {   // 첨부 목록을 받았을 때만(담당자 지정 뒤, 볼 수 있는 사람)
        if (!Array.isArray(d.attach)) return '';
        return prep.filesHtml(Object.assign({ rows: d.attach, viewer: (d.view && d.view.viewer) || {}, meEmp: myEmp(), role: myRole(), stateCd: d.view.state_cd,
          uploading: S.uploading, showVoid: false, task: kind, locked: lockedStep, revOff: !!S.revOff, coeditOff: !!S.coeditOff }, o));
      };
      if (curStep.kind === 'notice') {
        const vwr = (d.view && d.view.viewer) || {};
        const nFiles = Array.isArray(d.attach) ? d.attach.filter(function (r) { return r && r.valid && r.task_cd === 'NOTICE'; }).length : 0;
        const cell = model.row && model.row.cells && model.row.cells.NOTICE_CHECK ? model.row.cells.NOTICE_CHECK : {};
        model.notice = { state: ni.state, gaps: ni.gaps, html: ni.build ? ni.build() : '',
          checks: pt.noticeChecks ? pt.noticeChecks(ni.ns || null, str(cell.notice_status_cd), { known: Array.isArray(d.attach), n: nFiles }, { canUpload: !!vwr.can_upload && !lockedStep }, ni.inst) : [] };
        // 기관장 '미확인' 판정에 headcard의 조회 결과가 필요하다 — 3단계와 같은 한 기관 조회를 2단계에서도 한 번 시작한다(같은 기관이면 다시 읽지 않는다)
        try {
          const hcm = root.headcard, hid = str(d.view && d.view.institution_id);
          if (prep.wantInstExtras(d.view) && hcm && hcm.gate && hcm.ensure && hid && !hcm.gate({ institutionId: hid }, hcEnv())) hcm.ensure(hid, repaintKeep, myEmp());
        } catch (e) { /* 기관장 조회 실패는 판정에서 '모름'으로 둔다 */ }
        model.noticeFiles = filesOf('NOTICE', { title: '', hint: pt.T.noticeFilesHint, empty: pt.T.noticeFilesEmpty });
      }
      if (curStep.id === 'INST_ANALYSIS') { model.docs = stepDocs(d.view); model.foldOpen = S.foldOpen; model.scoring = stepScoring(d); }
      if (curStep.id === 'BOARD_DOC') model.board = stepBoard();
      if (curStep.id === 'BOARD_DOC') model.script = S.script && S.script.bid === S.selected ? { line: S.script.line, err: S.script.err } : null;   // [대본 Word 만들기…] 결과 줄
      if (curStep.id === 'BOARD_DOC') model.addFiles = filesOf('BOARD_ADD', { title: '', hint: pt.T.addFilesHint, empty: pt.T.addFilesEmpty });
      if (curStep.id === 'BOARD_DOC') model.resFiles = filesOf('BOARD_RES',{ title: '', hint: pt.T.resFilesHint, empty: pt.T.resFilesEmpty });
      if (pt.stageKind && pt.stageKind(curStep)) {   // 5·6·7단계(NEXT 143 단계 5): 구획 기억·저장 중·오류, 위원회 자료·결과 문서 표
        model.stUi = S.st;
        if (pt.stageKind(curStep) === 'COMMITTEE') { const sn = stageNow(); if (sn) shSeenSync(sn); }   // 승인안 항목을 처음 그리는 이 시점의 메모 번호를 '본 번호'로(목록을 다시 받아도 올리지 않는다 — 사용자 12-06)
        if (pt.stageKind(curStep) && pt.dateDraftDirty) {   // (위원회·이사회 12-07) 접힌 구획 1 머리의 '저장하지 않은 변경 있음'(사용자 12-06) — 방금 담은 날짜 초안으로 판정
          const sn2 = stageNow(), dk = S.selected + '|' + curStep.id;
          S.st.dateDirty = {};
          S.st.dateDirty[curStep.cd] = !!sn2 && !!S.boardDraft && S.boardDraft.key === dk && pt.dateDraftDirty(pt.planDate(sn2.s, sn2.st), S.boardDraft.vals);
        }
        const cf = pt.COMMITTEE_FILES && pt.COMMITTEE_FILES[curStep.id];
        if (cf) {
          model.cmDoc = filesOf(cf.doc, { title: '', hint: prep.T.fileHint });
          model.cmRes = filesOf(cf.res, { title: '', hint: prep.T.fileHint });
        }
      }
      if (curStep.id === 'PREP_WRITE' && !paVeil) model.submitDocs = stepSubmitDocs();   // 제출서류 목록(GET …/prep/submit-docs) — 제안서 및 서류 단계(옛 SUBMIT_DOCS)를 처음 열 때 한 번 받는다
      if (curStep.id === 'PREP_WRITE' || curStep.id === 'AGREE_LEGAL') model.wrShut = S.wrShut;   // 8-a·7-a 항목별 접힘
      if (curStep.id === 'AGREE_LEGAL') model.agreeFiles = filesOf('AGREE_DOC', { title: '', hint: prep.T.fileHint });   // 협약 자료(선택)
      if (curStep.id === 'CEREMONY') model.cerSave = cerNow();   // 7-b 협약식 일시·장소 저장 중·오류
      if (curStep.id === 'PREP_APPR') model.apprFiles = filesOf(pt.PREP4.apprKind, { title: '', hint: prep.T.fileHint });   // 제안서 품의 자료(PROP_APPR) 목록·올리기
      if (curStep.id === 'PT') {   // 제안발표(PT) 발표 자료 두 칸(12-11 A안): 발표용 제안서 PT_DOC · 발표 스크립트 PT_SCRIPT
        model.ptDocFiles = filesOf('PT_DOC', { title: '', hint: prep.T.ptFileHint });
        model.ptScriptFiles = filesOf('PT_SCRIPT', { title: '', hint: prep.T.ptFileHint });
      }
      box.innerHTML = pt.caseHtml(model);
      paintHead(d.view);
      S.draftDomKey = S.selected + '|' + curStep.id;
      S.boardDraft = prep.putBoardDraft(el, S.draftDomKey, S.boardDraft);
      syncTbd();
      syncDateDirty();   // 되살린 날짜 초안이 저장값과 다르면 [저장] 강조를 다시 건다(사용자 12-06)
      syncPtDirty();     // 4단계 발표 일시·장소 초안도 같게(12-11)
      syncCerDirty();    // 협약식 일시·장소 초안(12-11)
      if (model.access && root.proposalaccess) root.proposalaccess.afterPaint(box, model.access, pt.phaseOf(S.stepIdx), d.view);   // 열람 허가(READ) 구간은 입력·저장 단추를 없앤다(서버가 허용한 담당 배정 단추는 남긴다)
      if (root.proposalaccess && root.proposalaccess.afterPaintGrant) root.proposalaccess.afterPaintGrant(box, d.view, model.access, !!S.history);   // 허가로 연 상세·이력 화면에서 연 상세는 전 구간 읽기 전용
      // 이력 화면의 상세(12-14): ①이사회 자료 ③메모는 읽기 전용으로 그대로 보인다(위 afterPaintGrant 가 쓰기 단추를 모두 지운다). ②회의록은 이 화면에서 그리지도 부르지도 않는다(규칙 25행).
      if (S.live) { const lv = el('ts-live'); if (lv) lv.textContent = paVeil ? '' : S.live; S.live = ''; }   // 가려진 구간은 단계 이름·상태를 읽어 주지 않는다
    } else {
      box.innerHTML = prep.caseHtml(model);
    }
    afterPaint();
  }
  // 다시 그린 뒤 포커스: 확인 줄이 열렸으면 안전한 쪽(취소) 버튼, 아니면 요청된 자리.
  function afterPaint() {
    const box = el('pp-case');
    if (S.focusTitle) { S.focusTitle = false; const t = el('pp-case-title'); if (t) t.focus(); return; }
    if (S.confirm) { const f = box.querySelector('[data-first="1"]'); if (f) f.focus(); return; }
    if (S.refocus) {
      const sel = S.refocus;
      S.refocus = '';
      let t = null;
      try { t = box.querySelector(sel); } catch (e) { t = null; }
      if (!t) t = el('pp-case-title');
      if (t) t.focus();
    }
  }

  // ── 구간·단계 화면: 단계 고르기·표의 그 줄 받기·칸 체크 ──
  function stepCtx() {
    const d = S.detail, bd = S.board || {};
    return root.preptask && d && d.view ? { pt: root.preptask, v: d.view, row: bd.row || null, marks: bd.marks || [] } : null;
  }
  // 비동기 응답으로 다시 그릴 때: 지금 포커스가 놓인 단추를 다시 찾아 준다(다시 그리면 단추가 새로 만들어진다).
  function focusKey() {
    const a = document.activeElement, box = el('pp-case');
    if (!a || !box || !box.contains(a) || !a.getAttribute) return '';
    if (a.id) return '#' + a.id;
    if (a.classList && a.classList.contains('ts-step')) return '.ts-step[data-i="' + a.getAttribute('data-i') + '"]';
    if (a.classList && a.classList.contains('sd-row') && /^\d+$/.test(a.getAttribute('data-item') || '')) return 'tr.sd-row[data-item="' + a.getAttribute('data-item') + '"]';   // 제출서류 표의 줄
    const act = a.getAttribute('data-act');
    if (!act) return '';
    let sel = '[data-act="' + act + '"]';
    ['data-col', 'data-mk', 'data-task', 'data-ph', 'data-attach', 'data-grp', 'data-item', 'data-where', 'data-emp', 'data-req'].forEach(function (k) {
      const val = a.getAttribute(k);
      if (val && /^[\w:.-]+$/.test(val)) sel += '[' + k + '="' + val + '"]';
    });
    return sel;
  }
  function repaintKeep() {
    if (!S.detail || S.detail.loading || S.detail.err) return;
    if (!S.refocus && !S.focusTitle && !S.confirm) S.refocus = focusKey();
    paintCase();
  }
  function selectStep(i, refocus) {
    const c = stepCtx();
    if (!c || !(i >= 0 && i < c.pt.STEPS.length)) return;
    S.stepIdx = i; S.stepAuto = false; S.confirm = null;
    if (c.pt.STEPS[i].id === 'PREP_WRITE' && S.sd && (S.sd.state === 'ok' || S.sd.state === 'err')) {   // 다시 들어오면 목록을 새로 받는다(다른 담당자가 바꿨거나 앞서 불러오기가 실패했을 수 있다)
      if (S.sd.state === 'err') S.sd.state = 'loading';
      loadSd(S.sd);
    }
    S.refocus = refocus || '.ts-step[data-i="' + i + '"]';
    S.live = c.pt.liveText(c.v, c.row, c.marks, i);
    paintCase();
  }
  // 2단계 입찰공고확인(사용자 11-25): 기관정보 팝업과 같은 내용을 읽기 전용으로 보이고, 누락·미확인이 없으면 완료로 본다.
  // 판정은 표의 그 줄 NOTICE_CHECK 칸에 notice_ok로 적는다(preptask.stepState가 읽는다). 기관 자료를 못 찾으면 판정하지 않는다.
  // 기관 정보의 금고 은행·약정 기간·기관장이 팝업에서 '미확인'으로 보이는가 → { bank, term, chief } 각각 true(값 있음)·false(미확인)·undefined(아직 모름).
  // 기준은 dashboard.paneParts의 빈 값 판정과 같다: 은행 = KB 수집·KB_NEXT 현재 은행·행안부 현황·레코드 bank 중 하나라도 있으면 값 있음,
  // 약정 기간 = dash.termLine의 한 줄에 '미확인' 칩이 있으면 미확인, 기관장 = headcard가 이 기관을 불러와 확정 기관장이 없다고 답했을 때만 미확인(불러오기 전·실패는 모름).
  function instFacts(rec, D, today, instId, bv, BCm) {
    const f = { bank: undefined, term: undefined, chief: undefined };
    try {
      const kb = D.kbEntry ? D.kbEntry(rec, root.KB_VERIFIED) : null, nx = D.kbEntry ? D.kbEntry(rec, root.KB_NEXT) : null;
      const lofin = !kb && !nx && D.lofinLines ? D.lofinLines(rec, root.LOFIN_2026, today) : [];
      // 직접 입력 약정(bankcontract.view의 lines) — 지도 팝업(paneParts)이 쓰는 값과 같다. 약정 응답이 아직 오는 중이면 '모름'.
      const bcm = BCm || root.bankcontract;
      const lines = bv && bv.st === 'ok' && bv.data && Array.isArray(bv.data.lines) ? bv.data.lines : [];
      const g = bcm && bcm.group ? bcm.group(lines) : { cur: [], fut: [], past: [] };
      const direct = g.cur.concat(g.fut, g.past).filter(function (l) { return l && str(l.bank_name).trim(); });
      const waiting = !!(bv && bv.st !== 'ok' && bv.st !== 'error' && bv.st !== 'denied');
      f.bank = !!(kb || (nx && nx.now) || lofin.length || str(rec.bank).trim() || direct.length);
      if (!f.bank && waiting) f.bank = undefined;
      if (D.termLine) {
        const live = lofin.filter(function (l) { return !l.expired; });
        const periods = g.cur.length
          ? g.cur.map(function (l) { const u = l.term_state === 'UNKNOWN'; return { from: u ? '' : (l.term_from || ''), to: u ? '' : (l.term_to || '') }; })
          : live.map(function (l) { return { from: l.start || '', to: l.end || '' }; });
        const tl = D.termLine(periods, rec.term, rec.contractExpiry);
        f.term = !(tl.same && tl.html.indexOf('pop-unk') >= 0);
        if (!f.term && waiting) f.term = undefined;
      }
    } catch (e) { f.bank = undefined; f.term = undefined; }
    try {
      const hv = root.headcard && root.headcard.view ? root.headcard.view() : null;
      if (hv && str(hv.instId) === instId) f.chief = hv.status === 'ok' ? true : hv.status === 'none' ? false : undefined;
    } catch (e) { f.chief = undefined; }
    return f;
  }
  prep.instFacts = instFacts;
  function noticeInfo(v, row) {
    const D = root.dashboard, pt = root.preptask;
    let out = { state: 'none', gaps: [], build: null };
    try {
      const id = str(v && v.institution_id);
      const list = D && D.util && D.util.dataList ? D.util.dataList() : [];
      const rec = id ? list.filter(function (r) { return String(r.institutionId || '') === id; })[0] : null;
      if (rec && D.itemForRec && D.paneParts && pt && pt.noticeGaps) {
        const today = D.util.todayDate ? D.util.todayDate() : logic.todayDate();
        const it = D.itemForRec(rec, today);
        const nr = root.noticerec;
        if (nr && nr.ensure) nr.ensure();
        const snap = nr && nr.snap ? nr.snap() : null;
        const bcm = root.bankcontract;
        const bv = bcm && bcm.view ? bcm.view(id) : null;   // 기관이 바뀌면 한 번 받아 온다(받으면 notify)
        if (bcm && bcm.onChange && !S.bcSub) {   // 약정 응답이 오면 2단계를 다시 그린다(한 번만 구독, 2단계 본문을 보고 있을 때만 그린다)
          S.bcSub = true;
          bcm.onChange(function () {
            const st = pt.STEPS[pt.clampIdx(S.stepIdx)];
            if (S.detail && st && st.kind === 'notice' && el('pp-case')) repaintKeep();
          });
        }
        let ns = null;
        try { ns = root.logic && root.logic.noticeState ? root.logic.noticeState(rec, today) : null; } catch (e) { ns = null; }
        out = { state: 'ok', ns: ns, inst: instFacts(rec, D, today, id, bv),
          gaps: pt.noticeGaps(it, { hasLink: !!(D.noticeLink && D.noticeLink(rec)), unhandled: !!(snap && D.isUnhandled && D.isUnhandled(it, snap)) }),
          build: function () {
            try {
              const hcm = root.headcard;
              const p = D.paneParts(it, { readOnly: true, today: today,
                bank: bv && D.lockBank ? D.lockBank(bv) : bv,
                headHtml: hcm && hcm.paneSection ? hcm.paneSection(rec, hcEnv()) : undefined });   // 기관장 절: 값이 있으면 카드, 자리표시는 값이 없을 때만
              // 읽기 전용: 단추는 걷고, 다른 화면의 같은 id와 겹치지 않게 id도 뺀다
              return (str(p.sub) + str(p.rest)).replace(/<button\b[\s\S]*?<\/button>/g, '').replace(/\s(?:id|aria-labelledby|aria-describedby)="[^"]*"/g, '');
            } catch (e) { return ''; }
          } };
      }
    } catch (e) { out = { state: 'none', gaps: [], build: null }; }
    if (row) {
      row.cells = row.cells || {};
      const cell = Object.assign({}, row.cells.NOTICE_CHECK);
      if (out.state === 'ok') cell.notice_ok = out.gaps.length === 0; else delete cell.notice_ok;
      row.cells.NOTICE_CHECK = cell;
    }
    return out;
  }
  // 3단계 기관 정보 분석(펼침형, 사용자 11-25): 과제 내용을 본문에 펼친다.
  //   T1 기관 정보 요약 = 양식 응답(GET …/prep/forms/INST_SUMMARY)을 읽기용 표로, [수정하기] = 양식 작성 창(instsummary.js).
  //   T2 기관장 프로필 = 기관정보의 기관장 카드(headcard.js) 그대로, [수정하기] = 그 카드의 편집 창.
  function hcEnv() {
    const D = root.dashboard;
    const v = (S.detail && S.detail.view) || {};
    return { serverMode: root.store.isServerMode(), hasEmp: !!myEmp(), role: myRole(), emp: myEmp(),
             today: D && D.util && D.util.todayDate ? D.util.todayDate() : logic.todayDate(), repaint: repaintKeep, instName: str(v.institution_name) };
  }
  function loadSummary(id) {
    const mine = S.sum = { state: 'loading', view: null };
    req('GET', base(id) + '/forms/INST_SUMMARY', undefined, ui('prep_form', 'form_open')).then(function (view) {
      if (S.sum !== mine || S.selected !== id) return;
      mine.state = 'ok'; mine.view = view;
      repaintKeep();
    }).catch(function () {
      if (S.sum !== mine || S.selected !== id) return;
      mine.state = 'err';
      repaintKeep();
    });
  }
  // 3단계 선정 평가표: 올려 둔 공고 원본에서 서버가 글자 그대로 옮겨 온 표(GET …/prep/notice-scoring). S.sc = { state, data }
  function loadScoring(id) {
    const mine = S.sc = { state: 'loading', data: null };
    req('GET', base(id) + '/notice-scoring', undefined, ui('prep_detail', 'scoring_read')).then(function (data) {
      if (S.sc !== mine || S.selected !== id) return;
      mine.state = 'ok'; mine.data = data;
      repaintKeep();
    }).catch(function () {
      if (S.sc !== mine || S.selected !== id) return;
      mine.state = 'err';
      repaintKeep();
    });
  }
  function stepScoring(d) {
    if (!Array.isArray(d.attach)) return { state: 'hidden' };   // 첨부를 볼 수 없는 사람·담당자 지정 전
    if (!S.sc && S.selected) loadScoring(S.selected);
    return S.sc || { state: 'loading' };
  }
  function stepDocs(v) {
    const pt = root.preptask, hc = root.headcard;
    const docs = {};
    const has = function (cd) { return (v.tasks || []).some(function (t) { return t && t.task_cd === cd && (t.state === 'TODO' || t.state === 'DONE'); }); };
    const extras = prep.wantInstExtras(v);   // 담당자·열람 허가자는 양식·기관장 카드가 막혀 있다 — 부르지 않고 '불러오지 못함' 줄로 둔다
    if (has('T1') && !extras) docs.T1 = { state: 'err', html: '', empty: false };
    else if (has('T1')) {
      if (!S.sum && S.selected) loadSummary(S.selected);
      const sm = S.sum || { state: 'loading' };
      // 아직 한 번도 저장하지 않았으면(판 0) 단추 이름이 [작성하기]다(사용자 11-25)
      docs.T1 = { state: sm.state, html: sm.state === 'ok' && pt.summaryHtml ? pt.summaryHtml(sm.view) : '', empty: sm.state === 'ok' && !(Number(sm.view && sm.view.cur_ver) > 0), confirmed: sm.state === 'ok' && !!(sm.view && sm.view.confirmed) };
    }
    if (has('T2')) {
      const id = str(v.institution_id);
      let html = '';
      try { html = extras && hc && hc.paneSection && id ? hc.paneSection({ institutionId: id }, hcEnv()) : ''; } catch (e) { html = ''; }
      docs.T2 = { state: html ? 'ok' : 'err', html: html };
    }
    return docs;
  }
  function onDocEdit(cd, btn) {
    const id = S.selected;
    const v = (S.detail && S.detail.view) || {};
    if (!id) return;
    if (cd === 'T1') {
      if (!root.instSummary || !root.instSummary.open) { setPerr('기관 선정 입찰참여 관련 요약 양식을 열 수 없습니다. 화면을 새로 고친 뒤 다시 하세요.'); return; }
      root.instSummary.open({
        bidCaseId: id, instName: str(v.institution_name) || caseName(), opener: btn,
        restoreFallback: function () { return el('pp-case-title'); },
        onClosed: function () { if (S.selected === id) { S.sum = null; repaintKeep(); } },   // 닫으면 본문 내용을 다시 읽는다(저장만 하고 닫은 경우도 반영)
      });
    } else if (cd === 'T2') {
      const hc = root.headcard;
      if (!hc || !hc.onPaneClick) return;
      const st = hc.view ? hc.view().status : '';
      hc.onPaneClick(st === 'none' ? 'add-head' : 'edit', hcEnv);
    }
  }
  // ── 4·7단계: 수익성 분석표 → 이사회 자료(사용자 11-25) ──
  //   4단계에서 수익성 분석표(xlsx)를 올리면 그 기관의 이사회 자료 초안을 자동으로 만든다: 자료가 없으면 만들고 → 엑셀을 양식에 채우고 → 버전으로 저장.
  //   모두 '이사회 자료 작성' 화면이 쓰는 서버 주소·함수(board-write.js·board-material.js) 그대로다. 표별 확인·제출은 7단계에서 그 화면으로 가서 한다.
  //   실패해도 올린 파일은 그대로다 — 알림만 하고 7단계에서 직접 올리게 한다.
  function bfetch(url, init) { return fetch(url, init); }
  function matOfCase(id, via) {   // → Promise<{ ok, item|null }> — 이 건의 이사회 자료(여러 해면 가장 최근 해). via = 자동 초안의 화면·버튼(없으면 목록 화면 값)
    const mat = root.boardMat;
    return mat.loadList(bfetch, {}, via).then(function (r) {
      if (!r.ok) return { ok: false, item: null };
      const mine = r.items.filter(function (i) { return str(i.bid_case_id) === id; }).sort(function (a, b) { return Number(b.year) - Number(a.year); });
      return { ok: true, item: mine[0] || null };
    });
  }
  function autoBoardDraft(id, file) {   // → Promise<{ kind: 'skip'|'saved'|'same'|'locked'|'fail', snapNo }>
    const bw = root.boardWrite, mat = root.boardMat;
    if (!bw || !mat || !bw.buildState || !mat.loadList || !/\.xlsx$/i.test(str(file && file.name))) return Promise.resolve({ kind: 'skip' });
    const fail = { kind: 'fail' };
    const AUTO = ui('prep_detail', 'profit_upload');   // 감사에 '사전준비 상세 › 수익성 분석표 올리기'로 남긴다(NEXT 121 N2 — 누르지 않은 이사회 자료 화면 이름을 쓰지 않는다)
    return matOfCase(id, AUTO).then(function (f) {
      if (!f.ok) return fail;
      if (f.item) return f.item.material_id;
      return mat.createMaterial(bfetch, { bidCaseId: id, year: new Date().getFullYear() }, AUTO).then(function (c) {
        return c.ok ? c.material.material_id : c.exists ? c.materialId : null;
      });
    }).then(function (mid) {
      if (mid == null || mid === fail) return fail;
      return mat.loadMaterial(bfetch, mid, AUTO.screen, AUTO.button).then(function (r) {
        if (!r.ok) return fail;
        const d = r.material;
        if (str(d.status_cd) !== 'DRAFT' && str(d.status_cd) !== 'PREP') return { kind: 'locked' };   // 제출·확정된 자료는 건드리지 않는다
        return bw.upload(bfetch, str(d.form_id) || 'default_doc', d.form_version, file, null, id).then(function (x) {
          if (!x.ok || !x.body || !Array.isArray(x.body.tables)) return fail;
          const baseVals = mat.baseOf(d.snapshot && d.snapshot.tables);
          const ws = bw.adoptManual(bw.buildState(d.form, x.body, { fileName: file.name, formId: str(d.form_id), version: d.form_version }), baseVals);
          const body = bw.saveBody(ws, baseVals, d.current_snap, '수익성 분석표 올리기로 자동 작성(표별 확인 전)');
          return bw.postSnapshot(bfetch, mid, body, AUTO).then(function (s) {
            if (!s.ok) return fail;
            return { kind: s.body && s.body.changed === false ? 'same' : 'saved', snapNo: Number(s.body && s.body.snap_no) || 0 };
          });
        });
      });
    }).catch(function () { return fail; });
  }
  // 7단계 본문: 이 건의 이사회 자료(상태·마지막 저장·채워진 표). S.mat = { state: 'loading'|'ok'|'none'|'err', d }
  function loadMat(id) {
    const mat = root.boardMat;
    const mine = S.mat = { state: 'loading', d: null };
    const done = function (state, d) { if (S.mat !== mine || S.selected !== id) return; mine.state = state; mine.d = d || null; repaintKeep(); };
    if (!mat || !mat.loadList) { mine.state = 'err'; return; }
    const VIA = ui('prep_detail', 'board_view');   // 7단계 이사회 자료 보기 — 감사에 '사전준비 상세 › 이사회 자료 보기'(NEXT 121 ②)
    if (S.history) {   // 이력 화면(12-14 ①): 목록 대신 of-case 한 번으로 자료 번호를 얻어 읽기 전용으로 본다. 회의록은 부르지 않는다(②는 서버 묶음 뒤).
      matIdOfCase(id, VIA).then(function (f) {
        if (!f.ok) { done('err'); return; }
        if (f.mid == null) { done('none'); return; }
        return mat.loadMaterial(bfetch, f.mid, VIA.screen, VIA.button).then(function (r) { done(r.ok ? 'ok' : 'err', r.ok ? r.material : null); });
      }).catch(function () { done('err'); });
      return;
    }
    matOfCase(id, VIA).then(function (f) {
      if (!f.ok) { done('err'); return; }
      if (!f.item) { done('none'); return; }
      return mat.loadMaterial(bfetch, f.item.material_id, VIA.screen, VIA.button).then(function (r) { done(r.ok ? 'ok' : 'err', r.ok ? r.material : null); });
    }).catch(function () { done('err'); });
  }
  function matIdOfCase(id, via) {   // GET /board-materials/of-case?bid_case_id= → { ok, mid(null=자료 없음) }
    return bfetch('/board-materials/of-case?bid_case_id=' + encodeURIComponent(id), { headers: root.boardMat.headers(via.screen, via.button) }).then(function (r) {
      return r.json().catch(function () { return null; }).then(function (b) {
        return { ok: !!r.ok && !!b && typeof b === 'object', mid: b && b.material_id != null ? b.material_id : null };
      });
    }).catch(function () { return { ok: false, mid: null }; });
  }
  function stepBoard() {
    const mat = root.boardMat;
    if (!S.mat && S.selected) loadMat(S.selected);
    const sm = S.mat || { state: 'loading' };
    if (sm.state !== 'ok' || !sm.d || !mat) return { state: sm.state, history: !!S.history };
    const d = sm.d;
    let html = '';
    try { html = mat.readOnlyHtml(d.form, d.snapshot && d.snapshot.tables); } catch (e) { html = ''; }
    const rs = S.res || {};
    return { state: 'ok', history: !!S.history, id: d.material_id, statusName: str(d.status_name), statusCd: str(d.status_cd), snapNo: Number(d.current_snap) || 0,
             saved: mat.savedLabel ? mat.savedLabel(d) : '', confirmed: d.confirmed_snap != null, html: html,
             resultCd: str(d.result_cd), meeting: mat.dateOf ? str(mat.dateOf(d.meeting_date)) : str(d.meeting_date).slice(0, 10),
             agendaNo: str(d.agenda_no),
             canResult: !!(d.viewer && d.viewer.can_set_result === true), canMeeting: !!(d.viewer && d.viewer.can_set_meeting === true),
             resBusy: !!rs.busy, resErr: str(rs.err) };
  }
  // 이사회 일정 등록(sched: 결과 = 의결 예정)·결과 등록 — 이사회 자료 화면의 '의결 결과 입력'과 같은 주소(누가·언제는 자료 이력에 남는다).
  // 결과 등록 본문. 안건 번호는 가결·부결일 때만 넣는다(빈 칸이면 "" = 지움). 의결 예정이면 키를 넣지 않는다.
  function resultBody(result, date, agEl) {
    const b = { result: result, meeting_date: date || null };
    if ((result === 'PASSED' || result === 'REJECTED') && agEl) b.agenda_no = str(agEl.value).trim();
    return b;
  }
  function onBoardResult() {
    const mat = root.boardMat, sm = S.mat, id = S.selected;
    if (!mat || !mat.actCall || !sm || sm.state !== 'ok' || !sm.d || (S.res && S.res.busy)) return;
    const dateEl = el('ts-res-date'), cdEl = el('ts-res-cd'), agEl = el('ts-res-agenda');
    const date = str(dateEl && dateEl.value).trim();
    const result = str(cdEl && cdEl.value);
    const sel = '[data-act="board-result"]';
    if (!date) { S.res = { busy: false, err: T.errDate }; S.refocus = '#ts-res-date'; paintCase(); return; }
    const payload = JSON.stringify(resultBody(result, date, agEl));   // 확인 창을 거치면 그사이 다시 그려질 수 있어 누른 때의 값을 담아 둔다
    const ask = mat.futureResultAsk ? mat.futureResultAsk(result, date, root.logic.todayStr()) : null;
    const s0 = S;
    const open = root.dlg && root.dlg.confirm;   // 공통 확인 창(dlg.js) — 소스 규칙상 confirm 호출 표기를 쓰지 않는다
    if (!ask) send();
    else if (open) open.call(root.dlg, ask).then(function (yes) {
      if (yes && s0 === S && S.selected === id && !(S.res && S.res.busy)) send();
    });
    function send() {   // 실제 등록(확인 창 [계속] 뒤에도 여기로 온다)
    const mine = S.res = { busy: true, err: '' };
    S.refocus = sel; paintCase();
    // 결과 등록은 이사회 자료 화면의 '의결 결과 입력'과 같은 주소. (개최일자는 plan-dates로 따로 저장한다 — onStageDate)
    const call = bfetch(mat.itemUrl(sm.d.material_id) + '/result', { method: 'POST',
          headers: Object.assign({ 'Content-Type': 'application/json' }, mat.headers(mat.UI.WRITE, mat.BTN.RESULT)), body: payload })
          .then(function (resp) { return resp.json().catch(function () { return null; }).then(function (body) { return { ok: resp.ok, status: resp.status, body: body }; }); });
    call.then(function (r) {
      if (S.res !== mine || S.selected !== id) return;
      if (!r || !r.ok) {
        const b = r && r.body && typeof r.body === 'object' ? r.body : null;
        const code = b ? str(b.code || (b.detail && b.detail.code)) : '';
        let msg = b ? str(b.message || b.error) : '';
        if (code === 'AGENDA_NO_NOT_ALLOWED') msg = T.errAgendaNot;
        else if (code === 'BAD_VALUE' && agEl && !agEl.disabled && str(agEl.value) !== '') msg = T.errAgenda;
        S.res = { busy: false, err: msg || T.errResult }; S.refocus = sel; paintCase(); return;
      }
      S.res = null; S.mat = null;   // 자료를 다시 읽는다
      dropBoardDraft();             // 저장한 값이므로 되살리지 않는다
      S.live = result === 'PASSED' || result === 'REJECTED' ? root.preptask.T.stg.live.result('이사회', root.preptask.T.resNames[result]) : T.okResult;
      setFlash(S.live); S.live = '';   // 눈에 보이는 완료 안내(12-11). #ts-live는 화면에 안 보여 알림을 이 줄 하나로 옮긴다
      S.refocus = sel; refreshStages(id);   // 결과가 바뀌었으니 서버 stages(구획 5 끝남)를 다시 읽는다
    }).catch(function () {
      if (S.res !== mine) return;
      S.res = { busy: false, err: T.errResult }; S.refocus = sel; paintCase();
    });
    }
  }
  // ════════════════════════════════════════════════════════════════
  // 5·6·7단계(가격결정위원회·출연금심의위원회·이사회) 쓰기 — NEXT 143 단계 5. 모든 요청은 X-Screen-Id prep_detail + 버튼 id(J18).
  // 성공하면 상세만 조용히 다시 읽어(refreshStages) 구획·완료를 서버 판정에 맞춘다. 알림은 #ts-live(S.live) 하나만 쓴다.
  // ════════════════════════════════════════════════════════════════
  const HOLD_BTN = { TARGET: 'hold_target', NON_TARGET: 'hold_non_target', UNKNOWN: 'hold_unknown' };
  // 지금 화면의 5·6·7단계 → { pt, v, s, st, kind, meet } | null
  function stageNow() {
    const c = stepCtx();
    if (!c) return null;
    const s = c.pt.STEPS[c.pt.clampIdx(S.stepIdx)], st = c.pt.stageOf(c.v, s);
    return st ? { pt: c.pt, v: c.v, s: s, st: st, kind: c.pt.stageKind(s), meet: c.pt.meetingName(s) } : null;
  }
  function refreshStages(id) {
    const token = S.stSeq = ++reqSeq;   // loadDetail의 S.seq와 따로 센다(서로의 응답을 버리지 않게)
    req('GET', base(id), undefined, ui(S.fromBoard ? 'prep_dashboard' : 'prep_detail', 'open')).then(function (view) {
      if (token !== S.stSeq || S.selected !== id || !S.detail || S.detail.loading || S.detail.err) return;
      ((view && view.tasks) || []).forEach(function (t) { if (t && t.task_cd === 'T1') t.name = prep.T1_NAME; });
      S.detail = Object.assign({}, S.detail, { view: view });
      repaintKeep();
    }).catch(function () {
      if (token !== S.stSeq || S.selected !== id) return;
      setPerr(T.detailErr);
      repaintKeep();
    });
  }
  function closeAskBox() {
    S.nextAsk = false; S.nextBusy = false; S.askKind = '';
    const box = el('pp-modal'); box.style.display = 'none'; box.innerHTML = '';
  }
  // 쓰기 한 번. op: hold·date·mat·result, 위원회 승인안 'sheet:<sid>'·'sheetDel:<sid>'·'memo:<sid>'(항목마다 저장 중·오류를 가른다 — 문구는 ':' 앞으로 고른다).
  // o: { kind, refocus, refocusBusy, refocusErr, done(res), live(res), onFail(code), intercept(status, code, detail) → true면 그 오류는 호출한 쪽이 처리 } — refocus는 함수(res)도, refocusErr는 함수(오류 detail)도 받는다.
  function rfc(x, arg) { return typeof x === 'function' ? x(arg) : x; }
  function setStageError(key, error) {
    const st = S.st;
    st.err[key] = error;
    if (key !== 'FIN_COMMITTEE' || error.op !== 'hold' || error.text !== root.preptask.RATE_HOLD_BLOCK) return;
    clearTimeout(st.holdWarningTimer);
    st.holdWarningTimer = setTimeout(function () {
      if (S.st !== st || st.err[key] !== error) return;
      delete st.err[key];
      const line = el('ts-rate-hold-warning');
      if (line) line.remove();
    }, 5000);
  }
  function stageCall(op, key, method, url, body, via, o) {
    if (!S.selected || S.st.busy[key] || S.busy) return;
    const id = S.selected, s0 = S, Gs = root.preptask.T.stg, plain = typeof o.refocus === 'string' ? o.refocus : '';
    const n0 = stageNow(), ectx = n0 ? { kind: n0.kind, sk: n0.kind === 'COMMITTEE' ? n0.pt.sheetKind(n0.s, n0.st) : '',
      rate: n0.pt.isRatePre(n0.s), deferHold: n0.pt.deferHoldWarning(n0.s, n0.st) } : null;
    S.st.busy[key] = op; S.st.err[key] = null;
    S.refocus = o.refocusBusy || plain;
    paintCase();   // 그 컨트롤이 aria-disabled로 잠기고 '저장 중…'이 옆에 뜬다
    let chained = false;
    req(method, url, body, via).then(function (res0) {
      // o.chain(res) → { method, url, body, via } | null: 첫 저장이 성공한 뒤 이어서 보내는 두 번째 저장(12-14 개최일자 → 시작 시각). 둘째가 실패하면 오류를 보이고 다시 읽는다.
      const c = o.chain && s0 === S && S.selected === id ? o.chain(res0) : null;
      if (!c) return res0;
      chained = true;
      return req(c.method, c.url, c.body, c.via).then(function () { return res0; });
    }).then(function (res) {
      if (s0 !== S || S.selected !== id) return;
      delete S.st.busy[key];
      invalidateCache();
      if (o.done) o.done(res);
      S.live = res && res.saved === false ? Gs.live.same : (o.live ? o.live(res) : '');
      S.refocus = rfc(o.refocus, res) || '';
      refreshStages(id);
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id) return;
      delete S.st.busy[key];
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const det = e && e.detail && typeof e.detail === 'object' ? e.detail : {}, code = str(det.code);
      if (o.intercept && o.intercept(e && e.status, code, det)) return;   // 호출한 쪽이 맡는 응답(승인안 409 MEMO_UNSEEN → 확인 창) — 오류 줄·초안 폐기·다시 읽기 없음
      setStageError(key, { op: op, text: root.preptask.stageErrText(String(op).split(':')[0], e && e.status, code, e && e.detail, ectx), field: str(det.field), row: Number(det.row) || 0 });
      if (o.onFail) o.onFail(code);
      S.refocus = rfc(o.refocusErr, det) || plain;
      if (chained || (e && (e.status === 409 || (e.status === 404 && code === 'SHEET_NOT_FOUND')))) refreshStages(id); else paintCase();
    });
  }
  // 3값 선택: 고르는 즉시 저장. 비대상으로 바꿀 때만 확인 창(C1)을 한 번 거친다(J12).
  function stageHoldSave(to) {
    const n = stageNow();
    if (!n || !HOLD_BTN[to]) return;
    stageCall('hold', n.s.cd, 'PUT', base(S.selected) + '/stages/' + encodeURIComponent(n.s.cd) + '/hold', { hold_cd: to, base_rev: Number(n.st.rev) || 0 }, ui('prep_detail', HOLD_BTN[to]),
      { refocus: '#ts-hold-' + to, refocusErr: '#ts-hold-' + str(n.st.hold_cd), live: function () { return n.pt.T.stg.live.hold(n.meet, to, n.pt.isRatePre(n.s)); } });
  }
  function onStageConsultation(t) {
    const n = stageNow(), to = str(t.value);
    if (!n || n.s.cd !== 'FIN_COMMITTEE' || !n.st.can_edit || to === n.st.consultation_cd) return;
    const choice = n.pt.CONSULTATION_OPTIONS.find(function (x) { return x[0] === to; });
    if (!choice) return;
    stageCall('consultation', n.s.cd, 'PUT', base(S.selected) + '/stages/' + n.s.cd + '/consultation',
      { consultation_cd: to, base_rev: Number(n.st.rev) || 0 }, ui('prep_detail', 'consultation_save'),
      { refocus: '#ts-consultation-' + to, live: function () { return '협의대상을 ' + choice[1] + '(으)로 저장했습니다.'; } });
  }
  function onStageHold(t) {
    const n = stageNow();
    if (!n || S.st.busy[n.s.cd]) return;
    const to = str(t.value);
    if (to === str(n.st.hold_cd)) return;
    if (n.pt.deferHoldWarning(n.s, n.st) && n.pt.holdLocks(n.kind, n.st, n.v, false)[to]) {
      setStageError(n.s.cd, { op: 'hold', text: n.pt.RATE_HOLD_BLOCK });
      S.refocus = '#ts-hold-' + to;
      paintCase();
      return;
    }
    S.st.err[n.s.cd] = null;
    if (to === 'NON_TARGET') {
      if (S.modal || S.nb || S.nextAsk) return;
      S.nextAsk = true; S.nextBusy = false; S.nextSeq = 0; S.askKind = 'hold'; S.askKey = n.s.cd; S.askVal = to;
      const box = el('pp-modal'); box.innerHTML = n.pt.holdAskHtml(n.s); box.style.display = '';
      const f = el('pp-nx-no'); if (f) f.focus();   // 단계를 닫는 선택이라 첫 포커스는 [닫기]
      return;
    }
    stageHoldSave(to);
  }
  function onStageHoldGo() {   // C1 [비대상으로 바꾸기]
    if (!S.nextAsk || S.nextBusy || S.askKind !== 'hold') return;
    const n = stageNow();
    if (!n || n.s.cd !== S.askKey) { closeAskBox(); paintCase(); return; }   // 창을 연 뒤 단계·건이 바뀌었으면 저장하지 않고 닫는다
    const to = S.askVal;
    closeAskBox();
    stageHoldSave(to);
  }
  // 금리 승인 구획 1 [저장] — 개최일이 아니라 승인일(PUT …/stages/<단계>/approved-on). '미정'이 없고, 저장값이 있을 때 입력을 비우면 지움('')으로 보낸다.
  function onRateDate(n) {
    const Gs = n.pt.T.stg, key = n.s.cd, date = str(el('ts-st-date') && el('ts-st-date').value).trim(), saved = str(n.pt.planDate(n.s, n.st).date);
    if (!date && !saved) { S.st.err[key] = { op: 'date', text: Gs.rt.date.needInput }; S.refocus = '#ts-st-date'; paintCase(); return; }
    stageCall('date', key, 'PUT', base(S.selected) + '/stages/' + encodeURIComponent(key) + '/approved-on', { approved_on: date, base_rev: Number(n.st.rev) || 0 }, ui('prep_detail', 'rate_date_save'),
      { refocus: '#ts-acc-h-date', refocusErr: '#ts-st-date', done: function () { dropBoardDraft(); },
        live: function () { return date ? Gs.rt.live.dateOnly : Gs.rt.live.cleared; } });   // 뒤 구획은 대상만 고르면 이미 보이므로 '열림' 알림 대신 저장·지움 알림만
  }
  function onStageDate() {
    const n = stageNow();
    if (!n) return;
    if (n.pt.isRatePre(n.s)) { onRateDate(n); return; }
    const dEl = el('ts-st-date'), tEl = el('ts-st-tbd');
    const tbd = !!(tEl && tEl.checked), date = str(dEl && dEl.value).trim();
    const Gs = n.pt.T.stg, sk = n.kind === 'BOARD' ? '' : n.pt.sheetKind(n.s, n.st), mt0 = n.st.meeting || {};
    if (!tbd && !date) { S.st.err[n.s.cd] = { op: 'date', text: Gs.date.needInput }; S.refocus = '#ts-st-date'; paintCase(); return; }
    const was = !!(n.st.sections && n.st.sections.date === true) || (n.kind !== 'BOARD' && !!(mt0.tbd || mt0.date)), nextKey = n.kind === 'BOARD' ? 'doc' : 'sheet';
    // 12-14 개최 시작 시각: 날짜 저장(plan-dates)은 그대로 두고 시각만 stage-events/<단계>/time 으로 따로 저장한다(날짜 → 시각 순).
    const hasT = n.pt.hasStageTime(n.s, n.st), timeV = hasT ? timeSel.read(el, 'ts-st-time') : '';
    if (hasT && n.pt.stageTimePartial(timeV)) { S.st.err[n.s.cd] = { op: 'date', text: Gs.date.timeBad }; S.refocus = '#ts-st-time-h'; paintCase(); return; }
    const timeTo = hasT && !tbd ? timeV : '', timeChanged = hasT && timeTo !== n.pt.stageTimeOf(mt0);
    const timeReq = timeChanged ? { method: 'PUT', url: base(S.selected) + '/stage-events/' + encodeURIComponent(n.s.cd) + '/time', body: { start_time: timeTo, base_rev: Number(mt0.event_rev) || 0 }, via: ui('prep_detail', 'stage_time_save') } : null;
    if (timeReq && !n.pt.dateDirty(mt0, date, tbd)) {   // 날짜는 그대로, 시각만 바뀜
      stageCall('date', n.s.cd, 'PUT', timeReq.url, timeReq.body, timeReq.via,
        { refocus: '#ts-acc-h-date', refocusErr: '#ts-st-time-h', done: function () { dropBoardDraft(); }, live: function () { return Gs.date.liveTime; } });
      return;
    }
    stageCall('date', n.s.cd, 'PUT', base(S.selected) + '/plan-dates/' + encodeURIComponent(n.s.cd), { plan_date: tbd ? null : date, tbd: tbd, base_rev: Number(n.st.meeting && n.st.meeting.rev) || 0 }, ui('prep_detail', 'plan_set'),
      { refocus: '#ts-acc-h-' + (was ? 'date' : nextKey), refocusErr: '#ts-st-date',
        chain: timeReq ? function () { return timeReq; } : null,
        done: function () {
          dropBoardDraft();
          if (n.kind === 'BOARD') S.mat = null;   // 이사회 자료의 날짜 사본도 바뀐다 — 다시 읽는다
          if (!was) S.st.open[n.s.cd + '|one'] = nextKey;   // 첫 저장: 한 번에 하나만 펼치므로 열린 구획 2로 옮긴다(커서·알림과 같은 곳, 위원회 12-06·이사회 12-07)
        },
        live: function () { return was ? Gs.live.dateOnly : Gs.live.date(n.pt.secFull(n.kind, n.meet, nextKey, sk)); } });
  }
  function onStageMat() {   // 이사회 구획 2 [확인] — 해당 없음 단추는 없다(규칙집)
    const n = stageNow(), b = n && n.kind === 'BOARD' ? stepBoard() : null;
    if (!n || !b || b.state !== 'ok') return;
    stageCall('mat', n.s.cd, 'PUT', base(S.selected) + '/stages/' + encodeURIComponent(n.s.cd) + '/mat-check', { material_id: Number(b.id), snap_no: Number(b.snapNo), base_rev: Number(n.st.rev) || 0 }, ui('prep_detail', 'mat_check'),
      { refocus: '#ts-acc-h-result', refocusErr: '#ts-mat-ok', onFail: function (code) { if (code === 'BAD_MATERIAL' || code === 'STALE_MATERIAL') S.mat = null; },
        done: function () { S.st.open[n.s.cd + '|one'] = 'result'; },   // 한 번에 하나만 펼침(이사회 12-07): [확인] 뒤 다음 필수 구획 5 결과 등록으로
        live: function () { return n.pt.T.stg.live.mat(b.snapNo); } });
  }
  function onStageResult(clear) {   // 위원회 개최 결과 확인(선택) 등록·지우기 — 날짜는 보내지 않는다(사용자 12-05: 개최일은 구획 1이 정본)
    const n = stageNow();
    if (!n || n.kind !== 'COMMITTEE') return;
    const Gs = n.pt.T.stg, key = n.s.cd, rev = Number(n.st.rev) || 0;
    let body;
    if (clear) body = { result_cd: '', base_rev: rev };   // 의안번호는 보내지 않는다(400 AGENDA_NO_NOT_ALLOWED 방지)
    else {
      const picked = document.querySelector('input[name="ts-cm-res"]:checked');
      const rc = picked ? str(picked.value) : str(S.st.res[key]);
      if (!rc) { S.st.err[key] = { op: 'result', text: Gs.cm.resNeed }; S.refocus = '#ts-cm-res-PASSED'; paintCase(); return; }
      body = { result_cd: rc, agenda_no: str(el('ts-cm-agenda') && el('ts-cm-agenda').value).trim(), base_rev: rev };
    }
    stageCall('result', key, 'PUT', base(S.selected) + '/stages/' + encodeURIComponent(key) + '/result', body, ui('prep_detail', 'result_save'),
      { refocus: '#ts-acc-h-result', done: function () { delete S.st.res[key]; dropBoardDraft(); },
        live: function () { return clear ? Gs.live.cleared : Gs.live.result(n.meet, body.result_cd === 'PASSED' ? Gs.cm.pass : Gs.cm.rej); } });
  }
  // C2 [완료하고 넘어가기]: POST …/done → 성공하면 다음 단계로. 409 SECTIONS_OPEN은 창 안(#ts-ask-err)에 보인다.
  function onStageDoneGo() {
    if (!S.nextAsk || S.nextBusy) return;
    const n = stageNow();
    if (!n) return;
    const id = S.selected, s0 = S, btns = ['pp-nx-no', 'pp-st-done'].map(el).filter(Boolean), goBtn = el('pp-st-done');
    S.nextBusy = true;
    const mine = S.nextSeq = ++reqSeq;
    btns.forEach(function (b) { b.setAttribute('aria-disabled', 'true'); });
    const er = el('ts-ask-err'); if (er) er.textContent = '';
    req('POST', base(id) + '/stages/' + encodeURIComponent(n.s.cd) + '/done', { base_rev: Number(n.st.rev) || 0 }, ui('prep_detail', 'stage_next')).then(function () {
      if (s0 !== S || S.nextSeq !== mine || !S.nextAsk) return;
      closeAskBox();
      if (S.selected !== id) return;
      invalidateCache();
      const mv = stepBy(1);
      if (mv) { S.refocus = mv.sel; S.live = n.pt.T.stg.live.done(n.s.label) + ' ' + mv.live; }
      refreshStages(id);
    }).catch(function (e) {
      if (s0 !== S || S.nextSeq !== mine) return;
      S.nextBusy = false;
      if (!S.nextAsk) return;
      if (e && e.status === 401) { closeAskBox(); paintGate({ text: T.login }); return; }
      const code = e && e.detail && typeof e.detail === 'object' ? str(e.detail.code) : '';
      const text = n.pt.stageErrText('done', e && e.status, code, e && e.detail, { kind: n.kind, sk: n.kind === 'COMMITTEE' ? n.pt.sheetKind(n.s, n.st) : '', rate: n.pt.isRatePre(n.s) });
      if ((e && e.status === 403) || (e && e.status === 409 && ['STALE_STAGE', 'STATE_CHANGED', 'CASE_CLOSED', 'STAGE_NON_TARGET', 'HOLD_UNKNOWN'].indexOf(code) >= 0)) {   // 403도 창에 가두지 않고 본문 오류로 보인다
        closeAskBox();
        S.st.err[n.s.cd] = { op: 'done', text: text };
        S.refocus = '[data-act="ts-next"]';
        refreshStages(id);
        return;
      }
      btns.forEach(function (b) { b.removeAttribute('aria-disabled'); });
      const er2 = el('ts-ask-err'); if (er2) er2.textContent = text;
      if (code === 'SECTIONS_OPEN') refreshStages(id);
      if (goBtn) goBtn.focus();
    });
  }
  function stageSecToggle(t) {   // 구획 제목 단추: 펼침 기억은 S에만 둔다
    const n = stageNow(), sec = str(t.getAttribute('data-sec'));
    if (!n || !/^[a-z]+$/.test(sec)) return;
    const opening = t.getAttribute('aria-expanded') !== 'true';
    // 위원회(사용자 12-06)·이사회(12-07)는 한 번에 하나만: 다른 구획을 펴면 열려 있던 구획은 접힌다. 적던 값은 paintCase가 담았다가 되살린다(날짜·결과 칸)·S.st.sh에 남는다(승인안).
    S.st.open[n.s.cd + '|one'] = opening ? sec : '';
    S.refocus = '#ts-acc-h-' + sec;
    paintCase();
  }
  function syncTbd() {   // '미정'을 체크하면 날짜 칸을 비우고 끈다(J7) — 고치다 만 값을 되살린 뒤에도 같은 모양. 위원회 [달력]도 같이 끈다.
    const t = el('ts-st-tbd'), d = el('ts-st-date'), c = el('ts-st-cal');
    if (!t || !d) return;
    if (t.checked) d.value = '';
    d.disabled = t.checked;
    if (c) c.disabled = t.checked;
    syncStageTimeEnable();
  }
  // 12-14 개최 시작 시각 select: 미정이거나 날짜 칸이 비면 값을 비우고 끈다(날짜가 있어야 시각을 저장할 수 있다).
  function syncStageTimeEnable() {
    const h = el('ts-st-time-h'), m = el('ts-st-time-m'), d = el('ts-st-date'), t = el('ts-st-tbd');
    if (!h || !m || !d) return;
    const off = !!(t && t.checked) || !str(d.value).trim();
    if (off) { h.value = ''; m.value = ''; }
    h.disabled = off; m.disabled = off;
  }
  // 위원회 구획 1 [달력] — 브라우저 날짜 고르기 창(input.showPicker). 지원하지 않거나 막히면 칸으로 커서만 옮긴다(외부 라이브러리 없음).
  function onStageCal() {
    const d = el('ts-st-date');
    if (!d || d.disabled) return;
    d.focus();
    try { if (typeof d.showPicker === 'function') d.showPicker(); } catch (e) { /* 그대로 직접 입력 */ }
  }
  // 위원회 구획 1 [저장] 강조(사용자 12-06, design-reviewer 2026-12-06_0107 6-②): 화면의 날짜·미정이 저장값(stage.meeting)과 다르면
  // 단추에 is-unsaved, 옆 상태 글자(#ts-st-date-st)에 '저장하지 않은 변경이 있습니다.'. 그린 뒤·입력할 때마다 맞추고, 저장에 성공하면 다시 그려 저절로 풀린다. 이사회는 2차.
  function dateDirtyNow() {
    const n = stageNow(), d = el('ts-st-date'), t = el('ts-st-tbd');
    if (!n || !n.pt.dateDirty) return false;   // 위원회·이사회(12-07)
    // 구획 1이 접혀 있으면 칸이 화면에 없다 — 다시 그리기 전에 담아 둔 초안 판정(S.st.dateDirty)을 쓴다. 없으면 [다음] 창에서 '1 개최일자 변경사항' 줄이 빠진다.
    const rate = n.pt.isRatePre(n.s);   // 금리 승인은 '미정' 체크가 없다
    if (!d || (!t && !rate)) return !!(S.st && S.st.dateDirty && S.st.dateDirty[n.s.cd] === true);
    return n.pt.dateDirty(n.pt.planDate(n.s, n.st), d.value, rate ? false : t.checked, el('ts-st-time-h') ? timeSel.read(el, 'ts-st-time') : undefined);
  }
  function syncDateDirty() {
    syncStageTimeEnable();
    const s = el('ts-st-date-st'), box = el('pp-case'), b = box ? box.querySelector('[data-act="stage-date"]') : null;
    if (!s || !b) return;
    const on = dateDirtyNow(), txt = on ? root.preptask.T.stg.sh.dirty : '';
    b.classList.toggle('is-unsaved', on);
    s.classList.toggle('is-dirty', on);
    if (s.textContent !== txt) s.textContent = txt;   // 같은 글을 다시 넣지 않는다(aria-live가 되풀이해 읽지 않게)
  }
  // 위원회 구획은 한 번에 하나만 펼친다(사용자 12-06): 다른 구획 본문 안으로 커서가 들어오면(저장·오류 뒤 커서 옮김 등) 그 구획을 펴고 나머지는 접는다.
  // 머리 단추에 커서만 온 것은 펴지 않는다(누를 때 stageSecToggle). 적던 값은 paintCase가 담았다가 되살린다. 다시 그린 뒤 같은 칸으로 커서를 돌려준다.
  function onSecFocus(e) {
    const t = e && e.target, box = el('pp-case');
    if (!t || !t.closest || !box || !box.contains(t) || S.nextAsk) return;
    const body = t.closest('.ts-acc-b'), sec = body ? str(body.id).replace(/^ts-acc-b-/, '') : '';
    if (!/^[a-z]+$/.test(sec)) return;
    const n = stageNow();
    if (!n) return;   // 위원회·이사회(12-07)
    const hb = el('ts-acc-h-' + sec);
    if (hb && hb.getAttribute('aria-expanded') === 'true' && box.querySelectorAll('.ts-acc-h > button[aria-expanded="true"]').length === 1) return;   // 이미 그 구획만 열림
    S.st.open[n.s.cd + '|one'] = sec;
    S.refocus = focusKey() || '#ts-acc-h-' + sec;
    paintCase();
  }

  // ── 위원회 구획 2 승인안(사용자 12-05) — POST·PUT …/stages/{단계}/sheets[/{set_no}], …/delete, …/memos. 버튼 id sheet_save·sheet_del·sheet_memo_add.
  // 저장 전 고친 값(초안)은 S.st.sh[단계] = { d: { sid: { name, rows } }, order: [새 항목 sid…], seq, rv: { sid: 초안을 만든 시점의 항목 rev } }에만 둔다(화면 메모리 — 건을 떠나면 resetSteps가 비운다).
  // rv는 초안 객체 밖에 둔다(sheetDirty가 초안과 서버 값을 통째로 비교하므로). [저장]의 base_rev는 rv — 그사이 남이 저장하고 목록을 다시 받아도 409 STALE_SHEET가 난다(qa 12-05 P2-1).
  // 쓰는 중에는 다시 그리지 않는다(커서 유지) — 제안금리·저장 상태·제목만 그 자리에서 textContent로 고친다. 항목 삭제 확인은 dlg.confirm.
  function shUi(key) {
    const all = S.st.sh || (S.st.sh = {});
    return all[key] || (all[key] = { d: {}, order: [], seq: 0 });
  }
  function shNow() { const n = stageNow(); return n && n.kind === 'COMMITTEE' ? n : null; }
  function shSet(n, sid) { return (Array.isArray(n.st.sheets) ? n.st.sheets : []).filter(function (x) { return x && String(x.set_no) === sid; })[0] || null; }
  function shSid(t) { const v = str(t.getAttribute('data-sid')); return /^n?\d+$/.test(v) ? v : ''; }
  function shDraft(n, sid) {   // 그 항목의 초안 — 없으면 서버 값으로 만든다
    const u = shUi(n.s.cd);
    if (u.d[sid]) return u.d[sid];
    const set = shSet(n, sid);
    if (!set) return null;
    (u.rv || (u.rv = {}))[sid] = Number(set.rev) || 0;   // 초안이 처음 본 rev
    return (u.d[sid] = n.pt.sheetDraftOf(n.pt.sheetKind(n.s, n.st), set));
  }
  function shDrop(key, sid) {
    const u = shUi(key);
    delete u.d[sid];
    if (u.rv) delete u.rv[sid];
    if (u.editName === sid) delete u.editName;
    u.order = u.order.filter(function (x) { return x !== sid; });
  }
  // 담당자 메모 확인(사용자 12-06, planner 2026-12-06_0008 4절). S.st.sh[단계].seen = { set_no: 이 화면이 그 항목을 처음 그렸을 때(또는 확인 창에서 확인했을 때)의 최대 memo_no }.
  // 초안의 rv처럼 목록을 새로 받아도 올리지 않는다 — 새로 받은 메모는 아직 안 본 것이다. 올리는 곳은 확인 창 [확인했습니다, …]와 STALE_SHEET 뒤 다시 읽기(그때 새 메모가 함께 보인다)뿐.
  function shSeenSync(n) {
    const u = shUi(n.s.cd), sn = u.seen || (u.seen = {});
    (Array.isArray(n.st.sheets) ? n.st.sheets : []).forEach(function (x) {
      const sid = x ? String(x.set_no) : '';
      if (/^\d+$/.test(sid) && !Object.prototype.hasOwnProperty.call(sn, sid)) sn[sid] = n.pt.memoMax(x);
    });
  }
  function shSeenOf(n, sid) {
    const u = shUi(n.s.cd);
    if (!u.seen || !Object.prototype.hasOwnProperty.call(u.seen, sid)) shSeenSync(n);   // 그리기 전에 누른 경우만(정상 흐름은 paintCase가 먼저 기억해 둔다)
    return Number(u.seen[sid]) || 0;
  }
  function shSeenDrop(key, sid) { const u = shUi(key); if (u.seen) delete u.seen[sid]; }
  // 409 MEMO_UNSEEN → 공통 확인 창. [확인했습니다, 저장/삭제]면 seen을 max_memo_no로 올려 send(seen)로 같은 요청을 다시 보낸다.
  // [취소]·Esc면 초안(입력값)은 그대로 두고 상세만 다시 읽어 새 메모가 항목에 보이게 한다(seen은 그대로 — 다음 [저장]에서 다시 묻는다).
  function shMemoAsk(n, isDel, sid, det, send) {
    const pt = n.pt, H = pt.T.stg.sh, key = n.s.cd, bid = S.selected, info = pt.memoUnseen(det);
    S.refocus = '[data-act="' + (isDel ? 'sh-del' : 'sh-save') + '"][data-sid="' + sid + '"]';
    paintCase();   // '저장 중…'을 걷고 커서를 그 단추에 둔다 — 창을 닫으면 여기로 돌아온다
    if (!root.dlg) { refreshStages(bid); return; }
    const ask = root.dlg.confirm;
    ask.call(root.dlg, { title: isDel ? H.unseenTitleDel : H.unseenTitle, text: pt.memoUnseenText(info), go: isDel ? H.unseenGoDel : H.unseenGo, danger: isDel }).then(function (ok) {   // 공통 확인 창(dlg.js)
      const m = shNow();
      if (!m || m.s.cd !== key || S.selected !== bid) return;   // 창을 연 사이 건·단계가 바뀌었으면 하지 않는다
      if (!ok || !shSet(m, sid)) { refreshStages(bid); return; }
      const sn = shUi(key).seen || (shUi(key).seen = {});
      sn[sid] = Math.max(Number(sn[sid]) || 0, info.max);
      send(sn[sid]);
    });
  }
  function shUnseen(status, code) { return status === 409 && code === 'MEMO_UNSEEN'; }
  function shErrOf(key, sid) { const e = S.st.err[key]; return !!e && ['sheet:', 'sheetDel:', 'memo:'].some(function (p) { return e.op === p + sid; }); }
  function shFail(n, op, sid, field, row, text, sel) { S.st.err[n.s.cd] = { op: op + ':' + sid, text: text, field: field || '', row: row || 0 }; S.refocus = sel; paintCase(); }
  function shFieldSel(sid, field, row) {
    if (field === 'set_name') return '#ts-sh-' + sid + '-nm';
    if (field === 'text') return '#ts-sh-' + sid + '-memo';
    return row > 0 && /^[a-z0-9_]+$/.test(field) ? '#ts-sh-' + sid + '-r' + (row - 1) + '-' + field : '#ts-sh-' + sid + '-h';
  }
  function shPrevSel(t) {   // 항목을 지운 뒤 커서: 앞 항목 제목, 없으면 [항목 추가]
    const sec = t.closest ? t.closest('.ts-rset') : null, prev = sec && sec.previousElementSibling;
    const h = prev && prev.classList.contains('ts-rset') ? prev.querySelector('h5[id]') : null;
    return h ? '#' + h.id : '[data-act="sh-add"]';
  }
  function onSheetInput(t) {
    const n = shNow(), sid = shSid(t), f = str(t.getAttribute('data-sh'));
    if (!n || !sid) return;
    const key = n.s.cd;
    if (f === 'memo') { (S.st.memo || (S.st.memo = {}))[key + '|' + sid] = t.value; return; }
    const val = n.pt.RATE_FIELDS.indexOf(f) >= 0 ? n.pt.rateClean(t.value) : t.value;   // 금리 칸은 '%'·앞 '+'를 뗀 숫자만 초안에(붙여넣기 포함 — 사용자 12-06)
    const d = shDraft(n, sid), pt = n.pt, sk = pt.sheetKind(n.s, n.st);
    if (!d) return;
    if (f === 'set_name') {
      d.name = t.value;
      const tt = document.querySelector('#ts-sh-' + sid + '-h .ts-rset-t'), ti = pt.sheetTitle(sk, d.name);
      if (tt) { tt.textContent = ti.text; tt.classList.toggle('is-blank', ti.blank); }
    } else {
      const j = Number(t.getAttribute('data-row')), r = d.rows[j];
      if (!r || !Object.prototype.hasOwnProperty.call(r, f)) return;
      r[f] = val;
      if (f === 'base_rate' || f === 'add_rate') {
        const o = el('ts-sh-' + sid + '-r' + j + '-sum'), v = pt.rateSum(r.base_rate, r.add_rate);
        if (o) { o.textContent = v || '—'; o.classList.toggle('is-none', !v); }
      } else if (f === 'amount') {   // 합계 행(약정 기간 총액)도 고치는 즉시 초안 합으로(qa 12-12)
        const to = el('ts-sh-' + sid + '-total'), tv = pt.amtSum(d.rows);
        if (to) { to.textContent = tv ? pt.amtShow(tv) : '—'; to.classList.toggle('is-none', !tv); }
      }
    }
    if (t.getAttribute('aria-invalid') === 'true') t.removeAttribute('aria-invalid');
    const se = el('ts-sh-' + sid + '-st'), set = shSet(n, sid), dirty = pt.sheetDirty(sk, d, set);
    if (se) { se.textContent = pt.sheetStatus(set, dirty); se.classList.toggle('is-dirty', dirty); }
    const sb = document.querySelector('[data-act="sh-save"][data-sid="' + sid + '"]');   // [저장] 강조(사용자 12-06) — 저장값과 다를 때만
    if (sb) sb.classList.toggle('is-unsaved', dirty);
  }
  function onSheetNameEdit(t) {
    const n = shNow(), sid = shSid(t);
    if (!n || !sid) return;
    shUi(n.s.cd).editName = sid;
    S.refocus = shFieldSel(sid, 'set_name', 0);
    paintCase();
  }
  function onSheetAdd() {
    const n = shNow();
    if (!n) return;
    const key = n.s.cd, u = shUi(key), pt = n.pt;
    if ((Array.isArray(n.st.sheets) ? n.st.sheets.length : 0) + u.order.length >= pt.SHEET_MAX_SETS) {
      S.st.err[key] = { op: 'sh-add', text: pt.T.stg.sh.setsMax }; S.refocus = '[data-act="sh-add"]'; paintCase(); return;
    }
    const sid = 'n' + (++u.seq);
    const sk = pt.sheetKind(n.s, n.st);
    u.d[sid] = { name: pt.T.stg.sh.defaultName[sk], rows: [pt.sheetEmptyRow(sk)] };
    u.order.push(sid);
    if (S.st.err[key] && S.st.err[key].op === 'sh-add') S.st.err[key] = null;
    S.st.open[key + '|one'] = 'sheet';   // 위원회는 구획을 하나만 펼친다(사용자 12-06)
    S.refocus = sk === 'AMOUNT' ? '#ts-sh-' + sid + '-r0-kind' : '[data-act="sh-name-edit"][data-sid="' + sid + '"]';
    paintCase();
  }
  function onSheetRow(t, add) {   // 행 추가·삭제는 저장 전 편집(확인 창 없음)
    const n = shNow(), sid = shSid(t);
    if (!n || !sid) return;
    const key = n.s.cd, d = shDraft(n, sid), pt = n.pt, sk = pt.sheetKind(n.s, n.st);
    if (!d) return;
    if (shErrOf(key, sid)) S.st.err[key] = null;
    if (add) {
      if (d.rows.length >= pt.SHEET_MAX_ROWS) { shFail(n, 'sheet', sid, 'rows', 0, pt.T.stg.sh.fail(sk) + pt.T.stg.sh.rowsMax, '[data-act="sh-row-add"][data-sid="' + sid + '"]'); return; }
      d.rows.push(pt.sheetEmptyRow(sk));
      S.refocus = '#ts-sh-' + sid + '-r' + (d.rows.length - 1) + '-kind';
    } else {
      const j = Number(t.getAttribute('data-row'));
      if (!(j >= 0 && j < d.rows.length)) return;
      d.rows.splice(j, 1);
      S.refocus = d.rows.length > j ? '[data-act="sh-row-del"][data-sid="' + sid + '"][data-row="' + j + '"]' : '[data-act="sh-row-add"][data-sid="' + sid + '"]';
    }
    paintCase();
  }
  function onSheetSave(t) {
    const n = shNow(), sid = shSid(t);
    if (!n || !sid || S.st.busy[n.s.cd]) return;
    const pt = n.pt, Gs = pt.T.stg, sk = pt.sheetKind(n.s, n.st), key = n.s.cd, isNew = sid.charAt(0) === 'n', set = isNew ? null : shSet(n, sid);
    if (!isNew && !set) return;
    const u = shUi(key), d = u.d[sid] || (set ? pt.sheetDraftOf(sk, set) : null);
    if (!d) return;
    const rv0 = u.d[sid] && u.rv && Object.prototype.hasOwnProperty.call(u.rv, sid) ? u.rv[sid] : null;   // 초안이 있으면 초안의 rev, 없으면 지금 목록의 rev
    const bad = pt.sheetCheck(sk, d);
    if (bad) { shFail(n, 'sheet', sid, bad.field, bad.row, bad.text, shFieldSel(sid, bad.field, bad.row)); return; }
    const body = pt.sheetBody(sk, d), url = base(S.selected) + '/stages/' + encodeURIComponent(key) + '/sheets', title = pt.sheetTitle(sk, d.name).text;
    if (!isNew) body.base_rev = rv0 != null ? rv0 : (Number(set.rev) || 0);
    const send = function (seen) {   // 새 메모 확인 뒤에도 같은 본문(seen만 바꿔)으로 다시 보낸다
      if (!isNew) body.seen_memo_no = seen;   // 새 항목은 메모가 없다
      stageCall('sheet:' + sid, key, isNew ? 'POST' : 'PUT', isNew ? url : url + '/' + encodeURIComponent(sid), body, ui('prep_detail', 'sheet_save'),
        { refocusBusy: '[data-act="sh-save"][data-sid="' + sid + '"]',
          refocus: function (res) { const no = res && /^\d+$/.test(str(res.set_no)) ? str(res.set_no) : sid; return '[data-act="sh-save"][data-sid="' + no + '"]'; },
          refocusErr: function (det) { return shFieldSel(sid, str(det.field), Number(det.row) || 0); },
          done: function () { shDrop(key, sid); },
          onFail: function (code) {   // 서버 값이 바뀌었다 — 초안을 버리고 최신 값을 보인다. STALE이면 다시 읽은 목록의 메모를 본 것으로(새 메모 창을 따로 띄우지 않는다)
            if (code === 'STALE_SHEET' || code === 'SHEET_NOT_FOUND') shDrop(key, sid);
            if (code === 'STALE_SHEET') shSeenDrop(key, sid);
          },
          intercept: function (status, code, det) { if (isNew || !shUnseen(status, code)) return false; shMemoAsk(n, false, sid, det, send); return true; },
          live: function () { return Gs.sh.live.saved(title); } });
    };
    send(isNew ? 0 : shSeenOf(n, sid));
  }
  function onSheetDel(t) {
    const n = shNow(), sid = shSid(t);
    if (!n || !sid || S.st.busy[n.s.cd]) return;
    const pt = n.pt, Gs = pt.T.stg, sk = pt.sheetKind(n.s, n.st), key = n.s.cd, bid = S.selected, after = shPrevSel(t);
    if (sid.charAt(0) === 'n') {   // 저장 전 새 항목은 화면에서만 지운다(서버에 없음 — 확인 창 없음)
      shDrop(key, sid);
      if (shErrOf(key, sid)) S.st.err[key] = null;
      S.refocus = after; paintCase(); return;
    }
    const set = shSet(n, sid);
    if (!set || !root.dlg) return;
    const title = pt.sheetTitle(sk, set.set_name).text;
    const ask = root.dlg.confirm;
    ask.call(root.dlg, { title: Gs.sh.delTitle(sk), text: Gs.sh.delBody(title), go: Gs.sh.delGo, danger: true }).then(function (ok) {   // 공통 확인 창(dlg.js) — 소스 규칙상 confirm 호출 표기를 쓰지 않는다
      const m = shNow(), cur = m && m.s.cd === key && S.selected === bid ? shSet(m, sid) : null;
      if (!ok || !cur) return;   // 창을 연 사이 건·단계가 바뀌었거나 이미 지워졌으면 하지 않는다
      const body = { base_rev: Number(cur.rev) || 0 };
      const send = function (seen) {   // 새 메모 확인 뒤에도 같은 본문(seen만 바꿔)으로 다시 보낸다
        body.seen_memo_no = seen;
        stageCall('sheetDel:' + sid, key, 'POST', base(bid) + '/stages/' + encodeURIComponent(key) + '/sheets/' + encodeURIComponent(sid) + '/delete', body, ui('prep_detail', 'sheet_del'),
          { refocusBusy: '[data-act="sh-del"][data-sid="' + sid + '"]', refocus: after, refocusErr: '[data-act="sh-del"][data-sid="' + sid + '"]',
            onFail: function (code) { if (code === 'STALE_SHEET') shSeenDrop(key, sid); },
            intercept: function (status, code, det) { if (!shUnseen(status, code)) return false; shMemoAsk(m, true, sid, det, send); return true; },
            done: function () { shDrop(key, sid); }, live: function () { return Gs.sh.live.deleted(title); } });
      };
      send(shSeenOf(m, sid));
    });
  }
  function onSheetMemo(t) {   // 메모는 쌓기만(고치기·지우기 없음)
    const n = shNow(), sid = shSid(t);
    if (!n || !/^\d+$/.test(sid) || S.st.busy[n.s.cd]) return;
    const key = n.s.cd, Gs = n.pt.T.stg, mk = key + '|' + sid, ta = el('ts-sh-' + sid + '-memo');
    const text = str(ta ? ta.value : (S.st.memo || {})[mk]);
    const bad = n.pt.memoCheck(text);
    if (bad) { shFail(n, 'memo', sid, 'text', 0, bad, '#ts-sh-' + sid + '-memo'); return; }
    stageCall('memo:' + sid, key, 'POST', base(S.selected) + '/stages/' + encodeURIComponent(key) + '/sheets/' + encodeURIComponent(sid) + '/memos', { text: text.replace(/\r\n/g, '\n').trim() }, ui('prep_detail', 'sheet_memo_add'),
      { refocusBusy: '[data-act="sh-memo"][data-sid="' + sid + '"]', refocus: '#ts-sh-' + sid + '-memo', refocusErr: '#ts-sh-' + sid + '-memo',
        done: function () { if (S.st.memo) delete S.st.memo[mk]; }, live: function () { return Gs.sh.live.memo; } });
  }
  // 금리 칸(기준금리·가산금리): 커서가 들어오면 숫자만 고치게 '%'·앞 '+'를 떼고, 빠지면 '2.15%'·가산금리 양수는 '+0.5%'로 보인다(사용자 12-06). 초안은 onSheetInput이 숫자만 담는다.
  function onSheetFocus(e) {
    const t = e && e.target, pt = root.preptask, f = t && t.getAttribute ? str(t.getAttribute('data-sh')) : '';
    if (!pt || !pt.RATE_FIELDS || pt.RATE_FIELDS.indexOf(f) < 0 || t.tagName !== 'INPUT') return;
    const v = e.type === 'focusin' ? pt.rateClean(t.value) : pt.rateInputShow(f, t.value);
    if (v !== t.value) t.value = v;
  }
  function onSheetMemoToggle(t) {   // 이전 메모 펼침 — 다시 그리지 않고 그 자리에서, 기억은 S.st.open
    const n = stageNow(), sid = shSid(t);
    if (!n || !sid) return;
    const open = t.getAttribute('aria-expanded') !== 'true', box = el(str(t.getAttribute('aria-controls')));
    S.st.open[n.s.cd + '|memo-' + sid] = open;
    t.setAttribute('aria-expanded', open ? 'true' : 'false');
    if (box) box.hidden = !open;
  }

  // [다음] 확인 팝업(사용자 11-25: 단계마다 공통) — [넘어가기]면 다음 단계로, [닫기]·Esc·바깥 클릭이면 그대로.
  // 4단계는 확정본 지정 확인(F4), 7단계는 이사회 일정 확인(F6)이 공통 팝업 대신 뜬다(design-reviewer 11-27 0003).
  function openNextAsk() {
    const c = stepCtx();
    if (!c || S.modal || S.nb || S.nextAsk || !c.pt.nextAskHtml) return;
    const cs = c.pt.STEPS[c.pt.clampIdx(S.stepIdx)];
    if (cs.id === 'PREP_PLAN' && !readyFinalDue()) return;
    const ni = cs.kind === 'notice' ? noticeInfo(c.v, c.row) : null;
    const noticeDue = !!ni && !!c.pt.noticeConfirmDue &&
      c.pt.noticeConfirmDue(S.stepIdx, c.v, c.row, S.boardLoading ? 'loading' : 'none', ni);
    const html = c.pt.nextAskHtml(S.stepIdx, { view: c.v, row: c.row, marks: c.marks, attach: S.detail && S.detail.attach,
      board: cs.id === 'BOARD_DOC' ? stepBoard() : null, noticeDue: noticeDue, noticeGaps: ni && ni.state === 'ok' ? ni.gaps : [],
      dateDirty: dateDirtyNow(), stUi: S.st, sum: S.sum });   // 3단계 빈칸 알림은 S.sum(요약 응답) 사용 — 위원회 '아직 끝나지 않은 곳' 창: 저장 안 한 날짜(화면 값)·승인안 초안(사용자 12-06)
    if (!html) return;
    S.nextAsk = true;
    S.nextBusy = false;
    S.nextSeq = 0;        // 새 창 = 새 요청 구간(옛 요청의 늦은 응답은 토큰이 달라 무시된다)
    const box = el('pp-modal');
    box.innerHTML = html;
    box.style.display = '';
    // 첫 포커스 = 창이 권하는 동작: 지정(1개)·고른 라디오(여러 개)·일정 등록·넘어가기. 창이 data-first로 고른 단추가 있으면 그것(위원회 남은 곳 창 = [닫기], 사용자 12-06)
    const first = box.querySelector('[data-first="1"]') || el('pp-nx-set') && document.querySelector('#pp-modal input[name="ts-ask-file"]:checked') || el('pp-nx-set') || el('pp-nx-sched') || el('pp-st-done') || el('pp-nx-ok');
    if (first) first.focus();
  }
  // 4단계 [지정하고 넘어가기]: 확정본 지정 요청 → 성공하면 알림을 띄우고 다음 단계로, 실패하면 창을 열어 둔 채 원인을 보인다.
  function onNextSet() {
    if (!S.nextAsk || S.nextBusy || !S.selected) return;
    if (S.busy) {
      const eb = el('ts-ask-err');
      if (eb) eb.textContent = '다른 요청을 처리하는 중입니다. 잠시 뒤 다시 눌러 주세요.';
      return;
    }
    const radio = document.querySelector('#pp-modal input[name="ts-ask-file"]:checked');
    const setBtn = el('pp-nx-set');
    const attachId = radio ? radio.value : (setBtn ? setBtn.getAttribute('data-attach') : '');
    if (!attachId) return;
    const id = S.selected, name = attachName(attachId), pt = root.preptask;
    const btns = ['pp-nx-no', 'pp-nx-skip', 'pp-nx-set'].map(el).filter(Boolean);
    function lock(on) {
      btns.forEach(function (b) { if (on) b.setAttribute('aria-disabled', 'true'); else b.removeAttribute('aria-disabled'); });
      if (setBtn) setBtn.textContent = on ? pt.T.askSetBusy : pt.T.askSetGo;
    }
    S.nextBusy = true;
    const mine = S.nextSeq = ++reqSeq;      // 요청마다 토큰 — 화면을 떠났다 돌아온 뒤 늦게 온 응답이 새 창을 건드리지 않게
    lock(true);
    const er = el('ts-ask-err'); if (er) er.textContent = '';
    req('PUT', base(id) + '/tasks/T3/confirmed-file', { attach_id: Number(attachId) }, ui('prep_detail', 'next_t3_set')).then(function () {
      if (S.nextSeq !== mine) return;
      S.nextBusy = false;
      if (!S.nextAsk) return;
      S.nextAsk = false;
      const box = el('pp-modal'); box.style.display = 'none'; box.innerHTML = '';
      if (S.selected !== id) return;
      setFlash(T.okSetConfirmed(name));
      invalidateCache();
      const st = stepBy(1);          // 먼저 옮기고(S.stepIdx 유지), 이어서 최신 상세를 다시 받는다
      if (st) { S.refocus = st.sel; S.live = st.live; }      // loadDetail의 '불러오는 중' 그리기가 포커스·알림을 지우지 않게 다시 건다(doAct와 같은 방식)
      loadDetail(id);
      reloadList();
    }).catch(function (e) {
      if (S.nextSeq !== mine) return;
      S.nextBusy = false;
      if (!S.nextAsk) return;
      const info = prep.errorInfo(e && e.status, e && e.detail, curTasks(), 'attach');
      if (info.after === 'reload' || info.after === 'closeReload') {
        S.nextAsk = false;
        const box = el('pp-modal'); box.style.display = 'none'; box.innerHTML = '';
        setPerr(info.text);
        if (S.selected) loadDetail(S.selected);
        reloadList();
        return;
      }
      lock(false);
      const er2 = el('ts-ask-err'); if (er2) er2.textContent = pt.T.askSetFail(info.text);
      if (setBtn) setBtn.focus();
    });
  }
  // 7단계 [개최일자 적기](C4): 창을 닫고 구획 1을 펴서 날짜 칸으로(넘어가지 않는다)
  function nextAskToSched() {
    if (!S.nextAsk || S.nextBusy) return;
    closeAskBox();
    const n = stageNow();
    if (n) { S.st.open[n.s.cd + '|one'] = 'date'; S.refocus = '#ts-st-date'; paintCase(); return; }
    const b = el('pp-case').querySelector('[data-act="ts-next"]'); if (b) b.focus();
  }
  function closeNextAsk(go) {
    if (!S.nextAsk || S.nextBusy) return;       // 지정 요청 중에는 Esc·바깥 클릭을 무시한다
    if (S.askKind === 'pa' && PA() && PA().beforeClose && PA().beforeClose()) return;   // 담당자 추가 창: 명단이 있으면 확인 창, 확인 창이면 창으로 돌아간다(12-11)
    S.nextAsk = false;
    const kind = S.askKind; S.askKind = '';
    const box = el('pp-modal'); box.style.display = 'none'; box.innerHTML = '';
    if (kind === 'pa') { if (PA()) PA().dlgClosed(); return; }   // 열람 결재 요청 창(12-07) — 연 단추로 포커스를 돌려준다
    if (kind === 'hold') {   // C1 [닫기]·Esc: 저장하지 않고 라디오를 원래 값으로 되돌린다
      const n = stageNow();
      S.refocus = '#ts-hold-' + str(n && n.st.hold_cd);
      paintCase();
      return;
    }
    if (go) {
      // 2단계 입찰공고확인: 누락·미확인이 없으면 넘어가면서 '확인'을 적는다(사용자 11-25 — 누가·언제 확인했는지 이력). 표의 칸 체크와 같은 주소.
      const c = stepCtx();
      if (c && c.pt.noticeConfirmDue) {
        const ni = noticeInfo(c.v, c.row);
        if (c.pt.noticeConfirmDue(S.stepIdx, c.v, c.row, S.boardLoading ? 'loading' : 'none', ni)) onMark('NOTICE_CHECK', 'DONE', ui('prep_detail', 'notice_confirm'));
      }
      stepBy(1);
      return;
    }
    const b = el('pp-case').querySelector('[data-act="ts-next"]'); if (b) b.focus();
  }
  // 단계 본문의 이동 단추 → 다른 메뉴 화면
  function goNav(name) {
    const N = root.nav || {};
    const id = { board: N.DASH_ID, notice: N.NOTICE_ID, team: N.TEAM_ID, tasks: 'tasks' }[name];
    // 작업함(12-07): 제안서 확정본·담당자 안내의 [작업함으로 이동]·[내 작업함으로 가기]. 열 수 없으면 소리 나는 안내(#ts-live)로 알린다.
    if (id && root.app && root.app.openNavItem) {
      if (root.app.openNavItem(id) !== false) return;
    }
    if (name === 'tasks') { const lv = el('ts-live'); if (lv) lv.textContent = '작업함을 열 수 없습니다. 왼쪽 메뉴의 [작업함]에서 여세요.'; }
  }
  // [이전]/[다음] — 누른 단추에 포커스를 남긴다(연달아 누를 수 있게). 끝에서 그 단추가 꺼지면 반대 단추로.
  function stepBy(d) {
    const c = stepCtx();
    if (!c) return;
    const i = S.stepIdx + d, last = c.pt.STEPS.length - 1;
    const keep = d > 0 ? (i >= last ? 'ts-prev' : 'ts-next') : (i <= 0 ? 'ts-next' : 'ts-prev');
    const sel = '[data-act="' + keep + '"]';
    const live = i >= 0 && i <= last ? c.pt.liveText(c.v, c.row, c.marks, i) : '';
    selectStep(i, sel);
    return { sel: sel, live: live };      // 호출자가 이어서 상세를 다시 받을 때 포커스·알림을 되살리는 데 쓴다
  }
  // 제안 준비 현황 표의 그 줄(손으로 체크하는 칸의 값·체크 권한). scope를 주면 그 범위만, 없으면 내 작업 → 부서 순으로 찾는다.
  function loadBoardRow(id, scope) {
    const pbd = root.prepboard;
    if (!root.preptask || !pbd || !pbd.boardUrl) return;
    const token = S.boardSeq = ++reqSeq;
    const order = pbd.scopeValid(scope) ? [scope] : ['mine', 'dept'];
    if (!S.board) S.boardLoading = true;
    (function next(k) {
      req('GET', pbd.boardUrl(order[k], true), undefined, ui('prep_dashboard', 'refresh')).then(function (d) {
        if (token !== S.boardSeq || S.selected !== id) return;
        if (d && d.view === 'IT') { S.boardLoading = false; repaintKeep(); return; }   // 전산 응답은 영업 줄 모양이 아니다 — 줄을 찾지 않는다
        const rows = d && Array.isArray(d.rows) ? d.rows : [];
        const row = rows.filter(function (r) { return r && str(r.bid_case_id) === id; })[0] || null;
        if (!row && k + 1 < order.length) { next(k + 1); return; }
        S.boardLoading = false;
        if (row && !Object.keys(S.markBusy).length) {   // 칸을 저장하는 중이면 그 응답이 값을 맞춘다
          S.board = { row: row, marks: Array.isArray(d.marks) ? d.marks : [], scope: order[k] };
          if (S.stepAuto) S.stepIdx = -1;
        }
        repaintKeep();
      }).catch(function () {
        if (token !== S.boardSeq || S.selected !== id) return;
        S.boardLoading = false;
        repaintKeep();
      });
    })(0);
  }
  // 칸 체크 — 제안 준비 현황 표와 같은 주소. 상세 안에서 누르면 prep_detail/dash_check(NEXT 121 ②), 2단계 [다음] 확인은 via = prep_detail/notice_confirm(N1).
  function onMark(cd, mark, via) {
    const c = stepCtx(), pbd = root.prepboard, bd = S.board;
    if (!c || !pbd || !bd || !bd.row || !S.selected || !cd || S.markBusy[cd]) return;
    const id = S.selected, row = bd.row, s0 = S;
    // 결과발표 '탈락'(마무리 전)은 요청 전에 확인 창 — 같은 값 검사보다 앞이라 옛 탈락 건(lost_finish.can_finish)에서 '탈락'을 다시 골라도 창이 뜬다(12-13).
    // 확정 취소 결재 대기(REOPEN_PENDING)가 있으면 창 없이 기존 흐름(서버 409 문구)을 따른다. [취소]·Esc·바깥이면 요청도 칸 변경도 없다.
    const lf = (c.v && c.v.lost_finish) || {};
    const wantFin = cd === 'RESULT' && mark === 'LOST' && lf.finished !== true && prep.leadLockReason(c.v) !== 'REOPEN_PENDING' && !!pbd.askFinish;
    if (wantFin && !S.markBusy[cd]) {
      pbd.askFinish().then(function (yes) {
        if (!yes || s0 !== S || S.selected !== id || S.board !== bd || S.markBusy[cd]) return;
        sendMark(true);
      });
      return;
    }
    if (c.pt.cellState(row, cd, bd.marks).mark === mark) return;   // 같은 값은 요청하지 않는다
    sendMark(false);
    function sendMark(finish) {
    const cur = c.pt.cellState(row, cd, bd.marks);
    if (!finish && cur.mark === mark) return;
    const prev = row.cells && row.cells[cd] ? row.cells[cd] : { mark_cd: 'NONE', rev_no: 0 };
    const label = c.pt.colLabel(cd);
    const v = S.detail && S.detail.view;
    const prevLf = v ? v.lost_finish : undefined, prevRowFin = row.lost_finished;
    S.markBusy[cd] = true;
    clearNotices();
    row.cells = row.cells || {};
    row.cells[cd] = Object.assign({}, prev, { mark_cd: mark });   // 고른 값을 바로 그린다
    if (cd === 'RESULT' && v) {   // 마무리는 바로 '-'로, 다른 값으로 바꾸면 바로 풀린다(실패하면 되돌린다)
      v.lost_finish = Object.assign({}, prevLf || {}, { finished: finish, can_finish: false });
      row.lost_finished = finish;
    }
    repaintKeep();
    req('PUT', base(id) + '/board-checks/' + encodeURIComponent(cd), pbd.checkBody(mark, cur.revNo, finish), finish ? ui('prep_detail', pbd.FIN_BUTTON) : via || ui('prep_detail', 'dash_check')).then(function (res) {
      if (s0 !== S || S.selected !== id || S.board !== bd) return;
      delete S.markBusy[cd];
      row.cells[cd] = Object.assign({}, prev, res && res.cell && typeof res.cell === 'object' ? res.cell : { mark_cd: mark });
      if (cd === 'RESULT' && res && typeof res.lost_finished === 'boolean') {
        row.lost_finished = res.lost_finished;
        const v2 = S.detail && S.detail.view;
        if (v2 && v2.lost_finish) v2.lost_finish = Object.assign({}, v2.lost_finish, { finished: res.lost_finished });
      }
      if (finish) {   // 낭독은 마무리 문구, 팀장을 못 찾았으면 상단 경고 띠(쪽지가 1통 이상 갔으면 띠 없음)
        setFlash(pbd.finishOkText(res && res.notified_count));
        if (res && res.notify_unresolved === true) S.finNotify = id;
      } else if (!res || res.saved !== false) setFlash(pbd.saveOk(label, pbd.markNameAt(bd.marks, mark, cd)));
      if (cd === 'RESULT') S.refocus = '[data-act="mark"][data-col="RESULT"][data-mk="' + mark + '"]';   // 다시 그려도 커서가 그 단추에 남는다(확인 창이 돌려줄 자리가 사라지므로)
      repaintKeep();
      if (/^BOARD_(SECRETARIAT|AUDIT|COMPLIANCE)$/.test(cd) || (cd === 'RESULT' && (finish || (prevLf && prevLf.finished === true)))) refreshStages(id);   // 이사회 구획 6의 끝남·완료 판정, 마무리 기록(누가·언제)은 서버가 정한다
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id || S.board !== bd) return;
      delete S.markBusy[cd];
      row.cells[cd] = prev;
      if (cd === 'RESULT') { row.lost_finished = prevRowFin; const v3 = S.detail && S.detail.view; if (v3) v3.lost_finish = prevLf; }
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      setPerr(pbd.saveError(e && e.status, e && e.detail && typeof e.detail === 'object' ? str(e.detail.code) : '', { inst: caseName() || str(row.institution_name), col: label, msg: e && e.detail && typeof e.detail === 'object' ? str(e.detail.message) : '' }));
      repaintKeep();
    });
    }
  }

  // ── 제안서 작성 1단계 '제안서 작성기한' — GET·PUT …/prep/plan-dates 의 PROPOSAL 목표일. 영업(담당)이 고친다. ──
  // S.pd = { bid, state('loading'|'ok'|'err'), d(GET 응답), busy, err } — 건을 떠나면 resetSteps가 비운다. GET은 접근 이력이 남으므로 건마다 한 번(저장·다시 시도 때만 다시).
  // 마감일 조회(GET)는 접근 감사가 남으므로 제안서 작성 구간 1단계(PREP_PLAN)를 실제로 연 때만 부른다(12-07 qa P2-3).
  // 1구간 열람 허가(view_basis PROPOSAL_GRANT_PREP)이거나 2구간 접근(access.sections.proposal)이 NONE 인 사람은 서버가 404 이므로 부르지 않는다(칸은 '확인할 수 없음').
  // 제안서 담당자(PROPOSAL_ASSIGNEE)도 부르지 않는다 — 마감일은 상세의 proposal_due 를 읽기용으로 보인다(dueBoxHtml).
  prep.wantPlanDue = function (view, stepId, access) {
    if (stepId !== 'PREP_PLAN' || !view || typeof view !== 'object') return false;
    if (view.view_basis === 'PROPOSAL_GRANT_PREP' || view.view_basis === 'PROPOSAL_ASSIGNEE' || view.view_basis === 'PROPOSAL_HISTORY' || view.view_basis === 'PROPOSAL_TEAM') return false;   // PROPOSAL_TEAM = 전산팀장이 팀원 진행 건을 2구간 읽기 전용으로 연 근거(12-15)
    if (access && access.sections && access.sections.proposal === 'NONE') return false;
    return true;
  };
  // 상세를 연 근거가 제안서 담당자(전산·디자이너, PROPOSAL_ASSIGNEE)이거나 1구간 열람 허가(PROPOSAL_GRANT_PREP)면 현황 표의 그 줄(prep/board)·기관 요약 양식·기관장 카드는 서버가
  // 403·404(+실패 감사 DENIED)로 막는다 — 처음부터 부르지 않는다(감사 소음, 12-07). 그 밖(근거 없음·옛 서버 포함)은 지금처럼 부른다.
  prep.NO_SIDE_BASIS = ['PROPOSAL_ASSIGNEE', 'PROPOSAL_GRANT_PREP', 'CASE_HISTORY', 'PROPOSAL_HISTORY', 'PROPOSAL_TEAM'];   // CASE_HISTORY(184 이력 화면) = 끝난 건 읽기 전용 — 현황 표 줄·양식·기관장 카드를 따로 부르지 않는다
  prep.wantBoardRow = function (view) {
    return !(view && typeof view === 'object' && prep.NO_SIDE_BASIS.indexOf(view.view_basis) >= 0);
  };
  prep.wantInstExtras = function (view) { return prep.wantBoardRow(view); };   // forms/INST_SUMMARY·headcard — 같은 규칙
  function pdNow() { return S.pd && S.pd.bid === S.selected ? S.pd : null; }
  function atPlanStep() {
    const c = stepCtx();
    return c && c.pt.STEPS[c.pt.clampIdx(S.stepIdx)].id === 'PREP_PLAN';
  }
  function readyFinalDue() {
    const pd = pdNow(), pt = root.preptask, f = pt.finalDueOf(pd, S.board && S.board.row), input = el('pd-final-date');
    if (pd && (pd.state === 'loading' || pd.busy)) return false;
    if (pd && pd.state === 'err') {
      const retry = el('pd-retry');
      if (retry) retry.focus();
      return false;
    }
    // 작성기한도 필수(12-15): 칸이 있는 화면(고칠 수 있음·안 잠김)에서 비면 막는다. 두 칸 다 비면 커서·흔들기는 작성기한만, 문장은 둘 다.
    const due = el('pd-date');
    if (pd && due && !String(due.value || '').trim()) {
      if (f.canEdit && input && !String(input.value || '').trim()) flagPlanDue(pd, true, dueEmptyMsg(true, input), true);
      flagPlanDue(pd, false, dueEmptyMsg(false, due));
      return false;
    }
    // 저장 안 한 날짜는 먼저 저장하고 openNextAsk 로 다시 온다. 공고 마감일 먼저(작성기한은 마감일 앞이어야 하는 서버 검사). 실패·거절이면 done 이 안 불려 머문다.
    if (f.canEdit && input && !(input.value && input.value === f.date)) { onPlanDue(true, openNextAsk); return false; }
    if (pd && due && String(due.value).trim() !== pt.planDueOf(pd).date) { onPlanDue(false, openNextAsk); return false; }
    return true;
  }
  // o.keep: 저장 뒤 다시 읽는 동안 지금 칸(입력·[저장])을 그대로 두고(비활성) 끝나면 o.refocus 로 포커스를 돌려준다(12-07 qa P3)
  function loadPlanDue(id, o) {
    const pt = root.preptask, v = S.detail && S.detail.view, x = o || {};
    if (!pt || !v || pt.sdLater(v) || str(v.state_cd) === 'CANCELLED') return;   // 담당자 지정 전·끝난 건은 마감일 칸이 없다(그리지도 않는다)
    if (!x.force && S.pd && S.pd.bid === id && S.pd.state === 'ok') return;
    const keep = x.keep === true && S.pd && S.pd.bid === id && S.pd.state === 'ok' && S.pd.d;
    const pd = { bid: id, state: keep ? 'ok' : 'loading', d: keep || null, busy: !!keep,
      err: str(x.err), finalErr: str(x.finalErr) };
    S.pd = pd;
    req('GET', base(id) + '/plan-dates', undefined, ui('prep_detail', 'plan_open')).then(function (d) {
      if (S.pd !== pd) return;
      pd.state = 'ok'; pd.d = d && typeof d === 'object' ? d : {}; pd.busy = false;
      if (atPlanStep()) {
        const f = pt.finalDueOf(pd, S.board && S.board.row), active = document.activeElement;
        if (x.refocus) S.refocus = x.refocus;
        else if (f.canEdit && !f.date && !(active && active.matches('input, textarea, select'))) S.refocus = '#pd-final-date';
      }
      repaintKeep();
      if (x.done && atPlanStep()) x.done();
    }).catch(function (e) {
      if (S.pd !== pd) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      pd.state = 'err';   // 404(보지 못하는 사람)·오류 모두 '확인할 수 없음' — 값을 숨긴다
      repaintKeep();
    });
  }
  // 칸 오류(DESIGN 입력 오류 흔들기): 다시 그리지 않고 지금 칸에 표시한다 — 적다 만 날짜가 지워지지 않게.
  function flagPlanDue(pd, final, msg, noFocus) {
    const inp = el(final ? 'pd-final-date' : 'pd-date'), errId = final ? 'pd-final-err' : 'pd-err', errKey = final ? 'finalErr' : 'err';
    const p = el(errId), badKey = final ? 'finalBad' : 'dueBad';
    pd[errKey] = msg;
    pd[badKey] = true;
    if (!inp) return;
    if (p) p.textContent = msg;
    const hint = final ? el('pd-final-hint') : null, demote = !!hint && hint.className === 'pa-err';   // 오류 문장이 떠 있는 동안 '미확인'은 낮춘다
    if (demote) hint.className = 'pa-note';
    inp.addEventListener('input', function () { pd[errKey] = ''; pd[badKey] = false; if (demote) hint.className = 'pa-err'; }, { once: true });   // 다음 다시 그리기에 옛 오류가 살아나지 않게
    if (root.dlg && root.dlg.flag) root.dlg.flag(inp, { by: errId, focus: !noFocus });
  }
  // 빈 칸 문장 — 연·월·일 일부만 적으면 value 는 빈 값이라 badInput 으로 가른다.
  function dueEmptyMsg(final, inp) {
    const K = root.preptask.T.p4;
    if (inp && inp.validity && inp.validity.badInput) return root.dlg.dateBadMsg(final ? K.finalDueHead : K.dueHead);
    return final ? K.finalDueNeed : K.dueNeed;
  }
  function onPlanDue(final, afterSave) {
    const pt = root.preptask, pd = pdNow();
    if (!pt || !pd || pd.state !== 'ok' || pd.busy || !S.selected) return;
    const inputId = final ? 'pd-final-date' : 'pd-date', sel = '#' + inputId, errKey = final ? 'finalErr' : 'err';
    const f = final ? pt.finalDueOf(pd, S.board && S.board.row) : pt.planDueOf(pd);
    const inp = el(inputId), date = str(inp && inp.value).trim();
    if (!f.canEdit) return;
    if (!date) { flagPlanDue(pd, final, dueEmptyMsg(final, inp)); return; }
    const id = S.selected, s0 = S;
    const step = final ? 'FINAL_SUBMIT_DUE' : 'PROPOSAL';
    pd.busy = true; pd[errKey] = ''; pd[final ? 'finalBad' : 'dueBad'] = false; S.refocus = sel;
    paintCase();
    req('PUT', base(id) + '/plan-dates/' + step, { plan_date: date, tbd: false, base_rev: f.rev }, ui('prep_detail', 'plan_set')).then(function () {
      if (s0 !== S || S.selected !== id || S.pd !== pd) return;
      invalidateCache();
      const current = el(inputId);
      if (current) current.defaultValue = date;
      setFlash(final ? pt.T.p4.finalDueSaved : pt.T.p4.dueSaved);
      loadPlanDue(id, { force: true, keep: true, refocus: sel, done: afterSave });
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id || S.pd !== pd) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const det = e && e.detail && typeof e.detail === 'object' ? e.detail : {};
      const msg = det.code === 'NOTICE_DUE_EXISTS' ? pt.T.p4.finalDueLocked : pt.stageErrText('date', e && e.status, str(det.code), e && e.detail, null);
      if (atPlanStep()) S.refocus = sel;
      if (e && e.status === 409) {
        const current = el(inputId);
        if (current) current.value = current.defaultValue;
        loadPlanDue(id, { force: true, keep: true, refocus: sel, [errKey]: msg });
        return;
      }
      pd.busy = false; pd[errKey] = msg;
      paintCase();
      if (e && e.status === 400 && (det.code === 'DUE_AFTER_OFFICIAL' || det.code === 'BAD_DATE') && atPlanStep()) flagPlanDue(pd, final, msg);
    });
  }
  // 제안서 공고 마감일의 직접 입력을 지워 공고 상태 기록·공고 자료 값으로 돌아간다(12-16). PUT …/plan-dates/FINAL_SUBMIT_DUE { plan_date: null }
  function onFinalClear() {
    const pt = root.preptask, pd = pdNow();
    if (!pt || !pd || pd.state !== 'ok' || pd.busy || !S.selected) return;
    const f = pt.finalDueOf(pd, S.board && S.board.row);
    if (!f.canClear) return;
    const id = S.selected, s0 = S, sel = '#pd-final-date';
    pd.busy = true; pd.finalErr = ''; pd.finalBad = false; S.refocus = sel;
    paintCase();
    req('PUT', base(id) + '/plan-dates/FINAL_SUBMIT_DUE', { plan_date: null, tbd: false, base_rev: f.rev }, ui('prep_detail', 'plan_set')).then(function () {
      if (s0 !== S || S.selected !== id || S.pd !== pd) return;
      invalidateCache();
      setFlash(pt.T.p4.finalDueCleared);
      loadPlanDue(id, { force: true, keep: true, refocus: sel });
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id || S.pd !== pd) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const det = e && e.detail && typeof e.detail === 'object' ? e.detail : {};
      const msg = pt.stageErrText('date', e && e.status, str(det.code), e && e.detail, null);
      if (e && e.status === 409) { loadPlanDue(id, { force: true, keep: true, refocus: sel, finalErr: msg }); return; }
      pd.busy = false; pd.finalErr = msg;
      paintCase();
    });
  }
  // ── 제안서 작성 4단계 '제안발표(PT)' 발표 일시·장소 저장(12-11 A안) — PUT …/prep/presentation (서버 계약: backend-dev 2026-12-11_0219 4절) ──
  // S.pt = { bid, busy, err } — 건을 떠나면 resetSteps가 비운다. 날짜·시각·장소를 한 번에 저장(결재 없음). 적던 값은 BOARD_DRAFT_IDS(pt-date·pt-time·pt-place)로 다시 그려도 남는다.
  function ptNow() { return S.pt && S.pt.bid === S.selected ? S.pt : null; }
  function onPtSave() {
    const pt = root.preptask, v = S.detail && S.detail.view, id = S.selected, s0 = S;
    if (!pt || !v || !id || (ptNow() && ptNow().busy)) return;
    const info = pt.ptInfoOf(v), d = el('pt-date'), tm = el('pt-time'), pl = el('pt-place');
    if (info.state !== 'ok' || !info.canEdit || !d || !tm || !pl) return;
    const r = pt.ptSaveBody(info, { date: d.value, time: timeSel.read(el, 'pt-time'), place: pl.value });
    if (r.err) { S.pt = { bid: id, busy: false, err: r.err }; S.refocus = r.focus; paintCase(); return; }
    const st = S.pt = { bid: id, busy: true, err: '' };
    S.refocus = '#pt-save';
    paintCase();
    req('PUT', base(id) + '/presentation', r.body, ui('prep_detail', 'pt_save')).then(function () {
      if (s0 !== S || S.selected !== id || S.pt !== st) return;
      S.pt = null; invalidateCache(); dropBoardDraft();   // 저장한 값이 곧 서버 값 — 초안을 버리고 상세를 다시 읽는다
      setFlash(pt.T.p4.ptSaved);
      S.refocus = '#pt-save';
      loadDetail(id);
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id || S.pt !== st) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const det = e && e.detail && typeof e.detail === 'object' ? e.detail : {};
      st.busy = false; st.err = pt.ptErrText(e && e.status, str(det.code));
      S.refocus = '#pt-save';
      if (pt.ptErrReload(e && e.status)) { invalidateCache(); loadDetail(id); return; }   // 먼저 고쳐졌거나 상태·권한이 바뀜 — 최신 상세를 읽는다(적은 값은 초안으로, 오류 글은 S.pt로 남는다)
      paintCase();
    });
  }
  // 칸 값이 저장값과 다르면 [저장]에 is-unsaved·옆 글자, 글자 수도 맞춘다. 칸이 없으면(고칠 수 없는 사람·읽기 잠금) 아무것도 하지 않는다.
  function syncPtDirty() {
    const d = el('pt-date'), tm = el('pt-time'), pl = el('pt-place');
    if (!d || !tm || !pl) return;
    const c = el('pt-cnt'), b = el('pt-save'), s = el('pt-st'), pt = root.preptask, v = S.detail && S.detail.view;
    if (c) c.textContent = pl.value.length + '/' + (pt ? pt.T.p4.ptPlaceMax : 100);
    if (!pt || !v || !b) return;
    const on = pt.ptDirty(pt.ptInfoOf(v), { date: d.value, time: timeSel.read(el, 'pt-time'), place: pl.value }), txt = on ? pt.T.p4.ptDirty : '';
    b.classList.toggle('is-unsaved', on);
    if (s) { s.classList.toggle('is-dirty', on); if (s.textContent !== txt) s.textContent = txt; }   // 같은 글을 다시 넣지 않는다(aria-live 되풀이 방지)
  }
  // 협약식 일시·장소(7-b, 12-11): 발표 일시·장소와 같은 방식. S.cer = { bid, busy, err }, 적던 값은 BOARD_DRAFT_IDS(cer-*)로 남는다.
  function cerNow() { return S.cer && S.cer.bid === S.selected ? S.cer : null; }
  function onCerSave() {
    const pt = root.preptask, s0 = S, id = S.selected, v = S.detail && S.detail.view;
    if (!pt || !v || !id || (cerNow() && cerNow().busy)) return;
    const info = pt.cerInfoOf(v), d = el('cer-date'), tm = el('cer-time'), pl = el('cer-place');
    if (info.state !== 'ok' || !info.canEdit || !d || !tm || !pl || pt.finCell(v, 'CEREMONY')) return;   // 탈락 마무리면 저장 요청 없음(12-14)
    const r = pt.cerSaveBody(info, { date: d.value, time: timeSel.read(el, 'cer-time'), place: pl.value });
    if (r.err) { S.cer = { bid: id, busy: false, err: r.err }; S.refocus = r.focus; paintCase(); return; }
    const st = S.cer = { bid: id, busy: true, err: '' };
    S.refocus = '#cer-save';
    paintCase();
    req('PUT', base(id) + '/ceremony', r.body, ui('prep_detail', 'ceremony_save')).then(function () {
      if (s0 !== S || S.selected !== id || S.cer !== st) return;
      S.cer = null; invalidateCache(); dropBoardDraft();
      setFlash(pt.CER.saved);
      S.refocus = '#cer-save';
      loadDetail(id);
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id || S.cer !== st) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const det = e && e.detail && typeof e.detail === 'object' ? e.detail : {};
      st.busy = false; st.err = pt.cerErrText(e && e.status, str(det.code));
      S.refocus = '#cer-save';
      if (pt.ptErrReload(e && e.status)) { invalidateCache(); loadDetail(id); return; }
      paintCase();
    });
  }
  function syncCerDirty() {
    const d = el('cer-date'), tm = el('cer-time'), pl = el('cer-place');
    const b = el('cer-save'), s = el('cer-st'), pt = root.preptask, v = S.detail && S.detail.view;
    if (!d || !tm || !pl || !b || !pt || !v) return;
    const on = pt.ptDirty(pt.cerInfoOf(v), { date: d.value, time: timeSel.read(el, 'cer-time'), place: pl.value }), txt = on ? pt.T.p4.ptDirty : '';
    b.classList.toggle('is-unsaved', on);
    if (s) { s.classList.toggle('is-dirty', on); if (s.textContent !== txt) s.textContent = txt; }
  }
  // 3단계 아래 [제출](12-07): 영업팀장 확인을 올린다(POST …/proposal-submit, 본문 {}). 성공하면 상세를 다시 읽고 대기 줄(#ts-sub-state)로 포커스.
  // 다시 읽는 동안(loading 그리기)은 afterPaint 를 부르지 않으므로 S.refocus 가 끝난 그리기까지 남는다(doAct 와 같은 방식).
  function onSubmit() {
    const pt = root.preptask, s0 = S, id = S.selected, v = S.detail && S.detail.view;
    if (!pt || !id || !v || (S.sub && S.sub.bid === id && S.sub.busy)) return;
    if (pt.submitOf(v, v.prep4).state !== 'on') return;
    const sb = { bid: id, busy: true, err: '', missing: [] };
    S.sub = sb; S.refocus = '[data-act="sub-go"]';
    paintCase();
    req('POST', base(id) + '/proposal-submit', {}, ui('prep_detail', 'proposal_submit')).then(function () {
      if (s0 !== S || S.selected !== id || S.sub !== sb) return;
      S.sub = null; invalidateCache(); dropBoardDraft();
      setFlash(pt.T.p4.subOk);
      S.refocus = '#ts-sub-state';
      loadDetail(id);
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id || S.sub !== sb) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const det = e && e.detail && typeof e.detail === 'object' ? e.detail : {}, code = str(det.code);
      if (e && e.status === 409 && (code === 'SUBMIT_PENDING' || code === 'ALREADY_SUBMITTED')) {   // 그 사이 상태가 바뀜 — 다시 읽어 지금 상태를 보인다
        S.sub = null; invalidateCache(); S.refocus = '#ts-sub-state'; loadDetail(id); return;
      }
      sb.busy = false;
      if (e && e.status === 409 && code === 'WATCH_GOAL_REQUIRED') {   // 관심 건(NEXT 179): 본문 오류 줄 대신 팝업. 팝업을 못 열 때만 상태 줄(submitErrText)
        S.sub = null; S.refocus = '[data-act="sub-go"]';
        if (!openWatchGoalPop('submit', e)) { S.sub = sb; sb.err = pt.submitErrText(409, code); }
        paintCase();
        return;
      }
      sb.missing = e && e.status === 409 && code === 'SUBMIT_INCOMPLETE' && Array.isArray(det.missing) ? det.missing : [];
      sb.err = sb.missing.length ? '' : pt.submitErrText(e && e.status, code);
      S.refocus = '[data-act="sub-go"]';
      paintCase();
    });
  }

  // 관심 건 '목표 기관 결재 먼저' 팝업(NEXT 179, design-reviewer 12-13). e = 409 오류(detail 에 goal_request·can_request_goal) 또는 viewer 모양 { goal_request, can_request_goal, message }.
  // 결재 창이 열려 보내면 flash 줄에 결과, 이어서 상세를 다시 읽는다(viewer.goal_request 가 MINE 으로 바뀐다). 못 열면 false.
  function openWatchGoalPop(entry, e) {
    const g = root.guide, v = (S.detail && S.detail.view) || {}, vw = v.viewer || {}, id = S.selected, s0 = S;
    if (!g || !g.openWatchGoalFor || !id) return false;
    let wd = e && (e.status === 409 || e.detail) ? g.watchGoalOf(e) : { state: str(e && e.goal_request), can: !!(e && e.can_request_goal === true), message: '' };
    if (!wd.state) wd = { state: str(vw.goal_request), can: vw.can_request_goal === true, message: wd.message };
    if (!wd.state) return false;
    wd.mode = g.modeOf(wd.mode) || g.modeOf(vw.goal_change_mode);   // 409 값 → prep viewer 값 → (없으면 guide 가 dash.goalModeNow())
    const back = entry === 'assign' ? '#pa-asg-open' : '[data-act="sub-go"]';
    return g.openWatchGoalFor({ entry: entry, fallback: back, screen: 'prep_detail', wd: wd,
      rec: { institutionId: str(v.institution_id), name: str(v.institution_name), region: '' },
      flash: function (t) { if (s0 === S && S.selected === id) setFlash(t); },
      repaint: function () { if (s0 === S && S.selected === id) { invalidateCache(); S.refocus = back; loadDetail(id); } },
      alive: function () { return s0 === S && S.selected === id; } });
  }

  function onReopen() {
    const id = S.selected, ro = S.reopen, s0 = S;
    if (!id || !ro || ro.bid !== id || ro.busy) return;
    const reason = str(ro.reason).trim();
    if (!reason || reason.length > 200) { ro.err = '취소 사유를 1~200자로 입력하세요.'; S.refocus = '#ts-reopen-reason'; paintCase(); return; }
    ro.busy = true; ro.err = ''; paintCase();
    req('POST', base(id) + '/proposal-submit/reopen', { section_cd: 'PROPOSAL', reason: reason, skip_approval: false }, ui('prep_detail', 'proposal_reopen')).then(function () {
      if (s0 !== S || S.selected !== id || S.reopen !== ro) return;
      S.reopen = null; invalidateCache(); S.refocus = '#ts-sub-state'; loadDetail(id);
    }).catch(function (e) {
      if (s0 !== S || S.selected !== id || S.reopen !== ro) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      if (e && (e.status === 403 || e.status === 404 || e.status === 409)) { S.reopen = null; invalidateCache(); S.refocus = '#ts-sub-state'; loadDetail(id); return; }
      ro.busy = false; ro.err = e && e.status === 400 ? '취소 사유를 확인하세요.' : '취소 요청을 보내지 못했습니다. 다시 시도하세요.';
      S.refocus = '#ts-reopen-reason'; paintCase();
    });
  }

  // o.popup: 건을 연 경우에만 true(목록 선택·화면 열림·다시 시도). 쓰기 뒤 재조회는 옵션 없음 = 입찰 없음 팝업을 또 띄우지 않는다.
  function loadDetail(id, o) {
    const popup = !!(o && o.popup);
    const token = S.seq = ++reqSeq;
    S.stSeq = ++reqSeq;   // 진행 중인 5·6·7단계 재조회(refreshStages) 응답은 새 상세를 덮지 못하게 무효화한다
    S.detail = { loading: true };
    if (!S.dGate) S.dGate = skel.gate({ slow: function (on) { skel.slowBand(el('pp-case'), on); } });
    S.dGate.start('first');   // 8초 넘게 걸리면 응답 대기 띠(끝나면 end가 뗀다)
    paintCase();
    req('GET', base(id), undefined, ui(S.fromBoard ? 'prep_dashboard' : 'prep_detail', 'open')).then(function (view) {
      const vw = (view && view.viewer) || {};
      const tasks = (view && view.tasks) || [];
      // 사용자 11-25: '기관 정보 요약' 과제의 화면 이름
      tasks.forEach(function (t) { if (t && t.task_cd === 'T1') t.name = prep.T1_NAME; });
      const wantAttach = tasks.length > 0 && !!(vw.is_assignee || vw.is_head || myRole() === prep.LEAD) && !(view && view.view_basis === 'PROPOSAL_GRANT_PREP');   // 허가 열람은 첨부 목록이 404
      return Promise.all([
        view && view.state_cd === 'CANCELLED'
          ? req('GET', base(id) + '/history', undefined, ui('prep_history', 'history_open')).catch(function () { return []; })
          : Promise.resolve([]),
        wantAttach ? req('GET', base(id) + '/attachments', undefined, ui('prep_detail', 'refresh')).catch(function () { return null; }) : Promise.resolve(null),
        PA() ? PA().load(id) : Promise.resolve(null),   // 구간별 열람 수준(12-07) — 상세를 그리기 전에 받아 가려질 구간의 내용이 DOM에 들어가지 않게 한다. 응답이 없으면 null = 지금 화면 그대로
      ]).then(function (r) { return { view: view, history: Array.isArray(r[0]) ? r[0] : [], attach: Array.isArray(r[1]) ? r[1] : null, access: r[2] || null }; });
    }).then(function (d) {
      if (token !== S.seq) return;
      S.dGate.end();
      S.detail = d;
      if (PA()) PA().afterDetail(id, d.access);   // 영업 개설 팀: 제안서 담당자 배정 상자 현황
      paintCase();   // 마감일은 paintCase 가 1단계(PREP_PLAN)를 그릴 때 건마다 한 번 받는다(12-07 qa P2-3)
      if (!prep.wantBoardRow(d.view)) { /* 전산(응답이 영업 줄 모양이 아닌 view:'IT')·디자이너 담당자·열람 허가자: 표의 줄을 받지 않는다 */ }
      else if (!S.board) loadBoardRow(id, '');            // 지도·현황판에서 바로 연 건: 표의 그 줄을 받아 온다
      else if (!popup) loadBoardRow(id, S.board.scope);   // 쓰기 뒤: 체크 권한·자동 칸이 바뀌었을 수 있다
      if (popup) maybeNobid();
    }).catch(function (e) {
      if (token !== S.seq) return;
      if (S.dGate) S.dGate.end();
      S.detail = { err: { status: e && e.status, detail: e && e.detail } };
      paintCase();
    });
  }

  function selectCase(id) {
    const row = rowOf(id);
    if (row && !row.canView) { clearNotices(); setPerr(T.noView); return; }
    S.selected = id;
    resetSteps(null);
    S.modal = null;
    S.confirm = null;
    S.showVoid = false;
    clearNotices();
    markSelected();
    S.nbSeen = '';
    loadDetail(id, { popup: true });
  }

  function refresh() {
    const role = myRole();
    const gate = prep.gateOf({ serverMode: root.store.isServerMode(), emp: myEmp(), role: role, direct: S.direct === true,   // direct = 담당 건 진입(열람 판정은 서버)
                               roleLabel: root.roles ? root.roles.roleLabel(role) : role });
    paintGate(gate);
    if (gate) return;
    showView();
    if (boardOn() && S.view === 'board') { root.prepboard.show(boardHooks()); return; }
    S.listState = S.rows.length ? 'ok' : 'loading';
    paintList();
    loadList();
    if (S.selected) loadDetail(S.selected, { popup: true }); else paintCase();
  }

  // ── 쓰기 공통 ──
  function taskName(cd) {
    const v = S.detail && S.detail.view;
    const t = v && (v.tasks || []).filter(function (x) { return x.task_cd === cd; })[0];
    return t ? str(t.name) : '과제';
  }
  function attachName(id) {
    const rows = (S.detail && S.detail.attach) || [];
    const r = rows.filter(function (x) { return str(x.attach_id) === str(id); })[0];
    return r ? str(r.name) : '파일';
  }
  function curTasks() { return ((S.detail && S.detail.view && S.detail.view.tasks) || []); }

  function handleError(e, where) {
    const info = prep.errorInfo(e && e.status, e && e.detail, curTasks(), where);
    S.confirm = null;
    const modalOpen = !!S.modal;
    if (modalOpen && info.after !== 'closeReload' && info.after !== 'reload') {
      const b = el('pp-m-err'); if (b) b.textContent = info.text;
      if (info.after === 'reason') { const r = el('pp-reason'); if (r) { r.setAttribute('aria-invalid', 'true'); r.focus(); } }
    } else {
      if (modalOpen) closeModal(false);
      setPerr(info.text);
    }
    if (info.after === 'reload' || info.after === 'closeReload') {
      if (S.selected) loadDetail(S.selected);
      reloadList();
    } else if (!modalOpen || info.after === 'keep') {
      paintCase();
    }
  }

  // call: () => Promise. o: { modal, refocus, focusTitle, where }
  function doAct(call, okText, o) {
    const x = o || {};
    if (S.busy || !S.selected) return;
    const id = S.selected;
    S.busy = true;
    setPerr('');
    if (S.modal) updateModalUi();
    return call().then(function (res) {
      S.busy = false;
      if (x.modal) closeModal(false);
      S.confirm = null;
      setFlash(typeof okText === 'function' ? okText(res) : okText);
      S.refocus = x.refocus || '';
      S.focusTitle = !!x.focusTitle;
      invalidateCache();
      loadDetail(id);
      reloadList();
    }).catch(function (e) {
      S.busy = false;
      if (S.modal) updateModalUi();
      if (x.offHide && prep.revNext(e && e.status, e && e.detail, false).kind === 'off') { S.revOff = true; paintCase(); return; }   // 판 기능 꺼짐 — 공용 오류 없이 판 단추와 함께 조용히 숨긴다
      handleError(e, x.where);
    });
  }

  function taskSel(cd) { return '[data-task="' + cd + '"] [data-act]'; }
  function onCheck(cd, on) {
    const name = taskName(cd);
    return doAct(function () {
      return req('POST', base(S.selected) + '/tasks/' + encodeURIComponent(cd) + '/' + (on ? 'check' : 'uncheck'), {}, ui('prep_detail', on ? 'check' : 'uncheck'));
    }, on ? T.okCheck(name) : T.okUncheck(name), { refocus: taskSel(cd), where: 'check' });
  }
  function onUncheckAsk(cd) {
    const v = S.detail && S.detail.view;
    if (v && AFTER_PLAN.indexOf(v.state_cd) >= 0) { S.confirm = { kind: 'uncheck', task: cd }; paintCase(); return; }
    onCheck(cd, false);
  }
  function askConfirm(kind) { S.confirm = { kind: kind }; paintCase(); }
  function cancelConfirm(refocusSel) { S.confirm = null; S.refocus = refocusSel || ''; paintCase(); }

  function watchLocked() { return !!(S.detail && S.detail.view && S.detail.view.viewer && S.detail.view.viewer.assignee_locked === true); }
  // 관심 건 주인이 담당에서 빠진 건(12-11 이전 시작분)의 복귀 — 기존 즉시 변경 끝점(별도 화면 ID 없음)
  function onOwnerRejoin() {
    const me = myEmp();
    if (!me) return;
    return doAct(function () {
      return req('POST', base(S.selected) + '/assignees/change', { add_emp_nos: [me], remove_emp_nos: [], reason: T.rejoinReason }, ui('prep_detail', 'assignee_change'));
    }, T.okRejoin, { focusTitle: true, where: 'change' });
  }
  // o(선택): { okText, refocus } — 주면 성공 문구·포커스를 바꾼다([제출] 요청 취소). 없으면 예전 그대로(개설 신청 회수).
  function onWithdraw(reqId, o) {
    if (S.busy || S.withdrawing) return;
    S.withdrawing = true;
    paintCase();            // 버튼이 '회수하는 중…'으로 바뀐다
    const x = o || {};
    const p = doAct(function () {
      return req('POST', '/approval-requests/' + encodeURIComponent(reqId) + '/cancel', {}, ui('prep_detail', 'withdraw'));
    }, x.okText || T.okWithdraw, x.refocus ? { refocus: x.refocus, where: 'withdraw' } : { focusTitle: true, where: 'withdraw' });
    if (p) p.then(function () {
      S.withdrawing = false;
      if (S.detail && !S.detail.loading && !S.detail.err) paintCase();
    });
  }

  // ── 파일 ──
  function onUploadPick(kind) {
    if (S.uploading) return;
    S.revOf = null;   // 새 판 올리기를 누르고 파일 고르기를 취소했던 흔적을 지운다
    S.upKind = prep.FILE_KINDS[str(kind)] ? str(kind) : 'T3';
    const inp = el('pp-file');
    if (!inp) return;
    inp.accept = prep.FILE_KINDS[S.upKind].accept || prep.FILE_ACCEPT;   // 발표 자료는 PPTX·PDF·DOCX, 나머지는 기존 형식
    inp.value = '';
    inp.click();
  }
  function onFileChosen() {
    const inp = el('pp-file');
    const f = inp && inp.files && inp.files[0];
    if (S.revOf && f && !S.uploading && !S.busy && S.selected) { onRevChosen(f); inp.value = ''; return; }   // [새 판 올리기]로 고른 파일(12-22)
    S.revOf = null;
    if (!f || S.uploading || S.busy || !S.selected) return;
    const id = S.selected;
    const form = new FormData();
    const kind = S.upKind || 'T3';
    form.append('task_cd', kind);
    form.append('file', f, f.name);
    S.uploading = kind;
    S.busy = true;
    setPerr('');
    paintCase();
    req('POST', base(id) + '/attachments', undefined, ui('prep_detail', 'attach_upload'), form).then(function (res) {
      S.uploading = false; S.busy = false;
      const okText = prep.uploadOkText(f.name, res);
      setFlash(okText);
      S.refocus = '[data-act="upload"][data-kind="' + kind + '"]';
      invalidateCache();
      if (kind === 'NOTICE') S.sc = null;   // 공고 원본이 바뀌었으니 선정 평가표를 다시 읽는다
      if (id === S.selected) loadDetail(id);
      if (kind !== 'T3') return;
      // 4단계 → 이사회 자료 초안 자동 작성(실패해도 올린 파일은 그대로)
      autoBoardDraft(id, f).then(function (r) {
        if (id !== S.selected || r.kind === 'skip') return;
        S.mat = null;   // 7단계 본문을 다시 읽게
        const T7 = root.preptask && root.preptask.T ? root.preptask.T : {};
        const tail = r.kind === 'saved' && T7.draftSaved ? T7.draftSaved(r.snapNo) : r.kind === 'same' ? T7.draftSame : r.kind === 'locked' ? T7.draftLocked : T7.draftFail;
        if (tail) setFlash(okText + ' ' + tail);
        repaintKeep();
      });
    }).catch(function (e) {
      S.uploading = false; S.busy = false;
      handleError(e, 'attach');
    });
    inp.value = '';
  }
  function onDownload(attachId, nameIn, inPopup) {
    const id = S.selected;
    const name = nameIn || attachName(attachId);
    req0('GET', base(id) + '/attachments/' + encodeURIComponent(attachId) + '/content', ui('prep_detail', 'attach_download')).then(function (blob) {
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = name;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(function () { URL.revokeObjectURL(url); }, 4000);
    }).catch(function (e) {
      const pe = inPopup ? el('pp-rev-err') : null;
      if (pe) pe.textContent = prep.errorInfo(e && e.status, e && e.detail, curTasks(), 'attach').text;   // 판 이력 팝업은 닫지 않고 그 안에 오류를 보인다
      else handleError(e, 'attach');
    });
  }
  // 내려받기 전용(JSON이 아닌 본문). 실패 본문만 JSON으로 읽는다.
  function req0(method, url, u) {
    const headers = u ? { 'X-Screen-Id': u.screen, 'X-Button-Id': u.button } : {};
    return fetch(url, { method: method, headers: headers }).then(function (r) {
      if (r.ok) return r.blob();
      return r.json().catch(function () { return {}; }).then(function (j) {
        const e = new Error('http ' + r.status);
        e.status = r.status;
        e.detail = j && j.detail;
        throw e;
      });
    });
  }
  // ── 7단계 [대본 Word 만들기…] (NEXT 113 ⑤) ──
  // 입력 창(#bs-dlg)은 열 때 body 직계로 붙이고 닫으면 뗀다(공통 dlg.js). 서버에 저장하지 않는다 — 적은 값은 이 건을 보는 동안 S.script에만 둔다(localStorage 금지, 기관 정보가 공용 PC에 남지 않게).
  // S.script = { bid, vals: {키: 값}, line, err, busy } — 결과 줄(#ts-script-line)의 글도 여기 있어 다시 그려도 남는다.
  function dropScript() {
    S.script = null;
    if (typeof document === 'undefined') return;
    const ov = el('bs-dlg');
    if (ov && root.dlg) root.dlg.close(ov, { restore: false });
    else if (ov) ov.remove();
  }
  function scriptFieldNode(id) { return el(id) || el(id + '-g'); }
  function scriptRead(sc) {   // 창의 칸 값을 sc.vals로 옮긴다(창이 없으면 그대로)
    const pt = root.preptask;
    if (!el('bs-dlg') || !pt) return sc.vals;
    pt.SCRIPT_FIELDS.forEach(function (f) {
      if (f.kind === 'radio') {
        const r = document.querySelector('input[name="' + f.id + '"]:checked');
        sc.vals[f.key] = r ? r.value : f.def;
      } else {
        const n = el(f.id);
        if (n) sc.vals[f.key] = n.value;
      }
    });
    return sc.vals;
  }
  function onScriptOpen() {
    const pt = root.preptask, dl = root.dlg, id = S.selected;
    if (!id || !pt || !pt.scriptDialogHtml || !dl || !dl.open || el('bs-dlg')) return;
    if (S.detail && S.detail.view && S.detail.view.view_basis === 'PROPOSAL_GRANT_PREP') return;   // 허가 열람은 대본 Word가 404
    const sc = S.script && S.script.bid === id ? S.script : (S.script = { bid: id, vals: {}, line: '', err: false, busy: false, aiMarks: {}, ai: null, opening: false });
    if (!sc.aiMarks) sc.aiMarks = {};
    if (sc.opening) return;
    if (!pt.aiGate((S.detail && S.detail.view) || {})) { openScriptDialog(sc, false); return; }   // 담당 영업·영업부장 + 4상태 밖이면 상태 조회도 하지 않는다
    sc.opening = true;   // 상태를 받는 동안(최대 5초) 창이 두 번 열리지 않게
    aiStatus().then(function (st) {
      sc.opening = false;
      if (S.script !== sc || S.selected !== sc.bid || el('bs-dlg')) return;   // 그 사이 다른 건으로 옮겼거나 이미 열렸다
      openScriptDialog(sc, st.on, st.models);
    });
  }
  // AI 초안 기능이 켜져 있는지 창을 열기 전에 받는다(열린 뒤 단추가 끼어들면 배치가 밀린다). enabled === true 만 켜짐으로 본다. 실패·시간 초과·꺼짐은 false = 단추 없음.
  function aiStatus() {
    const ctl = typeof AbortController === 'function' ? new AbortController() : null;
    const cut = ctl ? setTimeout(function () { ctl.abort(); }, 5000) : 0;
    return fetch('/llm/script-draft/status', ctl ? { signal: ctl.signal } : undefined)
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (j) { const on = !!j && j.enabled === true; return { on: on, models: on ? root.preptask.aiModels(j) : [] }; })
      .catch(function () { return { on: false, models: [] }; })
      .then(function (st) { if (cut) clearTimeout(cut); return st; });
  }
  function openScriptDialog(sc, aiOn, models) {
    const pt = root.preptask, dl = root.dlg;
    const v = (S.detail && S.detail.view) || {};
    const marked = Object.keys(sc.aiMarks).length > 0;   // 넣은 칸 표시는 기능이 꺼져 있어도 남는다
    // 초안은 저장되지 않는다 — 창을 열 때마다 새로. (sc.aiMarks만 건 단위로 간직)
    sc.ai = { on: !!aiOn, models: aiOn && models ? models : [], busy: false, run: 0, ctl: null, timer: 0, cut: 0, t0: 0, srMin: 0, timedOut: false, dead: false, hadResult: false, line: null, basis: [], boxes: {} };
    document.body.insertAdjacentHTML('beforeend', pt.scriptDialogHtml({ name: str(v.institution_name) || caseName(), vals: sc.vals, ai: { on: !!aiOn, slots: !!aiOn || marked, again: false, basis: [], models: sc.ai.models } }));
    const ov = el('bs-dlg');
    ov.addEventListener('click', function (e) {
      const b = e.target && e.target.closest ? e.target.closest('button') : null;
      if (!b) return;
      if (b.id === 'bs-cancel') dl.requestClose(ov);
      else if (b.id === 'bs-go') onScriptGo(sc);
      else if (b.id === 'bs-ai-go') aiGo(sc);
      else if (b.getAttribute('data-ai-act')) aiAct(sc, b.getAttribute('data-ai-act'), b.getAttribute('data-key'));
    });
    ov.addEventListener('input', function (e) {   // 여러 줄 칸의 글자 수
      const t = e.target;
      if (!t || t.tagName !== 'TEXTAREA') return;
      const n = el(t.id + '-n');
      if (n) n.textContent = pt.scriptCountText(t.value.length);
      aiInput(sc, t);
    });
    dl.open(ov, {
      focus: el('bs-round'),
      isDirty: function () { return pt.aiHold(sc.ai); },   // 만드는 중이거나 넣지 않은 초안이 있을 때만 닫기 확인(칸에 적은 글은 지금처럼 간직)
      get dirtyText() { return pt.aiDirtyText(pt.aiDirtyKind(sc.ai)); },
      onClose: function () { scriptRead(sc); aiClose(sc); ov.remove(); },   // 취소·성공 모두 값을 간직한다(다시 열면 그대로). 진행 중인 요청은 끊는다
      restoreFallback: function () { return document.querySelector('#pp-case [data-act="script-open"]') || el('pp-case-title'); }
    });
    aiRenderSlots(sc);   // 간직한 '넣은 칸' 표시를 다시 그린다
  }
  function scriptBusy(on) {
    const dl = root.dlg, pt = root.preptask;
    const go = el('bs-go'), cancel = el('bs-cancel');
    if (go) { dl.setDisabled(go, on); go.textContent = on ? pt.T.scriptBusy : pt.T.scriptGo; }
    dl.setDisabled(cancel, on);
    dl.line(el('bs-busy'), on ? pt.T.scriptBusyLine : '');
  }
  // 결과 줄: 성공이 '확정 전 초안'이면 접지 않는다(사실 안내), 그 밖의 성공은 8초 뒤 접는다(DESIGN 상태 줄 규칙)
  function scriptLine(sc, text, isErr, keep) {
    sc.line = text; sc.err = !!isErr;
    root.dlg.line(el('ts-script-line'), text, isErr);
    if (text && !isErr && !keep) {
      setTimeout(function () {
        if (S.script !== sc || sc.line !== text) return;
        sc.line = ''; root.dlg.line(el('ts-script-line'), '');
      }, 8000);
    }
  }
  function onScriptGo(sc) {
    const pt = root.preptask, dl = root.dlg;
    if (!sc || sc.busy || S.script !== sc) return;
    const vals = scriptRead(sc);
    pt.SCRIPT_FIELDS.forEach(function (f) { dl.clearInvalid(scriptFieldNode(f.id)); });
    dl.line(el('bs-err'), '');
    const bad = pt.scriptCheck(vals);
    if (bad.length) {
      bad.forEach(function (b, i) { dl.invalid(el(b.id), b.msg, { focus: i === 0 }); });
      return;
    }
    const id = sc.bid;
    sc.busy = true; scriptBusy(true);
    fetch(base(id) + '/board-script-docx', { method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Screen-Id': 'prep_detail', 'X-Button-Id': 'script_docx' }, body: JSON.stringify(scriptReqBody(sc, vals)) })
      .then(function (r) {
        if (r.ok) {
          const draft = r.headers && r.headers.get ? r.headers.get('X-Script-Draft') === 'Y' : false;
          const cd = r.headers && r.headers.get ? r.headers.get('Content-Disposition') : '';
          return r.blob().then(function (blob) { return { ok: true, blob: blob, name: pt.scriptFileName(cd), draft: draft }; });
        }
        return r.json().catch(function () { return {}; }).then(function (j) { return { ok: false, status: r.status, detail: j && j.detail }; });
      })
      .catch(function () { return { ok: false, status: 0 }; })
      .then(function (res) {
        sc.busy = false;
        if (el('bs-dlg')) scriptBusy(false);
        if (S.script !== sc) return;   // 그 사이 다른 건으로 옮겼다
        if (res.ok) {
          const url = URL.createObjectURL(res.blob), a = document.createElement('a');
          a.href = url; a.download = res.name;
          document.body.appendChild(a); a.click(); document.body.removeChild(a);
          setTimeout(function () { URL.revokeObjectURL(url); }, 4000);
          const ov = el('bs-dlg');
          if (ov && !pt.aiHold(sc.ai)) dl.close(ov);   // 만드는 중이거나 넣지 않은 AI 초안이 있으면 닫지 않는다(6분 걸린 초안이 말없이 사라지지 않게)
          else if (ov) dl.line(el('bs-busy'), pt.T.aiWordDone);   // AI 진행 줄(#bs-ai-line)을 덮지 않으려고 이미 있는 안내 줄(#bs-busy)에 쓴다
          scriptLine(sc, pt.scriptDoneText(res.draft), false, res.draft);
          return;
        }
        const er = pt.scriptError(res.status, res.detail);
        const node = er.id ? scriptFieldNode(er.id) : null;
        if (el('bs-dlg') && node) {
          dl.invalid(node, er.msg, { focus: true });
          const r1 = document.querySelector('input[name="' + er.id + '"]');   // 라디오 칸이면 첫 선택지로 커서
          if (r1) r1.focus();
        } else if (el('bs-dlg')) dl.line(el('bs-err'), er.msg, true);
        else scriptLine(sc, er.msg, true);   // 만드는 동안 창을 닫았다면 구간 줄에
      });
  }
  // ── 7단계 대본 'AI 초안'(NEXT 129, design-reviewer 11-27 0028_a50813cc) ──
  // sc.ai = 창을 연 동안의 실행 상태(닫으면 사라짐 — 초안은 저장하지 않는다), sc.aiMarks = { 칸key: { after, undo, prevMark } } '넣은 칸' 표시(건 단위로 간직).
  // 서버 요청은 한 번에 2칸(intro·effect). 도착해도 포커스를 옮기지 않는다. 늦게 온 응답은 run 번호로 버린다.
  // 서버가 준 글은 조립 함수(preptask.ai*Html — esc)나 textarea.value·textContent로만 칸에 넣는다(innerHTML 직접 대입 금지, security 11-27).
  function aiFieldOf(key) {
    const l = root.preptask.AI_FIELDS.filter(function (f) { return f.key === key; });
    return l.length ? l[0] : null;
  }
  function aiSay(sc, text) { const n = el('bs-ai-sr'); if (n) n.textContent = text; }   // 읽어 주는 곳 — 시작·2분마다·도착·오류에만 바꾼다
  function aiRenderLine(sc, tickOnly) {
    const pt = root.preptask, ai = sc.ai, node = el('bs-ai-line');
    if (!ai || !node) return;
    const l = ai.line, tn = el('bs-ai-time');
    if (tickOnly && tn && l && l.t) { tn.textContent = l.t; return; }   // 1초마다는 숫자만 바꾼다(단추 포커스가 풀리지 않게)
    const act = document.activeElement, hadFocus = !!act && node.contains(act);
    node.innerHTML = pt.aiLineHtml(l);
    node.className = l && l.err ? 'dlg-err' : 'dlg-hint';   // 둘은 패딩·선이 같아 높이가 흔들리지 않는다
    if (hadFocus) { const nb = node.querySelector('button') || el('bs-ai-go'); if (nb) nb.focus(); }
  }
  function aiRenderHead(sc) {
    const pt = root.preptask, ai = sc.ai;
    if (!ai || !ai.on) return;
    const go = el('bs-ai-go'), help = el('bs-ai-h'), bs = el('bs-ai-basis');
    if (go) {
      go.textContent = pt.aiGoText(ai.busy, ai.hadResult);
      if (ai.busy) go.setAttribute('aria-disabled', 'true'); else go.removeAttribute('aria-disabled');   // Tab은 머문다. 중복 요청은 aiGo가 막는다
    }
    const mg = el('bs-ai-model');
    if (mg) mg.disabled = !!ai.busy;   // 생성 중에는 고를 수 없다(끝·그만두기·실패에서 aiRenderHead가 풀어 준다)
    if (help) help.textContent = ai.hadResult ? pt.T.aiHelpAgain : pt.T.aiHelp;
    if (bs) { bs.innerHTML = pt.aiBasisHtml(ai.basis); bs.hidden = !ai.basis.length; }
    aiRenderLine(sc);
  }
  function aiRenderSlot(sc, key) {
    const pt = root.preptask, dl = root.dlg, f = aiFieldOf(key), node = f && el(f.id + '-ai-s'), ta = f && el(f.id);
    if (!node || !ta) return;
    const mark = sc.aiMarks[key] || null;
    node.innerHTML = pt.aiSlotHtml(f, { box: (sc.ai && sc.ai.boxes[key]) || null, mark: mark, append: ta.value.trim() !== '' });
    const aim = f.id + '-aim', cur = ta.getAttribute('aria-describedby');   // 칸에 들어가면 'AI 초안을 넣은 칸' 문장도 읽힌다
    const next = mark ? dl.mergeDescribedBy(cur, aim) : dl.removeDescribedBy(cur, aim);
    if (next) ta.setAttribute('aria-describedby', next); else ta.removeAttribute('aria-describedby');
  }
  function aiRenderSlots(sc) { root.preptask.AI_FIELDS.forEach(function (f) { aiRenderSlot(sc, f.key); }); }
  function aiEnd(ai) {   // 타이머·마감을 풀고 이 실행의 번호를 무효로 한다(늦게 온 응답·옛 타이머가 새 실행을 건드리지 않게)
    if (ai.timer) clearInterval(ai.timer);
    if (ai.cut) clearTimeout(ai.cut);
    ai.timer = 0; ai.cut = 0; ai.busy = false; ai.ctl = null; ai.run += 1;
  }
  function aiClose(sc) {   // 창을 닫을 때(확인 뒤 '버리고 닫기' 포함): 요청을 끊고 상태를 버린다. 칸의 글·'넣은 칸' 표시는 남기되 되돌리기는 거둔다
    const ai = sc.ai;
    if (!ai) return;
    const ctl = ai.ctl;
    ai.dead = true; aiEnd(ai);
    if (ctl) ctl.abort();
    Object.keys(sc.aiMarks).forEach(function (k) { sc.aiMarks[k].undo = null; sc.aiMarks[k].prevMark = null; });
    sc.ai = null;
  }
  function aiGo(sc) {
    const pt = root.preptask, ai = sc.ai;
    if (!ai || !ai.on || ai.dead || ai.busy || S.script !== sc) return;   // aria-disabled 단추는 눌러도 아무것도 하지 않는다
    const picked = ai.models.length ? document.querySelector('#bs-ai-model input[name="bs-ai-model"]:checked') : null;
    const model = picked ? picked.value : '';
    const run = ai.run + 1;
    ai.run = run; ai.busy = true; ai.timedOut = false; ai.t0 = Date.now(); ai.srMin = 0;
    ai.line = pt.aiLine({ kind: 'busy', sec: 0 });
    aiRenderHead(sc);   // 포커스는 단추에 그대로 둔다
    aiSay(sc, pt.T.aiSrStart);
    ai.timer = setInterval(function () { aiTick(sc, ai, run); }, 1000);
    const ctl = typeof AbortController === 'function' ? new AbortController() : null;
    ai.ctl = ctl;
    ai.cut = setTimeout(function () {   // 9분 — 서버 마감(480초)보다 길게
      if (ai.run !== run) return;
      ai.timedOut = true;
      if (ctl) ctl.abort(); else aiDone(sc, ai, run, { ok: false, status: 0 });
    }, pt.AI_FETCH_MS);
    const init = { method: 'POST', headers: { 'X-Screen-Id': 'prep_detail', 'X-Button-Id': 'script_ai_draft' } };   // ScriptDraftUiIds가 기대하는 값(자기신고)
    if (ctl) init.signal = ctl.signal;
    fetch(base(sc.bid) + '/board-script-draft' + pt.aiModelQuery(model), init)
      .then(function (r) {
        return r.json().catch(function () { return {}; }).then(function (j) { return r.ok ? { ok: true, status: r.status, res: j } : { ok: false, status: r.status, detail: j && j.detail }; });
      })
      .catch(function () { return { ok: false, status: 0 }; })
      .then(function (out) { aiDone(sc, ai, run, out); });
  }
  function aiTick(sc, ai, run) {
    const pt = root.preptask;
    if (ai.dead || ai.run !== run || !ai.busy) return;
    const sec = Math.round((Date.now() - ai.t0) / 1000);
    const next = pt.aiLine({ kind: sec >= pt.AI_LONG_SEC ? 'long' : 'busy', sec: sec });
    const same = !!ai.line && ai.line.a === next.a && ai.line.b === next.b;
    ai.line = next;
    if (!(same && !next.t)) aiRenderLine(sc, same);   // 8분 뒤 줄은 글이 안 바뀌므로 다시 그리지 않는다
    const min = Math.floor(sec / 60);
    if (min >= 2 && min % 2 === 0 && min > ai.srMin) { ai.srMin = min; aiSay(sc, pt.T.aiSrTick(min)); }
  }
  function aiDone(sc, ai, run, out) {
    const pt = root.preptask;
    if (ai.dead || ai.run !== run) return;   // 닫았거나 그만뒀거나 새로 시작했다 — 늦게 온 응답은 버린다
    const sec = Math.round((Date.now() - ai.t0) / 1000), timedOut = ai.timedOut;
    aiEnd(ai);
    const oc = out && out.ok ? pt.aiOutcome(out.res) : 'fail';
    if (oc === 'fail') {   // 옛 초안·옛 근거는 그대로 둔다(실패해도 잃는 것이 없게)
      const status = out && out.ok ? 200 : (out && out.status) || 0;
      const reason = out && out.ok ? str(out.res && out.res.reason) : (status ? '' : (timedOut ? 'TIMEOUT' : 'UNREACHABLE'));
      ai.line = pt.aiLine({ kind: 'fail', msg: pt.aiFailText(status, reason, out && out.detail) });
    } else {
      ai.hadResult = true;
      ai.boxes = pt.aiBoxes(out.res);   // 새 결과가 와야 옛 초안을 바꾼다
      ai.basis = pt.aiBasisLines(out.res);
      const blanks = pt.AI_FIELDS.filter(function (f) { return !ai.boxes[f.key].text; }).map(function (f) { return f.label; });
      ai.line = oc === 'blank' ? pt.aiLine({ kind: 'allblank' }) : pt.aiLine({ kind: 'arrived', sec: sec, blanks: blanks });
      aiRenderSlots(sc);
    }
    aiRenderHead(sc);
    aiSay(sc, pt.aiLinePlain(ai.line));
  }
  function aiStop(sc) {
    const pt = root.preptask, ai = sc.ai;
    if (!ai || !ai.busy) return;
    const ctl = ai.ctl;
    aiEnd(ai);
    ai.line = pt.aiLine({ kind: 'stopped' });
    if (ctl) ctl.abort();
    aiRenderHead(sc);
    aiSay(sc, pt.aiLinePlain(ai.line));
    const go = el('bs-ai-go');
    if (go) go.focus();   // [그만두기] → 묶음 단추
  }
  function aiShow(sc) {   // [초안 보기] → 처음 온 초안 상자의 제목으로(스스로 도착해서는 포커스를 옮기지 않는다)
    const pt = root.preptask, ai = sc.ai;
    const list = pt.AI_FIELDS.filter(function (f) { return ai.boxes[f.key] && ai.boxes[f.key].text; });
    const f = list[0] || pt.AI_FIELDS.filter(function (x) { return ai.boxes[x.key]; })[0];
    const h = f ? el(f.id + '-ai-h') : null;
    if (!h) return;
    h.focus();
    if (h.scrollIntoView) h.scrollIntoView({ block: 'nearest' });
  }
  function aiToEnd(ta) { ta.focus(); if (ta.setSelectionRange) ta.setSelectionRange(ta.value.length, ta.value.length); }
  function aiPut(sc, key) {
    const pt = root.preptask, dl = root.dlg, f = aiFieldOf(key), box = f && sc.ai.boxes[key], ta = f && el(f.id);
    if (!f || !box || !box.text || !ta) return;
    const m = pt.aiMerge(ta.value, box.text);
    if (m.err) { const e = el(f.id + '-ai-e'); if (e) e.textContent = m.err; return; }   // 넣지 않는다. 단추는 막지 않는다
    sc.aiMarks[key] = { after: m.value, undo: ta.value, prevMark: sc.aiMarks[key] || null };
    ta.value = m.value;
    delete sc.ai.boxes[key];
    const n = el(f.id + '-n');
    if (n) n.textContent = pt.scriptCountText(ta.value.length);
    dl.clearInvalid(ta);
    aiRenderSlot(sc, key);
    aiToEnd(ta);
  }
  function aiDrop(sc, key) {   // [버리기]·[알림 닫기]
    const f = aiFieldOf(key), ta = f && el(f.id);
    if (!f || !ta) return;
    delete sc.ai.boxes[key];
    aiRenderSlot(sc, key);
    ta.focus();
  }
  function aiUndo(sc, key) {
    const pt = root.preptask, f = aiFieldOf(key), ta = f && el(f.id), m = sc.aiMarks[key];
    if (!f || !ta || !m || m.undo == null) return;
    ta.value = m.undo;
    if (m.prevMark) sc.aiMarks[key] = m.prevMark; else delete sc.aiMarks[key];   // 되돌리면 AI 칸 표시도 걷는다(이전 넣기가 있었으면 그 표시로)
    const n = el(f.id + '-n');
    if (n) n.textContent = pt.scriptCountText(ta.value.length);
    aiRenderSlot(sc, key);
    aiToEnd(ta);
  }
  function aiAct(sc, act, key) {
    const ai = sc.ai;
    if (!ai || ai.dead || S.script !== sc) return;
    if (act === 'stop') aiStop(sc);
    else if (act === 'show') aiShow(sc);
    else if (act === 'put') aiPut(sc, key);
    else if (act === 'undo') aiUndo(sc, key);
    else if (act === 'drop' || act === 'dismiss') aiDrop(sc, key);
  }
  function aiInput(sc, ta) {   // 칸을 고치는 중 — 되돌리기 거두기·AI 표시 걷기·[칸에 넣기]/[뒤에 붙이기] 이름 바꾸기
    const pt = root.preptask;
    if (!sc.ai) return;
    const f = pt.AI_FIELDS.filter(function (x) { return x.id === ta.id; })[0];
    if (!f) return;
    const m = sc.aiMarks[f.key];
    if (m && !ta.value.trim()) { delete sc.aiMarks[f.key]; aiRenderSlot(sc, f.key); }   // 칸을 비우면 'AI 칸'에서 뺀다
    else if (m && m.undo != null && ta.value !== m.after) { m.undo = null; m.prevMark = null; aiRenderSlot(sc, f.key); }   // 한 글자라도 고치면 [되돌리기]만 사라지고 표시 줄은 남는다
    const e = el(f.id + '-ai-e');
    if (e) e.textContent = '';
    const put = document.querySelector('#' + f.id + '-ai [data-ai-act="put"]');
    if (put) { const l = pt.aiPutLabel(f, ta.value.trim() !== ''); put.textContent = l.text; put.setAttribute('aria-label', l.aria); }
  }
  // 요청 본문 = 기존 입력값 + 'AI 초안에서 시작한 칸' 키들(시스템 기록용 — Word에는 표시하지 않는다). 칸을 비웠으면 aiFieldsOf가 뺀다.
  function scriptReqBody(sc, vals) {
    const pt = root.preptask, body = pt.scriptBody(vals);   // 시험이 'pt.scriptBody(vals)' 글자를 이 구간에서 찾는다
    const af = pt.aiFieldsOf(sc.aiMarks, vals);
    if (af.length) body.ai_fields = af;
    return body;
  }
  function attachKind(attachId) {   // 그 행의 첨부 종류(task_cd 가 없으면 T3)
    const r = ((S.detail && S.detail.attach) || []).filter(function (x) { return str(x.attach_id) === str(attachId); })[0];
    return r && r.task_cd ? str(r.task_cd) : 'T3';
  }
  function onSetConfirmed(attachId) {
    const name = attachName(attachId);
    const kind = attachKind(attachId);
    if (kind !== 'T3') {   // 5·6·7단계 확정본(12-22 함께 작성)
      return doAct(function () {
        return req('PUT', prep.confirmedUrl(base(S.selected), kind, attachId), undefined, ui('prep_detail', 'doc_set'));
      }, T.okSetDocConfirmed(name), { refocus: '.pp-files[data-kind="' + kind + '"] [data-act]', where: 'attach', offHide: true });
    }
    return doAct(function () {
      return req('PUT', base(S.selected) + '/tasks/T3/confirmed-file', { attach_id: Number(attachId) }, ui('prep_detail', 't3_set'));
    }, T.okSetConfirmed(name), { refocus: taskSel('T3'), where: 'attach' });
  }
  function onClearConfirmed(attachId) {
    const name = attachName(attachId);
    const kind = attachKind(attachId);
    if (kind !== 'T3') {
      return doAct(function () {
        return req('DELETE', prep.confirmedUrl(base(S.selected), kind, attachId), undefined, ui('prep_detail', 'doc_clear'));
      }, T.okClearConfirmed(name), { refocus: '.pp-files[data-kind="' + kind + '"] [data-act]', where: 'attach', offHide: true });
    }
    return doAct(function () {
      return req('DELETE', base(S.selected) + '/tasks/T3/confirmed-file', undefined, ui('prep_detail', 't3_clear'));
    }, T.okClearConfirmed(name), { refocus: taskSel('T3'), where: 'attach' });
  }

  // ── 함께 작성: 새 판 올리기·판 이력 (12-22) ──
  // S.revOf = { attach, rev, kind } — [새 판 올리기]를 누른 줄. S.revPend = { file, of, base, kind } — 확인 팝업을 기다리는 올리기.
  // S.revDlg = { type: 'hist'|'stale', ... } — #pp-modal 에 그린 팝업(Esc·배경·Tab 은 공용 핸들러가 이 값을 본다).
  function onRevNew(attachId) {
    if (S.uploading || S.busy) return;
    const r = ((S.detail && S.detail.attach) || []).filter(function (x) { return str(x.attach_id) === str(attachId); })[0];
    if (!r) return;
    const kind = r.task_cd ? str(r.task_cd) : 'T3';
    if (!prep.REV_KINDS[kind]) return;
    S.revOf = { attach: str(attachId), rev: Number(r.rev_no) || 1, kind: kind };
    S.upKind = kind;
    const inp = el('pp-file');
    if (!inp) return;
    inp.accept = prep.FILE_KINDS[kind].accept || prep.FILE_ACCEPT;
    inp.value = '';
    inp.click();
  }
  function revUpload(id, f, of, baseRev, kind, force) {
    const form = new FormData();
    const fl = prep.revFields(of, baseRev, force);
    form.append('file', f, f.name);
    Object.keys(fl).forEach(function (k) { form.append(k, fl[k]); });
    S.uploading = kind; S.busy = true;
    S.stepAuto = false;   // 보던 단계를 붙든다 — 오류 뒤 상세·표 줄을 다시 받아도 '지금 할 단계'(자동)로 되돌아가지 않게(12-22 실측: 6단계 → 5단계)
    setPerr('');
    paintCase();
    req('POST', base(id) + '/attachments', undefined, ui('prep_detail', 'attach_rev'), form).then(function (res) {
      S.uploading = false; S.busy = false; S.revPend = null;
      setFlash(T.okRev(f.name, res && res.rev_no));
      S.refocus = '.pp-files[data-kind="' + kind + '"] [data-act="rev-new"]';
      invalidateCache();
      if (id === S.selected) loadDetail(id);
    }).catch(function (e) {
      S.uploading = false; S.busy = false;
      const nx = prep.revNext(e && e.status, e && e.detail, force);
      if (nx.kind === 'ask') { S.revPend = { file: f, of: of, base: baseRev, kind: kind }; paintCase(); openRevStale(nx.name, nx.latest); return; }   // 상세를 먼저 그리고 팝업을 마지막에 연다(그리기·포커스 복원이 팝업을 건드리지 않게)
      S.revPend = null;
      if (nx.kind === 'off') { S.revOff = true; paintCase(); setPerr(T.errRevOff); return; }   // 판 단추를 숨기고, 고른 파일이 올라가지 않았음을 띠로 알린다
      if (nx.kind === 'inuse') { setPerr(T.errRevInUse); loadDetail(id); return; }
      if (nx.kind === 'notEligible') { setPerr(T.errRevNotEligible); loadDetail(id); return; }
      if (nx.kind === 'stale') { setPerr(T.errRevStale); loadDetail(id); return; }
      handleError(e, 'attach');
    });
  }
  function onRevChosen(f) {
    const ro = S.revOf;
    S.revOf = null;
    if (!ro || !f || !S.selected) return;
    revUpload(S.selected, f, ro.attach, ro.rev, ro.kind, false);
  }
  function showRevDlg(html) {
    const box = el('pp-modal');
    box.innerHTML = html;
    box.style.display = '';
    const first = box.querySelector('[data-first="1"]');
    if (first) first.focus();
  }
  function closeRevDlg(refocus) {
    if (!S.revDlg) return;
    const opener = S.revDlg.opener;
    const box = el('pp-modal');
    box.style.display = 'none';
    box.innerHTML = '';
    S.revDlg = null;
    S.revPend = null;
    if (refocus) { const t = opener && document.body.contains(opener) ? opener : el('pp-case-title'); if (t && t.focus) t.focus(); }
  }
  function openRevStale(name, latest) {
    S.revDlg = { type: 'stale', opener: document.activeElement };
    showRevDlg(prep.revStaleHtml(name, latest));
  }
  function onRevStaleGo() {
    const p = S.revPend;
    if (!p || S.busy) return;
    const id = S.selected;
    closeRevDlg(false);
    revUpload(id, p.file, p.of, p.base, p.kind, true);   // force=true 재전송
  }
  function onRevHist(attachId) {
    const id = S.selected;
    const name = attachName(attachId);
    const d = S.revDlg = { type: 'hist', opener: document.activeElement, name: name, rows: [], seq: ++reqSeq };
    showRevDlg(prep.revHistHtml('loading', [], name));
    req('GET', base(id) + '/attachments/' + encodeURIComponent(attachId) + '/revisions', undefined, ui('prep_detail', 'attach_revisions')).then(function (rows) {
      if (S.revDlg !== d) return;
      d.rows = Array.isArray(rows) ? rows : [];
      showRevDlg(prep.revHistHtml('ok', d.rows, name));
    }).catch(function (e) {
      if (S.revDlg !== d) return;
      if (e && e.status === 404 && prep.revNext(404, e.detail, false).kind === 'off') { S.revOff = true; closeRevDlg(false); paintCase(); return; }
      showRevDlg(prep.revHistHtml('err', [], name));
    });
  }
  function onRevDl(attachId) {   // 판 이력 팝업의 [내려받기] — 옛 판은 목록(S.detail.attach)에 없어 이름을 팝업 행에서 찾는다
    const d = S.revDlg;
    const r = d && d.rows ? d.rows.filter(function (x) { return str(x.attach_id) === str(attachId); })[0] : null;
    onDownload(attachId, r ? str(r.name) : d ? d.name : '', true);
  }

  // ── 웹에서 함께 고치기(OnlyOffice, 12-22) — 전체 화면 덮개(document.body). S.coedit = { id, attach, mode, editor, opener } ──
  let coeditApiP = null;   // api.js 는 한 번만 불러온다
  let coeditInert = [];    // 덮개가 건 배경 잠금(닫을 때 푼다)
  function loadCoeditApi(src) {
    if (window.DocsAPI) return Promise.resolve();
    if (coeditApiP) return coeditApiP;
    coeditApiP = new Promise(function (ok, no) {
      const s = document.createElement('script');
      s.src = src; s.async = true;
      s.onload = function () { if (window.DocsAPI) ok(); else { coeditApiP = null; no(new Error('api')); } };
      s.onerror = function () { coeditApiP = null; no(new Error('api')); };
      document.head.appendChild(s);
    });
    return coeditApiP;
  }
  function coeditBox(name, mode) {
    const box = document.createElement('div');
    box.id = 'pp-coedit';
    box.setAttribute('role', 'dialog');
    box.setAttribute('aria-modal', 'true');
    box.setAttribute('aria-label', T.coeditTitle(name, mode));
    box.innerHTML = prep.coeditBarHtml(name, mode) + '<div class="pp-coedit-body"><div id="pp-coedit-frame"></div></div>';
    document.body.appendChild(box);
    const K = root.kbboard;
    coeditInert = K && K.inertBehind ? K.inertBehind(box, document.body) : [];   // 배경 잠금(무응찰 팝업과 같은 방식)
    const close = box.querySelector('[data-act="coedit-close"]');
    close.addEventListener('click', closeCoedit);
    box.addEventListener('keydown', function (ev) { if (ev.key === 'Escape') { ev.preventDefault(); ev.stopPropagation(); closeCoedit(); } });
    close.focus();
  }
  function onCoedit(attachId) {
    if (S.busy || S.coedit) return;
    const id = S.selected;
    const name = attachName(attachId);
    const c = S.coedit = { id: id, attach: str(attachId), mode: 'view', editor: null, opener: document.activeElement };
    setPerr('');
    req('GET', base(id) + '/attachments/' + encodeURIComponent(attachId) + '/coedit-config', undefined, ui('prep_detail', 'coedit_open')).then(function (res) {
      const src = prep.coeditApiSrc(res && res.doc_server_url);
      if (!src || !res.config) throw new Error('config');
      return loadCoeditApi(src).then(function () { return res; });
    }).then(function (res) {
      if (S.coedit !== c) return;
      c.mode = res.mode === 'edit' ? 'edit' : 'view';
      coeditBox(name, c.mode);
      c.editor = new window.DocsAPI.DocEditor('pp-coedit-frame', res.config);
    }).catch(function (e) {
      if (S.coedit === c) S.coedit = null;
      const code = e && e.detail ? errtext.parse(e.detail).code : '';
      if (e && ((e.status === 404 && code === 'FEATURE_OFF') || (e.status === 503 && code === 'COEDIT_UNAVAILABLE'))) {
        S.coeditOff = true; paintCase(); setPerr(T.errCoeditOff); return;   // 단추를 숨기고 기존 [고친 파일 올리기]로 안내
      }
      if (e && e.status) { handleError(e, 'attach'); return; }
      setPerr(T.errCoeditLoad);
    });
  }
  function closeCoedit() {
    const c = S.coedit;
    if (!c) return;
    S.coedit = null;
    try { if (c.editor && c.editor.destroyEditor) c.editor.destroyEditor(); } catch (err) { /* 이미 닫힘 */ }
    const box = document.getElementById('pp-coedit');
    if (box && box.parentNode) box.parentNode.removeChild(box);
    const K = root.kbboard;
    if (K && K.inertRelease) K.inertRelease(coeditInert);
    coeditInert = [];
    if (c.opener && document.body.contains(c.opener) && c.opener.focus) c.opener.focus();
    if (c.mode !== 'edit') return;
    setFlash(T.coeditSaving);
    invalidateCache();
    if (c.id === S.selected) loadDetail(c.id);
    setTimeout(function () {   // 문서 서버는 모두 닫힌 뒤 약 10초에 저장 콜백을 보낸다 — 한 번 더 불러 새 판을 보인다
      if (c.id === S.selected && !S.coedit) { invalidateCache(); loadDetail(c.id); }
    }, 15000);
  }

  // ── 모달 ──
  function modalInfo() {
    const v = (S.detail && S.detail.view) || {};
    const m = S.modal || {};
    return { name: str(v.institution_name) || caseName(), assignees: (v.assignees || []).length,
             writing: v.state_cd === 'WRITING', fileName: m.fileName || '', meEmp: myEmp(), nobidWarn: prep.nobidWarnText(v) };
  }
  function openModal(kind, extra) {
    const opener = document.activeElement;
    S.modal = Object.assign({ kind: kind, reason: '', sel: [], q: '', candState: 'ok', cands: [], closing: false, opener: opener }, extra || {});
    if (kind === 'open' && S.modal.locked) {   // 관심 건: 후보 조회 없음. 시작은 본인 고정, 변경은 현재 담당 빼기만
      S.modal.candState = 'ok';
      if (S.modal.direct && !S.modal.change) { const me0 = myEmp(); S.modal.sel = me0 ? [me0] : []; }
      S.modal.selInit = S.modal.sel.slice();
    } else if (kind === 'open') S.modal.candState = 'loading';
    const box = el('pp-modal');
    box.innerHTML = prep.modalHtml(S.modal, modalInfo());
    box.style.display = '';
    updateModalUi();
    const first = el('pp-reason') || el('pp-open-q');
    if (first) first.focus();
    if (kind === 'open' && !S.modal.locked) {
      const m = S.modal;
      req('GET', '/assignment-candidates', undefined, ui('prep_detail', m.direct ? 'open_start' : 'open_request')).then(function (list) {
        if (S.modal !== m) return;
        m.cands = Array.isArray(list) ? list : [];
        m.candState = 'ok';
        // 결재 없는 시작(담당자 지정): 누른 사람을 기본으로 골라 둔다(사용자 11-25) — 후보에 있을 때만, 바꿀 수 있다
        if (m.direct && !m.change && !m.sel.length) { const me = myEmp(); if (me && m.cands.some(function (c) { return c && c.emp_no === me; })) m.sel = [me]; }
        m.selInit = m.sel.slice();   // 열 때의 기본값 — 닫을 때 '고친 내용' 판정의 기준(qa 11-27 P3-1)
        repaintModalBody();
      }).catch(function () {
        if (S.modal !== m) return;
        m.candState = 'err';
        repaintModalBody();
      });
    }
  }
  // 후보 목록이 도착했을 때 본문만 다시 그린다(적은 의견은 유지).
  function repaintModalBody() {
    const m = S.modal;
    if (!m) return;
    const body = el('pp-modal').querySelector('.tm-m-body');
    if (!body) return;
    body.innerHTML = prep.modalBodyHtml(m, modalInfo()) + '<div id="pp-m-err" class="ap-err" role="alert"></div>';
    updateModalUi();
    const first = el('pp-open-q') || el('pp-reason');
    if (first) first.focus();
  }
  function updateModalUi() {
    const m = S.modal;
    if (!m) return;
    const st = prep.modalState(m, S.busy);
    const go = el('pp-m-go'); if (go) go.disabled = !st.canGo;
    const why = el('pp-m-why'); if (why) why.textContent = st.canGo ? '' : st.why;
    const cancel = el('pp-m-cancel'); if (cancel) cancel.disabled = S.busy;
    const rc = el('pp-rcount'); if (rc) rc.textContent = str(m.reason).length + '/' + prep.REASON_MAX;
    if (m.kind === 'open') {
      const n = m.sel.length;
      const cnt = el('pp-open-n'); if (cnt) { cnt.textContent = st.count; cnt.className = 'tm-count' + (n >= prep.MAX ? ' full' : ''); }
      const mx = el('pp-max-note'); if (mx) mx.hidden = n < prep.MAX;
      const picks = el('pp-open-picks');
      if (picks) {
        Array.prototype.forEach.call(picks.querySelectorAll('input[data-emp]'), function (cb) {
          const off = n >= prep.MAX && !cb.checked, lk = cb.hasAttribute('data-lock');
          cb.disabled = off || lk;
          if (off) cb.setAttribute('aria-describedby', 'pp-max-note'); else cb.removeAttribute('aria-describedby');
          cb.parentNode.className = 'tm-pick' + (cb.checked ? ' on' : '') + (off ? ' off' : '') + (lk ? ' lock' : '');
        });
      }
    }
  }
  function closeModal(refocus) {
    const box = el('pp-modal');
    const opener = S.modal && S.modal.opener;
    box.style.display = 'none';
    box.innerHTML = '';
    S.modal = null;
    if (refocus) {
      const t = opener && document.body.contains(opener) ? opener : el('pp-case-title');
      if (t && t.focus) t.focus();
    }
  }
  function keepWriting() {
    if (!S.modal) return;
    S.modal.closing = false;
    el('pp-m-confirm').innerHTML = '';
    const r = el('pp-reason') || el('pp-open-q'); if (r) r.focus();
  }
  function requestClose() {
    const m = S.modal;
    if (!m || S.busy) return;
    if (m.closing) { keepWriting(); return; }
    if (prep.modalTouched(m)) {
      m.closing = true;
      el('pp-m-confirm').innerHTML = prep.closeConfirmHtml();
      const k = el('pp-m-keep'); if (k) k.focus();
      return;
    }
    closeModal(true);
  }
  function onModalGo() {
    const m = S.modal;
    if (!m || S.busy) return;
    const st = prep.modalState(m, false);
    if (!st.canGo) return;
    const reason = str(m.reason).trim();
    const r = el('pp-reason'); if (r) r.removeAttribute('aria-invalid');
    const err = el('pp-m-err'); if (err) err.textContent = '';
    if (m.kind === 'open') {
      const body = { emp_nos: m.sel.slice() };
      if (reason) body.comment = reason;
      if (m.change) {
        const d = prep.assigneeDiff(m.cur, m.sel);
        doAct(function () {
          // 결재 없이 바로 반영 + 쪽지함 알림(사용자 11-25)
          return req('POST', base(S.selected) + '/assignees/change', { add_emp_nos: d.add, remove_emp_nos: d.remove, reason: reason }, ui('prep_detail', 'assignee_change'));
        }, T.okChangeReq, { modal: true, focusTitle: true, where: 'change' });
      } else if (m.direct) {
        doAct(function () { return req('POST', base(S.selected) + '/start', body, ui('prep_detail', 'open_start')); },
          m.locked ? T.okPrepStartSolo : T.okPrepStart, { modal: true, focusTitle: true, where: 'prepstart' });
      } else {
        doAct(function () { return req('POST', base(S.selected) + '/open-requests', body, ui('prep_detail', 'open_request')); },
          T.okOpen, { modal: true, focusTitle: true, where: 'open' });
      }
    } else if (m.kind === 'unconfirm') {
      doAct(function () { return req('POST', base(S.selected) + '/unconfirm', { reason: reason }, ui('prep_detail', 'unconfirm')); },
        T.okUnconfirm, { modal: true, focusTitle: true, where: 'unconfirm' });
    } else if (m.kind === 'abort') {
      const body = { reason: reason };
      if (m.stopKind) body.stop_kind = m.stopKind;                                   // 12-13: 서버가 다시 판정해 다르면 409 STOP_KIND_CHANGED
      if (m.stopKind === 'SUBMIT_END') body.end_reason_cd = m.endReason;
      doAct(function () { return req('POST', base(S.selected) + '/cancel', body, ui('prep_detail', 'cancel_prep')); },
        prep.okAbortText(m.stopKind), { modal: true, focusTitle: true, where: 'abort' });
    } else {
      const aid = m.attachId;
      const name = m.fileName;
      const ar = ((S.detail && S.detail.attach) || []).filter(function (x) { return str(x.attach_id) === str(aid); })[0], ak = ar ? str(ar.task_cd) : '';
      doAct(function () { return req('POST', base(S.selected) + '/attachments/' + encodeURIComponent(aid) + '/void', { reason: reason }, ui('prep_detail', 'attach_void')); },
        T.okVoid(name), { modal: true, refocus: /^PT_/.test(ak) ? '[data-act="upload"][data-kind="' + ak + '"]' : taskSel('T3'), where: 'void' });   // 발표 자료는 그 종류의 [파일 올리기]로(없으면 제목으로)
    }
  }

  // ════════════════════════════════════════════════════════════════
  // 제출서류 단계(단계 id SUBMIT_DOCS) — design-reviewer 2026-12-03_0018_a90671f8. 순수 렌더러·문구·오류 매핑은 preptask.js(pt.submitDocsHtml·pt.sdError·pt.sdDialogHtml).
  // 표에 '동작' 칸이 없다 — 줄을 한 번 누르거나 Enter = 가운데 창. 지우기 없음(미사용으로 옮긴다). 단계 번호는 쓰지 않는다.
  // S.sd = { bid, state('loading'|'ok'|'err'), status, d(GET 응답), open{묶음번호:bool}, src{state,lines,runId}, line, lineErr, busy{id:true}, openItem, unusedOpen, sdiOrig }
  // [AI-서류 목록 확인하기] 팝업(S.sdImp)의 반영 끝점 base_run_id는 후보 응답(GET …/import/candidates)의 base_run_id를 그대로 다시 보낸다.
  // ════════════════════════════════════════════════════════════════
  function sdId(v) { const n = Number(v); return n > 0 && n === Math.floor(n) ? String(n) : ''; }
  function sdNow() { return S.sd && S.sd.bid === S.selected ? S.sd : null; }
  function sdUrl(id, tail) { return base(id) + '/submit-docs' + (tail || ''); }
  function sdK() { return root.preptask.T.sd; }
  function sdItem(sd, id) {
    const d = sd && sd.d ? sd.d : {};
    const all = (Array.isArray(d.items) ? d.items : []).concat(Array.isArray(d.unused_items) ? d.unused_items : []);
    return all.filter(function (x) { return String(x.item_id) === String(id); })[0] || null;
  }
  function sdNew(id) {
    return { bid: id, state: 'loading', status: 0, d: null, open: {}, src: null, line: '', lineErr: false, lineTimer: 0, busy: {}, openItem: 0, unusedOpen: false, sdiOrig: false, tok: 0 };
  }
  function dropSd() {
    if (S.sd && S.sd.lineTimer) clearTimeout(S.sd.lineTimer);
    S.sd = null; S.sdDlg = null; S.sdImp = null;
    if (typeof document === 'undefined') return;
    const ov2 = el('sdi-dlg');
    if (ov2 && root.dlg) root.dlg.close(ov2, { restore: false });
    else if (ov2) ov2.remove();
    const ov = el('sd-dlg');
    if (ov && root.dlg) root.dlg.close(ov, { restore: false });
    else if (ov) ov.remove();
  }
  function stepSubmitDocs() {
    const v = S.detail && S.detail.view;
    if (!v || !S.selected || root.preptask.sdLater(v)) return null;   // 담당자 지정 전에는 목록을 받지 않는다(렌더러가 안내 줄)
    if (!S.sd || S.sd.bid !== S.selected) { S.sd = sdNew(S.selected); loadSd(S.sd); }
    return S.sd;
  }
  // 상태 줄 한 줄(#sd-line) — 성공은 8초 뒤 접고 오류는 남긴다. 다시 그릴 때는 렌더러가 sd.line을 그린다.
  function sdSay(sd, text, isErr) {
    sd.line = text || ''; sd.lineErr = !!isErr;
    if (typeof document !== 'undefined' && root.dlg) root.dlg.line(el('sd-line'), sd.line, sd.lineErr);
    if (sd.lineTimer) { clearTimeout(sd.lineTimer); sd.lineTimer = 0; }
    if (text && !isErr) {
      sd.lineTimer = setTimeout(function () {
        sd.lineTimer = 0;
        if (sd.line !== text) return;
        sd.line = '';
        if (root.dlg) root.dlg.line(el('sd-line'), '');
      }, 8000);
    }
  }
  // 목록을 (다시) 받는다.
  function loadSd(sd, o) {
    const x = o || {}, tok = sd.tok = ++reqSeq;
    return req('GET', sdUrl(sd.bid), undefined, ui('prep_detail', 'sd_open')).then(function (d) {
      if (S.sd !== sd || sd.tok !== tok) return;
      sd.state = 'ok'; sd.status = 0; sd.d = d && typeof d === 'object' ? d : {};
      const mdl = root.preptask.sdModel(sd.d);
      if (sd.src && sd.src.runId !== mdl.runId) sd.src = null;   // 가져오기를 다시 했으면 옛 원문은 버린다
      if (!sd.src && mdl.runId > 0 && !mdl.noSrc && Object.keys(sd.open).some(function (k) { return sd.open[k]; })) sdLoadSrc(sd, mdl.runId);
      if (x.refocus) S.refocus = x.refocus;
      repaintKeep();   // 12-12: 화면을 열 때 서버에 자동으로 넣으라고 부르지 않는다(AUTO 호출 제거). 목록은 [AI-서류 목록 확인하기]에서 고른 것만 들어간다
    }).catch(function (e) {
      if (S.sd !== sd || sd.tok !== tok) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      if (sd.d) { sdSay(sd, sdK().listFail, true); repaintKeep(); return; }
      sd.state = 'err'; sd.status = e && e.status ? e.status : 0;
      repaintKeep();
    });
  }
  function sdLoadSrc(sd, runId) {
    const mine = sd.src = { state: 'loading', lines: [], runId: runId };
    req('GET', sdUrl(sd.bid, '/import/' + encodeURIComponent(runId) + '/lines'), undefined, ui('prep_detail', 'sd_source')).then(function (res) {
      if (S.sd !== sd || sd.src !== mine) return;
      mine.state = 'ok'; mine.lines = Array.isArray(res && res.lines) ? res.lines : [];
      repaintKeep();
    }).catch(function (e) {
      if (S.sd !== sd || sd.src !== mine) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      mine.state = 'err';
      repaintKeep();
    });
  }
  // 오류 뒤 동작: closeReload = 상세·목록까지 다시, reload = 서류 목록만 다시, 그 밖은 다시 그리기만.
  function sdFollow(sd, info, refocus) {
    if (info.after === 'closeReload') {
      loadSd(sd, { refocus: refocus });
      if (S.selected) loadDetail(S.selected);
      reloadList();
    } else if (info.after === 'reload') {
      loadSd(sd, { refocus: refocus });
    } else {
      if (refocus) S.refocus = refocus;
      repaintKeep();
    }
  }
  // [AI-서류 목록 확인하기] 팝업(#sdi-dlg) — 서버가 미리 읽어 둔 후보를 GET …/import/candidates로 바로 받고(status READY·READING·NONE·FAILED — 가정),
  // 고른 것만 POST …/import {trigger:'SELECTED', base_run_id, attach_id, list_key, candidates:[cand_no]}로 반영한다. 반영 뒤 목록은 GET으로 다시 받는다.
  // S.sdImp = { sd, model(pt.sdCandModel), picked{cand_no:true}, orig, busy, zero, err, sel }
  function sdiPicked(ctx) { return Object.keys(ctx.picked).filter(function (k) { return ctx.picked[k]; }); }
  function sdiFill(n, html) { n.textContent = ''; n.insertAdjacentHTML('beforeend', html); }
  // 머리 단추·안내·몸통을 다시 채운다. 커서가 있던 자리(같은 id)와 몸통 스크롤을 지킨다.
  function sdiPaint(ov, ctx) {
    const pt = root.preptask, K = sdK(), m = ctx.model;
    const body = ov.querySelector('#sdi-body'), acts = ov.querySelector('#sdi-acts');
    const was = document.activeElement, wasId = was && ov.contains(was) ? was.id : '', top = body.scrollTop;
    sdiFill(acts, pt.sdImportActsHtml(m, ctx));
    sdiFill(body, pt.sdImportBodyHtml(m, ctx));
    body.scrollTop = top;
    ov.querySelector('#sdi-hint').textContent = m && m.kind === 'ok' && m.cands.length ? K.sdiHint(m.file) : '';
    ov.querySelector('#sdi-err').textContent = ctx.err || '';
    if (wasId && !ov.contains(document.activeElement)) {
      const back = ov.querySelector('#' + wasId);
      const f = back && !back.disabled ? back : ov.querySelector('#sdi-go') || ov.querySelector('#sdi-close');
      if (f) f.focus();
    }
  }
  // 몸통은 그대로 두고 고른 수·한도 줄·초과 줄·[제출 서류 반영] 상태만 고친다(체크할 때마다).
  function sdiRefresh(ov, ctx) {
    const pt = root.preptask, m = ctx.model;
    if (!m || m.kind !== 'ok') return;
    const n = sdiPicked(ctx).length, cv = pt.sdImportCount(m, n);
    const c = ov.querySelector('#sdi-count'), o = ov.querySelector('#sdi-over'), z = ov.querySelector('#sdi-zero'), go = ov.querySelector('#sdi-go');
    if (c) c.textContent = cv.count;
    if (o) o.textContent = cv.over;
    if (n > 0) ctx.zero = false;
    if (z && n > 0) z.textContent = '';
    if (go) { if (ctx.busy || pt.sdImportBlocked(m, n)) go.setAttribute('aria-disabled', 'true'); else go.removeAttribute('aria-disabled'); }
  }
  // 후보 받기. restore = { '묶음\0이름': true } 이면 같은 묶음·같은 이름이면서 아직 NONE인 후보의 체크를 되살린다(STALE_IMPORT 뒤).
  function sdiLoad(ov, ctx, restore) {
    const pt = root.preptask, sd = ctx.sd, tok = ctx.tok = ++reqSeq;
    ctx.model = null; ctx.picked = {}; ctx.zero = false;
    sdiPaint(ov, ctx);
    req('GET', sdUrl(sd.bid, '/import/candidates'), undefined, ui('prep_detail', 'sd_candidates')).then(function (res) {
      if (S.sdImp !== ctx || ctx.tok !== tok) return;
      const m = ctx.model = pt.sdCandModel(res);
      if (restore) m.cands.forEach(function (c) { if (c.exists === 'NONE' && restore[c.group + '\u0000' + c.name]) ctx.picked[c.no] = true; });
      sdiPaint(ov, ctx);
    }).catch(function (e) {
      if (S.sdImp !== ctx || ctx.tok !== tok) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const info = pt.sdError('cand', e && e.status, e && e.detail, {});
      if (info.where === 'line' || info.after === 'closeReload') {   // 403·404·상태 바뀜·잠김: 창을 닫고 서류 칸 상태 줄로
        sdiClose(ov);
        sdSay(sd, info.text, true);
        sdFollow(sd, info, ctx.sel);
        return;
      }
      ctx.err = info.text;
      ctx.model = { kind: 'error', cands: [], groups: [], notes: [] };
      sdiPaint(ov, ctx);
    });
  }
  function sdiClose(ov) { if (root.dlg) root.dlg.close(ov, { restore: false }); }
  function sdiGo(ov, ctx) {
    const pt = root.preptask, K = sdK(), sd = ctx.sd, m = ctx.model;
    if (!m || m.kind !== 'ok' || ctx.busy || S.sd !== sd) return;
    const picked = sdiPicked(ctx), nos = picked.map(Number).sort(function (a, b) { return a - b; });
    if (!nos.length) {   // 0개: 막지 않고 눌렀을 때 알린다
      ctx.zero = true;
      const z = ov.querySelector('#sdi-zero');
      if (z) z.textContent = K.sdiZero;
      const first = ov.querySelector('input[data-cand]:not([disabled])');
      if (first) first.focus();
      return;
    }
    if (pt.sdImportBlocked(m, nos.length)) return;
    const keep = {};   // STALE_IMPORT 뒤 체크를 되살릴 열쇠(묶음·이름)
    m.cands.forEach(function (c) { if (ctx.picked[c.no]) keep[c.group + '\u0000' + c.name] = true; });
    ctx.busy = true; ctx.err = '';
    sdiPaint(ov, ctx);
    req('POST', sdUrl(sd.bid, '/import'), { trigger: 'SELECTED', base_run_id: m.baseRun, attach_id: m.attachId, list_key: m.listKey, candidates: nos }, ui('prep_detail', 'sd_import')).then(function (res) {
      if (S.sd !== sd || S.sdImp !== ctx) return;
      const n = Array.isArray(res && res.added) ? res.added.length : 0;
      sdiClose(ov);
      sdSay(sd, K.okImport(n, Number(res && res.skipped_same) || 0, Number(res && res.skipped_pii) || 0), false);
      loadSd(sd, { refocus: ctx.sel });
    }).catch(function (e) {
      if (S.sd !== sd || S.sdImp !== ctx) return;
      ctx.busy = false;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const info = pt.sdError('import', e && e.status, e && e.detail, {});
      if (info.where === 'line' || info.after === 'closeReload') {
        sdiClose(ov);
        sdSay(sd, info.text, true);
        sdFollow(sd, info, ctx.sel);
        return;
      }
      ctx.err = info.text;
      if (info.stale) { sdiLoad(ov, ctx, keep); return; }   // 후보를 다시 읽고 같은 묶음·이름의 체크를 되살린다
      if (info.limit) m.canAdd = info.can;                  // ITEM_LIMIT: 더 넣을 수 있는 수를 서버 값으로
      sdiPaint(ov, ctx);
      const go = ov.querySelector('#sdi-go');
      if (go && !ov.contains(document.activeElement)) go.focus();
    });
  }
  function sdOpenImport(sd, from, opener) {   // from: 누른 단추 자리('new' = 새 공고 상자 안) — 닫은 뒤 커서를 그 단추에 둔다
    const dl = root.dlg, pt = root.preptask;
    if (!sd || S.sd !== sd || sd.state !== 'ok' || !sd.d || sd.d.can_edit !== true || !dl || !dl.open || el('sdi-dlg') || el('sd-dlg') || S.sdImp) return;
    const sel = '[data-act="sd-import"]' + (from === 'new' ? '[data-where="new"]' : '');
    document.body.insertAdjacentHTML('beforeend', pt.sdImportDialogHtml());
    const ov = el('sdi-dlg');
    const ctx = S.sdImp = { sd: sd, model: null, picked: {}, orig: sd.sdiOrig === true, busy: false, zero: false, err: '', sel: sel, tok: 0 };
    const openedAt = Date.now();
    ov.addEventListener('click', function (e) {
      if (e.detail > 1 && Date.now() - openedAt < 600) { e.stopPropagation(); return; }   // 단추를 두 번 눌러도 방금 연 창이 닫히지 않게
      const b = e.target && e.target.closest ? e.target.closest('button') : null;
      if (!b || S.sdImp !== ctx) return;
      if (b.id === 'sdi-close') dl.requestClose(ov);
      else if (b.id === 'sdi-go') { if (b.getAttribute('aria-disabled') !== 'true') sdiGo(ov, ctx); }
      else if (b.id === 'sdi-retry') { ctx.err = ''; sdiLoad(ov, ctx); }
      else if (b.id === 'sdi-all' || b.id === 'sdi-none') {
        if (!ctx.model || ctx.busy) return;
        ctx.picked = {};
        if (b.id === 'sdi-all') ctx.model.cands.forEach(function (c) { if (c.exists === 'NONE') ctx.picked[c.no] = true; });   // 한도를 넘어도 다 고른다(초과 줄이 알린다)
        Array.prototype.forEach.call(ov.querySelectorAll('input[data-cand]'), function (i) { i.checked = !i.disabled && ctx.picked[i.getAttribute('data-cand')] === true; });
        sdiRefresh(ov, ctx);
      } else if (b.id === 'sdi-orig') {
        ctx.orig = !ctx.orig; sd.sdiOrig = ctx.orig;
        b.setAttribute('aria-pressed', ctx.orig ? 'true' : 'false');
        b.textContent = ctx.orig ? sdK().sdiOrigHide : sdK().sdiOrigShow;
        Array.prototype.forEach.call(ov.querySelectorAll('.sdi-src'), function (n) { n.hidden = !ctx.orig; });
      }
    });
    ov.addEventListener('change', function (e) {
      const t = e.target;
      if (!t || !t.getAttribute || t.getAttribute('data-cand') == null || S.sdImp !== ctx || ctx.busy) return;
      ctx.picked[t.getAttribute('data-cand')] = t.checked === true;
      sdiRefresh(ov, ctx);
    });
    dl.open(ov, {
      focus: ov.querySelector('#sdi-t'),
      dirtyText: sdK().sdiDirty,
      isDirty: function () { return S.sdImp === ctx && !ctx.busy && sdiPicked(ctx).length > 0; },
      onClose: function () {
        if (S.sdImp === ctx) S.sdImp = null;
        ov.remove();
      },
      restoreFallback: function () { return el('pp-case').querySelector(sel) || el('pp-case').querySelector('[data-act="sd-add"]') || el('pp-case-title'); },
    });
    sdiLoad(ov, ctx);
  }
  // 준비됨 체크칸 — 고른 값을 바로 두고 저장한다. 실패하면 되돌린다. 성공은 상태 줄을 쓰지 않는다(체크칸이 스스로 읽힌다).
  function onSdCheck(t) {
    const sd = sdNow();
    if (!sd || sd.state !== 'ok' || !root.preptask.sdModel(sd.d).canCheck) return;
    const id = sdId(t.getAttribute('data-item')), it = id ? sdItem(sd, id) : null;
    if (!it || sd.busy[id] || t.getAttribute('aria-disabled') === 'true') {   // 저장 중에는 진행 중인 값(want)을 그대로 둔다 — 옛 값으로 되돌리지 않는다
      const b = sd.busy[id];
      t.checked = b && typeof b === 'object' ? b.want : it ? it.checked === true : !t.checked;
      return;
    }
    const want = t.checked, sel = 'input[data-act="sd-check"][data-item="' + id + '"]';
    sd.busy[id] = { want: want };
    t.setAttribute('aria-disabled', 'true');
    const tr = t.closest ? t.closest('tr') : null;
    if (tr) tr.setAttribute('aria-busy', 'true');
    req('PUT', sdUrl(sd.bid, '/items/' + id + '/check'), { base_rev: it.rev_no, checked: want }, ui('prep_detail', 'sd_check')).then(function (res) {
      if (S.sd !== sd) return;
      delete sd.busy[id];
      if (res && res.item && sd.d && Array.isArray(sd.d.items)) {
        sd.d.items = sd.d.items.map(function (x) { return String(x.item_id) === id ? res.item : x; });
      }
      if (res && res.summary && sd.d) sd.d.summary = res.summary;
      S.refocus = sel;
      repaintKeep();
    }).catch(function (e) {
      if (S.sd !== sd) return;
      delete sd.busy[id];
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      const info = root.preptask.sdError('check', e && e.status, e && e.detail, { name: str(it.name) });
      sdSay(sd, info.text, true);
      sdFollow(sd, info, sel);   // 다시 그리면 체크칸이 저장돼 있던 값으로 돌아간다
    });
  }
  function onSdOrig(t) {
    const sd = sdNow();
    if (!sd || sd.state !== 'ok' || t.getAttribute('aria-disabled') === 'true') return;
    const g = Number(t.getAttribute('data-grp')) || 0, mdl = root.preptask.sdModel(sd.d);
    if (mdl.noSrc) return;
    sd.open[g] = !sd.open[g];
    if (sd.open[g] && (!sd.src || sd.src.state === 'err') && mdl.runId > 0) sdLoadSrc(sd, mdl.runId);
    S.refocus = '[data-act="sd-orig"][data-grp="' + g + '"]';
    repaintKeep();
  }
  function onSdGoMark() {
    const box = el('pp-case');
    const b = box && (box.querySelector('.ts-markrow .ts-mk[data-mk="DONE"]') || box.querySelector('.ts-markrow .ts-mk'));
    if (b) { b.focus(); if (b.scrollIntoView) b.scrollIntoView({ block: 'nearest' }); }
  }
  function onSdToggle(e) {
    const t = e.target;
    const sd = sdNow();
    if (sd && t && t.classList && t.classList.contains('sd-unused')) sd.unusedOpen = t.open === true;
  }
  // ── 줄: 한 번 누르기·Enter·↑↓·Home·End ──
  const SD_SKIP = 'td.sd-ckc, input, button, a, label, select, textarea';
  // 눌러서 창을 열 줄. '준비됨' 칸·단추·링크를 누른 것이면 null(그 동작만 한다).
  prep.sdClickRow = function (e) {
    const t = e && e.target;
    const tr = t && t.closest ? t.closest('tr.sd-row') : null;
    return tr && !t.closest(SD_SKIP) ? tr : null;
  };
  function sdRowEl(id) { const n = sdId(id); return n ? el('pp-case').querySelector('tr.sd-row[data-item="' + n + '"]') : null; }
  function sdRows() {   // 접힌 미사용 칸의 줄은 건너뛴다
    return Array.prototype.filter.call(el('pp-case').querySelectorAll('.ts-sec.sd tr.sd-row'), function (n) {
      const d = n.closest('details');
      return !d || d.open;
    });
  }
  function sdOpenRow(tr) { sdOpenDlg(tr.getAttribute('data-unused') === '1' ? 'unused' : 'edit', tr.getAttribute('data-item'), tr); }
  function onSdClick(e) {
    const tr = prep.sdClickRow(e);
    if (tr) sdOpenRow(tr);
  }
  function onSdKey(e) {
    const tr = e.target && e.target.classList && e.target.classList.contains('sd-row') ? e.target : null;   // 체크칸에서 Enter는 아무 일도 하지 않는다
    if (!tr) return;
    if (e.key === 'Enter') { e.preventDefault(); sdOpenRow(tr); return; }
    if (['ArrowUp', 'ArrowDown', 'Home', 'End'].indexOf(e.key) < 0) return;
    const rows = sdRows(), i = rows.indexOf(tr);
    if (!rows.length || i < 0) return;
    e.preventDefault();
    const j = e.key === 'Home' ? 0 : e.key === 'End' ? rows.length - 1 : Math.max(0, Math.min(rows.length - 1, i + (e.key === 'ArrowDown' ? 1 : -1)));
    rows[j].focus();
  }
  // 줄을 [미사용으로] 옮긴 뒤 포커스: 같은 묶음의 다음 줄 → 이전 줄 → 다음 묶음의 첫 줄 → [서류 추가]
  function sdAfterRemoveSel(id) {
    const tr = sdRowEl(id);
    const add = '[data-act="sd-add"]';
    if (!tr) return add;
    const near = Array.prototype.filter.call(tr.parentNode.children, function (n) { return n.classList.contains('sd-row'); });
    const i = near.indexOf(tr), pick = near[i + 1] || near[i - 1];
    const sel = function (n) { return 'tr.sd-row[data-item="' + sdId(n.getAttribute('data-item')) + '"]'; };
    if (pick) return sel(pick);
    const all = sdRows().filter(function (n) { return n !== tr && n.getAttribute('data-unused') !== '1'; });
    const after = all.filter(function (n) { return tr.compareDocumentPosition(n) & 4; })[0] || all[0];
    return after ? sel(after) : add;
  }
  // ── 창(수정·미사용·추가) — dlg.js. 덮개는 body 직계로 붙이고 닫으면 뗀다. S.sdDlg = { kind, id, rev, name, checked, saving, initial, opener }
  function sdForm(ov) {
    const v = function (id) { const n = ov.querySelector('#' + id); return n ? n.value : ''; };
    const k = ov.querySelector('input[name="sd-kind"]:checked');
    return { nm: v('sd-nm'), lines: v('sd-lines'), grp: v('sd-grp'), cnt: v('sd-cnt'), kind: k ? k.value : '', na: v('sd-na'), memo: v('sd-memo') };
  }
  function sdSaving(ov, on) {
    const dl = root.dlg, K = sdK();
    const go = ov.querySelector('#sd-m-go');
    if (go) { dl.setDisabled(go, on); go.textContent = on ? K.btnSaving : K.btnSave; }
    ['sd-m-close', 'sd-m-unuse', 'sd-m-restore'].forEach(function (id) { const b = ov.querySelector('#' + id); if (b) dl.setDisabled(b, on); });
  }
  function sdOpenDlg(kind0, id, opener) {
    const sd = sdNow(), pt = root.preptask, dl = root.dlg;
    if (!sd || sd.state !== 'ok' || !sd.d || sd.d.can_edit !== true || !dl || !dl.open || el('sd-dlg')) return;
    let kind = kind0;
    const it = kind === 'add' ? null : sdItem(sd, id);
    if (kind !== 'add') {
      if (!it) return;
      kind = it.unused === true ? 'unused' : 'edit';
    }
    const mdl = pt.sdModel(sd.d), imp = sd.d.import || {};
    document.body.insertAdjacentHTML('beforeend', pt.sdDialogHtml({
      kind: kind, item: it, naReasons: mdl.naReasons, file: it ? pt.sdFileName(imp, it.src_attach_id) : '',
      groups: mdl.hasGroups ? mdl.groups.filter(function (g) { return g.key; }).map(function (g) { return g.key; }) : [],
    }));
    const ov = el('sd-dlg');
    const st = S.sdDlg = { kind: kind, id: it ? String(it.item_id) : '', rev: it ? Number(it.rev_no) || 0 : 0, name: it ? str(it.name) : '', checked: !!(it && it.checked === true),
      copies: it && it.copies != null ? Number(it.copies) : null, cnt0: sdForm(ov).cnt,   // 옛 정수 부수: 창 값은 서버가 합성한 'N부' — 고치지 않았으면 정수 그대로 보낸다
      saving: false, initial: JSON.stringify(sdForm(ov)), cf: false };
    const row = it ? sdRowEl(st.id) : null;
    if (row) row.classList.add('is-open');
    sd.openItem = it ? st.id : 0;
    const openedAt = Date.now();
    ov.addEventListener('click', function (e) {
      // 줄을 습관대로 두 번 누르면 둘째 클릭이 방금 연 창(바깥이면 닫힘)에 닿는다 — 버린다.
      if (e.detail > 1 && Date.now() - openedAt < 600) { e.stopPropagation(); return; }
      const b = e.target && e.target.closest ? e.target.closest('button') : null;
      if (!b) return;
      if (b.id === 'sd-m-close') dl.requestClose(ov);
      else if (b.id === 'sd-m-go') sdSave(ov);
      else if (b.id === 'sd-m-unuse') sdAskUnuse(ov);
      else if (b.id === 'sd-m-restore') sdMove(ov, false);
      else if (b.id === 'sd-cf-go') { sdDropCf(ov, false); sdMove(ov, true); }
      else if (b.id === 'sd-cf-keep') sdDropCf(ov, true);
    });
    ov.addEventListener('change', function (e) {
      const t = e.target;
      if (t && t.name === 'sd-kind') { const f = ov.querySelector('#sd-na-f'); if (f) f.hidden = t.value !== 'NA'; }
    });
    ov.addEventListener('input', function (e) {
      if (!e.target || e.target.id !== 'sd-lines') return;
      const n = ov.querySelector('#sd-lines-n');
      const k = e.target.value.split('\n').filter(function (x) { return x.trim() !== ''; }).length;
      const left = sd.d.limits && sd.d.limits.items_left != null ? Number(sd.d.limits.items_left) : null;
      if (n) n.textContent = k > 0 ? sdK().fLinesCount(k, left) : '';
    });
    dl.open(ov, {
      focus: kind === 'add' ? ov.querySelector('#sd-lines') : kind === 'unused' ? ov.querySelector('#sd-m-restore') : ov.querySelector('#sd-nm'),
      isDirty: function () {
        if (S.sdDlg !== st || st.kind === 'unused') return false;
        if (st.cf) sdDropCf(ov, false);   // 옮기기 확인이 떠 있을 때 Esc = 닫기 확인 하나만(공통 상자)
        return JSON.stringify(sdForm(ov)) !== st.initial;
      },
      onClose: function () {
        if (S.sdDlg === st) S.sdDlg = null;
        const cur = sdNow();
        if (cur) cur.openItem = 0;
        const r = sdRowEl(st.id);
        if (r) r.classList.remove('is-open');
        ov.remove();
      },
      restoreFallback: function () { return (st.id && sdRowEl(st.id)) || el('pp-case').querySelector('[data-act="sd-add"]') || el('pp-case-title'); },
    });
  }
  // 창 맨 위 오류 줄·칸 아래 오류
  function sdDlgErr(ov, text) { const n = ov.querySelector('#sd-err'); if (n) n.textContent = text || ''; }
  function sdCloseDlg(ov) { if (root.dlg) root.dlg.close(ov, { restore: false }); }
  // 저장 실패 처리: where 'line'이면 창을 닫고 상태 줄로, 'field'면 칸 아래(추가 창), 'dlg'면 창 맨 위. info = pt.sdError 결과.
  function sdFail(sd, st, ov, info, refocus) {
    const open = S.sdDlg === st && ov.isConnected;
    if (open) { st.saving = false; sdSaving(ov, false); }
    if (info.where === 'line' || info.after === 'closeReload' || !open) {
      if (open) sdCloseDlg(ov);
      sdSay(sd, info.text, true);
      sdFollow(sd, info, refocus);
      return;
    }
    if (info.where === 'field' && ov.querySelector('#sd-lines')) root.dlg.invalid(ov.querySelector('#sd-lines'), info.text, { focus: true });
    else sdDlgErr(ov, info.text);
    if (info.rev > 0) st.rev = info.rev;   // 덮어쓰려면 다시 [저장] — 새 판 번호로
    if (info.after === 'reload') loadSd(sd);
  }
  // [행 추가] 초안 표(담당만) — sd.draft = [{nm,cnt,memo}] 저장 전 편집(확인 창 없음, 위원회 onSheetRow와 같은 방식). 저장은 줄마다 기존 POST …/items를 순차로 보낸다(구분은 REQ 고정 — 서버가 구분을 필수로 받는다).
  function onSdRow(t, add) {
    const sd = sdNow();
    if (!sd) return;
    const list = sd.draft || (sd.draft = []);
    if (sd.draftBusy) return;
    sd.draftErr = null;
    if (add) {
      list.push({ nm: '', cnt: '', memo: '' });
      S.refocus = '#sd-dr' + (list.length - 1) + '-nm';
    } else {
      const j = Number(t.getAttribute('data-row'));
      if (!(j >= 0 && j < list.length)) return;
      list.splice(j, 1);
      S.refocus = list.length > j ? '[data-act="sd-row-del"][data-row="' + j + '"]' : '[data-act="sd-row-add"]';
    }
    paintCase();
  }
  function onSdDraftInput(t) {
    const sd = sdNow(), j = Number(t.getAttribute('data-row')), f = str(t.getAttribute('data-sd-draft'));
    const r = sd && sd.draft ? sd.draft[j] : null;
    if (!r || !Object.prototype.hasOwnProperty.call(r, f)) return;
    r[f] = t.value;
    if (t.getAttribute('aria-invalid') === 'true') { t.removeAttribute('aria-invalid'); sd.draftErr = null; const pe = el('sd-dr-err'); if (pe) pe.remove(); }
  }
  function onSdRowsSave() {
    const sd = sdNow(), K = sdK(), pt = root.preptask;
    if (!sd || sd.draftBusy) return;
    sd.draft = (sd.draft || []).filter(function (r) { return r.nm.trim() || r.cnt.trim() || r.memo.trim(); });   // 빈 줄은 버린다
    sd.draftErr = null;
    if (!sd.draft.length) { sdSay(sd, K.drNone, true); S.refocus = '[data-act="sd-row-add"]'; paintCase(); return; }
    const bad = sd.draft.findIndex(function (r) { return !r.nm.trim(); });
    if (bad >= 0) { sd.draftErr = bad; sdSay(sd, K.drNameEmpty(bad), true); S.refocus = '#sd-dr' + bad + '-nm'; paintCase(); return; }
    sd.draftBusy = true; sdSay(sd, '');
    let done = 0;
    const finish = function (text, isErr, refocus) {
      sd.draftBusy = false;
      if (text) sdSay(sd, text, isErr);
      if (done > 0) loadSd(sd, { refocus: refocus }); else { if (refocus) S.refocus = refocus; repaintKeep(); }
    };
    const step = function () {
      if (S.sd !== sd) return;
      if (!sd.draft.length) { finish(K.okAdd(done), false, '[data-act="sd-row-add"]'); return; }
      const r = sd.draft[0];
      const body = { lines: r.nm.trim(), kind_cd: 'REQ', copies_text: r.cnt.trim() || null, memo: r.memo.trim() || null };
      req('POST', sdUrl(sd.bid, '/items'), body, ui('prep_detail', 'sd_add')).then(function () {
        if (S.sd !== sd) return;
        sd.draft.shift(); done++;
        step();
      }).catch(function (e) {
        if (S.sd !== sd) return;
        if (e && e.status === 401) { sd.draftBusy = false; paintGate({ text: T.login }); return; }
        const info = pt.sdError('add', e && e.status, e && e.detail, { name: r.nm.trim() });
        const text = (done > 0 ? K.drStopped(done, sd.draft.length) : '') + info.text;
        const focus = '#sd-dr0-nm';   // 실패한 줄은 표 맨 위 줄로 남는다
        if (info.after === 'closeReload') {
          sd.draftBusy = false; sdSay(sd, text, true); sdFollow(sd, info, focus); return;
        }
        if (info.after === 'reload') { sd.draftBusy = false; sdSay(sd, text, true); loadSd(sd, { refocus: focus }); return; }
        finish(text, true, focus);
      });
    };
    repaintKeep();
    step();
  }
  function sdSave(ov) {
    const sd = sdNow(), st = S.sdDlg, pt = root.preptask, dl = root.dlg, K = sdK();
    if (!sd || !st || st.saving || (st.kind !== 'edit' && st.kind !== 'add')) return;
    const f = sdForm(ov);
    sdDlgErr(ov, '');
    if (st.kind === 'add' && !f.lines.trim()) { dl.invalid(ov.querySelector('#sd-lines'), K.fLinesEmpty, { focus: true }); return; }
    if (st.kind === 'edit' && !f.nm.trim()) { dl.invalid(ov.querySelector('#sd-nm'), K.fNameEmpty, { focus: true }); return; }
    if (f.kind === 'NA' && !f.na) { dl.invalid(ov.querySelector('#sd-na'), K.fNaEmpty, { focus: true }); return; }
    st.saving = true; sdSaving(ov, true);
    const common = { kind_cd: f.kind, memo: f.memo.trim() || null };
    if (st.kind === 'edit' && st.copies != null && f.cnt === st.cnt0) common.copies = st.copies;   // 부수를 고치지 않았으면 '부수 변경'으로 기록되지 않게
    else common.copies_text = f.cnt.trim() || null;
    if (f.kind === 'NA') common.na_reason_cd = f.na;
    if (st.kind === 'add') {
      const body = Object.assign({ lines: f.lines }, common);
      if (f.grp) body.group_name = f.grp;
      req('POST', sdUrl(sd.bid, '/items'), body, ui('prep_detail', 'sd_add')).then(function (res) {
        if (S.sd !== sd) return;
        const added = Array.isArray(res && res.added) ? res.added : [];
        if (S.sdDlg === st) sdCloseDlg(ov);
        sdSay(sd, K.okAdd(added.length), false);
        loadSd(sd, { refocus: added[0] && sdId(added[0].item_id) ? 'tr.sd-row[data-item="' + sdId(added[0].item_id) + '"]' : '[data-act="sd-add"]' });
      }).catch(function (e) {
        if (S.sd !== sd) return;
        if (e && e.status === 401) { paintGate({ text: T.login }); return; }
        sdFail(sd, st, ov, pt.sdError('add', e && e.status, e && e.detail, {}), '[data-act="sd-add"]');
      });
      return;
    }
    const body = Object.assign({ base_rev: st.rev, name: f.nm.trim() }, common);
    const rowSel = 'tr.sd-row[data-item="' + sdId(st.id) + '"]';
    req('PUT', sdUrl(sd.bid, '/items/' + sdId(st.id)), body, ui('prep_detail', 'sd_edit')).then(function (res) {
      if (S.sd !== sd) return;
      const nm = str(res && res.item && res.item.name) || f.nm.trim();
      const renamedUnchecked = nm !== st.name && st.checked;
      if (S.sdDlg === st) sdCloseDlg(ov);
      sdSay(sd, K.okEdit(nm, renamedUnchecked), false);
      loadSd(sd, { refocus: rowSel });
    }).catch(function (e) {
      if (S.sd !== sd) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      sdFail(sd, st, ov, pt.sdError('edit', e && e.status, e && e.detail, { name: st.name }), rowSel);
    });
  }
  // [미사용으로] — 고친 내용이 있으면 먼저 .dlg-cf로 묻는다(첫 커서는 [계속 작성]).
  function sdAskUnuse(ov) {
    const st = S.sdDlg;
    if (!st || st.saving || st.cf) return;
    if (JSON.stringify(sdForm(ov)) === st.initial) { sdMove(ov, true); return; }
    const K = sdK(), note = ov.querySelector('.dlg-note');
    const cf = document.createElement('div'); cf.className = 'dlg-cf'; cf.id = 'sd-cf'; cf.setAttribute('role', 'group'); cf.setAttribute('aria-labelledby', 'sd-cf-t');
    const p = document.createElement('p'); p.id = 'sd-cf-t'; p.textContent = K.cfUnuse;
    const row = document.createElement('div'); row.className = 'dlg-cf-row';
    const go = document.createElement('button'); go.type = 'button'; go.id = 'sd-cf-go'; go.className = 'dlg-danger'; go.textContent = K.cfGo;
    const keep = document.createElement('button'); keep.type = 'button'; keep.id = 'sd-cf-keep'; keep.className = 'dlg-go'; keep.textContent = K.cfKeep;
    row.appendChild(go); row.appendChild(keep); cf.appendChild(p); cf.appendChild(row);
    note.insertBefore(cf, note.firstChild);
    Array.prototype.forEach.call(ov.querySelectorAll('.dlg-acts button'), function (b) { b.dataset.sdWas = b.disabled ? '1' : '0'; b.disabled = true; });
    st.cf = true;
    keep.focus();
  }
  function sdDropCf(ov, refocus) {
    const st = S.sdDlg, cf = ov.querySelector('#sd-cf');
    if (cf) cf.remove();
    Array.prototype.forEach.call(ov.querySelectorAll('.dlg-acts button'), function (b) {
      if (b.dataset.sdWas !== undefined) { b.disabled = b.dataset.sdWas === '1'; delete b.dataset.sdWas; }
    });
    if (st) st.cf = false;
    if (refocus) { const f = ov.querySelector('#sd-nm') || ov.querySelector('#sd-m-unuse'); if (f) f.focus(); }
  }
  // 미사용으로(unuse=true)·준비 서류로 올리기(false) — base_rev만 보낸다. 고친 내용은 저장하지 않는다.
  function sdMove(ov, unuse) {
    const sd = sdNow(), st = S.sdDlg, pt = root.preptask, K = sdK();
    if (!sd || !st || st.saving) return;
    const id = sdId(st.id);
    if (!id) return;
    st.saving = true; sdSaving(ov, true); sdDlgErr(ov, '');
    const after = unuse ? sdAfterRemoveSel(id) : 'tr.sd-row[data-item="' + id + '"]';   // 창이 열린 동안 표는 그대로라 지금 이웃을 골라 둔다
    const op = unuse ? 'unuse' : 'restore';
    req('POST', sdUrl(sd.bid, '/items/' + id + '/' + op), { base_rev: st.rev }, ui('prep_detail', unuse ? 'sd_unuse' : 'sd_restore')).then(function () {
      if (S.sd !== sd) return;
      if (S.sdDlg === st) sdCloseDlg(ov);
      sdSay(sd, unuse ? K.okUnuse(st.name) : K.okRestore(st.name), false);
      loadSd(sd, { refocus: after });
    }).catch(function (e) {
      if (S.sd !== sd) return;
      if (e && e.status === 401) { paintGate({ text: T.login }); return; }
      sdFail(sd, st, ov, pt.sdError(op, e && e.status, e && e.detail, { name: st.name }), 'tr.sd-row[data-item="' + id + '"]');   // 실패하면(409 STALE 등) 포커스는 그 줄(규격 5-1)
    });
  }

  // ── 입찰 없음 알림 팝업(NEXT 98-1, design 11-19 6장) ──
  // 열림: 건을 연 뒤 상세가 도착했을 때 한 번. 닫힘: Esc·바깥 클릭(기록 없이 상세에 머묾), [공고 상태 보기]·[제안 확정 취소…]/[제안 준비 중단…](기록 없음), [계속 작성](기록).
  let nbInert = [];
  function nbRelease() {
    const K = root.kbboard;
    if (K && K.inertRelease) K.inertRelease(nbInert);   // 이 팝업이 건 것만 푼다
    nbInert = [];
  }
  function nbCanNotice(n) {
    const A = root.app, N = root.nav;
    return !!(n && n.can_view_notice === true && A && A.findNavItem && N && N.NOTICE_ID && A.findNavItem(N.NOTICE_ID));
  }
  function nbErr(text) { const e = el('pp-nb-err'); if (e) e.textContent = text || ''; }
  function maybeNobid() {
    const v = S.detail && S.detail.view;
    if (!v || !prep.nobidPopup(v) || S.modal || S.nb) return;
    const pr = el('pp-root'), ts = document.getElementById('tab-soon');
    if (!pr || pr.style.display === 'none' || (ts && !ts.classList.contains('active'))) return;   // 숨은 화면에서 열면 배경 inert가 앱을 잠근다
    const key = [S.selected, v.nobid_notice.round_seq, v.nobid_notice.rev_no].join('|');
    if (S.nbSeen === key) return;
    S.nbSeen = key;
    openNobid();
  }
  function openNobid() {
    const v = S.detail && S.detail.view;
    const n = prep.nobidOf(v);
    if (!n) return;
    const md = el('pp-modal');
    S.nb = { id: S.selected, round: n.round_seq, rev: n.rev_no, sending: false };
    md.innerHTML = prep.nobidPopupHtml(v, { canNotice: nbCanNotice(n), name: caseName() });   // 상세에 기관명이 없으면 목록 행 이름
    md.style.display = '';
    nbWatchHidden();
    const K = root.kbboard;
    nbInert = K && K.inertBehind ? K.inertBehind(md, document.body) : [];
    const box = el('pp-nb');
    if (box) box.focus();   // 처음 포커스는 상자 자체 — 목록 Enter 한 번 더로 [계속 작성]이 눌리는 사고 방지(design 5-2)
  }
  // 팝업이 열린 뒤 사전준비 화면이 숨겨지면(#pp-root display:none · #tab-soon이 active를 잃음) 팝업과 inert를 즉시 거둔다(qa 11-19 P2-1).
  // nbSeen은 그대로라 돌아와도 다시 띄우지 않는다(사실 줄은 남는다). MutationObserver가 없는 환경이면 건너뛴다.
  let nbObs = null;
  function nbScreenHidden() {
    const pr = el('pp-root'), ts = document.getElementById('tab-soon');
    return !pr || pr.style.display === 'none' || !!(ts && !ts.classList.contains('active'));
  }
  function nbWatchHidden() {
    nbUnwatch();
    if (typeof MutationObserver === 'undefined') return;
    const pr = el('pp-root'), ts = document.getElementById('tab-soon');
    const check = function () { if (S.nb && nbScreenHidden()) closeNobid(false); };
    nbObs = new MutationObserver(check);
    if (pr) nbObs.observe(pr, { attributes: true, attributeFilter: ['style'] });
    if (ts) nbObs.observe(ts, { attributes: true, attributeFilter: ['class'] });
  }
  function nbUnwatch() { if (nbObs) { nbObs.disconnect(); nbObs = null; } }
  function closeNobid(refocus) {
    if (!S.nb) return;
    nbUnwatch();
    const md = el('pp-modal');
    md.style.display = 'none';
    md.innerHTML = '';
    S.nb = null;
    nbRelease();
    if (refocus) { const t = el('pp-case-title'); if (t && t.focus) t.focus(); }
  }
  // 현황판 kbboard.goNotice와 같은 경로: 입찰 공고 현황을 열고 그 기관을 고른다. 못 열면 false.
  function gotoNotice() {
    const A = root.app, N = root.nav, D = root.dashboard;
    if (!A || !A.openNavItem || !N || !N.NOTICE_ID || !A.openNavItem(N.NOTICE_ID)) return false;
    closeNobid(false);   // 화면이 바뀐다 — 팝업과 inert를 먼저 걷는다(기록 없음)
    const v = (S.detail && S.detail.view) || {};
    const id = String((v.nobid_notice && v.nobid_notice.institution_id) || v.institution_id || '');
    const list = D && D.util && D.util.dataList ? D.util.dataList() : [];
    const rec = id ? list.filter(function (r) { return String(r.institutionId || '') === id; })[0] : null;
    if (rec && D.selectKey) D.selectKey(logic.instKey(rec));
    else { const q = document.getElementById('db-q'); if (q && q.focus) q.focus(); }   // 기관을 못 찾아도 포커스가 body에 떨어지지 않게 — 공고 현황의 검색 칸으로
    return true;
  }
  function onNobidNotice() {
    if (S.nb && S.nb.sending) return;
    if (gotoNotice()) return;
    if (S.nb) nbErr(T.nbNoticeFail); else setPerr(T.nbNoticeFail);   // 못 열면 팝업을 닫지 않고 그 자리에 안내
  }
  function onNobidTidy() {
    const v = S.detail && S.detail.view;
    if (!v || !S.nb || S.nb.sending) return;
    const tidy = prep.nobidTidy(v);
    const kind = tidy.kind;
    if (!kind || tidy.disabled) return;
    closeNobid(false);
    // 이 단계에서는 기록 없음 — 기존 모달이 자기 기록을 남긴다. 중단은 상세의 viewer.stop_kind 로 연다(없는 옛 응답만 PREP_STOP). 서버가 다시 판정해 다르면 409 STOP_KIND_CHANGED → 상세를 다시 불러온다
    openModal(kind, kind === 'abort' ? { opener: el('pp-case-title'), stopKind: tidy.stopKind, endReason: '' } : { opener: el('pp-case-title') });
  }
  function onNobidContinue() {
    const nb = S.nb;
    if (!nb || nb.sending) return;
    nb.sending = true;
    const btn0 = el('pp-nb-continue');
    if (btn0) btn0.setAttribute('aria-disabled', 'true');
    nbErr('');
    const id = nb.id;
    req('POST', base(id) + '/nobid-ack', { round_seq: nb.round, rev_no: nb.rev }, ui('prep_detail', 'nobid_continue')).then(function () {
      if (S.nb !== nb) return;
      closeNobid(true);   // 화면 표시 없음(Q2) — 201·200 모두 성공
    }).catch(function (e) {
      if (S.nb !== nb) return;
      nb.sending = false;
      if (btn0) btn0.removeAttribute('aria-disabled');
      const code = errtext.parse(e && e.detail).code;
      if (e && e.status === 409 && (code === 'NOTICE_CHANGED' || code === 'NOT_APPLICABLE')) {
        closeNobid(false);
        S.nbSeen = '';
        setFlash(code === 'NOTICE_CHANGED' ? T.nbChanged : T.nbGone);
        S.focusTitle = true;   // 다시 그린 뒤 제목으로(afterPaint) — 로딩 그림 중에는 제목이 곧 사라지므로 완료 뒤에 받는다
        loadDetail(id, { popup: true });   // 바뀐 공고 기록이면 새 판정으로 다시 묻는다
        return;
      }
      // 감사 기록 없이 진행되지 않게 닫지 않는다. 401·404 등은 기존 오류 문구를 재사용, 403은 권한 없음, 그 밖은 '다시 누르세요'.
      const st = e && e.status;
      nbErr(st === 401 || st === 404 ? prep.errorInfo(st, e && e.detail, curTasks(), 'nobid').text : st === 403 ? T.noWrite : T.nbAckFail);
    });
  }

  // 작은 설명 (i) 단추(preptask.tipHtml) — 누르면 말풍선을 열고 닫는다(aria-expanded). Esc는 열린 것·마우스 올림·포커스로 보이는 것까지 닫는다(.is-off).
  function onTipClick(btn) {
    const w = btn.closest ? btn.closest('.ts-tip-w') : null, on = btn.getAttribute('aria-expanded') !== 'true';
    btn.setAttribute('aria-expanded', on ? 'true' : 'false');
    if (w && w.classList) w.classList.remove('is-off');
  }
  function onTipKey(e) {
    if (!e || e.key !== 'Escape') return;
    const w = e.target && e.target.closest ? e.target.closest('.ts-tip-w') : null;
    if (!w) return;
    const b = w.querySelector('.ts-tip');
    if (b) b.setAttribute('aria-expanded', 'false');
    w.classList.add('is-off');
    e.stopPropagation();
  }
  function onTipOver(e) {
    const w = e && e.target && e.target.closest ? e.target.closest('.ts-tip-w.is-off') : null;
    if (w && !w.contains(e.relatedTarget)) w.classList.remove('is-off');   // 밖에서 다시 들어올 때만 되살린다
  }

  // ── 이벤트(#pp-root에 한 번만 위임) ──
  function onClick(e) {
    const t = e.target && e.target.closest ? e.target.closest('button, a') : null;
    if (!t) return;
    if (t.classList.contains('tm-item')) { selectCase(t.getAttribute('data-id')); return; }
    if (t.classList.contains('ts-step')) { selectStep(Number(t.getAttribute('data-i')), ''); return; }
    // 본문에 실은 기관장 카드의 단추([새로 고침]·[워드 내려받기] 등) — headcard.js가 처리한다
    const hcWhat = t.getAttribute('data-hc');
    if (hcWhat && root.headcard && root.headcard.onPaneClick && t.closest && t.closest('#pp-case')) { root.headcard.onPaneClick(hcWhat, hcEnv); return; }
    if (t.getAttribute('data-tab')) {
      S.tab = t.getAttribute('data-tab') === 'closed' ? 'closed' : 'active';
      markTabs();
      paintList();
      return;
    }
    const act = t.getAttribute('data-act');
    const cd = t.getAttribute('data-task');
    if (act && act.indexOf('pa-') === 0) { if (PA()) PA().onAct(act, t); return; }   // 제안서 담당자 가리기·열람 요청·배정 상자(12-07)
    if (act && act.indexOf('pto-') === 0) { if (PA() && PA().onPtAct) PA().onPtAct(act, t); return; }   // 4단계 PT 담당자 [+ 담당자 추가]·[빼기]·[PT 담당자로 추가](12-20, X-Button-Id pt_owner_open·pt_owner_add·pt_owner_del)
    switch (act) {
      case 'open-map': goNav('board'); return;
      case 'ts-phase': {
        const c = stepCtx(), ph = t.getAttribute('data-ph');
        if (c) selectStep(c.pt.phaseEntryIdx(ph, c.v, c.row, c.marks), '.ts-phase[data-ph="' + ph + '"]');
        return;
      }
      case 'ts-prev': stepBy(-1); return;
      case 'ts-next': openNextAsk(); return;
      case 'go-nav': goNav(t.getAttribute('data-nav')); return;
      case 'pd-save': if (t.getAttribute('aria-disabled') !== 'true') onPlanDue(); return;   // 제안서 작성 1단계 제출 마감일(12-07)
      case 'pd-final-save': if (t.getAttribute('aria-disabled') !== 'true') onPlanDue(true); return;
      case 'pd-final-clear': if (t.getAttribute('aria-disabled') !== 'true') onFinalClear(); return;   // 12-16 [공고 값으로 돌아가기] — 직접 입력을 지운다(plan_date: null)
      case 'pd-retry': if (S.selected) loadPlanDue(S.selected, { force: true }); return;
      case 'pt-save': if (t.getAttribute('aria-disabled') !== 'true') onPtSave(); return;   // 4단계 발표 일시·장소(12-11)
      case 'cer-save': if (t.getAttribute('aria-disabled') !== 'true') onCerSave(); return;   // 협약식 일시·장소(12-11)
      case 'doc-edit': onDocEdit(cd, t); return;
      case 'doc-toggle': S.foldOpen[cd] = !S.foldOpen[cd]; S.refocus = '[data-act="doc-toggle"][data-task="' + cd + '"]'; paintCase(); return;
      case 'mark': if (t.getAttribute('aria-disabled') !== 'true') onMark(t.getAttribute('data-col'), t.getAttribute('data-mk')); return;
      case 'to-board-doc': {   // 이 건의 자료가 있으면 그 자료를 바로 열고(board.openMaterial), 없으면 메뉴 첫 화면(목록)
        const mid = t.getAttribute('data-mat');
        S.mat = null;   // 다녀오면 다시 읽는다
        if (mid && root.board && root.board.openMaterial && root.board.openMaterial(Number(mid))) return;
        if (root.app && root.app.openNavItem && root.nav) root.app.openNavItem(root.nav.BOARD_ID);
        return;
      }
      case 'back': if (boardOn()) backToBoard(); return;
      case 'check': onCheck(cd, true); return;
      case 'uncheck': onUncheckAsk(cd); return;
      case 'uncheck-ok': onCheck(cd, false); return;
      case 'uncheck-no': cancelConfirm(taskSel(cd)); return;
      case 'withdraw': onWithdraw(t.getAttribute('data-req')); return;
      case 'sub-go': if (t.getAttribute('aria-disabled') !== 'true') onSubmit(); return;   // 3단계 아래 [제출](12-07)
      case 'sub-cancel': if (t.getAttribute('aria-disabled') !== 'true') onWithdraw(t.getAttribute('data-req'), { okText: root.preptask && root.preptask.T.p4.subCancelOk, refocus: '[data-act="sub-go"]' }); return;
      case 'reopen-open': {
        S.reopen = { bid: S.selected, open: true, reason: '', err: '', busy: false }; S.refocus = '#ts-reopen-reason';
        const c = stepCtx(), k = c ? c.pt.STEPS.findIndex(function (s) { return s.id === 'PREP_APPR'; }) : -1;   // 머리 잠금 상자에서 눌러도 사유 칸이 있는 [제안서 품의] 단계로
        if (k >= 0) { S.stepIdx = k; S.stepAuto = false; S.confirm = null; }
        paintCase(); return;
      }
      case 'reopen-close': S.reopen = null; S.refocus = '[data-act="reopen-open"]'; paintCase(); return;
      case 'reopen-go': if (t.getAttribute('aria-disabled') !== 'true') onReopen(); return;
      case 'reopen-cancel': if (t.getAttribute('aria-disabled') !== 'true') onWithdraw(t.getAttribute('data-req'), { okText: '확정 취소 요청을 취소했습니다.', refocus: '#ts-sub-state' }); return;
      case 'unconfirm-open': openModal('unconfirm'); return;
      case 'abort-open': {
        const sk = str(((S.detail && S.detail.view && S.detail.view.viewer) || {}).stop_kind);   // 단추를 그린 때의 종류(12-13) — 서버가 다시 판정한다. 없으면 옛 동작
        openModal('abort', has(prep.STOP_BTN, sk) ? { stopKind: sk, endReason: '' } : undefined);
        return;
      }
      case 'open-request-open': openModal('open'); return;
      case 'prep-start-open': openModal('open', { direct: true, locked: watchLocked() }); return;
      case 'owner-rejoin': onOwnerRejoin(); return;
      case 'assignee-change': {
        const dv = (S.detail && S.detail.view) || {};
        const as = (dv.assignees || []).map(function (a) { return str(a && a.emp_no); }).filter(Boolean);
        const lk = watchLocked();
        openModal('open', { change: true, cur: as, sel: as.slice(), locked: lk,
          approval: !!(dv.viewer && dv.viewer.assignee_change_mode === 'APPROVAL'),   // 목표 건 = 팀장 결재 뒤 반영
          owner: lk && dv.confirmed_by ? str(dv.confirmed_by.emp_no) : '',
          curList: lk ? (dv.assignees || []).map(function (a) { return { emp_no: str(a && a.emp_no), name: str(a && a.name) }; }) : [] });
        return;
      }
      case 'script-open': onScriptOpen(); return;
      case 'st-sec': stageSecToggle(t); return;
      case 'wr-sec': { const k = str(t.getAttribute('data-sec')); S.wrShut[k] = !S.wrShut[k]; S.refocus = '#ts-acc-h-' + k; paintCase(); return; }
      case 'stage-date': if (t.getAttribute('aria-disabled') !== 'true') onStageDate(); return;
      case 'stage-mat': if (t.getAttribute('aria-disabled') !== 'true') onStageMat(); return;
      case 'stage-result': if (t.getAttribute('aria-disabled') !== 'true') onStageResult(false); return;
      case 'stage-result-clear': if (t.getAttribute('aria-disabled') !== 'true') onStageResult(true); return;
      case 'stage-cal': onStageCal(); return;                                    // 위원회 구획 1 [달력]
      case 'sh-add': onSheetAdd(); return;                                       // 위원회 구획 2 승인안
      case 'sh-name-edit': onSheetNameEdit(t); return;
      case 'sh-del': if (t.getAttribute('aria-disabled') !== 'true') onSheetDel(t); return;
      case 'sh-row-add': onSheetRow(t, true); return;
      case 'sh-row-del': onSheetRow(t, false); return;
      case 'sh-save': if (t.getAttribute('aria-disabled') !== 'true') onSheetSave(t); return;
      case 'sh-memo': if (t.getAttribute('aria-disabled') !== 'true') onSheetMemo(t); return;
      case 'sh-memo-tg': onSheetMemoToggle(t); return;
      case 'tip': onTipClick(t); return;
      case 'sd-import':
        if (t.getAttribute('aria-disabled') === 'true') {   // 막힌 단추는 열지 않고 이유를 상태 줄(#sd-line)에 한 줄로 말한다
          const nd = sdNow();
          if (nd && nd.d) sdSay(nd, root.preptask.T.sd.cantImport(nd.d.import && nd.d.import.reason_now, nd.d.import && nd.d.import.block_reason), true);
        } else if (sdNow()) sdOpenImport(sdNow(), t.getAttribute('data-where') || '', t);
        return;
      case 'sd-add': if (t.getAttribute('aria-disabled') !== 'true') sdOpenDlg('add', '', t); return;
      case 'sd-row-add': if (t.getAttribute('aria-disabled') !== 'true') onSdRow(t, true); return;
      case 'sd-row-del': onSdRow(t, false); return;
      case 'sd-row-save': if (t.getAttribute('aria-disabled') !== 'true') onSdRowsSave(); return;
      case 'sd-orig': onSdOrig(t); return;
      case 'sd-gomark': onSdGoMark(); return;
      case 'board-result': onBoardResult(); return;
      case 'upload': onUploadPick(t.getAttribute('data-kind')); return;
      case 'download': onDownload(t.getAttribute('data-attach')); return;
      case 'setconfirm': onSetConfirmed(t.getAttribute('data-attach')); return;
      case 'clearconfirm': onClearConfirmed(t.getAttribute('data-attach')); return;
      case 'rev-new': onRevNew(t.getAttribute('data-attach')); return;
      case 'rev-hist': onRevHist(t.getAttribute('data-attach')); return;
      case 'coedit': onCoedit(t.getAttribute('data-attach')); return;
      case 'rev-dl': onRevDl(t.getAttribute('data-attach')); return;
      case 'rev-stale-go': onRevStaleGo(); return;
      case 'rev-close': closeRevDlg(true); return;
      case 'void-open': openModal('void', { attachId: t.getAttribute('data-attach'), fileName: attachName(t.getAttribute('data-attach')) }); return;
      case 'toggle-void': S.showVoid = !S.showVoid; S.refocus = '[data-act="toggle-void"]'; paintCase(); return;
      case 'to-tasks': if (root.app && root.app.openNavItem) root.app.openNavItem('tasks'); return;
      case 'nobid-notice': onNobidNotice(); return;
      case 'nobid-tidy': onNobidTidy(); return;
      case 'nobid-continue': onNobidContinue(); return;
      default: break;
    }
    switch (t.id) {
      case 'pp-retry-list': S.listState = 'loading'; paintList(); loadList(); break;
      case 'pp-retry-detail': if (S.selected) loadDetail(S.selected, { popup: true }); break;
      case 'pp-nx-ok': closeNextAsk(true); break;
      case 'pp-nx-skip': closeNextAsk(true); break;       // 4단계: 지정하지 않고 넘어가기
      case 'pp-nx-set': onNextSet(); break;               // 4단계: 확정본으로 지정하고 넘어가기
      case 'pp-nx-sched': nextAskToSched(); break;        // 7단계: 일정 등록하러 닫기
      case 'pp-st-hold': onStageHoldGo(); break;          // 5·6·7단계: 비대상으로 바꾸기(C1)
      case 'pp-st-done': onStageDoneGo(); break;          // 5·6·7단계: 완료하고 넘어가기(C2)
      case 'pp-nx-no': closeNextAsk(false); break;
      case 'pp-m-cancel': requestClose(); break;
      case 'pp-m-go': onModalGo(); break;
      case 'pp-m-keep': keepWriting(); break;
      case 'pp-m-discard': closeModal(true); break;
      default: break;
    }
  }
  function onInput(e) {
    const t = e.target;
    if (t && t.getAttribute && /^pa-/.test(t.getAttribute('data-act') || '')) { if (PA() && PA().onInput) PA().onInput(t.getAttribute('data-act'), t); return; }   // 담당자 추가 창 이름 검색(12-11)
    if (t && t.id === 'ts-reopen-reason' && S.reopen) { S.reopen.reason = t.value; S.reopen.err = ''; t.removeAttribute('aria-invalid'); return; }
    if (t && t.getAttribute && t.getAttribute('data-sd-draft')) { onSdDraftInput(t); return; }   // 제출서류 [행 추가] 초안 칸(초안만 고친다)
    if (t && t.getAttribute && t.getAttribute('data-sh')) { onSheetInput(t); return; }   // 위원회 승인안 칸·메모(초안만 고친다)
    if (t && (t.id === 'cer-date' || timeSel.isPart(t, 'cer-time') || t.id === 'cer-place')) { if (cerNow() && cerNow().err) { cerNow().err = ''; const ce = el('cer-err'); if (ce) ce.textContent = ''; } syncCerDirty(); return; }
    if (t && (t.id === 'pt-date' || timeSel.isPart(t, 'pt-time') || t.id === 'pt-place')) { if (ptNow() && ptNow().err) { ptNow().err = ''; const pe = el('pt-err'); if (pe) pe.textContent = ''; } syncPtDirty(); return; }   // 4단계 발표 일시·장소: 고치기 시작하면 이전 오류 글을 지운다
    if (!t || !t.id) return;
    if (t.id === 'ts-st-date' || timeSel.isPart(t, 'ts-st-time')) { syncDateDirty(); return; }   // 위원회 개최일자·시작 시각 [저장] 강조(사용자 12-06, 시각 12-14)
    if (t.id === 'pp-q') { S.query = t.value; paintList(); }
    else if (t.id === 'pp-open-q' && S.modal) {
      S.modal.q = t.value;
      const box = el('pp-open-picks');
      if (box) { box.innerHTML = prep.openPicksHtml(S.modal, myEmp()); updateModalUi(); }
    } else if (t.id === 'pp-reason' && S.modal) {
      S.modal.reason = t.value;
      t.removeAttribute('aria-invalid');
      updateModalUi();
    }
  }
  function onChange(e) {
    const t = e.target;
    if (t && t.getAttribute && /^pa-/.test(t.getAttribute('data-act') || '')) { if (PA()) PA().onChange(t.getAttribute('data-act'), t); return; }   // 배정 상자 후보·건너뛰기 체크(12-07)
    if (t && t.id === 'pp-file') { onFileChosen(); return; }
    if (t && (t.id === 'cer-date' || timeSel.isPart(t, 'cer-time'))) { syncCerDirty(); return; }
    if (t && (t.id === 'pt-date' || timeSel.isPart(t, 'pt-time'))) { syncPtDirty(); return; }   // 날짜·시각 고르기 창으로 고른 값(input이 안 오는 브라우저 대비)
    if (t && t.getAttribute && t.getAttribute('data-act') === 'sd-check') { onSdCheck(t); return; }   // 제출서류 '준비됨' 체크칸
    if (t && t.getAttribute) {   // 5·6·7단계 라디오·미정 체크(NEXT 143 단계 5)
      const sa = t.getAttribute('data-act');
      if (sa === 'stop-end-reason') { if (S.modal && S.modal.kind === 'abort') { S.modal.endReason = str(t.value); updateModalUi(); } return; }   // 제안 종료 사유 종류(12-13)
      if (sa === 'stage-hold') { onStageHold(t); return; }
      if (sa === 'stage-consultation') { onStageConsultation(t); return; }
      if (sa === 'stage-res-pick') { const nn = stageNow(); if (nn) S.st.res[nn.s.cd] = str(t.value); return; }
      if (sa === 'stage-tbd') { syncTbd(); syncDateDirty(); return; }
    }
    if (t && (t.id === 'ts-st-date' || timeSel.isPart(t, 'ts-st-time'))) { syncDateDirty(); return; }   // 날짜 고르기 창·시각 select로 고른 값(input이 안 오는 브라우저 대비)
    if (t && t.id === 'ts-res-cd') { const ag = el('ts-res-agenda'); if (ag) ag.disabled = str(t.value) === 'SCHEDULED'; return; }   // 안건 번호는 가결·부결일 때만
    const emp = t && t.getAttribute ? t.getAttribute('data-emp') : null;
    if (!emp || !S.modal || S.modal.kind !== 'open' || !t.closest('#pp-open-picks')) return;
    S.modal.sel = tm.togglePick(S.modal.sel, emp, prep.MAX);
    t.checked = S.modal.sel.indexOf(emp) >= 0;
    updateModalUi();
  }
  // 단계 목록 ↑↓·Home·End — 포커스만 옮긴다(고르기는 Enter·Space = 단추의 click).
  function onStepKey(e) {
    const b = e.target && e.target.closest ? e.target.closest('.ts-step') : null;
    if (!b || !root.preptask) return;
    const i = root.preptask.stepKey(Number(b.getAttribute('data-i')), e.key);
    if (i === null || i === undefined) return;
    e.preventDefault();
    const t = el('pp-case').querySelector('.ts-step[data-i="' + i + '"]');
    if (t) t.focus();
  }
  function onModalKey(e) {
    if ((!S.modal && !S.nb && !S.nextAsk && !S.revDlg) || e.key !== 'Tab') return;     // Esc는 wire()의 document 핸들러가 처리
    const list = Array.prototype.filter.call(el('pp-modal').querySelectorAll('button, input, textarea, select, a[href]'), function (n) {
      return !n.disabled && n.getClientRects().length > 0;
    }).filter(function (n, i, arr) {
      // 같은 name의 라디오 묶음은 Tab 정차 지점이 하나 — 고른 것(없으면 첫 번째)만 센다
      if (n.type !== 'radio' || !n.name) return true;
      const grp = arr.filter(function (m) { return m.type === 'radio' && m.name === n.name; });
      const on = grp.filter(function (m) { return m.checked; })[0] || grp[0];
      return n === on;
    });
    if (!list.length) return;
    const first = list[0], last = list[list.length - 1];
    const box = S.nb ? el('pp-nb') : null;
    if (box && document.activeElement === box) { e.preventDefault(); (e.shiftKey ? last : first).focus(); }   // 처음 포커스(상자) → 첫 Tab은 첫 버튼
    else if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  }
  function wire() {
    const r = el('pp-root');
    r.addEventListener('click', onClick);
    r.addEventListener('input', onInput);
    r.addEventListener('change', onChange);
    r.addEventListener('keydown', onStepKey);
    r.addEventListener('keydown', onTipKey);        // (i) 설명 말풍선 Esc 닫기
    r.addEventListener('mouseover', onTipOver);
    r.addEventListener('focusin', onSheetFocus);   // 위원회 금리 칸 '%'·'+' 표기(사용자 12-06)
    r.addEventListener('focusout', onSheetFocus);
    r.addEventListener('focusin', onSecFocus);      // 위원회 구획은 하나만 펼친다 — 다른 구획 안으로 커서가 들어오면 그 구획으로(사용자 12-06)
    // 제출서류 표: 줄을 한 번 누르거나 Enter = 창(동작 칸 없음). 위임 하나씩.
    r.addEventListener('click', onSdClick);
    r.addEventListener('keydown', onSdKey);
    r.addEventListener('toggle', onSdToggle, true);   // <details>의 toggle은 거품이 일지 않아 잡아서 받는다
    // 파일 고르는 숨은 입력 — 보이는 <button>이 .click()한다(display:none 입력을 label로 감싸지 않는다).
    const inp = document.createElement('input');
    inp.type = 'file';
    inp.id = 'pp-file';
    inp.hidden = true;
    inp.accept = prep.FILE_ACCEPT;
    inp.setAttribute('aria-hidden', 'true');
    inp.tabIndex = -1;
    r.appendChild(inp);
    // 상세 맨 위 [← 제안 준비 현황으로] — 표(#pp-board)가 있을 때만 보인다(showView). case를 다시 그려도 지워지지 않게 #pp-case 밖에 둔다.
    const pane = el('pp-pane');
    if (pane && !el('pp-back')) {
      const bk = document.createElement('button');
      bk.type = 'button';
      bk.id = 'pp-back';
      bk.className = 'pb-back';
      bk.setAttribute('data-act', 'back');
      bk.textContent = '← 제안 준비 현황으로';
      bk.hidden = true;
      pane.insertBefore(bk, pane.firstChild);
    }
    const md = el('pp-modal');
    md.addEventListener('keydown', onModalKey);
    // 배경(오버레이 자체) 클릭 → requestClose 경로(작성 중이면 '닫을까요?'). 상자에서 눌러 끌다가 배경에서 놓는 경우는 닫지 않는다.
    let downOnBg = false;
    md.addEventListener('mousedown', function (e) { downOnBg = (e.target === md); });
    md.addEventListener('click', function (e) {
      if (e.target === md && downOnBg) {
        if (S.revDlg) closeRevDlg(true); else if (S.nb) { if (!S.nb.sending) closeNobid(true); } else if (S.nextAsk) closeNextAsk(false); else requestClose();
      }
      downOnBg = false;
    });
    document.addEventListener('keydown', function (e) {
      if (e.key !== 'Escape') return;
      if (S.coedit) { e.preventDefault(); closeCoedit(); return; }   // 전체 화면 편집기 덮개가 맨 위(12-22)
      if (S.revDlg) { e.preventDefault(); closeRevDlg(true); return; }   // 판 이력·새 판 확인 팝업(12-22)
      if (S.nb) { e.preventDefault(); if (!S.nb.sending) closeNobid(true); return; }   // 팝업만 닫고 상세에 머문다(기록 없음)
      if (S.nextAsk) { e.preventDefault(); closeNextAsk(false); return; }
      if (!S.modal) return;
      e.preventDefault();
      requestClose();
    });
    wired = true;
  }

  // 화면이 열릴 때마다 불린다(app.showSoon). 선택은 유지하고 데이터는 다시 불러온다.
  prep.mount = function () {
    if (typeof document === 'undefined' || !el('pp-root')) return;
    if (!wired) wire();
    const who = whoNow();
    if (who !== S.who) { S = freshState(); S.who = who; clearQueryBox(); if (root.prepboard && root.prepboard.reset) root.prepboard.reset(); }
    const resume = !!(root.app && root.app.isResuming && root.app.isResuming());   // 열어 둔 탭으로 돌아옴 — 쓰던 기관 상세·단계를 이어 간다(12-11)
    if (boardOn()) { if (S.pendingCase) S.pendingCase = false; else if (!resume) toBoardState(); }   // 새로 열면 표부터. 지도·현황판이 openCase로 열면 상세. 탭으로 돌아오면 그대로
    const md = el('pp-modal'); md.style.display = 'none'; md.innerHTML = ''; S.modal = null; S.nextAsk = false; S.nextBusy = false; S.nextSeq = 0; S.revDlg = null; S.revPend = null; S.revOf = null;
    S.nb = null; nbRelease();
    S.confirm = null;
    clearNotices();
    refresh();
    if (S.flash) { setFlash(S.flash); S.flash = ''; }
  };
  // 계정이 바뀌면 이전 계정의 선택·목록·열린 모달·팝오버 캐시를 버린다(app.onProfileChanged).
  prep.onProfileChange = function () {
    if (typeof document === 'undefined') return;
    invalidateCache();
    if (!el('pp-root')) return;
    const who = whoNow();
    if (who === S.who) return;
    S = freshState();
    S.who = who;
    clearQueryBox();
    if (root.prepboard && root.prepboard.reset) root.prepboard.reset();
    const md = el('pp-modal'); md.style.display = 'none'; md.innerHTML = '';
    nbRelease();
    clearNotices();
    if (el('pp-root').style.display !== 'none') refresh();
  };
  prep.unmount = function () { /* 폴링 없음 */ };

  // 팝오버·현황판이 부른다: 그 기관의 사전준비를 연다(목록에서 그 행을 고르고 상세를 연다). flash는 상세가 열리면 보이는 글.
  prep.openCase = function (bid, flash) {
    if (typeof document === 'undefined' || !bid) return false;
    const who = whoNow();
    if (S.who !== who) { S = freshState(); S.who = who; }
    S.selected = String(bid);
    S.nbSeen = '';
    S.flash = flash || '';
    S.focusTitle = true;
    S.tab = 'active';
    S.query = '';
    S.detail = null;
    S.view = 'case';          // 표가 있으면 mount()가 이 값을 한 번 지켜 상세를 연다(pendingCase)
    S.fromBoard = false;
    S.pendingCase = true;
    S.boardName = '';
    S.history = openHistory;   // 이력 화면에서 연 경우에만 값이 있다(prep.openHistoryCase)
    resetSteps(null);
    if (openHistory && openHistoryStep && root.preptask && root.preptask.STEPS) {   // 이력에서 단계를 지정해 연 경우: 그 단계를 직접 고른 것으로 둔다(자동 선택·보드 줄 도착 때 -1 로 돌아가지 않게)
      const at = root.preptask.STEPS.findIndex(function (s) { return s.id === openHistoryStep; });
      if (at >= 0) { S.stepIdx = at; S.stepAuto = false; }
    }
    clearQueryBox();
    // showSoon → mount 가 아래 호출 안에서 바로 돌기 때문에 먼저 세운다. 메뉴에 있는 사람은 담당 건 카드로 열어도 false.
    S.direct = !openHistory && openDirect && !(root.app && root.app.findNavItem && root.app.findNavItem(root.nav.PREP_ID));
    let ok;
    if (openHistory) {   // 이력 화면에서 연 상세: 메뉴 항목은 그 이력 항목 그대로 둔다 — PREP_ID 로 옮기지 않는다(app.showSoon 이 historyDetailOf 로 상세를 보인다)
      histFresh = true;
      ok = !!(root.app && root.app.openNavItem && root.app.openNavItem(openHistory));
      histFresh = false;
    } else {
      ok = !!(root.app && root.app.openNavItem && root.app.openNavItem(root.nav.PREP_ID)) ||
        (openDirect && !!(root.app && root.app.openScreenDirect && root.app.openScreenDirect(root.nav.PREP_ID)));   // 담당 건 카드: 메뉴에 없어도 화면만 연다
    }
    if (!ok) { S.flash = ''; S.pendingCase = false; S.view = 'board'; S.history = ''; }
    return ok;
  };

  // 작업함 '내가 담당인 건' 카드가 부른다(12-07): openCase와 같되, 제안 준비 메뉴가 안 보이는 계정(전산팀·디자이너)도 화면을 연다. 열람 가능 여부는 서버가 건별로 판정한다.
  prep.openCaseDirect = function (bid, flash) {
    openDirect = true;
    try { return prep.openCase(bid, flash); } finally { openDirect = false; }
  };

  // 이력 화면(casehistory.js)이 부른다(184): 끝난 건의 기관 상세를 읽기 전용으로 연다. backId = 이력 메뉴 항목 id — 상세도 그 메뉴 항목 안에서 열린다(메뉴·탭·주소가 이력에 머문다).
  // stepId(선택) = 열린 뒤 바로 보일 단계 id(preptask.STEPS 의 id, 예 'PREP_WRITE'). 없거나 모르는 id 면 지금처럼 자동 단계.
  prep.openHistoryCase = function (bid, backId, stepId) {
    openHistory = String(backId || '');
    openHistoryStep = String(stepId || '');
    try { return prep.openCase(bid, ''); } finally { openHistory = ''; openHistoryStep = ''; }
  };
  // app.showSoon 이 부른다. 이 메뉴 항목에서 이력 상세를 보여야 하면 true. 새로 연 경우(histFresh)와 탭으로 돌아온 경우(resume)만 상세, 메뉴를 다시 눌렀으면 상세를 버리고 목록으로.
  // 상태를 바꾸므로 showSoon 에서만 부른다.
  prep.historyDetailOf = function (itemId, resume) {
    if (!S.history || S.history !== String(itemId) || S.view !== 'case') return false;
    if (histFresh) { histFresh = false; return true; }
    if (resume) return true;
    toBoardState();
    return false;
  };
  // '제안 준비 현황' 항목으로 들어올 때 이력 상세가 남아 있으면 비운다(앞 이력 건이 현황 화면에 비치지 않게).
  prep.leaveHistory = function () { if (S.history) toBoardState(); };

  if (typeof module !== 'undefined' && module.exports) module.exports = prep;
  else root.prep = prep;
})(typeof self !== 'undefined' ? self : this);
