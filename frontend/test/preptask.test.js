'use strict';
// 영업 추진 준비 › 제안 준비 현황 › 기관 상세 '구간·단계 한 화면'(NEXT 113 2단계) — preptask.js 순수 함수·서버 칸 정의 대조·prep.js/prepboard.js 배선 정적 검사.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const pb = require('../js/prepboard.js');
const prep = require('../js/prep.js');

const ROOT = path.join(__dirname, '..');
function src(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n'); }
const SRC = src('js/preptask.js');
const PREP_SRC = src('js/prep.js');
const PB_SRC = src('js/prepboard.js');
const APP_SRC = src('js/app.js');
const HTML = src('index.html');
const JAVA = path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'service', 'PrepBoardColumns.java');

test('확정 취소 요청과 대기 상태는 서버 권한에 맞게 표시한다', function () {
  const submitted = { proposal_submit: { status: 'SUBMITTED', submitted_on: '2026-12-08', can_reopen: true } };
  assert.match(pt.submitBoxHtml({ reopen: { open: true, reason: '자료 수정' } }, submitted), /data-act="reopen-go"/);
  assert.match(pt.submitBoxHtml({ reopen: { open: true, reason: '자료 수정' } }, submitted), /자료 수정/);
  const pending = { proposal_submit: { status: 'SUBMITTED', reopen_pending_req_id: 'R1', can_cancel_reopen: true } };
  assert.match(pt.submitBoxHtml({}, pending), /취소 대기/);
  assert.match(pt.submitBoxHtml({}, pending), /data-act="reopen-cancel"/);
  pending.proposal_submit.can_cancel_reopen = false;
  assert.doesNotMatch(pt.submitBoxHtml({}, pending), /data-act="reopen-cancel"/);
  submitted.proposal_submit.can_reopen = false;
  assert.doesNotMatch(pt.submitBoxHtml({}, submitted), /data-act="reopen-open"/);
});

const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'IN_PROGRESS', name: '진행' }, { mark_cd: 'NA', name: '비대상' }, { mark_cd: 'NONE', name: '시작 전' }];
function row(o) {
  return Object.assign({ bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', state_name: '사전준비 중', ended: false,
    assignee_names: ['1대리'], can_view: true, can_check: true, is_mine: true,
    cells: {
      NOTICE_CHECK: { notice_status_name: '공고 확인', mark_cd: 'DONE', rev_no: 1, by_name: '1대리', confirmed_on: '2026-11-24' },   // 담당이 확인을 적은 상태(11-25)
      INST_ANALYSIS: { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '시스템' },
      FIN_COMMITTEE: { mark_cd: 'IN_PROGRESS', marked_on: '2026-11-21', by_name: '1대리', rev_no: 3 },
      BOARD_SECRETARIAT: { mark_cd: 'DONE', marked_on: '2026-11-22', by_name: '1대리' },
      BOARD_AUDIT: { mark_cd: 'NA' },
    } }, o || {});
}
const TASKS = [
  { task_cd: 'T1', name: '기관 정보 요약', kind_cd: 'REQUIRED', judge_cd: 'MANUAL', state: 'DONE', done_by: { emp_no: '1', name: '1대리' }, done_at: '2026-11-10T15:20:00+09:00', can_check: false, can_uncheck: true },
  { task_cd: 'T2', name: '기관장 프로필', kind_cd: 'REQUIRED', judge_cd: 'MANUAL', state: 'TODO', can_check: true, can_uncheck: false },
  { task_cd: 'T3', name: '수익성 분석표 확정본', kind_cd: 'REQUIRED', judge_cd: 'FACT', state: 'TODO', can_check: false },
  { task_cd: 'T4', name: 'RFP 붙임서류', kind_cd: 'CONDITIONAL', judge_cd: 'FACT', state: 'NOT_APPLICABLE' },
  { task_cd: 'T5', name: '이사회 자료', kind_cd: 'REQUIRED', judge_cd: 'FACT', state: 'LOCKED', locked_by: 'T3' },
  { task_cd: 'T6', name: '이사회 발표 대본', kind_cd: 'OPTIONAL', judge_cd: 'MANUAL', state: 'PREPARING' },
];
function view(cd, over) {
  return Object.assign({
    bid_case_id: 'B1', institution_id: 'I1', institution_name: '청주시', state_cd: cd, state_name: '', progress: { done: 1, total: 3 },
    confirmed_by: { emp_no: '1', name: '1대리' }, confirmed_at: '2026-11-10T14:02:00+09:00', emp_verified: 1,
    board_result: null, assignees: [{ emp_no: '1', name: '1대리' }], tasks: cd === 'CONFIRMED' || cd === 'OPEN_PENDING' ? [] : TASKS,
    open_request: null, plan_request: null,
    viewer: { is_assignee: true, is_head: false, can_unconfirm: false, can_request_open: false, can_withdraw_open: false,
              can_request_plan_approval: false, can_start_writing: false, can_cancel: false, can_upload: true },
  }, over || {});
}
function model(v, idx, extra) {
  return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: row(), marks: MARKS, rowState: 'none', idx: idx, markBusy: {} }, extra || {});
}
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }
// 5·6·7단계 서버 응답(stages) 견본(NEXT 143 단계 5)
function stg(over) {
  return Object.assign({ hold_cd: 'TARGET', hold_inferred: false, rev: 2, state: 'OPEN', sections: { date: true, mat_check: false, result: false, cells: false },
    done: false, done_stale: false, meeting: { date: '2026-12-18', tbd: false, rev: 1 }, mat_check_stale: false, mat_check: { material_id: null, snap_no: null },
    can_edit: true, block_non_target: null, by_name: null, saved_at: null }, over || {});
}
function SB(over, vo) { return view('IN_PROGRESS', Object.assign({ stages: { BOARD: stg(over) } }, vo || {})); }
// 제목 아래 '완료 조건' 줄(F7)을 뺀 본문 — 같은 클래스(ts-okline is-note)를 쓰는 다른 줄을 검사할 때 쓴다
function noCond(h) {
  return h.replace(/<p class="ts-okline is-note" role="note">(?:<svg[^>]*>.*?<\/svg>)?<span><b>(?:완료 조건|완료로 표시됨|비대상으로 표시됨)<\/b>.*?<\/p>(?:<template id="ts-cond-tpl".*?<\/template>)?/, '');
}

// ── 구간·단계 정본 ──
test('PHASES·STEPS: 구간 3개, 16단계(담당자 지정 + 현업 단계 — 이사회와 사후 관리는 각각 한 단계, 제안서 작성 구간은 4단계 12-07, 협약체결품의는 협약서 안 12-11), id 유일, 구간은 이어진 덩어리', function () {
  assert.deepStrictEqual(pt.PHASES.map(function (p) { return p.label; }), ['제안 사전준비', '제안서 작성', '협약 및 사후 관리']);
  assert.strictEqual(pt.STEPS.length, 16);
  assert.strictEqual(pt.STEPS[0].id, 'START');
  assert.strictEqual(pt.STEPS[0].label, '담당자 지정');
  assert.strictEqual(new Set(pt.STEPS.map(function (s) { return s.id; })).size, 16, 'id 유일');
  const keys = pt.PHASES.map(function (p) { return p.key; });
  let last = 0;
  pt.STEPS.forEach(function (s) {
    const k = keys.indexOf(s.ph);
    assert.ok(k >= last, s.label + ' 구간이 앞으로 돌아가지 않는다');
    last = k;
  });
  assert.deepStrictEqual(pt.phaseIdxs('bid').map(function (i) { return pt.STEPS[i].label; }), ['담당자 지정', '입찰공고확인', '기관 정보 분석', '수익성분석', '금리승인', '출연금심의위원회', '이사회 개최 준비 및 결과']);
  assert.deepStrictEqual(pt.phaseIdxs('agree').map(function (i) { return pt.STEPS[i].label; }), ['결과발표', '우선협상', '협약서', '사후 관리', '협약식']);
  assert.strictEqual(pt.STEPS[pt.STEPS.length - 1].label, '협약식', '엑셀 칸 순서 그대로 협약식이 마지막');
  assert.strictEqual(pt.phaseIdxs('prep').length, 4);
  assert.deepStrictEqual(pt.phaseIdxs('prep').map(function (i) { return pt.STEPS[i].label; }), ['담당자 및 마감일정', '제안서 및 서류', '제안서 품의', '제안발표(PT)']);
  assert.deepStrictEqual(pt.phaseIdxs('prep').map(function (i) { return pt.STEPS[i].id; }), ['PREP_PLAN', 'PREP_WRITE', 'PREP_APPR', 'PT']);
});

test('STEPS ↔ 서버 PrepBoardColumns: 현재 칸 코드 31개가 빠짐없이 한 번씩, 이름도 같다', function () {
  const java = fs.readFileSync(JAVA, 'utf8');
  const cols = [];
  const re = /new Col\("([A-Z0-9_]+)",\s*"([^"]+)",\s*(null|"[A-Z_]+"),/g;
  let m;
  while ((m = re.exec(java))) if (m[1] !== 'RATE_PRE') cols.push({ cd: m[1], label: m[2], group: m[3] === 'null' ? '' : m[3].replace(/"/g, '') });
  assert.strictEqual(cols.length, 31);
  const mine = {};
  pt.STEPS.forEach(function (s) {
    if (s.subs) s.subs.forEach(function (x) { mine[x.cd] = { label: x.label, group: s.cd }; });
    else if (s.cd) mine[s.cd] = { label: s.label, group: '' };
    (s.cells || []).forEach(function (x) { mine[x.cd] = { label: x.label, group: x.grp }; });   // 제안서 작성 구간 4단계(12-07)는 옛 서버 칸을 cells로 갖는다
    if (s.contract) s.contract.subs.forEach(function (x) { mine[x.cd] = { label: x.label, group: s.contract.cd }; });   // 협약체결품의는 협약서 단계 안(12-11)
  });
  assert.strictEqual(Object.keys(mine).length, 31);
  // 순서도 서버와 같다: 제안서 제출은 재산상이익 바로 뒤·PT 앞
  const order = pt.STEPS.reduce(function (a, s) { return a.concat(s.subs ? s.subs.map(function (x) { return x.cd; }) : s.cd ? [s.cd] : [], (s.cells || []).map(function (x) { return x.cd; }), s.contract ? s.contract.subs.map(function (x) { return x.cd; }) : []); }, []);
  assert.ok(order.indexOf('PROPOSAL_SUBMIT') === order.indexOf('SUBMIT_PROPERTY') + 1 && order[order.indexOf('PROPOSAL_SUBMIT') + 1] === 'PT');
  const srv = cols.map(function (c) { return c.cd; });
  assert.ok(srv.indexOf('PROPOSAL_SUBMIT') === srv.indexOf('SUBMIT_PROPERTY') + 1 && srv[srv.indexOf('PROPOSAL_SUBMIT') + 1] === 'PT', '서버 순서도 같다');
  cols.forEach(function (c) {
    assert.ok(mine[c.cd], c.cd + ' 단계에 있음');
    assert.strictEqual(mine[c.cd].label, c.label, c.cd + ' 이름');
    assert.strictEqual(mine[c.cd].group, c.group, c.cd + ' 묶음');
  });
});

test('S3a 제안서 제출 칸(PROPOSAL_SUBMIT): 새 4단계의 제안서 품의 단계가 옛 서버 칸으로만 갖고 있고 화면에는 체크 단추가 없다(12-07)', function () {
  const i = idxOf('PREP_APPR');
  assert.ok(i > 0 && i + 1 === idxOf('PT') && idxOf('PROPOSAL_SUBMIT') === -1, '옛 단계 id는 없다');
  assert.deepStrictEqual(pt.STEPS[i].cells.map(function (c) { return c.cd; }), ['SUBMIT_MONITOR', 'SUBMIT_PROPERTY', 'PROPOSAL_SUBMIT']);
  assert.strictEqual(pt.colLabel('PROPOSAL_SUBMIT'), '제안서 제출');
  assert.strictEqual(pt.colLabel('SUBMIT_MONITOR'), '제안서제출품의 › 감시');
  assert.strictEqual(pt.colLabel('PT'), 'PT');
  const v = view('IN_PROGRESS');
  const body = pt.bodyHtml(model(v, i, { row: row({ cells: { PROPOSAL_SUBMIT: { mark_cd: 'DONE' } } }) }));
  assert.strictEqual((body.match(/data-act="mark"/g) || []).length, 0, '손으로 고르는 칸 단추가 없다');
  assert.ok(body.indexOf('ts-subs') < 0 && body.indexOf('ts-mk') < 0);
});

test('S3a 결과발표(RESULT): 선정·탈락을 고른다(DONE·IN_PROGRESS를 보내지 않는다), 옛 완료·진행은 다시 고르기', function () {
  const RM = MARKS.concat([{ mark_cd: 'WON', symbol: null, name: '선정' }, { mark_cd: 'LOST', symbol: null, name: '탈락' }]);
  const s = pt.STEPS[idxOf('RESULT')];
  const v = view('IN_PROGRESS');
  const body = pt.bodyHtml(model(v, idxOf('RESULT'), { marks: RM }));
  assert.deepStrictEqual((body.match(/data-act="mark" data-col="RESULT" data-mk="([A-Z_]+)"/g) || []).map(function (x) { return x.split('data-mk="')[1].slice(0, -1); }), ['WON', 'LOST', 'NA', 'NONE']);
  assert.ok(body.indexOf('data-mk="DONE"') < 0 && body.indexOf('data-mk="IN_PROGRESS"') < 0);
  assert.ok(body.indexOf('<span>선정</span>') > 0 && body.indexOf('<span>탈락</span>') > 0);
  // marks에 WON이 없는 옛 서버여도 이름은 기본값
  assert.ok(pt.bodyHtml(model(v, idxOf('RESULT'), { marks: MARKS })).indexOf('<span>선정</span>') > 0);
  // 다른 칸에는 WON·LOST가 없다
  assert.ok(pt.bodyHtml(model(v, idxOf('PT'), { marks: RM })).indexOf('data-mk="WON"') < 0);
  const st = function (mk) { return pt.stepState(s, v, row({ cells: { RESULT: { mark_cd: mk } } }), RM); };
  assert.deepStrictEqual([st('WON').closed, st('WON').text], [true, '선정']);
  assert.deepStrictEqual([st('LOST').closed, st('LOST').text], [true, '탈락']);
  assert.strictEqual(st('NA').closed, true);
  assert.strictEqual(st('NONE').closed, false);
  assert.strictEqual(st('DONE').closed, false, '옛 완료는 끝난 것이 아니다');
  assert.ok(st('DONE').text.indexOf('추가 확인 필요') > 0 && st('IN_PROGRESS').text.indexOf('추가 확인 필요') > 0);
  // 끝난 건(CANCELLED·row.ended)은 '추가 확인 필요' 문구 없이 옛 값 이름만
  const stEnded = function (vv, rr) { return pt.stepState(s, vv, rr, RM); };
  const rrow = function (extra) { return row(Object.assign({ cells: { RESULT: { mark_cd: 'DONE' } } }, extra)); };
  assert.ok(stEnded(Object.assign({}, v, { state_cd: 'CANCELLED' }), rrow()).text.indexOf('추가 확인') < 0);
  assert.ok(stEnded(v, rrow({ ended: true })).text.indexOf('추가 확인') < 0);
  assert.strictEqual(stEnded(Object.assign({}, v, { state_cd: 'CANCELLED' }), rrow()).closed, false, '완료 판정은 그대로');
  assert.strictEqual(pt.cellState(row({ cells: { RESULT: { mark_cd: 'WON' } } }), 'RESULT', RM).mark, 'WON');
  // 체크할 수 없는 사람에게는 상태 글자만
  const ro = pt.bodyHtml(model(v, idxOf('RESULT'), { marks: RM, row: row({ can_check: false, cells: { RESULT: { mark_cd: 'LOST' } } }) }));
  assert.ok(ro.indexOf('data-mk=') < 0 && ro.indexOf('탈락') > 0);
});

test('STEPS.tasks: 준비 과제 T1~T6가 단계에 한 번씩 걸린다', function () {
  const all = [];
  pt.STEPS.forEach(function (s) { s.tasks.forEach(function (t) { all.push(t + '@' + s.id); }); });
  assert.deepStrictEqual(all.sort(), ['T1@INST_ANALYSIS', 'T2@INST_ANALYSIS', 'T3@PROFIT', 'T4@PREP_WRITE', 'T5@BOARD_DOC', 'T6@BOARD_DOC']);
});

test('colLabel: 칸 이름, 묶음 칸은 \'묶음 › 칸\'', function () {
  assert.strictEqual(pt.colLabel('FIN_COMMITTEE'), '금리승인');
  assert.strictEqual(pt.colLabel('CONTRACT_AUDIT'), '협약체결품의 › 일상감사');
  assert.strictEqual(pt.colLabel('BOARD_AUDIT'), '이사회 › 일상감사');
  assert.strictEqual(pt.colLabel('ATM'), '사후 관리 › ATM');
  assert.strictEqual(pt.colLabel('NOPE'), 'NOPE');
});

// ── 단계 상태 ──
test('stepState: 담당자 지정은 건 상태를 따른다', function () {
  const s = pt.STEPS[0];
  assert.deepStrictEqual(pt.stepState(s, view('CONFIRMED'), row(), MARKS), { glyph: '', text: '할 일', cnt: '', closed: false });
  assert.deepStrictEqual(pt.stepState(s, view('OPEN_PENDING'), row(), MARKS), { glyph: 'prog', text: '승인 대기', cnt: '', closed: false });
  assert.strictEqual(pt.stepState(s, view('IN_PROGRESS'), row(), MARKS).closed, true);
  assert.strictEqual(pt.stepState(s, view('WRITING'), row(), MARKS).glyph, 'done');
  assert.strictEqual(pt.stepState(s, view('CANCELLED'), row(), MARKS).closed, false);
});

test('stepState: 과제 단계는 과제 상태, 손 칸은 표의 값, 묶음은 개수', function () {
  const v = view('IN_PROGRESS');
  const st = function (id) { return pt.stepState(pt.STEPS[idxOf(id)], v, row(), MARKS); };
  assert.deepStrictEqual(st('INST_ANALYSIS'), { glyph: 'prog', text: '할 일', cnt: '완료 1/2', closed: false });   // T1 완료·T2 할 일
  assert.strictEqual(st('PROFIT').closed, false);
  assert.deepStrictEqual(st('FIN_COMMITTEE'), { glyph: 'prog', text: '진행', cnt: '', closed: false });
  assert.deepStrictEqual(st('BIZ_COMMITTEE'), { glyph: '', text: '시작 전', cnt: '', closed: false });
  assert.deepStrictEqual(st('BOARD_DOC'), { glyph: 'prog', text: '완료 1/5', cnt: '완료 1/5', closed: false });
  assert.strictEqual(st('NOTICE_CHECK').text, '공고 확인, 확인 완료');
  // 과제가 아직 없으면(담당자 지정 전) 자동 칸은 표의 값
  assert.strictEqual(pt.stepState(pt.STEPS[idxOf('INST_ANALYSIS')], view('CONFIRMED'), row(), MARKS).glyph, 'done');
  // 제안서 작성 구간 4단계(12-07): 완료 조건 사실(view.prep4)이 없으면 아직 안 끝남
  assert.deepStrictEqual(st('PREP_PLAN'), { glyph: '', text: '할 일', cnt: '완료 0/3', closed: false });
  assert.deepStrictEqual(st('PREP_APPR'), { glyph: '', text: '할 일', cnt: '', closed: false });
});

test('stepState 이사회 한 단계: 자료 과제(T5) + 부서별 4칸, 분모는 늘 5, 발표 대본(T6)은 세지 않는다', function () {
  const s = pt.STEPS[idxOf('BOARD_DOC')];
  const tasks = function (t5, t6) { return TASKS.map(function (t) { return t.task_cd === 'T5' ? Object.assign({}, t, { state: t5 }) : t.task_cd === 'T6' ? Object.assign({}, t, { state: t6 || 'TODO' }) : t; }); };
  const cells = function (a, b, c, d) { return row({ cells: { BOARD_SECRETARIAT: { mark_cd: a }, BOARD_AUDIT: { mark_cd: b }, BOARD_MONITOR: { mark_cd: d || c }, BOARD_COMPLIANCE: { mark_cd: c } } }); };
  const st = function (t5, r, t6) { return pt.stepState(s, view('IN_PROGRESS', { tasks: tasks(t5, t6) }), r, MARKS); };
  const shape = function (x) { return [x.glyph, x.cnt, x.closed]; };
  assert.deepStrictEqual(shape(st('TODO', cells('NONE', 'NONE', 'NONE'))), ['', '완료 0/5', false]);
  assert.deepStrictEqual(shape(st('TODO', cells('NONE', 'NONE', 'NONE'), 'DONE')), ['', '완료 0/5', false], 'T6은 세지 않는다');
  assert.deepStrictEqual(shape(st('DONE', cells('NONE', 'NONE', 'NONE'))), ['prog', '완료 1/5', false], '자료만 확정');
  assert.deepStrictEqual(shape(st('TODO', cells('DONE', 'DONE', 'DONE'))), ['prog', '완료 4/5', false], '부서별 칸만');
  assert.deepStrictEqual(shape(st('TODO', cells('NA', 'NONE', 'NONE'))), ['prog', '완료 0/5', false], '칸을 하나라도 골랐으면 진행');
  assert.deepStrictEqual(shape(st('DONE', cells('DONE', 'NA', 'DONE'))), ['done', '완료 4/5', true]);
  assert.deepStrictEqual(shape(st('DONE', cells('DONE', 'DONE', 'DONE'))), ['done', '완료 5/5', true]);
  assert.deepStrictEqual(shape(st('NOT_APPLICABLE', cells('NA', 'NA', 'NA'))), ['na', '완료 0/5', true]);
  assert.deepStrictEqual(shape(st('NOT_APPLICABLE', cells('DONE', 'NA', 'NA'))), ['done', '완료 1/5', true]);
  // 과제가 아직 없으면(담당자 지정 전) T5는 0, 분모는 5 그대로
  assert.deepStrictEqual(shape(pt.stepState(s, view('CONFIRMED'), cells('DONE', 'DONE', 'DONE'), MARKS)), ['prog', '완료 4/5', false]);
});

test('사후 관리 한 단계: ATM·KB카드·전산구축·VIP 지정·금리승인 5칸, 완료 n/5', function () {
  const i = idxOf('AFTER_CARE'), s = pt.STEPS[i];
  assert.deepStrictEqual([s.kind, s.ph, s.label], ['group', 'agree', '사후 관리']);
  assert.deepStrictEqual(s.subs.map(function (x) { return [x.cd, x.label]; }), [['ATM', 'ATM'], ['KB_CARD', 'KB카드'], ['IT_BUILD', '전산구축'], ['VIP', 'VIP 지정'], ['RATE_APPROVAL', '적용 금리 확인']]);
  const st = function (marks) {
    const cells = {};
    s.subs.forEach(function (x, k) { if (marks[k]) cells[x.cd] = { mark_cd: marks[k] }; });
    const o = pt.stepState(s, view('IN_PROGRESS'), row({ cells: cells }), MARKS);
    return [o.glyph, o.cnt, o.closed];
  };
  assert.deepStrictEqual(st([]), ['', '완료 0/5', false]);
  assert.deepStrictEqual(st(['DONE', 'IN_PROGRESS']), ['prog', '완료 1/5', false]);
  assert.deepStrictEqual(st(['DONE', 'DONE', 'DONE', 'DONE', 'NA']), ['done', '완료 4/5', true]);
  assert.deepStrictEqual(st(['NA', 'NA', 'NA', 'NA', 'NA']), ['na', '완료 0/5', true]);
  assert.strictEqual(pt.condText(s, view('IN_PROGRESS')), pt.T.cond.group(5));
  const h = pt.bodyHtml(model(view('IN_PROGRESS'), i));
  assert.strictEqual((h.match(/<li data-col="/g) || []).length, 5);
  assert.strictEqual((h.match(/data-act="mark"/g) || []).length, 20);
  assert.ok(/aria-label="사후 관리 › VIP 지정 상태"/.test(h));
  assert.ok(/협약 및 사후 관리 · 4 \/ 5/.test(h));
  assert.ok(/\.ts-name \{[^}]*text-wrap:balance;/.test(HTML), '긴 단계 이름은 고르게 끊는다');
});

test('defaultIdx: 처음 만나는 안 끝난 단계(입찰공고확인은 건너뜀), 취소 건은 첫 단계', function () {
  assert.strictEqual(pt.defaultIdx(view('CONFIRMED'), row(), MARKS), 0);
  assert.strictEqual(pt.STEPS[pt.defaultIdx(view('IN_PROGRESS'), row(), MARKS)].id, 'INST_ANALYSIS');
  const allDone = TASKS.map(function (t) { return Object.assign({}, t, { state: 'DONE' }); });
  assert.strictEqual(pt.STEPS[pt.defaultIdx(view('IN_PROGRESS', { tasks: allDone }), row(), MARKS)].id, 'FIN_COMMITTEE');
  assert.strictEqual(pt.defaultIdx(view('CANCELLED'), row(), MARKS), 0);
  assert.strictEqual(pt.defaultIdx(view('IN_PROGRESS'), null, MARKS) >= 0, true, '표의 줄이 없어도 죽지 않는다');
});

test('phaseModel·phaseEntryIdx: 구간 숫자와 구간 단추가 데려갈 단계', function () {
  const v = view('IN_PROGRESS');
  const pm = pt.phaseModel(v, row(), MARKS, idxOf('FIN_COMMITTEE'));
  assert.deepStrictEqual(pm.map(function (p) { return [p.key, p.no, p.done, p.total, p.current]; }),
    [['bid', 1, 2, 7, true], ['prep', 2, 0, 4, false], ['agree', 3, 0, 5, false]]);   // bid 7단계, 끝난 것 = 담당자 지정·입찰공고확인
  assert.strictEqual(pt.STEPS[pt.phaseEntryIdx('agree', v, row(), MARKS)].id, 'RESULT');
  assert.strictEqual(pt.STEPS[pt.phaseEntryIdx('bid', v, row(), MARKS)].id, 'INST_ANALYSIS');
  assert.strictEqual(pt.STEPS[pt.phaseEntryIdx('prep', v, row(), MARKS)].id, 'PREP_PLAN');
  const r = row({ cells: { RESULT: { mark_cd: 'WON' } } });
  assert.strictEqual(pt.STEPS[pt.phaseEntryIdx('agree', v, r, MARKS)].id, 'PRIORITY_NEGO');
  const old = row({ cells: { RESULT: { mark_cd: 'DONE' } } });
  assert.strictEqual(pt.STEPS[pt.phaseEntryIdx('agree', v, old, MARKS)].id, 'RESULT', '옛 완료 값은 끝난 것으로 치지 않는다(다시 고르기)');
  const h = pt.phasesHtml(pm);
  assert.ok(/role="group" aria-label="진행 구간"/.test(h));
  assert.strictEqual((h.match(/data-act="ts-phase"/g) || []).length, 3);
  assert.ok(/data-ph="bid" aria-pressed="true"/.test(h) && /data-ph="prep" aria-pressed="false"/.test(h));
});

test('stepsModel·stepsHtml: 지금 구간의 단계만, 번호는 그 주제 안 순번(안 A), 탭 정지는 지금 단계 하나', function () {
  const v = view('IN_PROGRESS');
  const m = pt.stepsModel(v, row(), MARKS, idxOf('AGREE_LEGAL'));
  assert.deepStrictEqual(m.map(function (x) { return x.label; }), ['결과발표', '우선협상', '협약서', '사후 관리', '협약식']);
  assert.deepStrictEqual(m.map(function (x) { return x.no; }), [1, 2, 3, 4, 5]);
  const h = pt.stepsHtml(m);
  assert.strictEqual((h.match(/tabindex="0"/g) || []).length, 1);
  assert.strictEqual((h.match(/aria-current="step"/g) || []).length, 1);
  assert.ok(h.includes('data-i="' + idxOf('AGREE_LEGAL') + '" tabindex="0" aria-current="step"'));
  const first = pt.stepsHtml(pt.stepsModel(v, row(), MARKS, 0));
  assert.ok(/class="ts-step is-ro" data-i="1"/.test(first), '입찰공고확인은 읽기만');
  const withSr = pt.stepsHtml(m.map(function (x) { return Object.assign({}, x, { sr: '확인 필요' }); }));
  assert.ok(withSr.indexOf('<span class="sr-only">, ') < 0, '덧말은 쉼표가 아니라 앞 공백 + 괄호');
  assert.ok(withSr.indexOf('<span class="sr-only"> (확인 필요)</span>') > 0, '덧말 괄호 하나');
});

test('stepKey: 같은 구간 안에서만 움직인다', function () {
  const a = pt.phaseIdxs('agree');
  assert.strictEqual(pt.stepKey(a[0], 'ArrowUp'), a[0]);
  assert.strictEqual(pt.stepKey(a[0], 'ArrowDown'), a[1]);
  assert.strictEqual(pt.stepKey(a[1], 'End'), a[a.length - 1]);
  assert.strictEqual(pt.stepKey(a[a.length - 1], 'ArrowDown'), a[a.length - 1]);
  assert.strictEqual(pt.stepKey(a[2], 'Home'), a[0]);
  assert.strictEqual(pt.stepKey(a[0], 'Enter'), null);
});

test('liveText: 기관, 구간 n단계 이름, 상태', function () {
  assert.strictEqual(pt.liveText(view('IN_PROGRESS'), row(), MARKS, idxOf('FIN_COMMITTEE')), '청주시, 제안 사전준비 5단계 금리승인, 진행');
  // 안 A: 두 번째 이후 주제는 그 주제 안 순번으로 낭독한다
  assert.ok(pt.liveText(view('IN_PROGRESS'), row(), MARKS, idxOf('AGREE_LEGAL')).indexOf('협약 및 사후 관리 3단계 협약서') > 0);
  assert.ok(pt.liveText(view('IN_PROGRESS'), row(), MARKS, idxOf('PREP_WRITE')).indexOf('제안서 작성 2단계 제안서 및 서류') > 0);
});

test('안 A 단계 번호: stepNo·phaseSize·stepRef, 위치 줄, 세 주제의 첫 단계가 모두 1이어도 목록·구간 탭이 구분된다', function () {
  assert.deepStrictEqual(['START', 'PREP_PLAN', 'RESULT'].map(function (id) { return pt.stepNo(idxOf(id)); }), [1, 1, 1]);
  assert.deepStrictEqual(['bid', 'prep', 'agree'].map(pt.phaseSize), [7, 4, 5]);
  assert.strictEqual(pt.stepNo(idxOf('BOARD_DOC')), 7);
  assert.strictEqual(pt.stepNo(idxOf('CEREMONY')), 5);
  assert.strictEqual(pt.stepRef('PROFIT'), '제안 사전준비 4단계');
  assert.strictEqual(pt.stepRef('PT'), '제안서 작성 4단계');
  assert.strictEqual(pt.stepRef('SUBMIT_DOCS'), '제안서 작성 2단계', '옛 단계 id는 새 단계를 가리킨다');
  assert.strictEqual(pt.stepRef('PROPOSAL_SUBMIT'), '제안서 작성 3단계');
  assert.strictEqual(pt.stepRef('NOPE'), '');
  // 위치 줄: '주제 · 주제 안 순번 / 그 주제 단계 수'
  assert.ok(pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('BOARD_DOC'), {})).indexOf('<div class="ts-pos">제안 사전준비 · 7 / 7</div>') >= 0);
  assert.ok(pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('PREP_PLAN'), {})).indexOf('<div class="ts-pos">제안서 작성 · 1 / 4</div>') >= 0);
  assert.ok(pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('CEREMONY'), {})).indexOf('<div class="ts-pos">협약 및 사후 관리 · 5 / 5</div>') >= 0);
  // 목록은 지금 주제만, 구간 탭 번호는 주제 번호 1·2·3
  const firstNo = ['START', 'PREP_PLAN', 'RESULT'].map(function (id) { return pt.stepsModel(view('IN_PROGRESS'), row(), MARKS, idxOf(id))[0].no; });
  assert.deepStrictEqual(firstNo, [1, 1, 1]);
  const pm = pt.phaseModel(view('IN_PROGRESS'), row(), MARKS, idxOf('RESULT'));
  assert.deepStrictEqual(pm.map(function (p) { return [p.no, p.current]; }), [[1, false], [2, false], [3, true]]);
  assert.strictEqual(pt.STEPS.length, 16);
});

test('안 A 안내 문장: 번호는 주제 이름 + 주제 안 순번(stepRef)', function () {
  assert.ok(pt.T.boardNone.indexOf('제안 사전준비 4단계에서 수익성 분석표(xlsx)') > 0);
  assert.ok(pt.T.profitHint.indexOf('제안 사전준비 7단계 \'이사회 개최 준비 및 결과\'에서 합니다') > 0);
  assert.ok(pt.T.draftFail.indexOf('제안 사전준비 7단계에서 이사회 자료 작성을') > 0);
  assert.ok(pt.T.scNoFile.indexOf('제안 사전준비 2단계 \'입찰공고확인\'') > 0);
});

// ── 체크 권한 ──
test('markGate: 줄 없음·끝난 건·개설 전·담당 아님은 보기만', function () {
  assert.deepStrictEqual(pt.markGate(view('IN_PROGRESS'), row(), 'none'), { can: true, why: '' });
  assert.strictEqual(pt.markGate(view('IN_PROGRESS'), null, 'none').why, pt.T.noRow);
  assert.strictEqual(pt.markGate(view('IN_PROGRESS'), null, 'loading').why, pt.T.rowLoading);
  assert.strictEqual(pt.markGate(view('CONFIRMED'), row(), 'none').why, pb.T.infoPre);
  assert.strictEqual(pt.markGate(view('OPEN_PENDING'), row(), 'none').can, false);
  assert.strictEqual(pt.markGate(view('IN_PROGRESS'), row({ can_check: false }), 'none').why, pb.T.infoNotMine);
  assert.strictEqual(pt.markGate(view('IN_PROGRESS'), row({ ended: true }), 'none').why, pt.T.ended);
  assert.strictEqual(pt.markGate(view('CANCELLED'), row(), 'none').can, false);
});

// ── 본문 ──
test('bodyHtml 손 칸: 상태 단추 4개(눌린 값 하나)·마지막 체크·이전/다음', function () {
  const r = row({ cells: { PRIORITY_NEGO: { mark_cd: 'IN_PROGRESS', marked_on: '2026-11-21', by_name: '1대리', rev_no: 3 } } });
  const h = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('PRIORITY_NEGO'), { row: r }));
  assert.ok(/협약 및 사후 관리 · 2 \/ 5/.test(h));
  assert.ok(/<h3 class="ts-step-title" id="ts-step-title" tabindex="-1">우선협상<\/h3>/.test(h));
  assert.strictEqual((h.match(/data-act="mark" data-col="PRIORITY_NEGO"/g) || []).length, 4);
  assert.strictEqual((h.match(/aria-pressed="true"/g) || []).length, 1);
  assert.ok(/data-mk="IN_PROGRESS" aria-pressed="true"/.test(h));
  assert.ok(/마지막 체크 2026-11-21 1대리/.test(h));
  assert.ok(/data-act="ts-prev">이전: 결과발표</.test(h) && /data-act="ts-next">다음: 협약서</.test(h));
});

test('상태 단추·읽기 전용 글자: 글리프 없는 상태에 빈 자리 span 없음, 단추·글자 min-width 108px 가운데', function () {
  const btns = pt.marksHtml('RESULT', '결과발표', { mark: 'WON', glyph: '', name: '선정' }, MARKS, { can: true });
  assert.ok(btns.indexOf('class="pb-g"') < 0 && btns.indexOf('<span class="pb-g">') < 0, '빈 자리 span 없음');
  assert.ok(/<button[^>]*data-mk="NONE"[^>]*><span>시작 전<\/span><\/button>/.test(btns), '글리프 없는 단추는 글자만');
  assert.ok(/<button[^>]*data-mk="NA"[^>]*><svg class="pb-g na"/.test(btns), '글리프 있는 단추는 그대로');
  assert.ok(/data-mk="NA"[^>]*>[^]*?<span>발표 대기<\/span>/.test(btns) && btns.indexOf('비대상') < 0, '결과발표 NA 단추는 발표 대기');
  assert.strictEqual(pt.cellState({ cells: { RESULT: { mark_cd: 'NA' } } }, 'RESULT', MARKS).name, '발표 대기');
  assert.strictEqual(pt.cellState({ cells: { PT: { mark_cd: 'NA' } } }, 'PT', MARKS).name, '비대상');
  const ro = pt.marksHtml('RESULT', '결과발표', { mark: 'WON', glyph: '', name: '선정' }, MARKS, { can: false });
  assert.strictEqual(ro, '<span class="ts-cell"><span>선정</span></span>');
  assert.ok(SRC.indexOf('<span class="pb-g"></span>') < 0);
  assert.ok(/\.ts-mk \{[^}]*justify-content:center;[^}]*min-width:108px;/.test(HTML));
  assert.ok(/\.ts-cell \{[^}]*justify-content:center;[^}]*min-width:108px;/.test(HTML));
  assert.ok(/\.ts-facts \.ts-cell \{ min-width:0; justify-content:flex-start; \}/.test(HTML), '제안서 단계 dd 안은 퍼지지 않음');
});

test('bodyHtml 손 칸: 체크할 수 없으면 단추 없이 값과 이유만, 저장 중이면 단추가 잠긴다', function () {
  const ro = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('PRIORITY_NEGO'), { row: row({ can_check: false }) }));
  assert.ok(!/data-act="mark"/.test(ro));
  assert.ok(ro.indexOf(pb.T.infoNotMine) >= 0 && /class="ts-cell"/.test(ro));
  const busy = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('PRIORITY_NEGO'), { markBusy: { PRIORITY_NEGO: true } }));
  assert.strictEqual((busy.match(/aria-disabled="true"/g) || []).length, 4);
  assert.ok(busy.indexOf(pt.T.saving) >= 0);
  const none = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('CEREMONY'), { row: null }));
  assert.ok(none.indexOf(pt.T.noRow) >= 0 && !/data-act="mark"/.test(none));
});

test('bodyHtml 협약서(12-11): 협약서 상태 + 1 협약 체결 품의(칸마다 한 줄) + 2 협약 자료(선택), 단계 목록에 협약체결품의 없음', function () {
  assert.strictEqual(idxOf('CONTRACT_APPR'), -1);
  const h = pt.bodyHtml(model(view('IN_PROGRESS', { agree_doc_count: 0 }), idxOf('AGREE_LEGAL'), { agreeFiles: '<div class="pp-files" data-kind="AGREE_DOC"></div>' }));
  assert.ok(h.indexOf('<span>협약 체결 품의</span>') > 0 && h.indexOf('<span>협약 자료<span class="ts-opt">') > 0 && h.indexOf('data-kind="AGREE_DOC"') > 0 && h.indexOf('data-act="wr-sec"') > 0);
  assert.deepStrictEqual(Array.from(h.matchAll(/<li data-col="(CONTRACT_[A-Z]+)"/g), function (m) { return m[1]; }),
    ['CONTRACT_AUDIT', 'CONTRACT_MONITOR', 'CONTRACT_STRATEGY', 'CONTRACT_PROPERTY', 'CONTRACT_LEGAL', 'CONTRACT_BRANCH']);
  assert.strictEqual((h.match(/data-act="mark"/g) || []).length, 28);   // 협약서 칸 4 + 품의 6칸 x 4
  assert.ok(/aria-label="협약체결품의 › 영업점 안내 상태"/.test(h));
  assert.ok(/협약 및 사후 관리 · 3 \/ 5/.test(h));
  const s = pt.STEPS[idxOf('AGREE_LEGAL')], all = {};
  ['CONTRACT_AUDIT', 'CONTRACT_MONITOR', 'CONTRACT_STRATEGY', 'CONTRACT_PROPERTY', 'CONTRACT_LEGAL', 'CONTRACT_BRANCH'].forEach(function (c) { all[c] = { mark_cd: 'DONE' }; });
  assert.strictEqual(pt.stepState(s, view('IN_PROGRESS'), row({ cells: { AGREE_LEGAL: { mark_cd: 'DONE' } } }), MARKS).closed, false, '품의 6칸이 남으면 안 끝남');
  assert.strictEqual(pt.stepState(s, view('IN_PROGRESS'), row({ cells: Object.assign({ AGREE_LEGAL: { mark_cd: 'DONE' } }, all) }), MARKS).closed, true);
});

test('협약식(12-11): 협약 일자·시작 시각·장소 한 행, 완료로 표시한 뒤·권한 없음은 읽기, 서버 키가 없으면 없음', function () {
  const cer = { ceremony: { date: '2027-01-05', start_time: '14:00', place: '본관', base_rev: 1, plan_base_rev: 2 }, ceremony_state: 'ok', can_edit_ceremony: true };
  const v = view('IN_PROGRESS', cer), i = idxOf('CEREMONY');
  const h = pt.bodyHtml(model(v, i));
  assert.ok(['>협약 일자</label>', '>시작 시각</label>', '>장소</label>', 'id="cer-date"', 'id="cer-time"', 'id="cer-place"', 'data-act="cer-save"'].every(function (x) { return h.indexOf(x) > 0; }));
  assert.ok(h.indexOf('class="cer-row"') < h.indexOf('data-col="CEREMONY"'), '상태 단추보다 위');
  const done = pt.bodyHtml(model(v, i, { row: row({ cells: { CEREMONY: { mark_cd: 'DONE' } } }) }));
  assert.ok(done.indexOf('id="cer-date"') < 0 && done.indexOf('2027-01-05') > 0);
  assert.ok(pt.bodyHtml(model(view('IN_PROGRESS', Object.assign({}, cer, { can_edit_ceremony: false })), i)).indexOf('id="cer-date"') < 0);
  assert.strictEqual(pt.ceremonyHtml(view('IN_PROGRESS'), {}, false), '');
  const info = pt.cerInfoOf(v);
  assert.deepStrictEqual(pt.cerSaveBody(info, { date: '2027-01-05', time: '15:00', place: '본관' }).body, { base_rev: 1, start_time: '15:00', place: '본관' });
  assert.deepStrictEqual(pt.cerSaveBody(info, { date: '2027-01-06', time: '', place: '' }).body, { base_rev: 1, start_time: '', place: '', plan_base_rev: 2, plan_date: '2027-01-06' });
  assert.deepStrictEqual(pt.cerSaveBody(info, { date: '', time: '', place: '' }), { err: '협약 일자를 고르세요.', focus: '#cer-date' });
  assert.strictEqual(pt.cerErrText(409, 'CASE_CLOSED'), pt.CER.closed);
  assert.ok(prep.BOARD_DRAFT_IDS.indexOf('cer-place') >= 0 && prep.BOARD_DRAFT_IDS.indexOf('cer-time-h') >= 0 && prep.BOARD_DRAFT_IDS.indexOf('cer-time-m') >= 0);
  assert.ok(h.indexOf('type="time"') < 0 && h.indexOf('<option value="14" selected>14</option>') > 0 && h.indexOf('aria-label="시작 시각 시"') > 0, '협약식 시각도 24시 시·분 select');
  assert.ok(/ui\('prep_detail', 'ceremony_save'\)/.test(PREP_SRC));
});

test('협약식(12-14): 탈락 마무리면 일자·시각·장소·저장이 비활성, 마무리가 아니면 기존대로, 409 LOST_FINISHED 문구', function () {
  const cer = { ceremony: { date: '2027-01-05', start_time: '14:00', place: '본관', base_rev: 1, plan_base_rev: 2 }, ceremony_state: 'ok', can_edit_ceremony: true };
  const i = idxOf('CEREMONY');
  const fin = pt.bodyHtml(model(view('IN_PROGRESS', Object.assign({ lost_finish: { finished: true }, lost_finish_cols: ['CEREMONY'] }, cer)), i));
  ['cer-date', 'cer-time-h', 'cer-time-m', 'cer-place', 'cer-save'].forEach(function (id) {
    assert.ok(new RegExp('id="' + id + '"[^>]*disabled aria-disabled="true"').test(fin), id);
  });
  assert.ok(fin.indexOf('2027-01-05') > 0 && fin.indexOf('title="탈락으로 마침"') > 0);
  const open = pt.bodyHtml(model(view('IN_PROGRESS', Object.assign({ lost_finish: { finished: false }, lost_finish_cols: ['CEREMONY'] }, cer)), i));
  assert.ok(open.indexOf('id="cer-date"') > 0 && !/id="cer-date"[^>]*disabled/.test(open));
  assert.strictEqual(pt.cerErrText(409, 'LOST_FINISHED'), pt.CER.lostFin);
  assert.ok(/pt\.finCell\(v, 'CEREMONY'\)/.test(PREP_SRC));
});

test('기관 상세 머리 띠(12-11): origin_cd WATCH면 관심 기관, 아니면 목표 기관', function () {
  assert.ok(prep.bandHtml({ origin_cd: 'WATCH' }).indexOf('class="gw-band watch"') > 0 && prep.bandHtml({ origin_cd: 'WATCH' }).indexOf('관심 기관') > 0);
  assert.ok(prep.bandHtml({ origin_cd: 'GOAL' }).indexOf('목표 기관') > 0 && prep.bandHtml({}).indexOf('gw-band goal') > 0);
  assert.ok(/\.gw-band\.watch \{ background:color-mix\(in srgb, var\(--bk-kb\) 24%, var\(--panel\)\)/.test(HTML));
});

test('제안서 및 서류(12-11): 두 구획이 접기/펼치기, 접어도 본문은 hidden으로 남는다', function () {
  const i = idxOf('PREP_WRITE');
  const open = pt.bodyHtml(model(view('IN_PROGRESS'), i));
  assert.strictEqual((open.match(/data-act="wr-sec"[^>]*aria-expanded="true"/g) || []).length, 2);
  const shut = pt.bodyHtml(model(view('IN_PROGRESS'), i, { wrShut: { wrfinal: true } }));
  assert.ok(shut.indexOf('id="ts-acc-b-wrfinal" hidden') > 0 && shut.indexOf('>제안서 확정본</h4>') > 0 && shut.indexOf('id="ts-acc-b-wrdocs" hidden') < 0);
});

test('bodyHtml 담당자 지정: 확정 단계면 [개설 신청], 승인 대기면 대기 안내, 뒤에는 담당 이름', function () {
  const c = pt.bodyHtml(model(view('CONFIRMED', { viewer: { can_request_open: true } }), 0));
  assert.ok(/data-act="open-request-open"/.test(c) && c.indexOf(pt.T.startHint) >= 0);
  assert.ok(/data-act="ts-prev" disabled>이전 단계 없음</.test(c));
  const p = pt.bodyHtml(model(view('OPEN_PENDING', { open_request: { req_id: 7, status: 'PENDING' }, viewer: { can_withdraw_open: true } }), 0));
  assert.ok(p.indexOf(prep.T.openPending) >= 0 && /data-act="withdraw" data-req="7"/.test(p));
  const d = pt.bodyHtml(model(view('IN_PROGRESS'), 0));
  assert.ok(d.indexOf(pt.T.startDone) >= 0 && />담당 1명<\/h4><ul class="ts-people"><li><b>1대리<\/b>/.test(d));
  assert.ok(!/open-request-open/.test(d));
  // 결재 없는 시작(can_start_prep): [담당자 지정], 옛 [개설 신청] 단추는 없다
  const s = pt.bodyHtml(model(view('CONFIRMED', { viewer: { can_start_prep: true, can_request_open: false } }), 0));
  assert.ok(/data-act="prep-start-open"/.test(s) && !/open-request-open/.test(s) && s.indexOf(pt.T.startHint) >= 0);
  // 스위치 켬({can_start_prep:false, can_request_open:true}): 옛 [개설 신청]과 옛 과제 자리 문구
  const sw = pt.bodyHtml(model(view('CONFIRMED', { viewer: { can_start_prep: false, can_request_open: true } }), 0));
  assert.ok(/data-act="open-request-open"/.test(sw) && !/prep-start-open/.test(sw));
});

test('bodyHtml 과제 단계: 그 단계에 걸린 과제만, 체크 단추는 prep.js 동작 이름 그대로', function () {
  const h = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('INST_ANALYSIS')));
  assert.strictEqual((h.match(/<li class="pp-task/g) || []).length, 2);
  assert.ok(/data-act="uncheck" data-task="T1"/.test(h) && /data-act="check" data-task="T2"/.test(h));
  assert.ok(!/data-task="T3"/.test(h));
  const p = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('PROFIT'), { attach: [] }));
  assert.ok(/data-task="T3"/.test(p) && /data-act="upload"/.test(p), '수익성 분석표 파일 칸');
  const ro = pt.bodyHtml(model(view('IN_PROGRESS', { viewer: { is_assignee: false } }), idxOf('INST_ANALYSIS')));
  assert.ok(ro.indexOf(prep.T.roText) < 0);   // 읽기 전용 문장은 본문이 아니라 상단 띠(NEXT 176 2차)
  const pre = pt.bodyHtml(model(view('CONFIRMED'), idxOf('PROFIT')));
  assert.ok(pre.indexOf(prep.T.tasksLater) < 0 && !/pp-task/.test(pre));
});

test('bodyHtml 제안서 및 서류(PREP_WRITE): 제안서 확정본 표 + 제출서류 목록, 손 체크 절·옛 T4 준비 과제 카드는 없다(12-07)', function () {
  const h = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('PREP_WRITE')));
  assert.ok(!/data-act="mark"/.test(h) && h.indexOf('>완료 체크</h4>') < 0, '완료 체크 손 칸·절 없음');
  assert.ok(!/data-task="T4"/.test(h) && !/pp-tasks/.test(h) && h.indexOf('RFP 붙임서류') < 0, '옛 카드 없음');
  assert.ok(h.indexOf('class="ts-sec sd" data-step="SUBMIT_DOCS"') > 0 && h.indexOf('>제출서류 목록</h4>') > h.indexOf('>제안서 확정본</h4>'), '확정본 표 다음에 제출서류 목록');
  assert.ok(h.indexOf('제출서류 목록을 불러오는 중…') > 0, 'm.submitDocs가 없으면 불러오는 중');
  assert.ok(h.indexOf('data-act="sd-gomark"') < 0 && h.indexOf('완료 표시는 담당 영업이 합니다.') < 0);
  const pre = pt.bodyHtml(model(view('CONFIRMED'), idxOf('PREP_WRITE')));
  assert.ok(pre.indexOf(pt.T.sd.later) < 0 && pre.indexOf('불러오는 중') < 0, '담당자 지정 전에는 목록을 받지 않는다(안내는 상단 띠)');
});

// ── 제출서류 단계 순수 렌더러(design-reviewer 2026-12-03_0018_a90671f8) — 서버 PrepSubmitDocService.list() 응답 모양 그대로 ──
function sdItem(o) {
  return Object.assign({ item_id: 1, position: 1, name: '사업자등록증', kind_cd: 'REQ', na_reason_cd: null, na_reason_name: null, copies: null, copies_text: '각 1부', form_note: null, group_name: null,
    memo: null, src_cd: 'MANUAL', src_attach_id: null, src_page: null, src_line: null, src_run_id: null, rev_no: 1, status: 'MISSING', checked: false, unused: false }, o || {});
}
function sdList(o) {
  const items = (o && o.items) || [sdItem()];
  const unused = (o && o.unused_items) || [];
  const req = items.filter(function (i) { return i.kind_cd === 'REQ'; });
  return Object.assign({ bid_case_id: 'B1', can_edit: true, edit_block: null, items: items, unused_items: unused,
    summary: { listed: items.length, unused_total: unused.length, req_total: req.length, req_ready: req.filter(function (i) { return i.status === 'READY'; }).length,
      opt_total: items.filter(function (i) { return i.kind_cd === 'OPT'; }).length, opt_ready: 0, na_total: items.filter(function (i) { return i.kind_cd === 'NA'; }).length, all_ready: false },
    limits: { max_items: 50, items_left: 50 - items.length, max_rows: 100, rows_left: 100 - items.length - unused.length },
    na_reasons: [{ code: '01', name: '제출 예외' }, { code: '02', name: '자료 없음' }],
    import: { base_run_id: 0, last_run: null, notice_count: 0, new_notice: false, auto_ready: false, reason_now: 'NO_NOTICE', notes: [], source_files: {} } }, o || {});
}
function sdState(d, o) { return Object.assign({ state: 'ok', status: 0, d: d, open: {}, src: null, line: '', lineErr: false, importing: false, busy: {}, openItem: 0, unusedOpen: false }, o || {}); }
function sdDom(html) { return html.replace(/<svg[^>]*>.*?<\/svg>/g, ''); }
function sdQ(html) { return html.replace(/&#39;/g, '\''); }   // esc()는 작은따옴표를 &#39;로 바꾼다 — 문장 비교용
const SD_CTX = { marked: 'NONE', ended: false };
function sdImported() {   // 공고에서 가져온 2묶음(제안서·발표 당일 제출) + 미사용 1건
  const f = "정정공고 <b>.pdf";
  const items = [
    sdItem({ item_id: 11, position: 1, name: '사업자등록증', group_name: '제안서', src_cd: 'EXTRACT', src_attach_id: 7, src_page: 3, src_run_id: 5, status: 'READY', checked: true }),
    sdItem({ item_id: 12, position: 2, name: '제안서 본문', group_name: '제안서', src_cd: 'EXTRACT', src_attach_id: 7, src_page: 3, src_run_id: 5, memo: '대리인 접수 시', form_note: '[서식 4]' }),
    sdItem({ item_id: 13, position: 4, name: '발표자료', group_name: '발표 당일 제출', src_cd: 'EXTRACT', src_attach_id: 7, src_run_id: 5, kind_cd: 'OPT' }),
    sdItem({ item_id: 14, position: 5, name: '위임장', group_name: '발표 당일 제출', src_cd: 'MANUAL', kind_cd: 'NA', na_reason_cd: '01', na_reason_name: '제출 예외' }),
  ];
  const unused = [sdItem({ item_id: 15, position: 3, name: '정량 증빙', group_name: '제안서', src_cd: 'EXTRACT', src_attach_id: 7, src_run_id: 5, unused: true })];
  return sdList({ items: items, unused_items: unused, import: { base_run_id: 5, last_run: { run_id: 5, run_at: '2026-12-01T10:00:00', result: 'OK', attach_id: 7, added: 5, skipped_same: 2, skipped_limit: 0 },
    notice_count: 1, new_notice: false, auto_ready: false, reason_now: null, notes: [{ kind: 'CAUTION', text: '사본 제출시 <원본대조필>' }, { kind: 'REF', text: '기타 제안요청서에서 요구하는 서류' }], source_files: { 7: f } } });
}

test('submitDocsHtml 불러오는 중·실패: 머리 줄과 한 줄 안내만(빈 표 아님)', function () {
  const load = pt.submitDocsHtml({ state: 'loading' }, SD_CTX);
  assert.ok(load.indexOf('제출서류 목록을 불러오는 중…') > 0 && load.indexOf('<table') < 0 && load.indexOf('data-act="sd-') < 0);
  assert.ok(pt.submitDocsHtml({ state: 'err', status: 0 }, SD_CTX).indexOf('서버에 연결되지 않았습니다. 잠시 뒤 이 단계를 다시 여세요.') > 0);
  assert.ok(pt.submitDocsHtml({ state: 'err', status: 404 }, SD_CTX).indexOf('이 건의 제출서류 목록을 볼 권한이 없습니다.') > 0);
  assert.ok(pt.submitDocsHtml({ state: 'err', status: 403 }, SD_CTX).indexOf('볼 권한이 없습니다') > 0);
});

test('submitDocsHtml 빈 화면: 서버 사유 코드(NO_NOTICE·PII_UNCHECKED·NO_TEXT_PDF·NO_SECTION·READ_FAILED)별 담당·보기만 문장, 빈 표 한 줄', function () {
  const empty = function (imp, over) { return sdList(Object.assign({ items: [], import: Object.assign({ base_run_id: 0, last_run: null, notice_count: 0, new_notice: false, auto_ready: false, reason_now: null, notes: [], source_files: {} }, imp) }, over || {})); };
  const file = { 9: '중랑구 금고지정 공고.pdf' };
  const run = function (result) { return { run_id: 3, run_at: '2026-12-02T09:00:00', result: result, attach_id: 9, added: 0, skipped_same: 0, skipped_limit: 0 }; };
  const edit = function (imp) { return pt.submitDocsHtml(sdState(empty(imp)), SD_CTX); };
  const view = function (imp) { return pt.submitDocsHtml(sdState(empty(imp, { can_edit: false, edit_block: 'NOT_ASSIGNEE' })), SD_CTX); };
  const cases = [
    [{ reason_now: 'NO_NOTICE' }, '', '아직 제출서류 목록이 없습니다.</span>'],
    [{ last_run: run('PII_UNCHECKED'), notice_count: 1, source_files: file, base_run_id: 3 }, '은 아직 개인정보 검사를 지나지 않아 읽지 않았습니다. 검사가 끝난 파일이면 [AI-서류 목록 확인하기]를 다시 누르고, 검사하지 못한 파일이면 hwpx·docx·글자 있는 pdf로 다시 올리세요', '공고 파일의 개인정보 검사가 끝나면 담당 영업이 목록을 만듭니다'],
    [{ last_run: run('NO_TEXT_PDF'), notice_count: 1, source_files: file, base_run_id: 3 }, '글자를 꺼낼 수 없습니다(스캔본이거나', '공고 파일을 읽을 수 없어 담당 영업이 직접 적습니다'],
    [{ last_run: run('NO_SECTION'), notice_count: 1, source_files: file, base_run_id: 3 }, '\'제출서류\'나 \'구비서류\' 제목을 찾지 못했습니다', '공고 파일을 읽을 수 없어 담당 영업이 직접 적습니다'],
    [{ last_run: run('READ_FAILED'), notice_count: 1, source_files: file, base_run_id: 3 }, '을 읽지 못했습니다. 시간이 오래 걸려 끊긴 것일 수 있으니 잠시 뒤 [AI-서류 목록 확인하기]를 다시 눌러 보세요. 그래도 되지 않으면 같은 공고의 hwpx·docx·pdf 파일을', '공고 파일을 읽을 수 없어 담당 영업이 직접 적습니다'],
  ];
  cases.forEach(function (c) {
    const e = sdQ(edit(c[0])), v = sdQ(view(c[0]));
    // 12-14: 못 가져온 사유는 상단 띠(.gd-band.is-warn), 빈 줄에는 사실 한 문장만
    assert.ok(c[1] ? e.indexOf('class="gd-band is-warn"') > 0 && e.indexOf(c[1]) > 0 && e.indexOf('제출서류 목록을 확인하지 못했습니다.</span>') > 0 : e.indexOf('class="gd-band') < 0 && e.indexOf('제출서류 목록이 없습니다.</span>') > 0, '사유 띠 또는(공고 없음) 띠 없음');
    assert.ok(e.indexOf('tb-empty-note') < 0 && v.indexOf('tb-empty-note') < 0);
    assert.ok(v.indexOf(c[2]) > 0 && v.indexOf('data-act="sd-import"') < 0 && v.indexOf('data-act="sd-add"') < 0 && v.indexOf('data-act="sd-row-add"') < 0, c[2]);
    assert.ok(/<tr class="tb-empty"><td colspan="5"><span class="tb-empty-in"><span class="tb-empty-t">[^<]+<\/span><\/span><\/td><\/tr>/.test(e), '빈 줄 한 줄(colspan 5)');
    assert.ok(e.indexOf('data-act="sd-import"') > 0 && e.indexOf('data-act="sd-add"') > 0 && e.indexOf('class="sd-sum') < 0 && e.indexOf('id="sd-hint"') < 0, '담당: 단추 둘, 요약·안내 없음');
  });
  assert.ok(edit(cases[1][0]).indexOf('중랑구 금고지정 공고.pdf') > 0, '파일 이름이 문장에 들어간다');
  // qa P3-2(12-14): 담당이 못 읽은 실패는 캡션도 '비어 있음'이 아니고, 띠 → 표 순서. 보기 전용은 띠 제목·줄 문구가 같은 '아직 없음'
  const ef = edit(cases[2][0]);
  assert.ok(ef.indexOf('<caption class="sr-only">제출서류 목록 (확인하지 못함)</caption>') > 0 && ef.indexOf('(비어 있음)') < 0 && ef.indexOf('class="gd-band is-warn"') < ef.indexOf('<table class="ad-table sd-tbl">'));
  const vf = sdQ(view(cases[1][0]));
  assert.ok(vf.indexOf('<b>제출서류 목록이 아직 없습니다</b>') > 0 && vf.indexOf('아직 제출서류 목록이 없습니다.</span>') > 0 && vf.indexOf('읽지 못했습니다') < 0, '보기 전용은 엇갈리는 말 없음');
  assert.ok(pt.T.sd.cantImport('NO_NOTICE').indexOf('\'입찰공고확인\' 단계에서') > 0 && !/\d\s*단계/.test(pt.T.sd.cantImport('NO_NOTICE')), '단계는 번호가 아니라 이름으로(막힌 단추 상태 줄)');
  assert.ok(pt.T.sd.cantImport(null).indexOf('결재가 진행 중') > 0, '공고가 있는데 막힌 건(결재 잠금 등)은 다른 문장');
  // 사유 없이 공고만 있고 목록이 비었음 → 본문 안내 줄 없이 빈 행 + [AI-서류 목록 확인하기](이름은 늘 같다)
  const have = edit({ notice_count: 1, source_files: file, auto_ready: false });
  assert.ok(have.indexOf('tb-empty-note') < 0 && have.indexOf('>AI-서류 목록 확인하기</button>') > 0 && have.indexOf('가져오') < 0);
  assert.ok(view({ notice_count: 1, source_files: file }).indexOf('아직 제출서류 목록이 없습니다.</span>') > 0);
  assert.ok(edit({ last_run: run('NO_SECTION'), notice_count: 1, source_files: file, base_run_id: 3 }).indexOf('>AI-서류 목록 확인하기</button>') > 0, '실패한 적 있어도 같은 이름');
  // can_import false: 단추는 aria-disabled(이유는 누를 때 상태 줄에), 본문에 이유 줄 없음(12-12)
  const nf = edit({ can_import: false, notice_count: 0 });
  assert.ok(/data-act="sd-import" aria-disabled="true">AI-서류 목록 확인하기</.test(nf) && nf.indexOf('sd-ihint') < 0 && nf.indexOf('불러올 수 없습니다') < 0);
  assert.ok(edit({ can_import: true, notice_count: 1, source_files: file }).indexOf('data-act="sd-import" aria-disabled') < 0, '불러올 수 있으면 막지 않는다');
});

test('submitDocsHtml 목록(묶음 있음): 묶음 상자·n/m·출처·원문 단추·표 5열·접근성, 서버 글은 모두 이스케이프', function () {
  const h = pt.submitDocsHtml(sdState(sdImported()), SD_CTX);
  assert.ok(/<section class="sd-grp" aria-labelledby="sd-g1-h" data-grp="1">/.test(h) && /<section class="sd-grp" aria-labelledby="sd-g2-h" data-grp="2">/.test(h), '묶음 상자 둘(제안서·발표 당일 제출)');
  assert.ok(/<h5 class="sd-grp-h" id="sd-g1-h">제안서<\/h5>/.test(h) && /<h5 class="sd-grp-h" id="sd-g2-h">발표 당일 제출<\/h5>/.test(h));
  const dom = sdDom(h);
  assert.ok(dom.indexOf('<span class="sd-gsum">필수 <b>2</b>개 중 <b>1</b>개</span>') > 0, '묶음 제목 옆 필수 m개 중 n개');
  assert.ok(dom.indexOf('필수 <b>2</b>개 중 <b>1</b>개 준비됨') > 0, '머리 요약은 모든 묶음의 필수를 합친다(2/1이 아니라 합계)');
  assert.ok(/<caption class="sr-only">제안서 묶음 서류 \(필수 2개 중 1개 준비됨\)<\/caption>/.test(h));
  assert.ok(h.indexOf('필수 서류 없음') > 0, '필수가 없는 묶음');
  assert.strictEqual((h.match(/<th scope="col">/g) || []).length, 15, '표 셋(묶음 둘 + 미사용) × 머리 5열');
  assert.ok(h.indexOf('동작') < 0, '동작 칸 없음');
  // 묶음 상자 안: 서류 이름은 행 머리, 체크칸 접근 이름
  assert.ok(/<th scope="row">사업자등록증(<span class="sd-meta">|<\/th>)/.test(h), '이름 옆 안내 글 없음(12-11)');
  assert.ok(h.indexOf('aria-label="사업자등록증 준비됨"') > 0 && /data-act="sd-check" data-item="11" checked/.test(h));
  assert.ok(h.indexOf('<span>비고: 대리인 접수 시</span><span>서식: [서식 4]</span>') > 0, '보조 줄은 비고 → 서식 → 직접 추가 순서');
  assert.ok(h.indexOf('<span>직접 추가</span>') > 0, '가져오기가 있는 목록에서 손으로 더한 줄에는 표시');
  assert.ok(sdQ(h).indexOf('출처: 공고 파일 \'정정공고 &lt;b&gt;.pdf\', 제출서류 표 \'제안서\' 칸 (p.3)') > 0, '출처는 묶음마다 한 번, pdf면 쪽');
  assert.ok(h.indexOf('해당 없음 · 제출 예외') > 0 && h.indexOf('<span aria-hidden="true">—</span><span class="sr-only"> (해당 없음이라 체크하지 않음)</span>') > 0, '해당 없음 줄은 체크칸 없이 —');
  // 이스케이프: 공고에서 온 글(파일 이름·주의 문구)에 태그가 그대로 들어가지 않는다
  assert.ok(h.indexOf('정정공고 <b>') < 0 && h.indexOf('<원본대조필>') < 0 && h.indexOf('&lt;원본대조필&gt;') > 0);
  // ③ 가져오기 상태 · ⑤ 주의 문구 · ⑥ 안내 · ⑩ 참조 안내
  assert.ok(sdQ(h).indexOf('12-01에 공고 파일 \'정정공고 &lt;b&gt;.pdf\'에서 불러온 서류 4개가 목록에 있습니다. 묶음 2개로 나눴습니다. 이름이 같은 2개는 건너뛰었습니다.') > 0);
  assert.ok(h.indexOf('<p class="sd-box"><b>공고문 주의 문구</b><q>사본 제출시 &lt;원본대조필&gt;</q></p>') > 0);
  assert.ok(h.indexOf('id="sd-hint"') < 0 && h.indexOf('aria-describedby="sd-hint"') < 0 && h.indexOf('두 번') < 0, '누르는 법 안내 문구는 두지 않는다(12-11)');
  assert.ok(h.indexOf('<div class="sd-box is-ref"><b>공고문 안내</b>(서류로 넣지 않음) <q>기타 제안요청서에서 요구하는 서류</q><p>공고문이 다른 문서에서 정하는 서류가 있다고 적고 있습니다. 그 문서를 보고 필요한 서류를 [서류 추가]로 적으세요.</p></div>') > 0);
  assert.ok(h.indexOf('이 화면에는 파일을 올리지 않습니다.') > 0);
  // 원문 단추: 처음에는 접힘(원문 줄은 눌렀을 때 받는다), aria-expanded
  assert.ok(/<button type="button" class="sd-orig-btn" data-act="sd-orig" data-grp="1" aria-expanded="false"><span>원문 보기<\/span>/.test(h));
  assert.ok(h.indexOf('data-act="sd-import">AI-서류 목록 확인하기</button>') > 0 && h.indexOf('다시 가져오기') < 0, '머리 단추 이름은 늘 같다');
  const rd = sdImported(); rd.import.cand_status = 'READY'; rd.import.cand_count = 7;
  assert.ok(pt.submitDocsHtml(sdState(rd), SD_CTX).indexOf('id="sd-ready"') < 0 && pt.submitDocsHtml(sdState(rd), SD_CTX).indexOf('찾아 두었습니다') < 0, '본문에 후보 안내 줄을 두지 않는다(12-12)');
});

test('submitDocsHtml 원문 보기: 서버 원문 줄을 묶음·서류 번호에 맞춰 보인다(불러오는 중·실패·펼침)', function () {
  const d = sdImported();
  const lines = [{ seq: 1, line_no: 3, page: 3, role: 'GROUP', text: '제안서', item_id: null }, { seq: 2, line_no: 4, page: 3, role: 'ITEM', text: '○ 사업자등록증 각 1부', item_id: 11 },
    { seq: 3, line_no: 5, page: 3, role: 'ITEM', text: '○ <script>x</script> 제안서 본문', item_id: 12 }, { seq: 4, line_no: 6, page: 3, role: 'ITEM', text: '○ 정량 증빙', item_id: 15 },
    { seq: 5, line_no: 7, page: 3, role: 'GROUP', text: '발표 당일 제출', item_id: null }, { seq: 6, line_no: 8, page: 3, role: 'ITEM', text: '○ 발표자료', item_id: 13 },
    { seq: 7, line_no: 9, page: 3, role: 'REF', text: '기타 서류', item_id: null }];
  const g = pt.sdOrigGroups(lines, d.items.concat(d.unused_items));
  assert.deepStrictEqual(g.get('제안서').map(function (r) { return r.text; }), ['제안서', '○ 사업자등록증 각 1부', '○ <script>x</script> 제안서 본문', '○ 정량 증빙']);
  assert.deepStrictEqual(g.get('발표 당일 제출').map(function (r) { return r.text; }), ['발표 당일 제출', '○ 발표자료', '기타 서류'], '제목 줄은 뒤 묶음, 안내 줄은 앞 묶음');
  const open = pt.submitDocsHtml(sdState(d, { open: { 1: true }, src: { state: 'ok', runId: 5, lines: lines } }), SD_CTX);
  assert.ok(open.indexOf('원문 4줄 접기') > 0 && /<ol class="sd-orig" id="sd-g1-o" aria-label="제안서 묶음 원문">/.test(open) && open.indexOf('aria-expanded="true"') > 0 && open.indexOf('aria-controls="sd-g1-o"') > 0);
  assert.ok(open.indexOf('<span class="sd-to"><b>1번</b> 서류</span>') > 0 && open.indexOf('<b>3번</b> (미사용)') > 0 && open.indexOf('묶음 제목') > 0, '어디로 갔나: n번 서류·(미사용)·묶음 제목');
  assert.ok(open.indexOf('<script>') < 0 && open.indexOf('&lt;script&gt;x&lt;/script&gt;') > 0, '원문 줄은 이스케이프');
  assert.ok(/<ol class="sd-orig" id="sd-g2-o" aria-label="발표 당일 제출 묶음 원문" hidden>/.test(open), '펼치지 않은 묶음은 hidden으로 접어 둔다');
  assert.ok(pt.submitDocsHtml(sdState(d, { open: { 1: true }, src: { state: 'loading', lines: [], runId: 5 } }), SD_CTX).indexOf('원문을 불러오는 중…') > 0);
  assert.ok(pt.submitDocsHtml(sdState(d, { open: { 1: true }, src: { state: 'err', lines: [], runId: 5 } }), SD_CTX).indexOf('원문을 불러오지 못했습니다') > 0);
});

test('submitDocsHtml 묶음 없음: 상자 없이 표 하나(caption 제출서류 목록), 필수 n/m 요약', function () {
  const d = sdList({ items: [sdItem({ item_id: 1, position: 1, status: 'READY', checked: true }), sdItem({ item_id: 2, position: 2, name: '인감증명서' })] });
  const h = pt.submitDocsHtml(sdState(d), SD_CTX);
  assert.ok(h.indexOf('<section class="sd-grp"') < 0 && h.indexOf('sd-grp-h') < 0, '묶음이 없으면 상자도 제목도 없다');
  assert.ok(/<caption class="sr-only">제출서류 목록 \(필수 2개 중 1개 준비됨\)<\/caption>/.test(h));
  assert.ok(sdDom(h).indexOf('필수 <b>2</b>개 중 <b>1</b>개 준비됨') > 0 && h.indexOf('class="sd-sum"') > 0 && h.indexOf('is-full') < 0 && h.indexOf('width:50%') > 0);
  assert.ok(h.indexOf('<span>직접 추가</span>') < 0, '가져오기 없는 목록은 줄마다 \'직접 추가\'를 반복하지 않는다');
  assert.strictEqual((h.match(/<table/g) || []).length, 1);
});

test('submitDocsHtml 요약: 모두 준비됨(+완료 체크로 가기·보기만 안내), 완료인데 부족 경고, 필수 0개, 보조 숫자, 50개', function () {
  const mk = function (n, m, over) {
    const items = [];
    for (let i = 1; i <= m; i += 1) items.push(sdItem({ item_id: i, position: i, name: '서류' + i, status: i <= n ? 'READY' : 'MISSING', checked: i <= n }));
    return sdList(Object.assign({ items: items }, over || {}));
  };
  const full = sdDom(pt.submitDocsHtml(sdState(mk(3, 3)), SD_CTX));
  assert.ok(full.indexOf('필수 <b>3</b>개 모두 준비됨') > 0 && full.indexOf('class="sd-sum is-full"') > 0 && full.indexOf('data-act="sd-gomark">완료 체크로 가기') > 0);
  assert.ok(pt.submitDocsHtml(sdState(mk(3, 3)), { marked: 'DONE' }).indexOf('sd-gomark') < 0, '이미 완료로 표시했으면 이동 단추 없음');
  const viewFull = pt.submitDocsHtml(sdState(mk(3, 3, { can_edit: false, edit_block: 'NOT_ASSIGNEE' })), SD_CTX);
  assert.ok(viewFull.indexOf('완료 표시는 담당 영업이 합니다.') > 0 && viewFull.indexOf('sd-gomark') < 0);
  const warn = pt.submitDocsHtml(sdState(mk(2, 3)), { marked: 'DONE' });
  assert.ok(warn.indexOf('<p class="sd-warn">완료로 표시됐지만 필수 서류 1개가 아직 체크되지 않았습니다.</p>') > 0);
  assert.ok(pt.submitDocsHtml(sdState(mk(3, 3)), { marked: 'DONE' }).indexOf('sd-warn') < 0);
  const none = pt.submitDocsHtml(sdState(sdList({ items: [sdItem({ kind_cd: 'OPT' })] })), SD_CTX);
  assert.ok(none.indexOf('<p class="sd-sum2">필수로 정한 서류가 없어 제안 준비 현황 표에는 숫자가 나오지 않습니다.</p>') > 0 && none.indexOf('class="sd-sum"') < 0 && none.indexOf('is-full') < 0);
  const sub = pt.submitDocsHtml(sdState(sdList({ items: [sdItem({ item_id: 1 }), sdItem({ item_id: 2, position: 2, kind_cd: 'OPT' }), sdItem({ item_id: 3, position: 3, kind_cd: 'NA', na_reason_cd: '02', na_reason_name: '자료 없음' })], unused_items: [sdItem({ item_id: 4, position: 4, unused: true })] })), SD_CTX);
  assert.ok(sub.indexOf('선택 1개 중 0개 준비됨, 해당 없음 1개, 미사용 1개 (숫자에 넣지 않음)') > 0);
  const fullList = pt.submitDocsHtml(sdState(sdList({ limits: { max_items: 50, items_left: 0, max_rows: 100, rows_left: 80 } })), SD_CTX);
  assert.ok(fullList.indexOf('서류가 50개라 더 추가할 수 없습니다.') > 0 && /data-act="sd-add" aria-disabled="true"/.test(fullList));
});

test('submitDocsHtml [행 추가]: 담당이면 0건이든 있든 늘 보이고(0건은 안내 문구 바로 아래), 초안이 있을 때만 표·[저장], 보기만은 없음', function () {
  const none = sdList({ items: [], import: { base_run_id: 3, last_run: { run_id: 3, run_at: '2026-12-02T09:00:00', result: 'NO_SECTION', attach_id: 9, added: 0, skipped_same: 0, skipped_limit: 0 }, notice_count: 1, new_notice: false, auto_ready: false, reason_now: null, notes: [], source_files: { 9: '중랑구 공고.pdf' } } });
  const e0 = pt.submitDocsHtml(sdState(none), SD_CTX);
  assert.ok(e0.indexOf('[행 추가]나 [서류 추가]로 적으세요') > 0, '안내 문구에 행 추가도 적는다');
  assert.ok(/<\/table><\/div><div class="ts-row"><button type="button" data-act="sd-row-add"/.test(e0), '0건: 빈 표 바로 아래');
  assert.ok(e0.indexOf('data-act="sd-row-save"') < 0 && e0.indexOf('data-sd-draft') < 0 && e0.indexOf('class="ts-rt sd-draft"') < 0, '초안 없으면 표·저장 없음');
  assert.ok(e0.indexOf('data-act="sd-add"') > 0, '기존 [서류 추가]는 그대로');
  const e1 = pt.submitDocsHtml(sdState(sdImported()), SD_CTX);
  assert.ok(e1.indexOf('data-act="sd-row-add"') > 0 && e1.indexOf('data-act="sd-row-save"') < 0, '목록이 있어도 [행 추가]');
  const dr = pt.submitDocsHtml(sdState(none, { draft: [{ nm: '<b>사업자등록증</b>', cnt: '1부', memo: '' }, { nm: '', cnt: '', memo: '' }] }), SD_CTX);
  assert.strictEqual((dr.match(/data-sd-draft="/g) || []).length, 6, '줄 2 x 칸 3');
  assert.strictEqual((dr.match(/data-act="sd-row-del"/g) || []).length, 2);
  assert.ok(dr.indexOf('data-act="sd-row-save"') > 0 && dr.indexOf('class="ts-rt sd-draft"') > 0);
  assert.ok(dr.indexOf('value="&lt;b&gt;사업자등록증&lt;/b&gt;"') > 0 && dr.indexOf('<b>사업자등록증') < 0, '값은 esc');
  assert.ok(dr.indexOf('aria-invalid') < 0 && dr.indexOf('id="sd-dr-err"') < 0);
  const er = pt.submitDocsHtml(sdState(none, { draft: [{ nm: '', cnt: '1부', memo: '' }], draftErr: 0 }), SD_CTX);
  assert.ok(/id="sd-dr0-nm"[^>]*aria-invalid="true" aria-describedby="sd-dr-err"/.test(er) && /id="sd-dr-err" role="alert">1번째 줄의 서류 이름을 적으세요\.</.test(er));
  const lim = pt.submitDocsHtml(sdState(sdList({ limits: { max_items: 50, items_left: 0, max_rows: 100, rows_left: 80 } })), SD_CTX);
  assert.ok(/data-act="sd-row-add" aria-disabled="true"/.test(lim), '더 넣을 수 없으면 막힘');
  const cap = pt.submitDocsHtml(sdState(sdList({ limits: { max_items: 50, items_left: 1, max_rows: 100, rows_left: 80 } }), { draft: [{ nm: 'a', cnt: '', memo: '' }] }), SD_CTX);
  assert.ok(/data-act="sd-row-add" aria-disabled="true"/.test(cap), '초안 줄이 남은 수에 닿으면 막힘');
  const view = pt.submitDocsHtml(sdState(Object.assign({}, none, { can_edit: false, edit_block: 'NOT_ASSIGNEE' }), { draft: [{ nm: 'a', cnt: '', memo: '' }] }), SD_CTX);
  assert.ok(view.indexOf('sd-row-add') < 0 && view.indexOf('sd-row-save') < 0 && view.indexOf('data-sd-draft') < 0, '보기만: 행 추가·초안 없음');
});

test('단추 마크업의 data-act ↔ prep.js 클릭 위임 선택자 일치(sd-import)', function () {
  const src = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');
  const base = sdImported();
  const d = Object.assign({}, base, { import: Object.assign({}, base.import, { new_notice: true, source_files: { 7: '옛.pdf', 9: '정정.hwpx' } }) });
  const html = pt.submitDocsHtml(sdState(d), SD_CTX);
  const acts = {};
  (html.match(/<button[^>]*data-act="([^"]+)"/g) || []).forEach(function (s) { acts[s.match(/data-act="([^"]+)"/)[1]] = true; });
  assert.ok(acts['sd-import'] && acts['sd-add'], '마크업에 단추가 있다');
  Object.keys(acts).filter(function (k) { return k.indexOf('sd-') === 0; }).forEach(function (k) {
    assert.ok(src.indexOf("case '" + k + "'") > 0, 'prep.js onClick에 case \'' + k + '\' 가 있다');
  });
  assert.ok(src.indexOf("'[data-act=\"sd-import\"]'") > 0 && src.indexOf('[data-where="new"]') > 0, '닫은 뒤 커서 복귀 선택자가 마크업(data-act·data-where)과 같다');
  assert.ok(/data-act="sd-import" data-where="new"/.test(html), '새 공고 상자 단추는 data-where="new"');
  // 막힌 단추도 위임이 받는다: aria-disabled 분기가 상태 줄로 이유를 말한다
  assert.ok(/case 'sd-import':[\s\S]{0,400}aria-disabled[\s\S]{0,300}cantImport/.test(src), '막힌 단추는 침묵하지 않는다');
});

test('submitDocsHtml 새 공고·미사용:새 공고 알림(담당 단추·보기만 문장), 미사용 접힘 칸(되돌리기 표시), 상태 줄', function () {
  const base = sdImported();
  const d = Object.assign({}, base, { import: Object.assign({}, base.import, { new_notice: true, source_files: { 7: '옛.pdf', 9: '정정.hwpx' } }) });
  const edit = pt.submitDocsHtml(sdState(d), SD_CTX);
  assert.ok(sdQ(edit).indexOf('<div class="sd-box is-new"><b>새 공고 있음</b><span id="sd-newtxt">공고 파일 \'정정.hwpx\'가 새로 올라왔습니다.') > 0 && /is-new.*data-act="sd-import" data-where="new" aria-describedby="sd-newtxt">AI-서류 목록 확인하기<\/button><\/div><\/div>/.test(edit), '새 공고 상자 안 단추는 data-where로 머리 단추와 구분, 상자 문장과 aria-describedby');
  assert.strictEqual((edit.match(/data-act="sd-import"/g) || []).length, 2);
  const view = pt.submitDocsHtml(sdState(Object.assign({}, d, { can_edit: false })), SD_CTX);
  assert.ok(view.indexOf('목록은 이 건의 담당 영업이 고칩니다.') > 0 && view.split('class="sd-box is-new"')[1].split('</div>')[0].indexOf('data-act') < 0, '보기만: 새 공고 알림에 단추 없음');
  assert.ok(/<details class="sd-unused"><summary>미사용 서류 <b>1<\/b>개<\/summary>/.test(edit) && edit.indexOf('<span>원래 묶음: 제안서</span>') > 0);
  assert.ok(/<details class="sd-unused" open>/.test(pt.submitDocsHtml(sdState(d, { unusedOpen: true }), SD_CTX)));
  assert.ok(edit.indexOf('줄을 누르면 준비 서류로 되돌릴 수 있습니다.') > 0 && view.indexOf('줄을 누르면 준비 서류로') < 0, '보기만은 되돌리기 문장을 뺀다');
  const ok = pt.submitDocsHtml(sdState(d, { line: '서류 2개를 더했습니다.' }), SD_CTX);
  assert.ok(/<p class="st-line" id="sd-line" role="status">서류 2개를 더했습니다\.<\/p>/.test(ok));
  const err = pt.submitDocsHtml(sdState(d, { line: '실패했습니다.', lineErr: true }), SD_CTX);
  assert.ok(/<p class="st-line st-err" id="sd-line" role="alert">실패했습니다\.<\/p>/.test(err));
});

test('submitDocsHtml 담당/보기만: tabindex·.sd-row는 담당 줄에만, 보기만은 글자 칸과 단추 없음', function () {
  const d = sdImported();
  const edit = pt.submitDocsHtml(sdState(d), SD_CTX);
  const rowsEdit = (edit.match(/<tr[^>]*>/g) || []).filter(function (t) { return /data-item=/.test(t); });
  assert.strictEqual(rowsEdit.length, 5, '준비 4 + 미사용 1');
  rowsEdit.forEach(function (t) { assert.ok(/class="sd-row/.test(t) && /tabindex="0"/.test(t), t); });
  assert.strictEqual((edit.match(/tabindex=/g) || []).length, 5, 'tabindex는 .sd-row에만');
  assert.ok(edit.indexOf('sd-cue') < 0 && edit.indexOf('두 번') < 0 && edit.indexOf('data-unused="1"') > 0);
  const view = pt.submitDocsHtml(sdState(Object.assign({}, d, { can_edit: false, edit_block: 'NOT_ASSIGNEE' })), SD_CTX);
  assert.ok(view.indexOf('tabindex=') < 0 && view.indexOf('sd-row') < 0, '보기만: 눌리는 모양이 없다');
  assert.ok(view.indexOf('type="checkbox"') < 0 && view.indexOf('data-act="sd-add"') < 0 && view.indexOf('data-act="sd-row-add"') < 0 && view.indexOf('id="sd-hint"') < 0 && view.indexOf('aria-describedby="sd-hint"') < 0);
  assert.ok(view.indexOf('class="sd-st ok"') > 0 && view.indexOf('>준비 전<') > 0 && view.indexOf('class="sd-st miss"') > 0, '준비됨 / 준비 전(필수는 주황)');
  assert.ok(view.indexOf('이 화면에는 파일을 올리지 않습니다. 목록과 체크는 이 건의 담당 영업이 합니다.') > 0);
  assert.ok(view.indexOf('data-act="sd-orig"') > 0, '원문 보기는 보기만도 가능');
  assert.ok(view.indexOf('그 문서의 서류는 이 건의 담당 영업이 목록에 더합니다.') > 0 && view.indexOf('[서류 추가]로 적으세요') < 0);
  // 읽기 이유 줄
  const ended = pt.submitDocsHtml(sdState(sdList({ can_edit: false, edit_block: 'STATE' })), { marked: 'NONE', ended: true });
  assert.ok(ended.indexOf('끝난 건이라 서류 목록을 고치지 않습니다.') > 0);
  assert.ok(pt.submitDocsHtml(sdState(sdList({ can_edit: false, edit_block: 'STATE' })), SD_CTX).indexOf('담당자 지정이 끝나 사전준비가 진행 중일 때 서류 목록을 고칠 수 있습니다.') > 0);
  // 저장 중 줄: aria-busy + 체크칸 aria-disabled(disabled 아님)
  const busy = pt.submitDocsHtml(sdState(d, { busy: { 12: true } }), SD_CTX);
  assert.ok(/<tr class="sd-row" tabindex="0" data-item="12" aria-busy="true">/.test(busy) && /data-item="12" aria-disabled="true"/.test(busy) && !/ disabled[ >]/.test(busy));
});

test('submitDocsHtml: 단계 번호를 문구에 쓰지 않는다(단계 id·이름만)', function () {
  const texts = JSON.stringify(pt.T.sd) + pt.T.sd.fail('NO_NOTICE', '', true) + pt.T.cond.submitDocs;
  assert.ok(!/\d+\s*단계/.test(texts), '숫자 + 단계 없음');
  assert.strictEqual(pt.T.sd.fail('NO_NOTICE', '', true), '', '담당(편집) 화면 본문에는 안내 줄을 두지 않는다(12-12)');
  assert.ok(pt.T.sd.cantImport('NO_NOTICE').indexOf('\'' + pt.STEPS[idxOf('NOTICE_CHECK')].label + '\' 단계') > 0, '단계는 이름으로(막힌 단추 상태 줄)');
  assert.ok(pt.T.sd.cantImport('NO_NOTICE', 'LEAD_LOCKED').indexOf('확인 결재 중이거나 확인이 끝나 지금은 반영할 수 없습니다') === 0 && pt.T.sd.cantImport(null, null).indexOf('결재가 진행 중') > 0, 'block_reason LEAD_LOCKED면 잠금 문구가 우선');
  assert.ok(pt.T.cond.submitDocs.indexOf('아래 \'완료 체크\'에서 \'완료\'를 고르면') >= 0 && pt.T.cond.submitDocsTail === undefined);
});

test('sdError: 서버 오류 → 자리·문구·뒤 동작(상태 줄·창·칸 아래)', function () {
  const e = pt.sdError;
  assert.strictEqual(e('check', 409, { code: 'STALE', rev_no: 4 }, { name: 'A' }).text, '\'A\'을 그사이 다른 담당자가 바꿔 체크를 저장하지 못했습니다. 최신 목록을 불러왔으니 다시 확인하세요.');
  assert.deepStrictEqual([e('check', 409, { code: 'STALE' }, {}).where, e('check', 409, { code: 'STALE' }, {}).after], ['line', 'reload']);
  const st = e('edit', 409, { code: 'STALE', rev_no: 7 }, { name: 'A' });
  assert.ok(st.where === 'dlg' && st.rev === 7 && st.text.indexOf('다시 [저장]을 누르세요') > 0, '수정 창 STALE: 새 판 번호로 덮어쓰기');
  ['unuse', 'restore'].forEach(function (op) {
    const x = e(op, 409, { code: 'STALE' }, { name: 'A' });
    assert.ok(x.where === 'line' && x.after === 'reload' && x.text.indexOf('그사이 다른 담당자가 바꿔') > 0, op);
  });
  assert.strictEqual(e('unuse', 0, null, { name: 'A' }).text, '\'A\'을 옮기지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 누르세요.');
  assert.strictEqual(e('unuse', 0, null, {}).where, 'dlg');
  assert.ok(e('import', 0, null, {}).text === '반영하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 다시 누르세요.' && e('import', 0, null, {}).where === 'dlg');
  assert.ok(e('cand', 0, null, {}).text.indexOf('후보를 불러오지 못했습니다. 서버에 연결되지 않았습니다.') === 0 && e('cand', 0, null, {}).where === 'dlg');
  assert.ok(e('cand', 409, { code: 'BUSY' }, {}).text.indexOf('다른 담당자가 지금 공고 파일을 읽는 중입니다') > 0 && e('import', 409, { code: 'BUSY' }, {}).where === 'dlg');
  const stl = e('import', 409, { code: 'STALE_IMPORT', base_run_id: 9 }, {});
  assert.ok(stl.stale === true && stl.where === 'dlg' && stl.text.indexOf('후보를 다시 읽었으니 다시 고른 뒤') > 0, 'STALE_IMPORT: 창 안 오류 + 다시 읽기');
  const il = e('import', 409, { code: 'ITEM_LIMIT', can_add: 3, max: 50 }, {});
  assert.ok(il.limit === true && il.can === 3 && il.text === '그사이 서류가 늘어 더 넣을 수 있는 서류가 3개입니다. 고른 서류를 3개 이하로 줄인 뒤 다시 누르세요.');
  assert.strictEqual(e('import', 400, { code: 'BAD_VALUE', message: 'x' }, {}).text, '반영하지 못했습니다. 창을 닫고 [AI-서류 목록 확인하기]를 다시 누르세요.');
  ['cand', 'import'].forEach(function (op) {
    [[403, null], [404, null], [409, { code: 'STATE_CHANGED' }]].forEach(function (c) { assert.strictEqual(e(op, c[0], c[1], {}).after === 'closeReload' || e(op, c[0], c[1], {}).after === 'reload', true, op + c[0]); assert.strictEqual(e(op, c[0], c[1], {}).where, 'line'); });
  });
  const lim = e('add', 409, { code: 'ITEM_LIMIT', max: 50, current: 48, can_add: 2 }, {});
  assert.ok(lim.where === 'field' && lim.text === '한 건에 서류는 50개까지 적을 수 있습니다. 지금 48개가 있어 2개까지 더할 수 있습니다.');
  assert.ok(e('restore', 409, { code: 'ITEM_LIMIT', max: 50 }, {}).text.indexOf('준비 서류로 올릴 수 없습니다') > 0);
  assert.ok(e('add', 422, { code: 'PII_DETECTED', line: 3 }, {}).text.indexOf('3번째 줄에 주민등록번호처럼') === 0 && e('add', 422, { line: 3 }, {}).where === 'field');
  assert.ok(e('edit', 422, null, {}).text.indexOf('서류 이름이나 비고에') === 0);
  assert.strictEqual(e('add', 400, { code: 'BAD_VALUE', message: '2번째 줄이 100자를 넘습니다.', line: 2 }, {}).text, '2번째 줄을 저장하지 못했습니다. 2번째 줄이 100자를 넘습니다.');
  assert.strictEqual(e('edit', 400, { code: 'BAD_VALUE', message: '화면이 본 판 번호(base_rev)가 필요합니다.' }, {}).text, '저장하지 못했습니다. 화면을 새로 고친 뒤 다시 저장하세요.', '내부 값 이름이 든 서버 문구는 보이지 않는다');
  assert.strictEqual(e('check', 400, { code: 'BAD_VALUE', message: 'checked' }, { name: 'A' }).where, 'line');
  const sc = e('edit', 409, { code: 'STATE_CHANGED' }, {});
  assert.ok(sc.after === 'closeReload' && sc.text === prep.ERR_BY_CODE.STATE_CHANGED.text);
  assert.ok(e('edit', 403, { message: 'x' }, {}).after === 'closeReload' && e('edit', 403, null, {}).text.indexOf('이 건의 담당 영업만 서류 목록을 고칠 수 있습니다.') === 0);
  assert.ok(e('check', 404, null, {}).after === 'reload' && e('check', 409, { code: 'UNUSED' }, {}).text.indexOf('준비 서류로 올리기') > 0);
});

test('sdDialogHtml: 수정·미사용·추가 창의 머리 단추·칸·이스케이프(.dlg.sd-dlg)', function () {
  const evil = '<img src=x onerror=1>';
  const it = sdItem({ item_id: 12, name: evil, copies_text: '각 1부', memo: evil, form_note: '[서식 4]', group_name: '제안서', src_cd: 'EXTRACT', src_attach_id: 7, src_page: 3, checked: true, kind_cd: 'NA', na_reason_cd: '01' });
  const nas = [{ code: '01', name: '제출 예외' }, { code: '02', name: '자료 없음' }];
  const ed = pt.sdDialogHtml({ kind: 'edit', item: it, naReasons: nas, file: '공고.pdf' });
  assert.ok(ed.indexOf('<img') < 0 && ed.indexOf('&lt;img') > 0, '서버 글은 이스케이프');
  assert.ok(/<h2 class="dlg-t" id="sd-t" tabindex="-1">제출서류 수정<\/h2>/.test(ed) && ed.indexOf('class="dlg sd-dlg"') > 0 && ed.indexOf('aria-modal="true"') > 0);
  assert.ok(/<button type="button" id="sd-m-close">닫기<\/button><span class="dlg-sep"[^>]*><\/span><button type="button" id="sd-m-unuse">미사용으로<\/button><span class="dlg-sep"[^>]*><\/span><button type="button" id="sd-m-go" class="dlg-go">저장<\/button>/.test(ed), '[닫기]|[미사용으로]|[저장]');
  assert.ok(sdQ(ed).indexOf('이름을 바꾸면 \'준비됨\' 체크가 풀립니다.') > 0, '체크된 서류만 이름 도움말');
  assert.ok(pt.sdDialogHtml({ kind: 'edit', item: Object.assign({}, it, { checked: false }), naReasons: nas }).indexOf('이름을 바꾸면') < 0);
  assert.ok(/<option value="01" selected>제출 예외<\/option>/.test(ed) && ed.indexOf('id="sd-na-f">') > 0 && ed.indexOf('id="sd-na-f" hidden') < 0, '해당 없음이면 사유 칸이 보인다');
  assert.ok(/type="text" class="sd-short" maxlength="50" placeholder="예\) 각 1부, 13부\(원본 1, 사본 12\)" value="각 1부"/.test(ed), '부수는 글자 칸 50자');
  assert.ok(ed.indexOf('묶음: 제안서') > 0 && ed.indexOf('서식: [서식 4]') > 0 && sdQ(ed).indexOf('가져온 곳: 공고 파일 \'공고.pdf\' (p.3)') > 0, '묶음·서식은 서버가 이 창에서 바꾸지 않아 읽기 전용');
  assert.ok(ed.indexOf('id="sd-grp"') < 0 && ed.indexOf('id="sd-form"') < 0);
  const un = pt.sdDialogHtml({ kind: 'unused', item: Object.assign({}, it, { unused: true, kind_cd: 'REQ', na_reason_cd: null }), file: '공고.pdf' });
  assert.ok(/제출서류 수정|미사용 서류<\/h2>/.test(un) && /<button type="button" id="sd-m-close">닫기<\/button><span class="dlg-sep"[^>]*><\/span><button type="button" id="sd-m-restore" class="dlg-go">준비 서류로 올리기<\/button>/.test(un));
  assert.ok(un.indexOf('<dl class="sd-kv">') > 0 && un.indexOf('되돌리면 원래 묶음의 원래 자리로 돌아가고, 체크는 옮기기 전과 같습니다.') > 0 && un.indexOf('sd-m-go') < 0 && un.indexOf('<input') < 0);
  const ad = pt.sdDialogHtml({ kind: 'add', item: null, naReasons: nas, groups: ['제안서', evil] });
  assert.ok(/<h2 class="dlg-t" id="sd-t" tabindex="-1">제출서류 추가<\/h2>/.test(ad) && /id="sd-m-close">취소<\/button><button type="button" id="sd-m-go" class="dlg-go">저장</.test(ad));
  assert.ok(ad.indexOf('<textarea id="sd-lines"') > 0 && ad.indexOf('id="sd-grp"') > 0 && ad.indexOf('<img') < 0 && ad.indexOf('<option value="">묶음 없음</option>') > 0, '묶음이 있으면 select, 맨 끝 묶음 없음');
  assert.ok(ad.indexOf('id="sd-na-f" hidden') > 0 && /name="sd-kind" value="REQ" checked/.test(ad), '추가 창 기본 구분은 필수');
  assert.ok(pt.sdDialogHtml({ kind: 'add', item: null, naReasons: nas, groups: [] }).indexOf('id="sd-grp"') < 0, '묶음이 없으면 select 없음');
});

// ── [AI-서류 목록 확인하기] 팝업(12-12) — 서버 후보 응답(status는 가정) → 모델·본문·머리 단추 ──
function sdiRes(o) {
  const c = function (no, g, n, ex, extra) { return Object.assign({ cand_no: no, group_name: g, doc_name: n, copies_text: '1부', memo: null, form_note: null, src_page: 3, src_line: 12 + no, src_note: '원문 ' + n, exists: ex || 'NONE', exists_item_id: null }, extra || {}); };
  return Object.assign({ status: 'READY', base_run_id: 12, attach_id: 345, source_name: '가상 <공고>.hwpx', list_key: 'abcd', result: 'OK', tried: 1,
    candidates: [c(0, '입찰참가 서류', '사업자등록증 사본'), c(1, '입찰참가 서류', '법인 인감증명서', 'NONE', { memo: '최근 3개월 이내' }), c(2, '입찰참가 서류', '사용인감계', 'LIVE'), c(3, '', '제안서 <b>', 'UNUSED', { src_page: null })],
    skipped_pii: 2, skipped_same_in_file: 1, limits: { max_items: 50, items_left: 41, max_rows: 100, rows_left: 88, can_add: 41 },
    notes: [{ kind: 'CAUTION', text: '사본 <주의>' }] }, o || {});
}
test('sdCandModel·sdImportBodyHtml: 후보 표(묶음별, 기본 체크 해제, 이미 있음 회색·disabled·칩, 원문 줄 숨김), 이스케이프', function () {
  const m = pt.sdCandModel(sdiRes());
  assert.ok(m.kind === 'ok' && m.cands.length === 4 && m.selectable === 2 && m.hasUnused === true && m.canAdd === 41 && m.baseRun === 12 && m.listKey === 'abcd');
  assert.deepStrictEqual(m.groups.map(function (g) { return g.title; }), ['입찰참가 서류', '묶음 없음']);
  const h = pt.sdImportBodyHtml(m, { picked: {}, orig: false });
  assert.ok(h.indexOf(' checked') < 0, '기본 체크 해제');
  assert.ok(/<input type="checkbox" id="sdi-c0" data-cand="0" aria-labelledby="sdi-n0">/.test(h) && /<label for="sdi-c0"><span id="sdi-n0">사업자등록증 사본<\/span>/.test(h));
  assert.ok(/<tr class="is-have"><td class="sdi-c"><input type="checkbox" id="sdi-c2" data-cand="2" aria-labelledby="sdi-n2" disabled aria-describedby="sdi-x2">/.test(h) && h.indexOf('<span class="sdi-chip" id="sdi-x2">이미 목록에 있음</span>') > 0 && h.indexOf('<span class="sdi-chip" id="sdi-x3">미사용에 있음</span>') > 0);
  assert.ok(h.indexOf('<span class="sdi-sub">비고: 최근 3개월 이내</span>') > 0 && h.indexOf('<span class="sdi-sub sdi-src" hidden>원문 3쪽 12번째 줄 「원문 사업자등록증 사본」</span>') > 0, '원문 줄은 hidden으로 두고 토글로 연다');
  assert.ok(h.indexOf('원문 15번째 줄') > 0, '쪽이 없으면 줄만');
  assert.ok(/<button type="button" id="sdi-orig" aria-pressed="false">원문 줄 보기<\/button>/.test(h) && pt.sdImportBodyHtml(m, { picked: {}, orig: true }).indexOf('aria-pressed="true">원문 줄 접기') > 0 && pt.sdImportBodyHtml(m, { picked: {}, orig: true }).indexOf('sdi-src" hidden') < 0);
  assert.ok(h.indexOf('id="sdi-count" aria-live="polite">더 넣을 수 있는 서류 41개</span>') > 0 && h.indexOf('<p class="sdi-over" id="sdi-over" role="alert"></p>') > 0);
  assert.ok(h.indexOf('<button type="button" id="sdi-all">모두 선택</button><button type="button" id="sdi-none">모두 해제</button>') > 0);
  assert.ok(h.indexOf('<caption class="sr-only">입찰참가 서류 묶음 후보 (3개)</caption>') > 0 && h.indexOf('<th scope="col">고름</th><th scope="col">서류 이름</th><th scope="col">부수</th>') > 0);
  assert.ok(h.indexOf('제안서 <b>') < 0 && h.indexOf('제안서 &lt;b&gt;') > 0 && h.indexOf('사본 &lt;주의&gt;') > 0 && h.indexOf('<주의>') < 0, '공고 글은 esc');
  assert.ok(h.indexOf('미사용에 있는 서류는 창을 닫고') > 0 && h.indexOf('후보에서 뺀 서류가 2개') > 0 && h.indexOf('이름이 겹친 서류 1개는 한 번만') > 0);
  assert.ok(h.indexOf('서류 후보 4개를 읽었습니다. 고를 수 있는 서류는 2개입니다.') > 0);
  const picked = pt.sdImportBodyHtml(m, { picked: { 0: true, 2: true }, orig: false });
  assert.ok(/id="sdi-c0" data-cand="0" aria-labelledby="sdi-n0" checked>/.test(picked) && !/id="sdi-c2"[^>]*checked/.test(picked), '고른 것만 체크, 회색 행은 체크되지 않는다');
  assert.ok(picked.indexOf('고른 서류 2개, 더 넣을 수 있는 서류 41개') > 0 || picked.indexOf('고른 서류 1개, 더 넣을 수 있는 서류 41개') > 0);
});

test('sdImportCount·sdImportBlocked·머리 단추: 초과는 빨간 줄+[제출 서류 반영] aria-disabled, 0개는 막지 않음, 가득이면 막음', function () {
  const m = pt.sdCandModel(sdiRes({ limits: { max_items: 50, can_add: 1 } }));
  assert.strictEqual(pt.sdImportCount(m, 0).count, '더 넣을 수 있는 서류 1개');
  assert.strictEqual(pt.sdImportCount(m, 2).count, '고른 서류 2개, 더 넣을 수 있는 서류 1개');
  assert.strictEqual(pt.sdImportCount(m, 2).over, '더 넣을 수 있는 서류는 1개입니다. 고른 서류 2개 중 1개를 빼야 반영할 수 있습니다.');
  assert.strictEqual(pt.sdImportCount(m, 1).over, '');
  assert.strictEqual(pt.sdImportBlocked(m, 0), false, '0개는 막지 않는다(누르면 안내)');
  assert.strictEqual(pt.sdImportBlocked(m, 2), true);
  const acts = function (n, busy) { const p = {}; for (let i = 0; i < n; i += 1) p[i] = true; return pt.sdImportActsHtml(m, { picked: p, busy: busy }); };
  assert.ok(acts(2).indexOf('id="sdi-go" class="dlg-go" aria-disabled="true" aria-describedby="sdi-over">제출 서류 반영</button>') > 0 && acts(2).indexOf('>취소</button>') > 0);
  assert.ok(acts(1).indexOf('aria-disabled') < 0 && acts(0).indexOf('aria-disabled') < 0);
  assert.ok(acts(1, true).indexOf('aria-disabled="true"') > 0 && acts(1, true).indexOf('반영하는 중…') > 0);
  const full = pt.sdCandModel(sdiRes({ limits: { max_items: 50, can_add: 0 } }));
  assert.strictEqual(pt.sdImportCount(full, 0).over, '서류가 50개라 더 넣을 수 없습니다. 쓰지 않는 서류를 [미사용으로] 옮겨도 50개에 그대로 들어갑니다.');
  assert.strictEqual(pt.sdImportBlocked(full, 0), true);
  assert.ok(pt.sdImportActsHtml(null, {}).indexOf('id="sdi-go" class="dlg-go" aria-disabled="true"') > 0, '읽는 중: 반영 단추는 막힘');
  const allHave = pt.sdCandModel(sdiRes({ candidates: [{ cand_no: 0, group_name: 'A', doc_name: 'x', exists: 'LIVE', src_line: 1, src_note: 'x' }] }));
  assert.ok(pt.sdImportActsHtml(allHave, {}).indexOf('id="sdi-close">닫기</button>') > 0 && pt.sdImportActsHtml(allHave, {}).indexOf('sdi-go') < 0, '모두 이미 있으면 [닫기]만');
  assert.ok(pt.sdImportBodyHtml(allHave, {}).indexOf('공고의 서류가 모두 목록이나 미사용에 있어 더 넣을 서류가 없습니다.') > 0 && pt.sdImportBodyHtml(allHave, {}).indexOf('id="sdi-tools"') < 0);
});

test('sdCandModel status: READING은 [다시 확인]·스피너 없음, NONE·FAILED·result 실패는 기존 사유 문구, 후보 0개 안내', function () {
  const rd = pt.sdCandModel({ status: 'READING', candidates: [] });
  const h = pt.sdImportBodyHtml(rd, {});
  assert.ok(rd.kind === 'reading' && h.indexOf('공고에서 서류 목록을 읽는 중입니다. 잠시 뒤 다시 눌러 주세요.') > 0 && h.indexOf('id="sdi-retry">다시 확인</button>') > 0 && h.toLowerCase().indexOf('spinner') < 0);
  assert.ok(pt.sdImportActsHtml(rd, {}).indexOf('id="sdi-close">닫기</button>') > 0 && pt.sdImportActsHtml(rd, {}).indexOf('sdi-go') < 0);
  const none = pt.sdCandModel({ status: 'NONE', candidates: [] });
  assert.ok(none.kind === 'fail' && none.code === 'NO_NOTICE' && sdQ(pt.sdImportBodyHtml(none, {})).indexOf('올린 공고 파일이 없어 불러올 서류가 없습니다. \'입찰공고확인\' 단계에서') > 0 && pt.sdImportBodyHtml(none, {}).indexOf('sdi-retry') < 0);
  const sec = pt.sdCandModel({ status: 'FAILED', result: 'NO_SECTION', source_name: '공고.pdf', candidates: [] });
  assert.ok(sec.code === 'NO_SECTION' && sdQ(pt.sdImportBodyHtml(sec, {})).indexOf('공고 파일 \'공고.pdf\'에서 \'제출서류\'나 \'구비서류\' 제목을 찾지 못했습니다.') > 0);
  const pii = pt.sdCandModel({ status: 'FAILED', result: 'PII_UNCHECKED', source_name: 'a.pdf', candidates: [] });
  assert.ok(sdQ(pt.sdImportBodyHtml(pii, {})).indexOf('은 아직 개인정보 검사를 지나지 않아 읽지 않았습니다.') > 0 && pt.sdImportBodyHtml(pii, {}).indexOf('hwp 파일') < 0);
  const ntp = pt.sdCandModel({ status: 'FAILED', result: 'NO_TEXT_PDF', candidates: [] });
  assert.ok(pt.sdImportBodyHtml(ntp, {}).indexOf('글자를 꺼낼 수 없습니다(스캔본이거나 글자가 그림으로 들어간 PDF)') > 0);
  const rf = pt.sdCandModel({ status: 'FAILED', source_name: 'b.pdf', candidates: [] });
  assert.ok(rf.code === 'READ_FAILED' && pt.sdImportBodyHtml(rf, {}).indexOf('[다시 확인]을 누르세요') > 0 && pt.sdImportBodyHtml(rf, {}).indexOf('id="sdi-retry"') > 0);
  assert.ok(pt.sdImportBodyHtml(pt.sdCandModel({ status: 'READY', candidates: [] }), {}).indexOf('공고에서 읽은 서류가 없습니다. 창을 닫고 [행 추가]나 [서류 추가]로 적으세요.') > 0);
  assert.ok(pt.sdImportBodyHtml({ kind: 'error', cands: [], groups: [], notes: [] }, {}).indexOf('id="sdi-retry"') > 0);
});

test('sdImportDialogHtml·반영 문구: .dlg.dlg--wide, 접근성 연결, 시스템 일괄 정리 표시, 옛 가져오기 문구 없음', function () {
  const d = pt.sdImportDialogHtml();
  assert.ok(d.indexOf('class="dlg dlg--wide sdi-dlg" role="dialog" aria-modal="true" aria-labelledby="sdi-t" aria-describedby="sdi-hint"') > 0 && /<h2 class="dlg-t" id="sdi-t" tabindex="-1">AI-서류 목록 확인하기<\/h2>/.test(d));
  assert.ok(d.indexOf('id="sdi-err" role="alert"') > 0 && d.indexOf('id="sdi-hint"') > 0 && d.indexOf('서류 목록을 불러오는 중…') > 0);
  assert.strictEqual(pt.T.sd.okImport(3, 0, 0), '서류 3개를 제출 서류에 반영했습니다.');
  assert.strictEqual(pt.T.sd.okImport(3, 2, 1), '서류 3개를 제출 서류에 반영했습니다. 이미 목록이나 미사용에 있는 2개는 건너뛰었습니다. 개인정보로 보여 넣지 않은 서류가 1개 있습니다.');
  assert.strictEqual(pt.T.sd.okImport(0, 2, 0), '반영한 서류가 없습니다. 고른 서류 2개가 그사이 목록이나 미사용에 들어가 있었습니다.');
  assert.ok(pt.T.sd.sdiHint('a.hwpx').indexOf('고른 서류는 구분 \'필수\'로 들어갑니다.') > 0);
  const texts = JSON.stringify(pt.T.sd) + ['PII_UNCHECKED', 'READ_FAILED', 'NO_SECTION', 'NO_NOTICE'].map(function (c) { return pt.T.sd.fail(c, 'a', true) + pt.T.sd.sdiFail(c, 'a'); }).join('');
  assert.ok(texts.indexOf('가져오기') < 0 && texts.indexOf('다시 가져') < 0 && texts.indexOf('공고문에서 가져') < 0 && texts.indexOf('더했습니다') < 0, '옛 가져오기 문구 없음');
  assert.ok(!/hwp 파일|hwp 파일이거나/.test(texts), 'hwp 언급 삭제');
  const itemOf = function (o) { return sdItem(Object.assign({ unused: true, src_cd: 'EXTRACT', src_attach_id: 7 }, o)); };
  const sys = pt.sdDialogHtml({ kind: 'unused', item: itemOf({ unused_by_system: true }), file: '공고.pdf' });
  assert.ok(sys.indexOf('<dt>옮긴 사람</dt><dd>시스템(일괄 정리)</dd>') > 0, '시스템이 옮긴 항목은 한 줄 표시');
  const human = pt.sdDialogHtml({ kind: 'unused', item: itemOf({ unused_by_system: false }), file: '' });
  assert.ok(human.indexOf('옮긴 사람') < 0, '시스템이 아니면 줄을 그리지 않는다');
  assert.ok(pt.sdDialogHtml({ kind: 'unused', item: itemOf({}), file: '' }).indexOf('옮긴 사람') < 0, '서버가 칸을 보내지 않으면 쓰지 않는다');
});

test('제출서류 줄 한 번 누르기(12-11): 줄의 글자 칸은 창, 준비됨 칸·단추·링크·입력은 그 동작만', function () {
  const row = { name: 'tr' };
  // closest 흉내: 누른 자리의 조상 중에 있는 것(hits)만 맞는다
  const at = function (hits) {
    return { target: { closest: function (sel) {
      if (sel === 'tr.sd-row') return hits.indexOf('row') >= 0 ? row : null;
      return sel.split(', ').some(function (s) { return hits.indexOf(s) >= 0; }) ? {} : null;
    } } };
  };
  assert.strictEqual(prep.sdClickRow(at(['row'])), row);
  ['td.sd-ckc', 'input', 'button', 'a', 'label', 'select', 'textarea'].forEach(function (s) {
    assert.strictEqual(prep.sdClickRow(at(['row', s])), null, s);
  });
  assert.strictEqual(prep.sdClickRow(at([])), null, '줄 밖·보기만 표');
  assert.ok(/r\.addEventListener\('click', onSdClick\)/.test(PREP_SRC) && PREP_SRC.indexOf('\'dblclick\', onSd') < 0);
  assert.ok(/e\.key === 'Enter'\) \{ e\.preventDefault\(\); sdOpenRow\(tr\)/.test(PREP_SRC), '키보드 Enter 유지');
  assert.ok(/e\.detail > 1 && Date\.now\(\) - openedAt < 600/.test(PREP_SRC), '두 번 눌러도 창이 바로 닫히지 않는다');
});

test('prep.js 제출서류 배선(정적): 한 번 누르기·Enter·방향키·체크·가져오기·원문·창, 요청 머리글 4종, 지우기·삭제 끝점 없음', function () {
  ['onSdClick', 'onSdKey', 'SD_SKIP','sdOpenDlg', 'onSdCheck', 'sdOpenImport', 'onSdOrig', 'onSdGoMark', 'stepSubmitDocs', 'dropSd'].forEach(function (k) {
    assert.ok(PREP_SRC.indexOf(k) >= 0, k);
  });
  ['sd_import', 'sd_candidates', 'sd_source', 'sd_unuse', 'sd_restore', 'sd_open', 'sd_add', 'sd_edit', 'sd_check'].forEach(function (b) { assert.ok(PREP_SRC.indexOf('\'' + b + '\'') >= 0, b); });
  assert.ok(/'\/import'\), \{ trigger: 'SELECTED', base_run_id: m\.baseRun, attach_id: m\.attachId, list_key: m\.listKey, candidates: nos \}/.test(PREP_SRC), 'base_run_id·attach_id·list_key는 후보 응답 값을 그대로, 번호만 보낸다');
  assert.ok(/sdUrl\(sd\.bid, '\/import\/candidates'\)/.test(PREP_SRC) && PREP_SRC.indexOf('\'AUTO\'') < 0 && PREP_SRC.indexOf('\'MANUAL\'') < 0 && PREP_SRC.indexOf('auto_ready') < 0, 'AUTO·MANUAL 호출과 auto_ready 의존이 없다');
  assert.ok(PREP_SRC.indexOf('sd_del') < 0 && !/submit-docs[^\n]*delete/.test(PREP_SRC), '삭제 끝점은 부르지 않는다');
  const block = PREP_SRC.slice(PREP_SRC.indexOf('제출서류 단계(단계 id SUBMIT_DOCS)'), PREP_SRC.indexOf('입찰 없음 알림 팝업(NEXT 98-1'));
  assert.ok(block.length > 2000 && block.indexOf('.innerHTML') < 0, '이 구간은 innerHTML에 공고 글을 넣지 않는다(textContent·esc 렌더러만)');
  assert.ok(!/\d+\s*단계/.test(block.replace(/\/\/.*$/gm, '')), '코드(주석 밖)에 단계 번호가 없다');
});

test('CSS: .sd-* 한 묶음이 .ts-* 묶음 뒤에 연속으로 있고, 누를 수 있는 줄은 pointer', function () {
  const i0 = HTML.indexOf('.ts-sec.sd { gap:12px; padding-top:16px; }'), iEnd = HTML.indexOf('.pb-r1 {'), iTs = HTML.indexOf('.ts-cell { display:inline-flex');
  assert.ok(i0 > iTs && iEnd > i0, '.ts-cell 바로 뒤에 한 묶음');
  assert.ok(HTML.indexOf('.sd-tbl tbody tr.sd-row { cursor:pointer; }') > 0 && HTML.indexOf('.sd-cue') < 0);
  assert.ok(HTML.slice(i0, iEnd).indexOf('font-size:13px') < 0 && HTML.slice(i0, iEnd).indexOf('font-size:12px') < 0, '14px 미만 없음');
});

test('sdOrigGroups: 묶음 제목(GROUP)이 자기 묶음을 열고 뒤 줄은 다음 제목 전까지 그 묶음(서류 없는 줄 포함), 첫 제목 앞 줄은 어느 묶음에도 없다', function () {
  const items = [sdItem({ item_id: 1, position: 1, group_name: 'A' }), sdItem({ item_id: 2, position: 2, group_name: 'B' })];
  const ln = function (seq, role, text, id) { return { seq: seq, line_no: seq, page: 1, role: role, text: text, item_id: id == null ? null : id }; };
  const g = pt.sdOrigGroups([ln(1, 'GROUP', 'A'), ln(2, 'ITEM', 'a1', 1), ln(3, 'GROUP', 'B'), ln(4, 'MEMO', 'b 비고'), ln(5, 'ITEM', 'b1', 2)], items);
  const txt = function (k) { return g.get(k).map(function (r) { return r.text; }); };
  assert.deepStrictEqual(txt('B'), ['B', 'b 비고', 'b1']);
  assert.deepStrictEqual(txt('A'), ['A', 'a1']);
  const t = pt.sdOrigGroups([ln(1, 'TITLE', '제출서류'), ln(2, 'GROUP', 'A'), ln(3, 'ITEM', 'a1', 1)], items);
  assert.deepStrictEqual(t.get('A').map(function (r) { return r.text; }), ['A', 'a1']);
  assert.ok(!t.get('\u0000all').some(function (r) { return r.text === '제출서류'; }), 'TITLE은 어느 상자에도 없다');
  // 서류 없이 제목만 있는 묶음은 제목 글이 묶음 이름
  assert.deepStrictEqual(pt.sdOrigGroups([ln(1, 'GROUP', '빈 묶음'), ln(2, 'MEMO', 'x')], items).get('빈 묶음').length, 2);
});

test('submitDocsHtml: 묶음 이름이 없는 가져온 서류의 출처에 빈 따옴표가 나오지 않는다', function () {
  const d = sdList({ items: [sdItem({ item_id: 1, group_name: '제안서', src_cd: 'EXTRACT', src_attach_id: 7, src_run_id: 5 }),
    sdItem({ item_id: 2, position: 2, name: '묶음 밖', group_name: null, src_cd: 'EXTRACT', src_attach_id: 7, src_run_id: 5 })],
  import: { base_run_id: 5, last_run: null, notice_count: 1, new_notice: false, auto_ready: false, reason_now: null, notes: [], source_files: { 7: '공고.hwpx' } } });
  const h = sdQ(pt.submitDocsHtml(sdState(d), SD_CTX));
  assert.ok(h.indexOf('\'\'') < 0 && h.indexOf('출처: 공고 파일 \'공고.hwpx\', 제출서류 표 \'제안서\' 칸') > 0);
  assert.strictEqual((h.match(/출처:/g) || []).length, 1, '묶음 이름이 없는 상자는 출처 구절을 뺀다');
});

test('sdError 기본 갈래: 모르는 409 코드는 \'처리하지 못했습니다 (409)\'', function () {
  const x = pt.sdError('edit', 409, { code: 'ZZZ' }, {});
  assert.strictEqual(x.text, '처리하지 못했습니다 (409)');
  assert.strictEqual(x.where, 'dlg');
  assert.strictEqual(pt.sdError('check', 500, null, {}).where, 'line');
});

test('prep.js 제출서류 보완(qa 12-04): AUTO 1회·실패 뒤 다시 받기·옛 정수 부수·STALE 포커스·저장 중 값 유지·새 공고 단추 구분', function () {
  assert.ok(PREP_SRC.indexOf('autoTried') < 0 && PREP_SRC.indexOf('sdImport(') < 0, '화면을 열 때 자동으로 넣는 호출은 없다(12-12)');
  assert.ok(/S\.sd\.state === 'ok' \|\| S\.sd\.state === 'err'/.test(PREP_SRC) && PREP_SRC.indexOf('S.sd.state = \'loading\';') > 0, '불러오기 실패 뒤 단계를 다시 열면 다시 받는다');
  assert.ok(/common\.copies = st\.copies/.test(PREP_SRC) && /f\.cnt === st\.cnt0/.test(PREP_SRC), '옛 정수 부수는 고치지 않으면 정수 그대로(부수 변경으로 기록되지 않게)');
  assert.ok(/sdFail\(sd, st, ov, pt\.sdError\(op,[^\n]*'tr\.sd-row\[data-item="' \+ id \+ '"\]'\)/.test(PREP_SRC), '미사용·되돌리기 실패 뒤 포커스는 그 줄');
  assert.ok(/sd\.busy\[id\] = \{ want: want \}/.test(PREP_SRC) && /t\.checked = b && typeof b === 'object' \? b\.want/.test(PREP_SRC), '저장 중 두 번째 change는 진행 중인 값을 유지');
  assert.ok(/'data-where'/.test(PREP_SRC) && /\[data-where="new"\]/.test(PREP_SRC) && /sdOpenImport\(sdNow\(\), t\.getAttribute\('data-where'\)/.test(PREP_SRC), '새 공고 상자 안 단추를 포커스 키가 구분');
});

test('bodyHtml 담당자 및 마감일정(PREP_PLAN): 준비 중·작성 가능 건 모두 승인 요청·[제안서 작성하기]·작성 중 줄 없음, 담당자 지정 전이면 안내만', function () {
  const h = pt.bodyHtml(model(view('IN_PROGRESS', { viewer: { is_assignee: true, can_request_plan_approval: true } }), idxOf('PREP_PLAN')));
  assert.ok(!/plan-ask/.test(h) && !/data-act="start-ask"/.test(h) && h.indexOf('제안서 작성하기') < 0 && h.indexOf('사전준비 승인 요청') < 0);
  const w =pt.bodyHtml(model(view('WRITING'), idxOf('PREP_PLAN')));
  assert.ok(!/data-act="to-tasks"/.test(w) && w.indexOf('제안서 작성 중입니다.') < 0 && !/start-ask/.test(w));
  const wv = view('WRITABLE', { viewer: { is_assignee: true, can_start_writing: true } });
  const wr = pt.bodyHtml(model(wv, idxOf('PREP_PLAN')));
  assert.ok(!/start-ask/.test(wr) && wr.indexOf('제안서 작성하기') < 0, '작성 가능 건에도 단추 없음(12-13)');
  const c = pt.bodyHtml(model(view('CONFIRMED'), idxOf('PREP_PLAN')));
  assert.ok(c.indexOf(pt.T.proposalLater) < 0 && !/plan-ask/.test(c));   // 담당자 지정 전 문장은 상단 띠(NEXT 176 2차)
  const last = pt.bodyHtml(model(view('IN_PROGRESS'), pt.STEPS.length - 1));
  assert.ok(/data-act="ts-next" disabled>마지막 단계</.test(last));
});

test('caseHtml: 머리(제목·확정 취소)·알림 줄·구간 줄·단계 목록·본문이 한 화면에, 옛 5칸 단계 막대는 없다', function () {
  const h = pt.caseHtml(model(view('CONFIRMED', { viewer: { can_unconfirm: true, can_request_open: true } }), 0));
  assert.ok(/<h2 id="pp-case-title" class="tm-title" tabindex="-1">청주시<\/h2>/.test(h));
  assert.ok(/data-act="unconfirm-open"/.test(h));
  assert.ok(h.indexOf('<b>' + prep.T.laterHead + '</b>') > 0);
  assert.ok(/class="ts-phases"/.test(h) && /<nav class="ts-steps" id="ts-steps" aria-label="제안 사전준비 단계">/.test(h));
  assert.ok(/<section class="ts-body" id="ts-body" aria-labelledby="ts-step-title">/.test(h));
  assert.ok(/<div id="ts-live" class="sr-only" role="status"><\/div>/.test(h));
  assert.ok(!/wf-stepper/.test(h), '옛 단계 막대 없음');
  assert.strictEqual((h.match(/id="pp-case-title"/g) || []).length, 1);
  const x = pt.caseHtml(model(view('IN_PROGRESS', { institution_name: '<b>x</b>' }), 99));
  assert.ok(x.indexOf('<b>x</b>') < 0 && /담당자 지정/.test(x), '이름은 이스케이프, 범위 밖 번호는 첫 단계');
});

test('협약 완료 건: 머리 배지는 협약 완료 하나, 작성 중 안내 줄은 없다(사용자 12-08)', function () {
  const v = view('WRITING', { board_result: 'PASSED' });
  const done = function (cells, extra) { return model(v, 0, Object.assign({ row: row({ cells: cells }) }, extra || {})); };
  [{ CEREMONY: { mark_cd: 'DONE' } }, { CEREMONY: { mark_cd: 'NA' }, AGREE_LEGAL: { mark_cd: 'DONE' } }].forEach(function (cells) {
    const m = done(cells);
    const head = prep.caseHeadHtml(m);
    assert.ok(head.indexOf('>협약 완료</span>') > 0 && head.indexOf('작성 중') < 0 && head.indexOf('이사회 가결') < 0);
    assert.ok(prep.caseNoticeHtml(m).indexOf('제안서 작성 중입니다.') < 0);
  });
  [done({ CEREMONY: { mark_cd: 'NA' } }),
   done({ CEREMONY: { mark_cd: 'DONE' }, RESULT: { mark_cd: 'LOST' } }),
   done({ CEREMONY: { mark_cd: 'DONE' } }, { access: { sections: { after: 'NONE' } } }),
   model(v, 0, { row: null })].forEach(function (m) {
    const head = prep.caseHeadHtml(m);
    assert.ok(head.indexOf('협약 완료') < 0 && head.indexOf('>작성 중</span>') > 0 && head.indexOf('이사회 가결') > 0);
    assert.ok(prep.caseNoticeHtml(m).indexOf('제안서 작성 중입니다.') < 0);   // 12-11: 문구 삭제(끝나지 않은 건도)
  });
});

test('prep.caseHtml(옛 한 장 화면)은 조각으로 나눈 뒤에도 같은 내용을 낸다', function () {
  const m = { view: view('IN_PROGRESS'), history: [], attach: null, role: '영업팀', meEmp: '1' };
  const h = prep.caseHtml(m);
  assert.ok(h.indexOf(prep.caseHeadHtml(m)) === 0);
  assert.ok(/wf-stepper/.test(h) && (h.match(/<li class="pp-task/g) || []).length === 6);
  assert.ok(h.indexOf(prep.taskItemHtml(prep.taskModel(TASKS[1], prep.tasksByCd(TASKS), m.view.viewer, 1), m)) > 0);
});

// ── 배선(정적) ──
test('배선: 표의 기관 이름 → prep.enterCase에 그 줄·값 이름표·조회 범위를 넘긴다', function () {
  assert.ok(/B\.hooks\.openCase\(str\(row\.bid_case_id\), str\(row\.institution_name\), \{ row: row, marks: B\.data \? B\.data\.marks : \[\], scope: B\.scope \}\);/.test(PB_SRC));
  assert.ok(/function enterCase\(bid, name, bd\) \{/.test(PREP_SRC));
  assert.ok(!/openFromBoard|is-steps/.test(PB_SRC + PREP_SRC + SRC), '옛 단계 틀 경로는 없다');
});

test('배선: paintCase는 preptask.caseHtml을 쓰고 없으면 옛 화면, 건을 새로 열면 단계 선택을 처음으로', function () {
  assert.ok(/if \(pt && pt\.caseHtml\) \{[\s\S]*?box\.innerHTML = pt\.caseHtml\(model\);[\s\S]*?\} else \{\s*box\.innerHTML = prep\.caseHtml\(model\);/.test(PREP_SRC));
  assert.ok(/if \(S\.stepIdx < 0\) S\.stepIdx = pt\.defaultIdx\(d\.view, model\.row, model\.marks\);/.test(PREP_SRC));
  ['function enterCase(bid, name, bd) {', 'function selectCase(id) {', 'prep.openCase = function (bid, flash) {', 'function toBoardState() {'].forEach(function (head) {
    const a = PREP_SRC.indexOf(head);
    assert.ok(a > 0, head);
    assert.ok(/resetSteps\(/.test(PREP_SRC.slice(a, a + 900)), head + ' → resetSteps');
  });
});

test('배선: 단계·구간·이전/다음·칸 체크 동작 이름이 화면과 처리 양쪽에 있다', function () {
  ['ts-phase', 'ts-prev', 'ts-next', 'mark', 'to-board-doc'].forEach(function (act) {
    assert.ok(SRC.indexOf('data-act="' + act + '"') >= 0, act + ' 화면');
    assert.ok(PREP_SRC.indexOf("case '" + act + "':") >= 0, act + ' 처리');
  });
  assert.ok(/if \(t\.classList\.contains\('ts-step'\)\) \{ selectStep\(/.test(PREP_SRC));
  assert.ok(/r\.addEventListener\('keydown', onStepKey\);/.test(PREP_SRC));
});

test('배선: 칸 체크는 표와 같은 주소·화면 이름표, 같은 값·저장 중이면 요청하지 않는다', function () {
  const a = PREP_SRC.indexOf('function onMark(cd, mark, via) {');
  const b = PREP_SRC.indexOf('// o.popup: 건을 연 경우에만 true(');
  assert.ok(a > 0 && b > a);
  const f = PREP_SRC.slice(a, b);
  assert.ok(/S\.markBusy\[cd\]\) return;/.test(f));
  assert.ok(/if \(!finish && cur\.mark === mark\) return;/.test(f) && /\.mark === mark\) return;   \/\/ 같은 값은 요청하지 않는다/.test(f));   // 탈락 마무리(12-13): 마무리는 같은 값이어도 보낸다
  assert.ok(/req\('PUT', base\(id\) \+ '\/board-checks\/' \+ encodeURIComponent\(cd\), pbd\.checkBody\(mark, cur\.revNo, finish\), finish \? ui\('prep_detail', pbd\.FIN_BUTTON\) : via \|\| ui\('prep_detail', 'dash_check'\)\)/.test(f));
  assert.ok(/row\.cells\[cd\] = prev;/.test(f), '실패하면 되돌린다');
  assert.ok(PB_SRC.indexOf("'/prep/board-checks/'") > 0, '표의 주소와 같다');
});

test('배선: preptask.js는 순수 함수만(문서·요청을 만지지 않는다), 스크립트 순서는 prep → prepboard → preptask', function () {
  assert.ok(!/document\.|fetch\(|addEventListener/.test(SRC));
  const a = HTML.indexOf('js/prep.js'), b = HTML.indexOf('js/prepboard.js'), c = HTML.indexOf('js/preptask.js');
  assert.ok(a > 0 && b > a && c > b);
  assert.ok(!/preptask\.mount|preptask\.onProfileChange/.test(APP_SRC), 'app.js는 preptask를 직접 부르지 않는다');
});

test('CSS: 구간 줄·상태 단추 규칙이 있고, 없앤 경로 2 규칙은 남지 않았다', function () {
  ['.ts-phases', '.ts-phase[aria-pressed="true"]', '.ts-marks', '.ts-mk[aria-pressed="true"]', '.ts-detail', '.ts-steps', '.ts-body', '.ts-pager'].forEach(function (sel) {
    assert.ok(HTML.indexOf(sel) > 0, sel);
  });
  ['#ts-root', '.ts-listv', '#ts-detail-pp', '#ts-detail-t', '.ts-t ', '.ts-ph '].forEach(function (sel) {
    assert.ok(HTML.indexOf(sel) < 0, sel + ' 없음');
  });
});

test('제안서 작성 구간: 제안 사전준비 구간에 안 끝난 단계를 찾는 openBefore는 남아 있지만, 새 4단계 본문에는 그 안내를 그리지 않는다(12-07)', function () {
  const v = view('IN_PROGRESS', { viewer: { is_assignee: true, can_request_plan_approval: true } });
  assert.deepStrictEqual(pt.openBefore(v, row(), MARKS), ['기관 정보 분석', '수익성분석', '금리승인', '출연금심의위원회', '이사회 개최 준비 및 결과']);
  const h = pt.bodyHtml(model(v, idxOf('PREP_PLAN')));
  assert.ok(h.indexOf('아직 안 끝난 단계') < 0 && h.indexOf('class="pp-next"') < 0);
  assert.ok(!/plan-ask/.test(h), '사전준비 승인 요청 단추는 없다(12-11)');
  assert.deepStrictEqual(pt.openBefore(v, null, MARKS), [], '표의 줄이 없으면 알리지 않는다');
  const done = TASKS.map(function (t) { return Object.assign({}, t, { state: 'DONE' }); });
  const cells = { NOTICE_CHECK: { mark_cd: 'DONE', rev_no: 1 } };
  ['FIN_COMMITTEE', 'BIZ_COMMITTEE', 'BOARD_SECRETARIAT', 'BOARD_AUDIT', 'BOARD_MONITOR', 'BOARD_COMPLIANCE'].forEach(function (c) { cells[c] = { mark_cd: c === 'BOARD_AUDIT' ? 'NA' : 'DONE' }; });
  assert.deepStrictEqual(pt.openBefore(view('IN_PROGRESS', { tasks: done }), row({ cells: cells }), MARKS), []);
  assert.ok(pt.bodyHtml(model(view('CANCELLED'), idxOf('PREP_PLAN'))).indexOf('아직 안 끝난 단계') < 0);
});

// ── 11-25 추가: [다음] 확인 팝업·입찰공고확인 본문·담당자 지정 ──
test('[다음]: 채운 강조 단추, 확인 팝업 문구는 다음 단계 이름을 담는다', function () {
  const h = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('FIN_COMMITTEE')));
  assert.ok(/<button type="button" class="ts-go" data-act="ts-next">다음: 출연금심의위원회</.test(h));
  const a = pt.nextAskHtml(idxOf('FIN_COMMITTEE'));
  assert.ok(/role="dialog" aria-modal="true"/.test(a));
  // 사실대로: 넘어가는 것만으로는 지금 단계가 완료로 표시되지 않는다(F7). '저장'했다고 말하지 않는다.
  assert.ok(a.indexOf('&#39;출연금심의위원회&#39; 단계로 넘어갑니다. 넘어가는 것만으로는 지금 단계가 완료로 표시되지 않습니다.') > 0 && a.indexOf('저장') < 0);
  assert.ok(/id="pp-nx-no">닫기</.test(a) && /id="pp-nx-ok" class="ts-go">넘어가기</.test(a));
  // 지금 단계가 이미 닫혔으면 첫 문장만
  const closedRow = row({ cells: { FIN_COMMITTEE: { mark_cd: 'DONE' } } });
  const closed = pt.nextAskHtml(idxOf('FIN_COMMITTEE'), { view: view('IN_PROGRESS'), row: closedRow, marks: MARKS });
  assert.ok(closed.indexOf('단계로 넘어갑니다.</p>') > 0 && closed.indexOf('완료로 표시되지 않습니다') < 0);
  const openRow = pt.nextAskHtml(idxOf('FIN_COMMITTEE'), { view: view('IN_PROGRESS'), row: row(), marks: MARKS });
  assert.ok(openRow.indexOf('완료로 표시되지 않습니다') > 0, '진행 중이면 닫히지 않은 것으로 본다');
  // 2단계에서 확인이 기록될 때만 다른 문안·단추
  const n2 = pt.nextAskHtml(1, { noticeDue: true });
  assert.ok(n2.indexOf('&#39;기관 정보 분석&#39; 단계로 넘어가면서 입찰공고확인을 &#39;확인 완료&#39;로 기록합니다. 누가·언제 확인했는지 남습니다.') > 0);
  assert.ok(/id="pp-nx-no">닫기</.test(n2) && /id="pp-nx-ok" class="ts-go">확인하고 넘어가기</.test(n2));
  const n2plain = pt.nextAskHtml(1, { noticeDue: false });
  assert.ok(n2plain.indexOf('입찰공고확인을') < 0 && />넘어가기</.test(n2plain), '기록 조건이 아니면(빠진 항목·담당 아님) 일반 문안');
  assert.strictEqual(pt.nextAskHtml(pt.STEPS.length - 1), '', '마지막 단계는 팝업 없음');
  assert.ok(/case 'ts-next': openNextAsk\(\); return;/.test(PREP_SRC) && /case 'pp-nx-ok': closeNextAsk\(true\); break;/.test(PREP_SRC));
  assert.ok(/if \(S\.nextAsk\) \{ e\.preventDefault\(\); closeNextAsk\(false\); return; \}/.test(PREP_SRC), 'Esc로 닫힌다');
});

test('noticeGaps·noticeOk: 누락·미확인 항목과 단계 완료 판정', function () {
  assert.deepStrictEqual(pt.noticeGaps(null), ['입찰 공고 자료 없음']);
  assert.deepStrictEqual(pt.noticeGaps({ notice: true, receiveTo: '2026-12-01' }, { hasLink: true }), []);
  assert.deepStrictEqual(pt.noticeGaps({ notice: true }, { hasLink: false }), ['접수 마감일 미확인', '공고 링크 없음']);
  assert.deepStrictEqual(pt.noticeGaps({ unknown: true }, {}), ['입찰 예정일 미상']);
  assert.deepStrictEqual(pt.noticeGaps({ check: true }, { unhandled: true }), ['공고일 확인 필요', '예정일이 지났는데 공고 상태 기록이 없음']);
  const s = pt.STEPS[1], v = view('IN_PROGRESS');
  const ok = row();   // 확인을 적은 줄
  const todo = row({ cells: { NOTICE_CHECK: { notice_status_name: '공고 확인', notice_ok: true } } });   // 누락은 없지만 아직 확인 전
  const gap = row({ cells: { NOTICE_CHECK: { notice_status_name: '공고 확인', notice_ok: false } } });
  assert.deepStrictEqual(pt.stepState(s, v, ok, MARKS), { glyph: 'done', text: '공고 확인, 확인 완료', cnt: '', closed: true });
  assert.strictEqual(pt.stepState(s, v, gap, MARKS).closed, false);
  assert.strictEqual(pt.stepState(s, v, gap, MARKS).text, '공고 확인, 확인 필요');
  assert.deepStrictEqual(pt.stepState(s, v, todo, MARKS), { glyph: '', text: '공고 확인, 확인 전', cnt: '', closed: false });
  // 표의 줄이 있으면 구간 숫자에 들어가고, 확인 전이면 '지금 할 단계'가 된다
  assert.strictEqual(pt.phaseModel(v, ok, MARKS, 0)[0].total, 7);
  assert.strictEqual(pt.phaseModel(v, null, MARKS, 0)[0].total, 6, '줄을 못 받았으면 세지 않는다');
  assert.strictEqual(pt.STEPS[pt.defaultIdx(v, todo, MARKS)].id, 'NOTICE_CHECK');
  // [다음]에서 확인을 적을 때: 누락 없음 + 담당 + 아직 확인 전
  assert.strictEqual(pt.noticeConfirmDue(1, v, todo, 'none', { state: 'ok', gaps: [] }), true);
  assert.strictEqual(pt.noticeConfirmDue(1, v, todo, 'none', { state: 'ok', gaps: ['공고 링크 없음'] }), false);
  assert.strictEqual(pt.noticeConfirmDue(1, v, ok, 'none', { state: 'ok', gaps: [] }), false, '이미 확인함');
  assert.strictEqual(pt.noticeConfirmDue(1, v, row({ can_check: false, cells: todo.cells }), 'none', { state: 'ok', gaps: [] }), false, '담당이 아님');
  assert.strictEqual(pt.noticeConfirmDue(1, v, todo, 'none', { state: 'none', gaps: [] }), false);
  assert.strictEqual(pt.noticeConfirmDue(2, v, todo, 'none', { state: 'ok', gaps: [] }), false, '다른 단계');
  assert.strictEqual(pt.STEPS[pt.defaultIdx(v, gap, MARKS)].id, 'NOTICE_CHECK');
  assert.strictEqual(pt.STEPS[pt.defaultIdx(v, ok, MARKS)].id, 'INST_ANALYSIS');
});

test('bodyHtml 입찰공고확인: 기관정보 내용(읽기 전용)·누락 목록·고칠 화면 세 곳 안내', function () {
  const todoRow = row({ cells: { NOTICE_CHECK: { notice_status_name: '공고 확인' } } });   // 아직 확인 전
  const g = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { row: todoRow, notice: { state: 'ok', html: '<div class="db-sec">공고 진행</div>', gaps: ['공고 링크 없음'] } }));
  assert.ok(g.indexOf('확인이 필요한 항목 1건') > 0 && g.indexOf('<li>공고 링크 없음</li>') > 0 && g.indexOf(pt.T.noticeGapsNo) > 0);
  assert.ok(g.indexOf('<div class="ts-notice"><div class="db-sec">공고 진행</div></div>') > 0);
  assert.strictEqual((g.match(/data-act="go-nav"/g) || []).length, 2);
  assert.ok(/data-nav="board">목표\/관심 기관 설정</.test(g) && /data-nav="notice">입찰 공고 현황</.test(g) && !/data-nav="map"/.test(g) && g.indexOf('지역별 공고현황') < 0);
  assert.ok(!/data-act="mark"/.test(g), '이 단계에서는 고치지 않는다');
  const ok = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { row: todoRow, notice: { state: 'ok', html: '', gaps: [] } }));
  assert.ok(ok.indexOf('공고 자료(입찰 예정일·공고일·접수 마감일·공고 링크)에 빠진 것이 없습니다.</span>') > 0 && noCond(ok).indexOf('[다음]을 누르면') < 0 && ok.indexOf('확인이 필요한 항목') < 0, '[다음]·기록 설명은 완료 조건 줄로 옮겼다');
  assert.ok(noCond(ok).indexOf('class="ts-okline"') > 0 && noCond(ok).indexOf('is-note') < 0 && ok.indexOf('누락되거나 미확인인') < 0, 'G=0·B=0이면 초록 줄(체크 글리프)');
  assert.ok(ok.indexOf('<dt>공고 상태</dt>') < 0 && g.indexOf('<dt>공고 상태</dt>') < 0, '2단계 본문에 머리 줄 공고 상태가 없다');
  const viewer = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { row: row({ can_check: false, cells: todoRow.cells }), notice: { state: 'ok', html: '', gaps: [] } }));
  assert.ok(viewer.indexOf(pt.T.noticeOkView) > 0, '담당이 아니면 기록은 담당이 남긴다고 알린다');
  // 확인을 적은 뒤: 누가·언제 + [확인 취소](담당만)
  const done = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { notice: { state: 'ok', html: '', gaps: [] } }));
  assert.ok(done.indexOf('확인 완료') > 0 && done.indexOf('1대리 2026-11-24') > 0 && done.indexOf(pt.T.noticeOk) < 0);
  assert.ok(/data-act="mark" data-col="NOTICE_CHECK" data-mk="NONE">확인 취소</.test(done));
  assert.ok(!/확인 취소/.test(pt.bodyHtml(model(view('IN_PROGRESS'), 1, { row: row({ can_check: false }), notice: { state: 'ok', html: '', gaps: [] } }))));
  assert.ok(/c\.pt\.noticeConfirmDue\(S\.stepIdx, c\.v, c\.row, [^)]*\)\) onMark\('NOTICE_CHECK', 'DONE', ui\('prep_detail', 'notice_confirm'\)\);/.test(PREP_SRC), '[다음] 확인에서 기록한다');
  const none = pt.bodyHtml(model(view('IN_PROGRESS'), 1));
  assert.ok(none.indexOf(pt.T.noticeNoRec) > 0);
  assert.ok(/function noticeInfo\(v, row\) \{/.test(PREP_SRC) && PREP_SRC.indexOf("button>/g, '').replace(") > 0, '실은 내용에서 단추를 걷는다');
});

test('담당자 지정: 끝난 뒤 이 화면에서 [담당자 변경…](여러 명), 결재 없는 시작 창은 누른 사람이 기본 선택', function () {
  const two = view('IN_PROGRESS', { assignees: [{ emp_no: '1', name: '1대리' }, { emp_no: '2', name: '배지아' }] });
  const d = pt.bodyHtml(model(two, 0));
  assert.ok(/data-act="assignee-change">담당자 변경…</.test(d) && !/data-nav="team"/.test(d), '다른 화면으로 보내지 않는다');
  assert.ok(/담당 2명/.test(d) && /<b>1대리<\/b>/.test(d) && /<b>배지아<\/b>/.test(d));
  // 담당자도 영업팀장도 아니면 단추 없이 안내만, 영업팀장은 담당이 아니어도 요청할 수 있다
  const other = view('IN_PROGRESS', { viewer: { is_assignee: false } });
  assert.ok(!/data-act="assignee-change"/.test(pt.bodyHtml(model(other, 0))) && pt.bodyHtml(model(other, 0)).indexOf(pt.T.changeAssigneeView) > 0);
  assert.ok(/data-act="assignee-change"/.test(pt.bodyHtml(model(other, 0, { role: '영업팀장' }))));
  // 차이 계산과 창 상태: 바뀐 사람이 없거나 사유가 없으면 요청할 수 없다
  assert.deepStrictEqual(prep.assigneeDiff(['1', '2'], ['2', '3']), { add: ['3'], remove: ['1'] });
  const ms = function (sel, reason) { return prep.modalState({ kind: 'open', change: true, cur: ['1'], sel: sel, reason: reason, candState: 'ok' }, false); };
  assert.strictEqual(ms(['1'], '사유').canGo, false);
  assert.strictEqual(ms(['1'], '사유').why, prep.T.changeWhySame);
  assert.strictEqual(ms(['1', '2'], '').canGo, false);
  assert.strictEqual(ms(['1', '2'], '인사 이동').canGo, true);
  assert.strictEqual(ms([], '인사 이동').canGo, false);
  assert.strictEqual(prep.modalGoLabel('open', false, true), '담당자 변경');
  assert.strictEqual(prep.modalGoLabel('open', false, true, undefined, true), '변경 결재 요청');
  assert.ok(prep.modalHtml({ kind: 'open', change: true, approval: true, cur: ['1'], sel: ['1'], reason: '', candState: 'ok', cands: [] }, {}).indexOf('변경 결재 요청') > 0);
  assert.ok(prep.modalTitle('open', { name: '청주시', change: true }).indexOf('담당자 변경 — 청주시') === 0);
  assert.ok(prep.modalBodyHtml({ kind: 'open', change: true, cur: ['1'], sel: ['1'], reason: '', candState: 'ok', cands: [] }, {}).indexOf('변경 사유 (필수)') > 0);
  // 결재 없이 바로 반영 + 쪽지함 알림(사용자 11-25 답) — 옛 결재 요청 주소로 보내지 않는다
  assert.ok(/req\('POST', base\(S\.selected\) \+ '\/assignees\/change', \{ add_emp_nos: d\.add, remove_emp_nos: d\.remove, reason: reason \}, ui\('prep_detail', 'assignee_change'\)\)/.test(PREP_SRC));
  assert.ok(PREP_SRC.indexOf("'/approval-requests/assignee-change'") < 0);
  assert.strictEqual(prep.T.okChangeReq({ notified_count: 2 }), '담당자를 바꿨습니다. 쪽지함으로 2명에게 알렸습니다.');
  assert.strictEqual(prep.T.okChangeReq({ notified_count: 0 }), '담당자를 바꿨습니다.');
  // 목표 건은 결재 요청만 만든다 — 바뀐 것처럼 말하지 않는다(mode: APPROVAL), 즉시형·시연 자동 승인은 기존 문구
  assert.strictEqual(prep.T.okChangeReq({ mode: 'APPROVAL', req_id: 7 }), '담당자 변경을 요청했습니다. 팀장 결재 뒤에 반영됩니다.');
  assert.strictEqual(prep.T.okChangeReq({ mode: 'DIRECT', notified_count: 1 }), '담당자를 바꿨습니다. 쪽지함으로 1명에게 알렸습니다.');
  assert.strictEqual(prep.T.okChangeReq({ mode: 'AUTO' }), '담당자를 바꿨습니다.');
  const apprBody = prep.modalBodyHtml({ kind: 'open', change: true, approval: true, cur: ['1'], sel: ['1'], reason: '', candState: 'ok', cands: [] }, {});
  assert.ok(apprBody.indexOf(prep.T.changeNoteApproval) > 0 && apprBody.indexOf(prep.T.changeNote) < 0);
  assert.ok(apprBody.indexOf('다른 팀 담당자가 있거나 팀을 정할 수 없어 팀장 결재 뒤 반영되고') > 0);
  assert.ok(pt.T.changeAssigneeNoteApproval.indexOf('결재') > 0 && pt.T.changeAssigneeNoteApproval.indexOf('승인') < 0);
  assert.ok(pt.T.changeAssigneeNoteDirect.indexOf('바로 반영') > 0 && pt.T.changeAssigneeNoteDirect.indexOf('결재') < 0);
  // 분기: 목표 건(APPROVAL)은 결재 문구, 그 밖은 즉시 문구 — 옛 긴 설명은 화면에서 뺐다
  const PT_SRC = src('js/preptask.js');
  assert.ok(PT_SRC.indexOf("vw.assignee_change_mode === 'APPROVAL' ? T.changeAssigneeNoteApproval : T.changeAssigneeNoteDirect") > 0);
  assert.ok(PT_SRC.indexOf('changeAssigneeNote:') < 0 && PT_SRC.indexOf('T.changeAssigneeNote ') < 0);
  assert.ok(/if \(m\.direct && !m\.change && !m\.sel\.length\) \{ const me = myEmp\(\);/.test(PREP_SRC));
  assert.ok(/team: N\.TEAM_ID/.test(PREP_SRC) && /board: N\.DASH_ID/.test(PREP_SRC));
});

test('목표 건 담당자 변경: viewer.assignee_change_mode DIRECT 이면 바로 반영 안내와 [담당자 변경…] 단추', function () {
  const v = view('IN_PROGRESS', { viewer: { is_assignee: true, assignee_change_mode: 'DIRECT', watch_case: false } });
  const b = pt.bodyHtml(model(v, 0));
  assert.ok(b.indexOf('담당자 변경은 바로 반영됩니다.') > 0 && b.indexOf(pt.T.changeAssigneeNoteApproval) < 0);
  assert.ok(/data-act="assignee-change">담당자 변경…</.test(b));
});

// ── 11-25 추가: 3단계 펼침형 ──
const SUM_VIEW = { cur_ver: 2, viewer: { can_edit: true },
  tpl: { keys: [{ key: 'inst_name', label: '기관명', kind: 'FACT' }, { key: 'budget', label: '예산 규모', kind: 'TEXT' }, { key: 'overview', label: '기관 현황', kind: 'LIST' },
                { key: 'biz', label: '기관 주요 사업', kind: 'TABLE' }, { key: 'fund', label: '예산 운영 방식', kind: 'TABLE' }, { key: 'years', label: '연도별 예상', kind: 'TABLE' }] },
  content: { fields: { inst_name: { val: '청주시<b>' }, budget: { val: '3조 2천억', note: '2026 예산서 3쪽' } }, lists: { overview: ['인구 85만', ''] },
    tables: { biz: { rows: [{ group: '복지', sub: '돌봄', lines: ['통합 돌봄 확대'] }] }, fund: { rows: [{ kind: '일반회계', lines: [{ lv: 0, text: '평잔 운용' }, { lv: 1, text: '정기예금' }] }] },
      years: { unit: '억원', from: 2027, to: 2028, end: 2028, mmda: { 2027: '120', 2028: '130' }, income: { 2027: '3.1' }, notes: ['가정: 금리 2.5%'] } } } };

test('summaryHtml: 기관 정보 요약을 읽기용 표로 — 칸 순서 그대로, 값은 이스케이프, 안 쓴 양식은 안내', function () {
  const h = pt.summaryHtml(SUM_VIEW);
  assert.ok(h.indexOf('<th scope="row">기관명</th><td>청주시&lt;b&gt;</td>') > 0);
  assert.ok(h.indexOf('<th scope="row">예산 규모</th><td>3조 2천억 <span class="ts-note">(2026 예산서 3쪽)</span></td>') > 0);
  assert.ok(h.indexOf('<h4 class="ts-doc-h">기관 현황</h4><ul class="ts-doc-l"><li>인구 85만</li></ul>') > 0, '빈 줄은 뺀다');
  assert.ok(h.indexOf('<th scope="row">복지</th><td>돌봄</td><td><ul><li>통합 돌봄 확대</li></ul></td>') > 0);
  assert.ok(h.indexOf('<li>- 정기예금</li>') > 0);
  assert.ok(h.indexOf('<th scope="col">2027</th><th scope="col">2028</th>') > 0 && h.indexOf('<td class="m">130</td>') > 0);
  assert.ok(h.indexOf('<li>가정: 금리 2.5%</li>') > 0);
  assert.ok(h.indexOf('기관명') < h.indexOf('기관 현황') && h.indexOf('기관 현황') < h.indexOf('기관 주요 사업'));
  assert.ok(pt.summaryHtml(Object.assign({}, SUM_VIEW, { cur_ver: 0 })).indexOf(pt.T.sumEmpty) > 0);
  assert.strictEqual(pt.summaryHtml(null), '');
});

test('3단계 펼침형: 안 끝난 과제는 내용이 펼쳐지고 [수정하기], 끝난 과제는 접히고 [다시 보기]', function () {
  const docs = { T1: { state: 'ok', html: '<table class="ts-doc"></table>' }, T2: { state: 'ok', html: '<div class="hc">카드</div>' } };
  const h = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('INST_ANALYSIS'), { docs: docs, foldOpen: {} }));
  assert.strictEqual((h.match(/<li class="pp-task/g) || []).length, 2);
  // T1 = 완료 → 접힘
  assert.ok(/data-act="doc-toggle" data-task="T1" aria-expanded="false">다시 보기</.test(h));
  assert.ok(h.indexOf('<table class="ts-doc"></table>') < 0, '접힌 과제의 내용은 그리지 않는다');
  // T2 = 할 일 → 펼침 + 수정하기 + 완료로 표시
  assert.ok(/<div class="ts-fold" tabindex="0" role="region" aria-label="기관장 프로필 내용"><div class="hc">카드<\/div><\/div>/.test(h));
  assert.ok(/data-act="doc-edit" data-task="T2"[^>]*>수정하기</.test(h) && /data-act="check" data-task="T2"/.test(h));
  assert.ok(h.indexOf(pt.T.foldCheckHint) > 0 && h.indexOf('작성 화면은 준비 중') < 0);
  assert.ok(/<span class="pp-acts">/.test(h));
  // 다시 펴면 내용과 [접기]
  const o = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('INST_ANALYSIS'), { docs: docs, foldOpen: { T1: true } }));
  assert.ok(o.indexOf('<table class="ts-doc"></table>') > 0 && /aria-expanded="true">접기</.test(o));
  // 불러오는 중·실패
  const l = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('INST_ANALYSIS'), { docs: { T2: { state: 'loading' } } }));
  assert.ok(l.indexOf(pt.T.docLoading) > 0);
  // 담당이 아니면 [수정하기] 없음
  const ro = pt.bodyHtml(model(view('IN_PROGRESS', { viewer: { is_assignee: false } }), idxOf('INST_ANALYSIS'), { docs: docs }));
  assert.ok(!/data-act="doc-edit"/.test(ro) && ro.indexOf(prep.T.roText) < 0);
});

test('3단계 펼침형: 기관 정보 요약은 확정 판이 있어야 [완료로 표시]를 그린다(12-11)', function () {
  const todo = TASKS.map(function (t) { return t.task_cd === 'T1' ? Object.assign({}, t, { state: 'TODO', can_check: true, can_uncheck: false }) : t; });
  const v = Object.assign(view('IN_PROGRESS'), { tasks: todo });
  const draw = function (t1) { return pt.bodyHtml(model(v, idxOf('INST_ANALYSIS'), { docs: { T1: t1, T2: { state: 'ok', html: 'x' } } })); };
  const no = draw({ state: 'ok', html: 'y', empty: false, confirmed: false });
  assert.ok(no.indexOf('data-act="check" data-task="T1"') < 0 && no.indexOf(pt.T.foldNeedConfirm) > 0);
  assert.ok(/data-act="doc-edit" data-task="T1"[^>]*>수정하기</.test(no) && /data-act="check" data-task="T2"/.test(no), '[수정하기]와 다른 과제 단추는 그대로');
  const yes = draw({ state: 'ok', html: 'y', empty: false, confirmed: true });
  assert.ok(/data-act="check" data-task="T1"/.test(yes) && yes.indexOf(pt.T.foldNeedConfirm) < 0);
  assert.ok(PREP_SRC.indexOf("confirmed: sm.state === 'ok' && !!(sm.view && sm.view.confirmed)") > 0);
  assert.strictEqual(prep.ERR_BY_CODE.SUMMARY_NOT_CONFIRMED.after, 'reload');
});

test('3단계 배선: 양식 창·기관장 카드 연결, 건을 바꾸면 펼침 상태를 버린다', function () {
  assert.ok(/case 'doc-edit': onDocEdit\(cd, t\); return;/.test(PREP_SRC) && /case 'doc-toggle':/.test(PREP_SRC));
  assert.ok(/root\.instSummary\.open\(\{/.test(PREP_SRC) && /hc\.onPaneClick\(st === 'none' \? 'add-head' : 'edit', hcEnv\);/.test(PREP_SRC));
  assert.ok(/req\('GET', base\(id\) \+ '\/forms\/INST_SUMMARY', undefined, ui\('prep_form', 'form_open'\)\)/.test(PREP_SRC));
  assert.ok(/S\.sum = null; S\.foldOpen = \{\};/.test(PREP_SRC));
  const a = HTML.indexOf('js/dlg.js'), b = HTML.indexOf('js/instsummary.js');
  assert.ok(a > 0 && b > a, 'instsummary.js는 dlg.js 뒤에 실린다');
  ['.ts-fold {', '.ts-doc {', '.isf-state {', '.pp-acts {'].forEach(function (sel) { assert.ok(HTML.indexOf(sel) > 0, sel); });
});

// ── 11-25 추가: 4·7단계 수익성 분석표 → 이사회 자료 ──
test('7단계 이사회 자료: 채워진 표(읽기 전용)·상태·[표별 확인·제출하러 가기], 자료가 없으면 4단계 안내', function () {
  const ok = pt.bodyHtml(model(SB(), idxOf('BOARD_DOC'), { board: { state: 'ok', id: 12, statusName: '작성 중', snapNo: 3, saved: '1대리 · 11-25 10:40', confirmed: false, html: '<div class="bd-m-ro-tables">표</div>' } }));
  assert.ok(/<dt>자료 상태<\/dt><dd>작성 중<\/dd>/.test(ok) && /<dt>버전<\/dt><dd><span class="m">3<\/span><\/dd>/.test(ok) && ok.indexOf('1대리 · 11-25 10:40') > 0);
  assert.ok(/class="pp-next-btn" data-act="to-board-doc" data-mat="12">표별 확인·제출하러 가기</.test(ok));
  assert.ok(/<div class="ts-fold ts-board" tabindex="0" role="region" aria-label="이사회 자료 내용"><div class="bd-m-ro-tables">표<\/div><\/div>/.test(ok));
  assert.ok(/data-task="T5"/.test(ok), '이사회 자료 과제 줄도 그대로');
  const cf = pt.boardBlockHtml({ state: 'ok', id: 12, statusName: '확정', snapNo: 4, confirmed: true, html: 'x' });
  assert.ok(cf.indexOf(pt.T.boardConfirmed) > 0 && />이사회 자료 열기</.test(cf) && !/pp-next-btn/.test(cf));
  const none = pt.boardBlockHtml({ state: 'none' });
  assert.ok(none.indexOf('제안 사전준비 4단계에서 수익성 분석표(xlsx)를 올리면') > 0 && /data-act="to-board-doc">이사회 자료 작성 열기</.test(none));
  assert.ok(pt.boardBlockHtml({ state: 'err' }).indexOf(pt.T.boardErr) > 0);
  assert.ok(pt.boardBlockHtml(undefined).indexOf(pt.T.docLoading) > 0);
  const p = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('PROFIT'), { attach: [] }));
  assert.ok(p.indexOf('이사회 자료 초안이 자동으로 만들어집니다') > 0);
});

test('4·7단계 배선: 올린 뒤 자동 초안(자료 만들기 → 엑셀 채우기 → 버전 저장), 제출·확정 자료는 건드리지 않음, 자료 바로 열기', function () {
  const a = PREP_SRC.indexOf('function autoBoardDraft(id, file) {'), b = PREP_SRC.indexOf('// 7단계 본문: 이 건의 이사회 자료');
  assert.ok(a > 0 && b > a);
  const f = PREP_SRC.slice(a, b);
  assert.ok(f.indexOf('.xlsx$/i.test(') > 0, 'xlsx만');
  assert.ok(f.indexOf("mat.createMaterial(bfetch, { bidCaseId: id, year: new Date().getFullYear() }, AUTO)") > 0);
  assert.ok(f.indexOf("if (str(d.status_cd) !== 'DRAFT' && str(d.status_cd) !== 'PREP') return { kind: 'locked' };") > 0);
  assert.ok(f.indexOf('bw.upload(bfetch,') > 0 && f.indexOf('bw.adoptManual(bw.buildState(') > 0 && f.indexOf('bw.saveBody(ws, baseVals, d.current_snap,') > 0 && f.indexOf('bw.postSnapshot(bfetch, mid, body, AUTO)') > 0);
  assert.ok(f.indexOf("const AUTO = ui('prep_detail', 'profit_upload');") > 0 && f.indexOf('matOfCase(id, AUTO)') > 0 && f.indexOf('mat.loadMaterial(bfetch, mid, AUTO.screen, AUTO.button)') > 0, '자동 초안의 네 호출은 모두 사전준비 상세 이름표');
  const la = PREP_SRC.indexOf('function loadMat(id) {'), lb = PREP_SRC.indexOf('function stepBoard() {');
  assert.ok(la > 0 && lb > la);
  const lm = PREP_SRC.slice(la, lb);
  assert.ok(lm.indexOf("const VIA = ui('prep_detail', 'board_view');") > 0 && lm.indexOf('matOfCase(id, VIA)') > 0
    && lm.indexOf('mat.loadMaterial(bfetch, f.item.material_id, VIA.screen, VIA.button)') > 0, '7단계 이사회 자료 보기는 사전준비 상세 이름표');
  assert.ok(PREP_SRC.indexOf('autoBoardDraft(id, f).then(function (r) {') > 0, '파일 올리기 성공 뒤에 부른다');
  assert.ok(PREP_SRC.indexOf('root.board.openMaterial(Number(mid))') > 0);
  const BOARD_SRC = src('js/board.js'), MAT_SRC = src('js/board-material.js');
  assert.ok(BOARD_SRC.indexOf('board.openMaterial = function (id) {') > 0 && BOARD_SRC.indexOf('root.app.openNavItem(root.nav.BOARD_ID)') > 0);
  assert.ok(MAT_SRC.indexOf('if (env.write && env.write.dirty && env.write.dirty() > 0) return false;') > 0, '저장 안 한 값이 있으면 열지 않는다');
  ['draftSaved', 'draftSame', 'draftLocked', 'draftFail'].forEach(function (k) { assert.ok(pt.T[k], k); });
  assert.strictEqual(pt.T.draftSaved(4), '이사회 자료 초안을 버전 4(으)로 저장했습니다. 제안 사전준비 7단계에서 표별로 확인하세요.');
});

// ── 11-25 추가(2): 입찰 자료확인 구간 보강 ──
test('2단계 확인 항목: 공고 진행(마감·입찰 없음은 붉은 줄)·공고 원본 파일(없으면 붉은 줄), 체크 모양', function () {
  const files = { known: true, n: 1 };
  const recv = pt.noticeChecks({ phase: 'receiving', receiveTo: '2026-12-10', deadlineDays: 15 }, '', files, { canUpload: true });
  assert.deepStrictEqual(recv.map(function (c) { return [c.label, c.bad]; }), [['공고 진행', false], ['공고 원본 파일', false]]);
  assert.ok(recv[0].text.indexOf('접수 중 · 마감 2026-12-10 (D-15)') === 0 && recv[1].text === '있음 · 1개');
  const past = pt.noticeChecks({ phase: 'awaiting', receiveTo: '2026-11-20', deadlineDays: -5 }, '', { known: true, n: 0 }, { canUpload: true });
  assert.strictEqual(past[0].bad, true);
  assert.ok(past[0].text.indexOf('마감 — 접수 마감이 지났습니다(마감 2026-11-20)') === 0);
  assert.deepStrictEqual([past[1].bad, past[1].text], [true, pt.T.fileNone]);
  assert.strictEqual(pt.noticeChecks(null, 'CLOSED', files)[0].text, pt.T.progRec.CLOSED, '담당자가 적은 공고 상태 기록이 먼저');
  assert.strictEqual(pt.noticeChecks({ phase: 'receiving' }, 'NO_BID', files)[0].bad, true);
  assert.strictEqual(pt.noticeChecks({ phase: 'unknown', late: true, since: 45 }, '', files)[0].bad, true);
  assert.strictEqual(pt.noticeChecks({ phase: 'unknown', late: false, since: 5 }, '', files)[0].bad, false);
  assert.deepStrictEqual([pt.noticeChecks(null, '', files)[0].text, pt.noticeChecks(null, '', files)[0].bad], [pt.T.progNone, false]);
  assert.strictEqual(pt.noticeChecks(null, '', { known: false })[1].text, pt.T.fileUnknown);
  assert.strictEqual(pt.noticeChecks(null, '', { known: true, n: 0 }, { canUpload: false })[1].text, pt.T.fileNoneView);
  const h = pt.noticeChecksHtml(past);
  assert.strictEqual((h.match(/<li class="is-bad">/g) || []).length, 2);
  assert.strictEqual((h.match(/class="ts-ck"/g) || []).length, 2, '줄마다 체크 모양');
  assert.strictEqual(pt.noticeChecksHtml([]), '');
  // 본문: 확인 항목이 누락 목록·기관정보 내용보다 위, 원본 파일 묶음이 있다
  const b = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { notice: { state: 'ok', gaps: [], html: '<div>공고</div>', checks: past }, noticeFiles: '<div class="pp-files" data-kind="NOTICE"></div>',
    row: row({ cells: { NOTICE_CHECK: { notice_status_name: '공고 확인', notice_ok: true } } }) }));
  const bn = noCond(b);   // 제목 아래 완료 조건 줄을 뺀 본문
  assert.ok(bn.indexOf('class="ts-chk"') > 0 && bn.indexOf('class="ts-chk"') < bn.indexOf('class="ts-okline is-note"') && bn.indexOf('class="ts-okline is-note"') < bn.indexOf('class="ts-notice"'));
  assert.ok(b.indexOf('class="ts-okline is-note"') < b.indexOf('class="ts-chk"'), '완료 조건 줄은 제목 바로 아래, 확인 항목보다 위');
  // B>0·G=0: 초록 대신 중립 줄 — 범위를 밝히고 '누락되거나 미확인인' 단언을 하지 않는다
  assert.ok(b.indexOf('위에 붉게 표시한 2건은 확인만 하면 됩니다.') > 0 && b.indexOf('[다음]을 누르면 &#39;확인 완료&#39;로 기록됩니다') < 0 && b.indexOf('누락되거나 미확인인') < 0 && bn.indexOf('class="ts-okline"') < 0);
  const bView = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { notice: { state: 'ok', gaps: [], html: '', checks: past }, row: row({ can_check: false, cells: { NOTICE_CHECK: { notice_status_name: '공고 확인' } } }) }));
  assert.ok(bView.indexOf(pt.T.noticeNoteView(2)) > 0);
  // G>0: 주황만, 초록·중립 줄은 없다
  const bGap = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { notice: { state: 'ok', gaps: ['공고 링크 없음'], html: '', checks: past }, row: row({ cells: { NOTICE_CHECK: { notice_status_name: '공고 확인' } } }) }));
  assert.ok(bGap.indexOf('class="ts-gaps"') > 0 && noCond(bGap).indexOf('ts-okline') < 0);
  assert.ok(/\.ts-okline\.is-note \{ color:var\(--fg\)/.test(HTML) && /\.ts-name \{ white-space:normal/.test(HTML));
  assert.ok(b.indexOf('>공고 원본 파일</h4><div class="pp-files" data-kind="NOTICE">') > 0);
  assert.ok(/\.ts-chk li\.is-bad \{ color:var\(--red\)/.test(HTML));
  assert.ok(pt.bodyHtml(model(view('IN_PROGRESS'), 1)).indexOf(pt.T.filesLater) > 0, '첨부 목록을 못 받았으면 안내만');
});

// ── 11-25 밤: 기관 정보 미확인(금고 은행·약정 기간·기관장)은 붉게 알리기만 하고 막지 않는다 ──
test('2단계 확인 항목: 금고 은행·약정 기간·기관장 미확인은 붉은 줄(막지 않음), 값이 있거나 못 불러왔으면 줄 없음', function () {
  const files = { known: true, n: 1 };
  const base = pt.noticeChecks({ phase: 'receiving', receiveTo: '2026-12-10', deadlineDays: 15 }, '', files, { canUpload: true });
  const all = pt.noticeChecks({ phase: 'receiving', receiveTo: '2026-12-10', deadlineDays: 15 }, '', files, { canUpload: true }, { bank: false, term: false, chief: false });
  assert.strictEqual(all.length, base.length + 3);
  assert.deepStrictEqual(all.slice(base.length).map(function (c) { return [c.label, c.text, c.bad]; }),
    [['금고 은행', '미확인', true], ['약정 기간', '미확인', true], ['기관장', '미확인', true]]);
  // 값이 있으면 줄을 더하지 않는다(초록 줄도 없다) / 못 불러왔으면(undefined) 세지 않는다
  assert.strictEqual(pt.noticeChecks(null, '', files, {}, { bank: true, term: true, chief: true }).length, base.length);
  assert.strictEqual(pt.noticeChecks(null, '', files, {}, { bank: undefined, term: undefined, chief: undefined }).length, base.length);
  assert.strictEqual(pt.noticeChecks(null, '', files, {}).length, base.length, 'inst를 안 넘기면 예전과 같다');
  assert.deepStrictEqual(pt.noticeChecks(null, '', files, {}, { bank: false }).slice(base.length).map(function (c) { return c.label; }), ['금고 은행']);
  // 붉은 줄 수 B가 그만큼 늘고 중립 줄 숫자도 늘며, 목록은 sr-only '(확인하세요)'
  const sub = base.filter(function (c) { return c.bad; }).length;
  assert.strictEqual(all.filter(function (c) { return c.bad; }).length, sub + 3);
  assert.ok(pt.noticeChecksHtml(all).split('(확인하세요)').length - 1 >= 3);
  const b = pt.bodyHtml(model(view('IN_PROGRESS'), 1, { notice: { state: 'ok', gaps: [], html: '', checks: all }, row: row({ cells: { NOTICE_CHECK: { notice_status_name: '공고 확인', notice_ok: true } } }) }));
  assert.ok(b.indexOf(pt.T.noticeNote(sub + 3)) > 0 || b.indexOf('위에 붉게 표시한 ' + (sub + 3) + '건') > 0);
  // [다음] 확인 가능 여부는 그대로 — noticeGaps·noticeConfirmDue는 inst를 모른다
  const v = view('IN_PROGRESS');
  const todo = row({ can_check: true, cells: { NOTICE_CHECK: { notice_ok: true } } });
  assert.strictEqual(pt.noticeConfirmDue(1, v, todo, 'none', { state: 'ok', gaps: [] }), true);
  assert.ok(/\bunknown: \(?inst|ni\.inst/.test(PREP_SRC) && PREP_SRC.indexOf('function instFacts(') > 0, 'prep.js가 기관 정보 판정을 넘긴다');
});

test('3단계: 과제 이름은 화면에서 바꿔 보이고, 한 번도 저장하지 않았으면 [작성 시작]', function () {
  assert.strictEqual(prep.T1_NAME, '기관 선정 입찰참여 관련 요약');
  assert.ok(/if \(t && t\.task_cd === 'T1'\) t\.name = prep\.T1_NAME;/.test(PREP_SRC));
  const todo = TASKS.map(function (t) { return t.task_cd === 'T1' ? Object.assign({}, t, { state: 'TODO', can_check: true, name: prep.T1_NAME }) : t; });
  const v = view('IN_PROGRESS', { tasks: todo });
  const empty = pt.bodyHtml(model(v, idxOf('INST_ANALYSIS'), { docs: { T1: { state: 'ok', html: '', empty: true }, T2: { state: 'ok', html: 'x' } } }));
  assert.ok(/data-act="doc-edit" data-task="T1"[^>]*>작성 시작</.test(empty) && /data-act="doc-edit" data-task="T2"[^>]*>수정하기</.test(empty));
  assert.ok(/data-task="T1" aria-describedby="ts-wn-T1"/.test(empty) && empty.indexOf('<p class="ts-note" id="ts-wn-T1">' + pt.T.docWriteNote + '</p>') > 0, '판이 없을 때 T1 단추 아래에 저장 안내');
  assert.ok(empty.indexOf('ts-wn-T2') < 0, '안내는 T1만');
  assert.ok(empty.indexOf('기관 선정 입찰참여 관련 요약') > 0);
  const filled = pt.bodyHtml(model(v, idxOf('INST_ANALYSIS'), { docs: { T1: { state: 'ok', html: 'y', empty: false } } }));
  assert.ok(/data-act="doc-edit" data-task="T1"[^>]*>수정하기</.test(filled) && filled.indexOf('ts-wn-T1') < 0 && filled.indexOf('>작성 시작<') < 0);
  assert.ok(/empty: sm\.state === 'ok' && !\(Number\(sm\.view && sm\.view\.cur_ver\) > 0\)/.test(PREP_SRC));
});

test('4단계 파일 표: 열은 파일명·상태·개인정보 검사·담당자·수정시간, 가운데 정렬, 종류별 목록', function () {
  const rows = [
    { attach_id: 1, task_cd: 'T3', name: '수익성.xlsx', size_bytes: 10, valid: true, confirmed: true, pii_state: 'CHECKED', uploaded_by: { emp_no: '1', name: '1대리' }, uploaded_at: '2026-11-25T09:02:00+09:00' },
    { attach_id: 2, task_cd: 'NOTICE', name: '공고문.pdf', size_bytes: 10, valid: true, pii_state: 'CHECKED', uploaded_by: { emp_no: '1', name: '1대리' }, uploaded_at: '2026-11-25T09:05:00+09:00' },
  ];
  const vw = { is_assignee: true, can_upload: true };
  const t3 = prep.filesHtml({ rows: rows, viewer: vw, meEmp: '1' });
  const heads = (t3.match(/<th scope="col"[^>]*>(?:<span class="sr-only">)?([^<]+)/g) || []).map(function (x) { return x.replace(/^.*>/, ''); });
  assert.deepStrictEqual(heads, ['파일명', '상태', '개인정보 검사', '담당자', '수정시간', '동작']);
  assert.ok(t3.indexOf('수익성.xlsx') > 0 && t3.indexOf('공고문.pdf') < 0, '수익성 분석표 목록에 다른 종류가 섞이지 않는다');
  assert.ok(t3.indexOf('이상 없음') > 0 && /data-act="upload" data-kind="T3"/.test(t3));
  const nt = prep.filesHtml({ rows: rows, viewer: vw, meEmp: '1', task: 'NOTICE', title: '', empty: '없음' });
  assert.ok(nt.indexOf('공고문.pdf') > 0 && nt.indexOf('수익성.xlsx') < 0 && /data-act="upload" data-kind="NOTICE"/.test(nt));
  assert.ok(!/data-act="setconfirm"/.test(nt) && nt.indexOf('>보관<') > 0, '확정본 지정은 수익성 분석표에만');
  assert.ok(prep.filesHtml({ rows: [], viewer: vw, task: 'BOARD_ADD', empty: '추가 자료 없음' }).indexOf('추가 자료 없음') < 0 && prep.filesHtml({ rows: [], viewer: vw, task: 'BOARD_ADD' }).indexOf('class="tb-empty"') > 0, '빈 표는 문장 없이 빈 행');
  // 올리는 중 표시는 그 종류에만, 단추는 모두 잠근다
  const busy = prep.filesHtml({ rows: [], viewer: vw, task: 'NOTICE', uploading: 'T3' });
  assert.ok(busy.indexOf('aria-disabled="true"') > 0 && busy.indexOf('올리는 중…') < 0);
  assert.ok(/\.pp-files \.ad-table\.pp-ftbl th, \.pp-files \.ad-table\.pp-ftbl td \{ text-align:center; vertical-align:middle; \}/.test(HTML));
  assert.ok(/form\.append\('task_cd', kind\);/.test(PREP_SRC) && /if \(kind !== 'T3'\) return;/.test(PREP_SRC), '자동 초안은 수익성 분석표를 올렸을 때만');
});

test('이사회 일정은 plan-dates로(옛 meeting-date 일정 등록은 없다), 서버 can_set_meeting은 결과 폼 권한에 그대로', function () {
  assert.ok(PREP_SRC.indexOf("'/meeting-date'") < 0 && PREP_SRC.indexOf('ts-sched-date') < 0 && PREP_SRC.indexOf("case 'board-sched'") < 0);
  assert.ok(/canMeeting: !!\(d\.viewer && d\.viewer\.can_set_meeting === true\)/.test(PREP_SRC));
  assert.ok(SRC.indexOf('8단계') < 0 && SRC.indexOf('boardSchedHtml') < 0);
  // 발표 대본 자리: '샘플 필요!' 상자가 아니라 [대본 Word 만들기…] 구간(NEXT 113 ⑤) — 새 구획 안에도 그대로(이전 시험에서 보존)
  const h = pt.bodyHtml(model(SB({ sections: { date: true, mat_check: true, result: false, cells: false } }), idxOf('BOARD_DOC'), { board: { state: 'ok', id: 12, statusName: '작성 중', snapNo: 4, confirmed: false, html: 'x', resultCd: '', meeting: '', canResult: false, canMeeting: true },
    stUi: { open: { 'BOARD|one': 'script' }, busy: {}, err: {}, res: {} } }));   // 구획 1·2 끝남 → 4가 나타나고, 선택 구획은 기본 접힘이라 펼쳐 둔다(이사회도 한 번에 하나만 — 12-07 기억 키 '단계|one')
  assert.ok(h.indexOf('id="ts-acc-b-script"') > 0 && h.indexOf('id="ts-acc-b-script" hidden') < 0, '구획 4(발표 자료 생성)가 열린 상태');
  const sc = h.slice(h.indexOf('id="ts-acc-b-script"'));
  assert.ok(sc.indexOf('샘플 필요!') < 0 && sc.indexOf('class="ts-need"') < 0 && SRC.indexOf('needScript') < 0);
  assert.ok(/<button type="button" data-act="script-open">대본 Word 만들기…<\/button>/.test(sc));
});

// ── NEXT 113 ⑤: 7단계 [대본 Word 만들기…] 구간·입력 창·요청 본문 ──
const BOARD_OK = { state: 'ok', id: 12, snapNo: 4, confirmed: true, html: '' };
function scriptBlock(v, board, script) { return pt.scriptBlockHtml(model(v, idxOf('BOARD_DOC'), { board: board, script: script })); }

test('대본 구간: 설명·상태 한 줄(확정·확정 전·없음·불러오지 못함·읽는 중)·단추·결과 줄·T6', function () {
  const v = view('IN_PROGRESS');
  const ok = scriptBlock(v, BOARD_OK);
  assert.ok(pt.T.scriptHint === undefined && ok.indexOf('이사회 자료의 숫자와 기관 정보를 넣어 발표 대본 Word 초안을 만듭니다.') < 0 && ok.indexOf('숫자는 확정된 이사회 자료(버전 4)에서 가져옵니다.') >= 0);
  assert.ok(/data-act="script-open">대본 Word 만들기…</.test(ok) && /<p class="st-line" id="ts-script-line" role="status"><\/p>/.test(ok));
  assert.ok(ok.indexOf('data-task="T6"') > 0 && ok.indexOf(pt.T.scriptTaskNote) >= 0, '담당이면 T6 안내 한 줄');
  assert.ok(ok.indexOf(pt.T.scriptViewNote) < 0, '담당 영업에게는 숫자 안내가 없다');
  assert.ok(scriptBlock(v, Object.assign({}, BOARD_OK, { confirmed: false })).indexOf('지금 버전(4)의 숫자로 &#39;[확정 전 초안]&#39; 대본이 만들어집니다.') >= 0);
  assert.ok(scriptBlock(v, { state: 'none' }).indexOf(pt.T.scriptBoardNone) >= 0);
  assert.ok(scriptBlock(v, { state: 'err' }).indexOf(pt.T.scriptBoardErr) >= 0);
  assert.ok(scriptBlock(v, { state: 'loading' }).indexOf(pt.T.docLoading) >= 0);
  // 결과 줄: 오류면 role=alert + st-err, 글은 이스케이프
  const er = scriptBlock(v, BOARD_OK, { line: '실패 <b>', err: true });
  assert.ok(/<p class="st-line st-err" id="ts-script-line" role="alert">실패 &lt;b&gt;<\/p>/.test(er));
  assert.ok(/role="status">대본 Word를 내려받았습니다/.test(scriptBlock(v, BOARD_OK, { line: pt.T.scriptDone, err: false })));
});

test('대본 구간: 담당 영업이 아니고 영업부장도 아니면 숫자 안내, 이사회 자료 \'없음\'이라고 잘못 말하지 않는다 / 영업부장은 안내 없음', function () {
  const other = view('IN_PROGRESS', { viewer: { is_assignee: false, is_head: false } });
  const n = scriptBlock(other, { state: 'none' });
  assert.ok(n.indexOf(pt.T.scriptViewNote) >= 0, '숫자 안내');
  assert.ok(n.indexOf(pt.T.scriptBoardNone) < 0 && n.indexOf(pt.T.scriptBoardErr) >= 0, '볼 수 없는 사람의 none은 불러오지 못함 문구로');
  assert.ok(n.indexOf(pt.T.scriptTaskNote) < 0, 'T6 안내는 담당에게만');
  const head = view('IN_PROGRESS', { viewer: { is_assignee: false, is_head: true } });
  const hb = scriptBlock(head, { state: 'none' });
  assert.ok(hb.indexOf(pt.T.scriptViewNote) < 0 && hb.indexOf(pt.T.scriptBoardNone) >= 0);
});

test('대본 구간: 끝난 건·담당자 지정 전 건은 단추를 감추고 안내만', function () {
  ['CANCELLED', 'CONFIRMED', 'OPEN_PENDING'].forEach(function (cd) {
    const b = scriptBlock(view(cd), BOARD_OK);
    assert.ok(b.indexOf('data-act="script-open"') < 0 && b.indexOf(pt.T.scriptLater) < 0, cd);   // 담당자 지정 전·확정 취소 건은 상단 띠가 안내한다(12-13 F-1)
  });
});

test('대본 입력 창: 마크업·접근성·칸 id·기본 선택·필수 표시 없음', function () {
  const h = pt.scriptDialogHtml({ name: '청주시<i>', vals: {} });
  assert.ok(/class="dlg dlg--wide" role="dialog" aria-modal="true" aria-labelledby="bs-t"/.test(h) && h.indexOf('id="bs-dlg" class="modal-overlay" style="display:none"') >= 0);
  assert.ok(h.indexOf('발표 대본 Word 만들기 — 청주시&lt;i&gt;') > 0, '기관명은 이스케이프');
  assert.ok(h.indexOf('모든 칸은 선택입니다') > 0 && h.indexOf('적은 내용은 저장되지 않습니다') > 0);
  assert.ok(h.indexOf('bs-meeting') < 0 && h.indexOf('COMMITTEE') < 0 && h.indexOf('회의 이름') < 0, '회의 이름은 이사회 고정 — 고르는 칸이 없다(사용자 11-26)');
  assert.ok(/<legend>회의<\/legend>/.test(h) && h.indexOf('id="bs-round"') > 0 && h.indexOf('id="bs-agenda"') > 0, '차수·의안번호는 그대로');
  assert.ok(/<input type="radio" name="bs-amt" value="TOTAL" checked>/.test(h) && !/value="EXCL_IT" checked/.test(h));
  assert.strictEqual((h.match(/dlg-req/g) || []).length, 0, '빨간 * 없음');
  assert.ok(!/<form/.test(h), 'Enter로 제출되지 않는다');
  ['bs-cancel', 'bs-go', 'bs-hint', 'bs-busy', 'bs-err', 'bs-t'].forEach(function (id) { assert.ok(h.indexOf('id="' + id + '"') > 0, id); });
  pt.SCRIPT_FIELDS.forEach(function (f) { assert.ok(h.indexOf(f.kind === 'radio' ? 'name="' + f.id + '"' : 'id="' + f.id + '"') > 0, f.id); });
  assert.ok(/<button type="button" id="bs-go" class="dlg-go">Word 만들기<\/button>/.test(h));
  assert.ok(/<input type="text" id="bs-round" inputmode="numeric"[^>]*maxlength="3"/.test(h) && !/type="number"/.test(h));
  assert.ok(/<textarea id="bs-intro" rows="3" maxlength="1000"/.test(h) && h.indexOf('id="bs-intro-n" class="tm-count">0/1,000') > 0);
  assert.ok(h.indexOf('자동으로 들어가는 값') > 0 && h.indexOf('지어내지 않고 〔… 확인 필요〕') > 0);
  // 간직한 값을 다시 채운다(이스케이프)
  const again = pt.scriptDialogHtml({ name: 'A', vals: { amount_mode: 'TOTAL', agenda_no: '제 1호"x', intro: '가\n나<b>' } });
  assert.ok(/value="TOTAL" checked/.test(again));
  assert.ok(again.indexOf('value="제 1호&quot;x"') > 0 && again.indexOf('가\n나&lt;b&gt;</textarea>') > 0 && again.indexOf('>6/1,000<') > 0);
});

test('대본: 400 key → 칸 id 짝(요청 칸 이름 전부), 칸별 오류 문구', function () {
  const pairs = { round: 'bs-round', agenda_no: 'bs-agenda', speaker_dept: 'bs-sdept', speaker_name: 'bs-sname', speaker_title: 'bs-stitle', term_years: 'bs-term',
    review_when: 'bs-when', accounting: 'bs-acct', intro: 'bs-intro', status_note: 'bs-status', effect: 'bs-effect', profit_note: 'bs-profit', amount_mode: 'bs-amt' };
  Object.keys(pairs).forEach(function (k) { assert.strictEqual(pt.scriptKeyToId(k), pairs[k], k); });
  assert.strictEqual(pt.scriptKeyToId('nope'), '');
  assert.strictEqual(pt.scriptKeyToId('meeting'), '', '회의 이름 칸은 없다(이사회 고정)');
  const e = function (key) { return pt.scriptError(400, { code: 'BAD_VALUE', key: key }); };
  assert.deepStrictEqual(e('round'), { id: 'bs-round', msg: '차수는 1~999 사이 숫자로 적으세요.' });
  assert.strictEqual(e('term_years').msg, '약정기간은 1~30 사이 숫자(년)로 적으세요.');
  assert.strictEqual(e('agenda_no').msg, '의안번호는 30자까지 적을 수 있습니다.');
  assert.strictEqual(e('speaker_dept').msg, '소속은 40자까지 적을 수 있습니다.');
  assert.strictEqual(e('speaker_name').msg, '이름은 30자까지 적을 수 있습니다.');
  assert.strictEqual(e('accounting').msg, '회계처리 방식은 40자까지 적을 수 있습니다.');
  assert.strictEqual(e('review_when').msg, '심의·평가 예상 시기는 40자까지 적을 수 있습니다.');
  assert.deepStrictEqual(e('meeting'), { id: '', msg: pt.T.scriptErr400 }, '칸이 없으니 창 전체 오류');
  assert.strictEqual(e('amount_mode').msg, '승인 금액 기준을 다시 고르세요.');
  assert.ok(e('effect').msg.indexOf('기대효과') === 0 && e('effect').id === 'bs-effect');
  // 칸을 모르는 400·그 밖 상태는 창 전체 오류(칸 id 없음), 내부 용어를 내지 않는다
  [[400, { code: 'BAD_VALUE', key: 'zzz' }, pt.T.scriptErr400], [400, null, pt.T.scriptErr400], [401, null, pt.T.scriptErr401], [403, null, pt.T.scriptErr403],
   [404, null, pt.T.scriptErr404], [413, { code: 'BODY_TOO_LARGE' }, pt.T.scriptErr413], [500, null, pt.T.scriptErr500], [0, null, pt.T.scriptErr500]].forEach(function (c) {
    const r = pt.scriptError(c[0], c[1]);
    assert.deepStrictEqual(r, { id: '', msg: c[2] }, String(c[0]));
    assert.ok(!/LLM|API|BAD_VALUE|key/.test(r.msg));
  });
});

test('대본: 성공 문구(초안 Y/N)와 내려받는 파일 이름(filename*)', function () {
  assert.strictEqual(pt.scriptDoneText(false), '대본 Word를 내려받았습니다. 〔…〕로 남은 자리는 Word에서 채우세요.');
  assert.ok(pt.scriptDoneText(true).indexOf('[확정 전 초안]으로 만들었습니다') === 9 && pt.scriptDoneText(true).indexOf('다시 만들면') > 0);
  assert.strictEqual(pt.scriptFileName('attachment; filename="board_script.docx"; filename*=UTF-8\'\'%EB%B0%9C%ED%91%9C%EB%8C%80%EB%B3%B8_%EC%B2%AD%EC%A3%BC%EC%8B%9C_20261126.docx'), '발표대본_청주시_20261126.docx');
  assert.strictEqual(pt.scriptFileName('attachment; filename="board_script.docx"'), pt.SCRIPT_FILE_DEFAULT);
  assert.strictEqual(pt.scriptFileName('attachment; filename*=UTF-8\'\'..%2F..%2Fx.docx'), '.._.._x.docx', '경로 문자는 바꾼다');
  assert.strictEqual(pt.scriptFileName(null), pt.SCRIPT_FILE_DEFAULT);
});

test('대본: 여러 줄 칸 사전 검사(13줄·301자·합계 1,000자) — 문제 없으면 비어 있음', function () {
  const lines = function (n) { return new Array(n + 1).join('가\n').replace(/\n$/, ''); };
  assert.deepStrictEqual(pt.scriptCheck({}), []);
  assert.deepStrictEqual(pt.scriptCheck({ intro: lines(12), effect: '가\n\n\n' }), [], '12줄·뒤쪽 빈 줄은 줄로 세지 않는다');
  const r13 = pt.scriptCheck({ intro: lines(13) });
  assert.deepStrictEqual(r13, [{ key: 'intro', id: 'bs-intro', msg: '12줄까지 적을 수 있습니다(지금 13줄).' }]);
  const r301 = pt.scriptCheck({ status_note: '가\n' + new Array(302).join('나') });
  assert.deepStrictEqual(r301, [{ key: 'status_note', id: 'bs-status', msg: '한 줄은 300자까지입니다(2번째 줄이 301자).' }]);
  assert.deepStrictEqual(pt.scriptCheck({ effect: new Array(301).join('가') + '\n' + new Array(301).join('가') + '\n' + new Array(301).join('가') + '\n' + new Array(301).join('가') }).map(function (x) { return x.msg; }), [pt.T.scriptErrTotal]);
  assert.strictEqual(pt.scriptCheck({ intro: lines(13), effect: lines(13) }).length, 2, '칸마다 하나씩');
  assert.strictEqual(pt.scriptCheck({ agenda_no: new Array(500).join('가') }).length, 0, '짧은 칸은 maxlength·서버가 본다');
});

test('대본: 요청 본문 — 비운 칸은 키를 뺀다, 라디오는 늘 값이 있다, 숫자 칸은 숫자로', function () {
  assert.deepStrictEqual(pt.scriptBody({}), { amount_mode: 'TOTAL' }, '회의 이름(meeting)은 보내지 않는다 — 서버 기본값 BOARD');
  assert.deepStrictEqual(pt.scriptBody({ round: '  ', agenda_no: '', intro: '   ', speaker_name: '' }), { amount_mode: 'TOTAL' });
  assert.deepStrictEqual(pt.scriptBody({ meeting: 'COMMITTEE', amount_mode: 'TOTAL', round: '12', term_years: '4', agenda_no: ' 제 1호 ', intro: '가\n나', effect: '' }),
    { amount_mode: 'TOTAL', round: 12, term_years: 4, agenda_no: '제 1호', intro: '가\n나' }, '남아 있던 meeting 값이 들어와도 싣지 않는다');
  assert.strictEqual(pt.scriptBody({ round: 'x1' }).round, 'x1', '숫자 모양이 아니면 그대로 보내 서버가 key로 알린다');
  assert.ok(!('speaker_dept' in pt.scriptBody({ speaker_dept: '' })));
});

test('대본 배선: 단추 → 창(dlg.open·body 직계) → POST board-script-docx, 머리글·감사 이름, 값은 화면 메모리에만', function () {
  assert.ok(/case 'script-open': onScriptOpen\(\); return;/.test(PREP_SRC));
  const a = PREP_SRC.indexOf('function dropScript() {'), b = PREP_SRC.indexOf('function onSetConfirmed(attachId) {');
  assert.ok(a > 0 && b > a);
  const f = PREP_SRC.slice(a, b);
  assert.ok(f.indexOf("document.body.insertAdjacentHTML('beforeend', pt.scriptDialogHtml(") > 0 && f.indexOf('dl.open(ov, {') > 0 && f.indexOf('restoreFallback') > 0);
  assert.ok(f.indexOf("'/board-script-docx'") > 0 && f.indexOf("'X-Screen-Id': 'prep_detail', 'X-Button-Id': 'script_docx'") > 0 && f.indexOf("method: 'POST'") > 0);
  assert.ok(f.indexOf('pt.scriptBody(vals)') > 0 && f.indexOf('pt.scriptCheck(vals)') > 0 && f.indexOf("r.headers.get('X-Script-Draft') === 'Y'") > 0 && f.indexOf('pt.scriptFileName(cd)') > 0);
  assert.ok(f.indexOf('dl.requestClose(ov)') > 0 && f.indexOf('dl.setDisabled(') > 0 && f.indexOf('dl.invalid(') > 0 && f.indexOf('dl.line(') > 0);
  assert.ok(f.indexOf('localStorage') < 0 && f.indexOf('sessionStorage') < 0, '적은 값은 브라우저 저장소에 넣지 않는다');
  assert.ok(f.indexOf('setTimeout(function () {') > 0 && f.indexOf('8000') > 0, '성공 줄은 8초 뒤 접는다(초안은 제외)');
  // 상세를 떠날 때(resetSteps) 값 비움, 구간에 결과 줄 모델을 넘긴다
  assert.ok(/S\.mat = null;[^\n]*\n    dropScript\(\);/.test(PREP_SRC));
  assert.ok(/model\.script = S\.script && S\.script\.bid === S\.selected \? \{ line: S\.script\.line, err: S\.script\.err \} : null;/.test(PREP_SRC));
  // 새 CSS(.bs-*)는 한 덩어리로 .ts-* 묶음 뒤에
  assert.ok(/\.bs-auto \{[^}]*border:1px dashed var\(--line-strong\)/.test(HTML) && /\.bs-lrow label \{ margin:0; flex:1 1 auto; \}/.test(HTML));
  assert.ok(HTML.indexOf('.bs-auto {') > HTML.indexOf('.ts-cell {') && HTML.indexOf('.bs-lrow {') < HTML.indexOf('/* 협약준비 업무 끝 */'));
});

test('7단계 확정 후: 일정·결과의 결과 칸·결과 문서 보관·부서별 확인', function () {
  const base = { state: 'ok', id: 12, confirmed: true, html: '', resultCd: 'SCHEDULED', meeting: '2026-12-03', canResult: true };
  const h = pt.bodyHtml(model(SB({ sections: { date: true, mat_check: true, result: true, cells: false } }), idxOf('BOARD_DOC'), { board: base, resFiles: '<div class="pp-files" data-kind="BOARD_RES"></div>' }));
  const at = ['id="ts-acc-b-doc"', 'id="ts-marks-h"'].map(function (x) { return h.indexOf(x); });
  assert.ok(at[0] > 0 && at[0] < at[1]);
  assert.ok(h.indexOf('id="ts-acc-h-marks"') < 0 && at[1] < h.indexOf('</section>', at[0]), '구획 2 본문 안');
  assert.ok(/<select id="ts-res-cd">/.test(h) && /<option value="SCHEDULED" selected>의결 예정</.test(h) && /<option value="PASSED">가결</.test(h) && /<option value="REJECTED">부결</.test(h));
  assert.ok(/<input type="date" id="ts-res-date" value="2026-12-03">/.test(h) && /data-act="board-result">결과 등록</.test(h) && h.indexOf('<label for="ts-res-date">실제 개최일</label>') > 0);
  assert.strictEqual((h.match(/<li data-col="BOARD_/g) || []).length, 4, '부서별 체크 칸 네 개');
  assert.ok(/aria-label="이사회 › 이사회 사무국 상태"/.test(h));
  assert.ok(h.indexOf('data-kind="BOARD_RES"') > 0);
  // 등록된 결과가 없으면 '의결 예정'이 기본(가결이 아니다) — 안건 번호 칸도 잠긴다
  ['', '2026-12-03'].forEach(function (md) {
    const first = pt.boardResultHtml(Object.assign({}, base, { resultCd: '', meeting: md }));
    assert.ok(/<option value="SCHEDULED" selected>/.test(first) && (first.match(/ selected>/g) || []).length === 1);
    assert.ok(/id="ts-res-agenda"[^>]*disabled>/.test(first));
  });
  // 이미 등록된 결과는 저장된 값 그대로
  ['PASSED', 'REJECTED'].forEach(function (cd) {
    const saved = pt.boardResultHtml(Object.assign({}, base, { resultCd: cd }));
    assert.ok(saved.indexOf('<option value="' + cd + '" selected>') > 0 && (saved.match(/ selected>/g) || []).length === 1, cd);
  });
  assert.ok(pt.boardResultHtml(Object.assign({}, base, { confirmed: false })).indexOf(pt.T.schedNeedDoc) > 0);
  // 안건 번호 입력: 라벨·maxlength 30·placeholder·미리 채움, 의결 예정이면 비활성
  assert.ok(/<label for="ts-res-agenda">안건 번호<\/label><input type="text" id="ts-res-agenda" maxlength="30" placeholder="제2026-12호"[^>]*value="" disabled>/.test(h), '의결 예정이면 비활성');
  const hp = pt.boardResultHtml(Object.assign({}, base, { resultCd: 'PASSED', agendaNo: '제2026-12호"' }));
  assert.ok(/id="ts-res-agenda"[^>]*value="제2026-12호&quot;"><button/.test(hp) && hp.indexOf('disabled') < 0 && hp.indexOf('ts-res-agenda-h') < 0, '기존 값 미리 채움(이스케이프), 안건 번호 안내 문장 없음(12-07)');
  assert.ok(/AGENDA_NO_NOT_ALLOWED/.test(PREP_SRC) && /b\.agenda_no = str\(agEl\.value\)\.trim\(\)/.test(PREP_SRC) && /agendaNo: str\(d\.agenda_no\)/.test(PREP_SRC));
  assert.ok(/t\.id === 'ts-res-cd'[^\n]*ag\.disabled = str\(t\.value\) === 'SCHEDULED'/.test(PREP_SRC));
  // 배선: 이사회 자료 화면의 의결 결과와 같은 주소, 일정 등록은 '의결 예정'
  assert.ok(/mat\.itemUrl\(sm\.d\.material_id\) \+ '\/result'/.test(PREP_SRC) && /JSON\.stringify\(resultBody\(result, date, agEl\)\)/.test(PREP_SRC));
  assert.ok(/const result = str\(cdEl && cdEl\.value\);/.test(PREP_SRC));
  assert.ok(/case 'board-result': onBoardResult\(\); return;/.test(PREP_SRC) && PREP_SRC.indexOf("case 'board-sched'") < 0);
  assert.ok(/if \(curStep\.id === 'BOARD_DOC'\) model\.board = stepBoard\(\);/.test(PREP_SRC));
  assert.ok(/if \(curStep\.id === 'BOARD_DOC'\) model\.resFiles = filesOf\('BOARD_RES'/.test(PREP_SRC));
});

// 가짜 칸: 화면을 새로 그리면 저장값(기본값)을 가진 새 요소가 생긴다
function boardForm(saved) {
  const input = function (v) { return { value: v, defaultValue: v, disabled: false }; };
  const options = ['SCHEDULED', 'PASSED', 'REJECTED'].map(function (k) { return { value: k, defaultSelected: k === saved.cd }; });
  const nodes = { 'ts-res-date': input(saved.date || ''), 'ts-res-agenda': input(saved.agenda || ''), 'ts-res-cd': { value: saved.cd, options: options } };
  nodes['ts-res-agenda'].disabled = saved.cd === 'SCHEDULED';
  const find = function (id) { return nodes[id] || null; };
  find.nodes = nodes;
  return find;
}

test('이사회 일정·결과 입력값: 다시 그려도 남고, 안건 칸 잠금이 의결 결과를 따른다', function () {
  const saved = { cd: 'SCHEDULED', date: '' };
  const a = boardForm(saved);
  assert.strictEqual(prep.takeBoardDraft(a, 'B1|BOARD_DOC', null), null, '안 고쳤으면 담지 않는다');
  a.nodes['ts-res-cd'].value = 'PASSED'; a.nodes['ts-res-date'].value = '2026-12-03'; a.nodes['ts-res-agenda'].value = '제2026-12호';
  const draft = prep.takeBoardDraft(a, 'B1|BOARD_DOC', null);
  // 저장 실패·부서별 확인 체크 뒤의 다시 그리기
  const b = boardForm(saved);
  const kept = prep.putBoardDraft(b, 'B1|BOARD_DOC', draft);
  assert.deepStrictEqual(['ts-res-cd', 'ts-res-date', 'ts-res-agenda'].map(function (id) { return b.nodes[id].value; }), ['PASSED', '2026-12-03', '제2026-12호']);
  assert.strictEqual(b.nodes['ts-res-agenda'].disabled, false, '가결이면 안건 칸이 열린다');
  // 자료를 다시 읽는 동안(칸 없음)에도 잃지 않는다
  const none = function () { return null; };
  const through = prep.takeBoardDraft(none, 'B1|BOARD_DOC', prep.putBoardDraft(none, 'B1|BOARD_DOC', prep.takeBoardDraft(b, 'B1|BOARD_DOC', kept)));
  assert.deepStrictEqual(through, draft);
  // 사람이 저장값으로 되돌리면 버린다
  b.nodes['ts-res-cd'].value = 'SCHEDULED'; b.nodes['ts-res-date'].value = ''; b.nodes['ts-res-agenda'].value = '';
  assert.strictEqual(prep.takeBoardDraft(b, 'B1|BOARD_DOC', kept), null);
  // 건·단계가 바뀌면 버린다
  ['B2|BOARD_DOC', 'B1|PROFIT'].forEach(function (key) {
    const c = boardForm(saved);
    assert.strictEqual(prep.putBoardDraft(c, key, draft), null, key);
    assert.strictEqual(c.nodes['ts-res-date'].value, '', key);
  });
  // 화면에 그린 적이 없으면(dropBoardDraft 뒤) 화면 값을 담지 않는다 — 저장 성공 뒤 되살아나지 않는다
  assert.strictEqual(prep.takeBoardDraft(a, '', null), null);
});

test('이사회 입력값 배선: paintCase가 갈아 끼우기 전에 담고 뒤에 되살린다, 저장 성공·건 바뀜에는 버린다', function () {
  const p = PREP_SRC.slice(PREP_SRC.indexOf('function paintCase() {'), PREP_SRC.indexOf('function afterPaint() {'));
  assert.ok(p.indexOf('prep.takeBoardDraft(el, S.draftDomKey, S.boardDraft)') > 0 && p.indexOf('prep.takeBoardDraft(') < p.indexOf('box.innerHTML'));
  assert.ok(p.indexOf('prep.putBoardDraft(el, S.draftDomKey, S.boardDraft)') > p.indexOf('box.innerHTML = pt.caseHtml(model);'));
  // 끝 기준을 'const HOLD_BTN'(5·6·7단계 쓰기 묶음의 시작)으로 둔다 — 그 묶음의 onStageDate·onStageResult는 성공 콜백(done)에서만 초안을 버린다(실패 때는 버리지 않음).
  const r = PREP_SRC.slice(PREP_SRC.indexOf('function onBoardResult() {'), PREP_SRC.indexOf('const HOLD_BTN = '));
  assert.ok(r.indexOf('dropBoardDraft();') > 0 && r.indexOf('dropBoardDraft();') < r.indexOf('S.live = result ===') && r.indexOf('refreshStages(id)') > r.indexOf('S.live = result ==='));
  assert.strictEqual((r.match(/dropBoardDraft\(\)/g) || []).length, 1, '실패 때는 버리지 않는다');
  const sw = PREP_SRC.slice(PREP_SRC.indexOf('function onStageDate() {'), PREP_SRC.indexOf('function onStageMat() {')) + PREP_SRC.slice(PREP_SRC.indexOf('function onStageResult(clear) {'), PREP_SRC.indexOf('function onStageDoneGo() {'));
  assert.strictEqual((sw.match(/dropBoardDraft\(\)/g) || []).length, 3, '5·6·7단계 저장(날짜·시각만·결과)은 성공 콜백(done) 안에서만 초안을 버린다');
  assert.ok(/done: function \(\) \{\s*dropBoardDraft\(\);/.test(sw) && /done: function \(\) \{ delete S\.st\.res\[key\]; dropBoardDraft\(\);/.test(sw));
  const s = PREP_SRC.slice(PREP_SRC.indexOf('function resetSteps(bd) {'), PREP_SRC.indexOf('function boardHooks() {'));
  assert.ok(s.indexOf('dropBoardDraft();') > 0);
});

// ── 11-27: 선정 평가표 — cells 가 있으면 병합(rowspan)을 살려 그린다(rows 는 병합 칸이 빠져 당겨짐) ──
test('3단계 선정 평가표: cells 의 rs·cs 를 rowspan·colspan 으로 싣는다', function () {
  const cells = [
    { r: 0, c: 0, rs: 1, cs: 1, text: '구분' }, { r: 0, c: 1, rs: 1, cs: 1, text: '평가\n항목' }, { r: 0, c: 2, rs: 1, cs: 1, text: '내용' },
    { r: 0, c: 3, rs: 1, cs: 1, text: '비고' }, { r: 0, c: 4, rs: 1, cs: 1, text: '배점' },
    { r: 1, c: 0, rs: 6, cs: 1, text: '경영\n건전성\n(12점)' }, { r: 1, c: 1, rs: 4, cs: 1, text: '재무\n지표' },
    { r: 1, c: 2, rs: 1, cs: 1, text: '॰ 최근 3년간 평균 자기자본비율(BIS)' }, { r: 1, c: 3, rs: 1, cs: 1, text: '정량' }, { r: 1, c: 4, rs: 1, cs: 1, text: '2' },
    { r: 2, c: 2, rs: 1, cs: 1, text: '॰ 최근 3년간 평균 고정이하여신 비율(NPL)<i>' }, { r: 2, c: 3, rs: 1, cs: 1, text: '정량' }, { r: 2, c: 4, rs: 1, cs: 1, text: '2' }];
  const data = { found: true, files: 1, attach_id: 7, file: 'a.hwpx', kind: 'TABLE', total: 100, page: 0, row_count: 3, col_count: 5, cells: cells,
    rows: [['구분', '평가\n항목', '내용', '비고', '배점'], ['경영\n건전성\n(12점)', '재무\n지표', '॰ BIS', '정량', '2'], ['॰ 고정이하여신', '정량', '2']] };
  const h = pt.scoringHtml({ state: 'ok', data: data });
  const trs = h.match(/<tr>.*?<\/tr>/g);
  assert.strictEqual(trs.length, 3);
  assert.ok(/^<tr><th scope="col">구분<\/th>/.test(trs[0]) && trs[0].indexOf('평가<br>항목') > 0);
  assert.ok(trs[1].indexOf('rowspan="2"') > 0 && trs[1].indexOf('rowspan="6"') < 0 && trs[1].indexOf('경영<br>건전성<br>(12점)') > 0, 'row_count 3 이라 표 밖으로 나가는 rowspan 은 잘린다');
  // 실제 응답 모양: row_count 가 충분하면 6·4 그대로
  const big = pt.scoringHtml({ state: 'ok', data: Object.assign({}, data, { row_count: 7, col_count: 5 }) });
  const bt = big.match(/<tr>.*?<\/tr>/g);
  assert.strictEqual(bt.length, 7);
  assert.ok(bt[1].indexOf('rowspan="6"') > 0 && bt[1].indexOf('rowspan="4"') > 0);
  assert.strictEqual((bt[2].match(/<td/g) || []).length, 3);
  assert.strictEqual((trs[2].match(/<td/g) || []).length, 3);
  assert.ok(/^<tr><td[^>]*>॰ 최근 3년간 평균 고정이하여신 비율\(NPL\)&lt;i&gt;<\/td>/.test(trs[2]), '2행 첫 칸은 3열 값, 글자는 이스케이프');
  // cells 없는 응답은 기존대로 rows 를 그린다
  const old = pt.scoringHtml({ state: 'ok', data: Object.assign({}, data, { cells: undefined }) });
  assert.ok(old.indexOf('rowspan') < 0 && (old.match(/<tr>/g) || []).length === 3);
});

// ── 11-25 추가(3): 사용자 답 반영 — 선정 평가표(LLM 없이 옮겨 옴)·샘플 필요 표시 ──
test('3단계 선정 평가표: 공고 원본에서 옮겨 온 표를 그대로, 못 찾으면 무엇을 올릴지 안내', function () {
  const data = { found: true, files: 1, attach_id: 7, file: '금고 지정 공고<b>.hwpx', kind: 'TABLE', total: 100, page: 0,
    rows: [['항 목', '세부항목', '배 점'], ['계', '', '100'], ['1. 신용도', '가. 신용평가\n나. 재무구조', '(5) (15)']] };
  const h = pt.scoringHtml({ state: 'ok', data: data });
  assert.ok(h.indexOf('출처: 금고 지정 공고&lt;b&gt;.hwpx') > 0 && h.indexOf('총점 100점') > 0 && h.indexOf(pt.T.scCheck) > 0);
  assert.ok(/<thead><tr><th scope="col">항 목<\/th><th scope="col">세부항목<\/th><th scope="col">배 점<\/th><\/tr><\/thead>/.test(h));
  assert.ok(h.indexOf('<td>가. 신용평가<br>나. 재무구조</td>') > 0, '칸 안의 줄바꿈은 그대로');
  assert.strictEqual((h.match(/<tr>/g) || []).length, 3);
  assert.ok(h.indexOf(pt.T.scLines) < 0);
  const pdf = pt.scoringHtml({ state: 'ok', data: { found: true, file: '안내서.pdf', kind: 'LINES', page: 40, total: null, rows: [['평 가 항 목 배 점'], ['계 100']] } });
  assert.ok(pdf.indexOf('출처: 안내서.pdf · 40쪽') > 0 && pdf.indexOf(pt.T.scLines) > 0 && !/<thead>/.test(pdf) && pdf.indexOf('총점') < 0);
  assert.ok(pt.scoringHtml({ state: 'ok', data: { found: false, reason: 'NO_FILE', files: 0 } }).indexOf('2단계') > 0);
  assert.ok(pt.scoringHtml({ state: 'ok', data: { found: false, reason: 'NOT_FOUND', files: 2 } }).indexOf('올려 둔 파일 2개에서') > 0);
  assert.ok(pt.scoringHtml({ state: 'err' }).indexOf(pt.T.scErr) > 0);
  assert.ok(pt.scoringHtml(undefined).indexOf(pt.T.scLoading) > 0);
  assert.ok(pt.scoringHtml({ state: 'hidden' }).indexOf(pt.T.scHidden) > 0);
  // 본문: 과제 아래에 평가표 묶음. '샘플 필요!' 상자는 뺐다(F3, 사용자 11-26)
  const b = pt.bodyHtml(model(view('IN_PROGRESS'), idxOf('INST_ANALYSIS'), { docs: {}, scoring: { state: 'ok', data: data } }));
  assert.ok(b.indexOf('샘플 필요') < 0 && b.indexOf('ts-need') < 0 && b.indexOf('Word 양식 샘플') < 0, '3단계에 샘플 필요 상자가 없다');
  assert.ok(!pt.T.needTag && !pt.T.needSummary && SRC.indexOf('function need(') < 0, '문구 키와 그리는 함수도 지웠다');
  assert.ok(b.indexOf(pt.T.foldHint) > 0 && pt.T.foldHint === '아래 내용을 읽고, 비어 있으면 [작성 시작], 고칠 것이 있으면 [수정하기]로 고칩니다.');
  assert.ok(b.indexOf('>선정 평가표 (공고 원본에서 옮겨 옴)</h4>') > b.indexOf('class="pp-tasks'));
  // 배선
  assert.ok(/req\('GET', base\(id\) \+ '\/notice-scoring', undefined, ui\('prep_detail', 'scoring_read'\)\)/.test(PREP_SRC));
  assert.ok(/if \(kind === 'NOTICE'\) S\.sc = null;/.test(PREP_SRC), '공고 원본을 올리면 다시 읽는다');
  assert.ok(HTML.indexOf('.ts-need') < 0, '쓰지 않는 .ts-need CSS도 지웠다');
});

// ── 11-26: 2단계 기관 정보 판정이 직접 입력 약정을 보고, 담당자 변경 409 문구가 상황을 말한다 ──
test('instFacts: 직접 입력 약정만 있어도 금고 은행·약정 기간은 값 있음, 응답 대기 중이면 모름', function () {
  const dash = require('../js/dashboard.js');
  const bc = require('../js/bankcontract.js');
  const D = { kbEntry: function () { return null; }, lofinLines: function () { return []; }, termLine: dash.termLine };
  const rec = { institutionId: 'I1', name: '청주시' };   // 레코드에 bank·term 없음
  const line = { bank_name: 'KB국민은행', term_state: 'CURRENT', term_from: '2024-01-01', term_to: '2028-12-31' };
  const ok = prep.instFacts(rec, D, new Date('2026-11-26'), 'I1', { st: 'ok', data: { lines: [line] } }, bc);
  assert.strictEqual(ok.bank, true);
  assert.strictEqual(ok.term, true);
  const none = prep.instFacts(rec, D, new Date('2026-11-26'), 'I1', { st: 'ok', data: { lines: [] } }, bc);
  assert.strictEqual(none.bank, false);
  const wait = prep.instFacts(rec, D, new Date('2026-11-26'), 'I1', { st: 'loading', data: null }, bc);
  assert.strictEqual(wait.bank, undefined);
  assert.strictEqual(wait.term, undefined);
  const off = prep.instFacts(rec, D, new Date('2026-11-26'), 'I1', null, bc);
  assert.strictEqual(off.bank, false, '서버 모드가 아니면(약정 응답 자체가 없으면) 예전과 같다');
});

// ── 11-27 기관 상세 피드백 묶음 1 (design-reviewer 2026-11-27_0003_a559dee7 F4·F6·F7·F8) ──
function att(id, name, o) {
  return Object.assign({ attach_id: id, task_cd: 'T3', name: name, valid: true, confirmed: false, pii_state: 'CHECKED',
    uploaded_by: { emp_no: '1', name: '1대리' }, uploaded_at: '2026-11-25T09:00:00+09:00', size_bytes: 10 }, o || {});
}
const PROFIT_IDX = idxOf('PROFIT');

test('F4 확정본 지정 확인: 묻는 조건(4단계·담당자·끝난 건 아님·목록을 받음·유효 T3 1개 이상·확정본 없음)', function () {
  const v = view('IN_PROGRESS');
  const one = [att(1, 'a.xlsx')];
  assert.deepStrictEqual(pt.confirmAskFiles(PROFIT_IDX, v, one).map(function (r) { return r.attach_id; }), [1]);
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX - 1, v, one), null, '다른 단계');
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, view('IN_PROGRESS', { viewer: { is_assignee: false } }), one), null, '담당자가 아니면 묻지 않는다');
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, view('CANCELLED'), one), null, '끝난 건');
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, v, null), null, '첨부 목록이 아직 오지 않았거나 실패');
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, v, undefined), null);
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, v, []), null, '파일 0개');
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, v, [att(1, 'x', { valid: false })]), null, '삭제한 파일만');
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, v, [att(1, 'x', { task_cd: 'NOTICE' })]), null, '다른 종류 파일은 세지 않는다');
  assert.strictEqual(pt.confirmAskFiles(PROFIT_IDX, v, [att(1, 'a.xlsx', { confirmed: true }), att(2, 'b.xlsx')]), null, '확정본이 이미 있다');
  // 삭제한 파일·다른 종류가 섞여도 유효 T3만 센다, 최근 순(같은 시각이면 나중 번호가 위)
  const mixed = [att(1, 'old.xlsx', { uploaded_at: '2026-11-25T09:00:00+09:00' }), att(2, 'new.xlsx', { uploaded_at: '2026-11-25T10:00:00+09:00' }),
    att(3, 'same.xlsx', { uploaded_at: '2026-11-25T10:00:00+09:00' }), att(4, 'gone.xlsx', { valid: false, uploaded_at: '2026-11-26T10:00:00+09:00' }), att(5, 'n.pdf', { task_cd: 'NOTICE' })];
  assert.deepStrictEqual(pt.confirmAskFiles(PROFIT_IDX, v, mixed).map(function (r) { return r.attach_id; }), [3, 2, 1]);
});

test('F4 확정본 지정 창(파일 1개): 문구·단추 순서·채운 주버튼·오류 줄, 공통 팝업 대신 뜬다', function () {
  const v = view('IN_PROGRESS');
  const h = pt.nextAskHtml(PROFIT_IDX, { view: v, row: row(), marks: MARKS, attach: [att(7, '수익성<b>.xlsx')] });
  assert.ok(/class="modal-box tm-modal-box ts-ask" role="dialog" aria-modal="true" aria-labelledby="ts-ask-t" aria-describedby="ts-ask-d"/.test(h));
  assert.ok(h.indexOf('<h3 id="ts-ask-t">' + pt.STEPS[PROFIT_IDX].label + ' 확인</h3>') > 0);
  assert.ok(h.indexOf('&#39;수익성&lt;b&gt;.xlsx&#39; 파일을 수익성 분석표 확정본으로 지정하시겠습니까?') > 0, '파일 이름은 이스케이프');
  assert.ok(h.indexOf('확정본을 지정해야 &#39;수익성분석&#39; 단계가 완료로 표시됩니다. 지정하지 않고 넘어가도 나중에 이 단계의 파일 목록에서 지정할 수 있습니다.') > 0);
  assert.ok(/<p id="ts-ask-err" class="ap-err" role="alert"><\/p>/.test(h));
  const no = h.indexOf('id="pp-nx-no">닫기<'), skip = h.indexOf('id="pp-nx-skip">지정하지 않고 넘어가기<'), set = h.indexOf('id="pp-nx-set" class="ts-go" data-attach="7">지정하고 넘어가기<');
  assert.ok(no > 0 && skip > no && set > skip, '[닫기] [지정하지 않고 넘어가기] [지정하고 넘어가기] 순서, 마지막만 채움');
  assert.ok(h.indexOf('id="pp-nx-ok"') < 0 && h.indexOf('type="radio"') < 0, '공통 팝업 단추도 라디오도 없다');
  assert.ok(h.indexOf('개인정보 경고') < 0);
  const warn = pt.nextAskHtml(PROFIT_IDX, { view: v, attach: [att(7, 'a.xlsx', { pii_note: '이메일 2' })] });
  assert.ok(warn.indexOf('<p class="tm-note"><span class="wf-badge gap">개인정보 경고: 이메일 2</span></p>') > 0);
  // 조건이 안 맞으면 공통 팝업(담당자 아님·확정본 있음·파일 없음·목록 없음)
  [{ view: view('IN_PROGRESS', { viewer: { is_assignee: false } }), attach: [att(7, 'a')] }, { view: v, attach: [att(7, 'a', { confirmed: true })] },
   { view: v, attach: [] }, { view: v, attach: null }].forEach(function (o, k) {
    const g = pt.nextAskHtml(PROFIT_IDX, o);
    assert.ok(g.indexOf('id="pp-nx-set"') < 0 && /id="pp-nx-ok" class="ts-go">넘어가기</.test(g), '공통 ' + k);
  });
});

test('F4 확정본 지정 창(파일 여러 개): 라디오 목록, 맨 위(가장 최근)가 기본 선택, 올린 시각·사람·경고', function () {
  const v = view('IN_PROGRESS');
  const h = pt.nextAskHtml(PROFIT_IDX, { view: v, attach: [att(1, 'old.xlsx'), att(2, 'new.xlsx', { uploaded_at: '2026-11-26T10:30:00+09:00', uploaded_by: { emp_no: '2', name: '배지아' }, pii_note: '전화번호 1' })] });
  assert.ok(h.indexOf('올린 수익성 분석표 2개 중 확정본으로 지정할 파일을 고르세요.') > 0);
  assert.ok(h.indexOf('<legend>확정본으로 지정할 파일</legend>') > 0);
  assert.strictEqual((h.match(/type="radio" name="ts-ask-file"/g) || []).length, 2);
  assert.strictEqual((h.match(/ checked>/g) || []).length, 1);
  assert.ok(/value="2" checked> new\.xlsx<\/label>/.test(h) && /value="1"> old\.xlsx<\/label>/.test(h), '최근 파일이 먼저, 기본 선택');
  assert.ok(h.indexOf('배지아') > 0 && h.indexOf('<span class="wf-badge gap">개인정보 경고: 전화번호 1</span>') > 0);
  assert.ok(h.indexOf('<div class="modal-scroll tm-m-body">') > 0 && /id="pp-nx-set" class="ts-go" data-attach="2">/.test(h), '단추도 최근 파일을 가리킨다');
  assert.ok(h.indexOf('id="ts-ask-err"') > 0 && h.indexOf('id="pp-nx-skip"') > 0);
});

test('F4 배선: 같은 확정본 지정 요청·창 전용 버튼 이름 next_t3_set, 진행 중 잠금·성공 시 알림 뒤 넘어가기·실패 시 창 유지', function () {
  assert.ok(/case 'pp-nx-set': onNextSet\(\); break;/.test(PREP_SRC) && /case 'pp-nx-skip': closeNextAsk\(true\); break;/.test(PREP_SRC));
  const a = PREP_SRC.indexOf('function onNextSet() {'), b = PREP_SRC.indexOf('function nextAskToSched() {');
  assert.ok(a > 0 && b > a);
  const f = PREP_SRC.slice(a, b);
  assert.ok(f.indexOf("req('PUT', base(id) + '/tasks/T3/confirmed-file', { attach_id: Number(attachId) }, ui('prep_detail', 'next_t3_set'))") > 0, '기존 확정본 지정 경로 + 창 전용 버튼 이름(파일 목록의 t3_set과 감사에서 구분)');
  assert.ok(PREP_SRC.indexOf("ui('prep_detail', 't3_set')") > 0, '파일 목록의 지정 단추는 t3_set 그대로');
  assert.ok(f.indexOf("setAttribute('aria-disabled', 'true')") > 0 && f.indexOf('pt.T.askSetBusy') > 0 && f.indexOf('if (!S.nextAsk || S.nextBusy || !S.selected) return;') > 0, '진행 중에는 세 단추 모두 막고 글자를 바꾼다');
  assert.ok(f.indexOf("다른 요청을 처리하는 중입니다. 잠시 뒤 다시 눌러 주세요.") > f.indexOf('if (S.busy) {') && f.indexOf("el('ts-ask-err')") > 0, '다른 요청 중이면 창 안에 이유를 쓴다(조용히 무시하지 않는다)');
  assert.ok(f.indexOf('const mine = S.nextSeq = ++reqSeq;') > 0 && (f.match(/if \(S\.nextSeq !== mine\) return;/g) || []).length === 2, '요청 토큰: 성공·실패 응답 모두 늦게 오면 무시');
  assert.ok(/S\.nextSeq = 0;/.test(PREP_SRC), '새 창·화면 재진입 때 토큰을 비운다');
  assert.ok(f.indexOf('setFlash(T.okSetConfirmed(name));') > 0 && f.indexOf('stepBy(1);') > f.indexOf('setFlash(T.okSetConfirmed(name));'), '성공: 알림 → 다음 단계');
  assert.ok(f.indexOf('S.refocus = st.sel; S.live = st.live;') > f.indexOf('stepBy(1);') && f.indexOf('S.refocus = st.sel; S.live = st.live;') < f.indexOf('loadDetail(id);'), '성공: loadDetail 앞에 포커스·알림을 다시 건다(ⓖ)');
  const sb = PREP_SRC.slice(PREP_SRC.indexOf('function stepBy(d) {'), PREP_SRC.indexOf('// 제안 준비 현황 표의 그 줄'));
  assert.ok(sb.indexOf('return { sel: sel, live: live };') > 0 && sb.indexOf("'[data-act=\"' + keep + '\"]'") > 0, 'stepBy가 고른 포커스 대상과 알림 문장을 돌려준다');
  assert.ok(f.indexOf("prep.errorInfo(e && e.status, e && e.detail, curTasks(), 'attach')") > 0 && f.indexOf('pt.T.askSetFail(info.text)') > 0 && f.indexOf("info.after === 'reload'") > 0, '실패: 원인 문장을 창 안에, reload 계열은 닫고 다시 불러온다');
  assert.ok(/if \(!S\.nextAsk \|\| S\.nextBusy\) return;/.test(PREP_SRC), '지정 중에는 Esc·바깥 클릭을 무시한다');
  assert.ok(/S\.nextAsk = false; S\.nextBusy = false;/.test(PREP_SRC), '화면이 다시 열리면 잠금을 푼다');
  assert.strictEqual(prep.T.okSetConfirmed('a.xlsx'), '\'a.xlsx\' 파일을 수익성 분석표 확정본으로 지정했습니다.');
  assert.strictEqual(pt.T.askSetBusy, '지정하는 중…');
  assert.strictEqual(pt.T.askSetFail('원인.'), '확정본으로 지정하지 못했습니다. 원인.');
});

test('F7 완료 조건 줄: 단계 모두 제목 바로 아래, 완료 전·완료·대상 아님 세 모양, 끝난 건은 없음', function () {
  const v = view('IN_PROGRESS');
  pt.STEPS.forEach(function (s, i) {
    if (pt.stageKind(s)) return;   // 5·6·7단계는 상태 줄이 제목 바로 밑(규격 J1)
    if (s.id === 'RATE_PRE') return;   // 145: 금리 승인 본문·완료 조건 줄은 다음 작업(지금은 빈 본문)
    if (pt.isPrep4(s)) {   // 제안서 작성 구간 4단계(12-07): 제목 바로 아래는 완료 조건 체크 목록(.ts-chk.ts-cond)이다
      assert.ok(pt.bodyHtml(model(v, i)).indexOf('</h3><div class="ts-chk ts-cond" role="group"') > 0, s.label + ' — 제목 바로 아래 체크 목록');
      assert.strictEqual(pt.condHtml(s, v, row(), MARKS), '', s.label + ' 옛 완료 조건 줄은 없다');
      return;
    }
    const h = pt.bodyHtml(model(v, i, { board: { state: 'none' } }));
    assert.ok(h.indexOf('</h3><p class="ts-okline is-note" role="note">') > 0, i + 1 + '단계 ' + s.label + ' — 제목 바로 아래');
    assert.strictEqual(pt.condHtml(s, view('CANCELLED'), row(), MARKS), '', s.label + ' 끝난 건은 줄 없음');
    assert.ok(pt.condText(s, v) !== '', s.label);
  });
  // 완료 전
  const E = function (x) { return x.replace(/'/g, '&#39;'); };
  const fin = idxOf('CEREMONY');
  const todo = pt.bodyHtml(model(v, fin));
  // 완료 조건 문장은 본문이 아니라 [내용 보기] 팝업(template) 안에 있다(NEXT 176 2차)
  assert.ok(todo.indexOf('<p class="ts-okline is-note" role="note"><span><b>완료 조건</b></span>') > 0 && todo.indexOf('<template id="ts-cond-tpl"') > 0);
  assert.ok(todo.indexOf('<template id="ts-cond-tpl" data-title="' + E(pt.STEPS[fin].label + ' 완료 조건') + '"><p>' + E(pt.T.cond.manual) + '</p></template>') > 0);
  assert.ok(todo.indexOf('이 단계를 마쳤으면 상태를 고릅니다') < 0, '옛 manualHint 줄은 없다');
  // 완료: 같은 그림 + '완료로 표시됨'
  const done = pt.condHtml(pt.STEPS[fin], v, row({ cells: { CEREMONY: { mark_cd: 'DONE' } } }), MARKS);
  assert.ok(/^<p class="ts-okline is-note" role="note"><svg class="pb-g done"[^>]*aria-hidden="true">.*<\/svg><span><b>완료로 표시됨<\/b><\/span><\/p>$/.test(done));
  // 대상 아님으로 닫힘
  const na = pt.condHtml(pt.STEPS[fin], v, row({ cells: { CEREMONY: { mark_cd: 'NA' } } }), MARKS);
  assert.ok(/<svg class="pb-g na"/.test(na) && na.indexOf('<b>' + pt.T.cond.na + '</b>') > 0 && na.indexOf('담당 영업이 아래에서') < 0);
  // 진행(IN_PROGRESS 칸)은 아직 완료 전 모양
  assert.ok(pt.condHtml(pt.STEPS[fin], v, row(), MARKS).indexOf('<b>완료 조건</b>') > 0);
  // 문안: 단계별
  const T = pt.T.cond;
  const txt = function (id, vw) { return pt.condText(pt.STEPS[idxOf(id)], vw || v); };
  assert.strictEqual(txt('START'), '개설 신청이 승인되어 담당자가 정해지면 완료로 표시됩니다.', '개설 신청 방식');
  assert.strictEqual(txt('START', view('IN_PROGRESS', { viewer: { can_start_prep: true, can_request_open: false } })), '담당자를 지정하면 완료로 표시됩니다.');
  assert.strictEqual(txt('START', view('OPEN_PENDING', { viewer: { can_start_prep: false, can_request_open: false } })), '개설 신청이 승인되어 담당자가 정해지면 완료로 표시됩니다.', '개설 대기 건은 새 흐름 판정이어도 승인 문안');
  assert.strictEqual(txt('START', view('CONFIRMED', { viewer: { can_start_prep: true, can_request_open: false } })), '담당자를 지정하면 완료로 표시됩니다.');
  // 자동 판정(수익성 분석표 T3 완료)·묶음(이사회 3칸 대상 아님)도 '표시됨' 모양
  const profitDone = pt.condHtml(pt.STEPS[idxOf('PROFIT')], view('IN_PROGRESS', { tasks: TASKS.map(function (t) { return t.task_cd === 'T3' ? Object.assign({}, t, { state: 'DONE' }) : t; }) }), row(), MARKS);
  assert.ok(profitDone.indexOf('<b>완료로 표시됨</b>') > 0 && /<svg class="pb-g done"/.test(profitDone), '자동 판정 단계: 완료로 표시됨');
  const t5na = view('IN_PROGRESS', { tasks: TASKS.map(function (t) { return t.task_cd === 'T5' ? Object.assign({}, t, { state: 'NOT_APPLICABLE' }) : t; }) });
  const boardNa = pt.condHtml(pt.STEPS[idxOf('BOARD_DOC')], t5na, row({ cells: { BOARD_SECRETARIAT: { mark_cd: 'NA' }, BOARD_AUDIT: { mark_cd: 'NA' }, BOARD_MONITOR: { mark_cd: 'NA' }, BOARD_COMPLIANCE: { mark_cd: 'NA' } } }), MARKS);
  assert.ok(boardNa.indexOf('<b>비대상으로 표시됨</b>') > 0 && /<svg class="pb-g na"/.test(boardNa), '이사회: 자료·4칸 모두 대상 아님 → 대상 아님으로 표시됨');
  assert.strictEqual(pt.condHtml(pt.STEPS[idxOf('BOARD_DOC')], v, row({ cells: {} }), MARKS).indexOf('<b>완료 조건</b>') > 0, true, '이사회: 칸이 비면 완료 전');
  assert.strictEqual(txt('NOTICE_CHECK'), '공고 자료에 빠진 것이 없을 때 담당 영업이 [다음]을 누르면 \'확인 완료\'로 표시됩니다. 누가·언제 확인했는지 남습니다.');
  assert.strictEqual(txt('INST_ANALYSIS'), '아래 두 준비 과제에서 모두 [완료로 표시]를 누르면 이 단계도 완료로 표시됩니다.');
  assert.strictEqual(txt('PROFIT'), '수익성 분석표를 올린 뒤 [확정본으로 지정]을 누르면 완료로 표시됩니다. 올리기만 해서는 완료되지 않습니다.');
  assert.strictEqual(txt('BOARD_DOC'), pt.T.cond.stageBoard);
  // 제안서 작성 구간의 옛 3개 문안(PROPOSAL·SUBMIT_DOCS·SUBMIT_APPR)은 새 4단계가 체크 목록을 쓰므로 단계 id가 없어 시험하지 않는다(12-07)
  assert.ok(txt('AGREE_LEGAL').indexOf('6칸') > 0, '협약서 + 협약 체결 품의 여섯 항목');
  assert.strictEqual(txt('RESULT'), '담당 영업이 아래에서 \'선정\'이나 \'탈락\'을 고르면 완료로 표시됩니다(아직 발표 전이면 \'발표 대기\'). 고르는 즉시 저장되고 제안 준비 현황 표에도 보입니다.');
  ['PRIORITY_NEGO', 'CEREMONY'].forEach(function (id) {
    assert.strictEqual(txt(id), T.manual, id);
  });
  // 옛 안내 키·호출은 없다, 함께 다듬은 문구
  assert.ok(pt.T.manualHint === undefined && pt.T.groupHint === undefined && SRC.indexOf('T.manualHint') < 0 && SRC.indexOf('T.groupHint') < 0);
  // 12-07: 이사회 구획 2의 상시 안내 문장은 화면에서 뺐다(원문 '이사회 자료는 이사회 자료 작성 화면에서 만들고 확정합니다.')
  assert.strictEqual(pt.T.boardHint, undefined);
  assert.ok(pt.bodyHtml(model(SB(), idxOf('BOARD_DOC'), { board: { state: 'none' } })).indexOf('이사회 자료는 이사회 자료 작성 화면에서 만들고 확정합니다.') < 0);
  assert.strictEqual(pt.T.noticeNote(2), '공고 자료(입찰 예정일·공고일·접수 마감일·공고 링크)에 빠진 것은 없습니다. 위에 붉게 표시한 2건은 확인만 하면 됩니다.');
  assert.strictEqual(pt.T.noticeNoteView(2), '공고 자료(입찰 예정일·공고일·접수 마감일·공고 링크)에 빠진 것은 없습니다. 위에 붉게 표시한 2건을 확인하세요.');
  // 7단계 구획 제목은 '이사회 자료 준비'(사용자 11-27), 메뉴 화면을 가리키는 안내 문구의 '이사회 자료 작성'은 메뉴 이름 그대로
  assert.strictEqual(pt.T.secDoc, '이사회 자료 준비');
  assert.ok(pt.bodyHtml(model(SB(), idxOf('BOARD_DOC'), { board: { state: 'none' } })).indexOf('이사회 자료 준비</span>') > 0);
});

test('F8 결과 문서 밑 개최일 줄: 결과 뒤 개최일·결과 전 일정(예정)·날짜 없음(등록 전 + 누가 적나)·자료 상태 아니면 줄 없음', function () {
  const base = { state: 'ok', id: 12, confirmed: true, html: '', resultCd: 'PASSED', meeting: '2026-12-03', canResult: true };
  assert.strictEqual(pt.resDateHtml(base), '<dl class="ts-facts"><div><dt>개최일</dt><dd><span class="m">2026-12-03</span></dd></div><div><dt>안건 번호</dt><dd>등록 전</dd></div></dl>');
  assert.strictEqual(pt.resDateHtml(Object.assign({}, base, { agendaNo: '제2026-12호<b>' })),
    '<dl class="ts-facts"><div><dt>개최일</dt><dd><span class="m">2026-12-03</span></dd></div><div><dt>안건 번호</dt><dd><span class="m">제2026-12호&lt;b&gt;</span></dd></div></dl>');
  assert.strictEqual(pt.resDateHtml(Object.assign({}, base, { resultCd: 'SCHEDULED', agendaNo: '제1호' })).indexOf('안건 번호'), -1, '결과 전에는 안건 번호 칸을 그리지 않는다');
  assert.strictEqual(pt.resDateHtml(Object.assign({}, base, { resultCd: 'REJECTED' })).indexOf('<dt>개최일</dt>') > 0, true);
  const sched = pt.resDateHtml(Object.assign({}, base, { resultCd: 'SCHEDULED' }));
  assert.ok(sched.indexOf('<dt>이사회 날짜(예정)</dt><dd><span class="m">2026-12-03</span></dd>') > 0 && sched.indexOf('<dt>개최일</dt>') < 0);
  assert.ok(pt.resDateHtml(Object.assign({}, base, { resultCd: '' })).indexOf('이사회 날짜(예정)') > 0, '결과 전에 일정만 있는 경우');
  const none = pt.resDateHtml(Object.assign({}, base, { resultCd: '', meeting: '' }));
  assert.ok(none.indexOf('<dt>개최일</dt><dd>등록 전</dd>') > 0 && none.indexOf('개최일은 결과를 등록할 때') < 0 && none.indexOf(pt.T.schedView) < 0, '날짜 없음: 등록 전만(안내 dateNoneNote는 12-07에 삭제, 원문 \'개최일은 결과를 등록할 때 실제 개최일로 적습니다.\')');
  const view2 = pt.resDateHtml(Object.assign({}, base, { resultCd: '', meeting: '', canResult: false }));
  assert.ok(view2.indexOf('등록 전') > 0 && view2.indexOf(pt.T.schedView) > 0 && view2.indexOf('개최일은 위') < 0);
  assert.ok(pt.resDateHtml(Object.assign({}, base, { meeting: '<b>' })).indexOf('&lt;b&gt;') > 0 && pt.resDateHtml(Object.assign({}, base, { meeting: '<b>' })).indexOf('<b>') < 0, '날짜 값도 이스케이프');
  ['loading', 'err', 'none'].forEach(function (st) { assert.strictEqual(pt.resDateHtml({ state: st, meeting: '2026-12-03' }), '', st); });
  assert.strictEqual(pt.resDateHtml(undefined), '');
  // 본문: 이사회 구획 5 안에서 결과 문서 뒤, 개최일 줄
  const h = pt.bodyHtml(model(SB({ sections: { date: true, mat_check: true, result: true, cells: false } }), idxOf('BOARD_DOC'), { board: base, resFiles: '<div class="pp-files" data-kind="BOARD_RES"></div>' }));
  const files = h.indexOf('data-kind="BOARD_RES"'), date = h.indexOf('<dt>개최일</dt><dd><span class="m">2026-12-03</span></dd>'), marks = h.indexOf('id="ts-marks-h"');   // 구획 5 안 부서별 확인 소제목(12-07 오후)
  assert.ok(marks > 0 && files > marks && date > files, '구획 2의 부서별 확인 뒤에 결과 문서와 개최일');
  assert.ok(h.indexOf('<div><dt>안건 번호</dt><dd>등록 전</dd></div>') > date, '결과 뒤 번호 없음 = 등록 전');
  const hv = pt.bodyHtml(model(SB({ sections: { date: true, mat_check: true, result: true, cells: false } }), idxOf('BOARD_DOC'), { board: Object.assign({}, base, { agendaNo: '제2026-12호' }), resFiles: '' }));
  assert.ok(hv.indexOf('<div><dt>안건 번호</dt><dd><span class="m">제2026-12호</span></dd></div>') > 0);
  const hs = pt.bodyHtml(model(SB({ sections: { date: true, mat_check: true, result: false, cells: false } }), idxOf('BOARD_DOC'), { board: Object.assign({}, base, { resultCd: 'SCHEDULED', agendaNo: '제1호', canResult: false }), resFiles: '' }));
  assert.ok(hs.indexOf('<dt>안건 번호</dt>') < 0, '결과 전에는 안건 번호 줄이 없다');
});

test('2단계 본문: 약정 값과 기관장 카드를 paneParts에 넘긴다', function () {
  assert.ok(/instFacts\(rec, D, today, id, bv\)/.test(PREP_SRC));
  assert.ok(/bank: bv && D\.lockBank \? D\.lockBank\(bv\) : bv/.test(PREP_SRC));
  assert.ok(/headHtml: hcm && hcm\.paneSection \? hcm\.paneSection\(rec, hcEnv\(\)\) : undefined/.test(PREP_SRC));
});

test('담당자 변경(where change) 409: 코드별 문구가 단계·결재 상황을 말한다', function () {
  const co = function (c) { return { code: c, message: '서버 문구' }; };
  const E = function (c) { return prep.errorInfo(409, co(c), [], 'change'); };
  assert.ok(E('STATE_CHANGED').text.indexOf('담당자 지정이 끝나') >= 0 && E('STATE_CHANGED').after === 'closeReload');
  assert.ok(E('NOT_ASSIGNED').text.indexOf('담당자 지정이 끝난 뒤') >= 0);
  assert.ok(E('PLAN_PENDING').text.indexOf('담당자를 바꿀 수 없습니다') >= 0 && E('PLAN_PENDING').text.indexOf('중단') < 0);
  assert.ok(E('PREP_CANCELLED').text.indexOf('중단된 건') >= 0);
  assert.strictEqual(E('CHANGE_PENDING').text, '담당자 변경 결재가 진행 중이라 지금은 바꿀 수 없습니다. 팀장 결재가 끝나면 다시 하세요.');
  assert.strictEqual(E('CHANGE_PENDING').after, 'closeReload');
  assert.ok(E('GROUP_VER_CHANGED').text.indexOf('반려') < 0);
  // 다른 곳(중단·확정 취소)의 같은 코드 문구는 그대로
  assert.strictEqual(prep.errorInfo(409, co('PLAN_PENDING'), [], 'abort').text, prep.ERR_BY_CODE.PLAN_PENDING.text);
  assert.strictEqual(prep.errorInfo(409, co('STATE_CHANGED'), [], 'abort').text, prep.ERR_BY_CODE.STATE_CHANGED.text);
  // 400 NO_ASSIGNEE_LEFT는 서버 문구·사유 칸으로(건드리지 않음)
  assert.strictEqual(prep.errorInfo(400, { code: 'NO_ASSIGNEE_LEFT', message: '최소 1명' }, [], 'change').after, 'reason');
});
