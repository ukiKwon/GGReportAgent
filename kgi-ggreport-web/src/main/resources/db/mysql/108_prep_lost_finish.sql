-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (108) : 결과발표 탈락 마무리 기록 BID_PREP_LOST_FINISH (사용자 12-13 밤)
-- ⚠️ 정본이 아니다. 정본은 db/oracle/108_prep_lost_finish.sql (규칙은 정본 헤더).
-- ⚠️ 멱등하지 않다 — 107 다음 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다(체크섬).
-- 이미 107 까지 적용한 DB: 이 파일만 한 번 더 돌리면 된다(앞 번호 재실행 불필요). 서버 재기동 전에 적용.
-- 도중에 실패했으면: SHOW TABLES LIKE 'BID_PREP_LOST_FINISH'; 로 보고 있으면 DROP 뒤 다시.
-- 되돌리기(데이터 소멸): DROP TABLE BID_PREP_LOST_FINISH;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE BID_PREP_LOST_FINISH (
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    RESULT_REV_NO   INT          NOT NULL,
    ACTOR_EMP_NO    VARCHAR(7)   NOT NULL,
    ACTOR_NAME      VARCHAR(50)  NOT NULL,
    EMP_VERIFIED    SMALLINT     NOT NULL DEFAULT 0,
    SCREEN_ID       VARCHAR(30)  NOT NULL,
    BUTTON_ID       VARCHAR(30)  NOT NULL,
    UI_VALID        SMALLINT     NOT NULL DEFAULT 0,
    NOTIFIED_CNT    SMALLINT     NOT NULL DEFAULT 0,
    FINISHED_AT     VARCHAR(40)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID, RESULT_REV_NO)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
