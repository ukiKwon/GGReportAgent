--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (087) : 기관 상세 '제시 금리 승인(영업관리부)' 단계의 승인일 BID_PREP_STAGE.FACT_DATE (NEXT 145 3b)
--   RATE_PRE 개정에서만 쓴다(승인 받음일 때 yyyy-MM-dd, 그 밖은 NULL). 위원회·이사회 개정은 NULL. 목표일(BID_PREP_PLAN)과 다른 자리다.
-- ⚠️ 079 뒤 한 번만(멱등하지 않다). 085 는 다른 작업(140 C2c) 예약 번호 — 표가 겹치지 않아 적용 순서 무관. 외래키·CHECK 없음.
-- ⚠️ DB 권한(DBA): 변경 없음 — BID_PREP_STAGE 는 079 대로 SELECT, INSERT 만.
-- ⚠️ 배포 순서: 반드시 DB 먼저, 서버 나중 — 087 없이 새 서버를 올리면 BID_PREP_STAGE 를 읽는 모든 경로(현황 표 전체·단계 날짜 상세·위원회/이사회 첨부 업로드·단계 끝점)가 FACT_DATE 가 없어 500.
-- 확인: SELECT COUNT(*) FROM BID_PREP_STAGE WHERE FACT_DATE IS NOT NULL;  -- 적용 직후 0
-- 되돌리기(서버 먼저, 위 확인이 0 일 때만 — 운영 금지): BID_PREP_STAGE 에서 FACT_DATE 칸을 뺀다.
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP_STAGE ADD (FACT_DATE VARCHAR2(10 CHAR));
