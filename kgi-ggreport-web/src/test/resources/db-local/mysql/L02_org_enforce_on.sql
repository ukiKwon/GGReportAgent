-- ⛔ 운영 금지 — 로컬·시험 DB 전용. 조직표 범위 스위치(ORG_MODE/ENFORCE)를 켠다. L01 뒤, ops/org_case_dept_backfill.sql 뒤.
-- 운영은 이 파일을 쓰지 않는다 — 운영 런북의 점검(ops/org_precheck.sql) 통과 뒤 DBA 가 켠다.
-- 가드(첫 문장): L01 미적용이거나, 점검 P1~P6 중 하나라도 0 이 아니거나, P7(대표 수)이 1 이 아니면
--   024 의 기존 행과 같은 키를 넣어 중복 키 오류로 멈춘다. mysql 클라이언트는 --force 없이, --default-character-set=utf8mb4 로.
-- 가드 조건은 ops/org_precheck.sql 과 같다 — 거기를 고치면 여기도 맞춘다. 같은 문장이 db-local/oracle/L02_org_enforce_on.sql 에도 있다.
SET NAMES utf8mb4;
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT)
SELECT 'PREP_STATE', 'CONFIRMED', 'SEED-LOCAL GUARD', 0, 0, 'GUARD' FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM USERS WHERE EMP_NO = '1290574')
    OR EXISTS (SELECT 1 FROM USERS u WHERE u.STATUS = 'ACTIVE'
         AND u.ROLE IN ('영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장', '임원')
         AND NOT EXISTS (SELECT 1 FROM ORG_UNIT o WHERE o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1))
    OR EXISTS (SELECT 1 FROM USERS u JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1
         WHERE u.STATUS = 'ACTIVE'
           AND u.ROLE IN ('영업팀', '영업팀장', '영업부장', '디자이너', '전산팀', '전산팀장', '임원', '예산팀', '예산팀장')
           AND NOT (
                (u.ROLE IN ('영업팀', '영업팀장') AND o.UNIT_LEVEL = 'TEAM' AND o.FUNC_CD = 'SALES')
             OR (u.ROLE = '영업부장' AND o.UNIT_LEVEL = 'DEPT' AND o.FUNC_CD = 'SALES')
             OR (u.ROLE = '디자이너' AND o.FUNC_CD = 'SALES' AND o.UNIT_LEVEL IN ('DEPT', 'TEAM'))
             OR (u.ROLE IN ('전산팀', '전산팀장') AND o.FUNC_CD = 'IT' AND o.UNIT_LEVEL IN ('DEPT', 'TEAM'))
             OR (u.ROLE = '임원' AND o.UNIT_LEVEL = 'GROUP')
             OR (u.ROLE IN ('예산팀', '예산팀장') AND o.UNIT_LEVEL <> 'GROUP')))
    OR EXISTS (SELECT 1 FROM USERS u LEFT JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO
         WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '영업팀'
           AND (a.EMP_NO IS NULL OR a.ORG_UNIT_CD IS NULL OR u.ORG_UNIT_CD IS NULL OR a.ORG_UNIT_CD <> u.ORG_UNIT_CD))
    OR EXISTS (SELECT 1 FROM USERS u LEFT JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.ENABLED = 1
         LEFT JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO
         WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '영업팀장'
           AND (o.UNIT_CD IS NULL OR a.EMP_NO IS NULL OR a.ORG_UNIT_CD IS NULL OR a.ORG_UNIT_CD <> o.PARENT_CD))
    OR EXISTS (SELECT 1 FROM BID_PREP p WHERE p.STATE_CD <> 'CANCELLED'
         AND NOT EXISTS (SELECT 1 FROM BID_CASE_DEPT d WHERE d.BID_CASE_ID = p.BID_CASE_ID))
    OR EXISTS (SELECT 1 FROM USERS u JOIN USERS a ON a.EMP_NO = u.APPROVER_EMP_NO
         WHERE u.STATUS = 'ACTIVE' AND a.ROLE = '임원')
    OR EXISTS (SELECT 1 FROM USER_ORG_SCOPE s LEFT JOIN USERS u ON u.EMP_NO = s.EMP_NO LEFT JOIN ORG_UNIT o ON o.UNIT_CD = s.UNIT_CD
         WHERE u.EMP_NO IS NULL
            OR NOT (u.ROLE = '임원' AND u.POSITION_TITLE = '본부장' AND u.APPROVAL_GRADE = 'DEPT_HEAD')
            OR o.UNIT_CD IS NULL OR o.UNIT_LEVEL <> 'DEPT')
    OR (SELECT COUNT(*) FROM USERS u WHERE u.STATUS = 'ACTIVE' AND u.ROLE = '임원' AND u.APPROVAL_GRADE = 'EXECUTIVE' AND u.POSITION_TITLE = '대표') <> 1;

UPDATE COMMON_CODE SET ENABLED = 1, UPDATED_AT = '2026-12-03T00:00:00+09:00' WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE';
-- 되돌리기: L09_org_enforce_off.sql
