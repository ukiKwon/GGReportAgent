(function (root) {
  'use strict';
  // 워크플로 현황판 (계획 C1). 순수 모델과 DOM 렌더를 한 파일 안에서 분리해 두고,
  // 순수부만 node --test로 고정한다. 서버 모드 전용 — file:// 폴백에서는 탭이 숨는다.
  const workflow = {};
  const tblEmpty = (typeof require === 'function' && typeof module !== 'undefined') ? require('./tblempty.js') : root.tblEmpty;

  workflow.STAGES = [
    { no: 1, label: '입찰현황 파악', gate: null },
    { no: 2, label: '입찰상황 발생', gate: null },
    { no: 3, label: 'RFP 공시', gate: null },
    { no: 4, label: 'RFP 분석', gate: null },
    { no: 5, label: '제안서 기획', gate: '기획승인' },
    { no: 6, label: '세부기획(3팀)', gate: null },
    { no: 7, label: '취합', gate: '이관결재' },
    { no: 8, label: '검토', gate: '최종결재' },
    { no: 9, label: '제출', gate: null },
  ];

  // counts는 선택 인자(stageCounts 결과) — 없으면 전부 0이라 기존 호출부가 그대로 돈다.
  workflow.stepperModel = function (status, counts) {
    const stage = Number(status && status.stage) || 1;
    const pending = status && status.pending_gate;
    const c = counts || {};
    return workflow.STAGES.map(function (s) {
      let state = s.no < stage ? 'done' : (s.no === stage ? 'current' : 'todo');
      if (pending && s.gate === pending) state = 'gate';
      return { no: s.no, label: s.label, gate: s.gate, state: state, count: c[s.no] || 0 };
    });
  };

  // 실행 버튼 활성 조건 — 이미 돌고 있거나 결재 대기 중이거나 제출까지 끝났으면 못 누른다.
  workflow.runnable = function (status) {
    if (!status) return false;
    return !status.running && !status.pending_gate && Number(status.stage) < 9;
  };

  // 실행 권한 — 영업팀장 또는 그 기관 입찰 건의 활성 담당자(서버 /run이 아니면 403).
  // mineIds: GET /me/assignments의 bid_case_id 배열. null이면 아직 못 받았거나 조회 실패.
  workflow.RUN_LEAD = '영업팀장';
  workflow.mineBidCaseIds = function (list) {
    if (!Array.isArray(list)) return null;
    return list.map(function (x) { return x && x.bid_case_id; }).filter(Boolean);
  };
  workflow.runAccess = function (profile, session, record, mineIds, mineFailed) {
    const p = profile || {}, s = session || {};
    if (s.mode !== 'account' || !/^[0-9]{7}$/.test(s.emp || '')) {
      return { allowed: false, reason: '분석 실행은 로그인한 영업팀장 또는 이 기관 입찰 건의 담당자만 할 수 있습니다.' };
    }
    if ((p.team || '').trim() === workflow.RUN_LEAD) return { allowed: true, reason: '' };
    if (mineFailed) return { allowed: false, reason: '담당 정보를 확인하지 못해 실행 버튼을 숨겼습니다. 화면을 새로 고쳐 주세요.' };
    if (!Array.isArray(mineIds)) return { allowed: false, reason: '' };   // 조회 중 — 깜빡임 방지로 말은 하지 않는다
    if (record && record.bidCaseId && mineIds.indexOf(record.bidCaseId) >= 0) return { allowed: true, reason: '' };
    return { allowed: false, reason: '분석 실행은 영업팀장 또는 이 기관 입찰 건의 담당자만 할 수 있습니다.' };
  };

  // 게이트 승인·반려 권한 — 영업부장만(서버 /checkpoint가 아니면 403). 화면은 숨기지 않고
  // 비활성+이유로 보여준다. 둘러보기(사번 없음)도 비활성. 신원은 로그인 세션·프로필에서 읽는다.
  const FINAL_APPROVER = (root.roles && root.roles.FINAL_APPROVER) || '영업부장';
  workflow.gateAccess = function (profile, session) {
    const p = profile || {}, s = session || {};
    if (s.mode !== 'account' || !/^[0-9]{7}$/.test(s.emp || '')) {
      return { allowed: false, reason: '승인·반려는 로그인한 영업부장만 할 수 있습니다.' };
    }
    if ((p.team || '').trim() !== FINAL_APPROVER) {
      return { allowed: false, reason: '승인·반려는 영업부장만 할 수 있습니다.' };
    }
    return { allowed: true, reason: '' };
  };

  // 실패 문구 — 서버가 한글 사유를 주면 그대로, 아니면 상태 코드별 업무 말투.
  workflow.failText = function (status, body) {
    const b = body || {};
    const msg = String(b.detail || b.message || b.error || '');
    if (/[가-힣]/.test(msg)) return msg;
    if (status === 403) return '권한이 없어 처리하지 못했습니다. 영업부장 계정으로 로그인했는지 확인해 주세요.';
    if (status === 409) return '지금은 처리할 수 없는 상태입니다. 화면을 새로 고쳐 다시 확인해 주세요.';
    return '처리하지 못했습니다(오류 ' + status + '). 잠시 뒤 다시 시도해 주세요.';
  };

  // 팀 로그(GET /tasks/{id}) 실패 문구 — 요청 주소·상태 숫자는 화면에 내지 않는다(NEXT 162).
  workflow.logFailText = function (status, detail) {
    const denied = '이 작업은 볼 수 있는 범위가 아닙니다.';
    if (status === 403) return denied;
    if (status === 401) {
      const errtext = (typeof require !== 'undefined') ? require('./errtext.js') : root.errtext;
      return errtext.message(detail, '로그인이 필요합니다. 다시 로그인하세요.');
    }
    return '로그를 불러오지 못했습니다. 잠시 뒤 카드를 다시 눌러 주세요.';
  };

  // 카드는 "그 단계에 실제로 기록을 남긴 팀"이다(사용자 요청) — 전체 팀 목록이 아니다.
  // 사람이 낀 단계는 실명이 이기고, 에이전트만 돈 단계는 '{팀} agent'로 적는다.
  // 알림은 팀이 없어서 참여자로 치지 않는다(단계 로그에는 그대로 남는다).
  workflow.stageParticipants = function (timeline, stageNo, status) {
    const byTeam = {};
    const order = [];
    workflow.stageEvents(timeline, stageNo).forEach(function (e) {
      if (!e.team) return;
      if (!byTeam[e.team]) { byTeam[e.team] = { count: 0, authors: [], summary: null }; order.push(e.team); }
      const g = byTeam[e.team];
      g.count += 1;
      g.summary = e.content;                       // 마지막 기록이 그 단계에서 한 일 요약
      // 카드 이름은 사람 자리다 — agent 메시지의 author("검증 agent" 등)는 사람이 아니므로
      // 이름으로 올리지 않는다. 그런 단계는 '{팀} agent'로 남는다.
      if (e.author && HUMAN_ROLES.indexOf(e.role) >= 0 && g.authors.indexOf(e.author) < 0) {
        g.authors.push(e.author);
      }
    });

    const tasks = (status && status.tasks) || [];
    return order.map(function (team) {
      const g = byTeam[team];
      const t = tasks.filter(function (x) { return x.team === team; })[0] || null;
      return {
        team: team,
        authors: g.authors,
        label: g.authors.length ? team + ' · ' + g.authors.join('·') : team + ' agent',
        count: g.count,
        summary: g.summary,
        taskId: (t && t.task_id) || null,
        statusText: (t && t.status) || null,
        progressPct: t ? t.progress_pct : null,
      };
    });
  };

  // 참여 결정은 **3차 순차 결재**다(server/bidcase_repository.submit_participation_decision) —
  // tier 3까지 '참여'가 모여야 participation_status가 '참여확정'이 된다. 버튼 하나가 아니다.
  workflow.DECISION_TIERS = 3;

  workflow.participationRows = function (record) {
    if (!record || !record.bidCaseId) return [];        // 공고가 없으면 카드를 그리지 않는다
    const decided = (record.participationDecision || []).slice(0, workflow.DECISION_TIERS);
    const open = record.participationStatus === '검토중';
    const rows = [];
    for (let tier = 1; tier <= workflow.DECISION_TIERS; tier += 1) {
      const d = decided[tier - 1];
      rows.push({
        tier: tier,
        role: (d && d.role) || null,
        by: (d && d.by) || null,
        choice: (d && d.choice) || null,
        at: (d && d.at) || null,
        state: d ? 'done' : (open && tier === decided.length + 1 ? 'current' : 'todo'),
      });
    }
    return rows;
  };

  // 정합성 점검 결과(GET /consistency) — 규칙으로 어긋난 것만 온다.
  workflow.consistencyRows = function (payload) {
    return ((payload && payload.findings) || []).map(function (f) {
      return { rule: f.rule, why: f.why, message: f.message, institutionId: f.institution_id };
    });
  };

  workflow.renderConsistency = function (el, payload) {
    const rows = workflow.consistencyRows(payload);
    if (!rows.length) { el.innerHTML = ''; return; }   // 정상이면 아무것도 그리지 않는다
    el.innerHTML = '<div class="wf-warn">' + rows.map(function (r) {
      return '<div class="wf-warn-row">⚠️ <b>' + esc(r.why) + '</b><br>' +
        esc(r.message) + '</div>';
    }).join('') + '</div>';
  };

  workflow.nextDecisionTier = function (record) {
    const current = workflow.participationRows(record).filter(function (r) {
      return r.state === 'current';
    })[0];
    return current ? current.tier : null;
  };

  // ok=작성 완료, gap=담당팀은 있는데 미충족, none=아무도 안 맡음
  workflow.coverageRows = function (payload) {
    return ((payload && payload.criteria) || []).map(function (c) {
      return {
        item: c.item, category: c.category, score: c.score, team: c.team || null,
        covered: !!c.covered, gapNote: c.gap_note || null,
        state: c.covered ? 'ok' : (c.team ? 'gap' : 'none'),
      };
    });
  };

  // PII는 **항목이 아니라 팀 단위 사실**이다(업로드 본문 1회 스캔 결과). 서버가 이제
  // 그대로 팀별로 준다 — 예전에는 항목마다 복제돼 내려와서 화면이 팀당 max를 집는
  // 휴리스틱으로 방어해야 했다(항목별로 더하면 3건·12항목 → 36건으로 부풀었다).
  workflow.piiTeams = function (payload) {
    return (((payload || {}).teams) || [])
      .filter(function (t) { return Number(t.pii_count) > 0; })
      .map(function (t) { return { team: t.team, count: Number(t.pii_count) || 0 }; });
  };

  // 팀 이름 옆의 '팀'은 서버 값에 없다(`tasks.team`은 '전산') — 화면 문구에서만 붙인다.
  workflow.piiLabel = function (payload) {
    const teams = workflow.piiTeams(payload);
    if (!teams.length) return '';
    return '⚠️ 개인정보 — ' + teams.map(function (t) {
      const name = t.team + '팀';
      return (root.roles ? root.roles.roleLabel(name) : name) + ' ' + t.count + '건';
    }).join(' · ');
  };

  workflow.coverageSummary = function (payload) {
    const rows = workflow.coverageRows(payload);
    let covered = 0, coveredScore = 0;
    rows.forEach(function (r) {
      if (r.covered) { covered += 1; coveredScore += Number(r.score) || 0; }
    });
    return {
      total: rows.length, covered: covered, coveredScore: coveredScore,
      totalScore: (payload && payload.total_score) || 0,
      piiTotal: Number((payload || {}).pii_total) || 0,
    };
  };

  // 역할 표기: 영문 role은 그대로 두고 옆에 한글 부제를 단다(사용자 요청).
  // agent는 무슨 일을 하는지가 팀에서 나오고, 사람은 실명(author)이 곧 부제다.
  workflow.ROLE_SUB = { orchestrator: '총괄 agent' };
  const HUMAN_ROLES = ['human', 'user'];

  workflow.roleLabel = function (role, ctx) {
    const c = ctx || {};
    if (workflow.ROLE_SUB[role]) return { main: role, sub: workflow.ROLE_SUB[role] };
    if (role === 'agent') return { main: role, sub: (c.team ? c.team + ' agent' : '실무 agent') };
    if (HUMAN_ROLES.indexOf(role) >= 0) return { main: role, sub: c.author || c.assignee || '담당자' };
    return { main: role, sub: null };   // 알림 kind(결재요청 등)는 그 자체가 설명이다
  };

  workflow.stageEvents = function (timeline, stageNo) {
    return ((timeline && timeline.events) || []).filter(function (e) {
      return Number(e.stage) === Number(stageNo);
    });
  };

  workflow.stageCounts = function (timeline) {
    const out = {};
    ((timeline && timeline.events) || []).forEach(function (e) {
      if (e.stage == null) return;      // 단계 미상(구버전 행)은 스테퍼에 세지 않는다
      out[e.stage] = (out[e.stage] || 0) + 1;
    });
    return out;
  };

  // GET /tasks/{id} 응답(TaskDetail)의 지시·보고 로그. 서버가 이미 시간순으로 준다.
  // model(Task 6) — 그 기록을 남길 때 실제로 쓴 LLM 모델. LLM을 쓰지 않은 기록(게이트
  // 통과 알림, 사람 발화 등)은 백엔드가 null로 두므로 여기서도 null로 남긴다 —
  // 렌더가 이 값의 유무만 보고 🧠 표시를 붙일지 말지 정한다.
  workflow.logRows = function (detail) {
    return ((detail && detail.messages) || []).map(function (m) {
      return { role: m.role, content: m.content, at: m.created_at, author: m.author || null,
        model: m.model || null };
    });
  };

  // ── 제안서 진행 현황 목록 (GET /workflow/overview) ──────────────────
  // 묶음은 서로 겹치지 않는다 — done이면 단계와 무관하게 '완료', 아니면 stage로 판정.
  workflow.STAGE_GROUPS = [
    { key: 'all', label: '전체' },
    { key: 'plan', label: '기획 단계(1~5)' },
    { key: 'detail', label: '세부 기획·취합(6~7)' },
    { key: 'review', label: '검토(8)' },
    { key: 'submit', label: '제출(9)' },
    { key: 'done', label: '완료' },
  ];

  workflow.overviewGroup = function (item) {
    if (item && item.done) return 'done';
    const s = Number(item && item.stage) || 1;
    return s <= 5 ? 'plan' : s <= 7 ? 'detail' : s === 8 ? 'review' : 'submit';
  };

  // 서버 ISO → 'YYYY-MM-DD HH:mm'(KST). 시간대 표기(Z·±hh:mm)가 있으면 +9h 변환,
  // 없으면 서버가 이미 KST라고 보고 그대로 자른다. 값이 없거나 깨지면 '-'.
  workflow.formatKst = function (iso) {
    if (!iso || typeof iso !== 'string') return '-';
    if (/(Z|[+-]\d{2}:?\d{2})$/.test(iso)) {
      const d = new Date(iso);
      if (isNaN(d.getTime())) return '-';
      const k = new Date(d.getTime() + 9 * 3600 * 1000);
      const p = function (n) { return (n < 10 ? '0' : '') + n; };
      return k.getUTCFullYear() + '-' + p(k.getUTCMonth() + 1) + '-' + p(k.getUTCDate()) +
        ' ' + p(k.getUTCHours()) + ':' + p(k.getUTCMinutes());
    }
    const m = /^(\d{4}-\d{2}-\d{2})[T ](\d{2}:\d{2})/.exec(iso);
    return m ? m[1] + ' ' + m[2] : '-';
  };

  function overviewBadge(item) {
    switch (item.state) {
      case 'DONE': return { text: '✓ 완료', cls: 'ok' };
      case 'PENDING_APPROVAL': return { text: '결재 대기' + (item.gate ? ' · ' + item.gate : ''), cls: 'gap' };
      case 'RUNNING': return { text: '진행 중', cls: 'ok' };
      case 'FAILED': return { text: '실패', cls: 'none' };
      default: return { text: '실행 전', cls: '' };
    }
  }

  workflow.overviewRows = function (payload) {
    const mine = ((payload && payload.mine) || []);
    return ((payload && payload.items) || []).map(function (it) {
      const stage = Number(it.stage) || 1;
      const def = workflow.STAGES.filter(function (s) { return s.no === stage; })[0];
      const label = it.stage_label || (def && def.label) || '';
      return {
        id: it.institution_id, name: it.name || '', region: it.region || '',
        stage: stage, stageText: stage + '. ' + label,
        state: it.state || 'NONE', gate: it.gate || null, done: !!it.done,
        group: workflow.overviewGroup({ stage: stage, done: it.done }),
        badge: overviewBadge(it),
        bidCount: Number(it.bid_count) || 0,
        assigneesText: (it.assignees || []).length ? it.assignees.join(', ') : '-',
        updatedText: workflow.formatKst(it.updated_at),
        mine: mine.indexOf(it.institution_id) >= 0,
      };
    });
  };

  // 본인 담당 → 결재 대기 → 진행 중 → 나머지, 같으면 이름순. 원본은 건드리지 않는다.
  workflow.sortOverview = function (rows) {
    const rank = function (r) { return r.state === 'PENDING_APPROVAL' ? 0 : r.state === 'RUNNING' ? 1 : 2; };
    return rows.slice().sort(function (a, b) {
      if (a.mine !== b.mine) return a.mine ? -1 : 1;
      if (rank(a) !== rank(b)) return rank(a) - rank(b);
      return a.name < b.name ? -1 : a.name > b.name ? 1 : 0;
    });
  };

  workflow.groupCounts = function (rows) {
    const out = { all: rows.length, plan: 0, detail: 0, review: 0, submit: 0, done: 0 };
    rows.forEach(function (r) { out[r.group] += 1; });
    return out;
  };

  workflow.filterRows = function (rows, key) {
    if (!key || key === 'all' || !workflow.STAGE_GROUPS.some(function (g) { return g.key === key; })) return rows;
    return rows.filter(function (r) { return r.group === key; });
  };

  // 오류 종류를 가른다 — 서버가 안 켜진 것(fetch 자체가 실패, status 없음)과 권한 없음을 따로 안내.
  workflow.overviewError = function (err) {
    const s = err && err.status;
    if (s === 401 || s === 403) return '목록을 볼 권한이 없습니다(' + s + ') — 로그인 사번과 권한을 확인하세요.';
    if (s === 404) return '이 서버는 진행 현황 목록을 지원하지 않습니다(404) — 서버를 최신으로 올리세요.';
    if (s) return '서버 오류로 목록을 불러오지 못했습니다(' + s + ').';
    return '서버에 연결하지 못했습니다 — 서버가 켜져 있는지 확인하세요.';
  };

  // ── 렌더 ────────────────────────────────────────────────────────────
  function esc(s) {
    // chat.js·knowledge.js와 같은 이유 — 폴백이 원문을 그대로 내보내면 XSS가 된다.
    if (root.logic && root.logic.esc) return root.logic.esc(s);
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  const CHOICES = ['참여', '미참여', '보류'];

  // 참여 결정 카드 — 스테퍼보다 앞선 단계(1·2단계)의 일이라 현황판 맨 위에 둔다.
  workflow.renderParticipation = function (el, record) {
    const rows = workflow.participationRows(record);
    if (!rows.length) {
      el.innerHTML = '<p class="wf-empty">반입된 공고가 없어 참여 결정을 할 수 없습니다 ' +
        '— 배치 반입(§5) 또는 CSV 반입이 먼저입니다.</p>';
      return;
    }
    el.innerHTML =
      '<div class="wf-cards-title">참여 결정 <span class="wf-badge ' +
        (record.participationStatus === '참여확정' ? 'ok' :
          record.participationStatus === '검토중' ? 'gap' : 'none') + '">' +
        esc(record.participationStatus || '검토중') + '</span></div>' +
      '<table class="wf-cov"><tbody>' + rows.map(function (r) {
        const cells = r.state === 'done'
          ? '<td>' + esc(r.role || '-') + '</td><td>' + esc(r.by || '-') + '</td>' +
            '<td>' + esc(r.choice) + '</td><td>' + esc((r.at || '').slice(0, 16)) + '</td>'
          : r.state === 'current'
            ? '<td colspan="4">' + CHOICES.map(function (c) {
                return '<button class="wf-dec" data-tier="' + r.tier + '" data-choice="' + c +
                  '">' + c + '</button>';
              }).join(' ') + '</td>'
            : '<td colspan="4" class="wf-empty">대기</td>';
        return '<tr class="' + r.state + '"><td>' + r.tier + '차</td>' + cells + '</tr>';
      }).join('') + '</tbody></table>';
  };

  workflow.renderPanel = function (el, status, coverage, timeline, stageNo) {
    const counts = workflow.stageCounts(timeline);
    const shown = Number(stageNo) || Number(status && status.stage) || 1;
    const steps = workflow.stepperModel(status, counts).map(function (s) {
      return '<div class="wf-step ' + s.state + (s.no === shown ? ' sel' : '') +
        '" data-stage="' + s.no + '"><b>' + s.no + '</b>' +
        esc(s.label) + (s.gate ? '<i class="wf-gate">🛑 ' + esc(s.gate) + '</i>' : '') +
        (s.count ? '<i class="wf-cnt">' + s.count + '</i>' : '') + '</div>';
    }).join('');

    const step = workflow.STAGES.filter(function (s) { return s.no === shown; })[0];
    const people = workflow.stageParticipants(timeline, shown, status);
    const cards = people.map(function (p) {
      const tail = [p.count + '건'].concat(
        p.statusText ? [esc(p.statusText) + ' · ' + (p.progressPct || 0) + '%'] : []).join(' · ');
      return '<div class="wf-card" data-task-id="' + esc(p.taskId || '') + '"' +
        ' data-team="' + esc(p.team) + '"><b>' + esc(p.label) + '</b>' +
        '<span class="wf-card-sum" title="' + esc(p.summary || '') + '">' + esc(p.summary || '') + '</span>' +
        '<span>기록 ' + tail + '</span></div>';
    }).join('') || '<p class="wf-empty">이 단계에는 참여 기록이 없습니다.</p>';

    const sum = workflow.coverageSummary(coverage || {});
    el.innerHTML =
      '<div class="wf-stepper">' + steps + '</div>' +
      '<div class="wf-state">' + (status.running ? '⏳ 실행 중' :
        status.pending_gate ? '🛑 ' + esc(status.pending_gate) + ' 대기' :
        status.failed ? '⚠️ 실패 — 실행을 다시 시도하세요' : '대기') + '</div>' +
      '<div class="wf-cards-title">' + shown + '단계 「' + esc(step ? step.label : '?') +
        '」 참여자 ' + people.length + '명</div>' +
      '<div class="wf-cards">' + cards + '</div>' +
      '<div class="wf-sum">배점표 ' + sum.covered + '/' + sum.total + '항목 · ' +
        sum.coveredScore + '/' + sum.totalScore + '점' +
        (sum.piiTotal ? ' · ⚠️ 개인정보 ' + sum.piiTotal + '건' : '') + '</div>';
  };

  const COV_LABEL = { ok: '작성됨', gap: '미충족', none: '미배정' };

  workflow.renderCoverage = function (el, coverage) {
    const rows = workflow.coverageRows(coverage);
    const covHead = '<table class="wf-cov"><thead><tr><th>평가항목</th><th>분류</th><th>배점</th>' +
      '<th>담당팀</th><th>상태</th><th>비고</th></tr></thead><tbody>';
    if (!rows.length) {
      el.innerHTML = covHead + tblEmpty.rowHtml(6) + '</tbody></table>' +
        tblEmpty.noteHtml('배점표가 아직 없습니다 — 3단계(RFP 공시·배점표 추출) 이후에 표시됩니다.');
      return;
    }
    const sum = workflow.coverageSummary(coverage);
    // 개인정보는 **표의 열이 아니라 요약줄에 팀별로** 둔다(사용자 확정). 항목 단위
    // 데이터가 아니라서 열에 넣으면 같은 값이 그 팀 모든 행에 반복돼, 항목별 값처럼
    // 읽히는 오해가 남는다.
    const pii = workflow.piiLabel(coverage);
    el.innerHTML =
      '<div class="wf-sum">배점표 매핑 — 작성 ' + sum.covered + '/' + sum.total + '항목 · ' +
        sum.coveredScore + '/' + sum.totalScore + '점</div>' +
      (pii ? '<div class="wf-sum wf-pii">' + esc(pii) + '</div>' : '') +
      covHead +
      rows.map(function (r) {
        return '<tr class="' + r.state + '"><td>' + esc(r.item) + '</td>' +
          '<td>' + esc(r.category == null ? '-' : r.category) + '</td>' +
          '<td>' + esc(r.score == null ? '-' : r.score) + '</td>' +
          '<td>' + esc(r.team || '-') + '</td>' +
          '<td><span class="wf-badge ' + r.state + '">' + COV_LABEL[r.state] + '</span></td>' +
          '<td>' + esc(r.gapNote || '') + '</td></tr>';
      }).join('') + '</tbody></table>';
  };

  // 로그 한 줄: "role <부제> · 시각[ · 🧠 모델]" + 본문. 팀 로그와 단계 상세가 같은
  // 형식을 쓴다. 팀 로그(logRows)와 단계 로그(stageEvents) **둘 다** model을 싣는다.
  // r.model이 있을 때만 붙인다 — 없으면 아무것도 안 붙어 사람 발화·비LLM 기록
  // (게이트 통과 알림 등)이 지저분해지지 않는다.
  function logLines(rows, ctx) {
    return rows.map(function (r) {
      const lb = workflow.roleLabel(r.role, {
        team: r.team || (ctx && ctx.team) || null,
        author: r.author, assignee: ctx && ctx.assignee,
      });
      return '<div class="wf-log-row"><div class="wf-who">' + esc(lb.main) +
        (lb.sub ? '<span class="wf-sub">' + esc(lb.sub) + '</span>' : '') +
        ' · ' + esc(r.at) + (r.model ? ' · 🧠 ' + esc(r.model) : '') +
        '</div><pre>' + esc(r.content) + '</pre></div>';
    }).join('');
  }

  function logShell(title, body) {
    return '<div class="wf-log"><div class="wf-log-title">■ ' + esc(title) + '</div>' + body + '</div>';
  }

  workflow.renderLog = function (el, detail, ctx) {
    const rows = workflow.logRows(detail);
    const team = (ctx && ctx.team) || (detail && detail.team) || '작업';
    if (!rows.length) {
      el.innerHTML = logShell(team + ' 작업 로그',
        '<p class="wf-empty">이 작업에는 아직 기록된 지시·보고가 없습니다.</p>');
      return;
    }
    el.innerHTML = logShell(team + ' 작업 로그', logLines(rows, ctx));
  };

  // 스테퍼 단계를 눌렀을 때 — 팀 로그와 같은 자리(#wf-log)를 제목으로 구분해 나눠 쓴다.
  workflow.renderStageLog = function (el, timeline, stageNo) {
    const step = workflow.STAGES.filter(function (s) { return s.no === Number(stageNo); })[0];
    const title = stageNo + '단계 「' + (step ? step.label : '?') + '」 수행 내용';
    const rows = workflow.stageEvents(timeline, stageNo);
    if (!rows.length) {
      el.innerHTML = logShell(title, '<p class="wf-empty">이 단계에는 아직 기록이 없습니다.</p>');
      return;
    }
    el.innerHTML = logShell(title, logLines(rows, null));
  };

  // model: { status: 'ok'|'loading'|'error'|'offline'|'noauth', rows(정렬 끝), filter, error }
  workflow.renderOverview = function (el, model) {
    const head = '<div class="wf-cards-title">제안서 진행 현황</div>';
    const msg = function (t) { return head + '<p class="wf-empty">' + esc(t) + '</p>'; };
    if (model.status === 'offline') { el.innerHTML = msg('서버 모드에서만 볼 수 있습니다 — 서버를 켜고 http://localhost:8080 으로 여세요.'); return; }
    if (model.status === 'noauth') { el.innerHTML = msg('로그인 후 볼 수 있습니다.'); return; }
    if (model.status === 'loading' || model.status === 'idle') { el.innerHTML = msg('불러오는 중…'); return; }
    if (model.status === 'error') {
      el.innerHTML = head + '<p class="ap-err">' + esc(model.error) + '</p>' +
        '<button id="wf-ov-reload">다시 불러오기</button>';
      return;
    }
    const all = model.rows || [];
    const counts = workflow.groupCounts(all);
    const shown = workflow.filterRows(all, model.filter);
    const chips = workflow.STAGE_GROUPS.map(function (g) {
      const on = g.key === (model.filter || 'all');
      return '<button class="wf-chip" data-group="' + g.key + '" aria-pressed="' + on + '">' +
        (on ? '✓ ' : '') + esc(g.label) + '<i>' + counts[g.key] + '</i></button>';
    }).join('');
    const body = shown.map(function (r) {
      return '<tr data-id="' + esc(r.id) + '"' + (r.mine ? ' class="mine"' : '') + '>' +
        '<td><button class="wf-open" data-id="' + esc(r.id) + '">' + esc(r.name) + '</button>' +
          (r.mine ? ' <span class="ad-badge ok" title="내가 담당자로 지정된 기관">★ 내 담당</span>' : '') + '</td>' +
        '<td>' + esc(r.region) + '</td>' +
        '<td>' + esc(r.stageText) + '</td>' +
        '<td><span class="wf-badge ' + r.badge.cls + '">' + esc(r.badge.text) + '</span></td>' +
        '<td>' + r.bidCount + '</td>' +
        '<td>' + esc(r.assigneesText) + '</td>' +
        '<td>' + esc(r.updatedText) + '</td></tr>';
    }).join('');
    el.innerHTML = head +
      '<div class="wf-chips" role="group" aria-label="단계 필터">' + chips +
        '<button id="wf-ov-reload">새로고침</button></div>' +
      '<table class="ad-table wf-ov"><thead><tr><th>기관</th><th>지역</th><th>현재 단계</th><th>상태</th>' +
        '<th>공고</th><th>작업 담당</th><th>마지막 변경</th></tr></thead><tbody>' +
        (shown.length ? body : tblEmpty.rowHtml(7)) + '</tbody></table>' +
      (shown.length ? '' : tblEmpty.noteHtml(all.length ? '이 단계에 해당하는 제안서가 없습니다.' : '등록된 제안서가 없습니다.'));
  };

  // ── 배선 ────────────────────────────────────────────────────────────
  const POLL_MS = 2000;
  let pollTimer = null;
  let selectedId = null;
  let lastStatus = null;
  let selectedTaskId = null;
  // 카드가 단계별 참여자로 바뀌면서 단계 선택이 화면의 축이 됐다 — 아무것도 안 고르면
  // 현재 단계(status.stage)를 본다. 로그 영역만 단계/팀 중 하나를 보여준다.
  let selectedStage = null;
  let logMode = 'stage';         // 'stage' | 'task'
  let lastTimeline = null;
  let lastCoverage = null;
  let lastConsistency = null;
  // 목록/상세 전환 — 'list'가 기본. 섹션의 wf-mode-list 클래스를 CSS가 본다.
  let mode = 'list';
  let ov = { status: 'idle', rows: [], error: '' };
  let ovFilter = 'all';
  let ovSeq = 0;

  function stopPolling() { if (pollTimer) { clearInterval(pollTimer); pollTimer = null; } }
  function startPolling() { stopPolling(); pollTimer = setInterval(function () { refresh(); }, POLL_MS); }

  // 모든 fetch는 r.ok 검사 + catch — 4xx가 성공처럼 보이던 문제(계획 B 최종리뷰) 재발 방지.
  function getJson(url) {
    return fetch(url).then(function (r) {
      if (!r.ok) throw new Error(url + ' → ' + r.status);
      return r.json();
    });
  }

  function el(id) { return document.getElementById(id); }

  function setMode(m) {
    mode = m;
    const sec = el('tab-workflow');
    if (sec) sec.classList.toggle('wf-mode-list', m === 'list');
    if (m === 'list') stopPolling();
  }

  function paintOverview() {
    const box = el('wf-overview');
    if (!box) return;
    workflow.renderOverview(box, { status: ov.status, rows: ov.rows, filter: ovFilter, error: ov.error });
    box.querySelectorAll('.wf-chip').forEach(function (b) {
      b.onclick = function () { ovFilter = b.dataset.group; paintOverview(); };
    });
    box.querySelectorAll('tr[data-id]').forEach(function (tr) {
      tr.onclick = function () { openDetail(tr.dataset.id); };   // 안의 이름 버튼 클릭도 버블링으로 여기 온다
    });
    const re = el('wf-ov-reload');
    if (re) re.onclick = function (ev) { ev.stopPropagation(); loadOverview(); };
  }

  function loadOverview() {
    if (!root.store.isServerMode()) { ov = { status: 'offline', rows: [], error: '' }; paintOverview(); return Promise.resolve(); }
    // 로그아웃 뒤 401 방지 — 사번 없이는 부르지 않는다.
    if (!(root.store.loadSession() || {}).emp) { ov = { status: 'noauth', rows: [], error: '' }; paintOverview(); return Promise.resolve(); }
    const seq = ++ovSeq;
    ov = { status: 'loading', rows: [], error: '' };
    paintOverview();
    return fetch('/workflow/overview').then(function (r) {
      if (!r.ok) { const e = new Error('overview ' + r.status); e.status = r.status; throw e; }
      return r.json();
    }).then(function (payload) {
      if (seq !== ovSeq) return;
      ov = { status: 'ok', rows: workflow.sortOverview(workflow.overviewRows(payload)), error: '' };
      paintOverview();
    }).catch(function (e) {
      if (seq !== ovSeq) return;
      ov = { status: 'error', rows: [], error: workflow.overviewError(e) };
      paintOverview();
    });
  }

  function openDetail(id) {
    setMode('detail');
    const sel = el('wf-inst');
    if (sel) sel.value = id;
    selectInstitution(id);
  }

  // #wf-inst onchange 본문을 그대로 옮긴 것 — 드롭다운과 목록 줄이 같은 경로를 탄다.
  function selectInstitution(id) {
    selectedId = id || null;
    lastStatus = null;
    lastCoverage = null;
    lastTimeline = null;
    lastConsistency = null;
    selectedTaskId = null;
    selectedStage = null;      // 새 기관의 현재 단계로 다시 잡힌다
    logMode = 'stage';
    el('wf-log').innerHTML = '';
    if (!selectedId) { stopPolling(); el('wf-panel').innerHTML = ''; el('wf-coverage').innerHTML = ''; return; }
    refresh().then(function () { if (lastStatus && lastStatus.running) startPolling(); });
  }

  function refresh() {
    if (!selectedId) return Promise.resolve();
    const id = selectedId;
    return Promise.all([
      getJson('/institutions/' + encodeURIComponent(id) + '/status'),
      getJson('/institutions/' + encodeURIComponent(id) + '/coverage-map').catch(function () {
        return { criteria: [], total_score: 0 };   // 매핑은 부가 정보 — 없어도 현황판은 뜬다
      }),
      getJson('/institutions/' + encodeURIComponent(id) + '/timeline').catch(function () {
        return { events: [] };
      }),
      getJson('/consistency?institution_id=' + encodeURIComponent(id)).catch(function () {
        return { findings: [] };
      }),
    ]).then(function (res) {
      if (selectedId !== id) return;               // 폴링 중 기관이 바뀌었으면 버린다
      lastStatus = res[0];
      lastCoverage = res[1];
      lastTimeline = res[2];
      lastConsistency = res[3];
      if (selectedStage === null) selectedStage = Number(res[0].stage) || 1;
      repaint();
      // 돌고 있을 때만 계속 본다 — 멈춰 있으면 폴링도 멈춘다.
      if (!res[0].running) stopPolling();
    }).catch(function (e) {
      stopPolling();
      el('wf-panel').innerHTML = '<p class="wf-empty">현황을 불러오지 못했습니다 — ' + esc(e.message) + '</p>';
    });
  }

  // 내 담당 입찰 건 — team.js와 같은 GET /me/assignments. 실패하면 버튼을 숨기고 화면은 그대로 둔다.
  let mineIds = null, mineFailed = false, mineSeq = 0;
  function loadMine() {
    const token = ++mineSeq;
    return getJson('/me/assignments').then(function (list) {
      if (token !== mineSeq) return;
      mineIds = workflow.mineBidCaseIds(list);
      mineFailed = mineIds === null;
    }).catch(function () {
      if (token !== mineSeq) return;
      mineIds = null; mineFailed = true;
    }).then(function () { if (el('wf-run')) syncButtons(); });
  }

  // 현황판을 통째로 다시 그린다 — 카드가 단계에 딸려 있어 단계가 바뀌면 카드도 바뀐다.
  // 선택한 기관의 대시보드 레코드 — 공고 일정·참여 결정이 여기 실려 있다(계획 D).
  function currentRecord() {
    return (root.store.loadData() || []).filter(function (r) {
      return r.institutionId === selectedId;
    })[0] || null;
  }

  function repaint() {
    if (!lastStatus) return;
    workflow.renderConsistency(el('wf-warn'), lastConsistency);
    workflow.renderParticipation(el('wf-participation'), currentRecord());
    wireDecisions();
    workflow.renderPanel(el('wf-panel'), lastStatus, lastCoverage, lastTimeline, selectedStage);
    workflow.renderCoverage(el('wf-coverage'), lastCoverage);
    wireCards();
    wireSteps();
    syncButtons();
    if (logMode === 'stage') workflow.renderStageLog(el('wf-log'), lastTimeline, selectedStage);
  }

  // 참여자 카드 클릭 → 그 task의 지시·보고 로그(단계 전체가 아니라 그 팀의 스레드).
  function wireCards() {
    let stillThere = false;
    el('wf-panel').querySelectorAll('.wf-card').forEach(function (card) {
      const taskId = card.dataset.taskId;
      if (!taskId) return;
      // toggle이어야 한다 — add만 하면 다른 카드를 눌러도 이전 선택이 안 꺼진다.
      const on = taskId === selectedTaskId;
      card.classList.toggle('hi', on);
      if (on) stillThere = true;
      card.onclick = function () { openLog(taskId, card.dataset.team); };
    });
    // 단계를 옮겨 그 카드가 사라졌으면 팀 로그를 붙잡고 있지 않는다.
    if (logMode === 'task' && selectedTaskId && !stillThere) {
      selectedTaskId = null;
      logMode = 'stage';
      workflow.renderStageLog(el('wf-log'), lastTimeline, selectedStage);
    }
  }

  function openLog(taskId, team) {
    selectedTaskId = taskId;
    logMode = 'task';                       // 로그 영역은 하나 — 단계 로그 대신 팀 로그를 본다
    fetch('/tasks/' + encodeURIComponent(taskId)).then(function (r) {
      if (r.ok) return r.json();
      return r.json().catch(function () { return null; }).then(function (b) {
        const e = new Error('task'); e.status = r.status; e.detail = b && b.detail; throw e;
      });
    }).then(function (detail) {
      if (selectedTaskId !== taskId) return;
      workflow.renderLog(el('wf-log'), detail, { team: team, assignee: detail.assignee });
      wireCards();
    }).catch(function (e) {
      if (selectedTaskId !== taskId) return;   // 그 사이 다른 카드를 골랐으면 버린다
      el('wf-log').innerHTML = '<p class="wf-empty">' + esc(workflow.logFailText(e.status, e.detail)) + '</p>';
    });
  }

  // 스테퍼 단계 클릭 → 참여자 카드와 로그가 그 단계로 갈아끼워진다.
  // 이미 받아둔 timeline을 쓰므로 추가 fetch가 없다.
  function wireSteps() {
    el('wf-panel').querySelectorAll('.wf-step').forEach(function (step) {
      step.onclick = function () { openStage(Number(step.dataset.stage)); };
    });
  }

  function openStage(stageNo) {
    selectedStage = stageNo;
    selectedTaskId = null;
    logMode = 'stage';
    repaint();
  }

  function wireDecisions() {
    el('wf-participation').querySelectorAll('.wf-dec').forEach(function (btn) {
      btn.onclick = function () { submitDecision(Number(btn.dataset.tier), btn.dataset.choice); };
    });
  }

  function wfMsg(text, isErr) { root.dlg.line(el('wf-msg'), text, isErr); }

  function submitDecision(tier, choice) {
    const rec = currentRecord();
    if (!rec || !rec.bidCaseId) return;
    const me = root.store.loadProfile();
    if (!me.name || !me.team) {
      wfMsg('결재를 제출하지 못했습니다. 이름·소속이 비어 있습니다. 내 정보에서 이름·소속을 입력한 뒤 다시 제출하세요.', true);
      return;
    }
    wfMsg('', false);
    root.dlg.confirm({
      title: tier + '차 결재 제출',
      text: '선택: "' + choice + '"\n결재자: ' + (root.roles ? root.roles.roleLabel(me.team) : me.team) + ' ' + me.name +
            '\n제출하면 결재 기록에 남습니다.',
      go: '제출', cancel: '취소',
    }).then(function (ok) { if (ok) sendDecision(rec, me, tier, choice); });
  }

  function sendDecision(rec, me, tier, choice) {
    fetch('/bidcases/' + encodeURIComponent(rec.bidCaseId) + '/participation-decisions', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      // 한글 이름·소속은 헤더가 아니라 body로(X-User-Id는 ASCII만).
      body: JSON.stringify({ tier: tier, role: me.team, by: me.name, choice: choice }),
    }).then(function (r) {
      return r.json().then(function (body) {
        if (!r.ok) {
          const er = new Error(root.errtext ? root.errtext.message(body && body.detail, '') : '');
          er.http = true; throw er;
        }
        return body;
      });
    }).then(function (body) {
      if (body.participation_status === '참여확정') {
        if (body.run_started) wfMsg('참여확정 — 입찰 분석(3·4단계)을 시작했습니다.', false);
        else wfMsg('참여확정을 저장했습니다. 입찰 분석(3·4단계)은 자동으로 시작하지 못했습니다. 쪽지함을 확인하세요.', true);
      }
      // 지도와 카드가 같은 값을 보도록 목록을 다시 받는다.
      return root.app.bootstrapServer().then(function () {
        refresh();
        if (root.render && root.render.drawTicker) root.render.drawTicker();
      }, function () {   // 제출은 끝났다 — 화면만 못 새로 고침(qa 11-23 P2-2: 재제출 방지)
        wfMsg('결재는 제출했습니다. 화면을 새로 고치지 못했습니다. F5로 새로 고치세요.', true);
      });
    }).catch(function (e) {
      wfMsg(e && e.http
        ? (e.message || '결재를 제출하지 못했습니다. 서버가 받지 않았습니다. 목록을 새로 고친 뒤 다시 제출하세요.')
        : '결재를 제출하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 제출하세요.', true);
    });
  }

  function syncButtons() {
    const run = el('wf-run'), ok = el('wf-approve'), no = el('wf-reject');
    if (!run) return;
    const ra = workflow.runAccess(root.store.loadProfile(), root.store.loadSession(), currentRecord(), mineIds, mineFailed);
    run.style.display = ra.allowed ? '' : 'none';
    run.disabled = !ra.allowed || !workflow.runnable(lastStatus);
    const rh = el('wf-run-hint');
    if (rh) rh.textContent = ra.allowed ? '' : ra.reason;
    const gated = !!(lastStatus && lastStatus.pending_gate);
    const acc = workflow.gateAccess(root.store.loadProfile(), root.store.loadSession());
    ok.disabled = no.disabled = !(gated && acc.allowed);
    // 이유는 "승인할 차례인데 권한이 없을 때"만 보인다(대기 중인 게이트가 없으면 말할 거리가 없다).
    const showWhy = gated && !acc.allowed;
    const hint = el('wf-gate-hint');
    if (hint) hint.textContent = showWhy ? acc.reason : '';
    ok.title = no.title = showWhy ? acc.reason : '';
  }
  workflow.onProfileChange = function () {   // 계정 전환 때 app.js가 부른다 — 담당 목록도 다시 받는다
    if (!el('wf-run')) return;
    mineIds = null; mineFailed = false;
    syncButtons();
    loadMine();
  };

  function showActErr(text) { const e = el('wf-act-err'); if (e) e.textContent = text; }

  function act(url, body) {
    const opts = { method: 'POST' };
    if (body) {
      opts.headers = { 'Content-Type': 'application/json', 'X-User-Id': 'web-user' };
      opts.body = JSON.stringify(body);
    }
    return fetch(url, opts).then(function (r) {
      if (!r.ok) {
        return r.json().catch(function () { return null; }).then(function (b) {
          showActErr(workflow.failText(r.status, b));
        });
      }
      showActErr('');
      return refresh().then(startPolling);        // 액션 직후에는 잠시 따라붙는다
    }).catch(function () { showActErr('서버에 연결하지 못해 처리되지 않았습니다.'); });
  }

  function renderControls() {
    const rows = (root.store && root.store.loadData() || []).filter(function (r) { return r.institutionId; });
    el('wf-controls').innerHTML =
      '<button id="wf-back">← 목록</button>' +
      '<select id="wf-inst"><option value="">기관 선택…</option>' +
      rows.map(function (r) {
        return '<option value="' + esc(r.institutionId) + '">' + esc(r.name) + '</option>';
      }).join('') + '</select>' +
      '<button id="wf-run">▶ 실행</button>' +
      '<span id="wf-run-hint" class="wf-hint" role="status"></span>' +
      // 결재자는 서버가 로그인 사번의 이름으로 기록한다 — 입력칸을 두지 않는다.
      '<input id="wf-comment" placeholder="의견(선택)" size="20" aria-label="결재 의견">' +
      '<button id="wf-approve" aria-describedby="wf-gate-hint">승인</button>' +
      '<button id="wf-reject" aria-describedby="wf-gate-hint">반려</button>' +
      '<span id="wf-gate-hint" class="wf-hint" role="status"></span>' +
      '<span id="wf-act-err" class="ap-err" role="alert"></span>';
    if (!rows.length) {
      el('wf-panel').innerHTML = '<p class="wf-empty">서버에 등록된 기관이 없습니다 — CSV 반입 후 다시 여세요.</p>';
    }

    el('wf-inst').onchange = function () { selectInstitution(this.value || null); };
    el('wf-back').onclick = function () { setMode('list'); loadOverview(); };
    el('wf-run').onclick = function () {
      if (!selectedId) return;
      act('/institutions/' + encodeURIComponent(selectedId) + '/run', null);
    };
    function checkpoint(approved) {
      if (!selectedId) return;
      act('/institutions/' + encodeURIComponent(selectedId) + '/checkpoint', {
        approved: approved,
        comment: el('wf-comment').value || null,
      });
    }
    el('wf-approve').onclick = function () { checkpoint(true); };
    el('wf-reject').onclick = function () { checkpoint(false); };
    syncButtons();
  }

  workflow.mount = function () {
    renderControls();
    loadMine();
    const sel = el('wf-inst');
    if (selectedId && sel) sel.value = selectedId;   // 상세로 들어가면 다시 선택되므로 폴링은 시작하지 않는다
    setMode('list');
    loadOverview();
  };

  // 비활성 탭에서는 폴링을 멈춘다(브라우저가 백그라운드 타이머를 스로틀하는 것과 무관하게 명시적으로).
  workflow.unmount = function () { stopPolling(); };

  if (typeof module !== 'undefined' && module.exports) module.exports = workflow;
  else root.workflow = workflow;
})(typeof self !== 'undefined' ? self : this);
