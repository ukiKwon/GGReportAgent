-- 블록 1: 대상 건 수(근거 날짜 종류별). 읽기 전용 SELECT.
WITH
t AS (SELECT CURDATE() AS today),
lbc AS (  -- BidCaseMapper.selectLatestPerInstitution 과 같음
SELECT * FROM BID_CASES
 WHERE SEQ_NO IN (SELECT MAX(SEQ_NO) FROM BID_CASES GROUP BY INSTITUTION_ID)),
mk AS (   -- 띠 칸 입력 4칸의 현재 값(PrepMapper.selectStageMarks 와 같음)
SELECT k.BID_CASE_ID,
       MAX(CASE WHEN k.COL_CD='PROPOSAL_SUBMIT' THEN k.MARK_CD END) AS m_submit,
       MAX(CASE WHEN k.COL_CD='RESULT'          THEN k.MARK_CD END) AS m_result,
       MAX(CASE WHEN k.COL_CD='CEREMONY'        THEN k.MARK_CD END) AS m_cer,
       MAX(CASE WHEN k.COL_CD='AGREE_LEGAL'     THEN k.MARK_CD END) AS m_agree
  FROM BID_PREP_CHECK k
 WHERE k.COL_CD IN ('PROPOSAL_SUBMIT','RESULT','CEREMONY','AGREE_LEGAL')
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_CHECK n
                    WHERE n.BID_CASE_ID=k.BID_CASE_ID AND n.COL_CD=k.COL_CD AND n.REV_NO>k.REV_NO)
 GROUP BY k.BID_CASE_ID),
goal AS ( -- 살아 있는 목표 행(GOAL, 취소 아님, 목표별 최신 REV)
SELECT b.INSTITUTION_ID, b.BID_CASE_ID, b.TAG_CD, b.BID_SUBJECT_CD
  FROM INST_BID_TARGET b
 WHERE b.KIND_CD='GOAL' AND b.ACTION_CD<>'CANCEL'
   AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n
                    WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO AND n.REV_NO>b.REV_NO)),
rec AS (  -- 기관별 최신 회차의 최신 판정. 열린 회차 + 입찰 없음으로 닫힌 회차만
SELECT r.INSTITUTION_ID, l.STATUS_CD, l.NEXT_CHECK_DATE
  FROM NOTICE_ROUND r
  JOIN NOTICE_ROUND_LOG l ON l.INSTITUTION_ID=r.INSTITUTION_ID AND l.ROUND_SEQ=r.ROUND_SEQ
 WHERE (r.CLOSED_AT IS NULL OR r.CLOSE_REASON_CD='NO_BID')
   AND NOT EXISTS (SELECT 1 FROM NOTICE_ROUND m WHERE m.INSTITUTION_ID=r.INSTITUTION_ID AND m.ROUND_SEQ>r.ROUND_SEQ)
   AND NOT EXISTS (SELECT 1 FROM NOTICE_ROUND_LOG n
                    WHERE n.INSTITUTION_ID=l.INSTITUTION_ID AND n.ROUND_SEQ=l.ROUND_SEQ AND n.REV_NO>l.REV_NO)),
cand AS (
SELECT p.BID_CASE_ID, p.INSTITUTION_ID, p.CONFIRMED_BY,
       i.CONTRACT_END, i.CONTRACT_END_CONFIRMED, i.LAST_BID, i.TERM,
       lb.EXPECTED_DATE AS lb_exp, lb.CONFIRMED_DATE AS lb_conf, lb.BID_CASE_ID AS lb_id,
       (SELECT MIN(g.TAG_CD) FROM goal g WHERE g.BID_CASE_ID=p.BID_CASE_ID) AS tag_case,
       (SELECT COUNT(*) FROM goal g WHERE g.INSTITUTION_ID=p.INSTITUTION_ID AND g.BID_CASE_ID IS NULL
           AND g.BID_SUBJECT_CD='MAIN_BANK') AS loose_n,
       (SELECT MIN(g.TAG_CD) FROM goal g WHERE g.INSTITUTION_ID=p.INSTITUTION_ID AND g.BID_CASE_ID IS NULL
           AND g.BID_SUBJECT_CD='MAIN_BANK') AS loose_tag,
       EXISTS (SELECT 1 FROM rec x, t WHERE x.INSTITUTION_ID=p.INSTITUTION_ID AND
                (x.STATUS_CD IN ('IN_PROGRESS','CLOSED','NO_BID')
                 OR (x.STATUS_CD='DELAYED' AND LEFT(x.NEXT_CHECK_DATE,10) > DATE_FORMAT(t.today,'%Y-%m-%d')))) AS settled
  FROM BID_PREP p
  JOIN INSTITUTIONS i ON i.INSTITUTION_ID=p.INSTITUTION_ID
  LEFT JOIN BID_CASES bc ON bc.BID_CASE_ID=p.BID_CASE_ID
  LEFT JOIN lbc lb ON lb.INSTITUTION_ID=p.INSTITUTION_ID
  LEFT JOIN mk ON mk.BID_CASE_ID=p.BID_CASE_ID
 WHERE p.STATE_CD IN ('CONFIRMED','OPEN_PENDING','IN_PROGRESS','APPROVAL_PENDING','WRITABLE','WRITING')   -- A1
   AND (bc.BID_SUBJECT_CD IS NULL OR bc.BID_SUBJECT_CD='MAIN_BANK')                                       -- A2
   AND COALESCE(mk.m_result,'') NOT IN ('WON','LOST')                                                     -- A1 띠 칸
   AND COALESCE(mk.m_submit,'')<>'DONE'
   AND NOT (COALESCE(mk.m_cer,'')='DONE' OR (COALESCE(mk.m_cer,'')='NA' AND COALESCE(mk.m_agree,'')='DONE'))),
d1 AS (
SELECT c.*,
  STR_TO_DATE(LEFT(c.lb_exp,10),'%Y-%m-%d')      AS exp_bc,
  STR_TO_DATE(LEFT(c.lb_conf,10),'%Y-%m-%d')     AS conf_bc,
  STR_TO_DATE(LEFT(c.CONTRACT_END,10),'%Y-%m-%d') AS ie,
  CASE WHEN c.LAST_BID REGEXP '^[0-9]{4}-[0-9]{2}-[0-9]{2}' AND c.TERM BETWEEN 1 AND 20
       THEN DATE_ADD(STR_TO_DATE(LEFT(c.LAST_BID,10),'%Y-%m-%d'), INTERVAL c.TERM YEAR) END AS cyc
  FROM cand c),
due AS (  -- A4: 화면 effectiveBid 와 같은 순서
SELECT d.*,
  CASE WHEN d.lb_id IS NOT NULL AND d.conf_bc IS NOT NULL THEN NULL
       WHEN d.lb_id IS NOT NULL AND d.exp_bc  IS NOT NULL THEN d.exp_bc
       WHEN d.ie IS NOT NULL THEN CASE WHEN d.CONTRACT_END_CONFIRMED=1 THEN NULL ELSE d.ie END
       ELSE d.cyc END AS due_date,
  CASE WHEN d.lb_id IS NOT NULL AND d.conf_bc IS NOT NULL THEN NULL
       WHEN d.lb_id IS NOT NULL AND d.exp_bc  IS NOT NULL THEN 'bid_case'
       WHEN d.ie IS NOT NULL THEN CASE WHEN d.CONTRACT_END_CONFIRMED=1 THEN NULL ELSE 'institution' END
       WHEN d.cyc IS NOT NULL THEN 'cycle' END AS basis
  FROM d1 d)
SELECT COALESCE(basis,'(합계)') AS date_basis, COUNT(*) AS 대상_건수
FROM due, t
 WHERE due.due_date IS NOT NULL AND due.due_date < t.today                                 -- A5
 AND due.settled = 0                                                                     -- A6
 AND COALESCE(CASE WHEN due.tag_case IS NOT NULL THEN due.tag_case
                   WHEN due.loose_n=1 THEN due.loose_tag END,'') NOT LIKE '%!_PRIVATE' ESCAPE '!'   -- A3
 GROUP BY basis WITH ROLLUP;

