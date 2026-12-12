--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (100) : 출연금심의위원회(BIZ_COMMITTEE) 금액 = 약정 기간 총액 (사용자 12-11)
-- 무엇: BID_PREP_CMT_ROW 에 AMT_TOTAL 칸을 더하고, 지금 살아 있는 BIZ 세트마다 1~4년 값을 더한 값을 담은 새 개정(CHANGE_CD 'MIGRATE')을 추가한다.
--   옛 개정과 AMT_Y1~AMT_Y4 는 지우지 않는다(옮기기 전 기록). 행 변경·삭제 문장 없음 — 추가 전용 표 규칙(091) 유지.
--   1~4년 중 값이 하나라도 있으면 합계(빈 칸은 0), 모두 비어 있으면 NULL. 이관 안내 문구 없음(사용자 결정).
-- 변환 개정의 작성자는 'SYSTEM / 자료 변환' (실제 인물 이름을 쓰지 않는다). EMP_VERIFIED=0.
-- 멱등하지 않다 — 099 뒤 한 번만. 서버 교체와 함께 적용(서버 정지 후 적용 후 새 서버). 적용 전 확인: SELECT COUNT(*) FROM BID_PREP_CMT_ROW WHERE STEP_CD = 'BIZ_COMMITTEE'
-- DB 권한(DBA): 091 과 같다(SELECT, INSERT). 이 파일을 돌리는 계정은 ALTER 권한이 필요하다.
-- 주의: Oracle 의 DDL(ALTER)은 자동 커밋이다. 파일을 반쯤만 적용한 경우 파일을 다시 실행하지 않는다(ALTER 에서 막히거나 PK 중복).
--   ALTER 성공·INSERT① 실패: INSERT① 부터 손으로. INSERT① 성공·INSERT② 실패: INSERT② 만 손으로(INSERT① 을 다시 돌리면 PK 중복). 끝에 COMMIT.
--   SAVED_AT 은 Times 규약(UTC, 마이크로초 6자리, +00:00)의 고정값(2026-12-11 00:00 KST)이다.
-- 되돌리기(로컬만, 변환 뒤 추가 저장이 없을 때): CHANGE_CD 'MIGRATE' 개정의 ROW 를 먼저, SET 을 다음에 지우고 서버를 되돌린다. 운영은 앞으로만 고친다.
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP_CMT_ROW ADD AMT_TOTAL NUMBER(11,2);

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
