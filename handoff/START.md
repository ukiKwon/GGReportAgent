## 2026-12-16(수) 전체 세션 정리(c0) — 가장 먼저 읽기
- 오늘 4개 세션 커밋 모두 푸시됨, 미커밋 코드 없음(아래 블록들의 '204 미커밋' 주의는 지난 상태 — 204는 1576a91f로 커밋).
- 서버를 띄울 때: MySQL 116 적용 확인(NEXT 204 ①) → mvn package → 8080(마무리 시점 8080 꺼져 있었음).
- 204에 남은 검토: qa·security(1576a91f)·design_history '공고 기간' 장. 그다음 205 서버 설계(아래 저녁 블록).

## 2026-12-16(수) 저녁 목표 지정 소관 팀 세션 마무리 — 먼저 읽기
- 커밋 49a3046f·432c4a3c·430d40c1 + 마무리(주석·라벨 정리). **서버 변경 → mvn package → 8080 IntelliJ 재기동**(config 키 ggreport.bid-target.team-scope.enabled, DB 변경 없음). 시험 안내: docs/시험안내/2026-12-16_1400_main_목표지정소관팀_시작버튼안내.html, 1700_main_목표환산_종류필수.html.
- 첫 일: NEXT 205 '다음 한 걸음' ① — 사용자 결정 받음(Q2 타 팀 목표 변경 차단·Q3 종류 표준 목록·Q6 관리자만 채움). backend-dev(opus) 서버 설계부터(설계는 이번 세션에서 시작하지 않음). 화면 전체 시험 21건 실패는 다른 세션 204 작업 중 상태라 무관.
- 나중에 물을 질문: Q1·Q4·Q5·Q7(NEXT 205).
- 주의: 다른 세션의 204(공고 기간·NoticeRound*·SubmitDue 등) 미커밋은 건드리지 않음.
- 근거: handoff/2026-12-16_summary.md '목표 지정 소관 팀' 절, security 430d40c1 검토 보고(handoff/agents/security/ 12-16 최신).

## 2026-12-16(수) 오후 main 2차 마무리 — 태그 결정 (먼저 읽기)
- 커밋 7bec8aa6(kb-verified.js 기사 근거 '국민은행 수성' 3곳에 '[검색 추정]' 임시 태그) + 시안 docs/design/2026-12-16_출처태그_시안.html. 화면·서버 변경 없음.
- 사용자 결정(12-16): 공고 시기는 기준 표시 안 함(206 P6 닫힘) / eminwon은 옛 PC에서 실행(209) / '검색 추정'='뉴스 기사' → 이름 '뉴스 검색'(노랑), '[AI 추정·뉴스 기사]' → '[AI 추정]'(파랑).
- 다시 물을 질문(NEXT 210): ①기사 근거만인 곳 '국민은행 확정' 칩 A 그대로/B '수성 추정' 구분 ②시안 색 승인 → 승인되면 frontend/data 문구 일괄 교체 + 시험 갱신.
- 이어갈 일 나머지는 아래 12-16 블록(NEXT 208·211·212, 206 표본 집계).

# 다음 세션 시작점 (항상 최신 1개 — 덮어쓴다)

## 2026-12-16(수) 오후 94261a 세션 마무리 — 먼저 읽기
- 한 일: 공고 기간(시작·마감·미정)·담당자 확인·'공고 진행 중인 기관' 문구. 서버 구현·시험 완료(mvn 4732건, 실패 1건은 InstitutionImportApiTest — 205 쪽에서 고침). **로컬 MySQL에 116이 아직 적용 안 됐을 수 있음** → `node kgi-ggreport-web/tools/db/apply-mysql.mjs --status` 로 116 '대기'면 옵션 없이 실행(비밀번호 입력은 사용자) → 8080 재기동. 칸이 없으면 공고 상태 기록 조회·저장이 500.
- 첫 일: NEXT 204 읽기(화면 구현 상태·시험 명령). 화면 시험 `node --test "frontend/test/*.test.js"`(PATH에 /c/dev/node/node-v22.23.4-win-x64).
- 사용자에게 다시 물을 질문(못다한 것): ①담당이 아닌 영업 직원이 적은 마감일이 남의 금고 건 공식 마감이 되는 범위(지금 최소선=확인 창+담당자 쪽지만 넣음. 좁히기: 활성 담당·팀장·부장만 / 소관 팀만) ②제안 준비 현황 목록의 '입찰 예정일'(행 순서)에도 기록 마감 쓸지(지금 안 건드림, 표기는 '공고 예정일'로) ③P6 마지노선은 다른 세션 결정으로 닫힘(공고 시기 기준 표시 안 함, 위 main 2차 블록) ④AI 추정 비교군: 법원은 곳 수로 셀지 공고 묶음 수로 셀지(NEXT 206) ⑤미정 묶음 안내 받는 사람·주기·켜는 시점(NEXT 207 권장안 있음, 사용자 확정 아님).
- 이어갈 일 순서: 204 마무리(화면 구현 검수·qa·security 재확인·design_history 전/후 장·시험 안내) → 207(미정 이름·묶음 안내) → 206(AI 추정, 표본 부족 주의).
- 근거: handoff/2026-12-16_summary.md `## Session 오후`, NEXT 204·206·207, docs/design/2026-12-16_공고기간_시안.html.

## 2026-12-16(수) main 기관 입찰일정·선정 결과 갱신 — 먼저 읽기
- 커밋 f86698a8·8bc68366·7d824034(frontend/data 3개 + 시험 4건, 화면 시험 3178 통과). 서버 변경 없음 → Ctrl+F5만. 시험 안내 docs/시험안내/2026-12-16_1200_main_기관입찰결과갱신.html.
- 정한 것(사용자 12-16): 원문 없는 값은 출처에 '[AI 추정·뉴스 기사]', 행안부 CSV는 '행정안전부 지방재정365'(API는 주관 기관 위치), 못 찾으면 '담당자 확인 필요', 약정 2027 이후는 '2026 회차 대상 아님'.
- 이어갈 일: ①NEXT 208 나라장터 개찰·낙찰 재수집 → data-auditor 비지자체 대조 ②NEXT 209 eminwon(이 PC 인증서·시간 초과) ③NEXT 210·211 planner(확신도 칸·낡은 레코드 자동 종료) ④NEXT 212 행안부 자료 매년 갱신 절차. 206 표본 집계(data-auditor)도 지금 가능.
- 다시 물을 질문: 206 P6(공고는 만료 몇 달 전) · Q-2026-11-19-47(기사로만 '국민은행 유지'의 표시) · eminwon 옛 PC 실행(NEXT 209).
- 주의: 다른 세션의 204 미커밋(noticerec.js·NEXT 204)은 건드리지 않음. 206 서버 설계·207은 204 커밋 뒤.
- 근거: handoff/agents/data-auditor/2026-12-16_*.md(조사 22건), handoff/agents/pm/ 12-16 푸시 전 정리, handoff/2026-12-16_summary.md `## Session 마무리(main)`.

## 2026-12-15(화) 14:20 c4 세션 마무리 — 먼저 읽기
- 커밋 b6aa0cb9(apply-mysql L01·L03 검사 수정)·f5c07f04(원격 병합)·6c89f29c(로컬 시드 L05 공공기관팀 대리 F 4826153)·b711e1dd·7317125b(NEXT 202 보류)·마무리 커밋(README 로컬 시드 문단). 서버 코드 변경 없음. git 전역 사용자 이름 ukiKwon 고정.
- 첫 일: MySQL 3306 → `node kgi-ggreport-web/tools/db/apply-mysql.mjs --status`. 사용자 PC는 L01·L03 '변경됨!', L04·L05 대기였음 → `--mark-local-seed L01,L03` 뒤 옵션 없이 실행했는지 확인, 안 했으면 다시 안내(docs/시험안내/2026-12-15_1110·1410_c4_*.html).
- 이어갈 일: NEXT 203(106 SCHEMA_PROBES 누락 + sqlList 이스케이프, backend-dev-write sonnet, 작음) → 아래 기존 순서(196 → 189·200 → 193·197·198·195 → 187…).
- 보류: NEXT 202 로그인 드롭다운(시연 단계 — 사번 입력 로그인으로 충분). 다시 열 때 '목록 범위·시범 운영 노출' 2문항부터(handoff/agents/planner/2026-12-15_1406_aa7f4ce8.md 5절).
- 근거: handoff/2026-12-15_summary.md `## Session 14:20 (c4)`.

## 2026-12-15(화) 낮 시작화면 사라짐·전산 표 세션(main) — 먼저 읽기
- 커밋 195da2c9·165de88d·574a9ae7·077b5284·f0386905. 서버 변경(Prep4Stages 등)이라 재빌드(mvn package)·8080 재기동 뒤 시험(docs/시험안내/2026-12-15_1100_main_전산표4단계.html — 사용자 '큰 특이사항 없음' 확인).
- 대기: NEXT 195(사용자 '대기') — 시작화면이 가끔 사라지면 재현 때 주소창 값(#/home 여부)을 받아 E·B 확정. 시험 안내 docs/시험안내/2026-12-15_1030_main_시작화면탭보강.html.
- 이어갈 일: ①NEXT 200 qa P3(handoff/agents/qa-verifier/ 12-15 ab60fb20) ②NEXT 200 선택 최적화(countActiveItAssign 일괄·can_view=false 가림) ③195 보조(/menus 재조회 실패 시 탭 유지, app.js:359 계정 전환기 확인). 201(다른 세션)과 app.js·index.html 겹치면 그 커밋 뒤.
- 이 세션 질문은 모두 닫힘(전산팀장 상세 질문 포함). 다시 알릴 것은 195 재현 요청뿐.
- 근거: handoff/2026-12-15_summary.md `## Session 마무리`, handoff/agents/pm/ 12-15 마무리 보고.

## 2026-12-15(화) 09:00 스켈레톤 세션 — 먼저 읽기
- 커밋 b6e4d85b·bb2e5541·8a059263·2a6d8d19·24c87c95 푸시. **24c87c95는 서버 변경 → mvn package → 8080 재기동**(DB 변경 없음). 사용자 시험: docs/시험안내/2026-12-15_0735·0800·0805·0900_스켈레톤_*.html.
- 다시 물을 질문: Q-2026-12-15-it-lead-open-detail — 전산팀장이 대시보드에서 진행 중인 팀원 건 상세를 열지(ⓐ열어 줌·읽기 전용 새 판정+security / ⓑ닫아 둠). NEXT 200.
- 이어갈 일: NEXT 200 qa-verifier 독립 검토·화면규칙 반영(handoff/agents/planner/2026-12-15_0129_a68a26c7.md 10절), NEXT 198 후속(handoff/agents/qa-verifier/2026-12-15_0740_acd64eaa.md). 근거 summary ## Session 09:00.


## 2026-12-15(화) 08:00 snrnd PC → 다른 PC에서 이어 감
- 브랜치 kgi-report-web-dev. 이 마무리에서 PUSH-GATE(security 상 0·하 3 / design-reviewer 막음 없음 / cleaner / pm) 뒤 푸시(다른 세션 스켈레톤 198 커밋 포함). 병합 안 함.
- 근거: summary handoff/2026-12-15_summary.md `## Session 08:00`, PM 보고 handoff/agents/pm/ 12-15 08시대(a5e44d3d).

### 0. 첫 일
1. git pull → 원격에 이 마무리 커밋이 있는지 확인.
2. MySQL 3306 → `apply-mysql.mjs --status`로 109·110·111·113·114·**115·L04** 적용 확인(snrnd PC는 사용자가 115·L04 적용함). 116은 아직 없음(196 재설계 뒤 생김).
3. config 키 이름 대조 → mvn package → 8080.
4. 196 Q1·Q2는 답 받음(둘 다 권장 ⓐ, 12-15 08시) — 바로 1-1로.

### 1. 이어갈 일 (PM 순서)
1. 196 backend-dev(opus) 설계 보완(handoff/agents/planner/2026-12-15_0753_ac18f2eb.md 7절 + handoff/agents/security/2026-12-15_0741_afb478ef.md S1~S9, 바탕 handoff/agents/backend-dev/2026-12-15_0734_a37e3856.md) → security → -write·116(③ UPDATE는 로컬 정리 SQL로) → qa → 화면규칙 반영(planner 8절) → design-reviewer → 프런트.
2. 답을 기다리는 동안(병렬): 189 수집기 보완(security P2 순서·P3 원격 가드, NEXT 189) 뒤 지자체 기관장 경력 재적재 + data-auditor 대조 / 200 design-reviewer 전산용 표 시안·사용자 등록 팝업 A안 규격(handoff/agents/planner/2026-12-15_0129_a68a26c7.md, handoff/agents/design-reviewer/2026-12-15_0131_a2cde625.md 6-1절).
3. 200 서버(backend-dev opus) — 196 커밋 뒤(같은 서버·target).
4. 193 빈 표 A안·197 해제 단추(frontend-dev-write) — 198 세션 끝난 뒤(frontend/js 겹침). 근거 handoff/agents/planner/2026-12-14_2343_abb18e80.md 3·4절.
5. 그 뒤: 187 → 188 → 194·192 한 회차 → 183·180 → 190 → 191(NEXT 각 항목 '자세히').

### 2. 답 대기 질문
- 196 Q1·Q2 답 받음(ⓐ·ⓐ): 디자이너 확정본도 팀장까지만, 목표 건 기본 담당자 = 목표 결재를 올려 승인받은 사람. 정본 history 끝.
- 사용자 손 작업: 마포 기관장 카드 옛 괄호 경력 2줄(2007·2008)을 영업팀장 계정(이영업)으로 무효 → docs/시험안내/2026-12-15_0125·0215·0110 다시 확인(NEXT 199).
- 장부 answered 4건(Q-2026-12-15-user-register-popup·it-dash-scope·it-dash-columns·it-plan-menu)은 NEXT 200 반영 커밋 뒤 done.
- 금요일(12-18) 주간 보고 때 pm이 장부 open 98건·appliedRef 빈 answered 전체 분류.

### 3. 오늘 정한 것 (다시 묻지 않음)
- 결재선: 최종 제출본=영업팀장까지, [제안 준비완료]=팀장→부장. 영업 단독 건은 최종 제출본 줄로 바로. 병합=영업 담당(디자이너 건은 결재 없이 넘김). 영업 작성 담당 후보=사전준비 담당자로 지정된 사람. 담당자 기본값: 관심 건=시작한 본인, 목표 건=결재 받은 사람(정의 Q2).
- [확정본 수정 결재] 단추 이름. 기간 없는 수집 경력은 '미상'·맨 뒤.
- 결재 중 이사회 자료가 있으면 개최일·시작 시간도 잠금(c94d81c2). 작성 중 자료는 보관한 채 비대상 허용. 디자이너(다른 팀 건) 배정 승인=지자체팀장.
- 작성 담당자 배정은 선택(1단계 끝 = 작성기한). 확정 팝업: 공고 전이면 한 문장, [시작하기][취소].
- 전산 대시보드: 본인 배정 건(전산팀장은 팀원 건까지), 전산용 짧은 표, 연관 업무=기관 사업계획. 사용자 등록=팝업 A안.

### 4. 주의
- 전체 mvn과 8080은 같은 target/. 196·200 서버 작업은 차례로. VSCode Java 언어 서버가 target/test-classes에 낡은 클래스를 쓰면 'Unresolved compilation' — 그 .class 지우고 소스 touch.
- 7184fd82·999d25f5(C2·C3)는 옛 설계 — 196 재설계가 그 위를 고친다.
- 주말 고침 기록은 docs/시험안내/2026-12-11_1100_main_시나리오시험_발견.html 한 곳.
- 정본 답: handoff/agents/history/2026-12-14_밤3_사용자답_빈표·재알림·추측표기·기관정보출처.md(끝이 최신).
