'use strict';
// 시작화면 '오늘 할 일' 패널(NEXT 186, 2026-12-14). 규격: handoff/agents/design-reviewer/2026-12-14_0104_a893d581.md 6절,
// 서버 응답 키: handoff/agents/backend-dev/2026-12-14_0112_a3988d9e.md 3절. 순수 함수·마크업·문구 표·CSS·소스 규칙을 본다(DOM 없음).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const portal = require('../js/portal.js');
const ROOT = path.join(__dirname, '..');
function src(f) { return fs.readFileSync(path.join(ROOT, f), 'utf8'); }
const T = portal.T.today;
const P = src('js/portal.js'), HTML = src('index.html');

function it(o) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '강남구', step_cd: 'FIN_COMMITTEE', date: '2026-12-17', days: 3,
    date_source: 'OWN', date_ms: null, date_tbd: false, date_estimated: false, next_cd: 'DO_STEP', docs_ready: null, docs_required: null }, o || {});
}
function many(n, o) { const a = []; for (let i = 0; i < n; i += 1) a.push(it(Object.assign({ bid_case_id: 'B' + i, institution_name: '기관' + i }, typeof o === 'function' ? o(i) : o))); return a; }

test('P.todayRole: 대상 역할(영업팀·영업팀장·디자이너·전산팀·전산팀장)만 패널을 그린다', function () {
  ['영업팀', '영업팀장', '디자이너', '전산팀', '전산팀장'].forEach(function (r) { assert.strictEqual(portal.todayRole(r), true, r); });
  ['영업부장', '예산팀', '임원', '대표', '', null, undefined].forEach(function (r) { assert.strictEqual(portal.todayRole(r), false, String(r)); });
  assert.ok(portal.skeletonHtml('영업팀').indexOf('id="pt-todo-pane"') > 0 && portal.skeletonHtml('영업팀').indexOf('id="pt-notes"') > 0);
  assert.ok(portal.skeletonHtml('영업부장').indexOf('pt-todo-pane') < 0 && portal.skeletonHtml('영업부장').indexOf('pt-notes') < 0);
  assert.ok(portal.skeletonHtml('영업부장').indexOf('id="pt-wait"') > 0, '대기 패널은 그대로');
});

test('마크업(규격 6-1): 제목·인사 줄·칩 그룹·목록 ol·꼬리, 본문 안내 문구 없음', function () {
  const h = portal.todayPaneHtml();
  assert.ok(h.indexOf('<section class="pt-pane todo" id="pt-todo-pane" aria-labelledby="pt-todo-h" aria-busy="true">') === 0);
  assert.ok(h.indexOf('<h3 id="pt-todo-h">오늘 할 일</h3><span class="r" id="pt-tr"></span>') > 0);
  assert.ok(h.indexOf('<p class="pt-hello" id="pt-hello"></p>') > 0);
  assert.ok(h.indexOf('<div class="pt-mchips" id="pt-mchips" role="group" aria-label="팀원별로 보기" hidden></div>') > 0);
  assert.ok(h.indexOf('<div class="pt-sc" id="pt-todo-sc" tabindex="0"><ol class="pt-todo" id="pt-todo" aria-labelledby="pt-todo-h"></ol></div>') > 0);
  assert.ok(h.indexOf('<div class="pt-tf" id="pt-ttf"></div>') > 0);
  assert.ok(h.indexOf('pt-span') < 0, '기간 표시 없음');
  assert.strictEqual((h.match(/<p (?![^>]*id="pt-flash")/g) || []).length, 1, '문장은 인사 줄 하나(상태)뿐 — 본문 안내 문구 금지(빈 안내 칸 #pt-flash 는 제외)');
});

test("화면에 나오는 모든 글에 'AI' 낱말이 없다(사전·뼈대·줄·칩·인사 줄·띠)", function () {
  const no = function (s, what) { assert.ok(!/AI/.test(s), what + ': ' + s); };
  no(JSON.stringify(T), 'P.T.today');
  no(portal.todayPaneHtml(), '뼈대');
  const steps = Object.keys(T.stepName), nexts = ['CALL_INSTITUTION', 'SET_EVENT_DATE', 'SET_BOARD_DATE', 'SET_TARGET_DATE', 'SET_PROPOSAL_PLAN', 'REQUEST_SUBMIT_CONFIRM', 'DO_STEP', 'NOPE'];
  steps.forEach(function (sc) { nexts.forEach(function (nx) { [false, true].forEach(function (lead) { [false, true].forEach(function (tbd) {
    no(portal.todaySay(it({ step_cd: sc, next_cd: nx, date_tbd: tbd }), lead), sc + '/' + nx);
  }); }); }); });
  const d = { view_cd: 'LEAD', team_resolved: true, total: 9, overdue_n: 2, auto_approver_excluded_n: 3, members: [{ key: 'a', name: '김영업', count: 5, overdue_n: 1 }, { key: 'b', name: '박영업', count: 4, overdue_n: 0 }],
    items: many(3, { assignee_names: ['김영업'], member_keys: ['a'], date_estimated: true, date_source: 'SUBMIT_DUE', date_ms: 'PROPOSAL_SUBMIT' }) };
  no(portal.todayListHtml(d, '', { year: 2026 }), '줄'); no(portal.todayChipsHtml(d, 'a', false), '칩');
  no(portal.todayHelloHtml(d, '김영업', 2), '인사'); no(portal.todayStripHtml(d), '띠'); no(portal.todayFootHtml(portal.todayList(Object.assign({ pin_max: 3 }, d, { total: 12, items: many(12) }), '', false), '<button>x</button>'), '꼬리');
  assert.strictEqual(portal.todaySay(it({ next_cd: 'X', step_cd: 'ZZZ' }), false), '', '모르는 코드는 빈 글(가짜 문장 없음)');
});

test('문구 표(규격 6-3): 팀원 명령형 / 팀장 상태형, 조사는 표에 박혀 있다', function () {
  const rows = [
    [{ next_cd: 'CALL_INSTITUTION' }, '예상 공고일 확인이 필요합니다', '예상 공고일 확인 필요'],
    [{ next_cd: 'SET_EVENT_DATE', step_cd: 'FIN_COMMITTEE' }, '금리승인 날짜를 넣으세요', '금리승인 날짜 미입력'],
    [{ next_cd: 'SET_EVENT_DATE', step_cd: 'BIZ_COMMITTEE', date_tbd: true }, '출연금심의위원회 날짜가 정해지면 넣으세요', '출연금심의위원회 날짜 미정'],
    [{ next_cd: 'SET_EVENT_DATE', step_cd: 'PT' }, '제안발표 날짜를 넣으세요', '제안발표 날짜 미입력'],
    [{ next_cd: 'SET_EVENT_DATE', step_cd: 'CEREMONY' }, '협약식 날짜를 넣으세요', '협약식 날짜 미입력'],
    [{ next_cd: 'SET_BOARD_DATE', step_cd: 'BOARD' }, '이사회 날짜를 넣으세요', '이사회 날짜 미입력'],
    [{ next_cd: 'SET_BOARD_DATE', step_cd: 'BOARD', date_tbd: true }, '이사회 날짜가 정해지면 넣으세요', '이사회 날짜 미정'],
    [{ next_cd: 'REQUEST_SUBMIT_CONFIRM', step_cd: 'PT' }, '[제안 준비완료]로 사내 제출 확인을 받으세요', '사내 제출 확인 전'],
    [{ next_cd: 'SET_TARGET_DATE' }, '목표일을 넣으세요', '목표일 미입력'],
    [{ next_cd: 'SET_PROPOSAL_PLAN' }, '담당자와 마감일정을 정하세요', '담당자·마감일정 미정'],
    [{ next_cd: 'DO_STEP', step_cd: 'START' }, '담당자를 지정하세요', '담당자 미지정'],
    [{ next_cd: 'DO_STEP', step_cd: 'NOTICE_CHECK' }, '입찰 공고를 확인하세요', '공고 확인 전'],
    [{ next_cd: 'DO_STEP', step_cd: 'INST_ANALYSIS' }, '기관 정보 분석을 마치세요', '기관 정보 분석 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'PROFIT' }, '수익성분석을 마치세요', '수익성분석 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'FIN_COMMITTEE' }, '금리승인을 받으세요', '금리승인 전'],
    [{ next_cd: 'DO_STEP', step_cd: 'BIZ_COMMITTEE' }, '출연금심의위원회를 거치세요', '출연금심의위원회 전'],
    [{ next_cd: 'DO_STEP', step_cd: 'BOARD' }, '이사회 준비를 마치세요', '이사회 준비 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'PREP_WRITE' }, '제안서와 서류를 마무리하세요', '제안서·서류 작성 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'PREP_APPR' }, '제안서 품의를 올리세요', '제안서 품의 전'],
    [{ next_cd: 'DO_STEP', step_cd: 'PT' }, '제안발표를 준비하세요', '제안발표 준비 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'RESULT' }, '결과발표를 확인하세요', '결과발표 대기'],
    [{ next_cd: 'DO_STEP', step_cd: 'PRIORITY_NEGO' }, '우선협상을 진행하세요', '우선협상 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'AGREE_LEGAL' }, '협약서를 마무리하세요', '협약서 진행 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'AFTER_CARE' }, '사후 관리를 챙기세요', '사후 관리 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'CEREMONY' }, '협약식을 준비하세요', '협약식 준비 중'],
    [{ next_cd: 'DO_STEP', step_cd: 'PREP_PLAN' }, '담당자 및 마감일정', '담당자 및 마감일정'],   // 표에 없는 코드 = 단계 이름
  ];
  rows.forEach(function (r) {
    assert.strictEqual(portal.todaySay(it(r[0]), false), r[1], JSON.stringify(r[0]) + ' 팀원');
    assert.strictEqual(portal.todaySay(it(r[0]), true), r[2], JSON.stringify(r[0]) + ' 팀장');
  });
  // 단계 이름 두 가지 예외: BOARD = 이사회, START = 담당자 지정
  assert.strictEqual(portal.todayStepName('BOARD'), '이사회');
  assert.strictEqual(portal.todayStepName('START'), '담당자 지정');
  assert.strictEqual(portal.todayStepName('PT'), '제안발표(PT)');
  assert.strictEqual(portal.todayStepName('NOPE'), '');
});

test('D-n 칸 네 상태: 지남(is-over·시계) / 3일 안(is-hot·▲) / 그 뒤(기본) / 미정(is-none), sr-only 낭독', function () {
  const over = portal.todayDday(-12, false), zero = portal.todayDday(0, false), hot = portal.todayDday(3, false), calm = portal.todayDday(4, false);
  assert.ok(over.indexOf('class="pt-dday is-over"') > 0 && over.indexOf('<circle') > 0 && over.indexOf('D+12') > 0 && over.indexOf('<span class="sr-only"> (12일 지남)</span>') > 0);
  assert.ok(zero.indexOf('class="pt-dday is-hot"') > 0 && zero.indexOf('M5 1l4.5 8h-9z') > 0 && zero.indexOf('D-day') > 0 && zero.indexOf('(오늘)') > 0);
  assert.ok(hot.indexOf('class="pt-dday is-hot"') > 0 && hot.indexOf('M5 1l4.5 8h-9z') > 0 && hot.indexOf('D-3') > 0 && hot.indexOf('(3일 남음)') > 0);
  assert.ok(portal.todayDday(1, false).indexOf('is-hot') > 0);
  assert.ok(calm.indexOf('class="pt-dday"') > 0 && calm.indexOf('is-hot') < 0 && calm.indexOf('<svg') < 0 && calm.indexOf('D-4') > 0 && calm.indexOf('(4일 남음)') > 0);
  assert.ok(portal.todayDday(null, true).indexOf('class="pt-dday is-none">미정<span class="sr-only"> (날짜 미정으로 표시됨)</span>') > 0);
  assert.ok(portal.todayDday(null, false).indexOf('<span class="sr-only"> (날짜 없음)</span>') > 0);
  assert.ok(portal.todayDday(undefined, false).indexOf('is-none') > 0 && portal.todayDday('', false).indexOf('is-none') > 0, '가짜 D-n 을 그리지 않는다');
  // 네 상태가 클래스 한 곳으로 가려진다
  assert.deepStrictEqual([over, hot, calm, portal.todayDday(null)].map(function (x) { return /class="pt-dday( is-\w+)?"/.exec(x)[1] || ''; }), [' is-over', ' is-hot', '', ' is-none']);
});

test('영업 줄: 기관·단계·문장·서류·날짜 기준·추정·제출 마감 기준·팀장 담당자', function () {
  const base = it({ step_cd: 'FIN_COMMITTEE', next_cd: 'SET_EVENT_DATE', date_source: 'MILESTONE', date_ms: 'BOARD' });
  const h = portal.todayRowHtml(base, { lead: false, i: 2, year: 2026 });
  assert.ok(h.indexOf('<li style="--i:2"><button type="button" class="pt-trow" data-pt-case="B1">') === 0);
  assert.ok(h.indexOf('<span class="dt">12-17</span>') > 0 && h.indexOf('class="est"') < 0);
  assert.ok(h.indexOf('<span class="org" title="강남구">강남구</span><span class="stp">금리승인</span>') > 0);
  assert.ok(h.indexOf('<span class="say">금리승인 날짜를 넣으세요</span>') > 0);
  assert.ok(h.indexOf('<span class="basis">이사회 날짜 기준</span>') > 0);
  assert.ok(h.indexOf('class="nm"') < 0 && h.indexOf('class="frac"') < 0);
  // 해가 다르면 YY-MM-DD
  assert.ok(portal.todayRowHtml(it({ date: '2027-01-05' }), { year: 2026 }).indexOf('<span class="dt">27-01-05</span>') > 0);
  // 추정: 날짜 뒤에 '추정'
  const est = portal.todayRowHtml(it({ date_estimated: true, date_source: 'NOTICE_EXPECTED' }), { year: 2026 });
  assert.ok(est.indexOf('<span class="dt">12-17<span class="est">추정</span></span>') > 0 && est.indexOf('class="basis"') < 0);
  // 제출 마감 기준
  // 제출 줄 표기: 'X 기준' 꼴이 아니라 이름 그대로
  assert.ok(portal.todayRowHtml(it({ date_source: 'SUBMIT_DUE', date_ms: 'PROPOSAL_SUBMIT' }), {}).indexOf('<span class="basis">제안 공고마감일</span>') > 0);
  assert.ok(portal.todayRowHtml(it({ date_source: 'SUBMIT_DUE', date_ms: 'PROPOSAL' }), {}).indexOf('<span class="basis">제안서 작성기한</span>') > 0);
  assert.strictEqual(portal.todayBasis(it({ date_source: 'SUBMIT_DUE', date_ms: 'PT' })), '', '두 이름 밖이면 비움');
  assert.strictEqual(T.submitBasis, undefined, '제출 마감 기준 문구 폐지');
  // 제안서 단계 자기 날짜(OWN + PROPOSAL)도 작성기한을 붙인다
  assert.ok(portal.todayRowHtml(it({ date_source: 'OWN', date_ms: 'PROPOSAL' }), {}).indexOf('<span class="basis">제안서 작성기한</span>') > 0);
  // 제출 두 이름은 날짜 출처와 관계없이 이름만('… 날짜 기준' 없음)
  assert.strictEqual(portal.todayBasis({ date_source: 'MILESTONE', date_ms: 'PROPOSAL_SUBMIT' }), '제안 공고마감일');
  assert.strictEqual(portal.todayBasis({ date_source: 'MILESTONE', date_ms: 'PROPOSAL' }), '제안서 작성기한');
  assert.strictEqual(portal.todayBasis(it({ date_source: 'OWN', date_ms: 'PROPOSAL_SUBMIT' })), '제안 공고마감일');
  // 고비 이름
  [['PT', '제안발표'], ['FIN_COMMITTEE', '금리승인'], ['BIZ_COMMITTEE', '출연금심의위원회'], ['BOARD', '이사회'], ['CEREMONY', '협약식']].forEach(function (p) {
    assert.strictEqual(portal.todayBasis(it({ date_source: 'MILESTONE', date_ms: p[0] })), p[1] + ' 날짜 기준', p[0]);
  });
  assert.strictEqual(portal.todayBasis(it({ date_source: 'OWN' })), '');
  assert.strictEqual(portal.todayBasis(it({ date_source: 'MILESTONE', date_ms: 'NOPE' })), '');
  // 서류 n/m 은 PREP_WRITE 이고 필요 서류가 있을 때만
  assert.ok(portal.todayRowHtml(it({ step_cd: 'PREP_WRITE', docs_ready: 3, docs_required: 7 }), {}).indexOf('<span class="frac">서류 3/7</span>') > 0);
  assert.ok(portal.todayRowHtml(it({ step_cd: 'PREP_WRITE', docs_ready: 0, docs_required: 0 }), {}).indexOf('class="frac"') < 0);
  assert.ok(portal.todayRowHtml(it({ step_cd: 'PREP_WRITE', docs_ready: null, docs_required: null }), {}).indexOf('class="frac"') < 0);
  assert.ok(portal.todayRowHtml(it({ step_cd: 'PREP_APPR', docs_ready: 3, docs_required: 7 }), {}).indexOf('class="frac"') < 0);
  // 팀장: 담당자 이름(2명 이상이면 '외 n'), 비면 뺀다, 이름 문장은 상태형
  const lead = portal.todayRowHtml(it({ next_cd: 'DO_STEP', step_cd: 'PT', assignee_names: ['김영업', '박영업'], is_me: true }), { lead: true });
  assert.ok(lead.indexOf('<span class="l2"><span class="nm">김영업 외 1</span><span class="say">제안발표 준비 중</span>') > 0);
  assert.ok(portal.todayRowHtml(it({ assignee_names: [] }), { lead: true }).indexOf('class="nm"') < 0);
  assert.ok(portal.todayRowHtml(it({ assignee_names: ['김영업'] }), { lead: true }).indexOf('<span class="nm">김영업</span>') > 0);
  // 서버 글은 esc
  assert.ok(portal.todayRowHtml(it({ institution_name: '<b>x</b>' }), {}).indexOf('<b>x</b>') < 0);
});

test('디자이너·전산 줄: 단계(state_name)·날짜 이름(제안 공고마감일/제안발표), 서류·기준·담당자 없음, 작업함으로', function () {
  const h = portal.todayRowHtml(it({ kind_cd: 'DESIGN', state_name: '작성 중', date_ms: 'PROPOSAL_SUBMIT', assignee_names: ['x'], docs_required: 5, docs_ready: 1, date_source: 'MILESTONE' }), { work: true, i: 3, year: 2026 });
  assert.ok(h.indexOf('<li style="--i:3"><button type="button" class="pt-trow" data-pt-go="tasks">') === 0);
  assert.ok(h.indexOf('<span class="stp">작성 중</span>') > 0 && h.indexOf('<span class="say">제안 공고마감일</span>') > 0);
  assert.ok(h.indexOf('class="frac"') < 0 && h.indexOf('class="basis"') < 0 && h.indexOf('class="nm"') < 0 && h.indexOf('data-pt-case') < 0);
  assert.ok(portal.todayRowHtml(it({ state_name: '작성 중', date_ms: 'PT' }), { work: true }).indexOf('<span class="say">제안발표</span>') > 0);
});

test('디자이너·전산 줄 문구 1214: PROPOSAL → 제안서 작성기한, PROPOSAL_SUBMIT → 제안 공고마감일, 옛 "제출 마감" 없음', function () {
  const w = function (dm) { return portal.todayRowHtml(it({ state_name: '작성 중', date_ms: dm }), { work: true }); };
  assert.ok(w('PROPOSAL').indexOf('<span class="say">제안서 작성기한</span>') > 0, 'PROPOSAL');
  assert.ok(w('PROPOSAL_SUBMIT').indexOf('<span class="say">제안 공고마감일</span>') > 0, 'PROPOSAL_SUBMIT');
  assert.ok(w('PROPOSAL').indexOf('제출 마감') < 0 && w('PROPOSAL_SUBMIT').indexOf('제출 마감') < 0);
  assert.strictEqual(T.workSubmit, undefined, 'workSubmit 폐지');
});

test('목록 규칙(6-4): 서버 순서 그대로 앞 5줄, 나머지는 n건 더', function () {
  const d = { view_cd: 'MEMBER', total: 7, items: many(7) };
  const L = portal.todayList(d, '');
  assert.deepStrictEqual(L.rows.map(function (x) { return x.institution_name; }), ['기관0', '기관1', '기관2', '기관3', '기관4']);   // 다시 정렬하지 않는다
  assert.strictEqual(L.more, 2);
  const h = portal.todayListHtml(d, '', { year: 2026 });
  assert.strictEqual((h.match(/<li /g) || []).length, 5);
  assert.ok(h.indexOf('--i:2') > 0 && h.indexOf('--i:6') > 0 && h.indexOf('--i:7') < 0);   // 줄 2~6
  // 5건 넘는 줄은 '나머지 n건 펼치기'(그 자리 펼침, 사용자 12-14). 새 규칙은 today-pin-1214.test.js
  assert.ok(portal.todayFootHtml(L, '<button>x</button>').indexOf('나머지 <b>2</b>건 펼치기') > 0);
  assert.strictEqual(portal.todayFootHtml({ extra: 0, more: 0, rows: [] }, '<button>x</button>'), '');
  // 서버 순서가 거꾸로여도 그대로(날짜 없는 줄이 앞이어도 화면이 다시 정렬하지 않는다)
  const rev = { view_cd: 'MEMBER', total: 3, items: [it({ institution_name: '가', days: null, date: null }), it({ institution_name: '나', days: -1 }), it({ institution_name: '다', days: 9 })] };
  assert.deepStrictEqual(portal.todayList(rev, '').rows.map(function (x) { return x.institution_name; }), ['가', '나', '다']);
  assert.deepStrictEqual(portal.todayList({ view_cd: 'MEMBER', total: 0, items: [] }, '').rows, []);
});

test('디자이너·전산: 날짜 없는 줄은 묶음 한 줄(날짜 줄이 5줄을 못 채울 때만), 더 수 = (total - undated_n) - 보인 줄', function () {
  const a = { view_cd: 'DESIGNER', total: 5, undated_n: 2, items: many(3).concat(many(2, { date: null, days: null })) };
  const L = portal.todayList(a, '');
  assert.strictEqual(L.rows.length, 3); assert.strictEqual(L.group, 2); assert.strictEqual(L.more, 0);
  const h = portal.todayListHtml(a, '', {});
  assert.strictEqual((h.match(/<li /g) || []).length, 4);
  assert.ok(h.indexOf('<span class="org">마감일 없는 작업</span>') > 0 && h.indexOf('<span class="say">진행 중 2건</span>') > 0 && h.indexOf('is-none') > 0);
  assert.ok(h.lastIndexOf('data-pt-go="tasks"') > h.indexOf('기관2'), '묶음 줄은 맨 끝');
  // 날짜 줄이 5줄이면 묶음 줄 없이 '더'
  const b = { view_cd: 'IT', total: 8, undated_n: 1, items: many(7).concat(many(1, { date: null, days: null })) };
  const Lb = portal.todayList(b, '');
  assert.strictEqual(Lb.rows.length, 5); assert.strictEqual(Lb.group, 0); assert.strictEqual(Lb.more, 3);
  assert.ok(portal.todayListHtml(b, '', {}).indexOf('마감일 없는 작업') < 0);
  // 날짜 있는 줄이 4줄 + 없는 줄 1건: 묶음 줄 하나, 더 0
  const c = { view_cd: 'DESIGNER', total: 5, undated_n: 1, items: many(4).concat(many(1, { date: null, days: null })) };
  assert.strictEqual(portal.todayList(c, '').group, 1); assert.strictEqual(portal.todayList(c, '').more, 0);
  // 날짜 없는 줄만 있으면 묶음 한 줄만
  const e = { view_cd: 'DESIGNER', total: 2, undated_n: 2, items: many(2, { date: null, days: null }) };
  assert.strictEqual((portal.todayListHtml(e, '', {}).match(/<li /g) || []).length, 1);
});

test('팀원 칩(팀장만): 전체 + 팀원 순서대로, 6명 넘으면 외 n·펼치면 접기, 거르기는 member_keys, 숫자는 그 사람 count', function () {
  const members = []; for (let i = 0; i < 8; i += 1) members.push({ key: 'k' + i, name: '팀원' + i, count: 2, overdue_n: i === 1 ? 1 : 0 });
  const items = many(16, function (i) { return { member_keys: ['k' + (i % 8)], assignee_names: ['팀원' + (i % 8)] }; });
  const d = { view_cd: 'LEAD', team_resolved: true, total: 16, members: members, items: items };
  const h = portal.todayChipsHtml(d, '', false);
  assert.ok(h.indexOf('<button type="button" class="pt-mchip" data-pt-mchip="" aria-pressed="true">전체 <b>16</b></button>') === 0);
  assert.strictEqual((h.match(/data-pt-mchip=/g) || []).length, 1 + 6);
  assert.ok(h.indexOf('data-pt-more="1" aria-expanded="false" aria-controls="pt-mchips">외 2</button>') > 0);
  assert.ok(h.indexOf('팀원0') < h.indexOf('팀원1') && h.indexOf('팀원5') > 0 && h.indexOf('팀원6') < 0);
  assert.ok(h.indexOf('<span class="sr-only"> (지난 일 1건)</span><b>2</b><span class="sr-only">건</span>') > 0, '지난 일이 있는 칩만 시계');
  assert.strictEqual((h.match(/<circle/g) || []).length, 1);
  const open = portal.todayChipsHtml(d, 'k1', true);
  assert.strictEqual((open.match(/data-pt-mchip=/g) || []).length, 1 + 8);
  assert.ok(open.indexOf('aria-expanded="true"') > 0 && open.indexOf('>접기</button>') > 0);
  assert.ok(open.indexOf('data-pt-mchip="k1" aria-pressed="true"') > 0 && open.indexOf('data-pt-mchip="" aria-pressed="false"') > 0);
  // 거르기: k1 의 줄만, 더 = 그 사람 count - 보인 줄
  const L = portal.todayList(d, 'k1');
  assert.deepStrictEqual(L.rows.map(function (x) { return x.member_keys[0]; }), ['k1', 'k1']);
  assert.strictEqual(L.more, 0);
  const d2 = Object.assign({}, d, { members: members.map(function (m) { return m.key === 'k1' ? Object.assign({}, m, { count: 9 }) : m; }) });
  assert.strictEqual(portal.todayList(d2, 'k1').more, 7);
  // 칩이 없는 경우
  assert.strictEqual(portal.todayChipsHtml(Object.assign({}, d, { team_resolved: false }), '', false), '');
  assert.strictEqual(portal.todayChipsHtml(Object.assign({}, d, { members: [members[0]] }), '', false), '');
  assert.strictEqual(portal.todayChipsHtml(Object.assign({}, d, { view_cd: 'MEMBER' }), '', false), '');
});

test('인사 줄(6-3): 역할별 첫 조각·지난 일·결재, 0인 조각은 뺀다, 이름이 비면 이름 없이', function () {
  const mem = { view_cd: 'MEMBER', total: 3, overdue_n: 1 };
  assert.strictEqual(portal.todayHelloHtml(mem, '김영업', null),
    '<span><span class="who">김영업</span>님, 오늘 할 일 <b>3</b>건</span><span class="sep" aria-hidden="true">·</span><span>지난 일 <b>1</b>건</span>');
  assert.ok(portal.todayHelloHtml({ view_cd: 'MEMBER', total: 0, overdue_n: 0 }, '김영업', null).indexOf('님, 오늘 할 일 없음</span>') > 0);
  assert.ok(portal.todayHelloHtml({ view_cd: 'MEMBER', total: 0, overdue_n: 0 }, '김영업', null).indexOf('sep') < 0);
  assert.ok(portal.todayHelloHtml(mem, '', null).indexOf('님,') < 0 && portal.todayHelloHtml(mem, '', null).indexOf('<span>오늘 할 일 <b>3</b>건</span>') === 0);
  assert.ok(portal.todayHelloHtml(mem, '김영업', 4).indexOf('결재') < 0, '결재는 팀장만');
  const lead = { view_cd: 'LEAD', team_resolved: true, total: 12, overdue_n: 1 };
  const lh = portal.todayHelloHtml(lead, '이팀장', 2);
  assert.ok(lh.indexOf('오늘 팀 할 일 <b>12</b>건') > 0 && lh.indexOf('지난 일 <b>1</b>건') > 0 && lh.indexOf('결재 <b>2</b>건') > lh.indexOf('지난 일'));
  assert.ok(portal.todayHelloHtml(lead, '이팀장', 0).indexOf('결재') < 0 && portal.todayHelloHtml(lead, '이팀장', null).indexOf('결재') < 0, '0 또는 모름이면 결재 조각 없음');
  assert.ok(portal.todayHelloHtml(Object.assign({}, lead, { total: 0, overdue_n: 0 }), '이팀장', null).indexOf('오늘 팀 할 일 없음') > 0);
  assert.ok(portal.todayHelloHtml(Object.assign({}, lead, { team_resolved: false }), '이팀장', null).indexOf('오늘 할 일 <b>12</b>건') > 0, "팀을 못 정하면 '팀' 을 뺀다");
  assert.ok(portal.todayHelloHtml(Object.assign({}, lead, { team_resolved: false }), '이팀장', null).indexOf('팀 할 일') < 0);
  const wk = portal.todayHelloHtml({ view_cd: 'DESIGNER', total: 4, overdue_n: 2 }, '디자', null);
  assert.ok(wk.indexOf('진행 중 작업 <b>4</b>건') > 0 && wk.indexOf('지난 마감 <b>2</b>건') > 0 && wk.indexOf('지난 일') < 0);
  assert.ok(portal.todayHelloHtml({ view_cd: 'IT', total: 0, overdue_n: 0 }, '전산', null).indexOf('진행 중 작업 없음') > 0);
  assert.ok(portal.todayHelloHtml(mem, '<i>x</i>', null).indexOf('<i>') < 0);
});

test('자동 결재자 띠: 팀장만, 1명 이상일 때, 이름 없이 수만 — 본문이 아니라 상단 띠(#pt-notes)', function () {
  const s = portal.todayStripHtml({ view_cd: 'LEAD', auto_approver_excluded_n: 2 });
  assert.strictEqual(s, '<p class="pt-strip" role="status">결재자가 지정되지 않은 팀원 2명의 건은 보이지 않습니다. 시스템 관리자에게 결재자 지정을 요청하세요.</p>');
  assert.strictEqual(portal.todayStripHtml({ view_cd: 'LEAD', auto_approver_excluded_n: 0 }), '');
  assert.strictEqual(portal.todayStripHtml({ view_cd: 'LEAD', auto_approver_excluded_n: null }), '');
  assert.strictEqual(portal.todayStripHtml({ view_cd: 'MEMBER', auto_approver_excluded_n: 3 }), '');
  assert.ok(P.indexOf("const notes = $('pt-notes')") > 0 || /notes = \$\('pt-notes'\)/.test(P));
  assert.ok(portal.skeletonHtml('영업팀장').indexOf('id="pt-err"></div><div id="pt-notes"></div>') > 0, '띠 자리는 패널 위(전체 화면 폭)');
});

test('대기 패널 경계(6-5): today 가 ok 이고 MEMBER·LEAD 일 때만 예상 공고일 확인 묶음을 숨긴다', function () {
  const ok = function (v) { return { status: 'ok', data: { view_cd: v } }; };
  assert.strictEqual(portal.hidesDue(ok('MEMBER')), true);
  assert.strictEqual(portal.hidesDue(ok('LEAD')), true);
  assert.strictEqual(portal.hidesDue(ok('DESIGNER')), false);
  assert.strictEqual(portal.hidesDue(ok('IT')), false);
  assert.strictEqual(portal.hidesDue(ok('NONE')), false);
  ['loading', 'error', 'denied', 'offline'].forEach(function (s) { assert.strictEqual(portal.hidesDue({ status: s, data: { view_cd: 'MEMBER' } }), false, s); });
  assert.strictEqual(portal.hidesDue(null), false);
  // 묶음을 통째로 숨기지 않고 오늘 할 일에 없는 줄만 남긴다(아래 dueLeft 시험)
  assert.ok(!/due: P\.hidesDue\(S\.today\) \? null/.test(P));
  // 숨기면(due=null) 묶음도 합계도 없다, 남기면 있다
  const o0 = { status: 'ok', items: [] }, ap0 = { mode: 'decide', n: 0, status: 'ok', items: [] };
  const due = { status: 'ok', truncated: false, items: [{ key: '', name: '가구', days: 3, basis: 'cycle', date: '2026-12-20' }] };
  assert.ok(portal.waitHtml({ appr: ap0, due: null, judge: o0, assign: o0 }).indexOf('예상 공고일 확인') < 0);
  assert.ok(portal.waitHtml({ appr: ap0, due: due, judge: o0, assign: o0 }).indexOf('예상 공고일 확인') > 0);
  assert.strictEqual(portal.waitTotal({ appr: ap0, due: null, judge: o0, assign: o0 }), 0);
  assert.strictEqual(portal.waitTotal({ appr: ap0, due: due, judge: o0, assign: o0 }), 1);
  // /me/notice-due 호출은 그대로 둔다
  assert.strictEqual(portal.URLS.due, '/me/notice-due');
  assert.ok(portal.sourcesFor('영업팀').indexOf('due') >= 0);
});

test('대기 패널: 예상 공고일 확인에서 오늘 할 일에 있는 건만 빼고, 없는 건(개시 전 확정·공고 대기)은 남긴다', function () {
  const okToday = function (v, ids) { return { status: 'ok', data: { view_cd: v, items: ids.map(function (id) { return { bid_case_id: id }; }) } }; };
  const raw = [{ bid_case_id: 'B1', institution_id: 'I1' }, { bid_case_id: 'B2', institution_id: 'I2' }, { institution_id: 'I3' }];
  const ids = function (a) { return a.map(function (x) { return x.institution_id; }); };
  assert.deepStrictEqual(ids(portal.dueLeft(raw, okToday('MEMBER', ['B1']))), ['I2', 'I3']);
  assert.deepStrictEqual(ids(portal.dueLeft(raw, okToday('LEAD', ['B1', 'B2']))), ['I3'], 'bid_case_id 없는 줄은 비교할 수 없어 남긴다');
  assert.deepStrictEqual(ids(portal.dueLeft(raw, okToday('LEAD', []))), ['I1', 'I2', 'I3']);
  assert.deepStrictEqual(ids(portal.dueLeft(raw, okToday('DESIGNER', ['B1']))), ['I1', 'I2', 'I3'], '디자이너·전산은 가져가지 않는다');
  assert.deepStrictEqual(ids(portal.dueLeft(raw, { status: 'error' })), ['I1', 'I2', 'I3'], 'today 실패면 그대로');
  assert.deepStrictEqual(ids(portal.dueLeft(raw, null)), ['I1', 'I2', 'I3']);
  assert.deepStrictEqual(portal.dueLeft(null, okToday('MEMBER', ['B1'])), []);
  // 숫자·문자열 id 도 같은 건으로 본다
  assert.deepStrictEqual(ids(portal.dueLeft([{ bid_case_id: 7, institution_id: 'I7' }], okToday('MEMBER', ['7']))), []);
  // 남은 줄 기준 합계: 남은 줄이 있으면 묶음·합계, 0줄이면 null(묶음 없음)
  const o0 = { status: 'ok', items: [] }, ap0 = { mode: 'decide', n: 0, status: 'ok', items: [] };
  const left = portal.dueRows(portal.dueLeft(raw.slice(0, 2).map(function (x) { return Object.assign({ institution_name: '가', days_over: 1, date_basis: 'cycle', expected_date: '2026-12-20' }, x); }), okToday('MEMBER', ['B1'])), []);
  assert.strictEqual(left.length, 1);
  assert.strictEqual(portal.waitTotal({ appr: ap0, due: { status: 'ok', truncated: false, items: left }, judge: o0, assign: o0 }), 1);
  assert.ok(/if \(P\.hidesDue\(S\.today\) && !due\.items\.length\) due = null/.test(P), '0줄이면 묶음을 숨긴다');
  assert.ok(/!\(S\.v && S\.v\.due === null && P\.hidesDue\(S\.today\)\)/.test(P), '숨긴 상태의 notice-due 실패는 오류 띠에 올리지 않는다');
});

test('팀원 칩을 골랐는데 받은 목록에 그 팀원 줄이 0이면 \'n건 더\'를 남기지 않는다', function () {
  const d = { view_cd: 'LEAD', team_resolved: true, total: 9, members: [{ key: 'a', name: '김', count: 4 }, { key: 'b', name: '박', count: 3 }], items: many(5, { member_keys: ['a'] }) };
  const none = portal.todayList(d, 'b');
  assert.strictEqual(none.rows.length, 0);
  assert.strictEqual(none.more, 0);
  assert.strictEqual(portal.todayFootHtml(none, ''), '');
  // 줄이 있으면 기존대로 개수 - 보이는 줄
  const some = portal.todayList(d, 'a');
  assert.strictEqual(some.rows.length, 5);
  assert.strictEqual(some.more, 0);
  const d2 = Object.assign({}, d, { members: [{ key: 'a', name: '김', count: 8 }, { key: 'b', name: '박', count: 3 }] });
  assert.strictEqual(portal.todayList(d2, 'a').more, 3);
  assert.strictEqual(portal.todayList(d2, '').more, 4);
});

test('서버 호출·진입 한 번 움직임·서명 비교(소스 규칙)', function () {
  assert.strictEqual(portal.TODAY_URL, '/me/today-tasks');
  assert.strictEqual(portal.TODAY_SCREEN, 'home_portal');
  assert.ok(/'X-Screen-Id': P\.TODAY_SCREEN, 'X-Button-Id': button/.test(P));
  assert.ok(/loadToday\('home_enter'\)/.test(P) && /loadToday\('after_action'\)/.test(P));
  assert.ok(/P\.refresh = function \(\) \{ if \(host\) \{ loadToday\('after_action'\)/.test(P));
  assert.ok(/if \(n === 'today'\) \{ loadToday\('after_action'\)/.test(P), '다시 불러오기');
  // is-enter 는 home_enter 응답의 첫 그리기에만, 1초 뒤 뗀다
  assert.ok(/if \(button === 'home_enter' && !S\.enterDone && x\.status === 'ok'\) S\.enterNext = true;/.test(P));
  assert.ok(/if \(S\.enterNext\) \{[\s\S]*?S\.enterNext = false; S\.enterDone = true;[\s\S]*?classList\.add\('is-enter'\)[\s\S]*?classList\.remove\('is-enter'\)[\s\S]*?\}, 1000\);/.test(P));
  assert.strictEqual((P.match(/classList\.add\('is-enter'\)/g) || []).length, 1);
  // 서명이 같으면 다시 그리지 않는다(4절 P1) — 서명에 as_of·고른 칩·외 n 펼침이 들어간다
  assert.ok(/const sig = \['ok', d\.as_of \|\| '',[^;]*S\.chip, S\.chipMore \? 1 : 0,/.test(P));
  assert.ok(/if \(sig === S\.tSig\) return;\s*S\.tSig = sig;/.test(P));
  assert.ok(/if \(S\.enterNext\) \{/.test(P) && P.indexOf('if (sig === S.tSig) return;') < P.indexOf('if (S.enterNext) {'));
  // 대상 역할 밖이면 부르지 않는다
  assert.ok(/if \(P\.todayRole\(role\(\)\)\) \{ if \(on\) loadToday\('home_enter'\); else S\.today = \{ status: 'offline' \}; \}/.test(P));
  assert.ok(/function loadToday\(button\) \{\s*if \(!host \|\| !\$\('pt-todo-pane'\)\) return;/.test(P));
  // 정렬은 서버 순서 — 화면 쪽 today 코드에 sort 가 없다
  const fn = P.slice(P.indexOf('P.todayList = function'), P.indexOf('P.todayListHtml = function'));
  assert.ok(fn.indexOf('.sort(') < 0);
  assert.ok(P.indexOf("errSrc.today = '오늘 할 일을'") > 0 || /errSrc\.today = '오늘 할 일을'/.test(P));
  assert.strictEqual(portal.errHtml(['today']).indexOf('오늘 할 일을 불러오지 못했습니다. 서버 연결을 확인한 뒤 다시 불러오세요.') > 0, true);
  assert.ok(portal.errHtml(['today']).indexOf('data-pt-retry="today"') > 0);
});

test('줄 누름: 영업 = 제안 준비 현황에서 그 건(prep.openCase), 디자이너·전산 = 작업함, 열 수 없으면 상태 줄(flash)', function () {
  assert.ok(/const pc = t\.closest\('\[data-pt-case\]'\);[\s\S]*?openCase\(pc\.getAttribute\('data-pt-case'\)\)/.test(P));
  assert.ok(/function openCase\(bid\) \{[\s\S]*?!pr\.openCase \|\| !canOpen\(root\.nav && root\.nav\.PREP_ID\)\) \{ flash\(P\.T\.noPrep\); return false; \}[\s\S]*?pr\.openCase\(bid\)/.test(P));
  assert.ok(/kind === 'assign' \|\| kind === 'tasks'\) openMenu\('tasks', T\.noTasks\)/.test(P) && /kind === 'prep'\) openMenu\(N && N\.PREP_ID, T\.noPrep\)/.test(P));
  assert.ok(/\['data-pt-case', 'data-pt-mchip', 'data-pt-more', 'data-pt-k',/.test(P), '다시 그려도 포커스 유지');
  assert.ok(/pickChip\(mch\.getAttribute\('data-pt-mchip'\)\)/.test(P) && /S\.chipMore = !S\.chipMore; paintToday\(\)/.test(P));
  assert.ok(portal.T.noPrep.indexOf('제안 준비 현황을 열 수 없습니다') === 0);
});

test('상태별 인사 줄 문구: 불러오는 중 · 불러오지 못함 · 열람 권한 없음 · 서버 꺼짐', function () {
  assert.strictEqual(T.busy, '불러오는 중'); assert.strictEqual(T.failed, '불러오지 못함');
  assert.strictEqual(T.denied, '오늘 할 일 열람 권한 없음'); assert.strictEqual(portal.T.sub.offline, '로그인과 서버 연결이 필요합니다');
  assert.ok(/st === 'loading' \|\| st === 'idle' \? T\.busy : \(st === 'denied' \? T\.denied : \(st === 'offline' \? P\.T\.sub\.offline : T\.failed\)\)/.test(P));
  assert.ok(/aria-busy/.test(P) && P.indexOf("pane.setAttribute('aria-busy', st === 'loading' ? 'true' : 'false')") > 0);
  // 팀을 정하지 못했을 때 머리 오른쪽 '본인 건만'
  assert.ok(P.indexOf("d.team_resolved === false") > 0 && T.selfOnly === '본인 건만');
});

test('CSS(6-2): .cal 규칙 삭제·.pt-* 추가, D-n 네 상태, 빨강 12% 틴트, 움직임 280ms·60ms 간격 = 640ms, 움직임 줄이기 존중', function () {
  assert.ok(!/\.pt-pane\.cal\b/.test(HTML) && !/pt-cal-h/.test(HTML));
  assert.ok(/\.pt-side \.pt-pane\.todo \{ flex:0 1 auto; \}/.test(HTML) && /\.pt-side \.pt-pane\.wait \{ flex:1 1 0; min-height:160px; \}/.test(HTML));
  ['.pt-hello', '.pt-mchips', '.pt-mchip', '.pt-todo', '.pt-trow', '.pt-dday'].forEach(function (s) { assert.ok(HTML.indexOf('  ' + s + ' {') >= 0, s); });
  assert.ok(/\.pt-trow \{[^}]*min-height:56px;[^}]*grid-template-columns:64px minmax\(0,1fr\)/.test(HTML));
  assert.ok(/\.pt-dday \{[^}]*width:64px; height:24px;/.test(HTML));
  assert.ok(/\.pt-dday\.is-hot \{[^}]*color:var\(--red\);[^}]*color-mix\(in srgb, var\(--red\) 12%, var\(--panel\)\)/.test(HTML));
  assert.ok(/\.pt-dday\.is-over \{[^}]*color:var\(--panel\); background:var\(--fg\);/.test(HTML));
  assert.ok(/\.pt-dday\.is-none \{[^}]*border-style:dashed;/.test(HTML));
  assert.ok(/\.pt-mchip \{[^}]*min-height:26px;/.test(HTML) && /\.pt-mchip:focus-visible \{ outline:2px solid var\(--accent-color\);/.test(HTML));
  assert.ok(/\.pt-trow:focus-visible \{ outline:2px solid var\(--accent-color\); outline-offset:-2px; \}/.test(HTML));
  assert.ok(/\.pt-mchips\[hidden\] \{ display:none; \}/.test(HTML));
  // 움직임
  const m = /animation:ptRowIn (\d+)ms [^;]*; animation-delay:calc\(var\(--i, 0\) \* (\d+)ms\)/.exec(HTML);
  assert.ok(m, '애니메이션 규칙');
  assert.ok(6 * Number(m[2]) + Number(m[1]) <= 1000, '마지막 줄(--i:6)까지 1초 안: ' + (6 * Number(m[2]) + Number(m[1])) + 'ms');
  assert.ok(/@media \(prefers-reduced-motion: reduce\) \{ \.pt-pane\.todo\.is-enter \.pt-hello, \.pt-pane\.todo\.is-enter \.pt-mchips, \.pt-pane\.todo\.is-enter \.pt-todo > li \{ animation:none; \} \}/.test(HTML));
  assert.ok(/\.pt-pane\.todo\.is-enter \.pt-hello/.test(HTML), '움직임은 is-enter 안에서만(평소엔 없음)');
  // 880px 이하 두 패널 모두 높이 자동
  assert.ok(/\.pt-side \.pt-pane, \.pt-side \.pt-pane\.todo, \.pt-side \.pt-pane\.wait \{ flex:none; \}/.test(HTML));
  // 그림자·새 색 없음
  const block = HTML.slice(HTML.indexOf('/* 오늘 할 일 (NEXT 186'), HTML.indexOf('.pt-ph { flex:none;'));
  assert.ok(block.length > 500 && block.indexOf('box-shadow') < 0 && !/#[0-9a-f]{3,6}\b/i.test(block));
});

test('시작화면 옛 날짜별 일정 패널은 그리지 않는다(순수 함수는 남음)', function () {
  assert.ok(P.indexOf("keep('pt-sched'") < 0 && P.indexOf("$('pt-ctf')") < 0 && P.indexOf("$('pt-cn')") < 0);
  const sk = portal.skeletonHtml('영업팀');
  assert.ok(sk.indexOf('날짜별 일정') < 0 && sk.indexOf('pt-sched') < 0 && sk.indexOf('pt-ctf') < 0);
  assert.strictEqual(typeof portal.scheduleRows, 'function');
});
