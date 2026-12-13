(function (root) {
  'use strict';
  // 이력 화면(NEXT 184, 2026-12-14): 제안 준비이력·제안서 작업이력 = 한 화면의 두 탭. 끝난 목표 건(협약 완료·탈락·중단·협약 무산)을 읽기 전용으로 모아 본다.
  // 서버: CaseHistoryController — GET /case-history?tab=prep|work&scope=team|dept, GET /case-history/work/{bid}(+/download). 화면·버튼 식별자 case_history · open|refresh|row_open|file_download.
  // 규격: 시안 A(docs/design/2026-12-14_이력화면_시안/시안A.html), 규칙 docs/화면규칙/제안 준비이력.md. 안내 문구는 본문에 두지 않는다(상단 띠·창만).
  // 열 거르기(연도·기관명·입찰 대상·구분·결과·팀)는 응답 안에서 이 화면이 한다 — 서버는 열람 범위만 정한다. 사유·기관명·공고명·파일명은 모두 esc().
  // 순수 부분(entryTab·filterRows·*Html·downloadPath)은 node 시험 대상, DOM 부분(mount 이하)은 브라우저 전용.
  const isNode = typeof module !== 'undefined' && module.exports;
  const esc = (isNode ? require('./logic.js') : root.logic).esc;
  const ch = {};

  // nav.js 의 HISTORY_PREP_ID·PROPOSAL_CHECK_ID 와 같아야 한다(시험이 대조). 같은 id 의 주소(final-submit)는 그대로다.
  ch.PREP_ID = 'soon:제안 준비이력';
  ch.WORK_ID = 'soon:최종 확인·제출';
  ch.SCREEN = 'case_history';
  ch.BUTTONS = ['open', 'refresh', 'row_open', 'file_download'];
  const LIST = '/case-history';
  const TAB_LABEL = { prep: '제안 준비이력', work: '제안서 작업이력' };
  const SCOPE_LABEL = { team: '내 팀', dept: '부서 전체' };
  const RES_CLASS = { CONTRACTED: 'is-done', DROPPED: 'is-fail', STOPPED: 'is-stop', UNSIGNED: 'is-void' };   // 협약 완료 파랑 · 탈락 빨강 · 중단 회색 · 협약 무산 주황
  const RES_NAME = { CONTRACTED: '협약 완료', DROPPED: '탈락', STOPPED: '중단', UNSIGNED: '협약 무산' };
  const TEAM_ORDER = ['영업', '전산', '디자이너'];
  const TEAM_SHORT = { '영업': '영업', '전산': '전산', '디자이너': '디자인' };
  // 작업함 작업 상태(TASKS.STATUS) 표시 이름 — designer.js 의 TAGS 와 같다. 끝까지 간 것만 진하게 둔다.
  const STATUS_NAME = { '대기': '요청받음', '작성중': '작업 중', '1차완료': '제출됨', '2차완료': '승인완료', '최종완료': '확정' };
  const STATUS_DONE = ['2차완료', '최종완료'];
  ch.MSG = {
    loading: '불러오는 중…',
    loadErr: '이력을 불러오지 못했습니다.',
    denied: '이 화면을 볼 권한이 없습니다.',
    noTeam: '시스템 관리자에게 소속 팀 지정을 요청하세요.',
    detailErr: '기관 상세를 열지 못했습니다.',
    workErr: '작업 내용을 불러오지 못했습니다.',
    fileErr: '파일을 내려받지 못했습니다.',
    empty: '조건에 맞는 건이 없습니다.',
    emptyExt: '배정받았던 건 가운데 조건에 맞는 건이 없습니다.'
  };
  ch.truncatedMsg = function (n) { return '조건에 맞는 건이 많아 최근 ' + String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '건만 보입니다.'; };

  // ── 순수 ────────────────────────────────────────────────────────────
  function str(v) { return v == null ? '' : String(v); }
  function arr(v) { return Array.isArray(v) ? v : []; }
  function validId(id) { return /^[A-Za-z0-9._-]{1,64}$/.test(str(id)) && id !== '.' && id !== '..'; }

  // 메뉴 항목 id → 처음 여는 탭. 이력 화면 입구가 아니면 null.
  ch.entryTab = function (itemId) {
    if (itemId === ch.PREP_ID) return 'prep';
    if (itemId === ch.WORK_ID) return 'work';
    return null;
  };

  // 서버가 준 내려받기 주소만 쓴다: 이 건의 보호된 주소이고 파일 이름과 같을 때만 통과(그 밖은 '').
  ch.downloadPath = function (path, bid, name) {
    if (typeof path !== 'string' || !validId(bid)) return '';
    const m = /^\/case-history\/work\/([A-Za-z0-9._-]+)\/download\?name=((?:[A-Za-z0-9._~-]|%[0-9A-Fa-f]{2})+)$/.exec(path);
    if (!m || m[0] !== path || m[1] !== str(bid)) return '';
    try {
      const decoded = decodeURIComponent(m[2]);
      return decoded === name && decoded !== '.' && decoded !== '..' && !/[/\\\u0000-\u001f\u007f-\u009f]/.test(decoded) ? path : '';
    } catch (_) { return ''; }
  };

  // 탭 단추 한 개(순수). 모든 탭이 한 패널(#ch-panel)을 가리키고, 고른 탭만 tab 키로 들어간다(qa P3-6).
  ch.tabHtml = function (k, selected) {
    return '<button type="button" role="tab" id="ch-tab-' + esc(k) + '" data-tab="' + esc(k) + '" aria-controls="ch-panel" aria-selected="' + (selected ? 'true' : 'false') + '" tabindex="' + (selected ? '0' : '-1') + '">' + esc(TAB_LABEL[k] || k) + '</button>';
  };
  // 화살표 키가 가리키는 다음 탭(순수). 좌우는 처음·끝에서 돌아 이어지고 Home·End 는 양 끝. 그 밖의 키는 ''.
  ch.nextTab = function (tabs, cur, key) {
    const list = arr(tabs), i = list.indexOf(cur);
    if (!list.length || i < 0) return '';
    if (key === 'ArrowRight') return list[(i + 1) % list.length];
    if (key === 'ArrowLeft') return list[(i + list.length - 1) % list.length];
    if (key === 'Home') return list[0];
    if (key === 'End') return list[list.length - 1];
    return '';
  };

  ch.freshFilters = function () { return { year: '', q: '', bid: '', kind: '', res: '', team: '' }; };

  // 거르기는 응답 안에서 한다. 구분은 [제안 준비] 탭에서만 본다.
  ch.filterRows = function (rows, f, tab) {
    const g = f || ch.freshFilters(), q = str(g.q).trim().toLowerCase();
    return arr(rows).filter(function (r) {
      if (g.year && str(r.year) !== str(g.year)) return false;
      if (q && str(r.institution_name).toLowerCase().indexOf(q) < 0) return false;
      if (g.bid && str(r.bid_subject_name) !== g.bid) return false;
      if (tab === 'prep' && g.kind && str(r.kind_cd) !== g.kind) return false;
      if (g.res && str(r.result_cd) !== g.res) return false;
      if (g.team && str(r.team_cd) !== g.team) return false;
      return true;
    });
  };

  function chip(r) {
    const cd = str(r.result_cd);
    return '<span class="ch-chip ' + (RES_CLASS[cd] || 'is-stop') + '">' + esc(str(r.result_name) || RES_NAME[cd] || cd) + '</span>';
  }
  ch.chipHtml = chip;
  function nameCell(r) {
    return '<button type="button" class="ch-nm" data-bid="' + esc(r.bid_case_id) + '">' + esc(r.institution_name) + '</button>' +
      (str(r.kind_cd) === 'WATCH' ? '<span class="ch-tag">관심</span>' : '');
  }
  function dash() { return '<span class="ch-dash">-</span>'; }
  function reasonCell(r) {
    const rk = str(r.end_reason_name), reason = str(r.reason);
    if (!rk && !reason) return dash();
    return '<span class="ch-clip2">' + (rk ? '<span class="ch-rk">' + esc(rk) + '</span> ' : '') + esc(reason) + '</span>';
  }
  // 팀/담당 — 전산·디자이너에게는 담당자 이름이 비어 오므로 팀 이름만 보인다. 조직이 꺼져 팀 이름이 없으면 담당만.
  function teamCell(r) {
    const t = str(r.team_name) ? esc(r.team_name) + (r.team_enabled === false ? '<span class="ch-off"> (사용 중지)</span>' : '') : '';
    const names = arr(r.assignee_names).filter(Boolean).map(str);
    const n = names.length ? esc(names.join(', ')) : '';
    if (t && n) return t + '<span class="ch-sub">' + n + '</span>';
    return t || n || dash();
  }
  ch.statusName = function (s) { return Object.prototype.hasOwnProperty.call(STATUS_NAME, s) ? STATUS_NAME[s] : str(s); };
  function finCell(r) {
    if (r.final_files == null) return '<span class="ch-dash">불러오지 못함</span>';
    const files = arr(r.final_files);
    if (!files.length) return '<span class="ch-dash">확정본 없음</span>';
    return '<ul class="ch-files">' + files.map(function (f) { return '<li class="ch-file">' + esc(f && f.name) + '</li>'; }).join('') + '</ul>' +
      (str(r.final_on) ? '<span class="ch-sub">확정 <span class="ch-d">' + esc(r.final_on) + '</span></span>' : '');
  }
  function teamsCell(r) {
    const by = {};
    arr(r.work_teams).forEach(function (t) { if (t) by[str(t.team)] = str(t.status); });
    return '<div class="ch-ts">' + TEAM_ORDER.map(function (k) {
      const has = Object.prototype.hasOwnProperty.call(by, k), done = has && STATUS_DONE.indexOf(by[k]) >= 0;
      return '<span class="' + (done ? '' : 'is-no') + '">' + esc(TEAM_SHORT[k]) + '<b>' + esc(has ? ch.statusName(by[k]) : '없음') + '</b></span>';
    }).join('') + '</div>';
  }

  // 표(탭별 8열). ext = 전산·디자이너(담당자 이름·사유가 비어 오는 보기).
  ch.tableHtml = function (tab, rows, ext) {
    let h = '';
    if (tab === 'work') {
      h += '<colgroup><col><col style="width:104px"><col style="width:58px"><col style="width:100px"><col style="width:104px"><col style="width:192px"><col style="width:168px"><col style="width:134px"></colgroup>' +
        '<thead><tr><th scope="col">기관 / 공고명</th><th scope="col">입찰 대상</th><th scope="col" class="c">연도</th><th scope="col" class="c">결과</th>' +
        '<th scope="col" class="c">끝난 날<span class="ch-srt" aria-label="최근 순">▾</span></th><th scope="col">디자이너 최종 확정본</th><th scope="col" class="c">팀별 결과물</th><th scope="col">팀 / 담당</th></tr></thead><tbody>';
      h += arr(rows).map(function (r) {
        return '<tr class="ch-row" data-bid="' + esc(r.bid_case_id) + '"><td>' + nameCell(r) + (str(r.bid_title) ? '<span class="ch-sub ch-clip2">' + esc(r.bid_title) + '</span>' : '') + '</td>' +
          '<td>' + esc(r.bid_subject_name) + '</td><td class="c ch-d">' + esc(r.year == null ? '' : r.year) + '</td><td class="c">' + chip(r) + '</td><td class="c ch-d">' + esc(r.ended_on) + '</td>' +
          '<td>' + finCell(r) + '</td><td>' + teamsCell(r) + '</td><td>' + teamCell(r) + '</td></tr>';
      }).join('');
    } else {
      h += '<colgroup><col style="width:186px"><col style="width:100px"><col><col style="width:58px"><col style="width:100px"><col style="width:104px"><col><col style="width:134px"></colgroup>' +
        '<thead><tr><th scope="col">기관</th><th scope="col">입찰 대상</th><th scope="col">공고명</th><th scope="col" class="c">연도</th><th scope="col" class="c">결과</th>' +
        '<th scope="col" class="c">끝난 날<span class="ch-srt" aria-label="최근 순">▾</span></th><th scope="col">사유</th><th scope="col">팀 / 담당</th></tr></thead><tbody>';
      h += arr(rows).map(function (r) {
        return '<tr class="ch-row" data-bid="' + esc(r.bid_case_id) + '"><td>' + nameCell(r) + '</td><td>' + esc(r.bid_subject_name) + '</td>' +
          '<td>' + (str(r.bid_title) ? '<span class="ch-clip2">' + esc(r.bid_title) + '</span>' : dash()) + '</td>' +
          '<td class="c ch-d">' + esc(r.year == null ? '' : r.year) + '</td><td class="c">' + chip(r) + '</td><td class="c ch-d">' + esc(r.ended_on) + '</td>' +
          '<td>' + reasonCell(r) + '</td><td>' + teamCell(r) + '</td></tr>';
      }).join('');
    }
    if (!arr(rows).length) h += '<tr class="ch-empty"><td colspan="8" role="status">' + esc(ext ? ch.MSG.emptyExt : ch.MSG.empty) + '</td></tr>';
    return h + '</tbody>';
  };

  function opts(list, cur, first) {
    return '<option value="">' + esc(first) + '</option>' + list.map(function (o) {
      return '<option value="' + esc(o[0]) + '"' + (str(o[0]) === str(cur) ? ' selected' : '') + '>' + esc(o[1]) + '</option>';
    }).join('');
  }
  // 조회 조건 줄. d = 응답, f = 지금 거르기 값, tab = 탭. 범위 선택은 선택지가 둘 이상(영업팀장)일 때만, 팀은 부서 전체일 때만.
  ch.barHtml = function (d, f, tab) {
    const g = f || ch.freshFilters(), data = d || {}, rows = arr(data.rows);
    const years = arr(data.years).map(function (y) { return [y, y]; });
    const bids = Array.from(new Set(rows.map(function (r) { return str(r.bid_subject_name); }).filter(Boolean))).sort(function (a, b) { return a.localeCompare(b, 'ko'); }).map(function (b) { return [b, b]; });
    const resList = arr(data.result_options).map(function (o) { return [o.result_cd, o.result_name]; });
    const teams = arr(data.teams).map(function (t) { return [t.team_cd, str(t.team_name) + (t.enabled === false ? ' (사용 중지)' : '')]; });
    const scopes = arr(data.scope_options).filter(function (s) { return s === 'team' || s === 'dept'; });
    let h = '';
    if (scopes.length > 1) h += '<label class="ch-f">범위 <select data-f="scope">' + scopes.map(function (s) { return '<option value="' + s + '"' + (s === data.scope ? ' selected' : '') + '>' + esc(SCOPE_LABEL[s]) + '</option>'; }).join('') + '</select></label>';
    h += '<label class="ch-f">연도 <select data-f="year">' + opts(years, g.year, '전체 연도') + '</select></label>' +
      '<label class="ch-f">기관명 <input type="search" data-f="q" placeholder="기관명 검색" value="' + esc(g.q) + '"></label>' +
      '<label class="ch-f">입찰 대상 <select data-f="bid">' + opts(bids, g.bid, '전체') + '</select></label>';
    if (tab === 'prep') h += '<label class="ch-f">구분 <select data-f="kind">' + opts([['GOAL', '목표'], ['WATCH', '관심']], g.kind, '전체') + '</select></label>';
    h += '<label class="ch-f">결과 <select data-f="res">' + opts(resList, g.res, '전체') + '</select></label>';
    if (teams.length) h += '<label class="ch-f">팀 <select data-f="team">' + opts(teams, g.team, '전체 팀') + '</select></label>';
    return h + '<span class="ch-cnt" id="ch-cnt" role="status"></span>';
  };

  // 상단 띠. view = loading|error|denied|ok. note = 화면이 잠깐 올리는 한 줄(기관 상세를 못 연 경우 등).
  ch.bandHtml = function (view, d, note) {
    let cls = '', text = '', retry = false, role = 'status';
    if (view === 'loading') { text = ch.MSG.loading; }
    else if (view === 'error') { cls = ' is-err'; text = ch.MSG.loadErr; retry = true; role = 'alert'; }
    else if (view === 'denied') { cls = ' is-err'; text = ch.MSG.denied; role = 'alert'; }
    else if (d && d.team_resolved === false) { cls = ' is-warn'; text = ch.MSG.noTeam; }
    else if (d && d.truncated) { cls = ' is-warn'; text = ch.truncatedMsg(arr(d.rows).length); }
    if (!text && note) { cls = ' is-warn'; text = note; }
    if (!text) return '';
    return '<p class="ch-band' + cls + '" role="' + role + '">' + esc(text) +
      (retry ? '<button type="button" class="ch-retry" data-act="retry">다시 불러오기</button>' : '') + '</p>';
  };

  // [제안서 작업] 상세 창 본문. sales = 담당자·결재자 이름이 오는 보기. 내려받기 단추는 서버가 download_url 을 준 파일(영업 계열)만, 그것도 이 건의 보호 주소일 때만.
  ch.workDetailHtml = function (d, bid) {
    const data = d || {};
    const finalNames = {};
    arr(data.final_files).forEach(function (f) { if (f) finalNames[str(f.name)] = true; });
    let h = '<dl><dt>입찰 대상</dt><dd>' + esc(data.bid_subject_name) + '</dd><dt>공고명</dt><dd>' + (str(data.bid_title) ? esc(data.bid_title) : '<span class="ch-dash">공고 없음</span>') + '</dd>' +
      '<dt>결과</dt><dd>' + chip(data) + '</dd><dt>끝난 날</dt><dd class="ch-d">' + esc(data.ended_on) + '</dd></dl>' +
      '<h3>팀별 결과물</h3><table class="ch-t"><colgroup><col style="width:120px"><col><col style="width:96px"></colgroup>' +
      '<thead><tr><th scope="col">팀</th><th scope="col">파일</th><th scope="col">상태</th></tr></thead><tbody>';
    const teams = arr(data.teams);
    h += teams.map(function (t) {
      const files = arr(t && t.files);
      const who = [t && t.assignee_name, t && t.approver_name].filter(Boolean).map(str);
      const fl = files.length ? '<ul class="ch-files">' + files.map(function (f) {
        const name = str(f && f.name), path = ch.downloadPath(f && f.download_url, bid, name);
        return '<li class="ch-file">' + esc(name) + (finalNames[name] && str(t.team) === '디자이너' ? '<span class="ch-tag">최종 확정본</span>' : '') +
          (path ? ' <button type="button" class="ch-lk" data-act="dl" data-url="' + esc(path) + '" data-name="' + esc(name) + '">내려받기</button>' : '') + '</li>';
      }).join('') + '</ul>' : '<span class="ch-dash">파일 없음</span>';
      return '<tr><td>' + esc(TEAM_SHORT[str(t && t.team)] || str(t && t.team)) + (who.length ? '<span class="ch-sub">' + esc(who.join(' / ')) + '</span>' : '') + '</td><td>' + fl + '</td><td>' + esc(ch.statusName(t && t.status)) + '</td></tr>';
    }).join('');
    if (!teams.length) h += '<tr class="ch-empty"><td colspan="3">' + esc(ch.MSG.empty) + '</td></tr>';
    return h + '</tbody></table>';
  };

  // ── DOM ─────────────────────────────────────────────────────────────
  let S = null, host = null, ac = null, seq = 0, saved = null, DG = null, dgSeq = 0, lastItem = '';
  function whoNow() { try { return String((root.store.loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!whoNow(); } catch (e) { return false; } }
  function $(id) { return host ? host.querySelector('#' + id) : null; }
  function isExtViewer() {
    try { return !!(root.nav && root.app && root.nav.isViewOnly(root.app.navContext())); } catch (e) { return false; }
  }
  function fresh(who, tab, itemId) {
    // 탭 단추는 응답(tabs)이 오기 전에도 자리가 있게 둔다 — 전산·디자이너는 처음부터 [제안서 작업] 하나만(서버가 제안 준비 탭을 403 으로 막는다)
    return { who: who, itemId: itemId, tab: tab, scope: '', tabs: isExtViewer() ? ['work'] : ['prep', 'work'], f: ch.freshFilters(), data: null, view: 'idle', note: '', keepOnce: false };
  }
  function getJson(url, button) {
    if (typeof fetch !== 'function') return Promise.resolve({ status: 'error', code: 0 });
    return fetch(url, { headers: { 'X-Screen-Id': ch.SCREEN, 'X-Button-Id': button } }).then(function (r) {
      if (!r.ok) return { status: r.status === 401 || r.status === 403 ? 'denied' : 'error', code: r.status };
      return r.json().then(function (d) { return { status: 'ok', data: d }; }, function () { return { status: 'error', code: r.status }; });
    }).catch(function () { return { status: 'error', code: 0 }; });
  }

  const SKELETON =
    '<div class="db-head ch-head"><h2 id="ch-title" tabindex="-1"></h2></div>' +
    '<div id="ch-band-box"></div>' +
    '<div><div class="ch-tabs" id="ch-tabs" role="tablist" aria-label="이력 종류"></div>' +
    '<div class="ch-hx" id="ch-panel" role="tabpanel"><div class="ch-bar" id="ch-bar" role="search" aria-label="조회 조건"></div>' +
    '<div class="ch-scroll"><table class="ch-t" id="ch-tb" aria-label="이력 목록"></table></div></div></div>';

  function setHtml(id, html) { const e = $(id); if (e) e.innerHTML = html; }
  function paintHead() {
    const t = $('ch-title'); if (t) t.textContent = TAB_LABEL[S.tab] || '';
    setHtml('ch-tabs', S.tabs.map(function (k) { return ch.tabHtml(k, k === S.tab); }).join(''));
    const pn = $('ch-panel'); if (pn) pn.setAttribute('aria-labelledby', 'ch-tab-' + S.tab);
  }
  function paintBand() { setHtml('ch-band-box', ch.bandHtml(S.view, S.data, S.note)); }
  function paintBar() { setHtml('ch-bar', S.view === 'ok' && S.data ? ch.barHtml(S.data, S.f, S.tab) : ''); }
  function paintTable() {
    const tb = $('ch-tb'); if (!tb) return;
    if (S.view !== 'ok' || !S.data) { tb.innerHTML = ''; return; }
    const list = ch.filterRows(S.data.rows, S.f, S.tab);
    tb.innerHTML = ch.tableHtml(S.tab, list, isExt());
    const c = $('ch-cnt'); if (c) c.innerHTML = '<b>' + list.length + '</b>건';
  }
  function isExt() { return !!(S && S.data && arr(S.data.tabs).length === 1 && S.data.tabs[0] === 'work' && S.data.scope === 'assigned'); }
  function paintAll() { paintHead(); paintBand(); paintBar(); paintTable(); }

  // 응답이 바뀌면(탭·범위·다시 불러오기) 없어진 선택지를 가리키는 거르기 값은 푼다.
  function normalizeFilters() {
    const d = S.data, f = S.f;
    if (f.year && arr(d.years).map(str).indexOf(str(f.year)) < 0) f.year = '';
    if (f.bid && !arr(d.rows).some(function (r) { return str(r.bid_subject_name) === f.bid; })) f.bid = '';
    if (f.res && !arr(d.result_options).some(function (o) { return str(o.result_cd) === f.res; })) f.res = '';
    if (f.team && !arr(d.teams).some(function (t) { return str(t.team_cd) === f.team; })) f.team = '';
  }
  function load(button) {
    if (!host || !S) return;
    const my = ++seq;
    S.view = 'loading'; S.note = ''; S.data = null;
    paintAll();
    if (!serverOk()) { done(my, { status: 'error', code: 0 }); return; }
    const url = LIST + '?tab=' + encodeURIComponent(S.tab) + (S.scope === 'team' || S.scope === 'dept' ? '&scope=' + S.scope : '');
    getJson(url, button).then(function (r) { done(my, r); });
  }
  function done(my, r) {
    if (my !== seq || !host || !S) return;
    if (r.status === 'ok' && r.data && typeof r.data === 'object' && Array.isArray(r.data.rows)) {
      S.data = r.data; S.view = 'ok';
      if (r.data.tab === 'prep' || r.data.tab === 'work') S.tab = r.data.tab;
      S.scope = str(r.data.scope);
      S.tabs = arr(r.data.tabs).filter(function (k) { return k === 'prep' || k === 'work'; });
      if (!S.tabs.length) S.tabs = [S.tab];
      normalizeFilters();
    } else {
      S.data = null; S.view = r.status === 'denied' ? 'denied' : 'error';
    }
    paintAll();
    const t = $('ch-title'); if (t && t.focus && !(S.refocus)) t.focus();
    if (S.refocus) { const e = host.querySelector(S.refocus); S.refocus = ''; if (e && e.focus) e.focus(); }
  }

  // ── 상세 ────────────────────────────────────────────────────────────
  function rowOf(bid) {
    const rows = S && S.data ? arr(S.data.rows) : [];
    for (let i = 0; i < rows.length; i += 1) if (str(rows[i].bid_case_id) === bid) return rows[i];
    return null;
  }
  function openPrep(bid) {
    if (!root.prep || !root.prep.openHistoryCase) return;
    S.note = ''; S.keepOnce = true;   // 기관 상세에서 돌아오면 탭·거르기를 이어 간다(unmount 가 saved 에 keep 을 남긴다)
    let ok = false;
    try { ok = !!root.prep.openHistoryCase(bid, S.itemId); } catch (e) { ok = false; }
    if (!ok && S) { S.keepOnce = false; S.note = ch.MSG.detailErr; paintBand(); }
  }
  function closeDlg() {
    if (!DG) return;
    const d = DG; DG = null; dgSeq += 1;
    if (root.dlg && root.dlg.close) root.dlg.close(d.ov, { restore: false });
    if (d.ov.parentNode) d.ov.parentNode.removeChild(d.ov);
  }
  function openWork(bid, row) {
    closeDlg();
    const my = ++dgSeq;
    const ov = document.createElement('div');
    ov.className = 'modal-overlay ch-dlg';
    ov.innerHTML = '<div class="dlg dlg--wide" role="dialog" aria-modal="true" aria-labelledby="ch-dlg-t">' +
      '<header class="dlg-bar"><h2 class="dlg-t" id="ch-dlg-t" tabindex="-1"></h2><span class="ch-tag">읽기 전용</span></header>' +
      '<div class="dlg-note"><p class="dlg-err" id="ch-dlg-err" role="alert"></p></div>' +
      '<div class="dlg-body" id="ch-dlg-b" role="status"></div>' +
      '<footer class="dlg-foot">' + (row && row.can_view_detail ? '<button type="button" class="ch-go" data-act="detail">기관 상세 열기</button>' : '') +
      '<button type="button" data-act="close">닫기</button></footer></div>';
    ov.querySelector('#ch-dlg-t').textContent = '제안서 작업이력 — ' + str(row && row.institution_name);
    ov.querySelector('#ch-dlg-b').textContent = ch.MSG.loading;
    document.body.appendChild(ov);
    DG = { ov: ov, bid: bid, my: my };
    ov.addEventListener('click', onDlgClick);
    if (root.dlg && root.dlg.open) root.dlg.open(ov, { onClose: function () { if (DG && DG.ov === ov) DG = null; if (ov.parentNode) ov.parentNode.removeChild(ov); } });
    if (!serverOk()) { fillWork(my, { status: 'error' }); return; }
    getJson(LIST + '/work/' + encodeURIComponent(bid), 'row_open').then(function (r) { fillWork(my, r); });
  }
  function fillWork(my, r) {
    if (!DG || DG.my !== my) return;
    const body = DG.ov.querySelector('#ch-dlg-b'), err = DG.ov.querySelector('#ch-dlg-err');
    if (r.status === 'ok' && r.data && typeof r.data === 'object') {
      body.removeAttribute('role');
      body.innerHTML = ch.workDetailHtml(r.data, DG.bid);
      if (err) err.textContent = '';
    } else {
      body.textContent = '';
      if (err) err.textContent = r.status === 'denied' ? ch.MSG.denied : ch.MSG.workErr;
    }
  }
  function download(btn) {
    if (!DG) return;
    const bid = DG.bid, my = DG.my, name = btn.getAttribute('data-name') || '';
    const path = ch.downloadPath(btn.getAttribute('data-url') || '', bid, name);
    if (!path || typeof fetch !== 'function') return;
    const err = DG.ov.querySelector('#ch-dlg-err');
    btn.disabled = true;
    fetch(path, { headers: { 'X-Screen-Id': ch.SCREEN, 'X-Button-Id': 'file_download' }, redirect: 'error' }).then(function (r) {
      if (!r.ok) throw new Error('http ' + r.status);
      return r.blob();
    }).then(function (blob) {
      if (!DG || DG.my !== my) return;
      const url = root.URL.createObjectURL(blob), a = document.createElement('a');
      a.href = url; a.download = name; document.body.appendChild(a); a.click(); a.remove();
      root.setTimeout(function () { root.URL.revokeObjectURL(url); }, 4000);
      if (err) err.textContent = '';
    }).catch(function () {
      if (DG && DG.my === my && err) err.textContent = ch.MSG.fileErr;
    }).then(function () { btn.disabled = false; });
  }
  function onDlgClick(e) {
    const b = e.target && e.target.closest ? e.target.closest('button[data-act]') : null;
    if (!b || !DG) return;
    const act = b.getAttribute('data-act');
    if (act === 'close') { if (root.dlg && root.dlg.requestClose) root.dlg.requestClose(DG.ov); else closeDlg(); return; }
    if (act === 'dl') { download(b); return; }
    if (act === 'detail') { const bid = DG.bid; closeDlg(); if (S) openPrep(bid); }
  }

  // ── 이벤트 ──────────────────────────────────────────────────────────
  function switchTab(tab) {
    if (!S || (tab !== 'prep' && tab !== 'work') || tab === S.tab || S.tabs.indexOf(tab) < 0) return;
    S.tab = tab; S.refocus = '#ch-tabs [aria-selected="true"]';
    load('refresh');
  }
  function onClick(e) {
    const t = e.target && e.target.closest ? e.target : null;
    if (!t || !S) return;
    const tab = t.closest('[role="tab"]');
    if (tab && host.contains(tab)) { switchTab(tab.getAttribute('data-tab')); return; }
    if (t.closest('[data-act="retry"]')) { S.refocus = '#ch-title'; load('refresh'); return; }
    const tr = t.closest('tr.ch-row');
    if (!tr || !host.contains(tr)) return;
    const bid = str(tr.getAttribute('data-bid')), row = validId(bid) ? rowOf(bid) : null;
    if (!row) return;
    if (S.tab === 'prep' && row.can_view_detail) openPrep(bid); else openWork(bid, row);
  }
  function onKeydown(e) {
    const t = e.target && e.target.closest ? e.target.closest('[role="tab"]') : null;
    if (!t || !S || !host || !host.contains(t)) return;
    const nx = ch.nextTab(S.tabs, t.getAttribute('data-tab'), e.key);
    if (!nx) return;
    e.preventDefault();
    if (nx !== S.tab) switchTab(nx);
  }
  function onChange(e) {
    const t = e.target;
    if (!t || !S || !t.getAttribute) return;
    const k = t.getAttribute('data-f');
    if (!k) return;
    if (k === 'scope') {
      if (t.value === 'team' || t.value === 'dept') { S.scope = t.value; S.refocus = '[data-f="scope"]'; load('refresh'); }
      return;
    }
    if (k === 'q' || !Object.prototype.hasOwnProperty.call(S.f, k)) return;
    S.f[k] = t.value; paintTable();
  }
  function onInput(e) {
    const t = e.target;
    if (!t || !S || !t.getAttribute || t.getAttribute('data-f') !== 'q') return;
    S.f.q = t.value; paintTable();
  }

  // 화면이 열릴 때마다 app.showSoon 이 부른다. itemId 가 처음 여는 탭을 정한다. 기관 상세에서 돌아오는 경우(saved.keep)만 탭·거르기를 잇는다.
  ch.mount = function (el, itemId) {
    if (typeof document === 'undefined') return;
    const target = el || document.getElementById('case-history-root');
    if (!target) return;
    if (host) ch.unmount();
    host = target; lastItem = str(itemId);
    const who = whoNow();
    const resume = !!(root.app && root.app.isResuming && root.app.isResuming());   // 열어 둔 탭으로 돌아옴 — 거르기를 이어 간다
    const keep = !!(saved && saved.who === who && saved.itemId === lastItem && (saved.keep || resume));
    S = keep ? saved.state : fresh(who, isExtViewer() ? 'work' : (ch.entryTab(lastItem) || 'prep'), lastItem);
    S.keepOnce = false; S.itemId = lastItem; S.refocus = '';
    saved = null;
    ac = typeof AbortController === 'function' ? new AbortController() : null;
    const o = ac ? { signal: ac.signal } : undefined;
    host.innerHTML = SKELETON;
    host.addEventListener('click', onClick, o);
    host.addEventListener('keydown', onKeydown, o);
    host.addEventListener('change', onChange, o);
    host.addEventListener('input', onInput, o);
    load(keep ? 'refresh' : 'open');
  };
  ch.unmount = function () {
    seq += 1;
    closeDlg();
    if (S && host) saved = { who: S.who, itemId: S.itemId, keep: !!S.keepOnce, state: S };
    if (ac) ac.abort();
    ac = null;
    if (host) host.innerHTML = '';
    host = null; S = null;
  };
  ch.forget = function () { saved = null; };
  // 계정이 바뀌면 앞 사용자의 응답·거르기를 버린다(app.onProfileChanged).
  ch.onProfileChange = function () {
    if (typeof document === 'undefined') return;
    const was = host;
    ch.unmount();
    saved = null;
    if (was && was.style.display !== 'none') ch.mount(was, lastItem);
  };

  if (isNode) module.exports = ch;
  else root.casehistory = ch;
})(typeof window !== 'undefined' ? window : globalThis);
