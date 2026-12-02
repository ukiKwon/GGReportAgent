-- ⛔ 로컬·시험 DB 전용. 조직표 범위 스위치(ORG_MODE/ENFORCE)를 끈다 — 가드 없음, 언제나 안전한 쪽(옛 규칙으로 즉시 복귀, 재기동 불필요).
SET NAMES utf8mb4;
UPDATE COMMON_CODE SET ENABLED = 0, UPDATED_AT = '2026-12-03T00:00:00+09:00' WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE';
