(function (root) {
  'use strict';
  // 영업 추진 준비 › 제안 준비 현황 — 제안 확정 기관 × 준비 체크리스트 표(NEXT 102). 엑셀 머리줄(묶음 1행 + 하위 칸 2행)을 그대로 옮긴다.
  // 규격: handoff/agents/design-reviewer/2026-11-23_1049_ae4db5c1.md 5·6절. 서버 계약: handoff/agents/backend-dev/2026-11-23_1027_ab347621.md 3-0.
  //   GET /prep-board[?scope=mine|team|dept][&include_ended=true] (조회 범위 11-24, backend af8643b6) · PUT /bidcases/{id}/prep/board-checks/{col} {mark_cd, base_rev}
  //   머리 X-Screen-Id: prep_dashboard · X-Button-Id: open | refresh | dash_check
  // main 결정(11-23): 칸은 columns[] 그대로(27), 묶음 머리는 groups, 정렬은 서버 순서, 자동 새로고침 없음, 브라우저 저장소 안 씀.
  // 앞 절반은 순수 함수(node 테스트 대상), 뒤 절반은 DOM 배선 — prep.js가 show()를 부를 때만 실행된다.
  const pb = {};
  const isNode = typeof require === 'function' && typeof module !== 'undefined';
  const logic = isNode ? require('./logic.js') : root.logic;
  const prep = isNode ? require('./prep.js') : root.prep;
  const guide = isNode ? require('./guide.js') : root.guide;
  const tblEmpty = isNode ? require('./tblempty.js') : root.tblEmpty;
  const skel = isNode ? require('./skel.js') : root.skel;

  function esc(s) { return logic.esc(s == null ? '' : s); }
  function str(v) { return v == null ? '' : String(v); }
  function has(o, k) { return Object.prototype.hasOwnProperty.call(o, k); }

  pb.SCREEN = 'prep_dashboard';
  pb.MARK_ORDER = ['DONE', 'IN_PROGRESS', 'NA', 'NONE'];
  // 조회 범위(사용자 11-24): 내 작업·팀 작업·부서 작업 3가지뿐(전체·이름별 거르기 없음). 범위는 서버가 거른다 — GET /prep-board?scope=
  pb.SCOPES = ['mine', 'team', 'dept'];
  pb.scopeValid = function (s) { return pb.SCOPES.indexOf(s) >= 0; };
  // 개설 승인 전 — 활성 담당 배정이 개설 승인 때 생기므로 이 줄의 손 칸은 아무도 체크하지 못한다(D31, 팀 결정 A).
  pb.PRE_OPEN_STATES = ['CONFIRMED', 'OPEN_PENDING'];
  pb.preOpen = function (row) {
    return !!row && !row.ended && pb.PRE_OPEN_STATES.indexOf(str(row.state_cd)) >= 0;
  };
  // WON·LOST = 결과발표(RESULT) 칸 전용 값(NEXT 125 S3a, 서버 067 코드표 '선정'·'탈락')
  const MARK_NAMES = { DONE: '완료', IN_PROGRESS: '진행', NA: '비대상', NONE: '시작 전', WON: '선정', LOST: '탈락' };
  const RESULT_ONLY = ['WON', 'LOST'];

  // ── 문구 (규격 5-1) ───────────────────────────────────────────────
  const T = {
    title: '제안 준비 현황',
    hint: '— 제안 확정한 기관의 준비 진행을 칸마다 봅니다. 담당 기관의 칸을 눌러 체크하세요.',
    retry: '다시 시도',
    loadErr: '제안 준비 현황을 불러오지 못했습니다.',
    refresh: '새로 고침',
    refreshing: '새로 고치는 중…',
    scopeMine: '내 작업',
    scopeTeam: '팀 작업',
    scopeDept: '부서 작업',
    emptyMine: '내가 제안 확정했거나 담당한 기관이 없습니다. 목표/관심 기관 설정에서 올해 목표 기관을 고르고 표 위 [제안 사전준비]를 누르면 여기에 나타납니다.',
    emptyTeam: '우리 팀이 담당이거나 시작한 기관이 없습니다.',
    emptyTeamSolo: '내가 담당하거나 시작한 기관이 없습니다.',
    emptyDept: '부서에 제안 사전준비를 시작한 기관이 없습니다. 목표/관심 기관 설정에서 목표 기관을 고르고 [제안 사전준비]를 누르면 여기에 나타납니다.',
    seeMine: '내 작업 보기',
    seeDept: '부서 작업 보기',
    seeTeam: '팀 작업 보기',
    openMap: '목표/관심 기관 설정 열기',
    all: '전체',   // headModel이 묶음 이름과 같은 하위 칸 이름으로 쓴다(조회 범위와 무관)
    chipEnded: '확정 취소',
    saving: '저장 중…',
    infoNoView: '이 기관의 상세는 볼 수 없습니다. 상세는 담당자와 그 팀의 영업팀장, 영업부장이 봅니다.',
    infoNotMine: '체크는 이 기관의 담당 영업만 합니다.',
    infoAuto: '사전준비 과제에서 시스템이 채웁니다.',
    infoAutoProposal: '디자이너 작업 결과로 시스템이 채웁니다.',
    infoNotice: '공고 판정에서 가져옵니다.',
    infoRate: '기관 상세 금리 승인에 적은 내용으로 채웁니다.',
    infoNoCheck: '아직 체크하지 않았습니다.',
    chipPre: '개설 전',
    ariaPre: ', 개설 승인 뒤 담당 영업이 체크',
    recheck: '추가 확인 필요 — 선정·탈락을 골라 주세요',
    recheckShort: '추가확인',
    infoPre: '개설 승인 뒤 정해지는 담당 영업이 체크합니다.',
    legendPre: '개설 승인 전 — 담당이 정해지면 체크합니다',
    back: '← 제안 준비 현황으로',
    // 전산 짧은 표(12-15, NEXT 200) — 규격 handoff/agents/design-reviewer/2026-12-15_0759_aef7a9b6.md 4~6절
    itRangeMine: '내 배정 건',
    itRangeTeam: '팀원 배정 건 포함',
    itEmptyMine: '나에게 배정된 제안서 작성 건이 없습니다.',
    itEmptyTeam: '팀에 배정된 제안서 작성 건이 없습니다.',
    itNoView: '이 건의 상세는 담당 전산 직원만 볼 수 있습니다.',
    itNoNotice: '아직 입찰 공고 전',
    itGroup: '제안서 작성',
    err400: '저장하지 못했습니다. 화면을 새로 고친 뒤 다시 고르세요.',
    errNet: '연결이 끊겨 저장하지 못했습니다. 연결을 확인하고 다시 고르세요.',
    err404: '이 칸이나 기관을 찾을 수 없습니다. [새로 고침]으로 확인하세요.',
    forbidden: function (roleLabel) {
      return '이 화면은 영업부서만 볼 수 있습니다. 지금 계정(' + (roleLabel || '소속 없음') + ')으로는 볼 수 없습니다.';
    },
  };
  pb.T = T;

  // ── 날짜·시각 ────────────────────────────────────────────────────
  // 칸의 날짜 줄은 해와 상관없이 MM-DD. 올해가 아니면 이름 줄 앞에 'YY년'(yearText)을 붙인다. 전체 날짜는 말풍선·낭독에 나온다.
  pb.dateText = function (d) {
    const m = /^\d{4}-(\d{2}-\d{2})/.exec(str(d));
    return m ? m[1] : '';
  };
  // 올해가 아니면 'YY년', 올해이거나 읽을 수 없으면 ''
  pb.yearText = function (d, today) {
    const m = /^(\d{4})-\d{2}-\d{2}/.exec(str(d));
    if (!m) return '';
    const y = /^(\d{4})/.exec(str(today));
    const thisYear = y ? y[1] : String(new Date().getFullYear());
    return m[1] === thisYear ? '' : m[1].slice(2) + '년';
  };
  pb.fullDate = function (d) {
    const m = /^(\d{4}-\d{2}-\d{2})/.exec(str(d));
    return m ? m[1] : '';
  };
  pb.hm = function (d) {
    const x = d || new Date();
    const p = function (n) { return (n < 10 ? '0' : '') + n; };
    return p(x.getHours()) + ':' + p(x.getMinutes());
  };

  // 조사: 을/를은 prep.josa, '로/으로'는 받침 ㄹ도 '로'.
  pb.ro = function (name) {
    const s = str(name).trim();
    if (!s) return '로';
    const code = s.charCodeAt(s.length - 1);
    if (code < 0xAC00 || code > 0xD7A3) return '로';
    const b = (code - 0xAC00) % 28;
    return b === 0 || b === 8 ? '로' : '으로';
  };

  // ── 값 이름·글리프 ────────────────────────────────────────────────
  pb.markName = function (marks, cd) {
    const hit = (Array.isArray(marks) ? marks : []).filter(function (m) { return m && m.mark_cd === cd; })[0];
    const n = hit ? str(hit.name).trim() : '';
    return n || MARK_NAMES[cd] || '';
  };
  // 칸별 표시 이름: 결과발표(RESULT) 칸의 NA는 '발표 대기'(코드·서버 값은 NA 그대로, 다른 칸은 '비대상')
  pb.RESULT_NA_NAME = '발표 대기';
  pb.markNameAt = function (marks, cd, colCd) {
    return colCd === 'RESULT' && cd === 'NA' ? pb.RESULT_NA_NAME : pb.markName(marks, cd);
  };
  // 이름표 목록(marks)에 결과 전용 값(result_marks의 WON·LOST — name·symbol)을 덧붙인다. 없으면 기존 목록 그대로.
  pb.mergeResultMarks = function (marks, resultMarks) {
    const base = Array.isArray(marks) ? marks : [];
    const extra = (Array.isArray(resultMarks) ? resultMarks : []).filter(function (m) {
      return m && RESULT_ONLY.indexOf(m.mark_cd) >= 0 && !base.some(function (b) { return b && b.mark_cd === m.mark_cd; });
    });
    return extra.length ? base.concat(extra) : base;
  };
  // 칸 안에 글리프 대신 보일 글자: WON·LOST는 서버 기호(symbol)가 있으면 그것, 없으면 이름('선정'·'탈락'). 그 밖은 ''.
  pb.markText = function (marks, cd) {
    if (RESULT_ONLY.indexOf(cd) < 0) return '';
    const hit = (Array.isArray(marks) ? marks : []).filter(function (m) { return m && m.mark_cd === cd; })[0];
    const sym = hit ? str(hit.symbol).trim() : '';
    return sym || pb.markName(marks, cd);
  };
  // 결과발표 칸에 남은 옛 '완료·진행' 값 → 담당이 선정·탈락을 다시 골라야 한다(서버 result_recheck)
  // 끝난 건(중단·취소)은 다시 고를 수 없으니 띄우지 않는다 — 옛 값의 표시와 날짜만 남는다(사용자 11-27 '가'안)
  pb.needRecheck = function (row, cd) {
    return cd === 'RESULT' && !!row && !row.ended && row.result_recheck === true;
  };
  // ── 결과발표 '탈락' 마무리(사용자 12-13 밤) ─────────────────────────
  // 규격: handoff/agents/design-reviewer/2026-12-13_2337_a793549b.md · 서버 계약: handoff/agents/backend-dev/2026-12-13_2230_a24ef6ff.md 6절.
  // '탈락'을 고르면 확인 창(제목 '안내') → [확인]이면 PUT 한 번에 {mark_cd:'LOST', base_rev, finish_lost:true}(X-Button-Id lost_finish). [취소]면 요청 없음.
  // 마무리면 결과발표 뒤 14칸(서버 lost_finish_cols)은 값을 그대로 둔 채 화면이 '-'(탈락으로 마침)로 가린다 — 누를 수 없다.
  pb.FIN_NAME = '탈락으로 마침';
  pb.FIN_BUTTON = 'lost_finish';
  pb.FIN_ASK = { title: '안내', text: '제안 준비를 마칩니다.', go: '확인', cancel: '취소' };   // 단추 순서는 공통 계약 [취소][확인], 첫 커서는 [취소]
  pb.FIN_NOTIFY_HEAD = prep.FIN_NOTIFY_HEAD;   // 문구 원본은 prep.js(상세 띠와 같은 말)
  pb.FIN_NOTIFY_TEXT = prep.FIN_NOTIFY_TEXT;
  // 이 칸이 마무리 칸인가 — 줄이 마무리됐고 서버가 준 칸 목록에 있을 때만
  pb.isFinCell = function (row, cd, lostCols) {
    return !!row && row.lost_finished === true && Array.isArray(lostCols) && lostCols.indexOf(cd) >= 0;
  };
  // 결과발표에서 '탈락'을 고를 때 확인 창이 먼저 떠야 하는가 — 마무리 전의 탈락(옛 탈락 건에서 다시 '탈락'을 고르는 경우 포함)은 같은 값 검사보다 먼저 묻는다.
  pb.needFinish = function (row, cd, mark) {
    return cd === 'RESULT' && mark === 'LOST' && !(row && row.lost_finished === true);
  };
  pb.checkBody = function (mark, base, finish) {
    const b = { mark_cd: mark, base_rev: base };
    if (finish) b.finish_lost = true;
    return b;
  };
  // 결과발표 저장 성공 문구(낭독·flash). 쪽지가 1통 이상 갔을 때만 뒷 문장 — 못 알렸으면 띠가 말한다.
  pb.finishOkText = function (notified) {
    return '결과발표를 탈락으로 저장하고 제안 준비를 마쳤습니다.' + (Number(notified) > 0 ? ' 팀장에게 쪽지를 보냈습니다.' : '');
  };
  // 팀장에게 못 알렸을 때의 띠 마크업(경고 모양). inst가 있으면(목록) 기관명을 앞에 붙인다.
  pb.notifyBandHtml = function (inst) {
    const name = str(inst).trim();
    return guide.bandHtml({ head: pb.FIN_NOTIFY_HEAD, text: (name ? name + ': ' : '') + pb.FIN_NOTIFY_TEXT, tone: 'warn', role: 'status' });
  };
  // 결재선 미지정 경고 띠(#pb-warn, 12-14): [팀 작업]이고 teamResolved가 false일 때만. 상태 정보라 상단 띠로 둔다(닫기 단추 없음).
  pb.WARN_HEAD = '상위 결재자 미지정';
  pb.WARN_TEXT = '팀 작업에 내가 담당하거나 시작한 기관만 나옵니다. 시스템 관리자에게 상위 결재자 지정을 요청하세요.';
  pb.scopeWarnHtml = function (scope, teamResolved) {
    if (scope !== 'team' || teamResolved !== false) return '';
    return guide.bandHtml({ head: pb.WARN_HEAD, text: pb.WARN_TEXT, tone: 'warn', role: 'status' });
  };
  // 전산 표가 건이 많아 서버가 앞쪽만 줬을 때의 회색 안내 한 줄(경고색 아님, 12-15 qa).
  pb.TRUNC_TEXT = '건이 많아 앞쪽 일부만 보입니다. 검색도 보이는 건 안에서만 찾습니다.';
  pb.truncWarnHtml = function (truncated) {
    return truncated === true ? '<p class="pb-trunc" role="status">' + esc(pb.TRUNC_TEXT) + '</p>' : '';
  };
  // 확인 창 — 열려 있지 않거나 dlg가 없으면 false(요청하지 않는다). 소스 규칙상 confirm 호출 표기를 쓰지 않는다.
  pb.askFinish = function () {
    const d = root.dlg || (typeof globalThis !== 'undefined' ? globalThis.dlg : null);
    const ask = d && d.confirm;
    return ask ? ask.call(d, pb.FIN_ASK) : Promise.resolve(false);
  };
  pb.glyphKind = function (mark) {
    return mark === 'DONE' ? 'done' : mark === 'IN_PROGRESS' ? 'prog' : mark === 'NA' ? 'na' : '';
  };
  const GLYPH_PATH = { done: 'M2.5 6.4 5 8.9 9.6 3.2', prog: 'M6 2.3 10.2 9.6H1.8Z', na: 'M3 6h6',
    soon: 'M6 1.8v5.4M6 9.4v.6', late: 'M6 2a4 4 0 1 0 .01 0M6 3.8V6.2l1.6 1' };
  // 문자 아이콘(V·△) 대신 SVG 획 글리프(DESIGN 아이콘 규칙). 시작 전은 빈 칸.
  pb.glyphSvg = function (kind) {
    if (!has(GLYPH_PATH, kind)) return '';
    return '<svg class="pb-g ' + kind + '" viewBox="0 0 12 12" aria-hidden="true"><path d="' + GLYPH_PATH[kind] + '"/></svg>';
  };
  const CK = '<svg class="ck" viewBox="0 0 12 12" aria-hidden="true"><path d="M2.5 6.4 5 8.9 9.6 3.2"/></svg>';

  // ── 열 머리 2단 구성 ──────────────────────────────────────────────
  // columns[{col_cd,label,group,kind,editable}] 순서 그대로. 같은 group이 이어지면 묶음 머리(colspan) + 하위 칸, 묶음이 없으면 rowspan 2.
  // 하위 칸 이름이 묶음 이름과 같으면 '전체'(규격 P1-1). → { top:[{type,...}], sub:[{cd,label,auto,gs}] }
  pb.headModel = function (columns, groups) {
    const cols = Array.isArray(columns) ? columns : [];
    const g = groups && typeof groups === 'object' ? groups : {};
    const top = [], sub = [];
    let i = 0;
    while (i < cols.length) {
      const c = cols[i] || {};
      if (!c.group) {
        top.push({ type: 'single', cd: str(c.col_cd), label: str(c.label), auto: c.kind === 'AUTO' });
        i += 1;
        continue;
      }
      let j = i;
      while (j < cols.length && cols[j] && cols[j].group === c.group) j += 1;
      const label = has(g, c.group) ? str(g[c.group]) : str(c.group);
      top.push({ type: 'group', group: str(c.group), label: label, span: j - i });
      for (let k = i; k < j; k += 1) {
        sub.push({ cd: str(cols[k].col_cd), label: str(cols[k].label) === label ? T.all : str(cols[k].label), auto: cols[k].kind === 'AUTO', gs: k === i });
      }
      i = j;
    }
    return { top: top, sub: sub };
  };

  // 칸마다 한 줄: { cd, label, fullLabel('묶음 › 칸'), kind, editable, auto, gs(묶음 첫 칸) }
  pb.colInfos = function (columns, groups) {
    const cols = Array.isArray(columns) ? columns : [];
    const g = groups && typeof groups === 'object' ? groups : {};
    return cols.map(function (c, i) {
      const prev = i > 0 ? cols[i - 1] : null;
      const gl = c.group ? (has(g, c.group) ? str(g[c.group]) : str(c.group)) : '';
      const label = str(c.label);
      return {
        cd: str(c.col_cd), label: label, kind: str(c.kind), editable: c.editable === true, auto: c.kind === 'AUTO',
        marks: Array.isArray(c.marks) ? c.marks.filter(function (k) { return has(MARK_NAMES, k); }) : [],   // 이 칸이 받는 값(옛 서버는 없음 → 기존 4개)
        gs: !!c.group && (!prev || prev.group !== c.group),
        fullLabel: gl && gl !== label ? gl + ' › ' + label : label,
      };
    });
  };

  // ── 칸 모양 ──────────────────────────────────────────────────────
  // 날짜가 곧 내용인 칸(사용자 12-08): 진행이면 '예정 △'(예정일 원천은 아직 없다).
  pb.DATE_COLS = ['FIN_COMMITTEE', 'RATE_PRE', 'BIZ_COMMITTEE', 'PT', 'CEREMONY'];
  // 금리 승인 칸(서버 계산 — state·hold_cd·approved_on, mark_cd 없음) → { mark, date(YYYY-MM-DD 또는 '') }. date = 영업관리부가 승인한 날(저장한 날이 아니다).
  pb.rateState = function (cell) {
    const c = cell && typeof cell === 'object' ? cell : {};
    if (c.state === 'NA' || c.hold_cd === 'NON_TARGET') return { mark: 'NA', date: '' };
    if (c.state === 'DONE') return { mark: 'DONE', date: pb.fullDate(c.approved_on) };
    if (c.state === 'OPEN' && c.hold_cd === 'TARGET') return { mark: 'IN_PROGRESS', date: '' };
    return { mark: 'NONE', date: '' };
  };
  const RATE_NAMES = { DONE: '승인', IN_PROGRESS: '진행 중', NA: '비대상', NONE: '시작 전' };

  // ── 날짜·임박·지남(2단계, 사용자 12-08) ── 상태는 서버 proposal_prep 값을 쓴다. 금리 승인은 색이 없다.
  pb.BOARD_DATE = 'BOARD_DATE';   // 화면에서만 끼우는 읽기 전용 '개최일' 칸(서버 열 정의에는 없다)
  const BOARD_COLS = ['BOARD_SECRETARIAT', 'BOARD_AUDIT', 'BOARD_MONITOR', 'BOARD_COMPLIANCE'];
  const EVENT_NAMES = { FIN_COMMITTEE: '개최일', BIZ_COMMITTEE: '개최일', PT: '일시', CEREMONY: '날짜' };
  const SIDE_KEYS = { PROPOSAL: 'proposal', SUBMIT_DOCS: 'docs', PROPOSAL_SUBMIT: 'submit' };   // appr(품의)은 칸이 둘이라 칠하지 않는다
  const LEVEL_NAMES = { soon: '임박', late: '지남' };
  function levelOf(state, ended) { return ended ? '' : state === 'OVERDUE' ? 'late' : state === 'DUE_SOON' ? 'soon' : ''; }
  function markOf(cell) { return cell && has(MARK_NAMES, cell.mark_cd) ? cell.mark_cd : 'NONE'; }

  // '개최일' 칸을 이사회 묶음의 마지막 칸(준법) 오른쪽에 끼운다. 두 번 불러도 하나다.
  pb.viewColumns = function (columns) {
    const cols = Array.isArray(columns) ? columns.filter(function (c) { return c && c.col_cd !== 'RATE_PRE'; }).map(function (c) {
      return c.col_cd === 'FIN_COMMITTEE' ? Object.assign({}, c, { label: '금리승인' }) : c;
    }) : [];
    if (cols.some(function (c) { return c && c.col_cd === pb.BOARD_DATE; })) return cols;
    let last = -1;
    cols.forEach(function (c, i) { if (c && c.group === 'BOARD') last = i; });
    if (last >= 0) cols.splice(last + 1, 0, { col_cd: pb.BOARD_DATE, label: '개최일', group: 'BOARD', kind: 'DATE', editable: false });
    return cols;
  };

  // 개최일 칸: 대상 부서의 확인 상태를 모은다. 모두 DONE이면 DONE, 아니면 가장 급한 것, 모두 비대상이면 NA.
  function boardDate(row) {
    const views = [];
    let prog = false;
    BOARD_COLS.forEach(function (cd) {
      const cell = row.cells && row.cells[cd];
      const v = pb.dueView({ cd: cd }, row, cell);
      if (!v) return;
      views.push(v);
      if (v.state !== 'NA' && markOf(cell) === 'IN_PROGRESS') prog = true;
    });
    if (!views.length) return null;
    const t = views.filter(function (v) { return v.state !== 'NA'; });
    let state = !t.length ? 'NA' : t.every(function (v) { return v.state === 'DONE'; }) ? 'DONE'
      : ['OVERDUE', 'DUE_SOON', 'PROGRESS'].filter(function (s) { return t.some(function (v) { return v.state === s; }); })[0] || 'NONE';
    // 서버 이사회 단계(12-12): 하나라도 작성 중이면 진행, 일부 완료면 완료. 임박·지남·손 표시 판정이 앞서면 그대로 둔다.
    const bs = row.proposal_prep && row.proposal_prep.board_stage;
    if (bs && typeof bs === 'object') {
      if (bs.state === 'DONE' && (state === 'NONE' || state === 'PROGRESS' || state === 'NA')) state = 'DONE';
      else if (bs.state === 'OPEN' && bs.hold_cd === 'TARGET' && state !== 'NA' && state !== 'DONE') prog = true;
    }
    const dated = t.filter(function (v) { return v.date; })[0];
    return { type: 'date', name: '이사회 개최일', state: state, level: levelOf(state, row.ended), date: dated ? dated.date : '',
      tbd: t.some(function (v) { return v.tbd; }), known: views[0].known, time: '', prog: prog && !row.ended };
  }

  // 칸 하나의 날짜 재료 → null | { type: event|board|side|submit|date, name, state, level(''|soon|late), date, tbd, known, time, sent(submit만) }
  pb.dueView = function (info, row, cell) {
    const pp = row && row.proposal_prep;
    if (!pp) return null;
    const cd = info.cd;
    if (cd === pb.BOARD_DATE) return boardDate(row);
    const mark = markOf(cell);
    const board = BOARD_COLS.indexOf(cd) >= 0;
    if (board || has(EVENT_NAMES, cd)) {
      const d = pp.due_cells && pp.due_cells[cd];
      if (!d) return null;
      const state = mark === 'NA' ? 'NA' : mark === 'DONE' ? 'DONE' : str(d.state) || 'NONE';   // 손 표시 완료·비대상이 우선
      return { type: board ? 'board' : 'event', name: board ? '이사회 개최일' : EVENT_NAMES[cd], state: state, level: levelOf(state, row.ended),
        date: state === 'NA' ? '' : pb.fullDate(d.date), tbd: d.tbd === true, known: pp.known !== false,
        time: cd === 'PT' && state !== 'NA' ? str(pp.pt && pp.pt.time) : '' };
    }
    if (!has(SIDE_KEYS, cd) || pp.known === false || row.ended || mark === 'NA') return null;
    const s = pp[SIDE_KEYS[cd]];
    // 제출 칸의 날짜는 내부 마감이 아니라 기관 공식 마감일(서버 state도 이 날로 판정, 사용자 12-08). 없으면 날짜·임박·지남 없음.
    if (cd === 'PROPOSAL_SUBMIT') {
      const state = mark === 'DONE' ? 'DONE' : s && ['PROGRESS', 'DUE_SOON', 'OVERDUE'].indexOf(s.state) >= 0 ? s.state : '';
      if (!state) return null;
      const date = pb.fullDate(s && s.due_notice);
      return { type: 'submit', name: '기관 마감일', state: state, level: date ? levelOf(state, false) : '', date: date, tbd: false, known: !!date, time: '',
        sent: pb.fullDate(s && s.submitted_on) };
    }
    if (mark === 'DONE') return null;
    if (!s || ['PROGRESS', 'DUE_SOON', 'OVERDUE'].indexOf(s.state) < 0) return null;
    const open = row.can_view !== false;   // 상세를 못 여는 줄은 서버가 내부 마감을 비운다 — '미입력'으로 말하지 않는다
    return { type: 'side', name: '내부 마감일', state: s.state, level: levelOf(s.state, false), date: open ? pb.fullDate(pp.due_internal) : '',
      tbd: pp.due_internal_tbd === true, known: open, time: '' };
  };

  // 말풍선·aria에 더하는 날짜 말
  pb.dueParts = function (info, row, cell) {
    const parts = [];
    const v = pb.dueView(info, row, cell);
    const submit = info.cd === 'PROPOSAL_SUBMIT';
    const status = submit && cell && !(row && row.ended) ? cell.submit_status : '';
    if (status === 'PENDING') parts.push({ l: '', v: '팀장 확인 대기' });
    if (status === 'REOPEN_PENDING') parts.push({ l: '', v: '취소 대기' });
    if (v && v.state !== 'NA' && !(v.type === 'board' && v.state === 'DONE')) {
      const want = v.type === 'side' || v.prog === true || (!(row && row.ended) && markOf(cell) === 'IN_PROGRESS');
      // 제출 칸의 기관 마감일은 아래에서 한 번만 말한다(끝난 줄에도 나오게)
      if (v.type !== 'submit' && v.date) parts.push({ l: v.name, v: v.date + (v.time ? ' ' + v.time : ''), mono: true });
      else if (v.type !== 'submit' && v.known && want) parts.push({ l: v.name, v: v.tbd ? '미정' : '미입력' });
      if (v.level) parts.push({ l: '기한', v: LEVEL_NAMES[v.level] });
    }
    const s = submit && row && row.proposal_prep && row.proposal_prep.submit;
    if (s && pb.fullDate(s.due_notice)) parts.push({ l: '기관 마감일', v: pb.fullDate(s.due_notice), mono: true });
    if (s && pb.fullDate(s.submitted_on)) parts.push({ l: '제출일', v: pb.fullDate(s.submitted_on), mono: true });
    return parts;
  };
  function dueAria(info, row, cell) {
    const v = pb.dueView(info, row, cell);
    return pb.dueParts(info, row, cell).filter(function (p) { return p.l !== '기한'; })
      .map(function (p) { return ', ' + (p.l ? p.l + ' ' : '') + p.v; }).join('') + (v && v.level === 'late' ? ', 완료 전' : '');
  }

  // 저장 직후 그 칸의 날짜 상태만 다시 정한다(서버 cellState와 같은 규칙). 돌려주는 값 = 바꾸기 전(실패 때 되돌림).
  // row.cells를 새 값으로 바꾸기 전에 부른다.
  pb.applyMark = function (row, cd, mark, today, soonDays) {
    const all = row && row.proposal_prep && row.proposal_prep.due_cells;
    const d = all && all[cd];
    if (!d) return null;
    if (d.state === 'NA' && markOf(row.cells && row.cells[cd]) !== 'NA') return null;   // 상세 단계가 '대상 아님'인 칸
    let state = mark === 'NA' ? 'NA' : mark === 'DONE' ? 'DONE' : 'NONE';
    const date = pb.fullDate(d.date), now = pb.fullDate(today);
    if (state === 'NONE' && date && now && (!row.case_status || row.case_status === 'ACTIVE')) {
      const p = now.split('-').map(Number);
      const until = new Date(Date.UTC(p[0], p[1] - 1, p[2] + (soonDays == null ? 3 : Number(soonDays)))).toISOString().slice(0, 10);
      state = date < now ? 'OVERDUE' : date <= until ? 'DUE_SOON' : 'PROGRESS';
    }
    all[cd] = Object.assign({}, d, { state: state });
    return d;
  };
  // 제출서류 칸의 필수 서류 숫자(서버 칸 docs_listed·docs_required·docs_ready — PrepBoardService.putDocCounts). 값이 없으면(읽기 실패) null.
  // 완료 표시는 담당 영업이 손으로 한다 — 필수가 다 체크돼도 이 숫자는 완료 표시를 바꾸지 않는다(사용자 12-03).
  // → null | { state: 'empty'(목록 0건) | 'none'(필수 0개) | 'short'(n/m) | 'all'(필수 모두 체크), listed, req, ready }
  pb.docState = function (cell, mark) {
    const c = cell && typeof cell === 'object' ? cell : {};
    if (c.docs_listed == null || c.docs_required == null || c.docs_ready == null) return null;
    const listed = Number(c.docs_listed) || 0, req = Number(c.docs_required) || 0, ready = Number(c.docs_ready) || 0;
    if (mark === 'NA') return null;   // 대상 아님이면 서류 표시가 없다
    const state = listed < 1 ? 'empty' : req < 1 ? 'none' : ready >= req ? 'all' : 'short';
    return { state: state, listed: listed, req: req, ready: ready };
  };
  // 제출서류 칸의 '시작 전'(사용자 12-08): 손 표시가 없고 준비된 서류가 0 — 서버 state가 진행이어도 △·바탕·마감일 줄 없이 빈칸. 임박·지남 경고는 그대로.
  pb.docsIdle = function (cd, mark, cell) {
    return cd === 'SUBMIT_DOCS' && mark === 'NONE' && !(Number(cell && cell.docs_ready) > 0);
  };
  // → { cd, kind, mark, glyph, date, plan, rate, button, tint, pre, revNo, noticeText, docs }
  // 저장한 날은 어느 칸에도 보이지 않는다(사용자 12-07·12-08) — 말풍선·aria에만. 칸의 날짜는 승인일·개최일·마감일처럼 업무 날짜이고, 그 이름은 칸 안 작은 줄에 적는다.
  // docs: 제출서류 칸에서 서류 숫자를 보일 때만(state 'short'·'all') 값이 있다. 'all'이면 손 표시가 완료일 때는 글리프를 두 번 그리지 않는다.
  // button: 담당(can_check)이 누를 수 있는 손 칸. 끝난 행은 모두 읽기 전용이고 칸 색도 없다.
  // lostCols(탈락 마무리, 12-13): 서버 lost_finish_cols. 줄이 마무리됐고 이 칸이 거기 있으면 '-'만 그리는 읽기 전용 칸(fin) — 날짜 경고·서류·예정·추가확인·색·단추를 모두 끈다.
  pb.cellModel = function (info, row, cell, today, lostCols) {
    const c = cell && typeof cell === 'object' ? cell : {};
    const r = row || {};
    const kind = info.kind;
    if (pb.isFinCell(r, info.cd, lostCols)) {
      return { docs: null, docsDoneOn: '', docsDoneDate: '', docsDoneYear: '', docsDoneLabel: '', rate: false, due: null, level: '', plan: false,
        cd: info.cd, kind: kind, mark: 'NA', glyph: 'na', recheck: false, date: '', year: '', button: false, tint: '', pre: false,
        revNo: Number(c.rev_no) || 0, noticeText: '', fin: true };
    }
    const ended = !!r.ended;
    const rate = info.cd === 'RATE_PRE' ? pb.rateState(c) : null;
    const due = pb.dueView(info, r, c);
    const raw = kind === 'NOTICE' || kind === 'DATE' ? '' : rate ? rate.mark : has(MARK_NAMES, c.mark_cd) ? c.mark_cd : 'NONE';
    // 상세 단계가 '대상 아님'이면 손 표시가 없어도 —
    const mark = due && due.type !== 'date' && due.state === 'NA' && raw !== 'DONE' ? 'NA' : raw;
    const recheck = kind === 'MANUAL' && pb.needRecheck(r, info.cd) && (mark === 'DONE' || mark === 'IN_PROGRESS');
    const ds = info.cd === 'SUBMIT_DOCS' && kind === 'MANUAL' ? pb.docState(c, mark) : null;
    const docsDoneOn = ds && ds.state === 'all' ? pb.fullDate(c.docs_done_on) : '';
    // 사용자 결정 (가): 손 표시가 완료가 아닌데 필수가 다 체크됐으면 ✓만 — 손 표시 글리프(△)·날짜·바탕은 보이지 않는다.
    const onlyCheck = !!ds && ds.state === 'all' && mark !== 'DONE';
    const level = due ? due.level : '';
    const blank = !level && pb.docsIdle(info.cd, mark, c);
    const side = !blank && !!due && (due.type === 'side' || (due.type === 'submit' && due.state !== 'DONE'));   // 진행 중인 제안서 쪽 칸
    const dateCol = kind === 'DATE' && !!due;
    // 개최일 칸의 표시: 진행(△·바탕)은 세 칸에 손 표시 '진행'이 있을 때만 — 서버 PROGRESS는 '날짜가 있고 여유 있음'일 뿐(qa 12-08 P2-1)
    const boardProg = dateCol && due.prog === true && !level && due.state !== 'DONE' && due.state !== 'NA';
    const boardPlan = boardProg && !due.date;   // 날짜가 없으면 '예정 △'
    const dateMark = !dateCol ? '' : due.state === 'DONE' ? 'DONE' : due.state === 'NA' ? 'NA' : boardProg ? 'IN_PROGRESS' : '';
    const glyph = dateCol ? pb.glyphKind(dateMark) : side ? 'prog' : onlyCheck ? 'done' : recheck ? 'prog'
      : level && due.type === 'board' ? level : pb.glyphKind(mark);
    const tint = level ? '' : side ? 'IN_PROGRESS' : dateCol ? (!ended && (dateMark === 'DONE' || dateMark === 'IN_PROGRESS') ? dateMark : '')
      : !onlyCheck && !ended && !recheck && (mark === 'DONE' || mark === 'IN_PROGRESS') ? mark : '';
    return {
      docs: !blank && ds && ds.state === 'short' ? ds : null,
      docsDoneOn: docsDoneOn,
      docsDoneDate: docsDoneOn ? pb.dateText(docsDoneOn) : '',
      docsDoneYear: docsDoneOn ? pb.yearText(docsDoneOn, today) : '',
      docsDoneLabel: docsDoneOn ? (pb.yearText(docsDoneOn, today) || '') + '\uC644\uB8CC\uC77C' : '',
      rate: !!rate,
      due: blank ? null : due, level: level,
      plan: boardPlan || (!ended && !level && mark === 'IN_PROGRESS' && pb.DATE_COLS.indexOf(info.cd) >= 0 && !(due && due.date)),   // 끝난 건에는 '예정'을 붙이지 않는다
      cd: info.cd, kind: kind, mark: mark, glyph: glyph, recheck: recheck,
      date: rate ? pb.dateText(rate.date) : '',   // 저장한 날은 칸에 없다(사용자 12-08) — 말풍선·aria에만
      year: rate ? pb.yearText(rate.date, today) : '',
      button: kind === 'MANUAL' && info.editable && r.can_check === true && !ended,
      tint: tint,
      pre: kind === 'MANUAL' && pb.preOpen(r),
      revNo: Number(c.rev_no) || 0,
      noticeText: kind === 'NOTICE' ? str(c.notice_status_name).trim() : '',
    };
  };

  // 칸 aria-label — 색·글리프가 아니라 말로 전한다.
  // 탈락 마무리(12-13): 마무리 칸은 '{기관} {칸}: 탈락으로 마침', 결과발표 칸은 끝에 ', 제안 준비 마침'을 더한다.
  pb.cellAria = function (row, info, cell, marks, today, lostCols) {
    if (pb.isFinCell(row, info.cd, lostCols)) return str(row && row.institution_name) + ' ' + info.fullLabel + ': ' + pb.FIN_NAME;
    const s = ariaBase(row, info, cell, marks, today);
    return info.cd === 'RESULT' && row && row.lost_finished === true ? s + ', 제안 준비 마침' : s;
  };
  function ariaBase(row, info, cell, marks, today) {
    const c = cell || {};
    const inst = str(row && row.institution_name);
    const head = inst + ' ' + info.fullLabel + ': ';
    if (info.kind === 'NOTICE') {
      const t = str(c.notice_status_name).trim();
      return head + (t || '공고 상태 없음') + ', 공고 판정에서 가져옴';
    }
    const v = pb.dueView(info, row, c);
    if (info.kind === 'DATE') {
      const word = !v ? '시작 전' : v.level ? LEVEL_NAMES[v.level] : v.state === 'DONE' ? '완료' : v.state === 'NA' ? '비대상' : v.prog ? '진행' : '시작 전';
      return head + word + dueAria(info, row, c);
    }
    if (info.cd === 'RATE_PRE') {
      const rs = pb.rateState(c);
      return head + RATE_NAMES[rs.mark] + (rs.mark === 'DONE' ? ', ' + (rs.date || '승인일 미입력') : rs.mark === 'IN_PROGRESS' && !(row && row.ended) ? ', 승인 예정일 미정' : '');
    }
    const m = has(MARK_NAMES, c.mark_cd) ? c.mark_cd : 'NONE';
    const name = pb.markNameAt(marks, m, info.cd);
    const d = pb.fullDate(c.marked_on);
    const word = v && v.level ? LEVEL_NAMES[v.level] : v && v.state === 'NA' && m !== 'DONE' ? pb.markNameAt(marks, 'NA', info.cd) : v && !pb.docsIdle(info.cd, m, c) && (v.type === 'side' || (v.type === 'submit' && v.state !== 'DONE')) ? pb.markName(marks, 'IN_PROGRESS') : name;
    const extra = dueAria(info, row, c);
    // 제출 칸은 제출일을 이미 말했으면 기록한 날(marked_on)을 또 읽지 않는다(qa 12-08 P3-4)
    const submit = info.cd === 'PROPOSAL_SUBMIT' && row && row.proposal_prep && row.proposal_prep.submit;
    const said = !!(submit && pb.fullDate(submit.submitted_on));
    if (info.kind === 'AUTO') return head + word + extra + (d && !said ? ', ' + d : '') + ', 시스템이 채움';
    const ds = info.cd === 'SUBMIT_DOCS' ? pb.docState(c, m) : null;
    const docsDoneAria = ds && ds.state === 'all' ? pb.fullDate(c.docs_done_on) : '';
    const dtail = !ds ? '' : ds.state === 'empty' ? ', 제출서류 목록 아직 없음' : ds.state === 'short' ? ', 필수 서류 ' + ds.req + '개 중 ' + ds.ready + '개 준비됨' : ds.state === 'all' ? ', 필수 서류 모두 준비됨' + (docsDoneAria ? ', 완료일 ' + docsDoneAria : '') : '';
    const tail = (pb.preOpen(row) ? T.ariaPre : '') + (pb.needRecheck(row, info.cd) && (m === 'DONE' || m === 'IN_PROGRESS') ? ', ' + T.recheck : '') + dtail;
    if (m === 'NONE') return head + word + extra + tail;
    const by = str(c.by_name).trim();
    const plan = !v && !(row && row.ended) && m === 'IN_PROGRESS' && pb.DATE_COLS.indexOf(info.cd) >= 0 ? ', 예정일 미정' : '';
    return head + word + extra + plan + (d ? ', ' + d + (by ? ' ' + by + ' 체크' : '') : '') + tail;
  }

  // ── 정보 줄(칸을 고르면 아래에 글자로 보인다) ─────────────────────────
  // info가 null이면 이름 칸. → { parts:[{l, v, mono}], tail }
  pb.infoParts = function (row, info, cell, marks) {
    const r = row || {};
    const c = cell || {};
    const parts = [];
    if (!info) {
      parts.push({ l: '', v: str(r.institution_name) });
      if (r.state_name) parts.push({ l: '상태', v: str(r.state_name) });
      if (r.bid_expected_date) parts.push({ l: '입찰 예정일(추정)', v: pb.fullDate(r.bid_expected_date) || str(r.bid_expected_date), mono: true });
      const banks = (Array.isArray(r.current_banks) ? r.current_banks : []).map(function (b) { return str(b && b.bank_name).trim(); }).filter(Boolean);
      if (banks.length) parts.push({ l: '현재 금고', v: banks.join(', ') });
      return { parts: parts, tail: r.can_view === false ? T.infoNoView : '' };
    }
    parts.push({ l: '칸', v: info.fullLabel });
    if (info.kind === 'NOTICE') {
      parts.push({ l: '공고 상태', v: str(c.notice_status_name).trim() || '없음' });
      return { parts: parts, tail: '— ' + T.infoNotice };
    }
    if (info.kind === 'DATE') {
      Array.prototype.push.apply(parts, pb.dueParts(info, r, c));
      return { parts: parts, tail: '— 기관 상세에 적은 이사회 개최일입니다.' };
    }
    if (info.cd === 'RATE_PRE') {
      const rs = pb.rateState(c);
      parts.push({ l: '표시', v: RATE_NAMES[rs.mark] });
      if (rs.mark === 'DONE') parts.push({ l: '승인일', v: rs.date || '미입력', mono: !!rs.date });
      if (rs.mark === 'IN_PROGRESS' && !r.ended) parts.push({ l: '승인 예정일', v: '미정' });
      return { parts: parts, tail: '— ' + T.infoRate };
    }
    const m = has(MARK_NAMES, c.mark_cd) ? c.mark_cd : 'NONE';
    parts.push({ l: '표시', v: pb.markNameAt(marks, m, info.cd) });
    if (pb.needRecheck(r, info.cd) && (m === 'DONE' || m === 'IN_PROGRESS')) parts.push({ l: '안내', v: T.recheck });
    Array.prototype.push.apply(parts, pb.dueParts(info, r, c));
    if (info.cd === 'SUBMIT_DOCS') {
      const ds = pb.docState(c, m);
      const doneOn = ds && ds.state === 'all' ? pb.fullDate(c.docs_done_on) : '';
      if (doneOn) parts.push({ l: '\uC644\uB8CC\uC77C', v: doneOn, mono: true });
    }
    if (info.kind === 'AUTO') {
      const d = pb.fullDate(c.marked_on);
      if (m !== 'NONE' && d) parts.push({ l: '기록한 날', v: d, mono: true });
      return { parts: parts, tail: '— ' + (info.cd === 'PROPOSAL' ? T.infoAutoProposal : T.infoAuto) };
    }
    const why = r.can_check === true || r.ended ? '' : (pb.preOpen(r) ? T.infoPre : T.infoNotMine);
    if (m === 'NONE') return { parts: parts, tail: '— ' + T.infoNoCheck + (why ? ' ' + why : '') };
    const d2 = pb.fullDate(c.marked_on);
    if (d2) parts.push({ l: '체크한 날', v: d2, mono: true });
    if (str(c.by_name).trim()) parts.push({ l: '체크한 사람', v: str(c.by_name).trim() });
    return { parts: parts, tail: why };
  };
  // 칸 말풍선(title) 한 줄 — infoParts 결과를 ' · '로 잇는다(아래 정보 줄을 없앤 대신, 사용자 12-04). 글자만 만든다(이스케이프는 쓰는 쪽에서).
  pb.infoText = function (row, info, cell, marks, lostCols) {
    if (info && pb.isFinCell(row, info.cd, lostCols)) return info.fullLabel + ' · ' + pb.FIN_NAME;   // 탈락 마무리(12-13)
    const p = pb.infoParts(row, info, cell, marks);
    const s = p.parts.map(function (x) { return (x.l ? x.l + ' ' : '') + x.v; }).join(' · ');
    const tail = str(p.tail).replace(/^— /, '');
    const out = s + (tail ? (s ? ' · ' : '') + tail : '');
    return info && info.cd === 'RESULT' && row && row.lost_finished === true ? out + ' · 제안 준비 마침' : out;
  };

  // ── 거르기 ───────────────────────────────────────────────────────
  // 조회 범위 이름·요청 주소·안내 줄. 범위를 모르면(첫 응답 전) 화면에는 내 작업으로 보이되 요청에는 scope를 싣지 않는다.
  pb.scopeLabel = function (scope) {
    return scope === 'team' ? T.scopeTeam : scope === 'dept' ? T.scopeDept : T.scopeMine;
  };
  // 서버 계약: 첫 요청은 scope 없이(역할 기본값), 칩을 바꾸면 scope=team 등을 붙여 다시 불러온다.
  pb.boardUrl = function (scope, ended) {
    const q = [];
    if (pb.scopeValid(scope)) q.push('scope=' + scope);
    if (ended) q.push('include_ended=true');
    return '/prep-board' + (q.length ? '?' + q.join('&') : '');
  };
  pb.liveText = function (scope, n) { return pb.scopeLabel(scope) + ', 기관 ' + Number(n) + '곳'; };
  // f: { q }. 범위는 서버가 거르므로 여기서는 이름만 거른다 — is_mine으로 다시 거르지 않는다. 서버 순서(입찰 예정일 빠른 순)를 그대로 둔다.
  pb.filterRows = function (rows, f) {
    const q = str(f && f.q).trim().toLowerCase();
    return (Array.isArray(rows) ? rows : []).filter(function (r) {
      if (!r) return false;
      return !q || str(r.institution_name).toLowerCase().indexOf(q) >= 0;
    });
  };
  // 개수 줄: { shown, total, filtered }
  pb.countModel = function (shown, total) { return { shown: shown, total: total, filtered: shown !== total }; };
  pb.countHtml = function (m) {
    return '기관 <b>' + Number(m.shown) + '</b>곳' + (m.filtered ? ' 중 <b>' + Number(m.total) + '</b>곳' : '');
  };
  // 빈 표 안내 → null(표를 그린다) | { kind, text, actions:[{act,label}] }. f: { q, scope, teamResolved }
  // act: map(입찰 현황판 열기 — act 이름은 옛 것) · scope-mine · scope-dept · scope-team(범위 바꿔 다시 불러옴)
  pb.emptyModel = function (total, shown, f) {
    const scope = f && pb.scopeValid(f.scope) ? f.scope : 'mine';
    if (total === 0) {
      if (scope === 'team') return { kind: 'none', text: f && f.teamResolved === false ? T.emptyTeamSolo : T.emptyTeam, actions: [{ act: 'scope-dept', label: T.seeDept }] };
      if (scope === 'dept') return { kind: 'none', text: T.emptyDept, actions: [{ act: 'map', label: T.openMap }] };
      return { kind: 'none', text: T.emptyMine, actions: [{ act: 'map', label: T.openMap }, { act: 'scope-team', label: T.seeTeam }] };
    }
    if (shown > 0) return null;
    const q = str(f && f.q).trim();
    if (!q) return null;
    return { kind: 'query', text: '조건에 맞는 기관이 없습니다.', actions: [] };   // 빈 표 A안(12-14): 표 머리 아래 문구 한 줄만 — 해제 단추 없음(사용자 12-15)
  };

  // ── 오류·성공 문구 ─────────────────────────────────────────────────
  // status·code는 서버가 준 값. 서버 message 원문은 어느 칸인지 말하지 않으므로 코드로 문구를 고른다.
  // c: { inst, col } → 문구(문자열)
  pb.saveError = function (status, code, c) {
    const inst = str(c && c.inst), col = str(c && c.col), msg = str(c && c.msg).trim();
    // 서버가 정한 업무 코드: 서버 문구(c.msg)가 있으면 그것, 없으면 기본 문구. 화면에는 esc()/textContent로 들어간다
    if (status === 409 && code === 'LEAD_LOCKED') return '제안 준비가 완료되어 작성 내용을 수정할 수 없습니다.';   // 고정 문구(12-11)
    if (status === 409 && code === 'REOPEN_BLOCKED') return msg || '같은 목표 건에 진행 중인 새 제안 건이 있어 결과를 되돌릴 수 없습니다. 그 건을 먼저 정리하세요.';
    if (status === 409 && code === 'PREP_ALREADY_ACTIVE') return msg || inst + '은(는) 이미 제안 확정되어 사전준비가 진행 중입니다. [새로 고침]으로 최신 상태를 확인하세요.';
    if (status === 422 && code === 'PII_BLOCKED') return msg || '개인정보로 보이는 값이 있어 저장하지 않았습니다. 그 값을 지우고 다시 하세요.';
    if ((status === 400 || status === 422) && (code === 'BAD_TARGET_NO' || code === 'ITEM_INVALID')) return msg || '목표 번호가 올바르지 않습니다. 목표 번호를 확인하고 다시 하세요.';
    if (status === 409) {
      if (code === 'LOST_FINISHED') return inst + '은(는) 탈락으로 제안 준비를 마쳐 ' + col + '을(를) 적을 수 없습니다. [새로 고침]으로 최신 상태를 확인하세요.';   // 12-13 — 고정 문구(규격 5절)
      if (code === 'STALE_CHECK') return inst + ' › ' + col + ': 다른 사람이 먼저 바꿨습니다. [새로 고침]으로 지금 값을 본 뒤 다시 고르세요.';
      if (code === 'STATE_CHANGED') return inst + '의 진행 상태가 바뀌어 지금은 체크할 수 없습니다. [새로 고침]으로 확인하세요.';
      if (code === 'NOT_MANUAL') return col + prep.josa(col, '은', '는') + ' 시스템이 채우는 칸이라 직접 바꿀 수 없습니다.';
      // 위원회 승인안이 있으면 서버가 비대상·시작 전 전환을 막는다(qa 12-05 P2-2) — 새로 고쳐도 계속 막히므로 풀 방법을 말한다
      if (code === 'SHEETS_EXIST') return '비대상으로 바꾸지 못했습니다. 이 위원회에 승인안 항목이 있습니다. 기관 상세에서 항목을 지운 뒤 다시 고르세요.';
      return T.err400;
    }
    if (status === 403) return inst + '의 담당 영업만 체크할 수 있습니다. 담당이 바뀌었다면 [새로 고침]을 누르세요.';
    if (status === 401) return prep.T.login;
    if (status === 404) return T.err404;
    if (!status || status >= 500) return T.errNet;
    return T.err400;
  };
  pb.saveOk = function (colLabel, markName) {
    return colLabel + prep.josa(colLabel, '을', '를') + ' ' + markName + pb.ro(markName) + ' 저장했습니다.';
  };

  // ── 표 키보드(roving tabindex) ─────────────────────────────────────
  // pos {r, c}: r = 보이는 행 번호, c = 0(이름 칸)·1…N(칸). 못 다루는 키는 null.
  pb.nextPos = function (pos, key, ctrl, nRows, nCols) {
    let r = pos.r, c = pos.c;
    switch (key) {
      case 'ArrowLeft': c = Math.max(0, c - 1); break;
      case 'ArrowRight': c = Math.min(nCols, c + 1); break;
      case 'ArrowUp': r = Math.max(0, r - 1); break;
      case 'ArrowDown': r = Math.min(Math.max(nRows - 1, 0), r + 1); break;
      case 'Home': if (ctrl) r = 0; c = 0; break;
      case 'End': if (ctrl) r = Math.max(nRows - 1, 0); c = nCols; break;
      default: return null;
    }
    return { r: r, c: c };
  };
  // 메뉴의 숫자 키 1~4 → 값
  pb.markByKey = function (key, order) {
    const i = Number(key) - 1;
    const list = order && order.length ? order : pb.MARK_ORDER;
    return /^[1-9]$/.test(str(key)) && i < list.length ? list[i] : '';
  };

  // ── 마크업 ───────────────────────────────────────────────────────
  // hasFin: 표에 탈락으로 마친 줄이 하나라도 있을 때만 '탈락으로 마침' 항목(비대상 바로 뒤, 12-13)
  // it: 전산 짧은 표 — 빗금(개설 전)·탈락 마침·이사회 설명(.pb-lnote)은 이 표에 없으니 뺀다
  pb.legendHtml = function (hasPre, soonDays, hasFin, it) {
    const n = soonDays == null ? 3 : Number(soonDays) || 0;
    return '<span class="pb-lh">표시</span><span><i class="sw s-d"></i>' + pb.glyphSvg('done') + '완료</span>' +
      '<span><i class="sw s-p"></i>' + pb.glyphSvg('prog') + '진행 — 날짜가 있으면 \'12-15 ' + pb.glyphSvg('prog') + '<span class="sr-only">세모</span>\', 없으면 \'예정 ' + pb.glyphSvg('prog') + '<span class="sr-only">세모</span>\'</span>' +
      '<span><i class="sw s-s"></i>' + pb.glyphSvg('soon') + '임박 — ' + (n ? '날짜 ' + n + '일 안' : '날짜가 오늘') + '</span>' +
      '<span><i class="sw s-l"></i>' + pb.glyphSvg('late') + '지남 — 날짜가 지났는데 완료 전</span>' +
      '<span><i class="sw"></i>시작 전</span><span>' + pb.glyphSvg('na') + '비대상</span>' +
      (it ? '' : '<span>' + pb.glyphSvg('na') + esc(pb.RESULT_NA_NAME) + ' — 결과발표 칸</span>') +
      (hasFin && !it ? '<span><i class="sw s-f"></i>' + pb.glyphSvg('na') + esc(pb.FIN_NAME) + '</span>' : '') +
      (hasPre && !it ? '<span><i class="sw-pre"></i>' + esc(T.legendPre) + '</span>' : '') +
      (it ? '' : '<span class="pb-lnote">날짜의 뜻은 칸의 작은 말(개최일·승인일·마감일·일시·날짜)로 적고, 이사회는 \'개최일\' 열에 적습니다. 제안서 제출의 마감일은 기관 공식 마감일입니다</span>');
  };

  // 열 머리 글자: esc 먼저, 그다음 '위원회' 앞(가격결정|위원회, 출연금심의|위원회)과 괄호 앞에 줄 바꿈 허용점(<wbr>) — 68px 칸에서 긴 이름이 글자 중간에서 끊기지 않게(사용자 11-27 새 이름)
  function headLabel(s) { return esc(s).replace(/(.)위원회/g, '$1<wbr>위원회').replace(/\(/g, '<wbr>('); }
  pb.headLabel = headLabel;

  pb.headHtml = function (columns, groups) {
    const h = pb.headModel(columns, groups);
    let r1 = '<th class="pb-corner" rowspan="2" scope="col">기관</th>';
    h.top.forEach(function (t) {
      if (t.type === 'group') r1 += '<th class="pb-grp gs" colspan="' + t.span + '" scope="colgroup">' + esc(t.label) + '</th>';
      else r1 += '<th rowspan="2" scope="col">' + headLabel(t.label) + '</th>';
    });
    const r2 = h.sub.map(function (s) {
      return '<th scope="col"' + (s.gs ? ' class="gs"' : '') + '>' + headLabel(s.label) + '</th>';
    }).join('');
    return '<thead><tr>' + r1 + '</tr><tr>' + r2 + '</tr></thead>';
  };

  // 날짜가 있는 칸의 줄 목록 → null이면 기존 모양 그대로
  function dueLines(m, first, today) {
    const v = m.due;
    if (!v || v.type === 'board') return null;
    const flag = function (num) { return '<span class="pb-r1 pb-flag">' + (num ? '' : pb.glyphSvg(m.level)) + LEVEL_NAMES[m.level] + num + '</span>'; };
    const dt = function (s) { return '<span class="pb-dt">' + esc(s) + '</span>'; };
    const small = function (s) { return '<span class="pb-lb">' + esc(s) + '</span>'; };
    const md = pb.dateText(v.date), yy = pb.yearText(v.date, today);
    const named = function (s) { return small(yy ? yy + ' ' + s : s); };   // 올해가 아니면 'YY년 이름'
    const row1 = function (s) { return '<span class="pb-r1">' + s + '</span>'; };
    if (v.type === 'side') {
      // 서류 n/m이 있으면 '임박 n/m'(폭 때문에 글리프 대신 글자), 진행이면 이름 줄에 '마감일 n/m'
      const n = m.docs ? '<span class="pb-n">' + esc(m.docs.ready + '/' + m.docs.req) + '</span>' : '';
      if (v.known && v.date) {
        if (m.level) return [flag(n), named('마감일'), dt(md)];
        return [n ? row1(named('마감일') + n) : named('마감일'), row1(dt(md) + pb.glyphSvg(m.glyph))];
      }
      const lines = [m.level ? flag(n) : first];
      if (v.known) lines.push(small('마감일'), small(v.tbd ? '미정' : '미입력'));
      return lines;
    }
    if (v.type === 'submit') {
      if (v.state === 'DONE') {
        const sent = v.sent ? row1(small('(' + pb.dateText(v.sent) + ' 제출)') + first) : first;   // 제출한 해는 말풍선·낭독의 전체 날짜가 말한다
        return v.date ? [named('마감일'), dt(md), sent] : [sent];
      }
      if (!v.date) return null;
      return m.level ? [flag(''), named('마감일'), dt(md)] : [named('마감일'), row1(dt(md) + first)];
    }
    if (!v.date || v.state === 'NA') return null;
    // 개최일 열 칸은 열 이름이 있어 이름 줄이 없다 — 올해가 아니면 'YY년'만
    const name = v.type === 'event' ? named(v.name) : yy ? small(yy) : '';
    const time = v.time ? small(v.time) : '';
    if (m.level) return [flag(''), name, dt(md), time].filter(Boolean);
    if (!first && v.type !== 'date') return null;   // 시작 전은 빈칸
    return [name, first ? row1(dt(md) + first) : dt(md), time].filter(Boolean);
  }

  // o: { info, row, cell, marks, today, r, c, saving, failed }
  pb.cellHtml = function (o) {
    const m = pb.cellModel(o.info, o.row, o.cell, o.today, o.lostCols);
    const cls = (m.kind === 'NOTICE' ? 'is-notice' : m.kind === 'AUTO' ? 'is-auto' : m.kind === 'DATE' ? 'is-date' : '') + (o.info.gs ? ' gs' : '') + (m.pre ? ' is-pre' : '') + (m.fin ? ' is-fin' : '') + (o.saving ? ' is-saving' : '') + (o.failed ? ' is-failed' : '');
    const at = ' data-r="' + o.r + '" data-c="' + o.c + '" data-col="' + esc(m.cd) + '"' + (m.tint ? ' data-mk="' + m.tint + '"' : '') + (m.level ? ' data-due="' + m.level + '"' : '') +
      (cls.trim() ? ' class="' + cls.trim() + '"' : '');
    const label = esc(pb.cellAria(o.row, o.info, o.cell, o.marks, o.today, o.lostCols));
    const tip = ' title="' + esc(pb.infoText(o.row, o.info, o.cell, o.marks, o.lostCols)) + '"';   // 마우스를 올리면 뜨는 한 줄(체크한 사람 이름 포함 — 규칙 21행)
    if (m.kind === 'NOTICE') {
      return '<td role="gridcell" aria-readonly="true" tabindex="-1" aria-label="' + label + '"' + tip + at + '>' +
        (m.noticeText ? '<span class="wf-badge pp-neutral pb-notice">' + esc(m.noticeText) + '</span>' : '') + '</td>';
    }
    const txt = pb.markText(o.marks, m.mark);   // 선정·탈락은 글리프 대신 글자
    let first = txt ? '<span class="pb-tx pb-' + (m.mark === 'WON' ? 'won' : 'lost') + '">' + esc(txt) + '</span>' : pb.glyphSvg(m.glyph);
    if (m.docs) {   // 제출서류 칸 미달: 손 표시 글리프 + n/m. 다 체크됐으면 cellModel이 ✓ 하나만 두었다(완료 표시면 ✓+바탕).
      first = '<span class="pb-r1">' + first + '<span class="pb-n">' + esc(m.docs.ready + '/' + m.docs.req) + '</span></span>';
    }
    if (m.plan) first = '<span class="pb-plan">예정' + first + '</span>';
    if (m.rate && m.date) first = '<span class="pb-r1"><span class="pb-dt">' + esc(m.date) + '</span>' + first + '</span>';   // 'MM-DD ✓' 한 줄
    let lines = dueLines(m, first, o.today);
    if (m.docsDoneOn) {
      const doneLine = '<span class="pb-lb">' + esc(m.docsDoneLabel) + '</span><span class="pb-r1"><span class="pb-dt">' + esc(m.docsDoneDate) + '</span>' + pb.glyphSvg('done') + '</span>';
      lines = lines ? [doneLine].concat(lines) : [doneLine];
    }
    // 확정 취소 대기만 목록에 적는다(사용자 12-08). '팀장 확인 대기'는 말풍선·aria에만.
    if (!lines && m.rate && m.date) lines = ['<span class="pb-lb">' + esc(m.year ? m.year + ' 승인일' : '승인일') + '</span>', first];
    if (m.cd === 'PROPOSAL_SUBMIT' && o.cell && o.cell.submit_status === 'REOPEN_PENDING' && !(o.row && o.row.ended)) lines = (lines || [first]).concat('<span class="pb-wait">취소 대기</span>');
    const inner = lines ? lines.join('') : first + (m.recheck ? '<span class="pb-rc">' + esc(T.recheckShort) + '</span>' : '');
    const three = lines && lines.length > 3 ? ' three four' : lines && lines.length > 2 ? ' three' : '';
    const ttl = tip;
    if (m.button) {
      return '<td role="gridcell"' + (o.saving ? ' aria-busy="true"' : '') + at + '><button type="button" class="pb-mk' + three + '" tabindex="-1" aria-haspopup="menu" aria-expanded="false"' +
        (o.saving ? ' aria-disabled="true"' : '') + ttl + ' aria-label="' + label + '">' + inner + '</button></td>';
    }
    return '<td role="gridcell" aria-readonly="true" tabindex="-1" aria-label="' + label + '"' + ttl + at + '><span class="pb-in' + three + '">' + inner + '</span></td>';
  };

  pb.rowHtml = function (o) {
    // o: { row, infos, marks, today, r, pending, failed }
    const row = o.row;
    const chip = row.ended ? '<span class="wf-badge pp-neutral pb-chip">' + esc(str(row.state_name).trim() || T.chipEnded) + '</span>'
      : pb.preOpen(row) ? '<span class="wf-badge pp-neutral pb-chip">' + T.chipPre + '</span>' : '';   // 기관 칸에는 '내 담당'·담당자 이름을 적지 않는다(사용자 12-11)
    const nm = row.can_view === false ? '<span class="pb-nm-t">' + esc(row.institution_name) + '</span>'
      : '<button type="button" class="pb-nm" data-pb="open" tabindex="-1">' + esc(row.institution_name) + '</button>';
    const rowTip = esc(pb.infoText(row, null, null, o.marks));   // 상태·입찰 예정일(추정)·현재 금고·볼 수 없는 이유
    let h = '<tr data-bid="' + esc(row.bid_case_id) + '"' + (row.ended ? ' class="is-ended"' : '') + '>' +
      '<th scope="row" role="rowheader" tabindex="-1" title="' + rowTip + '" data-r="' + o.r + '" data-c="0">' + nm + chip + '</th>';
    o.infos.forEach(function (info, i) {
      const key = str(row.bid_case_id) + '|' + info.cd;
      h += pb.cellHtml({ info: info, row: row, cell: row.cells && row.cells[info.cd], marks: o.marks, today: o.today, r: o.r, c: i + 1, lostCols: o.lostCols,
        saving: !!(o.pending && o.pending[key]), failed: !!(o.failed && o.failed[key]) });
    });
    return h + '</tr>';
  };

  // 영업 표의 기본 열(서버 PrepBoardColumns.SHOWN과 같은 순서·이름). 첫 진입은 서버 열 정의가 오기 전이라 이 열로 스켈레톤 머리·열 너비를 그려, 응답이 와도 열 수·폭이 바뀌지 않게 한다(12-16 '기관 열만 보이는 순간' 수정).
  // 서버 열이 바뀌면 응답 표가 그 값으로 바뀐다(스켈레톤만 잠깐 어긋날 수 있는 쪽이 기관 열만 보이는 것보다 낫다). 시험이 서버 열 수와 맞는지 대조한다.
  pb.DEFAULT_GROUPS = { BOARD: '이사회', SUBMIT_APPR: '제안서제출품의', CONTRACT_APPR: '협약체결품의', AFTER_CARE: '사후 관리' };
  pb.DEFAULT_COLUMNS = [
    ['NOTICE_CHECK', '입찰공고확인', null, 'NOTICE'], ['INST_ANALYSIS', '기관 정보 분석', null, 'AUTO'], ['PROFIT', '수익성분석', null, 'AUTO'],
    ['FIN_COMMITTEE', '금리승인', null, 'MANUAL'], ['BIZ_COMMITTEE', '출연금심의위원회', null, 'MANUAL'],
    ['BOARD_SECRETARIAT', '이사회 사무국', 'BOARD', 'MANUAL'], ['BOARD_AUDIT', '일상감사', 'BOARD', 'MANUAL'], ['BOARD_MONITOR', '일상감시', 'BOARD', 'MANUAL'], ['BOARD_COMPLIANCE', '준법추진부', 'BOARD', 'MANUAL'],
    ['PROPOSAL', '제안서', null, 'AUTO'], ['SUBMIT_DOCS', '제출서류', null, 'MANUAL'],
    ['SUBMIT_MONITOR', '감시', 'SUBMIT_APPR', 'MANUAL'], ['SUBMIT_PROPERTY', '재산상이익', 'SUBMIT_APPR', 'MANUAL'],
    ['PROPOSAL_SUBMIT', '제안서 제출', null, 'AUTO'], ['PT', 'PT', null, 'MANUAL'], ['RESULT', '결과발표', null, 'MANUAL'], ['PRIORITY_NEGO', '우선협상', null, 'MANUAL'], ['AGREE_LEGAL', '협약서', null, 'MANUAL'],
    ['CONTRACT_AUDIT', '일상감사', 'CONTRACT_APPR', 'MANUAL'], ['CONTRACT_MONITOR', '일상감시', 'CONTRACT_APPR', 'MANUAL'], ['CONTRACT_STRATEGY', '전략기획부', 'CONTRACT_APPR', 'MANUAL'],
    ['CONTRACT_PROPERTY', '준법추진부', 'CONTRACT_APPR', 'MANUAL'], ['CONTRACT_LEGAL', '법률지원부', 'CONTRACT_APPR', 'MANUAL'], ['CONTRACT_BRANCH', '영업점 안내', 'CONTRACT_APPR', 'MANUAL'],
    ['ATM', 'ATM', 'AFTER_CARE', 'MANUAL'], ['KB_CARD', 'KB카드', 'AFTER_CARE', 'MANUAL'], ['IT_BUILD', '전산구축', 'AFTER_CARE', 'MANUAL'], ['VIP', 'VIP 지정', 'AFTER_CARE', 'MANUAL'], ['RATE_APPROVAL', '적용 금리 확인', 'AFTER_CARE', 'MANUAL'],
    ['CEREMONY', '협약식', null, 'MANUAL'],
  ].map(function (a) { return { col_cd: a[0], label: a[1], group: a[2], kind: a[3], editable: a[3] === 'MANUAL' }; });

  // 로딩 스켈레톤(규격 6절 ③): 고정 이름 칸에 막대 하나, 상태 칸은 흰 칸과 격자선만(칸마다 네모를 그리면 바둑판이 된다). 열을 아직 모르면(첫 로드) 기본 영업 열(위)로 전체 머리·열 너비를 그린다.
  pb.skeletonHtml = function (m, n) {
    if (pb.isIt(m)) return pb.itSkeletonHtml(m, n);
    const known = !!(m && Array.isArray(m.columns) && m.columns.length);
    const columns = known ? m.columns : pb.viewColumns(pb.DEFAULT_COLUMNS), groups = known ? m.groups : pb.DEFAULT_GROUPS;
    const infos = pb.colInfos(columns, groups);
    const cols = [{ th: true, kind: 'line', w: 0.6 }].concat(infos.map(function () { return { kind: 'none' }; }));
    return '<table class="pb-t"><colgroup><col class="c-name">' + infos.map(function (i) { return '<col class="' + (i.kind === 'NOTICE' ? 'c-notice' : has(SIDE_KEYS, i.cd) ? 'c-dl' : 'c-mk') + '">'; }).join('') + '</colgroup>' +
      pb.headHtml(columns, groups) + skel.rowsHtml(cols, n || 5) + '</table>';
  };
  // m: { columns, groups, marks, rows(거른 뒤), today, pending, failed }
  pb.tableHtml = function (m) {
    if (pb.isIt(m)) return pb.itTableHtml(m);
    const infos = pb.colInfos(m.columns, m.groups);
    const rows = m.rows || [];
    return '<table class="pb-t" role="grid" aria-labelledby="pb-title" aria-rowcount="' + (rows.length + 2) + '" aria-colcount="' + (infos.length + 1) + '">' +
      '<colgroup><col class="c-name">' + infos.map(function (i) { return '<col class="' + (i.kind === 'NOTICE' ? 'c-notice' : has(SIDE_KEYS, i.cd) ? 'c-dl' : 'c-mk') + '">'; }).join('') + '</colgroup>' +
      pb.headHtml(m.columns, m.groups) + '<tbody>' +
      (rows.length || !m.emptyText ? rows.map(function (row, r) { return pb.rowHtml({ row: row, infos: infos, marks: m.marks, today: m.today, r: r, pending: m.pending, failed: m.failed, lostCols: m.lostCols }); }).join('')
        : tblEmpty.rowHtml(infos.length + 1, { text: m.emptyText, actionHtml: m.emptyActionHtml || '' })) +   // 검색 0건: 표 머리는 두고 한 줄 상태 문구(빈 표 A안)
      '</tbody></table>';
  };

  // ── 전산 짧은 표(응답 view:'IT', 12-15 NEXT 200) ─────────────────────────
  // 규격 handoff/agents/design-reviewer/2026-12-15_0759_aef7a9b6.md 4~6절 · 서버 handoff/agents/backend-dev/2026-12-15_0801_a44c181e.md 6절·0819_a1b6524e.md.
  // 열: 기관 · 공고명 · 제안서 작성기한 · 공고 마감 · 추진 단계 · [제안서 작성 묶음 = 서버 stages 4칸(번호 1~4 + 이름)]. 손 체크·칸 메뉴 없음(읽기 전용).
  // 12-15 계약 변경: 머리 proposal_cols → stages[{stage_cd,no,label}], 줄 cells → stages{PREP_PLAN|PREP_WRITE|PREP_APPR|PT:{state_cd}}. 날짜(marked_on)는 없다.
  pb.isIt = function (d) { return !!d && d.view === 'IT'; };
  // 서버 stages[{stage_cd,no,label}] → colInfos가 읽는 columns(+번호 no). 묶음 이름표는 없다(머리의 '제안서 작성' 한 칸).
  pb.itColumns = function (stages) {
    const columns = (Array.isArray(stages) ? stages : []).filter(function (s) { return s && s.stage_cd; }).map(function (s, i) {
      const n = Number(s.no);
      return { col_cd: str(s.stage_cd), label: str(s.label), no: n > 0 ? n : i + 1, group: null, kind: 'MANUAL', editable: false };
    });
    return { columns: columns, groups: {} };
  };
  // colInfos에 단계 번호(no)를 덧붙인다 — 머리 번호·낭독에 쓴다.
  pb.itInfos = function (columns) {
    const cols = Array.isArray(columns) ? columns : [];
    return pb.colInfos(cols, {}).map(function (info, i) { return Object.assign(info, { no: cols[i] && cols[i].no > 0 ? cols[i].no : i + 1 }); });
  };
  // 범위 이름표(누를 수 없다): 내 배정 건 / 팀원 배정 건 포함. 팀 범위를 못 정했으면(team_resolved=false) 내 배정 건.
  pb.itRangeText = function (scope, teamResolved) {
    return (scope === 'team' || scope === 'dept') && teamResolved !== false ? T.itRangeTeam : T.itRangeMine;
  };
  // 빈 표 문구 → '' (표를 그린다) | 문구. 팀장(범위 team·dept)과 팀원(mine)의 문장이 다르다.
  pb.itEmptyText = function (total, shown, f) {
    const scope = f && f.scope;
    if (total === 0) return scope === 'team' || scope === 'dept' ? T.itEmptyTeam : T.itEmptyMine;
    return shown === 0 && str(f && f.q).trim() ? '조건에 맞는 기관이 없습니다.' : '';
  };
  // 전산팀장 줄의 담당 이름(it_assignee_names — 배열이나 글자, null이면 ''). 사번은 서버가 주지 않는다.
  pb.itNames = function (v) {
    const list = Array.isArray(v) ? v : typeof v === 'string' ? [v] : [];
    return list.map(function (x) { return str(x).trim(); }).filter(Boolean).join(', ');
  };
  // 날짜 칸 재료: { date, tbd, level(''|soon|late), year }. 끝난 줄은 임박·지남을 칠하지 않는다(levelOf).
  pb.itDueView = function (date, tbd, state, ended, today) {
    const d = pb.fullDate(date);
    return { date: d, tbd: tbd === true, level: d ? levelOf(str(state), !!ended) : '', year: d ? pb.yearText(d, today) : '' };
  };
  // 열 머리 2단: 고정 4열은 rowspan 2, '제안서 작성' 묶음 아래에 번호(.no)+이름 4칸. 칸을 아직 모르면(첫 로드 전) 묶음 없이 고정 열만.
  pb.itHeadHtml = function (columns) {
    const infos = pb.itInfos(columns);
    const grp = infos.length ? '<th class="pb-grp gs" colspan="' + infos.length + '" scope="colgroup">' + esc(T.itGroup) + '</th>' : '';
    const r2 = infos.map(function (i, k) { return '<th scope="col"' + (k === 0 ? ' class="gs"' : '') + '><span class="no">' + i.no + '</span>' + headLabel(i.label) + '</th>'; }).join('');
    return '<thead><tr><th class="pb-corner" rowspan="2" scope="col">기관</th><th rowspan="2" scope="col">공고명</th>' +
      '<th rowspan="2" scope="col">제안서<br>작성기한</th><th rowspan="2" scope="col">공고 마감</th><th rowspan="2" scope="col">추진 단계</th>' + grp +
      '</tr><tr>' + r2 + '</tr></thead>';
  };
  function itAt(r, c, cd) { return ' data-r="' + r + '" data-c="' + c + '" data-col="' + esc(cd) + '"'; }
  function itDueCell(label, v, inst, r, c, cd) {
    let inner, aria;
    if (v.date) {
      inner = (v.level ? '<span class="pb-r1 pb-flag">' + pb.glyphSvg(v.level) + LEVEL_NAMES[v.level] + '</span>' : '') +
        (v.year ? '<span class="pb-lb">' + esc(v.year) + '</span>' : '') + '<span class="pb-dt">' + esc(pb.dateText(v.date)) + '</span>';
      aria = v.date + (v.level ? ', ' + LEVEL_NAMES[v.level] : '');
    } else {
      const w = v.tbd ? '미정' : '—';   // 값 없음은 '—'(00_공통 규칙), 미정은 그대로
      inner = '<span class="pb-lb">' + w + '</span>';
      aria = v.tbd ? '미정' : '없음';
    }
    const three = (v.level ? 1 : 0) + (v.year ? 1 : 0) + (v.date ? 1 : 0) > 2 ? ' three' : '';
    return '<td role="gridcell" aria-readonly="true" tabindex="-1" aria-label="' + esc(inst + ' ' + label + ': ' + aria) + '"' + itAt(r, c, cd) + (v.level ? ' data-due="' + v.level + '"' : '') +
      '><span class="pb-in' + three + '">' + inner + '</span></td>';
  }
  // 단계 상태 칸: 영업 표 상태 칸과 같은 모양(.pb-in·글리프·바탕), 눌러도 아무 일 없다. 날짜는 없다.
  // 값: DONE 완료 · IN_PROGRESS 진행 · NONE 시작 전(빈 바탕) · NA 비대상(— 글리프, 4단계 PT만). 서버가 값을 안 준 칸(stages 없음)은 글자 '—'(NA의 글리프와 다르다).
  pb.itCellHtml = function (o) {
    const row = o.row || {}, info = o.info;
    const label = (info.no ? info.no + ' ' : '') + info.label;
    const st = row.stages && typeof row.stages === 'object' ? row.stages[info.cd] : null;
    const cd = st && typeof st === 'object' ? str(st.state_cd) : '';
    if (!cd) {
      return '<td role="gridcell" aria-readonly="true" tabindex="-1" aria-label="' + esc(str(row.institution_name) + ' ' + label + ': 없음') + '" title="' + esc(label + ' · 없음') + '"' +
        itAt(o.r, o.c, info.cd) + '><span class="pb-in"><span class="pb-lb">—</span></span></td>';
    }
    const mark = pb.MARK_ORDER.indexOf(cd) >= 0 ? cd : 'NONE';
    const text = pb.markName(null, mark);
    const tint = !row.ended && (mark === 'DONE' || mark === 'IN_PROGRESS') ? ' data-mk="' + mark + '"' : '';
    return '<td role="gridcell" aria-readonly="true" tabindex="-1" aria-label="' + esc(str(row.institution_name) + ' ' + label + ': ' + text) + '" title="' + esc(label + ' · ' + text) + '"' +
      itAt(o.r, o.c, info.cd) + tint + '><span class="pb-in">' + pb.glyphSvg(pb.glyphKind(mark)) + '</span></td>';
  };
  // o: { row, infos, today, r }
  pb.itRowHtml = function (o) {
    const row = o.row || {};
    const inst = str(row.institution_name);
    const chip = row.ended ? '<span class="wf-badge pp-neutral pb-chip">' + esc(str(row.state_name).trim() || T.chipEnded) + '</span>' : '';
    const nm = row.can_view === false ? '<span class="pb-nm-t">' + esc(inst) + '</span>'
      : '<button type="button" class="pb-nm" data-pb="open" tabindex="-1">' + esc(inst) + '</button>';
    const names = pb.itNames(row.it_assignee_names);
    const asg = names ? '<span class="pb-lb pb-asg">' + esc(names) + '</span>' : '';
    const title = str(row.bid_title).trim();
    const subj = str(row.bid_subject_name).trim();
    const noticeCell = title
      ? '<span class="pb-it-t">' + esc(title) + '</span>'
      : '<span class="wf-badge pp-neutral pb-it-none">' + esc(T.itNoNotice) + '</span>' + (subj ? '<span class="pb-lb">' + esc(subj) + '</span>' : '');
    const stateName = str(row.state_name).trim();
    let h = '<tr data-bid="' + esc(row.bid_case_id) + '"' + (row.ended ? ' class="is-ended"' : '') + '>' +
      '<th scope="row" role="rowheader" tabindex="-1"' + (row.can_view === false ? ' title="' + esc(T.itNoView) + '"' : '') + ' data-r="' + o.r + '" data-c="0">' + nm + chip + asg + '</th>' +
      '<td role="gridcell" aria-readonly="true" tabindex="-1" class="pb-it-n" aria-label="' + esc(inst + ' 공고명: ' + (title || T.itNoNotice)) + '" title="' + esc([subj, title].filter(Boolean).join(' · ')) + '"' + itAt(o.r, 1, 'IT_TITLE') + '>' + noticeCell + '</td>' +
      itDueCell('제안서 작성기한', pb.itDueView(row.proposal_due, row.proposal_due_tbd, row.proposal_state, row.ended, o.today), inst, o.r, 2, 'IT_PROPOSAL_DUE') +
      itDueCell('공고 마감', pb.itDueView(row.notice_due, false, '', row.ended, o.today), inst, o.r, 3, 'IT_NOTICE_DUE') +
      '<td role="gridcell" aria-readonly="true" tabindex="-1" class="pb-it-s" aria-label="' + esc(inst + ' 추진 단계: ' + (stateName || '없음')) + '"' + itAt(o.r, 4, 'IT_STATE') + '>' + (stateName ? esc(stateName) : '<span class="pb-lb">—</span>') + '</td>';
    o.infos.forEach(function (info, i) { h += pb.itCellHtml({ info: info, row: row, r: o.r, c: i + 5 }); });
    return h + '</tr>';
  };
  // m: { columns, rows, today, emptyText }
  pb.itTableHtml = function (m) {
    const infos = pb.itInfos(m.columns);
    const rows = m.rows || [];
    const n = infos.length + 5;   // 기관 + 고정 4열 + 서버 칸
    return '<table class="pb-t pb-it" role="grid" aria-readonly="true" aria-labelledby="pb-title" aria-rowcount="' + (rows.length + 2) + '" aria-colcount="' + n + '">' +
      '<colgroup><col class="c-name"><col class="c-it-n"><col class="c-it-d"><col class="c-it-d"><col class="c-it-s">' + infos.map(function () { return '<col class="c-it-m">'; }).join('') + '</colgroup>' +
      pb.itHeadHtml(m.columns) + '<tbody>' +
      (rows.length || !m.emptyText ? rows.map(function (row, r) { return pb.itRowHtml({ row: row, infos: infos, today: m.today, r: r }); }).join('')
        : tblEmpty.rowHtml(n, { text: m.emptyText })) +
      '</tbody></table>';
  };
  // 로딩 스켈레톤: 머리는 진짜 글자(번호 1~4 포함), 몸통 5줄 — 기관·공고명·날짜 두 칸·추진 단계 칸만 막대, 제안서 작성 4칸은 막대 없이.
  pb.itSkeletonHtml = function (m, n) {
    const infos = pb.itInfos(m && m.columns);
    const cols = [{ th: true, kind: 'line', w: 0.6 }, { kind: 'line', w: 0.7, align: 'l' }, { kind: 'line', w: 0.5, align: 'c' }, { kind: 'line', w: 0.5, align: 'c' }, { kind: 'chip', align: 'c' }]
      .concat(infos.map(function () { return { kind: 'none' }; }));
    return '<table class="pb-t pb-it"><colgroup><col class="c-name"><col class="c-it-n"><col class="c-it-d"><col class="c-it-d"><col class="c-it-s">' +
      infos.map(function () { return '<col class="c-it-m">'; }).join('') + '</colgroup>' + pb.itHeadHtml(m && m.columns) + skel.rowsHtml(cols, n || 5) + '</table>';
  };

  // 칸 메뉴 마크업(규격 6-5). cell은 그 칸의 현재 값.
  pb.menuHtml = function (row, info, cell, marks) {
    const c = cell || {};
    const cur = has(MARK_NAMES, c.mark_cd) ? c.mark_cd : 'NONE';
    const by = str(c.by_name).trim(), d = pb.fullDate(c.marked_on);
    const last = d && by ? '마지막 체크 ' + d + ' ' + by : T.infoNoCheck;
    // 이 칸이 받는 값(info.marks)이 먼저, 없으면(옛 서버) 전체 목록·기존 4개. 결과 전용 WON·LOST는 칸 목록에 있을 때만 쓴다.
    const own = Array.isArray(info.marks) ? info.marks : [];
    const order = (own.length ? own : (Array.isArray(marks) && marks.length ? marks.map(function (x) { return x.mark_cd; }) : pb.MARK_ORDER)
      .filter(function (k) { return RESULT_ONLY.indexOf(k) < 0; })).filter(function (k) { return has(MARK_NAMES, k); });
    return '<div class="mh"><b>' + esc(info.fullLabel + ' — ' + str(row.institution_name)) + '</b>' + esc(last) + '</div>' +
      order.map(function (k, i) {
        const g = pb.glyphSvg(pb.glyphKind(k)) || '<span class="pb-g"></span>';
        return '<button type="button" role="menuitemradio" aria-checked="' + (k === cur ? 'true' : 'false') + '" tabindex="-1" data-mk="' + k + '">' +
          g + '<span>' + esc(k === 'NONE' ? pb.markName(marks, k) + '(빈칸)' : pb.markNameAt(marks, k, info.cd)) + '</span><span class="kk">' + (i + 1) + '</span>' + CK + '</button>';
      }).join('');
  };

  // ════════════════════════════════════════════════════════════════
  // 아래는 DOM 배선 — prep.js가 show()를 부를 때만 실행된다(노드 테스트 대상 아님).
  // ════════════════════════════════════════════════════════════════
  function fresh() {
    return { data: null, head: null, view: '', gate: null, state: 'idle', q: '', scope: '', teamResolved: true, announce: false, ended: false, at: '', refreshing: false, pending: {}, failed: {}, errText: '', noteInst: null,
             pos: { r: 0, c: 0 }, seq: 0, hooks: null, scroll: null, menu: null, touched: false };
  }
  let B = fresh();
  let reqSeq = 0;   // 요청 번호는 B 밖에서 단조 증가 — reset으로 B가 바뀌어도 옛 응답 번호와 겹치지 않는다
  let wired = false;
  let menuEl = null;

  function el(id) { return document.getElementById(id); }
  function ui(button) { return { screen: pb.SCREEN, button: button }; }
  function visibleRows() { return B.data ? pb.filterRows(B.data.rows, { q: B.q }) : []; }
  function rowById(bid) { return (B.data ? B.data.rows : []).filter(function (r) { return str(r.bid_case_id) === bid; })[0] || null; }
  function infoOf(cd) { return pb.colInfos(B.data.columns, B.data.groups).filter(function (i) { return i.cd === cd; })[0] || null; }
  function setErr(text) { B.errText = text || ''; const e = el('pb-err'); if (e) e.textContent = B.errText; }
  // 팀장에게 못 알린 띠(#pb-note, 12-13) — 다음 칸 저장 시작·[새로 고침]·범위 바꿈·화면 떠남에서 사라진다. 닫기 단추는 없다.
  function setNote(inst) {
    B.noteInst = inst == null ? null : inst;
    const n = el('pb-note');
    if (!n) return;
    n.innerHTML = B.noteInst == null ? '' : pb.notifyBandHtml(B.noteInst);
    n.hidden = B.noteInst == null;
  }
  function live(text) { const e = el('pb-live'); if (e) e.textContent = text || ''; }

  // 전산 계정인가 — 첫 응답 전 스켈레톤 모양만 정한다(진짜 판정은 응답 view). 프로필이 없으면 아니다.
  function itRoleGuess() {
    try { const t = str(root.store && root.store.loadProfile && root.store.loadProfile().team).trim(); return t === '전산팀' || t === '전산팀장'; } catch (e) { return false; }
  }
  function colCount() { return B.data ? B.data.columns.length + (B.data.view === 'IT' ? 4 : 0) : 0; }   // 이름 칸 뒤 칸 수(키보드 이동 끝)

  function normalize(d) {
    const x = d && typeof d === 'object' ? d : {};
    if (pb.isIt(x)) {   // 전산 짧은 표: 영업 표의 columns·groups·marks 대신 서버 stages 4칸
      const c = pb.itColumns(x.stages);
      return { view: 'IT', columns: c.columns, soonDays: 3, groups: c.groups, marks: [], today: str(x.today), rows: Array.isArray(x.rows) ? x.rows : [],
               scope: pb.scopeValid(x.scope) ? x.scope : '', teamResolved: x.team_resolved !== false, lostCols: [], truncated: x.truncated === true };
    }
    return { columns: pb.viewColumns(Array.isArray(x.columns) ? x.columns : []), soonDays: x.due_soon_days == null ? 3 : Number(x.due_soon_days), groups: x.groups && typeof x.groups === 'object' ? x.groups : {},
             marks: pb.mergeResultMarks(x.marks, x.result_marks), today: str(x.today), rows: Array.isArray(x.rows) ? x.rows : [],
             scope: pb.scopeValid(x.scope) ? x.scope : '', teamResolved: x.team_resolved !== false,
             lostCols: Array.isArray(x.lost_finish_cols) ? x.lost_finish_cols : [] };   // 탈락 마무리의 '-' 칸 목록(12-13) — 줄의 lost_finished가 참일 때 이 칸들을 가린다
  }

  function paintMeta() {
    const total = B.data ? B.data.rows.length : 0;
    const n = visibleRows().length;
    const c = el('pb-count'); if (c) c.innerHTML = B.data ? pb.countHtml(pb.countModel(n, total)) : '';
    const a = el('pb-at'); if (a) a.textContent = B.at;
    const b = el('pb-refresh');
    if (b) { b.textContent = B.refreshing ? T.refreshing : T.refresh; if (B.refreshing) b.setAttribute('aria-disabled', 'true'); else b.removeAttribute('aria-disabled'); }
    const e = el('pb-ended'); if (e) e.checked = B.ended;
    const sec = el('pp-board'); if (sec) sec.setAttribute('aria-busy', B.state === 'loading' ? 'true' : 'false');
    skel.sync(el('pb-scroll'), B.state === 'loading' || B.refreshing, B.state === 'loading' ? '제안 준비 현황' : '');
  }
  // 조회 범위 세그먼트: 눌린 단추(aria-pressed). 범위를 아직 모르면 내 작업으로 보인다.
  function paintScope() {
    const g = el('pb-scope');
    const cur = B.scope || 'mine';
    if (g && g.querySelectorAll) {
      Array.prototype.forEach.call(g.querySelectorAll('.pb-sc'), function (b) {
        b.setAttribute('aria-pressed', b.getAttribute('data-scope') === cur ? 'true' : 'false');
      });
    }
    paintItBar();
    paintWarn();
  }
  // 전산 짧은 표: [내/팀/부서 작업]과 안내 문구(#pb-hint)를 숨기고 그 자리에 범위 이름표(#pb-range, 누를 수 없음)를 보인다. 영업 표로 돌아오면 되돌린다.
  function paintItBar() {
    const it = B.view === 'IT';
    const g = el('pb-scope'); if (g) g.hidden = it;
    const h = el('pb-hint'); if (h) h.hidden = it;
    const r = el('pb-range'); if (r) r.hidden = !it;
    const v = el('pb-range-v'); if (v) v.textContent = it ? pb.itRangeText(B.scope, B.teamResolved) : '';
  }
  // 결재선 미지정 띠: 응답이 있을 때만 그린다(범위를 바꾸면 B.data가 비어 사라지고 새 응답에서 다시 판정). 전산 표는 범위 이름표가 말하므로 띠가 없다.
  function paintWarn() {
    const w = el('pb-warn');
    if (!w) return;
    const ok = !!(B.data && B.state === 'ok');
    // 영업 표: 결재선 미지정 띠 / 전산 표: 띠 없음, 건이 많아 잘렸을 때만 회색 안내 한 줄
    w.innerHTML = !ok ? '' : B.view === 'IT' ? pb.truncWarnHtml(B.data.truncated) : pb.scopeWarnHtml(B.scope, B.teamResolved);
    w.hidden = !w.innerHTML;
  }
  function stateBox(text, action) {
    return '<p class="wf-empty">' + esc(text) + '</p>' + action;
  }
  function actionBtn(a) {
    return '<button type="button" data-pb="' + esc(a.act) + '">' + esc(a.label) + '</button>';
  }
  function paintTable() {
    const box = el('pb-scroll');
    if (!box) return;
    const keep = { l: box.scrollLeft, t: box.scrollTop };
    closeMenu(false);
    if (B.state === 'loading') box.innerHTML = pb.skeletonHtml(B.head, 5);   // 오류·로그인·권한 없음만 wf-empty 글로 남는다
    else if (B.state === 'err') box.innerHTML = stateBox(T.loadErr, '<button type="button" data-pb="retry">' + esc(T.retry) + '</button>');
    else if (B.state === 'login') box.innerHTML = stateBox(prep.T.login, '');
    else if (B.state === 'forbidden') box.innerHTML = stateBox(T.forbidden(B.hooks && B.hooks.roleLabel), '');
    else if (B.data && B.data.view === 'IT') {
      const rows = visibleRows();
      const text = pb.itEmptyText(B.data.rows.length, rows.length, { q: B.q, scope: B.scope });
      box.innerHTML = pb.tableHtml({ view: 'IT', columns: B.data.columns, groups: B.data.groups, rows: rows, today: B.data.today, emptyText: text });
      if (rows.length) { B.pos.r = Math.min(B.pos.r, rows.length - 1); B.pos.c = Math.min(B.pos.c, colCount()); } else B.pos = { r: 0, c: 0 };
      applyRoving();
    }
    else if (B.data) {
      const rows = visibleRows();
      const em = pb.emptyModel(B.data.rows.length, rows.length, { q: B.q, scope: B.scope, teamResolved: B.teamResolved });
      if (em && em.kind === 'query') {
        box.innerHTML = pb.tableHtml({ columns: B.data.columns, groups: B.data.groups, marks: B.data.marks, rows: [], today: B.data.today, pending: B.pending, failed: B.failed, lostCols: B.data.lostCols, emptyText: em.text, emptyActionHtml: em.actions.map(actionBtn).join(' ') });
        B.pos = { r: 0, c: 0 };
      } else if (em) {
        box.innerHTML = stateBox(em.text, em.actions.map(actionBtn).join(' '));
      } else {
        box.innerHTML = pb.tableHtml({ columns: B.data.columns, groups: B.data.groups, marks: B.data.marks, rows: rows, today: B.data.today, pending: B.pending, failed: B.failed, lostCols: B.data.lostCols });
        B.pos.r = Math.min(B.pos.r, rows.length - 1);
        B.pos.c = Math.min(B.pos.c, B.data.columns.length);
        applyRoving();
      }
    }
    box.scrollLeft = keep.l; box.scrollTop = keep.t;
    paintMeta();
  }
  function paintLegend() {
    const lg = el('pb-legend'); if (lg) lg.innerHTML = pb.legendHtml(!!(B.data && B.data.rows.some(function (x) { return pb.preOpen(x); })), B.data ? B.data.soonDays : undefined,
      !!(B.data && B.data.rows.some(function (x) { return x && x.lost_finished === true; })), !!(B.data && B.data.view === 'IT'));
  }
  function paintAll() {
    paintLegend();
    paintScope();
    const q = el('pb-q'); if (q && q.value !== B.q) q.value = B.q;
    paintTable();
    setErr(B.errText);
  }

  // 현재 위치 칸 / 정보 줄
  function targetAt(r, c) {
    const tr = el('pb-scroll') && el('pb-scroll').querySelectorAll('tbody tr')[r];
    const cell = tr && tr.children[c];
    return cell ? (cell.querySelector('button.pb-mk') || cell) : null;
  }
  function applyRoving() {
    const box = el('pb-scroll');
    if (!box) return;
    Array.prototype.forEach.call(box.querySelectorAll('[data-r]'), function (n) {
      const b = n.querySelector && n.querySelector('button.pb-mk');
      n.setAttribute('tabindex', '-1');
      if (b) b.setAttribute('tabindex', '-1');
    });
    const t = targetAt(B.pos.r, B.pos.c) || targetAt(0, 0);
    if (t) t.setAttribute('tabindex', '0');
  }
  function focusAt(r, c) {
    B.pos = { r: r, c: c };
    B.touched = true;
    applyRoving();
    const t = targetAt(r, c);
    if (t) {
      t.focus();
      if (t.scrollIntoView) t.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    }
  }

  // 이사회 세 칸이 바뀌면 개최일 칸도 다시 그린다. 결과발표가 바뀌면 탈락 마무리 칸(14칸)과 범례도 다시 그린다(12-13).
  function paintSaved(bid, cd, refocus) {
    paintCell(bid, cd, refocus);
    if (BOARD_COLS.indexOf(cd) >= 0) paintCell(bid, pb.BOARD_DATE, false);
    if (cd === 'RESULT' && B.data) { B.data.lostCols.forEach(function (c) { paintCell(bid, c, false); }); paintLegend(); }
  }
  // 한 칸만 다시 그린다(저장 중·성공·실패). 가로·세로 스크롤은 그대로.
  function paintCell(bid, cd, refocus) {
    const box = el('pb-scroll');
    const rows = visibleRows();
    const r = rows.findIndex(function (x) { return str(x.bid_case_id) === bid; });
    const infos = B.data ? pb.colInfos(B.data.columns, B.data.groups) : [];
    const i = infos.findIndex(function (x) { return x.cd === cd; });
    if (!box || r < 0 || i < 0) return;
    const tr = box.querySelectorAll('tbody tr')[r];
    const old = tr && tr.children[i + 1];
    if (!old) return;
    const key = bid + '|' + cd;
    old.outerHTML = pb.cellHtml({ info: infos[i], row: rows[r], cell: rows[r].cells && rows[r].cells[cd], marks: B.data.marks, today: B.data.today, r: r, c: i + 1, lostCols: B.data.lostCols,
      saving: !!B.pending[key], failed: !!B.failed[key] });
    applyRoving();
    if (refocus) { const t = targetAt(r, i + 1); if (t) t.focus(); }
  }

  // ── 불러오기 ──
  function load(button, focusBid) {
    const hooks = B.hooks;
    if (!hooks) return;
    const token = B.seq = ++reqSeq;
    if (!B.gate) B.gate = skel.gate({ slow: function (on) { skel.slowBand(el('pb-scroll'), on); } });
    B.gate.start(B.data ? 'refresh' : 'first');
    if (!B.data) {
      if (!B.head && itRoleGuess()) B.head = { view: 'IT', columns: [], groups: {} };   // 전산 계정의 첫 로드: 고정 열 머리만 진짜로 그린다
      B.state = 'loading'; paintAll();
    } else { B.refreshing = true; paintMeta(); }
    // 전산 짧은 표는 범위 쿼리(scope)를 보내지 않는다 — 서버가 역할로 정한다
    hooks.req('GET', pb.boardUrl(B.view === 'IT' ? '' : B.scope, B.ended), undefined, ui(button)).then(function (d) {
      if (token !== B.seq) return;
      B.gate.end();
      B.data = normalize(d);
      B.view = B.data.view === 'IT' ? 'IT' : '';
      B.head = { view: B.view, columns: B.data.columns, groups: B.data.groups };   // 범위 전환 때 머리를 진짜로 그리려고 기억한다
      if (B.data.scope) B.scope = B.data.scope;   // 첫 응답(scope 없이 요청)이면 역할 기본값이 여기서 정해진다
      B.teamResolved = B.data.teamResolved;
      B.state = 'ok';
      B.refreshing = false;
      B.at = pb.hm(new Date());
      B.pending = {}; B.failed = {};
      setErr('');
      paintAll();
      if (B.announce) { B.announce = false; live(pb.liveText(B.scope, visibleRows().length)); }
      if (focusBid) {
        const r = visibleRows().findIndex(function (x) { return str(x.bid_case_id) === focusBid; });
        if (r >= 0) focusAt(r, 0);
      }
      restoreScroll();
    }).catch(function (e) {
      if (token !== B.seq) return;
      B.gate.end();
      B.refreshing = false;
      B.announce = false;
      const st = e && e.status;
      if (!B.data) {
        B.state = st === 403 ? 'forbidden' : st === 401 ? 'login' : 'err';
        paintAll();
      } else {
        paintMeta();
        setErr(st === 403 ? T.forbidden(hooks.roleLabel) : T.loadErr);
      }
    });
  }
  function restoreScroll() {
    const box = el('pb-scroll');
    if (box && B.scroll) { box.scrollLeft = B.scroll.l; box.scrollTop = B.scroll.t; B.scroll = null; }
  }

  // 범위를 바꾸면 서버에서 다시 불러온다(표 자리에 '불러오는 중…'). 검색어·끝난 건 포함은 그대로. 체크 저장 중인 칸이 있을 수 있다 — 표를 비운 동안 도착한 저장 응답은 save()가 B.data가 null이면 조용히 끝내고, 저장 중·실패 표시는 새 목록 응답이 비운다.
  function setScope(scope) {
    if (!pb.scopeValid(scope) || scope === B.scope || !B.hooks || B.view === 'IT') return;   // 전산 짧은 표는 범위를 고르지 않는다(범위는 서버가 역할로 정한다)
    closeMenu(false);
    B.scope = scope;
    B.data = null;
    B.pos = { r: 0, c: 0 };
    B.touched = false;
    B.announce = true;
    setErr('');
    setNote(null);
    paintScope();
    load('refresh');
  }

  // ── 칸 메뉴 ──
  function ensureMenu() {
    if (menuEl) return menuEl;
    menuEl = document.createElement('div');
    menuEl.className = 'hb-menu pb-menu';
    menuEl.setAttribute('role', 'menu');
    menuEl.style.display = 'none';
    menuEl.addEventListener('click', function (e) {
      const b = e.target && e.target.closest ? e.target.closest('button[data-mk]') : null;
      if (b) pick(b.getAttribute('data-mk'));
    });
    menuEl.addEventListener('keydown', onMenuKey);
    document.body.appendChild(menuEl);
    document.addEventListener('mousedown', function (e) {
      if (B.menu && !menuEl.contains(e.target) && !(B.menu.btn && B.menu.btn.contains(e.target))) closeMenu(false);
    });
    return menuEl;
  }
  function menuItems() { return Array.prototype.slice.call(menuEl.querySelectorAll('button[data-mk]')); }
  function openMenu(btn) {
    const td = btn.closest('td');
    const tr = td && td.parentNode;
    if (!td || !tr) return;
    const bid = tr.getAttribute('data-bid'), cd = td.getAttribute('data-col');
    const row = rowById(bid), info = infoOf(cd);
    if (!row || !info || B.pending[bid + '|' + cd]) return;
    closeMenu(false);
    const cell = row.cells && row.cells[cd];
    const m = ensureMenu();
    m.setAttribute('aria-label', info.fullLabel + ' 표시 고르기');
    m.innerHTML = pb.menuHtml(row, info, cell, B.data.marks);
    m.style.display = '';
    const rect = btn.getBoundingClientRect();
    let left = rect.left, top = rect.bottom + 2;
    if (top + m.offsetHeight > window.innerHeight) top = Math.max(4, rect.top - m.offsetHeight - 2);
    if (left + m.offsetWidth > window.innerWidth) left = Math.max(4, window.innerWidth - m.offsetWidth - 8);
    m.style.left = left + 'px'; m.style.top = top + 'px';
    btn.setAttribute('aria-expanded', 'true');
    B.menu = { bid: bid, cd: cd, btn: btn };
    const cur = menuItems().filter(function (b) { return b.getAttribute('aria-checked') === 'true'; })[0] || menuItems()[0];
    if (cur) cur.focus();
  }
  function closeMenu(refocus) {
    if (!B.menu) return;
    const btn = B.menu.btn;
    B.menu = null;
    if (menuEl) { menuEl.style.display = 'none'; menuEl.innerHTML = ''; }
    if (btn && btn.setAttribute) {
      btn.setAttribute('aria-expanded', 'false');
      if (refocus && document.body.contains(btn)) btn.focus();
    }
  }
  function onMenuKey(e) {
    const items = menuItems();
    const i = items.indexOf(document.activeElement);
    if (e.key === 'Escape' || e.key === 'Tab') { e.preventDefault(); closeMenu(true); return; }
    if (e.key === 'ArrowDown') { e.preventDefault(); items[(i + 1) % items.length].focus(); return; }
    if (e.key === 'ArrowUp') { e.preventDefault(); items[(i - 1 + items.length) % items.length].focus(); return; }
    if (e.key === 'Home') { e.preventDefault(); items[0].focus(); return; }
    if (e.key === 'End') { e.preventDefault(); items[items.length - 1].focus(); return; }
    const k = pb.markByKey(e.key, items.map(function (b) { return b.getAttribute('data-mk'); }));
    if (k) { e.preventDefault(); pick(k); }
    // Enter·Space는 단추의 기본 동작(click)이 pick을 부른다
  }

  // ── 저장 ──
  function pick(mark) {
    const mnu = B.menu;
    if (!mnu) return;
    closeMenu(true);
    save(mnu.bid, mnu.cd, mark);
  }
  // 저장 입구. 결과발표 '탈락'(마무리 전)은 요청 전에 확인 창을 먼저 연다 — 같은 값 검사보다 앞이라 옛 탈락 건에서 '탈락'을 다시 골라도 창이 뜬다.
  // [취소]·Esc·바깥이면 요청도 칸 변경도 없다. 창이 열린 사이 계정·범위·줄이 바뀌었으면 보내지 않는다(12-13).
  function save(bid, cd, mark) {
    const row = rowById(bid);
    if (!row || !B.hooks || !B.data) return;
    if (!pb.needFinish(row, cd, mark)) { doSave(bid, cd, mark, false); return; }
    if (B.pending[bid + '|' + cd]) return;
    const b0 = B;
    pb.askFinish().then(function (yes) {
      if (!yes || b0 !== B || !B.data || !rowById(bid) || !pb.needFinish(rowById(bid), cd, mark)) return;
      doSave(bid, cd, mark, true);
    });
  }
  function doSave(bid, cd, mark, finish) {
    const row = rowById(bid), info = infoOf(cd);
    if (!row || !info || !B.hooks) return;
    const key = bid + '|' + cd;
    if (B.pending[key]) return;
    const prev = row.cells && row.cells[cd] ? row.cells[cd] : { mark_cd: 'NONE', rev_no: 0 };
    if (!finish && (has(MARK_NAMES, prev.mark_cd) ? prev.mark_cd : 'NONE') === mark) return;   // 같은 값은 요청 없이 메뉴만 닫는다(마무리는 같은 값이어도 보낸다)
    const base = Number(prev.rev_no) || 0;
    B.pending[key] = true;
    delete B.failed[key];
    setErr('');
    setNote(null);
    const prevFin = row.lost_finished;
    if (cd === 'RESULT') row.lost_finished = finish;   // 마무리는 바로 '-'로, 다른 값으로 바꾸면 바로 풀린다(실패하면 되돌린다)
    row.cells = row.cells || {};
    const prevDue = pb.applyMark(row, cd, mark, B.data.today, B.data.soonDays);   // 칸 값을 바꾸기 전에
    row.cells[cd] = Object.assign({}, prev, { mark_cd: mark, marked_on: mark === 'NONE' ? null : B.data.today });   // 고른 값을 바로 그린다
    const prevRecheck = row.result_recheck;
    if (cd === 'RESULT') row.result_recheck = false;   // 새로 고른 값이 '다시 고르기'를 푼다
    paintSaved(bid, cd, true);
    const b = B;
    B.hooks.req('PUT', '/bidcases/' + encodeURIComponent(bid) + '/prep/board-checks/' + encodeURIComponent(cd), pb.checkBody(mark, base, finish), ui(finish ? pb.FIN_BUTTON : 'dash_check')).then(function (res) {
      if (b !== B) return;   // 그 사이 계정이 바뀜
      delete B.pending[key];
      if (!B.data) return;   // 범위 전환 중(setScope가 표를 비움): 표 갱신 없이 끝낸다 — 새 목록 응답이 칸을 다시 그린다
      const cur = rowById(bid);   // 새로 고침으로 행 객체가 바뀌었을 수 있다
      if (cur) { cur.cells = cur.cells || {}; cur.cells[cd] = Object.assign({}, prev, res && res.cell && typeof res.cell === 'object' ? res.cell : { mark_cd: mark }); if (cd === 'RESULT') { cur.result_recheck = false; if (res && typeof res.lost_finished === 'boolean') cur.lost_finished = res.lost_finished; } }
      const oldFailed = Object.keys(B.failed);
      B.failed = {};
      paintSaved(bid, cd, false);
      oldFailed.forEach(function (k) { const p = k.split('|'); paintSaved(p[0], p[1], false); });
      setErr('');
      if (finish) {   // 탈락 마무리: 낭독은 마무리 문구, 팀장을 못 찾았으면 경고 띠(쪽지가 1통 이상 갔으면 띠 없음)
        live(pb.finishOkText(res && res.notified_count));
        if (res && res.notify_unresolved === true) setNote(str(row.institution_name));
      } else if (!res || res.saved !== false) live(pb.saveOk(info.fullLabel, pb.markNameAt(B.data.marks, mark, info.cd)));
    }).catch(function (e) {
      if (b !== B) return;
      delete B.pending[key];
      if (!B.data) return;   // 범위 전환 중: 실패 표시를 하지 않는다(새 목록 응답이 서버 값으로 다시 그린다)
      if (rowById(bid) === row) { row.cells[cd] = prev; if (prevDue) row.proposal_prep.due_cells[cd] = prevDue; if (cd === 'RESULT') { row.result_recheck = prevRecheck; row.lost_finished = prevFin; } }   // 새로 고침으로 바뀐 행은 서버 값이 맞으니 되돌리지 않는다
      B.failed[key] = true;
      setErr(pb.saveError(e && e.status, e && e.detail ? (typeof e.detail === 'object' ? str(e.detail.code) : '') : '', { inst: str(row.institution_name), col: info.fullLabel, msg: e && e.detail && typeof e.detail === 'object' ? str(e.detail.message) : '' }));
      paintSaved(bid, cd, false);
    });
  }

  // ── 이벤트 ──
  // 기관 이름 → 상세(prep.js enterCase — 구간·단계 한 화면). 그 줄·값 이름표·조회 범위를 함께 넘겨 상세가 표를 다시 받지 않게 한다.
  function canOpen() { return !!(B.hooks && B.hooks.openCase); }
  function openRow(row) {
    if (!canOpen()) return;
    if (B.view === 'IT') { B.hooks.openCase(str(row.bid_case_id), str(row.institution_name), null); return; }   // 전산 줄은 영업 표 줄 모양이 아니라 상세에 넘기지 않는다(상세가 서버에서 읽는다)
    B.hooks.openCase(str(row.bid_case_id), str(row.institution_name), { row: row, marks: B.data ? B.data.marks : [], scope: B.scope });
  }
  function cellOf(t) { return t && t.closest ? t.closest('[data-r]') : null; }
  function onClick(e) {
    const t = e.target && e.target.closest ? e.target.closest('button') : null;
    if (!t) {
      const c = cellOf(e.target);
      if (c) { B.pos = { r: Number(c.getAttribute('data-r')), c: Number(c.getAttribute('data-c')) }; B.touched = true; applyRoving(); }
      return;
    }
    const c0 = cellOf(t);
    if (c0) { B.pos = { r: Number(c0.getAttribute('data-r')), c: Number(c0.getAttribute('data-c')) }; B.touched = true; applyRoving(); }
    if (t.classList.contains('pb-mk')) { if (t.getAttribute('aria-disabled') !== 'true') openMenu(t); return; }
    if (t.id === 'pb-refresh') { if (!B.refreshing) { setErr(''); setNote(null); load('refresh'); } return; }
    const sc = t.getAttribute('data-scope');
    if (sc) { setScope(sc); return; }
    const act = t.getAttribute('data-pb');
    if (act === 'open') {
      const tr = t.closest('tr');
      const bid = tr ? tr.getAttribute('data-bid') : '';
      const row = bid ? rowById(bid) : null;
      if (row && row.can_view !== false) openRow(row);
    } else if (act === 'retry') { B.state = 'loading'; B.data = null; load('open'); }
    else if (act === 'map') { if (B.hooks && B.hooks.openMap) B.hooks.openMap(); }
    else if (act === 'scope-mine') setScope('mine');
    else if (act === 'scope-team') setScope('team');
    else if (act === 'scope-dept') setScope('dept');  }
  function onKey(e) {
    if (B.menu) return;
    const c = cellOf(e.target);
    if (!c) return;
    const pos = { r: Number(c.getAttribute('data-r')), c: Number(c.getAttribute('data-c')) };
    const rows = visibleRows();
    const np = pb.nextPos(pos, e.key, e.ctrlKey || e.metaKey, rows.length, colCount());
    if (np) { e.preventDefault(); focusAt(np.r, np.c); return; }
    if ((e.key === 'Enter' || e.key === ' ') && pos.c === 0 && e.target === c) {   // 이름 칸에 머물 때 Enter·Space는 상세
      const row = rows[pos.r];
      if (row && row.can_view !== false && canOpen()) { e.preventDefault(); openRow(row); }
    }
  }
  function wire() {
    const sec = el('pp-board');
    if (!sec) return false;
    sec.addEventListener('click', onClick);
    sec.addEventListener('keydown', onKey);
    sec.addEventListener('focusin', function (e) {
      const c = cellOf(e.target);
      if (!c || (menuEl && menuEl.contains(e.target))) return;
      B.pos = { r: Number(c.getAttribute('data-r')), c: Number(c.getAttribute('data-c')) };
      B.touched = true;
    });
    sec.addEventListener('input', function (e) {
      if (e.target && e.target.id === 'pb-q') { B.q = e.target.value; B.pos = { r: 0, c: 0 }; paintTable(); }
    });
    sec.addEventListener('change', function (e) {
      const t = e.target;
      if (!t) return;
      if (t.id === 'pb-ended') { B.ended = !!t.checked; setErr(''); setNote(null); load('refresh'); }
    });
    wired = true;
    return true;
  }

  // ── 바깥(prep.js)이 쓰는 문 ──
  // hooks: { req, roleLabel, openCase(bid, name, { row, marks, scope }), openMap() }. o: { reload: 상세에서 돌아옴, focusBid }
  pb.show = function (hooks, o) {
    if (typeof document === 'undefined' || !el('pp-board')) return false;
    if (!wired && !wire()) return false;
    B.hooks = hooks;
    const x = o || {};
    load(x.reload ? 'refresh' : 'open', x.focusBid ? str(x.focusBid) : '');
    return true;
  };
  // 표를 가리기 전에 불린다(상세로 갈 때): 스크롤을 적어 두었다가 돌아오면 되돌린다.
  pb.leave = function () {
    if (typeof document === 'undefined') return;
    closeMenu(false);
    setNote(null);   // 화면을 떠나면 팀장 알림 띠도 사라진다(12-13)
    const box = el('pb-scroll');
    if (box) B.scroll = { l: box.scrollLeft, t: box.scrollTop };
  };
  // 계정이 바뀌면 이전 계정의 표·거르기·저장 중 표시를 버린다.
  pb.reset = function () {
    closeMenu(false);   // 옛 B.menu가 살아 있을 때 먼저 닫는다
    if (B.gate) B.gate.end();   // 로딩 중 계정이 바뀌면 옛 8초 타이머·느림 띠를 정리한다(qa F2)
    B = fresh();
    if (typeof document === 'undefined') return;
    const box = el('pb-scroll'); if (box) box.innerHTML = '';
    const q = el('pb-q'); if (q) q.value = '';
    // 계정 전환 뒤 옛 계정의 '개설 전' 범례 항목이 남지 않게(qa 11-23 밤 P3). 다음 load의 paintAll/paintMeta가 다시 채운다.
    const lg = el('pb-legend'); if (lg) lg.innerHTML = pb.legendHtml(false);
    setNote(null);
    paintScope();   // 범위는 다음 계정의 첫 응답 scope로 다시 정해진다
    setErr('');
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = pb;
  else root.prepboard = pb;
})(typeof self !== 'undefined' ? self : this);
