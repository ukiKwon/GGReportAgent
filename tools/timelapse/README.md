# 화면 변경 타임랩스

`docs/design_history/index.html`의 전/후 장을 화면별·시간순으로 이어 재생하는 오프라인 단일 HTML을 만든다.

```
node tools/timelapse/build.mjs      # 이 PC: "/c/Program Files/nodejs/node" tools/timelapse/build.mjs
```

- 결과: `docs/design_history/timelapse/index.html` (브라우저로 바로 연다, 외부 자원 없음). 직접 고치지 않는다 — 다시 빌드하면 덮어쓴다.
- 원천: design_history의 `section.ch`(제목·날짜·왜·`.ba` 전/후 모형·표)와 `git log -- frontend/`(커밋 눈금). 장을 더한 뒤 다시 돌리면 갱신된다.
- 화면 모양·동작은 `template.html`, 화면 묶음 규칙(제목 낱말 → 화면)은 `build.mjs`의 `SCREENS`를 고친다. 어디에도 안 걸리면 '공통 모양', '에이전트 대시보드' 장은 뺀다.
- 숫자 표(`.ba` 밖의 표)나 `good/bad` 숫자가 2개 이상인 장을 '중요한 장'으로 보고, 자동 빨리 감기 때 그 장에서 멈춘다.
- `.ba` 모형이 없는 장은 '화면|전|후' 표나 '전: … 후: …' 문장으로 글 카드를 만들어 보여 준다.
- 특정 장 바로 열기: 주소 뒤에 `#scope=board&pos=5&phase=after&split=1` (scope는 `SCREENS`의 id 또는 `all`).
