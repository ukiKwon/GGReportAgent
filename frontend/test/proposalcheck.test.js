// 제안서 확인(S3): 제출 결재 요청 가능 판정·내려받기 주소 검사·이스케이프·읽기 전용 화면·거르기·연결(nav·app 소스).
// 서버(fetch)·DOM 부분(mount 이하)은 node에서 돌리지 않는다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const nav = require('../js/nav.js');
const pc = require('../js/proposalcheck.js');
const APP_SRC = fs.readFileSync(path.join(ROOT, 'js', 'app.js'), 'utf8');

function view(sub, over) {
  return Object.assign({ bid_case_id: 'goal-1', institution_name: '노원구청', bid_title: '2027 금고 입찰', read_only: false,
    teams: [], final_files: [], submission: Object.assign({ status: 'NONE', can_submit: true }, sub || {}) }, over || {});
}

test('F1 canSubmit: 영업·요청 전·열람 전용 아님이면 미충족이 있어도 true(12-11, 단추는 보인다)', function () {
  assert.strictEqual(pc.canSubmit(view(), true), true);
  assert.strictEqual(pc.canSubmit(view({ missing: [{ code: 'X', label: '미충족' }] }), true), true);
  assert.ok(!pc.canSubmit(view({ submit_block: 'WATCH_CASE' }), true));
  assert.ok(!pc.canSubmit(view({ status: 'PENDING' }), true));
  assert.ok(!pc.canSubmit(view({}, { read_only: true }), true));
  assert.ok(!pc.canSubmit(view(), false));
  assert.ok(!pc.canSubmit(view({ can_submit: false }), true));
});

test('F2 downloadPath: 현재 건·같은 파일 이름의 보호 주소만 통과', function () {
  const ok = '/proposal-check/goal-1/download?name=%EC%B5%9C';
  assert.strictEqual(pc.downloadPath(ok, 'goal-1', '최'), ok);
  assert.strictEqual(pc.downloadPath(ok, 'goal-2', '최'), '');
  assert.strictEqual(pc.downloadPath(ok, 'goal-1', '다른'), '');
  assert.strictEqual(pc.downloadPath('//evil/proposal-check/goal-1/download?name=a', 'goal-1', 'a'), '');
  assert.strictEqual(pc.downloadPath('//evil', 'goal-1', 'a'), '');
  assert.strictEqual(pc.downloadPath('/proposal-check/goal-1/download?name=..', 'goal-1', '..'), '');
  assert.strictEqual(pc.downloadPath('/proposal-check/goal-1/download?name=a%2Fb', 'goal-1', 'a/b'), '');
  assert.strictEqual(pc.downloadPath('javascript:alert(1)', 'goal-1', 'a'), '');
  assert.strictEqual(pc.downloadPath(ok, '../x', '최'), '');
  assert.strictEqual(pc.downloadPath(null, 'goal-1', '최'), '');
});

test('F3 detailHtml: 기관명·파일명은 이스케이프된다', function () {
  const v = view({}, {
    institution_name: '<img onerror=x>',
    bid_title: '<script>alert(1)</script>',
    teams: [{ team: '영업팀', status: '<b>x</b>', assignee_name: '<i>a</i>', approver_name: '<u>b</u>', files: [{ name: '"><script>', status: '<s>', download_url: '/x' }] }],
    final_files: [{ name: '"><script>', download_url: '/proposal-check/goal-1/download?name=%22%3E%3Cscript%3E' }]
  });
  const html = pc.detailHtml(v, true, false, '<script>err', '<img notice', []);
  assert.ok(!/<script/i.test(html), html);
  assert.ok(!/<img/i.test(html), html);
  assert.ok(!/<b>|<i>|<u>|<s>/.test(html), html);
});

test('F4 detailHtml: 전산·디자이너(sales=false)는 제출 단추·내려받기가 없다', function () {
  const v = view({}, {
    teams: [{ team: '전산팀', status: '완료', files: [{ name: 'a.pdf', download_url: '/proposal-check/goal-1/download?name=a.pdf' }] }],
    final_files: [{ name: 'a.pdf', download_url: '/proposal-check/goal-1/download?name=a.pdf' }]
  });
  const html = pc.detailHtml(v, false, false, '', '', []);
  assert.ok(html.indexOf('제출 결재 요청') < 0, html);
  assert.ok(html.indexOf('data-submit') < 0, html);
  assert.ok(html.indexOf('data-download') < 0, html);
  assert.ok(html.indexOf('담당자') < 0 && html.indexOf('결재자') < 0, '영업팀이 아니면 담당자·결재자 열도 없다');
  // 대조: 영업이면 단추와 내려받기가 있다
  const sales = pc.detailHtml(v, true, false, '', '', []);
  assert.ok(sales.indexOf('data-submit') >= 0 && sales.indexOf('data-download') >= 0, sales);
});

test('F5 filterRows: 검색어와 상태는 AND, 빈 검색어는 전부', function () {
  const rows = [
    { institution_name: '노원구청', bid_title: '금고 입찰', submit_status: 'NONE' },
    { institution_name: '노원구청', bid_title: '제안', submit_status: 'SUBMITTED' },
    { institution_name: '도봉구청', bid_title: '금고 입찰', submit_status: 'SUBMITTED' }
  ];
  assert.strictEqual(pc.filterRows(rows, '', '').length, 3);
  assert.strictEqual(pc.filterRows(rows, '  ', '').length, 3);
  assert.strictEqual(pc.filterRows(rows, '노원', '').length, 2);
  assert.strictEqual(pc.filterRows(rows, '', 'SUBMITTED').length, 2);
  const both = pc.filterRows(rows, '노원', 'SUBMITTED');
  assert.strictEqual(both.length, 1);
  assert.strictEqual(both[0].bid_title, '제안');
  assert.strictEqual(pc.filterRows(rows, '금고', 'SUBMITTED')[0].institution_name, '도봉구청');
});

test('F6 연결: SOON_ID는 nav와 같고 app.js가 세 곳에서 해제·갱신한다', function () {
  assert.strictEqual(pc.SOON_ID, nav.PROPOSAL_CHECK_ID);
  assert.ok(/onTabChange|function.*tab/.test(APP_SRC));
  assert.ok(/tab !== 'soon' && root\.proposalcheck && root\.proposalcheck\.unmount\)/.test(APP_SRC), 'onTabChange 해제 줄');
  assert.ok(/root\.proposalcheck && root\.proposalcheck\.onProfileChange\)\s*root\.proposalcheck\.onProfileChange\(\)/.test(APP_SRC), 'onProfileChanged 줄');
  assert.ok(/\['portal', 'kbboard', 'dashboard', 'plans', 'results'\]\.forEach[^\n]*\n\s*if \(root\.proposalcheck && root\.proposalcheck\.unmount\) root\.proposalcheck\.unmount\(\)/.test(APP_SRC), 'resetScreens 해제 줄');
  assert.ok(!/'results', 'proposalcheck'\]/.test(APP_SRC), '배열에 proposalcheck 를 섞지 않는다');
});

test('F7 탭 복귀(12-11): 떠날 때 검색어·열린 건을 기억하고 돌아올 때만 잇는다, 계정이 바뀌면 버린다', function () {
  const SRC = fs.readFileSync(path.join(ROOT, 'js', 'proposalcheck.js'), 'utf8');
  assert.ok(SRC.indexOf('root.app.isResuming()') > 0);
  assert.ok(/saved = \{ who: me\(\), query: active\.query, status: active\.status/.test(SRC));
  assert.ok(SRC.indexOf('open(s, keep ? keep.id :') > 0);
  assert.strictEqual(typeof pc.forget, 'function');
  assert.ok(/proposalcheck\.unmount\(\)[^\n]*\n\s*if \(root\.proposalcheck && root\.proposalcheck\.forget\) root\.proposalcheck\.forget\(\)/.test(APP_SRC), 'resetScreens 가 forget 도 부른다');
});
