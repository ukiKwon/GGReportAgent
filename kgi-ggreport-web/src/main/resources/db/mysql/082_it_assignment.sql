-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (082) : IT 건 배정 BID_IT_ASSIGNMENT / BID_IT_ASSIGN_LOG (조직 개편, 사용자 12-02)
-- 정본이 아니다. 정본은 db/oracle/082_it_assignment.sql. 멱등하지 않다 — 081 뒤 한 번만. 이 스크립트만으로 동작은 바뀌지 않는다(아직 아무도 쓰지 않음).
-- BID_IT_ASSIGNMENT 는 BID_ASSIGNMENT 와 일부러 따로 둔다 — BID_ASSIGNMENT 활성 행은 쓰기 권한이다(IT 는 '제안서 작성' 읽기만).
-- 되돌리기(데이터 소멸, 운영 금지): DROP TABLE BID_IT_ASSIGN_LOG; DROP TABLE BID_IT_ASSIGNMENT;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE BID_IT_ASSIGNMENT (
    BID_CASE_ID  VARCHAR(64)  NOT NULL,
    EMP_NO       VARCHAR(7)   NOT NULL,
    ACTIVE_YN    SMALLINT     NOT NULL DEFAULT 1,
    ASSIGNED_BY  VARCHAR(7)   NOT NULL,
    ASSIGNED_AT  VARCHAR(40)  NOT NULL,
    RELEASED_BY  VARCHAR(7),
    RELEASED_AT  VARCHAR(40),
    PRIMARY KEY (BID_CASE_ID, EMP_NO),
    KEY IDX_BIA_EMP (EMP_NO, ACTIVE_YN)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BID_IT_ASSIGN_LOG (                     -- 추가 전용. 사유·본문 없음
    LOG_ID        BIGINT       NOT NULL AUTO_INCREMENT,
    BID_CASE_ID   VARCHAR(64)  NOT NULL,
    ACTION_CD     VARCHAR(12)  NOT NULL,             -- IT_ASSIGN / IT_RELEASE
    TARGET_EMP_NO VARCHAR(7)   NOT NULL,
    ACTOR_EMP_NO  VARCHAR(7)   NOT NULL,
    EMP_VERIFIED  SMALLINT     NOT NULL DEFAULT 0,
    SCREEN_ID     VARCHAR(30)  NOT NULL,
    BUTTON_ID     VARCHAR(30)  NOT NULL,
    UI_VALID      SMALLINT     NOT NULL DEFAULT 0,
    CAUSE_CD      VARCHAR(20)  NOT NULL DEFAULT 'MANUAL',   -- MANUAL / USER_LOCKED / USER_RETIRED / ROLE_CHANGE / ORG_CHANGE (자동 해제 원인)
    LOGGED_AT     VARCHAR(40)  NOT NULL,
    PRIMARY KEY (LOG_ID),
    KEY IDX_BIAL_CASE (BID_CASE_ID, LOG_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
