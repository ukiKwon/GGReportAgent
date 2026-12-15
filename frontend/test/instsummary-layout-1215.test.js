'use strict';
// 기관 정보 요약 '양식 1/양식 2' 고르기(2026-12-15). 시안 docs/design/2026-12-15_요약_새양식_추진배경_기대효과_시안.html.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const isn = require('../js/instsummary.js');
const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'instsummary.js'), 'utf8');
const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

const LAYOUTS = [{ cd: 'BASIC', label: '양식 1' }, { cd: 'BG_EFFECT', label: '양식 2' }];
function k(key, kind) { return { key: key, kind: kind, label: key, required: false, max_len: 0, max_items: 0, fix_screen: null, can_off: true }; }
function viewOf(layouts, layout) {
  const tpl = { tpl_ver: 3, keys: [k('budget', 'TEXT'), k('competition', 'LIST'), k('effect', 'LIST')] };
  if (layouts) tpl.layouts = layouts;
  const content = { fields: { budget: { val: '1조' } }, lists: { competition: ['경쟁'], effect: ['효과'] }, tables: {}, off_keys: [] };
  if (layout) content.layout = layout;
  return { cur_ver: 2, viewer: { can_edit: true }, tpl: tpl, content: content };
}

test('layouts 가 있으면 저장 본문에 layout 을 싣고, 모르는 값·없는 값은 BASIC', function () {
  [[undefined, 'BASIC'], ['BG_EFFECT', 'BG_EFFECT'], ['X', 'BASIC']].forEach(function (c) {
    const v = viewOf(LAYOUTS, c[0]);
    const m = isn.modelFromView(v);
    assert.strictEqual(m.layout, c[1]);
    assert.strictEqual(isn.buildBody(m, v.tpl, 2).layout, c[1]);
  });
});
test('layouts 가 없으면(재기동 전 서버) layout 을 보내지 않는다', function () {
  [null, []].forEach(function (lays) {
    const v = viewOf(lays, 'BG_EFFECT');
    const m = isn.modelFromView(v);
    assert.strictEqual('layout' in isn.buildBody(m, v.tpl, 2), false);
    assert.strictEqual(isn.layoutsOf(v.tpl).length, 0);
  });
});
test('양식을 바꾸면 저장 안 한 변경, 써 둔 값은 그대로, 되돌리면 깨끗', function () {
  const v = viewOf(LAYOUTS, 'BASIC');
  const m = isn.modelFromView(v);
  const base = isn.bodyKey(m, v.tpl);
  const before = isn.buildBody(m, v.tpl, 0);
  assert.strictEqual(isn.isDirty(m, base, v.tpl), false);
  m.layout = 'BG_EFFECT';
  assert.strictEqual(isn.isDirty(m, base, v.tpl), true);
  const after = isn.buildBody(m, v.tpl, 0);
  assert.deepStrictEqual([after.fields, after.lists, after.tables], [before.fields, before.lists, before.tables]);
  assert.strictEqual(isn.groupDirty(m, base, v.tpl, 'g-comp'), false);   // 묶음이 옮겨 가도 묶음의 변경은 아니다
  m.layout = 'BASIC';
  assert.strictEqual(isn.isDirty(m, base, v.tpl), false);
});
test('양식 이름과 바꿨을 때의 상태 줄', function () {
  const tpl = viewOf(LAYOUTS).tpl;
  assert.strictEqual(isn.layoutLabel(tpl, 'BG_EFFECT'), '양식 2');
  assert.strictEqual(isn.T.layoutSet('양식 2'), '양식 2로 바꿨습니다. 써 둔 내용은 그대로입니다.');
  assert.strictEqual(isn.T.addRow, '+ 행 추가');
});
test('소스: 상태 줄 맨 앞 선택 상자, 확인 창 없이 다시 그림, 양식 2 배치', function () {
  assert.match(SRC, /const lay = layoutNode\(\);\s*if \(lay\) el\.appendChild\(lay\);\s*const c = isn\.chipOf\(v\);/);
  assert.match(SRC, /if \(!S\.write\) return h\('span', \{ cls: 'isf-layout'/);
  const i = SRC.indexOf('function onLayout');
  const body = SRC.slice(i, SRC.indexOf('function paintState'));
  assert.match(body, /redraw\(\);\s*paintHead\(\);\s*say\(T\.layoutSet/);
  assert.doesNotMatch(body, /confirm|modelFromView/);
  assert.match(SRC, /\(two \? bg : et\)\.push\(h\('div', \{ cls: 'isf-g', 'data-g': 'g-comp' \}/);
  assert.match(SRC, /secNode\('추진 배경', bg\)\);\s*doc\.appendChild\(secNode\(two \? '기대효과' : '기타 사항', et\)\);/);
  assert.match(SRC, /listFor\('effect', two \? \{ addText: T\.addRow, addCls: 'isf-addrow' \} : null\)/);
});
test('CSS: 양식 고르기와 + 행 추가', function () {
  assert.match(HTML, /\.isf-layout \{[^}]*display:inline-flex/);
  assert.match(HTML, /button\.isf-addrow \{[^}]*height:32px/);
});
