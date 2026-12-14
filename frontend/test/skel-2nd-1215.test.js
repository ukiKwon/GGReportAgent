// 스켈레톤 로딩 2차(사용자 12-15) — 이사회 자료·결재 검토 공용, 임원 시작화면, 협약 성과, 사업계획, 이사회 회의록(목록·상세만).
// 규칙: 아는 것(표 머리·제목·이름표)은 진짜 글자, 값 자리만 막대 · 몸통엔 한 종류만 · 화면낭독기 문구 '{대상}을 불러오는 중입니다.' · 보이는 '불러오는 중…' 글자 없음.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const mat = require('../js/board-material.js');
const eh = require('../js/exechome.js');
const results = require('../js/results.js');
const plans = require('../js/plans.js');

function src(name) { return fs.readFileSync(path.join(__dirname, '..', 'js', name), 'utf8').replace(/\r\n/g, '\n'); }
function count(h, re) { return (h.match(re) || []).length; }
function noSk(h) { return h.indexOf('sk-row') < 0 && h.indexOf('sk-item') < 0 && h.indexOf('data-sk-sr') < 0 && h.indexOf('sk-line') < 0 && h.indexOf('sk-chip') < 0 && h.indexOf('sk-fig') < 0; }
function noVisibleWait(h) { return h.replace(/<p class="sr-only"[^>]*>[^<]*<\/p>/g, '').indexOf('불러오는 중') < 0 && h.indexOf('…') < 0; }

test('이사회 자료 목록: 불러오는 중이면 머리는 진짜·막대 6줄·낭독 문구, 끝 상태엔 흔적 없음', function () {
  ['idle', 'loading'].forEach(function (st) {
    const h = mat.resultHtml({ status: st, items: [] }, {});
    assert.strictEqual(count(h, /<tr class="sk-row">/g), 6, st);
    assert.ok(h.indexOf('<th scope="col">기관명</th>') > 0 && h.indexOf('최근 수정일') > 0, '머리는 진짜');
    assert.ok(h.indexOf('이사회 자료 목록을 불러오는 중입니다.') > 0 && noVisibleWait(h));
    assert.ok(h.indexOf('wf-empty') < 0 && h.indexOf('class="emp"') < 0, '몸통에 로딩만');
  });
  assert.ok(mat.resultHtml({ status: 'ready', items: [], truncated: false }, { mine: null }).indexOf('sk-row') > 0, '담당 수를 아직 모르면 로딩');
  assert.ok(noSk(mat.resultHtml({ status: 'error', items: [] }, {})));
  assert.ok(noSk(mat.resultHtml({ status: 'ready', items: [] }, { isHead: true })));
});

test('이사회 자료 상세·탭 패널·결재 검토 공용 loadingHtml: 막대 5줄 + 낭독 문구, 보이는 로딩 글자 없음, 쓰는 자리 5곳 유지', function () {
  assert.strictEqual(count(mat.loadingHtml, /class="sk-item/g), 5);
  assert.ok(mat.loadingHtml.indexOf('이사회 자료를 불러오는 중입니다.') > 0 && noVisibleWait(mat.loadingHtml));
  assert.ok(mat.loadingHtml.indexOf('aria-hidden="true"') > 0, '막대 목록은 낭독에서 뺀다');
  const M = src('board-material.js'), A = src('approvals.js');
  assert.strictEqual(count(M, /= mat\.loadingHtml/g), 3, '상세(bd-mat)·버전 이력·작업 이력');
  assert.ok(A.indexOf('+ m.loadingHtml +') > 0, '결재 검토도 같은 상수');
  assert.ok(M.indexOf('불러오는 중…') < 0, '옛 보이는 로딩 글자 없음');
});

test('임원 시작화면: 기관별 일정·주요 일정·기관 요약 창의 로딩은 표 머리 진짜 + 막대 7줄(요약 창 4줄)', function () {
  const c = eh.casesLoadingHtml();
  assert.strictEqual(count(c, /<tr class="sk-row">/g), 7);
  assert.ok(c.indexOf('<th scope="col">기관</th>') > 0 && c.indexOf('다음 주요 일정') > 0 && c.indexOf('<th scope="row">') > 0);
  assert.ok(c.indexOf('기관별 일정을 불러오는 중입니다.') > 0 && noVisibleWait(c) && c.indexOf('db-state') < 0);
  const e = eh.eventsLoadingHtml();
  assert.strictEqual(count(e, /<tr class="sk-row">/g), 7);
  assert.ok(e.indexOf('colspan="3" class="eh-grp">참석') > 0 && e.indexOf('<th scope="col">부장</th>') > 0);
  assert.ok(e.indexOf('주요 일정을 불러오는 중입니다.') > 0 && noVisibleWait(e));
  const m = { name: '가나시청', rows: [], loading: true, hasCase: false };
  const s = eh.summaryInnerHtml(m);
  assert.strictEqual(count(s, /<tr class="sk-row">/g), 4);
  assert.ok(s.indexOf('<th scope="col">오늘 기준</th>') > 0 && s.indexOf('일정을 불러오는 중입니다.') > 0 && s.indexOf('잡힌 일정이 없습니다') < 0 && s.indexOf('rnote" role="alert"') < 0);
  assert.ok(noSk(eh.summaryInnerHtml({ name: '가나시청', rows: [], loading: false, hasCase: false })), '끝나면 흔적 없음');
});

test('임원 시작화면 소스: 로딩일 때만 스켈레톤을 쓰고 range는 비운다, 오류 경로(errorHtml)는 그대로', function () {
  const S = src('exechome.js');
  assert.ok(S.indexOf("body.innerHTML = eh.casesLoadingHtml(); if (range) range.innerHTML = '';") > 0);
  assert.ok(S.indexOf("body.innerHTML = eh.eventsLoadingHtml(); if (range) range.innerHTML = '';") > 0);
  assert.ok(S.indexOf("eh.errorHtml(S.err, '기관별 일정을')") > 0 && S.indexOf("eh.errorHtml(S.err, '주요 일정을')") > 0);
  assert.ok(S.indexOf('<p class="db-state">불러오는 중입니다…</p>') < 0);
});

test('협약 성과: 요약 띠는 이름표 진짜 + 값 막대, 기관별 표는 머리 진짜 + 막대 6줄, 낭독 문구 한 번', function () {
  const b = results.loadingHtml();
  assert.ok(b.indexOf('>달성률<') > 0 && b.indexOf('>결과 미확정<') > 0 && count(b, /class="sk-fig"/g) === 4);
  assert.strictEqual(count(b, /협약 성과를 불러오는 중입니다\./g), 1);
  assert.ok(noVisibleWait(b) && b.indexOf('db-state') < 0);
  const t = results.loadingTableHtml();
  assert.strictEqual(count(t, /<tr class="sk-row">/g), 6);
  assert.ok(t.indexOf('<th scope="col">확정 금고 은행</th>') > 0 && t.indexOf('data-sk-sr') < 0, '낭독 문구는 띠 쪽에만');
  const S = src('results.js');
  assert.ok(S.indexOf("setHtml('rs-tbl', results.loadingTableHtml())") > 0);
  assert.ok(S.indexOf("setHtml('rs-band', (S.err || results.errorView({ code: 0 })).html);\n    setHtml('rs-bar', ''); setHtml('rs-fil', ''); setHtml('rs-tbl', '');") > 0, '오류면 표 자리도 비운다');
});

test('사업계획: 상세는 제목·절 이름 진짜 + 칩·본문 막대, 현황 절은 이름표 진짜 + 칩 막대, 960 사유 한 줄은 그대로', function () {
  const d = plans.detailHtml({ status: 'loading' }, { name: '가나시청' });
  assert.ok(d.indexOf('>가나시청</h2>') > 0 && d.indexOf('<h3>사업계획</h3>') > 0 && count(d, /class="sk-item/g) === 4 && d.indexOf('sk-chip') > 0);
  assert.ok(d.indexOf('사업계획을 불러오는 중입니다.') > 0 && noVisibleWait(d) && d.indexOf('db-state') < 0);
  ['offline', 'denied', 'notfound', 'error', 'noid'].forEach(function (st) { assert.ok(noSk(plans.detailHtml({ status: st, code: 500 }, { name: '가나시청' })), st); });
  plans.resetStatus();
  plans.menuCheck = function () { return true; };
  try {
    const h = plans.sectionInner('jongno', 'db-name');
    assert.ok(h.indexOf('<h3>사업계획</h3>') >= 0 && h.indexOf('<dt>자료</dt>') > 0 && h.indexOf('sk-chip') > 0);
    assert.ok(h.indexOf('사업계획 현황을 불러오는 중입니다.') > 0 && noVisibleWait(h));
    plans.applyStatus({ today: '2026-11-16', items: [{ institution_id: 'jongno', item_count: 3, period_ended: false, stale: false }] });
    assert.ok(noSk(plans.sectionInner('jongno', 'db-name')), '받은 뒤엔 흔적 없음');
  } finally { plans.menuCheck = null; plans.resetStatus(); }
  assert.ok(src('plans.js').indexOf("'목표·관심 기관을 불러오는 중입니다.'") > 0, '960 사유 한 줄은 제외');
});

test('이사회 회의록: 목록·상세 로딩만 스켈레톤(DOM), 작은 절 세 곳은 statusP 그대로, 문자열 주입 없음', function () {
  const S = src('board-minutes.js');
  assert.ok(S.indexOf("if (L.status === 'loading' || L.status === 'idle') skList(r);") > 0);
  assert.ok(S.indexOf("if (cur.status === 'loading') skDetail(r);") > 0);
  assert.strictEqual(count(S, /statusP\('불러오는 중…'\)/g), 3, '909·1486·1604 근처 작은 절은 그대로');
  assert.ok(S.indexOf('innerHTML') < 0 && S.indexOf('insertAdjacentHTML') < 0);
  const list = S.slice(S.indexOf('function skList'), S.indexOf('function skDetail'));
  assert.ok(list.indexOf("skSr('회의록 목록')") > 0 && list.indexOf('tblHead()') > 0 && list.indexOf("'sk-rows'") > 0 && list.indexOf('i < 6') > 0);
  const detail = S.slice(S.indexOf('function skDetail'), S.indexOf('function buildMark'));
  assert.ok(detail.indexOf("skSr('회의록')") > 0 && detail.indexOf("'mn-meta'") > 0);
  assert.ok(S.slice(S.indexOf('function tblHead'), S.indexOf('function buildTable')).indexOf("['회의일', '제목', '길이', '발언', '올린 사람']") > 0, '머리는 진짜 표와 같은 함수');
  assert.ok(S.indexOf('errP(L.err') > 0 && S.indexOf("T.EMPTY_LIST") > 0, '오류·0건 경로 유지');
});

test('회의록 skList·skDetail: 가짜 DOM에서 그려 보면 머리 5칸·막대 6줄·낭독 문구 하나', function () {
  const mkNode = function (tag) {
    return { tagName: String(tag).toUpperCase(), className: '', textContent: '', children: [], attrs: {},
      appendChild: function (c) { this.children.push(c); return c; }, setAttribute: function (k, v) { this.attrs[k] = v; } };
  };
  const hadDoc = Object.prototype.hasOwnProperty.call(globalThis, 'document'), prevDoc = globalThis.document;
  globalThis.document = { createElement: mkNode, createTextNode: function (t) { return { nodeType: 3, textContent: t }; }, getElementById: function () { return null; } };
  try {
  delete require.cache[require.resolve('../js/board-minutes.js')];
  const mn = require('../js/board-minutes.js');
  let loadHits = 0;
  const c = mn.createController({ doFetch: function () { loadHits += 1; return new Promise(function () {}); }, epoch: function () { return 0; },
    me: function () { return { emp: '1', name: 'n', role: '영업팀장' }; }, msg: function () {} });
  assert.ok(c && typeof c.probe === 'function');
  assert.strictEqual(loadHits, 0);
  // 컨트롤러 안 함수는 밖에서 부를 수 없으므로 소스 조각을 같은 구성으로 평가한다
  const S = src('board-minutes.js');
  const a = S.indexOf('    function skBar'), b = S.indexOf('    function buildMark');
  const t = S.indexOf('    function tblHead'), u = S.indexOf('    function buildTable');
  const f = new Function('el', 'skel', S.slice(a, b) + '\n' + S.slice(t, u) + '\nreturn { skList: skList, skDetail: skDetail };');
  const el = function (tag, cls, text) { const n = mkNode(tag); if (cls) n.className = cls; if (text != null) n.textContent = String(text); return n; };
  const api = f(el, require('../js/skel.js'));
  const r = mkNode('div'); api.skList(r);
  const sr = r.children[0], tbl = r.children[1];
  assert.strictEqual(sr.textContent, '회의록 목록을 불러오는 중입니다.');
  const heads = tbl.children[0].children[0].children.map(function (x) { return x.textContent; });
  assert.deepStrictEqual(heads, ['회의일', '제목', '길이', '발언', '올린 사람']);
  const tb = tbl.children[1];
  assert.strictEqual(tb.className, 'sk-rows'); assert.strictEqual(tb.attrs['aria-hidden'], 'true');
  assert.strictEqual(tb.children.length, 6);
  assert.ok(tb.children.every(function (tr) { return tr.className === 'sk-row' && tr.children.length === 5 && /^width:\d+%$/.test(tr.children[0].children[0].attrs.style); }));
  const r2 = mkNode('div'); api.skDetail(r2);
  assert.strictEqual(r2.children[0].textContent, '회의록을 불러오는 중입니다.');
  assert.strictEqual(r2.children[1].className, 'mn-meta'); assert.strictEqual(r2.children[1].children.length, 5);
  assert.strictEqual(r2.children[2].children.length, 5);
  } finally {
    if (hadDoc) globalThis.document = prevDoc; else delete globalThis.document;   // 다른 시험에 가짜 document를 남기지 않는다
    delete require.cache[require.resolve('../js/board-minutes.js')];
  }
});

test('P3-1 낭독 문구가 aria-busy 틀 안에 갇히지 않는다: 임원 시작화면·협약 성과·사업계획', function () {
  const E = src('exechome.js');
  assert.strictEqual(count(E, /body\.setAttribute\('aria-busy', S\.view === 'loading'/g), 0, '임원 시작화면 본문 틀은 로딩 중 busy를 걸지 않는다');
  assert.strictEqual(count(E, /body\.setAttribute\('aria-busy', 'false'\)/g), 2);
  const R = src('results.js');
  assert.ok(/aria-busy',\s*S\.view === 'loading' && !!S\.data \?/.test(R), '협약 성과: 옛 표가 있을 때만 busy');
  const d = plans.detailHtml({ status: 'loading' }, { name: '가나시청' });
  assert.ok(d.indexOf('사업계획을 불러오는 중입니다.') > 0 && !/<section[^>]*aria-busy/.test(d), '사업계획 로딩 절에는 busy가 없다');
});

test('P3-2 이력 목록 done(): 모달이 열려 있으면 포커스를 옮기지 않는다', function () {
  const C = src('casehistory.js');
  const a = C.indexOf('function done(my, r)'), b = C.indexOf('// ── 상세');
  const d = C.slice(a, b);
  const m = d.indexOf('modalOpen');
  assert.ok(m > 0 && /!!DG/.test(d) && d.indexOf('[role="dialog"]') > 0, 'DG 또는 dialog 안 포커스를 본다');
  assert.ok(m < d.indexOf('t.focus()') && m < d.indexOf('e.focus()'), '포커스 이동보다 먼저 판단');
});

test('P3-3 이력 상세로 가면 8초 띠·낭독 문구를 거둔다(endGate)', function () {
  const C = src('casehistory.js');
  const a = C.indexOf('function paintDetail'), b = C.indexOf('function focusDetail');
  const d = C.slice(a, b);
  assert.ok(/if \(on\) endGate\(\)/.test(d));
});
