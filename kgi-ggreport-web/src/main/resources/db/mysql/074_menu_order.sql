-- -----------------------------------------------------------------------------
-- kgi-ggreport-web — MySQL 미러 (074) : 사이드바 메뉴 순서 (정본 db/oracle/074_menu_order.sql — 규칙·배포 순서·되돌리기는 정본 헤더)
-- ⚠️ 정본이 아니다. ⚠️ 멱등하지 않다 — 072 뒤(073 은 다른 작업 예약) 한 번만. 적용한 뒤에는 고치지 않는다(체크섬).
-- 적용: mysql -u <계정> -p --default-character-set=utf8mb4 ggreportdb < 074_menu_order.sql
-- 되돌리기: DROP TABLE MENU_ORDER; DROP TABLE MENU_ORDER_HEAD; (감사 이력은 남는다)
-- ⚠️ 외래키·CHECK·시드 없음.
-- -----------------------------------------------------------------------------
SET NAMES utf8mb4;

CREATE TABLE MENU_ORDER_HEAD (
    GROUP_ID    VARCHAR(30)  NOT NULL,
    REV         INT          NOT NULL DEFAULT 0,
    UPDATED_AT  VARCHAR(40)  NOT NULL,
    UPDATED_BY  VARCHAR(7),
    PRIMARY KEY (GROUP_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE MENU_ORDER (
    GROUP_ID    VARCHAR(30)  NOT NULL,
    ITEM_ID     VARCHAR(100) NOT NULL,
    SORT_NO     SMALLINT     NOT NULL,
    PRIMARY KEY (GROUP_ID, ITEM_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE PERM_CHANGE_LOG COMMENT = '권한·관리 변경 이력. TARGET_EMP_NO·TARGET_ROLE 은 최대 하나만 채움. 둘 다 NULL 이면 전 직원 공통 설정(ITEM menu_order:*)';
