-- -----------------------------------------------------------------------------
-- 로컬 시연 PC 전용 — 시연 계정 2개를 '없으면' 만든다(멱등: 이미 있으면 아무것도 바꾸지 않음). 마이그레이션(db/mysql/NNN)이 아니다.
--   1655734 대리 G  — 시연자(공공기관팀 영업팀 대리). 이 사번이 USERS 에 ACTIVE 로 없으면 모든 API 가 403 '사용할 수 없는 계정입니다.'
--                     (근거 코드: service/CallerService.require · web/MenuGuard.requireActiveUser — USERS 에 없거나 STATUS<>'ACTIVE' 면 403)
--   4826153 대리 F  — 이력용(같은 공공기관팀 다른 계정). 원래 src/test/resources/db-local/mysql/L05_org_public_staff.sql(apply-mysql 자동 시드)이 만드는 계정과 같은 값.
-- 소속 = T_SALES_PUBLIC(공공기관팀, 081_org_units.sql), 결재자 = 공공기관팀장 5640327(L01 시드, 같은 팀 대리급과 같은 방식, APPROVER_MANUAL=1).
-- 가드: 로컬 ggreportdb 에서만, 소속 T_SALES_PUBLIC 과 팀장 5640327(영업팀장)이 있을 때만 넣는다. 아니면 0행(마지막 확인 SELECT 로 본다).
-- 이미 같은 사번이 있으면 건드리지 않는다 — 소속이 다르게 들어 있으면 마지막 SELECT 에서 보이니 시스템 관리 > 사용자에서 소속을 고친다.
-- 대안(코드 경로): 시스템 관리 화면의 사용자 등록 = POST /sysadmin/users(SysAdminController.create → UserAdminService.create, 사번 숫자 7자리·역할·직위)
--   + PUT /sysadmin/users/{사번}/org {org_unit_cd:'T_SALES_PUBLIC'}. 관리자 계정(9100001 등)이 필요하다. 결재자는 서버가 자동 계산(recomputeAuto)하므로 그쪽이 더 정식이다.
-- 운영·내부망 DB 에는 돌리지 않는다. 앱 서버 재기동 불필요.
-- 실행: mysql -u <계정> -p --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web/tools/demo/seed_demo_accounts.sql   (비밀번호는 프롬프트에 직접 입력)
-- 되돌리기: DELETE FROM USERS WHERE EMP_NO IN ('1655734', '4826153') AND NAME IN ('대리 G', '대리 F');   (이미 업무 기록이 붙었으면 지우지 말고 시스템 관리에서 중지)
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT, ORG_UNIT_CD)
SELECT '1655734', '대리 G', '영업팀', '대리', 'NONE', 'ACTIVE', 0,
       '2026-12-22T00:00:00.000000+00:00', '2026-12-22T00:00:00.000000+00:00', 'T_SALES_PUBLIC'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM USERS WHERE EMP_NO = '1655734')
   AND EXISTS (SELECT 1 FROM ORG_UNIT WHERE UNIT_CD = 'T_SALES_PUBLIC')
   AND EXISTS (SELECT 1 FROM USERS WHERE EMP_NO = '5640327' AND ROLE = '영업팀장')
   AND DATABASE() = 'ggreportdb';

INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT, ORG_UNIT_CD)
SELECT '4826153', '대리 F', '영업팀', '대리', 'NONE', 'ACTIVE', 0,
       '2026-12-22T00:00:00.000000+00:00', '2026-12-22T00:00:00.000000+00:00', 'T_SALES_PUBLIC'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM USERS WHERE EMP_NO = '4826153')
   AND EXISTS (SELECT 1 FROM ORG_UNIT WHERE UNIT_CD = 'T_SALES_PUBLIC')
   AND EXISTS (SELECT 1 FROM USERS WHERE EMP_NO = '5640327' AND ROLE = '영업팀장')
   AND DATABASE() = 'ggreportdb';

-- 방금 이 파일이 만든 줄만(CREATED_AT 이 위 값이고 결재자가 비어 있는 줄) 결재자를 정한다 — 이미 있던 계정의 결재자는 건드리지 않는다.
UPDATE USERS SET APPROVER_EMP_NO = '5640327', APPROVER_MANUAL = 1
 WHERE EMP_NO IN ('1655734', '4826153') AND APPROVER_EMP_NO IS NULL
   AND CREATED_AT = '2026-12-22T00:00:00.000000+00:00' AND DATABASE() = 'ggreportdb';

-- 확인 — 기대 결과: 두 줄 모두 STATUS=ACTIVE, ROLE=영업팀, ORG_UNIT_CD=T_SALES_PUBLIC, APPROVER_EMP_NO=5640327. 줄이 없으면 가드(팀장·조직 단위·DB 이름) 중 하나가 막은 것.
SELECT EMP_NO, NAME, ROLE, POSITION_TITLE, STATUS, ORG_UNIT_CD, APPROVER_EMP_NO
  FROM USERS WHERE EMP_NO IN ('1655734', '4826153', '5640327') ORDER BY EMP_NO;
