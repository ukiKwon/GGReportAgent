import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { contextRows, loadContext, renderContext, sameContextStatements } from './seed-context.mjs';

test('duplicate map areas become one context; conflicting dates fail', () => {
  assert.deepEqual(contextRows([{ id: 'same', expiry: '2030-12-31' }, { id: 'same', expiry: '2030-12-31' }]), [{ id: 'same', expiry: '2030-12-31' }]);
  assert.throws(() => contextRows([{ id: 'same', expiry: '2030-12-31' }, { id: 'same', expiry: '2029-12-31' }]), /Conflicting/);
});
test('only exact existing context dates and safe IDs enter migration', () => {
  for (const expiry of ['2030', '2030-02-30', "2030-12-31'; DELETE"]) assert.throws(() => contextRows([{ id: 'valid', expiry }]));
  assert.throws(() => contextRows([{ id: "bad'", expiry: '2030-12-31' }]));
  assert.deepEqual(contextRows([{ id: 'unknown' }]), []);
});
test('paired SQL values are reproducible and fill only empty context, never historical training', () => {
  const data = loadContext(), sql = renderContext(data);
  assert.equal(data.rows.length, 240);
  assert.equal(new Set(data.rows.map(r => r.id)).size, 240);
  assert.equal(sql.match(/AND CONTRACT_EXPIRY IS NULL;/g).length, 240);
  assert.doesNotMatch(sql, /INSERT INTO|UPDATE NOTICE_OBSERVATION|INSERT.*NOTICE_OBSERVATION/);
  const artifacts = ['mysql', 'oracle'].map(dialect => readFileSync(new URL(`../../kgi-ggreport-web/src/main/resources/db/${dialect}/120_seed_notice_context.sql`, import.meta.url), 'utf8'));
  assert.equal(artifacts[0], artifacts[1]);
  for (const artifact of artifacts) assert.ok(sameContextStatements(artifact, sql));
});
test('UI-only source hash changes preserve immutable artifacts; SQL value changes still require a new version', () => {
  const old = "-- original input hash\nUPDATE INSTITUTIONS SET CONTRACT_EXPIRY='2030-12-31' WHERE INSTITUTION_ID='x' AND CONTRACT_EXPIRY IS NULL;\n";
  assert.ok(sameContextStatements(old, old.replace('original input hash', 'new label-only hash')));
  assert.equal(sameContextStatements(old, old.replace('2030-12-31', '2031-12-31')), false);
  assert.equal(sameContextStatements(old, old.replace('IS NULL', 'IS NOT NULL')), false);
});
