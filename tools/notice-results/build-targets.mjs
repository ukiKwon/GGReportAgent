#!/usr/bin/env node
// NEXT208: reproducible existing-data inventory. Never certifies a result or writes product data.
import { readFileSync, writeFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { fileURLToPath, pathToFileURL } from 'node:url';
import path from 'node:path';
import { loadRecords, makeId, parseSeoulIds } from '../../kgi-ggreport-web/tools/db/gen-seed-institutions.mjs';

const ROOT = fileURLToPath(new URL('../../', import.meta.url));
const PRIORITY = new Set(['(재)연구개발특구진흥재단','한국체육대학교','한국섬진흥원','강원특별자치도영월의료원','국립강원전문과학관']);
export function refsOf(sources) {
  const refs = new Map();
  for (const line of sources || []) for (const text of String(line).match(/https?:\/\/[^\s<>"']+/g) || []) {
    let url; try { url = new URL(text.replace(/[).,]+$/, '')); } catch { continue; }
    if (url.protocol !== 'https:' || url.hostname !== 'www.g2b.go.kr' || url.port || url.username || url.password) continue;
    const no = url.searchParams.get('bidPbancNo'), ord = url.searchParams.get('bidPbancOrd');
    if (!/^[A-Za-z0-9]{8,30}$/.test(no || '') || !/^\d{3}$/.test(ord || '')) continue;
    refs.set(no + ':' + ord, { bid_no: no, bid_ord: ord,
      source_url: `https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=${no}&bidPbancOrd=${ord}` });
  }
  return [...refs.values()].sort((a, b) => a.bid_no.localeCompare(b.bid_no) || a.bid_ord.localeCompare(b.bid_ord));
}
export function targetOf(record, kind, seoul) {
  const name = String(record.name), stripped = name.replace(/^(?:\(재\)|재단법인|의료법인)\s*/, '');
  return { institution_id: makeId(record, kind, seoul), name, kind: record.type || '지자체',
    region: record.region, g2b_code: record.g2bCode || null,
    aliases: [...new Set([name, stripped])], priority: PRIORITY.has(name) ? 1 : 2,
    notice_refs: refsOf(record.sources), current_round_verified: false,
    review_status: 'NOT_REQUERIED',
    route: kind === 'muni' ? 'EMINWON_OR_OFFICIAL_RESULT' : 'G2B_RESULTS_AND_OFFICIAL_BOARD' };
}
export function buildManifest(muni, nonmuni, seoul) {
  const targets = new Map(), deferred = [];
  for (const [records, kind] of [[muni, 'muni'], [nonmuni, 'nonmuni']]) for (const r of records) {
    if (!/담당자\s*확인\s*필요/.test((r.sources || []).join('\n'))) continue;
    const t = targetOf(r, kind, seoul);
    if (r.name === '하동군청') { if (!deferred.length) deferred.push({ ...t, reason: 'NEXT208 excludes Hadong: next notice already in progress; do not infer its result.' }); }
    else if (!targets.has(t.institution_id)) targets.set(t.institution_id, t);
  }
  return { version: 1, purpose: 'NEXT208_RESULT_REVIEW', targets: [...targets.values()].sort((a, b) => a.priority - b.priority || a.institution_id.localeCompare(b.institution_id)), deferred,
    note: 'Existing-data inventory only. Notice references may cover different rounds. Award is not a contract; no product-data changes.' };
}
export function loadManifest(root = ROOT) {
  const files = ['frontend/data/institutions.js', 'frontend/data/institutions_nonmuni.js', 'kgi-ggreport-web/src/main/resources/db/oracle/003_seed_institutions.sql'];
  const input = files.map(f => readFileSync(path.join(root, f), 'utf8'));
  const result = buildManifest(loadRecords(input[0], 'institutions'), loadRecords(input[1], 'institutionsNonMuni'), parseSeoulIds(input[2]));
  result.input_sha256 = Object.fromEntries(files.map((f, i) => [f, createHash('sha256').update(input[i].replace(/\r\n/g, '\n')).digest('hex')]));
  return result;
}
if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  const output = process.argv[2];
  if (!output) throw new Error('Usage: node tools/notice-results/build-targets.mjs OUTPUT.json');
  const result = loadManifest();
  const target = path.resolve(output), relative = path.relative(ROOT, target);
  if (!relative.startsWith('..' + path.sep) && relative !== '..') throw new Error('Output must be outside the Git checkout');
  writeFileSync(target, JSON.stringify(result, null, 2) + '\n', { flag: 'wx' });
  console.log(JSON.stringify({ targets: result.targets.length, nonmunicipal: result.targets.filter(t => t.kind !== '지자체').length, deferred: result.deferred.length, notice_refs: result.targets.reduce((n, t) => n + t.notice_refs.length, 0) }));
}
