// 서버 잠금 경합 409 { detail: { code: 'RETRY', message } } 를 화면이 '이름 중복'·'이미 처리됨' 등으로 잘못 읽지 않는지.
// plancollect·headcard 는 함수를 직접 부르고, DOM 에 묶인 app.js·approvals.js 는 소스 문자열로 확인한다(CRLF→LF 정규화).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const logic = require('../js/logic.js');
const plans = require('../js/plans.js');
const pc = require('../js/plancollect.js');
const hc = require('../js/headcard.js');
const rd = function (f) { return fs.readFileSync(path.join(__dirname, '..', 'js', f), 'utf8').replace(/\r\n/g, '\n'); };

// 서버 message 는 읽지 않는다(11-23 security) — RETRY 판정만 detail.code 에서 읽고 문구는 화면에 고정돼 있다.
const SERVER_MSG = '서버가 보낸 다른 문구';
const DEFAULT_MSG = '다른 작업과 겹쳐 처리하지 못했습니다. 잠시 뒤 다시 누르세요.';
const IMPORT_TAIL = '앞에서 반입한 파일은 들어갔을 수 있습니다. [폴더 확인]으로 다시 확인하세요.';
const HC_MSG = '다른 작업과 겹쳐 처리되지 않았을 수 있습니다. 새로 고쳐 확인한 뒤 다시 시도해 주세요.';

test('plancollect.errorText: 409 RETRY 는 고정 문구(서버 문구 무시), BUSY·일반 409 는 그대로', function () {
  assert.strictEqual(pc.errorText(409, 'RETRY', '', SERVER_MSG), DEFAULT_MSG);
  assert.strictEqual(pc.errorText(409, 'RETRY', 'keys'), DEFAULT_MSG);
  assert.strictEqual(pc.errorText(409, 'BUSY'), '다른 실행이 진행 중입니다. 잠시 뒤 다시 누르세요.');
  assert.strictEqual(pc.errorText(409, ''), '다른 사람이 방금 이 요청을 처리했습니다. 목록을 다시 불러왔습니다.');
});

test('plancollect.inboxErrorText: RETRY 는 고정 문구, 반입이면 폴더 확인 안내를 덧붙이고 폴더 확인(scan)은 덧붙이지 않는다', function () {
  assert.strictEqual(pc.inboxErrorText(409, 'RETRY', 'import'), DEFAULT_MSG + ' ' + IMPORT_TAIL);
  assert.strictEqual(pc.inboxErrorText(409, 'RETRY', 'scan'), DEFAULT_MSG);
  assert.ok(pc.inboxErrorText(409, '', 'import').indexOf('진행 중') > 0);
});

test('plancollect.js: 반입 실패 뒤 요청 목록 다시 읽기 조건에 RETRY 포함', function () {
  assert.ok(rd('plancollect.js').indexOf("r.status === 0 || r.status >= 500 || r.code === 'RETRY'") > 0);
});

test('app.js: 기관 추가 409 는 본문 detail.code 가 RETRY 면 이름 중복이 아닌 새로 고침 안내', function () {
  const src = rd('app.js');
  assert.ok(src.indexOf("code === 'RETRY'") > 0);
  assert.ok(src.indexOf('다른 작업과 겹쳐 저장되지 않았을 수 있습니다. 목록을 새로 고쳐 확인한 뒤 다시 저장하세요.') > 0);
  assert.ok(src.indexOf('이미 등록된 기관명입니다. 기존 기관을 편집하세요.') > 0);   // 기존 문구는 유지
});

test('headcard.docxErrText: 409 RETRY 는 고정 문구(서버 문구 무시), 일반 409 는 기존 문구', function () {
  assert.strictEqual(hc.docxErrText(409, { code: 'RETRY', message: SERVER_MSG }).text, HC_MSG);
  assert.strictEqual(hc.docxErrText(409, { code: 'RETRY' }).text, HC_MSG);
  assert.strictEqual(hc.docxErrText(409, { code: 'X', message: '다른 말' }).text, hc.TEXT.docxEmpty);
  assert.strictEqual(hc.docxErrText(409, null).text, hc.TEXT.docxEmpty);
});

test('logic.watchOutcome: 409 RETRY 는 결재 중 문구가 아닌 다시 시도 안내(서버 문구 무시), 일반 409 는 기존 문구', function () {
  const m = logic.watchOutcome(409, { detail: { code: 'RETRY', message: SERVER_MSG } }, 'put').message;
  assert.ok(m.indexOf('결재 중') < 0 && m.indexOf('다시 눌러 주세요') > 0 && m.indexOf(SERVER_MSG) < 0);
  assert.ok(logic.watchOutcome(409, { detail: { code: 'RETRY' } }, 'delete').message.indexOf('결재 중') < 0);
  assert.ok(logic.watchOutcome(409, null, 'put').message.indexOf('결재 중') >= 0);
});

test('plans.reqErrorText: 409 RETRY 는 다른 사람이 처리했다는 문구가 아닌 다시 시도 안내', function () {
  const m = plans.reqErrorText('x', 409, 'RETRY');
  assert.ok(m.indexOf('다른 사람이 방금') < 0 && m.indexOf('다시 눌러 주세요') > 0);
  assert.ok(plans.reqErrorText('go', 409).indexOf('다른 사람이 방금') >= 0);
});

test('approvals.js: 결재 처리 409 RETRY 는 고정 문구 상자(결재함으로)이고 목록은 다시 읽는다', function () {
  const src = rd('approvals.js');
  assert.ok(src.indexOf("rp.code === 'RETRY'") > 0);
  assert.ok(src.indexOf('rp.message') < 0, '서버 message 를 쓰지 않는다');
  assert.ok(src.indexOf("btns: [['inbox', '결재함으로']]") > 0);
  assert.ok(src.indexOf('if (x.status === 404 || x.status === 409) loadRequests();') > 0);
});
