'use strict';
// 데이터 표 머리·칸 가로·세로 가운데 정렬 (사용자 11-26, design-reviewer 11-26 표 정렬 전수 조사 0d 공통부)
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const ROOT = path.join(__dirname, '..');
const html = fs.readFileSync(path.join(ROOT, 'index.html'), 'utf8');
const css = html.slice(html.indexOf('<style>'), html.indexOf('</style>')).replace(/\/\*[\s\S]*?\*\//g, '');

function rule(sel) {
  const i = css.indexOf(sel + ' {');
  assert.ok(i >= 0, sel + ' 규칙이 있어야 한다');
  return css.slice(i, css.indexOf('}', i));
}

test('.ad-table 머리·칸: 가로 가운데 + 세로 가운데', function () {
  const r = rule('.ad-table th, .ad-table td');
  assert.ok(/text-align:\s*center/.test(r));
  assert.ok(/vertical-align:\s*middle/.test(r));
  assert.ok(!/text-align:\s*left/.test(r));
});

test('여러 줄 사유 칸(tm-t-reason)만 왼쪽·첫 줄 기준선 예외', function () {
  const r = rule('.ad-table td.tm-t-reason');
  assert.ok(/text-align:\s*left/.test(r));
  assert.ok(/vertical-align:\s*baseline/.test(r));
});

test('결재 카드 목표 변경 메모(.ad-table.ap-tc .tc-memo)는 왼쪽, vertical-align 선언 없음', function () {
  const r = rule('.ad-table.ap-tc .tc-memo');
  assert.ok(/text-align:\s*left/.test(r));
  assert.ok(!/vertical-align/.test(r));
});

// ── 사용자 11-26: 머리값은 무조건 가운데, 금액 칸은 오른쪽, 그 밖은 가운데·세로 가운데 ──
const CENTER_RULES = [
  '.pt-tt thead th', '.pt-tt td, .pt-tt tbody th',
  '.mn-spk-tbl th, .mn-spk-tbl td', '.rs-tt th, .rs-tt td', '.wf-cov th, .wf-cov td',
  '.dc-hits th', '.dc-hits td', '.dc-hits .c-cnt',
  '.pl-tbl th', '.pl-tbl td', '.pl-tbl th.pl-bud', '.pl-dlg-tbl th', '.pl-dlg-tbl td',
  '.ib-table td.ib-num', '.ib-table th.ib-num',
  '.pb-t thead th.pb-corner', '.ts-doc th', '.ts-score .ts-doc thead th',
  '.isf-tbl th', '.isf-years thead th', '.isf-years th:first-child, .isf-years td:first-child', '.isf-hist th, .isf-hist td',
  '.more-table th', '.more-table td'
];

test('대상 표 머리·칸은 가운데(text-align:center)', function () {
  CENTER_RULES.forEach(function (sel) {
    assert.ok(/text-align:\s*center/.test(rule(sel)), sel + ' 은 center 여야 한다');
  });
});

test('표 머리·칸 세로 가운데(rs-tt 머리는 아래 맞춤 아님)', function () {
  ['.pt-tt thead th', '.pt-tt td, .pt-tt tbody th', '.rs-tt thead th', '.rs-tt th, .rs-tt td', '.wf-cov th, .wf-cov td',
    '.dc-hits th', '.dc-hits td', '.pl-tbl th', '.pl-dlg-tbl th', '.pl-dlg-tbl td', '.ts-doc th',
    '.isf-tbl th', '.isf-hist th, .isf-hist td', '.more-table th', '.more-table td', '.cr-table td', '.ib-table td'
  ].forEach(function (sel) {
    assert.ok(/vertical-align:\s*middle/.test(rule(sel)), sel + ' 은 세로 가운데여야 한다');
  });
  assert.ok(!/vertical-align:\s*bottom/.test(rule('.rs-tt thead th')));
});

test('금액 칸은 오른쪽: 사업 예산(.pl-bud 칸)·요약 연평잔(.ts-doc .m)·연도 표 칸', function () {
  assert.ok(/text-align:\s*right/.test(rule('.pl-tbl th.pl-bud, .pl-tbl td.pl-bud')));
  assert.ok(/text-align:\s*center/.test(rule('.pl-tbl th.pl-bud')), '예산 머리는 가운데');
  assert.ok(css.indexOf('.pl-tbl th.pl-bud {') > css.indexOf('.pl-tbl th.pl-bud, .pl-tbl td.pl-bud {'), '머리 center 규칙이 칸 right 규칙보다 뒤여야 이긴다');
  assert.ok(/text-align:\s*right/.test(rule('.ts-doc .m')));
  assert.ok(/text-align:\s*right/.test(rule('.isf-years th, .isf-years td')));
});

test('예외: 사업명·분야 줄·문맥 줄·요청 문장·요약 값·입력 칸은 왼쪽', function () {
  assert.ok(/text-align:\s*left/.test(rule('.pl-tbl td.pl-nm')) && !/vertical-align/.test(rule('.pl-tbl td.pl-nm')));
  assert.ok(/text-align:\s*left/.test(rule('.pl-tbl .pl-fld th')));
  assert.ok(/text-align:\s*left/.test(rule('.dc-ctx td, .dc-hits .dc-ctx td')));
  assert.ok(/text-align:\s*left/.test(rule('.cr-table tr.cr-ask td')));
  assert.ok(/text-align:\s*left/.test(rule('.isf-tbl td')));
  assert.ok(/text-align:\s*left/.test(rule('.ts-doc th, .ts-doc td')), '요약 값 칸은 left(머리 th만 center)');
});

test('칸 안 flex·버튼은 가운데를 따른다', function () {
  assert.ok(/justify-content:\s*flex-start/.test(rule('.pt-tt .pt-cell')) && /text-align:\s*left/.test(rule('.pt-tt tbody th[scope=row]')));   // 시작화면 행 머리 기관 이름 칸은 몸통만 왼쪽(사용자 11-26)
  assert.ok(/text-align:\s*inherit/.test(rule('.mn-open')));
  assert.ok(/text-align:\s*inherit/.test(rule('.pb-nm')));
});

// ── 사용자 11-26 승인(ca f41e496e) '행 머리 이름 칸' 예외 확대: 가변 길이 기관·메뉴·항목 이름 칸은 몸통만 왼쪽, 머리값은 가운데 ──
const NAME_LEFT = [
  '.rs-tt tbody th[scope=row]', '.pb-t tbody th', '.ad-perms tbody th', '.wf-ov tbody td:first-child',
  '.cr-table td.cr-inst', '.dc-hits td.c-name', '.more-table td:first-child', '.pl-dlg-tbl td:first-child',
  '.wf-cov tr.ok > td:first-child, .wf-cov tr.gap > td:first-child, .wf-cov tr.none > td:first-child',
  '.ad-table.bd-l-tbl td.bd-l-name', '.pp-files .ad-table.pp-ftbl td.pp-fname'   // 사용자 11-26 권장안 승인: 이사회 자료 목록 기관명·제안서 첨부 파일명
];

test('행 머리 이름 칸은 몸통만 왼쪽', function () {
  NAME_LEFT.forEach(function (sel) {
    const r = rule(sel);
    assert.ok(/text-align:\s*left/.test(r), sel + ' 은 left 여야 한다');
    assert.ok(!/text-align:\s*center/.test(r), sel + ' 에 center 가 남으면 안 된다');
  });
});

test('그 표들의 머리값은 그대로 가운데', function () {
  ['.rs-tt th, .rs-tt td', '.pb-t thead th', '.pb-t thead th.pb-corner', '.ad-table th, .ad-table td',
    '.dc-hits th', '.more-table th', '.pl-dlg-tbl th', '.wf-cov th, .wf-cov td'
  ].forEach(function (sel) { assert.ok(/text-align:\s*center/.test(rule(sel)), sel + ' 머리는 center'); });
});

test('왼쪽 규칙이 같은 표의 가운데 규칙보다 뒤에 있다', function () {
  [['.more-table td', '.more-table td:first-child'], ['.pl-dlg-tbl td', '.pl-dlg-tbl td:first-child'],
    ['.dc-hits td', '.dc-hits td.c-name'], ['.rs-tt th, .rs-tt td', '.rs-tt tbody th[scope=row]'],
    ['.ad-table.bd-l-tbl th, .ad-table.bd-l-tbl td', '.ad-table.bd-l-tbl td.bd-l-name'],
    ['.pp-files .ad-table.pp-ftbl th, .pp-files .ad-table.pp-ftbl td', '.pp-files .ad-table.pp-ftbl td.pp-fname']
    // .ad-perms tbody th 는 .ad-table th 보다 앞 줄이지만 선택자 우선순위(0,1,2 > 0,1,1)로 이긴다 — 순서 검사 제외
  ].forEach(function (p) {
    assert.ok(css.indexOf(p[1] + ' {') > css.indexOf(p[0] + ' {'), p[1] + ' 가 ' + p[0] + ' 뒤여야 한다');
  });
});

test('기관 이름 칸 부제(.cr-sub)는 이름과 같은 왼쪽 선', function () {
  assert.ok(/margin-left:\s*0/.test(rule('.cr-table td.cr-inst .cr-sub')));
});

test('짧고 고른 이름·라벨 칸과 사용자 지정 표는 가운데 유지', function () {
  assert.ok(/\.ad-grid tbody th \{[^}]*text-align:\s*center/.test(css));          // 역할
  assert.ok(!/\.mn-spk-tbl tbody th \{[^}]*text-align:\s*left/.test(css));         // 참석자 N
  assert.ok(!/\.ap-changes th:first-child|\.ap-changes tbody th \{/.test(css));    // 결재 카드 1–3줄
  assert.ok(/text-align:\s*center/.test(rule('.isf-years th:first-child, .isf-years td:first-child')));
});

test('여러 줄 본문 칸이 있는 줄은 줄 전체를 첫 줄 기준선(baseline)으로', function () {
  assert.ok(/vertical-align:\s*baseline/.test(rule('.pl-tbl td')), '.pl-tbl td 는 baseline');
  assert.ok(/vertical-align:\s*baseline/.test(rule('.ap-tc td, .ap-tc th')), '.ap-tc td, th 는 baseline');
  const sel = '.ad-table tr:has(> td.tm-t-reason) > td';
  const i = css.indexOf(sel);
  assert.ok(i >= 0, sel + ' 규칙이 있어야 한다');
  assert.ok(/vertical-align:\s*baseline/.test(css.slice(i, css.indexOf('}', i))));
  assert.ok(/text-align:\s*center/.test(rule('.ad-table td.tm-t-reason > .dg-hint:only-child')), '빈 메모 — 는 가운데');
});

test('빈 표 한 줄(.tb-empty, 12-14 A안): 가운데·세로 가운데, 48px, 14px 400 muted, 표 아래 문장 규칙 없음', function () {
  const r = rule('table tbody tr.tb-empty.tb-empty > td');
  assert.ok(/text-align:\s*center\s*!important/.test(r));
  assert.ok(/vertical-align:\s*middle\s*!important/.test(r));
  assert.ok(/height:\s*48px/.test(r) && /padding:\s*7px 16px/.test(r) && /font-size:\s*14px/.test(r) && /font-weight:\s*400/.test(r) && /color:\s*var\(--muted\)/.test(r));
  assert.ok(/background:\s*transparent/.test(rule('table tbody tr.tb-empty.tb-empty:hover > *')), 'hover 바탕 없음');
  // qa P2-1·P2-2: 표별 hover·td 규칙(.hb-tt/.pt-tt/.rs-tt/.rs-tt.eh-tt)보다 우선순위가 높아야 한다 — tb-empty 클래스가 둘 이상(0,2,3)이면 (0,2,2)·(0,2,1)을 이긴다
  assert.ok(/tr\.tb-empty\.tb-empty:hover/.test(css) && /tr\.tb-empty\.tb-empty > td/.test(css));
  assert.ok(css.indexOf('.rs-tt.eh-tt th, .rs-tt.eh-tt td') >= 0, '덮을 수 있는 규칙이 있다(그래서 우선순위를 높였다)');
  assert.ok(/height:\s*32px/.test(rule('.tb-empty-in > button')) && /flex-wrap:\s*wrap/.test(rule('.tb-empty-in')));
  assert.ok(css.indexOf('.tb-empty-note') < 0 && css.indexOf('tr.tb-empty td { height:41px') < 0 && css.indexOf('.tb-empty td { height:38px') < 0, '옛 규칙 삭제');
  assert.ok(css.indexOf('.pt-tt tr.emp') < 0 && css.indexOf('.rs-tt tr.emp') < 0, '0건 줄을 합친 표의 tr.emp 규칙 삭제');
  assert.ok(/font-size:\s*14px/.test(rule('.ap-empty-t')) && /text-align:\s*left/.test(rule('.ap-empty-t')));
});

test('열 폭·원문 표기 후속(design 11-26 실측)', function () {
  assert.ok(css.indexOf('.rs-tt col.c-tag { width:104px; }') >= 0);
  assert.ok(rule('.rs-tt').indexOf('min-width:960px') >= 0, '.rs-tt 최소 폭 960');
  assert.ok(css.indexOf('c-prep') < 0, '제안 진행 열 폭 규칙 없음(12-13)');
  assert.ok(/text-align:\s*left/.test(rule('.pl-bud .db-why.pl-bud-src')), '원문 표기 문장만 왼쪽');
  assert.ok(!/text-align:\s*left/.test(rule('.pl-bud .db-why')), '예산 칸 사실 문구는 열(오른쪽)을 따른다');
  assert.ok(/padding:\s*4px 4px/.test(rule('.pb-t thead th')));
});
