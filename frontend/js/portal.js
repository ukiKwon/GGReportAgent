(function (root) {
  'use strict';
  // 로그인 뒤 시작화면(포털) — NEXT 97 3단계, 사용자 확정 11-19. 규격: handoff/agents/history/2026-11-19_97-3_첫화면_포털_규격.md.
  // 구성(위→아래): 제목 줄 → 띠 4칸(이번 달 접수 마감·국민은행 금고 협약 종료 1년 안·내 결재·다른 은행 금고 협약 종료 1년 안, 누르면 표를 거름)
  //   → 왼쪽 '기관별 입찰 일정' 표(기관 유형 탭) + 오른쪽 340px 패널 둘(오늘 할 일(NEXT 186, 대상 역할만) / 결재·확인 대기).
  // 새 판정은 만들지 않는다: 마감·예정은 dash.model, 협약 종료일은 kbboard.contractEnd(039 직접 입력 > 행안부 lofin > 기관 자료 contractExpiry),
  //   경과는 logic.splitOverdue, 상세는 dash.openDetail. kbboard.js는 읽기만 한다(normDate·contractEnd·closedBasis).
  // 규칙을 바꿀 곳: 숫자·기간 = P.CFG, 국민은행/다른 은행 가름 = P.groupOf, 다음 금고 은행 태그 = P.decided, 문구 = P.T·P.PHASE(표)·P.STAGE(30일 패널)·P.TAG_TEXT.
  // 서버 글·기관 이름은 전부 esc(). 확인 대화상자(confirm) 쓰지 않음. 화면 글에 1인칭을 쓰지 않는다(낙찰 은행 이름과 헷갈림).
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const tblEmpty = isNode ? require('./tblempty.js') : root.tblEmpty;
  const skel = isNode ? require('./skel.js') : root.skel;
  const dash = isNode ? require('./dashboard.js') : root.dashboard;
  const esc = logic.esc;
  const guide = isNode ? require('./guide.js') : root.guide;
  const P = {};
  function KB() { return isNode ? require('./kbboard.js') : root.kbboard; }
  function NRM() { return isNode ? require('./noticerec.js') : root.noticerec; }

  P.SCREEN = 'bid_notice';   // 상세 팝업 [제안 확정]의 감사 화면 이름 — 서버 허용 목록(bid_board·bid_notice·map_popover)에 규격의 home_portal이 아직 없어 가장 가까운 값을 쓴다(백엔드가 허용하면 이 한 줄만 교체)
  P.CFG = {
    SCHEDULE_DAYS: 30,            // 오른쪽 일정 패널 기간
    KPI_HOT_DAYS: 7,              // 띠 ①의 남은 날 강조 경계
    ROW_HOT_DAYS: 30,             // 표 '남은 날' 강조 경계
    END_DAYS: 365,                // '협약 종료 1년 안'
    ROW_MAX: 200,                 // 표에 그리는 최대 줄(넘으면 안내 한 줄)
    OTHER_INCLUDE_NONMUNI: true   // 다른 은행 칸에 법원·공공기관(기관 자료의 은행 칸)도 셀지 — 기획 확인 필요
  };
  P.APPROVALS_ROLES = ['영업팀장', '영업부장'];   // /approvals(작업물·최종결재)는 이 역할만 부른다(서버가 그 밖에는 빈 목록)
  // 공고 상태 판정은 영업 3역할만 한다(00_공통, 사용자 12-12) — 그 밖(디자이너·전산팀·예산팀·임원·둘러보기)에는 '공고 경과 판정' 묶음과 표의 '공고 확인 필요' 칸을 그리지 않는다.
  P.JUDGE_ROLES = ['영업팀', '영업팀장', '영업부장'];
  P.judgeHidden = function (role) { return P.JUDGE_ROLES.indexOf(String(role == null ? '' : role).trim()) < 0; };
  P.MODES = ['all', 'month', 'kb', 'other'];   // 띠 칸이 거르는 한 가지(규격: 한 번에 하나, 라디오처럼)
  P.MODE_LABEL = function (m, month) {
    return m === 'month' ? month + '월 접수 마감' : (m === 'kb' ? '국민은행 금고 협약 종료 1년 안' : (m === 'other' ? '다른 은행 금고 협약 종료 1년 안' : '전체'));
  };
  P.STAGE = { plan: ['공고 예정', ''], est: ['추정 공고', 'est'] };   // 30일 패널 칩 [글, .pt-chip 수식]
  P.PHASE = { pre: ['공고 전', ''], open: ['공고 중', 'on'], done: ['공고 종료', 'end'] };   // 표 '단계' 칸
  P.TAG_TEXT = { kept: '재유치 확정', next: '차기 확정', won: '신규 확정', ended: '입찰 끝남' };
  P.T = {
    kpiDeadline: function (m) { return m + '월 접수 마감'; },
    kpiKb: '국민은행 금고 협약 종료 1년 안', kpiAppr: '내 결재', kpiOther: '다른 은행 금고 협약 종료 1년 안',
    otherTitle: '데려올 기회: 다른 은행이 금고인 기관 중 1년 안에 협약이 끝나는 곳',
    sub: {
      busy: '불러오는 중', failed: '불러오지 못함', offline: '로그인과 서버 연결이 필요합니다',
      dlOnly: '공고로 확정된 마감만', dlEst: function (n) { return '확정 공고만, 추정 ' + n + '곳 별도'; },
      dlNear: function (d) { return '가장 가까운 D-' + d; }, dlNone: function (m) { return m + '월에 확정된 접수 마감 없음'; },
      kbNone: '1년 안에 끝나는 국민은행 협약 없음', kbFirst: function (d) { return '가장 빠른 종료 ' + d; },
      otherNone: '1년 안에 끝나는 다른 은행 협약 없음', otherTop: function (b, n) { return b + ' ' + n + '곳 가장 많음'; },
      noBank: '등록된 금고 약정 없음', deniedInst: '기관 정보 열람 권한 없음', deniedAppr: '결재함 권한 없음', deniedAssign: '배정 목록 권한 없음', deniedDue: '예상 공고일 목록 권한 없음',
      apprDecide: '처리할 결재', apprMine: '결재 대기 중', apprDecideNone: '처리할 결재 없음', apprMineNone: '결재 대기 중인 건 없음',
      partial: ' · 일부는 받지 못함' },
    errSrc: { bank: '금고 약정을', approvals: '결재 목록을', assign: '배정 목록을', notice: '공고 경과 판정 기록을', due: '예상 공고일 확인 목록을' },
    errMsg: function (s) { return s + ' 불러오지 못했습니다. 서버 연결을 확인한 뒤 다시 불러오세요.'; },
    retry: '다시 불러오기', unfilter: '거르기 풀기',
    orderNote: '공고 확인 필요 → 공고(예정)일 순 → 추정일 지남·지연 → 공고 종료', doneLast: '공고 종료는 맨 아래',
    checkNeeded: '공고 확인 필요', noDeadline: '마감일 미확인', na: '해당 없음', lapsed: '추정일 지남', delayed: '미정(지연·재공고 대기)',
    doneHead: function (n) { return '공고 종료 ' + n + '곳'; },
    emptyAll: '1년 안에 다가오는 입찰이 없습니다.',
    emptyOrg: '이 유형에는 해당하는 기관이 없습니다.',
    emptyMode: function (m, month) { return m === 'month' ? month + '월에 접수 마감인 기관이 없습니다.' : (m === 'kb' ? '1년 안에 협약이 끝나는 국민은행 금고 기관이 없습니다.' : '1년 안에 협약이 끝나는 다른 은행 금고 기관이 없습니다.'); },
    capHead: '앞의 ', capTail: '곳만 표시',
    listFootBtn: '목표/관심 기관 설정 열기', helpBtn: '읽는 법', helpTitle: '기관별 입찰 일정 읽는 법',
    schedEmpty: function (d) { return d + '일 안에 공고나 접수 마감 일정이 없습니다.'; }, schedFootBtn: '입찰 공고 현황 열기',
    waitAllEmpty: '기다리는 결재나 확인할 일이 없습니다.', none: '없음',
    grp: { appr: '처리할 결재', mine: '내가 올린 결재', judge: '공고 경과 판정', assign: '나에게 배정된 일', due: '예상 공고일 확인' },
    dueSr: ' 기관의 예상 공고일 확인이 필요합니다.', dueEst: '추정', dueAi: 'AI 추정', dueRec: '담당 확인',
    dueEstBasis: '지난 이력상 같은 시기에 공고가 떴던 기관들을 토대로 한 예상일',
    dueRecTitle: function (d) { return '공고 상태 기록에 담당자가 적은 공고 예정일(' + d + ')'; },
    dueAiTitle: function (d) { return 'AI 추정 협약 주기로 계산한 날짜(' + d + ')'; },
    dueEstTitle: { cycle: function (d) { return '지난 공고 주기로 추정한 날짜(' + d + ')'; }, institution: function (d) { return '협약 종료일로 추정한 날짜(' + d + ')'; } },
    dueCap: '오래 지난 순으로 50건까지만 보입니다.', dueCapN: '50+',
    noRecDue: function (n) { return n + '은(는) 기관 목록에 없어 상세를 열 수 없습니다. 입찰 공고 현황에서 찾아 보세요.'; },
    noApprovals: '결재함을 열 수 없습니다. 위쪽 [결재함] 단추에서 여세요.',
    noNotice: '입찰 공고 현황을 열 수 없습니다. 왼쪽 메뉴의 [입찰 공고 현황]에서 여세요.',
    noDash: '목표/관심 기관 설정을 열 수 없습니다. 왼쪽 메뉴에서 여세요.', noTasks: '작업함을 열 수 없습니다. 왼쪽 메뉴의 [작업함]에서 여세요.',
    noRec: '기관 정보를 찾지 못했습니다. 시작화면을 다시 열어 주세요.',
    noPrep: '제안 준비 현황을 열 수 없습니다. 왼쪽 메뉴의 제안 준비 [대시보드]에서 여세요.'
  };
  // 시작화면 '오늘 할 일' 패널 문구(NEXT 186, design-reviewer 6-3 문구 표). 팀원 = 명령형, 팀장 = 상태형. 조사는 표에 박아 두고 자동으로 붙이지 않는다.
  P.T.today = {
    title: '오늘 할 일', busy: '불러오는 중', failed: '불러오지 못함', denied: '오늘 할 일 열람 권한 없음',
    selfOnly: '본인 건만', selfOnlySr: ' (팀을 정하지 못해 본인 건만 보입니다)',
    helloMember: '오늘 할 일', helloLead: '오늘 팀 할 일', helloWork: '진행 중 작업',
    none: ' 없음', overdueMember: '지난 일', overdueWork: '지난 마감', appr: '결재', unit: '건',
    chipAll: '전체', chipMore: function (n) { return '외 ' + n; }, chipFold: '접기', chipsLabel: '팀원별로 보기',
    liveMember: function (name, n) { return name + ' 할 일 ' + n + '건 보임'; }, liveAll: function (n) { return '팀 할 일 ' + n + '건 보임'; },
    sr: { over: function (n) { return ' (' + n + '일 지남)'; }, today: ' (오늘)', left: function (n) { return ' (' + n + '일 남음)'; },
      tbd: ' (날짜 미정으로 표시됨)', none: ' (날짜 없음)', overdueMember: function (n) { return ' (지난 일 ' + n + '건)'; }, unit: '건' },
    undated: '미정', est: '추정', frac: function (a, b) { return '서류 ' + a + '/' + b; },
    msBasis: function (ms) { return ms + ' 날짜 기준'; },
    msName: { PROPOSAL_SUBMIT: '제안 공고마감일', PROPOSAL: '제안서 작성기한', PT: '제안발표', FIN_COMMITTEE: '금리승인', BIZ_COMMITTEE: '출연금심의위원회', BOARD: '이사회', CEREMONY: '협약식' },
    groupOrg: '마감일 없는 작업', groupSay: function (n) { return '진행 중 ' + n + '건'; },
    more: '건 더', openPrep: '제안 준비 현황 열기', openTasks: '작업함 열기',
    // 별(고정)·소제목 띠·펼치기(사용자 12-14, 시안 A-2). 동작 이름은 '고정' 하나로 통일한다('별표'·'즐겨찾기' 쓰지 않음)
    bandPin: '고정', bandRest: '할 일',
    pinOn: function (n) { return (n || '이 건') + ' 위로 고정'; }, pinOff: function (n) { return (n || '이 건') + ' 고정 풀기'; },
    livePin: function (n, k) { return (n || '이 건') + ' 위로 고정함. 고정 ' + k + '건'; }, liveUnpin: function (n) { return (n || '이 건') + ' 고정 풀림'; },
    pinFull: function (m) { return '고정은 ' + m + '건까지입니다. 하나를 풀고 다시 누르세요.'; },
    pinFail: '고정을 바꾸지 못했습니다. 잠시 뒤 다시 눌러 주세요.', pinGone: '이 건은 지금 오늘 할 일에 없어 고정할 수 없습니다.',
    unfold: ['나머지 ', '건 펼치기'], fold: '접어 두기',
    beyond: function (n, work) { return '그 밖의 ' + n + '건은 [' + (work ? '작업함' : '제안 준비 현황') + ']에서 보세요.'; },
    stepName: { START: '담당자 지정', NOTICE_CHECK: '입찰공고확인', INST_ANALYSIS: '기관 정보 분석', PROFIT: '수익성분석', FIN_COMMITTEE: '금리승인',
      BIZ_COMMITTEE: '출연금심의위원회', BOARD: '이사회', PREP_PLAN: '담당자 및 마감일정', PREP_WRITE: '제안서 및 서류', PREP_APPR: '제안서 품의',
      PT: '제안발표(PT)', RESULT: '결과발표', PRIORITY_NEGO: '우선협상', AGREE_LEGAL: '협약서', AFTER_CARE: '사후 관리', CEREMONY: '협약식' },
    evName: { FIN_COMMITTEE: '금리승인', BIZ_COMMITTEE: '출연금심의위원회', PT: '제안발표', CEREMONY: '협약식' },
    call: ['예상 공고일 확인이 필요합니다', '예상 공고일 확인 필요'],
    evSet: [' 날짜를 넣으세요', ' 날짜 미입력'], evTbd: [' 날짜가 정해지면 넣으세요', ' 날짜 미정'],
    boardSet: ['이사회 날짜를 넣으세요', '이사회 날짜 미입력'], boardTbd: ['이사회 날짜가 정해지면 넣으세요', '이사회 날짜 미정'],
    requestSubmit: ['[제안 준비완료]로 사내 제출 확인을 받으세요', '사내 제출 확인 전'],
    target: ['목표일을 넣으세요', '목표일 미입력'], plan: ['담당자와 마감일정을 정하세요', '담당자·마감일정 미정'],
    doStep: { START: ['담당자를 지정하세요', '담당자 미지정'], NOTICE_CHECK: ['입찰 공고를 확인하세요', '공고 확인 전'],
      INST_ANALYSIS: ['기관 정보 분석을 마치세요', '기관 정보 분석 중'], PROFIT: ['수익성분석을 마치세요', '수익성분석 중'],
      FIN_COMMITTEE: ['금리승인을 받으세요', '금리승인 전'], BIZ_COMMITTEE: ['출연금심의위원회를 거치세요', '출연금심의위원회 전'],
      BOARD: ['이사회 준비를 마치세요', '이사회 준비 중'], PREP_WRITE: ['제안서와 서류를 마무리하세요', '제안서·서류 작성 중'],
      PREP_APPR: ['제안서 품의를 올리세요', '제안서 품의 전'], PT: ['제안발표를 준비하세요', '제안발표 준비 중'],
      RESULT: ['결과발표를 확인하세요', '결과발표 대기'], PRIORITY_NEGO: ['우선협상을 진행하세요', '우선협상 중'],
      AGREE_LEGAL: ['협약서를 마무리하세요', '협약서 진행 중'], AFTER_CARE: ['사후 관리를 챙기세요', '사후 관리 중'],
      CEREMONY: ['협약식을 준비하세요', '협약식 준비 중'] },
    autoExcluded: function (n) { return '결재자가 지정되지 않은 팀원 ' + n + '명의 건은 보이지 않습니다. 시스템 관리자에게 결재자 지정을 요청하세요.'; }
  };
  P.T.errSrc.today = '오늘 할 일을';
  P.TODAY_URL = '/me/today-tasks';
  P.TODAY_SCREEN = 'home_portal';
  P.TODAY_ROLES = ['영업팀', '영업팀장', '디자이너', '전산팀', '전산팀장'];   // 대상 역할 밖이면 패널을 그리지 않는다(영업부장·예산팀·임원 등)
  P.TODAY_MAX = 5;                                                         // 보이는 줄 수
  P.TODAY_HOT_DAYS = 3;                                                    // 이 안이면 빨강 ▲(왼쪽 표의 30일과 다른 척도 — 할 일은 날 단위)
  P.todayRole = function (role) { return P.TODAY_ROLES.indexOf(String(role == null ? '' : role).trim()) >= 0; };
  P.PIN_URL = '/me/today-pins/';   // PUT(켜기)·DELETE(끄기) + 건 번호. 별은 내 계정에 서버 저장(사용자 12-14)
  // 별 기능이 켜진 응답인가 — 루트 pin_max 가 양의 숫자. 서버가 아직 없으면 별·띠를 그리지 않는다(줄 마크업은 옛 그대로)
  P.todayPinOn = function (d) { return !!d && d.pin_max !== null && d.pin_max !== undefined && d.pin_max !== '' && isFinite(Number(d.pin_max)) && Number(d.pin_max) > 0; };
  // 급한 줄 = D-day~D-3. 지난 마감(D+n)과 날짜 없음은 제외
  P.todayIsHot = function (it) { const n = nz(it && it.days, null); return n !== null && n >= 0 && n <= P.TODAY_HOT_DAYS; };
  // today 응답이 ok 이고 view_cd 가 MEMBER·LEAD 일 때만 아래 패널의 '예상 공고일 확인' 묶음을 숨긴다(today 가 실패하면 남겨 그 할 일이 화면에서 사라지지 않게)
  P.hidesDue = function (today) {
    const d = today && today.status === 'ok' ? today.data : null;
    return !!d && (d.view_cd === 'MEMBER' || d.view_cd === 'LEAD');
  };
  // 오늘 할 일이 가져간 건(같은 bid_case_id)만 '예상 공고일 확인'에서 뺀다. 개시 전 확정·공고 대기 건처럼 오늘 할 일에 없는 줄은 남긴다.
  // today 가 가져가지 않는 상황(실패·디자이너·전산)이면 원본 그대로. bid_case_id 가 없는 줄은 비교할 수 없으니 남긴다.
  P.dueLeft = function (rawItems, today) {
    const items = rawItems || [];
    if (!P.hidesDue(today)) return items;
    const taken = {};
    ((today.data && today.data.items) || []).forEach(function (t) { if (t && t.bid_case_id != null) taken[String(t.bid_case_id)] = true; });
    return items.filter(function (x) { return !(x && x.bid_case_id != null && taken[String(x.bid_case_id)]); });
  };
  P.URLS = { bank: '/bank-contracts/summary', perms: '/approval-requests/my-perms', inbox: '/approval-requests?box=inbox',
    mine: '/approval-requests?box=mine', assign: '/me/assignments', appr: '/approvals', due: '/me/notice-due' };
  P.SALES_ROLES = ['영업팀', '영업팀장', '영업부장'];   // /me/notice-due는 영업 계열만(그 밖은 서버 403)
  P.sourcesFor = function (role) {
    const a = ['bank', 'perms', 'inbox', 'mine', 'assign'];
    if (P.APPROVALS_ROLES.indexOf(role) >= 0) a.push('appr');
    if (P.SALES_ROLES.indexOf(role) >= 0) a.push('due');
    return a;
  };

  // ── 순수: 공통 ─────────────────────────────────────────────────────
  function isKb(b) { return /국민/.test(String(b == null ? '' : b)); }
  function nameCmp(a, b) { return a.name < b.name ? -1 : (a.name > b.name ? 1 : 0); }
  function dText(n) { return n === 0 ? 'D-day' : (n > 0 ? 'D-' + n : 'D+' + (-n)); }
  function itemsOf(d) { return Array.isArray(d) ? d : ((d && d.items) || []); }
  function bankText(names) { return names.length ? names.slice(0, 2).join('·') + (names.length > 2 ? ' 외 ' + (names.length - 2) : '') : ''; }

  // 팀 확정(사용자 11-19): 공동 금고는 국민은행이 어느 한쪽이라도 맡으면 'kb', 아니면 'other'. 두 칸에 중복으로 세지 않는다.
  // banks = 지금 금고 은행 이름들, kbKnown = 수집 자료(KB_VERIFIED 등)가 이미 국민은행이라 한 기관. 은행을 모르면 ''.
  P.groupOf = function (banks, kbKnown) {
    if (kbKnown || (banks || []).some(isKb)) return 'kb';
    return (banks || []).length ? 'other' : '';
  };

  // 금고 줄. 039 요약(lines_now + lines_next) > 행안부(lofin) > 기관 자료 은행 칸. 시작 전 약정(start 가 오늘 뒤)은 호출 쪽이 나눈다.
  // 서버 /bank-contracts/summary의 lines_now는 지금 유효한 줄(CURRENT)만 준다(qa 11-19 P1) — 시작 전 줄은 lines_next로 받기로 하고(백엔드 이관, NEXT 97), 그전까지 039 기관의 재유치·차기 태그는 붙지 않는다.
  P.linesOf = function (rec, sum, lofin, today) {
    const K = KB();
    const arr = function (k) { return sum && Array.isArray(sum[k]) ? sum[k] : []; };
    const l039 = arr('lines_now').concat(arr('lines_next')).filter(function (l) { return l && l.bank_name; });
    if (l039.length) return l039.map(function (l) { return { bank: String(l.bank_name), end: K.normDate(l.term_to), start: K.normDate(l.term_from), src: 'direct' }; });
    const lo = dash.lofinLines(rec, lofin, today);
    if (lo.length) return lo.map(function (l) { return { bank: l.bank, end: K.normDate(l.end), start: K.normDate(l.start), src: 'lofin' }; });
    const b = String(rec.bank || '').trim();
    if (b) return [{ bank: b, end: dash.kindOfRec(rec) === '지자체' ? '' : K.normDate(rec.contractExpiry), start: '', src: 'expiry' }];
    return [];
  };

  // 다음 금고 은행 태그(사용자 11-19: 숫자에서 빼지 않고 태그만 붙여 후순위).
  //  kept 재유치 확정 = 지금 국민은행 + 시작 전 약정도 국민은행 / next 차기 확정 = 시작 전 약정이 다른 은행
  //  won 신규 확정 = 지금 다른 은행인데 다음은 국민은행(시작 전 약정 또는 KB_NEXT) / ended 입찰 끝남 = 공고 종료·입찰 없음(다음 은행은 모른다)
  P.decided = function (group, kind, fut, basis) {
    if (fut.length) {
      const k = fut.filter(function (l) { return isKb(l.bank); })[0];
      return k ? { tag: group === 'kb' ? 'kept' : 'won', next: k.bank } : { tag: 'next', next: fut[0].bank };
    }
    if (kind === 'next') return { tag: 'won', next: '국민은행' };
    if (basis && basis.cd !== 'CONTRACT_DECIDED') return { tag: 'ended', next: '' };
    return { tag: '', next: '' };
  };

  // 전 기관을 국민은행(kb)·다른 은행(other)으로 가르고 협약 종료일까지 일수를 낸다.
  // o = { today:Date, verified, next(KB_NEXT), lofin, sumById:{id→039 항목}, snap(noticerec.snap) }.
  // → { kb:[], other:[](종료 0~1년 안, 종료 가까운 순), past:[](종료일 지남 — 숫자에서 빼고 '공고 경과 판정' 대기로), noEndN, noBankN, byKey }
  P.bankBuckets = function (list, o) {
    o = o || {};
    const K = KB(), today = o.today, ts = logic.localDateStr(today), sumById = o.sumById || {};
    const out = { kb: [], other: [], past: [], noEndN: 0, noBankN: 0, byKey: {} };
    logic.dedupeByInstitution(list || []).forEach(function (rec) {
      const key = logic.instKey(rec), id = rec.institutionId ? String(rec.institutionId) : '';
      const kind = dash.oursKind(rec, o.verified, o.next);   // 'muni'|'court'|'public'|'next'(2027년부터)|''
      const sum = id && Object.prototype.hasOwnProperty.call(sumById, id) ? sumById[id] : null;
      const lines = P.linesOf(rec, sum, o.lofin, today);
      const cur = lines.filter(function (l) { return !l.start || l.start <= ts; });
      const fut = lines.filter(function (l) { return l.start && l.start > ts; });
      const banks = [];
      cur.forEach(function (l) { if (banks.indexOf(l.bank) < 0) banks.push(l.bank); });
      const group = kind === 'next' ? 'other' : P.groupOf(banks, !!kind);
      if (!group) { out.noBankN += 1; return; }
      if (group === 'other' && !P.CFG.OTHER_INCLUDE_NONMUNI && dash.kindOfRec(rec) !== '지자체') return;
      let end = '', src = '';
      if (group === 'kb') {
        // 현재 줄의 039 국민은행 종료일만 직접 값으로 넘긴다(시작 전 약정의 종료일이 섞이지 않게). 나머지 우선순위는 contractEnd 그대로.
        const direct = {}, kd = cur.filter(function (l) { return l.src === 'direct' && isKb(l.bank) && l.end; }).map(function (l) { return l.end; }).sort()[0];
        if (kd) direct[key] = kd;
        const ce = K.contractEnd(rec, { lofin: o.lofin, direct: direct, today: today });
        end = ce.date; src = ce.src;
      } else {
        const ends = cur.filter(function (l) { return !isKb(l.bank) && l.end; }).map(function (l) { return l.end; }).sort();
        end = ends.filter(function (e) { return e >= ts; })[0] || ends[ends.length - 1] || '';
        src = cur[0] ? cur[0].src : '';
      }
      const nx = P.decided(group, kind, fut, K.closedBasis(id, o.snap, today, sum));
      const endDays = end ? logic.daysUntil(end, today) : null;
      const it = { key: key, id: id, rec: rec, name: rec.name || '', region: rec.region || '', org: dash.kindOfRec(rec), group: group,
        bank: bankText(banks), end: end, endDays: endDays, src: src, tag: nx.tag, nextBank: nx.next };
      out.byKey[key] = it;
      if (endDays === null || endDays === Infinity) { out.noEndN += 1; return; }
      if (endDays < 0) { out.past.push(it); return; }
      if (endDays <= P.CFG.END_DAYS) out[group].push(it);
    });
    const byEnd = function (a, b) { return (a.endDays - b.endDays) || nameCmp(a, b); };
    out.kb.sort(byEnd); out.other.sort(byEnd); out.past.sort(byEnd);
    return out;
  };
  P.decidedNote = function (items) {
    const c = { kept: 0, next: 0, won: 0, ended: 0 };
    (items || []).forEach(function (it) { if (Object.prototype.hasOwnProperty.call(c, it.tag)) c[it.tag] += 1; });
    const parts = ['kept', 'next', 'won', 'ended'].filter(function (k) { return c[k] > 0; }).map(function (k) { return P.TAG_TEXT[k] + ' ' + c[k] + '곳'; });
    return parts.length ? parts.join(' · ') + ' 포함' : '';
  };

  // ① {M}월 접수 마감 — 공고로 확정된 마감일(phase receiving)이 이번 달에 드는 곳. 추정은 센 값에 넣지 않고 '이번 달 공고 예정이 추정인 곳'을 따로 센다.
  P.deadlineKpi = function (model, today) {
    const ym = logic.localDateStr(today).slice(0, 7);
    let n = 0, n7 = 0, estN = 0, nearest = null;
    ((model && model.notice) || []).forEach(function (it) {
      if (it.phase === 'receiving' && String(it.receiveTo || '').slice(0, 7) === ym) {
        n += 1;
        if (it.deadlineDays <= P.CFG.KPI_HOT_DAYS) { n7 += 1; nearest = nearest === null ? it.deadlineDays : Math.min(nearest, it.deadlineDays); }
      }
    });
    ((model && model.upcoming) || []).forEach(function (it) {
      if (it.confidence !== '확정' && String(it.date || '').slice(0, 7) === ym) estN += 1;
    });
    return { month: today.getMonth() + 1, n: n, n7: n7, nearest: nearest, estN: estN };
  };

  // ③ 내 결재 — 결재자는 처리할 건수(/approvals 작업물·최종결재 + 받은 결재 중 can_decide), 결재 권한이 없으면 내가 올려 대기(PENDING) 건수.
  // src = { perms, inbox, mine, appr } 각 { status, data }. 결재자 판정은 my-perms(rank_can_approve·can_approve), 못 받으면 처리할 건이 보이는지로.
  function agg(sts) {
    const ok = sts.filter(function (x) { return x === 'ok'; }).length;
    const busy = sts.some(function (x) { return x === 'loading' || x === 'idle'; });
    if (ok === sts.length) return { status: 'ok', partial: false };
    if (!ok) return { status: busy ? 'loading' : (sts.every(function (x) { return x === 'denied'; }) ? 'denied' : (sts.some(function (x) { return x === 'offline'; }) ? 'offline' : 'error')), partial: false };
    return { status: 'ok', partial: true };
  }
  P.approvalKpi = function (src, role) {
    const s = src || {};
    const st = function (k) { return (s[k] && s[k].status) || 'idle'; };
    const data = function (k) { return st(k) === 'ok' ? itemsOf(s[k].data) : []; };
    const needAppr = P.APPROVALS_ROLES.indexOf(role) >= 0;
    if (st('perms') === 'loading' || st('perms') === 'idle') return { mode: 'decide', n: 0, status: 'loading', partial: false };
    const decN = data('inbox').filter(function (x) { return x && x.can_decide === true; }).length;
    const apprN = needAppr ? data('appr').length : 0;
    const perms = st('perms') === 'ok' ? (s.perms.data || {}) : null;
    const approver = perms ? (perms.rank_can_approve === true || perms.can_approve === true) : (decN > 0 || apprN > 0);
    const names = approver ? (needAppr ? ['inbox', 'appr'] : ['inbox']) : ['mine'];
    const n = approver ? decN + apprN : data('mine').filter(function (x) { return x && x.status === 'PENDING'; }).length;
    const a = agg(names.map(st));
    return { mode: approver ? 'decide' : 'mine', n: n, status: a.status, partial: a.partial };
  };

  // 경과 기관 = 예정일이 지난 기관(model.overdue) + 협약 종료일이 지난 기관(buckets.past). 같은 기관은 한 번만(예정일 경과가 먼저).
  // days = 지난 일수(D+n). date·est = D+n의 기준인 공고 예정일(협약 종료일 기준 줄은 예정일이 없어 '').
  P.overdueAll = function (model, buckets) {
    const seen = {}, out = [];
    const add = function (x) { if (!seen[x.key]) { seen[x.key] = true; out.push(x); } };
    ((model && model.overdue) || []).forEach(function (it) { add({ key: it.key, rec: it.rec, name: it.name, days: it.days, date: it.date || '', est: it.confidence !== '확정' }); });
    ((buckets && buckets.past) || []).forEach(function (it) { add({ key: it.key, rec: it.rec, name: it.name, days: -it.endDays, date: '', est: false }); });
    return out;
  };
  // 판정 기록(logic.recordView)으로 가른 경과 기관 { pending, delayed, done }. 대기 패널과 표가 같이 쓴다.
  P.judgeSplit = function (model, buckets, snap, today) { return logic.splitOverdue(P.overdueAll(model, buckets), snap, logic.localDateStr(today)); };
  // 공고 경과 판정 대기 줄(대기 패널 ②묶음): 경과 기관 중 미처리만. 표의 '공고 확인 필요'도 이 목록 하나를 쓴다(사용자 11-26).
  P.judgeItems = function (model, buckets, snap, today) {
    return P.judgeSplit(model, buckets, snap, today).pending.sort(function (a, b) { return (a.days - b.days) || nameCmp(a, b); });
  };
  P.judgeCount = function (model, buckets, snap, today) { return P.judgeItems(model, buckets, snap, today).length; };
  // 대기 패널 ①묶음의 줄: 결재자는 처리할 건(받은 결재 can_decide + 작업물), 아니면 내가 올려 대기(PENDING). 최대 50줄.
  P.apprItems = function (src, role, mode) {
    const s = src || {}, d = function (k) { return s[k] && s[k].status === 'ok' ? itemsOf(s[k].data) : []; };
    const one = function (x) { return { title: String(x.title || x.type_label || '결재 요청'), meta: String(x.type_label || '') }; };
    if (mode === 'mine') return d('mine').filter(function (x) { return x && x.status === 'PENDING'; }).map(one).slice(0, 50);
    const a = d('inbox').filter(function (x) { return x && x.can_decide === true; }).map(one);
    const t = P.APPROVALS_ROLES.indexOf(role) >= 0 ? d('appr').map(function (x) { return { title: [x.institution_name, x.gate || x.team].filter(Boolean).join(' · ') || '결재 요청', meta: '결재' }; }) : [];
    return a.concat(t).slice(0, 50);
  };

  P.sumMap = function (src) {
    const m = {};
    if (src && src.status === 'ok' && src.data) itemsOf(src.data).forEach(function (x) { if (x && x.institution_id) m[String(x.institution_id)] = x; });
    return m;
  };

  // ── 순수: 표·일정 줄 ───────────────────────────────────────────────
  // 한 기관 한 줄. 우선순위 공고 중·공고 종료(진행 공고 기록) > 공고 예정(확정·추정) > 협약 종료일만 있는 곳(국민은행·다른 은행 1년 안).
  // kind·date·days·est·sortDate·inMonth = 30일 패널·띠 거르기용(뜻을 바꾸지 않는다). stage·ndate·nest·ndays·nsort = 표 칸용.
  // stage: pre 공고 전 / open 공고 중 / done 공고 종료. ndate 공고(예정)일, ndays = 공고 전은 예정일까지, 공고 중은 접수 마감까지.
  // check = 공고 확인 필요(P.judgeItems 목록과 같은 기관·같은 D+n, ndays 음수). 접수 중 공고가 아니면 결과 태그·마감 지난 공고보다 앞선다.
  //   결과 태그(kept·next·won·ended)가 함께 있으면 stage만 done(칩 '공고 종료'), check·맨 위 위치는 그대로.
  // 판정 기록이 있는 경과 기관(공고 자료 줄은 제외): 공고 종료·입찰 없음·결과 태그 = done / 공고 진행 중 = open(마감일 미확인)
  //   / 지연·재공고 대기 = pre + delayed.
  // lapsed = 그 목록에는 없는데 추정 예정일이 지난 줄(ndays 없음).
  //   opts.noJudge = 공고 상태를 판정하지 않는 역할(영업 3역할 외, 12-12): '공고 확인 필요' 칸·줄을 만들지 않는다(그 기관은 추정일 지남으로 보인다).
  P.tableRows = function (model, buckets, today, snap, opts) {
    const seen = {}, rows = [], by = (buckets && buckets.byKey) || {}, ts = logic.localDateStr(today), ym = ts.slice(0, 7);
    const judgeList = opts && opts.noJudge ? [] : P.judgeItems(model, buckets, snap, today), judged = {};
    judgeList.forEach(function (x) { judged[x.key] = x; });
    const split = P.judgeSplit(model, buckets, snap, today), handledList = split.delayed.concat(split.done), handled = {};
    handledList.forEach(function (x) {
      const rv = logic.recordView(x.rec, snap, ts);
      handled[x.key] = { cd: rv.item.status_cd, date: x.date, est: x.est };
    });
    function base(it, kind, date, days, est) {
      const b = by[it.key], inSet = !!b && typeof b.endDays === 'number' && b.endDays >= 0 && b.endDays <= P.CFG.END_DAYS;
      return { key: it.key, rec: it.rec, name: it.name, region: it.region, org: dash.kindOfRec(it.rec), kind: kind, date: date, days: days, est: est,
        sortDate: date ? (est ? date.slice(0, 7) + '-01' : date) : '9999-12-31',
        inMonth: kind === 'notice' && !!date && date.slice(0, 7) === ym,
        group: inSet ? b.group : '', bank: b ? b.bank : '', end: b && b.end ? b.end : '', endDays: b ? b.endDays : null,
        tag: b ? b.tag : '', nextBank: b ? b.nextBank : '' };
    }
    function put(r, stage, ndate, nest, ndays) {
      const h = r.kind === 'notice' || r.kind === 'done' ? null : handled[r.key];   // 공고 자료 줄은 판정 기록보다 먼저
      r.delayed = false;
      if (h) {
        if (r.tag || h.cd === 'CLOSED' || h.cd === 'NO_BID') { stage = 'done'; ndate = noticed(r.rec); nest = false; }
        else {
          stage = h.cd === 'IN_PROGRESS' ? 'open' : 'pre';
          if (h.date) { ndate = h.date; nest = h.est; }
          if (h.cd === 'DELAYED') r.delayed = true;
        }
        ndays = null;
      }
      const j = stage === 'open' ? null : judged[r.key];
      if (j) { stage = r.tag ? 'done' : 'pre'; ndate = j.date; nest = !!j.date && j.est; ndays = -j.days; }
      r.check = !!j;
      r.lapsed = !j && !h && stage === 'pre' && typeof ndays === 'number' && ndays < 0;
      if (r.lapsed) ndays = null;
      r.stage = stage; r.ndate = ndate; r.nest = nest; r.ndays = ndays;
      r.nsort = ndate ? (nest ? ndate.slice(0, 7) + '-01' : ndate) : '9999-12-31';
      rows.push(r); seen[r.key] = true;
    }
    // 공고 종료 줄의 날짜 = 확인된 지난 공고일만. 추정일은 끝난 회차에 붙이지 않는다.
    function noticed(rec) { return rec && rec.confirmed && rec.contractEnd && rec.contractEnd <= ts ? String(rec.contractEnd) : ''; }
    ((model && model.notice) || []).forEach(function (it) {
      if (it.phase === 'awaiting' || it.late) { put(base(it, 'done', '', null, false), 'done', it.date || '', false, null); return; }
      const known = it.phase === 'receiving' && it.receiveTo;
      const r = base(it, 'notice', known ? it.receiveTo : '', known ? it.deadlineDays : null, false);
      put(r, 'open', it.date || '', false, r.days);
    });
    ((model && model.upcoming) || []).forEach(function (it) {
      if (seen[it.key]) return;
      const est = it.confidence !== '확정';
      const r = base(it, est ? 'est' : 'plan', it.date, it.days, est);
      if (r.tag) put(r, 'done', noticed(it.rec), false, null);
      else put(r, 'pre', it.date, est, it.days);
    });
    ['kb', 'other'].forEach(function (g) {
      ((buckets && buckets[g]) || []).forEach(function (b) {
        if (seen[b.key]) return;
        const r = base({ key: b.key, rec: b.rec, name: b.name, region: b.region }, g, b.end, b.endDays, false);
        if (r.tag) { put(r, 'done', noticed(b.rec), false, null); return; }
        const e = logic.expiryEstimate(b.end) || '';
        put(r, 'pre', e, !!e, e ? logic.daysUntil(e, today) : null);
      });
    });
    // 판정 목록(수를 같게)이나 판정 기록은 있는데 표에 줄이 없는 기관. kind 'judge'는 30일 패널에 들지 않는다.
    judgeList.concat(handledList).forEach(function (j) {
      if (!seen[j.key]) put(base({ key: j.key, rec: j.rec, name: j.name, region: (j.rec && j.rec.region) || '' }, 'judge', '', null, false), 'pre', '', false, null);
    });
    return P.tableOrder(rows);
  };
  function cmp(a, b) { return a < b ? -1 : (a > b ? 1 : 0); }
  function isDone(r) { return r.stage === 'done' && !r.check; }   // '공고 종료' 묶음. 확인 필요 줄은 칩이 공고 종료여도 위에 남는다
  function rank(r) { return r.check ? 0 : (r.lapsed || r.delayed ? 2 : 1); }
  function tie(a, b) { return cmp(a.nsort, b.nsort) || ((a.nest ? 1 : 0) - (b.nest ? 1 : 0)) || cmp(a.ndate, b.ndate) || nameCmp(a, b); }
  // 표 기본 순서: 공고 확인 필요 → 공고(예정)일 순 → 추정일 지남·지연(협약 종료일 가까운 순) → 공고 종료(최근 공고 먼저, 날짜 없음 끝).
  P.tableOrder = function (rows) {
    return rows.slice().sort(function (a, b) {
      if (isDone(a) !== isDone(b)) return isDone(a) ? 1 : -1;
      if (isDone(a)) return cmp(b.ndate, a.ndate) || nameCmp(a, b);
      if (rank(a) !== rank(b)) return rank(a) - rank(b);
      return rank(a) === 2 ? (cmp(a.end || '9999-12-31', b.end || '9999-12-31') || nameCmp(a, b)) : tie(a, b);
    });
  };
  // 30일 패널 순서(태그 줄은 뒤).
  P.sortRows = function (rows, dateKey) {
    const k = dateKey || 'sortDate';
    return rows.slice().sort(function (a, b) {
      return ((a.tag ? 1 : 0) - (b.tag ? 1 : 0)) || (a[k] < b[k] ? -1 : (a[k] > b[k] ? 1 : 0)) || ((a.est ? 1 : 0) - (b.est ? 1 : 0)) || nameCmp(a, b);
    });
  };
  // 열 머리 정렬(11-19 저녁, 사용자 요청). 기본(S.sort 없음) = P.tableOrder. 공고 종료 묶음은 어떤 정렬에서도 아래.
  // 두 상태 토글(오름 ↔ 내림), 기본으로 돌아가는 길은 [기본 순서로] 단추. 값이 없는 줄은 방향과 무관하게 묶음 안 맨 아래.
  // 같은 값이면 공고(예정)일 → 확정 먼저 → 이름(방향은 주 열에만). ROW_MAX로 자르기 전에 부른다(호출 쪽 paintAll).
  P.SORT_KEYS = ['stage', 'date', 'days', 'end', 'bank'];
  P.SORT_LABEL = { stage: '단계', date: '공고(예정)일', days: '공고까지', end: '협약 종료일', bank: '현 금고 은행' };
  const STAGE_RANK = { open: 0, pre: 1, done: 2 };
  function sortVal(r, key) {
    if (key === 'stage') return Object.prototype.hasOwnProperty.call(STAGE_RANK, r.stage) ? STAGE_RANK[r.stage] : null;
    if (key === 'date') return r.ndate ? r.nsort : null;
    if (key === 'days') return typeof r.ndays === 'number' ? r.ndays : null;
    if (key === 'end') return r.end ? r.end : null;
    if (key === 'bank') return r.bank ? r.bank : null;
    return null;
  }
  P.sortBy = function (rows, sort) {
    if (!sort || P.SORT_KEYS.indexOf(sort.key) < 0) return rows;
    const k = sort.key, sign = sort.dir === 'desc' ? -1 : 1;
    return rows.slice().sort(function (a, b) {
      if (isDone(a) !== isDone(b)) return isDone(a) ? 1 : -1;
      const x = sortVal(a, k), y = sortVal(b, k);
      if ((x === null) !== (y === null)) return x === null ? 1 : -1;
      if (x !== null && x !== y) return (x < y ? -1 : 1) * sign;
      return tie(a, b);
    });
  };
  P.nextSort = function (cur, key) {
    return cur && cur.key === key ? { key: key, dir: cur.dir === 'asc' ? 'desc' : 'asc' } : { key: key, dir: 'asc' };
  };
  P.sortText = function (sort) {
    return sort && P.SORT_LABEL[sort.key] ? P.SORT_LABEL[sort.key] + ' ' + (sort.dir === 'desc' ? '내림차순' : '오름차순') : '기본 순서';
  };
  P.headNote = function (sort) { return sort && P.SORT_LABEL[sort.key] ? P.sortText(sort) : ''; };   // 정렬 순서 설명은 [읽는 법] 팝업. 사용자가 정렬했을 때만 상태 낱말
  // 오른쪽 일정 패널: 앞으로 SCHEDULE_DAYS일 안의 접수 마감·공고 예정(추정은 표지). 실제 날짜 순(추정도 자기 날짜), 태그 붙은 줄은 뒤.
  P.scheduleRows = function (rows) {
    return P.sortRows(rows.filter(function (r) {
      return (r.kind === 'notice' || r.kind === 'plan' || r.kind === 'est') && typeof r.days === 'number' && r.days >= 0 && r.days <= P.CFG.SCHEDULE_DAYS;
    }), 'date');
  };

  function inMode(r, m) {
    return m === 'all' || (m === 'month' && r.inMonth) || (m === 'kb' && r.group === 'kb') || (m === 'other' && r.group === 'other');
  }
  // f = { mode: 'all'|'month'|'kb'|'other', org: 'all'|기관 유형 }. 띠 거르기(한 번에 하나)와 유형 탭을 함께 쓴다.
  P.filterRows = function (rows, f) {
    f = f || {};
    return rows.filter(function (r) { return inMode(r, f.mode || 'all') && (!f.org || f.org === 'all' || r.org === f.org); });
  };
  // 탭 건수는 지금 띠 거르기를 반영한다(버튼 건수는 거르기 줄에서 쓰지 않는다).
  P.counts = function (rows, f) {
    f = f || {};
    const mode = f.mode || 'all', out = { org: { all: 0 } };
    rows.forEach(function (r) { if (!inMode(r, mode)) return; out.org.all += 1; if (r.org) out.org[r.org] = (out.org[r.org] || 0) + 1; });
    return out;
  };
  // 규격 접근성 문구: 거르기를 켜면 '{이름} N곳으로 걸렀습니다', 풀면 '거르기를 풀었습니다. N곳', 유형 탭은 '{유형} N곳을 보여 줍니다.'
  P.liveText = function (f, n, month, total) {
    if (f.kind === 'sort') return f.sort ? P.sortText(f.sort) + '으로 정렬했습니다. ' + n + '곳' : '기본 순서로 돌아갔습니다. ' + n + '곳';
    if (f.kind === 'org') return (f.org === 'all' ? '전체 유형' : f.org) + ' ' + n + '곳을 보여 줍니다.';
    return f.mode === 'all' ? '거르기를 풀었습니다. ' + total + '곳' : P.MODE_LABEL(f.mode, month) + ' ' + n + '곳으로 걸렀습니다';
  };

  // ── 순수: 띠 ───────────────────────────────────────────────────────
  // 숫자·날짜는 보조 줄에서 mono 강조(<b>). 문구는 모두 상수·은행 이름이라 분할 뒤 각각 esc.
  function emph(s) {
    return String(s).split(/(\d{4}-\d{2}-\d{2}|D-\d+|\d+)/).map(function (t, i) { return i % 2 ? '<b>' + esc(t) + '</b>' : esc(t); }).join('');
  }
  // a = { today, model, buckets, bankSt, appr(approvalKpi 결과), mode }
  // → [{ id, label, kind:'n'|'dash'|'busy', n, unit, hot, sub, title, pressed }]. 0곳 = 확인했고 없음, — = 확인 못 함(규격).
  P.bandModel = function (a) {
    const T = P.T, SB = T.sub, d = P.deadlineKpi(a.model, a.today), b = a.buckets, m = d.month, bankSt = a.bankSt || 'offline';
    const dash0 = function (id, label, sub) { return { id: id, label: label, kind: 'dash', n: 0, unit: '', hot: false, sub: sub, title: sub, pressed: null }; };
    const busy0 = function (id, label) { return { id: id, label: label, kind: 'busy', n: 0, unit: '', hot: false, sub: SB.busy, title: SB.busy, pressed: null }; };
    const num = function (id, label, n, unit, sub, title, pressed, hot) { return { id: id, label: label, kind: 'n', n: n, unit: unit, hot: !!hot, sub: sub, title: title || sub, pressed: pressed }; };
    // ① 이번 달 확정 접수 마감(전 기관, dash.model — 현황판과 같은 계산)
    let dl;
    if (d.n === 0) dl = SB.dlNone(m);
    else {
      const base = d.estN ? SB.dlEst(d.estN) : SB.dlOnly;
      dl = d.n7 > 0 ? SB.dlNear(d.nearest) + ' · ' + base : base;
    }
    const k1 = num('deadline', T.kpiDeadline(m), d.n, '곳', dl, dl, a.mode === 'month', d.n7 > 0);
    // ②④ 금고 약정 묶음 — 자료를 못 받았거나 하나도 없으면 —
    const noInfo = Object.keys(b.byKey).length === 0;
    function gate(id, label) {
      if (bankSt === 'loading' || bankSt === 'idle') return busy0(id, label);
      if (bankSt === 'error') return dash0(id, label, SB.failed);
      if (bankSt === 'denied') return dash0(id, label, SB.deniedInst);
      if (noInfo) return dash0(id, label, SB.noBank);
      return null;
    }
    const decided = function (items) { const x = P.decidedNote(items); return x ? ' · ' + x : ''; };
    let k2 = gate('kb', T.kpiKb);
    if (!k2) {
      const s2 = b.kb.length ? SB.kbFirst(b.kb[0].end) : SB.kbNone;
      k2 = num('kb', T.kpiKb, b.kb.length, '곳', s2, s2 + decided(b.kb), a.mode === 'kb', false);
    }
    let k4 = gate('other', T.kpiOther);
    if (!k4) {
      const cnt = {}, order = [];
      b.other.forEach(function (it) { const nm = String(it.bank || '').split('·')[0]; if (!nm) return; if (!cnt[nm]) { cnt[nm] = 0; order.push(nm); } cnt[nm] += 1; });
      order.sort(function (x, y) { return (cnt[y] - cnt[x]) || (x < y ? -1 : (x > y ? 1 : 0)); });
      const s4 = !b.other.length ? SB.otherNone : (order.length ? SB.otherTop(order[0], cnt[order[0]]) : SB.kbFirst(b.other[0].end));
      k4 = num('other', T.kpiOther, b.other.length, '곳', s4, T.otherTitle + decided(b.other), a.mode === 'other', false);
    }
    // ③ 내 결재
    const ap = a.appr || { status: 'loading' };
    let k3;
    if (ap.status === 'loading') k3 = busy0('appr', T.kpiAppr);
    else if (ap.status !== 'ok') k3 = dash0('appr', T.kpiAppr, ap.status === 'denied' ? SB.deniedAppr : (ap.status === 'offline' ? SB.offline : SB.failed));
    else {
      const s3 = ap.n === 0 ? (ap.mode === 'mine' ? SB.apprMineNone : SB.apprDecideNone) : (ap.mode === 'mine' ? SB.apprMine : SB.apprDecide);
      k3 = num('appr', T.kpiAppr, ap.n, '건', s3 + (ap.partial ? SB.partial : ''), null, null, false);
    }
    return [k1, k2, k3, k4];
  };
  P.bandHtml = function (specs) {
    return '<h3 id="pt-band-h" class="sr-only">요약, 칸을 누르면 아래 표를 거릅니다</h3>' + specs.map(function (k, i) {
      const pr = typeof k.pressed === 'boolean' ? ' aria-pressed="' + k.pressed + '" aria-controls="pt-list"' : '';
      const busy = k.kind === 'busy' ? ' aria-busy="true"' : '';
      const isBusy = k.kind === 'busy';
      const v = k.kind === 'n' ? '<span class="v' + (k.hot ? ' hot' : '') + '">' + k.n + '<span>' + esc(k.unit) + '</span></span>'
        : (isBusy ? skel.bandV() : '<span class="v">—</span>');
      return '<button type="button" class="pt-k" id="pt-k' + (i + 1) + '" data-pt-k="' + esc(k.id) + '"' + pr + busy + (isBusy ? '' : ' title="' + esc(k.title) + '"') + '>' +
        '<span class="l">' + esc(k.label) + '</span>' + v + (isBusy ? skel.bandS(i) : '<span class="s">' + emph(k.sub) + '</span>') + '</button>';
    }).join('');
  };

  // ── 순수: 표·탭·패널 HTML ──────────────────────────────────────────
  function chip(kind) { const c = P.STAGE[kind]; return '<span class="pt-chip' + (c[1] ? ' ' + c[1] : '') + '">' + esc(c[0]) + '</span>'; }
  function tagChip(r) {
    if (!r.tag) return '';
    const ok = r.tag === 'kept' || r.tag === 'won' ? CHK : '';   // 체크 글리프는 '확정'(재유치·신규)에만 — 삼각(임박)·시계(경과)와 뜻이 겹치지 않음
    return '<span class="pt-chip tag ' + esc(r.tag) + '"' + (r.nextBank ? ' title="' + esc('다음 금고 은행: ' + r.nextBank) + '"' : '') + '>' + ok + esc(P.TAG_TEXT[r.tag]) +
      (r.nextBank ? '<span class="sr-only">, 다음 금고 은행 ' + esc(r.nextBank) + '</span>' : '') + '</span>';
  }
  const CHK = '<svg class="gph" viewBox="0 0 10 10" aria-hidden="true" focusable="false"><path d="M1.5 5.3l2.4 2.4L8.6 2.6" fill="none" stroke="currentColor" stroke-width="1.6"/></svg>';
  const GPH = '<svg class="gph" viewBox="0 0 10 10" aria-hidden="true" focusable="false"><path d="M5 1l4.5 8h-9z" fill="currentColor"/></svg>';
  function stamp(raw) {   // 지난 날짜 = 잉크 도장(.ov-stamp). 숫자가 아니면 그리지 않는다
    const days = raw === null || raw === '' || raw === undefined ? NaN : Number(raw);
    if (!isFinite(days)) return '';
    return '<span class="ov-stamp"><span aria-hidden="true">D+' + days + '</span><span class="sr-only">' + days + '일 지남</span></span>';
  }
  function ddHtml(prefix, n) {
    const hot = n >= 0 && n <= P.CFG.ROW_HOT_DAYS;
    return '<span class="pt-dd' + (hot ? ' hot' : '') + '">' + esc(prefix + dText(n)) + (hot ? GPH : '') + '</span>';
  }
  const NA = function () { return '<span aria-hidden="true">—</span><span class="sr-only">' + esc(P.T.na) + '</span>'; };
  // '공고까지' 칸
  function untilCell(r) {
    if (isDone(r)) return '<td class="mut">' + NA() + '</td>';
    if (r.delayed) return '<td class="mut pt-next">' + esc(P.T.delayed) + '</td>';
    const known = typeof r.ndays === 'number';
    if (r.stage === 'open') return known ? '<td title="' + esc('접수 마감 ' + r.date) + '">' + ddHtml('마감 ', r.ndays) + '</td>' : '<td class="mut">' + esc(P.T.noDeadline) + '</td>';
    if (r.check) return '<td><span class="pt-late"><b>' + esc(P.T.checkNeeded) + '</b>' + stamp(-r.ndays) + '</span></td>';
    if (r.lapsed) return '<td class="mut">' + esc(P.T.lapsed) + '</td>';
    if (!known) return '<td class="mut">—</td>';
    return r.nest ? '<td class="mut"><span class="pt-dd-est">약 ' + esc(dText(r.ndays)) + '</span></td>' : '<td>' + ddHtml('', r.ndays) + '</td>';
  }
  P.rowHtml = function (r) {
    const ph = P.PHASE[r.stage];
    const date = r.ndate ? esc(r.nest ? r.ndate.slice(0, 7) + ' 추정' : r.ndate) : '<span class="mut">' + NA() + '</span>';
    const end = r.end ? '<td class="dt"' + (typeof r.endDays === 'number' && r.endDays < 0 ? ' title="협약 종료일 지남"' : '') + '>' + esc(r.end) + '</td>' : '<td class="mut">—</td>';
    const bank = r.bank ? '<td class="pt-bank' + (isKb(r.bank) ? ' k' : ' mut') + '" title="' + esc(r.bank) + '">' + esc(r.bank) + '</td>' : '<td class="pt-bank mut" title="미등록">미등록</td>';
    return '<tr class="pt-r' + (isDone(r) ? ' done' : '') + '"><th scope="row"><span class="pt-cell"><button type="button" class="pt-nm" data-pt-open="' + esc(r.key) + '"><span class="rg">' + esc(dash.regionName(r.region)) + '</span>' + esc(r.name) + '</button>' + tagChip(r) + '</span></th>' +
      '<td><span class="pt-chip' + (ph[1] ? ' ' + ph[1] : '') + '">' + esc(ph[0]) + '</span></td><td class="dt' + (r.nest ? ' est' : '') + '">' + date + '</td>' + untilCell(r) + end + bank + '</tr>';
  };
  // 열 머리: 정렬하는 열(단계·공고(예정)일·공고까지·협약 종료일·현 금고 은행)은 <th> 안 버튼(.hb-sort 모양, 현황판 kbboard thHtml과 같은 마크업), 정렬된 열에만 aria-sort. 기관 열은 글자만.
  const SORT_ICON = {
    asc: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 5L4 2.5 6.5 5"/></svg>',
    desc: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 3L4 5.5 6.5 3"/></svg>',
    none: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 3L4 1 6.5 3M1.5 5L4 7 6.5 5"/></svg>' };
  function sortTh(key, sort) {
    const on = !!sort && sort.key === key, dir = sort && sort.dir === 'desc' ? 'desc' : 'asc';
    return '<th scope="col"' + (on ? ' aria-sort="' + (dir === 'desc' ? 'descending' : 'ascending') + '"' : '') + '><button type="button" class="hb-sort" data-pt-sort="' + key + '">' +
      esc(P.SORT_LABEL[key]) + SORT_ICON[on ? dir : 'none'] + '</button></th>';
  }
  P.SK_COLS = [{ th: true, kind: 'line', w: 0.62 }, { kind: 'chip', w: 56 }, { kind: 'line', w: '56px' }, { kind: 'line', w: '40px' }, { kind: 'line', w: '56px' }, { kind: 'line', w: 0.6 }];
  // o = { caption, mode, org, month, total, sort:{key,dir}, loading }
  P.tableHtml = function (rows, o) {
    o = o || {};
    const shown = rows.slice(0, P.CFG.ROW_MAX), T = P.T;
    let h = '<table class="pt-tt"><caption class="sr-only">' + esc(o.caption || '') + '</caption>' +
      '<colgroup><col class="c-nm"><col class="c-stg"><col class="c-dt"><col class="c-dd"><col class="c-end"><col class="c-bank"></colgroup>' +
      '<thead><tr><th scope="col">기관</th>' + P.SORT_KEYS.map(function (k) { return sortTh(k, o.sort); }).join('') + '</tr></thead><tbody>';
    if (o.loading) {   // 서버 모드 기관 목록이 아직 도착 전 — 0건 문구 대신 스켈레톤(열: 기관·단계·공고일·공고까지·협약 종료일·현 금고 은행)
      return h.replace('<tbody>', '') + skel.rowsHtml(P.SK_COLS, 8) + '</table>';
    }
    if (shown.length) {
      const doneN = rows.filter(isDone).length;
      let split = false;
      shown.forEach(function (r) {
        if (!split && isDone(r)) { split = true; h += '</tbody><tbody><tr class="grp"><th colspan="6" scope="rowgroup">' + esc(T.doneHead(doneN)) + '</th></tr>'; }
        h += P.rowHtml(r);
      });
    } else {
      const filtered = o.mode && o.mode !== 'all';
      const head = filtered ? T.emptyMode(o.mode, o.month) : (o.org && o.org !== 'all' && o.total ? T.emptyOrg : T.emptyAll);
      h += tblEmpty.rowHtml(6, { text: head, actionHtml: filtered ? '<button type="button" data-pt-unfilter="1">' + esc(T.unfilter) + '</button>' : '' });
    }
    h += '</tbody></table>';
    return h;
  };
  // 표 아래 하단 띠(.pt-tf, 시안 A) — 잘림 숫자 + [목표/관심 기관 설정 열기]. 둘 다 없으면 빈 문자열(띠가 접힌다: .pt-tf:empty)
  P.footHtml = function (shownN, btnHtml) {
    const cap = shownN > P.CFG.ROW_MAX ? '<span>' + esc(P.T.capHead) + '<b>' + P.CFG.ROW_MAX + '</b>' + esc(P.T.capTail) + '</span>' : '';
    return cap + (btnHtml || '');
  };
  P.tabsHtml = function (types, counts, org) {
    const list = [{ id: 'all', n: counts.org.all }].concat(types.map(function (t) { return { id: t, n: counts.org[t] || 0 }; }));
    return list.map(function (t, i) {
      const on = t.id === org;
      return '<button type="button" role="tab" class="pt-tab" id="pt-tab-' + i + '" data-pt-t="' + esc(t.id) + '" aria-selected="' + on + '" aria-controls="pt-sc" tabindex="' + (on ? 0 : -1) + '">' +
        esc(t.id === 'all' ? '전체' : t.id) + ' <b>' + t.n + '</b></button>';
    }).join('');
  };
  P.tabIndex = function (types, org) { return org === 'all' ? 0 : Math.max(0, types.indexOf(org) + 1); };
  // 띠 칸을 눌렀을 때만 보이는 거르기 줄(규격 .pt-filter)
  P.filterHtml = function (mode, n, month) {
    return '거르기: <b>' + esc(P.MODE_LABEL(mode, month)) + ' ' + n + '곳</b><button type="button" data-pt-unfilter="1">' + esc(P.T.unfilter) + '</button>';
  };
  const WD = ['일', '월', '화', '수', '목', '금', '토'];
  // 날짜 머리 = 장부 모양(왼쪽 날짜, 오른쪽 끝 D-n). days = 그 날짜까지 남은 날(오늘 0).
  function dayHead(date, today, days) {
    const d = new Date(date + 'T00:00:00'), md = date.slice(5) + ' (' + WD[d.getDay()] + ')';
    return '<div class="pt-day"><span>' + (date === logic.localDateStr(today) ? '오늘 ' : '') + esc(md) + '</span><span class="dd">' + esc(dText(days)) + '</span></div>';
  }
  P.schedHtml = function (rows, today) {
    if (!rows.length) return '<p class="pt-none">' + esc(P.T.schedEmpty(P.CFG.SCHEDULE_DAYS)) + '</p>';
    let last = '', h = '';
    rows.forEach(function (r) {
      if (r.date !== last) { h += dayHead(r.date, today, r.days); last = r.date; }
      h += '<button type="button" class="pt-row" data-pt-open="' + esc(r.key) + '">' + (r.kind === 'notice' ? '<span class="pt-chip on">접수 마감</span>' : chip(r.kind)) + '<span class="t">' + esc(r.name) + '</span>' + tagChip(r) + '</button>';
    });
    return h;
  };
  // m = { appr:{mode,n,status,partial,items}, judge:{status,items}, assign:{status,items} }
  function grp(title, n, st, body, failNote, deniedNote) {
    const inner = st === 'ok' ? (body || '<p class="pt-none">' + esc(P.T.none) + '</p>')
      : st === 'loading' ? skel.listHtml(2, { itemTag: 'div', itemCls: 'pt-row' }, function (i) { return '<span class="t">' + skel.line(0.7, i) + '</span>'; })
      : '<p class="pt-none">' + esc(st === 'denied' ? (deniedNote || P.T.sub.deniedInst) : failNote) + '</p>';
    return '<details class="pt-grp" open><summary>' + esc(title) + '<span class="n">' + (st === 'ok' ? n : '—') + '</span></summary>' + inner + '</details>';
  }
  P.waitTotal = function (m) {
    return ['appr', 'due', 'judge', 'assign'].reduce(function (s, k) { return s + (m[k] && m[k].status === 'ok' ? (k === 'appr' ? m[k].n : m[k].items.length) : 0); }, 0);
  };
  // 머리 합계 글: 예상 공고일 목록이 잘렸으면 묶음 머리('50+')와 맞춰 '+'를 붙인다
  P.waitTotalText = function (m) { return String(P.waitTotal(m)) + (m.due && m.due.status === 'ok' && m.due.truncated ? '+' : ''); };
  // 서버 /me/notice-due 응답 → 줄. recs = 기관 목록(institutionId 대조·instKey), 목록에 없으면 key ''
  P.dueRec = function (list, id) { return (list || []).filter(function (r) { return r && r.institutionId != null && String(r.institutionId) === String(id); })[0] || null; };
  P.dueRows = function (items, recs) {
    return (items || []).map(function (x) {
      const rec = P.dueRec(recs, x.institution_id);
      const row = { key: rec ? logic.instKey(rec) : '', name: String(x.institution_name || ''), days: x.days_over, basis: x.date_basis, date: x.expected_date };
      if (x.estimate && typeof x.estimate === 'object') row.estf = x.estimate;   // 12-18 서버 근거(방식·관찰·기관 수·범위). 없으면 일반 설명
      if (x.date_estimated === true) row.ai = true;   // 서버 공통 추정 날짜(206 estimate, 이전171 cycle). true일 때만 키를 둔다
      if (x.case_count != null && isFinite(Number(x.case_count))) row.count = Number(x.case_count);   // 같은 기관을 합쳐 보낼 때(표시는 아직 안 함)
      return row;
    });
  };
  P.waitHtml = function (m) {
    const T = P.T, ap = m.appr || { status: 'loading', items: [] }, jd = m.judge || { status: 'loading', items: [] }, asg = m.assign || { status: 'loading', items: [] };
    const apGo = ap.mode === 'mine' ? 'appr-mine' : 'appr-inbox';
    const apRows = (ap.items || []).map(function (x) { return '<button type="button" class="pt-row" data-pt-go="' + apGo + '"><span class="t">' + esc(x.title) + '</span><span class="m">' + esc(x.meta) + '</span></button>'; }).join('');
    const jdRows = jd.items.map(function (x) { return '<button type="button" class="pt-row" data-pt-open="' + esc(x.key) + '"><span class="t">' + esc(x.name) + '</span>' + stamp(x.days) + '</button>'; }).join('');
    const asRows = asg.items.map(function (x) { return '<button type="button" class="pt-row" data-pt-go="assign"><span class="t">' + esc(x.title) + '</span></button>'; }).join('');
    const du = m.due || null;   // 영업 계열만 있다(없으면 묶음을 만들지 않는다)
    const duRows = du ? (du.items || []).map(function (x, i) {
      const estimate = x.basis === 'estimate';
      const est = estimate || x.basis === 'cycle' || x.basis === 'institution', ai = estimate || (!!x.ai && x.basis === 'cycle');
      const rec = x.basis === 'record';   // 12-16 담당이 공고 상태 기록에 적은 날(추정이 아니라 확인한 날)
      const chipTitle = estimate ? '첫 공고 추정일(' + (x.date || '') + ') · ' + (x.estf ? logic.noticeEstimateTip(x.estf) : T.dueEstBasis) + ' · 이후에도 이 날짜로 경과를 유지합니다.' : est ? (ai ? T.dueAiTitle : T.dueEstTitle[x.basis])(x.date == null ? '' : x.date) : rec ? T.dueRecTitle(x.date == null ? '' : x.date) : '';
      return '<button type="button" class="pt-row" data-pt-open="' + esc(x.key || '') + '" data-pt-name="' + esc(x.name) + '" data-pt-di="' + i + '"><span class="t">' + esc(x.name) + '</span><span class="sr-only">' + esc(T.dueSr) + '</span>' +
        (est ? '<span class="pt-chip est' + (ai ? ' ai' : '') + '" title="' + esc(chipTitle) + '">' + esc(estimate ? 'AI 추정' : ai ? T.dueAi : T.dueEst) + '<span class="sr-only">, ' + esc(chipTitle) + '</span></span>'
          : rec ? '<span class="pt-chip" title="' + esc(chipTitle) + '">' + esc(T.dueRec) + '<span class="sr-only">, ' + esc(chipTitle) + '</span></span>' : '') + stamp(x.days) + '</button>';
    }).join('') + (du.truncated ? '<p class="pt-none">' + esc(T.dueCap) + '</p>' : '') : '';
    const empty = ap.status === 'ok' && jd.status === 'ok' && asg.status === 'ok' && !ap.n && !jd.items.length && !asg.items.length && (!du || (du.status === 'ok' && !du.items.length));
    return (empty ? '<p class="pt-none">' + esc(T.waitAllEmpty) + '</p>' : '') +
      grp(ap.mode === 'mine' ? T.grp.mine : T.grp.appr, ap.n, ap.status, apRows, T.sub.failed, T.sub.deniedAppr) +
      (du ? grp(T.grp.due, du.truncated ? T.dueCapN : du.items.length, du.status, duRows, T.sub.failed, T.sub.deniedDue) : '') +
      (jd.hidden ? '' : grp(T.grp.judge, jd.items.length, jd.status, jdRows, T.sub.failed, T.sub.deniedInst)) +
      grp(T.grp.assign, asg.items.length, asg.status, asRows, T.sub.failed, T.sub.deniedAssign);
  };
  // ── 오늘 할 일 패널(NEXT 186) — 서버 GET /me/today-tasks 응답을 그대로 그린다(정렬·건수 판정은 서버, 화면은 다시 정렬하지 않는다) ──
  const CLOCK = '<svg class="gph" viewBox="0 0 10 10" aria-hidden="true" focusable="false"><circle cx="5" cy="5" r="3.8" fill="none" stroke="currentColor" stroke-width="1.3"/><path d="M5 3v2.2l1.5 1" fill="none" stroke="currentColor" stroke-width="1.3"/></svg>';
  const STAR = '<svg viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="M6 .9l1.5 3.3 3.6.4-2.7 2.4.8 3.6L6 8.7 2.8 10.6l.8-3.6L.9 4.6l3.6-.4z"/></svg>';
  const CHEV = function (open) { return '<svg viewBox="0 0 10 10" aria-hidden="true" focusable="false"><path d="' + (open ? 'M2 6.5l3-3 3 3' : 'M2 3.5l3 3 3-3') + '"/></svg>'; };
  function nz(x, d) { const n = Number(x); return x === null || x === undefined || x === '' || !isFinite(n) ? d : n; }
  function isWork(d) { return !!d && (d.view_cd === 'DESIGNER' || d.view_cd === 'IT'); }
  // D-n 칸 한 곳이 네 상태(지남 / 3일 안 / 그 뒤 / 미정)를 모양으로 가른다. 색만으로 알리지 않는다(시계·▲·점선 + sr-only)
  P.todayDday = function (days, tbd) {
    const T = P.T.today;
    if (days === null || days === undefined || days === '' || !isFinite(Number(days))) {
      return '<span class="pt-dday is-none">' + esc(T.undated) + '<span class="sr-only">' + esc(tbd === true ? T.sr.tbd : T.sr.none) + '</span></span>';
    }
    const n = Number(days);
    if (n < 0) return '<span class="pt-dday is-over">' + CLOCK + 'D+' + (-n) + '<span class="sr-only">' + esc(T.sr.over(-n)) + '</span></span>';
    if (n === 0) return '<span class="pt-dday is-hot">' + GPH + 'D-day<span class="sr-only">' + esc(T.sr.today) + '</span></span>';
    const hot = n <= P.TODAY_HOT_DAYS;
    return '<span class="pt-dday' + (hot ? ' is-hot' : '') + '">' + (hot ? GPH : '') + 'D-' + n + '<span class="sr-only">' + esc(T.sr.left(n)) + '</span></span>';
  };
  P.todayDate = function (date, year) {
    const s = String(date == null ? '' : date);
    if (!/^\d{4}-\d{2}-\d{2}/.test(s)) return '';
    return (year == null || String(year) === s.slice(0, 4)) ? s.slice(5, 10) : s.slice(2, 10);
  };
  P.todayStepName = function (cd) { return P.T.today.stepName[cd] || ''; };
  P.todayBasis = function (it) {
    const T = P.T.today;
    // 제출 줄: 'X 기준' 꼴이 아니라 이름 그대로('제안서 작성기한' / '제안 공고마감일'). 제안서 단계 자기 날짜(OWN+PROPOSAL)도 같은 이름
    // 날짜 출처(date_source)와 관계없이 날짜 이름만 쓴다 — '… 날짜 기준'이 붙지 않게
    if (it.date_ms === 'PROPOSAL' || it.date_ms === 'PROPOSAL_SUBMIT') return T.msName[it.date_ms];
    if (it.date_source === 'MILESTONE' && T.msName[it.date_ms]) return T.msBasis(T.msName[it.date_ms]);
    return '';
  };
  // 줄의 한 문장. lead=true 이면 상태형(팀장), 아니면 명령형(팀원). 모르는 코드는 단계 이름만.
  P.todaySay = function (it, lead) {
    const T = P.T.today, k = lead ? 1 : 0, sc = it.step_cd, tbd = it.date_tbd === true;
    if (it.next_cd === 'CALL_INSTITUTION') return T.call[k];
    if (it.next_cd === 'SET_EVENT_DATE') return (T.evName[sc] || P.todayStepName(sc)) + (tbd ? T.evTbd[k] : T.evSet[k]);
    if (it.next_cd === 'SET_BOARD_DATE') return (tbd ? T.boardTbd : T.boardSet)[k];
    if (it.next_cd === 'REQUEST_SUBMIT_CONFIRM') return T.requestSubmit[k];
    if (it.next_cd === 'SET_TARGET_DATE') return T.target[k];
    if (it.next_cd === 'SET_PROPOSAL_PLAN') return T.plan[k];
    if (it.next_cd === 'DO_STEP' && T.doStep[sc]) return T.doStep[sc][k];
    return P.todayStepName(sc);
  };
  // 별 단추 — 줄 단추(.pt-trow)의 형제(단추 안 단추 금지). 눌림은 aria-pressed, 이름은 '{기관} 위로 고정'/'{기관} 고정 풀기'
  P.todayPinHtml = function (it, name) {
    const T = P.T.today, on = it.pinned === true, label = on ? T.pinOff(name) : T.pinOn(name);
    return '<button type="button" class="pt-pin" data-pt-pin="' + esc(it.bid_case_id) + '" aria-pressed="' + on + '" aria-label="' + esc(label) + '" title="' + esc(label) + '">' + STAR + '</button>';
  };
  // 줄 하나. o = { lead, work, i(--i), year, pin(별 열), blink(급한 줄 깜빡임) }
  P.todayRowHtml = function (it, o) {
    o = o || {};
    const T = P.T.today, year = o.year, name = String(it.institution_name == null ? '' : it.institution_name);
    const dt = P.todayDate(it.date, year);
    const dtHtml = dt ? '<span class="dt">' + esc(dt) + (!o.work && it.date_estimated === true ? '<span class="est">' + esc(T.est) + '</span>' : '') + '</span>' : '';
    const when = '<span class="when">' + P.todayDday(it.days, it.date_tbd) + dtHtml + '</span>';
    const org = '<span class="org" title="' + esc(name) + '">' + esc(name) + '</span>';
    const style = ' style="--i:' + nz(o.i, 0) + '"';
    // 별 열: 별 기능이 켜진 응답(o.pin)이면 모든 줄이 같은 열을 가진다(건 번호·pinned 가 없는 줄은 자리만 비움). 꺼진 응답은 옛 마크업 그대로
    const hasBid = it.bid_case_id !== null && it.bid_case_id !== undefined && it.bid_case_id !== '' && typeof it.pinned === 'boolean';
    const cls = [o.pin ? 'has-pin' : '', o.pin && it.pinned === true ? 'is-pinned' : '', o.blink && P.todayIsHot(it) ? 'is-blink' : ''].filter(Boolean).join(' ');
    const head = '<li' + (cls ? ' class="' + cls + '"' : '') + style + '>' + (o.pin ? (hasBid ? P.todayPinHtml(it, name) : '<span class="pt-pin-gap" aria-hidden="true"></span>') : '');
    if (o.work) {
      // 줄 문구 = 날짜 이름표(msName): 제안서 작성기한 · 제안 공고마감일 · 제안발표
      const say = it.date_ms === 'PT' || it.date_ms === 'PROPOSAL' || it.date_ms === 'PROPOSAL_SUBMIT' ? T.msName[it.date_ms] : '';
      return head + '<button type="button" class="pt-trow" data-pt-go="tasks">' + when + '<span class="body"><span class="l1">' + org + '<span class="stp">' + esc(it.state_name || '') + '</span></span>' +
        (say ? '<span class="l2"><span class="say">' + esc(say) + '</span></span>' : '') + '</span></button></li>';   // say 가 비면 빈 둘째 줄을 그리지 않는다
    }
    const names = Array.isArray(it.assignee_names) ? it.assignee_names.filter(Boolean) : [];
    const nm = o.lead && names.length ? '<span class="nm">' + esc(names.length > 1 ? names[0] + ' 외 ' + (names.length - 1) : names[0]) + '</span>' : '';
    const ready = nz(it.docs_ready, null), req = nz(it.docs_required, null);
    const frac = it.step_cd === 'PREP_WRITE' && req !== null && req > 0 && ready !== null ? '<span class="frac">' + esc(T.frac(ready, req)) + '</span>' : '';
    const basis = P.todayBasis(it);
    return head + '<button type="button" class="pt-trow" data-pt-case="' + esc(it.bid_case_id == null ? '' : it.bid_case_id) + '">' + when +
      '<span class="body"><span class="l1">' + org + '<span class="stp">' + esc(P.todayStepName(it.step_cd)) + '</span></span>' +
      '<span class="l2">' + nm + '<span class="say">' + esc(P.todaySay(it, !!o.lead)) + '</span>' + frac + '</span>' +
      (basis ? '<span class="basis">' + esc(basis) + '</span>' : '') + '</span></button></li>';
  };
  // 디자이너·전산의 날짜 없는 작업은 한 줄로 묶는다(시작화면.md '진행 중 n건만')
  P.todayGroupHtml = function (n, i, pin) {
    const T = P.T.today;
    return '<li' + (pin ? ' class="has-pin"' : '') + ' style="--i:' + nz(i, 0) + '">' + (pin ? '<span class="pt-pin-gap" aria-hidden="true"></span>' : '') + '<button type="button" class="pt-trow" data-pt-go="tasks"><span class="when">' + P.todayDday(null, false) + '</span>' +
      '<span class="body"><span class="l1"><span class="org">' + esc(T.groupOrg) + '</span></span><span class="l2"><span class="say">' + esc(T.groupSay(n)) + '</span></span></span></button></li>';
  };
  // 보이는 줄·'n건 더'. chip = 고른 팀원 key('' = 전체). 서버가 준 순서 그대로 앞에서 5줄.
  // open = 그 자리 펼침. 접힘은 서버 순서 앞 MAX 줄, 펼침은 받은 줄(서버 상한 50) 전부. extra = 펼치면 더 보이는 줄 수, more = 아직 받지 못한 줄 수.
  // 화면은 다시 정렬하지 않는다(별 순서도 서버가 정해 보낸다)
  P.todayList = function (d, chip, open) {
    const items = Array.isArray(d.items) ? d.items : [], total = nz(d.total, items.length), MAX = P.TODAY_MAX;
    if (isWork(d)) {
      const dated = items.filter(function (x) { return x && x.date != null && x.date !== ''; }), und = Math.max(0, nz(d.undated_n, 0));
      const c = dated.slice(0, MAX), cg = c.length < MAX && und > 0 ? 1 : 0, og = und > 0 ? 1 : 0;
      const shown = open ? dated : c, group = (open ? og : cg) ? und : 0;
      return { work: true, open: !!open, rows: shown, group: group, more: Math.max(0, group ? total - und - shown.length : total - shown.length), extra: Math.max(0, dated.length + og - c.length - cg) };
    }
    let src = items, count = total;
    if (chip) {
      src = items.filter(function (x) { return x && Array.isArray(x.member_keys) && x.member_keys.indexOf(chip) >= 0; });
      const m = (d.members || []).filter(function (x) { return x && x.key === chip; })[0];
      count = m ? nz(m.count, src.length) : src.length;
    }
    const shown = open ? src : src.slice(0, MAX);
    // 고른 팀원의 줄이 받은 목록에 0이면 'n건 더'만 덩그러니 남기지 않는다
    return { work: false, open: !!open, rows: shown, group: 0, more: chip && !src.length ? 0 : Math.max(0, count - shown.length), extra: Math.max(0, src.length - MAX) };
  };
  // o = { year, open(펼침), blink(첫 그리기 한 번 — 급한 줄에 is-blink) }. 고정이 있을 때만 「고정 n」「할 일」 소제목 띠(서버가 고정을 맨 위로 보낸다)
  P.todayListHtml = function (d, chip, o) {
    o = o || {};
    const L = P.todayList(d, chip, !!o.open), lead = d.view_cd === 'LEAD', pin = P.todayPinOn(d), T = P.T.today, year = o.year;
    const pinned = pin ? L.rows.filter(function (x) { return x && x.pinned === true; }).length : 0;
    const band = function (txt, n) { return '<li class="pt-sub" role="presentation">' + esc(txt) + (n === undefined ? '' : ' <b>' + n + '</b>') + '</li>'; };
    let i = 2, h = '';
    L.rows.forEach(function (it, k) {
      if (pinned > 0 && k === 0) h += band(T.bandPin, pinned);
      if (pinned > 0 && k === pinned) h += band(T.bandRest);
      h += P.todayRowHtml(it, { lead: lead, work: L.work, i: i, year: year, pin: pin, blink: !!o.blink });
      i += 1;
    });
    if (pinned > 0 && pinned === L.rows.length && L.group) h += band(T.bandRest);
    if (L.group) h += P.todayGroupHtml(L.group, i, pin);
    if (L.open && L.more > 0) h += '<li class="pt-tnote">' + esc(T.beyond(L.more, L.work)) + '</li>';
    return h;
  };
  // 오늘 할 일 로딩 스켈레톤(규격 6절 ①: 4줄). 실제 줄(li > .pt-trow)의 칸 클래스를 따른다 — 날짜 칸 36px·기관 55%·한 문장 70%
  P.todaySkHtml = function (n) {
    let h = '';
    for (let i = 0; i < n; i += 1) {
      h += '<li class="sk-item" aria-hidden="true"><span class="pt-trow"><span class="when"><span class="dt">' + skel.line('36px') + '</span></span><span class="body">' +
        '<span class="l1"><span class="org">' + skel.line(0.55, i) + '</span></span><span class="l2"><span class="say">' + skel.line(0.7, i) + '</span></span></span></span></li>';
    }
    return h;
  };
  P.todayChipsOn = function (d) { return !!d && d.view_cd === 'LEAD' && !!d.team_resolved && Array.isArray(d.members) && d.members.length >= 2; };
  P.CHIP_MAX = 6;
  P.todayChipsHtml = function (d, chip, more) {
    if (!P.todayChipsOn(d)) return '';
    const T = P.T.today, ms = d.members, shown = more ? ms : ms.slice(0, P.CHIP_MAX);
    let h = '<button type="button" class="pt-mchip" data-pt-mchip="" aria-pressed="' + (!chip) + '">' + esc(T.chipAll) + ' <b>' + nz(d.total, 0) + '</b></button>';
    shown.forEach(function (m) {
      const od = nz(m.overdue_n, 0);
      h += '<button type="button" class="pt-mchip" data-pt-mchip="' + esc(m.key) + '" aria-pressed="' + (chip === m.key) + '">' + esc(m.name) + ' ' +
        (od > 0 ? CLOCK + '<span class="sr-only">' + esc(T.sr.overdueMember(od)) + '</span>' : '') + '<b>' + nz(m.count, 0) + '</b><span class="sr-only">' + esc(T.sr.unit) + '</span></button>';
    });
    if (ms.length > P.CHIP_MAX) {
      h += '<button type="button" class="pt-mchip" data-pt-more="1" aria-expanded="' + (!!more) + '" aria-controls="pt-mchips">' + esc(more ? T.chipFold : T.chipMore(ms.length - P.CHIP_MAX)) + '</button>';
    }
    return h;
  };
  // 인사 줄. name = 사용자 이름(비면 '{이름}님, ' 을 뺀다), apprN = 아래 패널과 같은 결재 건수(모르면 null)
  P.todayHelloHtml = function (d, name, apprN) {
    const T = P.T.today, work = isWork(d), lead = d.view_cd === 'LEAD', n = nz(d.total, 0), k = nz(d.overdue_n, 0), b = function (x) { return '<b>' + x + '</b>' + esc(T.unit); };
    const label = work ? T.helloWork : (lead && d.team_resolved !== false ? T.helloLead : T.helloMember);
    const who = name ? '<span class="who">' + esc(name) + '</span>님, ' : '';
    const parts = [who + esc(label) + (n > 0 ? ' ' + b(n) : esc(T.none))];
    if (k > 0) parts.push(esc(work ? T.overdueWork : T.overdueMember) + ' ' + b(k));
    if (lead && apprN !== null && apprN !== undefined && apprN > 0) parts.push(esc(T.appr) + ' ' + b(apprN));
    return parts.map(function (x) { return '<span>' + x + '</span>'; }).join('<span class="sep" aria-hidden="true">·</span>');
  };
  // L = P.todayList 결과. 5건 넘게 받았으면 '나머지 n건 펼치기'/'접어 두기'(그 자리 펼침), 오른쪽 링크는 그대로.
  // 받은 줄은 다 보이는데 서버에 더 있는 드문 경우(extra 0, more>0)만 옛 'n건 더' 문구
  P.todayFootHtml = function (L, btnHtml) {
    const T = P.T.today;
    if (!L || !(L.extra > 0 || L.more > 0)) return '';
    const tog = L.extra > 0
      ? '<button type="button" class="pt-tog" data-pt-tog="1" aria-expanded="' + (!!L.open) + '" aria-controls="pt-todo">' + CHEV(!!L.open) +
        '<span>' + (L.open ? esc(T.fold) : esc(T.unfold[0]) + '<b>' + L.extra + '</b>' + esc(T.unfold[1])) + '</span></button>'
      : '<span><b class="pt-dd">' + L.more + '</b>' + esc(T.more) + '</span>';
    return tog + (btnHtml || '');
  };
  P.todayStripHtml = function (d) {
    const n = d && d.view_cd === 'LEAD' ? nz(d.auto_approver_excluded_n, 0) : 0;
    return n >= 1 ? '<p class="pt-strip" role="status">' + esc(P.T.today.autoExcluded(n)) + '</p>' : '';
  };

  // failed = 실패한 출처 묶음 이름들('bank'|'approvals'|'assign'|'notice')
  P.errHtml = function (failed) {
    return failed.map(function (n) {
      return '<p class="db-state" role="alert">' + esc(P.T.errMsg(P.T.errSrc[n] || n)) + ' <button type="button" data-pt-retry="' + esc(n) + '">' + esc(P.T.retry) + '</button></p>';
    }).join('');
  };
  P.asofText = function (d) {
    const p2 = function (n) { return (n < 10 ? '0' : '') + n; };
    return logic.localDateStr(d) + ' (' + WD[d.getDay()] + ') ' + p2(d.getHours()) + ':' + p2(d.getMinutes());
  };
  // 오른쪽 위 '오늘 할 일' 패널 뼈대. 대상 역할이 아니면 그리지 않는다(그러면 대기 패널이 오른쪽 높이를 모두 쓴다)
  P.todayPaneHtml = function () {
    return '<section class="pt-pane todo" id="pt-todo-pane" aria-labelledby="pt-todo-h" aria-busy="true">' +
      '<div class="pt-ph"><h3 id="pt-todo-h">' + esc(P.T.today.title) + '</h3><span class="r" id="pt-tr"></span></div>' +
      '<div class="pt-flashw"><p id="pt-flash" class="pt-none" role="status"></p></div>' +
      '<p class="pt-hello" id="pt-hello"></p>' +
      '<div class="pt-mchips" id="pt-mchips" role="group" aria-label="' + esc(P.T.today.chipsLabel) + '" hidden></div>' +
      '<div class="pt-sc" id="pt-todo-sc" tabindex="0"><ol class="pt-todo" id="pt-todo" aria-labelledby="pt-todo-h"></ol></div>' +
      '<div class="pt-tf" id="pt-ttf"></div></section>';
  };
  P.skeletonHtml = function (role) {
    return '<div class="pt-top"><h2 id="pt-title">시작화면</h2><span class="meta">기준 <b id="pt-asof"></b></span></div>' +
      '<section class="pt-band" id="pt-band" aria-labelledby="pt-band-h"></section>' +
      '<div id="pt-err"></div>' + (P.todayRole(role) ? '<div id="pt-notes"></div>' : '') + '<p id="pt-live" class="sr-only" aria-live="polite"></p>' + (P.todayRole(role) ? '' : '<p id="pt-flash" class="pt-none" role="status"></p>') +
      '<div class="pt-body"><section class="pt-pane pt-list" id="pt-list" aria-labelledby="pt-list-h">' +
      '<div class="pt-ph"><span class="pt-span" aria-hidden="true">1년</span><h3 id="pt-list-h">기관별 입찰 일정</h3><span class="n" id="pt-ln"></span><span class="r" id="pt-lr">' + P.headNote(null) + '</span>' +
      '<button type="button" class="pt-reset" id="pt-sort-reset" data-pt-sortreset="1" hidden>기본 순서로</button>' + guide.helpBtn('pt-help', P.T.helpBtn) + '</div>' +
      '<div class="pt-tabs" id="pt-tabs" role="tablist" aria-label="기관 유형"></div><div class="pt-filter" id="pt-filter" hidden></div>' +
      '<div class="pt-sc" id="pt-sc" role="tabpanel" tabindex="0"></div><div class="pt-tf" id="pt-ltf"></div></section>' +
      '<div class="pt-side">' + (P.todayRole(role) ? P.todayPaneHtml() : '') +
      '<section class="pt-pane wait" aria-labelledby="pt-wait-h"><div class="pt-ph"><h3 id="pt-wait-h">결재·확인 대기</h3><span class="n" id="pt-wn"></span></div>' +
      '<div class="pt-sc" id="pt-wait" tabindex="0"></div></section></div></div>' +
      '<template id="pt-help-tpl" data-title="' + esc(P.T.helpTitle) + '"><h3>기본 정렬 순서</h3><ol>' +
      P.T.orderNote.split(' → ').map(function (s) { return '<li>' + esc(s) + '</li>'; }).join('') +
      '</ol><p>' + esc(P.T.doneLast) + '입니다.</p><h3>열</h3><p>열 머리를 누르면 그 열로 정렬합니다. [기본 순서로]를 누르면 되돌아갑니다.</p></template>';
  };

  // ── 서버 요청 ──────────────────────────────────────────────────────
  P.env = { fetch: null };   // 시험이 가짜 fetch를 꽂는다
  function getFetch() { return P.env.fetch || (typeof fetch === 'function' ? fetch : null); }
  function fetchJson(url, init) {
    const f = getFetch();
    if (!f) return Promise.resolve({ status: 'offline' });
    return (P.env.fetch ? (init ? f(url, init) : f(url)) : skel.get(url, init)).then(function (r) {   // 실제 fetch만 시간 제한(시험이 꽂은 가짜 fetch는 그대로)
      if (!r.ok) return { status: r.status === 401 || r.status === 403 ? 'denied' : 'error', code: r.status };
      return r.json().then(function (d) { return { status: 'ok', data: d }; });
    }).catch(function () { return { status: 'error', code: 0 }; });
  }
  P.fetchJson = fetchJson;
  // 별 켜기(PUT)·끄기(DELETE). 오류는 본문 detail 이 문자열일 때만 문구로 돌려준다(400·404·409 문구는 서버 고정문 — 그대로 보여 준다)
  P.pinRequest = function (method, bid) {
    const f = getFetch();
    if (!f) return Promise.resolve({ status: 'offline' });
    return f(P.PIN_URL + encodeURIComponent(bid), { method: method, headers: { 'X-Screen-Id': P.TODAY_SCREEN } }).then(function (r) {
      if (r.ok) return r.json().then(function (d) { return { status: 'ok', data: d }; }, function () { return { status: 'ok', data: null }; });
      return r.json().then(function (b) { return b; }, function () { return null; }).then(function (b) {
        return { status: r.status === 401 || r.status === 403 ? 'denied' : 'error', code: r.status, detail: b && typeof b.detail === 'string' ? b.detail : '' };
      });
    }).catch(function () { return { status: 'error', code: 0, detail: '' }; });
  };
  // 머리 띠 [결재함 n] — 시작화면 '내 결재' 띠(P.approvalKpi decide)와 같은 판정(사용자 11-23 '내가 처리할 결재만').
  P.decideCount = function (src, role) {
    const k = P.approvalKpi(src, role);
    return k.mode === 'decide' && k.status === 'ok' && !k.partial ? k.n : null;
  };
  P.loadApprSources = function (role) {
    const names = ['perms', 'inbox'].concat(P.APPROVALS_ROLES.indexOf(role) >= 0 ? ['appr'] : []);
    const src = {};
    return Promise.all(names.map(function (n) { return fetchJson(P.URLS[n]).then(function (x) { src[n] = x; }); }))
      .then(function () { return src; });
  };
  P.headApprCount = function (role) { return P.loadApprSources(role).then(function (src) { return P.decideCount(src, role); }); };

  // ── DOM(app.js가 #pt-root를 넘겨 부른다) ─────────────────────────────
  let host = null, ac = null, offNr = null;
  const S = { seq: 0, src: {}, mode: 'all', org: 'all', sort: null, v: null, recs: {}, errSig: '',   // sort: null = 기본 순서(P.tableOrder)
    today: null, chip: '', chipMore: false, tOpen: false, pinBusy: false, tSig: '', hHtml: '', nHtml: '', enterNext: false, enterDone: false, enterTimer: null, flashTimer: null, blinkTimer: null, blinkWait: false };   // 오늘 할 일(NEXT 186): 응답·고른 팀원 칩·그 자리 펼침·별 요청 중·그린 서명·진입 한 번 움직임
  function todayReset() {
    if (S.enterTimer) { clearTimeout(S.enterTimer); S.enterTimer = null; }
    if (S.flashTimer) { clearTimeout(S.flashTimer); S.flashTimer = null; }
    if (S.blinkTimer) { clearTimeout(S.blinkTimer); S.blinkTimer = null; }
    S.blinkWait = false;
    S.today = null; S.chip = ''; S.chipMore = false; S.tOpen = false; S.pinBusy = false; S.tSig = ''; S.hHtml = ''; S.nHtml = ''; S.enterNext = false; S.enterDone = false;
  }
  // 시작 팝업(미처리 건 안내 등)이 떠 있는 동안에는 깜빡임을 미루고, 닫힌 뒤 한 번만 붙인다(P2-2)
  function popupOpen() { return !!(root.dlg && root.dlg.depth && root.dlg.depth() > 0); }
  function blinkWhenFree() {
    if (S.blinkTimer) { clearTimeout(S.blinkTimer); S.blinkTimer = null; }
    if (!host || !S.blinkWait) return;
    if (popupOpen()) {
      S.blinkTimer = setTimeout(blinkWhenFree, 400);
      if (S.blinkTimer && S.blinkTimer.unref) S.blinkTimer.unref();
      return;
    }
    S.blinkWait = false;
    const d = S.today && S.today.status === 'ok' ? S.today.data : null;
    if (d) keep('pt-todo', P.todayListHtml(d, S.chip, { year: S.v ? S.v.today.getFullYear() : null, open: S.tOpen, blink: true }));
  }
  function $(id) { return host ? host.querySelector('#' + id) : null; }
  function role() { try { return (root.store.loadProfile().team || '').trim(); } catch (e) { return ''; } }
  function serverOn() { try { return !!(dash.util.serverMode() && dash.util.hasEmp()); } catch (e) { return false; } }
  function canOpen(id) { const A = root.app; return !!(A && A.findNavItem && id && A.findNavItem(id)); }

  function recompute() {
    const U = dash.util, today = U.todayDate(), list = U.dataList();
    const model = dash.model(list, today), nrm = NRM();
    const snap = nrm && nrm.snap ? nrm.snap() : null, nrSt = nrm && nrm.state ? nrm.state() : 'offline';
    const buckets = P.bankBuckets(list, { today: today, verified: root.KB_VERIFIED, next: root.KB_NEXT, lofin: root.LOFIN_2026, sumById: P.sumMap(S.src.bank), snap: snap });
    const rows = P.tableRows(model, buckets, today, snap, { noJudge: P.judgeHidden(role()) });
    S.recs = {};
    rows.forEach(function (r) { S.recs[r.key] = r.rec; });
    const asg = S.src.assign || { status: 'offline' };
    const appr = P.approvalKpi(S.src, role()), jItems = P.judgeHidden(role()) ? [] : P.judgeItems(model, buckets, snap, today);
    jItems.forEach(function (x) { S.recs[x.key] = x.rec; });
    appr.items = P.apprItems(S.src, role(), appr.mode);
    let due = null;   // 영업 계열만(P.sourcesFor가 'due'를 더한 때)
    if (P.sourcesFor(role()).indexOf('due') >= 0) {
      const ds = S.src.due || { status: 'offline' }, dd = ds.data || {};
      due = { status: ds.status, truncated: ds.status === 'ok' && dd.truncated === true, items: ds.status === 'ok' ? P.dueRows(P.dueLeft(itemsOf(dd), S.today), list) : [] };
      if (P.hidesDue(S.today) && !due.items.length) due = null;   // 오늘 할 일이 모두 가져갔으면 묶음을 숨긴다(0줄이면 실패도 띠에 올리지 않는다)
      itemsOf(dd).forEach(function (x) { const rec = P.dueRec(list, x.institution_id); if (rec) S.recs[logic.instKey(rec)] = rec; });
    }
    S.v = { today: today, model: model, buckets: buckets, rows: rows, snap: snap, nrSt: nrSt, types: dash.typeOptions(list), appr: appr, due: due,
      judge: P.judgeHidden(role()) ? { hidden: true, status: 'ok', items: [] }
        : { status: (nrSt === 'ok' || nrSt === 'offline') ? 'ok' : (nrSt === 'idle' || nrSt === 'loading' ? 'loading' : nrSt), items: jItems },
      assign: { status: asg.status, items: asg.status === 'ok' ? itemsOf(asg.data).map(function (x) { return { title: String(x.institution_name || x.title || (x.bid_case_id ? '입찰 건 #' + x.bid_case_id : '입찰 건')) + (x.assigned_at ? ' · 배정 ' + String(x.assigned_at).slice(0, 10) : '') }; }) : [] } };
  }
  function keep(id, html) {
    const el = $(id);
    if (!el) return;
    const a = document.activeElement, own = !!(a && a.getAttribute && el.contains(a));
    const attr = own ? ['data-pt-case', 'data-pt-mchip', 'data-pt-more', 'data-pt-k', 'data-pt-t', 'data-pt-sort', 'data-pt-go', 'data-pt-unfilter', 'data-pt-di', 'data-pt-open', 'data-pt-pin', 'data-pt-tog'].filter(function (k) { return a.getAttribute(k) !== null; })[0] || '' : '';
    const val = attr ? a.getAttribute(attr) : '', top = el.scrollTop;
    el.innerHTML = html;
    el.scrollTop = top;
    if (attr) {
      const t = Array.prototype.filter.call(el.querySelectorAll('[' + attr + ']'), function (x) { return x.getAttribute(attr) === val; })[0];
      if (t && t.focus) t.focus();
    }
  }
  function failedSources() {
    const out = [];
    if (S.src.bank && S.src.bank.status === 'error') out.push('bank');
    if (['appr', 'inbox', 'mine'].some(function (n) { return S.src[n] && S.src[n].status === 'error'; })) out.push('approvals');
    if (S.src.assign && S.src.assign.status === 'error') out.push('assign');
    if (S.v && S.v.nrSt === 'error' && !(S.v.judge && S.v.judge.hidden)) out.push('notice');
    if (S.src.due && S.src.due.status === 'error' && !(S.v && S.v.due === null && P.hidesDue(S.today))) out.push('due');
    if (S.today && S.today.status === 'error' && $('pt-todo-pane')) out.push('today');
    return out;
  }
  function userName() { try { return String((root.store.loadProfile().name || '')).trim(); } catch (e) { return ''; } }
  // 오늘 할 일 패널을 그린다. 인사 줄은 매번 값만 맞추고, 목록·칩은 서명(응답 as_of + 고른 칩 + '외 n' 펼침)이 바뀔 때만 다시 그린다(4절 P1: 출처가 올 때마다 줄이 새로 생겨 움직임이 다시 도는 깜빡임을 막는다).
  function paintToday() {
    const pane = $('pt-todo-pane');
    if (!pane) return;
    const T = P.T.today, N = root.nav, t = S.today || { status: 'offline' }, st = t.status, d = st === 'ok' ? (t.data || {}) : null;
    const wait = st === 'loading' || st === 'idle';
    skel.sync(pane, wait, T.title);
    const hello = $('pt-hello'), mc = $('pt-mchips'), tr = $('pt-tr'), notes = $('pt-notes'), tf = $('pt-ttf');
    if (!d) {
      const msg = wait ? '' : (st === 'denied' ? T.denied : (st === 'offline' ? P.T.sub.offline : T.failed));
      const html = wait ? '<span aria-hidden="true">' + skel.line(0.4, 0) + '</span>' : '<span>' + esc(msg) + '</span>';
      if (hello) { hello.classList.add('is-mut'); if (S.hHtml !== html) { hello.innerHTML = html; S.hHtml = html; } }
      if (S.tSig !== 'x:' + st) {
        S.tSig = 'x:' + st; S.tOpen = false;
        pane.classList.remove('is-open'); if (pane.parentNode && pane.parentNode.classList) pane.parentNode.classList.remove('is-todo-open');
        if (mc) { mc.innerHTML = ''; mc.hidden = true; }
        const ol = $('pt-todo'); if (ol) ol.innerHTML = wait ? P.todaySkHtml(4) : '';
        if (tf) tf.innerHTML = '';
        if (tr) { tr.innerHTML = ''; tr.removeAttribute('title'); }
        if (notes) notes.innerHTML = '';
        S.nHtml = '';
      }
      return;
    }
    const work = isWork(d), lead = d.view_cd === 'LEAD';
    if (S.chip && !((d.members || []).some(function (m) { return m && m.key === S.chip; }) && P.todayChipsOn(d))) S.chip = '';
    const apprN = S.v && S.v.appr && S.v.appr.mode === 'decide' && S.v.appr.status === 'ok' ? S.v.appr.n : null;
    const helloHtml = P.todayHelloHtml(d, userName(), apprN);
    if (hello) { hello.classList.remove('is-mut'); if (S.hHtml !== helloHtml) { hello.innerHTML = helloHtml; S.hHtml = helloHtml; } }
    const prepId = N && N.PREP_ID, goBtn = work ? ['tasks', T.openTasks, 'tasks'] : ['prep', T.openPrep, prepId];
    if (S.tOpen && P.todayList(d, S.chip, false).extra <= 0) S.tOpen = false;   // 줄이 5건 이하로 줄면 펼침은 접힘으로 돌아간다
    const pinSig = P.todayPinOn(d) ? (d.items || []).filter(function (x) { return x && x.pinned === true; }).map(function (x) { return x.bid_case_id; }).join(',') : '-';
    const sig = ['ok', d.as_of || '', nz(d.total, 0), (d.items || []).length, S.chip, S.chipMore ? 1 : 0, S.tOpen ? 1 : 0, pinSig, d.view_cd || '', canOpen(goBtn[2]) ? 1 : 0].join('|');
    const nHtml = P.todayStripHtml(d);
    if (notes && S.nHtml !== nHtml) { notes.innerHTML = nHtml; S.nHtml = nHtml; }
    if (sig === S.tSig) return;
    S.tSig = sig;
    let blink = false;   // 급한 줄 깜빡임도 이 첫 그리기 한 번뿐 — 별·펼치기·팀원 칩·재조회로 다시 그려도 켜지 않는다
    if (S.enterNext) {   // home_enter 로 읽은 응답을 처음 그릴 때만 차례로 나타난다(640ms, 1초 뒤 뗀다)
      S.enterNext = false; S.enterDone = true; blink = true;
      if (popupOpen()) { blink = false; S.blinkWait = true; }   // 팝업이 열려 있으면 닫힌 뒤 한 번(blinkWhenFree)
      pane.classList.add('is-enter');
      if (S.enterTimer) clearTimeout(S.enterTimer);
      S.enterTimer = setTimeout(function () { S.enterTimer = null; const p = $('pt-todo-pane'); if (p) p.classList.remove('is-enter'); }, 1000);
      if (S.enterTimer && S.enterTimer.unref) S.enterTimer.unref();
    }
    if (tr) {
      const only = lead && d.team_resolved === false;
      tr.innerHTML = only ? esc(T.selfOnly) + '<span class="sr-only">' + esc(T.selfOnlySr) + '</span>' : '';
      if (only) tr.title = T.selfOnly + T.selfOnlySr; else tr.removeAttribute('title');
    }
    if (mc) { const on = P.todayChipsOn(d); mc.hidden = !on; keep('pt-mchips', on ? P.todayChipsHtml(d, S.chip, S.chipMore) : ''); }
    pane.classList.toggle('is-open', S.tOpen);
    if (pane.parentNode && pane.parentNode.classList) pane.parentNode.classList.toggle('is-todo-open', S.tOpen);   // 펼치면 패널이 자라고 결재 패널은 아래로 밀린다
    keep('pt-todo', P.todayListHtml(d, S.chip, { year: S.v ? S.v.today.getFullYear() : null, open: S.tOpen, blink: blink }));
    keep('pt-ttf', P.todayFootHtml(P.todayList(d, S.chip, S.tOpen), canOpen(goBtn[2]) ? '<button type="button" class="link-btn" data-pt-go="' + goBtn[0] + '">' + esc(goBtn[1]) + '</button>' : ''));
    if (S.blinkWait && !S.blinkTimer) blinkWhenFree();
  }
  function loadToday(button) {
    if (!host || !$('pt-todo-pane')) return;
    if (button !== 'after_action') flash('');   // 재조회하면 안내를 지운다(별 요청 뒤 409·404 안내는 남긴다)
    const my = S.seq;
    if (!(S.today && S.today.status === 'ok')) { S.today = { status: 'loading' }; }   // 이미 값이 있으면 지우지 않고 바꿔 치운다(처리 뒤 다시 읽을 때 깜빡이지 않게)
    fetchJson(P.TODAY_URL, { headers: { 'X-Screen-Id': P.TODAY_SCREEN, 'X-Button-Id': button } }).then(function (x) {
      if (my !== S.seq || !host) return;
      S.today = x;
      if (button === 'home_enter' && !S.enterDone && x.status === 'ok') S.enterNext = true;
      recompute(); paintAll();
    });
  }
  function pickChip(key) {
    const d = S.today && S.today.status === 'ok' ? S.today.data : null;
    if (!d) return;
    S.chip = (key && S.chip !== key) ? key : '';
    S.tOpen = false;   // 팀원을 바꾸면 접힘으로
    flash('');
    paintToday();
    const live = $('pt-live');
    if (live) {
      const m = (d.members || []).filter(function (x) { return x && x.key === S.chip; })[0];
      live.textContent = m ? P.T.today.liveMember(m.name, nz(m.count, 0)) : P.T.today.liveAll(nz(d.total, 0));
    }
  }
  // 별 누르기. 4번째는 서버를 부르지 않고 화면에서 막는다. 성공하면 순서를 서버에서 다시 받는다(화면은 정렬하지 않는다) —
  // 다시 그린 뒤 포커스는 keep()이 같은 건의 별로 돌려놓는다. 알림은 #pt-live, 막힘·오류는 #pt-flash
  function togglePin(btn) {
    const T = P.T.today, bid = btn.getAttribute('data-pt-pin'), d = S.today && S.today.status === 'ok' ? S.today.data : null;
    if (!bid || !d || S.pinBusy) return;
    const on = btn.getAttribute('aria-pressed') === 'true', max = nz(d.pin_max, 3);
    if (!on && nz(d.pin_n, 0) >= max) { flash(T.pinFull(max)); return; }
    const row = (d.items || []).filter(function (x) { return x && String(x.bid_case_id) === String(bid); })[0], name = row ? String(row.institution_name || '') : '', my = S.seq;
    S.pinBusy = true; flash('');
    P.pinRequest(on ? 'DELETE' : 'PUT', bid).then(function (x) {
      S.pinBusy = false;
      if (my !== S.seq || !host) return;
      if (x.status === 'ok') {
        const n = x.data && isFinite(Number(x.data.pin_n)) ? Number(x.data.pin_n) : Math.max(0, nz(d.pin_n, 0) + (on ? -1 : 1)), live = $('pt-live');
        if (live) live.textContent = on ? T.liveUnpin(name) : T.livePin(name, n);
        loadToday('after_action');
        return;
      }
      if (x.status === 'offline') flash(P.T.sub.offline);
      else if (x.code === 409) { flash(T.pinFull(max)); loadToday('after_action'); }
      else if (x.code === 404) { flash(x.detail || T.pinGone); loadToday('after_action'); }
      else flash(x.detail || T.pinFail);
    });
  }
  function paintAll() {
    if (!host || !S.v) return;
    const v = S.v, month = v.today.getMonth() + 1, N = root.nav;
    if (S.org !== 'all' && v.types.indexOf(S.org) < 0) S.org = 'all';
    const f = { mode: S.mode, org: S.org }, counts = P.counts(v.rows, f), shown = P.sortBy(P.filterRows(v.rows, f), S.sort);   // 정렬은 ROW_MAX로 자르기(tableHtml) 전에
    const asof = $('pt-asof'); if (asof) asof.textContent = P.asofText(new Date());
    const bankSt = (S.src.bank && S.src.bank.status) || 'offline';
    const bm = P.bandModel({ today: v.today, model: v.model, buckets: v.buckets, bankSt: bankSt, appr: v.appr, mode: S.mode });
    keep('pt-band', P.bandHtml(bm));
    skel.sync($('pt-band'), bm.some(function (k) { return k.kind === 'busy'; }), '시작화면 요약');
    const fails = failedSources(), sig = fails.join(',');
    if (sig !== S.errSig) { S.errSig = sig; const e = $('pt-err'); if (e) e.innerHTML = P.errHtml(fails); }
    keep('pt-tabs', P.tabsHtml(v.types, counts, S.org));
    const fl = $('pt-filter');
    if (fl) { fl.hidden = S.mode === 'all'; if (S.mode !== 'all') keep('pt-filter', P.filterHtml(S.mode, shown.length, month)); else fl.innerHTML = ''; }
    const ln = $('pt-ln'); if (ln) ln.textContent = shown.length + '곳';
    const sc = $('pt-sc'); if (sc) sc.setAttribute('aria-labelledby', 'pt-tab-' + P.tabIndex(v.types, S.org));
    const lr = $('pt-lr'); if (lr) { lr.textContent = P.headNote(S.sort); lr.title = lr.textContent; }   // 좁으면 말줄임 — 전체 글은 title
    const rb = $('pt-sort-reset'); if (rb) rb.hidden = !S.sort;
    const listWait = !v.rows.length && !!(root.app && typeof root.app.bootBusy === 'function' && root.app.bootBusy());   // 기관 목록 요청 중(file:// 은 곧 실패해 false)
    keep('pt-sc', P.tableHtml(shown, { caption: '기관별 입찰 일정, ' + P.sortText(S.sort) + ', ' + v.rows.length + '곳 중 ' + shown.length + '곳 보임', mode: S.mode, org: S.org, month: month, total: v.rows.length, sort: S.sort, loading: listWait }));
    skel.sync($('pt-sc'), listWait, listWait ? '기관별 입찰 일정' : '');
    const linkBtn = function (go, label, id) { return canOpen(id) ? '<button type="button" class="link-btn" data-pt-go="' + go + '">' + esc(label) + '</button>' : ''; };
    const ltf = $('pt-ltf'); if (ltf) ltf.innerHTML = P.footHtml(shown.length, linkBtn('dash', P.T.listFootBtn, N && N.DASH_ID));
    paintToday();
    const wm = { appr: v.appr, due: v.due, judge: v.judge, assign: v.assign };   // v.due 는 recompute 가 오늘 할 일에 없는 줄만 남겨 둔다(0줄이면 null — 합계도 남긴 줄 기준)
    const wn = $('pt-wn'); if (wn) wn.textContent = P.waitTotalText(wm);
    keep('pt-wait', P.waitHtml(wm));
    const waitLoading = ['appr', 'due', 'judge', 'assign'].some(function (k) { return wm[k] && wm[k].status === 'loading'; });
    skel.sync($('pt-wait'), waitLoading, '결재·확인 대기');
    if (S.gate && !waitLoading && !bm.some(function (k) { return k.kind === 'busy'; }) && !(S.today && (S.today.status === 'loading' || S.today.status === 'idle'))) S.gate.end();   // 모든 칸이 도착하면 8초 띠 해제
  }
  function announce(f) {
    const live = $('pt-live');
    if (!live || !S.v) return;
    const shown = P.filterRows(S.v.rows, { mode: S.mode, org: S.org }).length;
    live.textContent = P.liveText(Object.assign({ mode: S.mode, org: S.org }, f || {}), shown, S.v.today.getMonth() + 1, S.v.rows.length);
  }
  // 안내 한 줄. 오늘 할 일 패널 안에서는 겹쳐 뜨는 한 줄(레이아웃을 밀지 않음)이고, 5초 뒤 스스로 지운다
  function flash(msg) {
    const f = $('pt-flash');
    if (S.flashTimer) { clearTimeout(S.flashTimer); S.flashTimer = null; }
    if (!f) return;
    f.textContent = msg || '';
    if (msg) {
      S.flashTimer = setTimeout(function () { S.flashTimer = null; const g = $('pt-flash'); if (g) g.textContent = ''; }, 5000);
      if (S.flashTimer && S.flashTimer.unref) S.flashTimer.unref();
    }
  }
  function setFilter(mode, org) {
    if (mode !== undefined) S.mode = P.MODES.indexOf(mode) >= 0 ? mode : 'all';
    if (org !== undefined) S.org = org || 'all';
    flash('');
    paintAll(); announce(org !== undefined && mode === undefined ? { kind: 'org' } : null);
    const b = $('pt-sc'); if (b) b.scrollTop = 0;
  }

  // 열 머리 누름 = 두 상태 토글(오름 ↔ 내림). 다시 그린 뒤 같은 머리 단추로 포커스를 되돌린다(keep). [기본 순서로]는 정렬을 풀고, 포커스는 직전에 정렬하던 열 머리로.
  function setSort(key, reset) {
    const was = S.sort;
    S.sort = reset ? null : P.nextSort(S.sort, key);
    flash('');
    paintAll(); announce({ kind: 'sort', sort: S.sort });
    const b = $('pt-sc'); if (b) b.scrollTop = 0;
    if (reset && was) {
      const back = b && b.querySelector('[data-pt-sort="' + was.key + '"]');
      if (back && back.focus) back.focus();
    }
  }

  function startLoad() {
    const on = serverOn(), names = P.sourcesFor(role());
    names.forEach(function (n) { S.src[n] = { status: on ? 'loading' : 'offline' }; });
    if (on) {
      if (!S.gate) S.gate = skel.gate({ slow: function (x) { skel.slowBand($('pt-err'), x); } });
      S.gate.start('first');   // 칸마다 따로 도착 — 칸별 스켈레톤은 상태(status)가 정한다. 이 gate는 8초 띠만 맡는다
      names.forEach(loadSource);
    }
    if (P.todayRole(role())) { if (on) loadToday('home_enter'); else S.today = { status: 'offline' }; }
  }
  function loadSource(n) {
    const my = S.seq;
    S.src[n] = { status: 'loading' };
    fetchJson(P.URLS[n]).then(function (x) {
      if (my !== S.seq || !host) return;
      S.src[n] = x; recompute(); paintAll();
    });
  }

  function openRec(btn) {
    const key = btn.getAttribute('data-pt-open'), rec = S.recs[key];
    if (!rec) { const dn = btn.getAttribute('data-pt-name'); flash(dn !== null ? P.T.noRecDue(dn) : P.T.noRec); return; }
    const again = function () {
      return Array.prototype.filter.call(host ? host.querySelectorAll('[data-pt-open]') : [], function (x) { return x.getAttribute('data-pt-open') === key; })[0] || null;
    };
    dash.openDetail(rec, { opener: btn, screen: P.SCREEN, fallback: '#pt-root', refocus: again });   // 보기 전용은 openDetail이 역할로 정한다(dash.isViewOnly)
  }
  // 오늘 할 일 영업 줄: 제안 준비 현황에서 그 건을 연다(prep.openCase 가 메뉴를 열고 그 건 상세로 간다). 열 수 없으면 기존 상태 줄(flash).
  function openCase(bid) {
    const pr = root.prep;
    if (!bid || !pr || !pr.openCase || !canOpen(root.nav && root.nav.PREP_ID)) { flash(P.T.noPrep); return false; }
    flash('');
    if (!pr.openCase(bid)) { flash(P.T.noPrep); return false; }
    return true;
  }
  function openMenu(id, msg, before) {
    const A = root.app;
    if (!(A && canOpen(id))) { flash(msg); return false; }
    if (before) before();
    if (!A.openNavItem(id)) { flash(msg); return false; }
    return true;
  }
  function go(kind) {
    const N = root.nav, T = P.T;
    if (kind === 'appr-inbox' || kind === 'appr-mine') {
      openMenu('approvals', T.noApprovals, function () { if (root.approvals && root.approvals.openTab) root.approvals.openTab(kind === 'appr-mine' ? 'mine' : 'inbox'); });
    } else if (kind === 'assign' || kind === 'tasks') openMenu('tasks', T.noTasks);
    else if (kind === 'prep') openMenu(N && N.PREP_ID, T.noPrep);
    else if (kind === 'dash') openMenu(N && N.DASH_ID, T.noDash);
    else if (kind === 'notice-open') openMenu(N && N.NOTICE_ID, T.noNotice);
  }
  function onClick(e) {
    const t = e.target;
    if (!t || !t.closest) return;
    const pn = t.closest('[data-pt-pin]');
    if (pn && host.contains(pn)) { togglePin(pn); return; }
    const tg = t.closest('[data-pt-tog]');
    if (tg && host.contains(tg)) {
      flash(''); S.tOpen = !S.tOpen; paintToday();
      const sd = $('pt-todo-pane'); if (sd && sd.parentNode) sd.parentNode.scrollTop = 0;   // 펼침·접힘 모두 오른쪽 열을 맨 위로(시안)
      return;
    }
    const open = t.closest('[data-pt-open]');
    if (open && host.contains(open)) { openRec(open); return; }
    const pc = t.closest('[data-pt-case]');
    if (pc && host.contains(pc)) { openCase(pc.getAttribute('data-pt-case')); return; }
    const mch = t.closest('[data-pt-mchip]');
    if (mch && host.contains(mch)) { pickChip(mch.getAttribute('data-pt-mchip')); return; }
    const mm = t.closest('[data-pt-more]');
    if (mm && host.contains(mm)) { S.chipMore = !S.chipMore; paintToday(); return; }
    const so = t.closest('[data-pt-sort]');
    if (so && host.contains(so)) { setSort(so.getAttribute('data-pt-sort')); return; }
    const sr = t.closest('[data-pt-sortreset]');
    if (sr && host.contains(sr)) { setSort('', true); return; }
    const k = t.closest('[data-pt-k]');
    if (k && host.contains(k)) {
      const id = k.getAttribute('data-pt-k');
      if (id === 'appr') { go(S.v && S.v.appr.mode === 'mine' ? 'appr-mine' : 'appr-inbox'); return; }
      if (!k.hasAttribute('aria-pressed')) return;   // '—'·'…' 칸(약정 실패·권한 없음·불러오는 중)은 거르기 단추가 아님(qa 11-19 P2-1)
      const m = id === 'deadline' ? 'month' : id;
      setFilter(S.mode === m ? 'all' : m);   // 한 번에 하나, 눌린 칸을 다시 누르면 푼다
      return;
    }
    if (t.closest('[data-pt-unfilter]') && host.contains(t.closest('[data-pt-unfilter]'))) {
      const was = S.mode;
      setFilter('all');
      // 거르기 줄이 숨겨지므로 포커스는 직전에 거르던 띠 칸으로 보낸다
      const back = $({ month: 'pt-k1', kb: 'pt-k2', other: 'pt-k4' }[was] || 'pt-k1');
      if (back && back.focus) back.focus();
      return;
    }
    const tab = t.closest('[data-pt-t]');
    if (tab && host.contains(tab)) { setFilter(undefined, tab.getAttribute('data-pt-t')); return; }
    const g = t.closest('[data-pt-go]');
    if (g && host.contains(g)) { go(g.getAttribute('data-pt-go')); return; }
    const rt = t.closest('[data-pt-retry]');
    if (rt && host.contains(rt)) {
      const n = rt.getAttribute('data-pt-retry');
      if (n === 'today') { loadToday('after_action'); recompute(); paintAll(); return; }
      if (n === 'notice') { const nrm = NRM(); if (nrm && nrm.load) nrm.load(); return; }
      (n === 'approvals' ? ['appr', 'inbox', 'mine', 'perms'] : [n]).filter(function (x) { return P.sourcesFor(role()).indexOf(x) >= 0; }).forEach(loadSource);
      recompute(); paintAll();
    }
  }
  function onKey(e) {
    const tb = e.target && e.target.closest ? e.target.closest('[role=tab]') : null;
    if (!tb || !host.contains(tb) || !S.v) return;
    const order = ['all'].concat(S.v.types), i = order.indexOf(tb.getAttribute('data-pt-t'));
    let nx = null;
    if (e.key === 'ArrowRight') nx = order[(i + 1) % order.length];
    else if (e.key === 'ArrowLeft') nx = order[(i + order.length - 1) % order.length];
    else if (e.key === 'Home') nx = order[0];
    else if (e.key === 'End') nx = order[order.length - 1];
    if (nx === null) return;
    e.preventDefault();
    setFilter(undefined, nx);
    const nt = $('pt-tab-' + P.tabIndex(S.v.types, nx)); if (nt && nt.focus) nt.focus();
  }

  P.mount = function (el) {
    if (!el) return;
    if (host) P.unmount();
    host = el; S.seq += 1; S.mode = 'all'; S.org = 'all'; S.sort = null; S.errSig = ''; todayReset();
    ac = typeof AbortController === 'function' ? new AbortController() : null;
    const opt = ac ? { signal: ac.signal } : undefined;
    host.innerHTML = P.skeletonHtml(role());
    host.addEventListener('click', onClick, opt);
    host.addEventListener('keydown', onKey, opt);
    const nrm = NRM();
    if (nrm && nrm.onChange) offNr = nrm.onChange(function () { if (host) { recompute(); paintAll(); } });
    if (nrm && nrm.load) nrm.load();   // 공고 상태 기록(경과 판정 대기 계산) — 열 때마다 최신
    startLoad(); recompute(); paintAll();   // 첫 mount 때는 낭독하지 않는다(qa P3: '거르기를 풀었습니다. 0곳')
  };
  P.unmount = function () {
    S.seq += 1; todayReset();
    if (S.gate) S.gate.end();
    if (offNr) { offNr(); offNr = null; }
    if (ac) ac.abort();
    ac = null;
    if (host) host.innerHTML = '';
    host = null; S.v = null; S.recs = {};
  };
  P.isMounted = function () { return !!host; };
  // 기관 편집 저장 뒤 목록이 바뀌면(열려 있을 때만) 다시 센다.
  P.refresh = function () { if (host) { loadToday('after_action'); recompute(); paintAll(); } };   // 기관 편집 저장 뒤 오늘 할 일의 날짜·단계도 다시 읽는다(after_action)
  // 계정이 바뀌면 앞 사용자의 결재·배정·약정 응답을 버리고 다시 받는다.
  // 기관 목록(서버 모드)이 열린 뒤에 도착했을 때(app.loadServerData) — 거르기는 두고 출처만 다시 불러온다. 열려 있지 않으면 할 일 없음.
  P.onDataReady = function () {
    if (!host) return;
    S.seq += 1; startLoad(); recompute(); paintAll();
  };
  P.onProfileChange = function () {
    S.seq += 1; S.src = {}; S.mode = 'all'; S.org = 'all'; S.sort = null; S.errSig = ''; todayReset();
    if (host) {
      if (!!$('pt-todo-pane') !== P.todayRole(role())) host.innerHTML = P.skeletonHtml(role());   // 역할이 바뀌면 패널 유무도 바뀐다
      startLoad(); recompute(); paintAll();
    }
  };

  if (isNode) module.exports = P;
  else root.portal = P;
})(typeof self !== 'undefined' ? self : this);
