'use strict';
// 안내 띠·[읽는 법] 팝업 공통 부품(NEXT 176, 사용자 12-12 시안 A).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const guide = require('../js/guide.js');

const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

test('bandHtml: 머리 낱말 + 한 줄, 기본 톤은 수식 없음', function () {
  const h = guide.bandHtml({ head: '읽기 전용', text: '업로드·제출은 담당자가 합니다' });
  assert.ok(h.indexOf('<div class="gd-band" role="note">') === 0);
  assert.ok(h.indexOf('<b>읽기 전용</b> — 업로드·제출은 담당자가 합니다') > 0);
  assert.ok(h.indexOf('is-') < 0);
});

test('bandHtml: 글은 이스케이프하고 톤 수식을 붙인다', function () {
  const h = guide.bandHtml({ head: '<x>', text: 'a', tone: 'warn' });
  assert.ok(h.indexOf('&lt;x&gt;') > 0 && h.indexOf('<x>') < 0);
  assert.ok(h.indexOf('gd-band is-warn') > 0);
});

test('bandHtml: 글이 비면 줄표를 뺀다(NEXT 176 2차)', function () {
  const h = guide.bandHtml({ head: 'a', text: '' });
  assert.ok(h.indexOf(' — ') < 0 && h.indexOf('<b>a</b></span>') > 0);
});

test('helpBtn·popHtml: 단추 속성과 팝업 틀', function () {
  const b = guide.helpBtn('pt-help');
  assert.ok(b.indexOf('data-gd-pop="pt-help"') > 0 && b.indexOf('aria-haspopup="dialog"') > 0 && b.indexOf('읽는 법') > 0);
  const p = guide.popHtml('제목', '<p>본문</p>');
  assert.ok(p.indexOf('id="gd-pop"') > 0 && p.indexOf('aria-labelledby="gd-pop-t"') > 0 && p.indexOf('data-gd-close') > 0 && p.indexOf('<p>본문</p>') > 0);
});

test('index.html: guide.js 순서와 .gd- 규칙', function () {
  const d = HTML.indexOf('<script src="js/dlg.js">'), l = HTML.indexOf('<script src="js/logic.js">');
  const g = HTML.indexOf('<script src="js/guide.js">'), p = HTML.indexOf('<script src="js/portal.js">');
  assert.ok(d > 0 && d < l && l < g && g < p);
  assert.ok(/\.gd-band \{/.test(HTML) && /\.gd-foot \{/.test(HTML) && /\.gd-help \{/.test(HTML));
  const rules = HTML.split('\n').filter(function (s) { return /^\s*\.gd-|^\s*#gd-pop/.test(s); });
  assert.ok(rules.length > 0 && rules.every(function (s) { return !/#[0-9a-fA-F]{3,8}\b/.test(s.replace(/#gd-pop/g, '')); }));
});

// ── NEXT 179: 관심 건 '목표 기관 결재 먼저' 팝업 (design-reviewer 12-13 0018_acbf61b5 §5·§6) ──
const SRC = function (f) { return fs.readFileSync(path.join(__dirname, '..', 'js', f), 'utf8'); };
const ENTRIES = ['submit', 'check', 'assign'];
const INTERNAL = /WATCH_GOAL_REQUIRED|WATCH_CASE|\bMINE\b|\bOTHER\b|\bNONE\b|goal_request/;

test('watchGoal: NONE + 요청 가능 — 제목·본문·단추, 입구별 낱말', function () {
  const w = ENTRIES.map(function (e) { return guide.watchGoal('NONE', e, { can: true }); });
  w.forEach(function (c) { assert.strictEqual(c.title, '목표 기관 결재가 먼저 필요합니다'); assert.strictEqual(c.go, '목표 기관 결재 요청'); assert.strictEqual(c.canGo, true); });
  assert.strictEqual(w[0].text, '관심 기관 건은 목표 기관이 된 뒤에 제안 준비완료를 올릴 수 있습니다. 목표 기관 결재를 요청하고, 승인되면 [제안 준비완료]를 다시 누르세요.');
  assert.strictEqual(w[1].text, '관심 기관 건은 목표 기관이 된 뒤에 제출 결재를 요청할 수 있습니다. 목표 기관 결재를 요청하고, 승인되면 [제출 결재 요청]을 다시 누르세요.');
  assert.strictEqual(w[2].text, '관심 기관 건에는 제안서 담당자를 배정할 수 없습니다. 배정하려면 목표 기관 결재를 요청하고, 승인되면 [담당자 추가]를 다시 누르세요.');
});

test('watchGoal: NONE + 요청 불가 — 단추 꺼짐, 권한 없음 문장', function () {
  ENTRIES.forEach(function (e) {
    const c = guide.watchGoal('NONE', e, { can: false });
    assert.strictEqual(c.canGo, false); assert.strictEqual(c.title, '목표 기관 결재가 먼저 필요합니다');
    assert.ok(/이 계정으로는 목표 기관 결재를 올릴 수 없습니다\.$/.test(c.text));
  });
  assert.strictEqual(guide.watchGoal('NONE', 'assign', { can: false }).text, '관심 기관 건에는 제안서 담당자를 배정할 수 없습니다. 이 계정으로는 목표 기관 결재를 올릴 수 없습니다.');
});

test('watchGoal: MINE — 승인 전, 단추 꺼짐, 입구별 다시 누를 단추', function () {
  const s = guide.watchGoal('MINE', 'submit', { can: true }), k = guide.watchGoal('MINE', 'check', {}), a = guide.watchGoal('MINE', 'assign', {});
  [s, k, a].forEach(function (c) { assert.strictEqual(c.title, '목표 기관 결재가 승인 전입니다'); assert.strictEqual(c.canGo, false); });   // can 이 true 여도 꺼짐
  assert.strictEqual(s.text, '이 기관의 목표 기관 결재를 올려 두었고, 아직 승인되지 않았습니다. 승인되면 [제안 준비완료]를 다시 누르세요.');
  assert.ok(k.text.endsWith('승인되면 [제출 결재 요청]을 다시 누르세요.'));
  assert.ok(a.text.endsWith('배정은 승인된 뒤에 할 수 있으니, 그때 [담당자 추가]를 다시 누르세요.'));
});

test('watchGoal: OTHER — "그 결재가 끝나기 전에는 … 수 없습니다"까지, 단추 꺼짐', function () {
  const t = ENTRIES.map(function (e) { return guide.watchGoal('OTHER', e, { can: true }); });
  t.forEach(function (c) { assert.strictEqual(c.title, '다른 목표 기관 결재가 진행 중입니다'); assert.strictEqual(c.canGo, false); });
  assert.strictEqual(t[0].text, '다른 직원이 이 기관의 목표 기관 결재를 올려 진행 중입니다. 그 결재가 끝나기 전에는 제안 준비완료를 올릴 수 없습니다.');
  assert.ok(t[1].text.endsWith('그 결재가 끝나기 전에는 제출 결재를 요청할 수 없습니다.'));
  assert.ok(t[2].text.endsWith('그 결재가 끝나기 전에는 제안서 담당자를 배정할 수 없습니다.'));
});

test('watchGoal: 모르는 상태는 서버 message·can 을 따른다 / DIRECT 단추 글자 / 본문에 내부 코드 없음', function () {
  const u = guide.watchGoal('LATER', 'submit', { can: true, message: '서버 문장' });
  assert.deepStrictEqual([u.title, u.text, u.canGo], ['목표 기관 결재가 먼저 필요합니다', '서버 문장', true]);
  assert.strictEqual(guide.watchGoal('LATER', 'submit', { can: false, message: 'x' }).canGo, false);
  assert.strictEqual(guide.watchGoal('NONE', 'submit', { can: true, mode: 'DIRECT' }).go, '목표에 넣기');
  assert.strictEqual(guide.watchGoal('NONE', 'submit', { can: true, mode: 'DIRECT' }).text, '관심 기관 건은 목표 기관이 된 뒤에 제안 준비완료를 올릴 수 있습니다. 목표 기관에 넣고, [제안 준비완료]를 다시 누르세요.');
  assert.strictEqual(guide.watchGoal('NONE', 'submit', { can: true, mode: 'APPROVAL' }).go, '목표 기관 결재 요청');
  assert.strictEqual(guide.watchGoal('NONE', 'submit', { can: true }).go, '목표 기관 결재 요청', '방식을 모르면 기본 글자');
  ['NONE', 'MINE', 'OTHER'].forEach(function (st) {
    ENTRIES.forEach(function (e) {
      [true, false].forEach(function (can) {
        const c = guide.watchGoal(st, e, { can: can, mode: 'DIRECT' });
        assert.ok(!INTERNAL.test(c.title + c.text + c.go), st + '/' + e + ' 본문에 내부 코드');
      });
    });
  });
});

test('watchGoalHtml: 이름·역할 연결, 꺼진 단추, 이스케이프', function () {
  const on = guide.watchGoalHtml(guide.watchGoal('NONE', 'submit', { can: true })), off = guide.watchGoalHtml(guide.watchGoal('MINE', 'submit', {}));
  assert.ok(on.indexOf('role="dialog"') > 0 && on.indexOf('aria-modal="true"') > 0 && on.indexOf('aria-labelledby="wg-pop-t"') > 0 && on.indexOf('aria-describedby="wg-pop-m"') > 0);
  assert.ok(on.indexOf('id="wg-pop-err" role="alert"') > 0 && on.indexOf('class="wg-m" id="wg-pop-m"') > 0);
  assert.ok(/id="wg-pop-go" data-wg="go">목표 기관 결재 요청</.test(on) && on.indexOf('data-wg="close">닫기<') > 0);
  assert.ok(/id="wg-pop-go" data-wg="go" disabled>/.test(off));
  assert.ok(guide.watchGoalHtml({ title: '<b>', text: '<i>', go: 'g', canGo: true }).indexOf('<i>') < 0);
});

test('watchGoalOf·isWatchGoal: 서버 409 본문(detail 한 겹)과 제안서 확인의 오류 모양을 모두 읽는다', function () {
  const e1 = { status: 409, detail: { code: 'WATCH_GOAL_REQUIRED', message: 'm', goal_request: 'NONE', can_request_goal: true } };
  assert.strictEqual(guide.isWatchGoal(e1), true);
  assert.deepStrictEqual(guide.watchGoalOf(e1), { state: 'NONE', can: true, message: 'm' });
  const e2 = { status: 409, code: 'WATCH_GOAL_REQUIRED', display: 'd', goal_request: 'OTHER', can_request_goal: false };
  assert.strictEqual(guide.isWatchGoal(e2), true);
  assert.deepStrictEqual(guide.watchGoalOf(e2), { state: 'OTHER', can: false, message: 'd' });
  assert.strictEqual(guide.isWatchGoal({ status: 409, detail: { code: 'SUBMIT_PENDING' } }), false);
  assert.strictEqual(guide.isWatchGoal({ status: 403, detail: { code: 'WATCH_GOAL_REQUIRED' } }), false);
});

test('watchGoalOf: e.message(http 409 같은 전송 오류 문구)는 쓰지 않고, 모르는 상태값은 NONE 본문', function () {
  assert.strictEqual(guide.watchGoalOf({ status: 409, message: 'http 409', detail: { goal_request: 'NONE', can_request_goal: true } }).message, '');
  assert.strictEqual(guide.watchGoalOf({ status: 409, message: 'http 409' }).message, '');
  const g = guide.watchGoal('NEW_STATE', 'submit', { can: true, message: '' });
  assert.strictEqual(g.canGo, true);
  assert.deepStrictEqual(g, guide.watchGoal('NONE', 'submit', { can: true, message: '' }));
});

test('prep.openWatchGoalPop(소스): wd 를 다시 넣으므로 let, 못 열면 false → 제출 catch 가 subErrWatchGoal 상태 줄을 쓴다', function () {
  const prep = SRC('prep.js');
  assert.ok(/let wd = e && \(e\.status === 409/.test(prep) && !/const wd = e && \(e\.status === 409/.test(prep));
  assert.ok(/if \(!wd\.state\) return false;/.test(prep));
  assert.ok(/if \(!openWatchGoalPop\('submit', e\)\) \{ S\.sub = sb; sb\.err = pt\.submitErrText\(409, code\); \}/.test(prep));
  const pt = require('../js/preptask.js');
  assert.ok(pt.submitErrText(409, 'WATCH_GOAL_REQUIRED').indexOf('관심 기관 건은 목표 기관이 된 뒤에') === 0);
});

test('proposalaccess 관심 건 배정 상자: #pa-asg-err 에 st.err 를 이스케이프해 넣는다', function () {
  const pa = require('../js/proposalaccess.js');
  const acc = { assign: { enabled: false, reason: 'WATCH_ORIGIN' } };
  const view = { viewer: { goal_request: 'NONE', is_watch_owner: true } };
  const h = pa.assignBoxHtml(acc, { err: '<b>x</b>' }, '', view);
  assert.ok(h.indexOf('id="pa-asg-err" role="alert">&lt;b&gt;x&lt;/b&gt;</p>') > 0);
  assert.ok(pa.assignBoxHtml(acc, null, '', view).indexOf('id="pa-asg-err" role="alert"></p>') > 0);
});

test('index.html: .wg-m 규칙은 새 색 없이 var 만', function () {
  const r = HTML.split('\n').filter(function (s) { return /^\s*\.wg-m \{/.test(s); });
  assert.strictEqual(r.length, 1);
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(r[0]) && /var\(--fg\)/.test(r[0]) && /14px/.test(r[0]) && /1\.6/.test(r[0]));
});

test('입구 3곳(소스): prep 제출 catch·제안서 확인 제출 catch·배정 상자 — 409 는 본문 줄 대신 팝업', function () {
  const prep = SRC('prep.js'), pc = SRC('proposalcheck.js'), pa = SRC('proposalaccess.js');
  // prep: 제출 409 WATCH_GOAL_REQUIRED → openWatchGoalPop('submit'), 단추 되돌아갈 자리 [data-act="sub-go"]
  assert.ok(/code === 'WATCH_GOAL_REQUIRED'\) \{[^}]*openWatchGoalPop\('submit', e\)/.test(prep));
  assert.ok(prep.indexOf("'[data-act=\"sub-go\"]'") > 0 && prep.indexOf("'#pa-asg-open'") > 0 && prep.indexOf("screen: 'prep_detail'") > 0);
  assert.ok(prep.indexOf("watchGoal: function (e) { return openWatchGoalPop('assign', e); }") > 0);
  // 제안서 확인: entry 'check', 되돌아갈 자리 [data-submit], p.error·p.missing 비움, errorText 는 code 를 받는다
  assert.ok(/error\.code === 'WATCH_GOAL_REQUIRED'\) \{[^}]*p\.error = ''; p\.missing = \[\];[^}]*openWatchGoal\(s, p, error\)/.test(pc));
  assert.ok(pc.indexOf("entry: 'check', fallback: '[data-submit]'") > 0 && pc.indexOf("screen: 'proposal_check'") > 0);
  assert.ok(/goal_request: detail\.goal_request, can_request_goal: detail\.can_request_goal/.test(pc));
  // 배정 상자: [+ 담당자 추가]는 viewer 로 먼저 거르고, [배정 요청] 409 는 고르는 창을 닫고 팝업
  assert.ok(/pa\.watchGoalViewer\(s\.detail && s\.detail\.view\)[\s\S]{0,260}env\.watchGoal\(wv\)/.test(pa));
  assert.ok(/e\.status === 409 && code\(e\) === 'WATCH_GOAL_REQUIRED'[\s\S]{0,300}hideDlg\(\);[\s\S]{0,120}env\.watchGoal\(e\)/.test(pa));
});

test('proposalcheck.errorText 경로: 관심 건 코드는 팝업을 못 열 때만 상태 줄 문장(내부 코드 없음)', function () {
  const pc = SRC('proposalcheck.js'), m = /WATCH_GOAL_REQUIRED: '([^']+)'/.exec(pc);
  assert.ok(m && !INTERNAL.test(m[1]) && m[1].indexOf('[제출 결재 요청]을 다시 누르세요') > 0);
});

test('preptask.submitErrText: WATCH_GOAL_REQUIRED 는 팝업을 못 열 때의 상태 줄 문장(본문 줄 아님)', function () {
  const pt = require('../js/preptask.js');
  const t = pt.submitErrText(409, 'WATCH_GOAL_REQUIRED');
  assert.ok(t.indexOf('[제안 준비완료]를 다시 누르세요') > 0 && !INTERNAL.test(t));
  assert.notStrictEqual(t, pt.submitErrText(409, ''));
});

test('prep.bandHtml: 관심 건에서 내가 올린 목표 결재가 진행 중이면 "관심 기관 → 목표 결재 중"', function () {
  const prep = require('../js/prep.js');
  const mine = prep.bandHtml({ origin_cd: 'WATCH', viewer: { goal_request: 'MINE' } });
  assert.ok(mine.indexOf('class="gw-band watch"') > 0 && mine.indexOf('관심 기관<span aria-hidden="true"> → </span><span class="sr-only">에서 </span>목표 결재 중') > 0);
  assert.strictEqual(mine.replace(/<svg[\s\S]*?<\/svg>/, '').replace(/<span class="sr-only">[^<]*<\/span>/g, '').replace(/<[^>]+>/g, ''), '관심 기관 → 목표 결재 중', '눈에 보이는 글자는 사용자 결정 그대로');
  ['NONE', 'OTHER', undefined].forEach(function (g) {
    const h = prep.bandHtml({ origin_cd: 'WATCH', viewer: { goal_request: g } });
    assert.ok(h.indexOf('>관심 기관<') > 0 && h.indexOf('목표 결재 중') < 0);
  });
  assert.ok(prep.bandHtml({ origin_cd: 'GOAL', viewer: { goal_request: 'MINE' } }).indexOf('목표 결재 중') < 0, '목표 건은 그대로');
});

test('dashboard.openGoalAdd: 공용 결재 창 입구 — 허용 화면 밖은 bid_notice, prep_detail·proposal_check 는 실제 값 그대로, 팝업 닫기는 창을 열기 직전, 자료 없이 열면 거절', async function () {
  const dash = require('../js/dashboard.js'), D = SRC('dashboard.js');
  assert.strictEqual(typeof dash.openGoalAdd, 'function');
  assert.ok(D.indexOf("const GB_SCREENS = ['bid_board', 'map_popover', 'bid_notice', 'prep_detail', 'proposal_check'];") > 0);
  assert.ok(D.indexOf("screen: GB_SCREENS.indexOf(env.screen) >= 0 ? env.screen : 'bid_notice'") > 0);   // 서버 TargetUiIds 허용 목록(12-13부터 prep_detail·proposal_check 포함) 밖은 bid_notice
  assert.ok(/o\.beforeOpen\(\);\s*if \(!gbOpenAdd\(null, e2\)\)/.test(D));
  await assert.rejects(function () { return dash.openGoalAdd(null, {}); }, function (e) { return e.userText === ''; });
});

test('proposalaccess: 관심 건 배정 상자·[+ 담당자 추가]가 보인다(안쪽 사람만), 목표 건·바깥 사람은 기존 그대로', function () {
  const pa = require('../js/proposalaccess.js');
  const acc = { assign: { enabled: false, reason: 'WATCH_CASE' } };
  const owner = { viewer: { is_watch_owner: true, goal_request: 'NONE', can_request_goal: true } };
  const box = pa.assignBoxHtml(acc, null, '', owner);
  assert.ok(box.indexOf('id="pa-asg-open"') > 0 && box.indexOf('data-act="pa-add-open"') > 0 && box.indexOf(' disabled') < 0);
  assert.ok(pa.assignBoxHtml(acc, null, '', { viewer: { goal_request: 'NONE' } }).indexOf('pa-asg-open') < 0, '안쪽 사람이 아니면 꺼진 상자');
  assert.ok(pa.assignBoxHtml(acc, null, '').indexOf('pa-asg-open') < 0);
  assert.deepStrictEqual(pa.grantedActs(acc, owner), ['pa-add-open']);
  assert.deepStrictEqual(pa.watchGoalViewer(owner), { goal_request: 'NONE', can_request_goal: true });
  assert.strictEqual(pa.watchGoalViewer({ viewer: { is_watch_owner: true } }), null, '목표 건(goal_request 없음)');
});

test('watchGoalOf: goal_change_mode(409 detail 또는 최상위)를 DIRECT|APPROVAL 로 읽고, 모르는 값·없음은 키를 두지 않는다', function () {
  const e1 = { status: 409, detail: { code: 'WATCH_GOAL_REQUIRED', goal_request: 'NONE', can_request_goal: true, goal_change_mode: 'direct' } };
  assert.strictEqual(guide.watchGoalOf(e1).mode, 'DIRECT');
  assert.strictEqual(guide.watchGoalOf({ status: 409, goal_request: 'NONE', goal_change_mode: 'APPROVAL' }).mode, 'APPROVAL');
  assert.ok(!('mode' in guide.watchGoalOf({ status: 409, detail: { goal_request: 'NONE', goal_change_mode: 'X' } })));
  assert.ok(!('mode' in guide.watchGoalOf({ status: 409, detail: { goal_request: 'NONE' } })));
  assert.strictEqual(guide.modeOf(null), '');
});

test('openWatchGoalFor: 서버 goal_change_mode 를 먼저 쓰고, 없을 때만 dash.goalModeNow()', function () {
  const real = guide.openWatchGoal; let got = null;
  guide.openWatchGoal = function (x) { got = x; return true; };
  try {
    const run = function (wd, now) { got = null; guide.openWatchGoalFor({ entry: 'submit', wd: wd, rec: {}, dash: { goalModeNow: function () { return now; }, openGoalAdd: function () { return Promise.resolve(true); } } }); return got.mode; };
    assert.strictEqual(run({ state: 'NONE', can: true, mode: 'DIRECT' }, 'APPROVAL'), 'DIRECT');
    assert.strictEqual(run({ state: 'NONE', can: true, mode: 'APPROVAL' }, 'DIRECT'), 'APPROVAL');
    assert.strictEqual(run({ state: 'NONE', can: true }, 'DIRECT'), 'DIRECT', '서버 값이 없으면 기존 방식');
    assert.strictEqual(run({ state: 'NONE', can: true, mode: 'bogus' }, 'DIRECT'), 'DIRECT');
    assert.strictEqual(run({ state: 'NONE', can: true }, null), null);
  } finally { guide.openWatchGoal = real; }
});

test('openWatchGoalFor(F5): 팝업을 닫은 뒤 결재 창이 못 열리면 입구 flash 에 WG_OPEN_FAIL, 닫기 전 거절은 팝업 쪽으로 던진다', async function () {
  const real = guide.openWatchGoal; let got = null; const flashes = [];
  guide.openWatchGoal = function (x) { got = x; return true; };
  const open = function (dash) { flashes.length = 0; guide.openWatchGoalFor({ entry: 'submit', wd: { state: 'NONE', can: true }, rec: {}, flash: function (t) { flashes.push(t); }, dash: dash }); };
  const fail = function (t) { return Object.assign(new Error('x'), { userText: t }); };
  try {
    open({ openGoalAdd: function (r, env, opts) { opts.beforeOpen(); return Promise.reject(fail('')); } });
    assert.strictEqual(await got.onGo(), false);
    assert.deepStrictEqual(flashes, [guide.WG_OPEN_FAIL]);
    open({ openGoalAdd: function (r, env, opts) { opts.beforeOpen(); return Promise.reject(fail('서버 문장')); } });
    await got.onGo();
    assert.deepStrictEqual(flashes, ['서버 문장']);
    open({ openGoalAdd: function () { return Promise.reject(fail('서버에 등록되지 않은 기관입니다.')); } });
    await assert.rejects(got.onGo(), function (e) { return e.userText === '서버에 등록되지 않은 기관입니다.'; });
    assert.deepStrictEqual(flashes, [], '팝업이 열려 있으면 flash 가 아니라 팝업 오류 줄');
  } finally { guide.openWatchGoal = real; }
});

test('goal_change_mode 연결(소스): prep.openWatchGoalPop 이 409·viewer 값을 wd.mode 로, proposalcheck 가 오류에 싣고 flash 가 다시 그린다', function () {
  const prep = SRC('prep.js'), pc = SRC('proposalcheck.js');
  assert.ok(/wd\.mode = g\.modeOf\(wd\.mode\) \|\| g\.modeOf\(vw\.goal_change_mode\)/.test(prep));
  assert.ok(/goal_change_mode: detail\.goal_change_mode/.test(pc));
  assert.ok(/flash: function \(text\) \{[^}]*p\.notice = text; paint\(s\);/.test(pc));
});

test('prep 소스: [제안서 작성하기]·start-ask·onStartOk·/start-writing 호출 없음, 사전준비 승인 단계 칸 없음(12-13)', function () {
  const prep = SRC('prep.js'), pt = SRC('preptask.js');
  assert.ok(!/start-ask|start-ok|start-no|onStartOk|startOnlyWritable/.test(prep) && !/start-writing'/.test(prep.replace(/\/\/[^\n]*/g, '')));
  assert.ok(!/제안서 작성하기'/.test(prep) && !/startBtn/.test(pt.replace(/\/\/[^\n]*/g, '')));
  assert.ok(prep.indexOf("label: '사전준비 승인', sub: '영업부장'") < 0);
});
