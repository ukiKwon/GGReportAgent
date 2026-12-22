# ONLYOFFICE Docs(문서 서버)를 이 PC에 직접 설치하기 — 웹에서 함께 고치기(공동작성)용

시연 PC에는 별도 문서 서버를 둘 수 없어서, **앱이 도는 그 PC에 ONLYOFFICE Docs Community를 직접 설치**해 `http://localhost:8701` 로 띄운다.
앱(kgi-ggreport-web)은 `ggreport.onlyoffice.*` 키로 이 주소를 쓴다. 대상 OS: Windows 10 1809(빌드 17763, LTSC 2019).

- 설치는 **관리자 권한**이 필요해 사용자가 직접 실행한다(아래 명령 그대로).
- **비밀값은 이 폴더·저장소 어디에도 적지 않는다.** JWT 비밀은 실행 중 숨김 입력으로만 넣는다.
- 이 폴더의 스크립트는 일부러 영문(ASCII)만 쓴다 — 한글이 든 `.cmd`·`.ps1` 은 이 PC(cp949)에서 깨진다.

| 파일 | 하는 일 | 권한 |
|---|---|---|
| `install_onlyoffice.cmd` | 설치본 확인(크기·SHA256·서명) → 포트 점검 → 사전설치 → 문서 서버 `/SILENT /DS_PORT=8701` → 서비스 시작 유형 자동 | 관리자 |
| `configure_onlyoffice.ps1` | `local.json` 백업 → JWT 비밀 3곳·토큰 켜기·사설 IP 허용 병합 → 서비스 재시작 | 관리자 |
| `check_onlyoffice.cmd` | 서비스 상태·8701·`/healthcheck`·`api.js`·설정 키(값은 안 보임)·방화벽 안내 | 일반 |

## 0. 설치본 2개 (약 1.5GB)

`C:\dev\_dl\onlyoffice\` 에 둔다. 인터넷이 안 되는 PC는 다른 PC에서 아래 두 주소로 받아 같은 폴더에 넣는다.

| 파일 | 주소 | 크기(바이트) |
|---|---|---|
| `onlyoffice-documentserver-prerequisites.exe` | `https://download.onlyoffice.com/install/documentserver/windows/onlyoffice-documentserver-prerequisites.exe` | 639,907,040 |
| `onlyoffice-documentserver.exe` (v10.0.0) | `https://github.com/ONLYOFFICE/DocumentServer/releases/download/v10.0.0/onlyoffice-documentserver.exe` | 916,210,008 |

- 문서 서버 설치본의 같은 판 다른 주소: `https://download.onlyoffice.com/install/documentserver/windows/onlyoffice-documentserver-10.0.0.exe` (크기 같음).
- **SHA256** — 받은 파일과 아래 값이 같아야 한다(`certutil -hashfile <파일> SHA256`).
  - `onlyoffice-documentserver.exe` : `5106656fe128828f17d636bd784c2a24ae1be5d95563635df7fcce1e531d1cc5` (GitHub 릴리스 v10.0.0 자산에 공개된 값)
  - `onlyoffice-documentserver-prerequisites.exe` : `44e9ce4d6bf4505cd5be3109d23a7d81e6f5a3cdaaf03b401222333bc7e868da` (공개된 값이 없어 2026-12-22 이 PC에서 받은 파일의 값 — 서버 쪽 파일 날짜 2026-12-12)
- **서명**: 두 파일 모두 서명자 `Ascensio System SIA` 여야 한다. `install_onlyoffice.cmd` 가 확인하고, `Valid` 가 아니면 멈춘다.
- 이 PC에서 받을 때 알아둘 것: 회사망에서 인증서 폐기 확인(CRL/OCSP) 조회가 막혀 `curl` 이 `CRYPT_E_NO_REVOCATION_CHECK` 로 실패한다. 인증서 사슬 검증은 그대로 두고 폐기 확인만 건너뛰는 `--ssl-no-revoke` 로 받았다. 그래서 위 SHA256·서명 대조가 더 중요하다.

## 1. 설치 (관리자 명령 프롬프트)

시작 → `cmd` → **관리자 권한으로 실행** 후:

```
"C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\install_onlyoffice.cmd" "C:\dev\_dl\onlyoffice" 8701
```

- 10~20분 걸린다(사전설치: Erlang·RabbitMQ·PostgreSQL 등 → 문서 서버 → 글꼴 목록 생성). 창을 닫지 않는다.
- 끝에 `DsConverterSvc`·`DsDocServiceSvc`·`DsProxySvc` 가 `AUTO_START`/`RUNNING` 으로 나오면 된다.
- 문서 서버 설치 기록: `C:\dev\_dl\onlyoffice\install-documentserver.log`
- 폐쇄망이라 서명 폐기 확인이 안 돼 `[STOP] Signature is not "Valid"` 로 멈추면, 파일 속성 → 디지털 서명에서 서명자와 위 SHA256 을 눈으로 확인한 뒤 같은 창에서 `set ONLYOFFICE_ALLOW_UNVERIFIED=1` 을 치고 위 명령을 다시 실행한다.
- 3단계 서명 확인은 cmd 에는 `Status` 한 단어만 넘기고(`Valid` 와 정확히 같을 때만 통과), 서명자 이름(`CN=…, O=…` 처럼 `|`·`,`·`=` 가 든 문자열)은 PowerShell 이 직접 출력한다. 예전에는 이 문자열을 cmd 가 해석해 `'CN'은(는) 내부 또는 외부 명령…` 오류와 함께 정상 서명도 중단됐다.

## 2. 설정 (관리자 명령 프롬프트)

```
powershell -NoProfile -ExecutionPolicy Bypass -File "C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\configure_onlyoffice.ps1"
```

- `JWT secret` 을 두 번 묻는다(화면에 안 보임). **영문·숫자 32자 이상, 공백·한글 없이.** 이 값을 3절의 `ggreport.onlyoffice.jwt-secret` 에 똑같이 넣어야 한다.
- 하는 일: `C:\Program Files\ONLYOFFICE\DocumentServer\config\local.json` 을 `local.json.bak_날짜_시각` 으로 백업 →
  `services.CoAuthoring.secret.inbox/outbox/session.string` 3곳에 같은 비밀, `token.enable.browser/request.inbox/request.outbox=true`,
  `request-filtering-agent.allowPrivateIPAddress=true`·`allowMetaIPAddress=true` 병합(나머지 키는 그대로) → 서비스 3개 재시작.
- 사설 IP 허용이 필요한 이유: 문서 서버가 원본 파일을 받고 저장 콜백을 보내는 상대가 `localhost:8080`(같은 PC)이다. 기본값은 사설·루프백 주소로 나가는 요청을 막아서, 이 키가 없으면 편집기에 "문서를 내려받지 못했습니다"가 뜬다.
- 백업 파일에는 **이전 비밀**이 들어 있을 수 있다(같은 폴더, 관리자만 읽음). 저장소로 복사하지 않는다.

## 3. 앱 연결 — `kgi-ggreport-web\config\application.properties` (사용자가 직접 편집, git 미추적)

```
ggreport.onlyoffice.enabled=true
ggreport.onlyoffice.doc-server-url=http://localhost:8701
ggreport.onlyoffice.app-base-url=http://localhost:8080
ggreport.onlyoffice.jwt-secret=<2절에서 넣은 값과 똑같이>
ggreport.onlyoffice.link-secret=<앱 전용 다른 임의 값, 32자 이상>
```

- 나머지 키(`file-ttl-seconds` 등)와 켜짐 조건(판 이력 스위치 포함)은 `config-envs\out-local\application.properties` 의 'OnlyOffice Docs' 블록 설명을 따른다.
- 저장 뒤 8080 서버를 다시 띄운다. 문서 서버가 죽어 있으면 앱은 `/healthcheck` 실패로 [웹에서 함께 고치기] 단추만 숨기고 나머지는 그대로 돈다.
- **다른 PC가 같이 접속해 공동작성**하려면 두 주소를 `localhost` 대신 이 PC의 IP(예 `http://10.x.x.x:8701`, `http://10.x.x.x:8080`)로 쓰고, 4절이 알려 주는 방화벽 명령으로 8701(과 8080)을 연다. `localhost` 로 두면 이 PC의 브라우저 창 여러 개로만 공동작성이 된다.

## 4. 확인

```
"C:\github\GGReportAgent\kgi-ggreport-web\tools\onlyoffice\check_onlyoffice.cmd" 8701
```

- 마지막 줄이 `RESULT: OK` 이고 `healthcheck = [true]`, `api.js http status = 200` 이면 된다. 재시작 직후에는 30~60초 뒤에 다시 돌린다.
- 브라우저로도 확인: `http://localhost:8701/` 에 ONLYOFFICE Docs 환영 화면.
- 재부팅 뒤에도 다시 한 번 돌려 본다(서비스 자동 시작 확인 — 시연 당일 아침 필수).

## 5. 위험과 대처

| 위험 | 내용 | 대처 |
|---|---|---|
| **Windows 10 1809 는 공식 지원 밖** | 공식 요구는 "64-bit Windows Server 2016 이상". 1809(17763)는 Server 2019 와 같은 커널이라 대개 설치되지만 보장이 없다. 설치본이 OS 종류를 보고 거부하거나, 동봉 구성요소(Node·Erlang·PostgreSQL 판)가 1809 를 지원하지 않을 수 있다 | **시연 PC보다 먼저 지금 작업 PC(같은 OS)에서 1~4절을 끝까지 돌려 본다.** 실패하면 `install-documentserver.log` 와 `%TEMP%\Setup Log*.txt` 의 마지막 30줄을 확인 |
| **RabbitMQ / Erlang** | 가장 자주 서비스가 안 뜨는 곳. 원인: PC 이름에 한글·밑줄, 사용자 폴더 경로에 한글(`.erlang.cookie` 위치), 포트 5672·25672·4369 충돌, 백신이 `erl.exe`·`epmd.exe` 차단 | `services.msc` 에서 `RabbitMQ` 가 실행 중인지 확인. 안 뜨면 `%APPDATA%\RabbitMQ\log\` 확인. PC 이름은 영문·숫자·하이픈만 |
| **PostgreSQL** | 포트 5432 를 이미 쓰는 프로그램이 있으면 사전설치가 실패한다. 로컬 MySQL(3306)과는 충돌하지 않는다 | `install_onlyoffice.cmd` 4단계가 미리 잡는다 |
| **포트 8000** | 문서 서버 내부(DocService)가 8000 을 쓴다. 다른 개발 서버가 8000 을 쓰면 `healthcheck` 가 502 | 8000 을 비우거나, 설치 때 `/DOCSERVICE_PORT=` 를 추가(설치본이 받는 값인지 로그로 확인) |
| **한글 글꼴** | 편집기는 **문서 서버가 설치될 때 만든 글꼴 목록**만 쓴다. Windows 의 맑은 고딕·바탕·굴림은 설치 시점에 잡히지만, 나중에 추가한 글꼴(나눔·함초롬·KoPub 등)은 안 보이고 다른 글꼴로 바뀌어 줄바꿈·쪽수가 달라진다 | 제안서에 쓰는 글꼴을 **설치 전에** Windows 에 '모든 사용자용'으로 설치. 나중에 추가했으면 관리자 창에서 `"C:\Program Files\ONLYOFFICE\DocumentServer\bin\documentserver-generate-allfonts.bat"` 실행 후 브라우저 Ctrl+F5 |
| **백신·EDR** | 이 PC에는 프로세스에 끼어드는 보안 에이전트가 있다(내려받기 폴더에 `%programdata%\Geni\Insights\logs` 빈 폴더가 생김 — 지워도 됨). Node 프로세스(`docservice.exe`·`converter.exe`)·`x2t.exe` 를 막거나 변환을 매우 느리게 만들 수 있다 | 증상(서비스가 바로 죽음·열기가 1분 이상)이 있으면 보안 담당에게 `C:\Program Files\ONLYOFFICE\DocumentServer\` 와 `C:\ProgramData\ONLYOFFICE\` 검사 예외를 요청 |
| **메모리** | 문서 서버+PostgreSQL+RabbitMQ 로 1.5~2GB 를 더 쓴다. 같은 PC에 8080 서버·MySQL·Ollama(LLM)가 함께 돈다 | 시연 전 작업 관리자에서 여유 메모리 4GB 이상 확인. 부족하면 LLM 모델을 먼저 올린 뒤 편집기를 연다 |
| **동시 접속 20** | Community 판은 동시 편집 연결 20개 제한 | 시연에는 충분 |
| **JWT 불일치** | 2절과 3절의 값이 한 글자라도 다르면 편집기에 "문서 보안 토큰이 올바르지 않습니다" | 2절을 다시 실행해 같은 값으로 맞춘다 |
| **Windows 업데이트·재부팅** | 설치 중 재부팅 요구는 `/NORESTART` 로 막아 두었다 | 설치 뒤 한 번 재부팅하고 4절 확인 |

## 6. 그래도 안 될 때의 대안 (권장 순)

1. **같은 PC의 Hyper-V/VirtualBox 에 Windows Server 2019/2022 평가판 VM** 을 만들고 그 안에 같은 절차로 설치 — 공식 지원 OS. `doc-server-url` 은 VM 의 IP:8701, `app-base-url` 은 VM 에서 보이는 호스트 IP:8080. 메모리 4GB 를 VM 에 준다.
2. **다른 PC(Windows Server 또는 Docker 가 되는 PC)** 에 문서 서버를 두고 시연 PC 와 같은 망에 연결 — 주소 두 개만 그 PC 기준으로 바꾼다(방화벽 8701·8080 열기).
3. **문서 서버 없이 시연** — `ggreport.onlyoffice.enabled=false`. [웹에서 함께 고치기] 단추만 사라지고 [고친 파일 올리기] 흐름은 그대로다.

## 7. 지우기·되돌리기

- 설정만 되돌리기(관리자 PowerShell): `Copy-Item -LiteralPath "C:\Program Files\ONLYOFFICE\DocumentServer\config\local.json.bak_<날짜_시각>" -Destination "C:\Program Files\ONLYOFFICE\DocumentServer\config\local.json" -Force` 후 서비스 3개 재시작.
- 제거: 설정 → 앱에서 `ONLYOFFICE DocumentServer` 제거. PostgreSQL·RabbitMQ·Erlang 은 따로 남으므로 필요하면 각각 제거한다.
