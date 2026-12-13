# 다음 세션 시작점 (항상 최신 1개 — 덮어쓴다)

## 2026-12-13(일) 21:10 snrnd PC — 이 절부터
- 브랜치 kgi-report-web-dev. 원격보다 약 70커밋 앞섬 — 오늘 밤 PUSH-GATE(security 막음 없음·cleaner·pm 끝) 뒤 푸시. 못 했으면 첫 일로 푸시(병합은 하지 않음).
- 근거: PM 순서 handoff/agents/pm/2026-12-13_2105_abd536b5.md(5·7절), 지난 순서 handoff/agents/pm/2026-12-13_1158_a6b5e74c.md.
- 8080 = d79d27ed war(그 뒤 화면 변경 1a92a705는 Ctrl+F5).

### 1. 이어갈 일 (PM 2105 순서)
1. 제안 이력 첫 조각(목표 건 읽기 전용 목록·상세) — 서버 설계를 backend-dev(opus)에 **다시** 맡긴다(12-13 설계 에이전트가 서버 오류로 결과 없이 끊김). Q1~Q4 답 포함. 규칙 docs/화면규칙/제안 이력.md, NEXT 159. → security → -write → design-reviewer(목록 규격) → frontend → qa.
2. 180 ②③⑤ — 근거 handoff/agents/qa-verifier/2026-12-13_0818_a36b64e4.md, handoff/agents/security/2026-12-13_0814_af9bf9e7.md(같은 설계 회차에 함께).
3. 183 ① 서버 설계(R2 목표 결재 대기를 공고 단위로, R9 ♥ 연결 이동, 답 뒤 R5) — handoff/agents/planner/2026-12-13_1817_ad4387db.md 3·7·9절, NEXT 183.
4. 182 샘플 약정 정리 방법(사용자 1110 시험 끝난 뒤 쓰기) — handoff/agents/planner/2026-12-13_0949_a586ecfb.md, handoff/agents/data-auditor/2026-12-13_1202_ab8d8a6c.md.
5. 176 3차(prep.js, 183 화면보다 먼저) — handoff/agents/frontend-dev/2026-12-12_2334_a3193fb3.md 6절, handoff/agents/design-reviewer/2026-12-13_0846_ab1d7c01.md.
6. 작은 것: 164 ReDoS, 174 SCHEMA_PROBES 061(커밋 여부 먼저).
7. 그 뒤 159 1a(DB 097) → 183 ②(관심 건-공고 연결·♥ 해제 창·[관심] 단추·지난 이력 팝업 화면).
- 보안 이월(막음 아님): 협약 주기 수정 범위(P1), 시드 사용자 009가 운영 경로(P2) — handoff/agents/security/ 12-13 20시대 보고.

### 2. 답 대기 질문 (장부 handoff/questions.json)
- Q-2026-12-13-goal-team-scope: 공고 하나의 목표 = 회사 전체 1개(권장)인지 팀마다인지.
- Q-2026-12-13-goal-watch-coexist(+watch-goal-after-peer): 같은 공고 목표 진행 중 관심 건 허용 여부(권장: 막음).
- 문구·팝업 4개: stop-confirm-wording('사전' 빼기), watch-empty-wording, history-popup-single(1건 펼침/바로 열기), history-popup-wording('작성하던').
- 시안 확인: docs/design/2026-12-13_지난이력팝업_시안.html (f0a067b5).

### 3. 오늘 정한 것 (다시 묻지 않음)
- 세는 단위 = 입찰 공고 1건(공고마다 팀 목표 1 + 사람마다 관심 1, 제안 준비 현황도 같음).
- 제안 준비 중 ♥ 해제 → 관심 중단 창. 다시 시작 = 새 건 + 시작 전 '지난 이력' 팝업 [관심 n]·[목표 n](0건 흐림, 펼침, 읽기 전용) — 화면규칙 a9e4b3cf.
- 중단 단추 상태별 4종·협약 무산(2719e506), 확인 창 한 문장(ed0fb9ec), 비활성 이유 동사(1a92a705). 제안 이력은 목표 건부터. IntelliJ SDK = JDK 8(이미 설정됨).
- 13곳 약정(2027-01-01·번호 2)은 샘플 — 단계 규칙 아닌 데이터 정리 문제.

### 4. 주의
- 각 PC DB 103·106·107 적용(apply-mysql.mjs --status), 다른 PC 095.
- [샘플] 3건 중단은 사용자 1110 시험 끝난 뒤.
- 전체 mvn과 8080은 같은 target/. PC 여유 메모리가 적으면(IntelliJ 실행 중) 전체 mvn 포크가 죽는다 — 12-13 밤 사례, 단독 실행은 통과.
- 주말 고침은 docs/시험안내/2026-12-11_1100_main_시나리오시험_발견.html 한 곳에(10분 크론).
