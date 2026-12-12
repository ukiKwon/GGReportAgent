(function (root) {
  'use strict';
  const isNode = typeof module !== 'undefined' && module.exports;
  const esc = (isNode ? require('./logic.js') : root.logic).esc;
  const proposalcheck = { SOON_ID: 'soon:최종 확인·제출' };
  const LIST = '/proposal-check';
  const STATUS = { NONE: '요청 전', PENDING: '제출 결재 대기', SUBMITTED: '제출 완료', REOPEN_PENDING: '취소 대기' };
  const BLOCK = {
    NOT_ASSIGNEE: '이 입찰의 영업 담당자만 제출 결재를 요청할 수 있습니다.',
    WATCH_CASE: '목표 기관으로 등록한 건만 제출 결재를 요청할 수 있습니다.',
    STATE: '현재 단계에서는 제출 결재를 요청할 수 없습니다.',
    SUBMIT_PENDING: '이미 제출 결재를 요청했습니다.',
    ALREADY_SUBMITTED: '이미 제출을 완료했습니다.',
    CASE_CLOSED: '종료된 입찰 건입니다.',
    SUBMIT_INCOMPLETE: '제출 결재 요청에 필요한 조건을 확인해 주세요.',
    WATCH_GOAL_REQUIRED: '관심 기관 건은 목표 기관이 된 뒤에 제출 결재를 요청할 수 있습니다. 목표 기관 결재를 요청하고, 승인되면 [제출 결재 요청]을 다시 누르세요.',   // 팝업을 못 열 때만 상태 줄로(NEXT 179)
    APPROVER_NOT_RESOLVED: '결재자를 정할 수 없습니다. 시스템 관리자에게 문의해 주세요.'
  };
  const TEAM = { '영업': '영업팀', '영업팀': '영업팀', SALES: '영업팀', '전산': '전산팀', '전산팀': '전산팀', IT: '전산팀' };
  let active = null;
  let saved = null;   // 화면을 떠날 때의 검색어·상태·열린 건 — 열어 둔 탭으로 돌아올 때만 이어 간다
  function me() {
    const s = root.store && root.store.loadSession ? root.store.loadSession() : null;
    return (s && s.emp) || '';
  }

  function str(value) { return value == null ? '' : String(value); }
  function items(value) { return Array.isArray(value) ? value.filter(Boolean) : []; }
  function cell(value) { return esc(str(value) || '—'); }
  function label(names, value) {
    return Object.prototype.hasOwnProperty.call(names, value) ? names[value] : str(value);
  }
  function validId(id) {
    const value = str(id);
    return /^[A-Za-z0-9._-]{1,64}$/.test(value) && value !== '.' && value !== '..' && !/\s/.test(value);
  }
  function isSales() {
    return root.nav.roleIn(root.nav.TEAM_ROLES, root.app.navContext());
  }
  function canSubmit(view, sales) {
    const sub = view.submission || {};
    // 12-11: 미충족 조건이 있어도 단추는 보인다 — 누르면 서버 409(SUBMIT_INCOMPLETE)의 빠진 과정을 붉은 상자로 알린다.
    return sales && view.read_only === false && sub.can_submit === true && sub.status === 'NONE' && !sub.submit_block;
  }

  // 현재 입찰 건과 파일 이름에 해당하는 보호된 내려받기 주소만 사용한다.
  function downloadPath(path, id, name) {
    if (typeof path !== 'string' || !validId(id)) return '';
    const match = /^\/proposal-check\/([A-Za-z0-9._-]+)\/download\?name=((?:[A-Za-z0-9._~-]|%[0-9A-Fa-f]{2})+)$/.exec(path);
    if (!match || match[0] !== path || match[1] !== str(id)) return '';
    try {
      const decoded = decodeURIComponent(match[2]);
      return decoded === name && decoded !== '.' && decoded !== '..' && !/[/\\\u0000-\u001f\u007f-\u009f]/.test(decoded) ? path : '';
    } catch (_) { return ''; }
  }

  function filesHtml(files, bid) {
    const rows = items(files).map(function (file) {
      const path = downloadPath(file.download_url, bid, file.name);
      const name = cell(file.name);
      const fileName = path ? '<button type="button" class="rs-link" data-download="' + esc(path) +
        '" data-name="' + name + '" aria-label="' + name + ' 내려받기">' + name + '</button>' : name;
      return '<li>' + fileName + (file.status ? ' <span class="pc-muted">(' + esc(file.status) + ')</span>' : '') + '</li>';
    });
    return rows.length ? '<ul class="pc-files">' + rows.join('') + '</ul>' : '—';
  }
  function filterRows(rows, query, status) {
    const q = str(query).trim().toLowerCase();
    return rows.filter(function (row) {
      return (!status || row.submit_status === status) && [row.institution_name, row.bid_title].some(function (field) {
        return str(field).toLowerCase().includes(q);
      });
    });
  }
  function listHtml(s) {
    const rows = filterRows(s.rows, s.query, s.status);
    const options = Array.from(new Set(s.rows.map(function (row) { return row.submit_status; }).filter(Boolean)));
    return '<header class="pc-header db-head"><h2 tabindex="-1">제안서 확인</h2></header>' +
      '<form class="pc-filters" role="search" aria-label="제안서 조회">' +
      '<label>기관명·입찰 제목 <input type="search" name="query" value="' + esc(s.query) + '"></label>' +
      '<label>제출 상태 <select name="status"><option value="">전체</option>' + options.map(function (value) {
        return '<option value="' + esc(value) + '"' + (value === s.status ? ' selected' : '') + '>' + cell(label(STATUS, value)) + '</option>';
      }).join('') + '</select></label><button type="submit" class="rs-btn">조회</button></form>' +
      '<div class="pc-table"><table aria-label="제안서 목록"><thead><tr><th scope="col">기관명</th><th scope="col">입찰 제목</th>' +
      '<th scope="col">진행 상태</th><th scope="col">제출 상태</th><th scope="col">디자이너 최종본</th></tr></thead><tbody>' +
      rows.map(function (row) {
        const title = cell(row.bid_title);
        return '<tr><th scope="row">' + cell(row.institution_name) + '</th><td>' +
          '<button type="button" class="rs-link" data-case="' + esc(row.bid_case_id) + '">' + title + '</button></td><td>' +
          cell(row.state_name) + '</td><td>' + cell(label(STATUS, row.submit_status)) + '</td><td>' +
          filesHtml(row.final_files) + '</td></tr>';
      }).join('') + (rows.length ? '' : '<tr><td colspan="5">조회 조건에 맞는 입찰 건이 없습니다.</td></tr>') +
      '</tbody></table></div><p class="pc-muted" role="status">총 ' + rows.length + '건</p>';
  }
  function detailHtml(view, sales, busy, error, notice, missing) {
    const sub = view.submission || {};
    const bid = sales ? view.bid_case_id : '';
    const status = sub.reopen_pending_req_id ? 'REOPEN_PENDING' : sub.status;
    const requirements = items(missing).length ? items(missing) : items(sub.missing);
    return '<header class="pc-header db-head"><h2 tabindex="-1">' + cell(view.institution_name) + '</h2></header>' +
      '<p>' + cell(view.bid_title) + '</p>' +
      '<section class="pc-section"><h3>부서별 확인 및 결과물</h3>' +
      '<div class="pc-table"><table aria-label="부서별 확인 및 결과물"><thead><tr><th scope="col">부서</th><th scope="col">상태</th>' +
      (sales ? '<th scope="col">담당자</th><th scope="col">결재자</th>' : '') + '<th scope="col">결과물</th></tr></thead><tbody>' +
      ['영업팀', '전산팀'].map(function (team) {
        const rows = items(view.teams).filter(function (entry) { return label(TEAM, entry.team) === team; });
        return (rows.length ? rows : [{}]).map(function (row) {
          return '<tr><th scope="row">' + team + '</th><td>' + cell(row.status) + '</td>' +
            (sales ? '<td>' + cell(row.assignee_name) + '</td><td>' + cell(row.approver_name) + '</td>' : '') +
            '<td>' + filesHtml(row.files, bid) + '</td></tr>';
        }).join('');
      }).join('') + '</tbody></table></div></section>' +
      '<section class="pc-section"><h3>디자이너 최종본</h3>' + filesHtml(view.final_files, bid) + '</section>' +
      (status ? '<section class="pc-section"><h3>제출 상태</h3><p>' + cell(label(STATUS, status)) +
      (sub.submitted_on ? ' <span class="pc-muted">제출일 ' + esc(sub.submitted_on) + '</span>' : '') + '</p>' +
      (sales && sub.submit_block ? '<p>' + esc(label(BLOCK, sub.submit_block)) + '</p>' : '') +
      (sales && requirements.length ? '<p>미충족 조건</p><ul class="pc-missing">' + requirements.map(function (item) {
        return '<li>' + cell(item.label || item.code) + (item.detail ? ' (' + esc(item.detail) + ')' : '') + '</li>';
      }).join('') + '</ul>' : '') +
      (canSubmit(view, sales) ? '<button type="button" class="rs-btn" data-submit' + (busy ? ' disabled' : '') +
        '>' + (busy ? '요청 중…' : '제출 결재 요청') + '</button>' : '') + '</section>' : '') +
      messages(error, notice);
  }
  function messages(error, notice) {
    return (notice ? '<p role="status">' + esc(notice) + '</p>' : '') +
      (error ? '<p class="pc-alert" role="alert">' + esc(error) + '</p>' : '');
  }
  async function request(path, options) {
    const response = await root.fetch(path, options);
    if (response.ok) return response;
    const body = await response.json().catch(function () { return {}; }) || {};
    const detail = body.detail && typeof body.detail === 'object' ? body.detail : body;
    throw Object.assign(new Error(), {
      status: response.status, code: detail.code || body.code, missing: detail.missing || body.missing,
      display: detail.message || body.message || (typeof body.detail === 'string' ? body.detail : ''),
      goal_request: detail.goal_request, can_request_goal: detail.can_request_goal, goal_change_mode: detail.goal_change_mode   // 관심 건 409(WATCH_GOAL_REQUIRED, NEXT 179)
    });
  }
  // 관심 건 제출 409 → '목표 기관 결재 먼저' 팝업. 목록·상세 응답에 기관 id가 없어 결재 창을 열 때 건 상세(GET /bidcases/{id}/prep)에서 받아 온다. 못 열면 false.
  function openWatchGoal(s, p, error) {
    const g = root.guide, view = p.view || {};
    if (!g || !g.openWatchGoalFor) return false;
    const wd = g.watchGoalOf(error);
    if (!wd.state) return false;
    const recOf = function (instId) { return { institutionId: str(instId), name: str(view.institution_name), region: '' }; };
    return g.openWatchGoalFor({
      entry: 'check', fallback: '[data-submit]', screen: 'proposal_check', wd: wd,
      recAsync: function () {
        if (view.institution_id) return recOf(view.institution_id);
        return request('/bidcases/' + p.id + '/prep', { headers: { 'X-Screen-Id': 'prep_detail', 'X-Button-Id': 'open' } })
          .then(function (r) { return r.json(); }).then(function (j) { return recOf(j && j.institution_id); });
      },
      flash: function (text) {   // 알림 줄에 보이려면 다시 그려야 한다(F5 실패 알림용). 성공 경로는 뒤따르는 repaint 가 한 번 더 그린다
        if (!current(s, p)) return;
        p.notice = text; paint(s);
        const b = s.el.querySelector('[data-submit]'); if (b && b.focus) b.focus();
      },
      repaint: function () { if (current(s, p)) open(s, p.id, { notice: p.notice, focus: true }); },   // 다시 그린 뒤 커서는 제목으로(입구 단추는 상태가 바뀌어 없어질 수 있다)
      alive: function () { return current(s, p); }
    });
  }
  function errorText(error, fallback) {
    if (error.status === 401) return '로그인한 뒤 다시 시도해 주세요.';
    if (error.status === 403) return '이 작업을 할 권한이 없습니다.';
    if (error.status === 404) return '요청한 정보를 찾을 수 없습니다.';
    return (error.code && label(BLOCK, error.code) !== error.code ? label(BLOCK, error.code) : error.display) || fallback;
  }
  function current(s, page) { return active === s && s.page === page; }
  function paint(s) {
    const p = s.page;
    const back = p.id ? '<button type="button" class="rs-btn" data-back' + (p.busy ? ' disabled' : '') + '>목록</button> ' : '';
    const title = '<header class="pc-header db-head"><h2 tabindex="-1">제안서 확인</h2></header>';
    if (p.loading) {
      s.el.innerHTML = back + title + messages('', '불러오는 중…');
    } else if (p.view) {
      s.el.innerHTML = back + detailHtml(p.view, isSales(), p.busy, p.error, p.notice, p.missing);
    } else if (p.error) {
      s.el.innerHTML = back + title + messages(p.error, p.notice) +
        '<button type="button" class="rs-btn" data-retry>다시 불러오기</button>';
    } else {
      s.el.innerHTML = listHtml(s);
    }
  }
  async function open(s, id, options) {
    const p = Object.assign({ id: id, loading: true }, options);
    s.page = p;
    paint(s);
    try {
      const response = await request(id ? LIST + '/' + id : LIST);
      const body = await response.json();
      if (!current(s, p)) return;
      if (id) {
        if (!body || str(body.bid_case_id) !== id) throw new Error();
        p.view = body;
      } else {
        if (!body || !Array.isArray(body.items)) throw new Error();
        s.rows = items(body.items).filter(function (row) { return validId(row.bid_case_id); });
        if (s.status && !s.rows.some(function (row) { return row.submit_status === s.status; })) s.status = '';
      }
    } catch (error) {
      const msg = errorText(error, '제안서 정보를 불러오지 못했습니다. 다시 시도해 주세요.');
      p.error = p.error ? p.error + ' ' + msg : msg;
    }
    if (!current(s, p)) return;
    p.loading = false;
    paint(s);
    if (p.focus) s.el.querySelector('h2').focus();
  }
  async function submit(s, p) {
    if (p.busy || !p.view || !canSubmit(p.view, isSales())) return;
    p.busy = true;
    p.error = '';
    p.missing = [];
    paint(s);
    try {
      await request('/bidcases/' + p.id + '/prep/proposal-submit', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'X-Screen-Id': 'proposal_check', 'X-Button-Id': 'proposal_submit' },
        body: '{}'
      });
    } catch (error) {
      if (!current(s, p)) return;
      p.busy = false;
      if (error.status === 409 && error.code === 'WATCH_GOAL_REQUIRED') {   // 관심 건(NEXT 179): 본문 메시지 줄 대신 팝업. 팝업을 못 열 때만 상태 줄로
        p.error = ''; p.missing = [];
        paint(s);
        if (!openWatchGoal(s, p, error)) { p.error = errorText(error, ''); paint(s); }
        return;
      }
      p.error = errorText(error, '제출 결재를 요청하지 못했습니다.');
      p.missing = items(error.missing);
      if (error.status === 409 || error.status === 403) {
        await open(s, p.id, { error: p.error, missing: p.missing, focus: true });
      } else {
        paint(s);
        s.el.querySelector('h2').focus();
      }
      return;
    }
    if (current(s, p)) await open(s, p.id, { notice: '제출 결재를 요청했습니다.', focus: true });
  }
  async function download(s, p, button) {
    const path = downloadPath(button.dataset.download, p.id, button.dataset.name);
    if (!path || !p.view || !isSales()) return;
    button.disabled = true;
    try {
      const blob = await (await request(path, { redirect: 'error' })).blob();
      if (!current(s, p) || !isSales()) return;
      const url = root.URL.createObjectURL(blob);
      const link = root.document.createElement('a');
      link.href = url;
      link.download = button.dataset.name;
      root.document.body.appendChild(link);
      link.click();
      link.remove();
      root.setTimeout(function () { root.URL.revokeObjectURL(url); }, 4000);
    } catch (error) {
      if (!current(s, p)) return;
      p.error = errorText(error, '파일을 내려받지 못했습니다.');
      paint(s);
    } finally {
      button.disabled = false;
    }
  }
  proposalcheck.mount = function (el) {
    if (active && active.el === el) return;
    proposalcheck.unmount();
    const keep = saved && saved.who === me() && root.app && root.app.isResuming && root.app.isResuming() ? saved : null;
    saved = null;
    const s = active = { el: el, rows: [], query: keep ? keep.query : '', status: keep ? keep.status : '' };
    el.onclick = function (event) {
      const button = event.target.closest('button');
      if (!button || active !== s) return;
      const p = s.page;
      if (button.hasAttribute('data-back') && !p.busy) open(s, '', { focus: true });
      if (button.hasAttribute('data-retry')) open(s, p.id, { notice: p.notice, focus: true });
      if (validId(button.dataset.case)) open(s, button.dataset.case, { focus: true });
      if (button.hasAttribute('data-submit')) submit(s, p);
      if (button.hasAttribute('data-download')) download(s, p, button);
    };
    el.onsubmit = function (event) {
      event.preventDefault();
      s.query = event.target.elements.query.value;
      s.status = event.target.elements.status.value;
      paint(s);
      s.el.querySelector('button[type="submit"]').focus();
    };
    open(s, keep ? keep.id : '');
  };
  proposalcheck.forget = function () { saved = null; };
  proposalcheck.unmount = function () {
    if (!active) return;
    saved = { who: me(), query: active.query, status: active.status, id: active.page ? str(active.page.id) : '' };
    active.el.onclick = null;
    active.el.onsubmit = null;
    active.el.innerHTML = '';
    active = null;
  };
  proposalcheck.onProfileChange = function () {
    if (!active) return;
    const el = active.el;
    proposalcheck.unmount();
    proposalcheck.mount(el);
  };

  if (isNode) module.exports = Object.assign(proposalcheck, { canSubmit, downloadPath, detailHtml, filterRows });
  else root.proposalcheck = proposalcheck;
})(typeof window === 'undefined' ? globalThis : window);
