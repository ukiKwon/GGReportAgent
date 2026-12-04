'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8').replace(/\r\n/g, '\n');

test('CSS: 5·6·7단계 묶음은 .ts-cell 뒤·.sd-* 묶음 앞, 토큰만, 14px 미만 없음', function () {
  const a = HTML.indexOf('  .ts-seg { display:inline-flex;'), cell = HTML.indexOf('.ts-cell { display:inline-flex');
  const end = HTML.indexOf('@media (prefers-reduced-motion:reduce) { .ts-chev { transition:none; } }');
  const sd = HTML.indexOf('.ts-sec.sd { gap:12px; padding-top:16px; }');
  assert.ok(cell > 0 && a > cell && end > a && sd > end, '.ts-cell < 새 묶음 < .ts-sec.sd');
  const blk = HTML.slice(a, end);
  assert.ok(blk.indexOf('font-size:13px') < 0 && blk.indexOf('font-size:12px') < 0 && !/#[0-9a-fA-F]{3,6}\b/.test(blk), '14px 미만·직접 색 없음');
  ['.ts-seg label:has(input:checked)', '.ts-acc.is-none', '.ts-acc-b[hidden]', '.ts-preview', '.ts-form.is-row > :first-child'].forEach(function (s) { assert.ok(blk.indexOf(s) >= 0, s); });
  assert.ok(/\.ts-seg label:has\(input:checked\) \{ background:color-mix\(in srgb, var\(--accent-color\) 16%, transparent\)/.test(blk), '16% 틴트(채운 파랑 아님)');
  assert.ok(/\.bs-draft h3, \.ad-sub, \.ts-sec-h, \.ts-acc-h,/.test(HTML), '제목체 되돌림 목록');
});
