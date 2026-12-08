-- =============================================================================
-- !!! 로컬 MySQL 전용 시험 표본 데이터 — '행사 일정 관리'(#/event-manage) 화면 확인용 !!!
-- !!! 회사 DB·Oracle·운영 DB에는 절대 넣지 않는다. 마이그레이션이 아니다(번호 없음). !!!
-- !!! 일정·장소·참석은 모두 가상이다. 보고서·화면 캡처를 외부에 내보내기 전에 되돌린다. !!!
--
-- 기관 24곳(시드 14 + 새 기관 10)에 올해 제안 준비 건(ORIGIN_CD=GOAL)과 행사 일정을 만든다.
-- 날짜는 실행일(CURDATE) 기준 상대값이다(아래 표의 2026-12-08 을 실행일로 옮기고 주말은 평일로 보정, 공휴일은 보지 않는다).
-- 표본 건(sample-evs-NN)에는 목표 기관 등록·단계 상태·현황판 체크·내부 마감일·제출서류 항목도 넣고, 관심 기관 3곳을 영업 계정마다 넣는다.
-- 첨부는 event_sched_sample_attach_mysql.sql(파일 해시가 필요해 evs_sample.mjs 가 이어 붙여 실행)에서 넣는다.
-- 실행은 evs_sample.cmd apply 를 쓴다(README.md).
-- 목표 건(BID_PREP GOAL, 취소 아님)이 이미 있는 기관은 새 건을 만들지 않고 가장 최근 건을 쓰며,
--   그 건에서 날짜(BID_PREP_PLAN)·행사 기록(BID_EVENT_SCHED)이 하나도 없는 행사에만 더한다. 대상 아님 단계와
--   이사회 자료가 있는 건의 이사회는 건너뛴다. 기존 행은 UPDATE·DELETE 하지 않는다.
-- 새 기관 10곳은 같은 이름이 이미 있으면 만들지 않고 그 기관을 쓴다.
-- 담당 영업은 USERS 의 영업팀(ACTIVE) 계정에서 고루 고른다(영업 부서 소속이 있는 사람 우선). 한 명도 없으면 새 건을 만들지 않는다.
-- 식별: 새 건 BID_CASE_ID 'sample-evs-NN', 새 기관 'sample-evs-...', 날짜·행사·단계 행 ACTOR_NAME='sample_evs'·BUTTON_ID='sample_evs'.
-- ⚠️ 목표 기관 등록(INST_BID_TARGET)이 들어가므로 목표/관심 기관 설정 화면과 성과 통계에 표본이 섞인다. 시연 뒤 되돌린다.
--   (tools/db/apply-mysql.mjs 로 적용하지 않는다)
-- 되돌리기: evs_sample.cmd undo
-- 두 번 실행해도 안전하다(이미 있는 건·행은 건너뛴다). 날짜를 새로 맞추려면 undo 뒤 apply.
-- =============================================================================
SET NAMES utf8mb4;
START TRANSACTION;

SET @today = CURDATE();
SET @shift = DATEDIFF(@today, '2026-12-08');
SET @year = YEAR(@today);
SET @at = CONCAT(DATE_FORMAT(DATE_SUB(@today, INTERVAL 7 DAY), '%Y-%m-%d'), 'T00:00:00.000000+00:00');

DROP TEMPORARY TABLE IF EXISTS EVS_INST;
CREATE TEMPORARY TABLE EVS_INST (
    NO             INT          NOT NULL,
    INSTITUTION_ID VARCHAR(64)  NOT NULL,
    NAME_KO        VARCHAR(100),            -- 새 기관만(시드 기관은 NULL)
    REGION_CODE    VARCHAR(20),
    TYPE           VARCHAR(50),
    BID            VARCHAR(64),             -- 행사를 붙일 건
    EMP_NO         VARCHAR(7),              -- 담당 영업
    DEPT_CD        VARCHAR(30),             -- 담당 영업의 영업 부서(없으면 NULL)
    IS_NEW         SMALLINT     NOT NULL DEFAULT 0,
    PRIMARY KEY (NO)
) DEFAULT CHARSET=utf8mb4;

INSERT INTO EVS_INST (NO, INSTITUTION_ID, NAME_KO, REGION_CODE, TYPE) VALUES
    ( 1, 'seongbuk',    NULL, NULL, NULL),
    ( 2, 'gangdong',    NULL, NULL, NULL),
    ( 3, 'dobong',      NULL, NULL, NULL),
    ( 4, 'dongdaemun',  NULL, NULL, NULL),
    ( 5, 'songpa',      NULL, NULL, NULL),
    ( 6, 'jungnang',    NULL, NULL, NULL),
    ( 7, 'dongjak',     NULL, NULL, NULL),
    ( 8, 'gangbuk',     NULL, NULL, NULL),
    ( 9, 'gwangjin',    NULL, NULL, NULL),
    (10, 'nowon',       NULL, NULL, NULL),
    (11, 'g2b-Z003969', NULL, NULL, NULL),
    (12, 'g2b-B552551', NULL, NULL, NULL),
    (13, 'g2b-B553022', NULL, NULL, NULL),
    (14, 'g2b-B554620', NULL, NULL, NULL),
    (15, 'sample-evs-cjnue',   '청주교육대학교',       '43', '대학'),
    (16, 'sample-evs-keca',    '한국전기공사협회',     '11', '공공기관'),
    (17, 'sample-evs-samil',   '삼일병원',             '11', '병원'),
    (18, 'sample-evs-airobot', '한국AI로봇산업협회',   '11', '공공기관'),
    (19, 'sample-evs-mirae',   '미래여성병원',         '11', '병원'),
    (20, 'sample-evs-kbuw',    '(사)시각장애인여성회', '11', '공공기관'),
    (21, 'sample-evs-paekche', '백제예술대학교',       '45', '대학'),
    (22, 'sample-evs-gjue',    '공주교육대학교',       '44', '대학'),
    (23, 'sample-evs-dongyang','동양미래대학교',       '11', '대학'),
    (24, 'sample-evs-tacss',   '자동차손해배상진흥원', '11', '공공기관');

-- 1) 새 기관 — 같은 id·같은 이름이 없을 때만
INSERT INTO INSTITUTIONS (INSTITUTION_ID, NAME_KO, REGION_CODE, TYPE, STAGE)
SELECT t.INSTITUTION_ID, t.NAME_KO, t.REGION_CODE, t.TYPE, 1
  FROM EVS_INST t
 WHERE t.NAME_KO IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM INSTITUTIONS i WHERE i.INSTITUTION_ID = t.INSTITUTION_ID OR i.NAME_KO = t.NAME_KO);

-- 같은 이름의 기관이 이미 있었으면 그 기관을 쓴다
UPDATE EVS_INST t
   SET t.INSTITUTION_ID = (SELECT MIN(i.INSTITUTION_ID) FROM INSTITUTIONS i WHERE i.NAME_KO = t.NAME_KO)
 WHERE t.NAME_KO IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM INSTITUTIONS i WHERE i.INSTITUTION_ID = t.INSTITUTION_ID)
   AND EXISTS (SELECT 1 FROM INSTITUTIONS i WHERE i.NAME_KO = t.NAME_KO);

-- 기관 표에 없는 시드 기관은 뺀다
DELETE FROM EVS_INST WHERE NOT EXISTS (SELECT 1 FROM INSTITUTIONS i WHERE i.INSTITUTION_ID = EVS_INST.INSTITUTION_ID);

-- 2) 담당 영업 후보 — 영업 부서 소속이 있는 영업팀 계정, 하나도 없으면 영업팀 계정 전체
DROP TEMPORARY TABLE IF EXISTS EVS_USER;
CREATE TEMPORARY TABLE EVS_USER (
    SEQ     INT         NOT NULL AUTO_INCREMENT,
    EMP_NO  VARCHAR(7)  NOT NULL,
    DEPT_CD VARCHAR(30),
    PRIMARY KEY (SEQ)
) DEFAULT CHARSET=utf8mb4;

INSERT INTO EVS_USER (EMP_NO, DEPT_CD)
SELECT u.EMP_NO, CASE WHEN o.UNIT_LEVEL = 'DEPT' THEN o.UNIT_CD ELSE p.UNIT_CD END
  FROM USERS u
  JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD AND o.FUNC_CD = 'SALES' AND o.ENABLED = 1
  LEFT JOIN ORG_UNIT p ON p.UNIT_CD = o.PARENT_CD AND p.UNIT_LEVEL = 'DEPT'
 WHERE u.ROLE = '영업팀' AND u.STATUS = 'ACTIVE'
 ORDER BY u.EMP_NO;

SET @ucnt = (SELECT COUNT(*) FROM EVS_USER);
INSERT INTO EVS_USER (EMP_NO, DEPT_CD)
SELECT u.EMP_NO, NULL FROM USERS u
 WHERE @ucnt = 0 AND u.ROLE = '영업팀' AND u.STATUS = 'ACTIVE'
 ORDER BY u.EMP_NO;
SET @ucnt = (SELECT COUNT(*) FROM EVS_USER);

UPDATE EVS_INST t JOIN EVS_USER u ON u.SEQ = MOD(t.NO - 1, @ucnt) + 1
   SET t.EMP_NO = u.EMP_NO, t.DEPT_CD = u.DEPT_CD;

-- 3) 이미 있는 목표 건(취소 아님) — 가장 최근 것
UPDATE EVS_INST t
   SET t.BID = (SELECT p.BID_CASE_ID FROM BID_PREP p
                 WHERE p.INSTITUTION_ID = t.INSTITUTION_ID AND p.ORIGIN_CD = 'GOAL' AND p.STATE_CD <> 'CANCELLED'
                 ORDER BY p.CONFIRMED_AT DESC, p.BID_CASE_ID LIMIT 1);

-- 이미 있는 표본 건(다시 실행)은 담당을 그 건의 확정자로 맞춘다
UPDATE EVS_INST t JOIN BID_PREP p ON p.BID_CASE_ID = t.BID
   SET t.EMP_NO = p.CONFIRMED_BY
 WHERE t.BID LIKE 'sample-evs-%';

-- 4) 없는 기관만 새 건
UPDATE EVS_INST t
   SET t.BID = CONCAT('sample-evs-', LPAD(t.NO, 2, '0')), t.IS_NEW = 1
 WHERE t.BID IS NULL AND t.EMP_NO IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM BID_CASES c WHERE c.BID_CASE_ID = CONCAT('sample-evs-', LPAD(t.NO, 2, '0')));

INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID, SCHEDULE_CONFIDENCE, LAST_SYNCED_AT, PARTICIPATION_STATUS,
                       PARTICIPATION_DECISION, RESEARCH_STATUS, SOURCE_SLUG)
SELECT t.BID, t.INSTITUTION_ID, '예상', @at, '검토중', '[]', '대기', 'sample_evs'
  FROM EVS_INST t WHERE t.IS_NEW = 1;

INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, OPENED_BY, OPENED_AT,
                      UPDATED_BY, UPDATED_AT, ORIGIN_CD)
SELECT t.BID, t.INSTITUTION_ID, 'IN_PROGRESS', t.EMP_NO, @at, t.EMP_NO, @at, t.EMP_NO, @at, 'GOAL'
  FROM EVS_INST t WHERE t.IS_NEW = 1;

INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT)
SELECT t.BID, t.DEPT_CD, 'CREATOR', t.EMP_NO, @at
  FROM EVS_INST t WHERE t.IS_NEW = 1 AND t.DEPT_CD IS NOT NULL;

INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT)
SELECT t.BID, 1, t.EMP_NO, @at, t.EMP_NO, @at FROM EVS_INST t WHERE t.IS_NEW = 1;

INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT)
SELECT t.BID, t.EMP_NO, 1, t.EMP_NO, @at FROM EVS_INST t WHERE t.IS_NEW = 1;

INSERT INTO BID_ASSIGN_LOG (BID_CASE_ID, ACTION_CD, TARGET_EMP_NO, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)
SELECT t.BID, 'ASSIGN', t.EMP_NO, 'sample_evs', t.EMP_NO, 0, @at FROM EVS_INST t WHERE t.IS_NEW = 1;

INSERT INTO BID_PREP_TASK (BID_CASE_ID, TASK_CD, SORT_NO, KIND_CD, JUDGE_CD, FACT_KEY, PRECOND_KEY, PREREQ_CD, COND_KEY, DONE_YN)
SELECT t.BID, d.TASK_CD, d.SORT_NO, d.KIND_CD, d.JUDGE_CD, d.FACT_KEY, d.PRECOND_KEY, d.PREREQ_CD, d.COND_KEY, 0
  FROM EVS_INST t JOIN PREP_TASK_DEF d ON d.ENABLED = 1
 WHERE t.IS_NEW = 1;

INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)
SELECT t.BID, 'CONFIRM', NULL, 'CONFIRMED', 'sample_evs', t.EMP_NO, 0, @at FROM EVS_INST t WHERE t.IS_NEW = 1;
INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)
SELECT t.BID, 'OPEN_START', 'CONFIRMED', 'IN_PROGRESS', 'sample_evs', t.EMP_NO, 0, @at FROM EVS_INST t WHERE t.IS_NEW = 1;

-- 5) 행사 값. PLAN_DATE NULL: TBD=1 은 '미정'(위원회·이사회), TBD=0 은 금리 승인 '대상' 표시만. 모두 평일.
DROP TEMPORARY TABLE IF EXISTS EVS_EV;
CREATE TEMPORARY TABLE EVS_EV (
    NO         INT         NOT NULL,
    EV         VARCHAR(20) NOT NULL,
    PLAN_DATE  VARCHAR(10),
    TBD        SMALLINT    NOT NULL,
    START_TIME VARCHAR(5),
    PLACE      VARCHAR(100),
    CEO        VARCHAR(8)  NOT NULL,
    EXEC_CD    VARCHAR(8)  NOT NULL,
    DEPT_ATT   VARCHAR(8)  NOT NULL,
    MEMO       VARCHAR(500),
    PRIMARY KEY (NO, EV)
) DEFAULT CHARSET=utf8mb4;

INSERT INTO EVS_EV (NO, EV, PLAN_DATE, TBD, START_TIME, PLACE, CEO, EXEC_CD, DEPT_ATT, MEMO) VALUES
    ( 1, 'FIN_COMMITTEE', '2026-11-10', 0, '10:00', '본점 12층 회의실',     'ABSENT', 'ATTEND', 'ATTEND', NULL),
    ( 1, 'BIZ_COMMITTEE', '2026-12-09', 0, '14:00', '본점 8층 소회의실',    'UNSET',  'ATTEND', 'UNSET',  '안건 자료 전날 배부'),
    ( 1, 'PT',            '2027-01-12', 0, '14:00', '성북구청 대회의실',    'ATTEND', 'ATTEND', 'ATTEND', '발표 20분, 질의 10분'),
    ( 2, 'RATE_PRE',      '2026-12-10', 0, '09:30', '본점 영업관리부',      'UNSET',  'UNSET',  'ABSENT', NULL),
    ( 2, 'BOARD',         '2026-12-23', 0, '15:00', '본점 이사회실',        'ATTEND', 'ATTEND', 'UNSET',  NULL),
    ( 3, 'BOARD',         '2026-11-26', 0, '15:00', '본점 이사회실',        'ATTEND', 'ABSENT', 'ABSENT', NULL),
    ( 3, 'PT',            '2026-12-16', 0, '10:00', '도봉구청 회의실',      'ABSENT', 'ATTEND', 'ATTEND', '노트북 반입 사전 신청'),
    ( 3, 'CEREMONY',      '2027-02-17', 0, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  NULL),
    ( 4, 'FIN_COMMITTEE', '2026-12-15', 0, '10:30', '본점 12층 회의실',     'UNSET',  'UNSET',  'UNSET',  NULL),
    ( 4, 'BIZ_COMMITTEE', NULL,         1, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  '일정 조율 중'),
    ( 5, 'PT',            '2026-11-24', 0, '14:30', '송파구청 대강당',      'ATTEND', 'ATTEND', 'ATTEND', NULL),
    ( 5, 'CEREMONY',      '2026-12-11', 0, '11:00', '송파구청 구청장실',    'ATTEND', 'ATTEND', 'ATTEND', '기념품 준비'),
    ( 6, 'RATE_PRE',      '2026-11-19', 0, '09:00', '본점 영업관리부',      'UNSET',  'UNSET',  'UNSET',  NULL),
    ( 6, 'BIZ_COMMITTEE', '2026-12-17', 0, '16:00', '본점 8층 소회의실',    'ABSENT', 'ATTEND', 'ABSENT', NULL),
    ( 6, 'PT',            '2027-01-20', 0, NULL,    '중랑구청',             'UNSET',  'UNSET',  'UNSET',  '시각 통보 대기'),
    ( 7, 'FIN_COMMITTEE', '2026-12-08', 0, '16:00', '본점 12층 회의실',     'ABSENT', 'ATTEND', 'ATTEND', NULL),
    ( 7, 'BOARD',         '2027-01-27', 0, '15:00', '본점 이사회실',        'ATTEND', 'ATTEND', 'UNSET',  NULL),
    ( 8, 'BOARD',         NULL,         1, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  NULL),
    ( 8, 'RATE_PRE',      NULL,         0, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  NULL),
    ( 8, 'PT',            '2027-02-03', 0, '10:00', '강북구청 기획상황실',  'UNSET',  'ATTEND', 'ATTEND', NULL),
    ( 9, 'BIZ_COMMITTEE', '2026-11-17', 0, '14:00', '본점 8층 소회의실',    'UNSET',  'ABSENT', 'ABSENT', NULL),
    ( 9, 'CEREMONY',      '2027-01-07', 0, '11:00', '광진구청 구청장실',    'ATTEND', 'UNSET',  'ATTEND', NULL),
    (10, 'FIN_COMMITTEE', '2026-12-22', 0, NULL,    '본점 12층 회의실',     'UNSET',  'UNSET',  'UNSET',  NULL),
    (10, 'PT',            '2027-02-24', 0, '15:00', '노원구청 소강당',      'ATTEND', 'ATTEND', 'UNSET',  NULL),
    (11, 'RATE_PRE',      '2026-12-14', 0, '09:30', '본점 영업관리부',      'UNSET',  'UNSET',  'UNSET',  NULL),
    (11, 'PT',            '2027-01-14', 0, '13:30', '전북대학교병원 본관 회의실', 'ABSENT', 'ATTEND', 'ATTEND', '수의계약 제안 설명'),
    (11, 'CEREMONY',      '2027-02-26', 0, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  NULL),
    (12, 'PT',            '2026-12-10', 0, '10:00', '진천 본원 2층 회의실', 'UNSET',  'ABSENT', 'ATTEND', NULL),
    (12, 'CEREMONY',      '2027-01-19', 0, '11:00', '진천 본원 원장실',     'ABSENT', 'ATTEND', 'ATTEND', NULL),
    (13, 'BOARD',         '2026-12-18', 0, '15:00', '본점 이사회실',        'ATTEND', 'ATTEND', 'ABSENT', NULL),
    (13, 'PT',            '2027-01-05', 0, '14:00', '세종 연구원 대회의실', 'UNSET',  'UNSET',  'UNSET',  NULL),
    (14, 'FIN_COMMITTEE', NULL,         1, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  NULL),
    (14, 'PT',            '2027-02-10', 0, '10:30', '세종 본원 회의실',     'UNSET',  'ATTEND', 'UNSET',  NULL),
    (15, 'RATE_PRE',      '2026-11-30', 0, '09:00', '본점 영업관리부',      'UNSET',  'UNSET',  'UNSET',  NULL),
    (15, 'CEREMONY',      '2026-12-21', 0, '11:00', '대학본부 총장실',      'ABSENT', 'ATTEND', 'ATTEND', NULL),
    (16, 'FIN_COMMITTEE', '2026-11-12', 0, '10:00', '본점 12층 회의실',     'UNSET',  'ATTEND', 'UNSET',  NULL),
    (16, 'PT',            '2026-12-15', 0, '15:00', '협회 회관 3층 회의실', 'UNSET',  'ABSENT', 'ATTEND', NULL),
    (17, 'BIZ_COMMITTEE', '2027-01-11', 0, '14:00', '본점 8층 소회의실',    'UNSET',  'UNSET',  'UNSET',  NULL),
    (17, 'CEREMONY',      '2027-02-15', 0, '12:00', '병원 별관 회의실',     'UNSET',  'UNSET',  'ATTEND', '오찬 겸'),
    (18, 'BOARD',         '2027-02-22', 0, NULL,    '본점 이사회실',        'UNSET',  'UNSET',  'UNSET',  NULL),
    (18, 'RATE_PRE',      NULL,         0, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  '금리 조건 확인 후 날짜 결정'),
    (19, 'PT',            '2026-12-02', 0, '12:30', '병원 5층 회의실',      'ABSENT', 'ABSENT', 'ATTEND', NULL),
    (19, 'CEREMONY',      '2027-01-28', 0, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  NULL),
    (20, 'RATE_PRE',      '2027-01-04', 0, '10:00', '본점 영업관리부',      'UNSET',  'UNSET',  'UNSET',  NULL),
    (20, 'CEREMONY',      '2027-02-01', 0, '14:00', '여성회 사무실',        'ABSENT', 'UNSET',  'ATTEND', '점자 안내문 준비'),
    (21, 'BIZ_COMMITTEE', '2026-12-11', 0, '10:00', '본점 8층 소회의실',    'UNSET',  'ATTEND', 'UNSET',  NULL),
    (21, 'PT',            '2027-01-22', 0, '11:00', '대학 본관 세미나실',   'UNSET',  'UNSET',  'UNSET',  NULL),
    (22, 'FIN_COMMITTEE', '2027-01-06', 0, '10:00', '본점 12층 회의실',     'UNSET',  'UNSET',  'UNSET',  NULL),
    (22, 'BOARD',         '2027-02-18', 0, '15:00', '본점 이사회실',        'ATTEND', 'ATTEND', 'ABSENT', NULL),
    (23, 'RATE_PRE',      '2026-12-24', 0, NULL,    NULL,                   'UNSET',  'UNSET',  'UNSET',  NULL),
    (23, 'PT',            '2027-01-13', 0, '16:00', '대학 3호관 회의실',    'UNSET',  'ATTEND', 'ATTEND', NULL),
    (24, 'BIZ_COMMITTEE', '2027-02-04', 0, '14:00', '본점 8층 소회의실',    'UNSET',  'UNSET',  'UNSET',  NULL),
    (24, 'BOARD',         '2027-02-25', 0, '15:00', '본점 이사회실',        'UNSET',  'UNSET',  'UNSET',  NULL);

-- 위 날짜(기준 2026-12-08)를 실행일로 옮긴다. 주말이면 지난 일정은 금요일로, 오늘 이후 일정은 월요일로.
UPDATE EVS_EV
   SET PLAN_DATE = DATE_FORMAT(DATE_ADD(DATE_ADD(PLAN_DATE, INTERVAL @shift DAY), INTERVAL
           CASE WEEKDAY(DATE_ADD(PLAN_DATE, INTERVAL @shift DAY))
                WHEN 5 THEN IF(PLAN_DATE < '2026-12-08', -1, 2)
                WHEN 6 THEN IF(PLAN_DATE < '2026-12-08', -2, 1)
                ELSE 0 END DAY), '%Y-%m-%d')
 WHERE PLAN_DATE IS NOT NULL;

-- 6) 실제로 넣을 수 있는 행사만 고른다(기존 기록이 있는 행사·대상 아님 단계는 제외)
SET @dept1 = (SELECT UNIT_CD FROM ORG_UNIT WHERE UNIT_LEVEL = 'DEPT' AND FUNC_CD = 'SALES' AND ENABLED = 1 ORDER BY SORT_NO, UNIT_CD LIMIT 1);

DROP TEMPORARY TABLE IF EXISTS EVS_PUT;
CREATE TEMPORARY TABLE EVS_PUT DEFAULT CHARSET=utf8mb4 AS
SELECT t.BID, t.EMP_NO, t.IS_NEW, e.EV, e.PLAN_DATE, e.TBD, e.START_TIME, e.PLACE, e.CEO, e.EXEC_CD,
       CASE WHEN e.DEPT_ATT = 'ATTEND' AND COALESCE(t.DEPT_CD, @dept1) IS NULL THEN 'UNSET' ELSE e.DEPT_ATT END AS DEPT_ATT,
       CASE WHEN e.DEPT_ATT = 'ATTEND' THEN COALESCE(t.DEPT_CD, @dept1) END AS DEPT_CDS,
       e.MEMO
  FROM EVS_INST t JOIN EVS_EV e ON e.NO = t.NO
 WHERE t.BID IS NOT NULL AND t.EMP_NO IS NOT NULL
   AND (e.PLAN_DATE IS NOT NULL OR e.TBD = 1 OR t.IS_NEW = 1)
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_PLAN x WHERE x.BID_CASE_ID = t.BID AND x.STEP_CD = e.EV)
   AND NOT EXISTS (SELECT 1 FROM BID_EVENT_SCHED x WHERE x.BID_CASE_ID = t.BID AND x.EVENT_CD = e.EV)
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_STAGE x WHERE x.BID_CASE_ID = t.BID AND x.STEP_CD = e.EV
                      AND (x.HOLD_CD = 'NON_TARGET' OR x.ACTOR_NAME = 'sample_evs'))
   AND NOT (e.EV = 'BOARD' AND EXISTS (SELECT 1 FROM BOARD_MATERIAL m WHERE m.BID_CASE_ID = t.BID));

-- 단계 '대상' 표시 — 새 건의 위원회·금리 승인·이사회만(기존 건의 단계 기록은 만들지 않는다)
INSERT INTO BID_PREP_STAGE (BID_CASE_ID, STEP_CD, REV_NO, CHANGE_CD, HOLD_CD, DONE_YN, ACTOR_EMP_NO, ACTOR_NAME,
                            EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT)
SELECT p.BID, p.EV, 1, 'HOLD', 'TARGET', 0, p.EMP_NO, 'sample_evs', 0, 'sample', 'sample_evs', 0, @at
  FROM EVS_PUT p
 WHERE p.IS_NEW = 1 AND p.EV IN ('FIN_COMMITTEE', 'RATE_PRE', 'BIZ_COMMITTEE', 'BOARD');

-- 날짜 정본(077) — 금리 승인은 TARGET, 그 밖은 EVENT
INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,
                           SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN)
SELECT p.BID, p.EV, 1, CASE WHEN p.EV = 'RATE_PRE' THEN 'TARGET' ELSE 'EVENT' END, p.PLAN_DATE, p.EMP_NO, 'sample_evs', 0,
       'sample', 'sample_evs', 0, @at, p.TBD
  FROM EVS_PUT p
 WHERE p.PLAN_DATE IS NOT NULL OR p.TBD = 1;

-- 시각·장소·참석·메모(094) — 값이 하나라도 있는 행사만
INSERT INTO BID_EVENT_SCHED (BID_CASE_ID, EVENT_CD, REV_NO, START_TIME, PLACE, ATTEND_CEO_CD, ATTEND_EXEC_CD, ATTEND_DEPT_CD,
                             ATTEND_DEPT_CDS, MEMO, CHANGED_CD, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED, SCREEN_ID,
                             BUTTON_ID, UI_VALID, SAVED_AT)
SELECT p.BID, p.EV, 1, p.START_TIME, p.PLACE, p.CEO, p.EXEC_CD, p.DEPT_ATT,
       CASE WHEN p.DEPT_ATT = 'ATTEND' THEN p.DEPT_CDS END, p.MEMO,
       CONCAT_WS(',', IF(p.START_TIME IS NULL, NULL, 'TIME'), IF(p.PLACE IS NULL, NULL, 'PLACE'),
                 IF(p.CEO = 'UNSET', NULL, 'ATTEND_CEO'), IF(p.EXEC_CD = 'UNSET', NULL, 'ATTEND_EXEC'),
                 IF(p.DEPT_ATT = 'UNSET', NULL, 'ATTEND_DEPT'), IF(p.MEMO IS NULL, NULL, 'MEMO')),
       p.EMP_NO, 'sample_evs', 0, 'sample', 'sample_evs', 0, @at
  FROM EVS_PUT p
 WHERE p.START_TIME IS NOT NULL OR p.PLACE IS NOT NULL OR p.MEMO IS NOT NULL
    OR p.CEO <> 'UNSET' OR p.EXEC_CD <> 'UNSET' OR p.DEPT_ATT <> 'UNSET';

-- =============================================================================
-- 7) 화면 보강 — 표본 건(sample-evs-NN)에만. 기존 건·기존 행은 건드리지 않는다.
--    WON 선정 뒤 후속 / SUB 제출 완료 / WRITE 제안서 작성 중 / ABLE 작성 가능 / EARLY 초기
-- =============================================================================
DROP TEMPORARY TABLE IF EXISTS EVS_GRP;
CREATE TEMPORARY TABLE EVS_GRP (NO INT NOT NULL, GRP VARCHAR(6) NOT NULL, DUE_OFF INT, PRIMARY KEY (NO)) DEFAULT CHARSET=utf8mb4;
INSERT INTO EVS_GRP (NO, GRP, DUE_OFF) VALUES
    (5, 'WON', -20), (9, 'WON', -25), (15, 'WON', -12), (12, 'SUB', -6), (19, 'SUB', -10),
    (1, 'WRITE', 2), (3, 'WRITE', 6), (7, 'WRITE', -1), (13, 'WRITE', 14), (16, 'WRITE', 3), (23, 'WRITE', 25),
    (2, 'ABLE', 20), (6, 'ABLE', 30), (10, 'ABLE', 45), (21, 'ABLE', 28),
    (4, 'EARLY', NULL), (8, 'EARLY', NULL), (11, 'EARLY', NULL), (14, 'EARLY', NULL), (17, 'EARLY', NULL),
    (18, 'EARLY', NULL), (20, 'EARLY', NULL), (22, 'EARLY', NULL), (24, 'EARLY', NULL);

-- FRESH = 보강 전이고 화면에서 손대지 않은 표본 건(상태·체크·과제는 이때만 넣는다)
DROP TEMPORARY TABLE IF EXISTS EVS_S;
CREATE TEMPORARY TABLE EVS_S DEFAULT CHARSET=utf8mb4 AS
SELECT t.NO, t.BID, t.INSTITUTION_ID, t.EMP_NO, COALESCE(u.NAME, t.EMP_NO) AS EMP_NAME, g.GRP, g.DUE_OFF,
       CASE WHEN p.STATE_CD = 'IN_PROGRESS'
             AND NOT EXISTS (SELECT 1 FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = t.BID)
             AND NOT EXISTS (SELECT 1 FROM BID_PREP_LOG l WHERE l.BID_CASE_ID = t.BID
                              AND l.EVENT_CD NOT IN ('CONFIRM', 'OPEN_START', 'AUTO_DONE', 'AUTO_UNDONE'))
            THEN 1 ELSE 0 END AS FRESH
  FROM EVS_INST t
  JOIN EVS_GRP g ON g.NO = t.NO
  JOIN BID_PREP p ON p.BID_CASE_ID = t.BID
  LEFT JOIN USERS u ON u.EMP_NO = t.EMP_NO
 WHERE t.BID LIKE 'sample-evs-%';

-- 7-1) 건 상태
UPDATE BID_PREP p JOIN EVS_S s ON s.BID = p.BID_CASE_ID
   SET p.STATE_CD = IF(s.GRP = 'ABLE', 'WRITABLE', 'WRITING'),
       p.WRITE_BY = IF(s.GRP = 'ABLE', NULL, s.EMP_NO),
       p.WRITE_AT = IF(s.GRP = 'ABLE', NULL, @at)
 WHERE s.FRESH = 1 AND s.GRP <> 'EARLY';

INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)
SELECT s.BID, 'WRITE_START', 'WRITABLE', 'WRITING', 'sample_evs', s.EMP_NO, 0, @at
  FROM EVS_S s WHERE s.FRESH = 1 AND s.GRP IN ('WRITE', 'SUB', 'WON');

-- 7-2) 현황판 체크. 아직 오지 않았거나 '미정'인 행사 칸은 넣지 않는다.
DROP TEMPORARY TABLE IF EXISTS EVS_CK;
CREATE TEMPORARY TABLE EVS_CK (GRP VARCHAR(6) NOT NULL, COL_CD VARCHAR(20) NOT NULL, MARK_CD VARCHAR(20) NOT NULL,
    PRIMARY KEY (GRP, COL_CD)) DEFAULT CHARSET=utf8mb4;
INSERT INTO EVS_CK (GRP, COL_CD, MARK_CD) VALUES
    ('ABLE', 'NOTICE_CHECK', 'DONE'), ('ABLE', 'FIN_COMMITTEE', 'DONE'), ('ABLE', 'BIZ_COMMITTEE', 'IN_PROGRESS'),
    ('ABLE', 'BOARD_SECRETARIAT', 'IN_PROGRESS'),
    ('WRITE', 'NOTICE_CHECK', 'DONE'), ('WRITE', 'FIN_COMMITTEE', 'DONE'), ('WRITE', 'BIZ_COMMITTEE', 'DONE'),
    ('WRITE', 'BOARD_SECRETARIAT', 'DONE'), ('WRITE', 'BOARD_AUDIT', 'IN_PROGRESS'), ('WRITE', 'BOARD_COMPLIANCE', 'IN_PROGRESS'),
    ('WRITE', 'PRESENT_DOC', 'IN_PROGRESS'), ('WRITE', 'SUBMIT_DOCS', 'IN_PROGRESS'),
    ('SUB', 'NOTICE_CHECK', 'DONE'), ('SUB', 'FIN_COMMITTEE', 'DONE'), ('SUB', 'BIZ_COMMITTEE', 'DONE'),
    ('SUB', 'BOARD_SECRETARIAT', 'DONE'), ('SUB', 'BOARD_AUDIT', 'DONE'), ('SUB', 'BOARD_COMPLIANCE', 'DONE'),
    ('SUB', 'PRESENT_DOC', 'DONE'), ('SUB', 'SUBMIT_DOCS', 'DONE'), ('SUB', 'SUBMIT_MONITOR', 'DONE'),
    ('SUB', 'SUBMIT_PROPERTY', 'DONE'), ('SUB', 'PROPOSAL_SUBMIT', 'DONE'), ('SUB', 'SUBMIT_DATE', 'DONE'), ('SUB', 'PT', 'DONE'),
    ('WON', 'NOTICE_CHECK', 'DONE'), ('WON', 'FIN_COMMITTEE', 'DONE'), ('WON', 'BIZ_COMMITTEE', 'DONE'),
    ('WON', 'BOARD_SECRETARIAT', 'DONE'), ('WON', 'BOARD_AUDIT', 'DONE'), ('WON', 'BOARD_COMPLIANCE', 'DONE'),
    ('WON', 'PRESENT_DOC', 'DONE'), ('WON', 'SUBMIT_DOCS', 'DONE'), ('WON', 'SUBMIT_MONITOR', 'DONE'),
    ('WON', 'SUBMIT_PROPERTY', 'DONE'), ('WON', 'PROPOSAL_SUBMIT', 'DONE'), ('WON', 'SUBMIT_DATE', 'DONE'), ('WON', 'PT', 'DONE'),
    ('WON', 'RESULT', 'WON'), ('WON', 'PRIORITY_NEGO', 'DONE'), ('WON', 'AGREE_LEGAL', 'IN_PROGRESS'),
    ('EARLY', 'NOTICE_CHECK', 'DONE');

INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,
                            EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT)
SELECT s.BID, k.COL_CD, 1, k.MARK_CD, NULL,
       COALESCE((SELECT MAX(x.PLAN_DATE) FROM BID_PREP_PLAN x WHERE x.BID_CASE_ID = s.BID
                    AND x.STEP_CD = IF(k.COL_CD LIKE 'BOARD%', 'BOARD', k.COL_CD) AND x.PLAN_DATE < DATE_FORMAT(@today, '%Y-%m-%d')),
                DATE_FORMAT(DATE_SUB(@today, INTERVAL 5 DAY), '%Y-%m-%d')),
       s.EMP_NO, s.EMP_NAME, 0, 'sample', 'sample_evs', 0, @at
  FROM EVS_S s JOIN EVS_CK k ON k.GRP = s.GRP
 WHERE s.FRESH = 1
   AND (s.GRP <> 'EARLY' OR MOD(s.NO, 2) = 0)
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_PLAN x WHERE x.BID_CASE_ID = s.BID
                      AND x.STEP_CD = IF(k.COL_CD LIKE 'BOARD%', 'BOARD', k.COL_CD)
                      AND (x.DATE_TBD_YN = 1 OR x.PLAN_DATE >= DATE_FORMAT(@today, '%Y-%m-%d')));

-- 7-3) 직접 체크 과제(T1 기관 정보 요약·T2 기관장 프로필)
UPDATE BID_PREP_TASK t JOIN EVS_S s ON s.BID = t.BID_CASE_ID
   SET t.DONE_YN = 1, t.DONE_BY = s.EMP_NO, t.DONE_AT = @at
 WHERE s.FRESH = 1 AND t.DONE_YN = 0 AND t.JUDGE_CD = 'MANUAL'
   AND ((t.TASK_CD = 'T1' AND s.GRP <> 'EARLY') OR (t.TASK_CD = 'T2' AND s.GRP IN ('WRITE', 'SUB', 'WON')));

-- 7-4) 제안서 내부 마감일(임박·지연이 섞이게)
INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,
                           SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN)
SELECT s.BID, 'PROPOSAL', 1, 'TARGET', DATE_FORMAT(DATE_ADD(@today, INTERVAL s.DUE_OFF DAY), '%Y-%m-%d'),
       s.EMP_NO, 'sample_evs', 0, 'sample', 'sample_evs', 0, @at, 0
  FROM EVS_S s
 WHERE s.DUE_OFF IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_PLAN x WHERE x.BID_CASE_ID = s.BID AND x.STEP_CD = 'PROPOSAL');

-- 7-5) 제출서류 항목
DROP TEMPORARY TABLE IF EXISTS EVS_DOC;
CREATE TEMPORARY TABLE EVS_DOC (SORT_NO INT NOT NULL, DOC_NAME VARCHAR(100) NOT NULL, PRIMARY KEY (SORT_NO)) DEFAULT CHARSET=utf8mb4;
INSERT INTO EVS_DOC VALUES (1, '제안서'), (2, '사업자등록증 사본'), (3, '재무제표'), (4, '확약서');

DROP TEMPORARY TABLE IF EXISTS EVS_DOCCASE;
CREATE TEMPORARY TABLE EVS_DOCCASE DEFAULT CHARSET=utf8mb4 AS
SELECT s.BID, s.EMP_NO, s.GRP FROM EVS_S s
 WHERE s.GRP <> 'EARLY' AND NOT EXISTS (SELECT 1 FROM BID_PREP_DOC_ITEM i WHERE i.BID_CASE_ID = s.BID);

INSERT INTO BID_PREP_DOC_ITEM (BID_CASE_ID, SORT_NO, DOC_NAME, KIND_CD, COPIES, MEMO, SRC_CD, SRC_NOTE, VALID_YN, REV_NO,
                               CREATED_BY, CREATED_AT, CREATED_VERIFIED, CHECKED_YN, CHECKED_BY, CHECKED_AT)
SELECT c.BID, d.SORT_NO, d.DOC_NAME, 'REQ', 1, '샘플·시험용', 'MANUAL', 'sample_evs', 1, 1, c.EMP_NO, @at, 0,
       IF(c.GRP IN ('SUB', 'WON') OR (c.GRP = 'WRITE' AND d.SORT_NO <= 2), 1, 0),
       IF(c.GRP IN ('SUB', 'WON') OR (c.GRP = 'WRITE' AND d.SORT_NO <= 2), c.EMP_NO, NULL),
       IF(c.GRP IN ('SUB', 'WON') OR (c.GRP = 'WRITE' AND d.SORT_NO <= 2), @at, NULL)
  FROM EVS_DOCCASE c CROSS JOIN EVS_DOC d;

-- 7-6) 올해 목표 기관 등록 — 올해 살아 있는 목표가 없는 기관만, 표본 건에 연결
INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, TARGET_YEAR, TAG_CD, MEMO, OWNER_EMP_NO, OWNER_NAME,
        EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, KIND_CD, AIM_RANK_CD, BID_CASE_ID)
SELECT s.INSTITUTION_ID,
       COALESCE((SELECT MAX(m.TARGET_NO) FROM INST_BID_TARGET m WHERE m.INSTITUTION_ID = s.INSTITUTION_ID), 0) + 1,
       1, 'SAVE', @year, ELT(MOD(s.NO, 4) + 1, 'RETAIN', 'NEW', 'RETAIN_PRIVATE', 'NEW_PRIVATE'), '샘플·시험용', s.EMP_NO, s.EMP_NAME,
       s.EMP_NO, s.EMP_NAME, 0, 'sample', 'sample_evs', 0, @at, 'GOAL', IF(MOD(s.NO, 3) = 0, NULL, 'SINGLE'), s.BID
  FROM EVS_S s
 WHERE NOT EXISTS (SELECT 1 FROM INST_BID_TARGET b WHERE b.BID_CASE_ID = s.BID)
   AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID = s.INSTITUTION_ID AND b.KIND_CD = 'GOAL'
                      AND b.TARGET_YEAR = @year AND b.ACTION_CD <> 'CANCEL'
                      AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID = b.INSTITUTION_ID
                                         AND n.TARGET_NO = b.TARGET_NO AND n.REV_NO > b.REV_NO));

-- 7-7) 관심 기관 3곳(목표·제안 기록이 없는 기관) — 관심은 사람별이라 영업 계정마다 한 줄. 한 번만.
SET @watched = (SELECT COUNT(*) FROM INST_BID_TARGET WHERE BUTTON_ID = 'sample_evs' AND KIND_CD = 'WATCH');
DROP TEMPORARY TABLE IF EXISTS EVS_W;
CREATE TEMPORARY TABLE EVS_W DEFAULT CHARSET=utf8mb4 AS
SELECT i.INSTITUTION_ID FROM INSTITUTIONS i
 WHERE @watched = 0
   AND NOT EXISTS (SELECT 1 FROM EVS_INST t WHERE t.INSTITUTION_ID = i.INSTITUTION_ID)
   AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID = i.INSTITUTION_ID)
   AND NOT EXISTS (SELECT 1 FROM BID_PREP p WHERE p.INSTITUTION_ID = i.INSTITUTION_ID)
 ORDER BY i.INSTITUTION_ID
 LIMIT 3;

INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, TARGET_YEAR, TAG_CD, MEMO,
        EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, KIND_CD, WATCH_EMP_NO)
SELECT w.INSTITUTION_ID, ROW_NUMBER() OVER (PARTITION BY w.INSTITUTION_ID ORDER BY u.EMP_NO), 1, 'SAVE', NULL, NULL, '샘플·시험용',
       u.EMP_NO, u.NAME, 0, 'sample', 'sample_evs', 0, @at, 'WATCH', u.EMP_NO
  FROM EVS_W w CROSS JOIN USERS u
 WHERE u.ROLE IN ('영업팀', '영업팀장', '영업부장') AND u.STATUS = 'ACTIVE';

COMMIT;

SELECT (SELECT COUNT(*) FROM INST_BID_TARGET WHERE BUTTON_ID = 'sample_evs' AND KIND_CD = 'GOAL') AS 목표_등록,
       (SELECT COUNT(*) FROM INST_BID_TARGET WHERE BUTTON_ID = 'sample_evs' AND KIND_CD = 'WATCH') AS 관심_등록,
       (SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BUTTON_ID = 'sample_evs') AS 체크_행,
       (SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE SRC_NOTE = 'sample_evs') AS 제출서류_행;

-- 확인: 처음 실행(기존 목표 건이 없을 때) 기대 = 대상_기관 24, 새_건 24, 날짜_행 66(행사 51 + 내부 마감 15), 행사_기록_행 46, 담당_영업_수는 계정에 따라.
SELECT (SELECT COUNT(*) FROM EVS_INST) AS 대상_기관,
       (SELECT COUNT(*) FROM BID_PREP WHERE BID_CASE_ID LIKE 'sample-evs-%') AS 새_건,
       (SELECT COUNT(*) FROM BID_PREP_PLAN WHERE ACTOR_NAME = 'sample_evs' AND BUTTON_ID = 'sample_evs') AS 날짜_행,
       (SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE ACTOR_NAME = 'sample_evs' AND BUTTON_ID = 'sample_evs') AS 행사_기록_행,
       (SELECT COUNT(DISTINCT EMP_NO) FROM BID_ASSIGNMENT WHERE BID_CASE_ID LIKE 'sample-evs-%') AS 담당_영업_수;
-- 기존 목표 건을 쓴 기관(있으면 그 건의 상세에도 표본 날짜가 보인다)
SELECT INSTITUTION_ID AS 기존_건을_쓴_기관, BID AS 건 FROM EVS_INST WHERE IS_NEW = 0 AND BID IS NOT NULL AND BID NOT LIKE 'sample-evs-%';

DROP TEMPORARY TABLE IF EXISTS EVS_W;
DROP TEMPORARY TABLE IF EXISTS EVS_DOCCASE;
DROP TEMPORARY TABLE IF EXISTS EVS_DOC;
DROP TEMPORARY TABLE IF EXISTS EVS_CK;
DROP TEMPORARY TABLE IF EXISTS EVS_S;
DROP TEMPORARY TABLE IF EXISTS EVS_GRP;
DROP TEMPORARY TABLE IF EXISTS EVS_PUT;
DROP TEMPORARY TABLE IF EXISTS EVS_EV;
DROP TEMPORARY TABLE IF EXISTS EVS_USER;
DROP TEMPORARY TABLE IF EXISTS EVS_INST;
