# inst_pack — 기관 자료 묶음 11곳 (아카이브 검색 기준 자료)

기관마다 JSON 1개. 적재 도구(1-3, 별도 작업)가 읽는다. 이 폴더는 자료만 두고 서버·DB를 건드리지 않는다.
근거: handoff/agents/planner/2026-12-20_2126_a532d3fb.md(3절 최종 표·③ 선정 이력), 답 정본 handoff/agents/history/2026-12-20_사용자답_기관자료묶음·아카이브.md.

## 표시 문구 금지 (사용자 정정 12-20)
자료 본문·제목·메모에 가상 표시 문구('시연', '(가상)', '가상 일자' 등)를 쓰지 않는다. 날짜는 본문 첫머리 `(YYYY-MM-DD)`, 숫자에는 아무것도 붙이지 않는다. 가상 여부는 이 README에서만 밝힌다: ①②④⑥은 만든 이야기이고 ③ bank_contracts만 실제 근거다. 따라서 기존 `[시연 가상]` 접두를 전제로 하는 `purge`·`--selftest`(archive_demo_load.py)는 이 묶음에 그대로 쓸 수 없다(적재 도구가 별도 표식 방법을 정해야 한다).

## 파일 (short 이름 = 파일명)
nps 국민연금공단 / smrt 서울교통공사 / koroad 한국도로교통공단 / nrf 한국연구재단 / nmdi 한국수치모델개발원 / komer 해양환경공단 / reb 한국부동산원 / kidp 한국디자인진흥원 / gh 경기주택도시공사 / sen 서울특별시교육청 / ictr 인천교통공사.

## 최상위 필드
| 필드 | 뜻 |
|---|---|
| version | 2 (archive_demo_data.json은 1) |
| institution_id, name_ko | 기관 식별. id는 institutions_nonmuni.js 규칙(g2b-코드, org-코드). smrt·gh는 코드가 없어 빈 문자열 — 적재 시 name_ko로 조회 |
| status | ongoing(진행 중 5곳) / closed(종료·차기 대비 6곳) |
| story_frame, demo_stage, institution_id_note | 문서용. 적재하지 않는다 |
| memos | 아래 |
| board_memo | 이사회 행사(BID_EVENT_SCHED, EVENT_CD=BOARD)의 MEMO 1개, 500자 이내. 이사회 행사가 없는 기관은 키가 없다 |
| minutes | 2025 1회기 + 2026 1회기. 기존 형식과 같다: meeting_date, title, items [[화자, 본문]], summary [[TOPIC\|TODO, 본문]]. 화자는 의장·간사·이사 갑/을/병 |
| events | 행사별 일정·참석. 아래 |
| bank_contracts | ③ 선정 이력(실제). 아래 |
| bank_contract_notes | 줄을 만들 수 없는 근거(끝일 불명 등)의 문구. 관련 줄의 NOTE에 붙이거나 생략 |
| plan | 사업계획 |
| questions | 시연 질문 {q, expect} |

## memos
`[{step, set_name, memo_text, actor_role}]`. step = FIN_COMMITTEE | BIZ_COMMITTEE | RATE_PRE, actor_role = 영업 | 팀장. 500자 이내. 진행 중 5곳은 단계당 3~6건, 종료 6곳은 참여 검토 메모 3~4건(FIN_COMMITTEE 또는 RATE_PRE에 담음). 모두 2025 날짜 메모를 1건 이상 포함한다. 적재 순서 = 배열 순서.
set_name에서 '승인안' 세트(FIN·BIZ 승인안 표 칸)의 값은 이 도구가 채우지 않는다. 필요하면 적재 도구가 메모 본문에서 뽑는다(기존 sheet_fill 방식).

## events
`{event: FIN|BIZ|BOARD|PT, date, start_time, place, attend_ceo, attend_exec, attend_dept, dept_codes, dept_hint, note?}`. 참석값 = ATTEND | ABSENT | UNSET(대표·본부장·부장). dept_codes는 비워 두고 dept_hint(부서 이름)를 적재 시 시연 DB ORG_UNIT에 매핑한다. 종료 기관의 참여 검토 회의는 FIN 행사로 두고 note에 적었다.

## bank_contracts (③)
`{term_from, term_to, rank_cd, account, bank_name, our_result, src_kind, src_url, src_no, note, tag}`.
- tag: '' = 공식(나라장터·기관 공고), '[AI 추정]' = 뉴스·계산 근거. 불명은 줄을 만들지 않는다.
- term_to는 INST_BANK_CONTRACT.TERM_TO NOT NULL 때문에 끝일 불명이면 계산값을 넣고 note에 '[AI 추정] 협약일+N년'을 적었다. koroad의 두 줄은 약정 기간이 아니라 공고~마감 구간이다(어색하면 줄을 빼도 된다).
- rank_cd는 MAIN(주거래·금고) | SINGLE(단수금고) 임시값, account는 원화|외화|''. 실제 코드값 목록은 개발 확인.
- 당행 = KB국민은행, 우리은행(Woori)은 구분했다. src_url이 빈 줄은 근거 URL을 data-auditor 보고(2026-12-20_2106·2107)에서 채운다.

## plan
`{year: 2026, title, items:[{name, budget_note, period}]}`(5~8개, 모두 6개). 서버 import는 CSV다(PlanCsv, 25열, 파일명 `{기관ID}_{YYYYMMDD}_plan.csv`). 변환 규칙(적재 도구가 한다):
기관ID=institution_id, 문서명=title, 원천종류=OTHER(기타), 대상기간시작·끝=period 합집합 연도, 출처URL=필수라 자리표시 URL 필요(개발 결정), 확인일, 수집자(영문 식별자, 예 inst-pack/1), 사업번호=P-01…, 사업명=name, 예산상태=UNVERIFIED(확인안됨, budget_note는 비고 칸), 예산금액 비움.

## 기존 archive_demo_data.json과의 관계
A~G 중 이 묶음의 기관(D 도로교통·E 해양·F 연구재단·G 국민연금·B 교육청·C 인천·A 부동산원)은 같은 기관의 옛 메모·회의록과 겹친다. 적재 전에 옛 메모를 purge하거나 이 묶음으로 대체한다. 값은 옛 자료와 맞춰 두었다(국민연금 0.13→0.12, 연구재단 25→22억, 도로교통 20억·캠페인 2억, 인천 0.16·15억).
