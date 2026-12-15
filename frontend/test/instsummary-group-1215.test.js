'use strict';
// 기관 정보 요약 소제목 묶음 '접어 두기'(2026-12-15 시안 B). 규격 handoff/agents/design-reviewer/2026-12-15_1133_a0e37841.md 3·4·5·6절.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const isn = require('../js/instsummary.js');
const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'instsummary.js'), 'utf8');
const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

function k(key, kind, canOff) { return { key: key, kind: kind, label: key, required: false, max_len: 0, max_items: 0, fix_screen: null, can_off: canOff }; }
function tplOf() {
  return { tpl_ver: 3, keys: [k('overview', 'LIST', false), k('head_title', 'TEXT', false), Object.assign(k('head_name', 'FACT', false), { required: true }), k('budget', 'TEXT', true), k('staff', 'TEXT', true),
    k('supervisor', 'TEXT', true), k('inst_type', 'FACT', false), k('address', 'TEXT', true), k('org_note', 'TEXT', true), k('biz', 'TABLE', true),
    k('fund', 'TABLE', true), k('mmda_basis', 'LIST', true), k('years', 'TABLE', true), k('competition', 'LIST', true), k('current_bank', 'FACT', true),
    k('effect', 'LIST', true), k('scoring', 'TABLE', true)] };
}
function viewOf(off) {
  return { cur_ver: 2, viewer: { can_edit: true }, tpl: tplOf(), content: {
    fields: { head_name: { val: '홍길동' }, inst_type: { val: '지방자치단체' }, current_bank: { val: null }, budget: { val: '1조' }, staff: { val: null, note: '출처만' }, address: { val: '서울' } },
    lists: { overview: ['설립'], competition: [''], effect: [] },
    tables: { biz: { rows: [{ group: '복지', sub: '', lines: [] }] }, fund: { rows: [] }, years: null, scoring: null },
    off_keys: off || [] } };
}
function stat(v, g) { return isn.groupStat(isn.modelFromView(v), v.tpl, v.content.fields, g); }

test('묶음은 7개', function () {
  assert.deepStrictEqual(Object.keys(isn.GROUPS), ['g-ov', 'g-main', 'g-biz', 'g-fund', 'g-comp', 'g-eff', 'g-sc']);
});
test('groupStat: 원본 칸도 값이 있으면 작성, 출처만 적은 칸은 미작성, 목록·표는 내용 줄이 있으면 작성', function () {
  const v = viewOf();
  assert.deepStrictEqual(stat(v, 'g-main'), { n: 7, done: 4 });   // head_name·inst_type·budget·address (head_title 은 세지 않음)
  assert.deepStrictEqual(stat(v, 'g-ov'), { n: 1, done: 1 });
  assert.deepStrictEqual(stat(v, 'g-biz'), { n: 1, done: 1 });
  assert.deepStrictEqual(stat(v, 'g-fund'), { n: 3, done: 0 });
  assert.deepStrictEqual(stat(v, 'g-comp'), { n: 2, done: 0 });
  assert.deepStrictEqual(stat(v, 'g-eff'), { n: 1, done: 0 });
  assert.deepStrictEqual(stat(v, 'g-sc'), { n: 1, done: 0 });
});
test('groupStat: 빠진 칸은 n 에서 빼고, 칸 지도에 없는 칸은 세지 않는다', function () {
  assert.deepStrictEqual(stat(viewOf(['budget', 'staff']), 'g-main'), { n: 5, done: 3 });
  const v = viewOf();
  v.tpl.keys = v.tpl.keys.filter(function (x) { return x.key !== 'org_note'; });
  assert.deepStrictEqual(stat(v, 'g-main'), { n: 6, done: 4 });
});
test('groupStat: 기관장 기능이 꺼지면(required!==true) 이름 칸을 세지 않고, summaryGaps 와 같은 칸을 센다', function () {
  const v = viewOf();
  v.tpl.keys.find(function (x) { return x.key === 'head_name'; }).required = false;
  assert.deepStrictEqual(stat(v, 'g-main'), { n: 6, done: 3 });
  const gaps = isn.summaryGaps(v).map(function (x) { return x.key; });
  Object.keys(isn.GROUPS).forEach(function (g) {
    const st = stat(v, g);
    assert.strictEqual(gaps.filter(function (key) { return isn.GROUPS[g].indexOf(key) >= 0; }).length, st.n - st.done, g);
  });
});
test('reopenHeadGroups: 머리 칸을 다시 넣은 묶음만 펼친다(운영자금은 세 칸 중 아무거나)', function () {
  const shut = new Set(['g-biz', 'g-comp', 'g-fund', 'g-main']);
  isn.reopenHeadGroups(shut, ['current_bank', 'budget']);
  assert.deepStrictEqual(Array.from(shut), ['g-biz', 'g-comp', 'g-fund', 'g-main']);
  isn.reopenHeadGroups(shut, ['biz', 'years']);
  assert.deepStrictEqual(Array.from(shut), ['g-comp', 'g-main']);
  isn.reopenHeadGroups(shut, ['competition']);
  assert.deepStrictEqual(Array.from(shut), ['g-main']);
});
test('toggleAll: 접을 때는 머리가 있는 묶음만, 펼칠 때는 머리가 빠진 묶음의 접힘 기억도 지운다', function () {
  const all = ['g-biz', 'g-fund', 'g-comp'], keys = ['g-biz', 'g-comp'];
  const shut = new Set(['g-fund', 'g-ov']);
  assert.strictEqual(isn.toggleAll(shut, all, keys), false);
  assert.deepStrictEqual(Array.from(shut).sort(), ['g-biz', 'g-comp', 'g-fund', 'g-ov']);
  assert.strictEqual(isn.toggleAll(shut, all, keys), true);
  assert.deepStrictEqual(Array.from(shut), ['g-ov']);
});
test('groupDirty: 고친 묶음만 참, 빼기도 그 묶음의 변경', function () {
  const v = viewOf();
  const m = isn.modelFromView(v);
  const base = isn.bodyKey(m, v.tpl);
  const dirty = function () { return Object.keys(isn.GROUPS).filter(function (g) { return isn.groupDirty(m, base, v.tpl, g); }); };
  assert.deepStrictEqual(dirty(), []);
  m.texts.budget.val = '2조';
  assert.deepStrictEqual(dirty(), ['g-main']);
  m.lists.effect = ['효과'];
  assert.deepStrictEqual(dirty(), ['g-main', 'g-eff']);
  m.texts.budget.val = '1조';
  m.lists.effect = [''];
  isn.setOff(m, v.tpl, 'current_bank', true);
  assert.deepStrictEqual(dirty(), ['g-comp']);
});
test('groupHeadOff: 머리 칸이 빠졌을 때만(운영자금은 세 칸 모두)', function () {
  const t = tplOf();
  assert.strictEqual(isn.groupHeadOff({ off: { biz: true } }, t, 'g-biz'), true);
  assert.strictEqual(isn.groupHeadOff({ off: { competition: true } }, t, 'g-comp'), true);
  assert.strictEqual(isn.groupHeadOff({ off: { current_bank: true } }, t, 'g-comp'), false);
  assert.strictEqual(isn.groupHeadOff({ off: { fund: true, years: true } }, t, 'g-fund'), false);
  assert.strictEqual(isn.groupHeadOff({ off: { fund: true, mmda_basis: true, years: true } }, t, 'g-fund'), true);
  assert.strictEqual(isn.groupHeadOff({ off: { budget: true } }, t, 'g-main'), false);
});
test('소스: 접힘은 S.shut, 포커스·오류·인라인 문구 앞에서 펼치고, 다시 그릴 때 다시 적용', function () {
  assert.match(SRC, /shut: new Set\(\)/);
  assert.match(SRC, /body\.appendChild\(renderDoc\(\)\);\s*syncGroups\(\);/);
  assert.match(SRC, /reveal\(n\);[^\n]*\n\s*n\.focus\(\);/);
  assert.match(SRC, /els\.forEach\(function \(x\) \{ reveal\(x\.el\); \}\);[\s\S]*?D\.invalid\(/);
  assert.match(SRC, /reveal\(p\); p\.textContent = text;/);
  assert.match(SRC, /'aria-expanded': 'true', 'aria-controls': 'isf-gb-' \+ id/);
  assert.match(SRC, /' 변경사항 있음'/);
  assert.match(SRC, /' 고칠 칸 ' \+ bad \+ '개'/);
  assert.match(SRC, /'다 펼쳤습니다\.'/);
  assert.match(SRC, /개 묶음을 다 접었습니다\./);
  assert.match(SRC, /'aria-label': name \+ ' 묶음 다 접기', text: '다 접기'/);
  assert.match(SRC, /'다 펼치기' : '다 접기'/);
  assert.match(SRC, /b\.hidden = keys\.length < 2;/);
  assert.match(SRC, /isn\.reopenHeadGroups\(my\.shut, \[key\]\)/);
  assert.match(SRC, /isn\.reopenHeadGroups\(S\.shut, back\);[\s\S]{0,120}syncGroups\(\);/);
});
test('CSS: .isf-g* 는 실선·흰 바탕, 빠짐 줄(.isf-fold)은 점선 그대로, 움직임 줄이기 존중', function () {
  assert.match(HTML, /\.isf-g\.is-shut button\.isf-gt \{ border-color:var\(--line\); background:var\(--panel\);/);
  assert.match(HTML, /\.isf-fold \{[^}]*border:1px dashed var\(--line\)/);
  assert.match(HTML, /\.isf-gt\[aria-expanded="true"\] \.isf-gchev \{ transform:rotate\(90deg\); \}/);
  assert.match(HTML, /\.isf-gb\[hidden\] \{ display:none; \}/);
  assert.match(HTML, /\.isf-sec > h3 \.isf-secall \{[^}]*width:100%;[^}]*padding:0 4px;/);
  assert.match(HTML, /prefers-reduced-motion: reduce\) \{ \.isf-gchev \{ transition:none; \} \}/);
});
test('빈 표: 주요 사업(4열)·운영 방식(3열)·판 이력(5열)은 머리 줄 + 빈 줄', function () {
  assert.match(SRC, /rowEl\(document, 4, \{ text: '사업이 없습니다\.' \}\)/);
  assert.match(SRC, /rowEl\(document, 3, \{ text: '운영 방식이 없습니다\.' \}\)/);
  assert.match(SRC, /rowEl\(document, 5, \{ text: '저장한 판이 없습니다\.' \}\)/);
  assert.doesNotMatch(SRC, /cls: 'isf-empty', text: '(사업|운영 방식)이 없습니다/);
});
