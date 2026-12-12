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
      '<span class="gd-t"><b>' + esc(o.head) + '</b>' + (o.text ? ' — ' + esc(o.text) : '') + '</span>' +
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
    root.dlg.open(d.getElementById('gd-pop'), { restoreFallback: function () { return d.querySelector('[data-gd-pop="' + key + '"]'); } });   // 연 자리(activeElement)로 포커스가 돌아온다. 다시 그려져 빠졌으면 같은 단추로
  };
  if (root.document && root.document.addEventListener) {
    root.document.addEventListener('click', function (e) {
      const t = e.target && e.target.closest ? e.target.closest('[data-gd-pop],[data-gd-close]') : null;
      if (!t) return;
      if (t.hasAttribute('data-gd-pop')) guide.open(t.getAttribute('data-gd-pop'));
      else { const ov = root.document.getElementById('gd-pop'); if (ov && root.dlg) root.dlg.requestClose(ov); }
    });
  }
  // ── 관심 건 '목표 기관 결재 먼저' 팝업 (NEXT 179, design-reviewer 12-13 0018_acbf61b5 §5·§6) ──
  // 입구 3곳 × 상태 4가지의 문구·동작을 한 곳에서 낸다. 본문 오류 줄에는 쓰지 않는다(00_공통 '안내 문구(12-12)'). 내부 코드는 화면에 내지 않는다.
  guide.WG_ENTRY = {
    submit: { what: '제안 준비완료를 올릴', act: '[제안 준비완료]를' },
    check:  { what: '제출 결재를 요청할',   act: '[제출 결재 요청]을' },
    assign: { what: '제안서 담당자를 배정할', act: '[담당자 추가]를' }
  };
  guide.WG_CODE = 'WATCH_GOAL_REQUIRED';
  guide.WG_OPEN_FAIL = '목표 기관 결재 창을 열지 못했습니다. 서버 연결을 확인한 뒤 다시 누르세요.';
  // state: 'NONE'|'MINE'|'OTHER'|그 밖(서버가 새 값을 줄 때). o = { can, mode, message } → { title, text, go, canGo }
  guide.watchGoal = function (state, entry, o) {
    o = o || {};
    const E = guide.WG_ENTRY[entry] || guide.WG_ENTRY.submit, direct = o.mode === 'DIRECT';
    const go = direct ? '목표에 넣기' : '목표 기관 결재 요청';
    const NEED = '목표 기관 결재가 먼저 필요합니다';
    if (state === 'MINE') return { title: '목표 기관 결재가 승인 전입니다', go: go, canGo: false,
      text: '이 기관의 목표 기관 결재를 올려 두었고, 아직 승인되지 않았습니다. ' +
        (entry === 'assign' ? '배정은 승인된 뒤에 할 수 있으니, 그때 [담당자 추가]를 다시 누르세요.' : '승인되면 ' + E.act + ' 다시 누르세요.') };
    if (state === 'OTHER') return { title: '다른 목표 기관 결재가 진행 중입니다', go: go, canGo: false,
      text: '다른 직원이 이 기관의 목표 기관 결재를 올려 진행 중입니다. 그 결재가 끝나기 전에는 ' + E.what + ' 수 없습니다.' };
    if (state !== 'NONE' && o.message) return { title: NEED, go: go, canGo: !!o.can, text: String(o.message || '') };
    const head = entry === 'assign' ? '관심 기관 건에는 제안서 담당자를 배정할 수 없습니다. '
                                    : '관심 기관 건은 목표 기관이 된 뒤에 ' + E.what + ' 수 있습니다. ';
    if (!o.can) return { title: NEED, go: go, canGo: false, text: head + '이 계정으로는 목표 기관 결재를 올릴 수 없습니다.' };
    const tail = direct ? '목표 기관에 넣고, ' + E.act + ' 다시 누르세요.'
                        : '목표 기관 결재를 요청하고, 승인되면 ' + E.act + ' 다시 누르세요.';
    return { title: NEED, go: go, canGo: true, text: head + (entry === 'assign' ? '배정하려면 ' : '') + tail };
  };
  guide.watchGoalHtml = function (c) {
    return '<div id="wg-pop" class="modal-overlay" style="display:none"><div class="dlg" role="dialog" aria-modal="true" aria-labelledby="wg-pop-t" aria-describedby="wg-pop-m">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="wg-pop-t" tabindex="-1">' + esc(c.title) + '</h2></header>' +
      '<div class="dlg-note"><p class="dlg-err" id="wg-pop-err" role="alert"></p></div>' +
      '<div class="dlg-body"><p class="wg-m" id="wg-pop-m">' + esc(c.text) + '</p></div>' +
      '<footer class="dlg-foot"><button type="button" class="dlg-go" id="wg-pop-go" data-wg="go"' + (c.canGo ? '' : ' disabled') + '>' + esc(c.go) + '</button>' +
      '<button type="button" id="wg-pop-close" data-wg="close">닫기</button></footer></div></div>';
  };
  // 409 본문(또는 viewer)에서 팝업 입력을 뽑는다. 서버 모양: { code, message, goal_request, can_request_goal } — detail 이 한 겹 더 싸여 있어도 받는다.
  guide.isWatchGoal = function (e) {
    const d = e && e.detail && typeof e.detail === 'object' ? e.detail : e;
    return !!e && e.status === 409 && !!d && String(d.code || e.code || '') === guide.WG_CODE;
  };
  // 서버가 viewer·409 에 싣는 goal_change_mode('DIRECT'|'APPROVAL', NEXT 179). 그 밖의 값·없음은 ''(→ 기존 방식 dash.goalModeNow()).
  guide.modeOf = function (v) { const s = String(v == null ? '' : v).toUpperCase(); return s === 'DIRECT' || s === 'APPROVAL' ? s : ''; };
  guide.watchGoalOf = function (e) {
    const d = e && e.detail && typeof e.detail === 'object' ? e.detail : (e || {});
    const out = { state: String(d.goal_request || e.goal_request || ''), can: (d.can_request_goal != null ? d.can_request_goal : e.can_request_goal) === true, message: String((e && e.detail && typeof e.detail === 'object' && e.detail.message) || (e && e.display) || '') };
    const m = guide.modeOf(d.goal_change_mode != null ? d.goal_change_mode : e.goal_change_mode);
    if (m) out.mode = m;   // 없으면 키 자체를 두지 않는다
    return out;
  };
  // o = { state, entry, can, mode, message, fallback: '선택자', onGo: () => Promise } — onGo 가 성공하면 팝업은 onGo 안에서 guide.closeWatchGoal() 로 닫는다(창을 열기 직전).
  guide.closeWatchGoal = function () {
    const d = root.document, ov = d && d.getElementById('wg-pop');
    if (ov && root.dlg) root.dlg.close(ov, { restore: false });
  };
  guide.openWatchGoal = function (o) {
    const d = root.document;
    if (!d || !root.dlg) return false;
    const c = guide.watchGoal(o.state, o.entry, o);
    const old = d.getElementById('wg-pop');
    if (old) { if (root.dlg.isOpen(old)) root.dlg.close(old, { restore: false }); if (old.parentNode) old.parentNode.removeChild(old); }
    d.body.insertAdjacentHTML('beforeend', guide.watchGoalHtml(c));
    const ov = d.getElementById('wg-pop'), go = d.getElementById('wg-pop-go'), cl = d.getElementById('wg-pop-close'), box = ov.querySelector('.dlg'), er = d.getElementById('wg-pop-err');
    let busy = false;
    ov.addEventListener('click', function (ev) {
      const b = ev.target && ev.target.closest ? ev.target.closest('button') : null;
      if (!b || busy) return;
      if (b === cl) { root.dlg.requestClose(ov); return; }
      if (b !== go || go.disabled || typeof o.onGo !== 'function') return;
      busy = true; er.textContent = '';
      root.dlg.setDisabled(go, true); go.textContent = '여는 중…'; box.setAttribute('aria-busy', 'true');
      Promise.resolve().then(function () { return o.onGo(); }).then(function () { busy = false; }, function (e) {
        busy = false;
        if (!ov.isConnected || !root.dlg.isOpen(ov)) return;
        root.dlg.setDisabled(go, false); go.textContent = c.go; box.setAttribute('aria-busy', 'false');
        er.textContent = e && e.userText ? e.userText : guide.WG_OPEN_FAIL;
        go.focus();
      });
    });
    root.dlg.open(ov, {
      focus: c.canGo ? go : cl,
      onClose: function () { if (ov.parentNode) ov.parentNode.removeChild(ov); },
      restoreFallback: function () { return o.fallback ? d.querySelector(o.fallback) : null; }
    });
    return true;
  };
  // 입구 화면이 쓰는 한 줄 연결: 팝업을 띄우고, [목표 기관 결재 요청]을 누르면 기존 결재 창(dashboard.openGoalAdd)을 연다.
  // o = { entry, fallback, rec:{institutionId,name,region} 또는 recAsync()→Promise<rec>, screen, wd:{state,can,message}, repaint(), flash(text), alive() } → 팝업을 열었으면 true
  guide.openWatchGoalFor = function (o) {
    const dash = o.dash || root.dashboard, d = root.document;   // o.dash 는 시험용 덮어쓰기
    // 서버가 준 goal_change_mode(409·viewer) 우선, 없으면 기존 방식(/bid-targets 를 받은 뒤에만 값이 있다)
    const mode = guide.modeOf(o.wd && o.wd.mode) || (dash && typeof dash.goalModeNow === 'function' ? dash.goalModeNow() : null);
    const env = { screen: o.screen, flash: o.flash || function () {}, repaint: o.repaint || function () {}, alive: o.alive || function () { return true; },
      focus: function () { const t = o.fallback && d ? d.querySelector(o.fallback) : null; if (t && t.focus) t.focus(); },
      fallback: function () { return o.fallback && d ? d.querySelector(o.fallback) : null; } };
    return guide.openWatchGoal({ state: o.wd.state, entry: o.entry, can: o.wd.can, mode: mode, message: o.wd.message, fallback: o.fallback,
      onGo: function () {
        if (!dash || typeof dash.openGoalAdd !== 'function') return Promise.reject(new Error('NO_DASH'));
        let closed = false;   // 팝업을 이미 닫았는지(beforeOpen 이후)
        // rec 를 나중에 알아내는 화면(제안서 확인은 목록 응답에 기관 id가 없다)은 o.recAsync() 로 받는다
        return Promise.resolve(typeof o.recAsync === 'function' ? o.recAsync() : o.rec).then(function (rec) {
          return dash.openGoalAdd(rec, env, { wasWatch: true, beforeOpen: function () { closed = true; guide.closeWatchGoal(); env.focus(); } });   // 팝업 닫기 → 입구 단추 focus → 창 열기
        }).catch(function (e) {
          if (!closed) throw e;   // 팝업이 아직 열려 있으면 팝업 오류 줄(#wg-pop-err)이 보여 준다
          env.flash(e && e.userText ? e.userText : guide.WG_OPEN_FAIL);   // design 0039 F5: 팝업이 이미 닫혔다 — 입구 화면 알림 줄에 알린다
          return false;
        });
      } });
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = guide;
  else root.guide = guide;
})(typeof self !== 'undefined' ? self : this);
