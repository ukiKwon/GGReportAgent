-- 조직 개편 — 기존 건의 부서(BID_CASE_DEPT) 백필(운영 이행 런북, Q6). 멱등하다(이미 기록된 건은 건드리지 않는다).
-- 같은 문장이 db/oracle/ops/org_case_dept_backfill.sql 에도 있다. 080·081·소속(ORG_UNIT_CD) 배치 뒤, org_precheck.sql 전에 한 번 이상.
-- '<실행시각>' 은 실행 때 ISO 시각 문자열('2026-12-03T10:00:00+09:00' 꼴)로 바꾼다. 건의 부서는 이 뒤 확정자가 부서를 옮겨도 바뀌지 않는다.
SET NAMES utf8mb4;

-- 1) 확정자의 현재 영업 부서(TEAM 이면 상위 부서, DEPT 면 자기)
INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT)
SELECT p.BID_CASE_ID, CASE WHEN o.UNIT_LEVEL = 'TEAM' THEN o.PARENT_CD ELSE o.UNIT_CD END, 'BF_CONFIRMER', NULL, '<실행시각>'
  FROM BID_PREP p
  JOIN USERS u ON u.EMP_NO = p.CONFIRMED_BY
  JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1 AND o.FUNC_CD = 'SALES' AND o.UNIT_LEVEL IN ('TEAM', 'DEPT')
 WHERE NOT EXISTS (SELECT 1 FROM BID_CASE_DEPT d WHERE d.BID_CASE_ID = p.BID_CASE_ID);

-- 2) 확정자로 못 정한 건(사전준비 없는 옛 직접 배정 건 포함) — 가장 먼저 배정된 사람의 영업 부서
--    근사다: BID_ASSIGNMENT PK 를 다시 쓰면 ASSIGNED_AT 이 갱신되기 때문. 결과는 P4 점검과 사람이 확인한다.
INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT)
SELECT a.BID_CASE_ID, MIN(CASE WHEN o.UNIT_LEVEL = 'TEAM' THEN o.PARENT_CD ELSE o.UNIT_CD END), 'BF_ASSIGNEE', NULL, '<실행시각>'
  FROM BID_ASSIGNMENT a
  JOIN USERS u ON u.EMP_NO = a.EMP_NO
  JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1 AND o.FUNC_CD = 'SALES' AND o.UNIT_LEVEL IN ('TEAM', 'DEPT')
 WHERE a.ASSIGNED_AT = (SELECT MIN(a2.ASSIGNED_AT) FROM BID_ASSIGNMENT a2 WHERE a2.BID_CASE_ID = a.BID_CASE_ID)
   AND NOT EXISTS (SELECT 1 FROM BID_CASE_DEPT d WHERE d.BID_CASE_ID = a.BID_CASE_ID)
 GROUP BY a.BID_CASE_ID;

-- 3) 그래도 남은 건(org_precheck.sql 의 P4)은 사람이 판단해 BASIS_CD='BF_MANUAL' 로 직접 넣는다. 예:
--    INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) VALUES ('<건ID>', 'D_INST_SALES', 'BF_MANUAL', NULL, '<실행시각>');
