(function (root) {
  'use strict';
  // 스켈레톤 로딩 부품 — DESIGN '스켈레톤 로딩'(사용자 12-15), 규격 handoff/agents/design-reviewer/2026-12-14_2351_adc6ace5.md. tblempty.js와 나란히.
  // 앞 절반은 순수 문자열 조립(node 시험 대상), 뒤 절반은 DOM 도우미·표시 시점 제어(없는 요소는 조용히 건너뛴다).
  const skel = {};
  const MAP = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return MAP[c]; }); }

  skel.MULT = [1, 0.78, 0.9, 0.66, 0.84, 0.72];   // 줄 순서 배수 — 무작위 금지(다시 그려도 같은 모양)
  skel.DELAY_MS = 150;      // 범위·탭 전환에서 스켈레톤이 보이기 시작하는 시간
  skel.SLOW_MS = 8000;      // 이 시간이 넘으면 상단 띠
  skel.TIMEOUT_MS = 30000;  // 목록 GET 시간 제한(넘으면 기존 오류 상태로)
  skel.SLOW_HTML = '<div data-sk-slow="1"><div class="gd-band" role="status"><span class="gd-t"><b>응답 대기</b> — 서버 응답이 늦습니다.</span></div></div>';

  // 폭: 숫자(0~1)는 열 기준 폭 × 줄 순서 배수 → '%', 문자열('56px')은 고정 폭 그대로
  skel.width = function (w, i) {
    if (typeof w === 'number') {
      const k = skel.MULT[(((Number(i) || 0) % 6) + 6) % 6];
      return Math.max(1, Math.round(w * k * 100)) + '%';
    }
    return String(w);
  };
  skel.line = function (w, i) { return '<span class="sk-line" style="width:' + esc(skel.width(w, i)) + '"></span>'; };
  skel.chip = function (w, h) {
    return '<span class="sk-chip" style="width:' + esc(typeof w === 'number' ? w + 'px' : w) + (h ? ';height:' + esc(h) + 'px' : '') + '"></span>';
  };
  skel.fig = function () { return '<span class="sk-fig"></span>'; };

  // 열 정의 col = { kind:'line'|'chip'|'fig'|'none', w:0.64|'56px', align:'l'|'c'|'r', th:true(행 머리 칸), cls:'진짜 칸과 같은 td 클래스' }
  // lines:[w1,w2] = 한 칸에 막대(또는 kind:'chip'이면 칩)를 세로로 쌓는다(실제 칸이 두 줄일 때 행 높이를 맞춘다)
  skel.part = function (col, i) {
    if (col.kind === 'none') return '';
    if (Array.isArray(col.lines) && col.lines.length) {
      return '<span class="sk-stack">' + col.lines.map(function (w) {
        return col.kind === 'chip' ? skel.chip(w, col.h) : skel.line(w, i);
      }).join('') + '</span>';
    }
    if (col.kind === 'chip') return skel.chip(col.w == null ? 56 : col.w, col.h);
    if (col.kind === 'fig') return skel.fig();
    return skel.line(col.w == null ? 0.6 : col.w, i);
  };
  skel.cell = function (col, i) {
    const tag = col.th ? 'th' : 'td';
    const al = col.align === 'l' ? 'left' : col.align === 'r' ? 'right' : col.align === 'c' ? 'center' : '';
    return '<' + tag + (col.th ? ' scope="row"' : '') + (col.cls ? ' class="' + esc(col.cls) + '"' : '') + (al ? ' style="text-align:' + al + '"' : '') + '>' + skel.part(col, i) + '</' + tag + '>';
  };
  // 표 몸통 — thead는 호출하는 쪽이 진짜로 그린다. colspan 없음(열 경계가 보여야 표로 읽힌다).
  skel.rowsHtml = function (cols, n) {
    let h = '';
    for (let i = 0; i < n; i += 1) h += '<tr class="sk-row">' + cols.map(function (c) { return skel.cell(c, i); }).join('') + '</tr>';
    return '<tbody class="sk-rows" aria-hidden="true">' + h + '</tbody>';
  };
  // 목록 — o = { listTag:'div'|'ul', itemTag:'div'|'li'|'span', itemCls:'진짜 항목 클래스' }, inner(i) = 항목 안 HTML
  skel.listHtml = function (n, o, inner) {
    o = o || {};
    const lt = o.listTag || 'div', it = o.itemTag || 'div';
    let h = '';
    for (let i = 0; i < n; i += 1) h += '<' + it + ' class="sk-item' + (o.itemCls ? ' ' + esc(o.itemCls) : '') + '">' + (inner ? inner(i) : '') + '</' + it + '>';
    return '<' + lt + ' class="sk-list" aria-hidden="true">' + h + '</' + lt + '>';
  };
  // 키-값 상세 절 — 이름표는 진짜 글자, 값 칸만 막대. <tr>만 돌려준다(tbody·table은 호출 쪽)
  skel.kvRows = function (labels, o) {
    const w = o && o.w != null ? o.w : 0.6;
    return labels.map(function (l, i) { return '<tr><th scope="row">' + esc(l) + '</th><td aria-hidden="true">' + skel.line(w, i) + '</td></tr>'; }).join('');
  };
  // 칩 줄(예: 팀원 칩) — widths 예: [64, 56, 72], 간격은 CSS .sk-chips(6px)
  skel.chipsHtml = function (widths) {
    return '<span class="sk-chips" aria-hidden="true">' + widths.map(function (w) { return skel.chip(w); }).join('') + '</span>';
  };
  // 요약 칸(.hb-k·.pt-k) 값·보조 자리. 이름표 .l은 호출 쪽이 진짜 글자로 둔다
  skel.bandV = function () { return '<span class="v" aria-hidden="true">' + skel.fig() + '</span>'; };
  skel.bandS = function (i) { return '<span class="s" aria-hidden="true">' + skel.line(0.7, i) + '</span>'; };

  // 스크린리더 문구 — '{대상}을/를 불러오는 중입니다.'
  function josa(s) {
    const c = String(s || '').charCodeAt(String(s || '').length - 1);
    if (c < 0xAC00 || c > 0xD7A3) return '를';
    return (c - 0xAC00) % 28 === 0 ? '를' : '을';
  }
  skel.srText = function (target) { return target + josa(target) + ' 불러오는 중입니다.'; };
  skel.srHtml = function (target) { return '<p class="sr-only" data-sk-sr>' + esc(skel.srText(target)) + '</p>'; };

  // ── DOM 도우미 ──────────────────────────────────────────────
  // 틀(frame)에 aria-busy를 달고, 틀 바로 앞에 p[data-sk-sr] 하나를 둔다(busy && text일 때만, 끝나면 뗀다).
  skel.sync = function (frame, busy, text) {
    if (!frame || typeof frame.setAttribute !== 'function') return;
    frame.setAttribute('aria-busy', busy ? 'true' : 'false');
    const prev = frame.previousElementSibling;
    const has = !!(prev && typeof prev.hasAttribute === 'function' && prev.hasAttribute('data-sk-sr'));
    const want = !!(busy && text);
    if (want && !has) { if (frame.parentNode && typeof frame.insertAdjacentHTML === 'function') frame.insertAdjacentHTML('beforebegin', skel.srHtml(text)); }
    else if (!want && has && prev.parentNode) prev.parentNode.removeChild(prev);
  };
  // 8초 띠 — 앵커(틀) 바로 앞(sr 문구가 있으면 그 앞)에 넣고 뗀다. 화면당 하나.
  skel.slowBand = function (anchor, on) {
    if (!anchor || typeof anchor.insertAdjacentHTML !== 'function' || !anchor.parentNode) return;
    let at = anchor;
    const p0 = anchor.previousElementSibling;
    if (p0 && typeof p0.hasAttribute === 'function' && p0.hasAttribute('data-sk-sr')) at = p0;
    const prev = at.previousElementSibling;
    const has = !!(prev && typeof prev.hasAttribute === 'function' && prev.hasAttribute('data-sk-slow'));
    if (on && !has) at.insertAdjacentHTML('beforebegin', skel.SLOW_HTML);
    else if (!on && has && prev.parentNode) prev.parentNode.removeChild(prev);
  };

  // 표시 시점 제어. o = { busy(on), show(), slow(on), setT, clearT }
  //   start('first') = 바로 show() · start('switch') = 150ms 넘으면 show() · start('refresh') = show() 안 함(옛 값 + busy만)
  //   end() = 타이머 정리, busy(false)·slow(false). 끝 상태는 호출 쪽이 몸통을 통째로 갈아 끼운다. 돌려주는 값 = 스켈레톤이 보였나.
  skel.gate = function (o) {
    const set = o.setT || setTimeout, clr = o.clearT || clearTimeout;
    let tDelay = null, tSlow = null, shown = false, active = false;
    function arm(fn, ms) { const t = set(fn, ms); if (t && t.unref) t.unref(); return t; }
    function stop() { if (tDelay) clr(tDelay); if (tSlow) clr(tSlow); tDelay = tSlow = null; }
    return {
      start: function (mode) {
        stop(); active = true; shown = false;
        if (o.busy) o.busy(true);
        if (mode === 'first') { shown = true; if (o.show) o.show(); }
        else if (mode === 'switch') tDelay = arm(function () { tDelay = null; if (active) { shown = true; if (o.show) o.show(); } }, skel.DELAY_MS);
        tSlow = arm(function () { tSlow = null; if (active && o.slow) o.slow(true); }, skel.SLOW_MS);
      },
      end: function () {
        stop();
        const was = shown; active = false; shown = false;
        if (o.busy) o.busy(false);
        if (o.slow) o.slow(false);
        return was;
      },
      isActive: function () { return active; },
      isShown: function () { return shown; },
    };
  };

  // ── 시간 제한 GET ───────────────────────────────────────────
  // 브라우저에서만 AbortController로 ms(기본 30초) 뒤 끊는다 → 각 화면의 기존 catch(오류 상태)로 간다. 헤더가 오면 타이머를 푼다.
  // node(시험)에서는 호출자가 쓰던 모양 그대로 fetch(url[, init])만 부른다(가짜 fetch가 보는 인자를 바꾸지 않는다).
  skel.timedFetch = function (f, url, init, ms) {
    const browser = typeof root.document !== 'undefined' && typeof AbortController === 'function';
    if (!browser || (init && init.signal)) return init ? f(url, init) : f(url);
    const c = new AbortController(), t = setTimeout(function () { c.abort(); }, ms || skel.TIMEOUT_MS);
    return f(url, Object.assign({}, init || {}, { signal: c.signal })).then(function (r) { clearTimeout(t); return r; }, function (e) { clearTimeout(t); throw e; });
  };
  skel.get = function (url, init, ms) {
    return skel.timedFetch(function (u, i) { return i === undefined ? fetch(u) : fetch(u, i); }, url, init, ms);
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = skel;
  else root.skel = skel;
})(typeof self !== 'undefined' ? self : this);
