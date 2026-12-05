-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (091) : 위원회 단계 구획 2 '승인안' — 가격결정위원회 금리 승인 · 출연금심의위원회 금액 승인 (사용자 12-05)
-- ⚠️ 정본이 아니다(정본 db/oracle/091_prep_cmt_sheet.sql — 규칙·DB 권한·감사·배포 순서는 정본 헤더). ⚠️ 멱등하지 않다 — 087 뒤 한 번만. 적용 뒤 고치지 않는다.
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지). 이미 087 까지 적용한 로컬 DB 는 이 파일만 대기로 잡힌다(085·086·088~090 은 나중에 와도 따로 적용).
-- ⚠️ DB 권한: 세 표 모두 SELECT·INSERT 만. 외래키·CHECK 없음.
-- 되돌리기: 서버 먼저. 세 표 COUNT(*) 가 0 일 때만 BID_PREP_CMT_MEMO → BID_PREP_CMT_ROW → BID_PREP_CMT_SET 순서로 DROP.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE BID_PREP_CMT_SET (
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    STEP_CD         VARCHAR(20)  NOT NULL,
    SET_NO          INT          NOT NULL,
    REV_NO          INT          NOT NULL,
    CHANGE_CD       VARCHAR(10)  NOT NULL,
    SET_NAME        VARCHAR(30)  NOT NULL,
    DELETED_YN      SMALLINT     NOT NULL DEFAULT 0,
    ROW_CNT         SMALLINT     NOT NULL DEFAULT 0,
    ACTOR_EMP_NO    VARCHAR(7)   NOT NULL,
    ACTOR_NAME      VARCHAR(50)  NOT NULL,
    EMP_VERIFIED    SMALLINT     NOT NULL DEFAULT 0,
    SCREEN_ID       VARCHAR(30)  NOT NULL,
    BUTTON_ID       VARCHAR(30)  NOT NULL,
    UI_VALID        SMALLINT     NOT NULL DEFAULT 0,
    SAVED_AT        VARCHAR(40)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID, STEP_CD, SET_NO, REV_NO),
    KEY IDX_BPCS_ACTOR (ACTOR_EMP_NO, SAVED_AT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BID_PREP_CMT_ROW (
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    STEP_CD         VARCHAR(20)  NOT NULL,
    SET_NO          INT          NOT NULL,
    REV_NO          INT          NOT NULL,
    ROW_NO          SMALLINT     NOT NULL,
    KIND_TEXT       VARCHAR(30)  NULL,
    BASE_RATE       DECIMAL(5,3) NULL,
    ADD_RATE        DECIMAL(5,3) NULL,
    NOTE_TEXT       VARCHAR(100) NULL,
    AMT_Y1          DECIMAL(9,2) NULL,
    AMT_Y2          DECIMAL(9,2) NULL,
    AMT_Y3          DECIMAL(9,2) NULL,
    AMT_Y4          DECIMAL(9,2) NULL,
    PRIMARY KEY (BID_CASE_ID, STEP_CD, SET_NO, REV_NO, ROW_NO)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BID_PREP_CMT_MEMO (
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    STEP_CD         VARCHAR(20)  NOT NULL,
    SET_NO          INT          NOT NULL,
    MEMO_NO         INT          NOT NULL,
    MEMO_TEXT       VARCHAR(500) NOT NULL,
    ACTOR_EMP_NO    VARCHAR(7)   NOT NULL,
    ACTOR_NAME      VARCHAR(50)  NOT NULL,
    EMP_VERIFIED    SMALLINT     NOT NULL DEFAULT 0,
    SCREEN_ID       VARCHAR(30)  NOT NULL,
    BUTTON_ID       VARCHAR(30)  NOT NULL,
    UI_VALID        SMALLINT     NOT NULL DEFAULT 0,
    SAVED_AT        VARCHAR(40)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID, STEP_CD, SET_NO, MEMO_NO),
    KEY IDX_BPCM_ACTOR (ACTOR_EMP_NO, SAVED_AT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
