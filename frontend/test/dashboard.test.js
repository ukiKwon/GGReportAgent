// 입찰 현황판(NEXT 77 1단계) 순수 부분: 구간 경계·경과/미상·중복 제거·필터·약정 확인 수·진행 건수·버튼 행렬·이스케이프·CSS 규칙.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const ROOT = path.join(__dirname, '..');
const logic = require('../js/logic.js');
const dash = require('../js/dashboard.js');

const TODAY = new Date('2026-11-11T00:00:00');   // 로컬 자정

function plus(days) {
  const d = new Date(TODAY.getFullYear(), TODAY.getMonth(), TODAY.getDate() + days);
  return logic.localDateStr(d);
}
function rec(name, region, days, extra) {
  return Object.assign({ name: name, region: region, type: '지자체', contractEnd: days === null ? null : plus(days), confirmed: true }, extra || {});
}

// ── 구간 경계 ──────────────────────────────────────────────────────
test('1년 경계: 0 포함·365 포함·366은 1년 뒤(later)', function () {
  const days = [0, 30, 31, 90, 91, 180, 181, 182, 183, 365, 366];
  // 추정(confirmed:false)으로 둔다 — 확정 공고가 오늘 난 곳(0일)은 '진행 중'이라 예정에 들지 않는다(2026-11-12).
  const list = days.map(function (d) { return rec('기관' + d, '11', d, { confirmed: false }); });
  const m = dash.model(list, TODAY);
  assert.strictEqual(m.upcoming.length, 10);
  assert.strictEqual(m.beyondN, 1);
  assert.strictEqual(m.later.length, 1);
  assert.strictEqual(m.later[0].days, 366);
  assert.strictEqual(m.upcoming[0].days, 0);                 // D-day는 1년 안
  assert.deepStrictEqual(m.upcoming.map(function (u) { return u.days; }), [0, 30, 31, 90, 91, 180, 181, 182, 183, 365]);
});

test('빨강/주황 경계: 182일은 urgent, 183일은 soon, 막대 칸에서 6개월 안·밖으로 갈린다', function () {
  const m = dash.model([rec('가', '11', 182), rec('나', '11', 183)], TODAY);
  assert.strictEqual(m.upcoming[0].band, 'urgent');
  assert.strictEqual(m.upcoming[1].band, 'soon');
  assert.strictEqual(dash.kqSeg(182), 'm6');
  assert.strictEqual(dash.kqSeg(183), '');
});

// ── 기간 버튼(NEXT 77 재설계) ──────────────────────────────────────
test('WINDOWS 매핑·기본 6·잘못된 키는 6', function () {
  assert.deepStrictEqual([dash.WINDOWS['3'], dash.WINDOWS['6'], dash.WINDOWS['12'], dash.WINDOWS.all], [91, 182, 365, Infinity]);
  assert.strictEqual(dash.DEFAULT_WINDOW, '6');
  assert.strictEqual(dash.windowKey('12'), '12');
  ['', 'x', undefined, null, '7', 6].forEach(function (k) { assert.strictEqual(dash.windowKey(k), '6'); });
});

test('windowItems 경계: 6개월은 182 포함·183 제외·0 포함, 전체는 1년 뒤도 포함', function () {
  const list = [0, 91, 92, 182, 183, 365, 366, 900].map(function (d) { return rec('기관' + d, '11', d, { confirmed: false }); });
  const m = dash.model(list, TODAY);
  const days = function (k) { return dash.windowItems(m, k).map(function (u) { return u.days; }); };
  assert.deepStrictEqual(days('6'), [0, 91, 92, 182]);
  assert.deepStrictEqual(days('3'), [0, 91]);
  assert.deepStrictEqual(days('12'), [0, 91, 92, 182, 183, 365]);
  assert.deepStrictEqual(days('all'), [0, 91, 92, 182, 183, 365, 366, 900]);
  assert.deepStrictEqual(days('zzz'), [0, 91, 92, 182]);       // 잘못된 키 = 6개월
});

test('moreHint: 6 → 183~365 수·다음 12, 12 → 1년 뒤 수·다음 all, all·0곳 → null', function () {
  const m = dash.model([5, 100, 183, 200, 365, 366, 400, 500].map(function (d) { return rec('기관' + d, '11', d); }), TODAY);
  const h6 = dash.moreHint(m, '6');
  assert.strictEqual(h6.n, 3); assert.strictEqual(h6.next, '12');                    // 183·200·365
  assert.ok(h6.text.indexOf('6개월 뒤 1년 안에 3곳이 더 있습니다.') === 0 && h6.button === '1년으로 넓히기');
  const h12 = dash.moreHint(m, '12');
  assert.strictEqual(h12.n, 3); assert.strictEqual(h12.next, 'all');
  assert.ok(h12.text.indexOf('1년 뒤에 3곳이 더 있습니다.') === 0 && h12.button === '전체 보기');
  assert.strictEqual(dash.moreHint(m, 'all'), null);
  assert.strictEqual(dash.moreHint(dash.model([rec('가', '11', 10)], TODAY), '6'), null);
  assert.ok(dash.moreHintHtml(h6).indexOf('id="db-widen"') >= 0 && dash.moreHintHtml(h6).indexOf('data-win="12"') >= 0);
  assert.strictEqual(dash.moreHintHtml(null), '');
});

test('moreHint: 지역 조건을 함께 건다', function () {
  const m = dash.model([rec('가', '11', 200), rec('나', '26', 210)], TODAY);
  assert.strictEqual(dash.moreHint(m, '6').n, 2);
  assert.strictEqual(dash.moreHint(m, '6', { region: '26' }).n, 1);
});

test('상세 날짜 근거: 약정 만료 기준 추정 문구', function () {
  const T = new Date(2026, 10, 11);
  const m = dash.model([{ name: '가', region: '11', type: '지자체', contractExpiry: '2027-06-30' }], T);
  if (m.upcoming.length) assert.ok(dash.paneHtml(m.upcoming[0], { act: 'none', today: T }).indexOf('약정 만료일의 6개월 전으로 추정') >= 0);
});

// ── 제안 진행 단계(D2) ─────────────────────────────────────────────
test('stageCounts: CANCELLED 제외·기관 중복 제거(앞선 단계)·승인 대기는 제안 준비의 보조 숫자', function () {
  const preps = [
    { institution_id: 'A', state_cd: 'CONFIRMED' }, { institution_id: 'A', state_cd: 'WRITABLE' },
    { institution_id: 'B', state_cd: 'OPEN_PENDING' }, { institution_id: 'C', state_cd: 'IN_PROGRESS' },
    { institution_id: 'D', state_cd: 'APPROVAL_PENDING' }, { institution_id: 'E', state_cd: 'WRITING' },
    { institution_id: 'F', state_cd: 'CANCELLED' }, { institution_id: 'G', state_cd: 'CONFIRMED' }];
  const overview = { items: [{ institution_id: 'H', state: 'RUNNING', done: false }, { institution_id: 'E', state: 'RUNNING', done: false },
    { institution_id: 'I', state: 'NONE', done: false }, { institution_id: 'J', state: 'RUNNING', done: true }] };
  const r = dash.stageCounts(preps, overview);
  assert.deepStrictEqual(r.stages.map(function (s) { return s.n; }), [2, 5, 0, 0, 0]);   // 준비 전 B·G · 제안 준비 A·C·D·E+H
  assert.strictEqual(r.total, 7);
  assert.deepStrictEqual(r.stages.map(function (s) { return s.unknown; }), [undefined, undefined, undefined, undefined, undefined]);
  assert.strictEqual(r.stages[1].appr, 1);   // D = 사전준비 승인 대기
  assert.strictEqual(r.onlyWriting, false);
  assert.strictEqual(r.total, dash.progressCount(preps, overview).total);               // 기존 합계와 같다
});

test('stageCounts·pushStage: phase_cd 5값이 칸을 정하고, 없으면 state_cd, 같은 기관은 더 나간 칸', function () {
  const cds = ['BEFORE_START', 'PREPARING', 'INTERNAL_APPROVAL', 'AFTER_SUBMIT', 'CONTRACTED'];
  assert.deepStrictEqual(cds.map(function (c) { return dash.pushStage({ state_cd: 'IN_PROGRESS', phase_cd: c }).stage; }), [0, 1, 2, 3, 4]);
  assert.deepStrictEqual(dash.pushStage({ state_cd: 'IN_PROGRESS', phase_cd: null }), { stage: 1, sub: '' });
  assert.deepStrictEqual(dash.pushStage({ phase_cd: 'AFTER_SUBMIT', phase_sub_cd: 'NOT_CONTRACTED' }), { stage: 3, sub: '미협약' });
  const r = dash.stageCounts([{ institution_id: 'A', state_cd: 'APPROVAL_PENDING', phase_cd: 'INTERNAL_APPROVAL' }, { institution_id: 'A', state_cd: 'CONFIRMED', phase_cd: 'BEFORE_START' },
    { institution_id: 'B', state_cd: 'WRITING', phase_cd: 'CONTRACTED' }], []);
  assert.deepStrictEqual(r.stages.map(function (s) { return s.n; }), [0, 0, 1, 0, 1]);
  assert.strictEqual(r.stages[1].appr, 0);
});

test('stageCounts: /preps 없는 역할은 제안서 작성만, 둘 다 없으면 null', function () {
  const ov = [{ id: 'C', state: 'RUNNING', done: false }, { id: 'F', state: 'RUNNING', done: false }];
  const r = dash.stageCounts(null, ov);
  assert.strictEqual(r.onlyWriting, true); assert.strictEqual(r.stages[1].n, 2); assert.strictEqual(r.total, 2);
  assert.strictEqual(dash.stageCounts(null, null), null);
  const html = dash.stageCardHtml({ state: 'ok', stages: r });
  assert.ok(html.indexOf('단계별 건수는 영업팀·영업팀장·영업부장에게 보입니다.') >= 0);
  assert.strictEqual(html.indexOf('개설 승인 대기'), -1);
  assert.ok(html.indexOf('<dt>제안 준비</dt>') >= 0);
});

test('stageCardHtml: dl 구조·막대 aria-hidden·상태 문구', function () {
  const r = dash.stageCounts([{ institution_id: 'A', state_cd: 'OPEN_PENDING' }, { institution_id: 'B', state_cd: 'CONFIRMED' }], []);
  const html = dash.stageCardHtml({ state: 'ok', stages: r });
  assert.ok(html.indexOf('<dl class="stg">') >= 0 && html.indexOf('<dt>공고 전</dt>') >= 0 && html.indexOf('합계 <b>2</b>건') >= 0);
  assert.ok(html.indexOf('class="bw" aria-hidden="true"') >= 0);
  assert.strictEqual((html.match(/class="b g"/g) || []).length, 0);                 // 주황 게이트 표시는 없앴다(승인 대기는 제안 준비의 보조 숫자)
  assert.ok(html.indexOf('아직 셀 수 없음') < 0 && html.indexOf('<b aria-hidden="true">—</b>') < 0);
  assert.ok(html.indexOf('class="b z"') >= 0);
  assert.ok(html.indexOf('같은 기관은 한 번만 셉니다.') >= 0);
  assert.ok(dash.stageCardHtml({ state: 'offline' }).indexOf('서버에 연결하면 보입니다.') >= 0);
  assert.ok(dash.stageCardHtml({ state: 'loading' }).indexOf('불러오는 중입니다') >= 0);
  assert.ok(dash.stageCardHtml({ state: 'denied', code: 403 }).indexOf('권한이 없습니다(403)') >= 0);
  assert.ok(dash.stageCardHtml({ state: 'error' }).indexOf('id="db-retry"') >= 0);
});

test('stageParts: 카드 껍데기 없이 body·total만(현황판 3열 머리가 쓴다) — stageCardHtml은 같은 조각을 감싸기만 한다', function () {
  const r = dash.stageCounts([{ institution_id: 'A', state_cd: 'OPEN_PENDING' }, { institution_id: 'B', state_cd: 'CONFIRMED' }], []);
  const parts = dash.stageParts({ state: 'ok', stages: r });
  assert.ok(parts.body.indexOf('<dl class="stg">') === 0 && parts.body.indexOf('같은 기관은 한 번만 셉니다.') > 0 && parts.body.indexOf('db-card') < 0);
  assert.strictEqual(parts.total, '<span class="tot">합계 <b>2</b>건</span>');
  assert.strictEqual(dash.stageCardHtml({ state: 'ok', stages: r }),
    '<section class="db-card" aria-labelledby="db-t2"><div class="db-h"><h2 id="db-t2">제안 진행 단계</h2>' + parts.total + '</div>' + parts.body + '</section>');
  ['offline', 'loading', 'denied', 'error'].forEach(function (s) { assert.strictEqual(dash.stageParts({ state: s }).total, '', s); });
  assert.ok(dash.stageParts({ state: 'offline' }).body.indexOf('서버에 연결하면 보입니다.') >= 0);
  assert.ok(dash.stageParts({ state: 'error' }).body.indexOf('id="db-retry"') >= 0);
  assert.ok(dash.stageParts().body.indexOf('서버에 연결하면 보입니다.') >= 0);                // 인자 없으면 offline
  assert.ok(dash.stageParts({ state: 'ok', stages: dash.stageCounts(null, [{ id: 'C', state: 'RUNNING', done: false }]) }).body.indexOf('단계별 건수는 영업팀·영업팀장·영업부장에게 보입니다.') >= 0);
});

test('dash.util: 현황판이 쓰는 actCtx·gateOpts를 내보낸다(상세 팝업과 같은 [제안 확정] 판정)', function () {
  assert.strictEqual(typeof dash.util.actCtx, 'function');
  assert.strictEqual(typeof dash.util.gateOpts, 'function');
  assert.strictEqual(typeof dash.util.actCtx().serverMode, 'boolean');
  assert.ok(dash.util.gateOpts().today instanceof Date);
});

// ── 약정 주기 막대(D4) ─────────────────────────────────────────────
test('termBar: lastBid 없으면 null, 비율 0~100, 추정이면 점선, 경과는 꽉 참', function () {
  const T = new Date(2026, 10, 11);
  const mk = function (extra) { return dash.model([rec('가', '11', 20, extra)], T).upcoming[0]; };
  assert.strictEqual(dash.termBar(mk(), T), null);                              // lastBid 없음
  assert.strictEqual(dash.termBar(mk({ lastBid: '2024-01-01' }), null), null);  // 오늘 없음
  const t = dash.termBar(mk({ lastBid: '2022-11-11', confirmed: false }), T);
  assert.ok(t.pct > 95 && t.pct < 100 && t.est === true && t.over === false);
  const conf = dash.termBar(mk({ lastBid: '2022-11-11', confirmed: true }), T);
  assert.strictEqual(conf.est, false);
  const future = dash.termBar(mk({ lastBid: '2030-01-01' }), T);                // 지난 금고 선정일이 미래 → 0으로 자른다
  assert.strictEqual(future.pct, 0);
  const over = dash.model([rec('경과', '11', -5, { lastBid: '2022-01-01', confirmed: false })], T).overdue[0];   // 확정이면 −5일은 '진행 중'
  const o = dash.termBar(over, T);
  assert.strictEqual(o.pct, 100); assert.strictEqual(o.over, true);
  const html = dash.termBarHtml(over, T);
  assert.ok(html.indexOf('term-stamp') < 0 && html.indexOf('role="img"') >= 0 && html.indexOf('D+5') >= 0);   // 도장은 머리의 D+n 하나만(막대 쪽 중복 제거)
  assert.ok(html.indexOf('class="db-term over"') >= 0);
  assert.ok(dash.termBarHtml(mk({ lastBid: '2022-11-11', confirmed: false }), T).indexOf('class="end est') >= 0);
  assert.strictEqual(dash.termBarHtml(mk(), T), '');
  assert.ok(dash.paneHtml(mk({ lastBid: '2022-11-11' }), { act: 'none', today: T }).indexOf('<h3>입찰 예정</h3><div class="db-term') >= 0);
});

// ── 국민은행 와플(D3) ──────────────────────────────────────────────
test('P3-3 와플: 칸 수 = 조사한 기관 수, 채운 칸 = 국민은행 수', function () {
  const h = dash.waffleHtml({ confirmed: 6, unconfirmed: 237, total: 243 });
  assert.strictEqual((h.match(/<i[ >]/g) || []).length, 243);
  assert.strictEqual((h.match(/<i class="k">/g) || []).length, 6);
  assert.ok(h.indexOf('role="img"') >= 0 && h.indexOf('지자체 243곳 중 국민은행이 금고 협약 중인 곳 6곳') >= 0 && h.indexOf('2026년 1월 1일 기준') >= 0);   // 11-17: 이름표는 '협약'
  const card = dash.kbCardHtml({ confirmed: 6, unconfirmed: 237, total: 243 });
  assert.ok(card.indexOf('국민은행 금고 협약') >= 0 && card.indexOf('국민은행 금고 약정') < 0 && card.indexOf('지자체 <b>243</b>곳 중 국민은행 <b>6</b>곳') >= 0);
  assert.ok(card.indexOf("목록의 '협약 예정(2027년부터)' 묶음에 있습니다.") >= 0);
  assert.ok(card.indexOf('다른 은행') >= 0 && card.indexOf('<span><i class="k"></i>국민은행</span>') >= 0 && card.indexOf('2026.1.1. 기준') >= 0);
  assert.ok(card.indexOf('아직 모름') < 0 && card.indexOf('미확인') < 0);
  // 가로 배치(11-17): 머리 줄에 숫자, 아래는 [와플 | 범례·안내]
  assert.ok(/class="db-card kb-card"/.test(card) && /<div class="db-h"><h2 id="db-t1">[^<]*<\/h2><p class="fig">[\s\S]*<\/p><\/div><div class="kb-body"><div class="waf"/.test(card) && card.indexOf('<div class="kb-side"><p class="lg">') > 0);
  // 숫자는 계산값 — 박지 않았다
  assert.ok(dash.kbCardHtml({ confirmed: 16, unconfirmed: 227, total: 243 }).indexOf('국민은행 <b>16</b>곳') >= 0);
  // 자료가 비면 와플 대신 안내 한 줄
  const emp = dash.kbCardHtml({ confirmed: 0, unconfirmed: 243, total: 243 }, { empty: true });
  assert.ok(emp.indexOf('국민은행 금고 자료를 불러오지 못했습니다. 화면을 새로 고치세요.') >= 0 && emp.indexOf('class="waf"') < 0 && emp.indexOf('다른 은행') < 0);
});

test('기간 버튼 마크업: 네이티브 라디오 4개·선택 1개·숨은 legend', function () {
  const h = dash.periodHtml('12');
  assert.strictEqual((h.match(/type="radio" name="db-per"/g) || []).length, 4);
  assert.ok(h.indexOf('value="12" checked') >= 0 && (h.match(/checked/g) || []).length === 1);
  ['3개월', '6개월', '1년', '전체'].forEach(function (t) { assert.ok(h.indexOf('<span>' + t + '</span>') >= 0); });
  assert.ok(h.indexOf('<legend class="sr-only">입찰 예정일 기간</legend>') === 0);
  assert.ok(dash.periodHtml('bad').indexOf('value="6" checked') >= 0);
  assert.ok(dash.groupLabel('6', 1).indexOf('6개월 안 <b>1</b>곳 · 가까운 순') === 0);
  assert.ok(dash.groupLabel('all', 9).indexOf('전체: 앞으로 입찰 <b>9</b>곳(날짜를 아는 곳)') === 0);
});

// ── 경과·미상·중복 제거 ────────────────────────────────────────────
test('경과·미상 집계와 기관 단위 중복 제거(수원 4구가 1곳)', function () {
  const list = [
    rec('수원시청', '41', 40), rec('수원시청', '41', 40), rec('수원시청', '41', 40), rec('수원시청', '41', 40),
    rec('경과시청', '11', -5, { confirmed: false }), rec('경과군청', '11', -1, { confirmed: false }),   // 확정이면 '진행 중'이라 경과가 아니다
    { name: '미상구청', region: '11', type: '지자체' },
  ];
  const m = dash.model(list, TODAY);
  assert.strictEqual(m.upcoming.length, 1);
  assert.strictEqual(m.overdue.length, 2);
  assert.strictEqual(m.overdue[0].days, 1);                  // 최근에 지난 순
  assert.strictEqual(m.overdue[0].overdue, true);
  assert.strictEqual(m.unknownN, 1);
  assert.strictEqual(m.total, 4);
});

test('확정·확인 중·자료 수정 집계', function () {
  const list = [
    rec('가', '11', 50, { updatedAt: '2026-11-01T10:00:00' }),
    rec('나', '11', 60, { confirmed: false, updatedAt: '2026-11-09' }),
    rec('관악구청', '11', 70),                                // 공고일 이름표 7곳 중 하나
  ];
  const m = dash.model(list, TODAY);
  assert.strictEqual(m.confirmedN, 2);
  assert.strictEqual(m.underReviewN, 1);
  assert.strictEqual(m.maxUpdated, '2026-11-09');
  const chk = m.upcoming.filter(function (u) { return u.name === '관악구청'; })[0];
  assert.strictEqual(chk.check, true);
  const crow = dash.rowHtml(chk, { id: 'x' });
  assert.ok(crow.indexOf('class="dt-note"') >= 0 && /공고일 \d{4}-\d{2}-\d{2}/.test(crow) && crow.indexOf('의미 확인') < 0);
});

test('1년 안 0곳: 꼬리·창 안내', function () {
  const m = dash.model([rec('경과시청', '11', -3, { confirmed: false }), rec('먼시청', '11', 500), { name: '미상구청', region: '11', type: '지자체' }], TODAY);
  assert.strictEqual(m.upcoming.length, 0);
  assert.ok(dash.railHtml({ confirmed: 0, unconfirmed: 3, total: 3 }, { state: 'offline' }).indexOf('서버에 연결하면 보입니다.') >= 0);
  const foot = dash.footHtml(m);
  assert.ok(foot.indexOf('날짜를 확인하지 못한 <b>1</b>곳은 목록에 없습니다.') >= 0 && foot.indexOf('1년 뒤') < 0);
  assert.strictEqual(dash.footHtml(dash.model([rec('가', '11', 5)], TODAY)), '');
  assert.strictEqual(dash.windowItems(m, '6').length, 0);
  assert.strictEqual(dash.windowItems(m, 'all').length, 1);   // 전체에는 1년 뒤 기관이 들어온다
  assert.strictEqual(dash.moreHint(m, '12').n, 1);            // 비어 있어도 다음 구간 안내가 나온다
});

// ── 필터 ───────────────────────────────────────────────────────────
test('종류 필터는 종류가 2개 이상일 때만', function () {
  assert.strictEqual(dash.showTypeFilter([rec('가', '11', 5), rec('나', '26', 6)]), false);
  assert.strictEqual(dash.showTypeFilter([rec('가', '11', 5), rec('나', '26', 6, { type: '공공기관' })]), true);
  assert.strictEqual(dash.showTypeFilter([]), false);
});

test('regionOptions: 데이터에 있는 시·도만, 중복 없이 가나다순', function () {
  const names = { '11': '서울', '26': '부산', '41': '경기' };
  const opts = dash.regionOptions([rec('가', '41', 1), rec('나', '11', 1), rec('다', '11', 1), rec('라', '26', 1)], function (c) { return names[c]; });
  assert.deepStrictEqual(opts.map(function (o) { return o.name; }), ['경기', '부산', '서울']);
  assert.strictEqual(opts.length, 3);
});

test('filterItems: 기관명 검색·지역·종류', function () {
  const m = dash.model([rec('가람시청', '41', 10), rec('나래군청', '42', 20), rec('다솔구청', '41', 30, { type: '공공기관' })], TODAY);
  assert.strictEqual(dash.filterItems(m.upcoming, { q: '나래' }).length, 1);
  assert.strictEqual(dash.filterItems(m.upcoming, { region: '41' }).length, 2);
  assert.strictEqual(dash.filterItems(m.upcoming, { region: '41', type: '공공기관' }).length, 1);
  assert.strictEqual(dash.filterItems(m.upcoming, { q: '없는이름' }).length, 0);
});

// ── 국민은행 약정 확인 수 ──────────────────────────────────────────
test('kbCount: 검증 키 목록이 없으면 확인 0 / 미확인 N', function () {
  const list = [rec('가', '11', 5), rec('나', '26', 6)];
  assert.deepStrictEqual(dash.kbCount(list, undefined), { confirmed: 0, unconfirmed: 2, total: 2 });
  assert.deepStrictEqual(dash.kbCount(list, []), { confirmed: 0, unconfirmed: 2, total: 2 });
});

test('kbCount: region|name 키로 세고 같은 기관 중복·목록에 없는 키는 세지 않는다', function () {
  const list = [rec('가', '11', 5), rec('가', '11', 5), rec('나', '26', 6), rec('다', '41', 7)];
  const k = dash.kbCount(list, [{ key: '11|가', name: '가', slot: null }, '26|나', { key: '99|없음' }]);
  assert.deepStrictEqual(k, { confirmed: 2, unconfirmed: 1, total: 3 });
});

test('KB_VERIFIED(frontend/data/kb-verified.js)의 키가 실제 레코드 region|name과 맞물린다', function (t) {
  const file = path.join(ROOT, 'data/kb-verified.js');
  if (!fs.existsSync(file)) { t.skip('kb-verified.js 아직 없음'); return; }
  const load = function (rel, name) {
    const sb = { window: {} };
    vm.createContext(sb);
    vm.runInContext(fs.readFileSync(path.join(ROOT, rel), 'utf8'), sb);
    return JSON.parse(JSON.stringify(sb.window[name]));   // 다른 realm 값을 이 realm으로 옮긴다
  };
  const verified = load('data/kb-verified.js', 'KB_VERIFIED');
  const institutions = load('data/institutions.js', 'institutions');
  assert.ok(Array.isArray(verified) && verified.length > 0);
  const keys = {};
  institutions.forEach(function (r) { keys[logic.instKey(r)] = true; });
  verified.forEach(function (v) {
    assert.ok(keys[v.key], '레코드에 없는 키: ' + v.key);
    assert.strictEqual(v.key, '' + v.key.split('|')[0] + '|' + v.name);
    assert.ok(v.quote && v.src_date);
  });
  const kb = dash.kbCount(institutions, verified);
  assert.strictEqual(kb.confirmed, verified.length);
});

// ── 진행 건수 ──────────────────────────────────────────────────────
test('progressCount: institution_id로 한 번만, 취소·완료·실행 없음 제외', function () {
  const preps = [
    { institution_id: 'A', state_cd: 'CONFIRMED' }, { institution_id: 'A', state_cd: 'WRITABLE' },
    { institution_id: 'B', state_cd: 'CANCELLED' },
  ];
  const overview = { items: [
    { institution_id: 'A', state: 'RUNNING', done: false },     // 이미 사전준비에서 셌다
    { institution_id: 'C', state: 'RUNNING', done: false },
    { institution_id: 'C', state: 'PENDING_APPROVAL', done: false },
    { institution_id: 'D', state: 'NONE', done: false },
    { institution_id: 'E', state: 'RUNNING', done: true },
  ] };
  assert.deepStrictEqual(dash.progressCount(preps, overview), { prep: 1, writing: 1, total: 2 });
});

test('progressCount: /preps를 못 받는 역할은 제안서 작성 건수만, 둘 다 없으면 null', function () {
  const overview = [{ id: 'C', state: 'RUNNING', done: false }, { id: 'F', state: 'RUNNING', done: false }];
  assert.deepStrictEqual(dash.progressCount(null, overview), { prep: null, writing: 2, total: 2 });
  assert.deepStrictEqual(dash.progressCount(null, null), { prep: null, writing: null, total: null });
  const h = dash.railHtml({ confirmed: 0, unconfirmed: 0, total: 0 }, { state: 'ok', count: dash.progressCount(null, overview), stages: dash.stageCounts(null, overview) });
  assert.ok(h.indexOf('합계 <b>2</b>건') >= 0 && h.indexOf('제안 준비') >= 0);
  const d = dash.railHtml({ confirmed: 0, unconfirmed: 0, total: 0 }, { state: 'denied', code: 403 });
  assert.ok(d.indexOf('권한이 없습니다(403)') >= 0);
});

// ── 버튼 행렬(prep.popoverAction 재사용) ───────────────────────────
// popoverAction 대역: 70번 규격표(서버 모드 + 기관 id + 활성 건 + 역할)를 그대로 흉내 낸다.
const stubPrep = {
  popoverAction: function (r, ctx, actives) {
    if (!ctx.serverMode || !r.institutionId) return null;
    const has = actives.some(function (p) { return p.institution_id === r.institutionId; });
    const sales = ['영업팀', '영업팀장', '영업부장'].indexOf(ctx.role) >= 0;
    if (has && sales) return { kind: 'open' };
    if (!has && (ctx.role === '영업팀' || ctx.role === '영업팀장')) return { kind: 'confirm' };
    return null;
  },
};

test('actionKind 행렬: 역할 × 활성 건 × 서버 모드 × prep 유무', function () {
  const r = { institutionId: 'I1' };
  const act = [{ institution_id: 'I1', state_cd: 'CONFIRMED' }];
  const srv = function (role) { return { serverMode: true, role: role }; };
  assert.strictEqual(dash.actionKind(r, srv('영업팀'), [], stubPrep), 'confirm');
  assert.strictEqual(dash.actionKind(r, srv('영업팀장'), [], stubPrep), 'confirm');
  assert.strictEqual(dash.actionKind(r, srv('영업부장'), [], stubPrep), 'none');
  assert.strictEqual(dash.actionKind(r, srv('디자이너'), [], stubPrep), 'none');
  assert.strictEqual(dash.actionKind(r, srv('영업팀'), act, stubPrep), 'open');
  assert.strictEqual(dash.actionKind(r, srv('영업부장'), act, stubPrep), 'open');
  assert.strictEqual(dash.actionKind(r, srv('디자이너'), act, stubPrep), 'none');
  assert.strictEqual(dash.actionKind({}, srv('영업팀'), [], stubPrep), 'none');                 // 기관 id 없음
  assert.strictEqual(dash.actionKind(r, { serverMode: false, role: '영업팀' }, [], stubPrep), 'unavailable');
  assert.strictEqual(dash.actionKind(r, srv('영업팀'), [], undefined), 'unavailable');          // root.prep 없음
  assert.strictEqual(dash.actionKind(r, srv('영업팀'), [], {}), 'unavailable');
  assert.strictEqual(dash.actionKind(r, srv('영업팀'), [], { popoverAction: function () { return 'confirm'; } }), 'confirm');   // 문자열 반환도 받는다
  assert.strictEqual(dash.actionKind(r, srv('영업팀'), [], { popoverAction: function () { throw new Error('x'); } }), 'unavailable');
});

// ── [제안 확정] 노출 규칙(사용자 11-17 '공고 난 뒤에만') ─────────────────
test('proposeGate: 공고 없음·진행 중 마감 전·마감 지남·마감일 모름(30일 안·밖)', function () {
  const g = function (days, extra, snap) { return dash.proposeGate(rec('가', '11', days, Object.assign({ institutionId: 'I1' }, extra || {})), { today: TODAY, snap: snap || null }); };
  assert.strictEqual(g(40), 'later');                                                                  // 공고 예정(미래): 아직 공고 아님
  assert.strictEqual(g(null), 'later');                                                                // 날짜 없음
  assert.strictEqual(g(-3, { confirmed: false }), 'later');                                            // 추정 날짜는 공고가 아니다
  assert.strictEqual(g(-3, { receiveTo: plus(5) }), 'confirm');                                        // 마감 전
  assert.strictEqual(g(-3, { receiveTo: plus(0) }), 'confirm');                                        // 마감 당일
  assert.strictEqual(g(-9, { receiveTo: plus(-1) }), 'past');                                          // 마감 지남 — 공고는 났다(later와 다른 문구)
  assert.strictEqual(g(-30), 'confirm');                                                               // 마감일 모름 30일째
  assert.strictEqual(g(-31), 'past');                                                                  // 마감일 모름 31일째
  assert.strictEqual(g(-130, { receiveTo: plus(-100) }), 'later');                                     // 120일 지나면 진행 중 아님
});

test('proposeGate: 담당자 기록이 먼저 — 진행 중은 포함, 종료·입찰 없음·지연은 제외', function () {
  const snap = function (cd) { return { today: plus(0), byId: { I1: { institution_id: 'I1', status_cd: cd, next_check_date: plus(10) } } }; };
  const r = function (days, extra) { return rec('가', '11', days, Object.assign({ institutionId: 'I1' }, extra || {})); };
  const gate = function (x, cd) { return dash.proposeGate(x, { today: TODAY, snap: snap(cd) }); };
  assert.strictEqual(gate(r(40), 'IN_PROGRESS'), 'later');                                             // 날짜상 공고가 없으면 진행 중 기록도 무시 → 날짜 규칙
  assert.strictEqual(gate(r(-130, { receiveTo: plus(-100) }), 'IN_PROGRESS'), 'later');                // 공고 후 120일 넘김: 낡은 기록
  assert.strictEqual(gate(r(-9, { receiveTo: plus(-1) }), 'IN_PROGRESS'), 'confirm');                  // 마감이 지났어도 담당자가 진행 중으로 기록했으면 포함
  assert.strictEqual(gate(r(-31), 'IN_PROGRESS'), 'confirm');                                          // 마감일 모름 30일 초과도 포함
  assert.strictEqual(gate(r(-3, { receiveTo: plus(5) }), 'CLOSED'), 'closed');                         // 날짜로는 진행 중이어도 기록 우선
  assert.strictEqual(gate(r(-3, { receiveTo: plus(5) }), 'NO_BID'), 'nobid');
  assert.strictEqual(gate(r(-3, { receiveTo: plus(5) }), 'DELAYED'), 'confirm');                      // 접수 중 공고가 지연 기록보다 앞선다(12-13 ②안)
  assert.strictEqual(gate(r(-3, { receiveTo: plus(5) }), 'WHATEVER'), 'confirm');                      // 모르는 코드는 기록으로 치지 않는다 → 날짜 규칙
  assert.strictEqual(dash.proposeGate(r(-3, { receiveTo: plus(5) }), { today: TODAY, snap: { today: plus(0), byId: { I2: { status_cd: 'CLOSED' } } } }), 'confirm');   // 다른 기관 기록
});

test('proposeGate: 지연·재공고 대기는 다음 확인일과 무관하게 기록이 이긴다 — 접수 중 공고만 예외(12-13, 다음 확인일 없음)', function () {
  const r = function (days, extra) { return rec('가', '11', days, Object.assign({ institutionId: 'I1' }, extra || {})); };
  const snap = function (cd, next) { return { today: plus(0), byId: { I1: { institution_id: 'I1', status_cd: cd, next_check_date: next } } }; };
  const gate = function (x, s) { return dash.proposeGate(x, { today: TODAY, snap: s }); };
  [plus(1), plus(0), plus(-4), '', undefined].forEach(function (n) { assert.strictEqual(gate(r(-3, { receiveTo: plus(5) }), snap('DELAYED', n)), 'confirm', String(n)); });   // 접수 중이면 공고가 앞선다(12-13 ②안)
  assert.strictEqual(gate(r(40), snap('DELAYED', plus(-1))), 'delayed');
  assert.strictEqual(gate(r(-9, { receiveTo: plus(-1) }), snap('DELAYED', plus(-1))), 'delayed');
  assert.strictEqual(gate(r(-3, { receiveTo: plus(5) }), snap('CLOSED', plus(-9))), 'closed');           // 다른 코드는 그대로
  assert.strictEqual(gate(r(-10), snap('DELAYED', plus(1))), 'delayed');                                  // 마감일 미확인(공고 후 10일)은 지연 기록이 이긴다
  assert.strictEqual(gate(r(-31), snap('DELAYED', plus(1))), 'delayed');                                  // 마감일 미확인(공고 후 31일)도 지연
  assert.strictEqual(gate(r(-10), null), 'confirm');                                                      // 지연 기록이 없으면 마감일 미확인 30일 이내는 그대로 confirm
  const Y = TODAY.getFullYear(), goalOf = { year: Y, ids: { I1: true } };
  const o = { today: TODAY, snap: snap('DELAYED', plus(1)), goals: goalOf };
  const rc = r(-3, { receiveTo: plus(5) });
  assert.strictEqual(dash.proposeGate(rc, o), 'confirm');                                                 // 목표 기관 + 지연 + 접수 중
  assert.strictEqual(dash.proposeStatus(rc, o), '');                                                      // 지연 안내 문구가 붙지 않는다
  assert.strictEqual(dash.proposeEarly(rc, o), false);                                                    // 공고 전 예외도 아니다
});

test('proposeGate(11-19): 올해 목표 기관은 공고 전에도 confirm — 관심·다른 해·목표 아님·입찰 없음은 그대로', function () {
  const Y = TODAY.getFullYear();
  const r = function (days, extra) { return rec('가', '11', days, Object.assign({ institutionId: 'I1' }, extra || {})); };
  const goals = function (year, ids) { const m = {}; (ids || ['I1']).forEach(function (i) { m[i] = true; }); return { year: year, ids: m }; };
  const gate = function (x, g, snap) { return dash.proposeGate(x, { today: TODAY, snap: snap || null, goals: g }); };
  assert.strictEqual(gate(r(40), goals(Y)), 'confirm');                     // 올해 목표 + 공고 전
  assert.strictEqual(gate(r(null), goals(Y)), 'confirm');                   // 날짜 없음도 공고 전
  assert.strictEqual(gate(r(40), null), 'later');                           // 관심(목표 집합에 없음)·목표 못 받음
  assert.strictEqual(gate(r(40), goals(Y, ['I9'])), 'later');               // 다른 기관만 목표
  assert.strictEqual(gate(r(40), goals(Y + 1)), 'later');                   // 2027 목표(다른 연도 응답)
  const nb = { today: plus(0), byId: { I1: { institution_id: 'I1', status_cd: 'NO_BID', next_check_date: plus(10) } } };
  assert.strictEqual(gate(r(40), null, nb), 'nobid');                       // 목표 아님 + 입찰 없음 → 막음
  assert.strictEqual(gate(r(40), goals(Y), nb), 'confirm');                 // 목표 + 입찰 없음 → 막지 않음(사용자 11-25)
  assert.strictEqual(gate(r(-3, { receiveTo: plus(5) }), goals(Y)), 'confirm');   // 공고 중은 원래대로
  assert.strictEqual(gate(r(-9, { receiveTo: plus(-1) }), null), 'past');         // 목표 아님 + 접수 지남 → 막음
  assert.strictEqual(gate(r(-9, { receiveTo: plus(-1) }), goals(Y + 1)), 'past'); // 작년 목표 집합 → 막음
  assert.strictEqual(gate(r(-9, { receiveTo: plus(-1) }), goals(Y)), 'confirm');  // 목표 + 접수 지남 → 막지 않음
  const cl = { today: plus(0), byId: { I1: { institution_id: 'I1', status_cd: 'CLOSED', next_check_date: plus(10) } } };
  assert.strictEqual(gate(r(40), goals(Y), cl), 'confirm');
  assert.strictEqual(gate(r(40), null, cl), 'closed');
  const dl = { today: plus(0), byId: { I1: { institution_id: 'I1', status_cd: 'DELAYED', next_check_date: plus(10) } } };
  const st = function (x, g, snap) { return dash.proposeStatus(x, { today: TODAY, snap: snap || null, goals: g }); };
  assert.strictEqual(st(r(40), goals(Y), nb), 'nobid'); assert.strictEqual(st(r(40), goals(Y), cl), 'closed'); assert.strictEqual(st(r(40), goals(Y), dl), 'delayed');
  assert.strictEqual(st(r(-9, { receiveTo: plus(-1) }), goals(Y)), 'past');
  assert.strictEqual(st(r(-9, { receiveTo: plus(-1) }), null), '');           // 목표 아님은 상태 줄 없음(막힌 그대로)
  assert.strictEqual(st(r(-3, { receiveTo: plus(5) }), goals(Y)), '');         // 공고 중은 상태 줄 없음
  assert.strictEqual(dash.proposeEarly(r(-9, { receiveTo: plus(-1) }), { today: TODAY, snap: null, goals: goals(Y) }), false);   // 공고 전 안내와 겹치지 않는다
  const html = dash.actParts({ name: '영천시청' }, { act: 'confirm', board: true, confirm: true, status: 'past' }).confirm;
  assert.ok(html.indexOf('접수 기간이 지난 것으로 기록돼 있습니다') > 0 && html.indexOf('영천시청의 제안 사전준비를 시작합니다.') < 0);   // 12-15: 상태 줄이 있으면 그 줄만
});

test('dash.setGoals·isGoalRec·proposeEarly: 올해 응답만 담고, 안내는 예외로 열렸을 때만', function () {
  const Y = TODAY.getFullYear();
  dash.clearGoals();
  assert.strictEqual(dash.setGoals({ year: Y + 1, items: [{ institution_id: 'I1' }] }, TODAY), false);   // 다른 연도는 안 담는다
  assert.strictEqual(dash.setGoals({ year: Y, items: null }, TODAY), false);
  assert.strictEqual(dash.setGoals({ year: Y, items: [{ institution_id: 'I1' }], watch_items: [{ institution_id: 'W1' }] }, TODAY), true);
  const goals = dash.util.gateOpts().goals;   // setGoals가 TODAY의 연도(Y)로 담았으므로 실제 오늘 연도와 무관하게 isGoalRec(…, TODAY)와 맞는다
  assert.strictEqual(dash.isGoalRec({ institutionId: 'I1' }, goals, TODAY), true);
  assert.strictEqual(dash.isGoalRec({ institutionId: 'W1' }, goals, TODAY), false);   // 관심은 목표가 아니다
  assert.strictEqual(dash.isGoalRec({ institutionId: 'I1' }, { year: Y - 1, ids: { I1: true } }, TODAY), false);   // 해가 바뀌면 낡은 집합
  const o = { today: TODAY, snap: null, goals: goals };
  assert.strictEqual(dash.proposeEarly(rec('가', '11', 40, { institutionId: 'I1' }), o), true);
  assert.strictEqual(dash.proposeEarly(rec('가', '11', -3, { institutionId: 'I1', receiveTo: plus(5) }), o), false);   // 공고 중이면 안내 없음
  dash.clearGoals();
});

test('목표 집합(qa 11-19 P3-1): setGoals가 seq를 올려 앞선 loadGoals 응답을 무효화, 제안 확정 역할이 아니면 요청 없이 비움, 계정 전환 때 비움', function () {
  const d = fs.readFileSync(path.join(__dirname, '..', 'js', 'dashboard.js'), 'utf8');
  assert.ok(/dash\.setGoals = function[\s\S]*?goalSt\.seq \+= 1;[\s\S]*?goalSt\.ids = ids;/.test(d));   // 앞서 보낸 요청의 응답(my !== goalSt.seq)이 버려진다
  assert.ok(/function canConfirmRole\(\) \{[\s\S]*?P\.CONFIRM_ROLES\.indexOf\(r\) >= 0/.test(d));        // actionKind(prep.popoverAction)와 같은 역할 집합
  assert.ok(/dash\.loadGoals = function \(\) \{\s*if \(!serverMode\(\) \|\| !hasEmp\(\) \|\| !canConfirmRole\(\)\) \{ dash\.clearGoals\(\)/.test(d));
  assert.ok(/dash\.onProfileChange = function \(\) \{[\s\S]*?stWho = w;\s*dash\.clearGoals\(\);/.test(d));
  const Y = TODAY.getFullYear();
  assert.strictEqual(dash.setGoals({ year: Y, items: [{ institution_id: 'I1' }] }, TODAY), true);
  return dash.loadGoals().then(function () {   // 서버·역할 없음(노드) = 요청 없이 비운다
    assert.strictEqual(dash.util.gateOpts().goals.ids, null);
  });
});

test('actionKind(11-19): 목표+공고 전 confirm, 목표+진행 중은 open, 영업부장은 none, 안내 문구', function () {
  const Y = TODAY.getFullYear();
  const r = rec('가', '11', 40, { institutionId: 'I1' });
  const srv = { serverMode: true, role: '영업팀' };
  const o = { today: TODAY, snap: null, goals: { year: Y, ids: { I1: true } } };
  assert.strictEqual(dash.actionKind(r, srv, [], stubPrep, o), 'confirm');
  assert.strictEqual(dash.actionKind(r, srv, [{ institution_id: 'I1', state_cd: 'CONFIRMED' }], stubPrep, o), 'open');
  assert.strictEqual(dash.actionKind(r, { serverMode: true, role: '영업부장' }, [], stubPrep, o), 'none');
  const it = dash.model([r], TODAY).upcoming[0];
  const early = dash.actHtml(it, { act: 'confirm', early: true, board: true });   // 확정은 현황판(board)에서만 — 그 밖의 화면은 [입찰 현황판에서 열기]
  assert.ok(early.indexOf('id="db-cf"') >= 0 && early.indexOf('올해 목표 기관이라 공고 전에도 제안 사전준비를 시작할 수 있습니다.') >= 0);
  assert.ok(dash.actHtml(it, { act: 'confirm', board: true }).indexOf('공고 전에도') < 0);   // 일반 confirm에는 안내 없음
  assert.ok(dash.actHtml(it, { act: 'confirm', early: true }).indexOf('id="db-cf"') < 0 && dash.actHtml(it, { act: 'confirm', early: true }).indexOf('id="db-board"') >= 0);   // 현황판 밖에는 확정 단추가 없다
});

test('actionKind(5번째 인자): 기록 받는 중은 wait, 사전준비가 있으면 규칙과 무관하게 open, 안내 문구', function () {
  const r = rec('가', '11', 40, { institutionId: 'I1' });
  const srv = { serverMode: true, role: '영업팀' };
  const o = { today: TODAY, snap: null };
  assert.strictEqual(dash.actionKind(r, srv, [], stubPrep, o), 'later');
  assert.strictEqual(dash.actionKind(r, srv, [], stubPrep, { today: TODAY, snap: null, wait: true }), 'wait');
  assert.strictEqual(dash.actionKind(r, srv, [{ institution_id: 'I1', state_cd: 'CONFIRMED' }], stubPrep, o), 'open');
  assert.strictEqual(dash.actionKind(r, { serverMode: true, role: '영업부장' }, [], stubPrep, o), 'none');   // 권한 없음은 그대로
  assert.strictEqual(dash.actionKind(rec('나', '11', -3, { institutionId: 'I1', receiveTo: plus(5) }), srv, [], stubPrep, o), 'confirm');
  const it = dash.model([r], TODAY).upcoming[0];
  const why = function (k) { return dash.actHtml(it, { act: k }); };
  assert.ok(why('later').indexOf('공고 전에도 제안 사전준비를 시작할 수 있습니다.') >= 0 && why('later').indexOf('id="db-cf"') < 0 && why('later').indexOf('id="db-map"') < 0 && why('later').indexOf('예상 공고현황에서 보기') < 0);   // 12-04: [예상 공고현황에서 보기] 삭제
  ['wait', 'unavailable', 'open', 'closed', 'none'].forEach(function (k) { assert.ok(why(k).indexOf('id="db-map"') < 0, k); });
  assert.ok(dash.actHtml(it, { act: 'confirm', board: true }).indexOf('id="db-map"') < 0 && dash.actHtml(it, { act: 'confirm' }).indexOf('id="db-map"') < 0);
  assert.ok(why('closed').indexOf('이번 회차 공고가 끝났습니다.') >= 0);
  assert.ok(why('past').indexOf("접수 기간이 지난 것으로 봅니다. 아직 접수 중이면 공고 상태를 '공고 진행 중'으로 기록하세요.") >= 0 && why('past').indexOf('공고가 나면') < 0 && why('past').indexOf('id="db-cf"') < 0);
  assert.ok(why('nobid').indexOf("이번 회차는 '입찰 없음'으로 닫혔습니다.") >= 0);
  assert.ok(why('delayed').indexOf('공고가 늦어지거나 재공고를 기다리는 중입니다.') >= 0);
  assert.ok(why('wait').indexOf('[제안 사전준비]를 쓸 수 있는지 확인하는 중입니다.') >= 0);
  const nc = dash.actParts(it, { act: 'noconfirm' });
  assert.strictEqual(nc.main, '');
  assert.strictEqual(nc.why, '협약 성과 화면에서는 제안 사전준비를 시작하지 않습니다.');
  assert.ok(dash.blankHtml().indexOf('왼쪽 목록에서 기관을 고르세요. 기관 정보가 여기에 보입니다. 제안 사전준비는 [목표/관심 기관 설정]에서 시작합니다.') >= 0);
});

test('actHtml: 서버 없음은 버튼 없이 안내, 권한 밖은 한 줄 안내, 확인 줄은 조사 함수', function () {
  const it = dash.model([rec('부산광역시', '26', 40)], TODAY).upcoming[0];
  const un = dash.actHtml(it, { act: 'unavailable' });
  assert.ok(un.indexOf('서버에 연결되면 [제안 사전준비]를 쓸 수 있습니다.') >= 0);
  assert.ok(un.indexOf('id="db-cf"') < 0 && un.indexOf('id="db-do"') < 0);
  assert.ok(dash.actHtml(it, { act: 'confirm', board: true }).indexOf('>제안 사전준비</button>') >= 0 && dash.actHtml(it, { act: 'confirm', board: true }).indexOf('id="db-cf"') >= 0);
  assert.ok(dash.actHtml(it, { act: 'open' }).indexOf('id="db-open"') >= 0);
  const none = dash.actHtml(it, { act: 'none', role: '영업부장' });
  assert.ok(none.indexOf('제안 사전준비는 영업팀·영업팀장이 합니다.') >= 0 && none.indexOf('id="db-cf"') < 0);
  const cf = dash.actHtml(it, { act: 'confirm', confirm: true, board: true });
  assert.ok(cf.indexOf('부산광역시의 제안 사전준비를 시작합니다.') >= 0);
  assert.ok(cf.indexOf('id="db-do"') >= 0 && cf.indexOf('id="db-cancel"') >= 0);
});

test('actHtml(12-15): 확정 확인 상자 = 공고 전이면 그 한 문장만, 아니면 상태 줄 또는 시작 한 줄, 설명 문장 없음, [시작하기][취소]', function () {
  const it = dash.model([rec('부산광역시', '26', 40)], TODAY).upcoming[0];
  const e = dash.actHtml(it, { act: 'confirm', confirm: true, early: true, board: true });
  assert.ok(e.indexOf('class="db-confirm db-start-box" role="group" aria-labelledby="db-cf-t"><span id="db-cf-t">아직 입찰 공고 전인 기관입니다. 공고 내용이 다르면 공고 현황을 먼저 수정하시고 계속 진행해주세요.</span>') >= 0);
  assert.ok(e.indexOf('id="db-do">시작하기</button><button type="button" id="db-cancel">취소</button>') >= 0);
  assert.strictEqual(dash.prepConfirmBody('부산광역시', true, 'past'), dash.PREP_BODY3);   // 공고 전이 먼저
  assert.strictEqual(dash.prepConfirmBody('부산광역시', false, 'nobid'), dash.PREP_STATUS_NOTE.nobid);
  assert.strictEqual(dash.prepConfirmBody('부산광역시', false, ''), '부산광역시의 제안 사전준비를 시작합니다.');
  ['>계속 진행<', '확정하기', 'db-cf-warn', 'early', '아직 공고 확인 전입니다', '개설 신청', '취소할 수 있습니다', '제안 대상으로 확정합니다', '알림이 갑니다', 'db-cf-d'].forEach(function (s) { assert.ok(e.indexOf(s) < 0, s); });
  assert.ok(dash.actHtml(it, { act: 'confirm', confirm: true, early: true, board: true, busy: true }).indexOf('id="db-do" disabled>시작하는 중…</button>') >= 0);
  const n = dash.actHtml(it, { act: 'confirm', confirm: true, board: true });   // 공고 후: 시작 한 줄
  assert.ok(n.indexOf('class="db-confirm db-start-box" role="group" aria-labelledby="db-cf-t"><span id="db-cf-t">부산광역시의 제안 사전준비를 시작합니다.</span>') >= 0 && n.indexOf('db-cf-d') < 0 && n.indexOf('공고 전인 기관') < 0 && n.indexOf('id="db-do">시작하기</button>') >= 0);
  assert.ok(dash.actHtml(it, { act: 'later', confirm: true, early: true, board: true }).indexOf('db-confirm') < 0);          // 관심·다른 해 목표는 act가 later라 상자가 안 열린다
  assert.ok(dash.actHtml(it, { act: 'confirm', confirm: true, early: true }).indexOf('db-confirm') < 0);   // 현황판 밖에는 상자 자체가 없다
  const closed = dash.actHtml(it, { act: 'confirm', early: true, board: true });                          // 상자 전: 안내 한 줄 + [제안 사전준비]
  assert.ok(closed.indexOf('id="db-cf"') >= 0 && closed.indexOf(dash.EARLY_WHY) >= 0 && closed.indexOf('db-cf-warn') < 0);
  assert.strictEqual(dash.PREP_CONFIRM_GO, '시작하기');
  assert.strictEqual(dash.EARLY_ASK, undefined);
  const html = fs.readFileSync(path.join(ROOT, 'index.html'), 'utf8');
  assert.ok(html.indexOf('.db-cf-warn') < 0 && html.indexOf('.db-confirm.early') < 0 && html.indexOf('.db-confirm .db-cf-b { display:block;') > 0);
  const k = fs.readFileSync(path.join(ROOT, 'js', 'dashboard.js'), 'utf8');
  assert.ok(k.indexOf('doConfirm') < 0 && k.indexOf("case 'db-do': dmDoConfirm(m); break;") > 0);   // 입찰 공고 현황(상세 칸)의 확정 경로는 없어졌고, 현황판 팝업만 db-do를 처리한다
  assert.ok(k.indexOf("case 'db-board': { const it = findItem(st.sel); if (!(it && dash.openBoard(it.rec)))") > 0 && k.indexOf("case 'db-board': if (dash.openBoard(m.rec)) dash.closeDetail(false);") > 0);
});

test('actHtml/actParts(11-25 A): 현황판 밖 화면 = 목표 기관이면 칩+[제안 준비 시작], 아니면 [입찰 현황판에서 열기], 현황판(board)만 [제안 사전준비]', function () {
  const it = dash.model([rec('부산광역시', '26', 40)], TODAY).upcoming[0];
  const off = dash.actHtml(it, { act: 'confirm' });
  assert.ok(off.indexOf('<button type="button" id="db-board" aria-label="부산광역시 목표/관심 기관 설정에서 열기">목표/관심 기관 설정에서 열기</button><span class="db-why">목표 기관이 아닙니다. 목표/관심 기관 설정의 [목표 기관 추가]로 넣은 뒤 제안 사전준비를 합니다.</span>') >= 0 && off.indexOf('db-goalchip') < 0 && off.indexOf('id="db-cf"') < 0);
  const goal = dash.actHtml(it, { act: 'confirm', goal: true });
  assert.ok(goal.indexOf('<span class="db-goalchip"><svg class="ck"') >= 0 && goal.indexOf('</svg>목표 기관</span><button type="button" id="db-board" aria-label="부산광역시 제안 준비 시작">제안 준비 시작</button>') >= 0 && goal.indexOf('목표/관심 기관 설정에서 열기') < 0);
  const pOff = dash.actParts(it, { act: 'confirm', goal: true });
  assert.ok(pOff.main.indexOf('id="db-board"') >= 0 && pOff.main.indexOf('db-goalchip') >= 0 && pOff.confirm === '' && pOff.why === '');
  const pBoard = dash.actParts(it, { act: 'confirm', board: true });
  assert.ok(pBoard.main.indexOf('id="db-cf">제안 사전준비</button>') >= 0 && pBoard.main.indexOf('db-board') < 0);
  const pBox = dash.actParts(it, { act: 'confirm', board: true, confirm: true, early: true });
  assert.ok(pBox.main.indexOf('id="db-cf" disabled>제안 사전준비</button>') >= 0 && pBox.confirm.indexOf('id="dm-confirm"') >= 0 && pBox.confirm.indexOf('공고 전인 기관') >= 0);
  assert.ok(dash.actParts(it, { act: 'open' }).main.indexOf('id="db-open"') >= 0);   // 사전준비 중은 [제안 준비 시작] 그대로(현황판 밖에서도)
  assert.ok(dash.actHtml(it, { act: 'confirm', board: true }).indexOf('제안 확정') < 0);   // 단추 이름에 옛 말이 없다
  const k = fs.readFileSync(path.join(ROOT, 'js', 'dashboard.js'), 'utf8');
  assert.ok(k.indexOf("board: m.screen === 'bid_board'") > 0 && k.indexOf('dash.openBoard = function (rec)') > 0 && k.indexOf('K.revealGoal(rec.institutionId)') > 0);   // 현황판 상세 팝업만 board
  const kb = fs.readFileSync(path.join(ROOT, 'js', 'kbboard.js'), 'utf8');
  assert.ok(kb.indexOf('kbb.revealGoal = function (id)') > 0 && kb.indexOf('if (tc.selCount(gs.sel) === 0 && tc.pickable(r))') > 0);   // 고른 기관이 0곳일 때만 그 줄을 골라 둔다
});

// ── 12-07: 관심 기관에서도 [제안 준비 시작] — 서버 스위치 watch_prep_enabled===true일 때만 새 흐름 ──
test('watchPrepOn: 정확히 true일 때만 켠다(false·없음·문자열은 지금 동작)', function () {
  assert.strictEqual(dash.watchPrepOn({ watch_prep_enabled: true }), true);
  [{ watch_prep_enabled: false }, {}, null, undefined, { watch_prep_enabled: 'true' }, { watch_prep_enabled: 1 }].forEach(function (d) { assert.strictEqual(dash.watchPrepOn(d), false); });
});

test('actionKind: watchStart면 공고 판정과 무관하게 start, 꺼짐·사전준비 중·권한 없음은 그대로', function () {
  const r = rec('가', '11', 40, { institutionId: 'I1' });   // 공고 전(later)
  const srv = { serverMode: true, role: '영업팀' };
  const on = { today: TODAY, snap: null, watchStart: true };
  assert.strictEqual(dash.actionKind(r, srv, [], stubPrep, on), 'start');
  assert.strictEqual(dash.actionKind(r, srv, [], stubPrep, { today: TODAY, snap: null, watchStart: false }), 'later');   // 스위치 꺼짐 = 기존 동작
  assert.strictEqual(dash.actionKind(r, srv, [], stubPrep, { today: TODAY, snap: null }), 'later');
  assert.strictEqual(dash.actionKind(r, srv, [], stubPrep, Object.assign({ wait: true }, on)), 'wait');
  assert.strictEqual(dash.actionKind(r, srv, [{ institution_id: 'I1', state_cd: 'CONFIRMED' }], stubPrep, on), 'open');
  assert.strictEqual(dash.actionKind(r, { serverMode: true, role: '영업부장' }, [], stubPrep, on), 'none');
  assert.strictEqual(dash.actionKind(r, { serverMode: false, role: '영업팀' }, [], stubPrep, on), 'unavailable');
});

test('actHtml/actParts(start): A안 제안 준비 시작 단추, 보조 안내는 단추 옆, 비목표는 확인 상자([확인]·[취소])', function () {
  const it = dash.model([rec('공주시청', '11', 40)], TODAY).upcoming[0];
  const non = dash.actHtml(it, { act: 'start', startWhy: dash.START_WHY.later });
  assert.ok(non.indexOf('id="db-start"') >= 0 && non.indexOf('db-start-goal') < 0 && non.indexOf('>제안 준비 시작</button><span class="db-why">') >= 0 && non.indexOf('db-board') < 0);
  assert.ok(dash.actHtml(it, { act: 'start', goal: true }).indexOf('db-start db-start-goal') >= 0);
  const box = dash.actHtml(it, { act: 'start', startConfirm: true });
  assert.ok(box.indexOf('관심 기관으로 등록하고 제안 사전준비를 바로 시작합니다.</span>') >= 0 && box.indexOf('id="db-start-ok">확인</button>') >= 0 && box.indexOf('id="db-start-cancel">취소</button>') >= 0 && box.indexOf('id="db-start"') < 0);
  assert.ok(box.indexOf('class="db-confirm db-start-box"') >= 0 && dash.actParts(it, { act: 'start', startConfirm: true }).confirm.indexOf('class="db-confirm db-start-box dm-confirm"') >= 0);
  assert.ok(dash.actHtml(it, { act: 'confirm', confirm: true, board: true }).indexOf('class="db-confirm db-start-box"') >= 0 && dash.actParts(it, { act: 'confirm', confirm: true, board: true }).confirm.indexOf('class="db-confirm db-start-box dm-confirm"') >= 0);   // 확정 상자도 같은 강조(12-15)
  assert.ok(dash.actHtml(it, { act: 'start', startConfirm: true, busy: true }).indexOf('id="db-start-ok" disabled>시작하는 중…</button>') >= 0);
  const p = dash.actParts(it, { act: 'start', startConfirm: true, startWhy: 'x' });
  assert.ok(p.main.indexOf('id="db-start" ') >= 0 && p.main.indexOf(' disabled') >= 0 && p.confirm.indexOf('id="dm-confirm"') >= 0 && p.why === '');
  assert.strictEqual(dash.actParts(it, { act: 'start', startWhy: 'a<b' }).why, 'a&lt;b');
  ['later', 'past', 'closed', 'nobid', 'delayed'].forEach(function (g) { assert.ok(dash.START_WHY[g], g); });
  assert.ok(dash.actHtml(it, { act: 'later' }).indexOf('시작 버튼이 보이지 않으면 기능 설정을 확인해 주세요.') >= 0);   // 스위치 꺼짐: 잘못된 공고 대기 안내 대신 설정 확인
});

test('postWatchBegin/confirmFail: 201·200은 ok, 409 코드는 사용자 문구, PREP_ALREADY_ACTIVE는 again', async function () {
  // errtext가 있는 브라우저 환경처럼 dashboard.js를 새로 불러 confirmFail이 오류 코드를 읽게 한다(map-detail.test.js loadFresh와 같은 방식)
  const file = require.resolve('../js/dashboard.js'), saved = require.cache[file], hadSelf = Object.prototype.hasOwnProperty.call(global, 'self'), prevSelf = global.self;
  delete require.cache[file];
  global.self = { errtext: require('../js/errtext.js') };
  let dash;
  try { dash = require('../js/dashboard.js'); }
  finally { if (hadSelf) global.self = prevSelf; else delete global.self; if (saved) require.cache[file] = saved; else delete require.cache[file]; }
  const prev = global.fetch, calls = [];
  let status = 201, body = { bid_case_id: 'B1' };
  global.fetch = function (url, init) { calls.push({ url: url, init: init }); return Promise.resolve({ ok: status < 300, status: status, json: function () { return Promise.resolve(body); } }); };
  try {
    let x = await dash.postWatchBegin('I1', 'bid_notice');
    assert.strictEqual(calls[0].url, '/preps/watch/begin');
    assert.strictEqual(calls[0].init.headers['X-Screen-Id'], 'bid_notice');
    assert.strictEqual(calls[0].init.headers['X-Button-Id'], 'watch_prep');
    assert.strictEqual(JSON.parse(calls[0].init.body).institution_id, 'I1');
    assert.strictEqual(x.r.ok, true); assert.strictEqual(x.body.bid_case_id, 'B1');
    status = 200;
    assert.strictEqual((await dash.postWatchBegin('I1', 'map_popover')).r.ok, true);
    status = 409;
    for (const code of ['WATCH_PREP_OFF', 'RETRY', 'WATCH_PREP_ACTIVE']) {
      body = { detail: { code: code } };
      x = await dash.postWatchBegin('I1', 'bid_notice');
      const f = dash.confirmFail(x);
      assert.strictEqual(x.r.ok, false);
      assert.ok(f.again === false && f.msg === dash.WATCH_FAIL[code] && f.msg.length > 10, code);
    }
    body = { detail: { code: 'PREP_ALREADY_ACTIVE' } };
    assert.strictEqual(dash.confirmFail(await dash.postWatchBegin('I1', 'bid_notice')).again, true);
  } finally { global.fetch = prev; }
});

test('dashboard.js: 비목표 [확인]은 begin만 부르고, 목표는 제안 준비 현황으로, 현황판(bid_board)은 start를 열지 않는다', function () {
  const k = fs.readFileSync(path.join(ROOT, 'js', 'dashboard.js'), 'utf8');
  assert.ok(k.indexOf("dash.postWatchBegin(id, 'bid_notice')") > 0 && k.indexOf('dash.postWatchBegin(id, m.screen)') > 0);
  assert.ok(k.indexOf("gateOpts(m.screen !== 'bid_board')") > 0 && k.indexOf('gateOpts(true)') > 0);
  assert.ok(k.indexOf("case 'db-start':") > 0 && k.indexOf('dash.openPrepBoard()') > 0);
  assert.ok(k.indexOf("case 'db-board': { const it = findItem(st.sel); if (!(it && dash.openBoard(it.rec)))") > 0);   // 스위치 꺼짐 경로(옛 단추) 유지
  assert.ok(k.indexOf('dash.goalBtnModel = function') > 0 && k.indexOf('db-info-edit') > 0);   // gb*·기관 정보 수정 유지
});

test('josaEul: 받침 유무', function () {
  assert.strictEqual(dash.josaEul('부산광역시'), '를');
  assert.strictEqual(dash.josaEul('노원구청'), '을');
  assert.strictEqual(dash.josaEul('서울특별시'), '를');
  assert.strictEqual(dash.josaEul(''), '를');
});

test('paneHtml: infoEditHtml(db-info-edit)이 기관 정보 절 머리에 들어가고, 주지 않으면(보기 전용) 없다', function () {
  const it = dash.model([rec('부산광역시', '26', 40, { lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  const btn = '<button type="button" id="db-info-edit" class="db-sec-act">기관 정보 수정</button>';
  const h = dash.paneHtml(it, { act: 'none', infoEditHtml: btn });
  assert.strictEqual((h.match(/id="db-info-edit"/g) || []).length, 1);
  assert.ok(h.indexOf('<div class="db-sec-h"><h3>기관 정보</h3>' + btn) >= 0);
  assert.ok(dash.paneHtml(it, { act: 'none', infoEditHtml: '' }).indexOf('db-info-edit') < 0);
  assert.ok(dash.paneHtml(it, { act: 'none' }).indexOf('db-info-edit') < 0);
});

// ── 지자체 상세 '행안부 금고지정 현황' 바로가기 · 저장 뒤 보기 이동 안내 ───────────────────
test('paneHtml: 지자체 상세 \'현재 금고 은행\' 절 맨 아래에 출처 바로가기 한 줄, 비지자체에는 없다', function () {
  const SRC = '<span class="hb-src">지자체 출처: <a href="https://x.test/a">행안부 금고지정 현황(2026.1.1. 기준)</a></span>';
  const muni = dash.model([rec('부산광역시', '26', 40, { lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  const h = dash.paneHtml(muni, { act: 'none', muniSrcHtml: SRC });
  assert.strictEqual((h.match(/지자체 출처:/g) || []).length, 1);
  assert.ok(/<h3>기관 정보<\/h3>[\s\S]*bk-src[\s\S]*지자체 출처:[\s\S]*<\/p><\/div>/.test(h));
  assert.ok(h.indexOf('지자체 출처:') < h.indexOf('<h3>기관장</h3>'));   // 은행 절 안, 기관장 절 앞
  const court = dash.model([rec('서울중앙지방법원', '11', 40, { type: '법원', lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  assert.ok(dash.paneHtml(court, { act: 'none', muniSrcHtml: SRC }).indexOf('지자체 출처:') < 0);
  assert.ok(dash.paneHtml(muni, { act: 'none' }).indexOf('지자체 출처:') < 0);   // kbboard가 없으면(순수 시험) 줄을 만들지 않는다
});

test('T1 paneHtml: 서버 모드(c.bank ok)에서 출처 줄은 #db-bank 절 안, .bk-foot 앞에 1회, 직접 입력은 정규식 없이 조립', function () {
  const SRC = '<span class="hb-src">직접 확인: <a href="https://x.test/a">행안부 금고지정 현황(2026.1.1. 기준)</a></span>';
  const muni = dash.model([rec('부산광역시', '26', 40, { lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  const bank = { st: 'ok', code: 0, histOpen: false, histSt: 'idle', hist: null, data: { lines: [], history_count: 0, can_edit: true, today: '2026-11-17', codes: { banks: [], ranks: [], src_kinds: [], cancel_reasons: [], accounts: [] } } };
  const h = dash.paneHtml(muni, { act: 'none', muniSrcHtml: SRC, bank: bank });
  assert.strictEqual((h.match(/bk-src/g) || []).length, 1);
  const i0 = h.indexOf('id="db-bank"'), i1 = h.indexOf('bk-src'), i2 = h.indexOf('class="bk-foot"'), i3 = h.indexOf('<h3>기관장</h3>');
  assert.ok(i0 >= 0 && i0 < i1 && i1 < i2 && i2 < i3);
  const sec = h.slice(i0, i3);
  assert.ok(sec.indexOf('직접 확인:') >= 0 && sec.lastIndexOf('</div>') > sec.indexOf('bk-foot'));
  // 비지자체에는 없다
  const court = dash.model([rec('서울중앙지방법원', '11', 40, { type: '법원', lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  assert.ok(dash.paneHtml(court, { act: 'none', muniSrcHtml: SRC, bank: bank }).indexOf('bk-src') < 0);
});

test('moveNote: 보기 이름은 OV_VIEWS 글자, 같은 보기면 빈 문자열, 목록에서 빠졌으면 따로', function () {
  assert.strictEqual(dash.moveNote('done', 'pending', true), '이 기관은 [처리됨] 보기로 옮겼습니다.');
  assert.strictEqual(dash.moveNote('delayed', 'pending', true), '이 기관은 [미정(지연·재공고 대기)] 보기로 옮겼습니다.');
  assert.strictEqual(dash.moveNote('pending', 'done', true), '이 기관은 [미처리] 보기로 옮겼습니다.');
  assert.strictEqual(dash.moveNote('pending', 'pending', true), '');
  assert.strictEqual(dash.moveNote('', 'pending', false), '이 기관은 경과 목록에서 빠졌습니다.');
  dash.OV_VIEWS.forEach(function (d) { assert.ok(dash.moveNote(d[0], d[0] === 'pending' ? 'done' : 'pending', true).indexOf('[' + d[1] + ']') >= 0); });
});

test('T2 moveNoteIf: 공고 상태 목록이 ok일 때만 안내를 붙인다', function () {
  const note = dash.moveNote('done', 'pending', true);
  assert.strictEqual(dash.moveNoteIf('ok', note), note);
  ['error', 'denied', 'loading', 'idle', 'offline', '', undefined].forEach(function (s) { assert.strictEqual(dash.moveNoteIf(s, note), ''); });
  assert.strictEqual(dash.moveNoteIf('ok', ''), '');
  const src = fs.readFileSync(path.join(ROOT, 'js/dashboard.js'), 'utf8');
  assert.ok(/dash\.moveNoteIf\(n\.state \? n\.state\(\) : '', note0\)/.test(src));
  assert.ok(/function repaintRc\(rc\) \{(?:[^\n]*\n){1,4}\s*rc\.resetComp\(\);/.test(src));   // F4
  assert.ok(/resetComp: function \(\) \{ st\.comp = false; st\.compLater = false; \}/.test(src));
});

test('소스: 저장 뒤 안내(P3-8)·사번 바뀐 뒤 이력 재요청(N-1)·한글 조합 중 미루기(N-5) 연결', function () {
  const src = fs.readFileSync(path.join(ROOT, 'js/dashboard.js'), 'utf8');
  assert.ok(/Promise\.resolve\(n\.load\(\)\)\.then\([\s\S]{0,400}rc\.note\(o/.test(src));
  assert.ok(/const changed = recGuard\(\);[\s\S]{0,300}if \(changed && it\) recSync\(it\);/.test(src));      // N-1: DOM 없이는 mount를 못 돌려 연결만 확인한다
  assert.ok(/compositionstart/.test(src) && /compositionend/.test(src) && /st\.comp && !changed/.test(src));
});

test('소스: renderPane 스크롤·포커스 보존, 판정이 confirm을 벗어나면 확인 상자 해제, 조합이 끝나면 act 재판정(qa P2-3·P3-1·P3-3)', function () {
  const src = fs.readFileSync(path.join(ROOT, 'js/dashboard.js'), 'utf8');
  assert.ok(/st\.act = act;\s*if \(act !== 'confirm' && act !== 'start'\) st\.confirm = false;/.test(src));                                   // P3-3
  assert.ok(/st\.paneSel === st\.sel \? body0\.scrollTop : 0/.test(src) && /b1\.scrollTop = scrollTop0/.test(src));            // P2-3: 같은 기관일 때만 스크롤을 지킨다
  assert.ok(!/\/\^db-rec-\/\.test\(a0\.id\)/.test(src));                                                                       // 포커스 보존이 db-rec-에만 묶이지 않는다(#db-map·bk-* 등 id 있는 요소)
  assert.ok(/function recCompEnd\(\) \{[\s\S]{0,500}st\.act !== paneAct\(it, actCtx\(\)[\s\S]{0,60}renderPane\(\)/.test(src));   // P3-1
});

// ── 상세·이스케이프 ────────────────────────────────────────────────
test('paneHtml: 금고 순번(slot)은 있을 때만 표시, 값이 없으면 미확인 칩', function () {
  const it = dash.model([rec('부산광역시', '26', 40, { lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  const withSlot = dash.paneHtml(it, { act: 'none', kb: { key: '26|부산광역시', slot: 2, quote: '현 금고 문장', src_date: '2024-09-24' } });
  assert.ok(withSlot.indexOf('KB국민은행 · 2금고') >= 0 && withSlot.indexOf('현 금고 문장') >= 0);
  const cp = dash.paneHtml(it, { act: 'none', kb: { key: '26|부산광역시', slot: 2, quote: '[뉴스 기사] x https://a.kr/y', src_date: '2024-09-24' } });
  assert.strictEqual(cp.split('data-copy-url="https://a.kr/y"').length - 1, 1);   // 근거 칸 주소 → 복사 단추 1개
  const noSlot = dash.paneHtml(it, { act: 'none', kb: { key: '26|부산광역시', slot: null, quote: 'q', src_date: '2022-10-23' } });
  assert.ok(noSlot.indexOf('KB국민은행</dd>') >= 0 && noSlot.indexOf('금고 ·') < 0);
  const plain = dash.paneHtml(it, { act: 'none', kb: null });
  assert.ok(plain.indexOf('pop-unk') >= 0 && plain.indexOf('약정 기록을 모으면') >= 0);
  assert.ok(plain.indexOf('기관장 프로필은 수집 예정입니다.') >= 0);
  const bare = dash.paneHtml(dash.model([{ name: '빈구청', region: '11', type: '지자체', contractEnd: plus(9), confirmed: true }], TODAY).upcoming[0], { act: 'none' });
  assert.ok(bare.indexOf('pop-unk') >= 0);                                     // 지난 금고 선정일·약정 주기 없음 → 칩(빈칸·'-' 금지)
});

test('paneHtml: KB_NEXT 항목은 현재 은행과 2027년부터 국민은행을 함께 보이고, now가 없으면 미확인', function () {
  const it = dash.model([rec('송파구청', '11', 40, { lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  const withNow = dash.paneHtml(it, { act: 'none', kb: null, next: { key: '11|송파구청', from: '2027', now: '우리은행', term: '2027~2030',
    src_date: '2026-10-06', url: 'https://www.hankyung.com/article/2026100662561', quote: '국민은행 선정(우리은행에서 이동)' } });
  assert.ok(withNow.indexOf('현재 금고 우리은행 · 2027년부터 국민은행(약정 2027~2030)') >= 0);
  assert.ok(withNow.indexOf('국민은행 선정(우리은행에서 이동)') >= 0 && withNow.indexOf('출처 기준일 2026-10-06') >= 0);
  assert.ok(/<button type="button" class="src-url" data-copy-url="https:\/\/www\.hankyung\.com\/article\/2026100662561"[^>]*>출처 주소 복사<\/button>/.test(withNow));   // 12-18 후속: 열지 않고 클릭 복사
  assert.ok(withNow.indexOf('target="_blank"') < 0);
  const noNow = dash.paneHtml(it, { act: 'none', kb: null, next: { key: '45|전북대학교병원', from: '2027', term: '2027~2031', quote: 'q' } });
  assert.ok(/현재 은행 <span class="pop-unk"[^>]*>미확인<\/span> · 2027년부터 국민은행\(약정 2027~2031\)/.test(noNow), noNow);
  const noTerm = dash.paneHtml(it, { act: 'none', kb: null, next: { key: 'k', from: '2027', now: '신한은행', quote: 'q' } });
  assert.ok(noTerm.indexOf('2027년부터 국민은행</dd>') >= 0);                 // term 없으면 괄호 생략
  const bothKb = dash.paneHtml(it, { act: 'none', kb: { key: 'x', slot: 1, quote: '검증 문장' }, next: { key: 'x', now: 'Z', quote: 'n' } });
  assert.ok(bothKb.indexOf('KB국민은행 · 1금고') >= 0 && bothKb.indexOf('2027년부터 국민은행') < 0);   // KB_VERIFIED 우선
});

test('paneHtml: 청주처럼 leaves가 있으면 2027년부터 다른 은행 줄과 근거를 보인다', function () {
  const it = dash.model([rec('청주시청', '43', 40, { lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  const h = dash.paneHtml(it, { act: 'none', kb: { key: '43|청주시청', slot: 2, leaves: '2027', quote: 'q', next: '국민은행 빠짐' } });
  assert.ok(h.indexOf('<dt>2027년부터</dt><dd>다른 은행 <span class="db-why">국민은행 빠짐</span></dd>') >= 0);
  assert.strictEqual(dash.paneHtml(it, { act: 'none', kb: { key: 'x', slot: 2, quote: 'q' } }).indexOf('다른 은행'), -1);
});

test('paneHtml: KB_NEXT 문장·출처 주소는 이스케이프되고 위험 주소는 링크가 되지 않는다', function () {
  const evil = '<script>alert(1)</script>';
  const it = dash.model([rec('송파구청', '11', 40, { lastBid: '2024-09-24', term: 4 })], TODAY).upcoming[0];
  const h = dash.paneHtml(it, { act: 'none', next: { key: 'k', now: evil, quote: evil, src_date: evil, url: 'javascript:alert(1)' } });
  assert.strictEqual(h.indexOf('<script>alert'), -1);
  assert.strictEqual(h.indexOf('javascript:'), -1);
});

test('이스케이프: 기관명·출처·검증 문장의 <script>가 그대로 나가지 않는다', function () {
  const evil = '<script>alert(1)</script>';
  const m = dash.model([rec(evil, '11', 20, { sources: [evil, 'https://example.invalid/a"onmouseover="x'] }), rec(evil + '2', '11', -3, { confirmed: false })], TODAY);
  const html = [
    dash.rowHtml(m.upcoming[0], { id: evil, selected: true, prepActive: true }),
    dash.rowHtml(m.overdue[0], { id: 'p' }),
    dash.paneHtml(m.upcoming[0], { act: 'confirm', confirm: true, kb: { slot: '<b>', quote: evil, src_date: evil } }),
    dash.paneHtml(m.overdue[0], { act: 'open' }),
    dash.railHtml({ confirmed: 0, unconfirmed: 1, total: 1 }, { state: 'denied', code: evil }),
    dash.kindQueueHtml(dash.kindQueueModel(m, { today: TODAY, snap: null }), { updated: evil, canScope: true }),
    dash.stageCardHtml({ state: 'ok', stages: dash.stageCounts([{ institution_id: evil, state_cd: 'CONFIRMED' }], null) }),
  ].join('');
  assert.strictEqual(html.indexOf('<script>'), -1);
  assert.strictEqual(html.indexOf('<b>"'), -1);
  assert.ok(html.indexOf('&lt;script&gt;') >= 0);
  assert.ok(!/href="[^"]*"onmouseover/.test(html));
});

test('경과 행: D+ 도장과 확인 안내, 선택·진행 배지는 1년 안 행만', function () {
  const m = dash.model([rec('경과시청', '11', -150)], TODAY);   // 확정 공고 후 150일 — 120일을 넘어 경과다
  const h = dash.rowHtml(m.overdue[0], { id: 'db-p-0', selected: false, prepActive: true });
  assert.ok(h.indexOf('ov-stamp">D+150') >= 0 && h.indexOf('공고 후 150일 · 결과 공고를 확인하세요') >= 0);   // 확정 공고가 지남
  assert.strictEqual(h.indexOf('공고 진행 중'), -1);
  const est = dash.model([rec('추정시청', '11', -7, { confirmed: false })], TODAY);
  assert.ok(dash.rowHtml(est.overdue[0], {}).indexOf('공고가 났는지 확인이 필요합니다') >= 0);       // 추정 날짜가 지남
  assert.ok(h.indexOf('role="option"') >= 0 && h.indexOf('data-key="11|경과시청"') >= 0);
  assert.strictEqual(h.indexOf('사전준비 중'), -1);
});

// ── 날짜 근거(basis) 표기·선택 정리·포커스(qa·design 지적 반영) ───
test('약정 만료 기준 추정은 목록 행·메타·상세 어디서나 같은 말, 공고 기준 미확정은 공고 문구', function () {
  const T = new Date(2026, 10, 11);
  const m = dash.model([
    { name: '만료구청', region: '11', type: '지자체', contractExpiry: '2027-06-30' },
    { name: '공고구청', region: '11', type: '지자체', contractEnd: plus(30), confirmed: false },
    { name: '주기구청', region: '11', type: '지자체', lastBid: '2024-12-01', term: 3 },
    { name: '확정구청', region: '11', type: '지자체', contractEnd: plus(40), confirmed: true }], T);
  const by = function (n) { return m.upcoming.filter(function (u) { return u.name === n; })[0]; };
  const exp = by('만료구청');
  if (exp && exp.basis === 'expiry') {                         // logic.effectiveBid가 contractExpiry를 반영한 뒤에만
    assert.ok(exp.label.indexOf('추정·약정 만료 기준') >= 0);
    assert.ok(dash.rowHtml(exp, { id: 'x' }).indexOf('(추정·약정 만료 기준)') >= 0);
    // 12-16: 약정 만료 기준·주기로 계산한 날짜는 날짜 왼쪽에 [AI 추정] 태그(근거는 말풍선), 용어는 '공고 예정일'
    const ph = dash.paneHtml(exp, { act: 'none' });
    assert.ok(ph.indexOf('<dt>공고 예정일</dt><dd><span class="pt-chip est ai" tabindex="0" title="약정 만료일의 6개월 전으로 추정한 날입니다') >= 0 && ph.indexOf('AI 추정') < ph.indexOf('<span class="v">' + exp.date + '</span>'));
  }
  const notice = by('공고구청');
  assert.strictEqual(notice.basis, 'notice');
  const pane = dash.paneHtml(notice, { act: 'none' });
  assert.ok(pane.indexOf('— 공고일로 적힌 날짜입니다') >= 0 && pane.indexOf('지난 금고 선정일에 약정 주기를 더한') < 0);
  assert.ok(dash.paneHtml(by('확정구청'), { act: 'none' }).indexOf('공고로 확인한 날입니다') >= 0);
  const cyc = by('주기구청');
  if (cyc) assert.ok(dash.paneHtml(cyc, { act: 'none' }).indexOf('지난 금고 선정일에 약정 주기를 더한') >= 0);
});

test('12-18 AI 추정 근거는 칩 옆 글자(db-why "근거 · …")로도 보이고 이스케이프된다', function () {
  const T = new Date(2026, 10, 11);
  const m = dash.model([{ name: '주기구청', region: '11', type: '지자체', lastBid: '2024-12-01', term: 3 }], T);
  const cyc = m.upcoming.filter(function (u) { return u.name === '주기구청'; })[0];
  if (cyc && cyc.basis === 'cycle') {
    const ph = dash.paneHtml(cyc, { act: 'none' });
    assert.ok(ph.indexOf('<div class="db-why">근거: ') >= 0 && ph.indexOf('근거: 지난 금고 선정일에 약정 주기를 더한') >= 0);
    assert.ok(ph.indexOf('>AI 추정<span') < ph.indexOf('<div class="db-why">근거: '));
  }
  assert.strictEqual(dash.aiBasisHtml(''), '');
  const evil = dash.aiBasisHtml('<b>x</b>');
  assert.ok(evil.indexOf('<b>') < 0 && evil.indexOf('&lt;b&gt;') >= 0);
});

test('12-18 AI 추정 근거 아래 비교 기관·지난 회차 목록(5곳·초과·SELF·없음·이스케이프)', function () {
  const r = { institutionId: 'p1' };
  const mk = function (n) { return Array.from({ length: n }, function (_, i) { return { institution_id: 'x' + i, institution_name: '구청' + i, posted_at: '2025-03-1' + (i % 10) }; }); };
  try {
    logic.setNoticeEstimates([{ institution_id: 'p1', method: 'PEER_KIND', next_peers: mk(5) }], false);
    const five = dash.peersHtml(r, 'forecast');
    assert.ok(five.indexOf('<div class="db-why">비교 기관: 구청0(2025-03-10), 구청1(2025-03-11)') === 0);
    assert.ok(five.indexOf('구청4(2025-03-14)') > 0 && five.indexOf('외 ') < 0);
    logic.setNoticeEstimates([{ institution_id: 'p1', method: 'PEER_KIND', next_peers: mk(8) }], false);
    const over = dash.peersHtml(r, 'forecast');
    assert.ok(over.indexOf('구청4(') > 0 && over.indexOf('구청5(') < 0 && over.indexOf('구청4(2025-03-14) 외 3곳') > 0);
    logic.setNoticeEstimates([{ institution_id: 'p1', method: 'SELF', next_peers: mk(2) }], false);
    const self = dash.peersHtml(r, 'forecast');
    assert.ok(self.indexOf('지난 회차: 2025-03-10, 2025-03-11') >= 0 && self.indexOf(' 외 ') < 0 && self.indexOf('구청') < 0);
    logic.setNoticeEstimates([{ institution_id: 'p1', method: 'PEER', next_peers: [{ institution_name: '<b>x</b>', posted_at: '"><i>' }] }], false);
    const evil = dash.peersHtml(r, 'forecast');
    assert.ok(evil.indexOf('<b>') < 0 && evil.indexOf('<i>') < 0 && evil.indexOf('&lt;b&gt;') > 0);
    logic.setNoticeEstimates([{ institution_id: 'p1', method: 'PEER' }], false);
    assert.strictEqual(dash.peersHtml(r, 'forecast'), '');
    logic.setNoticeEstimates([{ institution_id: 'p1', method: 'PEER', next_peers: [] }], false);
    assert.strictEqual(dash.peersHtml(r, 'forecast'), '');
    assert.strictEqual(dash.peersHtml(r, 'cycle'), '');
  } finally { logic.clearNoticeEstimates(); }
});

test('visibleKeys: 기간 안 + 펼친 경과 묶음만(접히면 경과 제외), 조건은 둘 다에 건다', function () {
  const m = dash.model([rec('가', '11', 10), rec('나', '26', 300), rec('다', '11', -4, { confirmed: false }), rec('라', '26', -2, { confirmed: false })], TODAY);
  assert.deepStrictEqual(dash.visibleKeys(m, '6', {}, true).sort(), ['11|가', '11|다', '26|라']);
  assert.deepStrictEqual(dash.visibleKeys(m, '6', {}, false), ['11|가']);          // 접힌 묶음의 선택은 풀려야 한다
  assert.deepStrictEqual(dash.visibleKeys(m, '12', { region: '26' }, true).sort(), ['26|나', '26|라']);
  assert.ok(dash.visibleKeys(m, '3', {}, false).indexOf('26|나') < 0);
});

test('dashboard.js 소스: 포커스 복귀·미선택 상세 이름·mount 때 선택 정리', function () {
  const src = fs.readFileSync(path.join(ROOT, 'js/dashboard.js'), 'utf8');
  assert.ok(/case 'db-widen':[^\n]*#db-per input:checked/.test(src));               // 선택된 기간 라디오로
  assert.ok(/case 'db-nb-wait': showWait\(\); break;/.test(src));
  assert.ok(/case 'db-kq-find':/.test(src) && /function setTab/.test(src) && /function showPast/.test(src));              // 막대 [그 외 기간 찾기]·탭(입찰 공고 현황 2탭 — 11-16). 진행 단계 카드(db-rail)는 현황판(kbboard)으로 옮겼다
  assert.ok(src.indexOf('role="tablist"') >= 0 && src.indexOf('role="tabpanel"') >= 0 && src.indexOf('db-rail') < 0);
  assert.ok(/case 'db-clear':[^\n]*\$\('db-q'\)/.test(src));
  assert.ok(src.indexOf("setAttribute('aria-label', '기관 상세')") >= 0);
  assert.ok(src.indexOf('dash.visibleKeys(M, st.win') >= 0 && /function setTab[\s\S]*?pruneSelection\(\)/.test(src));
});

// ── 스타일 규칙 ────────────────────────────────────────────────────
test('CSS 블록: 11px 미만 글자·새 hex 없음, 시작/끝 주석', function () {
  const html = fs.readFileSync(path.join(ROOT, 'index.html'), 'utf8');
  const a = html.indexOf('/* 입찰 현황판 시작'), b = html.indexOf('/* 입찰 현황판 끝 */');
  assert.ok(a > 0 && b > a);
  const css = html.slice(a, b);
  (css.match(/font(?:-size)?:\s*[^;]*?(\d+(?:\.\d+)?)px/g) || []).forEach(function (m) {
    const n = Number(/(\d+(?:\.\d+)?)px/.exec(m)[1]);
    if (/font-size|font:/.test(m)) assert.ok(n >= 11, '11px 미만: ' + m);
  });
  assert.deepStrictEqual(css.replace(/\/\*[\s\S]*?\*\//g, '').match(/#[0-9a-fA-F]{3,8}\b/g), null);
  assert.ok(/\.db-scroll \{[^}]*overflow-x:hidden/.test(css));                       // 행 hover 이동이 가로 스크롤바를 만들지 않게(P2-2)
  assert.ok(/\.db-work \{[^}]*grid-template-columns:400px minmax\(0, 1fr\);/.test(css));   // 격자 §6-A(기둥은 현황판으로 — 11-16)
  assert.ok(/\.db-pane-body \{[^}]*max-width:820px/.test(css));
  assert.ok(/\.db-row \.nm \{ font-size:16px/.test(css) && /\.db-row \.meta \{[^}]*font-size:14px/.test(css));   // §6-B 글자 한 단 위로
  assert.ok(/@media \(prefers-reduced-motion:reduce\)/.test(css));
  // 11px은 축·창 라벨·배지 같은 좁은 자리만: 글자 선언의 20% 이하
  const sizes = (css.match(/font(?:-size)?:\s*(?:\d+\s+)?(\d+)px/g) || []).map(function (s) { return Number(/(\d+)px/.exec(s)[1]); });
  assert.ok(sizes.filter(function (n) { return n === 11; }).length <= Math.ceil(sizes.length * 0.2), '11px 선언이 많다: ' + sizes.join(','));
  assert.ok(html.indexOf('<script src="js/dashboard.js"></script>') > html.indexOf('<script src="data/kb-verified.js"></script>'));
  assert.ok(html.indexOf('<script src="js/dashboard.js"></script>') < html.indexOf('<script src="js/app.js"></script>'));
});

test('진행 단계 범례: 새 5칸 이름이고 옛 말(개설 승인·제안 확정·사전준비·제안서 작성)이 없다(NEXT 120)', function () {
  const labels = dash.STAGES.map(function (s) { return s.label; });
  assert.deepStrictEqual(labels, ['공고 전', '제안 준비', '제출 내부 승인', '제출 이후', '협약 완료']);
  ['개설 승인', '제안 확정', '사전준비', '제안서 작성', '기획승인'].forEach(function (w) { assert.strictEqual(labels.join('').indexOf(w), -1, w); });
});

test('상세 보기 전용(11-19): lockBank는 can_edit을 끄고 원본을 바꾸지 않는다, 소스는 편집·확정 단추를 감춘다', function () {
  const v = { st: 'ok', data: { can_edit: true, lines: [] } };
  const l = dash.lockBank(v);
  assert.strictEqual(l.data.can_edit, false); assert.strictEqual(v.data.can_edit, true);
  assert.strictEqual(dash.lockBank(null), null);
  // 11-19 저녁 design 4-4: 팝업 머리 줄. 보기 전용은 [닫기](#dm-close, 글자 단추 — × 아이콘 금지 11-23)만 — [편집]·주버튼 없음
  const ro = dash.popupHtml(dash.itemForRec({ name: '가람시청', region: '11', type: '지자체', confirmed: true }, new Date(2026, 10, 19)), { act: 'none', role: '디자이너', readOnly: true, nameId: 'dm-name', today: new Date(2026, 10, 19) });
  assert.ok(ro.bar.indexOf('id="dm-edit"') < 0 && ro.bar.indexOf('db-next') < 0 && ro.bar.indexOf('id="dm-close"') > 0 && ro.bar.indexOf('aria-label="닫기"') > 0 && ro.bar.indexOf('>닫기</button>') > 0 && ro.bar.indexOf('<svg') < 0);
  const s = fs.readFileSync(path.join(ROOT, 'js/dashboard.js'), 'utf8');
  assert.ok(/readOnly: dash\.isViewOnly\(\)/.test(s) && /dash\.isViewOnly = function/.test(s) && /if \(dash\.isViewOnly\(\)\) return 'none';/.test(s) && /canEdit: n\.canEdit\(\) && !rc\.viewOnly\(\)/.test(s) && /viewOnly: function \(\) \{ return dash\.isViewOnly\(\); \}/.test(s) &&/if \(m\.readOnly\) act = 'none';/.test(s));
  assert.ok(/m\.readOnly && \['dm-edit', 'bk-edit', 'db-cf', 'db-do', 'db-open'\]/.test(s));
  assert.ok(/dash\.onProfileChange = function/.test(s) && s.indexOf('최근 절차일') < 0 && s.indexOf('지난 금고 선정일') > 0);
});

test('logic.checkDateNote: 공고일(칸 값)과 약정 만료일(레코드 칸 → 행안부 현황 끝 날짜)을 이름 붙여 보인다', function () {
  const base = { region: '11', name: '관악구청', contractEnd: '2026-08-13' };
  const lofin = { rows: { '11|관악구청': [{ bank: '우리은행', end: '2025-12-31' }, { bank: '우리은행', end: '2026-12-31' }] } };
  assert.strictEqual(logic.checkDateNote(base, lofin), '공고일 2026-08-13 · 약정 만료 2026-12-31');
  assert.strictEqual(logic.checkDateNote(Object.assign({ contractExpiry: '2027-03-31' }, base), lofin), '공고일 2026-08-13 · 약정 만료 2027-03-31');
  assert.strictEqual(logic.checkDateNote(base, { rows: {} }), '공고일 2026-08-13');
  assert.strictEqual(logic.checkDateNote(null, undefined), '공고일 기준 날짜입니다');
});

test("'날짜 의미 확인 중' 문구는 화면 소스에 없다(사용자 11-23 '오류처럼 보인다')", function () {
  const dir = path.join(ROOT, 'js');
  fs.readdirSync(dir).filter(function (f) { return /\.js$/.test(f); }).forEach(function (f) {
    assert.ok(fs.readFileSync(path.join(dir, f), 'utf8').indexOf('날짜 의미 확인 중') < 0, f);
  });
  assert.ok(fs.readFileSync(path.join(ROOT, 'index.html'), 'utf8').indexOf('날짜 의미 확인 중') < 0);
});
