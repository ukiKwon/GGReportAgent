// 제안 준비 현황 스켈레톤 12-16: (B) 대시보드 첫 진입에도 영업 표 전체 열 · (A) 기관 상세 로딩 스켈레톤.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const skel = require('../js/skel.js');
const pb = require('../js/prepboard.js');
const pt = require('../js/preptask.js');

const PREP = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');
const count = function (s, re) { return (s.match(re) || []).length; };

test('B: B.head 없는 첫 로드 스켈레톤도 영업 표 전체 열 수 — 머리 th·colgroup col·몸통 td가 같은 수', function () {
  const h = pb.skeletonHtml(null, 5);
  const infos = pb.colInfos(pb.viewColumns(pb.DEFAULT_COLUMNS), pb.DEFAULT_GROUPS);
  assert.ok(infos.length >= 30, '기관 열만이 아니다');
  assert.strictEqual(count(h, /<col /g), infos.length + 1, 'colgroup = 기관 + 모든 칸');
  const row = h.split('<tr class="sk-row">')[1];
  assert.strictEqual(count(row, /<t[hd][ >]/g), infos.length + 1, '몸통 한 줄도 같은 칸 수');
  assert.ok(h.indexOf('>이사회</th>') > 0 && h.indexOf('>협약식</th>') > 0 && h.indexOf('>개최일</th>') > 0, '머리는 진짜 글자(묶음·마지막 칸·끼운 개최일)');
  assert.ok(h.indexOf('class="c-notice"') > 0 && h.indexOf('class="c-dl"') > 0, '칸 너비 종류도 진짜 표와 같다');
  assert.ok(h.indexOf('sk-head') < 0 && h.indexOf('pb-it') < 0);
});

test('B: 기본 열은 응답이 줄 열과 같은 구조 — 서버 PrepBoardColumns.SHOWN 코드 순서와 일치, 응답 표(tableHtml)와 col 수 동일', function () {
  const j = fs.readFileSync(path.join(__dirname, '..', '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'service', 'PrepBoardColumns.java'), 'utf8');
  const codes = [];
  j.replace(/new Col\("([A-Z_]+)"/g, function (_, c) { codes.push(c); return ''; });
  const shown = codes.filter(function (c) { return c !== 'PRESENT_DOC' && c !== 'RATE_PRE'; });
  assert.deepStrictEqual(pb.DEFAULT_COLUMNS.map(function (c) { return c.col_cd; }), shown);
  const real = pb.tableHtml({ columns: pb.viewColumns(pb.DEFAULT_COLUMNS), groups: pb.DEFAULT_GROUPS, marks: [], rows: [], today: '2026-12-16' });
  assert.strictEqual(count(pb.skeletonHtml(null, 5), /<col /g), count(real, /<col /g));
  const part = function (s) { return s.slice(s.indexOf('<colgroup'), s.indexOf('</thead>')); };
  assert.strictEqual(part(pb.skeletonHtml(null, 5)), part(real), '열 너비·머리 마크업이 응답 표와 같다');
});

test('B: 열을 아는 head가 있으면 그 열을 그대로, 전산 view는 전산 스켈레톤', function () {
  const cols = [{ col_cd: 'A', label: '가', group: null, kind: 'MANUAL', editable: true }];
  const h = pb.skeletonHtml({ columns: cols, groups: {} }, 5);
  assert.strictEqual(count(h, /<col /g), 2);
  assert.ok(pb.skeletonHtml({ view: 'IT', columns: [] }, 5).indexOf('pb-it') > 0);
});

test('A: 상세 로딩 스켈레톤 — 기관 이름·구간 이름은 진짜 글자, 단계 목록·본문 카드는 막대, 장식은 aria-hidden', function () {
  const h = pt.caseSkeletonHtml('강남구 <청>');
  assert.ok(h.indexOf('<h2 id="pp-case-title" class="tm-title" tabindex="-1">강남구 &lt;청&gt;</h2>') > 0, '이름은 이스케이프된 진짜 제목');
  ['제안 사전준비', '제안서 작성', '협약 및 사후 관리'].forEach(function (n) { assert.ok(h.indexOf('>' + n + '</span>') > 0, n); });
  assert.strictEqual(count(h, /class="ts-phase sk-item"/g), 3);
  assert.strictEqual(count(h, /<li class="sk-item ts-step">/g), pt.SK_STEPS);
  assert.ok(h.indexOf('class="ts-detail sk-detail"') > 0 && h.indexOf('class="ts-body sk-body" aria-hidden="true"') > 0 && h.indexOf('<nav class="ts-steps" aria-hidden="true">') > 0);
  assert.ok(count(h, /class="sk-line"/g) >= 15 && h.indexOf('sk-chips') > 0);
  assert.ok(h.indexOf('불러오는 중') < 0 && h.indexOf('…') < 0, '보이는 로딩 글자 없음');
  assert.ok(h.indexOf('<button') < 0 && h.indexOf('data-act') < 0, '누를 것 없음');
});

test('A: paintCase 로딩 분기는 #pp-case에 aria-busy+틀 밖 낭독 문구(skel.sync), 끝나면 뗀다 · loadDetail은 gate로 8초 띠', function () {
  assert.ok(PREP.indexOf("skel.sync(box, true, '제안 준비 상세')") > 0 && PREP.indexOf('caseSkeletonHtml(caseName())') > 0);
  assert.strictEqual(count(PREP, /skel\.sync\(box, false\)/g), 2, '선택 없음·응답 뒤 두 곳에서 busy 해제');
  assert.ok(PREP.indexOf("box.setAttribute('aria-busy', 'true')") < 0, '옛 직접 busy 호출 없음');
  assert.ok(/S\.dGate = skel\.gate\(\{ slow: function \(on\) \{ skel\.slowBand\(el\('pp-case'\), on\); \} \}\)/.test(PREP) && PREP.indexOf("S.dGate.start('first')") > 0);
  assert.strictEqual(count(PREP, /S\.dGate\.end\(\)/g), 2, '성공·실패 모두 gate 종료');
  // 가짜 틀로 sync 동작: busy → aria-busy=true + 낭독 p 1개, 해제 → false + p 제거
  const log = [];
  const sib = { hasAttribute: function (a) { return a === 'data-sk-sr'; }, parentNode: { removeChild: function () { log.push('rm'); } } };
  const frame = { attrs: {}, previousElementSibling: null, parentNode: {}, setAttribute: function (k, v) { this.attrs[k] = v; }, insertAdjacentHTML: function (w, html) { log.push(html); this.previousElementSibling = sib; } };
  skel.sync(frame, true, '제안 준비 상세');
  assert.strictEqual(frame.attrs['aria-busy'], 'true');
  assert.ok(log[0].indexOf('제안 준비 상세를 불러오는 중입니다.') > 0 && log[0].indexOf('data-sk-sr') > 0);
  skel.sync(frame, false);
  assert.strictEqual(frame.attrs['aria-busy'], 'false'); assert.strictEqual(log[1], 'rm');
});
