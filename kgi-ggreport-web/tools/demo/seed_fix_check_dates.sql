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
-- 대상 한정: 아래 세 건 번호(정확히 일치)만. 건 번호가 다르면 ⓪ 확인 SELECT 가 0행이다 — 그때는 고치지 말고 건 번호부터 확인.
--   도로교통 bc-86737e00(제출 10-20) · 인천교통 bc-6fb53d17(제출 10-27) · 서울교통 bc-b35214de(제출 07-09)
-- 실행 순서: seed_demo_progress.py 를 먼저 끝까지(서울교통 협약 완료까지) 돌린 뒤 이 파일. seed 를 다시 돌려 새 칸이 생기면 이 파일도 다시.
-- 실행: mysql -u <사용자> -p <DB이름> --default-character-set=utf8mb4 < kgi-ggreport-web/tools/demo/seed_fix_check_dates.sql
-- DB 가드: 네 UPDATE 모두 DATABASE() = 'ggreportdb' 일 때만 바꾼다(다른 DB 이름이면 0행, Oracle 은 함수 오류로 멈춤).
-- 되돌리기: 자동 되돌리기는 없다(원래 값이 '오늘'이었다). 필요하면 ⓪ 결과를 저장해 두고 그 값으로 되돌린다.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

-- 목표 날짜 표(세션 임시 표 — 스키마를 바꾸지 않는다). MARK_CD '*' = 그 칸의 모든 값.
-- 단계 순서: 공고 확인 → 금리승인 → 출연금심의 → 이사회 4칸(이사회 개최일) → 서류·제출품의(작성기한~제출일) → PT → 제출 확인(제출일)
--           → (서울교통) 결과발표 선정 → 우선협상 → 협약체결품의 → 협약서 → 사후 관리 → 협약식. 날짜 근거는 inst_pack 일정·seed SUBMIT_PLAN·AFTER_DATES.
DROP TEMPORARY TABLE IF EXISTS FIX_CK_DAY;
CREATE TEMPORARY TABLE FIX_CK_DAY (
    BID_CASE_ID VARCHAR(64) NOT NULL,
    COL_CD      VARCHAR(20) NOT NULL,
    MARK_CD     VARCHAR(20) NOT NULL,
    DAY         VARCHAR(10) NOT NULL,
    PRIMARY KEY (BID_CASE_ID, COL_CD, MARK_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_CK_DAY (BID_CASE_ID, COL_CD, MARK_CD, DAY) VALUES
-- 한국도로교통공단 — 금리 10-14 · 출연금 10-16 · 이사회 10-19 · 작성기한 10-17 · 제출 10-20 (PT 12-24 는 아직이라 PT 칸은 건드리지 않음)
('bc-86737e00', 'NOTICE_CHECK',      '*', '2026-10-02'),
('bc-86737e00', 'FIN_COMMITTEE',     '*', '2026-10-14'),
('bc-86737e00', 'BIZ_COMMITTEE',     '*', '2026-10-16'),
('bc-86737e00', 'BOARD_SECRETARIAT', '*', '2026-10-19'),
('bc-86737e00', 'BOARD_AUDIT',       '*', '2026-10-19'),
('bc-86737e00', 'BOARD_MONITOR',     '*', '2026-10-19'),
('bc-86737e00', 'BOARD_COMPLIANCE',  '*', '2026-10-19'),
('bc-86737e00', 'SUBMIT_DOCS',       '*', '2026-10-19'),
('bc-86737e00', 'SUBMIT_MONITOR',    '*', '2026-10-19'),
('bc-86737e00', 'SUBMIT_PROPERTY',   '*', '2026-10-19'),
('bc-86737e00', 'PROPOSAL_SUBMIT',   '*', '2026-10-20'),
-- 인천교통공사 — 금리 10-07 · 출연금 10-22 · 이사회 10-26 · 작성기한 10-27 · 제출 10-27 · PT 대상 아님
('bc-6fb53d17', 'NOTICE_CHECK',      '*', '2026-10-01'),
('bc-6fb53d17', 'FIN_COMMITTEE',     '*', '2026-10-07'),
('bc-6fb53d17', 'BIZ_COMMITTEE',     '*', '2026-10-22'),
('bc-6fb53d17', 'BOARD_SECRETARIAT', '*', '2026-10-26'),
('bc-6fb53d17', 'BOARD_AUDIT',       '*', '2026-10-26'),
('bc-6fb53d17', 'BOARD_MONITOR',     '*', '2026-10-26'),
('bc-6fb53d17', 'BOARD_COMPLIANCE',  '*', '2026-10-26'),
('bc-6fb53d17', 'SUBMIT_DOCS',       '*', '2026-10-27'),
('bc-6fb53d17', 'SUBMIT_MONITOR',    '*', '2026-10-27'),
('bc-6fb53d17', 'SUBMIT_PROPERTY',   '*', '2026-10-27'),
('bc-6fb53d17', 'PT',                '*', '2026-10-27'),
('bc-6fb53d17', 'PROPOSAL_SUBMIT',   '*', '2026-10-27'),
-- 서울교통공사 — 금리 06-10 · 출연금 06-24 · 이사회 07-08 · 작성기한 07-08 · 제출 07-09 · PT 07-10 · 우선협상 선정 07-15
--               · 협약체결품의 12-09 · 협약서 12-11 · 사후 관리·협약식 12-18 (seed AFTER_DATES 와 같은 값)
('bc-b35214de', 'NOTICE_CHECK',      '*', '2026-06-01'),
('bc-b35214de', 'FIN_COMMITTEE',     '*', '2026-06-10'),
('bc-b35214de', 'BIZ_COMMITTEE',     '*', '2026-06-24'),
('bc-b35214de', 'BOARD_SECRETARIAT', '*', '2026-07-08'),
('bc-b35214de', 'BOARD_AUDIT',       '*', '2026-07-08'),
('bc-b35214de', 'BOARD_MONITOR',     '*', '2026-07-08'),
('bc-b35214de', 'BOARD_COMPLIANCE',  '*', '2026-07-08'),
('bc-b35214de', 'SUBMIT_DOCS',       '*', '2026-07-08'),
('bc-b35214de', 'SUBMIT_MONITOR',    '*', '2026-07-08'),
('bc-b35214de', 'SUBMIT_PROPERTY',   '*', '2026-07-08'),
('bc-b35214de', 'PROPOSAL_SUBMIT',   '*', '2026-07-09'),
('bc-b35214de', 'PT',                '*', '2026-07-10'),
('bc-b35214de', 'RESULT',            '*', '2026-07-15'),
('bc-b35214de', 'PRIORITY_NEGO',     'IN_PROGRESS', '2026-07-15'),
('bc-b35214de', 'PRIORITY_NEGO',     'DONE',        '2026-12-11'),
('bc-b35214de', 'AGREE_LEGAL',       'IN_PROGRESS', '2026-07-15'),
('bc-b35214de', 'AGREE_LEGAL',       'DONE',        '2026-12-11'),
('bc-b35214de', 'CONTRACT_AUDIT',    '*', '2026-12-09'),
('bc-b35214de', 'CONTRACT_MONITOR',  '*', '2026-12-09'),
('bc-b35214de', 'CONTRACT_STRATEGY', '*', '2026-12-09'),
('bc-b35214de', 'CONTRACT_PROPERTY', '*', '2026-12-09'),
('bc-b35214de', 'CONTRACT_LEGAL',    '*', '2026-12-09'),
('bc-b35214de', 'CONTRACT_BRANCH',   '*', '2026-12-09'),
('bc-b35214de', 'ATM',               '*', '2026-12-18'),
('bc-b35214de', 'KB_CARD',           '*', '2026-12-18'),
('bc-b35214de', 'IT_BUILD',          '*', '2026-12-18'),
('bc-b35214de', 'VIP',               '*', '2026-12-18'),
('bc-b35214de', 'RATE_APPROVAL',     '*', '2026-12-18'),
('bc-b35214de', 'CEREMONY',          '*', '2026-12-18');

-- 제출 확인 결재(팀장 사내 확인)의 날짜 = 기관 제출일
DROP TEMPORARY TABLE IF EXISTS FIX_SUB_DAY;
CREATE TEMPORARY TABLE FIX_SUB_DAY (
    BID_CASE_ID VARCHAR(64) NOT NULL,
    DAY         VARCHAR(10) NOT NULL,
    PRIMARY KEY (BID_CASE_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO FIX_SUB_DAY (BID_CASE_ID, DAY) VALUES
('bc-86737e00', '2026-10-20'),
('bc-6fb53d17', '2026-10-27'),
('bc-b35214de', '2026-07-09');

-- ⓪ 대상 확인(실행 전 값) — 세 건이 모두 보여야 한다. 0행이면 건 번호가 다르다: 멈추고 확인.
SELECT p.BID_CASE_ID, p.STATE_CD, i.NAME_KO AS INSTITUTION, p.CONFIRMED_AT, p.OPENED_AT
  FROM BID_PREP p LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID
 WHERE p.BID_CASE_ID IN ('bc-86737e00', 'bc-6fb53d17', 'bc-b35214de');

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
   AND DATABASE() = 'ggreportdb';

-- ② 제출 확인 결재 — 요청일·결정일·단계 처리일의 날짜 부분만(시각 부분 유지)
UPDATE APPROVAL_REQUEST r
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
   SET r.CREATED_AT = CONCAT(s.DAY, SUBSTRING(r.CREATED_AT, 11))
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK' AND LEFT(r.CREATED_AT, 10) > s.DAY AND DATABASE() = 'ggreportdb';

UPDATE APPROVAL_REQUEST r
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
   SET r.DECIDED_AT = CONCAT(s.DAY, SUBSTRING(r.DECIDED_AT, 11))
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK' AND r.DECIDED_AT IS NOT NULL AND LEFT(r.DECIDED_AT, 10) > s.DAY
   AND DATABASE() = 'ggreportdb';

UPDATE APPROVAL_STEP st
  JOIN APPROVAL_REQUEST r ON r.REQ_ID = st.REQ_ID
  JOIN FIX_SUB_DAY s ON r.PAYLOAD LIKE CONCAT('%"bid_case_id":"', s.BID_CASE_ID, '"%')
   SET st.ACTED_AT = CONCAT(s.DAY, SUBSTRING(st.ACTED_AT, 11))
 WHERE r.REQ_TYPE = 'PREP_LEAD_CHECK' AND st.ACTED_AT IS NOT NULL AND LEFT(st.ACTED_AT, 10) > s.DAY
   AND DATABASE() = 'ggreportdb';

-- ③ 확인(실행 뒤 값) — 칸별 현재 행과 날짜. PROPOSAL_SUBMIT 현재 행(DONE)의 MARK_DATE = 화면 '팀장 사내 확인일'.
SELECT c.BID_CASE_ID, c.COL_CD, c.REV_NO, c.MARK_CD, c.MARK_DATE
  FROM BID_PREP_CHECK c
  JOIN (SELECT BID_CASE_ID, COL_CD, MAX(REV_NO) AS REV_NO FROM BID_PREP_CHECK
         WHERE BID_CASE_ID IN ('bc-86737e00', 'bc-6fb53d17', 'bc-b35214de') GROUP BY BID_CASE_ID, COL_CD) t
    ON t.BID_CASE_ID = c.BID_CASE_ID AND t.COL_CD = c.COL_CD AND t.REV_NO = c.REV_NO
 ORDER BY c.BID_CASE_ID, c.MARK_DATE, c.COL_CD;

-- 남은 '오늘 이후' 칸(SUBMIT_DATE 제외) — 비어 있어야 정상(도로교통 PT 처럼 표에 없는 칸이 남으면 여기 보인다)
SELECT c.BID_CASE_ID, c.COL_CD, c.REV_NO, c.MARK_CD, c.MARK_DATE
  FROM BID_PREP_CHECK c
  LEFT JOIN FIX_SUB_DAY s ON s.BID_CASE_ID = c.BID_CASE_ID
 WHERE c.BID_CASE_ID IN ('bc-86737e00', 'bc-6fb53d17', 'bc-b35214de')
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

DROP TEMPORARY TABLE IF EXISTS FIX_CK_DAY;
DROP TEMPORARY TABLE IF EXISTS FIX_SUB_DAY;
