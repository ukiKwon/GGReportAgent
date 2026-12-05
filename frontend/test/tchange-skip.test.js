'use strict';
// NEXT 140 — 시연 '결재 건너뛰기'(C4 1차). 서버 신호 approval_skip_available === true(불리언)일 때만 체크 칸, 요청 본문 키는 skip_approval.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const tc = require('../js/tchange.js');
const K = fs.readFileSync(path.join(__dirname, '..', 'js', 'kbboard.js'), 'utf8');
const AP = { can_edit: true, goal_change_mode: 'APPROVAL' };
const add = function (id) { return tc.addItem(1, { id: id || 'A', name: '가구청', regionName: '서울', year: 2027, tag: 'RETAIN' }); };
const watch = function () { const it = tc.newItem(2, { id: 'W', kind: 'WATCH', name: '나구청', regionName: '서울', moveYear: 2027 }); return it; };
const cancel = function () { const it = tc.newItem(3, { id: 'C', kind: 'GOAL', name: '다구청', regionName: '서울', targetNo: 1, revNo: 2, year: 2026, tagCd: 'RETAIN' }); tc.setOp(it, 'CANCEL'); it.cancelCd = 'X'; return it; };

test('skipAvail: true(불리언)+결재 모드만 true, 키 없음·false·문자열·다른 모드·null은 false', function () {
  assert.strictEqual(tc.skipAvail(Object.assign({ approval_skip_available: true }, AP)), true);
  assert.strictEqual(tc.skipAvail(AP), false);
  assert.strictEqual(tc.skipAvail(Object.assign({ approval_skip_available: false }, AP)), false);
  assert.strictEqual(tc.skipAvail(Object.assign({ approval_skip_available: 'true' }, AP)), false);
  assert.strictEqual(tc.skipAvail(Object.assign({ approval_skip_available: true }, { can_edit: true, goal_change_mode: 'DIRECT' })), false);
  assert.strictEqual(tc.skipAvail(null), false);
});

test('dialogHtml: skipAvail 일 때만 체크 칸(#tc-skip), 아니면 DOM에 없다 / 체크하면 경고·사유 선택', function () {
  const base = { mode: 'APPROVAL', items: [add()], reason: '', role: '영업팀' };
  const off = tc.dialogHtml(base, {}), absent = tc.dialogHtml(Object.assign({ skipAvail: false }, base), {});
  assert.ok(off.indexOf('tc-skip') < 0 && absent.indexOf('tc-skip') < 0 && off.indexOf('결재 건너뛰기') < 0);
  const on = tc.dialogHtml(Object.assign({ skipAvail: true }, base), {});
  assert.ok(on.indexOf('id="tc-skip"') > 0 && on.indexOf('type="checkbox"') > 0 && on.indexOf(tc.SKIP_LABEL) > 0 && on.indexOf('>결재 요청</button>') > 0);
  assert.ok(on.indexOf('id="tc-skipbox"') > on.indexOf('id="tc-items"'));   // 하단
  assert.ok(on.indexOf('(필수)') > 0 && on.indexOf('(선택)') < 0);
  const chk = tc.dialogHtml(Object.assign({ skipAvail: true, skip: true }, base), {});
  assert.ok(chk.indexOf(' checked') > 0 && chk.indexOf('(선택)') > 0 && chk.indexOf(tc.SKIP_WARN_B) > 0);
  assert.ok(tc.dialogHtml({ mode: 'DIRECT', items: [add()], skipAvail: true }, {}).indexOf('tc-skip') < 0);   // 바로 반영 모드엔 없다
});

test('validate: skip 이면 사유 비어도 통과, 아니면 사유 필수 / 사유가 길면 skip 이어도 오류', function () {
  const it = [add(), watch()];
  assert.strictEqual(tc.validate(it, { mode: 'APPROVAL', reason: '', skip: true }).ok, true);
  const n = tc.validate(it, { mode: 'APPROVAL', reason: '' });
  assert.deepStrictEqual([n.ok, n.reason], [false, '사유를 적으세요.']);
  assert.strictEqual(tc.validate(it, { mode: 'APPROVAL', reason: new Array(tc.REASON_MAX + 2).join('가'), skip: true }).ok, false);
});

test('validate: skip 은 ADD·TO_GOAL 밖의 동작(CANCEL 등)이 있으면 거절', function () {
  const v = tc.validate([add(), cancel()], { mode: 'APPROVAL', reason: '', skip: true });
  assert.deepStrictEqual([v.ok, v.top], [false, tc.SKIP_OPS_MSG]);
  assert.strictEqual(tc.validate([cancel()], { mode: 'APPROVAL', reason: '사유', skip: false }).ok, true);
});

test('buildBody: skip 이면 skip_approval:true, 사유 비면 reason 생략 / 아니면 키 없음', function () {
  const b = tc.buildBody([add(), watch()], { mode: 'APPROVAL', reason: '', skip: true });
  assert.strictEqual(b.skip_approval, true);
  assert.ok(!('reason' in b));
  assert.deepStrictEqual(b.items.map(function (x) { return x.op_cd; }), ['ADD', 'TO_GOAL']);
  assert.strictEqual(tc.buildBody([add()], { mode: 'APPROVAL', reason: '쓴 사유', skip: true }).reason, '쓴 사유');
  const n = tc.buildBody([add()], { mode: 'APPROVAL', reason: '사유' });
  assert.ok(!('skip_approval' in n) && n.reason === '사유');
  assert.ok(!('skip_approval' in tc.buildBody([add()], { mode: 'DIRECT', reason: '', skip: true })));
});

test('errorOf: 403 APPROVAL_SKIP_OFF → skipOff 안내(문구 없으면 SKIP_OFF_MSG)', function () {
  const e = tc.errorOf({ status: 403, body: { detail: { code: 'APPROVAL_SKIP_OFF' } } }, [add()]);
  assert.deepStrictEqual([e.skipOff, e.top], [true, tc.SKIP_OFF_MSG]);
});

test('kbboard 와이어링: 서버 신호(tc.skipAvail)로만 체크 칸을 열고 skip 값을 buildBody·validate 에 싣는다', function () {
  assert.ok(K.indexOf('tc.skipAvail(gs.data)') > 0 && K.indexOf('tc.buildBody(d.items, so)') > 0 && K.indexOf("t.id === 'tc-skip'") > 0);
  assert.ok(K.indexOf('e.skipOff') > 0);
  assert.strictEqual(tc.BTN.skip, 'submit_target_change_skip');   // 서버 TargetUiIds.BTN_SKIP 과 철자 동일
  assert.ok(K.indexOf('tc.BTN.skip') > 0);
  const j = path.join(__dirname, '..', '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'TargetUiIds.java');
  if (fs.existsSync(j)) assert.ok(fs.readFileSync(j, 'utf8').indexOf('"submit_target_change_skip"') > 0);
});

test('resultOf: AUTO 는 시연 자동 승인 문구, 건수는 applied 우선', function () {
  const r = tc.resultOf({ mode: 'AUTO', applied: 2 }, 5, 'approval');
  assert.deepStrictEqual([r.mode, r.n], ['AUTO', 2]);
  assert.ok(r.text.indexOf('시연 자동 승인') > 0 && r.text.indexOf('2곳') > 0 && r.text.indexOf('—') < 0);
});

test('errorOf: APPROVAL_SKIP_OPS(400, item_no) → 항목 오류에 서버 문구, APPROVAL_SKIP_OFF(403) → 서버 문구 우선', function () {
  const a = tc.errorOf({ status: 400, body: { detail: { code: 'APPROVAL_SKIP_OPS', item_no: 1, message: '서버가 준 문구입니다.' } } }, [add()]);
  assert.strictEqual(a.kind, 'item');
  assert.strictEqual(a.item.msg, '서버가 준 문구입니다.');
  const b = tc.errorOf({ status: 403, body: { detail: { code: 'APPROVAL_SKIP_OFF', message: '서버 꺼짐 문구' } } }, [add()]);
  assert.deepStrictEqual([b.skipOff, b.top], [true, '서버 꺼짐 문구']);
});

test('skipAvail: can_edit:false(수정 권한 없음)면 서버 신호가 true 여도 false', function () {
  assert.strictEqual(tc.skipAvail({ approval_skip_available: true, can_edit: false, goal_change_mode: 'APPROVAL' }), false);
});

test('validate/buildBody: 빈 사유+skip 통과·reason 키 없음, CANCEL 있거나 op 없으면 SKIP_OPS_MSG', function () {
  const ok = tc.validate([add()], { mode: 'APPROVAL', reason: '', skip: true });
  assert.strictEqual(ok.ok, true);
  assert.ok(!('reason' in tc.buildBody([add()], { mode: 'APPROVAL', reason: '', skip: true })));
  const c = tc.validate([cancel()], { mode: 'APPROVAL', reason: '', skip: true });
  assert.deepStrictEqual([c.ok, c.top], [false, tc.SKIP_OPS_MSG]);
  const noOp = tc.newItem(4, { id: 'N', kind: 'GOAL', name: '라구청', regionName: '서울', targetNo: 1, revNo: 2, year: 2026, tagCd: 'RETAIN' });
  const n = tc.validate([noOp], { mode: 'APPROVAL', reason: '', skip: true });
  assert.deepStrictEqual([n.ok, n.top], [false, tc.SKIP_OPS_MSG]);
});

test('dialogHtml skip:true → 주의 상자(warn)·aria-live·켜진 체크 라벨 / 일괄 창(bulkDialogHtml)엔 체크 칸 없음', function () {
  const on = tc.dialogHtml({ mode: 'APPROVAL', items: [add()], reason: '', role: '영업팀', skipAvail: true, skip: true }, {});
  assert.ok(on.indexOf('class="tc-skiph warn"') > 0 && on.indexOf('aria-live="polite"') > 0 && on.indexOf('class="tc-skipb on"') > 0);
  assert.ok(on.indexOf('tc-ropt') > 0 && on.indexOf('class="tc-opt') < 0);
  const b = tc.bulkDialogHtml({ kind: 'towatch', mode: 'APPROVAL', role: '영업팀', name: '하남시', n: 1, total: 1, pall: true, pn: 1, pname: '하남시', pq: 'q', pgo: false });
  assert.ok(b.indexOf('tc-skipbox') < 0 && b.indexOf('id="tc-skip"') < 0 && b.indexOf('tc-skipb') < 0);   // 'tc-skipnote'(제외 줄 수 문구)와 구별
});

test('CSS: 체크 칸 규칙은 #tc-dlg 범위, 새 색 hex 없음', function () {
  const H = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8').split('\n').filter(function (l) { return /\.tc-(skip|skipb|skiph|ropt)\b/.test(l); });
  assert.ok(H.length >= 7 && H.every(function (l) { return l.indexOf('#tc-dlg ') >= 0 && !/#[0-9a-fA-F]{3,6}\b/.test(l.replace(/#tc-dlg/g, '')); }));
});
