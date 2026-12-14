--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (111) : 시작화면 '오늘 할 일' 별(고정) — 사용자별 (사용자 12-14)
-- 무엇: 새 표 USER_TODAY_PIN. 사용자(EMP_NO)가 건(BID_CASE_ID)에 단 별 하나 = 한 행. 개인 표시 설정이라 감사 표·접근 이력에 값을 싣지 않는다.
-- SLOT_NO(1~3): 사용자당 최대 3건을 DB 가 지키는 칸 번호 — UK_UTP_SLOT 으로 동시 요청에도 4번째 행이 못 들어간다. 단 순서는 PINNED_AT(먼저 단 것이 위)로 매긴다.
-- 외래키 없음(건이 끝나면 행은 남고 서버가 무시·정리). 11g 호환: IDENTITY·CHECK 없음. 멱등하지 않다 — 110 뒤 한 번만.
-- DB 권한(DBA): USER_TODAY_PIN = SELECT, INSERT, DELETE. 배포 순서: DB 먼저, 서버 나중(없이 새 서버를 올리면 /me/today-tasks 는 별 없이 정상, /me/today-pins 만 500).
-- 확인: SELECT COUNT(*) FROM USER_TODAY_PIN;  -- 적용 직후 0
-- 되돌리기(서버 먼저, 데이터 소멸, 운영 금지): DROP TABLE USER_TODAY_PIN;
--------------------------------------------------------------------------------
CREATE TABLE USER_TODAY_PIN (
    EMP_NO       VARCHAR2(7 CHAR)  NOT NULL,
    BID_CASE_ID  VARCHAR2(64 CHAR) NOT NULL,
    SLOT_NO      NUMBER(1)         NOT NULL,   -- 1~3 (서버가 비어 있는 가장 작은 칸을 준다)
    PINNED_AT    VARCHAR2(40 CHAR) NOT NULL,   -- ISO 시각(Times.nowIso). 위쪽 순서의 기준
    CONSTRAINT PK_USER_TODAY_PIN PRIMARY KEY (EMP_NO, BID_CASE_ID),
    CONSTRAINT UK_UTP_SLOT UNIQUE (EMP_NO, SLOT_NO)
);
