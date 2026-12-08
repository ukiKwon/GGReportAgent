-- 로컬 MySQL 전용 — '행사 일정 관리' 표본(event_sched_sample_mysql.sql) 삭제. 회사 DB·Oracle에는 쓰지 않는다.
-- 지우는 것: 표본 건(BID_CASE_ID 'sample-evs-NN')의 행, 기존 건에 더한 표본 행(ACTOR_NAME·BUTTON_ID = 'sample_evs'),
--           표본 목표·관심 등록(첫 개정의 BUTTON_ID = 'sample_evs' 인 줄 전체), 표본 건의 체크·첨부 행·제출서류,
--           새로 만든 표본 기관 10곳(남은 입찰 건·목표 기록이 없을 때만).
-- 남는 것: 기존 건에서 표본 행사를 화면으로 다시 저장해 생긴 개정(표식이 없다), 표본 행사로 이미 보낸 쪽지,
--          표본 건에 화면에서 만든 양식·작업(TASKS)·감사 줄 등 아래 목록 밖의 표, 화면에서 올린 첨부의 디스크 파일.
-- 실행: evs_sample.cmd undo (샘플 파일까지 지운다)
SET NAMES utf8mb4;
START TRANSACTION;

-- 표본 목표·관심 등록 — 화면에서 고친 개정까지
DROP TEMPORARY TABLE IF EXISTS EVS_T;
CREATE TEMPORARY TABLE EVS_T DEFAULT CHARSET=utf8mb4 AS
SELECT INSTITUTION_ID, TARGET_NO FROM INST_BID_TARGET WHERE REV_NO = 1 AND BUTTON_ID = 'sample_evs';
DELETE b FROM INST_BID_TARGET b JOIN EVS_T t ON t.INSTITUTION_ID = b.INSTITUTION_ID AND t.TARGET_NO = b.TARGET_NO;
DROP TEMPORARY TABLE EVS_T;

DELETE s FROM BID_PREP_DOC_SRC s JOIN BID_PREP_DOC_IMPORT r ON r.RUN_ID = s.RUN_ID WHERE r.BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_DOC_IMPORT WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_DOC_LINK   WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_DOC_ITEM   WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_ATTACH     WHERE BID_CASE_ID LIKE 'sample-evs-%';

-- 기존 건에 더한 표본 행(표본 건 것도 포함)
DELETE FROM BID_EVENT_SCHED WHERE ACTOR_NAME = 'sample_evs' AND BUTTON_ID = 'sample_evs';
DELETE FROM BID_PREP_PLAN   WHERE ACTOR_NAME = 'sample_evs' AND BUTTON_ID = 'sample_evs';
DELETE FROM BID_PREP_STAGE  WHERE ACTOR_NAME = 'sample_evs' AND BUTTON_ID = 'sample_evs';

-- 표본 건 전체(화면에서 더 저장한 개정 포함)
DELETE FROM BID_EVENT_REMIND WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_EVENT_SCHED  WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_PLAN    WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_STAGE   WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_CHECK   WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_TASK    WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_LOG     WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP_ACT     WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_ASSIGN_LOG   WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_ASSIGNMENT   WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_ASSIGN_CASE  WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_CASE_DEPT    WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_PREP         WHERE BID_CASE_ID LIKE 'sample-evs-%';
DELETE FROM BID_CASES        WHERE BID_CASE_ID LIKE 'sample-evs-%' AND SOURCE_SLUG = 'sample_evs';

DELETE FROM INSTITUTIONS
 WHERE INSTITUTION_ID IN ('sample-evs-cjnue', 'sample-evs-keca', 'sample-evs-samil', 'sample-evs-airobot', 'sample-evs-mirae',
                          'sample-evs-kbuw', 'sample-evs-paekche', 'sample-evs-gjue', 'sample-evs-dongyang', 'sample-evs-tacss')
   AND NOT EXISTS (SELECT 1 FROM BID_CASES c WHERE c.INSTITUTION_ID = INSTITUTIONS.INSTITUTION_ID)
   AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET t WHERE t.INSTITUTION_ID = INSTITUTIONS.INSTITUTION_ID);

COMMIT;

SELECT (SELECT COUNT(*) FROM BID_PREP WHERE BID_CASE_ID LIKE 'sample-evs-%') AS 남은_건,
       (SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BUTTON_ID = 'sample_evs') AS 남은_날짜,
       (SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BUTTON_ID = 'sample_evs') AS 남은_행사_기록,
       (SELECT COUNT(*) FROM INSTITUTIONS WHERE INSTITUTION_ID LIKE 'sample-evs-%') AS 남은_표본_기관,
       (SELECT COUNT(*) FROM INST_BID_TARGET WHERE BUTTON_ID = 'sample_evs') AS 남은_목표_관심,
       (SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID LIKE 'sample-evs-%') AS 남은_첨부;
