--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (076) : 11단계 제출서류 '해당 없음' 사유 코드(NEXT 133, 사용자 11-29 밤 — "DB에는 코드형으로 관리")
--   BID_PREP_DOC_ITEM.NA_REASON_CD 1칸 + COMMON_CODE 새 그룹 PREP_DOC_NA_REASON 2행(01 제출 예외 · 02 자료 없음).
-- 규칙(서비스가 지킨다 — 외래키·CHECK 없음, 016 방침):
--   KIND_CD='NA' 이면 새로 저장·수정할 때 NA_REASON_CD 필수(PREP_DOC_NA_REASON 의 ENABLED=1 코드, 지금 저장된 값은 꺼졌어도 유지).
--   KIND_CD 가 NA 가 아니면 NA_REASON_CD = NULL. 076 이전에 만든 NA 행은 NULL 로 남는다(화면 '사유 미입력').
--   사유를 늘리려면 이 그룹에 행만 더한다(서버 수정 없음) — CODE 는 10자 이하·[0-9A-Z_] 만. 그만 쓰려면 ENABLED = 0(지우지 않는다 — 옛 항목 이름 표시).
-- ⚠️ 075 뒤 한 번만(멱등하지 않다 — 칸 중복·PK 중복). 073 은 다른 작업 예약 — 076 과 무관. 075 는 고치지 않는다(이미 적용된 PC가 있을 수 있다, 체크섬). 적용은 DBA.
-- ⚠️ 적용 전 확인: SELECT COUNT(*) FROM COMMON_CODE WHERE CODE_GROUP = 'PREP_DOC_NA_REASON';  -- 0
-- ⚠️ 배포 순서: DB 먼저, 서버 나중. 076 없이 새 서버를 올리면 제출서류 목록·쓰기는 500(칸 없음), 현황 표·상세 숫자는 영향 없음.
-- 확인: SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE NA_REASON_CD IS NOT NULL;  -- 적용 직후 0
-- 되돌리기: 서버를 먼저 되돌린다(칸은 읽히지 않을 뿐 해가 없다).
--   코드는 끈다: UPDATE COMMON_CODE SET ENABLED = 0 WHERE CODE_GROUP = 'PREP_DOC_NA_REASON';
--   칸 제거는 위 확인 SELECT 가 0 일 때만: ALTER TABLE BID_PREP_DOC_ITEM DROP (NA_REASON_CD);
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP_DOC_ITEM ADD (NA_REASON_CD VARCHAR2(10 CHAR));

-- [INSERT 블록 시작 — MySQL 076 과 글자 그대로 같다]
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_DOC_NA_REASON', '01', '제출 예외', 1, 1, '2026-11-29T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_DOC_NA_REASON', '02', '자료 없음', 2, 1, '2026-11-29T00:00:00+09:00');
COMMIT;
