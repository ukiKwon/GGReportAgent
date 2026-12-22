'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const render = require('../js/render.js');
const store = require('../js/store.js');
const html = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

// 12-06: 전국 지역별 화면 삭제 — regionCardHtml·drawPinBar·.rg-card·.rg-open·#pin-bar 시험은 함께 없앴다(없어졌음을 아래에서 고정).
test('전국 지역별 전용 코드·CSS는 없다(12-06)', function () {
  assert.strictEqual(render.regionCardHtml, undefined);
  assert.strictEqual(render.drawRegionGrid, undefined);
  assert.strictEqual(render.drawPinBar, undefined);
  assert.strictEqual(store.reorderWatch, undefined);
  assert.ok(html.indexOf('id="tab-regions"') < 0 && html.indexOf('id="tab-btn-regions"') < 0);
  assert.ok(html.indexOf('.rg-card') < 0 && html.indexOf('#pin-bar') < 0 && html.indexOf('#region-grid') < 0);
});

test('CSS: 쪽지 단추 24px, 검색 칸이 전역 입력 규칙', function () {
  assert.ok(/@supports selector\(:has\(\*\)\) \{[^@]*#theme-modal label:has\(input\[type=range\]\)/.test(html));
  assert.ok(/\.nt-act button \{[^}]*min-height:24px/.test(html));
  assert.ok(/input\[type=number\], input\[type=search\], input:not\(\[type\]\)/.test(html));
  assert.ok(/\.hb-stgs \{[^}]*padding:8px 16px/.test(html));
  assert.ok(/\.bd-w-prog \{[^}]*border-radius:var\(--r-sm\)/.test(html) && /#hb-ours \.waf i \{[^}]*border-radius:var\(--r-sm\)/.test(html));
  assert.ok(/#landing-view h1\{[^}]*letter-spacing:-\.02em/.test(html) && /\.lg-say \{[^}]*letter-spacing:-\.02em/.test(html));
  assert.ok(/#landing-view h2\{[^}]*text-wrap:balance/.test(html));
});
