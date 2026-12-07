(function (root) {
  'use strict';
  // 대표·본부장·영업부장 시작화면(NEXT 147, 2026-12-07 사용자 확정 시안3A): 기관별 진행 현황 + 행사표 + 기관 요약 창 + 일정표(달력) + 첫 진입 팝업.
  // 정본 시안: docs/design/2026-12-07_대표시작화면_시안3A.html. 규칙: docs/화면규칙/시작화면.md '대표·본부장·부장 시작화면 탭'.
  // 서버: ExecHomeController — GET /exec-home/cases · GET /exec-home/events?from=&to= (읽기만, 쓰기 요청 없음). 화면 X-Screen-Id exec_home|exec_events · 버튼 X-Button-Id 는
  //   ExecHomeUiIds 허용 목록과 1:1(자기신고, 시험이 서버 소스와 대조). X-Emp-No 는 app.js 의 fetch 덮개가 붙인다.
  // 판정은 서버가 한다 — 범위(대표 전체·본부장 지정 부서·부장 자기 부서)·완료 여부(completed)·다음 일정(next_event). 화면은 정렬·D-n·이번 주 수·달력 칸만 계산한다.
  // 지금 서버가 주는 값만 그린다: 참석 세 칸은 UNSET→'–', 시각·장소는 비면 '미기입'(날짜 없으면 '–'). 참석 코드·시각·장소는 서버 커밋 ② 뒤에 ATTEND_LABEL 한 줄로 켠다.
  // 순수 부분(날짜·정렬·거르기·달력 칸·*Html)은 node 테스트 대상, DOM 부분(mount 이하)은 브라우저 전용.
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const tbl = isNode ? require('./tblempty.js') : root.tblEmpty;
  const esc = logic.esc;
  const eh = {};

  // nav.js 의 EXEC_CASES_ID·EXEC_EVENTS_ID 와 같아야 한다(시험이 대조).
  eh.CASES_ID = 'soon:기관별 진행 현황';
  eh.EVENTS_ID = 'soon:행사표';
  eh.SCREEN = { cases: 'exec_home', events: 'exec_events' };
  eh.BTN = { tab: 'tab_open', refresh: 'refresh', popup: 'auto_popup', summary: 'summary_open', events: 'events_open' };
  eh.kindOf = function (itemId) { return itemId === eh.CASES_ID ? 'cases' : (itemId === eh.EVENTS_ID ? 'events' : null); };   // app.showSoon 이 항목 id 로 화면 종류를 묻는다(지시서 코드에 빠져 있어 보충)
  eh.DENIED_MSG = '이 화면은 대표·본부장·영업부장만 볼 수 있습니다.';
  eh.TRUNC_MSG = '기관이 많아 일부만 보입니다. 보이지 않는 기관이 있을 수 있으니 개발부서에 알려 주세요.';
  eh.TRUNC_EVENTS_MSG = '행사가 많아 일부만 보입니다. 보이지 않는 행사가 있을 수 있으니 개발부서에 알려 주세요.';
  eh.EVENT_CODES = ['FIN_COMMITTEE', 'RATE_PRE', 'BIZ_COMMITTEE', 'BOARD', 'PT', 'CEREMONY'];
  eh.EVENT_LABEL = { FIN_COMMITTEE: '가격결정위원회', RATE_PRE: '금리 승인', BIZ_COMMITTEE: '출연금심의위원회', BOARD: '이사회', PT: '제안발표(PT)', CEREMONY: '협약식' };
  eh.STEP_LABEL = { START: '담당자 지정', NOTICE_CHECK: '입찰공고확인', INST_ANALYSIS: '기관 정보 분석', PROFIT: '수익성분석', FIN_COMMITTEE: '가격결정위원회',
    RATE_PRE: '금리 승인', BIZ_COMMITTEE: '출연금심의위원회', BOARD: '이사회', PROPOSAL: '제안서', PRESENT_DOC: '발표자료', SUBMIT_DOCS: '제출서류',
    SUBMIT_APPR: '제안서 품의', PROPOSAL_SUBMIT: '제안서 제출', PT: '제안발표(PT)', RESULT: '결과발표', PRIORITY_NEGO: '우선협상', AGREE_LEGAL: '협약서',
    CONTRACT_APPR: '협약체결품의', AFTER_CARE: '사후 관리', CEREMONY: '협약식' };
  eh.CASE_LABEL = { CONTRACTED: '입찰 및 협약 완료', DROPPED: '입찰 종료(미선정)' };
  eh.ATTEND_LABEL = Object.freeze({});   // 서버 ② 가 참석·불참 코드를 확정하면 여기에 {코드: '참석'} 을 더한다. 모르는 값은 '–'(지어내지 않는다)

  // ── 순수: 값 도우미 ────────────────────────────────────────────────
  const WD = ['일', '월', '화', '수', '목', '금', '토'];
  const ID_RE = /^[A-Za-z0-9_.:-]{1,64}$/;
  const DIR = { asc: ['ascending', 'asc', '가까운 날짜 순', '오름차순'], desc: ['descending', 'desc', '먼 날짜 순', '내림차순'] };
  const SORT_ICON = {
    asc: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 5L4 2.5 6.5 5"/></svg>',
    desc: '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M1.5 3L4 5.5 6.5 3"/></svg>' };
  const CHK = '<svg class="eh-g" viewBox="0 0 12 12" aria-hidden="true"><path d="M2.5 6.4 5 8.8 9.6 3.4"/></svg>';
  const MISS = '<span class="rs-chip none">미기입</span>';
  const TBD = '<span class="rs-chip none">미정</span>';
  function str(v) { return v == null ? '' : String(v); }
  function E(v) { return esc(str(v)); }
  function num(v) { const n = Number(v); return isFinite(n) ? n : 0; }
  function pad2(n) { return (n < 10 ? '0' : '') + n; }
  function pick(map, key) { return Object.prototype.hasOwnProperty.call(map, key) ? map[key] : ''; }
  function ymd(v) { const s = str(v); return /^\d{4}-\d{2}-\d{2}/.test(s) ? s.slice(0, 10) : ''; }
  function dayNum(s) { const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(str(s)); return m ? Math.round(Date.UTC(+m[1], +m[2] - 1, +m[3]) / 864e5) : NaN; }
  function fromDayNum(n) { const d = new Date(n * 864e5); return d.getUTCFullYear() + '-' + pad2(d.getUTCMonth() + 1) + '-' + pad2(d.getUTCDate()); }

  eh.addDays = function (s, n) { const d = dayNum(s); return isFinite(d) ? fromDayNum(d + n) : ''; };
  eh.diffDays = function (date, today) { return dayNum(date) - dayNum(today); };
  eh.dn = function (n) { return !isFinite(n) ? '' : (n === 0 ? '오늘' : (n > 0 ? 'D-' + n : 'D+' + (-n))); };
  eh.weekday = function (s) { const d = dayNum(s); return isFinite(d) ? WD[new Date(d * 864e5).getUTCDay()] : ''; };
  eh.fullDate = function (s) { return isFinite(dayNum(s)) ? s.slice(5) + ' (' + eh.weekday(s) + ')' : ''; };
  eh.spoken = function (s) { return isFinite(dayNum(s)) ? (+s.slice(5, 7)) + '월 ' + (+s.slice(8, 10)) + '일 ' + eh.weekday(s) + '요일' : ''; };
  eh.sundayOf = function (s) { const d = dayNum(s); return isFinite(d) ? fromDayNum(d - new Date(d * 864e5).getUTCDay()) : ''; };
  eh.todayOf = function (data) { return ymd(data && data.today) || logic.localDateStr(new Date()); };   // 서버 오늘(KST) 우선, 없으면 이 PC 날짜

  // ── 순수: 기관별 진행 ──────────────────────────────────────────────
  eh.isDone = function (r) { return !!(r && r.completed); };
  eh.nextDate = function (r) { return r && r.next_event ? ymd(r.next_event.date) : ''; };
  // 0 = 다음 일정 있음, 1 = 일정 미정, 2 = 완료(정렬 방향과 무관하게 이 순서가 먼저 갈린다)
  eh.rankOf = function (r) { return eh.isDone(r) ? 2 : (eh.nextDate(r) ? 0 : 1); };
  eh.visibleCases = function (rows, excl) { return (rows || []).filter(function (r) { return !(excl && eh.isDone(r)); }); };
  eh.sortCases = function (rows, dir) {
    const sign = dir === 'desc' ? -1 : 1;
    return (rows || []).slice().sort(function (a, b) {
      const ra = eh.rankOf(a), rb = eh.rankOf(b);
      if (ra !== rb) return ra - rb;
      if (ra === 0) { const c = (dayNum(eh.nextDate(a)) - dayNum(eh.nextDate(b))) * sign; if (c) return c; }
      return str(a.institution_name).localeCompare(str(b.institution_name), 'ko');
    });
  };
  eh.stageText = function (r) {
    if (!r) return '';
    return pick(eh.CASE_LABEL, str(r.case_status)) || pick(eh.STEP_LABEL, str(r.step_cd));
  };
  // 미선정(DROPPED)과 해당 단계 0개는 진행률이 없다(null).
  eh.progressModel = function (r) {
    if (!r || r.case_status === 'DROPPED') return null;
    const total = num(r.steps_applicable);
    if (!(total > 0)) return null;
    const pct = typeof r.pct === 'number' && isFinite(r.pct) ? Math.max(0, Math.min(100, Math.round(r.pct))) : Math.round(num(r.steps_done) / total * 100);
    return { pct: pct, done: num(r.steps_done), total: total };
  };
  eh.dueModel = function (r, today) {
    const d = r && r.submit_deadline ? r.submit_deadline : null;
    const date = d ? ymd(d.date) : '';
    if (!date) return null;
    return { date: date, done: !!d.done, basis: str(d.basis), days: eh.diffDays(date, today) };
  };
  eh.namesText = function (arr) { return (Array.isArray(arr) ? arr : []).map(str).filter(Boolean).join(', '); };
  eh.whoText = function (arr) {
    const n = (Array.isArray(arr) ? arr : []).map(str).filter(Boolean);
    return n.length ? (n.length === 1 ? n[0] : n[0] + ' 외 ' + (n.length - 1)) : '';
  };
  eh.scopeText = function (scope) {
    if (!scope) return '';
    if (scope.all) return '전체';
    const n = (Array.isArray(scope.dept_names) ? scope.dept_names : []).map(str).filter(Boolean);
    return n.length ? n.join(', ') : '지정된 부서 없음';
  };

  // ── 순수: 일정표(달력)·행사 ────────────────────────────────────────
  // 달력 항목 = 행사(날짜 있고 취소 아님) + 제출 마감(미선정 건 제외). done = 지난 행사 / 제출을 마친 마감.
  eh.calendarItems = function (cases, events, today) {
    const out = [];
    ((events && events.rows) || []).forEach(function (e) {
      const d = ymd(e.plan_date);
      if (!d || e.event_status === 'CANCELLED') return;
      out.push({ caseId: str(e.bid_case_id), name: str(e.institution_name), label: pick(eh.EVENT_LABEL, str(e.event_cd)) || str(e.event_cd), date: d, due: false, done: d < today });
    });
    ((cases && cases.rows) || []).forEach(function (r) {
      if (r.case_status === 'DROPPED') return;
      const m = eh.dueModel(r, today);
      if (m) out.push({ caseId: str(r.bid_case_id), name: str(r.institution_name), label: '제출 마감', date: m.date, due: true, done: m.done });
    });
    return out;
  };
  // 이번 주 = 오늘이 든 주(일~토) 7일.
  eh.weekCount = function (items, today) {
    const a = eh.sundayOf(today), b = eh.addDays(a, 7);
    return (items || []).filter(function (x) { return x.date >= a && x.date < b; }).length;
  };
  eh.gridWeeks = function (start, n) {
    const out = [];
    for (let w = 0; w < n; w += 1) { const wk = []; for (let i = 0; i < 7; i += 1) wk.push(eh.addDays(start, w * 7 + i)); out.push(wk); }
    return out;
  };
  eh.monthWeeks = function (y, m0) {
    const first = Date.UTC(y, m0, 1) / 864e5;
    const dow = new Date(Date.UTC(y, m0, 1)).getUTCDay();
    const days = new Date(Date.UTC(y, m0 + 1, 0)).getUTCDate();
    const n = Math.ceil((dow + days) / 7);
    const start = fromDayNum(first - dow);
    return { start: start, weeks: eh.gridWeeks(start, n), last: eh.addDays(start, n * 7 - 1) };
  };
  eh.monthRange = function (y, m0) { const m = eh.monthWeeks(y, m0); return { from: m.start, to: m.last }; };
  eh.byDate = function (items) {
    const m = Object.create(null);
    (items || []).forEach(function (x) { (m[x.date] = m[x.date] || []).push(x); });
    return m;
  };
  // 행사를 이미 받은 기간(loaded={from,to})이 필요한 기간(need)을 덮으면 null. 아니면 합친 기간(366일 이내) 또는 필요한 기간만.
  eh.needRange = function (loaded, need) {
    if (loaded && loaded.from && loaded.to) {
      if (loaded.from <= need.from && loaded.to >= need.to) return null;
      const from = loaded.from < need.from ? loaded.from : need.from, to = loaded.to > need.to ? loaded.to : need.to;
      if (eh.diffDays(to, from) <= 366) return { from: from, to: to };
    }
    return { from: need.from, to: need.to };
  };
  eh.popupSpan = function (today) { const from = eh.sundayOf(today); return { from: from, to: eh.addDays(from, 13) }; };
  eh.popupItems = function (cases, events, today) {
    const sp = eh.popupSpan(today);
    return eh.calendarItems(cases, events, today).filter(function (x) { return x.date >= sp.from && x.date <= sp.to; });
  };
  // 행사표 거르기. f = {kind('all'|행사 코드), mine, pastEx}. 종류로 거른 것은 '숨김' 수에 세지 않는다.
  eh.filterEvents = function (rows, f, today) {
    const list = [];
    let pastHid = 0, mineHid = 0;
    (rows || []).forEach(function (e) {
      if (f.kind && f.kind !== 'all' && e.event_cd !== f.kind) return;
      const d = ymd(e.plan_date);
      if (f.pastEx && d && d < today) { pastHid += 1; return; }
      if (f.mine && e.my_attend !== true) { mineHid += 1; return; }
      list.push(e);
    });
    return { list: list, pastHid: pastHid, mineHid: mineHid };
  };
  // 서버가 내 참석(true/false)을 하나라도 주면 '내가 참석하는 행사만 보기'를 쓸 수 있다(지금은 전부 null → 비활성).
  eh.mineAvailable = function (rows) { return (rows || []).some(function (e) { return e.my_attend === true || e.my_attend === false; }); };
  eh.effectiveMine = function (v, rows) {
    if (!eh.mineAvailable(rows)) return false;
    return v.mine === null || v.mine === undefined ? true : !!v.mine;
  };
  // 같은 날 묶음(날짜 순, 방향 적용), 날짜 미정은 방향과 무관하게 맨 아래. 묶음 안은 서버 순서(기관 이름 → 행사 순서)를 그대로.
  eh.groupEvents = function (list, dir) {
    const sign = dir === 'desc' ? -1 : 1;
    const by = Object.create(null), keys = [], undated = [];
    (list || []).forEach(function (e) {
      const d = ymd(e.plan_date);
      if (!d) { undated.push(e); return; }
      if (!by[d]) { by[d] = []; keys.push(d); }
      by[d].push(e);
    });
    keys.sort(function (a, b) { return (dayNum(a) - dayNum(b)) * sign; });
    const out = keys.map(function (k) { return { date: k, items: by[k] }; });
    if (undated.length) out.push({ date: '', items: undated });
    return out;
  };
  // 요약 창 모델. cases·events 는 없을 수 있다(행사표에서 열었는데 기관별 진행을 아직 안 불러온 경우 → 행사만).
  eh.summaryModel = function (caseId, cases, events, today) {
    const row = ((cases && cases.rows) || []).filter(function (r) { return str(r.bid_case_id) === caseId; })[0] || null;
    const evs = ((events && events.rows) || []).filter(function (e) { return str(e.bid_case_id) === caseId; });
    const first = row || evs[0] || null;
    const rows = [];
    evs.forEach(function (e) {
      const d = ymd(e.plan_date), past = !!d && d < today;
      rows.push({ s: d ? dayNum(d) : 9e15, label: (pick(eh.EVENT_LABEL, str(e.event_cd)) || str(e.event_cd)) + (e.event_status === 'CANCELLED' ? ' (취소)' : ''),
        when: d ? eh.fullDate(d) + (str(e.start_time) ? ' ' + str(e.start_time) : ' 시간 미기입') : '미정', place: str(e.place) || '미기입',
        state: !d ? 'none' : (past ? 'done' : 'days'), days: d ? eh.diffDays(d, today) : NaN, done: past });
    });
    if (row && row.case_status !== 'DROPPED') {
      const m = eh.dueModel(row, today);
      if (m) rows.push({ s: dayNum(m.date), label: '제출 마감', when: eh.fullDate(m.date), place: '—', state: m.done ? 'done' : 'days', days: m.days, done: m.done });
    }
    rows.sort(function (a, b) { return a.s - b.s; });
    return { name: first ? str(first.institution_name) : '', who: first ? eh.namesText(first.assignee_names) : '', stage: row ? eh.stageText(row) : '',
      progress: row ? eh.progressModel(row) : null, hasCase: !!row, rows: rows,
      span: events && ymd(events.from) ? { from: ymd(events.from), to: ymd(events.to) } : null, loading: false, failed: false };
  };

  // ── 순수: 마크업 ───────────────────────────────────────────────────
  function nameBtn(id, name) {
    return ID_RE.test(id) ? '<button type="button" class="hb-nm" data-eh-case="' + esc(id) + '" aria-haspopup="dialog">' + E(name) + '</button>' : '<span class="hb-nm">' + E(name) + '</span>';
  }
  function sortTh(label, which, dir) {
    const t = DIR[dir === 'desc' ? 'desc' : 'asc'];
    return '<button type="button" class="hb-sort" data-eh-sort="' + which + '">' + esc(label) + SORT_ICON[t[1]] + '<span class="sr-only">, ' + esc(t[2]) + '</span></button>';
  }
  function progressHtml(m) {
    return m ? '<span class="eh-bar" aria-hidden="true"><i style="width:' + m.pct + '%"></i></span><span class="eh-pct">' + m.pct + '%</span><span class="eh-frac">' + m.done + '/' + m.total + '</span>'
      : '<span class="mut" aria-label="진행률 없음">—</span>';
  }
  function caseRowHtml(r, today) {
    const id = str(r.bid_case_id), done = eh.isDone(r), who = eh.whoText(r.assignee_names);
    const stg = eh.stageText(r);
    const stage = done ? (r.case_status === 'DROPPED' ? '<span aria-hidden="true">—</span> ' : CHK + ' ') + E(stg) : (stg ? E(stg) : '<span aria-label="진행 중인 단계 없음">—</span>');
    let nx;
    if (done) nx = '<span class="mut">없음</span>';
    else if (!eh.nextDate(r)) nx = TBD;
    else {
      const nd = eh.nextDate(r);
      nx = '<b>' + E(pick(eh.EVENT_LABEL, str(r.next_event.event_cd)) || r.next_event.event_cd) + '</b><span class="eh-dt">' + esc(eh.fullDate(nd)) + '</span><span class="eh-dn">' + esc(eh.dn(eh.diffDays(nd, today))) + '</span>';
    }
    const due = eh.dueModel(r, today);
    let dueH;
    if (!due) dueH = TBD;
    else if (due.done) dueH = '<span class="eh-due done">' + CHK + '<span class="eh-dt">' + esc(due.date.slice(5)) + '</span><span class="sr-only"> 마침</span></span>';
    else dueH = '<span class="eh-due"><span class="eh-dt">' + esc(eh.fullDate(due.date)) + '</span><span class="eh-dn">' + esc(eh.dn(due.days)) + '</span></span>';
    if (due && due.basis === 'expiry') dueH += '<span class="eh-who">협약 종료일 기준</span>';
    return '<tr' + (done ? ' class="fin"' : '') + '><th scope="row">' + nameBtn(id, r.institution_name) + (who ? '<span class="eh-who">담당 ' + E(who) + '</span>' : '') + '</th>' +
      '<td>' + stage + '</td><td>' + progressHtml(eh.progressModel(r)) + '</td><td class="eh-nx">' + nx + '</td><td>' + dueH + '</td></tr>';
  }
  // v = {excl, dir}. events 가 null 이면(받는 중·실패) 이번 주 수는 '—'. evState 는 쓰지 않는 자리(호출 형태 고정용).
  eh.casesBodyHtml = function (v, cases, events, today, evState) {
    const all = (cases && cases.rows) || [];
    const kept = eh.visibleCases(all, v.excl);
    const rows = eh.sortCases(kept, v.dir);
    const hid = all.length - eh.visibleCases(all, true).length;
    const week = events ? eh.weekCount(eh.calendarItems(cases, events, today), today) : null;
    const t = DIR[v.dir === 'desc' ? 'desc' : 'asc'];
    const band = '<div class="rs-band eh-band"><div class="hb-k"><span class="l">목표 기관</span><span class="v">' + kept.length + '<span>곳</span></span></div>' +
      '<div class="hb-k"><span class="l">이번 주 일정</span>' + (week == null ? '<span class="v mut">—</span>' : '<span class="v">' + week + '<span>건</span></span>') + '</div></div>';
    const fbar = '<div class="eh-fbar"><label class="eh-ck"><input type="checkbox" id="eh-excl"' + (v.excl ? ' checked' : '') + '> 입찰 및 협약 완료된 건은 제외</label>' +
      '<span class="db-why">(협약까지 마친 건과 미선정 건)</span>' + (v.excl ? '<span class="db-why">완료 ' + hid + '곳 숨김</span>' : '') + '<span class="eh-cnt">기관 ' + rows.length + '곳</span></div>';
    const head = '<thead><tr><th scope="col">기관</th><th scope="col">단계</th><th scope="col">진행</th><th scope="col" aria-sort="' + t[0] + '">' + sortTh('다음 주요 일정', 'cases', v.dir) + '</th><th scope="col">제출 마감</th></tr></thead>';
    const body = rows.length ? rows.map(function (r) { return caseRowHtml(r, today); }).join('') : tbl.rowHtml(5);
    const note = rows.length ? '' : tbl.noteHtml('진행 중인 기관이 아직 없습니다.' + (v.excl && hid > 0 ? ' 끝난 기관은 \'입찰 및 협약 완료된 건은 제외\'를 풀면 보입니다.' : ''));
    return (cases && cases.truncated ? '<p class="pl-warn" role="note">' + esc(eh.TRUNC_MSG) + '</p>' : '') + band +
      '<section class="eh-pane">' + fbar + '<div class="eh-tscroll"><table class="rs-tt eh-tt" aria-label="기관별 단계, 진행률, 다음 주요 일정, 제출 마감">' +
      '<colgroup><col style="width:20%"><col style="width:18%"><col style="width:17%"><col style="width:26%"><col style="width:19%"></colgroup>' + head + '<tbody>' + body + '</tbody></table></div>' +
      '<p class="eh-mxnote db-why">진행 = 마친 단계 ÷ 해당 단계(\'해당 없음\' 제외). 일정이 없는 기관(미정)과 완료된 기관은 정렬 방향과 관계없이 맨 아래입니다.</p></section>' + note;
  };

  function attendHtml(v) {
    const t = pick(eh.ATTEND_LABEL, str(v));
    return t ? '<span class="' + (t === '불참' ? 'eh-abs' : 'eh-yes') + '">' + E(t) + '</span>' : '<span class="eh-no" aria-label="설정 안 함">—</span>';
  }
  function eventRowHtml(e, g, idx, today) {
    const id = str(e.bid_case_id), d = g.date, past = !!d && d < today, cx = e.event_status === 'CANCELLED';
    let dcell = '';
    if (idx === 0) {
      dcell = '<th scope="rowgroup" rowspan="' + g.items.length + '" class="eh-dcell">' + (d
        ? '<span class="eh-d">' + esc(d.slice(5)) + ' <span class="eh-dw">(' + esc(eh.weekday(d)) + ')</span></span><span class="sr-only">' + esc(eh.spoken(d)) + '</span><span class="eh-dsub">' + (past ? '지남' : esc(eh.dn(eh.diffDays(d, today)))) + '</span>'
        : TBD) + '</th>';
    }
    const miss = d ? MISS : '<span aria-label="아직 적을 차례가 아님">—</span>';
    const tm = str(e.start_time) ? '<span class="eh-tm">' + E(e.start_time) + '</span>' : miss;
    const pl = str(e.place) ? '<div class="eh-place" title="' + E(e.place) + '">' + E(e.place) + '</div>' : miss;
    const label = E(pick(eh.EVENT_LABEL, str(e.event_cd)) || e.event_cd) + (cx ? ' <span class="rs-chip none">취소</span>' : '');
    const who = eh.whoText(e.assignee_names);
    return '<tr' + (ID_RE.test(id) ? ' data-eh-row="' + esc(id) + '"' : '') + (cx ? ' class="cx"' : '') + '>' + dcell + '<td>' + tm + '</td><td class="eh-nw">' + label + '</td><td>' + nameBtn(id, e.institution_name) +
      (who ? '<span class="eh-who">담당 ' + E(who) + '</span>' : '') + '</td><td>' + pl + '</td><td>' + attendHtml(e.attend_ceo) + '</td><td>' + attendHtml(e.attend_exec_head) + '</td><td>' + attendHtml(e.attend_dept_head) + '</td></tr>';
  }
  // v = {kind, mine(null=자동), pastEx, evDir}. events = /exec-home/events 응답.
  eh.eventsBodyHtml = function (v, events, today) {
    const rows = (events && events.rows) || [];
    const mineOn = eh.effectiveMine(v, rows), avail = eh.mineAvailable(rows);
    const r = eh.filterEvents(rows, { kind: v.kind, mine: mineOn, pastEx: !!v.pastEx }, today);
    const t = DIR[v.evDir === 'desc' ? 'desc' : 'asc'];
    const seg = [['all', '전체']].concat(eh.EVENT_CODES.map(function (c) { return [c, eh.EVENT_LABEL[c]]; })).map(function (k) {
      return '<button type="button" data-eh-kind="' + esc(k[0]) + '" aria-pressed="' + (k[0] === (v.kind || 'all')) + '">' + esc(k[1]) + '</button>';
    }).join('');
    const filters = '<div class="eh-filters"><div class="eh-frow"><span class="eh-fl">행사 종류</span><div class="eh-seg" role="group" aria-label="행사 종류로 거르기">' + seg + '</div></div>' +
      '<div class="eh-frow"><label class="eh-ck"><input type="checkbox" id="eh-mine"' + (mineOn ? ' checked' : '') + (avail ? '' : ' disabled') + '> 내가 참석하는 행사만 보기</label>' +
      '<span class="db-why">' + (avail ? (mineOn ? '다른 행사 ' + r.mineHid + '건 숨김' : '') : '참석 설정이 아직 없어 쓸 수 없습니다') + '</span>' +
      '<label class="eh-ck"><input type="checkbox" id="eh-pastex"' + (v.pastEx ? ' checked' : '') + '> 지난 행사는 제외</label><span class="db-why">' + (v.pastEx ? '지난 행사 ' + r.pastHid + '건 숨김' : '') + '</span>' +
      '<span class="eh-cnt">행사 ' + r.list.length + '건</span></div></div>';
    const head = '<thead><tr><th scope="col" rowspan="2" aria-sort="' + t[0] + '">' + sortTh('날짜', 'events', v.evDir) + '</th><th scope="col" rowspan="2">시간</th><th scope="col" rowspan="2">행사</th><th scope="col" rowspan="2">기관</th><th scope="col" rowspan="2">장소</th>' +
      '<th scope="colgroup" colspan="3" class="eh-grp">참석</th></tr><tr><th scope="col">대표</th><th scope="col">본부장</th><th scope="col">부장</th></tr></thead>';
    const groups = eh.groupEvents(r.list, v.evDir);
    const body = groups.length ? groups.map(function (g) {
      return '<tbody class="' + (g.date && g.date < today ? 'past' : '') + '">' + g.items.map(function (e, i) { return eventRowHtml(e, g, i, today); }).join('') + '</tbody>';
    }).join('') : '<tbody>' + tbl.rowHtml(8) + '</tbody>';
    const note = groups.length ? '' : tbl.noteHtml('고른 조건에 맞는 행사가 없습니다.', '<button type="button" data-eh-act="clear">거르기 지우기</button>');
    return (events && events.truncated ? '<p class="pl-warn" role="note">' + esc(eh.TRUNC_EVENTS_MSG) + '</p>' : '') +
      '<section class="eh-pane">' + filters + '<div class="eh-tscroll"><table class="rs-tt eh-tt eh-evt" aria-label="행사별 일정. 날짜, 시간, 행사, 기관, 장소, 참석(대표·본부장·부장). 같은 날 행사는 날짜 칸을 합침">' +
      '<colgroup><col style="width:11%"><col style="width:9%"><col style="width:14%"><col style="width:14%"><col style="width:18%"><col style="width:10%"><col style="width:10%"><col style="width:14%"></colgroup>' + head + body + '</table></div>' +
      '<p class="eh-mxnote db-why">참석 칸의 — 는 아직 설정하지 않은 것입니다. 시간·장소가 비어 있으면 \'미기입\'입니다. 같은 날 행사는 날짜 칸을 합칩니다. 날짜가 지난 행사는 회색 바탕입니다.</p></section>' + note;
  };
  eh.rangeHtml = function (scope, n) { return '보는 범위 <b>' + E(eh.scopeText(scope)) + '</b> · 목표 기관 <b>' + n + '곳</b>'; };
  eh.eventsRangeHtml = function (events) {
    return '보는 범위 <b>' + E(eh.scopeText(events && events.scope)) + '</b>' + (events && ymd(events.from) ? ' · 조회 기간 <b>' + esc(ymd(events.from) + ' ~ ' + ymd(events.to)) + '</b>' : '');
  };
  // 오류 → 서버 글(detail)은 쓰지 않고 고정 문구만. 403·401 은 일반 안내, 그 밖은 [다시 불러오기].
  eh.errorHtml = function (r, what) {
    const code = r && r.code ? Number(r.code) : 0;
    if (code === 403) return '<p class="db-state">' + esc(eh.DENIED_MSG) + '</p>';
    if (code === 401) return '<p class="db-state">로그인한 뒤 다시 열어 주세요.</p>';
    const why = r && r.parse ? '서버 응답을 읽지 못했습니다' : (code ? '서버 오류(' + code + ')입니다' : '서버에 연결되지 않았습니다');
    return '<div class="db-state" role="alert"><p>' + esc(what + ' 불러오지 못했습니다. ' + why + '. [다시 불러오기]를 누르세요.') + '</p><button type="button" data-eh-act="retry">다시 불러오기</button></div>';
  };

  function itemHtml(x, interactive) {
    const cls = 'eh-ev' + (x.due ? ' due' : '') + (x.done ? ' done' : '');
    const inner = '<span class="eh-dot' + (x.due ? ' due' : '') + '" aria-hidden="true"></span>' + (x.done ? CHK : '') + '<span class="t"><b>' + E(x.name) + '</b> ' + E(x.label) + '</span>';
    if (!interactive || !ID_RE.test(x.caseId)) return '<li><span class="' + cls + '">' + inner + (x.done ? '<span class="sr-only"> 마침</span>' : '') + '</span></li>';
    return '<li><button type="button" class="' + cls + '" data-eh-case="' + esc(x.caseId) + '" aria-haspopup="dialog" aria-label="' + esc(x.name + ' ' + x.label + (x.done ? ', 마침' : '') + ', 요약 창 열기') + '">' + inner + '</button></li>';
  }
  // 7열 달력 표. o = {month(0~11, 아니면 null=주 단위), interactive, short}
  eh.gridHtml = function (weeks, items, today, o) {
    const opt = o || {};
    const by = eh.byDate(items);
    let h = '<table class="eh-cal' + (opt.short ? ' short' : '') + '"' + (opt.labelledby ? ' aria-labelledby="' + esc(opt.labelledby) + '"' : '') + '><thead><tr>' + WD.map(function (w) { return '<th scope="col" abbr="' + w + '요일">' + w + '</th>'; }).join('') + '</tr></thead><tbody>';
    weeks.forEach(function (wk) {
      h += '<tr>';
      wk.forEach(function (d) {
        const out = opt.month != null && (+d.slice(5, 7) - 1) !== opt.month, isT = d === today, past = d < today, list = by[d] || [];
        const lab = (out || (opt.month == null && d.slice(8) === '01')) ? (+d.slice(5, 7)) + '/' + (+d.slice(8)) : String(+d.slice(8));
        h += '<td class="' + (out ? 'out ' : '') + (isT ? 'today ' : '') + (past && !isT ? 'past' : '') + '"' + (isT ? ' aria-current="date"' : '') + '><div class="eh-day"><span class="sr-only">' +
          esc(eh.spoken(d) + (isT ? ', 오늘' : '') + (list.length ? ', 일정 ' + list.length + '건' : '')) + '</span><span aria-hidden="true">' + lab + '</span>' + (isT ? '<span class="eh-todaytag" aria-hidden="true">오늘</span>' : '') + '</div>';
        if (list.length) h += '<ul>' + list.map(function (x) { return itemHtml(x, !!opt.interactive); }).join('') + '</ul>';
        h += '</td>';
      });
      h += '</tr>';
    });
    return h + '</tbody></table>';
  };
  const KEY = '<span class="eh-key"><span><span class="eh-dot" aria-hidden="true"></span>회의·행사</span><span><span class="eh-dot due" aria-hidden="true"></span>제출 마감</span><span>' + CHK + '마침(회색)</span></span>';
  // v = {y, m(0~11)}. state: 'ok' | 'loading' | 'error'(행사 못 받음 → 제출 마감만)
  eh.calendarHtml = function (v, items, today, state) {
    const mw = eh.monthWeeks(v.y, v.m), pre = v.y + '-' + pad2(v.m + 1);
    const n = (items || []).filter(function (x) { return x.date.slice(0, 7) === pre; }).length;
    const foot = state === 'error' ? '행사를 불러오지 못해 제출 마감만 보입니다.' : (state === 'loading' ? '행사를 불러오는 중입니다…' : '이 달 일정 ' + n + '건. 일정을 누르면 기관 요약 창이 보기만으로 열립니다.');
    return '<div class="eh-calbar"><h3 id="eh-cal-h">' + v.y + '년 ' + (v.m + 1) + '월 일정</h3><button type="button" data-eh-nav="-1">이전 달</button><button type="button" data-eh-nav="0">이번 달</button><button type="button" data-eh-nav="1">다음 달</button>' + KEY + '</div>' +
      eh.gridHtml(mw.weeks, items, today, { month: v.m, interactive: true, labelledby: 'eh-cal-h' }) + '<p class="eh-calfoot">' + esc(foot) + '</p>';
  };
  eh.summaryInnerHtml = function (m) {
    const stateH = function (r) { return r.state === 'done' ? CHK + ' 마침' : (r.state === 'days' ? esc(eh.dn(r.days)) : '—'); };
    const rows = m.rows.length ? m.rows.map(function (r) {
      return '<tr class="' + (r.done ? 'done' : '') + '"><th scope="row">' + E(r.label) + '</th><td>' + E(r.when) + '</td><td>' + E(r.place) + '</td><td>' + stateH(r) + '</td></tr>';
    }).join('') : tbl.rowHtml(4);
    const dl = '<dl><dt>담당</dt><dd>' + (m.who ? E(m.who) : '—') + '</dd>' + (m.hasCase ? '<dt>지금 단계</dt><dd>' + (m.stage ? E(m.stage) : '—') + '</dd><dt>진행</dt><dd>' + progressHtml(m.progress) + '</dd>' : '') + '</dl>';
    const tableH = m.loading ? '<p class="db-why" role="status">일정을 불러오는 중입니다…</p>'
      : '<table aria-label="' + E(m.name) + ' 일정"><thead><tr><th scope="col">일정</th><th scope="col">날짜·시간</th><th scope="col">장소</th><th scope="col">오늘 기준</th></tr></thead><tbody>' + rows + '</tbody></table>' +
        (m.failed ? '<p class="rnote" role="alert">행사를 불러오지 못해 제출 마감만 보입니다.</p>' : '') +
        (!m.rows.length && !m.failed ? tbl.noteHtml('잡힌 일정이 없습니다.') : '') +
        (m.span ? '<p class="rnote">행사는 ' + esc(m.span.from + ' ~ ' + m.span.to) + ' 사이만 보입니다. 날짜가 아직 없는 행사는 미정으로 보입니다.</p>' : '') +
        (!m.hasCase ? '<p class="rnote">단계·진행·제출 마감은 \'기관별 일정\'에서 볼 수 있습니다.</p>' : '');
    return '<div class="dlg dlg--wide eh-det" role="dialog" aria-modal="true" aria-labelledby="eh-sum-t"><header class="dlg-bar"><h2 class="dlg-t" id="eh-sum-t" tabindex="-1">' + E(m.name) + ' 요약</h2><span class="eh-ro">보기만</span></header>' +
      '<div class="dlg-body">' + dl + tableH + '<p class="rnote">보기만 할 수 있습니다. 고칠 내용은 담당 영업에게 알려 주세요.</p></div>' +
      '<footer class="dlg-foot"><button type="button" data-eh-close>닫기</button></footer></div>';
  };
  eh.summaryOverlayHtml = function (m) { return '<div id="eh-sum" class="modal-overlay" style="display:none;">' + eh.summaryInnerHtml(m) + '</div>'; };
  // p = {today, items}
  eh.popupHtml = function (p) {
    const sp = eh.popupSpan(p.today);
    return '<div id="eh-pop" class="modal-overlay" style="display:none;"><div class="dlg dlg--wide" role="dialog" aria-modal="true" aria-labelledby="eh-pop-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="eh-pop-t" tabindex="-1">이번 주와 다음 주 일정</h2><span class="eh-ro">보기만</span><span class="eh-note">' + esc(sp.from.slice(5) + ' ~ ' + sp.to.slice(5)) + '</span></header>' +
      '<div class="dlg-body">' + eh.gridHtml(eh.gridWeeks(sp.from, 2), p.items, p.today, { interactive: false, short: true, labelledby: 'eh-pop-t' }) + '</div>' +
      '<footer class="dlg-foot"><span class="eh-fn">2주 일정 ' + p.items.length + '건</span><button type="button" id="eh-pop-cal">일정표 보기</button><button type="button" id="eh-pop-skip">오늘 그만 보기</button><button type="button" id="eh-pop-close">닫기</button></footer></div></div>';
  };

  // ── DOM ─────────────────────────────────────────────────────────────
  const SK_CASES =
    '<div class="db-head eh-head"><h2 id="eh-title" tabindex="-1">기관별 일정</h2><span class="eh-ro">보기만</span><span id="eh-meta" class="db-why"></span>' +
    '<span class="eh-acts"><button type="button" id="eh-cal-btn" aria-expanded="false" aria-controls="eh-cal">일정표 보기</button><button type="button" id="eh-sw">행사별 일정 확인</button></span></div>' +
    '<p class="db-why eh-range" id="eh-range"></p><p class="db-why">소속·관리 부서 기관이 어디까지 왔는지 봅니다.</p>' +
    '<section class="eh-pane" id="eh-cal" hidden aria-label="일정표(월 달력)"></section><div id="eh-live" class="sr-only" role="status" aria-live="polite"></div><div id="eh-body" aria-busy="false"></div>';
  const SK_EVENTS =
    '<div class="db-head eh-head"><h2 id="eh-title" tabindex="-1">행사별 일정</h2><span class="eh-ro">보기만</span><span id="eh-meta" class="db-why"></span>' +
    '<span class="eh-acts"><button type="button" id="eh-sw">기관별 일정 확인</button></span></div>' +
    '<p class="db-why eh-range" id="eh-range"></p><p class="db-why">내가 참석할 행사의 날짜·시간·장소를 봅니다.</p>' +
    '<div id="eh-live" class="sr-only" role="status" aria-live="polite"></div><div id="eh-body" aria-busy="false"></div>';

  let S = null, G = null, host = null, kind = null, ac = null, seq = 0, SUM = null, POP = null, pendingCal = false, pendingEntry = '';
  function $(id) { return host ? host.querySelector('#' + id) : null; }
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!((root.store.loadSession() || {}).emp); } catch (e) { return false; } }
  function whoNow() { try { return String((root.store.loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  function freshState(who) { return { who: who || '', excl: true, dir: 'asc', kind: 'all', mine: null, pastEx: true, evDir: 'asc', calOpen: false, calY: 0, calM: 0, calLoading: false, view: 'idle', evState: 'idle', err: null }; }
  function ensureG() { const who = whoNow(); if (!G || G.who !== who) G = { who: who, cases: null, casesP: null, events: null }; return G; }
  function todayNow() { return ymd(G && G.cases && G.cases.today) || ymd(G && G.events && G.events.today) || logic.localDateStr(new Date()); }
  function skipWho(who) { return 'exec.' + str(who); }
  function announce(text) { const l = $('eh-live'); if (!l) return; l.textContent = ''; setTimeout(function () { if (host && l.isConnected) l.textContent = text; }, 30); }
  function refocus(sel) { const el = host ? host.querySelector(sel) : null; if (el && el.focus) el.focus(); }

  function getJson(url, screen, button, signal) {
    if (typeof fetch !== 'function') return Promise.resolve({ status: 'error', code: 0 });
    const init = { headers: { 'X-Screen-Id': screen, 'X-Button-Id': button } };
    if (signal) init.signal = signal;
    return fetch(url, init).then(function (r) {
      if (!r.ok) return { status: r.status === 401 || r.status === 403 ? 'denied' : 'error', code: r.status };
      return r.json().then(function (d) { return { status: 'ok', data: d }; }, function () { return { status: 'error', code: r.status, parse: true }; });
    }).catch(function () { return { status: 'error', code: 0 }; });
  }
  function okRows(r) { return !!(r && r.status === 'ok' && r.data && Array.isArray(r.data.rows)); }
  function loadCases(screen, button) {
    const g = ensureG();
    const p = getJson('/exec-home/cases', screen, button).then(function (r) { if (g === G && okRows(r)) g.cases = r.data; return r; });
    g.casesP = p;
    return p;
  }
  function casesPromise() { const g = ensureG(); return g.casesP || loadCases(eh.SCREEN.cases, eh.BTN.tab); }
  // range 없으면 서버 기본(오늘−31일~+120일). noStore = 팝업처럼 화면이 쓰는 행사 자료를 덮지 않는 조회.
  function loadEvents(range, screen, button, noStore) {
    const g = ensureG();
    const q = range ? '?from=' + encodeURIComponent(range.from) + '&to=' + encodeURIComponent(range.to) : '';
    return getJson('/exec-home/events' + q, screen, button).then(function (r) { if (!noStore && g === G && okRows(r)) g.events = r.data; return r; });
  }

  // ── 기관별 진행 현황 ──
  function startCases(button) {
    const my = ++seq, g = ensureG();
    g.cases = null; g.events = null;
    S.view = 'loading'; S.evState = 'loading'; S.err = null;
    if (pendingCal) { S.calOpen = true; pendingCal = false; }
    paintCases();
    if (!serverOk()) { const r = { status: 'error', code: 0 }; casesDone(my, r); eventsDone(my, r); return; }
    loadCases(eh.SCREEN.cases, button).then(function (r) { casesDone(my, r); });
    loadEvents(null, eh.SCREEN.cases, eh.BTN.summary).then(function (r) { eventsDone(my, r); });
  }
  function casesDone(my, r) {
    if (my !== seq || !host || kind !== 'cases') return;
    if (okRows(r)) { S.view = 'ok'; S.err = null; } else { S.view = r.status === 'denied' ? 'denied' : 'error'; S.err = r; }
    paintCases();
    if (S.view === 'ok') announce('기관 ' + eh.visibleCases(G.cases.rows, S.excl).length + '곳');
  }
  function eventsDone(my, r) {
    if (my !== seq || !host || kind !== 'cases') return;
    S.evState = okRows(r) ? 'ok' : 'error';
    paintCases();
  }
  function paintCases() {
    if (!host || kind !== 'cases' || !S) return;
    const body = $('eh-body'); if (!body) return;
    const g = G, today = todayNow(), meta = $('eh-meta'), range = $('eh-range');
    body.setAttribute('aria-busy', S.view === 'loading' ? 'true' : 'false');
    if (meta) meta.textContent = g && g.cases ? '기준 ' + eh.fullDate(today) : '';
    if (S.view === 'loading') { body.innerHTML = '<p class="db-state">불러오는 중입니다…</p>'; if (range) range.innerHTML = ''; }
    else if (S.view === 'ok' && g && g.cases) {
      body.innerHTML = eh.casesBodyHtml(S, g.cases, S.evState === 'ok' ? g.events : null, today, S.evState);
      if (range) range.innerHTML = eh.rangeHtml(g.cases.scope, eh.visibleCases(g.cases.rows, S.excl).length);
    } else { body.innerHTML = eh.errorHtml(S.err, '기관별 일정을'); if (range) range.innerHTML = ''; }
    paintCal();
  }
  function paintCal() {
    const box = $('eh-cal'), btn = $('eh-cal-btn');
    if (!box || !btn || !S) return;
    btn.setAttribute('aria-expanded', S.calOpen ? 'true' : 'false');
    btn.textContent = S.calOpen ? '일정표 접기' : '일정표 보기';
    box.hidden = !S.calOpen;
    if (!S.calOpen) return;
    const today = todayNow();
    if (!S.calY) { S.calY = +today.slice(0, 4); S.calM = +today.slice(5, 7) - 1; }
    const g = G;
    box.innerHTML = eh.calendarHtml({ y: S.calY, m: S.calM }, eh.calendarItems(g && g.cases, g && g.events, today), today, S.calLoading || S.evState === 'loading' ? 'loading' : (S.evState === 'error' ? 'error' : 'ok'));
  }
  function navCal(v) {
    const today = todayNow();
    if (v === 0) { S.calY = +today.slice(0, 4); S.calM = +today.slice(5, 7) - 1; }
    else { S.calM += v; if (S.calM < 0) { S.calM = 11; S.calY -= 1; } if (S.calM > 11) { S.calM = 0; S.calY += 1; } }
    const need = eh.needRange(ensureG().events, eh.monthRange(S.calY, S.calM)), my = seq;
    S.calLoading = !!need && serverOk();
    paintCal(); refocus('[data-eh-nav="' + v + '"]');
    announce(S.calY + '년 ' + (S.calM + 1) + '월');
    if (S.calLoading) {
      loadEvents(need, eh.SCREEN.cases, eh.BTN.summary).then(function (r) {
        if (my !== seq || !host || kind !== 'cases') return;
        S.calLoading = false; if (!okRows(r)) S.evState = 'error';
        paintCases();
      });
    }
  }

  // ── 행사표 ──
  function startEvents(button) {
    const my = ++seq, g = ensureG();
    g.events = null; S.view = 'loading'; S.err = null;
    paintEvents();
    if (!serverOk()) { evDone(my, { status: 'error', code: 0 }); return; }
    loadEvents(null, eh.SCREEN.events, button).then(function (r) { evDone(my, r); });
  }
  function evDone(my, r) {
    if (my !== seq || !host || kind !== 'events') return;
    if (okRows(r)) { S.view = 'ok'; S.err = null; } else { S.view = r.status === 'denied' ? 'denied' : 'error'; S.err = r; }
    paintEvents();
    if (S.view === 'ok') announce('행사 ' + evResult().list.length + '건');
  }
  function evResult() {
    const rows = (G && G.events && G.events.rows) || [];
    return eh.filterEvents(rows, { kind: S.kind, mine: eh.effectiveMine(S, rows), pastEx: S.pastEx }, todayNow());
  }
  function paintEvents() {
    if (!host || kind !== 'events' || !S) return;
    const body = $('eh-body'); if (!body) return;
    const g = G, today = todayNow(), meta = $('eh-meta'), range = $('eh-range');
    body.setAttribute('aria-busy', S.view === 'loading' ? 'true' : 'false');
    if (meta) meta.textContent = g && g.events ? '기준 ' + eh.fullDate(today) : '';
    if (S.view === 'loading') { body.innerHTML = '<p class="db-state">불러오는 중입니다…</p>'; if (range) range.innerHTML = ''; }
    else if (S.view === 'ok' && g && g.events) { body.innerHTML = eh.eventsBodyHtml(S, g.events, today); if (range) range.innerHTML = eh.eventsRangeHtml(g.events); }
    else { body.innerHTML = eh.errorHtml(S.err, '행사별 일정을'); if (range) range.innerHTML = ''; }
  }
  function repaint() { if (kind === 'events') paintEvents(); else paintCases(); }
  function goScreen(k) {
    const A = root.app;
    if (k === 'events') pendingEntry = eh.BTN.events;   // 기관별 일정의 [행사별 일정 확인]으로 들어왔다는 표시(서버 버튼 id events_open)
    if (!(A && A.openNavItem && A.openNavItem(k === 'events' ? eh.EVENTS_ID : eh.CASES_ID))) pendingEntry = '';
  }

  function onClick(e) {
    if (!host || !S) return;
    const t = e.target && e.target.closest ? e.target : null;
    if (!t) return;
    const b = t.closest('button');
    if (b && host.contains(b)) {
      if (b.hasAttribute('data-eh-case')) { openSummary(b.getAttribute('data-eh-case'), b); return; }
      if (b.id === 'eh-cal-btn') { S.calOpen = !S.calOpen; paintCal(); return; }
      if (b.id === 'eh-sw') { goScreen(kind === 'events' ? 'cases' : 'events'); return; }
      const act = b.getAttribute('data-eh-act');
      if (act === 'retry') { if (kind === 'events') startEvents(eh.BTN.refresh); else startCases(eh.BTN.refresh); return; }
      if (act === 'clear') { S.kind = 'all'; S.mine = false; S.pastEx = false; repaint(); refocus('[data-eh-kind="all"]'); announce('거르기를 지웠습니다. 행사 ' + evResult().list.length + '건'); return; }
      if (b.hasAttribute('data-eh-sort')) {
        if (b.getAttribute('data-eh-sort') === 'cases') S.dir = S.dir === 'asc' ? 'desc' : 'asc'; else S.evDir = S.evDir === 'asc' ? 'desc' : 'asc';
        repaint(); refocus('[data-eh-sort]');
        const d = DIR[(kind === 'events' ? S.evDir : S.dir) === 'desc' ? 'desc' : 'asc'];
        announce((kind === 'events' ? '날짜' : '다음 주요 일정') + ' 기준 ' + d[3] + '으로 정렬했습니다. ' + d[2] + ', ' + (kind === 'events' ? '날짜 미정은' : '일정 없는 기관은') + ' 맨 아래.');
        return;
      }
      if (b.hasAttribute('data-eh-kind')) {
        const k = b.getAttribute('data-eh-kind');
        S.kind = k === 'all' || eh.EVENT_CODES.indexOf(k) >= 0 ? k : 'all';
        repaint(); refocus('[data-eh-kind="' + S.kind + '"]');
        announce('행사 종류 ' + (S.kind === 'all' ? '전체' : eh.EVENT_LABEL[S.kind]) + ', 행사 ' + evResult().list.length + '건');
        return;
      }
      if (b.hasAttribute('data-eh-nav')) { navCal(Number(b.getAttribute('data-eh-nav'))); return; }
      return;
    }
    const tr = t.closest('tr[data-eh-row]');
    if (tr && host.contains(tr)) openSummary(tr.getAttribute('data-eh-row'), tr.querySelector('.hb-nm'));
  }
  function onChange(e) {
    const t = e.target;
    if (!t || !S || !host) return;
    if (t.id === 'eh-excl') {
      S.excl = !!t.checked; repaint(); refocus('#eh-excl');
      announce('기관 ' + eh.visibleCases((G && G.cases && G.cases.rows) || [], S.excl).length + '곳 표시' + (S.excl ? ', 완료 기관 숨김' : ', 완료 기관 포함'));
    } else if (t.id === 'eh-mine') {
      S.mine = !!t.checked; repaint(); refocus('#eh-mine'); announce('내가 참석하는 행사만 ' + (S.mine ? '보기' : '보기 해제') + ', 행사 ' + evResult().list.length + '건');
    } else if (t.id === 'eh-pastex') {
      S.pastEx = !!t.checked; repaint(); refocus('#eh-pastex'); announce('지난 행사 ' + (S.pastEx ? '제외' : '포함') + ', 행사 ' + evResult().list.length + '건');
    }
  }

  // 화면이 열릴 때마다 app.showSoon 이 부른다(두 화면이 한 #exec-root 를 나눠 쓴다). 고른 거르기·정렬은 같은 사용자면 이어 가고 데이터는 다시 받는다.
  eh.mount = function (el, k) {
    if (typeof document === 'undefined') return;
    const target = el || document.getElementById('exec-root');
    if (!target) return;
    if (host) eh.unmount();
    host = target; kind = k === 'events' ? 'events' : 'cases';
    const who = whoNow();
    if (!S || S.who !== who) S = freshState(who);
    ac = typeof AbortController === 'function' ? new AbortController() : null;
    const opt = ac ? { signal: ac.signal } : undefined;
    host.innerHTML = kind === 'events' ? SK_EVENTS : SK_CASES;
    host.addEventListener('click', onClick, opt);
    host.addEventListener('change', onChange, opt);
    const h = $('eh-title'); if (h && h.focus) h.focus();
    if (kind === 'events') { const b = pendingEntry || eh.BTN.tab; pendingEntry = ''; startEvents(b); }
    else startCases(eh.BTN.tab);
  };
  // 팝업이 닫힐 때 이어 띄울 다음 팝업(경과 팝업) 연쇄를 끊는다 — 화면 초기화(dlg.closeAll)가 앞 계정의 경과 팝업을 부르지 않게 closeAll 앞에서 부른다.
  eh.cancelPopupChain = function () { if (POP) POP.after = null; };
  eh.unmount = function () {
    eh.cancelPopupChain();
    seq += 1;
    if (ac) ac.abort();
    ac = null;
    if (host) host.innerHTML = '';
    host = null; kind = null;
  };
  eh.onProfileChange = function () {
    if (typeof document === 'undefined') return;
    S = null; G = null; pendingCal = false; pendingEntry = '';
    closeSummary(); closePopup();
    const was = host, k = kind;
    eh.unmount();
    if (was && was.style.display !== 'none') eh.mount(was, k);
  };
  eh.isMounted = function () { return !!host; };
  // 팝업의 [일정표 보기] — 이미 기관별 진행 화면이면 달력만 펼치고, 아니면 그 화면을 열면서 펼친다.
  eh.showCalendar = function () {
    if (host && kind === 'cases' && S) { S.calOpen = true; paintCal(); const b = $('eh-cal-btn'); if (b && b.focus) b.focus(); return true; }
    pendingCal = true;
    const A = root.app;
    if (!(A && A.openNavItem && A.openNavItem(eh.CASES_ID))) { pendingCal = false; return false; }
    return true;
  };

  // ── 요약 창(기관 이름·달력 일정·행사 줄을 누르면) — 공통 팝업 틀(dlg.js), 덮개는 body 직계 ──
  function closeSummary() { if (SUM && root.dlg) root.dlg.close(SUM.overlay, { restore: false }); SUM = null; }
  function openSummary(caseId, opener) {
    if (!root.dlg || typeof document === 'undefined' || !ID_RE.test(str(caseId))) return;
    closeSummary();
    if (opener && opener.focus) opener.focus();   // 닫으면 이 자리로 돌아온다
    const g = ensureG(), need = !g.events && serverOk();
    const m = eh.summaryModel(caseId, g.cases, g.events, todayNow());
    m.loading = need;
    const w = document.createElement('div');
    w.innerHTML = eh.summaryOverlayHtml(m);
    const ov = w.firstChild, cur = { overlay: ov, caseId: caseId };
    document.body.appendChild(ov);
    SUM = cur;
    ov.addEventListener('click', function (ev) { const b = ev.target && ev.target.closest ? ev.target.closest('button[data-eh-close]') : null; if (b) root.dlg.requestClose(ov); });
    root.dlg.open(ov, { focus: ov.querySelector('[data-eh-close]'), onClose: function () { if (ov.parentNode) ov.parentNode.removeChild(ov); if (SUM === cur) SUM = null; } });
    if (need) {
      loadEvents(null, kind === 'events' ? eh.SCREEN.events : eh.SCREEN.cases, eh.BTN.summary).then(function (r) {
        if (SUM !== cur || !ov.isConnected) return;
        const m2 = eh.summaryModel(caseId, G && G.cases, G && G.events, todayNow());
        m2.failed = !okRows(r);
        ov.innerHTML = eh.summaryInnerHtml(m2);
        const c = ov.querySelector('[data-eh-close]'); if (c && c.focus) c.focus();
      });
    }
  }

  // ── 첫 진입 팝업(안 A) — 로그인 뒤 첫 화면이 열린 다음 app.flushOverdue 가 부른다 ──
  function closePopup() { if (POP && root.dlg) { POP.after = null; root.dlg.close(POP.overlay, { restore: false }); } POP = null; }
  function showPopup(p, who, dateStr, after) {
    const w = document.createElement('div');
    w.innerHTML = eh.popupHtml(p);
    const ov = w.firstChild, cur = { overlay: ov, who: who, date: dateStr, after: after };
    document.body.appendChild(ov);
    POP = cur;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b) return;
      if (b.id === 'eh-pop-skip') { try { root.store.skipOverdueToday(skipWho(cur.who), cur.date); } catch (e) { /* 저장소가 막혀도 팝업은 닫힌다 */ } root.dlg.requestClose(ov); }
      else if (b.id === 'eh-pop-close') root.dlg.requestClose(ov);
      else if (b.id === 'eh-pop-cal') { cur.after = null; root.dlg.close(ov, { restore: false }); eh.showCalendar(); }   // 경과 팝업은 이어 띄우지 않는다(화면을 옮기는 길)
    });
    root.dlg.open(ov, { focus: ov.querySelector('#eh-pop-close'), onClose: function () {
      if (ov.parentNode) ov.parentNode.removeChild(ov);
      if (POP === cur) POP = null;
      if (typeof cur.after === 'function') cur.after();   // 닫히면 다음 팝업(경과 팝업, 영업부장)을 이어 띄운다
    } });
  }
  // ctx = app.navContext, who = 사번, next = 이 팝업이 안 뜨거나 닫힌 뒤 부를 함수(경과 팝업). 대상이 아니면 next 를 바로 부른다.
  eh.onLogin = function (ctx, who, next) {
    const done = function () { if (typeof next === 'function') next(); };
    const N = root.nav;
    if (typeof document === 'undefined' || !N || !N.isExecViewer || !N.isExecViewer(ctx) || !serverOk() || !root.dlg) { done(); return false; }
    const dateStr = logic.localDateStr(new Date());
    let skipped = false;
    try { skipped = !!root.store.isOverdueSkipped(skipWho(who), dateStr); } catch (e) { skipped = false; }
    if (skipped) { done(); return false; }
    const start = whoNow();
    Promise.all([casesPromise(), loadEvents(eh.popupSpan(dateStr), eh.SCREEN.cases, eh.BTN.popup, true)]).then(function (rs) {
      if (whoNow() !== start) return;   // 그 사이 다른 사람이 로그인했다 — 그 사람의 흐름이 따로 있다
      const evr = rs[1];
      if (!okRows(evr)) { done(); return; }
      const cs = G && G.cases ? G.cases : (okRows(rs[0]) ? rs[0].data : null);
      const today = eh.todayOf(evr.data), items = eh.popupItems(cs, evr.data, today);
      if (!logic.shouldShowExecPopup({ exec: true, count: items.length, skipped: false })) { done(); return; }
      showPopup({ today: today, items: items }, who, dateStr, done);
    }, done);
    return true;
  };

  if (isNode) module.exports = eh;
  else root.exechome = eh;
})(typeof window !== 'undefined' ? window : globalThis);
