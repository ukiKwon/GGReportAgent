'use strict';
// 금리 승인(RATE_PRE) 본문 — 가격결정위원회와 같은 4구획(사용자 12-06, design-reviewer 2026-12-06_2307 3·4절, backend-dev 2026-12-06_2305 0절).
// 구획 1 승인일자('미정' 없음, 오늘 이하) · 2 금리 승인안 · 3 담당자 파일(RATE_DOC) · 4 승인 결과 확인(승인 문서 RATE_PRE만). 대상만 고르면 2~4가 열린다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const prep = require('../js/prep.js');
const G = pt.T.stg;
const PREP_SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'IN_PROGRESS', name: '진행' }, { mark_cd: 'NA', name: '비대상' }, { mark_cd: 'NONE', name: '시작 전' }];
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }
function row(o) { return Object.assign({ bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', ended: false, can_check: true, cells: {} }, o || {}); }
function view(stages, o) { return Object.assign({ bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', tasks: [], assignees: [], stages: stages,
  viewer: { is_assignee: true, is_head: false, can_upload: true } }, o || {}); }
function model(v, id, extra) { return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: row(), marks: MARKS, rowState: 'none', idx: idxOf(id), markBusy: {} }, extra || {}); }
// 금리 승인 단계 상태: meeting·result가 없고 approved_on·doc_count·self_reported가 있다(backend 0절)
function rst(o) { return Object.assign({ hold_cd: 'TARGET', hold_inferred: false, rev: 3, state: 'OPEN', sections: { date: false, sheet: false }, done: false, done_stale: false,
  approved_on: null, doc_count: 0, self_reported: false, sheet_kind: 'RATE', sheets: [], can_memo: true, can_edit: true, block_non_target: null, by_name: null, saved_at: null }, o || {}); }
const body = function (st, extra) { return pt.bodyHtml(model(view({ RATE_PRE: st }), 'RATE_PRE', extra)); };
const RS = pt.STEPS[idxOf('RATE_PRE')];
const SETS = [{ set_no: 1, rev: 1, set_name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.5' }, { kind: 'b', base_rate: '2.15', add_rate: null }], memos: [] }];

test('금리 승인: 위원회 경로에 탄다(stageKind·sheetKind·파일 종류·승인일 저장값), 이름·제목은 단계 이름 그대로', function () {
  assert.strictEqual(pt.stageKind(RS), 'COMMITTEE');
  assert.strictEqual(pt.isRatePre(RS), true);
  assert.strictEqual(pt.isRatePre(pt.STEPS[idxOf('FIN_COMMITTEE')]), false);
  assert.strictEqual(pt.sheetKind(RS, { sheet_kind: 'RATE' }), 'RATE');
  assert.strictEqual(pt.sheetKind(RS, {}), 'RATE', '서버 값이 없어도 단계로 금리');
  assert.deepStrictEqual(pt.COMMITTEE_FILES.RATE_PRE, { doc: 'RATE_DOC', res: 'RATE_PRE' });
  assert.deepStrictEqual(pt.COMMITTEE_FILES.FIN_COMMITTEE, { doc: 'FIN_DOC', res: 'FIN_RES' }, '위원회는 그대로');
  assert.strictEqual(pt.meetingName(RS), '금리 승인');
  assert.deepStrictEqual(pt.planDate(RS, { approved_on: '2026-12-04' }), { date: '2026-12-04', tbd: false, rev: 0 });
  assert.deepStrictEqual(pt.planDate(RS, rst()), { date: '', tbd: false, rev: 0 });
  assert.deepStrictEqual(pt.planDate(pt.STEPS[idxOf('FIN_COMMITTEE')], { meeting: { date: '2026-12-18', tbd: true, rev: 4 } }), { date: '2026-12-18', tbd: true, rev: 4 }, '위원회는 stage.meeting 그대로');
  assert.ok(/^\d{4}-\d{2}-\d{2}$/.test(pt.todayStr()));
  const o = pt.stageOpenSecs('COMMITTEE', { date: false, sheet: false }, {}, true);
  assert.deepStrictEqual(o, { date: true, sheet: true, add: true, result: true }, '대상만 고르면 2·3·4가 열린다(사용자 12-06: 승인일 선행 조건 뒤집음)');
  assert.deepStrictEqual(pt.stageOpenSecs('COMMITTEE', { date: false, sheet: false }, {}), { date: true, sheet: false, add: false, result: false }, '위원회는 그대로');
  assert.strictEqual(pt.condText(RS, view({})), pt.T.cond.stageRate);
  assert.strictEqual(pt.T.cond.stageRate, '꼭 끝낼 구획 2개(1 승인일자 · 2 금리 승인안)를 끝내고 [다음]을 누르면 완료로 표시됩니다. 3 담당자 파일·4 승인 결과 확인은 선택입니다.');
});

test('금리 승인 대상: 4구획 이름·번호, 승인일 입력(미정 없음·오늘 이하)·[달력]·[저장] 이름, 필수 미완 구획 하나만 펼침', function () {
  const h = body(rst());
  assert.ok(/<h3 class="ts-step-title"[^>]*>금리 승인<\/h3><div class="ts-markrow ts-hold">/.test(h), '제목 바로 밑이 상태 줄');
  assert.ok(/<span class="ts-acc-n">1<\/span><span>승인일자<\/span>/.test(h) && /<span class="ts-acc-n">2<\/span><span>금리 승인안<\/span>/.test(h));
  assert.ok(/<span class="ts-acc-n">3<\/span><span>담당자 파일 등록<span class="ts-opt">선택<\/span>/.test(h) && /<span class="ts-acc-n">4<\/span><span>승인 결과 확인<span class="ts-opt">선택<\/span>/.test(h));
  assert.ok(h.indexOf('개최') < 0 && h.indexOf('미정') < 0 && h.indexOf('ts-st-tbd') < 0 && h.indexOf('class="chk"') < 0, "'개최'·'미정'·미정 체크 없음");
  assert.ok(/<label for="ts-st-date">승인일<\/label><input type="date" id="ts-st-date" value="" max="\d{4}-\d{2}-\d{2}">/.test(h), '입력 이름 승인일, max=오늘');
  assert.ok(/<button type="button" id="ts-st-cal" data-act="stage-cal" aria-label="승인일자 달력 열기">/.test(h));
  assert.ok(/<button type="button" data-act="stage-date" aria-label="승인일자 저장" aria-describedby="ts-st-date-st">저장<\/button><span class="st" id="ts-st-date-st" aria-live="polite"><\/span>/.test(h));
  assert.strictEqual((h.match(/aria-expanded="true"/g) || []).length, 1, '한 번에 한 구획만 펼침');
  assert.ok(/id="ts-acc-h-date"[^>]*aria-expanded="true"/.test(h), '필수 미완 첫 구획(승인일자)이 펴져 있다');
  assert.ok(h.indexOf('id="ts-acc-h-sheet"') > 0 && h.indexOf('id="ts-acc-h-add"') > 0 && h.indexOf('id="ts-acc-h-result"') > 0, '승인일 없이도 2·3·4가 보인다');
  assert.ok(h.indexOf('class="ts-acc is-none"') < 0 && h.indexOf('ts-rest') < 0);
  assert.ok(h.indexOf('value="" max=') > 0 && h.indexOf('<span>아직 끝나지 않음</span>') > 0, '접힌 머리 요약: 아직 끝나지 않음');
  assert.ok(h.indexOf('data-act="sh-add"') > 0 && h.indexOf('아직 만든 금리 승인안이 없습니다.') > 0, '구획 2는 승인일 없이도 [항목 추가]');
});

test('금리 승인 완료 조건 체크 목록: 1 승인일자(날짜 승인·적지 않음), 2 금리 승인안(위원회와 같은 줄)', function () {
  const h = body(rst());
  assert.ok(h.indexOf('<div class="ts-chk ts-cond" role="group" aria-label="완료 조건, 꼭 끝낼 2개 중 0개 끝남">') > 0);
  assert.ok(h.indexOf('<li class="is-open">' + pt.CK_OPEN_SVG + '<span class="ts-chk-l">1 승인일자</span><span class="ts-chk-t">적지 않음<span class="sr-only"> (아직 안 끝남)</span></span></li>') > 0);
  assert.ok(h.indexOf('<span class="ts-chk-l">2 금리 승인안</span><span class="ts-chk-t">만든 승인안 없음<') > 0);
  const d = body(rst({ approved_on: '2026-12-04', sections: { date: true, sheet: true }, sheets: SETS }));
  assert.ok(d.indexOf('aria-label="완료 조건, 꼭 끝낼 2개 중 2개 끝남"') > 0);
  assert.ok(d.indexOf('<li class="is-done">' + pt.CK_SVG + '<span class="ts-chk-l">1 승인일자</span><span class="ts-chk-t">2026-12-04 승인<span class="sr-only"> (끝남)</span>') > 0);
  assert.ok(d.indexOf('승인안 1개, 기준·가산금리를 적은 줄 1개') > 0);
  assert.ok(/<span>2026-12-04 승인<\/span>/.test(d), '접힌 머리 요약');
  assert.ok(d.indexOf('<input type="date" id="ts-st-date" value="2026-12-04" max=') > 0, '저장된 승인일이 입력에 보인다');
  const none = pt.condChecks(RS, rst({ sections: { date: true, sheet: false } }));
  assert.strictEqual(none[0].text, '끝남', '서버가 끝남인데 날짜가 보이지 않으면 끝남만');
  assert.strictEqual(none[1].text, '만든 승인안 없음');
});

test('금리 승인 구획 3·4: 3 담당자 파일(RATE_DOC)은 위원회 그대로, 4는 입력 없이 승인 문서(RATE_PRE) 올리기만 — 1개 이상이면 ✓', function () {
  const cmDoc = '<div id="fx-doc">DOC</div>', cmRes = '<div id="fx-res">RES</div>';
  const h = body(rst(), { cmDoc: cmDoc, cmRes: cmRes, attach: [] });
  const r = h.slice(h.indexOf('id="ts-acc-b-result"'));
  assert.ok(r.indexOf('id="fx-res"') > 0 && r.indexOf('ts-cm-res') < 0 && r.indexOf('ts-cm-agenda') < 0 && r.indexOf('stage-result') < 0 && r.indexOf('의안번호') < 0, '결과 입력은 하나도 없고 문서 블록만');
  assert.ok(h.indexOf('<span>올린 승인 문서 없음</span>') > 0 && h.indexOf('<span>올린 파일 없음</span>') > 0);
  const att = [{ valid: true, task_cd: 'RATE_DOC' }, { valid: true, task_cd: 'RATE_DOC' }, { valid: false, task_cd: 'RATE_DOC' }, { valid: true, task_cd: 'RATE_PRE' }, { valid: true, task_cd: 'FIN_DOC' }];
  const f = body(rst(), { cmDoc: cmDoc, cmRes: cmRes, attach: att });
  assert.ok(f.indexOf('<span>파일 2개</span>') > 0, '구획 3은 RATE_DOC만 센다');
  assert.ok(f.indexOf('<span>승인 문서 1개</span>') > 0 && f.indexOf('<span>올린 승인 문서 없음</span>') < 0, '구획 4는 RATE_PRE 문서가 있으면 ✓ 요약');
  assert.ok(/<span class="ts-acc-sum"><svg class="pb-g done"/.test(f.slice(f.indexOf('id="ts-acc-h-result"'))), '구획 4 머리에 끝남 글리프');
  assert.ok(f.indexOf('개최 결과') < 0 && f.indexOf('가결') < 0 && f.indexOf('부결') < 0, '위원회 결과 문구 없음');
  // 파일 목록을 아직 못 받았으면 위원회처럼 안내만
  assert.ok(body(rst()).indexOf('담당자 지정이 끝나면') > 0);
});

test('금리 승인 읽기 전용: 승인일은 글자(입력·[달력]·[저장] 없음), 라벨 승인일', function () {
  const h = body(rst({ can_edit: false, approved_on: '2026-12-04', sections: { date: true, sheet: false } }));
  assert.ok(h.indexOf('<dt>승인일</dt><dd><span class="m">2026-12-04</span></dd>') > 0);
  assert.ok(h.indexOf('type="date"') < 0 && h.indexOf('stage-date') < 0 && h.indexOf('stage-cal') < 0);
  assert.ok(h.indexOf('ts-chk ts-cond') > 0, '보기만 하는 사람도 목록은 본다');
});

test('금리 승인 확인 필요·비대상·막힘 문구: 받는지/받지, 4구획 미리보기, RATE_DOC_EXISTS·확인 필요로 못 돌림', function () {
  const u = body(rst({ hold_cd: 'UNKNOWN' }));
  assert.ok(u.indexOf('<li>승인일자</li>') > 0 && u.indexOf('<li>금리 승인안</li>') > 0 && u.indexOf('<li>담당자 파일 등록 (선택)</li>') > 0 && u.indexOf('<li>승인 결과 확인 (선택)</li>') > 0);
  assert.ok(u.indexOf('여는지') < 0 && u.indexOf('ts-acc') < 0);
  assert.strictEqual(G.unknownGuide('금리 승인', true), '이 건에서 금리 승인을 받는지 고르세요. 대상을 고르면 아래에 구획 1이 열리고, 비대상을 고르면 이 단계는 닫힙니다.');
  assert.strictEqual(G.unknownGuide('가격결정위원회'), '이 건에서 가격결정위원회를 여는지 고르세요. 대상을 고르면 아래에 구획 1이 열리고, 비대상을 고르면 이 단계는 닫힙니다.', '위원회는 그대로');
  assert.strictEqual(G.closedLine('금리 승인', true), '이 건에서 금리 승인을 받지 않습니다.');
  assert.strictEqual(G.closedLine('가격결정위원회'), '이 건에서 가격결정위원회를 열지 않습니다.');
  const n = body(rst({ hold_cd: 'NON_TARGET', state: 'NA' }));
  assert.ok(n.indexOf('이 건에서 금리 승인을 받지 않습니다.') > 0 && n.indexOf('열지') < 0 && n.indexOf('ts-acc') < 0 && n.indexOf('ts-chk') < 0);
  const b = body(rst({ block_non_target: 'RATE_DOC_EXISTS' }));
  assert.ok(b.indexOf('담당자 파일이 있어 비대상으로 바꿀 수 없습니다. 3 담당자 파일 등록에서 파일을 모두 지운 뒤 바꾸세요.') > 0);
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled/.test(b));
  const s = body(rst({ block_non_target: 'SHEETS_EXIST' }));
  assert.ok(s.indexOf(G.block.SHEETS_EXIST) > 0);
  const k = body(rst({ sheets: SETS }));
  assert.ok(k.indexOf('승인안이나 완료 기록이 있어 확인 필요로 되돌릴 수 없습니다.') > 0 && k.indexOf('결과·승인안·자료 확인') < 0);
  assert.strictEqual(pt.holdLocks('COMMITTEE', rst({ done: true }), { state_cd: 'IN_PROGRESS' }, true).UNKNOWN, G.rt.noUnknown);
  assert.strictEqual(pt.holdLocks('COMMITTEE', rst({ done: true }), { state_cd: 'IN_PROGRESS' }).UNKNOWN, G.noUnknown, '위원회는 그대로');
  assert.strictEqual(G.live.hold('금리 승인', 'TARGET', true), '금리 승인 상태를 대상(으)로 저장했습니다. 구획 1 승인일자가 열렸습니다.');
  assert.strictEqual(G.live.hold('가격결정위원회', 'TARGET'), '가격결정위원회 상태를 대상(으)로 저장했습니다. 구획 1 개최일자가 열렸습니다.');
  assert.strictEqual(G.live.hold('금리 승인', 'NON_TARGET', true), '금리 승인 상태를 비대상(으)로 저장했습니다.');
});

test('금리 승인 오류 문구: 승인일 BAD_DATE·PLAN_REQUIRED·HAS_RECORDS·SECTIONS_OPEN, 위원회는 그대로', function () {
  const CTX = { kind: 'COMMITTEE', sk: 'RATE', rate: true }, CM = { kind: 'COMMITTEE', sk: 'RATE' };
  const t = pt.stageErrText;
  assert.strictEqual(t('date', 400, 'BAD_DATE', {}, CTX), '승인일을 다시 확인하세요. 오늘이나 그 전 1년 안의 날짜만 적을 수 있습니다(예: 2026-12-04).');
  assert.strictEqual(t('date', 400, 'BAD_DATE', {}, CM), G.err.badDate, '위원회는 그대로');
  assert.strictEqual(t('sheet', 409, 'PLAN_REQUIRED', {}, CTX), '항목을 만들지 못했습니다. 승인일자가 저장돼 있지 않습니다. 1 승인일자에서 날짜를 저장하세요.');
  assert.strictEqual(t('sheet', 409, 'PLAN_REQUIRED', {}, CM), G.err.planRequired);
  assert.strictEqual(t('hold', 409, 'HAS_RECORDS', {}, CTX), '승인안이나 완료 기록이 있어 확인 필요로 되돌릴 수 없습니다.');
  assert.strictEqual(t('hold', 409, 'HAS_RECORDS', {}, CM), G.noUnknown);
  assert.strictEqual(t('hold', 409, 'RATE_DOC_EXISTS', {}, CTX), G.block.RATE_DOC_EXISTS);
  assert.strictEqual(t('hold', 409, 'SHEETS_EXIST', {}, CTX), G.block.SHEETS_EXIST);
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['date', 'sheet'] }, CTX), '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 1 승인일자, 2 금리 승인안.');
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['date', 'sheet'] }, CM), '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 1 개최일자, 2 금리 승인안.');
  assert.strictEqual(t('date', 409, 'STALE_STAGE', {}, CTX), G.err.stale);
  assert.strictEqual(t('date', 409, 'HOLD_UNKNOWN', {}, CTX), G.err.holdUnknown);
  assert.strictEqual(t('date', 409, 'STAGE_NON_TARGET', {}, CTX), G.err.nonTarget);
  assert.ok(t('date', 400, 'BAD_DATE', {}, CTX).indexOf('2026-12-18') < 0, '지난 예시 날짜(미래)를 쓰지 않는다');
});

test('금리 승인 [다음] 창: 제목 \'금리 승인 확인\', 끝나지 않은 곳 1 승인일자(승인일을 적지 않았습니다)·2 금리 승인안, 저장 안 한 변경, 모두 끝나면 C2', function () {
  const i = idxOf('RATE_PRE');
  const ask = function (st, o) { return pt.nextAskHtml(i, Object.assign({ view: view({ RATE_PRE: st }), row: row() }, o || {})); };
  const a = ask(rst());
  assert.ok(a.indexOf('<h3 id="ts-ask-t">금리 승인 확인</h3>') > 0);
  assert.ok(a.indexOf('<li class="is-open">' + pt.CK_OPEN_SVG + '<span class="ts-chk-l">1 승인일자</span><span class="ts-chk-t">승인일을 적지 않았습니다.</span></li>') > 0);
  assert.ok(a.indexOf('<span class="ts-chk-l">2 금리 승인안</span><span class="ts-chk-t">만든 승인안이 없습니다. [항목 추가]로 상품마다 하나씩 만드세요.</span>') > 0);
  assert.ok(a.indexOf('미정') < 0 && a.indexOf('개최') < 0);
  assert.ok(/<button type="button" id="pp-nx-no" data-first="1">닫기<\/button><button type="button" id="pp-nx-ok">완료 없이 넘어가기<\/button>/.test(a));
  const done = rst({ approved_on: '2026-12-04', sections: { date: true, sheet: true }, sheets: SETS });
  assert.ok(ask(done).indexOf('id="pp-st-done" class="ts-go">완료하고 넘어가기<') > 0, '모두 끝나고 변경 없으면 C2');
  const dd = ask(done, { dateDirty: true });
  assert.ok(dd.indexOf('<span class="ts-chk-l">1 승인일자</span><span class="ts-chk-t">변경사항이 있습니다. 저장하지 않고 넘어가면 사라집니다.</span>') > 0 && dd.indexOf('pp-st-done') < 0);
  const m = pt.cmAskLines(RS, rst({ sections: { date: true, sheet: false } }), {});
  assert.deepStrictEqual(m.map(function (x) { return x.label; }), ['2 금리 승인안']);
  assert.ok(pt.nextAskHtml(idxOf('FIN_COMMITTEE'), { view: view({ FIN_COMMITTEE: Object.assign(rst(), { sections: { date: false, sheet: false }, meeting: { date: null, tbd: false, rev: 0 } }) }), row: row() }).indexOf('개최 예정일을 적지 않았습니다.') > 0, '위원회는 그대로');
});

test('금리 승인 단계 상태: 대상이면 완료 n/2, 완료·비대상은 서버 stages 그대로', function () {
  const v = function (st) { return view({ RATE_PRE: st }); };
  const a = pt.stepState(RS, v(rst({ sections: { date: true, sheet: false } })), row(), MARKS);
  assert.strictEqual(a.glyph, 'prog');
  assert.strictEqual(a.cnt, '완료 1/2');
  assert.strictEqual(pt.stepState(RS, v(rst({ state: 'DONE', done: true, sections: { date: true, sheet: true } })), row(), MARKS).glyph, 'done');
  assert.strictEqual(pt.stepState(RS, v(rst({ hold_cd: 'NON_TARGET', state: 'NA' })), row(), MARKS).glyph, 'na');
});

test('금리 승인 배선(정적): 파일 종류 RATE_DOC·RATE_PRE, 승인일 저장은 …/approved-on + rate_date_save, 위원회는 /plan-dates 그대로, 오류 문맥에 rate', function () {
  ['RATE_DOC', 'RATE_PRE'].forEach(function (k) { assert.ok(prep.FILE_KINDS[k] && prep.FILE_KINDS[k].pick === false, k); });
  const rows = [{ attach_id: 1, task_cd: 'RATE_DOC', name: 'a.pdf', size_bytes: 5, valid: true, pii_state: 'CHECKED', uploaded_by: { emp_no: '1', name: '김영업' } },
    { attach_id: 2, task_cd: 'RATE_PRE', name: 'b.pdf', size_bytes: 5, valid: true, pii_state: 'CHECKED' }];
  const h = prep.filesHtml({ rows: rows, viewer: { is_assignee: true, can_upload: true }, meEmp: '1', task: 'RATE_DOC' });
  assert.ok(h.indexOf('a.pdf') > 0 && h.indexOf('b.pdf') < 0 && /data-act="upload" data-kind="RATE_DOC"/.test(h) && h.indexOf('data-act="setconfirm"') < 0);
  const r = prep.filesHtml({ rows: rows, viewer: { is_assignee: true, can_upload: true }, meEmp: '1', task: 'RATE_PRE' });
  assert.ok(r.indexOf('b.pdf') > 0 && r.indexOf('a.pdf') < 0 && /data-kind="RATE_PRE"/.test(r));
  const fn = PREP_SRC.slice(PREP_SRC.indexOf('function onRateDate(n) {'), PREP_SRC.indexOf('function onStageDate() {'));
  assert.ok(fn.length > 200 && /'\/approved-on'/.test(fn) && /\{ approved_on: date, base_rev: Number\(n\.st\.rev\) \|\| 0 \}/.test(fn) && /ui\('prep_detail', 'rate_date_save'\)/.test(fn) && /method|'PUT'/.test(fn), 'PUT …/approved-on, 본문 { approved_on, base_rev: stage.rev }');
  assert.ok(/if \(!date && !saved\)/.test(fn) && /Gs\.rt\.date\.needInput/.test(fn), '저장값이 없을 때만 빈 입력을 막고, 있으면 지움(빈 값)으로 보낸다');
  assert.ok(/Gs\.rt\.live\.cleared/.test(fn) && fn.indexOf('열렸습니다') < 0 && !/confirm\(/.test(fn));
  assert.ok(/if \(n\.pt\.isRatePre\(n\.s\)\) \{ onRateDate\(n\); return; \}/.test(PREP_SRC), 'stage-date가 금리 승인이면 onRateDate로');
  assert.ok(/'\/plan-dates\/' \+ encodeURIComponent\(n\.s\.cd\)/.test(PREP_SRC) && /ui\('prep_detail', 'plan_set'\)/.test(PREP_SRC), '위원회 개최일 저장은 그대로');
  assert.ok((PREP_SRC.match(/rate: n[0]?\.pt\.isRatePre\(n[0]?\.s\)/g) || []).length === 2, '오류 문맥 두 곳에 rate');
  assert.ok(/live\.hold\(n\.meet, to, n\.pt\.isRatePre\(n\.s\)\)/.test(PREP_SRC));
  assert.ok(/pt\.dateDraftDirty\(pt\.planDate\(sn2\.s, sn2\.st\), S\.boardDraft\.vals\)/.test(PREP_SRC) && /rate \? false : t\.checked/.test(PREP_SRC), '접힌 머리 변경 판정·[저장] 강조도 승인일 저장값으로');
});

test('금리 승인 화면 규칙: 새 색 없음(index.html에 승인 전용 hex·채운 주버튼 없음), 소스에 confirm( 표기 없음', function () {
  const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'preptask.js'), 'utf8');
  const blk = SRC.slice(SRC.indexOf('G.rt = {'), SRC.indexOf('T.stg = G;'));
  assert.ok(blk.length > 300 && !/#[0-9a-fA-F]{3,8}\b/.test(blk) && !/confirm\(/.test(blk));
  assert.ok(!/confirm\(/.test(PREP_SRC.slice(PREP_SRC.indexOf('function onRateDate(n) {'), PREP_SRC.indexOf('function onStageDate() {'))));
});
