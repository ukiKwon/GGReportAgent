--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (094) : 행사 일정(시각·장소·참석·메모) 개정 표 · 미기입 안내 쪽지 1회 기록 (NEXT 151, 사용자 12-07)
-- 무엇: BID_EVENT_SCHED(추가만 하는 개정 — 현재 값 = 최신 REV_NO, 개정 줄 전체가 상세 이력. 화면에는 수정일자만), BID_EVENT_REMIND(미기입 안내 D7·D3 1회, PK 가 중복을 막는다).
-- 예정 날짜는 여기 없다 — BID_PREP_PLAN(077) 이 정본. 외래키 없음. 11g 호환: IDENTITY·CHECK 없음.
-- DB 권한(DBA): BID_EVENT_SCHED = SELECT, INSERT / BID_EVENT_REMIND = SELECT, INSERT (UPDATE·DELETE 문장 없음).
-- 멱등하지 않다 — 092 뒤 한 번만(093 은 NEXT 148 예약 번호 — 나중에 생기면 적용 순서가 094 보다 뒤가 된다, 표가 겹치지 않아 순서 무관).
-- 배포 순서: DB 먼저(DBA), 서버 나중 — 094 없이 새 서버를 올리면 행사표(/exec-home/events)·행사 일정 관리 끝점이 500.
-- 확인: SELECT COUNT(*) FROM BID_EVENT_SCHED; SELECT COUNT(*) FROM BID_EVENT_REMIND;  -- 적용 직후 0
-- 되돌리기(서버 먼저, 데이터 소멸, 운영 금지): DROP TABLE BID_EVENT_REMIND; DROP TABLE BID_EVENT_SCHED;
--------------------------------------------------------------------------------

CREATE TABLE BID_EVENT_SCHED (
    BID_CASE_ID     VARCHAR2(64 CHAR)   NOT NULL,
    EVENT_CD        VARCHAR2(20 CHAR)   NOT NULL,   -- FIN_COMMITTEE / RATE_PRE / BIZ_COMMITTEE / BOARD / PT / CEREMONY
    REV_NO          NUMBER(10)          NOT NULL,   -- 1부터. base_rev+1 — PK 중복 = 409 STALE_EVENT
    START_TIME      VARCHAR2(5 CHAR),               -- HH:mm(24시), NULL = 미기입
    PLACE           VARCHAR2(100 CHAR),             -- NULL = 미기입
    ATTEND_CEO_CD   VARCHAR2(8 CHAR)    NOT NULL,   -- 대표: UNSET / ATTEND / ABSENT
    ATTEND_EXEC_CD  VARCHAR2(8 CHAR)    NOT NULL,   -- 본부장: UNSET / ATTEND / ABSENT
    ATTEND_DEPT_CD  VARCHAR2(8 CHAR)    NOT NULL,   -- 부장: UNSET / ATTEND / ABSENT
    ATTEND_DEPT_CDS VARCHAR2(320 CHAR),             -- 참석 부장의 소속 부서 코드(쉼표, 최대 10)
    MEMO            VARCHAR2(500 CHAR),
    CHANGED_CD      VARCHAR2(60 CHAR)   NOT NULL,   -- TIME,PLACE,ATTEND_CEO,ATTEND_EXEC,ATTEND_DEPT,MEMO 중
    ACTOR_EMP_NO    VARCHAR2(7 CHAR)    NOT NULL,
    ACTOR_NAME      VARCHAR2(50 CHAR),
    EMP_VERIFIED    NUMBER(1)           DEFAULT 0 NOT NULL,   -- 0 = X-Emp-No 자기신고
    SCREEN_ID       VARCHAR2(30 CHAR)   NOT NULL,
    BUTTON_ID       VARCHAR2(30 CHAR)   NOT NULL,
    UI_VALID        NUMBER(1)           DEFAULT 0 NOT NULL,
    SAVED_AT        VARCHAR2(40 CHAR)   NOT NULL,
    CONSTRAINT PK_BID_EVENT_SCHED PRIMARY KEY (BID_CASE_ID, EVENT_CD, REV_NO)
);

CREATE TABLE BID_EVENT_REMIND (
    BID_CASE_ID VARCHAR2(64 CHAR)  NOT NULL,
    EVENT_CD    VARCHAR2(20 CHAR)  NOT NULL,
    EVENT_DATE  VARCHAR2(10 CHAR)  NOT NULL,        -- 그때의 예정일(yyyy-MM-dd)
    STAGE_CD    VARCHAR2(4 CHAR)   NOT NULL,        -- D7 / D3
    SENT_COUNT  NUMBER(10)         NOT NULL,
    SENT_AT     VARCHAR2(40 CHAR)  NOT NULL,
    CONSTRAINT PK_BID_EVENT_REMIND PRIMARY KEY (BID_CASE_ID, EVENT_CD, EVENT_DATE, STAGE_CD)
);
