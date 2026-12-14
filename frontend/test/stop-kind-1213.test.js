'use strict';
// 중단 단추 종류(서버 viewer.stop_kind, 사용자 12-13 Q1~Q3) — 종류별 단추 이름·비활성 이유·확인 창·요청 본문·끝난 건 '협약 무산'.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const prep = require('../js/prep.js');
const kbb = require('../js/kbboard.js');
const results = require('../js/results.js');

const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');

const STOPT = { PREP_STOP: '제안 준비 중단', SUBMIT_END: '제안 종료', WON_UNSIGNED: '협약 무산 처리', LOST_END: '탈락 건 종료' };

function head(kind, blocked, state) {
  return prep.headActionHtml({ state_cd: state || 'IN_PROGRESS', viewer: { stop_kind: kind, cancel_blocked_reason: blocked || null, can_cancel: !blocked } }, '영업팀');
}

test('1 머리 단추 이름: 종류별로 다르고 붉은 배경 클래스를 유지한다', function () {
  [['PREP_STOP', '제안 준비 중단…'], ['SUBMIT_END', '제안 종료…'], ['WON_UNSIGNED', '협약 무산 처리…'], ['LOST_END', '탈락 건 종료…']].forEach(function (x) {
    const h = head(x[0]);
    assert.ok(h.indexOf('data-act="abort-open" class="pp-abort-btn">' + x[1] + '</button>') > 0, x[0]);
    assert.ok(h.indexOf(' disabled') < 0 && h.indexOf('pp-why-abort') < 0);
  });
});

test('2 NONE·알 수 없는 값·권한 없음은 단추가 없다(승인 중 옛 꺼진 단추도 그리지 않는다)', function () {
  assert.strictEqual(head('NONE'), '');
  assert.strictEqual(head('WEIRD'), '');
  assert.strictEqual(prep.headActionHtml({ state_cd: 'APPROVAL_PENDING', viewer: { stop_kind: 'NONE' } }, prep.LEAD), '');
});

test('3 비활성 이유: PLAN_PENDING 은 기존 문구, SUBMIT_PENDING·REOPEN_PENDING 은 새 문구, describedBy 로 잇는다', function () {
  const a = head('PREP_STOP', 'PLAN_PENDING', 'APPROVAL_PENDING');
  assert.ok(/<button[^>]*data-act="abort-open" class="pp-abort-btn" disabled aria-describedby="pp-why-abort">제안 준비 중단…<\/button>/.test(a));
  assert.ok(a.indexOf('<span class="pp-why" id="pp-why-abort">' + prep.T.abortNoPlan + '</span>') > 0);
  assert.ok(head('SUBMIT_END', 'SUBMIT_PENDING').indexOf('>제출 확인 결재 중에는 종료할 수 없습니다.</span>') > 0);
  assert.ok(head('SUBMIT_END', 'REOPEN_PENDING').indexOf('>확정 취소 결재 중에는 종료할 수 없습니다.</span>') > 0);
});

test('4 stop_kind 가 없는 옛 응답은 지금 동작 그대로(호환)', function () {
  const on = prep.headActionHtml({ state_cd: 'IN_PROGRESS', viewer: { can_cancel: true } });
  assert.ok(on.indexOf('class="pp-abort-btn">중단…</button>') > 0);
  const off = prep.headActionHtml({ state_cd: 'APPROVAL_PENDING', viewer: {} }, prep.LEAD);
  assert.ok(off.indexOf('pp-why-abort') > 0 && off.indexOf('중단…') > 0);
  assert.strictEqual(prep.headActionHtml({ state_cd: 'IN_PROGRESS', viewer: {} }), '');
});

test('5 확인 창: 종류별 제목·실행 단추·결과 문구', function () {
  const html = function (k) { return prep.modalHtml({ kind: 'abort', reason: '', stopKind: k, endReason: '' }, { name: '노원구청', assignees: 2 }); };
  const p = html('PREP_STOP'), s = html('SUBMIT_END'), w = html('WON_UNSIGNED'), l = html('LOST_END');
  assert.ok(p.indexOf('제안 준비 중단 — 노원구청') > 0 && p.indexOf('>중단하기<') > 0 && p.indexOf('제안 준비를 중단하시겠습니까? 중단된 제안 준비 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
  assert.ok(s.indexOf('제안 종료 — 노원구청') > 0 && s.indexOf('>종료하기<') > 0 && s.indexOf('제안을 종료하시겠습니까? 종료된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
  assert.ok(w.indexOf('협약 무산 처리 — 노원구청') > 0 && w.indexOf('협약 무산으로 처리하시겠습니까? 처리된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
  assert.ok(l.indexOf('탈락 건 종료 — 노원구청') > 0 && l.indexOf('탈락 건을 종료하시겠습니까? 종료된 제안 내용은 제안 이력 메뉴에서 다시 확인하실 수 있습니다.') > 0);
  [p, s, w, l].forEach(function (h) { assert.ok(h.indexOf('배정이 풀리고') < 0 && h.indexOf('쓰기 권한이 회수') < 0 && h.indexOf('다시 참여하려면') < 0 && h.indexOf('되돌릴 수 없습니다') < 0, '옛 안내 줄 없음'); });
  [p, w, l].forEach(function (h) { assert.ok(h.indexOf('pp-endr') < 0, '라디오는 제안 종료에만'); });
  assert.ok(/class="pp-danger"/.test(s));
  // 옛 응답(종류 없음): 예전 제목·문구
  const old = prep.modalHtml({ kind: 'abort', reason: '' }, { name: '노원구청', assignees: 1 });
  assert.ok(old.indexOf('제안 준비 중단 — 노원구청') > 0 && old.indexOf('>중단하기<') > 0 && old.indexOf('제안 준비를 중단하시겠습니까?') > 0 && old.indexOf('pp-endr') < 0);
});

test('6 제안 종료: 라디오 3개(제안 철회·입찰 무산·기타)가 필수 — 고르기 전에는 실행할 수 없다', function () {
  const s = prep.modalBodyHtml({ kind: 'abort', reason: '', stopKind: 'SUBMIT_END', endReason: '' }, { assignees: 0 });
  assert.ok(s.indexOf('종료 종류 (필수)') > 0);
  ['WITHDRAW', 'BID_VOID', 'ETC'].forEach(function (v) { assert.ok(s.indexOf('name="pp-endr" value="' + v + '" data-act="stop-end-reason"') > 0, v); });
  assert.ok(s.indexOf('제안 철회') > 0 && s.indexOf('입찰 무산(기관 취소·유찰)') > 0 && s.indexOf('기타') > 0);
  const m = { kind: 'abort', reason: '기관 사정', stopKind: 'SUBMIT_END', endReason: '' };
  assert.deepStrictEqual([prep.modalState(m, false).canGo, prep.modalState(m, false).why], [false, '종료 종류를 고르세요.']);
  assert.strictEqual(prep.modalState(Object.assign({}, m, { endReason: 'BAD' }), false).canGo, false);
  assert.strictEqual(prep.modalState(Object.assign({}, m, { endReason: 'BID_VOID' }), false).canGo, true);
  assert.strictEqual(prep.modalState(Object.assign({}, m, { endReason: 'BID_VOID', reason: '' }), false).canGo, false, '사유도 필수');
  // 다른 종류는 라디오 없이 사유만
  assert.strictEqual(prep.modalState({ kind: 'abort', reason: '사유', stopKind: 'WON_UNSIGNED' }, false).canGo, true);
  assert.strictEqual(prep.modalTouched({ kind: 'abort', reason: '', endReason: 'ETC' }), true);
});

test('7 요청 본문·오류 문구: stop_kind·end_reason_cd 를 보내고 409 둘은 다시 불러온다, BAD_END_REASON 은 창에 남는다', function () {
  assert.ok(SRC.indexOf("body.stop_kind = m.stopKind") > 0 && SRC.indexOf("body.end_reason_cd = m.endReason") > 0);
  assert.ok(/'\/cancel', body, ui\('prep_detail', 'cancel_prep'\)/.test(SRC));
  assert.strictEqual(prep.errorInfo(409, { code: 'STOP_KIND_CHANGED' }, [], 'abort').after, 'closeReload');
  assert.strictEqual(prep.errorInfo(409, { code: 'CASE_CONTRACTED' }, [], 'abort').after, 'closeReload');
  assert.strictEqual(prep.errorInfo(400, { code: 'BAD_END_REASON' }, [], 'abort').after, 'keep');
  assert.ok(prep.errorInfo(409, { code: 'SUBMIT_PENDING' }, [], 'abort').text.indexOf('제출 확인 결재 중') === 0);
  assert.strictEqual(prep.errorInfo(409, { code: 'REOPEN_PENDING' }, [], 'abort').after, 'closeReload');
});

test('8 상세 머리: case_status UNSIGNED 면 \'협약 무산\' 이름표, 아니면 예전 상태 이름', function () {
  assert.deepStrictEqual(prep.caseBadge({ state_cd: 'CANCELLED', state_name: '중단(미참여)', case_status: 'UNSIGNED' }), { cls: 'pp-cancel', text: '협약 무산' });
  assert.strictEqual(prep.caseBadge({ state_cd: 'CANCELLED', state_name: '중단(미참여)', case_status: 'STOPPED' }).text, '중단(미참여)');
  assert.strictEqual(prep.caseBadge({ state_cd: 'CANCELLED', state_name: '중단(미참여)' }).text, '중단(미참여)');
});

test('8-2 상세 머리: stage_name 이 있으면 그 이름표, 비면 예전 상태 이름, UNSIGNED 가 먼저', function () {
  assert.deepStrictEqual(prep.caseBadge({ state_cd: 'WRITING', state_name: '작성 중', stage_name: '협약 완료' }), { cls: 'ok', text: '협약 완료' });
  assert.deepStrictEqual(prep.caseBadge({ state_cd: 'WRITING', state_name: '작성 중', stage_name: '협약 예정' }), { cls: 'pp-neutral', text: '협약 예정' });
  assert.strictEqual(prep.caseBadge({ state_cd: 'WRITING', state_name: '작성 중', stage_name: '제안서 제출' }).text, '제안서 제출');
  assert.strictEqual(prep.caseBadge({ state_cd: 'WRITING', state_name: '작성 중', stage_name: null }).text, '작성 중');
  assert.strictEqual(prep.caseBadge({ state_cd: 'WRITING', state_name: '작성 중', stage_name: '  ' }).text, '작성 중');
  assert.strictEqual(prep.caseBadge({ state_cd: 'CANCELLED', state_name: '중단(미참여)', case_status: 'UNSIGNED', stage_name: '협약 예정' }).text, '협약 무산');
});

test('9 입찰 현황판: /preps end_kind UNSIGNED 는 중단에서 빠지고 끝난 건 \'협약 무산\'으로 센다', function () {
  const preps = [{ institution_id: 'IB', state_cd: 'CANCELLED', state_name: '중단(미참여)', end_kind: 'STOP' },
    { institution_id: 'IC', state_cd: 'CANCELLED', state_name: '중단(미참여)', end_kind: 'UNSIGNED', case_status: 'UNSIGNED' }];
  assert.deepStrictEqual(Object.keys(kbb.stoppedIds(preps)), ['IB']);
  assert.deepStrictEqual(Object.keys(kbb.unsignedIds(preps)), ['IC']);
  assert.strictEqual(kbb.END_KNOWN.unsigned, true);
  const base = { byInst: {}, sumById: {}, today: new Date(2026, 10, 17), verified: [], lofin: null, entries: {}, prepOk: true, delayDays: 30, years: [2026], actOf: function () { return 'confirm'; } };
  const r = { id: 'IC', stage: -1, kind: 'GOAL', out: false, bank: {}, closed: null };
  kbb.placeRow(r, Object.assign({}, base, { stopped: kbb.stoppedIds(preps), unsigned: kbb.unsignedIds(preps) }));
  assert.deepStrictEqual([r.stage, r.endKind], [5, 'unsigned']);
  assert.deepStrictEqual(kbb.endCounts([r]), { drop: null, stop: 0, nobid: 0, unsigned: 1, rows: 1 });
  const h = kbb.stagesHtml([0, 0, 0, 0, 0], { ok: true, active: -1, sub: { approval: 0 }, end: kbb.endCounts([r]), unplaced: 0, nOut: 0, outCounts: [] });
  assert.ok(h.indexOf('입찰 없음(타행 유지) 0 · 협약 무산 1</span>') > 0 && h.indexOf('협약 무산 1곳') > 0);
  const K = fs.readFileSync(path.join(__dirname, '..', 'js', 'kbboard.js'), 'utf8');
  assert.ok(K.indexOf("unsigned: ['협약 무산', '끝난 건: 협약 무산(선정 후 미체결)']") > 0);
});

function nbView(vw) {
  return { state_cd: 'WRITING', institution_name: '노원구청', viewer: vw,
    nobid_notice: { applicable: true, mode: 'popup', round_seq: 3, rev_no: 2, status_cd: 'NO_BID', can_view_notice: true, can_ack: true, tidy_action: 'CANCEL' } };
}

test('9b 입찰 없음 창 중단: 현재 상세의 stop_kind 로 연다(종류별 이름), NONE·이유 있으면 비활성, 옛 응답만 PREP_STOP', function () {
  [['PREP_STOP', '제안 준비 중단…'], ['SUBMIT_END', '제안 종료…'], ['WON_UNSIGNED', '협약 무산 처리…'], ['LOST_END', '탈락 건 종료…']].forEach(function (x) {
    const t = prep.nobidTidy(nbView({ stop_kind: x[0], cancel_blocked_reason: null }));
    assert.deepStrictEqual([t.kind, t.stopKind, t.btn, t.disabled], ['abort', x[0], x[1], false], x[0]);
    const h = prep.nobidPopupHtml(nbView({ stop_kind: x[0] }), { canNotice: true });
    assert.ok(h.indexOf('id="pp-nb-tidy" data-act="nobid-tidy">' + x[1] + '</button>') > 0, x[0]);
    // 그 종류로 연 확인 창: 제목·실행 단추·SUBMIT_END 라디오
    const m = prep.modalHtml({ kind: 'abort', reason: '', stopKind: t.stopKind, endReason: '' }, { name: '노원구청', assignees: 1 });
    assert.ok(m.indexOf(STOPT[x[0]] + ' — 노원구청') > 0, x[0]);
    assert.strictEqual(m.indexOf('pp-endr') > 0, x[0] === 'SUBMIT_END', x[0]);
  });
  // 비활성: NONE
  const none = prep.nobidTidy(nbView({ stop_kind: 'NONE' }));
  assert.strictEqual(none.disabled, true);
  assert.ok(prep.nobidPopupHtml(nbView({ stop_kind: 'NONE' }), { canNotice: true }).indexOf('id="pp-nb-tidy" data-act="nobid-tidy" disabled aria-describedby="pp-nb-why"') > 0);
  // 비활성: 이유 있음 — 머리 단추와 같은 문구
  const blk = nbView({ stop_kind: 'SUBMIT_END', cancel_blocked_reason: 'SUBMIT_PENDING' });
  assert.strictEqual(prep.nobidTidy(blk).disabled, true);
  const bh = prep.nobidPopupHtml(blk, { canNotice: true });
  assert.ok(bh.indexOf('disabled aria-describedby="pp-nb-why">제안 종료…</button>') > 0);
  assert.ok(bh.indexOf('<span class="pp-why" id="pp-nb-why">제출 확인 결재 중에는 종료할 수 없습니다.</span>') > 0);
  // 옛 응답(stop_kind 없음)만 PREP_STOP 고정
  const old = prep.nobidTidy(nbView({}));
  assert.deepStrictEqual([old.stopKind, old.btn, old.disabled], ['PREP_STOP', '제안 준비 중단…', false]);
  assert.ok(/stopKind: tidy\.stopKind/.test(SRC) && !/stopKind: 'PREP_STOP'/.test(SRC));
  const h = prep.modalHtml({ kind: 'abort', reason: '', stopKind: 'PREP_STOP', endReason: '' }, { name: '노원구청', assignees: 1 });
  assert.ok(h.indexOf('제안 준비 중단 — 노원구청') > 0 && h.indexOf('pp-endr') < 0);
  assert.strictEqual(prep.errorInfo(409, { code: 'STOP_KIND_CHANGED' }, [], 'abort').after, 'closeReload');
});

test('9c 성공 안내: 종류별 문구, 종류 없는 옛 응답은 기존 문구', function () {
  assert.strictEqual(prep.okAbortText('PREP_STOP'), '제안 준비를 중단했습니다.');
  assert.strictEqual(prep.okAbortText('SUBMIT_END'), '제안을 종료했습니다.');
  assert.strictEqual(prep.okAbortText('WON_UNSIGNED'), '협약 무산으로 처리했습니다.');
  assert.strictEqual(prep.okAbortText('LOST_END'), '탈락 건을 종료했습니다.');
  assert.strictEqual(prep.okAbortText(undefined), prep.T.okAbort);
  assert.strictEqual(prep.okAbortText(''), '사전준비를 중단했습니다. 담당 배정이 풀렸습니다.');
  assert.ok(/prep\.okAbortText\(m\.stopKind\), \{ modal: true, focusTitle: true, where: 'abort' \}/.test(SRC));
});

test('10 협약 성과: 협약 무산 참고 숫자(판정 숫자와 섞지 않는다) — 제안 진행 열은 없어졌다(12-13)', function () {
  const s = { target_n: 5, success_n: 2, fail_n: 1, pending_n: 1, unregistered_n: 1, removed_n: 0, success_rate: 66, unsigned_n: 2 };
  const withN = results.bandHtml({ summary: s });
  assert.ok(withN.indexOf('협약 무산 <b>2</b> (참고, 판정에 안 셈)') > 0);
  assert.strictEqual(results.bandHtml({ summary: Object.assign({}, s, { unsigned_n: 0 }) }).indexOf('협약 무산'), -1);
  assert.strictEqual(results.bandHtml({ summary: Object.assign({}, s, { unsigned_n: undefined }) }).indexOf('협약 무산'), -1);
  assert.deepStrictEqual(results.leadCounts(s), results.leadCounts(Object.assign({}, s, { unsigned_n: 0 })), '판정 숫자는 그대로');
});
