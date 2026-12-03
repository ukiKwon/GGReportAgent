-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (087) : 기관 상세 '제시 금리 승인' 단계의 승인일 칸 BID_PREP_STAGE.FACT_DATE (NEXT 145)
-- 정본이 아니다. 정본은 db/oracle/087_prep_stage_fact_date.sql (규칙·DB 권한은 정본 헤더).
-- 외래키·CHECK 없음. 멱등하지 않다 — 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다.
-- 이미 083 까지(079 포함) 적용한 로컬 DB: node tools/db/apply-mysql.mjs 로 이 파일이 대기 목록에 잡혀 적용된다(084~086 과 순서 무관).
-- 배포 순서: DB 먼저, 서버 나중. 087 을 적용하지 않고 서버를 띄우면 상세 응답이 500 이다.
-- 되돌리기(서버 먼저, 데이터 소멸): BID_PREP_STAGE 의 FACT_DATE 칸 삭제
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

ALTER TABLE BID_PREP_STAGE ADD COLUMN FACT_DATE VARCHAR(10) NULL;
