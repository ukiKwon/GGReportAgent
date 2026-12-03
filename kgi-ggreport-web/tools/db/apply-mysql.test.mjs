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
  planMark, SCHEMA_PROBES, sweepStaleTempDirs,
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
  const files = ['033', '036', '099'].map((v) => ({ version: v, name: `${v}_x.sql`, sha: 'a'.repeat(64) }));
  const applied = new Map([['036', { file_name: '036_x.sql', checksum: 'a'.repeat(64) }]]);
  const p = planMark(['033', '036', '099', '098'], files, applied);
  assert.deepEqual(p.targets.map((f) => f.version), ['033']);
  assert.deepEqual(p.skipped, ['036']);
  assert.equal(p.errors.length, 2);   // 099 검사 없음, 098 파일 없음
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

test('SCHEMA_PROBES: 047~060 중 파일이 있는 번호는 모두 검사가 있고, 파일의 CREATE TABLE 표를 전부 포함한다', () => {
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
