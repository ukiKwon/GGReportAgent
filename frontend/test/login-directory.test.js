const test = require('node:test');
const assert = require('node:assert');
const login = require('../js/login.js');

function reset() { login.REMOTE.length = 0; }

test('directoryFetchOk: http/https 만 true, file:// 와 없음은 false', function () {
  assert.strictEqual(login.directoryFetchOk({ protocol: 'http:' }), true);
  assert.strictEqual(login.directoryFetchOk({ protocol: 'https:' }), true);
  assert.strictEqual(login.directoryFetchOk({ protocol: 'file:' }), false);
  assert.strictEqual(login.directoryFetchOk(null), false);
  assert.strictEqual(login.directoryFetchOk(undefined), false);
  assert.strictEqual(login.directoryFetchOk({}), false);
});

test('app.js wireLogin: /auth/directory 호출 블록에 isServerMode 가 없고 directoryFetchOk 를 쓴다', function () {
  const src = require('node:fs').readFileSync(require('node:path').join(__dirname, '../js/app.js'), 'utf8');
  const i = src.indexOf("root.fetch('/auth/directory')");
  assert.ok(i > 0);
  const head = src.slice(Math.max(0, i - 200), i);
  assert.ok(head.indexOf('directoryFetchOk') >= 0);
  assert.ok(head.indexOf('isServerMode') < 0);
});
function item(emp, name, extra) {
  return Object.assign({ emp_no: emp, name: name, role: '영업팀', position_title: '대리', org_unit_cd: '', org_label: '' }, extra || {});
}
function titles(gs) { return gs.map(function (g) { return g.title; }); }

test('mergeDirectory: 비배열·null 이면 변화 없음', function () {
  reset();
  login.mergeDirectory([item('1111111', '가나')]);
  assert.strictEqual(login.REMOTE.length, 1);
  login.mergeDirectory(null);
  login.mergeDirectory({});
  assert.strictEqual(login.REMOTE.length, 1);
  reset();
});

test('mergeDirectory: 고정 사번·서버 내 중복·형식 불량·빈 이름은 버린다', function () {
  reset();
  const before = login.ACCOUNTS.length;
  login.mergeDirectory([
    item('5047192', '고정과겹침'),
    item('2222222', '첫건'), item('2222222', '둘째건'),
    item('123', '짧은사번'), item('abcdefg', '문자사번'),
    item('3333333', '  '), item('4444444', ''),
    null, 5,
    item('5555555', '정상')
  ]);
  assert.deepStrictEqual(login.REMOTE.map(function (a) { return a.empNo + ':' + a.name; }), ['2222222:첫건', '5555555:정상']);
  assert.strictEqual(login.ACCOUNTS.length, before);
  assert.strictEqual(login.byId('2222222'), null);   // byId 는 고정 계정만
  reset();
});

test('그룹 합치기: 고정 합 = ACCOUNTS.length 유지, 서버 사람은 고정 뒤에 이름순', function () {
  reset();
  const sum = login.groups().reduce(function (n, g) { return n + g.accounts.length; }, 0);
  assert.strictEqual(sum, login.ACCOUNTS.length);
  login.mergeDirectory([
    item('6000002', '하', { org_unit_cd: 'T_SALES_LOCAL', position_title: '사원' }),
    item('6000001', '가', { org_unit_cd: 'T_SALES_LOCAL', position_title: '사원' })
  ]);
  const g = login.mergedGroups().filter(function (x) { return x.title === '기관영업부 지자체팀'; })[0];
  const fixedN = login.groups().filter(function (x) { return x.title === '기관영업부 지자체팀'; })[0].accounts.length;
  assert.strictEqual(g.accounts.length, fixedN + 2);
  assert.deepStrictEqual(g.accounts.slice(fixedN).map(function (a) { return a.name; }), ['가', '하']);
  assert.strictEqual(login.groups().filter(function (x) { return x.title === '기관영업부 지자체팀'; })[0].accounts.length, fixedN);
  reset();
});

test('그룹 합치기: org_label 우선·표에 없는 제목은 기타 앞·예산팀은 재무팀·관리자 맨 끝', function () {
  reset();
  login.mergeDirectory([
    item('7000001', '라벨', { org_label: '신설센터 A팀', org_unit_cd: 'T_NEW_UNKNOWN' }),
    item('7000002', '예산', { role: '예산팀', position_title: '' }),
    item('7000003', '모름', { role: '정체불명' })
  ]);
  const gs = login.mergedGroups();
  const t = titles(gs);
  assert.ok(t.indexOf('신설센터 A팀') >= 0);
  assert.ok(t.indexOf('기관사업부 법원팀') >= 0 && gs.filter(function (x) { return x.title === '기관사업부 법원팀'; })[0].accounts.every(function (a) { return a.name !== '라벨'; }));
  assert.ok(t.indexOf('신설센터 A팀') < t.indexOf('기타'));
  assert.ok(t.indexOf('기타') < t.indexOf('관리자'));
  assert.strictEqual(t[t.length - 1], '관리자');
  const etc = gs.filter(function (x) { return x.title === '기타'; })[0];
  assert.ok(etc.accounts.some(function (a) { return a.name === '모름'; }));
  // 예산팀 사람은 고정 '예산팀' 묶음(화면 글자 재무팀)에 붙는다
  const bud = gs.filter(function (x) { return x.title === '예산팀' || x.title === '재무팀'; });
  assert.strictEqual(bud.length, 1);
  assert.ok(bud[0].accounts.some(function (a) { return a.name === '예산'; }));
  assert.ok(bud[0].accounts.some(function (a) { return a.id === 'budget.member'; }));
  reset();
});

test('옵션 라벨: 묶음 · 직위 (이름), 직위 없으면 role 코드 없이 묶음 · (이름)', function () {
  reset();
  login.mergeDirectory([
    item('8000001', '김', { org_label: '기관영업부 공공기관팀', position_title: '대리' }),
    item('8000002', '이', { org_label: '기관영업부 공공기관팀', position_title: '', role: '영업팀장' })
  ]);
  assert.strictEqual(login.label(login.REMOTE[0]), '기관영업부 공공기관팀 · 대리 (김)');
  assert.strictEqual(login.label(login.REMOTE[1]), '기관영업부 공공기관팀 · (이)');
  assert.ok(login.label(login.REMOTE[1]).indexOf('영업팀장') < 0);
  reset();
});

test('로그인 화면 라벨: 계정 (팀·직위) — 서버 사람도 고르므로 "임시"를 떼었다', function () {
  const html = require('node:fs').readFileSync(require('node:path').join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(html.indexOf('<label>계정 (팀·직위)') > 0);
  assert.ok(html.indexOf('<label>임시 계정 (팀·직위)') < 0);
});

test('묶음 제목: org_unit_cd 의 조직표 이름이 org_label 보다 먼저(고정 계정 묶음과 합쳐진다)', function () {
  reset();
  login.mergeDirectory([item('8100001', '법원', { org_unit_cd: 'T_BIZ_COURT', org_label: '다른 글자' })]);
  assert.strictEqual(login.REMOTE[0].group, '기관사업부 법원팀');
  const gs = login.mergedGroups().filter(function (x) { return x.title === '기관사업부 법원팀'; });
  assert.strictEqual(gs.length, 1);
  assert.ok(gs[0].accounts.some(function (a) { return a.name === '법원'; }));
  reset();
});
