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
  assert.ok(h.indexOf('여는지 고르세요') < 0, '이사회도 확인 필요 안내 없음(팀 결정 12-07, 원문 \'이 건에서 이사회를 여는지 고르세요. 대상을 고르면 아래에 구획 1이 열리고, 비대상을 고르면 이 단계는 닫힙니다.\')');
  assert.ok(h.indexOf('<ol class="ts-preview">') > 0 && h.indexOf('이사회 추가 자료 등록 (선택)') > 0 && h.indexOf('ts-acc') < 0);
  assert.ok(h.indexOf('<b>완료 조건</b>') < 0 && h.indexOf('꼭 끝낼 구획 3개(') < 0 && h.indexOf('ts-chk') < 0, '이사회 확인 필요도 위원회처럼 완료 조건 문장·목록 없이 미리보기만(사용자 12-07)');
  const c = cbody(cst({ hold_cd: 'UNKNOWN' }));
  assert.ok(c.indexOf('이 위원회에는 없음') < 0 && c.indexOf('<li>금리 승인안</li>') > 0 && c.indexOf('<li>담당자 파일 등록 (선택)</li>') > 0 && c.indexOf('<li>개최 결과 확인 (선택)</li>') > 0, '위원회 4구획 미리보기(사용자 12-05)');
  assert.ok(/<h3 class="ts-step-title"[^>]*>금리승인<\/h3><div class="ts-markrow ts-hold">/.test(c), '제목 바로 밑이 대상여부 줄');
  assert.ok(c.indexOf('<span class="ts-hold-l" id="ts-hold-l">대상여부</span>') > 0);
  assert.ok(c.indexOf('여는지 고르세요') < 0 && c.indexOf('<b>완료 조건</b>') < 0 && c.indexOf('ts-chk') < 0, '위원회 확인 필요: 상시 안내·완료 조건 줄 없이 미리보기만(사용자 12-06)');
});

test('금리승인 상단에 협의대상 세 항목과 저장된 선택을 표시한다', function () {
  const h = cbody(cst({ consultation_cd: 'SUB_ALCO' }));
  assert.ok(h.indexOf('id="ts-hold-l"') < h.indexOf('id="ts-consultation-l"'));
  assert.strictEqual((h.match(/name="ts-consultation"/g) || []).length, 3);
  assert.ok(/id="ts-consultation-SUB_ALCO"[^>]* checked>Sub-alco/.test(h));
  assert.ok(h.includes('>주무부서</label>') && h.includes('>가격결정위원회</label>'));
  assert.ok(cbody(cst({ consultation_cd: 'LEAD_DEPT', can_edit: false })).includes('<dt>협의대상</dt><dd>주무부서</dd>'));
  assert.ok(!cbody(cst(), 'BIZ_COMMITTEE').includes('협의대상'));
});

test('위원회 대상: 구획 1만 열림 + 회색 구획 없음, 상시 안내 없음(사용자 12-06), 날짜 저장·[달력] 단추 이름', function () {
  const h = cbody(cst());
  assert.strictEqual((h.match(/class="ts-acc is-none"/g) || []).length, 0, '회색 없음 구획은 두지 않는다(사용자 12-05)');
  assert.ok(h.indexOf('id="ts-acc-h-date"') > 0 && h.indexOf('id="ts-acc-h-sheet"') < 0 && h.indexOf('id="ts-acc-h-add"') < 0 && h.indexOf('id="ts-acc-h-result"') < 0);
  assert.ok(h.indexOf('남은 구획') < 0 && h.indexOf('ts-rest') < 0, '위원회는 남은 구획 안내를 뺐다');
  assert.ok(/<input type="date" id="ts-st-date" value="">/.test(h) && /<button type="button" data-act="stage-date" aria-label="금리승인 개최일자 저장" aria-describedby="ts-st-date-st">저장<\/button><span class="st" id="ts-st-date-st" aria-live="polite"><\/span><\/div>/.test(h), '[저장] 옆 상태 글자 자리(처음엔 빈 글자)');
  assert.ok(/<button type="button" id="ts-st-cal" data-act="stage-cal" aria-label="금리승인 개최일자 달력 열기">/.test(h), '[달력] 단추');
  assert.ok(h.indexOf('[저장]을 누르면 2 금리 승인안이 열립니다') < 0 && h.indexOf('class="ts-note ts-next"') < 0 && h.indexOf('[달력]을 눌러 고릅니다') < 0, '구획 1 안내 문장 없음');
  assert.ok(h.indexOf('aria-expanded="true"') > 0, '필수 미완 구획은 펴져 있다');
  assert.ok(h.indexOf('결과(가결·부결)나 승인안이 있으면 비대상으로 바꿀 수 없습니다.') < 0, '비대상 막힘 상시 안내 없음(막힐 때 사유 줄만)');
  assert.ok(h.indexOf('<b>완료 조건</b>') < 0 && h.indexOf('꼭 끝낼 구획 2개(') < 0 && h.indexOf('class="ts-last"') < 0, '완료 조건 문장·n개 중 k개 글자 대신 체크 목록');
});

test('위원회 완료 조건 목록(사용자 12-06): 제목·상태 줄 아래 .ts-chk, 끝남 ✓·남음 빈 네모, 묶음 이름이 진행을 말한다, 대상일 때만', function () {
  const h = cbody(cst());
  const at = h.indexOf('<div class="ts-chk ts-cond" role="group" aria-label="완료 조건, 꼭 끝낼 2개 중 0개 끝남">');
  assert.ok(at > h.indexOf('id="ts-hold-l"') && at < h.indexOf('class="ts-secs"'), '상태 줄 아래·구획 위');
  assert.ok(h.indexOf('<li class="is-open">' + pt.CK_OPEN_SVG + '<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">적지 않음<span class="sr-only"> (아직 안 끝남)</span></span></li>') > 0);
  assert.ok(h.indexOf('<span class="ts-chk-l">2 금리 승인안</span><span class="ts-chk-t">만든 승인안 없음<') > 0);
  assert.ok(pt.CK_OPEN_SVG.indexOf('<path') < 0 && pt.CK_SVG.indexOf('<path') > 0, '남음은 ✓ 없는 네모');
  assert.ok(h.indexOf('is-bad') < 0, '안 끝난 칸에 빨강을 쓰지 않는다');
  const sets = [{ set_no: 1, rev: 1, set_name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.5' }, { kind: 'b', base_rate: '2.15', add_rate: null }, { kind: 'c', base_rate: '1', add_rate: '0' }], memos: [] }];
  const d = cbody(cst({ sections: { date: true, sheet: true }, meeting: { date: '2026-12-18', tbd: false, rev: 1 }, sheets: sets, sheet_kind: 'RATE' }));
  assert.ok(d.indexOf('aria-label="완료 조건, 꼭 끝낼 2개 중 2개 끝남"') > 0);
  assert.ok(d.indexOf('<li class="is-done">' + pt.CK_SVG + '<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">2026-12-18 예정<span class="sr-only"> (끝남)</span>') > 0);
  assert.ok(d.indexOf('승인안 1개, 기준·가산금리를 적은 줄 2개') > 0, 'A·B 둘 다 든 줄만 센다');
  const t = cbody(cst({ sections: { date: false, sheet: false }, meeting: { date: null, tbd: true, rev: 1 }, sheets: [{ set_no: 1, rev: 1, set_name: 'X', rows: [], memos: [] }], sheet_kind: 'RATE' }));
  assert.ok(t.indexOf('<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">미정<') > 0 && t.indexOf('기준·가산금리를 모두 적은 줄 없음') > 0);
  const a = pt.condChecks(pt.STEPS[idxOf('BIZ_COMMITTEE')], cst({ sheet_kind: 'AMOUNT', sections: { date: true, sheet: true }, meeting: { date: '2026-12-18', tbd: false }, result: { result_cd: 'PASSED' },
    sheets: [{ set_no: 2, rows: [{ kind: 'k', amount: '3' }, { kind: 'z', amount: null }] }] }));
  assert.deepStrictEqual(a.map(function (x) { return [x.label, x.text, x.done]; }), [['1 개최일자', '2026-12-18 개최', true], ['2 금액 승인(안)', '승인안 1개, 금액을 적은 줄 1개', true]]);
  assert.strictEqual(pt.condChecks(pt.STEPS[idxOf('BIZ_COMMITTEE')], cst({ sheet_kind: 'AMOUNT', sections: { date: false, sheet: true }, sheets: [] }))[1].text, '끝남', '서버가 끝남인데 센 줄이 0이면 끝남만');
  assert.strictEqual(pt.condChecks(pt.STEPS[idxOf('BIZ_COMMITTEE')], cst({ sheet_kind: 'AMOUNT', sheets: [{ set_no: 2, rows: [] }] }))[1].text, '금액을 적은 줄 없음');
  assert.deepStrictEqual(pt.condChecks(pt.STEPS[idxOf('BOARD_DOC')], bst()).map(function (x) { return [x.label, x.text, x.done]; }),
    [['1 이사회 개최일자', '적지 않음', false], ['2 이사회 자료 준비', '숫자 확인 전, 부서별 확인 전', false], ['5 개최 결과 확인', '결과 등록 전', false]]);
  const checks = function (sec) { return pt.condChecks(pt.STEPS[idxOf('BOARD_DOC')], bst({ sections: Object.assign({ date: true, mat_check: true, result: false, cells: false }, sec) })); };
  assert.strictEqual(checks({ result: true })[1].done, false);
  assert.strictEqual(checks({ cells: true })[1].done, true);
  assert.strictEqual(checks({ cells: true })[2].done, false);
  assert.strictEqual(checks({ result: true })[2].done, true);
  // 대상일 때만: 비대상·끝난 건에는 없다. 완료(DONE)에는 목록을 그대로 두고 아래 한 줄만 더한다(사용자 12-07)
  const dn = cbody(cst({ state: 'DONE', done: true, sections: { date: true, sheet: true } }));
  assert.ok(dn.indexOf('<div class="ts-chk ts-cond" role="group" aria-label="완료 조건, 꼭 끝낼 2개 중 2개 끝남">') > 0 && dn.indexOf('<p class="ts-chk-all">체크표시 모두 완료됨 (*필수 항목)</p>') > dn.indexOf('</ul>'));
  assert.ok(dn.indexOf('완료로 표시됨') < 0 && dn.indexOf('꼭 끝낼 구획 2개를 모두 끝내고') < 0, '옛 완료 줄 없음');
  assert.ok(cbody(cst()).indexOf('ts-chk-all') < 0 && cbody(cst({ state: 'DONE', done: true, done_stale: true, sections: { date: false, sheet: true } })).indexOf('ts-chk-all') < 0, '끝나기 전·다시 열림에는 한 줄 없음');
  assert.ok(cbody(cst({ hold_cd: 'NON_TARGET', state: 'NA' })).indexOf('ts-chk') < 0);
  assert.ok(pt.bodyHtml(model(view({ FIN_COMMITTEE: cst({ can_edit: false }) }, { state_cd: 'CANCELLED' }), 'FIN_COMMITTEE')).indexOf('ts-chk') < 0);
  assert.ok(cbody(cst({ can_edit: false })).indexOf('ts-chk ts-cond') > 0, '보기만 하는 사람도 목록은 본다');
  // 이사회도 같은 형식(사용자 12-07): 문장·진행 글자 대신 필수 4구획 체크 목록
  const b = body(bst());
  assert.ok(b.indexOf('<b>완료 조건</b>') < 0 && b.indexOf('꼭 끝낼 구획 3개(') < 0 && b.indexOf('class="ts-last"') < 0);
  assert.ok(b.indexOf('<div class="ts-chk ts-cond" role="group" aria-label="완료 조건, 꼭 끝낼 3개 중 0개 끝남">') > b.indexOf('id="ts-hold-l"') && b.indexOf('class="ts-chk ts-cond"') < b.indexOf('class="ts-secs"'));
  assert.ok(b.includes('<span class="ts-chk-l">2 이사회 자료 준비</span><span class="ts-chk-t">숫자 확인 전, 부서별 확인 4칸 중 0칸') && b.indexOf('ts-chk-all') < 0);
  assert.ok(b.indexOf('<span class="ts-chk-l">6 부서별 확인</span><span class="ts-chk-t">') < 0, '상단 목록에 6 단독 줄 없음(번호는 1~5)');
  const bd = body(bst({ state: 'DONE', done: true, sections: { date: true, mat_check: true, result: true, cells: true }, meeting: { date: '2026-12-18', tbd: false, rev: 1 }, mat_check: { material_id: 12, snap_no: 4 } }),
    { row: row({ cells: { A: { mark_cd: 'DONE' } } }) });
  assert.ok(bd.indexOf('aria-label="완료 조건, 꼭 끝낼 3개 중 3개 끝남"') > 0 && bd.indexOf('<p class="ts-chk-all">체크표시 모두 완료됨 (*필수 항목)</p>') > 0 && bd.indexOf('완료로 표시됨') < 0);
  assert.ok(bd.indexOf('2026-12-18 개최') > 0 && bd.indexOf('숫자 확인함(버전 4)') > 0);
  // 비대상 줄은 그대로
  assert.ok(body(bst({ hold_cd: 'NON_TARGET', state: 'NA' })).indexOf('ts-chk') < 0);
});

test('완료 조건 목록 형식 일치(사용자 12-06): 금리승인와 출연금심의위원회가 같은 구조·같은 문구 규칙(날짜 예정(끝남), 승인안 n개 + 적은 줄 n개)', function () {
  const mk = function (id, sk, rows) {
    const s = pt.STEPS[idxOf(id)];
    return pt.condChecksHtml(pt.condChecks(s, cst({ sheet_kind: sk, sections: { date: true, sheet: true }, meeting: { date: '2026-12-24', tbd: false, rev: 1 }, sheets: [{ set_no: 1, rev: 1, set_name: 'X', rows: rows, memos: [] }] })));
  };
  const fin = mk('FIN_COMMITTEE', 'RATE', [{ kind: 'a', base_rate: '2.15', add_rate: '0.5' }]);
  const biz = mk('BIZ_COMMITTEE', 'AMOUNT', [{ kind: 'a', amount: '3' }]);
  assert.ok(fin.indexOf('<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">2026-12-24 예정<span class="sr-only"> (끝남)</span></span>') > 0);
  assert.ok(biz.indexOf('<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">2026-12-24 예정<span class="sr-only"> (끝남)</span></span>') > 0);
  assert.ok(fin.indexOf('<span class="ts-chk-l">2 금리 승인안</span><span class="ts-chk-t">승인안 1개, 기준·가산금리를 적은 줄 1개<span class="sr-only"> (끝남)</span>') > 0);
  assert.ok(biz.indexOf('<span class="ts-chk-l">2 금액 승인(안)</span><span class="ts-chk-t">승인안 1개, 금액을 적은 줄 1개<span class="sr-only"> (끝남)</span>') > 0);
  // 라벨·값·sr-only 틀이 같다(종류 이름만 다름). 금액 쪽 구획 이름만 '승인(안)'이다(사용자 12-11) — 그 이름 하나만 맞춘 뒤 견준다.
  const frame = function (h) { return h.replace('<span class="ts-chk-l">2 금액 승인(안)</span>', '<span class="ts-chk-l">2 금액 승인안</span>').replace(/기준·가산금리를|금액을/g, 'V').replace(/금리|금액/g, 'K'); };
  assert.strictEqual(frame(fin), frame(biz));
  // 서버가 끝남이라 했는데 기준·가산금리 중 한쪽만 적힌 줄뿐이어도 '끝남'만 남지 않고 줄 수를 쓴다
  const half = mk('FIN_COMMITTEE', 'RATE', [{ kind: 'a', base_rate: '2.15', add_rate: '' }]);
  assert.ok(half.indexOf('승인안 1개, 기준·가산금리를 적은 줄 1개') > 0);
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
  assert.ok(/data-act="stage-result" aria-label="금리승인 결과 등록">결과 등록<\/button>/.test(h) && h.indexOf('stage-result-clear') < 0);
  assert.ok(h.indexOf('결과 등록은 선택입니다.') < 0 && h.indexOf('위원회에 낸 자료를 올려 둡니다.') < 0 && h.indexOf('가결·부결을 등록할 때만') < 0 && h.indexOf('ts-cm-agenda-h') < 0, '구획 3·4 상시 안내 없음(사용자 12-06, 선택 표시가 대신)');
  const done = cbody(cst({ sections: { date: true, sheet: true }, meeting: { date: '2026-12-18', tbd: false, rev: 2 }, result: { result_cd: 'PASSED', agenda_no: '제2026-31호"' } }));
  assert.ok(/value="PASSED"[^>]*checked/.test(done));
  assert.ok(/data-act="stage-result-clear" aria-label="금리승인 결과 지우기">결과 지우기</.test(done));
  assert.ok(done.indexOf('value="제2026-31호&quot;"') > 0, '의안번호는 이스케이프');
  assert.ok(done.indexOf('가결, 제2026-31호&quot;') > 0 && done.indexOf('2026-12-18 개최') > 0, '접힌 요약: 결과 구획은 결과·의안번호, 개최일 구획은 개최');
  assert.ok(/<input type="date" id="ts-st-date" value="2026-12-18">/.test(done) && done.indexOf('결과를 등록한 뒤에는 개최일을') < 0, '결과가 있어도 개최일은 구획 1에서 고친다');
  const picked = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: { open: {}, busy: {}, err: {}, res: { FIN_COMMITTEE: 'REJECTED' } } }));
  assert.ok(/value="REJECTED"[^>]*checked/.test(picked), '고르는 중인 값 유지');
});

test('이사회: 구획 열림 순서(1→2, 2→3·4·5, 5→6)와 구획 2 [확인]', function () {
  const d0 = body(bst());
  assert.ok(d0.indexOf('id="ts-acc-h-date"') > 0 && d0.indexOf('id="ts-acc-h-doc"') < 0 && d0.indexOf('남은 구획') < 0 && d0.indexOf('ts-rest') < 0, '남은 구획 안내 없음(사용자 12-07)');
  assert.ok(d0.indexOf('이사회 자료가 아직 없어도 적을 수 있습니다.') < 0 && d0.indexOf('class="ts-note ts-next"') < 0 && d0.indexOf('열립니다') < 0, '구획 1 상시 안내·다음 구획 안내 없음');
  assert.ok(/data-act="stage-date" aria-label="이사회 개최일자 저장" aria-describedby="ts-st-date-st">저장<\/button><span class="st" id="ts-st-date-st" aria-live="polite"><\/span>/.test(d0), '[저장] 옆 상태 글자 자리(이사회도, 사용자 12-07)');
  assert.ok(d0.indexOf('ts-st-cal') < 0, '이사회에는 [달력] 단추를 두지 않는다(위원회만, 사용자 12-05)');
  const d1 = body(bst({ sections: { date: true, mat_check: false, result: false, cells: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } }), { board: BOARD_OK });
  assert.ok(d1.indexOf('id="ts-acc-h-doc"') > 0 && d1.indexOf('id="ts-acc-h-add"') < 0 && d1.indexOf('남은 구획') < 0);
  assert.ok(/id="ts-mat-ok" data-act="stage-mat" aria-label="이사회 자료 숫자 확인\(버전 4\)">확인</.test(d1));
  assert.ok(d1.indexOf('수익성 분석표에서 옮겨 온 숫자를 원본과 맞춰 봤으면') < 0 && d1.indexOf('이사회 자료는 이사회 자료 작성 화면에서 만들고 확정합니다.') < 0 && d1.indexOf('해당 없음') < 0, '구획 2 상시 안내 없음(②는 [다음] 창으로)');
  const d2 = body(bst({ sections: { date: true, mat_check: true, result: false, cells: false }, mat_check: { material_id: 12, snap_no: 4 } }), { board: BOARD_OK });
  assert.ok(d2.indexOf('stage-mat') < 0 && d2.indexOf('숫자 확인함(버전 4), 팀장 확정 전') > 0);
  ['add', 'script', 'result'].forEach(function (k) { assert.ok(d2.indexOf('id="ts-acc-h-' + k + '"') > 0, k); });
  // 부서별 확인은 2 이사회 자료 준비의 첫 내용이다.
  assert.ok(d2.indexOf('id="ts-acc-h-marks"') < 0 && d2.indexOf('남은 구획') < 0);
  assert.match(d2, /id="ts-acc-b-doc"[^>]*><div class="ts-subsec"[^>]*><h5[^>]*id="ts-marks-h">부서별 확인/);
  assert.ok(d2.includes('부서별 확인 4칸 중 0칸'));
  assert.ok(d2.indexOf('이사회가 확정된') < 0 && d2.indexOf(pt.T.schedNeedDoc) > 0, '자료 확정 전에는 결과 입력 대신 안내');
  const d3 = body(bst({ sections: { date: true, mat_check: true, result: true, cells: false } }), { board: Object.assign({}, BOARD_OK, { confirmed: true, resultCd: 'PASSED', meeting: '2026-12-18', agendaNo: '제2026-31호' }) });
  assert.ok(d3.indexOf('id="ts-acc-h-marks"') < 0 && d3.indexOf('<li data-col="BOARD_SECRETARIAT"') < d3.indexOf('id="ts-acc-b-result"'));
  assert.ok(d3.indexOf('가결, 2026-12-18 개최, 제2026-31호') > 0 && d3.indexOf('id="ts-res-date"') > 0 && d3.indexOf('id="ts-sched-date"') < 0, '결과 등록(가결·부결·의안번호·실제 개최일)은 그대로');
  assert.ok(d3.indexOf('ts-res-agenda-h') < 0 && d3.indexOf('가결·부결을 등록할 때만 적습니다') < 0 && d3.indexOf('aria-describedby="ts-res-agenda-h"') < 0, '의안번호 안내 문장 없음(사용자 12-07)');
  // 결과를 등록했는데 날짜가 없으면 '등록 전'만(안내 문장 없음), 보기만 하는 사람에게는 '담당 영업이 등록' 한 줄(③ 유지)
  const nd = pt.resDateHtml({ state: 'ok', resultCd: '', meeting: '', canResult: true }), nv = pt.resDateHtml({ state: 'ok', resultCd: '', meeting: '', canResult: false });
  assert.ok(nd.indexOf('등록 전') > 0 && nd.indexOf('실제 개최일로 적습니다') < 0 && nv.indexOf(pt.T.schedView) > 0);
});

test('이사회 구획 2: 저장본이 없으면(버전 0) [확인] 대신 안내(12-11)', function () {
  const h = body(bst({ sections: { date: true, mat_check: false, result: false, cells: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } }), { board: Object.assign({}, BOARD_OK, { snapNo: 0 }) });
  assert.ok(h.indexOf('id="ts-acc-h-doc"') > 0 && h.indexOf('id="ts-mat-ok"') < 0 && h.indexOf('data-act="stage-mat"') < 0);
  assert.ok(h.indexOf(G.mat.noSaved) > 0);
});

test('이사회 구획 5: 결과 등록 전·자료 확정 전에도 의결 결과·의안번호·실제 개최일·[결과 등록]·결과 문서·부서별 확인이 모두 보인다(사용자 12-07)', function () {
  const d = body(bst({ sections: { date: true, mat_check: true, result: false, cells: false }, mat_check: { material_id: 12, snap_no: 4 } }), { board: BOARD_OK, resFiles: '<div id="res-files-x">문서</div>' });
  assert.ok(d.indexOf('<select id="ts-res-cd"') > 0 && d.indexOf('value="PASSED"') > 0 && d.indexOf('value="REJECTED"') > 0, '의결 결과 선택');
  assert.ok(/<label for="ts-res-agenda">/.test(d) && d.indexOf('id="ts-res-agenda"') > 0, '의안번호 입력');
  assert.ok(d.indexOf('id="ts-res-date"') > 0, '실제 개최일');
  assert.ok(d.indexOf('data-act="board-result"') > 0, '[결과 등록]');
  assert.ok(d.indexOf('res-files-x') > 0, '결과 문서');
  assert.ok(d.indexOf('<li data-col="BOARD_SECRETARIAT"') > 0, '부서별 확인');
  assert.ok(d.indexOf(pt.T.schedNeedDoc) > 0 && d.indexOf('id="ts-res-why"') > 0, '확정 전 안내는 그대로 남는다');
  // 확정 전: 서버가 409 NOT_CONFIRMED로 거절하므로 모두 보이되 비활성 + 안내 연결
  ['<select id="ts-res-cd" disabled aria-describedby="ts-res-why">', '<input type="date" id="ts-res-date" value="" disabled aria-describedby="ts-res-why">', 'data-act="board-result" disabled aria-describedby="ts-res-why"'].forEach(function (x) { assert.ok(d.indexOf(x) > 0, x); });
  assert.ok(/id="ts-res-agenda"[^>]*disabled[^>]*aria-describedby="ts-res-why"/.test(d), '의안번호 비활성');
  // 확정 후: 활성(안내·disabled 없음, 의안번호는 의결 예정이면 기존대로 disabled)
  const dc = body(bst({ sections: { date: true, mat_check: true, result: false, cells: false }, mat_check: { material_id: 12, snap_no: 4 } }), { board: Object.assign({}, BOARD_OK, { confirmed: true, resultCd: 'PASSED' }) });
  assert.ok(dc.indexOf('<select id="ts-res-cd">') > 0 && dc.indexOf('ts-res-why') < 0 && /data-act="board-result">/.test(dc) && !/id="ts-res-agenda"[^>]*disabled/.test(dc), '확정 후 활성');
  // 보기만 하는 사람은 입력 칸 없음, 자료가 없거나 불러오는 중이면 예전처럼 안내만
  const v = body(bst({ sections: { date: true, mat_check: true, result: false, cells: false } }), { board: Object.assign({}, BOARD_OK, { canResult: false }) });
  assert.ok(v.indexOf('id="ts-res-cd"') < 0 && v.indexOf('data-act="board-result"') < 0);
  assert.ok(pt.boardResultHtml({ state: 'none' }, { early: true }).indexOf('ts-res-cd') < 0);
  assert.ok(pt.boardResultHtml(Object.assign({}, BOARD_OK), undefined).indexOf('ts-res-cd') < 0, '단계 화면 밖(옵션 없음)은 확정 전 안내만');
});

test('이사회: 자료가 확인 뒤 바뀌면 구획 2가 다시 펴지고 요약이 알린다, 이사회 자료 없음은 안내 + [이사회 자료 작성 열기]', function () {
  const st = bst({ sections: { date: true, mat_check: false, result: false, cells: false }, mat_check_stale: true, mat_check: { material_id: 12, snap_no: 3 } });
  const h = body(st, { board: BOARD_OK });
  assert.ok(h.indexOf('확인 뒤 이사회 자료가 바뀜(버전 4) — 다시 확인하세요') > 0 && /id="ts-acc-h-doc"[^>]*aria-expanded="true"/.test(h) && h.indexOf('stage-mat') > 0);
  const none = body(bst({ sections: { date: true, mat_check: false, result: false, cells: false } }), { board: { state: 'none' } });
  assert.ok(none.indexOf('data-act="to-board-doc">이사회 자료 작성 열기<') > 0 && none.indexOf('stage-mat') < 0);
});

test('비대상: 한 낱말 비대상, 이사회 둘째 문장, 누가·언제, 구획 없음 / 확인 필요 막힘·비대상 막힘 이유', function () {
  const na = body(bst({ hold_cd: 'NON_TARGET', state: 'NA', by_name: '1대리', saved_at: '2026-12-04T09:12:00+09:00' }));
  assert.ok(na.indexOf('<b>비대상</b> 이 건에서 이사회를 열지 않습니다. 제안 준비 현황 표의 부서별 칸 4개도 비대상으로 보입니다.') > 0 && /<svg class="pb-g na"/.test(na));
  assert.ok(na.indexOf('비대상으로 바꾼 사람: 1대리 · 12-04') > 0 && na.indexOf('나중에 대상으로 바꾸면 전에 적은 구획 기록이 그대로 돌아옵니다.') < 0 && na.indexOf('ts-acc') < 0);
  const cna = cbody(cst({ hold_cd: 'NON_TARGET', state: 'NA' }), 'BIZ_COMMITTEE');
  assert.ok(cna.indexOf('<b>비대상</b> 이 건에서 출연금심의위원회를 열지 않습니다.</span>') > 0 && cna.indexOf('부서별 칸') < 0);
  assert.ok(na.indexOf('대상 아님') < 0);
  const blk = body(bst({ block_non_target: 'BOARD_DOC_DRAFT' }));
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled/.test(blk) && blk.indexOf('aria-describedby="ts-hold-why"') > 0 && blk.indexOf('<div id="ts-hold-why">') > 0 && blk.indexOf('작성 중인 이사회 자료가 있어 비대상으로 바꿀 수 없습니다.') > 0);
  const rec = cbody(cst({ sections: { date: true, result: true }, result: { result_cd: 'PASSED', agenda_no: null }, block_non_target: 'COMMITTEE_RESULT_SET' }), 'BIZ_COMMITTEE');
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled/.test(rec) && /id="ts-hold-UNKNOWN"[^>]*disabled/.test(rec) && rec.indexOf('결과·승인안·자료 확인·완료 기록이 있어 확인 필요로 되돌릴 수 없습니다.') > 0);
  const lock = pt.bodyHtml(model(view({ BOARD: bst() }, { state_cd: 'APPROVAL_PENDING' }), 'BOARD_DOC'));
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled/.test(lock) && lock.indexOf('결재 중이거나 제안서 작성으로 넘어간 건이라') > 0);
});

test('금리승인 상태 제한은 변경 시도 뒤에만 상태 선택 아래에 표시한다', function () {
  const st = cst({ result: { result_cd: 'PASSED' }, block_non_target: 'COMMITTEE_RESULT_SET' });
  const initial = cbody(st);
  assert.ok(!initial.includes('ts-hold-why') && !initial.includes(pt.RATE_HOLD_BLOCK));
  assert.ok(!/id="ts-hold-(?:NON_TARGET|UNKNOWN)"[^>]*disabled/.test(initial));
  const rendered = cbody(st, 'FIN_COMMITTEE', { stUi: { err: { FIN_COMMITTEE: { op: 'hold', text: pt.RATE_HOLD_BLOCK } } } });
  assert.ok(rendered.includes('<p class="ap-err" role="alert" id="ts-rate-hold-warning">' + pt.RATE_HOLD_BLOCK + '</p>'));
  assert.ok(rendered.indexOf('id="ts-hold-l"') < rendered.indexOf(pt.RATE_HOLD_BLOCK));
  ['COMMITTEE_RESULT_SET', 'HAS_RECORDS', 'SHEETS_EXIST'].forEach(function (code) {
    assert.strictEqual(pt.stageErrText('hold', 409, code, {}, { deferHold: true }), pt.RATE_HOLD_BLOCK);
  });
});

test('금리승인 상태 제한 안내는 마지막 변경 시도 후 5초 뒤 지운다', function () {
  const fs = require('node:fs');
  const path = require('node:path');
  const prepSource = fs.readFileSync(path.join(__dirname, '../js/prep.js'), 'utf8');
  const helper = prepSource.slice(prepSource.indexOf('function setStageError('), prepSource.indexOf('function stageCall('));
  const state = { st: { err: {} } };
  const callbacks = new Map();
  let timerId = 0;
  let removed = 0;
  const setStageError = new Function('S', 'root', 'clearTimeout', 'setTimeout', 'el', helper + '\nreturn setStageError;')(
    state, { preptask: pt },
    function (id) { callbacks.delete(id); },
    function (callback, delay) {
      assert.strictEqual(delay, 5000);
      callbacks.set(++timerId, callback);
      return timerId;
    },
    function (id) {
      assert.strictEqual(id, 'ts-rate-hold-warning');
      return { remove: function () { removed++; } };
    }
  );

  const warning = { op: 'hold', text: pt.RATE_HOLD_BLOCK };
  setStageError('FIN_COMMITTEE', warning);
  const oldCallback = callbacks.get(timerId);
  const repeatedWarning = { ...warning };
  setStageError('FIN_COMMITTEE', repeatedWarning);
  assert.strictEqual(callbacks.size, 1);
  oldCallback();
  assert.strictEqual(state.st.err.FIN_COMMITTEE, repeatedWarning);
  assert.strictEqual(removed, 0);

  const otherError = { op: 'hold', text: '다시 시도해 주세요.' };
  setStageError('CONTRIB_COMMITTEE', otherError);
  assert.strictEqual(callbacks.size, 1);
  callbacks.get(timerId)();
  assert.strictEqual(state.st.err.FIN_COMMITTEE, undefined);
  assert.strictEqual(state.st.err.CONTRIB_COMMITTEE, otherError);
  assert.strictEqual(removed, 1);
});

test('완료·완료 뒤 다시 열림·예전 체크', function () {
  const done = cbody(cst({ state: 'DONE', done: true, sections: { date: true, sheet: true }, by_name: '1대리', saved_at: '2026-12-04T10:00:00+09:00' }));
  assert.ok(done.indexOf('완료로 표시됨') < 0 && done.indexOf('꼭 끝낼 구획 2개를 모두 끝내고 [다음]을 눌렀습니다.') < 0 && done.indexOf('<p class="ts-chk-all">체크표시 모두 완료됨 (*필수 항목)</p>') > 0 && done.indexOf('마지막 저장: 12-04 1대리') > 0, '완료: 옛 긴 줄 대신 목록 + 한 줄(사용자 12-07)');
  assert.ok(done.indexOf('class="ts-acc is-open"') < 0, '끝난 구획은 모두 접힌다');
  const legacy = cbody(cst({ state: 'DONE', done: true, sections: { date: false, sheet: false } }));
  assert.ok(legacy.indexOf('예전 체크로 완료 처리된 건입니다. 구획 기록은 비어 있을 수 있습니다.') > 0 && legacy.indexOf('ts-chk-all') < 0);
  // 이사회도 '다시 열린 구획' 묶음을 그리지 않는다(사용자 12-07) — 목록의 빈 네모가 대신한다
  const stale = body(bst({ state: 'DONE', done: true, done_stale: true, sections: { date: true, mat_check: true, result: false, cells: true } }), { board: BOARD_OK });
  assert.ok(stale.indexOf('class="ts-gaps"') < 0 && stale.indexOf('다시 열린 구획이 있습니다') < 0 && stale.indexOf('구획을 끝내고 [다음]을 다시 누르면 완료로 돌아옵니다.') < 0);
  assert.ok(stale.indexOf('<li class="is-open">' + pt.CK_OPEN_SVG + '<span class="ts-chk-l">5 개최 결과 확인</span><span class="ts-chk-t">결과 등록 전') > 0 && stale.indexOf('ts-chk-all') < 0 && stale.indexOf('예전 체크로') < 0);
});

test('읽기 전용·상태 없음·불러오는 중·저장 중·오류', function () {
  const ro = body(bst({ can_edit: false }));
  assert.ok(ro.indexOf('<dl class="ts-facts"><div><dt>대상여부</dt><dd>대상</dd></div></dl>') > 0 && ro.indexOf('type="radio"') < 0 && ro.indexOf('data-act="stage-date"') < 0 && ro.indexOf('stage-mat') < 0);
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

test('펼침 기억(위원회, 사용자 12-06): 한 번에 하나만 — stUi.open[단계|one]이 기본(처음 남은 필수 구획)을 이기고, \'\'면 모두 접힘', function () {
  const st = cst({ sections: { date: true, sheet: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } });
  const exp = function (h) { return ['date', 'sheet', 'add', 'result'].map(function (k) { const m = new RegExp('id="ts-acc-h-' + k + '"[^>]*aria-expanded="(true|false)"').exec(h); return m ? m[1] : '-'; }).join(','); };
  const def = cbody(st);
  assert.strictEqual(exp(def), 'false,true,false,false', '필수 미완(2)만 펼침, 끝남(1)·선택(3·4)=접힘');
  const ui = function (one, o) { const u = Object.assign({ open: {}, busy: {}, err: {}, res: {} }, o || {}); if (one !== undefined) u.open['FIN_COMMITTEE|one'] = one; return u; };
  assert.strictEqual(exp(pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: ui('result') }))), 'false,false,false,true', '고른 하나만');
  assert.strictEqual(exp(pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: ui('') }))), 'false,false,false,false', '모두 접음');
  // 옛 구획별 기억(단계|구획)은 위원회에서 쓰지 않는다 — 둘 이상 펼쳐지지 않는다
  const old = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: { open: { 'FIN_COMMITTEE|date': true, 'FIN_COMMITTEE|result': true }, busy: {}, err: {}, res: {} } }));
  assert.strictEqual((old.match(/class="ts-acc is-open"/g) || []).length, 1);
  // 날짜·미정 저장 전(구획 1만 보임)·모두 끝남
  assert.strictEqual(exp(cbody(cst())), 'true,-,-,-');
  assert.strictEqual(exp(cbody(cst({ sections: { date: true, sheet: true }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } }))), 'false,false,false,false');
  // 미정 저장(1 안 끝남·2 열림)이면 처음 남은 구획 1 하나만
  assert.strictEqual(exp(cbody(cst({ sections: { date: false, sheet: false }, meeting: { date: null, tbd: true, rev: 1 } }))), 'true,false,false,false');
  // 기억한 구획이 안 보이면(예: 구획 1만 보임) 기본으로
  assert.strictEqual(exp(pt.bodyHtml(model(view({ FIN_COMMITTEE: cst() }), 'FIN_COMMITTEE', { stUi: ui('sheet') }))), 'true,-,-,-');
  assert.deepStrictEqual([pt.stageOneOpen([{ key: 'a', opt: true }, { key: 'b' }], undefined), pt.stageOneOpen([{ key: 'a' }], 'z'), pt.stageOneOpen([{ key: 'a', done: true }], undefined)], ['b', 'a', '']);
  // 이사회도 한 번에 하나만(사용자 12-07): 위원회와 같은 단계|one 기억, 옛 구획별 기억(단계|구획)은 쓰지 않는다
  const bst1 = bst({ sections: { date: true, mat_check: false, result: false, cells: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } });
  const bexp = function (h) { return ['date', 'doc', 'add', 'script', 'result'].map(function (k) { const m = new RegExp('id="ts-acc-h-' + k + '"[^>]*aria-expanded="(true|false)"').exec(h); return m ? m[1] : '-'; }).join(','); };
  const bui = function (one) { const u = { open: { 'BOARD|date': true, 'BOARD|doc': true }, busy: {}, err: {}, res: {} }; if (one !== undefined) u.open['BOARD|one'] = one; return u; };
  assert.strictEqual(bexp(body(bst1, { board: BOARD_OK, stUi: bui() })), 'false,true,-,-,-', '기본 = 처음 남은 필수 구획(2), 옛 기억은 무시(보이는 구획은 1·2뿐)');
  assert.strictEqual(bexp(body(bst1, { board: BOARD_OK, stUi: bui('date') })), 'true,false,-,-,-', '고른 하나만');
  assert.strictEqual(bexp(body(bst1, { board: BOARD_OK, stUi: bui('') })), 'false,false,-,-,-', '모두 접음');
  assert.strictEqual(bexp(body(bst1, { board: BOARD_OK, stUi: bui('result') })), 'false,true,-,-,-', '보이지 않는 구획 기억은 기본으로');
  const all4 = bst({ sections: { date: true, mat_check: true, result: true, cells: false } });
  assert.strictEqual(bexp(body(all4, { board: Object.assign({}, BOARD_OK, { confirmed: true }), stUi: bui() })), 'false,true,false,false,false', '부서별 확인이 남으면 구획 2가 열린다');
  const bo = body(bst1, { board: BOARD_OK, stUi: bui('doc') });
  assert.strictEqual((bo.match(/class="ts-acc is-open"/g) || []).length, 1);
});

test('이사회 구획 1(사용자 12-07): [저장] 강조·접힌 머리 \'변경사항 있음\'은 위원회와 같게, 결과 등록 뒤 잠기면 없음', function () {
  const st = bst({ sections: { date: true, mat_check: false, result: false, cells: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } });
  const ui = function (one, dd) { const u = { open: {}, busy: {}, err: {}, res: {}, dateDirty: { BOARD: dd === true } }; if (one !== undefined) u.open['BOARD|one'] = one; return u; };
  const head = function (h, k) { const a = h.indexOf('id="ts-acc-h-' + k + '"'); return h.slice(a, h.indexOf('</button>', a)); };
  const mark = '<span class="ts-acc-dirty"><span class="sr-only">, </span>변경사항 있음</span>';
  assert.ok(head(body(st, { board: BOARD_OK, stUi: ui('doc', true) }), 'date').indexOf(mark) > 0, '접힌 구획 1에 변경사항 있음');
  assert.ok(head(body(st, { board: BOARD_OK, stUi: ui('date', true) }), 'date').indexOf('ts-acc-dirty') < 0, '펼친 구획은 [저장] 옆 글자가 맡는다');
  assert.ok(head(body(st, { board: BOARD_OK, stUi: ui('doc', false) }), 'date').indexOf('ts-acc-dirty') < 0);
  const locked = bst({ sections: { date: true, mat_check: true, result: true, cells: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 } });
  assert.ok(head(body(locked, { board: Object.assign({}, BOARD_OK, { confirmed: true, resultCd: 'PASSED', meeting: '2026-12-18' }), stUi: ui('result', true) }), 'date').indexOf('ts-acc-dirty') < 0, '결과 등록 뒤 날짜 칸이 잠기면 변경 표시 없음');
  assert.ok(head(body(bst({ can_edit: false, sections: st.sections, meeting: st.meeting }), { stUi: ui('doc', true) }), 'date').indexOf('ts-acc-dirty') < 0, '보기만은 없음');
});

test('접힌 구획 머리 \'변경사항 있음\'(위원회, 사용자 12-06): 접혀 있을 때만 글자로, 펼친 구획·보기만은 없음', function () {
  const sets = [{ set_no: 1, rev: 2, set_name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.5', note: null }], memos: [] }];
  const st = cst({ sections: { date: true, sheet: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 }, sheets: sets, sheet_kind: 'RATE' });
  const draft = { d: { '1': { name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.7', note: '' }] } }, order: [], seq: 0 };
  const ui = function (one, dd) { const u = { open: {}, busy: {}, err: {}, res: {}, sh: { FIN_COMMITTEE: draft }, dateDirty: { FIN_COMMITTEE: dd === true } }; if (one !== undefined) u.open['FIN_COMMITTEE|one'] = one; return u; };
  const head = function (h, k) { const a = h.indexOf('id="ts-acc-h-' + k + '"'); return h.slice(a, h.indexOf('</button>', a)); };
  const mark = '<span class="ts-acc-dirty"><span class="sr-only">, </span>변경사항 있음</span>';
  const a = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: ui('date', true) }));
  assert.ok(head(a, 'sheet').indexOf(mark) > 0, '접힌 구획 2(초안 있음)');
  assert.ok(head(a, 'date').indexOf('ts-acc-dirty') < 0, '펼친 구획 1은 [저장] 옆 글자가 맡는다');
  assert.ok(a.indexOf('id="ts-sh-1-r0-add_rate"') > 0 && /id="ts-sh-1-r0-add_rate"[^>]*value="\+0.7%"/.test(a), '접혀도 초안 값은 그대로 그린다(hidden 본문)');
  const b = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: ui('sheet', true) }));
  assert.ok(head(b, 'date').indexOf(mark) > 0 && head(b, 'sheet').indexOf('ts-acc-dirty') < 0, '날짜 초안은 stUi.dateDirty로');
  const c = pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', { stUi: { open: { 'FIN_COMMITTEE|one': '' }, busy: {}, err: {}, res: {}, sh: {} } }));
  assert.ok(c.indexOf('ts-acc-dirty') < 0, '초안 없으면 없음');
  const ro = pt.bodyHtml(model(view({ FIN_COMMITTEE: cst({ sections: st.sections, meeting: st.meeting, sheets: sets, sheet_kind: 'RATE', can_edit: false }) }), 'FIN_COMMITTEE', { stUi: ui('', true) }));
  assert.ok(ro.indexOf('ts-acc-dirty') < 0, '보기만은 초안을 쓰지 않는다');
  // 날짜 초안 판정(takeBoardDraft의 vals — 바뀐 칸만)
  const mt = { date: '2026-12-18', tbd: false };
  assert.strictEqual(pt.dateDraftDirty(mt, null), false);
  assert.strictEqual(pt.dateDraftDirty(mt, { 'ts-st-date': '2026-12-19' }), true);
  assert.strictEqual(pt.dateDraftDirty(mt, { 'ts-st-date': '2026-12-18' }), false);
  assert.strictEqual(pt.dateDraftDirty(mt, { 'ts-st-tbd': '1', 'ts-st-date': '' }), true);
  assert.strictEqual(pt.dateDraftDirty({ date: null, tbd: true }, { 'ts-st-tbd': '' }), true, '미정을 풀기만 해도 다름');
  assert.strictEqual(pt.dateDraftDirty({ date: null, tbd: true }, { 'ts-cm-agenda': 'x' }), false, '날짜 칸이 아니면 보지 않는다');
});

test('F6·C2·C3·C4 [다음] 창', function () {
  const at = idxOf('BOARD_DOC');
  // 옛 C4 창('이사회 일정 전인가요?' + [일정 전이라 넘어가기]·[개최일자 적기])은 사라지고 이사회도 위원회와 같은 '끝나지 않은 곳' 목록 창(사용자 12-07)
  const sched = pt.nextAskHtml(at, { view: view({ BOARD: bst() }), row: row(), board: BOARD_OK });
  assert.ok(sched.indexOf('<h3 id="ts-ask-t">' + pt.STEPS[at].label + ' 확인</h3>') > 0 && sched.indexOf('이사회 일정 전인가요?') < 0 && sched.indexOf('pp-nx-sched') < 0);
  assert.ok(sched.indexOf('<span class="ts-chk-l">1 이사회 개최일자</span><span class="ts-chk-t">개최 예정일을 적지 않았습니다. 일정 전이면 &#39;미정&#39;에 체크하고 [저장]을 누르세요.</span>') > 0);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst()), true);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst({ can_edit: false })), false);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst({ sections: { date: true, mat_check: false, result: false, cells: false } })), false);
  assert.strictEqual(pt.schedAsk(at, BOARD_OK, bst({ hold_cd: 'UNKNOWN' })), false);
  assert.strictEqual(pt.schedAsk(at, { state: 'none' }, bst()), false);
  assert.strictEqual(pt.schedAsk(at - 1, BOARD_OK, bst()), false);
  const c3 = pt.nextAskHtml(at, { view: view({ BOARD: bst({ sections: { date: true, mat_check: false, result: false, cells: false } }) }), row: row(), board: BOARD_OK });
  assert.ok(c3.indexOf('<h3 id="ts-ask-t">' + pt.STEPS[at].label + ' 확인</h3>') > 0 && c3.indexOf('아직 끝내지 않은 구획:') < 0);
  assert.ok(c3.includes('<span class="ts-chk-l">2 이사회 자료 준비</span><span class="ts-chk-t">수익성 분석표에서 옮겨 온 숫자를 원본과 맞춰 본 뒤 [확인]을 누르세요. 부서별 칸을 모두 기록하지 않았습니다.</span>'));
  assert.ok(c3.includes('<span class="ts-chk-l">5 개최 결과 확인</span><span class="ts-chk-t">의결 결과(가결·부결)를 등록하지 않았습니다.</span>') && c3.indexOf('1 이사회 개최일자') < 0);
  assert.ok(/<button type="button" id="pp-nx-no" data-first="1">닫기<\/button><button type="button" id="pp-nx-ok">완료 없이 넘어가기<\/button>/.test(c3) && c3.indexOf('pp-st-done') < 0 && c3.indexOf('ts-go') < 0);
  const fin = idxOf('FIN_COMMITTEE');
  const c2 = pt.nextAskHtml(fin, { view: view({ FIN_COMMITTEE: cst({ sections: { date: true, result: true } }) }), row: row() });
  const nextLbl = pt.STEPS[fin + 1].label;   // FIN 다음 단계 이름은 STEPS에서 계산(사이에 단계가 끼어도 안 깨진다)
  assert.ok(c2.indexOf('<h3 id="ts-ask-t">금리승인 확인</h3>') > 0 && c2.indexOf('&#39;금리승인&#39;을 완료로 표시하고 &#39;' + nextLbl + '&#39; 단계로 넘어갑니다. 누가·언제 완료했는지 남습니다.') > 0);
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

test('위원회 [다음] \'아직 끝나지 않은 곳\' 창(사용자 12-06): 필수 미완·저장 안 한 변경이면 목록 창, [닫기] 첫 커서·두 단추 보통, 모두 끝나고 변경 없으면 C2', function () {
  const fin = idxOf('FIN_COMMITTEE'), cur = pt.STEPS[fin];
  const ask = function (st, o) { return pt.nextAskHtml(fin, Object.assign({ view: view({ FIN_COMMITTEE: st }), row: row() }, o || {})); };
  const a = ask(cst());
  assert.ok(a.indexOf('<h3 id="ts-ask-t">금리승인 확인</h3>') > 0 && a.indexOf('아직 끝나지 않은 곳이 있습니다') < 0, '제목은 <단계 이름> 확인');
  const bz = pt.nextAskHtml(idxOf('BIZ_COMMITTEE'), { view: view({ BIZ_COMMITTEE: cst({ sheet_kind: 'AMOUNT' }) }), row: row() });
  assert.ok(bz.indexOf('<h3 id="ts-ask-t">출연금심의위원회 확인</h3>') > 0);
  assert.ok(a.indexOf('&#39;금리승인&#39;을 완료로 표시하려면 아래를 채우세요. 지금 넘어가면 이 단계는 완료로 표시되지 않습니다.') > 0);
  assert.ok(a.indexOf('aria-describedby="ts-ask-d ts-ask-list"') > 0 && a.indexOf('<div class="ts-chk is-stack" id="ts-ask-list" role="group" aria-label="끝나지 않은 곳">') > 0);
  assert.ok(a.indexOf('<li class="is-open">' + pt.CK_OPEN_SVG + '<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">개최 예정일을 적지 않았습니다.</span></li>') > 0);
  assert.ok(a.indexOf('<span class="ts-chk-l">2 금리 승인안</span><span class="ts-chk-t">만든 승인안이 없습니다. [항목 추가]로 상품마다 하나씩 만드세요.</span>') > 0);
  assert.ok(/<button type="button" id="pp-nx-no" data-first="1">닫기<\/button><button type="button" id="pp-nx-ok">완료 없이 넘어가기<\/button>/.test(a), '둘 다 보통 단추, 첫 커서 [닫기]');
  assert.ok(a.indexOf('ts-go') < 0 && a.indexOf('pp-st-done') < 0 && a.indexOf(' — ') < 0);
  // 미정·값 있는 줄 없음(금리)
  const t = ask(cst({ sections: { date: false, sheet: false }, meeting: { date: null, tbd: true, rev: 1 }, sheets: [{ set_no: 1, rows: [] }] }));
  assert.ok(t.indexOf('&#39;미정&#39;으로 저장돼 있습니다. 날짜가 정해지면 적고 [저장]을 누르세요.') > 0 && t.indexOf('기준금리(A)와 가산금리(B)를 모두 적은 줄이 없습니다.') > 0);
  // 금액(출연금심의위원회)
  const biz = idxOf('BIZ_COMMITTEE');
  const b = pt.nextAskHtml(biz, { view: view({ BIZ_COMMITTEE: cst({ sheet_kind: 'AMOUNT', sections: { date: true, sheet: false }, meeting: { date: '2026-12-18', tbd: false, rev: 1 }, sheets: [{ set_no: 2, rows: [] }] }) }), row: row() });
  assert.ok(b.indexOf('&#39;출연금심의위원회&#39;') > 0);
  assert.ok(b.indexOf('<span class="ts-chk-l">2 금액 승인(안)</span><span class="ts-chk-t">금액을 적은 줄이 없습니다.</span>') > 0 && b.indexOf('1 개최일자') < 0, '끝난 구획은 줄 없음');
  // 모두 끝났지만 저장 안 한 변경: 날짜(넘어가면 사라짐)·승인안 초안(2-1 이름)
  const done = cst({ sections: { date: true, sheet: true }, meeting: { date: '2026-12-18', tbd: false, rev: 1 }, sheet_kind: 'RATE',
    sheets: [{ set_no: 1, rev: 2, set_name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.5', note: null }], memos: [] }] });
  assert.ok(ask(done).indexOf('id="pp-st-done" class="ts-go">완료하고 넘어가기<') > 0, '변경 없으면 C2 그대로');
  const dd = ask(done, { dateDirty: true });
  assert.ok(dd.indexOf('<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">변경사항이 있습니다. 저장하지 않고 넘어가면 사라집니다.</span>') > 0 && dd.indexOf('pp-st-done') < 0);
  const sh = { sh: { FIN_COMMITTEE: { d: { '1': { name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.7', note: '' }] }, n1: { name: '', rows: [] } }, order: ['n1'], seq: 1 } } };
  const sd = ask(done, { stUi: sh });
  assert.ok(sd.indexOf('<span class="ts-chk-l">2-1 MMDA 금리 승인안</span><span class="ts-chk-t">변경사항이 있습니다. [저장]을 누르세요.</span>') > 0);
  assert.ok(sd.indexOf('<span class="ts-chk-l">2-2 이름 없는 금리 승인안</span>') > 0, '새 항목도 저장 전 변경');
  assert.ok(sd.indexOf('사라집니다') < 0, '승인안 초안은 건을 떠나기 전까지 남는다');
  // 줄 순서: 구획 번호 순 필수 구획 → 저장 안 한 승인안
  const both = ask(cst(), { dateDirty: true, stUi: { sh: { FIN_COMMITTEE: { d: { n1: { name: 'X', rows: [] } }, order: ['n1'], seq: 1 } } } });
  assert.ok(both.indexOf('저장하지 않고 넘어가면 사라집니다') < both.indexOf('만든 승인안이 없습니다') && both.indexOf('만든 승인안이 없습니다') < both.indexOf('2-1 X 금리 승인안'));
  // 쓸 수 없는 사람은 기존 창
  assert.ok(ask(cst({ can_edit: false })).indexOf('아직 끝나지 않은 곳') < 0);
  // 이사회(사용자 12-07): 같은 창 — 줄 순서는 구획 번호 순, 저장 안 한 개최일자 변경은 1번 줄, 다시 열린(DONE) 단계에서도
  const bAsk = function (st, o) { return pt.nextAskHtml(idxOf('BOARD_DOC'), Object.assign({ view: view({ BOARD: st }), row: row(), board: BOARD_OK }, o || {})); };
  const bd = bAsk(bst({ sections: { date: true, mat_check: false, result: false, cells: false } }), { dateDirty: true });
  assert.ok(bd.indexOf('id="ts-ask-list"') > 0 && bd.indexOf('아직 끝내지 않은 구획:') < 0 && bd.indexOf('<span class="ts-chk-l">1 이사회 개최일자</span><span class="ts-chk-t">변경사항이 있습니다. 저장하지 않고 넘어가면 사라집니다.</span>') > 0);
  assert.ok(bd.indexOf('1 이사회 개최일자') < bd.indexOf('2 이사회 자료 준비') && bd.indexOf('2 이사회 자료 준비') < bd.indexOf('5 개최 결과 확인'));
  assert.ok(bd.indexOf('&#39;이사회&#39;를 완료로 표시하려면 아래를 채우세요.') > 0 || bd.indexOf('완료로 표시하려면 아래를 채우세요. 지금 넘어가면 이 단계는 완료로 표시되지 않습니다.') > 0);
  const bstale = bAsk(bst({ sections: { date: true, mat_check: true, result: true, cells: true }, mat_check_stale: false }));
  assert.ok(bstale.indexOf('id="pp-st-done" class="ts-go">완료하고 넘어가기<') > 0 && bstale.indexOf('ts-ask-list') < 0, '모두 끝나고 변경 없으면 C2 그대로');
  const bmat = bAsk(bst({ sections: { date: true, mat_check: false, result: true, cells: true }, mat_check_stale: true }));
  assert.ok(bmat.indexOf('확인한 뒤 이사회 자료가 바뀌었습니다. 바뀐 숫자를 보고 다시 [확인]을 누르세요.') > 0);
  const bdone = bAsk(bst({ state: 'DONE', done: true, sections: { date: true, mat_check: true, result: true, cells: true } }), { dateDirty: true });
  assert.ok(bdone.indexOf('id="ts-ask-list"') > 0 && /id="pp-nx-ok">넘어가기</.test(bdone) && bdone.indexOf('완료로 표시되지 않습니다') < 0, 'DONE이어도 저장 안 한 변경 줄');
  assert.strictEqual(pt.cmAskLines(pt.STEPS[idxOf('BOARD_DOC')], bst({ sections: { date: true, mat_check: true, result: true, cells: true } }), {}).length, 0);
  assert.ok(bAsk(bst({ can_edit: false })).indexOf('ts-ask-list') < 0, '쓸 수 없는 사람은 목록 없음');
  assert.strictEqual(pt.cmAskLines(cur, cst({ sections: { date: true, sheet: true } }), {}).length, 0);
  assert.deepStrictEqual([pt.dateDirty({ date: '2026-12-18', tbd: false }, '2026-12-18', false), pt.dateDirty({ date: '2026-12-18', tbd: false }, '2026-12-19', false),
    pt.dateDirty({ date: null, tbd: true }, '', true), pt.dateDirty({ date: null, tbd: false }, '', true), pt.dateDirty({ date: null, tbd: false }, ' ', false)], [false, true, false, true, false]);
});

test('위원회 [다음] 사용자 12-06 지적: 완료 표시(DONE)·다시 열림(done_stale) 상태에서도 저장 안 한 변경 줄이 뜬다', function () {
  const fin = idxOf('FIN_COMMITTEE');
  const ask = function (st, o) { return pt.nextAskHtml(fin, Object.assign({ view: view({ FIN_COMMITTEE: st }), row: row() }, o || {})); };
  const mt = { date: '2026-12-18', tbd: false, rev: 1 };
  const sets = [{ set_no: 1, rev: 2, set_name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.5', note: null }], memos: [] }];
  const dirtyUi = { sh: { FIN_COMMITTEE: { d: { '1': { name: 'MMDA', rows: [{ kind: 'a', base_rate: '2.15', add_rate: '0.7', note: '' }] } }, order: [], seq: 0 } } };
  const DATE = '<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">변경사항이 있습니다. 저장하지 않고 넘어가면 사라집니다.</span>';
  const SHEET = '<span class="ts-chk-l">2-1 MMDA 금리 승인안</span><span class="ts-chk-t">변경사항이 있습니다. [저장]을 누르세요.</span>';
  // (a) DONE + done_stale(구획 다시 열림): 제목·열린 구획 줄·변경 줄
  const a = ask(cst({ state: 'DONE', done: true, done_stale: true, sections: { date: false, sheet: true }, meeting: { date: null, tbd: false, rev: 1 }, sheets: sets }), { dateDirty: true });
  assert.ok(a.indexOf('<h3 id="ts-ask-t">금리승인 확인</h3>') > 0 && a.indexOf(DATE) > 0 && a.indexOf('pp-st-done') < 0 && a.indexOf('완료 없이 넘어가기') > 0);
  const a2 = ask(cst({ state: 'DONE', done: true, done_stale: true, sections: { date: false, sheet: true }, meeting: { date: null, tbd: false, rev: 1 }, sheets: sets }));
  assert.ok(a2.indexOf('개최 예정일을 적지 않았습니다.') > 0, '다시 열린 구획도 줄로');
  const a3 = ask(cst({ state: 'OPEN', done_stale: true, sections: { date: false, sheet: true }, meeting: { date: null, tbd: false, rev: 1 }, sheets: sets }), { dateDirty: true });
  assert.ok(a3.indexOf(DATE) > 0 && a3.indexOf('완료로 표시되지 않습니다') > 0, 'OPEN+done_stale도 줄');
  // (b) 개최일자 변경 안 저장(접힘·펼침 모두 prep가 dateDirty로 넘긴다) — DONE이어도 줄
  const b = ask(cst({ state: 'DONE', done: true, sections: { date: true, sheet: true }, meeting: mt, sheets: sets }), { dateDirty: true });
  assert.ok(b.indexOf(DATE) > 0 && b.indexOf('id="ts-ask-list"') > 0 && b.indexOf('완료로 표시되지 않습니다') < 0 && /id="pp-nx-ok">넘어가기</.test(b) && b.indexOf('data-first="1"') > 0, 'DONE 그대로인 변경은 완료로 표시되지 않는다는 말을 하지 않는다');
  // (c) 승인안 표 변경 안 저장 — DONE
  const c = ask(cst({ state: 'DONE', done: true, sections: { date: true, sheet: true }, meeting: mt, sheets: sets }), { stUi: dirtyUi });
  assert.ok(c.indexOf(SHEET) > 0 && c.indexOf('1 개최일자') < 0);
  // (d) 필수 구획 모두 끝 + 변경만(OPEN) — C2 대신 목록 창
  const d = ask(cst({ sections: { date: true, sheet: true }, meeting: mt, sheets: sets }), { dateDirty: true, stUi: dirtyUi });
  assert.ok(d.indexOf(DATE) > 0 && d.indexOf(SHEET) > 0 && d.indexOf('pp-st-done') < 0);
  // (e) DONE이고 변경 없음 = 공통 창(완료 단추 없음), 변경 있으면 위 창 — 어느 쪽이든 확인 창은 뜬다(빈 문자열 아님)
  const e = ask(cst({ state: 'DONE', done: true, sections: { date: true, sheet: true }, meeting: mt, sheets: sets }));
  assert.ok(e.indexOf('<h3 id="ts-ask-t">금리승인 확인</h3>') > 0 && e.indexOf('id="ts-ask-list"') < 0 && e.indexOf('pp-st-done') < 0 && e.indexOf('id="pp-nx-ok"') > 0);
  // 쓸 수 없는 사람은 DONE이어도 목록 없음
  assert.ok(ask(cst({ state: 'DONE', done: true, can_edit: false, sections: { date: true, sheet: true } }), { dateDirty: true }).indexOf('id="ts-ask-list"') < 0);
});

test('위원회 단계에서는 \'완료 표시 뒤 다시 열린 구획이 있습니다\' 안내 묶음을 그리지 않는다(사용자 12-06, 이사회도 12-07)', function () {
  const st = cst({ state: 'OPEN', done: false, done_stale: true, sections: { date: false, sheet: true } });
  const h = cbody(st, 'FIN_COMMITTEE');
  assert.ok(h.indexOf('다시 열린 구획이 있습니다') < 0 && h.indexOf('구획을 끝내고 [다음]을 다시 누르면 완료로 돌아옵니다.') < 0, '위원회 stale 안내 삭제');
  assert.ok(h.indexOf('class="ts-gaps"') < 0);
  // 서버값(done_stale) 판정은 그대로: 왼쪽 목록 낭독 글에 남는다
  const sm = pt.stepState(pt.STEPS[idxOf('FIN_COMMITTEE')], view({ FIN_COMMITTEE: cst({ done_stale: true, sections: { date: false, sheet: true } }) }), row(), []);
  assert.ok(String(sm.sr).indexOf('완료 표시 뒤 다시 열림') > 0);
});

test('배선(정적, 사용자 12-06): 날짜 [저장] 강조 동기화·승인안 [저장] class·[다음] 창에 초안 넘김·첫 커서 data-first·구획 하나만 펼침', function () {
  const P = require('fs').readFileSync(require('path').join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
  const pc = P.slice(P.indexOf('function paintCase() {'), P.indexOf('function afterPaint() {'));
  assert.ok(pc.indexOf('syncDateDirty();') > pc.indexOf('syncTbd();') && pc.indexOf('pt.dateDraftDirty(') > 0, '그린 뒤 강조를 다시 걸고, 그리기 전에 날짜 초안을 판정');
  assert.ok(/if \(t\.id === 'ts-st-date' \|\| timeSel\.isPart\(t, 'ts-st-time'\)\) \{ syncDateDirty\(\); return; \}/.test(P) && /if \(t && \(t\.id === 'ts-st-date' \|\| timeSel\.isPart\(t, 'ts-st-time'\)\)\) \{ syncDateDirty\(\); return; \}/.test(P) && /if \(sa === 'stage-tbd'\) \{ syncTbd\(\); syncDateDirty\(\); return; \}/.test(P));
  const sd = P.slice(P.indexOf('function syncDateDirty() {'), P.indexOf('function onSecFocus(e) {'));
  assert.ok(sd.indexOf("classList.toggle('is-unsaved', on)") > 0 && sd.indexOf("classList.toggle('is-dirty', on)") > 0);
  const si = P.slice(P.indexOf('function onSheetInput(t) {'), P.indexOf('function onSheetAdd() {'));
  assert.ok(si.indexOf("sb.classList.toggle('is-unsaved', dirty)") > 0);
  const na = P.slice(P.indexOf('function openNextAsk() {'), P.indexOf('function onNextSet() {'));
  assert.ok(na.indexOf('dateDirty: dateDirtyNow(), stUi: S.st') > 0 && na.indexOf("box.querySelector('[data-first=\"1\"]') ||") > 0);
  const tg = P.slice(P.indexOf('function stageSecToggle(t) {'), P.indexOf('function syncTbd() {'));
  assert.ok(/S\.st\.open\[n\.s\.cd \+ '\|one'\] = opening \? sec : '';/.test(tg) && tg.indexOf("n.kind === 'COMMITTEE'") < 0 && tg.indexOf("'|' + sec] = opening") < 0, '이사회도 한 번에 하나만(사용자 12-07)');
  assert.ok(/addEventListener\('focusin', onSecFocus\)/.test(P));
  const fo = P.slice(P.indexOf('function onSecFocus(e) {'), P.indexOf('function shUi(key) {'));
  assert.ok(fo.indexOf("n.kind !== 'COMMITTEE'") < 0 && fo.indexOf("S.st.open[n.s.cd + '|one'] = sec") > 0 && fo.indexOf('paintCase()') > 0 && !/confirm\(|innerHTML/.test(fo));
  assert.ok(P.indexOf("if (!n || !n.pt.dateDirty) return false;") > 0 && P.indexOf("if (pt.stageKind(curStep) && pt.dateDraftDirty)") > 0, '날짜 변경 표시는 이사회에도');
  assert.ok(P.indexOf("S.st.open[key + '|one'] = 'sheet'") > 0 && P.indexOf("S.st.open[key + '|sheet'] = true") < 0, '[항목 추가]도 하나만 펼침');
  const css = require('fs').readFileSync(require('path').join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(/\.ts-acc-b button\.is-unsaved \{ background:color-mix\(in srgb, var\(--accent-color\) 12%, var\(--panel\)\); border-color:var\(--accent-color\);/.test(css), '틴트 바탕(채우지 않음)');
  assert.ok(/\.ts-chk li\.is-open \.ts-ck \{ color:var\(--line-strong\); \}/.test(css) && /\.ts-chk\.is-stack li \{/.test(css) && /\.ts-acc-dirty \{/.test(css));
  assert.ok(!/\.is-unsaved[^{]*\{[^}]*background:\s*var\(--accent-color\)\s*[;}]/.test(css), '채운 파랑 금지');
  assert.ok(/\.ts-chk \.ts-chk-all \{ margin:8px 0 0; padding-top:8px; border-top:1px solid var\(--line\); font-size:14px; color:var\(--muted\); \}/.test(css), '완료 한 줄(사용자 12-07): 새 hex 없이 기존 변수만');
  // 끝난 줄 초록 하이라이트(사용자 12-07): 틴트 바탕 + ✓ 초록 + 글자 --fg, 새 hex·직접 모서리 값 없음, 안 끝난 줄·사실 경고(is-bad)는 그대로
  const dn = /\.ts-chk li\.is-done \{([^}]*)\}/.exec(css), dnT = /\.ts-chk li\.is-done \.ts-chk-t \{([^}]*)\}/.exec(css), dnC = /\.ts-chk li\.is-done \.ts-ck \{([^}]*)\}/.exec(css);
  assert.ok(dn && /background:color-mix\(in srgb, var\(--green\) 14%, var\(--panel\)\)/.test(dn[1]) && /border-radius:var\(--r\)/.test(dn[1]) && !/#[0-9a-fA-F]{3,6}/.test(dn[1]), '연한 초록 틴트(12~16%), 새 hex 없음, 모서리 변수');
  assert.ok(dnT && /color:var\(--fg\)/.test(dnT[1]) && dnC && /color:var\(--green\)/.test(dnC[1]), '글자 --fg·✓ 초록');
  assert.ok(/\.ts-chk li\.is-bad \{ color:var\(--red\); font-weight:600; \}/.test(css) && !/\.ts-chk li\.is-open[^{]*\{[^}]*background/.test(css), '안 끝난 줄·사실 경고 모양 그대로');
  assert.ok(/\.ts-chk li\.is-open \.ts-ck \{ color:var\(--line-strong\); \}/.test(css));
});

test('완료 조건 문안·J1·J19·J20: id로 가르고 번호·RATE_PRE 없음, 세 단계 모두 쪽 넘김 단추는 그대로', function () {
  assert.strictEqual(pt.condText(pt.STEPS[idxOf('BOARD_DOC')], view({})), pt.T.cond.stageBoard);
  assert.strictEqual(pt.condText(pt.STEPS[idxOf('FIN_COMMITTEE')], view({})), pt.T.cond.stageCommittee);
  assert.ok(pt.T.cond.board === undefined && pt.T.secSched === undefined && pt.T.secResDoc === undefined && pt.T.schedNone === undefined && pt.boardSchedHtml === undefined);
  const SRC = require('fs').readFileSync(require('path').join(__dirname, '..', 'js', 'preptask.js'), 'utf8');
  // J20(12-06 바뀜): 금리 승인(RATE_PRE)도 이 묶음이 그린다(위원회와 같은 4구획). 그래도 단계 id 글자는 흩뿌리지 않고 pt.isRatePre·stageKind·sheetKind·COMMITTEE_FILES 네 곳으로만 가른다(주석 제외, condText는 이 구간 밖).
  const blkSrc = SRC.slice(SRC.indexOf('  pt.T = T;'), SRC.indexOf('// [stage-block-end]'));
  const idHits = (blkSrc.replace(/\/\/.*$/gm, '').match(/RATE_PRE/g) || []).length;
  assert.ok(blkSrc.length > 1000 && idHits >= 4 && idHits <= 6, 'RATE_PRE 글자는 분기 몇 곳에만(주석 제외) — ' + idHits);
  assert.strictEqual(idxOf('RATE_PRE'), -1);
  assert.ok(SRC.indexOf('8단계') < 0);
  const h = body(bst());
  assert.ok(/data-act="ts-prev">이전: [^<]+</.test(h) && /class="ts-go" data-act="ts-next">다음: 담당자 및 마감일정</.test(h));
  const bs = pt.STEPS[idxOf('BOARD_DOC')];
  assert.ok(h.indexOf('<div class="ts-pos">' + pt.phaseLabel(bs.ph) + ' · ' + pt.stepNo(idxOf('BOARD_DOC')) + ' / ' + pt.phaseSize(bs.ph) + '</div>') === 0, '위치 줄은 본문 맨 앞 그대로(숫자는 pt에서 계산 — J19)');
  // 12-06 화면에서 뺀 위원회 상시 안내 문구는 문구 묶음에도 남기지 않는다(원문은 화면규칙 '화면 안내문 원문 보관')
  assert.ok(G.cm.docNote === undefined && G.cm.note === undefined && G.cm.agendaHint === undefined && G.resultLocked === undefined && G.date.noteCommittee === undefined && G.date.tbdOpen === undefined && G.sh.guide === undefined && G.sh.emptyHow === undefined);
  // 12-07에 화면에서 뺀 이사회·완료 줄 문구도 문구 묶음에 남기지 않는다(원문은 보고서·화면규칙 보관). 왼쪽 목록 낭독(G.progress)과 aria-label 문구(G.ck.group)는 그대로.
  assert.ok(G.doneLine === undefined && G.rest === undefined && G.staleHead === undefined && G.staleTail === undefined && G.date.noteBoard === undefined && G.date.next === undefined && G.mat.note === undefined);
  assert.ok(pt.T.boardHint === undefined && pt.T.scriptHint === undefined && pt.T.agendaHint === undefined && pt.T.dateNoneNote === undefined);
  assert.strictEqual(G.ck.allDone, '체크표시 모두 완료됨 (*필수 항목)');
  assert.strictEqual(G.ck.group(4, 2), '완료 조건, 꼭 끝낼 4개 중 2개 끝남');
  assert.strictEqual(pt.T.addFilesHint, 'PDF·HWPX·DOCX·XLSX');
  assert.strictEqual(pt.T.resFilesHint, 'PDF·HWPX·DOCX·XLSX');
});
