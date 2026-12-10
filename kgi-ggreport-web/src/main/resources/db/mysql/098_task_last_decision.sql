-- 098 작업함 목록(사용자 12-11 A안) - 팀 작업의 마지막 결재 결과. 정본 db/oracle/098_task_last_decision.sql.
-- 반려하면 STATUS 가 '작성중'으로 돌아가 상태만으로 반려를 구별할 수 없다 - 결재(승인·반려)와 승인 취소 때 덮어쓴다.
-- 감사가 아니다(덮어쓰는 표시용). 덧붙이는 감사는 BID_PREP_ACT 의 TASK_APPROVE / TASK_REJECT / TASK_REOPEN.
-- 기존 행은 NULL(기록 없음). 사번만, 사유·이름 없음. 멱등하지 않다 - 한 번만. 적용 뒤 이 파일을 고치지 않는다(체크섬).
-- 097 은 다른 작업 예약 번호다. 098 은 TASKS 칸 3개만 더해 097 과 겹치지 않는다(apply-mysql 이 097 을 나중에 적용해도 된다).
-- 배포 순서: DB 먼저, 서버 나중(칸이 없으면 POST /tasks/{id}/approve 와 /reopen 이 500).
-- 되돌리기 순서: 서버에서 updateLastDecision 호출을 먼저 뺀 뒤 ALTER TABLE TASKS DROP COLUMN LAST_DECIDED_AT, DROP COLUMN LAST_DECIDED_BY, DROP COLUMN LAST_DECISION_CD
ALTER TABLE TASKS
  ADD COLUMN LAST_DECISION_CD VARCHAR(20) NULL,
  ADD COLUMN LAST_DECIDED_BY  VARCHAR(7)  NULL,
  ADD COLUMN LAST_DECIDED_AT  VARCHAR(40) NULL;
