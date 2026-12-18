(function (root) {
  'use strict';
  // 입찰 현황판(2026-11-16 역할 재정의, 사용자 확정; 11-17 '올해 목표 기관' 중심으로 재설계) — 국민은행 상태 화면.
  // 구성(위→아래): 제목 줄(연도 선택·[목표 기관 추가]) → 요약 띠(목표 n곳·접수 마감 30일 안·준비 지연·목표 기관의 현 금고 은행) → 목표 표(한 줄 = 한 기관: 구분·마감까지·현 금고 은행·추진 단계·설명회·동작(입찰 종료 줄의 옮기기 단추),
  //   아래에 '그 밖의 제안서 준비 중인 기관' 묶음) → '협약 중인 기관' 팝업(제목 줄의 #hb-ours-btn으로 열린다, 상자 #hb-ours, 협약 종료일 순·와플 머리).
  // 규격: handoff/agents/design-reviewer/2026-11-17_1513_acfdd5da.md 6-A~6-E(6-F 설명회 입력은 2단계 — 설명회 열은 '—'). 접두어 hb-. 화면 글에 1인칭 '우리'를 쓰지 않는다(낙찰 은행 '우리은행'과 헷갈림). 회차 소식 줄의 출처 문장 속 은행 이름은 그대로 둔다.
  // 관심 = 사람별(NEXT 117, 061): GET /bid-targets의 watch_items는 내 관심뿐, 관심 빼기는 DELETE /institutions/{id}/my-watch(사유 없음, X-Button-Id cancel_bid_target), 남의 관심 403 NOT_WATCH_OWNER.
  // 서버: GET /bid-targets?year=·POST /institutions/{id}/bid-targets(·/{no}/cancel·/{no}/move)·GET /bank-contracts/summary. 쓰기 머리글 X-Screen-Id 'bid_board'·X-Button-Id(add_bid_target·add_watch_target·edit_bid_target·change_target_tag·goal_next_year·cancel_bid_target·move_to_goal·move_to_watch), X-Emp-No는 app.js의 fetch 덮개가 붙인다.
  // 11-17 후속(design-reviewer a3ab5c5a 6-1~6-12): 제안 진행 5단계 줄(요약 띠 안)·표 도구 줄(탭 목표/관심·검색·구분·상태·종류)·열 머리 정렬·입찰 종료 줄·관심 기관 표·빈 후보 4묶음·협약 중인 기관 팝업(#hb-ours-btn)·옮기기 확인 창.
  // 협약 종료일 원천(실제 동작): 지자체 = 직접 입력 금고 약정(/bank-contracts/summary의 국민은행 줄 term_to) > 행안부 금고지정 현황(LOFIN_2026)의 국민은행 줄 end(없으면 일반회계 줄) / 법원·공공기관 = 레코드 contractExpiry, 없으면 '종료일 미상'.
  // 새 판정은 만들지 않고 dashboard.js의 함수(model·kbEntry·isOurs·stageCounts·itemForRec …)를 조합한다.
  // 순수 부분은 node 테스트 대상이고, DOM 부분(mount/unmount)은 app.js가 #dash-root를 넘겨 부른다.
  // 순수 함수는 검증 자료(verified)와 2027년부터 자료(nextList)를 인자로 받는다(전역 root.KB_NEXT에 기대지 않는다). DOM 부분만 전역을 읽는다.
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const tblEmpty = isNode ? require('./tblempty.js') : root.tblEmpty;
  const skel = isNode ? require('./skel.js') : root.skel;
  const dash = isNode ? require('./dashboard.js') : root.dashboard;
  const errtext = isNode ? require('./errtext.js') : root.errtext;
  const tc = isNode ? require('./tchange.js') : root.tchange;   // NEXT 105 — 목표 기관 변경(결재·일괄 요청·이월·협약 개시일)의 순수 부분
  const esc = logic.esc;
  const sm = isNode ? require('./srcmark.js') : root.srcmark;   // 출처 태그(12-18). 브라우저는 root.srcmark
  const kbb = {};
  function P() { return isNode ? require('./prep.js') : root.prep; }

  // ── 순수: 국민은행이 맡은 기관 목록 ─────────────────────────────────
  kbb.ours = function (list, verified, scope, nextList) {
    return logic.dedupeByInstitution(list || []).filter(function (r) { return dash.isOurs(r, verified, scope, nextList); });
  };
  // 칩 글자(data-auditor 11-16): 지자체 1금고·2금고(일부 회계), 2027년부터, 법원 공탁금, 공공기관 주거래.
  kbb.slotText = function (rec, verified, nextList) {
    const k = dash.oursKind(rec, verified, nextList);
    if (k === 'muni') { const e = dash.kbEntry(rec, verified); return e && e.slot === 2 ? '2금고(일부 회계)' : (e && e.slot === 1 ? '1금고' : '금고'); }
    if (k === 'next') { const e = dash.kbEntry(rec, nextList); return (e && e.from ? e.from : '2027') + '년부터'; }
    return k === 'court' ? '공탁금' : (k === 'public' ? '주거래' : '');
  };
  // 지금 맡고 있지만 곧 다른 은행으로 바뀌는 기관(KB_VERIFIED의 leaves) — 칩 옆 배지 글자. 없으면 ''.
  kbb.leavesText = function (rec, verified) {
    const e = rec ? dash.kbEntry(rec, verified) : null;
    return e && e.leaves ? e.leaves + '년부터 다른 은행' : '';
  };
  // total = 지금 맡은 곳(지자체 1·2금고 + 켜진 법원·공공기관), next = 2027년부터 맡는 곳(따로 센다).
  kbb.summary = function (ours, verified, nextList) {
    const c = { total: 0, s1: 0, s2: 0, court: 0, pub: 0, next: 0 };
    ours.forEach(function (r) {
      const k = dash.oursKind(r, verified, nextList);
      if (k === 'next') { c.next += 1; return; }
      c.total += 1;
      if (k === 'muni') { const e = dash.kbEntry(r, verified); if (e && e.slot === 1) c.s1 += 1; else if (e && e.slot === 2) c.s2 += 1; }
      else if (k === 'court') c.court += 1;
      else if (k === 'public') c.pub += 1;
    });
    return c;
  };
  // 구획 머리의 큰 숫자 줄: '27곳 · 종료 1년 안 8곳'. soonN = 종료 1년 안 묶음 수(없으면 그 칸을 뺀다).
  kbb.figHtml = function (c, soonN) {
    return '<span><b>' + c.total + '</b>곳</span>' + (typeof soonN === 'number' ? '<span>종료 1년 안 <b>' + soonN + '</b>곳</span>' : '');
  };
  // 종류별 내역: '1금고 5 · 2금고 11 · 공탁금 7 · 주거래 4 · 협약 예정 6'(칩 글자와 같게).
  kbb.breakdownHtml = function (c) {
    const p = [];
    if (c.s1 || c.s2) p.push('1금고 <b>' + c.s1 + '</b>', '2금고 <b>' + c.s2 + '</b>');
    if (c.court) p.push('공탁금 <b>' + c.court + '</b>');
    if (c.pub) p.push('주거래 <b>' + c.pub + '</b>');
    if (c.next) p.push('협약 예정 <b>' + c.next + '</b>');
    return p.join(' · ');
  };
  // 금고 은행 칸이 비어 있는 법원·공공기관 수(법원·공공기관을 켰을 때 각주에서 말한다).
  kbb.bankUnknownN = function (list) {
    return logic.dedupeByInstitution(list || []).filter(function (r) {
      const k = logic.kindOf(r.type);
      return (k === '법원' || k === '공공기관') && !String(r.bank || '').trim();
    }).length;
  };
  // 지자체 출처 링크(지방재정365 금고지정 현황 목록 — 해마다 최신판이 위에 올라온다). 인터넷 PC에서만 열린다. 규격: design-reviewer 11-17 6-1.
  kbb.LOFIN_FSL409_URL = 'https://www.lofin365.go.kr/portal/LF8310000.do?curPage=1&ntcaClsDvCd=FSL409';
  kbb.SRC_NAME = '행안부 금고지정 현황(2026.1.1. 기준)';
  kbb.srcHtml = function (label) {
    const u = logic.safeHttpUrl(kbb.LOFIN_FSL409_URL);
    return '<span class="hb-src">' + esc(label == null ? '지자체 출처: ' : label) + (u
      ? '<a href="' + esc(u) + '" target="_blank" rel="noopener noreferrer">' + esc(kbb.SRC_NAME) + '<span class="sr-only"> (새 탭)</span></a> <span class="db-why">(인터넷 PC에서 열림)</span>'
      : esc(kbb.SRC_NAME)) + '</span>';
  };
  // 세는 기준 본문(출처 링크 줄은 footBoxHtml이 따로 앞에 둔다). 규격 11-17 6-A: 각주는 출처 한 줄 + [세는 기준] 펼침.
  kbb.footHtml = function (scope, k) {
    const s = scope || dash.OURS_SCOPE;
    const base = '지자체는 1·2금고';
    const more = [s.court ? '법원은 공탁금 보관은행' : '', s.public ? '공공기관은 주거래은행' : ''].filter(Boolean);
    let h;
    if (s.muni === false) h = more.length ? more.join(', ') + ' 칸으로 셉니다.' : '';   // 지자체를 세지 않으면 지자체 문장이 없다
    else h = more.length ? base + ', ' + more.join(', ') + ' 칸으로 셉니다.' : base + '만 셉니다.';
    if (s.next) h += ' 협약 예정(2027년부터)은 지정 결과 공고·기사로 확인한 곳입니다.';
    h += more.length ? ' 은행 칸이 빈 법원·공공기관 <b>' + Number(k || 0) + '</b>곳은 세지 않았습니다.' : ' 법원·공공기관은 아직 세지 않습니다.';
    // 협약 종료일 문장(design 11-17 P2-2): 현황판이 실제로 쓰는 원천만 말한다 — 직접 입력 금고 약정은 /bank-contracts/summary로 받아 온다(11-17).
    const muniEnd = '지자체는 직접 입력한 금고 약정이 있으면 그 값, 없으면 행안부 금고지정 현황의 약정 끝날', pubEnd = '법원·공공기관은 기관 자료의 약정 만료일이며 없으면 \'종료일 미상\'';
    if (s.muni !== false) h += ' 협약 종료일: ' + muniEnd + (more.length ? ', ' + pubEnd : '') + '입니다.';
    else if (more.length) h += ' 협약 종료일: ' + pubEnd + '입니다.';
    return h;
  };
  kbb.footBoxHtml = function (scope, k) {
    const s = scope || dash.OURS_SCOPE;
    return (s.muni !== false ? kbb.srcHtml() : '') + '<details><summary>세는 기준</summary><p>' + kbb.footHtml(scope, k) + '</p></details>';
  };
  // '회차 소식' 줄 — kb-verified의 next 문장을 그대로 쓴다('확정' 같은 말을 덧붙이지 않는다). 2027년부터 자료(from 있음)는 quote가 그 문장이다.
  // data-auditor 결과에 따라 SHOW_NEWS=false로 끈다.
  kbb.SHOW_NEWS = true;
  kbb.newsLine = function (entry) {
    const t = entry ? (entry.next || (entry.from ? entry.quote : '')) : '';
    return kbb.SHOW_NEWS && t ? '회차 소식: ' + t : '';
  };

  function byName(a, b) { return a.name < b.name ? -1 : (a.name > b.name ? 1 : 0); }
  // ── 협약 종료일(design 11-17 6-A) ───────────────────────────────────
  function pad2(n) { return (n < 10 ? '0' : '') + n; }
  // 'YYYY'(그 해 12-31)·'YYYY-MM'(그 달 말일)·'YYYY-MM-DD' → 'YYYY-MM-DD'. 읽을 수 없거나 없는 날짜면 ''.
  kbb.normDate = function (s) {
    const t = String(s == null ? '' : s).trim();
    let m = /^(\d{4})$/.exec(t);
    if (m) return m[1] + '-12-31';
    m = /^(\d{4})-(\d{2})$/.exec(t);
    if (m) { const mo = Number(m[2]); return mo >= 1 && mo <= 12 ? m[1] + '-' + m[2] + '-' + pad2(new Date(Date.UTC(Number(m[1]), mo, 0)).getUTCDate()) : ''; }
    m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(t);
    if (m) {
      const d = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3])));
      return d.getUTCFullYear() === Number(m[1]) && d.getUTCMonth() === Number(m[2]) - 1 && d.getUTCDate() === Number(m[3]) ? t : '';
    }
    return '';
  };
  // 이번 협약 기간의 마지막 날. o = { lofin: LOFIN_2026, direct: { 'region|name': 'YYYY-MM-DD' }(직접 입력 금고 약정, 현황판이 서버 응답을 받아 올 때만), today }.
  // 지자체 = 직접 입력 > 행안부 국민은행 줄 end(없으면 일반회계 줄) / 법원·공공기관 = 레코드 contractExpiry. 못 정하면 { date:'' }.
  kbb.contractEnd = function (rec, o) {
    o = o || {};
    const none = { date: '', src: '' };
    if (!rec) return none;
    if (dash.kindOfRec(rec) === '지자체') {
      const k = logic.instKey(rec);
      const dir = o.direct && Object.prototype.hasOwnProperty.call(o.direct, k) ? kbb.normDate(o.direct[k]) : '';
      if (dir) return { date: dir, src: 'direct' };
      const lines = dash.lofinLines(rec, o.lofin, o.today).filter(function (l) { return kbb.normDate(l.end); });
      const pick = lines.filter(function (l) { return /국민/.test(l.bank); })[0] ||
        lines.filter(function (l) { return l.accts.indexOf('일반회계') >= 0; })[0];
      return pick ? { date: kbb.normDate(pick.end), src: 'lofin' } : none;
    }
    const ex = kbb.normDate(rec.contractExpiry);
    return ex ? { date: ex, src: 'expiry' } : none;
  };
  // 종료 D-n 색 경계: 183일 이하 빨강(urgent), 365일 이하 주황(soon), 그 뒤 색 없음(design 11-17 6-A).
  kbb.END_URGENT = 183;
  kbb.END_SOON = 365;
  // 협약 중인 기관 묶음(협약 종료일 순). verified = KB_VERIFIED, nextList = KB_NEXT, o = contractEnd의 o.
  //  soon = 종료 1년 안(종료일 지난 곳이 먼저·오래 지난 순 → D 가까운 순, 같으면 이름) / later = 종료 1년 뒤(D 가까운 순) /
  //  unk = 종료일 미상(이름순) / next = 협약 예정(2027년부터, 이름순) — 지금 은행이 아니라 앞 세 묶음에 넣지 않는다.
  // 각 항목은 dash.itemForRec(다음 입찰 공고 예정일 — logic.effectiveBid) + endDate·endDays·endSrc.
  kbb.groups = function (ours, today, verified, nextList, o) {
    const o2 = Object.assign({}, o || {}, { today: today });
    const g = { soon: [], later: [], unk: [], next: [], pastN: 0 };
    ours.forEach(function (r) {
      const it = dash.itemForRec(r, today);
      if (dash.oursKind(r, verified, nextList) === 'next') { g.next.push(it); return; }
      const ce = kbb.contractEnd(r, o2);
      it.endDate = ce.date; it.endSrc = ce.src;
      it.endDays = ce.date ? logic.daysUntil(ce.date, today) : null;
      if (it.endDays === null) g.unk.push(it);
      else if (it.endDays <= kbb.END_SOON) { g.soon.push(it); if (it.endDays < 0) g.pastN += 1; }
      else g.later.push(it);
    });
    const byEnd = function (a, b) { return (a.endDays - b.endDays) || byName(a, b); };
    g.soon.sort(byEnd); g.later.sort(byEnd); g.unk.sort(byName); g.next.sort(byName);
    return g;
  };
  kbb.soonLabel = function (n, pastN) { return '종료 1년 안 <b>' + n + '</b>곳' + (pastN ? ' · 종료일 지난 곳 <b>' + pastN + '</b> 포함' : ''); };
  kbb.laterLabel = function (n) { return '종료 1년 뒤 <b>' + n + '</b>곳'; };
  kbb.unkLabel = function (n) { return '종료일 미상 <b>' + n + '</b>곳'; };
  kbb.nextLabel = function (n) { return '협약 예정(2027년부터) <b>' + n + '</b>곳'; };
  kbb.OURS_EMPTY = '협약 중인 기관이 없습니다.';

  function dText(n) { return n === 0 ? 'D-day' : 'D-' + n; }
  // 줄 오른쪽 위의 종료 D-n. 협약 예정(next) 줄은 호출 쪽에서 부르지 않는다.
  kbb.endHtml = function (it) {
    const n = it.endDays;
    if (n === null || n === undefined) return '<span class="hb-end unk">종료일 미상</span>';
    if (n < 0) return '<span class="hb-end over"><span class="l">종료일 지남</span><span class="ov-stamp">D+' + (-n) + '</span></span>';
    const cls = n <= kbb.END_URGENT ? ' urgent' : (n <= kbb.END_SOON ? ' soon' : '');
    return '<span class="hb-end' + cls + '"><span class="l"><span class="sr-only">협약 </span>종료</span><b>' + dText(n) + '</b></span>';
  };
  // 둘째 줄: 지역 · 다음 입찰 공고(예정일, 확정/추정) 상태. 협약 예정 줄은 '지역 · 종류'만.
  function metaHtml(it, isNext) {
    const reg = esc(dash.regionName(it.region));
    if (isNext) return reg + ' · ' + esc(dash.kindOfRec(it.rec));
    const base = reg + ' · ';
    if (it.notice) {
      const nt = dash.recTagHtml(dash.recView(it));
      const when = it.phase === 'receiving' && typeof it.deadlineDays === 'number' ? ' · 마감 <span class="d">' + dText(it.deadlineDays) + '</span>' : ' · 공고 후 ' + it.since + '일';
      return base + '입찰 공고 진행 중' + when + (nt ? ' · ' + nt : '');
    }
    if (it.overdue) {
      const rt = dash.recTagHtml(dash.recView(it));
      return base + '다음 입찰 공고 예정일 ' + it.days + '일 지남 · ' + (rt || (it.noticeExpired ? esc(dash.overdueNote(it)) : '공고 확인 필요'));
    }
    if (it.unknown) return base + '다음 입찰 공고 예정일 미상';
    return base + '다음 입찰 공고 <span class="d">' + esc(it.date) + '</span> ' + esc(it.label);
  }
  // 이번 협약 뒤에도 국민은행이 맡는 것으로 읽히는 곳(칩 '국민은행 확정', 사용자 11-19): 회차 소식(KB_VERIFIED.next)에 수성·재선정·유지가 있고 '다른 은행으로 간다'(leaves)가 아닐 때. '다음은 다른 은행'과 짝(D-n 색은 그대로).
  // 문장이 국민(국민은행·KB국민·KB)을 말하고 수성·재선정·유지가 있을 때만 — '부산은행 유지'나 '수성 실패·미정·미확인'은 아니다(qa 11-17 P3-3).
  kbb.staysText = function (rec, verified) {
    const e = rec ? dash.kbEntry(rec, verified) : null;
    const t = String(e && e.next || '');
    return e && !e.leaves && kbb.staysSure(t) ? '국민은행 확정' : '';
  };
  // 사용자 11-19: '유지' 기사도 확정으로 보되 문맥이 진짜 확정일 때만. '·'로 나눈 같은 구절에 국민(KB)과 수성·재선정·유지가 함께 있고,
  // 그 구절에 추측·조건 말(할지·기대·전망…)이 없을 때. '예정'은 수성·재선정·유지 바로 뒤에 붙을 때만 막는다('약정 체결 예정'·'시작 예정'은 확정 일정). data-auditor 11-19 검수.
  // qa 11-19 재작성: 괄호(출처) 제거 → ' · '·쉼표·—·/·;로 구절 나눔('1·2금고'는 안 나눔) → 은행 낱말(KBS·KB증권·국민일보·국민연금 제외)·확정 말·부정어·추측 말·예정 검사.
  const STAY_SPLIT = /\s·\s|[,，—/;；]/;
  const STAY_BANK = /KB국민|국민은행|(^|[^A-Za-z])KB(?![A-Za-z])|(^|[^가-힣])국민(?![가-힣]*(일보|연금|카드|의힘))/;
  const STAY_NEG = /실패|미정|미확인|불발|무산|탈락|빠짐|못(\s|해|했)|않/;
  const STAY_HEDGE = /할지|될지|여부|기대|전망|관측|가능성|유력|가닥|점쳐|주목|우선협상|지키면|한다면|된다면|보인다|예상된다|예상돼|검토 중|추진 중/;
  kbb.staysSure = function (text) {
    const t = String(text || '').replace(/\([^)]*\)/g, '');
    return t.split(STAY_SPLIT).some(function (p) {
      const bank = STAY_BANK.test(p.replace(/KB(증권|손해|생명|캐피탈|카드)/g, ''));
      return bank && /수성|재선정|유지/.test(p) && !STAY_NEG.test(p) && !STAY_HEDGE.test(p)
        && !/(발표|심의|결정|선정|결과)[^·,]{0,10}예정/.test(p) && !/(수성|재선정|유지)\S{0,6}\s*예정/.test(p);
    });
  };
  // 4-2: '국민은행 확정' 줄에도 [관심에 넣기](목표에 넣기는 popCanAdd가 계속 숨긴다). 관심에는 연도가 없어 moveYear·올해 입찰 종료는 걸지 않는다. noWatch = 옛 서버(관심 응답 없음)는 openAdd가 목표 창으로 열리므로 숨긴다.
  // 이미 걸린 기관 { id: { kind, year } } — data = GET /bid-targets 응답. kind 'GOAL' = 그 연도 팀 목표만(year가 불러온 해와 다르면 없음, year 0 = 불러온 해), 'WATCH' = 내 관심만, 그 밖('ANY') = 둘 다.
  kbb.takenFor = function (data, year, kind) {
    const set = {};
    if (!data) return set;
    const any = kind !== 'GOAL' && kind !== 'WATCH';
    if (any || kind === 'WATCH') (Array.isArray(data.watch_items) ? data.watch_items : []).forEach(function (t) { set[String(t.institution_id)] = { kind: 'WATCH', year: 0 }; });
    if (any || kind === 'GOAL') (Array.isArray(data.items) ? data.items : []).forEach(function (t) { if (any || !Number(year) || Number(data.year) === Number(year)) set[String(t.institution_id)] = { kind: 'GOAL', year: Number(data.year) }; });
    return set;
  };
  kbb.popCanWatch = function (it, o) {
    o = o || {};
    // 팀 목표와 내 관심은 서로 따로 움직인다(서버도 겹침을 허용). 각 단추는 '자기 쪽'에 이미 있을 때만 숨긴다 — o.inWatch(내 관심에 있음). 안 주면 옛 호출처럼 o.mark(어느 칩이든)로 본다.
    return !(o.inWatch !== undefined ? o.inWatch : o.mark) && !!o.can && !o.noWatch && !!String(it && it.rec && it.rec.institutionId || '') && !!kbb.staysText(it && it.rec, o.verified);
  };
  kbb.popCanAdd = function (it, o) {
    o = o || {};
    const id = String(it && it.rec && it.rec.institutionId || '');
    // o.inGoal(팀 목표에 있음)만 본다. 안 주면 옛 호출처럼 o.mark.
    return !(o.inGoal !== undefined ? o.inGoal : o.mark) && !!o.can && !o.isNext && !kbb.staysText(it && it.rec, o.verified) && !(o.closedIds && o.closedIds[id]) && !!kbb.moveYear(it && it.endDate, o.years);
  };
  const BANK_CHK = '<svg viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="M2 6.4 4.8 9 10 3" fill="none" stroke="currentColor" stroke-width="1.5"/></svg>';   // 고정 마크업(데이터 아님), 칩 글자색 따라감
  // 다음 약정 칩 판정 한 곳(design 11-19 6-4, 사용자 답: 선정 공고·협약이 확인된 것만 '재약정/신규약정', 기사만이면 '(기사)').
  // sum = 039 요약(lines_next·lines_now). 줄의 src_kind가 'PRESS'면 기사, 없거나 다른 값이면 확인으로 본다(서버가 src_kind를 주기 전까지는 확인 쪽으로 기운다 — 이관 메모 1).
  // 반환 { cls, text, chk, src, sr } | null. 은행 이름만 쓴다(순위·기간 안 붙임), 시작일은 sr-only로만.
  kbb.nextChip = function (rec, verified, nextList, sum, today) {
    if (!rec) return null;
    const nowKb = dash.oursKind(rec, verified, nextList) !== 'next';   // KB_NEXT(2027년부터 국민은행)는 지금은 다른 은행이 맡는다
    const lines = kbb.nextLines(sum, today);
    const isKb = function (l) { return /국민|kb/i.test(String(l.bank_name || '')); };
    const pick = function (arr) { return arr.filter(isKb)[0] || arr[0] || null; };   // 1·2금고가 다르면 국민은행 줄을 먼저(portal.decided와 같은 규칙)
    const startSr = function (l) { return l && l.term_from ? ' (' + String(l.term_from) + '부터)' : ''; };
    const name = function (l) { return String(l.bank_name || '').trim() || '다른 은행'; };
    let l = pick(lines.filter(function (x) { return String(x.src_kind || '') !== 'PRESS'; }));
    if (l) {   // 확인(선정 공고·협약)
      if (isKb(l)) return nowKb ? { cls: 'hb-bank', text: '국민은행 재약정', chk: true, sr: ' (다음 약정, 선정 공고·협약으로 확인)' }
        : { cls: 'hb-new', text: '국민은행 신규약정', chk: true, sr: ' (다음 약정, 선정 공고·협약으로 확인)' };
      return { cls: 'hb-leaves', text: name(l) + ' 약정 예정', sr: startSr(l) };
    }
    l = pick(lines.filter(function (x) { return String(x.src_kind || '') === 'PRESS'; }));
    if (l) return isKb(l) ? { cls: 'hb-news', text: nowKb ? '국민은행 재약정 예정' : '국민은행 신규약정 예정', src: true } : { cls: 'hb-leaves', text: name(l) + ' 약정 예정', src: true, sr: startSr(l) };
    // 시작 전 줄이 없을 때: 수집 자료(기사). 판정 순서 = 재약정 예정 → 신규약정 예정 → 다른 은행 약정 예정
    const e = dash.kbEntry(rec, verified);
    if (kbb.staysText(rec, verified)) return { cls: 'hb-news', text: '국민은행 재약정 예정', src: true };
    if (!nowKb) return { cls: 'hb-news', text: '국민은행 신규약정 예정', src: true };
    if (e && e.leaves) return { cls: 'hb-leaves', text: '다른 은행 약정 예정', src: true, sr: ' (' + e.leaves + '년부터)' };
    return null;
  };
  kbb.nextChipHtml = function (c) {
    if (!c) return '';
    return '<span class="hb-slot ' + c.cls + '"' + (c.cls === 'hb-bank' ? ' data-bank="kb"' : '') + '>' + (c.chk ? BANK_CHK : '') + esc(c.text) +
      (c.src ? '<span class="src">(기사)</span>' : '') + (c.sr ? '<span class="sr-only">' + esc(c.sr) + '</span>' : '') + '</span>';
  };
  // 협약 중인 기관 행 — <ul> 안의 <button>. 누르면 상세 팝업이 열린다(선택형 listbox가 아니다).
  // o = { verified, nextList, sum, today, prepActive }
  kbb.rowHtml = function (it, o) {
    o = o || {};
    const slot = kbb.slotText(it.rec, o.verified, o.nextList), chip = kbb.nextChip(it.rec, o.verified, o.nextList, o.sum, o.today);
    const isNext = dash.oursKind(it.rec, o.verified, o.nextList) === 'next';
    const news = kbb.newsLine(dash.kbEntry(it.rec, o.verified) || dash.kbEntry(it.rec, o.nextList));
    const over = it.endDays !== undefined && it.endDays !== null && it.endDays < 0;
    // 팝업 줄(규격 6-10): o.mark = '2026 목표'·'관심' 칩(이미 걸린 줄), o.canAdd = [목표에 넣기](종료가 선택 가능 연도 안이고 아직 목표·관심이 아니며 국민은행 확정·올해 입찰 종료가 아닌 줄, 영업부서만 — kbb.popCanAdd). 둘 다 없으면 예전 모양.
    const rid = String(it.rec && it.rec.institutionId || '');
    const add = o.canAdd && rid ? '<button type="button" class="hb-tag add" data-act="oadd" data-inst="' + esc(rid) + '" data-key="' + esc(it.key) + '" aria-label="' + esc(it.name) + ' 목표에 넣기">목표에 넣기</button>'
      : (o.canWatch && rid ? '<button type="button" class="hb-tag add" data-act="owatch" data-inst="' + esc(rid) + '" data-key="' + esc(it.key) + '" aria-label="' + esc(it.name) + ' 관심에 넣기">관심에 넣기</button>' : '');   // 둘 중 하나만(국민은행 확정 줄은 관심만)
    return '<li' + (add ? ' class="hb-rl"' : '') + '><button type="button" class="hb-row" data-key="' + esc(it.key) + (it.overdue && dash.recView(it).view === 'done' ? '" data-rec="done' : '') + '" aria-haspopup="dialog">' +
      '<span class="nm">' + esc(it.name) + (slot ? '<span class="hb-slot">' + esc(slot) + '</span>' : '') + (o.mark ? '<span class="hb-slot hb-mark">' + esc(o.mark) + '</span>' : '') +
      kbb.nextChipHtml(chip) + '</span>' +
      (isNext ? '' : kbb.endHtml(it)) +
      '<span class="meta">' + metaHtml(it, isNext) + (over ? ' · 새 협약 기간 확인 필요' : '') + (o.prepActive ? ' <span class="wf-badge pp-neutral">사전준비 중</span>' : '') + '</span>' +
      (news ? '<span class="news" title="' + esc(news) + '">' + (sm ? sm.textHtml(news, { copy: false }) : esc(news)) + '</span>' : '') + '</button>' + add + '</li>';
  };

  // ── 순수: 표 바닥 링크·동작 칸 ───────────────────────────────────────────
  // 표 바닥의 [입찰 공고 현황에서 보기] 링크. nm = { n: 전국 공고 진행 중 곳 수 }.
  kbb.noticeLinkHtml = function (nm) {
    return '<span>전국 공고 진행 중 <b>' + nm.n + '</b>곳</span><button type="button" id="hb-to-notice">입찰 공고 현황에서 보기</button>';
  };
  // 동작 칸(dash.actionKind 판정). o = { name, key, badge:{cls,text} }. 신규 유치 줄은 정의상 늘 'open'.
  const ACT_WHY = { closed: '공고 끝남', past: '접수 기간 지남', nobid: '입찰 없음', delayed: '공고 지연' };
  kbb.actHtml = function (act, o) {
    o = o || {};
    if (act === 'open') { const b = o.badge || { cls: 'pp-neutral', text: '사전준비 중' }; return '<span class="wf-badge ' + esc(b.cls) + '">' + esc(b.text) + '</span>'; }
    // 줄마다 있던 [제안 확정]은 없앴다(사용자 11-25) — 시작은 툴바 [제안 사전준비]·기관 상세 팝업에서만. 줄에는 '시작 전' 글자만 둔다.
    if (act === 'confirm') return '<span class="mut">시작 전</span><span class="sr-only">제안 사전준비 시작 전</span>';
    if (act === 'wait') return '<span class="why">확인 중…</span>';
    if (ACT_WHY[act]) return '<span class="why" title="' + esc(dash.CONFIRM_WHY[act] || '') + '">' + ACT_WHY[act] + '</span>';
    return '';   // unavailable·none·later는 비운다
  };

  // ── 순수: 준비 중인 제안 ──────────────────────────────────────────
  // 같은 기관은 한 번만, 더 나아간 단계 쪽. overview에만 있는 미완료·실행 중 기관은 '제안서 작성'으로 더한다.
  // dash.stageCounts와 같은 집합이어야 한다(P2-1: 목록 합계 = 제안 진행 단계 합계) — 규칙을 바꾸면 두 곳을 같이 바꾼다.
  function idOf(x) { return String(x && (x.institution_id || x.institutionId || x.id) || ''); }
  kbb.prepEntries = function (preps, overview) {
    const best = {}, out = [];
    if (Array.isArray(preps)) {
      dash.activePreps(preps).forEach(function (p) {
        const id = idOf(p); if (!id) return;
        const cd = p.state_cd || p.stateCd, rk = dash.stateRank(cd), ps = dash.pushStage(p), b = best[id];
        if (!b || ps.stage > b.stage || (ps.stage === b.stage && rk > b.rank)) best[id] = { id: id, stage: ps.stage, sub: ps.sub, rank: rk, cd: cd, row: p, ov: null };
      });
      Object.keys(best).forEach(function (id) { out.push(best[id]); });
    }
    const items = Array.isArray(overview) ? overview : (overview && overview.items);
    if (Array.isArray(items)) {
      const seen = {};
      items.forEach(function (it) {
        const id = idOf(it);
        if (id && !it.done && (it.state || 'NONE') !== 'NONE' && !best[id] && !seen[id]) { seen[id] = true; out.push({ id: id, stage: 1, rank: 4, cd: 'WRITING', row: null, ov: it }); }
      });
    }
    return out;
  };
  // 이 기관이 제안 진행 중인가(제안 진행 단계 합계와 같은 집합: /preps 진행 건 + overview 미완료·실행 중).
  kbb.inProgress = function (rec, preps, overview) {
    const id = String(rec && rec.institutionId || '');
    return !!id && kbb.prepEntries(preps, overview).some(function (e) { return e.id === id; });
  };
  // 포커스를 되돌릴 요소 찾기: scope 안 버튼 중 data-key(+data-act)가 같은 것. 같은 act가 없으면(예: [제안 확정]이 단계 배지로 바뀜) 같은 key의 행 버튼.
  kbb.findOpener = function (scope, key, act) {
    if (!scope || !scope.querySelectorAll || !key) return null;
    const els = scope.querySelectorAll('button');
    let row = null;
    for (let i = 0; i < els.length; i += 1) {
      const b = els[i];
      if ((b.getAttribute('data-key') || '') !== key) continue;
      if ((b.getAttribute('data-act') || '') === (act || '')) return b;
      if (!b.getAttribute('data-act') && !row) row = b;
    }
    return row;
  };
  // 행 모델. 정렬 = 입찰 가까운 순(공고 진행 중이 맨 앞, 경과, 예정, 날짜 없음은 맨 뒤) → 같으면 prep.STATE_ORDER 순 → 이름.
  kbb.prepRows = function (preps, overview, list, today) {
    const Pp = P(), byInst = {};
    logic.dedupeByInstitution(list || []).forEach(function (r) { if (r.institutionId) byInst[String(r.institutionId)] = r; });
    const rows = kbb.prepEntries(preps, overview).map(function (e) {
      const rec = byInst[e.id] || null;
      const m = e.row ? Pp.listRowModel(e.row)
        : { id: '', institutionId: e.id, name: String(e.ov.institution_name || e.ov.institutionName || e.ov.name || ''), stateCd: 'WRITING',
            badge: Pp.stateBadge('WRITING', ''), done: 0, total: 0, assigneeText: '', canView: true };
      if (!m.name && rec) m.name = rec.name || '';
      let sort = Infinity, bidText = '';
      if (rec) {
        const it = dash.itemForRec(rec, today);
        if (it.notice) { sort = -1e9; bidText = it.phase === 'receiving' && typeof it.deadlineDays === 'number' ? '접수 마감 ' + dText(it.deadlineDays) : '공고 진행 중'; }   // 마감일을 알면 D-n(design 11-17 6-B)
        else if (it.overdue) { sort = -it.days; bidText = '입찰 예정일 ' + it.days + '일 지남'; }
        else if (!it.unknown) { sort = it.days; bidText = '입찰 예정 ' + dText(it.days); }
      }
      return Object.assign({}, m, { stageIdx: Pp.STATE_ORDER.indexOf(m.stateCd), sort: sort, bidText: bidText });
    });
    rows.sort(function (a, b) { return (a.sort - b.sort) || (a.stageIdx - b.stageIdx) || a.name.localeCompare(b.name, 'ko'); });
    return rows;
  };

  // ── 순수: 올해 목표 기관(design-reviewer 11-17 acfdd5da 6-A~6-E, 사용자 11-17) ──────────────────────
  kbb.SCREEN = 'bid_board';
  kbb.BTN = { add: 'add_bid_target', tag: 'change_target_tag', cancel: 'cancel_bid_target', addWatch: 'add_watch_target', edit: 'edit_bid_target', nextYear: 'goal_next_year', moveGoal: 'move_to_goal' };
  kbb.KIND = { GOAL: 'GOAL', WATCH: 'WATCH' };
  // 구분 4값(072). 라벨은 서버 tag_name이 우선이고 여기 값은 폴백이다. 옛 REGAIN은 신규(NEW)로 본다(baseOf) — 값 목록에는 없다.
  kbb.TAG = { RETAIN: '재유치 입찰', RETAIN_PRIVATE: '재유치 수의계약', NEW: '신규 입찰', NEW_PRIVATE: '신규 수의계약' };
  kbb.PRIVATE_HELP = '수의계약을 고르면 공고 상태가 \'입찰 없음\'이어도 목표에 넣을 수 있습니다.';   // 추가 창·[수정하기] 고르기 상자 아래 한 줄(tc.PRIVATE_HELP와 같은 글)
  kbb.TAG_ORDER = ['RETAIN', 'RETAIN_PRIVATE', 'NEW', 'NEW_PRIVATE'];   // 서버 SORT_NO 1~4 순
  kbb.isPrivate = function (t) { return t === 'RETAIN_PRIVATE' || t === 'NEW_PRIVATE'; };
  // 대상 묶음: 재유치 / 신규(옛 REGAIN 포함) / ''(미정·모르는 값). tchange.js는 먼저 로드돼 같은 판정을 tc.tagBase로 따로 둔다(시험이 둘이 같음을 확인).
  kbb.baseOf = function (t) { return t === 'RETAIN' || t === 'RETAIN_PRIVATE' ? 'RETAIN' : (t === 'NEW' || t === 'NEW_PRIVATE' || t === 'REGAIN' ? 'NEW' : ''); };
  kbb.DEADLINE_SOON = 30;       // '접수 마감 30일 안' 타일
  kbb.DELAY_DEFAULT = 30;       // 응답 delay_days가 없을 때 '준비 지연' 기준
  kbb.MEMO_MAX = 100;
  kbb.ETC_MAX = 50;
  const RANK_TEXT = { FIRST: '1금고', SECOND: '2금고', SINGLE: '단수', JOINT: '공동' };
  function jongOf(w) { const s = String(w == null ? '' : w), c = s ? s.charCodeAt(s.length - 1) : 0; return (c >= 0xac00 && c <= 0xd7a3) ? (c - 0xac00) % 28 : -1; }
  function josaEun(w) { return jongOf(w) > 0 ? '은' : '는'; }
  function josaRo(w) { const j = jongOf(w); return j > 0 && j !== 8 ? '으로' : '로'; }
  function isoOf(d) { return d instanceof Date ? logic.localDateStr(d) : String(d == null ? '' : d).slice(0, 10); }
  function isDay(s) { return /^\d{4}-\d{2}-\d{2}$/.test(s) && kbb.normDate(s) === s; }

  // 구분(태그) 기본값(팀 결정 11-17): 039 요약의 kb_now(KB → 재유치 도전, OTHER → 신규유치 도전) → NO_RECORD·요약 없음이면 행안부 금고지정(국민은행 줄)·KB_VERIFIED(재유치 도전)
  //  → 그 밖의 은행이 금고인 것이 확인되면(행안부·레코드 은행 칸 — 대화창 선택 줄의 은행과 같은 bankInfo) 신규유치 도전 → 은행을 모르면 기본값 없음(qa 11-17 P2-2).
  // sum = { kb_now, last_kb_year, lines_now }, o = { lofin, verified, today }. → { tag:'RETAIN'|'NEW'|'', why:'kb'|'other'|'lofin'|'verified'|'', bank?:'우리은행'(why 'other'이고 은행 이름을 알 때) }
  // Q1(11-23): 지금 금고에 국민은행이 없고(kb_now≠KB) 약정 이력의 마지막 국민 해가 올해보다 앞서면 그 해. 아니면 0. goalRow·defaultTag가 같은 기준을 쓴다.
  kbb.formerKbYear = function (sum, year) { const y = sum && sum.kb_now !== 'KB' ? Number(sum.last_kb_year) : 0; return y > 0 && y < Number(year) ? y : 0; };
  // 예전 REGAIN 분기는 없앴다(072: 되찾기는 신규 + why 'regain'). 호출 자리만 남겨 두고 값은 그대로 돌려준다.
  kbb.fitTag = function (def) { return def; };
  kbb.defaultTag = function (rec, sum, o) {
    o = o || {};
    const s = sum && sum.kb_now;
    const other = function () {
      const out = { tag: 'NEW', why: 'other' }, b = kbb.bankInfo(sum, rec, o);
      if (!b.unknown && !b.kb && b.name) out.bank = b.name;
      return out;
    };
    if (s === 'KB') return { tag: 'RETAIN', why: 'kb' };
    if (s === 'OTHER') {
      const d = other(), last = kbb.formerKbYear(sum, o.today ? Number(isoOf(o.today).slice(0, 4)) : logic.todayDate().getFullYear());
      return last ? Object.assign(d, { tag: 'NEW', why: 'regain', last: last }) : d;
    }
    if (rec) {
      if (dash.lofinLines(rec, o.lofin, o.today).some(function (l) { return /국민/.test(l.bank); })) return { tag: 'RETAIN', why: 'lofin' };
      if (dash.kbEntry(rec, o.verified)) return { tag: 'RETAIN', why: 'verified' };
      const b = kbb.bankInfo(sum, rec, o);
      if (!b.unknown && !b.kb && b.name) return other();
    }
    return { tag: '', why: '' };
  };
  function josaI(w) { return jongOf(w) > 0 ? '이' : '가'; }
  // 지금 금고인 은행 이름이 든 구절('우리은행이'). 이름을 모르면 '다른 은행이'.
  function whoIs(def) { return def && def.why === 'other' ? (def.bank ? def.bank + josaI(def.bank) : '다른 은행이') : '국민은행이'; }
  // 대화창 구분 칸 아래 근거 한 줄(규격 6-E ①). 은행을 아는데 구분이 비었을 때는 없다 — 은행 미상일 때만 '자료가 없어 직접 고릅니다'.
  kbb.tagNote = function (def, name) {
    if (!def || !def.tag) return '현 금고 은행 자료가 없어 직접 고릅니다.';
    const nm = String(name || ''), tag = kbb.TAG[def.tag] || '';
    if (def.why === 'regain') return nm + josaEun(nm) + ' 예전(' + def.last + '년까지) 국민은행 금고였고 지금은 ' + (def.bank || '다른 은행') + ' 금고라 \'' + tag + '\'' + dash.josaEul(tag) + ' 골랐습니다. 바꿀 수 있습니다.';
    return nm + josaEun(nm) + ' 지금 ' + whoIs(def) + ' 금고라 \'' + tag + '\'' + dash.josaEul(tag) + ' 골랐습니다. 바꿀 수 있습니다.';
  };
  // 메뉴 맨 위 설명 줄에 쓰는 근거(규격 6-E ②)
  // 목표 기관 추가 창 근거 한 줄(사용자 11-25: 구분은 미리 고르지 않는다 — 참고만). 은행을 모르면 빈 글.
  kbb.tagHint = function (def, name) {
    if (!def || !def.tag) return '';
    const nm = String(name || ''), tag = kbb.TAG[def.tag] || '';
    if (def.why === 'regain') return '참고: ' + nm + josaEun(nm) + ' ' + def.last + '년까지 국민은행이 금고였고 지금은 ' + (def.bank || '다른 은행') + ' 금고입니다. 은행 기록으로는 ' + tag + '에 해당합니다. 구분은 직접 고르세요.';
    return '참고: ' + nm + josaEun(nm) + ' 지금 ' + whoIs(def) + ' 금고입니다. 은행 기록으로는 ' + tag + '에 해당합니다. 구분은 직접 고르세요.';
  };
  kbb.tagWhy = function (def) { return def && def.why === 'regain' ? '예전 국민은행 금고(' + def.last + '년까지)' + (def.bank ? ' · 지금 ' + def.bank : '') : (def && def.why === 'other' ? '지금 ' + whoIs(def) + ' 금고' : (def && def.tag ? '지금 국민은행 협약 중' : '')); };

  // 마감까지 모델. it = dash.itemForRec 결과(없으면 미상).
  //  fixed = 공고로 확정된 접수 마감일(D-n), closed = 접수 마감 지남(결과 확인 대기), open = 공고는 났으나 마감일 미확인,
  //  over = 예정일 지남(확정이면 est:false), plan = 확정된 공고 예정일(마감일은 아직), est = 추정 공고일, unk = 날짜 없음.
  kbb.dueOf = function (it) {
    if (!it) return { kind: 'unk' };
    if (it.notice) {
      const from = it.receiveFrom || it.date || '';
      if (it.phase === 'receiving' && typeof it.deadlineDays === 'number') return { kind: 'fixed', days: it.deadlineDays, from: from, to: it.receiveTo || '' };
      if (it.phase === 'awaiting') return { kind: 'closed', days: null, from: from, to: it.receiveTo || '' };
      return { kind: 'open', days: null, from: from, to: '' };
    }
    if (it.overdue) return { kind: 'over', days: it.days, est: it.confidence !== '확정', date: it.date || '' };
    if (it.unknown || !it.date) return { kind: 'unk' };
    return it.confidence === '확정' ? { kind: 'plan', days: it.days, date: it.date } : { kind: 'est', days: it.days, date: it.date };
  };
  // 정렬: 확정 마감일(D 오름차순) → 공고 났으나 마감 미확인·마감 지남 → 추정·예정일(부호 있는 D 오름차순) → 미상. 같으면 이름.
  function dueRank(d) { return d.kind === 'fixed' ? 0 : ((d.kind === 'open' || d.kind === 'closed') ? 1 : (d.kind === 'unk' ? 3 : 2)); }
  function dueSigned(d) { return d.kind === 'over' ? -(d.days || 0) : (typeof d.days === 'number' ? d.days : 0); }
  // 올해 입찰이 끝난 줄(r.closed)은 미상 다음, 맨 아래(규격 6-5: 올해 손쓸 일이 끝난 줄이다).
  function rankOf(r) { return r.closed ? 4 : dueRank(r.due); }
  function dueBottom(r) { return !!r.closed || !!(r.due && r.due.kind === 'unk'); }
  kbb.sortGoals = function (rows) {
    return (rows || []).slice().sort(function (a, b) {
      return (rankOf(a) - rankOf(b)) || (dueSigned(a.due) - dueSigned(b.due)) || (a.name < b.name ? -1 : (a.name > b.name ? 1 : 0));
    });
  };
  // 열 머리 정렬(규격 6-5). key = nm(기관)·tag(구분)·due(마감까지)·bank(현 금고 은행)·stage(준비 단계)·next(다음 협약 종료, 관심 탭), dir = 'asc'|'desc'.
  // 같은 값이면 이름 가나다 순(방향과 무관). 값을 모르는 줄(은행 확인 안 됨·단계 없음·일정 모름)은 방향과 상관없이 맨 아래. 묶음(목표 / 목표 밖 준비)은 호출 쪽이 따로 넘긴다.
  kbb.SORTABLE = { goal: ['nm', 'tag', 'aim', 'due', 'bank', 'stage'], watch: ['nm', 'tag', 'next', 'bank'] };
  kbb.SORT_LABEL = { nm: '기관', tag: '구분', aim: '금고 방식', due: '마감까지', bank: '현 금고 은행', stage: '추진 단계', next: '공고·다음 협약 종료' };
  // 금고 방식 순서(사용자 11-26): 1금고 → 2금고 → 단수금고 → 주거래 → 비어 있음(맨 아래). 저장된 값(r.aimName)만 본다 — 저장 전 대기 값으로 줄이 움직이지 않게. 모르는 이름은 주거래 뒤.
  kbb.AIM_ORDER = ['1금고', '2금고', '단수금고', '주거래'];
  // 관심 줄 '공고·다음 협약 종료' 칸의 순위(design 11-25 6-1): 0 공고 중(마감일 확정) 1 공고 중(마감 미상) 2 마감 지남 3 확인 필요 4 공고 지연 5 다음 협약 종료 6 기록 종료 7 일정 모름.
  // wst가 없는 줄(공고 자료를 받기 전의 옛 모양)은 날짜 유무로만 5·7.
  function wRank(r) { return r.wst ? r.wst.rank : (r.nextDate ? 5 : 7); }
  // 같은 순위 안: 0 = D 작은 순, 3·4 = 오래 지난 순, 5 = 협약 종료 빠른 순, 그 밖은 이름순(호출 쪽 byName)
  function wTie(a, b, rank) {
    if (rank === 0) return (Number(a.wst.days) || 0) - (Number(b.wst.days) || 0);
    if (rank === 3 || rank === 4) return (Number(b.wst.days) || 0) - (Number(a.wst.days) || 0);
    if (rank === 5) return a.nextDate < b.nextDate ? -1 : (a.nextDate > b.nextDate ? 1 : 0);
    return 0;
  }
  kbb.sortBy = function (rows, key, dir) {
    const sign = dir === 'desc' ? -1 : 1;
    const byName = function (a, b) { return a.name < b.name ? -1 : (a.name > b.name ? 1 : 0); };
    const val = {
      nm: function (r) { return r.name; },
      // RETAIN 0 → RETAIN_PRIVATE 1 → NEW·옛 REGAIN 2 → NEW_PRIVATE 3 → 미정·모르는 값은 맨 뒤
      tag: function (r) { const c = r.tagCd === 'REGAIN' ? 'NEW' : r.tagCd, i = kbb.TAG_ORDER.indexOf(c); return i < 0 ? null : i; },
      bank: function (r) { return r.bank && !r.bank.unknown ? r.bank.name : null; },
      aim: function (r) { const n = String(r.aimName || ''); if (!n && !r.aimCd) return null; const i = kbb.AIM_ORDER.indexOf(n); return i >= 0 ? i : kbb.AIM_ORDER.length; },
      next: function (r) { return r.nextDate || null; } };
    return (rows || []).slice().sort(function (a, b) {
      if (key === 'due') {
        // 마감 미상·입찰 종료 줄은 방향과 상관없이 맨 아래(다른 열과 같은 원칙, qa 11-17 P3-1). 둘 사이는 미상 → 입찰 종료.
        const ba = dueBottom(a), bb = dueBottom(b);
        if (ba !== bb) return ba ? 1 : -1;
        if (ba) return (rankOf(a) - rankOf(b)) || byName(a, b);
        return (sign * ((rankOf(a) - rankOf(b)) || (dueSigned(a.due) - dueSigned(b.due)))) || byName(a, b);
      }
      if (key === 'next') {   // 순위 0~7. 일정 모름(7)은 방향과 상관없이 맨 아래(목표 표 dueBottom과 같은 원칙). val.next는 더는 쓰이지 않는다
        const ra = wRank(a), rb = wRank(b);
        if ((ra === 7) !== (rb === 7)) return ra === 7 ? 1 : -1;
        if (ra === 7) return byName(a, b);
        return (sign * ((ra - rb) || wTie(a, b, ra))) || byName(a, b);
      }
      if (key === 'stage') {   // 5칸 순서(0~4). 끝난 건(5)은 방향과 상관없이 5칸 뒤, 단계를 못 정한 줄(-1)은 그 뒤(NEXT 120, 사용자 11-26)
        const grp = function (r) { return r.stage >= 0 && r.stage < 5 ? 0 : (r.stage === 5 ? 1 : 2); };
        const ga = grp(a), gb = grp(b);
        if (ga !== gb) return ga - gb;
        return (ga === 0 ? sign * (a.stage - b.stage) : 0) || byName(a, b);
      }
      const f = val[key];
      if (!f) return byName(a, b);
      const x = f(a), y = f(b);
      if (x === null && y === null) return byName(a, b);
      if (x === null) return 1;
      if (y === null) return -1;
      return (x < y ? -sign : (x > y ? sign : 0)) || byName(a, b);
    });
  };
  // 표 거르기(규격 6-4). f = { q 기관명·지역, tag 'RETAIN'|'NEW', status, kind 'goal'|'out'(목표 탭만), stage 0~4(-1이면 끔) }.
  kbb.STATUS = {
    goal: [['', '상태 전체'], ['notice', '공고 중'], ['soon', '마감 ' + kbb.DEADLINE_SOON + '일 안'], ['late', '준비 지연'], ['hold', '판정 보류'], ['closed', '공고 종료'], ['unk', '일정 모름'], ['pending', '결재 중'], ['carried', '자동 이월']],
    watch: [['', '상태 전체'], ['notice', '공고 중'], ['check', '확인 필요'], ['movable', '목표로 옮길 수 있음'], ['unk', '일정 모름'], ['carried', '자동 이월']] };
  kbb.STATUS_ONLY = { goal: ['notice', 'soon', 'late', 'hold', 'closed', 'unk', 'pending', 'carried'], watch: ['notice', 'check', 'movable', 'unk', 'carried'] };
  function statusOk(r, s) {
    switch (s) {
      case 'notice': return r.kind === 'WATCH' ? !!r.wst && r.wst.rank <= 1 : !r.closed && (r.due.kind === 'fixed' || r.due.kind === 'open');   // 관심 줄: 공고 중 = 순위 0·1(목표 표와 같은 뜻)
      case 'check': return !!r.wst && r.wst.rank === 3;   // 관심 줄: 예정일이 지났는데 기록이 없는 줄
      case 'soon': return !r.closed && r.due.kind === 'fixed' && r.due.days <= kbb.DEADLINE_SOON;
      case 'late': return r.late === true;
      case 'hold': return r.hold === true;
      case 'closed': return !!r.closed;
      case 'pending': return r.pend === true;
      case 'carried': return r.carried === true;
      case 'movable': return r.movable > 0;
      case 'unk': return r.kind === 'WATCH' ? (r.wst ? r.wst.rank === 7 : !r.nextDate) : (!r.closed && r.due.kind === 'unk');   // 관심 줄: 칸에 '일정 모름'이 보이는 줄(공고·경과·기록 종료도 없고 협약 종료 날짜도 없음)
      default: return true;
    }
  }
  kbb.filterRows = function (rows, f) {
    f = f || {};
    const q = String(f.q == null ? '' : f.q).trim().toLowerCase();
    return (rows || []).filter(function (r) {
      if (q && String(r.name).toLowerCase().indexOf(q) < 0 && String(r.regionName).toLowerCase().indexOf(q) < 0) return false;
      if (f.tag === 'NONE') { if (r.tagCd) return false; } else if (f.tag && r.tagCd !== f.tag) return false;   // 'NONE' = 구분 미정
      if (f.kind === 'goal' && r.out) return false;
      if (f.kind === 'out' && !r.out) return false;
      if (typeof f.stage === 'number' && f.stage >= 0 && r.stage !== f.stage) return false;
      return !f.status || statusOk(r, f.status);
    });
  };
  kbb.filterOn = function (f) { f = f || {}; return !!(String(f.q || '').trim() || f.tag || f.status || f.kind || (typeof f.stage === 'number' && f.stage >= 0)); };
  // 관심 탭 요약(design 11-25 6-3·6-4): 거르기 전 줄 전체에서 공고 중·확인 필요를 센다. judged = 공고 자료를 받았는가(ctx.snap) — 못 받았으면 0·판정 안 함.
  kbb.watchSummary = function (rows, judged) {
    const w = { judged: !!judged, total: (rows || []).length, notice: 0, check: 0 };
    if (w.judged) (rows || []).forEach(function (r) { if (statusOk(r, 'notice')) w.notice += 1; if (statusOk(r, 'check')) w.check += 1; });   // 공고 자료를 못 받았으면 세지 않는다(규격 6-5)
    return w;
  };
  // 탭 이름 옆 칩: 공고 자료가 있고 1곳 이상일 때만. 칩은 글자(단추 아님) — 탭 안에 단추를 두지 않는다(DESIGN). 읽기: "내 관심 기관 12곳, 그중 공고 중 2곳"
  kbb.watchChipHtml = function (w) {
    return w && w.judged && w.notice > 0
      ? '<span class="sr-only">곳, 그중</span><span class="hb-tflag"><span>공고 중</span> <b>' + Number(w.notice) + '</b><span class="sr-only">곳</span></span>' : '';
  };
  // 관심 탭 표 바닥 한 줄(#hb-tf 안). 문장은 늘, [공고 예정일 경과 보기]는 확인 필요 1곳 이상일 때만. 공고 자료가 없으면 판정하지 않았다는 문장만. '공고 없음' 말은 쓰지 않는다.
  kbb.watchFootHtml = function (w) {
    if (!w || !w.total) return '';
    if (!w.judged) return '<p class="hb-wfoot">공고 자료를 받지 못해 공고 상태를 판정하지 않았습니다.</p>';
    const n = Number(w.check) || 0;
    return '<p class="hb-wfoot">\'공고 중\'은 입찰 공고 현황에 공고가 들어온 기관만 셉니다. 예정일이 지났는데 아직 아무도 확인하지 않은 곳은 \'확인 필요\'로 보입니다(<b>' + n + '</b>곳).' +
      (n > 0 ? ' <button type="button" id="hb-to-over">공고 예정일 경과 보기</button>' : '') + '</p>';
  };
  // 제안 진행 단계별 줄 수(규격 6-3): 표 줄 모델(목표 줄 + 목표 밖 준비 줄)의 r.stage로 센다 — 버튼의 수 = 그 단계로 거르면 표에 남는 줄 수.
  kbb.stageCounts = function (rows) {
    const c = [0, 0, 0, 0, 0];
    (rows || []).forEach(function (r) { if (r.stage >= 0 && r.stage < 5) c[r.stage] += 1; });
    return c;
  };
  // 5칸 밖 '끝난 건'(번호 5)·보조 숫자·분류 못 한 줄. 근거가 연결되지 않은 값은 0이 아니라 null('—').
  kbb.stageName = function (i) { return i === 5 ? '끝난 건' : ((dash.STAGES[i] || {}).label || ''); };
  kbb.END_KNOWN = { drop: false, stop: true, nobid: true, unsigned: true };   // 1차: 탈락(결과발표 선정/탈락)은 응답에 없다. 중단은 /preps state_name으로 센다(STOP_STATE_NAME), 협약 무산은 /preps end_kind(12-13)
  kbb.endCounts = function (rows) {
    const e = { drop: 0, stop: 0, nobid: 0, unsigned: 0, rows: 0 };
    (rows || []).forEach(function (r) { if (r.stage === 5) { e.rows += 1; if (r.endKind === 'drop' || r.endKind === 'stop' || r.endKind === 'nobid' || r.endKind === 'unsigned') e[r.endKind] += 1; } });
    ['drop', 'stop', 'nobid', 'unsigned'].forEach(function (k) { if (!kbb.END_KNOWN[k]) e[k] = null; });
    return e;
  };
  kbb.subCounts = function (rows) { let a = 0; (rows || []).forEach(function (r) { if (r.stage === 1 && r.appr) a += 1; }); return { approval: a }; };
  kbb.unkCount = function (rows) { return (rows || []).filter(function (r) { return r.stage < 0 && r.unk; }).length; };
  // 개설 뒤 중단의 표시명(서버 PrepService.stateName). 같은 CANCELLED 코드의 개설 전 건은 '확정 취소'라 끝난 건도 미분류도 아니고 무시한다.
  // 서버 opened 칸이 생기면 교체(백엔드 이관) — 표시명에 기대는 판정은 이 상수 하나로 모은다.
  kbb.STOP_STATE_NAME = '중단(미참여)';
  // 선정 뒤 중단 = 협약 무산(12-13): 서버가 같은 '중단(미참여)' 이름을 주므로 end_kind(없으면 case_status)로 가른다 — 중단 집합에서 빼고 따로 모은다.
  const isUnsigned = function (p) { return p.end_kind === 'UNSIGNED' || p.case_status === 'UNSIGNED'; };
  kbb.stoppedIds = function (preps) {
    const set = {};
    (Array.isArray(preps) ? preps : []).forEach(function (p) {
      if ((p.state_cd || p.stateCd) === 'CANCELLED' && !isUnsigned(p) && String(p.state_name || p.stateName || '').trim() === kbb.STOP_STATE_NAME) { const id = idOf(p); if (id) set[id] = true; }
    });
    return set;
  };
  kbb.unsignedIds = function (preps) {
    const set = {};
    (Array.isArray(preps) ? preps : []).forEach(function (p) {
      if ((p.state_cd || p.stateCd) === 'CANCELLED' && isUnsigned(p)) { const id = idOf(p); if (id) set[id] = true; }
    });
    return set;
  };
  // 현 금고 줄 중 어느 순위든 국민은행이 있는가(2금고 포함) — 입찰 없음 줄의 끝난 건/협약 예정 후보 판정용(bankInfo는 1금고·단수만 본다).
  kbb.hasKbLine = function (sum) {
    const lines = sum && Array.isArray(sum.lines_now) ? sum.lines_now : [];
    return lines.some(function (l) { return l && /국민/.test(l.bank_name || ''); });
  };
  // 진행 기록(entry)이 없는 목표 줄의 칸을 정한다(진행 자료를 받았을 때만, 관심·목표 밖 줄 제외). 근거 없는 줄은 억지로 칸에 넣지 않는다(stage -1 + unk 이유).
  kbb.placeRow = function (r, ctx) {
    if (r.stage >= 0 || r.out || r.kind === 'WATCH' || !ctx.prepOk) return r;
    if (r.closed && r.closed.cd === 'NOTICE_NO_BID') {
      if (r.bank.unknown) r.unk = 'bank';
      else if (r.bank.kb || r.kbAny) r.unk = 'kb';           // 국민은행 유지(2금고 포함) = 협약 예정 후보. 1차에는 그 칸이 '—'라 어느 칸에도 넣지 않는다
      else { r.stage = 5; r.endKind = 'nobid'; r.stageLabel = ''; }
    } else if (ctx.unsigned && ctx.unsigned[r.id]) { r.stage = 5; r.endKind = 'unsigned'; r.stageLabel = ''; }   // 선정 뒤 중단 = 끝난 건: 협약 무산(12-13)
    else if (ctx.stopped && ctx.stopped[r.id]) { r.stage = 5; r.endKind = 'stop'; r.stageLabel = ''; }   // 개설 뒤 중단(미참여) = 끝난 건
    else if (r.closed) r.unk = 'closed';                       // 공고 끝남·약정 정해짐인데 제안 기록이 없어 단계를 정할 수 없다
    else { r.stage = 0; r.stageLabel = kbb.stageName(0); }
    return r;
  };
  // 협약 종료(다음 입찰 자리) — 관심 기관 줄(규격 6-7). 출처 순서(planner 3-1): next_term_to(039 약정) → 행안부 금고지정 끝(끝나지 않은 줄) → 기관 자료 다음 입찰 예정일(오늘 이후만) → 모름.
  kbb.NEXT_SRC = { contract: '약정', lofin: '행안부', inst: '기관 자료' };
  kbb.nextEnd = function (rec, termTo, o) {
    o = o || {};
    const d0 = kbb.normDate(termTo), today = isoOf(o.today);
    if (d0) return { date: d0, src: 'contract' };
    if (rec) {
      const pick = dash.lofinLines(rec, o.lofin, o.today).filter(function (l) { return !l.expired && kbb.normDate(l.end); })[0];
      if (pick) return { date: kbb.normDate(pick.end), src: 'lofin' };
      const it = dash.itemForRec(rec, o.today), bd = it && !it.unknown && !it.notice ? kbb.normDate(it.date) : '';
      if (bd && bd >= today) return { date: bd, src: 'inst' };
    }
    return { date: '', src: '' };
  };
  // [목표로 옮기기]를 보일 연도: 다음 협약 종료 연도가 선택 가능 연도(올해~+2) 안이면 그 연도, 아니면 0(팀 결정 11-17).
  kbb.moveYear = function (date, years) {
    const y = Number(String(date || '').slice(0, 4));
    return y && (years || []).some(function (x) { return Number(x) === y; }) ? y : 0;
  };
  // 서버가 준 올해 입찰 종료 근거(bid_closed·409 basis) → { cd, date } | null. 모르는 코드는 버린다(화면이 근거를 지어내지 않는다).
  const BASIS_CD = { NOTICE_CLOSED: 1, NOTICE_NO_BID: 1, CONTRACT_DECIDED: 1 };
  kbb.closedOf = function (b) {
    if (!b || typeof b !== 'object' || !Object.prototype.hasOwnProperty.call(BASIS_CD, b.basis_cd)) return null;
    const s = String(b.basis_date == null ? '' : b.basis_date).slice(0, 10);
    return { cd: b.basis_cd, date: isDay(s) ? s : '' };
  };
  // 근거 문구는 고정 문장만(서버 글을 화면에 내보이지 않는다 — 코드·날짜만 쓴다).
  kbb.basisText = function (b) {
    if (!b) return '';
    const dt = b.date ? b.date + ' ' : '';
    if (b.cd === 'NOTICE_NO_BID') return '입찰 공고 현황 ' + dt + '입찰 없음';
    if (b.cd === 'CONTRACT_DECIDED') return '금고 약정 ' + dt + '시작 약정이 이미 정해져 있음';
    return '입찰 공고 현황 ' + dt + '공고 종료';
  };
  // 검색 단계 미리 주의(서버 409와 같은 규칙, backend-dev a265a2ad 3-11): /notice-rounds/current(noticerec.snap) 항목이 올해 판정이고 CLOSED·NO_BID(또는 round_closed)이면 공고 종료·입찰 없음,
  // 039 요약에 시작 전 약정(term_from이 오늘 뒤)이 있으면 약정 확정. 없으면 null. snap = { byId }.
  // 시작 전 약정 줄: sum.lines_next(서버가 곧 추가할 시작 전 줄 배열, 없으면 무시) + 기존 sum.lines_now의 미래 시작 줄(호환). 시작일 빠른 순(날짜 없는 줄은 뒤).
  kbb.nextLines = function (sum, today) {
    const t = isoOf(today), out = [];
    if (sum && Array.isArray(sum.lines_next)) sum.lines_next.forEach(function (l) { const f = l && kbb.normDate(l.term_from); if (l && (!f || f > t)) out.push(l); });
    if (sum && Array.isArray(sum.lines_now)) sum.lines_now.forEach(function (l) { const f = l && kbb.normDate(l.term_from); if (f && f > t) out.push(l); });
    const key = function (l) { return kbb.normDate(l.term_from) || '9999-99-99'; };
    return out.sort(function (a, b) { return key(a) < key(b) ? -1 : (key(a) > key(b) ? 1 : 0); });
  };
  kbb.closedBasis = function (id, snap, today, sum) {
    const t = isoOf(today), ty = t.slice(0, 4), it = snap && snap.byId ? snap.byId[id] : null;
    if (it && String(it.handled_at || '').slice(0, 4) === ty && (it.status_cd === 'CLOSED' || it.status_cd === 'NO_BID' || it.round_closed === true)) {
      const s = String(it.handled_at).slice(0, 10);
      return { cd: it.status_cd === 'NO_BID' || it.close_reason_cd === 'NO_BID' ? 'NOTICE_NO_BID' : 'NOTICE_CLOSED', date: isDay(s) ? s : '' };
    }
    const fut = kbb.nextLines(sum, today).filter(function (l) { return kbb.normDate(l.term_from); })[0];
    return fut ? { cd: 'CONTRACT_DECIDED', date: kbb.normDate(fut.term_from) } : null;
  };
  // 고른 구분까지 본 막음 근거. 수의계약(RETAIN_PRIVATE·NEW_PRIVATE)이면 '입찰 없음' 근거만 빼고, '공고 종료'·'약정 확정'은 그대로 막는다(서버 BidTargetService closedCheck와 같은 규칙).
  kbb.closedBasisFor = function (b, tag) {
    if (b && b.cd === 'NOTICE_NO_BID' && kbb.isPrivate(tag)) return null;
    return b || null;
  };
  // 화면만 아는 근거(서버가 막지 않는다 — 주의만): 행안부 금고지정에 이미 시작 전 약정이 따로 있거나, 기관 자료의 다음 입찰 예정이 올해 뒤로 넘어간 경우. → { year, src } | null
  kbb.SCREEN_SRC = { lofin: '행안부 금고지정', inst: '기관 자료' };
  kbb.screenNote = function (rec, o) {
    o = o || {};
    if (!rec) return null;
    const t = isoOf(o.today), ty = Number(t.slice(0, 4));
    const fut = dash.lofinLines(rec, o.lofin, o.today).filter(function (l) { const s = kbb.normDate(l.start); return s && s > t && kbb.normDate(l.end); })[0];
    if (fut) return { year: Number(kbb.normDate(fut.end).slice(0, 4)), src: 'lofin' };
    const it = dash.itemForRec(rec, o.today), bd = it && !it.unknown && !it.notice ? kbb.normDate(it.date) : '';
    if (bd && Number(bd.slice(0, 4)) > ty) return { year: Number(bd.slice(0, 4)), src: 'inst' };
    return null;
  };
  kbb.screenNoteText = function (n) { return n ? '다음 입찰 예정이 이미 다음 회차(' + n.year + ')로 넘어갔습니다(근거: ' + kbb.SCREEN_SRC[n.src] + '). 올해 목표로 넣기 전에 확인하세요.' : ''; };
  kbb.screenRowTitle = function (n) { const l = n ? kbb.SCREEN_SRC[n.src] : ''; return n ? l + josaRo(l) + '는 다음 회차(' + n.year + ')로 넘어갔습니다 — 입찰 공고 현황에서 확인하세요' : ''; };
  kbb.dueHtml = function (d) {
    const n = d.days;
    switch (d.kind) {
      case 'fixed': return '<b class="hb-dd' + (n <= kbb.DEADLINE_SOON ? ' hot' : '') + '">' + dText(n) + '</b><span class="hb-q">마감</span>';
      case 'closed': return '<b class="hb-dd tx">마감 지남</b>';
      case 'open': return '<b class="hb-dd tx">공고 중</b><span class="hb-q">마감 미상</span>';
      case 'over': return '<b class="hb-dd est">D+' + n + '</b><span class="hb-q">' + (d.est ? '추정 지남' : '지남') + '</span>';
      case 'plan': return '<b class="hb-dd">' + dText(n) + '</b><span class="hb-q">공고일</span>';
      case 'est': return '<b class="hb-dd est">' + dText(n) + '</b><span class="hb-q">추정</span>';
      default: return '<b class="hb-dd est tx">미상</b>';
    }
  };
  // 관심 줄 '공고·다음 협약 종료' 칸의 상태(design 11-25 6-1 순위 0~7). r.due는 goalRow가 이미 계산(dueOf). snap = noticerec.snap()(null이면 공고 자료를 못 받은 것 → 판정 안 함, 6-5).
  // → { rank, kind, judged, … }. 기록 종료(6)는 올해 처리한 CLOSED·NO_BID만(closedBasis) — 공고 중보다 먼저.
  kbb.watchState = function (r, snap, today) {
    const nd = r.nextDate || '', plain = { rank: nd ? 5 : 7, kind: nd ? 'next' : 'unk', judged: !!snap };
    if (!snap) return plain;
    const d = r.due || { kind: 'unk' }, end = r.id ? kbb.closedBasis(r.id, snap, today, null) : null;
    if (end) return { rank: 6, kind: 'end', judged: true, cd: end.cd, date: end.date };
    if (d.kind === 'fixed') return { rank: 0, kind: 'fixed', judged: true, days: d.days, from: d.from || '', to: d.to || '' };
    if (d.kind === 'open') return { rank: 1, kind: 'open', judged: true, from: d.from || '' };
    if (d.kind === 'closed') return { rank: 2, kind: 'closed', judged: true, from: d.from || '', to: d.to || '' };
    if (d.kind === 'over') {
      const rv = r.rec ? logic.recordView(r.rec, snap, isoOf(today)) : { view: 'pending', item: null }, base = { judged: true, days: d.days, est: !!d.est, date: d.date || '' };
      if (rv.view === 'delayed') return Object.assign({ rank: 4, kind: 'delayed' }, base);
      if (rv.item && rv.item.status_cd === 'IN_PROGRESS') return { rank: 1, kind: 'open', judged: true, from: '', rec: true };   // 사람이 '공고 진행 중'으로 기록한 경과 줄
      return Object.assign({ rank: 3, kind: 'check' }, base);
    }
    return plain;
  };
  // 관심 줄 칸 한 개 → { html, attr(title 속성, 없으면 '') }. wst가 없거나 판정 안 한 줄·순위 7은 예전 모양 그대로(5는 공고 자료를 받았을 때만 sr 문장 하나 더).
  // 보이는 값은 aria-hidden으로 감싸고 같은 뜻의 sr-only 문장 하나만 읽힌다. 협약 종료 날짜는 공고 중 줄(0~2)에서 '· 2027-12'로 함께 보이고, 3·4·6은 sr·title에만(팀 결정 11-25).
  const UNK_NEXT = '다음 일정 모름 — 기관 정보에 새 협약 기간을 넣어 주세요';
  kbb.watchDueCell = function (r) {
    const nd = r.nextDate || '', ym = esc(nd.slice(0, 7)), src = nd && r.next ? (kbb.NEXT_SRC[r.next.src] || '') : '';
    const legacy = nd
      ? '<b class="hb-nx">' + ym + '</b><span class="hb-q">' + esc(src) + '</span>'
      : '<span class="mut" title="' + esc(UNK_NEXT) + '">일정 모름</span><span class="sr-only">' + esc(UNK_NEXT) + '</span>';
    const w = r.wst;
    if (!w || !w.judged || w.rank === 7) return { html: legacy, attr: '' };
    if (w.rank === 5) return { html: legacy + '<span class="sr-only">입찰 공고 현황에 이 기관의 공고는 아직 없음</span>', attr: '' };
    const day = function (s) { return esc(String(s || '').slice(0, 10)); }, raw = function (s) { return String(s || '').slice(0, 10); };
    const n = Number(w.days) || 0;
    let big = '', sub = '', vis = nd ? '<span class="hb-q">· ' + ym + '</span>' : '', sr = '', tip = '';
    if (w.kind === 'fixed') {
      big = '<b class="hb-dd tx">공고 중</b>'; sub = '<span class="hb-q' + (n <= kbb.DEADLINE_SOON ? ' hot' : '') + '">마감 ' + dText(n) + '</span>';
      sr = '공고 중, ' + (w.to ? '접수 마감 ' + day(w.to) + '(' + (n === 0 ? '오늘 마감' : n + '일 남음') + ')' : '접수 마감까지 ' + n + '일');
      tip = [w.from ? '공고 ' + raw(w.from) : '', w.to ? '접수 마감 ' + raw(w.to) : ''].filter(Boolean).join(' · ');
    } else if (w.kind === 'open') {
      big = '<b class="hb-dd tx">공고 중</b>'; sub = '<span class="hb-q">마감 미상</span>';
      sr = w.rec ? '공고 중(공고 진행 중으로 기록됨), 접수 마감일 미확인' : '공고 중, 접수 마감일 미확인';
      tip = w.rec ? '공고 진행 중으로 기록됨' : (w.from ? '공고 ' + raw(w.from) : '');
    } else if (w.kind === 'closed') {
      big = '<b class="hb-dd tx">마감 지남</b>'; sub = '<span class="hb-q">결과 대기</span>';
      sr = '공고 접수 마감 지남, 선정 결과 대기'; tip = w.to ? '접수 마감 ' + raw(w.to) : '';
    } else if (w.kind === 'check') {
      vis = ''; big = '<b class="hb-dd est">D+' + n + '</b>'; sub = '<span class="hb-q chk">확인 필요</span>';
      sr = (w.est ? '추정 공고 예정 ' + esc(String(w.date).slice(0, 7)) : '공고 예정일 ' + day(w.date)) + '에서 ' + n + '일이 지났지만 공고가 났는지 아직 기록되지 않음';
      tip = '예정일이 지났지만 공고가 났는지 아직 아무도 기록하지 않았습니다. 입찰 공고 현황 [공고 예정일 경과]에서 확인해 기록합니다.';
    } else if (w.kind === 'delayed') {
      vis = ''; big = '<b class="hb-dd est">D+' + n + '</b>'; sub = '<span class="hb-q">공고 지연</span>';
      sr = '공고 예정일이 ' + n + '일 지났고 공고 지연으로 기록됨'; tip = '공고 지연으로 기록됨';
    } else {   // end
      vis = ''; big = '<b class="hb-dd tx end">' + (w.cd === 'NOTICE_NO_BID' ? '입찰 없음' : '공고 끝남') + '</b>';
      sr = '입찰 공고 현황에 ' + (w.cd === 'NOTICE_NO_BID' ? '입찰 없음' : '공고 끝남') + '으로 기록됨'; tip = kbb.basisText({ cd: w.cd, date: w.date });
    }
    const nxSr = nd ? '. 다음 협약 종료 ' + ym + (src ? '(' + esc(src) + ')' : '') : '';
    const title = [tip, nd ? '다음 협약 종료 ' + nd.slice(0, 7) + (src ? ' ' + src : '') : ''].filter(Boolean).join(' · ');
    return { html: '<span aria-hidden="true">' + big + sub + vis + '</span><span class="sr-only">' + sr + nxSr + '</span>', attr: title ? ' title="' + esc(title) + '"' : '' };
  };
  // 현 금고 은행. sum = 039 요약({kb_now,last_kb_year,lines_now:[{rank_cd,bank_name,term_to}]}). 줄이 없으면 행안부 금고지정 → 레코드 bank 칸 → 확인 안 됨.
  kbb.bankInfo = function (sum, rec, o) {
    o = o || {};
    const lines = sum && Array.isArray(sum.lines_now) ? sum.lines_now : [];
    if (lines.length) {
      const p = lines.filter(function (l) { return l && (l.rank_cd === 'FIRST' || l.rank_cd === 'SINGLE'); })[0] || lines[0];
      return { name: String(p.bank_name || ''), rank: RANK_TEXT[p.rank_cd] || '', more: lines.length - 1, kb: /국민/.test(p.bank_name || ''), end: kbb.normDate(p.term_to), unknown: false };
    }
    const lo = dash.lofinLines(rec, o.lofin, o.today).filter(function (l) { return !l.expired; });
    if (lo.length) return { name: lo[0].bank, rank: RANK_TEXT[lo[0].cmp] || '', more: 0, kb: /국민/.test(lo[0].bank), end: kbb.normDate(lo[0].end), unknown: false };
    if (rec && String(rec.bank || '').trim()) return { name: String(rec.bank), rank: '', more: 0, kb: /국민/.test(rec.bank), end: '', unknown: false };
    return { name: '', rank: '', more: 0, kb: false, end: '', unknown: true };
  };
  kbb.bankCellHtml = function (b) {
    if (b.unknown) return '<td class="hb-bank mut">확인 안 됨</td>';
    return '<td class="hb-bank">' + esc(b.name) + (b.rank ? '<span class="r">' + esc(b.rank) + '</span>' : '') + (b.more ? '<span class="r">외 ' + b.more + '</span>' : '') + '</td>';
  };
  // /bank-contracts/summary의 직접 입력 금고 약정 → kbboard의 endOpts().direct({ 'region|name': 'YYYY-MM-DD' }). 국민은행 줄의 term_to만 쓴다.
  kbb.directEnds = function (sumById, byInst) {
    const out = {};
    Object.keys(sumById || {}).forEach(function (id) {
      const rec = byInst && byInst[id], s = sumById[id];
      if (!rec || !s || !Array.isArray(s.lines_now)) return;
      const kb = s.lines_now.filter(function (l) { return l && /국민/.test(l.bank_name || '') && kbb.normDate(l.term_to); })[0];
      if (kb) out[logic.instKey(rec)] = kbb.normDate(kb.term_to);
    });
    return out;
  };

  // 목표(또는 목표 밖 제안 준비) 한 줄의 모델. t = /bid-targets 항목 모양 { institution_id, institution_name, region_code, target_no, rev_no, target_year, tag_cd, tag_name, memo, … }.
  // ctx = { byInst:{id→rec}, sumById, today:Date, verified, lofin, entries:{id→prepEntry}, prepOk, delayDays, actOf(rec)→act, snap(noticerec.snap — 목표 밖 줄의 올해 입찰 종료 근거), year(보고 있는 목표 연도 — 올해가 아니면 목표 밖 줄의 closed는 null, 없으면 거르지 않음) }
  kbb.goalRow = function (t, ctx, out) {
    const id = String(t.institution_id || t.institutionId || '');
    const rec = (ctx.byInst && ctx.byInst[id]) || null;
    const it = rec ? dash.itemForRec(rec, ctx.today) : null;
    const sum = t.bank && typeof t.bank === 'object' ? t.bank : ((ctx.sumById && ctx.sumById[id]) || null);
    const due = kbb.dueOf(it), e = ctx.entries && ctx.entries[id], stage = e ? e.stage : -1, key = rec ? logic.instKey(rec) : '';
    const ty = ctx.today instanceof Date ? ctx.today.getFullYear() : logic.todayDate().getFullYear();   // '예전' = 올해보다 앞선 해
    const lastKb = kbb.formerKbYear(sum, ty);
    const r = { id: id, key: key, fkey: key || ('id:' + id), rec: rec, it: it, out: !!out, name: (rec && rec.name) || String(t.institution_name || '') || id,   // 기관 자료(지자체 목록)에 없는 기관(공공기관·조달 등)도 서버가 준 이름으로, 이름도 없으면 id로 줄을 낸다(11-25 지도 ♥ 보고)
      regionName: dash.regionName((rec && rec.region) || t.region_code || ''),
      targetNo: t.target_no, revNo: t.rev_no, targetYear: t.target_year, tagCd: t.tag_cd || '', tagName: t.tag_name || kbb.TAG[t.tag_cd] || '', aimCd: t.aim_rank_cd || '', aimName: t.aim_rank_name || '', aimMode: t.aim_mode === 'DIRECT' || t.aim_mode === 'APPROVAL' ? t.aim_mode : '',
      memo: String(t.memo || ''), ownerEmpNo: t.owner_emp_no || '', editorName: String(t.editor_name || ''), firstEditor: String(t.first_editor_name || ''),
      savedAt: String(t.saved_at || ''), empVerified: t.emp_verified === true, canCancel: !!t.can_cancel,
      due: due, bank: kbb.bankInfo(sum, rec, { lofin: ctx.lofin, today: ctx.today }), kbAny: kbb.hasKbLine(sum),
      prevYear: lastKb,   // 올해 이후(미래 약정 포함)는 칩이 붙지 않는다. NaN도 0(formerKbYear)
      stage: stage, stageLabel: stage >= 0 ? kbb.stageName(stage) : '', sub: (e && e.sub) || '', rank: e && typeof e.rank === 'number' ? e.rank : -1, appr: !!(e && e.cd === 'APPROVAL_PENDING'), endKind: '', unk: '',
      act: stage >= 0 ? 'open' : (rec && ctx.actOf ? ctx.actOf(rec) : ''), late: null, hold: null,
      kind: t.kind_cd === 'WATCH' ? 'WATCH' : 'GOAL', closed: out ? (!(Number(ctx.year) > 0) || Number(ctx.year) === ty ? kbb.closedBasis(id, ctx.snap, ctx.today, sum) : null) : kbb.closedOf(t.bid_closed), next: null, nextDate: '', movable: 0, note: null };
    // NEXT 105: 결재 중 잠금·자동 이월·달성 판정일·협약 개시일(서버 GET /bid-targets 항목 키). 목표 밖 줄(out)은 해당 없음. 상세(change_pending_info)는 쓰기 자격자에게만 온다.
    const pi = !out && t.change_pending_info && typeof t.change_pending_info === 'object' ? t.change_pending_info : null;
    r.ownerName = String(t.owner_name || ''); r.pend = !out && t.change_pending === true;
    r.pendInfo = r.pend && pi ? { reqId: pi.req_id, op: String(pi.op_cd || ''), by: String(pi.requested_by_name || ''), at: String(pi.created_at || '') } : null;
    r.carried = !out && t.carried === true; r.carryBasis = String(t.carry_basis_cd || ''); r.carryFromYear = 0;   // 응답이 원천 연도를 주지 않는다(백엔드 이관)
    r.judgeFrom = kbb.normDate(t.judge_from); r.judgeAssumed = t.judge_from_assumed === true; r.termStart = kbb.normDate(t.term_start); r.termRevNo = Number(t.term_rev_no) || 0;
    if (r.kind === 'WATCH') {   // 관심 기관: 연도 없음. 다음 협약 종료(출처 순서는 nextEnd)와 [목표로 옮기기] 조건
      r.targetYear = null;
      r.next = kbb.nextEnd(rec, t.next_term_to, { lofin: ctx.lofin, today: ctx.today });
      r.nextDate = r.next.date;
      r.movable = kbb.moveYear(r.nextDate, ctx.years);
      r.wst = kbb.watchState(r, ctx.snap, ctx.today);   // 공고·다음 협약 종료 칸의 상태(design 11-25). ctx.snap이 없으면 judged:false
    } else if (!out && !r.closed && due.kind === 'over') r.note = kbb.screenNote(rec, { lofin: ctx.lofin, today: ctx.today });   // 화면만 아는 근거 — 줄 title에만
    if (ctx.prepOk) {
      // 지연 = 확정 마감이 기준일 안인데 제안서 작성 전. 추정일만 있으면 판정 보류(규격 6-A).
      const dl = ctx.delayDays || kbb.DELAY_DEFAULT, writing = r.rank === 4 || (r.stage >= 2 && r.stage < 5);   // 제안서 작성 단계(옛 4)·제출 이후 칸은 지연이 아니다
      if (due.kind === 'fixed') { r.late = due.days <= dl && !writing; r.hold = false; }
      else {
        r.late = false;
        r.hold = !writing && (due.kind === 'over' || due.kind === 'open' || ((due.kind === 'est' || due.kind === 'plan') && due.days <= dl));
      }
      if (r.closed || r.kind === 'WATCH') { r.late = false; r.hold = false; }   // 올해 입찰이 끝난 줄·관심 기관은 지연도 보류도 아니다(규격 6-6)
    }
    return kbb.placeRow(r, ctx);
  };
  kbb.goalRows = function (targets, ctx) { return (targets || []).map(function (t) { return kbb.goalRow(t, ctx, false); }); };
  // 목표 밖에서 제안을 준비 중인 기관: prepRows 결과 중 목표에 없는 기관. taken = { institutionId: true }.
  kbb.outRows = function (prepRows, taken, ctx) {
    return (prepRows || []).filter(function (p) { return p.institutionId && !(taken && taken[String(p.institutionId)]); }).map(function (p) {
      return kbb.goalRow({ institution_id: p.institutionId, institution_name: p.name }, ctx, true);
    });
  };
  // 빈 상태 후보: 협약 1년 안 종료이면서 '국민은행 확정'·협약 예정이 아닌 곳, 이미 목표인 곳 제외(기획 이관 기본값 — 팀 결정 11-17).
  kbb.emptyCandidates = function (g, taken, verified) {
    const out = [];
    ((g && g.soon) || []).forEach(function (it) {
      const id = String(it.rec && it.rec.institutionId || '');
      if (!id || (taken && taken[id])) return;
      if (kbb.staysText(it.rec, verified)) return;
      out.push({ id: id, key: it.key, rec: it.rec, name: it.name, region: it.region, endDate: it.endDate || '' });
    });
    return out;
  };

  // 요약 띠 모델
  kbb.bankBars = function (rows) {
    const cnt = {}, order = [];
    let unk = 0;
    (rows || []).forEach(function (r) {
      if (r.bank.unknown) { unk += 1; return; }
      if (!Object.prototype.hasOwnProperty.call(cnt, r.bank.name)) { cnt[r.bank.name] = 0; order.push(r.bank.name); }
      cnt[r.bank.name] += 1;
    });
    let list = order.map(function (k) { return { label: k, n: cnt[k], kb: /국민/.test(k) }; });
    list.sort(function (a, b) { return (Number(b.kb) - Number(a.kb)) || (b.n - a.n) || (a.label < b.label ? -1 : (a.label > b.label ? 1 : 0)); });
    if (list.length > 3) { const rest = list.slice(3).reduce(function (s, x) { return s + x.n; }, 0); list = list.slice(0, 3); list.push({ label: '그 밖', n: rest, kb: false }); }
    if (unk) list.push({ label: '확인 안 됨', n: unk, kb: false, unknown: true });
    return list;
  };
  // prepOk가 아니면(제안 진행 자료를 못 받음) 지연·보류는 null — 판정하지 않는다.
  kbb.bandModel = function (rows, o) {
    o = o || {};
    const b = { n: rows.length, retain: 0, retainPriv: 0, fresh: 0, freshPriv: 0, none: 0, soon: 0, delay: null, hold: null, delayDays: o.delayDays || kbb.DELAY_DEFAULT, bars: [] };
    rows.forEach(function (r) {
      const bo = kbb.baseOf(r.tagCd), pv = kbb.isPrivate(r.tagCd);   // 수의계약은 대상 묶음에 세고 따로도 센다. 옛 REGAIN은 신규
      if (bo === 'RETAIN') { b.retain += 1; if (pv) b.retainPriv += 1; } else if (bo === 'NEW') { b.fresh += 1; if (pv) b.freshPriv += 1; } else b.none += 1;
      if (!r.closed && r.due.kind === 'fixed' && r.due.days <= kbb.DEADLINE_SOON) b.soon += 1;
    });
    if (o.prepOk) { b.delay = rows.filter(function (r) { return r.late === true; }).length; b.hold = rows.filter(function (r) { return r.hold === true; }).length; }
    b.bars = kbb.bankBars(rows);
    return b;
  };
  // 준비 지연 칸 보조 줄: 제안 진행 자료를 못 받았을 때 이유를 가른다(qa 11-17 P2-1 — 오류와 권한 없음을 같은 말로 하지 않는다).
  kbb.BAND_MSG = {
    none: '목표 기관을 넣으면 셉니다',
    banks0: '목표 기관을 넣으면 은행별로 셉니다',
    noPrep: '제안 진행 자료가 없어 판정하지 않습니다',
    denied: '이 계정은 제안 진행을 볼 수 없어 판정하지 않습니다',
    login: '로그인이 필요해 판정하지 않습니다',
    error: '제안 진행 자료를 불러오지 못해 판정하지 않습니다' };
  // 제안 진행 자료를 못 받은 이유 한 줄(띠 '준비 지연' 칸과 '제안 진행' 줄이 같은 말을 쓴다).
  kbb.prepWhy = function (prep, code) {
    const M = kbb.BAND_MSG;
    if (prep === 'denied') return Number(code) === 401 ? M.login : M.denied;
    return prep === 'error' ? M.error : M.noPrep;
  };
  // v = { year, loaded(목표 기관을 받았는가), prep('denied'|'error'|그 밖(없음·받는 중·서버 없음)), prepCode }. 받기 전에는 값 자리에 '—'.
  kbb.bandHtml = function (b, v) {
    const dash2 = '—', y = esc(v.year), ld = !!v.loaded;
    if (v.loading) {   // 이름표는 진짜 글자, 값 자리만 막대(규격 6절 ②: .hb-k ×4 — 로딩 중 '—'로 오독되지 않게)
      const ls = [y + ' 목표 기관', '접수 마감 ' + kbb.DEADLINE_SOON + '일 안', '준비 지연', '목표 기관의 현 금고 은행'];
      return ls.map(function (l, i) { return '<div class="hb-k"><span class="l">' + l + '</span>' + skel.bandV() + skel.bandS(i) + '</div>'; }).join('');
    }
    const big = function (n, hot) { return '<span class="v' + (hot && n > 0 ? ' hot' : '') + '">' + n + '<span>곳</span></span>'; };
    const k1 = '<div class="hb-k"><span class="l">' + y + ' 목표 기관</span>' + (ld ? big(b.n, false) : '<span class="v">' + dash2 + '</span>') +
      '<span class="s">' + (ld ? '<span class="nw">재유치 <b>' + b.retain + '</b>' + (b.retainPriv > 0 ? ' (수의계약 <b>' + b.retainPriv + '</b>)' : '') + '</span> · <span class="nw">신규 <b>' + b.fresh + '</b>' + (b.freshPriv > 0 ? ' (수의계약 <b>' + b.freshPriv + '</b>)' : '') + '</span>' + (b.none > 0 ? ' · <span class="nw">미정 <b>' + b.none + '</b></span>' : '') : '&nbsp;') + '</span></div>';
    const k2 = '<div class="hb-k"><span class="l">접수 마감 ' + kbb.DEADLINE_SOON + '일 안</span>' + (ld ? big(b.soon, true) : '<span class="v">' + dash2 + '</span>') +
      '<span class="s">공고로 확정된 마감일만 셉니다</span></div>';
    const M = kbb.BAND_MSG, none = ld && b.n === 0;
    let v3;
    if (!ld || none || b.delay === null) v3 = '<span class="v">' + dash2 + '</span>';
    else v3 = b.delay > 0 ? big(b.delay, true) : '<span class="v">없음</span>';
    const why3 = kbb.prepWhy(v.prep, v.prepCode);
    const s3 = !ld ? '&nbsp;' : (none ? M.none : (b.delay === null ? why3
      : '마감 ' + b.delayDays + '일 안인데 제안서 작성 전' + (b.hold ? '<br>판정 보류 <b>' + b.hold + '</b>곳 — 마감일이 확정되지 않은 곳' : '')));
    const k3 = '<div class="hb-k"><span class="l">준비 지연</span>' + v3 + '<span class="s">' + s3 + '</span></div>';
    let k4 = '<div class="hb-k"><span class="l">목표 기관의 현 금고 은행</span>';
    if (!ld || !b.bars.length) k4 += '<span class="v">' + dash2 + '</span>' + (ld ? '<span class="s">' + M.banks0 + '</span>' : '');
    else {
      const max = b.bars.reduce(function (m, x) { return Math.max(m, x.n); }, 1);
      // 4줄 이상이면 2단 격자(띠가 커져 아래 구획이 화면 밖으로 밀리지 않게 — design 11-17 P2-2). 빈 막대 칸은 읽지 않고, 숫자 뒤에 '곳'을 읽기용으로 붙인다.
      k4 += '<dl class="hb-bk' + (b.bars.length > 3 ? ' two' : '') + '">' + b.bars.map(function (x) {
        return '<dt>' + esc(String(x.label).replace(/은행$/, '')) + '</dt><dd class="tr" aria-hidden="true"><span class="bar' + (x.kb ? ' k' : '') + '" style="width:' + Math.round(x.n / max * 100) + '%"></span></dd><dd class="ct"><b>' + x.n + '</b><span class="sr-only">곳</span></dd>';
      }).join('') + '</dl>';
    }
    return k1 + k2 + k3 + k4 + '</div>';
  };
  // 요약 띠 둘째 줄 '제안 진행'(규격 6-3). counts = kbb.stageCounts(표 줄 모델), o = { ok(제안 진행 자료를 받았는가), active(눌린 단계 0~4, 없으면 -1), why(받지 못한 이유 글), nOut(목표 밖 줄 수), outCounts(그 줄들의 단계별 수) }.
  // 0곳 단계는 disabled, 받지 못했으면 다섯 칸 모두 disabled·수 자리 '—'. 막대 폭 --p는 0~1 숫자만(마크업에서 숫자로 만든다).
  // o 추가: sub({approval:n} 제안 준비 보조 숫자), end({drop,stop,nobid,rows} — null이면 '—', 끝난 건 단추 .hb-fin), unplaced(어느 칸에도 못 넣은 줄 수), active는 0~5(5=끝난 건)
  kbb.stagesHtml = function (counts, o) {
    o = o || {};
    const c = counts || [0, 0, 0, 0, 0], max = Math.max.apply(null, c.concat([0]));
    const nOut = o.ok ? Math.max(0, Number(o.nOut) || 0) : 0, oc = o.outCounts || [], subs = o.sub || {};   // 목표 밖 줄 수(자료를 못 받았으면 0 — 오류 문장만 둔다)
    const btns = dash.STAGES.map(function (s, i) {
      const n = Number(c[i]) || 0, on = o.ok && o.active === i, nm = esc(s.label), no = nOut > 0 ? Number(oc[i]) || 0 : 0;
      const head = '<span class="no">' + (i + 1) + '</span><span class="nm">' + nm + '</span>';
      if (!o.ok) return '<button type="button" class="hb-sb" data-stage="' + i + '" disabled>' + head + '<span class="ct">—</span></button>';
      const p = max > 0 ? Math.round(n / max * 100) / 100 : 0, m = s.sub ? Number(subs[s.sub]) || 0 : 0;
      return '<button type="button" class="hb-sb" data-stage="' + i + '" aria-pressed="' + (on ? 'true' : 'false') + '"' + (n === 0 ? ' disabled' : '') + ' style="--p:' + p + '"' +
        ' aria-label="' + nm + ' ' + n + '곳' + (no > 0 ? '(그 밖의 준비 기관 ' + no + '곳)' : '') + (m > 0 ? ', 그중 사전준비 승인 대기 ' + m + '곳' : '') + ' — ' + (on ? '표가 이 단계로 거른 상태' : '표를 이 단계로 거르기') + '">' +
        head + (m > 0 ? '<span class="sub">승인 대기 ' + m + '</span>' : '') + '<span class="ct">' + n + '</span></button>';
    }).join('');
    let endBtn = '';
    if (o.ok && o.end) {
      const e = o.end, on5 = o.active === 5, parts = [['탈락', '은', e.drop], ['중단', '은', e.stop], ['입찰 없음(타행 유지)', '', e.nobid]];
      if (Number(e.unsigned) > 0) parts.push(['협약 무산', '은', e.unsigned]);   // 없으면 보이지 않는다(12-13)
      const bd = parts.map(function (x) { return x[0] + ' ' + (x[2] == null ? '—' : x[2]); }).join(' · ');
      const known = parts.every(function (x) { return x[2] != null; }), total = parts.reduce(function (a, x) { return a + (Number(x[2]) || 0); }, 0);
      const rd = parts.map(function (x) { return x[2] == null ? x[0] + x[1] + ' 아직 셀 수 없음' : x[0] + ' ' + x[2] + '곳'; }).join(', ');
      const off = !(Number(e.rows) > 0) && !on5;   // 거를 줄이 없으면 누르지 못한다(1차에도 '—'만 있고 줄이 없을 수 있다)
      endBtn = '<button type="button" class="hb-fin" data-stage="5"' + (off ? ' aria-disabled="true"' : ' aria-pressed="' + (on5 ? 'true' : 'false') + '"') +
        ' aria-label="끝난 건' + (known ? ' ' + total + '곳' : '') + ': ' + rd + (off ? '' : ' — ' + (on5 ? '표가 끝난 건으로 거른 상태' : '표를 끝난 건으로 거르기')) + '">' +
        '<span class="nm">끝난 건</span>' + (known ? '<span class="ct">' + total + '</span>' : '') + '<span class="bd">' + bd + '</span></button>';
    }
    const inc = nOut > 0 ? '그 밖의 제안서 준비 중인 기관 ' + nOut + '곳 포함' : '';
    const notes = [];
    if (!o.ok) { if (o.why) notes.push('<span class="note">' + esc(o.why) + '</span>'); }
    const ft = notes.length || endBtn ? '<div class="ft"><div class="notes">' + notes.join('') + '</div>' + endBtn + '</div>' : '';
    return '<div class="hb-stgs" role="group" aria-label="제안 진행 단계' + (inc ? ', ' + inc : '') + '"><span class="l">제안 진행</span>' + btns + ft + '</div>';
  };

  // 표 행(규격 6-C). r = goalRow 결과, o = { canEdit }
  const CHEV = '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 3l2.5 2.5L6.5 3"/></svg>';
  const NONE_CHIP = '<span aria-hidden="true">-</span><span class="sr-only">정하지 않음</span>';   // 구분·금고 방식이 비었을 때 칩 글자('-' 눈, '정하지 않음' 낭독)
  function tagCellHtml(r, o) {
    if (r.out) {
      return '<td>' + (o.canEdit ? '<button type="button" class="hb-tag add" data-act="add" data-inst="' + esc(r.id) + '" data-key="' + esc(r.fkey) + '" aria-label="' + esc(r.name) + ' 목표에 넣기">목표에 넣기</button>'
        : '<span class="hb-tag ro">목표 아님</span>') + '</td>';
    }
    if (r.pend) return tc.pendCellHtml(r, { canEdit: o.canEdit });   // 결재 중: 구분 칩·메뉴 대신 잠금 칩(NEXT 105 6-2)
    const canChip = o.canEdit && (typeof o.canTag !== 'function' || o.canTag(r));   // 구분을 고칠 수 없는 줄(지난해 목표·바로 반영 아님)은 빈 메뉴 대신 읽기 전용 칩(qa P2-3)
    const dr = canChip && o.drafts && r.kind !== 'WATCH' ? tc.draftOf(o.drafts, r) : null;
    const dv = dr && dr.tagCd !== r.tagCd ? dr : null;   // 저장 전 '바뀔 구분'
    const nm = dv ? esc(dv.tagName) : (esc(r.tagName || r.tagCd) || NONE_CHIP);
    // 넣은 사람·고친 사람·메모는 서버 글 — 전부 이스케이프. 사번 확인 안 된 기록은 '확인됨'처럼 보이지 않게 '사번 자기신고'를 밝힌다.
    // 목표 표 구분 칸은 128px(사용자 11-27)이라 꼬리표(바뀜·이월·되찾기)를 글자로 달지 않는다 — 같은 정보는 title·sr 문장으로만 남긴다. 관심 표(WATCH)는 예전 모양 그대로.
    const goalRow = r.kind !== 'WATCH';
    const formerOn = (!r.tagCd || kbb.baseOf(r.tagCd) === 'NEW') && r.prevYear;   // 신규(수의계약·옛 REGAIN 포함) 또는 구분 미정 + 예전 국민은행 금고 이력
    const prevOn = formerOn && !r.carried;
    const formerTxt = r.prevYear ? '예전 국민은행 금고(마지막 ' + r.prevYear + '년)' : '';
    const tip = [r.memo ? '메모: ' + r.memo : '', r.firstEditor ? '넣은 사람 ' + r.firstEditor : '',
      r.editorName ? '마지막 고침 ' + r.editorName + (r.empVerified ? '' : '(사번 자기신고)') + (r.savedAt ? ' ' + r.savedAt.slice(0, 16).replace('T', ' ') : '') : ''].concat(tc.rowTips(r))
      .concat(goalRow && dv ? ['저장 전입니다. 지금 저장된 구분은 ' + (r.tagName || r.tagCd || '정하지 않음')] : [])
      .concat(goalRow && prevOn ? [formerTxt] : []).filter(Boolean).join(' · ');
    const prev = goalRow ? '' : (formerOn ? (r.carried ? '' : '<span class="hb-q hb-prev" title="' + esc(formerTxt) + '" aria-hidden="true">옛 KB</span>') + (r.carried ? '' : '<span class="sr-only"> ' + esc(formerTxt) + '</span>') : '');   // 이월 줄은 rowTips 문장이 같은 말을 읽어 준다(두 번 읽지 않게)
    const chip = canChip
      ? '<button type="button" class="hb-tag' + (dv ? ' draft' : '') + '" data-act="tag" data-inst="' + esc(r.id) + '" data-key="' + esc(r.fkey) + '" aria-haspopup="menu" aria-expanded="false"><span class="sr-only">' + (dv ? '바뀔 구분: ' : '구분: ') + '</span>' + nm + CHEV + '</button>'
      : '<span class="hb-tag ro"><span class="sr-only">구분: </span>' + nm + '</span>';
    const dtail = dv && !goalRow ? '<span class="hb-q hb-dft">바뀜</span><span class="sr-only">. 저장 전입니다. 지금 저장된 구분은 ' + (esc(r.tagName || r.tagCd) || '정하지 않음') + '</span>' : '';
    return '<td class="tag"' + (tip ? ' title="' + esc(tip) + '"' : '') + '>' + chip + dtail + (r.carried && !goalRow ? '<span class="hb-q">이월</span>' : '') + prev + (tip ? '<span class="sr-only">. ' + esc(tip) + '</span>' : '') + '</td>';
  }
  kbb.tagCellHtml = tagCellHtml;
  // 금고 방식 칸(NEXT 114): 목표 줄 '구분' 바로 오른쪽. 값 1금고·2금고·단수금고·주거래, 비면 '-'. 관심 기관 표에는 이 칸이 없다.
  // 고르기는 구분 칩과 같다 — 메뉴에서 고르면 저장 전 대기(.draft 점선)에 담고 띠 [수정하기]로 저장. 칸이 좁아(92px) '바뀜' 꼬리표 대신 점선 + 낭독문 + title로 알린다.
  // 고를 수 있는 줄: 서버 aim_mode가 DIRECT(APPROVAL = 지난해 목표 → 읽기 전용 칩) + o.canAim(r)(지난해·일괄 수정 권한). 결재 중 줄·권한 없음도 읽기 전용.
  function aimCellHtml(r, o) {
    if (r.out) return '<td class="aim mut"><span aria-hidden="true">—</span><span class="sr-only">목표가 아니어서 금고 방식 없음</span></td>';
    const can = !r.pend && !!o.canEdit && r.aimMode === 'DIRECT' && (typeof o.canAim !== 'function' || o.canAim(r));
    const dr = can && o.drafts ? tc.draftOf(o.drafts, r) : null;
    const dv = dr && dr.aimCd !== undefined && String(dr.aimCd) !== String(r.aimCd || '') ? dr : null;
    const nm = esc(dv ? dv.aimName : (r.aimName || r.aimCd)) || NONE_CHIP;
    const chip = can
      ? '<button type="button" class="hb-tag' + (dv ? ' draft' : '') + '" data-act="aim" data-inst="' + esc(r.id) + '" data-key="' + esc(r.fkey) + '" aria-haspopup="menu" aria-expanded="false"><span class="sr-only">' + (dv ? '바뀔 금고 방식: ' : '금고 방식: ') + '</span>' + nm + CHEV + '</button>'
      : '<span class="hb-tag ro"><span class="sr-only">금고 방식: </span>' + nm + '</span>';
    const dtail = dv ? '<span class="sr-only">. 저장 전입니다. 지금 저장된 금고 방식은 ' + (esc(r.aimName || r.aimCd) || '정하지 않음') + '</span>' : '';
    return '<td class="aim"' + (dv ? ' title="저장 전 — 띠의 [수정하기]로 저장합니다"' : '') + '>' + chip + dtail + '</td>';
  }
  kbb.aimCellHtml = aimCellHtml;
  const END_TEXT = { nobid: ['입찰 없음', '끝난 건: 입찰 없음, 현 금고 타행 유지'], stop: ['중단', '끝난 건: 중단'], drop: ['탈락', '끝난 건: 탈락'], unsigned: ['협약 무산', '끝난 건: 협약 무산(선정 후 미체결)'] };
  const UNK_WHY = { kb: '입찰 없이 국민은행이 금고를 이어 갑니다 — 제안 기록이 없어 단계를 정하지 않았습니다.',
    bank: '입찰 없음으로 기록됐지만 현 금고 은행을 확인하지 못해 단계를 정하지 않았습니다.',
    closed: '입찰이 끝났지만 제안 기록이 없어 단계를 정할 수 없습니다.' };
  function stageCellHtml(r) {
    const late = r.late ? '<span class="hb-late">지연</span>' : '';
    if (r.stage === 5) {   // 끝난 건: 막대·지연 없이 칩 하나(실선 무채). 칸은 .hb-tt .hb-stg가 가운데
      const t = END_TEXT[r.endKind] || END_TEXT.nobid;
      return '<td><span class="hb-stg"><span class="wf-badge pp-cancel">' + t[0] + '</span><span class="sr-only">' + t[1] + '</span></span></td>';
    }
    if (r.stage >= 0) {
      const n = r.stage + 1;
      // 진행 기록 없는 '공고 전' 줄의 공고 쪽 글자: 4자 이하만, 지연 칩이 없을 때만 보인다(칸 이름과 같은 글자는 다시 쓰지 않는다). 그 밖은 title·sr-only(2줄째 폭이 모자람, design §7). r.sub = 서버 덧말('PT 완료'·'미협약')
      const wt = r.rank < 0 ? (r.act === 'later' ? '공고 전' : (ACT_WHY[r.act] || (r.act === 'wait' ? '확인 중…' : ''))) : '';
      const vis = !!wt && wt.length <= 4 && !late;
      const why = dash.CONFIRM_WHY[r.act] || (r.act === 'wait' ? '입찰 공고 현황을 확인하는 중입니다.' : wt);   // '확인 중…'만으로는 무엇을 확인하는지 모른다(DESIGN 106)
      const wv = r.sub ? '<span class="mut">' + esc(r.sub) + '</span>' : !wt ? '' : (vis ? (wt === r.stageLabel ? '' : '<span class="mut">' + esc(wt) + '</span>') : '<span class="sr-only">' + esc(why) + '</span>');
      const tt = wt && !vis ? ' title="' + esc(why) + '"' : '';
      return '<td><span class="hb-stg two"' + tt + '><span class="lb">' + esc(r.stageLabel) + '</span><span class="ln2"><span class="hb-pg" aria-hidden="true"><i style="width:' + (n * 20) + '%"></i></span><span class="n">' + n + '/5</span>' + late + wv + '</span></span></td>';
    }
    if (r.unk) { const w = UNK_WHY[r.unk] || ''; return '<td><span class="hb-stg" title="' + esc(w) + '"><span class="mut" aria-hidden="true">—</span><span class="sr-only">' + esc(w) + '</span></span></td>'; }
    let inner = r.act === 'later' ? '<span class="mut">공고 전</span>' : kbb.actHtml(r.act, { name: r.name, key: r.key });
    if (!inner) inner = '<span class="mut" aria-hidden="true">—</span><span class="sr-only">제안 진행 정보 없음</span>';
    return '<td><span class="hb-stg">' + inner + late + '</span></td>';
  }
  // 기관 이름 칸 title(design P2-1): 칸이 좁아 말줄임될 때 전체 이름을 보인다. 지역명이 없으면 기관명만.
  function nameTitle(r) { return ' title="' + esc((r.regionName ? r.regionName + ' ' : '') + r.name) + '"'; }
  kbb.goalRowHtml = function (r, o) {
    const rg = '<span class="rg">' + esc(r.regionName) + '</span>';
    const nm = r.rec
      ? '<button type="button" class="hb-nm" data-key="' + esc(r.key) + '" data-inst="' + esc(r.id) + '" aria-haspopup="dialog">' + rg + esc(r.name) + '</button>'
      : '<span class="hb-nm">' + rg + esc(r.name) + '</span>';
    // 마감까지 칸: 올해 입찰이 끝난 줄(서버 근거)은 '입찰 종료' muted 글자 + 근거(title·sr). 화면만 아는 근거는 판정을 바꾸지 않고 title만 더한다(규격 6-6).
    let due = kbb.dueHtml(r.due), dueAttr = '';
    if (r.closed) {
      const why = '근거: ' + kbb.basisText(r.closed);
      due = '<b class="hb-dd tx end">공고 종료</b><span class="sr-only">' + esc(why) + '</span>'; dueAttr = ' title="' + esc(why) + '"';
    } else if (r.note) { const tt = kbb.screenRowTitle(r.note); dueAttr = ' title="' + esc(tt) + '"'; due += '<span class="sr-only">' + esc(tt) + '</span>'; }
    // 줄 끝 단추·동작 칸은 없다(사용자 11-26) — 관심 기관으로·목표 기관에서 제외는 줄을 고르면 올라오는 하단 띠 단추로.
    return '<tr' + tc.rowClass(r, o) + '>' + (o.selCol ? tc.ckCellHtml(r, o) : '') + '<th scope="row"' + nameTitle(r) + '>' + nm + '</th>' + tagCellHtml(r, o) + aimCellHtml(r, o) + '<td' + dueAttr + '>' + due + '</td>' + kbb.bankCellHtml(r.bank) + stageCellHtml(r) + '</tr>';
  };
  // 관심 기관 한 줄(규격 6-7): 기관 · 구분 · 다음 협약 종료(+출처) · 현 금고 은행 · 메모(동작 칸 없음, 사용자 12-06). r = goalRow(kind WATCH), o = { canEdit }
  kbb.watchRowHtml = function (r, o) {
    const rg = '<span class="rg">' + esc(r.regionName) + '</span>';
    const nm = r.rec
      ? '<button type="button" class="hb-nm" data-key="' + esc(r.key) + '" data-inst="' + esc(r.id) + '" aria-haspopup="dialog">' + rg + esc(r.name) + '</button>'
      : '<span class="hb-nm">' + rg + esc(r.name) + '</span>';
    const nx = kbb.watchDueCell(r);   // 공고·다음 협약 종료 칸(design 11-25 6-1). wst가 없는 줄은 예전 모양 그대로
    // 줄 안 단추·동작 칸은 없다(사용자 12-06) — [목표 기관으로]·[관심 기관에서 제외]는 줄을 고르면 올라오는 하단 띠 단추로. 옮길 수 있는 줄은 '다음 협약 종료' 칸 끝에 글로 알린다.
    const mv = r.movable ? '<span class="hb-q hb-mv"><span class="sr-only">. </span>목표로 옮길 수 있음</span>' : '<span class="sr-only">. 목표로 옮길 시기 아님</span>';
    // 메모는 읽기 전용 글자만(사용자 11-25: 메모 고치기 입구 없음 — 저장된 값은 그대로 두고 보여 준다)
    const memo = r.memo ? '<td class="mut" title="' + esc(r.memo) + '">' + esc(r.memo) + '</td>' : '<td class="mut"><span aria-hidden="true">—</span><span class="sr-only">메모 없음</span></td>';
    return '<tr' + tc.rowClass(r, o) + '>' + (o.selCol ? tc.ckCellHtml(r, o) : '') + '<th scope="row"' + nameTitle(r) + '>' + nm + '</th>' + tagCellHtml(r, o) + '<td' + nx.attr + '>' + nx.html + mv + '</td>' + kbb.bankCellHtml(r.bank) + memo + '</tr>';
  };

  // 로딩 스켈레톤 열(규격 6절 ②). 목표 표 6열 / 관심 표 5열(메모 왼쪽). 선택 열은 로딩 중 없다(mode가 없어 selCol=false)
  kbb.SK_GOAL = [{ th: true, kind: 'line', w: 0.64 }, { kind: 'chip', w: 48 }, { kind: 'chip', w: 56 }, { kind: 'line', w: '40px' }, { kind: 'line', w: 0.6 }, { kind: 'line', w: '72px' }];
  kbb.SK_WATCH = [{ th: true, kind: 'line', w: 0.64 }, { kind: 'chip', w: 48 }, { kind: 'line', w: '88px' }, { kind: 'line', w: 0.6 }, { kind: 'line', w: 0.5, align: 'l' }];
  kbb.GOAL_MSG = {
    offline: '목표 기관은 서버에 저장됩니다. 서버에 연결되면 보입니다.',
    denied: '목표 기관을 볼 권한이 없는 계정입니다. 관리자에게 권한을 요청하세요.',
    login: '로그인이 필요합니다. 다시 로그인하세요.',
    roTop: '보기 전용 — 목표 기관은 영업부서가 넣고 뺍니다.' };
  kbb.goalErrHtml = function (code) {
    return '목표 기관을 불러오지 못했습니다(' + (code ? '오류 ' + Number(code) : '서버에 연결되지 않음') + '). <button type="button" id="hb-gretry">다시 시도</button>';
  };
  // 목표 표의 0건 줄(빈 표 규칙 12-14 A안): 표 전체 폭 한 칸 + 상태 문구 한 줄 + 단추 최대 하나. 설명 문장(ro·emptyHint)은 줄에 두지 않는다.
  // 목록의 빈 상태에는 추천을 두지 않는다 — 추천은 [목표 기관 추가] 창의 [추천받기] 한 곳(design 11-24 2번). #hb-eadd는 #hb-add와 같은 창을 연다.
  kbb.emptyHtml = function (v, ncol) {
    return '<tbody>' + tblEmpty.rowHtml(ncol || 6, { text: v.year + ' 목표 기관이 없습니다.',
      actionHtml: v.canEdit ? '<button type="button" id="hb-eadd" class="hb-eadd" aria-haspopup="dialog">목표 기관 추가</button>' : '' }) + '</tbody>';
  };
  // 제안 진행 자료(/preps·/workflow/overview)를 못 받았을 때 '그 밖의 제안서 준비 중인 기관' 묶음 자리에 놓는 안내 + [다시 시도](qa 11-17 P2-1). code 0 = 서버에 연결되지 않음.
  kbb.prepErrHtml = function (code) {
    return '제안 진행 자료를 불러오지 못했습니다(' + (code ? '오류 ' + Number(code) : '서버에 연결되지 않음') + '). 준비 지연과 그 밖의 제안서 준비 중인 기관은 받은 뒤에 보입니다. <button type="button" id="hb-pretry">다시 시도</button>';
  };
  // 표 전체(머리 + 몸통). v = { st:'loading'|'offline'|'denied'|'error'|'ok', code, year, rows, out, canEdit, cands, prep('error'이면 제안 진행 자료 오류 안내), prepCode }
  // 열 폭은 CSS 클래스(.c-nm 기관 = 나머지 · .c-tag 구분 166 · .c-aim 금고 방식 92 · .c-due 마감까지 120 · .c-bank 현 금고 은행 124 · .c-stg 준비 단계 132 · 설명회 열은 없앴다 11-26) — 두 표 모두 동작 칸 없음(사용자 11-26 목표·12-06 관심) — 1280px 기준, 좁은 폭 미지원.
  // 열 머리(규격 6-5): v.sort = { key, dir }가 있으면 정렬하는 열은 <th> 안 버튼(.hb-sort)이 되고, 정렬된 열에만 aria-sort. v.sort가 없으면 글자만(예전 모양).
  const SORT_ICON = {
    asc: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 5L4 2.5 6.5 5"/></svg>',
    desc: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 3L4 5.5 6.5 3"/></svg>',
    none: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 3L4 1 6.5 3M1.5 5L4 7 6.5 5"/></svg>' };
  function thHtml(label, key, v) {
    if (!v.sort || !key) return '<th scope="col">' + label + '</th>';
    const on = v.sort.key === key, dir = v.sort.dir === 'desc' ? 'desc' : 'asc';
    return '<th scope="col"' + (on ? ' aria-sort="' + (dir === 'desc' ? 'descending' : 'ascending') + '"' : '') + '><button type="button" class="hb-sort" data-sort="' + key + '">' + label + SORT_ICON[on ? dir : 'none'] + '</button></th>';
  }
  kbb.goalTableHtml = function (v) {
    const watch = v.tab === 'watch', sel = !!v.selCol, ncol = (watch ? 5 : 6) + (sel ? 1 : 0);   // 목표 표 6열(설명회 열 삭제, 사용자 11-26), 관심 표 5열(동작 칸 삭제, 사용자 12-06)
    const cols = watch
      ? '<colgroup>' + (sel ? '<col class="c-ck">' : '') + '<col class="c-wnm"><col class="c-tag"><col class="c-next"><col class="c-bank"><col class="c-memo"></colgroup>'
      : '<colgroup>' + (sel ? '<col class="c-ck">' : '') + '<col class="c-nm"><col class="c-tag"><col class="c-aim"><col class="c-due"><col class="c-bank"><col class="c-stg"></colgroup>';
    const head = watch
      ? '<thead><tr>' + (sel ? tc.ckHeadHtml(true) : '') + thHtml('기관', 'nm', v) + thHtml('구분', 'tag', v) + thHtml('공고·다음 협약 종료', 'next', v) + thHtml('현 금고 은행', 'bank', v) + '<th scope="col">메모</th></tr></thead>'
      : '<thead><tr>' + (sel ? tc.ckHeadHtml() : '') + thHtml('기관', 'nm', v) + thHtml('구분', 'tag', v) + thHtml('금고 방식', 'aim', v) + thHtml('마감까지', 'due', v) + thHtml('현 금고 은행', 'bank', v) + thHtml('추진 단계', 'stage', v) + '</tr></thead>';
    const msg = function (inner, busy) { return '<tbody><tr class="emp"><td colspan="' + ncol + '"' + (busy ? ' aria-busy="true"' : '') + '>' + inner + '</td></tr></tbody>'; };
    const M = kbb.GOAL_MSG;
    let body;
    if (v.st === 'loading') body = skel.rowsHtml(watch ? kbb.SK_WATCH : kbb.SK_GOAL, 6);   // 오류·권한 없음·오프라인만 tr.emp로 남는다
    else if (v.st === 'offline') body = msg('<p class="db-state">' + esc(M.offline) + '</p>');
    else if (v.st === 'denied') body = msg('<p class="db-state">' + esc(v.code === 401 ? M.login : M.denied) + '</p>');
    else if (v.st === 'error') body = msg('<p class="db-state">' + kbb.goalErrHtml(v.code) + '</p>');
    else {
      const o = { canEdit: !!v.canEdit, noWatch: !!v.noWatch, selCol: sel, picked: v.picked || null, canTag: v.canTag || null, canAim: v.canAim || null, drafts: v.drafts || null, y0: Number(v.y0) || 0 };   // y0 = 올해(지난해 목표 줄은 [관심 기관으로…]를 그리지 않는다, qa P3-1). canTag(r) = 구분을 고칠 수 있는 줄인가(없으면 canEdit만 본다)
      const outN = v.out ? v.out.length : 0, none = !v.rows.length && !outN;
      if (watch) {
        body = v.rows.length ? '<tbody>' + v.rows.map(function (r) { return kbb.watchRowHtml(r, o); }).join('') + '</tbody>'
          : (v.filtered ? kbb.filteredNoneHtml(ncol) : kbb.watchEmptyHtml(v, ncol));
      } else {
        // 거른 결과가 0이면(전체는 있음) 빈 상태 안내 대신 '조건에 맞는 기관이 없습니다.' 한 줄(해제 단추 없음 — 도구 줄 [거르기 풀기]로). 목표가 하나도 없을 때만 빈 후보.
        body = v.rows.length ? '<tbody>' + v.rows.map(function (r) { return kbb.goalRowHtml(r, o); }).join('') + '</tbody>' : (v.filtered && none ? kbb.filteredNoneHtml(ncol) : (v.filtered ? '' : kbb.emptyHtml(v, ncol)));
        if (outN) {
          body += '<tbody><tr class="grp"><th scope="rowgroup" colspan="' + ncol + '">그 밖의 제안서 준비 중인 기관 <b>' + outN + '</b>곳</th></tr>' + v.out.map(function (r) { return kbb.goalRowHtml(r, o); }).join('') + '</tbody>';
        } else if (v.prep === 'error') {
          body += '<tbody><tr class="grp"><th scope="rowgroup" colspan="' + ncol + '">그 밖의 제안서 준비 중인 기관</th></tr><tr class="emp"><td colspan="' + ncol + '"><p class="db-state">' + kbb.prepErrHtml(v.prepCode) + '</p></td></tr></tbody>';
        }
      }
    }
    let cap = esc(v.year) + ' 목표 기관';
    if (v.st === 'ok') {
      // 목표 수와 그 밖의 준비 수를 나눠 말한다(design 11-19 B). nGoal·nOut은 거르기 전 값, 없으면 넘겨받은 줄 수.
      const nGoal = typeof v.nGoal === 'number' ? v.nGoal : v.rows.length, nOut = watch ? 0 : (typeof v.nOut === 'number' ? v.nOut : (v.out ? v.out.length : 0));
      const kinds = nOut > 0 ? nGoal + '곳과 그 밖의 제안서 준비 중인 기관 ' + nOut + '곳' : '';
      if (!v.sort) cap += ' ' + (kinds || v.rows.length + '곳') + ', 마감 가까운 순';
      else {
        const shown = v.rows.length + (v.out ? v.out.length : 0), total = typeof v.total === 'number' ? v.total : shown;
        cap = (watch ? '내 관심 기관 ' : esc(v.year) + ' 목표 기관 ') + (kinds ? kinds + ', ' : '') + total + '곳 중 ' + shown + '곳 보임, ' + kbb.SORT_LABEL[v.sort.key] + ' ' + (v.sort.dir === 'desc' ? '내림차순' : '오름차순');
      }
    }
    return '<table class="hb-tt' + (sel ? ' sel' : '') + (watch ? ' wt' : '') + '"><caption class="sr-only">' + cap + '</caption>' + cols + head + body + '</table>';
  };
  kbb.filteredNoneHtml = function (ncol) {
    return '<tbody>' + tblEmpty.rowHtml(ncol || 6, { text: '조건에 맞는 기관이 없습니다.' }) + '</tbody>';
  };
  // 관심 탭이 비었을 때(규격 5절). 단추는 하나만: 편집 권한이 있으면 [관심 기관 추가], 없고 입찰 공고 현황 메뉴가 보이면 [입찰 공고 현황으로](사용자 12-14 A안).
  kbb.watchEmptyHtml = function (v, ncol) {
    const btn = v.canEdit ? '<button type="button" class="hb-tag add" id="hb-watch-add2" data-act="addwatch">관심 기관 추가</button>'
      : v.canNotice ? '<button type="button" class="hb-tag" id="hb-watch-notice">입찰 공고 현황으로</button>' : '';
    return '<tbody>' + tblEmpty.rowHtml(ncol || 5, { text: '내 관심 기관이 없습니다.', actionHtml: btn }) + '</tbody>';
  };
  // 입찰 공고 현황 메뉴가 이 계정 메뉴에 있는가(overdue.js popDest와 같은 판정).
  function noticeMenuOn() {
    const A = root.app, N = root.nav;
    return !!(A && A.findNavItem && N && N.NOTICE_ID && A.findNavItem(N.NOTICE_ID));
  }
  kbb.goalFootHtml = function (nAll) {   // 12개월 범례(공고~접수 마감·추정 공고 달·오늘)는 띠와 함께 없앴다(사용자 11-26) — 공고 현황 링크만
    return kbb.noticeLinkHtml({ n: nAll });
  };
  // 접힌 협약 구획의 요약 줄(규격 5절). goalN = 그중 목표 수(목표 기관을 못 받았으면 null → 그 칸을 뺀다).
  kbb.oursHeadHtml = function (total, soonN, goalN) {
    return ' <b>' + total + '</b>곳 · 협약 종료 1년 안 <b>' + soonN + '</b>곳' + (typeof goalN === 'number' ? ' · 그중 목표 <b>' + goalN + '</b>곳' : '');
  };

  // 구분 메뉴(규격 6-E ②). r = goalRow, o = { tags:[{code,name}], def:{tag,why}, canCancel }
  const CK = '<svg class="ck" viewBox="0 0 10 10" aria-hidden="true"><path d="M2 5.5l2 2L8 3"/></svg>';
  // NEXT 114(규격 6-2): 구분·메모·협약 개시일은 바로 반영, 옮기기·빼기는 결재(o.approval이면 '결재 필요' 머리글 아래로 묶고 aria-label에 (결재 필요)를 덧붙인다).
  //   o.canMemo = [메모 고치기…] 보임. 순서: 자동 제안·판정일 → 구분 → 메모·협약 개시일 → (결재 필요) 옮기기·빼기
  // 사용자 11-25: 구분 칩 메뉴 = 구분 고르기만('자동 제안' 머리 + 구분 3개). 메모·개시일·옮기기·빼기는 띠 [수정하기…] 창(두 칸)으로, 관심 줄 빼기·옮기기는 줄 단추 없이 관심 탭 띠 [관심 기관에서 제외]·[목표 기관으로]로 옮겼다(사용자 12-06).
  //   머리 줄은 role 없는 div라 화살표 이동 때 읽히지 않으므로 메뉴에 aria-describedby로 이어 둔다.
  kbb.menuHtml = function (r, o) {
    const def = o.def || {};
    let h = '<div class="hb-menu" role="menu" aria-label="구분 고르기"' + (def.tag ? ' aria-describedby="hb-menu-sug"' : '') + '>';
    if (def.tag) h += '<div class="mh" id="hb-menu-sug">자동 제안: ' + esc(kbb.TAG[def.tag] || '') + ' — ' + esc(kbb.tagWhy(def)) + '</div>';
    (o.tags || []).forEach(function (t) {
      h += '<button type="button" role="menuitemradio" aria-checked="' + (t.code === r.tagCd ? 'true' : 'false') + '" data-tag="' + esc(t.code) + '" tabindex="-1"><span>' + esc(t.name) + '</span>' + CK + '</button>';
    });
    return h + '</div>';
  };
  // 금고 방식 메뉴: 구분 메뉴와 같은 틀(.hb-menu, 라디오 항목). 첫 항목 '정하지 않음'('-')으로 비울 수 있다. o = { aims:[{code,name}], cur: 지금(대기 중이면 대기 값) 코드 }
  kbb.aimMenuHtml = function (r, o) {
    o = o || {};
    const cur = String(o.cur || '');
    let h = '<div class="hb-menu" role="menu" aria-label="금고 방식 고르기">';
    [{ code: '', name: '정하지 않음' }].concat(o.aims || []).forEach(function (t) {
      h += '<button type="button" role="menuitemradio" aria-checked="' + (t.code === cur ? 'true' : 'false') + '" data-aim="' + esc(t.code) + '" tabindex="-1"><span>' + esc(t.name) + '</span>' + CK + '</button>';
    });
    return h + '</div>';
  };

  // 표 도구 줄(규격 6-4). v = { tab:'goal'|'watch', nGoal, nWatch, f:{q,tag,status,kind,stage}, stageName, shown, total, canEdit }
  // 건수: 화면 낭독은 '5곳 중 3곳 보임'(읽는 글), 눈에 보이는 '3 / 5곳'은 aria-hidden. 바깥 #hb-cnt는 렌더가 바뀌어도 같은 노드로 둔다(paintToolbar) — role=status 알림이 끊기지 않게.
  kbb.cntHtml = function (shown, total) {
    return '<span class="sr-only">' + Number(total) + '곳 중 ' + Number(shown) + '곳 보임</span><span aria-hidden="true"><b>' + Number(shown) + '</b> / <b>' + Number(total) + '</b>곳</span>';
  };
  kbb.toolbarHtml = function (v) {
    const f = v.f || {}, watch = v.tab === 'watch';
    const sel = function (id, label, opts, val) {
      return '<select id="' + id + '" aria-label="' + esc(label) + '"' + (val ? ' class="on"' : '') + '>' + opts.map(function (x) {
        return '<option value="' + esc(x[0]) + '"' + (x[0] === (val || '') ? ' selected' : '') + '>' + esc(x[1]) + '</option>';
      }).join('') + '</select>';
    };
    const tab = function (k, name, n, extra) {
      const on = v.tab === k;
      return '<button type="button" role="tab" id="hb-tab-' + k + '" data-tab="' + k + '" class="' + (on ? 'on' : '') + '" aria-selected="' + (on ? 'true' : 'false') + '" aria-controls="hb-ts" tabindex="' + (on ? '0' : '-1') + '">' + name + ' <b>' + Number(n) + '</b>' + (extra || '') + '</button>';
    };
    const q = String(f.q || '');
    // v.noWatch = 옛 서버(관심 기관 응답 없음): 관심 탭·[관심 기관 추가]를 숨긴다(qa 11-17 P3-2)
    return '<div class="ap-tabs" role="tablist" aria-label="목록 종류">' + tab('goal', '목표', v.nGoal) + (v.noWatch ? '' : tab('watch', '내 관심 기관', v.nWatch, kbb.watchChipHtml(v.wsum))) + '</div>' +
      '<input type="search" id="hb-q" placeholder="기관명·지역" aria-label="기관명이나 지역으로 찾기" maxlength="40" autocomplete="off"' + (q ? ' class="on"' : '') + ' value="' + esc(q) + '">' +
      sel('hb-f-tag', '구분 거르기', [['', '구분 전체'], ['RETAIN', kbb.TAG.RETAIN], ['RETAIN_PRIVATE', kbb.TAG.RETAIN_PRIVATE], ['NEW', kbb.TAG.NEW], ['NEW_PRIVATE', kbb.TAG.NEW_PRIVATE], ['NONE', '구분 미정']], f.tag) +
      sel('hb-f-status', '상태 거르기', kbb.STATUS[watch ? 'watch' : 'goal'], f.status) +
      (watch ? '' : sel('hb-f-kind', '종류 거르기', [['', '종류 전체'], ['goal', '목표만'], ['out', '그 밖의 준비 기관만']], f.kind)) +
      (!watch && typeof f.stage === 'number' && f.stage >= 0 ? '<button type="button" class="hb-tag" id="hb-sclr" aria-label="단계 거르기 끄기: ' + esc(v.stageName || '') + '">단계: ' + esc(v.stageName || '') + ' ×</button>' : '') +
      '<span class="cnt" id="hb-cnt" role="status">' + kbb.cntHtml(v.shown, v.total) + '</span>' +
      '<button type="button" id="hb-fclear"' + (kbb.filterOn(f) ? '' : ' hidden') + '>거르기 풀기</button>';
  };

  // ── 순수: 대화창(목표 기관 추가·목표에서 빼기) ──────────────────────────
  // 한 줄 설명 '서울 광진구청 · 국민은행 단수 · 협약 종료 2026-12-31'. noName = 이름을 뺀다('서울 · 국민은행 단수 · …' — 검색 결과 목록은 첫 줄이 이름이라 둘째 줄에 반복하지 않는다, design 11-17 P3-3).
  kbb.instSub = function (rec, sum, o, noName) {
    const b = kbb.bankInfo(sum, rec, o);
    const end = b.end || (b.kb ? kbb.contractEnd(rec, { lofin: o && o.lofin, direct: o && o.direct, today: o && o.today }).date : '');
    return dash.regionName(rec.region) + (noName ? '' : ' ' + (rec.name || '')) + ' · ' + (b.unknown ? '현 금고 은행 확인 안 됨' : b.name + (b.rank ? ' ' + b.rank : '')) + (end ? ' · 협약 종료 ' + end : '');
  };
  // 기관 검색: 2자부터, 최대 limit(8)곳. 이름이 검색어로 시작하는 곳이 먼저. taken = { institutionId: true }(이미 이 연도 목표).
  kbb.searchInst = function (list, q, o) {
    o = o || {};
    const s = String(q == null ? '' : q).trim().toLowerCase();
    if (s.length < 2) return [];
    const hits = logic.dedupeByInstitution(list || []).filter(function (r) { return r.institutionId && String(r.name || '').toLowerCase().indexOf(s) >= 0; });
    hits.sort(function (a, b) {
      const pa = String(a.name).toLowerCase().indexOf(s) === 0 ? 0 : 1, pb = String(b.name).toLowerCase().indexOf(s) === 0 ? 0 : 1;
      return (pa - pb) || (a.name < b.name ? -1 : (a.name > b.name ? 1 : 0));
    });
    return hits.slice(0, o.limit || 8).map(function (r) {
      const id = String(r.institutionId);
      // taken 값은 true 또는 { kind:'GOAL'|'WATCH', year } — 이미 걸린 기관(규격 6-9). closedIds = 올해 입찰 종료로 알려진 기관 { id: true }.
      const tk = o.taken && o.taken[id];
      return { id: id, key: logic.instKey(r), rec: r, name: r.name || '', taken: !!tk, takenKind: tk && tk.kind === 'WATCH' ? 'WATCH' : 'GOAL', takenYear: tk && Number(tk.year) || 0,
        closed: !!(o.closedIds && o.closedIds[id]), sub: kbb.instSub(r, o.sumById && o.sumById[id], o, true) };
    });
  };
  kbb.resultsHtml = function (results, active, year) {
    return (results || []).map(function (x, i) {
      const mark = x.taken ? (x.takenKind === 'WATCH' ? ' · 이미 내 관심 기관' : ' · 이미 ' + esc(x.takenYear || year) + ' 목표') : (x.closed ? ' · 올해 공고 종료' : '');
      return '<li role="option" id="hb-a-o' + i + '" data-i="' + i + '" aria-selected="' + (i === active ? 'true' : 'false') + '"' + (x.taken ? ' aria-disabled="true"' : '') + '>' +
        '<span class="nm">' + esc(x.name) + '</span><span class="sub">' + esc(x.sub) + mark + '</span></li>';
    }).join('');
  };
  // 중복 알림(사용자 결정 11-17): 목표·관심 어느 쪽에 이미 있는지와 다음 행동 한 문장. which = 'GOAL'|'WATCH'.
  // 목표 쪽은 한 문장만(사용자 12-11 — 연도·뒤 안내 없음). 관심 쪽은 다음 행동 안내(dupHint)를 이어 붙인다.
  kbb.dupText = function (which) {
    return which === 'WATCH' ? '이미 내 관심 기관으로 설정되어 있습니다.' : '이미 목표 기관으로 설정되어 있습니다.';
  };
  kbb.dupHint = function (which) {
    return which === 'WATCH' ? '목표로 넣으려면 내 관심 기관 탭에서 줄을 고른 뒤 [목표 기관으로]를 누르세요.' : '';
  };
  kbb.dupMsg = function (which) { return [kbb.dupText(which), kbb.dupHint(which)].filter(Boolean).join(' '); };
  // 항목·연도를 바꿀 때: '이미 있음' 상태와 그 안내 글을 지우고, 풀렸던 기관 id를 돌려준다(없으면 '' — 선택 안내는 그대로).
  kbb.dropDup = function (m) {
    const d = m.dup;
    m.dup = null;
    if (d) m.pickText = '';
    return d ? d.id : '';
  };
  kbb.dupLinkHtml = function (which) {
    return which === 'WATCH' ? '<button type="button" class="hb-tag" id="hb-a-see" data-see="watch">내 관심 탭에서 보기</button>' : '<button type="button" class="hb-tag" id="hb-a-see" data-see="goal">목표 표에서 보기</button>';
  };
  // 목표→관심으로 옮긴 뒤 결과 알림 옆 버튼(11-19 4-4). 고정 마크업, 서버 글 없음.
  kbb.seeWatchHtml = function () { return '<button type="button" class="hb-tag" id="hb-see-watch" data-see="watch">내 관심 탭에서 보기</button>'; };
  // 입찰 종료 주의 상자(규격 6-9). w = { mode:'block'(서버 근거, 막음)|'progress'(제안 진행 중이라 막지 않음)|'screen'(화면만 아는 근거, 주의만), basis, note, years:[다음 회차 연도], boxYear, icon(신뢰하는 고정 마크업) }
  kbb.warnHtml = function (w) {
    if (!w) return '';
    const title = w.mode === 'screen' ? '다음 입찰 예정을 확인하세요' : (w.mode === 'progress' ? '올해 입찰이 끝난 것으로 기록되어 있습니다' : '올해 입찰이 끝난 기관입니다');
    const body = w.mode === 'screen' ? kbb.screenNoteText(w.note)
      : '근거: ' + kbb.basisText(w.basis) + '. ' + (w.mode === 'progress' ? '이 기관은 제안을 진행 중이라 올해 목표로 넣을 수 있습니다.' : '올해 목표로는 넣을 수 없습니다.');
    let acts = '';
    if (w.mode === 'block') {
      const ys = (w.years || []).map(Number).filter(Boolean), by = ys.indexOf(Number(w.boxYear)) >= 0 ? Number(w.boxYear) : ys[0];
      acts = '<div class="acts">' + (w.noWatch ? '' : '<button type="button" class="hb-tag" id="hb-w-watch">내 관심으로 넣기</button>') + (ys.length
        ? '<select id="hb-w-year" aria-label="다음 회차 목표 연도">' + ys.map(function (y) { return '<option value="' + y + '"' + (y === by ? ' selected' : '') + '>' + y + '</option>'; }).join('') + '</select>' +
          '<button type="button" class="hb-tag" id="hb-w-next">' + by + ' 목표로 넣기</button>' : '') + '</div>';
    }
    return '<div class="hb-warn' + (w.mode === 'screen' ? ' soft' : '') + '" role="group" aria-labelledby="hb-w-t"><div class="t" id="hb-w-t">' + (w.icon || '') + esc(title) + '</div><p>' + esc(body) + '</p>' + acts +
      '<p class="go">정보가 틀리면 \'입찰 공고 현황\'에서 고쳐 주세요. <button type="button" class="hb-tag" id="hb-w-notice">입찰 공고 현황 열기</button></p></div>';
  };
  // ── 순수: [목표 기관 추가] '추천받기' 1단계(design-reviewer 11-19 4~6절, 메인 확정). 서버 요청 없이 화면 자료만으로 계산한다. ──
  // 6묶음(design 11-24 2번, 사용자 11-24): ① 국민은행이 금고인(재유치)·금고였던(되찾기) 기관 + '다음 회차 준비' → ② 같은 종류·금고 구성(①② 풀 = 공고 중(awaiting은 입찰 종료 근거가 있을 때만) + 확정 공고 예정)
  // → ③ 공고 중(마감 순, 마감 미정은 뒤) → ④ 확정 공고 예정 → ⑤ 추정 공고 예정 → ⑥ 협약 종료 1년 안.
  // 한 기관은 처음 맞는 묶음에 한 번만. 제외: 이미 목표·관심·올해 입찰 종료. 점수 없음, 새 판정 없음(defaultTag·bankInfo·dText 재사용).
  kbb.REC_MAX = 5;
  kbb.REC_STAGES = [{ key: 'KB', no: 1, label: '국민은행이 금고인·금고였던 기관' }, { key: 'SIM', no: 2, label: '비슷한 기관' }, { key: 'NOTICE', no: 3, label: '공고 중' },
    { key: 'PLAN', no: 4, label: '확정 공고 예정' }, { key: 'EST', no: 5, label: '추정 공고 예정' }, { key: 'END', no: 6, label: '협약 종료 1년 안' }];
  // ③~⑥ 묶음 아래 설명 줄(묶음 안 정렬 사실 포함 — recommend가 실제로 그 순서로 정렬한다).
  kbb.REC_SUB = {
    NOTICE: '지금 공고가 나 있는 기관 · 접수 마감이 가까운 순(마감 미정은 뒤)',
    PLAN: '1년 안에 공고 날짜가 정해진 기관 · 날짜 순',
    EST: '공고 시기를 짐작한 기관(확정 아님) · 시기 순',
    END: '협약이 1년 안에 끝나는 기관 · 종료일 순' };
  kbb.REC_MSG = {
    head: '공고 중·공고 예정이거나 협약이 1년 안에 끝나는 기관 중 ',
    tail: '곳을 추천합니다. 국민은행과 관련된 기관부터 보입니다.',
    next: '다음 회차 준비 — 올해 결과가 정해진 곳',
    simSub: '국민은행이 금고인 기관과 종류·금고 구성이 같은 곳',
    emptyKbSkip: '예전 국민은행 금고 기록이 아직 반입되지 않아 이 단계를 건너뜁니다.',
    emptyKbNone: '국민은행이 금고인·금고였던 기관 중 공고 중이거나 공고가 확정된 곳이 없습니다.',
    kbFormerMissing: '예전 국민은행 금고 기록이 아직 반입되지 않아 \'예전 국민은행\' 기관은 빠졌습니다.',
    emptySim: '종류·금고 구성이 같은 기관 중 공고 중이거나 공고가 확정된 곳이 없습니다.',
    allEmpty: '추천할 기관이 없습니다. 위 칸에 기관 이름을 2자 이상 적어 찾으세요.',
    noClosedData: '입찰 공고 현황을 받지 못해 올해 입찰이 끝난 기관을 가리지 못했습니다. 고른 뒤 주의 상자를 확인하세요.',
    source: '추천 근거: 입찰 공고 현황 · 금고 약정 · 행안부 금고지정 현황. 추정은 지난 금고 선정일+약정 주기 또는 약정 만료 6개월 전.' };
  const VAULT_TEXT = { SINGLE: '단수 금고', MULTI: '1·2금고' };
  // 금고 성격만 본다(단수 / 1·2금고). 현재 줄(039 요약 → 없으면 만료 안 된 행안부 줄)에서 못 정하면 ''(비교 불가).
  function vaultShape(rec, sum, o) {
    const t = isoOf(o.today);
    let ranks;
    if (sum && Array.isArray(sum.lines_now) && sum.lines_now.length) {
      ranks = sum.lines_now.filter(function (l) { const f = l && kbb.normDate(l.term_from); return l && (!f || f <= t); }).map(function (l) { return l.rank_cd; });
    } else ranks = dash.lofinLines(rec, o.lofin, o.today).filter(function (l) { return !l.expired; }).map(function (l) { return l.cmp; });
    if (ranks.indexOf('FIRST') >= 0 || ranks.indexOf('SECOND') >= 0) return 'MULTI';
    return ranks.indexOf('SINGLE') >= 0 ? 'SINGLE' : '';
  }
  // m = dash.model 결과({ notice, upcoming }), o = { taken:{id:{kind}|true}, closed:{id: closedBasis}, closedUnknown, sumById, lofin, verified, direct, today, list, years:[고를 수 있는 연도], noWatch }
  // → { n, allEmpty, excl:{goal,watch,closed,other}, closedUnknown, byId, stages:[{ key, no, label, items, next, n, empty:'MSG키'|'', formerMissing }] }
  kbb.recommend = function (m, o) {
    o = o || {};
    const sumById = o.sumById || {}, taken = o.taken || {}, closed = o.closed || {}, years = (o.years || []).map(Number);
    const t = isoOf(o.today), y0 = Number(t.slice(0, 4));
    const tagO = { lofin: o.lofin, verified: o.verified, today: o.today, direct: o.direct };
    const byName = function (a, b) { return a.name < b.name ? -1 : (a.name > b.name ? 1 : 0); };
    const cmp = function (a, b) { return (a.tier - b.tier) || (a.no - b.no) || byName(a, b); };
    const formerOf = function (sum) { return sum && sum.kb_now !== 'KB' && Number(sum.last_kb_year) > 0 && Number(sum.last_kb_year) < y0 ? Number(sum.last_kb_year) : 0; };   // 미래 국민 약정 줄이 만든 last_kb_year(오늘 연도 이후)는 '예전'이 아니다
    // 다음 약정이 국민은행이 아닌 근거(P1-1): ⓐ시작 전 줄 중 첫 줄의 은행 ⓑKB_VERIFIED의 leaves. 국민은행이 이어 맡거나 근거가 없으면 null.
    const nextOther = function (sum, rec0) {
      const nl = kbb.nextLines(sum, o.today);
      if (nl.length) return /국민/.test(nl[0].bank_name || '') ? null : { bank: String(nl[0].bank_name || '') || '다른 은행', start: kbb.normDate(nl[0].term_from) || '' };
      const e = dash.kbEntry(rec0, o.verified);
      return e && e.leaves ? { bank: '다른 은행', start: '' } : null;
    };
    // 기준: 국민은행이 금고인 기관의 (종류·금고 성격) 조합
    const refs = {};
    let kbN = 0;
    logic.dedupeByInstitution(o.list || []).forEach(function (r) {
      if (!r.institutionId) return;
      const sum = sumById[String(r.institutionId)] || null;
      if (kbb.defaultTag(r, sum, tagO).tag !== 'RETAIN') return;
      kbN += 1;
      const k = dash.kindOfRec(r), sh = vaultShape(r, sum, tagO);
      if (k && sh) refs[k + '|' + sh] = true;
    });
    const noFormer = !Object.keys(sumById).some(function (id) { return formerOf(sumById[id]) > 0; });
    // 풀(기관마다 한 번)
    const pool = [], seen = {};
    const add = function (it, p) {
      const id = String(it.rec && it.rec.institutionId || '');
      if (!id || seen[id]) return;
      if (p.needClosed && !closed[id]) return;
      seen[id] = true;
      pool.push(Object.assign({ it: it, id: id }, p));
    };
    ((m && m.notice) || []).forEach(function (it) {
      const dl = it.phase === 'receiving' && typeof it.deadlineDays === 'number' ? it.deadlineDays : null, to = String(it.receiveTo || '').slice(0, 10);
      add(it, { src: 'N', needClosed: it.phase === 'awaiting', tier: dl !== null ? 0 : 1, no: dl !== null ? dl : 0, dl: dl, year: y0,
        when: dl !== null ? '접수 마감 ' + dText(dl) : '공고 중', dueLong: dl !== null ? '접수 마감 ' + dText(dl) + (isDay(to) ? ' (' + to + ')' : '') : '공고 중 · 접수 마감일 미정' });
    });
    ((m && m.upcoming) || []).forEach(function (it) {
      const conf = it.confidence === '확정', ds = String(it.date);
      add(it, { src: conf ? 'P' : 'E', needClosed: false, tier: conf ? 2 : 3, no: typeof it.days === 'number' ? it.days : 1e9, dl: null, year: Number(ds.slice(0, 4)) || y0,
        when: conf ? '공고 예정 ' + ds.slice(0, 10) : '추정 ' + ds.slice(0, 7), dueLong: '' });
    });
    const ex = { goal: 0, watch: 0, closed: 0, other: 0 };
    const kb = [], nx = [], sim = [], due = [], plan = [], est = [], end = [], byId = {};
    // 관심 창(watchOnly)에서는 모든 줄이 관심 갈래 — 연도 목표로 정하지 않는다(11-27 사용자 신고). noWatch면 watchOnly를 무시.
    const wOnly = !!o.watchOnly && !o.noWatch;
    const pickYear = function (pref) { return wOnly ? { kind: 'WATCH', year: 0 } : (years.indexOf(pref) >= 0 ? { kind: 'GOAL', year: pref } : (o.noWatch ? null : { kind: 'WATCH', year: 0 })); };
    // ⑤⑥ 연도(팀 결정 11-24): 고를 수 있는 연도에 없으면 가장 가까운 연도(같은 거리면 앞 연도). 연도를 모르면(0) pickYear 규칙.
    const nearYear = function (pref) {
      if (wOnly || !pref || !years.length || years.indexOf(pref) >= 0) return pickYear(pref);
      let best = years[0];
      years.forEach(function (y) { if (Math.abs(y - pref) < Math.abs(best - pref)) best = y; });
      return { kind: 'GOAL', year: best };
    };
    // 이미 목표: 줄의 추천 연도와 같은 해 목표일 때만 뺀다(P2-3). 연도를 모르는 항목은 모두 뺀다.
    const dropG = function (tk, sel) {
      if (!tk) return false;
      if (sel && sel.kind === 'GOAL' && Number(tk.year) > 0 && Number(tk.year) !== sel.year) return false;
      ex.goal += 1; return true;
    };
    pool.forEach(function (p) {
      const it = p.it, id = p.id, rec0 = it.rec, sum = sumById[id] || null, tk = taken[id];
      if (tk && tk.kind === 'WATCH') { ex.watch += 1; return; }
      const dropGoal = function (sel) { return dropG(tk, sel); };
      const base = { id: id, key: it.key, name: it.name, region: it.region, tier: p.tier, no: p.no };
      if (p.src === 'E') {   // ⑤ 추정 공고 예정 — ①②를 거치지 않는다(풀은 공고 중+확정 유지). 올해 입찰 종료는 뺀다
        if (closed[id]) { if (!dropGoal(null)) ex.closed += 1; return; }
        const sel = nearYear(p.year);
        if (dropGoal(sel)) return;
        if (!sel) { ex.other += 1; return; }
        est.push(Object.assign(base, sel, { chip: '', cls: 'est', why: p.when + ' (확정 아님)' }));
        return;
      }
      if (closed[id]) {   // 올해 입찰 종료 — 국민은행과 관련된 기관 중 다음 약정이 국민은행이 아닌 곳만 '다음 회차 준비'(기본 내년), 나머지는 제외
        const e = dash.kbEntry(rec0, o.verified), nb = nextOther(sum, rec0);
        const rel = (sum && (sum.kb_now === 'KB' || Number(sum.last_kb_year) > 0)) || !!(e && e.leaves);
        if (nb && rel) {
          const sel = pickYear(y0 + 1);
          if (dropGoal(sel)) return;
          if (!sel) { ex.other += 1; return; }
          nx.push(Object.assign(base, sel, { chip: '예전 국민은행', cls: 'next', lastKb: formerOf(sum), bank: nb.bank, start: nb.start,
            why: '올해 결과가 정해짐(' + (nb.start ? '금고 약정 ' + nb.start + ' 시작, ' + nb.bank : (nb.bank === '다른 은행' ? '다른 은행으로 정해짐' : nb.bank + ' 선정')) + ') · 다음 회차를 미리 준비' }));
        } else if (!dropGoal(null)) ex.closed += 1;
        return;
      }
      const def = kbb.defaultTag(rec0, sum, tagO), last = formerOf(sum), kind = dash.kindOfRec(rec0), sh = vaultShape(rec0, sum, tagO);
      if (dropGoal(pickYear(p.year))) return;
      let st = '', extra = {};
      if (def.tag === 'RETAIN') {
        const b = kbb.bankInfo(sum, rec0, tagO);
        st = 'KB'; extra = { chip: '재유치', cls: 'retain', why: '지금 국민은행' + (b.kb && b.rank ? ' ' + (b.rank === '단수' ? '단수 금고' : b.rank) : '') + ' · ' + p.when };
      } else if (last) {
        const bank = def.bank || '다른 은행';
        st = 'KB'; extra = { chip: '예전 국민은행', cls: 'regain', lastKb: last, bank: bank, why: last + '년까지 국민은행 금고, 지금 ' + bank + ' · ' + p.when };
      } else if (kind && sh && refs[kind + '|' + sh]) {
        st = 'SIM'; extra = { chip: '', cls: 'sim', why: kind + ' · ' + VAULT_TEXT[sh] + ' — 국민은행이 금고인 ' + kind + (jongOf(kind) > 0 ? '과' : '와') + ' 같은 구성 · ' + p.when };
      } else if (p.src === 'N') {
        st = 'NOTICE'; extra = { chip: '', cls: 'due', why: p.dueLong };
      } else if (p.src === 'P') {
        st = 'PLAN'; extra = { chip: '', cls: 'plan', why: p.when };
      } else return;
      const sel = pickYear(p.year);
      if (!sel) { ex.other += 1; return; }
      ({ KB: kb, SIM: sim, NOTICE: due, PLAN: plan })[st].push(Object.assign(base, sel, extra));
    });
    // ⑥ 협약 종료 1년 안(협약 중인 기관 구획의 '1년 안 종료', 국민은행 확정은 뺌) — 위 풀에 이미 든 기관은 다시 넣지 않는다. 목표 연도 = (종료일 − 6개월)의 해
    kbb.emptyCandidates(o.groups, {}, o.verified).forEach(function (c) {
      const id = c.id, tk = taken[id];
      if (seen[id]) return;
      if (tk && tk.kind === 'WATCH') { ex.watch += 1; return; }
      if (closed[id]) { if (!dropG(tk, null)) ex.closed += 1; return; }
      const ed = String(c.endDate || ''), ey = Number(ed.slice(0, 4)), em = Number(ed.slice(5, 7));
      const sel = nearYear(ey && em ? (em > 6 ? ey : ey - 1) : 0);
      if (dropG(tk, sel)) return;
      if (!sel) { ex.other += 1; return; }
      end.push(Object.assign({ id: id, key: c.key, name: c.name, region: c.region, tier: 0, no: 0, chip: '', cls: 'end', why: ed ? '협약 종료 ' + ed : '협약 종료 1년 안', endDate: ed }, sel));
    });
    kb.sort(cmp); nx.sort(byName); sim.sort(cmp); due.sort(cmp); plan.sort(cmp); est.sort(cmp);
    end.sort(function (a, b) { const x = a.endDate || '9999', y = b.endDate || '9999'; return x < y ? -1 : (x > y ? 1 : byName(a, b)); });
    const stageOf = function (s, items, next) {
      const n = items.length + next.length;
      let empty = '';
      if (!n) empty = s.key === 'KB' ? (noFormer && kbN === 0 ? 'emptyKbSkip' : 'emptyKbNone') : (s.key === 'SIM' ? 'emptySim' : '');   // ③~⑥은 0곳이면 그리지 않는다
      return { key: s.key, no: s.no, label: s.label, items: items, next: next, n: n, empty: empty, formerMissing: s.key === 'KB' && noFormer && empty !== 'emptyKbSkip' };
    };
    const S = kbb.REC_STAGES, stages = [stageOf(S[0], kb, nx), stageOf(S[1], sim, []), stageOf(S[2], due, []), stageOf(S[3], plan, []), stageOf(S[4], est, []), stageOf(S[5], end, [])];
    stages.forEach(function (s) { s.items.concat(s.next).forEach(function (x) { byId[x.id] = x; }); });
    const n = stages.reduce(function (a, s) { return a + s.n; }, 0);
    return { n: n, allEmpty: n === 0, excl: ex, closedUnknown: !!o.closedUnknown, byId: byId, stages: stages };
  };
  kbb.recBtnText = function (it) { return it.kind === 'WATCH' ? '관심으로 고르기' : it.year + ' 목표로 고르기'; };
  // 고른 뒤 #hb-a-note에 이을 근거 문장(규격 P1-2). 재유치·되찾기·다음 회차만 — 칩은 추천 이유이고 저장되는 구분이 아니다.
  kbb.recNote = function (it) {
    if (!it) return '';
    if (it.cls === 'retain') return '재유치 추천 — 지금 국민은행 금고입니다.';
    if (it.cls === 'regain') return '예전 국민은행 금고 — ' + it.lastKb + '년까지 국민은행 금고였고 지금은 ' + it.bank + '입니다.';
    if (it.cls === 'next') return '다음 회차 준비 추천 — 올해 입찰 결과가 정해졌습니다(' + it.bank + (it.start ? ', 금고 약정 ' + it.start + ' 시작' : '') + ').';
    return '';
  };
  // 패널 안쪽 마크업. v = { more: { KB:true, … }, exp: { KB:true|false, … } }(묶음별 '나머지 보기'를 눌렀는가 · 아코디언 펼침 — exp에 없으면 수가 1 이상인 첫 묶음만 펼침). 이유 안 날짜·D-n·연도는 고정폭 span.d.
  const REC_CHEV = '<svg viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="M2 4.5 6 8l4-3.5"/></svg>';
  kbb.recHtml = function (r, v) {
    v = v || {};
    const M = kbb.REC_MSG, more = v.more || {}, X = kbb.REC_MAX, x = r.excl || {};
    const dm = function (s) { return esc(s).replace(/\d{4}-\d{2}-\d{2}|\d{4}-\d{2}(?![\d-])|D-day|D-\d+|\d{4}(?=년)/g, '<span class="d">$&</span>'); };
    let i = 0;
    const row = function (it, sk) {
      const rg = dash.regionName(it.region), bt = kbb.recBtnText(it), wid = 'hb-r' + (i++) + 'w';
      return '<li><span class="nm"><span class="rg">' + esc(rg) + '</span>' + esc(it.name) + (it.chip ? '<span class="hb-rk">' + esc(it.chip) + '</span>' : '') + '</span>' +
        '<span class="why" id="' + wid + '">' + (it.chip ? '<span class="sr-only">' + esc(it.chip) + '. </span>' : '') + dm(it.why) + '</span>' +
        '<button type="button" class="hb-tag" data-rec="' + esc(it.id) + '" data-stage="' + sk + '" aria-label="' + esc(rg + ' ' + it.name + ' ' + bt) + '" aria-describedby="' + wid + '">' + esc(bt) + '</button></li>';
    };
    const ul = function (items, sk) { return items.length ? '<ul>' + items.map(function (it) { return row(it, sk); }).join('') + '</ul>' : ''; };
    const exp = v.exp || {}, firstKey = (r.stages.filter(function (s) { return s.n > 0; })[0] || {}).key;
    let h = '<p id="hb-a-rech" class="tm-note" role="status">' + (r.allEmpty ? esc(M.allEmpty) : esc(M.head) + '<b>' + r.n + '</b>' + esc(M.tail)) + '</p>';
    const parts = [];
    if (x.goal) parts.push('목표 ' + x.goal + '곳');
    if (x.watch) parts.push('관심 ' + x.watch + '곳');
    if (x.closed) parts.push('올해 입찰이 끝난 ' + x.closed + '곳');
    if (parts.length) h += '<p class="tm-note">이미 ' + esc(parts.join(' · ')) + '은 뺐습니다.</p>';
    if (x.other) h += '<p class="tm-note">관심으로만 고를 수 있는 ' + x.other + '곳은 이 화면에서 관심 기능을 쓸 수 없어 뺐습니다.</p>';
    if (r.closedUnknown) h += '<p class="tm-note">' + esc(M.noClosedData) + '</p>';
    if (!r.allEmpty) r.stages.forEach(function (s) {
      if (!s.n && !s.empty) return;   // ③~⑥은 0곳이면 그리지 않는다
      if (!s.n) {   // ①②는 0곳이어도 이유 문장이 정보라 단추 없이 글자 머리 + 문장
        h += '<h4><span class="no">' + s.no + '</span>' + esc(s.label) + ' <b>0</b>곳</h4><p class="tm-note">' + esc(M[s.empty]) + '</p>';
        if (s.formerMissing) h += '<p class="tm-note">' + esc(M.kbFormerMissing) + '</p>';
        return;
      }
      const open = exp[s.key] !== undefined ? !!exp[s.key] : s.key === firstKey, all = !!more[s.key];
      h += '<h4><button type="button" class="hb-rec-h" id="hb-rec-h' + s.key + '" data-acc="' + s.key + '" aria-expanded="' + (open ? 'true' : 'false') + '" aria-controls="hb-rec-s' + s.key + '">' +
        '<span class="no" aria-hidden="true">' + s.no + '</span>' + esc(s.label) + ' <b>' + s.n + '</b>곳' + REC_CHEV + '</button></h4>';
      h += '<div id="hb-rec-s' + s.key + '"' + (open ? '' : ' hidden') + '>';
      if (open) {
        const mv = all ? s.items : s.items.slice(0, X), nv = all ? s.next : s.next.slice(0, X);
        const rest = (s.items.length - mv.length) + (s.next.length - nv.length);
        if (s.key === 'SIM') h += '<p class="tm-note">' + esc(M.simSub) + '</p>';
        else if (kbb.REC_SUB[s.key]) h += '<p class="tm-note">' + esc(kbb.REC_SUB[s.key]) + '</p>';
        h += ul(mv, s.key);
        if (nv.length) h += '<h5>' + esc(M.next) + ' <b>' + s.next.length + '</b>곳</h5>' + ul(nv, s.key);
        if (rest > 0) h += '<button type="button" class="hb-tag more" data-more="' + s.key + '" aria-label="' + esc(s.label) + ' 나머지 ' + rest + '곳 보기">나머지 ' + rest + '곳 보기</button>';
        if (s.formerMissing) h += '<p class="tm-note">' + esc(M.kbFormerMissing) + '</p>';
      }
      h += '</div>';
    });
    return h + '<p class="tm-note">' + esc(M.source) + '</p>';
  };
  kbb.addState = function (m) {
    const watch = m.kind === 'WATCH';
    if (!m.inst) return { canGo: false, why: '기관을 고르세요.' };
    // 구분은 비워 둘 수 있다(사용자 11-25) — 고르지 않아도 넣는다
    if (!watch && !m.year) return { canGo: false, why: '목표 연도를 고르세요.' };
    if (String(m.memo || '').length > kbb.MEMO_MAX) return { canGo: false, why: '메모는 ' + kbb.MEMO_MAX + '자 이내로 적으세요.' };
    if (m.closedBlock) return { canGo: false, why: '올해 입찰이 끝나 올해 목표로는 넣을 수 없습니다.' };
    if (m.busy) return { canGo: false, why: '' };
    return { canGo: true, why: '' };
  };
  kbb.cancelState = function (m) {
    if (m.r && m.r.kind === 'WATCH') return m.busy ? { canGo: false, why: '' } : { canGo: true, why: '' };   // 관심 빼기는 사유 없이 확인만(서버 DELETE /institutions/{id}/my-watch, NEXT 117)
    if (!m.reason) return { canGo: false, why: '사유를 고르세요.' };
    if (m.reason === 'ETC') {
      const t = String(m.etc || '').trim();
      if (!t) return { canGo: false, why: '기타 사유를 적으세요.' };
      if (t.length > kbb.ETC_MAX) return { canGo: false, why: '기타 사유는 ' + kbb.ETC_MAX + '자 이내로 적으세요.' };
    }
    if (m.busy) return { canGo: false, why: '' };
    return { canGo: true, why: '' };
  };
  kbb.addDialogHtml = function (m, o) {
    o = o || {};
    const yrs = (o.years || []).map(function (y) { return '<option value="' + esc(y) + '"' + (String(y) === String(m.year) ? ' selected' : '') + '>' + esc(y) + '년</option>'; }).join('');
    const tags = (o.tags || []).map(function (t) {
      return '<label class="hb-rd"><input type="radio" name="hb-a-tag" value="' + esc(t.code) + '"' + (t.code === m.tag ? ' checked' : '') + '> ' + esc(t.name) + '</label>';
    }).join('') + '<label class="hb-rd"><input type="radio" name="hb-a-tag" value=""' + (m.tag ? '' : ' checked') + '> 확인 필요</label>';   // 값 빈 칸(서버 NULL '-')은 맨 뒤 '확인 필요'(사용자 12-04)
    const watch = m.kind === 'WATCH';
    const kinds = o.noWatch ? '' : '<fieldset class="tm-fs"><legend>항목 (필수)</legend><div class="hb-opts"><label class="hb-rd"><input type="radio" name="hb-a-kind" value="GOAL"' + (watch ? '' : ' checked') + '> 목표 기관</label>' +
      '<label class="hb-rd"><input type="radio" name="hb-a-kind" value="WATCH"' + (watch ? ' checked' : '') + '> 관심 기관</label></div></fieldset>';
    return '<div class="modal-box tm-modal-box hb-dlg" role="dialog" aria-modal="true" aria-labelledby="hb-d-t"><h3 id="hb-d-t">' + (watch ? '관심 기관 추가' : '목표 기관 추가') + '</h3><div class="modal-scroll tm-m-body">' + kinds +
      '<div class="tm-reason-row"><label for="hb-a-q">기관 (필수)</label>' + (o.rec ? '<button type="button" class="hb-tag" id="hb-a-recbtn" aria-expanded="false" aria-controls="hb-a-rec">추천받기</button>' : '') + '</div>' +
      '<input type="text" id="hb-a-q" role="combobox" aria-expanded="false" aria-controls="hb-a-list" aria-autocomplete="list" aria-describedby="hb-a-pick" autocomplete="off" maxlength="40" placeholder="기관 이름을 2자 이상 적으세요" value="' + esc(m.q || '') + '">' +
      '<ul id="hb-a-list" class="hb-res" role="listbox" aria-label="기관 검색 결과"></ul><p id="hb-a-pick" class="tm-note" role="status">' + esc(m.pickText || '') + '</p>' +
      (o.rec ? '<div id="hb-a-rec" class="hb-rec" role="group" aria-labelledby="hb-a-rech" hidden></div>' : '') +
      '<div id="hb-a-box"></div>' +
      '<div id="hb-a-yrow"' + (watch ? ' hidden' : '') + '><div class="tm-reason-row"><label for="hb-a-year">목표 연도 (필수)</label></div><select id="hb-a-year">' + yrs + '</select></div>' +
      '<fieldset class="tm-fs" id="hb-a-fs"' + (watch ? '' : ' aria-describedby="hb-a-th"') + '><legend>구분 (선택)</legend><div class="hb-opts">' + tags + '</div><p id="hb-a-note" class="tm-note">' + esc(m.note || '') + '</p></fieldset>' +
      '<p id="hb-a-th" class="tm-note" style="margin-bottom:8px"' + (watch ? ' hidden' : '') + '>' + esc(kbb.PRIVATE_HELP) + '</p>' +   // 넣을 곳이 '내 관심'이면 숨김(문장이 목표 기준)
      '<div class="tm-reason-row"><label for="hb-a-memo">메모 (선택)</label><span id="hb-a-cnt" class="tm-count">0/' + kbb.MEMO_MAX + '</span></div>' +
      '<input type="text" id="hb-a-memo" maxlength="' + kbb.MEMO_MAX + '" aria-describedby="hb-a-cnt" value="">' +
      '<div id="hb-a-err" class="ap-err" role="alert"></div></div>' +
      '<div class="tm-m-actions"><span id="hb-a-why" class="tm-why"></span><button type="button" id="hb-a-cancel">취소</button>' +
      '<button type="button" id="hb-a-go" class="pp-next-btn" disabled aria-describedby="hb-a-why">' + (watch ? '내 관심에 넣기' : '목표에 넣기') + '</button></div></div>';
  };
  // 옮기기 확인 창(규격 6-11). kind = 'togoal'(관심→목표)만 연다. r = goalRow, o = { years:[선택할 연도], year(기본값) }. 목표→관심은 줄 단추가 없고 기관 상세 팝업 머리·띠로만 한다(사용자 11-26).
  kbb.MOVE_TITLE = { togoal: '목표로 옮기기' };
  kbb.moveGoText = function (kind) { return kbb.MOVE_TITLE[kind]; };
  kbb.moveState = function (m) {
    if (!Number(m.year)) return { canGo: false, why: '목표 연도를 고르세요.' };
    return m.busy ? { canGo: false, why: '' } : { canGo: true, why: '' };
  };
  kbb.moveDialogHtml = function (kind, r, o) {
    o = o || {};
    const sel = '<div class="tm-reason-row"><label for="hb-m-year">목표 연도 (필수)</label></div><select id="hb-m-year"><option value=""' + (o.year ? '' : ' selected') + '>고르세요</option>' +
      (o.years || []).map(function (y) { return '<option value="' + esc(y) + '"' + (String(y) === String(o.year) ? ' selected' : '') + '>' + esc(y) + '년</option>'; }).join('') + '</select>';
    const note = '내 관심 기관을 목표로 옮깁니다. 목표가 되면 팀의 목표 기관이 되고 내 관심에서는 빠집니다. 구분과 메모는 그대로 옮겨집니다. 옮긴 기록(누가·언제)은 남습니다.';
    return '<div class="modal-box tm-modal-box hb-dlg" role="dialog" aria-modal="true" aria-labelledby="hb-d-t"><h3 id="hb-d-t">' + kbb.MOVE_TITLE[kind] + ' — ' + esc(r.regionName) + ' ' + esc(r.name) + '</h3><div class="modal-scroll tm-m-body">' +
      '<p class="tm-note">' + note + '</p>' + (o.note ? '<p class="tm-note">' + esc(o.note) + '</p>' : '') + sel + '<div id="hb-m-err" class="ap-err" role="alert"></div></div>' +
      '<div class="tm-m-actions"><span id="hb-m-why" class="tm-why"></span><button type="button" id="hb-m-cancel">취소</button>' +
      '<button type="button" id="hb-m-go" class="pp-next-btn" aria-describedby="hb-m-why">' + esc(kbb.moveGoText(kind, o.year)) + '</button></div></div>';
  };
  // 사유 목록은 서버 코드표(GET /bid-targets의 codes.cancel_reasons)만 쓴다 — 코드를 화면이 지어내지 않는다. 기타의 코드는 'ETC'.
  kbb.cancelDialogHtml = function (r, o) {
    o = o || {};
    if (r.kind === 'WATCH') {   // 내 관심 빼기: 사유 칸 없이 확인만. 남의 관심·팀 목표는 그대로다.
      return '<div class="modal-box tm-modal-box hb-dlg" role="dialog" aria-modal="true" aria-labelledby="hb-d-t"><h3 id="hb-d-t">관심 기관에서 제외 — ' + esc(r.regionName) + ' ' + esc(r.name) + '</h3><div class="modal-scroll tm-m-body">' +
        '<p class="tm-note">내 관심 기관에서만 빠집니다. 다른 사람의 관심과 팀 목표에는 영향이 없습니다. 뺀 기록(누가·언제)은 남고, 다시 넣을 수 있습니다.</p>' +
        '<div id="hb-c-err" class="ap-err" role="alert"></div></div>' +
        '<div class="tm-m-actions"><span id="hb-c-why" class="tm-why"></span><button type="button" id="hb-c-cancel">취소</button>' +
        '<button type="button" id="hb-c-go" class="pp-danger" aria-describedby="hb-c-why">관심 기관에서 제외</button></div></div>';
    }
    const rs = (o.reasons || []).map(function (x) {
      return '<label class="hb-rd"><input type="radio" name="hb-c-rs" value="' + esc(x.code) + '"> ' + esc(x.name) + '</label>';
    }).join('');
    return '<div class="modal-box tm-modal-box hb-dlg" role="dialog" aria-modal="true" aria-labelledby="hb-d-t"><h3 id="hb-d-t">목표 기관에서 제외 — ' + esc(r.regionName) + ' ' + esc(r.name) + '</h3><div class="modal-scroll tm-m-body">' +
      '<p class="tm-note">제외한 기록(누가·언제·사유)은 남고, 같은 해에 다시 넣을 수 있습니다.</p>' +
      '<fieldset class="tm-fs"><legend>사유 (필수)</legend><div class="hb-opts v">' + rs + '</div>' +
      '<div class="hb-etc" id="hb-c-etcrow" hidden><div class="tm-reason-row"><label for="hb-c-etc">기타 사유 (필수)</label><span id="hb-c-cnt" class="tm-count">0/' + kbb.ETC_MAX + '</span></div>' +
      '<input type="text" id="hb-c-etc" maxlength="' + kbb.ETC_MAX + '" aria-describedby="hb-c-cnt" value=""></div></fieldset>' +
      '<div id="hb-c-err" class="ap-err" role="alert"></div></div>' +
      '<div class="tm-m-actions"><span id="hb-c-why" class="tm-why"></span><button type="button" id="hb-c-cancel">취소</button>' +
      '<button type="button" id="hb-c-go" class="pp-danger" disabled aria-describedby="hb-c-why">목표 기관에서 제외</button></div></div>';
  };

  // ── 서버 요청(쓰기 머리글은 기존 bankcontract.js와 같은 규칙) ──────────────────
  kbb.env = { fetch: null };   // 시험이 가짜 fetch를 꽂는다
  function getFetch() { return kbb.env.fetch || (typeof fetch === 'function' ? fetch : null); }
  kbb.headers = function (button) { return { 'Content-Type': 'application/json', 'X-Screen-Id': kbb.SCREEN, 'X-Button-Id': button }; };
  function post(url, button, body) {
    const f = getFetch();
    if (!f) return Promise.resolve({ status: 0, body: null });
    return f(url, { method: 'POST', headers: kbb.headers(button), body: JSON.stringify(body) })
      .then(function (r) { return r.json().catch(function () { return null; }).then(function (j) { return { status: r.status, body: j }; }); },
        function () { return { status: 0, body: null }; });
  }
  kbb.saveTarget = function (id, body, button) { return post('/institutions/' + encodeURIComponent(id) + '/bid-targets', button || kbb.BTN.add, body); };
  kbb.cancelTarget = function (id, no, body) { return post('/institutions/' + encodeURIComponent(id) + '/bid-targets/' + encodeURIComponent(no) + '/cancel', kbb.BTN.cancel, body); };
  // 내 관심 빼기(NEXT 117, 서버 DELETE /institutions/{id}/my-watch): 사유 없음, 내 관심이 없어도 200(멱등, changed:false). 버튼 이름은 목표 빼기와 같은 cancel_bid_target(서버 WATCH_OFF 허용값).
  kbb.unwatch = function (id) {
    const f = getFetch();
    if (!f) return Promise.resolve({ status: 0, body: null });
    return f('/institutions/' + encodeURIComponent(id) + '/my-watch', { method: 'DELETE', headers: kbb.headers(kbb.BTN.cancel) })
      .then(function (r) { return r.json().catch(function () { return null; }).then(function (j) { return { status: r.status, body: j }; }); },
        function () { return { status: 0, body: null }; });
  };
  kbb.unwatchOutcome = function (x) {
    // 200인데 본문을 못 읽었거나 changed가 false면 실제로 뺐는지 모른다 — '뺐습니다'라 하지 않고 목록을 다시 읽는다(nochange).
    if (x && x.status === 200) return x.body && x.body.changed !== false ? { kind: 'saved' } : { kind: 'nochange', msg: '이미 관심 기관에서 빠져 있는 기관입니다. 목록을 다시 불러왔습니다.' };
    return kbb.outcome(x, 'unwatch', {});
  };
  // 옮기기: 목표 ↔ 관심(버튼 move_to_goal·move_to_watch). body = { base_rev_no, to_kind_cd:'GOAL'|'WATCH', target_year? }
  kbb.moveTarget = function (id, no, body, button) { return post('/institutions/' + encodeURIComponent(id) + '/bid-targets/' + encodeURIComponent(no) + '/move', button, body); };
  // NEXT 105: 일괄 변경·자동 이월(입찰 현황판에서만 부른다)·협약 개시일. 버튼 이름은 tchange.BTN(서버 TargetUiIds) — kbb.BTN은 8개 그대로(시험이 고정).
  kbb.submitChanges = function (body, button) { return post('/bid-targets/changes', button || tc.BTN.change, body); };   // button = tc.BTN.values(구분·메모 일괄 수정)면 감사에 따로 남는다(NEXT 114)
  // 구분·메모 바로 저장 본문(NEXT 114, 보안 필수): 서버는 안 보낸 tag_cd·target_year·owner_emp_no를 null로 저장하므로 지금 값 전체로 담고 바꿀 칸만 덮어쓴다.
  // memo 키는 담지 않는다 — 서버가 '키 없음 = 지금 값 유지, "" = 지움'(keepUnsent)이라 옛 메모가 다시 검사받지 않는다(qa 11-25 P2-1). 메모를 바꿀 때만 over로 넘긴다.
  // 관심 기관은 연도가 없다(보내면 400).
  kbb.valueBody = function (r, over) {
    const b = { target_no: r.targetNo, base_rev_no: r.revNo, target_year: r.targetYear, tag_cd: r.tagCd, owner_emp_no: r.ownerEmpNo || null };
    if (r.kind === 'WATCH') delete b.target_year;
    return Object.assign(b, over || {});
  };
  kbb.carryTargets = function () { return post('/bid-targets/carry', tc.BTN.carry, {}); };
  kbb.saveTerm = function (id, body) { return post('/institutions/' + encodeURIComponent(id) + '/bid-terms', tc.BTN.term, body); };
  // 저장·빼기 응답 해석. 서버 문구(detail.message)를 그대로 쓰고, 409 DUP_TARGET·STALE·LIMIT·ALREADY_CANCELLED와 400·422는 문구만 다르게 나눈다.
  // 서버 문구는 한글이 든 것만 쓴다 — 영문 오류 문구('institution not found' 등)는 화면에 내보이지 않고 한국어 고정 문구로 바꾼다(qa 11-17 P3-12).
  function korMsg(m) { return /[가-힣]/.test(String(m || '')) ? String(m) : ''; }
  kbb.outcome = function (x, op, c) {
    c = c || {};
    const s = x ? x.status : 0, d = x && x.body ? x.body.detail : null, p = errtext.parse(d), msg = korMsg(p.message);
    if (s === 201) {   // 진행 중 제안이 있는 올해 입찰 종료 기관은 막지 않고 warning을 붙여 준다(INST_BID_CLOSED)
      const w = x.body && x.body.warning;
      return w && typeof w === 'object' && w.code === 'INST_BID_CLOSED' ? { kind: 'saved', warning: { code: 'INST_BID_CLOSED', basis: kbb.closedOf(w.basis) } } : { kind: 'saved' };
    }
    if (s === 200) return { kind: 'nochange', msg: '바뀐 내용이 없습니다.' };
    const dd = d && typeof d === 'object' ? d : {}, lat = dd.latest && typeof dd.latest === 'object' ? dd.latest : null;
    // 내 관심 → 목표 옮기기에서 같은 해 팀 목표와 겹친 경우: '넣지'가 아니라 '옮기지', 다음 행동(관심에서 빼기)까지 말한다. 서버는 내 관심을 지우지 않는다.
    if (s === 409 && p.code === 'DUP_TARGET' && op === 'move') return { kind: 'dup', code: p.code, msg: '옮기지 못했습니다 — 이미 ' + (c.year || '') + ' 목표에 있는 기관입니다. 내 관심에서 빼려면 [관심 기관에서 제외]를 쓰세요.' };
    if (s === 409 && p.code === 'DUP_TARGET') return { kind: 'dup', code: p.code, msg: op === 'add' ? kbb.dupText('GOAL') : '넣지 못했습니다 — 이미 ' + (c.year || '') + ' 목표에 있는 기관입니다.' };
    if (s === 409 && p.code === 'LIMIT') return { kind: 'limit', code: p.code, msg: msg || '이 기관의 목표 기록이 더 늘릴 수 없는 한도에 닿았습니다.' };
    // 관심은 사람별(NEXT 117): 서버는 관심 쪽 ALREADY_GOAL을 더 내지 않는다(팀 목표가 있어도 내 관심을 넣을 수 있다). ALREADY_WATCH = 내가 이미 넣은 관심(고정 문장 + 내 기록 번호만 쓴다 — 서버 글을 그대로 내보이지 않는다).
    if (s === 409 && p.code === 'ALREADY_WATCH') {
      // 목표→관심 옮기기 중 = 내 관심에 이미 있어 옮길 수 없다 — 다음 행동(목표는 그대로 두거나 내 관심을 먼저 빼기)을 말한다.
      if (op === 'move') return { kind: 'already', code: p.code, which: 'WATCH', year: 0, msg: '이 기관은 이미 내 관심 기관에 들어 있어 옮길 수 없습니다. 옮기려면 내 관심 탭에서 먼저 빼고 다시 시도하세요.', latest: lat ? { targetNo: lat.target_no, revNo: lat.rev_no } : null };
      return { kind: 'already', code: p.code, which: 'WATCH', year: 0, msg: kbb.dupMsg('WATCH'), latest: lat ? { targetNo: lat.target_no, revNo: lat.rev_no } : null };
    }
    if (s === 409 && p.code === 'INST_BID_CLOSED') {
      const b = kbb.closedOf(dd.basis), ny = Array.isArray(dd.next_years) ? dd.next_years.map(Number).filter(function (y) { return y > 0; }) : [];
      return { kind: 'closed', code: p.code, basis: b, nextYears: ny, msg: '올해 입찰이 끝난 기관입니다.' + (b ? ' 근거: ' + kbb.basisText(b) + '.' : '') + ' 올해 목표로는 넣을 수 없습니다.' };
    }
    if (s === 409 && p.code === 'CHANGE_PENDING') return { kind: 'stale', code: p.code, msg: '이 기관은 목표 변경 결재가 진행 중입니다. 결재가 끝난 뒤 다시 시도해 주세요. 목록을 다시 불러왔습니다.' };   // 관심 켬·끔·옮김·고침도 결재 중이면 막힌다(고정 문구)
    if (s === 409) return { kind: 'stale', code: p.code, msg: (msg ? msg + ' ' : '') + '목록을 다시 불러왔습니다.' };
    if (s === 400 || s === 422) return { kind: 'field', code: p.code, msg: msg || '입력한 내용을 확인하세요.' };
    if (s === 403 && p.code === 'APPROVAL_REQUIRED') return { kind: 'stale', code: p.code, msg: c && c.past ? tc.PAST_EDIT_MSG : tc.APPROVAL_NOW_MSG };   // c.past(지난해 목표의 구분·메모 저장)이면 결재 안내 대신 사실 문구 — 결재 경로가 없다(qa P2-1). 결재 모드로 바뀐 서버 — 목록을 다시 읽어 모드를 바꾼다(NEXT 105 5-3)
    // 남의 관심 기록을 고치거나 옮기거나 빼려 했다(NEXT 117). 내 관심만 보이므로 보통은 오래된 화면 — 목록을 다시 읽는다('stale').
    if (s === 403 && p.code === 'NOT_WATCH_OWNER') return { kind: 'stale', code: p.code, msg: '다른 사람의 관심 기관은 바꿀 수 없습니다. 내 관심 기관만 바꿀 수 있어 목록을 다시 불러왔습니다.' };
    if (s === 401 || s === 403) return { kind: 'denied', msg: msg || (s === 401 ? '로그인이 필요합니다. 다시 로그인하세요.' : '올해 목표 기관은 영업부서만 넣고 고치고 뺄 수 있습니다.') };
    if (s === 404) return { kind: 'error', msg: msg || '기관을 찾지 못했습니다.' };
    if (s === 0) return { kind: 'error', msg: '서버에 연결되지 않아 저장하지 못했습니다. 다시 시도하세요.' };
    return { kind: 'error', msg: msg || '저장하지 못했습니다(오류 ' + s + '). 다시 시도하세요.' };
  };
  kbb.flashAdded = function (name, year) { return name + dash.josaEul(name) + ' ' + year + ' 목표 기관에 넣었습니다.'; };
  kbb.flashTag = function (name, tagName) { return name + '의 구분을 \'' + tagName + '\'' + josaRo(tagName) + ' 바꿨습니다. 결재 없이 반영되고, 바꾼 사람·시각은 기록에 남습니다.'; };   // 알림 띠는 줄과 떨어져 있어 기관 이름을 넣는다(NEXT 114)
  kbb.flashCancelled = function (name, year) { return name + dash.josaEul(name) + ' ' + year + ' 목표 기관에서 제외했습니다.'; };
  kbb.flashWatchAdded = function (name) { return name + dash.josaEul(name) + ' 내 관심 기관에 넣었습니다.'; };
  kbb.flashWatchCancelled = function (name) { return name + dash.josaEul(name) + ' 관심 기관에서 제외했습니다.'; };
  kbb.flashMoved = function (name, to, year) { return name + dash.josaEul(name) + (to === 'WATCH' ? ' 내 관심 기관으로 옮겼습니다.' : ' ' + year + ' 목표로 옮겼습니다.'); };
  kbb.warnFlash = function (w) { return w ? ' 올해 입찰이 끝난 것으로 기록되어 있습니다' + (w.basis ? '(근거: ' + kbb.basisText(w.basis) + ')' : '') + '. 진행 중인 제안이 있어 넣었습니다.' : ''; };

  // ── DOM ───────────────────────────────────────────────────────────
  const st = { preps: null, overview: null, prepSt: 'offline', ovSt: 'offline', prepCode: 0, ovCode: 0, err: '' };
  // 올해 목표 기관 상태: st = 'offline'|'loading'|'ok'|'denied'|'error', data = GET /bid-targets 응답, sum = { institutionId: 039 요약 항목 }, direct = endOpts().direct
  // tab = 'goal'|'watch', f = 화면 거르기(저장하지 않는다), sort = 탭마다 { key, dir }, wrows = 관심 줄(보이는 것), tbSig = 도구 줄을 다시 그려야 하는지 가르는 서명
  const gs = { year: 0, st: 'offline', code: 0, data: null, seq: 0, sumSt: 'idle', sum: {}, direct: {}, rows: [], wrows: [], goalAll: [], busy: false, focusNext: null, retryFocus: '', optSig: '',
    tab: 'goal', f: { q: '', tag: '', status: '', kind: '', stage: -1 }, sort: { goal: { key: 'due', dir: 'asc' }, watch: { key: 'next', dir: 'asc' } }, tbSig: '', just: null, seeInst: '' };
  let host = null, ac = null, LIST = [], ALL = null, OURS = [], G = null, BYID = {}, seq = 0, offNr = null, menu = null, dlg = null, pop = null, popInert = [], qTimer = null;
  gs.sel = tc.newSel(); gs.selMsg = ''; gs.carryTried = false; gs.carryTok = 0; gs.justIds = null;   // NEXT 105: 고른 줄·알림·자동 이월 한 번만·일괄 반영 강조
  gs.draft = {};   // 구분 바뀜 대기(저장 전) — 기관 id → { no, tagCd, tagName }
  let chd = null, trm = null, pnd = null, mmd = null;   // 일괄 요청 창·협약 개시일 창·결재 진행 중 창·메모 창(공통 .dlg, dlg.js)
  let prepDenied403 = false;   // /preps·/workflow/overview가 둘 다 403으로 확정된 계정 — 화면을 열 때마다 다시 부르지 않는다(계정이 바뀌면 onProfileChange가 푼다, design 11-17 7절)
  const U = dash.util;
  function $(id) { return host ? host.querySelector('#' + id) : null; }
  function canEditNow() { return gs.st === 'ok' && !!gs.data && !!gs.data.can_edit; }   // 서버가 준 can_edit 하나로만 판정(버튼이 없어도 함수가 한 번 더 막는다 — qa 11-17)
  function KB() { return root.KB_VERIFIED; }
  function NX() { return root.KB_NEXT; }
  function endOpts() { return { lofin: root.LOFIN_2026, direct: gs.direct }; }   // direct = 직접 입력 금고 약정(/bank-contracts/summary의 국민은행 줄 term_to), 'region|name' → 'YYYY-MM-DD'
  // 다시 그리기 전 이 목록 안의 포커스(행·동작 버튼)를 기억했다가 같은 버튼으로 되돌린다(상세 팝업을 닫고 집계를 다시 받을 때 body로 떨어지지 않게). 세 목록 공통.
  // 복원 규칙(순수): a = { id, key, act, bid, sort }(포커스 요소의 속성). data-key·data-act·data-bid·data-sort가 하나라도 있으면 그것으로 짝을 찾고,
  // 없고 id가 있으면 id로 되돌리고(검색칸·탭·select), 둘 다 없으면 null — 아무 데도 옮기지 않는다(예전에는 속성이 없는 요소를 '첫 버튼'으로 옮겼다, qa 11-17 P1-1).
  kbb.focusPlan = function (a) {
    a = a || {};
    if (a.key || a.act || a.bid || a.sort || a.stage) {
      const p = { key: a.key || '', act: a.act || '', bid: a.bid || '', sort: a.sort || '' };
      if (a.stage) p.stage = String(a.stage);   // 제안 진행 단계 버튼(data-stage)은 다시 그린 뒤 같은 단계 버튼으로 돌아온다(qa 11-17 N-2)
      return p;
    }
    if (a.id) return { id: String(a.id) };
    return null;
  };
  function keepFocus(sc) {
    const ae = typeof document !== 'undefined' ? document.activeElement : null;
    if (!sc || !ae || !ae.getAttribute || !sc.contains(ae)) return null;
    return kbb.focusPlan({ id: ae.id || '', key: ae.getAttribute('data-key') || '', act: ae.getAttribute('data-act') || '', bid: ae.getAttribute('data-bid') || '', sort: ae.getAttribute('data-sort') || '', stage: ae.getAttribute('data-stage') || '' });
  }
  function restoreFocus(sc, keepKey) {
    if (!keepKey || !sc) return;
    // 다시 그린 뒤에도 포커스가 이 목록 안에 멀쩡히 있으면(paintToolbar가 id로 이미 되돌렸거나 요소를 다시 만들지 않았다) 덮어쓰지 않는다.
    const ae = typeof document !== 'undefined' ? document.activeElement : null;
    if (ae && ae !== document.body && ae !== sc && sc.contains(ae)) return;
    if (keepKey.id) {
      const el = sc.querySelector('#' + keepKey.id);
      if (el && el.focus) el.focus();
      return;
    }
    const els = sc.querySelectorAll('button');
    for (let i = 0; i < els.length; i += 1) {
      const b = els[i];
      if ((b.getAttribute('data-key') || '') === keepKey.key && (b.getAttribute('data-act') || '') === keepKey.act && (b.getAttribute('data-bid') || '') === keepKey.bid && (b.getAttribute('data-sort') || '') === (keepKey.sort || '') && (b.getAttribute('data-stage') || '') === (keepKey.stage || '')) { b.focus(); break; }
    }
  }
  function activeIdSet() {
    const set = {};
    dash.activePreps(st.preps).forEach(function (p) { const id = idOf(p); if (id) set[id] = true; });
    return set;
  }

  // /preps·overview 결과를 화면 상태로: 단계 카드는 둘 중 하나만 받아도 그리고, 준비 중 목록은 /preps가 와야 그린다.
  function progressState() {
    if (!U.serverMode() || !U.hasEmp()) return { state: 'offline' };
    if (st.prepSt === 'loading' || st.ovSt === 'loading') return { state: 'loading' };
    const okP = st.prepSt === 'ok', okO = st.ovSt === 'ok';
    if (okP || okO) return { state: 'ok', stages: dash.stageCounts(okP ? st.preps : null, okO ? st.overview : null) };
    const code = st.ovCode || st.prepCode;
    if (code === 401 || code === 403) return { state: 'denied', code: code };
    return { state: 'error' };
  }
  function panelState() {
    const base = progressState();
    if (base.state !== 'ok' || st.prepSt === 'ok') return base;
    return { state: (st.prepCode === 401 || st.prepCode === 403) ? 'denied' : 'error', code: st.prepCode };
  }

  function renderBanner() {
    const el = $('hb-err');
    if (!el) return;
    let t = st.err;
    if (!t && !U.serverMode()) {
      t = (root.location && root.location.protocol === 'file:')
        ? '서버에 연결되지 않은 파일 모드입니다. 내장 자료만 보여 주며 진행 건수와 [제안 사전준비]는 쓸 수 없습니다.'
        : '서버의 기관 정보를 불러오지 못해 내장 자료만 보여 줍니다. 제안 진행 표시와 [제안 사전준비]는 쓸 수 없습니다. <button type="button" id="hb-reload">다시 불러오기</button>';
    }
    el.innerHTML = t && st.err ? esc(st.err) : t;
    el.setAttribute('role', st.err || (root.location && root.location.protocol !== 'file:') ? 'alert' : 'status');
    el.style.display = el.innerHTML ? '' : 'none';
  }

  // 1번 구획: 협약 중인 기관 — 머리(큰 숫자·종류별 내역·와플) + 협약 종료일 순 목록 + 각주
  function selYears() {
    const y0 = U.todayDate().getFullYear();
    return gs.data && Array.isArray(gs.data.selectable_years) && gs.data.selectable_years.length ? gs.data.selectable_years.map(Number) : [y0, y0 + 1, y0 + 2];
  }
  // 협약 중인 기관은 모달 팝업(규격 6-10)에서 보인다. 자료(G)는 팝업이 닫혀 있어도 늘 계산한다 — 빈 후보·상세 팝업이 쓴다.
  function renderOurs() {
    G = kbb.groups(OURS, U.todayDate(), KB(), NX(), endOpts());
    const btn = $('hb-ours-btn');
    if (btn) { btn.innerHTML = '협약 중인 기관 <b>' + kbb.summary(OURS, KB(), NX()).total + '</b>곳'; btn.removeAttribute('aria-disabled'); }   // 자료를 받으면 해제(받기 전에는 눌러도 열리지 않는다 — design 11-17 P3-3)
    const sc = $('hb-oscroll');
    if (!sc) return;
    const keepKey = keepFocus(sc);
    const act = activeIdSet();
    // 이미 걸린 줄은 칩, 종료가 선택 가능 연도 안이고 아직 목표·관심이 아니며 국민은행 확정·올해 입찰 종료가 아닌 줄만 [목표에 넣기](영업부서만)
    const goalIds = {}, watchIds = {};
    if (gs.st === 'ok' && gs.data) {
      (gs.data.items || []).forEach(function (t) { goalIds[String(t.institution_id)] = true; });
      (gs.data.watch_items || []).forEach(function (t) { watchIds[String(t.institution_id)] = true; });
    }
    const vy = gs.data && Number(gs.data.year) > 0 ? Number(gs.data.year) : 0;   // 종료 숨김은 보고 있는 목표 연도가 올해일 때만(서버 bid_closed와 같은 규칙, qa 11-19 P3-2)
    const yrs = selYears(), can = canEditNow(), closedNow = !vy || vy === U.todayDate().getFullYear() ? closedIdsNow() : {};
    const ul = function (items, lab) {
      return '<ul aria-labelledby="' + lab + '">' + items.map(function (it) {
        const id = String(it.rec.institutionId || ''), isNext = dash.oursKind(it.rec, KB(), NX()) === 'next';
        // 팀 목표와 내 관심은 따로 움직인다 — 칩은 있는 쪽 모두, 넣기 단추는 자기 쪽에 없을 때만(P2-1).
        const mark = [goalIds[id] ? (gs.data.year + ' 목표') : '', watchIds[id] ? '내 관심' : ''].filter(Boolean).join(' · ');
        return kbb.rowHtml(it, { verified: KB(), nextList: NX(), sum: (gs.sum || {})[id] || null, today: U.todayDate(), prepActive: !!(it.rec.institutionId && act[id]), mark: mark,
          canAdd: kbb.popCanAdd(it, { inGoal: !!goalIds[id], can: can, isNext: isNext, verified: KB(), closedIds: kbb.inProgress(it.rec, st.preps, st.overview) ? null : closedNow, years: yrs }),   // 제안 진행 중이면 숨기지 않는다(추가 창 computeWarn 'progress'와 같게)
          canWatch: kbb.popCanWatch(it, { inWatch: !!watchIds[id], can: can, verified: KB(), noWatch: noWatchNow() }) });
      }).join('') + '</ul>';
    };
    let h = '';
    if (G.soon.length) h += '<div class="db-grp" id="hb-g1">' + kbb.soonLabel(G.soon.length, G.pastN) + '</div>' + ul(G.soon, 'hb-g1');
    if (G.later.length) h += '<div class="db-grp" id="hb-g2">' + kbb.laterLabel(G.later.length) + '</div>' + ul(G.later, 'hb-g2');
    if (G.unk.length) h += '<div class="db-grp" id="hb-g3">' + kbb.unkLabel(G.unk.length) + '</div>' + ul(G.unk, 'hb-g3');
    if (G.next.length) h += '<div class="db-grp" id="hb-g4">' + kbb.nextLabel(G.next.length) + '</div>' + ul(G.next, 'hb-g4');
    sc.innerHTML = h || '<p class="db-state">' + esc(kbb.OURS_EMPTY) + '</p>';
    restoreFocus(sc, keepKey);
    const c = kbb.summary(OURS, KB(), NX());
    const fig = $('hb-ofig');
    if (fig) fig.innerHTML = kbb.figHtml(c, G.soon.length);
    const sum = $('hb-osum');
    if (sum) sum.innerHTML = kbb.breakdownHtml(c);
    renderWaffle();
    const foot = $('hb-ofoot');
    if (foot) foot.innerHTML = kbb.footBoxHtml(dash.OURS_SCOPE, kbb.bankUnknownN(LIST));
    renderOursHead();
    const box = $('hb-ours');
    if (box) box.setAttribute('aria-busy', 'false');
  }
  // 접힌 구획의 요약 줄: '협약 중인 기관 27곳 · 협약 종료 1년 안 8곳 · 그중 목표 4곳'
  function targetIds() {
    const set = {};
    if (gs.st === 'ok' && gs.data && Array.isArray(gs.data.items)) gs.data.items.forEach(function (t) { set[String(t.institution_id)] = true; });
    return set;
  }
  function renderOursHead() {
    const el = $('hb-osm');
    if (!el || !G) return;
    const ids = targetIds();
    const goalN = gs.st === 'ok' ? G.soon.filter(function (it) { return ids[String(it.rec && it.rec.institutionId || '')]; }).length : null;
    el.innerHTML = kbb.oursHeadHtml(kbb.summary(OURS, KB(), NX()).total, G.soon.length, goalN);
  }

  // 1번 구획 머리의 와플(지자체 243곳 중 국민은행 협약 16곳). 자료가 비면 0곳 와플로 '모두 다른 은행'이라 말하지 않고 안내 한 줄만.
  function renderWaffle() {
    const el = $('hb-waf');
    if (!el) return;
    if (!(Array.isArray(KB()) && KB().length)) { el.innerHTML = '<p class="db-state">국민은행 금고 자료를 불러오지 못했습니다. 화면을 새로 고치세요.</p>'; return; }
    const kb = dash.kbCount(LIST, KB());
    el.innerHTML = '<span class="cap">국민은행 금고 협약 · 지자체 기준</span>' + dash.waffleHtml(kb) +
      '<p class="lg"><span><i class="k"></i>국민은행 <b>' + kb.confirmed + '</b></span><span><i></i>다른 은행 <b>' + kb.unconfirmed + '</b></span></p>';
  }

  // 한 줄의 [제안 확정] 판정: 상세 팝업과 같은 규칙(actionKind). 제안 진행 자료를 받는 중이면 'wait'.
  function actOf(rec) {
    if (kbb.inProgress(rec, st.preps, st.overview)) return 'open';   // 진행 기록이 있으면(/preps 또는 overview) [제안 확정] 대신 단계 배지(qa 11-17 P3-4)
    let act = dash.actionKind(rec, U.actCtx(), dash.activePreps(st.preps), root.prep, U.gateOpts());
    if (st.prepSt === 'loading' && act !== 'unavailable') act = 'wait';
    return act;
  }
  function badgeOf(rec) {
    const id = String(rec && rec.institutionId || ''), Pp = P();
    const e = kbb.prepEntries(st.preps, st.overview).filter(function (x) { return x.id === id; })[0];
    return e && e.row && Pp && Pp.listRowModel ? Pp.listRowModel(e.row).badge : { cls: 'pp-neutral', text: '사전준비 중' };
  }
  // ── 목표 표 ────────────────────────────────────────────────────────
  function goalYear() { return gs.year || U.todayDate().getFullYear(); }
  function yearList() {
    const y0 = U.todayDate().getFullYear();
    const ys = gs.data && Array.isArray(gs.data.selectable_years) && gs.data.selectable_years.length ? gs.data.selectable_years.slice() : [y0, y0 + 1];
    if (ys.indexOf(goalYear()) < 0) ys.unshift(goalYear());
    return ys;
  }
  function tagList() {
    const t = gs.data && gs.data.codes && Array.isArray(gs.data.codes.tags) ? gs.data.codes.tags : [];
    return t.length ? t : kbb.TAG_ORDER.map(function (c) { return { code: c, name: kbb.TAG[c] }; });
  }
  function tagOpts() { return { lofin: root.LOFIN_2026, verified: KB(), today: U.todayDate(), direct: gs.direct, sumById: gs.sum }; }
  function goalCtx() {
    const ps = panelState(), entries = {};
    if (ps.state === 'ok') kbb.prepEntries(st.preps, st.overview).forEach(function (e) { entries[e.id] = e; });
    return { byInst: BYID, sumById: gs.sum, today: U.todayDate(), verified: KB(), lofin: root.LOFIN_2026, entries: entries, prepOk: ps.state === 'ok', stopped: kbb.stoppedIds(st.preps), unsigned: kbb.unsignedIds(st.preps),
      snap: root.noticerec && root.noticerec.snap ? root.noticerec.snap() : null,
      delayDays: gs.data && Number(gs.data.delay_days) > 0 ? Number(gs.data.delay_days) : kbb.DELAY_DEFAULT, actOf: actOf, years: selYears(), year: gs.data && Number(gs.data.year) > 0 ? Number(gs.data.year) : 0 };
  }
  // 옛 서버(관심 기관 기능 044 없음): 목록을 받았는데 watch_items가 배열이 아니다 — 관심 탭·[관심 기관으로…]·관심 추가를 숨긴다(qa 11-17 P3-2)
  function noWatchNow() { return gs.st === 'ok' && !!gs.data && !Array.isArray(gs.data.watch_items); }
  function watchTabNow() { return gs.tab === 'watch' && !noWatchNow(); }   // 관심 탭을 보는 중(옛 서버는 관심 탭이 없다)
  // 목표·관심 어느 쪽이든 이미 걸린 기관(빈 후보에서 뺀다)
  function takenIds() {
    const set = targetIds();
    if (gs.st === 'ok' && gs.data && Array.isArray(gs.data.watch_items)) gs.data.watch_items.forEach(function (t) { set[String(t.institution_id)] = true; });
    return set;
  }
  function renderTop() {
    const ok = gs.st === 'ok' && !!gs.data, can = ok && !!gs.data.can_edit;
    const add = $('hb-add');
    if (add) {
      add.hidden = !can;
      const lab = watchTabNow() ? '관심 기관 추가' : '목표 기관 추가';   // 위쪽 큰 단추 = 지금 탭에 넣기(사용자 12-06). 같은 노드·같은 모양, 글자와 동작만 바뀐다
      if (add.textContent !== lab) add.textContent = lab;
    }
    const ro = $('hb-ro'); if (ro) ro.hidden = !(ok && !can);
    const sel = $('hb-year');
    if (sel) {
      const ys = yearList(), sig = ys.join(',') + '|' + goalYear();
      if (sig !== gs.optSig) { sel.innerHTML = ys.map(function (y) { return '<option value="' + esc(y) + '">' + esc(y) + ' 목표</option>'; }).join(''); sel.value = String(goalYear()); gs.optSig = sig; }
      sel.disabled = gs.st === 'offline';
    }
  }
  // 방금 넣거나 옮긴 줄(·관심 탭)을 잠깐 강조한다(.hb-just). 받는 중이면 기다린다. 4초 뒤 클래스를 뗀다(동작 줄이기에서는 정지 틴트가 이때 사라진다).
  function applyJust() {
    const j = gs.just;
    if (!j || gs.st === 'loading') return;
    gs.just = null;
    let el = null;
    if (j.tab) el = $('hb-tab-' + j.tab);
    else if (j.inst) {
      const sc = $('hb-goals'), bs = sc ? sc.querySelectorAll('button.hb-nm') : [];
      for (let i = 0; i < bs.length; i += 1) { if (bs[i].getAttribute('data-inst') === j.inst) { el = bs[i].closest ? bs[i].closest('tr') : null; break; } }
    }
    if (!el || !el.classList) return;
    el.classList.add('hb-just');
    setTimeout(function () { el.classList.remove('hb-just'); }, 4000);
  }
  // 결과 알림의 [관심 탭에서 보기]: 버튼만 떼고(문장은 두어 같은 말을 다시 읽지 않게) 그 줄로 간다. 관심 탭으로 넘어가고 줄에 포커스·강조.
  function seeWatch() {
    const a = $('hb-flash-act'); if (a) a.innerHTML = '';
    showRow('watch', gs.seeInst || '', 0);
  }
  // 줄 누른 뒤 포커스를 옮길 곳(추가한 기관의 이름·뺀 뒤 다음 줄 이름, 없으면 [목표 기관 추가])
  function applyFocusNext() {
    const f = gs.focusNext;
    if (!f || gs.st === 'loading') return;
    gs.focusNext = null;
    if (f.note) {   // 목표→관심으로 옮긴 뒤: 그 줄은 이 표에 없다 — 결과 알림의 [관심 탭에서 보기]로(없으면 [목표 기관 추가]). design 11-19 4-4
      const nb = $('hb-see-watch'), ad = $('hb-add'), tg = nb || (ad && !ad.hidden ? ad : null);
      if (tg && tg.focus) tg.focus();
      return;
    }
    let el = null;
    const sc = $('hb-goals');
    if (f.inst && sc) {
      const bs = sc.querySelectorAll('button.hb-nm');
      for (let i = 0; i < bs.length; i += 1) { if (bs[i].getAttribute('data-inst') === f.inst) { el = bs[i]; break; } }
    }
    // 방금 넣거나 옮긴 줄이 거르기(검색·구분·상태·종류·단계)에 가려졌으면 거르기를 풀고 한 번 더 그려 그 줄로 간다(qa 11-17 P2-2).
    if (!el && f.reveal && f.inst && gs.st === 'ok' && kbb.filterOn(gs.f)) {
      gs.f = { q: '', tag: '', status: '', kind: '', stage: -1 };
      clearQInput();
      gs.focusNext = { inst: f.inst };
      cancelQ();
      renderGoals();
      return;
    }
    if (!el) { const a = $('hb-add'); if (a && !a.hidden) el = a; }
    if (el && el.focus) el.focus();
  }
  // [다시 시도]를 누른 뒤 다시 그리면 눌렀던 버튼이 사라져 포커스가 body로 떨어진다 — 받기가 끝나면 같은 버튼(또 실패)이나 표 영역(성공)으로 돌려놓는다(qa 11-17 P3-7).
  function applyRetryFocus() {
    const id = gs.retryFocus;
    if (!id) return;
    if (id === 'hb-gretry' ? gs.st === 'loading' : (st.prepSt === 'loading' || st.ovSt === 'loading')) return;
    gs.retryFocus = '';
    const el = $(id) || $('hb-goals');
    if (el && el.focus) el.focus();
  }
  // 표 도구 줄: 구조(탭·선택값·단계 칩·건수)가 같으면 건수·[거르기 풀기]·검색칸 표시만 고친다 — 한글 입력 중 검색칸을 다시 만들면 입력(조합)이 끊긴다.
  function paintToolbar(v) {
    const tb = $('hb-tb');
    if (!tb) return;
    const f = v.f, sig = [v.tab, v.nGoal, v.nWatch, f.tag, f.status, f.kind, f.stage, v.canEdit, v.loaded, v.noWatch, v.wsum && v.wsum.judged ? v.wsum.notice : -1].join('|');
    const setCnt = function (c) { const h = kbb.cntHtml(v.shown, v.total); if (c && c.hbH !== h) { c.innerHTML = h; c.hbH = h; } };   // 같으면 다시 쓰지 않는다(같은 말을 또 읽지 않게)
    if (sig === gs.tbSig && tb.firstChild) {
      setCnt($('hb-cnt'));
      const x = $('hb-fclear'); if (x) x.hidden = !kbb.filterOn(f);
      const q = $('hb-q'); if (q) q.classList.toggle('on', !!String(f.q || '').trim());
      return;
    }
    gs.tbSig = sig;
    const ae = typeof document !== 'undefined' ? document.activeElement : null, keep = ae && tb.contains(ae) ? ae.id : '';
    // #hb-cnt(role=status)는 도구 줄을 다시 만들어도 같은 노드를 떼었다 되꽂는다 — 새 노드면 스크린 리더가 바뀐 건수를 알리지 못한다(design 11-17 P2-1).
    let cnt = $('hb-cnt');
    if (cnt && cnt.parentNode) cnt.parentNode.removeChild(cnt);
    if (cnt) gs.cntEl = cnt; else cnt = gs.cntEl;
    tb.innerHTML = v.loaded ? kbb.toolbarHtml(v) : '';
    const fresh = $('hb-cnt');
    if (fresh && cnt && fresh.parentNode) fresh.parentNode.replaceChild(cnt, fresh);
    setCnt($('hb-cnt'));
    if (keep) { const el = $(keep); if (el && el.focus) el.focus(); }
  }
  function renderGoals() {
    const ts = $('hb-ts');
    if (!ts || !ALL) return;
    const sc = $('hb-goals'), keepKey = keepFocus(sc);
    const ok = gs.st === 'ok' && !!gs.data, ctx = goalCtx(), ps = panelState(), prepCode = ps.code || st.prepCode || st.ovCode || 0;
    // 전체 줄 모델(거르기 전): 목표 줄·목표 밖 준비 줄·관심 줄. 띠·단계 수는 전체 모델로 세고, 표는 거른 뒤 정렬한다.
    let rows = [], out = [], wrows = [];
    if (ok) {
      rows = kbb.goalRows(gs.data.items, ctx);
      wrows = kbb.goalRows(gs.data.watch_items, ctx);
      const ids = takenIds();
      if (ctx.prepOk) out = kbb.outRows(kbb.prepRows(st.preps, st.overview, LIST, U.todayDate()), ids, ctx);
    }
    const noWatch = noWatchNow();
    const wsum = kbb.watchSummary(wrows, !!ctx.snap);   // 관심 탭 칩·바닥 줄의 수(거르기 전 줄 전체, design 11-25 6-3·6-4)
    if (noWatch && gs.tab === 'watch') gs.tab = 'goal';   // 옛 서버에는 관심 탭이 없다
    const mode = ok ? tc.modeOf(gs.data) : null;   // NEXT 105: DIRECT·APPROVAL이면 고르기 열 + 바닥 띠. 옛 서버·보기 전용은 null
    if (ok) tc.reconcile(gs.sel, rows, wrows, Number(gs.data.year));   // 잠겼거나 사라진 줄은 고른 것에서 빼고 남은 줄의 기록 번호는 제자리 갱신
    if (ok && !mode && tc.selCount(gs.sel)) tc.clearSel(gs.sel);   // 응답이 ok이고 모드가 없다고 확정됐을 때만 비운다 — 로딩·오류 중에는 고른 줄을 지킨다(STALE 뒤 새 기록 번호로 갱신)
    if (ok) tc.pruneDrafts(gs.draft, gs.sel);
    const watch = gs.tab === 'watch', canEdit = ok && !!gs.data.can_edit;
    const total = watch ? wrows.length : rows.length + out.length, f = gs.f, sorted = gs.sort[watch ? 'watch' : 'goal'];
    const fx = watch ? Object.assign({}, f, { stage: -1, kind: '' }) : f;   // 단계·종류는 목표 탭에만 있다
    const dRows = kbb.sortBy(kbb.filterRows(watch ? wrows : rows, fx), sorted.key, sorted.dir);
    const dOut = watch ? [] : kbb.sortBy(kbb.filterRows(out, f), sorted.key, sorted.dir);
    gs.rows = dRows.concat(dOut); gs.wrows = watch ? dRows : [];
    gs.goalAll = rows;   // 거르기·탭과 무관한 그 기관의 목표 자료 전체([관심 기관으로…] 판정용, qa 11-25 P2-2)
    const allRows = rows.concat(out), counts = kbb.stageCounts(allRows);
    ts.setAttribute('role', 'tabpanel');
    if (ok) ts.setAttribute('aria-labelledby', 'hb-tab-' + gs.tab); else ts.removeAttribute('aria-labelledby');   // 도구 줄(탭)이 있을 때만 — 없는 id를 가리키지 않는다(qa 11-17 P3-4)
    ts.innerHTML = kbb.goalTableHtml({ canNotice: noticeMenuOn(), st: gs.st, code: gs.code, year: goalYear(), tab: gs.tab, rows: dRows, out: dOut, canEdit: canEdit, prep: ps.state, prepCode: prepCode,
      sort: sorted, total: total, filtered: total > 0 && kbb.filterOn(fx), noWatch: noWatch, nGoal: rows.length, nOut: out.length, selCol: !!mode, picked: tc.pickedMap(gs.sel), drafts: gs.draft, canTag: canValueEdit, canAim: canAimEdit, y0: U.todayDate().getFullYear() });
    paintToolbar({ tab: gs.tab, nGoal: rows.length, nWatch: wrows.length, f: f, stageName: f.stage >= 0 ? kbb.stageName(f.stage) : '', shown: dRows.length + dOut.length, total: total, canEdit: canEdit, loaded: ok, noWatch: noWatch, wsum: wsum });
    const band = $('hb-band');
    if (band) {
      band.innerHTML = kbb.bandHtml(kbb.bandModel(rows, { prepOk: ctx.prepOk, delayDays: ctx.delayDays }), { year: goalYear(), loaded: ok, loading: gs.st === 'loading', prep: ps.state, prepCode: prepCode }) +
        kbb.stagesHtml(counts, { ok: ok && ctx.prepOk, active: f.stage, why: ok ? kbb.prepWhy(ps.state, prepCode) : '', nOut: out.length, outCounts: kbb.stageCounts(out), sub: kbb.subCounts(allRows), end: kbb.endCounts(allRows), unplaced: kbb.unkCount(allRows) });
      band.setAttribute('aria-busy', gs.st === 'loading' || gs.reloading ? 'true' : 'false');
      band.setAttribute('aria-label', goalYear() + ' 목표 요약');
    }
    const ft = $('hb-tf'); if (ft && ALL) ft.innerHTML = watch && ok && !noWatch ? kbb.watchFootHtml(wsum) : kbb.goalFootHtml(ALL.notice.length);   // 관심 탭은 공고 판정 기준 한 줄, 목표 탭은 공고 현황 링크
    const box = $('hb-goals'); if (box) skel.sync(box, gs.st === 'loading' || !!gs.reloading, gs.st === 'loading' ? (gs.tab === 'watch' ? '관심 기관' : '목표 기관') : '');
    paintSel();   // 머리 체크박스 상태·바닥 띠(restoreFocus·applyFocusNext 앞 — 시험이 이 둘의 연속을 지킨다)
    renderTop();
    renderOursHead();
    restoreFocus(sc, keepKey);
    applyFocusNext();
    applyJust();
    applyRetryFocus();
    applyReveal();
  }
  // 다른 화면(지도 팝업·입찰 공고 현황·포털 상세)의 [제안 준비 시작](목표 기관) 또는 [입찰 현황판에서 열기](아니면): 현황판을 열고 그 기관 줄로 스크롤해 체크박스에 포커스를 준다(사용자 11-25 A).
  // 고른 기관이 0곳이면 그 줄을 골라 둔다([제안 사전준비]가 바로 켜진다). 이미 고른 기관이 있으면 고르기는 바꾸지 않는다 — 남의 선택을 조용히 지우지 않는다.
  // 목록을 받기 전이면 gs.reveal에 담아 두었다가 첫 그림 뒤에 한 번만 처리한다(15초 지나면 버린다).
  function applyReveal() {
    const rv = gs.reveal;
    if (!rv || !host || gs.st !== 'ok') return;
    gs.reveal = null;
    if (Date.now() - rv.t > 15000) return;
    if (gs.tab !== 'goal' || kbb.filterOn(gs.f)) {   // 줄이 거르기에 가려지지 않게 처음 상태로
      cancelQ(); gs.tab = 'goal'; gs.f = { q: '', tag: '', status: '', kind: '', stage: -1 };
      clearQInput(); renderGoals();
    }
    const r = (gs.rows || []).filter(function (x) { return x.id === rv.id && !x.out; })[0];
    if (!r) {   // 이 연도 목표에 없으면 현황판만 열린다 — 무엇을 해야 하는지 상태 줄로 알린다(qa P2-4)
      const rc = BYID[rv.id], nm = rc && rc.name ? String(rc.name) : '';
      flash((nm ? nm + tc.eun(nm) : '이 기관은') + ' ' + goalYear() + '년 목표 기관이 아닙니다. [목표 기관 추가]로 넣고 결재가 끝나면 [제안 사전준비]를 할 수 있습니다.');
      return;
    }
    if (r.pend) flash('목표 기관 결재가 진행 중입니다. 결재가 끝나면 [제안 사전준비]를 할 수 있습니다.');   // 결재 중인 줄은 고를 수 없다(design 11-25 9절). 목표 넣기 결재 대기 자료는 화면에 없어 이 줄(r.pend)만 판별한다
    if (tc.selCount(gs.sel) === 0 && tc.pickable(r)) { tc.pick(gs.sel, tc.entryOfRow(r)); gs.selMsg = ''; gs.selNote = ''; syncPickDom(); paintSel(); }
    const cb = Array.prototype.filter.call(host.querySelectorAll('input[data-pick]'), function (i) { return i.getAttribute('data-pick') === r.id; })[0];
    if (cb) { if (cb.scrollIntoView) cb.scrollIntoView({ block: 'center' }); if (cb.focus) cb.focus(); }
  }
  kbb.revealGoal = function (id) { gs.reveal = { id: String(id || ''), t: Date.now() }; applyReveal(); };

  function renderAll() {
    const asof = $('hb-asof');
    if (asof) asof.textContent = logic.localDateStr(U.todayDate());
    renderBanner(); renderOurs(); renderGoals();
  }

  function refreshData() {
    LIST = U.dataList();
    ALL = dash.model(LIST, U.todayDate());
    OURS = kbb.ours(LIST, KB(), undefined, NX());
    BYID = {};
    logic.dedupeByInstitution(LIST).forEach(function (r) { if (r.institutionId) BYID[String(r.institutionId)] = r; });
    gs.direct = kbb.directEnds(gs.sum, BYID);
    renderAll();
  }

  function fetchJson(url) {
    return skel.get(url).then(function (r) {
      if (!r.ok) return { status: r.status === 401 || r.status === 403 ? 'denied' : 'error', code: r.status };
      return r.json().then(function (d) { return { status: 'ok', data: d }; });
    }).catch(function () { return { status: 'error', code: 0 }; });
  }
  function loadProgress() {
    if (!U.serverMode() || !U.hasEmp()) { st.prepSt = st.ovSt = 'offline'; st.preps = st.overview = null; renderOurs(); renderGoals(); return Promise.resolve(); }
    if (prepDenied403) {   // 이 계정은 제안 진행을 볼 수 없다고 이미 확정 — 다시 부르지 않는다(콘솔 403이 화면을 열 때마다 쌓이던 것)
      st.prepSt = st.ovSt = 'denied'; st.prepCode = st.ovCode = 403; st.preps = st.overview = null;
      renderOurs(); renderGoals();
      return Promise.resolve();
    }
    const my = ++seq;
    st.prepSt = st.ovSt = 'loading';
    renderGoals();
    return Promise.all([fetchJson('/preps'), fetchJson('/workflow/overview')]).then(function (res) {
      if (my !== seq || !host) return;
      const p = res[0], o = res[1];
      st.prepSt = p.status; st.prepCode = p.code || 0; st.preps = p.status === 'ok' ? (Array.isArray(p.data) ? p.data : (p.data && p.data.items) || []) : null;
      st.ovSt = o.status; st.ovCode = o.code || 0; st.overview = o.status === 'ok' ? o.data : null;
      if (p.status === 'denied' && o.status === 'denied' && p.code === 403 && o.code === 403) prepDenied403 = true;
      renderOurs(); renderGoals();
    });
  }
  // 올해 목표 기관(GET /bid-targets?year=)과 전 기관 금고 약정 요약(GET /bank-contracts/summary, 처음 한 번). 요약을 못 받아도 표는 그린다(현 금고 은행은 행안부 자료·'확인 안 됨').
  function loadGoals() {
    if (!U.serverMode() || !U.hasEmp()) { gs.st = 'offline'; gs.data = null; gs.reloading = false; if (gs.gate) gs.gate.end(); renderGoals(); return Promise.resolve(); }
    const my = ++gs.seq, needSum = gs.sumSt !== 'ok';
    const again = gs.st === 'ok' && !!gs.data && Number(gs.data.year) === Number(goalYear());   // 같은 조건 다시 불러오기(저장 뒤 등): 옛 값을 두고 aria-busy만
    if (again) gs.reloading = true; else { gs.st = 'loading'; gs.reloading = false; }   // 표시용 — 저장 잠금 gs.busy는 건드리지 않는다(qa F1)
    if (needSum) gs.sumSt = 'loading';
    if (!gs.gate) gs.gate = skel.gate({ slow: function (on) { skel.slowBand($('hb-goals'), on); } });
    gs.gate.start(again ? 'refresh' : 'first');
    renderGoals();
    return Promise.all([fetchJson('/bid-targets?year=' + encodeURIComponent(goalYear())), needSum ? fetchJson('/bank-contracts/summary') : Promise.resolve(null)]).then(function (res) {
      if (my !== gs.seq || !host) return;
      gs.gate.end(); gs.reloading = false;
      const t = res[0], s = res[1];
      if (s) {
        if (s.status === 'ok') {
          gs.sum = {};
          ((s.data && s.data.items) || []).forEach(function (x) { if (x && x.institution_id) gs.sum[String(x.institution_id)] = x; });
          gs.sumSt = 'ok';
          gs.direct = kbb.directEnds(gs.sum, BYID);
        } else gs.sumSt = 'error';
      }
      gs.st = t.status; gs.code = t.code || 0; gs.data = t.status === 'ok' && t.data ? t.data : null;
      if (t.status === 'ok' && !gs.data) gs.st = 'error';
      if (gs.data && dash.setGoals) dash.setGoals(gs.data);   // 올해 목표 기관 집합 공유(사용자 11-19 Q2) — 올해가 아닌 연도 응답은 setGoals가 무시한다
      renderGoals(); renderOurs();   // 협약 종료일이 직접 입력 값으로 바뀌었을 수 있어 1번 목록도 다시 그린다
      applyJustMany();                              // NEXT 105: 일괄 반영한 줄 강조
      if (dlg && dlg.kind === 'add') paintAdd();    // 모드가 바뀌었으면 추가 창의 단추 글자도(APPROVAL_REQUIRED 뒤)
      maybeCarry();                                 // carry_due > 0이면 자동 이월 한 번(이 화면에서만)
    });
  }

  // act === 'watch'이면 알림 옆에 [관심 탭에서 보기]. 문장은 textContent, 버튼은 고정 마크업. 알림 띠(#hb-note)는 문장이 있을 때만 보인다(숨겼다 켜는 것은 예전 .db-flash:empty와 같은 패턴).
  // kind === 'info'이면 '안내' 변형: ✓ 아이콘 없이 글자만(꺼진 단추를 눌렀을 때 이유 — 성공처럼 보이지 않게, design 11-25 P2-2). 다른 호출은 kind 없이 그대로.
  function flash(msg, act, kind) {
    const n = $('hb-note'); if (n) { n.hidden = !msg; n.classList.toggle('info', kind === 'info'); }   // 띠를 먼저 보이게 한 뒤 글을 넣는다(role=status가 보이는 상태에서 바뀐 글을 읽도록, qa 11-19 P3-3)
    const f = $('hb-flash'); if (f) f.textContent = msg || '';
    const a = $('hb-flash-act'); if (a) a.innerHTML = msg && act === 'watch' ? kbb.seeWatchHtml() : '';
    if (a && msg && act && act !== 'watch') a.innerHTML = tc.actHtml(act);   // NEXT 105: 결재함에서 보기·넘어온 기관만 보기(고정 마크업)
    if (n && msg && n.scrollIntoView) n.scrollIntoView({ block: 'nearest' });
  }

  function goNotice(key) {
    const A = root.app, N = root.nav;
    if (!A || !A.openNavItem || !N) return false;
    const ok = A.openNavItem(N.NOTICE_ID);
    if (ok && key && dash.selectKey) dash.selectKey(key);
    return ok;
  }
  // 입찰 공고 현황으로 간다. 못 열면(둘러보기·파일 모드·탭이 가득 참 등) 안내를 띄운다.
  function openNotice(key) {
    if (goNotice(key)) { flash(''); return true; }
    flash('입찰 공고 현황을 열 수 없습니다. 왼쪽 메뉴의 [입찰 공고 현황]에서 여세요.');
    return false;
  }
  // 관심 탭 바닥의 [공고 예정일 경과 보기]: 입찰 공고 현황을 열고 [공고 예정일 경과] 탭(미처리 보기)으로. dashboard.showPast가 이미 공개돼 있어 dashboard.js는 고치지 않는다(overdue.js goNotice와 같은 길).
  function openOverdue() {
    if (goNotice('')) { const D = root.dashboard; if (D && D.showPast) D.showPast(); flash(''); return true; }
    flash('입찰 공고 현황을 열 수 없습니다. 왼쪽 메뉴의 [입찰 공고 현황]에서 여세요.');
    return false;
  }
  // 행·[제안 확정] 버튼 모두 상세 팝업을 연다(목록에서 바로 저장하지 않는다). focus = 'confirm'이면 팝업의 [제안 확정]으로 포커스를 옮긴다.
  function openOurs(btn, focus) {
    const key = btn.getAttribute('data-key');
    const pool = (G ? G.soon.concat(G.later, G.unk, G.next) : []).concat(gs.rows.concat(gs.wrows).map(function (r) { return r.it; }).filter(Boolean));
    let it = pool.filter(function (x) { return x.key === key; })[0];
    if (!it) { const rc = btn.getAttribute('data-inst') ? BYID[btn.getAttribute('data-inst')] : null; if (rc) it = dash.itemForRec(rc, U.todayDate()); }   // 빈 후보·관심 줄(기관 자료가 없으면 열지 않는다)
    if (!it) return;
    // 닫은 뒤 포커스(qa 11-17 P2-1): 구획(목표 표·협약 중인 기관 팝업)마다 맞는 fallback, opener가 사라졌으면 같은 구획에서 같은 data-key(+data-act) 요소를 다시 찾는다.
    // 협약 중인 기관 팝업의 줄을 누르면 팝업을 닫고(모달을 겹쳐 쌓지 않는다) 상세를 연다 — 상세를 닫으면 [협약 중인 기관] 버튼으로 돌아온다(규격 6-10).
    const colEl = btn.closest ? btn.closest('#hb-ours, #hb-goals') : null, colId = colEl && colEl.id ? colEl.id : 'hb-ours', act = btn.getAttribute('data-act') || '';
    const fromPop = colId === 'hb-ours';
    // 한 단계 뒤로(design 11-19 6-1): 협약 목록에서 연 상세의 [이전]·×·Esc는 목록을 다시 열고 보던 스크롤과 눌렀던 줄을 되살린다.
    // 막(바깥) 클릭은 전체 닫기라 opener([협약 중인 기관] 버튼)로 돌아간다. 목록 안의 [목표에 넣기]·[관심에 넣기](oadd·owatch)는 다음 묶음.
    let back = null;
    if (fromPop) {
      const sc = $('hb-oscroll'), top = sc ? sc.scrollTop : 0;
      back = { label: '협약 중인 기관 목록', go: function () {
        openPop();
        const sc2 = $('hb-oscroll'); if (sc2) sc2.scrollTop = top;
        const rows = pop ? Array.prototype.slice.call(pop.querySelectorAll('.hb-row')) : [];
        const row = rows.filter(function (x) { return x.getAttribute('data-key') === key; })[0];
        const tg = row || $('hb-ours-close'); if (tg && tg.focus) tg.focus();
      } };
      closePop(false);
    }
    dash.openDetail(it.rec, { opener: fromPop ? ($('hb-ours-btn') || btn) : btn, screen: 'bid_board', fallback: fromPop ? '#hb-ours-btn' : '#' + colId, focus: focus || '', back: back,
      refocus: function () { return fromPop ? null : kbb.findOpener($(colId), key, act); }, headExtra: headExtra() });
  }

  // ── 구분 메뉴(규격 6-E ②) ──────────────────────────────────────────
  function rowOfBtn(btn, out) {
    const id = btn.getAttribute('data-inst') || '';
    return gs.rows.concat(gs.wrows).filter(function (r) { return r.id === id && !!r.out === !!out; })[0] || null;
  }
  function say(msg, isErr, act) {
    st.err = isErr ? msg : '';
    renderBanner();
    flash(isErr ? '' : msg, act);
  }
  function closeMenu(refocus) {
    if (!menu) return;
    const m = menu;
    menu = null;
    document.removeEventListener('mousedown', m.onDoc, true);
    window.removeEventListener('resize', m.onAway);
    document.removeEventListener('scroll', m.onAway, true);
    if (m.el.parentNode) m.el.parentNode.removeChild(m.el);
    m.btn.setAttribute('aria-expanded', 'false');
    if (refocus && document.body.contains(m.btn)) m.btn.focus();
  }
  function openMenu(btn) {
    const r = rowOfBtn(btn, false);
    if (!r || gs.busy || !canEditNow()) return;
    closeMenu(false);
    const wrap = document.createElement('div');
    // 구분 칩 메뉴 = 구분 고르기만(사용자 11-25). 나머지 동작은 띠 [수정하기…] 창(바로 반영/결재 요청)과 관심 탭 띠 [목표 기관으로]·[관심 기관에서 제외](사용자 12-06)가 맡는다.
    wrap.innerHTML = kbb.menuHtml(r, { tags: canValueEdit(r) ? tagList() : [], def: kbb.fitTag(kbb.defaultTag(r.rec, gs.sum[r.id], tagOpts()), tagList()) });
    const isAim = btn.getAttribute('data-act') === 'aim';   // 금고 방식 칩: 같은 틀, 항목만 금고 방식
    if (isAim) { if (!canAimEdit(r)) return; wrap.innerHTML = kbb.aimMenuHtml(r, { aims: aimList(), cur: aimNow(r) }); }
    const el = wrap.firstChild;
    const dv0 = tc.draftOf(gs.draft, r);   // 대기 중이면 그 구분에 체크 표시(menuHtml 호출 줄은 그대로 — 시험이 문자열로 고정)
    if (dv0) Array.prototype.forEach.call(el.querySelectorAll('[data-tag]'), function (b) { b.setAttribute('aria-checked', b.getAttribute('data-tag') === dv0.tagCd ? 'true' : 'false'); });
    document.body.appendChild(el);
    const b = btn.getBoundingClientRect(), mw = el.offsetWidth, mh = el.offsetHeight;
    el.style.left = Math.max(8, Math.min(b.left, window.innerWidth - mw - 8)) + 'px';
    el.style.top = (b.bottom + 4 + mh > window.innerHeight - 8 ? Math.max(8, b.top - mh - 4) : b.bottom + 4) + 'px';
    btn.setAttribute('aria-expanded', 'true');
    const m = { el: el, btn: btn, r: r };
    m.onDoc = function (ev) { if (!el.contains(ev.target) && ev.target !== btn && !btn.contains(ev.target)) closeMenu(false); };
    m.onAway = function (ev) { if (ev && ev.target && el.contains(ev.target)) return; closeMenu(false); };
    document.addEventListener('mousedown', m.onDoc, true);
    window.addEventListener('resize', m.onAway);
    document.addEventListener('scroll', m.onAway, true);
    el.addEventListener('keydown', function (ev) {
      const items = Array.prototype.slice.call(el.querySelectorAll('button')), i = items.indexOf(document.activeElement);
      if (ev.key === 'ArrowDown') { ev.preventDefault(); items[(i + 1) % items.length].focus(); }
      else if (ev.key === 'ArrowUp') { ev.preventDefault(); items[(i + items.length - 1) % items.length].focus(); }
      else if (ev.key === 'Home') { ev.preventDefault(); items[0].focus(); }
      else if (ev.key === 'End') { ev.preventDefault(); items[items.length - 1].focus(); }
      else if (ev.key === 'Escape') { ev.preventDefault(); ev.stopPropagation(); closeMenu(true); }
      else if (ev.key === 'Tab') closeMenu(true);   // 칩으로 되돌린 뒤 Tab이 칩에서 다음으로 넘어간다(포커스가 body로 떨어지지 않게 — qa 11-17 P3-5)
    });
    el.addEventListener('click', function (ev) {
      const it = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!it) return;
      if (isAim) {
        const ac = it.getAttribute('data-aim');
        if (ac === null) return;
        if (ac === aimNow(r)) { closeMenu(true); return; }   // 지금 보이는 값을 다시 고르면 닫기만
        closeMenu(true);
        changeAim(r, ac);
        return;
      }
      const code = it.getAttribute('data-tag');
      if (!code) return;
      const dv = tc.draftOf(gs.draft, r);
      if (code === (dv ? dv.tagCd : r.tagCd)) { closeMenu(true); return; }   // 지금 보이는 구분을 다시 고르면 닫기만(대기 중이면 대기된 구분 기준)
      closeMenu(true);
      changeTag(r, code, btn);   // 목표 줄은 저장 전 대기(띠 [수정하기…]로 저장), 관심 줄은 바로 저장한다(사용자 11-25)
    });
    menu = m;
    const first = el.querySelector('button[aria-checked="true"]') || el.querySelector('button');
    if (first) first.focus();
  }
  // ── 구분 바뀜 대기(저장 전, 사용자 11-25): 목표 줄에서 구분을 고르면 서버에 저장하지 않고 gs.draft에 담는다.
  function chipOpts() { return { canEdit: canEditNow(), canTag: canValueEdit, canAim: canAimEdit, drafts: gs.draft }; }
  // 그 줄의 구분 칸(<td>)만 다시 그린다 — 표 전체를 다시 그리지 않아 체크박스·스크롤이 유지된다. 칩에 포커스가 있었으면 새 칩으로 되돌린다.
  function refreshChip(id) {
    const sc = $('hb-ts');
    if (!sc) return;
    const r = (gs.rows || []).filter(function (x) { return x.id === id && !x.out && x.kind !== 'WATCH'; })[0];
    if (!r) return;
    const find = function (act) { const bs = sc.querySelectorAll('button.hb-tag[data-act="' + act + '"]'); for (let i = 0; i < bs.length; i += 1) { if (bs[i].getAttribute('data-inst') === id) return bs[i]; } return null; };
    ['tag', 'aim'].forEach(function (act) {   // 구분 칸과 금고 방식 칸을 각각 제자리에서 다시 그린다
      const b = find(act), td = b && b.closest ? b.closest('td') : null;
      if (!td) return;
      const focused = typeof document !== 'undefined' && td.contains(document.activeElement);
      td.outerHTML = act === 'aim' ? kbb.aimCellHtml(r, chipOpts()) : kbb.tagCellHtml(r, chipOpts());
      if (focused) { const nb = find(act); if (nb && nb.focus) nb.focus(); }
    });
  }
  function dropDraftChips() { tc.pruneDrafts(gs.draft, gs.sel).forEach(function (id) { refreshChip(id); }); }   // 고르기가 풀린 줄의 대기를 버리고 칩을 원래 값으로
  function draftTag(r, code) {
    const had = !!tc.draftOf(gs.draft, r);
    if (code === r.tagCd) {   // 원래 구분으로 되돌림: 대기만 지운다(고른 줄은 그대로)
      if (had) { tc.setDraft(gs.draft, r, code); refreshChip(r.id); paintSel(); }
      return;
    }
    if (!tc.pickable(r)) return;   // 결재 중 줄 등은 대기를 만들지 않는다
    const pk = tc.pick(gs.sel, tc.entryOfRow(r));   // 자동으로 고른다(이미 골랐으면 그대로)
    if (!pk.ok) { gs.selMsg = pk.msg; paintSel(); return; }   // 20곳 한도·같은 기관 두 번: 대기를 만들지 않고 띠에 알린다
    gs.selMsg = ''; gs.selNote = '';
    const t = tagList().filter(function (z) { return z.code === code; })[0];
    tc.setDraft(gs.draft, r, code, t ? t.name : (kbb.TAG[code] || code));
    syncPickDom(); refreshChip(r.id); paintSel();   // 띠 #hb-selbar가 올라오고 '구분 바뀜 n곳' 문구가 보인다
  }
  // 구분을 고르면 목표 줄은 저장 전 대기에 담고(띠 [수정하기…]로 저장), 관심 줄은 바로 저장한다(감사 버튼 이름 change_target_tag). 저장 중에는 칩에 aria-busy.
  function changeTag(r, code, btn) {
    if (gs.busy || !canEditNow() || !canValueEdit(r)) return;   // 지난해 목표는 저장을 시도하지 않는다(qa P2-1)
    if (r.kind !== 'WATCH' && goalMode()) { draftTag(r, code); return; }   // 띠가 없는 옛 서버(모드 없음)는 아래 바로 저장으로
    gs.busy = true;
    btn.setAttribute('aria-busy', 'true');
    const body = kbb.valueBody(r, { tag_cd: code });   // 연도·주 담당·메모는 지금 값 그대로(빠지면 서버가 지운다/403)
    kbb.saveTarget(r.id, body, kbb.BTN.tag).then(function (x) {
      gs.busy = false;
      if (btn.removeAttribute) btn.removeAttribute('aria-busy');
      if (!host) return;
      const o = kbb.outcome(x, 'edit', { year: r.targetYear, past: isPastGoal(r) });
      if (o.kind === 'saved') {
        const t = tagList().filter(function (z) { return z.code === code; })[0];
        say(kbb.flashTag(r.name, t ? t.name : (kbb.TAG[code] || code)), false);
        gs.just = { inst: r.id };   // 바뀐 줄 잠깐 강조(.hb-just)
        loadGoals();
      } else if (o.kind === 'nochange') say(o.msg, false);
      else if (x && x.status === 0) say('서버에 연결되지 않아 구분을 바꾸지 못했습니다. 연결을 확인하고 다시 고르세요.', true);
      else if (o.kind === 'stale' && o.code === 'CHANGE_PENDING') { say(tc.pendingLockMsg(r.name), true); loadGoals(); }   // 그사이 결재가 걸림 — 잠금 칩으로
      else {
        say(o.msg, true);
        if (o.kind === 'stale' || o.kind === 'dup') loadGoals();
      }
    });
  }
  // ── 목표 줄 구분·메모를 결재 없이 바로 고칠 수 있는가: 관심 줄은 늘, 목표 줄은 서버가 준 value_edit_mode가 DIRECT이거나 목표 모드가 DIRECT(영업부장·스위치 끔)일 때(NEXT 114)
  function isPastGoal(r) { return !!r && r.kind !== 'WATCH' && tc.isPastYear(r.targetYear, U.todayDate().getFullYear()); }   // 지난해 목표는 구분·메모를 고칠 수 없다(팀 결정, qa P2-1)
  function canValueEdit(r) { return r.kind === 'WATCH' || (!isPastGoal(r) && ((!!gs.data && gs.data.value_edit_mode === 'DIRECT') || goalMode() === 'DIRECT')); }
  // ── 금고 방식(NEXT 114): 고르면 구분처럼 저장 전 대기(gs.draft.aimCd)에 담고 띠 [수정하기]로 저장. 지난해 목표(서버 aim_mode APPROVAL)·권한 없음은 고를 수 없다.
  function aimList() { const t = gs.data && gs.data.codes && Array.isArray(gs.data.codes.aim_ranks) ? gs.data.codes.aim_ranks : []; return t.filter(function (x) { return x && x.code && x.code !== 'OTHER'; }); }   // 11-27 임시 — 기타 이름 칸(S2 화면) 전까지 숨김, NEXT 125
  function aimNow(r) { const a = tc.draftAim(gs.draft, r); return a !== undefined ? String(a) : String(r.aimCd || ''); }   // 대기 중이면 대기 값
  function canAimEdit(r) { return !!r && r.kind !== 'WATCH' && r.aimMode === 'DIRECT' && !isPastGoal(r) && canBulkEdit() && aimList().length > 0; }
  function changeAim(r, code) {
    if (gs.busy || !canEditNow() || !canAimEdit(r)) return;
    const had = !!tc.draftOf(gs.draft, r);
    if (code === String(r.aimCd || '')) {   // 원래 값으로 되돌림: 대기의 그 칸만 지운다(고른 줄은 그대로)
      if (had) { tc.setAimDraft(gs.draft, r, code, ''); refreshChip(r.id); paintSel(); }
      return;
    }
    if (!tc.pickable(r)) return;
    const pk = tc.pick(gs.sel, tc.entryOfRow(r));   // 자동으로 고른다(이미 골랐으면 그대로)
    if (!pk.ok) { gs.selMsg = pk.msg; paintSel(); return; }
    gs.selMsg = ''; gs.selNote = '';
    const a = aimList().filter(function (z) { return z.code === code; })[0];
    tc.setAimDraft(gs.draft, r, code, a ? a.name : '');
    syncPickDom(); refreshChip(r.id); paintSel();
  }
  // ── 메모 창(쓰는 창, 결재 없음 — 규격 6-3)
  function mmq(d, id) { return d.overlay.querySelector('#' + id); }
  function mmText(d, id, msg) { const e = mmq(d, id); if (e) e.textContent = msg || ''; }
  function mmPaint(d) {
    const go = mmq(d, 'mm-go'), body = d.overlay.querySelector('.dlg-body');
    if (go) { root.dlg.setDisabled(go, d.busy); go.textContent = d.busy ? '저장하는 중…' : '저장'; }
    if (body) body.inert = !!d.busy;
    if (d.busy) { const t = mmq(d, 'mm-t'); if (t && t.focus) t.focus(); }   // inert로 입력칸이 잠기면 포커스가 body로 떨어지므로 제목으로(일괄 창과 같다, qa P3-1)
  }
  function openMemo(r, opener) {
    if (mmd || chd || trm || pnd || dlg || !root.dlg || !canEditNow() || !r || r.pend || !canValueEdit(r)) return;
    closeMenu(false);
    const w = document.createElement('div');
    w.innerHTML = tc.memoDialogHtml(r);
    const ov = w.firstChild, d = { overlay: ov, r: r, init: String(r.memo || ''), busy: false, gone: false };
    mmd = d;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || d.gone) return;
      if (b.id === 'mm-cancel') root.dlg.requestClose(ov);
      else if (b.id === 'mm-go') submitMemo(d);
    });
    ov.addEventListener('input', function (ev) {
      const t = ev.target;
      if (!t || t.id !== 'mm-memo' || d.busy) return;
      mmText(d, 'mm-cnt', t.value.length + '/' + tc.MEMO_MAX); mmText(d, 'mm-e', ''); mmText(d, 'mm-err', '');
      t.removeAttribute('aria-invalid');
    });
    ov.addEventListener('keydown', function (ev) {
      if (ev.key !== 'Enter' || !ev.target || ev.target.id !== 'mm-memo') return;
      if (ev.isComposing || ev.keyCode === 229) return;   // 한글 조합을 확정하는 Enter는 저장이 아니다(qa P3-2)
      ev.preventDefault(); submitMemo(d);
    });
    document.body.appendChild(ov);
    if (opener && opener.focus && document.body.contains(opener)) opener.focus();
    root.dlg.open(ov, {
      isDirty: function () { const i = mmq(d, 'mm-memo'); return !!i && i.value.trim() !== d.init.trim(); },
      onClose: function () { d.gone = true; if (ov.parentNode) ov.parentNode.removeChild(ov); if (mmd === d) mmd = null; }, restoreFallback: dlgFallback });
  }
  function submitMemo(d) {
    if (mmd !== d || d.busy || d.gone) return;
    const inp = mmq(d, 'mm-memo'), v = inp ? String(inp.value || '').trim() : '';
    mmText(d, 'mm-err', ''); mmText(d, 'mm-e', '');
    if (inp) inp.removeAttribute('aria-invalid');
    if (v.length > tc.MEMO_MAX) { mmText(d, 'mm-e', '메모는 ' + tc.MEMO_MAX + '자 이내로 적으세요.'); if (inp) { inp.setAttribute('aria-invalid', 'true'); inp.focus(); } return; }
    if (v === String(d.init).trim()) { root.dlg.close(d.overlay, { restore: true }); say('바뀐 내용이 없어 저장하지 않았습니다.', false); return; }
    d.busy = true; mmPaint(d);
    kbb.saveTarget(d.r.id, kbb.valueBody(d.r, { memo: v || null }), kbb.BTN.edit).then(function (x) {   // 구분·연도·주 담당은 지금 값 그대로
      d.busy = false;
      if (!host) return;
      if (!d.gone) mmPaint(d);
      const o = kbb.outcome(x, 'edit', { year: d.r.targetYear, past: isPastGoal(d.r) });
      if (o.kind === 'saved') {
        if (!d.gone) root.dlg.close(d.overlay, { restore: false });
        say(tc.memoFlash(d.r.name, v), false);
        gs.focusNext = { inst: d.r.id }; gs.just = { inst: d.r.id };   // 표를 다시 그린 뒤 그 줄로 포커스(협약 개시일 저장과 같다)
        loadGoals();
        return;
      }
      if (o.kind === 'nochange') { if (!d.gone) root.dlg.close(d.overlay, { restore: true }); say('바뀐 내용이 없어 저장하지 않았습니다.', false); return; }
      const msg = x && x.status === 0 ? '서버에 연결되지 않아 메모를 저장하지 못했습니다. 연결을 확인하고 다시 누르세요.'
        : (o.kind === 'stale' && o.code === 'CHANGE_PENDING' ? tc.pendingLockMsg(d.r.name) : o.msg);
      if (d.gone) { say(msg, true); if (o.kind === 'stale') loadGoals(); return; }
      if (o.kind === 'field' && x && x.status === 422) { mmText(d, 'mm-e', '개인정보로 보이는 내용이 있습니다.'); if (inp) { inp.setAttribute('aria-invalid', 'true'); inp.focus(); } return; }
      mmText(d, 'mm-err', msg);
      if (o.kind === 'stale') loadGoals();
      if (inp && inp.focus) inp.focus();
    });
  }

  // ── 대화창 공통 ──────────────────────────────────────────────────
  function dq(id) { return dlg ? dlg.el.querySelector('#' + id) : null; }
  function closeDlg(focusEl) {
    if (!dlg) return;
    const d = dlg;
    dlg = null;
    if (d.el.parentNode) d.el.parentNode.removeChild(d.el);
    if (focusEl === 'none') return;
    let o = focusEl || d.opener;
    if (o && o.id && !document.body.contains(o)) { const re = $(o.id); if (re) o = re; }   // 창이 열린 사이 표가 다시 그려져도 같은 id 단추(예: 빈 상태 #hb-eadd)로 돌아온다
    if (!(o && o.focus && document.body.contains(o))) { const a = $('hb-add'); o = a && !a.hidden ? a : null; }
    if (o && o.focus) o.focus();
  }
  function showDlg(html, kind, opener) {
    const ov = document.createElement('div');
    ov.className = 'modal-overlay';
    ov.id = 'hb-dlg-ov';
    ov.innerHTML = html;
    document.body.appendChild(ov);
    dlg = { el: ov, opener: opener || document.activeElement, kind: kind, m: null };
    ov.addEventListener('keydown', function (ev) {
      if (ev.key === 'Escape') {
        const mm = dlg && dlg.m;
        if (mm && mm.busy) { ev.preventDefault(); return; }   // 저장 중에는 닫지 않는다 — 닫으면 응답이 버려져 서버에는 저장됐는데 표·알림이 안 바뀐다(qa 11-17 P3-8)
        if (ev.target && ev.target.id === 'hb-a-q' && mm && mm.results && mm.results.length) return;   // 결과 목록이 열려 있으면 Esc는 목록만 닫는다(아래 combobox 처리기)
        ev.preventDefault(); closeDlg(); return;
      }
      if (ev.key !== 'Tab') return;
      const fs = Array.prototype.slice.call(ov.querySelectorAll('button, input, select, textarea')).filter(function (x) { return !x.disabled && !x.hidden && x.offsetParent !== null; });
      if (!fs.length) return;
      const first = fs[0], last = fs[fs.length - 1];
      if (ev.shiftKey && document.activeElement === first) { ev.preventDefault(); last.focus(); }
      else if (!ev.shiftKey && document.activeElement === last) { ev.preventDefault(); first.focus(); }
    });
    return dlg;
  }
  function setDlgErr(id, msg) { const e = dq(id); if (e) e.textContent = msg || ''; }

  // ── [목표 기관 추가] 대화창(규격 6-E ①·④) ─────────────────────────────────
  // 이미 걸린 기관 { id: { kind, year } } — 관심은 연도와 상관없이, 목표는 불러온 연도 기준(관심을 넣을 때는 불러온 목표 아무거나). 규격 6-9.
  // 관심은 사람별(NEXT 117): watch_items = 내 관심뿐이고, 서버는 목표와 내 관심이 겹쳐도 막지 않는다. 그래서 넣을 곳이 관심이면 내 관심만, 목표이면 그 연도 목표만 '이미'로 친다(판정은 kbb.takenFor 한 곳, 검색·추천·라디오 바꿈이 모두 넣을 곳 기준).
  function takenFor(year, kind) { return gs.st === 'ok' && gs.data ? kbb.takenFor(gs.data, year, kind) : {}; }
  // 고른 기관이 넣을 곳(m.kind·m.year) 기준으로 이미 있으면 선택을 풀고 미리 안내한다(검색 결과를 고를 때와 같은 알림). 있으면 true.
  function recheckTaken(m) {
    const tk = m.inst ? takenFor(m.year, m.kind)[m.inst.id] : null;
    if (!tk) return false;
    m.dup = { which: tk.kind, year: tk.year, id: m.inst.id }; m.pickText = kbb.dupMsg(tk.kind);
    m.inst = null; m.warn = null; m.closedBlock = false;
    return true;
  }
  // 올해 입찰 종료로 알려진 기관(서버 근거: 공고 현황 판정·시작 전 약정) — 검색 결과 표시용
  function closedMapNow() {   // { 기관 id: closedBasis 결과 } — 추천받기가 '결과가 국민은행인가'를 가리는 데도 쓴다
    const snap = root.noticerec && root.noticerec.snap ? root.noticerec.snap() : null, map = {};
    const ids = {};
    if (snap && snap.byId) Object.keys(snap.byId).forEach(function (id) { ids[id] = true; });
    Object.keys(gs.sum || {}).forEach(function (id) { ids[id] = true; });   // 시작 전 약정(CONTRACT_DECIDED)은 snap 없이 039 요약만으로도 종료
    Object.keys(ids).forEach(function (id) { const b = kbb.closedBasis(id, snap, U.todayDate(), gs.sum[id]); if (b) map[id] = b; });
    return map;
  }
  function closedIdsNow() {
    const map = closedMapNow(), set = {};
    Object.keys(map).forEach(function (id) { set[id] = true; });
    return set;
  }
  // 추천받기 입력(화면에 이미 있는 자료만). years = 이 창의 목표 연도 칸에 있는 연도.
  function recInput(years, m) {
    const snap = root.noticerec && root.noticerec.snap ? root.noticerec.snap() : null;
    // 넣을 곳(m.kind) 기준 — 목표이면 목표만(연도는 추천이 줄마다 고르므로 0), 관심이면 내 관심만. 남의 관심 기관은 내 목록이 아니므로 후보에 다시 나온다(의도).
    return { taken: takenFor(0, m && m.kind === 'WATCH' ? 'WATCH' : 'GOAL'), closed: closedMapNow(), closedUnknown: !snap, sumById: gs.sum, lofin: root.LOFIN_2026, verified: KB(), direct: gs.direct,
      today: U.todayDate(), list: LIST, years: years, noWatch: noWatchNow(), watchOnly: !!m && m.kind === 'WATCH', groups: G };   // groups = 협약 구획 묶음(⑥ 협약 종료 1년 안의 출처)
  }
  // 고른 기관의 주의 상자(규격 6-9): 올해 목표로 넣으려 할 때만. 서버 근거(막음, 제안 진행 중이면 막지 않음) → 화면만 아는 근거(주의만).
  function computeWarn(m) {
    m.warn = null; m.closedBlock = false;
    if (!m.inst || m.kind === 'WATCH' || Number(m.year) !== U.todayDate().getFullYear()) return;
    const snap = root.noticerec && root.noticerec.snap ? root.noticerec.snap() : null, y0 = U.todayDate().getFullYear();
    const b = kbb.closedBasisFor(kbb.closedBasis(m.inst.id, snap, U.todayDate(), gs.sum[m.inst.id]), m.tag);   // 수의계약이면 '입찰 없음'은 막지 않는다
    const years = selYears().filter(function (y) { return y > y0; });
    if (b) {
      const prog = kbb.inProgress(m.inst.rec, st.preps, st.overview);
      m.warn = { mode: prog ? 'progress' : 'block', basis: b, years: years };
      m.closedBlock = !prog;
      return;
    }
    const n = kbb.screenNote(m.inst.rec, { lofin: root.LOFIN_2026, today: U.todayDate() });
    if (n) m.warn = { mode: 'screen', note: n };
  }
  function pickInst(m, rec, tagPre) {
    const id = String(rec.institutionId);
    m.inst = { id: id, name: rec.name || '', rec: rec, key: logic.instKey(rec) };
    m.dup = null;
    m.q = m.inst.name;
    const def = kbb.fitTag(kbb.defaultTag(rec, gs.sum[id], tagOpts()), tagList());
    m.tag = tagPre || '';   // 자동 제안은 고르지 않는다 — 아래 참고 안내로만
    m.tagTouched = false;
    m.note = kbb.tagHint(def, m.inst.name);
    m.pickText = '선택한 기관: ' + kbb.instSub(rec, gs.sum[id], tagOpts());
    m.results = [];
    m.active = -1;
  }
  function paintAdd() {
    const d = dlg;
    if (!d || d.kind !== 'add') return;
    const m = d.m, s = kbb.addState(m), watch = m.kind === 'WATCH';
    const ttl = dq('hb-d-t'); if (ttl) ttl.textContent = watch ? '관심 기관 추가' : '목표 기관 추가';
    const yr = dq('hb-a-yrow'); if (yr) yr.hidden = watch;
    const th = dq('hb-a-th'); if (th) th.hidden = watch;
    const tfs = dq('hb-a-fs'); if (tfs) { if (watch) tfs.removeAttribute('aria-describedby'); else tfs.setAttribute('aria-describedby', 'hb-a-th'); }   // 숨긴 도움말을 가리키지 않게
    Array.prototype.forEach.call(d.el.querySelectorAll('input[name="hb-a-kind"]'), function (i) { i.checked = i.value === (watch ? 'WATCH' : 'GOAL'); });
    // 주의·중복 상자: 같은 마크업이면 다시 쓰지 않는다(상자 안 연도 칸의 포커스가 풀리지 않게). 서버가 아는 글만 고정 문장으로.
    const bx = dq('hb-a-box');
    if (bx) {
      const icon = root.render && root.render.ICONS && root.render.ICONS.warn ? root.render.ICONS.warn : '';
      const bh = m.dup ? kbb.dupLinkHtml(m.dup.which) : kbb.warnHtml(m.warn ? Object.assign({}, m.warn, { boxYear: m.boxYear, icon: icon, noWatch: noWatchNow() }) : null);
      if (d.boxHtml !== bh) { d.boxHtml = bh; bx.innerHTML = bh; }
    }
    const q = dq('hb-a-q'), list = dq('hb-a-list');
    if (q && q.value !== m.q) q.value = m.q;
    if (q) { q.setAttribute('aria-expanded', m.results.length ? 'true' : 'false'); if (m.active >= 0) q.setAttribute('aria-activedescendant', 'hb-a-o' + m.active); else q.removeAttribute('aria-activedescendant'); }
    if (list) list.innerHTML = kbb.resultsHtml(m.results, m.active, m.year);
    const pk = dq('hb-a-pick'); if (pk) { pk.textContent = m.pickText || ''; pk.className = m.dup ? 'tm-note hb-dup' : 'tm-note'; }   // '이미 있음' 안내만 붉게(사용자 12-11)
    const ys = dq('hb-a-year'); if (ys && !watch && m.year && ys.value !== String(m.year)) ys.value = String(m.year);   // 추천 줄이 연도를 바꿔도 칸이 따라간다
    const rp = dq('hb-a-rec'), rb = dq('hb-a-recbtn');
    if (rp && rb && m.rec) {   // 추천받기 패널: 같은 마크업이면 다시 쓰지 않는다(포커스 유지). 접힐 때는 비운다
      const on = !!m.rec.open && !!m.rec.data;
      rb.setAttribute('aria-expanded', on ? 'true' : 'false');
      rp.hidden = !on;
      const rh = on ? kbb.recHtml(m.rec.data, m.rec) : '';
      if (d.recHtml !== rh) { d.recHtml = rh; rp.innerHTML = rh; }
    }
    const nt = dq('hb-a-note'); if (nt) nt.textContent = m.note || '';
    Array.prototype.forEach.call(d.el.querySelectorAll('input[name="hb-a-tag"]'), function (i) { i.checked = i.value === m.tag; });
    const cnt = dq('hb-a-cnt'); if (cnt) cnt.textContent = String(m.memo || '').length + '/' + kbb.MEMO_MAX;
    const go = dq('hb-a-go'); if (go) { go.disabled = !s.canGo; go.textContent = m.busy ? '저장 중…' : (watch ? '내 관심에 넣기' : '목표에 넣기'); }
    if (go && !m.busy && !watch && isApproval()) go.textContent = tc.addGoText('APPROVAL');   // [결재 요청 쓰기](NEXT 105 6-3)
    const cb = dq('hb-a-cancel'); if (cb) cb.disabled = !!m.busy;   // 저장 중에는 [취소]도 막는다(qa 11-17 P3-8)
    const why = dq('hb-a-why'); if (why) why.textContent = s.why;
  }
  // 저장 중 [목표에 넣기]가 disabled가 되면 포커스가 body로 떨어져 Esc 처리기도 못 받는다 — 대화창 상자로 옮겨 두고, 실패하면 원래 버튼으로 되돌린다.
  function holdDlgFocus(d, goId) {
    const box = d.el.querySelector('.hb-dlg');
    if (box) { if (!box.hasAttribute('tabindex')) box.setAttribute('tabindex', '-1'); box.focus(); }
    d.goId = goId;
  }
  function releaseDlgFocus(d) { const g = d.goId ? d.el.querySelector('#' + d.goId) : null; if (g && !g.disabled && g.focus) g.focus(); }
  function searchAdd(m) {
    const closedNow = m.kind !== 'WATCH' && Number(m.year) === U.todayDate().getFullYear();
    m.results = kbb.searchInst(LIST, m.q, { limit: 8, taken: takenFor(m.year, m.kind), sumById: gs.sum, lofin: root.LOFIN_2026, direct: gs.direct, today: U.todayDate(), closedIds: closedNow ? closedIdsNow() : null });
    m.active = -1;
    for (let i = 0; i < m.results.length; i += 1) { if (!m.results[i].taken) { m.active = i; break; } }
  }
  function openAdd(pre) {
    if (dlg || !ALL || !canEditNow()) return;   // canEditNow = 목록을 받았고 서버가 can_edit을 준 계정만(qa 11-17 심층 방어)
    closeMenu(false);
    const years = yearList();
    const m = { q: '', inst: null, year: years.indexOf(goalYear()) >= 0 ? goalYear() : years[0], tag: '', tagTouched: false, memo: '', results: [], active: -1, busy: false, note: '', pickText: '',
      kind: pre && pre.kind === 'WATCH' && !noWatchNow() ? 'WATCH' : 'GOAL', warn: null, closedBlock: false, dup: null, boxYear: 0, rec: { open: false, data: null, more: {}, exp: {} } };
    if (pre && pre.id && BYID[pre.id]) { pickInst(m, BYID[pre.id], pre.tag || ''); if (!recheckTaken(m)) computeWarn(m); }
    const d = showDlg(kbb.addDialogHtml(m, { years: years, tags: tagList(), noWatch: noWatchNow(), rec: true }), 'add', (pre && pre.opener) || document.activeElement);
    d.m = m;
    paintAdd();
    const ov = d.el;
    // 이미 걸린 기관을 고르려 하면(클릭·Enter) 어디에 걸려 있는지와 다음 행동을 알리고 고르지 않는다(규격 6-9).
    const pickResult = function (x) {
      if (!x) return;
      if (x.taken) { m.inst = null; m.warn = null; m.closedBlock = false; m.dup = { which: x.takenKind, year: x.takenYear, id: x.id }; m.pickText = kbb.dupMsg(x.takenKind); paintAdd(); return; }
      pickInst(m, x.rec, ''); computeWarn(m); paintAdd();
      const nx = dq('hb-a-year'); if (nx && !m.dup && m.kind !== 'WATCH') nx.focus(); else { const g = dq('hb-a-go'); if (g && !g.disabled) g.focus(); }
    };
    // 추천 줄 [2026 목표로 고르기]/[관심으로 고르기] — 아래 칸(넣을 곳·연도·기관·구분)만 채운다. 저장은 창 아래 [목표에 넣기] 하나(규격 P1-1). 저장 중에는 무시.
    const pickRec = function (id) {
      const it = m.rec && m.rec.data && m.rec.data.byId[id], rc = BYID[id];
      if (m.busy || !it || !rc) return;
      m.kind = it.kind === 'WATCH' ? 'WATCH' : 'GOAL';
      if (m.kind === 'GOAL') m.year = it.year;
      pickInst(m, rc, '');
      m.note = '';   // 추천 이유(recNote)가 참고 안내다
      const rn = kbb.recNote(it); if (rn) m.note = (m.note ? m.note + ' ' : '') + rn;   // 추천 이유 칩은 구분이 아니다 — 근거 줄에 잇는다(규격 P1-2)
      if (!recheckTaken(m)) computeWarn(m);   // 추천이 고른 넣을 곳에 이미 있으면(예: 목표 창인데 관심 줄) 미리 안내
      m.rec.open = false;
      setDlgErr('hb-a-err', '');
      paintAdd();
      // 포커스(P3-1): 연도 칸 → 활성 [목표에 넣기] → 구분 칸 → 기관 칸 순으로 첫 존재·활성 요소
      const yr = dq('hb-a-year'), g = dq('hb-a-go'), tg = d.el.querySelector('input[name="hb-a-tag"]:checked') || d.el.querySelector('input[name="hb-a-tag"]'), qq = dq('hb-a-q');
      const f = [m.kind !== 'WATCH' ? yr : null, g && !g.disabled ? g : null, tg && !tg.disabled ? tg : null, qq].filter(function (x) { return x && !x.disabled; })[0];
      if (f) f.focus();
    };
    ov.addEventListener('input', function (ev) {
      const t = ev.target;
      if (t.id === 'hb-a-q') {
        m.q = t.value;
        if (m.inst && t.value !== m.inst.name) { m.inst = null; m.pickText = ''; if (!m.tagTouched) { m.tag = ''; m.note = ''; } }
        m.dup = null; m.warn = null; m.closedBlock = false;
        searchAdd(m);
        setDlgErr('hb-a-err', '');
      } else if (t.id === 'hb-a-memo') m.memo = t.value;
      paintAdd();
    });
    // 항목·연도를 바꾸면 이전 안내(붉은 '이미 있음'·저장 거절 문구)를 지우고 새 선택 기준으로 다시 판정한다(사용자 12-11).
    // '이미 있음'으로 선택이 풀린 기관은 다시 고른 뒤 판정한다(고른 구분은 지킨다).
    const rejudge = function () {
      const dupId = kbb.dropDup(m), rc = dupId ? BYID[dupId] : null;
      setDlgErr('hb-a-err', '');
      if (!m.inst && rc) { const touched = m.tagTouched; pickInst(m, rc, m.tag); m.tagTouched = touched; }
      if (!m.inst) searchAdd(m); else if (!recheckTaken(m)) computeWarn(m);
    };
    ov.addEventListener('change', function (ev) {
      const t = ev.target;
      if (t.id === 'hb-a-year') { m.year = Number(t.value); rejudge(); }
      else if (t.name === 'hb-a-kind') {   // 항목이 바뀌면 이미 고른 기관도 새 항목 기준으로 다시 본다(서버 409를 기다리지 않고 미리 안내). 추천 목록도 항목 기준이라 다시 만든다.
        m.kind = t.value === 'WATCH' ? 'WATCH' : 'GOAL'; m.rec.data = null; m.rec.open = false;
        rejudge();
      }
      else if (t.name === 'hb-a-tag') { m.tag = t.value; m.tagTouched = true; if (m.inst) computeWarn(m); }   // 구분이 막음 판정에 들어가므로 다시 계산한다
      else if (t.id === 'hb-w-year') { m.boxYear = Number(t.value); paintAdd(); const e = dq('hb-w-year'); if (e) e.focus(); return; }
      paintAdd();
    });
    ov.addEventListener('keydown', function (ev) {
      if (ev.target.id !== 'hb-a-q' || !m.results.length) return;
      const n = m.results.length;
      const step = function (dir) { m.active = ((m.active < 0 ? (dir > 0 ? -1 : 0) : m.active) + dir + n) % n; };   // 이미 걸린 줄도 오간다(Enter로 알림을 본다)
      if (ev.key === 'ArrowDown') { ev.preventDefault(); step(1); paintAdd(); }
      else if (ev.key === 'ArrowUp') { ev.preventDefault(); step(-1); paintAdd(); }
      else if (ev.key === 'Enter' && m.active >= 0) { ev.preventDefault(); pickResult(m.results[m.active]); }
      else if (ev.key === 'Escape') { ev.preventDefault(); ev.stopPropagation(); m.results = []; m.active = -1; paintAdd(); }
    });
    ov.addEventListener('click', function (ev) {
      const t = ev.target && ev.target.closest ? ev.target : null;
      if (!t) return;
      const li = t.closest('li[role="option"]');
      if (li) { pickResult(m.results[Number(li.getAttribute('data-i'))]); return; }
      const b = t.closest('button');
      if (!b) return;
      if (b.id === 'hb-a-cancel') { if (!m.busy) closeDlg(); }
      else if (b.id === 'hb-a-go') submitAdd(d);
      else if (b.id === 'hb-w-watch') submitAdd(d, { kind: 'WATCH' });
      else if (b.id === 'hb-w-next') { const sy = dq('hb-w-year'); submitAdd(d, { kind: 'GOAL', year: Number(sy && sy.value) || 0 }); }
      else if (b.id === 'hb-w-notice') { const key = m.inst ? m.inst.key : ''; closeDlg('none'); openNotice(key); }
      else if (b.id === 'hb-a-recbtn') { if (!m.rec.data) m.rec.data = kbb.recommend(ALL, recInput(years, m)); m.rec.open = !m.rec.open; paintAdd(); }   // 포커스는 버튼에 그대로(펼침 표준)
      else if (b.hasAttribute('data-rec')) pickRec(b.getAttribute('data-rec'));
      else if (b.hasAttribute('data-acc')) {   // 묶음 머리(아코디언): 그 묶음만 펼침/접힘, 여러 개 동시에 펼칠 수 있다. 다시 그린 뒤 포커스는 같은 머리 단추로
        const ak = b.getAttribute('data-acc');
        m.rec.exp[ak] = b.getAttribute('aria-expanded') !== 'true'; paintAdd();
        const hh = dq('hb-rec-h' + ak); if (hh && hh.focus) hh.focus();
      }
      else if (b.hasAttribute('data-more')) {   // 단계의 나머지를 편다 — 포커스는 새로 드러난 첫 줄 버튼으로
        const sk = b.getAttribute('data-more'), sel = '#hb-a-rec button[data-rec][data-stage="' + sk + '"]';
        const prev = Array.prototype.map.call(d.el.querySelectorAll(sel), function (x) { return x.getAttribute('data-rec'); });
        m.rec.more[sk] = true; paintAdd();
        const f = Array.prototype.filter.call(d.el.querySelectorAll(sel), function (x) { return prev.indexOf(x.getAttribute('data-rec')) < 0; })[0];
        if (f) f.focus();
      }
      else if (b.id === 'hb-a-see') { const id = m.dup ? m.dup.id : '', which = m.dup ? m.dup.which : 'GOAL', yr = m.dup ? Number(m.dup.year) || 0 : 0; closeDlg('none'); showRow(which === 'WATCH' ? 'watch' : 'goal', id, yr); }
    });
    const q0 = dq(m.inst ? 'hb-a-go' : 'hb-a-q');
    if (q0 && q0.focus) q0.focus();
  }
  // ov = 주의 상자의 버튼이 정한 값({ kind:'WATCH' } 또는 { kind:'GOAL', year }) — 상자 안 두 버튼이 실제 저장 버튼이다(한 번에 저장, 규격 6-9).
  function submitAdd(d, ov) {
    const m = d.m, eff = Object.assign({}, m, ov || {});
    const y0 = U.todayDate().getFullYear();
    eff.closedBlock = m.closedBlock && eff.kind !== 'WATCH' && Number(eff.year) === y0 && !(m.warn && m.warn.basis && kbb.closedBasisFor(m.warn.basis, eff.tag) === null);   // 수의계약 + '입찰 없음'이면 막지 않는다(addState와 같은 판정)
    if (dlg !== d || !kbb.addState(eff).canGo) return;
    const watch = eff.kind === 'WATCH';
    if (!watch && isApproval()) { addToChange(d, eff); return; }   // 결재 모드: 저장하지 않고 일괄 요청 창으로(관심 넣기는 바로)
    m.busy = true;
    paintAdd();
    holdDlgFocus(d, 'hb-a-go');
    setDlgErr('hb-a-err', '');
    const memo = String(m.memo || '').trim() || null;
    const body = watch ? { kind_cd: 'WATCH', memo: memo } : { target_year: eff.year, memo: memo };
    if (m.tag) body.tag_cd = m.tag;   // 구분을 고르지 않았으면 tag_cd 없이 보낸다(서버 NULL = '-'). 금고 방식 키는 넣기에 없다
    kbb.saveTarget(m.inst.id, body, watch ? kbb.BTN.addWatch : kbb.BTN.add).then(function (x) {
      if (dlg !== d || !host) return;
      m.busy = false;
      const o = kbb.outcome(x, 'add', { year: eff.year });
      if (o.kind === 'saved' || o.kind === 'nochange') {
        m.rec.data = null;   // 저장 뒤에는 추천을 다시 계산한다(P3-2)
        closeDlg('none');
        gs.focusNext = { inst: m.inst.id, reveal: true };   // 새 줄이 거르기에 가려지면 거르기를 풀고 그 줄로(applyFocusNext)
        gs.just = { inst: m.inst.id };
        if (watch) { gs.tab = 'watch'; gs.f.status = ''; gs.f.q = ''; gs.f.tag = ''; }
        else { gs.tab = 'goal'; if (eff.year !== goalYear()) gs.year = eff.year; }   // 다른 해에 넣었으면 그 해 표로 옮겨 새 줄을 보인다
        say((watch ? kbb.flashWatchAdded(m.inst.name) : kbb.flashAdded(m.inst.name, eff.year)) + (o.warning ? kbb.warnFlash(o.warning) : ''), false);
        loadGoals();
        return;
      }
      if (o.kind === 'closed') {   // 서버가 올해 입찰 종료 근거를 알려 줌 — 검색 단계에서 몰랐던 경우도 같은 상자로
        m.warn = { mode: 'block', basis: o.basis, years: o.nextYears.length ? o.nextYears : selYears().filter(function (y) { return y > y0; }) };
        m.closedBlock = true;
      }
      if (o.kind === 'already') { m.rec.data = null; m.dup = { which: o.which, year: o.year, id: m.inst.id }; m.inst = null; m.warn = null; m.closedBlock = false; m.pickText = o.msg; setDlgErr('hb-a-err', ''); paintAdd(); loadGoals(); return; }
      setDlgErr('hb-a-err', o.msg);
      paintAdd();
      releaseDlgFocus(d);
      if (o.kind === 'dup' || o.kind === 'stale') loadGoals();
    });
  }
  // 이미 걸린 기관의 줄로 간다(거르기를 풀고 그 탭을 보여 포커스를 옮긴다)
  // year = 그 줄이 있는 목표 연도(서버 409의 latest.target_year). 다른 해면 그 해 표로 옮겨 다시 받는다 — 받은 뒤 applyFocusNext가 줄로 간다(qa 11-17 P3-3).
  function showRow(tab, id, year) {
    cancelQ();
    gs.tab = tab; gs.f = { q: '', tag: '', status: '', kind: '', stage: -1 }; clearQInput(); gs.focusNext = { inst: id };
    gs.just = id ? { inst: id } : null;   // 이미 걸린 줄·[관심 탭에서 보기]로 간 줄도 잠깐 강조(11-19 4-4)
    if (tab === 'goal' && Number(year) > 0 && Number(year) !== goalYear()) { gs.year = Number(year); gs.optSig = ''; loadGoals(); return; }
    renderGoals();
  }

  // ── 옮기기 확인 창(규격 6-11) ─────────────────────────────────────────
  function paintMove() {
    const d = dlg;
    if (!d || d.kind !== 'move') return;
    const m = d.m, s = kbb.moveState(m);
    const go = dq('hb-m-go'); if (go) { go.disabled = !s.canGo; go.textContent = m.busy ? '저장 중…' : kbb.moveGoText(m.cmd, m.year); }
    const cb = dq('hb-m-cancel'); if (cb) cb.disabled = !!m.busy;
    const why = dq('hb-m-why'); if (why) why.textContent = s.why;
  }
  // cmd는 'togoal'(관심→목표)뿐. 목표→관심 줄 단추는 없어졌다(사용자 11-26)
  function openMove(cmd, r, opener, note) {
    if (dlg || !canEditNow() || gs.busy) return;
    const years = selYears();
    const def = cmd === 'togoal' ? (r.movable || 0) : 0;
    const m = { cmd: cmd, r: r, year: def, busy: false };
    const d = showDlg(kbb.moveDialogHtml(cmd, r, { years: years, year: def, note: note }), 'move', opener);
    d.m = m;
    paintMove();
    const ov = d.el;
    ov.addEventListener('change', function (ev) { if (ev.target.id === 'hb-m-year') { m.year = Number(ev.target.value) || 0; paintMove(); } });
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b) return;
      if (b.id === 'hb-m-cancel') { if (!m.busy) closeDlg(); }
      else if (b.id === 'hb-m-go') submitMove(d);
    });
    const first = ov.querySelector('#hb-m-year') || ov.querySelector('#hb-m-go');
    if (first && first.focus) first.focus();
  }
  function submitMove(d) {
    const m = d.m, r = m.r;
    if (dlg !== d || !kbb.moveState(m).canGo) return;
    m.busy = true;
    paintMove();
    holdDlgFocus(d, 'hb-m-go');
    setDlgErr('hb-m-err', '');
    // 이 창은 관심 → 목표(togoal)만 연다 — 목표 → 관심은 줄 단추가 없어졌다(사용자 11-26, 띠 [관심 기관으로]·기관 상세 팝업 머리로)
    const req = kbb.moveTarget(r.id, r.targetNo, { base_rev_no: r.revNo, to_kind_cd: 'GOAL', target_year: m.year }, kbb.BTN.moveGoal);
    req.then(function (x) {
      if (dlg !== d || !host) return;
      m.busy = false;
      const o = kbb.outcome(x, 'move', { year: m.year });
      if (o.kind === 'saved' || o.kind === 'nochange') {
        closeDlg('none');
        gs.focusNext = { inst: r.id, reveal: true };
        gs.just = { inst: r.id };   // 관심→목표: 그 줄 강조
        gs.tab = 'goal'; if (m.year !== goalYear()) gs.year = m.year;
        say(kbb.flashMoved(r.name, 'GOAL', m.year) + (o.warning ? kbb.warnFlash(o.warning) : ''), false, '');
        loadGoals();
        return;
      }
      setDlgErr('hb-m-err', o.msg);
      paintMove();
      releaseDlgFocus(d);
      if (o.kind === 'stale' || o.kind === 'dup' || o.kind === 'already') loadGoals();
    });
  }

  // ── [목표에서 빼기] 대화창(규격 6-E ③) ─────────────────────────────────
  function paintCancel() {
    const d = dlg;
    if (!d || d.kind !== 'cancel') return;
    const m = d.m, s = kbb.cancelState(m);
    const row = dq('hb-c-etcrow'); if (row) row.hidden = m.reason !== 'ETC';
    const cnt = dq('hb-c-cnt'); if (cnt) cnt.textContent = String(m.etc || '').length + '/' + kbb.ETC_MAX;
    const go = dq('hb-c-go'); if (go) { go.disabled = !s.canGo; go.textContent = m.busy ? '저장 중…' : (m.r && m.r.kind === 'WATCH' ? '관심 기관에서 제외' : '목표 기관에서 제외'); }
    const cb = dq('hb-c-cancel'); if (cb) cb.disabled = !!m.busy;   // 저장 중에는 [취소]도 막는다(qa 11-17 P3-8)
    const why = dq('hb-c-why'); if (why) why.textContent = s.why;
  }
  function openCancel(r, opener) {
    const reasons = gs.data && gs.data.codes && Array.isArray(gs.data.codes.cancel_reasons) ? gs.data.codes.cancel_reasons : [];
    if (dlg || (r.kind !== 'WATCH' && !reasons.length)) { if (!dlg) say('빼는 사유 목록을 받지 못했습니다. 목록을 다시 불러온 뒤 시도하세요.', true); return; }
    const m = { r: r, reason: '', etc: '', busy: false };
    const d = showDlg(kbb.cancelDialogHtml(r, { reasons: reasons }), 'cancel', opener);
    d.m = m;
    paintCancel();
    const ov = d.el;
    ov.addEventListener('change', function (ev) {
      if (ev.target.name === 'hb-c-rs') { m.reason = ev.target.value; paintCancel(); if (m.reason === 'ETC') { const e = dq('hb-c-etc'); if (e) e.focus(); } }
    });
    ov.addEventListener('input', function (ev) { if (ev.target.id === 'hb-c-etc') { m.etc = ev.target.value; paintCancel(); } });
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b) return;
      if (b.id === 'hb-c-cancel') { if (!m.busy) closeDlg(); }
      else if (b.id === 'hb-c-go') submitCancel(d);
    });
    const first = ov.querySelector('input[name="hb-c-rs"]') || (r.kind === 'WATCH' ? ov.querySelector('#hb-c-cancel') : null);   // 관심 빼기는 사유 칸이 없다 — 실수로 Enter를 눌러도 빠지지 않게 첫 포커스는 [취소]
    if (first) first.focus();
  }
  function submitCancel(d) {
    const m = d.m, r = m.r;
    if (dlg !== d || !kbb.cancelState(m).canGo) return;
    m.busy = true;
    paintCancel();
    holdDlgFocus(d, 'hb-c-go');
    setDlgErr('hb-c-err', '');
    const isWatch = r.kind === 'WATCH';   // 내 관심 빼기 = DELETE my-watch(사유·기록 번호 없음), 목표 빼기 = POST …/cancel
    const body = { base_rev_no: r.revNo, cancel_reason_cd: m.reason, cancel_reason_etc: m.reason === 'ETC' ? String(m.etc).trim() : null };
    (isWatch ? kbb.unwatch(r.id) : kbb.cancelTarget(r.id, r.targetNo, body)).then(function (x) {
      if (dlg !== d || !host) return;
      m.busy = false;
      const o = isWatch ? kbb.unwatchOutcome(x) : kbb.outcome(x, 'cancel', { year: r.targetYear });
      if (isWatch && o.kind === 'nochange') { closeDlg('none'); say(o.msg, false); loadGoals(); return; }   // 이미 빠져 있음(멱등 200) — 닫고 목록만 다시
      if (o.kind === 'saved') {
        const watch = r.kind === 'WATCH', list = watch ? gs.wrows : gs.rows.filter(function (z) { return !z.out; }), i = list.indexOf(r), nx = i >= 0 ? list[i + 1] || null : null;
        closeDlg('none');
        gs.focusNext = { inst: nx ? nx.id : '' };   // 다음 줄 이름(없으면 [목표 기관 추가])
        say(watch ? kbb.flashWatchCancelled(r.name) : kbb.flashCancelled(r.name, r.targetYear), false);
        loadGoals();
        return;
      }
      setDlgErr('hb-c-err', o.msg);
      paintCancel();
      releaseDlgFocus(d);
      if (o.kind === 'stale') loadGoals();
    });
  }

  // 모달 뒤 가리기(design 11-19 D): node(overlay)에서 stop(body)까지 조상 경로를 올라가며 경로에 있지 않은 형제마다 inert를 건다 — body 아래 통째로 걸면 팝업까지 잠긴다.
  // 이미 inert인 요소(다른 화면이 건 것)는 건너뛰고, 건 것만 돌려준다. 풀 때는 그 목록만 푼다.
  // 다른 모달 덮개(class에 modal-overlay, role="dialog", aria-modal="true" — 뒤늦게 뜬 경과 요약 팝업 등)도 건너뛴다(qa 11-19 P2-1).
  function isModalEl(s) {
    const cn = s && (typeof s.className === 'string' ? s.className : (s.classList && s.classList.contains && s.classList.contains('modal-overlay') ? 'modal-overlay' : ''));
    const ga = function (k) { return s && s.getAttribute ? s.getAttribute(k) : null; };
    return /(^|\s)modal-overlay(\s|$)/.test(cn || '') || ga('role') === 'dialog' || ga('aria-modal') === 'true';
  }
  kbb.inertBehind = function (node, stop) {
    const done = [];
    while (node && node !== stop && node.parentNode) {
      const par = node.parentNode;
      Array.prototype.slice.call(par.children || []).forEach(function (s) {
        if (s === node || (s.hasAttribute && s.hasAttribute('inert')) || isModalEl(s)) return;
        s.setAttribute('inert', ''); done.push(s);
      });
      node = par;
    }
    return done;
  };
  kbb.inertRelease = function (list) { (list || []).forEach(function (s) { if (s && s.removeAttribute) s.removeAttribute('inert'); }); };
  // ── 협약 중인 기관 팝업(규격 6-10) ──────────────────────────────────────
  // 예전 접힌 구획(details)의 내용(큰 숫자·와플·종료일 순 목록·각주)을 그대로 모달에 옮겼다. 열린 동안 팝업 밖(왼쪽 메뉴·상단 머리·탭 줄·#hb-root)은 inert, Esc·[닫기]로 닫고 여는 버튼으로 포커스가 돌아온다.
  function closePop(refocus) {
    if (!pop) return;
    const p = pop;
    pop = null;
    if (p.parentNode) p.parentNode.removeChild(p);
    kbb.inertRelease(popInert); popInert = [];   // 이 팝업이 건 것만 푼다(로그인 화면 등 다른 곳이 건 inert는 그대로)
    if (refocus) { const b = $('hb-ours-btn'); if (b && b.focus) b.focus(); }
  }
  function openPop() {
    if (pop || dlg || !host || !ALL) return;
    closeMenu(false);
    const ov = document.createElement('div');
    ov.className = 'modal-overlay';
    ov.id = 'hb-ours-ov';
    ov.innerHTML = '<div class="modal-box hb-op" id="hb-ours" role="dialog" aria-modal="true" aria-labelledby="hb-ot" aria-describedby="hb-osm" tabindex="-1">' +
      '<div class="hb-oh"><h3 id="hb-ot">협약 중인 기관</h3><span id="hb-osm"></span><button type="button" id="hb-ours-close">닫기</button></div>' +
      '<div class="hb-ob"><div class="hb-sum"><p class="hb-fig" id="hb-ofig"></p><p class="hb-brk" id="hb-osum"></p><div class="hb-waf" id="hb-waf"></div></div>' +
      '<div class="db-scroll" id="hb-oscroll">' + WAIT + '</div><div class="hb-foot" id="hb-ofoot"></div></div></div>';
    host.appendChild(ov);
    pop = ov;
    popInert = kbb.inertBehind(ov, document.body);   // #hb-root도 overlay의 형제라 이 경로에 든다
    ov.addEventListener('keydown', function (ev) {
      if (ev.key === 'Escape') { ev.preventDefault(); ev.stopPropagation(); closePop(true); return; }
      if (ev.key !== 'Tab') return;
      const fs = Array.prototype.slice.call(ov.querySelectorAll('button, a[href], summary')).filter(function (x) { return !x.disabled && x.offsetParent !== null; });
      if (!fs.length) return;
      const first = fs[0], last = fs[fs.length - 1];
      if (ev.shiftKey && document.activeElement === first) { ev.preventDefault(); last.focus(); }
      else if (!ev.shiftKey && document.activeElement === last) { ev.preventDefault(); first.focus(); }
    });
    ov.addEventListener('mousedown', function (ev) { if (ev.target === ov) closePop(true); });
    renderOurs();
    const cl = $('hb-ours-close'); if (cl && cl.focus) cl.focus();
  }

  // ── NEXT 105: 목표 기관 변경 — 고르기·일괄 요청·결재 중 창·협약 개시일·자동 이월 ───────────────────
  // 규격: design-reviewer 2026-11-23_0919_ad69b2cf 5·6절. 모드는 서버 goal_change_mode 하나만 따른다(DIRECT·APPROVAL·null) — 결재·이월 스위치는 서버 설정이라 화면은 이 값과 carry_due만 본다.
  // 새 창 셋(일괄 요청·결재 진행 중·협약 개시일)은 공통 .dlg(dlg.js)로 연다. 기존 추가·옮기기·빼기 창(modal-box)은 이번 범위 밖이다. 순수 부분은 tchange.js.
  function goalMode() { return gs.st === 'ok' && gs.data ? tc.modeOf(gs.data) : null; }
  function isApproval() { return goalMode() === 'APPROVAL'; }
  function roleNow() { try { return String((root.store.loadProfile() || {}).team || '').trim(); } catch (e) { return ''; } }
  function dlgFallback() { return $('hb-pickall') || $('hb-goals'); }
  function moveChange(r, opener) {   // 관심 탭 띠 [목표 기관으로](결재 모드, 1곳) → 일괄 요청 창을 그 줄 하나가 미리 채워진 채로(규격 6-3). 목표 → 관심은 줄 단추 없이 띠 [관심 기관으로]·기관 상세 팝업 머리로만 한다(사용자 11-26)
    return { rows: [r], op: 'TO_GOAL', year: r.movable || 0, opener: opener };
  }
  // ── 고르기(체크박스): 눌러도 표를 다시 그리지 않는다(포커스·스크롤 유지) — 줄 클래스·띠만 고친다
  function pickRows() { return (gs.rows || []).filter(function (r) { return tc.pickable(r); }); }
  function syncPickDom() {
    const sc = $('hb-ts');
    if (!sc) return;
    Array.prototype.forEach.call(sc.querySelectorAll('input[data-pick]'), function (i) {
      const r = (gs.rows || []).filter(function (x) { return x.id === i.getAttribute('data-pick') && !x.out; })[0], on = !!r && tc.isPicked(gs.sel, r);
      i.checked = on;
      const tr = i.closest ? i.closest('tr') : null;
      if (tr && tr.classList) tr.classList.toggle('picked', on);
    });
  }
  // ── 툴바 [제안 사전준비](사용자 11-25 B): 표에서 기관 하나를 고를 때만 켜진다. 대상 = gs.sel.ids[0]. 꺼져 있어도 Tab으로 닿고(aria-disabled) 이유는 #hb-prep-why·title·누르면 상태 줄.
  function prepState() {
    // 관심 탭에서는 '지금 탭의 관심 줄'만 센다(사용자 12-06) — 목표 탭에서 고른 줄이 관심 탭 단추의 켜짐·꺼짐에 섞이지 않게. 관심 기관 제안 준비 스위치(C2b/C3)가 켜졌다는 신호는 아직 목록 응답에 없어 관심 줄은 지금처럼 꺼짐.
    // 목표 탭도 대칭: 목표 줄(GOAL)만 센다 — 관심 탭에서 고른 줄이 목표 탭 [제안 사전준비]를 끄지 않게(qa 12-06 P2-2)
    const wtab = gs.tab === 'watch', ids = gs.sel.ids.filter(function (id) { return (gs.sel.by[id].kind === 'WATCH') === wtab; });
    const n = ids.length, Pp = P(), roles = Pp && Array.isArray(Pp.CONFIRM_ROLES) ? Pp.CONFIRM_ROLES : [];
    let role = ''; try { role = String(U.actCtx().role || '').trim(); } catch (e) { role = ''; }
    if (!(U.serverMode() && U.hasEmp()) || roles.indexOf(role) < 0 || !canEditNow() || (dash.isViewOnly && dash.isViewOnly()) || (gs.st === 'ok' && !goalMode())) return { hidden: true };   // 확정 권한 역할 아님·보기 전용·서버 미연결·옛 서버(goal_change_mode 없음 = 고르기 열이 없다, qa P3-1)
    if (n === 0) return { why: '표에서 기관 하나를 고르면 켜집니다.' };
    if (n > 1) return { why: '기관을 하나만 고르세요. 지금 ' + n + '곳을 골랐습니다.' };
    const e = gs.sel.by[ids[0]], nm = String(e.regionName || '') + ' ' + String(e.name || '');
    if (e.kind === 'WATCH') return { why: '관심 기관은 목표 기관이 된 뒤에 시작합니다.' };
    if (gs.st !== 'ok' || Number(e.year) !== U.todayDate().getFullYear()) return { why: '올해 목표 기관만 제안 사전준비를 할 수 있습니다.' };   // 다른 해 목표이거나 목표 목록을 못 받은 경우(qa P3-2) — 아래 '공고 전' 이유 문장이 엉뚱하게 나오지 않게
    const rec = BYID[e.id];
    if (!rec) return { why: nm + tc.eun(nm) + ' 공고 정보를 찾지 못해 시작할 수 없습니다.' };
    const act = actOf(rec);
    if (act === 'open') {
      const pr = prepOfId(e.id);   // 열람 규칙(사용자 11-25): 담당자가 아닌 영업팀원은 상세를 못 본다 — 눌러도 못 열 건이라 꺼 두고 이유를 보인다
      if (pr && pr.can_view === false) return { on: false, why: prepFailMsg(e.id, '') };
    }
    if (act === 'open') return { on: true, open: true, e: e, why: e.name + tc.eun(e.name) + ' 사전준비 중입니다. 누르면 그 화면으로 갑니다.' };
    // 올해 목표 기관은 공고 상태(접수 기간 지남·입찰 종료·입찰 없음·지연)로 막지 않는다(사용자 11-25) — 확인 상자 본문 3에 사실 한 줄만
    if (act === 'confirm' || (act === 'closed' || act === 'past' || act === 'nobid' || act === 'delayed')) return { on: true, e: e, nm: nm, early: act === 'confirm' && dash.proposeEarly(rec, U.gateOpts()), status: act === 'confirm' ? (dash.proposeStatus ? dash.proposeStatus(rec, U.gateOpts()) : '') : act, why: nm + '의 제안 사전준비를 시작하고 담당자를 정하러 갑니다.' };
    if (act === 'wait') return { why: '제안 진행 상황을 확인하는 중입니다.' };
    return { why: dash.CONFIRM_WHY[act] || '지금은 이 기관의 제안 사전준비를 시작할 수 없습니다.' };
  }
  function paintPrep() {
    const b = $('hb-prep');
    if (!b) return;
    const s = prepState(), wy = $('hb-prep-why');
    b.hidden = !!s.hidden;
    if (s.hidden) return;
    b.setAttribute('aria-disabled', !s.on || gs.prepBusy ? 'true' : 'false');
    if (s.open) b.removeAttribute('aria-haspopup'); else b.setAttribute('aria-haspopup', 'dialog');   // 이미 진행 중이면 확인 상자 없이 바로 이동
    b.title = s.why;
    if (wy && wy.textContent !== s.why) wy.textContent = s.why;
    const label = gs.prepBusy ? '시작하는 중…' : '제안 사전준비';
    if (b.textContent !== label) b.textContent = label;
  }
  function prepOfId(id) { return dash.activePreps(Array.isArray(st.preps) ? st.preps : []).filter(function (x) { return idOf(x) === String(id); })[0]; }
  function openPrepOf(id) {   // 이미 진행 중인 기관의 사전준비 화면으로(/preps의 건)
    const p = prepOfId(id);
    return !!p && dash.goPrep(p);
  }
  function prepFailMsg(id, fallback) { return dash.prepNoViewMsg ? dash.prepNoViewMsg(prepOfId(id), fallback) : fallback; }   // can_view === false면 담당자 안내, 아니면 fallback
  function prepClick() {
    const s = prepState();
    if (s.hidden || gs.prepBusy) return;
    if (!s.on) { flash(s.why, '', 'info'); return; }   // 꺼짐: 아무것도 실행하지 않고 이유만 상태 줄에
    if (s.open) { if (!openPrepOf(s.e.id)) flash(prepFailMsg(s.e.id, '이 기관의 사전준비 건을 열지 못했습니다. 메뉴의 [영업추진 준비 › 제안 준비 › 대시보드]에서 여세요.')); return; }
    if (!root.dlg || !root.dlg.confirm) return;
    const e = s.e, text = dash.prepConfirmBody(e.name, s.early, s.status);   // 상세 팝업의 확인 상자와 같은 문구(dashboard.js 한 곳)
    root.dlg.confirm({ title: '제안 사전준비 — ' + s.nm, text: text, go: dash.PREP_CONFIRM_GO, cancel: '취소', goFirst: true }).then(function (ok) {
      if (ok && host) doPrepStart(e);
    });
  }
  function doPrepStart(e) {
    gs.prepBusy = true; paintPrep();
    dash.postConfirm(e.id, 'bid_board').then(function (x) {
      gs.prepBusy = false;
      if (!host) return;
      paintPrep();
      if (x.r.ok) {
        if (dash.goPrep(x.body)) return;   // 사전준비 화면으로(도착 화면의 상태 줄은 prep.js 몫)
        say(e.name + '의 제안 사전준비를 시작했습니다. 사전준비 화면을 열지 못했으니 [영업추진 준비 › 제안 준비 › 대시보드]에서 이 기관을 열어 담당자를 정하세요.', false);
        loadProgress();
        return;
      }
      const f = dash.confirmFail(x);
      if (f.again) {   // 409 PREP_ALREADY_ACTIVE — 오류 없이 그 건으로 이동
        loadProgress().then(function () { if (host && !openPrepOf(e.id)) say(prepFailMsg(e.id, '이미 사전준비 중인 기관입니다. 메뉴의 [영업추진 준비 › 제안 준비 › 대시보드]에서 여세요.'), false); });
        return;
      }
      say(String(f.msg || '').indexOf(e.name) >= 0 ? f.msg : e.name + ' 제안 사전준비: ' + f.msg, true);   // 고른 줄이 화면 밖일 수 있어 기관 이름을 붙인다(design 11-25 P3-2)
    }).catch(function () { gs.prepBusy = false; if (host) { paintPrep(); say('서버에 연결하지 못했습니다. 서버가 켜져 있는지 확인하세요.', true); } });
  }
  // 하단 선택 띠를 보일지(순수). 띠 단추는 고른 줄의 종류(목표·관심)별이라, 지금 탭의 종류 줄이 하나도 안 골라져 있으면
  // 다른 탭의 선택이 따라온 것 — 선택은 지키고 띠만 숨긴다(돌아오면 다시 나온다). 같은 탭에서 필터로 가려진 줄은 '이 화면 밖 n곳'으로 띠가 남는다.
  kbb.selBarVisible = function (tab, kinds, mode) {
    const n = (kinds ? Number(kinds.goal) || 0 : 0) + (kinds ? Number(kinds.watch) || 0 : 0);
    if (!mode || n === 0) return false;
    return (tab === 'watch' ? kinds.watch : kinds.goal) > 0;
  };
  function paintSel() {
    const mode = goalMode(), n = tc.selCount(gs.sel), bar = $('hb-selbar'), all = $('hb-pickall');
    paintPrep();
    if (all) {   // 머리 체크박스는 지금 보이는 줄만 다룬다
      const vis = pickRows(), k = vis.filter(function (r) { return tc.isPicked(gs.sel, r); }).length;
      all.checked = vis.length > 0 && k === vis.length; all.indeterminate = k > 0 && k < vis.length; all.disabled = vis.length === 0;
    }
    if (!bar) return;
    const errEl = $('hb-selerr');
    if (errEl) errEl.textContent = '';
    const stEl = $('hb-seln');
    if (!kbb.selBarVisible(gs.tab, tc.kindCounts(gs.sel), mode)) { bar.hidden = true; if (stEl) { stEl.innerHTML = ''; stEl.hbH = ''; } return; }
    bar.hidden = false;   // 먼저 보이게 한 뒤 글을 넣는다(role=status가 보이는 상태에서 바뀐 글을 읽도록, 규격 5-6)
    const kinds = tc.kindCounts(gs.sel), off = n - pickRows().filter(function (r) { return tc.isPicked(gs.sel, r); }).length;   // off = 탭·연도·거르기 때문에 지금 화면에 없는 고른 줄
    const wt = gs.tab === 'watch';   // 관심 탭 띠: 구분 대기 알림은 [수정하기]가 없어 뺀다(관심 구분은 바로 저장). 옮길 수 없는 이유는 띠에 미리 띄우지 않고 [목표 기관으로]를 눌렀을 때 창에서 알린다(12-11)
    const dn = wt ? 0 : tc.draftCount(gs.draft, gs.sel);   // 저장 전 구분 바뀜 곳 수 — 있으면 일반색 알림으로 띠에 늘 보인다(저장하거나 되돌리면 사라진다)
    const note = dn > 0 ? tc.autoPickNote(dn, tc.draftWhat(gs.draft, gs.sel)) : gs.selNote;
    const h = tc.selStatusHtml(n, gs.selMsg, kinds, off, note);
    if (stEl && stEl.hbH !== h) { stEl.innerHTML = h; stEl.hbH = h; }
    paintBulk();   // [수정하기]·[삭제하기] 켜짐·꺼진 이유(사용자 11-25 재요청)
  }
  function canBulkEdit() { return (!!gs.data && gs.data.value_edit_mode === 'DIRECT') || goalMode() === 'DIRECT'; }
  // [수정하기…] 창 두 칸의 켜짐 판정(고른 줄 기준) — tc.modeAvail이 문장까지 정한다
  function modeAvail() { return tc.modeAvail(gs.sel, { canBulk: canBulkEdit(), hasMode: !!goalMode(), year: U.todayDate().getFullYear() }); }
  function onPick(t) {
    if (!canEditNow()) { t.checked = false; return; }
    gs.selNote = '';   // 구분 저장 뒤 자동으로 골라 둔 알림은 다음 고르기 조작에서 지운다
    if (t.id === 'hb-pickall') {
      gs.selMsg = '';
      pickRows().forEach(function (r) {
        if (t.checked) { const res = tc.pick(gs.sel, tc.entryOfRow(r)); if (!res.ok) gs.selMsg = res.msg; }
        else tc.unpickRow(gs.sel, r.id, r.targetNo);
      });
      dropDraftChips();
      syncPickDom(); paintSel();
      return;
    }
    const id = t.getAttribute('data-pick'), r = (gs.rows || []).filter(function (x) { return x.id === id && !x.out; })[0];
    if (!r) { t.checked = false; return; }
    if (t.checked) { const res = tc.pick(gs.sel, tc.entryOfRow(r)); if (res.ok) gs.selMsg = ''; else { t.checked = false; gs.selMsg = res.msg; } }   // 20곳 한도·같은 기관 두 번은 체크하지 않고 띠에 알린다(5-6)
    else { tc.unpickRow(gs.sel, id, r.targetNo); gs.selMsg = ''; }
    dropDraftChips();
    syncPickDom(); paintSel();
  }
  function clearSelection() {
    tc.clearSel(gs.sel); gs.selMsg = ''; gs.selNote = '';
    dropDraftChips();
    syncPickDom(); paintSel();
    const f = $('hb-pickall') || $('hb-goals'); if (f && f.focus) f.focus();   // 띠가 사라지므로 눌렀던 단추 대신 표로
  }
  // ── 일괄 요청 창(.dlg--wide): 고른 줄 + 미리 채운 줄 + 넣기(ADD)를 한 창에서 동작·사유와 함께
  function cancelReasons() { return gs.data && gs.data.codes && Array.isArray(gs.data.codes.cancel_reasons) ? gs.data.codes.cancel_reasons : []; }
  // terms = 협약 개시일을 적을 수 있는 고른 목표 줄(기관 id → 달성 판정일 글). 바로 반영 칸 줄의 [협약 개시일 적기…]가 쓴다
  function chTerms() {
    const t = {};
    (gs.sel ? gs.sel.ids : []).forEach(function (id) {
      const r = (gs.rows || []).filter(function (x) { return x.id === id && !x.out && x.kind !== 'WATCH'; })[0];
      if (r && !!r.judgeFrom && !r.pend) t[id] = tc.judgeText(r);
    });
    return t;
  }
  function chCtx() { return { years: selYears(), tags: tagList(), reasons: cancelReasons(), terms: chTerms() }; }
  function chq(d, id) { return d.overlay.querySelector('#' + id); }
  function chItem(d, uid) { return d.items.filter(function (x) { return String(x.uid) === String(uid); })[0] || null; }
  function chLi(d, uid) { return d.overlay.querySelector('li.tc-item[data-uid="' + uid + '"]'); }
  const CH_CTL = { op: ['op', 't'], year: ['y'], edit: ['y', 't'], memo: ['m'], cancelCd: ['rs'], cancelEtc: ['etc'], text: ['m', 'etc'] };   // 수정 창에는 동작·연도 칸이 없어 구분 칸으로(NEXT 114)
  function chClearItem(d, it) {
    const li = chLi(d, it.uid), fe = chq(d, 'tc-i' + it.uid + '-e'), top = chq(d, 'tc-err');
    if (li) li.classList.remove('bad');
    if (fe) fe.textContent = '';
    if (top) top.textContent = '';
    ['op', 'y', 't', 'm', 'rs', 'etc'].forEach(function (k) {
      const c = chq(d, 'tc-i' + it.uid + '-' + k);
      if (!c || c.getAttribute('aria-invalid') !== 'true') return;
      c.removeAttribute('aria-invalid');
      const left = root.dlg.removeDescribedBy(c.getAttribute('aria-describedby'), 'tc-i' + it.uid + '-e');
      if (left) c.setAttribute('aria-describedby', left); else c.removeAttribute('aria-describedby');
    });
  }
  function chMarkItem(d, uid, f, msg) {   // 항목 상자에 빨간 테두리(.bad)와 한 줄 문장, 칸에는 aria-invalid·describedby. 커서를 옮길 칸을 돌려준다
    const li = chLi(d, uid), fe = chq(d, 'tc-i' + uid + '-e');
    if (!li) return null;
    li.classList.add('bad');
    if (fe) fe.textContent = msg;
    const ks = CH_CTL[f] || ['op'];
    let c = null;
    for (let i = 0; i < ks.length && !c; i += 1) c = chq(d, 'tc-i' + uid + '-' + ks[i]);
    if (!c) c = chq(d, 'tc-i' + uid + '-op') || li.querySelector('.tc-x');
    if (c && c.id) { c.setAttribute('aria-invalid', 'true'); c.setAttribute('aria-describedby', root.dlg.mergeDescribedBy(c.getAttribute('aria-describedby'), 'tc-i' + uid + '-e')); }
    return c;
  }
  function chClearErrors(d) {
    const te = chq(d, 'tc-err'); if (te) te.textContent = '';
    const re = chq(d, 'tc-re'); if (re) re.textContent = '';
    const rt = chq(d, 'tc-reason'); if (rt) rt.removeAttribute('aria-invalid');
    d.items.forEach(function (it) { chClearItem(d, it); });
  }
  function chShowErrors(d, v) {   // 누르기 전에는 막지 않고 누르면 칸마다(5-2). 맨 위 빠진 칸으로 커서
    let first = null;
    if (v.top) { const te = chq(d, 'tc-err'); if (te) te.textContent = v.top; }
    if (v.reason) { const t = chq(d, 'tc-reason'), p = chq(d, 'tc-re'); if (p) p.textContent = v.reason; if (t) { t.setAttribute('aria-invalid', 'true'); first = t; } }
    v.items.forEach(function (x) { const c = chMarkItem(d, x.uid, x.f, x.msg); if (!first && c) first = c; });
    if (first && first.focus) first.focus();
  }
  function chShowError(d, e) {   // 서버 오류: 위쪽 .dlg-err에는 "{n}번째 {기관}을 확인하세요."만, 항목 문장은 그 항목 상자에(같은 문장을 두 곳에 쓰지 않는다)
    const te = chq(d, 'tc-err'); if (te) te.textContent = e.top || '';
    let f = null;
    if (e.item) f = chMarkItem(d, e.item.uid, e.item.f, e.item.msg);
    else if (e.kind === 'field') { const t = chq(d, 'tc-reason'), p = chq(d, 'tc-re'); if (p) p.textContent = e.msg; if (t) { t.setAttribute('aria-invalid', 'true'); f = t; } }
    f = f || chq(d, 'tc-go');
    if (f && f.focus) f.focus();
  }
  function chPaintBusy(d) {
    const go = chq(d, 'tc-go'), body = d.overlay.querySelector('.dlg-body'), box = d.overlay.querySelector('.dlg');
    if (go) { root.dlg.setDisabled(go, d.busy); go.textContent = d.kind === 'edit' ? (d.busy ? '저장하는 중…' : tc.EDIT_GO) : (d.busy ? '올리는 중…' : tc.GO_TEXT[d.mode]); }   // 중복 제출을 막으려는 것(필수 칸 알림 때문이 아니다)
    if (body) body.inert = !!d.busy;
    if (box) box.setAttribute('aria-busy', d.busy ? 'true' : 'false');
    if (d.busy) { const t = chq(d, 'tc-t'); if (t && t.focus) t.focus(); }
  }
  function chPaintItem(d, it, focusKey) {   // 동작을 바꾸면 그 항목의 이전/이후 줄만 다시 그린다(동작 칸은 그대로 — 포커스 유지)
    const li = chLi(d, it.uid), old = li ? li.querySelector('.tc-ba') : null;
    if (!li || !old) return;
    const w = document.createElement('div');
    w.innerHTML = tc.afterBlockHtml(it, chCtx());
    li.replaceChild(w.firstChild, old);
    if (focusKey) { const e = chq(d, 'tc-i' + it.uid + '-' + focusKey); if (e && e.focus) e.focus(); }
  }
  function chRepaint(d) {
    const ol = chq(d, 'tc-items'), t = chq(d, 'tc-t');
    if (ol) ol.innerHTML = d.items.map(function (it, i) { return d.kind === 'edit' ? tc.editItemHtml(it, i + 1, chCtx()) : tc.itemHtml(it, i + 1, chCtx()); }).join('');
    if (t) t.textContent = d.kind === 'edit' || d.sets ? tc.editTitle(d.items.length) : tc.dlgTitle(d.mode, d.items.length);   // 두 칸 창은 어느 칸이든 '고른 기관 수정 — n곳'
  }
  function chFocusItem(d, it) {
    const li = it ? chLi(d, it.uid) : null, f = li ? (li.querySelector('select, input') || li.querySelector('.tc-x')) : chq(d, 'tc-go');
    if (f && f.focus) f.focus();
  }
  function chRemove(d, uid) {   // [목록에서 제외] — 이 요청에서 빼고 고른 것도 푼다(규격 5-1: '빼기'는 목표에서 빼기와 헷갈린다)
    const it = chItem(d, uid);
    if (!it || d.busy) return;
    const i = d.items.indexOf(it);
    d.items.splice(i, 1);
    if (d.sets) ['edit', 'approval'].forEach(function (k) {   // 두 칸 창: 같은 기관을 다른 칸 묶음에서도 뺀다
      if (d.sets[k] === d.items) return;
      const j = d.sets[k].map(function (x) { return x.uid; }).indexOf(it.uid);
      if (j >= 0) d.sets[k].splice(j, 1);
    });
    if (!it.add) tc.unpick(gs.sel, it.id);
    dropDraftChips();
    syncPickDom(); paintSel();
    if (!d.items.length) { d.done = true; root.dlg.close(d.overlay); return; }
    chRepaint(d);
    chFocusItem(d, d.items[i] || d.items[i - 1]);
  }
  // 두 칸(바로 반영/결재 요청) 바꾸기: 보이는 본문·안내·보내기 글자만 갈아 끼운다. 항목 모델은 그대로라 입력값이 남는다.
  function chSwitchMode(d, kind) {
    if (!d.sets || d.busy || d.gone || (kind !== 'edit' && kind !== 'approval') || kind === d.kind) return;
    chClearErrors(d);
    d.kind = kind; d.items = d.sets[kind]; d.mode = kind === 'edit' ? 'DIRECT' : d.apprMode;
    const m = { kind: kind, items: d.items, mode: d.mode, role: roleNow(), reason: d.reason };
    const body = d.overlay.querySelector('.dlg-body'), hint = chq(d, 'tc-hint');
    if (body) body.innerHTML = tc.modeBodyHtml(m, chCtx());
    if (hint) hint.textContent = tc.modeHint(m);
    d.overlay.setAttribute('data-kind', kind);
    chPaintBusy(d);   // [수정하기]/[결재 요청]·[바로 반영] 글자
  }
  // 줄 안 [협약 개시일 적기…]: 이 창을 닫고 개시일 창(결재 없음)을 연다 — 개시일은 줄마다 따로 저장한다(일괄 저장은 다음 단계)
  function chTermGo(d, b) {
    if (d.busy || d.gone) return;
    const id = b.getAttribute('data-inst') || '', r = (gs.rows || []).filter(function (x) { return x.id === id && !x.out && x.kind !== 'WATCH'; })[0];
    if (!r) { const te = chq(d, 'tc-err'); if (te) te.textContent = '이 기관은 지금 표에 없어 협약 개시일 창을 열 수 없습니다. 연도·탭을 바꿔 그 줄을 보이게 한 뒤 다시 여세요.'; return; }
    const dirty = !!String(d.reason || '').trim() || (d.sets ? d.sets.edit.concat(d.sets.approval) : (d.items || [])).some(function (x) { return x && x.touched; });
    if (dirty) {   // 고친 값이 있으면 창을 닫지 않는다 — 닫으면 고친 내용이 사라진다(design 11-25 P2-1 방식 a)
      const te = chq(d, 'tc-err');
      if (te) te.textContent = '고친 내용을 먼저 [' + (d.kind === 'approval' ? '결재 요청' : '수정하기') + ']로 보낸 뒤 협약 개시일을 적으세요. 지금 창을 닫으면 고친 내용이 사라집니다.';
      const go = chq(d, 'tc-go');
      if (go && go.focus) go.focus();
      return;
    }
    d.done = true;
    root.dlg.close(d.overlay, { restore: false });
    openTerm(r, $('hb-seledit') || $('hb-goals'));
  }
  function chOnChange(d, t) {
    if (d.busy || !t) return;
    if (t.name === 'tc-mode') { chSwitchMode(d, t.value); return; }
    if (t.id === 'tc-skip') { chSkipSet(d, !!t.checked); return; }
    if (t.id === 'tc-alltag') {   // 구분 한꺼번에 정하기(수정 창) — 고른 구분을 모든 항목에 적용하고 칸을 다시 그린다
      const tag = t.value; t.value = '';
      if (!tag) return;
      d.items.forEach(function (x) { x.tag = tag; x.touched = true; });
      chRepaint(d);
      return;
    }
    if (t.id === 'tc-allop') {   // 고른 목표 줄 모두에 같은 동작
      const op = t.value; t.value = '';
      if (!op) return;
      d.items.forEach(function (x) { if (!tc.isFixed(x) && !x.op) { tc.setOp(x, op); x.touched = true; } });   // 아직 동작이 비어 있는 항목에만(이미 정한 항목은 그대로)
      chRepaint(d);
      return;
    }
    const it = chItem(d, t.getAttribute && t.getAttribute('data-uid'));
    if (!it) return;
    const f = t.getAttribute('data-f');
    it.touched = true;
    chClearItem(d, it);
    if (f === 'op') { tc.setOp(it, t.value); chPaintItem(d, it, ''); }
    else if (f === 'year') it.year = Number(t.value) || 0;
    else if (f === 'tag') it.tag = t.value;
    else if (f === 'cancelCd') { it.cancelCd = t.value; if (it.cancelCd !== tc.ETC_CD) it.cancelEtc = ''; chPaintItem(d, it, 'rs'); }
  }
  function chOnInput(d, t) {
    if (d.busy || !t) return;
    if (t.id === 'tc-reason') {
      d.reason = t.value;
      const c = chq(d, 'tc-rc'); if (c) c.textContent = t.value.length + '/' + tc.REASON_MAX;
      const re = chq(d, 'tc-re'); if (re) re.textContent = '';
      t.removeAttribute('aria-invalid');
      return;
    }
    const it = chItem(d, t.getAttribute && t.getAttribute('data-uid'));
    if (!it) return;
    const f = t.getAttribute('data-f');
    it.touched = true;
    chClearItem(d, it);
    if (f === 'memo') it.memo = t.value; else if (f === 'cancelEtc') it.cancelEtc = t.value;
  }
  function chClosed(d) {   // dlg.close가 부른다 — [취소]·Esc·바깥 클릭·성공·화면 닫힘 모두 여기로
    d.gone = true;
    if (d.overlay.parentNode) d.overlay.parentNode.removeChild(d.overlay);
    if (chd === d) chd = null;
    if (!d.done) d.added.forEach(function (id) { tc.unpick(gs.sel, id); });   // [취소]: 미리 채운 항목만 버리고 이미 고른 줄은 그대로(6-3)
    if (host) { syncPickDom(); paintSel(); }
  }
  // o = { rows:[줄 모델](한 줄 동작이 미리 채움), op, year, tag, add:{id,name,regionName,year,tag,tagName,memo}(추가 창에서 넘어옴), opener }
  function openChange(o) {
    o = o || {};
    if (chd || trm || pnd || mmd || dlg || !root.dlg || !canEditNow()) return;
    const mode = goalMode();
    if (!mode) return;
    const edit = o.kind === 'edit';   // [수정하기…] 창: 두 칸(바로 반영 = 구분·메모 / 결재 요청 = 빼기·옮기기)을 한 창에(사용자 11-25). 두 칸 중 하나라도 켜져야 연다
    const av = edit ? modeAvail() : null;
    if (edit && (!tc.selCount(gs.sel) || !(av.edit.on || av.approval.on))) return;
    closeMenu(false);
    const added = [], pre = {};
    let fail = '';
    (o.rows || []).forEach(function (r) {
      if (fail) return;
      const had = tc.hasSel(gs.sel, r.id), res = tc.pick(gs.sel, tc.entryOfRow(r));
      if (!res.ok) { fail = res.msg; return; }
      if (!had) added.push(r.id);
      pre[r.id] = { op: o.op, year: o.year || (o.yearByRow ? Number(r.movable) || 0 : 0), tag: o.tag || '' };   // yearByRow: 관심 여러 곳을 한 번에 옮길 때 줄마다 옮길 수 있는 연도로 미리 채운다
    });
    if (!fail && o.add) { if (tc.hasSel(gs.sel, o.add.id)) fail = tc.DUP_MSG; else if (tc.selCount(gs.sel) >= tc.MAX_ITEMS) fail = tc.CAP_MSG; }
    if (fail) { added.forEach(function (id) { tc.unpick(gs.sel, id); }); say(fail, true); syncPickDom(); paintSel(); return; }
    let uid = 0;
    // 두 칸 창은 같은 고른 줄로 항목 묶음을 둘 만든다(같은 uid·같은 스냅샷) — 칸을 바꿔 오가도 입력값이 남고, 보내는 것은 보이는 쪽뿐이다
    const sets = { edit: [], approval: [] };
    // o.only = [기관 id]: 관심 탭 띠처럼 '이 줄들만' 창에 담는다 — 다른 탭에서 고른 줄이 섞이지 않고, 성공해도 그 줄들만 선택에서 빠진다(사용자 12-06)
    // only가 없는 경로([목표 기관 추가]·[수정하기] 등)는 옮길 시기 아닌 관심 줄(moveYear 0)을 항목에서 뺀다 — 관심 탭에서 고른 줄이 TO_GOAL로 새어 연도를 골라 올라가지 않게(qa 12-06 P2-1)
    let dropped = 0;
    const useIds = o.only ? gs.sel.ids.filter(function (id) { return o.only.indexOf(id) >= 0; })
      : gs.sel.ids.filter(function (id) { const e = gs.sel.by[id]; if (e.kind === 'WATCH' && !(Number(e.moveYear) > 0)) { dropped += 1; return false; } return true; });
    const dropMsg = dropped ? '옮길 시기 아닌 관심 기관 ' + dropped + '곳은 담지 않았습니다.' : '';
    if (!useIds.length && !o.add) { added.forEach(function (id) { tc.unpick(gs.sel, id); }); say(dropMsg || '담을 기관이 없습니다.', true); syncPickDom(); paintSel(); return; }
    const items = useIds.map(function (id) {
      const it = tc.newItem(++uid, gs.sel.by[id]), p = pre[id];   // 항목의 이전 줄은 고른 줄의 스냅샷(같은 객체 — 목록을 다시 받으면 제자리 갱신)
      if (edit) {
        const ia = tc.newItem(uid, gs.sel.by[id]);
        tc.setOp(it, 'EDIT', { tag: (tc.draftOf(gs.draft, gs.sel.by[id]) || {}).tagCd });   // 연도·메모는 지금 값, 구분은 대기 중인 값으로 미리 채운다(없으면 지금 값). 관심 줄은 고정 동작이라 그대로
        { const da = tc.draftAim(gs.draft, gs.sel.by[id]); if (da !== undefined) it.aim = da; }   // 금고 방식 대기도 미리 채운다
        sets.edit.push(it); sets.approval.push(ia);
      } else if (p && !tc.isFixed(it)) tc.setOp(it, p.op, p);
      return it;
    });
    if (o.add && !edit) items.push(tc.addItem(++uid, o.add));
    const kind0 = edit ? (av.edit.on ? 'edit' : 'approval') : 'approval';
    const active = edit ? sets[kind0] : items;
    const w = document.createElement('div');
    const skipOk = !edit && tc.skipAvail(gs.data);   // NEXT 140 — 서버 approval_skip_available === true 일 때만 체크 칸(수정하기 두 칸 창에는 없다)
    w.innerHTML = edit ? tc.editDialogHtml({ kind: kind0, items: active, mode: mode, role: roleNow(), reason: '', n: items.length, avail: av }, chCtx()) : tc.dialogHtml({ mode: mode, items: items, reason: '', role: roleNow(), skipAvail: skipOk, skip: false }, chCtx());
    // 바로 반영 칸은 사유·결재 없이 반영하므로 mode 를 'DIRECT'로 두고 kind 로만 갈래를 안다(검사·본문·글자). apprMode = 결재 칸이 쓸 모드
    const hint = dropMsg || o.note || '';   // o.note = 띠에서 일부만 옮길 수 있을 때의 이유(12-11). only 경로라 dropMsg와 겹치지 않는다
    if (hint) {   // 빠진 줄 안내: 창 위 안내 영역(.dlg-note)에 한 줄 더(없으면 상태 줄)
      const dn = w.querySelector ? w.querySelector('.dlg-note') : null;
      if (dn && document.createElement) { const p = document.createElement('p'); p.className = 'dlg-hint'; p.id = 'tc-dropnote'; p.textContent = hint; dn.appendChild(p); } else say(hint, false);
    }
    const ov = w.firstChild, d = { overlay: ov, mode: edit && kind0 === 'edit' ? 'DIRECT' : mode, apprMode: mode, kind: edit ? kind0 : 'approval', items: active, sets: edit ? sets : null, reason: '', skip: false, busy: false, gone: false, done: false, added: added, only: !!o.only || dropped > 0 };   // 빠진 줄이 있으면 담았던 줄만 선택에서 뺀다(빠진 관심 줄의 선택은 남긴다)
    chd = d;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || d.gone) return;
      if (b.id === 'tc-cancel') root.dlg.requestClose(ov);   // 올리는 중에도 닫는다 — 결과는 띠로
      else if (b.id === 'tc-go') submitChange(d);
      else if (b.classList.contains('tc-x')) chRemove(d, b.getAttribute('data-uid'));
      else if (b.classList.contains('tc-termgo')) chTermGo(d, b);
    });
    ov.addEventListener('change', function (ev) { chOnChange(d, ev.target); });
    ov.addEventListener('input', function (ev) { chOnInput(d, ev.target); });
    document.body.appendChild(ov);   // 덮개는 body 직계여야 dlg가 나머지 화면을 inert로 막는다
    if (o.opener && o.opener.focus && document.body.contains(o.opener)) o.opener.focus();   // 닫으면 이 단추로 돌아온다(dlg가 연 순간의 포커스를 기억)
    root.dlg.open(ov, {
      isDirty: function () { return !!String(d.reason).trim() || (d.sets ? d.sets.edit.concat(d.sets.approval) : d.items).some(function (x) { return x.touched; }); },
      onClose: function () { chClosed(d); }, restoreFallback: dlgFallback });
    syncPickDom(); paintSel();
  }
  // 409 뒤: 보는 연도 목록은 loadGoals가 새로 읽는다. 다른 연도에서 고른 줄은 그 응답으로 못 고치므로 서버가 준 최신 기록(detail.latest)으로,
  // 그것도 없으면 그 연도 목록을 따로 읽어 갱신한다(안 그러면 base_rev_no가 낡아 같은 오류가 되풀이된다).
  function refreshAfterConflict(e, d) {
    const it = e.item ? d.items.filter(function (x) { return x.uid === e.item.uid; })[0] : null, sn = it ? it.snap : null;
    const other = !!sn && sn.kind !== 'WATCH' && Number(sn.year) !== Number(goalYear());
    const applied = other && tc.applyLatest(sn, e.latest);
    const extra = other && !applied ? fetchJson('/bid-targets?year=' + encodeURIComponent(sn.year)).then(function (t) {
      if (t.status !== 'ok' || !t.data || !host) return;
      tc.reconcile(tc.oneSel(sn), kbb.goalRows(t.data.items, goalCtx()), [], Number(sn.year));   // 임시 묶음에서 고쳐도 snap은 같은 객체라 창이 새 기록 번호를 본다
    }) : Promise.resolve();
    return Promise.all([loadGoals(), extra]);
  }
  // NEXT 140 — '결재 건너뛰기(시연)' 체크 반영: 경고 문구·사유 '(선택)' 표시를 바꾼다
  function chSkipSet(d, on) {
    d.skip = !!on;
    const l = chq(d, 'tc-skipl'), h = chq(d, 'tc-skiph'), rl = chq(d, 'tc-rl'), re = chq(d, 'tc-re'), rt = chq(d, 'tc-reason');
    if (l) l.classList.toggle('on', d.skip);
    if (h) { h.innerHTML = tc.skipHintHtml(d.skip); h.classList.toggle('warn', d.skip); }
    if (rl) rl.innerHTML = tc.reasonLabelHtml(d.skip);
    if (re) re.textContent = '';
    if (d.skip && rt) rt.removeAttribute('aria-invalid');   // 사유가 선택이 되면 '사유를 적으세요' 표시도 걷는다
    chSkipDlgHint(d);
  }
  // 창 위 안내('결재가 끝날 때까지 … 고칠 수 없습니다')는 '바로 승인' 경고와 어긋나므로 체크 중에는 숨기고(hidden = 읽기 흐름에서도 빠짐) 해제하면 되살린다
  function chSkipDlgHint(d) {
    const dh = d.overlay.querySelector('.dlg-note .dlg-hint');
    if (dh) dh.hidden = !!d.skip;
  }
  // 서버가 꺼졌거나 꺼진 것으로 확인되면 체크 칸을 걷고 안내한다(제출은 하지 않는다)
  function chSkipOff(d, msg) {
    d.skip = false;
    const b = chq(d, 'tc-skipbox'); if (b && b.parentNode) b.parentNode.removeChild(b);
    const rl = chq(d, 'tc-rl'); if (rl) rl.innerHTML = tc.reasonLabelHtml(false);
    chSkipDlgHint(d);
    const te = chq(d, 'tc-err'); if (te) te.textContent = msg || tc.SKIP_OFF_MSG;
    const go = chq(d, 'tc-go'); if (go && go.focus) go.focus();
  }
  function submitChange(d) {
    if (chd !== d || d.busy || d.gone) return;
    chClearErrors(d);
    if (d.skip && !tc.skipAvail(gs.data)) { chSkipOff(d, tc.SKIP_OFF_MSG); return; }   // 그사이 다시 읽은 설정이 꺼져 있으면 보내지 않는다
    const so = { mode: d.mode, reason: d.reason, skip: !!d.skip };
    const v = tc.validate(d.items, so);
    if (!v.ok) { chShowErrors(d, v); return; }
    d.busy = true; chPaintBusy(d);
    const btn = d.kind === 'edit' ? tc.BTN.values : undefined;
    kbb.submitChanges(tc.buildBody(d.items, so), so.skip && d.kind !== 'edit' ? tc.BTN.skip : btn).then(function (x) {
      d.busy = false;
      if (!host) return;
      if (!d.gone) chPaintBusy(d);
      if (x && (x.status === 200 || x.status === 201) && x.body) { finishChange(d, x.body); return; }
      const e = tc.errorOf(x, d.items);
      const show = function () { if (d.gone) say(e.item ? e.top + ' ' + e.item.msg : (e.msg || e.top), true); else chShowError(d, e); };   // 닫은 뒤 늦게 온 실패는 띠로
      if (e.skipOff) { loadGoals().then(function () { if (!d.gone) chSkipOff(d, e.top); else say(e.top, true); }); return; }   // 서버 스위치가 꺼짐 — 다시 읽고 체크 칸을 걷는다
      if (e.refresh) refreshAfterConflict(e, d).then(function () { if (!d.gone) chRepaint(d); show(); });   // STALE·CHANGE_PENDING: 다시 읽고 이전 줄·기록 번호를 새로(고른 동작·칸 값은 그대로)
      else show();
    });
  }
  function finishChange(d, body) {
    const res = tc.resultOf(body, d.items.length, d.kind), ids = d.items.map(function (x) { return x.id; });
    d.done = true;
    if (d.only) ids.forEach(function (id) { tc.unpick(gs.sel, id); }); else tc.clearSel(gs.sel);   // only 창: 담았던 줄만 뺀다(다른 탭에서 고른 줄은 남긴다)
    gs.selMsg = ''; gs.selNote = '';
    dropDraftChips();
    if (!d.gone) root.dlg.close(d.overlay, { restore: false });
    say(res.text, false, res.mode === 'APPROVAL' ? 'inbox' : '');
    if (res.mode === 'DIRECT') gs.justIds = ids;
    loadGoals();
    const t = $('hb-pickall') || $('hb-goals'); if (t && t.focus) t.focus();
  }
  // 추가 창 → 일괄 요청 창(APPROVAL): 추가 창을 닫고 같은 자리에서 바뀐다. 닫으면 추가 창을 연 단추로 돌아온다.
  function addToChange(d, eff) {
    const m = d.m, a = { id: m.inst.id, name: m.inst.name, regionName: dash.regionName((m.inst.rec && m.inst.rec.region) || ''), year: eff.year, tag: m.tag,
      tagName: (tagList().filter(function (z) { return z.code === m.tag; })[0] || {}).name || kbb.TAG[m.tag] || m.tag, memo: String(m.memo || '').trim() };
    if (tc.hasSel(gs.sel, a.id)) { setDlgErr('hb-a-err', tc.DUP_MSG); return; }
    if (tc.selCount(gs.sel) >= tc.MAX_ITEMS) { setDlgErr('hb-a-err', tc.CAP_MSG); return; }
    const opener = d.opener;
    closeDlg('none');
    openChange({ add: a, opener: opener });
  }
  // ── 띠 [수정하기]·[삭제하기](사용자 11-25 재요청): 두 칸 창 대신 '선택한 n곳에 대하여 …하시겠습니까?' 확인 상자(공통 .dlg, tc.bulkDialogHtml) 하나.
  // 보낼 줄은 열 때·보낼 때 지금 상태로 구한다(tc.editState·tc.deleteState). 성공하면 보낸 줄만 선택에서 빼고(나머지 선택·구분 대기는 그대로), 실패하면 아무것도 비우지 않는다.
  // 메모 키는 보내지 않는다(tc.buildBody EDIT) — 서버가 '키 없음 = 지금 값 유지'(BidTargetRules.keepUnsent)라 빈 값으로 덮이지도, 금칙어가 든 옛 메모에 막히지도 않는다(qa 11-25 P2-1).
  function editNow() { return tc.editState(gs.sel, gs.draft, { canBulk: canBulkEdit() }); }
  // 제안 준비 중인 기관(사용자 11-27): /preps 건 중 state_cd가 tc.PREP_BLOCK_STATES(서버 PREP_ACTIVE와 같은 집합)인 첫 건. 제안 준비 자료를 못 받았으면 null — 막지 않고 서버 판정에 맡긴다.
  function prepBlockOf(e) {
    if (!e || panelState().state !== 'ok') return null;
    return (Array.isArray(st.preps) ? st.preps : []).filter(function (p) { return idOf(p) === String(e.id) && tc.isPrepBlock(p.state_cd || p.stateCd); })[0] || null;
  }
  function prepNoView(id) { return tc.prepNoView(prepBlockOf({ id: id })); }   // 제안 준비 화면을 볼 수 없는 계정(can_view 거짓)이면 안내가 '담당에게 중단을 요청'으로 바뀐다(qa 11-27)
  const PREP_CTX = { noView: prepNoView };
  function delNow() { return tc.deleteState(gs.sel, { hasMode: !!goalMode(), nReasons: cancelReasons().length, noWatch: noWatchNow(), year: U.todayDate().getFullYear(), prepOf: prepBlockOf }); }
  function towNow() { return tc.toWatchBulkState(gs.sel, { hasMode: !!goalMode(), noWatch: noWatchNow(), year: U.todayDate().getFullYear(), prepOf: prepBlockOf }); }   // 띠 [관심 기관으로](사용자 11-26)
  function yearSpan() { const ys = selYears(); return { y0: Math.min.apply(null, ys), y1: Math.max.apply(null, ys) }; }   // 옮길 시기 문구의 연도 범위 = 선택 가능 연도의 최소~최대(서버 selectable_years 우선, qa 12-06 P3-3)
  function togNow() { const sp = yearSpan(); return tc.toGoalBulkState(gs.sel, { hasMode: !!goalMode(), y0: sp.y0, y1: sp.y1 }); }   // 관심 탭 띠 [목표 기관으로](사용자 12-06)
  function unwNow() { return tc.unwatchBulkState(gs.sel); }   // 관심 탭 띠 [관심 기관에서 제외]
  function bulkNow(kind) { return kind === 'delete' ? delNow() : (kind === 'towatchn' ? towNow() : editNow()); }
  function paintBulk() {   // 꺼져도 Tab으로 닿는다(aria-disabled) — 이유는 title·sr, 누르면 상태 줄(#hb-prep과 같은 방식)
    const wt = gs.tab === 'watch';   // 탭마다 띠 단추가 다르다: 목표 = 수정하기·관심 기관으로·목표 기관에서 제외 / 관심 = 목표 기관으로·관심 기관에서 제외(숨긴 단추는 Tab 순서에서도 빠진다)
    ['hb-seledit', 'hb-seltow', 'hb-seldel'].forEach(function (id) { const b = $(id); if (b) b.hidden = wt; });
    ['hb-seltog', 'hb-selunw'].forEach(function (id) { const b = $(id); if (b) b.hidden = !wt; });
    (wt ? [['hb-seltog', togNow()], ['hb-selunw', unwNow()]] : [['hb-seledit', editNow()], ['hb-seltow', towNow()], ['hb-seldel', delNow()]]).forEach(function (p) {
      const b = $(p[0]), wy = $(p[0] + '-why'), why = p[1].on ? '' : p[1].why;
      if (!b) return;
      b.setAttribute('aria-disabled', p[1].on ? 'false' : 'true');
      if (why) b.title = why; else b.removeAttribute('title');
      if (wy && wy.textContent !== why) wy.textContent = why;
    });
  }
  function bulkClick(kind, btn) {
    if (chd || trm || pnd || mmd || dlg) return;
    const s = bulkNow(kind);
    if (!s.on && tc.isPrepWhy(s.why)) { openBulk(kind, s, btn); return; }   // 고른 기관이 모두 제안 준비 중: 단추는 꺼져 있어도(title·sr) 눌러 이유와 [제안 준비 화면으로 →]를 본다(사용자 11-27)
    if (!s.on && kind === 'edit') { selErr(s.why); return; }   // [수정하기] 막힘: 띠 아래 빨간 줄(12-11, 시안 ②)
    if (!s.on && s.why && blockNotice({ title: String((btn && btn.textContent) || '').trim(), text: s.why }, btn)) return;   // 그 밖의 막힘: 안내 창
    if (!s.on) { flash(s.why, '', 'info'); return; }
    openBulk(kind, s, btn);
  }
  function selErr(t) {
    const e = $('hb-selerr');
    if (e) e.textContent = t || ''; else flash(t, '', 'info');
  }
  // ── 관심 탭 띠 [목표 기관으로]·[관심 기관에서 제외](사용자 12-06) — 지금 탭(관심)에서 고른 줄만 대상. 목표 탭에서 고른 줄은 건드리지 않고 남긴다.
  function watchRowOfEntry(e) {   // 고른 줄의 현재 줄 모델(거르기로 가려졌으면 고른 때의 스냅샷으로 줄 모양을 만든다)
    const r = (gs.wrows || []).filter(function (x) { return x.id === e.id; })[0];
    return r || { id: e.id, name: e.name, regionName: e.regionName, kind: 'WATCH', targetNo: e.targetNo, revNo: e.revNo, targetYear: e.year, tagCd: e.tagCd, tagName: e.tagName, aimCd: e.aimCd, aimName: e.aimName, memo: e.memo,
      ownerEmpNo: e.ownerEmpNo, ownerName: e.ownerName, movable: e.moveYear, closed: e.closed, pend: e.pend };
  }
  // 꺼진 관심 탭 띠 단추를 누르면 작은 안내 창(공통 confirm을 [확인] 하나로 쓴다) — 상태 줄 flash는 같은 문장이 중복으로 읽히지 않게 생략(사용자 12-06). 닫으면 그 단추로 돌아온다.
  function blockNotice(n, btn) {
    const d = root.dlg;
    if (!d || !d.confirm) return false;
    const p = d.confirm({ title: n.title, text: n.text, go: '확인', cancel: '', focusGo: true });
    const ov = document.getElementById('dlg-confirm'), cx = ov && ov.dlgState ? ov.dlgState.cancel : null;
    if (cx) cx.style.display = 'none';
    p.then(function () { if (cx) cx.style.display = ''; if (btn && btn.focus && document.body.contains(btn)) btn.focus(); });
    return true;
  }
  function togClick(btn) {
    if (chd || trm || pnd || mmd || dlg) return;
    const s = togNow(), sp = yearSpan(), nt = tc.blockNotice('tog', s, { y0: sp.y0, y1: sp.y1, hasMode: !!goalMode() });
    if (!s.on && nt && blockNotice(nt, btn)) return;   // 옮길 줄이 하나도 없어 꺼짐: 안내 창
    if (!s.on) { flash(s.why, '', 'info'); return; }   // 그 밖의 꺼짐(고른 줄 없음 등): 이유만 상태 줄에
    const rows = s.send.map(watchRowOfEntry), only = s.send.map(function (e) { return e.id; });
    const note = s.skip.length ? tc.TOGOAL_NOTE(s.skip.length, sp.y0, sp.y1, s.skip.length + s.send.length) : '';   // 일부만 옮길 수 있으면 그 이유를 여는 창에 싣는다(12-11)
    if (rows.length === 1) { if (isApproval()) openChange(Object.assign(moveChange(rows[0], btn), { only: only, note: note })); else openMove('togoal', rows[0], btn, note); return; }   // 1곳은 지금 줄 단추 때와 같은 흐름
    openChange({ rows: rows, op: 'TO_GOAL', yearByRow: true, opener: btn, only: only, note: note });
  }
  function unwClick(btn) {
    if (chd || trm || pnd || mmd || dlg || gs.unwBusy) return;
    const s = unwNow(), nt = tc.blockNotice('unw', s, {});
    if (!s.on && nt && blockNotice(nt, btn)) return;   // 빼지 못하는 줄뿐이라 꺼짐: 안내 창
    if (!s.on) { flash(s.why, '', 'info'); return; }
    if (s.send.length === 1) { openCancel(watchRowOfEntry(s.send[0]), btn); return; }
    if (!root.dlg || !root.dlg.confirm || !canEditNow()) return;
    const n = s.send.length;
    root.dlg.confirm({ title: '관심 기관에서 제외 — ' + n + '곳',
      text: '내 관심 기관에서만 빠집니다. 다른 사람의 관심과 팀 목표에는 영향이 없습니다. 뺀 기록(누가·언제)은 남고, 다시 넣을 수 있습니다.\n' + s.send.map(function (e) { return '· ' + e.regionName + ' ' + e.name; }).join('\n'),
      go: n + '곳 제외', cancel: '취소', danger: true }).then(function (ok) { if (ok && host) doUnwatchMany(s.send); });
  }
  // 서버에 관심 묶음 제외 API가 없어(DELETE my-watch는 한 곳씩) 차례로 부른다. 일부만 되면 '관심 기관 n곳 중 k곳 제외, 남은 곳: …'으로 알리고 목록을 다시 읽는다 — 제외된 줄은 reconcile이 선택에서 뺀다.
  function doUnwatchMany(list) {
    gs.unwBusy = true;
    const ok = [], bad = [];
    say('관심 기관 ' + list.length + '곳을 제외하는 중…', false);   // 차례로 보내는 동안 진행 표시(qa 12-06 P3-1)
    let already = 0;   // 서버가 '이미 제외됨'(nochange)이라 답한 곳 — 성공으로 세되 문구에 따로 밝힌다
    return list.reduce(function (p, e) {
      return p.then(function () {
        return kbb.unwatch(e.id).then(function (x) { const o = kbb.unwatchOutcome(x); if (o.kind === 'saved' || o.kind === 'nochange') { ok.push(e); if (o.kind === 'nochange') already += 1; } else bad.push({ e: e, msg: o.msg }); });
      });
    }, Promise.resolve()).then(function () {
      gs.unwBusy = false;
      ok.forEach(function (e) { tc.unpick(gs.sel, e.id); });   // 제외에 성공한 줄은 목록 다시 읽기(reconcile)를 기다리지 않고 바로 선택에서 뺀다(loadGoals가 실패해도 남지 않게, qa P3-2)
      if (!host) return;
      const n = list.length, k = ok.length, left = (gs.wrows || []).filter(function (r) { return !ok.some(function (e) { return e.id === r.id; }); })[0], inc = already ? ' (이미 제외된 ' + already + '곳 포함)' : '';
      syncPickDom(); paintSel();
      if (!bad.length) say('관심 기관 ' + k + '곳을 제외했습니다.' + inc, false);
      else if (!k) say('관심 기관 ' + n + '곳을 제외하지 못했습니다. ' + (bad[0].msg || ''), true);
      else say('관심 기관 ' + n + '곳 중 ' + k + '곳 제외' + inc + ', 남은 곳: ' + tc.prepNames(bad.map(function (b) { return b.e.name; })) + '. ' + (bad[0].msg || ''), true);
      gs.focusNext = { inst: left ? left.id : '' };   // 남은 첫 줄 이름, 없으면 [관심 기관 추가]
      loadGoals();
    });
  }
  function blockedOf(s) {   // 막힌 기관의 제안 준비 건(제외·관심으로 두 갈래에서 모은다) → [{ id, prep }]
    const pm = {}, pw = s.watch || {};
    (s.block || []).concat(pw.block || []).forEach(function (e) { const p = (s.prep || {})[e.id] || (pw.prep || {})[e.id]; if (p) pm[e.id] = { id: e.id, prep: p }; });
    return Object.keys(pm).map(function (k) { return pm[k]; });
  }
  function bulkModel(kind, s) {
    const del = kind === 'delete', y0 = U.todayDate().getFullYear(), w = del ? s.watch : null;   // w = 제외 창 둘째 갈래(관심 기관으로 옮기기)의 판정
    const row = function (e, skip) { return { name: e.name, regionName: e.regionName, skip: skip, text: skip ? (del ? tc.DEL_SKIP : tc.EDIT_SKIP) : (del ? tc.deleteLine(e, gs.draft) : tc.editLine(e, gs.draft)) }; };
    const blk = s.block || [];   // 제안 준비 중이라 막힌 줄(사용자 11-27): 목록엔 회색 '제안 준비 중 — 중단 뒤 제외', 안내 문장은 갈래별 대상 칸에
    const blkRow = function (e) { return { name: e.name, regionName: e.regionName, skip: true, text: kind === 'towatchn' ? tc.TOWATCH_PREP_LINE : tc.DEL_PREP_LINE }; };
    const pnoteOf = function (x, op) { return x && x.block && x.block.length && x.send.length ? tc.prepPartNote(x.block.map(function (e) { return e.name; }), x.send.length, op) : ''; };
    // 보낼 기관 이름·화면 밖 수·저장 전 대기 수(qa 11-26 P2-1·P2-2): 제외 창은 갈래마다(ctgt = 제외, wtgt = 관심으로), [관심 기관으로] 창은 wtgt 하나
    const tgtOf = function (list, pnote) { return Object.assign({ names: list.map(function (e) { return e.name; }), off: tc.offCount(list, gs.rows), pnote: pnote || '' }, tc.draftInfo(gs.draft, gs.sel, list)); };
    const pall = blk.length > 0 && !s.send.length;   // 고른 기관이 모두 제안 준비 중
    const pop = kind === 'towatchn' ? 'towatch' : 'delete', pnames = blk.map(function (e) { return e.name; }), pbl = blk.map(function (e) { return s.prep[e.id]; });
    return { kind: kind, what: del ? '' : tc.draftWhat(gs.draft, gs.sel), mode: goalMode(), role: roleNow(), n: s.send.length, total: tc.selCount(gs.sel), reasons: cancelReasons(),
      ctgt: del ? tgtOf(s.send, pnoteOf(s, 'delete')) : null, wtgt: del ? (w && w.on ? tgtOf(w.send, pnoteOf(w, 'towatch')) : null) : (kind === 'towatchn' ? tgtOf(s.send, pnoteOf(s, 'towatch')) : null),
      wn: w ? w.send.length : 0, won: !!(w && w.on), wwhy: w && !w.on ? w.why : '',
      pall: pall, pn: blk.length, pgo: blockedOf(s).some(function (b) { return !tc.prepNoView(b.prep); }), pname: pnames[0] || '', pq: pall ? tc.prepAllNote(pnames, pbl, pop) : '',
      thisYear: s.send.every(function (e) { return Number(e.year) === y0; }),
      rows: s.send.map(function (e) { return row(e, false); }).concat(s.skip.map(function (e) { return row(e, true); })).concat(blk.map(blkRow)) };
  }
  function bulkErr(d, msg) {
    const te = chq(d, 'tc-bd-err'); if (te) te.textContent = msg || '';
    const go = chq(d, 'tc-bd-go'); if (msg && go && go.focus) go.focus();
  }
  function bulkPaint(d) {
    const go = chq(d, 'tc-bd-go'), body = d.overlay.querySelector('.dlg-body'), box = d.overlay.querySelector('.dlg');
    if (go) { root.dlg.setDisabled(go, d.busy); go.textContent = d.busy ? d.busyText : d.goText; }
    if (body) body.inert = !!d.busy;
    if (box) box.setAttribute('aria-busy', d.busy ? 'true' : 'false');
    if (d.busy) { const t = chq(d, 'tc-bd-t'); if (t && t.focus) t.focus(); }
  }
  function openBulk(kind, s, opener) {
    if (chd || trm || pnd || mmd || dlg || !root.dlg || !canEditNow() || !goalMode()) return;
    closeMenu(false);
    const w = document.createElement('div');
    w.innerHTML = tc.bulkDialogHtml(bulkModel(kind, s));
    const appr = goalMode() === 'APPROVAL';
    const ov = w.firstChild, d = { overlay: ov, bulk: kind, goText: '', busyText: kind === 'edit' ? '수정하는 중…' : (appr ? '올리는 중…' : (kind === 'towatchn' ? '옮기는 중…' : '제외하는 중…')), busy: false, gone: false, done: false, added: [] };   // added: chClosed가 쓴다(미리 채운 항목 없음)
    chd = d;
    d.blocked = blockedOf(s);
    d.goText = chq(d, 'tc-bd-go').textContent;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || d.gone) return;
      if (b.id === 'tc-bd-cancel') root.dlg.requestClose(ov);   // 올리는 중에도 닫는다 — 결과는 상태 줄로
      else if (b.id === 'tc-bd-prep') openPrepFromBulk(d);   // [제안 준비 화면으로 →]: 창을 닫고 막힌 기관의 제안 준비 화면으로(사용자 11-27)
      else if (b.id === 'tc-bd-go') submitBulk(d);
    });
    ov.addEventListener('change', function (ev) {   // 라디오(제외/관심으로)를 바꾸면 사유 칸·보내기 글자를, 빼는 사유 '기타'를 고르면 입력칸을 연다
      if (ev.target && ev.target.name === 'tc-bd-do') { bulkChoose(d, ev.target.value); return; }
      if (!ev.target || ev.target.id !== 'tc-bd-rs') return;
      const row = chq(d, 'tc-bd-etcrow'), et = chq(d, 'tc-bd-etc');
      if (row) row.hidden = ev.target.value !== tc.ETC_CD;
      if (row && !row.hidden && et && et.focus) et.focus();
    });
    document.body.appendChild(ov);
    if (opener && opener.focus && document.body.contains(opener)) opener.focus();
    root.dlg.open(ov, { focus: chq(d, 'tc-bd-cancel'), isDirty: function () { const r = chq(d, 'tc-bd-rs'); return !!r && bulkChoice(d) !== 'towatch' && !!r.value; }, onClose: function () { chClosed(d); }, restoreFallback: dlgFallback });   // 첫 커서는 안전한 쪽 [취소](DESIGN 확인 창). 사유 값은 제외 갈래일 때만 본다(qa P3-5)
  }
  function openPrepFromBulk(d) {   // 막힌 기관이 하나면 그 건, 둘 이상이면 제안 준비 목록만 연다. 열람 권한이 없으면(can_view 거짓) 이유를 상태 줄로
    if (d.busy || d.gone) return;
    const all = d.blocked || [], bl = all.filter(function (b) { return !tc.prepNoView(b.prep); }), one = bl.length === 1 ? bl[0] : null;   // 볼 수 있는 건만 센다
    const fb = one ? '이 기관의 제안 준비 화면을 열지 못했습니다. 메뉴의 [영업추진 준비 › 제안 준비 › 대시보드]에서 여세요.' : '제안 준비 화면을 열지 못했습니다. 메뉴의 [영업추진 준비 › 제안 준비 › 대시보드]에서 여세요.';
    const can = bl.length > 0 && !!root.prep && !!root.app && !!root.app.openNavItem && !!root.prep.SOON_ID;   // dash.goPrep이 false를 돌려주는 조건(열기 전에 확인해 창을 닫지 않는다, qa 11-27 P3-2)
    if (!can) {   // 창은 그대로 두고 이유를 창 안 상태 줄에(포커스는 지금 자리 유지)
      const first = all[0], te = chq(d, 'tc-bd-err');
      if (te) te.textContent = tc.prepNoView(first && first.prep) ? prepFailMsg(first.id, fb) : fb;
      return;
    }
    d.done = true;
    root.dlg.close(d.overlay, { restore: false });   // 저장 전 구분 대기는 지우지 않는다(chClosed가 미리 채운 항목만 버린다)
    if (!dash.goPrep(one ? one.prep : null)) say(fb, true);
    else if (d.pm && dash.isDetailOpen && dash.isDetailOpen() && dash.closeDetail) dash.closeDetail(false);   // 기관 상세 팝업에서 열었으면 팝업도 닫는다
  }
  function bulkRepaint(d, msg) {   // 409 뒤 최신 상태로 목록을 다시 그린다(고른 사유는 그대로). 보낼 줄이 없어지면 창을 닫고 이유(msg가 있으면 그 문장)를 알린다
    if (d.gone || chd !== d) return;
    const s = bulkNow(d.bulk), m = bulkModel(d.bulk, s);
    if (!s.on) { d.done = true; root.dlg.close(d.overlay, { restore: false }); say(msg || s.why, true); return; }
    d.blocked = blockedOf(s);   // 새로 막힌 줄(제안 준비 자료를 다시 읽은 뒤)의 [제안 준비 화면으로 →]도 켠다
    if (m.pgo && !chq(d, 'tc-bd-prep')) {
      const cb = chq(d, 'tc-bd-cancel'), nb = document.createElement('button');
      nb.type = 'button'; nb.id = 'tc-bd-prep'; nb.textContent = tc.PREP_GO;
      if (cb && cb.parentNode) cb.parentNode.insertBefore(nb, cb);
    }
    const ol = chq(d, 'tc-bd-items'), q = chq(d, 'tc-bd-q'), t = chq(d, 'tc-bd-t');
    if (ol) ol.innerHTML = tc.bulkItemsHtml(m.rows);
    const tcb = chq(d, 'tc-bd-tgt-cancel'), twb = chq(d, 'tc-bd-tgt-towatch');   // 다시 읽은 뒤 대상 이름·화면 밖·대기 줄도 최신으로
    if (tcb) tcb.innerHTML = tc.tgtHtml(m.ctgt, 'cancel');
    if (twb) twb.innerHTML = tc.tgtHtml(m.wtgt, 'towatch');
    if (q) q.textContent = tc.bulkQuestion(m);
    if (t) t.textContent = tc.bulkTitle(m);
  }
  function bulkChoice(d) {   // 이 상자가 보낼 동작: 'edit' | 'delete'(CANCEL) | 'towatch'(TO_WATCH). 제외 창은 라디오가 정한다
    if (d.bulk === 'towatchn') return 'towatch';
    if (d.bulk !== 'delete') return 'edit';
    const c = d.overlay.querySelector('input[name="tc-bd-do"]:checked');
    return c && c.value === 'towatch' ? 'towatch' : 'delete';
  }
  function bulkChoose(d, v) {   // 제외 창 라디오: 빼는 사유는 '제외'일 때만, 보내기 글자·진행 글자는 갈래를 따른다
    if (d.busy || d.gone) return;
    const appr = goalMode() === 'APPROVAL', cancel = v !== 'towatch', box = chq(d, 'tc-bd-rsbox'), go = chq(d, 'tc-bd-go'), tc1 = chq(d, 'tc-bd-tgt-cancel'), tw1 = chq(d, 'tc-bd-tgt-towatch');
    if (box) box.hidden = !cancel;
    if (tc1) tc1.hidden = !cancel;   // 대상 이름·대기 버림 줄도 갈래를 따른다
    if (tw1) tw1.hidden = cancel;
    if (!cancel) { const rs = chq(d, 'tc-bd-rs'), et = chq(d, 'tc-bd-etc'); if (rs) root.dlg.clearInvalid(rs); if (et) root.dlg.clearInvalid(et); }   // 숨기는 사유 칸에 남은 경고를 지운다(qa P3-5)
    d.goText = appr ? tc.GO_TEXT.APPROVAL : (cancel ? '제외' : '옮기기');
    d.busyText = appr ? '올리는 중…' : (cancel ? '제외하는 중…' : '옮기는 중…');
    if (go) { go.textContent = d.goText; go.className = !appr && cancel ? 'dlg-danger' : 'dlg-go'; }
    bulkErr(d, '');
  }
  function submitBulk(d) {
    if (chd !== d || d.busy || d.gone) return;
    const op = bulkChoice(d), del = op === 'delete', tw = op === 'towatch', s = bulkNow(d.bulk), ts = tw && d.bulk === 'delete' ? s.watch : s, mode = del || tw ? goalMode() : 'DIRECT';
    bulkErr(d, '');
    if (!ts.on) { bulkErr(d, ts.why); return; }
    const send = ts.send, rs = chq(d, 'tc-bd-rs'), et = chq(d, 'tc-bd-etc');
    let items, reason = '';
    if (del) {
      const cd = rs ? rs.value : '', etc = et ? et.value : '';
      if (rs) root.dlg.clearInvalid(rs);
      if (et) root.dlg.clearInvalid(et);
      if (!cd) { root.dlg.invalid(rs, '제외 사유를 고르세요.', { focus: true }); return; }   // 누르기 전에는 막지 않고 누르면 칸 아래에(DESIGN)
      items = send.map(function (e, i) { const it = tc.newItem(i + 1, e); tc.setOp(it, 'CANCEL'); it.cancelCd = cd; it.cancelEtc = etc; return it; });
      reason = tc.deleteReason(cancelReasons(), cd, etc);
    } else if (tw) {   // 관심 기관으로: 서버 TO_WATCH(기관 상세 팝업 [관심 기관으로…]와 같은 본문). 결재 사유는 고정 문구
      items = send.map(function (e, i) { const it = tc.newItem(i + 1, e); tc.setOp(it, 'TO_WATCH'); return it; });
      reason = tc.TOWATCH_REASON;
    } else {
      items = send.map(function (e, i) { const it = tc.newItem(i + 1, e); tc.setOp(it, 'EDIT', { tag: tc.draftOf(gs.draft, e).tagCd, aim: tc.draftAim(gs.draft, e) }); return it; });   // 구분·금고 방식은 대기 값, 나머지는 지금 값(바뀐 칸만 본문에 실린다)
    }
    const v = tc.validate(items, { mode: mode, reason: reason }), f = v.items[0];
    if (!v.ok) {
      if (del && f && f.f === 'cancelEtc' && et) root.dlg.invalid(et, f.msg, { focus: true });
      else bulkErr(d, v.top || (f && f.msg) || v.reason);
      return;
    }
    d.busy = true; bulkPaint(d);
    kbb.submitChanges(tc.buildBody(items, { mode: mode, reason: reason }), del || tw ? undefined : tc.BTN.values).then(function (x) {
      d.busy = false;
      if (!host) return;
      if (!d.gone) bulkPaint(d);
      if (x && (x.status === 200 || x.status === 201) && x.body) { finishBulk(d, x.body, send, op); return; }
      const e = tc.bulkError(x, items, op, PREP_CTX), msg = e.msg;
      if (e.prep) {   // 제안 준비 중이라 서버가 막음(qa 11-27 P2-1): 이름 넣은 문장을 먼저 보이고, 제안 준비 자료를 다시 읽어 막힌 줄을 회색 갈래로 바꾼다(문장도 최신 can_view로 다시)
        if (d.gone) say(msg, true); else bulkErr(d, msg);
        loadProgress().then(function () {
          if (!host) return;
          const m2 = tc.bulkError(x, items, op, PREP_CTX).msg;
          if (d.gone) return;
          bulkRepaint(d, m2);
          if (!d.gone) bulkErr(d, m2);
        });
        return;
      }
      if (e.refresh) loadGoals().then(function () { bulkRepaint(d); });   // STALE·CHANGE_PENDING·ALREADY_CANCELLED(tc.bulkError): 다시 읽고 이전→이후를 최신으로 보여 준다(이 상자엔 줄마다 빼는 단추가 없어, 이미 빠진 줄은 다시 읽어 빠지게 한다, qa P2-3)
      if (d.gone) say(msg, true); else bulkErr(d, msg);
    });
  }
  function finishBulk(d, body, sent, op) {   // op = 'edit' | 'delete' | 'towatch'
    const res = tc.resultOf(body, sent.length, op, op === 'edit' ? tc.draftWhatOf(gs.draft, sent) : ''), ids = sent.map(function (e) { return e.id; });
    d.done = true;
    sent.forEach(function (e) { tc.unpickRow(gs.sel, e.id, e.targetNo); });   // 성공한 줄만 선택에서 뺀다. 보내지 않은 줄(대기 없음·관심)은 그대로 고른 채
    gs.selMsg = ''; gs.selNote = '';
    dropDraftChips();   // 보낸 줄의 대기가 같이 사라진다(저장됐거나, 삭제 상자가 미리 '버림'으로 알린 것)
    if (!d.gone) root.dlg.close(d.overlay, { restore: false });
    syncPickDom(); paintSel();
    say(res.text, false, res.mode === 'APPROVAL' ? 'inbox' : '');
    if (res.mode === 'DIRECT' && op === 'edit') gs.justIds = ids;
    if (res.mode === 'DIRECT' && op === 'towatch' && !noWatchNow()) gs.just = { tab: 'watch' };   // 바로 옮겼으면 관심 탭 이름을 한 번 강조(단건 옮기기와 같게)
    loadGoals();
    const t = $('hb-pickall') || $('hb-goals'); if (t && t.focus) t.focus();
  }

  // ── 기관 상세 팝업 머리 [관심 기관으로…](NEXT 114, 줄 끝 [관심 기관으로…]는 사용자 11-26에 없어졌다): 목표→내 관심. 판정은 tc.toWatchState, 마크업은 tc.toWatchHeadHtml, 확인 상자는 tc.bulkDialogHtml kind:'towatch'(기관 하나).
  // 현황판 상태(줄·결재 중·모드·관심 기능)는 팝업(dashboard.js)이 모른다 — 팝업은 openDetail opts.headExtra의 html·onClick만 부른다.
  function towatchRow(id) { return tc.towatchPick(gs.goalAll, id); }   // 표시 줄(gs.rows)이 아니라 거르기·탭 전의 목표 자료 전체에서(진입 경로가 달라도 같은 답, qa P2-2)
  function towatchState(m) {
    return tc.toWatchState(towatchRow(String(m && m.rec && m.rec.institutionId || '')), { mode: canEditNow() ? goalMode() : null, readOnly: !!(m && m.readOnly), noWatch: noWatchNow(), year: U.todayDate().getFullYear() });
  }
  function headExtra() {
    return {
      html: function (m, o) { return tc.toWatchHeadHtml(towatchState(m), { mode: goalMode(), role: roleNow(), disabled: !!(o && o.confirm) }); },
      onClick: function (btn, m) { if (btn.id === 'dm-towatch' && host) openToWatch(towatchRow(String(m.rec.institutionId || '')), btn, m); }
    };
  }
  function toWatchFieldErr(d, msg) {   // 결재 사유 칸 아래 경고(칸은 aria-describedby로 #tc-re에 이미 이어져 있다)
    const t = chq(d, 'tc-reason'), p = chq(d, 'tc-re');
    if (p) p.textContent = msg || '';
    if (t) { if (msg) t.setAttribute('aria-invalid', 'true'); else t.removeAttribute('aria-invalid'); if (msg && t.focus) t.focus(); }
  }
  function toWatchSay(d, msg, isErr, act) {   // 팝업에서 연 상자의 결과는 팝업 알림 줄로, 팝업이 이미 닫혔으면 현황판 상태 줄로
    if (d.pm && dash.isDetailOpen && dash.isDetailOpen() && dash.detailFlash) dash.detailFlash(msg, !!isErr);
    else say(msg, !!isErr, act);
  }
  function openToWatchBlocked(r, pb, opener, pm, mode) {   // 기관 상세 팝업 [관심 기관으로…]인데 제안 준비 중: 이유만 보이는 창(보내기 꺼짐)
    closeMenu(false);
    const w = document.createElement('div');
    w.innerHTML = tc.bulkDialogHtml({ kind: 'towatch', mode: mode, role: roleNow(), name: r.name, regionName: r.regionName, n: 0, total: 1, pall: true, pn: 1, pname: r.name,
      pq: tc.prepOneNote(r.name, pb, 'towatch'), pgo: !tc.prepNoView(pb) });
    const ov = w.firstChild, d = { overlay: ov, bulk: 'towatch', r: r, pm: pm || null, goText: '', busyText: '', busy: false, gone: false, done: false, added: [], blocked: [{ id: r.id, prep: pb }] };
    chd = d;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || d.gone) return;
      if (b.id === 'tc-bd-cancel') root.dlg.requestClose(ov);
      else if (b.id === 'tc-bd-prep') openPrepFromBulk(d);
    });
    document.body.appendChild(ov);
    if (opener && opener.focus && document.body.contains(opener)) opener.focus();
    root.dlg.open(ov, { focus: chq(d, 'tc-bd-cancel'), isDirty: function () { return false; }, onClose: function () { chClosed(d); },
      restoreFallback: function () { return (pm && document.getElementById('dm-name')) || dlgFallback(); } });
  }
  function openToWatch(r, opener, pm) {   // pm = 기관 상세 팝업 상태(팝업에서 열었을 때만)
    if (chd || trm || pnd || mmd || dlg || !root.dlg || !r) return;
    const mode = canEditNow() ? goalMode() : null, y0 = U.todayDate().getFullYear();
    const s = tc.toWatchState(r, { mode: mode, readOnly: !!(pm && pm.readOnly), noWatch: noWatchNow(), year: y0 });
    if (!s.show || s.pend) return;
    const pb = prepBlockOf({ id: r.id });   // 제안 준비 중인 기관은 미리 막고 이유와 [제안 준비 화면으로 →]를 보인다(띠와 같은 기준, qa 11-27 P2-3)
    if (pb) { openToWatchBlocked(r, pb, opener, pm, mode); return; }
    closeMenu(false);
    const w = document.createElement('div');
    w.innerHTML = tc.bulkDialogHtml({ kind: 'towatch', mode: mode, role: roleNow(), name: r.name, regionName: r.regionName, tagName: r.tagName || r.tagCd, thisYear: Number(r.targetYear) === y0 });
    const ov = w.firstChild, d = { overlay: ov, bulk: 'towatch', r: r, pm: pm || null, goText: '', busyText: mode === 'APPROVAL' ? '올리는 중…' : '옮기는 중…', busy: false, gone: false, done: false, added: [] };
    chd = d;
    d.goText = chq(d, 'tc-bd-go').textContent;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || d.gone) return;
      if (b.id === 'tc-bd-cancel') root.dlg.requestClose(ov);
      else if (b.id === 'tc-bd-go') submitToWatch(d);
    });
    ov.addEventListener('input', function (ev) {   // 사유 글자 수·경고 지우기
      if (!ev.target || ev.target.id !== 'tc-reason') return;
      const c = chq(d, 'tc-rc'); if (c) c.textContent = ev.target.value.length + '/' + tc.REASON_MAX;
      toWatchFieldErr(d, '');
    });
    document.body.appendChild(ov);
    if (opener && opener.focus && document.body.contains(opener)) opener.focus();   // 닫으면(취소·Esc·바깥) 이 단추로 돌아온다
    root.dlg.open(ov, { focus: chq(d, 'tc-bd-cancel'), isDirty: function () { const t = chq(d, 'tc-reason'); return !!t && !!t.value.trim(); }, onClose: function () { chClosed(d); },
      restoreFallback: function () { return (pm && document.getElementById('dm-name')) || dlgFallback(); } });
  }
  function submitToWatch(d) {
    if (chd !== d || d.busy || d.gone) return;
    const r = towatchRow(d.r.id), mode = canEditNow() ? goalMode() : null;   // 지금 상태로 다시 확인(그사이 결재 중이 됐을 수 있다)
    bulkErr(d, ''); toWatchFieldErr(d, '');
    if (!r || r.pend || !mode) {   // 다시 눌러도 같은 오류만 나오므로 다시 읽은 뒤 상자를 닫고 팝업(또는 상태 줄)에서 알린다(design P3-3)
      d.busy = true; bulkPaint(d);
      loadGoals().then(function () {
        d.busy = false;
        if (!host) return;
        d.done = true; if (!d.gone) root.dlg.close(d.overlay, { restore: false });
        toWatchSay(d, tc.TOWATCH_GONE, true);
        if (d.pm && dash.isDetailOpen && dash.isDetailOpen() && dash.repaintDetail) dash.repaintDetail();
      });
      return;
    }
    const ta = chq(d, 'tc-reason'), reason = ta ? ta.value : '';
    const it = tc.newItem(1, tc.entryOfRow(r)); tc.setOp(it, 'TO_WATCH');
    const v = tc.validate([it], { mode: mode, reason: reason });
    if (!v.ok) { if (v.reason) toWatchFieldErr(d, v.reason); else bulkErr(d, v.top || (v.items[0] && v.items[0].msg)); return; }
    d.busy = true; bulkPaint(d);
    kbb.submitChanges(tc.buildBody([it], { mode: mode, reason: reason })).then(function (x) {   // 감사 버튼 이름은 기본(submit_target_change)
      d.busy = false;
      if (!host) return;
      if (!d.gone) bulkPaint(d);
      if (x && (x.status === 200 || x.status === 201) && x.body) { finishToWatch(d, x.body, r); return; }
      const e = tc.toWatchError(x, [it], PREP_CTX);
      if (e.prep) {   // 제안 준비 중이라 서버가 막음(qa 11-27 P2-1): 제안 준비 자료를 다시 읽은 뒤 상자를 닫고 팝업(또는 상태 줄)에서 이름 넣은 문장으로 알린다
        loadProgress().then(function () {
          if (!host) return;
          const m2 = tc.toWatchError(x, [it], PREP_CTX).msg;
          d.done = true; if (!d.gone) root.dlg.close(d.overlay, { restore: false });
          toWatchSay(d, m2, true);
          if (d.pm && dash.isDetailOpen && dash.isDetailOpen() && dash.repaintDetail) dash.repaintDetail();
        });
        return;
      }
      if (e.refresh) {   // STALE·CHANGE_PENDING: 다시 읽은 뒤 상자를 닫고 팝업(또는 상태 줄)에서 알린다 — 이미 결재 중이 됐을 수 있다
        loadGoals().then(function () {
          if (!host) return;
          d.done = true; if (!d.gone) root.dlg.close(d.overlay, { restore: false });
          toWatchSay(d, e.msg, true);
          if (d.pm && dash.isDetailOpen && dash.isDetailOpen() && dash.repaintDetail) dash.repaintDetail();
        });
        return;
      }
      if (d.gone) toWatchSay(d, e.msg, true);
      else if (e.field && chq(d, 'tc-reason')) toWatchFieldErr(d, e.msg);   // 바로 반영 모드엔 사유 칸이 없다 — 상자 .dlg-err에(qa P3-5)
      else bulkErr(d, e.msg);
    });
  }
  function finishToWatch(d, body, r) {
    const res = tc.resultOf(body, 1, 'towatch'), approval = res.mode === 'APPROVAL';   // 이 상자는 기관 상세 팝업 머리에서만 열린다(줄 끝 [관심 기관으로…]는 없어졌다, 사용자 11-26)
    d.done = true;
    if (!d.gone) root.dlg.close(d.overlay, { restore: false });
    toWatchSay(d, approval ? res.text : kbb.flashMoved(r.name, 'WATCH'), false, approval ? 'inbox' : '');
    {   // 다시 읽는 동안 포커스가 body로 떨어지지 않게(qa P3-4): 팝업이 남아 있으면 기관 이름, 아니면 표 제목. 다시 그린 뒤 자리는 gs.focusNext 등이 다시 정한다
      const pn = d.pm && dash.isDetailOpen && dash.isDetailOpen() ? document.getElementById('dm-name') : null, ft = pn || $('hb-goals');
      if (ft && ft.focus) ft.focus();
    }
    loadGoals().then(function () {
      if (!host || !d.pm || !dash.isDetailOpen || !dash.isDetailOpen()) return;
      if (dash.repaintDetail) dash.repaintDetail();   // 단추 → 결재 중 칩(바로 옮겼으면 목표 줄이 없어 머리 단추가 사라진다)
      const n = document.getElementById('dm-name'); if (n && n.focus) n.focus();
    });
  }

  // ── 결재 진행 중 창(보는 창) — 현황판은 내가 요청자인지 모른다(사번 없음): 취소·반려는 결재함으로 보낸다
  function openPending(r, opener) {
    if (pnd || chd || trm || mmd || dlg || !root.dlg || !r || !r.pend) return;
    closeMenu(false);
    const w = document.createElement('div');
    w.innerHTML = tc.pendingDialogHtml(r, { canTerm: r.kind !== 'WATCH' && !!r.judgeFrom });
    const ov = w.firstChild, d = { overlay: ov, gone: false };
    pnd = d;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || d.gone) return;
      if (b.id === 'pd-close') root.dlg.requestClose(ov);
      else if (b.id === 'pd-inbox') { root.dlg.close(ov, { restore: false }); seeInbox(''); }
      else if (b.id === 'pd-term') { root.dlg.close(ov, { restore: false }); openTerm(r, opener); }   // 서버는 잠긴 기관의 개시일 저장도 막지 않는다
    });
    document.body.appendChild(ov);
    root.dlg.open(ov, { onClose: function () { d.gone = true; if (ov.parentNode) ov.parentNode.removeChild(ov); if (pnd === d) pnd = null; }, restoreFallback: dlgFallback });
  }
  // ── RFP 협약 개시일 창(쓰는 창, 결재 없음)
  function ttq(d, id) { return d.overlay.querySelector('#' + id); }
  function ttText(d, id, msg) { const e = ttq(d, id); if (e) e.textContent = msg || ''; }
  function ttPaint(d) {
    const go = ttq(d, 'tt-go');
    if (go) { root.dlg.setDisabled(go, d.busy); go.textContent = d.busy ? '저장 중…' : '저장'; }
  }
  function refillTerm(d) {   // 409 STALE: 최신 값을 다시 읽어 칸을 채운다
    if (d.gone || trm !== d) return;
    const r2 = (gs.rows || []).filter(function (x) { return x.id === d.r.id && x.targetNo === d.r.targetNo && !x.out; })[0];
    if (!r2) return;
    d.r = r2; d.base = r2.termRevNo; d.init = r2.termStart || '';
    const inp = ttq(d, 'tt-d'); if (inp) inp.value = d.init;
    const now = ttq(d, 'tt-now'); if (now) now.innerHTML = tc.termNowHtml(r2);
  }
  function openTerm(r, opener) {
    if (trm || chd || pnd || mmd || dlg || !root.dlg || !canEditNow() || !r || r.kind === 'WATCH' || !r.judgeFrom) return;
    closeMenu(false);
    const w = document.createElement('div');
    w.innerHTML = tc.termDialogHtml(r);
    const ov = w.firstChild, d = { overlay: ov, r: r, base: r.termRevNo, init: r.termStart || '', busy: false, gone: false };
    trm = d;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || d.gone) return;
      if (b.id === 'tt-cancel') root.dlg.requestClose(ov);
      else if (b.id === 'tt-go') submitTerm(d);
    });
    document.body.appendChild(ov);
    if (opener && opener.focus && document.body.contains(opener)) opener.focus();
    root.dlg.open(ov, {
      isDirty: function () { const i = ttq(d, 'tt-d'); return !!i && i.value !== d.init; },
      onClose: function () { d.gone = true; if (ov.parentNode) ov.parentNode.removeChild(ov); if (trm === d) trm = null; }, restoreFallback: dlgFallback });
  }
  function submitTerm(d) {
    if (trm !== d || d.busy || d.gone) return;
    const inp = ttq(d, 'tt-d'), v = inp ? String(inp.value || '').trim() : '';
    if (inp && root.dlg.dateState(inp) === 'bad') {   // 연·월·일 일부만 적으면 value 가 비어 '기록 지우기'로 저장된다 — 보내지 않고 칸 오류로(빈 칸 저장=지우기는 그대로)
      ttText(d, 'tt-err', ''); ttText(d, 'tt-info', ''); ttText(d, 'tt-e', root.dlg.dateBadMsg('협약 개시일'));
      inp.setAttribute('aria-invalid', 'true'); inp.focus(); root.dlg.shake(inp);
      return;
    }
    d.busy = true; ttPaint(d);
    ttText(d, 'tt-err', ''); ttText(d, 'tt-info', ''); ttText(d, 'tt-e', '');
    if (inp) inp.removeAttribute('aria-invalid');
    kbb.saveTerm(d.r.id, { target_year: d.r.targetYear, term_start: v, base_rev_no: d.base }).then(function (x) {
      d.busy = false;
      if (!host) return;
      if (!d.gone) ttPaint(d);
      const o = tc.termOutcome(x);
      if (o.kind === 'saved') {
        if (!d.gone) root.dlg.close(d.overlay, { restore: false });
        say(tc.termFlash(d.r.name, d.r.targetYear, v, gs.data && gs.data.carry_default_start), false);
        gs.focusNext = { inst: d.r.id }; gs.just = { inst: d.r.id };
        loadGoals();
        return;
      }
      if (d.gone) { say(o.msg, true); return; }
      if (o.kind === 'nochange') { ttText(d, 'tt-info', o.msg); if (inp && inp.focus) inp.focus(); return; }
      if (o.kind === 'field') { ttText(d, 'tt-e', o.msg); if (inp) { inp.setAttribute('aria-invalid', 'true'); if (inp.focus) { inp.focus(); root.dlg.shake(inp); } } return; }
      ttText(d, 'tt-err', o.msg);
      if (o.kind === 'stale') loadGoals().then(function () { refillTerm(d); });
      if (inp && inp.focus) inp.focus();
    });
  }
  function closeChangeDlgs() {   // 계정이 바뀌거나 화면을 떠날 때(확인 없이)
    [chd, trm, pnd, mmd].forEach(function (d) { if (d && !d.gone && d.overlay && root.dlg) { d.done = true; root.dlg.close(d.overlay, { restore: false }); } });
    chd = trm = pnd = mmd = null;
  }
  // ── 알림 옆 단추(결재함에서 보기·넘어온 기관만 보기)와 자동 이월
  function seeInbox(tab) {   // 결재함 탭(위쪽 #tab-btn-approvals)을 누른다. 못 열면 안내
    const btn = typeof document !== 'undefined' ? document.getElementById('tab-btn-approvals') : null;
    const hidden = !btn || btn.hidden || (typeof getComputedStyle === 'function' && getComputedStyle(btn).display === 'none');
    if (hidden) { say('결재함을 열 수 없습니다. 위쪽 [결재함] 단추에서 여세요.', true); return; }
    if (tab && root.approvals && root.approvals.openTab) root.approvals.openTab(tab);
    btn.click();
  }
  function seeCarried() {   // 상태 거르기 '자동 이월'을 켠다(넘어온 줄이 관심에 있으면 관심 탭, 없으면 목표 탭 — 자동 이월은 이제 다른 은행 약정 → 관심 이월만 있다, 서버 e01af679)
    const a = $('hb-flash-act'); if (a) a.innerHTML = '';
    const d = gs.data || {}, watchHas = (d.watch_items || []).some(function (x) { return x && x.carried === true; });
    cancelQ();
    gs.tab = watchHas ? 'watch' : 'goal';
    gs.f = { q: '', tag: '', status: 'carried', kind: '', stage: -1 };
    clearQInput();
    renderGoals();
    const s = $('hb-f-status'); if (s && s.focus) s.focus();
  }
  // 자동 이월: GET의 carry_due가 0보다 크면 한 번만(이 화면에서만 — 기관 목록·대시보드는 부르지 않는다). more면 한 번 더, 두 번의 숫자를 합쳐 한 번만 알린다.
  // 실패·409 CARRY_DISABLED는 아무것도 띄우지 않는다(다음에 들어올 때 다시, 5-5).
  function carryRun(acc, tok) {
    return kbb.carryTargets().then(function (x) {
      if (tok !== gs.carryTok || !host) return null;
      if (!x || x.status !== 200 || !x.body) return acc;
      const sum = tc.carryMerge(acc, x.body);
      return x.body.more === true && !acc ? carryRun(sum, tok) : sum;
    });
  }
  function maybeCarry() {
    const d = gs.data;
    if (gs.carryTried || !d || gs.st !== 'ok' || !(Number(d.carry_due) > 0) || !canEditNow()) return;
    gs.carryTried = true;
    const tok = gs.carryTok;
    carryRun(null, tok).then(function (sum) {
      if (tok !== gs.carryTok || !host || !sum) return;
      const n = tc.carryText(sum);
      if (n.text) say(n.text, false, n.hasCarried ? 'carried' : '');
      if (n.changed) loadGoals();
    });
  }
  function applyJustMany() {   // 일괄 반영한 줄들을 잠깐 강조(.hb-just) — 한 줄 강조(applyJust)와 같은 클래스
    const ids = gs.justIds;
    if (!ids || !ids.length || gs.st === 'loading') return;
    gs.justIds = null;
    const sc = $('hb-goals'), bs = sc ? sc.querySelectorAll('button.hb-nm') : [];
    Array.prototype.forEach.call(bs, function (b) {
      if (ids.indexOf(b.getAttribute('data-inst')) < 0) return;
      const tr = b.closest ? b.closest('tr') : null;
      if (tr && tr.classList) { tr.classList.add('hb-just'); setTimeout(function () { tr.classList.remove('hb-just'); }, 4000); }
    });
  }
  // ── 표 도구 줄·정렬·단계 거르기 ─────────────────────────────────────────
  function setTab(tab, focusTab) {
    if (tab !== 'goal' && tab !== 'watch') return;
    if (gs.tab !== tab) { gs.tab = tab; gs.f.status = ''; gs.f.kind = ''; gs.f.stage = -1; }   // 탭을 바꾸면 검색어·구분은 유지, 상태·종류(옵션이 다르다)는 처음으로
    renderGoals();
    if (focusTab) { const b = $('hb-tab-' + tab); if (b && b.focus) b.focus(); }
  }
  function sortBtn(key) {
    const s = gs.sort[gs.tab];
    gs.sort[gs.tab] = s.key === key ? { key: key, dir: s.dir === 'asc' ? 'desc' : 'asc' } : { key: key, dir: 'asc' };
    renderGoals();
    const th = $('hb-ts') && $('hb-ts').querySelector('button.hb-sort[data-sort="' + key + '"]'); if (th && th.focus) th.focus();
  }
  // 단계 버튼: 목표 탭으로 옮기고 그 단계만 남긴다(버튼의 수 = 표에 남는 줄 수 — 그래서 다른 거르기는 풀고 시작한다). 같은 버튼을 다시 눌러도 그 칸이 유지된다(끄기 토글 없음, 사용자 12-13) — 거르기 해제는 [단계: … ×](hb-sclr)·[거르기 풀기]로만.
  function stageBtn(i) {
    cancelQ();
    // 누른 순간에는 버튼의 수 = 표의 줄 수가 되도록 다른 거르기를 푼다. 그 뒤 검색·구분을 더하면 표는 그 교집합이 되고 건수(#hb-cnt)가 그 결과를 말한다(qa 11-17 P3-6, 의도된 동작).
    gs.tab = 'goal'; gs.f = { q: '', tag: '', status: '', kind: '', stage: i };
    renderGoals();
    const b = host && host.querySelector('.hb-stgs button[data-stage="' + i + '"]'); if (b && b.focus) b.focus();
  }
  // 검색칸의 글자도 비운다 — gs.f.q만 비우면 칸에는 옛 글자가 남아 거르기가 풀린 것처럼 보이지 않는다(qa 11-17 N-1)
  function clearQInput() { const q = $('hb-q'); if (q) q.value = ''; }
  // [거르기 풀기]는 지우고 나면 숨는다 — 포커스가 body로 떨어지지 않게 검색칸으로(qa 11-17 N-2)
  function clearFilters() { cancelQ(); gs.f = { q: '', tag: '', status: '', kind: '', stage: -1 }; renderGoals(); clearQInput(); const q = $('hb-q'); if (q && q.focus) q.focus(); }
  // 검색 디바운스. 타이머 콜백은 그 시점의 입력칸 현재 값을 읽는다(옛 값을 되살리지 않게, qa 11-17 P3-5). 한글 조합 중(compositionstart~end)에는 다시 그리지 않고 끝난 뒤 한 번만 그린다.
  let composing = false;
  function cancelQ() { if (qTimer) { clearTimeout(qTimer); qTimer = null; } }
  function schedQ() {
    cancelQ();
    qTimer = setTimeout(function () {
      qTimer = null;
      if (!host || composing) return;
      const t = $('hb-q'); if (!t) return;
      gs.f.q = t.value; renderGoals();
    }, 150);   // 건수는 한 번만 바뀐다
  }
  function onInput(e) {
    const t = e.target;
    if (!t || t.id !== 'hb-q') return;
    if (e.isComposing || composing) return;   // 조합 중에는 미룬다 — compositionend가 다시 부른다
    schedQ();
  }
  function onCompStart(e) { if (e.target && e.target.id === 'hb-q') { composing = true; cancelQ(); } }
  function onCompEnd(e) { if (e.target && e.target.id === 'hb-q') { composing = false; schedQ(); } }
  function onKeydown(e) {
    const t = e.target;
    if (!t) return;
    if (t.id === 'hb-q' && e.key === 'Escape' && t.value) { e.preventDefault(); cancelQ(); t.value = ''; gs.f.q = ''; renderGoals(); return; }
    if (t.getAttribute && t.getAttribute('role') === 'tab' && (e.key === 'ArrowLeft' || e.key === 'ArrowRight')) { e.preventDefault(); setTab(gs.tab === 'goal' ? 'watch' : 'goal', true); }
  }

  function onClick(e) {
    const t = e.target;
    if (!t || !t.closest) return;
    const btn = t.closest('button');
    if (!btn || !host.contains(btn)) return;
    if (btn.classList.contains('hb-pend')) { const pr = rowOfBtn(btn, false); if (pr) openPending(pr, btn); return; }   // 결재 중 칩
    if (btn.classList.contains('hb-tag')) {
      const act = btn.getAttribute('data-act'), inst = btn.getAttribute('data-inst') || '';
      if (act === 'tag' || act === 'aim') { if (menu && menu.btn === btn) closeMenu(true); else openMenu(btn); }
      else if (act === 'add') openAdd({ id: inst, tag: '' });
      else if (act === 'oadd') { closePop(false); openAdd({ id: inst, kind: 'GOAL', opener: $('hb-ours-btn') }); }   // 협약 중인 기관 팝업의 줄: 목표로 채운 추가 창(구분은 비워 둔다, 사용자 11-25)
      else if (act === 'owatch') { closePop(false); openAdd({ id: inst, kind: 'WATCH', opener: $('hb-ours-btn') }); }   // 국민은행 확정 줄: 관심으로 채운 추가 창(결과는 기존 관심 추가 흐름 — 관심 탭·알림)
      else if (act === 'addwatch') openAdd({ id: '', kind: 'WATCH' });
      else if (btn.id === 'hb-see-watch') seeWatch();
      else if (btn.id === 'hb-watch-notice') openNotice('');   // 관심 탭 빈 상태의 [입찰 공고 현황으로] — hb-tag 분기가 먼저 잡아 아래 switch에 닿지 않았다(사용자 12-13)
      else if (btn.id === 'hb-sclr') { gs.f.stage = -1; renderGoals(); }
      else if (btn.id === 'hb-see-carried') seeCarried();
      else if (btn.id === 'hb-see-inbox') seeInbox('mine');
      return;
    }
    if (btn.classList.contains('hb-nm') || btn.classList.contains('hb-row')) { openOurs(btn); return; }
    if (btn.classList.contains('hb-sort')) { sortBtn(btn.getAttribute('data-sort') || ''); return; }
    if (btn.classList.contains('hb-sb') || btn.classList.contains('hb-fin')) { if (btn.getAttribute('aria-disabled') !== 'true') stageBtn(Number(btn.getAttribute('data-stage'))); return; }   // '—' 칸·거를 줄 없는 끝난 건은 눌러도 아무 일 없다
    if (btn.getAttribute('role') === 'tab') { setTab(btn.getAttribute('data-tab')); return; }
    switch (btn.id) {
      case 'hb-add': openAdd(watchTabNow() ? { id: '', kind: 'WATCH', opener: btn } : null); break;   // 관심 탭에서는 [관심 기관 추가](사용자 12-06)
      case 'hb-selclr': clearSelection(); break;
      case 'hb-seledit': bulkClick('edit', btn); break;   // 대기 구분 일괄 저장 확인 상자(사용자 11-25 재요청)
      case 'hb-seltow': bulkClick('towatchn', btn); break;   // 고른 목표 기관을 내 관심으로(결재, 여러 곳) 확인 상자(사용자 11-26)
      case 'hb-seldel': bulkClick('delete', btn); break;   // [목표 기관에서 제외] — 라디오 둘(제외/관심 기관으로 옮기기) 확인 상자
      case 'hb-seltog': togClick(btn); break;   // 관심 탭 띠: 고른 관심 기관을 목표로(옮길 수 있는 곳만, 사용자 12-06)
      case 'hb-selunw': unwClick(btn); break;   // 관심 탭 띠: 고른 관심 기관을 제외(개인 동작, 결재 없음)
      case 'hb-prep': prepClick(btn); break;   // 제안 사전준비(기관 하나를 고른 때만 켜진다)
      case 'hb-ours-btn': openPop(); break;
      case 'hb-ours-close': closePop(true); break;
      case 'hb-watch-add2': openAdd({ id: '', kind: 'WATCH', opener: btn }); break;   // 관심 탭 빈 상태의 [관심 기관 추가](도구 줄의 같은 이름 단추는 위쪽 #hb-add가 맡는다, 사용자 12-06)
      case 'hb-sclr': gs.f.stage = -1; renderGoals(); break;
      case 'hb-fclear': clearFilters(); break;
      case 'hb-gretry': gs.retryFocus = 'hb-gretry'; loadGoals(); break;      // 다시 그린 뒤 포커스를 되돌린다(applyRetryFocus)
      case 'hb-eadd': openAdd({ id: '', opener: btn }); break;   // 목록 빈 상태의 [목표 기관 추가] — #hb-add와 같은 창, 닫으면 이 단추로 포커스 복귀(closeDlg)
      case 'hb-pretry': gs.retryFocus = 'hb-pretry'; loadProgress(); break;   // 제안 진행 자료 오류 안내의 [다시 시도]
      case 'hb-to-notice': case 'hb-watch-notice': openNotice(''); break;
      case 'hb-to-over': openOverdue(); break;
      case 'hb-reload':
        if (root.app && root.app.bootstrapServer) root.app.bootstrapServer().then(function () { refreshData(); loadProgress(); });
        break;
      default: break;
    }
  }

  // 위→아래(design 11-19 4-4): 제목 줄 → 오류(#hb-err) → 요약 띠 → 결과 알림(#hb-note) → 목표 표(#hb-goals). 협약 구획은 팝업. 표·띠 안쪽은 renderGoals가 채운다.
  const WAIT = '<p class="db-state" aria-busy="true">불러오는 중입니다…</p>';
  const SKELETON =
    '<section id="hb-root" aria-label="목표/관심 기관 설정">' +
    '<div class="hb-top"><h2>목표/관심 기관 설정</h2><select id="hb-year" aria-label="목표 연도"></select>' +
    '<span class="ro" id="hb-ro" hidden>' + esc(kbb.GOAL_MSG.roTop) + '</span>' +
    '<span class="meta">기준일 <b id="hb-asof"></b></span><button type="button" id="hb-ours-btn" aria-haspopup="dialog" aria-disabled="true">협약 중인 기관</button>' +
    '<button type="button" id="hb-prep" aria-haspopup="dialog" aria-disabled="true" aria-describedby="hb-prep-why" title="표에서 기관 하나를 고르면 켜집니다." hidden>제안 사전준비</button><span id="hb-prep-why" class="sr-only">표에서 기관 하나를 고르면 켜집니다.</span>' +   // 사용자 11-25 B: 기관 하나를 고를 때만 켜진다(paintSel이 칠한다)
    '<button type="button" id="hb-add" hidden>목표 기관 추가</button></div>' +
    '<div id="hb-err" class="db-state db-banner" role="alert" style="display:none"></div>' +
    '<div class="hb-band" id="hb-band" role="group" aria-label="목표 요약" aria-busy="true"></div>' +
    '<div class="hb-note" id="hb-note" hidden><svg class="hb-note-ck" viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="M2 6.4 4.8 9 10 3" fill="none" stroke="currentColor" stroke-width="1.5"/></svg><div id="hb-flash" class="db-flash" role="status"></div><span id="hb-flash-act"></span></div>' +
    '<div class="hb-tp" id="hb-goals" tabindex="-1" aria-busy="true"><div class="hb-tb" id="hb-tb"></div><div class="hb-ts" id="hb-ts" role="tabpanel"></div>' + tc.selbarHtml() + '<div class="hb-tf" id="hb-tf"></div></div>' +
    '</section>';

  function onChange(e) {
    const t = e.target;
    if (!t) return;
    if (t.id === 'hb-pickall' || (t.getAttribute && t.getAttribute('data-pick') !== null)) { onPick(t); return; }
    if (t.id === 'hb-year') { const y = Number(t.value); if (y) { gs.year = y; gs.optSig = ''; loadGoals(); } return; }
    if (t.id === 'hb-f-tag') { gs.f.tag = t.value; renderGoals(); const e1 = $('hb-f-tag'); if (e1) e1.focus(); }
    else if (t.id === 'hb-f-status') { gs.f.status = t.value; renderGoals(); const e2 = $('hb-f-status'); if (e2) e2.focus(); }
    else if (t.id === 'hb-f-kind') { gs.f.kind = t.value; renderGoals(); const e3 = $('hb-f-kind'); if (e3) e3.focus(); }
  }

  function onBeforeUnload(e) { if (tc.draftCount(gs.draft, gs.sel) > 0) { e.preventDefault(); e.returnValue = ''; } }
  kbb.draftCount = function () { return tc.draftCount(gs.draft, gs.sel); };   // app.js 메뉴 이동 경고가 나중에 부를 입구

  kbb.mount = function (el) {
    if (!el) return;
    if (host === el && host.querySelector && host.querySelector('#hb-root')) {
      // 같은 호스트로 다시 부름(탭 전환·메뉴 이동 뒤 돌아옴) — 저장 전 변경(draft)·고른 줄·탭·거르기를 지키고 자료만 새로 고친다.
      // 같은 호스트 재mount(탭 전환) — 상태를 지킨다. [×] 닫기는 app.js가 kbboard.unmount를 부를 때만 새로 시작한다(지금은 버릴 변경이 있을 때만 부름 — 42에 '닫으면 늘 unmount' 요청함, 11-29).
      refreshData();
      loadProgress();
      loadGoals();
      if (root.noticerec && root.noticerec.ensure) root.noticerec.ensure();
      return;
    }
    if (host) kbb.unmount();
    host = el;
    ac = typeof AbortController === 'function' ? new AbortController() : null;
    const opt = ac ? { signal: ac.signal } : undefined;
    host.innerHTML = SKELETON;
    host.addEventListener('click', onClick, opt);
    host.addEventListener('change', onChange, opt);
    host.addEventListener('input', onInput, opt);
    host.addEventListener('compositionstart', onCompStart, opt);
    host.addEventListener('compositionend', onCompEnd, opt);
    composing = false; gs.cntEl = null;
    gs.sel = tc.newSel(); gs.selMsg = ''; gs.carryTried = false;   // NEXT 105: 마운트마다 새로(자동 이월은 한 번만)
    gs.draft = {};
    host.addEventListener('keydown', onKeydown, opt);
    if (typeof window !== 'undefined' && window.addEventListener) window.addEventListener('beforeunload', onBeforeUnload, opt);   // 저장 전 구분 바뀜이 있으면 브라우저 닫기·새로고침 경고(네이티브, confirm 아님)
    st.err = '';
    gs.st = (!U.serverMode() || !U.hasEmp()) ? 'offline' : 'loading';
    gs.tab = 'goal'; gs.f = { q: '', tag: '', status: '', kind: '', stage: -1 }; gs.tbSig = '';   // 거르기는 화면 상태로만(저장하지 않는다)
    refreshData();   // 서버가 없어도 [협약 중인 기관] 버튼은 내장 자료로 열린다
    loadProgress();
    loadGoals();
    const nrm = root.noticerec;   // 현황판이 기록 변화에 맞춰 다시 그려지게 구독한다
    if (nrm && nrm.onChange) offNr = nrm.onChange(function () { if (host && ALL) { renderOurs(); renderGoals(); } });
    if (nrm && nrm.ensure) nrm.ensure();
  };
  kbb.refresh = function () { if (host && ALL) refreshData(); };       // 기관 편집 저장 뒤 서버 목록이 바뀌면
  kbb.reload = function () { if (host) loadProgress(); };              // 상세 팝업에서 [제안 확정] 뒤
  kbb.onProfileChange = function () {                                  // 계정이 바뀌면 앞 사용자의 준비 중 제안·목표 기관을 버린다
    seq += 1; gs.seq += 1;
    st.preps = st.overview = null; st.prepSt = st.ovSt = 'offline';
    gs.st = 'offline'; gs.data = null; gs.sumSt = 'idle'; gs.sum = {}; gs.direct = {}; gs.rows = []; gs.wrows = []; gs.goalAll = []; gs.focusNext = null; gs.retryFocus = '';
    gs.just = null; gs.seeInst = '';   // 앞 계정의 강조·[관심 탭에서 보기] 대상을 버린다(qa 11-19 P3-2)
    if (dash.clearGoals) dash.clearGoals();
    closeChangeDlgs(); gs.sel = tc.newSel(); gs.selMsg = ''; gs.carryTried = false; gs.carryTok += 1; gs.justIds = null; gs.draft = {};   // 앞 계정의 고른 줄·창·진행 중인 이월을 버린다
    prepDenied403 = false;   // 다른 계정은 제안 진행을 볼 수 있을 수 있다 — 403 기억을 푼다
    closeMenu(false); closeDlg('none'); closePop(false);
    if (host && ALL) { renderAll(); loadProgress(); loadGoals(); if (root.noticerec && root.noticerec.ensure) root.noticerec.ensure(); }   // 공고 현황 기록도 새 계정으로 다시(mount와 같은 방식, qa 11-19 P3-3)
  };
  kbb.unmount = function () {
    seq += 1; gs.seq += 1;
    if (gs.gate) gs.gate.end();
    gs.busy = false; gs.reloading = false;
    closeMenu(false); closeDlg('none'); closePop(false);
    if (qTimer) { clearTimeout(qTimer); qTimer = null; }
    closeChangeDlgs(); gs.sel = tc.newSel(); gs.carryTried = false; gs.carryTok += 1; gs.draft = {};
    if (offNr) { offNr(); offNr = null; }
    if (ac) ac.abort();
    ac = null;
    if (host) host.innerHTML = '';
    host = null; ALL = null; G = null; gs.rows = []; gs.wrows = []; gs.goalAll = []; gs.data = null; gs.st = 'offline'; gs.retryFocus = '';
    gs.just = null; gs.focusNext = null; gs.seeInst = '';   // qa 11-19 P3-2
  };

  if (isNode) module.exports = kbb;
  else root.kbboard = kbb;
})(typeof self !== 'undefined' ? self : this);
