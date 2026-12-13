--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (108) : 결과발표 탈락 마무리 기록 BID_PREP_LOST_FINISH (사용자 12-13 밤)
-- 무엇: 담당이 결과발표에서 '탈락'을 고르고 확인 창을 확인하면 한 줄. 건 닫기(중단 LOST_END)와 별개 — 상태·담당 배정은 바꾸지 않는다.
-- 유효 판정(서버 계산): 결과발표(BID_PREP_CHECK COL_CD='RESULT')의 현재 개정이 LOST 이고 그 개정 번호 = RESULT_REV_NO 인 줄이 있을 때만 '마무리됨'.
--   결과를 다른 값으로 바꾸면 새 개정이 생겨 자동 무효(줄은 남김). UPDATE·DELETE 없음(추가 전용).
-- 키: (BID_CASE_ID, RESULT_REV_NO) — 같은 개정에 두 번 마무리하지 않는다. 동시 저장은 BID_PREP 행 FOR UPDATE 가 줄 세우고 PK 가 마지막 방어선.
-- 참조(서비스가 확인, 외래키 없음): BID_CASE_ID -> BID_PREP, (BID_CASE_ID, RESULT_REV_NO) -> BID_PREP_CHECK('RESULT'), ACTOR_EMP_NO -> USERS.
-- 주의: 사번·화면·버튼은 자기신고(X-Emp-No, X-Screen-Id, X-Button-Id). EMP_VERIFIED=0 이 정상값이고 '검증됨'으로 표시하지 않는다.
-- 주의 감사: BID_PREP_ACT ACTION_CD 'LOST_FINISH'(LOST_FINISH, LOST_FINISH_SAME, LOST_FINISH_VOID) 는 이 기능 전용 예약. 받는 사람 사번·이름은 이 표에 남기지 않는다(수만).
-- 주의 DB 권한(DBA): BID_PREP_LOST_FINISH = SELECT, INSERT 만.
-- 11g 호환: IDENTITY, CHECK, 외래키 없음.
-- ⚠️ 이 표를 읽는 서버(현황판 목록·기관 상세·결과 저장)를 올리기 전에 먼저 적용한다 — 표가 없으면 /prep-board·상세가 500.
-- ⚠️ 멱등하지 않다. 107 다음 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다(체크섬).
-- 되돌리기(마무리 기록 소멸, 운영 금지): DROP TABLE BID_PREP_LOST_FINISH;
--------------------------------------------------------------------------------

CREATE TABLE BID_PREP_LOST_FINISH (
    BID_CASE_ID     VARCHAR2(64 CHAR)  NOT NULL,
    RESULT_REV_NO   NUMBER(6)          NOT NULL,   -- 마무리 때 결과발표(LOST) 개정 번호
    ACTOR_EMP_NO    VARCHAR2(7 CHAR)   NOT NULL,
    ACTOR_NAME      VARCHAR2(50 CHAR)  NOT NULL,   -- 그때 이름 스냅샷(비면 사번)
    EMP_VERIFIED    NUMBER(1)          DEFAULT 0 NOT NULL,
    SCREEN_ID       VARCHAR2(30 CHAR)  NOT NULL,   -- 허용 목록 밖은 UNKNOWN
    BUTTON_ID       VARCHAR2(30 CHAR)  NOT NULL,
    UI_VALID        NUMBER(1)          DEFAULT 0 NOT NULL,
    NOTIFIED_CNT    NUMBER(3)          DEFAULT 0 NOT NULL,   -- 보낸 쪽지 수(받는 사람은 남기지 않음)
    FINISHED_AT     VARCHAR2(40 CHAR)  NOT NULL,   -- Times.nowIso(UTC)
    CONSTRAINT PK_BID_PREP_LOST_FINISH PRIMARY KEY (BID_CASE_ID, RESULT_REV_NO)
);
