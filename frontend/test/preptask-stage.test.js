'use strict';
const test = require('node:test');
const assert = require('node:assert');
const pt = require('../js/preptask.js');
const G = pt.T.stg;
function stepOf(id) { return pt.STEPS.filter(function (s) { return s.id === id; })[0]; }

test('stageKind·stageOf·meetingName: 세 단계만, id로 가른다', function () {
  assert.strictEqual(pt.stageKind(stepOf('BOARD_DOC')), 'BOARD');
  assert.strictEqual(pt.stageKind(stepOf('FIN_COMMITTEE')), 'COMMITTEE');
  assert.strictEqual(pt.stageKind(stepOf('BIZ_COMMITTEE')), 'COMMITTEE');
  assert.strictEqual(pt.stageKind(stepOf('PROFIT')), '');
  const v = { stages: { BOARD: { hold_cd: 'TARGET' }, FIN_COMMITTEE: { hold_cd: 'UNKNOWN' }, PROFIT: { hold_cd: 'TARGET' }, BIZ_COMMITTEE: 'x' } };
  assert.strictEqual(pt.stageOf(v, stepOf('BOARD_DOC')).hold_cd, 'TARGET');
  assert.strictEqual(pt.stageOf(v, stepOf('FIN_COMMITTEE')).hold_cd, 'UNKNOWN');
  assert.strictEqual(pt.stageOf(v, stepOf('PROFIT')), null, '세 단계가 아니면 stages에 키가 있어도 null');
  assert.strictEqual(pt.stageOf(v, stepOf('BIZ_COMMITTEE')), null, '객체가 아니면 null');
  assert.strictEqual(pt.stageOf(null, stepOf('BOARD_DOC')), null);
  assert.strictEqual(pt.stageOf({}, stepOf('BOARD_DOC')), null);
  assert.deepStrictEqual(['BOARD_DOC', 'FIN_COMMITTEE', 'BIZ_COMMITTEE'].map(function (id) { return pt.meetingName(stepOf(id)); }), ['이사회', '금리승인', '출연금심의위원회']);
  assert.deepStrictEqual(pt.COMMITTEE_FILES.FIN_COMMITTEE, { doc: 'FIN_DOC', res: 'FIN_RES' });
});

test('stageOpenSecs: 이사회 1→2, 2→3·4·5(5 개최 결과 확인 = 결과 등록 + 부서별 확인) / 위원회 1→2·3·4(미정 저장도 연다)', function () {
  const B = function (o) { return pt.stageOpenSecs('BOARD', Object.assign({ date: false, mat_check: false, result: false, cells: false }, o)); };
  assert.deepStrictEqual(B({}), { date: true, doc: false, add: false, script: false, result: false });
  assert.deepStrictEqual(B({ date: true }), { date: true, doc: true, add: false, script: false, result: false });
  assert.deepStrictEqual(B({ date: true, mat_check: true }), { date: true, doc: true, add: true, script: true, result: true });
  assert.strictEqual(B({ date: true, mat_check: true, result: true }).marks, undefined, '부서별 확인은 따로 열리지 않고 구획 5 안에 있다');
  assert.strictEqual(B({ result: true }).doc, true, '뒤 구획이 끝나 있으면 앞 구획을 닫지 않는다');
  const C = function (o, mt) { return pt.stageOpenSecs('COMMITTEE', Object.assign({ date: false, sheet: false }, o), mt); };
  assert.deepStrictEqual(C({}), { date: true, sheet: false, add: false, result: false });
  assert.deepStrictEqual(C({ date: true }), { date: true, sheet: true, add: true, result: true });
  assert.strictEqual(C({}, { date: null, tbd: true }).sheet, true, '개최일자를 미정으로 저장해도 승인안은 연다(구획 1은 끝나지 않음)');
  assert.strictEqual(C({ sheet: true }).result, true, '뒤 구획이 끝나 있으면 닫지 않는다');
  assert.strictEqual(pt.stageOpenSecs('BOARD', null).date, true);
});

test('holdLocks: 서버 block 코드·확인 필요 막힘 추정·이사회 건 상태(C1)', function () {
  const v = { state_cd: 'IN_PROGRESS' };
  const b = function (o) { return Object.assign({ hold_cd: 'TARGET', block_non_target: null, done: false, mat_check: { material_id: null } }, o); };
  assert.deepStrictEqual(pt.holdLocks('BOARD', b(), v), { TARGET: '', NON_TARGET: '', UNKNOWN: '' });
  assert.strictEqual(pt.holdLocks('BOARD', b({ block_non_target: 'BOARD_DOC_DRAFT' }), v).NON_TARGET, G.block.BOARD_DOC_DRAFT);
  assert.strictEqual(pt.holdLocks('BOARD', b({ block_non_target: 'NEW_CODE' }), v).NON_TARGET, G.blockDefault);
  assert.strictEqual(pt.holdLocks('BOARD', b({ mat_check: { material_id: 5 } }), v).UNKNOWN, G.noUnknown);
  assert.strictEqual(pt.holdLocks('COMMITTEE', b({ result: { result_cd: 'PASSED' }, block_non_target: 'COMMITTEE_RESULT_SET' }), v).NON_TARGET, G.block.COMMITTEE_RESULT_SET);
  assert.strictEqual(pt.holdLocks('COMMITTEE', b({ done: true }), v).UNKNOWN, G.noUnknown);
  assert.strictEqual(pt.holdLocks('COMMITTEE', b({ sheets: [{ set_no: 1 }] }), v).UNKNOWN, G.noUnknown, '승인안이 있으면 확인 필요로 못 돌린다');
  assert.strictEqual(pt.holdLocks('BOARD', b(), { state_cd: 'APPROVAL_PENDING' }).NON_TARGET, G.planLocked);
  const nt = pt.holdLocks('BOARD', b({ hold_cd: 'NON_TARGET' }), { state_cd: 'WRITING' });
  assert.deepStrictEqual([nt.TARGET, nt.UNKNOWN, nt.NON_TARGET], [G.planLocked, G.planLocked, '']);
  assert.strictEqual(pt.holdLocks('COMMITTEE', b(), { state_cd: 'WRITING' }).NON_TARGET, '', '위원회는 건 상태와 무관');
});

test('stageErrText: 코드 → 문구, 모르는 코드는 상태 번호', function () {
  const t = pt.stageErrText;
  assert.strictEqual(t('hold', 0, '', null), G.err.net);
  assert.strictEqual(t('hold', 503, '', null), G.err.net);
  assert.strictEqual(t('hold', 401, '', null), require('../js/prep.js').T.login);
  assert.strictEqual(t('hold', 403, '', null), require('../js/prepboard.js').T.infoNotMine);
  assert.strictEqual(t('result', 413, '', null), G.err.tooLong);
  assert.strictEqual(t('result', 422, '', null), G.err.pii);
  assert.strictEqual(t('hold', 400, 'UI_ID_REQUIRED', {}), G.err.ui);
  assert.strictEqual(t('result', 400, 'MEETING_DATE_REQUIRED', {}), G.err.meetDate);
  assert.strictEqual(t('date', 400, 'BAD_DATE', {}), G.err.badDate);
  assert.strictEqual(t('mat', 400, 'BAD_MATERIAL', {}), G.err.badMat);
  assert.strictEqual(t('result', 400, 'BAD_VALUE', {}), G.err.agenda);
  assert.strictEqual(t('hold', 400, 'BAD_VALUE', {}), '처리하지 못했습니다 (400)');
  ['STALE_STAGE', 'STALE_PLAN'].forEach(function (c) { assert.strictEqual(t('hold', 409, c, {}), G.err.stale); });
  assert.strictEqual(t('hold', 409, 'STATE_CHANGED', {}), G.err.stateChanged);
  assert.strictEqual(t('hold', 409, 'CASE_CLOSED', {}), G.err.closed);
  assert.strictEqual(t('hold', 409, 'PLAN_LOCKED', {}), G.planLocked);
  assert.strictEqual(t('hold', 409, 'HAS_RECORDS', {}), G.noUnknown);
  assert.strictEqual(t('date', 409, 'HOLD_UNKNOWN', {}), G.err.holdUnknown);
  assert.strictEqual(t('date', 409, 'STAGE_NON_TARGET', {}), G.err.nonTarget);
  assert.strictEqual(t('date', 409, 'RESULT_SET', {}), G.err.resultSet);
  assert.strictEqual(t('mat', 409, 'STALE_MATERIAL', {}), G.err.staleMat);
  assert.strictEqual(t('hold', 409, 'BOARD_DOC_IN_FLIGHT', {}), G.block.BOARD_DOC_IN_FLIGHT);
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['date', 'result', 'x'] }),
    '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 1 개최일자, 5 개최 결과 확인.');
  assert.strictEqual(t('done', 409, 'SECTIONS_OPEN', { open_sections: ['result', 'cells'] }),
    '아직 끝내지 않은 구획이 있어 완료로 표시하지 못했습니다: 5 개최 결과 확인, 2 이사회 자료 준비(부서별 확인).');
  assert.strictEqual(t('hold', 409, 'WHAT', {}), '처리하지 못했습니다 (409)');
  assert.strictEqual(t('hold', 418, '', null), '처리하지 못했습니다 (418)');
});

test('문구: 조사·단계 번호 없음·한 낱말 비대상', function () {
  assert.strictEqual(G.closedLine('이사회'), '이 건에서 이사회를 열지 않습니다.');
  assert.strictEqual(G.closedLine('금리승인'), '이 건에서 금리승인을 열지 않습니다.');
  assert.strictEqual(G.live.hold('이사회', 'TARGET'), '이사회 대상여부를 대상으로 저장했습니다. 구획 1 개최일자가 열렸습니다.');
  assert.strictEqual(G.live.hold('이사회', 'NON_TARGET'), '이사회 대상여부를 비대상으로 저장했습니다.');
  assert.strictEqual(G.live.hold('이사회', 'UNKNOWN'), '이사회 대상여부를 확인 필요로 저장했습니다.');   // 12-12 조사 정리 — '(으)로' 대신 받침에 맞게
  assert.strictEqual(G.live.date('2 이사회 자료 준비'), '개최일자를 저장했습니다. 2 이사회 자료 준비가 열렸습니다.');
  assert.ok(G.live.date('5 금리승인 결과 등록·문서 보관').indexOf('보관이 열렸습니다.') > 0);
  assert.strictEqual(G.live.done('이사회 개최 준비 및 결과'), '이사회 개최 준비 및 결과를 완료로 표시했습니다.');
  assert.strictEqual(G.live.result('이사회', '가결'), '이사회 결과를 가결로 등록했습니다.');
  assert.ok(G.c2Body('금리승인', '출연금심의위원회').indexOf('\'금리승인\'을 완료로 표시하고') === 0);
  assert.strictEqual(G.closedCells(3), '제안 준비 현황 표의 부서별 칸 3개도 비대상으로 보입니다.');
  const all = JSON.stringify(G) + G.progress(4, 1) + G.unknownGuide('이사회');
  assert.ok(all.indexOf('대상 아님') < 0, '새 문구에 대상 아님 없음');
  assert.ok(!/\d+\s*단계/.test(all), '문구에 단계 번호가 없다(J19)');
  assert.ok(pt.T.cond.stageBoard.indexOf('3개') > 0 && pt.T.cond.stageBoard.indexOf('5 개최 결과 확인') > 0 && pt.T.cond.stageCommittee.indexOf('2개') > 0);
});

test('holdAskHtml(C1): 제목·본문·[닫기] 다음 .ts-go [비대상으로 바꾸기]', function () {
  const h = pt.holdAskHtml(stepOf('BIZ_COMMITTEE'));
  assert.ok(h.indexOf('<h3 id="ts-ask-t">출연금심의위원회 비대상</h3>') > 0);
  assert.ok(h.indexOf('이 건에서 출연금심의위원회를 열지 않는 것으로 기록합니다.') > 0);
  assert.ok(/<button type="button" id="pp-nx-no">닫기<\/button><button type="button" id="pp-st-hold" class="ts-go">비대상으로 바꾸기<\/button>/.test(h));
  assert.ok(/role="dialog" aria-modal="true"/.test(h));
});
