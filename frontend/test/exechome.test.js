// 대표·본부장·영업부장 시작화면(NEXT 147, 2026-12-07 시안3A): 순수 계산부 + nav 노출·homeIdFor + 연결 소스 단언.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const eh = require('../js/exechome.js');
const nav = require('../js/nav.js');
const router = require('../js/router.js');
const logic = require('../js/logic.js');

const ROOT = path.join(__dirname, '..');
const read = function (p) { return fs.readFileSync(path.join(ROOT, p), 'utf8'); };
const APP = read('js/app.js'), HTML = read('index.html'), SRC = read('js/exechome.js');
const ALL_ON = { map: true, workflow: true, chat: true, knowledge: true, tasks: true, approvals: true, admin: true };
const TODAY = '2026-12-07';   // 월요일

function row(o) {
  return Object.assign({ bid_case_id: 'B0', institution_id: 'I0', institution_name: '기관', bid_subject_name: '', assignee_names: [], step_cd: null,
    steps_done: 0, steps_applicable: 0, pct: null, next_event: null, submit_deadline: { date: null, basis: null, done: false },
    case_status: 'ACTIVE', completed: false }, o);
}
const B1 = row({ bid_case_id: 'B1', institution_name: '다라시', assignee_names: ['김영희', '홍길동'], step_cd: 'SUBMIT_DOCS', steps_done: 14, steps_applicable: 19, pct: 74,
  next_event: { event_cd: 'BIZ_COMMITTEE', date: '2026-12-08' },submit_deadline: { date: '2026-12-08', basis: 'notice', done: false } });
const B2 = row({ bid_case_id: 'B2', institution_name: '마바구', step_cd: 'BIZ_COMMITTEE', steps_done: 8, steps_applicable: 19, pct: 42,
  next_event: { event_cd: 'BOARD', date: '2026-12-10' }, submit_deadline: { date: '2026-12-23', basis: 'expiry', done: false } });
const B3 = row({ bid_case_id: 'B3', institution_name: '자차군', step_cd: 'INST_ANALYSIS', steps_done: 3, steps_applicable: 19, pct: 16 });
const B4 = row({ bid_case_id: 'B4', institution_name: '파하군', steps_done: 19, steps_applicable: 19, pct: 100, case_status: 'CONTRACTED', completed: true,
  submit_deadline: { date: '2026-11-13', basis: 'notice', done: true } });
const B5 = row({ bid_case_id: 'B5', institution_name: '거너대학교', case_status: 'DROPPED', completed: true, submit_deadline: { date: '2026-12-30', basis: 'notice', done: false } });
const CASES = { today: TODAY, scope: { kind: 'DEPT', all: false, dept_names: ['지자체영업부'] }, truncated: false, rows: [B1, B2, B3, B4, B5] };

function ev(o) {
  return Object.assign({ bid_case_id: 'B1', institution_name: '다라시', assignee_names: ['김영희'], event_cd: 'BIZ_COMMITTEE', plan_date: '2026-12-08', tbd: false,
    start_time: null, place: null, attend_ceo: 'UNSET', attend_exec_head: 'UNSET', attend_dept_head: 'UNSET', my_attend: null, event_status: 'SCHEDULED', remind: null, case_status: 'ACTIVE' }, o);
}
const E1 = ev({});
const E2 = ev({ bid_case_id: 'B2', institution_name: '마바구', event_cd: 'BOARD', plan_date: '2026-12-10' });
const E3 = ev({ bid_case_id: 'B2', institution_name: '마바구', event_cd: 'FIN_COMMITTEE', plan_date: '2026-12-03', event_status: 'PAST' });
const E4 = ev({ bid_case_id: 'B3', institution_name: '자차군', event_cd: 'FIN_COMMITTEE', plan_date: null, event_status: 'UNSET' });
const E5 = ev({ bid_case_id: 'B5', institution_name: '거너대학교', event_cd: 'PT', plan_date: '2026-12-20', event_status: 'CANCELLED' });
const EVENTS = { today: TODAY, from: '2026-11-06', to: '2027-04-06', scope: CASES.scope, truncated: false, rows: [E1, E2, E3, E4, E5] };
const ids = function (a) { return a.map(function (r) { return r.bid_case_id; }); };

test('상수: 항목 id 는 nav·router 와 같고, 화면·버튼 이름은 서버 ExecHomeUiIds 와 같다', function () {
  assert.strictEqual(eh.CASES_ID, nav.EXEC_CASES_ID);
  assert.strictEqual(eh.EVENTS_ID, nav.EXEC_EVENTS_ID);
  assert.strictEqual(eh.kindOf(eh.CASES_ID), 'cases');
  assert.strictEqual(eh.kindOf(eh.EVENTS_ID), 'events');
  assert.strictEqual(eh.kindOf('soon:시작화면'), null);
  assert.strictEqual(router.nameOf(eh.CASES_ID), 'org-progress');
  assert.strictEqual(router.nameOf(eh.EVENTS_ID), 'event-table');
  const j = fs.readFileSync(path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'ExecHomeUiIds.java'), 'utf8');
  assert.ok(j.indexOf('S_HOME = "' + eh.SCREEN.cases + '"') > 0);
  assert.ok(j.indexOf('S_EVENTS = "' + eh.SCREEN.events + '"') > 0);
  Object.keys(eh.BTN).forEach(function (k) { assert.ok(j.indexOf('"' + eh.BTN[k] + '"') > 0, k); });
});

test('날짜 도우미: D-n·요일·주 시작(일요일)·월 넘김', function () {
  assert.strictEqual(eh.diffDays('2026-12-08', TODAY), 1);
  assert.strictEqual(eh.diffDays('2026-12-03', TODAY), -4);
  assert.strictEqual(eh.dn(0), 'D-day'); assert.strictEqual(eh.dn(3), 'D-3'); assert.strictEqual(eh.dn(-2), 'D+2'); assert.strictEqual(eh.dn(NaN), '');
  assert.strictEqual(eh.weekday(TODAY), '월');
  assert.strictEqual(eh.fullDate('2026-12-08'), '12-08 (화)');
  assert.strictEqual(eh.spoken('2026-12-08'), '12월 8일 화요일');
  assert.strictEqual(eh.sundayOf(TODAY), '2026-12-06');
  assert.strictEqual(eh.addDays('2026-12-30', 3), '2027-01-02');
  assert.strictEqual(eh.diffDays('', TODAY) !== eh.diffDays('', TODAY), true);   // NaN
});

test('기관별 진행 정렬: 일정 가까운 순 → 일정 미정 → 완료, 내림차순이어도 미정·완료는 맨 아래, 완료 거르기', function () {
  assert.deepStrictEqual(ids(eh.visibleCases(CASES.rows, true)), ['B1', 'B2', 'B3']);
  assert.deepStrictEqual(ids(eh.visibleCases(CASES.rows, false)), ['B1', 'B2', 'B3', 'B4', 'B5']);
  assert.deepStrictEqual(ids(eh.sortCases(eh.visibleCases(CASES.rows, true), 'asc')), ['B1', 'B2', 'B3']);
  assert.deepStrictEqual(ids(eh.sortCases(eh.visibleCases(CASES.rows, true), 'desc')), ['B2', 'B1', 'B3']);
  assert.deepStrictEqual(ids(eh.sortCases(CASES.rows, 'desc')), ['B2', 'B1', 'B3', 'B5', 'B4']);   // 완료끼리는 이름순(거너대학교 < 파하군)
  assert.deepStrictEqual(ids(CASES.rows), ['B1', 'B2', 'B3', 'B4', 'B5']);   // 입력은 바뀌지 않는다
});

test('단계·진행·제출 마감 칸 값', function () {
  assert.strictEqual(eh.stageText(B1), '제출서류');
  assert.strictEqual(eh.stageText(B4), '입찰 및 협약 완료');
  assert.strictEqual(eh.stageText(B5), '입찰 종료(미선정)');
  assert.strictEqual(eh.stageText(row({ step_cd: 'NOPE' })), '');
  assert.deepStrictEqual(eh.progressModel(B1), { pct: 74, done: 14, total: 19 });
  assert.strictEqual(eh.progressModel(B5), null);
  assert.strictEqual(eh.progressModel(row({ steps_applicable: 0 })), null);
  assert.deepStrictEqual(eh.dueModel(B1, TODAY), { date: '2026-12-08', done: false, basis: 'notice', days: 1 });
  assert.strictEqual(eh.dueModel(B3, TODAY), null);
  assert.strictEqual(eh.whoText(['김영희', '홍길동']), '김영희 외 1');
  assert.strictEqual(eh.whoText([]), '');
  assert.strictEqual(eh.namesText(['김영희', '홍길동']), '김영희, 홍길동');
});

test('달력 항목·이번 주 수: 취소·날짜 없는 행사·미선정 건 마감은 빼고, 지난 일정은 마침', function () {
  const it = eh.calendarItems(CASES, EVENTS, TODAY);
  assert.strictEqual(it.length, 6);   // 행사 3(E1·E2·E3) + 마감 3(B1·B2·B4)
  assert.ok(!it.some(function (x) { return x.caseId === 'B5'; }));
  assert.ok(!it.some(function (x) { return x.caseId === 'B3'; }));
  assert.strictEqual(it.filter(function (x) { return x.due && x.done; }).length, 1);   // B4 마감은 마침
  assert.strictEqual(it.filter(function (x) { return !x.due && x.done; }).length, 1);   // E3 는 지났다
  assert.strictEqual(eh.weekCount(it, TODAY), 3);   // 12-06~12-12: E1 12-08·E2 12-10·B1 마감 12-08
  assert.deepStrictEqual(eh.calendarItems(null, null, TODAY), []);
});

test('달력 칸: 2026-12 는 11-29(일)부터 5주, 두 주 팝업 범위', function () {
  const m = eh.monthWeeks(2026, 11);
  assert.strictEqual(m.start, '2026-11-29'); assert.strictEqual(m.weeks.length, 5); assert.strictEqual(m.last, '2027-01-02');
  assert.strictEqual(m.weeks[0].length, 7); assert.strictEqual(m.weeks[4][6], '2027-01-02');
  assert.strictEqual(eh.monthRange, undefined, '월 범위 다시 받기는 머리 띠 일정표(서버 /me/calendar)로 옮겼다');
  assert.deepStrictEqual(eh.popupSpan(TODAY), { from: '2026-12-06', to: '2026-12-19' });
  const g = eh.gridWeeks('2026-12-06', 2);
  assert.strictEqual(g.length, 2); assert.strictEqual(g[1][6], '2026-12-19');
});

test('기관별 일정 화면에는 [일정표 보기]·월 달력 펼침이 없다(머리 띠로 통합), 팝업 [일정표 보기]는 maincal 을 연다', function () {
  const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'exechome.js'), 'utf8');
  assert.ok(SRC.indexOf('eh-cal-btn') < 0 && SRC.indexOf('일정표 접기') < 0 && SRC.indexOf('id="eh-cal"') < 0 && SRC.indexOf('calOpen') < 0 && SRC.indexOf('pendingCal') < 0);
  assert.strictEqual(eh.calendarHtml, undefined); assert.strictEqual(eh.showCalendar, undefined); assert.strictEqual(eh.needRange, undefined);
  assert.ok(/root\.maincal/.test(SRC) && SRC.indexOf("button: 'cal_from_popup'") > 0 && /after: after/.test(SRC), '팝업 → 달력 창, 경과 팝업은 달력 창이 닫힌 뒤');
});

test('행사표 거르기·묶기: 종류·지난 행사·내 참석, 같은 날 묶음, 날짜 미정은 맨 아래', function () {
  const rows = EVENTS.rows;
  let r = eh.filterEvents(rows, { kind: 'all', mine: false, pastEx: true }, TODAY);
  assert.deepStrictEqual(r.list, [E1, E2, E4, E5]); assert.strictEqual(r.pastHid, 1);
  r = eh.filterEvents(rows, { kind: 'all', mine: false, pastEx: false }, TODAY);
  assert.strictEqual(r.list.length, 5); assert.strictEqual(r.pastHid, 0);
  r = eh.filterEvents(rows, { kind: 'BOARD', mine: false, pastEx: true }, TODAY);
  assert.deepStrictEqual(r.list, [E2]);
  r = eh.filterEvents(rows, { kind: 'all', mine: true, pastEx: true }, TODAY);   // my_attend 가 전부 null
  assert.strictEqual(r.list.length, 0); assert.strictEqual(r.mineHid, 4);
  const withMine = ['ATTEND', 'ABSENT', 'PENDING', 'UNSET', null].map(function (c) { return ev({ my_attend: c }); });
  r = eh.filterEvents(withMine, { kind: 'all', mine: true, pastEx: true }, TODAY);
  assert.deepStrictEqual([r.list, r.mineHid], [[withMine[0]], 4]);
  assert.deepStrictEqual(eh.groupEvents([E2, E1, E4], 'asc').map(function (g) { return g.date; }), ['2026-12-08', '2026-12-10', '']);
  assert.deepStrictEqual(eh.groupEvents([E2, E1, E4], 'desc').map(function (g) { return g.date; }), ['2026-12-10', '2026-12-08', '']);
});

test('옛 행사 RATE_PRE(사용자 12-11): 서버가 줘도 단추·행사표·달력·요약·다음 일정에 안 나온다', function () {
  const old = ev({ event_cd: 'RATE_PRE' });
  const data = { today: TODAY, rows: [old, E2] };
  assert.ok(eh.EVENT_CODES.indexOf('RATE_PRE') < 0 && !('RATE_PRE' in eh.EVENT_LABEL));
  assert.deepStrictEqual(eh.filterEvents(data.rows, { kind: 'all', mine: false, pastEx: false }, TODAY).list, [E2]);
  assert.deepStrictEqual(eh.calendarItems(null, data, TODAY).map(function (x) { return x.label; }), ['이사회']);
  assert.strictEqual(eh.summaryModel('B1', null, data, TODAY).rows.length, 0);
  const r = row({ next_event: { event_cd: 'RATE_PRE', date: '2026-12-08' } });
  assert.strictEqual(eh.nextDate(r), '');
  const h = eh.casesBodyHtml({ excl: true, dir: 'asc' }, { rows: [r], scope: { all: true } }, data, TODAY, 'ok') + eh.eventsBodyHtml({ kind: 'all', mine: null, pastEx: false, evDir: 'asc' }, data, TODAY);
  assert.ok(h.indexOf('RATE_PRE') < 0 && h.indexOf('금리 승인') < 0);
});

test('요약 창 모델: 행사+제출 마감을 날짜순, 날짜 미정은 뒤, 미선정 건은 마감 없음, 기관 자료 없어도 행사만으로', function () {
  const m = eh.summaryModel('B2', CASES, EVENTS, TODAY);
  assert.strictEqual(m.name, '마바구'); assert.strictEqual(m.hasCase, true);
  assert.deepStrictEqual(m.rows.map(function (r) { return r.label; }), ['금리승인', '이사회', '제출 마감']);   // 12-03·12-10·12-23
  assert.strictEqual(m.rows[0].done, true);
  assert.deepStrictEqual(m.span, { from: '2026-11-06', to: '2027-04-06' });
  const m5 = eh.summaryModel('B5', CASES, EVENTS, TODAY);
  assert.ok(!m5.rows.some(function (r) { return r.label === '제출 마감'; }));
  const m3 = eh.summaryModel('B3', null, EVENTS, TODAY);   // 기관별 진행을 안 불러온 상태(행사표에서 열기)
  assert.strictEqual(m3.hasCase, false); assert.strictEqual(m3.name, '자차군'); assert.strictEqual(m3.rows.length, 1);
  assert.strictEqual(m3.rows[0].when, '확인 필요');
});

test('기관별 진행 표 마크업: 가운데 정렬 머리·정렬 단추·빈 표 1행·이스케이프·null 글자 없음·완료 거르기 표시', function () {
  const h = eh.casesBodyHtml({ excl: true, dir: 'asc' }, CASES, EVENTS, TODAY, 'ok');
  assert.ok(h.indexOf('id="eh-excl" checked') > 0);
  assert.ok(h.indexOf('입찰 및 협약 완료된 건은 제외') > 0 && h.indexOf('완료 2곳 숨김') > 0);
  assert.ok(h.indexOf('aria-sort="ascending"') > 0 && h.indexOf('data-eh-sort="cases"') > 0);
  assert.ok(h.indexOf('<span class="v">3<span>곳</span>') > 0, '목표 기관 3곳');
  assert.ok(h.indexOf('이번 주 일정') > 0 && h.indexOf('3<span>건</span>') > 0);
  assert.ok(h.indexOf('협약 종료일 기준') > 0);   // B2 마감은 expiry 기준
  assert.ok(h.indexOf('파하군') < 0, '완료 건은 숨김');
  const all = eh.casesBodyHtml({ excl: false, dir: 'asc' }, CASES, null, TODAY, 'ok');
  assert.ok(all.indexOf('파하군') > 0 && all.indexOf('입찰 종료(미선정)') > 0 && all.indexOf('일정이 없어') < 0);
  assert.ok(all.indexOf('<span class="v mut">—</span>') > 0, '행사를 못 받았으면 이번 주 수는 —');
  const empty = eh.casesBodyHtml({ excl: true, dir: 'asc' }, { rows: [], scope: { all: true } }, null, TODAY, 'ok');
  assert.ok(empty.indexOf('<thead>') > 0 && empty.indexOf('class="tb-empty') > 0, '빈 표도 머리 줄 + 빈 행 1줄');
  assert.ok(empty.indexOf('<td colspan="5"><span class="tb-empty-in"><span class="tb-empty-t">진행 중인 기관이 없습니다.</span></span></td>') > 0 && empty.indexOf('<button type="button" data-eh-act') < 0, '문구만(새 동작 없음)');
  const evil = row({ bid_case_id: 'X1', institution_name: '<img src=x onerror=alert(1)>', assignee_names: ['<b>'], step_cd: '"><script>' });
  const bad = eh.casesBodyHtml({ excl: true, dir: 'asc' }, { rows: [evil], scope: { all: true } }, null, TODAY, 'ok');
  assert.ok(bad.indexOf('<img') < 0 && bad.indexOf('<script') < 0 && bad.indexOf('<b>') < 0);
  const nul = eh.casesBodyHtml({ excl: true, dir: 'asc' }, { rows: [row({ bid_case_id: 'X2', institution_name: null })], scope: null }, null, TODAY, 'ok');
  assert.ok(nul.indexOf('null') < 0 && nul.indexOf('undefined') < 0);
  const odd = eh.casesBodyHtml({ excl: true, dir: 'asc' }, { rows: [row({ bid_case_id: '"><x', institution_name: '이상' })], scope: null }, null, TODAY, 'ok');
  assert.ok(odd.indexOf('data-eh-case') < 0, '모양이 틀린 건 번호는 누를 수 있는 단추로 만들지 않는다');
});

test('행사표 마크업: 미기입 꼬리표·참석 –·날짜 미정·취소 칩·거르기가 열로도 보임·빈 표 8열 1행', function () {
  const v = { kind: 'all', mine: null, pastEx: false, evDir: 'asc' };
  const h = eh.eventsBodyHtml(v, EVENTS, TODAY);
  assert.ok(h.indexOf('colspan="3"') > 0 && h.indexOf('>대표<') > 0 && h.indexOf('>본부장<') > 0 && h.indexOf('>부장<') > 0);
  assert.ok(h.indexOf('class="rs-chip none">미기입<') > 0, '시각·장소가 비면 미기입');
  assert.ok(h.indexOf('class="rs-chip none">확인 필요<') > 0 && h.indexOf('class="rs-chip none">미정<') < 0, '날짜 없는 행사는 확인 필요');
  assert.ok(h.indexOf('class="rs-chip none">취소<') > 0);
  assert.ok(h.indexOf('aria-label="설정 안 함">—<') > 0, '참석 UNSET 은 —');
  assert.ok(h.indexOf('id="eh-mine"') > 0 && h.indexOf('disabled') < 0 && h.indexOf('참석 행사만 보기') > 0 && h.indexOf('참석 설정이 아직 없어') < 0, '거르기는 늘 쓸 수 있다');
  assert.ok(h.indexOf('data-eh-kind="BOARD"') > 0 && h.indexOf('aria-pressed="true"') > 0);
  assert.ok(h.indexOf('지남') > 0, '지난 행사를 포함하면 날짜 칸에 지남');
  const none = eh.eventsBodyHtml({ kind: 'BOARD', mine: null, pastEx: true, evDir: 'asc' }, { rows: [], scope: null, from: '2026-11-06', to: '2027-04-06' }, TODAY);
  assert.ok(none.indexOf('<thead>') > 0 && none.indexOf('<td colspan="9">') > 0 && none.indexOf('class="tb-empty') > 0 && none.indexOf('data-eh-act="clear"') < 0 && none.indexOf('거르기 지우기') < 0);
  const evil = ev({ institution_name: '<img src=x onerror=1>', place: '"><script>x</script>', start_time: '<b>9</b>' });
  const bad = eh.eventsBodyHtml(v, { rows: [evil], scope: null }, TODAY);
  assert.ok(bad.indexOf('<img') < 0 && bad.indexOf('<script') < 0 && bad.indexOf('<b>9') < 0);
});

test('참석 값이 보인다(12-08): 참석·불참·대기, UNSET 은 —, 부장 칸은 부서 이름', function () {
  const e = ev({ attend_ceo: 'ATTEND', attend_exec_head: 'PENDING', attend_dept_head: 'ATTEND', attend_dept_names: ['지자체영업부', '재무부'] });
  const h = eh.eventsBodyHtml({ kind: 'all', mine: null, pastEx: false, evDir: 'asc' }, { rows: [e, ev({ attend_ceo: 'ABSENT' })] }, TODAY);
  ['>참석<', '>대기<', '>불참<', '>지자체영업부 외 1<', 'aria-label="설정 안 함">—<'].forEach(function (t) { assert.ok(h.indexOf(t) > 0, t); });
});

test('달력·팝업 마크업:팝업은 누를 곳 없는 칸, 이스케이프', function () {
  const items = eh.calendarItems(CASES, EVENTS, TODAY);
  const cal = eh.gridHtml(eh.monthWeeks(2026, 11).weeks, items, TODAY, { month: 11, interactive: true, labelledby: 'x' });
  assert.ok(cal.indexOf('aria-current="date"') > 0 && cal.indexOf('data-eh-case="B2"') > 0);
  // 하루 maxShow 건을 넘으면 '+n건' 단추(누르면 펼침), openDays 에 든 날은 전부 + '접기'
  const many = [1, 2, 3, 4].map(function (i) { return { caseId: 'C' + i, name: '기관' + i, label: '이사회', date: '2026-12-10', due: false, done: false }; });
  const g3 = eh.gridHtml(eh.monthWeeks(2026, 11).weeks, many, TODAY, { month: 11, interactive: true, maxShow: 2 });
  assert.ok(g3.indexOf('data-eh-more="2026-12-10"') > 0 && g3.indexOf('+2건') > 0 && g3.indexOf('기관3') < 0 && g3.indexOf('aria-expanded="false"') > 0);
  const g4 = eh.gridHtml(eh.monthWeeks(2026, 11).weeks, many, TODAY, { month: 11, interactive: true, maxShow: 2, openDays: { '2026-12-10': true } });
  assert.ok(g4.indexOf('기관4') > 0 && g4.indexOf('>접기<') > 0);
  assert.strictEqual(eh.gridHtml(eh.monthWeeks(2026, 11).weeks, many.slice(0, 2), TODAY, { month: 11, interactive: true, maxShow: 2 }).indexOf('data-eh-more'), -1, '두 건까지는 그대로');
  // 칩에 자기 속성을 다는 길(머리 띠 일정표): 이스케이프된 속성·aria-pressed
  const chip = eh.gridHtml(eh.monthWeeks(2026, 11).weeks, [{ caseId: 'X', name: '<b>가</b>', label: '이사회', date: '2026-12-10', due: false, done: false, btnAttr: 'data-mc-i="0"', sel: true }], TODAY, { month: 11, interactive: true });
  assert.ok(chip.indexOf('data-mc-i="0"') > 0 && chip.indexOf('aria-pressed="true"') > 0 && chip.indexOf('<b>가') < 0);
  const p = eh.popupHtml({ today: TODAY, items: eh.popupItems(CASES, EVENTS, TODAY) });
  assert.ok(p.indexOf('이번 주와 다음 주 일정') > 0 && p.indexOf('오늘 그만 보기') > 0 && p.indexOf('id="eh-pop-cal"') > 0);
  assert.ok(p.indexOf('data-eh-case') < 0, '팝업의 일정 칸은 단추가 아니다');
  assert.ok(p.indexOf('보기만') < 0, '제목 옆 꼬리표 없음');
  assert.strictEqual(eh.popupItems(CASES, EVENTS, TODAY).length, 3);   // 12-06~12-19: E1(12-08)·E2(12-10)·B1 마감(12-08). B2 마감 12-23·E3 12-03 은 밖
});

test('첫 진입 팝업 게이트: 임원 계열 + 2주 일정 1건 이상 + 오늘 그만 보기 아님', function () {
  assert.strictEqual(logic.shouldShowExecPopup({ exec: true, count: 2, skipped: false }), true);
  assert.strictEqual(logic.shouldShowExecPopup({ exec: true, count: 0, skipped: false }), false);
  assert.strictEqual(logic.shouldShowExecPopup({ exec: true, count: 2, skipped: true }), false);
  assert.strictEqual(logic.shouldShowExecPopup({ exec: false, count: 2, skipped: false }), false);
  assert.strictEqual(logic.shouldShowExecPopup(null), false);
  assert.strictEqual(logic.shouldShowOverduePopup({ sales: true, count: 1, skipped: false }), true);   // 경과 팝업 게이트는 그대로
});

test('nav: 임원은 일정관리 두 항목 + 기존 이사회 자료 작성, 영업부장은 제안 준비·일정관리·연관 업무, 그 밖은 안 보인다', function () {
  const plan = function (v, ctx) { const c = nav.build(v, ctx).filter(function (x) { return x.id === 'plan'; })[0]; return c || null; };
  const exec = plan(ALL_ON, { role: '임원' });
  assert.deepStrictEqual(exec.items.map(function (i) { return i.id; }), [nav.EXEC_EVENTS_ID, nav.EXEC_CASES_ID, nav.BOARD_ID, nav.HISTORY_PREP_ID]);   // 12-14 제안 준비이력은 대표·본부장도 본다(연관 업무 맨 뒤). 일정관리 안 순서 = 행사별 일정 → 기관별 일정(12-07 오후). 이사회 자료 작성은 원래 임원에게도 보이던 기존 항목
  assert.ok(nav.build(ALL_ON, { role: '임원' }).some(function (c) { return c.id === 'manage' && c.items.some(function (i) { return i.id === nav.PROPOSAL_CHECK_ID; }); }), '12-14 qa P3-5: 임원도 제안서 작업이력 입구');
  assert.strictEqual(exec.showSubs, true);   // 보이는 소제목이 일정관리·연관 업무 둘이고 plan 은 soloSubs 라 소제목이 그려진다
  assert.deepStrictEqual(exec.items.map(function (i) { return i.label; }).slice(0, 2), ['주요 일정', '기관별 일정']);
  exec.items.slice(0, 2).forEach(function (i) { assert.strictEqual(i.sub, '일정관리'); assert.strictEqual(nav.badgeOf(i), ''); });
  const head = plan(ALL_ON, { role: '영업부장' });
  assert.deepStrictEqual(head.items.map(function (i) { return i.id; }), [nav.PREP_ID, nav.EXEC_EVENTS_ID, nav.EXEC_CASES_ID, nav.BOARD_ID, nav.PLANS_ID, nav.HISTORY_PREP_ID]);
  assert.strictEqual(head.showSubs, true);
  ['영업팀', '영업팀장', '디자이너', '전산팀', '전산팀장', '예산팀', '예산팀장', ''].forEach(function (role) {
    const c = plan(ALL_ON, { role: role });
    assert.ok(!c || !c.items.some(function (i) { return i.id === nav.EXEC_CASES_ID || (i.id === nav.EXEC_EVENTS_ID && role !== '영업팀' && role !== '영업팀장'); }), role || '(역할 없음)');
  });
  const master = plan(ALL_ON, { role: '임원', master: true });
  assert.ok(!master || !master.items.some(function (i) { return i.id === nav.EXEC_CASES_ID; }), '마스터는 서버가 막는다');
  const noMap = Object.assign({}, ALL_ON, { map: false });
  ['임원', '영업부장'].forEach(function (role) {
    const c = plan(noMap, { role: role });
    assert.ok(!c || !c.items.some(function (i) { return i.id === nav.EXEC_CASES_ID; }), role + ' map 꺼짐');
  });
  assert.deepStrictEqual(nav.EXEC_ROLES, ['임원', '영업부장']);
});

test('nav.homeIdFor·homeItemId·expectsExecHome: 임원·영업부장의 첫 화면은 행사별 일정, 나머지는 그대로', function () {
  assert.strictEqual(nav.EXEC_HOME_ID, nav.EXEC_EVENTS_ID);
  assert.strictEqual(nav.homeIdFor({ role: '임원' }), nav.EXEC_EVENTS_ID);
  assert.strictEqual(nav.homeIdFor({ role: '영업부장' }), nav.EXEC_EVENTS_ID);
  assert.strictEqual(nav.homeIdFor({ role: '영업팀' }), nav.HOME_ID);
  assert.strictEqual(nav.homeIdFor({ role: '디자이너' }), nav.HOME_ID);
  assert.strictEqual(nav.homeIdFor({ role: '예산팀' }), nav.BOARD_ID);
  assert.strictEqual(nav.homeIdFor({ role: '임원', master: true }), null);
  assert.strictEqual(nav.homeIdFor({ role: '' }), null);
  const tabs = [{ id: 'map', label: '전국 지도' }];
  const first = function (role, v) { const c = { role: role }; return nav.homeItemId(nav.build(v || ALL_ON, c), 'map', tabs, c); };
  assert.strictEqual(first('임원'), nav.EXEC_EVENTS_ID);
  assert.strictEqual(first('영업부장'), nav.EXEC_EVENTS_ID);
  assert.strictEqual(first('임원', Object.assign({}, ALL_ON, { map: false })), null);
  assert.strictEqual(nav.expectsHome({ role: '임원' }, true), false);       // 포털이 아니다
  assert.strictEqual(nav.expectsExecHome({ role: '임원' }, true), true);
  assert.strictEqual(nav.expectsExecHome({ role: '임원' }, false), false);   // 본체가 없으면 경과 팝업을 미루지 않는다
  assert.strictEqual(nav.expectsExecHome({ role: '영업부장' }, true), true);
  assert.strictEqual(nav.expectsExecHome({ role: '영업팀' }, true), false);
  assert.strictEqual(nav.expectsExecHome({ role: '임원', master: true }, true), false);
  assert.strictEqual(nav.isExecViewer({ role: '임원' }), true);
  assert.strictEqual(nav.isExecViewer({ role: '영업부장' }), true);
  assert.strictEqual(nav.isExecViewer({ role: '영업팀장' }), false);
  const H = nav.EXEC_HOME_ID;
  const pin = nav.openTab([], { id: H, label: '행사별 일정' }, null, undefined, H);
  assert.strictEqual(nav.closeTab(pin.tabs, H, H, H).tabs.length, 1, '고정 탭(행사별 일정)은 닫히지 않는다');
  const two = nav.openTab(pin.tabs, { id: nav.EXEC_CASES_ID, label: '기관별 일정' }, H, undefined, H).tabs;
  assert.strictEqual(two.length, 2);
  assert.strictEqual(nav.closeTab(two, nav.EXEC_CASES_ID, nav.EXEC_CASES_ID, H).tabs.length, 1, '기관별 일정은 일반 탭이라 닫을 수 있다');
});

test('팝업 2주 창 경계(사용자 보고: 팝업이 안 뜸): 오늘 월요일 12-07 이면 창은 12-06(일)~12-19(토), 12-21(월) 이사회 한 건뿐이면 0건이라 안 뜬다', function () {
  assert.deepStrictEqual(eh.popupSpan(TODAY), { from: '2026-12-06', to: '2026-12-19' });
  const board = ev({ bid_case_id: 'B9', institution_name: '라마시', event_cd: 'BOARD', plan_date: '2026-12-21' });
  const only = eh.popupItems({ rows: [] }, { today: TODAY, rows: [board] }, TODAY);
  assert.strictEqual(only.length, 0);
  assert.strictEqual(logic.shouldShowExecPopup({ exec: true, count: only.length, skipped: false }), false);
  const edge = eh.popupItems({ rows: [] }, { today: TODAY, rows: [ev({ plan_date: '2026-12-19' }), ev({ plan_date: '2026-12-20' }), ev({ plan_date: '2026-12-06' })] }, TODAY);
  assert.deepStrictEqual(edge.map(function (x) { return x.date; }).sort(), ['2026-12-06', '2026-12-19']);   // 12-19(토)까지 포함, 12-20(일)은 밖
  assert.strictEqual(eh.popupItems({ rows: [] }, { today: '2026-12-14', rows: [board] }, '2026-12-14').length, 1);   // 한 주 뒤(12-14)면 12-21 이 창 안
});

test('exechome.js 소스: 읽기만(쓰기 요청 없음), confirm 없음, 서버 글을 innerHTML 로 쓰지 않음, 화면·버튼 머리글 사용', function () {
  assert.ok(!/method:\s*'(POST|PUT|PATCH|DELETE)'/i.test(SRC));
  assert.ok(!/\bconfirm\s*\(/.test(SRC));
  assert.ok(!/innerHTML\s*=\s*[^;]*\.(message|detail)/.test(SRC));
  assert.ok(SRC.indexOf("'X-Screen-Id'") > 0 && SRC.indexOf("'X-Button-Id'") > 0);
  assert.ok(SRC.indexOf("'/exec-home/cases'") > 0 && SRC.indexOf("'/exec-home/events'") > 0);
  assert.ok(SRC.indexOf('Malgun') < 0);
});

test('app.js 연결: showSoon 분기·onTabChange 해제·계정 변경·resetScreens·첫 화면·팝업 연쇄(기존 줄은 보존)', function () {
  assert.ok(APP.indexOf('root.exechome.kindOf(itemId)') > 0);
  assert.ok(APP.indexOf("document.getElementById('exec-root')") > 0 && APP.indexOf('root.exechome.mount(execEl, execKind)') > 0);
  assert.ok(/if \(tab !== 'soon' && root\.exechome && root\.exechome\.unmount\) root\.exechome\.unmount\(\);/.test(APP));
  assert.ok(APP.indexOf('root.exechome.onProfileChange()') > 0);
  assert.ok(/\['portal', 'kbboard', 'dashboard', 'plans', 'results'\]\.forEach/.test(APP), '기존 배열 줄 보존');
  assert.ok(/root\.exechome && root\.exechome\.unmount\) root\.exechome\.unmount\(\);[^\n]*\n\s*if \(root\.render && root\.render\.clearSelection\)/.test(APP));
  assert.ok(/root\.nav\.expectsHome\(args\.ctx, !!\(root\.portal && root\.portal\.mount\)\) \|\| root\.nav\.expectsExecHome\(args\.ctx, !!\(root\.exechome && root\.exechome\.mount\)\)/.test(APP));
  assert.ok(APP.indexOf("homeId() === root.nav.EXEC_HOME_ID && !(root.exechome && root.exechome.mount)") > 0);
  assert.ok(APP.indexOf("homeId() === root.nav.EXEC_CASES_ID") < 0, '첫 화면 판정은 EXEC_HOME_ID 한 곳');
  assert.ok(APP.indexOf('title="시작화면 (닫을 수 없음)"') > 0 && APP.indexOf("EXEC_HOME_ID ? '시작화면' : esc(t.label)") > 0, '임원 고정 탭 글자는 시작화면');
  assert.ok(APP.indexOf("'기관영업지원 시스템, 시작화면으로 가기'") > 0 && APP.indexOf('행사별 일정으로 가기') < 0);
  assert.ok(APP.indexOf('if (homeId() !== root.nav.BOARD_ID && !(root.portal && root.portal.mount)) { flushOverdue(); return; }') > 0, '포털 가드 줄은 원문 보존');
  assert.ok(/root\.exechome\.onLogin\(a\.ctx, a\.id, next\)/.test(APP));
  assert.ok(APP.indexOf('root.exechome.cancelPopupChain()') > 0 && APP.indexOf('root.exechome.cancelPopupChain()') < APP.indexOf('root.dlg.closeAll()'), '팝업 연쇄 끊기는 closeAll 앞');
  assert.ok(typeof eh.cancelPopupChain === 'function');
});

test('index.html: #exec-root 한 개, exechome.js 는 results.js 뒤·admin.js·app.js 앞, CSS 블록(협약 성과 관리 블록 뒤·새 hex·12px 미만·채운 주버튼·box-shadow 금지)', function () {
  assert.ok(/<div id="exec-root" style="display:none;"><\/div>/.test(HTML));
  assert.strictEqual(HTML.split('id="exec-root"').length, 2);
  const at = function (s) { return HTML.indexOf('<script src="js/' + s + '"></script>'); };
  assert.strictEqual(HTML.split('js/exechome.js').length, 2);
  assert.ok(at('exechome.js') > at('results.js') && at('exechome.js') < at('admin.js') && at('exechome.js') < at('app.js') && at('exechome.js') > at('tblempty.js') && at('exechome.js') > at('logic.js'));
  const a = HTML.indexOf('/* 임원 시작화면 시작'), b = HTML.indexOf('/* 임원 시작화면 끝 */');
  assert.ok(a > 0 && b > a && a > HTML.indexOf('/* 협약 성과 관리 끝 */'));
  const css = HTML.slice(a, b).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(css), '새 hex 금지(토큰만)');
  (css.match(/font-size:\s*(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)/)[1]) >= 12, m); });
  (css.match(/font:[^;}]*?(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)px/)[1]) >= 12, m); });
  assert.ok(!/background:\s*var\(--accent-color\)\s*[;}]/.test(css) && !/box-shadow/.test(css));
  assert.ok(!/Malgun|Consolas/.test(css));
  assert.ok(/\.eh-tt thead tr \+ tr th\s*\{[^}]*font-size:\s*14px/.test(css), '표 둘째 머리줄은 14px');
  assert.ok(/\.eh-yes\s*\{[^}]*font-weight:\s*700[^}]*var\(--fg\)/.test(css) && /\.eh-abs\s*\{[^}]*font-weight:\s*400[^}]*var\(--muted\)/.test(css), '참석은 굵게, 불참은 옅게');
  assert.ok(/\.eh-who\s*\{[^}]*word-break:\s*keep-all/.test(css));
});
