'use strict';
// 기관 정보 요약 칸 빼기·다시 넣기(안 A, 2026-12-14). 규격 docs/design/2026-12-14_요약칸빼기_시안.html, 서버 계약 backend-dev 2026-12-14_1607 6절.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const isn = require('../js/instsummary.js');
const pt = require('../js/preptask.js');
const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'instsummary.js'), 'utf8');
const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

function k(key, kind, label, canOff) { return { key: key, kind: kind, label: label, required: false, max_len: 0, max_items: 0, fix_screen: null, can_off: canOff }; }
function tplOf() {
  return { tpl_ver: 3, keys: [k('inst_name', 'FACT', '기관명', false), k('head_name', 'FACT', '기관장', false), k('budget', 'TEXT', '예산', true), k('staff', 'TEXT', '임직원 수', true),
    k('overview', 'LIST', '추진 배경(현황)', false), k('biz', 'TABLE', '기관 주요 사업', true), k('years', 'TABLE', '연도별 예상 평잔·자금수익', true)] };
}
function viewOf(off) {
  return { cur_ver: 2, viewer: { can_edit: true }, tpl: tplOf(), content: {
    fields: { inst_name: { val: '노원구청' }, head_name: { val: '홍길동' }, budget: { val: '2조 1,000억원', note: '예산서' }, staff: { val: null, note: null } },
    lists: { overview: ['설립'] },
    tables: { biz: { rows: [{ group: '복지', sub: '돌봄', lines: [{ text: '확대', bold: false }] }] }, fund: { rows: [] }, years: null, scoring: null },
    off_keys: off } };
}

test('modelFromView: off_keys 중 can_off 칸만 m.off 로 읽는다(고정 칸·모르는 키·문자열 아닌 값은 버림)', function () {
  const m = isn.modelFromView(viewOf(['budget', 'head_name', 'nope', 7, 'biz']));
  assert.deepStrictEqual(m.off, { budget: true, biz: true });
  assert.deepStrictEqual(isn.modelFromView(viewOf(undefined)).off, {});
});
test('buildBody: off_keys 는 칸 지도 순서로 항상 싣고, 뺀 칸의 값도 그대로 보낸다', function () {
  const v = viewOf(['biz', 'budget']);
  const b = isn.buildBody(isn.modelFromView(v), v.tpl, 2);
  assert.deepStrictEqual(b.off_keys, ['budget', 'biz']);
  assert.strictEqual(b.fields.budget.val, '2조 1,000억원');
  assert.strictEqual(b.tables.biz.rows.length, 1);
  assert.deepStrictEqual(isn.buildBody(isn.modelFromView(viewOf([])), v.tpl, 2).off_keys, []);   // 모두 되넣기도 [] 로 보낸다
});
test('buildBody: can_off 칸이 하나도 없는 tpl(옛 서버)이면 off_keys 를 보내지 않는다', function () {
  const v = viewOf([]);
  v.tpl.keys.forEach(function (x) { delete x.can_off; });
  assert.strictEqual('off_keys' in isn.buildBody(isn.modelFromView(v), v.tpl, 2), false);
});
test('setOff·isDirty: 빼면 dirty, 다시 넣으면 dirty 아님, 고정 칸은 못 뺀다', function () {
  const v = viewOf([]);
  const m = isn.modelFromView(v);
  const base = isn.bodyKey(m, v.tpl);
  assert.strictEqual(isn.setOff(m, v.tpl, 'budget', true), true);
  assert.strictEqual(isn.isOff(m, 'budget'), true);
  assert.strictEqual(isn.isDirty(m, base, v.tpl), true);
  isn.setOff(m, v.tpl, 'budget', false);
  assert.strictEqual(isn.isDirty(m, base, v.tpl), false);
  assert.strictEqual(isn.setOff(m, v.tpl, 'head_name', true), false);
  assert.strictEqual(isn.isOff(m, 'head_name'), false);
  assert.deepStrictEqual(isn.offList(m, v.tpl), []);
});
test('hasKept: 써 둔 내용이 있을 때만 참(글 칸·표·원본 칸 제외)', function () {
  const m = isn.modelFromView(viewOf(['budget', 'staff', 'biz']));
  assert.strictEqual(isn.hasKept(m, 'budget'), true);
  assert.strictEqual(isn.hasKept(m, 'staff'), false);
  assert.strictEqual(isn.hasKept(m, 'biz'), true);
  assert.strictEqual(isn.hasKept(m, 'years'), false);
  assert.strictEqual(isn.hasKept(m, 'head_name'), false);
});
test('문구: 상태 줄·오류(OFF_FIXED, BAD_TYPE off_keys)는 시안 문구 그대로, 서버 message 는 쓰지 않는다', function () {
  assert.strictEqual(isn.T.offOut('예산'), "'예산' 칸을 뺐습니다. [저장]하면 Word와 빈칸 확인에서 빠집니다.");
  assert.strictEqual(isn.T.offIn('예산'), "'예산' 칸을 다시 넣었습니다.");
  const e1 = isn.errInfo(400, { code: 'OFF_FIXED', keys: ['inst_name'], message: '서버 원문' }, { tpl: tplOf(), kind: 'save' });
  const e2 = isn.errInfo(400, { code: 'BAD_TYPE', key: 'off_keys' }, { tpl: tplOf(), kind: 'save' });
  assert.strictEqual(e1.text, isn.T.offBad);
  assert.strictEqual(e2.text, isn.T.offBad);
  assert.strictEqual(e1.text.indexOf('서버 원문'), -1);
});
test('summaryHtml(3단계 본문): 뺀 칸은 내용을 그리지 않고 \'빠짐\'만', function () {
  const h = pt.summaryHtml(viewOf(['budget', 'biz']));
  assert.strictEqual(h.indexOf('2조 1,000억원'), -1);
  assert.strictEqual(h.indexOf('돌봄'), -1);
  assert.ok(h.indexOf('<th scope="row">예산</th><td><span class="ts-note">빠짐</span></td>') > 0);
  assert.ok(h.indexOf('<h4 class="ts-doc-h">기관 주요 사업</h4><p class="ts-note">빠짐</p>') > 0);
});
test('소스·CSS 규칙: 단추 이름·고정 칸 덧말·24×24·점선 접힌 줄, 읽기 전용에는 단추 없음', function () {
  assert.match(SRC, /'aria-label': label \+ ' ' \+ T\.offDo/);
  assert.match(SRC, /'aria-label': label \+ ' ' \+ T\.offBack/);
  assert.match(SRC, /T\.offFixedSr/);
  assert.match(SRC, /if \(!S\.write\) \{[^}]*읽기 전용/);
  ['button.isf-xb {', '.isf-fold {', '.isf-fx.is-out > .isf-fold { display:flex; }', '.isf-fx.is-out > .isf-on { display:none; }'].forEach(function (s) { assert.ok(HTML.indexOf(s) > 0, s); });
  assert.match(HTML, /button\.isf-xb \{[^}]*width:24px; height:24px/);
  assert.match(HTML, /\.isf-fold \{[^}]*border:1px dashed var\(--line\)/);
  assert.doesNotMatch(HTML.slice(HTML.indexOf('button.isf-xb {'), HTML.indexOf('button.isf-xb {') + 2200), /var\(--red\)|opacity|line-through/);   // 빨강·opacity·취소선 없음
});

// ── qa 지적 4건(2026-12-14) ──
function tplFull() {
  return { tpl_ver: 3, keys: [k('budget', 'TEXT', '예산', true), k('overview', 'LIST', '추진 배경(현황)', false), k('mmda_basis', 'LIST', '평잔 산정 근거', true),
    k('fund', 'TABLE', '예산 운영 방식', true), k('biz', 'TABLE', '기관 주요 사업', true), k('years', 'TABLE', '연도별 예상 평잔·자금수익', true), k('head_name', 'FACT', '기관장', false)] };
}
test('offKeyOfProblem: 문제 칸 id 가 어느 뺄 수 있는 칸 것인지(고정 칸·모르는 id 는 null)', function () {
  const t = tplFull();
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-f-budget'), 'budget');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-n-budget'), 'budget');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-l-mmda_basis-2'), 'mmda_basis');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-l-mmda_basis-n-1'), 'mmda_basis');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-b-0-g'), 'biz');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-u-0-k'), 'fund');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-y-unit'), 'years');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-yn-0'), 'years');
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-l-overview-0'), null);   // 고정 칸
  assert.strictEqual(isn.offKeyOfProblem(t, 'isf-f-head_name'), null);
  assert.strictEqual(isn.offKeyOfProblem(t, 'zzz'), null);
});
test('reopenOffProblems: 뺀 칸의 오류만 다시 넣고(중복 없이) 안 뺀 칸은 그대로', function () {
  const t = tplFull();
  const m = { off: { budget: true, biz: true, years: true } };
  const back = isn.reopenOffProblems(m, t, [{ id: 'isf-f-budget' }, { id: 'isf-n-budget' }, { id: 'isf-b-0-g' }, { id: 'isf-l-overview-0' }, { id: 'isf-u-0-k' }]);
  assert.deepStrictEqual(back, ['budget', 'biz']);
  assert.deepStrictEqual(m.off, { years: true });   // fund 는 원래 안 뺐음, years 는 오류가 없어 그대로
  assert.deepStrictEqual(isn.reopenOffProblems(m, t, []), []);
});
test('precheck 가 뺀 칸의 형식 오류도 내므로 자동 되넣기로 이어진다 + 문구', function () {
  const t = tplFull();
  t.keys[0].max_len = 5;
  const m = { off: { budget: true }, texts: { budget: { val: '일이삼사오육', note: '' } }, lists: {}, notes: {}, biz: [], fund: [] };
  const probs = isn.precheck(m, t, {});
  assert.deepStrictEqual(probs.map(function (p) { return p.id; }), ['isf-f-budget']);
  assert.deepStrictEqual(isn.reopenOffProblems(m, t, probs), ['budget']);
  assert.strictEqual(isn.isOff(m, 'budget'), false);
  assert.strictEqual(isn.T.offReopen('예산'), "'예산' 칸에 고칠 내용이 있어 다시 넣었습니다.");
  assert.match(SRC, /isn\.reopenOffProblems\(S\.m, S\.tpl, list\)/);
});
test('fundHeadOff: 운영자금 세 칸이 모두 빠졌을 때만 머리를 숨긴다', function () {
  const t = tplFull();
  assert.strictEqual(isn.fundHeadOff({ off: { fund: true, mmda_basis: true, years: true } }, t), true);
  assert.strictEqual(isn.fundHeadOff({ off: { fund: true, mmda_basis: true } }, t), false);
  assert.strictEqual(isn.fundHeadOff({ off: {} }, t), false);
  const old = tplFull(); old.keys.forEach(function (x) { delete x.can_off; });
  assert.strictEqual(isn.fundHeadOff({ off: { fund: true, mmda_basis: true, years: true } }, old), false);   // can_off 없는 옛 서버
  assert.match(SRC, /data-fund-head/);
  assert.match(HTML, /\.isf-h\.isf-hid \{ display:none; \}/);
});
test('머리 위 간격 보정: 상자로 감싼 첫 머리는 16px(쓰기·읽기 모두), 섹션 맨 위 상자는 0 유지, isf-on 안 규칙은 맨 위 상자에 걸리지 않음', function () {
  assert.match(HTML, /\.isf-main > div:not\(:first-child\) > \.isf-h:first-child, \.isf-main > div:not\(:first-child\) > \.isf-on > \.isf-h:first-child \{ margin-top:16px; \}/);
  assert.doesNotMatch(HTML, /\.isf-fx > \.isf-on > \.isf-h:first-child \{ margin-top:16px/);   // 옛 규칙(경쟁은행 머리 위 16px 추가) 제거
});
test('읽기 전용: 뺀 칸은 본문 kids 를 담지 않는다(offApply 소스 구조)', function () {
  const i = SRC.indexOf('function offApply');
  const body = SRC.slice(i, SRC.indexOf('function onOff'));
  assert.match(body, /if \(!S\.write\) \{[^}]*읽기 전용[\s\S]*?if \(!out\) kids\.forEach\(put\);[\s\S]*?else if \(!opt\.noFold\)/);
});
