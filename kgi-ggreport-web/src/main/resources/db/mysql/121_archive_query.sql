-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (121) : 기관 아카이브 검색 질의 기록·인용 표시 기록·감사 (사용자 12-18)
-- ⚠️ 정본이 아니다(정본 db/oracle/121_archive_query.sql). ⚠️ 멱등하지 않다 — 120 뒤 한 번만. 적용 뒤 고치지 않는다.
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지). 이미 120 까지 적용한 DB 는 이 파일만 대기로 잡힌다.
-- DB 권한: 세 표 모두 SELECT·INSERT 만(앱 계정). 외래키·CHECK 없음. 질문 글(QUESTION)은 ARCHIVE_QUERY 에만 — ACCESS_LOG 에 싣지 않는다.
-- 저장 규칙: QUESTION 은 저장 전 주민번호·전화·카드·계좌 형태를 가린 글이다. ANSWER_JSON 에는 기록 본문·발췌를 싣지 않는다 —
--   EXTRACT·DEMO 답은 인용 ref(MEMO~…/MINU~…/MINI~…)와 순서만 두고, 다시 열 때 그때의 권한으로 발췌를 새로 만든다.
-- 보존(임시 90일 — 사용자 결정 전 잠정값): 앱 계정에 DELETE 가 없으므로 DBA 가 월 1회 정리한다.
--   DELETE FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID IN (SELECT QUERY_ID FROM ARCHIVE_QUERY WHERE CREATED_AT < '<90일 전 UTC ISO>');
--   DELETE FROM ARCHIVE_QUERY WHERE CREATED_AT < '<90일 전 UTC ISO>';
--   ARCHIVE_ACT 는 감사 기록이라 질문 글이 없다 — 정리 대상이 아니다(보존 기한은 감사 정책을 따른다).
-- 사번·화면·버튼은 자기신고 값이다(EMP_VERIFIED=1 일 때만 앞단 인증 주체).
-- 되돌리기: 서버 먼저(ggreport.archive.enabled=false). ARCHIVE_ACT → ARCHIVE_QUERY_CITE → ARCHIVE_QUERY 순서로 DROP.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE ARCHIVE_QUERY (
    QUERY_ID      VARCHAR(40)  NOT NULL,
    EMP_NO        VARCHAR(7)   NOT NULL,
    EMP_VERIFIED  SMALLINT     NOT NULL DEFAULT 0,
    QUESTION      VARCHAR(500) NOT NULL,
    F_INST_ID     VARCHAR(64),
    F_KINDS       VARCHAR(40),
    F_FROM        VARCHAR(10),
    F_TO          VARCHAR(10),
    ANSWER_MODE   VARCHAR(10)  NOT NULL,
    FALLBACK_CD   VARCHAR(20),
    ANSWER_JSON   LONGTEXT,
    CITE_CNT      SMALLINT     NOT NULL DEFAULT 0,
    MODEL_NAME    VARCHAR(100),
    ELAPSED_MS    INT          NOT NULL DEFAULT 0,
    SCREEN_ID     VARCHAR(30)  NOT NULL,
    BUTTON_ID     VARCHAR(30)  NOT NULL,
    UI_VALID      SMALLINT     NOT NULL DEFAULT 0,
    CREATED_AT    VARCHAR(40)  NOT NULL,
    PRIMARY KEY (QUERY_ID),
    KEY IDX_AQ_EMP (EMP_NO, CREATED_AT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 인용(발췌)이 사용자에게 나간 모든 순간의 기록 — 검색 응답(SEARCH)과 내 질문 다시 열기(HISTORY). 같은 질의를 다시 열면 줄이 더 쌓인다.
CREATE TABLE ARCHIVE_QUERY_CITE (
    ROW_ID     BIGINT       NOT NULL AUTO_INCREMENT,
    QUERY_ID   VARCHAR(40)  NOT NULL,
    CITE_NO    SMALLINT     NOT NULL,
    KIND_CD    VARCHAR(10)  NOT NULL,
    REF_KEY    VARCHAR(200) NOT NULL,
    SHOWN_CD   VARCHAR(10)  NOT NULL,
    SHOWN_AT   VARCHAR(40)  NOT NULL,
    PRIMARY KEY (ROW_ID),
    KEY IDX_AQC_QID (QUERY_ID, ROW_ID),
    KEY IDX_AQC_REF (REF_KEY)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE ARCHIVE_ACT (
    ACT_ID        BIGINT       NOT NULL AUTO_INCREMENT,
    QUERY_ID      VARCHAR(40),
    KIND_CD       VARCHAR(10),
    REF_KEY       VARCHAR(200),
    ACTION_CD     VARCHAR(20)  NOT NULL,
    OUTCOME       VARCHAR(10)  NOT NULL,
    ACTOR_EMP_NO  VARCHAR(7),
    EMP_VERIFIED  SMALLINT     NOT NULL DEFAULT 0,
    SCREEN_ID     VARCHAR(30)  NOT NULL,
    BUTTON_ID     VARCHAR(30)  NOT NULL,
    UI_VALID      SMALLINT     NOT NULL DEFAULT 0,
    LOGGED_AT     VARCHAR(40)  NOT NULL,
    PRIMARY KEY (ACT_ID),
    KEY IDX_AQA_ACTOR (ACTOR_EMP_NO, ACT_ID),
    KEY IDX_AQA_REF (REF_KEY)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
