-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (077) : 단계 목표일·고비 예정일 BID_PREP_PLAN (NEXT 129 ①)
-- 정본이 아니다. 정본은 db/oracle/077_prep_plan_date.sql (규칙·DB 권한·감사 접두어는 정본 헤더).
-- 외래키·CHECK 없음. 멱등하지 않다 — 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다.
-- 이미 076 까지 적용한 로컬 DB: 이 파일만 한 번 돌리면 된다(073 은 예약 번호로 비어 있다 — 나중에 073 이 와도 표가 겹치지 않아 순서 무관).
-- 배포 순서: DB 먼저, 서버 나중. 되돌리기(데이터 소멸): DROP TABLE BID_PREP_PLAN;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE BID_PREP_PLAN (
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    STEP_CD         VARCHAR(20)  NOT NULL,
    REV_NO          INT          NOT NULL,
    KIND_CD         VARCHAR(10)  NOT NULL,
    PLAN_DATE       VARCHAR(10),
    PREV_PLAN_DATE  VARCHAR(10),
    ACTOR_EMP_NO    VARCHAR(7)   NOT NULL,
    ACTOR_NAME      VARCHAR(50)  NOT NULL,
    EMP_VERIFIED    SMALLINT     NOT NULL DEFAULT 0,
    SCREEN_ID       VARCHAR(30)  NOT NULL,
    BUTTON_ID       VARCHAR(30)  NOT NULL,
    UI_VALID        SMALLINT     NOT NULL DEFAULT 0,
    SAVED_AT        VARCHAR(40)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID, STEP_CD, REV_NO),
    KEY IDX_BPP_ACTOR (ACTOR_EMP_NO, SAVED_AT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
