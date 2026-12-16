--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (116) : 공고 상태 기록 '공고 기간' (사용자 12-16)
-- 무엇: NOTICE_ROUND_LOG(037) 에 공고 시작(= 공고 게시일)·마감(= 제안서 접수 마감일) — 각 날짜(YYYY-MM-DD)/미정(TBD=1)/비움 — 과 직전 값(감사) 8칸.
-- 기존 행은 NULL·0(= 입력 없음). 회차 넘김(LAST_BID)·입찰 없음 잠금과 무관. 적용은 DBA. 시험(H2)도 이 파일을 돌린다.
-- 멱등하지 않다 — 115 뒤 한 번만. 적용 뒤 이 파일을 고치지 않는다(체크섬).
-- 배포 순서: DB 먼저, 서버 나중(칸이 없으면 공고 상태 기록 조회·저장이 500).
-- 한 문장(ADD (… 8칸 …))이라 Oracle 에서 원자적이다. 그래도 중간에 끊겼다면(부분 적용): 다시 돌리면 ORA-01430(이미 있는 칸)으로 멈춘다 —
--   SELECT COLUMN_NAME FROM USER_TAB_COLUMNS WHERE TABLE_NAME = 'NOTICE_ROUND_LOG' AND COLUMN_NAME LIKE '%NOTICE_%';
--   로 있는 칸을 확인하고 없는 칸만 같은 정의로 ALTER TABLE NOTICE_ROUND_LOG ADD (칸 정의); 로 채운다.
-- 되돌리기: 서버만 되돌리고 칸은 남기는 것이 기본이다(옛 코드는 칸을 쓰지 않고, NOT NULL 칸은 DEFAULT 0 이라 무해).
--   칸까지 지우려면(감사 값이 사라진다 — 먼저 내보낸다):
--   ALTER TABLE NOTICE_ROUND_LOG DROP (NOTICE_START_DATE, NOTICE_START_TBD, NOTICE_END_DATE, NOTICE_END_TBD,
--     PREV_NOTICE_START_DATE, PREV_NOTICE_START_TBD, PREV_NOTICE_END_DATE, PREV_NOTICE_END_TBD);
--   ⚠️ 서버만 되돌렸다가 다시 올리면, 옛 코드가 쓴 새 행은 기간 칸이 NULL·0 이라 '이어 쓰기'가 그 빈 값을 이어 받아 기간이 사라져 보인다(옛 행에는 남음).
--------------------------------------------------------------------------------
ALTER TABLE NOTICE_ROUND_LOG ADD (
    NOTICE_START_DATE      VARCHAR2(10 CHAR),
    NOTICE_START_TBD       NUMBER(1) DEFAULT 0 NOT NULL,
    NOTICE_END_DATE        VARCHAR2(10 CHAR),
    NOTICE_END_TBD         NUMBER(1) DEFAULT 0 NOT NULL,
    PREV_NOTICE_START_DATE VARCHAR2(10 CHAR),
    PREV_NOTICE_START_TBD  NUMBER(1) DEFAULT 0 NOT NULL,
    PREV_NOTICE_END_DATE   VARCHAR2(10 CHAR),
    PREV_NOTICE_END_TBD    NUMBER(1) DEFAULT 0 NOT NULL
);
