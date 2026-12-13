'use strict';
// 12-14 결정: 제안서 작성기한(PROPOSAL)은 공고 마감일보다 엄격히 이전(같은 날 불가).
const test = require('node:test');
const assert = require('node:assert');
const pt = require('../js/preptask.js');

function pd(plan, final) {
  return { state: 'ok', d: { can_edit: true, steps: [{ step_cd: 'PROPOSAL', plan_date: plan, rev_no: 1 }],
    final_submit_due: { plan_date: final, rev_no: 1, can_edit: true } } };
}
const MSG = '제안서 작성기한은 공고 마감일보다 앞선 날짜여야 합니다.';

test('공고 마감일이 있으면 #pd-date 에 max = 전날, 없으면 max 없음', function () {
  const h = pt.dueBoxHtml({ pd: pd('2026-12-10', '2026-12-15') });
  assert.ok(/<input id="pd-date" type="date" value="2026-12-10" max="2026-12-14"/.test(h));
  assert.ok(pt.dueBoxHtml({ pd: pd('2026-12-10', '') }).indexOf('max=') < 0);
  assert.strictEqual(pt.prevDay('2026-03-01'), '2026-02-28');
  assert.strictEqual(pt.prevDay('2027-01-01'), '2026-12-31');
});

test('작성기한이 공고 마감일과 같거나 늦으면 #pd-late 띠, 앞서면 없음', function () {
  [['2026-12-15', '2026-12-15'], ['2026-12-18', '2026-12-15']].forEach(function (c) {
    const h = pt.dueBoxHtml({ pd: pd(c[0], c[1]) });
    assert.ok(h.indexOf('id="pd-late" role="status"') > 0 && h.indexOf(pt.T.p4.dueLate) > 0, c.join('/'));
  });
  assert.ok(pt.dueBoxHtml({ pd: pd('2026-12-14', '2026-12-15') }).indexOf('pd-late') < 0);
});

test('400 DUE_AFTER_OFFICIAL 은 서버 문구 우선, 없으면 사전 문구', function () {
  assert.strictEqual(pt.T.p4.dueAfterOfficial, MSG);
  assert.strictEqual(pt.stageErrText('date', 400, 'DUE_AFTER_OFFICIAL', { code: 'DUE_AFTER_OFFICIAL', message: '서버 문구' }, null), '서버 문구');
  assert.strictEqual(pt.stageErrText('date', 400, 'DUE_AFTER_OFFICIAL', { code: 'DUE_AFTER_OFFICIAL' }, null), MSG);
  assert.strictEqual(pt.stageErrText('date', 400, 'DUE_AFTER_OFFICIAL', null, null), MSG);
});

test('작성기한 저장 오류는 #pd-err, 공고 마감 저장 오류는 #pd-final-err 에 그린다', function () {
  const a = pt.dueBoxHtml({ pd: Object.assign(pd('2026-12-15', '2026-12-15'), { err: MSG }) });
  assert.ok(a.indexOf('id="pd-err" role="alert">' + MSG) > 0);
  const b = pt.dueBoxHtml({ pd: Object.assign(pd('2026-12-15', '2026-12-15'), { finalErr: MSG }) });
  assert.ok(b.indexOf('id="pd-final-err" role="alert">' + MSG) > 0);
});
