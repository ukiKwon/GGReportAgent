-- ⛔ 운영 금지 — 가상 데이터. 로컬·시험 DB 전용. L01 뒤 한 번: 가상 본부장 1473958 의 이름을 '10본부장'으로 맞춘다(NEXT 161 — 104 가 이미 바꿨으면 0행).
-- 가상 계정(009 의 이름 '백수아' 또는 옛 '조본부장' · 임원 · 본부장)일 때만 바꾼다. 아니면 0행(아무 일 없음).
-- 같은 문장이 db-local/oracle/L03_org_exec_name.sql 에도 있다.
SET NAMES utf8mb4;
UPDATE USERS SET NAME = '10본부장', UPDATED_AT = '2026-12-08T00:00:00.000000+00:00'
 WHERE EMP_NO = '1473958' AND NAME IN ('백수아', '조본부장') AND ROLE = '임원' AND POSITION_TITLE = '본부장';
