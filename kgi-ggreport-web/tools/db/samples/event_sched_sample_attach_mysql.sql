-- 로컬 MySQL 전용 — 표본 건(sample-evs-NN)의 첨부 행. 단독 실행하지 않는다.
-- evs_sample.mjs 가 @s_sha(파일 SHA-256)·@s_size 를 앞에 붙여 실행한다. 파일 본체는 STORE_KEY 이름의 샘플 문서 1개를 모든 행이 함께 쓴다.
SET NAMES utf8mb4;
START TRANSACTION;

SET @key = 'e5a3e5a3e5a3e5a3e5a3e5a3e5a3e5a3';
SET @key2 = 'e5a4e5a4e5a4e5a4e5a4e5a4e5a4e5a4';   -- 공고문 HWPX(선정 평가표가 든 샘플). @s2_sha·@s2_size
SET @at = '2026-11-05T01:00:00.000000+00:00';

DROP TEMPORARY TABLE IF EXISTS EVS_AT;
CREATE TEMPORARY TABLE EVS_AT (BID VARCHAR(64) NOT NULL, KIND VARCHAR(20) NOT NULL, PRIMARY KEY (BID, KIND)) DEFAULT CHARSET=utf8mb4;

-- 표본 건 모두에 서류 칸 12종
DROP TEMPORARY TABLE IF EXISTS EVS_K;
CREATE TEMPORARY TABLE EVS_K (KIND VARCHAR(20) NOT NULL, PRIMARY KEY (KIND)) DEFAULT CHARSET=utf8mb4;
INSERT INTO EVS_K VALUES ('NOTICE'), ('T3'), ('T4'), ('FIN_DOC'), ('FIN_RES'), ('BIZ_DOC'), ('BIZ_RES'),
    ('BOARD_ADD'), ('BOARD_RES'), ('RATE_DOC'), ('RATE_PRE'), ('PROP_APPR');
INSERT INTO EVS_AT
SELECT p.BID_CASE_ID, k.KIND FROM BID_PREP p CROSS JOIN EVS_K k WHERE p.BID_CASE_ID LIKE 'sample-evs-%';

INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE, PII_NOTE,
                             VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED)
SELECT a.BID, a.KIND,
       CONCAT('샘플_',
              CASE a.KIND WHEN 'NOTICE' THEN '입찰공고문' WHEN 'T3' THEN '수익성분석표' WHEN 'T4' THEN 'RFP붙임서류'
                          WHEN 'FIN_DOC' THEN '가격결정위원회_자료' WHEN 'FIN_RES' THEN '가격결정위원회_결과'
                          WHEN 'BIZ_DOC' THEN '출연금심의위원회_자료' WHEN 'BIZ_RES' THEN '출연금심의위원회_결과'
                          WHEN 'BOARD_ADD' THEN '이사회_추가자료' WHEN 'BOARD_RES' THEN '이사회_결과'
                          WHEN 'RATE_DOC' THEN '금리승인_자료' WHEN 'RATE_PRE' THEN '금리승인_결과' ELSE '제안서품의' END,
              '_', LEFT(COALESCE(i.NAME_KO, p.INSTITUTION_ID), 60), IF(a.KIND = 'NOTICE', '.hwpx', '.docx')),
       IF(a.KIND = 'NOTICE', 'hwpx', 'docx'), IF(a.KIND = 'NOTICE', @s2_size, @s_size), IF(a.KIND = 'NOTICE', @s2_sha, @s_sha),
       IF(a.KIND = 'NOTICE', @key2, @key), 'CHECKED', NULL, 1, p.CONFIRMED_BY, @at, 0
  FROM EVS_AT a
  JOIN BID_PREP p ON p.BID_CASE_ID = a.BID
  LEFT JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID
 WHERE NOT EXISTS (SELECT 1 FROM BID_PREP_ATTACH x WHERE x.BID_CASE_ID = a.BID AND x.TASK_CD = a.KIND AND x.STORE_KEY IN (@key, @key2));

-- T3 확정본 지정(서버의 FACT 판정과 같은 조건: 이 건 T3 첨부 + 해시 일치)
UPDATE BID_PREP_TASK t
  JOIN BID_PREP_ATTACH x ON x.BID_CASE_ID = t.BID_CASE_ID AND x.TASK_CD = 'T3' AND x.STORE_KEY = @key AND x.VALID_YN = 1
  JOIN BID_PREP p ON p.BID_CASE_ID = t.BID_CASE_ID
   SET t.REF_ATTACH_ID = x.ATTACH_ID, t.REF_SHA256 = x.SHA256, t.REF_BY = p.CONFIRMED_BY, t.REF_AT = @at,
       t.DONE_YN = 1, t.DONE_AT = @at
 WHERE t.BID_CASE_ID LIKE 'sample-evs-%' AND t.TASK_CD = 'T3' AND t.REF_ATTACH_ID IS NULL AND t.DONE_YN = 0;

COMMIT;

SELECT COUNT(*) AS 첨부_행, COUNT(DISTINCT BID_CASE_ID) AS 첨부_있는_건 FROM BID_PREP_ATTACH WHERE STORE_KEY IN (@key, @key2);
-- 제안서 확정본 파일을 놓을 자리(evs_sample.mjs 가 읽는다)
SELECT CONCAT('EVSDIR~', i.NAME_KO, '~', k.TASK_ID, '~') AS DIR
  FROM TASKS k JOIN BID_PREP p ON p.BID_CASE_ID = k.BID_CASE_ID JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID
 WHERE k.BID_CASE_ID LIKE 'sample-evs-%' AND k.TEAM = '디자이너';
DROP TEMPORARY TABLE IF EXISTS EVS_AT;
DROP TEMPORARY TABLE IF EXISTS EVS_K;
