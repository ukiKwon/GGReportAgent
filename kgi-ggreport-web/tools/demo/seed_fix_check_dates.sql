-- -----------------------------------------------------------------------------
-- 시연 보정(로컬 MySQL 전용, 12-21 사용자 허용) — 대리 G 소관 제출 완료 3건의 '칸 체크 날짜'를 과거 일정으로 당긴다.
-- 마이그레이션이 아니다(db/mysql 밖, apply-mysql 대상 아님). 운영·개발 DB 에서 돌리지 않는다.
--
-- 왜: 서버는 칸 체크(BID_PREP_CHECK.MARK_DATE)를 '저장한 날(KST 오늘)'로만 남긴다(PrepBoardService.save, PrepSubmitLedger.write
--     — 입력 날짜 없음). seed_demo_progress.py 로 오늘(12-21) 만든 칸이 모두 12-21 로 보여, 기관 제출일보다 뒤에 팀장이 확인한 것처럼 보인다.
-- 무엇을:
--   ① BID_PREP_CHECK.MARK_DATE — 건·칸(·값)별 목표 날짜로. '팀장 사내 확인일' = 상세 proposal_submit.approved_on
--      = PROPOSAL_SUBMIT 현재 행(DONE)의 MARK_DATE → 기관 제출일과 같게.
--   ② APPROVAL_REQUEST.CREATED_AT·DECIDED_AT, APPROVAL_STEP.ACTED_AT — 제출 확인 결재(REQ_TYPE PREP_LEAD_CHECK)의 날짜 부분만
--      기관 제출일로(시각 부분은 그대로 — 같은 날 안의 요청 → 승인 순서 유지).
-- 건드리지 않는 것: 감사 표(BID_PREP_ACT·ACCESS_LOG 등)·이력(BID_PREP_LOG)·SAVED_AT(실제 저장 시각)·기관 제출일 칸(SUBMIT_DATE — 이미 제출일)
--   ·작성기한/개최일(BID_PREP_PLAN)·작업함·제출서류 항목 표.
-- 멱등: 날짜를 '앞으로 당기기만' 한다(지금 값이 목표보다 뒤일 때만 UPDATE). 두 번 돌려도 두 번째는 0행.
-- 대상 한정: 건 번호는 적재(seed)할 때마다 새로 생기므로 하드코딩하지 않고 기관 이름(INSTITUTIONS.NAME_KO 정확히 일치)으로 BID_PREP 건을 찾는다.
--   한국도로교통공단(제출 10-20) · 인천교통공사(제출 10-27) · 서울교통공사(제출 07-09). BID_PREP 에는 대리 G 사번 칸이 없어 사번으로는 좁히지 않는다.
--   안전장치: 해석 결과가 정확히 3건(기관별 1건)일 때만 진행 — 기관에 건이 0건·2건 이상이면 ⓪ 첫 줄 '판정'이 '멈춤'이고 모든 UPDATE 는 0행.
-- 실행 순서: seed_demo_progress.py 를 먼저 끝까지(서울교통 협약 완료까지) 돌린 뒤 이 파일. seed 를 다시 돌려 새 칸이 생기면 이 파일도 다시.
-- 실행: mysql -u ggreport -p ggreportdb -t --default-character-set=utf8mb4 < kgi-ggreport-web/tools/demo/seed_fix_check_dates.sql   (-t = 표 출력)
-- DB 가드: 네 UPDATE 모두 DATABASE() = 'ggreportdb' 일 때만 바꾼다(다른 DB 이름이면 0행, Oracle 은 함수 오류로 멈춤).
-- 되돌리기: 자동 되돌리기는 없다(원래 값이 '오늘'이었다). 필요하면 ⓪ 결과를 저장해 두고 그 값으로 되돌린다.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

-- 목표 날짜 표(세션 임시 표 — 스키마를 바꾸지 않는다). MARK_CD '*' = 그 칸의 모든 값.
-- 단계 순서: 공고 확인 → 금리승인 → 출연금심의 → 이사회 4칸(이사회 개최일) → 서류·제출품의(작성기한~제출일) → PT → 제출 확인(제출일)
--           → (서울교통) 결과발표 선정 → 우선협상 → 협약체결품의 → 협약서 → 사후 관리 → 협약식. 날짜 근거는 inst_pack 일정·seed SUBMIT_PLAN·AFTER_DATES.
DROP TEMPORARY TABLE IF EXISTS FIX_CASE;
DROP TEMPORARY TABLE IF EXISTS FIX_RES;
DROP TEMPORARY TABLE IF EXISTS FIX_OK;
DROP TEMPORARY TABLE IF EXISTS FIX_CK_TPL;
DROP TEMPORARY TABLE IF EXISTS FIX_CK_DAY;
DROP TEMPORARY TABLE IF EXISTS FIX_SUB_DAY;

-- 대상 기관 표(기관 이름 NAME_KO 정확히 일치 → 기관 제출일). 건 번호는 적재할 때마다 새로 생기므로 이름으로 찾는다.
CREATE TEMPORARY TABLE FIX_CASE (
    INST_NAME VARCHAR(100) NOT NULL,
    SUB_DAY   VARCHAR(10)  NOT NULL,
    PRIMARY KEY (INST_NAME)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_CASE (INST_NAME, SUB_DAY) VALUES
('한국도로교통공단', '2026-10-20'),
('인천교통공사',     '2026-10-27'),
('서울교통공사',     '2026-07-09');

-- 건 번호 해석(BID_PREP + INSTITUTIONS). BID_PREP 에는 대리 G 사번으로 좁힐 칸이 없다(CONFIRMED_BY 는 팀장 등 다른 사번일 수 있다) — 이름 일치 + 건수 검사로 대신한다.
CREATE TEMPORARY TABLE FIX_RES (
    BID_CASE_ID VARCHAR(64)  NOT NULL,
    INST_NAME   VARCHAR(100) NOT NULL,
    SUB_DAY     VARCHAR(10)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_RES (BID_CASE_ID, INST_NAME, SUB_DAY)
SELECT p.BID_CASE_ID, f.INST_NAME, f.SUB_DAY
  FROM FIX_CASE f
  JOIN INSTITUTIONS i ON i.NAME_KO = f.INST_NAME
  JOIN BID_PREP p ON p.INSTITUTION_ID = i.INSTITUTION_ID;

-- 안전장치: 정확히 3건이고 기관마다 1건일 때만 FIX_OK 에 1행이 생긴다. 아니면 비어 있고 아래 UPDATE 는 모두 0행이다.
-- (FIX_RES 는 한 문장에서 한 번만 참조 — MySQL ERROR 1137 회피)
CREATE TEMPORARY TABLE FIX_OK (
    OK TINYINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_OK (OK)
SELECT 1 FROM FIX_RES HAVING COUNT(*) = 3 AND COUNT(DISTINCT INST_NAME) = 3;

-- 칸 날짜 틀(기관 이름 기준)
CREATE TEMPORARY TABLE FIX_CK_TPL (
    INST_NAME VARCHAR(100) NOT NULL,
    COL_CD    VARCHAR(20)  NOT NULL,
    MARK_CD   VARCHAR(20)  NOT NULL,
    DAY       VARCHAR(10)  NOT NULL,
    PRIMARY KEY (INST_NAME, COL_CD, MARK_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_CK_TPL (INST_NAME, COL_CD, MARK_CD, DAY) VALUES
-- 한국도로교통공단 — 금리 10-14 · 출연금 10-16 · 이사회 10-19 · 작성기한 10-17 · 제출 10-20 · PT 10-22(마감 주 안, 발표 완료)
--               · 선정·우선협상 10-29 · 협약서 11-12 · 협약체결품의 11-16 · 사후 관리 11-20 · 협약식 11-24 (협약 시작 2027-01-13 앞, seed AFTER_DATES 와 같은 값)
('한국도로교통공단', 'NOTICE_CHECK',      '*', '2026-10-02'),
('한국도로교통공단', 'FIN_COMMITTEE',     '*', '2026-10-14'),
('한국도로교통공단', 'BIZ_COMMITTEE',     '*', '2026-10-16'),
('한국도로교통공단', 'BOARD_SECRETARIAT', '*', '2026-10-19'),
('한국도로교통공단', 'BOARD_AUDIT',       '*', '2026-10-19'),
('한국도로교통공단', 'BOARD_MONITOR',     '*', '2026-10-19'),
('한국도로교통공단', 'BOARD_COMPLIANCE',  '*', '2026-10-19'),
('한국도로교통공단', 'SUBMIT_DOCS',       '*', '2026-10-19'),
('한국도로교통공단', 'SUBMIT_MONITOR',    '*', '2026-10-19'),
('한국도로교통공단', 'SUBMIT_PROPERTY',   '*', '2026-10-19'),
('한국도로교통공단', 'PROPOSAL_SUBMIT',   '*', '2026-10-20'),
('한국도로교통공단', 'PT',                '*', '2026-10-22'),
('한국도로교통공단', 'RESULT',            '*', '2026-10-29'),
('한국도로교통공단', 'PRIORITY_NEGO',     'IN_PROGRESS', '2026-10-29'),
('한국도로교통공단', 'PRIORITY_NEGO',     'DONE',        '2026-10-29'),
('한국도로교통공단', 'AGREE_LEGAL',       'IN_PROGRESS', '2026-10-29'),
('한국도로교통공단', 'AGREE_LEGAL',       'DONE',        '2026-11-12'),
('한국도로교통공단', 'CONTRACT_AUDIT',    '*', '2026-11-16'),
('한국도로교통공단', 'CONTRACT_MONITOR',  '*', '2026-11-16'),
('한국도로교통공단', 'CONTRACT_STRATEGY', '*', '2026-11-16'),
('한국도로교통공단', 'CONTRACT_PROPERTY', '*', '2026-11-16'),
('한국도로교통공단', 'CONTRACT_LEGAL',    '*', '2026-11-16'),
('한국도로교통공단', 'CONTRACT_BRANCH',   '*', '2026-11-16'),
('한국도로교통공단', 'ATM',               '*', '2026-11-20'),
('한국도로교통공단', 'KB_CARD',           '*', '2026-11-20'),
('한국도로교통공단', 'IT_BUILD',          '*', '2026-11-20'),
('한국도로교통공단', 'VIP',               '*', '2026-11-20'),
('한국도로교통공단', 'RATE_APPROVAL',     '*', '2026-11-20'),
('한국도로교통공단', 'CEREMONY',          '*', '2026-11-24'),
-- 인천교통공사 — 금리 10-07 · 출연금 10-22 · 이사회 10-26 · 작성기한 10-27 · 제출 10-27 · PT 대상 아님
('인천교통공사', 'NOTICE_CHECK',      '*', '2026-10-01'),
('인천교통공사', 'FIN_COMMITTEE',     '*', '2026-10-07'),
('인천교통공사', 'BIZ_COMMITTEE',     '*', '2026-10-22'),
('인천교통공사', 'BOARD_SECRETARIAT', '*', '2026-10-26'),
('인천교통공사', 'BOARD_AUDIT',       '*', '2026-10-26'),
('인천교통공사', 'BOARD_MONITOR',     '*', '2026-10-26'),
('인천교통공사', 'BOARD_COMPLIANCE',  '*', '2026-10-26'),
('인천교통공사', 'SUBMIT_DOCS',       '*', '2026-10-27'),
('인천교통공사', 'SUBMIT_MONITOR',    '*', '2026-10-27'),
('인천교통공사', 'SUBMIT_PROPERTY',   '*', '2026-10-27'),
('인천교통공사', 'PT',                '*', '2026-10-27'),
('인천교통공사', 'PROPOSAL_SUBMIT',   '*', '2026-10-27'),
-- 서울교통공사 — 금리 06-10 · 출연금 06-24 · 이사회 07-08 · 작성기한 07-08 · 제출 07-09 · PT 07-10 · 우선협상 선정 07-15
--               · 협약체결품의 12-09 · 협약서 12-11 · 사후 관리·협약식 12-18 (seed AFTER_DATES 와 같은 값)
('서울교통공사', 'NOTICE_CHECK',      '*', '2026-06-01'),
('서울교통공사', 'FIN_COMMITTEE',     '*', '2026-06-10'),
('서울교통공사', 'BIZ_COMMITTEE',     '*', '2026-06-24'),
('서울교통공사', 'BOARD_SECRETARIAT', '*', '2026-07-08'),
('서울교통공사', 'BOARD_AUDIT',       '*', '2026-07-08'),
('서울교통공사', 'BOARD_MONITOR',     '*', '2026-07-08'),
('서울교통공사', 'BOARD_COMPLIANCE',  '*', '2026-07-08'),
('서울교통공사', 'SUBMIT_DOCS',       '*', '2026-07-08'),
('서울교통공사', 'SUBMIT_MONITOR',    '*', '2026-07-08'),
('서울교통공사', 'SUBMIT_PROPERTY',   '*', '2026-07-08'),
('서울교통공사', 'PROPOSAL_SUBMIT',   '*', '2026-07-09'),
('서울교통공사', 'PT',                '*', '2026-07-10'),
('서울교통공사', 'RESULT',            '*', '2026-07-15'),
('서울교통공사', 'PRIORITY_NEGO',     'IN_PROGRESS', '2026-07-15'),
('서울교통공사', 'PRIORITY_NEGO',     'DONE',        '2026-12-11'),
('서울교통공사', 'AGREE_LEGAL',       'IN_PROGRESS', '2026-07-15'),
('서울교통공사', 'AGREE_LEGAL',       'DONE',        '2026-12-11'),
('서울교통공사', 'CONTRACT_AUDIT',    '*', '2026-12-09'),
('서울교통공사', 'CONTRACT_MONITOR',  '*', '2026-12-09'),
('서울교통공사', 'CONTRACT_STRATEGY', '*', '2026-12-09'),
('서울교통공사', 'CONTRACT_PROPERTY', '*', '2026-12-09'),
('서울교통공사', 'CONTRACT_LEGAL',    '*', '2026-12-09'),
('서울교통공사', 'CONTRACT_BRANCH',   '*', '2026-12-09'),
('서울교통공사', 'ATM',               '*', '2026-12-18'),
('서울교통공사', 'KB_CARD',           '*', '2026-12-18'),
('서울교통공사', 'IT_BUILD',          '*', '2026-12-18'),
('서울교통공사', 'VIP',               '*', '2026-12-18'),
('서울교통공사', 'RATE_APPROVAL',     '*', '2026-12-18'),
('서울교통공사', 'CEREMONY',          '*', '2026-12-18');

-- 해석된 건 번호로 채운 실제 대상 표 — FIX_OK 가 비어 있으면(멈춤) 이 두 표도 비어 있다.
CREATE TEMPORARY TABLE FIX_CK_DAY (
    BID_CASE_ID VARCHAR(64) NOT NULL,
    COL_CD      VARCHAR(20) NOT NULL,
    MARK_CD     VARCHAR(20) NOT NULL,
    DAY         VARCHAR(10) NOT NULL,
    PRIMARY KEY (BID_CASE_ID, COL_CD, MARK_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_CK_DAY (BID_CASE_ID, COL_CD, MARK_CD, DAY)
SELECT r.BID_CASE_ID, t.COL_CD, t.MARK_CD, t.DAY
  FROM FIX_CK_TPL t
  JOIN FIX_RES r ON r.INST_NAME = t.INST_NAME
  JOIN FIX_OK o ON o.OK = 1;

-- 제출 확인 결재(팀장 사내 확인)의 날짜 = 기관 제출일
CREATE TEMPORARY TABLE FIX_SUB_DAY (
    BID_CASE_ID VARCHAR(64) NOT NULL,
    DAY         VARCHAR(10) NOT NULL,
    PRIMARY KEY (BID_CASE_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_SUB_DAY (BID_CASE_ID, DAY)
SELECT r.BID_CASE_ID, r.SUB_DAY
  FROM FIX_RES r
  JOIN FIX_OK o ON o.OK = 1;

-- ⓪ 대상 확인(실행 전 값) — 첫 줄 '판정'이 '진행'이어야 한다. '멈춤'이면 기관별 건이 정확히 1건씩 3건이 아니다: 아래 UPDATE 는 모두 0행. 건 상태부터 확인.
SELECT '판정' AS 구분,
       CASE WHEN (SELECT COUNT(*) FROM FIX_OK) = 1 THEN '진행' ELSE '멈춤' END AS 값,
       (SELECT COUNT(*) FROM FIX_RES) AS 해석된_건수,
       '정확히 3건·기관별 1건이어야 진행' AS 설명;

SELECT f.INST_NAME AS INSTITUTION,
       (SELECT COUNT(*) FROM BID_PREP p JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID WHERE i.NAME_KO = f.INST_NAME) AS CASE_CNT,
       (SELECT GROUP_CONCAT(p.BID_CASE_ID) FROM BID_PREP p JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID WHERE i.NAME_KO = f.INST_NAME) AS CASE_IDS,
       f.SUB_DAY
  FROM FIX_CASE f
 ORDER BY f.INST_NAME;

SELECT p.BID_CASE_ID, p.STATE_CD, r.INST_NAME AS INSTITUTION, p.CONFIRMED_BY, p.CONFIRMED_AT, p.OPENED_AT
  FROM BID_PREP p JOIN FIX_RES r ON r.BID_CASE_ID = p.BID_CASE_ID;

SELECT c.BID_CASE_ID, c.COL_CD, c.REV_NO, c.MARK_CD, c.MARK_DATE AS NOW_DATE, m.DAY AS NEW_DATE
  FROM BID_PREP_CHECK c
  JOIN FIX_CK_DAY m ON m.BID_CASE_ID = c.BID_CASE_ID AND m.COL_CD = c.COL_CD AND (m.MARK_CD = '*' OR m.MARK_CD = c.MARK_CD)
 WHERE c.MARK_DATE > m.DAY
 ORDER BY c.BID_CASE_ID, c.COL_CD, c.REV_NO;

SELECT r.REQ_ID, s.BID_CASE_ID, r.STATUS, r.CREATED_AT, r.DECIDED_AT, s.DAY AS NEW_DATE
  FROM APPROVAL_REQUEST r
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK'
 ORDER BY r.REQ_ID;

-- ① 칸 체크 날짜(앞으로 당기기만)
UPDATE BID_PREP_CHECK c
  JOIN FIX_CK_DAY m ON m.BID_CASE_ID = c.BID_CASE_ID AND m.COL_CD = c.COL_CD AND (m.MARK_CD = '*' OR m.MARK_CD = c.MARK_CD)
   SET c.MARK_DATE = m.DAY
 WHERE c.MARK_DATE > m.DAY
   AND EXISTS (SELECT 1 FROM FIX_OK)
   AND DATABASE() = 'ggreportdb';

-- ② 제출 확인 결재 — 요청일·결정일·단계 처리일의 날짜 부분만(시각 부분 유지)
UPDATE APPROVAL_REQUEST r
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
   SET r.CREATED_AT = CONCAT(s.DAY, SUBSTRING(r.CREATED_AT, 11))
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK' AND LEFT(r.CREATED_AT, 10) > s.DAY
   AND EXISTS (SELECT 1 FROM FIX_OK)
   AND DATABASE() = 'ggreportdb';

UPDATE APPROVAL_REQUEST r
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
   SET r.DECIDED_AT = CONCAT(s.DAY, SUBSTRING(r.DECIDED_AT, 11))
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK' AND r.DECIDED_AT IS NOT NULL AND LEFT(r.DECIDED_AT, 10) > s.DAY
   AND EXISTS (SELECT 1 FROM FIX_OK)
   AND DATABASE() = 'ggreportdb';

UPDATE APPROVAL_STEP st
  JOIN APPROVAL_REQUEST r ON r.REQ_ID = st.REQ_ID
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
   SET st.ACTED_AT = CONCAT(s.DAY, SUBSTRING(st.ACTED_AT, 11))
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK' AND st.ACTED_AT IS NOT NULL AND LEFT(st.ACTED_AT, 10) > s.DAY
   AND EXISTS (SELECT 1 FROM FIX_OK)
   AND DATABASE() = 'ggreportdb';

-- ③ 확인(실행 뒤 값) — 칸별 현재 행과 날짜. PROPOSAL_SUBMIT 현재 행(DONE)의 MARK_DATE = 화면 '팀장 사내 확인일'.
SELECT c.BID_CASE_ID, c.COL_CD, c.REV_NO, c.MARK_CD, c.MARK_DATE
  FROM BID_PREP_CHECK c
  JOIN (SELECT BID_CASE_ID, COL_CD, MAX(REV_NO) AS REV_NO FROM BID_PREP_CHECK
         WHERE BID_CASE_ID IN (SELECT BID_CASE_ID FROM FIX_RES) GROUP BY BID_CASE_ID, COL_CD) t
    ON t.BID_CASE_ID = c.BID_CASE_ID AND t.COL_CD = c.COL_CD AND t.REV_NO = c.REV_NO
 ORDER BY c.BID_CASE_ID, c.MARK_DATE, c.COL_CD;

-- 남은 '오늘 이후' 칸(SUBMIT_DATE 제외) — 비어 있어야 정상(도로교통 PT 처럼 표에 없는 칸이 남으면 여기 보인다)
SELECT c.BID_CASE_ID, c.COL_CD, c.REV_NO, c.MARK_CD, c.MARK_DATE
  FROM BID_PREP_CHECK c
 WHERE c.BID_CASE_ID IN (SELECT BID_CASE_ID FROM FIX_RES)
   AND c.COL_CD <> 'SUBMIT_DATE'
   AND c.MARK_DATE > '2026-12-18'
 ORDER BY c.BID_CASE_ID, c.COL_CD, c.REV_NO;

SELECT r.REQ_ID, s.BID_CASE_ID, r.STATUS, r.CREATED_AT, r.DECIDED_AT,
       (SELECT GROUP_CONCAT(CONCAT(st.STEP_NO, ':', st.STATUS, '@', IFNULL(st.ACTED_AT, '-')) ORDER BY st.STEP_NO)
          FROM APPROVAL_STEP st WHERE st.REQ_ID = r.REQ_ID) AS STEPS
  FROM APPROVAL_REQUEST r
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK'
 ORDER BY r.REQ_ID;

DROP TEMPORARY TABLE IF EXISTS FIX_CASE;
DROP TEMPORARY TABLE IF EXISTS FIX_RES;
DROP TEMPORARY TABLE IF EXISTS FIX_OK;
DROP TEMPORARY TABLE IF EXISTS FIX_CK_TPL;
DROP TEMPORARY TABLE IF EXISTS FIX_CK_DAY;
DROP TEMPORARY TABLE IF EXISTS FIX_SUB_DAY;
