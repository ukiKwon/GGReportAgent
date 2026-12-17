#!/usr/bin/env node
// NEXT206: 번들 자료의 표본 가능성 점검. 날짜를 예측하거나 원본·DB를 수정하지 않는다.
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { fileURLToPath, pathToFileURL } from 'node:url';
import path from 'node:path';
import vm from 'node:vm';

const ROOT = fileURLToPath(new URL('../../', import.meta.url));
const FILES = ['institutions.js', 'institutions_nonmuni.js', 'lofin-2026.js'];
const keyOf = r => `${r.region || ''}|${r.name || ''}`;
export function day(value) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const parsed = new Date(`${value}T00:00:00Z`);
  return Number.isFinite(parsed.getTime()) && parsed.toISOString().slice(0, 10) === value ? value : null;
}

// 근거 문장의 '기준일=' 이름표만 분류한다. 뒤에 함께 적힌 선정 결과를 게시일로 읽지 않는다.
export function basisOf(text = '') {
  const match = text.match(/^\s*(?:\*\*)?기준일\s*=\s*([^（(—:\n]+)/);
  if (!match) return 'UNKNOWN';
  const label = match[1].trim();
  if (/예정|추정|계획일/.test(label)) return 'PLANNED_OR_ESTIMATED';
  if (/결과|선정|체결|심의|보도|발표|마감|접수|지정일/.test(label)) return 'OTHER_PROCEDURE';
  if (/지정\s*공고일/.test(label) && !/계획|신청|모집/.test(label)) return 'RESULT_OR_AMBIGUOUS';
  if (/재공고/.test(label)) return 'REANNOUNCEMENT';
  return /공고|공모/.test(label) ? 'NOTICE_DECLARED' : 'UNKNOWN';
}

export function announcementKey(record, date) {
  if (record.type === '법원') {
    for (const line of record.sources || []) {
      const m = line.match(/제(20\d{2})-(\d+)호/);
      if (m && m[1] === date.slice(0, 4)) return `court:${m[1]}-${m[2]}`;
    }
    // 같은 날짜라는 이유만으로 서로 다른 공고를 합치지 않는다.
  }
  const urls = (record.sources || []).flatMap(s => s.match(/https?:\/\/[^\s<>"']+/g) || []);
  const g2b = urls.find(s => /bidPbancNo=/.test(s));
  if (g2b) {
    try { const u = new URL(g2b); return `g2b:${u.searchParams.get('bidPbancNo')}:${u.searchParams.get('bidPbancOrd') || '000'}`; } catch { /* 아래 기관·날짜로 한정 */ }
  }
  return `institution:${keyOf(record)}:${date}`;
}

export function auditRecords(records, lofin = { rows: {} }) {
  const byKey = new Map(), conflicts = [];
  for (const record of records) {
    const key = keyOf(record), existing = byKey.get(key);
    if (existing) {
      for (const field of ['type', 'lastBid', 'contractEnd', 'term', 'contractExpiry']) {
        if (JSON.stringify(existing[field]) !== JSON.stringify(record[field])) conflicts.push({ key, field, first: existing[field] ?? null, duplicate: record[field] ?? null });
      }
    } else byKey.set(key, record);
  }
  const conflictKeys = new Set(conflicts.map(c => c.key));
  const rows = [];
  for (const [key, r] of byKey) {
    const sources = (r.sources || []).filter(s => typeof s === 'string');
    const basisLine = sources.find(s => /^\s*(?:\*\*)?기준일\s*=/.test(s)) || '';
    const basis = basisOf(basisLine);
    const basisClause = basisLine.split(/\s+[—–]\s+/)[0];
    const indirect = /따름|관할 추정|연도.{0,20}추정|근사|공고 예정일/.test(basisClause);
    const observations = [];
    const add = (date, field, evidence, quality) => {
      if (!day(date) || observations.some(o => o.date === date)) return;
      const title = evidence.match(/「([^」]+)」/)?.[1] || '';
      const primary = evidence.match(/^\s*(?:\*\*)?기준일\s*=[^(（—:\n]+(?:[（(][^）)]*[）)])?/)?.[0] || '';
      const stage = /재공고/.test(title + primary) ? 'REANNOUNCEMENT' : 'FIRST_OR_UNSPECIFIED';
      observations.push({ date, field, quality, stage, evidence, announcement: announcementKey(r, date) });
    };
    const currentNotice = r.confirmed === true && day(r.contractEnd);
    if (!currentNotice && !conflictKeys.has(key) && basis === 'NOTICE_DECLARED' && !indirect) add(r.lastBid, 'lastBid', basisLine, 'DECLARED_NOTICE');
    if (!conflictKeys.has(key) && r.confirmed === true && !indirect) {
      // confirmed는 기존 자료의 공고 표시다. 외부 원문을 새로 검증했다는 뜻이 아니다.
      const currentLine = sources.find(s => basisOf(s) === 'NOTICE_DECLARED') || basisLine;
      if (currentLine && basisOf(currentLine) === 'NOTICE_DECLARED') add(r.contractEnd, 'contractEnd', currentLine, 'DECLARED_NOTICE');
    }
    const textCandidates = [];
    for (const evidence of sources) {
      // 명시된 계획 날짜만 추출 후보로 남긴다. 날짜 전부를 회차 이력으로 취급하지 않는다.
      for (const m of evidence.matchAll(/(?:계획(?:\s*공고)?|이전\s*공고일)\s*[=:(]?\s*(20\d{2}-\d{2}-\d{2})/g)) {
        if (day(m[1]) && !observations.some(o => o.date === m[1]) && !textCandidates.some(o => o.date === m[1])) textCandidates.push({ date: m[1], evidence });
      }
    }
    const periods = (lofin.rows?.[key] || []).filter(p => day(p.start) && day(p.end));
    const pairs = [];
    for (const o of observations) {
      const ends = [...new Set(periods.filter(p => p.start <= o.date && o.date <= p.end).map(p => p.end))];
      // 새 약정 만료일을 지난 회차의 만료일로 역산하지 않는다. 현재 약정 기간 안의 공고만 연결한다.
      if (ends.length === 1) pairs.push({ notice: o.date, expiry: ends[0], daysBefore: (Date.parse(ends[0]) - Date.parse(o.date)) / 86400000, basis: 'LOFIN_PERIOD_CONTAINS_NOTICE' });
    }
    rows.push({ key, name: r.name, type: r.type, term: r.term ?? null,
      expiry: day(r.contractExpiry), expiryMonth: day(r.contractExpiry)?.slice(5, 7) || null,
      lastBid: r.lastBid ?? null, basis, indirect, conflict: conflictKeys.has(key),
      observations, textCandidates, pairs });
  }
  const summary = {};
  for (const r of rows) {
    const x = summary[r.type] ||= { institutions: 0, noticeInstitutions: 0, reannouncementDates: 0, declaredDates: 0, sourceDateCandidates: 0, pairedInstitutions: 0, pairedDates: 0, groups: {} };
    x.institutions++; x.noticeInstitutions += r.observations.length > 0 ? 1 : 0;
    x.declaredDates += r.observations.length; x.sourceDateCandidates += r.textCandidates.length;
    x.reannouncementDates += r.observations.filter(o => o.stage === 'REANNOUNCEMENT').length;
    x.pairedInstitutions += r.pairs.length > 0 ? 1 : 0; x.pairedDates += r.pairs.length;
    const group = `term=${r.term ?? '?'}|expiryMonth=${r.expiryMonth ?? '?'}`;
    const g = x.groups[group] ||= { institutions: 0, noticeInstitutions: 0, firstNoticeInstitutions: 0, announcementKeys: [] };
    g.institutions++; g.noticeInstitutions += r.observations.length > 0 ? 1 : 0;
    g.firstNoticeInstitutions += r.observations.some(o => o.stage !== 'REANNOUNCEMENT') ? 1 : 0;
    for (const o of r.observations) if (!g.announcementKeys.includes(o.announcement)) g.announcementKeys.push(o.announcement);
  }
  for (const s of Object.values(summary)) for (const group of Object.values(s.groups)) {
    // 사용자 12-17: 법원도 '법원 5곳' 기준. 공고 묶음 수를 표본 수로 대신하지 않는다.
    group.thresholdUnit = 'institution'; group.threshold = 5;
    group.quantityThresholdMet = group.firstNoticeInstitutions >= group.threshold;
  }
  return { rawRecords: records.length, institutions: rows.length, duplicateMapRows: records.length - rows.length, conflicts, summary, rows };
}

export function loadData(root = ROOT) {
  const context = vm.createContext({ window: {} }), inputs = [];
  for (const name of FILES) {
    const rel = `frontend/data/${name}`, data = readFileSync(path.join(root, rel), 'utf8');
    vm.runInContext(data, context, { filename: rel, timeout: 1500 });
    inputs.push({ file: rel, sha256: createHash('sha256').update(data).digest('hex') });
  }
  return { records: JSON.parse(JSON.stringify([...context.window.institutions, ...context.window.institutionsNonMuni])),
    lofin: JSON.parse(JSON.stringify(context.window.LOFIN_2026)), inputs };
}

function csvCell(v) { return `"${String(v ?? '').replaceAll('"', '""')}"`; }
function main() {
  const args = process.argv.slice(2);
  if (args.length && (args.length !== 2 || args[0] !== '--out')) throw new Error('사용법: node tools/notice-estimate/audit-samples.mjs [--out 출력폴더]');
  const { records, lofin, inputs } = loadData();
  const result = { inputs, ...auditRecords(records, lofin) };
  if (args.length) {
    const out = path.resolve(args[1]); mkdirSync(out, { recursive: true });
    writeFileSync(path.join(out, 'samples.json'), JSON.stringify(result, null, 2) + '\n');
    const fields = ['key', 'name', 'type', 'term', 'expiry', 'expiryMonth', 'lastBid', 'basis', 'indirect', 'conflict', 'noticeDates', 'announcementKeys', 'stages', 'sourceDateCandidates', 'pairedExpiries'];
    const csvRows = result.rows.map(r => ({ ...r,
      noticeDates: r.observations.map(o => o.date).join(';'),
      announcementKeys: r.observations.map(o => o.announcement).join(';'),
      stages: r.observations.map(o => o.stage).join(';'),
      sourceDateCandidates: r.textCandidates.map(o => o.date).join(';'),
      pairedExpiries: r.pairs.map(p => p.expiry).join(';') }));
    writeFileSync(path.join(out, 'institutions.csv'), '\uFEFF' + [fields.map(csvCell).join(','), ...csvRows.map(r => fields.map(k => csvCell(r[k])).join(','))].join('\n') + '\n');
  }
  console.log(JSON.stringify({ rawRecords: result.rawRecords, institutions: result.institutions,
    duplicateMapRows: result.duplicateMapRows, conflicts: result.conflicts, summary: result.summary }, null, 2));
}
if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) main();
