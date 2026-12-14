-- kgi-ggreport-web — MySQL 미러 (114) : 과제 T4(RFP 붙임서류)를 완료 판정에 넣는다 (정본 db/oracle/114_prep_t4_ready.sql). 113 뒤 한 번만(다시 돌려도 결과는 같다).
-- 되돌리기(서버를 먼저 되돌린 뒤): UPDATE PREP_TASK_DEF SET READY_YN = 0 WHERE TASK_CD = 'T4';
SET NAMES utf8mb4;
UPDATE PREP_TASK_DEF SET READY_YN = 1, UPDATED_AT = '2026-12-14T00:00:00+09:00' WHERE TASK_CD = 'T4';
