'use strict';
// 안내 띠·[읽는 법] 팝업 공통 부품(NEXT 176, 사용자 12-12 시안 A).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const guide = require('../js/guide.js');

const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

test('bandHtml: 머리 낱말 + 한 줄, 기본 톤은 수식 없음', function () {
  const h = guide.bandHtml({ head: '읽기 전용', text: '업로드·제출은 담당자가 합니다' });
  assert.ok(h.indexOf('<div class="gd-band" role="note">') === 0);
  assert.ok(h.indexOf('<b>읽기 전용</b> — 업로드·제출은 담당자가 합니다') > 0);
  assert.ok(h.indexOf('is-') < 0);
});

test('bandHtml: 글은 이스케이프하고 톤 수식을 붙인다', function () {
  const h = guide.bandHtml({ head: '<x>', text: 'a', tone: 'warn' });
  assert.ok(h.indexOf('&lt;x&gt;') > 0 && h.indexOf('<x>') < 0);
  assert.ok(h.indexOf('gd-band is-warn') > 0);
});

test('helpBtn·popHtml: 단추 속성과 팝업 틀', function () {
  const b = guide.helpBtn('pt-help');
  assert.ok(b.indexOf('data-gd-pop="pt-help"') > 0 && b.indexOf('aria-haspopup="dialog"') > 0 && b.indexOf('읽는 법') > 0);
  const p = guide.popHtml('제목', '<p>본문</p>');
  assert.ok(p.indexOf('id="gd-pop"') > 0 && p.indexOf('aria-labelledby="gd-pop-t"') > 0 && p.indexOf('data-gd-close') > 0 && p.indexOf('<p>본문</p>') > 0);
});

test('index.html: guide.js 순서와 .gd- 규칙', function () {
  const d = HTML.indexOf('<script src="js/dlg.js">'), l = HTML.indexOf('<script src="js/logic.js">');
  const g = HTML.indexOf('<script src="js/guide.js">'), p = HTML.indexOf('<script src="js/portal.js">');
  assert.ok(d > 0 && d < l && l < g && g < p);
  assert.ok(/\.gd-band \{/.test(HTML) && /\.gd-foot \{/.test(HTML) && /\.gd-help \{/.test(HTML));
  const rules = HTML.split('\n').filter(function (s) { return /^\s*\.gd-|^\s*#gd-pop/.test(s); });
  assert.ok(rules.length > 0 && rules.every(function (s) { return !/#[0-9a-fA-F]{3,8}\b/.test(s.replace(/#gd-pop/g, '')); }));
});
