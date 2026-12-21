# 시연 데이터 적용 방법 — 여기부터 읽는다

> 시연 PC에서 "시연 데이터를 어떻게 넣더라?" 싶을 때 이 파일 하나만 열면 된다. (2026-12-22 작성)

## 한 줄 요약

**`git pull` → 세팅 순서표 `docs/시험안내/2026-12-21_2350_main_시연PC세팅순서.html`을 브라우저로 열고 맨 위 '명령만 따라 하면 됨' 칸부터 차례로 실행.**
단계마다 '성공 판정'과 '멈춤' 조건이 적혀 있다. 멈춤에 걸리면 출력 그대로 복사해 Claude에게 붙인다.

## 왜 `apply-mysql.mjs`에 시연 데이터가 없나

두 가지는 일부러 나눠 두었다.

| | `kgi-ggreport-web/tools/db/apply-mysql.mjs` | `kgi-ggreport-web/tools/demo/` |
|---|---|---|
| 하는 일 | **DB 구조 변경**(마이그레이션 `NNN_*.sql`) | **시연용 가짜 데이터** 넣기 |
| 어디까지 가나 | 개발·운영 DB까지 그대로 따라간다 | 시연 PC 로컬 DB에만 |
| 이번(12-22) 변경 | `123_prep_attach_rev`(공동작업 판 이력 칸) | 계정 SQL·진행/이력 채우기(파이썬)·검증 SQL |

시연 데이터를 마이그레이션에 넣으면 운영 DB에도 가짜 계정·가짜 이력이 들어간다. 그래서 따로 두었고, 계정 SQL에는 운영 DB에서 돌지 않게 막는 가드가 있다.
진행·이력 데이터는 SQL로 직접 넣지 않고 **파이썬 도구가 화면과 같은 서버 API를 불러** 만든다 — 실제 업무 흐름처럼 결재·이력 기록이 남게 하려고.

## 큰 순서 (자세한 명령은 순서표)

1. **설정** `kgi-ggreport-web/config/application.properties` — out-local 견본을 복사하고 순서표 0-4의 값(아카이브 AI 키, 적재 동안만 `approval-skip=true`, `prep-rev-enabled=true`)을 넣는다. 비밀번호·비밀값은 이 파일에만.
2. **DB 구조** `node kgi-ggreport-web/tools/db/apply-mysql.mjs` → `--status`에 123번까지 적용됐는지 확인.
3. **시연 계정** `mysql ... ggreportdb < kgi-ggreport-web/tools/demo/seed_demo_accounts.sql` → 어느 PC든 1655734=대리 G, 4826153=대리 F로 맞춘다(원래 행은 `DEMO_ACCOUNT_BAK`에 백업).
4. **서버 기동** → **DB 백업**(mysqldump).
5. **시연 데이터** `kgi-ggreport-web/tools/demo/`
   - `inst_pack_load.py` — 기관 자료 묶음·뉴스
   - `seed_demo_progress.py` — 대리 G 목표/관심·진행 건(`--watch`), 그 외 기관 10곳 이력(`--history-inst`), 빈 첨부 채우기(`--attach-fill`). 늘 `--dry-run`으로 먼저 보고 `--yes`.
   - `seed_fix_check_dates.sql` — 확인일 보정
6. **검증** `seed_verify_demo.sql` — 기대: 목표·관심 = 제안현황 차이 0행, 이력 10곳 이상, 빈 첨부는 '해당 없음'뿐, 일정 빈 날짜 0.
7. **원복** `approval-skip=false`로 바꾸고 서버 재기동.
8. (선택) **OnlyOffice 웹 편집** — 순서표 7b. WSL을 띄울 수 있을 때만, `jwt-secret`은 OnlyOffice 서버 값과 같게.
9. **시연 뒤** 순서표 8) — 뉴스 반입용 관리자 9100001 비활성.

## 같이 볼 파일

- 시연 동선·리허설 체크: `docs/시연/2026-12-23_시연_리허설체크.md`
- 아카이브 시연 질문: `docs/시연/2026-12-23_아카이브_시연질문.md`
- 도구 설명: `kgi-ggreport-web/tools/demo/README.md`
- 시연 범위(사용자 12-22): 대리 G로 ①목표/관심기관 설정 ②입찰공고 대시보드·기관상세 ③제안현황 대시보드·각 상세 ④주요 일정 + 기관 아카이브 AI 검색 + 공동작업. 목표·관심과 제안현황은 반드시 일치.
