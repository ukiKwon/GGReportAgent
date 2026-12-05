--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (091) : 위원회 단계 구획 2 '승인안' — 가격결정위원회 금리 승인 · 출연금심의위원회 금액 승인 (사용자 12-05)
-- 무엇: 건의 위원회(STEP_CD = FIN_COMMITTEE / BIZ_COMMITTEE)마다 승인안(세트)을 여러 개 둔다. 세트 = 이름(30자) + 표(행) + 담당자 메모 이력.
--   BID_PREP_CMT_SET : (건, 단계, 세트) 의 추가 전용 개정. 현재 값 = 최대 REV_NO. CHANGE_CD = CREATE / SAVE / DELETE. DELETED_YN 1 = 화면에서 사라짐(소프트 삭제).
--   BID_PREP_CMT_ROW : 세트 개정에 딸린 행 전체(저장 = 행 전체 교체 = 새 개정). 지운 세트의 행은 이전 개정에 남는다.
--     값 열은 위원회 종류별(typed): FIN_COMMITTEE = KIND_TEXT·BASE_RATE(A)·ADD_RATE(B)·NOTE_TEXT (연 %, 소수 셋째 자리, 제안금리 A+B 는 저장 안 함)
--                                  BIZ_COMMITTEE = KIND_TEXT·AMT_Y1~AMT_Y4 (억원, 0 이상, 소수 둘째 자리, 합계 없음). 다른 종류의 열은 NULL.
--   BID_PREP_CMT_MEMO: 세트별 담당자 메모 — 쌓기만(수정·삭제 없음). 작성자·시각은 서버가 적는다.
--   SET_NO = (건, 단계) 안 순번, 1부터, 지운 번호는 다시 쓰지 않는다. 형식·범위 검사는 서버(PrepCmtSheet)가 한다(CHECK 없음).
-- 완료 판정(서버 PrepSteps 정본): 두 위원회 = 개최일(미정 아님) + 지우지 않은 승인안에 값 있는 행 1개 이상. 결과 등록은 선택이고 날짜가 없다.
-- 키: 자연 PK. 동시 저장은 BID_PREP 행 FOR UPDATE + base_rev 409, PK 가 마지막 방어선. 참조(외래키 없음): BID_CASE_ID -> BID_PREP, ACTOR_EMP_NO -> USERS.
-- 주의: 사번·화면·버튼은 자기신고(X-Emp-No, X-Screen-Id, X-Button-Id). EMP_VERIFIED=0 이 정상값이고 '검증됨'으로 표시하지 않는다.
-- 감사: BID_PREP_ACT(024) 재사용(SHEET_ADD / SHEET_SAVE / SHEET_DEL / SHEET_MEMO_ADD, TASK_CD ST_<단계>). PREP_EVENT·COMMON_CODE 를 더하지 않는다.
-- DB 권한(DBA): 세 표 모두 SELECT, INSERT 만. UPDATE·DELETE 없음.
-- 11g 호환: IDENTITY·행 수 제한 구문·CHECK·외래키 없음. 멱등하지 않다 — 087 뒤 한 번만. 085·086·088~090 은 다른 작업 예약 번호(표가 겹치지 않아 순서 무관).
-- 배포 순서: DB 먼저(DBA), 서버 나중 — 091 없이 새 서버를 올리면 기관 상세(stages)·위원회 단계 끝점이 500.
-- 확인: SELECT COUNT(*) FROM BID_PREP_CMT_SET;  -- 적용 직후 0
-- 되돌리기(서버 먼저, 데이터 소멸, 운영 금지): 세 표 COUNT 가 0 일 때만 DROP TABLE BID_PREP_CMT_MEMO; DROP TABLE BID_PREP_CMT_ROW; DROP TABLE BID_PREP_CMT_SET;
--------------------------------------------------------------------------------

CREATE TABLE BID_PREP_CMT_SET (
    BID_CASE_ID     VARCHAR2(64 CHAR)  NOT NULL,
    STEP_CD         VARCHAR2(20 CHAR)  NOT NULL,   -- FIN_COMMITTEE / BIZ_COMMITTEE
    SET_NO          NUMBER(4)          NOT NULL,
    REV_NO          NUMBER(6)          NOT NULL,
    CHANGE_CD       VARCHAR2(10 CHAR)  NOT NULL,   -- CREATE / SAVE / DELETE
    SET_NAME        VARCHAR2(30 CHAR)  NOT NULL,
    DELETED_YN      NUMBER(1)          DEFAULT 0 NOT NULL,
    ROW_CNT         NUMBER(3)          DEFAULT 0 NOT NULL,
    ACTOR_EMP_NO    VARCHAR2(7 CHAR)   NOT NULL,
    ACTOR_NAME      VARCHAR2(50 CHAR)  NOT NULL,
    EMP_VERIFIED    NUMBER(1)          DEFAULT 0 NOT NULL,
    SCREEN_ID       VARCHAR2(30 CHAR)  NOT NULL,
    BUTTON_ID       VARCHAR2(30 CHAR)  NOT NULL,
    UI_VALID        NUMBER(1)          DEFAULT 0 NOT NULL,
    SAVED_AT        VARCHAR2(40 CHAR)  NOT NULL,   -- Times.nowIso(UTC)
    CONSTRAINT PK_BID_PREP_CMT_SET PRIMARY KEY (BID_CASE_ID, STEP_CD, SET_NO, REV_NO)
);
CREATE INDEX IDX_BPCS_ACTOR ON BID_PREP_CMT_SET (ACTOR_EMP_NO, SAVED_AT);

CREATE TABLE BID_PREP_CMT_ROW (
    BID_CASE_ID     VARCHAR2(64 CHAR)  NOT NULL,
    STEP_CD         VARCHAR2(20 CHAR)  NOT NULL,
    SET_NO          NUMBER(4)          NOT NULL,
    REV_NO          NUMBER(6)          NOT NULL,
    ROW_NO          NUMBER(3)          NOT NULL,
    KIND_TEXT       VARCHAR2(30 CHAR),             -- 구분(두 위원회 공통)
    BASE_RATE       NUMBER(5,3),                   -- FIN: 기준금리 A (연 %)
    ADD_RATE        NUMBER(5,3),                   -- FIN: 가산금리 B (연 %, 음수 가능)
    NOTE_TEXT       VARCHAR2(100 CHAR),            -- FIN: 비고
    AMT_Y1          NUMBER(9,2),                   -- BIZ: 1년 (억원)
    AMT_Y2          NUMBER(9,2),
    AMT_Y3          NUMBER(9,2),
    AMT_Y4          NUMBER(9,2),
    CONSTRAINT PK_BID_PREP_CMT_ROW PRIMARY KEY (BID_CASE_ID, STEP_CD, SET_NO, REV_NO, ROW_NO)
);

CREATE TABLE BID_PREP_CMT_MEMO (
    BID_CASE_ID     VARCHAR2(64 CHAR)  NOT NULL,
    STEP_CD         VARCHAR2(20 CHAR)  NOT NULL,
    SET_NO          NUMBER(4)          NOT NULL,
    MEMO_NO         NUMBER(5)          NOT NULL,
    MEMO_TEXT       VARCHAR2(500 CHAR) NOT NULL,
    ACTOR_EMP_NO    VARCHAR2(7 CHAR)   NOT NULL,
    ACTOR_NAME      VARCHAR2(50 CHAR)  NOT NULL,
    EMP_VERIFIED    NUMBER(1)          DEFAULT 0 NOT NULL,
    SCREEN_ID       VARCHAR2(30 CHAR)  NOT NULL,
    BUTTON_ID       VARCHAR2(30 CHAR)  NOT NULL,
    UI_VALID        NUMBER(1)          DEFAULT 0 NOT NULL,
    SAVED_AT        VARCHAR2(40 CHAR)  NOT NULL,
    CONSTRAINT PK_BID_PREP_CMT_MEMO PRIMARY KEY (BID_CASE_ID, STEP_CD, SET_NO, MEMO_NO)
);
CREATE INDEX IDX_BPCM_ACTOR ON BID_PREP_CMT_MEMO (ACTOR_EMP_NO, SAVED_AT);
