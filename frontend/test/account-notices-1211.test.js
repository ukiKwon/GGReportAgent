// 계정 전환·로그아웃 때 이전 계정의 안내 줄 비우기(시나리오 ⑪). app.js는 IIFE라 해당 구간을 잘라 가짜 DOM으로 돌린다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const read = function (f) { return fs.readFileSync(path.join(__dirname, '..', f), 'utf8'); };
const APP = read('js/app.js');
const HTML = read('index.html');

const START = APP.indexOf('const ACCOUNT_NOTICE_IDS');
const END = APP.indexOf('// 프로필이 바뀌면 그 값을 쓰는 화면들을 따라 갱신한다.');
const BLOCK = APP.slice(START, END);
const IDS = (BLOCK.slice(0, BLOCK.indexOf('];')).match(/'[a-z-]+'/g) || []).map(function (s) { return s.slice(1, -1); });

function setup() {
  const nodes = {};
  IDS.forEach(function (id) {
    const cls = new Set(id === 'tab-notice' ? ['show'] : []);
    nodes[id] = { textContent: '', classList: { remove: function (c) { cls.delete(c); }, contains: function (c) { return cls.has(c); } } };
  });
  const who = { session: null, profile: { name: '', team: '' } };
  const root = { store: { loadSession: function () { return who.session; }, loadProfile: function () { return who.profile; } } };
  const doc = { getElementById: function (id) { return nodes[id] || null; } };
  const app = new Function('root', 'document', 'noticeTimer', 'clearTimeout', 'const app = {};\n' + BLOCK + '\nreturn app;')(root, doc, null, function () {});
  const login = function (emp, team) { who.session = emp ? { emp: emp } : null; who.profile = { name: emp, team: team }; };
  return { app: app, nodes: nodes, login: login };
}
function fill(nodes) { IDS.forEach(function (id) { nodes[id].textContent = '지금 계정(전산팀장)으로는 볼 수 없습니다.'; }); }

test('로그아웃하면 이전 계정의 안내 줄이 모두 빈다', function () {
  const s = setup();
  s.login('A001', '전산팀장');
  s.app.clearAccountNotices();
  fill(s.nodes);
  s.login('', '');
  s.app.clearAccountNotices();
  IDS.forEach(function (id) { assert.strictEqual(s.nodes[id].textContent, '', id); });
  assert.strictEqual(s.nodes['tab-notice'].classList.contains('show'), false);
});

test('AI 띠(.gd-band)는 계정이 바뀌면 안쪽 .gd-t 를 남기고 글만 비운 채 숨긴다', function () {
  const s = setup();
  const gt = { textContent: '경고 글' };
  const band = s.nodes['ar-aiband'];
  band.hidden = false;
  band.textContent = '<span class="gd-t">';
  band.classList = { contains: function (c) { return c === 'gd-band'; }, remove: function () {} };
  band.querySelector = function (q) { return q === '.gd-t' ? gt : null; };
  s.login('A001', '전산팀장');
  s.app.clearAccountNotices();
  band.hidden = false; gt.textContent = '경고 글'; band.textContent = 'KEEP';
  s.login('B002', '영업팀장');
  s.app.clearAccountNotices();
  assert.strictEqual(gt.textContent, '');
  assert.strictEqual(band.hidden, true);
  assert.strictEqual(band.textContent, 'KEEP', '띠 자체의 textContent 로 자식을 지우지 않는다');
});

test('다른 계정으로 바꾸면 비우고, 같은 계정의 갱신에는 그대로 둔다', function () {
  const s = setup();
  s.login('A001', '전산팀장');
  s.app.clearAccountNotices();
  fill(s.nodes);
  s.app.clearAccountNotices();
  assert.notStrictEqual(s.nodes['pp-gate'].textContent, '');
  s.login('B002', '영업팀장');
  s.app.clearAccountNotices();
  assert.strictEqual(s.nodes['pp-gate'].textContent, '');
  assert.strictEqual(s.nodes['tm-gate'].textContent, '');
});

test('onProfileChanged는 각 화면 onProfileChange보다 먼저 한 번 비우고, 로그아웃은 onProfileChanged를 지난다', function () {
  const body = APP.slice(APP.indexOf('app.onProfileChanged = function'), APP.indexOf('app.loadAccountSwitcher = function'));
  const at = body.indexOf('app.clearAccountNotices();');
  assert.ok(at > 0 && at < body.indexOf('onProfileChange();'));
  const out = APP.slice(APP.indexOf('app.logout = function'), APP.indexOf('app.loadMyOrg = function'));
  assert.ok(out.indexOf('app.onProfileChanged();') > 0);
});

test('index.html의 id 있는 안내 줄(role=status·alert, aria-live)은 비울 목록에 있거나 예외다', function () {
  // 예외: 로그인 문구(showLogin이 정한다)·로그인 슬라이드·고정 문구(hidden으로만 여닫는다)
  // src-toast: 출처 주소 복사 알림. 몇 초 뒤 srcmark가 스스로 비우는 계정 무관 문구라 로그아웃 때 비울 필요 없다
  const skip = ['login-msg', 'lg-slides', 'more-empty', 'src-toast'];
  const tags = HTML.match(/<[a-z]+\b[^<>]*(?:role="(?:status|alert)"|aria-live=)[^<>]*>/g) || [];
  assert.ok(tags.length > 10);
  tags.forEach(function (tag) {
    const m = /\sid="([^"]+)"/.exec(tag);
    if (m && skip.indexOf(m[1]) < 0) assert.ok(IDS.indexOf(m[1]) >= 0, m[1] + ' 이(가) ACCOUNT_NOTICE_IDS에 없다');
  });
  IDS.forEach(function (id) { assert.ok(HTML.indexOf('id="' + id + '"') >= 0, id); });
});
