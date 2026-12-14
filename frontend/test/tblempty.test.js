'use strict';
// 빈 표 한 줄 도우미 (사용자 11-26, DESIGN '빈 표')
const test = require('node:test');
const assert = require('node:assert');
const te = require('../js/tblempty.js');

function count(s, re) { return (s.match(re) || []).length; }

test('rowHtml: colspan 한 칸 + 보이는 문구 한 줄, sr-only 비어 있음·role 없음', function () {
  const h = te.rowHtml(4, { text: '기록이 없습니다.' });
  assert.strictEqual(count(h, /<td/g), 1);
  assert.ok(h.indexOf('<tr class="tb-empty"><td colspan="4"><span class="tb-empty-in"><span class="tb-empty-t">기록이 없습니다.</span></span></td></tr>') === 0);
  assert.ok(h.indexOf('sr-only') < 0 && h.indexOf('role=') < 0 && h.indexOf('<p') < 0);
});

test('rowHtml: 0·음수·문자열·undefined 는 1칸(colspan 생략), 숫자 문자열은 그대로', function () {
  [0, -3, 'x', undefined, null, 1].forEach(function (n) { assert.ok(te.rowHtml(n, { text: 'a' }).indexOf('colspan') < 0, String(n)); });
  assert.ok(te.rowHtml('3', { text: 'a' }).indexOf('<td colspan="3">') > 0);
});

test('rowHtml: text 가 비면 보이는 \'비어 있음\'으로 대체', function () {
  assert.ok(te.rowHtml(2).indexOf('<span class="tb-empty-t">비어 있음</span>') > 0);
  assert.ok(te.rowHtml(2, { text: '' }).indexOf('<span class="tb-empty-t">비어 있음</span>') > 0);
});

test('rowHtml: cls·text 는 esc, actionHtml 은 그대로', function () {
  const h = te.rowHtml(2, { cls: 'a"><x-evil', text: '<i>', actionHtml: '<button type="button">풀기</button>' });
  assert.ok(h.indexOf('<x-evil') < 0 && h.indexOf('<i>') < 0);
  assert.ok(h.indexOf('&lt;i&gt;') >= 0 && h.indexOf('a&quot;&gt;&lt;x-evil') >= 0);
  assert.ok(h.indexOf('</span><button type="button">풀기</button></span></td></tr>') > 0);
});

test('noteHtml·noteEl·opts.sr 은 지워졌다(표 아래 문장 폐기, 12-14 A안)', function () {
  assert.strictEqual(te.noteHtml, undefined);
  assert.strictEqual(te.noteEl, undefined);
  assert.ok(te.rowHtml(2, { sr: '<i>', text: 'x' }).indexOf('<i>') < 0 && te.rowHtml(2, { sr: 'zzz', text: 'x' }).indexOf('zzz') < 0);
});

test('rowEl: DOM 한 칸 colspan', function () {
  function mk(tag) {
    const e = { tag: tag, className: '', children: [], attrs: {}, textContent: '', appendChild: function (c) { e.children.push(c); }, setAttribute: function (k, v) { e.attrs[k] = v; } };
    return e;
  }
  const doc = { createElement: mk };
  const tr = te.rowEl(doc, 3, { text: '문장' });
  assert.strictEqual(tr.className, 'tb-empty');
  assert.strictEqual(tr.children.length, 1);
  assert.strictEqual(tr.children[0].attrs.colspan, '3');
  assert.strictEqual(tr.children[0].children[0].children[0].textContent, '문장');
  assert.strictEqual(te.rowEl(doc, 0).children[0].attrs.colspan, undefined);
});

// 새 시험 3개(design-reviewer 12-14 6-5): 모든 호출이 text 를 넘김 · tb-empty-note 0건 · tr.tb-empty 안 role 0건
const fs = require('node:fs');
const path = require('node:path');
const JS = path.join(__dirname, '..', 'js');
const files = fs.readdirSync(JS).filter(function (f) { return /\.js$/.test(f) && f !== 'tblempty.js'; });

test('빈 표 호출은 모두 text 를 넘긴다(공백 줄 금지)', function () {
  const bad = [];
  files.forEach(function (f) {
    const src = fs.readFileSync(path.join(JS, f), 'utf8');
    const re = /\b(?:tblEmpty|tbl|te)\.rowHtml\(/g;
    let m;
    while ((m = re.exec(src))) { if (!/\btext\s*:/.test(src.slice(m.index, m.index + 160))) bad.push(f + ': ' + src.slice(m.index, m.index + 60)); }
  });
  assert.deepStrictEqual(bad, []);
});

test('tb-empty-note·noteHtml·noteEl 문자열이 화면 소스에 0건', function () {
  const hits = [];
  files.concat(['../index.html']).forEach(function (f) {
    const src = fs.readFileSync(path.join(JS, f), 'utf8');
    if (/tb-empty-note|noteHtml|noteEl/.test(src)) hits.push(f);
  });
  assert.deepStrictEqual(hits, []);
});

test('tr.tb-empty 안에 role= 0건', function () {
  const all = fs.readFileSync(path.join(JS, '..', 'index.html'), 'utf8');
  assert.ok(!/tr class="[^"]*tb-empty[^"]*"[^>]*role=/.test(all));
  files.forEach(function (f) {
    const src = fs.readFileSync(path.join(JS, f), 'utf8');
    assert.ok(!/<tr[^>]*tb-empty[^>]*role=/.test(src), f);
    assert.ok(!/tb-empty[^<]{0,80}<td[^>]*role=/.test(src), f);
  });
  const h = te.rowHtml(3, { text: 'a', actionHtml: '<button>b</button>' });
  assert.ok(h.indexOf('role=') < 0);
});
