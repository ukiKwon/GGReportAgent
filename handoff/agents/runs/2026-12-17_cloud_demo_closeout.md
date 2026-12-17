# 시연 미완료 흐름 마무리·푸시 준비

## 완료한 저장소 작업

- `DemoHistoryWorkflowApiTest`: 진행 중 목표 건에서 실제 API로 협업 배정·샘플 업로드·전산/영업 결재·부장 승인·제출 확인·제출일·팀장 철회 종료·보관된 실제 파일 조회를 검증. 업무 상태나 TASKS를 직접 만들어 완료로 표시하지 않는다.
- `resume_demo_history.py`: 원래 PC용 기본 읽기 전용 실행 계획과 명시적 적용 도구. 현재 내 공공 소관 현황·서버 로컬 시연 옵션, 실제 샘플, 명시한 5역할·건·날짜·종료 유형을 요구한다. 기존 종료 건 보존, 서버 재조회, 타 실행의 결재 승인 금지, 불명확한 요청 재전송 금지.
- `sample_reassignment_audit.py`: 과거 제안된 5건 재배정의 읽기 전용 자료 수집만 제공. 과거 작성자·감사 행 덮어쓰기, L02 자동 활성화, 전체 샘플 undo는 하지 않는다.
- 새 DB 스키마나 데이터 마이그레이션 없음. 정상 업무 데이터는 API가 처리하므로 MySQL/Oracle 번호 SQL과 적용 도구에 추가할 항목 없음.

## 검증

- Java 전체: 4776건, 실패0·오류0·건너뜀5 (`/workspace/ggreport-project-review/final-push-java.log`).
- 새 전체 API 흐름과 관련74건 통과. 최종 실제 파일 조회 추가 검증 통과 (`demo-history-api.log`, `demo-history-final-files.log`). H2 Oracle 호환 모드이며 실제 Oracle 검증은 아님.
- Python 시연 도구15건 통과(재개8·목록 비교4·읽기 전용 감사3). 정상 API 가짜 서버 시험, 기존 종료 건 CLI 읽기 전용 보존·대상 밖 건 차단·중복/불명확 요청 차단 검증. Python HTTP 도구 자체의 실제 원본 서버 실행은 미수행.
- MySQL 적용 도구·표본 분석 도구: 69건 통과 (`push-tools-tests.log`). 이전 프런트3211건·WAR 빌드 통과 기록은 `2026-12-17_cloud_demo_taskboard.md` 참조. 이후 제품 코드 변경 없음.
- 보안 독립 검토: 원격 대비6커밋 및 새 도구·시험 검토. 시연 범위에 없는 case 차단, journal 날짜 식별, 다른 실행의 대기 결재 차단, 서버 파일 해시 대조 보강 후 blocker0.
- PM: 관련 미답 질문 없음. NEXT213·214 원래 PC 적용 대기 유지, 기존 SQL 원복 안내는 발표 뒤 별도 검토로 구분. NEXT206은 이번 시연 마무리의 자동 실행 범위가 아님.

## 실제 적용의 경계

이 Cloud는 원래 Windows PC의 localhost:8080/DB에 접근할 수 없다. 실제 1655734 작업·이력이 늘었다고 보고하지 않는다. 원래 PC에서 새 빌드·로컬 옵션 반영 후 `tools/demo/demo_history_workflow.md`의 읽기 전용 계획을 확인하고 실행한다. 기존 종료 건에 새 작업을 만들기 위해 종료를 취소하지 않는다. 전체 실행은 여러 정상 API 트랜잭션이며 중간 실패 시 앞선 성공 처리는 남는다.

Cloud 앱·프리뷰·DB 컨테이너 중지 유지. 사용자 명시 승인에 따라 kgi-report-web-dev로 현재 누적 변경을 푸시한다.

쓴 에이전트: backend, QA/cleaner, security, PM(상속 GPT 모델). 메인은 전체 시험·기록·커밋·푸시 담당.
