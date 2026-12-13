--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (106) : 협약 주기 직접 값 기록 INST_TERM_CYCLE (NEXT 171, 사용자 12-12)
-- 키 = (INSTITUTION_ID, REV_NO). REV_NO = 기관 안 1부터 연속. 추가 전용:
--   직접 고침 = 새 REV(ACTION_CD=SAVE, TERM_YEARS 1~10·REASON 필수), 예측값으로 되돌리기 = 새 REV(ACTION_CD=RESET, TERM_YEARS NULL).
--   지금 직접 값 = 최대 REV 행이 SAVE 일 때의 TERM_YEARS. RESET 이면 직접 값 없음.
-- 예측값(화면 'AI 추측')은 저장하지 않는다 — 서버가 금고 약정(039)에서 그때그때 계산한다. EST_YEARS 는 저장 순간의 예측값(감사 참고, 판단에 안 씀).
-- 기관 자료 INSTITUTIONS.TERM(옛 '입찰주기', CSV 반입이 채움)은 건드리지 않는다.
-- REV 발급은 INSTITUTIONS 행 FOR UPDATE 로 직렬화, PK 가 마지막 방어선(서비스가 409 STALE).
-- 참조(서비스가 확인): INSTITUTION_ID -> INSTITUTIONS, EDITOR_EMP_NO -> USERS. ACTION_CD 는 Java 상수(SAVE/RESET).
-- ⚠️ 수정자 사번·이름·시각·EMP_VERIFIED 는 서버가 Actor 로 채운다. EMP_VERIFIED=0 = X-Emp-No 자기신고(위조 가능) — '검증됨'으로 표시하지 않는다.
-- ⚠️ SCREEN_ID·BUTTON_ID 도 자기신고 머리글(허용 목록 밖은 UNKNOWN, UI_VALID=0).
-- ⚠️ REASON 은 개인정보·사람 이름+직함을 서버가 거른다(앱으로 지울 수 없는 추가 전용 표).
-- ⚠️ DB 권한(DBA): INST_TERM_CYCLE 은 SELECT·INSERT 만(UPDATE·DELETE 없음).
-- ⚠️ 멱등하지 않다. 105 다음 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다(체크섬).
-- 되돌리기(데이터 소멸, 운영 금지): DROP TABLE INST_TERM_CYCLE;
--------------------------------------------------------------------------------

CREATE TABLE INST_TERM_CYCLE (
    INSTITUTION_ID     VARCHAR2(64 CHAR)   NOT NULL,
    REV_NO             NUMBER(6)           NOT NULL,
    ACTION_CD          VARCHAR2(10 CHAR)   NOT NULL,   -- SAVE | RESET
    TERM_YEARS         NUMBER(2),                      -- SAVE 일 때 1~10(년). RESET 은 NULL
    PREV_TERM_YEARS    NUMBER(2),                      -- 직전 직접 값(없으면 NULL)
    EST_YEARS          NUMBER(2),                      -- 저장 순간 예측값(없으면 NULL)
    REASON             VARCHAR2(100 CHAR),             -- SAVE 필수, RESET 선택
    EDITOR_EMP_NO      VARCHAR2(7 CHAR)    NOT NULL,
    EDITOR_NAME        VARCHAR2(50 CHAR)   NOT NULL,   -- 그때 이름 스냅샷
    EMP_VERIFIED       NUMBER(1)           DEFAULT 0 NOT NULL,
    SCREEN_ID          VARCHAR2(30 CHAR)   NOT NULL,
    BUTTON_ID          VARCHAR2(30 CHAR)   NOT NULL,
    UI_VALID           NUMBER(1)           DEFAULT 0 NOT NULL,
    SAVED_AT           VARCHAR2(40 CHAR)   NOT NULL,   -- Times.nowIso
    CONSTRAINT PK_INST_TERM_CYCLE PRIMARY KEY (INSTITUTION_ID, REV_NO)
);
CREATE INDEX IDX_ITC_EDITOR ON INST_TERM_CYCLE (EDITOR_EMP_NO, SAVED_AT);
