(function (root) {
  'use strict';
  // 머리 띠 [주요 일정] 단추 + 월 달력 창(NEXT 152, 2026-12-07 사용자 승인 시안 안 A: docs/design/2026-12-07_머리띠_일정표_시안.html).
  // 서버: GET /me/calendar?month=YYYY-MM[&scope=mine|team] — 화면 hdr_calendar, 버튼 cal_open|cal_from_popup|cal_prev|cal_next|cal_today|cal_scope|refresh
  //   (CalendarUiIds 와 1:1, 시험이 서버 소스와 대조). 오류 본문 {detail:{code,message}} — 400 BAD_MONTH·BAD_SCOPE 는 message 그대로(이스케이프해서) 보인다.
  // 달력 격자·칩은 exechome.js(eh.gridHtml·eh.monthWeeks·eh.keyHtml)를 그대로 쓴다. 시각·장소가 null 이면 그 줄을 아예 그리지 않는다('미기입' 아님).
  // 모든 서버 글은 esc/textContent 로만 쓴다(보안 N8). 닫기·계정 전환 때 상태를 비우고, 늦게 온 응답은 seq 로 버린다.
  // 순수 부분(주소·범위 문구·항목 만들기·*Html)은 node 테스트 대상, DOM 부분(open 이하)은 브라우저 전용.
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const eh = isNode ? require('./exechome.js') : root.exechome;
  const esc = logic.esc;
  const mc = {};

  mc.SCREEN = 'hdr_calendar';
  mc.BTN = { open: 'cal_open', fromPopup: 'cal_from_popup', prev: 'cal_prev', next: 'cal_next', today: 'cal_today', scope: 'cal_scope', refresh: 'refresh' };
  mc.MAX_SHOW = 2;   // 하루에 이만큼 보이고 3건째부터 '+n건'
  mc.EMPTY_MSG = '볼 수 있는 일정이 없습니다.';
  mc.LIMITED_MSG = '배정된 건은 제안발표·제출 마감만 보입니다.';
  mc.TRUNC_MSG = '일정이 많아 일부만 보입니다.';
  mc.DENIED_MSG = '주요 일정을 볼 수 있는 권한이 없습니다.';
  mc.SCOPE_LABEL = { mine: '내 담당', team: '팀 일정' };

  const MONTH_RE = /^(20\d\d)-(0[1-9]|1[0-2])$/;
  function str(v) { return v == null ? '' : String(v); }
  function E(v) { return esc(str(v)); }
  function ymd(v) { const s = str(v); return /^\d{4}-\d{2}-\d{2}/.test(s) ? s.slice(0, 10) : ''; }
  function pad2(n) { return (n < 10 ? '0' : '') + n; }
  function labelOf(cd) { return Object.prototype.hasOwnProperty.call(eh.EVENT_LABEL, cd) ? eh.EVENT_LABEL[cd] : str(cd); }

  // ── 순수 ───────────────────────────────────────────────────────────
  mc.monthKey = function (s) { return MONTH_RE.test(str(s)) ? str(s) : ''; };
  mc.shiftMonth = function (ym, n) {
    const k = mc.monthKey(ym); if (!k) return '';
    let y = +k.slice(0, 4), m = +k.slice(5, 7) - 1 + n;
    y += Math.floor(m / 12); m = ((m % 12) + 12) % 12;
    return y + '-' + pad2(m + 1);
  };
  mc.titleOf = function (ym) { const k = mc.monthKey(ym); return k ? '주요 일정 · ' + k.slice(0, 4) + '년 ' + (+k.slice(5, 7)) + '월' : '주요 일정'; };
  // scope: null(서버 기본) | 'mine' | 'team'
  mc.url = function (ym, scope) {
    return '/me/calendar?month=' + encodeURIComponent(mc.monthKey(ym)) + (scope === 'mine' || scope === 'team' ? '&scope=' + scope : '');
  };
  // view.cd 별 범위 줄. 범위 줄이 없는 보기(NONE·SELF·모르는 값)는 ''.
  mc.scopeLine = function (view) {
    const cd = str(view && view.cd);
    const names = (Array.isArray(view && view.dept_names) ? view.dept_names : []).map(str).filter(Boolean);
    const L = function (t) { return '일정 범위: ' + t; };
    if (cd === 'ALL') return L('전체');
    if (cd === 'DEPT' || cd === 'MULTI') return L(names.length ? names.join(', ') : '지정된 부서 없음');
    if (cd === 'TEAM') return L('우리 팀');
    if (cd === 'MINE') return L('내 담당');
    if (cd === 'ADMIN') return L('전체');
    if (cd === 'FINANCE') return L('금리승인·이사회');
    if (cd === 'ASSIGNED') return L('배정된 건');
    return '';
  };
  mc.isEmptyView = function (view) { const cd = str(view && view.cd); return cd === 'NONE' || cd === 'SELF'; };
  mc.scopeOptions = function (view) {
    return (Array.isArray(view && view.scope_options) ? view.scope_options : []).map(str).filter(function (o) { return o === 'mine' || o === 'team'; });
  };
  // 응답 → 달력 항목(날짜·시각 순). 취소된 행사·날짜 없는 건·떨어진 건의 마감은 뺀다. 시각·장소는 값이 있을 때만 담는다.
  mc.items = function (data) {
    const today = ymd(data && data.today) || logic.localDateStr(new Date());
    const out = [];
    eh.shownEvents(data && data.events).forEach(function (e) {
      const d = ymd(e && e.plan_date);
      if (!d || e.event_status === 'CANCELLED') return;
      const o = !!e && e.in_scope === false;   // 범위 밖: 서버가 건 번호·장소를 비워 준다(이름·날짜·시각만) — 누를 수 없는 줄
      out.push({ caseId: o ? '' : str(e.bid_case_id), name: str(e.institution_name), label: labelOf(str(e.event_cd)), date: d, due: false, done: d < today, time: str(e.start_time), place: o ? '' : str(e.place), out: o });
    });
    ((data && data.deadlines) || []).forEach(function (r) {
      const sd = r && r.submit_deadline, d = ymd(sd && sd.date);
      if (!d || r.case_status === 'DROPPED') return;
      const o = r.in_scope === false;
      out.push({ caseId: o ? '' : str(r.bid_case_id), name: str(r.institution_name), label: '제출 마감', date: d, due: true, done: !!sd.done, time: '', place: '', out: o });
    });
    out.sort(function (a, b) {
      if (a.date !== b.date) return a.date < b.date ? -1 : 1;
      if (a.due !== b.due) return a.due ? 1 : -1;
      const ta = a.time || '99:99', tb = b.time || '99:99';
      return ta === tb ? 0 : (ta < tb ? -1 : 1);
    });
    // 같은 건 번호·행사·날짜는 한 번만. 범위 밖은 건 번호가 없으므로 기관명+행사+날짜로 구분(같은 기관의 다른 행사는 둘 다 남는다).
    const seen = Object.create(null), res = [];
    out.forEach(function (x) {
      x.key = (x.out ? 'out:' + x.name : x.caseId) + '|' + x.label + '|' + x.date;
      if (seen[x.key]) return;
      seen[x.key] = true; res.push(x);
    });
    res.forEach(function (x, i) { x.i = i; });
    return res;
  };
  mc.gridWeeks = function (data) {
    const f = ymd(data && data.from), t = ymd(data && data.to);
    if (!f || !t || t < f) return null;
    const n = Math.ceil((eh.diffDays(t, f) + 1) / 7);
    return n >= 1 && n <= 7 ? eh.gridWeeks(f, n) : null;
  };
  // 선택한 일정 요약: 기관·행사·날짜, 시각·장소는 값이 있을 때만.
  mc.summaryHtml = function (x) {
    if (!x) return '';
    const dt = x.date + ' (' + eh.weekday(x.date) + ')';
    return '<h4>' + E(x.name) + ' · ' + E(x.label) + '</h4><dl><dt>기관</dt><dd>' + E(x.name) + '</dd><dt>행사</dt><dd>' + E(x.label) + '</dd><dt>날짜</dt><dd>' + esc(dt) + '</dd>' +
      (x.time ? '<dt>시각</dt><dd>' + E(x.time) + '</dd>' : '') + (x.place ? '<dt>장소</dt><dd>' + E(x.place) + '</dd>' : '') + '</dl>';
  };
  // 범위 줄 + [내 담당][팀 일정] 전환
  mc.scopeHtml = function (data) {
    const v = data && data.view;
    if (!v) return '';
    const line = mc.scopeLine(v), opts = mc.scopeOptions(v), cur = str(v.scope);
    const seg = opts.length ? '<span class="mc-seg" role="group" aria-label="일정 범위">' + opts.map(function (o) {
      return '<button type="button" data-mc-scope="' + o + '" aria-pressed="' + (cur === o) + '">' + esc(mc.SCOPE_LABEL[o]) + '</button>';
    }).join('') + '</span>' : '';
    if (!line && !seg) return '';
    return (line ? '<span>' + esc(line) + '</span>' : '') + seg;
  };
  // 격자(없으면 빈 달력 + 안내). m = {data, sel(key), openDays}
  mc.gridHtml = function (m) {
    const data = m.data, mk = mc.monthKey(data && data.month) || mc.monthKey(m.ym);
    // 격자는 서버 from~to. 그것이 없으면(빈 보기) 그 달의 달력 칸으로.
    const weeks = mc.gridWeeks(data) || (mk ? eh.monthWeeks(+mk.slice(0, 4), +mk.slice(5, 7) - 1).weeks : null);
    if (!weeks) return '';
    const today = ymd(data.today) || logic.localDateStr(new Date());
    const mo = mk ? +mk.slice(5, 7) - 1 : null;
    const items = mc.items(data).map(function (x) {
      if (x.out) { x.sel = false; return x; }   // 범위 밖 항목: 단추·data 속성·tabindex 없음(exechome 이 caseId 없는 칩을 글자 줄로 그린다)
      x.btnAttr = 'data-mc-i="' + x.i + '"'; x.sel = !!m.sel && m.sel === x.key;
      x.aria = x.name + ' ' + x.label + (x.done ? (x.due ? ', 마침' : ', 지남') : '') + ', 요약 보기';
      return x;
    });
    let h = eh.gridHtml(weeks, items, today, { month: mo, interactive: true, maxShow: mc.MAX_SHOW, openDays: m.openDays || {}, labelledby: 'mc-t' });
    if (mc.isEmptyView(data.view)) h += '<p class="mc-empty">' + esc(mc.EMPTY_MSG) + '</p>';
    return h;
  };
  mc.footHtml = function (data) {
    if (!data) return '';
    return eh.keyHtml + (data.view && data.view.section_limited ? '<p class="eh-calfoot">' + esc(mc.LIMITED_MSG) + '</p>' : '') + (data.truncated ? '<p class="eh-calfoot">' + esc(mc.TRUNC_MSG) + '</p>' : '');
  };
  // r = {code, parse, dcode, message}
  mc.errorHtml = function (r) {
    const code = r && r.code ? Number(r.code) : 0;
    if (code === 403) return '<p class="db-state">' + esc(mc.DENIED_MSG) + '</p>';
    if (code === 401) return '<p class="db-state">로그인한 뒤 다시 열어 주세요.</p>';
    if (code === 400 && r && (r.dcode === 'BAD_MONTH' || r.dcode === 'BAD_SCOPE') && r.message) return '<p class="db-state" role="alert">' + esc(r.message) + '</p>';
    const why = r && r.parse ? '서버 응답을 읽지 못했습니다' : (code ? '서버 오류(' + code + ')입니다' : '서버에 연결되지 않았습니다');
    return '<div class="db-state" role="alert"><p>' + esc('주요 일정을 불러오지 못했습니다. ' + why + '. [다시 불러오기]를 누르세요.') + '</p><button type="button" data-mc-act="retry">다시 불러오기</button></div>';
  };
  mc.overlayHtml = function (ym) {
    return '<div id="mc-win" class="modal-overlay" style="display:none;"><div class="dlg mc-dlg" role="dialog" aria-modal="true" aria-labelledby="mc-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="mc-t" tabindex="-1">' + esc(mc.titleOf(ym)) + '</h2>' +
      '<span class="mc-nav"><button type="button" data-mc-nav="-1">이전 달</button><button type="button" data-mc-nav="0">이번 달</button><button type="button" data-mc-nav="1">다음 달</button></span>' +
      '<button type="button" class="mc-close" data-mc-close>닫기</button></header>' +
      '<div class="mc-scope" id="mc-scope"></div>' +
      '<div class="dlg-body mc-body" id="mc-body" aria-busy="false"></div>' +
      '<div class="mc-sum" id="mc-sum" aria-live="polite"></div>' +
      '<div class="mc-foot" id="mc-foot"></div>' +
      '<div id="mc-live" class="sr-only" role="status" aria-live="polite"></div></div></div>';
  };

  // ── DOM ─────────────────────────────────────────────────────────────
  let C = null, seq = 0;
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!((root.store.loadSession() || {}).emp); } catch (e) { return false; } }
  function $(id) { return C ? C.overlay.querySelector('#' + id) : null; }
  function localMonth() { return logic.localDateStr(new Date()).slice(0, 7); }

  function send(url, button) {
    if (typeof fetch !== 'function') return Promise.resolve({ status: 'error', code: 0 });
    return fetch(url, { headers: { 'X-Screen-Id': mc.SCREEN, 'X-Button-Id': button } }).then(function (r) {
      return r.json().then(function (d) { return { r: r, d: d }; }, function () { return { r: r, d: null, bad: true }; });
    }).then(function (x) {
      if (!x.r.ok) {
        const det = x.d && x.d.detail && typeof x.d.detail === 'object' ? x.d.detail : null;
        return { status: x.r.status === 401 || x.r.status === 403 ? 'denied' : 'error', code: x.r.status,
          dcode: det && typeof det.code === 'string' ? det.code : '', message: det && typeof det.message === 'string' && det.message.length <= 200 ? det.message : '' };
      }
      return x.bad || !x.d || !Array.isArray(x.d.events) ? { status: 'error', code: x.r.status, parse: true } : { status: 'ok', data: x.d };
    }).catch(function () { return { status: 'error', code: 0 }; });
  }

  function announce(text) { const l = $('mc-live'); if (!l) return; l.textContent = ''; setTimeout(function () { if (C && l.isConnected) l.textContent = text; }, 30); }
  function paint(focusSel) {
    if (!C) return;
    const t = $('mc-t'), sc = $('mc-scope'), body = $('mc-body'), sum = $('mc-sum'), foot = $('mc-foot');
    if (t) t.textContent = mc.titleOf(C.ym);
    body.setAttribute('aria-busy', C.view === 'loading' ? 'true' : 'false');
    if (C.view === 'ok' && C.data) {
      sc.innerHTML = mc.scopeHtml(C.data); sc.hidden = !sc.innerHTML;
      body.innerHTML = mc.gridHtml(C);
      const x = C.sel ? mc.items(C.data).filter(function (i) { return i.key === C.sel; })[0] : null;
      if (!x) C.sel = '';
      sum.innerHTML = mc.summaryHtml(x); sum.hidden = !x;
      foot.innerHTML = mc.footHtml(C.data); foot.hidden = false;
    } else {
      sc.innerHTML = ''; sc.hidden = true; sum.innerHTML = ''; sum.hidden = true; foot.innerHTML = ''; foot.hidden = true;
      body.innerHTML = C.view === 'loading' ? '<p class="db-state">불러오는 중입니다…</p>' : mc.errorHtml(C.err);
    }
    if (focusSel) { const el = C.overlay.querySelector(focusSel); if (el && el.focus) el.focus(); }
  }
  function load(button, focusSel) {
    if (!C) return;
    const cur = C, my = ++seq;
    cur.view = 'loading'; cur.err = null; cur.sel = ''; cur.openDays = {};
    paint(focusSel);
    if (!serverOk()) { done(cur, my, { status: 'error', code: 0 }); return; }
    send(mc.url(cur.ym, cur.scope), button).then(function (r) { done(cur, my, r); });
  }
  function done(cur, my, r) {
    if (C !== cur || my !== seq) return;   // 닫혔거나 다른 계정·다른 요청이 앞섰다 — 늦은 응답은 그리지 않는다
    if (r.status === 'ok') { cur.data = r.data; cur.view = 'ok'; cur.err = null; } else { cur.data = null; cur.view = 'error'; cur.err = r; }
    paint();
    if (cur.view === 'ok') {
      const n = mc.items(cur.data).filter(function (x) { return x.date.slice(0, 7) === cur.ym; }).length;
      announce(mc.titleOf(cur.ym) + ', 일정 ' + n + '건');
    }
  }
  function todayMonth() { return C && C.data && mc.monthKey(str(C.data.today).slice(0, 7)) ? str(C.data.today).slice(0, 7) : localMonth(); }
  function nav(v) {
    if (!C) return;
    let btn = mc.BTN.today;
    if (v === 0) C.ym = todayMonth(); else { C.ym = mc.shiftMonth(C.ym, v) || C.ym; btn = v < 0 ? mc.BTN.prev : mc.BTN.next; }
    load(btn, '[data-mc-nav="' + v + '"]');
  }

  function onClick(ev) {
    if (!C) return;
    const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
    if (!b || !C.overlay.contains(b)) return;
    if (b.hasAttribute('data-mc-close')) { root.dlg.requestClose(C.overlay); return; }
    if (b.hasAttribute('data-mc-nav')) { nav(Number(b.getAttribute('data-mc-nav'))); return; }
    if (b.getAttribute('data-mc-act') === 'retry') { load(mc.BTN.refresh); return; }
    if (b.hasAttribute('data-mc-scope')) {
      const s = b.getAttribute('data-mc-scope');
      if (s !== 'mine' && s !== 'team') return;
      C.scope = s; load(mc.BTN.scope, '[data-mc-scope="' + s + '"]');
      return;
    }
    if (b.hasAttribute('data-eh-more')) {
      const d = b.getAttribute('data-eh-more');
      if (!/^\d{4}-\d{2}-\d{2}$/.test(d)) return;
      C.openDays[d] = !C.openDays[d]; paint('[data-eh-more="' + d + '"]');
      return;
    }
    if (b.hasAttribute('data-mc-i') && C.data) {
      const i = Number(b.getAttribute('data-mc-i')), x = mc.items(C.data)[i];
      if (!x) return;
      C.sel = x.key; paint('[data-mc-i="' + i + '"]');
    }
  }

  function closeWin() { if (C && root.dlg) { C.after = null; root.dlg.close(C.overlay, { restore: false }); } C = null; }
  // opts = {button: 'cal_open'|'cal_from_popup', after: 창이 닫힌 뒤 이어 부를 함수(경과 팝업)}. 열렸으면 true.
  mc.open = function (opts) {
    if (!root.dlg || typeof document === 'undefined') return false;
    const o = opts || {};
    if (C) { if (typeof o.after === 'function') C.after = o.after; const t = $('mc-t'); if (t && t.focus) t.focus(); return true; }
    const button = o.button === mc.BTN.fromPopup ? mc.BTN.fromPopup : mc.BTN.open;
    const ym = localMonth();
    const w = document.createElement('div');
    w.innerHTML = mc.overlayHtml(ym);
    const ov = w.firstChild, cur = { overlay: ov, ym: ym, scope: null, data: null, view: 'loading', err: null, sel: '', openDays: {}, after: typeof o.after === 'function' ? o.after : null };
    document.body.appendChild(ov);
    C = cur;
    ov.addEventListener('click', onClick);
    root.dlg.open(ov, {
      focus: ov.querySelector('#mc-t'),
      restoreFallback: function () { return document.getElementById('btn-cal'); },
      onClose: function () {
        const after = cur.after; cur.after = null;
        if (ov.parentNode) ov.parentNode.removeChild(ov);
        if (C === cur) { C = null; seq += 1; }
        if (typeof after === 'function') after();   // 경과 팝업 연쇄(영업부장)는 달력 창이 닫힌 뒤에 이어진다
      }
    });
    load(button);
    return true;
  };
  // 로그아웃·계정 전환·화면 초기화: 이어 부를 함수를 버리고 창을 닫고 상태를 비운다(앞 계정의 응답이 늦게 와도 그리지 않는다).
  mc.reset = function () { seq += 1; if (C) closeWin(); C = null; };
  mc.onProfileChange = mc.reset;
  mc.isOpen = function () { return !!C; };
  mc.wire = function () {
    if (typeof document === 'undefined') return;
    const b = document.getElementById('btn-cal');
    if (b) b.addEventListener('click', function () { mc.open({ button: mc.BTN.open }); });
  };

  if (isNode) module.exports = mc;
  else root.maincal = mc;
})(typeof window !== 'undefined' ? window : globalThis);
