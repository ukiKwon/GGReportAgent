# 다음 세션 시작점 (항상 최신 1개 — 덮어쓴다)

## 2026-12-11(금) 09:30 snrnd PC 마무리 — 다른 PC에서 이 절부터
- 브랜치 kgi-report-web-dev. 오늘 커밋 0800be72~6c218d8c와 마무리 커밋을 모두 푸시함. 기록: handoff/2026-12-11_summary.md `## Session 09:30`. 지난 START 전문은 handoff/archive/START_2026-12-10.md(미해결 이슈 상기·불변 목표·PC별 환경).

### 0. 다른 PC 시작 절차 (main, 묻지 않고)
1. `git fetch` → 다른 PC 푸시를 확인한 뒤 `git pull`. 같은 NEXT 항목을 두 PC가 잡지 않는다(12-05 사고).
2. MySQL: `netstat -ano | grep :3306`. 꺼져 있으면 `C:\dev\mysql-start.cmd`.
3. DB(사용자, 비밀번호): `node kgi-ggreport-web/tools/db/apply-mysql.mjs --status` → 남은 번호를 적용. **098(작업함 마지막 결재 결과)이 필요하다.** 이 PC는 적용 끝. 095·096도 그 PC에 없으면 적용. 097·099는 아직 파일 없음. DB 먼저, 서버 나중(없으면 작업함 500).
4. 8080은 **깨끗한 worktree에서 HEAD WAR 빌드**: 없으면 `git worktree add ../_gg_build --detach HEAD`. `mvn -q -o package -DskipTests` 실행 → war를 scratchpad로 복사 → main 폴더 kgi-ggreport-web에서 `java -jar`. 전체 mvn·화면 시험(`node --test "frontend/test/*.test.js"`)을 한 번 돌려 출발점을 확인한다.
5. 환경 점검(CLAUDE.md 3절 ⓐ~ⓔ). 설정 키 대조는 키 이름만.

### 1. 이어갈 일 (PM 순서 — 서버 쓰기는 한 줄로, 읽기 전용 일은 그동안 병렬)
1. **금요일 몫(12-11 미작성)**: pm 주간 보고 → docs/pm_history/index.html 새 주 절과 '이번 주 질문' 표. 장부 open 약 70건(11-16~19) 전수 분류 포함. 요구사항 파악 자료 문안 → docs/요구사항 파악/index_2026-12-11.html(tools/req-review/README.md). 읽기 위주라 아래 일과 병렬.
2. **NEXT 160 은행별 보유 현황**: 서버 설계 handoff/agents/backend-dev/2026-12-11_0804_a8b34f24.md(메모리 방식, GET /bank-holdings), 데이터 검수 handoff/agents/data-auditor/2026-12-11_0800_add11feb.md, 화면 규격 handoff/agents/design-reviewer/2026-12-11_0755_a8e5036f.md, 원자료 corpus/inbox/2026-12-11_lofin365_yearly/, 시안 docs/design/2026-12-11_은행별보유현황_시안A/B/C.html. 1·2금고 경계 정의는 planner가 병렬로 맡는다.
3. **NEXT 162 보안 F2·F6**(작업함 읽기 신원 검사, 승인 조직 범위): handoff/agents/security/2026-12-11_0231_a0f9a527.md. backend-dev는 opus로 올림(권한).
4. **NEXT 159 제안 이력·중단(DB 097)**: 설계 handoff/agents/backend-dev/2026-12-11_0101_adc79137.md(묶음 1a·1b·2·3), 결정 handoff/agents/history/2026-12-11_제안이력_중단결재_설계결정.md. 선행 조건인 '제안서 확인' 커밋은 0800be72로 끝. security 최종 재확인(handoff/agents/security/2026-12-11_0103_a0641a9c.md로 추정)부터 연다.
5. **NEXT 163 읽기 전용 작업함 화면**(부서장·본부장·대표): 162 뒤. 서버 범위는 060765f3.
6. **NEXT 161 시험 계정 이름 + DB 099**: 다른 쓰기 작업이 없을 때 **단독 한 바퀴**(시험 약 190줄). 근거 handoff/agents/pm/2026-12-11_0752_a9b8f6ee.md 7번.

### 2. 다시 물을 것
- **담당자 배정 입구 두 곳**(Q-2026-12-11-assign-entry): 기관 상세 [담당자 추가] 창과 '제안팀 구성·배정' 메뉴 둘 다 허용할지. 12-08 규칙 '이 메뉴 한 곳'과 충돌한다. 근거 handoff/agents/planner/2026-12-11_0754_a80cb380.md 6절 ②. 세션 첫 답변에서 묻는다.
- 162 착수 때: 작업함 읽기 막기를 지금 할지, SSO(NEXT 35)와 묶을지(Q-2026-12-11-task-read-guard).

### 3. 오늘 정한 것 (다시 묻지 않음)
은행별 보유현황 B(공략 판)+C(이어받기 띠)+A(지도 진입), 다른 은행 로고 없음 / 시험 계정 A대리~H과장, 나머지 I부터 / 작업함 전 부서 열람은 대표만, 본부장은 기관사업부 전산 작업 포함 / 관심 건은 ♥ 주인 혼자 / 붙임 자동 후보는 안 함, 제출서류를 못 찾으면 서류 칸 [행 추가](6c218d8c).

### 4. 주의
- 공유 .git/index는 뒤처진다 → 임시 인덱스(`GIT_INDEX_FILE`)로 경로를 지정해 커밋. NEXT·START는 통째로 add하지 않는다.
- 매퍼 XML 편집 뒤 속성 사이 공백 누락 grep. 전체 mvn과 Playwright는 한 번에 한 세션.
