import test from 'node:test';
import assert from 'node:assert/strict';
import { loadManifest, refsOf, targetOf } from './build-targets.mjs';

test('existing NEXT208 inventory has 18 municipal and 18 nonmunicipal targets, Hadong deferred', () => {
  const m = loadManifest();
  assert.equal(m.targets.length, 36);
  assert.equal(m.targets.filter(t => t.kind === '지자체').length, 18);
  assert.equal(m.targets.filter(t => t.kind !== '지자체').length, 18);
  assert.equal(m.deferred.length, 1);
  assert.equal(m.deferred[0].name, '하동군청');
  assert.equal(m.targets.filter(t => t.priority === 1).length, 5);
  assert.ok(m.targets.every(t => t.current_round_verified === false && t.review_status === 'NOT_REQUERIED'));
  assert.equal(new Set(m.targets.map(t => t.institution_id)).size, 36);
});
test('notice number AND order preserved, unrelated hosts and malformed references rejected', () => {
  const u = 'https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=R26BK01831048&bidPbancOrd=';
  assert.deepEqual(refsOf([u+'000',u+'001',u+'000']).map(r => r.bid_ord), ['000','001']);
  assert.deepEqual(refsOf([u+'invalid',u.replace('www.g2b.go.kr','evil.example')+'000']), []);
  assert.deepEqual(refsOf([u.replace('www.g2b.go.kr','www.g2b.go.kr:444')+'000']), []);
  const safe = refsOf([u+'000&token=never-copy#contact']);
  assert.equal(safe[0].source_url, u+'000');
});
test('aliases are explicit legal-prefix variants; similarly named institutions are not merged', () => {
  const a = targetOf({ name: '(재)연구개발특구진흥재단', type: '공공기관', g2bCode: 'B552947' }, 'nonmuni', new Map());
  assert.deepEqual(a.aliases, ['(재)연구개발특구진흥재단','연구개발특구진흥재단']);
  const k = targetOf({ name: '한국과학기술기획평가원', type: '공공기관', g2bCode: 'Z001312' }, 'nonmuni', new Map());
  assert.ok(!k.aliases.includes('한국산업기술기획평가원'));
});
