# 대리 Z 시연용 우리 팀 작업함 목록 정리

## 범위와 근거
- Claude 이력 수신 중 사용자가 '우리팀 업무에서 공공기관 아닌 건을 제외하고 제안 현황과 맞추기'를 **현재의 새 요청**으로 확인했다.
- 추가 범위 답: **대리 Z의 시연 목록만 현재 제안 준비 현황과 맞추기**. 모든 공공기관팀의 제품 공통 규칙으로 변경하지 않는다.
- 당시 시연 PC에서는 fill10.py가 실행됐고 요약 미확정이던 한국도로교통공단 T1도 보완됐다. 준비이력8건(신규 인천교통공사·한국디자인진흥원2건), 작업이력6건(기존 샘플만)이 조회됐다. c79d24dd는 NEXT213 기록1줄이며 임시 fill10.py·summ.js와 시연 DB 데이터는 Git에 없다.
- 이후 제안서 작성 흐름을 조사하던 Claude 에이전트는 사용량 제한으로 실패했다. 후속 작성 담당·파일·제출 흐름이 실행됐다고 가정하지 않는다. 사용자는 이력이 더 남았다고 했으므로 이번 구현이 끝난 뒤 계속 받는다.

## 구현
- 실제 화면은 frontend/js/designer.js, API는 /tasks/board?scope=team. '우리 팀 업무'에는 공백이 있다.
- DemoTaskBoardSettings: 기본 OFF·대상 사번 공란. 명시적으로 켜면 사번7자리와 로컬 MySQL/H2 메모리 데이터소스를 검사한다. 제품 코드에1655734를 기본값으로 넣지 않는다. 모든 환경 설정 사본은 OFF다.
- 운영 Oracle·JNDI·원격/복수 호스트·다른 데이터소스 URL 재정의는 활성화를 거절한다. MySQL은 정확한 localhost/127.0.0.1/[::1]과 유효 포트, 명시한5종 연결 옵션의 허용값만 받는다. H2 실행 옵션과 socketFactory·propertiesTransform 등은 허용하지 않는다.
- DemoTaskBoardScope가 기존 허용 팀 행과 PrepBoardService.list(me,false,mine)의 실제 건을 교집합으로 줄인다. 건 번호뿐 아니라 기관 번호도 일치해야 하며, GoalTeamScope의 공공기관팀 소관(공공기관·교육청·지방공기업·공기업 별칭)만 남긴다.
- 지정한 활성 영업 계정에만 적용한다. 내 업무 목록·건수, 다른 계정, 부서장 읽기 전용 경로, 상세 열람·쓰기 권한은 그대로다. 팀 행과 counts.team을 함께 계산해 표·단추 건수를 맞춘다. 기본 내 업무 화면에서도 팀 단추 건수는 같은 결과다.
- 공고 마감 등 표시 정보는 작업함의 기존 서버 판정을 유지한다. 시연용 가짜 작업을 만들거나 TASKS·기관 종류·배정·부서를 조작해 숨기지 않는다. 실제 제안서 작업이 없는 현황 건은 목록에 새로 넣지 않는다.
- 적용 시 표 위에 시연 범위 안내를 표시한다. 기존 I.TYPE를 ANSI 공통 SELECT에 추가한 것이므로 DDL·데이터 마이그레이션은 없다. Oracle11g·MySQL 쿼리 구조를 유지했다.

## 적용과 실제 확인 범위
- Cloud에는 원래 시연 PC의 계정·진행 데이터가 없고, Windows PC의 localhost:8080에 직접 접속할 수 없다. 이번 작업에서 DB·파일 업로드·업무 단계·이력 데이터를 바꾸지 않았다. Cloud 앱·DB도 계속 중지다.
- 원래 PC에는 새 WAR와 git 미추적 config/application.properties 설정이 필요하다. tools/demo/task-board-demo.properties.example과 README의 적용·원복 절차를 제공했다. 이 상태를 '시연 PC 반영 완료'라고 보고하지 않는다.
- compare_task_board.py는 원래 PC의 GET3개(prep-board mine, tasks/board team, institutions)만 비교한다. 공공 소관의 실제 교집합, 제외 대상, 현황에만 있는 건을 JSON으로 출력한다. HTTP 실패를 빈 목록으로 해석하지 않고 외부 주소·리다이렉트를 거부한다. 원본 데이터 생성·삭제·업로드는 없다.
- 표시 건수가11개가 된다고 약속하지 않는다. 기존 작업함 작업이 없거나 기존 열람 범위에 없는 건은 그대로 빠진다. 사용자가 다음에 제공하는 실제 작업함 조회 결과로 최종 원래 PC 상태를 확인해야 한다.

## 검증
- 관련 Java44건, 전체 Java4775건 실패0·오류0·건너뜀5(4770통과). 기본OFF·다른 사용자·내 업무·교육청/지방공기업 포함·비공공/다른 회차/기관 불일치 제외·작업 없는 준비 건 미생성 및 원래 TASKS 수 유지 확인.
- 프런트 전체3211건 통과. 읽기 전용 비교 도구4건 통과.
- 독립 보안·UI 정적 검토 차단 사항 없음. 보고서 cloud_demo_taskboard_security.md, cloud_demo_taskboard_UI.md. 실제 브라우저·Oracle 실행은 검증하지 않았다.
- 로그 /workspace/ggreport-project-review/demo-taskboard-java.log, demo-taskboard-full-java.log, demo-taskboard-full-frontend.log, demo-taskboard-package.log.
- 사용자 시험은 docs/시험안내/2026-12-16_cloud_묶음확인.html에 누적하며 별도 확인 요청을 반복하지 않는다. 적용 전후는 docs/design_history/index.html에 추가했다.
- 쓴 에이전트: backend 설계·구현·시험, PM 범위 검토, 독립 security, 독립 UI(상속 GPT 모델). main은 프런트·비교 도구·설정·기록과 최종 전체 검증을 수행했다.

### 최종 WAR
- package 성공, 로그 demo-taskboard-package.log. 실제 서버는 기동하지 않았으며 원래 PC 활성화는 여전히 별도 단계다.
