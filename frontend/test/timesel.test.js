'use strict';
// 시작 시각 시·분 select 공용 부품(사용자 12-14, 24시 기준) + 빈 표 개편 후속(qa 12-14)
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const ts = require('../js/timesel.js');
const dg = require('../js/designer.js');
const admin = require('../js/admin.js');

test('timeSel.parts·join: HH:mm 만 받고, 하나만 고르면 검사가 막도록 그대로 잇는다', function () {
  assert.deepStrictEqual(ts.parts('09:30'), { h: '09', m: '30' });
  assert.deepStrictEqual(ts.parts('24:00'), { h: '', m: '' });
  assert.deepStrictEqual(ts.parts(null), { h: '', m: '' });
  assert.strictEqual(ts.join('', ''), '');
  assert.strictEqual(ts.join('14', '30'), '14:30');
  assert.strictEqual(ts.join('14', ''), '14:');
  assert.strictEqual(ts.join('', '30'), ':30');
});

test('timeSel.html: 24시 00~23, 분 10분 단위 + 기존 값 보존, 라벨·id·disabled', function () {
  const h = ts.html('x-time', '09:15', { label: '시작 시각', attr: ' disabled' });
  assert.ok(h.indexOf('id="x-time"') > 0 && h.indexOf('id="x-time-h"') > 0 && h.indexOf('id="x-time-m"') > 0);
  assert.ok(h.indexOf('aria-label="시작 시각 시"') > 0 && h.indexOf('aria-label="시작 시각 분"') > 0 && h.indexOf('type="time"') < 0);
  assert.strictEqual((h.match(/<option value="\d\d"/g) || []).length, 24 + 7);
  assert.strictEqual((h.match(/ disabled/g) || []).length, 2);
  assert.ok(h.indexOf('<option value="09" selected>09</option>') > 0 && h.indexOf('<option value="15" selected>15</option>') > 0);
  assert.ok(ts.html('y', '').indexOf('selected') < 0);
});

test('timeSel.read·isPart', function () {
  const nodes = { 'a-h': { value: '07' }, 'a-m': { value: '' } };
  const find = function (id) { return nodes[id] || null; };
  assert.strictEqual(ts.read(find, 'a'), '07:');
  nodes['a-m'].value = '40';
  assert.strictEqual(ts.read(find, 'a'), '07:40');
  assert.strictEqual(ts.read(function () { return null; }, 'a'), '');
  assert.ok(ts.isPart({ id: 'a-h' }, 'a') && ts.isPart({ id: 'a-m' }, 'a') && !ts.isPart({ id: 'a' }, 'a') && !ts.isPart(null, 'a'));
});

test('화면 소스에 type="time" 이 없다(오전/오후로 보일 수 있음)', function () {
  const JS = path.join(__dirname, '..', 'js');
  fs.readdirSync(JS).filter(function (f) { return /\.js$/.test(f); }).forEach(function (f) {
    assert.ok(!/type="time"/.test(fs.readFileSync(path.join(JS, f), 'utf8')), f);
  });
});

test('작업함 빈 줄 문구는 범위와 같은 말, 못 받았으면(payload 없음) 빈 줄을 그리지 않는다(qa P3-3)', function () {
  const today = '2026-12-14';
  assert.ok(dg.boardHtml({ team: '영업', counts: {}, items: [] }, 'team', today, null).indexOf('<span class="tb-empty-t">우리 팀에 배정된 작업이 없습니다.</span>') > 0);
  assert.ok(dg.boardHtml({ team: '영업', counts: {}, items: [] }, 'mine', today, null).indexOf('<span class="tb-empty-t">배정받은 작업이 없습니다.</span>') > 0);
  assert.ok(dg.boardHtml({ team: '영업', counts: {}, items: [], read_only: true }, 'team', today, null).indexOf('보이는 범위에 작업이 없습니다.') > 0);
  const none = dg.boardHtml(null, 'mine', today, null);
  assert.ok(none.indexOf('tb-empty') < 0 && none.indexOf('gd-foot') < 0 && none.indexOf('<thead>') > 0);
});

test('메뉴 순서 변경 이력 0건도 머리줄 + 빈 줄(qa P3-4)', function () {
  const h = admin.orderHistoryHtml([], null);
  assert.ok(h.indexOf('<thead>') > 0 && h.indexOf('<td colspan="7">') > 0 && h.indexOf('아직 순서 변경 이력이 없습니다.') > 0);
});
