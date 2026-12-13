// 협약 성과 '제안 진행' 칸 — 추진 단계 용어(12-13). 서버 case_status 우선, 없으면 상태 코드로 가장 가까운 단계, 근거 없으면 기존 표시.
const test = require('node:test');
const assert = require('node:assert');
const results = require('../js/results.js');

function cell(prep) { return results.prepCell({ prep: prep }); }

test('prepCell: case_status 가 내부 상태 이름보다 우선(손 체크 반영)', function () {
  const base = { kind: 'ACTIVE', state_cd: 'WRITING', state_name: '작성 진행 중' };
  assert.deepStrictEqual(cell(Object.assign({ case_status: 'CONTRACTED' }, base)), { text: '협약 완료', mut: false });
  assert.deepStrictEqual(cell(Object.assign({ case_status: 'DROPPED' }, base)), { text: '탈락', mut: false });
  assert.deepStrictEqual(cell(Object.assign({ case_status: 'UNSIGNED' }, base, { kind: 'CANCELLED', state_cd: 'CANCELLED' })), { text: '협약 무산', mut: false });
  assert.deepStrictEqual(cell(Object.assign({ case_status: 'STOPPED' }, base, { kind: 'CANCELLED' })), { text: '제안 중단', mut: false });
});

test('prepCell: 진행 중(ACTIVE)은 추진 단계 이름, 내부 상태 이름을 쓰지 않는다', function () {
  assert.strictEqual(cell({ kind: 'ACTIVE', case_status: 'ACTIVE', state_cd: 'WRITING', state_name: '작성 진행 중' }).text, '제안 준비');
  assert.strictEqual(cell({ kind: 'ACTIVE', case_status: 'ACTIVE', state_cd: 'CONFIRMED', state_name: '확정' }).text, '공고 전');
});

test('prepCell: case_status 가려짐(null)·모르는 코드는 기존 표시 유지', function () {
  assert.strictEqual(cell({ kind: 'ACTIVE', case_status: null, state_cd: 'SUBMITTED', state_name: '제출 완료' }).text, '제출 완료');
  assert.deepStrictEqual(cell({ kind: 'ACTIVE', state_cd: 'X' }), { text: '—', mut: true });
  assert.deepStrictEqual(cell({ kind: 'CANCELLED', case_status: null }), { text: '제안 중단', mut: false });
  assert.deepStrictEqual(cell({ kind: 'NONE', case_status: 'NONE' }), { text: '제안 없음', mut: true });
});
