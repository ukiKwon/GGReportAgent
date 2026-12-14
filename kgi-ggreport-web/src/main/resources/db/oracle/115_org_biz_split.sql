--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (115) : 조직 코드 — 기관사업부 '대학병원팀'을 대학교팀·병원팀으로 나눈다 (NEXT 196, 사용자 12-14 밤3 Q3). 081 뒤 한 번.
-- 기존 T_BIZ_HOSP 는 '병원팀'으로 이름만 바꾼다(소속 사람·건 부서 기록 BID_CASE_DEPT 는 부서 단위라 그대로). 새 코드 T_BIZ_UNIV '대학교팀'을 더한다.
-- 사람 이동은 이 파일이 하지 않는다 — 운영 명단은 시스템 관리 화면에서 옮기고(명단 대기), 가상 계정은 db-local L04.
-- 되돌리기(T_BIZ_UNIV 소속 사람을 먼저 T_BIZ_HOSP 로 옮긴 뒤):
--   DELETE FROM ORG_UNIT WHERE UNIT_CD = 'T_BIZ_UNIV';
--   UPDATE ORG_UNIT SET UNIT_NAME = '대학병원팀', SORT_NO = 22 WHERE UNIT_CD = 'T_BIZ_HOSP'; COMMIT;
--------------------------------------------------------------------------------
INSERT INTO ORG_UNIT (UNIT_CD, UNIT_NAME, UNIT_LEVEL, PARENT_CD, FUNC_CD, WORKFLOW_OWNER, SORT_NO, ENABLED, UPDATED_AT) VALUES ('T_BIZ_UNIV', '대학교팀', 'TEAM', 'D_INST_BIZ', 'SALES', 0, 22, 1, '2026-12-15T00:00:00+09:00');
UPDATE ORG_UNIT SET UNIT_NAME = '병원팀', SORT_NO = 23, UPDATED_AT = '2026-12-15T00:00:00+09:00' WHERE UNIT_CD = 'T_BIZ_HOSP';
COMMIT;
