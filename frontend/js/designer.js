(function (root) {
  'use strict';
  // 디자이너 전용 뷰 (계획 H, 스펙 §② 14). 7단계 이관 뒤 디자이너가 **무엇을 받았는지
  // 열어보고 작업물을 올리는** 화면이다. 그 전까지는 쪽지 통지만 있었다.
  //
  // 서버 모드 + 소속이 '디자이너'일 때만 뜬다(app.applyDesignerUI). 순수 로직과 DOM
  // 렌더를 나누고 순수부만 node --test로 고정한다.
  const designer = {};

  // export.js와 같은 방식으로 logic을 가져온다(브라우저는 전역, node는 require).
  const logic = (typeof require !== 'undefined') ? require('./logic.js') : root.logic;
  const roles = (typeof require !== 'undefined') ? require('./roles.js') : root.roles;
  const tblEmpty = (typeof require !== 'undefined') ? require('./tblempty.js') : root.tblEmpty;
  const skel = (typeof require !== 'undefined') ? require('./skel.js') : root.skel;
  const doccheck = (typeof require !== 'undefined') ? require('./doccheck.js') : root.doccheck;

  // ── 작업 첨부 내려받기 ───────────────────────────────────────────────
  // 서버가 /tasks/ 파일에 X-Emp-No를 요구한다 — window.open·<a href> 주소 열기는 헤더를 못 실어 401이 된다.
  // fetch(app.js installIdentityHeader 덮개가 헤더를 붙인다) → blob → <a download>. 결재함도 이 함수를 쓴다.
  designer.fileUrl = function (taskId, name) {
    return '/tasks/' + encodeURIComponent(taskId) + '/files/' + encodeURIComponent(name);
  };
  // showError(글): 화면의 오류 줄. env는 시험용(fetch·document·URL·setTimeout), 없으면 브라우저 전역.
  designer.downloadFile = function (taskId, name, showError, env) {
    const w = env || root;
    const errtext = (typeof require !== 'undefined') ? require('./errtext.js') : root.errtext;
    const failText = '파일을 내려받지 못했습니다.';
    return w.fetch(designer.fileUrl(taskId, name)).then(function (r) {
      if (!r.ok) {
        return r.json().catch(function () { return null; }).then(function (b) {
          const e = new Error(errtext.message(b && b.detail, failText + ' (' + r.status + ')'));
          e.fromServer = true; throw e;
        });
      }
      return r.blob().then(function (blob) {
        const url = w.URL.createObjectURL(blob);
        const a = w.document.createElement('a');
        a.href = url; a.download = name;
        w.document.body.appendChild(a);
        a.click();
        a.remove();
        w.setTimeout(function () { w.URL.revokeObjectURL(url); }, 4000);
      });
    }).catch(function (e) {
      showError(e && e.fromServer ? e.message : failText + ' 서버에 연결되지 않았습니다. 잠시 뒤 다시 시도하세요.');
    });
  };

  // ── 작업 읽기 실패 (NEXT 162) ─────────────────────────────────────────
  // 401·403을 빈 값으로 삼키면 '아직 받은 산출물이 없습니다'로 보인다 — 못 본 것과 없는 것을 나눈다.
  // 이모지 대신 쓰는 파일 글리프(DESIGN.md 아이콘 규칙: 이모지·문자 아이콘 없음). 12×12·획 1.4, 색은 글자색을 따른다.
  const FILE_GLYPH = '<svg width="12" height="12" viewBox="0 0 12 12" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false" style="vertical-align:-1px"><path d="M3 1.5h4l2 2v7H3Z M7 1.5v2h2"/></svg>';
  const READ_DENIED = '이 작업은 볼 수 있는 범위가 아닙니다.';
  const PKG_FAIL = '받은 산출물을 불러오지 못했습니다. 잠시 뒤 목록에서 작업을 다시 고르세요.';
  const FILES_FAIL = '작업물 목록을 불러오지 못했습니다. 잠시 뒤 목록에서 작업을 다시 고르세요.';
  const LOADING = '불러오는 중…';
  const READONLY_SCOPE_LINE = '보는 범위: 볼 수 있는 부서 전체 · 읽기 전용';
  const READONLY_HEAD = '읽기 전용', READONLY_TAIL = '업로드·제출은 담당자가 합니다';
  const READONLY_NOTE = READONLY_HEAD + ' — ' + READONLY_TAIL;
  designer.READONLY_NOTE = READONLY_NOTE;
  designer.OPEN_CASE_FAIL = '이 건의 기관 상세를 열 권한이 없습니다.';

  designer.readFailText = function (status, body, fallback) {
    if (status === 403) return READ_DENIED;
    if (status === 401) {
      const errtext = (typeof require !== 'undefined') ? require('./errtext.js') : root.errtext;
      return errtext.message(body && body.detail, '로그인이 필요합니다. 다시 로그인하세요.');
    }
    return fallback;
  };

  // → {data, denied, error}. 연결 실패(reject)는 부른 쪽 catch가 받는다. get은 시험용, 없으면 fetch.
  designer.readTask = function (url, fallback, get) {
    return (get ? get(url) : fetch(url)).then(function (r) {
      if (r.ok) return r.json().then(function (data) { return { data: data, denied: false, error: '' }; });
      return r.json().catch(function () { return null; }).then(function (b) {
        return { data: null, denied: r.status === 401 || r.status === 403,
          error: designer.readFailText(r.status, b, fallback) };
      });
    });
  };

  // ── 우선순위 (기능 ⑦) ────────────────────────────────────────────────
  // 새 컬럼을 두지 않고 **입찰일까지 남은 일수**로 매긴다(사용자 확정). 근거가 이미
  // 데이터에 있어 사람이 따로 관리하지 않아도 항상 맞다.
  //
  // 구간은 logic.computeUrgency(182/365/730일)를 쓰지 않는다 — 그건 *계약 만료*까지의
  // 척도라 작업 마감에는 터무니없이 길다. 지도의 임박도와 이 화면의 급함은 다른 것을
  // 재는 자라서, 같은 daysUntil을 쓰되 구간은 따로 둔다.
  designer.PRIORITY_LEVELS = ['urgent', 'soon', 'normal', 'later', 'unknown'];

  designer.priority = function (task, today) {
    const date = task && task.bid_date;
    if (!date) return { days: null, level: 'unknown', label: '미상', tentative: false };
    const days = logic.daysUntil(date, today || new Date());
    if (days === Infinity) return { days: null, level: 'unknown', label: '미상', tentative: false };

    let level = 'later';
    if (days <= 7) level = 'urgent';          // 지난 것(음수)도 여기 — 가장 급하다
    else if (days <= 30) level = 'soon';
    else if (days <= 90) level = 'normal';

    const label = days === 0 ? 'D-DAY' : (days > 0 ? 'D-' + days : 'D+' + (-days));
    return {
      days: days, level: level, label: label,
      // 예상일은 추측이다 — 확정일과 같은 무게로 보이면 안 된다(계획 D의 원칙).
      tentative: (task.schedule_confidence || '') !== '확정',
    };
  };

  designer.sortByPriority = function (tasks, today) {
    return (tasks || []).slice().sort(function (a, b) {
      const pa = designer.priority(a, today), pb = designer.priority(b, today);
      // 날짜 미상은 맨 뒤 — 모른다고 급한 것 앞에 세우면 순서가 거짓말이 된다.
      const da = pa.days === null ? Infinity : pa.days;
      const db = pb.days === null ? Infinity : pb.days;
      return da - db;
    });
  };

  // ── 목록 구분 (기능 ⑥·⑧) ───────────────────────────────────────────
  designer.buckets = function (tasks) {
    const out = { requested: [], working: [], done: [] };
    (tasks || []).forEach(function (t) {
      const s = t && t.status;
      if (s === '작성중') out.working.push(t);
      else if (s === '1차완료' || s === '2차완료') out.done.push(t);
      // 모르는 상태를 버리면 디자이너가 일감을 통째로 놓친다 — 요청받음으로 남긴다.
      else out.requested.push(t);
    });
    return out;
  };

  // ── 처리상태 태그 (기능 ⑨) ──────────────────────────────────────────
  const TAGS = {
    '대기': { cls: 'dg-tag wait', text: '요청받음' },
    '작성중': { cls: 'dg-tag work', text: '작업 중' },
    '1차완료': { cls: 'dg-tag sent', text: '제출됨' },
    '2차완료': { cls: 'dg-tag ok', text: '승인완료' },
  };

  designer.statusTag = function (status) {
    // 모르는 상태도 원문을 그대로 보여준다 — 빈칸으로 두면 무슨 상태인지 영영 모른다.
    return TAGS[status] || { cls: 'dg-tag', text: String(status == null ? '상태 미상' : status) };
  };

  // ── 이관 패키지 (기능 ①·②) ─────────────────────────────────────────
  // 예산팀은 실제로 없다(2026-12-08 사용자) — 남아 있는 옛 작업도 작업함에는 그리지 않는다.
  function isWorkTeam(team) { return team !== '예산'; }

  designer.handoffRows = function (payload) {
    return (((payload || {}).teams) || []).filter(function (t) { return isWorkTeam(t.team); }).map(function (t) {
      const content = t.draft_content || '';
      return {
        team: t.team,
        taskId: t.task_id || null,
        // 디자이너는 팀이 올린 파일을 **받아서** 작업한다 — 텍스트 작성물만 보여주면
        // 정작 받아야 할 실물이 화면에 없다(사용자 지적).
        files: designer.fileRows(t.files),
        working: !!t.working,
        tag: designer.statusTag(t.status),
        // ready는 '결재까지 끝난 것'이다. 화면이 강조를 다르게 주되 **감추지는 않는다** —
        // 감추면 디자이너가 다 받은 줄 안다(서버도 같은 이유로 거르지 않는다).
        ready: t.status === '2차완료',
        author: t.assignee || null,
        approver: t.approver || null,
        contact: t.contact || t.team,       // 문의 수신자는 서버가 골라 준다
        hasContent: content.length > 0,
        content: content,
      };
    });
  };

  designer.packageReady = function (payload) {
    const rows = designer.handoffRows(payload);
    if (!rows.length) return false;         // 팀이 없는 것은 '준비 완료'가 아니다
    return rows.every(function (r) { return r.ready; });
  };

  // ── 작업물 파일 ──────────────────────────────────────────────────────
  designer.sizeText = function (bytes) {
    const n = Number(bytes) || 0;
    if (n >= 1024 * 1024) return (n / 1024 / 1024).toFixed(1) + ' MB';
    if (n >= 1024) return (n / 1024).toFixed(1) + ' KB';
    return n + ' B';
  };

  designer.fileRows = function (files) {
    return (files || []).map(function (f) {
      return { name: f.name, size: f.size, sizeText: designer.sizeText(f.size),
        uploadedAt: (f.uploaded_at || '').slice(0, 19).replace('T', ' ') };
    });
  };

  // 아직 자기 일을 끝내지 않은 팀. 서버가 계산해 준 waiting_on이 정본이고
  // (server/routers/tasks.py의 같은 규칙), 없으면 팀별 working 플래그로 만든다.
  // 규칙 자체를 화면에서 다시 정의하지는 않는다.
  designer.waitingOn = function (payload) {
    const p = payload || {};
    if (Array.isArray(p.waiting_on)) return p.waiting_on.filter(isWorkTeam);
    return (p.teams || []).filter(function (t) { return t.working; })
      .map(function (t) { return t.team; }).filter(isWorkTeam);
  };

  designer.canSubmit = function (task, files, handoff) {
    if (!task) return false;
    if (task.status === '1차완료' || task.status === '2차완료') return false;
    if ((files || []).length === 0) return false;   // 빈손으로 내면 결재자가 볼 것이 없다
    // 팀이 아직 쓰고 있는데 그 위에서 만든 결과를 결재에 올리면 앞뒤가 안 맞는다
    // (사용자 지적). handoff를 모르면 이 조건은 건너뛴다 — 서버 가드가 최종 방어다.
    if (handoff && designer.waitingOn(handoff).length) return false;
    return true;
  };

  // 버튼을 왜 못 누르는지 한 문장으로. 비활성 버튼만 두면 이유를 영영 모른다.
  designer.submitBlockReason = function (task, files, handoff) {
    if (!task) return '';
    if (task.status === '1차완료' || task.status === '2차완료') {
      return '이미 제출했습니다.';
    }
    if ((files || []).length === 0) return '작업물을 하나 이상 업로드한 뒤 제출할 수 있습니다.';
    const waiting = handoff ? designer.waitingOn(handoff) : [];
    if (waiting.length) {
      const names = waiting.map(function (t) {
        const label = roles.partLabel(t);
        return label === t ? t + '팀' : label;
      });
      const josa = /파트$/.test(names[names.length - 1]) ? '가' : '이';
      return names.join(', ') + josa + ' 아직 작업 중입니다 — 끝난 뒤에 제출할 수 있습니다.';
    }
    return '';
  };

  // ── 렌더 ────────────────────────────────────────────────────────────
  // knowledge.js·chat.js와 같은 이유 — 폴백이 원문을 그대로 내보내면 XSS가 된다.
  function esc(s) {
    if (root.logic && root.logic.esc) return root.logic.esc(s);
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  function el(id) { return document.getElementById(id); }

  // ── 작업함 목록 표(2026-12-11 A안, GET /tasks/board) ────────────────────
  // 한 줄 = 내 파트 작업 1건. 부서 칸(영업·개발·디자이너)에 상태와 담당 이름, 결재 상태 2줄, 작업 상태 설명.
  // '내 상태' 필터·'열기' 열은 없다 — 줄을 누르면 아래에 자세히가 열린다(사용자 12-11). 범위·이름은 서버가 정한다.
  function own(map, key) { return Object.prototype.hasOwnProperty.call(map, key); }

  designer.boardUrl = function (scope) {
    return '/tasks/board?scope=' + (scope === 'team' ? 'team' : 'mine');
  };

  // 자세히·제출 가드가 읽는 필드만 옛 /tasks 목록 모양으로 맞춘다(status = 내 파트 칸의 상태).
  designer.boardTasks = function (payload) {
    const p = payload || {};
    return (p.items || []).map(function (it) {
      const mine = (it.depts || []).filter(function (d) { return d.mine_part; })[0] || {};
      return {
        task_id: it.task_id, bid_case_id: it.bid_case_id == null ? '' : String(it.bid_case_id), team: p.team || '', status: mine.status || null,
        institution_id: it.institution_id, institution_name: it.institution_name,
        bid_date: it.bid_date, schedule_confidence: it.schedule_confidence, is_mine: !!it.is_mine,
      };
    });
  };
  // 영업부장·임원은 작업함을 읽기만 한다(서버 TaskBoardService.VIEWER_ROLES와 같다) — 처음 범위도 '우리 팀 업무'.
  designer.isViewerRole = function (team) { return (root.nav && root.nav.TASKS_VIEWER_ROLES ? root.nav.TASKS_VIEWER_ROLES : ['영업부장', '임원']).indexOf(String(team == null ? '' : team).trim()) >= 0; };

  const BOARD_DEPTS = [['영업', '영업부서'], ['전산', '개발부서'], ['디자이너', '디자이너']];
  const STAGE_CHIP = {
    REQUESTED: ['요청받음', 'wait', 'tb-wait'], WORKING: ['작업 중', 'work', 'tb-work'],
    SUBMITTED: ['제출됨', 'chk', 'tb-sent'], APPROVED: ['승인완료', 'ok', 'tb-ok'],
  };
  const APPROVAL_LABEL = { APPROVAL: '내 결재', DESIGN_CHECK: '확인 요청', FINAL_SUBMIT: '최종 제출' };
  const APPROVAL_CHIP = {
    APPROVAL: { PENDING: ['대기', 'chk', 'tb-clock'], APPROVED: ['승인', 'ok', 'tb-ok'],
      REJECTED: ['반려', 'rej', 'tb-rej'], REOPENED: ['승인 취소', 'rej', 'tb-rej'] },
    DESIGN_CHECK: { PENDING: ['확인 중', 'chk', 'tb-clock'], APPROVED: ['확인함', 'ok', 'tb-ok'],
      REJECTED: ['다시 수정', 'rej', 'tb-rej'] },
    FINAL_SUBMIT: { PENDING: ['대기', 'chk', 'tb-clock'], APPROVED: ['승인', 'ok', 'tb-ok'],
      REJECTED: ['반려', 'rej', 'tb-rej'] },
  };
  const TURN_TODO = { WRITE: '작성해서 제출', FIX: '반려 사유를 보고 고쳐 다시 제출', SUBMIT_FINAL: '최종 제출 요청' };

  // 부서 칸의 상태 칩. 작업이 없으면 글자만, 모르는 상태는 원문을 그대로(빈칸으로 두지 않는다).
  designer.stageChip = function (dept) {
    const s = dept && dept.stage_cd;
    if (s && own(STAGE_CHIP, s)) return { text: STAGE_CHIP[s][0], cls: STAGE_CHIP[s][1], glyph: STAGE_CHIP[s][2] };
    if (!dept || s === 'NONE') return { text: '작업 없음', cls: 'none', glyph: '' };
    return { text: String(dept.status == null ? '상태 미상' : dept.status), cls: 'wait', glyph: 'tb-wait' };
  };

  // 결재 상태 한 줄. 모르는 종류·상태는 '올리기 전'으로 둔다(없는 결재를 지어내지 않는다).
  designer.approvalLine = function (a) {
    const kind = a && own(APPROVAL_LABEL, a.kind) ? a.kind : null;
    const label = kind ? APPROVAL_LABEL[kind] : '결재';
    const c = kind && a.state && own(APPROVAL_CHIP[kind], a.state) ? APPROVAL_CHIP[kind][a.state] : null;
    if (!c) return { label: label, text: '요청 전', cls: 'none', glyph: '', who: '', whoSr: '' };
    return { label: label, text: c[0], cls: c[1], glyph: c[2],
      who: a.by_name || a.by_role || '', whoSr: a.state === 'PENDING' ? ' (결재자)' : ' (처리자)' };
  };

  // 작업 상태 설명 {mine, head, note}. '내 차례'는 서버 turn=MINE 이고 내 업무(is_mine)일 때만.
  designer.turnLine = function (it, team) {
    const x = it || {}, ap = x.my_approval || {}, fin = x.final_submit || {};
    const who = ap.by_name || ap.by_role || '';
    if (x.turn === 'MINE') {
      let note = x.todo && own(TURN_TODO, x.todo) ? TURN_TODO[x.todo] : '';
      if (x.todo === 'FIX' && team === '디자이너') note = '다시 수정 의견을 보고 확정본 다시 업로드';
      return x.is_mine ? { mine: true, head: '내 차례', note: note } : { mine: false, head: '담당자 차례', note: note };
    }
    if (x.turn === 'DONE') return { mine: false, head: '끝남', note: '최종 제출 승인' };
    const w = x.wait_on;
    let note = '';
    if (w === 'SALES_APPROVAL') note = '영업부서 승인을 기다림';
    else if (w === 'MY_APPROVAL') note = (who ? who + ' ' : '') + (team === '디자이너' ? '확인' : '결재') + ' 대기';
    else if (w === 'FINAL_APPROVAL') note = '최종 결재 대기';
    else if (w === 'FINAL_SUBMIT') note = fin.state === 'PENDING' ? '최종 제출 결재' + (fin.by_name ? ' (' + fin.by_name + ')' : '') : '최종 제출을 기다림';
    else if (w === 'DESIGN') note = '디자이너 작업을 기다림';
    return { mine: false, head: '기다리는 중', note: note };
  };

  const BOARD_SPRITE = '<svg width="0" height="0" style="position:absolute" aria-hidden="true">' +
    '<symbol id="tb-wait" viewBox="0 0 12 12"><path d="M3 6h6"/></symbol>' +
    '<symbol id="tb-work" viewBox="0 0 12 12"><path d="M2 10l.6-2.4L8.2 2l1.8 1.8-5.6 5.6Z"/></symbol>' +
    '<symbol id="tb-sent" viewBox="0 0 12 12"><path d="M6 8.6V2.4M3.6 4.8 6 2.4l2.4 2.4M2 10.2h8"/></symbol>' +
    '<symbol id="tb-clock" viewBox="0 0 12 12"><circle cx="6" cy="6" r="4.4"/><path d="M6 3.6V6l1.7 1.2"/></symbol>' +
    '<symbol id="tb-ok" viewBox="0 0 12 12"><path d="M2.5 6.4 5 8.9 9.6 3.2"/></symbol>' +
    '<symbol id="tb-rej" viewBox="0 0 12 12"><path d="M4.2 2.4 2 4.6l2.2 2.2"/><path d="M2 4.6h5.2A2.8 2.8 0 0 1 7.2 10.2H5"/></symbol>' +
    '<symbol id="tb-tri" viewBox="0 0 12 12"><path d="M6 2.3 10.2 9.6H1.8Z"/></symbol></svg>';

  function chipHtml(c) {
    if (c.cls === 'none') return '<span class="tb-none">' + esc(c.text) + '</span>';
    return '<span class="tb-chip ' + c.cls + '"><svg class="tb-g" aria-hidden="true"><use href="#' + c.glyph + '"/></svg>' + esc(c.text) + '</span>';
  }

  function peopleHtml(people) {
    const list = people || [];
    if (!list.length) return '<span class="tb-ppl"><span class="tb-pn vac">담당 없음</span></span>';
    return '<span class="tb-ppl">' + list.map(function (p) {
      return '<span class="tb-pn' + (p.me ? ' me' : '') + '">' + esc(p.name) + (p.me ? '<span class="sr-only"> (나)</span>' : '') + '</span>';
    }).join('') + '</span>';
  }

  function dueHtml(it, today) {
    const p = designer.priority(it, today);
    const label = p.label + (p.tentative ? '?' : '');
    const tip = p.tentative ? ' title="입찰일이 예상값입니다(확정 아님)"' : '';
    const sr = p.tentative ? '<span class="sr-only"> (예상일)</span>' : '';
    const main = p.level === 'urgent'
      ? '<span class="tb-due"' + tip + '><svg class="tb-g" aria-hidden="true"><use href="#tb-tri"/></svg>' + esc(label) + sr + '</span>'
      : '<span class="tb-mono"' + tip + '>' + esc(label) + sr + '</span>';
    return main + (it.bid_date ? '<span class="tb-sub tb-mono">' + esc(it.bid_date) + '</span>' : '');
  }

  function approvalHtml(a) {
    const l = designer.approvalLine(a);
    return '<dt>' + esc(l.label) + '</dt><dd>' + chipHtml(l) +
      (l.who ? '<span class="tb-who">' + esc(l.who) + '<span class="sr-only">' + esc(l.whoSr) + '</span></span>' : '') + '</dd>';
  }

  function boardRowHtml(it, team, today, selectedId) {
    const id = it.task_id, on = id === selectedId;
    const cells = BOARD_DEPTS.map(function (b) {
      const d = (it.depts || []).filter(function (x) { return x.team === b[0]; })[0] || null;
      const me = b[0] === team, c = designer.stageChip(d);
      return '<td' + (me ? ' class="me"' : '') + '><span class="tb-dc">' + chipHtml(c) +
        (d && c.cls !== 'none' ? peopleHtml(d.people) : '') + '</span>' +
        (me ? '<span class="sr-only"> (내 파트)</span>' : '') + '</td>';
    }).join('');
    const t = designer.turnLine(it, team);
    return '<tr class="tb-row' + (on ? ' on' : '') + '" data-id="' + esc(id) + '">' +
      '<th scope="row"><button type="button" class="tb-open" data-id="' + esc(id) + '"' + (on ? ' aria-current="true"' : '') + '>' +
      esc(it.institution_name) + '</button></th><td>' + dueHtml(it, today) + '</td>' + cells +
      '<td><dl class="tb-ap">' + approvalHtml(it.my_approval) + approvalHtml(it.final_submit) + '</dl></td>' +
      '<td class="l"><span class="tb-turn ' + (t.mine ? 'mine' : 'wait') + '">' + esc(t.head) + '</span>' +
      '<span class="tb-desc">' + esc(t.note) + '</span></td></tr>';
  }

  // 로딩 스켈레톤 열(작업함 .tb 7열, 규격 6절 ④-a). 기관 왼쪽 70% / 제출 마감 56px / 부서 3열 칩 64 / 결재 칩 56 / 설명 75%
  // 실제 행이 두 줄(제출 마감 날짜+남은 일수, 결재 상태 칩 두 개, 설명 두 줄)이라 2·6·7열은 두 줄 막대로 높이를 맞춘다
  designer.SK_COLS = [{ th: true, kind: 'line', w: 0.7 }, { kind: 'line', lines: ['56px', '72px'] }, { kind: 'chip', w: 64 }, { kind: 'chip', w: 64 }, { kind: 'chip', w: 64 },
    { kind: 'line', lines: ['56px', '56px'] }, { kind: 'line', lines: [0.75, 0.55], cls: 'l' }];
  // payload = GET /tasks/board 응답(없으면 빈 표), scope = 'mine' | 'team'. o.loading = 몸통을 스켈레톤으로(머리·범위 단추·범례는 진짜)
  designer.boardHtml = function (payload, scope, today, selectedId, o) {
    const p = payload || {}, counts = p.counts || {}, items = p.items || [], team = p.team || '';
    const loading = !!(o && o.loading);
    const sc = scope === 'team' || p.read_only === true ? 'team' : 'mine';
    function scopeBtn(key, text) {
      return '<button type="button" class="tb-scope" data-scope="' + key + '" aria-pressed="' + (sc === key) + '">' + text +
        '<span class="tb-n">' + (loading && !payload ? '<span aria-hidden="true">' + skel.line('16px') + '</span>' : (Number(counts[key]) || 0)) + '</span></button>';
    }
    const head = '<th scope="col">기관·입찰 건</th><th scope="col">제출 마감</th>' + BOARD_DEPTS.map(function (b) {
      return b[0] === team
        ? '<th scope="col" class="me">' + b[1] + '<span class="tb-me-tag">내 파트</span></th>'
        : '<th scope="col">' + b[1] + '</th>';
    }).join('') + '<th scope="col">결재 상태</th><th scope="col">작업 상태 설명</th>';
    const widths = [152, 100, 132, 112, 112, 196, 164];
    const cols = '<colgroup>' + widths.map(function (w) { return '<col style="width:' + (w / 968 * 100).toFixed(2) + '%">'; }).join('') + '</colgroup>';
    const body = items.length
      ? items.map(function (it) { return boardRowHtml(it, team, today, selectedId); }).join('')
      : !payload ? ''   // 아직 못 받음(불러오는 중·실패)에는 0건 줄을 그리지 않는다
      : tblEmpty.rowHtml(7, { text: p.read_only === true ? '보이는 범위에 작업이 없습니다.' : !team ? '이 계정에는 맡는 작업이 없습니다.'
        : sc === 'team' ? '우리 팀에 배정된 작업이 없습니다.' : '배정받은 작업이 없습니다.' });
    const key = '<p class="tb-key"><span>부서 단계</span>' +
      ['REQUESTED', 'WORKING', 'SUBMITTED', 'APPROVED'].map(function (s) {
        return chipHtml({ text: STAGE_CHIP[s][0], cls: STAGE_CHIP[s][1], glyph: STAGE_CHIP[s][2] });
      }).join('<span aria-hidden="true">›</span>') + '<span>반려되면 작업 중으로 돌아가고, 결재 상태 칸에 반려가 남습니다.</span></p>';
    // 읽기 전용(영업부장·임원, 12-12 design 6-3): 범위가 하나뿐이면 단추 묶음 대신 글 한 줄 — '우리 팀'이 실제 범위(본부장 두 부서·대표 전 부서)와 다르다.
    const tools = p.read_only === true
      ? '<p class="tb-scopeline">' + READONLY_SCOPE_LINE + '</p>'
      : '<div class="tb-seg" role="group" aria-label="보는 범위">' + scopeBtn('mine', '내 업무') + scopeBtn('team', '우리 팀 업무') + '</div>';
    const demoScope = sc === 'team' && p.demo_scope === true
      ? '<p class="tb-scopeline">시연 범위: 내 제안 준비 현황의 공공기관팀 건 중 제안서 작업이 있는 건</p>' : '';
    return BOARD_SPRITE + '<div class="tb-tools">' + tools + demoScope + '</div>' +
      '<div class="tb-w"><table class="tb"><caption class="sr-only">' +
      (sc === 'team' ? '우리 팀 제안서 작업' : '내가 배정된 제안서 작업') + ', 제출 마감이 가까운 순서</caption>' +
      cols + '<thead><tr>' + head + '</tr></thead>' + (loading ? skel.rowsHtml(designer.SK_COLS, 5) : '<tbody>' + body + '</tbody>') + '</table></div>' + key;
  };

  designer.renderBoard = function (container, payload, scope, today, selectedId, o) {
    container.innerHTML = designer.boardHtml(payload, scope, today, selectedId, o);
  };

  // note: 못 불러왔거나 불러오는 중일 때의 글. 있으면 '없음' 문구 대신 이것만 보인다.
  designer.renderHandoff = function (container, payload, note) {
    if (note) {
      container.innerHTML = '<p class="wf-empty">' + esc(note) + '</p>';
      return;
    }
    const rows = designer.handoffRows(payload);
    if (!rows.length) {
      container.innerHTML = '<p class="wf-empty">아직 받은 산출물이 없습니다.</p>';
      return;
    }
    const ready = designer.packageReady(payload);
    container.innerHTML =
      '<div class="dg-pkg-head">' + (ready
        ? '<span class="dg-tag ok">전 파트 승인완료</span>'
        : '<span class="dg-tag work">일부 파트가 아직 승인 전입니다</span>') +
      (payload.pptx_path
        ? ' <span class="dg-pptx">' + FILE_GLYPH + ' ' + esc(payload.pptx_path) + '</span>' : '') +
      '</div>' +
      rows.map(function (r, i) {
        // 팀이 올린 파일 = 디자이너가 **받아서 작업할 실물**. 이게 안 보이면 화면의
        // 목적 자체가 반쪽이다(사용자 지적).
        const files = r.files.length
          ? '<div class="dg-team-files">' + r.files.map(function (f) {
              return '<a href="#" class="dg-team-dl" data-task="' + esc(r.taskId) +
                '" data-name="' + esc(f.name) + '">' + FILE_GLYPH + ' ' + esc(f.name) + '</a>' +
                '<span class="dg-size">' + esc(f.sizeText) + '</span>';
            }).join('') + '</div>'
          : '<div class="dg-team-files none">받은 파일 없음</div>';
        return '<div class="dg-card' + (r.ready ? ' ready' : '') + '">' +
          '<div class="dg-card-head"><b>' + esc(roles.partLabel(r.team)) + '</b>' +
          '<span class="' + r.tag.cls + '">' + esc(r.tag.text) + '</span>' +
          (r.author ? '<span class="dg-who">' + esc(r.author) + '</span>' : '') +
          '<button class="dg-ask" data-to="' + esc(r.contact) + '">문의</button></div>' +
          files +
          (r.hasContent
            ? '<pre class="dg-body" data-index="' + i + '">' + esc(r.content) + '</pre>'
            : '<p class="wf-empty">아직 작성물이 없습니다.</p>') +
          '</div>';
      }).join('');
  };

  // 카드 본문(.dg-body)의 접기/펴기. **작업함과 결재함이 같은 함수를 쓴다** — 전에는
  // 작업함에만 배선이 있어서 결재함 카드는 잘린 채 펴지지도 않았다(2026-08-20 발견).
  designer.wireBodyToggles = function (container) {
    if (!container || !container.querySelectorAll) return;
    container.querySelectorAll('.dg-body').forEach(function (pre) {
      // 실제로 넘칠 때만 접힌 상태다. 다 보이는 글에 '더 보기'를 띄우면 그 자체가
      // 거짓말이라 클릭도 막는다.
      const clamped = pre.scrollHeight > pre.clientHeight + 1;
      pre.classList.toggle('clamped', clamped);
      if (!clamped) { pre.classList.remove('open'); pre.onclick = null; return; }
      pre.onclick = function () { pre.classList.toggle('open'); };
    });
  };

  // ── 제출·승인 뒤 잠금과 [잠금 해제](12-11, 사용자 확정 문구). 판정은 서버 GET /tasks/{id}/approval-state ──
  const LOCK_TEXT = {
    title: '상태 잠김',
    submitted: '제출 요청된 제안서는 작업물 수정을 할 수 없습니다.',
    approved: '승인된 제안서는 작업물을 수정할 수 없습니다.',
    lead: '제출 승인된 작업입니다. 담당자 파일을 지금 수정할 수 없습니다.',
  };
  const CLOSED_BLOCK = '끝난 건이라 잠금을 해제할 수 없습니다.';
  // reopen_block 이 이 표에 있으면 결재자에게만 오는 값이다(NOT_ALLOWED·NOT_SUPPORTED·NOT_APPROVED 는 아무것도 보이지 않는다)
  const REOPEN_BLOCK = {
    SUBMIT_PENDING: '제안 준비완료 결재 중이라 잠금을 해제할 수 없습니다. 결재 처리 후 잠금 해제 신청 가능합니다.',
    ALREADY_SUBMITTED: '제안 준비완료가 확인되어 잠금을 해제할 수 없습니다.',
    DESIGN_IN_PROGRESS: '디자이너가 이 작업을 바탕으로 만든 디자인이 제출·승인된 상태라 잠금을 해제할 수 없습니다.',
    DESIGN_FINALIZED: '디자인 작업이 최종 완료되어 잠금을 해제할 수 없습니다.',
    CASE_CLOSED: CLOSED_BLOCK,
    CASE_FINALIZED: CLOSED_BLOCK,
  };
  const REASON_EMPTY = '잠금 해제 사유를 적으세요.';
  const LOCK_SVG = '<svg class="lk-ic" viewBox="0 0 12 12" aria-hidden="true"><rect x="2.5" y="5.5" width="7" height="5" rx="1"/><path d="M4 5.5V4a2 2 0 0 1 4 0v1.5"/></svg>';
  designer.REOPEN_MAX = 500;

  // 승인 상태를 아직 못 받았으면 작업 상태(1차·2차완료)로 판단한다.
  designer.isLocked = function (task, info) {
    if (!task) return false;
    return !!(info && info.locked === true) || task.status === '1차완료' || task.status === '2차완료';
  };
  // → null(잠기지 않음) | { text, canReopen, block }
  designer.lockModel = function (task, info) {
    if (!designer.isLocked(task, info)) return null;
    const x = info || {};
    const code = x.lock_code || (task.status === '1차완료' ? 'SUBMITTED' : 'APPROVED');
    const canReopen = x.can_reopen === true;
    const block = !canReopen && own(REOPEN_BLOCK, x.reopen_block) ? REOPEN_BLOCK[x.reopen_block] : '';
    const text = code === 'SUBMITTED' ? LOCK_TEXT.submitted : (canReopen || block) ? LOCK_TEXT.lead : LOCK_TEXT.approved;
    return { text: text, canReopen: canReopen, block: block };
  };
  // form: null | { open, err, busy }. 사유 글과 글자 수는 renderLock 이 값으로 넣는다(마크업에 싣지 않아 입력 중에 다시 그리지 않는다).
  designer.lockHtml = function (model, form) {
    if (!model) return '';
    const f = model.canReopen && form && form.open ? form : null;
    const formHtml = !f ? '' : '<div class="lk-form"><label for="dg-reopen-reason">잠금 해제 사유<span class="lk-req" aria-hidden="true">*</span></label>' +
      '<textarea id="dg-reopen-reason" rows="3" maxlength="' + designer.REOPEN_MAX + '" aria-required="true"' +
      (f.err ? ' aria-invalid="true" aria-describedby="dg-reopen-err"' : '') + '></textarea>' +
      (f.err ? '<p class="lk-err" id="dg-reopen-err" role="alert">' + esc(f.err) + '</p>' : '') +
      '<span class="lk-cnt" id="dg-reopen-cnt"></span>' +
      '<div class="lk-acts"><button type="button" id="dg-reopen-close">닫기</button>' +
      '<button type="button" id="dg-reopen-go" class="lk-danger"' + (f.busy ? ' aria-disabled="true" aria-busy="true"' : '') + '>' + (f.busy ? '해제하는 중…' : '잠금 해제') + '</button></div></div>';
    return LOCK_SVG + '<div><h4 class="lk-h" id="dg-lock-h">' + esc(LOCK_TEXT.title) + '</h4><p class="lk-p">' + esc(model.text) + '</p>' +
      (model.block ? '<p class="lk-p">' + esc('※ 잠금 해제 불가: ' + model.block) + '</p>' : '') + formHtml + '</div>' +
      (model.canReopen && !f ? '<div class="lk-acts"><button type="button" id="dg-reopen-open">잠금 해제</button></div>' : '');
  };
  // 마크업이 바뀐 때만 다시 그린다(true) — 점검 결과가 늦게 와 화면을 다시 칠해도 입력 중인 사유 칸이 유지된다.
  designer.renderLock = function (container, model, form) {
    const html = designer.lockHtml(model, form);
    container.hidden = !html;
    if (container.lockHtml === html) return false;
    container.lockHtml = html;
    container.innerHTML = html;
    return true;
  };
  designer.reopenRequest = function (taskId, reason) {
    return { url: '/tasks/' + encodeURIComponent(taskId) + '/reopen',
      init: { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-User-Id': 'web-user', 'X-Screen-Id': 'task_work', 'X-Button-Id': 'task_reopen' },
        body: JSON.stringify({ reason: reason }) } };
  };
  // 실패 이유(상태 줄 뒷부분)
  designer.reopenError = function (status, body) {
    const detail = body && body.detail;
    const code = detail && typeof detail === 'object' ? detail.code : '';
    if (status === 403) return '이 작업의 잠금을 해제할 권한이 없습니다.';
    if (own(REOPEN_BLOCK, code)) return REOPEN_BLOCK[code];
    if (code === 'REASON_REQUIRED') return REASON_EMPTY;
    if (code === 'BAD_VALUE') return '잠금 해제 사유는 ' + designer.REOPEN_MAX + '자까지 적을 수 있습니다.';
    const errtext = (typeof require !== 'undefined') ? require('./errtext.js') : root.errtext;
    return errtext.message(detail, '잠시 뒤 다시 시도하세요. (' + status + ')');
  };

  // ── 작업물 파일 + 제안서 점검(NEXT 106). 사용자 글(name·inst_name·contexts·acked_by_name)은 textContent로만 넣는다 ──
  const SVGNS = 'http://www.w3.org/2000/svg';
  function mk(tag, cls, text) {
    const n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  }
  function glyph(kind) {   // aria-hidden SVG만(이모지 금지). 삼각형=확인 필요, 체크=확인함, 점선 원=일부·못 함
    const s = document.createElementNS(SVGNS, 'svg');
    s.setAttribute('viewBox', '0 0 12 12'); s.setAttribute('aria-hidden', 'true');
    let p;
    if (kind === 'dashed') {
      p = document.createElementNS(SVGNS, 'circle');
      p.setAttribute('cx', '6'); p.setAttribute('cy', '6'); p.setAttribute('r', '4.5'); p.setAttribute('stroke-dasharray', '2 2');
    } else {
      p = document.createElementNS(SVGNS, 'path');
      p.setAttribute('d', kind === 'open' ? 'M6 1.5 L11 10.5 H1 Z' : kind === 'acked' ? 'M2 6.5 L5 9 L10 3' : 'M2 4 L6 8 L10 4');
    }
    s.appendChild(p);
    return s;
  }
  function chipEl(b) {
    const c = mk('span', 'dc-chip' + (b.cls ? ' ' + b.cls : ''));
    const g = b.kind === 'open' ? 'open' : b.kind === 'acked' ? 'acked' : (b.kind === 'part' || b.kind === 'nc') ? 'dashed' : null;
    if (g) c.appendChild(glyph(g));
    c.appendChild(document.createTextNode(b.text));
    return c;
  }
  function fidBtn(text, name, what, cls) {
    const b = mk('button', cls || 'dc-tg', text);
    b.type = 'button'; b.dataset.fid = name + '\u0000' + what;
    return b;
  }

  function panelEl(i, name, sf, v) {
    const on = v.on || {}; const busyOf = v.busy || {};
    const d = (v.det || {})[name];
    const p = mk('div', 'dc-panel');
    p.id = 'dc-p-' + i; p.dataset.name = name;
    p.setAttribute('role', 'region'); p.setAttribute('aria-label', name + ' 점검 결과');
    const head = mk('div', 'dc-head');
    head.appendChild(mk('span', 'dc-at', sf.checked_at ? '점검 ' + doccheck.timeText(sf.checked_at) : ''));
    const ctxLoaded = !!(v.ctx || {})[name];
    if (d && d.hits && d.hits.length && !ctxLoaded && (d.state === 'DONE' || d.state === 'PARTIAL')) {
      const cb = fidBtn(busyOf[name] === 'ctx' ? doccheck.COPY.ctxLoading : '문맥 보기', name, 'ctx', 'dc-tg dc-ctxgo');   // 검출이 1건 이상이면 강조(이 분기가 hits>=1일 때만 선다)
      cb.disabled = !!busyOf[name];
      cb.onclick = function () { on.context(name); };
      head.appendChild(cb);
    }
    if (!v.readOnly && doccheck.canRecheck(d)) {   // 읽기 전용(12-12 qa F1)이면 다시 점검을 그리지 않는다. 다시 해도 소용없는 사유(retry:false)면 숨김(P3-2)
      const rb = fidBtn(busyOf[name] === 'recheck' ? doccheck.COPY.checking : '다시 점검', name, 'precheck');
      rb.disabled = !!busyOf[name];
      rb.onclick = function () { on.recheck(name, 'precheck'); };
      head.appendChild(rb);
    }
    p.appendChild(head);
    const notes = [];
    if (v.locked) notes.push(doccheck.COPY.lockedLine);
    doccheck.notes(d).forEach(function (t) { notes.push(t); });
    // 찾은 이름이 없으면 빈칸 대신 한 줄(P3-1) — 사유의 정본 자리. PARTIAL 사유는 notes에 이미 있으면 겹치지 않게 뺀다.
    if (d && !(d.hits || []).length) {
      const el1 = doccheck.emptyLine(d);
      if (el1 && notes.indexOf(el1) < 0) notes.push(el1);
    }
    if ((v.ctxMsg || {})[name]) notes.push(v.ctxMsg[name]);
    if (notes.length) {
      const ul = mk('ul', 'dc-notes');
      notes.forEach(function (t) { ul.appendChild(mk('li', null, t)); });
      p.appendChild(ul);
    }
    const errText = (v.err || {})[name] || '';
    const er = mk('p', 'dc-err', errText);
    // 다시 그릴 때마다 같은 문구가 또 읽히지 않게 — 문구가 새로 바뀐 때만 role=alert(P3-4)
    if (doccheck.errAnnounce((v.seen || {})[name], errText)) er.setAttribute('role', 'alert');
    if (v.seen) { if (errText) v.seen[name] = errText; else delete v.seen[name]; }
    p.appendChild(er);
    if (!d) {
      if (!(v.err || {})[name]) p.appendChild(mk('p', 'dc-why', doccheck.COPY.detailLoading));
      return p;
    }
    const hits = d.hits || [];
    if (!hits.length) return p;
    const can = !v.locked && !v.readOnly && doccheck.canAck(d);   // 읽기 전용이면 '의도한 언급' 체크칸도 끈다(qa F1)
    const cap = (v.more || {})[name] ? hits.length : 100;
    const tbl = mk('table', 'dc-hits');
    tbl.appendChild(mk('caption', 'sr-only', name + '에서 찾은 다른 기관 이름'));
    const trh = mk('tr');
    [['c-ack', '의도한 언급'], ['c-name', '기관 이름'], ['c-loc', '위치'], ['c-cnt', '횟수'], ['c-by', '표시']].forEach(function (c) {
      const th = mk('th', c[0], c[1]); th.setAttribute('scope', 'col'); trh.appendChild(th);
    });
    const thead = mk('thead'); thead.appendChild(trh); tbl.appendChild(thead);
    const tb = mk('tbody');
    const ctxMap = (v.ctx || {})[name] || {};
    hits.slice(0, cap).forEach(function (h) {
      const key = doccheck.hitKey(h);
      const shown = doccheck.shownAcked(h, (v.pend || {})[name]);   // 요청 중에는 요청한 상태로(P2-2)
      const tr = mk('tr', shown ? 'acked' : 'open');
      const td1 = mk('td', 'c-ack');
      const lab = mk('label');
      const cb = document.createElement('input');
      cb.type = 'checkbox'; cb.checked = shown; cb.disabled = !can;
      cb.dataset.fid = name + '\u0000k:' + key;
      cb.setAttribute('aria-label', doccheck.ackLabel(h));
      if (busyOf[name] === 'ack') cb.setAttribute('aria-disabled', 'true');
      cb.onchange = function () {
        if (busyOf[name]) { cb.checked = shown; return; }
        on.ack(name, h, cb.checked);
      };
      lab.appendChild(cb); td1.appendChild(lab); tr.appendChild(td1);
      tr.appendChild(mk('td', 'c-name', doccheck.instText(h.inst_name)));
      const tdl = mk('td', 'c-loc');
      const lp = doccheck.locParts(h.loc_kind, h.loc_no);
      tdl.appendChild(document.createTextNode(lp[0]));
      if (lp[1] != null) tdl.appendChild(mk('span', 'n', String(lp[1])));
      if (lp[2]) tdl.appendChild(document.createTextNode(lp[2]));
      tr.appendChild(tdl);
      tr.appendChild(mk('td', 'c-cnt', String(h.count)));
      const tdb = mk('td', 'c-by');
      if (h.acked) {
        if (h.acked_by_name) tdb.appendChild(document.createTextNode(h.acked_by_name + ' '));
        tdb.appendChild(mk('span', 't', doccheck.ackedAtText(h.acked_at)));
      }
      tr.appendChild(tdb);
      tb.appendChild(tr);
      const cl = ctxMap[key];
      if (cl && cl.length) {
        const ctr = mk('tr', 'dc-ctx'); const td = mk('td'); td.colSpan = 5;
        const ul = mk('ul');
        // 서버 InstNameMatcher.context가 앞뒤 말줄임(…)만 넣고 따옴표는 안 넣는다(확인 11-23) — 따옴표는 화면에서 씌운다.
        cl.forEach(function (c) { ul.appendChild(mk('li', null, '“' + c + '”')); });
        td.appendChild(ul); ctr.appendChild(td); tb.appendChild(ctr);
      }
    });
    tbl.appendChild(tb);
    p.appendChild(tbl);
    if (hits.length > cap) {
      const mb = fidBtn('나머지 ' + (hits.length - cap) + '줄 더 보기', name, 'more');
      mb.onclick = function () { on.more(name); };
      p.appendChild(mb);
    }
    return p;
  }

  // view 없이 부르면 점검 표시 없이 줄만 그린다. view: {sum, det, open, busy, err, ctx, ctxMsg, more, locked, on:{toggle,recheck,context,ack,more}}
  designer.renderFiles = function (container, files, view, note) {
    const rows = designer.fileRows(files);
    const v = view || {};
    const byName = {};
    if (v.sum && v.sum !== 'fail') (v.sum.files || []).forEach(function (x) { byName[x.name] = x; });
    const busyOf = v.busy || {}; const on = v.on || {};
    container.textContent = '';
    if (note) { container.appendChild(mk('p', 'wf-empty', note)); return; }
    if (!rows.length) { container.appendChild(mk('p', 'wf-empty', '업로드한 작업물이 없습니다.')); return; }
    rows.forEach(function (f, i) {
      const sf = byName[f.name] || null;
      const row = mk('div', 'dg-file');
      const a = mk('a', 'dg-dl', f.name);
      a.href = '#'; a.dataset.name = f.name; a.title = f.name;
      row.appendChild(a);
      row.appendChild(mk('span', 'dg-size', f.sizeText));
      row.appendChild(mk('span', 'dg-at', f.uploadedAt));
      if (view && (v.sum === null || v.sum === undefined)) {
        row.appendChild(mk('span', 'dc-why', doccheck.COPY.loading));
      } else if (view && v.sum !== 'fail') {
        const b = doccheck.badgeFor(sf, { checking: busyOf[f.name] === 'recheck' });
        if (b) {
          row.appendChild(chipEl(b));
          if (b.extra) row.appendChild(chipEl(b.extra));
          // 사유(b.why)는 줄에 싣지 않는다 — 펼침 칸 안내 줄이 정본(P2-1, 1280px 한 줄 유지)
          if (b.retry && !v.readOnly) {
            const rb = fidBtn('다시 점검', f.name, 'recheck');
            rb.onclick = function () { on.recheck(f.name, 'recheck'); };
            row.appendChild(rb);
          }
        }
        if (sf) {
          const open = !!(v.open || {})[f.name];
          const tg = fidBtn('점검 결과', f.name, 'toggle');
          tg.setAttribute('aria-expanded', open ? 'true' : 'false');
          if (open) tg.setAttribute('aria-controls', 'dc-p-' + i);   // 닫힌 칸은 가리킬 대상이 없다(P3-7)
          tg.appendChild(glyph('chev'));
          tg.onclick = function () { on.toggle(f.name); };
          row.appendChild(tg);
        }
      }
      if (!v.noRemove && !v.readOnly) {   // 잠긴 작업·읽기 전용은 내려받기만
        const rm = mk('button', 'dg-rm', '삭제'); rm.dataset.name = f.name;
        row.appendChild(rm);
      }
      container.appendChild(row);
      if (view && sf && (v.open || {})[f.name]) container.appendChild(panelEl(i, f.name, sf, v));
    });
  };

  // ── 배선 ────────────────────────────────────────────────────────────
  let tasks = [];            // boardTasks(board) — 자세히·제출이 읽는 옛 목록 모양
  let board = null;          // GET /tasks/board 응답 원본(표 그리기용)
  let scope = 'mine';        // 'mine' | 'team'
  let readOnly = false;      // GET /tasks/board 의 read_only — 영업부장·임원은 읽기만
  let selectedId = null;
  let handoff = null;
  let files = [];
  let loadedId = null;       // handoff·files가 어느 작업의 것인지 — 다르면 '불러오는 중'
  let denied = false;        // 이 작업을 읽을 수 없음(401·403)
  let pkgFail = '';          // 받은 산출물을 못 불러온 글
  let filesFail = '';        // 작업물 목록을 못 불러온 글
  let lockInfo = null;       // GET …/approval-state 응답(없으면 작업 상태로 판단)
  let reopenForm = null;     // [잠금 해제] 사유 폼 { open, reason, err, busy }
  let busy = false;
  // 제안서 점검 상태(NEXT 106). 작업을 바꾸면 dcResetAll()로 비운다.
  let dcSum = null;          // null=불러오는 중 | 'fail' | 요약 응답
  let dcDet = {};            // 파일 이름 → 상세 응답
  let dcOpenNames = {};      // 펼친 파일
  let dcBusy = {};           // 파일 이름 → 'ack' | 'recheck' | 'ctx' | 'load'
  let dcErr = {};            // 파일 이름 → 오류 문구(.dc-err)
  let dcCtx = {};            // 파일 이름 → {hitKey: [문맥]}
  let dcCtxMsg = {};
  let dcMore = {};           // 100줄 넘게 펼친 파일
  let dcPend = {};           // 파일 이름 → 표시 요청 중인 {key, want}(체크칸을 요청한 상태로 그린다)
  let dcSeen = {};           // 파일 이름 → 이미 화면에 그린 오류 문구(같은 문구를 다시 읽히지 않게)
  let smSubmitting = false;  // 제출 요청 중(Esc·바깥 클릭·중복 제출 막기)
  let dcFocus = null;        // 다시 그린 뒤 돌려줄 포커스 {name, what} | {name, first:true}
  let uploading = false;
  let smState = null;        // 제출 확인창이 열려 있는 동안 {model, approver}

  function profile() { return root.store.loadProfile(); }

  // 소속(역할) → tasks.team. 규칙 본체는 roles.js 한 곳에 있다 — 접미사를 떼는
  // 순서를 여기 복제해 두면 `부장`이 생겼을 때처럼 한쪽만 고쳐져 조용히 갈라진다.
  designer.teamOf = function (role) { return roles.teamOf(role); };

  // 작업함은 더 이상 디자이너 전용이 아니다(계획 I) — 화면 문구도 소속을 따라간다.
  // 예전에는 '디자이너 작업함'으로 굳어 있어 영업팀 담당자가 들어와도 그렇게 보였다.
  designer.headline = function (prof) {
    const team = ((prof || {}).team || '').trim();
    if (!team) return '작업함';
    const key = /팀장$/.test(team) ? team.slice(0, -1) : team;   // 팀장도 같은 파트의 작업함이다
    const label = roles.partLabel(key);
    return (label === key ? team : label) + ' 작업함';
  };

  // 제출하면 누구에게 가는지 — server/teams.py의 lead_of와 같은 규칙이다.
  // **디자이너 작업물도 영업팀장에게** 간다(디자이너는 영업팀 소속). 영업부장은
  // 그 뒤 최종본만 본다. 모르는 소속에 결재자를 지어내지 않는다.
  designer.approverLabel = function (role) {
    return roles.approverOf(role) || '결재자';
  };

  // 한글 이름은 헤더에 못 실으므로 by로 보낸다(X-User-Id는 ASCII만 — A1 F10).
  function actorBody(extra) {
    return Object.assign({ by: profile().name || null }, extra || {});
  }

  // 오류는 alert() 대신 줄에 한 줄(11-23). 기본은 목록 위 #dg-msg, 파일 줄·저장 줄은 sink로 받는다.
  function dgMsg(text, isErr) { root.dlg.line(el('dg-msg'), text, isErr); }
  function savedMsg(text, bad) {
    const sv = el('dg-saved'); if (!sv) return;
    sv.textContent = text || ''; sv.className = bad ? 'dg-hint st-bad' : 'dg-hint';
    if (bad) sv.setAttribute('role', 'alert'); else sv.removeAttribute('role');
  }
  function fail(msg, sink) { return function () { (sink || dgMsg)(msg, true); }; }

  let skOn = false;          // 목록 몸통을 스켈레톤으로 그리는 중
  let skGate = null;         // skel.gate — 처음 로드 바로, 범위 전환 150ms, 그 밖(저장 뒤 등)은 옛 값 + aria-busy
  function skGateOf() {
    if (!skGate) skGate = skel.gate({
      busy: function (on) { skel.sync(el('dg-list'), on, ''); },
      show: function () { skOn = true; paint(); skel.sync(el('dg-list'), true, '작업 목록'); },
      slow: function (on) { skel.slowBand(el('dg-list'), on); } });
    return skGate;
  }
  // mode: 'first'(처음, 바로) | 'switch'(범위 전환, 150ms 넘으면) | 없음(저장 뒤 다시 읽기 — 스켈레톤 없음)
  function loadTasks(mode) {
    const asked = scope;
    skGateOf().start(mode === 'first' || mode === 'switch' ? mode : 'refresh');
    return skel.get(designer.boardUrl(asked)).then(function (r) {
      if (!r.ok) throw new Error('board ' + r.status);
      return r.json();
    }).then(function (body) {
      if (asked !== scope) return;   // 그 사이 범위를 바꿨으면 버린다
      skGateOf().end(); skOn = false;
      board = body; readOnly = !!body && body.read_only === true;
      tasks =designer.boardTasks(body);
      if (selectedId && !tasks.filter(function (t) { return t.task_id === selectedId; }).length) {
        selectedId = null;
      }
      paint();
    }).catch(function (e) {
      if (asked === scope) { skGateOf().end(); skOn = false; paint(); }   // 스켈레톤을 걷고(몸통 비움) 오류 줄만 남긴다
      fail('작업 목록을 불러오지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 작업함을 다시 열어 보세요.')(e);
    });
  }

  function loadDetail() {
    if (!selectedId) { handoff = null; files = []; paint(); return Promise.resolve(); }
    const id = selectedId;
    const base = '/tasks/' + encodeURIComponent(id);
    return Promise.all([
      designer.readTask(base + '/handoff', PKG_FAIL),
      designer.readTask(base + '/files', FILES_FAIL),
      designer.readTask(base, ''),
      loadSummary(),
      designer.readTask(base + '/approval-state', '').catch(function () { return { data: null }; }),
    ]).then(function (res) {
      if (selectedId !== id) return;        // 그 사이 다른 것을 골랐으면 버린다
      lockInfo = res[4].data;
      const no = res.slice(0, 3).filter(function (x) { return x.denied; })[0];
      loadedId = id; denied = !!no;
      handoff = no ? null : res[0].data;
      files = no ? [] : (res[1].data || []);
      pkgFail = no ? no.error : res[0].error;
      filesFail = no ? no.error : res[1].error;
      const detail = res[2].data;
      // 볼 수 없는 작업에 앞 작업의 메모가 남지 않게 비운다.
      if (no) el('dg-memo').value = '';
      else if (detail) el('dg-memo').value = detail.draft_content || '';
      paint();
    }).catch(function () {
      if (selectedId !== id) return;
      loadedId = id; denied = false; handoff = null; files = []; lockInfo = null;
      pkgFail = PKG_FAIL; filesFail = FILES_FAIL;
      paint();
      dgMsg('작업 상세를 불러오지 못했습니다. 서버에 연결되지 않았습니다. 목록에서 작업을 다시 고르세요.', true);
    });
  }

  function selected() {
    return tasks.filter(function (t) { return t.task_id === selectedId; })[0] || null;
  }

  // 줄을 눌렀을 때 아래 자세히로 포커스를 옮긴다(제목에 tabindex -1, focus()가 화면도 맞춘다).
  function focusDetail() {
    const h = el('dg-title');
    if (!h || !selected()) return;
    h.setAttribute('tabindex', '-1');
    h.focus();
  }

  function paint() {
    const today = new Date();
    const act = document.activeElement;
    const had = act && act.closest && act.closest('#dg-list') ? { scope: act.dataset.scope || null, id: act.dataset.id || null } : null;
    designer.renderBoard(el('dg-list'), board, scope, today, selectedId, { loading: skOn });
    el('dg-list').querySelectorAll('.tb-scope').forEach(function (b) {
      if (had && had.scope && b.dataset.scope === had.scope) b.focus();
      b.onclick = function () {
        if (b.dataset.scope === scope) return;
        scope = b.dataset.scope;
        el('dg-list').querySelectorAll('.tb-scope').forEach(function (x) { x.setAttribute('aria-pressed', x === b ? 'true' : 'false'); });   // 눌림 표시는 즉시
        resetLock(); loadTasks('switch').then(loadDetail);
      };
    });
    el('dg-list').querySelectorAll('.tb-row').forEach(function (tr) {
      const btn = tr.querySelector('.tb-open');
      if (had && had.id && btn && btn.dataset.id === had.id) btn.focus();
      tr.onclick = function () {
        selectedId = tr.dataset.id; dgMsg('', false); dcResetAll(); resetLock();
        loadDetail().then(focusDetail);
      };
    });

    const task = selected();
    el('dg-detail').style.display = task ? '' : 'none';
    el('dg-empty').style.display = task ? 'none' : '';
    if (!task) return;

    el('dg-title').textContent = task.institution_name + ' — 이관 패키지';
    const oc = el('dg-open-case');
    if (oc) {
      const bid = task.bid_case_id || '';
      oc.hidden = !bid;
      oc.onclick = function () {
        const ok = !!(root.prep && root.prep.openCaseDirect && root.prep.openCaseDirect(bid));
        if (!ok) dgMsg(designer.OPEN_CASE_FAIL, true);
      };
    }
    const loading = loadedId !== selectedId;
    const filesNote = loading ? LOADING : filesFail;
    const blocked = !loading && denied;
    const locked = !blocked && designer.isLocked(task, loading ? null : lockInfo);
    designer.renderHandoff(el('dg-pkg'), handoff, loading ? LOADING : pkgFail);
    designer.renderFiles(el('dg-files'), files, Object.assign(dcView(task), { noRemove: locked }), filesNote);
    paintDcSummary();
    wireDetail();

    const submit = el('dg-submit');
    const ok = !filesNote && designer.canSubmit(task, files, handoff);
    const why = filesNote || designer.submitBlockReason(task, files, handoff);
    submit.disabled = busy || !ok;
    submit.title = why;
    // 비활성 버튼만 두면 왜 못 누르는지 영영 모른다 — 사유를 옆에 쓴다(못 불러온 사유는 위 칸에 이미 있다).
    el('dg-why').textContent = ok || filesNote ? '' : why;
    el('dg-save').disabled = busy || blocked;
    el('dg-upload').disabled = busy || blocked;
    el('dg-upload').textContent = uploading ? '업로드 중…' : '업로드';
    markUploadReady();
    el('dc-up').hidden = !uploading;
    // 잠긴 동안은 쓰기 줄을 그리지 않는다. 메모는 읽기만, 비었으면 메모 절째 숨긴다.
    const hideWrite = locked || readOnly;
    ['dg-upload-row', 'dg-save', 'dg-submit', 'dg-why'].forEach(function (id) { el(id).hidden = hideWrite; });
    const memo = el('dg-memo');
    memo.readOnly = hideWrite;
    const noMemo = hideWrite && !loading && !memo.value;
    memo.hidden = noMemo; el('dg-memo-h').hidden = noMemo;
    paintLock(locked && !loading ? designer.lockModel(task, lockInfo) : null);
    const ro = el('dg-ro-note');   // 읽기 전용 안내(12-12 design 6-3) — 잠금 배너가 보일 때는 배너만
    if (ro) {
      ro.textContent = '';
      const roT = document.createElement('span'); roT.className = 'gd-t';
      const roB = document.createElement('b'); roB.textContent = READONLY_HEAD;
      roT.appendChild(roB); roT.appendChild(document.createTextNode(' — ' + READONLY_TAIL));
      ro.appendChild(roT);
      ro.hidden = !(readOnly && !(locked && !loading));
    }
    restoreFocus();
  }

  function resetLock() {
    lockInfo = null; reopenForm = null;
    const box = el('dg-lock'); if (box) box.lockHtml = null;
  }

  function paintLock(model) {
    const box = el('dg-lock');
    if (!box || !designer.renderLock(box, model, reopenForm)) return;
    const open = box.querySelector('#dg-reopen-open');
    if (open) open.onclick = function () {
      reopenForm = { open: true, reason: '', err: '', busy: false };
      paint(); focusIn('#dg-reopen-reason');
    };
    const ta = box.querySelector('#dg-reopen-reason');
    if (!ta) return;
    const cnt = box.querySelector('#dg-reopen-cnt');
    const count = function () { cnt.textContent = ta.value.length + '/' + designer.REOPEN_MAX; };
    ta.value = reopenForm.reason; count();
    ta.oninput = function () { reopenForm.reason = ta.value; ta.removeAttribute('aria-invalid'); count(); };
    box.querySelector('#dg-reopen-close').onclick = function () { reopenForm = null; paint(); focusIn('#dg-reopen-open'); };
    box.querySelector('#dg-reopen-go').onclick = doReopen;
  }

  function focusIn(sel, shake) {
    const n = el('dg-lock').querySelector(sel); if (n) { n.focus(); if (shake && root.dlg && root.dlg.shake) root.dlg.shake(n); }
  }

  function doReopen() {
    const form = reopenForm, id = selectedId;
    if (!form || form.busy || !id) return;
    const reason = String(form.reason || '').trim();
    if (!reason) { form.err = REASON_EMPTY; paint(); focusIn('#dg-reopen-reason', true); return; }
    form.busy = true; form.err = ''; dgMsg('', false); paint();
    const failHead = '잠금을 해제하지 못했습니다. ';
    const keep = function (text) { form.busy = false; dgMsg(text, true); paint(); focusIn('#dg-reopen-reason'); };
    const q = designer.reopenRequest(id, reason);
    fetch(q.url, q.init).then(function (r) {
      if (r.ok) {
        if (selectedId !== id) return loadTasks();
        reopenForm = null;
        dgMsg('잠금을 해제했습니다. 작업이 작성중으로 돌아갔습니다.', false);
        return loadTasks().then(loadDetail).then(focusDetail);
      }
      return r.json().catch(function () { return null; }).then(function (body) {
        if (selectedId !== id) return;
        const text = failHead + designer.reopenError(r.status, body);
        if (r.status === 400 || r.status === 422) { keep(text); return; }
        reopenForm = null; dgMsg(text, true);
        return loadTasks().then(loadDetail);   // 그 사이 상태·권한이 바뀌었다 — 최신으로
      });
    }).catch(function () {
      if (selectedId === id && reopenForm === form) keep(failHead + '서버에 연결되지 않았습니다. 잠시 뒤 다시 시도하세요.');
    });
  }

  function wireDetail() {
    el('dg-pkg').querySelectorAll('.dg-ask').forEach(function (btn) {
      btn.onclick = function () {
        const task = selected();
        // 쪽지 발송 폼을 두 벌 만들지 않는다 — 쪽지함 것을 채워서 연다.
        if (root.notify && root.notify.openCompose) {
          root.notify.openCompose({
            recipient: btn.dataset.to,
            institutionId: task && task.institution_id,
            taskId: task && task.task_id,
          });
        }
      };
    });
    el('dg-pkg').querySelectorAll('.dg-team-dl').forEach(function (a) {
      a.onclick = function (e) {
        e.preventDefault();
        dcUpMsg('', false);
        designer.downloadFile(a.dataset.task, a.dataset.name, function (text) { dcUpMsg(text, true); });
      };
    });
    designer.wireBodyToggles(el('dg-pkg'));
    el('dg-files').querySelectorAll('.dg-dl').forEach(function (a) {
      a.onclick = function (e) {
        e.preventDefault();
        dcUpMsg('', false);
        designer.downloadFile(selectedId, a.dataset.name, function (text) { dcUpMsg(text, true); });
      };
    });
    el('dg-files').querySelectorAll('.dg-rm').forEach(function (btn) {
      btn.onclick = function () {
        const name = btn.dataset.name;
        root.dlg.confirm({
          title: '첨부 삭제', text: '"' + name + '" 파일을 삭제할까요?', go: '삭제', cancel: '취소', danger: true,
        }).then(function (ok) {
          if (!ok) return;
          dcUpMsg('', false);
          return fetch('/tasks/' + encodeURIComponent(selectedId) + '/files/' +
            encodeURIComponent(name) + '?by=' + encodeURIComponent(profile().name || ''), {
            method: 'DELETE', headers: { 'X-User-Id': 'web-user' },
          }).then(function (r) {
            if (!r.ok && r.status !== 204) {
              return readErr(r).then(function (e) {
                const er = doccheck.errorFor(e.status, e.code, 'delete', '', (selected() || {}).status);
                if (e.code === 'TASK_LOCKED') return loadTasks().then(loadDetail).then(function () { dcUpMsg(er.text, true); });
                // 404 문구는 '목록을 새로 불러왔습니다'라고 하므로 실제로 다시 부른 뒤 알린다(P3-3)
                if (er.reload) return loadDetail().then(loadTasks).then(function () { dcUpMsg(er.text, true); });
                dcUpMsg(er.text, true);
              });
            }
            delete dcOpenNames[name]; delete dcDet[name]; delete dcCtx[name];
            return loadDetail().then(loadTasks);
          }).catch(fail('첨부를 삭제하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 삭제하세요.', dcUpMsg));
        });
      };
    });
  }

  function dcUpMsg(text, isErr) {
    const m = el('dc-up-msg');
    m.textContent = text || '';
    m.className = isErr ? 'dc-err' : 'dg-hint';
    if (isErr) m.setAttribute('role', 'alert'); else m.removeAttribute('role');
  }

  // 파일을 골랐을 때만 [업로드]를 강조한다(고르지 않았으면 기본 모양).
  function markUploadReady() {
    const inp = el('dg-file-input'), b = el('dg-upload');
    if (inp && b) b.classList.toggle('dg-ready', !!(inp.files && inp.files.length));
  }

  function upload() {
    const input = el('dg-file-input');
    const file = input.files && input.files[0];
    if (!file) { dcUpMsg('업로드할 파일을 먼저 고르세요.', true); return; }
    const fd = new FormData();
    fd.append('file', file);
    fd.append('by', profile().name || '');
    busy = true; uploading = true; dcUpMsg('', false); paint();
    fetch('/tasks/' + encodeURIComponent(selectedId) + '/files', {
      method: 'POST', body: fd, headers: { 'X-User-Id': 'web-user' },
    }).then(function (r) {
      return r.json().catch(function () { return null; }).then(function (body) {
        if (!r.ok) {   // P1-1: detail이 객체여도 [object Object]가 되지 않게 code로 문구를 고른다
          const err = new Error('upload');
          err.status = r.status; err.code = doccheck.errorCode(body); err.detail = doccheck.errorDetailText(body);
          throw err;
        }
        return body || {};
      });
    }).then(function (body) {
      input.value = '';
      if (body.name) { delete dcDet[body.name]; delete dcCtx[body.name]; }   // 바꿔 올렸으면 이전 점검은 낡았다
      return loadDetail().then(loadTasks).then(function () { dcAfterUpload(body); });
    }).catch(function (e) {
      dcUpMsg(e && e.status ? doccheck.errorFor(e.status, e.code, 'upload', e.detail, (selected() || {}).status).text : doccheck.COPY.err.net, true);
      if (e && e.code === 'TASK_LOCKED') return loadTasks().then(loadDetail);   // 그 사이 제출·승인됨 — 잠금 상자를 보인다
    }).then(function () { busy = false; uploading = false; paint(); });
  }

  function dcAfterUpload(body) {
    const f = dcSum && dcSum !== 'fail' ? (dcSum.files || []).filter(function (x) { return x.name === body.name; })[0] : null;
    // 조사는 dlg.withObj(받침에 따라 을/를)로 맞춘다(팀 결정 11-23)
    const text = doccheck.uploadResultText(body.name, !!body.replaced, doccheck.badgeFor(f, {}), root.dlg && root.dlg.withObj);
    dcUpMsg(text, false); live(text);
    if (f && ((Number(f.unconfirmed_count) || 0) > 0 || dcOpenNames[f.name])) {   // 미확인이 있으면 자동 펼침(포커스는 옮기지 않음)
      dcOpenNames[f.name] = true; dcLoadDetail(f.name, false);
    }
  }

  // ── 제안서 점검 배선(NEXT 106, 규격 design-reviewer 2026-11-23 106) ─────────
  function dcResetAll() {
    dcSum = null; dcDet = {}; dcOpenNames = {}; dcBusy = {}; dcErr = {}; dcCtx = {}; dcCtxMsg = {}; dcMore = {}; dcFocus = null; dcPend = {}; dcSeen = {};
    const m = el('dc-up-msg'); if (m) { m.textContent = ''; m.className = 'dg-hint'; m.removeAttribute('role'); }
  }
  function dcUrl(name) { return '/tasks/' + encodeURIComponent(selectedId) + '/files/' + encodeURIComponent(name) + '/doc-check'; }
  function live(t) { const n = el('dc-live'); if (n) n.textContent = t; }
  function readErr(r) {
    return r.json().catch(function () { return null; }).then(function (b) {
      return { status: r.status, code: doccheck.errorCode(b), detail: doccheck.errorDetailText(b) };
    });
  }
  function dcDone() { paint(); dcFocus = null; }

  function dcView(task) {
    return { sum: dcSum, det: dcDet, open: dcOpenNames, busy: dcBusy, err: dcErr, ctx: dcCtx, ctxMsg: dcCtxMsg, more: dcMore, pend: dcPend, seen: dcSeen,
      locked: doccheck.isLocked(task), readOnly: readOnly,
      on: { toggle: dcToggle, recheck: dcRecheck, ack: dcAck,
        context: function (n) { dcLoadDetail(n, true); },
        more: function (n) {
          const hs = (dcDet[n] && dcDet[n].hits) || [];
          dcMore[n] = true;
          // [더 보기]는 사라지므로 새로 나온 첫 줄 체크칸으로(P3-2). 못 가면 [점검 결과] 토글로.
          dcFocus = { name: n, what: hs.length > 100 ? 'k:' + doccheck.hitKey(hs[100]) : 'more', alt: 'toggle' };
          dcDone();
        } } };
  }

  function paintDcSummary() {
    const box = el('dc-sum'); if (!box) return;
    box.textContent = '';
    if (denied && loadedId === selectedId) return;   // 볼 수 없는 작업에 '업로드·제출은 그대로 됩니다'를 띄우지 않는다
    if (dcSum === 'fail') { box.textContent = doccheck.COPY.summaryFail; return; }
    doccheck.summaryChips(dcSum).forEach(function (c, i) {
      if (i) box.appendChild(document.createTextNode(' · '));
      if (c.open) box.appendChild(mk('span', 'dc-chip open', c.text)); else box.appendChild(document.createTextNode(c.text));
    });
  }

  function restoreFocus() {
    if (!dcFocus) return;
    const box = el('dg-files');
    if (dcFocus.first) {   // 제출 확인창 [돌아가서 확인] → 첫 미확인 체크칸
      const panels = box.querySelectorAll('.dc-panel');
      for (let i = 0; i < panels.length; i++) {
        if (panels[i].dataset.name === dcFocus.name) {
          const t = panels[i].querySelector('tr.open input');
          if (t && !t.disabled) { t.focus(); return; }
        }
      }
      // 체크칸을 못 찾으면(이미 다 표시·점검 결과가 바뀜 등) 그 파일의 [점검 결과] 토글로(P3-4)
      const tgs = box.querySelectorAll('[data-fid]');
      for (let j = 0; j < tgs.length; j++) {
        if (tgs[j].dataset.fid === dcFocus.name + '\u0000toggle' && !tgs[j].disabled) { tgs[j].focus(); break; }
      }
      return;
    }
    const all = box.querySelectorAll('[data-fid]');
    const tryFid = function (what) {
      const want = dcFocus.name + '\u0000' + what;
      for (let i = 0; i < all.length; i++) {
        if (all[i].dataset.fid === want && !all[i].disabled) { all[i].focus(); return true; }
      }
      return false;
    };
    if (tryFid(dcFocus.what)) return;
    // 누르려던 단추가 사라졌으면(다시 점검 뒤 [다시 점검]이 없어짐 등) 그 파일의 [점검 결과] 토글로(P3-2)
    if (dcFocus.alt) tryFid(dcFocus.alt);
    else if (dcFocus.what === 'recheck') tryFid('toggle');
  }

  function loadSummary() {
    const id = selectedId;
    if (!id) return Promise.resolve();
    return fetch('/tasks/' + encodeURIComponent(id) + '/doc-check').then(function (r) {
      return r.ok ? r.json() : 'fail';
    }).catch(function () { return 'fail'; }).then(function (s) {
      if (selectedId !== id) return;
      dcSum = s; paint();
    });
  }

  // 파일이 목록에서 사라졌으면(404) 펼침 칸도 없으니 문구를 올리기 줄(#dc-up-msg)에 남긴다(P2-1)
  function dcGoneNotice(name, text) {
    if (doccheck.fileGone(files, name)) { dcUpMsg(text, true); dcErr[name] = ''; delete dcSeen[name]; }
  }

  // keepErr: 409로 다시 불러오는 길이면 앞서 세운 오류 문구를 지우지 않는다(P2-1)
  function dcLoadDetail(name, withCtx, keepErr) {
    const id = selectedId;
    dcBusy[name] = withCtx ? 'ctx' : 'load'; if (!keepErr) dcErr[name] = '';
    paint();
    return fetch(dcUrl(name) + (withCtx ? '?with_context=true' : '')).then(function (r) {
      if (r.ok) return r.json().then(function (b) { return { ok: true, body: b }; });
      return readErr(r).then(function (e) { return { ok: false, e: e }; });
    }).then(function (res) {
      if (selectedId !== id) return;
      if (res.ok) {
        dcDet[name] = res.body;
        if (withCtx) {
          const m = {};
          (res.body.hits || []).forEach(function (h) { if (h.contexts) m[doccheck.hitKey(h)] = h.contexts; });
          dcCtx[name] = m;
          dcCtxMsg[name] = res.body.context_state === 'UNAVAILABLE' ? doccheck.COPY.ctxUnavailable : '';
        } else { delete dcCtx[name]; dcCtxMsg[name] = ''; }
        return;
      }
      dcErr[name] = doccheck.errorFor(res.e.status, res.e.code, withCtx ? 'ctx' : 'load').text;
      if (res.e.status === 404) { const t = dcErr[name]; return loadDetail().then(function () { dcGoneNotice(name, t); }); }
    }).catch(function () { dcErr[name] = doccheck.COPY.err.net; })
      .then(function () { delete dcBusy[name]; dcDone(); });
  }

  function dcToggle(name) {
    dcFocus = { name: name, what: 'toggle' };
    if (dcOpenNames[name]) { delete dcOpenNames[name]; dcDone(); return; }
    dcOpenNames[name] = true;
    dcLoadDetail(name, false);   // 열 때마다 새로 부른다(문맥 없음)
  }

  function dcReload(name, mode) {
    if (mode === 'files') { const t = dcErr[name]; return loadDetail().then(function () { dcGoneNotice(name, t); }); }
    return loadSummary().then(function () { return dcLoadDetail(name, false, true); });
  }

  function dcRecheck(name, what) {
    const id = selectedId; const task = selected();
    dcBusy[name] = 'recheck'; dcErr[name] = ''; dcFocus = { name: name, what: what };
    paint();
    fetch(dcUrl(name), { method: 'POST', headers: Object.assign({ 'X-User-Id': 'web-user' }, doccheck.headers(task, 'doc_check_recheck')) })
      .then(function (r) {
        if (r.ok) return r.json().then(function (b) { return { ok: true, body: b }; });
        return readErr(r).then(function (e) { return { ok: false, e: e }; });
      }).then(function (res) {
        if (selectedId !== id) return;
        if (res.ok) { dcDet[name] = res.body; delete dcCtx[name]; dcCtxMsg[name] = ''; return loadSummary(); }
        const er = doccheck.errorFor(res.e.status, res.e.code, 'recheck');
        dcErr[name] = er.text;
        if (er.reload) return dcReload(name, er.reload);
      }).catch(function () { dcErr[name] = doccheck.COPY.err.net; })
      .then(function () {
        delete dcBusy[name];
        const f = dcSum && dcSum !== 'fail' ? (dcSum.files || []).filter(function (x) { return x.name === name; })[0] : null;
        const b = doccheck.badgeFor(f, {});
        if (b && !dcErr[name]) live(name + ' ' + b.text);
        dcDone();
      });
  }

  function dcAck(name, hit, want) {
    const id = selectedId; const task = selected(); const d = dcDet[name];
    if (!task || !d || !d.sha256) return;
    dcBusy[name] = 'ack'; dcErr[name] = ''; dcFocus = { name: name, what: 'k:' + doccheck.hitKey(hit) };
    dcPend[name] = { key: doccheck.hitKey(hit), want: want };   // 요청 중에는 요청한 상태로 그린다(P2-2)
    paint();
    fetch(dcUrl(name) + '/ack', {
      method: 'POST',
      headers: Object.assign({ 'Content-Type': 'application/json', 'X-User-Id': 'web-user' },
        doccheck.headers(task, want ? 'doc_check_ack' : 'doc_check_unack')),
      body: JSON.stringify({ acked: want, sha256: d.sha256, items: [doccheck.ackItem(hit)] }),
    }).then(function (r) {
      if (r.ok) return r.json().then(function (b) { return { ok: true, body: b }; });
      return readErr(r).then(function (e) { return { ok: false, e: e }; });
    }).then(function (res) {
      if (selectedId !== id) return;
      if (res.ok) { dcDet[name] = res.body; live(doccheck.ackLive(hit, want)); return loadSummary(); }
      const er = doccheck.errorFor(res.e.status, res.e.code, 'ack');
      delete dcPend[name];
      dcErr[name] = er.text;   // 요청이 끝나면 요청 상태(dcPend)를 지워 서버가 아는 상태로 돌아간다
      if (er.reload) return dcReload(name, er.reload);
    }).catch(function () { dcErr[name] = doccheck.COPY.err.net; })
      .then(function () { delete dcBusy[name]; delete dcPend[name]; dcDone(); });
  }

  // ── 제출 확인창(.dlg) — confirm/alert 대체(P2-1). 헤더는 규격 6-6(P2-2) ──
  function renderSmBody(box, m) {
    box.textContent = '';
    if (m.variant === 'A') { box.appendChild(mk('p', null, m.text)); return; }
    const p1 = mk('p');
    p1.appendChild(document.createTextNode(m.p1.pre));
    p1.appendChild(mk('strong', null, m.p1.strong));
    p1.appendChild(document.createTextNode(m.p1.post));
    box.appendChild(p1);
    const ul = mk('ul', 'dc-sm-files');
    m.files.forEach(function (f) {
      const li = mk('li');
      const nm = mk('span', 'nm', f.name); nm.title = f.name;
      li.appendChild(nm);
      li.appendChild(mk('span', 'dc-chip open', '확인 필요 ' + f.n + '건'));
      ul.appendChild(li);
    });
    box.appendChild(ul);
    if (m.more) box.appendChild(mk('p', 'dc-why', '외 ' + m.more + '개'));
    if (m.p3) box.appendChild(mk('p', null, m.p3));
    box.appendChild(mk('p', null, m.p4));
  }

  function openSubmit(model, approver) {
    const modal = el('dc-submit-modal');
    if (!modal || !root.dlg) return;
    smState = { model: model, approver: approver };
    el('dc-sm-t').textContent = model.title;
    const go = el('dc-sm-go'); const back = el('dc-sm-back');
    go.textContent = model.go; go.disabled = false;
    back.textContent = model.back; back.disabled = false;
    el('dc-sm-err').textContent = '';
    renderSmBody(el('dc-sm-d'), model);
    root.dlg.open(modal, {
      focus: back,   // 첫 포커스는 안전한 쪽 단추
      restoreFallback: function () { return el('dg-submit'); },
      onClose: function () { smState = null; },
    });
  }

  function onSubmitBack() {
    const st = smState; const modal = el('dc-submit-modal');
    if (st && st.model.variant === 'B' && st.model.firstName) {   // 돌아가서 확인: 첫 미확인 파일 칸을 펴고 첫 체크칸으로
      const name = st.model.firstName;
      root.dlg.close(modal, { restore: false });
      dcOpenNames[name] = true; dcFocus = { name: name, first: true };
      dcLoadDetail(name, false);
      return;
    }
    root.dlg.requestClose(modal);
  }

  function doSubmit() {
    const st = smState; if (!st || smSubmitting) return;   // 요청 중 두 번째 제출을 막는다(P2-3)
    const modal = el('dc-submit-modal'); const task = selected();
    const go = el('dc-sm-go'); const back = el('dc-sm-back'); const err = el('dc-sm-err');
    smSubmitting = true;
    const unlock = function (text) {
      smSubmitting = false;
      if (!root.dlg.isOpen(modal)) {   // 그사이 창이 닫혔으면(로그아웃 등) 실패를 창 밖 줄에 남긴다
        const sv = el('dg-saved'); sv.textContent = text; sv.setAttribute('tabindex', '-1');
        return;
      }
      err.textContent = text;
      go.textContent = st.model.go;
      root.dlg.setDisabled(go, false); root.dlg.setDisabled(back, false);
    };
    err.textContent = ''; go.textContent = '제출 중…';
    root.dlg.setDisabled(go, true); root.dlg.setDisabled(back, true);
    fetch('/tasks/' + encodeURIComponent(selectedId) + '/submit', {
      method: 'POST',
      headers: Object.assign({ 'Content-Type': 'application/json', 'X-User-Id': 'web-user' }, doccheck.headers(task, st.model.button)),
      body: JSON.stringify(actorBody()),
    }).then(function (r) {
      if (!r.ok) {
        return readErr(r).then(function (e) { unlock(doccheck.errorFor(e.status, e.code, 'submit', e.detail).text); });
      }
      smSubmitting = false;
      root.dlg.close(modal);
      savedMsg('', false);
      const sv = el('dg-saved');
      sv.textContent = '제출했습니다. ' + st.approver + '에게 결재 요청을 보냈습니다.';
      sv.setAttribute('tabindex', '-1');
      // 제출한 작업은 목록에서 빠지거나 [제출] 단추가 잠기므로 다시 그린 뒤 결과 줄로 커서를 옮긴다(P3-2)
      return loadTasks().then(loadDetail).then(function () { sv.focus(); });
    }).catch(function () { unlock(doccheck.COPY.err.netSubmit); });
  }

  // 제출 요청 중에는 Esc·바깥 클릭으로 창이 닫히지 않게 window 캡처 단계에서 먼저 막는다(P2-3, dlg.js는 그대로).
  let smGuardWired = false;
  function wireSubmitGuard() {
    if (smGuardWired || !root.addEventListener) return;
    smGuardWired = true;
    root.addEventListener('keydown', function (ev) {
      if (smSubmitting && ev.key === 'Escape' && root.dlg && root.dlg.isOpen(el('dc-submit-modal'))) {
        ev.preventDefault(); ev.stopImmediatePropagation();
      }
    }, true);
    root.addEventListener('click', function (ev) {
      if (smSubmitting && ev.target === el('dc-submit-modal')) { ev.stopImmediatePropagation(); }
    }, true);
  }

  function wireSubmitModal() {
    wireSubmitGuard();
    el('dc-sm-go').onclick = doSubmit;
    el('dc-sm-back').onclick = onSubmitBack;
  }

  function saveDraft() {
    busy = true; paint();
    fetch('/tasks/' + encodeURIComponent(selectedId) + '/draft', {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json', 'X-User-Id': 'web-user' },
      body: JSON.stringify(actorBody({ content: el('dg-memo').value })),
    }).then(function (r) {
      if (!r.ok) {
        return readErr(r).then(function (e) {
          if (e.code === 'TASK_LOCKED') {   // 상태별 고정 문구를 보이고 잠금 상태를 다시 읽는다(서버 message 미사용, 12-11)
            savedMsg(doccheck.lockedText((selected() || {}).status), true);
            return loadTasks().then(loadDetail);
          }
          savedMsg('임시저장을 하지 못했습니다. 서버가 저장을 받지 않았습니다. 메모를 지우지 말고 다시 저장하세요.', true);
        });
      }
      savedMsg('임시저장됨 ' + new Date().toLocaleTimeString(), false);
    }).catch(fail('임시저장을 하지 못했습니다. 서버에 연결되지 않았습니다. 메모를 지우지 말고 다시 저장하세요.', savedMsg))
      .then(function () { busy = false; paint(); });
  }

  function submit() {
    const approver = designer.approverLabel(profile().team);
    const id = selectedId;
    busy = true; paint();
    fetch('/tasks/' + encodeURIComponent(id) + '/doc-check').then(function (r) {
      return r.ok ? r.json() : null;   // 요약 실패면 일반 확인(변형 A)
    }).catch(function () { return null; }).then(function (sum) {
      busy = false;
      if (selectedId !== id) { paint(); return; }
      if (sum) dcSum = sum;
      paint();
      openSubmit(doccheck.submitModel(sum, approver), approver);
    });
  }

  // 계정(소속·사번)이 바뀌면 앞 계정의 범위·읽기 전용·선택·목록을 버린다(12-12 qa F7). 같은 계정이면 그대로 둔다.
  let acctKey = null;
  function acctKeyNow() {
    const s = (root.store && root.store.loadSession && root.store.loadSession()) || {};
    return (profile().team || '') + '|' + (s.emp || '');
  }
  function resetForAccount() {
    const k = acctKeyNow();
    if (acctKey === k) return;
    const first = acctKey === null;
    acctKey = k;
    if (first) return;
    scope = 'mine'; readOnly = false; board = null; tasks = []; selectedId = null;
    skOn = false; if (skGate) skGate.end();
    handoff = null; files = []; loadedId = null; denied = false; pkgFail = ''; filesFail = '';
    lockInfo = null; reopenForm = null; busy = false;
    dcResetAll();
  }
  designer.onProfileChange = function () {
    const before = acctKey;
    resetForAccount();
    if (before !== null && before !== acctKey && el('dg-list') && el('dg-list').offsetParent !== null) designer.mount();   // 작업함이 열려 있으면 새 계정으로 다시 그린다
  };

  designer.mount = function () {
    el('dg-upload').onclick = upload;
    el('dg-file-input').addEventListener('change', markUploadReady);
    el('dg-save').onclick = saveDraft;
    el('dg-submit').onclick = submit;
    wireSubmitModal();
    dcResetAll();
    resetForAccount();   // 계정이 바뀌었으면 앞 계정의 범위·읽기 전용·선택을 비운다(qa F7)
    if (designer.isViewerRole(profile().team)) scope = 'team';   // 읽기 전용 역할의 '내 업무'는 늘 0건 — 처음부터 우리 범위
    el('dg-scope').textContent = designer.headline(profile());
    el('dg-who').textContent = profile().name || '(이름 없음)';
    // 폴링하지 않는다 — 워크플로의 2초 폴링은 그래프가 도는 중이라 필요한 것이고,
    // 디자이너 목록은 조작할 때만 바뀐다.
    loadTasks(board ? undefined : 'first').then(loadDetail);
    mountMyCases();
  };

  // 제안서 담당자로 배정된 건 카드 '내가 담당인 건'(12-07, 시안 10장). 응답이 없으면(404·오류) 카드는 없다 = 지금 화면 그대로.
  // 건이 없을 때의 한 줄 안내는 전산팀·전산팀장·디자이너에게만(표시용 — 권한 판정이 아니다. 담당 건 목록은 서버가 정한다).
  function mountMyCases() {
    const pa = root.proposalaccess, host = el('dg-mycases');
    if (!pa || !pa.mountMyCases || !host) return;
    const team = (profile().team || '').trim();
    const showEmpty = ['전산팀', '전산팀장', roles.DESIGNER].indexOf(team) >= 0;
    pa.mountMyCases(host, { showEmpty: showEmpty, open: function (bid) { return !!(root.prep && root.prep.openCaseDirect && root.prep.openCaseDirect(bid)); } });
  }

  designer.unmount = function () { /* 폴링·스트림이 없어 정리할 것이 없다 */ };

  if (typeof module !== 'undefined' && module.exports) module.exports = designer;
  else root.designer = designer;
})(typeof self !== 'undefined' ? self : this);
