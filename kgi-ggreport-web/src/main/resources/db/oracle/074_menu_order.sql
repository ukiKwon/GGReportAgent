--------------------------------------------------------------------------------
-- kgi-ggreport-web — Oracle 정본 (074) : 사이드바 메뉴 순서(전사 공통, 관리자만 변경)
--   MENU_ORDER_HEAD — 묶음(소제목)마다 한 행. REV 는 저장·되돌리기마다 1씩 올라가고 되돌려도 0 으로 돌아가지 않는다(동시 저장 판정·ABA 방지).
--   MENU_ORDER      — 사용자가 지정한 순서(묶음 안 항목별 순번). 행이 없으면 코드 기본 순서(menu-order-catalog.json)를 쓴다.
-- 규칙(서비스가 지킨다): GROUP_ID·ITEM_ID 는 카탈로그(menu-order-catalog.json)의 값만, 저장은 묶음 단위 삭제→삽입,
--   저장 전 MENU_ORDER_HEAD 행을 FOR UPDATE 로 잠그고 요청 REV 와 같을 때만 쓴다(다르면 409). 감사는 PERM_CHANGE_LOG ITEM 'menu_order:<묶음>'.
-- ⚠️ 외래키·CHECK·시드 없음. 11g 호환(IDENTITY·MERGE 없음). 073 은 다른 작업이 예약 — 072 뒤 이 파일을 한 번만. 적용은 DBA. 배포 순서: DB 먼저.
-- ⚠️ 멱등하지 않다. 적용한 뒤에는 고치지 않는다(체크섬).
-- 확인: SELECT COUNT(*) FROM MENU_ORDER; SELECT COUNT(*) FROM MENU_ORDER_HEAD;  -- 둘 다 0
-- 되돌리기: 서버를 먼저 되돌린다(화면은 기본 순서로 돌아간다). DROP TABLE MENU_ORDER; DROP TABLE MENU_ORDER_HEAD; (감사 이력은 남는다)
--------------------------------------------------------------------------------

CREATE TABLE MENU_ORDER_HEAD (
    GROUP_ID    VARCHAR2(30 CHAR)  NOT NULL,
    REV         NUMBER(9)          DEFAULT 0 NOT NULL,
    UPDATED_AT  VARCHAR2(40 CHAR)  NOT NULL,
    UPDATED_BY  VARCHAR2(7 CHAR),
    CONSTRAINT PK_MENU_ORDER_HEAD PRIMARY KEY (GROUP_ID)
);

CREATE TABLE MENU_ORDER (
    GROUP_ID    VARCHAR2(30 CHAR)  NOT NULL,
    ITEM_ID     VARCHAR2(100 CHAR) NOT NULL,
    SORT_NO     NUMBER(4)          NOT NULL,
    CONSTRAINT PK_MENU_ORDER PRIMARY KEY (GROUP_ID, ITEM_ID)
);

COMMENT ON TABLE PERM_CHANGE_LOG IS '권한·관리 변경 이력. TARGET_EMP_NO·TARGET_ROLE 은 최대 하나만 채움. 둘 다 NULL 이면 전 직원 공통 설정(ITEM menu_order:*)';
