-- -----------------------------------------------------------------------------
-- 12-23 시연 데이터 검증(읽기 전용 SELECT 만 — 표·임시표를 만들지 않고 아무것도 바꾸지 않는다). MySQL 전용(로컬 시연 PC).
-- 언제: seed_demo_progress.py 로 만든 뒤, seed_fix_check_dates.sql 을 돌린 뒤. 몇 번 돌려도 안전.
-- 실행: mysql -u ggreport -p ggreportdb -t --default-character-set=utf8mb4 < kgi-ggreport-web/tools/demo/seed_verify_demo.sql
--       (-t = 표 출력, 비밀번호는 프롬프트에 직접 입력)
-- 대리 G 사번 '1655734' 와 목표 연도 2026, 시연일 '2026-12-23' 은 문장마다 글자 그대로 적었다(세션 변수는 칼럼 정렬 규칙이 달라 오류가 날 수 있어 쓰지 않음).
--   다른 사번·날짜로 보려면 편집기에서 한꺼번에 바꾼다.
-- 근거: planner 보고 handoff/agents/planner/2026-12-22_0013_ad549ea8.md 3절 + 매퍼(BidTargetMapper.selectGoalSetters·selectActiveWatch, PrepMapper.selectWatchList,
--       CaseHistoryMapper, PrepPlanMapper). 화면 판정을 SQL 로 흉내 낸 것이라 화면과 한 건 어긋나면 화면이 맞다 — 화면 값으로 최종 확인.
-- 일치 기준(사용자 12-22 팀 결정 Q1ⓐ): 대리 G 의 2026 목표 ∪ 대리 G 관심(♥) 기관 집합(X) = 제안 준비 현황 '끝난 건 포함' 의 '내 작업' 기관 집합(Y), 양방향 차이 0.
--   · X 의 목표 = 목표를 '설정한 사람'이 대리 G 인 것(설정 REV = 마지막 관심 REV + 1, 그 REV 가 결재 반영이면 요청자 아니면 입력자 — selectGoalSetters 와 같은 판정).
--     같은 팀 다른 계정(이력용)이 설정한 목표는 X 에 들지 않는다.
--   · Y = 2026 에 확정된 건 중 대리 G 가 담당(활성, 끝나 CANCELLED 가 된 건은 배정 이력 포함)이거나 대리 G 가 만든 관심 건.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

-- ⓪ 계정 확인
-- 기대 결과: 1655734 가 STATUS=ACTIVE·ROLE=영업팀·ORG_UNIT_CD=T_SALES_PUBLIC(공공기관팀). 이력용 계정(기본 4826153)도 ACTIVE·같은 ORG_UNIT_CD.
--           1655734 줄이 없으면 시연 앱이 403 '사용할 수 없는 계정' — README '시연PC에 계정이 없으면'.
SELECT u.EMP_NO, u.NAME, u.ROLE, u.POSITION_TITLE, u.STATUS, u.ORG_UNIT_CD
  FROM USERS u
 WHERE u.EMP_NO IN ('1655734', '4826153', '2189346', '5934710', '5640327')
 ORDER BY u.ORG_UNIT_CD, u.EMP_NO;

-- ⓪-2 국민연금 12-09 회의록 '할 일' 값 확인(0.13%p 정정 반영 여부)
-- 기대 결과: 12-09 회의록의 TODO 항목 문구에 '0.13%p'가 있다(0.12 가 남아 있으면 정정 전 값). 줄이 없으면 회의록이 안 올라간 것(inst_pack_load --kinds minutes).
--           ⚠️ inst_pack_load 는 같은 제목+날짜 회의록이 있으면 '건너뜀'이라 재적재해도 값이 갱신되지 않는다 — README 실행 순서 참고(화면에서 항목 문구 수정).
SELECT m.MEETING_DATE AS 회의일, i.KIND_CD AS 종류, i.BODY AS 항목문구,
       CASE WHEN i.BODY LIKE '%0.13%' THEN '정정됨(0.13)' WHEN i.BODY LIKE '%0.12%' THEN '정정 전(0.12)' ELSE '값 없음' END AS 판정
  FROM BOARD_MINUTES m
  JOIN BOARD_MINUTES_ITEM i ON i.MINUTES_ID = m.MINUTES_ID
  JOIN INSTITUTIONS n ON n.INSTITUTION_ID = m.INSTITUTION_ID
 WHERE n.NAME_KO = '국민연금공단' AND m.MEETING_DATE = '2026-12-09' AND i.KIND_CD = 'TODO'
 ORDER BY i.ITEM_NO;

-- ⓐ-1 집합 크기
-- 기대 결과: 두 줄의 기관수가 같다(둘 다 10 이상 — 시연 10곳 + 관심 2~3곳 = 12~13).
SELECT '목표(대리 G 설정)∪관심(♥) 기관 수 X' AS 구분, COUNT(DISTINCT x.INSTITUTION_ID) AS 기관수
  FROM (SELECT t.INSTITUTION_ID
          FROM INST_BID_TARGET t
         WHERE t.ACTION_CD <> 'CANCEL'
           AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID = t.INSTITUTION_ID AND n.TARGET_NO = t.TARGET_NO AND n.REV_NO > t.REV_NO)
           AND ((t.KIND_CD = 'GOAL' AND t.TARGET_YEAR = 2026
                 AND EXISTS (SELECT 1 FROM INST_BID_TARGET s
                               LEFT JOIN INST_BID_TARGET_REQ_ITEM ri ON ri.REQ_ID = s.APPROVAL_REQ_ID AND ri.ITEM_NO = 1
                              WHERE s.INSTITUTION_ID = t.INSTITUTION_ID AND s.TARGET_NO = t.TARGET_NO
                                AND s.REV_NO = 1 + (SELECT COALESCE(MAX(w.REV_NO), 0) FROM INST_BID_TARGET w
                                                     WHERE w.INSTITUTION_ID = t.INSTITUTION_ID AND w.TARGET_NO = t.TARGET_NO AND w.KIND_CD = 'WATCH')
                                AND COALESCE(ri.REQUESTER_EMP_NO, s.EDITOR_EMP_NO) = '1655734'))
             OR (t.KIND_CD = 'WATCH' AND t.WATCH_EMP_NO = '1655734'))) x
UNION ALL
SELECT '현황 내 작업(끝난 건 포함) 기관 수 Y', COUNT(DISTINCT y.INSTITUTION_ID)
  FROM (SELECT p.INSTITUTION_ID
          FROM BID_PREP p
         WHERE LEFT(p.CONFIRMED_AT, 4) = '2026'
           AND ((p.ORIGIN_CD = 'WATCH' AND p.ORIGIN_EMP_NO = '1655734')
                OR EXISTS (SELECT 1 FROM BID_ASSIGNMENT a
                            WHERE a.BID_CASE_ID = p.BID_CASE_ID AND a.EMP_NO = '1655734' AND (a.ACTIVE_YN = 1 OR p.STATE_CD = 'CANCELLED')))) y;

-- ⓐ-2 빠짐 — 목표·관심에는 있는데 현황 '내 작업'에 없는 기관
-- 기대 결과: 0행. 나오면 그 기관의 건이 없거나(관심만 ♥ 하고 준비 건을 안 만든 경우 — seed_demo_progress.py --watch) 담당이 대리 G 가 아니다.
SELECT x.INSTITUTION_ID, i.NAME_KO AS 기관, x.KIND_CD AS 구분
  FROM (SELECT t.INSTITUTION_ID, t.KIND_CD
          FROM INST_BID_TARGET t
         WHERE t.ACTION_CD <> 'CANCEL'
           AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID = t.INSTITUTION_ID AND n.TARGET_NO = t.TARGET_NO AND n.REV_NO > t.REV_NO)
           AND ((t.KIND_CD = 'GOAL' AND t.TARGET_YEAR = 2026
                 AND EXISTS (SELECT 1 FROM INST_BID_TARGET s
                               LEFT JOIN INST_BID_TARGET_REQ_ITEM ri ON ri.REQ_ID = s.APPROVAL_REQ_ID AND ri.ITEM_NO = 1
                              WHERE s.INSTITUTION_ID = t.INSTITUTION_ID AND s.TARGET_NO = t.TARGET_NO
                                AND s.REV_NO = 1 + (SELECT COALESCE(MAX(w.REV_NO), 0) FROM INST_BID_TARGET w
                                                     WHERE w.INSTITUTION_ID = t.INSTITUTION_ID AND w.TARGET_NO = t.TARGET_NO AND w.KIND_CD = 'WATCH')
                                AND COALESCE(ri.REQUESTER_EMP_NO, s.EDITOR_EMP_NO) = '1655734'))
             OR (t.KIND_CD = 'WATCH' AND t.WATCH_EMP_NO = '1655734'))) x
  LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = x.INSTITUTION_ID
 WHERE x.INSTITUTION_ID NOT IN
       (SELECT p.INSTITUTION_ID
          FROM BID_PREP p
         WHERE LEFT(p.CONFIRMED_AT, 4) = '2026'
           AND ((p.ORIGIN_CD = 'WATCH' AND p.ORIGIN_EMP_NO = '1655734')
                OR EXISTS (SELECT 1 FROM BID_ASSIGNMENT a
                            WHERE a.BID_CASE_ID = p.BID_CASE_ID AND a.EMP_NO = '1655734' AND (a.ACTIVE_YN = 1 OR p.STATE_CD = 'CANCELLED'))))
 ORDER BY i.NAME_KO;

-- ⓐ-3 남음 — 현황 '내 작업'에는 있는데 목표·관심에 없는 기관
-- 기대 결과: 0행. 나오면 목표가 취소(CANCEL)됐거나 목표를 대리 G 가 아닌 사람이 설정한 건이다(이력용 계정 건이 대리 G 담당으로 들어갔는지 확인).
SELECT y.INSTITUTION_ID, i.NAME_KO AS 기관, y.ORIGIN_CD AS 출처, y.BID_CASE_ID AS 건
  FROM (SELECT p.INSTITUTION_ID, p.ORIGIN_CD, p.BID_CASE_ID
          FROM BID_PREP p
         WHERE LEFT(p.CONFIRMED_AT, 4) = '2026'
           AND ((p.ORIGIN_CD = 'WATCH' AND p.ORIGIN_EMP_NO = '1655734')
                OR EXISTS (SELECT 1 FROM BID_ASSIGNMENT a
                            WHERE a.BID_CASE_ID = p.BID_CASE_ID AND a.EMP_NO = '1655734' AND (a.ACTIVE_YN = 1 OR p.STATE_CD = 'CANCELLED')))) y
  LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = y.INSTITUTION_ID
 WHERE y.INSTITUTION_ID NOT IN
       (SELECT t.INSTITUTION_ID
          FROM INST_BID_TARGET t
         WHERE t.ACTION_CD <> 'CANCEL'
           AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID = t.INSTITUTION_ID AND n.TARGET_NO = t.TARGET_NO AND n.REV_NO > t.REV_NO)
           AND ((t.KIND_CD = 'GOAL' AND t.TARGET_YEAR = 2026
                 AND EXISTS (SELECT 1 FROM INST_BID_TARGET s
                               LEFT JOIN INST_BID_TARGET_REQ_ITEM ri ON ri.REQ_ID = s.APPROVAL_REQ_ID AND ri.ITEM_NO = 1
                              WHERE s.INSTITUTION_ID = t.INSTITUTION_ID AND s.TARGET_NO = t.TARGET_NO
                                AND s.REV_NO = 1 + (SELECT COALESCE(MAX(w.REV_NO), 0) FROM INST_BID_TARGET w
                                                     WHERE w.INSTITUTION_ID = t.INSTITUTION_ID AND w.TARGET_NO = t.TARGET_NO AND w.KIND_CD = 'WATCH')
                                AND COALESCE(ri.REQUESTER_EMP_NO, s.EDITOR_EMP_NO) = '1655734'))
             OR (t.KIND_CD = 'WATCH' AND t.WATCH_EMP_NO = '1655734')))
 ORDER BY i.NAME_KO;

-- ⓐ-4 참고 — 같은 팀 다른 계정이 설정한 2026 목표(이력용). 대리 G 의 X 에는 안 들어가지만 '목표 기관 설정' 화면이 팀 목표를 함께 보여 주면 거기에는 보인다.
-- 기대 결과: 이력용 기관 수(10 이상). 설정자 사번이 대리 G 가 아니어야 한다.
SELECT COALESCE(ri.REQUESTER_EMP_NO, s.EDITOR_EMP_NO) AS 설정자, COUNT(DISTINCT t.INSTITUTION_ID) AS 목표기관수
  FROM INST_BID_TARGET t
  JOIN INST_BID_TARGET s ON s.INSTITUTION_ID = t.INSTITUTION_ID AND s.TARGET_NO = t.TARGET_NO
  LEFT JOIN INST_BID_TARGET_REQ_ITEM ri ON ri.REQ_ID = s.APPROVAL_REQ_ID AND ri.ITEM_NO = 1
 WHERE t.KIND_CD = 'GOAL' AND t.TARGET_YEAR = 2026 AND t.ACTION_CD <> 'CANCEL'
   AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID = t.INSTITUTION_ID AND n.TARGET_NO = t.TARGET_NO AND n.REV_NO > t.REV_NO)
   AND s.REV_NO = 1 + (SELECT COALESCE(MAX(w.REV_NO), 0) FROM INST_BID_TARGET w
                        WHERE w.INSTITUTION_ID = t.INSTITUTION_ID AND w.TARGET_NO = t.TARGET_NO AND w.KIND_CD = 'WATCH')
 GROUP BY COALESCE(ri.REQUESTER_EMP_NO, s.EDITOR_EMP_NO)
 ORDER BY 목표기관수 DESC;

-- ⓑ-1 이력 화면 대상 건수 — 끝난 목표(GOAL) 건(탈락·협약 완료·중단·협약 무산, CaseHistoryService.endedStatus 와 같은 판정)
-- 기대 결과: 한 줄. 제안_준비이력_건수 ≥ 10, 제안서_작업이력_건수 ≥ 10(작업함 작업이 있었던 끝난 건). 종류가 섞여 있어야 한다(탈락·협약 완료·중단이 모두 1 이상).
--           연도·팀 거르기는 화면이 한다 — 여기 숫자는 전체 연도·전체 팀이며 같은 팀(공공기관팀) 기준은 ⓑ-2 에서 본다.
SELECT COUNT(*) AS 제안_준비이력_건수,
       COUNT(DISTINCT e.INSTITUTION_ID) AS 기관수,
       SUM(CASE WHEN e.HAS_TASK = 1 THEN 1 ELSE 0 END) AS 제안서_작업이력_건수,
       SUM(CASE WHEN e.ENDED = '탈락' THEN 1 ELSE 0 END) AS 탈락,
       SUM(CASE WHEN e.ENDED = '협약 완료' THEN 1 ELSE 0 END) AS 협약완료,
       SUM(CASE WHEN e.ENDED = '중단' THEN 1 ELSE 0 END) AS 중단,
       SUM(CASE WHEN e.ENDED = '협약 무산' THEN 1 ELSE 0 END) AS 협약무산
  FROM (SELECT q.BID_CASE_ID, q.INSTITUTION_ID,
               CASE WHEN q.RESULT_MARK = 'LOST' THEN '탈락'
                    WHEN q.CEREMONY_MARK = 'DONE' OR (q.CEREMONY_MARK = 'NA' AND q.AGREE_MARK = 'DONE') THEN '협약 완료'
                    WHEN q.STATE_CD = 'CANCELLED' AND q.RESULT_MARK = 'WON' THEN '협약 무산'
                    WHEN q.STATE_CD = 'CANCELLED' AND q.OPENED_AT IS NOT NULL THEN '중단'
                    ELSE NULL END AS ENDED,
               EXISTS (SELECT 1 FROM TASKS tk WHERE tk.BID_CASE_ID = q.BID_CASE_ID AND tk.TEAM IN ('영업', '전산', '디자이너')) AS HAS_TASK
          FROM (SELECT p.BID_CASE_ID, p.INSTITUTION_ID, p.STATE_CD, p.OPENED_AT,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'RESULT'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS RESULT_MARK,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'CEREMONY'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS CEREMONY_MARK,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'AGREE_LEGAL'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS AGREE_MARK
                  FROM BID_PREP p
                 WHERE p.ORIGIN_CD = 'GOAL') q) e
 WHERE e.ENDED IS NOT NULL;

-- ⓑ-2 끝난 건 목록 — 누가 담당했는지(대리 G 의 건은 현황 '내 작업'에도 나온다. 이력용 건은 다른 사번이라 이력 화면에만 나와야 한다)
-- 기대 결과: 이력용 계정 건 10행 이상(종류 섞임, 작업함 작업 '있음'), 대리 G 건은 서울교통(협약 완료)·인천(탈락)·미참여 중단 5곳 안팎. 담당 칸이 비면 배정 이력이 없다.
SELECT i.NAME_KO AS 기관, e.BID_CASE_ID AS 건, e.ENDED AS 끝난_종류,
       CASE WHEN e.HAS_TASK = 1 THEN '있음' ELSE '없음' END AS 작업함_작업,
       (SELECT GROUP_CONCAT(a.EMP_NO ORDER BY a.ASSIGNED_AT) FROM BID_ASSIGNMENT a WHERE a.BID_CASE_ID = e.BID_CASE_ID) AS 담당사번,
       LEFT(e.CONFIRMED_AT, 10) AS 확정일
  FROM (SELECT q.BID_CASE_ID, q.INSTITUTION_ID, q.CONFIRMED_AT,
               CASE WHEN q.RESULT_MARK = 'LOST' THEN '탈락'
                    WHEN q.CEREMONY_MARK = 'DONE' OR (q.CEREMONY_MARK = 'NA' AND q.AGREE_MARK = 'DONE') THEN '협약 완료'
                    WHEN q.STATE_CD = 'CANCELLED' AND q.RESULT_MARK = 'WON' THEN '협약 무산'
                    WHEN q.STATE_CD = 'CANCELLED' AND q.OPENED_AT IS NOT NULL THEN '중단'
                    ELSE NULL END AS ENDED,
               EXISTS (SELECT 1 FROM TASKS tk WHERE tk.BID_CASE_ID = q.BID_CASE_ID AND tk.TEAM IN ('영업', '전산', '디자이너')) AS HAS_TASK
          FROM (SELECT p.BID_CASE_ID, p.INSTITUTION_ID, p.STATE_CD, p.OPENED_AT, p.CONFIRMED_AT,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'RESULT'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS RESULT_MARK,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'CEREMONY'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS CEREMONY_MARK,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'AGREE_LEGAL'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS AGREE_MARK
                  FROM BID_PREP p
                 WHERE p.ORIGIN_CD = 'GOAL') q) e
  LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = e.INSTITUTION_ID
 WHERE e.ENDED IS NOT NULL
 ORDER BY e.ENDED, i.NAME_KO;

-- ⓑ-3 끝난 건인데 작업함 작업이 없는 건 — 제안서 작업이력에는 안 나온다(제안 준비이력에만).
-- 기대 결과: 0행이면 모든 끝난 건이 두 이력에 다 나온다. 대리 G 의 미참여 중단 5곳처럼 배정 전에 끝난 건은 여기 나오는 것이 정상(작업이력 10곳+는 이력용 건으로 채움).
SELECT i.NAME_KO AS 기관, e.BID_CASE_ID AS 건, e.ENDED AS 끝난_종류
  FROM (SELECT q.BID_CASE_ID, q.INSTITUTION_ID,
               CASE WHEN q.RESULT_MARK = 'LOST' THEN '탈락'
                    WHEN q.CEREMONY_MARK = 'DONE' OR (q.CEREMONY_MARK = 'NA' AND q.AGREE_MARK = 'DONE') THEN '협약 완료'
                    WHEN q.STATE_CD = 'CANCELLED' AND q.RESULT_MARK = 'WON' THEN '협약 무산'
                    WHEN q.STATE_CD = 'CANCELLED' AND q.OPENED_AT IS NOT NULL THEN '중단'
                    ELSE NULL END AS ENDED
          FROM (SELECT p.BID_CASE_ID, p.INSTITUTION_ID, p.STATE_CD, p.OPENED_AT,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'RESULT'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS RESULT_MARK,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'CEREMONY'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS CEREMONY_MARK,
                       (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'AGREE_LEGAL'
                           AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)) AS AGREE_MARK
                  FROM BID_PREP p
                 WHERE p.ORIGIN_CD = 'GOAL') q) e
  LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = e.INSTITUTION_ID
 WHERE e.ENDED IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM TASKS tk WHERE tk.BID_CASE_ID = e.BID_CASE_ID AND tk.TEAM IN ('영업', '전산', '디자이너'))
 ORDER BY e.ENDED, i.NAME_KO;

-- ⓒ-1 대리 G 건의 단계별 첨부 개수(유효 첨부만) — NOTICE 공고확인 · T3 수익성분석표 · T4 RFP 붙임 · FIN 5단계 금리승인 · BIZ 6단계 출연금심의 · BOARD 7단계 이사회
--     · PROP_APPR 제안서 품의 · PT 발표 · AGREE_DOC 협약 자료
-- 기대 결과: 모든 행의 NOTICE·T3 가 1 이상. 5·6·7단계 칸(FIN_*·BIZ_*·BOARD_*)은 그 단계가 '대상'인 건이면 1 이상(대상 아님 단계는 0 이 정상).
--           PROP_APPR 은 제출까지 간 건만, PT_*·AGREE_DOC 은 PT 대상·협약까지 간 건만 의미가 있다. 건수가 0 인 칸이 시연에서 비어 보일 칸이다.
SELECT i.NAME_KO AS 기관, p.ORIGIN_CD AS 출처, p.STATE_CD AS 상태, p.BID_CASE_ID AS 건,
       SUM(CASE WHEN a.TASK_CD = 'NOTICE'    AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS NOTICE,
       SUM(CASE WHEN a.TASK_CD = 'T3'        AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS T3,
       SUM(CASE WHEN a.TASK_CD = 'T4'        AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS T4,
       SUM(CASE WHEN a.TASK_CD = 'FIN_DOC'   AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS FIN_DOC,
       SUM(CASE WHEN a.TASK_CD = 'FIN_RES'   AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS FIN_RES,
       SUM(CASE WHEN a.TASK_CD = 'BIZ_DOC'   AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS BIZ_DOC,
       SUM(CASE WHEN a.TASK_CD = 'BIZ_RES'   AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS BIZ_RES,
       SUM(CASE WHEN a.TASK_CD = 'BOARD_ADD' AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS BOARD_ADD,
       SUM(CASE WHEN a.TASK_CD = 'BOARD_RES' AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS BOARD_RES,
       SUM(CASE WHEN a.TASK_CD = 'PROP_APPR' AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS PROP_APPR,
       SUM(CASE WHEN a.TASK_CD = 'PT_DOC'    AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS PT_DOC,
       SUM(CASE WHEN a.TASK_CD = 'PT_SCRIPT' AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS PT_SCRIPT,
       SUM(CASE WHEN a.TASK_CD = 'AGREE_DOC' AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS AGREE_DOC
  FROM BID_PREP p
  LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID
  LEFT JOIN BID_PREP_ATTACH a ON a.BID_CASE_ID = p.BID_CASE_ID
 WHERE LEFT(p.CONFIRMED_AT, 4) = '2026'
   AND ((p.ORIGIN_CD = 'WATCH' AND p.ORIGIN_EMP_NO = '1655734')
        OR EXISTS (SELECT 1 FROM BID_ASSIGNMENT g WHERE g.BID_CASE_ID = p.BID_CASE_ID AND g.EMP_NO = '1655734' AND (g.ACTIVE_YN = 1 OR p.STATE_CD = 'CANCELLED')))
 GROUP BY p.BID_CASE_ID, i.NAME_KO, p.ORIGIN_CD, p.STATE_CD
 ORDER BY p.ORIGIN_CD, i.NAME_KO;

-- ⓒ-2 공고확인(NOTICE)·수익성분석표(T3)가 비어 있는 대리 G 건
-- 기대 결과: 0행. 나오면 seed_demo_progress.py --attach-fill (또는 --watch 재실행)으로 채운다.
SELECT i.NAME_KO AS 기관, p.ORIGIN_CD AS 출처, p.BID_CASE_ID AS 건,
       SUM(CASE WHEN a.TASK_CD = 'NOTICE' AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS NOTICE,
       SUM(CASE WHEN a.TASK_CD = 'T3'     AND a.VALID_YN = 1 THEN 1 ELSE 0 END) AS T3
  FROM BID_PREP p
  LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID
  LEFT JOIN BID_PREP_ATTACH a ON a.BID_CASE_ID = p.BID_CASE_ID
 WHERE LEFT(p.CONFIRMED_AT, 4) = '2026'
   AND ((p.ORIGIN_CD = 'WATCH' AND p.ORIGIN_EMP_NO = '1655734')
        OR EXISTS (SELECT 1 FROM BID_ASSIGNMENT g WHERE g.BID_CASE_ID = p.BID_CASE_ID AND g.EMP_NO = '1655734' AND (g.ACTIVE_YN = 1 OR p.STATE_CD = 'CANCELLED')))
 GROUP BY p.BID_CASE_ID, i.NAME_KO, p.ORIGIN_CD
HAVING SUM(CASE WHEN a.TASK_CD = 'NOTICE' AND a.VALID_YN = 1 THEN 1 ELSE 0 END) = 0
    OR SUM(CASE WHEN a.TASK_CD = 'T3'     AND a.VALID_YN = 1 THEN 1 ELSE 0 END) = 0
 ORDER BY p.ORIGIN_CD, i.NAME_KO;

-- ⓓ-1 주요 일정 — 대리 G 목표(GOAL) 건의 행사(금리승인·출연금심의·이사회·제안발표·협약식) 날짜 빈 칸
-- 기대 결과: 그 행사가 해당 건에서 '대상 아님'인 줄만 남는다(PT·협약식 '대상 아님'은 아래에서 이미 뺐다. 금리승인·출연금심의·이사회의 '대상 아님'은 이 SQL 이 거르지 못한다 —
--           화면 '주요 일정'에서 같은 줄이 '대상 아님'으로 보이면 정상, '확인 필요'로 보이면 날짜를 채울 것). 이사회는 이사회 자료의 개최일(BOARD_MATERIAL.MEETING_DATE)도 날짜로 본다.
SELECT i.NAME_KO AS 기관, p.BID_CASE_ID AS 건, s.STEP_CD AS 행사,
       pl.PLAN_DATE AS 계획일, pl.DATE_TBD_YN AS 미정여부
  FROM BID_PREP p
  JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID
  JOIN (SELECT 'FIN_COMMITTEE' AS STEP_CD UNION ALL SELECT 'BIZ_COMMITTEE' UNION ALL SELECT 'BOARD'
        UNION ALL SELECT 'PT' UNION ALL SELECT 'CEREMONY') s
  LEFT JOIN BID_PREP_PLAN pl ON pl.BID_CASE_ID = p.BID_CASE_ID AND pl.STEP_CD = s.STEP_CD
       AND pl.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_PLAN x WHERE x.BID_CASE_ID = p.BID_CASE_ID AND x.STEP_CD = s.STEP_CD)
  LEFT JOIN BOARD_MATERIAL bm ON s.STEP_CD = 'BOARD' AND bm.BID_CASE_ID = p.BID_CASE_ID
       AND bm.MATERIAL_ID = (SELECT MAX(m2.MATERIAL_ID) FROM BOARD_MATERIAL m2 WHERE m2.BID_CASE_ID = p.BID_CASE_ID)
 WHERE p.ORIGIN_CD = 'GOAL' AND LEFT(p.CONFIRMED_AT, 4) = '2026'
   AND EXISTS (SELECT 1 FROM BID_ASSIGNMENT g WHERE g.BID_CASE_ID = p.BID_CASE_ID AND g.EMP_NO = '1655734' AND (g.ACTIVE_YN = 1 OR p.STATE_CD = 'CANCELLED'))
   AND (COALESCE(NULLIF(pl.PLAN_DATE, ''), bm.MEETING_DATE) IS NULL OR pl.DATE_TBD_YN = 1)
   AND NOT (s.STEP_CD IN ('PT', 'CEREMONY') AND
            (SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = s.STEP_CD
                AND k.REV_NO = (SELECT MAX(y.REV_NO) FROM BID_PREP_CHECK y WHERE y.BID_CASE_ID = k.BID_CASE_ID AND y.COL_CD = k.COL_CD)) = 'NA')
 ORDER BY i.NAME_KO, s.STEP_CD;

-- ⓓ-2 시연일(2026-12-23) 이후 행사 — 주요 일정에 '앞으로 있을 일'이 보이는지
-- 기대 결과: 1행 이상(예: 국민연금 이사회 2027-01-07). 0행이면 시연에서 '다가오는 일정'이 비어 보인다 — 날짜가 있어야 할 행사에 --dates 또는 화면에서 날짜를 넣는다.
SELECT i.NAME_KO AS 기관, p.BID_CASE_ID AS 건, s.STEP_CD AS 행사,
       COALESCE(NULLIF(pl.PLAN_DATE, ''), bm.MEETING_DATE) AS 날짜
  FROM BID_PREP p
  JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID
  JOIN (SELECT 'FIN_COMMITTEE' AS STEP_CD UNION ALL SELECT 'BIZ_COMMITTEE' UNION ALL SELECT 'BOARD'
        UNION ALL SELECT 'PT' UNION ALL SELECT 'CEREMONY') s
  LEFT JOIN BID_PREP_PLAN pl ON pl.BID_CASE_ID = p.BID_CASE_ID AND pl.STEP_CD = s.STEP_CD
       AND pl.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_PLAN x WHERE x.BID_CASE_ID = p.BID_CASE_ID AND x.STEP_CD = s.STEP_CD)
  LEFT JOIN BOARD_MATERIAL bm ON s.STEP_CD = 'BOARD' AND bm.BID_CASE_ID = p.BID_CASE_ID
       AND bm.MATERIAL_ID = (SELECT MAX(m2.MATERIAL_ID) FROM BOARD_MATERIAL m2 WHERE m2.BID_CASE_ID = p.BID_CASE_ID)
 WHERE p.ORIGIN_CD = 'GOAL' AND LEFT(p.CONFIRMED_AT, 4) = '2026'
   AND EXISTS (SELECT 1 FROM BID_ASSIGNMENT g WHERE g.BID_CASE_ID = p.BID_CASE_ID AND g.EMP_NO = '1655734' AND (g.ACTIVE_YN = 1 OR p.STATE_CD = 'CANCELLED'))
   AND COALESCE(NULLIF(pl.PLAN_DATE, ''), bm.MEETING_DATE) >= '2026-12-23'
 ORDER BY 날짜, i.NAME_KO;
