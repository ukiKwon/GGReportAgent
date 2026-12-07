(function (root) {
  'use strict';
  // 행사 일정 관리(NEXT 151 ②, 2026-12-07): 영업팀원·영업팀장·영업부장은 행사의 날짜·시각·장소·참석·메모를 고치고, 대표·본부장은 보기만 한다.
  // 서버: GET /event-schedules(목록, 화면 event_sched · 버튼 tab_open|refresh) · PUT /bidcases/{건}/events/{행사}(한 건 통째 저장, 버튼 edit_save, base_rev 필수).
  //   ExecHomeUiIds 허용 목록과 1:1(시험이 서버 소스와 대조). 오류 본문은 {detail:{code,message}} — 400 BAD_* 칸 옆 표시, 409 STALE_EVENT 등 다시 불러오기, 403·404 고정 안내(이사회 담당 아님 403 은 팝업 유지).
  // 규칙: docs/화면규칙/행사 일정 관리.md 사용자 결정 12-07 — '고치기' 열 없음(행 더블클릭·Enter로 수정 팝업), 쪽지 UI 없음, 수정일자는 날짜만.
  // 예정 날짜(④)는 plan_date·tbd·plan_base_rev 세 키로 보낸다. 날짜가 원래 없고 그대로면, 또는 can_edit_date=false 면 세 키를 모두 뺀다. 모든 서버 글은 esc/textContent 로만 쓴다(보안 N8).
  // 순수 부분(날짜·거르기·*Html·검증)은 node 테스트 대상, DOM 부분(mount 이하)은 브라우저 전용. 날짜·거르기 도우미는 exechome.js 것을 쓴다.
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const tbl = isNode ? require('./tblempty.js') : root.tblEmpty;
  const eh = isNode ? require('./exechome.js') : root.exechome;
  const esc = logic.esc;
  const es = {};

  // nav.js 의 EVENT_MANAGE_ID 와 같아야 한다(시험이 대조).
  es.ID = 'soon:행사 일정 관리';
  es.SCREEN = 'event_sched';
  es.BTN = { tab: 'tab_open', refresh: 'refresh', save: 'edit_save' };
  es.DENIED_MSG = '이 화면은 영업팀·영업팀장·영업부장·대표·본부장만 볼 수 있습니다.';
  es.STALE_MSG = '일정을 저장하지 못했습니다. 다른 사람이 먼저 이 행사를 고쳤습니다. 새로 불러온 목록에서 다시 고치세요.';
  es.ATTEND_LABEL = { UNSET: '—', ATTEND: '참석', ABSENT: '불참' };
  // 고칠 수 없는 행을 열었을 때: 임원은 화면 전체가 보기만, 영업 쪽은 이 건의 담당이 아닌 경우(담당 이름은 noEditReason 이 끼운다).
  es.NOEDIT_EXEC_MSG = '이 화면은 보기만 합니다. 날짜·시각·장소·참석은 담당 영업·영업팀장·영업부장이 고칩니다.';
  es.NOEDIT_MSG = '이 행사는 고칠 수 없습니다. 이 건의 담당이 아닙니다.';
  es.INTRO_EXEC = '행사의 날짜·시각·장소·참석을 봅니다. 고치는 것은 담당 영업·영업팀장·영업부장입니다.';
  es.INTRO_EDIT = '행사의 날짜·시각·장소·참석·메모를 고칩니다.';
  // 예정 날짜 칸의 오류·저장 안내(design-reviewer 12-07 규격 5·6절)
  es.DATE_REQ_MSG = '예정 날짜를 연·월·일까지 모두 적어 주세요. 날짜를 지우려면 기관 상세에서 하세요.';
  es.BAD_DATE_MSG = '예정 날짜를 확인해 주세요. 1년 전부터 3년 뒤까지 적을 수 있습니다.';
  es.TBD_MSG = '이 행사는 미정을 고를 수 없습니다. 예정 날짜를 적어 주세요.';
  es.STALE_PLAN_MSG = '일정을 저장하지 못했습니다. 그 사이 다른 사람이 이 행사의 예정 날짜를 바꿨습니다. 새로 불러온 목록에서 날짜를 확인한 뒤 다시 고치세요.';
  es.FIRST_DATE_MSG = '일정을 저장하지 못했습니다. 이 행사는 아직 예정 날짜가 없습니다. 날짜는 기관 상세에서 먼저 정하세요.';
  es.TBD_EVENTS = ['FIN_COMMITTEE', 'BIZ_COMMITTEE', 'BOARD'];   // '미정'을 고를 수 있는 행사(서버 isStageStep)
  es.RO_HINT = '보기만';
  es.DEPT_HINT = '부장 참석을 고르면 부서를 고를 수 있습니다';
  es.SAVE_FAIL_MSG = '일정을 저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 [저장]을 다시 누르세요.';
  es.UNAUTH_MSG = '일정을 저장하지 못했습니다. 로그인이 끝났습니다. 다시 로그인한 뒤 고치세요.';
  es.FORBID_MSG = '일정을 저장하지 못했습니다. 이 행사를 고칠 권한이 없습니다. 담당 영업·그 팀 영업팀장·그 부서 영업부장에게 고쳐 달라고 하세요.';
  es.GONE_MSG = '이 행사를 찾을 수 없습니다. 목록을 다시 불러온 뒤 확인하세요.';
  es.TIME_MSG = '시작 시각은 14:30처럼 시:분으로 적어 주세요.';
  es.MSG_HIDE_MS = 8000;

  const ID_RE = /^[A-Za-z0-9_.:-]{1,64}$/;
  const EV_RE = /^[A-Z_]{2,30}$/;
  const TIME_RE = /^([01]\d|2[0-3]):[0-5]\d$/;
  const MISS = '<span class="rs-chip none">미기입</span>';
  const TBD = '<span class="rs-chip none">미정</span>';
  const NODATE = '<span class="rs-chip none">날짜 없음</span>';
  const DASH = '—';
  function str(v) { return v == null ? '' : String(v); }
  function E(v) { return esc(str(v)); }
  function ymd(v) { const s = str(v); return /^\d{4}-\d{2}-\d{2}/.test(s) ? s.slice(0, 10) : ''; }
  function labelOf(cd) { return Object.prototype.hasOwnProperty.call(eh.EVENT_LABEL, cd) ? eh.EVENT_LABEL[cd] : str(cd); }

  // ── 순수: 칸 값 ────────────────────────────────────────────────────
  es.attendText = function (code) { return Object.prototype.hasOwnProperty.call(es.ATTEND_LABEL, code) ? es.ATTEND_LABEL[code] : DASH; };
  es.modifiedText = function (v) { return ymd(v) || DASH; };   // 수정일자는 날짜만(yyyy-MM-dd), 없으면 —
  es.deptNames = function (row) { return (Array.isArray(row && row.attend_dept_names) ? row.attend_dept_names : []).map(str).filter(Boolean); };
  // 부장 칸: 참석이면 부서 이름('첫 부서 외 n', 전체는 title·aria-label), 부서 이름이 없으면 '참석', 불참·설정 안 함은 글자.
  es.deptCell = function (row) {
    const code = str(row && row.attend_dept_head), names = es.deptNames(row);
    if (code === 'ATTEND') {
      if (!names.length) return { text: '참석', full: '' };
      return { text: names.length === 1 ? names[0] : names[0] + ' 외 ' + (names.length - 1), full: names.join(', ') };
    }
    return { text: es.attendText(code), full: '' };
  };
  es.isEditable = function (row) { return !!row && row.in_scope !== false && row.can_edit === true; };
  // exec 가 참이면(대표·본부장) 화면 전체가 보기만이라는 글, 아니면 이 건 담당 영업 이름을 끼운 글.
  es.noEditReason = function (row, exec) {
    if (exec) return es.NOEDIT_EXEC_MSG;
    const names = Array.isArray(row && row.assignee_names) ? row.assignee_names.map(str).filter(Boolean) : [];
    return es.NOEDIT_MSG + ' 담당 영업' + (names.length ? '(' + names[0] + ')' : '') + '에게 고쳐 달라고 하세요.';
  };
  // 임원이고 목록에 고칠 수 있는 줄이 하나도 없으면 '보기만' 화면.
  es.isReadOnly = function (data, exec) {
    return !!exec && !((data && data.rows) || []).some(function (r) { return r && r.can_edit === true; });
  };
  es.introText = function (readOnly) { return readOnly ? es.INTRO_EXEC : es.INTRO_EDIT; };
  es.isExecCtx = function (ctx) { return !!ctx && String(ctx.role || '').trim() === '임원' && !ctx.master; };
  es.rowKey = function (row) { return str(row && row.bid_case_id) + '|' + str(row && row.event_cd); };
  es.findRow = function (data, bid, ev) {
    return ((data && data.rows) || []).filter(function (r) { return str(r.bid_case_id) === bid && str(r.event_cd) === ev; })[0] || null;
  };

  // ── 순수: 수정 팝업 입력 → PUT 본문 ───────────────────────────────
  // f = {date, tbd, dateBad, time, place, ceo, exec, dept, depts[], memo}. 서버 검증(EventSchedules.validate·validateDate)과 같은 틀의 문구. 통째로 보낸다(안 보낸 칸은 서버가 비움).
  // 예정 날짜만 예외: plan_base_rev 를 안 보내면 서버가 날짜를 그대로 둔다.
  es.formToBody = function (f, row) {
    const errors = {};
    let dateKeys = null;
    if (row && row.can_edit_date !== false) {
      const date = str(f.date), tbd = f.tbd === true;
      // 처음에 날짜·미정이 있었거나 사용자가 넣었을 때만 건드린다(dateBad = 연·월·일을 적다 만 칸).
      if (ymd(row.plan_date) || row.tbd === true || date || tbd || f.dateBad === true) {
        if (!tbd && !date) errors.date = es.DATE_REQ_MSG;
        dateKeys = { plan_date: tbd ? null : date, tbd: tbd, plan_base_rev: typeof row.plan_base_rev === 'number' ? row.plan_base_rev : 0 };
      }
    }
    const time = str(f.time).trim(), place = str(f.place).trim(), memo = str(f.memo).replace(/\r\n/g, '\n').trim();
    if (time && !TIME_RE.test(time)) errors.time = es.TIME_MSG;
    if (/[\r\n\u0000-\u001f]/.test(place) || Array.from(place).length > 100) errors.place = '장소는 줄바꿈 없이 100자 이내로 적어 주세요.';
    if (Array.from(memo).length > 500) errors.memo = '메모는 500자 이내로 적어 주세요.';
    const ok = function (v) { return v === 'ATTEND' || v === 'ABSENT' ? v : 'UNSET'; };
    const dept = ok(f.dept);
    const depts = dept === 'ATTEND' ? (Array.isArray(f.depts) ? f.depts.map(str).filter(Boolean) : []) : [];
    if (dept === 'ATTEND' && !depts.length) errors.dept = '부장 참석이면 부서를 하나 이상 골라 주세요.';
    if (depts.length > 10) errors.dept = '부장 참석 부서는 10개 이내로 골라 주세요.';
    const bad = Object.keys(errors).length > 0;
    return { ok: !bad, errors: errors, body: bad ? null : Object.assign({
      start_time: time || null, place: place || null, attend_ceo: ok(f.ceo), attend_exec_head: ok(f.exec), attend_dept_head: dept,
      attend_dept_cds: depts, memo: memo || null, base_rev: row && typeof row.base_rev === 'number' ? row.base_rev : 0 }, dateKeys) };
  };
  // 날짜 칸을 끄는 조건: 날짜를 바꿀 수 없는 행(can_edit_date=false)이거나 미정 체크.
  es.dateDisabled = function (row, tbd) { return !!(row && row.can_edit_date === false) || !!tbd; };
  // 서버 오류 코드 → 팝업 칸. 모르는 코드는 팝업 맨 아래 한 줄(generic).
  es.fieldOfCode = function (code) {
    return { BAD_TIME: 'time', BAD_PLACE: 'place', BAD_MEMO: 'memo', BAD_ATTEND: 'dept', BAD_DEPT: 'dept',
      BAD_DATE: 'date', DATE_REQUIRED: 'date', TBD_NOT_ALLOWED: 'date' }[str(code)] || 'generic';
  };
  // 400 문구: 날짜 코드는 화면 상수, BAD_DATE 와 그 밖은 서버 글(비면 기본 글).
  es.fieldMsg = function (code, message) {
    if (code === 'DATE_REQUIRED') return es.DATE_REQ_MSG;
    if (code === 'TBD_NOT_ALLOWED') return es.TBD_MSG;
    return str(message) || (code === 'BAD_DATE' ? es.BAD_DATE_MSG : '입력한 값을 확인해 주세요.');
  };
  // 팝업을 두고 날짜 칸에 붉게 보일 거부(403 이사회 담당 아님·409 결과 등록). 아니면 ''. row = 팝업을 열 때의 행(처음 값).
  es.dateBlockMsg = function (status, code, row) {
    const board = status === 403 && code === 'BOARD_DATE_ASSIGNEE_ONLY', result = status === 409 && code === 'RESULT_SET';
    if (!board && !result) return '';
    const d = ymd(row && row.plan_date), init = row && row.tbd === true ? '미정' : (d ? d + '(' + eh.weekday(d) + ')' : '빈 칸');
    const josa = d && !(row && row.tbd === true) ? '로' : '으로';   // '…일(토)' 뒤는 '로', '미정'·'빈 칸' 뒤는 '으로'
    if (result) return '이 이사회는 의결 결과가 등록되어 개최일을 여기서 바꿀 수 없습니다. 날짜를 처음 값 ' + init + josa + ' 되돌리고 저장하거나, 개최일은 기관 상세 이사회 단계의 \'개최 결과 확인\'에서 고치세요.';
    const names = Array.isArray(row && row.assignee_names) ? row.assignee_names.map(str).filter(Boolean) : [];
    return '이사회 개최일은 담당 영업' + (names.length ? '(' + names[0] + ')' : '') + '만 바꿀 수 있습니다. 날짜를 처음 값 ' + init + josa + ' 되돌리면 시각·장소·참석은 저장됩니다.';
  };
  // 409 로 팝업을 닫고 다시 불러올 때의 상태 줄 문구.
  es.conflictMsg = function (code, message) {
    if (code === 'STALE_PLAN') return es.STALE_PLAN_MSG;
    if (code === 'FIRST_DATE_ELSEWHERE') return es.FIRST_DATE_MSG;
    return code === 'STALE_EVENT' || !message ? es.STALE_MSG : message;
  };
  // 날짜가 저장된 뒤의 안내. ev = 저장 응답의 event, v = {from, to, today, pastEx}. keep = 접지 않음(목록에서 안 보이게 된 경우).
  es.dateSavedNote = function (name, ev, v) {
    const head = name + ' 일정을 저장했습니다. ';
    const d = ymd(ev && ev.plan_date), from = ymd(v && v.from), to = ymd(v && v.to);
    if (d && ((from && d < from) || (to && d > to))) {
      return { text: head + '조회 기간(' + from + ' ~ ' + to + ') 밖의 날짜(' + d + ')로 옮겨 이 목록에서 빠졌습니다. 기관 상세에서 볼 수 있습니다.', keep: true };
    }
    if (d && v && v.pastEx && d < v.today) {
      return { text: head + '새 예정 날짜가 지난 날이라 \'지난 행사는 제외\'에 걸려 목록에서 숨겨졌습니다. 체크를 풀면 보입니다.', keep: true };
    }
    const when = d ? (+d.slice(5, 7)) + '월 ' + (+d.slice(8, 10)) + '일(' + eh.weekday(d) + ')' : '미정';
    return { text: head + '예정 날짜를 ' + when + (d ? '로' : '으로') + ' 바꿨습니다.', keep: false };
  };
  // 저장 응답의 event 칸을 목록 행에 합친다(사번·이름 없음). 입력은 바뀌지 않는다.
  // 바뀐 내용이 없어(saved:false) 수정일이 비어 오거나 event.modified_on 이 null 이면 기존 수정일을 지키지 않고 지우면 거짓이 되므로 그대로 둔다.
  es.applySaved = function (row, ev, saved) {
    const o = Object.assign({}, row);
    if (!ev) return o;
    const keepMod = saved === false || ev.modified_on == null;
    ['plan_date', 'tbd', 'plan_base_rev', 'base_rev', 'start_time','place', 'attend_ceo', 'attend_exec_head', 'attend_dept_head', 'attend_dept_cds', 'attend_dept_names', 'memo', 'modified_on'].forEach(function (k) {
      if (k === 'modified_on' && keepMod) return;
      if (Object.prototype.hasOwnProperty.call(ev, k)) o[k] = ev[k];
    });
    return o;
  };

  // ── 순수: 마크업 ───────────────────────────────────────────────────
  function attendHtml(code) {
    const t = es.attendText(code);
    return t === DASH ? '<span class="eh-no" aria-label="설정 안 함">' + DASH + '</span>' : '<span class="' + (code === 'ABSENT' ? 'eh-abs' : 'eh-yes') + '">' + E(t) + '</span>';
  }
  function deptHtml(row) {
    const c = es.deptCell(row);
    if (c.text === DASH) return '<span class="eh-no" aria-label="설정 안 함">' + DASH + '</span>';
    return '<span class="' + (str(row && row.attend_dept_head) === 'ABSENT' ? 'eh-abs' : 'eh-yes') + '"' + (c.full ? ' title="' + E(c.full) + '" aria-label="참석 부서 ' + E(c.full) + '"' : '') + '>' + E(c.text) + '</span>';
  }
  function rowHtml(e, today) {
    const bid = str(e.bid_case_id), ev = str(e.event_cd), d = ymd(e.plan_date), past = !!d && d < today, cx = e.event_status === 'CANCELLED';
    const inScope = e.in_scope !== false && ID_RE.test(bid) && EV_RE.test(ev);
    const cls = (inScope ? 'evs-row' : 'evs-out') + (past ? ' past' : '') + (cx ? ' cx' : '') + (inScope && !es.isEditable(e) ? ' ro' : '');
    const dcell = d ? '<span class="eh-d">' + esc(d.slice(5)) + ' <span class="eh-dw">(' + esc(eh.weekday(d)) + ')</span></span><span class="sr-only">' + esc(eh.spoken(d)) + '</span><span class="eh-dsub">' + (past ? '지남' : esc(eh.dn(eh.diffDays(d, today)))) + '</span>' : (e.tbd === true ? TBD : NODATE);
    const miss = d ? MISS : '<span aria-label="아직 적을 차례가 아님">' + DASH + '</span>';
    const tm = str(e.start_time) ? '<span class="eh-tm">' + E(e.start_time) + '</span>' : miss;
    const pl = str(e.place) ? '<div class="eh-place" title="' + E(e.place) + '">' + E(e.place) + '</div>' : miss;
    const who = eh.whoText(e.assignee_names);
    const ro = inScope && !es.isEditable(e);
    const attrs = inScope ? ' data-evs-case="' + esc(bid) + '" data-evs-ev="' + esc(ev) + '" tabindex="0" aria-keyshortcuts="Enter"' + (ro ? ' aria-description="' + es.RO_HINT + '"' : '') : '';
    return '<tr class="' + cls + '"' + attrs + '><td>' + dcell + '</td><td>' + tm + '</td><td class="eh-nw">' + E(labelOf(ev)) + (cx ? ' <span class="rs-chip none">취소</span>' : '') +
      '</td><td><span class="evs-nm">' + E(e.institution_name) + '</span>' + (who ? '<span class="eh-who">담당 ' + E(who) + '</span>' : '') + '</td><td>' + pl +
      '</td><td class="eh-nw">' + attendHtml(e.attend_ceo) + '</td><td class="eh-nw">' + attendHtml(e.attend_exec_head) + '</td><td>' + deptHtml(e) +
      '</td><td class="eh-nw"><span class="eh-tm">' + E(es.modifiedText(e.modified_on)) + '</span>' + (ro ? '<span class="evs-rohint">' + es.RO_HINT + '</span>' : '') + '</td></tr>';
  }
  // v = {kind, pastEx}. data = GET /event-schedules 응답. 거르기 종류·지난 행사 숨김 수는 행사별 일정과 같은 규칙(eh.filterEvents).
  es.bodyHtml = function (v, data, today) {
    const rows = (data && data.rows) || [];
    const r = eh.filterEvents(rows, { kind: v.kind, mine: false, pastEx: !!v.pastEx }, today);
    const seg = [['all', '전체']].concat(eh.EVENT_CODES.map(function (c) { return [c, eh.EVENT_LABEL[c]]; })).map(function (k) {
      return '<button type="button" data-evs-kind="' + esc(k[0]) + '" aria-pressed="' + (k[0] === (v.kind || 'all')) + '">' + esc(k[1]) + '</button>';
    }).join('');
    const filters = '<div class="eh-filters"><div class="eh-frow"><span class="eh-fl">행사 종류</span><div class="eh-seg" role="group" aria-label="행사 종류로 거르기">' + seg + '</div></div>' +
      '<div class="eh-frow"><label class="eh-ck"><input type="checkbox" id="evs-pastex"' + (v.pastEx ? ' checked' : '') + '> 지난 행사는 제외</label><span class="db-why">' + (v.pastEx ? '지난 행사 ' + r.pastHid + '건 숨김' : '') + '</span>' +
      '<span class="eh-cnt">행사 ' + r.list.length + '건</span></div></div>';
    const head = '<thead><tr><th scope="col" rowspan="2">날짜</th><th scope="col" rowspan="2">시간</th><th scope="col" rowspan="2">행사</th><th scope="col" rowspan="2">기관</th><th scope="col" rowspan="2">장소</th>' +
      '<th scope="colgroup" colspan="3" class="eh-grp">참석</th><th scope="col" rowspan="2">수정일자</th></tr><tr><th scope="col">대표</th><th scope="col">본부장</th><th scope="col">부장</th></tr></thead>';
    const body = r.list.length ? r.list.map(function (e) { return rowHtml(e, today); }).join('') : tbl.rowHtml(9);
    // PT·협약식은 날짜가 있어야 목록에 나온다 — 골라서 0건일 때만 알린다(지난 행사가 숨겨져 0건이면 사실이 아니므로 기본 글).
    const noDated = r.pastHid ? '' : v.kind === 'PT' ? eh.EVENT_LABEL.PT + '가' : v.kind === 'CEREMONY' ? eh.EVENT_LABEL.CEREMONY + '이' : '';
    const emptyText = noDated ? '날짜가 정해진 ' + noDated + ' 없습니다. 날짜는 기관 상세에서 정하면 이 목록에 나옵니다.' : '고른 조건에 맞는 행사가 없습니다.';
    const note = r.list.length ? '' : tbl.noteHtml(emptyText,'<button type="button" data-evs-act="clear">거르기 지우기</button>');
    return (data && data.truncated ? '<p class="pl-warn" role="note">' + esc(eh.TRUNC_EVENTS_MSG) + '</p>' : '') +
      '<section class="eh-pane">' + filters + '<div class="eh-tscroll"><table class="rs-tt eh-tt evs-tt" aria-label="행사 일정 관리. 날짜, 시간, 행사, 기관, 장소, 참석(대표·본부장·부장), 수정일자. 행을 더블클릭하거나 행에서 Enter를 누르면 수정 창이 열림">' +
      '<colgroup><col style="width:9%"><col style="width:7%"><col style="width:14%"><col style="width:16%"><col style="width:15%"><col style="width:7%"><col style="width:8%"><col style="width:12%"><col style="width:12%"></colgroup>' +
      head + '<tbody>' + body + '</tbody></table></div>' +
      '<p class="eh-mxnote db-why">행을 더블클릭하거나 행에서 Enter를 누르면 수정 창이 열립니다. 참석 칸의 — 는 아직 설정하지 않은 것입니다. 시간·장소가 비어 있으면 \'미기입\'입니다. 날짜를 정하지 않은 행사는 \'날짜 없음\', 미정으로 둔 행사는 \'미정\'입니다. 날짜가 지난 행사는 회색 바탕입니다.</p></section>' + note;
  };
  es.rangeHtml = function (data) {
    return '보는 범위 <b>' + E(eh.scopeText(data && data.scope)) + '</b>' + (data && ymd(data.from) ? ' · 조회 기간 <b>' + esc(ymd(data.from) + ' ~ ' + ymd(data.to)) + '</b>' : '');
  };
  // r = {code, parse}. 서버 글은 쓰지 않는다 — 403·401 은 일반 안내, 그 밖은 [다시 불러오기].
  es.errorHtml = function (r) {
    const code = r && r.code ? Number(r.code) : 0;
    if (code === 403) return '<p class="db-state">' + esc(es.DENIED_MSG) + '</p>';
    if (code === 401) return '<p class="db-state">로그인한 뒤 다시 열어 주세요.</p>';
    const why = r && r.parse ? '서버 응답을 읽지 못했습니다' : (code ? '서버 오류(' + code + ')입니다' : '서버에 연결되지 않았습니다');
    return '<div class="db-state" role="alert"><p>' + esc('행사 일정 관리를 불러오지 못했습니다. ' + why + '. [다시 불러오기]를 누르세요.') + '</p><button type="button" data-evs-act="retry">다시 불러오기</button></div>';
  };

  function attGroup(key, label, cur) {
    const b = [['UNSET', '설정 안 함'], ['ATTEND', '참석'], ['ABSENT', '불참']].map(function (k) {
      return '<button type="button" data-evs-att="' + key + '" data-v="' + k[0] + '" aria-pressed="' + (k[0] === cur) + '">' + k[1] + '</button>';
    }).join('');
    return '<div class="evs-f"><span class="evs-fl" id="evs-l-' + key + '">' + esc(label) + '</span><div class="eh-seg" id="evs-g-' + key + '" role="group" aria-labelledby="evs-l-' + key + '">' + b + '</div></div>';
  }
  // 수정 팝업. depts = dept_options[{dept_cd,dept_name}]. can_edit_date=false 면 날짜·미정은 처음 값을 보여 주되 끈다.
  es.editHtml = function (row, depts, today) {
    const d = ymd(row.plan_date), picked = Array.isArray(row.attend_dept_cds) ? row.attend_dept_cds.map(str) : [];
    const tbd = row.tbd === true;
    const tbdBox = es.TBD_EVENTS.indexOf(str(row.event_cd)) < 0 ? '' :
      '<label class="eh-ck"><input type="checkbox" id="evs-tbd" aria-label="예정 날짜 미정"' + (tbd ? ' checked' : '') + (es.dateDisabled(row, false) ? ' disabled' : '') + '> 미정</label>';
    const dept = str(row.attend_dept_head) === 'ATTEND' || str(row.attend_dept_head) === 'ABSENT' ? str(row.attend_dept_head) : 'UNSET';
    const known = (Array.isArray(depts) ? depts : []).filter(function (o) { return o && ID_RE.test(str(o.dept_cd)); });
    const optHtml = function (cd, name, checked) {
      return '<label class="eh-ck"><input type="checkbox" name="evs-dept" value="' + esc(cd) + '"' + (checked ? ' checked' : '') + (dept === 'ATTEND' ? '' : ' disabled') + '> ' + E(name) + '</label>';
    };
    const opts = known.map(function (o) { return optHtml(str(o.dept_cd), o.dept_name, picked.indexOf(str(o.dept_cd)) >= 0); }).join('');
    // 이미 저장된 부서가 부서 목록(dept_options)에 없으면(사용 안 함으로 바뀐 부서) 조용히 지우지 않는다 — 체크한 채 '(사용 안 함)'으로 보인다.
    // 이름은 attend_dept_names 가 코드와 같은 개수일 때만 같은 순서로 쓰고(서버가 사용 안 함 부서 이름을 뺄 수 있어 어긋날 수 있다), 아니면 코드를 보인다.
    const nms = es.deptNames(row), aligned = nms.length === picked.length;
    const extra = picked.map(function (cd, i) { return { cd: cd, name: aligned ? nms[i] : cd }; }).filter(function (x) {
      return ID_RE.test(x.cd) && !known.some(function (o) { return str(o.dept_cd) === x.cd; });
    }).map(function (x) { return optHtml(x.cd, x.name + ' (사용 안 함)', true); }).join('');
    const ceo = str(row.attend_ceo) === 'ATTEND' || str(row.attend_ceo) === 'ABSENT' ? str(row.attend_ceo) : 'UNSET';
    const exec = str(row.attend_exec_head) === 'ATTEND' || str(row.attend_exec_head) === 'ABSENT' ? str(row.attend_exec_head) : 'UNSET';
    return '<div id="evs-edit" class="modal-overlay" style="display:none;"><div class="dlg dlg--wide evs-dlg" role="dialog" aria-modal="true" aria-labelledby="evs-edit-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="evs-edit-t" tabindex="-1">' + E(row.institution_name) + ' · ' + E(labelOf(str(row.event_cd))) + ' 수정</h2></header>' +
      '<div class="dlg-body">' +
      '<div class="evs-f"><label class="evs-fl" for="evs-date">예정 날짜</label><div class="evs-dline"><input type="date" id="evs-date" value="' + (tbd ? '' : E(d)) + '"' + (es.dateDisabled(row, tbd) ? ' disabled' : '') + '>' + tbdBox + '</div></div>' +
      '<div class="evs-f"><label class="evs-fl" for="evs-time">시작 시각</label><input type="text" id="evs-time" inputmode="numeric" maxlength="5" placeholder="예: 14:30" autocomplete="off" value="' + E(row.start_time) + '"></div>' +
      '<div class="evs-f"><label class="evs-fl" for="evs-place">장소</label><input type="text" id="evs-place" maxlength="100" autocomplete="off" value="' + E(row.place) + '"></div>' +
      attGroup('ceo', '대표 참석', ceo) + attGroup('exec', '본부장 참석', exec) + attGroup('dept', '부장 참석', dept) +
      '<div class="evs-f"><span class="evs-fl" id="evs-l-depts">참석 부서(부장 참석이면 하나 이상)</span><span class="db-why" id="evs-dept-hint"' + (dept === 'ATTEND' ? ' hidden' : '') + '>' + es.DEPT_HINT + '</span><div class="evs-depts" id="evs-depts" role="group" aria-labelledby="evs-l-depts">' + ((opts + extra) || '<span class="db-why">고를 수 있는 부서가 없습니다.</span>') + '</div></div>' +
      '<div class="evs-f"><label class="evs-fl" for="evs-memo">메모</label><textarea id="evs-memo" maxlength="500" rows="4">' + E(row.memo) + '</textarea></div>' +
      '<p id="evs-edit-msg" class="st-line" role="status"></p></div>' +
      '<footer class="dlg-foot"><button type="button" id="evs-cancel">취소</button><button type="button" id="evs-save" class="dlg-go">저장</button></footer></div></div>';
  };

  // ── DOM ─────────────────────────────────────────────────────────────
  const SK =
    '<div class="db-head eh-head"><h2 id="evs-title" tabindex="-1">행사 일정 관리</h2><span id="evs-ro-slot"></span><span id="evs-meta" class="db-why"></span>' +
    '<span class="eh-acts"><button type="button" id="evs-refresh">새로 고침</button></span></div>' +
    '<p class="db-why eh-range" id="evs-range"></p><p class="db-why" id="evs-intro">' + es.INTRO_EDIT + '</p>' +
    '<p id="evs-msg" class="st-line" role="status"></p><div id="evs-live" class="sr-only" role="status" aria-live="polite"></div><div id="evs-body" aria-busy="false"></div>';

  let S = null, G = null, host = null, ac = null, seq = 0, EDIT = null, msgTimer = null, pendingFocus = null;
  function $(id) { return host ? host.querySelector('#' + id) : null; }
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!((root.store.loadSession() || {}).emp); } catch (e) { return false; } }
  function execNow() { try { return es.isExecCtx(root.app && root.app.navContext ? root.app.navContext() : null); } catch (e) { return false; } }
  function whoNow() { try { return String((root.store.loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  function freshState(who) { return { who: who || '', kind: 'all', pastEx: true, view: 'idle', err: null }; }
  function todayNow() { return ymd(G && G.data && G.data.today) || logic.localDateStr(new Date()); }
  function announce(text) { const l = $('evs-live'); if (!l) return; l.textContent = ''; setTimeout(function () { if (host && l.isConnected) l.textContent = text; }, 30); }
  function refocus(sel) { const el = host ? host.querySelector(sel) : null; if (el && el.focus) el.focus(); }
  function clearMsgTimer() { if (msgTimer) { clearTimeout(msgTimer); msgTimer = null; } }
  // 상태 줄: 성공·안내는 8초 뒤 접히고, 오류와 keep 안내는 다음 동작까지 남는다.
  function line(text, isErr, opts) {
    const n = $('evs-msg'); if (!n) return;
    clearMsgTimer();
    if (root.dlg && root.dlg.line) root.dlg.line(n, text, isErr); else n.textContent = text || '';
    if (text && !isErr && !(opts && opts.keep)) msgTimer = setTimeout(function () { msgTimer = null; const m = $('evs-msg'); if (m && root.dlg && root.dlg.line) root.dlg.line(m, '', false); }, es.MSG_HIDE_MS);
  }

  function send(method, url, button, body) {
    if (typeof fetch !== 'function') return Promise.resolve({ status: 'error', code: 0 });
    const init = { method: method, headers: { 'X-Screen-Id': es.SCREEN, 'X-Button-Id': button } };
    if (body) { init.headers['Content-Type'] = 'application/json'; init.body = JSON.stringify(body); }
    return fetch(url, init).then(function (r) {
      return r.json().then(function (d) { return { r: r, d: d }; }, function () { return { r: r, d: null, bad: true }; });
    }).then(function (x) {
      if (!x.r.ok) {
        const det = x.d && x.d.detail && typeof x.d.detail === 'object' ? x.d.detail : null;
        return { status: x.r.status === 401 || x.r.status === 403 ? 'denied' : 'error', code: x.r.status,
          dcode: det && typeof det.code === 'string' ? det.code : '', message: det && typeof det.message === 'string' && det.message.length <= 200 ? det.message : '' };
      }
      return x.bad ? { status: 'error', code: x.r.status, parse: true } : { status: 'ok', data: x.d };
    }).catch(function () { return { status: 'error', code: 0 }; });
  }
  function okRows(r) { return !!(r && r.status === 'ok' && r.data && Array.isArray(r.data.rows)); }

  function load(button) {
    const my = ++seq;
    if (!G || G.who !== whoNow()) G = { who: whoNow(), data: null };
    const g = G;
    g.data = null; S.view = 'loading'; S.err = null;
    paint();
    if (!serverOk()) { done(my, g, { status: 'error', code: 0 }); return; }
    send('GET', '/event-schedules', button).then(function (r) { done(my, g, r); });
  }
  function done(my, g, r) {
    if (my !== seq || !host || g !== G) return;
    if (okRows(r)) { g.data = r.data; S.view = 'ok'; S.err = null; } else { S.view = r.status === 'denied' ? 'denied' : 'error'; S.err = r.status === 'ok' ? { status: 'error', code: 0, parse: true } : r; }   // 200 인데 rows 가 없으면 '응답을 읽지 못했습니다'
    paint();
    restoreFocus();
    if (S.view === 'ok') announce('행사 ' + eh.filterEvents(g.data.rows, { kind: S.kind, mine: false, pastEx: S.pastEx }, todayNow()).list.length + '건');
  }
  function paint() {
    if (!host || !S) return;
    const body = $('evs-body'); if (!body) return;
    const today = todayNow(), meta = $('evs-meta'), range = $('evs-range');
    body.setAttribute('aria-busy', S.view === 'loading' ? 'true' : 'false');
    const roOnly = S.view === 'ok' && G && G.data ? es.isReadOnly(G.data, execNow()) : false;
    const slot = $('evs-ro-slot'), intro = $('evs-intro');
    if (slot) slot.innerHTML = roOnly ? '<span class="eh-ro">' + es.RO_HINT + '</span>' : '';
    if (intro) intro.textContent = es.introText(roOnly);
    if (meta) meta.textContent = G && G.data ? '기준 ' + eh.fullDate(today) : '';
    if (S.view === 'loading') { body.innerHTML = '<p class="db-state">불러오는 중입니다…</p>'; if (range) range.innerHTML = ''; }
    else if (S.view === 'ok' && G && G.data) { body.innerHTML = es.bodyHtml(S, G.data, today); if (range) range.innerHTML = es.rangeHtml(G.data); }
    else { body.innerHTML = es.errorHtml(S.err); if (range) range.innerHTML = ''; }
  }

  function readForm(ov) {
    const val = function (id) { const n = ov.querySelector('#' + id); return n ? n.value : ''; };
    const att = function (k) { const b = ov.querySelector('[data-evs-att="' + k + '"][aria-pressed="true"]'); return b ? b.getAttribute('data-v') : 'UNSET'; };
    const depts = Array.prototype.map.call(ov.querySelectorAll('input[name="evs-dept"]:checked'), function (c) { return c.value; });
    const dn = ov.querySelector('#evs-date'), tb = ov.querySelector('#evs-tbd');
    return { date: val('evs-date'), tbd: !!(tb && tb.checked), dateBad: !!(dn && dn.validity && dn.validity.badInput), time: val('evs-time'),place: val('evs-place'), ceo: att('ceo'), exec: att('exec'), dept: att('dept'), depts: depts, memo: val('evs-memo') };
  }
  function clearFieldErrors(ov) {
    ['evs-date', 'evs-time', 'evs-place','evs-memo', 'evs-depts'].forEach(function (id) { const n = ov.querySelector('#' + id); if (n && root.dlg) root.dlg.clearInvalid(n); });
    const m = ov.querySelector('#evs-edit-msg'); if (m && root.dlg) root.dlg.line(m, '', false);
  }
  function showFieldError(ov, key, msg) {
    const id = { date: 'evs-date', time: 'evs-time',place: 'evs-place', memo: 'evs-memo', dept: 'evs-depts' }[key];
    const n = id ? ov.querySelector('#' + id) : null;
    if (n && root.dlg) { root.dlg.invalid(n, msg, {}); return n; }
    const m = ov.querySelector('#evs-edit-msg'); if (m && root.dlg) root.dlg.line(m, msg, true);
    return null;
  }
  // 칸 오류 뒤 포커스: 부서 오류는 칸 묶음(포커스 못 받음) 대신 고를 수 있는 첫 부서 체크박스로.
  function focusField(ov, key, n) {
    // 날짜 칸이 미정 체크로 꺼져 있으면 체크로 보낸다.
    const t = key === 'dept' ? ov.querySelector('input[name="evs-dept"]:not(:disabled)') || n : key === 'date' && n && n.disabled ? ov.querySelector('#evs-tbd') : n;
    if (t && t.focus) t.focus();
  }
  // 팝업이 오류로 닫힌 뒤 목록이 다시 그려지면 그 행(없으면 표 제목)으로 포커스를 돌린다.
  function restoreFocus() {
    const f = pendingFocus; pendingFocus = null;
    if (!f || !host) return;
    const sel = 'tr[data-evs-case="' + f.bid + '"][data-evs-ev="' + f.ev + '"]';
    refocus(host.querySelector(sel) ? sel : '#evs-title');
  }
  function closeEdit(restore) { if (EDIT && root.dlg) root.dlg.close(EDIT.overlay, { restore: restore !== false }); EDIT = null; }

  function openEdit(row, opener) {
    if (!root.dlg || typeof document === 'undefined') return;
    if (!es.isEditable(row)) { const why = es.noEditReason(row, execNow()); line(why, false); announce(why); return; }
    closeEdit(false);
    const w = document.createElement('div');
    w.innerHTML = es.editHtml(row, G && G.data && G.data.dept_options, todayNow());
    const ov = w.firstChild, cur = { overlay: ov, bid: str(row.bid_case_id), ev: str(row.event_cd), saving: false, opener: opener };
    document.body.appendChild(ov);
    EDIT = cur;
    const first = JSON.stringify(readForm(ov));
    const setDeptEnabled = function () {
      const on = readForm(ov).dept === 'ATTEND';
      Array.prototype.forEach.call(ov.querySelectorAll('input[name="evs-dept"]'), function (c) { c.disabled = !on; if (!on) c.checked = false; });
      const hint = ov.querySelector('#evs-dept-hint'); if (hint) hint.hidden = on;
    };
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || !ov.contains(b)) return;
      if (b.id === 'evs-cancel') { root.dlg.requestClose(ov); return; }
      if (b.id === 'evs-save') { save(cur, row); return; }
      if (b.hasAttribute('data-evs-att')) {
        const k = b.getAttribute('data-evs-att');
        Array.prototype.forEach.call(ov.querySelectorAll('[data-evs-att="' + k + '"]'), function (x) { x.setAttribute('aria-pressed', x === b ? 'true' : 'false'); });
        if (k === 'dept') setDeptEnabled();
      }
    });
    const dateEl = ov.querySelector('#evs-date'), tbdEl = ov.querySelector('#evs-tbd');
    // 미정: 체크하면 날짜를 비우고 끈다. 해제는 켜기만(날짜를 바꿀 수 없는 행은 계속 꺼 둔다).
    if (tbdEl) tbdEl.addEventListener('change', function () {
      root.dlg.clearInvalid(dateEl);
      if (tbdEl.checked) dateEl.value = '';
      dateEl.disabled = es.dateDisabled(row, tbdEl.checked);
    });
    root.dlg.open(ov, {
      focus: row.can_edit_date === false ? ov.querySelector('#evs-time') : (dateEl.disabled && tbdEl ? tbdEl : dateEl),
      isDirty: function () { return !cur.saving && JSON.stringify(readForm(ov)) !== first; },
      restoreFallback: function () { return host ? host.querySelector('tr[data-evs-case="' + cur.bid + '"][data-evs-ev="' + cur.ev + '"]') || $('evs-refresh') : null; },
      onClose: function () { if (ov.parentNode) ov.parentNode.removeChild(ov); if (EDIT === cur) EDIT = null; }
    });
  }
  function save(cur, row) {
    const ov = cur.overlay;
    if (cur.saving || !ov) return;
    clearFieldErrors(ov);
    const v = es.formToBody(readForm(ov), row);
    if (!v.ok) {
      let firstN = null;
      Object.keys(v.errors).forEach(function (k) { const n = showFieldError(ov, k, v.errors[k]); if (!firstN) firstN = n; });
      focusField(ov, Object.keys(v.errors)[0], firstN);
      return;
    }
    const sv = ov.querySelector('#evs-save'), ca = ov.querySelector('#evs-cancel');
    cur.saving = true; root.dlg.setDisabled(sv, true); root.dlg.setDisabled(ca, true);
    sv.textContent = '저장 중…'; sv.setAttribute('aria-busy', 'true');
    // 저장 요청이 가는 동안은 Esc·바깥 클릭·[취소]로 닫히지 않는다. dlg 에 막는 길이 없어 그동안만 requestClose 를 감싼다(응답 때 되돌림).
    const origClose = root.dlg.requestClose;
    const guard = function (o) { if (o === ov && cur.saving) return; return origClose.apply(root.dlg, arguments); };
    root.dlg.requestClose = guard;
    const unlock = function () {
      cur.saving = false;
      if (root.dlg.requestClose === guard) root.dlg.requestClose = origClose;
      root.dlg.setDisabled(sv, false); root.dlg.setDisabled(ca, false);
      sv.textContent = '저장'; sv.removeAttribute('aria-busy');
    };
    const my = G;
    send('PUT', '/bidcases/' + encodeURIComponent(cur.bid) + '/events/' + encodeURIComponent(cur.ev), es.BTN.save, v.body).then(function (r) {
      unlock();
      if (EDIT !== cur || !host) return;
      if (r.status === 'ok' && r.data) {
        if (my === G && G.data) {
          G.data.rows = G.data.rows.map(function (x) { return es.rowKey(x) === cur.bid + '|' + cur.ev ? es.applySaved(x, r.data.event, r.data.saved) : x; });
        }
        const nm = str(row.institution_name) + ' ' + labelOf(cur.ev);
        if (r.data.date_saved === true) {   // 행 순서·조회 기간은 서버 기준 — 안내를 정한 뒤 다시 불러온다
          const d = (my && my.data) || {};
          const note = es.dateSavedNote(nm, r.data.event, { from: d.from, to: d.to, today: todayNow(), pastEx: S.pastEx });
          closeEdit(false); pendingFocus = { bid: cur.bid, ev: cur.ev }; load(es.BTN.refresh); line(note.text, false, { keep: note.keep }); announce(note.text);
          return;
        }
        closeEdit(false); paint();
        refocus('tr[data-evs-case="' + cur.bid + '"][data-evs-ev="' + cur.ev + '"]');
        const msg = r.data.saved === false ? '바뀐 내용이 없어 저장하지 않았습니다.' : nm + ' 일정을 저장했습니다.';
        line(msg, false); announce(msg);
        return;
      }
      const g = ov.querySelector('#evs-edit-msg');
      if (r.code === 400) {
        const key = es.fieldOfCode(r.dcode), n = showFieldError(ov, key, es.fieldMsg(r.dcode, r.message));
        focusField(ov, key, n);
        return;
      }
      const blocked = es.dateBlockMsg(r.code, r.dcode, row);
      if (blocked) {   // 날짜만 못 바꾸는 상태 — 팝업과 입력을 둔다
        focusField(ov, 'date', showFieldError(ov, 'date', blocked));
        return;
      }
      if (r.code === 401) { if (g) root.dlg.line(g, es.UNAUTH_MSG, true); return; }   // 입력을 지키려고 팝업은 둔다
      if (r.code === 409) {   // 다른 사람이 먼저 고쳤거나 상태가 바뀜 — 팝업을 닫고 목록을 다시 불러온 뒤 그 행으로 돌아간다
        const m = es.conflictMsg(r.dcode, r.message);
        closeEdit(false); pendingFocus = { bid: cur.bid, ev: cur.ev }; load(es.BTN.refresh); line(m, true); announce(m);
        return;
      }
      if (r.code === 403) {
        closeEdit(false); line(es.FORBID_MSG, true); announce(es.FORBID_MSG);
        pendingFocus = { bid: cur.bid, ev: cur.ev }; restoreFocus();
        return;
      }
      if (r.code === 404) {   // 목록이 낡았다 — 다시 불러와 '찾을 수 없음'이 사실이 되게 한다
        closeEdit(false); pendingFocus = { bid: cur.bid, ev: cur.ev }; load(es.BTN.refresh); line(es.GONE_MSG, true); announce(es.GONE_MSG);
        return;
      }
      if (g) root.dlg.line(g, es.SAVE_FAIL_MSG, true);
    });
  }

  function onClick(e) {
    if (!host || !S) return;
    const t = e.target && e.target.closest ? e.target : null;
    if (!t) return;
    const b = t.closest('button');
    if (!b || !host.contains(b)) return;
    if (b.id === 'evs-refresh') { load(es.BTN.refresh); return; }
    const act = b.getAttribute('data-evs-act');
    if (act === 'retry') { load(es.BTN.refresh); return; }
    if (act === 'clear') { S.kind = 'all'; S.pastEx = false; paint(); refocus('[data-evs-kind="all"]'); announce('거르기를 지웠습니다.'); return; }
    if (b.hasAttribute('data-evs-kind')) {
      const k = b.getAttribute('data-evs-kind');
      S.kind = k === 'all' || eh.EVENT_CODES.indexOf(k) >= 0 ? k : 'all';
      paint(); refocus('[data-evs-kind="' + S.kind + '"]');
      announce('행사 종류 ' + (S.kind === 'all' ? '전체' : eh.EVENT_LABEL[S.kind]));
    }
  }
  function rowOf(t) {
    const tr = t && t.closest ? t.closest('tr[data-evs-case]') : null;
    return tr && host && host.contains(tr) ? { tr: tr, row: es.findRow(G && G.data, tr.getAttribute('data-evs-case'), tr.getAttribute('data-evs-ev')) } : null;
  }
  function onDbl(e) {
    const x = rowOf(e.target);
    if (x && x.row) openEdit(x.row, x.tr);
  }
  function onKey(e) {
    if (e.key !== 'Enter' || !e.target || e.target.tagName !== 'TR') return;   // 행에 포커스가 있을 때만(안의 단추·입력은 제 동작)
    const x = rowOf(e.target);
    if (x && x.row) { e.preventDefault(); openEdit(x.row, x.tr); }
  }
  function onChange(e) {
    const t = e.target;
    if (!t || !S || !host) return;
    if (t.id === 'evs-pastex') { S.pastEx = !!t.checked; paint(); refocus('#evs-pastex'); announce('지난 행사 ' + (S.pastEx ? '제외' : '포함')); }
  }

  es.mount = function (el) {
    if (typeof document === 'undefined') return;
    const target = el || document.getElementById('evs-root');
    if (!target) return;
    if (host) es.unmount();
    host = target;
    const who = whoNow();
    if (!S || S.who !== who) S = freshState(who);
    ac = typeof AbortController === 'function' ? new AbortController() : null;
    const opt = ac ? { signal: ac.signal } : undefined;
    host.innerHTML = SK;
    host.addEventListener('click', onClick, opt);
    host.addEventListener('change', onChange, opt);
    host.addEventListener('dblclick', onDbl, opt);
    host.addEventListener('keydown', onKey, opt);
    const h = $('evs-title'); if (h && h.focus) h.focus();
    load(es.BTN.tab);
  };
  es.unmount = function () {
    seq += 1;
    pendingFocus = null;
    clearMsgTimer();
    closeEdit(false);
    if (ac) ac.abort();
    ac = null;
    if (host) host.innerHTML = '';
    host = null;
  };
  es.onProfileChange = function () {
    if (typeof document === 'undefined') return;
    S = null; G = null;
    const was = host;
    es.unmount();
    if (was && was.style.display !== 'none') es.mount(was);
  };
  es.isMounted = function () { return !!host; };

  if (isNode) module.exports = es;
  else root.eventsched = es;
})(typeof window !== 'undefined' ? window : globalThis);
