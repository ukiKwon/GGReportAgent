#!/usr/bin/env node
// 로컬 MySQL 전용 시연 표본 넣기/지우기. 외부 패키지 없음. 비밀번호는 받지도 저장하지도 않는다(mysql -p 가 직접 묻는다).
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, rmdirSync, unlinkSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const STORE_KEY = 'e5a3e5a3e5a3e5a3e5a3e5a3e5a3e5a3'; // event_sched_sample_attach_mysql.sql 의 @key 와 같아야 한다
const USAGE = `사용법: evs_sample.cmd <check|apply|undo> [옵션]
  --mysql <경로>       mysql 실행 파일 (환경변수 GG_MYSQL, 기본 mysql)
  --host <호스트>      localhost / 127.0.0.1 / ::1 만 (GG_DB_HOST)
  --port <포트>        (GG_DB_PORT, 기본 3306)
  --user <계정>        (GG_DB_USER, 기본 root)
  --db <DB 이름>       (GG_DB_NAME, 기본 ggreportdb)
  --upload-dir <폴더>  서버의 ggreport.prep-attach-dir (GG_PREP_ATTACH_DIR, 기본 kgi-ggreport-web/data/prep-attach)
  --output-root <폴더> 서버의 ggreport.output-root — 제안서 확정본 파일 자리 (GG_OUTPUT_ROOT, 기본 C:/ggreport-out-local)
  --with-pending       참석 값에 '대기'를 섞는다(apply 전용, 기본은 참석·불참만)
비밀번호는 mysql 이 묻는다(apply 는 점검·넣기 두 번).`;

const opt = {
  mysql: process.env.GG_MYSQL || 'mysql',
  host: process.env.GG_DB_HOST || 'localhost',
  port: process.env.GG_DB_PORT || '3306',
  user: process.env.GG_DB_USER || 'root',
  db: process.env.GG_DB_NAME || 'ggreportdb',
  'upload-dir': process.env.GG_PREP_ATTACH_DIR || path.resolve(HERE, '../../../data/prep-attach'),
  'output-root': process.env.GG_OUTPUT_ROOT || 'C:/ggreport-out-local',
};
const argv = process.argv.slice(2);
const command = argv.shift();
const pendingAt = argv.indexOf('--with-pending');   // 값 없는 옵션
const withPending = pendingAt >= 0;
if (withPending) argv.splice(pendingAt, 1);
for (let i = 0; i < argv.length; i += 2) {
  const k = argv[i].replace(/^--/, '');
  if (!argv[i].startsWith('--') || !(k in opt) || argv[i + 1] === undefined) fail(`알 수 없는 옵션: ${argv[i]}\n${USAGE}`);
  opt[k] = argv[i + 1];
}
if (!['check', 'apply', 'undo'].includes(command)) fail(USAGE);
if (!['localhost', '127.0.0.1', '::1'].includes(opt.host)) fail('이 표본은 로컬 DB 전용입니다. --host 는 localhost 만 됩니다.');

function fail(message) {
  console.error(message);
  process.exit(1);
}

function mysql(sql, extra) {
  const args = ['-h', opt.host, '-P', opt.port, '-u', opt.user, '--default-character-set=utf8mb4', ...extra];
  if (!process.env.MYSQL_PWD) args.push('-p');
  args.push(opt.db);
  const r = spawnSync(opt.mysql, args, { input: Buffer.from(sql, 'utf8'), stdio: ['pipe', 'pipe', 'inherit'], maxBuffer: 8 * 1024 * 1024 });
  if (r.error) fail(`mysql 을 실행하지 못했습니다(${r.error.code}). --mysql "경로\\mysql.exe" 로 알려 주세요.`);
  return { code: r.status, out: r.stdout.toString('utf8') };
}

const sqlFile = (name) => readFileSync(path.join(HERE, name), 'utf8').replace(/^﻿/, '');

// ---------- 실행 전 점검 (읽기만) ----------
function precheck() {
  const cols = [
    ['BID_PREP', 'ORIGIN_CD'], ['BID_PREP_ATTACH', 'STORE_KEY'], ['BID_PREP_CHECK', 'COL_CD'], ['INST_BID_TARGET', 'BID_CASE_ID'],
    ['INST_BID_TARGET', 'WATCH_EMP_NO'], ['BID_PREP_DOC_ITEM', 'UNUSED_YN'], ['BID_PREP_DOC_ITEM', 'CHECKED_YN'],
    ['BID_PREP_DOC_IMPORT', 'RUN_ID'], ['BID_PREP_PLAN', 'DATE_TBD_YN'], ['BID_PREP_STAGE', 'HOLD_CD'],
    ['BID_EVENT_SCHED', 'ATTEND_DEPT_CDS'], ['BID_EVENT_REMIND', 'BID_CASE_ID'], ['BID_CASE_DEPT', 'DEPT_CD'],
    ['BID_ASSIGN_CASE', 'GROUP_VER'], ['ORG_UNIT', 'FUNC_CD'], ['USERS', 'ORG_UNIT_CD'], ['BOARD_MATERIAL', 'BID_CASE_ID'],
    ['BOARD_MATERIAL', 'AGENDA_NO'], ['BOARD_MATERIAL_SNAP', 'VALUES_JSON'], ['BID_PREP_STAGE', 'FACT_DATE'],
    ['BID_PREP_CMT_SET', 'ROW_CNT'], ['BID_PREP_CMT_ROW', 'AMT_Y4'], ['BID_PREP_CMT_MEMO', 'MEMO_TEXT'],
    ['INST_BANK_CONTRACT', 'TERM_TO'], ['INST_BID_TERM', 'TERM_START'], ['NOTICE_ROUND_LOG', 'ACTIVE_PREP'],
    ['EXT_CHECK', 'DEADLINE_AT'], ['TASKS', 'FINAL_APPROVER'], ['BID_CASES', 'BID_RANK_CD'], ['BID_IT_ASSIGNMENT', 'KIND_CD'],
  ];
  // apply 는 표본이 없는 DB 에만(항상 새로 만든다)
  const leftover = command === 'apply'
    ? "SELECT 'FAIL 이미 표본이 들어 있습니다. 먼저 evs_sample.cmd undo 를 실행하세요.' FROM DUAL WHERE EXISTS (SELECT 1 FROM BID_CASES WHERE BID_CASE_ID LIKE 'sample-evs-%');"
    : '';
  const wanted = cols.map(([t, c]) => `SELECT '${t}' AS T, '${c}' AS C`).join(' UNION ALL ');
  const sql = `SET NAMES utf8mb4;
SELECT CONCAT('FAIL 표·칸이 없습니다: ', x.T, '.', x.C, ' (DB 마이그레이션을 최신까지 적용: tools/db/apply-mysql.mjs)')
  FROM (${wanted}) x
 WHERE NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS k WHERE k.TABLE_SCHEMA = DATABASE()
                    AND UPPER(k.TABLE_NAME) = x.T AND UPPER(k.COLUMN_NAME) = x.C);
SELECT 'FAIL 영업팀(ACTIVE) 계정이 없습니다.' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM USERS WHERE ROLE = '영업팀' AND STATUS = 'ACTIVE');
SELECT 'FAIL 과제 정의(PREP_TASK_DEF)가 없습니다.' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM PREP_TASK_DEF WHERE ENABLED = 1);
SELECT 'FAIL 목표 구분 코드(072)가 없습니다.' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM COMMON_CODE WHERE CODE_GROUP = 'TARGET_TAG' AND CODE = 'NEW_PRIVATE');
SELECT 'FAIL 결과발표 코드(067)가 없습니다.' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM COMMON_CODE WHERE CODE_GROUP = 'DASH_MARK' AND CODE = 'WON');
SELECT 'FAIL 기관 시드(003·029)가 없습니다.' FROM DUAL WHERE (SELECT COUNT(*) FROM INSTITUTIONS WHERE INSTITUTION_ID IN ('seongbuk', 'g2b-Z003969')) < 2;
SELECT 'FAIL 단수 금고 코드(041)가 없습니다.' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM COMMON_CODE WHERE CODE_GROUP = 'BANK_RANK' AND CODE = 'SINGLE');
SELECT 'FAIL 전산팀(ACTIVE) 계정이 없습니다.' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM USERS WHERE ROLE IN ('전산팀', '전산팀장') AND STATUS = 'ACTIVE');
SELECT 'FAIL 디자이너(ACTIVE) 계정이 없습니다.' FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM USERS WHERE ROLE = '디자이너' AND STATUS = 'ACTIVE');
SELECT 'FAIL 부서 기관영업부·기관사업부(081)가 없습니다.' FROM DUAL
 WHERE (SELECT COUNT(DISTINCT UNIT_NAME) FROM ORG_UNIT WHERE UNIT_NAME IN ('기관영업부', '기관사업부') AND UNIT_LEVEL = 'DEPT' AND ENABLED = 1) < 2;
${leftover}
SELECT 'CHECK_END';
`;
  const r = mysql(sql, ['-N', '-B', '--force']);
  const lines = r.out.split(/\r?\n/).filter(Boolean);
  const problems = lines.filter((l) => l.startsWith('FAIL '));
  if (!lines.includes('CHECK_END') || r.code !== 0 || problems.length) {
    problems.forEach((p) => console.error(p.slice(5)));
    fail('점검을 통과하지 못해 아무것도 넣지 않았습니다.');
  }
  console.log('점검 통과.');
}

// ---------- 샘플 문서(docx = 무압축 zip, 실행할 때마다 같은 바이트) ----------
function crc32(buf) {
  let c = 0xffffffff;
  for (const b of buf) {
    c ^= b;
    for (let i = 0; i < 8; i++) c = c & 1 ? (c >>> 1) ^ 0xedb88320 : c >>> 1;
  }
  return (c ^ 0xffffffff) >>> 0;
}

function zip(entries) {
  const parts = [];
  const central = [];
  let offset = 0;
  for (const [name, text] of entries) {
    const n = Buffer.from(name, 'utf8');
    const d = Buffer.from(text, 'utf8');
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x21, 12); // 1980-01-01 고정
    local.writeUInt32LE(crc32(d), 14);
    local.writeUInt32LE(d.length, 18);
    local.writeUInt32LE(d.length, 22);
    local.writeUInt16LE(n.length, 26);
    const head = Buffer.alloc(46);
    head.writeUInt32LE(0x02014b50, 0);
    head.writeUInt16LE(20, 4);
    local.copy(head, 6, 4, 30); // 버전~이름 길이는 로컬 머리와 같다
    head.writeUInt32LE(offset, 42);
    parts.push(local, n, d);
    central.push(head, n);
    offset += 30 + n.length + d.length;
  }
  const dir = Buffer.concat(central);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.length, 8);
  end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(dir.length, 12);
  end.writeUInt32LE(offset, 16);
  return Buffer.concat([...parts, dir, end]);
}

function sampleDocx() {
  const lines = ['샘플·시험용 문서', '이 파일은 화면 시연을 위해 만든 가상 자료입니다.', '실제 공고·분석·결재 내용이 아닙니다.', '모든 서류 칸이 같은 파일을 이름만 바꿔 씁니다.'];
  const x = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>';
  const body = lines.map((l) => `<w:p><w:r><w:t>${l}</w:t></w:r></w:p>`).join('');
  return zip([
    ['[Content_Types].xml', `${x}<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>`],
    ['_rels/.rels', `${x}<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>`],
    ['word/document.xml', `${x}<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>${body}<w:sectPr/></w:body></w:document>`],
  ]);
}

// ---------- 공고문 HWPX(선정 평가표가 든 가상 문서) ----------
function sampleHwpx() {
  const rows = [['평가항목', '세부항목', '배점'], ['금융기관의 대내외적 신용도', '신용평가 등급', '25'], ['예금 금리', '정기예금·수시입출금 금리', '22'],
    ['주민 이용 편의성', '지점·자동화기기 설치', '24'], ['금고업무 관리능력', '전산시스템 구축·운영', '22'], ['지역사회 기여', '협력사업 계획', '7'], ['합계', '', '100']];
  const para = (t) => `<hp:p><hp:run><hp:t>${t}</hp:t></hp:run></hp:p>`;
  const tbl = rows.map((r, y) => `<hp:tr>${r.map((t, x) => `<hp:tc><hp:subList>${para(t)}</hp:subList><hp:cellAddr colAddr="${x}" rowAddr="${y}"/><hp:cellSpan colSpan="1" rowSpan="1"/></hp:tc>`).join('')}</hp:tr>`).join('');
  const sec = '<?xml version="1.0" encoding="UTF-8"?><hs:sec xmlns:hs="http://www.hancom.co.kr/hwpml/2011/section" xmlns:hp="http://www.hancom.co.kr/hwpml/2011/paragraph">'
    + `${para('샘플·시험용 공고문 — 실제 공고가 아닙니다.')}<hp:p><hp:run><hp:tbl>${tbl}</hp:tbl></hp:run></hp:p></hs:sec>`;
  return zip([['mimetype', 'application/hwp+zip'], ['Contents/section0.xml', sec]]);
}

// ---------- 행사 시각·참석 배치 ----------
// 본점 행사와 기관 방문 행사. 같은 날·시각·장소는 한 자리(참석도 같게). 한 사람은 자리 사이에 2시간 + 이동시간(서울 1, 지방 3)을 둔다.
// 이사회를 먼저 정한다: 대표나 본부장 중 한 명 이상, 부장 1~2명.
const FAR = new Set([11, 12, 13, 14, 15, 21, 22]);
const HQ_TIME = { FIN_COMMITTEE: '10:00', RATE_PRE: '09:30', BIZ_COMMITTEE: '14:00', BOARD: '15:00' };
const OUT_TIMES = ['09:30', '11:00', '14:00', '16:00'];

function attendanceSql(mainSql) {
  let seed = 20261208;
  const rnd = () => { seed = (seed * 48271) % 2147483647; return seed / 2147483647; };
  const sittings = new Map();
  let cases = 0;
  for (const line of mainSql.split('\n')) {
    const no = /^\s*\(\s*(\d+),/.exec(line);
    const d = line.match(/'2026-\d\d-\d\d'/g);
    if (!no || !d || d.length !== 7) continue;
    cases += 1;
    const n = Number(no[1]);
    const dates = d.map((x) => x.slice(1, -1));
    const events = [['FIN_COMMITTEE', dates[0]], ['RATE_PRE', dates[1]], ['BIZ_COMMITTEE', dates[2]], ['BOARD', dates[3]], ['PT', dates[5]], ['CEREMONY', dates[6]]];
    for (const [ev, date] of events) {
      const outside = !HQ_TIME[ev];
      const time = outside ? OUT_TIMES[(n * 3 + (ev === 'PT' ? 0 : 1)) % 4] : HQ_TIME[ev];
      const key = `${date}|${time}|${outside ? `X${n}-${ev}` : ev}`;
      if (!sittings.has(key)) sittings.set(key, { date, time, ev, site: outside ? `X${n}` : 'HQ', level: outside && FAR.has(n) ? 3 : 1, rows: [] });
      sittings.get(key).rows.push(n);
    }
  }
  if (cases !== 24) fail(`날짜표를 읽지 못했습니다(${cases}/24).`);

  const busy = { CEO: [], EXE: [], D1: [], D2: [] };
  const minutes = (t) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3));
  const free = (who, s) => busy[who].every((o) => {
    if (o.date !== s.date) return true;
    const gap = 120 + (o.site === s.site ? 0 : Math.max(o.level, s.level) * 60);
    return Math.abs(minutes(o.time) - minutes(s.time)) >= gap;
  });
  // 겹치면 ABSENT. 갈 수 있으면 want — ATTEND·PENDING 은 그 시간을 잡아 둔다.
  const take = (who, s, want) => {
    if (want === 'ABSENT' || !free(who, s)) return 'ABSENT';
    busy[who].push(s);
    return want;
  };
  // --with-pending: 갈 수 있으면 참석 또는 대기. 기본: 참석 또는 불참(rate = 참석 비율)
  const maybe = (rate) => {
    if (withPending) return rnd() < 0.3 ? 'PENDING' : 'ATTEND';
    return rnd() < rate ? 'ATTEND' : 'ABSENT';
  };
  const ordered = [...sittings.entries()].sort(([ka, a], [kb, b]) => (a.ev === 'BOARD' ? 0 : 1) - (b.ev === 'BOARD' ? 0 : 1) || ka.localeCompare(kb));
  const values = [];
  for (const [, s] of ordered) {
    const board = s.ev === 'BOARD';
    // 이사회: 대표·본부장 중 한 명은 반드시 참석(이사회를 먼저 정하므로 겹침이 없다)
    const sure = board ? (rnd() < 0.5 ? 'CEO' : 'EXE') : null;
    const ceo = take('CEO', s, sure === 'CEO' ? 'ATTEND' : maybe(0.4));
    const exe = take('EXE', s, sure === 'EXE' ? 'ATTEND' : maybe(0.6));
    // 부장 칸은 하나(상태 + 참석 부서 목록)라 대기는 부서 코드 없이 줄 전체로 적는다
    const wait = withPending && !board && rnd() < 0.3;
    let want1;
    let want2;
    if (withPending) {
      const pick = rnd();   // 0.4 미만 영업만, 0.7 미만 사업만, 그 밖 둘 다
      want1 = pick < 0.4 || pick >= 0.7;
      want2 = pick >= 0.4;
    } else {
      want1 = rnd() < 0.55;
      want2 = rnd() < 0.45;
      if (board && !want1 && !want2) want1 = true;
    }
    let d1 = 0;
    let d2 = 0;
    let dept = 'ABSENT';
    if (wait) {
      const a1 = take('D1', s, 'PENDING');
      const a2 = take('D2', s, 'PENDING');
      if (a1 === 'PENDING' || a2 === 'PENDING') dept = 'PENDING';
    } else {
      const f1 = free('D1', s);
      const f2 = free('D2', s);
      // 원하는 부서가 겹치면 남은 부서가 간다
      if (f1 && (want1 || (withPending && !f2))) d1 = take('D1', s, 'ATTEND') === 'ATTEND' ? 1 : 0;
      if (f2 && (want2 || (withPending && !f1))) d2 = take('D2', s, 'ATTEND') === 'ATTEND' ? 1 : 0;
      if (d1 || d2) dept = 'ATTEND';
    }
    for (const n of s.rows) values.push(`(${n},'${s.ev}','${s.time}','${ceo}','${exe}','${dept}',${d1},${d2})`);
  }
  return `DROP TEMPORARY TABLE IF EXISTS EVS_ATT;
CREATE TEMPORARY TABLE EVS_ATT (NO INT NOT NULL, EVENT_CD VARCHAR(20) NOT NULL, START_TIME VARCHAR(5) NOT NULL,
    CEO VARCHAR(8) NOT NULL, EXE VARCHAR(8) NOT NULL, DEPT VARCHAR(8) NOT NULL, D1 SMALLINT NOT NULL, D2 SMALLINT NOT NULL,
    PRIMARY KEY (NO, EVENT_CD)) DEFAULT CHARSET=utf8mb4;
INSERT INTO EVS_ATT VALUES
${values.join(',\n')};`;
}

// ---------- 파일 ----------
const doc = sampleDocx();
const hwpx = sampleHwpx();
const hashOf = (b) => createHash('sha256').update(b).digest('hex');
const sha = hashOf(doc);
const sha2 = hashOf(hwpx);
const STORE_KEY2 = 'e5a4e5a4e5a4e5a4e5a4e5a4e5a4e5a4';
const FINAL_NAME = '샘플_제안서_확정본.docx';
const attachDir = path.resolve(opt['upload-dir']);
const stored = [[path.join(attachDir, STORE_KEY), doc], [path.join(attachDir, STORE_KEY2), hwpx]];
const isSame = (file, data) => hashOf(readFileSync(file)) === hashOf(data);

// SQL 결과의 'EVSDIR~기관명~작업id~' 줄을 걷어 내고 확정본 파일 경로를 만든다
function splitDirs(out) {
  const files = [];
  for (const m of out.matchAll(/EVSDIR~([^~\r\n]+)~(sample-evs-[0-9a-z-]+)~/g)) {
    if (/[\\/]|\.\./.test(m[1])) continue;
    files.push(path.resolve(opt['output-root'], m[1], 'design', m[2], FINAL_NAME));
  }
  return { files, text: out.split('\n').filter((l) => !l.includes('EVSDIR~')).join('\n') };
}

if (command === 'check') {
  precheck();
} else if (command === 'apply') {
  precheck();
  if (withPending) {
    const screen = path.resolve(HERE, '../../../../frontend/js/eventsched.js');
    if (!existsSync(screen) || !/PENDING\s*:\s*'대기'/.test(readFileSync(screen, 'utf8'))) {
      console.warn("경고: 화면에 '대기' 표시가 아직 없습니다 — '—'로 보이고 영업이 그 행사를 저장하면 지워집니다.");
    }
  }
  mkdirSync(attachDir, { recursive: true });
  for (const [file, data] of stored) {
    if (existsSync(file) && !isSame(file, data)) fail(`같은 이름의 다른 파일이 있어 멈춥니다(아무것도 넣지 않음): ${file}`);
  }
  for (const [file, data] of stored) if (!existsSync(file)) writeFileSync(file, data);
  console.log(`샘플 첨부 폴더: ${attachDir}`);
  const main = sqlFile('event_sched_sample_mysql.sql').replace(/\r\n/g, '\n');
  const body = main.replace('-- @@EVS_ATT@@', () => attendanceSql(main));
  const sql = `${body}\nSET @s_sha = '${sha}';\nSET @s_size = ${doc.length};\nSET @s2_sha = '${sha2}';\nSET @s2_size = ${hwpx.length};\n${sqlFile('event_sched_sample_attach_mysql.sql')}`;
  const r = mysql(sql, ['--table']);
  const { files, text } = splitDirs(r.out);
  console.log(text);
  if (r.code !== 0) fail('넣는 중 오류가 났습니다. 원인을 고친 뒤 undo 하고 apply 를 다시 실행하세요.');
  for (const file of files) {
    mkdirSync(path.dirname(file), { recursive: true });
    if (!existsSync(file)) writeFileSync(file, doc);
  }
  console.log(`제안서 확정본 파일 ${files.length}개: ${path.resolve(opt['output-root'])}`);
  console.log('넣기 완료. 서버 설정의 prep-attach-dir·output-root 가 위 폴더들과 같아야 목록과 내려받기가 됩니다.');
} else {
  const r = mysql(sqlFile('event_sched_sample_undo_mysql.sql'), ['--table']);
  const { files, text } = splitDirs(r.out);
  console.log(text);
  if (r.code !== 0) fail('지우는 중 오류가 났습니다. 샘플 파일은 그대로 두었습니다.');
  for (const [file, data] of stored) if (existsSync(file) && isSame(file, data)) unlinkSync(file);
  for (const file of files) {
    if (!existsSync(file) || !isSame(file, doc)) continue;
    unlinkSync(file);
    let dir = path.dirname(file);
    for (let i = 0; i < 3; i++, dir = path.dirname(dir)) {   // 작업 폴더 → design → 기관 폴더, 비었을 때만
      try { rmdirSync(dir); } catch { break; }
    }
  }
  console.log('지우기 완료.');
}
