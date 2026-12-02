-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (079) : 기관 상세 5·6·7단계 개최 여부·구획 기록 BID_PREP_STAGE + 개최일 미정 칸 (NEXT 143)
-- 정본이 아니다. 정본은 db/oracle/079_prep_stage_hold.sql (규칙·DB 권한·감사는 정본 헤더).
-- 외래키·CHECK 없음. 멱등하지 않다 — 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다.
-- 이미 078 까지 적용한 로컬 DB: 이 파일만 한 번 돌리면 된다(073 은 폐기된 예약 번호).
-- 배포 순서: DB 먼저, 서버 나중. 도중에 실패하면 BID_PREP_STAGE 를 DROP 한 뒤 다시 돌린다.
-- 되돌리기(서버 먼저, 데이터 소멸): BID_PREP_STAGE 표 삭제와 BID_PREP_PLAN 의 DATE_TBD_YN 칸 삭제
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE BID_PREP_STAGE (
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    STEP_CD         VARCHAR(20)  NOT NULL,
    REV_NO          INT          NOT NULL,
    CHANGE_CD       VARCHAR(12)  NOT NULL,
    HOLD_CD         VARCHAR(12)  NOT NULL,
    MAT_ID          BIGINT       NULL,
    MAT_SNAP_NO     INT          NULL,
    RESULT_CD       VARCHAR(20)  NULL,
    AGENDA_NO       VARCHAR(30)  NULL,
    DONE_YN         SMALLINT     NOT NULL DEFAULT 0,
    DONE_SRC        VARCHAR(10)  NULL,
    ACTOR_EMP_NO    VARCHAR(7)   NOT NULL,
    ACTOR_NAME      VARCHAR(50)  NOT NULL,
    EMP_VERIFIED    SMALLINT     NOT NULL DEFAULT 0,
    SCREEN_ID       VARCHAR(30)  NOT NULL,
    BUTTON_ID       VARCHAR(30)  NOT NULL,
    UI_VALID        SMALLINT     NOT NULL DEFAULT 0,
    SAVED_AT        VARCHAR(40)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID, STEP_CD, REV_NO),
    KEY IDX_BPS_ACTOR (ACTOR_EMP_NO, SAVED_AT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE BID_PREP_PLAN ADD COLUMN DATE_TBD_YN SMALLINT NOT NULL DEFAULT 0;
