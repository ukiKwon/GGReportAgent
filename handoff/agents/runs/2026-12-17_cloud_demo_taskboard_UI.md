# 시연 계정 제안서 작업 목록 · UI 독립 정적 검토

- 검토자: UI 검토 에이전트(부모 모델 상속). main의 구현과 별도 정적 검토다.
- 읽은 범위: frontend/js/designer.js 변경, frontend/test/designer-board-1211.test.js의 시연 안내 시험, DemoTaskBoardScope.java, TaskBoardService.java의 list 경로.
- 브라우저·Java·추가 시험은 실행하지 않았다. 사용자 PC 설정을 적용하거나 화면을 재기동하지 않았다.

## 결론
현재 소스의 정적 검토에서 차단 사항은 발견하지 않았다. 이 보고는 실제 PC 적용·목록 건수 실측 완료를 의미하지 않는다.

## 확인한 내용
- 안내문은 scope가 team이고 서버 payload의 demo_scope가 Boolean true일 때만 보인다. 문자열 'true', 누락·false, mine 보기에서는 보이지 않는다. 관련 frontend 시험이 이 조건을 다룬다.
- 문구는 ‘시연 범위: 내 제안 준비 현황의 공공기관팀 건 중 제안서 작업이 있는 건’이다. 제품 안내에 설정 키나 사번·구현 용어를 넣지 않는다. 기존 tb-scopeline을 재사용하고 추가 입력·탐색 동작은 없다.
- 서버 applies는 스위치·지정 계정·ACTIVE 영업 역할을 검사한다. 따라서 다른 사용자의 payload에는 시연 안내가 켜지지 않는다. UI가 사용자 사번을 하드코딩해 가짜 안내를 만드는 경로가 아니다.
- DemoTaskBoardScope.filter는 기존 권한으로 보이는 teamRows에서 출발하여 내 제안 준비 현황의 bid_case_id 및 institution_id가 일치하고 기관 종류의 소관 팀이 공공기관팀인 행만 남긴다. 화면에서 행을 숨기거나 숫자를 고정하는 방식이 아니다.
- TaskBoardService는 필터링된 teamRows로 items와 teamRows.size를 만들고 finish로 내려준다. 화면 건수는 payload.counts를 사용한다. 내 업무 목록·건수는 별도 mine 기준을 유지한다.
- 이 범위 제한은 조회용이며 작업 삭제·생성·기존 쓰기 권한 변경을 추가하지 않는다.

## 산출물·한계
- docs/design_history/index.html에 section.ch#cloud-demo-taskboard-20261217을 추가했다. 실제 캡처가 아닌 모의 전후 예시이고 사용자 PC 미적용 상태임을 명시했다.
- 긴 안내의 실제 좁은 폭 줄바꿈·화면 낭독·사용자 PC의 실제 행과 건수는 측정하지 않았다. 자동 시험 결과와 실제 적용 결과를 구분해 보고해야 한다.
