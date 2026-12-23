# kgi-ggreport-web

입찰 워크플로우 지원 시스템의 **Java 이관 모듈**. 현재 Python(FastAPI + LangGraph)으로
도는 시스템을 당행 표준 플랫폼(WebLogic + Oracle + JDK 8)으로 옮긴 것이다.

- **설계(정본)**: `docs/superpowers/specs/2026-08-05-weblogic-java-migration-design.md`
- **구현계획**: `docs/superpowers/plans/2026-08-10-weblogic-java-migration.md`
- **검증 기준**: `golden/` — "같은 입력 → 같은 출력" 비교가 이관 검증의 전부다.
  화면이 안 바뀌므로 이 비교가 통과하면 화면도 통과한다.

## 진행 상태 (2026-08-27 기준 — 이후 이력은 §11)

| 단계 | 상태 |
|---|---|
| 0 · 골든 파일 | ✅ 완료 — `golden/` |
| **1 · 골격** | ✅ **완료** — 이 모듈. 대시보드가 WAR에서 뜨고 데이터는 비어 있다 |
| **2 · 조회 REST** | ✅ **완료** — 2.1 POJO+Mapper(§7-2) · 2.2 컨트롤러(§7-3) · 2.3 시드(§7-4). 골든 `00`~`07`·`09` 대조 통과, `08`은 3단계 산출물 필요 |
| 3 · 검색 | ⛔ **문의 2·3 회신 전 착수 금지** (임베딩 엔드포인트 / Oracle Text 가용 여부) |
| **4 · 결재 흐름 + 오케스트레이터** | 🔶 **결재 흐름**(골든 `10`~`30`, §7-5) + **4.1 상태머신** + **4.2 WorkManager**(§7-7) + **4.3 대화 스트리밍**(§7-8) + **4.4 인터페이스 동결**(§7-9). 남은 것: **노드 본문 + LLM 어댑터 구현**(= **문의 1·6 대기**) |
| **5 · 산출물** | ✅ **완료** — 5.1 PDF 추출(PDFBox) · 5.2 PPTX(POI) · 5.3 배점 검증. 골든 `artifacts/` 2종 대조 통과(§7-6) |
| 6 · uploader 붙이기 | ⬜ 이관 완료 후 |

## 1. 좌표

| 항목 | 값 |
|---|---|
| Maven `groupId` | `com.kbstar` |
| Maven `artifactId` | `kgi-ggreport-web` |
| Java 패키지 | `com.kbstar.kgi.ggreport.web` |
| 산출물 | `target/kgi-ggreport-web.war` |
| JDK | 1.8 |
| Spring Boot | 2.7.18 (JDK 8을 지원하는 마지막 계열) |

> Java 패키지명에는 하이픈을 쓸 수 없어 `kgi-ggreport-web` → `kgi.ggreport.web`으로
> 옮겼다. artifactId·폴더명은 하이픈 표기를 그대로 쓴다.

## 2. 기술 스택

| 구성 요소 | 선택 | 근거 |
|---|---|---|
| 영속화 | **MyBatis** | 설계 §2. 현재 SQL이 원시 SQL이라 이식성이 좋다 |
| 화면 | **정적 HTML/JS 그대로** | 설계 §3. 브라우저가 크롬/엣지 최신이라 재작성 불필요. **템플릿 엔진 없음**(uploader와 갈리는 지점) |
| LLM 호출 | HttpClient 4.5 + Jackson **직접** | 설계 §6-C. LangChain4j가 주는 것 중 실제로 쓰는 건 구조화 출력·2단 폴백뿐이다 |
| 전문검색 | Oracle Text 또는 Java 인메모리 색인 | 설계 §6-A. **문의 3 회신에 따라 갈린다** |
| 벡터 검색 | Oracle BLOB + Java `float[]` 브루트포스 | 코퍼스 5.6MB라 벡터DB는 순수 낭비 |
| 백그라운드 실행 | **CommonJ WorkManager** | WAS에서 앱이 스레드를 직접 만들면 안 된다(설계 §2·§4) |

## 3. 환경별 설정 — 5축

`config-envs/{환경}/application.properties` 중 하나를 **`config/application.properties`로
복사**해서 쓴다. Spring Boot가 실행 디렉터리의 `./config/`를 기본 설정 위치로 읽는다.
**Spring 프로파일이 아니다** — `--spring.profiles.active=local` 같은 인자는 동작하지 않는다.

| 망 | 디렉터리 | DB | 접속 |
|---|---|---|---|
| 내부망 로컬 | `config-envs/local/` | **Oracle** | `jdbc:oracle:thin:@//localhost:1521/ORCL` |
| 내부망 개발 | `config-envs/dev/` | **Oracle** | thin (`<DEV-DB-HOST>`) |
| 내부망 스테이징 | `config-envs/stg/` | **Oracle** | thin (`<STG-DB-HOST>`) |
| 내부망 운영 | `config-envs/prod/` | **Oracle** | **JNDI** `java:comp/env/jdbc/ggreportDS` |
| **외부망 로컬** | `config-envs/out-local/` | **MySQL** | `jdbc:mysql://localhost:3306/ggreportdb` |

- `config/application.properties`는 **`.gitignore` 대상**이다 — 각자의 DB 자격증명이
  들어가는 작업 사본이라서다. 공유하는 템플릿은 `config-envs/` 쪽이고 전부
  `<PLACEHOLDER>`다.
- **`prod`에는 DB 비밀번호가 없다.** WebLogic 콘솔에서 DataSource를 만들 때 넣고 앱은
  이름만 참조한다 — 설정 파일 유출로 자격증명이 새는 경로가 원천적으로 없다.
- ⚠️ **`out-local`(MySQL) 통과는 Oracle 정합성의 근거가 되지 않는다.** H2를 금지한 것과
  같은 이유다(설계 §5의 빈 문자열→NULL, CLOB 정렬 제약이 MySQL에서는 드러나지 않는다).
  외부망 로컬은 로직·REST 계약을 빨리 돌려 보는 자리이지 DB 계층의 합격 판정 자리가 아니다.

## 4. 화면은 복사하지 않고 빌드할 때 가져온다

`pom.xml`의 `<resources>`가 리포 루트의 **`frontend/`를 `static/`으로 직접 읽는다.**
복사본을 두면 원본과 갈라지는데, 이관 검증이 "같은 입력 → 같은 출력"이라 화면이 두
벌이 되는 순간 무엇과 비교하는지가 흐려진다. 빌드 시 취득이면 원본이 언제나 하나다.

제외 대상은 `index_*.html`(디자인 실험본 6개), `README.md`, `test/`다.
진짜 진입점은 `index.html` 하나다. 실험본이 배포물에 들어가지 않는 것은 실기동에서
`/index_2.0_impec.html` → **404**로 확인했다.

## 5. 로컬 기동 (외부망 / MySQL)

```bash
# 1) DB 준비 — 스키마 DDL은 src/main/resources/db/ 에 있다(§9 참조).
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS ggreportdb DEFAULT CHARSET utf8mb4;"
mysql -u root -p -e "CREATE USER IF NOT EXISTS 'ggreport'@'localhost' IDENTIFIED BY '<원하는-비밀번호>'; \
                     GRANT ALL PRIVILEGES ON ggreportdb.* TO 'ggreport'@'localhost'; FLUSH PRIVILEGES;"
# 스키마는 번호 전부(001~)를 적용 스크립트가 순서대로 적용한다(§5-3). 저장소 루트에서:
node kgi-ggreport-web/tools/db/apply-mysql.mjs

# 2) 환경 선택 — 설정 파일을 복사한다(프로파일 인자가 아니다, §3)
cd kgi-ggreport-web
cp config-envs/out-local/application.properties config/application.properties
#    → config/application.properties 의 <OUT-LOCAL-DB-PASSWORD> 를 채운다

# 3) 빌드 + 기동
mvn clean package
java -jar target/kgi-ggreport-web.war
```

| 확인 | URL | 기대 |
|---|---|---|
| 대시보드 | http://localhost:8080/ | 200 (`static/index.html`) |
| 스크립트 | http://localhost:8080/js/app.js | 200 |
| 지도 데이터 | http://localhost:8080/geo/seoul.js | 200 |
| 실험본 | http://localhost:8080/index_2.0_impec.html | **404** |

> 사전 요건: JDK 8 · Maven 3.6+ · MySQL(외부망) 또는 Oracle(내부망).
> `spring-boot-starter-tomcat`이 `provided`여도 `spring-boot-maven-plugin`이 다시
> 포장하므로 `java -jar`로 뜬다.

### 5-1. IntelliJ에서 실행하기 (외부망 로컬의 표준 경로)

1. **프로젝트 열기** — `kgi-ggreport-web/pom.xml`을 *Open as Project*로 연다.
   (리포 루트를 열었다면 Maven 툴창의 `+`로 이 `pom.xml`을 모듈로 추가한다.)
2. **SDK 지정** — *Project Structure → Project SDK* 를 **JDK 1.8**로.
   Language level도 8이어야 한다. Boot 2.7은 JDK 8 상한이 전제다.
3. **설정 파일 준비** — `config-envs/out-local/application.properties`를
   `config/application.properties`로 복사하고 DB 계정·비밀번호를 채운다.
4. **실행 구성** — `GgReportWebApplication`의 `main`을 실행한다.
   ⚠️ **Working directory를 반드시 `kgi-ggreport-web`(모듈 폴더)으로 둘 것.**
   IntelliJ가 리포 루트를 기본값으로 잡으면 `./config/application.properties`도,
   `file:../frontend/`도 못 찾는다. 화면이 404가 나거나 DB 설정이 통째로 무시된다.
5. http://localhost:8080/ 접속.

**화면은 `frontend/`에서 직접 서빙된다** — `config-envs/out-local`에
`spring.web.resources.static-locations=file:../frontend/,classpath:/static/`이 들어 있다.
두 가지를 해결한다:

- **IntelliJ 자체 빌드는 `pom.xml`의 `../frontend` 리소스를 복사하지 못할 수 있다**
  (모듈 content root 밖의 경로라서). 그 경우에도 화면이 뜬다.
- **`frontend/`를 고치면 재빌드 없이 새로고침만으로 반영된다.**

> ⚠️ 이 모드에서는 `index_*.html`(디자인 실험본)도 열린다 — 빌드 시 제외는 classpath
> 쪽에만 적용되기 때문이다. 실측으로 확인한 차이다(`java -jar` + out-local 설정에서
> `/index_2.0_impec.html` → **200**, 설정 없이 WAR classpath만 쓰면 **404**).
> **배포물(prod)에는 여전히 들어가지 않는다.**

> IntelliJ 빌드가 미덥지 않으면 *Settings → Build Tools → Maven → Runner* 에서
> **Delegate IDE build/run actions to Maven**을 켜면 `mvn`과 같은 결과가 된다.

### 5-2. 새 PC 환경 세팅 (관리자 권한 없이, 2026-10-30 실측)

JDK·MySQL·IntelliJ를 **설치기 없이 zip으로 `C:\dev`에 풀어** 쓴다. 관리자 권한이 필요 없고,
`scripts/setup-local-win.ps1`이 이 순서를 자동화한다(이미 있는 것은 건너뛴다).

| 구성 | 버전 | 위치 |
|---|---|---|
| JDK | Temurin 8 (`jdk8u504-b01`) | `C:\dev\jdk8\…` — `JAVA_HOME`·PATH 등록 |
| MySQL | 8.4.13 (`winx64.zip`) | `C:\dev\mysql\…`, 데이터 `C:\dev\mysql-data` |
| IntelliJ | IDEA 2025.3 (통합판) | `C:\dev\idea\bin\idea64.exe` — Maven 내장이라 따로 안 깐다 |
| GitHub CLI | 최신 (`gh`) | `C:\dev\gh\bin` — PR을 터미널에서 만들 때만 필요(`-SkipGh`로 생략). 로그인은 `gh auth login`을 직접, fine-grained 토큰이면 **Contents·Pull requests: Read and write**가 모두 있어야 한다 |

```powershell
cd kgi-ggreport-web
.\scripts\setup-local-win.ps1            # 1) 내려받기·압축 해제·환경변수·MySQL 데이터 폴더 초기화
#  → 새 터미널을 열어 PATH를 적용한다. IntelliJ가 이미 있으면 -SkipIdea
```

2) **MySQL 서버 기동** — 새 터미널에서 `C:\dev\mysql-start.cmd`를 실행해 두고 닫지 않는다.
127.0.0.1에만 바인딩한다. 처음에는 root 비밀번호가 **비어 있다.**

3) **DB·계정 생성** — 비밀번호는 아래 `<비번>` 자리에 직접 입력한다(저장소·로그에 남기지 않는다).

```sql
-- mysql -u root
CREATE DATABASE IF NOT EXISTS ggreportdb DEFAULT CHARSET utf8mb4;
CREATE USER 'ggreport'@'localhost' IDENTIFIED BY '<비번>';
GRANT ALL PRIVILEGES ON ggreportdb.* TO 'ggreport'@'localhost';
```

4) **접속 정보 등록(선택, 권장)** — 한 번 등록하면 비밀번호를 다시 치지 않고 `--login-path`로 접속한다.
에이전트(Claude)도 비밀번호를 보지 않고 DB 작업을 이어받을 수 있다.

```
mysql_config_editor set --login-path=ggreport --user=ggreport --host=127.0.0.1 --password
```

5) **스키마·시드 적용** — `.\scripts\setup-local-win.ps1 -ApplySchema`.
빈 DB면 `001`~`014`를 번호순으로 합쳐 넣는다(**`007`은 MySQL 쪽에 없다** — Oracle 전용 미적용 초안).
끝나면 **테이블 23개 · `INSTITUTIONS` 25행 · `USERS` 25행**이 기대값이다(001~013 = 20개, 014 이사회 자료 양식 +3개).
`001`~`013`이 이미 들어간 DB에서 다시 돌리면 기본 묶음은 건너뛰고, 그 뒤에 추가된 스크립트(`014`~)만
대표 테이블이 없을 때 하나씩 넣는다(`002`·`014`는 재실행이 안 된다).

6) `config/application.properties`의 `<OUT-LOCAL-DB-PASSWORD>`를 3)의 비밀번호로 채우고 §5-1로 간다.

7) **Claude Code 플러그인(에이전트 팀용)** — `.\scripts\setup-local-win.ps1 -ClaudePlugins`.
PATH의 `claude` 또는 VS Code 확장 동봉 `claude.exe`로 아래를 **사용자 범위**로 설치한다(프로젝트 `.claude/settings.json`은 바꾸지 않는다).
다시 돌려도 이미 설치된 것은 건너뛴다. 끝나면 Claude Code에서 `/reload-plugins`, **playwright MCP와 환경변수는 VS Code 재시작 뒤** 적용.

| 플러그인 | 왜 | 누가 쓰나 |
|---|---|---|
| `playwright` | 화면 열람·스크린샷 | qa-verifier·design-reviewer·frontend-dev(MCP 도구) |
| `frontend-design`·`impeccable`(제3자 `pbakaus/impeccable`) | 디자인 지침 | 역할 정의 `skills:`로 주입(design-reviewer·frontend-dev), impeccable 명령·훅은 main |
| `pr-review-toolkit` | 오류 처리·테스트 공백 검토 에이전트 | main이 검증 단계에 qa-verifier와 병렬로 붙임 |
| `feature-dev` | 기존 코드 탐색 에이전트 | main이 기획 단계에 planner와 병렬로 |
| `code-simplifier` | 코드 정리 제안 | main(쓰기 작업이라 역할 에이전트에는 안 붙임) |
| `security-guidance` | 편집 시 위험 패턴 경고·커밋 시 검토 | 훅(자동) |

스크립트가 함께 거는 사용자 환경변수: `DO_NOT_TRACK=1`(impeccable 텔레메트리 끔), `ENABLE_STOP_REVIEW=0`(security-guidance의 작업 종료 시 diff 리뷰 끔 — PUSH-GATE security와 중복·비용).
주의: 플러그인 에이전트는 모두 도구를 가져도 `.claude/hooks/write-guard.js`가 쓰기를 막는다. `pr-review-toolkit:silent-failure-hunter`는 플러그인 정의 YAML 오류로 설명 없이 로드된다(지시문에 역할 명시). 규칙 전체는 `handoff/agents/graph.md` "플러그인 사용", 근거는 `handoff/agents/history/2026-11-02_플러그인_조사와_설치.md`.

**새 스크립트(`015`~)를 손으로 넣을 때** — 항상 문자셋 옵션을 붙인다. root 비밀번호가 비어 있으면(2)의 초기 상태) `-p`를 빼야 한다(`-p`를 주고 엔터만 치면 "비밀번호가 틀렸다"로 실패하는 일이 있었다, 2026-11-10).

```
mysql -u root --default-character-set=utf8mb4 ggreportdb < src/main/resources/db/mysql/019_bid_assignment.sql
```

**겪은 함정 4가지**

- ⚠️ **`mysql.exe`·`mysqld.exe`는 VC++ 런타임 DLL을 JDK의 `bin\`에서 가져온다**(이 PC에는 VC 재배포 패키지가
  없었다). PATH에 **JDK `bin`이 `mysql`보다 앞서야** 한다. 아니면 아무 메시지 없이 `-1073741515`
  (DLL not found)로 죽는다. `mysql-start.cmd`는 이미 PATH를 잡아 둔다.
- ⚠️ **`--default-character-set=utf8mb4` 없이 시드를 넣으면** `ERROR 1366 Incorrect string value … NAME_KO`.
  Windows 콘솔 기본이 cp949라서다. `-ApplySchema`는 이 옵션을 넣는다. 손으로 넣는 `015`~도 같다
  (`019`의 코드표 `CODE_NAME`에서 같은 오류가 났다, 2026-11-10).
- ⚠️ **`002_seq_no.sql`은 재실행하면 실패한다**(컬럼 추가). 중간에 끊겼다면 어디까지 들어갔는지 보고
  **그 다음 파일부터** 이어서 넣는다.
- ⚠️ **PowerShell 5.1은 리디렉션된 환경(에이전트·IDE)에서 네이티브 프로그램의 stderr를 오류로 만든다.**
  `mysqld --initialize-insecure --console`의 `[System]` 로그에서 스크립트가 멈춘 적이 있다(2026-11-02).
  지금은 종료코드로만 판정하고, 초기화가 끝나면 `C:\dev\mysql-data.initialized` 표지를 남긴다.
  표지 없이 중간에 끊긴 데이터 폴더는 다시 돌릴 때 `mysql-data.broken-<시각>`으로 옮기고 새로 초기화한다.

> 다운로드 주소가 바뀌면(특히 `cdn.mysql.com`은 옛 버전을 내린다) `-MysqlVersion`·`-JdkUrl`·`-IdeaUrl`
> 인자로 넘긴다. 쉘이 Git Bash면 `mysql.exe`가 `api-ms-win-crt-*.dll`을 못 찾는다고 할 수 있다 —
> PowerShell에서 실행한다.

### 5-3. DB 마이그레이션 적용 스크립트 · PC 옮길 때 체크리스트 (2026-11-13)

로컬 MySQL 전용이다(회사 Oracle은 DBA가 `db/oracle`을 직접 적용). `db/mysql/NNN_*.sql`(하위 `ops/` 제외)을 번호순으로 적용하고, DB 안 `SCHEMA_MIGRATION` 표(번호·파일명·sha256·적용 시각·적용자, 외래키 없음)에 적용 기록을 남긴다. 외부 패키지·pom 변경 없음(Node 22).

```powershell
# 저장소 루트에서 (cmd도 같음). PATH에 node가 없으면 C:\dev\node\node-v22.23.4-win-x64\node.exe 로:
node kgi-ggreport-web\tools\db\apply-mysql.mjs --status        # 파일별 적용 여부
node kgi-ggreport-web\tools\db\apply-mysql.mjs                 # 적용 (비밀번호는 한 번 묻고 화면에 안 보임)
node kgi-ggreport-web\tools\db\apply-mysql.mjs --dry-run       # 적용 예정 목록만(로컬 시드 포함)
node kgi-ggreport-web\tools\db\apply-mysql.mjs --local-seed L02  # (명시) 조직 범위 스위치 켜기, L09 = 끄기
node kgi-ggreport-web\tools\db\apply-mysql.mjs --baseline 028  # 실행 없이 028까지 '적용됨' 기록
node kgi-ggreport-web\tools\db\apply-mysql.mjs --repair-checksum 013  # 이미 적용된 파일이 바뀌어 멈출 때: 원본 커밋·판정을 보여 주고 확인 문구(주석만=yes, 실제 SQL 변경=apply-sql-013-not-in-db) 입력 시 기록 체크섬만 갱신(--dry-run 가능)
# 옵션: --host localhost --port 3306 --user root --db ggreportdb
#       --mysql "C:\경로\mysql.exe"  (mysql.exe가 PATH에 없을 때)
```
- **이미 손으로 적용한 DB는 반드시 `--baseline <마지막 적용 번호>`를 먼저** 한다. 기록이 없는 DB에서 처음부터 돌리면 비멱등 파일(002 등)이 터진다 — 스크립트는 표(`INSTITUTIONS`)가 이미 있는데 기록이 없으면 적용을 거부하고 이 안내를 보여 준다. 빈 DB에는 `--baseline`이 거부된다(그냥 실행).
- 파일 하나가 실패하면 그 자리에서 멈추고 파일명·mysql 오류를 보여 주며 기록하지 않는다. MySQL DDL은 롤백되지 않아 **그 파일이 중간까지 적용됐을 수 있으니** 확인 후 고쳐 다시 실행한다.
- 이미 적용 기록된 파일의 내용이 바뀌면(sha256 불일치, 줄바꿈 차이는 무시) 경고하고 아무것도 적용하지 않고 멈춘다. 적용한 SQL은 고치지 않고 새 번호로 추가한다.
- 비밀번호는 실행 중에만 있는 임시 옵션 파일(`--defaults-extra-file`, OS 임시 폴더, 호출이 끝나면 성공·실패 모두 삭제)로 자식 mysql에 전달한다(명령줄·환경변수·로그 비노출). 입력은 숨김 프롬프트이고, `MYSQL_PWD`가 이미 설정돼 있으면 묻지 않고 그 값을 쓴다(자식에게는 물려주지 않음). Ctrl+C·종료 신호에도 종료 직전에 지우며, 지우지 못하면 경로를 경고로 알린다(작업 관리자 강제 종료처럼 신호 없이 죽으면 `%TEMP%\apply-mysql-*`가 남을 수 있으니 그때는 직접 지운다). `TEMP`를 공용 폴더(예: `C:\Temp`)로 바꾸지 않는다.
- **이미 적용된 `NNN_*.sql`은 고치지 않는다**(고칠 것은 새 번호 파일로). 주석·공백만 바뀐 경우는 git 이력의 원본과 비교해 경고만 하고 통과하며, 실제 SQL이 바뀌면 멈춘다. mvn 시험 `MigrationChecksumTest`가 `src/test/resources/db-checksums/*.sha256`과 대조하고, 새 NNN 파일을 커밋할 때 그 목록에 한 줄 추가한다(2026-12-04).
- **로컬 전용 시드(가상 데이터, 2026-12-04)**: 번호 파일을 적용한 뒤 `src/test/resources/db-local/mysql/`의 자동 대상 시드 — `L01_org_users.sql`(조직 개편 가상 계정)·`L03_org_exec_name.sql`(가상 본부장 이름 '10본부장')·`L04_org_biz_split.sql`(기관사업부 대학교팀·병원팀 분리, 팀장 E 7315862)·`L05_org_public_staff.sql`(공공기관팀 가상 계정 '대리 F' 4826153, 결재선 팀장 C 5640327) — 을 **자동으로 한 번씩** 적용하고 `SCHEMA_MIGRATION`에 각 ID(`L01`·`L03`·`L04`·`L05`)로 기록한다(080·081·082가 적용돼 있어야 하며 아니면 건너뜀. L04는 추가로 115가 있어야 돈다). L05는 080~082만 있으면 돈다. 새 PC는 위 명령 한 줄이면 끝난다. 호스트가 localhost가 아니면 자동 시드는 건너뛴다. `--no-local-seed`로 끈다. L02(범위 스위치 켜기)·L09(끄기)는 자동이 아니며 `--local-seed L02`처럼 명시할 때만, 기록 없이 매번 실행한다(localhost 아니면 거부). 손으로 이미 적용한 DB는 가드(중복 키 오류)로 멈추므로 `--mark-local-seed <ID>`로 기록만 한다. ID는 L01·L03·L04·L05이며 실제 흔적이 있을 때만 기록한다(L01·L03은 '옛 이름(104 이전)이 남아 있지 않음', L04·L05는 해당 계정·팀 행이 있음으로 확인). `--dry-run` 가능. `--status`에 시드 상태도 나온다. 시드 파일은 `db-checksums` 대조 대상이 아니다(번호 파일만). 시드 파일 내용이 바뀌어 `--status`에 '변경됨!'으로 보이거나 "적용 기록과 다릅니다"로 멈추면, 새 내용의 흔적이 DB에 있을 때 `--mark-local-seed <ID>`가 흔적을 확인한 뒤 **기록 체크섬만** 새 내용으로 갱신한다(흔적이 없으면 아무것도 바꾸지 않고 멈춘다). `--local-seed L02`는 직전에 `ops/org_case_dept_backfill.sql`(건의 부서 백필, 멱등)을 실행 시각을 채워 자동으로 돌리고 추가 건수를 알려 주며(dry-run은 실행 안 함), 가드로 멈추면 걸린 조건·사번/건 ID·조치를 출력한다.
- 단위 시험(DB 불필요): `node --test kgi-ggreport-web/tools/db/apply-mysql.test.mjs`

**PC 옮길 때 체크리스트**
1. 저장소를 **새로 받는다**(2026-11-12 git 이력 재작성 — 예전에 받아 둔 폴더는 지우고 새로 clone, 기존 폴더에서 `git pull` 하지 않는다).
2. MySQL 설치·기동 뒤 DB 만들기: §5의 `CREATE DATABASE`·`CREATE USER` 두 줄.
3. 스키마: **처음 만드는 DB는 그냥 실행**(`node kgi-ggreport-web\tools\db\apply-mysql.mjs`), 이미 손으로 적용해 둔 DB는 `--baseline <번호>` 후 실행.
4. `config-envs/out-local/application.properties` → `config/application.properties` 복사 후 `<OUT-LOCAL-DB-PASSWORD>` 등 비밀값을 채운다(값은 git에 없다). 다른 PC의 설정 파일에 빠진 키가 없는지 키 이름만 비교한다(CLAUDE.md 3절 ⓓ).
5. 시험 데이터(업로드·결재·기관장 시험 행 등 DB 안 데이터)는 옮겨지지 않는다 — 새 PC는 SQL 파일의 시드(003·009·011·013·017 등)까지만 채워진다.

**새 SQL을 추가할 때**: 기존 번호보다 큰 번호로 `db/mysql`·`db/oracle` **쌍**을 만들고, 로컬 MySQL 적용은 이 스크립트로 한다(`mysql < 파일` 수동 적용 금지 — 기록이 어긋난다). 적용한 파일은 고치지 않는다.

### 5-4. 11단계 제출서류 서버(NEXT 133 1차, 2026-11-29)

- **마이그레이션**: `db/{oracle,mysql}/069_prep_doc_item.sql`(BID_PREP_DOC_ITEM) → `070_prep_doc_link.sql`(BID_PREP_DOC_LINK) → `071_prep_doc_codes.sql`(PREP_EVENT 5·PREP_DOC_KIND 3). 068 뒤 한 번씩, **DB 먼저 서버 나중**. 071 전에 `SELECT MAX(SORT_NO) FROM COMMON_CODE WHERE CODE_GROUP='PREP_EVENT'` 가 23 인지 확인. 되돌릴 때는 서버만 되돌리고 표·코드는 지우지 않는다(각 파일 헤더). · `075_prep_doc_check.sql`(체크 칸 4개·PREP_EVENT `DOC_CHECK`·`DOC_UNCHECK`, 074 뒤, 적용 전 MAX(SORT_NO)=28) · `076_prep_doc_na_reason.sql`(NA_REASON_CD 칸·COMMON_CODE PREP_DOC_NA_REASON 01 제출 예외·02 자료 없음, 075 뒤, 사유를 늘리려면 코드표 행만 — CODE 는 [0-9A-Z_] 10자 이하, 073 은 다른 작업 예약).
- **사용자 11-29: 이 화면은 파일을 올리지 않는 체크리스트다** — 준비됨 = 체크(필수 중 체크 수 / 필수 수). 1차의 올리기·짝 끝점은 없앴고 일반 첨부의 SUBMIT 종류도 새로 받지 않는다(이미 있는 SUBMIT 첨부·`BID_PREP_DOC_LINK` 행은 지우지 않고 읽지 않는다).
- **끝점**(전부 `/bidcases/{id}/prep/submit-docs…`, 화면 `prep_detail` + 버튼 `sd_*`): `GET`(목록·집계, sd_open) · `POST /items`(여러 줄 추가, sd_add) · `PUT /items/{itemId}`(수정·위치, sd_edit) · `POST /items/{itemId}/delete`(삭제, sd_del) · `PUT /items/{itemId}/check`(준비됨 체크·해제 `{base_rev, checked}`, sd_check). 쓰기는 활성 담당자만(열람 못 하면 404 → 담당자 아니면 403 → 상태 409), 성공 감사는 서비스가 같은 트랜잭션에서 쓴다. 현황 표 `SUBMIT_DOCS` 칸에 `docs_listed`·`docs_required`·`docs_ready`(읽기 실패면 null), 상세에 `submit_docs{listed,req_total,req_ready}`. 해당 없음(NA)은 추가·수정 본문 `na_reason_cd` 필수(코드표 켜진 코드, 지금 저장된 값은 꺼져도 유지·NA 가 아니면 보내면 400), 목록 최상위 `na_reasons[{code,name}]`, items 의 `na_reason_cd`·`na_reason_name`. 체크한 사람·시각은 응답에 없고 DB·이력·감사에만 남는다. 이력 사유 순서는 `바뀐 칸 → 사유 → 이름 → 체크 해제`(200자 잘림에 사유 코드가 잘리지 않게).
- **동시성 참고**: 개발용 로컬 MySQL(반복 읽기)에서는 같은 건을 두 사람이 동시에 고칠 때 다른 건끼리 추가가 교착될 수 있다 — 운영(Oracle, READ COMMITTED)에는 해당 없음(qa 11-29 P3-1·P3-2).

## 6. WebLogic 배포

```bash
cp config-envs/prod/application.properties config/application.properties
mvn clean package
# → target/kgi-ggreport-web.war
```

WebLogic 콘솔에서 두 리소스를 먼저 만든다 — 이름은 `WEB-INF/web.xml`의
`resource-ref`와 같아야 한다.

| 종류 | JNDI 이름 | 용도 |
|---|---|---|
| DataSource | `jdbc/ggreportDS` | Oracle 접속 (비밀번호를 여기 넣는다) |
| Work Manager | `wm/ggreportWM` | 오케스트레이터 백그라운드 실행 (단계 4) |

- `weblogic.xml`의 `prefer-application-packages`가 Spring·MyBatis·Jackson·HttpClient·
  PDFBox·POI를 WAS 기본 라이브러리보다 우선시킨다. **`org.hibernate.*`는 넣지 않는다** —
  이 프로젝트는 MyBatis를 쓴다.
- ⚠️ `web.xml`의 `metadata-complete`는 **반드시 `false`**여야 한다. `true`면 컨테이너가
  애너테이션 스캔을 건너뛰어 `SpringBootServletInitializer`가 아예 돌지 않는다.
- ⚠️ `web.xml`에 필터를 다시 선언하지 않는다. Boot가 프로그램적으로 등록하며
  `asyncSupported` 기본값이 이미 `true`다. 또 선언하면 필터가 두 번 돈다.
  **새 필터를 직접 추가할 때는 `FilterRegistrationBean`으로 등록하고
  `setAsyncSupported(true)`를 유지할 것** — SSE(대화 탭 스트리밍)가 여기 걸린다.

### 6-1. WAR 안의 배치 (2026-08-27 실측)

이 모듈은 **WAR로 WebLogic에 올라간다.** 새 파일을 넣을 때 아래 배치를 벗어나면
클래스패스에서 안 잡히거나 배포물에 안 실린다. `mvn -o package` 산출물을 열어 확인한 값:

```
kgi-ggreport-web.war
├─ WEB-INF/web.xml, weblogic.xml          ← src/main/webapp/WEB-INF/
├─ WEB-INF/classes/com/kbstar/kgi/…       ← src/main/java/
├─ WEB-INF/classes/mapper/*.xml           ← src/main/resources/mapper/  (9건)
├─ WEB-INF/classes/db/{oracle,mysql}/*.sql← src/main/resources/db/
├─ WEB-INF/classes/static/…               ← 빌드 시 ../frontend 에서 가져온다(§4)
├─ WEB-INF/lib/…                          ← 런타임 의존성
└─ WEB-INF/lib-provided/tomcat-embed-*    ← WebLogic에서는 안 쓰인다(§2)
```

- `mybatis.mapper-locations=classpath:mapper/*.xml`이 WAR 안에서도 그대로 해석된다 —
  `WEB-INF/classes`가 곧 클래스패스 루트다. **`src/main/resources/mapper/` 밖에 두면
  안 잡힌다.**
- 설정(`config/application.properties`)은 **WAR 밖**이다(§3) — 기동 디렉터리에서 읽는다.
- 테스트 클래스는 실리지 않는다(확인함). `org/springframework/boot/loader/…`가 보이는 것은
  `java -jar`로도 뜨게 하는 Boot 런처이고 WebLogic 배포에는 관여하지 않는다.

## 7. 테스트

```bash
mvn test
```

현재 **131건**(2026-08-27 실측, `mvn -o test` `BUILD SUCCESS`) — 골격 스모크 2건 +
골든 비교 하네스 29건 + **Task 2.1의 도메인·Mapper 55건**(§7-2) +
**Task 2.2의 조회 API 7건**(§7-3) + **Task 2.3의 시드 4건**(§7-4) +
**단계 4의 쓰기 시나리오 1건**(§7-5) + **단계 5의 산출물 17건**(§7-6) +
**Task 4.1·4.2의 상태머신·실행기 32건**(§7-7).

⚠️ `mvn`·`JAVA_HOME`이 셸에 안 잡혀 있을 수 있다. 그러면 `mvn`이 JRE를 잡아
`No compiler is provided`로 죽는다:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk1.8.0_202"
$env:PATH = "C:\Users\superuser\tools\apache-maven-3.9.16\bin;" + $env:PATH
```

- 테스트 설정은 `src/test/resources/**`application.properties**`(H2)다.
  `application-test.properties`라는 이름을 **쓰지 않는다** — 프로파일 파일이라 켜는 것을
  잊으면 조용히 무시되고 테스트가 개발용 DB를 잡는다(uploader에서 실제로 그랬다).
- ⚠️ **[2026-08-27 수정] 그 H2 설정이 그동안 안 먹고 있었다.** Boot의 설정 탐색은
  `classpath:/` → `file:./config/` 순이고 **뒤가 이긴다.** surefire 작업 디렉터리가
  모듈 폴더라 §3의 `config/application.properties`(gitignored)가 H2를 덮어,
  **테스트가 로컬 MySQL에 붙고 있었다.** 이 PC엔 MySQL이 떠 있어 그냥 통과했지만
  개발자마다 결과가 갈리고, `databaseId`(§7-2)까지 그 접속의 벤더를 따라간다.
  → pom의 surefire에 `spring.config.location=optional:classpath:/`를 박아 `file:`
  위치를 아예 안 보게 했다. `TestConfigIsolationTest`가 이걸 고정한다.
- ⚠️ **Oracle 의존 테스트를 H2로 대체하지 않는다**(설계 §8). Mapper·DDL 정합성과
  Oracle Text는 내부망 Oracle에서만 판정한다.
- ⚠️ **통합 테스트는 `@SpringBootTest`를 직접 쓰지 말고 `@AppTest`를 쓴다.** 테스트
  스키마는 Oracle 정본 DDL(`001`·`002`)을 그대로 돌리는데 그건 **멱등하지 않고**, H2가
  `DB_CLOSE_DELAY=-1`이라 컨텍스트가 죽어도 DB는 살아 있다. 그래서 스프링 컨텍스트가
  **두 벌** 뜨면 같은 DB에 `001`이 두 번 돌아 `Table "INSTITUTIONS" already exists`로
  죽는다(2026-08-27 실제로 겪음 — `@AutoConfigureMockMvc` 하나가 컨텍스트를 갈랐다).
  애노테이션 조합을 `AppTest` 한 곳에 모아 갈라지지 않게 했다.

### 7-1. 골든 비교 하네스 (Task 1.4)

`src/test/java/.../golden/` — 이관 검증의 **유일한 성공 기준**인 "같은 입력 → 같은 출력"을
집행하는 도구다. 비교 대상은 리포 루트의 `golden/api/*.json` 34건이다.

| 클래스 | 역할 |
|---|---|
| `GoldenNormalizer` | 실행마다 달라지는 값을 지운다 — **`golden/capture.py`의 `_normalize`와 1:1** |
| `GoldenSnapshot` | `{request, status, body}` 로더. `golden/api/` 전체를 **파일명 순서**로 읽는다 |
| `GoldenComparator` | 사람이 읽을 수 있는 차이(JSON 포인터 경로 + 양쪽 값) |
| `GoldenRunner` | 스냅샷을 MockMvc로 재생하고 대조 |

**단계 2에서 쓰는 법**

```java
GoldenRunner runner = new GoldenRunner(mockMvc);
GoldenRunner.Result r = runner.run(snapshot);
if (!r.passed()) fail(r.failure());
```

**정한 것 3가지 (근거는 각 파일 주석에)**

1. **배열 순서는 비교하고, 객체 키 순서는 비교하지 않는다.** 목록 정렬은 화면에 그대로
   보이는 계약이지만, JSON 객체 키 순서는 브라우저가 의존하지 않는다. Python(pydantic
   필드 순서)과 Java(POJO 필드 순서)가 다르다는 이유로 실패시키면 **잡아야 할 진짜
   차이가 소음에 묻힌다.**
2. **`Accept` 헤더를 강제하지 않는다.** `capture.py`가 지정하지 않았기 때문이다.
   `application/json`을 강요하면 JSON이 아닌 응답을 내는 엔드포인트가 실제 동작과
   무관하게 406을 받는다 — 골든과 다른 조건으로 재생하는 셈이다.
3. **러너는 예외를 던지지 않고 `Result`를 돌려준다.** 여러 건을 돌리며 실패를 모아 한
   번에 보고할 수 있어야 해서다.

> ⚠️ **`X-User-Id` 헤더를 반드시 실어야 한다.** 골든 34건 중 **10건**(결재 시나리오
> 15~24번)이 이 헤더로 행위자를 정한다(dave가 임시저장·제출, boss가 승인). 빠지면
> 요청은 성공하지만 **다른 사람이 한 것으로 기록돼** `assignee`/`approver`가 어긋난다 —
> 원인을 찾기 어려운 종류의 실패다. 로더·러너가 이를 처리하고, 회귀 테스트로 고정했다.

하네스 자신도 **스텁 컨트롤러로 검증**했다(통과시켜야 할 것을 통과시키는지, 잡아야 할
것을 잡는지). 이 검증이 없으면 단계 2에서 *"테스트가 통과했다"* 와 *"러너가 아무것도
안 봤다"* 가 구분되지 않는다.

### 7-2. 도메인 + Mapper (Task 2.1)

DB가 없어도 항상 도는 테스트만 둔다(사용자 확정 2026-08-26). **Mapper·DDL의 실검증은
내부망 Oracle의 몫**이고, MySQL 통과는 Oracle 합격의 근거가 되지 않는다.

| 테스트 | 무엇을 고정하나 |
|---|---|
| `DomainJsonContractTest` | POJO 직렬화 **키 집합 == 골든 JSON 키 집합**. snake_case·null 포함도 함께 본다 |
| `MapperStatementBindingTest` | Mapper 메서드 ↔ XML statement **양방향 1:1**, 그리고 **두 방언 모두**에서 바인딩되는지 |
| `DynamicSqlTest` | `getBoundSql()`로 **생성된 SQL 문자열**을 본다 — OGNL 오타·분기·**방언별 SQL 대조** |
| `DomainCopyConstructorTest` | 복사 생성자가 필드를 빠뜨리지 않는지(리플렉션) |
| `InstitutionUpdateInTest` | "안 보냄 ≠ null" 규칙(역직렬화 경로로 확인) |
| `ParticipationDecisionTypeHandlerTest` | CLOB JSON ↔ `List` — NULL/`""`/`[]` 셋 다 빈 목록 |
| `TestConfigIsolationTest` | 테스트가 개발용 DB가 아니라 H2를 잡는지(§7의 2026-08-27 수정) |

#### 방언 분기 — MySQL·Oracle을 **둘 다** 기입한다

`config/MyBatisConfig`가 접속한 DB의 제품명을 읽어 `oracle`/`mysql`을 정하고, Mapper XML의
`databaseId` 속성이 그 값을 본다. **두 문장이 모두 살아 있고 맞는 쪽만 로드된다** — 배포할
때 사람이 주석을 풀 일이 없고, 안 쓰는 쪽이 낡지도 않는다.

⚠️ 이건 2026-08-26의 *"databaseIdProvider 불필요"* 판단을 **뒤집은 것**이다(사용자 확정
2026-08-27). 그때 근거였던 "`SEQ_NO` 덕분에 INSERT가 양쪽 동일"은 지금도 유효하다 —
갈리는 건 **조회** 쪽이다.

| 원본(SQLite) | MySQL 분기 | Oracle 분기 | 왜 갈리나 |
|---|---|---|---|
| `LIMIT ?` | `LIMIT ?` (원본 그대로) | `FETCH FIRST ? ROWS ONLY` | `LIMIT`은 Oracle에 없고 `FETCH FIRST`는 MySQL에 없다 |
| `SELECT DISTINCT bc.* JOIN` | 원본 그대로 | `IN` 서브쿼리(준결합) | Oracle은 **CLOB에 `DISTINCT` 불가**(ORA-00932) |

**갈리지 않는 것**(한 벌로 유지 — `DynamicSqlTest`가 "두 방언이 같다"를 검사한다):

| 원본(SQLite) | 여기 | 왜 한 벌인가 |
|---|---|---|
| `rowid`로 최신 공고 | **`SEQ_NO`** | Oracle `ROWID`는 삽입 순서가 아니라 물리 주소다. 예외 없이 틀린 답이 나오고 **골든도 못 잡는다**(기관당 공고 1건). `IDENTITY`↔`AUTO_INCREMENT`라 INSERT도 한 벌 |
| `ON CONFLICT DO UPDATE` | **UPDATE→0행이면 INSERT** | 여기만 `databaseId`를 못 쓴다 — 방언에 따라 **문장 수가 1↔2로 달라져** 서비스 코드 경로까지 갈린다. 네이티브 형태(`MERGE`/`ON DUPLICATE KEY`)는 XML 주석에 적어 뒀다 |

⚠️ **`databaseId` 분기는 한 쌍이다 — 한쪽만 고치면 다른 DB에 배포할 때까지 아무도 모른다.**
그래서 테스트는 스프링이 띄운 설정 하나만 보지 않고, `MapperConfigurations`가 XML을
**방언별로 각각 파싱**해 양쪽을 같은 무게로 검사한다.

⚠️ 테스트 H2는 `MODE=Oracle`이라 **`oracle` 분기를 로드한다.** 어느 분기를 파싱할지
정하는 것일 뿐 **H2가 Oracle을 검증한다는 뜻이 아니다**(설계 §8).

**되돌리지 말아야 할 계약 3가지**

1. `TaskSummary.final_approver`는 **키로는 있고 값은 언제나 null**이다 — 원본 SELECT에
   컬럼이 없어서 그렇고 골든 `14`가 계약으로 고정했다. Mapper가 친절하게 뽑으면 깨진다.
2. `Task.draft_content`는 **절대 null로 안 나간다**. Oracle이 `''`를 NULL로 바꾸므로
   `Task` 세터가 `null → ""`로 정규화한다. **MySQL에서는 이 결함이 안 드러난다.**
3. JSON은 **snake_case + null 포함**. 이 설정은 `config/JacksonConfig.java`(빈)에 둔다 —
   properties에 두면 기동 디렉터리의 `config/`가 덮거나 테스트 클래스패스의
   `application.properties`가 main 쪽을 통째로 가릴 수 있다.

**아직 없는 것**: Bean Validation. 로컬 `.m2`에 4건(`spring-boot-starter-validation`·
`hibernate-validator`·`jakarta.validation-api`·`jakarta.el`)이 전부 없어 지금 넣으면
`mvn -o`가 깨지고, 내부망 반입 목록도 4건 늘어난다. **골든 34건에 422가 하나도 없어
단계 2 통과에는 불필요**하다 — 실제로 검증이 필요한 입력이 생기면 그때 넣는다.

### 7-3. 조회 REST (Task 2.2)

컨트롤러 8개 / 서비스 10개 / DTO 15개. **읽기만** 있고 쓰기(생성·결재·업로드)는 단계 3~4다.

| 엔드포인트 | 골든 |
|---|---|
| `GET /institutions`, `/{id}`, `/{id}/artifacts`, `/{id}/coverage-map` | `00`·`01`·`02`·`09`·`08` |
| `GET /accounts`, `/menus` | `03`·`04`·`05` |
| `GET /documents?path=` | `06` |
| `GET /consistency` | `07`·`28` |
| `GET /bidcases`, `/bidcases/latest`, `/bidcases/{id}` | `25`·`14` |
| `GET /tasks`, `GET /notifications` | `26`·`27` |

**지금 실제로 대조되는 골든은 6건**(`02`~`07`, `GoldenReadApiTest`)이다. 고른 기준은
하나 — **빈 DB로 답이 정해지는가**. 나머지는 아직 못 본다:

- `00`·`01`·`08`·`09` → 기관 25건 **시드(Task 2.3)** 가 있어야 한다.
- `25`·`26`·`27` → 골든 본문이 결재 시나리오(`10`~`24`) 이후 상태다. 지금은
  `EmptyStateApiTest`가 **빈 상태 계약**(500이 아닌 **200**, `null`이 아닌 **`[]`**)만
  본다. 화면 목록이 `null`을 받으면 그 자리에서 깨지기 때문이다. 겸사겸사 이 테스트가
  방언 분기 SQL을 **실제로 실행하는** 유일한 곳이기도 하다(§7-2의 바인딩 테스트는
  파싱까지만 본다).

**여기서 잡은 것 3가지**

1. **골든 URL은 이미 퍼센트 인코딩돼 있다.** `GoldenRunner`가 문자열을 넘기면 MockMvc가
   그걸 **URI 템플릿**으로 보고 한 번 더 인코딩해서 `%EC`가 `%25EC`가 된다 → 서블릿이
   한 번 디코드하면 컨트롤러엔 `%EC…`라는 글자가 그대로 들어온다. 증상이 인코딩 오류가
   아니라 **"그런 파일 없음 404"** 라 원인을 컨트롤러에서 찾게 된다. `URI.create()`로
   넘겨 고정했다(골든 `06`이 이걸 잡았다).
2. **원문은 개행을 `\n`으로 통일해서 내보낸다.** 코퍼스 `.txt`는 CRLF인데 골든 `06`
   본문엔 CR이 하나도 없다(실측: 파일 CRLF 44개 → 골든 LF 44개). Python이 텍스트 모드로
   읽으며 변환한 결과이므로 `DocumentService.readText`가 같은 변환을 한다.
3. **`list_tasks`에 `ORDER BY`가 없었다.** SQLite는 사실상 삽입 순서로 돌려주지만
   Oracle은 아무 순서도 보장하지 않는다 → `ORDER BY T.SEQ_NO`를 넣었다. §7-2의
   `rowid` 문제와 같은 종류인데 그 목록엔 없던 8+1번째다. 골든 `26`은 행이 1건이라
   **못 잡는다.**

**오류 본문은 `{"detail": …}`** 로 맞춘다(`ApiExceptionHandler`). 스프링 기본 본문
(`timestamp/status/error/path`)이 나가면 골든 `02`가 깨지고, 화면이 읽는 `detail` 키가
없어 오류 문구가 빈칸이 된다 — **상태 코드만 같다고 되는 게 아니다.**

**아직 없는 것**: `.pptx` 원문 열람(단계 3.1 전까지 415), 검색·오케스트레이터 경로.

### 7-4. 기관 시드 (Task 2.3)

`py -3 -m server.seed`(서울 25개 자치구)를 **`db/oracle/003_seed_institutions.sql`**로
옮겼다. Java CLI로 만들지 않은 이유: 원본의 폴더 스캔은 **필터**일 뿐이고 넣는 값
25행은 코드에 박혀 있다 — 고정값을 넣자고 WAR과 별개인 실행 경로(클래스패스·ojdbc·
접속정보)를 하나 더 만들 이유가 없다. `001`·`002`를 적용하는 사람이 003을 한 번 더 돌린다.

⚠️ **원본과 한 가지 다르다.** 원본은 폴더가 없는 자치구를 건너뛰지만 이 스크립트는 항상
25행을 넣는다. 골든 `00`이 25건이라 이쪽이 골든에 맞고, `GIGANLIST_DIR`는 "이 경로를
보라"는 문자열일 뿐 존재 검사는 조회할 때 한다.

**멱등하다** — 원본 시드가 "있으면 건너뛰고 **비어 있는 지역·구분만** 채운다"였고,
운영에서 코퍼스를 더 반입한 뒤 다시 돌리는 식으로 쓴다. 그 성질을 잃으면 두 번째 실행이
PK 위반으로 죽거나(눈에 보임) **사람이 채운 계약만료일·단계를 조용히 되돌린다**(안 보임).
`InstitutionSeedTest` 4건이 이걸 잡는다 — 재실행·삭제 후 복구·백필·한글 보존.
MySQL 미러도 같은 시나리오로 실측했다(2026-08-27).

이 시드로 골든 **`00`·`01`·`09`**가 대조 대상에 들어와 `GoldenReadApiTest`는 **9건**이 됐다.
남은 `08`은 시드로는 안 된다 — `{output_root}/노원구/rfp_scoring.json`(**3단계 산출물**,
`data/`는 gitignored)을 읽기 때문이다. 단계 3에서 본다.

### 7-5. 결재 흐름 쓰기 (단계 4 ①·②·③)

골든 `10`~`30`을 **순서대로** 재생한다(`GoldenWriteScenarioTest`) — 공고 생성 →
참여결정 3단 → 작업 3건 결재 → 최종 확정 → 그 뒤의 조회 5종. 조회 골든과 다른 점 셋:

1. **순서가 곧 상태다.** `11`은 `10`이 만든 공고를, `13`은 앞의 두 결재를 전제한다.
   그래서 테스트 메서드 하나 안에서 이어 돌린다 — 쪼개면 JUnit이 순서를 보장하지 않아
   **가끔** 깨진다.
2. **URL에 실제 id를 끼운다.** 골든 URL은 정규화를 거쳐 `/bidcases/bc-<ID>/…`로 저장돼
   있어 그대로는 호출할 수 없다. `10`의 응답에서 진짜 id를 꺼내 바꿔 넣는다
   (`GoldenRunner.Result.rawBody()`가 그 용도로 추가됐다).
3. **`@Transactional`로 롤백한다.** 컨텍스트가 하나뿐이라(§7의 `@AppTest`) 여기서 만든
   공고·작업·쪽지가 남으면 `EmptyStateApiTest`(빈 배열 계약)와 골든 `07`(정합성)이
   실행 순서에 따라 깨진다.

**되돌리지 말아야 할 계약 3가지**

1. **`POST /bidcases`가 쓰는 본문 키는 `institution_id` 하나다.** 원본이 `body: dict`에서
   그 키만 꺼내 쓰기 때문에, 골든 `10`이 함께 보내는 `title`·`note`는 저장되지 않고
   응답의 `title`도 null이다. 친절하게 받아 두면 골든이 즉시 깨진다.
2. **id는 `bc-`+소문자 hex 8자다**(`support/Ids`). 골든 정규화가
   `\b(bc|task|ntf|…)-[0-9a-f]{8}\b`로 지우므로, UUID로 바꾸면 치환이 안 돼 **골든이
   영원히 실패**한다.
3. **시각 문자열은 `…+00:00` 모양이다**(`support/Times`). `Instant.toString()`은 `Z`를
   쓰고 0인 소수점을 생략하는데, 쪽지함이 `ORDER BY CREATED_AT DESC`로 **문자열 정렬**을
   하고 Python이 쓴 옛 행과 한 테이블에 섞이므로 시각이 뒤섞인다.

**원본과 의도적으로 다른 것 하나**: 없는 기관으로 공고를 만들면 **404**다. 원본은 SQLite가
외래키를 강제하지 않아 고아 공고가 그냥 만들어졌지만, Oracle·MySQL은 강제해서 같은 요청이
500이 된다. 이관의 목표는 "동작 동일"이지 "결함 동일"이 아니다.

**한시적 차이 하나**: 참여확정 직후의 분석 자동 시작은 오케스트레이터(단계 4 후반)가
있어야 한다. 지금은 원본의 실패 경로와 같은 모양으로 **쪽지 + `run_started=false`**를
낸다. 도봉구는 `rfp_path`가 비어 있어 원본도 이 경로라 골든 `13`·`27`은 그대로 맞는다.

**여기서 잡은 DDL 결함**: `001`이 ISO 시각 컬럼을 `VARCHAR2(30)`으로 잡았는데 실제 값은
**32자**다(`2026-08-27T07:12:12.156000+00:00`). 조회 전용인 동안에는 아무 증상이 없다가
**첫 쓰기에서 전부 실패**한다. `004`가 40자로 넓힌다(§8).

**② 작업 결재(`15`~`23`)에서 지켜야 할 것**

- **어느 작업이 `task0`인지는 골든 파일 이름이 정한다.** URL은 셋 다
  `/tasks/task-<ID>/…`로 똑같이 정규화돼 구분이 안 된다. 캡처 당시의 `task0`·`task1`·
  `task2`는 골든 `13`의 `tasks` 배열 순서(= 팀 이름순 **영업·예산·전산**)다.
- **결재자 선점은 단계마다 따로 본다**(`approver` ↔ `final_approver`). 한 칸으로 합치면
  1차를 본 영업팀장이 최종 결재까지 잠가 **영업부장이 403**을 받는다.
- **팀 작업의 종점은 `2차완료`다.** `최종완료`까지 가는 것은 디자이너 최종본뿐이다.
- **제출은 알림까지가 한 동작이다.** 작업 팀은 `영업`인데 쪽지는 `영업팀장` 앞으로 가야
  한다(`Teams.leadOf`). `영업`·`영업팀`으로 새면 팀장 결재함이 영원히 비고 **아무도 그걸
  모른다** — 골든 본문은 작업 한 건이라 이 쪽지를 보지 못하므로 테스트가 따로 확인한다.
- **`X-User-Id`가 필수다.** 누가 한 요청인지가 담당·결재자로 그대로 박힌다. 다만 한글
  이름은 그 헤더에 못 실어서(ASCII 전용) **본문의 `by`가 헤더를 이긴다** — 이 규칙을
  빼면 담당자 이름이 한글인 작업은 API로 아무것도 못 한다.

**③ 최종확정 + 그 뒤 조회(`24`~`30`)**

- **`24`가 기관 단계를 7로 올린다.** `25`~`30`이 전부 그 값을 보므로 순서를 바꾸면
  `stage`가 1로 남아 넷이 함께 깨진다. 작업 3건이 모두 `2차완료`가 아니면 **409**다.
- **`29`(타임라인)·`30`(상태)은 새 엔드포인트**다. 원본은 `routers/workflow.py`에 있지만
  URL 접두사가 `/institutions`라 `InstitutionController`로 모았다.
- ⚠️ **`30`의 작업 순서는 팀 이름순이다.** 원본 SQL에 `ORDER BY`가 없는데도 그렇게
  나온 것은 SQLite가 `UNIQUE(BID_CASE_ID, TEAM)` 인덱스로 찾았기 때문이다(실측: 삽입
  순서인 영업·전산·예산이 **아니다**). Oracle은 보장하지 않으니 `ORDER BY TEAM`을
  명시했다 — `rowid` 문제와 같은 종류로, 빼면 화면 순서가 조용히 달라진다.
- ⚠️ **`30`의 `running`·`pending_gate`·`failed`는 아직 고정값**(false/null/false)이다.
  오케스트레이터가 답할 자리인데 이관 전이라, 골든 `30`이 마침 그 상태를 찍은 덕에
  값이 맞는다. **오케스트레이터가 붙으면 반드시 실제 조회로 바꿀 것** — 안 바꾸면
  워크플로 탭이 "안 돌고 있다"고만 표시해 도는 중인지 멈춘 건지 알 수 없다.
- ⚠️ **`24`가 아직 안 하는 것: 산출물 조립**(`assemble_deliverable`). 원본은 확정 순간
  팀 초안을 모아 PPTX를 만들고 `INSTITUTIONS.PPTX_PATH`에 적는다. POI 이관은 **단계 5
  Task 5.2**이고 골든 `24`~`30`은 그 경로를 보지 않는다 — 지금은 **`PPTX_PATH`가 빈 채로
  확정**되므로 산출물 화면이 빈칸이 된다.

### 7-6. 산출물 (단계 5)

골든 `artifacts/` 2종과 대조한다. API가 아니라 **파일**이라 하네스를 안 쓰고 직접 읽는다.

**5.1 PDF 텍스트 (PDFBox)** — 원본은 pypdf다(`golden/README.md`는 pdfplumber라고 적혀
있지만 코드는 pypdf). 2026-08-27 실측:

| | pypdf(골든) | PDFBox |
|---|---|---|
| 페이지 | 6 | 6 |
| 글자 수 | 3,972 | 4,296 |
| 줄 수 | 8 | 170 |
| **공백 뺀 본문** | **완전히 같다** | |

**글자는 하나도 다르지 않고 줄바꿈만 다르다.** pypdf는 한 페이지를 거의 한 줄로 뭉개고
PDFBox는 원문의 줄을 살린다 — 늘어난 324자는 전부 그 줄바꿈이다. 계획의 판정 기준
("표 붕괴 양상이 달라지면 보정")에 비추면 **보정 불필요**이고, 오히려 PDFBox 쪽이 원문
배치에 가깝다. 그래서 테스트는 **공백 뺀 글자와 페이지 수만** 고정한다 — 줄바꿈까지
박으면 PDFBox 판올림마다 무의미하게 깨진다.

⚠️ 다만 이 텍스트는 **LLM 프롬프트로 들어간다.** 줄바꿈이 달라지면 배점표 구조화 결과가
달라질 수 있다(그 산출물은 비결정적이라 골든 대상이 아니다). 사내 모델 실호출 때
함께 볼 것 — `NEXT.md` 항목 5.

**5.2 PPTX (POI XSLF)** — `golden/artifacts/pptx_slides.json`과 **슬라이드별 텍스트**를
대조한다(바이너리 비교 불가: pptx는 zip이라 내부 타임스탬프가 비결정적).

- ⚠️ **레이아웃을 번호가 아니라 종류로 찾는다.** python-pptx는 `slide_layouts[0]`·`[1]`을
  번호로 집는데 POI 기본 템플릿의 배치 순서가 같다는 보장이 없다 →
  `SlideLayout.TITLE`·`TITLE_AND_CONTENT`.
- ⚠️ **안 쓴 자리표시를 지운다.** POI 표지 레이아웃은 부제 자리를 안내 문구
  (`"Click to edit Master subtitle style"`)와 함께 물고 온다 — 비어 있지 않아 "빈 것만
  지우기"로는 안 걸리고, 골든에 없는 줄이 하나 더 생긴다(실제로 겪음). python-pptx는
  안 쓴 자리표시의 **글자가 비어** 있어 이 문제가 없었다.

**여기서 고친 원본 결함** — `assemble_deliverable`의 `TEAM_ORDER = ["영업", "IT", "예산"]`.
실제 팀 이름은 `영업·전산·예산`이고 `server/db.py`에는 `team='IT' → '전산'` 마이그레이션까지
있다. 즉 **전산팀 초안이 오류도 경고도 없이 제안서에서 빠진다**(원본 테스트도 `"IT"`로
넣어 못 잡았다). `Teams.AUTHORING_TEAMS`를 쓰도록 고쳤고, 시나리오 테스트가 확정 후
PPTX에 `전산 파트` 슬라이드가 있는지 확인한다.

**그대로 둔 것**: 저장 위치가 `{output_root}/{기관id}/`다. 작업 파일·산출물은 전부
`{output_root}/{기관명}/`을 쓰는데 여기만 다르다 — 원본이 그렇고, 이 경로는 DB에 적혀
그대로 열리는 값이라 조용히 바꾸지 않았다.

**5.3 배점 검증** — `ScoringConsistency`는 Task 2.2에서 이미 옮겼고, 여기서 원본
테스트(`agent/tests/test_scoring_consistency.py`)의 케이스를 **실측값 그대로** 붙였다:
`llama3.1:8b` 합 96, `qwen3:14b` 합 108, `qwen3.5:9b`의 계층 합 300(오탐 금지).

**아직 없는 것**: 과거 유사제안 붙이기(`_add_archive_reference_section` — 아카이브 pptx의
도형을 XML째 복사). 아카이브가 있는 기관에서만 타고 골든에도 없다.

### 7-7. 오케스트레이터 상태머신 (Task 4.1)

LangGraph의 `SqliteSaver` 체크포인트와 `interrupt()` 재개를 **DB로** 옮겼다(설계 §6-B).
설계가 *"그래프 자체는 129줄이지만 **재개 의미론이 본질**"* 이라 부른 부분이다.

| 만든 것 | 무엇 |
|---|---|
| `db/*/006_orch.sql` | `ORCH_RUN`(실행 1건) · `ORCH_STEP`(노드별 입출력 = 체크포인트) |
| `orchestrator/OrchNode` | 노드 enum 9개. 게이트 3개(`gate_plan`·`gate_handoff`·`gate_final`) |
| `orchestrator/Recorder` + `DbRecorder` | 노드가 바깥에 말하는 유일한 통로(단계·작업·로그·쪽지) |
| `support/Pii` | 개인정보 검출 — 정규식 그대로 이식 |

**재개 지점이 DB에 남는 것이 오히려 장점이다.** 지금은 LangGraph 체크포인트 내부에 있어
운영자가 못 본다 — 여기서는 "어느 기관이 어느 노드에서 누구 결재를 기다리는가"가
`SELECT` 한 방이다.

⚠️ **`ACTIVE_INSTITUTION_ID`라는 낯선 컬럼이 있다.** "한 기관에 실행은 하나"를 원본은
**프로세스 메모리**(`_running` 딕셔너리)로 지켰는데, WAS는 재기동·다중 인스턴스가 있어
그 방식으로는 못 지킨다. 실행 중이면 `INSTITUTION_ID`와 같은 값, 끝나면 `NULL`인 컬럼에
**단일 컬럼 UNIQUE**를 걸었다 — Oracle은 전체가 NULL인 키를 색인하지 않고 MySQL은 NULL끼리
충돌하지 않으므로 **양쪽이 같게 동작한다.** `UNIQUE(INSTITUTION_ID, ACTIVE_FLAG)` 같은
복합 키로는 안 된다: Oracle은 일부만 NULL인 복합 키를 색인해서 **끝난 실행끼리 충돌한다.**
(MySQL에서 실제로 눌러 확인했다 — 활성 2건 → `ERROR 1062`, 종료 2건 → 정상.)

⚠️ **`taskOpen`과 `taskUpdate`는 다르다.** 최종반려로 취합 노드가 다시 돌 때
`taskUpdate("디자이너","대기",0)`을 부르면 디자이너가 파일을 올리고 '작성중'으로 바꿔 둔
것이 **초기화된다.** `taskOpen`은 자리만 연다.

**PII는 마스킹해서 보고한다** — 검사 결과 자체가 2차 유출 경로가 되면 안 된다. 회귀 두
건이 특히 중요하다: 주민번호 앞자리가 휴대폰 접두사와 같을 때 **한 값이 두 번** 보고되는
것(스팬 겹침 검사), 접두사를 `010`으로 박아 011 사용자가 010으로 둔갑하는 것.

#### 엔진 — 멈춤과 재개

```
start → RFI → DRAFT(팬아웃 3) → ANNOUNCE_PLAN → 🛑기획승인
      → 🛑이관결재 → PACKAGER → VERIFIER → 🛑최종결재 → FINISH
```

- **게이트를 만나면 `STATUS=PENDING_APPROVAL`로 두고 되돌아온다.** 상태 전체는 그
  `ORCH_STEP.INPUT_JSON`에 적힌다 — 그게 재개의 입력이다.
- `POST /institutions/{id}/run`(202) · `POST /{id}/checkpoint`(202, `X-User-Id` 필수).
  이미 도는 중이면 409 `already running`, 기다리는 게이트가 없으면 409 `no pending gate`.
- **골든 `30`의 `running`/`pending_gate`/`failed`가 이제 실제 조회다.** ⚠️ `running`은
  "도는 중"만이다 — 게이트 대기는 사람 차례다. 둘을 합치면 결재 화면이 "실행 중이니
  기다리라"고 표시해 **아무도 결재하지 않는다.**

**되돌리지 말아야 할 것 4가지**

1. **결재 판정은 한 번만 쓴다.** 상태에 남겨 두면 다음 게이트가 앞의 승인을 자기 것으로
   읽어 **3단 결재가 1번으로 끝난다.**
2. **반려의 되돌림 지점이 게이트마다 다르다.** 기획반려 → 3팀 재작성, 이관반려 →
   기획승인, 최종반려 → 취합. 하나로 합치면 이관반려에도 3팀이 다시 쓴다.
3. **결재요청 알림은 `announce_plan`(통과 노드)에 있다.** 게이트는 결재가 올 때마다
   그 노드부터 다시 실행되므로, 게이트 본문에 두면 반려→재승인마다 쪽지가 쌓인다.
4. **아직 못 옮긴 노드는 소리 내어 실패한다**(`NotYetMigratedHandler`). 빈 구현으로
   통과시키면 실행이 끝까지 돌아 화면에는 **정상 완료로 보이고**, 아무도 배점표가
   비었다는 걸 모른 채 제출일을 맞는다.

#### 백그라운드 실행 (Task 4.2)

원본은 `threading.Thread`였다. **WAS에서 앱이 raw thread를 만드는 것은 금지**라
(컨테이너가 그 스레드의 생명주기·보안 컨텍스트·트랜잭션을 모른다) CommonJ WorkManager로
옮겼다 — `BackgroundExecutor` 뒤에 두 구현이 있다.

⚠️ **`commonj.work.*`는 WebLogic이 주는 API라 컴파일 의존성으로 못 넣는다.** 이 리포는
**오프라인 빌드가 합격 기준**(`mvn -o`)인데 그 jar가 `.m2`에 **없다**(실측). 넣으면
오프라인 빌드가 깨지고 폐쇄망 반입 목록이 늘어난다. → **JNDI로 받은 객체의
`schedule(Work)`를 리플렉션으로 부르고, `Work`는 동적 프록시로 만든다.**

- **방식 선택은 JNDI 조회 성공 여부로 한다** — 환경 이름으로 가르지 않는다. 설정 파일은
  복사해 쓰는 물건이라 잘못된 것을 복사한 채 뜨는 일이 실제로 있다.
- ⚠️ **폴백을 조용히 쓰지 않는다.** 운영에서 폴백(`caller-runs`)으로 떨어지면 요청
  스레드가 게이트까지 붙잡혀 **WAS 스레드 풀이 마른다** — 증상이 "가끔 느리다"로만 보여
  원인을 찾기 어렵다. 그래서 `WARN`으로 크게 남긴다.
- `isDaemon()`은 **false**다. 한 번의 실행은 게이트까지만 가고 끝난다 — 데몬으로
  표시하면 WAS 종료를 붙잡는다.
- **제출 실패는 삼키지 않는다.** 삼키면 "시작했다"고 202를 돌려준 뒤 아무 일도 안
  일어나고 화면은 영원히 대기로 남는다.

⚠️ **이 경로는 WebLogic에서만 실검증된다.** 로컬·테스트는 JNDI가 없어 폴백으로 떨어진다.
그래서 테스트 소스에 **같은 이름의 `commonj/work/Work.java` 스텁**을 두어 리플렉션 규약
(메서드 이름·프록시·예외 처리)만 미리 밟아 본다 — 통과가 WebLogic 동작의 증명은 아니다
(H2↔Oracle과 같은 취급). WAR에는 안 들어간다(`src/test/java`이고, 실측으로 확인).

⚠️ `weblogic.xml`의 `prefer-application-packages`에 **`commonj`를 넣지 말 것** —
컨테이너가 주는 것을 그대로 써야 한다.

**아직 없는 것**: 노드 본문 4개(`rfi`·`draft`·`packager`·`verifier`) — 앞의 셋은 사내
LLM 어댑터(Task 4.4, **문의 1·6 회신 대기**)가 필요하고, `packager`는 LLM을 안 쓰지만
그 입력이 `draft`의 산출이라 앞이 막혀 도달하지 못한다.

### 7-8. 대화 스트리밍 (Task 4.3)

`POST /institutions/{id}/chat` — 원본 `server/routers/chat.py`.

> ⚠️ **SSE가 아니다.** 2026-08-28 전까지 설계 §3 표가 원본을 "SSE"로 적고 대응물을
> `SseEmitter`로 지정하고 있었는데 **사실오류였다.** 원본은 `POST` +
> `text/plain; charset=utf-8` **평문 청크**이고 `data:` 프레이밍이 없다
> (`server/routers/chat.py:88` 주석이 그렇게 못 박고 있다). 화면도 `EventSource`가
> 아니라 `fetch` + `body.getReader()`로 읽는다(`frontend/js/chat.js:144`).
> `SseEmitter`로 만들면 말풍선에 `data:` 접두사가 그대로 쌓인다 — **화면 무변경이
> 이관의 전제**라 선택지가 없다. 그래서 **`StreamingResponseBody`**를 쓴다.

**전송 계약 3가지** (`ChatStreamingApiTest`가 고정한다):

| | 왜 |
|---|---|
| `text/plain;charset=UTF-8`, `data:`/`event:` 없음 | 화면이 프레이밍을 풀지 않는다 |
| `Content-Length` 없음(chunked) | 길이를 세려면 응답을 다 모아야 하고, 그 순간 스트리밍이 아니다 |
| 404는 스트림 **시작 전에** | 열린 뒤에는 상태를 못 바꿔 오류가 200 본문에 섞인다 |

그래서 `begin()`(404 판정·이력 확보·질문 저장)과 `writeReply()`(스트리밍)가 **두
토막**이다. 합치면 안 된다.

**저장 규칙 4가지** — 전부 원본 `finally` 블록에서 왔고 각각 실제 사고에 대응한다
(`ChatServiceTest`):

1. **이력을 먼저 읽고 질문을 나중에 넣는다.** 뒤집으면 방금 한 질문이 "이전 대화"에
   섞여 모델에 두 번 들어간다.
2. **받은 만큼은 남긴다.** 안 그러면 질문만 있고 답이 사라진 "반쪽 이력"이 된다.
   조각은 **만들어진 시점에** 기록한다(원본도 append 뒤에 yield) — 전달 실패한
   마지막 조각도 남는다.
3. **한 조각도 못 받았으면 저장하지 않는다.** 오류 문구가 `agent` 발언으로 남으면
   **다음 질문 때 그것이 대화 맥락으로 모델에 다시 들어간다.**
4. **조각마다 즉시 flush.** 빠뜨리면 응답 내용은 같은데 끝에 한 번에 도착해
   "조금씩 나타나는" 동작이 사라진다 — 화면에서만 보이는 회귀라 테스트로 못 박았다.

⚠️ **중단과 실패를 가른다** — `ClientGoneException`. 파이썬은 클라이언트 끊김이
`GeneratorExit`(`BaseException`)라 `except Exception`에 안 걸리는 것으로 공짜였던
구분이다. 자바는 둘 다 `IOException`이라 **쓰기에서 난 IO 오류만** 이 예외로 바꿔
같은 갈래를 만든다. 구분이 무너지면 사용자가 탭을 닫았을 뿐인데 이력에
`[답변 실패] …`가 남고, 규칙 3의 사고(맥락 오염)가 그대로 일어난다.

⚠️ **`@Transactional`을 붙이지 말 것** — 답변이 끝날 때까지 DB 커넥션을 붙잡아
대화 하나가 커넥션 풀을 수 분씩 점유한다.

**남은 위험은 전적으로 앞단이다.** 서버는 조각마다 flush 하고 `Content-Length`를 안
달고 `X-Accel-Buffering: no`까지 붙이지만, 경유지가 버퍼링하면 같은 증상이 난다.
요청서를 만들어 뒀다 — `docs/경유지_프록시설정_요청서_대화스트리밍.md`, **문의 7번
회신 뒤 발송**(현재값 자리를 채워서).

### 7-9. LLM 어댑터 — 인터페이스 동결 (Task 4.4)

**구현은 없다.** 규격이 문의 1(호출 규격·인증)·6(경유지 OAuth) 회신으로 정해지므로,
계획대로 **계약만 동결**하고 구현은 비웠다(`llm/` 패키지).

회신 뒤 할 일은 `NotYetMigratedLlmClient` javadoc에 4단계로 적어 뒀다. 지금 정해져
있어 **다시 쓰면 안 되는 것** 셋:

- **폴백 규칙**(`FallbackPolicy`) — 401/403은 **폴백하지 않는다.** 2순위도 같은 토큰으로
  같은 게이트웨이를 지나 똑같이 실패하고, 사람에게는 "모델 2개가 다 죽었다"로
  보고된다. 404(모델 부재)일 때만 넘어간다.
  ⚠️ **원본과 다르다(의도)** — 파이썬 `with_fallbacks`는 어떤 실패든 넘어간다.
  계획(2026-08-25)이 404로 좁혔고, 넓히는 조건은 그 클래스 javadoc에 있다.
- **실제로 답한 모델을 반환값에 싣는다**(`LlmResponse.getModel()`). 파이썬은 langchain
  폴백이 불투명해 스레드 로컬로 추적했고 `reset`을 빠뜨리면 **앞 노드의 모델명이 다음
  기록에 붙는** 함정이 있었다. 자바는 폴백을 우리가 돌리므로 그 함정이 사라진다 —
  `Recorder.message(..., model)`이 이미 그 값을 받는 모양이다.
- **토큰은 메모리에만**(`TokenProvider`). 로그·`messages` 기록·예외 메시지에 싣지
  않는다(설계 §6-C).

`LlmProperties`는 **모델 기본값을 두지 않는다.** 파이썬은 `gpt-oss-120b`를 코드에
박아 둬서 설정 누락이 "모델을 못 찾음(404)"으로 나타났고, 엉뚱한 곳(엔드포인트·모델
배포)을 파게 했다. 여기서는 원인을 그대로 말한다.

### 7-10. 기관 아카이브 LLM 검색 — 운영 관리 방안 (2026-12-20)

업무 담당자·전산 운영자가 읽는 절이다. 근거: 설계 `handoff/agents/backend-dev/2026-12-20_2225_a6f52bdb.md`, 보안 `handoff/agents/security/2026-12-20_2230_a58fbdeb.md`, 기획 `handoff/agents/planner/2026-12-20_2249_afa0f3db.md`·`2026-12-20_2250_afa0f3db.md`, 화면 규칙 `docs/화면규칙/기관 아카이브 검색.md`.

**현재 상태: `ArchiveLlm`이 검색(`search()`)에 연결돼 있다(12-20).** `archive.llm=true`(그리고 `ggreport.llm.ollama.enabled=true`)이면 질문마다 후보가 1건 이상일 때 AI를 부르고, 실패하면 사유 코드와 함께 발췌 답으로 나간다. 코드 기본은 꺼짐이고, **켜기는 아래 3)의 security 재검토 뒤**다.

#### 1) 구성

| 환경 | AI 답 | 설명 |
|---|---|---|
| 운영 서버(SPARC·WebLogic·Oracle) | **꺼짐** | LLM을 돌릴 수 없다. 내부망 신호(JNDI, 또는 MySQL·H2가 아닌 데이터소스)면 설정을 켜도 **강제로 꺼진다.** 검색 결과는 기록에서 뽑은 발췌 답 |
| 시연·로컬 PC(MySQL) | 설정으로 켬 | 같은 PC의 Ollama(`127.0.0.1`)만 쓴다. 외부 주소·다른 PC 주소는 `OllamaGuard`가 막는다 |

- 모델: 기본 `exaone3.5:7.8b`, 선택 `qwen3.5:9b`(think 끔 — `ggreport.llm.ollama.think-off-models`). 허용 목록(`ggreport.llm.ollama.models`)에 없는 모델은 호출되지 않는다.
- 동시에 **1건만** 처리한다(대본 초안과 같은 관문 공유). 같은 사번은 쿨다운(기본 10초) 안에 다시 못 부른다. 한 번의 마감은 기본 60초다.

#### 2) 설정 키

설정 파일은 각 PC의 `config/application.properties`(git 미추적)에 넣는다. 운영(stg/prod)에는 넣지 않으며 코드 기본값은 꺼짐이다. 비밀값은 없다. 값은 `ArchiveSettings` 코드 그대로다.

| 키 (`ggreport.archive.*`) | 기본값 | 뜻 |
|---|---|---|
| `enabled` | false | 기관 아카이브 검색 켬. 꺼지면 `/archive` 전체 404. 켜지면 옛 `/institutions/{id}/chat`은 404 |
| `demo-answers` | false | 시연 예시 답. 내부망 신호면 강제 꺼짐 |
| `demo-file` | `classpath:archive-demo-answers.json` | 예시 답 파일. `classpath:`만 허용(그 밖이면 예시 답 꺼짐) |
| `llm` | **false** | Ollama AI 답. 내부망 신호면 강제 꺼짐. 아래 3)의 조건 전에는 켜지 않는다 |
| `llm-model` | (빈 값) | AI 답 모델. 비면 `ggreport.llm.ollama.model`. 허용 목록 밖이면 `LLM_OFF` |
| `llm-deadline-ms` | 60000 | AI 호출 마감. 5,000~120,000으로 조임 |
| `llm-cooldown-seconds` | 10 | 같은 사번의 AI 호출 최소 간격(초). 0~600 |
| `llm-top` | 6 (권장 4) | 모델에 보내는 기록 수. 1~10. 기록 6건 답이 44.7초, 1건이 18.1초로 재서 시연 PC는 4 권장 |
| `llm-keep-alive` | (빈 값, 권장 `30m`) | 모델을 메모리에 두는 시간(Ollama `keep_alive`). `30m`·`2h`·`-1m`(계속) 꼴만, 틀리면 보내지 않음(Ollama 기본 5분). 쉬었다 물어도 모델 적재(+약 26초)가 다시 붙지 않게 한다. 메모리가 모자라면 낮춘다 |
| `llm-warmup` | false (권장 `true`) | 서버 기동 직후 모델 예열 1회. `llm=true`일 때만 동작. 예열 중(약 30초)의 질문은 LLM_BUSY → 발췌 답 |
| `llm-num-predict` | 0 (권장 400) | AI 답 출력 토큰 상한(0=없음, 64~1024). 너무 낮으면 잘림 → "AI 연결 오류" 띠. 로그 `local-llm stats`의 `out-tokens`로 확인 |
| `clarify` | true | 기관 없이 금고 약정·사업계획만 물으면 '어느 기관인가요?'로 되묻는다(후보 2곳 이상일 때). false면 예전처럼 최근 순 보기 |
| `require-verified` | true | true면 앞단 인증 사번만 허용(X-Emp-No 자기신고는 403). 내부망 신호면 false를 줘도 강제 true |
| `min-interval-ms` | 2000 | 같은 사번의 검색 최소 간격. 넘기면 429. 0이면 끔(최대 60,000) |
| `memo-cap` / `plan-cap` | 1000 / 3000 | 검색 한 번에 모으는 메모·사업계획 수 상한(최대 5000 / 10000) |

Ollama 쪽 키(`ggreport.llm.ollama.*`: `enabled`, `base-url`, `model`, `models`, `think-off-models`, `num-ctx`, `cooldown-seconds` 등)는 `config-envs/out-local/application.properties` 견본에서 옮겨 적는다.

#### 3) 켜기 전 조건

`archive.llm=true`는 **security 재검토 뒤에만** 켠다. 아래는 코드에 반영된 보안 항목(반영됨)이다.

| 항목 | 내용 | 상태 |
|---|---|---|
| N-2 | 내용어 검사 — 질문 낱말·기관 이름·본문 틀 낱말을 뺀 내용어가 인용 기록의 '값 글'에 2개 이상(숫자 낱말은 세지 않음, 숫자가 든 문장은 1개). 금고 약정·사업계획의 값 글은 은행·기간·출처·비고·항목·내용·예산·연도(`Rec.free`) | 반영됨 |
| N-3 | 모델에 보낸 기록은 모두 `ARCHIVE_ACT` `LLM_FEED`, 회의록이면 `BOARD_MINUTES_ACT` `ARCHIVE_LLM_FEED`(인용되지 않아도, 답이 버려져도) | 반영됨 |
| N-4 | 입력에 [AI 추정]이 하나라도 있으면 응답 `answer.ai_estimate_inputs=true`(화면 띠는 프런트 몫) | 서버 반영됨 |
| N-5 | 프롬프트 머리 날짜는 `yyyy-MM-dd` 형식일 때만 | 반영됨 |
| N-6 | 관문 점유 뒤 예외가 나도 풀리게 `try` 안으로 정리 | 반영됨 |
| N-7 | 대본 초안이 BUSY를 받으면 90초 동안 아카이브 AI는 관문을 잡지 않고 `LLM_BUSY`로 물러난다 | 반영됨 |

`ARCHIVE_ACT.ACTION_CD` 값 중 HIDE는 '내 목록에서 숨김'이다. 사용자 본인의 질의 목록에서만 빼며, 질의 기록(ARCHIVE_QUERY)과 인용 행(ARCHIVE_QUERY_CITE)은 지우지 않고 보존한다. 이 표(ARCHIVE_ACT)는 추가 전용이라 숨김도 INSERT 한 줄이고 컬럼·스크립트 변경은 없다(121).

순서: `security` 재검토 → `archive.llm=true`를 로컬 PC에서만 켠다. 운영 서버는 켜지 않는다. DB 스크립트 변경은 없다(기존 열에 새 코드값만 들어간다).

응답에 더해진 키: `answer.model`(LLM 답일 때 모델 이름), `answer.ai_estimate_inputs`, `intent.terms`=[{word, hit}](질문의 남은 내용어가 답에 인용된 기록 본문에 있는지 — 찾지 못함이면 전부 false). 질문 기록 다시 열기는 같은 방식으로 `terms`·`counts`(records·matched·shown 숫자)를 복원하되, 권한을 잃어 인용이 줄었으면 숫자를 복원하지 않는다. `ANSWER_JSON`에는 순위 낱말의 '자리 번호'(`rank_idx`)와 숫자 세 개(`counts`)만 더 저장하고 낱말·문장 글은 저장하지 않는다.

#### 4) 답의 안전장치

- 답의 **모든 사실 문장에 출처 칩**이 붙는다. 칩이 없거나 입력에 없는 기록을 가리키면 그 문장은 버린다.
- 문장 속 **숫자 검사**에 실패하면 AI 답을 쓰지 않고 발췌 답으로 되돌린다.
- 되돌린 사유(fallback 코드)와 화면 띠:

| 코드 | 뜻 | 운영자가 할 일 |
|---|---|---|
| `LLM_OFF` | AI 꺼짐·Ollama 안 뜸·모델 없음·허용 목록 밖 | 설정·Ollama 확인(§5) |
| `LLM_BUSY` | 다른 호출 처리 중이거나 쿨다운 안 | 잠시 뒤 재시도. 반복되면 §5 |
| `LLM_TIMEOUT` | 마감 시간 초과 | 모델·PC 부하 확인 |
| `LLM_ERROR` | 그 밖의 오류 | 서버 로그(코드만 남음) 확인 |
| `UNGROUNDED` | 검증을 통과한 문장이 0개 | 정상 동작. 질문에 맞는 기록이 없다는 뜻일 수 있음 |

- 어느 경우든 화면 위쪽에 노란 띠가 뜨고 발췌 답은 그대로 나온다. 띠 제목·문구: LLM_BUSY 'AI 답 대기'(다른 요청을 처리하는 중이라 기록 발췌로 답했습니다. 잠시 뒤 다시 물어보세요.), LLM_TIMEOUT 'AI 답 시간 초과'(AI 답이 늦어져 기록 발췌로 답했습니다.), LLM_ERROR 'AI 연결 오류'(기록 발췌로 답했습니다. 계속되면 관리자에게 알려 주세요.), UNGROUNDED 'AI 답 보류'(AI 답 문장을 기록에서 확인하지 못해 기록 발췌로 답했습니다.). LLM_OFF에는 띠가 없다.
- **AI가 만든 답 문장은 저장하지 않는다.** 남는 것은 질문 기록과 인용한 기록의 번호뿐이다.
- 입력에 [AI 추정] 기록이 섞이면 그 표시가 답까지 전파된다(N-4 반영 후).

#### 5) 기준 자료 관리

| 종류 | 상태 |
|---|---|
| 메모, 회의록, 선정 현황, 사업계획 | 적재 대상 |
| 참석 | 추후 |
| 입찰 공고 | 추후(아래 6) |

- 적재 도구: `kgi-ggreport-web/tools/demo/inst_pack_load.py`. **기본은 dry-run**(바뀌는 것만 보여 줌), 실제 반영은 `--execute`. 다시 돌려도 중복 적재되지 않는다. 시연 자료의 옛 표시 정리는 `--purge-legacy-marker`(1회용).
- 선정 정보는 **공식 출처가 있는 것을 우선**한다. 공식으로 확인되지 않으면 `[AI 추정]`으로 표시하고 확정 사실처럼 쓰지 않는다.
- 날짜는 `yyyy-MM-dd`로만 넣는다(N-5).

#### 6) 입찰 공고 기준 자료 (예정, C안)

아직 구현 전이다. 정해진 운영 규칙만 적는다.

- 공고 묶음은 **공고번호 1건**이다.
- **배점표·제출서류·평가항목**(평가항목 = 배점표의 각 줄)은 반입 때 한 번 추출하고, **사람이 원문과 대조해 '확인됨'이 된 것만** AI에 쓴다. 나머지 본문은 쪽 단위 발췌로만 보여 준다.
- hwp는 한글 프로그램으로 **PDF 변환본을 만들어 함께 반입**한다. 칩에는 원본 이름과 쪽(변환본이 없으면 'n번째 표')을 적는다.
- **사업 종류**(원화 주거래·외화금고 등)를 칩과 제목에 반드시 표시한다. 국민연금 2026은 '외화금고 선정 공고'로 표시한다(사용자 12-20).
- 금고 선정이 아닌 공고(예: 서울시교육청 금고지정 개선방안 연구용역)는 금고 배점표 답에 넣지 않는다.
- **공고를 찾지 못한 기관·회차는 답에서 "찾지 못했다"고 분명히 말한다**(사용자 12-20, 예: 서울교통공사). '작년 대비'는 2025 회차가 없으면 같은 방식으로 답한다.
- 나라장터 밖 공고는 출처를 **'기관 누리집'**으로 적는다.
- 운영 확인(원문 대조) 담당자는 **미정**이다.

#### 7) 점검·장애 대응

| 상황 | 대응 |
|---|---|
| Ollama가 안 뜨거나 모델이 없음 | 서버는 자동으로 발췌 답(`LLM_OFF`)으로 전환한다. 사용자 영향은 AI 문장이 없는 것뿐. PC에서 Ollama를 켜고 `ollama list`로 모델 이름을 확인 |
| 답이 느림 | 마감(기본 60초) 뒤 `LLM_TIMEOUT`으로 발췌 답 전환. 다른 앱 부하를 줄이거나 모델을 가벼운 것으로 교체 |
| 모델 교체 | ① `ollama pull <모델>` ② `config/application.properties`의 `ggreport.llm.ollama.models`에 추가(최대 4개) ③ `llm-model`(또는 `ggreport.llm.ollama.model`) 변경 ④ 서버 재기동 후 `LLM_OFF`가 아닌지 확인. think 끄기가 필요한 모델은 `think-off-models`에 추가 |
| 로그에 남는 것 | 호출한 모델 이름·HTTP 상태·걸린 시간, 사유 코드, 질문 기록(저장 정책은 화면 규칙), 인용 기록 번호, 모델 입력 기록 번호(`ARCHIVE_ACT` `LLM_FEED`, 회의록은 `BOARD_MINUTES_ACT` `ARCHIVE_LLM_FEED`), 회의록 열람 감사 |
| 로그에 남기지 않는 것 | Ollama 주소·프롬프트·응답 본문·AI 답 문장·비밀값 |

정기 점검(월 1회 권장):
- **숫자 검사 실패율**: `UNGROUNDED`와 숫자 검사 실패가 늘면 모델·프롬프트·자료 품질을 점검한다.
- **질문 기록 보존**: 질문 기록과 회의록 열람 감사가 보존 기간 안에 있는지 확인한다.
- 시연 PC의 `config/application.properties`에서 `archive.llm`이 의도한 값인지, 운영 서버에는 `archive.*` 키가 없는지 확인한다.

## 8. 스키마 DDL

`src/main/resources/db/` — **`oracle/`이 정본**, `mysql/`은 외부망 로컬 미러다.
**배포 순서(기관장 정보, NEXT 72·77): 코드를 올리기 전에 `026_inst_head.sql` 을 먼저 적용한다** — 아직 적용 전이면 설정 `ggreport.inst-head.enabled=false` 로 배포한다(stg·prod 는 `photo-dir` 자리표시를 웹 루트 밖 절대경로로 바꿔야 기동한다).
**배포 순서(사업계획 수집 요청, 045): DB `045_plan_collect.sql` 먼저, 서버 나중** — 서버는 수집 반입(IMPORT) 트랜잭션 안에서 `PLAN_COLLECT_REQ` 를 읽으므로, 045 없이 서버를 먼저 올리면 열린 요청이 없는 기관까지 **모든 수집 반입이 500** 이 되고 판도 남지 않는다. 요청자 쪽지 저장 실패만은 반입을 막지 않는다(저장점으로 분리, 로그 `NOTE_FAILED`). Oracle 은 DBA 적용 확인 뒤 서버를 배포한다.
11테이블(registry 7 + 검색 4). 번호 순서대로 **한 번씩** 적용한다(둘 다 멱등하지 않다). 로컬 MySQL은 적용 스크립트(§5-3)로 번호순·기록과 함께 적용한다(Oracle은 DBA 몫):

| 스크립트 | 내용 | 검증 |
|---|---|---|
| `001_schema.sql` | 11테이블 + 인덱스 9 | MySQL 미러 2회 연속 적용 성공 / Oracle은 문법만(H2) |
| `002_seq_no.sql` | `BID_CASES`·`TASKS`에 삽입순서 `SEQ_NO` | **MySQL 미러 적용 + 최신공고 질의 실측(2026-08-27)** / Oracle 미검증 |
| `003_seed_institutions.sql` | 서울 25개 자치구 시드 | **MySQL 미러 재실행 실측 + H2로 골든 `00` 대조(2026-08-27)** / Oracle 미검증 |
| `004_widen_iso_timestamps.sql` | ISO 시각 컬럼 10개를 30 → **40**자로 | **MySQL 미러 적용 실측 + H2에서 첫 쓰기 통과(2026-08-27)** / Oracle 미검증 |
| `005_seq_no_log_tables.sql` | `NOTIFICATIONS`·`MESSAGES`에도 `SEQ_NO` | **MySQL 미러 적용 실측(2026-08-27)** / Oracle 미검증 |
| `006_orch.sql` | 오케스트레이터 `ORCH_RUN`·`ORCH_STEP` | **MySQL 미러에서 활성 실행 제약 실측 + H2 통과(2026-08-27)** / Oracle 미검증 |

`003`은 `py -3 -m server.seed`를 대신한다(§7-4). ⚠️ **`001`·`002`와 달리 멱등하다** —
`MERGE`(MySQL은 `ON DUPLICATE KEY UPDATE`)라 여러 번 돌려도 되고, **사람이 채운 값은
덮지 않는다.** 한글이 들어 있으니 SQL\*Plus로 돌린다면 세션 인코딩을 맞출 것
(`chcp 65001` + `NLS_LANG=KOREAN_KOREA.AL32UTF8`).

`005`는 `002`와 **같은 처방의 다른 자리**다 — 타임라인이 `created_at`으로 정렬하는데,
Python은 안정 정렬 + 마이크로초라 동률이 사실상 없었지만 JDK 8은 **밀리초**이고 Oracle은
동률 순서를 보장하지 않는다. ⚠️ **아직 관측된 실패가 아니라 대비다**(실측: 쪽지 4건이
11~42ms 간격). 오케스트레이터가 메시지를 연달아 남기기 시작하는 자리를 겨눈 것이다.

`002`는 SQLite `rowid` 의존 SQL 8곳을 대체하려고 넣었다(§7-2 표). Oracle
`GENERATED BY DEFAULT AS IDENTITY` ↔ MySQL `AUTO_INCREMENT`라 **INSERT 문이 양쪽
동일**해서 Mapper XML이 한 벌로 끝난다. ⚠️ **Oracle 12c 이상 전제** — 11g면 시퀀스+
트리거로 대체한다(폴백을 파일 끝에 주석으로 적어 뒀다).

상세는 `db/README.md`에 있다:
타입 대응표, 설계 §5-(A)를 조정한 이유(`DRAFT_CONTENT`를 `NOT NULL`로 둘 수 없다),
예약어 때문에 바꾼 컬럼명 3건, SQLite와 달리 외래키가 실제로 강제된다는 점.

아직 없는 것 둘: **Oracle Text `CONTEXT` 인덱스**(문의 3 회신 대기)와
**`ORCH_RUN`/`ORCH_STEP`**(단계 4에서 설계).

⚠️ **Oracle 정본은 아직 문법만 확인됐다**(H2 `MODE=Oracle`). 실검증은 내부망 Oracle에서
처음 이뤄진다 — H2 통과는 이 파일이 다루는 쟁점(`''`→NULL·CLOB·예약어)을 검증하지 못한다.

## 9. 폐쇄망 의존성 반입

`dependencies.txt`가 반입 명세다 — 손으로 적은 목록이 아니라 `mvn dependency:list`
산출물을 떠 놓은 것이다(손 목록은 추이 의존성을 반드시 놓친다).

**합격 기준은 `mvn -o`(오프라인) 통과**다. 온라인 빌드 성공은 반입 완전성의 증명이
되지 않는다. `mysql-connector-j`는 외부망 로컬 전용이라 반입 대상에서 제외한다.

## 10. 이사회 자료 작성 — 엑셀 업로드 방어와 설정 키 (2026-11-09)

작성 모드(`POST /board-forms/{id}/excel`)가 받는 엑셀은 **파싱 전에** `docfill/ZipGuard`가 걸러 낸다. 일정 규모를 넘는 파일로 서버 메모리·처리 자리를 붙잡는 것을 막기 위해서다(NEXT 48 ①②).

| 설정 키 (`ggreport.board-write.*`) | 기본값 | 뜻 |
|---|---|---|
| `max-mb` | 5 | 파일 크기 상한(MB) |
| `max-unpacked-entry-mb` / `max-unpacked-total-mb` | 20 / 40 | 압축 해제 항목·합계 상한(MB) |
| `max-cells` / `max-rows` | 200000 / 200000 | 칸·행 수 상한(통합문서 전체 누적) |
| `max-xml-elements` | 2000000 | 모든 XML 파트의 시작 요소 총수 상한 |
| `concurrency` | 2 | 동시 처리 자리 수 |

- 키는 코드 기본값만 있고 `config-envs/*/application.properties`에는 넣지 않았다(필요하면 PC마다 `config/application.properties`에 덧쓴다).
- 계수 대상은 **파일 이름이 아니라 내용이 XML인 파트 전부**다(경로를 바꿔 우회하는 것을 막음). DOCTYPE이 든 파트는 거부한다(XXE).
- 한 칸 32,767자 초과는 거부(`CELL_TOO_LONG`), 개인정보 검사는 선형 정규식 + 같은 값 메모 + 총량 상한(고유 2천만 자, 방문 5천만 자)을 건다(`support/Pii`, `docfill/XlsxBook`).
- 거부 코드는 `TOO_MANY_CELLS`·`CELL_TOO_LONG`·`BROKEN` 등이며 화면 문구는 `BoardWriteService.message()`에 있다.
- 시험: `ZipGuardTest`·`XlsxBookGuardTest`·`PiiTest`·`BoardWriteServiceTest`. 서버 전체 `mvn -q -o test`는 **774건 통과**(2026-11-09). 8080 서버가 같은 `target/`을 쓰면 테스트 전에 멈추고 뒤에 다시 띄운다.

## 11. 작업 기록·이력 위치

이 모듈의 진행 상황은 위 §진행 상태(2026-08-27 기준)보다 새로운 것이 저장소 루트 `handoff/`에 있다.

- 다음 세션 시작점·열린 항목: `handoff/START.md` → `handoff/NEXT.md`
- 날짜별 작업 기록: `handoff/YYYY-MM-DD_summary.md`
- 사람이 보는 주간 이력(매주 금요일 PM 갱신): `docs/pm_history/index.html`

#### L06 — 기존 로컬 가상 영업 계정의 팀 누락 보정

L01 미적용 DB에서 기존 가상 영업 계정 8명의 누락 팀만 채워야 할 때 `node kgi-ggreport-web/tools/db/apply-mysql.mjs --local-seed L06`을 실행한다. `--dry-run`으로 먼저 확인할 수 있다. **`--local-seed`를 명시하면 선택한 시드만 실행**하며, 옵션 없는 자동 시드 동작은 그대로다. L06은 자동 실행하지 않으며 080·081·082만 필요하다. 신규 사용자·결재선·범위 스위치와 기존의 다른 팀 배정은 바꾸지 않는다. L01을 적용한 것으로 기록하지 않는다. 가상 계정·직무·조직 확인 또는 기존 배정이 다르면 중단한다. 적용 전 해당 8명 소속을 백업한다. 적용 기록은 L06으로 남고 `--status`에 표시되며 `--mark-local-seed L06`은 8명 전체 배정이 맞을 때만 허용된다.

이 시드는 **운영 DB에 적용하지 않는다**. Oracle 로컬 시험 DB용 동일 SQL은 `src/test/resources/db-local/oracle/L06_org_existing_teams.sql`이며 SQL*Plus에서 `WHENEVER SQLERROR EXIT FAILURE ROLLBACK` 설정 후 실행한다(MySQL 전용 apply 도구로 Oracle을 실행하지 않는다). 번호 마이그레이션·기존 시드는 변경하지 않았다.

#### L07 — 기존 로컬 가상 영업부장의 부서 누락 보정

`node kgi-ggreport-web/tools/db/apply-mysql.mjs --local-seed L07 --dry-run`으로 확인한 뒤 `--dry-run` 없이 적용한다. L01에서 정한 가상 영업부장 2674805의 빈 부서만 D_INST_SALES로 채운다. 가상 이름·직무·활성 부서와 기존 소속을 검사하고 다른 소속이면 중단한다. 자동 실행하지 않으며 080·081·082가 필요하다. L07 기록·상태·전체 적용 흔적 검사를 지원한다. **운영 DB에 적용하지 않는다.** Oracle 로컬 SQL은 `src/test/resources/db-local/oracle/L07_org_existing_head.sql`이며 L06과 동일하게 SQL*Plus 오류 시 롤백 설정 후 실행한다.

이 보정은 1473958 등 다른 옛 계정의 역할을 바꾸지 않는다. 부서가 없는 기존 계정은 담당 부장 권한을 추정해서 부여하지 않으며, 전체 조직 시드 적용이나 정식 계정 관리로 별도 정리해야 한다.

#### 공고 미정 주간 묶음 알림 (117)

DB 117(`117_notice_digest_send.sql`)을 먼저 적용한 뒤 서버를 배포한다. MySQL 적용 도구는 117의 표·5개 칸·범위/주차 복합 기본키·건수 CHECK 존재를 검사한다. Oracle 11g용 정본도 함께 제공한다. `ggreport.notice-digest.notify.enabled=false`가 모든 환경의 기본값이며 명시적으로 켠 환경에서만 발송한다. `ggreport.notice-digest.sweep-gap-seconds=600`은 요청 간 확인 간격이다. 별도 스케줄러 스레드를 만들지 않고 요청을 계기로 확인하므로 요청이 없으면 발송하지 않는다.

주차는 한국 시각 월요일 기준이며 현재 주만 처리한다. 팀별 및 영업부장 전체 요약 범위별 완료 기록과 해당 묶음의 전체 수신자 쪽지를 하나의 트랜잭션으로 저장한다. 중간 실패 시 모두 롤백하고 재시도하며, 이미 완료된 범위/주차는 인원·기관이 바뀌어도 다시 보내지 않는다. 저장하는 기록은 발송 시각·수신 인원·기관 건수뿐이다. 끄면 새 발송을 중지하고 완료 기록을 보존한다. 완료 기록 삭제는 같은 주 재발송을 일으킬 수 있으므로 롤백 때 표를 지우지 않는다.

118(`118_notice_delayed_label.sql`)은 `NOTICE_STATUS`의 `DELAYED` 코드를 보존하면서 표시 이름만 `미정(지연·재공고 대기)`로 맞춘다. 117의 구조 변경과 118의 데이터 변경을 차례로 적용한다. Oracle·MySQL 양쪽에 제공하며 적용 도구는 118의 실제 코드표 이름도 검사한다. 시험 DB 초기화에서도 117은 스키마 단계, 118은 기본 코드표 시드 이후 데이터 단계에 둔다.
