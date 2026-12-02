-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (078) : BID_PREP 출처 칸(ORIGIN_CD·ORIGIN_EMP_NO) + 코드 3행 (정본 db/oracle/078_prep_origin.sql — 규칙·되돌리기는 정본 헤더)
-- ⚠️ 정본이 아니다. ⚠️ 멱등하지 않다 — 077 뒤 한 번만. 이미 077 까지 적용한 DB: 이 파일만 한 번. 적용 뒤 고치지 않는다(체크섬).
-- ⚠️ 적용 전 확인: SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_ORIGIN';  -- 0
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지 — 적용 기록이 어긋난다)
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP
    ADD COLUMN ORIGIN_CD VARCHAR(10) NOT NULL DEFAULT 'GOAL',
    ADD COLUMN ORIGIN_EMP_NO VARCHAR(7) NULL,
    ADD KEY IDX_BP_ORIGIN (ORIGIN_CD, ORIGIN_EMP_NO);

-- [INSERT 블록 시작 — Oracle 078 과 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_ORIGIN', 'GOAL', '목표 기관', 1, 1, '2026-12-01T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_ORIGIN', 'WATCH', '관심 기관', 2, 1, '2026-12-01T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'WATCH_TO_GOAL', '관심 기관 건을 목표 건으로 전환', 31, 1, '2026-12-01T00:00:00+09:00');
-- [INSERT 블록 끝 — 3행]
COMMIT;

SELECT ORIGIN_CD, COUNT(*) AS N FROM BID_PREP GROUP BY ORIGIN_CD;   -- GOAL 한 줄
