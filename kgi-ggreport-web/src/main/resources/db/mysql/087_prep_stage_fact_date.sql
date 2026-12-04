-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (087) : BID_PREP_STAGE.FACT_DATE (NEXT 145 3b) — 제시 금리 승인일
-- ⚠️ 정본이 아니다(정본 db/oracle/087_prep_stage_fact_date.sql — 규칙·배포 순서는 정본 헤더). ⚠️ 멱등하지 않다 — 079 뒤 한 번만. 적용 뒤 고치지 않는다.
-- 적용: node tools/db/apply-mysql.mjs (수동 mysql < 파일 금지). 이미 084 까지 적용한 로컬 DB 는 이 파일만 대기로 잡힌다(085 는 나중에 와도 따로 적용).
-- ⚠️ 배포 순서: 반드시 DB 먼저, 서버 나중 — 087 없이 새 서버를 올리면 BID_PREP_STAGE 를 읽는 모든 경로(현황 표 전체·단계 날짜 상세·위원회/이사회 첨부 업로드·단계 끝점)가 500.
-- 되돌리기: 서버 먼저. SELECT COUNT(*) FROM BID_PREP_STAGE WHERE FACT_DATE IS NOT NULL 이 0 일 때만 칸을 뺀다.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP_STAGE ADD COLUMN FACT_DATE VARCHAR(10) NULL;
