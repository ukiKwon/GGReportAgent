# 시연 이력 정상 API 흐름

## 범위와 근거

- 사용자 요청: 미완료 시연 작업·샘플 파일·제출·종료 이력을 정상 경로로 채운다.
- 서버 코드 변경 없이 `DemoHistoryWorkflowApiTest`로 진행 중 목표 건을 기준으로 확인한다.
- H2 시험 시작점만 기존 시험과 동일하게 목표·진행 중 상태·활성 영업 담당을 준비한다. TASKS·최종 상태·결재 승인·첨부·제출·종료 이력은 직접 INSERT하지 않는다.
- 기존 영업 작업이 없는 순수 영업 단독 건은 현재 API로 작업을 생성할 수 없다. `ProposalTeamTaskSync.ensureProposalTasks`는 IT/DS 배정 승인 때만 영업 작업과 해당 파트 작업을 생성한다. 임시 배정 후 해제로 우회하지 않고 정상 IT 협업을 유지한다.
- 기존 종료 건을 직접 진행 중으로 바꾸거나 새로운 종료 취소 경로를 만들지 않는다. 진행 중 건을 정상 제출·제안 철회로 종료하여 새 이력을 검증한다.

## 순서

모든 요청은 `X-Emp-No`; 작업 파일·작업 제출은 `X-User-Id`도 보낸다. 아래 사번은 시험 가상 시드이며 실제 실행은 기존 계정·후보 API의 결재자를 사용한다. 시험 역할은 영업 3918264, 영업팀장 5047192, 영업부장 2674805, 전산 4482971, 전산팀장 6295038이다.

1. `GET /bidcases/{bid}/proposal-assignees`로 대상·배정·후보·결재자 확인. 기존 활성 배정이면 중복 요청하지 않는다.
2. 영업 `POST /bidcases/{bid}/proposal-assignees/requests {"emp_no":"IT 사번"}` → 201 `req_id`.
3. 해당 전산팀장 `POST /approval-requests/{req_id}/decide {"decision":"APPROVE","comment":"시연 자료 검토"}` → 200. 영업·전산 TASKS 생성. 일반 실행은 작업함/워크스페이스에서 서버가 발급한 작업 ID를 읽는다.
4. 전산 `POST /tasks/{itTask}/files`, multipart `file` → 201. 실제 `docs/samples/senario/09_작업함_전산_제안서자료/전산파트_제안서자료.pdf` 사용.
5. 전산 `POST /tasks/{itTask}/submit {}` → 200; 전산팀장 `POST /tasks/{itTask}/approve {"approved":true}` → 200.
6. 영업 `POST /tasks/{salesTask}/files`, 실제 `08_작업함_영업_제안서자료/영업파트_제안서자료.pdf` → 201.
7. 영업 `POST /tasks/{salesTask}/submit {}` → 200; 담당 영업팀장, 해당 건 부서 부장이 순서대로 `POST /tasks/{salesTask}/approve {"approved":true}` → 200. 영업 작업 최종완료.
8. 영업 `PUT /bidcases/{bid}/prep/plan-dates/PROPOSAL`, `.../FINAL_SUBMIT_DUE`에 `{"plan_date":"YYYY-MM-DD","base_rev":현재개정}` → 200. 기존 값이 있으면 보존한다.
9. 영업 `POST .../prep/submit-docs/items {"lines":"시연 제출서류","kind_cd":"REQ"}` → 201. 서버 발급 항목 ID로 `PUT .../items/{id}/check {"base_rev":1,"checked":true}` → 200. 실제 실행은 현재 목록의 개정 번호를 쓴다.
10. 영업 `POST .../prep/attachments`, multipart `task_cd=PROP_APPR`, 실제 `07_제안서품의/제안서_품의서.docx` → 201.
11. 영업 `POST .../prep/proposal-submit {}` → 201 `req_id`. **헤더 필수** `X-Screen-Id: prep_detail`, `X-Button-Id: proposal_submit`. 담당 영업팀장이 일반 결재 승인한다.
12. 영업 `PUT .../prep/proposal-submit/submitted-on {"submitted_on":"오늘 또는 과거 YYYY-MM-DD","base_rev":현재개정}` → 200. 헤더 `prep_detail` / `submitted_on_set`.
13. `GET .../prep/history`에서 `SUBMIT_DATE_SET` 확인.
14. **담당 영업팀장**이 제출한 진행 건의 시연 종료: `POST .../prep/cancel {"reason":"시연 제안 철회 종료","stop_kind":"SUBMIT_END","end_reason_cd":"WITHDRAW"}`. 기존 종결 건 재개가 아니라 정상 철회 종료다.
15. `GET /case-history/work/{bid}`로 종료 건의 작업·파일 이력 조회.

## 협약 완료(CONTRACTED)로 끝내는 대안

원래 경기주택·교육청 시연이 협약 완료라면 제안 철회로 바꾸지 않는다. 정상 수동 확인 API는 담당 영업의 `PUT .../prep/board-checks/AGREE_LEGAL`, `.../CEREMONY`에 `{"mark_cd":"DONE","base_rev":현재개정}`이다. 헤더는 `X-Screen-Id: prep_dashboard`, `X-Button-Id: dash_check`. `PrepStage5.contractDone`은 CEREMONY=DONE 또는 CEREMONY=NA이면서 AGREE_LEGAL=DONE일 때 CONTRACTED로 판정한다. AGREE_LEGAL만 DONE이고 협약식이 미정인 경우는 완료가 아니다. 둘 다 체크하는 기존 시험 `PrepBoardApiTest.T23e`가 있으며, 이미 종료된 다른 건을 진행 중으로 되돌리면 새 진행 회차와 충돌하여 409 REOPEN_BLOCKED가 날 수 있다. 종료 취소 우회는 하지 않는다. 새 전체 흐름 시험은 협약 완료가 아닌 제출 후 철회 종료 분기를 검증한다.

## 재실행과 제한

- 쓰기 전 현재 배정·작업 상태·첨부 SHA/이름·대기 결재·확정본·제출일·종료 상태를 먼저 조회한다. 이미 끝난 단계는 건너뛰고 현재 개정 번호를 사용한다.
- 결재자·후보·작업 ID는 응답으로 확정한다. 예전 이름·사번·가상 결과를 임의 삽입하지 않는다.
- 제출은 작성기한, 공식 마감, 확정본, 준비된 필수 서류, 품의 첨부가 모두 필요하다. 409 `SUBMIT_INCOMPLETE`는 미완료 항목을 보고 정상 API로 보완하며 건너뛰지 않는다.
- 원래 Windows 로컬 환경에는 이 Cloud에서 접근할 수 없으므로 실제 원본 계정 1655734·5640327에 적용했다고 보고하지 않는다.
- 자동 시험은 H2 Oracle 호환 모드이며 실제 Oracle 실행 검증은 아니다. 실제 샘플 바이트를 사용하고 시험 종료 때 시험에서 생성한 파일만 정리한다.

## 시험 결과

정상 API 전체 흐름을 포함한 관련 시험 74건 통과(실패·건너뜀 0). 실제 샘플 업로드·부장 최종 결재·제출일·정상 철회 종료·case-history 조회를 검증했다. 최종 실행 로그 `/workspace/ggreport-project-review/demo-history-api.log`를 확인한다.
