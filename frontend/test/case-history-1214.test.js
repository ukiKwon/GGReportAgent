'use strict';
// NEXT 184 이력 화면(제안 준비이력·제안서 작업이력, js/casehistory.js): 마크업·문구·거르기·내려받기 주소·읽기 전용 연결·메뉴 입구(소스 규칙 + 순수 함수).
// 서버(fetch)·DOM 부분(mount 이하)은 node 에서 돌리지 않는다. 시안 A: docs/design/2026-12-14_이력화면_시안/시안A.html, 규칙: docs/화면규칙/제안 준비이력.md.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const read = function (p) { return fs.readFileSync(path.join(ROOT, p), 'utf8').replace(/\r\n/g, '\n'); };
const ch = require('../js/casehistory.js');
const nav = require('../js/nav.js');
const router = require('../js/router.js');
const pa = require('../js/proposalaccess.js');
const prep = require('../js/prep.js');
const CH_SRC = read('js/casehistory.js'), APP_SRC = read('js/app.js'), HTML = read('index.html'), PREP_SRC = read('js/prep.js');
const ALL_ON = { map: true, regions: true, workflow: true, tasks: true, chat: true, knowledge: true, approvals: true, admin: true };

function row(over) {
  return Object.assign({ bid_case_id: 'goal-1', institution_id: 'i1', institution_name: '경기도 수원시', kind_cd: 'GOAL', bid_subject_cd: 'MAIN', bid_subject_name: '주거래·금고',
    bid_title: '2026년 수원시 금고 지정 계획 공고', state_cd: 'ACTIVE', year: 2026, result_cd: 'CONTRACTED', result_name: '협약 완료', ended_on: '2026-11-28',
    stop_kind: null, end_reason_cd: null, end_reason_name: null, reason: null, team_cd: 'T1', team_name: '영업1팀', team_enabled: true, assignee_names: ['김서연'], can_view_detail: true, can_view_work_stage: true }, over || {});
}
function workRow(over) {
  return row(Object.assign({ work_teams: [{ team: '영업', status: '2차완료' }, { team: '전산', status: '작성중' }, { team: '디자이너', status: '최종완료' }],
    final_files: [{ name: '수원시_최종.pdf', status: '최종완료' }], final_on: '2026-10-02' }, over || {}));
}
function items(role, ctx, cat) {
  const built = nav.build(ALL_ON, Object.assign({ role: role }, ctx || {}));
  return built.filter(function (c) { return c.id === cat; }).flatMap(function (c) { return c.items; });
}

// ── 입구(메뉴·주소) ───────────────────────────────────────────────────
test('입구: id 상수는 nav 와 같고 두 입구가 한 화면의 서로 다른 탭을 연다', function () {
  assert.strictEqual(ch.PREP_ID, nav.HISTORY_PREP_ID);
  assert.strictEqual(ch.WORK_ID, nav.PROPOSAL_CHECK_ID);
  assert.strictEqual(nav.HISTORY_PREP_ID, 'soon:제안 준비이력');
  assert.strictEqual(nav.PROPOSAL_CHECK_ID, 'soon:최종 확인·제출');   // 서버 카탈로그 manage.review 가 이 id 를 쓴다 — 바꾸지 않는다
  assert.strictEqual(ch.entryTab(ch.PREP_ID), 'prep');
  assert.strictEqual(ch.entryTab(ch.WORK_ID), 'work');
  assert.strictEqual(ch.entryTab('soon:사전준비'), null);
  assert.strictEqual(ch.entryTab(undefined), null);
});

test('메뉴: 제안 준비이력은 연관 업무 맨 뒤, 제안서 작업이력은 검토·제출(주소 final-submit 유지)', function () {
  const rel = items('영업팀', null, 'plan').filter(function (i) { return i.sub === '연관 업무'; }).map(function (i) { return i.label; });
  assert.deepStrictEqual(rel, ['이사회 자료 작성', '기관 사업계획', '제안 준비이력']);
  const hist = items('영업팀', null, 'plan').filter(function (i) { return i.id === nav.HISTORY_PREP_ID; })[0];
  assert.strictEqual(nav.badgeOf(hist), '');
  const work = items('영업팀', null, 'manage').filter(function (i) { return i.id === nav.PROPOSAL_CHECK_ID; })[0];
  assert.strictEqual(work.label, '제안서 작업이력');
  assert.strictEqual(work.sub, '검토·제출');
  assert.strictEqual(router.idOf('final-submit'), nav.PROPOSAL_CHECK_ID);
  assert.strictEqual(router.labelOf('final-submit'), '제안서 작업이력');
  assert.strictEqual(router.idOf('proposal-history'), nav.HISTORY_PREP_ID);
  assert.strictEqual(router.labelOf('proposal-history'), '제안 준비이력');
});

test('메뉴 노출: 영업 3역할·대표·본부장은 두 입구, 전산·디자이너는 작업이력만, 재무는 둘 다 숨김', function () {
  const has = function (role, id) {
    return nav.build(ALL_ON, { role: role }).some(function (c) { return c.items.some(function (i) { return i.id === id; }); });
  };
  ['영업팀', '영업팀장', '영업부장', '임원'].forEach(function (r) { assert.ok(has(r, nav.HISTORY_PREP_ID), r + ' 제안 준비이력'); });
  ['영업팀', '영업팀장', '영업부장', '임원'].forEach(function (r) { assert.ok(has(r, nav.PROPOSAL_CHECK_ID), r + ' 제안서 작업이력'); });   // 임원 = 12-14 qa P3-5
  ['전산팀', '전산팀장', '디자이너'].forEach(function (r) {
    assert.ok(!has(r, nav.HISTORY_PREP_ID), r + ' 은 제안 준비 탭 입구가 없다');
    assert.ok(has(r, nav.PROPOSAL_CHECK_ID), r + ' 제안서 작업이력');
  });
  ['예산팀', '예산팀장'].forEach(function (r) {
    assert.ok(!has(r, nav.HISTORY_PREP_ID) && !has(r, nav.PROPOSAL_CHECK_ID), r + ' 재무에게 두 입구 숨김');
  });
  assert.ok(!has('', nav.HISTORY_PREP_ID) && !has('', nav.PROPOSAL_CHECK_ID));
});

// ── 표(마크업·문구) ───────────────────────────────────────────────────
test('[제안 준비] 표: 시안 A 의 8열, 결과 색 4종(협약 무산 주황), 관심 이름표, 사용 중지 팀, 사유 앞 종료 종류', function () {
  const h = ch.tableHtml('prep', [
    row(),
    row({ bid_case_id: 'goal-2', result_cd: 'DROPPED', result_name: '탈락' }),
    row({ bid_case_id: 'goal-3', result_cd: 'STOPPED', result_name: '중단', end_reason_name: '제안 철회', reason: '참가 자격 미달' }),
    row({ bid_case_id: 'goal-4', result_cd: 'UNSIGNED', result_name: '협약 무산', kind_cd: 'WATCH', team_name: '영업3팀', team_enabled: false })
  ], false);
  ['기관', '입찰 대상', '공고명', '연도', '결과', '끝난 날', '사유', '팀 / 담당'].forEach(function (t) { assert.ok(h.indexOf('>' + t) > 0, t); });
  ['is-done', 'is-fail', 'is-stop', 'is-void'].forEach(function (c) { assert.ok(h.indexOf('ch-chip ' + c) > 0, c); });
  assert.ok(h.indexOf('<span class="ch-tag">관심</span>') > 0);
  assert.ok(h.indexOf('<span class="ch-off"> (사용 중지)</span>') > 0);
  assert.ok(h.indexOf('<span class="ch-rk">제안 철회</span> 참가 자격 미달') > 0);
  assert.ok(h.indexOf('<span class="ch-sub">김서연</span>') > 0);
  assert.ok(/\.ch-chip\.is-void \{[^}]*var\(--orange\)/.test(HTML), '협약 무산은 주황 토큰');
  assert.ok(h.indexOf('data-bid="goal-1"') > 0 && h.indexOf('class="ch-tr"') > 0 && h.indexOf('class="ch-row"') < 0);
});

test('사유 칸: 협약 완료·종료 전 탈락은 비운다(-), 전산·디자이너 보기는 담당자 이름 없이 팀 이름만', function () {
  const h = ch.tableHtml('prep', [row()], false);
  assert.ok(/<td class="l"><span class="ch-dash">-<\/span><\/td><td>영업1팀/.test(h) || h.indexOf('<span class="ch-dash">-</span>') > 0);
  const ext = ch.tableHtml('work', [workRow({ assignee_names: [], reason: null })], true);
  assert.ok(ext.indexOf('김서연') < 0 && ext.indexOf('영업1팀') > 0);
});

test('빈 표: 보는 사람에 맞는 한 줄(role 없음, 12-14), 전산·디자이너는 배정받았던 건 기준', function () {
  const e1 = ch.tableHtml('prep', [], false);
  assert.ok(e1.indexOf('<tr class="tb-empty ch-empty"><td colspan="8"><span class="tb-empty-in"><span class="tb-empty-t">조건에 맞는 건이 없습니다.</span></span></td></tr>') > 0);
  assert.ok(e1.indexOf('role="status"') < 0);
  assert.ok(ch.tableHtml('work', [], true).indexOf('배정받았던 건 가운데 조건에 맞는 건이 없습니다.') > 0);
});

test('[제안서 작업] 표: 확정본·팀별 결과물(영업·전산·디자인)·확정 날짜, 파일 읽기 실패(null)와 확정본 없음([])을 구분', function () {
  const h = ch.tableHtml('work', [workRow()], false);
  ['기관 / 공고명', '디자이너 최종 확정본', '팀별 결과물'].forEach(function (t) { assert.ok(h.indexOf(t) > 0, t); });
  assert.ok(h.indexOf('수원시_최종.pdf') > 0 && h.indexOf('확정 <span class="ch-d">2026-10-02</span>') > 0);
  assert.ok(h.indexOf('영업<b>승인완료</b>') > 0 && h.indexOf('디자인<b>확정</b>') > 0);
  assert.ok(h.indexOf('<span class="is-no">전산<b>작업 중</b>') > 0, '끝까지 못 간 팀은 흐리게');
  assert.ok(ch.tableHtml('work', [workRow({ final_files: null })], false).indexOf('불러오지 못함') > 0);
  assert.ok(ch.tableHtml('work', [workRow({ final_files: [] })], false).indexOf('확정본 없음') > 0);
  assert.ok(ch.tableHtml('work', [workRow({ work_teams: [] })], false).indexOf('<b>없음</b>') > 0, '작업이 없던 팀은 없음');
});

test('이스케이프: 기관명·공고명·사유·파일명·담당 이름이 마크업이 되지 않는다', function () {
  const bad = '"><img src=x onerror=alert(1)>';
  const r = workRow({ institution_name: bad, bid_title: bad, reason: bad, end_reason_name: bad, assignee_names: [bad], team_name: bad,
    final_files: [{ name: bad }] });
  const h = ch.tableHtml('prep', [r], false) + ch.tableHtml('work', [r], false);
  assert.ok(!/<img/i.test(h), h);
  const d = ch.workDetailHtml({ institution_name: bad, bid_title: bad, bid_subject_name: bad, result_cd: 'CONTRACTED', result_name: bad, ended_on: bad,
    teams: [{ team: bad, status: bad, assignee_name: bad, approver_name: bad, files: [{ name: bad, download_url: '/x' }] }], final_files: [{ name: bad }] }, 'goal-1');
  assert.ok(!/<img/i.test(d), d);
});

// ── 조회 조건·거르기 ──────────────────────────────────────────────────
test('filterRows: 연도·기관명·입찰 대상·구분·결과·팀을 응답 안에서 AND 로 거른다(구분은 제안 준비 탭만)', function () {
  const rows = [
    row({ bid_case_id: 'a', year: 2026 }),
    row({ bid_case_id: 'b', year: 2025, institution_name: '서울특별시 노원구', bid_subject_name: '자금관리', result_cd: 'DROPPED', team_cd: 'T2' }),
    row({ bid_case_id: 'c', year: 2025, kind_cd: 'WATCH', result_cd: 'STOPPED', team_cd: 'T2' })
  ];
  const f = function (o) { return ch.filterRows(rows, Object.assign(ch.freshFilters(), o), 'prep').map(function (r) { return r.bid_case_id; }); };
  assert.deepStrictEqual(f({}), ['a', 'b', 'c']);
  assert.deepStrictEqual(f({ year: '2025' }), ['b', 'c']);
  assert.deepStrictEqual(f({ q: ' 노원 ' }), ['b']);
  assert.deepStrictEqual(f({ bid: '자금관리' }), ['b']);
  assert.deepStrictEqual(f({ kind: 'WATCH' }), ['c']);
  assert.deepStrictEqual(f({ res: 'DROPPED' }), ['b']);
  assert.deepStrictEqual(f({ team: 'T2', year: '2025' }), ['b', 'c']);
  assert.deepStrictEqual(ch.filterRows(rows, Object.assign(ch.freshFilters(), { kind: 'WATCH' }), 'work').length, 3, '제안서 작업 탭에는 구분 거르기가 없다');
  assert.deepStrictEqual(ch.filterRows(null, null, 'prep'), []);
});

test('barHtml: 범위 선택은 선택지가 둘일 때만, 팀은 teams 가 올 때만, 구분은 제안 준비 탭만', function () {
  const base = { years: [2026, 2025], result_options: [{ result_cd: 'CONTRACTED', result_name: '협약 완료' }, { result_cd: 'UNSIGNED', result_name: '협약 무산' }], rows: [row()] };
  const lead = ch.barHtml(Object.assign({ scope: 'team', scope_options: ['team', 'dept'], teams: [] }, base), ch.freshFilters(), 'prep');
  assert.ok(lead.indexOf('data-f="scope"') > 0 && lead.indexOf('>내 팀<') > 0 && lead.indexOf('>부서 전체<') > 0);
  assert.ok(lead.indexOf('data-f="team"') < 0 && lead.indexOf('data-f="kind"') > 0);
  const head = ch.barHtml(Object.assign({ scope: 'dept', scope_options: ['dept'], teams: [{ team_cd: 'T1', team_name: '영업1팀', enabled: true }, { team_cd: 'T3', team_name: '영업3팀', enabled: false }] }, base), ch.freshFilters(), 'prep');
  assert.ok(head.indexOf('data-f="scope"') < 0 && head.indexOf('data-f="team"') > 0 && head.indexOf('영업3팀 (사용 중지)') > 0);
  assert.ok(head.indexOf('전체 연도') > 0 && head.indexOf('협약 무산') > 0 && head.indexOf('주거래·금고') > 0);
  const work = ch.barHtml(Object.assign({ scope: 'assigned', scope_options: ['assigned'], teams: [] }, base), ch.freshFilters(), 'work');
  assert.ok(work.indexOf('data-f="scope"') < 0 && work.indexOf('data-f="kind"') < 0);
  assert.ok(/<input type="search" data-f="q"/.test(head) && head.indexOf('담당') < 0, '담당자 이름 거르기는 두지 않는다');
});

// ── 상단 띠(본문 안내 문구 금지) ───────────────────────────────────────
test('상단 띠: 소속 팀 미지정·건수 넘침·불러오기 실패·권한 없음만, 평소엔 비어 있다', function () {
  assert.strictEqual(ch.bandHtml('ok', { team_resolved: true, truncated: false, rows: [] }), '');
  assert.ok(ch.bandHtml('ok', { team_resolved: false, rows: [] }).indexOf('시스템 관리자에게 소속 팀 지정을 요청하세요.') > 0);
  assert.ok(ch.bandHtml('ok', { team_resolved: true, truncated: true, rows: new Array(2000) }).indexOf('최근 2,000건만 보입니다') > 0);
  const err = ch.bandHtml('error');
  assert.ok(err.indexOf('role="alert"') > 0 && err.indexOf('data-act="retry"') > 0);
  assert.ok(ch.bandHtml('denied').indexOf('이 화면을 볼 권한이 없습니다.') > 0);
  assert.ok(ch.bandHtml('ok', { team_resolved: true, rows: [] }, '<b>x</b>').indexOf('<b>') < 0, '띠 글도 이스케이프');
});

test('문구: AI 단어·안내 문구·쓰기 단추 이름이 없다', function () {
  const strings = Object.keys(ch.MSG).map(function (k) { return ch.MSG[k]; }).concat([ch.truncatedMsg(2000)]);
  strings.forEach(function (s) { assert.ok(!/\bAI\b/.test(s), s); });
  assert.ok(!/\bAI\b/.test(CH_SRC.replace(/\/\/[^\n]*/g, '')), '소스에 AI 가 없다');
  ['제출 결재 요청', '제출 결재', 'proposal-submit', '/proposal-check', 'proposalcheck'].forEach(function (s) { assert.ok(CH_SRC.indexOf(s) < 0, s); });
  // 본문 안내(~하세요·~눌러) 문구는 두지 않는다 — 소속 팀 지정 요청 띠만 예외
  strings.filter(function (s) { return s !== ch.MSG.noTeam; }).forEach(function (s) { assert.ok(!/(하세요|누르세요|눌러)/.test(s), s); });
  assert.ok(/<button type="button" class="ch-nm"/.test(ch.tableHtml('prep', [row()], false)));
  assert.ok(!/(method: ?'(POST|PUT|DELETE|PATCH)')/i.test(CH_SRC), '이력 화면은 읽기 요청만 보낸다');
});

// ── 내려받기·상세 창 ──────────────────────────────────────────────────
test('downloadPath: 서버가 준 이 건의 보호된 주소만 통과', function () {
  const ok = '/case-history/work/goal-1/download?name=%EC%B5%9C.pdf';
  assert.strictEqual(ch.downloadPath(ok, 'goal-1', '최.pdf'), ok);
  assert.strictEqual(ch.downloadPath(ok, 'goal-2', '최.pdf'), '');
  assert.strictEqual(ch.downloadPath(ok, 'goal-1', '다른.pdf'), '');
  assert.strictEqual(ch.downloadPath('//evil/case-history/work/goal-1/download?name=a', 'goal-1', 'a'), '');
  assert.strictEqual(ch.downloadPath('/proposal-check/goal-1/download?name=a', 'goal-1', 'a'), '', '옛 주소는 받지 않는다');
  assert.strictEqual(ch.downloadPath('/case-history/work/goal-1/download?name=..', 'goal-1', '..'), '');
  assert.strictEqual(ch.downloadPath('/case-history/work/goal-1/download?name=a%2Fb', 'goal-1', 'a/b'), '');
  assert.strictEqual(ch.downloadPath('javascript:alert(1)', 'goal-1', 'a'), '');
  assert.strictEqual(ch.downloadPath(ok, '../x', '최.pdf'), '');
  assert.strictEqual(ch.downloadPath(null, 'goal-1', 'a'), '');
});

test('workDetailHtml: 서버가 download_url 을 준 파일만 [내려받기], 전산·디자이너(주소 없음)는 이름·상태만', function () {
  const url = '/case-history/work/goal-1/download?name=a.pdf';
  const d = function (u) {
    return { institution_name: '수원시', bid_title: '공고', bid_subject_name: '주거래·금고', result_cd: 'CONTRACTED', result_name: '협약 완료', ended_on: '2026-11-28',
      teams: [{ team: '영업', status: '2차완료', assignee_name: '김서연', approver_name: '박팀장', files: [{ name: '본문.hwp', status: '2차완료' }] },
        { team: '디자이너', status: '최종완료', files: [{ name: 'a.pdf', status: '최종완료', download_url: u }] }], final_files: [{ name: 'a.pdf', download_url: u }], final_on: '2026-10-02' };
  };
  const sales = ch.workDetailHtml(d(url), 'goal-1');
  assert.ok(sales.indexOf('data-act="dl"') > 0 && sales.indexOf('data-url="' + url + '"') > 0);
  assert.ok(sales.indexOf('최종 확정본') > 0 && sales.indexOf('김서연 / 박팀장') > 0);
  assert.strictEqual((sales.match(/data-act="dl"/g) || []).length, 1, '주소가 없는 영업 파일(본문.hwp)에는 단추가 없다');
  const ext = ch.workDetailHtml(d(undefined), 'goal-1');
  assert.ok(ext.indexOf('data-act="dl"') < 0 && ext.indexOf('a.pdf') > 0);
  assert.ok(ch.workDetailHtml(d('/proposal-check/goal-1/download?name=a.pdf'), 'goal-1').indexOf('data-act="dl"') < 0, '엉뚱한 주소는 단추를 만들지 않는다');
});

// ── 읽기 전용 연결(prep·proposalaccess) ───────────────────────────────
test('view_basis CASE_HISTORY: 현황 표 줄·양식·기관장 카드를 부르지 않고, 어느 구간이든 쓰기 단추를 지운다', function () {
  assert.strictEqual(prep.wantBoardRow({ view_basis: 'CASE_HISTORY' }), false);
  assert.strictEqual(prep.wantInstExtras({ view_basis: 'CASE_HISTORY' }), false);
  assert.strictEqual(pa.HISTORY, 'CASE_HISTORY');
  const removed = [];
  const mk = function (act) { return { getAttribute: function (a) { return a === 'data-act' ? act : ''; }, classList: { contains: function () { return false; } }, parentNode: { removeChild: function () { removed.push(act); } } }; };
  const btns = [mk('upload'), mk('download'), mk('mark')];
  const body = { querySelectorAll: function (sel) { return sel === 'button' ? btns : []; } };
  pa.afterPaintGrant({ querySelector: function (s) { return s === '#ts-body' ? body : null; } }, { view_basis: 'CASE_HISTORY' }, { basis: 'SALES_LEAD' });
  assert.deepStrictEqual(removed, ['upload', 'mark'], 'access 응답이 있어도 잠근다(내려받기는 남김)');
});

test('view_basis PROPOSAL_HISTORY(같은 팀 옛 담당): 곁가지 호출 없음, 1·3구간 가림, 2구간은 읽기 전용', function () {
  assert.strictEqual(pa.PROPOSAL_HISTORY, 'PROPOSAL_HISTORY');
  assert.strictEqual(prep.wantBoardRow({ view_basis: 'PROPOSAL_HISTORY' }), false);
  assert.strictEqual(prep.wantInstExtras({ view_basis: 'PROPOSAL_HISTORY' }), false);
  assert.strictEqual(prep.wantPlanDue({ view_basis: 'PROPOSAL_HISTORY' }, 'PREP_PLAN', null), false);
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_HISTORY' }, 'bid'), true);
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_HISTORY' }, 'agree'), true);
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_HISTORY' }, 'prep'), false);
  assert.strictEqual(pa.lockLevel({ basis: 'PROPOSAL_HISTORY', sections: { proposal: 'READ' } }, 'prep'), pa.level({ basis: 'PROPOSAL_HISTORY', sections: { proposal: 'READ' } }, 'prep'));
  const removed = [];
  const mk = function (act) { return { getAttribute: function (a) { return a === 'data-act' ? act : ''; }, classList: { contains: function () { return false; } }, parentNode: { removeChild: function () { removed.push(act); } } }; };
  const body = { querySelectorAll: function (sel) { return sel === 'button' ? [mk('upload')] : []; } };
  pa.afterPaintGrant({ querySelector: function (s) { return s === '#ts-body' ? body : null; } }, { view_basis: 'PROPOSAL_HISTORY' }, { basis: 'PROPOSAL_HISTORY' });
  assert.deepStrictEqual(removed, ['upload']);
});

test('view_basis PROPOSAL_TEAM(전산팀장이 팀원 진행 건 열람): PROPOSAL_HISTORY 와 같게 곁가지 없음·1·3구간 가림·2구간 읽기 전용(12-15)', function () {
  assert.strictEqual(pa.PROPOSAL_TEAM, 'PROPOSAL_TEAM');
  assert.strictEqual(prep.wantBoardRow({ view_basis: 'PROPOSAL_TEAM' }), false);
  assert.strictEqual(prep.wantInstExtras({ view_basis: 'PROPOSAL_TEAM' }), false);
  assert.strictEqual(prep.wantPlanDue({ view_basis: 'PROPOSAL_TEAM' }, 'PREP_PLAN', null), false);
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_TEAM' }, 'bid'), true);
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_TEAM' }, 'agree'), true);
  assert.strictEqual(pa.grantVeil({ view_basis: 'PROPOSAL_TEAM' }, 'prep'), false);
  assert.strictEqual(pa.lockLevel({ basis: 'PROPOSAL_TEAM', sections: { proposal: 'WRITE' } }, 'prep'), 'READ');
  const removed = [];
  const mk = function (act) { return { getAttribute: function (a) { return a === 'data-act' ? act : ''; }, classList: { contains: function () { return false; } }, parentNode: { removeChild: function () { removed.push(act); } } }; };
  const body = { querySelectorAll: function (sel) { return sel === 'button' ? [mk('upload')] : []; } };
  pa.afterPaintGrant({ querySelector: function (s) { return s === '#ts-body' ? body : null; } }, { view_basis: 'PROPOSAL_TEAM' }, { basis: 'PROPOSAL_TEAM' });
  assert.deepStrictEqual(removed, ['upload']);
});

test('이력 상세 12-14 ①③: 이사회 자료 단계를 비우지 않고 메모 칸도 지우지 않는다(historyTrim 없음)', function () {
  assert.strictEqual(prep.historyTrim, undefined);
  assert.ok(PREP_SRC.indexOf('historyTrim') < 0, '비우기·메모 지우기 호출이 남아 있지 않다');
  assert.ok(PREP_SRC.indexOf(".ts-memo'") < 0, 'prep.js 는 메모 칸을 지우지 않는다');
});

test('이력 상세 12-14 ①: loadMat 은 이력 모드에서 of-case → loadMaterial(case_history, board_view), 번호 없음은 none', function () {
  const la = PREP_SRC.indexOf('function loadMat(id) {'), lb = PREP_SRC.indexOf('function stepBoard() {');
  assert.ok(la > 0 && lb > la);
  const lm = PREP_SRC.slice(la, lb);
  assert.ok(lm.indexOf('if (S.history) {') > 0 && lm.indexOf('matIdOfCase(id, VIA)') > 0);
  assert.ok(lm.indexOf("/board-materials/of-case?bid_case_id=' + encodeURIComponent(id)") > 0);
  assert.ok(lm.indexOf("if (f.mid == null) { done('none'); return; }") > 0);
  assert.ok(lm.indexOf('mat.loadMaterial(bfetch, f.mid, VIA.screen, VIA.button)') > 0);
  assert.ok(/button === 'open' \|\| button === 'board_view'/.test(PREP_SRC), "ui(): board_view 도 이력이면 case_history 로");
  // 이력 모드 ui() 는 이 요청 하나만 board_view 로 보낸다 — 평소(비이력)는 그대로 prep_detail
  assert.ok(PREP_SRC.indexOf("const VIA = ui('prep_detail', 'board_view');") > 0);
  // GET 만 쓴다 — 이 블록에 쓰기 메서드가 없다
  assert.ok(!/method: ?'(POST|PUT|DELETE|PATCH)'/i.test(lm));
});

test('이력 상세 12-14 ① 표시: 자료 있음은 읽기 전용 표, 없음은 머리줄+빈 행 1줄(안내·단추 없음)', function () {
  const pt = require('../js/preptask.js');
  const ok = pt.boardBlockHtml({ state: 'ok', history: true, id: 7, statusName: '확정', snapNo: 3, saved: '12-01', confirmed: false, html: '<table><tr><td>표값</td></tr></table>' });
  assert.ok(ok.indexOf('ts-board') > 0 && ok.indexOf('표값') > 0 && ok.indexOf('확정') > 0);
  assert.ok(ok.indexOf('data-act') < 0 && ok.indexOf('<button') < 0, '이력 모드는 단추를 만들지 않는다');
  assert.ok(ok.indexOf('수익성 분석표') < 0 && ok.indexOf('확인하세요') < 0, '올리기·확인 안내 없음');
  const none = pt.boardBlockHtml({ state: 'none', history: true });
  assert.ok(none.indexOf('<thead>') > 0 && (none.match(/class="tb-empty"/g) || []).length === 1, '머리줄 + 빈 행 1줄');
  assert.ok(none.indexOf('아직 이 기관') < 0 && none.indexOf('<button') < 0);
  assert.ok(pt.boardBlockHtml({ state: 'err', history: true }).indexOf('<button') < 0);
  // 이력 밖에서는 평소대로(안내와 [작성 열기] 단추)
  assert.ok(pt.boardBlockHtml({ state: 'none' }).indexOf('data-act="to-board-doc"') > 0);
});

test('이력 상세 12-14 R2: 회의록은 그리지도 부르지도 않고, 이사회 단계의 쓰기 [data-act] 단추는 잠금 뒤 0개', function () {
  const strip = function (s) { return s.replace(/\/\/[^\n]*/g, '').replace(/\/\*[\s\S]*?\*\//g, ''); };
  const code = strip(PREP_SRC);
  assert.ok(!/board-minutes|\/minutes|boardMinutes|minutes\.js/i.test(code), 'prep.js 는 회의록 API·모듈을 쓰지 않는다');
  assert.ok(!/board-minutes|\/minutes|boardMinutes/i.test(strip(read('js/preptask.js'))), 'preptask.js 도 마찬가지');
  // 이력 모드 이사회 단계 본문에 나올 수 있는 쓰기 단추를 모두 모아 잠금 함수에 넣는다 — 남는 것은 읽기용(펼침·이동 등)뿐
  const pt = require('../js/preptask.js');
  const html = pt.boardBlockHtml({ state: 'ok', history: true, id: 7, statusName: '확정', snapNo: 3, html: '' }) +
    pt.boardBlockHtml({ state: 'ok', id: 7, statusName: '작성', snapNo: 1, html: '', canResult: true }) +   // 평소 모양에서 나오는 단추까지 포함해 잠금이 모두 지우는지
    '<button data-act="stage-date">저장</button><button data-act="stage-result">결과</button><button data-act="stage-mat">확인</button>' +
    '<button data-act="script-make">대본</button><button data-act="submit">제출</button><button data-act="upload">올리기</button><button data-act="sh-memo">메모</button>' +
    '<button data-act="doc-toggle">펼침</button><button data-act="sh-memo-tg">이전 메모</button>';
  const acts = (html.match(/data-act="([^"]+)"/g) || []).map(function (s) { return s.slice(10, -1); });
  const kept = [];
  const mk = function (act) { return { getAttribute: function (a) { return a === 'data-act' ? act : ''; }, classList: { contains: function () { return false; } }, parentNode: { removeChild: function () { kept.push('-' + act); } } }; };
  const btns = acts.map(mk);
  const body = { querySelectorAll: function (sel) { return sel === 'button' ? btns : []; } };
  pa.afterPaintGrant({ querySelector: function (s) { return s === '#ts-body' ? body : null; } }, { view_basis: 'CASE_HISTORY' }, null, true);
  const removed = kept.map(function (s) { return s.slice(1); });
  ['stage-date', 'stage-result', 'stage-mat', 'script-make', 'submit', 'upload', 'sh-memo', 'to-board-doc'].forEach(function (a) { assert.ok(removed.indexOf(a) >= 0, a + ' 은 지워진다'); });
  const remaining = acts.filter(function (a, i) { return removed.indexOf(a) < 0 || false; });
  remaining.forEach(function (a) { assert.ok(['doc-toggle', 'sh-memo-tg'].indexOf(a) >= 0, '남는 단추는 읽기용뿐: ' + a); });
});

test('prep.js 연결(소스): openHistoryCase·이력으로 돌아가기·open 요청의 화면 이름 case_history', function () {
  assert.strictEqual(typeof prep.openHistoryCase, 'function');
  assert.ok(PREP_SRC.indexOf("'case_history'") > 0 && /S\.history && \(button === 'open'/.test(PREP_SRC));
  assert.ok(/const h = S\.history; toBoardState\(\); if \(root\.app && root\.app\.openNavItem\) root\.app\.openNavItem\(h\)/.test(PREP_SRC), '뒤로 가기는 이력 화면으로');
  assert.ok(PREP_SRC.indexOf("'← 제안서 작업이력으로' : '← 제안 준비이력으로'") > 0);
  assert.ok(/S\.history = openHistory;/.test(PREP_SRC) && /openHistory = String\(backId \|\| ''\);/.test(PREP_SRC));
});

test('제안서 작업이력 보기: 팝업·상세 단추는 제안서 작성 구간의 단계(PREP_WRITE)로 열고, 제안 준비이력 행은 단계 지정 없음', function () {
  const pt = require('../js/preptask.js');
  assert.ok(ch.WORK_STEP === 'PREP_WRITE' && pt.STEPS.some(function (s) { return s.id === ch.WORK_STEP && s.ph === 'prep'; }), '단계 id 는 제안서 작성 구간에 실제로 있다');
  assert.ok(/openPrep\(bid, ch\.WORK_STEP\); return; \}/.test(CH_SRC), '팝업 단추');
  assert.ok(/if \(validId\(bid\)\) openPrep\(bid, ch\.WORK_STEP\); \}/.test(CH_SRC), '상세 화면 단추');
  assert.ok(/openPrep\(bid\); else openWork\(bid, row\)/.test(CH_SRC), '제안 준비이력 탭의 행 선택은 기존 그대로(단계 지정 없음)');
  assert.ok(/openHistoryCase\(bid, S\.itemId, stepId \|\| undefined\)/.test(CH_SRC));
  assert.ok(/prep\.openHistoryCase = function \(bid, backId, stepId\)/.test(PREP_SRC) && /openHistoryStep = String\(stepId \|\| ''\);/.test(PREP_SRC));
  assert.ok(/if \(at >= 0\) \{ S\.stepIdx = at; S\.stepAuto = false; \}/.test(PREP_SRC), '직접 고른 단계로 둔다');
  assert.ok(/openHistory = ''; openHistoryStep = '';/.test(PREP_SRC), '열고 나면 비운다');
});

// ── qa 12-14 반영 ─────────────────────────────────────────────────────
test('P2-1: 이력 화면에서 연 상세(S.history)는 view_basis 와 OR 로 잠그고·머리 단추를 그리지 않는다(메모 칸은 읽기 전용으로 남는다, 12-14)', function () {
  assert.ok(/afterPaintGrant\(box, d\.view, model\.access, !!S\.history\)/.test(PREP_SRC), '잠금 호출에 S.history 를 넘긴다');
  assert.ok(/fromHistory: !!S\.history/.test(PREP_SRC) && /\(m\.fromHistory \? '' : prep\.headActionHtml\(v, m\.role\)\)/.test(PREP_SRC), '머리 단추(확정 취소·중단·탈락 건 종료)');
  const PA_SRC = read('js/proposalaccess.js');
  assert.ok(/fromHistory \|\| view\.view_basis === pa\.GRANT_PREP \|\| view\.view_basis === pa\.HISTORY/.test(PA_SRC), '잠금 조건은 fromHistory OR view_basis');
  // view_basis 가 평소 값(영업 담당)이어도 fromHistory 면 쓰기 단추를 지우고, 이력 밖에서는 그대로
  const run = function (fromHistory) {
    const removed = [];
    const mk = function (act) { return { getAttribute: function (a) { return a === 'data-act' ? act : ''; }, classList: { contains: function () { return false; } }, parentNode: { removeChild: function () { removed.push(act); } } }; };
    const btns = [mk('upload'), mk('mark')];
    const body = { querySelectorAll: function (sel) { return sel === 'button' ? btns : []; } };
    pa.afterPaintGrant({ querySelector: function (s) { return s === '#ts-body' ? body : null; } }, { view_basis: 'SALES_LEAD' }, { basis: 'SALES_LEAD' }, fromHistory);
    return removed;
  };
  assert.deepStrictEqual(run(true), ['upload', 'mark']);
  assert.deepStrictEqual(run(false), []);
  assert.ok(prep.caseHeadHtml({ view: { institution_name: '수원시', state_cd: 'CONFIRMED', viewer: { can_unconfirm: true } } }).indexOf('unconfirm-open') > 0, '이력 밖에서는 평소대로');
  assert.ok(prep.caseHeadHtml({ fromHistory: true, view: { institution_name: '수원시', state_cd: 'CONFIRMED', viewer: { can_unconfirm: true } } }).indexOf('unconfirm-open') < 0);
});

test('P3-5: 임원(대표·본부장)에게도 제안서 작업이력 입구가 보이고, 재무는 그대로 숨는다', function () {
  const has = function (role) { return nav.build(ALL_ON, { role: role }).some(function (c) { return c.items.some(function (i) { return i.id === nav.PROPOSAL_CHECK_ID; }); }); };
  assert.strictEqual(has('임원'), true);
  assert.strictEqual(has('예산팀'), false);
  assert.strictEqual(nav.build(ALL_ON, { role: '임원', master: true }).some(function (c) { return c.items.some(function (i) { return i.id === nav.PROPOSAL_CHECK_ID; }); }), false, '마스터는 기존대로');
});

test('두 메뉴 분리(12-14 사용자): 탭 줄이 없고 메뉴마다 자기 이력만 연다', function () {
  assert.ok(!/role="tab"|ch-tabs|tabHtml|nextTab|switchTab|onKeydown/.test(CH_SRC), '탭 줄 코드 없음');
  assert.ok(!/\.ch-tabs/.test(HTML));
  assert.strictEqual(ch.tabHtml, undefined);
  assert.strictEqual(ch.nextTab, undefined);
  assert.strictEqual(ch.entryTab(ch.PREP_ID), 'prep');
  assert.strictEqual(ch.entryTab(ch.WORK_ID), 'work');
});

test('메뉴 유지(12-14 사용자): 이력에서 연 기관 상세는 이력 메뉴 항목 안에서 열린다', function () {
  assert.ok(/openNavItem\(openHistory\)/.test(PREP_SRC));
  assert.strictEqual(typeof prep.historyDetailOf, 'function');
  assert.strictEqual(typeof prep.leaveHistory, 'function');
  assert.ok(/historyDetailOf\(itemId, navResume\)/.test(APP_SRC));
  assert.ok(/isHistory = !!\(root\.casehistory && root\.casehistory\.entryTab\(itemId\)\) && !histDetail/.test(APP_SRC));
  assert.ok(APP_SRC.indexOf('const histDetail') < APP_SRC.indexOf('const isPrep') && APP_SRC.indexOf('const isPrep') < APP_SRC.indexOf('const isHistory'), '선언 순서(TDZ)');
  assert.ok(/itemId === root\.prep\.SOON_ID && root\.prep\.leaveHistory\) root\.prep\.leaveHistory\(\)/.test(APP_SRC));
  // 상태 없는 호출: 열린 이력 상세가 없으면 false
  assert.strictEqual(prep.historyDetailOf(ch.PREP_ID, false), false);
});

test('표 디자인(12-14 사용자): 머리 가운데·패널 바탕, 본문 칸 가운데·세로 가운데, 여러 줄 칸만 l, 빈 줄 tb-empty', function () {
  assert.ok(/\.ch-t thead th \{[^}]*background:var\(--panel\)[^}]*text-align:center/.test(HTML));
  assert.ok(/\.ch-t td \{[^}]*text-align:center[^}]*vertical-align:middle/.test(HTML));
  assert.ok(/\.ch-t td\.l \{[^}]*text-align:left/.test(HTML));
  assert.ok(ch.tableHtml('prep', [row()], false).indexOf('<td class="l">') > 0);
  assert.ok(ch.tableHtml('work', [workRow()], false).indexOf('<td class="l">') > 0);
  assert.ok(ch.tableHtml('prep', [], false).indexOf('class="tb-empty ch-empty"') > 0);
});

test('design-reviewer 막음 3건(12-14): 이사회 없음 표 3칸·공용 빈 행, 행 칸 baseline, 제목 문구 제안 준비이력', function () {
  const pt = require('../js/preptask.js');
  const none = pt.boardBlockHtml({ state: 'none', history: true });
  assert.ok(none.indexOf('<td colspan="3">') > 0, '빈 줄은 colspan 한 칸(12-14)');
  assert.ok(none.indexOf('ts-rt is-ro ts-board-none') > 0);
  assert.strictEqual((none.match(/<th scope="col">/g) || []).length, 3);
  ['자료 상태', '버전', '마지막 저장'].forEach(function (t) { assert.ok(none.indexOf('<th scope="col">' + t + '</th>') > 0, t); });
  const row = require('../js/tblempty.js').rowHtml(3, { text: '이사회 자료가 없습니다.' });
  assert.ok(none.indexOf(row) > 0, '공용 조립기 tblEmpty.rowHtml(3) 결과 그대로');
  assert.strictEqual((row.match(/<td/g) || []).length, 1);
  assert.ok(/\.ch-t tbody tr\.ch-tr > td \{ vertical-align:baseline; \}/.test(HTML));
  assert.strictEqual(prep.headTitleFor(nav.HISTORY_PREP_ID, '').indexOf('제안 준비 이력'), -1);
  assert.strictEqual(prep.headTitleFor(nav.HISTORY_PREP_ID, ''), '제안 준비이력');
});

// ── 연결(app·index.html·소스) ─────────────────────────────────────────
test('요청: 화면·버튼 식별자 case_history · open|refresh|row_open|file_download 만, 목록은 /case-history', function () {
  assert.strictEqual(ch.SCREEN, 'case_history');
  assert.deepStrictEqual(ch.BUTTONS, ['open', 'refresh', 'row_open', 'file_download', 'detail_view']);
  assert.ok(CH_SRC.indexOf("'X-Screen-Id': ch.SCREEN") > 0 && CH_SRC.indexOf("'X-Button-Id'") > 0);
  [/load\(keep \? 'refresh' : 'open'\)/, /getJson\(LIST \+ '\/work\/' \+ encodeURIComponent\(bid\), 'row_open'\)/, /'X-Button-Id': 'file_download'/].forEach(function (re) { assert.ok(re.test(CH_SRC), String(re)); });
  assert.ok(/const LIST = '\/case-history';/.test(CH_SRC));
  assert.ok(/'&scope=' \+ S\.scope/.test(CH_SRC) && /S\.scope === 'team' \|\| S\.scope === 'dept'/.test(CH_SRC), '범위는 team·dept 일 때만 보낸다(전산·디자이너는 보내지 않는다)');
});

test('연결: app.js 가 이력 화면을 보여 주고·해제하고·계정 전환에 버린다, 옛 제안서 확인 연결은 없다', function () {
  assert.ok(/root\.casehistory\.entryTab\(itemId\)/.test(APP_SRC) && /root\.casehistory\.mount\(historyEl, itemId\)/.test(APP_SRC));
  assert.ok(/tab !== 'soon' && root\.casehistory && root\.casehistory\.unmount\)/.test(APP_SRC), 'onTabChange 해제');
  assert.ok(/root\.casehistory\.onProfileChange\)\s*root\.casehistory\.onProfileChange\(\)/.test(APP_SRC), 'onProfileChanged');
  assert.ok(/root\.casehistory\.unmount\(\);[^\n]*\n\s*if \(root\.casehistory && root\.casehistory\.forget\) root\.casehistory\.forget\(\)/.test(APP_SRC), 'resetScreens 해제·forget');
  assert.ok(APP_SRC.indexOf('proposalcheck') < 0 && APP_SRC.indexOf('proposal-check-root') < 0);
  assert.ok(HTML.indexOf('id="case-history-root"') > 0 && HTML.indexOf('<script src="js/casehistory.js"></script>') > 0);
  assert.ok(HTML.indexOf('proposalcheck') < 0 && HTML.indexOf('proposal-check-root') < 0 && !/\.pc-(header|table|files)/.test(HTML));
  assert.ok(!fs.existsSync(path.join(ROOT, 'js', 'proposalcheck.js')), 'js/proposalcheck.js 는 git rm 한다');
  assert.ok(!fs.existsSync(path.join(ROOT, 'test', 'proposalcheck.test.js')), 'test/proposalcheck.test.js 도 git rm 한다');
});

// ── [상세 확인] 읽기 전용 상세(시안 A) ─────────────────────────────────
const DT_URL = '/case-history/work/goal-1/download?name=final.pptx';
function chk() {
  return { file_count: 2, unconfirmed_count: 1, not_checked_count: 0, partial_count: 0, clean: false, files: [
    { name: 'final.pptx', state: 'DONE', reason: null, checked_at: '2025-10-30T16:13:00', hit_count: 2, unconfirmed_count: 0, acked_count: 2,
      hits: [{ inst_id: 'i2', inst_name: '나래구', loc_kind: 'SLIDE', loc_no: 12, count: 1, acked: true, acked_by_name: '윤시안', acked_at: '2025-10-30T16:20:00' },
        { inst_id: 'i3', inst_name: '다솜시', loc_kind: 'NOTE', loc_no: 31, count: 2, acked: true, acked_by_name: '윤시안', acked_at: '2025-10-30T16:21:00' }] },
    { name: 'summary.pdf', state: 'DONE', reason: null, checked_at: '2025-10-29T11:41:00', hit_count: 1, unconfirmed_count: 1, acked_count: 0,
      hits: [{ inst_id: 'i2', inst_name: '나래구', loc_kind: 'PAGE', loc_no: 4, count: 1, acked: false, acked_by_name: null, acked_at: null }] },
    { name: 'clean.pdf', state: 'DONE', reason: null, checked_at: null, hit_count: 0, unconfirmed_count: 0, acked_count: 0, hits: [] }] };
}
function detail(over) {
  return Object.assign({ bid_case_id: 'goal-1', institution_id: 'i1', institution_name: '가람구', bid_subject_name: '1금고', bid_title: '가람구 금고 지정 공고',
    result_cd: 'DROPPED', result_name: '탈락', ended_on: '2025-11-28', final_on: '2025-10-30', read_only: true, viewer: 'SALES', my_team: null,
    final_files: [{ name: 'final.pptx', status: 'APPROVED', download_url: DT_URL }],
    final_submit: { kind: 'FINAL_SUBMIT', state: 'APPROVED', by_name: '정본부장', by_role: '영업부장', at: '2025-10-31T09:00:00' },
    depts: [
      { team: '영업', status: 'APPROVED', stage_cd: 'S', own: true, people: [{ name: '박샘플' }], approval: { kind: 'APPROVAL', state: 'APPROVED', by_name: '이부장', by_role: null, at: '2025-10-29T10:00:00' },
        files: [{ name: 'sales.docx', status: 'APPROVED' }], check: null, memo: '요약본 2쪽에\n답변 반영 <b>요청</b>' },
      { team: '전산', status: 'APPROVED', stage_cd: 'S', own: true, people: [{ name: '최가상' }], approval: null, files: [], check: null, memo: null },
      { team: '디자이너', status: 'APPROVED', stage_cd: 'S', own: true, people: [{ name: '윤시안' }], approval: { kind: 'DESIGN_CHECK', state: 'APPROVED', by_name: '윤시안', by_role: null, at: '2025-10-30T16:00:00' },
        files: [{ name: 'final.pptx', status: 'APPROVED' }, { name: 'summary.pdf', status: 'SUBMITTED' }], check: chk(), memo: '' }
    ] }, over || {});
}
function ids(h, re) { return (h.match(re) || []); }

test('상세 확인(영업): 읽기 전용 띠·결과 칩·끝난 날·목록으로·기관 상세 열기, 부서별 진행·확정본·팀별 결과물', function () {
  const h = ch.detailHtml(detail(), 'goal-1', { canOpen: true, keep: ch.keepText(Object.assign(ch.freshFilters(), { year: '2025', res: 'DROPPED' }), { result_options: [{ result_cd: 'DROPPED', result_name: '탈락' }] }) });
  assert.ok(h.indexOf('<b>읽기 전용</b>') > 0 && h.indexOf('내려받기와 점검 결과 보기만 됩니다.') > 0 && h.indexOf('role="note"') > 0);
  assert.ok(h.indexOf('ch-chip is-fail') > 0 && h.indexOf('끝난 날') > 0 && h.indexOf('2025-11-28') > 0);
  assert.ok(h.indexOf('data-act="back"') > 0 && h.indexOf('← 목록으로') > 0 && h.indexOf('보던 조건 그대로: 2025년, 탈락') > 0);
  assert.ok(h.indexOf('data-act="detail"') > 0 && h.indexOf('제안서 작업이력 보기') > 0 && h.indexOf('기관 상세 열기') < 0);
  ['부서별 진행', '디자이너 최종 확정본', '팀별 결과물', '결과물', '점검 결과', '담당자 메모', '박샘플', '정본부장', '영업 제안서 승인', '디자이너 디자인 확인', '최종 제출'].forEach(function (t) { assert.ok(h.indexOf(t) > 0, t); });
  assert.ok(h.indexOf('확인 필요 1') > 0 && h.indexOf('확인함 2') > 0 && h.indexOf('의도한 언급') > 0 && h.indexOf('슬라이드 12') > 0 && h.indexOf('4쪽') > 0);
  assert.ok(h.indexOf('<span class="ch-tag fin">최종 확정본</span>') > 0);
  assert.ok(h.indexOf('data-act="dl"') > 0 && h.indexOf('data-url="' + DT_URL + '"') > 0, '확정본 내려받기는 보호된 주소일 때만');
  assert.ok(!ch.detailHtml(detail(), 'goal-1', {}).includes('data-act="detail"'), 'canOpen 이 없으면 제안서 작업이력 보기 없음');
});

test('상세 확인(전산·디자이너): 다른 팀은 이름·상태만, null 인 메모·점검 칸은 그리지 않고, 내려받기 없음', function () {
  const d = detail({ viewer: 'ASSIGNED', my_team: '디자이너', final_files: [{ name: 'final.pptx', status: 'APPROVED' }], final_submit: null,
    depts: [
      { team: '영업', status: 'APPROVED', stage_cd: 'S', own: false, people: [], approval: null, files: [{ name: 'sales.docx', status: 'APPROVED' }], check: null, memo: null },
      { team: '전산', status: 'WORKING', stage_cd: 'W', own: false, people: [], approval: null, files: [], check: null, memo: null },
      { team: '디자이너', status: 'APPROVED', stage_cd: 'S', own: true, people: [{ name: '윤시안' }], approval: null, files: [{ name: 'final.pptx', status: 'APPROVED' }], check: chk(), memo: '표지 사진 구청 제공본' }] });
  const h = ch.detailHtml(d, 'goal-1', { canOpen: false, keep: '보던 목록 그대로' });
  assert.ok(h.indexOf('다른 팀 결과물은 파일 이름과 상태만 보입니다.') > 0 && h.indexOf('내려받기와 점검 결과 보기만') < 0);
  assert.ok(h.indexOf('data-act="dl"') < 0 && h.indexOf('내려받기') < 0 && h.indexOf('data-act="detail"') < 0);
  assert.ok(h.indexOf('sales.docx') > 0 && h.indexOf('작업 중') > 0);
  assert.strictEqual(ids(h, /담당자 메모/g).length, 1, '메모는 자기 팀 한 곳만');
  assert.ok(h.indexOf('작업 메모') < 0, '제목은 담당자 메모(qa P2-1)');
  assert.strictEqual(ids(h, />점검 결과</g).length, 1, '점검 결과는 자기 팀 한 곳만');
  assert.ok(h.indexOf('<span class="ch-pn me">윤시안<span class="ch-sr"> (나)</span></span>') > 0);
  assert.ok(h.indexOf('박샘플') < 0 && h.indexOf('정본부장') < 0);
});

test('상세 확인(qa P3-1): 내려받을 파일(download_url)이 없으면 안내에서 내려받기를 뺀다', function () {
  const none = detail({ final_files: [{ name: 'final.pptx', status: 'APPROVED' }] });
  const h = ch.detailHtml(none, 'goal-1', {});
  assert.ok(h.indexOf('점검 결과 보기만 됩니다.') > 0 && h.indexOf('내려받기와 점검 결과 보기만') < 0);
  const h2 = ch.detailHtml(detail(), 'goal-1', {});
  assert.ok(h2.indexOf('내려받기와 점검 결과 보기만 됩니다.') > 0);
});

test('이력 상세 맨 위 제목·안내(qa P2-2): 이력용 문구, 이력이 아니면 원래 문구', function () {
  assert.strictEqual(prep.headTitleFor('', '가람구'), '제안 준비 현황');
  assert.strictEqual(prep.headTitleFor(nav.HISTORY_PREP_ID, '가람구'), '제안 준비이력 — 가람구');
  assert.strictEqual(prep.headTitleFor(nav.PROPOSAL_CHECK_ID, '가람구'), '제안서 작업이력 — 가람구');
  assert.ok(prep.HEAD.histHint.indexOf('이력 화면입니다. 읽기만 가능합니다.') >= 0 && prep.HEAD.histHint.indexOf('체크하세요') < 0);
  assert.ok(HTML.indexOf('id="pb-hint"') > 0 && PREP_SRC.indexOf('paintHead(d.view)') > 0 && PREP_SRC.indexOf('paintHead(null)') > 0);
});

test('이력 상세 잠김 안내(qa P3-2): 이력 모드는 수정 가능 줄을 내지 않고 평소엔 그대로', function () {
  const v = { proposal_submit: { status: 'PENDING', lead_locked: true, lead_lock_reason: 'CHECKED' } };
  assert.ok(prep.lockBannerHtml({ view: v, fromHistory: true }).indexOf('수정 가능') < 0);
  assert.ok(prep.lockBannerHtml({ view: v, fromHistory: true }).indexOf('상태 잠김') > 0);
  assert.ok(prep.lockBannerHtml({ view: v }).indexOf('※ 수정 가능') > 0);
});

test('상세 확인: 빈 메모는 -, 메모는 pre-wrap 텍스트 칸(esc), 부서가 없어도 오류 없음', function () {
  const h = ch.detailHtml(detail(), 'goal-1', {});
  assert.ok(h.indexOf('<p class="ch-memo">요약본 2쪽에\n답변 반영 &lt;b&gt;요청&lt;/b&gt;</p>') > 0);
  assert.ok(h.indexOf('<p class="ch-dash">-</p>') > 0, '빈 문자열 메모는 -');
  assert.ok(/\.ch-memo \{[^}]*white-space:pre-wrap/.test(HTML));
  const e = ch.detailHtml({ viewer: 'SALES', depts: [], final_files: [] }, 'goal-1', {});
  assert.ok(e.indexOf('확정본 없음') > 0 && e.indexOf('조건에 맞는 건이 없습니다.') > 0);
  assert.ok(ch.detailHtml(null, 'goal-1').indexOf('부서별 진행') > 0);
});

test('상세 확인: 서버 문자열(기관 이름·파일명·이름·메모·점검 이름·사유)이 마크업이 되지 않는다', function () {
  const bad = '"><img src=x onerror=alert(1)>';
  const c = chk(); c.files[0].name = bad; c.files[0].reason = bad; c.files[0].hits[0].inst_name = bad; c.files[0].hits[0].acked_by_name = bad;
  const h = ch.detailHtml(detail({ institution_name: bad, bid_title: bad, bid_subject_name: bad, result_name: bad, ended_on: bad, final_on: bad,
    final_files: [{ name: bad, status: bad, download_url: '/x' }], final_submit: { kind: 'FINAL_SUBMIT', state: bad, by_name: bad, at: bad },
    depts: [{ team: bad, status: bad, own: true, people: [{ name: bad }], approval: { kind: bad, state: bad, by_name: bad, at: bad }, files: [{ name: bad, status: bad }], check: c, memo: bad }] }), bad, { canOpen: true, keep: bad });
  assert.ok(!/<img/i.test(h) && !/onerror=alert\(1\)>/.test(h.replace(/&quot;/g, '')), h);
  assert.ok(!/<img/i.test(ch.detailStateHtml('error', bad)));
});

test('상세 확인: 접기·펼치기 단추(button + aria-expanded + aria-controls), 기본 펼침, 제목 단계, 짝이 맞는 id', function () {
  const h = ch.detailHtml(detail(), 'goal-1', {});
  const btns = ids(h, /<button type="button" class="ch-tg" data-act="tg" aria-expanded="true" aria-controls="(chd-\d+)">/g);
  assert.ok(btns.length >= 8, '부서별 진행·확정본·팀별 결과물·부서 카드 3·결과물·점검 결과·메모 …: ' + btns.length);
  assert.ok(ids(h, /aria-expanded="false"/g).length === 0, '기본은 모두 펼침');
  const want = ids(h, /aria-controls="(chd-\d+)"/g).map(function (s) { return s.replace(/aria-controls="|"/g, ''); });
  want.forEach(function (id) { assert.strictEqual(ids(h, new RegExp('id="' + id + '"', 'g')).length, 1, id + ' 본문이 하나'); });
  assert.strictEqual(new Set(want).size, want.length, 'id 중복 없음');
  assert.ok(/<h3 class="ch-hh"><button/.test(h) && /<h4 class="ch-hh"><button/.test(h) && /<h5 class="ch-hh"><button/.test(h), '제목 안에 단추');
  assert.ok(/\.ch-tg:focus-visible[^{]*\{[^}]*outline:2px solid var\(--accent-color\)/.test(HTML), '포커스 링');
});

test('toggleSection: 단추 상태와 본문 hidden 이 같이 바뀐다(Enter·Space 는 단추 기본 동작)', function () {
  const attrs = { 'aria-expanded': 'true', 'aria-controls': 'chd-1' }, target = { hidden: false };
  const btn = { getAttribute: function (k) { return attrs[k]; }, setAttribute: function (k, v) { attrs[k] = v; } };
  const doc = { getElementById: function (id) { return id === 'chd-1' ? target : null; } };
  assert.strictEqual(ch.toggleSection(btn, doc), false);
  assert.strictEqual(attrs['aria-expanded'], 'false'); assert.strictEqual(target.hidden, true);
  assert.strictEqual(ch.toggleSection(btn, doc), true);
  assert.strictEqual(attrs['aria-expanded'], 'true'); assert.strictEqual(target.hidden, false);
  assert.strictEqual(ch.toggleSection(null, doc), null);
  assert.ok(/\.ch-sb\[hidden\]/.test(HTML) && /prefers-reduced-motion/.test(HTML));
});

test('상세 확인: 쓰기 단추 없음, /tasks/ 를 부르지 않고 작업함 코드·이모지를 쓰지 않는다', function () {
  const h = ch.detailHtml(detail(), 'goal-1', { canOpen: true, keep: 'x' }) + ch.detailStateHtml('loading', 'x');
  const acts = ids(h, /data-act="([a-z]+)"/g).map(function (s) { return s.replace(/data-act="|"/g, ''); });
  acts.forEach(function (a) { assert.ok(['tg', 'back', 'detail', 'dl'].indexOf(a) >= 0, '허용 동작만: ' + a); });
  assert.ok(!/<(textarea|input|select)\b/i.test(h) && !/(저장|제출 결재|승인하기|반려하기|업로드|삭제)/.test(h));
  assert.ok(CH_SRC.indexOf('/tasks') < 0 && CH_SRC.indexOf('designer.') < 0 && CH_SRC.indexOf('root.designer') < 0);
  assert.ok(!/[\u{1F300}-\u{1FAFF}⬇]/u.test(h) && h.indexOf('<svg class="ch-g"') > 0);
  assert.ok(/getJson\(LIST \+ '\/work\/' \+ encodeURIComponent\(bid\) \+ '\/detail', 'detail_view'\)/.test(CH_SRC));
  assert.ok(!/(method: ?'(POST|PUT|DELETE|PATCH)')/i.test(CH_SRC));
});

test('상세 확인: 팝업의 [상세 확인] 단추(기관 상세 열기 옆, 전산·디자이너는 상세 확인만) 연결과 목록 복귀 소스 규칙', function () {
  assert.ok(/class="ch-new" data-act="view">상세 확인<\/button>/.test(CH_SRC));
  assert.ok(/'제안서 작업이력 보기<\/button>' : ''\) \+\s*'<button type="button" class="ch-new"/.test(CH_SRC) || CH_SRC.indexOf('row && row.can_view_work_stage ?') > 0, '제안서 작업이력 보기는 can_view_work_stage 일 때만');
  assert.ok(CH_SRC.indexOf('dt.row.can_view_work_stage') > 0 && /S\.tab === 'prep' && row\.can_view_detail/.test(CH_SRC), '[상세 확인] 화면 버튼도 can_view_work_stage, [제안 준비] 탭 줄은 can_view_detail 유지');
  assert.ok(CH_SRC.indexOf('기관 상세 열기</button>') < 0, '옛 단추 이름은 없다');
  assert.ok(/act === 'view'/.test(CH_SRC) && /openDetail\(bid, row\)/.test(CH_SRC));
  assert.ok(/closeDetail\(\)/.test(CH_SRC) && /S\.detail = null/.test(CH_SRC), '목록으로: 목록 상태(S.f·S.data)는 그대로');
  assert.ok(/\.ch-dlg \.dlg-foot \.ch-new/.test(HTML));
  // 목록으로는 조건 문구를 되돌려 준다
  assert.strictEqual(ch.keepText(ch.freshFilters(), {}), '보던 목록 그대로');
  assert.strictEqual(ch.keepText(Object.assign(ch.freshFilters(), { year: '2025', q: ' 가람 ' }), {}), '보던 조건 그대로: 2025년, “가람”');
  assert.ok(ch.detailStateHtml('error', 'k').indexOf('role="alert"') > 0 && ch.detailStateHtml('loading', 'k').indexOf('role="status"') > 0 && ch.detailStateHtml('denied', 'k').indexOf('data-act="back"') > 0);
});

test('디자인 검토 반영: .ch-tag 는 칩 규격(14px·24px·line-height 22px·400, 최종 확정본만 700), 작업함 이모지는 SVG 글리프', function () {
  assert.ok(/\.ch-tag \{[^}]*min-height:24px[^}]*font-size:14px[^}]*line-height:22px[^}]*font-weight:400/.test(HTML));
  assert.ok(/\.ch-tag\.fin \{[^}]*font-weight:700/.test(HTML));
  const DG_SRC = read('js/designer.js');
  assert.ok(DG_SRC.indexOf('📦') < 0 && DG_SRC.indexOf('⬇') < 0 && DG_SRC.indexOf('FILE_GLYPH') > 0);
  assert.ok(/<span class="ch-tag fin">최종 확정본<\/span>/.test(ch.workDetailHtml({ teams: [{ team: '디자이너', status: '최종완료', files: [{ name: 'a.pdf' }] }], final_files: [{ name: 'a.pdf' }] }, 'goal-1')));
});

test('CSS(index.html): 새 hex·새 변수 없이 토큰만, 평평한 틀(그림자 없음), 결과 색 4종', function () {
  const rules = HTML.split('\n').filter(function (s) { return /^\s*(#case-history-root|\.ch-|tr\.ch-tr|\.ch-dlg)/.test(s); });
  assert.ok(rules.length > 30, '규칙이 있다');
  rules.forEach(function (s) {
    assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(s.replace(/#case-history-root|#ch-[a-z-]+/g, '')), '색 값을 직접 쓰지 않는다: ' + s.trim());
    assert.ok(!/box-shadow/.test(s) || /var\(--shadow\)/.test(s), s.trim());
    assert.ok(!/font-size:\s*(?:[0-9]|1[01])px/.test(s), '최소 12px: ' + s.trim());
  });
  assert.ok(/\.ch-hx \{[^}]*border-radius:var\(--r-lg\)/.test(HTML), '평평한 틀 6px');
  ['is-done', 'is-fail', 'is-stop', 'is-void'].forEach(function (c) { assert.ok(HTML.indexOf('.ch-chip.' + c) > 0, c); });
});
