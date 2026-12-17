# Cloud 후속: 계정 소속 보정 → 공고 마감 변경 권한

- 사용자 요청 4→1 순서. 브랜치 kgi-report-web-dev, 시작 HEAD3178b2d0(이전 사용자 요청으로 원격 푸시 완료).
- 추가 답: 담당 미배정 기관은 '소관 팀 영업 직원도 허용'. 배정된 건은 기존 답대로 담당 영업 직원·담당 팀장·부장만 허용한다.

## 적용
- L01의 기존 배정 근거를 분리한 명시 실행용 L06: 지자체4명(5047192·3918264·3361829·7742059), 공공기관3명(5640327·2189346·5934710), 법원1명(8470251). NULL만 채우며 다른 기존 배정이면 중단한다.
- L07: 같은 L01 근거로 가상 부장2674805의 NULL 부서만 D_INST_SALES로 채운다. 부장 권한의 전제다. 본부장1473958의 옛 역할·소속은 바꾸지 않았다.
- MySQL·Oracle L06/L07 SQL을 함께 추가했다. 둘 다 시험 자원이며 운영 적용 대상이 아니다. 번호 SQL과 기존 시드는 수정하지 않았다. apply-mysql.mjs에 적용·상태·수동 적용 확인 probe를 등록했다.
- --local-seed는 지정한 ID만 실행한다. 옵션 없는 자동 시드 동작은 유지한다. 기존 L01의 과거 이름 가드를 무력화하거나 적용 이력을 꾸미지 않았다.
- MySQL에서 백업 TSV → dry-run → L06/L07 적용 → SCHEMA_MIGRATION 기록·probe 각각1 확인. G1 미배정·범위 밖 영업0명.
- NoticeDeadlineAccess는 활성 영업 담당자·담당 팀장·같은 부서 부장을 허용한다. 배정이 없으면 기관 종류별 소관 팀과 소관 부장을 판정한다. 팀·종류를 확인 못 하면 거절한다. 전산·디자인 배정은 영업 담당으로 보지 않는다.
- 마감 입력·삭제·미정 전환은 서버403 NOTICE_DEADLINE_FORBIDDEN 검사 대상이며 save_confirmed도 우회하지 못한다. 시작·상태·의견의 기존 권한, 저장 첫 DB 문장인 기관 FOR UPDATE는 유지했다. 새 테이블·컬럼은 없다.
- 이력 응답 can_edit_deadline으로 현황판·기관 팝업의 마감 입력과 미정 체크를 제어한다. 잠긴 이유와 접근성 설명을 제공한다.

## 검증·운영 상태
- 관련 Java101건 모두 통과: NoticeDeadlineAccessTest·NoticeDeadlineAccessApiTest·NoticeRoundApiTest·NoticeRoundRollbackApiTest·NoticeRoundRulesTest.
- 프런트 전체3209건, DB 도구61건 통과. MySQL·Oracle L06/L07 의미 일치 시험 포함. WAR package 성공.
- 보안·UI·PM/cleaner 독립 정적 검토 차단 결함 없음. 보안 보고: 2026-12-16_cloud_NEXT204_security.md.
- Oracle 실제 실행·브라우저 시험 미수행. 담당자 변경과 마감 저장 사이 권한 회수의 완전한 직렬화 및 기존 자기신고 사번 인증 한계는 별도다.
- 이번에는 전체 Java를 다시 실행하지 않았다. 이전 전체 시험의 기존 BoardMinutesApiTest 감사1실패·5건 건너뜀은 미해결이다.
- 시험 안내는 docs/시험안내/2026-12-16_cloud_묶음확인.html에 누적했다. 사용자 시험 요청은 나중 한 번으로 유지한다. Java·Nginx는 기동하지 않았고 보정용 MySQL도 중지했다. restart=no 유지.
- 로컬 근거 /workspace/ggreport-project-review/: before-local-team-repair.tsv, before-local-head-repair.tsv, l06/l07-dry-run.log, l06/l07-apply.log, current-deadline-tests.log, current-frontend-full.log, current-package.log. 도구 로그 /workspace/l07-tool-tests.log.
- 쓴 에이전트: backend 설계·구현, 로컬 시드 구현, 독립 security, UI 검토, PM·cleaner 검토(모두 상속 GPT 모델). 저장소에 지정된 Claude 모델은 이 세션에 제공되지 않았다.
