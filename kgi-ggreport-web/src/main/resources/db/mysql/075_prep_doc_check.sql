-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (075) : 제출서류 '준비됨' 체크 칸 4개 + PREP_EVENT 2개 (정본 db/oracle/075_prep_doc_check.sql — 규칙·배포 순서·되돌리기는 정본 헤더)
-- ⚠️ 정본이 아니다. ⚠️ 멱등하지 않다 — 074 뒤(073 은 다른 작업 예약, 075 와 무관) 한 번만. 적용 뒤 고치지 않는다(체크섬).
-- ⚠️ 적용 전 확인: SELECT MAX(SORT_NO) FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_EVENT';  -- 28
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지 — 적용 기록이 어긋난다)
-- 되돌리기: 서버 먼저. 코드는 ENABLED=0 으로 끈다. 칸 제거는 SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE CHECKED_YN <> 0 이 0 일 때만:
--   ALTER TABLE BID_PREP_DOC_ITEM DROP COLUMN CHECKED_VERIFIED, DROP COLUMN CHECKED_AT, DROP COLUMN CHECKED_BY, DROP COLUMN CHECKED_YN;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN CHECKED_YN TINYINT NOT NULL DEFAULT 0;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN CHECKED_BY VARCHAR(7) NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN CHECKED_AT VARCHAR(40) NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN CHECKED_VERIFIED TINYINT NOT NULL DEFAULT 0;

-- [INSERT 블록 시작 — Oracle 075 와 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_CHECK', '제출서류 준비 체크', 29, 1, '2026-11-29T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_UNCHECK', '제출서류 준비 체크 해제', 30, 1, '2026-11-29T00:00:00+09:00');
COMMIT;
