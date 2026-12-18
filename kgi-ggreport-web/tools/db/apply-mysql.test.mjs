import test from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, statSync, utimesSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import {
  parseMigrationName, normalizeVersion, sortMigrations, checksum,
  planMigrations, parseArgs, parseAppliedRows, insertSql,
  escapeOptionValue, buildOptionsFileContent, buildMysqlArgs, withOptionsFile,
  planMark, SCHEMA_PROBES, sweepStaleTempDirs, sqlList,
  normalizeSql, isCommentOnlyChange, updateChecksumSql, repairConfirmPhrase,
} from './apply-mysql.mjs';

test('파일 이름 규칙', () => {
  assert.deepEqual(parseMigrationName('028_prep_rename.sql'), { version: '028', name: '028_prep_rename.sql' });
  for (const bad of ['28_x.sql', '028_x.txt', 'README.md', '028-x.sql', '028_한글.sql']) assert.equal(parseMigrationName(bad), null);
});

test('번호 정규화', () => {
  assert.equal(normalizeVersion('28'), '028');
  assert.equal(normalizeVersion('028'), '028');
  assert.equal(normalizeVersion('abc'), null);
  assert.equal(normalizeVersion('1234'), null);
});

test('번호순 정렬·무시·중복', () => {
  const r = sortMigrations(['010_b.sql', 'ops', '002_a.sql', 'notes.md', '001_c.sql']);
  assert.deepEqual(r.map((x) => x.version), ['001', '002', '010']);
  assert.throws(() => sortMigrations(['001_a.sql', '001_b.sql']), /번호가 같은/);
});

test('실제 db/mysql 폴더: 중복 없이 오름차순', () => {
  const dir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../src/main/resources/db/mysql');
  const items = sortMigrations(readdirSync(dir));
  assert.ok(items.length >= 24);
  assert.equal(items[0].version, '001');
});

test('해시는 CRLF/LF 차이를 무시하고 내용 변경은 감지', () => {
  assert.equal(checksum(Buffer.from('a\r\nb\r\n')), checksum(Buffer.from('a\nb\n')));
  assert.notEqual(checksum(Buffer.from('a\nb\n')), checksum(Buffer.from('a\nc\n')));
  assert.match(checksum(Buffer.from('x')), /^[0-9a-f]{64}$/);
});

test('계획: 대기·적용됨·변경됨·고아', () => {
  const files = [{ version: '001', name: '001_a.sql', sha: 'h1' }, { version: '002', name: '002_b.sql', sha: 'h2' }, { version: '003', name: '003_c.sql', sha: 'h3' }];
  const applied = new Map([['001', { checksum: 'h1' }], ['002', { checksum: 'OLD' }], ['009', { checksum: 'z' }]]);
  const p = planMigrations(files, applied);
  assert.deepEqual(p.done.map((f) => f.version), ['001']);
  assert.deepEqual(p.mismatched.map((f) => f.version), ['002']);
  assert.deepEqual(p.pending.map((f) => f.version), ['003']);
  assert.deepEqual(p.orphans, ['009']);
});

test('옵션 파싱 기본값·검증', () => {
  const d = parseArgs([]);
  assert.equal(d.user, 'root'); assert.equal(d.db, 'ggreportdb'); assert.equal(d.host, 'localhost'); assert.equal(d.port, '3306');
  assert.equal(parseArgs(['--baseline', '28']).baseline, '028');
  assert.throws(() => parseArgs(['--baseline']), /값이 필요/);
  assert.throws(() => parseArgs(['--db', 'a;drop']), /--db/);
  assert.throws(() => parseArgs(['--nope']), /알 수 없는/);
  assert.throws(() => parseArgs(['--status', '--dry-run']), /함께/);
});

test('기록 행 파싱·INSERT 문 (값 검증, 비밀번호 무관)', () => {
  const m = parseAppliedRows('001\t001_a.sql\tabc\t2026-11-13 10:00:00\tme\n');
  assert.equal(m.get('001').checksum, 'abc');
  const sha = 'a'.repeat(64);
  const sql = insertSql([{ version: '001', name: '001_a.sql', sha }], "o'brien");
  assert.ok(sql.includes("'o_brien'"));
  assert.throws(() => insertSql([{ version: '001', name: "x'; DROP.sql", sha }], 'me'), /올바르지/);
  assert.throws(() => insertSql([{ version: '001', name: '001_a.sql', sha: 'zz' }], 'me'), /올바르지/);
});

test('옵션 파일 값 이스케이프: 백슬래시·따옴표·제어문자만, # ; 공백 작은따옴표는 그대로', () => {
  assert.equal(escapeOptionValue("a b#c;d'e"), "a b#c;d'e");
  assert.equal(escapeOptionValue('a\\b'), 'a\\\\b');
  assert.equal(escapeOptionValue('a"b'), 'a\\"b');
  assert.equal(escapeOptionValue('a\nb\rc\td'), 'a\\nb\\rc\\td');
  assert.equal(escapeOptionValue('\\"'), '\\\\\\"');
  assert.throws(() => escapeOptionValue('a\0b'), /쓸 수 없는/);
});

test('옵션 파일 내용: [client] 와 password 한 줄뿐', () => {
  const c = buildOptionsFileContent('p#s;w "d"\\');
  assert.equal(c, '[client]\npassword="p#s;w \\"d\\"\\\\"\n');
  assert.equal(c.split('\n').filter(Boolean).length, 2);
});

test('mysql 인자: --defaults-extra-file 이 맨 앞, 없으면 생략', () => {
  const cfg = { host: 'h', port: '3306', user: 'u' };
  const a = buildMysqlArgs(cfg, ['--batch', 'db'], '/tmp/x/client.cnf');
  assert.equal(a[0], '--defaults-extra-file=/tmp/x/client.cnf');
  assert.deepEqual(a.slice(1, 7), ['-h', 'h', '-P', '3306', '-u', 'u']);
  assert.equal(a[a.length - 1], 'db');
  assert.ok(!buildMysqlArgs(cfg, [], null).some((x) => x.startsWith('--defaults-extra-file')));
  assert.ok(!a.some((x) => x.includes('password')));
});

test('withOptionsFile: 내용 기록·권한, 정상 종료 뒤 삭제', async () => {
  let seen;
  await withOptionsFile('pw"1', (f) => {
    seen = f;
    assert.equal(readFileSync(f, 'utf8'), '[client]\npassword="pw\\"1"\n');
    if (process.platform !== 'win32') assert.equal(statSync(f).mode & 0o777, 0o600);
    assert.ok(path.basename(path.dirname(f)).startsWith('apply-mysql-'));
    return 0;
  });
  assert.ok(!existsSync(seen));
  assert.ok(!existsSync(path.dirname(seen)));
});

test('withOptionsFile: fn 이 예외를 던져도 삭제하고 예외는 그대로 전달', async () => {
  let seen;
  await assert.rejects(() => withOptionsFile('secret', (f) => { seen = f; throw new Error('boom'); }), /boom/);
  assert.ok(!existsSync(seen));
  assert.ok(!existsSync(path.dirname(seen)));
});

test('withOptionsFile: 실행 도중 프로세스가 끝나도(exit) 임시 폴더를 지운다', async () => {
  const { spawnSync } = await import('node:child_process');
  const mod = pathToFileURL(path.join(path.dirname(fileURLToPath(import.meta.url)), 'apply-mysql.mjs')).href;
  const script = `import { withOptionsFile } from ${JSON.stringify(mod)};
    await withOptionsFile('pw', (f) => { process.stdout.write(f); process.exit(0); });`;
  const r = spawnSync(process.execPath, ['--input-type=module', '-e', script], { encoding: 'utf8' });
  assert.equal(r.status, 0, r.stderr);
  assert.ok(r.stdout.endsWith('client.cnf'), r.stdout);
  assert.ok(!existsSync(r.stdout));
  assert.ok(!existsSync(path.dirname(r.stdout)));
});

test('withOptionsFile: 비밀번호 없으면 파일을 만들지 않음, 쓰기 실패해도 폴더 정리', async () => {
  assert.equal(await withOptionsFile('', (f) => f), null);
  const base = mkdtempSync(path.join(os.tmpdir(), 'apply-mysql-test-'));
  try {
    let created;
    await assert.rejects(() => withOptionsFile('x', () => 1, {
      tmpdir: base,
      mkdtemp: (p) => { created = mkdtempSync(p); return created; },
      write: () => { throw new Error('disk'); },
    }), /disk/);
    assert.ok(!existsSync(created));
  } finally { rmSync(base, { recursive: true, force: true }); }
});

test('--mark-applied 옵션 파싱', () => {
  assert.deepEqual(parseArgs(['--mark-applied', '38,033,36,38']).markApplied, ['033', '036', '038']);
  assert.throws(() => parseArgs(['--mark-applied']));
  assert.throws(() => parseArgs(['--mark-applied', '033,x']), /쉼표/);
  assert.throws(() => parseArgs(['--mark-applied', '033', '--baseline', '30']), /함께/);
  assert.throws(() => parseArgs(['--mark-applied', '033', '--status']), /함께/);
  assert.equal(parseArgs(['--mark-applied', '033', '--dry-run']).dryRun, true);
});

test('planMark: 대상·이미 기록·파일 없음·검사 없음', () => {
  const files = ['033', '036', '034'].map((v) => ({ version: v, name: `${v}_x.sql`, sha: 'a'.repeat(64) }));
  const applied = new Map([['036', { file_name: '036_x.sql', checksum: 'a'.repeat(64) }]]);
  const p = planMark(['033', '036', '034', '098'], files, applied);
  assert.deepEqual(p.targets.map((f) => f.version), ['033']);
  assert.deepEqual(p.skipped, ['036']);
  assert.equal(p.errors.length, 2);   // 034 검사 없음, 098 파일 없음
});

test('SCHEMA_PROBES: 실제 db/mysql 에 있는 번호만, 쿼리는 SELECT 한 문장', () => {
  const dir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../src/main/resources/db/mysql');
  const have = new Set(readdirSync(dir).map((n) => n.slice(0, 3)));
  for (const [v, sql] of Object.entries(SCHEMA_PROBES)) {
    assert.ok(have.has(v), v);
    assert.match(sql, /^SELECT IF\(.*;$/);
    assert.equal(sql.split(';').length, 2);
  }
});

test('SCHEMA_PROBES: 047 이후 파일은 모두 검사가 있고, 파일의 CREATE TABLE 표를 전부 포함한다', () => {
  const dir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../src/main/resources/db/mysql');
  const files = readdirSync(dir).filter((n) => /^\d{3}_.*\.sql$/.test(n));
  for (const f of files) {
    const v = f.slice(0, 3);
    if (v < '047') continue;
    assert.ok(SCHEMA_PROBES[v], `${f}: 검사 없음 — SCHEMA_PROBES 에 추가`);
    const sql = readFileSync(path.join(dir, f), 'utf8');
    for (const m of sql.matchAll(/^\s*CREATE TABLE\s+([A-Z0-9_]+)/gim)) {
      assert.ok(SCHEMA_PROBES[v].includes(`'${m[1].toUpperCase()}'`), `${f}: 표 ${m[1]} 가 검사에 없음`);
    }
  }
});

test('SCHEMA_PROBES: 107은 두 칸과 두 CHECK를 모두 확인한다', () => {
  const sql = SCHEMA_PROBES['107'];
  for (const name of ['STOP_KIND_CD', 'END_REASON_CD', 'CK_BPL_STOP_KIND', 'CK_BPL_END_REASON']) {
    assert.ok(sql.includes(`'${name}'`), name);
  }
  assert.ok(sql.includes("CONSTRAINT_TYPE='CHECK'"));
});

test('SCHEMA_PROBES: 이름 변경은 110·113의 모든 복사 칸을 검사한다', () => {
  const dir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../src/main/resources/db/mysql');
  for (const file of ['110_acct_names_alpha_refs.sql', '113_acct_names_lead.sql']) {
    const sql = SCHEMA_PROBES[file.slice(0, 3)];
    const ddl = readFileSync(path.join(dir, file), 'utf8');
    for (const m of ddl.matchAll(/^UPDATE (\w+) X JOIN T\d+_MAP M ON X\.(\w+) = M\.OLD_NAME/gm)) {
      assert.ok(sql.includes(`FROM ${m[1]} WHERE ${m[2]} COLLATE utf8mb4_bin`), `${file}: ${m[1]}.${m[2]}`);
    }
    for (const m of ddl.matchAll(/\('([^']+)', '[^']+'\)/g)) {
      assert.ok(sql.includes(`'${m[1]}'`), `${file}: ${m[1]}`);
    }
  }
  assert.ok(SCHEMA_PROBES['109'].includes("'부부장 A','팀장 C'"));
  assert.ok(SCHEMA_PROBES['109'].includes("'부부장 B','팀장 D'"));
});

test('sqlList: 작은따옴표와 역슬래시가 있는 값도 문자열 리터럴 안에 둔다', () => {
  assert.equal(sqlList(["O'Neil", 'plain']), "'O''Neil','plain'");
  assert.equal(sqlList(['a\\b']), "'a\\\\b'");
  assert.equal(sqlList([]), '');
});

test('planMark: 047 이후 번호도 검사가 있어 targets 로 잡힌다(052 포함)', () => {
  const files = ['047', '052', '060'].map((v) => ({ version: v, name: `${v}_x.sql`, sha: 'a'.repeat(64) }));
  const p = planMark(['047', '052', '060'], files, new Map([['045', {}]]));
  assert.deepEqual(p.targets.map((f) => f.version), ['047', '052', '060']);
  assert.deepEqual(p.errors, []);
});

test('normalizeSql: -- 줄 주석 제거, 문자열 안의 -- 는 보존', () => {
  assert.equal(normalizeSql("SELECT 1; -- 설명\nSELECT 2;"), 'SELECT 1;\nSELECT 2;');
  assert.equal(normalizeSql("-- 머리 주석\n-- 둘째 줄\nCREATE TABLE T (A INT);"), 'CREATE TABLE T (A INT);');
  assert.equal(normalizeSql("INSERT INTO T VALUES ('a -- b'); -- 끝"), "INSERT INTO T VALUES ('a -- b');");
  assert.equal(normalizeSql('SELECT "x -- y", `c--d`;'), 'SELECT "x -- y", `c--d`;');
  assert.equal(normalizeSql("SELECT 'it''s -- x' -- c"), "SELECT 'it''s -- x'");
  assert.equal(normalizeSql("SELECT 'it\\'s -- x' -- c"), "SELECT 'it\\'s -- x'");
  assert.equal(normalizeSql("-- don't\nSELECT 1;"), 'SELECT 1;');   // 주석 안 작은따옴표가 문자열을 열지 않는다
  assert.equal(normalizeSql('SELECT 5--1;'), 'SELECT 5--1;');        // -- 뒤에 공백이 없으면 주석이 아니다(MySQL 규칙)
  assert.equal(normalizeSql('SELECT 1; --'), 'SELECT 1;');
});

test('normalizeSql: 블록 주석 제거, /*! */·/*+ */ 는 보존', () => {
  assert.equal(normalizeSql('/* 머리\n 여러 줄 */\nSELECT /* 중간 */ 1;'), 'SELECT 1;');
  assert.equal(normalizeSql("SELECT '/* 문자열 */';"), "SELECT '/* 문자열 */';");
  assert.equal(normalizeSql('/*!40101 SET NAMES utf8 */;'), '/*!40101 SET NAMES utf8 */;');
  assert.equal(normalizeSql('SELECT /*+ NO_INDEX(t) */ 1;'), 'SELECT /*+ NO_INDEX(t) */ 1;');
});

test('normalizeSql: 공백 연속·줄 끝 공백·빈 줄·들여쓰기·CRLF', () => {
  assert.equal(normalizeSql('SELECT   a,\t b  \r\n\r\n\n   FROM  T ;  \n'), 'SELECT a, b\nFROM T ;');
  assert.equal(normalizeSql("SELECT 'a   b';"), "SELECT 'a   b';");   // 문자열 안 공백은 그대로
  assert.equal(normalizeSql(Buffer.from('A  B')), 'A B');
});

test('isCommentOnlyChange: 주석·공백만 다르면 true, SQL·문자열 값이 다르면 false', () => {
  const a = "-- 018 원본\nINSERT INTO T VALUES ('x');\n";
  assert.equal(isCommentOnlyChange(a, "-- 018 주석 고침(설명 추가)\n\nINSERT INTO T   VALUES ('x');  /* 메모 */\n"), true);
  assert.equal(isCommentOnlyChange(a, "-- 018 원본\nINSERT INTO T VALUES ('y');\n"), false);
  assert.equal(isCommentOnlyChange(a, "-- 018 원본\nINSERT INTO T VALUES ('x ');\n"), false);
  assert.equal(isCommentOnlyChange(a, "-- 018 원본\nINSERT INTO T VALUES ('x');\nDELETE FROM T;\n"), false);
  assert.equal(isCommentOnlyChange('/*!40101 SET A=1 */;', '/*!40101 SET A=2 */;'), false);
});

test('normalizeSql: 문자열 밖 # 는 줄 끝까지 코드로 보존, 안의 따옴표가 문자열을 열지 않는다', () => {
  assert.equal(normalizeSql("# don't\nSELECT 1;"), "# don't\nSELECT 1;");
  assert.equal(normalizeSql("SELECT 1; # 끝 -- x /* y   \nSELECT 2;"), 'SELECT 1; # 끝 -- x /* y\nSELECT 2;');
  assert.equal(normalizeSql("SELECT '#x' -- c"), "SELECT '#x'");   // 문자열 안 # 는 그대로
  // qa P2-1: # 줄의 ' 가 문자열을 열어 뒤 문자열 안의 -- 를 주석으로 잘못 지우던 것
  assert.equal(isCommentOnlyChange("# don't\nINSERT INTO T VALUES ('a -- b');", "# don't\nINSERT INTO T VALUES ('a -- c');"), false);
  assert.equal(isCommentOnlyChange('# 메모 a\nSELECT 1;', '# 메모 b\nSELECT 1;'), false);   // # 주석 변경은 '다름'(멈춤 쪽)
});

test('normalizeSql: -- ·블록 주석 안의 따옴표도 문자열 상태를 바꾸지 않는다', () => {
  assert.equal(isCommentOnlyChange("-- it's\nINSERT INTO T VALUES ('a -- b');", "-- it's\nINSERT INTO T VALUES ('a -- c');"), false);
  assert.equal(isCommentOnlyChange("/* it's */\nINSERT INTO T VALUES ('a -- b');", "/* it's */\nINSERT INTO T VALUES ('a -- c');"), false);
  assert.equal(isCommentOnlyChange("# x\n/* it's */ INSERT INTO T VALUES ('a -- b');", "# x\n/* it's */ INSERT INTO T VALUES ('a -- c');"), false);
  assert.equal(isCommentOnlyChange("# x\n/* it's */ INSERT INTO T VALUES ('a -- b');", "# x\n/* that's */ INSERT INTO T VALUES ('a -- b');"), true);
});

test("isCommentOnlyChange: 'a''b' 와 'a' 'b' 는 다르다", () => {
  assert.equal(isCommentOnlyChange("SELECT 'a''b';", "SELECT 'a' 'b';"), false);
});

test('normalizeSql: -- 뒤가 ASCII 공백·탭·줄끝이 아니면(전각 공백 등) 주석이 아니다', () => {
  const IDEO = String.fromCharCode(0x3000);   // 전각 공백(U+3000)
  assert.equal(normalizeSql(`SELECT 1 --${IDEO}x`), `SELECT 1 --${IDEO}x`);
  assert.equal(isCommentOnlyChange(`SELECT 1 --${IDEO}x`, `SELECT 1 --${IDEO}y`), false);
  assert.equal(normalizeSql('SELECT 1 --\tx'), 'SELECT 1');
});

test('repairConfirmPhrase: 주석만이면 yes, 그 밖은 번호가 든 문구', () => {
  assert.equal(repairConfirmPhrase('018', true), 'yes');
  assert.equal(repairConfirmPhrase('013', false), 'apply-sql-013-not-in-db');
  assert.equal(repairConfirmPhrase('013', undefined), 'apply-sql-013-not-in-db');   // 판정 불가
  assert.throws(() => repairConfirmPhrase('13', false), /올바르지/);
});

test('--repair-checksum 옵션 파싱: 1~3자리 번호 하나(세 자리로 맞춤), 다른 동작과 함께 못 씀', () => {
  assert.equal(parseArgs(['--repair-checksum', '018']).repairChecksum, '018');
  assert.equal(parseArgs(['--repair-checksum', '18']).repairChecksum, '018');
  assert.equal(parseArgs([]).repairChecksum, null);
  const d = parseArgs(['--repair-checksum', '045', '--dry-run']);
  assert.equal(d.repairChecksum, '045'); assert.equal(d.dryRun, true);
  for (const bad of ['0180', 'abc', '018,026', ' 018']) assert.throws(() => parseArgs(['--repair-checksum', bad]), /1~3자리/);
  assert.throws(() => parseArgs(['--repair-checksum']), /값이 필요/);
  assert.throws(() => parseArgs(['--repair-checksum', '018', '--status']), /함께/);
  assert.throws(() => parseArgs(['--repair-checksum', '018', '--baseline', '20']), /함께/);
  assert.throws(() => parseArgs(['--repair-checksum', '018', '--mark-applied', '033']), /함께/);
  assert.throws(() => parseArgs(['--repair-checksum', '018', '--check-checksum', '018']), /함께/);
});

test('--check-checksum·--status 는 다른 동작과 함께 못 씀', () => {
  assert.equal(parseArgs(['--check-checksum', '60']).checkChecksum, '060');
  assert.throws(() => parseArgs(['--check-checksum', '060', '--status']), /함께/);
  assert.throws(() => parseArgs(['--check-checksum', '060', '--dry-run']), /함께/);
});

test('updateChecksumSql: 값 검증 뒤 UPDATE 한 행 + ROW_COUNT', () => {
  const o = 'a'.repeat(64), n = 'b'.repeat(64);
  assert.equal(updateChecksumSql('018', o, n),
    `UPDATE SCHEMA_MIGRATION SET CHECKSUM='${n}' WHERE VERSION='018' AND CHECKSUM='${o}'; SELECT ROW_COUNT();`);
  assert.throws(() => updateChecksumSql("018'", o, n), /올바르지/);
  assert.throws(() => updateChecksumSql('18', o, n), /올바르지/);
  assert.throws(() => updateChecksumSql('018', 'A'.repeat(64), n), /올바르지/);
  assert.throws(() => updateChecksumSql('018', o, `${'b'.repeat(63)}'`), /올바르지/);
});

test('sweepStaleTempDirs: 오래된 apply-mysql-XXXXXX 만 지우고 새것·다른 이름은 둔다', () => {
  const root = mkdtempSync(path.join(os.tmpdir(), 'sweep-test-'));
  try {
    const mk = (n, ageMs) => {
      const p = path.join(root, n); mkdirSync(p); writeFileSync(path.join(p, 'client.cnf'), 'x');
      const t = new Date(Date.now() - ageMs); utimesSync(p, t, t); return p;
    };
    const old = mk('apply-mysql-abc123', 2 * 3600000), fresh = mk('apply-mysql-def456', 1000), other = mk('keep-me', 2 * 3600000);
    assert.deepEqual(sweepStaleTempDirs({ tmpdir: root }), ['apply-mysql-abc123']);
    assert.equal(existsSync(old), false); assert.equal(existsSync(fresh), true); assert.equal(existsSync(other), true);
  } finally { rmSync(root, { recursive: true, force: true }); }
});

// ---------- 로컬 전용 시드 (db-local/mysql) ----------
import {
  LOCAL_SEEDS, isLocalHost, parseSeedIds, seedInsertSql, seedUpdateSql, splitApplied, planLocalSeeds,
  applyLocalSeeds, markLocalSeeds, isoNow, fillBackfillSql, L02_GUARD_CHECKS, guardCheckSql,
} from './apply-mysql.mjs';

const SHA = 'a'.repeat(64);
const seedFiles = LOCAL_SEEDS.map((d) => ({ id: d.id, file: d.file, buf: Buffer.from('x'), sha: SHA }));
const ALL_MIG = new Set(['080', '081', '082']);
const silent = () => {};
/** 가짜 mysql: 실행한 SQL·기록 INSERT 를 모은다. fail 이면 runSql 이 실패. */
function fakeIo({ fail = false, probe = '1' } = {}) {
  const io = { ran: [], queries: [], who: 'tester',
    runSql: async (buf) => { io.ran.push(String(buf)); return fail ? { code: 1, stderr: 'Duplicate entry' } : { code: 0, stderr: '' }; },
    query: async (sql) => { io.queries.push(sql); return { code: 0, stdout: probe, stderr: '' }; } };
  return io;
}
const ctx = (over = {}) => ({
  opt: { host: 'localhost', noLocalSeed: false, localSeed: null, markLocalSeed: null, ...(over.opt || {}) },
  seedFiles, seedApplied: over.seedApplied || new Map(), migApplied: over.migApplied || ALL_MIG, dryRun: !!over.dryRun,
  backfillSql: "INSERT INTO BID_CASE_DEPT VALUES ('<실행시각>');", now: '2026-12-08T10:00:00+09:00',
});
const DONE = new Map([['L01', { checksum: SHA }], ['L03', { checksum: SHA }], ['L05', { checksum: SHA }]]);   // ALL_MIG 에는 115 가 없어 L04 는 건너뛴다

test('시드 옵션 파싱·검증', () => {
  assert.equal(parseArgs([]).noLocalSeed, false);
  assert.equal(parseArgs(['--no-local-seed']).noLocalSeed, true);
  assert.deepEqual(parseArgs(['--local-seed', 'l02,L09']).localSeed, ['L02', 'L09']);
  assert.deepEqual(parseArgs(['--mark-local-seed', 'L01']).markLocalSeed, ['L01']);
  assert.throws(() => parseArgs(['--local-seed', 'L77']), /올바르지/);
  assert.throws(() => parseSeedIds('', '--x'), /올바르지/);
  assert.throws(() => parseArgs(['--no-local-seed', '--local-seed', 'L02']), /함께/);
  assert.throws(() => parseArgs(['--mark-local-seed', 'L01', '--local-seed', 'L02']), /함께/);
  assert.throws(() => parseArgs(['--status', '--local-seed', 'L02']), /함께/);
});

test('isLocalHost·seedInsertSql·splitApplied', () => {
  assert.ok(isLocalHost('localhost') && isLocalHost('127.0.0.1') && isLocalHost('::1'));
  assert.ok(!isLocalHost('10.0.0.5') && !isLocalHost('db.example.com'));
  assert.match(seedInsertSql([{ id: 'L01', file: 'L01_org_users.sql', sha: SHA }], 'me'), /VALUES \('L01','L01_org_users\.sql','a{64}','me'\);$/);
  assert.throws(() => seedInsertSql([{ id: "L01'", file: 'L01_org_users.sql', sha: SHA }], 'me'), /올바르지/);
  const { migrations, seeds } = splitApplied(new Map([['001', {}], ['L01', {}]]));
  assert.deepEqual([...migrations.keys()], ['001']); assert.deepEqual([...seeds.keys()], ['L01']);
});

test('기본 실행: L01·L03·L05 만 한 번 적용·기록하고(115 없어 L04 건너뜀) L02·L09 는 자동으로 돌리지 않는다', async () => {
  const io = fakeIo();
  const c = ctx();
  assert.equal(await applyLocalSeeds(c, io, silent, silent), 0);
  assert.equal(io.ran.length, 3);
  assert.equal(io.queries.length, 3);
  assert.match(io.queries[0], /INSERT INTO SCHEMA_MIGRATION .*'L01','L01_org_users\.sql'/);
  assert.match(io.queries[1], /INSERT INTO SCHEMA_MIGRATION .*'L03','L03_org_exec_name\.sql'/);
  assert.match(io.queries[2], /INSERT INTO SCHEMA_MIGRATION .*'L05','L05_org_public_staff\.sql'/);
  // 기록이 생긴 뒤 다시 돌리면 아무것도 실행하지 않는다
  const io2 = fakeIo();
  assert.equal(await applyLocalSeeds(ctx({ seedApplied: DONE }), io2, silent, silent), 0);
  assert.equal(io2.ran.length, 0); assert.equal(io2.queries.length, 0);
});

test('--local-seed L02: 명시하면 실행하되 기록은 없고, 매번 실행된다', async () => {
  const io = fakeIo();
  const c = ctx({ opt: { localSeed: ['L02'] }, seedApplied: DONE });
  assert.equal(await applyLocalSeeds(c, io, silent, silent), 0);
  assert.equal(io.ran.length, 2);   // 백필 + L02
  assert.ok(!io.queries.some((q) => /INSERT INTO SCHEMA_MIGRATION/.test(q)));
  const plan = planLocalSeeds(seedFiles, new Map(), ALL_MIG, { localSeed: ['L02'] });
  assert.deepEqual(plan.run.map((r) => r.def.id), ['L02']);   // 명시한 시드만 실행
  assert.ok(!plan.run.some((r) => r.def.id === 'L09'));
});

test('--no-local-seed: 아무것도 하지 않는다', async () => {
  const io = fakeIo();
  assert.equal(await applyLocalSeeds(ctx({ opt: { noLocalSeed: true } }), io, silent, silent), 0);
  assert.equal(io.ran.length, 0); assert.equal(io.queries.length, 0);
});

test('localhost 가 아니면: 명시한 시드는 거부(2), 자동 대상은 건너뜀(0) — 어느 쪽도 실행 없음', async () => {
  const io = fakeIo();
  const errs = [];
  assert.equal(await applyLocalSeeds(ctx({ opt: { host: '10.1.2.3', localSeed: ['L02'] } }), io, silent, (m) => errs.push(m)), 2);
  assert.match(errs[0], /localhost/);
  assert.equal(await applyLocalSeeds(ctx({ opt: { host: '10.1.2.3' } }), io, silent, silent), 0);
  assert.equal(await markLocalSeeds(ctx({ opt: { host: '10.1.2.3', markLocalSeed: ['L01'] } }), io, silent, silent), 2);
  assert.equal(io.ran.length, 0); assert.equal(io.queries.length, 0);
});

test('--mark-local-seed L01: 검사 통과하면 실행 없이 기록, 흔적이 없으면 기록 안 함, 스위치는 거부', async () => {
  const io = fakeIo({ probe: '1' });
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L01'] } }), io, silent, silent), 0);
  assert.equal(io.ran.length, 0);
  assert.equal(io.queries.length, 2);   // 검사 + INSERT
  assert.match(io.queries[1], /INSERT INTO SCHEMA_MIGRATION .*'L01'.*\(mark-local-seed\)/);
  const none = fakeIo({ probe: '0' });
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L01'] } }), none, silent, silent), 2);
  assert.equal(none.queries.length, 1);   // INSERT 없음
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L02'] } }), fakeIo(), silent, silent), 2);
  const dry = fakeIo();
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L01'] }, dryRun: true }), dry, silent, silent), 0);
  assert.equal(dry.queries.length, 1);   // 검사만
});

test('L01·L03 probe: 특정 새 이름이 아니라 8사번 존재 + 옛 이름 부재로 본다(109 등이 이름을 다시 바꿔도 통과)', () => {
  const l01 = LOCAL_SEEDS.find((d) => d.id === 'L01').probe;
  for (const n of ['1290574', '3806152', '6731049', '4159283', '5823617', '9164830', '2537194', '6942815']) assert.ok(l01.includes(`'${n}'`), n);
  for (const nm of ['김대표', '정사업', '남전산', '강법원', '유병원', '하법원', '구병원', '탁병원']) assert.ok(l01.includes(`'${nm}'`), nm);
  assert.match(l01, /=8 AND .*NAME IN \(.*\)\)=0,1,0\);$/);
  for (const nm of ['9대표', '대표 A']) assert.ok(!l01.includes(nm), nm);   // 특정 새 이름에 기대지 않는다
  const l03 = LOCAL_SEEDS.find((d) => d.id === 'L03').probe;
  assert.match(l03, /EMP_NO='1473958' AND NAME NOT IN \('백수아','조본부장'\)\)=1,1,0\);$/);
  assert.ok(!l03.includes('10본부장') && !l03.includes('본부장 A'));
});

test('--mark-local-seed: 기록 sha 가 다르고 probe 통과 → UPDATE 로 갱신, probe 실패 → 갱신 안 함(2), sha 같음 → 이미 기록됨', async () => {
  const OLD = 'b'.repeat(64);
  const rec = new Map([['L01', { checksum: OLD }], ['L03', { checksum: SHA }]]);
  // 다름 + 통과
  const io = fakeIo({ probe: '1' });
  const logs = [];
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L01'] }, seedApplied: rec }), io, (m) => logs.push(m), silent), 0);
  assert.equal(io.queries.length, 2);   // 검사 + UPDATE
  assert.match(io.queries[1], /^UPDATE SCHEMA_MIGRATION SET .*CHECKSUM='a{64}'.*\(mark-local-seed\).*WHERE VERSION='L01';$/);
  assert.ok(!io.queries.some((q) => /INSERT/.test(q)));
  assert.match(logs.join('\n'), /갱신/);
  // 다름 + probe 실패
  const none = fakeIo({ probe: '0' });
  const errs = [];
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L01'] }, seedApplied: rec }), none, silent, (m) => errs.push(m)), 2);
  assert.equal(none.queries.length, 1);   // 검사만, UPDATE 없음
  assert.match(errs.join('\n'), /기록을 바꾸지 않았습니다/);
  // 같음
  const same = fakeIo();
  const l2 = [];
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L03'] }, seedApplied: rec }), same, (m) => l2.push(m), silent), 0);
  assert.equal(same.queries.length, 0);
  assert.match(l2.join('\n'), /이미 기록됨/);
  assert.throws(() => seedUpdateSql({ id: 'L01', file: 'L01_org_users.sql', sha: 'zz' }, 'me'), /올바르지/);
});

test('자동 적용 중 기록과 내용이 다르면 오류에 --mark-local-seed 조치를 안내', async () => {
  const rec = new Map([['L01', { checksum: 'b'.repeat(64) }], ['L03', { checksum: SHA }], ['L05', { checksum: SHA }]]);
  const errs = [];
  assert.equal(await applyLocalSeeds(ctx({ seedApplied: rec }), fakeIo(), silent, (m) => errs.push(m)), 2);
  assert.match(errs.join('\n'), /--mark-local-seed L01 로 기록만/);
});

test('080~082 가 없으면 L01 은 건너뛴다(실행·기록 없음)', async () => {
  const io = fakeIo();
  const logs = [];
  assert.equal(await applyLocalSeeds(ctx({ migApplied: new Set(['080', '081']) }), io, (m) => logs.push(m), silent), 0);
  assert.equal(io.ran.length, 0); assert.equal(io.queries.length, 0);
  assert.match(logs.join('\n'), /082/);
});

test('시드가 가드로 실패하면 기록하지 않고 --mark-local-seed 를 안내(1)', async () => {
  const io = fakeIo({ fail: true });
  const errs = [];
  assert.equal(await applyLocalSeeds(ctx(), io, silent, (m) => errs.push(m)), 1);
  assert.equal(io.queries.length, 0);
  assert.match(errs.join('\n'), /--mark-local-seed L01/);
});

test('기록과 파일 내용이 다르면 멈추고(주석만이면 통과)', async () => {
  const rec = new Map([['L01', { checksum: 'b'.repeat(64) }], ['L03', { checksum: SHA }], ['L05', { checksum: SHA }]]);
  const io = fakeIo();
  assert.equal(await applyLocalSeeds(ctx({ seedApplied: rec }), io, silent, silent), 2);
  const ioc = { ...fakeIo(), analyze: async () => ({ commentOnly: true }) };
  assert.equal(await applyLocalSeeds(ctx({ seedApplied: rec }), ioc, silent, silent), 0);
  assert.equal(ioc.ran.length, 0);
});

test('실제 db-local/mysql 폴더: 시드 파일 4개가 정의와 같은 이름으로 있다', () => {
  const dir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../src/test/resources/db-local/mysql');
  const names = readdirSync(dir);
  for (const d of LOCAL_SEEDS) assert.ok(names.includes(d.file), d.file);
});

// ---------- L02 백필·가드 진단 ----------
const RES = (p) => path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../src', p);

test('isoNow·fillBackfillSql: 실제 백필 파일의 자리를 모두 바꾼다', () => {
  assert.match(isoNow(new Date()), /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}[+-]\d{2}:\d{2}$/);
  const src = readFileSync(RES('main/resources/db/mysql/ops/org_case_dept_backfill.sql'), 'utf8');
  const out = fillBackfillSql(src, '2026-12-08T10:00:00+09:00');
  assert.ok(!out.includes('<실행시각>'));
  assert.ok(out.includes("'2026-12-08T10:00:00+09:00'"));
  assert.throws(() => fillBackfillSql(src, "x'; DROP"), /형식/);
  assert.throws(() => fillBackfillSql('SELECT 1;', '2026-12-08T10:00:00+09:00'), /자리/);
});

test('L02: 백필을 먼저 돌리고 추가 건수를 출력한다, dry-run 은 아무것도 실행하지 않는다', async () => {
  const io = fakeIo();
  let counts = 0;
  io.query = async (sql) => {
    io.queries.push(sql);
    return { code: 0, stdout: /FROM BID_CASE_DEPT;/.test(sql) ? String([2, 5][counts++]) : '1', stderr: '' };
  };
  const logs = [];
  const c = ctx({ opt: { localSeed: ['L02'] }, seedApplied: DONE });
  assert.equal(await applyLocalSeeds(c, io, (m) => logs.push(m), silent), 0);
  assert.match(io.ran[0], /BID_CASE_DEPT.*2026-12-08T10:00:00\+09:00/);
  assert.equal(io.ran[1], 'x');   // 그 다음이 L02
  assert.match(logs.join('\n'), /3건 추가/);
  const dry = fakeIo();
  assert.equal(await applyLocalSeeds(ctx({ opt: { localSeed: ['L02'] }, seedApplied: DONE, dryRun: true }), dry, silent, silent), 0);
  assert.equal(dry.ran.length, 0); assert.equal(dry.queries.length, 0);
});

test('L02: L01 계정이 없으면 백필하지 않고, 백필이 실패하면 L02 를 돌리지 않는다', async () => {
  const none = fakeIo({ probe: '0' });
  assert.equal(await applyLocalSeeds(ctx({ opt: { localSeed: ['L02'] }, seedApplied: DONE }), none, silent, silent), 0);
  assert.deepEqual(none.ran, ['x']);
  const bad = fakeIo({ fail: true });
  assert.equal(await applyLocalSeeds(ctx({ opt: { localSeed: ['L02'] }, seedApplied: DONE }), bad, silent, silent), 1);
  assert.equal(bad.ran.length, 1);
});

test('L02 가 가드로 멈추면 걸린 조건·ID·조치를 알려 준다(SELECT 만)', async () => {
  const io = fakeIo();
  io.runSql = async (buf) => (String(buf) === 'x' ? { code: 1, stderr: 'ERROR 1062 Duplicate entry' } : { code: 0, stderr: '' });
  io.query = async (sql) => {
    io.queries.push(sql);
    if (/FROM BID_PREP p/.test(sql)) return { code: 0, stdout: 'case-1 (확정자 없음)\ncase-2 (확정자 0000000)\n', stderr: '' };
    return { code: 0, stdout: /^SELECT COUNT\(\*\)/.test(sql) ? '1' : '', stderr: '' };
  };
  const errs = [];
  assert.equal(await applyLocalSeeds(ctx({ opt: { localSeed: ['L02'] }, seedApplied: DONE }), io, silent, (m) => errs.push(m)), 1);
  const text = errs.join('\n');
  assert.match(text, /\[P4\].*case-1 .*case-2/);
  assert.match(text, /BF_MANUAL/);
  assert.ok(!/\[P1\]|\[P7\]/.test(text));
  assert.ok(io.queries.every((q) => q.startsWith('SELECT ')));
});

test('가드 점검 조건은 L02 파일의 가드와 같은 문장이다', () => {
  const flat = normalizeSql(readFileSync(RES('test/resources/db-local/mysql/L02_org_enforce_on.sql'), 'utf8')).replace(/\s+/g, ' ');
  for (const c of L02_GUARD_CHECKS) {
    const want = c.code === 'L01' ? c.from.replace('FROM DUAL WHERE ', '') : c.code === 'P7' ? `(SELECT COUNT(*) ${c.from}) <> 1` : `EXISTS (SELECT 1 ${c.from})`;
    assert.ok(flat.includes(want), c.code);
    assert.equal(guardCheckSql(c).split(';').length, 2);
  }
  assert.equal(L02_GUARD_CHECKS.length, 9);
});

test('L03: 두 방언이 같은 UPDATE 한 문장, 가상 본부장 조건이 붙어 있다', () => {
  const read = (d) => normalizeSql(readFileSync(RES(`test/resources/db-local/${d}/L03_org_exec_name.sql`), 'utf8'));
  const my = read('mysql').replace('SET NAMES utf8mb4;\n', '');
  assert.equal(my, read('oracle'));
  assert.match(my, /^UPDATE USERS SET NAME = '10본부장'/);
  assert.match(my, /EMP_NO = '1473958' AND NAME IN \('백수아', '조본부장'\) AND ROLE = '임원' AND POSITION_TITLE = '본부장';$/);
});

test('L05: 080~082 만으로 L01·L03 뒤(L02 앞)에 계획되고, probe·파일명이 맞고, 두 방언은 같은 문장(SET NAMES·COMMIT 만 다름)', () => {
  const l05 = LOCAL_SEEDS.find((d) => d.id === 'L05');
  assert.ok(l05 && l05.auto && l05.record);
  assert.equal(l05.file, 'L05_org_public_staff.sql');
  assert.deepEqual(l05.requires, ['080', '081', '082']);
  assert.match(l05.probe, /EMP_NO='4826153' AND ORG_UNIT_CD='T_SALES_PUBLIC'\)=1,1,0\);$/);
  const ids = LOCAL_SEEDS.map((d) => d.id);
  assert.ok(ids.indexOf('L05') > ids.indexOf('L01') && ids.indexOf('L05') < ids.indexOf('L02'));
  const p = planLocalSeeds(seedFiles, new Map(), ALL_MIG, {});
  assert.ok(p.run.some((r) => r.def.id === 'L05'));
  const read = (d) => normalizeSql(readFileSync(RES(`test/resources/db-local/${d}/L05_org_public_staff.sql`), 'utf8'));
  const my = read('mysql').replace('SET NAMES utf8mb4;\n', '');
  const ora = read('oracle').replace(/\nCOMMIT;\s*$/, '');
  assert.equal(my, ora);
  assert.match(my, /VALUES \('4826153', '대리 F', '영업팀', '대리', 'NONE', 'ACTIVE', 0, .*'T_SALES_PUBLIC'\);/);
  assert.match(my, /UPDATE USERS SET APPROVER_EMP_NO = '5640327', APPROVER_MANUAL = 1 WHERE EMP_NO = '4826153';/);
});

test('L04: 115 가 없으면 건너뛰고, 있으면 L01·L03 뒤에 돈다. 두 방언은 같은 문장(SET NAMES·COMMIT 만 다름)', () => {
  const l04 = LOCAL_SEEDS.find((d) => d.id === 'L04');
  assert.ok(l04 && l04.auto && l04.record);
  assert.deepEqual(l04.requires, ['080', '081', '082', '115']);
  const p1 = planLocalSeeds(seedFiles, new Map(), ALL_MIG, {});
  assert.ok(!p1.run.some((r) => r.def.id === 'L04'));
  assert.ok(p1.skipped.some((s) => s.id === 'L04' && /115/.test(s.reason)));
  const p2 = planLocalSeeds(seedFiles, new Map(), new Set([...ALL_MIG, '115']), {});
  assert.deepEqual(p2.run.map((r) => r.def.id), ['L01', 'L03', 'L04', 'L05']);
  const read = (d) => normalizeSql(readFileSync(RES(`test/resources/db-local/${d}/L04_org_biz_split.sql`), 'utf8'));
  const my = read('mysql').replace('SET NAMES utf8mb4;\n', '');
  const ora = read('oracle').replace(/\nCOMMIT;\s*$/, '');
  assert.equal(my, ora);
  assert.match(my, /UPDATE USERS SET ORG_UNIT_CD = 'T_BIZ_UNIV'.*EMP_NO IN \('5823617', '2537194'\);/);
  assert.match(my, /UPDATE USERS SET APPROVER_EMP_NO = '7315862', APPROVER_MANUAL = 1 WHERE EMP_NO = '6942815';/);
});


test('L06: 명시한 보정만 실행, 8명 전체 팀을 검사하며 두 방언은 같은 문장', () => {
  const def = LOCAL_SEEDS.find(d => d.id === 'L06');
  assert.equal(def.auto, false); assert.equal(def.record, true);
  assert.deepEqual(def.requires, ['080', '081', '082']);
  assert.deepEqual(planLocalSeeds(seedFiles, new Map(), ALL_MIG, { localSeed: ['L06'] }).run.map(r => r.def.id), ['L06']);
  assert.ok(!planLocalSeeds(seedFiles, new Map(), ALL_MIG, {}).run.some(r => r.def.id === 'L06'));
  const read = d => normalizeSql(readFileSync(RES(`test/resources/db-local/${d}/L06_org_existing_teams.sql`), 'utf8'));
  const my = read('mysql').replace('SET NAMES utf8mb4;\n', '');
  assert.equal(my, read('oracle'));
  assert.match(my, /AND ORG_UNIT_CD IS NULL;/);
  assert.match(my, /ORG_UNIT_CD IS NOT NULL AND ORG_UNIT_CD <> CASE/);
  for (const id of ['2189346','3361829','3918264','5047192','5640327','5934710','7742059','8470251']) {
    assert.ok(def.probe.includes(id)); assert.ok(my.includes(id));
  }
  assert.match(def.probe, /\)=8,1,0/);
});

test('L06: 미적용·이미 적용·흔적 부족 시 기록 거부', async () => {
  const c = ctx({ opt: { localSeed: ['L06'] } });
  const io = fakeIo();
  assert.equal(await applyLocalSeeds(c, io, silent, silent), 0);
  assert.equal(io.ran.length, 1);
  assert.match(io.queries[0], /'L06','L06_org_existing_teams.sql'/);
  assert.deepEqual(planLocalSeeds(seedFiles, new Map([['L06', { checksum: SHA }]]), ALL_MIG, {localSeed: ['L06']}).done, ['L06']);
  const absent = fakeIo({ probe: '0' });
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L06'] } }), absent, silent, silent), 2);
  assert.equal(absent.queries.length, 1);
});


test('L07: 가상 영업부장 빈 부서만 보정, 명시 실행과 두 방언 일치', async () => {
  const def = LOCAL_SEEDS.find(d => d.id === 'L07');
  assert.equal(def.auto, false); assert.equal(def.record, true);
  assert.deepEqual(def.requires, ['080', '081', '082']);
  assert.deepEqual(planLocalSeeds(seedFiles, new Map(), ALL_MIG, { localSeed: ['L07'] }).run.map(r => r.def.id), ['L07']);
  assert.ok(!planLocalSeeds(seedFiles, new Map(), ALL_MIG, {}).run.some(r => r.def.id === 'L07'));
  const read = d => normalizeSql(readFileSync(RES(`test/resources/db-local/${d}/L07_org_existing_head.sql`), 'utf8'));
  const my = read('mysql').replace('SET NAMES utf8mb4;\n', '');
  assert.equal(my, read('oracle'));
  assert.match(my, /WHERE EMP_NO='2674805' AND ORG_UNIT_CD IS NULL;/);
  assert.match(my, /ORG_UNIT_CD IS NOT NULL AND ORG_UNIT_CD <> 'D_INST_SALES'/);
  assert.match(def.probe, /EMP_NO='2674805' AND ROLE='영업부장' AND ORG_UNIT_CD='D_INST_SALES'/);
  const io = fakeIo({ probe: '0' });
  assert.equal(await markLocalSeeds(ctx({ opt: { markLocalSeed: ['L07'] } }), io, silent, silent), 2);
  assert.equal(io.queries.length, 1);
});


test('117: 표·전체 칸·정확한 두 PK 칸과 CHECK가 없으면 적용 흔적을 인정하지 않는다', () => {
  const q = SCHEMA_PROBES['117'];
  assert.match(q, /information_schema.TABLES/);
  for (const c of ['SCOPE_CD','WEEK_START','SENT_AT','RECIPIENT_COUNT','ITEM_COUNT']) assert.ok(q.includes("'"+c+"'"));
  assert.match(q, /CONSTRAINT_NAME='PRIMARY'\)=2/);
  assert.match(q, /COLUMN_NAME\)='SCOPE_CD' AND ORDINAL_POSITION=1/);
  assert.match(q, /COLUMN_NAME\)='WEEK_START' AND ORDINAL_POSITION=2/);
  assert.match(q, /CK_NDS_RECIPIENTS/); assert.match(q, /CK_NDS_ITEMS/);
  for (const dialect of ['mysql','oracle']) {
    const sql = readFileSync(RES(`main/resources/db/${dialect}/117_notice_digest_send.sql`), 'utf8');
    assert.match(sql, /PRIMARY KEY \(SCOPE_CD, WEEK_START\)/);
    assert.match(sql, /RECIPIENT_COUNT >= 0/); assert.match(sql, /ITEM_COUNT >= 0/);
    assert.ok(!/IDENTITY|AUTO_INCREMENT/.test(sql));
  }
});


test('118: DELAYED 코드는 유지하고 표시 이름을 두 방언과 적용 검사에 맞춘다', () => {
  const label = "UPDATE COMMON_CODE SET CODE_NAME='미정(지연·재공고 대기)' WHERE CODE_GROUP='NOTICE_STATUS' AND CODE='DELAYED';";
  for (const d of ['mysql','oracle']) {
    const sql = readFileSync(RES(`main/resources/db/${d}/118_notice_delayed_label.sql`), 'utf8');
    assert.ok(sql.includes(label));
  }
  assert.match(SCHEMA_PROBES['118'], /CODE='DELAYED' AND CODE_NAME='미정\(지연·재공고 대기\)'/);
});


test('119: context and both immutable forecast keys are inspected before marking', () => {
  const sql = SCHEMA_PROBES['119'];
  for (const name of ['CONTRACT_EXPIRY','NOTICE_OBSERVATION','NOTICE_ESTIMATE_SNAPSHOT','ACTUAL_ROUND','ROUND_ANCHOR','REVIEWED_BY','DEMO','LEAD_DAYS']) assert.ok(sql.includes(name));
  assert.match(sql, /ACTUAL_ROUND' AND ORDINAL_POSITION=2/);
  assert.match(sql, /ROUND_ANCHOR' AND ORDINAL_POSITION=2/);
  for (const dialect of ['mysql','oracle']) {
    const ddl = readFileSync(RES(`main/resources/db/${dialect}/119_notice_estimate.sql`), 'utf8');
    assert.match(ddl, /PRIMARY KEY \(INSTITUTION_ID, ACTUAL_ROUND\)/);
    assert.match(ddl, /PRIMARY KEY \(INSTITUTION_ID, ROUND_ANCHOR\)/);
    assert.doesNotMatch(ddl, /INSERT INTO/);
  }
});
test('120: every context seed is covered, existing nonempty context is preserved', () => {
  const ddl=readFileSync(RES('main/resources/db/mysql/120_seed_notice_context.sql'),'utf8');
  const ids=[...ddl.matchAll(/WHERE INSTITUTION_ID='([^']+)'/g)].map(m=>m[1]);
  assert.equal(ids.length,240);
  for(const id of ids) assert.ok(SCHEMA_PROBES['120'].includes("'"+id+"'"));
  assert.match(SCHEMA_PROBES['120'], /CONTRACT_EXPIRY IS NULL/);
  assert.doesNotMatch(ddl, /INSERT INTO NOTICE_OBSERVATION/);
});
