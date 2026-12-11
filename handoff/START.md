# 다음 세션 시작점 (항상 최신 1개 — 덮어쓴다)

## 2026-12-11(금) 18:20 snrnd PC 마무리 — 다른 PC에서 이 절부터
- 브랜치 kgi-report-web-dev, 오늘 커밋 전부 푸시. 기록: handoff/2026-12-11_summary.md `## Session 18:20`. 지난 START(미해결 상기·불변 목표·PC별 환경)는 handoff/archive/START_2026-12-10.md.

### 0. 다른 PC 시작 절차 (main, 묻지 않고)
1. `git fetch` → `git pull`. 같은 NEXT 항목을 두 PC가 잡지 않는다.
2. MySQL: `netstat -ano | grep :3306`, 꺼져 있으면 `C:\dev\mysql-start.cmd`.
3. DB(사용자, 비밀번호): `node kgi-ggreport-web/tools/db/apply-mysql.mjs --status` → 098·099까지 적용(095·096도 없으면). DB 먼저, 서버 나중.
4. 8080은 깨끗한 worktree(`../_gg_build`)에서 HEAD WAR 빌드 → war를 scratchpad로 복사 → kgi-ggreport-web에서 `java -jar`.
5. 환경 점검(CLAUDE.md 3절).

### 1. 이어갈 일 (순서, 근거는 NEXT 같은 번호)
1. 요구사항 파악 `docs/요구사항 파악/index_2026-12-11.html`(밀린 금요일 몫, 병렬).
2. bae9900b 실화면 확인(영업 담당 계정) — NEXT 172.
3. NEXT 170 금액 표+DB 100 — handoff/agents/backend-dev/2026-12-11_1652_a12e3d2a.md.
4. NEXT 172 서버 후속(잠금 순서, backend-dev opus) — handoff/agents/security/2026-12-11_1537_a9ad5c73.md.
5. NEXT 159 제안 이력(security 재확인부터) → 160 → 163 → 161(DB 101, 단독) → 164·158.
- 병렬(planner): 168 화면별 표, 163 진입 길, 탈락 건 협약 자료, 160 1·2금고 정의.

### 2. 다시 물을 것
- NEXT 171: '다음 확인일' 뜻, 협약 주기 관리 범위.
- Q-2026-11-24-82: 옛 PC 월요일 공고 자동 수집 실행기(다음 12-14 09:00).

### 3. 오늘 정한 것 (다시 묻지 않음)
진행 띠는 사용자가 예시를 줄 때까지 보류(169) / 목표·관심은 상세 머리 띠, 대시보드 열 없음 / 잠금 문구에 '푸는 방법' 없음, 단추는 [잠금 해제] / 금액 표 이관 안내 문구 없음 / 은행별 보유현황 B+C+A / 시험 계정 A대리~H과장.

### 4. 주의
- 매퍼 XML 편집 뒤 속성 사이 공백 확인. 전체 mvn과 Playwright는 한 번에 한 세션.
