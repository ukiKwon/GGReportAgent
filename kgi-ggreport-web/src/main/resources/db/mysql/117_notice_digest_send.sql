SET NAMES utf8mb4;
-- 117: 공고 미정 주간 묶음 알림의 중복 발송 방지 기록. 116 뒤 한 번 적용.
-- Oracle 11g 호환 정본과 MySQL 미러. 범위(TEAM:<팀>/HEAD:ALL)와 한국 시각 월요일 날짜로 주차 식별.
-- 기록 INSERT와 모든 수신자 쪽지 INSERT를 같은 트랜잭션으로 커밋한다. 실패하면 모두 롤백하고 재시도 가능.
-- 완료 기록은 수정하지 않으며 본문·기관명·수신자 사번을 저장하지 않는다.
-- DB 먼저 적용, 서버 다음 배포. 롤백은 서버만 되돌리고 기록 표는 보존한다(지우면 같은 주 재발송 가능).
CREATE TABLE NOTICE_DIGEST_SEND (
  SCOPE_CD VARCHAR(40) NOT NULL,
  WEEK_START VARCHAR(10) NOT NULL,
  SENT_AT VARCHAR(40) NOT NULL,
  RECIPIENT_COUNT INTEGER NOT NULL,
  ITEM_COUNT INTEGER NOT NULL,
  CONSTRAINT PK_NOTICE_DIGEST_SEND PRIMARY KEY (SCOPE_CD, WEEK_START),
  CONSTRAINT CK_NDS_RECIPIENTS CHECK (RECIPIENT_COUNT >= 0),
  CONSTRAINT CK_NDS_ITEMS CHECK (ITEM_COUNT >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
