--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (077) : 단계 목표일·고비 예정일 BID_PREP_PLAN (NEXT 129 ①, 사용자 12-01 Q1-ⓑ·Q-A)
-- 무엇: 기관 상세 단계마다 담당 영업이 적는 날짜를 (건, 단계)마다 추가 전용으로 쌓는다. 현재 값 = 최대 REV_NO. PLAN_DATE NULL = 지움.
--   KIND_CD: TARGET(단계 목표일) / EVENT(고비 예정일 — 가격결정위·출연금심의위·PT·협약식). 이사회 날짜는 BOARD_MATERIAL.MEETING_DATE(여기 없음),
--   제출 마감은 공고 기록(EXT_CHECK). 단계 코드·적을 수 있는 단계·종류는 서버 상수(PrepSteps)가 정본이다.
-- 키: (BID_CASE_ID, STEP_CD, REV_NO) 자연 PK. 동시 저장은 서비스가 BID_PREP 행 FOR UPDATE 로 줄 세우고, base_rev 409, PK 가 마지막 방어선.
-- 참조(서비스 확인, 외래키 없음): BID_CASE_ID -> BID_PREP, ACTOR_EMP_NO -> USERS.
-- 주의: 사번·화면·버튼은 자기신고(X-Emp-No, X-Screen-Id, X-Button-Id). EMP_VERIFIED=0 이 정상값이고 '검증됨'으로 표시하지 않는다.
-- 감사: BID_PREP_ACT(024) 재사용. ACTION_CD 'SCHED_'·'TODAY_'·'MS_'·'EXEC_', TASK_CD 'TG_'·'EV_' 는 이 기능 전용 예약.
--   BID_PREP_ACT 를 집계하는 화면이 생기면 DSN_·TASK_·DASH_ 와 함께 이 접두어도 걸러야 한다.
-- DB 권한(DBA): BID_PREP_PLAN = SELECT, INSERT 만. UPDATE·DELETE 없음.
-- 11g 호환: IDENTITY, 행 수 제한 구문, CHECK, 외래키 없음. 멱등하지 않다 — 024 뒤 한 번만(073 예약과 겹치지 않는다).
-- 배포 순서: DB 먼저(DBA), 서버 나중. 표 없이 서버를 올리면 날짜 저장·오늘 할 일·고비 진행·대표 요약이 500, 기존 화면은 영향 없음.
-- 되돌리기(데이터 소멸, 운영 금지): DROP TABLE BID_PREP_PLAN;
--------------------------------------------------------------------------------

CREATE TABLE BID_PREP_PLAN (
    BID_CASE_ID     VARCHAR2(64 CHAR)  NOT NULL,
    STEP_CD         VARCHAR2(20 CHAR)  NOT NULL,   -- 단계 코드(PrepSteps, [A-Z0-9_]{1,17})
    REV_NO          NUMBER(6)          NOT NULL,   -- (건, 단계) 안에서 1부터 연속
    KIND_CD         VARCHAR2(10 CHAR)  NOT NULL,   -- TARGET / EVENT (단계가 정함)
    PLAN_DATE       VARCHAR2(10 CHAR),             -- YYYY-MM-DD, NULL = 지움
    PREV_PLAN_DATE  VARCHAR2(10 CHAR),             -- 바로 전 값(첫 기록이거나 전 값이 지움이면 NULL — 구분은 REV_NO)
    ACTOR_EMP_NO    VARCHAR2(7 CHAR)   NOT NULL,
    ACTOR_NAME      VARCHAR2(50 CHAR)  NOT NULL,   -- 그때 이름(비면 사번)
    EMP_VERIFIED    NUMBER(1)          DEFAULT 0 NOT NULL,
    SCREEN_ID       VARCHAR2(30 CHAR)  NOT NULL,   -- 허용 목록 밖은 UNKNOWN
    BUTTON_ID       VARCHAR2(30 CHAR)  NOT NULL,
    UI_VALID        NUMBER(1)          DEFAULT 0 NOT NULL,
    SAVED_AT        VARCHAR2(40 CHAR)  NOT NULL,   -- Times.nowIso(UTC)
    CONSTRAINT PK_BID_PREP_PLAN PRIMARY KEY (BID_CASE_ID, STEP_CD, REV_NO)
);
CREATE INDEX IDX_BPP_ACTOR ON BID_PREP_PLAN (ACTOR_EMP_NO, SAVED_AT);
