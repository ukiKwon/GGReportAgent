(function (root) {
  'use strict';
  // 빈 표 한 줄 (DESIGN '빈 표'). 머리 줄은 호출하는 쪽이 그대로 그린다.
  const tblEmpty = {};
  const MAP = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return MAP[c]; }); }
  tblEmpty.SR = '비어 있음';

  // colCount = 머리 줄 실제 열 수(선택 칸·sr-only '동작' 칸 포함). opts: { text, actionHtml, cls }
  // 한 칸(colspan) 안에 상태 문구 한 줄 + 단추 최대 하나. text는 esc, actionHtml은 호출 쪽이 조립한 단추 HTML만(사용자 값 금지).
  tblEmpty.rowHtml = function (colCount, opts) {
    const o = opts || {}, n = Math.max(1, Math.floor(Number(colCount)) || 1);
    const span = n > 1 ? ' colspan="' + n + '"' : '';
    return '<tr class="tb-empty' + (o.cls ? ' ' + esc(o.cls) : '') + '"><td' + span + '><span class="tb-empty-in"><span class="tb-empty-t">' +
      esc(o.text || tblEmpty.SR) + '</span>' + (o.actionHtml || '') + '</span></td></tr>';
  };

  // DOM으로 표를 만드는 화면(board-minutes·instsummary)용
  tblEmpty.rowEl = function (doc, colCount, opts) {
    const o = opts || {}, n = Math.max(1, Math.floor(Number(colCount)) || 1);
    const tr = doc.createElement('tr'); tr.className = 'tb-empty' + (o.cls ? ' ' + o.cls : '');
    const td = doc.createElement('td'); if (n > 1) td.setAttribute('colspan', String(n));
    const inn = doc.createElement('span'); inn.className = 'tb-empty-in';
    const t = doc.createElement('span'); t.className = 'tb-empty-t'; t.textContent = o.text || tblEmpty.SR;
    inn.appendChild(t); td.appendChild(inn); tr.appendChild(td);
    return tr;
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = tblEmpty;
  else root.tblEmpty = tblEmpty;
})(typeof self !== 'undefined' ? self : this);
