'use strict';
// 12-11 잠금 안내(A안) — 기관 상세 잠금 상자·잠긴 단계, 작업함 '상태 잠김'·[잠금 해제]. 사용자 확정 문구를 고정한다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const prep = require('../js/prep.js');
const pb = require('../js/prepboard.js');
const dg = require('../js/designer.js');
const dc = require('../js/doccheck.js');

function src(rel) { return fs.readFileSync(path.join(__dirname, '..', rel), 'utf8').replace(/\r\n/g, '\n'); }
const HTML = src('index.html');
const DG = src('js/designer.js');

function view(reason, over) {
  const ps = Object.assign({ status: 'PENDING', lead_locked: !!reason, lead_lock_reason: reason || null }, over || {});
  return { bid_case_id: 'B1', institution_name: '청주시', state_cd: 'IN_PROGRESS', proposal_submit: ps,
    viewer: { is_assignee: true, can_upload: true },
    tasks: [{ task_cd: 'T2', name: '기관장 프로필', kind_cd: 'REQUIRED', judge_cd: 'MANUAL', state: 'TODO', can_check: true }] };
}
const idxOf = function (id) { return pt.STEPS.map(function (s) { return s.id; }).indexOf(id); };
const ROW = { bid_case_id: 'B1', state_cd: 'IN_PROGRESS', ended: false, can_check: true, cells: {} };
function model(v, id, extra) {
  return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: ROW, marks: [], rowState: 'none', idx: idxOf(id), markBusy: {} }, extra || {});
}

test('기관 상세 잠금 상자: 이유 3가지 모두 같은 문구, 푸는 방법 줄 없음', function () {
  ['CHECK_PENDING', 'CHECKED', 'REOPEN_PENDING'].forEach(function (r) {
    const h = prep.lockBannerHtml({ view: view(r) });
    assert.ok(h.indexOf('class="pp-banner is-lock" role="note"') >= 0);
    assert.ok(h.indexOf('>상태 잠김<') > 0);
    assert.ok(h.indexOf('제안 준비가 완료되어 작성 내용을 수정할 수 없습니다.') > 0);
    assert.ok(h.indexOf('※ 수정 가능: 위원회·이사회 일시와 장소, 제안 발표, 최종 제출 기한, 메모, 이사회 회의록') > 0);
    assert.strictEqual(h.indexOf('푸는 방법'), -1);
    assert.strictEqual(h.indexOf('<button'), -1, '권한 값이 없으면 단추 없음');
  });
  assert.strictEqual(prep.lockBannerHtml({ view: view(null) }), '');
  assert.strictEqual(prep.lockBannerHtml({ view: view('OTHER') }), '');
  assert.strictEqual(prep.lockBannerHtml({ view: {} }), '');
});

test('기관 상세 잠금 상자 단추: 요청 취소 · 확정 취소 요청…, 알림 줄 맨 앞', function () {
  assert.match(prep.lockBannerHtml({ view: view('CHECK_PENDING', { can_cancel: true, pending_req_id: 'R1' }) }), /data-act="sub-cancel" data-req="R1">요청 취소</);
  assert.match(prep.lockBannerHtml({ view: view('REOPEN_PENDING', { can_cancel_reopen: true, reopen_pending_req_id: 'R2' }) }), /data-act="reopen-cancel" data-req="R2">요청 취소</);
  assert.match(prep.lockBannerHtml({ view: view('CHECKED', { can_reopen: true }) }), /data-act="reopen-open">확정 취소 요청…</);
  assert.strictEqual(prep.caseNoticeHtml({ view: view('CHECKED') }).indexOf('<div class="pp-banner is-lock"'), 0);
});

test('잠기는 단계: 1·2구간. 담당자 지정·제안발표·3구간은 아니다', function () {
  const v = view('CHECKED');
  ['NOTICE_CHECK', 'INST_ANALYSIS', 'PROFIT', 'FIN_COMMITTEE', 'BIZ_COMMITTEE', 'BOARD_DOC', 'PREP_PLAN', 'PREP_WRITE', 'PREP_APPR'].forEach(function (id) {
    assert.strictEqual(pt.stepLocked(v, idxOf(id)), true, id);
  });
  ['START', 'PT', 'RESULT', 'AFTER_CARE'].forEach(function (id) { assert.strictEqual(pt.stepLocked(v, idxOf(id)), false, id); });
  assert.strictEqual(pt.stepLocked(view(null), idxOf('PROFIT')), false);
});

test('잠긴 단계 본문: 자물쇠 표시, 완료 표시·상태 단추 없음, 첨부는 올리기·삭제 없음', function () {
  const h = pt.bodyHtml(model(view('CHECKED'), 'INST_ANALYSIS', { docs: { T2: { state: 'ok', html: 'x' } } }));
  assert.ok(h.indexOf('class="ts-locktag"') > 0 && h.indexOf('잠김') > 0);
  assert.ok(h.indexOf('data-act="check"') < 0 && h.indexOf('data-act="doc-edit"') < 0);
  assert.ok(pt.bodyHtml(model(view(null), 'INST_ANALYSIS', { docs: { T2: { state: 'ok', html: 'x' } } })).indexOf('data-act="check" data-task="T2"') > 0);
  assert.ok(pt.bodyHtml(model(view('CHECKED'), 'FIN_COMMITTEE')).indexOf('class="ts-locktag"') > 0);
  const files = prep.filesHtml({ rows: [{ attach_id: 1, name: 'a.pdf', valid: true, task_cd: 'PROP_APPR', uploaded_by: { emp_no: '1' } }],
    viewer: { can_upload: true, is_assignee: true }, meEmp: '1', role: '영업팀', task: 'PROP_APPR', locked: true });
  assert.ok(files.indexOf('data-act="download"') > 0);
  assert.ok(files.indexOf('data-act="upload"') < 0 && files.indexOf('data-act="void-open"') < 0);
});

test('T1 확정 안내는 요약을 읽는 중·실패면 보이지 않는다', function () {
  const v = view(null);
  v.tasks = [{ task_cd: 'T1', name: '기관 정보 요약', kind_cd: 'REQUIRED', judge_cd: 'MANUAL', state: 'TODO', can_check: true }];
  ['loading', 'err'].forEach(function (st) {
    const h = pt.bodyHtml(model(v, 'INST_ANALYSIS', { docs: { T1: { state: st } } }));
    assert.strictEqual(h.indexOf(pt.T.foldNeedConfirm), -1, st);
    assert.strictEqual(h.indexOf('data-act="check" data-task="T1"'), -1, st);
  });
  assert.ok(prep.ERR_BY_CODE.SUMMARY_NOT_CONFIRMED.text.indexOf('[수정하기]를 눌러 [확정…]으로 요약을 확정하세요.') > 0);
});

test('409 LEAD_LOCKED: 기관 상세·준비 작업은 서버 message를 보이고, 작성 칸(prepboard)은 고정 문구', function () {
  const det = { code: 'LEAD_LOCKED', message: '서버 문구' };
  assert.strictEqual(prep.errorInfo(409, det, [], 'attach').text, '서버 문구');
  assert.strictEqual(pt.stageErrText('hold', 409, 'LEAD_LOCKED', det, null), '서버 문구');
  assert.strictEqual(pt.sdError('check', 409, det, {}).text, '서버 문구');
  assert.strictEqual(pb.saveError(409, 'LEAD_LOCKED', { msg: '서버 문구' }), '제안 준비가 완료되어 작성 내용을 수정할 수 없습니다.');
});
test('TASK_LOCKED(12-11): 서버 message를 쓰지 않고 상태별 고정 문구', function () {
  assert.strictEqual(dc.errorMessage({ detail: { code: 'TASK_LOCKED', message: '서버 문구' } }), '서버 문구');   // 추출 헬퍼만 남는다
  assert.strictEqual(dc.errorFor(409, 'TASK_LOCKED', 'upload', '', '1차완료').text, '제출 요청된 제안서는 작업물 수정을 할 수 없습니다.');
  assert.strictEqual(dc.errorFor(409, 'TASK_LOCKED', 'upload', '', '2차완료').text, '승인된 제안서는 작업물을 수정할 수 없습니다.');
  assert.strictEqual(dc.errorFor(409, 'TASK_LOCKED', 'upload', '', '').text, '승인된 제안서는 작업물을 수정할 수 없습니다.');
  assert.strictEqual(dc.errorFor(409, 'TASK_LOCKED', 'upload', '', undefined).text, '승인된 제안서는 작업물을 수정할 수 없습니다.');
  assert.strictEqual(dc.lockedText('1차완료'), '제출 요청된 제안서는 작업물 수정을 할 수 없습니다.');
});

test('작업함 잠금 판정과 문구: 담당자 제출됨·승인완료, 팀장', function () {
  assert.strictEqual(dg.lockModel({ status: '작성중' }, { locked: false }), null);
  const s = dg.lockModel({ status: '1차완료' }, { locked: true, lock_code: 'SUBMITTED', can_reopen: false, reopen_block: 'NOT_ALLOWED' });
  assert.deepStrictEqual(s, { text: '제출 요청된 제안서는 작업물 수정을 할 수 없습니다.', canReopen: false, block: '' });
  assert.strictEqual(dg.lockModel({ status: '2차완료' }, { locked: true, lock_code: 'APPROVED', reopen_block: 'NOT_ALLOWED' }).text, '승인된 제안서는 작업물을 수정할 수 없습니다.');
  assert.strictEqual(dg.lockModel({ status: '2차완료' }, null).text, '승인된 제안서는 작업물을 수정할 수 없습니다.');
  const lead = dg.lockModel({ status: '2차완료' }, { locked: true, lock_code: 'APPROVED', can_reopen: true });
  assert.deepStrictEqual([lead.text, lead.canReopen], ['제출 승인된 작업입니다. 담당자 파일을 지금 수정할 수 없습니다.', true]);
  const blocked = dg.lockModel({ status: '2차완료' }, { locked: true, lock_code: 'APPROVED', can_reopen: false, reopen_block: 'SUBMIT_PENDING' });
  assert.strictEqual(blocked.text, lead.text);
  const h = dg.lockHtml(blocked, null);
  assert.ok(h.indexOf('※ 잠금 해제 불가: 제안 준비완료 결재 중이라 잠금을 해제할 수 없습니다. 결재 처리 후 잠금 해제 신청 가능합니다.') > 0);
  assert.ok(h.indexOf('<button') < 0 && h.indexOf('승인 취소') < 0 && h.indexOf('푸는 방법') < 0);
});

test('[잠금 해제]: can_reopen일 때만 단추, 사유 폼(500자, 안내 문장 없음)', function () {
  const m = { text: 't', canReopen: true, block: '' };
  assert.match(dg.lockHtml(m, null), /<button type="button" id="dg-reopen-open">잠금 해제<\/button>/);
  const f = dg.lockHtml(m, { open: true, reason: '', err: '', busy: false });
  assert.ok(f.indexOf('잠금 해제 사유<span') > 0 && f.indexOf('maxlength="500"') > 0 && f.indexOf('id="dg-reopen-go" class="lk-danger">잠금 해제</button>') > 0);
  assert.ok(f.indexOf('id="dg-reopen-open"') < 0 && f.indexOf('쪽지') < 0 && f.indexOf('잠금 해제 요청') < 0);
  assert.ok(dg.lockHtml(m, { open: true, reason: 'x', err: '', busy: true }).indexOf('aria-busy="true">해제하는 중…</button>') > 0);
  assert.match(dg.lockHtml(m, { open: true, err: '잠금 해제 사유를 적으세요.' }), /aria-invalid="true"[\s\S]*role="alert">잠금 해제 사유를 적으세요\./);
  assert.strictEqual(dg.lockHtml({ text: 't', canReopen: false, block: '' }, { open: true }).indexOf('<button'), -1);
});

test('reopen 요청 주소·머리글과 실패 이유', function () {
  const q = dg.reopenRequest('a b', '보완');
  assert.strictEqual(q.url, '/tasks/a%20b/reopen');
  assert.strictEqual(q.init.method, 'POST');
  assert.deepStrictEqual([q.init.headers['X-Screen-Id'], q.init.headers['X-Button-Id']], ['task_work', 'task_reopen']);
  assert.deepStrictEqual(JSON.parse(q.init.body), { reason: '보완' });
  assert.strictEqual(dg.reopenError(403, null), '이 작업의 잠금을 해제할 권한이 없습니다.');
  assert.strictEqual(dg.reopenError(409, { detail: { code: 'ALREADY_SUBMITTED', message: 'x' } }), '제안 준비완료가 확인되어 잠금을 해제할 수 없습니다.');
  assert.strictEqual(dg.reopenError(409, { detail: { code: 'STATE_CHANGED', message: '서버 문구' } }), '서버 문구');
});

test('작업함 배선·마크업(정적)', function () {
  assert.match(HTML, /<h3 id="dg-title"><\/h3>\s*(?:<div id="dg-ro-note"[^>]*><\/div>\s*)?<div id="dg-lock" class="pp-banner is-lock" role="note" aria-labelledby="dg-lock-h" hidden><\/div>/);
  assert.match(HTML, /#dg-upload-row\[hidden\], #dg-actions button\[hidden\]/);
  assert.match(DG, /\['dg-upload-row', 'dg-save', 'dg-submit', 'dg-why'\]\.forEach/);
  assert.match(DG, /memo\.readOnly = hideWrite/);   // 12-12: 읽기 전용 작업함도 같은 줄로 잠근다(hideWrite = locked || readOnly)
  assert.match(DG, /const hideWrite = locked \|\| readOnly;/);
  assert.match(DG, /noRemove: locked/);
  assert.match(DG, /'잠금을 해제했습니다\. 작업이 작성중으로 돌아갔습니다\.'/);
  assert.match(DG, /'잠금을 해제하지 못했습니다\. '/);
});
