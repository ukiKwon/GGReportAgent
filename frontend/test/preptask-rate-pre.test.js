'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const prep = require('../js/prep.js');
const G = pt.T.stg;
const PREP_SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');

test('금리 승인 오류 문구: 승인일 BAD_DATE·PLAN_REQUIRED·HAS_RECORDS·SECTIONS_OPEN, 위원회는 그대로', function () {
  const CTX = { kind: 'COMMITTEE', sk: 'RATE', rate: true }, CM = { kind: 'COMMITTEE', sk: 'RATE' };
  const t = pt.stageErrText;
  assert.strictEqual(t('date', 400, 'BAD_DATE', {}, CTX), '승인일을 다시 확인하세요. 오늘이나 그 전 1년 안의 날짜만 적을 수 있습니다(예: 2026-12-04).');
  assert.strictEqual(t('date', 400, 'BAD_DATE', {}, CM), G.err.badDate, '위원회는 그대로');
  assert.strictEqual(t('sheet', 409, 'PLAN_REQUIRED', {}, CTX), '항목을 만들지 못했습니다. 승인일자가 저장돼 있지 않습니다. 1 승인일자에서 날짜를 저장하세요.');
  assert.strictEqual(t('sheet', 409, 'PLAN_REQUIRED', {}, CM), G.err.planRequired);
  assert.strictEqual(t('hold', 409, 'HAS_RECORDS', {}, CTX), '승인안이나 완료 기록이 있어 확인 필요로 되돌릴 수 없습니다.');
  assert.strictEqual(t('hold', 409, 'HAS_RECORDS', {}, CM), G.noUnknown);
  assert.strictEqual(t('hold', 409, 'RATE_DOC_EXISTS', {}, CTX), G.block.RATE_DOC_EXISTS);
  assert.strictEqual(t('hold', 409, 'SHEETS_EXIST', {}, CTX), G.block.SHEETS_EXIST);
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['date', 'sheet'] }, CTX), '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 1 승인일자, 2 금리 승인안.');
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['date', 'sheet'] }, CM), '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 1 개최일자, 2 금리 승인안.');
  assert.strictEqual(t('date', 409, 'STALE_STAGE', {}, CTX), G.err.stale);
  assert.strictEqual(t('date', 409, 'HOLD_UNKNOWN', {}, CTX), G.err.holdUnknown);
  assert.strictEqual(t('date', 409, 'STAGE_NON_TARGET', {}, CTX), G.err.nonTarget);
  assert.ok(t('date', 400, 'BAD_DATE', {}, CTX).indexOf('2026-12-18') < 0, '지난 예시 날짜(미래)를 쓰지 않는다');
});

test('금리 승인 배선(정적): 파일 종류 RATE_DOC·RATE_PRE, 승인일 저장은 …/approved-on + rate_date_save, 위원회는 /plan-dates 그대로, 오류 문맥에 rate', function () {
  ['RATE_DOC', 'RATE_PRE'].forEach(function (k) { assert.ok(prep.FILE_KINDS[k] && prep.FILE_KINDS[k].pick === false, k); });
  const rows = [{ attach_id: 1, task_cd: 'RATE_DOC', name: 'a.pdf', size_bytes: 5, valid: true, pii_state: 'CHECKED', uploaded_by: { emp_no: '1', name: '김영업' } },
    { attach_id: 2, task_cd: 'RATE_PRE', name: 'b.pdf', size_bytes: 5, valid: true, pii_state: 'CHECKED' }];
  const h = prep.filesHtml({ rows: rows, viewer: { is_assignee: true, can_upload: true }, meEmp: '1', task: 'RATE_DOC' });
  assert.ok(h.indexOf('a.pdf') > 0 && h.indexOf('b.pdf') < 0 && /data-act="upload" data-kind="RATE_DOC"/.test(h) && h.indexOf('data-act="setconfirm"') < 0);
  const r = prep.filesHtml({ rows: rows, viewer: { is_assignee: true, can_upload: true }, meEmp: '1', task: 'RATE_PRE' });
  assert.ok(r.indexOf('b.pdf') > 0 && r.indexOf('a.pdf') < 0 && /data-kind="RATE_PRE"/.test(r));
  const fn = PREP_SRC.slice(PREP_SRC.indexOf('function onRateDate(n) {'), PREP_SRC.indexOf('function onStageDate() {'));
  assert.ok(fn.length > 200 && /'\/approved-on'/.test(fn) && /\{ approved_on: date, base_rev: Number\(n\.st\.rev\) \|\| 0 \}/.test(fn) && /ui\('prep_detail', 'rate_date_save'\)/.test(fn) && /method|'PUT'/.test(fn), 'PUT …/approved-on, 본문 { approved_on, base_rev: stage.rev }');
  assert.ok(/if \(!date && !saved\)/.test(fn) && /Gs\.rt\.date\.needInput/.test(fn), '저장값이 없을 때만 빈 입력을 막고, 있으면 지움(빈 값)으로 보낸다');
  assert.ok(/Gs\.rt\.live\.cleared/.test(fn) && fn.indexOf('열렸습니다') < 0 && !/confirm\(/.test(fn));
  assert.ok(/if \(n\.pt\.isRatePre\(n\.s\)\) \{ onRateDate\(n\); return; \}/.test(PREP_SRC), 'stage-date가 금리 승인이면 onRateDate로');
  assert.ok(/'\/plan-dates\/' \+ encodeURIComponent\(n\.s\.cd\)/.test(PREP_SRC) && /ui\('prep_detail', 'plan_set'\)/.test(PREP_SRC), '위원회 개최일 저장은 그대로');
  assert.ok((PREP_SRC.match(/rate: n[0]?\.pt\.isRatePre\(n[0]?\.s\)/g) || []).length === 2, '오류 문맥 두 곳에 rate');
  assert.ok(/live\.hold\(n\.meet, to, n\.pt\.isRatePre\(n\.s\)\)/.test(PREP_SRC));
  assert.ok(/pt\.dateDraftDirty\(pt\.planDate\(sn2\.s, sn2\.st\), S\.boardDraft\.vals\)/.test(PREP_SRC) && /rate \? false : t\.checked/.test(PREP_SRC), '접힌 머리 변경 판정·[저장] 강조도 승인일 저장값으로');
});

test('금리 승인 화면 규칙: 새 색 없음(index.html에 승인 전용 hex·채운 주버튼 없음), 소스에 confirm( 표기 없음', function () {
  const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'preptask.js'), 'utf8');
  const blk = SRC.slice(SRC.indexOf('G.rt = {'), SRC.indexOf('T.stg = G;'));
  assert.ok(blk.length > 300 && !/#[0-9a-fA-F]{3,8}\b/.test(blk) && !/confirm\(/.test(blk));
  assert.ok(!/confirm\(/.test(PREP_SRC.slice(PREP_SRC.indexOf('function onRateDate(n) {'), PREP_SRC.indexOf('function onStageDate() {'))));
});
