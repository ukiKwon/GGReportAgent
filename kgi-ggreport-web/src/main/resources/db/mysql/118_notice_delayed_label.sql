-- 118: 공고 상태 DELAYED 코드의 표시 이름을 API·화면과 맞춘다. 117 뒤 한 번 적용.
-- 코드와 기존 판정 이력은 유지한다. Oracle 11g 정본과 MySQL 미러는 같은 데이터 변경이다.
SET NAMES utf8mb4;
UPDATE COMMON_CODE SET CODE_NAME='미정(지연·재공고 대기)' WHERE CODE_GROUP='NOTICE_STATUS' AND CODE='DELAYED';
