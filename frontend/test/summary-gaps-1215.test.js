'use strict';
// 3단계 [다음] 확인 창의 요약 빈칸·과제 미완료 알림(사용자 12-15). 막지 않고 알리기만 한다.
const test = require('node:test');
const assert = require('node:assert');
const isn = require('../js/instsummary.js');
const pt = require('../js/preptask.js');

function k(key, kind, label, o) { return Object.assign({ key: key, kind: kind, label: label, required: false, can_off: false, fix_screen: null }, o || {}); }
const KEYS = [
  k('inst_name', 'FACT', '기관명', { required: true, fix_screen: 'inst_edit' }),
  k('inst_type', 'FACT', '기관 형태', { fix_screen: 'inst_edit' }),
  k('head_name', 'FACT', '기관장', { required: true, fix_screen: 'head_card' }),
  k('head_title', 'TEXT', '기관장 직함'),
  k('budget', 'TEXT', '예산', { can_off: true }),
  k('address', 'TEXT', '소재지', { can_off: true }),
  k('overview', 'LIST', '추진 배경(현황)'),
  k('competition', 'LIST', '경쟁은행 동향', { can_off: true }),
  k('biz', 'TABLE', '기관 주요 사업', { can_off: true }),
  k('years', 'TABLE', '연도별 표', { can_off: true }),
  k('scoring', 'TABLE', '2쪽 평가표', { can_off: true }),
];
function view(o) {
  const x = o || {};
  return { cur_ver: x.cur_ver == null ? 2 : x.cur_ver, confirmed: x.confirmed === true, tpl: { keys: x.keys || KEYS }, content: {
    fields: Object.assign({ inst_name: { val: '노원구청' }, inst_type: { val: '구청' }, head_name: { val: '홍길동' }, head_title: { val: '' }, budget: { val: '' }, address: { val: '' } }, x.fields),
    lists: Object.assign({ overview: ['배경'], competition: [''] }, x.lists),
    tables: Object.assign({ biz: { rows: [] }, years: null, scoring: null }, x.tables),
    off_keys: x.off || [] } };
}
const keysOf = function (v) { return isn.summaryGaps(v).map(function (g) { return g.key; }); };

test('summaryGaps: 빼지 않은 칸 중 비어 있는 칸만, 직함은 세지 않는다', function () {
  assert.deepStrictEqual(keysOf(view()), ['budget', 'address', 'competition', 'biz', 'years', 'scoring']);
});
test('summaryGaps: 뺀 칸은 세지 않는다(써 둔 내용이 있어도 마찬가지)', function () {
  assert.deepStrictEqual(keysOf(view({ off: ['budget', 'competition', 'biz', 'years', 'scoring'] })), ['address']);
});
test('summaryGaps: 한 줄 칸은 공백만이면 빔, 목록은 글자 있는 줄이 있으면 안 빔', function () {
  const v = view({ fields: { budget: { val: '  ' }, address: { val: '서울' } }, lists: { competition: ['', '신한 우세'] } });
  assert.deepStrictEqual(keysOf(v), ['budget', 'biz', 'years', 'scoring']);
});
test('summaryGaps: 표는 내용 있는 행·숫자·주석·칸 글자가 있으면 안 빔', function () {
  const v = view({ tables: {
    biz: { rows: [{ group: '복지', sub: '', lines: [] }] },
    years: { unit: '억원', from: '2026', to: '2028', end: null, mmda: {}, income: {}, notes: ['주석'] },
    scoring: { row_count: 1, col_count: 1, cells: [{ r: 0, c: 0, rs: 1, cs: 1, text: '배점' }] },
  } });
  assert.deepStrictEqual(keysOf(v), ['budget', 'address', 'competition']);
  const y2 = view({ tables: { years: { unit: '억원', from: '2026', to: '2027', mmda: { 2026: '10' }, income: {}, notes: [''] } } });
  assert.strictEqual(keysOf(y2).indexOf('years'), -1);
  const y3 = view({ tables: { years: { unit: '억원', from: '2026', to: '2027', mmda: {}, income: {}, notes: [''] } } });   // 숫자·주석 없음 = 빔
  assert.ok(keysOf(y3).indexOf('years') >= 0);
});
test('summaryGaps: 원본(FACT) 칸은 세되 고치는 화면 이름이 붙는다', function () {
  const g = isn.summaryGaps(view({ fields: { inst_type: { val: null } } }));
  assert.strictEqual(g[0].key, 'inst_type');
  assert.strictEqual(g[0].fix, isn.FIX_NAMES.inst_edit);
  assert.strictEqual(g[0].text, '기관 형태 — ' + isn.FIX_NAMES.inst_edit + '에서 넣으세요');
  assert.strictEqual(isn.summaryGaps(view())[0].text, '예산');   // 사람이 쓰는 칸은 이름만
});
test('summaryGaps: 기관장 기능이 꺼져(required=false) 값이 없으면 기관장 칸은 세지 않는다', function () {
  const keys = KEYS.map(function (x) { return x.key === 'head_name' ? Object.assign({}, x, { required: false }) : x; });
  assert.strictEqual(keysOf(view({ keys: keys, fields: { head_name: { val: '' } } })).indexOf('head_name'), -1);
  assert.ok(keysOf(view({ fields: { head_name: { val: '' } } })).indexOf('head_name') >= 0);
});
test('summaryGaps: 아직 한 번도 저장하지 않은 판(판 0)·칸 지도 없음은 빈 목록', function () {
  assert.deepStrictEqual(isn.summaryGaps(view({ cur_ver: 0 })), []);
  assert.deepStrictEqual(isn.summaryGaps(null), []);
  assert.deepStrictEqual(isn.summaryGaps({ cur_ver: 1 }), []);
});

// ── [다음] 창 ────────────────────────────────────────────────────────
const IDX = pt.STEPS.findIndex(function (s) { return s.id === 'INST_ANALYSIS'; });
function caseView(t1, t2) {
  return { state_cd: 'IN_PROGRESS', tasks: [{ task_cd: 'T1', state: t1 }, { task_cd: 'T2', state: t2 }] };
}
const ok = function (v) { return { state: 'ok', view: v }; };
const COMMON = '&#39;수익성분석&#39; 단계로 넘어갑니다.';   // 공통 창 문장(닫힘 여부와 무관하게 이 문장으로 시작한다)

test('3단계 [다음] 창: 빈칸·과제 미완료가 있으면 목록·끝 문장·[닫기](첫 포커스)·[넘어가기]', function () {
  const h = pt.nextAskHtml(IDX, { view: caseView('TODO', 'TODO'), sum: ok(view()) });
  assert.ok(h.indexOf('기관 정보 분석 확인') >= 0);
  assert.ok(h.indexOf(pt.T.sumAskTaskHead) >= 0);
  assert.ok(h.indexOf(pt.T.sumAskT1Conf) >= 0, '요약 확정 전');
  assert.ok(h.indexOf(pt.T.sumAskT2) >= 0);
  assert.ok(h.indexOf('비어 있는 칸 6개') >= 0);
  assert.ok(h.indexOf(pt.T.sumAskTail) >= 0);
  assert.ok(/id="pp-nx-no"[^>]*data-first="1"/.test(h));
  assert.ok(h.indexOf('id="pp-nx-ok"') >= 0);
  assert.ok(h.indexOf('pp-nx-set') < 0 && h.indexOf('요약 수정하기') < 0, '창 안에 수정 단추를 두지 않는다');
  assert.ok(h.indexOf('aria-describedby="ts-ask-d ts-ask-gaps"') >= 0);
});
test('3단계 [다음] 창: 5줄까지 보이고 나머지는 [모두 보기]로 접는다', function () {
  const h = pt.nextAskHtml(IDX, { view: caseView('DONE', 'DONE'), sum: ok(view()) });   // 과제는 끝남 → 빈칸만
  assert.ok(h.indexOf(pt.T.sumAskTaskHead) < 0);
  assert.ok(h.indexOf('외 1개') >= 0 && h.indexOf('모두 보기') >= 0);
  assert.ok(h.indexOf('<details>') >= 0);
  const few = pt.nextAskHtml(IDX, { view: caseView('DONE', 'DONE'), sum: ok(view({ off: ['budget', 'competition', 'biz', 'years'] })) });
  assert.ok(few.indexOf('비어 있는 칸 2개') >= 0 && few.indexOf('<details>') < 0);
});
test('3단계 [다음] 창: 확정했지만 [완료로 표시] 전이면 그 문구, 완료한 과제는 안 적는다', function () {
  const h = pt.nextAskHtml(IDX, { view: caseView('TODO', 'DONE'), sum: ok(view({ confirmed: true, off: ['budget', 'address', 'competition', 'biz', 'years', 'scoring'] })) });
  assert.ok(h.indexOf(pt.T.sumAskT1Mark) >= 0);
  assert.ok(h.indexOf(pt.T.sumAskT2) < 0);
  assert.ok(h.indexOf('비어 있는 칸') < 0 && h.indexOf(pt.T.sumAskTail) < 0, '빈칸이 없으면 칸 줄·끝 문장 없음');
});
test('3단계 [다음] 창: 빈칸·미완료가 없거나 요약을 못 불러오면 공통 창', function () {
  const none = pt.nextAskHtml(IDX, { view: caseView('DONE', 'DONE'), sum: ok(view({ off: ['budget', 'address', 'competition', 'biz', 'years', 'scoring'] })) });
  assert.ok(none.indexOf('ts-ask-gaps') < 0 && none.indexOf(COMMON) >= 0);
  ['err', 'loading'].forEach(function (st) {
    const h = pt.nextAskHtml(IDX, { view: caseView('TODO', 'TODO'), sum: { state: st, view: null } });
    assert.ok(h.indexOf('ts-ask-gaps') < 0 && h.indexOf(COMMON) >= 0, st);
  });
  assert.ok(pt.nextAskHtml(IDX, { view: caseView('TODO', 'TODO') }).indexOf('ts-ask-gaps') < 0, 'sum 없음');
});
test('3단계 [다음] 창: 칸 이름은 이스케이프한다', function () {
  const keys = KEYS.concat([k('x', 'TEXT', '<b>칸</b>', { can_off: true })]);
  const h = pt.nextAskHtml(IDX, { view: caseView('DONE', 'DONE'), sum: ok(view({ keys: keys })) });
  assert.ok(h.indexOf('<b>칸</b>') < 0 && h.indexOf('&lt;b&gt;칸&lt;/b&gt;') >= 0);
});
