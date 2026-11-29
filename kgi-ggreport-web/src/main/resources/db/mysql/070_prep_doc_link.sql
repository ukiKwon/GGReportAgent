-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (070) : BID_PREP_DOC_LINK (제출서류 항목-첨부 짝, NEXT 133)
-- ⚠️ 정본이 아니다. 정본은 db/oracle/070_prep_doc_link.sql. 069 뒤 한 번만. 배포 순서: DB 먼저. DB 권한: SELECT·INSERT·UPDATE 만, DELETE 없음.
-- 되돌리기: 서버를 먼저 되돌린다 — 표는 읽히지 않을 뿐 해가 없다(지우지 않는다). DROP TABLE BID_PREP_DOC_LINK; 은 SELECT COUNT(*) 가 0 일 때만.
-- -----------------------------------------------------------------------------

CREATE TABLE BID_PREP_DOC_LINK (
    LINK_ID         BIGINT       NOT NULL AUTO_INCREMENT,
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    ITEM_ID         BIGINT       NOT NULL,
    ATTACH_ID       BIGINT       NOT NULL,
    VALID_YN        TINYINT      NOT NULL DEFAULT 1,
    LINKED_BY       VARCHAR(7)   NOT NULL,
    LINKED_AT       VARCHAR(40)  NOT NULL,
    LINKED_VERIFIED TINYINT      NOT NULL DEFAULT 0,
    UNLINKED_BY     VARCHAR(7)   NULL,
    UNLINKED_AT     VARCHAR(40)  NULL,
    PRIMARY KEY (LINK_ID),
    INDEX IDX_BPDL_ITEM (BID_CASE_ID, ITEM_ID, VALID_YN),
    INDEX IDX_BPDL_ATTACH (BID_CASE_ID, ATTACH_ID, VALID_YN)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
