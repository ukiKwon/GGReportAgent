-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (083) : 제출서류 공고에서 가져오기(NEXT 133 2차) — 항목 칸 7개 + 가져오기 기록·원문 줄 표 2개 + PREP_EVENT 1개
-- ⚠️ 정본이 아니다(정본 db/oracle/083_prep_doc_import.sql — 규칙·배포 순서는 정본 헤더). ⚠️ 멱등하지 않다 — 082 뒤 한 번만(077~082 는 다른 작업, 083 과 무관). 적용 뒤 고치지 않는다.
-- ⚠️ 적용 전 확인: SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP='PREP_EVENT' AND CODE='DOC_IMPORT';  -- 0
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지)
-- ⚠️ DB 권한: 새 표 2개도 SELECT·INSERT 만(가져오기 기록은 고치지 않는다). DELETE 없음.
-- 되돌리기: 서버 먼저. 코드는 ENABLED=0. 표는 SELECT COUNT(*) 가 0 일 때만 DROP. 칸은 아래 확인이 0 일 때만 DROP COLUMN.
--   SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE SRC_RUN_ID IS NOT NULL OR COPIES_TEXT IS NOT NULL OR GROUP_NAME IS NOT NULL;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN COPIES_TEXT   VARCHAR(100) NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN FORM_NOTE     VARCHAR(100) NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN GROUP_NAME    VARCHAR(100) NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN SRC_ATTACH_ID BIGINT       NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN SRC_PAGE      INT          NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN SRC_LINE      INT          NULL;
ALTER TABLE BID_PREP_DOC_ITEM ADD COLUMN SRC_RUN_ID    BIGINT       NULL;

CREATE TABLE BID_PREP_DOC_IMPORT (
    RUN_ID            BIGINT       NOT NULL AUTO_INCREMENT,
    BID_CASE_ID       VARCHAR(64)  NOT NULL,
    TRIGGER_CD        VARCHAR(10)  NOT NULL,
    RESULT_CD         VARCHAR(20)  NOT NULL,
    ATTACH_ID         BIGINT       NULL,
    NOTICE_MAX_ID     BIGINT       NULL,
    FILES_TRIED       INT          NOT NULL DEFAULT 0,
    ADDED_CNT         INT          NOT NULL DEFAULT 0,
    SKIP_SAME_CNT     INT          NOT NULL DEFAULT 0,
    SKIP_LIMIT_CNT    INT          NOT NULL DEFAULT 0,
    NOTE_CNT          INT          NOT NULL DEFAULT 0,
    RUN_BY            VARCHAR(7)   NOT NULL,
    RUN_AT            VARCHAR(40)  NOT NULL,
    RUN_VERIFIED      TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (RUN_ID),
    INDEX IDX_BPDIM_CASE (BID_CASE_ID, RUN_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BID_PREP_DOC_SRC (
    RUN_ID     BIGINT       NOT NULL,
    SEQ_NO     INT          NOT NULL,
    ROW_KIND   VARCHAR(1)   NOT NULL,
    SRC_LINE   INT          NULL,
    SRC_PAGE   INT          NULL,
    ROLE_CD    VARCHAR(10)  NOT NULL,
    LINE_TEXT  VARCHAR(300) NULL,
    ITEM_ID    BIGINT       NULL,
    PRIMARY KEY (RUN_ID, SEQ_NO)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- [INSERT 블록 시작 — Oracle 083 과 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_IMPORT', '제출서류 공고에서 가져오기', 50, 1, '2026-12-03T00:00:00+09:00');
COMMIT;
