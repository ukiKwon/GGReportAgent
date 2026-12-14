--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (110) : 이름 문자열로 복사·저장된 칼럼의 옛 이름을 109 의 새 이름('대리 A' 등)으로 같이 바꾼다 (사용자 12-14)
-- 109 는 USERS.NAME 만 바꿨다. 이 파일은 그 이름을 '문자열로' 복사해 둔 칼럼(담당자·결재자·쪽지 받는/보낸 사람·작성자·처리자 스냅샷 등 25칸)을 따라 바꾼다.
-- 옛 이름은 두 세대 모두 바꾼다 — 원래 이름(김영업 등, 009·011·052 시드)과 104 의 '번호+직급'(1대리 등). 매핑은 109·104 의 사번↔이름 대응 그대로(19명 × 옛 이름 2개 = 38개).
-- 이름 문자열 완전 일치(=)만 바꾼다. LIKE·부분 일치 없음. 새 이름은 옛 이름 38개 어디와도 겹치지 않아 몇 번을 돌려도 결과가 같다(새 이름으로 바뀐 뒤에는 0행).
-- 사번을 저장하는 칼럼(…_EMP_NO, CREATED_BY, UPDATED_BY, CHECKED_BY, LAST_DECIDED_BY 등)은 대상이 아니다.
-- 가상 데이터 전용 — 운영 DB 에는 적용하지 않는다. 109 뒤에 적용한다(순서는 상관없지만 같이 적용하는 것을 권한다). MySQL 짝: db/mysql/110_acct_names_alpha_refs.sql
-- 제외(문자열 일치로 바꿀 수 없음): BID_CASES.PARTICIPATION_DECISION(CLOB JSON), 쪽지·대화·메시지 '본문'(CONTENT·DRAFT_CONTENT) 안에 들어 있는 이름.
-- 대상 칼럼: TASKS.ASSIGNEE·APPROVER·FINAL_APPROVER, MESSAGES.AUTHOR, NOTIFICATIONS.RECIPIENT·SENDER, CHAT_MESSAGES.AUTHOR, BID_CASES.FINALIZED_BY,
--   NOTICE_FOLLOWUP.HANDLER_NAME, NOTICE_ROUND_LOG.HANDLER_NAME, INST_BANK_CONTRACT.EDITOR_NAME, INST_BID_TARGET.OWNER_NAME·EDITOR_NAME,
--   BID_PREP_CHECK.ACTOR_NAME, INST_BID_TARGET_REQ_ITEM.OWNER_NAME·REQUESTER_NAME, INST_BID_TARGET_REQ_ACT.ACTOR_NAME, INST_BID_TERM.EDITOR_NAME,
--   BID_PREP_PLAN.ACTOR_NAME, BID_PREP_STAGE.ACTOR_NAME, BID_PREP_CMT_SET.ACTOR_NAME, BID_PREP_CMT_MEMO.ACTOR_NAME, BID_EVENT_SCHED.ACTOR_NAME,
--   INST_TERM_CYCLE.EDITOR_NAME, BID_PREP_LOST_FINISH.ACTOR_NAME
-- 실행: 아래 PL/SQL 블록 하나(끝의 / 포함). 칼럼마다 'UPDATE <표> SET <칼럼> = <새> WHERE <칼럼> = <옛>' 을 옛 이름 38개에 대해 실행한다.
-- 되돌리기: 옛 이름이 두 세대라 한 이름으로 되돌릴 수 없다. 필요하면 109 의 되돌리기(USERS)와 같은 기준으로 104 세대('1대리' 등) 이름으로만 아래 쌍을 뒤집어 돌린다.
--   (새 이름 → 104 이름: 대리 A→1대리, 과장 A→2과장, 부장 A→3부장, 사원 A→4사원, 대리 B→5대리, 과장 B→6과장, 대리 C→7대리, 과장 C→8과장, 대표 A→9대표,
--    본부장 A→10본부장, 부부장 A→11부부장, 부장 B→12부장, 팀장 A→13팀장, 팀장 B→14팀장, 대리 D→15대리, 대리 E→16대리, 계장 A→17계장, 부장 C→18부장, 부부장 B→19부부장)
--------------------------------------------------------------------------------
DECLARE
    TYPE t_arr IS TABLE OF VARCHAR2(100 CHAR);
    -- 옛 이름 38개와 같은 순서의 새 이름. 사번 순서: 3918264 5047192 2674805 7130526 4482971 6295038 1857403 9026715 1290574 1473958
    --                                              5640327 3806152 4159283 5823617 9164830 2537194 6942815 6731049 8892046
    v_old t_arr := t_arr(
        '김영업', '1대리',
        '이영업', '2과장',
        '박영업', '3부장',
        '박디자이너', '4사원',
        '권전산', '5대리',
        '오전산', '6과장',
        '정예산', '7대리',
        '한예산', '8과장',
        '김대표', '9대표',
        '조본부장', '10본부장',
        '안재원', '11부부장',
        '정사업', '12부장',
        '강법원', '13팀장',
        '유병원', '14팀장',
        '하법원', '15대리',
        '구병원', '16대리',
        '탁병원', '17계장',
        '남전산', '18부장',
        '조은우', '19부부장');
    v_new t_arr := t_arr(
        '대리 A', '대리 A',
        '과장 A', '과장 A',
        '부장 A', '부장 A',
        '사원 A', '사원 A',
        '대리 B', '대리 B',
        '과장 B', '과장 B',
        '대리 C', '대리 C',
        '과장 C', '과장 C',
        '대표 A', '대표 A',
        '본부장 A', '본부장 A',
        '부부장 A', '부부장 A',
        '부장 B', '부장 B',
        '팀장 A', '팀장 A',
        '팀장 B', '팀장 B',
        '대리 D', '대리 D',
        '대리 E', '대리 E',
        '계장 A', '계장 A',
        '부장 C', '부장 C',
        '부부장 B', '부부장 B');
    -- 표·칼럼 이름은 아래 고정 문자열만 쓴다(사용자 입력 없음).
    PROCEDURE fix(p_tab VARCHAR2, p_col VARCHAR2) IS
    BEGIN
        FOR i IN 1 .. v_old.COUNT LOOP
            EXECUTE IMMEDIATE 'UPDATE ' || p_tab || ' SET ' || p_col || ' = :1 WHERE ' || p_col || ' = :2'
                USING v_new(i), v_old(i);
        END LOOP;
    END;
BEGIN
    fix('TASKS', 'ASSIGNEE');
    fix('TASKS', 'APPROVER');
    fix('TASKS', 'FINAL_APPROVER');
    fix('MESSAGES', 'AUTHOR');
    fix('NOTIFICATIONS', 'RECIPIENT');
    fix('NOTIFICATIONS', 'SENDER');
    fix('CHAT_MESSAGES', 'AUTHOR');
    fix('BID_CASES', 'FINALIZED_BY');
    fix('NOTICE_FOLLOWUP', 'HANDLER_NAME');
    fix('NOTICE_ROUND_LOG', 'HANDLER_NAME');
    fix('INST_BANK_CONTRACT', 'EDITOR_NAME');
    fix('INST_BID_TARGET', 'OWNER_NAME');
    fix('INST_BID_TARGET', 'EDITOR_NAME');
    fix('BID_PREP_CHECK', 'ACTOR_NAME');
    fix('INST_BID_TARGET_REQ_ITEM', 'OWNER_NAME');
    fix('INST_BID_TARGET_REQ_ITEM', 'REQUESTER_NAME');
    fix('INST_BID_TARGET_REQ_ACT', 'ACTOR_NAME');
    fix('INST_BID_TERM', 'EDITOR_NAME');
    fix('BID_PREP_PLAN', 'ACTOR_NAME');
    fix('BID_PREP_STAGE', 'ACTOR_NAME');
    fix('BID_PREP_CMT_SET', 'ACTOR_NAME');
    fix('BID_PREP_CMT_MEMO', 'ACTOR_NAME');
    fix('BID_EVENT_SCHED', 'ACTOR_NAME');
    fix('INST_TERM_CYCLE', 'EDITOR_NAME');
    fix('BID_PREP_LOST_FINISH', 'ACTOR_NAME');
    COMMIT;
END;
/
