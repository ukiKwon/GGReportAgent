(function (root) {
  'use strict';
  // 공통 팝업 틀(.dlg) — 여는 순서·닫기·Esc·바깥 클릭·포커스·저장 안 한 내용 확인을 한 곳에서 맡는다.
  // 규격: 사용자 11-20 시안 4판(handoff/agents/history/2026-11-20_dlg_sian/sian.html),
  //       design-reviewer 2026-11-19_1946_a81b2ea2 · 2026-11-20_0949_a79603d8.
  //  - 닫기 = requestClose 하나: [닫기]·[취소]·Esc·바깥 클릭이 모두 여기로 온다.
  //  - 쓰는 창은 opts.isDirty()가 참이면 위쪽(.dlg-note)에 "닫으면 … 사라집니다 [버리고 닫기][계속 작성]"을 펼친다.
  //  - 팝업 위 팝업: 늦게 연 것이 위(z = 30 + 열린 순서), Esc는 맨 위 창에만.
  //  - 닫으면 열기 전 포커스로 돌아간다. 뒤 화면은 inert(키보드·마우스가 닿지 않음).
  // 순수 함수(zFor·mergeDescribedBy·removeDescribedBy)는 node 테스트용으로 따로 둔다.
  const dlg = {};

  dlg.Z_BASE = 30;
  dlg.DIRTY_TEXT = '닫으면 입력한 내용이 사라집니다.';

  // 열린 순서(0부터) → z-index. 지금 고정 층(.modal-overlay 30·#edit-modal 31)과 같은 대역이라 상한 38은 임시 —
  // 옛 팝업을 모두 옮긴 뒤 층 체계를 정리한다(qa 11-20 P3-1). 사용 계약: dlg 덮개는 body 직계, dlg 창 안에서 옛 팝업을 띄우지 않는다.
  dlg.zFor = function (depth) {
    const d = Math.max(0, Math.floor(Number(depth) || 0));
    return Math.min(dlg.Z_BASE + d, 38);
  };

  // aria-describedby 토큰 합치기·빼기 — 기존 연결을 덮어쓰지 않는다.
  function tokens(s) { return String(s == null ? '' : s).split(/\s+/).filter(Boolean); }
  dlg.mergeDescribedBy = function (existing, id) {
    const t = tokens(existing);
    if (id && t.indexOf(id) < 0) t.push(id);
    return t.join(' ');
  };
  dlg.removeDescribedBy = function (existing, id) {
    const t = tokens(existing).filter(function (x) { return x !== id; });
    return t.length ? t.join(' ') : null;
  };

  // 목적격 조사: 받침이 있으면 '을', 없으면 '를' — 칸 경고 문장 틀 '{칸 이름}을/를 적으세요.'(design 11-20)
  dlg.withObj = function (w) {
    const s = String(w == null ? '' : w);
    const c = s.charCodeAt(s.length - 1) - 0xAC00;
    return s + (c >= 0 && c < 11172 && c % 28 ? '을' : '를');
  };

  // ── DOM ───────────────────────────────────────────────────────────
  const stack = [];   // { overlay, opts, opener, inerted: [] }

  function entryOf(overlay) {
    for (let i = 0; i < stack.length; i += 1) if (stack[i].overlay === overlay) return stack[i];
    return null;
  }
  function top() { return stack.length ? stack[stack.length - 1] : null; }
  function boxOf(overlay) { return overlay.querySelector('.dlg') || overlay; }

  const FOCUSABLE = 'button:not([disabled]), [href], input:not([disabled]):not([type="hidden"]), ' +
    'select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';
  function focusables(box) {
    return Array.prototype.filter.call(box.querySelectorAll(FOCUSABLE), function (n) {
      return !n.hidden && n.offsetParent !== null;
    });
  }

  function setInert(overlay) {
    const out = [];
    const body = overlay.ownerDocument.body;
    Array.prototype.forEach.call(body.children, function (n) {
      if (n === overlay || n.contains(overlay) || n.inert) return;
      if (n.tagName === 'SCRIPT' || n.tagName === 'STYLE') return;
      n.inert = true; out.push(n);
    });
    return out;
  }

  // 열기. opts: { isDirty(): bool, dirtyText, onClose(), focus: Element,
  //   restoreFallback(): Element|null — 닫을 때 연 자리가 안 보이면(body·숨김·화면에서 빠짐) 대신 커서가 갈 곳 }
  dlg.open = function (overlay, opts) {
    if (!overlay) return;
    const o = opts || {};
    const old = entryOf(overlay);
    if (old) { old.opts = o; return; }   // 이미 열려 있으면 옵션만 갈아 끼운다
    const doc = overlay.ownerDocument;
    const e = { overlay: overlay, opts: o, opener: doc.activeElement, inerted: [] };
    // 늦게 뜬 창(로그인 뒤 경과 알림 등)이 이미 떠 있는 옛 팝업(.modal-overlay, 같은 30층·#edit-modal 31) 아래에 깔리지 않게
    // 보이는 덮개들보다 한 층 위로(qa 11-23 P2-1). 상한 38은 그대로.
    let z = dlg.zFor(stack.length);
    Array.prototype.forEach.call(doc.querySelectorAll ? doc.querySelectorAll('.modal-overlay') : [], function (ov) {
      if (ov === overlay || ov.style.display === 'none' || !ov.isConnected) return;
      const w = doc.defaultView;
      const cz = parseInt((w && w.getComputedStyle ? w.getComputedStyle(ov).zIndex : ov.style.zIndex), 10);
      if (!isNaN(cz) && cz >= z) z = Math.min(cz + 1, 38);
    });
    overlay.inert = false;   // 아래 창이 열릴 때 걸린 inert가 남아 있으면 누를 수 없는 창이 된다(qa P3-3)
    overlay.style.zIndex = String(z);
    overlay.style.display = '';
    e.inerted = setInert(overlay);
    stack.push(e);
    wireOnce(doc);
    const box = boxOf(overlay);
    const t = o.focus || box.querySelector('.dlg-t[tabindex]') || focusables(box)[0];
    if (t && t.focus) t.focus();
  };

  // 연 자리가 아직 화면에 있고 누를 수 있는가 — restoreFallback이 있을 때만 쓴다(body·documentElement는 '자리'가 아니다).
  function seen(n) {
    if (!n || !n.focus || !n.isConnected || n.disabled) return false;
    const d = n.ownerDocument;
    if (d && (n === d.body || n === d.documentElement)) return false;
    return n.getClientRects ? n.getClientRects().length > 0 : n.offsetParent !== null;   // position:fixed는 offsetParent가 null이라 getClientRects를 먼저 본다
  }

  // 바로 닫기(확인 없이). copts.restore === false면 커서를 되돌리지 않는다(다른 곳으로 이동하며 닫는 경우).
  dlg.close = function (overlay, copts) {
    const e = entryOf(overlay);
    if (!e) { if (overlay) overlay.style.display = 'none'; return; }
    hideConfirm(e);
    overlay.style.display = 'none';
    overlay.style.zIndex = '';
    stack.splice(stack.indexOf(e), 1);
    e.inerted.forEach(function (n) { n.inert = false; });
    if (typeof e.opts.onClose === 'function') { try { e.opts.onClose(); } catch (err) { /* 닫기는 막지 않는다 */ } }
    if (copts && copts.restore === false) return;
    const fb = e.opts.restoreFallback;
    if (typeof fb === 'function') {   // 연 자리가 안 보이면 대신 갈 곳으로
      const doc = overlay.ownerDocument;
      if (seen(e.opener)) { e.opener.focus(); if (doc.activeElement === e.opener) return; }   // focus가 조용히 실패하면(숨은 부모·inert) 대신 갈 곳으로(qa P3-1)
      let t = null;
      try { t = fb(); } catch (err) { t = null; }
      if (t && t.focus && t.isConnected) t.focus();
      return;
    }
    if (e.opener && e.opener.focus && e.opener.isConnected) e.opener.focus();   // fallback이 없는 기존 창은 그대로
  };

  // [닫기]·[취소]·Esc·바깥 클릭이 부르는 하나의 닫기.
  dlg.requestClose = function (overlay) {
    const e = entryOf(overlay);
    if (!e) return;
    if (e.cf) return;   // 확인 상자가 이미 열려 있음
    let dirty = false;
    try { dirty = typeof e.opts.isDirty === 'function' && !!e.opts.isDirty(); } catch (err) { dirty = false; }
    if (dirty) showConfirm(e); else dlg.close(overlay);
  };

  // 확인 없이 전부 닫는다(로그아웃·화면 초기화용, 위에서부터). app.resetScreens가 부른다(qa 11-20 P2-2).
  dlg.closeAll = function () {
    while (stack.length) dlg.close(stack[stack.length - 1].overlay);
  };

  // 저장·보내기 중 단추 잠금/풀기는 이것으로 — 확인 상자가 열려 있으면 상자를 접을 때 적용된다.
  dlg.setDisabled = function (btn, v) {
    if (!btn) return;
    if (btn.dataset && btn.dataset.dlgWas !== undefined) btn.dataset.dlgWas = v ? '1' : '0';
    else btn.disabled = !!v;
  };
  function confirmingFor(node) {
    for (let x = node; x; x = x.parentNode) { const e = entryOf(x); if (e) return !!e.cf; }
    return false;
  }

  dlg.isOpen = function (overlay) { return !!entryOf(overlay); };
  dlg.depth = function () { return stack.length; };

  function showConfirm(e) {
    const box = boxOf(e.overlay);
    const doc = e.overlay.ownerDocument;
    let note = box.querySelector('.dlg-note');
    if (!note) {
      note = doc.createElement('div'); note.className = 'dlg-note';
      const bar = box.querySelector('.dlg-bar');
      if (bar && bar.nextSibling) box.insertBefore(note, bar.nextSibling); else box.appendChild(note);
    }
    const cf = doc.createElement('div');
    cf.className = 'dlg-cf'; cf.setAttribute('role', 'group');
    const p = doc.createElement('p'); p.textContent = e.opts.dirtyText || dlg.DIRTY_TEXT;
    p.id = (e.overlay.id || 'dlg') + '-cf-t'; cf.setAttribute('aria-labelledby', p.id);
    const row = doc.createElement('div'); row.className = 'dlg-cf-row';
    const drop = doc.createElement('button'); drop.type = 'button'; drop.className = 'dlg-danger'; drop.textContent = '버리고 닫기';
    const keep = doc.createElement('button'); keep.type = 'button'; keep.className = 'dlg-go'; keep.textContent = '계속 작성';
    drop.addEventListener('click', function () { dlg.close(e.overlay); });
    keep.addEventListener('click', function () { hideConfirm(e, true); });
    row.appendChild(drop); row.appendChild(keep); cf.appendChild(p); cf.appendChild(row);
    note.insertBefore(cf, note.firstChild);
    e.cfReturn = doc.activeElement;   // [계속 작성] 뒤 돌아갈 자리(qa P3-3)
    // 확인 상자가 열린 동안 머리·발 단추는 막는다(규격 7-7). 원래 상태는 data-dlg-was에 두고, 그동안 저장·보내기 응답이
    // 단추를 풀려 하면 dlg.setDisabled가 그 기록만 바꾼다 — 상자를 접을 때 그 상태로 돌아간다(qa 11-20 2단계 P2-1).
    e.locked = Array.prototype.slice.call(box.querySelectorAll('.dlg-acts button, .dlg-foot button'));
    e.locked.forEach(function (b) { b.dataset.dlgWas = b.disabled ? '1' : '0'; b.disabled = true; });
    e.cf = cf;
    keep.focus();
  }

  function hideConfirm(e, refocus) {
    if (!e.cf) return;
    e.cf.remove(); e.cf = null;
    (e.locked || []).forEach(function (b) { b.disabled = b.dataset.dlgWas === '1'; delete b.dataset.dlgWas; });
    e.locked = null;
    const back = e.cfReturn; e.cfReturn = null;
    if (refocus) {
      const box = boxOf(e.overlay);
      const t = (back && box.contains(back) && !back.disabled) ? back
        : (box.querySelector('.dlg-body input, .dlg-body select, .dlg-body textarea') || focusables(box)[0]);
      if (t && t.focus) t.focus();
    }
  }

  let wired = false;
  function wireOnce(doc) {
    if (wired) return; wired = true;
    doc.addEventListener('keydown', function (ev) {
      const e = top();
      if (!e) return;
      if (ev.isComposing) return;   // 한글 조합 중 Esc는 조합 취소일 뿐(qa P3-4)
      if (ev.key === 'Escape') {
        ev.preventDefault(); ev.stopPropagation();
        if (e.cf) hideConfirm(e, true); else dlg.requestClose(e.overlay);
        return;
      }
      if (ev.key === 'Tab') {   // 포커스는 맨 위 창 안에서만 돈다
        const list = focusables(boxOf(e.overlay));
        if (!list.length) { ev.preventDefault(); return; }
        const first = list[0], last = list[list.length - 1];
        const a = doc.activeElement;
        if (ev.shiftKey && (a === first || !boxOf(e.overlay).contains(a))) { ev.preventDefault(); last.focus(); }
        else if (!ev.shiftKey && (a === last || !boxOf(e.overlay).contains(a))) { ev.preventDefault(); first.focus(); }
      }
    }, true);
    // 바깥(덮개) 클릭 — 누른 곳과 뗀 곳이 모두 덮개일 때만. 본문 글을 끌어 선택하다 덮개에서 놓으면 닫지 않는다(qa P2-1).
    let downOn = null;
    doc.addEventListener('mousedown', function (ev) { downOn = ev.target; }, true);
    doc.addEventListener('click', function (ev) {
      const e = top();
      const down = downOn; downOn = null;
      if (e && ev.target === e.overlay && down === e.overlay) dlg.requestClose(e.overlay);
    });
  }

  // ── 칸 경고 ─────────────────────────────────────────────────────────
  // 빠진 칸·잘못된 칸에 빨간 테두리 + 칸 바로 아래 한 줄. opts.focus면 그 칸으로 커서를 옮긴다.
  dlg.invalid = function (field, msg, opts) {
    if (!field) return;
    const o = opts || {};
    const doc = field.ownerDocument;
    // id 없는 칸도 처음 만든 경고 줄 id를 기억해 다시 쓴다 — 두 번 불러도 줄은 하나(qa P2-4).
    if (!field.dataset.dlgErr) field.dataset.dlgErr = (field.id || ('dlg-f' + Math.random().toString(36).slice(2, 8))) + '-ferr';
    const id = field.dataset.dlgErr;
    let p = doc.getElementById(id);
    if (!p) {
      p = doc.createElement('p'); p.className = 'dlg-ferr'; p.id = id;
      field.insertAdjacentElement('afterend', p);
    }
    p.textContent = msg || '';
    field.setAttribute('aria-invalid', 'true');
    field.setAttribute('aria-describedby', dlg.mergeDescribedBy(field.getAttribute('aria-describedby'), id));
    if (!field.dataset.dlgClear) {
      field.dataset.dlgClear = '1';
      const clear = function () { dlg.clearInvalid(field); };
      field.addEventListener('input', clear); field.addEventListener('change', clear);
    }
    if (o.focus) {   // 실제로 focus()를 실행했을 때만 흔든다(DESIGN 입력 오류 흔들기). opts.shake === false면 서버 응답 같은 칸 오류라 커서만(qa F4)
      if (o.shake === false) { if (field.focus && !confirmingFor(field)) { field.focus(); if (field.scrollIntoView) field.scrollIntoView({ block: 'nearest' }); } }
      else focusAndShake(field);
    }
  };

  dlg.clearInvalid = function (field) {
    if (!field || field.getAttribute('aria-invalid') !== 'true') return;
    const doc = field.ownerDocument;
    const p = field.dataset.dlgErr ? doc.getElementById(field.dataset.dlgErr) : null;
    field.removeAttribute('aria-invalid');
    if (p) {
      const left = dlg.removeDescribedBy(field.getAttribute('aria-describedby'), p.id);
      if (left) field.setAttribute('aria-describedby', left); else field.removeAttribute('aria-describedby');
      p.remove();
    }
  };

  // ── 입력 오류 흔들기(사용자 12-15, design-reviewer 12-14) ───────────────────────
  // 제출을 눌러 커서를 옮긴 첫 오류 칸 하나만 한 번 흔든다(translateX 4px·320ms, CSS .is-shake).
  // 묶음 칸(라디오·체크 묶음)은 묶음 틀을 흔든다. 팝업·단추·띠·표 행은 흔들지 않는다.
  // .tsel·.evs-dline은 오류 줄(.dlg-ferr)이 그 틀 안에 들어가 같이 흔들리므로 뺀다 — 칸 하나(select·date)만 흔든다(qa F3).
  const SHAKE_GROUP = '.evs-depts, [role="radiogroup"], fieldset.ie-radio';
  const shaking = new WeakSet();   // 흔드는 중(400ms, 감소 설정 650ms)에는 다시 시작하지 않는다
  dlg.SHAKE_MS = 400; dlg.SHAKE_MS_REDUCED = 650;
  dlg.shakeTarget = function (el) {
    if (!el) return null;
    const g = el.closest ? el.closest(SHAKE_GROUP) : null;
    return g || el;
  };
  // → true: 흔들기를 시작함. 클래스는 rAF로 붙이고 타이머로 뗀다(animationend에 기대지 않는다 — 애니메이션이 없는 환경에서 클래스가 남지 않게).
  dlg.shake = function (el) {
    const t = dlg.shakeTarget(el);
    if (!t || !t.classList || !t.classList.add || !t.classList.remove) return false;
    if (shaking.has(t)) return false;
    shaking.add(t);
    const doc = t.ownerDocument, win = (doc && doc.defaultView) || globalThis;
    const reduce = !!(win.matchMedia && win.matchMedia('(prefers-reduced-motion: reduce)').matches);
    t.classList.remove('is-shake'); void t.offsetWidth;   // 다시 재생하려면 뺐다가 reflow 뒤에 붙인다
    if (win.requestAnimationFrame) win.requestAnimationFrame(function () { t.classList.add('is-shake'); });
    else win.setTimeout(function () { t.classList.add('is-shake'); }, 16);
    win.setTimeout(function () { t.classList.remove('is-shake'); shaking.delete(t); }, reduce ? dlg.SHAKE_MS_REDUCED : dlg.SHAKE_MS);
    return true;
  };
  function focusAndShake(field) {
    if (!field || !field.focus || confirmingFor(field)) return false;   // 닫기 확인 상자가 떠 있으면 [계속 작성]에서 커서를 뺏지 않는다
    field.focus();
    if (field.scrollIntoView) field.scrollIntoView({ block: 'nearest' });
    dlg.shake(field);   // 순서: 문구 → aria-invalid·describedby(호출한 쪽에서 끝남) → 포커스 → 흔들기
    return true;
  }

  // 문구를 칸 아래 줄(.dlg-ferr)로 만들지 않고 화면의 기존 문장 자리(띠)에 두는 화면용 — 칸 표시(aria-invalid·describedby)와 포커스·흔들기만 맡는다.
  // opts: { by: 문장 요소 id, focus }. 칸을 고치면(input·change) 표시를 걷고, 그 문장 요소를 가리키는 틀린 칸이 더 없으면 문장도 비운다.
  dlg.flag = function (field, opts) {
    if (!field) return;
    const o = opts || {};
    field.setAttribute('aria-invalid', 'true');
    if (o.by) {
      field.dataset.dlgBy = o.by;
      field.setAttribute('aria-describedby', dlg.mergeDescribedBy(field.getAttribute('aria-describedby'), o.by));
    }
    if (!field.dataset.dlgFlagClr) {
      field.dataset.dlgFlagClr = '1';
      const clear = function () { dlg.unflag(field); };
      field.addEventListener('input', clear); field.addEventListener('change', clear);
    }
    if (o.focus) focusAndShake(field);
  };
  dlg.unflag = function (field) {
    if (!field || field.getAttribute('aria-invalid') !== 'true') return;
    const by = field.dataset.dlgBy;
    field.removeAttribute('aria-invalid');
    if (!by) return;
    const left = dlg.removeDescribedBy(field.getAttribute('aria-describedby'), by);
    if (left) field.setAttribute('aria-describedby', left); else field.removeAttribute('aria-describedby');
    const doc = field.ownerDocument, msg = doc.getElementById(by);
    if (msg && doc.querySelector && !doc.querySelector('[aria-invalid="true"][data-dlg-by="' + by + '"]')) msg.textContent = '';
  };

  // 날짜 칸 상태: 'bad' = 연·월·일 일부만 적음(validity.badInput — 이때 value 는 빈 값), 'empty' = 빈 칸, '' = 정상(꺼진 칸 포함).
  // 필수 칸은 'bad'·'empty' 모두 오류, 비워도 되는 칸은 'bad'만 오류(비우기와 적다 만 것을 구분한다).
  dlg.dateState = function (el) {
    if (!el || el.disabled) return '';
    if (el.validity && el.validity.badInput) return 'bad';
    return String(el.value == null ? '' : el.value).trim() === '' ? 'empty' : '';
  };
  dlg.dateBadMsg = function (label) { return dlg.withObj(label) + ' 연·월·일까지 모두 입력하세요.'; };

  // ── 확인 창(dlg.confirm) · 화면 상태 줄(dlg.line) — alert()/confirm() 대체(11-23) ──────────
  // dlg.confirm(opts) → Promise<boolean>. 되돌리기 어려운 확인(결재 제출·반려·첨부 삭제)용.
  // opts: { title, text('\n' 줄바꿈 가능), rows: [[항목, 값|null, {mono?, emptyText?}], …](질문 위 키-값 표), go: '실행 동사', cancel: '취소', danger: bool, focusGo: bool, goFirst: bool(실행을 왼쪽에), doc }
  // [취소][실행] 순서(쓰는 창 [취소][저장]과 같게, Q-2026-11-19-82), 첫 포커스는 안전한 쪽([취소]). Esc·바깥 클릭·[취소]는 false. .dlg 알림 마크업 하나를 body에 만들어 재사용한다.
  function buildConfirm(doc) {
    const mk = function (tag, cls) { const n = doc.createElement(tag); if (cls) n.className = cls; return n; };
    const ov = mk('div', 'modal-overlay'); ov.id = 'dlg-confirm'; ov.style.display = 'none';
    const box = mk('div', 'dlg');
    box.setAttribute('role', 'dialog'); box.setAttribute('aria-modal', 'true');
    box.setAttribute('aria-labelledby', 'dlg-confirm-t'); box.setAttribute('aria-describedby', 'dlg-confirm-m');
    const bar = mk('header', 'dlg-bar'); const h = mk('h2', 'dlg-t'); h.id = 'dlg-confirm-t'; h.setAttribute('tabindex', '-1');
    bar.appendChild(h);
    const body = mk('div', 'dlg-body');
    const kv = mk('table', 'dlg-kv'); kv.id = 'dlg-confirm-kv'; kv.hidden = true;   // opts.rows 키-값 표(없으면 숨김)
    const kvBody = mk('tbody'); kv.appendChild(kvBody); body.appendChild(kv);
    const p = mk('p'); p.id = 'dlg-confirm-m'; body.appendChild(p);
    const foot = mk('footer', 'dlg-foot');
    const go = mk('button', 'dlg-go'); go.type = 'button';
    const cancel = mk('button'); cancel.type = 'button';
    foot.appendChild(cancel); foot.appendChild(go);
    box.appendChild(bar); box.appendChild(body); box.appendChild(foot); ov.appendChild(box);
    doc.body.appendChild(ov);
    const st = { title: h, msg: p, kv: kv, kvBody: kvBody, box: box, go: go, cancel: cancel, resolve: null, result: false };
    go.addEventListener('click', function () { st.result = true; dlg.close(ov); });
    cancel.addEventListener('click', function () { dlg.requestClose(ov); });
    ov.dlgState = st;
    return ov;
  }

  dlg.confirm = function (opts) {
    const o = opts || {};
    const doc = o.doc || (typeof document !== 'undefined' ? document : null);
    if (!doc) return Promise.resolve(false);
    const ov = doc.getElementById('dlg-confirm') || buildConfirm(doc);
    const st = ov.dlgState;
    if (entryOf(ov)) dlg.close(ov, { restore: false });   // 이미 떠 있으면 앞 물음은 false로 끝낸다
    st.title.textContent = o.title || '확인';
    st.msg.textContent = o.text || '';
    // 키-값 표: 매번 비우고 rows가 있을 때만 다시 채운다(textContent만 쓴다, innerHTML 금지)
    while (st.kvBody.firstChild) st.kvBody.firstChild.remove();
    const rows = Array.isArray(o.rows) ? o.rows : [];
    rows.forEach(function (r) {
      const opt = r[2] || {};
      const tr = doc.createElement('tr');
      const th = doc.createElement('th'); th.setAttribute('scope', 'row'); th.textContent = r[0] == null ? '' : String(r[0]);
      const td = doc.createElement('td'); if (opt.mono) td.className = 'm';
      const v = r[1] == null ? '' : String(r[1]);
      if (v !== '') td.textContent = v;
      else if (opt.emptyText) { const s = doc.createElement('span'); s.className = 'none'; s.textContent = opt.emptyText; td.appendChild(s); }
      else {
        const s = doc.createElement('span'); s.className = 'none'; s.setAttribute('aria-hidden', 'true'); s.textContent = '—';
        const sr = doc.createElement('span'); sr.className = 'sr-only'; sr.textContent = '없음';
        td.appendChild(s); td.appendChild(sr);
      }
      tr.appendChild(th); tr.appendChild(td); st.kvBody.appendChild(tr);
    });
    st.kv.hidden = rows.length === 0;
    st.msg.className = rows.length ? 'has-kv' : '';
    st.box.setAttribute('aria-describedby', rows.length ? 'dlg-confirm-kv dlg-confirm-m' : 'dlg-confirm-m');
    st.go.textContent = o.go || '확인';
    st.go.className = o.danger ? 'dlg-danger' : 'dlg-go';
    st.cancel.textContent = o.cancel || '취소';
    const ft = st.go.parentNode;   // goFirst: 실행 단추를 왼쪽에(기본은 [취소][실행], 첫 포커스는 늘 [취소])
    if (ft) ft.insertBefore(o.goFirst ? st.go : st.cancel, o.goFirst ? st.cancel : st.go);
    return new Promise(function (resolve) {
      st.resolve = resolve; st.result = false;
      dlg.open(ov, {
        focus: o.focusGo ? st.go : st.cancel,
        onClose: function () {
          const r = st.resolve; const v = st.result;
          st.resolve = null; st.result = false;
          if (r) r(v);
        }
      });
    });
  };

  // 화면 상태 줄 한 줄: 오류는 role=alert + .st-err(빨강), 성공·안내는 role=status. 빈 글이면 줄이 접힌다(:empty).
  dlg.line = function (node, text, isErr) {
    if (!node) return;
    node.setAttribute('role', text && isErr ? 'alert' : 'status');   // 역할을 글보다 먼저 — 화면 낭독기가 오류를 놓치지 않게(design 11-23)
    const c = String(node.className || '').split(/\s+/).filter(function (x) { return x && x !== 'st-err'; });
    if (text && isErr) c.push('st-err');
    node.className = c.join(' ');
    node.textContent = text || '';
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = dlg;
  else root.dlg = dlg;
})(typeof self !== 'undefined' ? self : this);
