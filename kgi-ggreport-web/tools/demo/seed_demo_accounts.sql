-- -----------------------------------------------------------------------------
-- 시연 계정 통일 — 어느 PC에서나 돌린다. 기존 다른 사람 행이면 백업 후 대리 G(·대리 F)로 바꾼다. 마이그레이션(db/mysql/NNN)이 아니다.
--   1655734 = 대리 G  — 시연자(공공기관팀 영업팀 대리). 이 사번이 USERS 에 ACTIVE 로 없으면 모든 API 가 403 '사용할 수 없는 계정입니다.'
--                       (근거 코드: service/CallerService.require · web/MenuGuard.requireActiveUser)
--   4826153 = 대리 F  — 이력용(같은 공공기관팀 다른 계정). L05_org_public_staff.sql 시드와 같은 값.
-- 값(둘 공통): ROLE='영업팀', POSITION_TITLE='대리', APPROVAL_GRADE='NONE', STATUS='ACTIVE', FAILED_LOGINS=0,
--              ORG_UNIT_CD='T_SALES_PUBLIC'(공공기관팀), APPROVER_EMP_NO='5640327'(공공기관팀장), APPROVER_MANUAL=1.
--
-- 동작(사번마다):
--   * 행이 없으면 INSERT.
--   * 행이 있는데 이름·팀(ROLE)·조직(ORG_UNIT_CD)·상태(STATUS) 중 하나라도 다르면 → 원래 행을 화면에 SELECT 로 보여 주고
--     백업 표 DEMO_ACCOUNT_BAK 에 '사번별로 처음 한 번만' 저장한 뒤, 위 값으로 UPDATE(FAILED_LOGINS=0, LAST_LOGIN_AT=NULL 포함).
--     UPDATE 는 백업 행이 있을 때만 돈다.
--   * 이미 맞으면 아무것도 바꾸지 않는다(멱등 — 몇 번 돌려도 같은 결과).
-- 앞 사람의 개별 권한: 덮어쓴(이름이 달랐던) 경우에만 USER_MENU_PERMS → DEMO_ACCOUNT_PERM_BAK, USER_ORG_SCOPE → DEMO_ACCOUNT_SCOPE_BAK
--   에 저장한 뒤 그 사번의 행을 지운다. 이미 대리 G 였던 행의 권한은 건드리지 않는다.
--   감사 기록(ACCESS_LOG·BID_PREP_ACT·PERM_CHANGE_LOG)은 건드리지 않는다.
-- 가드(이 중 하나라도 어긋나면 UPDATE·백업·삭제·INSERT 모두 0행): DATABASE()='ggreportdb' 이고,
--   USERS 에 5640327(영업팀장)이 있고, ORG_UNIT 에 UNIT_CD='T_SALES_PUBLIC' 이 있을 때만. hostname 은 보지 않는다.
-- MySQL 전용 문법(Oracle 에서는 실패해도 된다). 운영·내부망 DB 에는 돌리지 않는다. 앱 서버 재기동 불필요.
-- 실행: mysql -u <계정> -p --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web/tools/demo/seed_demo_accounts.sql   (비밀번호는 프롬프트에 직접 입력)
-- 되돌리기: 맨 아래 주석 블록.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

-- 0) 가드와 대상(임시 표 — 접속이 끝나면 사라진다)
SET @demo_ok = (SELECT (DATABASE() = 'ggreportdb')
                   AND EXISTS (SELECT 1 FROM USERS WHERE EMP_NO = '5640327' AND ROLE = '영업팀장')
                   AND EXISTS (SELECT 1 FROM ORG_UNIT WHERE UNIT_CD = 'T_SALES_PUBLIC'));
SET @demo_now = DATE_FORMAT(NOW(), '%Y-%m-%dT%H:%i:%s');

DROP TEMPORARY TABLE IF EXISTS T_DEMO_TARGET;
CREATE TEMPORARY TABLE T_DEMO_TARGET (EMP_NO VARCHAR(7) NOT NULL PRIMARY KEY, NAME VARCHAR(50) NOT NULL);
INSERT INTO T_DEMO_TARGET (EMP_NO, NAME) VALUES ('1655734', '대리 G'), ('4826153', '대리 F');

-- 1) 백업 표(없으면 만든다). USERS 와 같은 칸 + SWITCHED_AT. 사번당 한 행(PK).
CREATE TABLE IF NOT EXISTS DEMO_ACCOUNT_BAK (
    EMP_NO          VARCHAR(7)  NOT NULL,
    NAME            VARCHAR(50) NOT NULL,
    ROLE            VARCHAR(50) NOT NULL,
    POSITION_TITLE  VARCHAR(50),
    APPROVAL_GRADE  VARCHAR(20) NOT NULL,
    STATUS          VARCHAR(20) NOT NULL,
    FAILED_LOGINS   SMALLINT    NOT NULL,
    LAST_LOGIN_AT   VARCHAR(40),
    CREATED_AT      VARCHAR(40) NOT NULL,
    UPDATED_AT      VARCHAR(40) NOT NULL,
    APPROVER_EMP_NO VARCHAR(7),
    APPROVER_MANUAL SMALLINT    NOT NULL,
    ORG_UNIT_CD     VARCHAR(30),
    SWITCHED_AT     VARCHAR(40) NOT NULL,
    PRIMARY KEY (EMP_NO)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS DEMO_ACCOUNT_PERM_BAK (          -- USER_MENU_PERMS 백업
    EMP_NO      VARCHAR(7)  NOT NULL,
    MENU_KEY    VARCHAR(50) NOT NULL,
    CAN_VIEW    SMALLINT    NOT NULL,
    CAN_WRITE   SMALLINT    NOT NULL,
    CAN_EDIT    SMALLINT    NOT NULL,
    CAN_APPROVE SMALLINT    NOT NULL,
    UPDATED_AT  VARCHAR(40) NOT NULL,
    SWITCHED_AT VARCHAR(40) NOT NULL,
    PRIMARY KEY (EMP_NO, MENU_KEY)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS DEMO_ACCOUNT_SCOPE_BAK (         -- USER_ORG_SCOPE(본부장 조직 범위) 백업
    EMP_NO      VARCHAR(7)  NOT NULL,
    UNIT_CD     VARCHAR(30) NOT NULL,
    UPDATED_AT  VARCHAR(40) NOT NULL,
    UPDATED_BY  VARCHAR(7),
    SWITCHED_AT VARCHAR(40) NOT NULL,
    PRIMARY KEY (EMP_NO, UNIT_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 2) 덮어쓰기 대상(원래 행) 화면 출력 — 줄이 없으면 대상 없음(없거나 이미 맞음, 또는 가드가 막은 것은 마지막 확인 SELECT 로 본다).
SELECT '덮어쓰기 대상(바뀌기 전 원래 행)' AS 구분, @demo_ok AS 가드, u.EMP_NO, u.NAME, u.ROLE, u.POSITION_TITLE, u.STATUS, u.ORG_UNIT_CD, u.APPROVER_EMP_NO
  FROM USERS u JOIN T_DEMO_TARGET t ON t.EMP_NO = u.EMP_NO
 WHERE u.NAME <> t.NAME OR u.ROLE <> '영업팀' OR NOT (u.ORG_UNIT_CD <=> 'T_SALES_PUBLIC') OR u.STATUS <> 'ACTIVE'
 ORDER BY u.EMP_NO;

-- 3) 행이 없으면 INSERT
INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT,
                   ORG_UNIT_CD, APPROVER_EMP_NO, APPROVER_MANUAL)
SELECT t.EMP_NO, t.NAME, '영업팀', '대리', 'NONE', 'ACTIVE', 0, @demo_now, @demo_now,
       'T_SALES_PUBLIC', '5640327', 1
  FROM T_DEMO_TARGET t
 WHERE @demo_ok = 1
   AND NOT EXISTS (SELECT 1 FROM USERS x WHERE x.EMP_NO = t.EMP_NO);

-- 4) 원래 USERS 행 백업 — 다르고, 사번별 백업이 아직 없을 때만(처음 한 번)
INSERT INTO DEMO_ACCOUNT_BAK (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, LAST_LOGIN_AT,
                              CREATED_AT, UPDATED_AT, APPROVER_EMP_NO, APPROVER_MANUAL, ORG_UNIT_CD, SWITCHED_AT)
SELECT u.EMP_NO, u.NAME, u.ROLE, u.POSITION_TITLE, u.APPROVAL_GRADE, u.STATUS, u.FAILED_LOGINS, u.LAST_LOGIN_AT,
       u.CREATED_AT, u.UPDATED_AT, u.APPROVER_EMP_NO, u.APPROVER_MANUAL, u.ORG_UNIT_CD, @demo_now
  FROM USERS u JOIN T_DEMO_TARGET t ON t.EMP_NO = u.EMP_NO
 WHERE @demo_ok = 1
   AND (u.NAME <> t.NAME OR u.ROLE <> '영업팀' OR NOT (u.ORG_UNIT_CD <=> 'T_SALES_PUBLIC') OR u.STATUS <> 'ACTIVE')
   AND NOT EXISTS (SELECT 1 FROM DEMO_ACCOUNT_BAK b WHERE b.EMP_NO = u.EMP_NO);

-- 5) 앞 사람의 개별 권한 백업 → 삭제 — 덮어쓰는(위 조건에 걸리는) 사번만. UPDATE(6)보다 먼저 해야 '다름' 조건이 남아 있다.
INSERT IGNORE INTO DEMO_ACCOUNT_PERM_BAK (EMP_NO, MENU_KEY, CAN_VIEW, CAN_WRITE, CAN_EDIT, CAN_APPROVE, UPDATED_AT, SWITCHED_AT)
SELECT p.EMP_NO, p.MENU_KEY, p.CAN_VIEW, p.CAN_WRITE, p.CAN_EDIT, p.CAN_APPROVE, p.UPDATED_AT, @demo_now
  FROM USER_MENU_PERMS p
  JOIN USERS u ON u.EMP_NO = p.EMP_NO
  JOIN T_DEMO_TARGET t ON t.EMP_NO = u.EMP_NO
 WHERE @demo_ok = 1
   AND (u.NAME <> t.NAME OR u.ROLE <> '영업팀' OR NOT (u.ORG_UNIT_CD <=> 'T_SALES_PUBLIC') OR u.STATUS <> 'ACTIVE')
   AND EXISTS (SELECT 1 FROM DEMO_ACCOUNT_BAK b WHERE b.EMP_NO = u.EMP_NO);

INSERT IGNORE INTO DEMO_ACCOUNT_SCOPE_BAK (EMP_NO, UNIT_CD, UPDATED_AT, UPDATED_BY, SWITCHED_AT)
SELECT s.EMP_NO, s.UNIT_CD, s.UPDATED_AT, s.UPDATED_BY, @demo_now
  FROM USER_ORG_SCOPE s
  JOIN USERS u ON u.EMP_NO = s.EMP_NO
  JOIN T_DEMO_TARGET t ON t.EMP_NO = u.EMP_NO
 WHERE @demo_ok = 1
   AND (u.NAME <> t.NAME OR u.ROLE <> '영업팀' OR NOT (u.ORG_UNIT_CD <=> 'T_SALES_PUBLIC') OR u.STATUS <> 'ACTIVE')
   AND EXISTS (SELECT 1 FROM DEMO_ACCOUNT_BAK b WHERE b.EMP_NO = u.EMP_NO);

DELETE p FROM USER_MENU_PERMS p
  JOIN USERS u ON u.EMP_NO = p.EMP_NO
  JOIN T_DEMO_TARGET t ON t.EMP_NO = u.EMP_NO
 WHERE @demo_ok = 1
   AND (u.NAME <> t.NAME OR u.ROLE <> '영업팀' OR NOT (u.ORG_UNIT_CD <=> 'T_SALES_PUBLIC') OR u.STATUS <> 'ACTIVE')
   AND EXISTS (SELECT 1 FROM DEMO_ACCOUNT_PERM_BAK b WHERE b.EMP_NO = p.EMP_NO AND b.MENU_KEY = p.MENU_KEY);

DELETE s FROM USER_ORG_SCOPE s
  JOIN USERS u ON u.EMP_NO = s.EMP_NO
  JOIN T_DEMO_TARGET t ON t.EMP_NO = u.EMP_NO
 WHERE @demo_ok = 1
   AND (u.NAME <> t.NAME OR u.ROLE <> '영업팀' OR NOT (u.ORG_UNIT_CD <=> 'T_SALES_PUBLIC') OR u.STATUS <> 'ACTIVE')
   AND EXISTS (SELECT 1 FROM DEMO_ACCOUNT_SCOPE_BAK b WHERE b.EMP_NO = s.EMP_NO AND b.UNIT_CD = s.UNIT_CD);

-- 6) 대리 G·F 값으로 UPDATE — 다르고 USERS 백업 행이 있을 때만(백업 없이는 바꾸지 않는다)
UPDATE USERS u
  JOIN T_DEMO_TARGET t ON t.EMP_NO = u.EMP_NO
   SET u.NAME = t.NAME, u.ROLE = '영업팀', u.POSITION_TITLE = '대리', u.APPROVAL_GRADE = 'NONE',
       u.STATUS = 'ACTIVE', u.FAILED_LOGINS = 0, u.LAST_LOGIN_AT = NULL, u.ORG_UNIT_CD = 'T_SALES_PUBLIC',
       u.APPROVER_EMP_NO = '5640327', u.APPROVER_MANUAL = 1, u.UPDATED_AT = @demo_now
 WHERE @demo_ok = 1
   AND (u.NAME <> t.NAME OR u.ROLE <> '영업팀' OR NOT (u.ORG_UNIT_CD <=> 'T_SALES_PUBLIC') OR u.STATUS <> 'ACTIVE')
   AND EXISTS (SELECT 1 FROM DEMO_ACCOUNT_BAK b WHERE b.EMP_NO = u.EMP_NO);

DROP TEMPORARY TABLE IF EXISTS T_DEMO_TARGET;

-- 7) 확인 — 기대: 1655734·4826153 모두 STATUS=ACTIVE, ROLE=영업팀, ORG_UNIT_CD=T_SALES_PUBLIC, APPROVER_EMP_NO=5640327.
--    줄이 없거나 다르면 가드(DB 이름·팀장 5640327·T_SALES_PUBLIC)가 막은 것(가드 칸 0 또는 NULL).
SELECT @demo_ok AS 가드, EMP_NO, NAME, ROLE, POSITION_TITLE, STATUS, ORG_UNIT_CD, APPROVER_EMP_NO
  FROM USERS WHERE EMP_NO IN ('1655734', '4826153', '5640327') ORDER BY EMP_NO;
SELECT EMP_NO, NAME AS 원래이름, ROLE AS 원래팀, STATUS AS 원래상태, ORG_UNIT_CD AS 원래조직, SWITCHED_AT FROM DEMO_ACCOUNT_BAK ORDER BY EMP_NO;

-- -----------------------------------------------------------------------------
-- 되돌리기 (필요할 때 아래 주석을 풀어 실행. 백업 표에 있는 사번만 원래대로 복원한다)
--   * 이 파일이 INSERT 로 새로 만든 행은 백업이 없어 복원 대상이 아니다. 지우려면 업무 기록이 없는지 본 뒤
--     DELETE FROM USERS WHERE EMP_NO IN ('1655734','4826153') AND EMP_NO NOT IN (SELECT EMP_NO FROM DEMO_ACCOUNT_BAK); 또는 시스템 관리에서 중지.
-- -----------------------------------------------------------------------------
-- UPDATE USERS u JOIN DEMO_ACCOUNT_BAK b ON b.EMP_NO = u.EMP_NO
--    SET u.NAME = b.NAME, u.ROLE = b.ROLE, u.POSITION_TITLE = b.POSITION_TITLE, u.APPROVAL_GRADE = b.APPROVAL_GRADE,
--        u.STATUS = b.STATUS, u.FAILED_LOGINS = b.FAILED_LOGINS, u.LAST_LOGIN_AT = b.LAST_LOGIN_AT, u.CREATED_AT = b.CREATED_AT,
--        u.UPDATED_AT = b.UPDATED_AT, u.APPROVER_EMP_NO = b.APPROVER_EMP_NO, u.APPROVER_MANUAL = b.APPROVER_MANUAL,
--        u.ORG_UNIT_CD = b.ORG_UNIT_CD;
-- INSERT IGNORE INTO USER_MENU_PERMS (EMP_NO, MENU_KEY, CAN_VIEW, CAN_WRITE, CAN_EDIT, CAN_APPROVE, UPDATED_AT)
--    SELECT EMP_NO, MENU_KEY, CAN_VIEW, CAN_WRITE, CAN_EDIT, CAN_APPROVE, UPDATED_AT FROM DEMO_ACCOUNT_PERM_BAK;
-- INSERT IGNORE INTO USER_ORG_SCOPE (EMP_NO, UNIT_CD, UPDATED_AT, UPDATED_BY)
--    SELECT EMP_NO, UNIT_CD, UPDATED_AT, UPDATED_BY FROM DEMO_ACCOUNT_SCOPE_BAK;
-- SELECT EMP_NO, NAME, ROLE, STATUS, ORG_UNIT_CD FROM USERS WHERE EMP_NO IN ('1655734', '4826153');   -- 원래 값으로 돌아왔는지 확인
-- DROP TABLE DEMO_ACCOUNT_PERM_BAK;
-- DROP TABLE DEMO_ACCOUNT_SCOPE_BAK;
-- DROP TABLE DEMO_ACCOUNT_BAK;
