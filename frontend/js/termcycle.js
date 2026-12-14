(function (root) {
  'use strict';
  // 협약 주기(NEXT 171, 2026-12-13) — 기관 정보의 '협약 주기' 한 줄 + [기관 정보 수정] 창의 '협약 주기' 묶음.
  // 서버: GET /institutions/{id}/term-cycle(source·is_estimated·manual·estimate·can_edit·history) · POST 같은 경로(직접 고침) · POST .../reset(예측값으로 되돌리기).
  // 규칙: docs/화면규칙/입찰 공고 현황.md '협약 주기', 00_공통 'AI 추측' — 태그는 기록(금고 약정 회차)에서 계산한 예측값에만 붙고 직접 값·기관 자료값에는 없다.
  // 사용자·서버 글자는 전부 esc(). 확인 창 없음(되돌리기는 인라인 확인). 본체 DOM은 instedit.js가 attach로 꽂는다.
  const hasReq = typeof require === 'function' && typeof module !== 'undefined' && module.exports;
  const logic = hasReq ? require('./logic.js') : root.logic;
  const errtext = hasReq ? require('./errtext.js') : root.errtext;
  const ie = hasReq ? require('./instedit.js') : root.instedit;
  const esc = logic.esc;
  const tc = { env: {} };

  tc.SCREEN = 'institution_edit';                                   // 서버 InstUiIds.SCREEN_INSTITUTION_EDIT
  tc.BTN = { save: 'save_term_cycle', reset: 'reset_term_cycle' };  // InstUiIds.BTN_SAVE_TERM_CYCLE·BTN_RESET_TERM_CYCLE
  tc.TAG = 'AI 추측';
  tc.YEARS_MIN = 1; tc.YEARS_MAX = 10; tc.REASON_MAX = 100;
  tc.MSG = {
    years: '협약 주기는 1~10년 사이의 정수로 적으세요.',          // 서버 TermCycleRules.YEARS_MSG와 같다
    noChange: '바뀐 내용이 없어 저장하지 않았습니다.',
    saved: '협약 주기를 저장했습니다.',
    reset: '예측값으로 되돌렸습니다. 기록은 이력에 남습니다.',
    noEdit: '협약 주기는 영업팀이 입력합니다.',
    reloaded: '최신 값을 불러왔습니다. 확인한 뒤 다시 저장하세요.',
  };
  tc.FIELD_ID = { term_years: 'ie-tc-years', reason: 'ie-tc-reason' };

  function t(s) { return String(s == null ? '' : s).trim(); }
  function E(s) { return esc(s == null ? '' : s); }
  function mono(s) { return '<span class="v">' + E(s) + '</span>'; }
  function day(s) { return String(s || '').slice(0, 10); }

  // ── 요청·상태(기관 하나만 쥔다) ───────────────────────────────────────
  function getFetch() { return tc.env.fetch || (typeof fetch === 'function' ? fetch : null); }
  function store() { return tc.env.store || root.store || null; }
  function emp() { try { return String((store().loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  tc.canLoad = function () { try { return !!(store() && store().isServerMode() && emp() && getFetch()); } catch (e) { return false; } };
  function url(id) { return '/institutions/' + encodeURIComponent(id) + '/term-cycle'; }
  tc.headers = function (button) { return { 'Content-Type': 'application/json', 'X-Screen-Id': tc.SCREEN, 'X-Button-Id': button }; };

  let LIS = [];
  const S = { id: '', emp: '', seq: 0, st: 'idle', code: 0, data: null };
  function resetState(id, e) { Object.assign(S, { id: id, emp: e, seq: S.seq + 1, st: 'idle', code: 0, data: null }); }
  function notify() { LIS.slice().forEach(function (f) { try { f(); } catch (e) { /* 한 구독자의 오류가 다른 구독자를 막지 않는다 */ } }); }
  tc.onChange = function (fn) { LIS.push(fn); return function () { LIS = LIS.filter(function (x) { return x !== fn; }); }; };
  tc.reset = function () { resetState('', ''); };   // 시험용 상태 초기화(서버 되돌리기 호출은 resetToEstimate)

  // 기관 id의 협약 주기 상태. 서버 모드·로그인이 아니면 null(화면은 기존 모양 그대로). 기관이 바뀌면 한 번 받아 온다(실패 뒤 자동 재시도 없음).
  tc.view = function (id) {
    id = String(id || '');
    if (!id || !tc.canLoad()) return null;
    const e = emp();
    if (S.id !== id || S.emp !== e) { resetState(id, e); tc.load(id); }
    return { st: S.st, code: S.code, data: S.data };
  };
  tc.load = function (id, quiet) {
    const f = getFetch();
    if (!f || S.id !== id) return Promise.resolve();
    const my = ++S.seq;
    if (!quiet || S.st !== 'ok') S.st = 'loading';
    return f(url(id)).then(function (r) {
      if (!r.ok) return { fail: r.status };
      return r.json().then(function (d) { return { d: d || {} }; });
    }).catch(function () { return { fail: 0 }; }).then(function (x) {
      if (my !== S.seq || S.id !== id) return;
      if (x.d) { S.data = x.d; S.st = 'ok'; S.code = 0; }
      else { S.st = (x.fail === 401 || x.fail === 403) ? 'denied' : 'error'; S.code = x.fail; S.data = null; }
      notify();
    });
  };
  tc.refresh = function (id) { return tc.load(id, true); };

  function post(u, button, body) {
    const f = getFetch();
    if (!f) return Promise.resolve({ status: 0, body: null });
    return f(u, { method: 'POST', headers: tc.headers(button), body: JSON.stringify(body) })
      .then(function (r) { return r.json().catch(function () { return null; }).then(function (j) { return { status: r.status, body: j }; }); },
        function () { return { status: 0, body: null }; });
  }
  tc.save = function (id, body) { return post(url(id), tc.BTN.save, body); };
  tc.resetToEstimate = function (id, body) { return post(url(id) + '/reset', tc.BTN.reset, body); };

  // 응답 해석. 서버 문구(detail.message)를 그대로 쓴다. kind: saved | nochange | stale | field | error
  tc.outcome = function (x, op) {
    const s = x ? x.status : 0, d = x && x.body ? x.body.detail : null, p = errtext.parse(d);
    if (s === 201) return { kind: 'saved' };
    if (s === 200) return { kind: 'nochange', msg: tc.MSG.noChange };
    if (s === 409) return { kind: 'stale', code: p.code, msg: p.message || tc.MSG.reloaded };   // STALE·NO_MANUAL
    if (s === 400 || s === 422) {
      const f = d && typeof d === 'object' && !Array.isArray(d) ? d.field : '';
      const i = op === 'reset' && f === 'reason' ? 'ie-tc-rs-why' : tc.FIELD_ID[f];
      return { kind: 'field', msg: p.message || ie.errText(s, d), ids: i ? [i] : [] };
    }
    return { kind: 'error', msg: ie.errText(s, d) };
  };

  // ── 검사(서버 TermCycleRules와 같은 기준 — 서버 문구가 정본) ─────────────────
  tc.parseYears = function (s) { const v = t(s); return /^\d{1,2}$/.test(v) ? Number(v) : null; };
  // f = { years, reason }, o = { baseRev } → { errors:[{msg, ids}], need:[칸 이름], body|null }
  tc.check = function (f, o) {
    o = o || {};
    const y = t(f.years), reason = t(f.reason), errors = [], need = [];
    if (!y) need.push('협약 주기(년)');
    else { const n = tc.parseYears(y); if (n === null || n < tc.YEARS_MIN || n > tc.YEARS_MAX) errors.push({ msg: tc.MSG.years, ids: ['ie-tc-years'] }); }
    if (!reason) need.push('근거');
    else { const n = Array.from(reason).length; if (n > tc.REASON_MAX) errors.push({ msg: '근거는 ' + tc.REASON_MAX + '자까지 적을 수 있습니다(지금 ' + n + '자).', ids: ['ie-tc-reason'] }); }
    const body = errors.length || need.length ? null : { term_years: tc.parseYears(y), reason: reason, base_rev_no: Number(o.baseRev) || 0 };
    return { errors: errors, need: need, body: body };
  };
  tc.formOf = function (d) { const m = d && d.manual; return m ? { years: String(m.term_years), reason: String(m.reason || '') } : { years: '', reason: '' }; };
  tc.sameForm = function (a, b) { return t(a.years) === t(b.years) && t(a.reason) === t(b.reason); };

  // ── 표시(순수) ────────────────────────────────────────────────────────
  tc.estimateTip = function (est) {
    if (!est) return '';
    const rs = Array.isArray(est.rounds) ? est.rounds : [];
    return '금고 약정 회차: ' + rs.map(function (r) { return r.term_from + ' ~ ' + r.term_to + ' ' + r.years + '년'; }).join(', ') +
      ' · 평균 ' + est.avg_years + '년' + (est.round_count === 1 ? ' · 1회 기준' : '');
  };
  tc.manualTip = function (d) {
    const m = (d && d.manual) || {}, e = d && d.estimate;
    return '근거: ' + (m.reason || '') + (e && e.term_years != null ? ' · 지금 예측 ' + e.term_years + '년(' + tc.TAG + ')' : '');
  };
  // 값 한 줄(정보 줄·편집 창 공용). d = 서버 detail 응답.
  tc.valueHtml = function (d) {
    const y = d ? d.term_years : null;
    if (y == null || !d || d.source === 'none') return '<span class="pop-unk">미확인</span>';
    const v = mono(y + '년');
    if (d.is_estimated === true) {
      const tip = tc.estimateTip(d.estimate);
      return v + ' <span class="pt-chip est ai"' + (tip ? ' title="' + E(tip) + '"' : '') + '>' + E(tc.TAG) + (tip ? '<span class="sr-only">, ' + E(tip) + '</span>' : '') + '</span>' +
        (d.estimate && d.estimate.round_count === 1 ? ' <span class="db-why">1회 기준</span>' : '');
    }
    if (d.source === 'manual' && d.manual) {
      const tip = tc.manualTip(d);
      return v + ' <span class="db-why" title="' + E(tip) + '">직접 입력 · ' + E(d.manual.editor_name) + ' ' + mono(day(d.manual.saved_at)) + '<span class="sr-only">, ' + E(tip) + '</span></span>';
    }
    return v;   // record(기관 자료값) — 태그 없음
  };
  tc.rowHtml = function (d) { return '<dt>협약 주기</dt><dd>' + tc.valueHtml(d) + '</dd>'; };

  tc.histHtml = function (d, open) {
    const hs = d && Array.isArray(d.history) ? d.history : [];
    if (!hs.length) return '';
    const li = hs.map(function (h) {
      const was = h.prev_term_years == null ? '직접 값 없음' : h.prev_term_years + '년';
      const now = h.action_cd === 'RESET' ? '예측값으로 되돌림' : h.term_years + '년';
      return '<li>' + mono(day(h.saved_at)) + ' ' + E(h.editor_name) + ' · ' + E(was) + ' → ' + E(now) + (h.reason ? ' · 근거 ' + E(h.reason) : '') + '</li>';
    }).join('');
    return '<details class="tc-hist" id="ie-tc-hd"' + (open ? ' open' : '') + '><summary>수정 이력 ' + hs.length + '건 보기</summary><ul class="bk-hist-list">' + li + '</ul>' +
      (d.history_truncated ? '<p class="ie-note">오래된 기록은 보이지 않을 수 있습니다.</p>' : '') + '</details>';
  };

  // ── 변경 창 마크업 ────────────────────────────────────────────────────
  function lab(id, text, value, attr, cls) {
    return '<label class="ie-lab' + (cls ? ' ' + cls : '') + '"><span class="ie-lt" id="' + id + '-t">' + E(text) + '</span><input id="' + id + '" autocomplete="off" value="' + E(value) + '" ' + (attr || '') + '></label>';
  }
  tc.groupHtml = function () {
    return '<fieldset class="ie-fs" id="ie-term" tabindex="-1"><legend>협약 주기</legend><div class="ie-grid">' +
      '<div class="ie-wide" id="ie-tc-now"></div><div class="ie-wide" id="ie-tc-form" hidden></div>' +
      '<p class="ie-err" id="ie-term-err" role="alert"></p><p class="ie-ok" id="ie-term-ok" role="status"></p>' +
      '<div class="ie-wide" id="ie-tc-hist"></div></div></fieldset>';
  };
  tc.formHtml = function (d) {
    const f = tc.formOf(d);
    return '<div class="ie-grid">' +
      lab('ie-tc-years', '직접 입력 (년, 필수)', f.years, 'inputmode="numeric" maxlength="2" aria-required="true" placeholder="1~10"') +
      lab('ie-tc-reason', '근거 (필수)', f.reason, 'maxlength="100" aria-required="true" placeholder="예: 제2026-10호 공고문 확인"', 'ie-wide') +
      '<p class="ie-note" id="ie-tc-need"></p>' +
      '<div class="hc-confirmbox ie-cbox" id="ie-tc-rsbox" role="group" aria-labelledby="ie-tc-rs-t" hidden></div>' +
      '<div class="ie-row">' + (d && d.manual ? '<button type="button" id="ie-tc-reset">예측값으로 되돌리기</button>' : '') +
      '<button type="button" id="ie-tc-save" disabled>협약 주기 저장</button></div></div>';
  };
  tc.resetBoxHtml = function () {
    return '<p id="ie-tc-rs-t">직접 입력한 협약 주기를 지우고 ' + E(tc.TAG) + ' 값으로 되돌립니다. 지운 기록도 이력에 남습니다.</p>' +
      lab('ie-tc-rs-why', '근거 (선택)', '', 'maxlength="100"') +
      '<div class="ie-row"><button type="button" id="ie-tc-rs-yes">되돌리기</button><button type="button" id="ie-tc-rs-no">그대로 두기</button></div>';
  };

  // ctx = { wrap:#edit-fields, rec }. 반환 = { dirty(), click(e), input(e), teardown() }. instedit.js가 호출한다.
  tc.attach = function (ctx) {
    const wrap = ctx.wrap, id = String(ctx.rec && ctx.rec.institutionId || '');
    const C = { init: null, base: 0, busy: false, dead: false };
    const q = function (s) { return wrap.querySelector(s); };
    const setText = function (i, s) { const e = q('#' + i); if (e) e.textContent = s; };
    const val = function (i) { const e = q('#' + i); return e ? e.value : ''; };
    const data = function () { const v = tc.view(id); return v && v.st === 'ok' ? v.data : null; };
    const read = function () { return { years: val('ie-tc-years'), reason: val('ie-tc-reason') }; };
    const isDirty = function () { return !!C.init && !!q('#ie-tc-years') && !tc.sameForm(read(), C.init); };
    function clearMsg() {
      setText('ie-term-err', ''); setText('ie-term-ok', '');
      wrap.querySelectorAll('#ie-term [aria-invalid]').forEach(function (e) { e.removeAttribute('aria-invalid'); });
    }
    function showErr(e) {
      setText('ie-term-err', e.msg);
      (e.ids || []).forEach(function (i) { const el = q('#' + i); if (el) { el.setAttribute('aria-invalid', 'true'); el.setAttribute('aria-describedby', 'ie-term-err'); } });
      const f = e.ids && e.ids[0] ? q('#' + e.ids[0]) : null;
      if (f && f.focus) { f.focus(); if (root.dlg && root.dlg.shake) root.dlg.shake(f); }
    }
    function refreshForm() {
      const b = q('#ie-tc-save'); if (!b) return;
      const c = tc.check(read(), { baseRev: C.base }), dirty = isDirty();
      setText('ie-tc-need', dirty && c.need.length ? '저장하려면: ' + c.need.join(', ') : '');
      b.disabled = !dirty || c.need.length > 0 || C.busy;
      b.textContent = C.busy ? '저장 중…' : '협약 주기 저장';
    }
    function fill(d) {
      const box = q('#ie-tc-form'); if (!box) return;
      box.innerHTML = tc.formHtml(d); box.hidden = false;
      C.init = tc.formOf(d); C.base = Number(d.rev_no) || 0;
      refreshForm();
    }
    function paint() {
      if (C.dead) return;
      const now = q('#ie-tc-now'), box = q('#ie-tc-form'), hist = q('#ie-tc-hist');
      if (!now || !box) return;
      const v = tc.view(id);
      let h, d = null;
      if (!v) h = '<p class="ie-note">서버에 연결하면 협약 주기를 고칠 수 있습니다.</p>';
      else if (v.st === 'denied') h = '<p class="ie-note">협약 주기를 볼 권한이 없습니다.</p>';
      else if (v.st === 'error') h = '<p class="ie-note">협약 주기를 불러오지 못했습니다. <button type="button" id="ie-tc-retry">다시 불러오기</button></p>';
      else if (v.st !== 'ok') h = '<p class="ie-note" aria-busy="true">불러오는 중…</p>';
      else { d = v.data; h = '<p class="ie-tc-cur">현재 ' + tc.valueHtml(d) + '</p>' + (d.can_edit ? '' : '<p class="ie-note">' + tc.MSG.noEdit + '</p>'); }
      now.innerHTML = h;
      const hd = q('#ie-tc-hd');
      if (hist) hist.innerHTML = d ? tc.histHtml(d, !!(hd && hd.open)) : '';
      if (!d || !d.can_edit) { box.hidden = true; box.innerHTML = ''; C.init = null; return; }
      if (!C.init || (!isDirty() && C.base !== (Number(d.rev_no) || 0))) fill(d);   // 입력 중인 값은 덮어쓰지 않는다
    }
    function closeReset(focusBtn) {
      const box = q('#ie-tc-rsbox'); if (box) { box.innerHTML = ''; box.hidden = true; }
      if (focusBtn) { const b = q('#ie-tc-reset'); if (b && b.focus) b.focus(); }
    }
    function done(o, okText) {   // 저장·되돌리기 응답 뒤 공통 처리
      C.busy = false;
      if (o.kind === 'saved') C.init = null;   // 새 값으로 폼을 다시 채운다(paint)
      let rf = null;
      if (o.kind === 'saved' || o.kind === 'stale') rf = tc.refresh(id);
      if (rf) rf.then(function () {
        if (C.dead) return;
        const d = data();
        if (o.kind === 'stale' && d) C.base = Number(d.rev_no) || 0;   // 다시 저장하면 최신 위에 쌓인다(입력은 그대로)
        if (o.kind === 'saved') { const y = q('#ie-tc-years'); if (y && y.focus) y.focus(); }
      });
      if (C.dead) return;
      if (o.kind === 'saved') { setText('ie-term-ok', okText); return; }
      refreshForm();
      if (o.kind === 'nochange') { setText('ie-term-ok', o.msg); return; }
      if (o.kind === 'field') { showErr(o); return; }
      setText('ie-term-err', o.msg);   // stale·error — 최신 값은 위 '현재' 줄에 다시 보인다
    }
    function save() {
      if (C.busy) return;
      const c = tc.check(read(), { baseRev: C.base });
      clearMsg();
      if (c.errors.length) { showErr(c.errors[0]); return; }
      if (c.need.length) { refreshForm(); return; }
      C.busy = true; refreshForm();
      tc.save(id, c.body).then(function (x) { done(tc.outcome(x, 'save'), tc.MSG.saved); });
    }
    function doReset() {
      if (C.busy) return;
      const why = t(val('ie-tc-rs-why'));
      clearMsg();
      if (Array.from(why).length > tc.REASON_MAX) { showErr({ msg: '근거는 ' + tc.REASON_MAX + '자까지 적을 수 있습니다(지금 ' + Array.from(why).length + '자).', ids: ['ie-tc-rs-why'] }); return; }
      C.busy = true; refreshForm();
      const body = { base_rev_no: C.base }; if (why) body.reason = why;
      tc.resetToEstimate(id, body).then(function (x) { done(tc.outcome(x, 'reset'), tc.MSG.reset); });
    }

    const off = tc.onChange(paint);
    const ctl = {
      dirty: function () { return isDirty(); },
      input: function () { clearMsg(); refreshForm(); },
      click: function (e) {
        const b = e.target && e.target.closest ? e.target.closest('button') : null;
        if (!b || !b.closest('#ie-term')) return false;
        if (b.id === 'ie-tc-save') save();
        else if (b.id === 'ie-tc-reset') { const box = q('#ie-tc-rsbox'); if (box) { box.innerHTML = tc.resetBoxHtml(); box.hidden = false; const w = q('#ie-tc-rs-why'); if (w && w.focus) w.focus(); } }
        else if (b.id === 'ie-tc-rs-yes') doReset();
        else if (b.id === 'ie-tc-rs-no') closeReset(true);
        else if (b.id === 'ie-tc-retry') tc.load(id);
        return true;
      },
      teardown: function () { C.dead = true; off(); },
    };
    paint();
    return ctl;
  };

  if (hasReq) module.exports = tc; else root.termcycle = tc;
})(typeof self !== 'undefined' ? self : this);
