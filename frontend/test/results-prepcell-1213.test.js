// 협약 성과 '제안 진행' 열은 없앴다(12-13 사용자 결정). 서버가 prep 를 보내도 표에 내지 않는다.
const test = require('node:test');
const assert = require('node:assert');
const results = require('../js/results.js');

test('제안 진행 열 없음: prepCell 없고, 머리·줄에 prep 값이 나오지 않는다', function () {
  assert.strictEqual(results.prepCell, undefined);
  const it = { institution_id: 'nowon', institution_name: '노원구', region_code: 'R', result_cd: 'SUCCESS', prep: { kind: 'ACTIVE', case_status: 'CONTRACTED', state_name: '제출 완료' } };
  const h = results.rowHtml(it, { regionName: function () { return '서울'; }, canOpen: function () { return false; } });
  assert.ok(h.indexOf('협약 완료') < 0 && h.indexOf('제출 완료') < 0);
});
