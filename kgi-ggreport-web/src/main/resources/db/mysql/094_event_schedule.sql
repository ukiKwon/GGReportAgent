-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (094) : 행사 일정(시각·장소·참석·메모) 개정 표 · 미기입 안내 쪽지 1회 기록 (NEXT 151, 사용자 12-07)
-- 정본은 db/oracle/094_event_schedule.sql. 멱등하지 않다 — 092 뒤 한 번만(093 은 NEXT 148 예약 번호 — 나중에 생기면 적용 순서가 094 보다 뒤가 된다, 표가 겹치지 않아 순서 무관).
-- 무엇: BID_EVENT_SCHED(추가만 하는 개정 — 현재 값 = 최신 REV_NO, 개정 줄 전체가 '누가·언제·어느 화면·무엇을' 상세 이력. 화면에는 수정일자만 보인다),
--       BID_EVENT_REMIND(미기입 안내 D7·D3 를 (건·행사·예정일·단계)마다 한 번만 — PK 가 중복을 막는다).
-- 예정 날짜는 여기 없다 — BID_PREP_PLAN(077) 이 정본. 참석 = 대표·본부장 각 UNSET/ATTEND/ABSENT, 부장 = 상태 + 참석 부서 코드(쉼표, 최대 10).
-- 되돌리기(코드를 먼저 되돌린 뒤, 데이터 소멸, 운영 금지): DROP TABLE BID_EVENT_REMIND; DROP TABLE BID_EVENT_SCHED;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE BID_EVENT_SCHED (
    BID_CASE_ID     VARCHAR(64)  NOT NULL,
    EVENT_CD        VARCHAR(20)  NOT NULL,           -- FIN_COMMITTEE / RATE_PRE / BIZ_COMMITTEE / BOARD / PT / CEREMONY
    REV_NO          INT          NOT NULL,           -- 1부터. 화면이 본 개정(base_rev)+1 — PK 중복 = 409 STALE_EVENT
    START_TIME      VARCHAR(5)   NULL,               -- HH:mm(24시), NULL = 미기입
    PLACE           VARCHAR(100) NULL,               -- NULL = 미기입
    ATTEND_CEO_CD   VARCHAR(8)   NOT NULL,           -- 대표: UNSET / ATTEND / ABSENT
    ATTEND_EXEC_CD  VARCHAR(8)   NOT NULL,           -- 본부장: UNSET / ATTEND / ABSENT
    ATTEND_DEPT_CD  VARCHAR(8)   NOT NULL,           -- 부장: UNSET / ATTEND(부서 1개 이상) / ABSENT
    ATTEND_DEPT_CDS VARCHAR(320) NULL,               -- 참석 부장의 소속 부서(ORG_UNIT.UNIT_CD, 쉼표, 최대 10) — ATTEND 일 때만
    MEMO            VARCHAR(500) NULL,
    CHANGED_CD      VARCHAR(60)  NOT NULL,           -- 이번 개정에서 바뀐 칸: TIME,PLACE,ATTEND_CEO,ATTEND_EXEC,ATTEND_DEPT,MEMO 중
    ACTOR_EMP_NO    VARCHAR(7)   NOT NULL,
    ACTOR_NAME      VARCHAR(50)  NULL,
    EMP_VERIFIED    TINYINT      NOT NULL DEFAULT 0, -- 0 = X-Emp-No 자기신고
    SCREEN_ID       VARCHAR(30)  NOT NULL,
    BUTTON_ID       VARCHAR(30)  NOT NULL,
    UI_VALID        TINYINT      NOT NULL DEFAULT 0,
    SAVED_AT        VARCHAR(40)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID, EVENT_CD, REV_NO)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BID_EVENT_REMIND (
    BID_CASE_ID VARCHAR(64) NOT NULL,
    EVENT_CD    VARCHAR(20) NOT NULL,
    EVENT_DATE  VARCHAR(10) NOT NULL,                -- 그때의 예정일(yyyy-MM-dd) — 날짜가 바뀌면 새 날짜로 다시 대상
    STAGE_CD    VARCHAR(4)  NOT NULL,                -- D7 / D3
    SENT_COUNT  INT         NOT NULL,                -- 차지할 때의 받는 사람 수(쪽지 성공 수가 아님)
    SENT_AT     VARCHAR(40) NOT NULL,
    PRIMARY KEY (BID_CASE_ID, EVENT_CD, EVENT_DATE, STAGE_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
