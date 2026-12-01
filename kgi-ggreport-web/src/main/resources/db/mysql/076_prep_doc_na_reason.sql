-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (076) : 제출서류 '해당 없음' 사유 칸 1개 + COMMON_CODE PREP_DOC_NA_REASON 2행 (정본 db/oracle/076_prep_doc_na_reason.sql — 규칙·배포 순서·되돌리기는 정본 헤더)
-- ⚠️ 정본이 아니다. ⚠️ 멱등하지 않다 — 075 뒤(073 은 다른 작업 예약, 076 과 무관) 한 번만. 적용 뒤 고치지 않는다(체크섬).
-- ⚠️ 적용 전 확인: SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_DOC_NA_REASON';  -- 0
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지 — 적용 기록이 어긋난다)
-- 되돌리기: 서버 먼저. 코드는 ENABLED=0 으로 끈다. 칸 제거는 SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE NA_REASON_CD IS NOT NULL 이 0 일 때만:
--   ALTER TABLE BID_PREP_DOC_ITEM DROP COLUMN NA_REASON_CD;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN NA_REASON_CD VARCHAR(10) NULL;

-- [INSERT 블록 시작 — Oracle 076 과 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_DOC_NA_REASON', '01', '제출 예외', 1, 1, '2026-11-29T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_DOC_NA_REASON', '02', '자료 없음', 2, 1, '2026-11-29T00:00:00+09:00');
COMMIT;
