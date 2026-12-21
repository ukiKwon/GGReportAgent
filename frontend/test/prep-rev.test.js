const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const prep = require('../js/prep.js');

const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');

function row(over) {
  return Object.assign({ attach_id: 11, name: '자료.docx', valid: true, rev_no: 1, root_attach_id: 11, superseded: false, confirmed: false,
    size_bytes: 1000, task_cd: 'FIN_DOC', uploaded_by: { emp_no: '1', name: '홍길동' }, uploaded_at: '2026-12-22T10:00:00+09:00' }, over || {});
}
const VW = { can_upload: true, is_assignee: true };

test('revActions: 판 종류(T3·FIN_DOC·BIZ_DOC·BOARD_ADD)만, *_RES 는 단추 없음', () => {
  ['T3', 'FIN_DOC', 'BIZ_DOC', 'BOARD_ADD'].forEach(k => assert.strictEqual(prep.revActions(row({ task_cd: k }), VW, k).newRev, true, k));
  ['FIN_RES', 'BIZ_RES', 'NOTICE', 'RATE_DOC', 'PT_DOC'].forEach(k => {
    const a = prep.revActions(row({ task_cd: k }), VW, k);
    assert.deepStrictEqual([a.newRev, a.history, a.setConfirmed, a.clearConfirmed], [false, false, false, false], k);
  });
});

test('revActions: rev_no 없음(스위치 꺼짐)·FEATURE_OFF 로 숨김·옛 판·무효는 단추 없음', () => {
  assert.strictEqual(prep.revActions(row({ rev_no: undefined }), VW, 'FIN_DOC').newRev, false);
  assert.strictEqual(prep.revActions(row(), VW, 'FIN_DOC', { off: true }).newRev, false);
  assert.strictEqual(prep.revActions(row({ superseded: true }), VW, 'FIN_DOC').newRev, false);
  assert.strictEqual(prep.revActions(row({ valid: false }), VW, 'FIN_DOC').newRev, false);
});

test('revActions: 새 판은 올릴 권한·확정본 아님·잠기지 않음일 때만, 판 이력은 rev_no>1', () => {
  assert.strictEqual(prep.revActions(row(), { can_upload: false, is_assignee: true }, 'FIN_DOC').newRev, false);
  assert.strictEqual(prep.revActions(row({ confirmed: true }), VW, 'FIN_DOC').newRev, false);   // ATTACH_IN_USE 미리 막음
  assert.strictEqual(prep.revActions(row(), VW, 'FIN_DOC', { locked: true }).newRev, false);
  assert.strictEqual(prep.revActions(row(), VW, 'FIN_DOC', { ended: true }).newRev, false);
  assert.strictEqual(prep.revActions(row({ rev_no: 1 }), VW, 'FIN_DOC').history, false);
  assert.strictEqual(prep.revActions(row({ rev_no: 2 }), VW, 'FIN_DOC').history, true);
});

test('revActions: 5·6·7단계 확정본 지정/해제는 담당자, T3 는 기존 attachActions 가 정한다', () => {
  assert.strictEqual(prep.revActions(row(), VW, 'BIZ_DOC').setConfirmed, true);
  assert.strictEqual(prep.revActions(row({ confirmed: true }), VW, 'BIZ_DOC').clearConfirmed, true);
  assert.strictEqual(prep.revActions(row(), { can_upload: true }, 'BIZ_DOC').setConfirmed, false);
  assert.strictEqual(prep.revActions(row({ task_cd: 'T3' }), VW, 'T3').setConfirmed, false);
});

test('revLabel: rev_no>1 일 때만 v번호', () => {
  assert.strictEqual(prep.revLabel(row({ rev_no: 1 })), '');
  assert.strictEqual(prep.revLabel(row({ rev_no: 3 })), '2번 고침');
  assert.strictEqual(prep.revLabel({}), '');
});

test('revFields: rev_of·base_rev 문자열, force 는 재전송에만', () => {
  assert.deepStrictEqual(prep.revFields(11, 2, false), { rev_of: '11', base_rev: '2' });
  assert.deepStrictEqual(prep.revFields(11, 2, true), { rev_of: '11', base_rev: '2', force: 'true' });
});

test('revNext: REV_STALE → ask(force 재전송), 재전송에서 또 REV_STALE 면 ask 아님', () => {
  const d = { code: 'REV_STALE', latest_rev: 4, uploaded_by_name: '김철수' };
  assert.deepStrictEqual(prep.revNext(409, d, false), { kind: 'ask', name: '김철수', latest: 4 });
  assert.strictEqual(prep.revNext(409, d, true).kind, 'stale');
});

test('revNext: 서버 응답 본문 그대로({detail:{…}} → req 가 e.detail 로 넘김)에서 REV_STALE 은 ask', () => {
  const body = JSON.parse('{"detail":{"code":"REV_STALE","message":"내가 받은 판보다 더 새 판이 올라와 있습니다.","latest_rev":3,"uploaded_by_name":"대리 G","uploaded_at":"2026-12-22T01:30:00+09:00"}}');
  const e = { status: 409, detail: body && body.detail };   // req(): e.status = r.status, e.detail = j.detail
  assert.deepStrictEqual(prep.revNext(e.status, e.detail, false), { kind: 'ask', name: '대리 G', latest: 3 });
  assert.ok(prep.revStaleHtml('대리 G', 3).indexOf('rev-stale-go') > 0, '확인 팝업 본문에 [새 판으로 올리기]');
});

test('배선(소스): 새 판 올리기는 보던 단계를 붙들고, REV_STALE 팝업은 상세를 그린 뒤 마지막에 연다', () => {
  assert.ok(/S\.uploading = kind; S\.busy = true;\s*S\.stepAuto = false;/.test(SRC), '단계 고정(stepAuto=false)');
  assert.ok(/nx\.kind === 'ask'\) \{ S\.revPend = [^}]*\}; paintCase\(\); openRevStale\(/.test(SRC), 'paintCase 뒤 openRevStale');
});

test('revNext: ATTACH_IN_USE·ATTACH_NOT_ELIGIBLE·STATE_CHANGED·FEATURE_OFF·그 밖', () => {
  assert.strictEqual(prep.revNext(409, { code: 'ATTACH_IN_USE' }, false).kind, 'inuse');
  assert.strictEqual(prep.revNext(409, { code: 'ATTACH_NOT_ELIGIBLE' }, false).kind, 'notEligible');
  assert.strictEqual(prep.revNext(409, { code: 'STATE_CHANGED' }, false).kind, 'notEligible');
  assert.strictEqual(prep.revNext(404, { code: 'FEATURE_OFF' }, false).kind, 'off');
  assert.strictEqual(prep.revNext(404, { code: 'NOT_FOUND' }, false).kind, 'other');
  assert.strictEqual(prep.revNext(413, { code: 'FILE_TOO_LARGE' }, false).kind, 'other');
});

test('revStaleAsk 문구: 사용자 12-22 구어체 문장', () => {
  const t = prep.T.revStaleAsk('김철수', 4);
  assert.ok(t.indexOf('김철수님이 고친 파일을 먼저 올렸습니다. 그래도 내 파일을 올릴까요?') === 0);
  assert.ok(t.indexOf('Word [검토→비교→결합]') > 0);
});

test('confirmedUrl: T3 는 기존 주소, 5·6·7단계는 attachments/{id}/confirmed', () => {
  assert.strictEqual(prep.confirmedUrl('/bidcases/B1/prep', 'T3', 9), '/bidcases/B1/prep/tasks/T3/confirmed-file');
  assert.strictEqual(prep.confirmedUrl('/bidcases/B1/prep', 'FIN_DOC', 9), '/bidcases/B1/prep/attachments/9/confirmed');
});

test('filesHtml: 판 단추·v표시는 rev_no 가 있을 때만, 없으면 이전 모양 그대로', () => {
  const m = (rows, o) => Object.assign({ rows: rows, viewer: VW, meEmp: '1', role: '영업팀', stateCd: 'IN_PROGRESS', task: 'FIN_DOC' }, o || {});
  const on = prep.filesHtml(m([row({ rev_no: 2 })]));
  assert.ok(on.indexOf('data-act="rev-new"') >= 0 && on.indexOf('data-act="rev-hist"') >= 0 && on.indexOf('>1번 고침<') >= 0);
  assert.ok(on.indexOf('data-act="setconfirm"') >= 0);
  const off = prep.filesHtml(m([row({ rev_no: undefined })]));
  assert.ok(off.indexOf('rev-new') < 0 && off.indexOf('rev-hist') < 0 && off.indexOf('setconfirm') < 0);
  const hidden = prep.filesHtml(m([row({ rev_no: 2 })], { revOff: true }));
  assert.ok(hidden.indexOf('rev-new') < 0 && hidden.indexOf('setconfirm') < 0);
  const res = prep.filesHtml(m([row({ task_cd: 'FIN_RES', rev_no: 2 })], { task: 'FIN_RES' }));
  assert.ok(res.indexOf('rev-new') < 0);
});

test('revHistHtml: 행마다 v번호·올린 사람·[내려받기](판 attach_id), 비면 빈 문구', () => {
  const h = prep.revHistHtml('ok', [row({ attach_id: 22, rev_no: 2 }), row({ attach_id: 11, rev_no: 1 })], '자료.docx');
  assert.ok(h.indexOf('지금까지 올린 파일 — 자료.docx') >= 0 && h.indexOf('data-attach="22"') >= 0 && h.indexOf('data-attach="11"') >= 0 && h.indexOf('홍길동') >= 0);
  assert.ok(prep.revHistHtml('ok', [], 'x').indexOf('아직 올린 파일이 없습니다.') >= 0);
  assert.ok(prep.revHistHtml('err', [], 'x').indexOf('불러오지 못했습니다') >= 0);
});

test('filesHtml: 실제 서버 모양 — 스위치 꺼짐 행(rev_no 등 키 없음)은 판 단추 없음, 켜짐 행(rev_no:1)은 있음', () => {
  const m = (rows) => ({ rows: rows, viewer: VW, meEmp: '1', role: '영업팀', stateCd: 'IN_PROGRESS', task: 'FIN_DOC' });
  const offRow = { attach_id: 11, name: '자료.docx', valid: true, confirmed: false, size_bytes: 1000, task_cd: 'FIN_DOC',
    uploaded_by: { emp_no: '1', name: '홍길동' }, uploaded_at: '2026-12-22T10:00:00+09:00' };
  assert.ok(!('rev_no' in offRow) && !('root_attach_id' in offRow) && !('superseded' in offRow));
  const off = prep.filesHtml(m([offRow]));
  assert.ok(off.indexOf('rev-new') < 0 && off.indexOf('rev-hist') < 0 && off.indexOf('setconfirm') < 0 && off.indexOf('clearconfirm') < 0);
  [null, '', '1', true, NaN].forEach(v => assert.strictEqual(prep.revOn(row({ rev_no: v }), 'FIN_DOC', false), false, String(v)));
  const on = prep.filesHtml(m([row({ rev_no: 1 })]));
  assert.ok(on.indexOf('data-act="rev-new"') >= 0 && on.indexOf('data-act="setconfirm"') >= 0 && on.indexOf('rev-hist') < 0);
  const onConf = prep.filesHtml(m([row({ rev_no: 1, confirmed: true })]));
  assert.ok(onConf.indexOf('data-act="clearconfirm"') >= 0);
});

test('revNext: 404 FEATURE_OFF 는 새 판·확정본 지정/해제 모두 off 분기, 다른 404 는 off 아님', () => {
  assert.strictEqual(prep.revNext(404, { code: 'FEATURE_OFF' }, false).kind, 'off');
  assert.strictEqual(prep.revNext(404, { code: 'FEATURE_OFF' }, true).kind, 'off');
  assert.strictEqual(prep.revNext(404, { code: 'NOT_FOUND' }, false).kind, 'other');
  assert.strictEqual(prep.revNext(500, { code: 'FEATURE_OFF' }, false).kind, 'other');
});

test('문구 사전: 새 판 올리기 꺼짐 안내', () => {
  assert.strictEqual(prep.T.errRevOff, '지금은 고친 파일을 올릴 수 없습니다.');
});

test('배선(소스): 새 판 FEATURE_OFF 는 띠 안내 + 숨김, 확정본 지정/해제는 offHide 로 조용히 숨김', () => {
  assert.ok(/nx\.kind === 'off'\) \{ S\.revOff = true; paintCase\(\); setPerr\(T\.errRevOff\); return; \}/.test(SRC), '새 판 FEATURE_OFF 안내');
  assert.ok(/x\.offHide && prep\.revNext\([^)]*\)\.kind === 'off'\) \{ S\.revOff = true; paintCase\(\); return; \}/.test(SRC), 'doAct offHide');
  assert.strictEqual((SRC.match(/where: 'attach', offHide: true/g) || []).length, 2, '5·6·7단계 지정·해제 둘 다');
});

test('배선(소스): REV_STALE 확인 → force 재전송, 새 판은 rev_of·base_rev 로', () => {
  assert.ok(/function onRevStaleGo\(\)[\s\S]{0,400}revUpload\([^)]*true\)/.test(SRC), 'force=true 재전송');
  assert.ok(SRC.indexOf("'/attachments/' + encodeURIComponent(attachId) + '/revisions'") > 0);
  assert.ok(/case 'rev-stale-go'/.test(SRC) && /case 'rev-hist'/.test(SRC) && /case 'rev-new'/.test(SRC));
});
