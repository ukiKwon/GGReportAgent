-- 조직 개편 켜기 전 점검(운영 이행 런북) — 읽기 전용. 각 줄이 SELECT '<코드>', COUNT(*) 이다.
-- 모두 0 이고 P7_CEO_COUNT 가 1 이어야 ORG_MODE/ENFORCE 를 켠다. 하나라도 어긋나면 켜지 않는다.
-- (로컬 db-local L02 가 같은 조건을 가드로 쓴다 — 이 파일을 고치면 L02 도 맞춘다.)
-- 같은 문장이 db/oracle/ops/org_precheck.sql 에도 있다.
-- 전제: 080·081 적용, 소속(ORG_UNIT_CD) 배치와 org_case_dept_backfill.sql 실행을 끝냈다.

-- P1: ACTIVE 인데 역할이 조직 대상(영업팀·영업팀장·영업부장·디자이너·전산팀·전산팀장·임원)이고 사용 중 단위가 없다
SELECT 'P1_NO_UNIT' AS CODE, COUNT(*) AS CNT FROM USERS u
 WHERE u.STATUS = 'ACTIVE'
   AND u.ROLE IN ('영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장', '임원')
   AND NOT EXISTS (SELECT 1 FROM ORG_UNIT o WHERE o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1);

-- P2: 역할과 단위가 맞지 않는다
--   영업팀·영업팀장 = SALES TEAM / 영업부장 = SALES DEPT / 디자이너 = SALES DEPT·TEAM / 전산팀·전산팀장 = IT DEPT·TEAM
--   임원 = GROUP / 예산팀·예산팀장 = GROUP 이 아님
SELECT 'P2_ROLE_UNIT' AS CODE, COUNT(*) AS CNT FROM USERS u
  JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1
 WHERE u.STATUS = 'ACTIVE'
   AND u.ROLE IN ('영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장', '임원', '예산팀', '예산팀장')
   AND NOT (
        (u.ROLE IN ('영업팀', '영업팀장') AND o.UNIT_LEVEL = 'TEAM' AND o.FUNC_CD = 'SALES')
     OR (u.ROLE = '영업부장' AND o.UNIT_LEVEL = 'DEPT' AND o.FUNC_CD = 'SALES')
     OR (u.ROLE = '디자이너' AND o.FUNC_CD = 'SALES' AND o.UNIT_LEVEL IN ('DEPT', 'TEAM'))
     OR (u.ROLE IN ('전산팀', '전산팀장') AND o.FUNC_CD = 'IT' AND o.UNIT_LEVEL IN ('DEPT', 'TEAM'))
     OR (u.ROLE = '임원' AND o.UNIT_LEVEL = 'GROUP')
     OR (u.ROLE IN ('예산팀', '예산팀장') AND o.UNIT_LEVEL <> 'GROUP'));

-- P3: 영업팀원의 결재자(영업팀장)의 소속 팀이 다르거나 NULL(결재자가 없는 경우 포함)
SELECT 'P3_LINE_OTHER_TEAM' AS CODE, COUNT(*) AS CNT FROM USERS u
  LEFT JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO
 WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '영업팀'
   AND (a.EMP_NO IS NULL OR a.ORG_UNIT_CD IS NULL OR u.ORG_UNIT_CD IS NULL OR a.ORG_UNIT_CD <> u.ORG_UNIT_CD);

-- P3B: 영업팀장의 결재자가 자기 팀의 상위 부서(PARENT_CD) 부장이 아니다
SELECT 'P3B_LEAD_OTHER_DEPT' AS CODE, COUNT(*) AS CNT FROM USERS u
  LEFT JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1
  LEFT JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO
 WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '영업팀장'
   AND (o.UNIT_CD IS NULL OR a.EMP_NO IS NULL OR a.ORG_UNIT_CD IS NULL OR a.ORG_UNIT_CD <> o.PARENT_CD);

-- P4: 끝나지 않은(취소가 아닌) 사전준비 건 중 건의 부서 기록이 없다 → org_case_dept_backfill.sql 3) 로 사람이 판단해 BF_MANUAL
SELECT 'P4_CASE_NO_DEPT' AS CODE, COUNT(*) AS CNT FROM BID_PREP p
 WHERE p.STATE_CD <> 'CANCELLED'
   AND NOT EXISTS (SELECT 1 FROM BID_CASE_DEPT d WHERE d.BID_CASE_ID = p.BID_CASE_ID);

-- P5: ACTIVE 사용자의 결재자가 '임원'(임원은 결재하지 않는다 — 12-03 Q5)
SELECT 'P5_EXEC_APPROVER' AS CODE, COUNT(*) AS CNT FROM USERS u
  JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO
 WHERE u.STATUS = 'ACTIVE' AND a.ROLE = '임원';

-- P6: USER_ORG_SCOPE 의 주인이 '임원·본부장·DEPT_HEAD' 가 아니거나, 범위가 DEPT 단위가 아니다
SELECT 'P6_SCOPE_NOT_EXEC' AS CODE, COUNT(*) AS CNT FROM USER_ORG_SCOPE s
  LEFT JOIN USERS u ON u.EMP_NO = s.EMP_NO
  LEFT JOIN ORG_UNIT o ON o.UNIT_CD = s.UNIT_CD
 WHERE u.EMP_NO IS NULL
    OR NOT (u.ROLE = '임원' AND u.POSITION_TITLE = '본부장' AND u.APPROVAL_GRADE = 'DEPT_HEAD')
    OR o.UNIT_CD IS NULL OR o.UNIT_LEVEL <> 'DEPT';

-- P7: 대표 수(ACTIVE·임원·EXECUTIVE·직위 정확히 '대표') — 1 이어야 한다
SELECT 'P7_CEO_COUNT' AS CODE, COUNT(*) AS CNT FROM USERS u
 WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '임원' AND u.APPROVAL_GRADE = 'EXECUTIVE' AND u.POSITION_TITLE = '대표';
