'use strict';
const test = require('node:test');
const assert = require('node:assert');
const pt = require('../js/preptask.js');

test('segHtml: radiogroup·이름 연결·고른 값·막힌 값·저장 중, 이스케이프', function () {
  const h = pt.segHtml({ name: 'ts-hold', labelledBy: 'ts-hold-l', describedBy: 'ts-hold-why', act: 'stage-hold', value: 'TARGET', disabled: { NON_TARGET: true },
    opts: [['TARGET', '대상'], ['NON_TARGET', '비대상'], ['UNKNOWN', '확인 필요']] });
  assert.ok(/<div class="ts-seg" role="radiogroup" aria-labelledby="ts-hold-l" aria-describedby="ts-hold-why">/.test(h));
  assert.strictEqual((h.match(/type="radio"/g) || []).length, 3);
  assert.ok(/id="ts-hold-TARGET" name="ts-hold" value="TARGET" data-act="stage-hold" checked>대상<\/label>/.test(h));
  assert.strictEqual((h.match(/ checked/g) || []).length, 1);
  assert.ok(/id="ts-hold-NON_TARGET"[^>]*disabled>비대상/.test(h) && !/id="ts-hold-UNKNOWN"[^>]*disabled/.test(h));
  const busy = pt.segHtml({ name: 'n', value: 'A', busy: true, opts: [['A', 'a'], ['B', 'b']] });
  assert.ok(busy.indexOf('aria-busy="true"') > 0 && (busy.match(/ disabled/g) || []).length === 2);
  const none = pt.segHtml({ name: 'n', value: '', opts: [['A', '<b>']] });
  assert.ok(none.indexOf('<b>') < 0 && none.indexOf('&lt;b&gt;') > 0 && none.indexOf(' checked') < 0);
});

test('accHtml: 펼침·접힘, 선택 칩, 요약·끝남 sr 글, 본문은 접어도 그린다', function () {
  const open = pt.accHtml({ key: 'date', n: 1, title: '이사회 개최일자', open: true, sum: '2026-12-18 예정', glyph: 'done', done: true, body: '<p>본문</p>' });
  assert.ok(/<section class="ts-acc is-open" aria-labelledby="ts-acc-h-date">/.test(open));
  assert.ok(/<button type="button" id="ts-acc-h-date" data-act="st-sec" data-sec="date" aria-expanded="true" aria-controls="ts-acc-b-date">/.test(open));
  assert.ok(open.indexOf('<span class="ts-acc-n">1</span>') > 0 && open.indexOf('<svg class="pb-g done"') > 0 && open.indexOf('<span class="sr-only">, 끝남</span>') > 0);
  assert.ok(/<div class="ts-acc-b" id="ts-acc-b-date"><p>본문<\/p><\/div>/.test(open));
  const closed = pt.accHtml({ key: 'add', n: 3, title: '<i>추가</i>', opt: true, open: false, sum: '올린 파일 없음', body: 'x' });
  assert.ok(closed.indexOf('class="ts-acc"') > 0 && closed.indexOf('aria-expanded="false"') > 0 && /id="ts-acc-b-add" hidden>x</.test(closed));
  assert.ok(closed.indexOf('<span class="ts-opt">선택</span>') > 0 && closed.indexOf('<i>') < 0 && closed.indexOf('sr-only') < 0);
});

test('accNoneHtml: 점선 회색, 단추 아님, 기본 요약 이 위원회에는 없음', function () {
  const h = pt.accNoneHtml({ n: 2, title: '자료 준비' });
  assert.ok(h.indexOf('class="ts-acc is-none"') > 0 && h.indexOf('<button') < 0 && h.indexOf('이 위원회에는 없음') > 0 && h.indexOf('<span class="ts-acc-n">2</span>') > 0);
});
