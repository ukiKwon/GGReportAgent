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
    stop_kind: null, end_reason_cd: null, end_reason_name: null, reason: null, team_cd: 'T1', team_name: '영업1팀', team_enabled: true, assignee_names: ['김서연'], can_view_detail: true }, over || {});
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
  assert.ok(h.indexOf('data-bid="goal-1"') > 0 && h.indexOf('class="ch-row"') > 0);
});

test('사유 칸: 협약 완료·종료 전 탈락은 비운다(-), 전산·디자이너 보기는 담당자 이름 없이 팀 이름만', function () {
  const h = ch.tableHtml('prep', [row()], false);
  assert.ok(/<td><span class="ch-dash">-<\/span><\/td><td>영업1팀/.test(h) || h.indexOf('<span class="ch-dash">-</span>') > 0);
  const ext = ch.tableHtml('work', [workRow({ assignee_names: [], reason: null })], true);
  assert.ok(ext.indexOf('김서연') < 0 && ext.indexOf('영업1팀') > 0);
});

test('빈 표: 보는 사람에 맞는 한 줄(status), 전산·디자이너는 배정받았던 건 기준', function () {
  assert.ok(ch.tableHtml('prep', [], false).indexOf('<tr class="ch-empty"><td colspan="8" role="status">조건에 맞는 건이 없습니다.</td></tr>') > 0);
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

test('historyTrim: 이사회 자료 단계는 칸을 비우고, 그 밖 단계는 메모 칸만 지운다', function () {
  const gone = [];
  const memo = { parentNode: { removeChild: function (n) { gone.push(n); } } };
  const body = { textContent: '본문', querySelectorAll: function (s) { return s === '.ts-memo' ? [memo] : []; } };
  const box = { querySelector: function (s) { return s === '#ts-body' ? body : null; } };
  prep.historyTrim(box, { id: 'BOARD_DOC' });
  assert.strictEqual(body.textContent, '');
  body.textContent = '본문';
  prep.historyTrim(box, { id: 'FIN_COMMITTEE' });
  assert.strictEqual(body.textContent, '본문');
  assert.deepStrictEqual(gone, [memo]);
  prep.historyTrim(null, null);   // 없어도 오류 없음
});

test('prep.js 연결(소스): openHistoryCase·이력으로 돌아가기·open 요청의 화면 이름 case_history', function () {
  assert.strictEqual(typeof prep.openHistoryCase, 'function');
  assert.ok(PREP_SRC.indexOf("'case_history'") > 0 && /S\.history && button === 'open'/.test(PREP_SRC));
  assert.ok(/if \(S\.history\) \{ if \(root\.app && root\.app\.openNavItem\) root\.app\.openNavItem\(S\.history\); return; \}/.test(PREP_SRC), '뒤로 가기는 이력 화면으로');
  assert.ok(PREP_SRC.indexOf("bk.textContent = S.history ? '← 이력으로'") > 0);
  assert.ok(/S\.history = openHistory;/.test(PREP_SRC) && /openHistory = String\(backId \|\| ''\);/.test(PREP_SRC));
  assert.ok(/view_basis === 'CASE_HISTORY'\)\) prep\.historyTrim\(box, curStep\)/.test(PREP_SRC));
});

// ── qa 12-14 반영 ─────────────────────────────────────────────────────
test('P2-1: 이력 화면에서 연 상세(S.history)는 view_basis 와 OR 로 잠그고·메모 칸을 지우고·머리 단추를 그리지 않는다', function () {
  assert.ok(/if \(S\.history \|\| \(d\.view && d\.view\.view_basis === 'CASE_HISTORY'\)\) prep\.historyTrim\(box, curStep\)/.test(PREP_SRC), 'historyTrim 은 S.history OR view_basis');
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

test('P3-6: 탭에 aria-controls·tabindex, 패널에 tabpanel·aria-labelledby, 좌우 화살표 이동', function () {
  const sel = ch.tabHtml('prep', true), off = ch.tabHtml('work', false);
  assert.ok(sel.indexOf('role="tab"') > 0 && sel.indexOf('id="ch-tab-prep"') > 0 && sel.indexOf('aria-controls="ch-panel"') > 0 && sel.indexOf('aria-selected="true"') > 0 && sel.indexOf('tabindex="0"') > 0);
  assert.ok(off.indexOf('aria-selected="false"') > 0 && off.indexOf('tabindex="-1"') > 0 && off.indexOf('data-tab="work"') > 0);
  assert.ok(/id="ch-panel" role="tabpanel"/.test(CH_SRC) && /setAttribute\('aria-labelledby', 'ch-tab-' \+ S\.tab\)/.test(CH_SRC));
  assert.strictEqual(ch.nextTab(['prep', 'work'], 'prep', 'ArrowRight'), 'work');
  assert.strictEqual(ch.nextTab(['prep', 'work'], 'work', 'ArrowRight'), 'prep', '끝에서 처음으로');
  assert.strictEqual(ch.nextTab(['prep', 'work'], 'prep', 'ArrowLeft'), 'work');
  assert.strictEqual(ch.nextTab(['prep', 'work'], 'work', 'Home'), 'prep');
  assert.strictEqual(ch.nextTab(['prep', 'work'], 'prep', 'End'), 'work');
  assert.strictEqual(ch.nextTab(['prep', 'work'], 'prep', 'a'), '');
  assert.strictEqual(ch.nextTab(['work'], 'prep', 'ArrowRight'), '');
  assert.ok(/host\.addEventListener\('keydown', onKeydown, o\)/.test(CH_SRC) && /ch\.nextTab\(S\.tabs, t\.getAttribute\('data-tab'\), e\.key\)/.test(CH_SRC));
});

// ── 연결(app·index.html·소스) ─────────────────────────────────────────
test('요청: 화면·버튼 식별자 case_history · open|refresh|row_open|file_download 만, 목록은 /case-history', function () {
  assert.strictEqual(ch.SCREEN, 'case_history');
  assert.deepStrictEqual(ch.BUTTONS, ['open', 'refresh', 'row_open', 'file_download']);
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

test('CSS(index.html): 새 hex·새 변수 없이 토큰만, 평평한 틀(그림자 없음), 결과 색 4종', function () {
  const rules = HTML.split('\n').filter(function (s) { return /^\s*(#case-history-root|\.ch-|tr\.ch-row|\.ch-dlg)/.test(s); });
  assert.ok(rules.length > 30, '규칙이 있다');
  rules.forEach(function (s) {
    assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(s.replace(/#case-history-root|#ch-[a-z-]+/g, '')), '색 값을 직접 쓰지 않는다: ' + s.trim());
    assert.ok(!/box-shadow/.test(s) || /var\(--shadow\)/.test(s), s.trim());
    assert.ok(!/font-size:\s*(?:[0-9]|1[01])px/.test(s), '최소 12px: ' + s.trim());
  });
  assert.ok(/\.ch-hx \{[^}]*border-radius:0 var\(--r-lg\) var\(--r-lg\) var\(--r-lg\)/.test(HTML), '평평한 틀 6px');
  ['is-done', 'is-fail', 'is-stop', 'is-void'].forEach(function (c) { assert.ok(HTML.indexOf('.ch-chip.' + c) > 0, c); });
});
