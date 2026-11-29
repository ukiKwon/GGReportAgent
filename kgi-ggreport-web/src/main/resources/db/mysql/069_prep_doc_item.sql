-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (069) : BID_PREP_DOC_ITEM (11단계 제출서류 항목, NEXT 133)
-- ⚠️ 정본이 아니다. 정본은 db/oracle/069_prep_doc_item.sql (규칙은 정본 헤더).
-- ⚠️ 멱등하지 않다 — 068 뒤 한 번만. 이미 068 까지 적용한 DB 는 069 → 070 → 071 을 차례로 한 번씩 돌린다. 적용 뒤 고치지 않는다.
-- ⚠️ 배포 순서: DB 먼저, 서버 나중. 표가 없어도 /preps 는 500 이 아니다(제출서류 숫자 칸만 빈다).
-- ⚠️ DB 권한: 이 표와 BID_PREP_DOC_LINK 는 SELECT·INSERT·UPDATE 만, DELETE 없음.
-- 확인: SELECT COUNT(*) FROM BID_PREP_DOC_ITEM;  -- 0
-- 되돌리기: 서버를 먼저 되돌린다 — 표는 읽히지 않을 뿐 해가 없다(지우지 않는다). DROP TABLE BID_PREP_DOC_ITEM; 은 위 COUNT 가 0 일 때만.
-- -----------------------------------------------------------------------------

CREATE TABLE BID_PREP_DOC_ITEM (
    ITEM_ID          BIGINT        NOT NULL AUTO_INCREMENT,
    BID_CASE_ID      VARCHAR(64)   NOT NULL,
    SORT_NO          INT           NOT NULL,
    DOC_NAME         VARCHAR(100)  NOT NULL,
    KIND_CD          VARCHAR(10)   NOT NULL,
    COPIES           INT           NULL,
    MEMO             VARCHAR(100)  NULL,
    SRC_CD           VARCHAR(10)   NOT NULL DEFAULT 'MANUAL',
    SRC_NOTE         VARCHAR(200)  NULL,
    VALID_YN         TINYINT       NOT NULL DEFAULT 1,
    REV_NO           INT           NOT NULL DEFAULT 1,
    CREATED_BY       VARCHAR(7)    NOT NULL,
    CREATED_AT       VARCHAR(40)   NOT NULL,
    CREATED_VERIFIED TINYINT       NOT NULL DEFAULT 0,
    UPDATED_BY       VARCHAR(7)    NULL,
    UPDATED_AT       VARCHAR(40)   NULL,
    UPDATED_VERIFIED TINYINT       NOT NULL DEFAULT 0,
    DELETED_BY       VARCHAR(7)    NULL,
    DELETED_AT       VARCHAR(40)   NULL,
    PRIMARY KEY (ITEM_ID),
    INDEX IDX_BPDI_CASE (BID_CASE_ID, VALID_YN, SORT_NO)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
