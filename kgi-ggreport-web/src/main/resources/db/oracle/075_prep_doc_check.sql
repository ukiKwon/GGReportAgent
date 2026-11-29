--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (075) : 11단계 제출서류 '준비됨' 체크(NEXT 133, 사용자 11-29 — 파일 올리기 없이 체크리스트)
--   BID_PREP_DOC_ITEM 에 체크 칸 4개 + PREP_EVENT 2개(DOC_CHECK·DOC_UNCHECK).
-- 규칙(서비스가 지킨다): 준비됨 = VALID_YN=1 AND CHECKED_YN=1 (서비스 isReady 와 PrepDocMapper.xml 집계가 같은 식).
--   CHECKED_BY/AT/VERIFIED = 마지막으로 체크 상태를 바꾼 사람(해제한 사람 포함). *_VERIFIED=0 이면 사번은 자기신고(X-Emp-No) — '검증됨'으로 표시하지 않는다.
--   기존 행은 CHECKED_YN=0 으로 시작한다(파일 짝이 있던 서류도 '준비됨'으로 옮기지 않는다). BID_PREP_DOC_LINK(070)는 더 읽지 않지만 지우지 않는다.
-- ⚠️ 074 뒤 한 번만(멱등하지 않다 — 칸 중복·PK 중복). 073 은 다른 작업 예약 — 075 는 073 과 무관하다. 적용 뒤 고치지 않는다(체크섬). 적용은 DBA.
-- ⚠️ 적용 전 확인: SELECT MAX(SORT_NO) FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_EVENT';  -- 28 (071 DOC_UNLINK 가 마지막)
-- ⚠️ 배포 순서: DB 먼저, 서버 나중. 075 없이 새 서버를 올리면 제출서류 목록·쓰기는 500, 현황 표·상세의 제출서류 숫자는 null(빈 칸)이다.
-- 확인: SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE CHECKED_YN <> 0;  -- 적용 직후 0
-- 되돌리기: 서버를 먼저 되돌린다(칸은 읽히지 않을 뿐 해가 없다 — 칸을 지우지 않는다).
--   코드는 이력 이름을 살리려고 지우지 않고 끈다: UPDATE COMMON_CODE SET ENABLED = 0 WHERE CODE_GROUP = 'PREP_EVENT' AND CODE IN ('DOC_CHECK','DOC_UNCHECK');
--   칸 제거는 위 확인 SELECT 가 0 일 때만: ALTER TABLE BID_PREP_DOC_ITEM DROP (CHECKED_VERIFIED, CHECKED_AT, CHECKED_BY, CHECKED_YN);
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP_DOC_ITEM ADD (CHECKED_YN NUMBER(1) DEFAULT 0 NOT NULL);
ALTER TABLE BID_PREP_DOC_ITEM ADD (CHECKED_BY VARCHAR2(7 CHAR));
ALTER TABLE BID_PREP_DOC_ITEM ADD (CHECKED_AT VARCHAR2(40 CHAR));
ALTER TABLE BID_PREP_DOC_ITEM ADD (CHECKED_VERIFIED NUMBER(1) DEFAULT 0 NOT NULL);

-- [INSERT 블록 시작 — MySQL 075 와 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_CHECK', '제출서류 준비 체크', 29, 1, '2026-11-29T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_UNCHECK', '제출서류 준비 체크 해제', 30, 1, '2026-11-29T00:00:00+09:00');
COMMIT;
