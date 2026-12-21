const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const prep = require('../js/prep.js');
const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');
function row(o) { return Object.assign({ attach_id: 11, name: '자료.docx', valid: true, rev_no: 1, superseded: false, confirmed: false, coedit: true, task_cd: 'FIN_DOC', size_bytes: 1 }, o || {}); }
const VW = { can_upload: true, is_assignee: true };

test('coeditOn: coedit===true·유효·최신 판·판 종류일 때만', () => {
  assert.strictEqual(prep.coeditOn(row(), 'FIN_DOC'), true);
  assert.strictEqual(prep.coeditOn(row({ coedit: undefined }), 'FIN_DOC'), false);   // 스위치 꺼짐 — 키 없음
  assert.strictEqual(prep.coeditOn(row({ coedit: false }), 'FIN_DOC'), false);       // 문서 서버 안 닿음
  assert.strictEqual(prep.coeditOn(row({ superseded: true }), 'FIN_DOC'), false);
  assert.strictEqual(prep.coeditOn(row({ valid: false }), 'FIN_DOC'), false);
  assert.strictEqual(prep.coeditOn(row(), 'FIN_RES'), false);
  assert.strictEqual(prep.coeditOn(row(), 'FIN_DOC', true), false);                  // FEATURE_OFF·503 로 숨김
});
test('coeditLabel: 올릴 권한·잠김 아님·확정본 아님이면 함께 고치기, 아니면 보기', () => {
  assert.strictEqual(prep.coeditLabel(row(), VW), '웹에서 함께 고치기');
  assert.strictEqual(prep.coeditLabel(row(), { can_upload: false }), '웹에서 보기');
  assert.strictEqual(prep.coeditLabel(row({ confirmed: true }), VW), '웹에서 보기');
  assert.strictEqual(prep.coeditLabel(row(), VW, { locked: true }), '웹에서 보기');
});
test('coeditApiSrc: http(s) 주소만, 끝 / 정리', () => {
  assert.strictEqual(prep.coeditApiSrc('http://localhost:8701/'), 'http://localhost:8701/web-apps/apps/api/documents/api.js');
  assert.strictEqual(prep.coeditApiSrc('javascript:alert(1)'), '');
  assert.strictEqual(prep.coeditApiSrc('http://a"b'), '');
  assert.strictEqual(prep.coeditApiSrc(''), '');
});
test('filesHtml: coedit 행에만 단추, coeditOff 면 숨김', () => {
  const m = { rows: [row()], viewer: VW, task: 'FIN_DOC', stateCd: 'IN_PROGRESS' };
  assert.ok(prep.filesHtml(m).indexOf('data-act="coedit"') >= 0);
  assert.strictEqual(prep.filesHtml(Object.assign({}, m, { coeditOff: true })).indexOf('data-act="coedit"'), -1);
  assert.strictEqual(prep.filesHtml(Object.assign({}, m, { rows: [row({ coedit: undefined })] })).indexOf('data-act="coedit"'), -1);
});
test('편집기 연결: 전체 화면 덮개·DocEditor·닫으면 다시 불러오기', () => {
  assert.ok(SRC.indexOf("new window.DocsAPI.DocEditor('pp-coedit-frame'") >= 0);
  assert.ok(SRC.indexOf("case 'coedit': onCoedit(") >= 0);
  assert.ok(/destroyEditor/.test(SRC));
});
