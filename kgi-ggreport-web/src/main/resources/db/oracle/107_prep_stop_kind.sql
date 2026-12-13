--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (107) : 제안 준비 중단 이력에 단추 종류·끝내는 사유 종류 (사용자 12-13 Q1~Q3)
-- BID_PREP_LOG 에 두 칸(둘 다 NULL 허용 — 옛 줄·CANCEL 밖 이벤트는 NULL):
--   STOP_KIND_CD  : EVENT_CD='CANCEL' 줄만. PREP_STOP | SUBMIT_END | WON_UNSIGNED | LOST_END (Java PrepStage5 상수, 서버가 정함)
--   END_REASON_CD : STOP_KIND_CD='SUBMIT_END' 일 때만. WITHDRAW(제안 철회) | BID_VOID(입찰 무산) | ETC(기타) — 닫힌 목록, 서버가 400 으로 거름
-- '협약 무산(선정 후 미체결)' 끝난 건 종류는 저장하지 않는다 — 상태 CANCELLED + 결과발표 손 체크 WON 으로 서버가 판정(PrepStage5).
-- 표·코드표 추가 없음. BID_PREP_LOG 권한은 그대로(추가 전용: SELECT·INSERT).
-- ⚠️ 이 칸을 읽는 서버(상세·이력·중단)를 올리기 전에 먼저 적용한다 — 칸이 없으면 상세 화면이 500.
-- ⚠️ 멱등하지 않다. 106 다음 한 번만. 적용한 뒤에는 이 파일을 고치지 않는다(체크섬).
-- 되돌리기(분류 값 소멸): ALTER TABLE BID_PREP_LOG DROP CONSTRAINT CK_BPL_END_REASON; ALTER TABLE BID_PREP_LOG DROP CONSTRAINT CK_BPL_STOP_KIND; ALTER TABLE BID_PREP_LOG DROP COLUMN END_REASON_CD; ALTER TABLE BID_PREP_LOG DROP COLUMN STOP_KIND_CD;
--------------------------------------------------------------------------------

ALTER TABLE BID_PREP_LOG ADD (STOP_KIND_CD VARCHAR2(20 CHAR));
ALTER TABLE BID_PREP_LOG ADD (END_REASON_CD VARCHAR2(20 CHAR));

-- 닫힌 목록 검사(security F9) — 서버가 먼저 거르지만 표 쪽에서도 막는다. NULL 은 통과(옛 줄·CANCEL 밖 이벤트).
ALTER TABLE BID_PREP_LOG ADD CONSTRAINT CK_BPL_STOP_KIND CHECK (STOP_KIND_CD IS NULL OR STOP_KIND_CD IN ('PREP_STOP', 'SUBMIT_END', 'WON_UNSIGNED', 'LOST_END'));
ALTER TABLE BID_PREP_LOG ADD CONSTRAINT CK_BPL_END_REASON CHECK (END_REASON_CD IS NULL OR END_REASON_CD IN ('WITHDRAW', 'BID_VOID', 'ETC'));
