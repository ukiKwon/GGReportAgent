-- 103 기존 '공고에서 전부 가져오기'(AUTO·MANUAL)로 들어온 제출서류를 한꺼번에 미사용으로 옮긴다(사용자 12-12, NEXT 175). MySQL 미러 — 정본 db/oracle/103_prep_doc_auto_unuse.sql (대상 조건·순서·되돌리기 절차의 설명은 정본 헤더, 문장은 같은 순서)
-- 대상(모두 만족): 출처 EXTRACT · VALID_YN=1 · 미사용 아님 · 준비됨 체크 없음 · 가져온 뒤 고치지 않음(REV_NO=1, UPDATED_BY NULL) · 유효한 첨부 짝 없음 · 만든 가져오기 회차가 같은 건이고 TRIGGER_CD 가 AUTO 또는 MANUAL(사람이 고른 SELECTED 는 대상 아님).
-- 삭제하지 않는다 — 화면 [준비 서류로 올리기]로 되살린다. 시스템이 한 일이라 UNUSED_BY·ACTOR_EMP_NO 는 NULL(가짜 사번 없음), UPDATED_* 는 건드리지 않는다. 이력 사유에 서류 이름을 복사하지 않는다('#번호 (일괄 정리 103)').
-- 순서: ① 기록표 MIG103_DOC_UNUSE 만들기(DDL 이라 MySQL 은 암묵 커밋 — 그래서 START TRANSACTION 앞) ② 대상 행을 기록표에 담기(FOR UPDATE 로 잠금, REV_NO·실제 적용 시각 함께) ③ 기록표에 있고 REV_NO 가 그대로이며 미사용이 아닌 행만 UPDATE ④ 이력은 ③ 결과 기준.
-- ⚠️ 적용 시각 = DB 시각 NOW()+'+09:00' — DB 시간대가 KST 라는 전제. 적용 전에 SELECT @@time_zone; (072 와 같음)
-- ⚠️ 멱등하지 않다 — 한 번만(다시 돌리면 ①에서 '이미 있는 표' 오류로 멈춘다). 적용한 뒤 이 파일을 고치지 않는다(체크섬). 서버(AUTO 중단판)를 먼저 올린 뒤 적용한다. 기록표는 되돌리기에 쓰므로 지우지 않는다.
-- ⚠️ Workbench safe-updates 가 켜져 있으면 UPDATE 가 막힌다(끄고 실행). 적용: node tools/db/apply-mysql.mjs
-- 적용 전 건수 n·되돌리기(DOC_RESTORE 이력 먼저 → UPDATE, 50개 한도 사전 확인)는 정본 헤더의 SQL 을 그대로 쓴다(MySQL 에서 '#' || … 만 CONCAT('#', m.ITEM_ID, ' (일괄 정리 103 되돌림)'), TO_CHAR(SYSDATE…) 만 DATE_FORMAT(NOW(), '%Y-%m-%dT%H:%i:%s+09:00') 로 바꾼다).
-- 적용 뒤 확인: SELECT COUNT(*) FROM MIG103_DOC_UNUSE;  (= n) · SELECT COUNT(*) FROM BID_PREP_LOG WHERE EVENT_CD = 'DOC_UNUSE' AND ACTOR_EMP_NO IS NULL AND REASON LIKE '%(일괄 정리 103)';
SET NAMES utf8mb4;

CREATE TABLE MIG103_DOC_UNUSE (
    BID_CASE_ID  VARCHAR(64)  NOT NULL,
    ITEM_ID      BIGINT       NOT NULL,
    REV_NO       INT          NOT NULL,
    MIGRATED_AT  VARCHAR(40)  NOT NULL,
    PRIMARY KEY (ITEM_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

START TRANSACTION;

INSERT INTO MIG103_DOC_UNUSE (BID_CASE_ID, ITEM_ID, REV_NO, MIGRATED_AT)
SELECT i.BID_CASE_ID, i.ITEM_ID, i.REV_NO, DATE_FORMAT(NOW(), '%Y-%m-%dT%H:%i:%s+09:00')
  FROM BID_PREP_DOC_ITEM i
 WHERE i.SRC_CD = 'EXTRACT' AND i.VALID_YN = 1 AND i.UNUSED_YN = 0 AND i.CHECKED_YN = 0 AND i.REV_NO = 1 AND i.UPDATED_BY IS NULL
   AND NOT EXISTS (SELECT 1 FROM BID_PREP_DOC_LINK l WHERE l.BID_CASE_ID = i.BID_CASE_ID AND l.ITEM_ID = i.ITEM_ID AND l.VALID_YN = 1)
   AND EXISTS (SELECT 1 FROM BID_PREP_DOC_IMPORT r WHERE r.RUN_ID = i.SRC_RUN_ID AND r.BID_CASE_ID = i.BID_CASE_ID AND r.TRIGGER_CD IN ('AUTO', 'MANUAL'))
   FOR UPDATE;

UPDATE BID_PREP_DOC_ITEM i
   SET i.UNUSED_YN = 1, i.UNUSED_BY = NULL,
       i.UNUSED_AT = (SELECT m.MIGRATED_AT FROM MIG103_DOC_UNUSE m WHERE m.ITEM_ID = i.ITEM_ID),
       i.UNUSED_VERIFIED = 0, i.REV_NO = i.REV_NO + 1
 WHERE i.UNUSED_YN = 0 AND i.VALID_YN = 1
   AND EXISTS (SELECT 1 FROM MIG103_DOC_UNUSE m WHERE m.ITEM_ID = i.ITEM_ID AND m.BID_CASE_ID = i.BID_CASE_ID AND m.REV_NO = i.REV_NO);

INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, TASK_CD, ATTACH_ID, FROM_ATTACH_ID, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)
SELECT m.BID_CASE_ID, 'DOC_UNUSE', p.STATE_CD, p.STATE_CD, 'SUBMIT', NULL, NULL, CONCAT('#', m.ITEM_ID, ' (일괄 정리 103)'), NULL, 0, m.MIGRATED_AT
  FROM MIG103_DOC_UNUSE m
  JOIN BID_PREP_DOC_ITEM i ON i.ITEM_ID = m.ITEM_ID AND i.BID_CASE_ID = m.BID_CASE_ID
  JOIN BID_PREP p ON p.BID_CASE_ID = m.BID_CASE_ID
 WHERE i.UNUSED_BY IS NULL AND i.UNUSED_YN = 1 AND i.REV_NO = m.REV_NO + 1;

COMMIT;
