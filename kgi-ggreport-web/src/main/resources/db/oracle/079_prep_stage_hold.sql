--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (079) : 기관 상세 5·6·7단계 개최 여부·구획 기록 BID_PREP_STAGE + 개최일 미정 칸 (NEXT 143)
-- 무엇: 위원회 2개(FIN_COMMITTEE·BIZ_COMMITTEE)와 이사회(BOARD)의 (건, 단계) 상태를 추가 전용 개정으로 쌓는다. 현재 값 = 최대 REV_NO, 이 표 자체가 이력이다.
--   한 행 = 그 시점의 완전한 모습 한 개정. CHANGE_CD = 이번 개정이 바꾼 것(HOLD / MAT_CHECK / RESULT / DONE).
--   HOLD_CD = TARGET / NON_TARGET / UNKNOWN (개최 여부 3값). 이사회 구획 2 확인 = MAT_ID + MAT_SNAP_NO (NULL = 확인 없음).
--   RESULT_CD(PASSED / REJECTED)·AGENDA_NO 는 위원회만. DONE_YN = [다음] 완료, DONE_SRC = NEXT / LEGACY(기존 건의 옛 완료를 이어받음).
--   코드 값과 판정(추정 포함)은 서버 상수(PrepSteps)가 정본이다. 기록이 없는 기존 건은 옛 칸으로 추정하고 데이터는 고치지 않는다.
--   BID_PREP_PLAN 에 DATE_TBD_YN 을 더한다 — 개최일 미정 체크 = PLAN_DATE NULL + DATE_TBD_YN 1, NULL + 0 은 지움. 기본 0, 기존 행은 모두 0.
-- 키: (BID_CASE_ID, STEP_CD, REV_NO) 자연 PK. 동시 저장은 서비스가 BID_PREP 행 FOR UPDATE 로 줄 세우고, base_rev 409, PK 가 마지막 방어선.
-- 참조(서비스 확인, 외래키 없음): BID_CASE_ID -> BID_PREP, ACTOR_EMP_NO -> USERS, MAT_ID -> BOARD_MATERIAL.
-- 주의: 사번·화면·버튼은 자기신고(X-Emp-No, X-Screen-Id, X-Button-Id). EMP_VERIFIED=0 이 정상값이고 '검증됨'으로 표시하지 않는다.
-- 감사: BID_PREP_ACT(024) 재사용. 이 표는 PREP_EVENT·COMMON_CODE 를 더하지 않는다(개수 단언 불변).
-- DB 권한(DBA): BID_PREP_STAGE = SELECT, INSERT 만. UPDATE·DELETE 없음. (BID_PREP_PLAN 은 077 대로 SELECT, INSERT)
-- 11g 호환: IDENTITY, 행 수 제한 구문, CHECK, 외래키 없음. 멱등하지 않다 — 078 뒤 한 번만(073 은 폐기된 예약 번호, 쓰지 않는다).
-- 배포 순서: DB 먼저(DBA), 서버 나중. 도중에 실패하면 BID_PREP_STAGE 를 DROP 한 뒤 처음부터 다시 돌린다.
-- 되돌리기(서버 먼저, 데이터 소멸, 운영 금지): DROP TABLE BID_PREP_STAGE 와 BID_PREP_PLAN 의 DATE_TBD_YN 칸 DROP
--------------------------------------------------------------------------------

CREATE TABLE BID_PREP_STAGE (
    BID_CASE_ID     VARCHAR2(64 CHAR)  NOT NULL,
    STEP_CD         VARCHAR2(20 CHAR)  NOT NULL,   -- FIN_COMMITTEE / BIZ_COMMITTEE / BOARD (PrepSteps 코드)
    REV_NO          NUMBER(6)          NOT NULL,   -- (건, 단계) 안에서 1부터 연속
    CHANGE_CD       VARCHAR2(12 CHAR)  NOT NULL,   -- HOLD / MAT_CHECK / RESULT / DONE
    HOLD_CD         VARCHAR2(12 CHAR)  NOT NULL,   -- TARGET / NON_TARGET / UNKNOWN
    MAT_ID          NUMBER,                        -- 이사회 구획 2 확인한 자료(NULL = 확인 없음)
    MAT_SNAP_NO     NUMBER(6),                     -- 확인한 자료 버전
    RESULT_CD       VARCHAR2(20 CHAR),             -- 위원회만 PASSED / REJECTED
    AGENDA_NO       VARCHAR2(30 CHAR),             -- 위원회 의안번호(068 과 같은 검사)
    DONE_YN         NUMBER(1)          DEFAULT 0 NOT NULL,
    DONE_SRC        VARCHAR2(10 CHAR),             -- NEXT / LEGACY
    ACTOR_EMP_NO    VARCHAR2(7 CHAR)   NOT NULL,
    ACTOR_NAME      VARCHAR2(50 CHAR)  NOT NULL,   -- 그때 이름(비면 사번)
    EMP_VERIFIED    NUMBER(1)          DEFAULT 0 NOT NULL,
    SCREEN_ID       VARCHAR2(30 CHAR)  NOT NULL,   -- 허용 목록 밖은 UNKNOWN
    BUTTON_ID       VARCHAR2(30 CHAR)  NOT NULL,
    UI_VALID        NUMBER(1)          DEFAULT 0 NOT NULL,
    SAVED_AT        VARCHAR2(40 CHAR)  NOT NULL,   -- Times.nowIso(UTC)
    CONSTRAINT PK_BID_PREP_STAGE PRIMARY KEY (BID_CASE_ID, STEP_CD, REV_NO)
);
CREATE INDEX IDX_BPS_ACTOR ON BID_PREP_STAGE (ACTOR_EMP_NO, SAVED_AT);

ALTER TABLE BID_PREP_PLAN ADD (DATE_TBD_YN NUMBER(1) DEFAULT 0 NOT NULL);
