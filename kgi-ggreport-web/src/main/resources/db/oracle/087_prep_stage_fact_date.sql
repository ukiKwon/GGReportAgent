--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (087) : 기관 상세 '제시 금리 승인(영업관리부)' 단계의 승인일 칸 BID_PREP_STAGE.FACT_DATE (NEXT 145)
-- 무엇: 단계 기록 표에 사실 날짜 한 칸(yyyy-MM-dd 문자열, NULL 허용)을 더한다. RATE_PRE 의 '승인 받음' 개정만 승인일을 담고, 나머지 단계·개정은 NULL.
--   기존 행에는 영향이 없다(NULL). 코드 값(RATE_PRE·APPROVED 등)과 판정은 서버 상수(PrepSteps)가 정본이다. 외래키·CHECK 없음.
-- DB 권한(DBA): 변경 없음 — BID_PREP_STAGE 는 079 대로 SELECT, INSERT 만.
-- 11g 호환: 멱등하지 않다 — 079 뒤 한 번만(084~086 은 다른 작업 번호, 표가 겹치지 않아 적용 순서 무관).
-- 배포 순서: DB 먼저(DBA), 서버 나중. 087 을 적용하지 않고 서버를 띄우면 상세 응답이 500 이다(조회 칸에 FACT_DATE 가 들어감).
-- 되돌리기(서버 먼저, 데이터 소멸, 운영 금지): BID_PREP_STAGE 의 FACT_DATE 칸 DROP
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP_STAGE ADD (FACT_DATE VARCHAR2(10 CHAR));
