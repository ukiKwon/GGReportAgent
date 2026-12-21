--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (123) : 첨부 판(版) 이력 + 5·6·7단계 문서 확정본 표식 (사용자 12-22 협의체 [함께 작성하기] 최소 범위)
-- 무엇: BID_PREP_ATTACH 에 칸 6개 추가(기존 행은 REV_NO=1·나머지 0/NULL 이라 화면이 달라지지 않는다) + PREP_EVENT 코드 3개.
-- 멱등하지 않다 — 122 뒤 한 번만. DBA 적용. 외래키 없음. 025·기존 파일은 고치지 않는다.
-- 배포 순서: DB 먼저, 서버 나중. 서버 스위치 ggreport.prep-rev-enabled=true 를 켠 뒤에만 새 칸을 읽는다(꺼져 있으면 기존 쿼리 그대로).
-- 되돌리기(서버 스위치를 먼저 끈 뒤, 데이터 소멸, 운영 금지): ALTER TABLE BID_PREP_ATTACH DROP (ROOT_ATTACH_ID, REV_NO, SUPERSEDED_YN, CONFIRMED_YN, CONFIRMED_BY, CONFIRMED_AT);
--------------------------------------------------------------------------------
ALTER TABLE BID_PREP_ATTACH ADD (
    ROOT_ATTACH_ID NUMBER,
    REV_NO         NUMBER(5)         DEFAULT 1 NOT NULL,
    SUPERSEDED_YN  NUMBER(1)         DEFAULT 0 NOT NULL,
    CONFIRMED_YN   NUMBER(1)         DEFAULT 0 NOT NULL,
    CONFIRMED_BY   VARCHAR2(7 CHAR),
    CONFIRMED_AT   VARCHAR2(40 CHAR)
);
CREATE INDEX IDX_BPAT_ROOT ON BID_PREP_ATTACH (BID_CASE_ID, ROOT_ATTACH_ID);

INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT)
VALUES ('PREP_EVENT', 'REV_UPLOAD', '새 판 올리기', 90, 1, '2026-12-22T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT)
VALUES ('PREP_EVENT', 'ATTACH_CONFIRM', '문서 확정본 지정', 91, 1, '2026-12-22T00:00:00+09:00');
INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT)
VALUES ('PREP_EVENT', 'ATTACH_UNCONFIRM', '문서 확정본 해제', 92, 1, '2026-12-22T00:00:00+09:00');
COMMIT;
