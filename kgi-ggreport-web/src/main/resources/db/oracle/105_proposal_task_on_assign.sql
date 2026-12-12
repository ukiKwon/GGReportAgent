--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (105) : 작업함 작업 생성 = 제안서 담당자 배정 반영(NEXT 178, 사용자 12-12·12-13)
-- ① 이력 이벤트 코드 WRITE_START_ASSIGN(서버는 이 행이 없어도 이름을 낸다 — PrepMapper.selectLog CASE).
-- ② 채우기: 목표 건, 개설 뒤 끝나기 전 상태에 활성 IT/DS 배정이 있는데 영업 작업이 없으면 영업 작업,
--    활성 IT 배정이 있는데 전산 작업이 없으면 전산 작업(디자이너는 099). 상태 '대기', 담당 비움(첫 쓰기가 선점).
-- 작업 ID = 'task-' || 무작위 32자리 소문자 16진수(37자, SYS_GUID) — 건 번호로 짐작할 수 없다(security B1).
--   서버가 만드는 ID('task-' + 8자리, 13자)와 길이로 구분된다. TASK_ID 칸은 64자.
-- 멱등: NOT EXISTS 라 다시 돌려도 0행(코드 행도 NOT EXISTS). 배포 순서: 서버와 무관. DBA 권한: COMMON_CODE·TASKS INSERT.
-- 되돌리기(이번 105 가 넣은 행 = 길이 37 인 'task-' ID, 그중 손대지 않은 것만 — 쓰인 흔적이 없을 때):
--   DELETE FROM TASKS T WHERE LENGTH(T.TASK_ID) = 37 AND T.TASK_ID LIKE 'task-%' AND T.TEAM IN ('영업', '전산') AND T.STATUS = '대기' AND T.ASSIGNEE IS NULL AND T.PROGRESS_PCT = 0
--      AND NOT EXISTS (SELECT 1 FROM MESSAGES M WHERE M.TASK_ID = T.TASK_ID)
--      AND NOT EXISTS (SELECT 1 FROM DESIGN_ROUND D WHERE D.TASK_ID = T.TASK_ID)
--      AND NOT EXISTS (SELECT 1 FROM DOC_CHECK C WHERE C.TASK_ID = T.TASK_ID);
--   DELETE FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_EVENT' AND CODE = 'WRITE_START_ASSIGN';   (이 코드로 쌓인 이력이 0건일 때만)  COMMIT;
--------------------------------------------------------------------------------
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT)
SELECT 'PREP_EVENT', 'WRITE_START_ASSIGN', '제안서 작성 시작(제안서 담당자 배정 승인)', 53, 1, '2026-12-13T00:00:00+09:00' FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_EVENT' AND CODE = 'WRITE_START_ASSIGN');
INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, PROGRESS_PCT)
SELECT 'task-' || LOWER(RAWTOHEX(SYS_GUID())), P.BID_CASE_ID, '영업', '대기', 0
  FROM BID_PREP P
 WHERE P.STATE_CD IN ('IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING') AND P.ORIGIN_CD = 'GOAL'
   AND EXISTS (SELECT 1 FROM BID_IT_ASSIGNMENT A WHERE A.BID_CASE_ID = P.BID_CASE_ID AND A.ACTIVE_YN = 1 AND A.KIND_CD IN ('IT', 'DS'))
   AND NOT EXISTS (SELECT 1 FROM TASKS T WHERE T.BID_CASE_ID = P.BID_CASE_ID AND T.TEAM = '영업');
INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, PROGRESS_PCT)
SELECT 'task-' || LOWER(RAWTOHEX(SYS_GUID())), P.BID_CASE_ID, '전산', '대기', 0
  FROM BID_PREP P
 WHERE P.STATE_CD IN ('IN_PROGRESS', 'APPROVAL_PENDING', 'WRITABLE', 'WRITING') AND P.ORIGIN_CD = 'GOAL'
   AND EXISTS (SELECT 1 FROM BID_IT_ASSIGNMENT A WHERE A.BID_CASE_ID = P.BID_CASE_ID AND A.ACTIVE_YN = 1 AND A.KIND_CD = 'IT')
   AND NOT EXISTS (SELECT 1 FROM TASKS T WHERE T.BID_CASE_ID = P.BID_CASE_ID AND T.TEAM = '전산');
COMMIT;
