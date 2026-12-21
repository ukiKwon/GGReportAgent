(function (root) {
  'use strict';
  const store = {};
  const WATCH_KEY = 'tbd.watchRegions';
  const EDIT_KEY = 'tbd.edits';
  const INTEREST_KEY = 'tbd.interest';
  const DATA_KEY = 'tbd.data';
  const THEME_KEY = 'tbd.mapTheme';
  const PROFILE_KEY = 'tbd.profile';
  const SESSION_KEY = 'tbd.session';
  function LS() { return (typeof localStorage !== 'undefined') ? localStorage : null; }
  function read(key, fallback) {
    const ls = LS(); if (!ls) return fallback;
    try { const v = ls.getItem(key); return v ? JSON.parse(v) : fallback; }
    catch (e) { return fallback; }
  }
  function write(key, val) { const ls = LS(); if (ls) ls.setItem(key, JSON.stringify(val)); }

  store.loadWatch = function () { return read(WATCH_KEY, []); };
  store.saveWatch = function (arr) { write(WATCH_KEY, arr); };
  store.isWatched = function (code) { return store.loadWatch().indexOf(code) >= 0; };
  store.toggleWatch = function (code) {
    const a = store.loadWatch(); const i = a.indexOf(code);
    if (i >= 0) a.splice(i, 1); else a.push(code);
    store.saveWatch(a); return a;
  };

  // 서버 registry에 대응 필드가 없는 것들 — 서버 모드에서도 localStorage overlay가
  // 유일한 저장처다. 서버 필드(name·type·region·term·lastBid·contractEnd)를 overlay가
  // 덮으면 타 사용자의 서버 변경이 화면에 영영 안 나온다(계획 B 최종리뷰 F4).
  // logic.ALL_FIELDS의 부분집합이지만 여기 두는 이유: store.js는 다른 모듈을 참조하지
  // 않는 구조라, 전역/require 이중 참조를 만드는 대신 자체 상수로 둔다.
  // contractExpiry(약정 만료일)는 DB119 서버 칸이다. 옛 로컬 값은 자동 전송하지 않는다.
  // 확정 여부(confirmed)는 030부터 서버 칸(contract_end_confirmed)이라 여기서 뺐다 — 로컬 overlay가 서버 값을 덮지 않는다(NEXT 72).
  store.LOCAL_ONLY_FIELDS = ['subRegion', 'lng', 'lat', 'sources', 'updatedAt'];

  store.loadEdits = function () { return read(EDIT_KEY, {}); };
  // 저장은 필터링하지 않는다 — 서버↔폴백을 오가도 로컬 편집 이력이 보존돼야 하고,
  // 폴백 모드에서는 그 값이 여전히 유일한 진실이기 때문. 필터는 적용(applyEdits) 시점에.
  store.setEdit = function (name, partial) {
    const e = store.loadEdits(); e[name] = Object.assign({}, e[name], partial);
    write(EDIT_KEY, e); return e;
  };
  store.applyEdits = function (list) {
    const e = store.loadEdits();
    const serverMode = store.isServerMode();
    return list.map(function (r) {
      const patch = e[r.name];
      if (!patch) return r;
      if (!serverMode) return Object.assign({}, r, patch);   // file://에선 overlay가 유일 저장소
      const filtered = {};
      store.LOCAL_ONLY_FIELDS.forEach(function (f) {
        if (Object.prototype.hasOwnProperty.call(patch, f)) filtered[f] = patch[f];
      });
      return Object.assign({}, r, filtered);
    });
  };

  store.loadInterest = function () { return read(INTEREST_KEY, []); };
  store.isInterested = function (name) { return store.loadInterest().indexOf(name) >= 0; };
  store.toggleInterest = function (name) {
    const a = store.loadInterest(); const i = a.indexOf(name);
    if (i >= 0) a.splice(i, 1); else a.push(name);
    write(INTEREST_KEY, a); return a;
  };
  let serverList = null;   // 서버 모드 in-memory — localStorage에 절대 쓰지 않는다
  store.setServerData = function (list) { serverList = list; };
  // 폴백 모드로 되돌린다 — 테스트가 서버 모드를 남기지 않게 하는 용도(계획 B 이월).
  store.clearServerData = function () { serverList = null; };
  store.isServerMode = function () { return serverList !== null; };
  store.loadData = function () { return serverList || read(DATA_KEY, null); };
  store.saveData = function (list) { write(DATA_KEY, list); };

  // 서버가 준 내 소속 글자('기관영업부 지자체팀') — 사번이 같을 때만 읽힌다. 프로필·세션의 모양은 건드리지 않는다.
  const ORG_KEY = 'tbd.orgLabel';
  store.loadOrgLabel = function (emp) {
    const o = read(ORG_KEY, null);
    return o && emp && o.emp === emp && typeof o.label === 'string' ? o.label : '';
  };
  store.saveOrgLabel = function (emp, label) {
    if (!/^[0-9]{7}$/.test(emp || '') || !label) return;
    write(ORG_KEY, { emp: emp, label: String(label).slice(0, 60) });
  };

  // 내 프로필(이름·소속) — 쪽지함 조회 키이자 결재자 이름 기본값(계획 C2).
  // 개인 선호라 localStorage에 둔다(서버 모드에서도 사람마다 다른 값이다).
  store.loadProfile = function () {
    const p = read(PROFILE_KEY, {}) || {};
    const out = { name: p.name || '', team: p.team || '' };
    if (p.grade) out.grade = String(p.grade);   // 서버 로그인 응답의 approval_grade(부장급 DEPT_HEAD 등) — 있을 때만 싣는다
    if (p.title) out.title = String(p.title);   // position_title(부장 등)
    return out;
  };
  store.saveProfile = function (profile) {
    const p = profile || {};
    const o = { name: p.name || '', team: p.team || '' };
    if (p.grade) o.grade = String(p.grade);
    if (p.title) o.title = String(p.title);
    write(PROFILE_KEY, o);
    return store.loadProfile();
  };
  // 로그인 세션(프로토타입) — {mode:'account'|'guest', id}. 없으면 로그인 화면부터.
  // 인증이 아니라 "이 브라우저에서 로그인 화면을 지났는가"만 기억한다.
  store.loadSession = function () {
    const s = read(SESSION_KEY, null);
    if (!s || (s.mode !== 'account' && s.mode !== 'guest')) return null;
    return { mode: s.mode, id: s.id || '', emp: /^[0-9]{7}$/.test(s.emp || '') ? s.emp : '' };
  };
  store.saveSession = function (session) {
    const s = session || {};
    write(SESSION_KEY, { mode: s.mode, id: s.id || '', emp: s.emp || '' });
    return store.loadSession();
  };
  store.clearSession = function () {
    const ls = LS();
    if (ls) { try { ls.removeItem(SESSION_KEY); ls.removeItem(ORG_KEY); } catch (e) { /* 저장소가 막혀도 로그아웃은 진행 */ } }
  };
  // 쪽지 수신자는 사람 이름이 아니라 **역할**로도 온다(영업팀·디자이너·인사권자 —
  // agent/orchestrator의 notify 참조). 그래서 소속과 이름 둘 다로 조회해야 한다.
  // 결재 알림 쪽지는 이름이 겹칠 수 있어 **사번**으로 온다 — 로그인한 사번도 함께 조회한다.
  store.myRecipients = function () {
    const p = store.loadProfile();
    const s = store.loadSession();
    return [p.team, p.name, s && s.emp].filter(function (v) { return !!v; });
  };

  // 공고 예정일 경과 — 팝업 '오늘 더 이상 보지 않기'(사번+날짜 키라 사람·날짜마다 따로)와 패널 접힘.
  // localStorage 접근 자체가 막힌 환경(개인정보 보호 모드 등)에서도 화면이 죽지 않게 전부 try/catch.
  store.overdueSkipKey = function (who, dateStr) {
    return 'tbd.overdueSkip.' + (who || 'anon') + '.' + dateStr;
  };
  store.isOverdueSkipped = function (who, dateStr) {
    try { const ls = LS(); return !!ls && ls.getItem(store.overdueSkipKey(who, dateStr)) === '1'; }
    catch (e) { return false; }
  };
  store.skipOverdueToday = function (who, dateStr) {
    try { const ls = LS(); if (!ls) return false; ls.setItem(store.overdueSkipKey(who, dateStr), '1'); return true; }
    catch (e) { return false; }
  };
  // 팝업을 한 번 '보였다'는 기록(하루 1회, Q-2026-11-16-34) — 사번+날짜 키라 계정을 바꿔도 그 사번은 그날 다시 뜨지 않는다. '오늘 그만 보기'와 키가 따로다.
  store.overdueShownKey = function (who, dateStr) {
    return 'tbd.overdueShown.' + (who || 'anon') + '.' + dateStr;
  };
  store.isOverdueShown = function (who, dateStr) {
    try { const ls = LS(); return !!ls && ls.getItem(store.overdueShownKey(who, dateStr)) === '1'; }
    catch (e) { return false; }
  };
  store.markOverdueShown = function (who, dateStr) {
    try { const ls = LS(); if (!ls) return false; ls.setItem(store.overdueShownKey(who, dateStr), '1'); return true; }
    catch (e) { return false; }
  };
  // 패널 열림(넓은 화면 도킹일 때만 기억). 저장값 없음 = null.
  store.loadOverduePanelOpen = function () {
    try {
      const v = read('tbd.overduePanel', null);
      return v === 'open' ? true : (v === 'closed' ? false : null);
    } catch (e) { return null; }
  };
  store.saveOverduePanelOpen = function (open) {
    try { write('tbd.overduePanel', open ? 'open' : 'closed'); return true; } catch (e) { return false; }
  };

  // 입찰 현황판 기간 버튼(개인 보기 선호). 허용 목록 밖이거나 저장소가 막히면 기본 '6'(6개월).
  store.DASH_WINDOWS = ['3', '6', '12', 'all'];
  store.loadDashWindow = function () {
    try {
      const v = read('tbd.dashWindow', null);
      return store.DASH_WINDOWS.indexOf(v) >= 0 ? v : '6';
    } catch (e) { return '6'; }
  };
  store.saveDashWindow = function (key) {
    if (store.DASH_WINDOWS.indexOf(key) < 0) return false;
    try { write('tbd.dashWindow', key); return true; } catch (e) { return false; }
  };

  // (입찰 현황판의 기간 버튼 저장 loadHbWindow·saveHbWindow는 11-17 현황판이 기간 버튼을 없애며 지웠다. 옛 키 tbd.hbWindow는 읽지 않는다.)

  // 사이드바 마지막 열림 분류(하나만 열리는 아코디언). 키 = tbd.navOpen.<사번|guest>, 값 = 분류 id 하나.
  // 사번이 아닌 값은 guest로, 분류 id 모양이 아닌 값은 없는 것으로 본다(허용 목록 검증은 nav.validOpen이 이어서 한다).
  function navOpenKey(who) { return 'tbd.navOpen.' + (/^[0-9]{7}$/.test(who || '') ? who : 'guest'); }
  store.navOpenKey = navOpenKey;
  store.loadNavOpen = function (who) {
    try {
      const v = read(navOpenKey(who), null);
      return (typeof v === 'string' && /^[a-z]{2,20}$/.test(v)) ? v : null;
    } catch (e) { return null; }
  };
  store.saveNavOpen = function (who, catId) {
    try {
      const ls = LS(); if (!ls) return false;
      // 모두 접음도 기억한다('none'). 모양이 틀린 id는 저장하지 않고 키를 지운다.
      if (catId === null || catId === undefined || catId === '') write(navOpenKey(who), 'none');
      else if (/^[a-z]{2,20}$/.test(catId)) write(navOpenKey(who), catId);
      else ls.removeItem(navOpenKey(who));
      return true;
    } catch (e) { return false; }
  };

  // 지도 테마(임박 5색 + 물결/깜빡임 색·주기) — IT 담당자가 화면에서 바꾼 값을 보존.
  // 저장값은 부분(partial)일 수 있어 render.applyTheme이 기본값 위에 덮어쓴다.
  store.loadTheme = function () { return read(THEME_KEY, {}); };
  store.saveTheme = function (theme) { write(THEME_KEY, theme || {}); return store.loadTheme(); };
  store.resetTheme = function () { const ls = LS(); if (ls) ls.removeItem(THEME_KEY); return {}; };

  if (typeof module !== 'undefined' && module.exports) module.exports = store;
  else root.store = store;
})(typeof self !== 'undefined' ? self : this);
