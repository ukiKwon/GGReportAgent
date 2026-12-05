'use strict';
const test = require('node:test');
const assert = require('node:assert');
const pt = require('../js/preptask.js');
const G = pt.T.stg;
const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'IN_PROGRESS', name: '진행' }, { mark_cd: 'NA', name: '비대상' }, { mark_cd: 'NONE', name: '시작 전' }];
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }
function row(o) { return Object.assign({ bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', ended: false, can_check: true, cells: {} }, o || {}); }
function view(stages, o) { return Object.assign({ bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', tasks: [], assignees: [], stages: stages,
  viewer: { is_assignee: true, is_head: false, can_upload: true } }, o || {}); }
function model(v, id, extra) { return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: row(), marks: MARKS, rowState: 'none', idx: idxOf(id), markBusy: {} }, extra || {}); }
function bst(o) { return Object.assign({ hold_cd: 'TARGET', hold_inferred: false, rev: 2, state: 'OPEN', sections: { date: false, mat_check: false, result: false, cells: false }, done: false, done_stale: false,
  meeting: { date: null, tbd: false, rev: 0 }, mat_check_stale: false, mat_check: { material_id: null, snap_no: null }, can_edit: true, block_non_target: null, by_name: null, saved_at: null }, o || {}); }
function cst(o) { return Object.assign({ hold_cd: 'TARGET', hold_inferred: false, rev: 2, state: 'OPEN', sections: { date: false, sheet: false }, done: false, done_stale: false,
  meeting: { date: null, tbd: false, rev: 0 }, result: { result_cd: null, agenda_no: null }, can_edit: true, block_non_target: null, by_name: null, saved_at: null }, o || {}); }
const BOARD_OK = { state: 'ok', id: 12, statusName: '작성 중', snapNo: 4, confirmed: false, html: 'x', resultCd: '', meeting: '', canResult: true, canMeeting: true };
const body = function (st, extra) { return pt.bodyHtml(model(view({ BOARD: st }), 'BOARD_DOC', extra)); };
const cbody = function (st, id, extra) { return pt.bodyHtml(model(view(Object.fromEntries([[id || 'FIN_COMMITTEE', st]])), id || 'FIN_COMMITTEE', extra)); };

test('확인 필요: 3값 선택(확인 필요 고름)·안내·6구획 미리보기·완료 조건, 구획은 없다', function () {
  const h = body(bst({ hold_cd: 'UNKNOWN' }));
  assert.ok(/id="ts-hold-UNKNOWN"[^>]*checked/.test(h) && (h.match(/name="ts-hold"/g) || []).length === 3);
  assert.ok(h.indexOf('이 건에서 이사회를 여는지 고르세요. 대상을 고르면 아래에 구획 1이 열리고, 비대상을 고르면 이 단계는 닫힙니다.') > 0);
  assert.ok(h.indexOf('<ol class="ts-preview">') > 0 && h.indexOf('이사회 추가 자료 등록 (선택)') > 0 && h.indexOf('ts-acc') < 0);
  assert.ok(h.indexOf('<b>완료 조건</b>') > h.indexOf('ts-preview'), '완료 조건 줄은 미리보기 뒤');
  const c = cbody(cst({ hold_cd: 'UNKNOWN' }));
  assert.ok(c.indexOf('이 위원회에는 없음') < 0 && c.indexOf('<li>금리 승인안</li>') > 0 && c.indexOf('<li>담당자 파일 등록 (선택)</li>') > 0 && c.indexOf('<li>개최 결과 확인 (선택)</li>') > 0, '위원회 4구획 미리보기(사용자 12-05)');
  assert.ok(/<h3 class="ts-step-title"[^>]*>가격결정위원회\(재무\)<\/h3><div class="ts-markrow ts-hold">/.test(c), '제목 바로 밑이 상태 줄');
});

test('위원회 대상: 구획 1만 열림 + 회색 구획 없음 + 남은 구획 안내, 날짜 저장·[달력] 단추 이름', function () {
  const h = cbody(cst());
  assert.strictEqual((h.match(/class="ts-acc is-none"/g) || []).length, 0, '회색 없음 구획은 두지 않는다(사용자 12-05)');
  assert.ok(h.indexOf('id="ts-acc-h-date"') > 0 && h.indexOf('id="ts-acc-h-sheet"') < 0 && h.indexOf('id="ts-acc-h-add"') < 0 && h.indexOf('id="ts-acc-h-result"') < 0);
  assert.ok(h.indexOf('남은 구획 3개는 앞 구획을 끝내면 차례로 나타납니다.') > 0);
  assert.ok(/<input type="date" id="ts-st-date" value="">/.test(h) && /<button type="button" data-act="stage-date" aria-label="가격결정위원회 개최일자 저장">저장<\/button>/.test(h));
  assert.ok(/<button type="button" id="ts-st-cal" data-act="stage-cal" aria-label="가격결정위원회 개최일자 달력 열기">/.test(h), '[달력] 단추');
  assert.ok(h.indexOf('날짜를 적거나 &#39;미정&#39;에 체크하고 [저장]을 누르면 2 금리 승인안이 열립니다.') > 0);
  assert.ok(h.indexOf('aria-expanded="true"') > 0, '필수 미완 구획은 펴져 있다');
  assert.ok(h.indexOf('결과(가결·부결)나 승인안이 있으면 비대상으로 바꿀 수 없습니다.') > 0, '위원회 상시 안내');
});

test('위원회 날짜 끝남 → 2·3·4 열림, 4 개최 결과 확인(선택·날짜 없음), 결과 있으면 [결과 지우기], 결과가 있어도 개최일은 구획 1에서 고친다', function () {
  const st = cst({ sections: { date: true, sheet: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } });
  const h = cbody(st);
  assert.ok(h.indexOf('id="ts-acc-h-sheet"') > 0 && h.indexOf('id="ts-acc-h-add"') > 0 && h.indexOf('id="ts-acc-h-result"') > 0 && h.indexOf('남은 구획') < 0);
  assert.ok(/<span class="ts-acc-n">2<\/span><span>금리 승인안<\/span>/.test(h) && /<span class="ts-acc-n">3<\/span><span>담당자 파일 등록<span class="ts-opt">선택<\/span>/.test(h) && /<span class="ts-acc-n">4<\/span><span>개최 결과 확인<span class="ts-opt">선택<\/span>/.test(h));
  assert.ok(/name="ts-cm-res" value="PASSED" data-act="stage-res-pick">가결/.test(h) && /name="ts-cm-res" value="REJECTED" data-act="stage-res-pick">부결/.test(h));
  const rg = h.slice(h.indexOf('id="ts-cm-res-l"'), h.indexOf('<label for="ts-cm-agenda">'));   // 결과 라디오 묶음만(위 3값 선택의 checked와 섞이지 않게)
  assert.ok(rg.indexOf('type="radio"') > 0 && rg.indexOf(' checked') < 0, '결과 등록 전에는 가결·부결 어느 쪽도 고르지 않은 상태');
  assert.ok(h.indexOf('ts-cm-date') < 0 && h.indexOf('실제 개최일') < 0, '결과 등록에 날짜 입력 없음(사용자 12-05)');
  assert.ok(/id="ts-cm-agenda" maxlength="30" placeholder="제2026-12호"/.test(h));
  assert.ok(/data-act="stage-result" aria-label="가격결정위원회 결과 등록">결과 등록<\/button>/.test(h) && h.indexOf('stage-result-clear') < 0);
  assert.ok(h.indexOf('결과 등록은 선택입니다.') > 0 && h.indexOf('위원회에 낸 자료를 올려 둡니다.') > 0);
  const done = cbody(cst({ sections: { date: true, sheet: true }, meeting: { date: '2026-12-18', tbd: false, rev: 2 }, result: { result_cd: 'PASSED', agenda_no: '제2026-31호"' } }));
  assert.ok(/value="PASSED"[^>]*checked/.test(done));
  assert.ok(/data-act="stage-result-clear" aria-label="가격결정위원회 결과 지우기">결과 지우기</.test(done));
  assert.ok(done.indexOf('value="제2026-31호&quot;"') > 0, '의안번호는 이스케이프');
  assert.ok(done.indexOf('가결, 제2026-31호&quot;') > 0 && done.indexOf('2026-12-18 개최') > 0, '접힌 요약: 결과 구획은 결과·의안번호, 개최일 구획은 개최');
  assert.ok(/<input type="date" id="ts-st-date" value="2026-12-18">/.test(done) && done.indexOf('결과를 등록한 뒤에는 개최일을') < 0, '결과가 있어도 개최일은 구획 1에서 고친다');
  const picked = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: { open: {}, busy: {}, err: {}, res: { FIN_COMMITTEE: 'REJECTED' } } }));
  assert.ok(/value="REJECTED"[^>]*checked/.test(picked), '고르는 중인 값 유지');
});

test('이사회: 구획 열림 순서(1→2, 2→3·4·5, 5→6)와 구획 2 [확인]', function () {
  const d0 = body(bst());
  assert.ok(d0.indexOf('id="ts-acc-h-date"') > 0 && d0.indexOf('id="ts-acc-h-doc"') < 0 && d0.indexOf('남은 구획 5개') > 0);
  assert.ok(d0.indexOf('이사회 자료가 아직 없어도 적을 수 있습니다.') > 0 && d0.indexOf('2 이사회 자료 준비이 열립니다') < 0 && d0.indexOf('2 이사회 자료 준비가 열립니다.') > 0);
  assert.ok(d0.indexOf('ts-st-cal') < 0, '이사회에는 [달력] 단추를 두지 않는다(위원회만, 사용자 12-05)');
  const d1 = body(bst({ sections: { date: true, mat_check: false, result: false, cells: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } }), { board: BOARD_OK });
  assert.ok(d1.indexOf('id="ts-acc-h-doc"') > 0 && d1.indexOf('id="ts-acc-h-add"') < 0 && d1.indexOf('남은 구획 4개') > 0);
  assert.ok(/id="ts-mat-ok" data-act="stage-mat" aria-label="이사회 자료 숫자 확인\(버전 4\)">확인</.test(d1));
  assert.ok(d1.indexOf('수익성 분석표에서 옮겨 온 숫자를 원본과 맞춰 봤으면 [확인]을 누르세요.') > 0 && d1.indexOf('해당 없음') < 0);
  const d2 = body(bst({ sections: { date: true, mat_check: true, result: false, cells: false }, mat_check: { material_id: 12, snap_no: 4 } }), { board: BOARD_OK });
  assert.ok(d2.indexOf('stage-mat') < 0 && d2.indexOf('숫자 확인함(버전 4), 팀장 확정 전') > 0);
  ['add', 'script', 'result'].forEach(function (k) { assert.ok(d2.indexOf('id="ts-acc-h-' + k + '"') > 0, k); });
  assert.ok(d2.indexOf('id="ts-acc-h-marks"') < 0 && d2.indexOf('남은 구획 1개') > 0);
  assert.ok(d2.indexOf('이사회가 확정된') < 0 && d2.indexOf(pt.T.schedNeedDoc) > 0, '자료 확정 전에는 결과 입력 대신 안내');
  const d3 = body(bst({ sections: { date: true, mat_check: true, result: true, cells: false } }), { board: Object.assign({}, BOARD_OK, { confirmed: true, resultCd: 'PASSED', meeting: '2026-12-18', agendaNo: '제2026-31호' }) });
  assert.ok(d3.indexOf('id="ts-acc-h-marks"') > 0 && d3.indexOf('<li data-col="BOARD_SECRETARIAT"') > 0);
  assert.ok(d3.indexOf('가결, 2026-12-18 개최, 제2026-31호') > 0 && d3.indexOf('id="ts-res-date"') > 0 && d3.indexOf('id="ts-sched-date"') < 0);
});

test('이사회: 자료가 확인 뒤 바뀌면 구획 2가 다시 펴지고 요약이 알린다, 이사회 자료 없음은 안내 + [이사회 자료 작성 열기]', function () {
  const st = bst({ sections: { date: true, mat_check: false, result: false, cells: false }, mat_check_stale: true, mat_check: { material_id: 12, snap_no: 3 } });
  const h = body(st, { board: BOARD_OK });
  assert.ok(h.indexOf('확인 뒤 이사회 자료가 바뀜(버전 4) — 다시 확인하세요') > 0 && /id="ts-acc-h-doc"[^>]*aria-expanded="true"/.test(h) && h.indexOf('stage-mat') > 0);
  const none = body(bst({ sections: { date: true, mat_check: false, result: false, cells: false } }), { board: { state: 'none' } });
  assert.ok(none.indexOf('data-act="to-board-doc">이사회 자료 작성 열기<') > 0 && none.indexOf('stage-mat') < 0);
});

test('비대상: 한 낱말 비대상, 이사회 둘째 문장, 누가·언제, 구획 없음 / 확인 필요 막힘·비대상 막힘 이유', function () {
  const na = body(bst({ hold_cd: 'NON_TARGET', state: 'NA', by_name: '김영업', saved_at: '2026-12-04T09:12:00+09:00' }));
  assert.ok(na.indexOf('<b>비대상</b> 이 건에서 이사회를 열지 않습니다. 제안 준비 현황 표의 부서별 칸 3개도 비대상으로 보입니다.') > 0 && /<svg class="pb-g na"/.test(na));
  assert.ok(na.indexOf('비대상으로 바꾼 사람: 김영업 · 12-04') > 0 && na.indexOf('나중에 대상으로 바꾸면 전에 적은 구획 기록이 그대로 돌아옵니다.') > 0 && na.indexOf('ts-acc') < 0);
  const cna = cbody(cst({ hold_cd: 'NON_TARGET', state: 'NA' }), 'BIZ_COMMITTEE');
  assert.ok(cna.indexOf('<b>비대상</b> 이 건에서 출연금심의위원회를 열지 않습니다.</span>') > 0 && cna.indexOf('부서별 칸') < 0);
  assert.ok(na.indexOf('대상 아님') < 0);
  const blk = body(bst({ block_non_target: 'BOARD_DOC_DRAFT' }));
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled/.test(blk) && blk.indexOf('aria-describedby="ts-hold-why"') > 0 && blk.indexOf('<div id="ts-hold-why">') > 0 && blk.indexOf('작성 중인 이사회 자료가 있어 비대상으로 바꿀 수 없습니다.') > 0);
  const rec = cbody(cst({ sections: { date: true, result: true }, result: { result_cd: 'PASSED', agenda_no: null }, block_non_target: 'COMMITTEE_RESULT_SET' }));
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled/.test(rec) && /id="ts-hold-UNKNOWN"[^>]*disabled/.test(rec) && rec.indexOf('결과·승인안·자료 확인·완료 기록이 있어 확인 필요로 되돌릴 수 없습니다.') > 0);
  const lock = pt.bodyHtml(model(view({ BOARD: bst() }, { state_cd: 'APPROVAL_PENDING' }), 'BOARD_DOC'));
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled/.test(lock) && lock.indexOf('결재 중이거나 제안서 작성으로 넘어간 건이라') > 0);
});

test('완료·완료 뒤 다시 열림·예전 체크', function () {
  const done = cbody(cst({ state: 'DONE', done: true, sections: { date: true, sheet: true }, by_name: '김영업', saved_at: '2026-12-04T10:00:00+09:00' }));
  assert.ok(done.indexOf('<b>완료로 표시됨</b> 꼭 끝낼 구획 2개를 모두 끝내고 [다음]을 눌렀습니다.') > 0 && /<svg class="pb-g done"/.test(done) && done.indexOf('마지막 저장: 12-04 김영업') > 0);
  assert.ok(done.indexOf('class="ts-acc is-open"') < 0, '끝난 구획은 모두 접힌다');
  const legacy = cbody(cst({ state: 'DONE', done: true, sections: { date: false, sheet: false } }));
  assert.ok(legacy.indexOf('예전 체크로 완료 처리된 건입니다. 구획 기록은 비어 있을 수 있습니다.') > 0);
  const stale = body(bst({ done: true, done_stale: true, sections: { date: true, mat_check: true, result: false, cells: true } }), { board: BOARD_OK });
  assert.ok(stale.indexOf('class="ts-gaps"') > 0 && stale.indexOf('완료 표시 뒤 다시 열린 구획이 있습니다') > 0 && stale.indexOf('<li>5 이사회 결과 등록·문서 보관</li>') > 0 && stale.indexOf('구획을 끝내고 [다음]을 다시 누르면 완료로 돌아옵니다.') > 0);
});

test('읽기 전용·상태 없음·불러오는 중·저장 중·오류', function () {
  const ro = body(bst({ can_edit: false }));
  assert.ok(ro.indexOf('<dl class="ts-facts"><div><dt>상태</dt><dd>대상</dd></div></dl>') > 0 && ro.indexOf('type="radio"') < 0 && ro.indexOf('data-act="stage-date"') < 0 && ro.indexOf('stage-mat') < 0);
  const ended = pt.bodyHtml(model(view({ BOARD: bst({ can_edit: false }) }, { state_cd: 'CANCELLED' }), 'BOARD_DOC'));
  assert.ok(ended.indexOf(pt.T.ended) > 0 && ended.indexOf('ts-okline') < 0);
  const nogate = pt.bodyHtml(model(view({ BOARD: bst() }), 'BOARD_DOC', { row: row({ can_check: false }) }));
  assert.ok(nogate.indexOf('type="radio"') < 0 && nogate.indexOf(require('../js/prepboard.js').T.infoNotMine) > 0);
  assert.ok(pt.bodyHtml(model(view({}), 'BOARD_DOC')).indexOf(G.noStage) > 0);
  const ld = pt.bodyHtml(model(view({ BOARD: bst() }), 'BOARD_DOC', { rowState: 'loading', row: null }));
  assert.ok(ld.indexOf(pt.T.rowLoading) > 0 && ld.indexOf('type="radio"') < 0);
  const busy = pt.bodyHtml(model(view({ FIN_COMMITTEE: cst() }), 'FIN_COMMITTEE', { stUi: { open: {}, busy: { FIN_COMMITTEE: 'date' }, err: {}, res: {} } }));
  assert.ok(/data-act="stage-date"[^>]*aria-disabled="true"/.test(busy) && busy.indexOf('저장 중…') > 0 && busy.indexOf('aria-busy') < 0);
  const hb = pt.bodyHtml(model(view({ FIN_COMMITTEE: cst() }), 'FIN_COMMITTEE', { stUi: { open: {}, busy: { FIN_COMMITTEE: 'hold' }, err: {}, res: {} } }));
  assert.ok(hb.indexOf('role="radiogroup"') > 0 && hb.indexOf('aria-busy="true"') > 0 && hb.indexOf('저장 중…') > 0);
  const er = pt.bodyHtml(model(view({ FIN_COMMITTEE: cst() }), 'FIN_COMMITTEE', { stUi: { open: {}, busy: {}, err: { FIN_COMMITTEE: { op: 'date', text: '날짜를 적거나 \'미정\'에 체크하세요.' } }, res: {} } }));
  assert.ok(er.indexOf('<p class="ap-err" id="ts-st-err" role="alert">') > 0 && er.indexOf('aria-describedby="ts-st-err"') > 0);
  const tbd = cbody(cst({ meeting: { date: null, tbd: true, rev: 3 }, sections: { date: true, result: false } }));
  assert.ok(/id="ts-st-date" value="" disabled/.test(tbd) && /id="ts-st-tbd" data-act="stage-tbd" checked>미정/.test(tbd) && tbd.indexOf('미정</span>') > 0);
});

test('완료 저장 오류(op done)는 상태 줄 아래·구획 위에 role=alert로, 읽기 전용에도 보인다', function () {
  const ui = function (k) { const e = {}; e[k] = { op: 'done', text: 'X' }; return { open: {}, busy: {}, err: e, res: {} }; };
  const b = body(bst(), { stUi: ui('BOARD') });
  assert.ok(/<p class="ap-err" role="alert">X<\/p>/.test(b) && b.indexOf('role="alert">X') < b.indexOf('class="ts-secs"'), '이사회: 구획 목록 위');
  assert.ok(b.indexOf('role="alert">X') > b.indexOf('id="ts-hold-l"'), '3값 선택 아래');
  const c = cbody(cst(), 'FIN_COMMITTEE', { stUi: ui('FIN_COMMITTEE') });
  assert.ok(c.indexOf('role="alert">X') > 0 && c.indexOf('role="alert">X') < c.indexOf('class="ts-secs"'));
  const ro = body(bst({ can_edit: false }), { stUi: ui('BOARD') });
  assert.ok(ro.indexOf('role="alert">X') > 0, '읽기 전용에도');
  const other = body(bst(), { stUi: { open: {}, busy: {}, err: { BOARD: { op: 'hold', text: 'Y' } }, res: {} } });
  assert.ok(other.indexOf('role="alert">Y') > 0 && body(bst(), { stUi: ui('BOARD') }).indexOf('role="alert">Y') < 0);
});

test('위원회 결과 라디오: 키가 없으면 서버 값(PASSED)이, 고르는 중인 값이 있으면 그 값이 이긴다', function () {
  const st = cst({ sections: { date: true, result: true }, meeting: { date: '2026-12-18', tbd: false, rev: 2 }, result: { result_cd: 'PASSED', agenda_no: null } });
  const srv = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: { open: { 'FIN_COMMITTEE|result': true }, busy: {}, err: {}, res: {} } }));
  assert.ok(/value="PASSED"[^>]*checked/.test(srv) && !/value="REJECTED"[^>]*checked/.test(srv), '키 없음 → 서버 값');
  const pick = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: { open: { 'FIN_COMMITTEE|result': true }, busy: {}, err: {}, res: { FIN_COMMITTEE: 'REJECTED' } } }));
  assert.ok(/value="REJECTED"[^>]*checked/.test(pick) && !/value="PASSED"[^>]*checked/.test(pick), '고르는 중인 값 우선');
});

test('펼침 기억: stUi.open이 기본(필수 미완=펼침, 끝남·선택=접힘)을 이긴다', function () {
  const st = cst({ sections: { date: true, sheet: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } });
  const def = cbody(st);
  assert.ok(/id="ts-acc-h-date"[^>]*aria-expanded="false"/.test(def) && /id="ts-acc-h-sheet"[^>]*aria-expanded="true"/.test(def) &&
    /id="ts-acc-h-add"[^>]*aria-expanded="false"/.test(def) && /id="ts-acc-h-result"[^>]*aria-expanded="false"/.test(def), '필수 미완(2)=펼침, 끝남(1)·선택(3·4)=접힘');
  const o = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: { open: { 'FIN_COMMITTEE|date': true, 'FIN_COMMITTEE|sheet': false, 'FIN_COMMITTEE|result': true }, busy: {}, err: {}, res: {} } }));
  assert.ok(/id="ts-acc-h-date"[^>]*aria-expanded="true"/.test(o) && /id="ts-acc-h-sheet"[^>]*aria-expanded="false"/.test(o) && /id="ts-acc-h-result"[^>]*aria-expanded="true"/.test(o));
});

test('F6·C2·C3·C4 [다음] 창', function () {
  const at = idxOf('BOARD_DOC');
  const sched = pt.nextAskHtml(at, { view: view({ BOARD: bst() }), row: row(), board: BOARD_OK });
  assert.ok(sched.indexOf('<h3 id="ts-ask-t">이사회 일정</h3>') > 0 && sched.indexOf('>이사회 일정 전인가요?</p>') > 0);
  assert.ok(sched.indexOf('일정 전이면 &#39;1 이사회 개최일자&#39;에서 &#39;미정&#39;에 체크해 두세요.') > 0);
  assert.ok(/<button type="button" id="pp-nx-ok">일정 전이라 넘어가기<\/button><button type="button" id="pp-nx-sched" class="ts-go">개최일자 적기<\/button>/.test(sched) && sched.indexOf('id="pp-nx-no"') < 0);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst()), true);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst({ can_edit: false })), false);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst({ sections: { date: true, mat_check: false, result: false, cells: false } })), false);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst({ hold_cd: 'UNKNOWN' })), false);
  assert.strictEqual(pt.schedAsk(at, { state: 'none' }, bst()), false);
  assert.strictEqual(pt.schedAsk(at - 1, BOARD_OK, bst()), false);
  const c3 = pt.nextAskHtml(at, { view: view({ BOARD: bst({ sections: { date: true, mat_check: false, result: false, cells: false } }) }), row: row(), board: BOARD_OK });
  assert.ok(c3.indexOf('아직 끝내지 않은 구획: 2 이사회 자료 준비, 5 이사회 결과 등록·문서 보관, 6 부서별 확인.') > 0 && c3.indexOf('넘어가는 것만으로는 지금 단계가 완료로 표시되지 않습니다.') > 0);
  assert.ok(/id="pp-nx-no">닫기<\/button><button type="button" id="pp-nx-ok" class="ts-go">완료 없이 넘어가기</.test(c3) && c3.indexOf('pp-st-done') < 0);
  const fin = idxOf('FIN_COMMITTEE');
  const c2 = pt.nextAskHtml(fin, { view: view({ FIN_COMMITTEE: cst({ sections: { date: true, result: true } }) }), row: row() });
  const nextLbl = pt.STEPS[fin + 1].label;   // FIN 다음 단계 이름은 STEPS에서 계산(사이에 단계가 끼어도 안 깨진다)
  assert.ok(c2.indexOf('<h3 id="ts-ask-t">다음 단계로</h3>') > 0 && c2.indexOf('&#39;가격결정위원회(재무)&#39;를 완료로 표시하고 &#39;' + nextLbl + '&#39; 단계로 넘어갑니다. 누가·언제 완료했는지 남습니다.') > 0);
  // 쓸 수 없는 사람(can_edit 거짓·끝난 건·표 줄 없음)은 완료 단추 없는 공통 창
  const roSt = cst({ can_edit: false, sections: { date: true, result: true } });
  [{ view: view({ FIN_COMMITTEE: roSt }), row: row() }, { view: view({ FIN_COMMITTEE: cst({ sections: { date: true, result: true } }) }, { state_cd: 'CANCELLED' }), row: row() },
    { view: view({ FIN_COMMITTEE: cst({ sections: { date: true, result: true } }) }), row: row({ can_check: false }) }].forEach(function (o, k) {
    const ro = pt.nextAskHtml(fin, o);
    assert.ok(ro.indexOf('pp-st-done') < 0 && ro.indexOf('ts-ask-err') < 0 && /id="pp-nx-ok" class="ts-go">/.test(ro) && ro.indexOf('id="pp-nx-no"') > 0, '읽기 전용 ' + k);
  });
  assert.ok(/id="ts-ask-err" class="ap-err" role="alert"><\/p>/.test(c2) && /id="pp-nx-no">닫기<\/button><button type="button" id="pp-st-done" class="ts-go">완료하고 넘어가기</.test(c2));
  const done = pt.nextAskHtml(fin, { view: view({ FIN_COMMITTEE: cst({ state: 'DONE', done: true, sections: { date: true, result: true } }) }) });
  assert.ok(done.indexOf('pp-st-done') < 0 && done.indexOf('완료로 표시되지 않습니다') < 0, '완료 단계는 공통 창');
  const na = pt.nextAskHtml(fin, { view: view({ FIN_COMMITTEE: cst({ hold_cd: 'NON_TARGET', state: 'NA' }) }) });
  assert.ok(na.indexOf('pp-st-done') < 0 && na.indexOf('완료로 표시되지 않습니다') < 0);
  const unk = pt.nextAskHtml(fin, { view: view({ FIN_COMMITTEE: cst({ hold_cd: 'UNKNOWN' }) }) });
  assert.ok(unk.indexOf('id="pp-nx-ok" class="ts-go">넘어가기<') > 0 && unk.indexOf('완료로 표시되지 않습니다') > 0);
});

test('완료 조건 문안·J1·J19·J20: id로 가르고 번호·RATE_PRE 없음, 세 단계 모두 쪽 넘김 단추는 그대로', function () {
  assert.strictEqual(pt.condText(pt.STEPS[idxOf('BOARD_DOC')], view({})), pt.T.cond.stageBoard);
  assert.strictEqual(pt.condText(pt.STEPS[idxOf('FIN_COMMITTEE')], view({})), pt.T.cond.stageCommittee);
  assert.ok(pt.T.cond.board === undefined && pt.T.secSched === undefined && pt.T.secResDoc === undefined && pt.T.schedNone === undefined && pt.boardSchedHtml === undefined);
  const SRC = require('fs').readFileSync(require('path').join(__dirname, '..', 'js', 'preptask.js'), 'utf8');
  // J20 = 이 묶음이 RATE_PRE를 건드리지 않는다. 파일 전체가 아니라 이 묶음 구간(pt.T = T; 뒤 ~ [stage-block-end])만 본다(다른 세션이 STEPS에 RATE_PRE를 넣어도 막지 않게).
  const blkSrc = SRC.slice(SRC.indexOf('  pt.T = T;'), SRC.indexOf('// [stage-block-end]'));
  assert.ok(blkSrc.length > 1000 && blkSrc.replace(/\/\/.*$/gm, '').indexOf('RATE_PRE') < 0, 'RATE_PRE는 이 묶음의 코드에 없다(J20, 주석 제외)');
  assert.ok(SRC.indexOf('8단계') < 0);
  const h = body(bst());
  assert.ok(/data-act="ts-prev">이전: [^<]+</.test(h) && /class="ts-go" data-act="ts-next">다음: 제안서</.test(h));
  const bs = pt.STEPS[idxOf('BOARD_DOC')];
  assert.ok(h.indexOf('<div class="ts-pos">' + pt.phaseLabel(bs.ph) + ' · ' + pt.stepNo(idxOf('BOARD_DOC')) + ' / ' + pt.phaseSize(bs.ph) + '</div>') === 0, '위치 줄은 본문 맨 앞 그대로(숫자는 pt에서 계산 — J19)');
  assert.ok(G.cm.docNote.indexOf('다음 구획으로 갈 수 있습니다') > 0 && !/\d는 이미 열려/.test(G.cm.docNote), '구획 번호를 박지 않는다');
});
