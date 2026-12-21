## 2026-12-21(월) 밤 main — 12-23 시연 데이터 적재 완료 (가장 먼저 읽기)
- **일정 정정(사용자 12-21 23시)**: 12-22는 시연이 아니라 작업·환경 세팅 마감일이다(시연은 12-23). 12-21 밤 아카이브 백업 브랜치 병합 완료(aa41ecf8, 화면 3362·서버 5019 통과, 미푸시), 8080 재기동함. AI 답 속도는 exaone3.5:2.4b 시험 중(사용자 pull).
- **Q15 답(사용자 12-21 23시)**: 경기도시장상권진흥원·한국섬진흥원은 공공기관이라 대리 G 소관이 맞다 — 시연 10곳 그대로.
- **PC 구분(사용자 12-21 23시)**: 작업 PC 3대 = 자택PC·회사개발PC·회사시연PC. 12-22 마감 환경 세팅 대상은 **회사시연PC**. 대리 G 10곳 적재는 다른 PC에서 했고 자택PC(12-21 밤 이 세션) DB에는 없다(대리 Z 3건만) — 시연PC에서 처음부터 적재. 아카이브 AI는 ggreport.llm.ollama.enabled=true·models에 모델 포함이 있어야 켜진다(archive.llm 만으로는 LLM_OFF).
- **회사시연PC 세팅 순서표**: docs/시험안내/2026-12-21_2350_main_시연PC세팅순서.html (근거 handoff/agents/backend-dev/ 2026-12-21 23시대 보고). 확인 필요: apply-mysql --user ggreport 통과 여부, 4-6 순서, 미참여 4곳 --end stop 여부, 합격표 C12~C14 정의 위치.
- 이 PC DB에 대리 G(1655734) 공공기관 10곳 적재: 사전준비 1~7 완료 5곳(국민연금·도로교통·연구재단·서울교통·인천), 제안서 작성·제출 3곳(도로교통·인천·서울교통), 서울교통 협약 완료, 인천 탈락(신한은행 지정 — 첨부 글자검색 간접 근거), 미참여 5곳(부동산원·해양·디자인·경기상권·섬진흥원)은 위원회·PT '대상 아님'. 근거·절차: NEXT 222, seed_demo_progress.py 머리 설명, handoff/agents/backend-dev-write 12-21 보고, data-auditor a82016fd(인천·서울 선정 확인).
- 사용자가 터미널에서 할 일: ①`mysql -u … -p --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web/tools/demo/seed_fix_check_dates.sql`(팀장 확인일을 제출일로) ②관리자 계정 `…/seed_admin_account.sql` 후 `inst_pack_load.py --admin 9100001 …`(사업계획 13건). 결재 건너뛰기 설정(approval-skip)은 시드 후 끄고 재기동.
- **푸시 완료(12-21 밤)**: 시연 커밋을 원격 kgi-report-web-dev 에 올림(4ad8da93). 로컬에만 있던 아카이브 미푸시 커밋 5개(d77be3d3·25de5ef0·0139a1c7·ba4dcf61·2dbc4f8e·bc233e4b 포함)는 원격 브랜치 `backup/archive-local-12-21`에 보존 — 원격 archive 수정(4d418eb2 등)과 archive.js·archive.test.js·ArchiveLlm.java·기관 아카이브 검색.md·design_history 가 충돌하므로 아카이브 세션이 이 브랜치를 kgi-report-web-dev 에 합칠 때 충돌을 푼다. 다른 개발 PC: `git pull` 후 이어서.
- 시험: docs/시험안내/2026-12-21_2000_main_시연데이터_대리G.html. 시연 PC 재현은 같은 도구 순서(백업→inst_pack_load→seed P2..P10/--end).
- 남음: 서울교통·섬진흥원 공고문 확보(사용자 내려받기), 국민연금·연구재단 공고 전 칸 정책 확인, README_archive_demo.md 갱신(예시 질문 3개 교체), 8080 불안정 시 IntelliJ 오류 로그, 12-22 시연 PC 리허설(C1~C14).

## 2026-12-21(월) 저녁 main — 아카이브 '바뀐 이유' 답 마무리 (가장 먼저 읽기)
- 이어갈 일 전체(A~G): handoff/sessions/2026-12-21_1930_main_아카이브변경이유.md, NEXT 223.
- 첫 일: IntelliJ 서버 시험 순서 실행(ArchiveApiTest→ArchiveLlmTest→Text·QueryIntent·Settings→전체) — 마지막 보정은 한 번도 안 돌았음. 통과 시 재기동→design-reviewer 재점검.
- 최대 위험: LLM이 이 PC(CPU만 8GB)에서 120초 넘어 항상 시간 초과. 사용자 답 대기: `ollama pull exaone3.5:2.4b` 가능 여부, '서버 답 먼저·AI 문장 나중 교체' 채택 여부.
- 그 외: 샘플 메모 부서+직함·12-09 회의록 요약 정정, 끝난 건(한국부동산원 --end stop)은 적재 끝난 뒤 마지막, stash 정리, 푸시는 PUSH-GATE 뒤.

## 2026-12-21(월) 오후 main — 12-23 시연 마스터 계획 (가장 먼저 읽기)
- 계획·근거: NEXT 222(정본 요약), handoff/agents/planner/ 12-21 aa673d65(올해 건 10곳+ 선정표·현재→목표)·1334_ab6d4dcb(시나리오·재현 절차)·1320_a7d74c27, KB 대조 handoff/agents/data-auditor/2026-12-21_1330_a101caf4.md.
- 확정(사용자 12-21): 시연은 다른 PC(이 PC 리허설→같은 절차 재현)·대리 G 소관 공공기관 2026 건 10곳+(마감 지난 건 가능)·입찰공고문 확보·지연 0·제출 마감 위반 0·KB 사실 일치(내부 사실 = 12-20 답)·수치모델은 당행 미제출(종료)·나머지 권장안.
- 다시 물을 질문: Q14 사학연금 재공고 당행 제출 여부·Q15 경기도시장상권진흥원·한국섬진흥원 소관·Q17 도로교통 PT 날짜·Q8·Q10·Q11, 나라장터 신규 공고·개찰결과 확인.
- 이 PC 상태: inst_pack 11파일 정정 완료(미커밋), 공고문 수집 중(corpus/rfp/시연11곳 경기상권·섬진흥원·서울교통), 아카이브 메모 65건 적재·회의록 4회기 대기, 대리 G 건 7개 0/4. 미커밋: nav.js·시험·archive_demo_load.py.
- 함정: 결재선 1655734→5640327 수동 지정(안 하면 사전준비 시작 409), approval-skip은 시드 동안만, 적재 전 DB 백업, 나라장터 조회 한도, 옛 아카이브 교육청 '선정' 문구 적재 금지, llm-model은 ollama list 이름과 같게, PYTHONSAFEPATH(resume_demo_history.py 같은 문제 남음).

## 2026-12-21(월) 새벽 main — 기관 아카이브 AI 답 연결 (가장 먼저 읽기)
- 커밋(푸시 안 함): 0a477f1e(질문 해석 칩·선정 현황/사업계획·찾지 못함 답·README §7-10·화면규칙 입찰 공고 자료), fe89ee09(AI 답 연결·감사·은행 이름 검증·낱말 칩, security fable 조건부 가능).
- 진행 중: 로컬 config에 ggreport.archive.llm=true 넣고 재기동 → design-reviewer AI 답 실측(응답 시간·지어낸 값 대조). 결과 보고 handoff/agents/design-reviewer/ 2026-12-21 최신.
- 이어갈 일: ①AI 실측 결과 반영 ②NEXT 220 입찰 공고 기준 자료(공고 76파일 corpus/rfp/시연11곳/ 미커밋 — PUSH-GATE security가 올릴지 판단) ③NEXT 219 12-22 시연 PC 적재 ④PUSH-GATE(security·pm·cleaner·design-reviewer) 뒤 푸시 ⑤NEXT 221 구축요건정의서 v0.5 — 외부 회신 4건(정보보호·GEN AI·kbaas) 받아 v1.0(handoff/sessions/2026-12-21_0030_구축요건정의서.md).
## 2026-12-21(월) 오전 main — 아카이브 AI 예열·되묻기·검증 바로잡기, 모두 푸시 (가장 먼저 읽기)
- 이번 세션 기록: handoff/2026-12-21_summary.md `## Session 07:20`. 모두 푸시함(커밋 해시는 그 절).
- **먼저**: 사용자가 8080 재기동(서버 검증 코드 바뀜, 로컬 config에 archive llm-keep-alive=30m·llm-warmup=true·llm-num-predict=400·llm-top=4 있는지) → design-reviewer(opus)가 실측 a~h 같은 질문으로 재실측(근거 handoff/agents/design-reviewer/2026-12-21_0820_a4babba3.md 3절 표) + 사용자에게 8080 로그의 `archive-llm verdict`·`local-llm stats` 줄을 받아 남은 탈락 원인·시간 병목 확정(분석 handoff/agents/backend-dev/2026-12-21_0827_add1d4b7.md 4절 3·4번).
- **사용자에게 다시 물을 것**: ⓐ '발췌 먼저 보이고 AI 요약은 도착하면 덧붙이기'로 바꿀지(실측 AI 통과 1/6, 12~46초 대기 — 서버 설계 메모 backend-dev 0827 6절) ⓑ security N-2: '작년 금고 선정 결과는 X은행이며 지금도 유효합니다'를 허용할지(handoff/agents/security/2026-12-21_0832_ae320b45.md).
- 이어갈 일: ①위 재실측·결정 반영 ②데이터 확인(금고 약정 비고 [외화]/[원화] 형식, data-auditor)·출처 칩 '외화' 표시(디자인) ③되묻기 후보 순서·견본 기관(sample-*) 제외(기획) ④NEXT 219 12-22 시연 PC 적재 ⑤NEXT 220 공고 자료(76파일은 커밋됨, 배점표 구조화) ⑥NEXT 221 구축요건정의서(docx는 사용자 저장소 밖 관리, 외부 회신 4건 대기). 본 구축 AI는 다른 서버 req/res 방식(NEXT 221).

## 2026-12-20(일) 밤 main — 기관 자료 묶음·PT 담당자 (가장 먼저 읽기)
- 커밋: 0a5f91a4(대리 Z 공공기관 11곳 자료 묶음 JSON), c29c45fa(적재 도구 inst_pack_load.py·근거 주소·기관 ID), 2a767f0c(PT 담당자 추가·주요 일정 비고 열·DB 122). 푸시 안 함.
- 사용자 손 작업 대기: `cd kgi-ggreport-web && node tools/db/apply-mysql.mjs`(122 적용, 비밀번호 터미널 입력) → IntelliJ 8080 재기동. 그 뒤 main이 화면 확인(design-reviewer 실화면 대조) — 시험 안내 docs/시험안내/2026-12-20_2210_main_PT담당자비고.html.
- 답 대기: PT 담당자 후보에 전산팀원 포함 여부(지금은 관리자 권한 제외 때문에 전산팀 전원 빠짐, 권장: 전산팀 허용·개인 예외 관리자만 제외). 근거 handoff/agents/qa-verifier/2026-12-20_2151_afbd8e85.md P1-1.
- 막힘: 로컬 11곳 진행 건 만들기(seed_demo_progress.py --emp 4826153 --stage-all P5 --inst …)가 목표 지정 POST /bid-targets/changes 500. 응답에 원인 없음, 8080 로그는 IntelliJ 창. 시험 중 target/ 덮어써 서버가 어긋났을 수 있어 재기동 뒤 재시도 → 성공하면 inst_pack_load.py --sales 4826153 --execute 후 재실행 중복 0 확인. DB 백업: scratchpad ggreportdb_before_instpack.sql.
- 그다음: 12-22 시연 PC 적재(대리 Z), 3단계 아카이브 LLM(계획 C:/Users/snrnd/.claude/plans/velvet-honking-acorn.md), 화면규칙 갱신(PT·비고·기관 아카이브 기준 자료 묶음), NEXT 항목(217 PT 담당자, 218 출장 연동 추후).

## 2026-12-19 Cloud 푸시 통합 — 먼저 읽기
- 사용자 푸시 요청 중 원격 cf7b9a7f의 추가20커밋을 확인했다. 원격에는 사용자 A안(국민은행 확정 칩 유지·소식 문구 태그만 구분)과 외부 출처 주소 클릭 복사 결정이 있었다. 로컬의 보수적 B형 추정 표시·새 링크 렌더러는 통합에서 제외하고 명시 결정을 보존했다.
- 로컬208 조회 준비와210 데이터 문구 정리·읽기 전용 감사 메타데이터·120 SQL 원본 보존 개선을 재배치했다. 원격의 아카이브 검색·AI 근거 비교 기관·일정 색 변경을 유지한다. 은행·날짜·기간·업무 판정 변경 없음.
- NEXT210은 문구 정리 완료, 실제 기사 주소 없는 항목 보강만 남겼다. Q47은 원격의 사용자 A 답변을 그대로 유지한다. 208은 키 사용자 확인·접근 설정 대기, 자동 재조회하지 않는다.
- 통합 프런트3279건 통과·WAR 빌드 성공. 관련 도구의 원격121 적용 검사 누락1건은 NEXT216에 남겼다.
- 검증·푸시 결과는 handoff/agents/runs/2026-12-19_cloud_NEXT210_implementation.md와 이번 커밋 기록 참조. 서비스·DB·브라우저는 중지 유지, 실제 화면 확인은 묶음 안내에 누적한다. 아래는 통합 전 과거 기록이다.

## 2026-12-18 Cloud NEXT208 — 조회 준비 완료, 실제 조회 설정 대기
- 사용자208진행. 비지자체18/지자체18 대상과 공고27개(차수별28참조)를 확정했다. 하동은 새 공고 진행 중으로 별도보류. 기업/기관 유사명·공고 차수·현재 회차를 섞지 않는다.
- API주소/인증키 설정 없음, 호출0회. 공개공식페이지4건 실제 요청은 모두 프록시 CONNECT403 차단. 나머지14비지자체페이지는 미조회다. 새 낙찰/계약확인0,제품데이터변경0. 208완료로 닫지 않는다.
- 기존raw없이명시공고를조회할 collector/target_audit.py와 tools/notice-results/build-targets.mjs 준비. 기본오프라인/명시적execute,코드+기관명+번호+차수 일치,다른차수fallback차단,낙찰과계약구분. current_round_verified=false 유지,제품상태자동반영없음.
- Python관련29+Node3통과,독립security/QA차단0. 전체collector는297통과/10건너뜀/기존TLS hostname fixture1실패(단독재현),검증을약화해통과시키지않았다.
- 사용자 결정: API 키는 사용자가 직접 확인한다. 208의 실제 조회는 사용자 확인 후 재개하며 지금 반복 요청·자동 재조회하지 않는다. 키는채팅/Git에보내지않는다. Cloud계속시 G2B_ENDPOINT_URL/G2B_SERVICE_KEY와apis.data.go.kr 등인터넷허용목록을설정화면에서적용해야한다. 네트워크/TLS우회없음.
- 이어갈자료 handoff/agents/runs/2026-12-18_cloud_NEXT208_audit.md, tools/notice-results/README.md. 산출물 /workspace/ggreport-project-review/208/. 실제조회가능해지면28참조조회→기관/현회차수동검수→확인된값만별도반영. 서버/DB/브라우저기동·푸시없음. 아래블록은과거기록이다.

## 2026-12-18(금) main 기관 아카이브 검색 마무리 — 가장 먼저 읽기
- 커밋: 서버 7d2c180d·288b6352(QA 반영) / 화면 5e0fbd81·090adf36(디자인·QA 반영) / 적재 도구 e7a694fe / 규칙집·장부 1d2e827a·870fd59b. 시험 안내 docs/시험안내/2026-12-18_1800_main_기관아카이브검색.html. 서버 변경 → 8080 재기동. 이 PC(개발 PC)는 DB 121 적용(`node tools/db/apply-mysql.mjs`)과 `config/application.properties`에 `ggreport.archive.enabled=true`·`ggreport.archive.require-verified=false` 추가가 필요(안 하면 /archive 404). 시연 데이터는 이 PC에 없음.
- 정한 것(12-18): 메뉴는 '기관 아카이브 검색' 하나(chat 키 재사용), 권한 밖은 없는 것처럼, 원문+앞뒤 기록 패널, 시연은 실제 기관 이름+'[시연 가상]'·미리 만든 예시 답, 이 PC는 개발 PC(스크립트만 만들고 적용은 다음 주 시연 PC), 모델 gemma4:12b(exaone3.5:7.8b는 시연 PC에서 비교).
- 이어갈 순서: ①금요일 주간 보고 W51+요구사항 파악 12-18+질문 장부 전수 분류(오늘 못 함, pm 안 handoff/agents/pm/ a78b3358) ②12-23 기준 화면별 대조표(NEXT 213, data-auditor) ③다음 주 시연 PC 세팅: kgi-ggreport-web/tools/demo/README_archive_demo.md 1절 순서(백업→121→dry-run→apply→예시 답→설정 키·재기동→Ollama) — **그 전에 security N-1(운영 설정 require-verified=false 가드) 처리** ④NEXT 216 남은 P3·security 후속 ⑤NEXT 210 문구 일괄 치환.
- 다시 물을 질문: Q-2026-12-18-archive-13(검증 회의록만)·15(기간 거르기 한계) — 시연 PC 세팅 전. 09~12·14는 운영 반영·ArchiveLlm 착수 때. 새 후보: 출처 칩 색(파랑 유지 vs 누르는 색).
- 보류: ArchiveLlm(Ollama 연결) — 12-23 뒤 backend-dev(opus)→security.
- 근거: NEXT 216, docs/화면규칙/기관 아카이브 검색.md, handoff/agents/qa-verifier/2026-12-18_1726_a13ef8bf.md, handoff/agents/design-reviewer/2026-12-18_1724_a5194b75.md, handoff/agents/planner/2026-12-18_1658_a8e5d3ad.md, handoff/agents/backend-dev/2026-12-18_1511_a56a7d4a.md.

## 2026-12-18(금) main 출처 태그·일정 상태 마무리 — 가장 먼저 읽기
- 커밋 ea59a474(일정 상태 한 체계·출처 태그 A안)·44ee103c(외부 출처 링크 클릭 복사+toast)·216b8c5c(규칙집)·9f681a65(AI 추정 통일·근거 줄)·c1c8f4dc(비교 기관 이름 next_peers). 서버 4798·프런트 3239 통과. 푸시는 PUSH-GATE 뒤 18시 자동 마무리.
- 사용자 확인(12-18 오후): 이 PC는 개발 PC, DB·L06·L07 모두 적용 완료. IntelliJ 기동이 `db/oracle/001_schema.sql` 실행으로 실패(클래스패스에 test-classes가 섞여 시험용 `spring.sql.init.mode=always` 적용) → 이 PC `kgi-ggreport-web/config/application.properties` 끝에 `spring.sql.init.mode=never` 한 줄 추가 필요(템플릿은 3f56f8d3에 반영). 사용자는 시연 PC에서 작업하던 데이터를 커밋·푸시한 뒤 다시 돌아온다 — 시연 PC 커밋과 이 브랜치의 병합·충돌을 먼저 확인할 것. 서버가 뜨면 `?asof=2026-12-23`으로 화면 확인 → 12-23 대조표(NEXT 213).
- 정한 것(12-18): 42곳 임시 기록은 12-23 임원 발표까지 유지·발표 전 경과 팝업 '오늘 그만 보기' / 출처 태그 A안·색 시안대로 / 'AI 추정' 한 이름(뉴스 기사도 근거) / `?asof`는 localhost 리허설 전용 / 비교 기관 이름은 지금 데이터 기준(방안 A).
- 이어갈 순서: ①PUSH-GATE 지적 반영(design-reviewer 6건 적용 중, frontend-dev-write) + `docs/design_history` 전/후 장 ②오늘 주간 보고·질문 장부 전수 분류(pm) ③12-23 기준 화면별 대조표(data-auditor, NEXT 213) ④문구 일괄 치환 94곳·kb-verified 기사 주소(NEXT 210) ⑤접수 마감 칩 색 시안(패치 D, NEXT 215).
- 보류: 비교 기관 첫 예측 고정(방안 B, DB 변경, NEXT 206) — 실제 PC 검증 뒤.
- 근거: handoff/agents/pm/2026-12-18_*(a78b3358), handoff/agents/planner/2026-12-18_0956_ad50f1e3.md, handoff/agents/frontend-dev/2026-12-18_1010_a30d0e93.md, handoff/agents/qa-verifier/2026-12-18_1109_abff906a.md, handoff/agents/backend-dev/2026-12-18_1247_adf458db.md, docs/화면규칙/00_공통.md, 시안 docs/design/2026-12-18_발표일_팝업과_AI추정이름_시안.html.

## 2026-12-18 Cloud NEXT206 구현·커밋
- 사용자 범위는206까지만 구현·검증 후 커밋. 이후 추가 요청으로 이206 커밋을 푸시한다. 다른 항목 자동 진행은 하지 않는다.
- 서버 정본 추정/첫 날짜 스냅샷, 현재 검증 이력으로 계산하는 다음 참고 추정, 화면·경과 알림·주간 안내 공통 판정을 구현했다. 담당 기간·미정/명시된 예정일·확정 공고 우선, M5 유지. 자기 이력2회와 비교5기관(법원은기관수), 같은 실제 만료 회차 중복을 한 건으로 처리한다.
- Oracle/MySQL119구조와120의 기존 화면 만료일240건 참고값 이관을 제공. 사람 값 보존·학습 이력 생성0. 원래 PC 데이터·운영 DB 적용과 Oracle 실기동 검증은 하지 않았다. 실제 검증 이력이 부족하면 기존 계산과 부족 사유를 보여 준다.
- 전체Java4795건 실패0·오류0·건너뜀5, 프런트3221·도구74통과, WAR 성공. 검증 기록은 handoff/agents/runs/2026-12-18_cloud_NEXT206_implementation.md. 새API 실제 저장·고정·회차 전환·관리자 검토·중복 충돌 및 임시 MySQL8 DDL/이관 보존 검증 완료.
- 다음: 원래 업무 PC에서 DB119·120→새 WAR 적용 후 관리자에게 실제 최초 공고·그때 만료된 약정 자료를 확인받아 등록/성능 검증. 미검증71후보/6과거날짜 자동 인증 금지. P6와 법원 표본 단위 재질문 없음. Cloud 서비스는 중지 유지.
- 이어갈 자료: tools/notice-estimate/README.md, handoff/agents/runs/2026-12-18_cloud_NEXT206_implementation.md, NEXT206. 아래 블록은 과거 인수 기록이며 현재 작업 순서·미답 질문으로 다시 해석하지 않는다.

## 2026-12-17 Cloud 시연 미완료 흐름 마무리·푸시 — 최신
- 사용자 지시: 남은 시연 작업을 완성한 뒤 kgi-report-web-dev에 푸시. 원래 Windows PC의 localhost:8080은 이 Cloud에서 접근할 수 없으며 실제 데이터 적용 완료로 보고하지 않는다.
- 정상 API 전체 흐름 시험 완료: 전산 담당 배정 결재 → 실제 샘플 업로드 → 전산/영업 결재 → 부장 최종 승인 → 제안 제출 확인·제출일 → 팀장 철회 종료 → 작업이력 실제 파일 조회. Java 전체4776건 실패0·오류0·건너뜀5.
- 원래 PC용 재개 도구와 명시적 역할·대상·샘플·종료 방식 실행 계획은 kgi-ggreport-web/tools/demo/demo_history_workflow.md. 기본 읽기 전용이며 서버의 로컬 시연 옵션·내 공공 소관 현황을 확인한 진행 건만 쓴다. 기존 종료 건은 재개하지 않는다.
- L02·샘플5건 직접 재배정은 자동 실행하지 않는다. 과거 감사·작성자를 덮어쓰지 않으며 읽기 전용 조사 도구만 제공한다. NEXT206은 별도 후속 과제다. DB 스키마 변경 없음, Cloud 서비스 중지 유지.
- 이어갈 자료: handoff/agents/runs/2026-12-17_demo_history_api_flow.md, handoff/agents/runs/2026-12-17_cloud_demo_closeout.md. 원래 PC에서 새 빌드·로컬 시연 설정 후 dry-run→명시적 적용→목록/이력 비교가 남는다.

## 2026-12-17 Claude 시연 PC 이력 인수 완료 — 최신
- 사용자에게서 모든 조각을 받았고 Go on에 따라 실행·커밋·임시 파일·미확인 계획을 통합 정리했다. 전체근거는 handoff/2026-12-17_demo_pc_history_audit.md. 이후 '나머지 이력 받기' 안내는 완료된 과거 상태다.
- 확인된 Windows 실행: 신규10기관 대시보드 단계·일정·8곳 T3 첨부, 도로교통T1409보완200. 준비이력8=신규2+기존6, 작업이력6=기존만. 작업함16=행사샘플14+일반2, 내업무1=한국수치모델개발원.
- 2e51a8f0·c79d24dd는 NEXT 각1줄 기록이며 데이터가 아니다. fill10.py·summ.js는 임시파일로 저장소에 없다. 제안서 작성 흐름 추가·L02 활성화·샘플5건 재배정은 실패/계획 이후 실행 증거가 없다. 당시 설명의 L02 OFF도 스위치 조회로 직접 확인된 것은 아니다.
- 현재 별도 새 요청은 시연 한정 작업함 필터76822332로 구현됐다. 기본OFF·원래 PC 미적용. 원본 데이터나 권한을 바꾸지 않았고 Cloud 서비스 중지 유지. 상세는 바로 아래 이전 블록과 실행 기록 참조.
- 다음: 인수 보고서의 확인된 상태를 시작점으로 원래 PC 최신 건·개정번호를 확인하고 남은 제안서 작성/작업이력 흐름을 이어갈 수 있다. 과거 생성 작업을 중복 실행하거나 L02·전체원복을 자동 수행하지 않는다.

## 2026-12-17 Cloud 시연 작업함 목록 정리 — 최신
- 사용자는 Claude 과거 이력을 조각별로 전달 중이다. 마지막 우리팀 업무 정리는 현재 새 요청이고 범위는 대리 Z 시연 목록만이다. 원래 시연 PC 데이터는 Git과 별개이며 Cloud에서 실제 조회·반영했다고 말하지 않는다.
- 로컬 시연 옵션 기본OFF·대상사번공란. 지정 계정의 우리 팀 목록만 기존 허용 작업∩내 준비 현황의 동일 건·기관∩공공기관팀 소관으로 좁혔다. 실제 작업 생성·데이터 삭제·단계 변경은 없다. 일반 제품 조회 규칙과 내 업무·다른 계정·권한은 유지한다.
- 관련Java44·전체Java4775건 실패0·오류0·건너뜀5, 프런트3211·비교도구4건 통과. 독립 보안·UI 정적 검토 차단 없음. WAR 결과는 실행 기록 참조.
- 다음: 원래 PC 적용은 tools/demo/README.md·task-board-demo.properties.example 참조. Claude 이력 수신은 완료됐으며 통합 인수 보고서를 기준으로 이어간다. 과거 제안서 작성 흐름 조사 에이전트는 실패했으므로 이후 실행은 아직 확인되지 않았다.
- 기록 handoff/agents/runs/2026-12-17_cloud_demo_taskboard.md. 시험 안내는 기존 묶음 문서에 누적. Cloud Java·Nginx·DB 중지 유지.

## 2026-12-17 Cloud NEXT206 표본 분석 — 최신 진행
- 사용자 '현재 하던 작업 이어서' 요청: 204·205 검토와207은 완료되어 다음206의 표본 집계·서버 설계 방향·표시 시안을 진행했다. 현재 a9acc2e2 기준 번들 실제419기관(지도 중복21 제외). 공고일 선언 후보71기관이며 원문 재검증·학습 정답 인증이 아니다.
- 법원 직접 후보10곳이 공고5묶음이다. 사용자 답은 법원5곳 이상이며 수량 검사에 반영했다. 같은 공고의 법원도 각각1곳, 묶음 수는 근거로 따로 남긴다. 과거 날짜6개는 회차 검토 후보로만 분리했다.
- Cloud DB의 입찰 건·수집 확인·약정 이력은 모두0건. 다른 PC·시연 기록을 Cloud의 실제 이력으로 해석하지 않는다. DB는 SELECT에만 잠시 사용 후 다시 중지, Java·Nginx도 중지 유지.
- tools/notice-estimate/audit-samples.mjs와 Oracle11g·MySQL 공통 읽기 전용 audit-db.sql 추가. DB·원본 날짜·실제 모델을 변경하지 않았다. 새 도구6시험 통과, 독립 에이전트 검토는 미수행이다.
- 기록 handoff/agents/runs/2026-12-17_cloud_NEXT206_samples.md, 시안 docs/design/2026-12-17_AI공고예정일_시안.html. 산출물 /workspace/ggreport-project-review/206-audit/. 사용자 시험은 기존 묶음 문서에 누적한다.

## 2026-12-17 Cloud 204·205 검토 및 NEXT207 완료 — 가장 먼저 읽기
- 사용자 git pull 요청으로 원격 c79d24dd까지 병합했다. Cloud 구현97d450b0과 원격 시연 자료를 보존했으며, 시연 데이터 생성 도구는 실행하지 않았다. 원격 시연 준비 기록의 기동 안내로 Cloud 서비스를 자동 기동하지 않는다.
- 브랜치 kgi-report-web-dev. 이전3178b2d0은 푸시 완료,6d111327은 로컬 커밋이다. 이번 작업도 로컬 커밋하며 원격 푸시는 하지 않는다. 아래 과거 '미반영·답 대기·검토 안 함'은 당시 이력이다.
- 사용자 '2번'은 204·205 독립 QA·보안 검토와 화면 전후 기록이었다. 검토 완료, 보안에서 발견한 진행 중 WATCH 금고 건의 마감 권한·확인·알림 누락을 수정했다. 회귀4건·복수 팀 담당 및 해제 회귀2건 통과. 205 추가 차단 결함 없음.
- NEXT207 구현 완료: 미정(지연·재공고 대기) 이름 통일, 소관 팀 주간 목록·영업부장 전체 요약, 의견 제외·마지막 확인 경과·중복 방지·실패 전체 롤백·쪽지 바로가기. DELAYED 코드 및 M5 유지. 기본 OFF로 실제 쪽지0건이다. 앱 스레드 없이 당주 첫 영업 사용자 요청에 확인하므로 월요일 정시 발송은 아니다.
- MySQL117·118 적용 및 두 probe0→1 확인, Oracle11g 대응 SQL·apply 검사 동기화. G1=0 소속 보정은 이전L06·L07에 완료됐다. 실제 Oracle 실행은 하지 않았다.
- 최종 전체 Java4766건 실패0·오류0·건너뜀5, 프런트3210·도구63 통과. 과거 회의록 감사 실패는 이번 두 차례 전체 실행에서 재현되지 않았으며 원인 수정했다고 표현하지 않는다. 마지막 확인 경과 보강 시험과 WAR 포장 결과는 실행 기록 참조.
- 화면 서버·DB는 중지, restart=no 유지. 앱 자동 기동·회사 브라우저 정책 우회·실제 안내 발송 활성화는 하지 않는다. 시험 안내는 기존 docs/시험안내/2026-12-16_cloud_묶음확인.html에 누적하며 나중 한 번만 사용자에게 확인한다.
- 이어갈 일: NEXT205 Q1·Q4·Q5·Q7 등 별도 정책, NEXT206 표본·추정 후속은 그대로다. 207은 done으로 이동했다. 기록 handoff/agents/runs/2026-12-17_cloud_NEXT207.md, NEXT204_205_QA·security·UI 및 NEXT207_security 보고서.

## 2026-12-17 원격에서 가져온 임원 시연 준비 기록
- 사용자 결정(12-17): 발표는 **발표 PC 라이브 시연**. 지난 공고 날짜는 상관없음(이미 세팅된 값으로 시연). 동시 공동 작성은 '작업함 분담·병합으로 1차 구현, 실시간 동시 편집은 구현 예정'으로 발표.
- 근거: handoff/agents/planner/ 2026-12-17 자동저장본(주제 5개 화면·계정·구현 판정·자료 부족표). 주제 2(수집=외부망 예약 실행+반입, 기관장=적재)·3(수익성 치환=이사회만)은 '현재 구현/다음 단계'로 말하기.
- 시연 전 준비: MySQL → apply-mysql --status(116) → mvn package → 8080 수동 기동, 진행 건 4~6개 리허설로 쌓기, 기관장 적재 확인, senario/%programdata% 정리.


## 2026-12-16 Cloud 오늘 작업 시작 — 가장 먼저 읽기
- 추가 진행은 NEXT205의 확정 범위(Q2·Q3·Q6·추정 표기) 로컬 적용이다. 관련 서버448건·프런트3208건 통과. 최종 전체 Java4746건 중 기존 회의록 감사 시험1건 실패·5건 건너뜀이다. 최신 WAR 기동 반영과 기관419건·목표 목록 HTTP200·비표준 종류400을 확인했다. 아직 미커밋이다.
- 사용자 요청으로 시험 안내는 docs/시험안내/2026-12-16_cloud_묶음확인.html에 모으고 확인 요청은 나중에 한 번만 한다. NEXT204의 미배정 기관 기준은 답 대기로 유지하며 반복해서 묻지 않는다.
- 브랜치 kgi-report-web-dev, HEAD ffdf926d. 첫 독립 수정 NEXT203을 로컬 적용했다. DB 도구 시험 58/58, 실제 MySQL 읽기 전용 검사 9개 통과. 수정은 미커밋이며 푸시하지 않았다. 기록 handoff/agents/runs/2026-12-16_cloud_NEXT203.md.
- 이어갈 순서는 204 공고 기간 마무리 → 205 목표 지정 소관 팀 후속이다. 204의 DB116 적용·최신 WAR 기동은 Cloud에서 확인됐다. 회사 정책의 브라우저 차단은 추가 해결하지 않는다.
- 사용자 답은 공고 마감일 변경을 해당 건 영업 담당자·담당 팀장·부장만 허용이다. 코드 반영 전이며 질문 장부에 answered로 기록했다. 담당 미배정 기관의 마감일 입력 주체를 추가 질문 중이다(Q-2026-12-16-cloud-notice-deadline-unassigned).
- 205의 기존 Q2·Q3·Q6은 이미 답을 받았다. 다시 묻지 않고 NEXT205의 확정 범위를 따른다. Q1·Q4·Q5·Q7은 나중 질문으로 보존한다.
- 이번 수정·검증은 main이 직접 수행했고 독립 QA·security 에이전트 검토는 하지 않았다. 기존 Java 전체 시험 실패는 별도 미해결이다.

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
- 사용자에게 다시 물을 질문(못다한 것): ①담당이 아닌 영업 직원이 적은 마감일이 남의 금고 건 공식 마감이 되는 범위(지금 최소선=확인 창+담당자 쪽지만 넣음. 좁히기: 활성 담당·팀장·부장만 / 소관 팀만) ②제안 준비 현황 목록의 '입찰 예정일'(행 순서)에도 기록 마감 쓸지(지금 안 건드림, 표기는 '공고 예정일'로) ③P6 마지노선은 다른 세션 결정으로 닫힘(공고 시기 기준 표시 안 함, 위 main 2차 블록) ④[해소] 법원5곳 이상(공고 공유해도 기관별, 묶음 수 별도; NEXT206 최신 참조) ⑤미정 묶음 안내 받는 사람·주기·켜는 시점(NEXT 207 권장안 있음, 사용자 확정 아님).
- 이어갈 일 순서: 204 마무리(화면 구현 검수·qa·security 재확인·design_history 전/후 장·시험 안내) → 207(미정 이름·묶음 안내) → 206(AI 추정, 표본 부족 주의).
- 근거: handoff/2026-12-16_summary.md `## Session 오후`, NEXT 204·206·207, docs/design/2026-12-16_공고기간_시안.html.

## 2026-12-16(수) main 기관 입찰일정·선정 결과 갱신 — 먼저 읽기
- 커밋 f86698a8·8bc68366·7d824034(frontend/data 3개 + 시험 4건, 화면 시험 3178 통과). 서버 변경 없음 → Ctrl+F5만. 시험 안내 docs/시험안내/2026-12-16_1200_main_기관입찰결과갱신.html.
- 정한 것(사용자 12-16): 원문 없는 값은 출처에 '[AI 추정·뉴스 기사]', 행안부 CSV는 '행정안전부 지방재정365'(API는 주관 기관 위치), 못 찾으면 '담당자 확인 필요', 약정 2027 이후는 '2026 회차 대상 아님'.
- 이어갈 일: ①NEXT 208 나라장터 개찰·낙찰 재수집 → data-auditor 비지자체 대조 ②NEXT 209 eminwon(이 PC 인증서·시간 초과) ③NEXT 210·211 planner(확신도 칸·낡은 레코드 자동 종료) ④NEXT 212 행안부 자료 매년 갱신 절차. 206 표본 집계(data-auditor)도 지금 가능.
- 이전 질문 중206 P6는 해소됨(마지노선 표시 안 함). 나머지 과거 질문: Q-2026-11-19-47(기사로만 '국민은행 유지'의 표시) · eminwon 옛 PC 실행(NEXT 209).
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
