-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (080) : 조직 코드표 ORG_UNIT · USERS.ORG_UNIT_CD · 본부장 열람 부서 USER_ORG_SCOPE · 건의 부서 BID_CASE_DEPT
--   (조직 개편 사용자 12-02·12-03 Q6 '건의 부서 = 건을 만들 때의 부서로 고정')
-- 정본이 아니다. 정본은 db/oracle/080_org_unit.sql. 외래키·CHECK 없음(앱이 검증). 멱등하지 않다 — 079 뒤 한 번만.
-- 이 스크립트만으로 동작은 바뀌지 않는다. 스위치 ORG_MODE/ENFORCE 는 081 이 0 으로 넣고, 켜기는 운영 이행 절차(런북)·로컬 L02 뿐이다.
-- 배포 순서: DB 먼저, 서버 나중 — 서버의 USERS 조회가 ORG_UNIT 을 JOIN 한다(표 없이 올리면 전 화면 500).
-- 되돌리기(서버를 먼저 되돌린 뒤, 데이터 소멸): DROP TABLE BID_CASE_DEPT; DROP TABLE USER_ORG_SCOPE; DROP TABLE ORG_UNIT;
--   DROP INDEX IDX_USERS_ORG ON USERS; ALTER TABLE USERS DROP COLUMN ORG_UNIT_CD;
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE ORG_UNIT (
    UNIT_CD        VARCHAR(30)  NOT NULL,
    UNIT_NAME      VARCHAR(50)  NOT NULL,
    UNIT_LEVEL     VARCHAR(10)  NOT NULL,            -- GROUP / DEPT / TEAM
    PARENT_CD      VARCHAR(30),
    FUNC_CD        VARCHAR(10),                      -- SALES / IT (GROUP 은 NULL)
    WORKFLOW_OWNER SMALLINT     NOT NULL DEFAULT 0,  -- 1 = 옛 기관 워크플로(/approvals 부장 몫·게이트·최종 확정)를 맡는 부서(DEPT 하나)
    SORT_NO        SMALLINT     NOT NULL DEFAULT 0,
    ENABLED        SMALLINT     NOT NULL DEFAULT 1,  -- 폐기는 0(삭제 금지)
    UPDATED_AT     VARCHAR(40)  NOT NULL,
    UPDATED_BY     VARCHAR(7),
    PRIMARY KEY (UNIT_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE USERS ADD COLUMN ORG_UNIT_CD VARCHAR(30) NULL;
CREATE INDEX IDX_USERS_ORG ON USERS (ORG_UNIT_CD);

CREATE TABLE USER_ORG_SCOPE (                        -- 본부장(임원·본부장·DEPT_HEAD)만. 대표는 행 없이 전부.
    EMP_NO      VARCHAR(7)   NOT NULL,
    UNIT_CD     VARCHAR(30)  NOT NULL,               -- DEPT 단위만
    UPDATED_AT  VARCHAR(40)  NOT NULL,
    UPDATED_BY  VARCHAR(7),
    PRIMARY KEY (EMP_NO, UNIT_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BID_CASE_DEPT (                         -- 건의 부서(Q6) — 확정 때 고정, 사람이 부서를 옮겨도 바뀌지 않는다
    BID_CASE_ID VARCHAR(64)  NOT NULL,
    DEPT_CD     VARCHAR(30)  NOT NULL,
    BASIS_CD    VARCHAR(20)  NOT NULL,               -- CREATOR / REVIVE / BF_CONFIRMER / BF_ASSIGNEE / BF_MANUAL
    STAMPED_BY  VARCHAR(7),                          -- 백필은 NULL
    STAMPED_AT  VARCHAR(40)  NOT NULL,
    PRIMARY KEY (BID_CASE_ID),
    KEY IDX_BCD_DEPT (DEPT_CD)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
