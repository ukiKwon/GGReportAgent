-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (122) : PT(제안발표) 담당자 BID_PT_OWNER / BID_PT_OWNER_LOG (사용자 12-20)
-- ⚠️ 정본이 아니다(정본 db/oracle/122_pt_owner.sql). ⚠️ 멱등하지 않다 — 121 뒤 한 번만. 적용 뒤 고치지 않는다.
-- 결재 없음. 바꾸는 사람 = 그 건 활성 담당(BID_ASSIGNMENT) — 서버 규칙. 이 표의 활성 행은 어떤 열람·쓰기 권한도 주지 않는다(표시 전용).
-- BID_IT_ASSIGNMENT 에 종류를 더하지 않고 따로 둔다 — 그 표의 활성 행은 제안서 열람·작업함 근거라 섞이면 권한이 샌다.
-- 배포 순서: DB 먼저, 서버 나중 — 122 없이 새 서버를 올리면 PT 담당자 끝점이 500(기관 상세·주요 일정은 그 칸만 비우고 뜬다).
-- 되돌리기(서버 먼저, 데이터 소멸, 운영 금지): DROP TABLE BID_PT_OWNER_LOG; DROP TABLE BID_PT_OWNER;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE BID_PT_OWNER (
    BID_CASE_ID  VARCHAR(64)  NOT NULL,
    EMP_NO       VARCHAR(7)   NOT NULL,
    ACTIVE_YN    SMALLINT     NOT NULL DEFAULT 1,
    ADDED_BY     VARCHAR(7)   NOT NULL,
    ADDED_AT     VARCHAR(40)  NOT NULL,
    REMOVED_BY   VARCHAR(7),
    REMOVED_AT   VARCHAR(40),
    PRIMARY KEY (BID_CASE_ID, EMP_NO),
    KEY IDX_BPO_EMP (EMP_NO, ACTIVE_YN)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BID_PT_OWNER_LOG (                      -- 추가 전용. 사유·본문·이름 없음
    LOG_ID        BIGINT       NOT NULL AUTO_INCREMENT,
    BID_CASE_ID   VARCHAR(64)  NOT NULL,
    ACTION_CD     VARCHAR(20)  NOT NULL,             -- PT_OWNER_ADD / PT_OWNER_DEL
    TARGET_EMP_NO VARCHAR(7)   NOT NULL,
    ACTOR_EMP_NO  VARCHAR(7)   NOT NULL,
    EMP_VERIFIED  SMALLINT     NOT NULL DEFAULT 0,   -- 0 = X-Emp-No 자기신고
    SCREEN_ID     VARCHAR(30)  NOT NULL,
    BUTTON_ID     VARCHAR(30)  NOT NULL,
    UI_VALID      SMALLINT     NOT NULL DEFAULT 0,
    CAUSE_CD      VARCHAR(20)  NOT NULL DEFAULT 'MANUAL',
    LOGGED_AT     VARCHAR(40)  NOT NULL,
    PRIMARY KEY (LOG_ID),
    KEY IDX_BPOL_CASE (BID_CASE_ID, LOG_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
