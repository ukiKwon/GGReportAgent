(function (root) {
  'use strict';
  // 주요 일정(NEXT 151 ②, 12-08 통합): 영업팀원·영업팀장·영업부장은 행사의 날짜·시각·장소·참석·메모를 고치고, 대표·본부장은 자기 참석 칸만 고친다(PUT …/my-attend, attend_save).
  // 서버: GET /event-schedules(목록, 화면 event_sched · 버튼 tab_open|refresh) · PUT /bidcases/{건}/events/{행사}(한 건 통째 저장, 버튼 edit_save, base_rev 필수).
  //   ExecHomeUiIds 허용 목록과 1:1(시험이 서버 소스와 대조). 오류 본문은 {detail:{code,message}} — 400 BAD_* 칸 옆 표시, 409 STALE_EVENT 등 다시 불러오기, 403·404 고정 안내(이사회 담당 아님 403 은 팝업 유지).
  // 규칙: docs/화면규칙/행사 일정 관리.md 사용자 결정 12-07 — '고치기' 열 없음(행 더블클릭·Enter로 수정 팝업), 쪽지 UI 없음, 수정일자는 날짜만.
  // 예정 날짜(④)는 plan_date·tbd·plan_base_rev 세 키로 보낸다. 날짜가 원래 없고 그대로면, 또는 can_edit_date=false 면 세 키를 모두 뺀다. 모든 서버 글은 esc/textContent 로만 쓴다(보안 N8).
  // 순수 부분(날짜·거르기·*Html·검증)은 node 테스트 대상, DOM 부분(mount 이하)은 브라우저 전용. 날짜·거르기 도우미는 exechome.js 것을 쓴다.
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const tbl = isNode ? require('./tblempty.js') : root.tblEmpty;
  const timeSel = isNode ? require('./timesel.js') : root.timeSel;
  const eh = isNode ? require('./exechome.js') : root.exechome;
  const esc = logic.esc;
  const es = {};

  // nav.js 의 EXEC_EVENTS_ID 와 같아야 한다(시험이 대조). 12-08: '행사 일정 관리'를 '주요 일정' 하나로 합쳤다.
  es.ID = 'soon:행사표';
  es.SCREEN = 'event_sched';
  es.BTN = { tab: 'tab_open', refresh: 'refresh', save: 'edit_save', attend: 'attend_save', excel: 'excel_down' };
  es.DENIED_MSG = '이 화면은 영업팀·영업팀장·영업부장·대표·본부장만 볼 수 있습니다.';
  es.STALE_MSG = '일정을 저장하지 못했습니다. 다른 사람이 먼저 이 행사를 고쳤습니다. 새로 불러온 목록에서 다시 고치세요.';
  es.ATTEND_LABEL = { UNSET: '-', ATTEND: '참석', ABSENT: '불참', PENDING: '대기' };
  es.ATTEND_CHOICES = ['ATTEND', 'ABSENT', 'PENDING'];   // 고를 수 있는 값. 미선택(UNSET)은 선택지가 아니다(12-08)
  es.DEPT_CHOICES = ['ATTEND', 'ABSENT'];                // 12-12 부장 '내 부서' — 참석이면 목록에 들어가고 불참이면 빠진다(대기 없음)
  es.OWN_LABEL = { CEO: '대표', EXEC_HEAD: '본부장', DEPT_HEAD: '부장' };
  es.ownChoices = function (field) { return field === 'DEPT_HEAD' ? es.DEPT_CHOICES : es.ATTEND_CHOICES; };
  es.OWN_STALE_MSG = '참석을 저장하지 못했습니다. 그 사이 이 행사가 바뀌었습니다. 새로 불러온 목록에서 다시 골라 주세요.';
  es.OWN_FAIL_MSG = '참석을 저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 [저장]을 다시 누르세요.';
  es.MAX_RANGE_DAYS = 366;
  // 조회 기간 검사(서버 BAD_RANGE 와 같은 규칙). 문제 없으면 ''.
  es.rangeError = function (from, to, bad) {
    const b = bad || {};   // 연·월·일을 일부만 적은 칸(validity.badInput — 이때 값은 빈 문자열)
    if (b.from) return '시작일을 연·월·일까지 모두 입력하세요.';
    if (b.to) return '종료일을 연·월·일까지 모두 입력하세요.';
    if (!ymd(from) || !ymd(to)) return '시작일과 종료일을 고르세요.';
    if (from > to) return '시작일이 종료일보다 늦습니다.';
    if (eh.diffDays(to, from) > es.MAX_RANGE_DAYS) return '조회 기간은 366일 이내로 골라 주세요.';
    return '';
  };
  es.listUrl = function (range) { return range ? '/event-schedules?from=' + encodeURIComponent(range.from) + '&to=' + encodeURIComponent(range.to) : '/event-schedules'; };
  es.attendCode = function (v) { return es.ATTEND_CHOICES.indexOf(v) >= 0 ? v : 'UNSET'; };
  // 표에 보일 줄. mine = '참석 행사만 보기'(my_attend === 'ATTEND' 인 줄만, 규칙은 eh.filterEvents).
  es.filterRows = function (v, rows, today) { return eh.filterEvents(rows, { kind: v.kind, mine: !!v.mine, pastEx: !!v.pastEx }, today); };
  // 예정 날짜 칸의 오류·저장 안내(design-reviewer 12-07 규격 5·6절)
  es.DATE_REQ_MSG = '예정 날짜를 연·월·일까지 모두 적어 주세요. 또는 \'미정\'을 선택하세요.';
  es.BAD_DATE_MSG = '예정 날짜를 확인해 주세요. 1년 전부터 3년 뒤까지 적을 수 있습니다.';
  es.TBD_MSG = '이 행사는 미정을 고를 수 없습니다. 예정 날짜를 적어 주세요.';
  es.STALE_PLAN_MSG = '일정을 저장하지 못했습니다. 그 사이 다른 사람이 이 행사의 예정 날짜를 바꿨습니다. 새로 불러온 목록에서 날짜를 확인한 뒤 다시 고치세요.';
  es.FIRST_DATE_MSG = '일정을 저장하지 못했습니다. 이 행사는 아직 예정 날짜가 없습니다. 날짜는 기관 상세에서 먼저 정하세요.';
  es.TBD_EVENTS = ['FIN_COMMITTEE', 'BIZ_COMMITTEE', 'BOARD'];   // '미정'을 고를 수 있는 행사(서버 isStageStep)
  es.DEPT_HINT = '부장 참석을 고르면 부서를 고를 수 있습니다';
  es.SAVE_FAIL_MSG = '일정을 저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 [저장]을 다시 누르세요.';
  es.UNAUTH_MSG = '일정을 저장하지 못했습니다. 로그인이 끝났습니다. 다시 로그인한 뒤 고치세요.';
  es.FORBID_MSG = '일정을 저장하지 못했습니다. 이 행사를 고칠 권한이 없습니다. 담당 영업·그 팀 영업팀장·그 부서 영업부장에게 고쳐 달라고 하세요.';
  es.GONE_MSG = '이 행사를 찾을 수 없습니다. 목록을 다시 불러온 뒤 확인하세요.';
  es.TIME_MSG = '시작 시각의 시와 분을 모두 고르세요.';   // 시·분 select 용(서버 BAD_TIME 문구는 그대로)
  es.MSG_HIDE_MS = 8000;

  const ID_RE = /^[A-Za-z0-9_.:-]{1,64}$/;
  const EV_RE = /^[A-Z_]{2,30}$/;
  const TIME_RE = /^([01]\d|2[0-3]):[0-5]\d$/;
  const MISS = '<span class="rs-chip none">미기입</span>';
  const NODATE = '<span class="rs-chip none">확인 필요</span>';   // 날짜 없는 행은 '미정' 체크와 상관없이 이 하나(사용자 12-07)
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
  // 영업 계정이 담당 밖 줄을 열려 할 때: 누가 고치는지 알린다(이 건 담당 영업 이름을 끼운다).
  es.noEditReason = function (row) {
    const names = Array.isArray(row && row.assignee_names) ? row.assignee_names.map(str).filter(Boolean) : [];
    return '이 행사는 담당 영업' + (names.length ? '(' + names[0] + ')' : '') + '·그 팀 영업팀장·영업부장이 고칩니다.';
  };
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
    const ok = es.attendCode;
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
  es.dateDisabled = function (row, tbd) { return !!(row && row.can_edit_date === false) || !!tbd || es.lostFinished(row); };
  // 탈락으로 제안 준비를 마친 기관의 협약식 줄(서버가 lost_finished=true 로 알림, 12-14): 수정 창의 입력·저장을 모두 끈다.
  es.LOST_TITLE = '탈락으로 마침';
  es.LOST_MSG = '탈락으로 제안 준비를 마친 기관이라 협약식 일정을 바꿀 수 없습니다.';
  es.lostFinished = function (row) { return !!row && row.lost_finished === true; };
  // 시작 시각: 24시 기준 시(00~23)·분 select 둘(type=time 은 오전/오후로 보일 수 있어 쓰지 않는다). 값은 'HH:mm'(서버 TIME 정규식과 같음), 둘 다 비면 시간 없음.
  // 분은 00·10·…·50, 기존 값의 분이 그 밖이면 그 값도 옵션으로 넣어 잃지 않는다.
  // 구현은 js/timesel.js(기관 상세 4단계 발표·협약식과 공용).
  es.timeParts = timeSel.parts;
  es.timeSelectHtml = function (value, attr) { return timeSel.html('evs-time', value, { labelledby: 'evs-time-l', attr: attr }); };
  es.lostAttr = function (row) { return es.lostFinished(row) ? ' disabled aria-disabled="true" title="' + es.LOST_TITLE + '"' : ''; };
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
    if (code === 'LOST_FINISHED') return message || es.LOST_MSG;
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
  const PEN = '<svg viewBox="0 0 12 12" aria-hidden="true" focusable="false"><path d="M8.2 1.6l2.2 2.2-6.3 6.3-2.7.5.5-2.7z M7 2.8l2.2 2.2"/></svg>';
  const NOPICK = '<span class="eh-no" aria-label="고르지 않음">-</span>';
  function attendCls(code) { return code === 'ABSENT' ? 'eh-abs' : code === 'PENDING' ? 'eh-wait' : 'eh-yes'; }
  function attendHtml(code) {
    return es.attendCode(code) === 'UNSET' ? NOPICK : '<span class="' + attendCls(code) + '">' + E(es.attendText(code)) + '</span>';
  }
  function deptHtml(row) {
    const c = es.deptCell(row), code = str(row && row.attend_dept_head);
    if (es.attendCode(code) === 'UNSET') return NOPICK;
    return '<span class="' + attendCls(code) + '"' + (c.full ? ' title="' + E(c.full) + '" aria-label="참석 부서 ' + E(c.full) + '"' : '') + '>' + E(c.text) + '</span>';
  }
  // 대표·본부장·부장 칸: 서버가 내 칸이고 고칠 수 있다고 한 줄만 단추(값 + 연필), 그 밖은 글자.
  // inner = 칸에 보일 마크업(부장 칸은 부서 이름 표시 유지), code = 낭독용 내 참석 값(부장은 my_attend).
  function ownCell(e, field, code, inner) {
    const bid = str(e.bid_case_id), ev = str(e.event_cd), shown = inner == null ? attendHtml(code) : inner;
    if (e.can_edit_my_attend !== true || e.attend_field !== field || !ID_RE.test(bid) || !EV_RE.test(ev)) return shown;
    const say = str(e.institution_name) + ' ' + labelOf(ev) + ', ' + es.OWN_LABEL[field] + (field === 'DEPT_HEAD' ? '(내 부서)' : '') + ' 참석 ' + (es.attendCode(code) === 'UNSET' ? '고르지 않음' : es.attendText(code)) + ', 변경';
    return '<button type="button" class="att-b1" data-evs-own="' + esc(bid) + '" data-evs-ev="' + esc(ev) + '" aria-haspopup="dialog" aria-label="' + E(say) + '">' + shown + PEN + '</button>';
  }
  function rowHtml(e, g, idx, today, viewer, ptState) {
    const bid = str(e.bid_case_id), ev = str(e.event_cd), d = g.date, past = !!d && d < today, cx = e.event_status === 'CANCELLED';
    const inScope = e.in_scope !== false && ID_RE.test(bid) && EV_RE.test(ev);
    const editable = inScope && es.isEditable(e);
    const cls = (inScope ? (editable ? 'evs-row' : 'evs-plain') : 'evs-out') + (cx ? ' cx' : '');
    const dcell = idx !== 0 ? '' : '<th scope="rowgroup" rowspan="' + g.items.length + '" class="eh-dcell">' + (d ? '<span class="eh-d">' + esc(d.slice(5)) + ' <span class="eh-dw">(' + esc(eh.weekday(d)) + ')</span></span><span class="sr-only">' + esc(eh.spoken(d)) + '</span><span class="eh-dsub">' + (past ? '지남' : esc(eh.dn(eh.diffDays(d, today)))) + '</span>' : NODATE) + '</th>';
    const miss = d ? MISS : '<span aria-label="아직 적을 차례가 아님">' + DASH + '</span>';
    const tm = str(e.start_time) ? '<span class="eh-tm">' + E(e.start_time) + '</span>' : miss;
    const pl = str(e.place) ? '<div class="eh-place" title="' + E(e.place) + '">' + E(e.place) + '</div>' : miss;
    const who = eh.whoText(e.assignee_names);
    const attrs = !inScope ? '' : ' data-evs-case="' + esc(bid) + '" data-evs-ev="' + esc(ev) + '"' + (editable ? ' tabindex="0" aria-keyshortcuts="Enter"' : '');
    const name = viewer && inScope ? '<button type="button" class="hb-nm" data-evs-sum="' + esc(bid) + '" aria-haspopup="dialog">' + E(e.institution_name) + '</button>' : '<span class="evs-nm">' + E(e.institution_name) + '</span>';
    return '<tr class="' + cls + '"' + attrs + '>' + dcell + '<td>' + tm + '</td><td class="eh-nw">' + E(labelOf(ev)) + (cx ? ' <span class="rs-chip none">취소</span>' : '') +
      '</td><td>' + name + (who ? '<span class="eh-who">담당 ' + E(who) + '</span>' : '') + '</td><td>' + pl +
      '</td><td class="eh-nw">' + ownCell(e, 'CEO', e.attend_ceo) + '</td><td class="eh-nw">' + ownCell(e, 'EXEC_HEAD', e.attend_exec_head) + '</td><td>' + ownCell(e, 'DEPT_HEAD', e.my_attend, deptHtml(e)) +
      '</td><td class="eh-nw"><span class="eh-tm">' + E(es.modifiedText(e.modified_on)) + '</span></td>' + eh.ptRemarkCell(e, ptState) + '</tr>';
  }
  // v = {kind, pastEx, mine, dir, viewer(대표·본부장·영업부장), fromIn, toIn, rangeErr}. data = GET /event-schedules 응답.
  es.bodyHtml = function (v, data, today) {
    const rows = eh.shownEvents(data && data.rows);
    const viewer = !!v.viewer;
    const r = es.filterRows({ kind: v.kind, pastEx: v.pastEx, mine: viewer && v.mine }, rows, today);
    const from = v.fromIn != null ? v.fromIn : ymd(data && data.from), to = v.toIn != null ? v.toIn : ymd(data && data.to);
    const bad = v.rangeErr ? ' aria-invalid="true"' : '';
    const period = '<div class="eh-frow"><span class="eh-fl" id="evs-pd-l">조회 기간</span><span class="evs-pd" role="group" aria-labelledby="evs-pd-l"><input type="date" id="evs-from" aria-label="시작일" value="' + E(from) + '"' + bad + '><span aria-hidden="true">~</span>' +
      '<input type="date" id="evs-to" aria-label="종료일" value="' + E(to) + '"' + bad + '><button type="button" data-evs-act="range">조회</button></span>' + (v.rangeErr ? '<p class="evs-pderr" role="alert">' + E(v.rangeErr) + '</p>' : '') + '</div>';
    const mineBox = viewer ? '<label class="eh-ck"><input type="checkbox" id="evs-mine"' + (v.mine ? ' checked' : '') + '> 참석 행사만 보기</label>' : '';
    const seg =[['all', '전체']].concat(eh.EVENT_CODES.map(function (c) { return [c, eh.EVENT_LABEL[c]]; })).map(function (k) {
      return '<button type="button" data-evs-kind="' + esc(k[0]) + '" aria-pressed="' + (k[0] === (v.kind || 'all')) + '">' + esc(k[1]) + '</button>';
    }).join('');
    const filters = '<div class="eh-filters">' + period + '<div class="eh-frow"><span class="eh-fl">행사 종류</span><div class="eh-seg" role="group" aria-label="행사 종류로 거르기">' + seg + '</div></div>' +
      '<div class="eh-frow">' + mineBox + '<label class="eh-ck"><input type="checkbox" id="evs-pastex"' + (v.pastEx ? ' checked' : '') + '> 지난 행사는 제외</label>' +
      '<span class="eh-cnt">행사 ' + r.list.length + '건</span><button type="button" data-evs-act="xlsx">엑셀 내려받기</button></div></div>';
    const desc = v.dir === 'desc';
    const field = rows.reduce(function (a, e) { return a || (es.OWN_LABEL[e.attend_field] ? e.attend_field : ''); }, '');
    const mineTh = function (k) { return field === k ? ' class="evs-mine"' : ''; };
    const head = '<thead><tr><th scope="col" rowspan="2" aria-sort="' + (desc ? 'descending' : 'ascending') + '"><button type="button" class="hb-sort" data-evs-act="sort">날짜<svg viewBox="0 0 8 8" aria-hidden="true"><path d="' + (desc ? 'M1.5 3L4 5.5 6.5 3' : 'M1.5 5L4 2.5 6.5 5') + '"/></svg><span class="sr-only">,' + (desc ? '먼 날짜 순' : '가까운 날짜 순') + '</span></button></th><th scope="col" rowspan="2">시간</th><th scope="col" rowspan="2">행사</th><th scope="col" rowspan="2">기관</th><th scope="col" rowspan="2">장소</th>' +
      '<th scope="colgroup" colspan="3" class="eh-grp">참석</th><th scope="col" rowspan="2">수정일자</th><th scope="col" rowspan="2">비고</th></tr><tr><th scope="col"' + mineTh('CEO') + '>대표</th><th scope="col"' + mineTh('EXEC_HEAD') + '>본부장</th><th scope="col"' + mineTh('DEPT_HEAD') + '>부장</th></tr></thead>';
    const ptState = str(data && data.pt_owner_state);
    const body = r.list.length ? eh.groupEvents(r.list, v.dir).map(function (g) {
      return '<tbody class="' + (g.date && g.date < today ? 'past' : '') + '">' + g.items.map(function (e, i) { return rowHtml(e, g, i, today, viewer, ptState); }).join('') + '</tbody>';
    }).join('') : null;
    const canEdit = rows.some(es.isEditable), canOwn = rows.some(function (e) { return e.can_edit_my_attend === true; });
    const help = (canEdit ? '행을 더블클릭하거나 행에서 Enter를 누르면 수정 창이 열립니다. ' : '') + (canOwn && field ? es.OWN_LABEL[field] + ' 칸을 누르면 참석을 고르는 창이 열립니다. ' : '');
    // PT·협약식은 날짜가 있어야 목록에 나온다 — 골라서 0건일 때만 알린다(지난 행사가 숨겨져 0건이면 사실이 아니므로 기본 글).
    const noDated = r.pastHid ? '' : v.kind === 'PT' ? eh.EVENT_LABEL.PT + '가' : v.kind === 'CEREMONY' ? eh.EVENT_LABEL.CEREMONY + '이' : '';
    const emptyText = noDated ? '날짜가 정해진 ' + noDated + ' 없습니다.' : '고른 조건에 맞는 행사가 없습니다.';
    const bodyHtml = body || '<tbody>' + tbl.rowHtml(10, { text: emptyText }) + '</tbody>';   // 0건 줄은 문구만(사용자 12-14: 거르기 지우기 단추 삭제)
    return (data && data.truncated ? '<p class="pl-warn" role="note">' + esc(eh.TRUNC_EVENTS_MSG) + '</p>' : '') +
      '<section class="eh-pane">' + filters + '<div class="eh-tscroll"><table class="rs-tt eh-tt eh-evt evs-tt" aria-label="주요 일정. 날짜, 시간, 행사, 기관, 장소, 참석(대표·본부장·부장), 수정일자, 비고(제안발표 PT 담당자). 같은 날 행사는 날짜 칸을 합침">' +
      '<colgroup><col style="width:9%"><col style="width:6%"><col style="width:13.5%"><col style="width:13%"><col style="width:10.5%"><col style="width:8.5%"><col style="width:8.5%"><col style="width:10.5%"><col style="width:10.5%"><col style="width:10%"></colgroup>' +
      head + bodyHtml + '</table></div>' +
      '<p class="eh-mxnote db-why">' + help + '참석 칸의 - 는 아직 고르지 않은 것입니다. 시간·장소가 비어 있으면 \'미기입\'입니다. 날짜가 없는 행사는 \'확인 필요\'입니다. 날짜가 지난 행사는 회색 바탕입니다.</p></section>';
  };
  // 엑셀(xlsx) 내려받기: 파일은 서버가 만든다(GET /event-schedules/xlsx). 화면의 거르기·정렬·조회 기간을 주소 글자로 옮긴다.
  // from·to 는 둘 다 올바른 날짜일 때만 싣는다. past_ex·mine 은 켜졌을 때만 1. mine 은 부장·본부장·대표(viewer)만.
  es.XLSX_URL = '/event-schedules/xlsx';
  es.xlsxQuery = function (v, viewer, from, to) {
    v = v || {};
    const q = [];
    if (ymd(from) && ymd(to)) { q.push('from=' + encodeURIComponent(ymd(from))); q.push('to=' + encodeURIComponent(ymd(to))); }
    q.push('kind=' + encodeURIComponent(v.kind === 'all' || eh.EVENT_CODES.indexOf(v.kind) >= 0 ? v.kind : 'all'));
    if (v.pastEx) q.push('past_ex=1');
    if (viewer && v.mine) q.push('mine=1');
    q.push('dir=' + (v.dir === 'desc' ? 'desc' : 'asc'));
    return es.XLSX_URL + '?' + q.join('&');
  };
  // Content-Disposition 에서 파일 이름(filename*=UTF-8''…)을 읽는다. 없거나 깨졌으면 기본 이름.
  es.xlsxName = function (disposition, today) {
    const fallback = '주요일정_' + today + '.xlsx';
    const m = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(String(disposition || ''));
    if (!m) return fallback;
    try {
      const n = decodeURIComponent(m[1].trim()).replace(/[\\/:*?"<>|\r\n]/g, '_');
      return n || fallback;
    } catch (e) { return fallback; }
  };
  es.XLSX_FAIL_MSG = '엑셀 파일을 만들지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 [엑셀 내려받기]를 다시 누르세요.';
  es.XLSX_SERVER_MSG = '엑셀 파일을 만들지 못했습니다. 잠시 뒤 [엑셀 내려받기]를 다시 누르세요.';
  es.XLSX_LOGIN_MSG = '로그인한 뒤 다시 열어 주세요.';
  es.XLSX_DONE_MSG = '엑셀 파일을 내려받았습니다.';
  es.rangeHtml = function (data) { return '일정 범위 <b>' + E(eh.scopeText(data && data.scope)) + '</b>'; };
  // r = {code, parse}. 서버 글은 쓰지 않는다 — 403·401 은 일반 안내, 그 밖은 [다시 불러오기].
  es.errorHtml = function (r) {
    const code = r && r.code ? Number(r.code) : 0;
    if (code === 403) return '<p class="db-state">' + esc(es.DENIED_MSG) + '</p>';
    if (code === 401) return '<p class="db-state">로그인한 뒤 다시 열어 주세요.</p>';
    const why = r && r.parse ? '서버 응답을 읽지 못했습니다' : (code ? '서버 오류(' + code + ')입니다' : '서버에 연결되지 않았습니다');
    return '<div class="db-state" role="alert"><p>' + esc('주요 일정을 불러오지 못했습니다. ' + why + '. [다시 불러오기]를 누르세요.') + '</p><button type="button" data-evs-act="retry">다시 불러오기</button></div>';
  };

  function attGroup(key, label, cur, row) {
    const b = es.ATTEND_CHOICES.map(function (k) {
      return '<button type="button" data-evs-att="' + key + '" data-v="' + k + '" aria-pressed="' + (k === cur) + '"' + es.lostAttr(row) + '>' + es.ATTEND_LABEL[k] + '</button>';
    }).join('');
    return '<div class="evs-f"><span class="evs-fl" id="evs-l-' + key + '">' + esc(label) + '</span><div class="eh-seg" id="evs-g-' + key + '" role="group" aria-labelledby="evs-l-' + key + '">' + b + '</div></div>';
  }
  // 수정 팝업. depts = dept_options[{dept_cd,dept_name}]. can_edit_date=false 면 날짜·미정은 처음 값을 보여 주되 끈다.
  es.editHtml = function (row, depts, today) {
    const d = ymd(row.plan_date), picked = Array.isArray(row.attend_dept_cds) ? row.attend_dept_cds.map(str) : [];
    const tbd = row.tbd === true;
    const tbdBox = es.TBD_EVENTS.indexOf(str(row.event_cd)) < 0 ? '' :
      '<label class="eh-ck"><input type="checkbox" id="evs-tbd" aria-label="예정 날짜 미정"' + (tbd ? ' checked' : '') + (es.dateDisabled(row, false) ? ' disabled' : '') + (es.lostFinished(row) ? ' aria-disabled="true" title="' + es.LOST_TITLE + '"' : '') + '> 미정</label>';
    const dept = es.attendCode(str(row.attend_dept_head));
    const known = (Array.isArray(depts) ? depts : []).filter(function (o) { return o && ID_RE.test(str(o.dept_cd)); });
    const optHtml = function (cd, name, checked) {
      return '<label class="eh-ck"><input type="checkbox" name="evs-dept" value="' + esc(cd) + '"' + (checked ? ' checked' : '') + (dept === 'ATTEND' && !es.lostFinished(row) ? '' : ' disabled') + (es.lostFinished(row) ? ' aria-disabled="true" title="' + es.LOST_TITLE + '"' : '') + '> ' + E(name) + '</label>';
    };
    const opts = known.map(function (o) { return optHtml(str(o.dept_cd), o.dept_name, picked.indexOf(str(o.dept_cd)) >= 0); }).join('');
    // 이미 저장된 부서가 부서 목록(dept_options)에 없으면(사용 안 함으로 바뀐 부서) 조용히 지우지 않는다 — 체크한 채 '(사용 안 함)'으로 보인다.
    // 이름은 attend_dept_names 가 코드와 같은 개수일 때만 같은 순서로 쓰고(서버가 사용 안 함 부서 이름을 뺄 수 있어 어긋날 수 있다), 아니면 코드를 보인다.
    const nms = es.deptNames(row), aligned = nms.length === picked.length;
    const extra = picked.map(function (cd, i) { return { cd: cd, name: aligned ? nms[i] : cd }; }).filter(function (x) {
      return ID_RE.test(x.cd) && !known.some(function (o) { return str(o.dept_cd) === x.cd; });
    }).map(function (x) { return optHtml(x.cd, x.name + ' (사용 안 함)', true); }).join('');
    const ceo = es.attendCode(str(row.attend_ceo));
    const exec = es.attendCode(str(row.attend_exec_head));
    return '<div id="evs-edit" class="modal-overlay" style="display:none;"><div class="dlg dlg--wide evs-dlg" role="dialog" aria-modal="true" aria-labelledby="evs-edit-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="evs-edit-t" tabindex="-1">' + E(row.institution_name) + ' · ' + E(labelOf(str(row.event_cd))) + ' 수정</h2></header>' +
      '<div class="dlg-body">' +
      '<div class="evs-f"><label class="evs-fl" for="evs-date">예정 날짜</label><div class="evs-dline"><input type="date" id="evs-date" value="' + (tbd ? '' : E(d)) + '"' + (es.dateDisabled(row, tbd) ? ' disabled' : '') + (es.lostFinished(row) ? ' aria-disabled="true" title="' + es.LOST_TITLE + '"' : '') + '>' + tbdBox + '</div></div>' +
      '<div class="evs-f"><span class="evs-fl" id="evs-time-l">시작 시각</span>' + es.timeSelectHtml(row.start_time, es.lostAttr(row)) + '</div>' +
      '<div class="evs-f"><label class="evs-fl" for="evs-place">장소</label><input type="text" id="evs-place" maxlength="100" autocomplete="off" value="' + E(row.place) + '"' + es.lostAttr(row) + '></div>' +
      attGroup('ceo', '대표 참석', ceo, row) + attGroup('exec', '본부장 참석', exec, row) + attGroup('dept', '부장 참석', dept, row) +
      '<div class="evs-f"><span class="evs-fl" id="evs-l-depts">참석 부서(부장 참석이면 하나 이상)</span><span class="db-why" id="evs-dept-hint"' + (dept === 'ATTEND' ? ' hidden' : '') + '>' + es.DEPT_HINT + '</span><div class="evs-depts" id="evs-depts" role="group" aria-labelledby="evs-l-depts">' + ((opts + extra) || '<span class="db-why">고를 수 있는 부서가 없습니다.</span>') + '</div></div>' +
      '<div class="evs-f"><label class="evs-fl" for="evs-memo">메모</label><textarea id="evs-memo" maxlength="500" rows="4"' + es.lostAttr(row) + '>' + E(row.memo) + '</textarea></div>' +
      '<p id="evs-edit-msg" class="st-line" role="status"></p></div>' +
      '<footer class="dlg-foot"><button type="button" id="evs-cancel">취소</button><button type="button" id="evs-save" class="dlg-go"' + es.lostAttr(row) + '>저장</button></footer></div></div>';
  };

  // 대표·본부장·부장 '내 참석' 작은 창. 미선택(부장은 대기·미선택)이면 아무것도 눌려 있지 않고 [저장] 은 꺼져 있다.
  es.ownHtml = function (row) {
    const field = row.attend_field === 'EXEC_HEAD' || row.attend_field === 'DEPT_HEAD' ? row.attend_field : 'CEO';
    const dept = field === 'DEPT_HEAD', choices = es.ownChoices(field);
    const cur = es.attendCode(str(dept ? row.my_attend : field === 'CEO' ? row.attend_ceo : row.attend_exec_head)), d = ymd(row.plan_date);
    const picks = choices.map(function (k) { return '<button type="button" data-evs-pick="' + k + '" aria-pressed="' + (k === cur) + '">' + es.ATTEND_LABEL[k] + '</button>'; }).join('');
    const note = !dept ? '' : '<p class="db-why">참석을 고르면 내 부서가 참석 부서에 들어가고, 불참을 고르면 빠집니다. 다른 부서는 바뀌지 않습니다.' + '</p>';
    return '<div id="evs-own" class="modal-overlay" style="display:none;"><div class="dlg evs-own-dlg" role="dialog" aria-modal="true" aria-labelledby="evs-own-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="evs-own-t" tabindex="-1">' + es.OWN_LABEL[field] + (dept ? ' 참석(내 부서)' : ' 참석') + '</h2></header><div class="dlg-body">' +
      '<dl class="evs-own-ctx"><dt>기관</dt><dd><b>' + E(row.institution_name) + '</b></dd><dt>행사</dt><dd>' + E(labelOf(str(row.event_cd))) + '</dd><dt>날짜</dt><dd>' + (d ? E(d + '(' + eh.weekday(d) + ')') : '확인 필요') +
      '</dd><dt>시간</dt><dd>' + (E(row.start_time) || '미기입') + '</dd><dt>장소</dt><dd>' + (E(row.place) || '미기입') + '</dd></dl>' +
      '<div class="evs-own-pick"><div class="eh-seg" role="group" aria-label="참석 여부">' + picks + '</div></div>' + note + '<p id="evs-own-msg" class="st-line" role="status"></p></div>' +
      '<footer class="dlg-foot"><button type="button" id="evs-own-cancel">취소</button><button type="button" id="evs-own-save" class="dlg-go"' + (choices.indexOf(cur) < 0 ? ' disabled' : '') + '>저장</button></footer></div></div>';
  };

  // ── DOM ─────────────────────────────────────────────────────────────
  const SK =
    '<div class="db-head eh-head"><h2 id="evs-title" tabindex="-1">주요 일정</h2><span id="evs-meta" class="db-why"></span>' +
    '<span class="eh-acts"><button type="button" id="evs-cases" hidden>기관별 일정 확인</button><button type="button" id="evs-refresh">새로 고침</button></span></div>' +
    '<p class="db-why eh-range" id="evs-range"></p>' +
    '<p id="evs-msg" class="st-line" role="status"></p><div id="evs-live" class="sr-only" role="status" aria-live="polite"></div><div id="evs-body" aria-busy="false"></div>';

  let S = null, G = null, host = null, ac = null, seq = 0, EDIT = null, OWN = null, msgTimer = null, pendingFocus = null;
  function viewerNow() { try { return !!(root.nav && root.nav.isExecViewer(root.app.navContext())); } catch (e) { return false; } }
  function $(id) { return host ? host.querySelector('#' + id) : null; }
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!((root.store.loadSession() || {}).emp); } catch (e) { return false; } }
  function execNow() { try { return es.isExecCtx(root.app && root.app.navContext ? root.app.navContext() : null); } catch (e) { return false; } }
  function whoNow() { try { return String((root.store.loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  function freshState(who) { return { who: who || '', kind: 'all', pastEx: true, mine: false, dir: 'asc', range: null, fromIn: null, toIn: null, rangeErr: '', view: 'idle', err: null }; }
  function shown() { return es.filterRows({ kind: S.kind, pastEx: S.pastEx, mine: viewerNow() && S.mine }, (G && G.data && G.data.rows) || [], todayNow()).list.length; }
  function todayNow() { return ymd(G && G.data && G.data.today) || logic.todayStr(); }
  function announce(text) { const l = $('evs-live'); if (!l) return; l.textContent = ''; setTimeout(function () { if (host && l.isConnected) l.textContent = text; }, 30); }
  function refocus(sel, shake) { const el = host ? host.querySelector(sel) : null; if (el && el.focus) { el.focus(); if (shake && root.dlg && root.dlg.shake) root.dlg.shake(el); } }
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

  // opts.quiet: 저장 직후 새로고침 — 같은 계정의 표가 이미 떠 있으면 지우지 않고 응답이 오면 교체한다(깜빡임 방지).
  function load(button, opts) {
    const my = ++seq;
    const quiet = !!(opts && opts.quiet) && !!G && G.who === whoNow() && !!G.data && S.view === 'ok';
    if (!G || G.who !== whoNow()) G = { who: whoNow(), data: null };
    const g = G;
    if (!quiet) { g.data = null; S.view = 'loading'; S.err = null; paint(); }
    if (!serverOk()) { done(my, g, { status: 'error', code: 0 }); return; }
    send('GET', es.listUrl(S.range), button).then(function (r) { done(my, g, r); });
  }
  function done(my, g, r) {
    if (my !== seq || !host || g !== G) return;
    if (okRows(r)) { g.data = r.data; S.view = 'ok'; S.err = null; } else { S.view = r.status === 'denied' ? 'denied' : 'error'; S.err = r.status === 'ok' ? { status: 'error', code: 0, parse: true } : r; }   // 200 인데 rows 가 없으면 '응답을 읽지 못했습니다'
    paint();
    restoreFocus();
    if (S.view === 'ok') announce('행사 ' + shown() + '건');
  }
  function search() {
    const a = $('evs-from'), b = $('evs-to');
    const from = a ? a.value : '', to = b ? b.value : '';
    const fb = !!(a && a.validity && a.validity.badInput), tb = !!(b && b.validity && b.validity.badInput);
    S.fromIn = from; S.toIn = to; S.rangeErr = es.rangeError(from, to, { from: fb, to: tb });
    if (S.rangeErr) { paint(); refocus(ymd(from) && !fb ? '#evs-to' : '#evs-from', true); return; }   // 시작일이 멀쩡하면 나중 칸(종료일)에 커서·흔들기
    S.range = { from: from, to: to }; S.fromIn = null; S.toIn = null;
    if (to < todayNow()) S.pastEx = false;   // 지난 기간을 조회하면 '지난 행사 제외'가 결과를 모두 숨기지 않게
    pendingFocus = { sel: '[data-evs-act="range"]' };
    load(es.BTN.refresh);
  }
  function paint() {
    if (!host || !S) return;
    const body = $('evs-body'); if (!body) return;
    const today = todayNow(), meta = $('evs-meta'), range = $('evs-range');
    body.setAttribute('aria-busy', S.view === 'loading' ? 'true' : 'false');
    const viewer = viewerNow(), cases = $('evs-cases');
    if (cases) cases.hidden = !viewer;
    if (meta) meta.textContent = G && G.data ? '기준 ' + eh.fullDate(today) : '';
    if (S.view === 'loading') { body.innerHTML = '<p class="db-state">불러오는 중입니다…</p>'; if (range) range.innerHTML = ''; }
    else if (S.view === 'ok' && G && G.data) { body.innerHTML = es.bodyHtml(Object.assign({}, S, { viewer: viewer }), G.data, today); if (range) range.innerHTML = es.rangeHtml(G.data); }
    else { body.innerHTML = es.errorHtml(S.err); if (range) range.innerHTML = ''; }
  }

  function readForm(ov) {
    const val = function (id) { const n = ov.querySelector('#' + id); return n ? n.value : ''; };
    const att = function (k) { const b = ov.querySelector('[data-evs-att="' + k + '"][aria-pressed="true"]'); return b ? b.getAttribute('data-v') : 'UNSET'; };
    const depts = Array.prototype.map.call(ov.querySelectorAll('input[name="evs-dept"]:checked'), function (c) { return c.value; });
    const dn = ov.querySelector('#evs-date'), tb = ov.querySelector('#evs-tbd');
    return { date: val('evs-date'), tbd: !!(tb && tb.checked), dateBad: !!(dn && dn.validity && dn.validity.badInput), time: timeSel.join(val('evs-time-h'), val('evs-time-m')), place: val('evs-place'), ceo: att('ceo'), exec: att('exec'), dept: att('dept'), depts: depts, memo: val('evs-memo') };
  }
  function clearFieldErrors(ov) {
    ['evs-date', 'evs-place','evs-memo', 'evs-depts'].forEach(function (id) { const n = ov.querySelector('#' + id); if (n && root.dlg) root.dlg.clearInvalid(n); });
    clearTimeError(ov);
    const m = ov.querySelector('#evs-edit-msg'); if (m && root.dlg) root.dlg.line(m, '', false);
  }
  // 시각 오류: 시·분 두 select 모두에서 invalid 와 오류 문장 describedby 를 걷는다(어느 쪽이 invalid 였든).
  function clearTimeError(ov) {
    if (!root.dlg) return;
    ['evs-time-h', 'evs-time-m'].forEach(function (id) {
      const s = ov.querySelector('#' + id); if (!s) return;
      const eid = s.dataset.dlgErr, other = id === 'evs-time-h' ? ov.querySelector('#evs-time-m') : ov.querySelector('#evs-time-h');
      root.dlg.clearInvalid(s);
      if (eid && other) {   // 다른 쪽 select 에 건 describedby 도 걷는다
        const left = root.dlg.removeDescribedBy(other.getAttribute('aria-describedby'), eid);
        if (left) other.setAttribute('aria-describedby', left); else other.removeAttribute('aria-describedby');
      }
    });
  }
  function showFieldError(ov, key, msg) {
    const id = { date: 'evs-date', time: 'evs-time-h', place: 'evs-place', memo: 'evs-memo', dept: 'evs-depts' }[key];
    let n = id ? ov.querySelector('#' + id) : null;
    if (n && root.dlg) {
      if (key === 'time') {   // 빈 select 에 표시(focusField 와 같은 순서: 시 비면 시, 시 찼고 분 비면 분, 둘 다 찼으면 시)
        const hh = n, mm = ov.querySelector('#evs-time-m');
        clearTimeError(ov);
        n = !hh.value ? hh : (mm && !mm.value ? mm : hh);
        root.dlg.invalid(n, msg, {});
        const other = n === hh ? mm : hh;
        if (other) other.setAttribute('aria-describedby', root.dlg.mergeDescribedBy(other.getAttribute('aria-describedby'), n.dataset.dlgErr));
        [hh, mm].forEach(function (s) {   // 시·분 어느 쪽 change 든 두 select 모두 해제
          if (s && !s.dataset.evsClr) { s.dataset.evsClr = '1'; s.addEventListener('change', function () { clearTimeError(ov); }); }
        });
        return n;
      }
      root.dlg.invalid(n, msg, {});
      return n;
    }
    const m = ov.querySelector('#evs-edit-msg'); if (m && root.dlg) root.dlg.line(m, msg, true);
    return null;
  }
  // 칸 오류 뒤 포커스: 부서 오류는 칸 묶음(포커스 못 받음) 대신 고를 수 있는 첫 부서 체크박스로.
  function focusField(ov, key, n, doShake) {
    // 날짜 칸이 미정 체크로 꺼져 있으면 체크로 보낸다.
    if (key === 'time') { const hh = ov.querySelector('#evs-time-h'), mm = ov.querySelector('#evs-time-m'); n = hh && !hh.value ? hh : (mm && !mm.value ? mm : n); }   // 빈 쪽으로
    const t = key === 'dept' ? ov.querySelector('input[name="evs-dept"]:not(:disabled)') || n : key === 'date' && n && n.disabled ? ov.querySelector('#evs-tbd') : n;
    if (t && t.focus) { t.focus(); if (doShake && root.dlg && root.dlg.shake) root.dlg.shake(n || t); }   // 칸 하나를 흔든다(부서는 .evs-depts 틀)(dlg.shake)
  }
  // 팝업이 오류로 닫힌 뒤 목록이 다시 그려지면 그 행(없으면 표 제목)으로 포커스를 돌린다.
  function restoreFocus() {
    const f = pendingFocus; pendingFocus = null;
    if (!f || !host) return;
    const sel = f.sel || (f.own ? 'button[data-evs-own="' : 'tr[data-evs-case="') + f.bid + '"][data-evs-ev="' + f.ev + '"]';
    refocus(host.querySelector(sel) ? sel : '#evs-title');
  }
  function closeEdit(restore) { if (EDIT && root.dlg) root.dlg.close(EDIT.overlay, { restore: restore !== false }); EDIT = null; }
  function closeOwn(restore) { if (OWN && root.dlg) root.dlg.close(OWN.overlay, { restore: restore !== false }); OWN = null; }
  function openOwn(row) {
    if (!root.dlg || typeof document === 'undefined' || !row || row.can_edit_my_attend !== true) return;
    closeOwn(false);
    const w = document.createElement('div');
    w.innerHTML = es.ownHtml(row);
    const ov = w.firstChild, cur = { overlay: ov, bid: str(row.bid_case_id), ev: str(row.event_cd), saving: false };
    const picked = function () { const b = ov.querySelector('[data-evs-pick][aria-pressed="true"]'); return b ? b.getAttribute('data-evs-pick') : ''; };
    const first = picked();
    document.body.appendChild(ov);
    OWN = cur;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || !ov.contains(b)) return;
      if (b.id === 'evs-own-cancel') { root.dlg.requestClose(ov); return; }
      if (b.id === 'evs-own-save') { saveOwn(cur, row, picked()); return; }
      if (b.hasAttribute('data-evs-pick') && !cur.saving) {
        Array.prototype.forEach.call(ov.querySelectorAll('[data-evs-pick]'), function (x) { x.setAttribute('aria-pressed', x === b ? 'true' : 'false'); });
        ov.querySelector('#evs-own-save').disabled = false;
      }
    });
    root.dlg.open(ov, {
      focus: ov.querySelector('[data-evs-pick][aria-pressed="true"]') || ov.querySelector('[data-evs-pick]'),
      isDirty: function () { return !cur.saving && picked() !== first; },
      restoreFallback: function () { return host ? host.querySelector('button[data-evs-own="' + cur.bid + '"][data-evs-ev="' + cur.ev + '"]') || $('evs-refresh') : null; },
      onClose: function () { if (ov.parentNode) ov.parentNode.removeChild(ov); if (OWN === cur) OWN = null; }
    });
  }
  function saveOwn(cur, row, attend) {
    if (cur.saving || es.ownChoices(row.attend_field).indexOf(attend) < 0) return;
    const sv = cur.overlay.querySelector('#evs-own-save'), my = G;
    cur.saving = true; sv.disabled = true; sv.setAttribute('aria-busy', 'true');
    const url = '/bidcases/' + encodeURIComponent(cur.bid) + '/events/' + encodeURIComponent(cur.ev) + '/my-attend';
    send('PUT', url, es.BTN.attend, { attend: attend, base_rev: typeof row.base_rev === 'number' ? row.base_rev : 0 }).then(function (r) {
      cur.saving = false; sv.disabled = false; sv.removeAttribute('aria-busy');
      if (!host || my !== G) return;   // 계정이 바뀌었거나 화면을 떠났다
      const open = OWN === cur;
      const reload = function (text, isErr) {
        if (open) closeOwn(false);
        pendingFocus = { own: true, bid: cur.bid, ev: cur.ev };
        load(es.BTN.refresh, { quiet: true }); line(text, isErr); announce(text);
      };
      const name = str(row.institution_name) + ' ' + labelOf(cur.ev);
      if (r.status === 'ok' && r.data) { reload(r.data.saved === false ? '바뀐 내용이 없어 저장하지 않았습니다.' : name + ' 참석을 \'' + es.attendText(attend) + '\'(으)로 저장했습니다.', false); return; }
      if (r.code === 409) { reload(r.dcode === 'STALE_EVENT' || !r.message ? es.OWN_STALE_MSG : r.message, true); return; }
      if (r.code === 404) { reload(es.GONE_MSG, true); return; }
      if (r.code === 403) { reload('참석을 저장하지 못했습니다. 이 행사의 참석을 정할 권한이 없습니다.', true); return; }
      const m = open ? cur.overlay.querySelector('#evs-own-msg') : null;
      const text = r.code === 401 ? es.UNAUTH_MSG : es.OWN_FAIL_MSG;
      if (m) root.dlg.line(m, text, true); else line(text, true);
    });
  }

  function openEdit(row, opener) {
    if (!root.dlg || typeof document === 'undefined') return;
    if (!es.isEditable(row)) { if (!execNow() && row.in_scope !== false) { const why = es.noEditReason(row); line(why, false); announce(why); } return; }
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
      focus: es.lostFinished(row) ? ov.querySelector('#evs-cancel') : row.can_edit_date === false ? ov.querySelector('#evs-time-h') : (dateEl.disabled && tbdEl ? tbdEl : dateEl),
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
      focusField(ov, Object.keys(v.errors)[0], firstN, true);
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
          closeEdit(false); pendingFocus = { bid: cur.bid, ev: cur.ev }; load(es.BTN.refresh, { quiet: true }); line(note.text, false, { keep: note.keep }); announce(note.text);
          return;
        }
        closeEdit(false); paint();
        refocus('tr[data-evs-case="' + cur.bid + '"][data-evs-ev="' + cur.ev + '"]');
        const msg = r.data.saved === false ? '바뀐 내용이 없어 저장하지 않았습니다.' : nm + ' 일정을 저장했습니다.';
        line(msg, false); announce(msg);
        // 영업부장의 '참석 행사만 보기'는 서버가 계산한 my_attend 를 쓰므로 저장 뒤 다시 받는다.
        if (viewerNow() && r.data.saved !== false) { pendingFocus = { bid: cur.bid, ev: cur.ev }; load(es.BTN.refresh, { quiet: true }); }
        return;
      }
      const g = ov.querySelector('#evs-edit-msg');
      if (r.code === 400) {
        const key = es.fieldOfCode(r.dcode), n = showFieldError(ov, key, es.fieldMsg(r.dcode, r.message));
        focusField(ov, key, n, true);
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
        closeEdit(false); pendingFocus = { bid: cur.bid, ev: cur.ev }; load(es.BTN.refresh, { quiet: true }); line(m, true); announce(m);
        return;
      }
      if (r.code === 403) {
        closeEdit(false); line(es.FORBID_MSG, true); announce(es.FORBID_MSG);
        pendingFocus = { bid: cur.bid, ev: cur.ev }; restoreFocus();
        return;
      }
      if (r.code === 404) {   // 목록이 낡았다 — 다시 불러와 '찾을 수 없음'이 사실이 되게 한다
        closeEdit(false); pendingFocus = { bid: cur.bid, ev: cur.ev }; load(es.BTN.refresh, { quiet: true }); line(es.GONE_MSG, true); announce(es.GONE_MSG);
        return;
      }
      if (g) root.dlg.line(g, es.SAVE_FAIL_MSG, true);
    });
  }

  // [엑셀 내려받기]: 서버가 만든 xlsx 를 blob 으로 받아 저장한다. 받는 동안 단추를 잠가 겹쳐 누르지 못하게 한다.
  let xlsxBusy = false;
  function downloadXlsx(btn) {
    if (xlsxBusy || !root.exporter || !G || !G.data || typeof fetch !== 'function') return;
    const a = $('evs-from'), c = $('evs-to');
    const from = a && a.value ? a.value : (S.range ? S.range.from : ''), to = c && c.value ? c.value : (S.range ? S.range.to : '');
    const url = es.xlsxQuery(S, viewerNow(), from, to), t = todayNow();
    xlsxBusy = true; if (btn) btn.disabled = true;
    const fin = function () { xlsxBusy = false; if (btn) btn.disabled = false; };
    const fail = function (text) { fin(); line(text, true); };
    fetch(url, { method: 'GET', headers: { 'X-Screen-Id': es.SCREEN, 'X-Button-Id': es.BTN.excel } }).then(function (r) {
      if (r.status === 403) { fail(es.DENIED_MSG); return; }
      if (r.status === 401) { fail(es.XLSX_LOGIN_MSG); return; }
      if (!r.ok) { fail(es.XLSX_SERVER_MSG); return; }
      const name = es.xlsxName(r.headers && r.headers.get ? r.headers.get('Content-Disposition') : '', t);
      return r.blob().then(function (blob) {
        root.exporter._download(name, blob, 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet');
        fin(); line(es.XLSX_DONE_MSG, false);
      });
    }).catch(function () { fail(es.XLSX_FAIL_MSG); });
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
    if (act === 'range') { search(); return; }
    if (act === 'xlsx') { downloadXlsx(b); return; }
    if (act === 'sort') { S.dir = S.dir === 'asc' ? 'desc' : 'asc'; paint(); refocus('[data-evs-act="sort"]'); announce(S.dir === 'asc' ? '가까운 날짜 순' : '먼 날짜 순'); return; }
    if (b.id === 'evs-cases') { if (root.app && root.app.openNavItem && root.nav) root.app.openNavItem(root.nav.EXEC_CASES_ID); return; }
    if (b.hasAttribute('data-evs-sum')) { if (eh.openSummary) eh.openSummary(b.getAttribute('data-evs-sum'), b); return; }
    if (b.hasAttribute('data-evs-own')) { openOwn(es.findRow(G && G.data, b.getAttribute('data-evs-own'), b.getAttribute('data-evs-ev'))); return; }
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
    if (e.target && e.target.closest && e.target.closest('button, input')) return;   // 칸 안의 단추는 제 동작만
    const x = rowOf(e.target);
    if (x && x.row) openEdit(x.row, x.tr);
  }
  function onKey(e) {
    if (e.key === 'Enter' && e.target && (e.target.id === 'evs-from' || e.target.id === 'evs-to')) { e.preventDefault(); search(); return; }
    if (e.key !== 'Enter' || !e.target || e.target.tagName !== 'TR') return;   // 행에 포커스가 있을 때만(안의 단추·입력은 제 동작)
    const x = rowOf(e.target);
    if (x && x.row) { e.preventDefault(); openEdit(x.row, x.tr); }
  }
  function onChange(e) {
    const t = e.target;
    if (!t || !S || !host) return;
    if (t.id === 'evs-pastex') { S.pastEx = !!t.checked; paint(); refocus('#evs-pastex'); announce('지난 행사 ' + (S.pastEx ? '제외' : '포함')); }
    else if (t.id === 'evs-mine') { S.mine = !!t.checked; paint(); refocus('#evs-mine'); announce('참석 행사만 ' +(S.mine ? '보기' : '보기 해제') + ', 행사 ' + shown() + '건'); }
    else if (t.id === 'evs-from') S.fromIn = t.value;
    else if (t.id === 'evs-to') S.toIn = t.value;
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
    const h = $('evs-title');
    if (h) h.focus();
    load(es.BTN.tab);
  };
  es.unmount = function () {
    seq += 1;
    pendingFocus = null;
    clearMsgTimer();
    closeEdit(false);
    closeOwn(false);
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
