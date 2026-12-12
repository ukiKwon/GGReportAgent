// 화면 변경 타임랩스 빌드 — 의존성 없음.
//   node tools/timelapse/build.mjs
// 읽는 것: docs/design_history/index.html(전/후 장), git log -- frontend/(커밋 눈금), tools/timelapse/template.html
// 쓰는 것: docs/design_history/timelapse/index.html (오프라인 단일 파일)
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..', '..');
const SRC = path.join(ROOT, 'docs', 'design_history', 'index.html');
const TPL = path.join(HERE, 'template.html');
const OUT = path.join(ROOT, 'docs', 'design_history', 'timelapse', 'index.html');

// 화면 묶음 규칙 — 위에서부터 왼쪽 목록 순서. 장 제목(과 '화면' 표 첫 칸)·커밋 제목에 대어 본다.
const SCREENS = [
  ['home', '시작화면', /시작화면|첫 화면/],
  ['login', '로그인·소개 랜딩', /로그인 ?(화면|앞|임시|팝업)|랜딩/],
  ['board', '입찰 현황판 · 목표/관심 기관', /입찰 현황판|목표 기관|관심 ?기관|목표\/관심|목표·관심|선택 띠/],
  ['map', '입찰 공고 현황 · 지도', /지도|공고 ?현황|공고 진행|입찰 공고 대시보드|은행별 선정|전체 입찰건/],
  ['detail', '기관 상세(제안 준비)', /기관 상세|사전준비|제안 업무|위원회|제출서류|금액 승인|금리 ?승인|대상여부|잠금|담당자 지정|협약체결|협약서/],
  ['prep', '제안 준비 현황(대시보드)', /제안 준비 현황(?! ?(?:›|>|상세|기관 상세))|영업 추진 준비 ?> ?대시보드/],
  ['work', '작업함 · 제안서 확인', /작업함|제안팀|제안서 ?(점검|작업|확인|첨부)/],
  ['sched', '주요 일정 · 행사', /주요 ?일정|행사|달력/],
  ['approve', '결재함 · 결재', /결재함|승인 취소|결재 ?(줄이기|요청|건너뛰기)/],
  ['chief', '기관장 카드', /기관장/],
  ['bizplan', '기관 사업계획', /사업계획/],
  ['boarddoc', '이사회 자료 · 회의록', /이사회 자료|회의록|발표 대본/],
  ['perf', '협약 성과 · 금고 약정', /협약 성과|금고 약정|현재 금고 은행/],
  ['menu', '메뉴 · 사이드바', /메뉴|사이드바/],
  ['admin', '시스템 관리', /시스템 관리|사용자 관리|개설 신청|조직 개편/],
];
const COMMON = ['common', '공통 모양(색·글자·표·팝업)'];
const EXCLUDE = /에이전트 대시보드/; // kgi-report-web 화면이 아님

const decode = s => s.replace(/&nbsp;/g, ' ').replace(/&gt;/g, '>').replace(/&lt;/g, '<').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&amp;/g, '&');
const text = s => decode(s.replace(/<[^>]+>/g, ' ')).replace(/\s+/g, ' ').trim();

// start 위치의 <div ...> 와 짝이 맞는 </div> 바로 뒤 인덱스
function divEnd(html, start) {
  const re = /<div\b|<\/div>/g;
  re.lastIndex = start;
  let depth = 0, m;
  while ((m = re.exec(html))) {
    if (m[0] === '</div>') { if (--depth === 0) return re.lastIndex; } else depth++;
  }
  return html.length;
}
function innerOf(block) { return block.slice(block.indexOf('>') + 1, block.lastIndexOf('</div>')); }
function findDiv(html, marker, from = 0) {
  const i = html.indexOf(marker, from);
  if (i < 0) return null;
  const end = divEnd(html, i);
  return { start: i, end, block: html.slice(i, end) };
}
function paneBody(ba, colMarker) {
  const col = findDiv(ba, colMarker);
  if (!col) return '';
  const body = findDiv(col.block, '<div class="body">');
  return body ? innerOf(body.block).trim() : '';
}
// 원본 기준 상대 경로를 timelapse/ 기준으로
const rebase = s => s.replace(/(src|href)="\.\.\//g, '$1="../../').replace(/href="#/g, 'target="_blank" href="../index.html#');

function classify(str) {
  const hit = SCREENS.filter(([, , re]) => re.test(str)).map(([id]) => id);
  return hit.length ? hit.slice(0, 3) : [COMMON[0]];
}

function parseChapters(html) {
  const parts = html.split(/(?=<section class="ch")/).slice(1);
  const out = [];
  let lastDate = '';
  let skipped = 0;
  parts.forEach((raw, fileIdx) => {
    const sec = raw.slice(0, raw.indexOf('</section>') >= 0 ? raw.indexOf('</section>') : raw.length);
    const id = (sec.match(/id="([^"]+)"/) || [])[1] || 'ch' + fileIdx;
    const h2raw = (sec.match(/<h2>([\s\S]*?)<\/h2>/) || [])[1] || id;
    const h2 = text(h2raw);
    const date = (h2.match(/20\d\d-\d\d-\d\d/) || [])[0] || lastDate;
    lastDate = date;
    if (EXCLUDE.test(h2)) { skipped++; return; }
    const noM = h2.match(/^([①-⑳㉑-㉟㊱-㊿]|\d{1,3})\s+/);
    const cnum = (id.match(/^c(\d+)$/) || [])[1];
    const title = h2.replace(/^([①-⑳㉑-㉟㊱-㊿]|\d{1,3})\s+/, '')
      .replace(/\s*\((?:20\d\d-\d\d-\d\d|같은 날).*\)\s*$/, '').replace(/\s*·\s*20\d\d-\d\d-\d\d\s*$/, '').trim();

    let rest = sec.slice(sec.indexOf('</h2>') + 5);
    let why = '';
    const whyDiv = findDiv(rest, '<div class="why">');
    if (whyDiv) { why = text(innerOf(whyDiv.block)).replace(/^왜\s*[:：]\s*/, ''); rest = rest.slice(0, whyDiv.start) + rest.slice(whyDiv.end); }

    // 전/후 모형 쌍
    const pairs = [];
    for (;;) {
      const ba = findDiv(rest, '<div class="ba">');
      if (!ba) break;
      let head = rest.slice(0, ba.start), label = '';
      const h3 = head.match(/<h3>([\s\S]*?)<\/h3>\s*$/);
      if (h3) { label = text(h3[1]); head = head.slice(0, h3.index); }
      const pb = paneBody(ba.block, '<div class="col before">'), pa = paneBody(ba.block, '<div class="col after">');
      if (!pb && !pa) { // 전/후 칸이 없는 묶음(글·표만)은 덧붙임으로 남긴다
        rest = rest.slice(0, ba.start) + '<div class="ba x">' + rest.slice(ba.start + '<div class="ba">'.length);
        continue;
      }
      pairs.push({ label, b: rebase(pb), a: rebase(pa) });
      rest = head + rest.slice(ba.end);
    }

    // '화면|전|후' 표
    let screenCells = '';
    const tm = rest.match(/<table class="t">\s*<thead><tr><th>(?:화면|칸)<\/th><th>전<\/th><th>후<\/th>[\s\S]*?<\/table>/);
    let rows = [];
    if (tm) {
      rows = [...tm[0].matchAll(/<tr>\s*((?:<td[\s\S]*?<\/td>\s*)+)<\/tr>/g)].map(r => [...r[1].matchAll(/<td[^>]*>([\s\S]*?)<\/td>/g)].map(c => c[1]));
      screenCells = rows.map(r => text(r[0] || '')).join(' / ');
      if (!why && rows[0] && rows[0][3]) why = text(rows[0][3]);
    }
    let synthetic = false;
    if (!pairs.length) {
      synthetic = true;
      const card = (l, v) => `<div class="card">${l ? `<span class="hint12">${l}</span><br>` : ''}${v}</div>`;
      const prose = rest.match(/전:\s*([\s\S]*?)\s*후:\s*([\s\S]*?)<\/p>/);
      if (rows.length) {
        pairs.push({ label: '', b: rebase(`<div class="mock">${rows.map(r => card(r[0], r[1] || '')).join('')}</div>`), a: rebase(`<div class="mock">${rows.map(r => card(r[0], r[2] || '')).join('')}</div>`) });
        rest = rest.replace(tm[0], '');
      } else if (prose) {
        pairs.push({ label: '', b: rebase(`<div class="mock">${card('', prose[1])}</div>`), a: rebase(`<div class="mock">${card('', prose[2])}</div>`) });
        rest = '';
      } else {
        pairs.push({ label: '', b: '<div class="mock"><p class="hint12">전 모형 없음</p></div>', a: rebase(`<div class="mock">${rest}</div>`) });
        rest = '';
      }
    }
    const extra = text(rest) || /<img/.test(rest) ? rebase(rest.trim()) : '';
    const nums = (sec.match(/class="(?:num (?:good|bad)|(?:good|bad) num|good|bad)"/g) || []).length;
    const important = /<table/.test(extra) || nums >= 2;
    const hashes = [...new Set((text(sec).match(/\b[0-9a-f]{7,10}\b/g) || []).filter(h => /\d/.test(h) && /[a-f]/.test(h)))];
    out.push({
      id, no: cnum ? Number(cnum) : null, noLabel: cnum || (noM ? noM[1] : ''), date, title, why,
      screens: classify(decode(title) + ' ' + screenCells), pairs, extra, important, synthetic, hashes,
      _ord: cnum ? Number(cnum) : 100000 - fileIdx,
    });
  });
  out.sort((x, y) => x.date < y.date ? -1 : x.date > y.date ? 1 : x._ord - y._ord);
  out.forEach(c => delete c._ord);
  return { chapters: out, skipped };
}

function readCommits() {
  try {
    const raw = execFileSync('git', ['-c', 'core.quotepath=false', 'log', '--date=short', '--format=%h%x09%ad%x09%s', '--', 'frontend/'], { cwd: ROOT, encoding: 'utf8', maxBuffer: 64 << 20 });
    return raw.split('\n').filter(Boolean).map(l => { const [h, d, ...s] = l.split('\t'); return { h, d, s: s.join('\t') }; }).reverse();
  } catch (e) {
    console.warn('git log 를 읽지 못해 커밋 눈금 없이 만듭니다:', e.message);
    return [];
  }
}

// design_history 의 <style> 을 .dh 아래로 가둔다
function scopeCss(css) {
  css = css.replace(/\/\*[\s\S]*?\*\//g, '');
  let out = '', i = 0;
  while (i < css.length) {
    const open = css.indexOf('{', i);
    if (open < 0) break;
    const sel = css.slice(i, open).trim();
    let depth = 1, j = open + 1;
    while (j < css.length && depth) { if (css[j] === '{') depth++; else if (css[j] === '}') depth--; j++; }
    const body = css.slice(open + 1, j - 1);
    if (sel.startsWith('@')) out += `${sel}{${scopeCss(body)}}\n`;
    else out += sel.split(',').map(s => { s = s.trim(); return s === ':root' || s === 'body' ? '.dh' : s === '*' ? '.dh *' : '.dh ' + s; }).join(',') + `{${body}}\n`;
    i = j;
  }
  return out;
}

const src = fs.readFileSync(SRC, 'utf8');
const css = scopeCss((src.match(/<style>([\s\S]*?)<\/style>/) || [, ''])[1]);
const { chapters, skipped } = parseChapters(src);
const allHashes = chapters.flatMap(c => c.hashes);
const commits = readCommits().map(c => ({ ...c, screens: classify(c.s), ref: allHashes.some(h => h.startsWith(c.h.slice(0, 7)) || c.h.startsWith(h)) }));
chapters.forEach(c => delete c.hashes);

const screens = [...SCREENS.map(([id, label]) => ({ id, label })), { id: COMMON[0], label: COMMON[1] }]
  .map(s => ({ ...s, chapters: chapters.filter(c => c.screens.includes(s.id)).length, commits: commits.filter(c => c.screens.includes(s.id)).length }))
  .filter(s => s.chapters > 0);

const now = new Date();
const pad = n => String(n).padStart(2, '0');
const data = { built: `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())} ${pad(now.getHours())}:${pad(now.getMinutes())}`, screens, chapters, commits };
const json = JSON.stringify(data).replace(/</g, '\\u003c');
const html = fs.readFileSync(TPL, 'utf8').replace('/*__DH_CSS__*/', () => css).replace('__DATA__', () => json);
fs.mkdirSync(path.dirname(OUT), { recursive: true });
fs.writeFileSync(OUT, html);

// 보고
const est = list => list.reduce((t, c, i) => {
  const rapid = list.length > 12 && !c.important && i > 0 && i < list.length - 1;
  return t + c.pairs.length * (rapid ? 1.5 : 4.9) + (c.important && !rapid ? 2.6 : 0);
}, 0);
const mmss = s => `${Math.floor(s / 60)}분 ${Math.round(s % 60)}초`;
console.log(`쓴 파일: ${path.relative(ROOT, OUT)} (${(html.length / 1024).toFixed(0)} KB)`);
console.log(`장 ${chapters.length}개(제외 ${skipped}) · 숫자 표가 있어 멈추는 장 ${chapters.filter(c => c.important).length} · 모형 없이 글로 만든 장 ${chapters.filter(c => c.synthetic).length} · 커밋 ${commits.length}(장에 해시가 적힌 것 ${commits.filter(c => c.ref).length})`);
console.log(`전체 몰아 보기 1× 약 ${mmss(est(chapters))} (빨리 감기 끔: ${mmss(chapters.reduce((t, c) => t + c.pairs.length * 4.9 + (c.important ? 2.6 : 0), 0))})`);
for (const s of screens) console.log(`  ${s.label}: 장 ${s.chapters} · 커밋 ${s.commits} · 1× 약 ${mmss(est(chapters.filter(c => c.screens.includes(s.id))))}`);
