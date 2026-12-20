(function (root) {
  'use strict';
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const esc = logic.esc;
  const sm = {};
  // 화면 글은 하나뿐(사용자 12-20): [AI 추정]은 뉴스 검색을 포함한 판단이므로 [뉴스 검색]을 따로 두지 않는다. 옛 표시는 모두 [AI 추정](파랑)으로 그린다.
  sm.TAGS = { ai: { text: 'AI 추정', cls: 'tg-ai' } };
  const TOKEN_SRC = 'AI 추정·뉴스 기사|뉴스 검색|검색 추정|뉴스 기사|AI 추정|AI 추측';   // 옛 표시(12-16 이전 자료·12-18 노랑 칩)도 읽는다
  const RE = new RegExp('\\[(' + TOKEN_SRC + ')\\]|(https?:\\/\\/[^\\s<>"\'　가-힣]+)', 'g');
  const HAS_TAG = new RegExp('\\[(' + TOKEN_SRC + ')\\]');
  const ONLY_GAP = /^[\s·,\/]*$/;   // 칩과 칩 사이가 공백·구분점뿐이면 겹친 것 — 칩 하나만
  sm.tagHtml = function (kind) { const t = sm.TAGS[kind] || sm.TAGS.ai; return '<span class="tg ' + t.cls + '">' + esc(t.text) + '</span>'; };
  sm.hostOf = function (u) { const m = /^https?:\/\/([^\/?#:]+)/i.exec(u); return m ? m[1].replace(/^www\./, '') : u; };
  // 요청 3: 주소는 링크가 아니라 [복사] 단추. 마우스를 올리면 title로 주소 미리보기만, 누르거나 Enter면 복사.
  // kind = 읽어 주는 이름(기본 '기사'). 출처 링크는 srcBtnHtml 로 '출처'.
  // labelHtml(선택) = 호출 쪽이 이미 esc 한 단추 글(날짜 묶음 같은 안쪽 마크업용). 있으면 label 대신 그대로 넣는다.
  sm.copyBtnHtml = function (url, label, kind, labelHtml) {
    // 읽어 주는 이름: '<보이는 글>, 주소 복사'(긴 주소 전체는 읽지 않는다 — 주소는 title 에만). 보이는 글이 이미 '주소 복사'로 끝나면 그대로.
    const vis = String(label || sm.hostOf(url)), aria = /주소 복사$/.test(vis) ? vis : vis + ', 주소 복사';
    return '<button type="button" class="src-url" data-copy-url="' + esc(url) + '" title="' + esc(url) + '" aria-label="' + esc(aria) + '">' + (labelHtml || esc(vis)) + '</button>';
  };
  // 12-18 후속: 근거 확인용 외부 링크(출처 보기·공고 원문·기관 근거 등)도 열지 않고 클릭 복사. 호출 쪽은 safeHttpUrl 을 통과한 주소만 넘긴다.
  sm.srcBtnHtml = function (url, label, labelHtml) { return sm.copyBtnHtml(url, label, '출처', labelHtml); };
  // 한 줄 글 → HTML. 모든 조각 esc. 태그 표시가 있는 글에서만 http(s) 주소를 복사 단추로 바꾼다(없는 글은 예전 그대로).
  // o.copy === false 이면 주소도 글자 그대로(단추 안에 단추를 넣을 수 없는 자리).
  sm.textHtml = function (text, o) {
    const s = String(text == null ? '' : text), copyUrls = HAS_TAG.test(s) && !(o && o.copy === false);
    let out = '', last = 0, m, tagEnd = -1;   // tagEnd = 바로 앞 칩 토큰이 끝난 자리
    RE.lastIndex = 0;
    while ((m = RE.exec(s))) {
      if (m[1] && tagEnd >= 0 && ONLY_GAP.test(s.slice(tagEnd, m.index))) {   // 앞 칩에 바로 이어진 칩 — 사이 공백까지 걷어 하나만 남긴다
        out += esc(s.slice(last, tagEnd)); last = m.index + m[0].length; tagEnd = last; continue;
      }
      out += esc(s.slice(last, m.index));
      if (m[1]) { out += sm.tagHtml('ai'); tagEnd = m.index + m[0].length; }
      else {
        tagEnd = -1;
        let u = m[2], tail = '';
        const t = /[.,;:)\]]+$/.exec(u);
        if (t) { tail = t[0]; u = u.slice(0, -tail.length); }
        // 주소 안에 '('가 있으면 짝이 되는 ')'는 주소의 일부로 되돌린다(위키식 주소). '('가 없으면 끝 ')'는 구두점.
        if (tail && u.indexOf('(') >= 0) {
          const open = (u.match(/\(/g) || []).length - (u.match(/\)/g) || []).length;
          let k = 0;
          while (k < open && tail.charAt(k) === ')') k++;
          if (k > 0) { u += tail.slice(0, k); tail = tail.slice(k); }
        }
        const safe = copyUrls ? logic.safeHttpUrl(u) : null;
        out += safe ? sm.copyBtnHtml(safe) + esc(tail) : esc(m[2]);
      }
      last = m.index + m[0].length;
    }
    return out + esc(s.slice(last));
  };
  // 글자만 필요한 자리(title 속성 등): 옛 토큰을 모두 '[AI 추정]'으로, 바로 이어진 것은 하나로. HTML은 만들지 않는다(호출 쪽이 esc).
  sm.plainText = function (text) {
    const s = String(text == null ? '' : text), re = new RegExp('\\[(' + TOKEN_SRC + ')\\]', 'g');
    let out = '', last = 0, m, tagEnd = -1;
    while ((m = re.exec(s))) {
      if (tagEnd >= 0 && ONLY_GAP.test(s.slice(tagEnd, m.index))) { out += s.slice(last, tagEnd); last = m.index + m[0].length; tagEnd = last; continue; }
      out += s.slice(last, m.index) + '[AI 추정]'; last = m.index + m[0].length; tagEnd = last;
    }
    return out + s.slice(last);
  };
  // ── 복사 ── env ={ navigator, document, isSecureContext, setTimeout }. 항상 Promise<{ ok, via }>.
  // 1) 보안 컨텍스트(https·localhost): navigator.clipboard.writeText  2) http 폐쇄망·거절: textarea+execCommand('copy')  3) 둘 다 안 되면 ok:false (board-write.js:1515와 같은 방식)
  sm.copyText = function (text, env) {
    const e = env || {}, nav = e.navigator, doc = e.document;
    function viaExec() {
      try {
        if (!doc || !doc.body || typeof doc.execCommand !== 'function') return { ok: false };
        const ta = doc.createElement('textarea');
        ta.value = text; ta.setAttribute('readonly', ''); ta.style.cssText = 'position:fixed;left:-9999px;top:0;opacity:0';
        doc.body.appendChild(ta); ta.select();
        let ok = false;
        try { ok = !!doc.execCommand('copy'); } finally { doc.body.removeChild(ta); }
        return ok ? { ok: true, via: 'exec' } : { ok: false };
      } catch (x) { return { ok: false }; }
    }
    if (e.isSecureContext !== false && nav && nav.clipboard && typeof nav.clipboard.writeText === 'function') {
      try { return nav.clipboard.writeText(text).then(function () { return { ok: true, via: 'clipboard' }; }, function () { return viaExec(); }); }
      catch (x) { return Promise.resolve(viaExec()); }
    }
    return Promise.resolve(viaExec());
  };
  sm.COPIED_MS = 3000;
  sm.FAIL_MS = 6000;
  // 하단 중앙 작은 알림(toast). #src-toast(role=status)가 index.html에 있고, 없으면 만든다. 글자는 읽어 주는 영역이기도 하다.
  sm.toastEl = function (doc) {
    if (!doc || !doc.body) return null;
    let l = doc.getElementById && doc.getElementById('src-toast');
    if (!l && doc.createElement) { l = doc.createElement('div'); l.id = 'src-toast'; l.className = 'src-toast'; l.setAttribute('role', 'status'); l.setAttribute('aria-live', 'polite'); l.setAttribute('aria-atomic', 'true'); doc.body.appendChild(l); }
    return l || null;
  };
  sm.toastShow = function (doc, msg) { const l = sm.toastEl(doc); if (l) { l.textContent = msg; l.className = 'src-toast is-on'; } return l; };
  sm.toastHide = function (doc) { const l = sm.toastEl(doc); if (l) { l.className = 'src-toast'; l.textContent = ''; } };
  sm.COPIED_MSG = '주소를 복사했습니다. 인터넷 PC 주소창에 붙여 넣으세요';
  sm.flash = function (b, e) {   // 성공: toast 3초 + 단추 밑줄이 실선·초록(글자는 그대로)
    if (b.getAttribute('data-copied')) return;   // 이미 안내 중
    b.setAttribute('data-copied', '1'); b.classList.add('is-copied');
    sm.toastShow(e.document, sm.COPIED_MSG);
    (e.setTimeout || setTimeout)(function () { b.classList.remove('is-copied'); b.removeAttribute('data-copied'); sm.toastHide(e.document); }, sm.COPIED_MS);
  };
  sm.selectFallback = function (b, url, e) {   // 실패: 주소 입력칸을 열고 전체 선택 — 사용자가 Ctrl+C
    const doc = e.document; if (!doc || !b.parentNode) return;
    const nx = b.nextSibling;
    if (nx && nx.className === 'src-url-sel') { nx.focus(); nx.select(); return; }
    const inp = doc.createElement('input');
    inp.type = 'text'; inp.readOnly = true; inp.value = url; inp.className = 'src-url-sel';
    inp.setAttribute('aria-label', '주소. 자동 복사가 막혔습니다. Ctrl+C로 복사하세요');
    inp.addEventListener('blur', function () { if (inp.parentNode) inp.parentNode.removeChild(inp); });
    inp.addEventListener('keydown', function (ev) { if (ev.key === 'Escape') { ev.preventDefault(); if (b.focus) b.focus(); } });
    b.parentNode.insertBefore(inp, b.nextSibling);
    inp.focus(); inp.select();
    sm.toastShow(doc, '자동 복사가 막혔습니다. 선택된 주소를 Ctrl+C로 복사하세요');
    (e.setTimeout || setTimeout)(function () { sm.toastHide(doc); }, sm.FAIL_MS);
  };
  sm.onCopyClick = function (ev, env) {   // 반환: 처리했으면 true
    const e = env || {};
    const b = ev && ev.target && ev.target.closest ? ev.target.closest('button[data-copy-url]') : null;
    if (!b) return false;
    ev.preventDefault();
    const url = b.getAttribute('data-copy-url') || '';
    sm.copyText(url, e).then(function (r) { if (r.ok) sm.flash(b, e); else sm.selectFallback(b, url, e); });
    return true;
  };
  sm.bind = function (win) {   // app.init에서 한 번. 단추는 <button>이라 Enter·Space도 click으로 온다.
    win.document.addEventListener('click', function (ev) {
      sm.onCopyClick(ev, { navigator: win.navigator, document: win.document, isSecureContext: win.isSecureContext, setTimeout: win.setTimeout.bind(win) });
    });
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = sm; else root.srcmark = sm;
})(typeof window !== 'undefined' ? window : globalThis);
