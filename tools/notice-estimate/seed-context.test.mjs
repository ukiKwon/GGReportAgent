import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { contextRows, loadContext, renderContext } from './seed-context.mjs';

test('duplicate map areas become one context; conflicting dates fail', () => {
  assert.deepEqual(contextRows([{ id: 'same', expiry: '2030-12-31' }, { id: 'same', expiry: '2030-12-31' }]), [{ id: 'same', expiry: '2030-12-31' }]);
  assert.throws(() => contextRows([{ id: 'same', expiry: '2030-12-31' }, { id: 'same', expiry: '2029-12-31' }]), /Conflicting/);
});
test('only exact existing context dates and safe IDs enter migration', () => {
  for (const expiry of ['2030', '2030-02-30', "2030-12-31'; DELETE"]) assert.throws(() => contextRows([{ id: 'valid', expiry }]));
  assert.throws(() => contextRows([{ id: "bad'", expiry: '2030-12-31' }]));
  assert.deepEqual(contextRows([{ id: 'unknown' }]), []);
});
test('paired SQL is reproducible and fills only empty context, never historical training', () => {
  const data = loadContext(), sql = renderContext(data);
  assert.equal(data.rows.length, 240);
  assert.equal(new Set(data.rows.map(r => r.id)).size, 240);
  assert.equal(sql.match(/AND CONTRACT_EXPIRY IS NULL;/g).length, 240);
  assert.doesNotMatch(sql, /INSERT INTO|UPDATE NOTICE_OBSERVATION|INSERT.*NOTICE_OBSERVATION/);
  for (const dialect of ['mysql', 'oracle']) assert.equal(readFileSync(new URL(`../../kgi-ggreport-web/src/main/resources/db/${dialect}/120_seed_notice_context.sql`, import.meta.url), 'utf8'), sql);
});
