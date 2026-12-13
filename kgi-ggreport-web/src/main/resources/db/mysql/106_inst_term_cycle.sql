-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (106) : 협약 주기 직접 값 기록 INST_TERM_CYCLE (NEXT 171)
-- ⚠️ 정본이 아니다. 정본은 db/oracle/106_inst_term_cycle.sql (규칙·참조·권한은 정본 헤더).
-- 외래키·UNIQUE·CHECK 없음. ⚠️ 멱등하지 않다 — 105 다음 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다(체크섬).
-- 이미 105 까지 적용한 DB: 이 파일만 한 번 더 돌리면 된다(앞 번호 재실행 불필요).
-- 되돌리기: DROP TABLE INST_TERM_CYCLE;
-- -----------------------------------------------------------------------------

CREATE TABLE INST_TERM_CYCLE (
    INSTITUTION_ID     VARCHAR(64)   NOT NULL,
    REV_NO             INT           NOT NULL,
    ACTION_CD          VARCHAR(10)   NOT NULL,
    TERM_YEARS         SMALLINT,
    PREV_TERM_YEARS    SMALLINT,
    EST_YEARS          SMALLINT,
    REASON             VARCHAR(100),
    EDITOR_EMP_NO      VARCHAR(7)    NOT NULL,
    EDITOR_NAME        VARCHAR(50)   NOT NULL,
    EMP_VERIFIED       SMALLINT      NOT NULL DEFAULT 0,
    SCREEN_ID          VARCHAR(30)   NOT NULL,
    BUTTON_ID          VARCHAR(30)   NOT NULL,
    UI_VALID           SMALLINT      NOT NULL DEFAULT 0,
    SAVED_AT           VARCHAR(40)   NOT NULL,
    PRIMARY KEY (INSTITUTION_ID, REV_NO),
    KEY IDX_ITC_EDITOR (EDITOR_EMP_NO, SAVED_AT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
