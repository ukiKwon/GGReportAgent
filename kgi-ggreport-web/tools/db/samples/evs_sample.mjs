#!/usr/bin/env node
// 로컬 MySQL 전용 시연 표본 넣기/지우기. 외부 패키지 없음. 비밀번호는 받지도 저장하지도 않는다(mysql -p 가 직접 묻는다).
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, unlinkSync, writeFileSync } from 'node:fs';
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
비밀번호는 mysql 이 묻는다(apply 는 점검·넣기 두 번).`;

const opt = {
  mysql: process.env.GG_MYSQL || 'mysql',
  host: process.env.GG_DB_HOST || 'localhost',
  port: process.env.GG_DB_PORT || '3306',
  user: process.env.GG_DB_USER || 'root',
  db: process.env.GG_DB_NAME || 'ggreportdb',
  'upload-dir': process.env.GG_PREP_ATTACH_DIR || path.resolve(HERE, '../../../data/prep-attach'),
};
const argv = process.argv.slice(2);
const command = argv.shift();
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
    ['EXT_CHECK', 'DEADLINE_AT'], ['TASKS', 'FINAL_APPROVER'], ['BID_CASES', 'BID_RANK_CD'],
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

const doc = sampleDocx();
const sha = createHash('sha256').update(doc).digest('hex');
const target = path.join(path.resolve(opt['upload-dir']), STORE_KEY);
const isOurs = () => createHash('sha256').update(readFileSync(target)).digest('hex') === sha;

if (command === 'check') {
  precheck();
} else if (command === 'apply') {
  precheck();
  if (existsSync(target) && !isOurs()) fail(`같은 이름의 다른 파일이 있어 멈춥니다(아무것도 넣지 않음): ${target}`);
  mkdirSync(path.dirname(target), { recursive: true });
  if (!existsSync(target)) writeFileSync(target, doc);
  console.log(`샘플 파일: ${target}`);
  const sql = `${sqlFile('event_sched_sample_mysql.sql')}\nSET @s_sha = '${sha}';\nSET @s_size = ${doc.length};\n${sqlFile('event_sched_sample_attach_mysql.sql')}`;
  const r = mysql(sql, ['--table']);
  console.log(r.out);
  if (r.code !== 0) fail('넣는 중 오류가 났습니다. 원인을 고친 뒤 apply 를 다시 실행하거나 undo 하세요.');
  console.log('넣기 완료. 서버 설정의 prep-attach-dir 이 위 폴더와 같아야 내려받기가 됩니다.');
} else {
  const r = mysql(sqlFile('event_sched_sample_undo_mysql.sql'), ['--table']);
  console.log(r.out);
  if (r.code !== 0) fail('지우는 중 오류가 났습니다. 샘플 파일은 그대로 두었습니다.');
  if (existsSync(target) && isOurs()) {
    unlinkSync(target);
    console.log(`샘플 파일 삭제: ${target}`);
  }
  console.log('지우기 완료.');
}
