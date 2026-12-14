--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (109) : 시험(가상) 계정 이름을 '직급 알파벳'(예 대리 A)으로 바꾼다 (사용자 12-14)
-- 104 의 '번호+직급'(1대리)을 덮는다. 사번은 그대로, 이름만 바꾼다. 19건, EMP_NO 로만 UPDATE — 몇 번을 돌려도 결과가 같다(이미 바뀌었거나 사번이 없으면 0행).
-- 같은 직급 안에서 옛 번호 오름차순으로 A, B, C … 를 붙인다. 직급이 한 명뿐이어도 A 를 붙인다. 직급과 알파벳 사이는 공백 1칸.
-- 가상 데이터 전용 — 운영 DB 에는 적용하지 않는다. 마스터 8203417 과 009 의 비로그인 사용자는 그대로 둔다.
-- 104 파일은 고치지 않는다(커밋된 파일) — 이 파일이 그 뒤에 이름만 다시 덮는다. MySQL 짝: db/mysql/109_acct_names_alpha.sql
-- 감사 로그·쪽지·TASKS.ASSIGNEE 등에 남은 옛 이름 문자열은 당시 기록이므로 고치지 않는다(USERS.NAME 만 바꾼다).
-- 되돌리기(104 이후 이름):
--   UPDATE USERS SET NAME = '1대리' WHERE EMP_NO = '3918264';
--   UPDATE USERS SET NAME = '2과장' WHERE EMP_NO = '5047192';
--   UPDATE USERS SET NAME = '3부장' WHERE EMP_NO = '2674805';
--   UPDATE USERS SET NAME = '4사원' WHERE EMP_NO = '7130526';
--   UPDATE USERS SET NAME = '5대리' WHERE EMP_NO = '4482971';
--   UPDATE USERS SET NAME = '6과장' WHERE EMP_NO = '6295038';
--   UPDATE USERS SET NAME = '7대리' WHERE EMP_NO = '1857403';
--   UPDATE USERS SET NAME = '8과장' WHERE EMP_NO = '9026715';
--   UPDATE USERS SET NAME = '9대표' WHERE EMP_NO = '1290574';
--   UPDATE USERS SET NAME = '10본부장' WHERE EMP_NO = '1473958';
--   UPDATE USERS SET NAME = '11부부장' WHERE EMP_NO = '5640327';
--   UPDATE USERS SET NAME = '12부장' WHERE EMP_NO = '3806152';
--   UPDATE USERS SET NAME = '13팀장' WHERE EMP_NO = '4159283';
--   UPDATE USERS SET NAME = '14팀장' WHERE EMP_NO = '5823617';
--   UPDATE USERS SET NAME = '15대리' WHERE EMP_NO = '9164830';
--   UPDATE USERS SET NAME = '16대리' WHERE EMP_NO = '2537194';
--   UPDATE USERS SET NAME = '17계장' WHERE EMP_NO = '6942815';
--   UPDATE USERS SET NAME = '18부장' WHERE EMP_NO = '6731049';
--   UPDATE USERS SET NAME = '19부부장' WHERE EMP_NO = '8892046';
--------------------------------------------------------------------------------
UPDATE USERS SET NAME = '대리 A' WHERE EMP_NO = '3918264';
UPDATE USERS SET NAME = '대리 B' WHERE EMP_NO = '4482971';
UPDATE USERS SET NAME = '대리 C' WHERE EMP_NO = '1857403';
UPDATE USERS SET NAME = '대리 D' WHERE EMP_NO = '9164830';
UPDATE USERS SET NAME = '대리 E' WHERE EMP_NO = '2537194';
UPDATE USERS SET NAME = '과장 A' WHERE EMP_NO = '5047192';
UPDATE USERS SET NAME = '과장 B' WHERE EMP_NO = '6295038';
UPDATE USERS SET NAME = '과장 C' WHERE EMP_NO = '9026715';
UPDATE USERS SET NAME = '부장 A' WHERE EMP_NO = '2674805';
UPDATE USERS SET NAME = '부장 B' WHERE EMP_NO = '3806152';
UPDATE USERS SET NAME = '부장 C' WHERE EMP_NO = '6731049';
UPDATE USERS SET NAME = '팀장 A' WHERE EMP_NO = '4159283';
UPDATE USERS SET NAME = '팀장 B' WHERE EMP_NO = '5823617';
UPDATE USERS SET NAME = '부부장 A' WHERE EMP_NO = '5640327';
UPDATE USERS SET NAME = '부부장 B' WHERE EMP_NO = '8892046';
UPDATE USERS SET NAME = '사원 A' WHERE EMP_NO = '7130526';
UPDATE USERS SET NAME = '대표 A' WHERE EMP_NO = '1290574';
UPDATE USERS SET NAME = '본부장 A' WHERE EMP_NO = '1473958';
UPDATE USERS SET NAME = '계장 A' WHERE EMP_NO = '6942815';
COMMIT;
