(function (root) {
  'use strict';
  // 이력 화면(NEXT 184, 2026-12-14): 제안 준비이력·제안서 작업이력 = 한 화면의 두 탭. 끝난 목표 건(협약 완료·탈락·중단·협약 무산)을 읽기 전용으로 모아 본다.
  // 서버: CaseHistoryController — GET /case-history?tab=prep|work&scope=team|dept, GET /case-history/work/{bid}(+/download, +/detail). 화면·버튼 식별자 case_history · open|refresh|row_open|file_download|detail_view.
  // 규격: 시안 A(docs/design/2026-12-14_이력화면_시안/시안A.html), 규칙 docs/화면규칙/제안 준비이력.md. 안내 문구는 본문에 두지 않는다(상단 띠·창만).
  // 열 거르기(연도·기관명·입찰 대상·구분·결과·팀)는 응답 안에서 이 화면이 한다 — 서버는 열람 범위만 정한다. 사유·기관명·공고명·파일명은 모두 esc().
  // 순수 부분(entryTab·filterRows·*Html·downloadPath)은 node 시험 대상, DOM 부분(mount 이하)은 브라우저 전용.
  const isNode = typeof module !== 'undefined' && module.exports;
  const esc = (isNode ? require('./logic.js') : root.logic).esc;
  const tblEmpty = isNode ? require('./tblempty.js') : root.tblEmpty;
  const skel = isNode ? require('./skel.js') : root.skel;
  const ch = {};

  // nav.js 의 HISTORY_PREP_ID·PROPOSAL_CHECK_ID 와 같아야 한다(시험이 대조). 같은 id 의 주소(final-submit)는 그대로다.
  ch.PREP_ID = 'soon:제안 준비이력';
  ch.WORK_ID = 'soon:최종 확인·제출';
  ch.SCREEN = 'case_history';
  ch.BUTTONS = ['open', 'refresh', 'row_open', 'file_download', 'detail_view'];
  const LIST = '/case-history';
  const TAB_LABEL = { prep: '제안 준비이력', work: '제안서 작업이력' };
  const SCOPE_LABEL = { team: '내 팀', dept: '부서 전체' };
  const RES_CLASS = { CONTRACTED: 'is-done', DROPPED: 'is-fail', STOPPED: 'is-stop', UNSIGNED: 'is-void' };   // 협약 완료 파랑 · 탈락 빨강 · 중단 회색 · 협약 무산 주황
  const RES_NAME = { CONTRACTED: '협약 완료', DROPPED: '탈락', STOPPED: '중단', UNSIGNED: '협약 무산' };
  const TEAM_ORDER = ['영업', '전산', '디자이너'];
  const TEAM_SHORT = { '영업': '영업', '전산': '전산', '디자이너': '디자인' };
  // 작업함 작업 상태(TASKS.STATUS) 표시 이름 — 작업함 화면 코드의 TAGS 와 같다. 끝까지 간 것만 진하게 둔다.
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

  // 표 머리(colgroup + thead) — 목록과 스켈레톤이 같은 머리를 쓴다(머리는 아는 것이라 진짜 글자).
  ch.headHtml = function (tab) {
    let h = '';
    if (tab === 'work') {
      h += '<colgroup><col><col style="width:104px"><col style="width:58px"><col style="width:100px"><col style="width:104px"><col style="width:192px"><col style="width:168px"><col style="width:134px"></colgroup>' +
        '<thead><tr><th scope="col">기관 / 공고명</th><th scope="col">입찰 대상</th><th scope="col" class="c">연도</th><th scope="col" class="c">결과</th>' +
        '<th scope="col" class="c">끝난 날<span class="ch-srt" aria-label="최근 순">▾</span></th><th scope="col">디자이너 최종 확정본</th><th scope="col" class="c">팀별 결과물</th><th scope="col">팀 / 담당</th></tr></thead>';
    } else {
      h += '<colgroup><col style="width:186px"><col style="width:100px"><col><col style="width:58px"><col style="width:100px"><col style="width:104px"><col><col style="width:134px"></colgroup>' +
        '<thead><tr><th scope="col">기관</th><th scope="col">입찰 대상</th><th scope="col">공고명</th><th scope="col" class="c">연도</th><th scope="col" class="c">결과</th>' +
        '<th scope="col" class="c">끝난 날<span class="ch-srt" aria-label="최근 순">▾</span></th><th scope="col">사유</th><th scope="col">팀 / 담당</th></tr></thead>';
    }
    return h;
  };
  // 로딩 자리 표 — 머리는 진짜, 몸통만 막대 7줄. 칸 모양은 실제 행(두 줄 칸은 막대 두 줄)에 맞춘다.
  const SK_WORK = [{ kind: 'line', lines: [0.6, 0.85], align: 'l', cls: 'l' }, { kind: 'line', w: 0.7 }, { kind: 'line', w: 0.5, align: 'c', cls: 'c' }, { kind: 'chip', w: 56, align: 'c', cls: 'c' },
    { kind: 'line', w: 0.6, align: 'c', cls: 'c' }, { kind: 'line', lines: [0.8, 0.5], align: 'l', cls: 'l' }, { kind: 'line', lines: [0.9, 0.7] }, { kind: 'line', lines: [0.7, 0.5] }];
  const SK_PREP = [{ kind: 'line', w: 0.7, align: 'l', cls: 'l' }, { kind: 'line', w: 0.7 }, { kind: 'line', lines: [0.85, 0.55], align: 'l', cls: 'l' }, { kind: 'line', w: 0.5, align: 'c', cls: 'c' },
    { kind: 'chip', w: 56, align: 'c', cls: 'c' }, { kind: 'line', w: 0.6, align: 'c', cls: 'c' }, { kind: 'line', lines: [0.85, 0.5], align: 'l', cls: 'l' }, { kind: 'line', lines: [0.7, 0.5] }];
  ch.SK_ROWS = 7;
  ch.skeletonTableHtml = function (tab) { return ch.headHtml(tab) + skel.rowsHtml(tab === 'work' ? SK_WORK : SK_PREP, ch.SK_ROWS); };

  // 표(탭별 8열). ext = 전산·디자이너(담당자 이름·사유가 비어 오는 보기).
  ch.tableHtml = function (tab, rows, ext) {
    let h = ch.headHtml(tab) + '<tbody>';
    if (tab === 'work') {
      h += arr(rows).map(function (r) {
        return '<tr class="ch-tr" data-bid="' + esc(r.bid_case_id) + '"><td class="l">' + nameCell(r) + (str(r.bid_title) ? '<span class="ch-sub ch-clip2">' + esc(r.bid_title) + '</span>' : '') + '</td>' +
          '<td>' + esc(r.bid_subject_name) + '</td><td class="c ch-d">' + esc(r.year == null ? '' : r.year) + '</td><td class="c">' + chip(r) + '</td><td class="c ch-d">' + esc(r.ended_on) + '</td>' +
          '<td class="l">' + finCell(r) + '</td><td>' + teamsCell(r) + '</td><td>' + teamCell(r) + '</td></tr>';
      }).join('');
    } else {
      h += arr(rows).map(function (r) {
        return '<tr class="ch-tr" data-bid="' + esc(r.bid_case_id) + '"><td class="l">' + nameCell(r) + '</td><td>' + esc(r.bid_subject_name) + '</td>' +
          '<td class="l">' + (str(r.bid_title) ? '<span class="ch-clip2">' + esc(r.bid_title) + '</span>' : dash()) + '</td>' +
          '<td class="c ch-d">' + esc(r.year == null ? '' : r.year) + '</td><td class="c">' + chip(r) + '</td><td class="c ch-d">' + esc(r.ended_on) + '</td>' +
          '<td class="l">' + reasonCell(r) + '</td><td>' + teamCell(r) + '</td></tr>';
      }).join('');
    }
    if (!arr(rows).length) h += tblEmpty.rowHtml(8, { text: ext ? ch.MSG.emptyExt : ch.MSG.empty, cls: 'ch-empty' });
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
    if (view === 'loading') return '';   // 로딩은 표의 스켈레톤이 말한다 — 상단 띠에 글자를 두지 않는다
    if (view === 'error') { cls = ' is-err'; text = ch.MSG.loadErr; retry = true; role = 'alert'; }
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
        return '<li class="ch-file">' + esc(name) + (finalNames[name] && str(t.team) === '디자이너' ? '<span class="ch-tag fin">최종 확정본</span>' : '') +
          (path ? ' <button type="button" class="ch-lk" data-act="dl" data-url="' + esc(path) + '" data-name="' + esc(name) + '">내려받기</button>' : '') + '</li>';
      }).join('') + '</ul>' : '<span class="ch-dash">파일 없음</span>';
      return '<tr><td>' + esc(TEAM_SHORT[str(t && t.team)] || str(t && t.team)) + (who.length ? '<span class="ch-sub">' + esc(who.join(' / ')) + '</span>' : '') + '</td><td class="l">' + fl + '</td><td>' + esc(ch.statusName(t && t.status)) + '</td></tr>';
    }).join('');
    if (!teams.length) h += tblEmpty.rowHtml(3, { text: '팀별 결과물이 없습니다.', cls: 'ch-empty' });
    return h + '</tbody></table>';
  };

  // ── [상세 확인] 읽기 전용 상세(시안 A, docs/design/2026-12-14_작업이력_상세확인_시안A.html) ──────────────
  // 응답(GET /case-history/work/{bid}/detail)만으로 그린다. 작업함 화면 코드를 가져다 쓰지 않고 작업함 API 도 부르지 않는다(보안 R9).
  // 서버 문자열(이름·파일명·메모·기관 이름)은 모두 esc(), 메모는 pre-wrap 텍스트. null 인 칸(다른 팀의 메모·점검)은 그리지 않는다. 쓰기 단추 없음.
  ch.MSG.detailViewErr = '상세 내용을 불러오지 못했습니다.';
  const GLYPH = {
    lock: '<rect x="2.5" y="5.5" width="7" height="5" rx="1"/><path d="M4 5.5V4a2 2 0 0 1 4 0v1.5"/>',
    ok: '<path d="M2.5 6.4 5 8.9 9.6 3.2"/>',
    tri: '<path d="M6 2.3 10.2 9.6H1.8Z"/>',
    chev: '<path d="M2 4 6 8 10 4"/>',
    file: '<path d="M3 1.5h4l2 2v7H3Z M7 1.5v2h2"/>'
  };
  function svg(n) { return '<svg class="ch-g" viewBox="0 0 12 12" aria-hidden="true" focusable="false">' + (GLYPH[n] || '') + '</svg>'; }
  const DEPT_STATUS = { NONE: '없음', REQUESTED: '요청받음', WORKING: '작업 중', SUBMITTED: '제출됨', APPROVED: '승인완료', UNKNOWN: '알 수 없음' };
  const APPR_STATE = { NONE: '없음', PENDING: '결재 대기', APPROVED: '승인', REJECTED: '반려', REOPENED: '다시 열림' };
  const APPR_KIND = { APPROVAL: '제안서 승인', DESIGN_CHECK: '디자인 확인', FINAL_SUBMIT: '최종 제출' };
  const CK_STATE = { PARTIAL: '일부만 점검', NOT_CHECKED: '점검 못함', ERROR: '점검 실패', STALE: '다시 점검 필요' };
  const LOC_NAME = { MASTER: '마스터·레이아웃', META: '문서 정보(제목·작성자)' };
  function locText(kind, no) {
    const k = str(kind);
    if (k === 'SLIDE') return '슬라이드 ' + str(no);
    if (k === 'NOTE') return '슬라이드 ' + str(no) + ' 노트';
    if (k === 'PAGE') return str(no) + '쪽';
    return LOC_NAME[k] || '차트·도표·메모';
  }
  function statusText(s) {
    const k = str(s);
    if (Object.prototype.hasOwnProperty.call(DEPT_STATUS, k)) return DEPT_STATUS[k];
    return ch.statusName(k);
  }
  function dateOf(v) { return str(v).slice(0, 10); }
  function stamp(v) { return str(v).slice(0, 16).replace('T', ' '); }
  function sc(label, cls) {
    return '<span class="ch-sc' + (cls ? ' ' + cls : '') + '">' + (cls === 'ok' || cls === 'acked' ? svg('ok') : cls === 'open' ? svg('tri') : '') + esc(label) + '</span>';
  }
  function statusChip(s, done) { return sc(statusText(s), done ? 'ok' : ''); }
  function fileRow(name, tag, extra) {
    return '<li class="ch-fr">' + svg('file') + '<span class="ch-fn">' + esc(name) + '</span>' + (tag || '') + (extra || '') + '</li>';
  }

  // 접기·펼치기 하나: 제목 단추(aria-expanded·aria-controls) + 본문. 기본 펼침. tag = 제목 단계(h3·h4·h5·h6), 단추는 그 안에 둔다(Enter·Space 는 단추 기본 동작).
  function section(ctr, tag, title, summary, body, cls) {
    ctr.n += 1;
    const id = 'chd-' + ctr.n;
    return '<div class="ch-sx' + (cls ? ' ' + cls : '') + '"><div class="ch-sh"><' + tag + ' class="ch-hh"><button type="button" class="ch-tg" data-act="tg" aria-expanded="true" aria-controls="' + id + '">' +
      svg('chev') + esc(title) + '</button></' + tag + '>' + (summary || '') + '</div><div class="ch-sb" id="' + id + '">' + body + '</div></div>';
  }
  // 접기 토글(DOM 이 아닌 객체도 받도록 doc 을 넘긴다). 바뀐 펼침 상태를 돌려준다.
  ch.toggleSection = function (btn, doc) {
    if (!btn || !btn.getAttribute) return null;
    const open = btn.getAttribute('aria-expanded') !== 'true';
    btn.setAttribute('aria-expanded', String(open));
    const target = doc && doc.getElementById ? doc.getElementById(btn.getAttribute('aria-controls')) : null;
    if (target) target.hidden = !open;
    return open;
  };

  function approvalRow(label, a) {
    if (!a || typeof a !== 'object') return '';
    const st = str(a.state), cls = st === 'APPROVED' ? 'ok' : st === 'PENDING' || st === 'REJECTED' || st === 'REOPENED' ? 'open' : '';
    return '<dt>' + esc(label) + '</dt><dd>' + sc(Object.prototype.hasOwnProperty.call(APPR_STATE, st) ? APPR_STATE[st] : st, cls) +
      (str(a.by_name) ? '<span class="ch-who">' + esc(a.by_name) + '</span>' : '') + (str(a.at) ? '<span class="ch-d ch-who">' + esc(dateOf(a.at)) + '</span>' : '') + '</dd>';
  }
  function peopleHtml(dep, viewerAssigned) {
    const names = arr(dep.people).map(function (p) { return p && p.name; }).filter(Boolean).map(str);
    if (!names.length) return '';
    return '<span class="ch-ppl">' + names.map(function (nm) {
      const me = viewerAssigned && dep.own === true;
      return '<span class="ch-pn' + (me ? ' me' : '') + '">' + esc(nm) + (me ? '<span class="ch-sr"> (나)</span>' : '') + '</span>';
    }).join('') + '</span>';
  }
  function hitsTable(f) {
    const hits = arr(f.hits).filter(Boolean);
    return '<table class="ch-t ch-hits"><caption class="ch-sr">' + esc(str(f.name)) + '에서 찾은 다른 기관 이름</caption>' +
      '<colgroup><col style="width:128px"><col><col style="width:152px"><col style="width:64px"><col style="width:176px"></colgroup>' +
      '<thead><tr><th scope="col">상태</th><th scope="col">기관 이름</th><th scope="col">위치</th><th scope="col">횟수</th><th scope="col">표시</th></tr></thead><tbody>' +
      hits.map(function (h) {
        const acked = h.acked === true;
        return '<tr class="' + (acked ? 'acked' : 'open') + '"><td>' + (acked ? sc('의도한 언급', 'acked') : sc('확인 안 함', 'open')) + '</td>' +
          '<td class="l">' + (str(h.inst_name) ? esc(h.inst_name) : '<span class="ch-dash">-</span>') + '</td><td>' + esc(locText(h.loc_kind, h.loc_no)) + '</td><td class="ch-d">' + esc(h.count == null ? '' : h.count) + '</td>' +
          '<td>' + (acked && (str(h.acked_by_name) || str(h.acked_at)) ? esc(str(h.acked_by_name)) + (str(h.acked_at) ? ' <span class="ch-d">' + esc(dateOf(h.acked_at)) + '</span>' : '') : '<span class="ch-dash">-</span>') + '</td></tr>';
      }).join('') + '</tbody></table>';
  }
  function checkBody(ctr, ck) {
    const files = arr(ck.files).filter(Boolean);
    if (!files.length) return '<p class="ch-dash">점검한 파일이 없습니다.</p>';
    return files.map(function (f) {
      const hits = arr(f.hits).filter(Boolean), un = Number(f.unconfirmed_count) || 0, ak = Number(f.acked_count) || 0, st = str(f.state);
      let chips = '';
      if (un > 0) chips += sc('확인 필요 ' + un, 'open');
      if (ak > 0) chips += sc('확인함 ' + ak, 'acked');
      if (!hits.length) chips += sc(Object.prototype.hasOwnProperty.call(CK_STATE, st) ? CK_STATE[st] : '찾은 이름 없음', 'acked');
      else if (Object.prototype.hasOwnProperty.call(CK_STATE, st)) chips += sc(CK_STATE[st], '');
      const note = str(f.reason) ? '<p class="ch-sub">' + esc(str(f.reason)) + '</p>' : '';
      const when = str(f.checked_at) ? '<p class="ch-sub">점검 <span class="ch-d">' + esc(stamp(f.checked_at)) + '</span></p>' : '';
      if (!hits.length) return '<div class="ch-fx"><div class="ch-sh">' + svg('file') + '<span class="ch-fn">' + esc(str(f.name)) + '</span>' + chips + '</div>' + note + when + '</div>';
      return '<div class="ch-fx">' + section(ctr, 'h6', str(f.name), '<span class="ch-sum">' + chips + '</span>', when + note + hitsTable(f), 'sub') + '</div>';
    }).join('');
  }
  function deptCard(ctr, dep, d, bid, viewerAssigned, finalNames) {
    const team = str(dep.team);
    const done = dep.status === 'APPROVED';
    const label = team === '디자이너' && done && arr(d.final_files).length ? '확정' : statusText(dep.status);
    const files = arr(dep.files).filter(Boolean);
    let body = '';
    const list = files.length ? '<ul class="ch-files">' + files.map(function (f) {
      const nm = str(f.name);
      return fileRow(nm, team === '디자이너' && finalNames[nm] ? '<span class="ch-tag fin">최종 확정본</span>' : '', f.status ? '<span class="ch-fs">' + esc(statusText(f.status)) + '</span>' : '');
    }).join('') + '</ul>' : '<p class="ch-dash">파일 없음</p>';
    body += section(ctr, 'h5', '결과물', '', list, 'sub');
    if (dep.check && typeof dep.check === 'object') {
      const ck = dep.check, un = Number(ck.unconfirmed_count) || 0;
      const ak = arr(ck.files).reduce(function (s, f) { return s + (f ? Number(f.acked_count) || 0 : 0); }, 0);
      let sum = '';
      if (un > 0) sum += sc('확인 필요 ' + un, 'open');
      if (ak > 0) sum += sc('확인함 ' + ak, 'acked');
      if (!sum && ck.clean === true) sum = sc('찾은 이름 없음', 'acked');
      body += section(ctr, 'h5', '점검 결과', sum ? '<span class="ch-sum">' + sum + '</span>' : '', checkBody(ctr, ck), 'sub');
    }
    if (dep.memo != null) body += section(ctr, 'h5', '담당자 메모', '', str(dep.memo).trim() ? '<p class="ch-memo">' + esc(dep.memo) + '</p>' : '<p class="ch-dash">-</p>', 'sub');
    return section(ctr, 'h4', team, sc(label, done ? 'ok' : '') + peopleHtml(dep, viewerAssigned), body, 'card');
  }

  // 조회 조건 되돌림 한 줄 — [목록으로] 옆에 보인다.
  ch.keepText = function (f, d) {
    const g = f || ch.freshFilters(), parts = [];
    if (g.year) parts.push(str(g.year) + '년');
    if (g.res) {
      const o = arr(d && d.result_options).filter(function (x) { return x && str(x.result_cd) === g.res; })[0];
      parts.push(o ? str(o.result_name) : RES_NAME[g.res] || g.res);
    }
    if (g.bid) parts.push(g.bid);
    if (g.team) parts.push('팀 ' + g.team);
    if (str(g.q).trim()) parts.push('“' + str(g.q).trim() + '”');
    return parts.length ? '보던 조건 그대로: ' + parts.join(', ') : '보던 목록 그대로';
  };
  function backHtml(keep) {
    return '<div class="ch-dt-top"><button type="button" data-act="back" aria-label="목록으로 (' + esc(keep) + ')">← 목록으로</button><span class="ch-keep">' + esc(keep) + '</span></div>';
  }
  // 불러오는 중·실패·권한 없음 화면(목록으로는 항상 있다)
  ch.detailStateHtml = function (view, keep) {
    const text = view === 'denied' ? ch.MSG.denied : view === 'error' ? ch.MSG.detailViewErr : ch.MSG.loading;
    const bad = view === 'denied' || view === 'error';
    return backHtml(keep) + '<p class="ch-band' + (bad ? ' is-err' : '') + '" role="' + (bad ? 'alert' : 'status') + '">' + esc(text) + '</p>';
  };

  // opt = { canOpen: [제안서 작업이력 보기] 를 보일지, keep: 되돌림 문구 }
  ch.detailHtml = function (d, bid, opt) {
    const data = d || {}, o = opt || {}, ctr = { n: 0 };
    const assigned = str(data.viewer) === 'ASSIGNED';
    const depts = arr(data.depts).filter(Boolean);
    const finals = arr(data.final_files).filter(Boolean);
    const finalNames = {};
    finals.forEach(function (f) { finalNames[str(f.name)] = true; });
    let h = backHtml(str(o.keep) || '보던 목록 그대로');
    h += '<div class="ch-dt-head"><h2 id="ch-dt-title" tabindex="-1">' + esc(str(data.institution_name)) + ' — 제안서 작업 상세</h2>' + chip(data) +
      '<span class="ch-end">끝난 날 <span class="ch-d">' + esc(str(data.ended_on)) + '</span></span>' +
      (o.canOpen ? '<button type="button" class="ch-push" data-act="detail" data-bid="' + esc(bid) + '">제안서 작업이력 보기</button>' : '') + '</div>';
    const canDl = finals.concat(depts.reduce(function (a, dep) { return a.concat(arr(dep.files)); }, [])).some(function (f) { return !!(f && str(f.download_url)); });   // 내려받을 파일이 있을 때만 '내려받기'를 말한다(qa P3-1)
    h += '<div class="ch-ro" role="note">' + svg('lock') + '<span><b>읽기 전용</b> — 끝난 건이라 고칠 수 없습니다. ' +
      (assigned ? '다른 팀 결과물은 파일 이름과 상태만 보입니다.' : canDl ? '내려받기와 점검 결과 보기만 됩니다.' : '점검 결과 보기만 됩니다.') + '</span></div>';
    h += '<p class="ch-band is-err" id="ch-dt-err" role="alert"></p>';
    h += '<dl class="ch-kv"><div><dt>입찰 대상</dt><dd>' + esc(str(data.bid_subject_name)) + '</dd></div>' +
      '<div><dt>공고명</dt><dd>' + (str(data.bid_title) ? esc(data.bid_title) : '<span class="ch-dash">공고 없음</span>') + '</dd></div>' +
      '<div><dt>끝난 날</dt><dd class="ch-d">' + esc(str(data.ended_on)) + '</dd></div>' +
      '<div><dt>디자이너 최종 확정</dt><dd class="ch-d">' + (str(data.final_on) ? esc(dateOf(data.final_on)) : '<span class="ch-dash">-</span>') + '</dd></div></dl>';

    // 부서별 진행
    const apprs = depts.map(function (dep) {
      const a = dep.approval;
      return a ? approvalRow(str(dep.team) + ' ' + (APPR_KIND[str(a.kind)] || '결재'), a) : '';
    }).join('') + (data.final_submit ? approvalRow(APPR_KIND.FINAL_SUBMIT, data.final_submit) : '');
    let pt = '<table class="ch-t ch-pt"><caption class="ch-sr">부서별 마지막 단계와 결재 상태</caption><thead><tr>' +
      depts.map(function (dep) { return '<th scope="col">' + esc(str(dep.team)) + '</th>'; }).join('') + '<th scope="col">결재 상태</th></tr></thead><tbody><tr>' +
      depts.map(function (dep) {
        const done = dep.status === 'APPROVED';
        return '<td><div class="ch-cell">' + sc(done && str(dep.team) === '디자이너' && finals.length ? '확정' : statusText(dep.status), done ? 'ok' : '') + peopleHtml(dep, assigned) + '</div></td>';
      }).join('') + '<td class="l">' + (apprs ? '<dl class="ch-ap">' + apprs + '</dl>' : '<span class="ch-dash">-</span>') + '</td></tr></tbody></table>';
    if (!depts.length) pt = '<table class="ch-t"><tbody>' + tblEmpty.rowHtml(1, { text: '진행 기록이 있는 부서가 없습니다.', cls: 'ch-empty' }) + '</tbody></table>';
    h += section(ctr, 'h3', '부서별 진행', '', '<div class="ch-box">' + pt + '</div>', 'top');

    // 디자이너 최종 확정본
    const fl = finals.length ? '<ul class="ch-files ch-fl">' + finals.map(function (f) {
      const nm = str(f.name), p = ch.downloadPath(f.download_url, bid, nm);
      return fileRow(nm, '<span class="ch-tag fin">최종 확정본</span>', (f.status ? '<span class="ch-fs">' + esc(statusText(f.status)) + '</span>' : '') +
        (p ? '<button type="button" class="ch-lk" data-act="dl" data-url="' + esc(p) + '" data-name="' + esc(nm) + '">내려받기</button>' : ''));
    }).join('') + '</ul>' : '<p class="ch-dash">확정본 없음</p>';
    h += section(ctr, 'h3', '디자이너 최종 확정본', str(data.final_on) ? '<span class="ch-sum">확정 <span class="ch-d">' + esc(dateOf(data.final_on)) + '</span></span>' : '', fl, 'top');

    // 팀별 결과물(부서 카드)
    h += section(ctr, 'h3', '팀별 결과물', '', depts.length ? '<div class="ch-cards">' + depts.map(function (dep) { return deptCard(ctr, dep, data, bid, assigned, finalNames); }).join('') + '</div>' : '<p class="ch-dash">' + esc(ch.MSG.empty) + '</p>', 'top');
    return h + '<div class="ch-pad"></div>';
  };

  // ── DOM ─────────────────────────────────────────────────────────────
  let S = null, host = null, ac = null, gate = null, seq = 0, saved = null, DG = null, dgSeq = 0, dtSeq = 0, lastItem = '';
  function whoNow() { try { return String((root.store.loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!whoNow(); } catch (e) { return false; } }
  function $(id) { return host ? host.querySelector('#' + id) : null; }
  function isExtViewer() {
    try { return !!(root.nav && root.app && root.nav.isViewOnly(root.app.navContext())); } catch (e) { return false; }
  }
  function fresh(who, tab, itemId) {
    return { who: who, itemId: itemId, tab: tab, scope: '', f: ch.freshFilters(), data: null, view: 'idle', note: '', keepOnce: false, detail: null };
  }
  function getJson(url, button, timed) {
    if (typeof fetch !== 'function') return Promise.resolve({ status: 'error', code: 0 });
    const init = { headers: { 'X-Screen-Id': ch.SCREEN, 'X-Button-Id': button } };
    // 목록 GET만 30초 시간 제한(넘으면 아래 catch → 기존 오류 상태)
    const req = timed ? skel.timedFetch(function (u, i) { return fetch(u, i); }, url, init) : fetch(url, init);
    return req.then(function (r) {
      if (!r.ok) return { status: r.status === 401 || r.status === 403 ? 'denied' : 'error', code: r.status };
      return r.json().then(function (d) { return { status: 'ok', data: d }; }, function () { return { status: 'error', code: r.status }; });
    }).catch(function () { return { status: 'error', code: 0 }; });
  }

  const SKELETON =
    '<div class="db-head ch-head" id="ch-headbox"><h2 id="ch-title" tabindex="-1"></h2></div>' +
    '<div id="ch-band-box"></div>' +
    '<div id="ch-panelwrap">' +
    '<div class="ch-hx" id="ch-panel"><div class="ch-bar" id="ch-bar" role="search" aria-label="조회 조건"></div>' +
    '<div class="ch-scroll"><table class="ch-t" id="ch-tb" aria-label="이력 목록"></table></div></div></div>' +
    '<div id="ch-detail" class="ch-detail" hidden></div>';

  function setHtml(id, html) { const e = $(id); if (e) e.innerHTML = html; }
  function paintHead() { const t = $('ch-title'); if (t) t.textContent = TAB_LABEL[S.tab] || ''; }
  function paintBand() { setHtml('ch-band-box', ch.bandHtml(S.view, S.data, S.note)); }
  function paintBar() { setHtml('ch-bar', S.view === 'ok' && S.data ? ch.barHtml(S.data, S.f, S.tab) : ''); }
  function paintTable() {
    const tb = $('ch-tb'); if (!tb) return;
    if (S.view === 'loading') { tb.innerHTML = ch.skeletonTableHtml(S.tab); return; }   // 머리는 진짜, 몸통만 막대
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
  // 로딩 표시 시점: 처음·다시 불러오기 = 바로 스켈레톤, 범위 전환(mode 'switch') = 150ms 넘을 때만(그 전엔 옛 표 그대로).
  function frame() { return $('ch-panelwrap'); }
  function getGate() {
    if (!gate) gate = skel.gate({
      busy: function (on) { skel.sync(frame(), on, ''); },
      show: function () {
        if (!S) return;
        S.view = 'loading'; S.data = null; paintAll();
        skel.sync(frame(), true, TAB_LABEL[S.tab] || '이력');
      },
      slow: function (on) { skel.slowBand(frame(), on); } });
    return gate;
  }
  function endGate() { if (gate) { gate.end(); gate = null; } }
  function load(button, mode) {
    if (!host || !S) return;
    const my = ++seq;
    S.note = '';
    const g = getGate();
    if (mode === 'switch' && S.data && S.view === 'ok') { g.start('switch'); }
    else g.start('first');   // show()가 바로 스켈레톤을 그린다
    if (!serverOk()) { done(my, { status: 'error', code: 0 }); return; }
    const url = LIST + '?tab=' + encodeURIComponent(S.tab) + (S.scope === 'team' || S.scope === 'dept' ? '&scope=' + S.scope : '');
    getJson(url, button, true).then(function (r) { done(my, r); });
  }
  function done(my, r) {
    if (my !== seq || !host || !S) return;
    endGate();
    if (r.status === 'ok' && r.data && typeof r.data === 'object' && Array.isArray(r.data.rows)) {
      S.data = r.data; S.view = 'ok';
      if (r.data.tab === 'prep' || r.data.tab === 'work') S.tab = r.data.tab;
      S.scope = str(r.data.scope);
      normalizeFilters();
    } else {
      S.data = null; S.view = r.status === 'denied' ? 'denied' : 'error';
    }
    paintAll();
    // 작업 내용 창 등 모달이 열려 있으면 포커스를 옮기지 않는다(창 안에서 입력 중일 수 있다)
    const ae = typeof document !== 'undefined' ? document.activeElement : null;
    const modalOpen = !!DG || !!(ae && ae.closest && ae.closest('[role="dialog"]'));
    if (S.refocus && modalOpen) S.refocus = '';
    if (!modalOpen) {
      const t = $('ch-title'); if (t && t.focus && !(S.refocus)) t.focus();
      if (S.refocus) { const e = host.querySelector(S.refocus); S.refocus = ''; if (e && e.focus) e.focus(); }
    }
  }

  // ── 상세 ────────────────────────────────────────────────────────────
  function rowOf(bid) {
    const rows = S && S.data ? arr(S.data.rows) : [];
    for (let i = 0; i < rows.length; i += 1) if (str(rows[i].bid_case_id) === bid) return rows[i];
    return null;
  }
  ch.WORK_STEP = 'PREP_WRITE';   // [제안서 작업이력 보기]가 열 단계: 제안서 작성 구간의 '제안서 및 서류'(preptask.STEPS id)
  function openPrep(bid, stepId) {
    if (!root.prep || !root.prep.openHistoryCase) return;
    S.note = ''; S.keepOnce = true;   // 기관 상세에서 돌아오면 탭·거르기를 이어 간다(unmount 가 saved 에 keep 을 남긴다)
    let ok = false;
    try { ok = !!root.prep.openHistoryCase(bid, S.itemId, stepId || undefined); } catch (e) { ok = false; }
    if (!ok && S) { S.keepOnce = false; S.note = ch.MSG.detailErr; paintBand(); }
  }
  // [상세 확인]: 같은 메뉴 안에서 목록 대신 읽기 전용 상세를 보인다(주소·왼쪽 메뉴 그대로). 목록 상태(S.f·S.data)는 건드리지 않아 [목록으로] 가 조건을 그대로 돌려준다.
  function paintDetail() {
    const box = $('ch-detail'); if (!box || !S) return;
    const dt = S.detail, on = !!dt;
    ['ch-headbox', 'ch-band-box', 'ch-panelwrap'].forEach(function (id) { const e = $(id); if (e) e.hidden = on; });
    box.hidden = !on;
    if (on) endGate();   // 목록 틀이 숨겨지므로 틀 앞 8초 띠·낭독 문구([data-sk-slow]·[data-sk-sr])도 함께 거둔다
    if (!on) { box.innerHTML = ''; return; }
    const keep = ch.keepText(S.f, S.data);
    box.innerHTML = dt.view === 'ok' ? ch.detailHtml(dt.data, dt.bid, { canOpen: !!(dt.row && dt.row.can_view_work_stage), keep: keep }) : ch.detailStateHtml(dt.view, keep);
  }
  function focusDetail() {
    const e = $('ch-dt-title') || (host ? host.querySelector('#ch-detail [data-act="back"]') : null);
    if (e && e.focus) e.focus();
  }
  function openDetail(bid, row) {
    if (!S) return;
    const my = ++dtSeq;
    S.detail = { bid: bid, row: row || null, my: my, view: 'loading', data: null };
    paintDetail(); focusDetail();
    if (!serverOk()) { doneDetail(my, { status: 'error' }); return; }
    getJson(LIST + '/work/' + encodeURIComponent(bid) + '/detail', 'detail_view').then(function (r) { doneDetail(my, r); });
  }
  function doneDetail(my, r) {
    if (!S || !S.detail || S.detail.my !== my) return;
    if (r.status === 'ok' && r.data && typeof r.data === 'object' && !Array.isArray(r.data)) { S.detail.data = r.data; S.detail.view = 'ok'; }
    else S.detail.view = r.status === 'denied' ? 'denied' : 'error';
    paintDetail(); focusDetail();
  }
  function closeDetail() {
    if (!S || !S.detail) return;
    const bid = S.detail.bid;
    S.detail = null; dtSeq += 1;
    paintDetail();
    const e = validId(bid) ? host.querySelector('.ch-nm[data-bid="' + bid + '"]') : null;
    const t = e || $('ch-title');
    if (t && t.focus) t.focus();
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
      '<footer class="dlg-foot">' + (row && row.can_view_work_stage ? '<button type="button" class="ch-go" data-act="detail">제안서 작업이력 보기</button>' : '') +
      '<button type="button" class="ch-new" data-act="view">상세 확인</button>' +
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
  // 내려받기가 일어나는 자리: 작업 내용 창이 열려 있으면 그 창, 아니면 [상세 확인] 화면.
  function dlCtx() {
    if (DG) { const my = DG.my; return { bid: DG.bid, err: DG.ov.querySelector('#ch-dlg-err'), alive: function () { return !!DG && DG.my === my; } }; }
    if (S && S.detail) { const my = S.detail.my; return { bid: S.detail.bid, err: $('ch-dt-err'), alive: function () { return !!S && !!S.detail && S.detail.my === my; } }; }
    return null;
  }
  function download(btn) {
    const c = dlCtx();
    if (!c) return;
    const bid = c.bid, err = c.err, name = btn.getAttribute('data-name') || '';
    const path = ch.downloadPath(btn.getAttribute('data-url') || '', bid, name);
    if (!path || typeof fetch !== 'function') return;
    btn.disabled = true;
    fetch(path, { headers: { 'X-Screen-Id': ch.SCREEN, 'X-Button-Id': 'file_download' }, redirect: 'error' }).then(function (r) {
      if (!r.ok) throw new Error('http ' + r.status);
      return r.blob();
    }).then(function (blob) {
      if (!c.alive()) return;
      const url = root.URL.createObjectURL(blob), a = document.createElement('a');
      a.href = url; a.download = name; document.body.appendChild(a); a.click(); a.remove();
      root.setTimeout(function () { root.URL.revokeObjectURL(url); }, 4000);
      if (err) err.textContent = '';
    }).catch(function () {
      if (c.alive() && err) err.textContent = ch.MSG.fileErr;
    }).then(function () { btn.disabled = false; });
  }
  function onDlgClick(e) {
    const b = e.target && e.target.closest ? e.target.closest('button[data-act]') : null;
    if (!b || !DG) return;
    const act = b.getAttribute('data-act');
    if (act === 'close') { if (root.dlg && root.dlg.requestClose) root.dlg.requestClose(DG.ov); else closeDlg(); return; }
    if (act === 'dl') { download(b); return; }
    if (act === 'detail') { const bid = DG.bid; closeDlg(); if (S) openPrep(bid, ch.WORK_STEP); return; }
    if (act === 'view') { const bid = DG.bid, row = rowOf(bid); closeDlg(); if (S) openDetail(bid, row); }
  }

  // ── 이벤트 ──────────────────────────────────────────────────────────
  function onClick(e) {
    const t = e.target && e.target.closest ? e.target : null;
    if (!t || !S) return;
    if (t.closest('[data-act="retry"]')) { S.refocus = '#ch-title'; load('refresh'); return; }
    // [상세 확인] 화면의 단추들 — 접기·펼치기, 목록으로, 기관 상세 열기, 내려받기
    const act = t.closest('#ch-detail [data-act]');
    if (act && host.contains(act)) {
      const a = act.getAttribute('data-act');
      if (a === 'tg') ch.toggleSection(act, document);
      else if (a === 'back') closeDetail();
      else if (a === 'dl') download(act);
      else if (a === 'detail') { const bid = S.detail ? S.detail.bid : ''; if (validId(bid)) openPrep(bid, ch.WORK_STEP); }
      return;
    }
    const tr = t.closest('tr.ch-tr');
    if (!tr || !host.contains(tr)) return;
    const bid = str(tr.getAttribute('data-bid')), row = validId(bid) ? rowOf(bid) : null;
    if (!row) return;
    if (S.tab === 'prep' && row.can_view_detail) openPrep(bid); else openWork(bid, row);
  }
  function onChange(e) {
    const t = e.target;
    if (!t || !S || !t.getAttribute) return;
    const k = t.getAttribute('data-f');
    if (!k) return;
    if (k === 'scope') {
      if (t.value === 'team' || t.value === 'dept') { S.scope = t.value; S.refocus = '[data-f="scope"]'; load('refresh', 'switch'); }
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
    S.keepOnce = false; S.itemId = lastItem; S.refocus = ''; S.detail = null;   // 기관 상세·다른 탭에서 돌아오면 상세 확인이 아니라 목록(조건 유지)으로 온다
    dtSeq += 1;
    saved = null;
    ac = typeof AbortController === 'function' ? new AbortController() : null;
    const o = ac ? { signal: ac.signal } : undefined;
    host.innerHTML = SKELETON;
    host.addEventListener('click', onClick, o);
    host.addEventListener('change', onChange, o);
    host.addEventListener('input', onInput, o);
    load(keep ? 'refresh' : 'open');
  };
  ch.unmount = function () {
    seq += 1;
    endGate();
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
