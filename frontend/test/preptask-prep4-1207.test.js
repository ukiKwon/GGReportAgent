'use strict';
// 제안서 작성 구간 6단계 → 4단계(사용자 12-07, 시안 docs/design/2026-12-07_제안서작성_4단계_시안.html 3판)
//   1 담당자 및 마감일정 · 2 제안서 및 서류 · 3 제안서 품의 · 4 제안 발표 — 단계 정의·완료 조건 판정·본문 구조·배선(정적).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const pa = require('../js/proposalaccess.js');
const prep = require('../js/prep.js');

const ROOT = path.join(__dirname, '..');
function src(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n'); }
const PREP_SRC = src('js/prep.js');
const HTML = src('index.html');

const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'IN_PROGRESS', name: '진행' }, { mark_cd: 'NA', name: '비대상' }, { mark_cd: 'NONE', name: '시작 전' }];
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }
function stepOf(id) { return pt.STEPS[idxOf(id)]; }
function view(over) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', state_name: '', progress: { done: 1, total: 3 },
    confirmed_by: { emp_no: '1', name: '1대리' }, confirmed_at: '2026-12-01T10:00:00+09:00', assignees: [{ emp_no: '1', name: '1대리' }], tasks: [], open_request: null,
    viewer: { is_assignee: true, is_head: false, can_unconfirm: false, can_request_open: false, can_withdraw_open: false, can_request_plan_approval: true, can_start_writing: false, can_cancel: false, can_upload: true } }, over || {});
}
function model(v, id, extra) {
  return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: null, marks: MARKS, rowState: 'none', idx: idxOf(id), markBusy: {} }, extra || {});
}
const PD_OK = { state: 'ok', d: { can_edit: true, steps: [{ step_cd: 'PROPOSAL', plan_date: '2026-12-18', rev_no: 2 }] } };
// 체크 목록의 줄 → [label, text, done]
function lines(id, v) { return pt.p4Checks(stepOf(id), v).map(function (c) { return [c.label, c.text, c.done]; }); }

test('STEPS: 제안서 작성 구간은 4단계, 이름·id, 옛 6단계 id는 새 단계로 대응한다', function () {
  const ids = pt.phaseIdxs('prep').map(function (i) { return pt.STEPS[i].id; });
  assert.deepStrictEqual(ids, ['PREP_PLAN', 'PREP_WRITE', 'PREP_APPR', 'PT']);
  assert.deepStrictEqual(pt.phaseIdxs('prep').map(function (i) { return pt.STEPS[i].label; }), ['담당자 및 마감일정', '제안서 및 서류', '제안서 품의', '제안발표(PT)']);
  assert.strictEqual(pt.LEGACY_STEP.PROPOSAL, 'PREP_WRITE');
  assert.strictEqual(pt.LEGACY_STEP.PRESENT_DOC, 'PREP_WRITE');
  assert.strictEqual(pt.LEGACY_STEP.SUBMIT_APPR, 'PREP_APPR');
  assert.strictEqual(pt.LEGACY_STEP.PROPOSAL_SUBMIT, 'PREP_APPR');
  assert.strictEqual(pt.LEGACY_STEP.PT, 'PT');
  assert.strictEqual(pt.stepRef('SUBMIT_DOCS'), '제안서 작성 2단계');
  assert.strictEqual(pt.stepRef('PT'), '제안서 작성 4단계');
  assert.deepStrictEqual(pt.P4_IDS.map(function (id) { return pt.isPrep4(stepOf(id)); }), [true, true, true, true]);
  assert.strictEqual(pt.isPrep4(stepOf('START')), false);
  assert.deepStrictEqual(stepOf('PREP_WRITE').cells.map(function (c) { return c.cd; }), ['PROPOSAL', 'PRESENT_DOC', 'SUBMIT_DOCS']);
  assert.strictEqual(stepOf('PREP_WRITE').tasks.join(','), 'T4');
});

test('1단계 판정(12-15): 완료 = 작성기한 ∧ 공고 마감일, 진행 = 완료 아님 ∧ (작성기한 ∨ 공고 마감일 ∨ 배정), 그 밖 시작 전', function () {
  const s = stepOf('PREP_PLAN');
  const DUE = { state: 'ok', date: '2026-12-18' }, NODUE = { state: 'ok', date: '' };
  const st = function (asg, due, fin) { return pt.stepState(s, view({ prep4: { asg: asg, due: due, finalDue: fin } }), null, MARKS); };
  const shape = function (x) { return [x.glyph, x.closed]; };
  assert.deepStrictEqual(shape(st(0, DUE, '2026-12-25')), ['done', true], '둘 다');
  assert.deepStrictEqual(shape(st(0, DUE, '')), ['prog', false], '작성기한만');
  assert.deepStrictEqual(shape(st(0, NODUE, '2026-12-25')), ['prog', false], '공고 마감일만');
  assert.deepStrictEqual(shape(st(2, NODUE, '')), ['prog', false], '배정만');
  assert.deepStrictEqual(shape(st(2, DUE, '')), ['prog', false], '배정+작성기한만이라도 완료 아님');
  assert.deepStrictEqual(shape(st(0, NODUE, '')), ['', false], '없음 = 시작 전');
  assert.deepStrictEqual(shape(st(-1, DUE, null)), ['prog', false], '공고 마감일을 못 읽으면 완료로 세지 않음');
  assert.strictEqual(lines('PREP_PLAN', view({ prep4: { asg: 0, due: DUE, finalDue: '' } }))[2][1], '작성기한만 있고 공고 마감일이 없음');
  assert.strictEqual(lines('PREP_PLAN', view({ prep4: { asg: 0, due: NODUE, finalDue: '' } }))[2][1], '공고 마감일 미확인');
  assert.deepStrictEqual(lines('PREP_PLAN', view({ prep4: { asg: 0, due: DUE, finalDue: '2026-12-25' } }))[2], ['공고 마감일', '2026-12-25', true]);
});

test('1단계 완료 조건(12-15): 제안서 담당자는 선택(끝남에 세지 않음), 작성기한·공고 마감일이 있어야 끝남, 담당자 줄은 (선택) 표시', function () {
  const s = stepOf('PREP_PLAN');
  const v = function (p4) { return view({ prep4: Object.assign({ finalDue: '2026-12-25' }, p4) }); };
  assert.strictEqual(pt.p4Done(s, v({ asg: 0, due: { state: 'ok', date: '' } })), false);
  assert.strictEqual(pt.p4Done(s, v({ asg: 0, due: { state: 'ok', date: '2026-12-18' } })), true);
  assert.strictEqual(pt.p4Done(s, v({ asg: -1, due: { state: 'ok', date: '2026-12-18' } })), true);
  const h = pt.condChecksHtml(pt.p4Checks(s, v({ asg: 0, due: { state: 'ok', date: '' } })));
  assert.strictEqual((h.match(/ts-chk-opt/g) || []).length, 1);
  assert.ok(h.indexOf('제안서 담당자<span class="ts-chk-opt"> (선택)</span>') > 0);
});

test('1단계 완료 조건: 제안서 담당자 1명 이상 + 제출 마감일, 읽을 수 없으면 완료로 세지 않고 \'확인할 수 없음\'', function () {
  const s = stepOf('PREP_PLAN');
  const v = function (p4) { return view({ prep4: Object.assign({ finalDue: '2026-12-25' }, p4) }); };
  assert.strictEqual(pt.p4Done(s, v({ asg: 1, due: { state: 'ok', date: '2026-12-18' } })), true);
  assert.deepStrictEqual(lines('PREP_PLAN', v({ asg: 2, due: { state: 'ok', date: '2026-12-18' } })), [['제안서 담당자', '배정 2명', true], ['제출 마감일', '2026-12-18', true], ['공고 마감일', '2026-12-25', true]]);
  assert.strictEqual(pt.p4Done(s, v({ asg: 0, due: { state: 'ok', date: '2026-12-18' } })), true);   // 12-15: 담당자는 선택
  assert.strictEqual(lines('PREP_PLAN', v({ asg: 0, due: { state: 'ok', date: '' } }))[0][1], '아직 배정 없음');
  assert.strictEqual(lines('PREP_PLAN', v({ asg: 0, due: { state: 'ok', date: '' } }))[1][1], '아직 정하지 않음');
  const unk = v({ asg: -1, due: { state: 'ok', date: '2026-12-18' } });
  assert.strictEqual(pt.p4Done(s, unk), true);   // 12-15: 담당자를 못 읽어도 선택 줄이라 마감일만 보고 끝남
  assert.strictEqual(lines('PREP_PLAN', unk)[0][1], '확인할 수 없음');
  const unk2 = v({ asg: 2, due: { state: 'unknown' } });
  assert.strictEqual(pt.p4Done(s, unk2), false);
  assert.strictEqual(lines('PREP_PLAN', unk2)[1][1], '확인할 수 없음');
  assert.strictEqual(pt.p4Done(s, view()), false, 'view.prep4가 없어도 죽지 않는다');
});

test('PREP4.salesCounts: 기본은 영업 담당을 세지 않고, 켜면 영업 담당도 제안서 담당자로 센다(한 줄 설정)', function () {
  const v = view({ assignees: [{ emp_no: '1', name: '1대리' }] });
  const asg = { assign: { id: 'B1', state: 'ok', d: { assignees: [{ emp_no: 'E1' }, { emp_no: 'E2' }] } } };
  assert.strictEqual(pt.PREP4.salesCounts, false);
  assert.strictEqual(pt.assignCount(null, false, v), -1, '목록을 못 받았으면 모름');
  assert.strictEqual(pt.assignCount(asg, false, v), 2);
  assert.strictEqual(pt.assignCount({ assign: { state: 'loading' } }, false, v), -1);
  assert.strictEqual(pt.assignCount(null, true, v), 1);
  assert.strictEqual(pt.assignCount(asg, true, v), 3);
  assert.strictEqual(pt.prep4Facts(v, { pa: asg }).asg, 2);
  pt.PREP4.salesCounts = true;
  try { assert.strictEqual(pt.prep4Facts(v, { pa: null }).asg, 1); } finally { pt.PREP4.salesCounts = false; }
});

test('2단계 완료 조건: 제안서 확정본 1건 이상(자동 연계) + 필수 제출서류 모두 준비', function () {
  const s = stepOf('PREP_WRITE');
  const fin = [{ name: '가람시_제안서_확정본.pdf', kind: 'PROP_FINAL', approved_at: '2026-12-15T10:00:00+09:00', approver_name: '최영업', task_id: 7 }];
  const ok = view({ proposal_final: fin, prep4: { docs: { m: 8, n: 8 } } });
  assert.strictEqual(pt.p4Done(s, ok), true);
  assert.deepStrictEqual(lines('PREP_WRITE', ok), [['제안서 확정본', '결재 마친 1건 들어옴', true], ['제출서류 준비', '필수 8개 모두 준비됨', true]]);
  const none = view({ proposal_final: [], prep4: { docs: { m: 8, n: 8 } } });
  assert.strictEqual(pt.p4Done(s, none), false);
  assert.strictEqual(lines('PREP_WRITE', none)[0][1], '결재 마친 확정본 아직 없음');
  const unk = view({ prep4: { docs: { m: 8, n: 8 } } });   // 서버가 아직 proposal_final을 싣지 않음
  assert.strictEqual(pt.p4Done(s, unk), false);
  assert.strictEqual(lines('PREP_WRITE', unk)[0][1], '확인할 수 없음');
  const part = view({ proposal_final: fin, prep4: { docs: { m: 8, n: 6 } } });
  assert.strictEqual(pt.p4Done(s, part), false);
  assert.strictEqual(lines('PREP_WRITE', part)[1][1], '필수 8개 중 6개 준비');
  assert.strictEqual(lines('PREP_WRITE', view({ proposal_final: fin, prep4: { docs: { m: 0, n: 0 } } }))[1][1], '필수 서류 없음');
  assert.strictEqual(pt.p4Done(s, view({ proposal_final: fin, prep4: { docs: { m: 0, n: 0 } } })), false, '필수 0개는 끝난 것이 아니다');
  assert.strictEqual(lines('PREP_WRITE', view({ proposal_final: fin }))[1][1], '확인할 수 없음');
});

test('prep4Facts: 제출서류 숫자(살아 있는 목록 → 현황 줄 칸), 품의 자료 수, 마감일 정리', function () {
  const v = view();
  const sd = { state: 'ok', d: { items: [], unused_items: [], summary: { req_total: 2, req_ready: 1 } } };
  assert.deepStrictEqual(pt.prep4Facts(v, { sd: sd }).docs, { m: 2, n: 1 });
  const row = { cells: { SUBMIT_DOCS: { docs_required: 3, docs_ready: 3 } } };
  assert.deepStrictEqual(pt.prep4Facts(v, { row: row }).docs, { m: 3, n: 3 });
  assert.strictEqual(pt.prep4Facts(v, {}).docs, null);
  const attach = [{ valid: true, task_cd: 'PROP_APPR' }, { valid: false, task_cd: 'PROP_APPR' }, { valid: true, task_cd: 'T3' }, { valid: true, task_cd: 'PROP_APPR' }];
  assert.strictEqual(pt.apprCount(attach), 2);
  assert.strictEqual(pt.apprCount(null), -1);
  const due = pt.planDueOf(PD_OK);
  assert.deepStrictEqual([due.state, due.date, due.rev, due.canEdit], ['ok', '2026-12-18', 2, true]);
  assert.strictEqual(pt.planDueOf(null).state, 'unknown');
  assert.strictEqual(pt.planDueOf({ state: 'loading' }).state, 'loading');
  assert.strictEqual(pt.planDueOf({ state: 'err' }).state, 'unknown');
  assert.strictEqual(pt.planDueOf({ state: 'ok', d: { steps: [] } }).state, 'unknown', 'PROPOSAL 단계가 없으면 모름');
  assert.strictEqual(pt.prep4Facts(v, { row: { cells: { PT: { mark_cd: 'DONE' } } }, marks: MARKS }).ptMark, 'DONE');
});

test('3단계 완료 조건: 품의 자료(PROP_APPR 유효 파일) 1건 이상, 기준 건수는 PREP4.apprMin', function () {
  const s = stepOf('PREP_APPR');
  assert.strictEqual(pt.p4Done(s, view({ prep4: { apprN: 1 } })), true);
  assert.deepStrictEqual(lines('PREP_APPR', view({ prep4: { apprN: 1 } })), [['품의 자료', '1건 올림', true]]);
  assert.strictEqual(pt.p4Done(s, view({ prep4: { apprN: 0 } })), false);
  assert.strictEqual(lines('PREP_APPR', view({ prep4: { apprN: 0 } }))[0][1], '아직 올리지 않음');
  assert.strictEqual(lines('PREP_APPR', view({ prep4: { apprN: -1 } }))[0][1], '확인할 수 없음');
  assert.strictEqual(lines('PREP_APPR', view())[0][1], '확인할 수 없음');
  pt.PREP4.apprMin = 2;
  try { assert.strictEqual(pt.p4Done(s, view({ prep4: { apprN: 1 } })), false); assert.strictEqual(pt.p4Done(s, view({ prep4: { apprN: 2 } })), true); } finally { pt.PREP4.apprMin = 1; }
});

test('4단계 완료 조건: 발표 일시와 장소가 모두 있어야 완료, 옛 PT 칸 완료·비대상 표시도 인정한다', function () {
  const s = stepOf('PT');
  const v = function (p, f) { return view({ presentation: p, prep4: f }); };
  assert.strictEqual(pt.p4Done(s, v({ date: '2026-12-20', start_time: '14:00', place: '3층 회의실' })), true);
  assert.strictEqual(lines('PT', v({ date: '2026-12-20', start_time: '14:00', place: '3층 회의실' }))[0][1], '2026-12-20 14:00 · 3층 회의실');
  assert.strictEqual(pt.p4Done(s, v({ date: '2026-12-20', start_time: '14:00', place: null })), false);
  assert.strictEqual(lines('PT', v({ date: '2026-12-20', start_time: '14:00', place: null }))[0][1], '일시만 적음');
  assert.strictEqual(lines('PT', v({ date: null, start_time: null, place: '시청' }))[0][1], '장소만 적음');
  assert.strictEqual(lines('PT', v({ date: null, start_time: null, place: null }))[0][1], '아직 적지 않음');
  assert.strictEqual(lines('PT', view())[0][1], '확인할 수 없음', '서버가 아직 안 실으면');
  assert.strictEqual(pt.p4Done(s, v(undefined, { ptMark: 'DONE' })), true);
  const row = function (mk) { return { cells: { PT: { mark_cd: mk } } }; };
  assert.deepStrictEqual([pt.stepState(s, view(), row('DONE'), MARKS).closed, pt.stepState(s, view(), row('DONE'), MARKS).glyph], [true, 'done']);
  assert.deepStrictEqual([pt.stepState(s, view(), row('NA'), MARKS).closed, pt.stepState(s, view(), row('NA'), MARKS).glyph], [true, 'na']);
  assert.strictEqual(pt.stepState(s, view(), row('IN_PROGRESS'), MARKS).closed, false);
});

test('stepState: 새 4단계는 완료 조건(view.prep4)이 끝남을 정한다(글리프·숫자)', function () {
  const s = stepOf('PREP_PLAN');
  const st = function (p4) { return pt.stepState(s, view({ prep4: p4 }), null, MARKS); };
  const DUE = { state: 'ok', date: '2026-12-18' };
  assert.deepStrictEqual([st({ asg: 1, due: DUE, finalDue: '2026-12-25' }).glyph, st({ asg: 1, due: DUE, finalDue: '2026-12-25' }).closed], ['done', true]);
  assert.deepStrictEqual(st({ asg: 1, due: { state: 'ok', date: '' }, finalDue: '' }), { glyph: 'prog', text: '할 일', cnt: '완료 1/3', closed: false });
  assert.deepStrictEqual(st({}), { glyph: '', text: '할 일', cnt: '완료 0/3', closed: false });
});

test('본문 맨 위: 모든 새 단계는 제목 바로 아래 완료 조건 체크 목록(.ts-chk.ts-cond)만, 손 체크 단추·표 칸 목록·작성 시작 단추가 없다', function () {
  pt.P4_IDS.forEach(function (id) {
    const h = pt.bodyHtml(model(view({ prep4: { asg: 1, due: { state: 'ok', date: '2026-12-18' }, docs: { m: 2, n: 2 }, apprN: 1 } }), id, { pd: PD_OK }));
    assert.ok(h.indexOf('</h3><div class="ts-chk ts-cond" role="group" aria-label="완료 조건, 꼭 끝낼 ') > 0, id + ' — 제목 바로 아래 체크 목록');
    ['ts-subs', 'ts-mk', 'ts-markrow', 'data-act="mark"', 'ts-hold', 'data-act="start-ask"', '제안서 작성하기', '제안서 작성 중입니다.', '아직 안 끝난 단계', 'class="pp-next"'].forEach(function (x) {
      assert.ok(h.indexOf(x) < 0, id + ' — ' + x + ' 없음');
    });
    assert.ok(h.indexOf('<div class="ts-pager">') > 0, id + ' 이전·다음은 그대로');
  });
  // 끝난 조건은 ✓ + is-done(초록), 남은 조건은 ○ + is-open
  const done = pt.bodyHtml(model(view({ prep4: { apprN: 1 } }), 'PREP_APPR'));
  assert.ok(/<li class="is-done">/.test(done) && done.indexOf('<p class="ts-chk-all">체크표시 모두 완료됨 (*필수 항목)</p>') > 0);
  const open = pt.bodyHtml(model(view({ prep4: { apprN: 0 } }), 'PREP_APPR'));
  assert.ok(/<li class="is-open">/.test(open) && open.indexOf('ts-chk-all') < 0);
  // 옛 완료 조건 줄(ts-okline)은 없다
  assert.ok(pt.condHtml(stepOf('PREP_WRITE'), view(), null, MARKS) === '');
});

test('1단계 본문: 수기 제출일과 읽기 전용 공고 제출일, 사전준비 승인 요청 줄은 없다', function () {
  const v = view({ prep4: { asg: 1, due: { state: 'ok', date: '2026-12-18' } } });
  const h = pt.bodyHtml(model(v, 'PREP_PLAN', { pd: PD_OK }));
  assert.ok(!/plan-ask/.test(h) && !/start-ask/.test(h) && h.indexOf('사전준비 승인 요청') < 0);
  assert.ok(/<input id="pd-date" type="date" value="2026-12-18"/.test(h) && /data-act="pd-save"/.test(h), '영업(담당)은 입력·[저장]');
  assert.ok(h.indexOf('<label class="pa-sub" for="pd-date">제안서 작성기한<span class="dlg-req" aria-hidden="true">*</span></label>') > 0);
  const manualPd = { state: 'ok', d: Object.assign({}, PD_OK.d, { final_submit_due: { notice_date: null, plan_date: null, rev_no: 0, can_edit: true } }) };
  const manual = pt.dueBoxHtml({ pd: manualPd });
  assert.ok(manual.includes('<input id="pd-final-date" type="date" value="" aria-required="true" aria-describedby="pd-final-err pd-final-hint">'));
  assert.ok(manual.includes('data-act="pd-final-save"') && manual.includes('<span class="pa-err" id="pd-final-hint">공고 마감일 미확인'));
  const manualSet = pt.dueBoxHtml({ pd: { state: 'ok', d: Object.assign({}, PD_OK.d, { final_submit_due: { notice_date: null, plan_date: '2026-12-20', rev_no: 1, can_edit: true } }) } });   // 12-15: 직접 입력됨(파랑)
  assert.ok(manualSet.includes('<span class="pa-info" id="pd-final-hint">공고 마감일 직접 입력됨') && !manualSet.includes('미확인'));
  assert.ok(!pt.dueBoxHtml({ pd: PD_OK, row: { proposal_prep: { submit: { due_notice: '2026-12-22' } } } }).includes('pd-final-hint'));   // 공고 확인값이 있으면 힌트 없음
  const missing = pt.dueBoxHtml({ pd: Object.assign({}, manualPd, { finalErr: pt.T.p4.finalDueNeed, finalBad: true }) });
  assert.ok(missing.includes('aria-invalid="true"') && missing.includes('제안서 공고 마감일을 입력하세요.'));
  assert.ok(missing.includes('<span class="pa-note" id="pd-final-hint">공고 마감일 미확인'), '오류 문장이 뜨면 미확인은 낮춘다');
  const server = pt.dueBoxHtml({ pd: Object.assign({}, manualPd, { finalErr: '서버 오류' }) });
  assert.ok(!server.includes('aria-invalid') && server.includes('서버 오류'), '5xx·네트워크는 문장만');
  const withNotice = pt.dueBoxHtml({ pd: PD_OK, row: { proposal_prep: { submit: { due_notice: '2026-12-22', submitted_on: '2026-12-19' } } } });
  assert.ok(withNotice.includes('<input id="pd-final-date" type="date" value="2026-12-22" readonly'));
  assert.ok(withNotice.indexOf('제안서 작성기한') < withNotice.indexOf('제안서 공고 마감일'));
  assert.strictEqual((withNotice.match(/<input/g) || []).length, 2);
  assert.ok(!withNotice.includes('2026-12-19'));
  const stored = manualPd.d.final_submit_due;
  stored.can_edit = false;
  const denied = pt.dueBoxHtml({ pd: manualPd });
  assert.ok(denied.includes('<input id="pd-final-date" type="date" value="" readonly') && !denied.includes('data-act="pd-final-save"'));
  stored.can_edit = true;
  stored.plan_date = '2026-12-20';
  assert.strictEqual(pt.finalDueOf(manualPd).date, '2026-12-20');
  // 12-16: 공고 자료가 있어도 직접 입력이 먼저 보이고(직접 입력 > 공고 상태 기록 > 공고 자료) 고칠 수 있다. 직접 입력이 있으면 [공고 값으로 돌아가기]
  stored.notice_date = '2026-12-22';
  const both = pt.finalDueOf(manualPd);
  assert.deepStrictEqual([both.date, both.basis, both.differs, both.canEdit, both.canClear], ['2026-12-20', 'manual', true, true, false]);
  stored.can_clear = true;
  const withClear = pt.dueBoxHtml({ pd: manualPd });
  assert.ok(withClear.includes('data-act="pd-final-clear">공고 값으로 돌아가기</button>') && withClear.includes('공고 마감일 직접 입력됨 · 공고 자료 2026-12-22'));
  // 서버 effective_*가 있으면 그대로 따른다: 기록 값이 공고 자료보다 앞, 같으면 '다르다'는 말이 없다
  stored.plan_date = null; stored.record_date = '2026-12-21'; stored.effective_date = '2026-12-21'; stored.effective_basis = 'record'; stored.can_clear = false;
  const rec = pt.finalDueOf(manualPd);
  assert.deepStrictEqual([rec.date, rec.basis, rec.record, rec.canClear], ['2026-12-21', 'record', '2026-12-21', false]);
  assert.ok(pt.dueBoxHtml({ pd: manualPd }).includes('<span class="pa-info" id="pd-final-hint">공고 상태 기록의 마감일 · 공고 자료 2026-12-22'));
  stored.record_date = null; stored.effective_date = '2026-12-22'; stored.effective_basis = 'notice';
  assert.deepStrictEqual([pt.finalDueOf(manualPd).basis, pt.dueBoxHtml({ pd: manualPd }).includes('pd-final-hint')], ['notice', false]);   // 공고 자료 값은 힌트 없음, 입력은 가능
  assert.strictEqual(pt.finalDueOf(manualPd).canEdit, true);
  assert.ok(h.indexOf('미정') < 0, '미정 체크 없음');
  // 읽기만(can_edit 아님): 값만
  const ro = pt.bodyHtml(model(v, 'PREP_PLAN', { pd: { state: 'ok', d: { can_edit: false, steps: [{ step_cd: 'PROPOSAL', plan_date: '2026-12-18', rev_no: 2 }] } } }));
  assert.ok(ro.indexOf('id="pd-date"') < 0 && ro.indexOf('data-act="pd-save"') < 0 && ro.indexOf('<div class="ts-form"><span class="pa-sub">제안서 작성기한</span><span>2026-12-18</span></div>') > 0);   // 12-11 날짜 두 줄 맞춤: 읽기 전용도 이름표+값 한 줄
  // 값 없음·불러오는 중·못 읽음
  assert.ok(pt.bodyHtml(model(v, 'PREP_PLAN', { pd: { state: 'ok', d: { can_edit: false, steps: [{ step_cd: 'PROPOSAL', plan_date: null, rev_no: 0 }] } } })).indexOf('<span>아직 정하지 않음</span>') > 0);
  assert.ok(pt.bodyHtml(model(v, 'PREP_PLAN', { pd: { state: 'loading' } })).indexOf('마감일을 불러오는 중입니다…') > 0);
  const bad = pt.bodyHtml(model(v, 'PREP_PLAN', { pd: { state: 'err' } }));
  assert.ok(bad.indexOf('마감일을 확인할 수 없습니다.') > 0 && /data-act="pd-retry"/.test(bad));
  // 오류 줄·저장 중
  const err = pt.bodyHtml(model(v, 'PREP_PLAN', { pd: Object.assign({}, PD_OK, { err: '<b>x</b>' }) }));
  assert.ok(err.indexOf('<b>x</b>') < 0 && err.indexOf('&lt;b&gt;x&lt;/b&gt;') > 0 && /id="pd-err" role="alert"/.test(err), '오류 문구는 이스케이프');
  const busy = pt.bodyHtml(model(v, 'PREP_PLAN', { pd: Object.assign({}, PD_OK, { busy: true }) }));
  assert.ok(/aria-disabled="true">저장 중…<\/button>/.test(busy) && /id="pd-date" type="date" value="2026-12-18" readonly/.test(busy));
  // 서버 값 이스케이프
  const evil = pt.bodyHtml(model(v, 'PREP_PLAN', { pd: { state: 'ok', d: { can_edit: true, steps: [{ step_cd: 'PROPOSAL', plan_date: '"><script>x', rev_no: 1 }] } } }));
  assert.ok(evil.indexOf('<script>') < 0);
  // 담당자 지정 전·끝난 건
  assert.ok(pt.bodyHtml(model(view({ state_cd: 'CONFIRMED' }), 'PREP_PLAN')).indexOf(pt.T.proposalLater) < 0);   // 담당자 지정 전 문장은 상단 띠(NEXT 176 2차)
  assert.ok(pt.bodyHtml(model(view({ state_cd: 'CANCELLED' }), 'PREP_PLAN')).indexOf('data-act="plan-ask"') < 0);   // 12-11부터 어느 상태에도 없다
});

test('담당자는 최종 제출일을 비워서 다음으로 넘어갈 수 없고 새 입력값은 먼저 저장한다', function () {
  const pd = { state: 'ok', d: { can_edit: true, final_submit_due: { plan_date: '2026-12-20', can_edit: true } } };
  const input = { value: '' }, calls = [];
  const helper = PREP_SRC.slice(PREP_SRC.indexOf('function readyFinalDue('), PREP_SRC.indexOf('function loadPlanDue('));
  const next = function () {};
  const ready = new Function('pdNow', 'root', 'S', 'el', 'onPlanDue', 'openNextAsk', helper + '\nreturn readyFinalDue;')(
    function () { return pd; }, { preptask: pt }, {}, function (id) { return id === 'pd-final-date' ? input : null; },
    function (final, done) { calls.push([final, done, input.value]); }, next);
  assert.strictEqual(ready(), false);
  input.value = '2026-12-21';
  assert.strictEqual(ready(), false);
  assert.deepStrictEqual(calls, [[true, next, ''], [true, next, '2026-12-21']]);
  input.value = '2026-12-20';
  assert.strictEqual(ready(), true);
});

test('배정 상자: 담당자 표는 소속|이름|업무 순서, 마감일 칸이 상자 맨 아래에 붙고 꺼진 상자·상자 없음은 마감일을 따로 한 상자로', function () {
  const acc = pa.parseAccess({ access: { basis: 'SALES_ASSIGNEE', sections: { prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, view_requests: null, proposal_assign: { enabled: true, reason: '' } } });
  const d = pa.parseAssignees({ assignees: [{ emp_no: 'E1', name: '김전산', org_label: '전산팀', kind_cd: 'IT' }], pending: [{ req_id: 'R5', subject_name: '박정보', kind_cd: 'IT', approver_name: '오부장' }], candidates: [], can_request: false, max_assignees: 10 });
  const st = { assign: { id: 'B1', state: 'ok', d: d }, sel: [], skip: false };
  const box = pa.assignBoxHtml(acc, st, '<div class="pa-due">EXTRA</div>');
  assert.ok(box.indexOf('<th>소속</th><th>이름</th><th>업무</th>') > 0, '현재 배정된 사람 표 머리');
  assert.ok(box.indexOf('<td>전산팀</td><td>김전산</td>') > 0, '칸 순서');
  assert.ok(box.indexOf('<th>대상</th><th>업무</th>') > 0 && box.indexOf('종류') < 0, '대기 표도 업무, 종류 글자는 없다');
  assert.ok(/<div class="pa-due">EXTRA<\/div><\/div><\/div>$/.test(box), '마감일 칸은 상자 맨 아래');
  assert.ok(pa.assignBoxHtml(acc, { assign: { state: 'loading' } }, 'EX').indexOf('EX</div></div>') > 0);
  assert.ok(pa.assignBoxHtml(acc, { assign: { state: 'err' } }, 'EX').indexOf('EX</div></div>') > 0);
  assert.ok(pa.assignBoxHtml(acc, st).indexOf('undefined') < 0, 'extra 없이도 그대로');
  // 꺼진 상자는 마감일이 따로 한 상자
  const off = pa.parseAccess({ access: { basis: 'SALES_ASSIGNEE', sections: { prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, view_requests: null, proposal_assign: { enabled: false, reason: 'WATCH' } } });
  const h = pt.bodyHtml(model(view(), 'PREP_PLAN', { access: off, pd: PD_OK }));
  assert.ok(h.indexOf('pa-off') > 0 && h.indexOf('id="pd-sec"') > 0 && h.indexOf('class="pa-due"') > 0);
  // 켜진 상자: 같은 .pa-sec 안(별도 pd-sec 없음)
  const on = pt.bodyHtml(model(view(), 'PREP_PLAN', { access: acc, pa: st, pd: PD_OK }));
  assert.ok(on.indexOf('id="pa-assign"') > 0 && on.indexOf('id="pd-sec"') < 0 && on.indexOf('class="pa-due"') > on.indexOf('id="pa-assign"'));
});

test('2단계 본문: 제안서 확정본 표(파일 이름|결재 완료일|결재자), 0건일 때만 [내 작업함으로 가기], 내려받기 없음, 올리기·지우기 단추 없음', function () {
  const fin = [{ name: '가람시_제안서_확정본.pdf', kind: 'PROP_FINAL', approved_at: '2026-12-15T10:00:00+09:00', approver_name: '최영업 팀장', task_id: 7 }];
  const one = pt.bodyHtml(model(view({ proposal_final: fin }), 'PREP_WRITE'));
  assert.ok(one.indexOf('<th>파일 이름</th><th>결재 완료일</th><th>결재자</th>') > 0);
  assert.ok(one.indexOf('<td>가람시_제안서_확정본.pdf</td><td>2026-12-15</td><td>최영업 팀장</td>') > 0);
  assert.ok(one.indexOf('data-nav="tasks"') < 0, '1건 이상이면 단추 없음');
  assert.ok(one.indexOf('내려받기') < 0 && one.indexOf('data-act="download"') < 0 && one.indexOf('data-act="upload"') < 0);
  assert.ok(one.indexOf('class="tb-empty"') < 0);
  const none = pt.bodyHtml(model(view({ proposal_final: [] }), 'PREP_WRITE'));
  assert.ok(/<button type="button" data-act="go-nav" data-nav="tasks">내 작업함으로 가기<\/button>/.test(none), '0건이면 단추');
  assert.ok((none.match(/class="tb-empty"/g) || []).length === 1, '빈 표도 머리줄 + 빈 행 1줄');
  assert.ok(none.indexOf('<th>파일 이름</th>') > 0);
  const unk = pt.bodyHtml(model(view(), 'PREP_WRITE'));
  assert.ok(unk.indexOf('data-nav="tasks"') > 0 && unk.indexOf('확정본 목록을 확인하지 못했습니다.') > 0 && unk.indexOf('class="ts-note">확인할 수 없음</p>') < 0, '확인 불가도 단추(줄 안, 12-14)');
  // 영업이 아닌 열람자에게도 같은 단추
  assert.ok(pt.bodyHtml(model(view({ proposal_final: [], viewer: { is_assignee: false } }), 'PREP_WRITE')).indexOf('data-nav="tasks"') > 0);
  // 순수 표: 비어 있어도 '없음' 글자를 쓰지 않는다
  const t = pt.finalDocsHtml({ state: 'ok', list: [] });
  assert.ok(t.indexOf('없음') < 0 && t.indexOf('<tr class="tb-empty"><td colspan="3"><span class="tb-empty-in"><span class="tb-empty-t">결재를 마친 확정본이 없습니다.</span><button type="button" data-act="go-nav" data-nav="tasks">내 작업함으로 가기</button></span></td></tr>') > 0);
  assert.ok(pt.finalDocsHtml({ state: 'unknown', list: [] }).indexOf('확정본 목록을 확인하지 못했습니다.') > 0);
  assert.ok(pt.finalDocsHtml(null).indexOf('data-nav="tasks"') > 0, '모양이 이상해도 죽지 않는다');
  // 서류 목록 절은 확정본 표 뒤에 그대로
  assert.ok(one.indexOf('data-step="SUBMIT_DOCS"') > one.indexOf('>제안서 확정본</h4>'));
});

test('XSS: 확정본 파일 이름·결재자·발표 일시·장소는 이스케이프한다', function () {
  const evil = '<img src=x onerror=alert(1)>';
  const w = pt.bodyHtml(model(view({ proposal_final: [{ name: evil, approved_at: '2026-12-15T10:00:00+09:00', approver_name: evil }] }), 'PREP_WRITE'));
  assert.ok(w.indexOf('<img') < 0 && w.indexOf('&lt;img src=x onerror=alert(1)&gt;') > 0);
  const p = pt.bodyHtml(model(view({ presentation: { date: '2026-12-20', start_time: '14:00', place: evil } }), 'PT'));
  assert.ok(p.indexOf('<img') < 0 && p.indexOf('&lt;img') > 0);
});

test('3단계 본문: 품의 자료 목록(PROP_APPR)만 — 기관 제출 기록·표 칸 묶음 없음, 첨부 목록을 못 받은 담당자는 안내', function () {
  const files = '<div class="pp-files" data-kind="PROP_APPR">FILES</div>';
  const h = pt.bodyHtml(model(view(), 'PREP_APPR', { apprFiles: files }));
  assert.ok(h.indexOf('<h4 class="ts-sec-h">제안서 품의 자료</h4>' + files) > 0);
  ['기관 제출 기록', '제안 준비 현황 표 칸', 'ts-subs', '감시', '재산상이익'].forEach(function (x) { assert.ok(h.indexOf(x) < 0, x + ' 없음'); });
  assert.ok(pt.bodyHtml(model(view(), 'PREP_APPR')).indexOf('담당자 화면에서는 파일 이름만 볼 수 있습니다.') > 0);
  assert.ok(pt.bodyHtml(model(view({ state_cd: 'CONFIRMED' }), 'PREP_APPR')).indexOf(prep.T.tasksLater) < 0);   // 담당자 지정 전 문장은 상단 띠(NEXT 176 2차)
});

test('4단계 본문: 발표 일시·발표 장소 읽기용(입력칸·저장 없음), 없으면 —', function () {
  const h = pt.bodyHtml(model(view({ presentation: { date: '2026-12-20', start_time: '14:00', place: '3층 회의실' } }), 'PT'));
  assert.ok(h.indexOf('<dt>발표 일시</dt><dd><span class="m">2026-12-20 14:00</span></dd>') > 0 && h.indexOf('<dt>발표 장소</dt><dd><span class="m">3층 회의실</span></dd>') > 0);
  assert.ok(h.indexOf('<input') < 0 && h.indexOf('저장') < 0 && h.indexOf('data-act="mark"') < 0);
  const e = pt.bodyHtml(model(view({ presentation: { date: null, start_time: null, place: null } }), 'PT'));
  assert.ok(e.indexOf('<dd>—</dd>') > 0);
  assert.ok(pt.bodyHtml(model(view(), 'PT')).indexOf('확인할 수 없음') > 0);
});

test('prep.endHtml: [제안서 작성하기]·start-ask·확인 줄은 어느 상태에도 없다(NEXT 178), 옛 승인 대기 안내와 작성 중 줄만 남는다', function () {
  const v = function (state, vw) { return view({ state_cd: state, viewer: Object.assign({ is_assignee: true, can_request_plan_approval: true, can_start_writing: true }, vw || {}) }); };
  ['IN_PROGRESS', 'WRITABLE'].forEach(function (s) {
    assert.strictEqual(prep.endHtml(v(s), { confirm: { kind: 'start' } }), '', s);
    assert.strictEqual(prep.endHtml(v(s), {}, { noStart: true }), '', s);
  });
  const p = prep.endHtml(v('APPROVAL_PENDING'), {});
  assert.ok(p.indexOf('tm-pendbox') > 0 && !/start-ask|plan-ask/.test(p) && p.indexOf('제안서 작성하기') < 0);
  assert.ok(/data-act="to-tasks"/.test(prep.endHtml(v('WRITING'), {})));
  assert.strictEqual(prep.endHtml(v('WRITING'), {}, { noStart: true }), '');
  assert.ok(!/plan-ok/.test(prep.endHtml(v('IN_PROGRESS'), { confirm: { kind: 'plan' } }, { noStart: true })), '옛 확인 줄 요청이 와도 그리지 않는다');
  ['IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING'].forEach(function (s) {
    const h = pt.bodyHtml(model(view({ state_cd: s, viewer: { is_assignee: true, can_start_writing: true } }), 'PREP_PLAN', { pd: PD_OK }));
    assert.ok(!/start-ask|to-tasks/.test(h) && h.indexOf('제안서 작성하기') < 0, s + ' — 1단계 본문에 단추 없음');
  });
  assert.strictEqual(pt.PREP4.startBtn, undefined, '스위치도 없어졌다');
});

test('FILE_KINDS: 품의 자료 PROP_APPR만 등록(확정본 지정 없음), 제안서 확정본 PROP_FINAL은 등록하지 않는다', function () {
  assert.strictEqual(prep.FILE_KINDS.PROP_APPR.pick, false);
  assert.strictEqual(prep.FILE_KINDS.PROP_FINAL, undefined);
  const rows = [{ attach_id: 1, name: '품의.pdf', size_bytes: 10, valid: true, task_cd: 'PROP_APPR', uploaded_at: '2026-12-07T10:00:00+09:00', uploaded_by: { name: '1대리' } },
    { attach_id: 2, name: '수익성.xlsx', size_bytes: 10, valid: true, task_cd: null, uploaded_at: '2026-12-07T10:00:00+09:00' }];
  const h = prep.filesHtml({ rows: rows, viewer: { can_upload: true }, task: 'PROP_APPR', title: '' });
  assert.ok(h.indexOf('data-kind="PROP_APPR"') > 0 && h.indexOf('품의.pdf') > 0 && h.indexOf('수익성.xlsx') < 0 && h.indexOf('data-act="setconfirm"') < 0);
});

test('caseHtml: 전산·디자이너 담당자는 구간 막대 아래 [작업함으로 이동] 안내(읽기 전용 pa-ro 앞), 영업 담당과 다른 구간에는 없다', function () {
  const mk = function (basis) { return pa.parseAccess({ access: { basis: basis, sections: { prep: 'NONE', proposal: 'WRITE', after: 'NONE' }, view_requests: null, proposal_assign: null } }); };
  const h = pt.caseHtml(model(view({ viewer: { is_assignee: false } }), 'PREP_PLAN', { access: mk('PROPOSAL_ASSIGNEE') }));
  assert.ok(h.indexOf('class="gd-band"') > 0 && h.indexOf('class="gd-band"') < h.indexOf('class="ts-detail"'));   // 읽기 전용 알림은 상단 띠 한 개(NEXT 176 2차)
  assert.ok(/<button type="button" data-act="go-nav" data-nav="tasks">작업함으로 이동<\/button>/.test(h));
  assert.ok(h.indexOf('<b>읽기 전용</b> — 제안서 작성·파일 공유는 작업함에서 합니다') > 0 && h.indexOf('이 구간은 읽기만 할 수 있습니다.') < 0);   // 띠 전용 문안(마침표 없음)
  assert.strictEqual((h.match(/class="gd-band"/g) || []).length, 1, '한 번만');
  assert.ok(pt.caseHtml(model(view(), 'PREP_PLAN', { access: mk('SALES_ASSIGNEE') })).indexOf('data-nav="tasks"') < 0);
  assert.ok(pt.caseHtml(model(view(), 'PREP_PLAN', {})).indexOf('data-nav="tasks"') < 0, 'access 없으면 그대로');
  // 12-12 qa F5: 접근 응답이 없어도 view_basis 가 담당자면 2구간에 같은 안내(잠금은 pa.afterPaintGrant), 영업 담당(view_basis 다른 값)은 그대로
  assert.strictEqual((pt.caseHtml(model(view({ view_basis: 'PROPOSAL_ASSIGNEE', viewer: { is_assignee: false } }), 'PREP_PLAN', {})).match(/class="gd-band"/g) || []).length, 1);
  assert.ok(pt.caseHtml(model(view({ view_basis: 'SALES_ASSIGNEE' }), 'PREP_PLAN', {})).indexOf('data-nav="tasks"') < 0);
  assert.ok(pt.caseHtml(model(view({ viewer: { is_assignee: false } }), 'START', { access: mk('PROPOSAL_ASSIGNEE') })).indexOf('data-nav="tasks"') < 0, '제안 사전준비 구간에는 없다');
  // 읽기 전용 잠금이 이동·다시 시도 단추를 지우지 않는다
  const own = fs.readFileSync(path.join(ROOT, 'js', 'proposalaccess.js'), 'utf8');
  assert.ok(/KEEP_ACT = \[[^\]]*'go-nav'[^\]]*'pd-retry'/.test(own));
});

test('배선(정적): prep.js 마감일 불러오기·저장·초안·goNav(작업함)·단계 id, index.html CSS', function () {
  assert.ok(/req\('GET', base\(id\) \+ '\/plan-dates', undefined, ui\('prep_detail', 'plan_open'\)\)/.test(PREP_SRC), '마감일 불러오기');
  assert.ok(PREP_SRC.includes("final ? 'FINAL_SUBMIT_DUE' : 'PROPOSAL'"));
  assert.ok(/req\('PUT', base\(id\) \+ '\/plan-dates\/' \+ step, \{ plan_date: date, tbd: false, base_rev: f\.rev \}, ui\('prep_detail', 'plan_set'\)\)/.test(PREP_SRC), '저장: 미정 없음·개정 번호');
  assert.ok(/case 'pd-save':/.test(PREP_SRC) && /case 'pd-final-save':/.test(PREP_SRC) && /case 'pd-retry':/.test(PREP_SRC));
  ['pd-date', 'pd-final-date'].forEach(function (id) { assert.ok(prep.BOARD_DRAFT_IDS.includes(id)); });
  assert.ok(/S\.pd = null;/.test(PREP_SRC.slice(PREP_SRC.indexOf('function resetSteps(bd) {'), PREP_SRC.indexOf('function boardHooks() {'))), '건을 떠나면 비운다');
  assert.ok(/d\.view\.prep4 = pt\.prep4Facts\(d\.view,/.test(PREP_SRC), 'paintCase가 사실을 적는다');
  assert.ok(PREP_SRC.indexOf("curStep.id === 'PREP_WRITE'") > 0 && PREP_SRC.indexOf("curStep.id === 'PREP_APPR'") > 0 && PREP_SRC.indexOf("curStep.id === 'SUBMIT_DOCS'") < 0);
  assert.ok(/tasks: 'tasks'/.test(PREP_SRC) && PREP_SRC.indexOf('작업함을 열 수 없습니다. 왼쪽 메뉴의 [작업함]에서 여세요.') > 0, 'goNav 작업함');
  assert.ok(/\.pa-due \{/.test(HTML) && /\.pa-asg-ro \{/.test(HTML), '새 CSS');
  assert.ok(/\.pa-tbl th, \.pa-tbl td \{[^}]*text-align:center;/.test(HTML), '표 머리·칸 가운데');
});
