-- 099 디자이너 작업 행 채우기(12-11 시나리오 결함 ②). 정본 db/oracle/099_designer_task_backfill.sql.
-- 디자이너 배정이 반영돼도 TASKS(TEAM='디자이너') 행이 만들어지지 않아 작업함·[제안 준비완료]가 막힌 건을 채운다.
-- 대상: 목표 건(ORIGIN_CD='GOAL'), 개설 뒤 끝나기 전 상태, 활성 디자이너(DS) 배정 있음, 디자이너 작업 없음. 상태 '대기', 담당 비움(첫 쓰기가 선점).
-- 멱등: NOT EXISTS 라 다시 돌려도 0행. 서버 반영(ProposalAssignService.activate)과 같은 조건. 적용 뒤 이 파일을 고치지 않는다(체크섬).
-- 097 은 다른 작업 예약 번호다 — apply-mysql 이 097 을 나중에 적용해도 된다(겹치는 표 없음).
-- 되돌리기(손대지 않은 행만): DELETE FROM TASKS WHERE TASK_ID LIKE 'task-ds-%' AND STATUS = '대기' AND ASSIGNEE IS NULL;
INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, PROGRESS_PCT)
SELECT CONCAT('task-ds-', P.BID_CASE_ID), P.BID_CASE_ID, '디자이너', '대기', 0
  FROM BID_PREP P
 WHERE P.STATE_CD IN ('IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING')
   AND P.ORIGIN_CD = 'GOAL'
   AND CHAR_LENGTH(P.BID_CASE_ID) <= 56
   AND EXISTS (SELECT 1 FROM BID_IT_ASSIGNMENT A
                WHERE A.BID_CASE_ID = P.BID_CASE_ID AND A.ACTIVE_YN = 1 AND A.KIND_CD = 'DS')
   AND NOT EXISTS (SELECT 1 FROM TASKS T WHERE T.BID_CASE_ID = P.BID_CASE_ID AND T.TEAM = '디자이너');
