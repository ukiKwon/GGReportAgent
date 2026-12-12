'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const G = pt.T.stg;
const MARKS = [{ mark_cd: 'DONE', name: '완료' }, { mark_cd: 'IN_PROGRESS', name: '진행' }, { mark_cd: 'NA', name: '비대상' }, { mark_cd: 'NONE', name: '시작 전' }];
function idxOf(id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); }
function row(o) { return Object.assign({ bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', ended: false, can_check: true, cells: {} }, o || {}); }
function view(stages, o) { return Object.assign({ bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', tasks: [], assignees: [], stages: stages,
  viewer: { is_assignee: true, is_head: false, can_upload: true } }, o || {}); }
function model(v, id, extra) { return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: row(), marks: MARKS, rowState: 'none', idx: idxOf(id), markBusy: {} }, extra || {}); }
function cst(o) { return Object.assign({ hold_cd: 'TARGET', hold_inferred: false, rev: 2, state: 'OPEN', sections: { date: true, sheet: false }, done: false, done_stale: false,
  meeting: { date: '2026-12-18', tbd: false, rev: 1 }, result: { result_cd: null, agenda_no: null }, can_edit: true, block_non_target: null, by_name: null, saved_at: null, sheet_kind: 'RATE', sheets: [] }, o || {}); }
function ui(o) { return Object.assign({ open: {}, busy: {}, err: {}, res: {}, sh: {}, memo: {} }, o || {}); }
const RATE_SETS = [{ set_no: 1, rev: 2, set_name: 'MMDA',
  rows: [{ row_no: 1, kind: '1억 미만', base_rate: '2.150', add_rate: '0.500', note: '기존 유지' }, { row_no: 2, kind: '1억 이상', base_rate: '2.150', add_rate: '-0.100', note: null }],
  memo_count: 2, memos: [{ memo_no: 2, text: '최신', by_name: '김담당', at: '2026-12-05T05:20:00.000000+00:00' }, { memo_no: 1, text: '처음', by_name: '이영업', at: '2026-12-04T08:05:00+00:00' }],
  by_name: '김담당', saved_at: '2026-12-05T05:22:00+00:00' }];
const AMT_SETS = [{ set_no: 3, rev: 1, set_name: '출연금', total: '1212.50', rows: [{ row_no: 1, kind: '협력사업비', amount: '1212.50' }],
  memo_count: 0, memos: [], by_name: '김담당', saved_at: '2026-12-05T06:00:00+00:00' }];
const fin = function (st, extra) { return pt.bodyHtml(model(view({ FIN_COMMITTEE: st }), 'FIN_COMMITTEE', extra)); };
const biz = function (st, extra) { return pt.bodyHtml(model(view({ BIZ_COMMITTEE: st }), 'BIZ_COMMITTEE', extra)); };

test('금리: 백분의 1 정수 덧셈·둘째 자리 고정 표기·뒤에 %·형식 밖은 빈 값(사용자 12-06)', function () {
  assert.strictEqual(pt.rateSum('2.15', '0.5'), '2.65%');
  assert.strictEqual(pt.rateSum('0.1', '0.2'), '0.30%');
  assert.strictEqual(pt.rateSum('2.15', '-0.1'), '2.05%');
  assert.strictEqual(pt.rateSum('-0.05', '0'), '-0.05%');
  assert.strictEqual(pt.rateSum('99.99', '99.99'), '199.98%');
  assert.strictEqual(pt.rateSum('2.15%', '+0.5%'), '2.65%', '붙여넣은 %·+도 받는다, 제안금리에는 + 없음');
  ['', '0.1%p', '100', '1.234', '1.2345'].forEach(function (b) { assert.strictEqual(pt.rateSum('3.12', b), '', b); });
  assert.strictEqual(pt.rateCenti('1.234').bad, true, '소수 셋째 자리는 거절');
  assert.strictEqual(pt.rateShow('2.150'), '2.15%', '서버 옛 셋째 자리 끝 0은 떼어 보인다');
  assert.strictEqual(pt.rateShow('0.500', true), '+0.50%');
  assert.strictEqual(pt.rateShow('-0.100', true), '-0.10%');
  assert.strictEqual(pt.rateShow('0', true), '0.00%', '0에는 + 없음');
  assert.strictEqual(pt.rateShow('2.125'), '2.125', '읽을 수 없으면 받은 그대로');
  assert.strictEqual(pt.rateShow(null), '');
});

test('금리 칸 표기: 커서 밖은 적은 자릿수 + %, 가산금리 양수는 앞 +, 보낼 때는 기호를 뗀 숫자만(사용자 12-06)', function () {
  assert.strictEqual(pt.rateInputShow('base_rate', '2.15'), '2.15%');
  assert.strictEqual(pt.rateInputShow('add_rate', '0.5'), '+0.5%');
  assert.strictEqual(pt.rateInputShow('add_rate', '-0.1'), '-0.1%');
  assert.strictEqual(pt.rateInputShow('add_rate', '0'), '0%');
  assert.strictEqual(pt.rateInputShow('add_rate', '+0.5%'), '+0.5%', '이미 붙은 기호는 겹치지 않는다');
  assert.strictEqual(pt.rateInputShow('base_rate', ''), '');
  assert.strictEqual(pt.rateInputShow('base_rate', '1.234'), '1.234', '형식 밖은 적은 그대로');
  ['2.15%', ' 2.15 % ', '2.15％', '+2.15'].forEach(function (v) { assert.strictEqual(pt.rateClean(v), '2.15', v); });
  assert.strictEqual(pt.rateClean('-0.1%'), '-0.1');
  assert.strictEqual(pt.rateNorm('2.150'), '2.15');
  assert.strictEqual(pt.rateNorm('2.125'), '2.125', '끝이 0이 아니면 그대로(검사에서 걸린다)');
  assert.deepStrictEqual(pt.sheetDraftOf('RATE', RATE_SETS[0]).rows[0], { kind: '1억 미만', base_rate: '2.15', add_rate: '0.50', note: '기존 유지' });
  assert.strictEqual(pt.sheetCheck('RATE', { name: 'MMDA', rows: [{ kind: '', base_rate: '2.15%', add_rate: '+0.5%', note: '' }] }), null, '붙여넣은 %·+ 통과');
  const e3 = pt.sheetCheck('RATE', { name: 'MMDA', rows: [{ kind: '', base_rate: '2.125', add_rate: '', note: '' }] });
  assert.deepStrictEqual([e3.field, e3.row], ['base_rate', 1]);
  assert.ok(e3.text.indexOf('소수 둘째 자리까지, -99.99~99.99입니다.') > 0);
  assert.deepStrictEqual(pt.sheetBody('RATE', { name: 'MMDA', rows: [{ kind: '', base_rate: '2.15%', add_rate: '+0.5%', note: '' }] }).rows[0],
    { kind: null, base_rate: '2.15', add_rate: '0.5', note: null });
});

test('금액: 0 이상·소수 둘째 자리·99,999,999.99까지(서버와 같은 상한), 쉼표는 세 자리 묶음만(security 12-05 상한)', function () {
  ['0', '12.5', '1200', '1,200', '1,200.75', '9999999.99', '9,999,999.99', '10000000', '10,000,000', '99999999.99', '99,999,999.99'].forEach(function (v) { assert.strictEqual(pt.amtOk(v), true, v); });
  ['-1', '1.234', '12,34', '100000000', '100,000,000', '999,999,999', '1e3', '', ' '].forEach(function (v) { assert.strictEqual(pt.amtOk(v), false, v); });
  assert.ok(G.sh.badAmt(1, '금액').indexOf('99,999,999.99까지입니다.') > 0, '문구 상한도 서버와 같다');
  assert.strictEqual(pt.amtShow('1200.00'), '1,200.00');
  assert.strictEqual(pt.amtShow('9999999.99'), '9,999,999.99');
  assert.strictEqual(pt.amtShow('12.50'), '12.50');
  assert.strictEqual(pt.amtShow(null), '');
  assert.strictEqual(pt.amtSum([{ amount: '12.5' }, { amount: '1,200' }, { amount: '0.05' }, { amount: '' }, { amount: 'x' }]), '1212.55');
  assert.strictEqual(pt.amtSum([{ amount: '3' }]), '3.00');
  assert.strictEqual(pt.amtSum([{ amount: '' }]), '');
  assert.strictEqual(pt.amtSum([]), '');
});

test('메모 시각: 서버 UTC(마이크로초까지) → 한국 시각 YYYY-MM-DD HH:mm', function () {
  assert.strictEqual(pt.kstMin('2026-12-05T05:20:00.000000+00:00'), '2026-12-05 14:20');
  assert.strictEqual(pt.kstMin('2026-12-04T23:30:00Z'), '2026-12-05 08:30');
  assert.strictEqual(pt.kstMin('x'), '');
});

test('저장 전 검사·보내는 본문: 이름 필수, 줄 번호는 화면 순서(빈 줄 포함), 빈 칸은 null', function () {
  const e0 = pt.sheetCheck('RATE', { name: ' ', rows: [] });
  assert.deepStrictEqual([e0.field, e0.row, e0.text], ['set_name', 0, '금리 승인안을 저장하지 못했습니다. 상품 명을 적으세요.']);
  const e1 = pt.sheetCheck('RATE', { name: 'MMDA', rows: [pt.sheetEmptyRow('RATE'), { kind: '1억 이상', base_rate: '2.15', add_rate: '0.1%p', note: '' }] });
  assert.deepStrictEqual([e1.field, e1.row], ['add_rate', 2]);
  assert.ok(e1.text.indexOf('금리 승인안을 저장하지 못했습니다. 2번째 줄 가산금리(B)는 숫자만 적으세요(예: 0.25, -0.10).') === 0);
  const e2 = pt.sheetCheck('AMOUNT', { name: '출연금', rows: [{ kind: '', amount: '-1' }] });
  assert.deepStrictEqual([e2.field, e2.row], ['amount', 1]);
  assert.ok(e2.text.indexOf('금액 승인안을 저장하지 못했습니다. 1번째 줄 금액은 0 이상 숫자만 적으세요') === 0);
  assert.strictEqual(pt.sheetCheck('AMOUNT', { name: '출연금', rows: [{ kind: '기본', amount: '1,200' }] }), null);
  const many = []; for (let i = 0; i < 51; i += 1) many.push(pt.sheetEmptyRow('RATE'));
  assert.strictEqual(pt.sheetCheck('RATE', { name: 'a', rows: many }).field, 'rows');
  assert.deepStrictEqual(pt.sheetBody('RATE', { name: ' MMDA ', rows: [pt.sheetEmptyRow('RATE'), { kind: ' 일반 ', base_rate: ' 2.9 ', add_rate: '', note: '' }] }),
    { set_name: 'MMDA', rows: [{ kind: null, base_rate: null, add_rate: null, note: null }, { kind: '일반', base_rate: '2.9', add_rate: null, note: null }] });
  assert.deepStrictEqual(Object.keys(pt.sheetBody('AMOUNT', { name: 'a', rows: [pt.sheetEmptyRow('AMOUNT')] }).rows[0]), ['kind', 'amount']);
  assert.deepStrictEqual(pt.sheetBody('AMOUNT', { name: 'a', rows: [{ kind: ' 협력 ', amount: ' 1,200 ' }, pt.sheetEmptyRow('AMOUNT')] }).rows, [{ kind: '협력', amount: '1,200' }, { kind: null, amount: null }]);
  assert.strictEqual(pt.memoCheck('  '), G.sh.memoNeed);
  assert.strictEqual(pt.memoCheck('가'.repeat(501)), G.sh.memoMax);
  assert.strictEqual(pt.memoCheck('가\n나'), '');
});

test('금리승인 4구획(1 개최일자 · 2 금리 승인안 · 3 담당자 파일 등록 · 4 개최 결과 확인), 회색 구획 없음, 항목 2-1', function () {
  const h = fin(cst({ sheets: RATE_SETS }));
  assert.ok(h.indexOf('ts-acc is-none') < 0 && h.indexOf('이 위원회에는 없음') < 0);
  ['date', 'sheet', 'add', 'result'].forEach(function (k, i) {
    assert.ok(new RegExp('id="ts-acc-h-' + k + '"[^>]*><svg class="ts-chev"[^>]*><path[^>]*/></svg><span class="ts-acc-n">' + (i + 1) + '</span>').test(h), k);
  });
  assert.ok(h.indexOf('<span>금리 승인안</span><span class="ts-acc-sum"><span>승인안 1개</span>') > 0, '필수 구획(선택 칩 없음)·요약');
  assert.ok(/<h5 id="ts-sh-1-h" tabindex="-1"><span class="ts-rset-n">2-1<\/span><span class="ts-rset-t">MMDA 금리 승인안<\/span><\/h5>/.test(h));
  assert.ok(/data-act="sh-del" data-sid="1" aria-label="2-1 MMDA 금리 승인안 항목 삭제">항목 삭제</.test(h));
  assert.ok(/data-act="sh-name-edit" data-sid="1" aria-label="2-1 상품 명 수정"/.test(h));
  assert.ok(/id="ts-sh-1-name" hidden><label for="ts-sh-1-nm">상품 명<\/label><input type="text" id="ts-sh-1-nm" data-sid="1" data-sh="set_name" maxlength="30" placeholder="예: MMDA" value="MMDA">/.test(h));
  assert.ok(h.indexOf('<caption>단위: 연 %, 소수 둘째 자리까지</caption>') > 0 && h.indexOf('제안금리(A+B)<span class="u">자동 계산</span>') > 0);
  assert.ok(/id="ts-sh-1-r0-base_rate" data-sid="1" data-sh="base_rate" data-row="0" inputmode="decimal" maxlength="7" aria-label="1번째 줄 기준금리\(A\)" value="2.15%">/.test(h));
  assert.ok(/id="ts-sh-1-r0-add_rate"[^>]*value="\+0.50%">/.test(h) && /id="ts-sh-1-r1-add_rate"[^>]*value="-0.10%">/.test(h), '가산금리 양수는 앞 +, 음수는 -');
  assert.ok(/<output id="ts-sh-1-r0-sum" aria-label="1번째 줄 제안금리">2.65%<\/output>/.test(h) && /<output id="ts-sh-1-r1-sum" aria-label="2번째 줄 제안금리">2.05%<\/output>/.test(h));
  assert.ok(/data-act="sh-row-del" data-sid="1" data-row="1" aria-label="2번째 줄 삭제">삭제</.test(h));
  assert.ok(/data-act="sh-row-add" data-sid="1" aria-label="2-1 MMDA 금리 승인안 행 추가">/.test(h) && h.indexOf('>행 추가</button>') > 0);
  assert.ok(/<span class="st" id="ts-sh-1-st" aria-live="polite">저장했습니다 \(김담당, 2026-12-05 14:22\)<\/span>/.test(h));
  assert.ok(/<button type="button" data-act="sh-save" data-sid="1" aria-label="2-1 MMDA 금리 승인안 저장" aria-describedby="ts-sh-1-st">저장</.test(h), '변경 없으면 강조 없음, 상태 글자를 설명으로 잇는다');
  assert.ok(h.indexOf('상품마다 승인안을 하나씩 만듭니다') < 0, '구획 2 상시 안내 없음(사용자 12-06)');
  assert.ok(/data-act="sh-memo" data-sid="1">메모 등록</.test(h) && /data-act="sh-add">.*항목 추가<\/button>/.test(h));
  assert.ok(h.indexOf('<p class="ts-memo-t">최신</p><span class="by">김담당, <time>2026-12-05 14:20</time></span>') > 0, '최신 메모 1개, 시각 KST');
  assert.ok(/data-act="sh-memo-tg" data-sid="1" aria-expanded="false" aria-controls="ts-sh-1-old">/.test(h) && h.indexOf('<span>이전 메모 1개</span>') > 0 && /<ol class="ts-memo-old" id="ts-sh-1-old" hidden>/.test(h));
  const op = fin(cst({ sheets: RATE_SETS }), { stUi: ui({ open: { 'FIN_COMMITTEE|memo-1': true } }) });
  assert.ok(/aria-expanded="true" aria-controls="ts-sh-1-old">/.test(op) && /<ol class="ts-memo-old" id="ts-sh-1-old">/.test(op));
});

test('출연금심의위원회 4구획: 2 금액 승인안 — 구분·금액 두 열 + 합계 행, 억원, 제안금리 칸 없음, 빈 상태', function () {
  const h = biz(cst({ sheet_kind: 'AMOUNT', sheets: AMT_SETS }));
  assert.ok(h.indexOf('<span class="ts-acc-n">2</span><span>금액 승인(안)</span>') > 0 && h.indexOf('ts-acc is-none') < 0);
  assert.ok(h.indexOf('<caption>단위: 억원, 소수 둘째 자리까지</caption>') > 0 && h.indexOf('제안금리') < 0);
  assert.ok(/<th scope="col">구분<\/th><th scope="col">금액<\/th>/.test(h) && h.indexOf('1년') < 0 && h.indexOf('4년') < 0);
  assert.ok(/<tfoot><tr class="tb-total"><th scope="row">합계\(약정 기간 총액\)<\/th><td class="sum"><output id="ts-sh-3-total"[^>]*>1,212.50<\/output><\/td><td><\/td><\/tr><\/tfoot>/.test(h), '합계 행 = 서버 total');
  assert.ok(/data-act="sh-row-del" data-sid="3" data-row="0"/.test(h), '행 끝 삭제 단추');
  const dr = biz(cst({ sheet_kind: 'AMOUNT', sheets: AMT_SETS }), { stUi: ui({ sh: { BIZ_COMMITTEE: { d: { 3: { name: '출연금', rows: [{ kind: 'a', amount: '10' }, { kind: 'b', amount: '2.5' }] } } } } }) });
  assert.ok(/id="ts-sh-3-total"[^>]*>12.50<\/output>/.test(dr), '고치는 중이면 초안 합계');
  const ez = biz(cst({ sheet_kind: 'AMOUNT', sheets: [{ set_no: 4, set_name: 'x', rows: [] }] }));
  assert.ok(/id="ts-sh-4-total" class="is-none"[^>]*>—<\/output>/.test(ez), '값이 없으면 —');
  assert.ok(h.indexOf('출연금 금액 승인안') > 0 && /placeholder="예: 협력사업비"/.test(h) && /<label for="ts-sh-3-nm">항목<\/label>/.test(h));
  assert.ok(/data-act="sh-name-edit" data-sid="3"/.test(h) && /id="ts-sh-3-name" hidden/.test(h));
  assert.ok(/id="ts-sh-3-r0-amount" data-sid="3" data-sh="amount" data-row="0" inputmode="decimal" maxlength="13" aria-label="1번째 줄 금액" value="1212.50">/.test(h));
  assert.ok(h.indexOf('남긴 메모가 없습니다.') > 0 && h.indexOf('sh-memo-tg') < 0);
  const e = biz(cst({ sheet_kind: 'AMOUNT' }));
  assert.ok(e.indexOf('아직 만든 금액 승인안이 없습니다.') > 0 && e.indexOf('만든 승인안 없음') > 0 && e.indexOf('class="ts-rsets"') < 0);
  // 빈 상태: [항목 추가]는 .ts-empty 상자 안, 방법 안내 문장 없음(사용자 12-06, design 5절)
  assert.ok(/<div class="ts-empty"><p>아직 만든 금액 승인안이 없습니다\.<\/p><button type="button" data-act="sh-add">.*항목 추가<\/button><\/div>/.test(e) && e.indexOf('[항목 추가]를 누르세요') < 0);
  assert.ok(h.indexOf('<div class="ts-acts"><button type="button" data-act="sh-add">') > 0, '항목이 있으면 [항목 추가]는 목록 밑 그대로');
  const er = biz(cst({ sheet_kind: 'AMOUNT', can_edit: false }));
  assert.ok(/<div class="ts-empty"><p>아직 만든 금액 승인안이 없습니다\.<\/p><\/div>/.test(er) && er.indexOf('sh-add') < 0, '보기만은 단추 없음');
});

test('보기만(can_edit 거짓): 입력칸·쓰기 단추 없이 글자로, 금리는 둘째 자리까지·금액은 쉼표, 메모는 보인다', function () {
  const r = fin(cst({ can_edit: false, sheets: RATE_SETS }));
  ['data-act="sh-add"', 'data-act="sh-del"', 'data-act="sh-save"', 'data-act="sh-row', 'data-act="sh-memo"', '<textarea', 'id="ts-sh-1-nm"'].forEach(function (x) { assert.ok(r.indexOf(x) < 0, x); });
  assert.ok(/<td class="ro-num">2.15%<\/td><td class="ro-num">\+0.50%<\/td><td class="sum"><output id="ts-sh-1-r0-sum" aria-label="1번째 줄 제안금리">2.65%<\/output><\/td><td class="ro-memo">기존 유지<\/td>/.test(r));
  assert.ok(/<td class="ro-num">-0.10%<\/td>/.test(r));
  assert.ok(r.indexOf('<p class="ts-memo-t">최신</p>') > 0);
  const b = biz(cst({ can_edit: false, sheet_kind: 'AMOUNT', sheets: AMT_SETS }));
  assert.ok(/<td>협력사업비<\/td><td class="ro-num">1,212.50<\/td><\/tr>/.test(b), '구분·금액 두 칸');
  assert.ok(/<tfoot><tr class="tb-total"><th scope="row">합계\(약정 기간 총액\)<\/th><td class="sum"><output id="ts-sh-3-total"[^>]*>1,212.50<\/output><\/td><\/tr><\/tfoot>/.test(b), '보기만은 합계 행에 빈 칸 없음');
});

test('J(security 12-05): 이름·구분·비고·메모·작성자는 esc 뒤에 넣고, 메모 줄바꿈은 <br> 없이 pre-wrap, innerHTML·confirm() 없음', function () {
  const bad = [{ set_no: 7, rev: 1, set_name: '<img src=x onerror=alert(1)>', rows: [{ row_no: 1, kind: '"><b>k</b>', base_rate: '1', add_rate: '1', note: '<i>n</i>' }],
    memo_count: 1, memos: [{ memo_no: 1, text: '<script>a</script>\n둘째 줄', by_name: '<u>김</u>', at: '2026-12-05T00:00:00Z' }], by_name: '<u>김</u>', saved_at: 'x' }];
  [fin(cst({ sheets: bad })), fin(cst({ sheets: bad, can_edit: false }))].forEach(function (h, k) {
    ['<img', '<script', '<u>', '<b>k', '<i>n'].forEach(function (x) { assert.ok(h.indexOf(x) < 0, x + ' ' + k); });
    assert.ok(h.indexOf('<p class="ts-memo-t">&lt;script&gt;a&lt;/script&gt;\n둘째 줄</p>') > 0, '메모는 esc 뒤 줄바꿈 그대로 ' + k);
    assert.ok(h.indexOf('&lt;img src=x onerror=alert(1)&gt; 금리 승인안') > 0, k);
  });
  const css = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(/\.ts-memo-t \{[^}]*white-space:pre-wrap/.test(css), '메모 글은 pre-wrap');
  const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'preptask.js'), 'utf8');
  const blk = SRC.slice(SRC.indexOf('pt.sheetSecHtml = function'), SRC.indexOf('pt.stageBodyHtml = function'));
  assert.ok(blk.length > 500 && blk.indexOf('<br') < 0 && blk.indexOf('innerHTML') < 0);
  const P = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');
  const wb = P.slice(P.indexOf('function shUi(key)'), P.indexOf('function openNextAsk() {'));
  assert.ok(wb.length > 500 && wb.indexOf('innerHTML') < 0 && !/[^.]confirm\(/.test(wb), 'innerHTML·confirm() 없음(dlg.confirm만)');
});

test('초안: 고친 값이 서버 값을 이기고 저장 안 한 변경 표시, 새 항목 2-2, 오류 칸 표시, 보기만은 초안 무시', function () {
  const d = { d: { '1': { name: 'MMDA', rows: [{ kind: '1억 미만', base_rate: '2.15', add_rate: '0.6', note: '기존 유지' }] }, n1: { name: '', rows: [pt.sheetEmptyRow('RATE')] } }, order: ['n1'], seq: 1 };
  const h = fin(cst({ sheets: RATE_SETS }), { stUi: ui({ sh: { FIN_COMMITTEE: d }, err: { FIN_COMMITTEE: { op: 'sheet:1', text: 'E1', field: 'add_rate', row: 1 } } }) });
  assert.ok(/<output id="ts-sh-1-r0-sum" aria-label="1번째 줄 제안금리">2.75%<\/output>/.test(h) && h.indexOf('id="ts-sh-1-r1-kind"') < 0);
  assert.ok(/id="ts-sh-1-r0-add_rate"[^>]*value="\+0.6%"/.test(h), '초안은 적은 자릿수 그대로 + %');
  assert.ok(/<span class="st is-dirty" id="ts-sh-1-st" aria-live="polite">변경사항 있음<\/span>/.test(h));
  assert.ok(/id="ts-sh-1-r0-add_rate"[^>]*aria-invalid="true" aria-describedby="ts-sh-1-err">/.test(h) && h.indexOf('<p class="ts-rt-err" id="ts-sh-1-err" role="alert">E1</p>') > 0);
  assert.ok(/<span class="ts-rset-n">2-2<\/span><span class="ts-rset-t is-blank">상품 명을 적으세요<\/span>/.test(h) && h.indexOf('저장한 뒤에 메모를 남길 수 있습니다.') > 0);
  assert.ok(/data-act="sh-del" data-sid="n1" aria-label="2-2 이름 없는 금리 승인안 항목 삭제">/.test(h));
  const ro = fin(cst({ sheets: RATE_SETS, can_edit: false }), { stUi: ui({ sh: { FIN_COMMITTEE: d } }) });
  assert.ok(ro.indexOf('<span class="ts-rset-n">2-2</span>') < 0 && ro.indexOf('>2.65%</output>') > 0);
  const same = fin(cst({ sheets: RATE_SETS }), { stUi: ui({ sh: { FIN_COMMITTEE: { d: { '1': pt.sheetDraftOf('RATE', RATE_SETS[0]) }, order: [], seq: 0 } } }) });
  assert.ok(/<span class="st" id="ts-sh-1-st"/.test(same), '서버 값과 같으면 변경 없음');
  const add = fin(cst(), { stUi: ui({ err: { FIN_COMMITTEE: { op: 'sh-add', text: G.sh.setsMax } } }) });
  assert.ok(/data-act="sh-add" aria-describedby="ts-sh-add-err">/.test(add) && add.indexOf('id="ts-sh-add-err" role="alert"') > 0);
});

test('구획 1 [달력]: 위원회만·미정이면 꺼짐 / 미정 저장이면 2·3·4가 열리고, 구획 1이 안 끝난 것은 완료 조건 목록이 알린다(안내 문장 없음, 사용자 12-06)', function () {
  const u = fin(cst({ sections: { date: false, sheet: false }, meeting: { date: null, tbd: true, rev: 1 } }));
  assert.ok(/id="ts-st-cal" data-act="stage-cal" aria-label="금리승인 개최일자 달력 열기" disabled>/.test(u));
  assert.ok(u.indexOf('id="ts-acc-h-sheet"') > 0 && u.indexOf('남은 구획') < 0 && u.indexOf('이 구획은 끝나지 않습니다') < 0 && u.indexOf('class="ts-note ts-next"') < 0);   // 구획 1 다음 구획 안내 문장(.ts-note.ts-next)만 본다 — 쪽 넘김 [다음] 단추(data-act="ts-next")는 본문 끝에 늘 있다
  assert.ok(u.indexOf('<li class="is-open">' + pt.CK_OPEN_SVG + '<span class="ts-chk-l">1 개최일자</span><span class="ts-chk-t">미정<') > 0);
});

test('승인안 [저장] 강조(사용자 12-06): 저장값과 다를 때만 is-unsaved + 상태 글자, 새 항목도, 저장 중에도 모양 유지', function () {
  const d = { d: { '1': { name: 'MMDA', rows: [{ kind: '1억 미만', base_rate: '2.15', add_rate: '0.6', note: '기존 유지' }] }, n1: { name: '', rows: [pt.sheetEmptyRow('RATE')] } }, order: ['n1'], seq: 1 };
  const h = fin(cst({ sheets: RATE_SETS }), { stUi: ui({ sh: { FIN_COMMITTEE: d } }) });
  assert.ok(/<span class="st is-dirty" id="ts-sh-1-st" aria-live="polite">변경사항 있음<\/span><button type="button" class="is-unsaved" data-act="sh-save" data-sid="1" aria-label="2-1 MMDA 금리 승인안 저장" aria-describedby="ts-sh-1-st">저장</.test(h));
  assert.ok(/<button type="button" class="is-unsaved" data-act="sh-save" data-sid="n1"/.test(h), '새 항목은 저장 전이라 강조');
  const same = fin(cst({ sheets: RATE_SETS }), { stUi: ui({ sh: { FIN_COMMITTEE: { d: { '1': pt.sheetDraftOf('RATE', RATE_SETS[0]) }, order: [], seq: 0 } } }) });
  assert.ok(same.indexOf('is-unsaved') < 0, '서버 값과 같으면 강조 없음');
  const busy = fin(cst({ sheets: RATE_SETS }), { stUi: ui({ sh: { FIN_COMMITTEE: d }, busy: { FIN_COMMITTEE: 'sheet:1' } }) });
  assert.ok(/class="is-unsaved" data-act="sh-save" data-sid="1"[^>]*aria-disabled="true"/.test(busy), '저장 중: 아직 저장 전이라 강조 유지(CSS가 .55로 흐리게)');
  assert.ok(fin(cst({ sheets: RATE_SETS, can_edit: false }), { stUi: ui({ sh: { FIN_COMMITTEE: d } }) }).indexOf('is-unsaved') < 0, '보기만은 없음');
});

test('오류 문구·확인 필요 막힘·[다음] 창 남은 구획 이름(위원회 4구획)', function () {
  const t = pt.stageErrText;
  // 승인안 400(design 12-05 P2-2): 서버 message는 쓰지 않고 detail.field·row로 화면 문구를 만든다, 못 고르면 기본 문구
  const CM = { kind: 'COMMITTEE', sk: 'RATE' }, CA = { kind: 'COMMITTEE', sk: 'AMOUNT' };
  assert.strictEqual(t('sheet', 400, 'BAD_VALUE', { message: '서버 문장', field: 'add_rate', row: 2 }, CM),
    '금리 승인안을 저장하지 못했습니다. 2번째 줄 가산금리(B)는 숫자만 적으세요(예: 0.25, -0.10). 소수 둘째 자리까지, -99.99~99.99입니다.');
  assert.strictEqual(t('sheet', 400, 'BAD_VALUE', { message: '서버 문장', field: 'amount', row: 1 }, CA), G.sh.fail('AMOUNT') + G.sh.badAmt(1, '금액'));
  assert.strictEqual(t('sheet', 400, 'BAD_VALUE', { message: '서버 문장', field: 'amount', row: 1 }), G.sh.fail('AMOUNT') + G.sh.badAmt(1, '금액'), '칸 이름으로 종류를 안다');
  assert.strictEqual(t('sheet', 400, 'BAD_VALUE', { message: '서버 문장', field: 'rows' }, CA), '금액 승인안을 저장하지 못했습니다. ' + G.sh.rowsMax);
  ['set_name', 'kind', 'note', 'zz'].forEach(function (f) { assert.strictEqual(t('sheet', 400, 'BAD_VALUE', { message: '서버 문장', field: f, row: 1 }, CM), G.err.sheetBad, f); });
  assert.strictEqual(t('sheet', 400, 'BAD_VALUE', { message: '서버 문장', field: 'base_rate', row: 0 }, CM), G.err.sheetBad, '줄 번호 없으면 기본');
  assert.strictEqual(t('sheet', 400, 'BAD_VALUE', {}), G.err.sheetBad);
  assert.strictEqual(t('memo', 400, 'BAD_VALUE', { message: '서버 문장', field: 'text' }, CM), G.err.memoBad);
  assert.strictEqual(t('result', 400, 'BAD_VALUE', { message: 'x' }), G.err.agenda, '결과 등록 문구는 그대로');
  assert.strictEqual(t('memo', 422, 'PII_DETECTED', {}), G.err.piiSheet);
  assert.strictEqual(t('sheet', 413, '', null), G.err.tooLongSheet);
  // [저장]에서 난 STALE_SHEET·SHEET_NOT_FOUND는 초안을 버린다는 것을 말한다(qa 12-05 P3-1), 삭제·메모는 그대로
  assert.strictEqual(t('sheet', 409, 'STALE_SHEET', {}), G.err.staleSheetSave);
  assert.ok(G.err.staleSheetSave.indexOf('적고 있던 값은 지워졌습니다') > 0 && G.err.sheetGoneSave.indexOf('적고 있던 값은 지워졌습니다') > 0);
  assert.strictEqual(t('sheet', 404, 'SHEET_NOT_FOUND', {}), G.err.sheetGoneSave);
  assert.strictEqual(t('sheetDel', 409, 'STALE_SHEET', {}), G.err.staleSheet);
  assert.strictEqual(t('sheet', 409, 'TOO_MANY_SHEETS', {}), G.err.tooManySheets);
  assert.strictEqual(t('sheet', 409, 'PLAN_REQUIRED', {}, CM), '항목을 만들지 못했습니다. 개최일자가 저장돼 있지 않습니다. 1 개최일자에서 날짜나 미정을 저장하세요.', '개최일자 저장 전 승인안 생성(서버 12-05)');
  assert.strictEqual(t('memo', 409, 'TOO_MANY_MEMOS', {}), G.err.tooManyMemos);
  assert.strictEqual(t('sheetDel', 404, 'SHEET_NOT_FOUND', {}), G.err.sheetGone);
  assert.strictEqual(t('hold', 409, 'SHEETS_EXIST', {}), G.block.SHEETS_EXIST);
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['date', 'sheet'] }), '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 1 개최일자, 2 승인안.');
  // 구획 이름은 종류별(design 12-05 P3-1)
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['date', 'sheet'] }, CM), '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 1 개최일자, 2 금리 승인안.');
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['sheet'] }, CA), '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 2 금액 승인(안).');
  // 위원회 결과 등록에는 날짜 칸이 없다(design 12-05 P2-1) — 이사회는 그대로
  const md = '개최일자를 먼저 적어야 결과를 등록할 수 있습니다. 1 개최일자에서 날짜를 저장하세요.';
  assert.strictEqual(t('result', 400, 'MEETING_DATE_REQUIRED', {}, CM), md);
  assert.strictEqual(t('date', 409, 'RESULT_SET', {}, CA), md);
  assert.strictEqual(t('result', 400, 'MEETING_DATE_REQUIRED', {}, { kind: 'BOARD', sk: '' }), G.err.meetDate);
  assert.strictEqual(t('date', 409, 'RESULT_SET', {}, { kind: 'BOARD', sk: '' }), G.err.resultSet);
  const v = { state_cd: 'IN_PROGRESS' };
  assert.strictEqual(pt.holdLocks('COMMITTEE', { hold_cd: 'TARGET', sheets: [{ set_no: 1 }] }, v).UNKNOWN, G.noUnknown);
  assert.strictEqual(pt.holdLocks('COMMITTEE', { hold_cd: 'TARGET', block_non_target: 'SHEETS_EXIST' }, v).NON_TARGET, G.block.SHEETS_EXIST);
  // [다음] 창(사용자 12-06): 위원회는 '아직 끝나지 않은 곳' 목록 — 구획 번호·이름 + 무엇이 비었는지
  const f = pt.nextAskHtml(idxOf('FIN_COMMITTEE'), { view: view({ FIN_COMMITTEE: cst() }), row: row() });
  assert.ok(f.indexOf('<span class="ts-chk-l">2 금리 승인안</span><span class="ts-chk-t">만든 승인안이 없습니다. [항목 추가]로 상품마다 하나씩 만드세요.</span>') > 0 && f.indexOf('1 개최일자') < 0 && f.indexOf('아직 끝내지 않은 구획:') < 0);
  const b = pt.nextAskHtml(idxOf('BIZ_COMMITTEE'), { view: view({ BIZ_COMMITTEE: cst({ sheet_kind: 'AMOUNT', sections: { date: false, sheet: false }, meeting: { date: null, tbd: true, rev: 1 } }) }), row: row() });
  assert.ok(b.indexOf('<span class="ts-chk-l">1 개최일자</span>') > 0 && b.indexOf('<span class="ts-chk-l">2 금액 승인(안)</span><span class="ts-chk-t">만든 승인안이 없습니다. [항목 추가]로 항목마다 하나씩 만드세요.</span>') > 0);
  assert.ok(b.indexOf('1 개최일자') < b.indexOf('2 금액 승인(안)'), '구획 번호 순');
  assert.ok(pt.T.cond.stageCommittee.indexOf('2 승인안') > 0 && pt.T.cond.stageCommittee.indexOf('결과 등록') < 0);
});

test('배선(정적): 승인안 끝점·버튼 id·핸들러, 결과 등록은 날짜를 보내지 않는다, 화면 상태에 초안 자리', function () {
  const P = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
  assert.ok(P.indexOf("+ '/sheets'") > 0 && /'\/delete'/.test(P) && /'\/memos'/.test(P));
  ["ui('prep_detail', 'sheet_save')", "ui('prep_detail', 'sheet_del')", "ui('prep_detail', 'sheet_memo_add')"].forEach(function (x) { assert.ok(P.indexOf(x) > 0, x); });
  ["case 'stage-cal':", "case 'sh-add':", "case 'sh-del':", "case 'sh-row-add':", "case 'sh-row-del':", "case 'sh-save':", "case 'sh-memo':", "case 'sh-memo-tg':"].forEach(function (c) { assert.ok(P.indexOf(c) > 0, c); });
  assert.ok(/getAttribute\('data-sh'\)/.test(P) && /showPicker/.test(P));
  const rs = P.slice(P.indexOf('function onStageResult(clear) {'), P.indexOf('function onStageDoneGo() {'));
  assert.ok(rs.length > 200 && !/meeting_date|plan_base_rev|ts-cm-date/.test(rs));
  const fs0 = P.slice(P.indexOf('function freshSt()'), P.indexOf('function freshState()'));
  assert.ok(/sh: \{\}/.test(fs0) && /memo: \{\}/.test(fs0));
});

// qa 12-05 P2-1: 초안을 만든 뒤 남이 저장하고 내 화면이 목록을 다시 받아도(set.rev 3), [저장]의 base_rev는 초안이 처음 본 rev(2) — 서버가 409 STALE_SHEET로 막는다
test('승인안 [저장] base_rev: 초안이 있으면 초안을 만든 시점의 rev, 없으면 지금 목록의 rev', function () {
  const P = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
  const a = P.indexOf('function shUi(key) {'), b = P.indexOf('function onSheetDel(t) {');
  assert.ok(a > 0 && b > a);
  const make = function () {
    const S = { selected: 'B1', st: { busy: {}, err: {}, open: {}, sh: {}, memo: {} } }, calls = [];
    const n = { pt: pt, s: pt.STEPS[idxOf('FIN_COMMITTEE')], kind: 'COMMITTEE', meet: '금리승인', st: cst({ sheets: JSON.parse(JSON.stringify(RATE_SETS)) }) };
    const fns = new Function('S', 'stageNow', 'str', 'el', 'document', 'paintCase', 'base', 'stageCall', 'ui',
      P.slice(a, b) + '\nreturn { onSheetInput: onSheetInput, onSheetSave: onSheetSave, shDrop: shDrop };')(
      S, function () { return n; }, function (v) { return v == null ? '' : String(v); }, function () { return null; }, { querySelector: function () { return null; } },
      function () {}, function (id) { return '/api/prep/' + id; },
      function (op, key, method, url, body, via, o) { calls.push({ op: op, method: method, url: url, body: body, o: o }); }, function (s, btn) { return { s: s, btn: btn }; });
    const tgt = function (attrs, value) { return { value: value, getAttribute: function (k) { return Object.prototype.hasOwnProperty.call(attrs, k) ? attrs[k] : null; }, removeAttribute: function () {} }; };
    return { S: S, n: n, calls: calls, f: fns, tgt: tgt };
  };
  // 초안 있음: 고친 뒤 목록이 rev 3으로 바뀌어도 base_rev 2
  const h = make();
  h.f.onSheetInput(h.tgt({ 'data-sid': '1', 'data-sh': 'set_name' }, 'MMDA 신규'));
  assert.strictEqual(h.S.st.sh.FIN_COMMITTEE.rv['1'], 2, '초안이 처음 본 rev');
  h.n.st = cst({ sheets: [Object.assign({}, JSON.parse(JSON.stringify(RATE_SETS[0])), { rev: 3 })] });   // 다른 담당자가 저장 → 내 화면이 목록을 다시 받음
  h.f.onSheetSave(h.tgt({ 'data-sid': '1' }));
  assert.strictEqual(h.calls.length, 1);
  assert.strictEqual(h.calls[0].method, 'PUT');
  assert.strictEqual(h.calls[0].body.base_rev, 2, '새 목록의 rev(3)가 아니라 초안의 rev');
  assert.strictEqual(h.calls[0].body.set_name, 'MMDA 신규');
  // 저장·초안 폐기 뒤에는 rev 기억도 지운다
  h.f.shDrop('FIN_COMMITTEE', '1');
  assert.ok(!('1' in h.S.st.sh.FIN_COMMITTEE.rv) && !('1' in h.S.st.sh.FIN_COMMITTEE.d));
  // 초안 없음: 지금 목록의 rev
  const k = make();
  k.n.st = cst({ sheets: [Object.assign({}, JSON.parse(JSON.stringify(RATE_SETS[0])), { rev: 5 })] });
  k.f.onSheetSave(k.tgt({ 'data-sid': '1' }));
  assert.strictEqual(k.calls.length, 1);
  assert.strictEqual(k.calls[0].body.base_rev, 5);
  // 옛 모양 초안(rv 없음)도 지금 목록의 rev로 — 깨지지 않는다
  const m = make();
  m.S.st.sh.FIN_COMMITTEE = { d: { '1': pt.sheetDraftOf('RATE', RATE_SETS[0]) }, order: [], seq: 0 };
  m.f.onSheetSave(m.tgt({ 'data-sid': '1' }));
  assert.strictEqual(m.calls[0].body.base_rev, 2);
});

// ── 담당자 메모 확인(사용자 12-06, planner 2026-12-06_0008 4절) ─────────────────
test('담당자 메모 배치(사용자 12-06 오후): 이름 → 표 → [행 추가]·[저장] 줄 → 메모(제목·상시 안내·최신·이전·입력), 보기만은 안내 없이 표 아래', function () {
  const h = fin(cst({ sheets: RATE_SETS }));
  const sec = h.slice(h.indexOf('<section class="ts-rset" id="ts-sh-1"'), h.indexOf('</section>', h.indexOf('id="ts-sh-1"')));
  const at = function (x) { const i = sec.indexOf(x); assert.ok(i > 0, x); return i; };
  const order = [at('id="ts-sh-1-h"'), at('id="ts-sh-1-nm"'), at('<table class="ts-rt"'), at('data-act="sh-save"'), at('<p class="ts-memo-h">담당자 메모</p>'),
    at('<span class="ts-tip-b" id="ts-sh-1-mg" role="tooltip">담당자 메모는 이 항목에 대한 지시 사항입니다. 값을 고치기 전에 최신 메모를 확인하세요.</span>'),
    at('<p class="ts-memo-t">최신</p>'), at('data-act="sh-memo-tg"'), at('id="ts-sh-1-memo"')];
  order.forEach(function (v, i) { if (i) assert.ok(order[i - 1] < v, '순서 ' + i); });
  const r = fin(cst({ can_edit: false, sheets: RATE_SETS }));
  assert.ok(r.indexOf('ts-memo-guide') < 0 && r.indexOf('ts-tip') < 0, '보기만은 안내·(i) 없음');
  assert.ok(r.indexOf('<p class="ts-memo-t">최신</p>') > r.indexOf('<table class="ts-rt is-ro"'), '보기만도 메모가 표 아래');
  assert.ok(r.indexOf('id="ts-sh-1-memo"') < 0 && r.indexOf('data-act="sh-memo"') < 0, 'can_memo 없으면 can_edit를 따른다 — 입력 없음');
  const nw = fin(cst(), { stUi: ui({ sh: { FIN_COMMITTEE: { d: { n1: { name: '', rows: [pt.sheetEmptyRow('RATE')] } }, order: ['n1'], seq: 1 } } }) });
  assert.ok(nw.indexOf('저장한 뒤에 메모를 남길 수 있습니다.') > nw.indexOf('id="ts-sh-n1-nm"') && nw.indexOf('ts-memo-guide') < 0, '새 항목은 안내 대신 저장 뒤 메모 안내');
  const css = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(/\.ts-memo \{[^}]*border-top:1px dashed/.test(css) && /\.ts-tip-b \{/.test(css));
});

test('설명 (i) 말풍선(사용자 12-06): 상시 안내 문장 없이 제목 옆 단추, aria-expanded·aria-describedby·role=tooltip, 위원회 화면 본문에 안내 문장이 따로 없음', function () {
  const h = fin(cst({ sheets: RATE_SETS }));
  const hd = h.slice(h.indexOf('<div class="ts-memo-hd">'), h.indexOf('</div>', h.indexOf('<div class="ts-memo-hd">')));
  assert.ok(/<p class="ts-memo-h">담당자 메모<\/p><span class="ts-tip-w"><button type="button" class="ts-tip" data-act="tip" aria-expanded="false" aria-describedby="ts-sh-1-mg" aria-label="1-1 MMDA 금리 승인안 담당자 메모 설명">/.test(hd) || /<p class="ts-memo-h">담당자 메모<\/p><span class="ts-tip-w"><button type="button" class="ts-tip" data-act="tip" aria-expanded="false" aria-describedby="ts-sh-1-mg" aria-label="[^"]+ 담당자 메모 설명">/.test(hd));
  assert.ok(hd.indexOf('role="tooltip"') > 0 && h.indexOf('<p class="ts-memo-guide"') < 0);
  assert.strictEqual(pt.tipHtml('x"y', '<b>&', '설명'), '<span class="ts-tip-w"><button type="button" class="ts-tip" data-act="tip" aria-expanded="false" aria-describedby="x&quot;y" aria-label="설명"><span aria-hidden="true">i</span></button><span class="ts-tip-b" id="x&quot;y" role="tooltip">&lt;b&gt;&amp;</span></span>', 'esc');
  const css = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(/\.ts-tip:focus-visible \+ \.ts-tip-b/.test(css) && /\.ts-tip\[aria-expanded="true"\] \+ \.ts-tip-b/.test(css) && /\.ts-tip-w:hover \.ts-tip-b/.test(css) && /\.ts-tip-w\.is-off/.test(css));
  const P = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');
  assert.ok(P.indexOf("case 'tip': onTipClick(t); return;") > 0 && /e\.key !== 'Escape'\) return;\n    const w = e\.target/.test(P.replace(/\r\n/g, '\n')) && P.indexOf("r.addEventListener('keydown', onTipKey)") > 0);
});

test('[다음] 창 줄 이름표(사용자 12-06): 날짜 줄은 구획 번호·이름, 승인안 줄은 2-n 이름(빈 이름은 이름 없는 …), 접힌 구획의 날짜 변경도 prep이 초안 판정으로 넘김', function () {
  const P = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');
  const f = P.slice(P.indexOf('function dateDirtyNow() {'), P.indexOf('function syncDateDirty() {'));
  assert.ok(f.indexOf('S.st.dateDirty[n.s.cd]') > 0 && f.indexOf('if (!d || (!t && !rate)) return') > 0, '칸이 없을 때(구획 접힘) 초안 판정으로 — 금리 승인은 미정 체크가 없어 날짜 칸만 본다');
});

test('팀장 메모(사용자 12-06): can_memo가 참이면 can_edit 거짓이어도 메모 입력·[메모 등록]만, 표·저장·항목 삭제는 읽기 전용 / can_memo 거짓이면 can_edit여도 입력 없음', function () {
  const m = fin(cst({ can_edit: false, can_memo: true, sheets: RATE_SETS }));
  assert.ok(m.indexOf('id="ts-sh-1-memo"') > 0 && /data-act="sh-memo" data-sid="1"[^>]*>메모 등록</.test(m));
  assert.ok(m.indexOf('<table class="ts-rt is-ro"') > 0 && m.indexOf('data-act="sh-save"') < 0 && m.indexOf('data-act="sh-del"') < 0 && m.indexOf('data-act="sh-row-add"') < 0 && m.indexOf('data-act="sh-add"') < 0);
  assert.ok(m.indexOf('ts-memo-guide') < 0 && m.indexOf('메모는 팀장도') < 0, '보조 문구·상시 안내 없음');
  const n = fin(cst({ can_edit: true, can_memo: false, sheets: RATE_SETS }));
  assert.ok(n.indexOf('id="ts-sh-1-memo"') < 0 && n.indexOf('data-act="sh-save"') > 0);
  const e = fin(cst({ can_edit: false, can_memo: true, sheets: [Object.assign({}, RATE_SETS[0], { memos: [{ memo_no: 1, text: '<b>x</b>\n둘째', by_name: '김', at: '2026-12-05T05:20:00Z' }], memo_count: 1 })] }));
  assert.ok(e.indexOf('<p class="ts-memo-t">&lt;b&gt;x&lt;/b&gt;\n둘째</p>') > 0, 'esc 뒤 줄바꿈 그대로(pre-wrap)');
});

test('새 메모 확인 창 글: 최신부터·작성자, 한국 시각·본문, n개, 10개 넘으면 나머지 안내, max는 서버 값(글자 그대로 — 창이 textContent로 넣는다)', function () {
  const det = { code: 'MEMO_UNSEEN', max_memo_no: 9, memos: [
    { memo_no: 4, text: '가산금리 0.10 올림', by_name: '박팀장', at: '2026-12-06T05:20:00Z' },
    { memo_no: 7, text: '<b>둘째</b>\r\n줄', by_name: '최부장', at: '2026-12-06T06:00:00Z' }] };
  const info = pt.memoUnseen(det);
  assert.deepStrictEqual(info.memos.map(function (m) { return m.memo_no; }), [7, 4]);
  assert.strictEqual(info.max, 9);
  assert.strictEqual(pt.memoUnseen({ memos: [{ memo_no: 5 }] }).max, 5, 'max_memo_no가 없으면 받은 메모 중 최대');
  assert.strictEqual(pt.memoUnseenText(info), '이 화면을 연 뒤 다른 담당자가 메모 2개를 남겼습니다.\n\n최부장, 2026-12-06 15:00\n<b>둘째</b>\n줄\n\n박팀장, 2026-12-06 14:20\n가산금리 0.10 올림');
  const many = []; for (let i = 1; i <= 12; i += 1) many.push({ memo_no: i, text: 't' + i, by_name: 'a', at: '' });
  const tx = pt.memoUnseenText(pt.memoUnseen({ memos: many, max_memo_no: 12 }));
  assert.ok(tx.indexOf('메모 12개를') > 0 && tx.indexOf('\nt12') > 0 && tx.indexOf('\nt3') > 0 && tx.indexOf('\nt2\n') < 0 && /그 밖의 메모 2개는 항목의 이전 메모에서 볼 수 있습니다\.$/.test(tx));
  assert.strictEqual(pt.memoMax(RATE_SETS[0]), 2);
  assert.strictEqual(pt.memoMax({ memos: [] }), 0);
  assert.strictEqual(G.sh.unseenTitle, '저장하기 전에 새 메모를 확인하세요');
  assert.strictEqual(G.sh.unseenTitleDel, '삭제하기 전에 새 메모를 확인하세요');
  assert.strictEqual(G.sh.unseenGo, '확인했습니다, 저장');
  assert.strictEqual(G.sh.unseenGoDel, '확인했습니다, 삭제');
});

function memoHarness() {
  const P = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
  const a = P.indexOf('function shUi(key) {'), b = P.indexOf('function onSheetMemo(t) {');
  assert.ok(a > 0 && b > a);
  const S = { selected: 'B1', refocus: '', st: { busy: {}, err: {}, open: {}, sh: {}, memo: {} } }, calls = [], asks = [], answers = [], refreshed = [], els = {};
  const n = { pt: pt, s: pt.STEPS[idxOf('FIN_COMMITTEE')], kind: 'COMMITTEE', meet: '금리승인', st: cst({ sheets: JSON.parse(JSON.stringify(RATE_SETS)) }) };
  const root = { dlg: { confirm: function (o) { asks.push(o); return Promise.resolve(answers.shift() === true); } } };
  const fns = new Function('S', 'stageNow', 'str', 'el', 'document', 'paintCase', 'base', 'stageCall', 'ui', 'root', 'refreshStages',
    P.slice(a, b) + '\nreturn { onSheetInput: onSheetInput, onSheetAdd: onSheetAdd, onSheetNameEdit: onSheetNameEdit, onSheetSave: onSheetSave, onSheetDel: onSheetDel, shSeenSync: shSeenSync };')(
    S, function () { return n; }, function (v) { return v == null ? '' : String(v); }, function (id) { return els[id] || null; }, { querySelector: function () { return null; } },
    function () {}, function (id) { return '/api/prep/' + id; },
    function (op, key, method, url, body, via, o) { calls.push({ op: op, method: method, url: url, body: JSON.parse(JSON.stringify(body)), o: o }); },
    function (s, btn) { return { s: s, btn: btn }; }, root, function (id) { refreshed.push(id); });
  const tgt = function (attrs, value) { return { value: value, getAttribute: function (k) { return Object.prototype.hasOwnProperty.call(attrs, k) ? attrs[k] : null; }, removeAttribute: function () {} }; };
  return { S: S, n: n, calls: calls, asks: asks, answers: answers, refreshed: refreshed, f: fns, tgt: tgt, els: els };
}
const tick = function () { return new Promise(function (r) { setImmediate(r); }); };
const NEW_MEMO = { code: 'MEMO_UNSEEN', max_memo_no: 3, memos: [{ memo_no: 3, text: '가산금리 0.10 올림', by_name: '박팀장', at: '2026-12-06T05:20:00Z' }] };

test('금액 승인안 새 항목에 금액승인(안)을 채우고 저장 본문에도 넣는다', function () {
  const h = memoHarness();
  h.n.s = pt.STEPS[idxOf('BIZ_COMMITTEE')];
  h.n.st = cst({ sheet_kind: 'AMOUNT', sheets: [] });
  h.f.onSheetAdd();
  const draft = h.S.st.sh.BIZ_COMMITTEE.d.n1;
  assert.strictEqual(draft.name, '금액승인(안)');
  assert.strictEqual(pt.sheetTitle('AMOUNT', draft.name).text, '금액승인(안)');
  assert.strictEqual(h.S.refocus, '#ts-sh-n1-r0-kind');
  const defaultView = biz(h.n.st, { stUi: h.S.st });
  assert.ok(/id="ts-sh-n1-name" hidden/.test(defaultView));
  h.f.onSheetSave(h.tgt({ 'data-sid': 'n1' }));
  assert.strictEqual(h.calls[0].body.set_name, '금액승인(안)');

  h.f.onSheetNameEdit(h.tgt({ 'data-sid': 'n1' }));
  assert.strictEqual(h.S.refocus, '#ts-sh-n1-nm');
  h.f.onSheetInput(h.tgt({ 'data-sid': 'n1', 'data-sh': 'set_name' }, '협력사업비'));
  const editView = biz(h.n.st, { stUi: h.S.st });
  assert.ok(/id="ts-sh-n1-name">/.test(editView) && /value="협력사업비"/.test(editView));
  h.f.onSheetSave(h.tgt({ 'data-sid': 'n1' }));
  assert.strictEqual(h.calls[1].body.set_name, '협력사업비');
  h.calls[1].o.done();
  assert.strictEqual(h.S.st.sh.BIZ_COMMITTEE.editName, undefined);
  const rate = memoHarness();
  rate.f.onSheetAdd();
  assert.strictEqual(rate.S.st.sh.FIN_COMMITTEE.d.n1.name, '');
  assert.strictEqual(rate.S.refocus, '[data-act="sh-name-edit"][data-sid="n1"]');
});

test('금액 칸을 고치면 합계 행이 바로 초안 합으로 바뀐다', function () {
  const h = memoHarness();
  h.n.s = pt.STEPS[idxOf('BIZ_COMMITTEE')];
  h.n.st = cst({ sheet_kind: 'AMOUNT', sheets: [] });
  h.f.onSheetAdd();
  const o = { textContent: '', cls: null, classList: { toggle: function (c, v) { o.cls = v; } } };
  h.els['ts-sh-n1-total'] = o;
  h.f.onSheetInput(h.tgt({ 'data-sid': 'n1', 'data-sh': 'amount', 'data-row': '0' }, '1,200.5'));
  assert.strictEqual(o.textContent, '1,200.50');
  assert.strictEqual(o.cls, false);
  h.f.onSheetInput(h.tgt({ 'data-sid': 'n1', 'data-sh': 'amount', 'data-row': '0' }, 'x'));
  assert.strictEqual(o.textContent, '—');
  assert.strictEqual(o.cls, true);
});

test('옛 화면이 보낸 금액(400 BAD_VALUE field=amount, 줄 번호 없음)은 새로 고침 안내, 줄 번호가 있으면 금액 문구', function () {
  const t = pt.stageErrText('sheet', 400, 'BAD_VALUE', { field: 'amount' }, { kind: 'COMMITTEE', sk: 'AMOUNT' });
  assert.ok(t.indexOf('화면이 바뀌었습니다. Ctrl+F5로 새로 고친 뒤 다시 저장해 주세요.') > 0, t);
  const u = pt.stageErrText('sheet', 400, 'BAD_VALUE', { field: 'amount', row: 2 }, { kind: 'COMMITTEE', sk: 'AMOUNT' });
  assert.ok(u.indexOf('2번째 줄 금액') > 0 && u.indexOf('Ctrl+F5') < 0, u);
});

test('금리 승인안은 연필로 상품 명을 열어 기존 저장으로 반영한다', function () {
  const h = memoHarness(), target = h.tgt({ 'data-sid': '1' });
  h.f.onSheetNameEdit(target);
  assert.strictEqual(h.S.refocus, '#ts-sh-1-nm');
  const editing = fin(h.n.st, { stUi: h.S.st });
  assert.ok(/id="ts-sh-1-name"><label for="ts-sh-1-nm">상품 명<\/label>/.test(editing));
  h.f.onSheetInput(h.tgt({ 'data-sid': '1', 'data-sh': 'set_name' }, '정기예금'));
  h.f.onSheetSave(target);
  assert.strictEqual(h.calls[0].body.set_name, '정기예금');
  h.calls[0].o.done();
  assert.ok(/id="ts-sh-1-name" hidden/.test(fin(h.n.st, { stUi: h.S.st })));
});

test('[저장] seen_memo_no: 처음 그린 시점의 메모 번호, 목록을 다시 받아도 올리지 않는다 → 409 MEMO_UNSEEN 확인 창 → 취소면 초안 유지·재요청 없음, 확인이면 seen을 올려 같은 본문 재요청', async function () {
  const h = memoHarness();
  h.f.shSeenSync(h.n);   // paintCase가 처음 그릴 때
  assert.strictEqual(h.S.st.sh.FIN_COMMITTEE.seen['1'], 2);
  // 다른 담당자가 메모 3을 남기고 내 화면이 목록을 다시 받음 → 다시 그려도 seen은 2
  const s1 = JSON.parse(JSON.stringify(RATE_SETS[0]));
  s1.memos.unshift({ memo_no: 3, text: '가산금리 0.10 올림', by_name: '박팀장', at: '2026-12-06T05:20:00Z' }); s1.memo_count = 3;
  h.n.st = cst({ sheets: [s1] });
  h.f.shSeenSync(h.n);
  assert.strictEqual(h.S.st.sh.FIN_COMMITTEE.seen['1'], 2, '새로 받은 메모는 아직 안 본 것');
  h.f.onSheetInput(h.tgt({ 'data-sid': '1', 'data-sh': 'set_name' }, 'MMDA 신규'));
  h.f.onSheetInput(h.tgt({ 'data-sid': '1', 'data-sh': 'add_rate', 'data-row': '0' }, '+0.7%'));
  assert.strictEqual(h.S.st.sh.FIN_COMMITTEE.d['1'].rows[0].add_rate, '0.7', '초안에는 기호를 뗀 숫자');
  h.f.onSheetSave(h.tgt({ 'data-sid': '1' }));
  assert.strictEqual(h.calls.length, 1);
  assert.strictEqual(h.calls[0].method, 'PUT');
  assert.deepStrictEqual([h.calls[0].body.base_rev, h.calls[0].body.seen_memo_no, h.calls[0].body.rows[0].add_rate], [2, 2, '0.7']);
  const ic = h.calls[0].o.intercept;
  assert.strictEqual(ic(409, 'STALE_SHEET', {}), false, 'STALE는 기존대로');
  assert.strictEqual(ic(400, 'MEMO_UNSEEN', {}), false);
  // 취소
  h.answers.push(false);
  assert.strictEqual(ic(409, 'MEMO_UNSEEN', NEW_MEMO), true);
  await tick();
  assert.strictEqual(h.asks.length, 1);
  assert.deepStrictEqual([h.asks[0].title, h.asks[0].go], ['저장하기 전에 새 메모를 확인하세요', '확인했습니다, 저장']);
  assert.ok(h.asks[0].text.indexOf('이 화면을 연 뒤 다른 담당자가 메모 1개를 남겼습니다.') === 0 && h.asks[0].text.indexOf('박팀장, 2026-12-06 14:20\n가산금리 0.10 올림') > 0);
  assert.strictEqual(h.calls.length, 1, '취소면 다시 보내지 않는다');
  assert.strictEqual(h.S.st.sh.FIN_COMMITTEE.d['1'].name, 'MMDA 신규', '취소해도 입력값 유지');
  assert.strictEqual(h.S.st.sh.FIN_COMMITTEE.seen['1'], 2, '취소면 seen 그대로');
  assert.deepStrictEqual(h.refreshed, ['B1'], '새 메모가 항목에 보이게 다시 읽는다');
  // 확인
  h.answers.push(true);
  ic(409, 'MEMO_UNSEEN', NEW_MEMO);
  await tick();
  assert.strictEqual(h.calls.length, 2);
  assert.deepStrictEqual([h.calls[1].method, h.calls[1].url, h.calls[1].body.base_rev, h.calls[1].body.seen_memo_no, h.calls[1].body.set_name],
    ['PUT', h.calls[0].url, 2, 3, 'MMDA 신규']);
  assert.strictEqual(h.S.st.sh.FIN_COMMITTEE.seen['1'], 3);
  // STALE_SHEET이면 초안과 함께 seen도 버린다(다시 읽은 목록을 그릴 때 새로 기억 — 새 메모 창을 따로 띄우지 않는다)
  h.calls[1].o.onFail('STALE_SHEET');
  assert.ok(!('1' in h.S.st.sh.FIN_COMMITTEE.seen) && !('1' in h.S.st.sh.FIN_COMMITTEE.d));
});

test('[항목 삭제] seen_memo_no와 새 메모 확인 창(삭제 문구), 새 항목 [저장]은 seen 없음', async function () {
  const h = memoHarness();
  h.f.shSeenSync(h.n);
  h.answers.push(true);   // 삭제 확인 창
  h.f.onSheetDel(h.tgt({ 'data-sid': '1' }));
  await tick();
  assert.strictEqual(h.calls.length, 1);
  assert.ok(/\/sheets\/1\/delete$/.test(h.calls[0].url));
  assert.deepStrictEqual(h.calls[0].body, { base_rev: 2, seen_memo_no: 2 });
  h.answers.push(true);
  assert.strictEqual(h.calls[0].o.intercept(409, 'MEMO_UNSEEN', NEW_MEMO), true);
  await tick();
  assert.deepStrictEqual([h.asks[1].title, h.asks[1].go, h.asks[1].danger], ['삭제하기 전에 새 메모를 확인하세요', '확인했습니다, 삭제', true]);
  assert.strictEqual(h.calls.length, 2);
  assert.deepStrictEqual(h.calls[1].body, { base_rev: 2, seen_memo_no: 3 });
  // 새 항목(POST)은 메모가 없어 seen을 보내지 않고, MEMO_UNSEEN을 맡지 않는다
  const k = memoHarness();
  k.f.onSheetAdd();
  k.f.onSheetInput(k.tgt({ 'data-sid': 'n1', 'data-sh': 'set_name' }, '신규'));
  k.f.onSheetSave(k.tgt({ 'data-sid': 'n1' }));
  assert.strictEqual(k.calls[0].method, 'POST');
  assert.ok(!('seen_memo_no' in k.calls[0].body));
  assert.strictEqual(k.calls[0].o.intercept(409, 'MEMO_UNSEEN', NEW_MEMO), false);
});

test('배선(정적): 그릴 때 seen 기억, stageCall intercept, 금리 칸 focusin·focusout, 창은 dlg.confirm만', function () {
  const P = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
  const pc = P.slice(P.indexOf('function paintCase() {'), P.indexOf('function afterPaint() {'));
  assert.ok(pc.indexOf('shSeenSync(sn)') > 0, 'paintCase가 위원회 단계를 그릴 때 seen을 기억');
  const sc = P.slice(P.indexOf('function stageCall('), P.indexOf('function stageHoldSave('));
  assert.ok(sc.indexOf('o.intercept(') > 0 && sc.indexOf('o.intercept(') < sc.indexOf('setStageError(key,'), 'intercept는 오류 줄보다 먼저');
  assert.ok(/addEventListener\('focusin', onSheetFocus\)/.test(P) && /addEventListener\('focusout', onSheetFocus\)/.test(P));
  const fb = P.slice(P.indexOf('function onSheetFocus(e) {'), P.indexOf('function onSheetMemoToggle(t) {'));
  const focus = new Function('root', 'str', fb + '\nreturn onSheetFocus;')({ preptask: pt }, function (v) { return v == null ? '' : String(v); });
  const inp = function (f, v) { return { tagName: 'INPUT', value: v, getAttribute: function (k) { return k === 'data-sh' ? f : null; } }; };
  const b = inp('base_rate', '2.15%'); focus({ type: 'focusin', target: b }); assert.strictEqual(b.value, '2.15', '들어오면 숫자만');
  const c = inp('add_rate', '0.5'); focus({ type: 'focusout', target: c }); assert.strictEqual(c.value, '+0.5%', '빠지면 + %');
  const d = inp('add_rate', '+0.5%'); focus({ type: 'focusin', target: d }); assert.strictEqual(d.value, '0.5');
  const k = inp('kind', '1억'); focus({ type: 'focusout', target: k }); assert.strictEqual(k.value, '1억', '금리 칸만');
});
