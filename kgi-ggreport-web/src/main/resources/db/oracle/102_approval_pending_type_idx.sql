-- 102 결재 대기 요청 조회 인덱스(NEXT 172, security 1537 F4). Oracle 은 걸러진 행만 잠가 잠금 효과는 없고 조회만 빨라진다(MySQL 과 짝 유지). 11g 호환, 적용은 DBA.
-- 시험(H2 MODE=Oracle)도 이 파일을 돌린다. 되돌리기: DROP INDEX IDX_AR_STATUS_TYPE
CREATE INDEX IDX_AR_STATUS_TYPE ON APPROVAL_REQUEST (STATUS, REQ_TYPE, REQ_ID);
