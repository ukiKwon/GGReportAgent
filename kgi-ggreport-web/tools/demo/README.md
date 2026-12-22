# 임원 시연용 진행 건 만들기 (seed_demo_progress.py)

'기관별 일정'(영업추진 준비 › 일정관리 › 기관별 일정, 16단계 진행률)에 보일 진행 건 5개를 서버 API로만 만든다. 표준 라이브러리 python 3.8+ 하나로 돌고 DB를 직접 건드리지 않는다.

- 실행: `python seed_demo_progress.py --base http://localhost:8080 --emp 1655734` (먼저 `--dry-run` 으로 목록만 보기, 확인 질문 생략은 `--yes`)
- 만드는 건: 1단계 진행 중 / 2단계 진행 중 / 3단계 완료 / 4단계 완료(수익성 확정, 한국수치모델개발원) / 7단계 진행 중(이사회 준비). 제출 완료·탈락은 만들지 않는다(화면에서 진행).
- 기관은 이름으로 DB에서 찾고 없으면 건너뛴다(`--inst "이름,이름"` 으로 바꿈). 이미 진행 건이 있는 기관은 현재 단계만 출력한다(다시 돌려도 안전).
- 사전 설정: 1655734는 팀원이라 목표 지정에 팀장 결재가 필요하다 → 서버 `config/application.properties`에 `ggreport.bid-target.approval-skip.enabled=true` 후 재기동(운영·내부망 DB에서는 기동 거부). 꺼져 있으면 도구가 멈추고 안내한다.
- 팀 범위: 목표 지정은 기관 종류가 계정 팀 소관이어야 한다(공공기관팀 = 공공기관·교육청·지방공기업). 지자체 기관은 건너뛴다.
- 개설 결재 스위치 `ggreport.prep.open-approval.enabled` 는 꺼져 있어야 한다(기본값 꺼짐). 4단계는 `docs/samples`의 샘플 수익성 분석표(없으면 빈 PDF)를 올린다.
- **누가 보나**: 기관별 일정 메뉴는 영업부장·대표·본부장 전용(nav.js 63-65·135, 서버 EventSchedules.execViewer, 그 밖은 403). 1655734는 영업팀원이라 메뉴가 보이지 않는다 → 시연은 영업부장(시드 기준 2674805 박영업, 본부장 1473958 백수아) 등 부장·임원 계정으로 로그인해서 본다. 진행률 확인용: `--viewer 2674805`.
- 되돌리기: DB를 직접 지우지 않는다. 화면에서 건마다 [제안 준비 중단](팀장 결재), 목표 기관은 [목표 기관에서 제외]. 시험 DB라면 시연 DB 초기화를 쓴다.
- 앞단 인증이 있는 서버면 `--header "이름: 값"` 으로 넘긴다(저장소에 비밀값을 두지 않는다).

## 12-23 시연 데이터 — 실행 순서(시연PC, 12-22 추가)

범위: ①목표/관심 기관 설정 ②입찰공고 대시보드·기관상세 ③제안 준비 현황·상세 ④주요 일정. 기준 보고 `handoff/agents/planner/2026-12-22_0013_ad549ea8.md`, 기존 10곳 적재 순서 `docs/시험안내/2026-12-21_2000_main_시연데이터_대리G.html`.
일치 기준: **대리 G 의 2026 목표 ∪ 대리 G 관심(♥) = 제안 준비 현황 '끝난 건 포함' '내 작업' 기관**(양방향 차이 0). 이력용 건은 같은 팀 다른 계정이 담당해 대리 G 현황에 섞이지 않는다.
모든 명령의 비밀번호는 터미널 프롬프트(`-p`)에 직접 입력한다. 서버(8080)는 아래 2번 설정으로 재기동한 상태에서 쓴다. 도구는 `--dry-run`(읽기만)으로 먼저 목록을 본 뒤 `--yes` 로 실행한다.

0. **백업** — `mysqldump -u <계정> -p --default-character-set=utf8mb4 ggreportdb > backup_demo_YYYYMMDD.sql`
1. **계정(없으면 만들고, 다른 사람 행이면 백업 뒤 대리 G·F로 맞춘다, 멱등)** — `mysql -u <계정> -p --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web/tools/demo/seed_demo_accounts.sql`
   - 왜: 대리 G(1655734)가 USERS 에 ACTIVE 로 없으면 서버가 403 '사용할 수 없는 계정입니다.'(코드 `CallerService.require`·`MenuGuard.requireActiveUser`). 1655734 는 마이그레이션·로컬 시드(L01~L07)에 없는 시연 전용 계정이다. 대리 F(4826153)는 로컬 시드 `src/test/resources/db-local/mysql/L05_org_public_staff.sql`(apply-mysql 자동)이 만드는 공공기관팀 계정과 같다 → 이미 맞으면 건너뛴다. 어느 PC든 같은 결과(12-22 통일): 다른 사람 행이면 원래 행을 출력하고 `DEMO_ACCOUNT_BAK`(+개별 권한 `DEMO_ACCOUNT_PERM_BAK`·조직 범위 `DEMO_ACCOUNT_SCOPE_BAK`)에 처음 한 번만 백업한 뒤 덮어쓴다. 가드: `DATABASE()=ggreportdb`·팀장 5640327·조직 T_SALES_PUBLIC 이 있어야 돈다. 감사 기록(ACCESS_LOG·PERM_CHANGE_LOG·BID_PREP_ACT)은 건드리지 않는다. 되돌리기는 파일 맨 아래 주석.
   - 정식 경로로 만들려면 시스템 관리 > 사용자 등록(`POST /sysadmin/users` → `UserAdminService.create`) 후 소속 `PUT /sysadmin/users/{사번}/org {"org_unit_cd":"T_SALES_PUBLIC"}`.
   - 사번 확인: `seed_verify_demo.sql` ⓪ 표에서 둘 다 ACTIVE·T_SALES_PUBLIC 이어야 한다. 같은 팀 다른 후보는 5934710 배지아·2189346 임도현(L01 시드, 공공기관팀) — `--history-emp` 로 바꿔 쓸 수 있다.
   - 사업계획 반입(inst_pack_load `--admin`)이 필요하면 관리자 계정도(`seed_admin_account.sql`, 9100001).
2. **서버 설정** — `config/application.properties` 에 `ggreport.bid-target.approval-skip.enabled=true`(팀원 목표 지정에 팀장 결재 건너뛰기, 로컬 전용), `ggreport.prep.watch.enabled=true`(관심 건, 기본 켜짐), `ggreport.prep.open-approval.enabled` 는 꺼짐 → 재기동.
3. **기존 시연 10곳** — 시험안내 12-21 의 순서(inst_pack_load → `seed_demo_progress.py` 단계별 → `--end` 로 탈락·중단)를 그대로. 이미 끝낸 PC 는 건너뛴다(멱등).
   - **국민연금 12-09 회의록 '할 일' 0.13%p 정정**: `inst_pack_load.py --only nps --kinds minutes,memos` 를 다시 돌려도 **값은 바뀌지 않는다** — 회의록은 같은 제목+날짜가 있으면 '건너뜀'(`minutes_exists`, 멱등 규칙), 새로 생기는 것은 0건이다. 메모(`memos`)는 문구가 다르면 새 줄로 더해진다. 이미 0.12 로 올라간 회의록 항목은 화면 '이사회 자료 > 회의록'에서 12-09 회의록의 '할 일' 항목 문구를 0.13%p 로 고친다(수정 이력이 남는다). 확인은 `seed_verify_demo.sql` ⓪-2.
4. **관심(♥) + 관심 준비 건 2~3곳** (10곳과 다른 공공기관; ♥ 만 있으면 현황에서 빠지므로 준비 건까지 함께 만든다)
   - `python seed_demo_progress.py --emp 1655734 --watch "기관A,기관B,기관C" --dry-run` → 이상 없으면 `--yes`. 서버는 `POST /preps/watch/begin` 한 번으로 ♥ 와 건을 만들고 바로 담당·진행 중으로 시작한다. 이후 공고 확인·기관 분석·수익성 확정(4단계)과 샘플 첨부(공고 원본·RFP 붙임)까지. 올해 목표 기관은 409 ALREADY_GOAL 로 막힌다.
5. **이력 10곳 이상**(같은 팀 다른 계정)
   - `python seed_demo_progress.py --history-emp 4826153 --history-inst "기관1:lost,기관2:contracted,기관3:stop,auto:9" --dry-run` → `--yes`. 종류 생략 시 탈락→협약 완료→중단 순서로 돌려 배정, `auto:N` 은 이름순으로 팀 소관·시연 10곳 밖·목표 목록에 없는 기관을 고른다(실행 전 목록을 보고 데이터 근거가 있는 기관인지 확인).
   - 각 건: 목표 → 확정 → 사전준비 → 공고 확인·분석·수익성 → **전산 담당 배정 결재 승인(작업함 작업 생성 — 제안서 작업이력에 나오는 조건)** → 샘플 첨부 → 끝냄. 중단은 영업팀장(5640327) 호출. 중간에 멈춘 건은 끝내지 않고 보고하며 `--continue` 로 이어 간다.
6. **단계별 샘플 첨부(기존 10곳)** — `python seed_demo_progress.py --emp 1655734 --attach-fill --dry-run`(기본 대상 = 시연 10곳, `--inst` 로 바꿈) → `--yes`. 빈 종류만 올리고 이미 있는 것·'대상 아님' 단계·제출 결재 뒤 잠긴 종류는 건너뜀. 종류 한정: `--attach-kinds "NOTICE,FIN_DOC"`.
   - 샘플 = `docs/samples/senario/*`(내용 가짜, 문서 안 기관 이름은 한국수치모델개발원), 올릴 때 이름만 `<종류>_<기관>` 으로 바꾼다. 수익성분석표(T3)는 `수익성분석표_샘플_가짜값.xlsx` 를 `수익성분석표_<기관>.xlsx` 로 올려 확정본 지정(신규 건은 4단계 op, 기존 건은 T3 가 비었을 때만).
7. **날짜 보정** — `mysql -u <계정> -p -t --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web/tools/demo/seed_fix_check_dates.sql`(대리 G 제출 완료 3건, 건이 정확히 3건일 때만).
8. **검증** — `mysql -u <계정> -p -t --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web/tools/demo/seed_verify_demo.sql` (읽기 전용, 각 표 머리 주석에 '기대 결과'). 요약: ⓪ 계정 둘 다 ACTIVE·공공기관팀 / ⓪-2 국민연금 TODO 0.13 / ⓐ 빠짐·남음 0행·X=Y / ⓑ 제안 준비이력·작업이력 ≥10, 탈락·협약 완료·중단 섞임 / ⓒ NOTICE·T3 빈 건 0행 / ⓓ 12-23 이후 행사 1행 이상.
9. 마지막으로 화면에서 대리 G 로 로그인해 ①~④ 를 눈으로 확인(SQL 은 화면 판정을 흉내 낸 것이라 어긋나면 화면이 맞다).

**도구 시험(서버 없음)**: `python -m unittest discover -s kgi-ggreport-web/tools/demo -p "test_seed_demo_progress.py"`

## 대리 Z의 우리 팀 작업함 시연 목록만 맞추기

사용자12-17 결정: 제품 공통 조회 규칙은 바꾸지 않고 시연 계정의 목록만 제안 준비 현황에 맞춘다. 소스 화면은 `frontend/js/designer.js`, API는 `GET /tasks/board?scope=team`이다. 화면 문구에는 공백이 있어 `우리 팀 업무`로 검색한다.

이 옵션은 기존 팀 목록과 **해당 계정의 내 제안 준비 현황 건 번호**를 교집합으로 줄인다. 기관 종류는 기존 소관 팀 매핑의 공공기관·교육청·지방공기업(공기업 별칭 포함)만 남긴다. 이름이 같아도 다른 회차의 건은 넣지 않는다. 표시 행과 `counts.team`을 함께 좁히며, 내 업무 행·건수·다른 사용자·읽기 전용 사용자·기존 상세/쓰기 권한은 유지한다. 실제 제안서 작업이 없는 준비 건은 새로 만들지 않는다.

### 원래 시연 PC에 적용

1. 변경 소스를 받은 뒤 기존 방식으로 WAR를 빌드한다. 이 Cloud의 `localhost`는 시연 PC가 아니므로 Cloud에 적용했다고 다른 PC에 반영되지는 않는다.
2. 원래 시연 PC의 git 미추적 `config/application.properties`에 `task-board-demo.properties.example`의 두 키만 반영한다. 대상 사번은1655734다. 제품 코드에는 이 사번을 기본값으로 넣지 않았다.
3. 원래 시연 서버를 재기동한 뒤 대리 Z의 작업함에서 **우리 팀 업무**를 연다. 적용되면 표 위에 시연 범위 안내가 나온다.
4. 아래 읽기 전용 비교 도구로 현황과 작업함의 차이를 확인할 수 있다. 도구는 GET만 사용하며 파일 업로드·작업 생성·종료·삭제를 하지 않는다.

```sh
python kgi-ggreport-web/tools/demo/compare_task_board.py --base http://localhost:8080 --emp 1655734 --out demo-taskboard-check.json
```

출력의 `keep`은 현재 두 목록에 함께 있는 공공 소관 작업, `outside_demo_scope`는 남아 있으면 안 되는 행이다. `dashboard_without_listed_task`는 현황에는 있으나 현재 작업함 조회에 없는 건으로, 실제 작업이 없거나 기존 권한 범위에서 빠진 것일 수 있다. 이것을 채우기 위해 이 도구가 작업을 임의 생성하지 않는다. `demo_scope=true`가 적용 여부다.

모든 환경 사본의 기본값은OFF·대상 사번 공란이다. 명시적으로 켠 경우만 로컬 DB와 사번 형식을 확인한다. Oracle·JNDI·원격 데이터소스에서는 활성화하지 않는다. DB 표·칼럼·데이터 변경이 없어 새 마이그레이션은 필요 없으며 매퍼의 기존 TYPE 조회는 Oracle11g·MySQL 공통 SQL이다.

### 되돌리기

`ggreport.demo.task-board.enabled=false`로 바꾸고 시연 서버를 재기동한다. 이 옵션이 바꾼 작업·결재·첨부·이력 데이터가 없으므로 원복 SQL은 없다.

### 도구 시험

```sh
python -m unittest discover -s kgi-ggreport-web/tools/demo -p 'test_compare_task_board.py'
```


## 남은 제안서 작업·제출·이력 이어가기

`demo_history_workflow.md`의 실행 계획과 `resume_demo_history.py`를 사용한다. 기존 `seed_demo_progress.py`를 다시 실행하여 같은 기관의 새 건을 만들지 않는다. 새 도구는 기본 읽기 전용이며, 명시된 기존 진행 건과 실제 협업 계정으로만 일반 API를 진행한다. 배정 승인·파일 업로드·전산/영업 결재·제출 확인을 건너뛰지 않는다. 기존 종료 건을 재개하지 않는다.

원래 Windows PC의 현재 DB·계정·결재자는 Cloud와 별개다. 원래 PC에서 계획을 확인한 다음 적용해야 그 PC의 작업·이력이 바뀐다. Cloud의 H2 API 시험은 정상 처리 경로 검증이며 원래 PC 적용 증거가 아니다. 샘플 첨부는 가상 자료이고 실제 기관의 제출 문서로 사용하지 않는다.

`sample_reassignment_plan.md`와 `sample_reassignment_audit.py`는 과거 제안된 샘플 5건의 **읽기 전용** 조사용이다. 이번 도구가 L02를 켜거나 담당자·과거 감사 기록을 덮어쓰지 않는다. 대리 Z의 목록 정리는 위 시연 필터를 사용한다. 새 DDL·시드·마이그레이션은 없으므로 apply-mysql 및 Oracle 마이그레이션에 추가할 번호도 없다. 기존 데이터 변경은 정식 API가 처리한다.


## PC 간 동일화 — bootstrap_demo.py

`demo_baseline.json`이 시연 데이터의 정답이다(시연 10곳·단계·끝난 종류, 관심·이력 기관, 칸 날짜 보정, 국민연금 할 일 문구). `bootstrap_demo.py`는 DB를 **읽기만** 해서(조회 전용 세션 + 쓰기 문장 거부) 기준과 비교하고, 없는 것만 넣는 명령을 고정 순서로 찍어 준다. localhost의 `ggreportdb`와 로컬 가상 계정 DB에서만 돈다(아니면 종료 코드 2). 비밀번호는 프롬프트로만 입력한다.

| 명령 | 하는 일 |
|---|---|
| `check` | 없음·맞음·다름·시연 밖 잔여 표. `--snapshot 파일`, `--emit-baseline`(이력·관심 후보 출력) |
| `verify` | `seed_verify_demo.sql`을 범위 지정·범위 없음으로 두 번 돌려 결과가 같은지 비교 |
| `clean` | 정리 후보 목록과 백업 명령만 출력(삭제 없음, `--execute`는 아직 거부) |
| `load` | 없는 것만 넣는 기존 도구 명령을 순서대로 출력(실행 없음, `--execute`는 아직 거부) |
| `diff a b` | 스냅샷 두 개 비교. 같으면 '변화 0' |

종료 코드: 0 = 전부 맞음·잔여 0 / 1 = 차이·잔여·기준 미정 / 2 = 가드 거부·오류.

```
cd /d c:\github\GGReportAgent
py -3 kgi-ggreport-web\tools\demo\bootstrap_demo.py check --user ggreport --snapshot %TEMP%\snap1.json
py -3 kgi-ggreport-web\tools\demo\bootstrap_demo.py load --user ggreport
```

변화 0 확인 순서: ① `check --snapshot snap1` → ② `load`가 찍은 명령 실행(시연 PC가 아닌 DB에서만) → ③ `check --snapshot snap2`, 이어서 `load`가 '할 일 0건'인지 확인 → ④ 원래 멱등인 명령(계정 SQL, inst_pack `--execute`, 단계 `--continue`, `--attach-fill`, 보정 SQL)을 한 번 더 → ⑤ `check --snapshot snap3` 후 `diff snap2 snap3`이 '변화 0'.

이력·관심 기관은 반드시 `load`가 찍은 명령(기준 파일의 이름)으로 넣는다 — `auto:N`은 PC마다 다른 기관을 고르므로 쓰지 않는다. 관심 기관은 12-22 실측으로 국토연구원·근로복지공단본부 2곳을 `FIXED`로 확정했다(사립학교교직원연금공단은 올해 활성 목표가 있어 관심 불가 — `goal_extra`의 '시연 목표'로 옮겼고 잔여 R1·R2·R4에서 빠진다). 이력 10곳은 이 PC에 대리 F 담당 끝난 건이 없어 `UNUSED`(이력 미사용, 시연 범위 밖)로 두며 종료 코드에 영향이 없다 — 나중에 쓰려면 `check --emit-baseline` 출력을 `items`에 옮기고 `status`를 `FIXED`로 바꾼다. `PENDING`·`PROVISIONAL`이면 `check`가 종료 코드 1을 낸다.

기준 항목의 선택 키: `db_name`(기준 이름과 DB 기관명이 다를 때 — 경기도시장상권진흥원 → 재단법인경기도시장상권진흥원), `attach_exempt`(제출 결재 뒤 끝난 건은 첨부가 잠겨 NOTICE 요구 면제 — 한국도로교통공단·서울교통공사·인천교통공사).

삭제(`clean --execute`)와 실행(`load --execute`)은 아직 없다. 끝난 옛 건의 삭제는 건 번호를 참조하는 표 전수 조사·첨부 파일 처리·감사 기록 영향 검토 뒤에 만든다.

## 로그인 목록 DB 사용자 켜기(ggreport.login.directory.enabled)

로그인 화면의 사용자 목록에 DB(USERS)의 사용 중 인원을 함께 보이게 하는 스위치다. 인증 없이 사용자 목록이 나가므로 기본은 꺼짐이고, 아래를 모두 지킬 때만 켠다.

1. 그 PC의 로컬 MySQL(JNDI 없음)일 때만 효력이 있다 — 내부망(Oracle·JNDI)에서는 켜도 서버가 강제로 끈다.
2. `true`는 그 PC의 `config/application.properties`에만 넣는다. `config-envs/` 견본은 `false`로 둔다(시험이 확인한다).
3. USERS에 시드·가상 인원만 있을 때만 켠다. 실명이 든 DB나 운영 DB 사본이면 켜지 않는다.
4. 다른 PC에서 8080에 닿지 않게 한다(`server.address=127.0.0.1` 또는 방화벽).
5. 시연이 끝나면 `false`로 돌리고 재기동한다.
