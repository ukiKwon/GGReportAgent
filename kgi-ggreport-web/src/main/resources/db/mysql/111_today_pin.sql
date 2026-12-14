-- kgi-ggreport-web — MySQL 미러 (111) : 시작화면 '오늘 할 일' 별(고정) (정본 db/oracle/111_today_pin.sql, 규칙은 정본 헤더). 멱등하지 않다 — 110 뒤 한 번만.
-- 되돌리기(코드를 먼저 되돌린 뒤, 데이터 소멸, 운영 금지): DROP TABLE USER_TODAY_PIN;
SET NAMES utf8mb4;
CREATE TABLE USER_TODAY_PIN (
    EMP_NO      VARCHAR(7)  NOT NULL,
    BID_CASE_ID VARCHAR(64) NOT NULL,
    SLOT_NO     TINYINT     NOT NULL,   -- 1~3
    PINNED_AT   VARCHAR(40) NOT NULL,
    PRIMARY KEY (EMP_NO, BID_CASE_ID),
    UNIQUE KEY UK_UTP_SLOT (EMP_NO, SLOT_NO)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
