-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (107) : BID_PREP_LOG.STOP_KIND_CD · END_REASON_CD (사용자 12-13)
-- ⚠️ 정본이 아니다. 정본은 db/oracle/107_prep_stop_kind.sql (규칙은 정본 헤더).
-- ⚠️ 멱등하지 않다 — 106 다음 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다(체크섬).
-- 이미 106 까지 적용한 DB: 이 파일만 한 번 더 돌리면 된다(앞 번호 재실행 불필요). 서버 재기동 전에 적용.
-- 도중에 실패했으면(DDL 은 문장마다 자동 커밋): SHOW COLUMNS FROM BID_PREP_LOG; 로 된 곳까지 보고 남은 문장만 손으로.
-- 되돌리기: ALTER TABLE BID_PREP_LOG DROP CHECK CK_BPL_END_REASON; ALTER TABLE BID_PREP_LOG DROP CHECK CK_BPL_STOP_KIND; ALTER TABLE BID_PREP_LOG DROP COLUMN END_REASON_CD; ALTER TABLE BID_PREP_LOG DROP COLUMN STOP_KIND_CD;
-- -----------------------------------------------------------------------------

ALTER TABLE BID_PREP_LOG ADD COLUMN STOP_KIND_CD VARCHAR(20) NULL;
ALTER TABLE BID_PREP_LOG ADD COLUMN END_REASON_CD VARCHAR(20) NULL;

-- 닫힌 목록 검사(security F9) — MySQL 8.0.16 이상에서만 실제로 막는다(그 아래는 무시되지만 오류는 없다). NULL 은 통과.
ALTER TABLE BID_PREP_LOG ADD CONSTRAINT CK_BPL_STOP_KIND CHECK (STOP_KIND_CD IS NULL OR STOP_KIND_CD IN ('PREP_STOP', 'SUBMIT_END', 'WON_UNSIGNED', 'LOST_END'));
ALTER TABLE BID_PREP_LOG ADD CONSTRAINT CK_BPL_END_REASON CHECK (END_REASON_CD IS NULL OR END_REASON_CD IN ('WITHDRAW', 'BID_VOID', 'ETC'));
