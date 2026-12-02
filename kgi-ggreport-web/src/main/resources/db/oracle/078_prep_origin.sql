--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (078) : 제안 준비 건의 출처(목표 기관 / 관심 기관) — 사용자 12-01 Q-2026-12-01-06
--   BID_PREP.ORIGIN_CD(GOAL|WATCH, NOT NULL, 기존 행 GOAL) · ORIGIN_EMP_NO(관심 주인 사번 스냅샷, GOAL 이면 NULL)
--   COMMON_CODE PREP_ORIGIN 2행 · PREP_EVENT WATCH_TO_GOAL 1행.
-- 규칙(서비스가 지킨다 — 외래키·CHECK 없음, 016 방침):
--   통계·현황 집계는 ORIGIN_CD = 'GOAL' 만 센다(모르는 값은 빠진다). WATCH→GOAL 한 방향만, 서버 전환 메서드로만(이력 WATCH_TO_GOAL·감사).
--   ORIGIN_CD = 'WATCH' 이면 ORIGIN_EMP_NO 필수.
-- ⚠️ 077 뒤 한 번만(멱등하지 않다). 073 은 다른 작업 예약 — 무관. 적용은 DBA.
-- ⚠️ 적용 전 확인: SELECT MAX(SORT_NO) FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_EVENT';  -- 30 (075 DOC_UNCHECK 가 마지막)
-- ⚠️ 배포 순서: DB 먼저, 서버 나중(새 서버는 ORIGIN_CD 를 읽고 쓴다 — 078 없이 올리면 /preps 등 500).
-- 확인: SELECT ORIGIN_CD, COUNT(*) FROM BID_PREP GROUP BY ORIGIN_CD;   -- 적용 직후 GOAL 한 줄
-- 되돌리기: 서버를 먼저 되돌린다. ⚠️ SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD = 'WATCH' 가 0 일 때만 칸을 지운다
--   (0 이 아닌데 서버만 되돌리면 관심 건이 목표 통계에 들어간다 — 먼저 그 건들을 중단·정리).
--   DROP INDEX IDX_BP_ORIGIN; ALTER TABLE BID_PREP DROP (ORIGIN_EMP_NO, ORIGIN_CD);
--   DELETE FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_ORIGIN'; DELETE FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_EVENT' AND CODE = 'WATCH_TO_GOAL';
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP ADD (ORIGIN_CD VARCHAR2(10 CHAR) DEFAULT 'GOAL' NOT NULL);
ALTER TABLE BID_PREP ADD (ORIGIN_EMP_NO VARCHAR2(7 CHAR));
CREATE INDEX IDX_BP_ORIGIN ON BID_PREP (ORIGIN_CD, ORIGIN_EMP_NO);

-- [INSERT 블록 시작 — MySQL 078 과 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_ORIGIN', 'GOAL', '목표 기관', 1, 1, '2026-12-01T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_ORIGIN', 'WATCH', '관심 기관', 2, 1, '2026-12-01T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'WATCH_TO_GOAL', '관심 기관 건을 목표 건으로 전환', 31, 1, '2026-12-01T00:00:00+09:00');
-- [INSERT 블록 끝 — 3행]
COMMIT;
