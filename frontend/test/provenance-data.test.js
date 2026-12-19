'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const crypto = require('node:crypto');
const filenames = ['institutions.js', 'institutions_nonmuni.js', 'kb-verified.js'];
function load() {
  const context = { window: {} };
  vm.createContext(context);
  filenames.forEach(name => vm.runInContext(fs.readFileSync(path.join(__dirname, '../data', name), 'utf8'), context));
  return context.window;
}
const data = load();
function withoutProvenance(value) {
  if (Array.isArray(value)) return value.map(withoutProvenance);
  if (value && typeof value === 'object') return Object.fromEntries(Object.keys(value).filter(k => k !== 'provenance').sort().map(k => [k, withoutProvenance(value[k])]));
  return value;
}
// Baseline captured before NEXT 210; only the three exact bracket label substitutions applied.
// Hashes cover every exported fact, URL, date, bank, status and expanded CONFIRM_NOTE string.
test('NEXT 210 preserves all baseline records and facts after label normalization', () => {
  const baseline = {
    institutions: [264, 'e9193037a0eb6743a0a6b1cee9341d97730aeee04a651a0879052347c8fbb05b'],
    institutionsNonMuni: [176, '1b6f47fd3d1d36837a0317115658859728d715e0625b0b06b79e1f620ae6cc29'],
    KB_VERIFIED: [16, '3ac22b70188e53e8720e9d4ed6527c0c0c6036471873f4f958005d831493b95a'],
    KB_NEXT: [7, 'be1e5b2505e17ef5a6ac91edeb42d104798be7d47eb496b84911b8343e9dbddb']
  };
  Object.entries(baseline).forEach(([key, [count, hash]]) => {
    assert.equal(data[key].length, count, key);
    assert.equal(crypto.createHash('sha256').update(JSON.stringify(withoutProvenance(data[key]))).digest('hex'), hash, key + ' facts changed');
  });
});
test('old explicit labels are replaced without mixed terminology', () => {
  filenames.forEach(name => assert.doesNotMatch(fs.readFileSync(path.join(__dirname, '../data', name), 'utf8'), /\[(?:검색 추정|뉴스 기사|AI 추정·뉴스 기사)\]/));
});
test('KB metadata has a source for each separate fact and stays read only', () => {
  const kinds = new Set(['OFFICIAL_STATISTICS', 'OFFICIAL_NOTICE', 'NEWS_SEARCH', 'AI_ESTIMATE', 'UNKNOWN']);
  [...data.KB_VERIFIED, ...data.KB_NEXT].forEach(entry => {
    assert.deepEqual(Object.keys(entry.provenance).sort(), ['current_bank', 'current_period', 'next_bank', 'next_period', 'notice']);
    Object.values(entry.provenance).forEach(fact => {
      assert.ok(kinds.has(fact.kind));
      assert.equal(typeof fact.evidence, 'string');
      assert.ok(fact.evidence.length > 0);
      assert.equal(typeof fact.reference, 'string');
    });
  });
  data.KB_VERIFIED.forEach(entry => {
    assert.equal(entry.provenance.current_bank.kind, 'OFFICIAL_STATISTICS');
    assert.equal(entry.provenance.current_period.kind, 'OFFICIAL_STATISTICS');
  });
});
test('official notice presence does not promote a reported next bank or period', () => {
  const current = name => data.KB_VERIFIED.find(e => e.name === name).provenance;
  for (const name of ['광진구청', '동대문구청', '동작구청']) {
    assert.equal(current(name).notice.kind, 'OFFICIAL_NOTICE');
    assert.equal(current(name).next_bank.kind, 'NEWS_SEARCH');
  }
  assert.equal(current('노원구청').next_bank.kind, 'NEWS_SEARCH');
  assert.equal(current('노원구청').notice.kind, 'UNKNOWN');
  assert.equal(current('부산 동구청').next_bank.kind, 'OFFICIAL_NOTICE');
  assert.equal(current('부산 동구청').next_period.kind, 'OFFICIAL_NOTICE');
  assert.equal(current('동대문구청').next_period.kind, 'NEWS_SEARCH');
  assert.equal(current('동작구청').next_period.kind, 'AI_ESTIMATE');
  const next = name => data.KB_NEXT.find(e => e.name === name).provenance;
  for (const name of ['강북구청', '영등포구청']) {
    assert.equal(next(name).next_bank.kind, 'NEWS_SEARCH');
    assert.equal(next(name).next_period.kind, 'AI_ESTIMATE');
    assert.equal(next(name).notice.kind, 'OFFICIAL_NOTICE');
  }
  assert.equal(next('성북구청').next_bank.kind, 'AI_ESTIMATE');
  assert.equal(next('성북구청').next_period.kind, 'OFFICIAL_NOTICE');
  assert.match(next('성북구청').next_period.evidence, /계획/);
  assert.equal(next('전북대학교병원').current_bank.kind, 'UNKNOWN');
  assert.match(next('전북대학교병원').next_bank.evidence, /우선협상.*본계약 미확인/);
});

// Classification is internal audit metadata, not a write payload or an export field.
test('read-only provenance metadata stays out of exports and API writes', () => {
  const exporter = require('../js/export.js');
  const serverdata = require('../js/serverdata.js');
  const rec = { name: '검증 기관', region: '11', type: '지자체', provenance: data.KB_VERIFIED[0].provenance };
  const plain = { name: '검증 기관', region: '11', type: '지자체' };
  assert.equal(exporter.serializeInstitutions([rec]), exporter.serializeInstitutions([plain]));
  assert.deepEqual(serverdata.toServerRow(rec), serverdata.toServerRow(plain));
});
