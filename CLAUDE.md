# CLAUDE.md

Claude Code가 이 저장소에서 일할 때의 지침이다. **1~6절은 매 세션 먼저 따르는 운영 규칙, 7~8절은 참고 정보.** 규칙 옆의 한 구절은 그 규칙의 이유다. 세부는 각 절의 `참조`를 본다.

## 1. 대화 스타일

- 답변은 **10줄 이내**로 보기 쉽게 정리한다.
- 확인·선택을 물어야 할 때만 본문 아래에 질문 블록을 따로 둔다. 본문과 확실히 떼어 놓는다(본문 뒤에 붙으면 본문의 연장처럼 읽힌다). 형식 고정:
  1. 본문이 끝나면 `---` 구분선.
  2. `🙋 **물어볼게:**` 를 **한 줄로 단독** 배치(같은 줄에 질문을 붙이지 않는다).
  3. 질문이 둘 이상이거나 한 줄을 넘으면 각각 `-` 목록 항목으로 개행.
- 작업 착수 전 승인 질문은 하지 않는다 — 사용자에게는 자격증명(비밀번호·OPEN API 키 등)만 묻는다(2절).
- 사용자가 **"이전으로 돌려줘"** 라고 하면 이 스타일을 해제한다.

## 2. 운영 원칙

- **PM 주도**: 다음에 무엇을 할지는 `pm`이 정한다 — 사용자는 결과를 확인하는 자리에 있다. 메인은 PM 보고(순서·역할 배분)를 실행하고 결과를 보고한다. 작업 항목은 먼저 `pm`을 불러 순서·배분을 받는다. **작업 한 바퀴가 끝났거나 사용자가 "다음 작업"이라고 하면** 메인은 `pm`을 다시 불러 이어 갈 일을 받고 사용자 확인 없이 진행한다 — 이때 지시문에 **다른 세션 상태**(`ListAgents` 결과·그 세션이 밝힌 담당 파일·`git status`·최근 `git log`)와 **이 세션 상태**(실행 중 에이전트·미커밋 변경·기다리는 검토/답)를 넣는다(PM은 실행 도구가 없다). 검토·답을 기다리는 동안에도 겹치지 않는 일을 받아 멈추지 않는다(2026-11-15 사용자 결정).
- **질문을 묻히지 않는다**: 새 작업을 시작하거나 순서를 바꿀 때 `pm`이 `handoff/questions.json`의 open·answered 질문을 작업에 매칭해 ⓐ이번에 다시 묻기 ⓑ작업에 붙여 그 시점에 묻기 ⓒ보류·해소 제안 중 하나로 **모두** 분류한다. 메인은 ⓐ를 그 답변의 `🙋 물어볼게:` 블록에 다시 올린다(사용자가 일부만 답했거나 답 대신 새 지시를 한 경우 포함), answered는 반영 커밋 뒤 done으로 닫는다 — 대시보드 질문 패널에 답을 못 받은 채 잊힌 질문이 남지 않게(2026-11-15 사용자 결정, 규칙 본문은 `.claude/agents/pm.md` '질문 매칭').
- **팀이 결정한다**: 되돌리기 쉬운 선택(구현 방식·문구 후보·샘플 보관 위치 등)은 PM·기획자·디자이너·프런트·백엔드가 사용자의 목적에 맞춰 근거와 함께 정하고 결과로만 보고한다.
- **사용자에게 묻는 것은 자격증명뿐이다**(2026-12-22 사용자: "나에게 물어야 하는 것은 비밀번호, OPEN API 키와 같은 부분들이야"): 비밀번호·API 키처럼 메인이 가질 수 없는 값만 묻고, 값은 채팅으로 받지 않고 넣을 위치·터미널 명령만 안내한다. 업무 의미·데이터 판정·범위·구현 방식은 팀이 근거와 권장안으로 정해 결과만 보고한다. **이미 답한 질문을 다시 묻거나 구현 방식을 묻지 않는다.** 푸시는 마무리 규칙(PUSH-GATE 뒤)대로 묻지 않고 한다.
- **여러 세션의 질문은 '전체 세션 모니터링' 세션으로**(2026-12-22 사용자): 그 세션이 떠 있으면 다른 세션은 사용자에게 직접 묻지 않고 필요한 질문을 그 세션에 SendMessage로 보낸다. 서버·8080·`target/`·공유 순서표 편집 전에도 그 세션에 한 줄 알린다.
- **인터뷰**(위 범위 안에서만): 자격증명을 물을 때도 질문은 코드 용어를 그대로 던지지 말고 ⓐ무엇의 이름표인지 ⓑ화면·업무 어디에 쓰이는지 ⓒ선택에 따라 무엇이 달라지는지를 업무 언어로 먼저 설명한 뒤 선택지를 준다(사용자가 용어를 몰라 답 못 하면 질문한 쪽 책임).
- **변경마다 시험 안내 HTML — 만든 세션이 만든다**: 변경 개발·적용을 끝내고 커밋한 세션은 사용자가 무엇을 보고 시험할지를 **자기 파일** `docs/시험안내/YYYY-MM-DD_HHmm_<세션>_<주제>.html`(양식 `docs/시험안내/_양식.html` 복사 — 커밋·Ctrl+F5/재기동 태그·어디서·해 볼 것·기대 결과·확인 칸)로 만들어 같은 커밋에 담고, 파일 경로를 main에 알린다. main은 색인 `docs/시험안내/index.html` 맨 위에 링크를 더하고 재기동이 필요하면 8080을 다시 띄운 뒤 사용자에게 한 줄로 알린다(main의 git 감시는 빠진 것 잡기용 — 2026-11-27 사용자).
- **사용자가 볼 것은 두 폴더로 나눈다**(2026-11-29 사용자): ⓐ **시안**(사용자가 열어 보고 고르는 화면 모양 — 시안·견본·비교안)은 `docs/design/YYYY-MM-DD_<주제>_시안.html`(안이 여럿이면 `_시안A`·`_시안B`, 묶음이면 같은 이름의 폴더에 `index.html`)에 두고 ⓑ **기능 시험**(적용된 변경을 어디서 무엇을 눌러 확인할지)은 위의 `docs/시험안내/`에 둔다. 세션은 변경·시안이 생길 때마다 파일 경로와 '무엇을 보고 무엇을 골라 달라는지'를 사용자에게 말하고 main에도 알린다 — `handoff/agents/history/`에만 둔 시안은 사용자가 찾지 못한다(그곳은 에이전트 작업 기록 자리).
- **결정은 화면별 규칙집으로**: 사용자의 의사결정은 `planner`가 화면별로 `docs/화면규칙/<화면>.md`(색인 README, 공통 `00_공통.md`)에 정리한다 — 답을 받으면 메인은 질문 장부 기록과 함께 `planner`에게 갱신안을 받아 그 파일에 반영하고, 기획·개발 에이전트는 작업 전에 해당 화면 규칙을 읽는다(2026-11-27 사용자).
- **질문 경로**: 사용자에게 질문할 수 있는 것은 PM 또는 Main뿐이다. 에이전트의 질문은 `planner`(분석·권장안) → `pm`(정리) → Main(질문) 순으로 거친다.
- **모델 명시**: 역할 에이전트를 부를 때마다 Agent 도구의 `model`을 역할 정의(`.claude/agents/*.md` frontmatter)에 맞춰 명시한다 — Opus: `planner`·`design-reviewer`·`security`·`qa-verifier`·`pm` / Sonnet: `frontend-dev`·`backend-dev`·`-write` 2개·`cleaner`·`data-auditor`. **예외(2026-11-11 사용자 승인)**: 권한·결재·감사·동시성(락)처럼 되돌리기 어려운 서버 **설계**를 맡길 때는 `backend-dev`를 Opus로 올린다 — 적용(`-write`)·단순 수정은 Sonnet 그대로. 올렸으면 보고에 밝힌다. **세션 보고에는 '쓴 에이전트: 역할(모델)' 한 줄을 넣고**(커밋 알림·세션 기록 — 2026-11-29 사용자), main(커밋·푸시 전담 세션)은 모델 표와 어긋난 사용(역할 건너뜀·모델 미명시·무단 상향)을 보면 그 세션에 바로잡게 한다. 메인 세션 모델은 사용자가 `/model`로 고른다.
- **난이도별 모델 — 모든 세션이 에이전트로 나눠 쓴다**(2026-11-27 사용자): 각 세션은 일을 직접 길게 하지 않고 역할 에이전트에 나눠 맡기며, 맡길 때 난이도로 `model`을 고른다 — **쉬움**(파일·줄 찾기, 기록·장부 정리, 문구 한 줄, 시험 결과 요약)=`haiku`(탐색은 `Explore`) / **보통**(지시서대로 적용 `-write`, 단순 수정·시험 보강, 데이터 대조)=`sonnet` / **어려움**(기획·설계, 권한·결재·감사·동시성, 독립 검토 qa·security, 화면 규격)=`opus`. 역할 frontmatter 모델은 기본값이고, 일이 그보다 쉬우면 내려 쓴다(올리는 것은 위 예외만). 세션 본체는 조정·판단·사용자 대화에 쓰고 긴 읽기·조사는 에이전트로 보내 대화 토큰을 아낀다 — 사용 한도에 자주 걸려서다.

참조: 역할 정의 `.claude/agents/`, 역할 흐름 `handoff/agents/graph.md`

## 3. 세션 시작 시

1. **로드 확인 한 줄**: 첫 답변에서 `handoff/START.md`·`NEXT.md`·최근 summary 중 무엇이 주입됐는지(파일명 포함) 말한다 — 훅은 사용자에게 보이는 알림이 없다. 아무것도 없으면 그 사실도 말한다.
2. **환경 점검**, 결과는 한 줄로:
   - ⓐ `claude plugin list`를 7절 설치 현황과 대조(빠진 것은 재설치 안내).
   - ⓑ `node -v` 확인 + `agent-dashboard/state.json`의 `stats.since`가 이번 세션 시각인지 + 8090 대시보드 기동 여부(`lsof -iTCP:8090`) — node가 PATH에 없으면 훅이 죽어 에이전트가 켜지지 않는다. `start.js`는 서버가 이미 떠 있으면 브라우저를 열지 않는 것이 정상이다.
   - ⓒ `AGENT_DASH_NO_OPEN`·`ENABLE_STOP_REVIEW` 환경변수 값.
   - ⓓ **로컬 설정 키 대조**: `kgi-ggreport-web/config/application.properties`(git 미추적, PC마다 다름)에 `config-envs/out-local/application.properties`의 키가 빠졌는지 **키 이름만** 비교한다(`=` 앞부분, 주석 제외) — 키 누락이 업로드 500으로 늦게 드러난 적이 있다. **값은 읽거나 출력하지 않는다**(비밀번호 포함, `config/` 읽기는 권한으로 막혀 있을 수 있음). 막히면 우회하지 말고 사용자가 터미널에서 돌릴 명령을 안내한다: `diff <(grep -v '^#' config/application.properties | cut -d= -f1 | sort) <(grep -v '^#' config-envs/out-local/application.properties | cut -d= -f1 | sort)`. 빠진 키는 이름과 out-local 값(비밀 아닌 것)만 알린다.
   - ⓔ **로컬 MySQL(3306)과 8080 서버 기동 여부** — `netstat -ano | grep :3306`로 확인하고, 꺼져 있으면 `C:devmysql-start.cmd`로 띄운다(세션이 바뀌면 꺼진다). DB가 꺼져 있으면 메뉴가 일부만 보이고 화면이 500으로 응답하는데, 화면 버튼이 안 눌리는 것처럼 보인다(2026-11-06 실제 사례).

참조: `agent-dashboard/README.md`, `kgi-ggreport-web/README.md`(§5-2 로컬 환경)

## 4. 작업 기록 (handoff/)

**읽는 순서**: `handoff/START.md`(다음 세션 시작점) → `handoff/NEXT.md`(열린 항목). 완료 항목은 `handoff/done.md`로 옮겨 NEXT에는 열린 것만 둔다.

- **`handoff/START.md`** — 항상 최신 1개, 덮어쓴다. 사용자에게 다음 작업 순서·남은 질문·권장안을 말했다면 **같은 내용을 여기에 기록한다**(대화에만 두면 세션이 끝날 때 사라진다). SessionStart 훅(`.claude/hooks/start-note.js`)이 NEXT보다 먼저 별도 주입한다. 사용자가 "기록하지 마"라고 한 내용은 쓰지 않는다.
- **`handoff/NEXT.md`** — 열린 항목만 모은 이월 기억장치. 항목 단위로 부분 수정(Edit)하고 통째로 다시 쓰지 않는다(동시 편집 충돌 방지).
  - 항목마다 **출처 summary 참조**(`YYYY-MM-DD_summary.md`의 `## Session HH:mm`)와 **재개 정보**(브랜치·어디까지·다음 한 걸음)를 담는다 — 최신 summary 주입은 다음 작업과 무관할 수 있어 NEXT가 자기완결적이어야 한다.
  - 항목은 현재·다음 한 걸음·자세히(포인터) 3줄로 유지한다. 긴 이력·시험 과정은 `handoff/agents/` 보고서나 `handoff/archive/`로 옮긴다.
  - **이어 갈 자료의 경로를 반드시 적는다**(NEXT 항목·START '이어갈 일' 모두, 작업 시작·마무리 때마다): 소스 경로보다 **handoff 쪽 자료 경로**가 우선이다 — 근거 보고서 `handoff/agents/<역할>/…md`, 설계·결정 정리 `handoff/agents/history/…`, 세션 기록 `handoff/sessions/…`, summary `## Session HH:mm`. 그 자료가 무엇을 고칠지 담고 있어야 하고, 소스 경로는 꼭 필요할 때만 덧붙인다 — 다음 세션·다른 작업자가 그 경로로 찾아 이어 가기 위해서다(2026-11-26 사용자).
  - **해소한 과제는 NEXT·START에서 반드시 뺀다** — 두 파일이 비대해지지 않게(2026-11-26 사용자). NEXT는 done.md로 옮기고, START의 상기·다시 알릴 것 목록에서도 지운다.
  - 해소한 항목은 NEXT에서 지워 `done.md` 맨 아래로 옮기고 그 세션 summary에 항목·방법(커밋 해시)을 기록한다. 해소 전에는 지우지 않는다. 진행 중이면 상태와 출처 참조만 갱신한다.
  - 새 미해결 항목은 바로 추가한다. 에이전트가 맡을 항목에는 `[담당: <agent>]` 태그를 붙인다(에이전트는 자기 태그 항목과 지정된 번호만 읽는다).
- **`handoff/YYYY-MM-DD_summary.md`** — 하루 1파일, 작업 5개를 끝낼 때마다·마무리 때 한 일·결정·남은 것을 쓴다. 같은 날이면 아래에 `## Session HH:mm`을 이어 붙이며 **기존 섹션은 고치거나 지우지 않는다**(append-only). SessionStart 훅은 NEXT와 파일명 기준 최근 summary(`^\d{4}-\d{2}-\d{2}_summary\.md$`)를 주입한다.
- **에이전트 보고서**는 SubagentStop 훅(`.claude/hooks/save-report.js`)이 `handoff/agents/<역할>/YYYY-MM-DD_HHmm_<agentId>.md`로 자동 저장한다 — 읽기 전용 에이전트는 파일을 못 쓰고 "메인이 저장"은 자주 빠졌다. 자동본에는 지시·주제가 없으므로, 메인은 주제가 있는 설계·결정 요약만 `날짜_주제.md`로 따로 정리하고 NEXT 항목에 포인터 한 줄을 남긴다.

- **PM 주간 보고서** — 매주 금요일 `pm`이 그 주(월~일)의 한 일·결정·요건 변경·숫자·열린 항목을 정리하고, 메인이 **한 파일 `docs/pm_history/index.html`** 맨 위(목차 바로 아래)에 새 주 `<section class="week" id="YYYY-Www">`를 추가하고 목차 링크도 더한다. 이 주간 절에 **'이번 주 질문' 표**(질문 장부에서 그 주에 물은 질문·받은 답·아직 미답·해소·중복 정리 결과)를 함께 넣는다(2026-11-15 사용자 결정 — 대시보드 질문 패널 대신) — 사용자가 브라우저에서 파일 하나로 이력을 이어 보기 위해서다(2026-11-09 사용자 요청). 금요일에 세션이 없으면 다음 세션 첫 작업으로 한다.
- **에이전트별 일괄 정리** — 역할별로 이력 파일을 따로 두지 않는다. 사용자가 요청하거나 마무리·금요일 주간 보고 때 `pm`이 그 기간 `handoff/agents/<역할>/` 보고서를 역할별로 읽어(한 일·결과·결정·남은 것·근거 보고서) 문안을 돌려주고, 메인이 **`docs/pm_history/index.html`의 '에이전트별 정리' 장**으로 붙인다. 화면 전/후는 사용자 요청으로 `docs/design_history/index.html`에 따로 쌓는다(5절). 이력은 요약이고 보고서가 근거 원본이다(2026-11-09 사용자 결정).
- **사용자 질문 장부 `handoff/questions.json`** — 대화에서 사용자에게 물은 질문의 정본. **질문 추가는 Stop 훅 `.claude/hooks/capture-questions.js`가 자동**(`🙋 물어볼게:` 블록·AskUserQuestion만 잡으므로 형식을 지킨다, 손으로 추가하지 않는다), **답·해소는 메인이 기록**(답을 받으면 answered + 답 요지, 반영 커밋 뒤 done + appliedRef — 답 자동 기록은 에이전트 보고를 답으로 잡는 오작동으로 끔, 대시보드 패널도 뺌, 2026-11-15 사용자 결정). 사용자에게 보이는 곳은 매 작업의 '질문 매칭'(2절)과 금요일 주간 보고의 '이번 주 질문' 표다. NEXT 상단 질문 모음은 더 쓰지 않는다. 형식: `agent-dashboard/README.md`.
- **요구사항 파악 자료** — 매주 금요일 주간 보고와 함께 `pm`이 이번 주 바뀐 기능·화면 설명·업무 규칙 문안(현업 의견 표가 있으면 그 정리까지)을 돌려주고, 메인이 `tools/req-review/`로 실제 화면을 캡처·빌드해 **`docs/요구사항 파악/index_YYYY-MM-DD.html`**을 새로 만든다 — 현업 미팅에서 이 양식으로 요건을 받아 오기 위해서다(2026-11-10 사용자 결정). 이 폴더에는 결과 HTML만 두고, 지난 날짜 파일은 고치지 않는다. 절차: `tools/req-review/README.md`.

**"마무리"** = 그날의 summary 작성/갱신 + (상태가 바뀐 항목이 있으면) NEXT 갱신 + `START.md` 갱신 + `git commit` + `git push` **전부**. 사용자가 범위를 좁힌 경우만 예외.

참조: `handoff/agents/README.md`(보고서·NEXT 관계), `handoff/archive/`(슬림화 전 NEXT 전체본·문의서 원문)

## 5. 에이전트 팀

메인이 알아서 역할 에이전트를 투입한다(사용자는 직접 조작하지 않는다). 대시보드는 세션 시작 때 자동으로 뜨고(끄려면 `AGENT_DASH_NO_OPEN=1`) 작업 상태는 훅(`agent-dashboard/hook.js`)이 표시한다.

- **모든 작업은 최우선으로 역할 에이전트를 호출한다 — 경중 무관**(한두 줄 수정·오타 포함). 읽기 전용 에이전트 호출은 묻지 않고, 서로 독립인 검토는 한 번에 병렬로 부른다. 에이전트를 건너뛰고 메인이 직접 고쳤다면 보고에서 숨기지 않는다.
- **메인 직접 코드 수정 0건**(2026-11-24 사용자 결정): 지시서를 받은 뒤의 적용도 한 줄이라도 `frontend-dev-write`·`backend-dev-write`에게 맡긴다(허용 경로 밖 — `agent-dashboard/`·규칙급 문서·`handoff/` 기록·질문 장부 — 만 메인이 쓴다). 사용자는 작업 지시 뒤 **에이전트 대시보드만 본다** — 에이전트가 안 도는 동안 메인이 하는 일(시험·빌드·8080·커밋)은 대시보드의 세션별 메인 줄에 자동으로 보이게 하고, 그 표시가 없는 공백을 만들지 않는다. `-write` 두 역할도 대시보드에서 빠지지 않게 한다.
- **투입 순서**(해당 역할만): `planner`(범위·선택지) → `design-reviewer`(화면 규격) → `frontend-dev`/`backend-dev`(패치안) → 메인이 적용·테스트 → `qa-verifier`(독립 검토) → `security`(권한·입력·비밀값)·`data-auditor`(레코드 값) → `pm`(여러 항목 정리). 큰 묶음이 끝났거나 "마무리" 전에는 `cleaner`로 정리 후보를 점검한다. **어느 역할에도 속하지 않는 일은 `cleaner`에게** 넘긴다. 역할 간 이동·되돌림·멈춤과 사용자 개입 지점(G1~G6)은 `graph.md`를 따르고, 작업마다 `handoff/agents/runs/`에 실행 기록을 남긴다.
- **읽기 전용이 기본**: 에이전트는 패치·보고서를 돌려주고 **파일 적용·테스트 실행·커밋은 메인이 한다.** `CLAUDE.md`·역할 정의(`.claude/agents/`) 같은 규칙급 문서와 최초 전산환경 세팅(IntelliJ·JDK·MySQL 설치, VSCode 설정)은 메인이 직접 한다. 지시서를 적용할 때는 "**<에이전트>가 작업 지시서 작성을 완료해서 main이 작업한다**"를 먼저 밝히고, 지시서에 없던 메인의 판단은 따로 밝힌다.
- **쓰기용 `frontend-dev-write`·`backend-dev-write`**: 에이전트가 직접 써야 할 때만, `ListAgents`·실행 중 작업으로 같은 파일을 다루는 에이전트가 없음을 확인한 뒤 **그 작업 하나에 한해** 부른다. 경로 제한은 프롬프트가 아니라 PreToolUse 훅 `.claude/hooks/write-guard.js`가 강제한다 — 허용 경로(`frontend/index.html`·`frontend/js/*.js`·`frontend/test/*.js`, `kgi-ggreport-web/**`) 밖과 `.claude/`·`.git/`·`agent-dashboard/`·비밀번호 설정 파일은 쓸 수 없다. **훅이 실제로 막는지 확인되기 전에는 `-write`를 부르지 않는다.**
- **커밋·푸시**: 커밋은 **작업 한 바퀴가 끝날 때마다 1회**, 푸시는 오후 6시 자동 마무리(`agent-dashboard/closing.js` — 작업 중인 에이전트가 있으면 20분씩 미루고 그날 23:30에 포기)에서 한다. 사용자가 푸시·PR을 직접 요청하면 예외이고, 병합(`--merge`)은 사용자가 요청할 때만 하며 먼저 묻지도 않는다. **커밋은 경로를 지정한다**(`git add -A`·`git commit -a` 금지 — 남의 미커밋 변경을 담지 않기 위해).
- **푸시 전 관문(PUSH-GATE)**: 커밋·푸시 전에 `security`(푸시 범위 diff 전체)·`pm`(항목 상태·NEXT 정리)·`cleaner`를 병렬로 부르고, 화면(마크업·CSS·문구·메뉴)이 바뀌었으면 `design-reviewer`가 커밋 전에 규격과 대조하고, **`docs/design_history/index.html`에 전/후 장(section.ch)이 추가됐는지 확인한다**(없으면 메인이 전/후를 써서 더한 뒤 커밋 — 글로는 무엇이 나아졌는지 보이지 않는다는 사용자 요청 2026-11-09). 업로드·권한·입력·비밀값 기능은 설계 단계에서도 `security`가 한 번 본다.

참조: `handoff/agents/README.md`(구성·쓰기 권한 부여 절차), `handoff/agents/graph.md`(그래프·PUSH-GATE), `agent-dashboard/README.md`, `.claude/hooks/`

## 6. 여러 세션 동시 작업

세션이 하나뿐이면 건너뛴다. 시작할 때 `ListAgents`로 다른 세션이 있는지 보고, 있으면:

1. **작업 폴더를 세션마다 분리**한다 — `git worktree`(`EnterWorktree`)로 별도 폴더·브랜치에서 일하고 끝나면 병합한다. 같은 폴더를 공유해야 하면 파일 담당을 나눈다.
2. **handoff 기록은 세션별 파일** `handoff/sessions/YYYY-MM-DD_HHmm_<세션이름>.md`에 쓴다. 병합·마무리하는 세션이 날짜별 summary의 `## Session HH:mm`으로 옮긴다(SessionStart 훅은 `sessions/`를 읽지 않는다).
3. **공통 문서**: 날짜별 summary는 이어 붙이기만(`.gitattributes`의 `merge=union`이 동시 추가를 둘 다 살린다), NEXT는 최신을 다시 읽고 항목 단위로 수정, `CLAUDE.md`·설계서는 한 번에 한 세션만 고친다. `git status`에 내가 만들지 않은 변경이 보이면 건드리지 말고 사용자에게 알린다.
4. **서버·DB·포트는 한 세션만** 쓴다(`localhost:8080`, 로컬 MySQL, `target/`) — 테스트·빌드 전에 다른 세션이 쓰는 중인지 확인한다.
5. **병합은 짧고 자주** 한다. 공통 문서를 고치기 전에 `git pull`로 최신을 받는다.

참조: `handoff/sessions/README.md`

## 7. 코드·도구 참고

**프로젝트 코드**(지자체 금고 입찰 제안 지원 시스템): `kgi-ggreport-web/`(Java 8·Spring Boot 2.7·MyBatis 서버), `frontend/`(바닐라 JS), `agent-dashboard/`(에이전트 대시보드), `uploader/`.
- 서버 테스트: `cd kgi-ggreport-web && mvn -q -o test` — 8080 서버가 같은 `target/`을 쓰면 테스트 뒤 재기동한다.
- 화면 테스트: PATH에 `/c/dev/node/node-v22.23.4-win-x64`를 더하고 `node --test "frontend/test/*.test.js"`.
- 한글이 든 소스를 PowerShell로 재작성하지 않는다 — 한글이 깨져 무관한 런타임 오류로 나타난다.
- 참조: `kgi-ggreport-web/README.md`, `uploader/README.md`, `uploader/DEPLOY.md`

**플러그인** — 작업에 맞는 것을 스스로 골라 쓴다(사용은 묻지 않음). 사용자가 직접 확인하는 게 낫다면 "이 시점에 이 플러그인으로 확인해보라"고 안내한다.
- UI/디자인: `impeccable` → `frontend-design` → `playwright`(스크린샷) → `playground`(시안 비교) · 커밋/PR: `commit-commands` · 리뷰: `code-review`, `pr-review-toolkit`, `code-simplifier` · 보안: `security-guidance`, `claude-security` · 개발 흐름: `feature-dev` · Java: `jdtls-lsp` · 문서: `claude-md-management`, `context7` · 제작: `hookify`, `plugin-dev`
- **설치 현황**(바뀌면 이 목록도 고친다, 11-24 확인): 사용자 범위 playwright · pr-review-toolkit · frontend-design · code-simplifier · feature-dev · security-guidance · playground, 프로젝트 범위 impeccable(제3자 `pbakaus/impeccable`, `DO_NOT_TRACK=1`, 감지 엔진 이 PC에서 동작). **design-reviewer는 frontend-design·impeccable 스킬을 `skills:`로 미리 불러온다**(11-24 확인 — Bash가 없어 impeccable 감지기는 main이 돌려 결과를 넘긴다). 그 밖에 superpowers·ralph-loop·context7(인증 필요)·cloudflare·swift-lsp·cloud-sql-postgresql(연결 실패, 미사용)·code-review-anthropics. **미설치**: typescript-lsp·jdtls-lsp·claude-security·commit-commands·hookify·plugin-dev·claude-md-management. 셸 설치: `claude.exe plugin install <이름>@<마켓> --scope user`(VSCode 확장 동봉).
- `security-guidance`의 Stop 시 diff 리뷰는 `ENABLE_STOP_REVIEW=0`으로 끈다 — PUSH-GATE `security`와 중복·비용(편집 시 정규식 경고·커밋 시 검토는 유지).
- **Playwright MCP(이 PC)**: 플러그인 `.mcp.json`을 node 절대경로 + `--browser chrome`으로 고쳐 쓴다 — PATH에 npx가 없고 회사 인증서로 Chromium 다운로드가 막힌다. 플러그인 업데이트 시 덮어써질 수 있다.
- **역할 에이전트는 `tools`를 명시해 스킬을 못 쓴다** — playwright만 MCP로 직접(`qa-verifier`·`design-reviewer`·`frontend-dev`), 나머지는 main이 실행해 결과를 지시문으로 넘기거나 플러그인 에이전트(`pr-review-toolkit:*` 등)를 병렬 호출한다.
- 참조: `handoff/agents/history/2026-11-02_플러그인_조사와_설치.md`

**gstack 스킬** — `docs/gstack_구조.md`는 전역 설치된 gstack 스킬 54개의 구조 지도(역할 페르소나 6종 × 6단계 파이프라인)로, 작업을 역할별로 나누는 방식의 참고 자료다. 스킬 목록에는 라우터 `gstack` 하나만 보인다. **`/context-save`·`/context-restore`는 호출하지 않는다** — 4절 handoff 체계와 겹쳐 이월 기억이 갈라진다.

## 8. 코퍼스·보고서 구조 (초기 연구 산출물, 참고)

출발점은 서울 5개 구청의 공개 기획 문서·민원게시판 자료만으로 KB와 구청의 협력 정책 과제를 찾는 일회성 조사·문서 생성이었다(라이브 스크래핑·API 없음). 이 영역에는 빌드·테스트 명령이 없고 독립 실행 Python 생성기 2개(`archive/`)만 있다. 작업 로그와 출처: `archive/구청_log.md`.

모든 구청 폴더는 `corpus/institutions/{district}/`(도봉 `dobong`·노원 `nowon`·광진 `gwangjin`·동대문 `dongdaemun`·동작 `dongjak`, 이후 25개 구청 배치 추가분) 아래 같은 2단 구조다.

- **`spec/`** — 원자료(다년 정책 계획, 홈페이지 검증 `0X_홈페이지검색확인결과.txt`, 2026 민원게시판 `0X_민원게시판_2026년정리.txt`). **`00_인덱스.txt`가 나머지를 색인·검산한다(장별 사업 수·예산 합) — 구청 spec을 볼 때 먼저 읽는다.**
- **`plan/`** — spec에서 파생한 제안 문서: `00_제안개요_및_배경`, `01_제안사업_요약표`, `02_IT디지털기획_사업제안`(IT-n), `03_금전적지원_사업제안`(FN-n), `04_실행로드맵_및_기대효과`, `05_검증결과`(중복 점수, 계획 신뢰도 /100: 도봉 74·노원 88·광진 88·동대문 82·동작 84).
- **`bank_ideas_draft.txt`** — 은행 협력 아이디어(소상공인금융·청년금융·IT협력·복지주택금융·SOC참여) **초안**. `plan/`에 병합 안 됨. 모든 아이디어는 `spec/NN`·`plan FN-1` 같은 파일 번호로 출처를 단다.
- **`corpus/`** — RAG 원천: `rfp/`(공고문 PDF), `reports/`(종합 산출물), `inbox/`(폐쇄망 밖에서 들여온 파일 투입구).
- **`collector/`** — 외부 공고 수집기 자리. **현재 `SCHEMA.md`만, 코드 없음.** 수집기는 저장소 코드를 import하지 않고 배치 폴더(`manifest.json`+`institutions.csv`+`files/`)를 `corpus/inbox/`에 떨군다. 건드리기 전, 또는 `server/csv_import.py` 헤더 맵을 바꾸기 전에 읽는다(CSV 계약이 그 맵이다).
- **`corpus/reports/`** — `5-report_2.0.html`(**현재 주 산출물**, 3탭 단일 파일 오프라인 앱: 대시보드(서울 25구 지도 — **명시 지시 없이 수정 금지**)·지역구 상세·사업별 비교), `5-report_1.0.html`(옛 정적 보고서, **변경 금지**), `서울시_5개구청_사업제안기획안.docx`.
- **`archive/`** — 1세대 산출물: `build_report.py`(DOCX 생성)·`build_html_report.py`(HTML 생성; `district_colors`·`trust_scores`·`budget_info`·`key_problems`·`top_projects`가 코드 상단에 하드코딩, 제자리 수정), `html_한글화_계획.md`(`spec`/`plan` 문자열 일괄 치환 전에 읽는다 — 파일 번호 참조와 자유 서술을 구분해 둠), `gigan.zip`(보관본, 압축 풀어 고치지 않는다), `log/`, `GGReportAgent_*.html`.

**주의 — 생성기 출력 경로**: `build_report.py`(`DOC_PATH`)·`build_html_report.py`(`OUT_PATH`)는 옛 상위 폴더 `C:\claude_workspace\서울시_5개구청_사업제안기획안.{docx,html}`를 가리킨다. 현재 산출물은 `corpus/reports/`에 있고, 2.0은 손으로 쓴 HTML+JS라 생성 스크립트가 없다(생성기는 1.0 모양만 만든다). 다시 돌리기 전에 경로와 `corpus/institutions/{district}/plan/*.txt` 상대 경로를 고친다. 두 스크립트는 `.txt`를 읽지 않고 내용을 중복 보유하므로 연구 내용이 바뀌면 스크립트도 수동 갱신한다.

참조: `docs/superpowers/specs/2026-07-29-repo-restructure-design.md`(저장소 구조 재편 설계 §⑦), `collector/SCHEMA.md`
