'use strict';
// 제안발표(PT) 4단계 A안(사용자 12-11, design-reviewer 2026-12-11_0156_aa99a44c, 서버 PUT …/prep/presentation)
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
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
    assignees: [{ emp_no: '1', name: '1대리' }], tasks: [], open_request: null,
    viewer: { is_assignee: true, is_head: false, can_upload: true } }, over || {});
}
function model(v, extra) {
  return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: null, marks: MARKS, rowState: 'none', idx: idxOf('PT'), markBusy: {} }, extra || {});
}
const P = { date: '2026-12-20', start_time: '14:00', place: '3층 회의실', base_rev: 3, plan_base_rev: 5 };
const EDIT = function (over) { return view({ can_edit_presentation: true, presentation: Object.assign({}, P, over || {}) }); };

test('ptInfoOf: 개정 번호·편집 권한·시각(날짜가 없어도)을 함께 준다', function () {
  const p = pt.ptInfoOf(EDIT({ place: ' 3층 ' }));
  assert.deepStrictEqual([p.state, p.date, p.hm, p.place, p.rev, p.planRev, p.canEdit], ['ok', '2026-12-20', '14:00', '3층', 3, 5, true]);
  const q = pt.ptInfoOf(view({ presentation: { date: null, start_time: '09:30', place: null } }));
  assert.deepStrictEqual([q.start_time, q.hm, q.rev, q.canEdit], ['', '09:30', 0, false], '화면 표시용 start_time은 날짜가 있을 때만');
  assert.strictEqual(pt.ptInfoOf(view({ presentation: null, can_edit_presentation: true })).canEdit, false, '못 읽은 건은 고칠 수 없다');
});

test('완료 조건: 날짜·시각·장소가 모두 있어야 초록(시각도 필수, 사용자 12-11)', function () {
  const s = stepOf('PT'), v = function (p, f) { return view({ presentation: p, prep4: f }); };
  const txt = function (p) { return pt.p4Checks(s, v(p))[0].text; };
  assert.strictEqual(pt.p4Done(s, v({ date: '2026-12-20', start_time: '14:00', place: '시청' })), true);
  assert.strictEqual(pt.p4Done(s, v({ date: '2026-12-20', start_time: null, place: '시청' })), false);
  assert.strictEqual(txt({ date: '2026-12-20', start_time: null, place: '시청' }), '아직 적지 않은 칸: 시각');
  assert.strictEqual(txt({ date: null, start_time: '14:00', place: '시청' }), '아직 적지 않은 칸: 날짜');
  assert.strictEqual(txt({ date: '2026-12-20', start_time: null, place: null }), '아직 적지 않은 칸: 시각·장소');
  assert.strictEqual(txt({ date: '2026-12-20', start_time: '14:00', place: null }), '일시만 적음');
  assert.strictEqual(txt({ date: null, start_time: null, place: null }), '아직 적지 않음');
  assert.strictEqual(pt.p4Done(s, v(undefined, { ptMark: 'DONE' })), true, '옛 PT 칸 완료 표시는 그대로 인정');
});

test('p4PtHtml: 고칠 수 있는 사람(can_edit_presentation)에게는 입력 칸·[저장], 값은 이스케이프', function () {
  const h = pt.p4PtHtml(EDIT({ place: '3층 "회의실" <b>' }), {});
  assert.ok(h.indexOf('id="pt-date" type="date" value="2026-12-20"') > 0);
  assert.ok(h.indexOf('id="pt-time"') > 0 && h.indexOf('type="time"') < 0 && h.indexOf('<option value="14" selected>14</option>') > 0 && h.indexOf('<option value="00" selected>00</option>') > 0, '24시 시·분 select(12-14)');
  assert.ok(h.indexOf('id="pt-place" type="text" maxlength="100" value="3층 &quot;회의실&quot; &lt;b&gt;"') > 0 && h.indexOf('<b>') < 0);
  assert.ok(/<label class="pt-lbl" for="pt-date">발표 일자<\/label>/.test(h) && /for="pt-time-h">시작 시각</.test(h) && /for="pt-place">장소</.test(h));
  assert.ok(h.indexOf('data-act="pt-save"') > 0 && h.indexOf('id="pt-err" role="alert"') > 0 && h.indexOf('id="pt-cnt"') > 0);
  assert.ok(h.indexOf('주요 일정의 제안발표(PT)와 같은 값입니다.') > 0);
  assert.ok(h.indexOf('미정') < 0 && h.indexOf('type="checkbox"') < 0 && h.indexOf('교체') < 0, '미정·교체 없음');
  assert.ok(h.indexOf('<dl') < 0);
  // 저장 중: 칸은 읽기만, 단추는 aria-disabled, 오류 글은 alert 칸에
  const b = pt.p4PtHtml(EDIT(), { ptSave: { busy: true, err: '' } });
  assert.ok(/id="pt-date"[^>]*readonly/.test(b) && /id="pt-save" data-act="pt-save" aria-disabled="true" aria-busy="true">저장 중…</.test(b));
  assert.ok(pt.p4PtHtml(EDIT(), { ptSave: { busy: false, err: '시작 시각은 00:00~23:59 사이로 적으세요.' } }).indexOf('role="alert">시작 시각은 00:00~23:59 사이로 적으세요.<') > 0);
});

test('p4PtHtml: 고칠 수 없는 사람·못 읽은 건은 읽기용 줄만(입력 칸·저장 없음, 보기만 같은 글자 없음)', function () {
  const ro = pt.p4PtHtml(view({ presentation: P, can_edit_presentation: false }), {});
  assert.ok(ro.indexOf('<dt>발표 일시</dt><dd><span class="m">2026-12-20 14:00</span></dd>') > 0 && ro.indexOf('<input') < 0 && ro.indexOf('data-act="pt-save"') < 0 && ro.indexOf('보기만') < 0);
  assert.ok(pt.p4PtHtml(view({ presentation: null, can_edit_presentation: true }), {}).indexOf('<input') < 0, 'presentation을 못 읽으면 개정 번호를 몰라 칸을 안 그린다');
  assert.ok(pt.p4PtHtml(view({ presentation: P, can_edit_presentation: true, presentation_state: 'unknown' }), {}).indexOf('<input') < 0);
  assert.ok(pt.p4PtHtml(EDIT()).indexOf('발표용 제안서') < 0, 'm이 없으면(옛 호출) 발표 자료 구획도 없다');
});

test('p4PtHtml: 발표 자료 두 칸 — 목록이 있으면 그 표, 없으면 서버 개수, 개수도 없으면 안내', function () {
  const files = function (k) { return '<div class="pp-files" data-kind="' + k + '">F</div>'; };
  const h = pt.bodyHtml(model(EDIT(), { ptDocFiles: files('PT_DOC'), ptScriptFiles: files('PT_SCRIPT') }));
  const i1 = h.indexOf('<h4 class="ts-sec-h">발표용 제안서 (선택)</h4>' + files('PT_DOC')), i2 = h.indexOf('<h4 class="ts-sec-h">발표 스크립트 (선택)</h4>' + files('PT_SCRIPT'));
  assert.ok(i1 > 0 && i2 > i1 && i1 > h.indexOf('id="pt-save"'), '일시·장소 아래에 제안서, 그 아래 스크립트');
  const n = pt.bodyHtml(model(EDIT({}), {}));
  assert.ok(n.indexOf('담당자 화면에서는 파일 이름만 볼 수 있습니다.') > 0);
  const c = pt.bodyHtml(model(Object.assign(EDIT(), { pt_doc_count: 2, pt_script_count: 0 }), {}));
  assert.ok(c.indexOf('2건 올라와 있습니다.') > 0 && c.indexOf('0건 올라와 있습니다.') > 0);
  assert.ok(pt.bodyHtml(model(EDIT({}), { ptDocFiles: 'X' })).indexOf('X') > 0);
  // 사전준비 전 상태에는 파일 구획을 그리지 않는다
  assert.ok(pt.bodyHtml(model(Object.assign(EDIT(), { state_cd: 'CONFIRMED' }), {})).indexOf('발표용 제안서') < 0);
});

test('ptSaveBody: 날짜만 필수, 시각·장소는 항상 둘 다 보냄, 날짜가 같으면 plan_* 생략, tbd 없음', function () {
  const info = pt.ptInfoOf(EDIT());
  const same = pt.ptSaveBody(info, { date: '2026-12-20', time: '15:30', place: ' 4층 ' });
  assert.deepStrictEqual(same.body, { base_rev: 3, start_time: '15:30', place: '4층' });
  const chg = pt.ptSaveBody(info, { date: '2026-12-21', time: '14:00', place: '3층 회의실' });
  assert.deepStrictEqual(chg.body, { base_rev: 3, start_time: '14:00', place: '3층 회의실', plan_base_rev: 5, plan_date: '2026-12-21' });
  assert.deepStrictEqual(pt.ptSaveBody(info, { date: '2026-12-20', time: '', place: '' }).body, { base_rev: 3, start_time: '', place: '' }, '빈 칸도 둘 다 보낸다');
  assert.ok(!('tbd' in chg.body) && !('plan_date' in same.body) && !('plan_base_rev' in same.body));
  const first = pt.ptSaveBody(pt.ptInfoOf(view({ can_edit_presentation: true, presentation: { date: null, start_time: null, place: null, base_rev: 0, plan_base_rev: 0 } })), { date: '2026-12-22', time: '', place: '시청' });
  assert.deepStrictEqual(first.body, { base_rev: 0, start_time: '', place: '시청', plan_base_rev: 0, plan_date: '2026-12-22' }, '첫 저장은 날짜를 함께 보낸다');
  assert.deepStrictEqual([pt.ptSaveBody(info, { date: '', time: '', place: 'x' }).err, pt.ptSaveBody(info, { date: '', time: '', place: 'x' }).focus], ['발표 일자를 고르세요.', '#pt-date']);
  assert.strictEqual(pt.ptSaveBody(info, { date: '2026-12-20', time: '24:00', place: 'x' }).focus, '#pt-time-h');
  assert.strictEqual(pt.ptSaveBody(info, { date: '2026-12-20', time: '', place: new Array(102).join('가') }).focus, '#pt-place');
  assert.strictEqual(pt.ptSaveBody(info, { date: '2026-12-20', time: '', place: 'a\nb' }).focus, '#pt-place');
});

test('ptDirty: 칸 값이 저장값과 다를 때만 true(앞뒤 공백 무시)', function () {
  const info = pt.ptInfoOf(EDIT());
  assert.strictEqual(pt.ptDirty(info, { date: '2026-12-20', time: '14:00', place: ' 3층 회의실 ' }), false);
  assert.strictEqual(pt.ptDirty(info, { date: '2026-12-21', time: '14:00', place: '3층 회의실' }), true);
  assert.strictEqual(pt.ptDirty(info, { date: '2026-12-20', time: '', place: '3층 회의실' }), true);
});

test('ptErrText: 서버 오류 코드별 문구와 다시 읽기 판정', function () {
  const e = pt.ptErrText;
  assert.strictEqual(e(400, 'BAD_TIME'), '시작 시각은 00:00~23:59 사이로 적으세요.');
  assert.ok(e(400, 'BAD_PLACE').indexOf('100자') > 0 && e(400, 'DATE_REQUIRED').indexOf('발표 일자') >= 0);
  assert.ok(e(409, 'STALE_EVENT').indexOf('다시 저장') > 0 && e(409, 'STALE_PLAN') === e(409, 'STALE_EVENT'));
  assert.ok(e(409, 'CASE_CLOSED').indexOf('끝난 건') >= 0 && e(409, 'STAGE_NON_TARGET').indexOf('비대상') > 0 && e(409, 'STATE_CHANGED').indexOf('상태가 바뀌었') > 0);
  assert.ok(e(403, '').indexOf('영업') > 0 && e(0, '').indexOf('연결') >= 0 && e(503, '').indexOf('연결') >= 0);
  assert.ok(e(400, 'UI_ID_REQUIRED').indexOf('새로 고') > 0 && e(418, 'X').indexOf('(418)') > 0);
  [403, 404, 409].forEach(function (s) { assert.strictEqual(pt.ptErrReload(s), true, String(s)); });
  [400, 500, 0].forEach(function (s) { assert.strictEqual(pt.ptErrReload(s), false, String(s)); });
});

test('FILE_KINDS PT_DOC·PT_SCRIPT: 올리기·삭제만(확정본 지정·교체 없음), 형식 안내·accept', function () {
  ['PT_DOC', 'PT_SCRIPT'].forEach(function (k) {
    assert.strictEqual(prep.FILE_KINDS[k].pick, false, k);
    assert.strictEqual(prep.FILE_KINDS[k].accept, '.pptx,.pdf,.docx', k);
  });
  assert.strictEqual(prep.FILE_ACCEPT, '.hwpx,.pdf,.xlsx,.docx', '기존 종류는 그대로');
  assert.ok(prep.T.ptFileHint.indexOf('PPTX·PDF·DOCX') === 0 && prep.T.ptFileHint.indexOf('30MB') > 0);
  const rows = [
    { attach_id: 7, name: '발표.pptx', size_bytes: 10, valid: true, task_cd: 'PT_DOC', uploaded_at: '2026-12-16T10:42:00+09:00', uploaded_by: { emp_no: '1', name: '1대리' } },
    { attach_id: 8, name: '대본.docx', size_bytes: 10, valid: true, task_cd: 'PT_SCRIPT', uploaded_at: '2026-12-16T10:42:00+09:00', uploaded_by: { emp_no: '1', name: '1대리' } }];
  const h = prep.filesHtml({ rows: rows, viewer: { can_upload: true, is_assignee: true }, meEmp: '1', role: '영업팀', stateCd: 'IN_PROGRESS', task: 'PT_DOC', title: '', hint: prep.T.ptFileHint });
  assert.ok(h.indexOf('data-kind="PT_DOC"') > 0 && h.indexOf('발표.pptx') > 0 && h.indexOf('대본.docx') < 0);
  assert.ok(h.indexOf('data-act="upload" data-kind="PT_DOC"') > 0 && h.indexOf('data-act="void-open"') > 0);
  assert.ok(h.indexOf('data-act="setconfirm"') < 0 && h.indexOf('교체') < 0 && h.indexOf('PPTX·PDF·DOCX') > 0);
  assert.ok(prep.filesHtml({ rows: rows, viewer: { can_upload: false }, task: 'PT_DOC', title: '' }).indexOf('data-act="upload"') < 0, 'can_upload 아니면 올리기 단추 없음');
});

test('배선(정적): 저장 요청 모양·초안 칸·pt-save·accept·삭제 뒤 포커스·CSS', function () {
  assert.ok(/req\('PUT', base\(id\) \+ '\/presentation', r\.body, ui\('prep_detail', 'pt_save'\)\)/.test(PREP_SRC), '화면·버튼 이름');
  assert.ok(!/tbd/.test(PREP_SRC.slice(PREP_SRC.indexOf('function onPtSave()'), PREP_SRC.indexOf('function onReopen()'))), '미정(tbd)은 보내지 않는다');
  assert.ok(!/saved_by_name/.test(PREP_SRC) && !/saved_by_name/.test(fs.readFileSync(path.join(ROOT, 'js', 'preptask.js'), 'utf8')), '서버가 안 주는 saved_by_name은 쓰지 않는다');
  ['pt-date', 'pt-time-h', 'pt-time-m', 'pt-place'].forEach(function (id) { assert.ok(prep.BOARD_DRAFT_IDS.indexOf(id) >= 0, id); });
  assert.ok(/case 'pt-save':/.test(PREP_SRC) && /model\.ptSave = ptNow\(\)/.test(PREP_SRC) && /model\.ptDocFiles = filesOf\('PT_DOC'/.test(PREP_SRC) && /model\.ptScriptFiles = filesOf\('PT_SCRIPT'/.test(PREP_SRC));
  assert.ok(/S\.pt = null;/.test(PREP_SRC.slice(PREP_SRC.indexOf('function resetSteps(bd) {'), PREP_SRC.indexOf('function boardHooks() {'))), '건을 떠나면 비운다');
  assert.ok(/inp\.accept = prep\.FILE_ACCEPT;/.test(PREP_SRC) && /inp\.accept = prep\.FILE_KINDS\[S\.upKind\]\.accept \|\| prep\.FILE_ACCEPT;/.test(PREP_SRC), '종류별 accept');
  assert.ok(PREP_SRC.indexOf("/^PT_/.test(ak)") > 0, '발표 자료 삭제 뒤 포커스는 그 종류의 [파일 올리기]로');
  assert.ok(/\.ts-pt \.pt-grid \{/.test(HTML) && /\.ts-pt button\.is-unsaved \{/.test(HTML) && /\.ts-pt input\[type=time\]/.test(HTML), '새 CSS');
});

test('PT 입력 줄 라벨은 KPI 띠 .pt-k와 이름이 겹치지 않고 입력과 같은 높이', function () {
  const PT_SRC = fs.readFileSync(path.join(ROOT, 'js', 'preptask.js'), 'utf8');
  assert.ok(!/class="pt-k"/.test(PT_SRC));
  assert.ok(/\.ts-pt \.pt-lbl \{[^}]*align-items:center[^}]*min-height:32px/.test(HTML));
  assert.ok(!/\.ts-pt \.pt-k\b/.test(HTML));
});
