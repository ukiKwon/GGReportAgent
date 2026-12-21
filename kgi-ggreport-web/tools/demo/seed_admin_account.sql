-- -----------------------------------------------------------------------------
-- 로컬 시연 PC 전용 — 시스템 관리자 계정 1개(사번 9100001, 전산팀) 넣기. 마이그레이션(db/mysql/NNN)이 아니다.
-- 로컬 ggreportdb 에서만 삽입됨, 다른 DB 이름이면 아무것도 넣지 않음(Oracle 에서는 DATABASE() 함수 오류로 멈춤).
-- 쓰임: 사업계획 import(tools/demo/inst_pack_load.py --admin 9100001)가 부르는 POST /institutions/{기관}/plans/import 는
--       AdminGuard → PermissionService.canAdmin 을 통과해야 한다. canAdmin = USERS 에 있고 STATUS='ACTIVE' 이며
--       'admin' 메뉴 조회 권한이 있을 것(사용자 예외 USER_MENU_PERMS 가 있으면 그 값, 없으면 역할 기본값 —
--       Menus.defaults() 에서 '전산팀' 역할만 admin 이 켜져 있다). 여기서는 역할 '전산팀' + 사용자 예외 admin 조회 1 을 함께 넣어
--       ROLE_MENUS 저장값이 전산팀 admin 을 꺼 두었더라도 통과하게 한다.
-- 멱등: 이미 있으면 건너뛴다(같은 사번이 다른 사람으로 있으면 아무것도 바꾸지 않는다 — 맨 아래 확인 SELECT 로 본다).
-- 운영·내부망 DB 에는 돌리지 않는다. 앱 서버 재기동은 필요 없다.
-- 실행(사용자 터미널, 비밀번호는 프롬프트에 직접 입력):
--   mysql -u <계정> -p --default-character-set=utf8mb4 <DB이름> < kgi-ggreport-web/tools/demo/seed_admin_account.sql
-- 되돌리기:
--   DELETE FROM USER_MENU_PERMS WHERE EMP_NO = '9100001' AND MENU_KEY = 'admin';
--   DELETE FROM USERS WHERE EMP_NO = '9100001' AND NAME = '정민호';
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT, ORG_UNIT_CD)
SELECT '9100001', '정민호', '전산팀', '과장', 'NONE', 'ACTIVE', 0,
       '2026-12-21T00:00:00+09:00', '2026-12-21T00:00:00+09:00',
       (SELECT o.UNIT_CD FROM ORG_UNIT o WHERE o.UNIT_CD = 'T_IT_LOCAL')
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM USERS u WHERE u.EMP_NO = '9100001')
   AND DATABASE() = 'ggreportdb';

-- 권한 변경 기록(PERM_CHANGE_LOG) — 사용자 예외를 새로 넣을 때만 한 줄(누가 = 없음/스크립트).
INSERT INTO PERM_CHANGE_LOG (CHANGED_AT, ACTOR_EMP_NO, TARGET_EMP_NO, ITEM, BEFORE_VALUE, AFTER_VALUE)
SELECT '2026-12-21T00:00:00+09:00', NULL, '9100001', 'admin:view', NULL, '1'
  FROM DUAL
 WHERE EXISTS (SELECT 1 FROM USERS u WHERE u.EMP_NO = '9100001' AND u.NAME = '정민호')
   AND NOT EXISTS (SELECT 1 FROM USER_MENU_PERMS p WHERE p.EMP_NO = '9100001' AND p.MENU_KEY = 'admin')
   AND DATABASE() = 'ggreportdb';

INSERT INTO USER_MENU_PERMS (EMP_NO, MENU_KEY, CAN_VIEW, CAN_WRITE, CAN_EDIT, CAN_APPROVE, UPDATED_AT)
SELECT '9100001', 'admin', 1, 0, 0, 0, '2026-12-21T00:00:00+09:00'
  FROM DUAL
 WHERE EXISTS (SELECT 1 FROM USERS u WHERE u.EMP_NO = '9100001' AND u.NAME = '정민호')
   AND NOT EXISTS (SELECT 1 FROM USER_MENU_PERMS p WHERE p.EMP_NO = '9100001' AND p.MENU_KEY = 'admin')
   AND DATABASE() = 'ggreportdb';

-- 확인: 한 줄이 나오고 ROLE=전산팀·STATUS=ACTIVE·ADMIN_VIEW=1 이어야 한다.
SELECT u.EMP_NO, u.NAME, u.ROLE, u.STATUS, u.ORG_UNIT_CD, p.CAN_VIEW AS ADMIN_VIEW
  FROM USERS u
  LEFT JOIN USER_MENU_PERMS p ON p.EMP_NO = u.EMP_NO AND p.MENU_KEY = 'admin'
 WHERE u.EMP_NO = '9100001';
