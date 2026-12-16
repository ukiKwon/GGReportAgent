-- 목표 기관 팀 소관 검사(ggreport.bid-target.team-scope.enabled=true) 켜기 전 점검 — 읽기 전용 SELECT 만. 사용자 12-16. DBA 실행.
-- 규칙: 영업·영업팀장은 USERS.ORG_UNIT_CD 가 아래 5개 팀 중 하나여야 목표 기관을 지정할 수 있다(영업부장은 제한 없음).
--       T_SALES_LOCAL(지자체) · T_SALES_PUBLIC(공공기관·교육청·지방공기업) · T_BIZ_COURT(법원) · T_BIZ_UNIV(대학) · T_BIZ_HOSP(병원)
-- 같은 문장이 db/mysql/ops/goal_team_precheck.sql 에도 있다.

-- G1: 영업·영업팀장 중 소속 팀이 5개 팀 밖(NULL 포함)인 사용자 — 이 목록이 비어야 한다. 남아 있으면 그 사람은 목표 기관을 지정할 수 없다.
SELECT u.EMP_NO, u.ROLE, u.STATUS, u.ORG_UNIT_CD
  FROM USERS u
 WHERE u.ROLE IN ('영업팀', '영업팀장')
   AND (u.ORG_UNIT_CD IS NULL
        OR u.ORG_UNIT_CD NOT IN ('T_SALES_LOCAL', 'T_SALES_PUBLIC', 'T_BIZ_COURT', 'T_BIZ_UNIV', 'T_BIZ_HOSP'))
 ORDER BY u.ROLE, u.EMP_NO;

-- G2: 기관 종류(INSTITUTIONS.TYPE) 값 분포 — 표준 종류(지자체·공공기관·교육청·지방공기업·법원·대학·병원)와
--     접기 표(공기업·대학교·대학병원)에 없는 값은 어느 팀 소관도 아닌 '공용'으로 취급된다. 의도한 값인지 본다.
SELECT i.TYPE, COUNT(*) AS CNT FROM INSTITUTIONS i GROUP BY i.TYPE ORDER BY CNT DESC;
