-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (100) : 출연금심의위원회(BIZ_COMMITTEE) 금액 = 약정 기간 총액 (사용자 12-11)
-- 정본이 아니다(정본 db/oracle/100_prep_cmt_total.sql — 규칙·변환 방식·DB 권한은 정본 헤더). 멱등하지 않다 — 099 뒤 한 번만. 적용 뒤 고치지 않는다.
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지). 서버 정지 후 적용 후 새 서버.
-- 주의: MySQL 의 ALTER 는 자동 커밋이다. 파일을 반쯤만 적용한 경우의 복구 — 파일을 다시 실행하지 않는다(ALTER 에서 막히거나 PK 중복).
--   ALTER 성공·INSERT① 실패: INSERT①부터 손으로. INSERT① 성공·INSERT② 실패: INSERT② 만 손으로(INSERT① 을 다시 돌리면 PK 중복).
--   손으로 마무리한 뒤 node tools/db/apply-mysql.mjs --mark-applied 100 으로 적용 기록을 남긴다(AMT_TOTAL 칸이 있는지 검사한다).
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP_CMT_ROW ADD COLUMN AMT_TOTAL DECIMAL(11,2) NULL;

INSERT INTO BID_PREP_CMT_ROW (BID_CASE_ID, STEP_CD, SET_NO, REV_NO, ROW_NO, KIND_TEXT, BASE_RATE, ADD_RATE, NOTE_TEXT, AMT_TOTAL)
SELECT r.BID_CASE_ID, r.STEP_CD, r.SET_NO, r.REV_NO + 1, r.ROW_NO, r.KIND_TEXT, r.BASE_RATE, r.ADD_RATE, r.NOTE_TEXT,
       CASE WHEN r.AMT_Y1 IS NULL AND r.AMT_Y2 IS NULL AND r.AMT_Y3 IS NULL AND r.AMT_Y4 IS NULL THEN NULL
            ELSE COALESCE(r.AMT_Y1, 0) + COALESCE(r.AMT_Y2, 0) + COALESCE(r.AMT_Y3, 0) + COALESCE(r.AMT_Y4, 0) END
  FROM BID_PREP_CMT_ROW r
  JOIN BID_PREP_CMT_SET s ON s.BID_CASE_ID = r.BID_CASE_ID AND s.STEP_CD = r.STEP_CD AND s.SET_NO = r.SET_NO AND s.REV_NO = r.REV_NO
 WHERE s.STEP_CD = 'BIZ_COMMITTEE' AND s.DELETED_YN = 0
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_CMT_SET x WHERE x.BID_CASE_ID = s.BID_CASE_ID AND x.STEP_CD = s.STEP_CD AND x.SET_NO = s.SET_NO AND x.REV_NO > s.REV_NO)
   AND EXISTS (SELECT 1 FROM BID_PREP_CMT_ROW y WHERE y.BID_CASE_ID = s.BID_CASE_ID AND y.STEP_CD = s.STEP_CD AND y.SET_NO = s.SET_NO AND y.REV_NO = s.REV_NO
                  AND y.AMT_TOTAL IS NULL AND (y.AMT_Y1 IS NOT NULL OR y.AMT_Y2 IS NOT NULL OR y.AMT_Y3 IS NOT NULL OR y.AMT_Y4 IS NOT NULL));

INSERT INTO BID_PREP_CMT_SET (BID_CASE_ID, STEP_CD, SET_NO, REV_NO, CHANGE_CD, SET_NAME, DELETED_YN, ROW_CNT,
                              ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT)
SELECT s.BID_CASE_ID, s.STEP_CD, s.SET_NO, s.REV_NO + 1, 'MIGRATE', s.SET_NAME, 0, s.ROW_CNT,
       'SYSTEM', '자료 변환', 0, 'migration', 'sum_total', 0, '2026-12-10T15:00:00.000000+00:00'
  FROM BID_PREP_CMT_SET s
 WHERE s.STEP_CD = 'BIZ_COMMITTEE' AND s.DELETED_YN = 0
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_CMT_SET x WHERE x.BID_CASE_ID = s.BID_CASE_ID AND x.STEP_CD = s.STEP_CD AND x.SET_NO = s.SET_NO AND x.REV_NO > s.REV_NO)
   AND EXISTS (SELECT 1 FROM BID_PREP_CMT_ROW y WHERE y.BID_CASE_ID = s.BID_CASE_ID AND y.STEP_CD = s.STEP_CD AND y.SET_NO = s.SET_NO AND y.REV_NO = s.REV_NO + 1);
COMMIT;
