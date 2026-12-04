// NEXT 140 C4 1차: 기관 상세 팝업의 [목표 기관 추가]·상태 칩 3종·결재 요청 창(시안 B)·공고 전 관심 창.
// 설계: handoff/agents/frontend-dev/2026-12-04_0143_a416ad20.md. 스위치(서버 goal_change_mode)가 꺼지면 팝업 출력이 지금과 글자 그대로 같아야 한다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const logic = require('../js/logic.js');
const dash = require('../js/dashboard.js');
const tc = require('../js/tchange.js');
const read = function (rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8'); };

const TODAY = new Date('2026-11-13T00:00:00');
function plus(days) { return logic.localDateStr(new Date(TODAY.getFullYear(), TODAY.getMonth(), TODAY.getDate() + days)); }
function rec(name, region, days, extra) {
  return Object.assign({ name: name, region: region, type: '지자체', contractEnd: days === null ? null : plus(days), confirmed: true }, extra || {});
}
function G(o) { return Object.assign({ mode: 'APPROVAL', role: '영업팀', goal: false, pend: false, watch: null, before: false, skip: false }, o || {}); }
const IT = dash.itemForRec(rec('창원시청', '11', 40), TODAY);

test('gaState 표: 상태·단계·op', function () {
  assert.strictEqual(tc.gaState(G({ mode: '' })), null);
  assert.strictEqual(tc.gaState(G({ mode: 'X' })), null);
  const a = tc.gaState(G());
  assert.ok(a.kind === 'add' && a.phase === 'after' && a.op === 'ADD');
  assert.strictEqual(tc.gaState(G({ before: true })).op, 'WATCH');
  const t = tc.gaState(G({ watch: { no: 3, rev: 2 } }));
  assert.ok(t.kind === 'add' && t.op === 'TO_GOAL' && t.watch.no === 3 && t.watch.rev === 2);
  assert.strictEqual(tc.gaState(G({ before: true, watch: { no: 3, rev: 2 } })).kind, 'watch');
  assert.strictEqual(tc.gaState(G({ goal: true, pend: true })).kind, 'goal');
  assert.strictEqual(tc.gaState(G({ pend: true })).kind, 'pend');
  assert.strictEqual(tc.gaState(G({ watch: { no: 1, rev: 1, pend: true } })).kind, 'pend');
});

test('gaMode: 서버 goal_change_mode만 따른다(없음·false·can_edit 아님이면 빈 값)', function () {
  assert.strictEqual(tc.gaMode({}), '');
  assert.strictEqual(tc.gaMode({ can_edit: true, goal_change_mode: false }), '');
  assert.strictEqual(tc.gaMode({ can_edit: false, goal_change_mode: 'APPROVAL' }), '');
  assert.strictEqual(tc.gaMode({ can_edit: true, goal_change_mode: 'APPROVAL' }), 'APPROVAL');
  assert.strictEqual(tc.gaMode({ can_edit: true, goal_change_mode: 'DIRECT' }), 'DIRECT');
  assert.strictEqual(tc.gaMode(null), '');
});

test('gaWho·gaWhy: 직함은 내 역할로, 공고 전·후 문구', function () {
  assert.strictEqual(tc.gaWho('영업팀', '박정훈 · 시연 자동 승인(결재자 미승인)').said, '박정훈 팀장');
  assert.strictEqual(tc.gaWho('영업팀장', '김부장').said, '김부장 부장');
  assert.strictEqual(tc.gaWho('영업팀', null).said, '영업팀장');
  assert.strictEqual(tc.gaWho('영업팀장', null).label, '영업부장');
  assert.ok(tc.gaWhy(tc.gaState(G()), '영업팀').indexOf('영업팀장 결재를 거쳐 목표 기관이 됩니다.') > 0);
  assert.ok(tc.gaWhy(tc.gaState(G({ role: '영업팀장' })), '영업팀장').indexOf('영업부장 결재를 거쳐') > 0);
  assert.ok(tc.gaWhy(tc.gaState(G({ mode: 'DIRECT' })), '영업부장').indexOf('바로 목표 기관이 됩니다(결재 없음).') > 0);
  const w = tc.gaWhy(tc.gaState(G({ before: true })), '영업팀');
  assert.ok(w.indexOf('내 관심 기관(♥)으로 넣습니다. 현황판 통계에는 들어가지 않습니다.') > 0 && w.indexOf('사전준비') < 0);
  const prev = tc.GA_WATCH_PREP;
  try {
    tc.GA_WATCH_PREP = true;
    assert.ok(tc.gaWhy(tc.gaState(G({ before: true })), '영업팀').indexOf('제안 사전준비를 할 수 있고') > 0);
  } finally { tc.GA_WATCH_PREP = prev; }
  assert.strictEqual(tc.GA_WATCH_PREP, false);
});

test('gaMainHtml: 단추·칩 3종, 이름 esc', function () {
  const add = tc.gaMainHtml(tc.gaState(G()), { name: '창원시청' });
  assert.ok(add.indexOf('id="db-ga"') > 0 && add.indexOf('aria-label="창원시청 목표 기관 추가"') > 0 && add.indexOf('aria-haspopup="dialog"') > 0);
  assert.ok(tc.gaMainHtml(tc.gaState(G({ mode: 'DIRECT' })), { name: 'A' }).indexOf('aria-haspopup') < 0);   // 부장 + 공고 후는 창 없이 바로
  assert.ok(tc.gaMainHtml(tc.gaState(G({ mode: 'DIRECT', before: true })), { name: 'A' }).indexOf('aria-haspopup="dialog"') > 0);
  const pend = tc.gaMainHtml(tc.gaState(G({ pend: true })));
  assert.ok(pend.indexOf('class="hb-pend"') > 0 && pend.indexOf('목표 기관 결재 대기') > 0);
  const wt = tc.gaMainHtml(tc.gaState(G({ before: true, watch: { no: 1, rev: 1 } })));
  assert.ok(wt.indexOf('class="db-watchchip"') > 0 && wt.indexOf('내 관심 기관') > 0 && wt.indexOf('<button') < 0);
  assert.ok(tc.gaMainHtml(tc.gaState(G({ goal: true }))).indexOf('class="db-goalchip"') > 0);
  assert.strictEqual(tc.gaMainHtml(null), '');
  const x = tc.gaMainHtml(tc.gaState(G()), { name: '<b>x</b>' });
  assert.ok(x.indexOf('<b>x</b>') < 0 && x.indexOf('&lt;b&gt;') > 0);
});

test('gaBody: 요청 본문', function () {
  const add = tc.gaBody({ id: 'I1', op: 'ADD', year: 2026, mode: 'APPROVAL', reason: '  사유  ' });
  assert.deepStrictEqual(add, { items: [{ institution_id: 'I1', op_cd: 'ADD', target_year: 2026 }], reason: '사유' });
  const to = tc.gaBody({ id: 'I1', op: 'TO_GOAL', year: 2026, watch: { no: 3, rev: 2 }, mode: 'APPROVAL', reason: 'r' });
  assert.ok(to.items[0].target_no === 3 && to.items[0].base_rev_no === 2);
  const sk = tc.gaBody({ id: 'I1', op: 'ADD', year: 2026, mode: 'APPROVAL', reason: '', skip: true });
  assert.ok(sk.skip_approval === true && !('reason' in sk));
  const dr = tc.gaBody({ id: 'I1', op: 'ADD', year: 2026, mode: 'DIRECT', reason: 'x', skip: true });
  assert.ok(!('reason' in dr) && !('skip_approval' in dr));
});

test('gaReasonError', function () {
  assert.strictEqual(tc.gaReasonError('', false), '사유를 적으세요.');
  assert.strictEqual(tc.gaReasonError('   ', false), '사유를 적으세요.');
  assert.strictEqual(tc.gaReasonError('', true), '');
  assert.strictEqual(tc.gaReasonError('가'.repeat(201), false), '사유는 200자 이내로 적으세요.');
  assert.strictEqual(tc.gaReasonError('가'.repeat(200), false), '');
});

test('gaOutcome: AUTO·APPROVAL·DIRECT·실패', function () {
  const auto = tc.gaOutcome({ status: 201, body: { mode: 'AUTO', request: { steps: [{ approver_name: '박정훈 · 시연 자동 승인(결재자 미승인)' }] } } }, { name: '창원시청', role: '영업팀' });
  assert.ok(auto.ok && auto.res === 'AUTO' && auto.msg === '창원시청을 목표 기관에 넣었습니다. 결재: 박정훈 팀장 · 시연 자동 승인(결재자 미승인)');
  const ap = tc.gaOutcome({ status: 201, body: { mode: 'APPROVAL', request: { steps: [{ approver_name: '박정훈' }] } } }, { name: '창원시청', role: '영업팀' });
  assert.ok(ap.res === 'APPROVAL' && ap.msg.indexOf('박정훈 팀장이 승인하면 목표 기관이 됩니다.') > 0);
  assert.ok(tc.gaOutcome({ status: 201, body: { mode: 'APPROVAL' } }, { name: 'A', role: '영업팀' }).msg.indexOf('영업팀장이 승인하면') > 0);
  assert.ok(tc.gaOutcome({ status: 201, body: { mode: 'APPROVAL' } }, { name: 'A', role: '영업팀장' }).msg.indexOf('영업부장이 승인하면') > 0);
  assert.ok(tc.gaOutcome({ status: 200, body: { mode: 'DIRECT' } }, { name: '창원시청', role: '영업부장' }).msg.indexOf('영업부장 권한이라 결재 없이') > 0);
  const unk = tc.gaOutcome({ status: 200, body: { mode: 'ZZZ' } }, { name: 'A' });
  assert.ok(unk.ok === false && unk.refresh === true);
  const dup = tc.gaOutcome({ status: 409, body: { detail: { code: 'DUP_TARGET', message: '이미 올해 목표 기관입니다.' } } }, { name: 'A' });
  assert.ok(dup.ok === false && dup.msg === '이미 올해 목표 기관입니다.' && dup.refresh === true);
  const en = tc.gaOutcome({ status: 403, body: { detail: { code: 'X', message: 'Forbidden' } } }, { name: 'A' });
  assert.strictEqual(en.msg, tc.GA_FAIL[403]);
  assert.strictEqual(tc.gaOutcome({ status: 0, body: null }, { name: 'A' }).msg, tc.GA_FAIL[0]);
  assert.strictEqual(tc.gaOutcome({ status: 400, body: { detail: { code: 'APPROVER_NOT_RESOLVED', message: '결재자를 찾을 수 없습니다.' } } }, { name: 'A' }).msg, '결재자를 찾을 수 없습니다.');
});

test('gaWatchOutcome', function () {
  const o = tc.gaWatchOutcome({ status: 201, body: {} }, { name: '김해시청' });
  assert.ok(o.ok && o.msg === '김해시청을 내 관심 기관(♥)에 넣었습니다. 목표 기관은 아닙니다.');
  assert.strictEqual(tc.gaWatchOutcome({ status: 409, body: null }, { name: 'A' }).refresh, true);
});

test('창 마크업: 결재 요청 창·공고 전 관심 창', function () {
  const a = tc.gaDialogHtml({ name: '창원시청', skip: false, role: '영업팀' });
  assert.ok(a.indexOf('ga-skip') < 0 && a.indexOf('role="dialog" aria-modal="true"') > 0);
  assert.ok(/<textarea id="ga-r"[^>]*maxlength="200"[^>]*required/.test(a));
  const b = tc.gaDialogHtml({ name: '창원시청', skip: true, role: '영업팀' });
  assert.ok(b.indexOf('id="ga-skip"') > 0 && b.indexOf('aria-describedby="ga-h"') > 0 && b.indexOf('id="ga-w" aria-live="polite"') > 0);
  assert.ok(tc.gaDialogHtml({ name: '<i>x</i>', place: '<u>p</u>' }).indexOf('<i>x</i>') < 0);
  const w = tc.gaWatchDialogHtml({ name: '김해시청' });
  assert.ok(w.indexOf('id="gw-cancel"') > 0 && w.indexOf('id="gw-cancel"') < w.indexOf('id="gw-go"') && w.indexOf('<textarea') < 0 && w.indexOf('type="checkbox"') < 0);
  assert.strictEqual((w.match(/<li>/g) || []).length, 1);
  assert.ok(w.indexOf('id="gw-d"') > 0 && w.indexOf('김해시청은 목표 기관 대신 내 관심 기관(♥)으로 넣습니다.') > 0);
});

test('gaParts·actHtml·actParts·popupHtml·paneHtml: c.tg 없음·스위치 꺼짐이면 기존과 같은 출력', function () {
  const base = { act: 'confirm', role: '영업팀', today: TODAY, nameId: 'dm-name', goal: false };
  ['confirm', 'later', 'closed', 'past', 'nobid', 'delayed', 'none', 'open', 'wait', 'unavailable', 'noconfirm', 'opencheck'].forEach(function (act) {
    const c = Object.assign({}, base, { act: act });
    const off = Object.assign({}, c, { tg: G({ mode: '' }) });          // 서버 스위치 꺼짐(모드 빈 값)
    assert.deepStrictEqual(dash.popupHtml(IT, off), dash.popupHtml(IT, c), act);
    assert.strictEqual(dash.paneHtml(IT, off), dash.paneHtml(IT, c), act);
    assert.strictEqual(dash.gaParts(IT, c), null);
    assert.strictEqual(dash.gaParts(IT, off), null);
  });
  assert.strictEqual(dash.gaParts(IT, Object.assign({}, base, { tg: null })), null);
});

test('gaParts·popupHtml: 켜졌을 때 머리 줄 단추·칩·안내', function () {
  const base = { act: 'confirm', role: '영업팀', today: TODAY, nameId: 'dm-name', goal: false };
  const a = dash.popupHtml(IT, Object.assign({}, base, { tg: G() }));
  assert.ok(a.bar.indexOf('id="db-ga"') > 0 && a.bar.indexOf('id="db-ga"') < a.bar.indexOf('class="dm-sep"') && a.bar.indexOf('id="db-board"') < 0);
  assert.ok(a.note.indexOf('입찰 공고가 난 기관입니다.') > 0);
  assert.strictEqual(dash.gaParts(IT, Object.assign({}, base, { board: true, tg: G() })), null);           // 현황판은 건드리지 않는다
  ['wait', 'open', 'opencheck', 'unavailable', 'noconfirm'].forEach(function (act) {
    assert.strictEqual(dash.gaParts(IT, Object.assign({}, base, { act: act, tg: G() })), null, act);
  });
  assert.strictEqual(dash.gaParts(IT, Object.assign({}, base, { act: 'closed', tg: G() })).why, dash.CONFIRM_WHY.closed);
  const laterWhy = dash.CONFIRM_WHY.later;
  const lt = dash.gaParts(IT, Object.assign({}, base, { act: 'later', tg: G({ before: true }) }));
  assert.ok(lt.why.indexOf('내 관심 기관(♥)으로 넣습니다') > 0 && lt.why !== laterWhy);
  assert.strictEqual(dash.CONFIRM_WHY.later, laterWhy);
  assert.strictEqual(dash.gaParts(IT, Object.assign({}, base, { act: 'confirm', tg: G({ goal: true }) })), null);   // 칩 + [제안 준비 시작] 유지
  const gn = dash.gaParts(IT, Object.assign({}, base, { act: 'none', tg: G({ goal: true }) }));
  assert.ok(gn.main.indexOf('db-goalchip') > 0 && gn.why === '');
  const pd = dash.popupHtml(IT, Object.assign({}, base, { tg: G({ pend: true }) }));
  assert.ok(pd.bar.indexOf('hb-pend') > 0 && pd.note.indexOf('결재가 끝날 때까지') > 0);
  const wt = dash.popupHtml(IT, Object.assign({}, base, { act: 'later', tg: G({ before: true, watch: { no: 1, rev: 1 } }) }));
  assert.ok(wt.bar.indexOf('db-watchchip') > 0 && wt.bar.indexOf('id="db-ga"') < 0);
  const ph = dash.paneHtml(IT, Object.assign({}, base, { tg: G() }));
  assert.ok(ph.indexOf('<div class="db-act"><div class="db-act-row"><button type="button" class="db-next" id="db-ga"') > 0 && ph.indexOf('입찰 현황판에서 열기') < 0);
});

test('소스 고정: dashboard.js·tchange.js·index.html', function () {
  const d = read('js/dashboard.js'), t = read('js/tchange.js'), h = read('index.html');
  assert.strictEqual((d.match(/case 'db-ga'/g) || []).length, 1);   // 기관 상세 팝업(dmClick) 1곳 — 입찰 공고 현황 상세 칸은 이번에 안 붙인다
  assert.ok(d.indexOf("tg: m.noConfirm || m.readOnly ? null : gaCtx(m.rec)") > 0);
  assert.ok(/dash\.setGoals = function[\s\S]*?gaSet\(data, y\);/.test(d) && /dash\.clearGoals = function \(\)[^\n]*gaClear\(\);/.test(d));
  assert.ok(d.indexOf('dash.loadTargets().then(function () { if (dm.cur === m) dmRender(); });') > 0);
  assert.ok(d.indexOf('restoreFallback') > 0);
  assert.ok(/function gaCtx\(rec\) \{\s*if \(gaSt\.st !== 'ok' \|\| !gaSt\.mode \|\|/.test(d));   // 스위치 꺼짐(mode 빈 값)이면 null
  assert.ok(d.indexOf('tg: gaCtx(it.rec)') < 0);                     // 상세 칸(renderPane)은 이번 범위 밖
  assert.ok(d.indexOf('dash.loadGoals().then(function () {   // 올해 목표 기관을 받으면') > 0);   // mount 쪽은 loadGoals 그대로
  assert.ok(!/[^.\w]confirm\(/.test(d.slice(d.indexOf('C4 [목표 기관 추가](NEXT 140'), d.indexOf('dash.openBoard = function'))));
  assert.ok(t.indexOf('submit_target_change_skip') > 0);
  const java = path.join(ROOT, '..', 'kgi-ggreport-web');
  const find = function (dir) {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const p = path.join(dir, e.name);
      if (e.isDirectory()) { if (e.name === 'target' || e.name === 'node_modules') continue; const r = find(p); if (r) return r; }
      else if (e.name === 'TargetUiIds.java') return p;
    }
    return null;
  };
  const jp = fs.existsSync(java) ? find(java) : null;
  if (jp) assert.ok(fs.readFileSync(jp, 'utf8').indexOf('submit_target_change_skip') > 0);
  const a = h.indexOf('/* C4 [목표 기관 추가](NEXT 140, 시안 B)'), b = h.indexOf('#gw-d { margin:0; }', a);
  assert.ok(a > 0 && b > a);
  const css = h.slice(a, b);
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(css) && !/--[\w-]+\s*:/.test(css) && css.indexOf('box-shadow') < 0);
  (css.match(/font-size:\s*(\d+)px/g) || []).forEach(function (s) { assert.ok(Number(/(\d+)/.exec(s)[1]) >= 14, s); });
});
