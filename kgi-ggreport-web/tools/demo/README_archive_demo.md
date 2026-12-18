# 기관 아카이브 검색 — 시연 데이터 적재·삭제 (archive_demo_load.py)

시연 때 '기관 아카이브 검색'이 보여 줄 가상 기록(담당자 메모 80건, 이사회 회의록 4회기, 예시 답 3개)을 **서버 API로만** 넣고, 필요하면 '[시연 가상]'으로 시작하는 것만 골라 지운다. 표준 라이브러리 python 3.8+ 하나로 돈다. 처음 보는 PC에서 아래 순서대로 하면 된다.

- 자료: `archive_demo_data.json`(메모 80·회의록 4·승인안 칸 값 — 문안은 planner 보고서 `handoff/agents/planner/2026-12-18_1658_a8e5d3ad.md` 6-1·6-2를 그대로 옮김, 한 글자도 바꾸지 않음), `archive_demo_answers.template.json`(같은 보고서 5절 예시 답, 기관 ID 자리는 `<기관이름>`).
- 모든 본문은 `[시연 가상]`으로 시작한다. 승인안 세트 이름도 `[시연 가상] …`이다(삭제 때 시연 것만 가려내려고).
- 서버·DB는 **localhost만** 허용한다(원격·운영 호스트는 도구가 거부). 기록 시각은 서버가 적는 실제 입력 시각이다 — 이야기 날짜는 본문 '(가상 일자 MM-DD)'로만 있다. 그래서 시연에서 **기간 거르기는 쓰지 않는다**.
- 사번 X-Emp-No 자기신고만 쓴다(비밀번호·토큰 없음). DB 비밀번호는 backup·purge에서만 묻고 mysql 임시 옵션 파일로만 넘긴다.

## 0. 먼저 — 도구 자체 시험(서버·DB 불필요)

```sh
python kgi-ggreport-web/tools/demo/archive_demo_load.py --selftest
python -m unittest discover -s kgi-ggreport-web/tools/demo -p "test_archive_demo_load.py"
```
자료 JSON의 형식, `[시연 가상]` 접두, 500자 이하, 작성 역할(영업·팀장만), 회의록 화자·회의일, 예시 답의 인용 문구·숫자를 검사한다. 통과 문구: `selftest 통과: 메모 80건, 회의록 4회기 …`.

## 1. 시연 PC에서 다음 주 순서

저장소 루트에서 실행한다(PowerShell 또는 cmd). PATH에 python이 없으면 `py -3`으로 바꾼다.

| 순서 | 할 일 | 명령·방법 | 기대 |
|---|---|---|---|
| 1 | **DB 백업** | `python kgi-ggreport-web/tools/demo/archive_demo_load.py backup` (비밀번호 묻기, 비어 있으면 엔터. mysqldump를 못 찾으면 `--mysqldump "C:\…\mysqldump.exe"`) | 홈 폴더에 `ggreportdb_backup_날짜시각.sql` 생김(저장소 밖). 되돌리기: `mysql --default-character-set=utf8mb4 ggreportdb < 그 파일` |
| 2 | **121 적용** | `node kgi-ggreport-web\tools\db\apply-mysql.mjs --status` 로 121이 대기인지 보고 `node kgi-ggreport-web\tools\db\apply-mysql.mjs` (README §5-3, 이미 손으로 적용한 DB는 `--baseline` 먼저) | 121(ARCHIVE_QUERY…) 적용됨. 서버는 DB 먼저 나중 |
| 3 | **서버 기동·전제 확인** | 8080 서버를 띄운다. 이 PC에 제안 사전준비 건이 있는 기관(한국부동산원·서울특별시교육청·인천교통공사·한국도로교통공단·해양환경공단·한국연구재단·국민연금공단·성북구·동양미래대학교)이 있어야 한다. 없으면 `seed_demo_progress.py --inst "기관이름"`으로 건부터(README.md 참고) | 계획 출력에서 '건너뜀'이 적다 |
| 4 | **적재 계획(dry-run)** | `python kgi-ggreport-web/tools/demo/archive_demo_load.py load --inst-map J=임시지자체이름` (`--apply`가 없으면 읽기만) | 기관별로 새 메모 수·막힘·건너뜀·합계가 나온다. 아래 '계획에서 볼 것' 확인 |
| 5 | **적재(apply)** | 계획이 맞으면 같은 명령에 `--apply --backup-done` (필요하면 `--prepare-stages` — 아래). 확인 질문에 y | 기관별로 메모·표 칸·회의록이 올라가고 마지막에 `실패 0건` |
| 6 | **예시 답 파일** | `python kgi-ggreport-web/tools/demo/archive_demo_load.py answers` | `src/main/resources/archive-demo-answers.demo.json`(과 `target/classes` 복사본) 생성, 못 찾은 기관 목록 |
| 7 | **설정 키 3개** | 서버 `config/application.properties`(git 미추적)에 아래 3줄을 넣고 서버 재기동 | 재기동 로그에 'archive demo-answers disabled' 경고가 없다 |
| 8 | **Ollama** | `ollama list`로 이 PC에 받은 모델 이름 확인 → 같은 설정 파일의 `ggreport.llm.ollama.model`(필요하면 `…models`)에 그 이름을 그대로 넣는다. 이번 단계는 LLM 연동이 없어 `ggreport.archive.llm=false`(예시 답·발췌 답만) | 모델 키가 `ollama list` 이름과 같다 |
| 9 | **확인 질문 3개** | 아래 '확인 질문' | Q1~Q3이 예시 답(DEMO)으로 나온다 |
| 10 | **되돌리기** | 아래 'purge' | 시연 가상 데이터만 삭제 |

### 설정 키 3개(7단계)

```
ggreport.archive.enabled=true
ggreport.archive.demo-answers=true
ggreport.archive.demo-file=classpath:archive-demo-answers.demo.json
```
`demo-file`은 `classpath:`만 허용된다(서버 규칙). 키가 하나라도 빠지면 정본 빈 파일(`archive-demo-answers.json`, 항목 0개)을 읽어 예시 답이 안 나온다. 내부망 DB(Oracle·JNDI)에서는 켜도 서버가 강제로 끈다.

**예시 답을 별도 파일(`….demo.json`)로 둔 이유**: 정본 `archive-demo-answers.json`은 빈 틀로 커밋돼 운영 WAR에 들어간다. 이 PC의 DB에서 나온 기관 ID가 든 파일을 정본에 덮어쓰면 PC마다 다른 값이 커밋되고 운영 빌드에 섞일 수 있다. 별도 파일은 시연 PC에서만 만들고 설정 키 `demo-file`로 지정한다. **이 파일은 커밋하지 않는다** — 도구가 `git check-ignore`로 보고 무시되지 않으면 `.gitignore`에 `kgi-ggreport-web/src/main/resources/archive-demo-answers.demo.json` 한 줄을 더하라고 알린다. `mvn clean`을 하면 `target/classes` 복사본이 사라지니 그때는 6단계를 다시 한다.

### 계획에서 볼 것(4단계)

- **건너뜀**: 이름이 DB에 없거나 겹치는 기관, 사전준비 건이 없는 기관, 담당자를 못 찾은 기관. 임시 지자체(J)는 `--inst-map J=기관이름`을 주지 않으면 건너뛴다. 못 찾는 기관은 예시 답에서 `institution_id` 키가 빠진다(기관을 가리지 않는 답).
- **끝난 건(탈락·협약 완료)은 메모·승인안을 쓸 수 없다**: 서버가 409 `CASE_CLOSED`로 막는다(`PrepWriteGate`). 인천교통공사가 이미 '탈락'이면 계획에 `막힘 — 끝난 건 … 대안: 회의록만 올린다`로 나오고 회의록(M3)만 올라간다. 이때 인천교통공사 메모는 안 올라가지만 예시 답 Q1~Q3은 인천교통공사 메모를 쓰지 않으므로 영향이 없다. '선정'(결과 입력만 된 건)은 끝난 건이 아니라 메모가 올라간다. 건 상태가 `IN_PROGRESS·APPROVAL_PENDING·WRITABLE·WRITING`이 아니어도 막힌다.
- **준비 필요**: 단계의 개최 여부가 '대상'이 아니거나(대상 아님·아직 모름) 위원회 개최일자가 비어 있으면 승인안을 못 만든다. 도구는 기본으로는 건드리지 않고 계획에 `준비 필요`를 낸다. `--prepare-stages`를 주면 개최 여부를 '대상'으로, 개최일자는 '미정'으로 바꾼다(`seed_demo_progress.py`가 만든 건은 5·6단계가 '대상 아님'이라 이 옵션이 필요하다). **대시보드 구간·진행률이 바뀔 수 있으니** 12-17 대시보드 구간을 정해 둔 건이면 영향부터 확인한다.
- **회의록**: 그 건의 이사회 자료(`/board-materials/of-case`)가 이미 있어야 올라간다. 없으면 `막힘 — 이사회 자료가 아직 없음`. 영업 담당자(활성 담당)만 올릴 수 있다. 서버 가림 규칙이 본문을 바꾸면 그 회의록은 올리지 않고 어느 순번이 바뀌는지 알려 준다.
- **팀장 메모**: 팀장 사번은 기본 `5640327`(팀장 C)이다. 다른 담당자(성북구·동양미래대학교 등)는 담당자를 건에서 찾아 쓰고 팀장은 같은 기본값으로 가정하니, 다르면 `--lead-of 영업사번=팀장사번`. 팀장이 그 건을 읽는 자기 팀 팀장이 아니면 서버가 403으로 막고 그 메모에서 단계가 멈춘다.

### 확인 질문 3개(9단계)

대리 Z(1655734) 또는 팀장 C(5640327)로 로그인해 '기관 아카이브 검색'에서 **기관 거르기를 먼저 고른 뒤** 예시 질문 버튼(또는 그대로 입력)을 쓴다. 질문에 '가상'·'시연'을 쓰지 않는다(모든 기록에 들어 있는 낱말이라 전부 걸린다).

| 기관 | 질문 | 기대 |
|---|---|---|
| 한국부동산원 | 한국부동산원 출연금 28억과 30억 중 어느 쪽이 맞나요? | 예시 답(DEMO) 3문장: 위원회 28억 승인 ↔ 이사회 간사 30억 보고 ↔ 원문 대조 필요, 인용 메모·회의록 |
| 국민연금공단 | 국민연금공단 가산금리는 왜 여러 번 바뀌었나요? | 예시 답: 0.13 → (0.11 참고안) → 0.12 절충안 |
| 서울특별시교육청 | 서울특별시교육청 이사회에서 금리 조건은 어떻게 정해졌나요? | 예시 답: 위원회 0.12 승인, 이사회 0.10 제안을 의장이 0.12 유지로 정리 |

답이 발췌 답(EXTRACT)으로만 나오거나 DEMO_HIDDEN이면: ① 설정 키 3개와 재기동, ② 그 기관 인용 기록이 실제로 올라갔는지(계획을 다시 돌려 '새 메모 0건'이어야 함), ③ 보는 계정이 메모와 회의록을 **둘 다** 볼 수 있는지(회의록은 올린 영업 담당과 그 팀장만 본다)를 본다. 인천교통공사가 끝난 건이면 Q3의 메모 인용은 서울특별시교육청 것이라 영향이 없다. 서울특별시교육청이 끝난 건이면 Q3 메모 인용(B4·B5)을 다른 기관 건으로 옮겨야 한다.

### 화자 이름표 주의

회의록 화자(의장·간사·이사 갑·을·병)는 서버의 화자 라벨 어휘(`SpeakerLabels`)에 없어(의장·간사 없음, '이사 갑'의 갑은 번호가 아님) **라벨로 붙일 수 없다**. 그래서 '참석자 1~5'(의장1·간사2·갑3·을4·병5)로 올라가고 본문은 그대로다. 검색·예시 답은 본문만 쓰므로 영향이 없다. 화면에 비슷한 직함이 보이게 하고 싶으면 `--approx-labels`(위원장·담당자·이사 1·2·3 — 뜻이 어긋나니 시연 설명에 쓰지 않을 때만)를 쓴다.

## 2. 다시 돌리기·이어서 돌리기

`load --apply`는 서버를 먼저 읽어 이미 있는 승인안 세트·같은 본문 메모·같은 제목 회의록은 건너뛴다. 중간에 멈췄으면 같은 명령을 다시 돌리면 이어서 한다(메모는 서버에 같은 본문이 있는지로 가린다). 적용 기록(journal)은 홈 폴더 `.ggreport_archive_demo_journal.json`(저장소 밖, 본문 없음). 자료 JSON을 고치면 지문이 달라져 멈추니 `--journal`로 새 파일을 준다.

## 3. 삭제(purge) — '[시연 가상]'만

```sh
python kgi-ggreport-web/tools/demo/archive_demo_load.py purge          # 개수만 출력, 삭제하지 않음
python kgi-ggreport-web/tools/demo/archive_demo_load.py purge --yes    # 개수를 확인한 뒤에만
```
- 메모·승인안 표·회의록에는 지우는 API가 없다(메모는 쌓기만, 회의록 삭제는 소프트). 그래서 번호 없는 SQL(mysql CLI, localhost만)로 지운다. 비밀번호는 묻고 임시 옵션 파일로만 쓴다. DB 이름에 prod·stg가 들어가면 거부한다.
- 삭제 대상: 본문이 `[시연 가상]`으로 시작하는 메모 / 이름이 `[시연 가상]`이고 시연 아닌 메모가 없는 승인안 세트와 그 행(개정 포함) / 제목과 **모든 발언**이 `[시연 가상]`으로 시작하는 회의록과 발언·요약·공개범위·수정 이력. 먼저 SELECT로 개수와 예시를 보여 주고 `--yes`가 없으면 아무것도 지우지 않는다. 한 트랜잭션이다.
- 지우지 않는 것: 시연 표시 없는 메모·세트·회의록(개수를 '손대지 않음'으로 보여 준다), 감사·접근 기록(`BOARD_MINUTES_LOG`·`BOARD_MINUTES_ACT`, 승인안 감사 줄), 검색 질의 기록(`ARCHIVE_QUERY*`). 시연 데이터가 질의 기록을 남겼다면 질문 글이 거기 남는다 — 필요하면 DBA 정리 쿼리(121 파일 머리말)로.
- 건이 만든 부수 변화(개최 여부 '대상', 개최일자 '미정')는 purge가 되돌리지 않는다. 필요하면 화면에서 되돌리거나 백업(1단계)을 복원한다.
