#!/usr/bin/env node
// 로컬 MySQL 전용 마이그레이션 적용기. 외부 패키지 없음(Node 22).
// 회사 Oracle은 DBA가 db/oracle 스크립트를 직접 적용한다 — 이 스크립트와 무관.
// 사용법: node apply-mysql.mjs --help   (README §5-3)
import { execFile, spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import { createInterface } from 'node:readline';
import { lstatSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

export const FILE_RE = /^(\d{3})_([A-Za-z0-9_]+)\.sql$/;
const TABLE = 'SCHEMA_MIGRATION';
const MARKER_TABLE = 'INSTITUTIONS'; // 001이 만드는 표 — 이미 있으면 '손으로 적용한 DB'로 본다

const USAGE = `사용법: node apply-mysql.mjs [옵션]

  (옵션 없음)          아직 적용 안 된 db/mysql/NNN_*.sql 을 번호순으로 적용
  --status             파일별 적용 여부 표만 보여 줌(변경 없음)
  --dry-run            적용할 파일 목록만 보여 줌(변경 없음)
  --baseline <번호>    그 번호까지 '실행 없이' 적용됨으로 기록 (이미 손으로 적용한 DB용, 예: --baseline 028)
  --mark-applied <번호,번호>  mysql 로 직접 적용한 파일만 골라 '실행 없이' 기록. 실제 스키마·데이터를 검사해
                       맞을 때만 기록한다(예: --mark-applied 033,036,038). --dry-run 과 함께 쓰면 검사만 한다.
                       이미 적용 기록이 있는 DB 에서만 쓴다(없으면 --baseline 먼저).

로컬 전용 시드(src/test/resources/db-local/mysql/L*.sql, 가상 데이터 — 운영 금지):
  (옵션 없음)          번호 파일을 다 적용한 뒤 자동 적용 대상(L01·L03·L04·L05 — 예: L01_org_users.sql)을 '한 번만'
                       적용하고 SCHEMA_MIGRATION 에 각 ID 로 기록한다(L04 는 115 가 있어야 돈다). 080·081·082 가 적용돼 있어야 하며 아니면 건너뛴다.
                       호스트가 localhost/127.0.0.1/::1 이 아니면 시드는 건너뛴다(번호 파일만 적용).
  --no-local-seed      시드를 적용하지 않는다
  --local-seed <ID,ID> 지정한 시드만 적용(자동 대상은 함께 실행하지 않음. 예: L02 = 조직 범위 스위치 켜기,
                       L09 = 끄기, L06 = 기존 가상 계정 8명 누락 팀 보정). L02·L09 는 기록 없이 매번 실행. localhost 아니면 거부.
                       L02 직전에는 ops/org_case_dept_backfill.sql(건의 부서 백필, 멱등)을 자동으로 돌리고,
                       L02 가 멈추면 어느 가드 조건에 걸렸는지와 해당 사번·건 ID 를 알려 준다.
  --mark-local-seed <ID>  손으로 이미 적용한 시드를 '실행 없이' 기록(L01·L03·L04·L05·L06·L07. 실제 흔적이 있을 때만 기록).
                       L01 이 가드(중복 키 오류)로 멈출 때 쓴다. --dry-run 과 함께 쓰면 검사만 한다.
  --seed-dir <폴더>    시드 폴더(기본: 이 저장소의 src/test/resources/db-local/mysql)

  --host <호스트>      기본 localhost
  --port <포트>        기본 3306
  --user <계정>        기본 root
  --db <DB 이름>       기본 ggreportdb
  --mysql <경로>       mysql 실행 파일(PATH에 없을 때). 예: --mysql "C:\\mysql\\bin\\mysql.exe"
  --dir <폴더>         SQL 폴더(기본: 이 저장소의 src/main/resources/db/mysql)
  --check-checksum <번호>
                       지정한 SQL 파일의 checksum과 DB 기록 비교
                        (예: --check-checksum 060)
  --repair-checksum <번호>
                       그 번호의 적용 기록 checksum 을 현재 파일 값으로 고친다(의도한 수정 정리용 —
                       DB 에 SQL 은 실행하지 않음). 기록값·현재값·git 원본 커밋·'주석만/실제 SQL 변경'
                       판정을 먼저 보여 주고, 터미널에서 확인 문구를 입력해야 고친다(주석·공백만 바뀜 → yes,
                       실제 SQL 변경·판정 불가 → 화면에 보이는 apply-sql-<번호>-not-in-db). 번호는 1~3자리 하나
                       (예: --repair-checksum 18 = 018). --dry-run 과 함께 쓰면 보여 주기만 한다.
  --help

적용 기록과 파일 checksum 이 다르면 멈춘다. 단, git 이력에서 기록과 같은 내용의 옛 판(원본)을
찾아 비교했더니 주석(-- , /* */)·공백만 바뀐 경우는 경고만 하고 넘어간다(기록은 바꾸지 않음).
원본을 못 찾거나 git 이 없거나 실제 SQL 이 바뀌었으면 지금처럼 멈춘다.

비밀번호는 한 번만 묻고(입력 숨김), 실행 중에만 존재하는 임시 옵션 파일(--defaults-extra-file)로
mysql 에 넘깁니다. 파일은 mysql 호출이 끝나면(성공·실패·예외 모두) 지웁니다.
환경변수 MYSQL_PWD 가 이미 설정돼 있으면 묻지 않고 그 값을 씁니다(입력 방식만 그렇고, mysql 에는 환경변수로 넘기지 않음).`;

// ---------- 순수 함수 (단위 시험 대상) ----------

export function parseMigrationName(name) {
  const m = FILE_RE.exec(name);
  return m ? { version: m[1], name } : null;
}

export function normalizeVersion(s) {
  const t = String(s);
  return /^\d{1,3}$/.test(t) ? t.padStart(3, '0') : null;
}

/** 파일 이름 목록 → 번호순 [{version,name}]. 규칙에 안 맞는 이름은 무시, 번호 중복은 오류. */
export function sortMigrations(names) {
  const items = names.map(parseMigrationName).filter(Boolean);
  items.sort((a, b) => (a.version < b.version ? -1 : a.version > b.version ? 1 : 0));
  for (let i = 1; i < items.length; i++) {
    if (items[i].version === items[i - 1].version) {
      throw new Error(`번호가 같은 파일이 둘 이상입니다: ${items[i - 1].name}, ${items[i].name}`);
    }
  }
  return items;
}

/** CRLF/LF 차이로 해시가 달라지지 않게 정규화한 sha256(hex). */
export function checksum(buf) {
  const text = Buffer.from(buf).toString('utf8').replace(/\r\n/g, '\n');
  return createHash('sha256').update(text, 'utf8').digest('hex');
}

/**
 * 주석·공백을 걷어 낸 SQL — '주석·공백만 바뀌었나' 비교용. 실행에는 쓰지 않는다.
 * - `-- ` 줄 주석 제거(MySQL 규칙: -- 뒤에 ASCII 공백·탭·줄끝이 와야 주석. `a--1`·`--` 뒤 전각 공백(U+3000) 은 코드로 둔다 — 애매하면 '다름' 쪽으로)
 * - `/* *\/` 블록 주석 제거. 단 `/*! *\/`(버전 조건 실행)·`/*+ *\/`(옵티마이저 힌트)는 실제로 실행되므로 코드로 둔다
 * - 따옴표 문자열('…', "…", `…`) 안은 한 글자도 바꾸지 않는다(안의 -- 와 공백 보존)
 * - 문자열 밖의 공백 연속은 하나로, 줄 끝 공백·줄 앞 들여쓰기·빈 줄은 지운다
 * - 문자열 밖 `#` 은 그 줄 끝까지를 코드로 그대로 둔다(지우지 않음 — 바뀌면 '다름' → 멈춤 쪽)
 * - 주석(`-- `·`/* *\/`·`#`) 안의 따옴표는 문자열을 열지 않는다(주석 구간은 통째로 건너뛰거나 통째로 복사)
 */
export function normalizeSql(input) {
  const src = (Buffer.isBuffer(input) ? input.toString('utf8') : String(input)).replace(/\r\n?/g, '\n');
  const n = src.length;
  let out = '', pendSpace = false, pendNl = false, i = 0;
  const flush = () => {
    if (out) { if (pendNl) out += '\n'; else if (pendSpace) out += ' '; }
    pendSpace = false; pendNl = false;
  };
  while (i < n) {
    const c = src[i], d = src[i + 1];
    if (c === '\n') { pendNl = true; i++; continue; }
    if (c === ' ' || c === '\t' || c === '\f' || c === '\v') { pendSpace = true; i++; continue; }
    if (c === '-' && d === '-' && (i + 2 >= n || /[ \t\r\n]/.test(src[i + 2]))) {
      i += 2;
      while (i < n && src[i] !== '\n') i++;
      pendSpace = true;
      continue;
    }
    if (c === '#') {   // 줄 끝까지 코드로 복사 — 안의 따옴표·-- ·/* 로 상태를 바꾸지 않는다
      flush();
      let j = i;
      while (j < n && src[j] !== '\n') j++;
      out += src.slice(i, j).replace(/[ \t\f\v]+$/, '');
      i = j; continue;
    }
    if (c === '/' && d === '*') {
      const end = src.indexOf('*/', i + 2);
      const stop = end < 0 ? n : end + 2;
      if (src[i + 2] === '!' || src[i + 2] === '+') { flush(); out += src.slice(i, stop); i = stop; continue; }
      pendSpace = true; i = stop; continue;
    }
    if (c === "'" || c === '"' || c === '`') {
      flush();
      let j = i + 1;
      while (j < n) {
        if (src[j] === '\\' && c !== '`') { j += 2; continue; }
        if (src[j] === c) { j++; break; }
        j++;
      }
      j = Math.min(j, n);
      out += src.slice(i, j); i = j; continue;
    }
    flush(); out += c; i++;
  }
  return out;
}

/** 두 판이 주석·공백만 다르면 true. */
export function isCommentOnlyChange(oldText, newText) {
  return normalizeSql(oldText) === normalizeSql(newText);
}

/**
 * --repair-checksum 확인 문구. 주석·공백만 바뀐 경우는 yes, 실제 SQL 변경·판정 불가는 번호가 든 문구를
 * 그대로 쳐야 한다(바뀐 SQL 이 DB 에 적용되지 않는다는 것을 알고 고치게).
 */
export function repairConfirmPhrase(version, commentOnly) {
  if (!/^\d{3}$/.test(String(version))) throw new Error('번호가 올바르지 않습니다');
  return commentOnly === true ? 'yes' : `apply-sql-${version}-not-in-db`;
}

/** --repair-checksum 의 UPDATE. 값은 모두 검증 뒤에만 넣는다. 기록값이 그새 바뀌었으면 0행(ROW_COUNT 로 확인). */
export function updateChecksumSql(version, oldSha, newSha) {
  if (!/^\d{3}$/.test(String(version)) || !/^[0-9a-f]{64}$/.test(String(oldSha)) || !/^[0-9a-f]{64}$/.test(String(newSha))) {
    throw new Error('기록할 값이 올바르지 않습니다');
  }
  return `UPDATE ${TABLE} SET CHECKSUM='${newSha}' WHERE VERSION='${version}' AND CHECKSUM='${oldSha}'; SELECT ROW_COUNT();`;
}

/**
 * files: [{version,name,sha}], applied: Map(version -> {file_name, checksum})
 * → { pending, done, mismatched, orphans }
 */
// ---- SCHEMA_PROBES 조립 도우미: 모두 '조건식' 문자열을 돌려주고, probe()가 한 문장 SELECT IF 로 묶는다 ----
const qlist = (names) => names.map((n) => `'${n}'`).join(',');
/** 표 N개가 모두 있다 */
const hasTables = (names) => `(SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME) IN (${qlist(names)}))=${names.length}`;
/** 한 표에 칸 N개가 모두 있다 */
const hasColumns = (table, cols) => `(SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='${table}' AND UPPER(COLUMN_NAME) IN (${qlist(cols)}))=${cols.length}`;
/** 코드표(COMMON_CODE)에 그 그룹의 코드가 모두 있다(ENABLED 값은 보지 않음 — 관리자가 끌 수 있다) */
const hasCodes = (group, codes) => `(SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP='${group}' AND CODE IN (${qlist(codes)}))=${codes.length}`;
/** 한 표에 그 이름의 인덱스가 있다(NEXT 172 — 102). */
const hasIndex = (table, index) => `(SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='${table}' AND UPPER(INDEX_NAME)='${index}')>=1`;
const probe = (...conds) => `SELECT IF(${conds.join(' AND ')},1,0);`;

// 110·113이 갱신하는 이름 복사 칸. 본문·JSON은 해당 SQL도 바꾸지 않는다.
const NAME_COPY_COLUMNS = [
  'TASKS.ASSIGNEE', 'TASKS.APPROVER', 'TASKS.FINAL_APPROVER', 'MESSAGES.AUTHOR',
  'NOTIFICATIONS.RECIPIENT', 'NOTIFICATIONS.SENDER', 'CHAT_MESSAGES.AUTHOR',
  'BID_CASES.FINALIZED_BY', 'NOTICE_FOLLOWUP.HANDLER_NAME', 'NOTICE_ROUND_LOG.HANDLER_NAME',
  'INST_BANK_CONTRACT.EDITOR_NAME', 'INST_BID_TARGET.OWNER_NAME', 'INST_BID_TARGET.EDITOR_NAME',
  'BID_PREP_CHECK.ACTOR_NAME', 'INST_BID_TARGET_REQ_ITEM.OWNER_NAME', 'INST_BID_TARGET_REQ_ITEM.REQUESTER_NAME',
  'INST_BID_TARGET_REQ_ACT.ACTOR_NAME', 'INST_BID_TERM.EDITOR_NAME', 'BID_PREP_PLAN.ACTOR_NAME',
  'BID_PREP_STAGE.ACTOR_NAME', 'BID_PREP_CMT_SET.ACTOR_NAME', 'BID_PREP_CMT_MEMO.ACTOR_NAME',
  'BID_EVENT_SCHED.ACTOR_NAME', 'INST_TERM_CYCLE.EDITOR_NAME', 'BID_PREP_LOST_FINISH.ACTOR_NAME',
];
const noCopiedNames = (names) => NAME_COPY_COLUMNS.map((target) => {
  const [table, column] = target.split('.');
  return `(SELECT COUNT(*) FROM ${table} WHERE ${column} COLLATE utf8mb4_bin IN (${sqlList(names)}))=0`;
});
const ALPHA_NAMES = [
  ['3918264', '대리 A'], ['4482971', '대리 B'], ['1857403', '대리 C'], ['9164830', '대리 D'],
  ['2537194', '대리 E'], ['5047192', '과장 A'], ['6295038', '과장 B'], ['9026715', '과장 C'],
  ['2674805', '부장 A'], ['3806152', '부장 B'], ['6731049', '부장 C'], ['4159283', '팀장 A'],
  ['5823617', '팀장 B'], ['5640327', '부부장 A', '팀장 C'], ['8892046', '부부장 B', '팀장 D'],
  ['7130526', '사원 A'], ['1290574', '대표 A'], ['1473958', '본부장 A'], ['6942815', '계장 A'],
];
const OLD_ALPHA_NAMES = [
  '김영업', '1대리', '이영업', '2과장', '박영업', '3부장', '박디자이너', '4사원',
  '권전산', '5대리', '오전산', '6과장', '정예산', '7대리', '한예산', '8과장',
  '김대표', '9대표', '조본부장', '10본부장', '안재원', '11부부장', '정사업', '12부장',
  '강법원', '13팀장', '유병원', '14팀장', '하법원', '15대리', '구병원', '16대리',
  '탁병원', '17계장', '남전산', '18부장', '조은우', '19부부장',
];

/** --mark-applied 가 '정말 적용돼 있나'를 확인하는 번호별 검사(결과 1이면 통과). 검사가 없는 번호는 기록하지 않는다 — 새 파일을 손으로 적용할 일이 있으면 여기에 한 줄 추가. */
export const SCHEMA_PROBES = {
  '033': "SELECT IF(COUNT(*)>=1,1,0) FROM ROLE_MENUS WHERE ROLE='전산팀장' AND MENU='admin';",   // 데이터 증거(관리자가 끈 뒤에도 행은 남는다)
  '036': "SELECT IF(COUNT(*)=5,1,0) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='PERM_CHANGE_LOG' AND UPPER(COLUMN_NAME) IN ('SCREEN_ID','BUTTON_ID','UI_VALID','EMP_VERIFIED','TARGET_ROLE');",
  '037': "SELECT IF(COUNT(*)=2,1,0) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME) IN ('NOTICE_ROUND','NOTICE_ROUND_LOG');",
  '038': "SELECT IF(COUNT(*)>=1,1,0) FROM INSTITUTIONS WHERE INSTITUTION_ID='org-9740520' AND REGION_CODE='47';",   // 데이터 정정 — 대표 1행
  '039': "SELECT IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='INST_BANK_CONTRACT' AND UPPER(COLUMN_NAME)='ACCOUNT_ETC')=1 AND (SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP='BANK_ACCOUNT')=5,1,0);",   // 마지막 추가 칸 + 코드표 5줄(반만 적용된 경우도 잡음)
  '041': "SELECT IF(COUNT(*)=1,1,0) FROM COMMON_CODE WHERE CODE_GROUP='BANK_RANK' AND CODE='SINGLE';",   // 코드표 1줄(데이터 증거)
  '045': "SELECT IF((SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME) IN ('PLAN_COLLECT_REQ','PLAN_COLLECT_REQUESTER'))=2 AND (SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP='PLAN_ACTION' AND CODE IN ('COLLECT_REQUEST','COLLECT_CANCEL','COLLECT_EXPORT','COLLECT_RUN','COLLECT_EXCLUDE','COLLECT_FAIL','COLLECT_APPLY'))=7,1,0);",   // 두 표 + 감사 코드 7줄
  '042': "SELECT IF(COUNT(*)=3,1,0) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND UPPER(TABLE_NAME) IN ('EXT_CHECK','EXT_CHECK_FILE','EXT_CHECK_EXCL');",   // 표 3개(반만 적용된 경우도 잡음)
  // ---- 047 이후 (046·050·053 은 파일 없음). 표는 파일의 CREATE TABLE 전부 — 반만 적용된 경우도 잡는다 ----
  '047': probe(hasTables(['BOARD_MINUTES', 'BOARD_MINUTES_UTTER', 'BOARD_MINUTES_SEG', 'BOARD_MINUTES_ITEM', 'BOARD_MINUTES_SCOPE', 'BOARD_MINUTES_REV', 'BOARD_MINUTES_LOG', 'BOARD_MINUTES_ACT'])),
  '048': probe(hasTables(['PREP_NOBID_ACK'])),
  '049': probe(hasTables(['BID_PREP_FORM', 'BID_PREP_FORM_VER']), hasColumns('BID_PREP_LOG', ['FORM_VER']), hasColumns('BID_PREP_ACT', ['FORM_VER']), hasCodes('PREP_EVENT', ['FORM_CONFIRM', 'FORM_UNCONFIRM'])),
  '051': probe(hasTables(['DESIGN_ROUND', 'DESIGN_ROUND_RECIP', 'DESIGN_COMMENT', 'DESIGN_ACK'])),
  // 052 는 UPDATE 만 한다 — 009 시드(최디자이너)가 박디자이너로 바뀐 행이 있으면 적용 증거. 이름을 나중에 또 바꾼 DB 는 검사가 실패해 중단되므로, 사람이 확인해 번호를 빼면 된다.
  '052': probe("(SELECT COUNT(*) FROM USERS WHERE EMP_NO='7130526' AND NAME='박디자이너')=1"),
  '054': probe(hasTables(['BID_PREP_CHECK']), hasCodes('DASH_MARK', ['DONE', 'IN_PROGRESS', 'NA', 'NONE'])),
  '055': probe(hasCodes('HEAD_FIELD', ['BIRTH_DATE'])),
  '056': probe(hasColumns('INST_BID_TARGET', ['APPROVAL_REQ_ID', 'CARRY_FROM_NO', 'CARRY_BASIS_CD']), hasTables(['INST_BID_TARGET_REQ_ITEM', 'INST_BID_TARGET_REQ_ACT', 'INST_BID_TERM']), hasCodes('TARGET_CANCEL_REASON', ['CARRY_REVOKED'])),
  '057': probe(hasTables(['DOC_CHECK', 'DOC_CHECK_HIT', 'DOC_CHECK_LOG'])),
  '058': probe(hasTables(['BOARD_MINUTES_SPEAKER'])),
  '059': probe(hasCodes('TARGET_TAG', ['REGAIN'])),   // REGAIN 행(INSERT). NEW 의 SORT_NO 는 관리자가 바꿀 수 있어 판정에서 뺌
  '060': probe(hasTables(['INST_NEWS_IMPORT', 'INST_NEWS_ITEM']), hasCodes('PLAN_ACTION', ['NEWS_IMPORT'])),
  '061': probe(hasColumns('INST_BID_TARGET', ['WATCH_EMP_NO']), hasIndex('INST_BID_TARGET', 'IDX_IBT_WATCH')),   // 관심 주인 칸 + 인덱스(NEXT 174)
  // ---- 062~099 (NEXT 174 후속). 표·칸·인덱스·코드는 파일이 만드는 것 전부 — 반만 적용된 경우도 잡는다 ----
  '062': probe(hasCodes('PREP_EVENT', ['OPEN_START'])),
  '063': probe(hasColumns('INST_BID_TARGET', ['AIM_RANK_CD']), hasColumns('INST_BID_TARGET_REQ_ITEM', ['AIM_RANK_CD']), hasCodes('TARGET_AIM_RANK', ['FIRST', 'SECOND', 'SINGLE', 'MAIN_BANK'])),
  '064': probe(hasColumns('BID_CASES', ['BID_SUBJECT_CD', 'BID_SUBJECT_ETC']), hasCodes('BID_SUBJECT', ['MAIN_BANK', 'FUND_MGMT', 'CORP_CARD', 'ETC'])),
  '065': probe(hasColumns('BID_CASES', ['BID_RANK_CD'])),
  '066': probe(hasColumns('INST_BID_TARGET', ['BID_SUBJECT_CD', 'BID_SUBJECT_ETC', 'BID_CASE_ID', 'AIM_RANK_ETC']), hasIndex('INST_BID_TARGET', 'IDX_IBT_CASE'), hasColumns('INST_BID_TARGET_REQ_ITEM', ['BID_SUBJECT_CD', 'BID_SUBJECT_ETC', 'AIM_RANK_ETC']), hasCodes('TARGET_AIM_RANK', ['OTHER'])),
  '067': probe(hasCodes('DASH_MARK', ['WON', 'LOST'])),
  '068': probe(hasColumns('BOARD_MATERIAL', ['AGENDA_NO'])),
  '069': probe(hasTables(['BID_PREP_DOC_ITEM'])),
  '070': probe(hasTables(['BID_PREP_DOC_LINK'])),
  '071': probe(hasCodes('PREP_EVENT', ['DOC_ADD', 'DOC_EDIT', 'DOC_DEL', 'DOC_LINK', 'DOC_UNLINK']), hasCodes('PREP_DOC_KIND', ['REQ', 'OPT', 'NA'])),
  '072': probe(hasTables(['MIG072_TARGET_TAG']), hasCodes('TARGET_TAG', ['RETAIN_PRIVATE', 'NEW_PRIVATE'])),
  '074': probe(hasTables(['MENU_ORDER_HEAD', 'MENU_ORDER'])),
  '075': probe(hasColumns('BID_PREP_DOC_ITEM', ['CHECKED_YN', 'CHECKED_BY', 'CHECKED_AT', 'CHECKED_VERIFIED']), hasCodes('PREP_EVENT', ['DOC_CHECK', 'DOC_UNCHECK'])),
  '076': probe(hasColumns('BID_PREP_DOC_ITEM', ['NA_REASON_CD']), hasCodes('PREP_DOC_NA_REASON', ['01', '02'])),
  '077': probe(hasTables(['BID_PREP_PLAN'])),
  '078': probe(hasColumns('BID_PREP', ['ORIGIN_CD', 'ORIGIN_EMP_NO']), hasIndex('BID_PREP', 'IDX_BP_ORIGIN'), hasCodes('PREP_ORIGIN', ['GOAL', 'WATCH']), hasCodes('PREP_EVENT', ['WATCH_TO_GOAL'])),
  '079': probe(hasTables(['BID_PREP_STAGE']), hasColumns('BID_PREP_PLAN', ['DATE_TBD_YN'])),
  '080': probe(hasTables(['ORG_UNIT', 'USER_ORG_SCOPE', 'BID_CASE_DEPT']), hasColumns('USERS', ['ORG_UNIT_CD']), hasIndex('USERS', 'IDX_USERS_ORG')),
  '081': probe("(SELECT COUNT(*) FROM ORG_UNIT WHERE UNIT_CD IN ('GRP_INST','D_INST_SALES','T_SALES_LOCAL','T_SALES_PUBLIC','D_INST_BIZ','T_BIZ_COURT','T_BIZ_HOSP','D_INST_IT','T_IT_LOCAL','T_IT_COURT'))=10", hasCodes('ORG_MODE', ['ENFORCE'])),
  '082': probe(hasTables(['BID_IT_ASSIGNMENT', 'BID_IT_ASSIGN_LOG'])),
  '083': probe(hasColumns('BID_PREP_DOC_ITEM', ['COPIES_TEXT', 'FORM_NOTE', 'GROUP_NAME', 'SRC_ATTACH_ID', 'SRC_PAGE', 'SRC_LINE', 'SRC_RUN_ID']), hasTables(['BID_PREP_DOC_IMPORT', 'BID_PREP_DOC_SRC']), hasCodes('PREP_EVENT', ['DOC_IMPORT'])),
  '084': probe(hasColumns('BID_PREP_DOC_ITEM', ['UNUSED_YN', 'UNUSED_BY', 'UNUSED_AT', 'UNUSED_VERIFIED']), hasCodes('PREP_EVENT', ['DOC_UNUSE', 'DOC_RESTORE'])),
  '087': probe(hasColumns('BID_PREP_STAGE', ['FACT_DATE'])),
  '091': probe(hasTables(['BID_PREP_CMT_SET', 'BID_PREP_CMT_ROW', 'BID_PREP_CMT_MEMO'])),
  '092': probe(hasColumns('BID_IT_ASSIGNMENT', ['KIND_CD', 'REQ_ID']), hasColumns('BID_IT_ASSIGN_LOG', ['REQ_ID']), hasTables(['BID_PROPOSAL_REQ'])),
  '094': probe(hasTables(['BID_EVENT_SCHED', 'BID_EVENT_REMIND'])),
  '095': probe("(SELECT COUNT(*) FROM INSTITUTIONS WHERE NAME_KO IN ('강원특별자치도영월의료원','국립강원전문과학관','한국수치모델개발원','한국체육대학교'))=4"),   // 데이터 INSERT — 이름 기준(파일의 NOT EXISTS 와 같은 기준)
  '096': probe(hasColumns('BID_PREP_STAGE', ['CONSULTATION_CD'])),
  '098': probe(hasColumns('TASKS', ['LAST_DECISION_CD', 'LAST_DECIDED_BY', 'LAST_DECIDED_AT'])),
  // 099 는 INSERT 만 한다(대상이 0건일 수도 있어 행 존재로는 판정 못 함) — 파일이 채우려던 조건에 아직 남은 건이 0이면 적용(또는 불필요) 상태.
  '099': probe("(SELECT COUNT(*) FROM BID_PREP P WHERE P.STATE_CD IN ('IN_PROGRESS','APPROVAL_PENDING','WRITABLE','WRITING') AND P.ORIGIN_CD='GOAL' AND CHAR_LENGTH(P.BID_CASE_ID)<=56 AND EXISTS (SELECT 1 FROM BID_IT_ASSIGNMENT A WHERE A.BID_CASE_ID=P.BID_CASE_ID AND A.ACTIVE_YN=1 AND A.KIND_CD='DS') AND NOT EXISTS (SELECT 1 FROM TASKS T WHERE T.BID_CASE_ID=P.BID_CASE_ID AND T.TEAM='디자이너'))=0"),
  '100': probe(hasColumns('BID_PREP_CMT_ROW', ['AMT_TOTAL'])),   // 칸 존재(INSERT 변환 여부는 보지 않는다 — 반쯤 적용 뒤 손으로 마무리한 경우 기록용)
  '102': probe(hasIndex('APPROVAL_REQUEST', 'IDX_AR_STATUS_TYPE')),   // NEXT 172 — 인덱스 존재
  '103': probe(hasTables(['MIG103_DOC_UNUSE'])),   // NEXT 175 — 기록표 존재(데이터 이동 파일이라 표 하나로 판정)
  // NEXT 161 — 이름만 바꾸는 데이터 UPDATE. 19건 중 009 시드에 있는 11명(L01 이 넣는 8명은 L01 을 아직 안 돌렸을 수 있어 제외)이 새 이름이고,
  // 19명 중 이미 있는 행은 모두 새 이름일 때(=이름이 안 맞는 행이 없을 때) 적용 상태.
  '104': probe(
    "(SELECT COUNT(*) FROM USERS WHERE (EMP_NO,NAME) IN (('3918264','1대리'),('5047192','2과장'),('2674805','3부장'),('7130526','4사원'),('4482971','5대리'),('6295038','6과장'),('1857403','7대리'),('9026715','8과장'),('1473958','10본부장'),('5640327','11부부장'),('8892046','19부부장')))=11",
    "(SELECT COUNT(*) FROM USERS WHERE EMP_NO IN ('1290574','3806152','6731049','4159283','5823617','9164830','2537194','6942815') AND (EMP_NO,NAME) NOT IN (('1290574','9대표'),('3806152','12부장'),('6731049','18부장'),('4159283','13팀장'),('5823617','14팀장'),('9164830','15대리'),('2537194','16대리'),('6942815','17계장')))=0"),
  // NEXT 178 — 코드 1행 + 채우기 조건에 남은 건 0(INSERT 만 하는 파일이라 099 와 같은 방식)
  '105': probe(hasCodes('PREP_EVENT', ['WRITE_START_ASSIGN']),
    "(SELECT COUNT(*) FROM BID_PREP P WHERE P.STATE_CD IN ('IN_PROGRESS','APPROVAL_PENDING','WRITABLE','WRITING') AND P.ORIGIN_CD='GOAL' AND ((EXISTS (SELECT 1 FROM BID_IT_ASSIGNMENT A WHERE A.BID_CASE_ID=P.BID_CASE_ID AND A.ACTIVE_YN=1 AND A.KIND_CD IN ('IT','DS')) AND NOT EXISTS (SELECT 1 FROM TASKS T WHERE T.BID_CASE_ID=P.BID_CASE_ID AND T.TEAM='영업')) OR (EXISTS (SELECT 1 FROM BID_IT_ASSIGNMENT A WHERE A.BID_CASE_ID=P.BID_CASE_ID AND A.ACTIVE_YN=1 AND A.KIND_CD='IT') AND NOT EXISTS (SELECT 1 FROM TASKS T WHERE T.BID_CASE_ID=P.BID_CASE_ID AND T.TEAM='전산'))))=0"),
  // NEXT 203 — 100번대 누락 보완. 109는 선택 시드 계정 부재와 113의 후속 이름을 허용한다.
  '106': probe(hasTables(['INST_TERM_CYCLE'])),
  '107': probe(hasColumns('BID_PREP_LOG', ['STOP_KIND_CD', 'END_REASON_CD']),
    "(SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='BID_PREP_LOG' AND CONSTRAINT_TYPE='CHECK' AND UPPER(CONSTRAINT_NAME) IN ('CK_BPL_STOP_KIND','CK_BPL_END_REASON'))=2"),
  '108': probe(hasTables(['BID_PREP_LOST_FINISH'])),
  '109': probe(...ALPHA_NAMES.map(([emp, ...names]) =>
    `(SELECT COUNT(*) FROM USERS WHERE EMP_NO='${emp}' AND (NAME IS NULL OR NAME COLLATE utf8mb4_bin NOT IN (${sqlList(names)})))=0`)),
  // 참조 행이 없으면 UPDATE가 불필요한 상태도 허용한다(099와 같은 원칙).
  '110': probe(...noCopiedNames(OLD_ALPHA_NAMES)),
  '111': probe(hasTables(['USER_TODAY_PIN'])),
  '113': probe("(SELECT COUNT(*) FROM USERS WHERE EMP_NO='5640327' AND (NAME IS NULL OR NAME COLLATE utf8mb4_bin<>'팀장 C'))=0",
    "(SELECT COUNT(*) FROM USERS WHERE EMP_NO='8892046' AND (NAME IS NULL OR NAME COLLATE utf8mb4_bin<>'팀장 D'))=0",
    ...noCopiedNames(['부부장 A', '부부장 B'])),
  '114': probe("(SELECT COUNT(*) FROM PREP_TASK_DEF WHERE TASK_CD='T4' AND READY_YN=1)=1"),
  '115': probe("(SELECT COUNT(*) FROM ORG_UNIT WHERE UNIT_CD='T_BIZ_UNIV' AND UNIT_LEVEL='TEAM' AND PARENT_CD='D_INST_BIZ' AND FUNC_CD='SALES')=1",
    "(SELECT COUNT(*) FROM ORG_UNIT WHERE UNIT_CD='T_BIZ_HOSP' AND UNIT_NAME='병원팀')=1"),
  // 12-16 공고 기간 — 칸 8개 존재
  '116': probe(hasColumns('NOTICE_ROUND_LOG', ['NOTICE_START_DATE', 'NOTICE_START_TBD', 'NOTICE_END_DATE', 'NOTICE_END_TBD', 'PREV_NOTICE_START_DATE', 'PREV_NOTICE_START_TBD', 'PREV_NOTICE_END_DATE', 'PREV_NOTICE_END_TBD'])),
  '117': probe(hasTables(['NOTICE_DIGEST_SEND']),
    hasColumns('NOTICE_DIGEST_SEND', ['SCOPE_CD','WEEK_START','SENT_AT','RECIPIENT_COUNT','ITEM_COUNT']),
    "(SELECT COUNT(*) FROM information_schema.KEY_COLUMN_USAGE WHERE CONSTRAINT_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='NOTICE_DIGEST_SEND' AND CONSTRAINT_NAME='PRIMARY')=2",
    "(SELECT COUNT(*) FROM information_schema.KEY_COLUMN_USAGE WHERE CONSTRAINT_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='NOTICE_DIGEST_SEND' AND CONSTRAINT_NAME='PRIMARY' AND ((UPPER(COLUMN_NAME)='SCOPE_CD' AND ORDINAL_POSITION=1) OR (UPPER(COLUMN_NAME)='WEEK_START' AND ORDINAL_POSITION=2)))=2",
    "(SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE() AND UPPER(TABLE_NAME)='NOTICE_DIGEST_SEND' AND CONSTRAINT_TYPE='CHECK' AND UPPER(CONSTRAINT_NAME) IN ('CK_NDS_RECIPIENTS','CK_NDS_ITEMS'))=2"),
  '118': probe("(SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP='NOTICE_STATUS' AND CODE='DELAYED' AND CODE_NAME='미정(지연·재공고 대기)')=1"),
  '119': probe(hasColumns('INSTITUTIONS', ['CONTRACT_EXPIRY']),
    hasTables(['NOTICE_OBSERVATION','NOTICE_ESTIMATE_SNAPSHOT']),
    hasColumns('NOTICE_OBSERVATION', ['INSTITUTION_ID','ACTUAL_ROUND','INSTITUTION_KIND','CYCLE_YEARS','POSTED_AT','EXPIRING_END','NOTICE_TYPE','SOURCE_URL','BUNDLE_ID','REVIEW_STATUS','REVIEWED_BY','REVIEWED_AT','DEMO']),
    hasColumns('NOTICE_ESTIMATE_SNAPSHOT', ['INSTITUTION_ID','ROUND_ANCHOR','FIRST_DATE','METHOD','RANGE_START','RANGE_END','OBSERVATION_COUNT','INSTITUTION_COUNT','BUNDLE_COUNT','INSUFFICIENT_REASON','ALGORITHM_VERSION','SOURCE','LEAD_DAYS','CREATED_AT']),
    "(SELECT COUNT(*) FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA=DATABASE() AND CONSTRAINT_NAME='PRIMARY' AND UPPER(TABLE_NAME)='NOTICE_OBSERVATION' AND ((UPPER(COLUMN_NAME)='INSTITUTION_ID' AND ORDINAL_POSITION=1) OR (UPPER(COLUMN_NAME)='ACTUAL_ROUND' AND ORDINAL_POSITION=2)))=2",
    "(SELECT COUNT(*) FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA=DATABASE() AND CONSTRAINT_NAME='PRIMARY' AND UPPER(TABLE_NAME)='NOTICE_ESTIMATE_SNAPSHOT' AND ((UPPER(COLUMN_NAME)='INSTITUTION_ID' AND ORDINAL_POSITION=1) OR (UPPER(COLUMN_NAME)='ROUND_ANCHOR' AND ORDINAL_POSITION=2)))=2"),
  // 120 preserves non-empty user values; no historical observations are seeded.
  '120': probe(hasColumns('INSTITUTIONS', ['CONTRACT_EXPIRY']),
    "(SELECT COUNT(*) FROM INSTITUTIONS WHERE INSTITUTION_ID IN ('g2b-B340004','g2b-Z003317','g2b-Z003969','g2b-Z004843','gwanak','lg-26-093fd6bcda','lg-26-0b093a27cc','lg-26-2d436eee6c','lg-26-7ed2f55c27','lg-26-9370084dfe','lg-26-94a51d3c6a','lg-26-9e8cc3273e','lg-26-a89d96c4c2','lg-26-aa017ca430','lg-26-d8a5ca61cd','lg-26-dd5d3d2f47','lg-26-e7b6137ade','lg-26-f19c4d9f58','lg-26-f7a1514511','lg-26-f923ebdf41','lg-27-00eeaed790','lg-27-1119351695','lg-27-1b104c4da6','lg-27-244c0c66b6','lg-27-24e084f1c5','lg-27-740be3e0ec','lg-27-7c6d08afe3','lg-27-adc63988b7','lg-27-ae5d9eaf56','lg-28-507fb197f2','lg-28-e28cc7e476','lg-30-338d40968c','lg-30-3b93f7e8d4','lg-30-7e244d6bc9','lg-30-acb5cec398','lg-30-d53eaece00','lg-30-f7e51e054f','lg-31-0189683e1e','lg-31-1802a826da','lg-31-65fcd4d8ee','lg-31-6ed7802483','lg-31-7182b5a716','lg-31-f6d939ef9f','lg-41-1f086355c7','lg-41-22526db18c','lg-41-3cb5e96167','lg-41-69d7d6da68','lg-41-70ceb322a0','lg-41-74703a37d5','lg-41-77433edc2c','lg-41-7c7d84214d','lg-41-82780f4398','lg-41-82e6f9c302','lg-41-97977f6b88','lg-41-9f78e32bca','lg-41-ad4e59181f','lg-41-b6480e3dbf','lg-41-bef7e7ad8e','lg-41-bf637c321d','lg-41-c54f87d966','lg-41-ca7b1020c1','lg-41-d2dfbc4eab','lg-41-d628dc9b4f','lg-41-ed63b620db','lg-41-ef402ef502','lg-41-ef6e73e86c','lg-41-f32c7cb2cf','lg-41-f33f3e78c4','lg-41-f9d59d9f95','lg-41-feae2a92e0','lg-42-058f6a7857','lg-42-3236a21e3d','lg-42-3df9022c0d','lg-42-44cbd0db48','lg-42-60b259dfc5','lg-42-718f7069dd','lg-42-72b7f096ef','lg-42-73383f995d','lg-42-9c5b8205d7','lg-42-bf334c6dd9','lg-42-c46b147885','lg-42-d1404c889f','lg-42-d249d52928','lg-42-ddcd1c31cf','lg-42-dde7e7b9e5','lg-43-3aa3672cdd','lg-43-3cdda33460','lg-43-4925d7843c','lg-43-67cf2cae3d','lg-43-9cc45b3381','lg-43-c08be0e429','lg-43-c107c1d73a','lg-43-c7a85d1807','lg-43-dee787ff3d','lg-43-e964bc344b','lg-44-0b318036ba','lg-44-2e16fb3278','lg-44-32f03bd415','lg-44-3eaeb3311c','lg-44-4f3dcb9ad4','lg-44-6c22823315','lg-44-8d8980494c','lg-44-aee102581a','lg-44-c69dea8c26','lg-44-cd1f3da5e6','lg-44-e06fa9d9cc','lg-44-e951f50faa','lg-45-0404ff42ff','lg-45-14326a2d11','lg-45-1928f89b78','lg-45-22df4a77a3','lg-45-2c11358553','lg-45-380f720d0d','lg-45-53be5f9566','lg-45-5a5a559480','lg-45-6b608a08aa','lg-45-822bb0aace','lg-45-c6f3e43480','lg-45-cbb780719e','lg-45-f5765b0c28','lg-46-096c28848b','lg-46-15cecfc295','lg-46-173cec9d5a','lg-46-1c68779da0','lg-46-2444e0cee6','lg-46-31ac590105','lg-46-329652b290','lg-46-3fd289a0e7','lg-46-4fe75f4480','lg-46-509d311f5c','lg-46-54e067d436','lg-46-59cb6145f9','lg-46-6a9ad9b088','lg-46-9cd9909a18','lg-46-a9d4aa5af2','lg-46-bc7ed1fbd3','lg-46-bf966ecaee','lg-46-c1563ca1e1','lg-46-c93aeb8a08','lg-46-dcb98666ca','lg-46-df7a662715','lg-46-e5eb13d60b','lg-46-eea0b065b8','lg-46-f6f171a993','lg-46-f733a292a0','lg-46-f96244006a','lg-47-22af808114','lg-47-4533eba038','lg-47-46c0a088b0','lg-47-4b44a4fc0d','lg-47-4dfde1b9e3','lg-47-5b75305e4f','lg-47-61fa4c5ecb','lg-47-6622fb8147','lg-47-707c2d224b','lg-47-85bc30fe9b','lg-47-89ef7cf636','lg-47-8bc14335ed','lg-47-9329eacaec','lg-47-a2d0a5195c','lg-47-ae9d5d3c71','lg-47-d7f48d7838','lg-47-e35fb5859a','lg-47-e973c032d5','lg-47-ebae6a3b9f','lg-47-f3f6cf612b','lg-48-0536bfedbf','lg-48-0b681fd759','lg-48-13f3c0fb2b','lg-48-260475888f','lg-48-3bfa107769','lg-48-60c55c5e78','lg-48-6afc05b5c1','lg-48-7a4963b412','lg-48-7f37fabd71','lg-48-854714a78b','lg-48-a3dd73c077','lg-48-b54cb7a9bf','lg-48-b5ce46c085','lg-48-bb401b138e','lg-48-c9d529d3ca','lg-48-ca84fd8428','lg-48-dfbcedf577','lg-48-f5358efaa0','lg-50-17f4a9b5da','mapo','nm-1966357238','nm-4a16e592a6','nm-53e4205113','nm-792c8c1ec5','nm-89a5d46b18','nm-a06bb530dc','nm-c50aa739c4','nm-eacbd354c2','org-7010000','org-7140000','org-7150000','org-7240000','org-7310000','org-7430000','org-7480000','org-7530000','org-8000000','org-8140000','org-8321000','org-8750000','org-9010000','org-9300000','org-9740150','org-9740282','org-9740288','org-9740315','org-9740365','org-9740371','org-9740375','org-9740428','org-9740434','org-9740438','org-9740475','org-9740528','org-9740623','org-9740641','org-9740652','org-9740717','org-9740723','org-9740794','org-9740800','org-9740804','org-9740806','org-9740894','org-9740922','org-9740961','org-9740981','org-9741366','org-9741664','org-9741738','org-9741771','org-9741831','org-9741856','seongbuk') AND CONTRACT_EXPIRY IS NULL)=0"),
  // 121 기관 아카이브 검색 — 표 3개 + 표별 칸 전부(반만 적용된 경우도 잡음) + 기본키
  '121': probe(hasTables(['ARCHIVE_QUERY', 'ARCHIVE_QUERY_CITE', 'ARCHIVE_ACT']),
    hasColumns('ARCHIVE_QUERY', ['QUERY_ID','EMP_NO','EMP_VERIFIED','QUESTION','F_INST_ID','F_KINDS','F_FROM','F_TO','ANSWER_MODE','FALLBACK_CD','ANSWER_JSON','CITE_CNT','MODEL_NAME','ELAPSED_MS','SCREEN_ID','BUTTON_ID','UI_VALID','CREATED_AT']),
    hasColumns('ARCHIVE_QUERY_CITE', ['ROW_ID','QUERY_ID','CITE_NO','KIND_CD','REF_KEY','SHOWN_CD','SHOWN_AT']),
    hasColumns('ARCHIVE_ACT', ['ACT_ID','QUERY_ID','KIND_CD','REF_KEY','ACTION_CD','OUTCOME','ACTOR_EMP_NO','EMP_VERIFIED','SCREEN_ID','BUTTON_ID','UI_VALID','LOGGED_AT']),
    hasIndex('ARCHIVE_QUERY', 'IDX_AQ_EMP'), hasIndex('ARCHIVE_QUERY_CITE', 'IDX_AQC_QID'), hasIndex('ARCHIVE_ACT', 'IDX_AQA_ACTOR')),
  // 122 PT 담당자(사용자 12-20) — 표 2개 + 칸 전부 + 인덱스
  '122': probe(hasTables(['BID_PT_OWNER', 'BID_PT_OWNER_LOG']),
    hasColumns('BID_PT_OWNER', ['BID_CASE_ID','EMP_NO','ACTIVE_YN','ADDED_BY','ADDED_AT','REMOVED_BY','REMOVED_AT']),
    hasColumns('BID_PT_OWNER_LOG', ['LOG_ID','BID_CASE_ID','ACTION_CD','TARGET_EMP_NO','ACTOR_EMP_NO','EMP_VERIFIED','SCREEN_ID','BUTTON_ID','UI_VALID','CAUSE_CD','LOGGED_AT']),
    hasIndex('BID_PT_OWNER', 'IDX_BPO_EMP'), hasIndex('BID_PT_OWNER_LOG', 'IDX_BPOL_CASE')),
};

/** versions → { targets(파일), skipped(이미 기록), errors }. 파일 없음·검사 없음은 errors. */
export function planMark(versions, files, applied) {
  const byVer = new Map(files.map((f) => [f.version, f]));
  const targets = [], skipped = [], errors = [];
  for (const v of versions) {
    const f = byVer.get(v);
    if (!f) errors.push(`${v}: 해당 번호의 파일이 없습니다`);
    else if (applied.has(v)) skipped.push(v);
    else if (!SCHEMA_PROBES[v]) errors.push(`${v}: 적용 여부를 확인할 검사가 없어 기록하지 않습니다(SCHEMA_PROBES 에 추가 필요)`);
    else targets.push(f);
  }
  return { targets, skipped, errors };
}

/** 오래된(기본 1시간) apply-mysql-XXXXXX 임시 폴더를 지운다 — 강제 종료로 finally·exit 훅이 못 돈 경우의 마지막 방어. 지운 폴더 이름 목록을 돌려준다. */
export function sweepStaleTempDirs(io = {}) {
  const { tmpdir = os.tmpdir(), now = Date.now(), maxAgeMs = 3600000 } = io;
  const removed = [];
  let names;
  try { names = readdirSync(tmpdir); } catch { return removed; }
  for (const n of names) {
    if (!/^apply-mysql-[A-Za-z0-9]{6}$/.test(n)) continue;
    const p = path.join(tmpdir, n);
    try {
      const st = lstatSync(p);   // 링크는 따라가지 않는다
      if (!st.isDirectory() || now - st.mtimeMs < maxAgeMs) continue;
      rmSync(p, { recursive: true, force: true });
      removed.push(n);
    } catch { /* 건드릴 수 없으면 그대로 둔다 */ }
  }
  return removed;
}

export function planMigrations(files, applied) {
  const pending = [], done = [], mismatched = [];
  for (const f of files) {
    const rec = applied.get(f.version);
    if (!rec) pending.push(f);
    else if (rec.checksum !== f.sha) mismatched.push({ ...f, recorded: rec.checksum });
    else done.push(f);
  }
  const have = new Set(files.map((f) => f.version));
  const orphans = [...applied.keys()].filter((v) => !have.has(v)).sort();
  return { pending, done, mismatched, orphans };
}
/**
 * (GPT_CODE)특정 SQL 파일의 checksum과 DB 기록 비교
 *
 * 결과:
 * - MATCH: checksum 일치
 * - MISMATCH: checksum 불일치
 * - NOT_APPLIED: DB 적용 기록 없음
 */
export function compareChecksum(file, applied) {
  const version = file.version;
  const record = applied.get(version);

  if (!record) {
    return {
      status: 'NOT_APPLIED',
      file: file.name,
      current: file.sha,
      recorded: null
    };
  }

  if (record.file_name !== file.name) {
    return {
      status: 'MISMATCH',
      file: file.name,
      current: file.sha,
      recorded: record.checksum,
      recordedFile: record.file_name
    };
  }

  if (record.checksum !== file.sha) {
    return {
      status: 'MISMATCH',
      file: file.name,
      current: file.sha,
      recorded: record.checksum,
      recordedFile: record.file_name
    };
  }

  return {
    status: 'MATCH',
    file: file.name,
    current: file.sha,
    recorded: record.checksum
  };
}
// ---------- 로컬 전용 시드 (db-local/mysql/L*.sql) ----------
// 기록은 SCHEMA_MIGRATION 에 VERSION='L01'(칸이 10자라 짧은 키), FILE_NAME=파일명 으로 남긴다 — 번호 파일(3자리 숫자)과 겹치지 않는다.
const SEED_ID_RE = /^L\d{2}$/;
const SEED_FILE_RE = /^(L\d{2})_[A-Za-z0-9_]+\.sql$/;
const ORG_REQUIRES = ['080', '081', '082'];
// probe 는 '특정 새 이름'이 아니라 '옛 이름(104 이전)이 아니다'로 본다 — 이후 번호 파일(109 등)이 이름을 다시 바꿔도 통과하도록 옛 이름 부재로 본다.
export const L01_EMP_NOS = ['1290574', '3806152', '6731049', '4159283', '5823617', '9164830', '2537194', '6942815'];
export const L01_OLD_NAMES = ['김대표', '정사업', '남전산', '강법원', '유병원', '하법원', '구병원', '탁병원'];
export const L03_OLD_NAMES = ['백수아', '조본부장'];
export function sqlList(a) {
  return a.map((s) => `'${s.replace(/\\/g, '\\\\').replace(/'/g, "''")}'`).join(',');
}
export const LOCAL_SEEDS = [
  // auto: 옵션 없이 자동 적용 / record: 적용 기록을 남겨 한 번만 / probe: --mark-local-seed 가 '정말 적용돼 있나' 확인하는 검사
  { id: 'L01', file: 'L01_org_users.sql', auto: true, record: true, requires: ORG_REQUIRES,
    // 8 사번이 모두 있고, 그중 옛 이름을 가진 행이 0 이면 통과(NEXT 161). 이름이 104 숫자 이름이든 109 알파벳 이름이든 상관없다.
    probe: `SELECT IF((SELECT COUNT(*) FROM USERS WHERE EMP_NO IN (${sqlList(L01_EMP_NOS)}))=${L01_EMP_NOS.length} AND (SELECT COUNT(*) FROM USERS WHERE EMP_NO IN (${sqlList(L01_EMP_NOS)}) AND NAME IN (${sqlList(L01_OLD_NAMES)}))=0,1,0);` },
  // 배열 순서 = 실행 순서. L03 은 L01 바로 뒤(L02 가 가드로 멈춰도 이름은 맞춰지게).
  { id: 'L03', file: 'L03_org_exec_name.sql', auto: true, record: true, requires: ORG_REQUIRES,
    // 1473958 행이 있고 이름이 옛 이름이 아님 — 109 가 '본부장 A' 로 바꿔도 통과.
    probe: `SELECT IF((SELECT COUNT(*) FROM USERS WHERE EMP_NO='1473958' AND NAME NOT IN (${sqlList(L03_OLD_NAMES)}))=1,1,0);` },
  // NEXT 196 — 대학병원팀 가상 계정 분리. 115(대학교팀 코드)가 있어야 돈다 — 115 전 DB·시험 가짜 DB 에서는 건너뛴다.
  { id: 'L04', file: 'L04_org_biz_split.sql', auto: true, record: true, requires: [...ORG_REQUIRES, '115'],
    probe: "SELECT IF((SELECT COUNT(*) FROM USERS WHERE EMP_NO='7315862' AND ORG_UNIT_CD='T_BIZ_HOSP')=1,1,0);" },
  // 공공기관팀 대리 가상 계정 '대리 F'(4826153). T_SALES_PUBLIC 은 081 에 있고 팀장 5640327 은 L01 이 그 팀으로 옮기므로 L01 뒤에 돈다.
  { id: 'L05', file: 'L05_org_public_staff.sql', auto: true, record: true, requires: ORG_REQUIRES,
    probe: "SELECT IF((SELECT COUNT(*) FROM USERS WHERE EMP_NO='4826153' AND ORG_UNIT_CD='T_SALES_PUBLIC')=1,1,0);" },
  // L01 미적용 로컬 DB의 기존 가상 영업 계정만 보정 — 명시할 때만 실행.
  { id: 'L06', file: 'L06_org_existing_teams.sql', auto: false, record: true, requires: ORG_REQUIRES,
    probe: "SELECT IF((SELECT COUNT(*) FROM USERS WHERE (EMP_NO IN ('5047192','3918264','3361829','7742059') AND ORG_UNIT_CD='T_SALES_LOCAL') OR (EMP_NO IN ('5640327','2189346','5934710') AND ORG_UNIT_CD='T_SALES_PUBLIC') OR (EMP_NO='8470251' AND ORG_UNIT_CD='T_BIZ_COURT'))=8,1,0);" },
  { id: 'L07', file: 'L07_org_existing_head.sql', auto: false, record: true, requires: ORG_REQUIRES,
    probe: "SELECT IF((SELECT COUNT(*) FROM USERS WHERE EMP_NO='2674805' AND ROLE='영업부장' AND ORG_UNIT_CD='D_INST_SALES')=1,1,0);" },
  { id: 'L02', file: 'L02_org_enforce_on.sql', auto: false, record: false, requires: ORG_REQUIRES, probe: null, backfill: true },   // 스위치 켜기 — 명시할 때만, 매번 실행
  { id: 'L09', file: 'L09_org_enforce_off.sql', auto: false, record: false, requires: ORG_REQUIRES, probe: null },  // 스위치 끄기
];

export function isLocalHost(host) {
  return ['localhost', '127.0.0.1', '::1'].includes(String(host).toLowerCase());
}

/** 'L01,l02' → ['L01','L02'] (정렬·중복 제거). 모르는 ID 는 오류. */
export function parseSeedIds(s, flag) {
  const ids = String(s).split(',').map((x) => x.trim().toUpperCase());
  const known = new Set(LOCAL_SEEDS.map((d) => d.id));
  const bad = ids.filter((x) => !known.has(x));
  if (bad.length) throw new Error(`${flag} 값이 올바르지 않습니다(${bad.join(',') || '빈 값'}). 가능: ${[...known].join(', ')}`);
  return [...new Set(ids)].sort();
}

export function seedInsertSql(rows, by) {
  const safeBy = String(by).replace(/[^A-Za-z0-9._ ()-]/g, '_').slice(0, 80);
  const values = rows.map((r) => {
    if (!SEED_ID_RE.test(r.id) || !SEED_FILE_RE.test(r.file) || !/^[0-9a-f]{64}$/.test(r.sha)) throw new Error('기록할 값이 올바르지 않습니다');
    return `('${r.id}','${r.file}','${r.sha}','${safeBy}')`;
  });
  return `INSERT INTO ${TABLE} (VERSION, FILE_NAME, CHECKSUM, APPLIED_BY) VALUES ${values.join(',')};`;
}

/** 이미 기록된 시드의 체크섬만 현재 파일 값으로 고친다(--mark-local-seed 가 내용이 바뀐 시드를 맞출 때). */
export function seedUpdateSql(row, by) {
  const safeBy = String(by).replace(/[^A-Za-z0-9._ ()-]/g, '_').slice(0, 80);
  if (!SEED_ID_RE.test(row.id) || !SEED_FILE_RE.test(row.file) || !/^[0-9a-f]{64}$/.test(row.sha)) throw new Error('기록할 값이 올바르지 않습니다');
  return `UPDATE ${TABLE} SET FILE_NAME='${row.file}', CHECKSUM='${row.sha}', APPLIED_BY='${safeBy}' WHERE VERSION='${row.id}';`;
}

/** 적용 기록 Map 을 번호 파일용(3자리)과 시드용(L01…)으로 나눈다 — 시드 기록이 '파일 없는 번호' 경고로 보이지 않게. */
export function splitApplied(applied) {
  const migrations = new Map(), seeds = new Map();
  for (const [k, v] of applied) (SEED_ID_RE.test(k) ? seeds : migrations).set(k, v);
  return { migrations, seeds };
}

/**
 * 어떤 시드를 돌릴지 정한다(순수 함수).
 * seedFiles: [{id,file,sha}] 폴더에 실제 있는 시드, seedApplied: Map(id → {checksum}), migApplied: Set(적용된 번호)
 * opt: { noLocalSeed, localSeed: [ID]|null }
 * → { run:[{def,f}], done:[id], skipped:[{id,reason}], mismatched:[{id,f,recorded}] }
 */
export function planLocalSeeds(seedFiles, seedApplied, migApplied, opt) {
  const byId = new Map(seedFiles.map((f) => [f.id, f]));
  const run = [], done = [], skipped = [], mismatched = [];
  if (opt.noLocalSeed) return { run, done, skipped, mismatched };
  const explicit = new Set(opt.localSeed || []);
  for (const def of LOCAL_SEEDS) {
    if (explicit.size ? !explicit.has(def.id) : !def.auto) continue;
    const f = byId.get(def.id);
    if (!f) { skipped.push({ id: def.id, reason: `시드 파일(${def.file})이 없습니다` }); continue; }
    const missing = def.requires.filter((v) => !migApplied.has(v));
    if (missing.length) { skipped.push({ id: def.id, reason: `번호 파일 ${missing.join('·')} 가 적용되지 않아 건너뜁니다` }); continue; }
    const rec = def.record ? seedApplied.get(def.id) : null;
    if (rec) {
      if (rec.checksum === f.sha) done.push(def.id);
      else mismatched.push({ id: def.id, f, recorded: rec.checksum });
      continue;
    }
    run.push({ def, f });
  }
  return { run, done, skipped, mismatched };
}

function loadSeedFiles(dir) {
  let names;
  try { names = readdirSync(dir, { withFileTypes: true }).filter((e) => e.isFile()).map((e) => e.name); } catch { return []; }
  const known = new Map(LOCAL_SEEDS.map((d) => [d.file, d.id]));
  return names.filter((n) => known.has(n)).map((n) => {
    const buf = readFileSync(path.join(dir, n));
    return { id: known.get(n), file: n, buf, sha: checksum(buf) };
  });
}

// ---------- L02 앞뒤: 건의 부서 백필 · 가드 진단 ----------

/** ops/org_case_dept_backfill.sql 의 '<실행시각>' 형식: 현지 시각 + 오프셋('2026-12-03T10:00:00+09:00'). */
export function isoNow(d = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  const off = -d.getTimezoneOffset();
  const abs = Math.abs(off);
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
    + `${off < 0 ? '-' : '+'}${p(Math.floor(abs / 60))}:${p(abs % 60)}`;
}

export function fillBackfillSql(text, now) {
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}[+-]\d{2}:\d{2}$/.test(String(now))) throw new Error('실행시각 형식이 올바르지 않습니다');
  if (!String(text).includes("'<실행시각>'")) throw new Error("백필 SQL 에 '<실행시각>' 자리가 없습니다");
  return String(text).split('<실행시각>').join(now);
}

const L01_MARKER_SQL = "SELECT COUNT(*) FROM USERS WHERE EMP_NO = '1290574';";
const CASE_DEPT_COUNT_SQL = 'SELECT COUNT(*) FROM BID_CASE_DEPT;';

/** L02 직전 백필. → 종료 코드. L01 흔적이 없는 DB 는 건드리지 않는다(L02 가드가 멈추고 진단이 알려 준다). */
async function runBackfill(ctx, io, log, err) {
  const ask = async (sql) => {
    const r = await io.query(sql);
    if (r.code !== 0) throw new Error(String(r.stderr || '').trim() || '조회 실패');
    return Number(String(r.stdout).trim());
  };
  try {
    if (!(await ask(L01_MARKER_SQL))) { log('건의 부서 백필: L01 가상 계정이 없어 실행하지 않습니다.'); return 0; }
    if (!ctx.backfillSql) { err('중단: 백필 SQL(ops/org_case_dept_backfill.sql)을 읽지 못했습니다. L02 를 실행하지 않았습니다.'); return 1; }
    const sql = fillBackfillSql(ctx.backfillSql, ctx.now || isoNow());
    const before = await ask(CASE_DEPT_COUNT_SQL);
    const r = await io.runSql(Buffer.from(sql, 'utf8'));
    if (r.code !== 0) { err(`중단: 건의 부서 백필 실패 — L02 를 실행하지 않았습니다.\n${String(r.stderr || '').trim()}`); return 1; }
    log(`건의 부서 백필(ops/org_case_dept_backfill.sql): ${(await ask(CASE_DEPT_COUNT_SQL)) - before}건 추가`);
    return 0;
  } catch (e) {
    err(`중단: 건의 부서 백필 확인 실패 — L02 를 실행하지 않았습니다.\n${e.message}`);
    return 1;
  }
}

/**
 * L02 가드 조건별 읽기 전용 점검. from 은 L02_org_enforce_on.sql 의 조건과 같은 문장(시험이 대조한다) — L02 를 고치면 여기도.
 * select + from 의 결과 행이 있으면 그 조건에 걸린 것이다.
 */
export const L02_GUARD_CHECKS = [
  { code: 'L01', title: 'L01 가상 계정(9대표 1290574)이 없음', select: "SELECT '1290574'",
    from: "FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM USERS WHERE EMP_NO = '1290574')",
    fix: '옵션 없이 한 번 실행해 L01 을 적용하세요(손으로 적용했다면 기록·계정 상태를 확인).' },
  { code: 'P1', title: '사용 중인 소속 단위가 없는 조직 대상 사용자', select: 'SELECT u.EMP_NO',
    from: "FROM USERS u WHERE u.STATUS = 'ACTIVE' AND u.ROLE IN ('영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장', '임원') AND NOT EXISTS (SELECT 1 FROM ORG_UNIT o WHERE o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1)",
    fix: '시스템 관리에서 그 사번의 소속을 지정하거나, 시험용으로 만든 계정이면 비활성화하세요.' },
  { code: 'P2', title: '역할과 소속 단위가 맞지 않음', select: "SELECT CONCAT(u.EMP_NO, ' (', u.ROLE, ' / ', o.UNIT_CD, ')')",
    from: "FROM USERS u JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1 WHERE u.STATUS = 'ACTIVE' AND u.ROLE IN ('영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장', '임원', '예산팀', '예산팀장') AND NOT ( (u.ROLE IN ('영업팀', '영업팀장') AND o.UNIT_LEVEL = 'TEAM' AND o.FUNC_CD = 'SALES') OR (u.ROLE = '영업부장' AND o.UNIT_LEVEL = 'DEPT' AND o.FUNC_CD = 'SALES') OR (u.ROLE = '디자이너' AND o.FUNC_CD = 'SALES' AND o.UNIT_LEVEL IN ('DEPT', 'TEAM')) OR (u.ROLE IN ('전산팀', '전산팀장') AND o.FUNC_CD = 'IT' AND o.UNIT_LEVEL IN ('DEPT', 'TEAM')) OR (u.ROLE = '임원' AND o.UNIT_LEVEL = 'GROUP') OR (u.ROLE IN ('예산팀', '예산팀장') AND o.UNIT_LEVEL <> 'GROUP'))",
    fix: '역할에 맞는 단위로 소속을 옮기세요(영업팀·팀장=영업 팀, 영업부장=영업 부서, 전산=IT, 임원=그룹).' },
  { code: 'P3', title: '영업팀원의 결재자가 없거나 다른 팀', select: "SELECT CONCAT(u.EMP_NO, ' (결재자 ', IFNULL(u.APPROVER_EMP_NO, '없음'), ')')",
    from: "FROM USERS u LEFT JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '영업팀' AND (a.EMP_NO IS NULL OR a.ORG_UNIT_CD IS NULL OR u.ORG_UNIT_CD IS NULL OR a.ORG_UNIT_CD <> u.ORG_UNIT_CD)",
    fix: '결재라인에서 같은 팀의 팀장을 결재자로 지정하세요.' },
  { code: 'P3B', title: '영업팀장의 결재자가 상위 부서의 부장이 아님', select: "SELECT CONCAT(u.EMP_NO, ' (결재자 ', IFNULL(u.APPROVER_EMP_NO, '없음'), ')')",
    from: "FROM USERS u LEFT JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1 LEFT JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '영업팀장' AND (o.UNIT_CD IS NULL OR a.EMP_NO IS NULL OR a.ORG_UNIT_CD IS NULL OR a.ORG_UNIT_CD <> o.PARENT_CD)",
    fix: '결재라인에서 그 팀의 상위 부서 부장을 결재자로 지정하세요.' },
  { code: 'P4', title: '부서 기록이 없는 사전준비 건(백필로 부서를 못 정함)', select: "SELECT CONCAT(p.BID_CASE_ID, ' (확정자 ', IFNULL(p.CONFIRMED_BY, '없음'), ')')",
    from: "FROM BID_PREP p WHERE p.STATE_CD <> 'CANCELLED' AND NOT EXISTS (SELECT 1 FROM BID_CASE_DEPT d WHERE d.BID_CASE_ID = p.BID_CASE_ID)",
    fix: "확정자·배정자에게 영업 부서 소속이 없는 건입니다. 부서를 사람이 정해 넣으세요(기관영업부 D_INST_SALES, 기관사업부 D_INST_BIZ 등):\n"
      + "      INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) VALUES ('<건ID>', '<부서코드>', 'BF_MANUAL', NULL, '<지금 시각>');" },
  { code: 'P5', title: "결재자가 '임원'으로 지정된 사용자", select: "SELECT CONCAT(u.EMP_NO, ' (결재자 ', a.EMP_NO, ')')",
    from: "FROM USERS u JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO WHERE u.STATUS = 'ACTIVE' AND a.ROLE = '임원'",
    fix: '임원은 결재하지 않습니다. 결재라인을 부장까지로 바꾸세요.' },
  { code: 'P6', title: '열람 부서 지정의 주인이 본부장이 아니거나 범위가 부서가 아님', select: "SELECT CONCAT(s.EMP_NO, ' (', s.UNIT_CD, ')')",
    from: "FROM USER_ORG_SCOPE s LEFT JOIN USERS u ON u.EMP_NO = s.EMP_NO LEFT JOIN ORG_UNIT o ON o.UNIT_CD = s.UNIT_CD WHERE u.EMP_NO IS NULL OR NOT (u.ROLE = '임원' AND u.POSITION_TITLE = '본부장' AND u.APPROVAL_GRADE = 'DEPT_HEAD') OR o.UNIT_CD IS NULL OR o.UNIT_LEVEL <> 'DEPT'",
    fix: '그 열람 부서 지정(USER_ORG_SCOPE)을 지우거나 계정을 임원·본부장·DEPT_HEAD 로 맞추세요.' },
  { code: 'P7', title: '대표(임원·EXECUTIVE·직위 대표)가 정확히 1명이 아님',
    select: "SELECT CONCAT('대표 ', COUNT(*), '명: ', IFNULL(GROUP_CONCAT(u.EMP_NO), '없음'))",
    from: "FROM USERS u WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '임원' AND u.APPROVAL_GRADE = 'EXECUTIVE' AND u.POSITION_TITLE = '대표'",
    having: 'HAVING COUNT(*) <> 1', fix: '대표 계정이 1명이 되게 직위·등급·상태를 맞추세요.' },
];

export const guardCheckSql = (c) => `${c.select} ${c.from}${c.having ? ' ' + c.having : ''};`;

/** L02 가 멈춘 뒤: 걸린 조건·사번/건 ID·조치를 출력. SELECT 만 한다. */
export async function diagnoseL02(io, err = console.error) {
  err('L02 가드 점검(읽기 전용):');
  let hit = 0, failed = 0;
  for (const c of L02_GUARD_CHECKS) {
    const r = await io.query(guardCheckSql(c));
    if (r.code !== 0) { failed++; err(`  [${c.code}] 점검 실패: ${String(r.stderr || '').trim() || '오류'}`); continue; }
    const rows = String(r.stdout).split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
    if (rows.length === 0) continue;
    hit++;
    err(`  [${c.code}] ${c.title} — ${rows.slice(0, 20).join(', ')}${rows.length > 20 ? ` 외 ${rows.length - 20}건` : ''}`);
    err(`      조치: ${c.fix}`);
  }
  if (hit) err('조치한 뒤 --local-seed L02 를 다시 실행하세요. 스위치는 켜지 않았습니다.');
  else if (!failed) err('  걸린 가드 조건이 없습니다 — 위의 mysql 오류 메시지를 확인하세요.');
}

/**
 * 시드 적용 단계. io: { runSql(buf)→{code,stderr}, query(sql)→{code,stdout,stderr}, analyze(f,recorded)→{commit,commentOnly}|null, who }
 * ctx: { opt, seedFiles, seedApplied, migApplied(Set), dryRun, backfillSql(L02 직전 백필 원문), now(시험용) }
 * → 종료 코드(0 정상, 1 실패, 2 중단)
 */
export async function applyLocalSeeds(ctx, io, log = console.log, err = console.error) {
  const { opt, seedFiles, seedApplied, migApplied, dryRun } = ctx;
  if (opt.noLocalSeed) return 0;
  const explicit = !!(opt.localSeed && opt.localSeed.length);
  if (!isLocalHost(opt.host)) {
    if (explicit) { err(`거부: 로컬 시드는 localhost/127.0.0.1 에서만 적용합니다(현재 --host ${opt.host}). 아무것도 적용하지 않았습니다.`); return 2; }
    log(`로컬 시드: 호스트 ${opt.host} 는 localhost 가 아니라 건너뜁니다(시드는 가상 데이터라 로컬 DB 전용).`);
    return 0;
  }
  const plan = planLocalSeeds(seedFiles, seedApplied, migApplied, opt);
  for (const s of plan.skipped) log(`로컬 시드 ${s.id}: ${s.reason}`);
  for (const id of plan.done) log(`로컬 시드 ${id}: 이미 적용됨`);
  for (const m of plan.mismatched) {
    const v = io.analyze ? await io.analyze(m.f, m.recorded) : null;
    if (v && v.commentOnly) { err(`경고: 시드 ${m.f.file} 은 적용 뒤 주석·공백만 바뀌었습니다. 넘어갑니다.`); continue; }
    err(`중단: 시드 ${m.f.file} 의 내용이 적용 기록과 다릅니다(기록 ${String(m.recorded).slice(0, 12)}… / 현재 ${m.f.sha.slice(0, 12)}…). 시드는 적용하지 않았습니다.\n적용한 내용이 이미 DB에 있으면 --mark-local-seed ${m.id || m.f.id} 로 기록만 새 내용으로 맞추세요.`);
    return 2;
  }
  if (plan.run.length === 0) return 0;
  if (dryRun) {
    log('[dry-run] 로컬 시드 적용 예정:');
    for (const r of plan.run) log(`  ${r.f.file}${r.def.backfill ? ' (직전에 ops/org_case_dept_backfill.sql 실행 — dry-run 은 실행 안 함)' : ''}`);
    return 0;
  }
  for (const { def, f } of plan.run) {
    if (def.backfill) {
      const code = await runBackfill(ctx, io, log, err);
      if (code !== 0) return code;
    }
    log(`로컬 시드 적용 중 ${f.file} ...`);
    const r = await io.runSql(f.buf);
    if (r.code !== 0) {
      err(`중단: ${f.file}\n${String(r.stderr || '').trim()}`);
      if (def.record) err(`기록하지 않았습니다. 가드(중복 키 오류)는 '이미 적용됐거나 실데이터 DB'라는 뜻입니다. 이 DB 에 손으로 이미 적용했다면 --mark-local-seed ${def.id} 로 기록만 하세요.`);
      if (def.id === 'L02') await diagnoseL02(io, err);
      return 1;
    }
    if (def.record) {
      const rec = await io.query(seedInsertSql([{ id: def.id, file: f.file, sha: f.sha }], io.who || 'unknown'));
      if (rec.code !== 0) { err(`${f.file} 은 적용됐지만 기록표에 쓰지 못했습니다: ${String(rec.stderr || '').trim()}\n--mark-local-seed ${def.id} 로 기록을 맞추세요.`); return 1; }
    }
    log(`로컬 시드 ${def.id} 완료${def.record ? '' : '(기록 없음 — 명시할 때마다 실행)'}`);
  }
  return 0;
}

/** --mark-local-seed: 실제 적용 흔적을 probe 로 확인한 뒤 실행 없이 기록. */
export async function markLocalSeeds(ctx, io, log = console.log, err = console.error) {
  const { opt, seedFiles, seedApplied, dryRun } = ctx;
  if (!isLocalHost(opt.host)) { err(`거부: 로컬 시드는 localhost/127.0.0.1 에서만 다룹니다(현재 --host ${opt.host}).`); return 2; }
  const byId = new Map(seedFiles.map((f) => [f.id, f]));
  const targets = [], updates = [];
  for (const id of opt.markLocalSeed) {
    const def = LOCAL_SEEDS.find((d) => d.id === id);
    if (!def.record || !def.probe) { err(`중단: ${id} 는 기록 없이 매번 실행하는 스위치라 기록할 수 없습니다(--mark-local-seed 는 L01·L03·L04·L05·L06·L07 만).`); return 2; }
    const f = byId.get(id);
    if (!f) { err(`중단: 시드 파일(${def.file})이 없습니다.`); return 2; }
    const rec = seedApplied.get(id);
    const changed = !!rec && String(rec.checksum || '') !== f.sha;   // 기록은 있는데 파일 내용이 바뀐 경우
    if (rec && !changed) { log(`이미 기록됨: ${id}`); continue; }
    const r = await io.query(def.probe);
    if (r.code !== 0) { err(`중단: ${id} 검사 쿼리 실패: ${String(r.stderr || '').trim() || '오류'}`); return 1; }
    if (String(r.stdout).trim() !== '1') {
      err(changed
        ? `중단: ${id} 는 시드 내용이 바뀌었지만 새 내용의 흔적이 DB 에 없습니다. 먼저 필요한 번호 파일(예: 104)을 적용하세요. 기록을 바꾸지 않았습니다.`
        : `중단: ${id} 는 DB 에 적용된 흔적이 없습니다. 먼저 적용하거나(옵션 없이 실행) 번호를 빼세요. 아무것도 기록하지 않았습니다.`);
      return 2;
    }
    (changed ? updates : targets).push({ id, file: f.file, sha: f.sha });
  }
  if (targets.length === 0 && updates.length === 0) { log('기록할 시드가 없습니다.'); return 0; }
  if (dryRun) {
    log('[dry-run] 검사 통과, 기록 예정:');
    for (const t of targets) log(`  ${t.file}`);
    for (const t of updates) log(`  ${t.file} (기록된 내용 갱신)`);
    return 0;
  }
  const by = `${io.who || 'unknown'} (mark-local-seed)`;
  if (targets.length) {
    const r = await io.query(seedInsertSql(targets, by));
    if (r.code !== 0) { err(`기록 실패: ${String(r.stderr || '').trim()}`); return 1; }
    log(`실행 없이 기록했습니다: ${targets.map((t) => t.file).join(', ')}`);
  }
  for (const u of updates) {
    const r = await io.query(seedUpdateSql(u, by));
    if (r.code !== 0) { err(`기록 갱신 실패: ${String(r.stderr || '').trim()}`); return 1; }
    log(`기록을 현재 내용으로 갱신했습니다: ${u.file}`);
  }
  return 0;
}

export function parseArgs(argv) {
  const o = { host: 'localhost', port: '3306', user: 'root', db: 'ggreportdb', mysql: 'mysql',
    dir: null, status: false, dryRun: false, baseline: null, markApplied: null, checkChecksum: null, repairChecksum: null, help: false,
    noLocalSeed: false, localSeed: null, markLocalSeed: null, seedDir: null };
  const val = (i, flag) => {
    if (i + 1 >= argv.length || argv[i + 1].startsWith('--')) throw new Error(`${flag} 뒤에 값이 필요합니다`);
    return argv[i + 1];
  };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    switch (a) {
      case '--help': case '-h': o.help = true; break;
      case '--status': o.status = true; break;
      case '--dry-run': o.dryRun = true; break;
      case '--host': o.host = val(i++, a); break;
      case '--port': o.port = val(i++, a); break;
      case '--user': o.user = val(i++, a); break;
      case '--db': o.db = val(i++, a); break;
      case '--mysql': o.mysql = val(i++, a); break;
      case '--dir': o.dir = val(i++, a); break;
      case '--no-local-seed': o.noLocalSeed = true; break;
      case '--seed-dir': o.seedDir = val(i++, a); break;
      case '--local-seed': o.localSeed = parseSeedIds(val(i++, a), a); break;
      case '--mark-local-seed': o.markLocalSeed = parseSeedIds(val(i++, a), a); break;
      case '--baseline': {
        const v = normalizeVersion(val(i++, a));
        if (!v) throw new Error('--baseline 값은 1~3자리 숫자여야 합니다 (예: 028)');
        o.baseline = v; break;
      }
      case '--mark-applied': {
        const vs = val(i++, a).split(',').map((x) => normalizeVersion(x.trim()));
        if (vs.some((v) => !v)) throw new Error('--mark-applied 값은 쉼표로 구분한 1~3자리 숫자여야 합니다 (예: 033,036,038)');
        o.markApplied = [...new Set(vs)].sort(); break;
      }
      case '--check-checksum': {
        const v = normalizeVersion(val(i++, a));

        if (!v) throw new Error('--check-checksum 값은 1~3자리 숫자여야 합니다.(에: 060)');

        o.checkChecksum = v;
        break;
      }
      case '--repair-checksum': {
        const v = normalizeVersion(val(i++, a));
        if (!v) throw new Error('--repair-checksum 값은 1~3자리 숫자 하나여야 합니다 (예: 018)');
        o.repairChecksum = v;
        break;
      }
      default: throw new Error(`알 수 없는 옵션: ${a}`);
    }
  }
  if (!/^[A-Za-z0-9._-]+$/.test(o.host)) throw new Error('--host 형식이 올바르지 않습니다');
  if (!/^\d{1,5}$/.test(o.port)) throw new Error('--port 는 숫자여야 합니다');
  if (!/^[A-Za-z0-9._-]+$/.test(o.user)) throw new Error('--user 형식이 올바르지 않습니다');
  if (!/^[A-Za-z0-9_]+$/.test(o.db)) throw new Error('--db 형식이 올바르지 않습니다');
  if (o.status && (o.baseline || o.dryRun || o.markApplied || o.checkChecksum || o.repairChecksum)) throw new Error('--status 는 다른 동작 옵션과 함께 쓸 수 없습니다');
  if (o.checkChecksum && (o.baseline || o.dryRun || o.markApplied || o.repairChecksum)) throw new Error('--check-checksum 은 다른 동작 옵션과 함께 쓸 수 없습니다');
  if (o.repairChecksum && (o.baseline || o.markApplied)) throw new Error('--repair-checksum 은 --baseline·--mark-applied 와 함께 쓸 수 없습니다');
  if (o.baseline && o.markApplied) throw new Error('--baseline 과 --mark-applied 는 함께 쓸 수 없습니다');
  if (o.baseline && o.dryRun) throw new Error('--baseline 과 --dry-run 은 함께 쓸 수 없습니다');
  if (o.noLocalSeed && (o.localSeed || o.markLocalSeed)) throw new Error('--no-local-seed 는 --local-seed·--mark-local-seed 와 함께 쓸 수 없습니다');
  if (o.localSeed && o.markLocalSeed) throw new Error('--local-seed 와 --mark-local-seed 는 함께 쓸 수 없습니다');
  if ((o.localSeed || o.markLocalSeed) && (o.status || o.baseline || o.markApplied || o.checkChecksum || o.repairChecksum)) {
    throw new Error('--local-seed·--mark-local-seed 는 --status·--baseline·--mark-applied·--check-checksum·--repair-checksum 과 함께 쓸 수 없습니다');
  }
  return o;
}

/** 'tab 구분 행' 출력 → Map(version -> {...}) */
export function parseAppliedRows(stdout) {
  const m = new Map();
  for (const line of stdout.split(/\r?\n/)) {
    if (!line.trim()) continue;
    const [version, file_name, sum, applied_at, applied_by] = line.split('\t');
    m.set(version, { file_name, checksum: sum, applied_at, applied_by });
  }
  return m;
}

export function insertSql(rows, by) {
  const safeBy = String(by).replace(/[^A-Za-z0-9._ ()-]/g, '_').slice(0, 80);
  const values = rows.map((r) => {
    if (!FILE_RE.test(r.name) || !/^[0-9a-f]{64}$/.test(r.sha)) throw new Error('기록할 값이 올바르지 않습니다');
    return `('${r.version}','${r.name}','${r.sha}','${safeBy}')`;
  });
  return `INSERT INTO ${TABLE} (VERSION, FILE_NAME, CHECKSUM, APPLIED_BY) VALUES ${values.join(',')};`;
}

/**
 * MySQL 옵션 파일 값 이스케이프 — 큰따옴표로 감싼 값 안에서 \ " 와 제어문자만 이스케이프한다.
 * (옵션 파일 문법: 따옴표 안에서는 # ; 공백 ' 가 그대로 문자다. 지원 이스케이프: \b \t \n \r \\ \s \")
 */
export function escapeOptionValue(value) {
  const s = String(value);
  if (s.includes('\0')) throw new Error('비밀번호에 쓸 수 없는 문자가 있습니다');
  return s.replace(/[\\"\b\t\n\r]/g, (c) => ({ '\\': '\\\\', '"': '\\"', '\b': '\\b', '\t': '\\t', '\n': '\\n', '\r': '\\r' }[c]));
}

/** 옵션 파일 내용. 비밀번호만 담는다(host/user/port 는 이미 검증된 명령행 인자로 넘김). */
export function buildOptionsFileContent(password) {
  return `[client]\npassword="${escapeOptionValue(password)}"\n`;
}

/** mysql 인자. --defaults-extra-file 은 반드시 맨 앞(MySQL 규칙: 다른 옵션보다 먼저). optionsFile 이 없으면 생략. */
export function buildMysqlArgs(cfg, extra, optionsFile) {
  const args = [];
  if (optionsFile) args.push(`--defaults-extra-file=${optionsFile}`);
  args.push('-h', cfg.host, '-P', cfg.port, '-u', cfg.user, '--default-character-set=utf8mb4', ...extra);
  return args;
}

/**
 * 비밀번호용 임시 옵션 파일을 만들어 fn(경로)을 실행하고, 성공·실패·예외 어느 경우든 finally 에서 지운다.
 * 비밀번호가 비어 있으면 파일을 만들지 않고 fn(null).
 * io 는 시험용 주입(기본: 실제 fs, OS 임시 폴더). 폴더 이름은 mkdtemp 가 무작위로 붙인다.
 * 권한: 폴더는 mkdtemp 기본(Linux/macOS 0o700), 파일 0o600(flag 'wx' = 이미 있으면 실패).
 * Windows 는 mode 가 대부분 무시되고 사용자별 %TEMP% 의 상속 ACL 에 기댄다 —
 * 그래서 수명을 최소화(호출 직후 삭제)하는 것이 주된 방어다.
 */
export async function withOptionsFile(password, fn, io = {}) {
  const { tmpdir = os.tmpdir(), mkdtemp = mkdtempSync, write = writeFileSync, rm = rmSync } = io;
  if (!password) return fn(null);
  let dir = null;
  try {
    dir = mkdtemp(path.join(tmpdir, 'apply-mysql-'));
    LIVE_DIRS.add(dir);
    hookExitCleanup();
    const file = path.join(dir, 'client.cnf');
    write(file, buildOptionsFileContent(password), { flag: 'wx', mode: 0o600 });
    return await fn(file);
  } finally {
    if (dir) {
      LIVE_DIRS.delete(dir);
      try { rm(dir, { recursive: true, force: true }); } catch { warnLeftover(dir); }
    }
  }
}

// 강제 종료(Ctrl+C·kill)로 finally 가 돌지 않아도 비밀번호 파일이 남지 않게 — 종료 직전 동기 삭제(security 11-15 중).
const LIVE_DIRS = new Set();
let exitHooked = false;
function warnLeftover(dir) {
  process.stderr.write(`경고: 비밀번호 임시 폴더를 지우지 못했습니다. 직접 지우세요: ${dir}\n`);   // 경로만, 값 없음
}
function cleanupLiveDirs() {
  for (const d of LIVE_DIRS) {
    try { rmSync(d, { recursive: true, force: true }); } catch { warnLeftover(d); }
  }
  LIVE_DIRS.clear();
}
function hookExitCleanup() {
  if (exitHooked) return;
  exitHooked = true;
  process.once('exit', cleanupLiveDirs);
}
/** CLI 로 실행될 때만 신호 처리기를 단다(시험·import 에서는 달지 않음). 신호 → exit 이벤트 → 동기 삭제. */
export function installSignalCleanup() {
  for (const sig of ['SIGINT', 'SIGTERM', 'SIGHUP', 'SIGBREAK']) {   // SIGBREAK: Windows Ctrl+Break·콘솔 닫기
    process.once(sig, () => { cleanupLiveDirs(); process.exit(130); });
  }
}

// ---------- 입출력 ----------

function askPassword(prompt) {
  return new Promise((resolve, reject) => {
    const stdin = process.stdin;
    process.stderr.write(prompt);
    stdin.setRawMode(true);
    stdin.resume();
    stdin.setEncoding('utf8');
    let buf = '';
    const finish = () => {
      stdin.removeListener('data', onData);
      stdin.setRawMode(false);
      stdin.pause();
      process.stderr.write('\n');
    };
    const onData = (chunk) => {
      for (const c of chunk) {
        if (c === '\r' || c === '\n' || c === '\u0004') { finish(); resolve(buf); return; }
        if (c === '\u0003') { finish(); reject(new Error('취소했습니다')); return; }
        if (c === '\u007f' || c === '\b') { buf = buf.slice(0, -1); continue; }
        buf += c;
      }
    };
    stdin.on('data', onData);
  });
}

function spawnMysql(cfg, extra, input, optionsFile) {
  return new Promise((resolve) => {
    const args = buildMysqlArgs(cfg, extra, optionsFile);
    // 비밀번호는 옵션 파일로만 넘긴다 — 부모 환경의 MYSQL_PWD 는 자식에게 물려주지 않는다.
    const env = { ...process.env };
    delete env.MYSQL_PWD;
    const redact = (s) => (cfg.password && cfg.password.length >= 3 ? s.split(cfg.password).join('***') : s);
    const child = spawn(cfg.mysql, args, { env, stdio: ['pipe', 'pipe', 'pipe'], windowsHide: true });
    let out = '', err = '';
    child.stdout.setEncoding('utf8'); child.stderr.setEncoding('utf8');
    child.stdout.on('data', (d) => { out += d; });
    child.stderr.on('data', (d) => { err += d; });
    child.on('error', (e) => resolve({ code: -1, stdout: '',
      stderr: e.code === 'ENOENT' ? 'mysql 실행 파일을 찾지 못했습니다. --mysql <경로> 로 지정하세요.' : `mysql 실행 실패(${e.code || '오류'})` }));
    child.on('close', (code) => resolve({ code, stdout: redact(out), stderr: redact(err) }));
    child.stdin.on('error', () => {});
    child.stdin.end(input);
  });
}

async function runMysql(cfg, extra, input) {
  try {
    return await withOptionsFile(cfg.password, (file) => spawnMysql(cfg, extra, input, file));
  } catch (e) {
    // fs 오류 메시지에는 경로만 있고 비밀번호는 없지만, 내부 정보를 줄이려고 고정 문구로 바꾼다.
    const msg = e && e.message === '비밀번호에 쓸 수 없는 문자가 있습니다' ? e.message : `비밀번호 임시 파일 처리 실패(${(e && e.code) || '오류'})`;
    return { code: -1, stdout: '', stderr: msg };
  }
}

const query = (cfg, sql) => runMysql(cfg, ['--batch', '--skip-column-names', cfg.db], sql);

async function tableExists(cfg, name) {
  const r = await query(cfg, `SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND UPPER(TABLE_NAME) = '${name}';`);
  if (r.code !== 0) throw new Error(r.stderr.trim() || 'DB 조회 실패');
  return r.stdout.trim() === '1';
}

async function loadApplied(cfg) {
  if (!(await tableExists(cfg, TABLE))) return new Map();
  const r = await query(cfg, `SELECT VERSION, FILE_NAME, CHECKSUM, DATE_FORMAT(APPLIED_AT,'%Y-%m-%d %H:%i:%s'), APPLIED_BY FROM ${TABLE} ORDER BY VERSION;`);
  if (r.code !== 0) throw new Error(r.stderr.trim() || '적용 기록 조회 실패');
  return parseAppliedRows(r.stdout);
}

async function ensureTable(cfg) {
  const r = await query(cfg, `CREATE TABLE IF NOT EXISTS ${TABLE} (
  VERSION    VARCHAR(10)  NOT NULL,
  FILE_NAME  VARCHAR(100) NOT NULL,
  CHECKSUM   CHAR(64)     NOT NULL,
  APPLIED_AT DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  APPLIED_BY VARCHAR(80)  NOT NULL,
  PRIMARY KEY (VERSION)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;`);
  if (r.code !== 0) throw new Error(r.stderr.trim() || '기록표 생성 실패');
}

function loadFiles(dir) {
  const items = sortMigrations(readdirSync(dir, { withFileTypes: true }).filter((e) => e.isFile()).map((e) => e.name));
  return items.map((it) => {
    const buf = readFileSync(path.join(dir, it.name));
    return { ...it, buf, sha: checksum(buf) };
  });
}

const who = () => { try { return os.userInfo().username; } catch { return 'unknown'; } };

const HERE = path.dirname(fileURLToPath(import.meta.url));

/** git 을 셸 없이(인자 배열) 실행. 실패·미설치는 ok:false 로 돌려준다. */
function runGit(args, cwd, asBuffer = false) {
  return new Promise((resolve) => {
    const env = { ...process.env };
    delete env.MYSQL_PWD;   // git 에는 필요 없다
    execFile('git', args, { cwd, env, windowsHide: true, maxBuffer: 64 * 1024 * 1024, encoding: asBuffer ? 'buffer' : 'utf8' },
      (err, stdout) => resolve(err ? { ok: false, code: err.code } : { ok: true, stdout }));
  });
}

/**
 * 기록 checksum 과 같은 내용의 옛 판을 git 이력에서 찾는다. 저장소 루트는 이 스크립트 위치에서 rev-parse 로 구한다.
 * → { commit, text, relPath } 또는 { error, relPath? }
 */
async function findOriginalCommit(filePath, recordedSha) {
  const top = await runGit(['rev-parse', '--show-toplevel'], HERE);
  if (!top.ok) return { error: top.code === 'ENOENT' ? 'git 을 찾지 못했습니다' : 'git 저장소를 확인하지 못했습니다' };
  const root = path.resolve(String(top.stdout).trim());
  const rel = path.relative(root, path.resolve(filePath));
  if (!rel || rel.startsWith('..') || path.isAbsolute(rel)) return { error: 'SQL 파일이 저장소 밖에 있습니다' };
  const relPath = rel.split(path.sep).join('/');
  const log = await runGit(['log', '--format=%H', '--', relPath], root);
  if (!log.ok) return { error: 'git log 실패', relPath };
  const commits = String(log.stdout).split(/\r?\n/).map((s) => s.trim()).filter((s) => /^[0-9a-f]{40,64}$/.test(s));
  for (const c of commits) {
    const show = await runGit(['show', `${c}:${relPath}`], root, true);
    if (show.ok && checksum(show.stdout) === recordedSha) return { commit: c, text: Buffer.from(show.stdout).toString('utf8'), relPath };
  }
  return { error: `git 이력(${commits.length}개 판)에서 기록과 같은 내용을 찾지 못했습니다`, relPath };
}

/** 불일치 파일 판정 → { commit|null, commentOnly, reason, relPath } */
async function analyzeMismatch(f, dir, recordedSha) {
  const o = await findOriginalCommit(path.join(dir, f.name), recordedSha);
  if (o.error) return { commit: null, commentOnly: false, reason: o.error, relPath: o.relPath || f.name };
  return { commit: o.commit, commentOnly: isCommentOnlyChange(o.text, Buffer.from(f.buf).toString('utf8')), reason: null, relPath: o.relPath };
}

function mismatchDetail(v) {
  if (!v.commit) return `원본 판을 찾지 못함 — ${v.reason}`;
  return `원본 커밋 ${v.commit} — ${v.commentOnly ? '주석·공백만 바뀜' : '실제 SQL 이 바뀜'}. 차이 보기(저장소 최상위에서): git diff ${v.commit} -- ${v.relPath}`;
}

/** 한 줄 입력(보이게). 터미널 전용 — 호출 전에 isTTY 를 확인한다. */
function askLine(prompt) {
  return new Promise((resolve) => {
    const rl = createInterface({ input: process.stdin, output: process.stderr });
    let done = false;
    const end = (a) => { if (done) return; done = true; rl.close(); resolve(a); };
    rl.on('close', () => end(''));
    rl.on('SIGINT', () => end(''));
    rl.question(prompt, (a) => end(a));
  });
}

// ---------- 실행 ----------

export async function main(argv) {
  let opt;
  try { opt = parseArgs(argv); } catch (e) { console.error(`오류: ${e.message}\n\n${USAGE}`); return 2; }
  if (opt.help) { console.log(USAGE); return 0; }
  const swept = sweepStaleTempDirs();
  if (swept.length) console.error(`알림: 이전 실행이 남긴 임시 폴더 ${swept.length}개를 지웠습니다.`);

  const here = path.dirname(fileURLToPath(import.meta.url));
  const dir = opt.dir ? path.resolve(opt.dir) : path.resolve(here, '../../src/main/resources/db/mysql');
  let files;
  try { files = loadFiles(dir); } catch (e) { console.error(`오류: SQL 폴더를 읽지 못했습니다 (${dir}): ${e.message}`); return 2; }
  if (files.length === 0) { console.error(`오류: ${dir} 에 NNN_*.sql 파일이 없습니다`); return 2; }

  let password = process.env.MYSQL_PWD || '';
  if (!password) {
    if (!process.stdin.isTTY) { console.error('오류: 비밀번호를 입력할 터미널이 없습니다. MYSQL_PWD 환경변수를 설정하거나 터미널에서 실행하세요.'); return 2; }
    try { password = await askPassword(`MySQL ${opt.user}@${opt.host} 비밀번호: `); } catch (e) { console.error(e.message); return 2; }
  }
  const cfg = { ...opt, password };

  try {
    const ping = await query(cfg, 'SELECT 1;');
    if (ping.code !== 0) { console.error(`오류: DB에 연결하지 못했습니다.\n${ping.stderr.trim()}`); return 1; }

    const { migrations: applied, seeds: seedApplied } = splitApplied(await loadApplied(cfg));
    const plan = planMigrations(files, applied);
    const seedDir = opt.seedDir ? path.resolve(opt.seedDir) : path.resolve(here, '../../src/test/resources/db-local/mysql');
    const seedIo = {
      runSql: (buf) => runMysql(cfg, [cfg.db], buf),
      query: (sql) => query(cfg, sql),
      analyze: (f, recorded) => analyzeMismatch({ name: f.file, buf: f.buf }, seedDir, recorded),
      who: who(),
    };

    if (opt.checkChecksum) {return await doCheckChecksum(files, applied, opt);}
    if (opt.repairChecksum) return await doRepairChecksum(cfg, files, applied, opt, dir);

    // 불일치 파일마다 git 원본과 비교 — 주석·공백만 바뀐 것은 막지 않는다(기록은 그대로)
    const verdicts = new Map();
    for (const f of plan.mismatched) verdicts.set(f.version, await analyzeMismatch(f, dir, f.recorded));
    const blocking = plan.mismatched.filter((f) => !verdicts.get(f.version).commentOnly);

    if (opt.status) {
      printStatus(files, applied, plan, verdicts);
      printSeedStatus(loadSeedFiles(seedDir), seedApplied);
      return blocking.length ? 2 : 0;
    }

    for (const f of plan.mismatched) {
      const v = verdicts.get(f.version);
      if (v.commentOnly) console.error(`경고: ${f.name} 은 적용 뒤 주석·공백만 바뀌었습니다(원본 ${v.commit.slice(0, 12)}…). 막지 않고 넘어갑니다 — 기록은 그대로이며, 정리하려면 --repair-checksum ${f.version}`);
    }
    if (blocking.length) {
      console.error('중단: 이미 적용 기록이 있는 파일의 내용이 바뀌었습니다. 아무것도 적용하지 않았습니다.');
      for (const f of blocking) {
        console.error(`  - ${f.name} (기록 ${f.recorded.slice(0, 12)}… / 현재 ${f.sha.slice(0, 12)}…)`);
        console.error(`      ${mismatchDetail(verdicts.get(f.version))}`);
      }
      console.error('적용한 SQL은 고치지 말고 새 번호 파일로 추가하세요. 의도한 수정이면 차이를 확인한 뒤');
      console.error('--repair-checksum <번호> 로 기록을 현재 파일에 맞출 수 있습니다(DB 에 SQL 은 실행하지 않음 — 바뀐 SQL 은 적용되지 않습니다).');
      return 2;
    }
    for (const v of plan.orphans) console.error(`경고: 기록은 있으나 파일이 없는 번호 ${v} (${applied.get(v).file_name})`);

    if (opt.baseline) return await doBaseline(cfg, files, applied, opt);
    if (opt.markApplied) return await doMarkApplied(cfg, files, applied, opt);

    let backfillSql = null;
    try { backfillSql = readFileSync(path.join(dir, 'ops', 'org_case_dept_backfill.sql'), 'utf8'); } catch { /* L02 를 돌릴 때만 필요 — 그때 알린다 */ }
    const seedCtx = (dryRun, migSet) => ({ opt, seedFiles: loadSeedFiles(seedDir), seedApplied, migApplied: migSet, dryRun, backfillSql });
    if (opt.markLocalSeed) {
      if (applied.size === 0) { console.error('중단: 번호 파일 적용 기록이 비어 있습니다. 먼저 번호 파일을 적용(또는 --baseline)하세요.'); return 2; }
      return await markLocalSeeds(seedCtx(opt.dryRun, new Set(applied.keys())), seedIo);
    }
    if (opt.localSeed && !isLocalHost(opt.host)) {   // 명시한 시드는 DB 를 건드리기 전에 거부
      return await applyLocalSeeds(seedCtx(opt.dryRun, new Set()), seedIo);
    }

    if (plan.pending.length && applied.size === 0 && (await tableExists(cfg, MARKER_TABLE))) {
      console.error(`중단: 이 DB에는 이미 표(${MARKER_TABLE})가 있는데 적용 기록이 없습니다. 손으로 적용한 DB로 보입니다.`);
      console.error('처음부터 다시 돌리면 비멱등 파일(002 등)이 터집니다. 어디까지 적용했는지 확인한 뒤 예: --baseline 028 을 먼저 실행하세요.');
      return 2;
    }
    const afterSet = new Set([...applied.keys(), ...(opt.dryRun ? plan.pending.map((f) => f.version) : [])]);
    if (plan.pending.length === 0) {
      console.log('적용할 파일이 없습니다. (이미 최신)');
      return await applyLocalSeeds(seedCtx(opt.dryRun, afterSet), seedIo);
    }

    if (opt.dryRun) {
      console.log('[dry-run] 적용 예정:'); for (const f of plan.pending) console.log(`  ${f.name}`);
      return await applyLocalSeeds(seedCtx(true, afterSet), seedIo);
    }

    await ensureTable(cfg);
    for (const f of plan.pending) {
      process.stdout.write(`적용 중 ${f.name} ... `);
      const r = await runMysql(cfg, [cfg.db], f.buf);
      if (r.code !== 0) {
        console.log('실패');
        console.error(`\n중단: ${f.name}\n${r.stderr.trim()}`);
        console.error('기록하지 않았습니다. MySQL DDL은 롤백되지 않아 이 파일이 중간까지 적용됐을 수 있습니다 — 상태를 확인하고 고친 뒤 다시 실행하세요.');
        return 1;
      }
      const rec = await query(cfg, insertSql([f], who()));
      if (rec.code !== 0) {
        console.log('적용됨, 기록 실패');
        console.error(`${f.name} 은 적용됐지만 기록표에 쓰지 못했습니다: ${rec.stderr.trim()}\n--baseline ${f.version} 으로 기록을 맞추세요(앞 번호가 모두 적용된 경우).`);
        return 1;
      }
      console.log('완료');
    }
    console.log(`끝: ${plan.pending.length}개 적용.`);
    for (const f of plan.pending) afterSet.add(f.version);
    return await applyLocalSeeds(seedCtx(false, afterSet), seedIo);
  } catch (e) {
    console.error(`오류: ${e.message}`);
    return 1;
  }
}

async function doMarkApplied(cfg, files, applied, opt) {
  if (applied.size === 0) {
    console.error('중단: 적용 기록이 비어 있습니다. 먼저 --baseline <번호> 로 앞 번호를 기록하세요(안 그러면 다음 실행이 001 부터 다시 돕니다).');
    return 2;
  }
  const { targets, skipped, errors } = planMark(opt.markApplied, files, applied);
  for (const v of skipped) console.log(`이미 기록됨: ${v}`);
  if (errors.length) {
    for (const e of errors) console.error(`중단: ${e}`);
    console.error('아무것도 기록하지 않았습니다.');
    return 2;
  }
  const missing = [];
  for (const f of targets) {
    const r = await query(cfg, SCHEMA_PROBES[f.version]);
    if (r.code !== 0) throw new Error(`${f.name} 검사 쿼리 실패: ${r.stderr.trim() || '오류'}`);
    if (r.stdout.trim() !== '1') missing.push(f.name);
  }
  if (missing.length) {
    console.error(`중단: 다음 파일은 DB 에 적용된 흔적이 없습니다 — ${missing.join(', ')}\n먼저 mysql 로 적용하거나 번호를 빼세요. 아무것도 기록하지 않았습니다.`);
    return 2;
  }
  if (targets.length === 0) { console.log('기록할 파일이 없습니다.'); return 0; }
  if (opt.dryRun) {
    console.log('[dry-run] 검사 통과, 기록 예정:');
    for (const f of targets) console.log(`  ${f.name}`);
    return 0;
  }
  const r = await query(cfg, insertSql(targets, `${who()} (mark-applied)`));   // 현재 파일의 sha256 만 기록한다
  if (r.code !== 0) { console.error(`기록 실패: ${r.stderr.trim()}`); return 1; }
  console.log(`실행 없이 기록했습니다: ${targets.map((f) => f.name).join(', ')}`);
  return 0;
}

async function doBaseline(cfg, files, applied, opt) {
  if (!(await tableExists(cfg, MARKER_TABLE))) {
    console.error(`중단: 이 DB에는 ${MARKER_TABLE} 표가 없습니다. 빈 DB에는 --baseline 이 아니라 그냥 실행하세요.`);
    return 2;
  }
  const targets = files.filter((f) => f.version <= opt.baseline && !applied.has(f.version));
  if (targets.length === 0) { console.log('기록할 파일이 없습니다.'); return 0; }
  console.log(`실행 없이 '적용됨'으로 기록: ${targets[0].name} ~ ${targets[targets.length - 1].name} (${targets.length}개)`);
  await ensureTable(cfg);
  const r = await query(cfg, insertSql(targets, `${who()} (baseline)`));
  if (r.code !== 0) { console.error(`기록 실패: ${r.stderr.trim()}`); return 1; }
  console.log('기록했습니다. 이후 새 파일만 적용됩니다.');
  return 0;
}
/**
 * (GPT_CODE)지정된 SQL 파일의 checksum을 DB 기록과 비교
 */
async function doCheckChecksum(files, applied, opt) {
  const file = files.find(
    (f) => f.version === opt.checkChecksum
  );

  if (!file) {
    console.error(
      `오류: 지정한 마이그레이션 번호의 SQL 파일을 찾을 수 없습니다: ${opt.checkChecksum}`
    );
    return 2;
  }

  const result = compareChecksum(file, applied);

  console.log('\n========== CHECKSUM 확인 ==========');
  console.log(`파일명       : ${result.file}`);
  console.log(`현재 checksum: ${result.current}`);

  if (result.status === 'NOT_APPLIED') {
    console.log('DB checksum  : 기록 없음');
    console.log('결과         : DB에 적용 기록이 없습니다.');
    return 2;
  }

  console.log(`DB checksum  : ${result.recorded}`);

  if (result.status === 'MATCH') {
    console.log('결과         : 일치 (정상)');
    return 0;
  }

  console.log('결과         : 불일치 (파일 변경됨)');

  if (result.recordedFile !== result.file) {
    console.log(`DB 파일명    : ${result.recordedFile}`);
  }

  return 2;
}

/** --repair-checksum: 기록 checksum 을 현재 파일 값으로. 보여 주고 → (TTY 에서 yes) → UPDATE 한 건. */
async function doRepairChecksum(cfg, files, applied, opt, dir) {
  const v = opt.repairChecksum;
  const file = files.find((f) => f.version === v);
  if (!file) { console.error(`오류: ${v} 번 SQL 파일이 없습니다.`); return 2; }
  const rec = applied.get(v);
  if (!rec) { console.error(`오류: ${file.name} 은 적용 기록이 없습니다 — 고칠 기록이 없습니다.`); return 2; }
  if (rec.checksum === file.sha) { console.log(`${file.name}: 기록과 현재 checksum 이 이미 같습니다. 고칠 것이 없습니다.`); return 0; }
  if (!/^[0-9a-f]{64}$/.test(String(rec.checksum))) { console.error(`중단: 기록된 checksum 형식이 이상합니다(${String(rec.checksum).slice(0, 20)}). 기록표를 사람이 확인하세요.`); return 2; }

  console.log('\n========== CHECKSUM 기록 고치기 ==========');
  console.log(`파일명       : ${file.name}`);
  if (rec.file_name !== file.name) console.log(`기록 파일명  : ${rec.file_name}`);
  console.log(`기록 checksum: ${rec.checksum}`);
  console.log(`현재 checksum: ${file.sha}`);
  const verdict = await analyzeMismatch(file, dir, rec.checksum);
  console.log(`원본 판      : ${verdict.commit || `찾지 못함 — ${verdict.reason}`}`);
  if (verdict.commit) console.log(`차이 보기    : git diff ${verdict.commit} -- ${verdict.relPath}   (저장소 최상위에서)`);
  console.log(`판정         : ${!verdict.commit ? '판정 불가(원본 없음)' : verdict.commentOnly ? '주석·공백만 바뀜' : '실제 SQL 변경'}`);
  if (!verdict.commentOnly) {
    console.error('경고: 이 변경은 DB에 적용되지 않습니다 — 기록만 현재 파일에 맞춥니다. 필요한 변경은 새 번호 파일로 추가하세요.');
  }
  if (opt.dryRun) { console.log('[dry-run] 기록을 바꾸지 않았습니다.'); return 0; }
  if (!process.stdin.isTTY) { console.error('중단: 확인 입력을 받을 터미널이 없습니다. 아무것도 바꾸지 않았습니다.'); return 2; }
  const phrase = repairConfirmPhrase(v, verdict.commentOnly);
  if (phrase !== 'yes') console.error(`확인: 바뀐 SQL 은 DB 에 실행되지 않습니다. 알고 기록만 고치려면 다음 문구를 그대로 입력하세요: ${phrase}`);
  const answer = await askLine(`${v} 번 기록을 현재 checksum 으로 바꾸려면 ${phrase} 를 입력하세요: `);
  if (answer.trim() !== phrase) { console.error(`중단: 입력이 ${phrase} 와 달라 아무것도 바꾸지 않았습니다.`); return 2; }

  const r = await query(cfg, updateChecksumSql(v, rec.checksum, file.sha));
  if (r.code !== 0) { console.error(`기록 수정 실패: ${r.stderr.trim()}`); return 1; }
  if (r.stdout.trim() !== '1') { console.error('중단: 바뀐 행이 없습니다(그새 기록이 바뀌었을 수 있음). --status 로 다시 확인하세요.'); return 1; }
  console.log(`기록을 고쳤습니다: ${file.name} ${rec.checksum.slice(0, 12)}… → ${file.sha.slice(0, 12)}… (by ${who()})`);
  return 0;
}

function printSeedStatus(seedFiles, seedApplied) {
  console.log('\n로컬 시드(가상 데이터, 로컬 전용):');
  for (const d of LOCAL_SEEDS) {
    const f = seedFiles.find((x) => x.id === d.id);
    const rec = seedApplied.get(d.id);
    const state = !f ? '파일 없음' : !d.record ? '명시 실행' : !rec ? '대기' : rec.checksum === f.sha ? '적용됨' : '변경됨!';
    console.log(`${d.id}   ${d.file.padEnd(28)} ${state.padEnd(10)} ${d.auto ? '자동' : '--local-seed ' + d.id}${rec ? '  ' + (rec.applied_at || '') : ''}`);
  }
}

function printStatus(files, applied, plan, verdicts = new Map()) {
  const bad = new Set(plan.mismatched.map((f) => f.version));
  console.log('번호  파일                                   상태      적용 시각            적용자');
  let commentOnly = 0;
  for (const f of files) {
    const rec = applied.get(f.version);
    const cOnly = bad.has(f.version) && verdicts.get(f.version)?.commentOnly;
    if (cOnly) commentOnly++;
    const state = !rec ? '대기' : !bad.has(f.version) ? '적용됨' : cOnly ? '주석만' : '변경됨!';
    console.log(`${f.version}   ${f.name.padEnd(36)} ${state.padEnd(8)} ${(rec?.applied_at || '').padEnd(19)}  ${rec?.applied_by || ''}`);
  }
  for (const v of plan.orphans) console.log(`${v}   (파일 없음) ${applied.get(v).file_name}`);
  console.log(`\n적용됨 ${plan.done.length} / 대기 ${plan.pending.length} / 변경됨 ${plan.mismatched.length - commentOnly} / 주석만 바뀜 ${commentOnly}`);
  for (const f of plan.mismatched) {
    const v = verdicts.get(f.version);
    if (v) console.log(`  ${f.version}: ${mismatchDetail(v)}`);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  installSignalCleanup();
  main(process.argv.slice(2)).then((code) => { process.exitCode = code; });
}
