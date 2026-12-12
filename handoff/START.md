# 다음 세션 시작점 (항상 최신 1개 — 덮어쓴다)

## 2026-12-13(일) 08:10 snrnd PC — 이 절부터
- 브랜치 kgi-report-web-dev. 원격보다 약 22커밋 앞섬(18:00 자동 마무리에서 PUSH-GATE 뒤 푸시). 8080 = 7b720eb5.
- 근거: PM 순서 handoff/agents/pm/ 의 12-13 아침 보고(최신), 지난 START는 handoff/archive/START_2026-12-10.md.

### 1. 이어갈 일 (PM 12-13 순서)
1. 178/179 마감 한 바퀴 — 서버(goal_change_mode·TargetUiIds prep_detail/proposal_check·제안서 확인 institution_id), 화면('사전준비 승인' 정리·[제안서 작성하기] 임시 단추 제거·작업함 빈 상태·design 0039 F4~F6). 근거 handoff/agents/design-reviewer/2026-12-13_0039_af0a3017.md, handoff/agents/backend-dev/2026-12-13_0013_a2ff804c.md.
2. 병렬: 164 ReDoS(handoff/agents/security/2026-12-11_*_a71d8400.md 4절), planner 문서(179 security F4, 00_공통 45행, backend 0013 7절 팀 결정, 규칙 충돌 7건 질문 문안).
3. NEXT 176 2차(기관 상세 띠 하나로) — handoff/agents/frontend-dev/2026-12-12_2334*.md 6절, design-reviewer 2026-12-12_2342.
4. 18:00 전 PUSH-GATE(security·pm·cleaner·design-reviewer).
- 답 오면: 주요 일정 F2·F3·F6(handoff/agents/security/2026-12-13_0145_a9209025.md) 서버 한 바퀴, 머리 띠 달력 범위.

### 2. 답 대기 질문
- Q-2026-12-13-exec-attend-multi: 본부장이 여러 명인가(본부장 칸 덮어쓰기).
- Q-2026-12-13-calendar-scope: 머리 띠 월 달력도 부장·본부장에게 전체로?
- DB 105 각 PC 적용 결과(apply-mysql.mjs --status).

### 3. 오늘 정한 것 (다시 묻지 않음)
- 모든 부장(기관영업·기관사업·기관IT개발부)·본부장 = 대표와 같은 주요 일정 목록, 범위 밖 줄 칸 제한, 부장 칸 자기 부서만, 표시 '일정 범위'(7b720eb5·4a157abe).
- 작업함 작업 = 배정 결재 승인 때(영업 작업 함께, 관심 건 없음). 관심 건 [제안 준비완료]·배정 → '목표 기관 결재 먼저' 팝업. 이름표 '관심 기관 → 목표 결재 중'.
- 계정 이름 숫자(1대리~19부부장), 안내 띠 A안, 기관 상세 '다음 한 걸음' 줄 삭제.

### 4. 주의
- 주말 고침은 docs/시험안내/2026-12-11_1100_main_시나리오시험_발견.html 한 곳에 상태 갱신(10분 크론).
- 전체 mvn과 8080은 같은 target/ — 시험 뒤 재기동.
