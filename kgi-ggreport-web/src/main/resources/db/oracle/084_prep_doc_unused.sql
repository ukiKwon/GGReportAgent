--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (084) : 제출서류 미사용(NEXT 133 2차, 사용자 12-01~02 "지우기는 없다")
--   UNUSED_YN 1 = 미사용 서류(목록 아래 접힘, n/m·현황 표에서 뺀다, 원래 묶음·번호·이력 유지). [준비 서류로 올리기] = 0.
--   UNUSED_BY/AT/VERIFIED = 마지막으로 미사용·되돌리기를 누른 사람·시각(0 = 사번 자기신고).
--   VALID_YN 은 뜻을 바꾸지 않는다 — 0 은 1차의 '삭제'(되살리지 않는다), 084 뒤로는 서버가 0 으로 만들지 않는다.
--   미사용으로 옮겨도 '준비됨' 체크값(CHECKED_YN)은 그대로 둔다 — 되돌리면 그대로 돌아온다. 가져오기 때 미사용 서류도 '이미 있음'.
-- ⚠️ 083 뒤 한 번만(멱등하지 않다). 적용은 DBA. 적용 뒤 고치지 않는다(체크섬).
-- ⚠️ 적용 전 확인: SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_EVENT' AND CODE IN ('DOC_UNUSE', 'DOC_RESTORE');  -- 0
-- ⚠️ 배포 순서: DB 먼저, 서버 나중(084 없이 새 서버면 제출서류 목록·현황 표 숫자 읽기 실패).
-- 확인: SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE UNUSED_YN <> 0;  -- 적용 직후 0
-- 되돌리기: 서버 먼저. UPDATE COMMON_CODE SET ENABLED = 0 WHERE CODE_GROUP = 'PREP_EVENT' AND CODE IN ('DOC_UNUSE', 'DOC_RESTORE');
--   칸 제거는 위 확인이 0 일 때만: ALTER TABLE BID_PREP_DOC_ITEM DROP (UNUSED_YN, UNUSED_BY, UNUSED_AT, UNUSED_VERIFIED);
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP_DOC_ITEM ADD (UNUSED_YN NUMBER(1) DEFAULT 0 NOT NULL);
ALTER TABLE BID_PREP_DOC_ITEM ADD (UNUSED_BY VARCHAR2(7 CHAR));
ALTER TABLE BID_PREP_DOC_ITEM ADD (UNUSED_AT VARCHAR2(40 CHAR));
ALTER TABLE BID_PREP_DOC_ITEM ADD (UNUSED_VERIFIED NUMBER(1) DEFAULT 0 NOT NULL);

-- [INSERT 블록 시작 — MySQL 084 와 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_UNUSE', '제출서류 미사용으로', 51, 1, '2026-12-04T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_EVENT', 'DOC_RESTORE', '제출서류 준비 서류로 올리기', 52, 1, '2026-12-04T00:00:00+09:00');
COMMIT;
