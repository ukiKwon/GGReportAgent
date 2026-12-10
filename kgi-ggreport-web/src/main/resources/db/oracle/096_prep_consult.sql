--------------------------------------------------------------------------------
-- 096 — 가격결정위원회 개최일자 구획의 협의대상. BID_PREP_PLAN 날짜와 독립.
-- 현재 값은 건별 최대 REV_NO. NULL 대상은 선택 취소. 주무부서 메모는 DEPT에서만 허용.
-- 기존 RATE_PRE 이력은 보존하며 이 표로 옮기지 않는다.
-- DB 권한: SELECT, INSERT만. 11g 호환, 멱등 아님. DB 먼저 적용.
--------------------------------------------------------------------------------
CREATE TABLE BID_PREP_CONSULT (
    BID_CASE_ID       VARCHAR2(64 CHAR) NOT NULL,
    REV_NO            NUMBER(6) NOT NULL,
    CONSULT_TARGET_CD VARCHAR2(20 CHAR),
    DEPT_MEMO         VARCHAR2(500 CHAR),
    ACTOR_EMP_NO      VARCHAR2(7 CHAR) NOT NULL,
    ACTOR_NAME        VARCHAR2(50 CHAR) NOT NULL,
    EMP_VERIFIED      NUMBER(1) DEFAULT 0 NOT NULL,
    SCREEN_ID         VARCHAR2(30 CHAR) NOT NULL,
    BUTTON_ID         VARCHAR2(30 CHAR) NOT NULL,
    UI_VALID          NUMBER(1) DEFAULT 0 NOT NULL,
    SAVED_AT          VARCHAR2(40 CHAR) NOT NULL,
    CONSTRAINT PK_BID_PREP_CONSULT PRIMARY KEY (BID_CASE_ID, REV_NO)
);
CREATE INDEX IDX_BPC_ACTOR ON BID_PREP_CONSULT (ACTOR_EMP_NO, SAVED_AT);
