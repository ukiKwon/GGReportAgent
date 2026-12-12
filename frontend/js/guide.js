(function (root) {
  'use strict';
  // 안내 띠·[읽는 법] 팝업 부품 (NEXT 176, 사용자 12-12 시안 A). 규칙: docs/화면규칙/00_공통.md '안내 문구(12-12)'.
  // 팝업 본문은 화면이 <template id="<key>-tpl" data-title="제목"> 로 깔아 두고, [읽는 법] 단추(data-gd-pop="<key>")를 누르면 여기서 연다.
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const esc = logic.esc;
  const guide = {};

  // 상단 띠. o = { head, text, tone: ''|'warn'|'err', role, id, acts(HTML) }
  guide.bandHtml = function (o) {
    const tone = o.tone === 'warn' || o.tone === 'err' ? ' is-' + o.tone : '';
    return '<div class="gd-band' + tone + '" role="' + esc(o.role || 'note') + '"' + (o.id ? ' id="' + esc(o.id) + '"' : '') + '>' +
      '<span class="gd-t"><b>' + esc(o.head) + '</b> — ' + esc(o.text) + '</span>' +
      (o.acts ? '<span class="gd-acts">' + o.acts + '</span>' : '') + '</div>';
  };
  // 패널 머리 오른쪽의 글자 단추 [읽는 법]
  guide.helpBtn = function (key, label) {
    return '<button type="button" class="gd-help" data-gd-pop="' + esc(key) + '" aria-haspopup="dialog">' + esc(label || '읽는 법') + '</button>';
  };
  guide.popHtml = function (title, bodyHtml) {
    return '<div id="gd-pop" class="modal-overlay" style="display:none"><div class="dlg" role="dialog" aria-modal="true" aria-labelledby="gd-pop-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="gd-pop-t" tabindex="-1">' + esc(title) + '</h2></header>' +
      '<div class="dlg-body">' + bodyHtml + '</div>' +
      '<footer class="dlg-foot"><button type="button" data-gd-close="1">닫기</button></footer></div></div>';
  };
  guide.open = function (key) {
    const d = root.document, tpl = d && d.getElementById(key + '-tpl');
    if (!tpl || !root.dlg) return;
    const old = d.getElementById('gd-pop');
    if (old) { if (root.dlg.isOpen(old)) return; old.parentNode.removeChild(old); }
    d.body.insertAdjacentHTML('beforeend', guide.popHtml(tpl.getAttribute('data-title') || '', tpl.innerHTML));
    root.dlg.open(d.getElementById('gd-pop'));   // 연 자리(activeElement)로 포커스가 돌아온다
  };
  if (root.document && root.document.addEventListener) {
    root.document.addEventListener('click', function (e) {
      const t = e.target && e.target.closest ? e.target.closest('[data-gd-pop],[data-gd-close]') : null;
      if (!t) return;
      if (t.hasAttribute('data-gd-pop')) guide.open(t.getAttribute('data-gd-pop'));
      else { const ov = root.document.getElementById('gd-pop'); if (ov && root.dlg) root.dlg.requestClose(ov); }
    });
  }
  if (typeof module !== 'undefined' && module.exports) module.exports = guide;
  else root.guide = guide;
})(typeof self !== 'undefined' ? self : this);
