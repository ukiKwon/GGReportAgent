--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (099) : 디자이너 작업 행 채우기(12-11 시나리오 결함 ②)
-- 디자이너 배정이 반영돼도 TASKS(TEAM='디자이너') 행이 만들어지지 않아 작업함·[제안 준비완료]가 막힌 건을 채운다.
-- 대상: 목표 건, 개설 뒤 끝나기 전 상태(IN_PROGRESS·APPROVAL_PENDING·WRITABLE·WRITING), 활성 DS 배정 있음, 디자이너 작업 없음.
-- 상태 '대기', 담당 비움(첫 쓰기가 선점). 작업 ID = 'task-ds-' || 건 번호(난수 함수 없이 두 DB 같은 값, UK 로 건당 1행).
-- 멱등: NOT EXISTS 라 다시 돌려도 0행. 배포 순서: 서버와 무관(서버 먼저여도 됨). DBA 권한: TASKS INSERT.
-- 되돌리기(손대지 않은 행만): DELETE FROM TASKS WHERE TASK_ID LIKE 'task-ds-%' AND STATUS = '대기' AND ASSIGNEE IS NULL; COMMIT;
--------------------------------------------------------------------------------
INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, PROGRESS_PCT)
SELECT 'task-ds-' || P.BID_CASE_ID, P.BID_CASE_ID, '디자이너', '대기', 0
  FROM BID_PREP P
 WHERE P.STATE_CD IN ('IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING')
   AND P.ORIGIN_CD = 'GOAL'
   AND LENGTH(P.BID_CASE_ID) <= 56
   AND EXISTS (SELECT 1 FROM BID_IT_ASSIGNMENT A
                WHERE A.BID_CASE_ID = P.BID_CASE_ID AND A.ACTIVE_YN = 1 AND A.KIND_CD = 'DS')
   AND NOT EXISTS (SELECT 1 FROM TASKS T WHERE T.BID_CASE_ID = P.BID_CASE_ID AND T.TEAM = '디자이너');
COMMIT;
