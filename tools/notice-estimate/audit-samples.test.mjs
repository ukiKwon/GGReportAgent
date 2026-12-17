import test from 'node:test';
import assert from 'node:assert/strict';
import { auditRecords, basisOf, announcementKey, day, loadData } from './audit-samples.mjs';

const record = extra => ({ name: '예시기관', region: '11', type: '지자체', term: 4,
  lastBid: '2026-08-01', sources: ['기준일=공고일(계획 공고) — 이후 선정 결과 확인'], ...extra });

test('calendar dates and date purpose: result, agreement and planned dates are not notice observations', () => {
  assert.equal(day('2026-02-29'), null); assert.equal(day('2024-02-29'), '2024-02-29');
  assert.equal(basisOf('기준일=공고일(계획 공고) — 이후 선정 결과 확인'), 'NOTICE_DECLARED');
  for (const s of ['지정 결과 공고일', '지정 공고일', '약정 체결일', '입찰 공고 예정일']) assert.notEqual(basisOf(`기준일=${s}`), 'NOTICE_DECLARED');
  assert.equal(basisOf('이전 회차 기준일=공고일'), 'UNKNOWN');
  assert.equal(basisOf('기준일=법원행정처 정기 공고일(제2026-184호)'), 'NOTICE_DECLARED');
  assert.equal(auditRecords([record({ sources: ['기준일=법원행정처 정기 공고일(제2026-184호) — 이전 지정일은 근사'] })]).rows[0].observations.length, 1);
  assert.equal(auditRecords([record({ sources: ['기준일=공고일(금고 지정계획 재공고)'] })]).rows[0].observations[0].stage, 'REANNOUNCEMENT');
  assert.equal(auditRecords([record({ sources: ['기준일=공고일(2026-08-01, 기사): 재공고 09-01'] })]).rows[0].observations[0].stage, 'FIRST_OR_UNSPECIFIED');
});

test('map duplicates do not inflate institution samples; conflicting copies are excluded', () => {
  const r = record(), a = auditRecords([r, { ...r, subRegion: 'other-face' }]);
  assert.equal(a.institutions, 1); assert.equal(a.duplicateMapRows, 1);
  assert.equal(a.summary.지자체.noticeInstitutions, 1);
  const b = auditRecords([r, { ...r, lastBid: '2026-08-02' }]);
  assert.equal(b.conflicts.length, 1); assert.equal(b.summary.지자체.noticeInstitutions, 0);
});

test('court bundles share a key; unrelated announcements on the same date remain independent', () => {
  const a = record({ type: '법원', sources: ['기준일=정기 공고일(제2026-184호)'] });
  const b = { ...a, name: '다른법원' };
  assert.equal(announcementKey(a, a.lastBid), announcementKey(b, b.lastBid));
  assert.notEqual(announcementKey(a, a.lastBid), announcementKey({ ...b, sources: ['제2026-185호'] }, b.lastBid));
  assert.notEqual(announcementKey({ ...a, sources: [] }, a.lastBid), announcementKey({ ...b, sources: [] }, b.lastBid));
  const rows = Array.from({ length: 5 }, (_, i) => ({ ...a, name: `법원${i}`, term: 5, contractExpiry: '2030-12-31' }));
  const g = auditRecords(rows).summary.법원.groups['term=5|expiryMonth=12'];
  assert.equal(g.firstNoticeInstitutions, 5); assert.equal(g.announcementKeys.length, 1);
  assert.equal(g.thresholdUnit, 'institution'); assert.equal(g.quantityThresholdMet, true);
  const fewer = auditRecords(rows.slice(0, 4)).summary.법원.groups['term=5|expiryMonth=12'];
  assert.equal(fewer.quantityThresholdMet, false);
});

test('approximate years and inherited dates are excluded; source-only dates remain review candidates', () => {
  for (const text of ['기준일=공고일(연도는 기사일 기준 추정, 근사)', '기준일=공고일(본원 값 따름)']) {
    assert.equal(auditRecords([record({ sources: [text] })]).rows[0].observations.length, 0);
  }
  const a = auditRecords([record({ sources: ['기준일=공고일', '2022년 회차(계획 2022-08-18 → 결과 2022-10-27)'] })]);
  assert.deepEqual(a.rows[0].textCandidates.map(o => o.date), ['2022-08-18']);
  assert.equal(a.rows[0].observations.length, 1);
  const current = auditRecords([record({ lastBid: '2022-10-01', confirmed: true, contractEnd: '2026-08-01' })]);
  assert.deepEqual(current.rows[0].observations.map(o => o.date), ['2026-08-01']);
});

test('expiry pair uses an actual containing contract period, never subtracts term from a new expiry', () => {
  const r = record({ contractExpiry: '2030-12-31' });
  const a = auditRecords([r], { rows: { '11|예시기관': [{ start: '2023-01-01', end: '2026-12-31' }] } });
  assert.equal(a.rows[0].pairs[0].expiry, '2026-12-31');
  assert.equal(a.rows[0].pairs[0].daysBefore, 152);
  assert.equal(auditRecords([r]).rows[0].pairs.length, 0);
  const b = auditRecords([r], { rows: { '11|예시기관': [{ start: '2027-01-01', end: '2030-12-31' }] } });
  assert.equal(b.rows[0].pairs.length, 0);
});

test('actual bundle identity matches registry count without changing any source data', () => {
  const { records, lofin, inputs } = loadData(); const a = auditRecords(records, lofin);
  assert.equal(a.rawRecords, 440); assert.equal(a.institutions, 419);
  assert.equal(a.duplicateMapRows, 21); assert.deepEqual(a.conflicts, []);
  assert.equal(inputs.length, 3); assert.ok(inputs.every(i => /^[a-f0-9]{64}$/.test(i.sha256)));
});
