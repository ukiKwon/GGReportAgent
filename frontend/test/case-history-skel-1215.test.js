// 이력 화면(제안 준비이력·제안서 작업이력) 스켈레톤 로딩 시험 — 사용자 12-15. 순수 부분(skeletonTableHtml·headHtml·bandHtml)과 소스 연결을 본다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const ch = require('../js/casehistory.js');
const skel = require('../js/skel.js');

const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'casehistory.js'), 'utf8').replace(/\r\n/g, '\n');
const count = function (h, s) { return h.split(s).length - 1; };

['prep', 'work'].forEach(function (tab) {
  test('스켈레톤 표(' + tab + '): 머리는 진짜 글자, 몸통은 막대 7줄·8칸, 값 글자·빈 문구 없음', function () {
    const h = ch.skeletonTableHtml(tab);
    assert.ok(h.indexOf(ch.headHtml(tab)) === 0, '머리는 목록과 같은 머리');
    assert.ok(h.indexOf('<th scope="col" class="c">끝난 날') > 0);
    assert.strictEqual(count(h, '<tr class="sk-row">'), 7);
    assert.strictEqual(count(h, '<tbody class="sk-rows" aria-hidden="true">'), 1);
    const row = h.split('<tr class="sk-row">')[1].split('</tr>')[0];
    assert.strictEqual(count(row, '<td'), 8);
    assert.ok(count(row, 'sk-stack') >= 3, '두 줄 칸은 막대 두 줄');
    assert.strictEqual(count(row, 'class="sk-chip"'), 1, '결과 칸은 칩 하나');
    assert.ok(h.indexOf('ch-empty') < 0 && h.indexOf(ch.MSG.empty) < 0 && h.indexOf(ch.MSG.loading) < 0);
  });
  test('목록 표(' + tab + '): 머리를 headHtml로 쓰고 0건이면 0건 문구 한 종류만(스켈레톤 없음)', function () {
    const h = ch.tableHtml(tab, [], false);
    assert.ok(h.indexOf(ch.headHtml(tab)) === 0);
    assert.ok(h.indexOf('ch-empty') > 0 && h.indexOf('sk-row') < 0);
  });
});

test('상단 띠: 로딩에는 글자가 없고(빈 문자열), 오류·권한 없음은 그대로', function () {
  assert.strictEqual(ch.bandHtml('loading', null, ''), '');
  assert.ok(ch.bandHtml('error', null, '').indexOf(ch.MSG.loadErr) > 0 && ch.bandHtml('error', null, '').indexOf('data-act="retry"') > 0);
  assert.ok(ch.bandHtml('denied', null, '').indexOf(ch.MSG.denied) > 0);
});

test('화면낭독기 문구: 탭 이름에 맞게 \'을\' 붙는다', function () {
  assert.strictEqual(skel.srText('제안 준비이력'), '제안 준비이력을 불러오는 중입니다.');
  assert.strictEqual(skel.srText('제안서 작업이력'), '제안서 작업이력을 불러오는 중입니다.');
});

test('소스 연결: 로딩 중 표는 스켈레톤, 범위 전환은 switch, 목록 GET은 시간 제한, 끝나면 gate 종료', function () {
  assert.ok(/if \(S\.view === 'loading'\) \{ tb\.innerHTML = ch\.skeletonTableHtml\(S\.tab\)/.test(SRC));
  assert.ok(SRC.indexOf("load('refresh', 'switch')") > 0, '범위 전환');
  assert.ok(/mode === 'switch' && S\.data && S\.view === 'ok'\) \{ g\.start\('switch'\)/.test(SRC));
  assert.ok(SRC.indexOf("g.start('first')") > 0);
  assert.ok(/getJson\(url, button, true\)/.test(SRC) && SRC.indexOf('skel.timedFetch') > 0);
  assert.ok(/function done\(my, r\) \{\n    if \(my !== seq \|\| !host \|\| !S\) return;\n    endGate\(\);/.test(SRC));
  assert.ok(/ch\.unmount = function \(\) \{\n    seq \+= 1;\n    endGate\(\);/.test(SRC));
});

test('gate: 범위 전환은 150ms 안에 끝나면 스켈레톤을 한 번도 그리지 않는다', function () {
  const q = []; let shown = 0, busy = [];
  const g = skel.gate({ busy: function (on) { busy.push(on); }, show: function () { shown += 1; },
    setT: function (fn, ms) { q.push({ fn: fn, ms: ms }); return q.length; }, clearT: function (id) { q[id - 1] = null; } });
  g.start('switch'); assert.strictEqual(shown, 0);
  assert.strictEqual(g.end(), false);
  q.forEach(function (x) { if (x) x.fn(); });
  assert.strictEqual(shown, 0); assert.deepStrictEqual(busy, [true, false]);
});
