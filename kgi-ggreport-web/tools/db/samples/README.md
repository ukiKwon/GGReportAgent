# 시연 표본 데이터 (행사 일정·제안 준비·목표/관심 기관)

로컬 MySQL 전용. 회사·운영 DB에는 넣지 않는다. 가상 데이터이며 외부 다운로드는 없다.

## 필요 조건
- DB 마이그레이션이 최신까지 적용돼 있을 것(`tools/db/apply-mysql.mjs`)
- 영업팀(ACTIVE) 계정이 하나 이상
- Node 18 이상, `mysql` 실행 파일

## 실행 (명령 프롬프트 cmd, 저장소 루트)
```
set NODE=C:\경로\node.exe            (node 가 PATH 에 없을 때만)
kgi-ggreport-web\tools\db\samples\evs_sample.cmd check
kgi-ggreport-web\tools\db\samples\evs_sample.cmd apply
kgi-ggreport-web\tools\db\samples\evs_sample.cmd undo
```
옵션: `--mysql "C:\...\mysql.exe" --db ggreportdb --user root --port 3306 --upload-dir "D:\...\prep-attach"`
비밀번호는 mysql 이 묻는다(apply 는 두 번). 파일에 저장하지 않는다.

`--upload-dir` 은 서버 설정 `ggreport.prep-attach-dir` 과 같아야 첨부 내려받기가 된다. 기본값은 `kgi-ggreport-web/data/prep-attach`(서버를 `kgi-ggreport-web/`에서 띄울 때).

## 내용
24개 기관 모두 제안 발표와 협약까지 끝난 상태(선정, KB국민은행 약정 2027-01-01 ~ 2030-12-31). 날짜는 2026-11-02 ~ 12-07 고정(평일).
서울 10개 구의 가격결정위원회는 2026-11-10 10:00 한 번, 나머지 14곳은 서로 다른 날.

## 참석 배치
행사 시각과 참석(대표·본부장·기관영업부장·기관사업부장)은 `apply` 때 스크립트가 겹치지 않게 만든다(SQL 파일만 따로 실행하면 안 된다).
`apply --with-pending` 은 참석 값에 '대기'를 섞는다(기본은 참석·불참만. 화면의 '대기' 표시가 들어온 뒤에 쓴다).
`apply` 끝의 `참석_겹침_위반`·`이사회_참석_위반` 은 0 이어야 한다.

## 폴더
제안서 확정본 파일은 서버 설정 `ggreport.output-root` 아래에 놓는다. 기본값 `C:/ggreport-out-local` 과 다르면 `--output-root` 로 알린다.

## 순서
`apply` 는 표본이 없는 DB에만 된다. 이전 판이 들어 있으면 `undo` 뒤 `apply`.

## 화면에서 알아 둘 것
- 행사 일정 관리의 기본 조회는 '오늘-31일'부터다. 시간이 지나면 11월 행사가 기본 화면에서 빠진다(조회 기간을 넓히면 보인다).
- 협약이 끝난 건은 보이지만 고칠 수 없고 '다음 행사'는 비어 있다.
- 이사회 자료는 확정 상태만 있고 표 값은 비어 있다.

## 섞이는 곳
목표/관심 기관 설정의 올해 목표 수와 성과 통계, 금고 약정, 제안 준비 현황, 행사 일정, 달력·알림에 표본이 함께 보인다. 시연이 끝나면 `undo`.
