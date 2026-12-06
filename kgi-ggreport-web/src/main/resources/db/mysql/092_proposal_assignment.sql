-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (092) : 제안서 담당자 배정(결재형)·구간 열람 요청 (사용자 12-07)
-- 정본은 db/oracle/092_proposal_assignment.sql. 멱등하지 않다 — 091 뒤 한 번만(085·086·088~090 은 예약 번호 — 나중에 생기면 적용 순서가 092 보다 뒤가 된다, 표가 겹치지 않아 순서 무관).
-- 무엇: BID_IT_ASSIGNMENT 에 종류(IT/DS)·결재 요청 번호 칸, BID_IT_ASSIGN_LOG 에 결재 요청 번호 칸, 새 표 BID_PROPOSAL_REQ(배정·열람 요청 상태).
-- 사유·본문은 이 표에 없다(사유는 APPROVAL_REQUEST.PAYLOAD 에만). LEAD_SELF 즉시 반영은 요청 행이 없다.
-- 되돌리기(코드를 먼저 되돌린 뒤, 데이터 소멸, 운영 금지): DROP TABLE BID_PROPOSAL_REQ; ALTER TABLE BID_IT_ASSIGN_LOG DROP COLUMN REQ_ID; ALTER TABLE BID_IT_ASSIGNMENT DROP COLUMN REQ_ID, DROP COLUMN KIND_CD;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_IT_ASSIGNMENT
    ADD COLUMN KIND_CD VARCHAR(10) NOT NULL DEFAULT 'IT' AFTER EMP_NO,   -- IT / DS(디자이너)
    ADD COLUMN REQ_ID  BIGINT NULL AFTER RELEASED_AT;                    -- 반영한 결재 요청(직접 반영은 NULL)

ALTER TABLE BID_IT_ASSIGN_LOG ADD COLUMN REQ_ID BIGINT NULL AFTER CAUSE_CD;

CREATE TABLE BID_PROPOSAL_REQ (
    REQ_ID           BIGINT      NOT NULL,           -- = APPROVAL_REQUEST.REQ_ID
    BID_CASE_ID      VARCHAR(64) NOT NULL,
    KIND_CD          VARCHAR(12) NOT NULL,           -- ASSIGN_IT / ASSIGN_DS / VIEW
    SECTION_CD       VARCHAR(10) NULL,               -- VIEW 만: PREP(1구간) / AFTER(3구간)
    SUBJECT_EMP_NO   VARCHAR(7)  NOT NULL,           -- 배정 대상 / 열람 요청자
    REQUESTER_EMP_NO VARCHAR(7)  NOT NULL,
    APPROVER_EMP_NO  VARCHAR(7)  NOT NULL,           -- 상신 때 해석한 결재자(스냅샷)
    STATUS_CD        VARCHAR(10) NOT NULL,           -- PENDING / APPROVED / REJECTED / CANCELLED / REVOKED
    OPEN_KEY         VARCHAR(90) NULL,               -- 배정 'bid|A|emp'(PENDING 동안) · 열람 'bid|VP|emp'·'bid|VA|emp'(PENDING·APPROVED 동안)
    CREATED_AT       VARCHAR(40) NOT NULL,
    CLOSED_AT        VARCHAR(40) NULL,
    CLOSE_CAUSE_CD   VARCHAR(20) NULL,               -- APPROVAL / DEMO_SKIP / REJECT / CANCEL / ASSIGN_GONE / USER_RETIRED / USER_LOCKED / ROLE_CHANGE / ORG_CHANGE / APPROVER_GONE / REQUESTER_GONE
    PRIMARY KEY (REQ_ID),
    UNIQUE KEY UK_BPR_OPEN (OPEN_KEY),
    KEY IDX_BPR_CASE (BID_CASE_ID, KIND_CD, STATUS_CD),
    KEY IDX_BPR_SUBJ (SUBJECT_EMP_NO, STATUS_CD),
    KEY IDX_BPR_REQR (REQUESTER_EMP_NO, STATUS_CD),
    KEY IDX_BPR_APPR (APPROVER_EMP_NO, STATUS_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
