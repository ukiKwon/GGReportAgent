-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (084) : 제출서류 '미사용으로'·'준비 서류로 올리기'(NEXT 133 2차) — 칸 4개 + PREP_EVENT 2개
-- ⚠️ 정본이 아니다(정본 db/oracle/084_prep_doc_unused.sql — 규칙·배포 순서는 정본 헤더). ⚠️ 멱등하지 않다 — 083 뒤 한 번만. 적용 뒤 고치지 않는다.
-- ⚠️ 적용 전 확인: SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP='PREP_EVENT' AND CODE IN ('DOC_UNUSE','DOC_RESTORE');  -- 0
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지)
-- 되돌리기: 서버 먼저. 코드는 ENABLED=0. 칸 제거는 SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE UNUSED_YN <> 0 OR UNUSED_AT IS NOT NULL 이 0 일 때만:
--   ALTER TABLE BID_PREP_DOC_ITEM DROP COLUMN UNUSED_VERIFIED, DROP COLUMN UNUSED_AT, DROP COLUMN UNUSED_BY, DROP COLUMN UNUSED_YN;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN UNUSED_YN       TINYINT     NOT NULL DEFAULT 0;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN UNUSED_BY       VARCHAR(7)  NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN UNUSED_AT       VARCHAR(40) NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN UNUSED_VERIFIED TINYINT     NOT NULL DEFAULT 0;

-- [INSERT 블록 시작 — Oracle 084 와 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_UNUSE', '제출서류 미사용으로', 51, 1, '2026-12-04T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_RESTORE', '제출서류 준비 서류로 올리기', 52, 1, '2026-12-04T00:00:00+09:00');
COMMIT;
