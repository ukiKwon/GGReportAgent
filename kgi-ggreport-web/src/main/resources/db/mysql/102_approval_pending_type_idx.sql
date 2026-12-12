-- 102 결재 대기 요청 잠금 범위 좁히기(NEXT 172, security 12-11 1537 F4). 정본 db/oracle/102_approval_pending_type_idx.sql.
-- selectPendingByTypeForUpdate(STATUS='PENDING' AND REQ_TYPE=? FOR UPDATE)가 IDX_AR_STATUS(STATUS, REQ_ID)만 쓸 수 있어 유형과 무관하게
-- 결재 중 요청 전부와 그 틈을 잠갔다. (STATUS, REQ_TYPE, REQ_ID) 로 그 유형 범위만 잠근다. 칸·값 변경 없음, IDX_AR_STATUS 는 그대로 둔다.
-- 멱등하지 않다 - 한 번만. 적용 뒤 이 파일을 고치지 않는다(체크섬). 100·101 은 다른 작업 예약 번호다(겹치는 표 없음 - 나중에 적용해도 된다).
-- 배포 순서: 상관없다(결과는 같고 잠금 범위만 좁아진다). 되돌리기: DROP INDEX IDX_AR_STATUS_TYPE ON APPROVAL_REQUEST;
CREATE INDEX IDX_AR_STATUS_TYPE ON APPROVAL_REQUEST (STATUS, REQ_TYPE, REQ_ID);
