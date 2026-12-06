'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const prep = require('../js/prep.js');
const PREP_SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8').replace(/\r\n/g, '\n');

test('파일 종류: 위원회 자료·결과 문서 4종, 확정본 지정 없음', function () {
  ['FIN_DOC', 'FIN_RES', 'BIZ_DOC', 'BIZ_RES'].forEach(function (k) { assert.ok(prep.FILE_KINDS[k] && prep.FILE_KINDS[k].pick === false, k); });
  const rows = [{ attach_id: 1, task_cd: 'FIN_DOC', name: 'a.pdf', size_bytes: 5, valid: true, pii_state: 'CHECKED', uploaded_by: { emp_no: '1', name: '김영업' } },
    { attach_id: 2, task_cd: 'FIN_RES', name: 'b.pdf', size_bytes: 5, valid: true, pii_state: 'CHECKED' }];
  const h = prep.filesHtml({ rows: rows, viewer: { is_assignee: true, can_upload: true }, meEmp: '1', task: 'FIN_DOC' });
  assert.ok(h.indexOf('a.pdf') > 0 && h.indexOf('b.pdf') < 0 && /data-act="upload" data-kind="FIN_DOC"/.test(h) && h.indexOf('data-act="setconfirm"') < 0);
});

test('STAGE_NON_TARGET 오류 문구(올리기)', function () {
  const e = prep.errorInfo(409, { code: 'STAGE_NON_TARGET', message: '대상 아님으로 정한 단계에는 자료를 올릴 수 없습니다.' }, [], 'attach');
  assert.ok(e.text.indexOf('비대상인 단계라') === 0 && e.after === 'reload');
});

test('입력값 담기: 체크 칸(미정)도 담고 되살린다, 기본값과 같으면 버린다', function () {
  const mk = function (checked, date) { return { 'ts-st-tbd': { type: 'checkbox', checked: checked, defaultChecked: false }, 'ts-st-date': { value: date, defaultValue: '2026-12-18' } }; };
  const a = mk(true, '');
  const find = function (n) { return function (id) { return n[id] || null; }; };
  const draft = prep.takeBoardDraft(find(a), 'B1|BOARD_DOC', null);
  assert.deepStrictEqual(draft.vals, { 'ts-st-tbd': '1', 'ts-st-date': '' });
  const b = mk(false, '2026-12-18');
  prep.putBoardDraft(find(b), 'B1|BOARD_DOC', draft);
  assert.strictEqual(b['ts-st-tbd'].checked, true);
  assert.strictEqual(b['ts-st-date'].value, '');
  const same = mk(false, '2026-12-18');
  assert.strictEqual(prep.takeBoardDraft(find(same), 'B1|BOARD_DOC', null), null);
  ['ts-st-date', 'ts-st-tbd', 'ts-cm-date', 'ts-cm-agenda'].forEach(function (id) { assert.ok(prep.BOARD_DRAFT_IDS.indexOf(id) >= 0, id); });
});

test('배선(정적): 끝점·머리글 이름표·핸들러', function () {
  assert.ok(/'\/stages\/' \+ encodeURIComponent\(n\.s\.cd\) \+ '\/hold'/.test(PREP_SRC) && /\/mat-check'/.test(PREP_SRC) && /\/result', body, ui\('prep_detail', 'result_save'\)/.test(PREP_SRC) && /\/done', \{ base_rev/.test(PREP_SRC));
  assert.ok(/'\/plan-dates\/' \+ encodeURIComponent\(n\.s\.cd\)/.test(PREP_SRC) && /ui\('prep_detail', 'plan_set'\)/.test(PREP_SRC), '개최일 저장 버튼 id는 plan_set');
  ["'hold_target'", "'hold_non_target'", "'hold_unknown'", "'mat_check'", "'result_save'", "'stage_next'"].forEach(function (b) { assert.ok(PREP_SRC.indexOf(b) > 0, b); });
  ["case 'st-sec':", "case 'stage-date':", "case 'stage-mat':", "case 'stage-result':", "case 'stage-result-clear':", "case 'pp-st-hold':", "case 'pp-st-done':"].forEach(function (c) { assert.ok(PREP_SRC.indexOf(c) > 0, c); });
  assert.ok(/sa === 'stage-hold'/.test(PREP_SRC) && /sa === 'stage-tbd'/.test(PREP_SRC) && /sa === 'stage-res-pick'/.test(PREP_SRC));
  assert.ok(PREP_SRC.indexOf('function refreshStages(id)') > 0 && /S\.stSeq = \+\+reqSeq/.test(PREP_SRC), 'S.seq와 따로 센다');
  assert.ok(/if \(kind === 'hold'\) \{/.test(PREP_SRC) && /function onStageHoldGo\(\)/.test(PREP_SRC));
  // 이 묶음(const HOLD_BTN ~ 기존 함수 openNextAsk 앞)만 본다. 금리 승인(12-06)도 이 묶음이 다루지만 단계 id 글자는 쓰지 않고 pt.isRatePre로만 가른다.
  const wblk = PREP_SRC.slice(PREP_SRC.indexOf('const HOLD_BTN = '), PREP_SRC.indexOf('function openNextAsk() {'));
  assert.ok(wblk.length > 1000 && !/RATE_PRE/.test(wblk) && /isRatePre/.test(wblk), '단계 id 글자 없이 pt.isRatePre로 가른다');
  assert.ok(/'\/approved-on'/.test(wblk) && /ui\('prep_detail', 'rate_date_save'\)/.test(wblk), '금리 승인 승인일 저장: …/approved-on, 버튼 id rate_date_save');
  const blk = PREP_SRC.slice(PREP_SRC.indexOf('function stageNow()'), PREP_SRC.indexOf('function syncTbd()'));
  assert.ok(!/confirm\(/.test(blk) && !/\d+\s*단계/.test(blk.replace(/\/\/.*$/gm, '')), 'confirm() 없음, 코드에 단계 번호 없음');
});

test('배선(정적, 검토 반영): loadDetail이 재조회를 무효화·비대상 창은 단계 대조·403은 창을 닫는다·결과 성공은 고르는 중인 값을 지운다', function () {
  const ldAt = PREP_SRC.indexOf('function loadDetail(id, o) {');
  const ld = PREP_SRC.slice(ldAt, ldAt + 400);   // 함수 첫머리(토큰 만드는 자리)만
  assert.ok(/S\.stSeq = \+\+reqSeq/.test(ld), 'loadDetail 시작에서 진행 중인 refreshStages 응답을 무효화');
  const go = PREP_SRC.slice(PREP_SRC.indexOf('function onStageHoldGo() {'), PREP_SRC.indexOf('function onStageDate() {'));
  assert.ok(/n\.s\.cd !== S\.askKey/.test(go) && go.indexOf('closeAskBox()') >= 0 && go.indexOf('n.s.cd !== S.askKey') < go.indexOf('stageHoldSave(to)'), '창을 연 뒤 단계가 바뀌면 저장하지 않고 닫는다');
  const dn = PREP_SRC.slice(PREP_SRC.indexOf('function onStageDoneGo() {'), PREP_SRC.indexOf('function stageSecToggle(t) {'));
  assert.ok(/e\.status === 403/.test(dn), '완료 창에서 403도 본문 오류로');
  const rs = PREP_SRC.slice(PREP_SRC.indexOf('function onStageResult(clear) {'), PREP_SRC.indexOf('function onStageDoneGo() {'));
  assert.ok(/delete S\.st\.res\[key\]/.test(rs) && !/S\.st\.res\[key\] = ''/.test(rs), '등록·지우기 성공 때는 키를 지워 서버 값이 보이게');
});
