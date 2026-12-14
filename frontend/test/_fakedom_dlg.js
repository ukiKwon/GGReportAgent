'use strict';
// dlg.test.js 전용 아주 작은 가짜 DOM(jsdom 없음). dlg.js가 쓰는 만큼만 흉내 낸다:
// 클래스·태그·[속성]·:not([속성])·자손 선택자, focus/activeElement, inert, 이벤트 등록.

function makeDoc() {
  const listeners = {};
  const byId = {};
  const doc = {
    activeElement: null,
    addEventListener: function (t, f) { (listeners[t] = listeners[t] || []).push(f); },
    getElementById: function (id) { return byId[id] || null; },
    createElement: function (t) { return El(t); },
    fire: function (t, ev) { (listeners[t] || []).forEach(function (f) { f(ev); }); }
  };
  function El(tag, attrs, kids) {
    const e = {
      tagName: tag.toUpperCase(), attrs: Object.assign({}, attrs || {}), children: [], parentNode: null,
      ownerDocument: doc, style: {}, dataset: {}, disabled: false, hidden: false, inert: false,
      offsetParent: {}, textContent: '', listeners: {}, isConnected: true,
      get id() { return this.attrs.id || ''; },
      set id(v) { this.attrs.id = v; byId[v] = this; },
      get className() { return this.attrs.class || ''; },
      set className(v) { this.attrs.class = v; },
      get type() { return this.attrs.type || ''; },
      set type(v) { this.attrs.type = v; },
      getAttribute: function (k) { return Object.prototype.hasOwnProperty.call(this.attrs, k) ? this.attrs[k] : null; },
      setAttribute: function (k, v) { this.attrs[k] = String(v); if (k === 'id') byId[v] = this; },
      removeAttribute: function (k) { delete this.attrs[k]; },
      appendChild: function (c) { c.parentNode = this; this.children.push(c); return c; },
      insertBefore: function (c, ref) {
        c.parentNode = this;
        const i = ref ? this.children.indexOf(ref) : -1;
        if (i < 0) this.children.push(c); else this.children.splice(i, 0, c);
        return c;
      },
      get firstChild() { return this.children[0] || null; },
      get nextSibling() { const p = this.parentNode; return p ? (p.children[p.children.indexOf(this) + 1] || null) : null; },
      get nextElementSibling() { return this.nextSibling; },
      insertAdjacentElement: function (pos, c) {
        const p = this.parentNode; c.parentNode = p;
        p.children.splice(p.children.indexOf(this) + 1, 0, c);
        if (c.id) byId[c.id] = c;
        return c;
      },
      remove: function () {
        const p = this.parentNode;
        if (p) p.children.splice(p.children.indexOf(this), 1);
        this.parentNode = null;
        if (this.id && byId[this.id] === this) delete byId[this.id];
      },
      contains: function (n) { for (let x = n; x; x = x.parentNode) if (x === this) return true; return false; },
      addEventListener: function (t, f) { (this.listeners[t] = this.listeners[t] || []).push(f); },
      focus: function () { doc.activeElement = this; },
      click: function () { const self = this; (this.listeners.click || []).forEach(function (f) { f({ target: self }); }); },
      querySelector: function (s) { return this.querySelectorAll(s)[0] || null; },
      querySelectorAll: function (s) {
        const out = []; const self = this;
        walk(this, function (n) { if (s.split(',').some(function (p) { return matches(n, p.trim(), self); })) out.push(n); });
        return out;
      }
    };
    e.classList = { contains: function (c) { return (e.attrs.class || '').split(/\s+/).indexOf(c) >= 0; } };
    if (e.attrs.id) byId[e.attrs.id] = e;
    (kids || []).forEach(function (k) { e.appendChild(k); });
    return e;
  }
  function walk(n, f) { n.children.forEach(function (c) { f(c); walk(c, f); }); }
  function simple(n, s) {
    const nots = [];
    s = s.replace(/:not\(([^)]*)\)/g, function (_, x) { nots.push(x); return ''; });
    const m = s.match(/^([a-z]*)((?:\.[\w-]+)*)((?:\[[^\]]+\])*)$/i);
    if (!m) return false;
    if (m[1] && n.tagName !== m[1].toUpperCase()) return false;
    if (m[2] && !m[2].split('.').filter(Boolean).every(function (c) { return n.classList.contains(c); })) return false;
    const attrOk = function (a) {
      const am = a.match(/^([\w-]+)(?:="([^"]*)")?$/);
      if (am[1] === 'disabled') return am[2] === undefined ? n.disabled : false;
      const v = n.getAttribute(am[1]);
      return am[2] === undefined ? v !== null : v === am[2];
    };
    if (m[3] && !(m[3].match(/\[[^\]]+\]/g) || []).every(function (a) { return attrOk(a.slice(1, -1)); })) return false;
    return nots.every(function (x) { return !simple(n, x); });
  }
  function matches(n, sel, scope) {
    const parts = sel.split(/\s+/);
    if (!simple(n, parts[parts.length - 1])) return false;
    let i = parts.length - 2;
    for (let x = n.parentNode; i >= 0 && x && x !== scope.parentNode; x = x.parentNode) if (simple(x, parts[i])) i -= 1;
    return i < 0;
  }
  doc.El = El;
  doc.body = El('body');
  return doc;
}

function makeDialog(doc, id, withField) {
  const E = doc.El;
  const title = E('h2', { class: 'dlg-t', tabindex: '-1', id: id + '-t' });
  const cancel = E('button'); const save = E('button', { class: 'dlg-go' });
  const field = E('input', { id: id + '-name' });
  const box = E('div', { class: 'dlg' }, [
    E('header', { class: 'dlg-bar' }, [title, E('div', { class: 'dlg-acts' }, [cancel, save])]),
    E('div', { class: 'dlg-body' }, withField ? [field] : [])]);
  const ov = E('div', { class: 'modal-overlay', id: id }, [box]);
  ov.style.display = 'none';
  doc.body.appendChild(ov);
  return { ov: ov, title: title, save: save, cancel: cancel, field: field };
}

function key(doc, k, extra) {
  const ev = Object.assign({
    key: k, shiftKey: false, prevented: false, stopped: false,
    preventDefault: function () { this.prevented = true; }, stopPropagation: function () { this.stopped = true; }
  }, extra || {});
  doc.fire('keydown', ev);
  return ev;
}

// 문서마다 dlg 모듈을 새로 읽는다(document 리스너를 한 번만 다는 구조라).
exports.register = function (test, assert, freshDlg) {
  test('쌓기: 늦게 연 창이 위(z 30·31), Esc 한 번에 맨 위 창만 닫히고 커서는 연 자리로', function () {
    const D = freshDlg(); const doc = makeDoc();
    const shell = doc.El('main'); doc.body.appendChild(shell);
    const opener = doc.El('button'); shell.appendChild(opener); opener.focus();
    const a = makeDialog(doc, 'a'); const b = makeDialog(doc, 'b');
    D.open(a.ov);
    assert.strictEqual(a.ov.style.zIndex, '30'); assert.strictEqual(doc.activeElement, a.title);
    assert.strictEqual(shell.inert, true);
    D.open(b.ov);
    assert.strictEqual(b.ov.style.zIndex, '31'); assert.strictEqual(D.depth(), 2); assert.strictEqual(a.ov.inert, true);
    key(doc, 'Escape');
    assert.strictEqual(b.ov.style.display, 'none'); assert.strictEqual(D.depth(), 1);
    assert.strictEqual(a.ov.style.display, ''); assert.strictEqual(a.ov.inert, false);
    key(doc, 'Escape');
    assert.strictEqual(D.depth(), 0); assert.strictEqual(shell.inert, false); assert.strictEqual(doc.activeElement, opener);
  });

  test('빈 스택에서는 Esc를 건드리지 않는다(옛 팝업 Esc 처리와 충돌 없음)', function () {
    const D = freshDlg(); const doc = makeDoc(); const a = makeDialog(doc, 'a');
    D.open(a.ov); D.close(a.ov);
    const ev = key(doc, 'Escape');
    assert.strictEqual(ev.prevented, false); assert.strictEqual(ev.stopped, false);
  });

  test('미리 inert였던 노드는 닫은 뒤에도 inert 그대로', function () {
    const D = freshDlg(); const doc = makeDoc();
    const pre = doc.El('aside'); pre.inert = true; doc.body.appendChild(pre);
    const a = makeDialog(doc, 'a');
    D.open(a.ov); D.close(a.ov);
    assert.strictEqual(pre.inert, true);
  });

  test('한글 조합 중 Esc는 창을 닫지 않는다', function () {
    const D = freshDlg(); const doc = makeDoc(); const a = makeDialog(doc, 'a');
    D.open(a.ov); key(doc, 'Escape', { isComposing: true });
    assert.strictEqual(D.depth(), 1);
  });

  test('바깥 클릭: 누른 곳·뗀 곳이 모두 덮개일 때만 닫힘(글을 끌어 선택하다 놓으면 유지)', function () {
    const D = freshDlg(); const doc = makeDoc(); const a = makeDialog(doc, 'a');
    D.open(a.ov);
    doc.fire('mousedown', { target: a.title }); doc.fire('click', { target: a.ov });
    assert.strictEqual(D.depth(), 1);
    const other = doc.El('div'); doc.body.appendChild(other);
    doc.fire('mousedown', { target: other }); doc.fire('click', { target: other });
    assert.strictEqual(D.depth(), 1);
    doc.fire('mousedown', { target: a.ov }); doc.fire('click', { target: a.ov });
    assert.strictEqual(D.depth(), 0);
  });

  test('저장 안 한 내용: 확인 상자 하나·머리 단추 잠금, Esc는 상자만 접고 커서는 쓰던 칸, [버리고 닫기]는 onClose 1회', function () {
    const D = freshDlg(); const doc = makeDoc(); const a = makeDialog(doc, 'a', true);
    let closed = 0;
    D.open(a.ov, { isDirty: function () { return true; }, onClose: function () { closed += 1; } });
    a.field.focus();
    D.requestClose(a.ov); D.requestClose(a.ov);
    assert.strictEqual(a.ov.querySelectorAll('.dlg-cf').length, 1);
    assert.strictEqual(a.save.disabled, true); assert.strictEqual(a.cancel.disabled, true);
    key(doc, 'Escape');
    assert.strictEqual(a.ov.querySelectorAll('.dlg-cf').length, 0);
    assert.strictEqual(a.save.disabled, false); assert.strictEqual(doc.activeElement, a.field);
    assert.strictEqual(D.depth(), 1);
    D.requestClose(a.ov);
    a.ov.querySelector('.dlg-danger').click();
    assert.strictEqual(D.depth(), 0); assert.strictEqual(closed, 1);
  });

  test('확인 상자가 떠 있는 동안 저장 응답이 와도 단추는 잠긴 채, 접으면 응답 상태로(setDisabled, qa 2단계 P2-1)', function () {
    const D = freshDlg(); const doc = makeDoc(); const a = makeDialog(doc, 'a', true);
    D.open(a.ov, { isDirty: function () { return true; } });
    D.setDisabled(a.save, true);              // 저장 중
    D.requestClose(a.ov);                     // Esc → 확인 상자
    D.setDisabled(a.save, false);             // 응답 도착
    assert.strictEqual(a.save.disabled, true);
    D.invalid(a.field, '기관명을 적으세요.', { focus: true });   // 409 칸 경고 — [계속 작성]에서 커서를 뺏지 않는다
    assert.strictEqual(doc.activeElement.textContent, '계속 작성');
    key(doc, 'Escape');                       // 상자 접기
    assert.strictEqual(a.save.disabled, false);
    assert.strictEqual(a.cancel.disabled, false);
  });

  test('isDirty·onClose가 예외를 던져도 닫히고 inert가 풀린다', function () {
    const D = freshDlg(); const doc = makeDoc();
    const shell = doc.El('main'); doc.body.appendChild(shell);
    const a = makeDialog(doc, 'a');
    D.open(a.ov, { isDirty: function () { throw new Error('x'); }, onClose: function () { throw new Error('y'); } });
    D.requestClose(a.ov);
    assert.strictEqual(D.depth(), 0); assert.strictEqual(shell.inert, false);
  });

  test('closeAll: 확인 없이 위에서부터 모두 닫는다(로그아웃)', function () {
    const D = freshDlg(); const doc = makeDoc(); const a = makeDialog(doc, 'a'); const b = makeDialog(doc, 'b');
    D.open(a.ov, { isDirty: function () { return true; } }); D.open(b.ov);
    D.closeAll();
    assert.strictEqual(D.depth(), 0); assert.strictEqual(a.ov.style.display, 'none');
  });

  test('칸 경고: 두 번 불러도 줄 하나, 지우면 기존 describedby만 남는다(id 있는 칸·없는 칸)', function () {
    const D = freshDlg(); const doc = makeDoc(); const a = makeDialog(doc, 'a', true);
    a.field.setAttribute('aria-describedby', 'h1');
    D.invalid(a.field, '기관명을 적으세요.'); D.invalid(a.field, '기관명을 적으세요.');
    assert.strictEqual(a.ov.querySelectorAll('.dlg-ferr').length, 1);
    assert.strictEqual(a.field.getAttribute('aria-describedby'), 'h1 a-name-ferr');
    assert.strictEqual(a.field.getAttribute('aria-invalid'), 'true');
    D.clearInvalid(a.field);
    assert.strictEqual(a.ov.querySelectorAll('.dlg-ferr').length, 0);
    assert.strictEqual(a.field.getAttribute('aria-describedby'), 'h1');
    const bare = doc.El('input'); a.ov.querySelector('.dlg-body').appendChild(bare);
    D.invalid(bare, 'a'); D.invalid(bare, 'b');
    assert.strictEqual(a.ov.querySelectorAll('.dlg-ferr').length, 1);
    D.clearInvalid(bare);
    assert.strictEqual(a.ov.querySelectorAll('.dlg-ferr').length, 0);
    assert.strictEqual(bare.getAttribute('aria-describedby'), null);
  });

  test('restoreFallback: 연 자리가 안 보이면(body·숨김·끊김) 대신 갈 곳으로, 보이면 연 자리로, 없는 창은 기존 그대로', function () {
    const D = freshDlg(); const doc = makeDoc();
    const shell = doc.El('main'); doc.body.appendChild(shell);
    const nav = doc.El('button'); shell.appendChild(nav);
    const a = makeDialog(doc, 'a');
    const fb = function () { return nav; };
    doc.activeElement = doc.body;
    D.open(a.ov, { restoreFallback: fb }); D.close(a.ov);                       // 연 자리 = body(로그인 직후)
    assert.strictEqual(doc.activeElement, nav);
    const hid = doc.El('button'); shell.appendChild(hid); hid.offsetParent = null; hid.focus();
    D.open(a.ov, { restoreFallback: fb }); D.close(a.ov);                       // 숨은 자리
    assert.strictEqual(doc.activeElement, nav);
    const gone = doc.El('button'); shell.appendChild(gone); gone.focus(); gone.isConnected = false;
    D.open(a.ov, { restoreFallback: fb }); D.close(a.ov);                       // 화면에서 빠진 자리
    assert.strictEqual(doc.activeElement, nav);
    const vis = doc.El('button'); shell.appendChild(vis); vis.focus();
    D.open(a.ov, { restoreFallback: fb }); D.close(a.ov);                       // 보이는 자리는 그곳으로
    assert.strictEqual(doc.activeElement, vis);
    const plain = doc.El('button'); shell.appendChild(plain); plain.focus();    // fallback 없는 기존 창
    D.open(a.ov); D.close(a.ov);
    assert.strictEqual(doc.activeElement, plain);
  });

  test('close(overlay, {restore:false}): 커서를 연 자리로 되돌리지 않고 onClose는 부른다', function () {
    const D = freshDlg(); const doc = makeDoc();
    const opener = doc.El('button'); doc.body.appendChild(opener); opener.focus();
    const a = makeDialog(doc, 'a'); let closed = 0;
    D.open(a.ov, { onClose: function () { closed += 1; } });
    const dest = doc.El('button'); doc.body.appendChild(dest); dest.focus();    // 이동할 곳
    D.close(a.ov, { restore: false });
    assert.strictEqual(doc.activeElement, dest); assert.strictEqual(closed, 1); assert.strictEqual(D.depth(), 0);
  });

  test('늦게 뜬 창은 이미 보이는 옛 덮개보다 한 층 위, 남은 inert는 지운다(qa 11-23 P2-1·P3-3)', function () {
    const D = freshDlg(); const doc = makeDoc();
    doc.querySelectorAll = function (s) { return doc.body.querySelectorAll(s); };
    const old = doc.El('div', { class: 'modal-overlay', id: 'edit-modal' }); old.style.zIndex = '31'; doc.body.appendChild(old);
    const hidden = doc.El('div', { class: 'modal-overlay' }); hidden.style.zIndex = '37'; hidden.style.display = 'none'; doc.body.appendChild(hidden);
    const a = makeDialog(doc, 'a'); a.ov.inert = true;
    D.open(a.ov);
    assert.strictEqual(a.ov.style.zIndex, '32');   // 숨은 덮개(37)는 세지 않는다
    assert.strictEqual(a.ov.inert, false);
    assert.strictEqual(old.inert, true);           // 옛 창은 뒤 화면으로 막힌다
  });

  test('연 자리에 focus가 조용히 실패하면 대신 갈 곳으로(qa P3-1)', function () {
    const D = freshDlg(); const doc = makeDoc();
    const nav = doc.El('button'); doc.body.appendChild(nav);
    const stuck = doc.El('button'); doc.body.appendChild(stuck); stuck.focus();
    const a = makeDialog(doc, 'a');
    D.open(a.ov, { restoreFallback: function () { return nav; } });
    stuck.focus = function () { /* 숨은 부모 안이라 포커스가 안 감 */ };
    D.close(a.ov);
    assert.strictEqual(doc.activeElement, nav);
  });

  test('dlg.confirm: 창 하나 재사용, 첫 포커스 [취소], [실행]=true·Esc=false, 닫으면 연 자리로, 떠 있을 때 다시 부르면 앞 물음은 false', async function () {
    const D = freshDlg(); const doc = makeDoc();
    const opener = doc.El('button'); doc.body.appendChild(opener); opener.focus();
    const p1 = D.confirm({ doc: doc, title: '첨부 삭제', text: '"a.pdf" 파일을 삭제할까요?', go: '삭제', danger: true });
    const ov = doc.getElementById('dlg-confirm');
    assert.strictEqual(doc.activeElement.textContent, '취소');
    assert.strictEqual(ov.querySelector('.dlg-danger').textContent, '삭제');
    assert.strictEqual(doc.getElementById('dlg-confirm-m').textContent, '"a.pdf" 파일을 삭제할까요?');
    ov.querySelector('.dlg-danger').click();
    assert.strictEqual(await p1, true);
    assert.strictEqual(D.depth(), 0); assert.strictEqual(doc.activeElement, opener);
    const p2 = D.confirm({ doc: doc, text: 'x', go: '제출' });
    assert.strictEqual(doc.body.children.filter(function (c) { return c.id === 'dlg-confirm'; }).length, 1);
    assert.ok(ov.querySelector('.dlg-go')); assert.strictEqual(ov.querySelector('.dlg-danger'), null);
    const p3 = D.confirm({ doc: doc, text: 'y', go: '제출' });          // 떠 있는 채로 다시 부름
    assert.strictEqual(await p2, false);
    key(doc, 'Escape'); assert.strictEqual(await p3, false); assert.strictEqual(D.depth(), 0);
    const p4 = D.confirm({ doc: doc, text: 'z', go: '제출' });
    const fb = ov.querySelectorAll('.dlg-foot button');
    assert.strictEqual(fb[0].textContent, '취소');                       // [취소][실행] 순서(Q-2026-11-19-82, design 11-23)
    fb[0].click();                                                       // [취소]
    assert.strictEqual(await p4, false);
  });

  test('dlg.confirm rows: 키-값 표가 그려지고(th scope=row·mono·빈 값 처리·aria-describedby) 다음 호출에서 비워진다', async function () {
    const D = freshDlg(); const doc = makeDoc();
    const p1 = D.confirm({ doc: doc, title: '퇴직 처리', text: '질문?', go: '퇴직 처리', danger: true,
      rows: [['사번', '1111111', { mono: true }], ['이름', '홍길동'], ['소속', '', { emptyText: '미지정' }], ['직위', null]] });
    const ov = doc.getElementById('dlg-confirm'); const kv = doc.getElementById('dlg-confirm-kv');
    assert.strictEqual(kv.hidden, false);
    assert.strictEqual(kv.querySelectorAll('tr').length, 4);
    assert.strictEqual(kv.querySelectorAll('th')[0].getAttribute('scope'), 'row');
    assert.strictEqual(kv.querySelectorAll('td')[0].className, 'm'); assert.strictEqual(kv.querySelectorAll('td')[0].textContent, '1111111');
    const none = kv.querySelectorAll('td')[2].querySelector('.none'); assert.strictEqual(none.textContent, '미지정'); assert.strictEqual(none.getAttribute('aria-hidden'), null);
    const none2 = kv.querySelectorAll('td')[3].querySelector('.none'); assert.strictEqual(none2.textContent, '—'); assert.strictEqual(none2.getAttribute('aria-hidden'), 'true');
    assert.strictEqual(kv.querySelectorAll('td')[3].querySelector('.sr-only').textContent, '없음');
    assert.strictEqual(ov.querySelector('.dlg').getAttribute('aria-describedby'), 'dlg-confirm-kv dlg-confirm-m');
    assert.strictEqual(doc.getElementById('dlg-confirm-m').textContent, '질문?');
    D.close(ov); await p1;
    const p2 = D.confirm({ doc: doc, text: 'x', go: '확인' });
    assert.strictEqual(kv.hidden, true); assert.strictEqual(kv.querySelectorAll('tr').length, 0);
    assert.strictEqual(ov.querySelector('.dlg').getAttribute('aria-describedby'), 'dlg-confirm-m');
    D.close(ov); await p2;
  });

  test('dlg.line: 오류는 .st-err·role=alert, 성공·빈 글은 role=status·.st-err 해제, 다른 클래스는 유지', function () {
    const D = freshDlg(); const doc = makeDoc(); const n = doc.El('p'); n.className = 'st-line st-pad';
    D.line(n, '못 했습니다.', true);
    assert.strictEqual(n.className, 'st-line st-pad st-err'); assert.strictEqual(n.getAttribute('role'), 'alert');
    D.line(n, '3건을 반영했습니다.', false);
    assert.strictEqual(n.className, 'st-line st-pad'); assert.strictEqual(n.getAttribute('role'), 'status');
    D.line(n, '', true);
    assert.strictEqual(n.textContent, ''); assert.strictEqual(n.getAttribute('role'), 'status');
  });
};
