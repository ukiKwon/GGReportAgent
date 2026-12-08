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

## 날짜
행사·마감일은 apply 한 날 기준이다. 시연이 밀려 날짜를 새로 맞추려면 `undo` 뒤 `apply`. `apply`만 다시 돌리면 이미 있는 날짜는 바뀌지 않는다.
이전 판(첨부·목표 없이 SQL 만)을 이미 넣은 DB도 날짜를 새로 맞추려면 같은 순서로 한다.

## 섞이는 곳
목표/관심 기관 설정의 올해 목표 수와 성과 통계, 제안 준비 현황, 행사 일정, 달력·알림에 표본이 함께 보인다. 시연이 끝나면 `undo`.
