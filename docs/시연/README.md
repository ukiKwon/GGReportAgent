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
8. (선택) **OnlyOffice 웹 편집** — 순서표 7b. Windows 직접 설치(아래 C-3·F — 이 OS에는 WSL·Docker 불가), `jwt-secret`은 OnlyOffice 서버(`local.json`) 값과 같게.
9. **시연 뒤** 순서표 8) — 뉴스 반입용 관리자 9100001 비활성.

## 같이 볼 파일

- 시연 동선·리허설 체크: `docs/시연/2026-12-23_시연_리허설체크.md`
- 아카이브 시연 질문: `docs/시연/2026-12-23_아카이브_시연질문.md`
- 도구 설명: `kgi-ggreport-web/tools/demo/README.md`
- 시연 범위(사용자 12-22): 대리 G로 ①목표/관심기관 설정 ②입찰공고 대시보드·기관상세 ③제안현황 대시보드·각 상세 ④주요 일정 + 기관 아카이브 AI 검색 + 공동작업. 목표·관심과 제안현황은 반드시 일치.

---

## 12-22 추가 결정과 작업 (오늘할일 세션 — 전체 정리)

### A. 사용자 결정 (2026-12-22)
- **원칙**: git pull 뒤 apply-mysql과 시연 도구를 돌리면 **모든 PC가 같은 업무 상태**여야 한다. 도구는 이미 있는 것을 확인해 없는 것만 넣고, 시연 이외 데이터는 정리한다. PC 구분(자택·개발·시연)에 집착하지 않는다.
- **필수 기능**: ①공동작성(OnlyOffice 웹에서 함께 고치기) ②기관 아카이브 검색의 LLM(exaone3.5:2.4b, 이 PC·시연PC 설치됨). 둘 다 시연에서 빼지 않는다.
- **정리 범위**: 시연 계정(1655734·4826153)과 시연 기준 기관 23곳(시연 10 + 관심 3 + 이력 10)에 걸린 다른 계정 데이터까지. 끝난 옛 건은 건 데이터만 지우고 감사 기록은 남긴다. 삭제는 백업·목록 출력·사용자 y 확인 뒤에만. **시연PC 적용은 시연 뒤**(오늘은 차이·잔여 목록까지).
- **아카이브 '작년 선정 은행' 답 첫 문장**(서버가 약정 기록으로 조립, 국민은행 한정 아님): 같은 은행이면 `작년 선정 결과는 ○○은행이며 현재도 ○○은행이 운영 중입니다.`, 다르면 `작년 선정 결과는 ○○은행이며 현재는 △△은행이 운영 중입니다.`, 기록이 없거나 둘 이상이면 문장 없음. AI 문장 중 '작년 선정 결과 … 지금도 유효' 꼴은 버린다(security N-2).
- **PT·사후관리 일정 규칙**(모든 기관 동일, 실제값 불필요): PT는 공고 마감일과 같은 주(월~일) 안, 선정 건은 협약 시작일 전에 협약 이행 사후관리가 모두 순차 완료(완료일 ≤ 12-22).
- 사용자가 직접 하는 일은 비밀번호가 필요한 실행과 `config/application.properties` 확인·추가뿐이다. 요청은 경로와 전체 명령으로 한다.

### B. 코드·데이터에 반영된 것 (미커밋 → 푸시 전 PUSH-GATE)
- **한국도로교통공단**: PT 2026-10-22(마감 10-20 주 안), 결과 '당행(KB국민은행) 선정·협약 완료'. 선정 10-29·우선협상 10-29·협약서 11-12·협약체결품의 11-16·사후관리 11-20·협약식 11-24, 협약 시작 2027-01-13. (`inst_pack/koroad.json`, `seed_demo_progress.py` AFTER_PLAN·AFTER_DATES, `seed_fix_check_dates.sql`)
- **사학연금**: PT 12-28 → 12-24(마감 12-21 주 안). 시연 제외(Q14)면 영향 없음.
- **시험**: `test_seed_demo_progress.py`(45건 통과, PT 마감주·사후관리 순차 검사 포함), `inst_pack_load.py --selftest` 통과.
- **아카이브**: `ArchiveLlm.java` N-2(시점낱말 뒤 '선정 결과'+유효 표지 문장 버림), `ArchiveSearchService.java` 서버 첫 문장 `selectionLead`. 시험(ArchiveLlm·ArchiveApi 121·DemoAnswers·QueryIntent) 통과. 다시 열기(rebuild)에서는 첫 문장이 나오지 않는다(범위 밖).
- **계정 SQL**: `seed_demo_accounts.sql`이 결재자(`APPROVER_EMP_NO`=5640327·`APPROVER_MANUAL`=1)만 다른 행도 바로잡는다(권한 백업·삭제는 그대로). → **순서표 4-1의 '화면에서 상위 결재자 지정'은 계정 SQL로 대체된다.**
- **부트스트랩**(`tools/demo/bootstrap_demo.py` + `demo_baseline.json` + `test_bootstrap_demo.py` 24건 통과): `check`(없음/맞음/다름/시연 밖 잔여 표), `verify`(검증 SQL 범위·무범위 두 번), `clean`(삭제 목록만), `load`(없는 것만 기존 도구 명령을 고정 순서로 출력), `diff`(스냅샷 비교). 모두 읽기 전용, `--execute`는 시연 뒤 구현. 이력 10곳·관심 3곳은 아직 미정(`PENDING`/`PROVISIONAL`) — DB에서 `check --emit-baseline` 출력으로 확정. 이력은 `auto:N`을 쓰지 않는다(재실행 때 새 건이 생기는 원인).

### C. 이 PC에서 사용자가 실행할 명령 (전체 경로)
**C-1. 부트스트랩 점검(읽기 전용, 비밀번호 프롬프트)** — `check`는 종료 코드 1이 정상(기준 미정).
```
cd /d c:\github\GGReportAgent
C:\dev\python\python.exe c:\github\GGReportAgent\kgi-ggreport-web\tools\demo\bootstrap_demo.py check --user ggreport --emit-baseline
C:\dev\python\python.exe c:\github\GGReportAgent\kgi-ggreport-web\tools\demo\bootstrap_demo.py verify --user ggreport
C:\dev\python\python.exe c:\github\GGReportAgent\kgi-ggreport-web\tools\demo\bootstrap_demo.py load --user ggreport
```
**C-2. 공고 기록 42곳 목록 뽑기** — 12-17 시연 데이터를 넣은 PC에서(출처: 12-17 메인이 `kq_x.js`로 `POST /institutions/{id}/notice-rounds/judgments` 호출, 원문 `handoff/agents/frontend-dev/2026-12-17_1413_a49d9a59.md` 3절). 건수 확인 후 파일로 저장:
```
cd /d c:\github\GGReportAgent
mysql -u ggreport -p --default-character-set=utf8mb4 ggreportdb -e "SELECT COUNT(DISTINCT INSTITUTION_ID) AS 기관수 FROM NOTICE_ROUND_LOG WHERE OPINION LIKE '[시연 임시 2026-12-17]%';"
mysql -u ggreport -p --default-character-set=utf8mb4 ggreportdb -B -e "SELECT i.NAME_KO, i.TYPE, l.STATUS_CD, l.NOTICE_START_DATE, l.NOTICE_END_DATE, l.HANDLER_EMP_NO FROM NOTICE_ROUND_LOG l JOIN INSTITUTIONS i ON i.INSTITUTION_ID = l.INSTITUTION_ID WHERE l.OPINION LIKE '[시연 임시 2026-12-17]%' ORDER BY i.NAME_KO;" > kgi-ggreport-web\tools\demo\notice_demo_42.tsv
```
(이 목록으로 '없는 기관만 넣는' 적재 도구를 `tools/demo/`에 만들 예정 — 아카이브 시연 데이터 J 기관이 이 42곳에 기대고 있다.)

**C-3. OnlyOffice 문서 서버 직접 설치 (Windows 10 1809, 관리자 cmd)** — 공식 지원 OS는 Windows Server 2016+라 1809는 비공식·시험 필요. 시연PC도 같은 OS라 같은 절차.
- 설치본(이미 받음, 반입 대상): `C:\dev\_dl\onlyoffice\onlyoffice-documentserver.exe`(v10.0.0, 916MB, SHA256 5106656f…1cc5 = GitHub 릴리스 공개값), `onlyoffice-documentserver-prerequisites.exe`(640MB, SHA256 44e9ce4d…68da, 이 PC에서 계산). 서명 둘 다 Valid(Ascensio System SIA). 받을 때 회사망 때문에 `curl --ssl-no-revoke`(인증서 폐기 조회만 생략, 사슬 검증 유지)를 썼다. 시연PC에는 이 폴더를 복사해 가져간다.
```
"C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\install_onlyoffice.cmd" "C:\dev\_dl\onlyoffice" 8701
powershell -NoProfile -ExecutionPolicy Bypass -File "C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\configure_onlyoffice.ps1"
"C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\check_onlyoffice.cmd" 8701
```
`/healthcheck`가 `true`이면 정상. 이어서 `c:\github\GGReportAgent\kgi-ggreport-web\config\application.properties`에 `ggreport.onlyoffice.enabled=true`, `doc-server-url=http://localhost:8701`, `app-base-url=http://localhost:8080`, `jwt-secret`(설정 단계에 넣은 값과 같게), `link-secret`(임의 긴 값)을 넣고 8080 재기동. 위험(RabbitMQ·Erlang·포트 80/8000·한글 글꼴·백신/EDR 예외·메모리·JWT 불일치)과 대안은 `kgi-ggreport-web/tools/onlyoffice/README.md`. 실제 설치·동작은 아직 시험 전(두 계정 동시 편집·팀장 보기 전용·스위치 끄기 확인 필요, 근거 `docs/시험안내/확인완료_2026-12-22_0230_cowrite_웹에서함께고치기.html`).

**C-4. `config/application.properties` 조정** (제가 읽을 수 없어 사용자가 직접) — 순서표 0-4와 비교한 차이:
- 값 변경: `ggreport.archive.demo-answers=false`, `ggreport.bid-target.approval-skip.enabled=true`(적재 동안만, 끝나면 false 후 재기동).
- 추가: `ggreport.archive.llm-warmup=true`, `ggreport.archive.llm-top=4`, `ggreport.archive.llm-num-predict=400`, `ggreport.archive.llm-deadline-ms=120000`, `ggreport.archive.llm-cooldown-seconds=0`, 공동작업 판 이력 스위치(`prep-rev-enabled` 계열 — 정확한 키는 `docs/시험안내/2026-12-21_2350_main_시연PC세팅순서.html` 1b 참조).
- 이미 맞음: `archive.llm=true`, `llm-model=exaone3.5:2.4b`, `keep-alive=30m`, `llm-async=true`, `require-verified=false`, `ggreport.llm.ollama.enabled=true`와 models 목록.

### D. 12-22 현재 이 PC 상태 (확인한 것만)
- 로컬 MySQL(3306) 켜짐, 8080 꺼짐. 계정 1655734·4826153은 있고 결재자 5640327·수동(1) 정상.
- OnlyOffice 문서 서버는 설치·설정·점검 정상(12-22, 이 PC Windows 10 1809), 공동편집 단추·편집기 열림 확인, 다운로드 실패는 app-base-url 오타 수정으로 해결. `docker`·`wsl` 없음(1809라 WSL2·Docker Desktop 불가).
- 이 PC에 보안 프로그램(Genians 계열로 추정)이 있어 명령 실행 폴더마다 `%programdata%\Geni\Insights\logs` 빈 폴더가 생긴다 — `.gitignore`(`%programdata%/`)에 무시 규칙이 있어 커밋되지 않는다.

### E. 남은 일·미정
- 이력 10곳·관심 3곳 기준 확정(`check --emit-baseline` 출력 필요) — '근로복지공단본부' 이름 일치, 사립학교교직원연금공단이 관심인지 제출 완료 목표인지(`SUBMIT_PLAN`·`saku.json`과 순서표 어긋남).
- 순서표 `docs/시험안내/2026-12-21_2350_main_시연PC세팅순서.html`의 4-1(결재자)·4-5(도로교통 P8→P9)·4-6b·4-8(`auto:N` 안내)을 부트스트랩 `load` 출력 기준으로 고친다. 리허설체크(`2026-12-23_시연_리허설체크.md`) ③ '진행 중 8곳'·④ 날짜 구성(도로교통 PT 11-10 삭제·협약식 11-24, 연구재단 12-23·국민연금 01-20 제안발표 삭제, 사학연금 12-24)도 갱신.
- 이미 적재한 PC의 옛 PT 행(연구재단 12-23·국민연금 01-20)은 자동 삭제되지 않는다 — 화면에서 직접 지우거나 clean(시연 뒤)으로.
- 공고 42곳 적재 도구, nps 0.12→0.13 정정 스크립트화, `load/clean --execute`는 시연 뒤. 삭제 구현 전 FK 전수 조사·security 검토 필요.
- 이 PC에서 도로교통 등 변경분을 이미 적재한 PC에 반영하는 순서: `inst_pack_load.py`(PT 일정 PUT) → `seed_demo_progress.py` → `seed_fix_check_dates.sql`.
- 로그인 목록 DB 사용자(`ggreport.login.directory.enabled`, `tools/demo/README.md` 끝 절 — 시연은 단일 PC·로컬 MySQL). 켜기 전 USERS 실명 없음 확인.
- 판 이력(공동작성)을 쓰려면 `ggreport.prep-rev-enabled=true` 필요(견본은 false).
- 푸시: 18시 전(사용자 동의 12-22), PUSH-GATE(security·pm·cleaner) 뒤.

### F. OnlyOffice(공동작성) 문서 서버 설정 정보 (12-22 이 PC에서 설치·설정)
설치·설정 도구는 `kgi-ggreport-web/tools/onlyoffice/`(README 포함). 모든 명령은 **관리자 cmd**에서 실행한다(일반 PowerShell은 `Not elevated`로 막힘).
- **설치**: `"C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\install_onlyoffice.cmd"` — 설치본은 `C:\dev\_dl\onlyoffice\`(documentserver v10.0.0·prerequisites), 서명 Valid(Ascensio System SIA) 확인 뒤 `/SILENT`, 포트 8701. Windows 10 1809에서 설치 성공 확인. 서비스 `DsConverterSvc`·`DsDocServiceSvc`·`DsProxySvc` 자동 시작, 의존 PostgreSQL·RabbitMQ·Redis 자동 실행.
- **설정(JWT)**: `powershell -NoProfile -ExecutionPolicy Bypass -File "C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\configure_onlyoffice.ps1"` — 실행 중 `JWT secret`을 두 번 묻는다(입력은 화면에 안 보임).
  - **JWT 비밀 값은 미리 존재하지 않는다 — 실행할 때 사용자가 정한다**(영문·숫자 32자 이상). 임의 값 생성(일반 PowerShell): `-join ((48..57)+(65..90)+(97..122) | Get-Random -Count 40 | % {[char]$_})`
  - 저장 위치: 문서 서버 쪽 `C:\Program Files\ONLYOFFICE\DocumentServer\config\local.json`(원본은 백업 후 병합). 잊으면 관리자 cmd `notepad "C:\Program Files\ONLYOFFICE\DocumentServer\config\local.json"`의 `secret` 항목 확인.
  - 같은 값을 앱 `application.properties`의 `ggreport.onlyoffice.jwt-secret`에도 넣어야 한다. **비밀 값은 채팅·문서·커밋에 쓰지 않는다.**
- **확인**: `"C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\check_onlyoffice.cmd" 8701` — `/healthcheck`가 `true`면 정상.
- **앱 설정**(`kgi-ggreport-web\config\application.properties`, git 미추적·PC마다): `ggreport.onlyoffice.enabled=true`, `doc-server-url=http://localhost:8701`, `app-base-url=http://localhost:8080`, `jwt-secret=<위와 같은 값>`, `link-secret=<긴 임의 문자열>`. 이미 있는 키는 중복하지 말고 값만 고친다. 저장 뒤 8080 재기동, 마이그레이션 123 적용 확인: `node kgi-ggreport-web\tools\db\apply-mysql.mjs --status`.
- **시연PC도 같은 순서**(OS가 같은 1809): 설치 → 설정(JWT는 PC마다 새로 정해도 됨, 그 PC의 application.properties와만 맞으면 된다) → 확인 → 앱 설정.

### G. 시연 전 사용자 손 작업 체크리스트 (12-22 푸시 뒤 남은 것 — 터미널·로그인이 필요해 Claude가 못 하는 것)
푸시와 무관하지만 시연 전에 끝내야 한다. 끝나면 이 표의 칸에 표시하고, 출력 결과를 Claude에게 붙여 주면 기준 확정·도구 작성으로 이어진다.

| # | 할 일 | 어디서·무엇을 | 끝나면 |
|---|---|---|---|
| 1 | **이력 10곳·관심 3곳 기준 확정**(NEXT 231) | 위 **C-1** 명령 3개를 순서대로(`check --emit-baseline`→`verify`→`load`, 비밀번호는 터미널에서 직접 입력, `check`는 종료 코드 1이 정상). 출력 전체를 Claude에게 붙인다 | Claude가 `demo_baseline.json`의 `PENDING`/`PROVISIONAL`을 확정하고 '근로복지공단본부' 이름 일치·사학연금 관심/목표 구분을 정한다 |
| 2 | **공고 기록 42곳 목록**(NEXT 213) | 12-17 시연 데이터를 넣었던 PC에서 위 **C-2** 두 명령(건수 확인 → `notice_demo_42.tsv` 저장). 이 PC에 42곳이 없으면 건수가 0이니 그 결과만 알려 준다. 시연에서 아카이브 기관 J 시나리오를 보여 줄 때만 필요 | Claude가 '없는 기관만 넣는' 적재 도구를 `tools/demo/`에 만든다. 이 tsv는 실데이터라 `.gitignore`가 막는다(커밋 안 됨) |
| 3 | **한국부동산원 담당자 변경 요청 54번 정리**(NEXT 230 ⓓ) | 이 요청은 영업팀장(팀장 C)이 대상이라 결재자가 **부장 A(사번 2674805)**다 — 팀장 C로는 승인 단추가 없다. ⓐ승인하려면 부장 A로 로그인 → 머리 띠 [결재함] → 한국부동산원 '담당자 변경' 요청 승인. ⓑ시험용이면 요청자 대리 G(1655734)로 로그인 → 결재함 → 해당 요청 회수. 아무것도 안 하면 이 건의 [담당자 변경]이 계속 '결재 대기 중'으로 막힌다 | 한국부동산원 상세에서 빨간 '결재 대기 중' 문구가 사라지고 담당이 바뀐 것(ⓐ) 또는 단추가 다시 눌리는 것(ⓑ)을 확인 |
| 4 | **로그인 계정 목록에 DB 사용자 켜기**(이 PC만) | `c:\github\GGReportAgent\kgi-ggreport-web\config\application.properties`에 `ggreport.login.directory.enabled=true` 한 줄 → 8080 재기동 → 로그인 화면 Ctrl+F5. 시연 뒤에는 이 줄을 지우거나 `false`로 돌리고 재기동 | '계정 (팀·직위)' 드롭다운에 기존 임시 계정이 그대로 있고, 그 아래 같은 팀 묶음 끝에 과장H 등 DB 사용자가 덧붙는다 |

로그인 목록은 로컬 MySQL의 가상 인원 DB에서만 켠다(`tools/demo/README.md` 끝 절의 조건 5개). 시연은 단일 PC라 다른 PC에서 8080에 닿는 문제는 없다.
