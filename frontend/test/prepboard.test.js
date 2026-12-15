const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pb = require('../js/prepboard.js');
const prep = require('../js/prep.js');

const SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prepboard.js'), 'utf8');
const PREP_SRC = fs.readFileSync(path.join(__dirname, '..', 'js', 'prep.js'), 'utf8');
const HTML = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');

// 엑셀과 같은 27칸(BOARD 자동 칸·SUBMIT_APPR 부모 칸 없음 — main 결정 11-23)
function col(cd, label, group, kind) { return { col_cd: cd, label: label, group: group || null, kind: kind || 'MANUAL', editable: (kind || 'MANUAL') === 'MANUAL' }; }
const COLUMNS = [
  col('NOTICE_CHECK', '입찰공고확인', null, 'NOTICE'), col('INST_ANALYSIS', '기관 정보 분석', null, 'AUTO'), col('PROFIT', '수익성분석', null, 'AUTO'),
  col('FIN_COMMITTEE', '가격결정위원회'), col('BIZ_COMMITTEE', '출연금심의위원회'),
  col('BOARD_SECRETARIAT', '사무국', 'BOARD'), col('BOARD_AUDIT', '감사·감시', 'BOARD'), col('BOARD_COMPLIANCE', '준법', 'BOARD'),
  col('PROPOSAL', '제안서', null, 'AUTO'), col('PRESENT_DOC', '발표자료'), col('SUBMIT_DOCS', '제출서류'),
  col('SUBMIT_MONITOR', '감시', 'SUBMIT_APPR'), col('SUBMIT_PROPERTY', '재산상이익', 'SUBMIT_APPR'),
  col('PT', 'PT'), col('RESULT', '결과발표'), col('PRIORITY_NEGO', '우선협상'), col('AGREE_LEGAL', '협약서'),
  col('CONTRACT_AUDIT', '감사·감시', 'CONTRACT_APPR'), col('CONTRACT_STRATEGY', '전략', 'CONTRACT_APPR'),
  col('CONTRACT_PROPERTY', '재산상이익', 'CONTRACT_APPR'), col('CONTRACT_BRANCH', '영업점안내', 'CONTRACT_APPR'),
  col('ATM', 'ATM', 'AFTER_CARE'), col('KB_CARD', 'KB카드', 'AFTER_CARE'), col('IT_BUILD', '전산구축', 'AFTER_CARE'), col('VIP', 'VIP 지정', 'AFTER_CARE'), col('RATE_APPROVAL', '적용 금리 확인', 'AFTER_CARE'), col('CEREMONY', '협약식'),
];
const GROUPS = { BOARD: '이사회', SUBMIT_APPR: '제안서제출품의', CONTRACT_APPR: '협약체결품의', AFTER_CARE: '사후 관리' };
const MARKS = [{ mark_cd: 'DONE', symbol: 'V', name: '완료' }, { mark_cd: 'IN_PROGRESS', symbol: '△', name: '진행' },
               { mark_cd: 'NA', symbol: '-', name: '비대상' }, { mark_cd: 'NONE', symbol: '', name: '시작 전' }];
const infos = pb.colInfos(COLUMNS, GROUPS);
function infoOf(cd) { return infos.filter(function (i) { return i.cd === cd; })[0]; }

function row(o) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '청주시', state_cd: 'IN_PROGRESS', state_name: '사전준비 중', ended: false,
    assignee_names: ['1대리'], current_banks: [], can_view: true, can_check: true, is_mine: true, cells: {} }, o || {});
}

// ── 열 머리 2단 ──
test('headModel: 27칸 → 머리 1행 17칸(묶음 4개 colspan 3·2·4·5) + 2행 하위 14칸, 묶음 없는 칸은 rowspan', function () {
  assert.strictEqual(COLUMNS.length, 27);
  const h = pb.headModel(COLUMNS, GROUPS);
  assert.strictEqual(h.top.length, 17);
  assert.strictEqual(h.sub.length, 14);
  const groups = h.top.filter(function (t) { return t.type === 'group'; });
  assert.deepStrictEqual(groups.map(function (g) { return [g.label, g.span]; }), [['이사회', 3], ['제안서제출품의', 2], ['협약체결품의', 4], ['사후 관리', 5]]);
  assert.deepStrictEqual(h.sub.map(function (s) { return s.label; }), ['사무국', '감사·감시', '준법', '감시', '재산상이익', '감사·감시', '전략', '재산상이익', '영업점안내', 'ATM', 'KB카드', '전산구축', 'VIP 지정', '적용 금리 확인']);
  assert.deepStrictEqual(h.sub.filter(function (s) { return s.gs; }).map(function (s) { return s.cd; }), ['BOARD_SECRETARIAT', 'SUBMIT_MONITOR', 'CONTRACT_AUDIT', 'ATM']);
  const singles = h.top.filter(function (t) { return t.type === 'single'; });
  assert.strictEqual(singles.length, 13);
  assert.strictEqual(singles[0].label, '입찰공고확인');
  assert.deepStrictEqual(singles.filter(function (t) { return t.auto; }).map(function (t) { return t.cd; }), ['INST_ANALYSIS', 'PROFIT', 'PROPOSAL']);
  // 열 순서는 서버 columns[] 순서 그대로
  assert.deepStrictEqual(infos.map(function (i) { return i.cd; }), COLUMNS.map(function (c) { return c.col_cd; }));
});

test('headModel: 하위 칸 이름이 묶음 이름과 같으면 2행 라벨 \'전체\'(서버가 묶음 대표 칸을 줄 때)', function () {
  const cols = [col('BOARD', '이사회', 'BOARD', 'AUTO'), col('BOARD_SECRETARIAT', '사무국', 'BOARD')];
  const h = pb.headModel(cols, GROUPS);
  assert.deepStrictEqual(h.sub.map(function (s) { return s.label; }), ['전체', '사무국']);
  const i = pb.colInfos(cols, GROUPS);
  assert.strictEqual(i[0].fullLabel, '이사회');
  assert.strictEqual(i[1].fullLabel, '이사회 › 사무국');
  assert.deepStrictEqual(pb.headModel(null, null), { top: [], sub: [] });
});

test('colInfos: 묶음 이름이 없는 groups 키는 키 이름을 쓰고, 손 칸만 editable', function () {
  const i = pb.colInfos([col('X', '칸', 'ZZ')], {});
  assert.strictEqual(i[0].fullLabel, 'ZZ › 칸');
  assert.strictEqual(infoOf('NOTICE_CHECK').editable, false);
  assert.strictEqual(infoOf('INST_ANALYSIS').editable, false);
  assert.strictEqual(infoOf('PT').editable, true);
  assert.strictEqual(infoOf('BOARD_SECRETARIAT').gs, true);
  assert.strictEqual(infoOf('BOARD_AUDIT').gs, false);
});

// ── 날짜 ──
test('dateText는 늘 MM-DD, yearText는 올해가 아닐 때만 YY년, 읽을 수 없으면 빈 글자', function () {
  assert.strictEqual(pb.dateText('2026-11-20'), '11-20');
  assert.strictEqual(pb.dateText('2025-12-30'), '12-30');
  assert.strictEqual(pb.yearText('2026-11-20', '2026-11-23'), '');
  assert.strictEqual(pb.yearText('2025-12-30', '2026-11-23'), '25년');
  assert.strictEqual(pb.yearText('2027-01-02T00:00:00', '2026-11-23'), '27년');
  ['', null, undefined, 'abc', '2026/11/20'].forEach(function (v) {
    assert.strictEqual(pb.dateText(v), '');
    assert.strictEqual(pb.yearText(v, '2026-11-23'), '');
  });
  assert.strictEqual(pb.fullDate('2026-11-20T10:00'), '2026-11-20');
  assert.strictEqual(pb.fullDate('x'), '');
  assert.strictEqual(pb.hm(new Date(2026, 10, 23, 9, 5)), '09:05');
});

// ── 칸 모양 ──
test('cellModel: kind·mark별 모양(공고·자동·손 칸, 틴트, 누를 수 있는가)', function () {
  const r = row();
  const notice = pb.cellModel(infoOf('NOTICE_CHECK'), r, { source: 'NOTICE', mark_cd: null, notice_status_name: ' 공고 진행 중 ' }, '2026-11-23');
  assert.strictEqual(notice.mark, ''); assert.strictEqual(notice.noticeText, '공고 진행 중'); assert.strictEqual(notice.button, false); assert.strictEqual(notice.tint, '');
  const auto = pb.cellModel(infoOf('INST_ANALYSIS'), r, { source: 'AUTO', mark_cd: 'DONE', marked_on: '2026-11-18' }, '2026-11-23');
  assert.strictEqual(auto.glyph, 'done'); assert.strictEqual(auto.date, ''); assert.strictEqual(auto.button, false); assert.strictEqual(auto.tint, 'DONE');
  const done = pb.cellModel(infoOf('BOARD_SECRETARIAT'), r, { mark_cd: 'DONE', marked_on: '2026-11-22', rev_no: 3 }, '2026-11-23');
  assert.strictEqual(done.button, true); assert.strictEqual(done.revNo, 3); assert.strictEqual(done.tint, 'DONE'); assert.strictEqual(done.date, '');
  const prog = pb.cellModel(infoOf('PT'), r, { mark_cd: 'IN_PROGRESS', marked_on: '2026-11-22' }, '2026-11-23');
  assert.strictEqual(prog.glyph, 'prog'); assert.strictEqual(prog.tint, 'IN_PROGRESS');
  const na = pb.cellModel(infoOf('PT'), r, { mark_cd: 'NA', marked_on: '2026-11-22' }, '2026-11-23');
  assert.strictEqual(na.glyph, 'na'); assert.strictEqual(na.tint, ''); assert.strictEqual(na.date, '');
  const none = pb.cellModel(infoOf('PT'), r, { mark_cd: 'NONE', marked_on: '2026-11-22' }, '2026-11-23');
  assert.strictEqual(none.glyph, ''); assert.strictEqual(none.date, ''); assert.strictEqual(none.button, true);
  // 모르는 값·빈 값은 시작 전
  assert.strictEqual(pb.cellModel(infoOf('PT'), r, { mark_cd: 'WEIRD' }, '').mark, 'NONE');
  assert.strictEqual(pb.cellModel(infoOf('PT'), r, null, '').mark, 'NONE');
});

test('cellModel: 담당이 아닌 행·끝난 행은 누를 수 없고, 끝난 행은 칸 색도 없다', function () {
  const notMine = row({ can_check: false });
  assert.strictEqual(pb.cellModel(infoOf('PT'), notMine, { mark_cd: 'DONE' }, '').button, false);
  assert.strictEqual(pb.cellModel(infoOf('PT'), notMine, { mark_cd: 'DONE' }, '').tint, 'DONE');
  const ended = row({ ended: true, can_check: true });
  const m = pb.cellModel(infoOf('PT'), ended, { mark_cd: 'DONE' }, '');
  assert.strictEqual(m.button, false); assert.strictEqual(m.tint, '');
  assert.strictEqual(pb.cellModel(infoOf('INST_ANALYSIS'), ended, { mark_cd: 'DONE' }, '').tint, '');
});

test('cellAria: 색·글리프가 아니라 말로 전한다', function () {
  const r = row();
  assert.strictEqual(pb.cellAria(r, infoOf('BOARD_SECRETARIAT'), { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, MARKS, ''), '청주시 이사회 › 사무국: 완료, 2026-11-20 1대리 체크');
  assert.strictEqual(pb.cellAria(r, infoOf('PT'), { mark_cd: 'NONE' }, MARKS, ''), '청주시 PT: 시작 전');
  assert.strictEqual(pb.cellAria(r, infoOf('INST_ANALYSIS'), { mark_cd: 'DONE', marked_on: '2026-11-18' }, MARKS, ''), '청주시 기관 정보 분석: 완료, 2026-11-18, 시스템이 채움');
  assert.strictEqual(pb.cellAria(r, infoOf('NOTICE_CHECK'), { notice_status_name: '공고 진행 중' }, MARKS, ''), '청주시 입찰공고확인: 공고 진행 중, 공고 판정에서 가져옴');
  assert.ok(pb.cellAria(r, infoOf('NOTICE_CHECK'), {}, MARKS, '').indexOf('공고 상태 없음') > 0);
  assert.ok(pb.cellAria(r, infoOf('PT'), { mark_cd: 'DONE' }, MARKS, '').indexOf('V') < 0);
});

test('cellHtml: 손 칸 버튼·자동 칸 읽기 전용·글리프는 SVG(V·△ 글자 없음), 서버 값은 이스케이프', function () {
  const evil = '<img src=x onerror=alert(1)>';
  const r = row({ institution_name: evil, cells: {} });
  const btn = pb.cellHtml({ info: infoOf('PT'), row: r, cell: { mark_cd: 'DONE', marked_on: '2026-11-22', by_name: evil }, marks: MARKS, today: '2026-11-23', r: 0, c: 14 });
  assert.ok(btn.indexOf('<button type="button" class="pb-mk" tabindex="-1" aria-haspopup="menu" aria-expanded="false"') > 0);
  assert.ok(btn.indexOf('<svg class="pb-g done"') > 0 && btn.indexOf('pb-d') < 0, '완료 칸은 ✓만(저장한 날은 말풍선·aria에)');
  assert.ok(/ title="[^"]*체크한 날 2026-11-22/.test(btn));
  assert.ok(btn.indexOf('data-mk="DONE"') > 0 && btn.indexOf('data-col="PT"') > 0 && btn.indexOf('data-r="0" data-c="14"') > 0);
  assert.ok(btn.indexOf('<img') < 0 && btn.indexOf('&lt;img') > 0);
  const auto = pb.cellHtml({ info: infoOf('PROFIT'), row: r, cell: { mark_cd: 'IN_PROGRESS' }, marks: MARKS, today: '', r: 0, c: 3 });
  assert.ok(auto.indexOf('<button') < 0 && auto.indexOf('aria-readonly="true"') > 0 && auto.indexOf('class="is-auto"') > 0 && auto.indexOf('pb-g prog') > 0);
  const notice = pb.cellHtml({ info: infoOf('NOTICE_CHECK'), row: r, cell: { notice_status_name: evil }, marks: MARKS, today: '', r: 0, c: 1 });
  assert.ok(notice.indexOf('wf-badge pp-neutral pb-notice') > 0 && notice.indexOf('<img') < 0 && notice.indexOf('is-notice') > 0);
  const saving = pb.cellHtml({ info: infoOf('PT'), row: row(), cell: { mark_cd: 'DONE' }, marks: MARKS, today: '', r: 0, c: 1, saving: true });
  assert.ok(saving.indexOf('is-saving') > 0 && saving.indexOf('aria-busy="true"') > 0);
  const failed = pb.cellHtml({ info: infoOf('PT'), row: row(), cell: { mark_cd: 'NONE' }, marks: MARKS, today: '', r: 0, c: 1, failed: true });
  assert.ok(failed.indexOf('is-failed') > 0);
  [btn, auto, saving].forEach(function (h) { assert.ok(!/>\s*[V△]\s*</.test(h)); });
});

// 제출서류 칸(단계 id SUBMIT_DOCS): 필수 서류 숫자 — 사용자 12-03 '다 되면 체크만, 미달이면 n/m, 완료 표시는 손으로'. 숫자는 서버 칸 docs_listed·docs_required·docs_ready.
test('제출서류 칸: 미달이면 n/m, 필수가 다 체크되면 ✓만(날짜·완료 바탕 없음), 완료로 표시된 건은 ✓+바탕', function () {
  const r = row({ cells: {} }), SD = infoOf('SUBMIT_DOCS');
  const html = function (cell) { return pb.cellHtml({ info: SD, row: r, cell: cell, marks: MARKS, today: '2026-12-03', r: 0, c: 10 }); };
  const short = html({ mark_cd: 'NONE', docs_listed: 19, docs_required: 7, docs_ready: 5 });
  assert.ok(short.indexOf('<span class="pb-n">5/7</span>') > 0, '미달이면 n/m');
  assert.ok(short.indexOf('pb-g done') < 0 && short.indexOf('data-mk=') < 0 && short.indexOf('pb-d') < 0, '손 표시 전이면 글리프·바탕·날짜 없음');
  const all = html({ mark_cd: 'NONE', docs_listed: 19, docs_required: 7, docs_ready: 7 });
  assert.ok(all.indexOf('<svg class="pb-g done"') > 0 && all.indexOf('pb-n') < 0, '다 체크되면 숫자 없이 ✓');
  assert.ok(all.indexOf('data-mk=') < 0 && all.indexOf('pb-d') < 0, '완료 미표시면 날짜·완료 바탕이 없다');
  // 사용자 결정 (가): 손 표시가 완료가 아니면(진행 포함) 필수가 다 체크돼도 ✓만 — △·날짜·바탕 없음
  const progAll = html({ mark_cd: 'IN_PROGRESS', marked_on: '2026-12-02', docs_listed: 5, docs_required: 3, docs_ready: 3 });
  assert.strictEqual((progAll.match(/<svg class="pb-g/g) || []).length, 1, '글리프 하나');
  assert.ok(progAll.indexOf('pb-g done') > 0 && progAll.indexOf('pb-g prog') < 0 && progAll.indexOf('pb-d') < 0 && progAll.indexOf('data-mk=') < 0 && progAll.indexOf('pb-n') < 0, '진행 + 다 체크: ✓만');
  const doneAll = html({ mark_cd: 'DONE', marked_on: '2026-12-02', docs_listed: 19, docs_required: 7, docs_ready: 7 });
  assert.strictEqual((doneAll.match(/pb-g done/g) || []).length, 1, '손 표시가 이미 완료면 ✓를 두 번 그리지 않는다');
  assert.ok(doneAll.indexOf('data-mk="DONE"') > 0 && doneAll.indexOf('pb-d') < 0, '완료로 표시된 건: 바탕만, 저장한 날은 칸에 없다');
  const doneShort = html({ mark_cd: 'DONE', marked_on: '2026-12-02', docs_listed: 19, docs_required: 7, docs_ready: 5 });
  assert.ok(doneShort.indexOf('pb-n">5/7') > 0 && doneShort.indexOf('data-mk="DONE"') > 0, '완료인데 부족하면 둘 다 보인다');
  // 서류 표시가 없는 경우: 목록 0건·필수 0개·대상 아님·값 없음(읽기 실패)
  [{ mark_cd: 'NONE', docs_listed: 0, docs_required: 0, docs_ready: 0 }, { mark_cd: 'NONE', docs_listed: 3, docs_required: 0, docs_ready: 0 },
    { mark_cd: 'NA', docs_listed: 3, docs_required: 2, docs_ready: 1 }, { mark_cd: 'NONE', docs_listed: null, docs_required: null, docs_ready: null }, { mark_cd: 'NONE' }].forEach(function (c) {
    const h = html(c);
    assert.ok(h.indexOf('pb-n') < 0 && h.indexOf('pb-r1') < 0, JSON.stringify(c));
  });
  assert.strictEqual(pb.cellModel(infoOf('PT'), r, { mark_cd: 'NONE', docs_listed: 3, docs_required: 2, docs_ready: 1 }, '').docs, null, '다른 칸에는 서류 표시가 없다');
});

test('제출서류 칸 aria: 필수 n개 중 m개 · 모두 준비됨 · 목록 아직 없음(색·글리프로만 전하지 않는다)', function () {
  const r = row({ cells: {} }), SD = infoOf('SUBMIT_DOCS');
  const aria = function (cell) { return pb.cellAria(r, SD, cell, MARKS, ''); };
  assert.ok(/시작 전, 필수 서류 7개 중 5개 준비됨$/.test(aria({ mark_cd: 'NONE', docs_listed: 19, docs_required: 7, docs_ready: 5 })));
  assert.ok(/시작 전, 필수 서류 모두 준비됨$/.test(aria({ mark_cd: 'NONE', docs_listed: 19, docs_required: 7, docs_ready: 7 })));
  assert.ok(/시작 전, 제출서류 목록 아직 없음$/.test(aria({ mark_cd: 'NONE', docs_listed: 0, docs_required: 0, docs_ready: 0 })));
  assert.ok(aria({ mark_cd: 'NONE', docs_listed: 3, docs_required: 0, docs_ready: 0 }).indexOf('필수 서류') < 0, '필수 0개는 말하지 않는다');
  assert.ok(pb.cellAria(r, infoOf('PT'), { mark_cd: 'NONE', docs_listed: 3, docs_required: 2, docs_ready: 1 }, MARKS, '').indexOf('필수 서류') < 0);
});

test('glyphSvg: 체크·세모·가로줄 획 글리프, 시작 전은 빈 글자', function () {
  assert.ok(pb.glyphSvg('done').indexOf('M2.5 6.4 5 8.9 9.6 3.2') > 0);
  assert.ok(pb.glyphSvg('prog').indexOf('M6 2.3 10.2 9.6H1.8Z') > 0);
  assert.ok(pb.glyphSvg('na').indexOf('M3 6h6') > 0);
  assert.strictEqual(pb.glyphSvg(''), '');
  assert.strictEqual(pb.glyphKind('DONE') + pb.glyphKind('IN_PROGRESS') + pb.glyphKind('NA') + pb.glyphKind('NONE'), 'doneprogna');
});

// ── 열 머리 글자·표 정렬 규격(design 11-24 6-1~6-3) ──
test('headLabel: esc 먼저, 괄호 앞과 \'위원회\' 앞에 <wbr> — 머리 출력에 반영', function () {
  assert.strictEqual(pb.headLabel('가격결정위원회'), '가격결정<wbr>위원회');
  assert.strictEqual(pb.headLabel('출연금심의위원회'), '출연금심의<wbr>위원회');
  assert.strictEqual(pb.headLabel('VIP(x)'), 'VIP<wbr>(x)');
  assert.strictEqual(pb.headLabel('A<b>(x)'), 'A&lt;b&gt;<wbr>(x)');
  assert.strictEqual(pb.headLabel('사무국'), '사무국');
  const head = pb.headHtml(COLUMNS, GROUPS);
  assert.ok(head.indexOf('rowspan="2" scope="col">가격결정<wbr>위원회</th>') > 0);
  assert.ok(head.indexOf('출연금심의<wbr>위원회</th>') > 0);
  assert.ok(head.indexOf('pb-hk') < 0, '머리 아래 작은 말 없음(사용자 12-08)');
});

test('CSS: 칸 열 76px, 머리 세로 가운데, 칸 안 네모(타일) grid', function () {
  assert.ok(/col\.c-mk \{ width:76px; \}/.test(HTML));
  assert.ok(!/col\.c-mk \{ width:60px; \}/.test(HTML));
  assert.ok(/thead th\[rowspan="2"\] \{[^}]*vertical-align:middle;/.test(HTML));
  assert.ok(!/thead th\[rowspan="2"\] \{[^}]*vertical-align:bottom;/.test(HTML));
  assert.ok(/thead th\.pb-corner \{[^}]*vertical-align:middle;/.test(HTML));
  assert.ok(/\.pb-in, \.pb-mk \{[^}]*grid-auto-rows:16px;[^}]*min-height:54px;[^}]*border-radius:var\(--r-lg\);/.test(HTML));
});

// ── 시안 A4 1단계(사용자 12-08): 날짜 칸 진행 '예정 △', 저장일 미표시, 금리 승인 ──
const RATE_COL = { col_cd: 'RATE_PRE', label: '금리 승인', group: null, kind: 'COMPUTED', editable: false };
const rateInfo = pb.colInfos([RATE_COL], {})[0];
function rateHtml(cell, o) { return pb.cellHtml({ info: rateInfo, row: row(o), cell: cell, marks: MARKS, today: '2026-12-08', r: 0, c: 1 }); }
function rateAria(cell) { return pb.cellAria(row(), rateInfo, cell, MARKS, '2026-12-08'); }

test('진행 칸: 날짜 칸은 \'예정 △\', 그 밖은 △만 — 저장한 날은 칸에 없고 말풍선·aria에 남는다', function () {
  assert.deepStrictEqual(pb.DATE_COLS, ['FIN_COMMITTEE', 'RATE_PRE', 'BIZ_COMMITTEE', 'PT', 'CEREMONY']);
  const cell = { mark_cd: 'IN_PROGRESS', marked_on: '2026-11-22', by_name: '1대리' };
  const html = function (cd) { return pb.cellHtml({ info: infoOf(cd), row: row(), cell: cell, marks: MARKS, today: '2026-11-23', r: 0, c: 1 }); };
  ['FIN_COMMITTEE', 'BIZ_COMMITTEE', 'PT', 'CEREMONY'].forEach(function (cd) {
    const h = html(cd);
    assert.ok(h.indexOf('<span class="pb-plan">예정<svg class="pb-g prog"') > 0 && h.indexOf('pb-d') < 0 && h.indexOf('data-mk="IN_PROGRESS"') > 0, cd);
    assert.ok(/ title="[^"]*체크한 날 2026-11-22 · 체크한 사람 1대리/.test(h), cd);
  });
  const other = html('BOARD_AUDIT');
  assert.ok(other.indexOf('pb-g prog') > 0 && other.indexOf('예정') < 0 && other.indexOf('pb-d') < 0);
  assert.strictEqual(pb.cellAria(row(), infoOf('FIN_COMMITTEE'), cell, MARKS, ''), '청주시 가격결정위원회: 진행, 예정일 미정, 2026-11-22 1대리 체크');
  assert.strictEqual(pb.cellAria(row(), infoOf('BOARD_AUDIT'), cell, MARKS, ''), '청주시 이사회 › 감사·감시: 진행, 2026-11-22 1대리 체크');
});

test('금리 승인: 승인 \'MM-DD ✓\'(날짜 없으면 ✓)·진행 \'예정 △\'·비대상 —·시작 전 빈칸, 늘 읽기 전용', function () {
  const done = rateHtml({ state: 'DONE', hold_cd: 'TARGET', approved_on: '2026-11-19' });
  assert.ok(done.indexOf('<span class="pb-r1"><span class="pb-dt">11-19</span><svg class="pb-g done"') > 0 && done.indexOf('data-mk="DONE"') > 0 && done.indexOf('pb-d"') < 0);
  assert.ok(rateHtml({ state: 'DONE', hold_cd: 'TARGET', approved_on: '2025-12-30' }).indexOf('<span class="pb-lb">25년 승인일</span><span class="pb-r1"><span class="pb-dt">12-30</span><svg class="pb-g done"') > 0, '다른 해는 이름 줄에 YY년');
  const noDate = rateHtml({ state: 'DONE', hold_cd: 'TARGET', approved_on: null });
  assert.ok(noDate.indexOf('pb-g done') > 0 && noDate.indexOf('pb-dt') < 0);
  const prog = rateHtml({ state: 'OPEN', hold_cd: 'TARGET', approved_on: null });
  assert.ok(prog.indexOf('<span class="pb-plan">예정<svg class="pb-g prog"') > 0 && prog.indexOf('data-mk="IN_PROGRESS"') > 0);
  [{ state: 'NA', hold_cd: 'NON_TARGET' }, { state: 'OPEN', hold_cd: 'NON_TARGET' }].forEach(function (c) {
    const h = rateHtml(c);
    assert.ok(h.indexOf('pb-g na') > 0 && h.indexOf('data-mk=') < 0);
  });
  [{ state: 'OPEN', hold_cd: 'UNKNOWN' }, {}, null].forEach(function (c) {
    const h = rateHtml(c);
    assert.ok(h.indexOf('<span class="pb-in"></span>') > 0 && h.indexOf('data-mk=') < 0, JSON.stringify(c));
  });
  [done, noDate, prog].forEach(function (h) { assert.ok(h.indexOf('aria-readonly="true"') > 0 && h.indexOf('<button') < 0); });
  const ended = rateHtml({ state: 'DONE', hold_cd: 'TARGET', approved_on: '2026-11-19' }, { ended: true });
  assert.ok(ended.indexOf('data-mk=') < 0 && ended.indexOf('11-19') > 0, '끝난 줄은 칸 색 없음');
});

test('금리 승인 aria·말풍선·머리: 말로 전하고 \'승인일\' 작은 말은 머리가 아니라 칸 안에', function () {
  assert.strictEqual(rateAria({ state: 'DONE', approved_on: '2026-11-19' }), '청주시 금리 승인: 승인, 2026-11-19');
  assert.strictEqual(rateAria({ state: 'DONE', approved_on: null }), '청주시 금리 승인: 승인, 승인일 미입력');
  assert.strictEqual(rateAria({ state: 'OPEN', hold_cd: 'TARGET' }), '청주시 금리 승인: 진행 중, 승인 예정일 미정');
  assert.strictEqual(rateAria({ state: 'NA', hold_cd: 'NON_TARGET' }), '청주시 금리 승인: 비대상');
  assert.strictEqual(rateAria({ state: 'OPEN', hold_cd: 'UNKNOWN' }), '청주시 금리 승인: 시작 전');
  const t = pb.infoText(row(), rateInfo, { state: 'DONE', approved_on: '2026-11-19' }, MARKS);
  assert.ok(t.indexOf('승인일 2026-11-19') > 0 && t.indexOf(pb.T.infoRate) > 0 && t.indexOf('체크') < 0, t);
  const head = pb.headHtml([RATE_COL, col('PT', 'PT')], {});
  assert.ok(head.indexOf('금리 승인</th>') > 0 && head.indexOf('승인일') < 0 && head.indexOf('pb-hk') < 0);
  assert.ok(rateHtml({ state: 'DONE', approved_on: '2026-11-19' }).indexOf('<span class="pb-lb">승인일</span><span class="pb-r1"><span class="pb-dt">11-19</span><svg class="pb-g done"') > 0);
  assert.ok(rateHtml({ state: 'DONE', approved_on: null }).indexOf('승인일</span>') < 0, '날짜가 없으면 이름 줄도 없다');
});

// ── 12-08 마무리(NEXT 153): 끝난 줄·자동 칸·표 안 금리 승인 ──
test('끝난 줄의 진행 칸은 △만 — \'예정\' 글자·낭독·말풍선·칸 색 없음(qa 12-08 P2-1)', function () {
  const cell = { mark_cd: 'IN_PROGRESS', marked_on: '2026-11-22', by_name: '1대리' };
  const ended = row({ ended: true });
  ['FIN_COMMITTEE', 'BIZ_COMMITTEE', 'PT', 'CEREMONY'].forEach(function (cd) {
    const h = pb.cellHtml({ info: infoOf(cd), row: ended, cell: cell, marks: MARKS, today: '2026-11-23', r: 0, c: 1 });
    assert.ok(h.indexOf('pb-g prog') > 0 && h.indexOf('pb-plan') < 0 && h.indexOf('예정') < 0 && h.indexOf('data-mk=') < 0 && h.indexOf('pb-d') < 0, cd);
  });
  assert.strictEqual(pb.cellAria(ended, infoOf('PT'), cell, MARKS, ''), '청주시 PT: 진행, 2026-11-22 1대리 체크');
  const rate = { state: 'OPEN', hold_cd: 'TARGET', approved_on: null };
  const h = rateHtml(rate, { ended: true });
  assert.ok(h.indexOf('<span class="pb-in"><svg class="pb-g prog"') > 0 && h.indexOf('예정') < 0 && h.indexOf('data-mk=') < 0);
  assert.strictEqual(pb.cellAria(ended, rateInfo, rate, MARKS, ''), '청주시 금리 승인: 진행 중');
  assert.ok(pb.infoText(ended, rateInfo, rate, MARKS).indexOf('예정') < 0);
});

test('저장한 날 숨김: 끝난 줄의 완료 칸, 제안서 제출(자동) 칸은 △ 또는 ✓만', function () {
  assert.strictEqual(pb.cellModel(infoOf('PT'), row({ ended: true }), { mark_cd: 'DONE', marked_on: '2026-11-22' }, '2026-11-23').date, '');
  const html = function (mark) { return pb.cellHtml({ info: infoOf('PROPOSAL'), row: row(), cell: { mark_cd: mark, marked_on: '2026-11-22', submit_status: 'PENDING' }, marks: MARKS, today: '2026-11-23', r: 0, c: 1 }); };
  const prog = html('IN_PROGRESS');
  assert.ok(prog.indexOf('pb-g prog') > 0 && prog.indexOf('예정') < 0 && prog.indexOf('pb-d') < 0);
  const done = html('DONE');
  assert.ok(done.indexOf('pb-g done') > 0 && done.indexOf('예정') < 0 && done.indexOf('pb-d') < 0);
});

test('표에 금리 승인 칸: 머리 작은 말 없음, 개설 전 줄에도 빗금 없는 읽기 전용(손 칸 빗금 23 유지)', function () {
  const cols = COLUMNS.slice(0, 4).concat([RATE_COL], COLUMNS.slice(4));
  const h = pb.tableHtml({ columns: cols, groups: GROUPS, marks: MARKS, rows: [row({ state_cd: 'CONFIRMED', can_check: false })], today: '2026-12-08', pending: {}, failed: {} });
  assert.strictEqual((h.match(/pb-hk/g) || []).length, 0);
  assert.strictEqual((h.match(/<td /g) || []).length, 28);
  assert.strictEqual((h.match(/is-pre/g) || []).length, 23);
  const td = (h.match(/<td [^>]*data-col="RATE_PRE"[^>]*>/) || [''])[0];
  assert.ok(td.indexOf('aria-readonly="true"') > 0 && td.indexOf('is-pre') < 0, td);
});

test('디자인 P3(12-08): 범례 세모는 낭독 말이 있고, 강제 색 검색칸 포커스·시작 전 견본 테두리', function () {
  const l = pb.legendHtml();
  assert.ok(/없으면 '예정 <svg[^>]*><path [^>]*\/><\/svg><span class="sr-only">세모<\/span>'/.test(l), l);
  assert.ok(HTML.indexOf('@media (forced-colors:active) { #pp-board .pb-q:focus-within { outline:2px solid Highlight; } }') > 0);
  assert.ok(/#pp-board #pb-legend \.sw \{[^}]*border:1px solid var\(--pb-hline\);/.test(HTML));
});

// ── 표 전체 ──
test('tableHtml: 머리 2줄·행마다 이름 칸 + 27칸·aria 수·끝난 행·이름 링크 여부', function () {
  const rows = [
    row({ bid_case_id: 'B1', cells: { PT: { mark_cd: 'DONE', marked_on: '2026-11-22', rev_no: 1, by_name: '1대리' } } }),
    row({ bid_case_id: 'B2', institution_name: '진주시', ended: true, state_name: '확정 취소', can_view: false, can_check: false, is_mine: false }),
  ];
  const h = pb.tableHtml({ columns: COLUMNS, groups: GROUPS, marks: MARKS, rows: rows, today: '2026-11-23', pending: {}, failed: {} });
  const head = h.slice(h.indexOf('<thead>'), h.indexOf('</thead>'));
  assert.strictEqual((head.match(/<tr>/g) || []).length, 2);
  assert.strictEqual((head.match(/<th /g) || []).length, 1 + 17 + 14);
  assert.ok(head.indexOf('colspan="3" scope="colgroup">이사회') > 0 && head.indexOf('rowspan="2" scope="col">입찰공고확인') > 0);
  assert.ok(head.indexOf('자동') < 0 && head.indexOf('pb-auto') < 0, '머리글에 \'자동\' 없음(사용자 12-07)');
  assert.strictEqual((h.match(/<td /g) || []).length, 2 * 27);
  assert.strictEqual((h.match(/<th scope="row"/g) || []).length, 2);
  assert.ok(h.indexOf('aria-rowcount="4"') > 0 && h.indexOf('aria-colcount="28"') > 0 && h.indexOf('role="grid"') > 0 && h.indexOf('aria-labelledby="pb-title"') > 0);
  assert.strictEqual((h.match(/<col /g) || []).length, 28);
  assert.ok(h.indexOf('<col class="c-notice">') > 0);
  assert.ok(h.indexOf('<tr data-bid="B2" class="is-ended">') > 0);
  assert.ok(h.indexOf('<button type="button" class="pb-nm" data-pb="open" tabindex="-1">청주시</button>') > 0);
  assert.ok(h.indexOf('<span class="pb-nm-t">진주시</span>') > 0, '상세를 볼 수 없으면 링크가 아니라 글자');
  assert.ok(h.indexOf('>확정 취소</span>') > 0);
  // 12-11: 기관 칸에는 '내 담당' 태그도 담당자 이름 줄도 없다
  assert.ok(h.indexOf('내 담당') < 0 && h.indexOf('is-mine') < 0 && h.indexOf('pb-who') < 0 && h.indexOf('>담당 ') < 0);
  // 끝난 행 B2에는 눌러 체크하는 버튼이 없다 — 버튼은 B1의 손 칸(27 - 공고 1 - 자동 3 = 23)뿐
  assert.strictEqual((h.match(/class="pb-mk"/g) || []).length, 23);
});

test('rowHtml: 담당이 없어도 기관 칸에 \'담당 미정\'을 적지 않고, 상태 이름이 비면 끝난 행 칩은 \'확정 취소\'', function () {
  const a = pb.rowHtml({ row: row({ assignee_names: [], cells: {} }), infos: infos, marks: MARKS, today: '', r: 0 });
  assert.ok(a.indexOf('pb-who') < 0 && /<\/(button|span)><\/th>/.test(a), '이름(과 칩) 뒤에 담당 줄이 없다');
  const b = pb.rowHtml({ row: row({ ended: true, state_name: '', is_mine: false }), infos: infos, marks: MARKS, today: '', r: 0 });
  assert.ok(b.indexOf('>확정 취소</span>') > 0);
});

// ── 거르기 ──
test('filterRows: 이름 검색만 — 범위(is_mine)로 다시 거르지 않고 서버 순서(입찰 예정일 순)를 그대로 둔다', function () {
  const rows = [
    row({ bid_case_id: 'a', institution_name: '청주시', is_mine: true }),
    row({ bid_case_id: 'b', institution_name: '진주시', is_mine: false }),
    row({ bid_case_id: 'c', institution_name: '서울시', is_mine: false }),
    row({ bid_case_id: 'd', institution_name: '청주시청', is_mine: false }),
  ];
  const ids = function (f) { return pb.filterRows(rows, f).map(function (r) { return r.bid_case_id; }).join(''); };
  assert.strictEqual(ids({}), 'abcd');
  assert.strictEqual(ids({ q: '  청주 ' }), 'ad');
  assert.strictEqual(ids({ q: '시' }), 'abcd');
  assert.strictEqual(ids({ q: '진주' }), 'b');
  assert.strictEqual(ids({ q: '없는곳' }), '');
  assert.strictEqual(ids(null), 'abcd');
  assert.strictEqual(ids({ who: '@mine' }), 'abcd', '옛 담당자 거르기는 없다');
  assert.deepStrictEqual(pb.filterRows(null, {}), []);
  assert.strictEqual(pb.whoOptions, undefined); assert.strictEqual(pb.WHO_MINE, undefined);
});

// ── 조회 범위(내 작업·팀 작업·부서 작업, 사용자 11-24) ──
test('scopeLabel·scopeValid: 3가지뿐, 모르면 내 작업', function () {
  assert.deepStrictEqual(pb.SCOPES, ['mine', 'team', 'dept']);
  assert.deepStrictEqual(['mine', 'team', 'dept'].map(pb.scopeLabel), ['내 작업', '팀 작업', '부서 작업']);
  assert.strictEqual(pb.scopeLabel(''), '내 작업');
  assert.strictEqual(pb.scopeValid('team'), true);
  ['', 'all', 'MINE', null, undefined].forEach(function (s) { assert.strictEqual(pb.scopeValid(s), false); });
});

test('boardUrl: 첫 요청은 scope 없이, 범위를 알면 scope를, 끝난 건 포함은 &로', function () {
  assert.strictEqual(pb.boardUrl('', false), '/prep-board');
  assert.strictEqual(pb.boardUrl(undefined, false), '/prep-board');
  assert.strictEqual(pb.boardUrl('team', false), '/prep-board?scope=team');
  assert.strictEqual(pb.boardUrl('dept', true), '/prep-board?scope=dept&include_ended=true');
  assert.strictEqual(pb.boardUrl('', true), '/prep-board?include_ended=true');
  assert.strictEqual(pb.boardUrl('all', false), '/prep-board', '모르는 값은 싣지 않는다');
});

test('liveText, 범위 안내 줄 삭제: pb-scope-note·scopeNote가 index.html·prepboard.js에 없다(사용자 12-14)', function () {
  assert.ok(HTML.indexOf('pb-scope-note') < 0 && SRC.indexOf('pb-scope-note') < 0 && SRC.indexOf('scopeNote') < 0);
  assert.ok(typeof pb.scopeNoteText === 'undefined');
  assert.strictEqual(pb.liveText('team', 12), '팀 작업, 기관 12곳');
  assert.strictEqual(pb.liveText('mine', 0), '내 작업, 기관 0곳');
});

test('결재선 미지정 띠(#pb-warn): 팀 작업이고 teamResolved=false일 때만 경고 띠, 아니면 빈 글(사용자 12-14)', function () {
  const h = pb.scopeWarnHtml('team', false);
  assert.ok(h.indexOf('상위 결재자 미지정') > 0 && h.indexOf('팀 작업에 내가 담당하거나 시작한 기관만 나옵니다. 시스템 관리자에게 상위 결재자 지정을 요청하세요.') > 0);
  assert.ok(h.indexOf('warn') > 0 && h.indexOf('role="status"') > 0 && h.indexOf('<button') < 0, '경고 모양·status·닫기 단추 없음');
  assert.strictEqual(pb.scopeWarnHtml('team', true), '');
  assert.strictEqual(pb.scopeWarnHtml('mine', false), '');
  assert.strictEqual(pb.scopeWarnHtml('dept', false), '', '부서 작업 안내는 없다');
  assert.ok(/<div id="pb-note" hidden><\/div>\s*<div id="pb-warn" hidden><\/div>/.test(HTML), '#pb-note와 별개 자리');
  assert.ok(SRC.indexOf('scopeNote') < 0);
});

test('countHtml·emptyModel',function () {
  assert.strictEqual(pb.countHtml(pb.countModel(12, 12)), '기관 <b>12</b>곳');
  assert.strictEqual(pb.countHtml(pb.countModel(3, 12)), '기관 <b>3</b>곳 중 <b>12</b>곳');
  const acts = function (m) { return m.actions.map(function (a) { return a.act + ':' + a.label; }).join('|'); };
  // 빈 결과 6-4: 범위별 문구·단추
  const m0 = pb.emptyModel(0, 0, { scope: 'mine' });
  assert.strictEqual(m0.text, pb.T.emptyMine);
  assert.strictEqual(acts(m0), 'map:목표/관심 기관 설정 열기|scope-team:팀 작업 보기');
  assert.deepStrictEqual(pb.emptyModel(0, 0, {}), m0, '범위를 모르면 내 작업');
  const mt = pb.emptyModel(0, 0, { scope: 'team' });
  assert.strictEqual(mt.text, '우리 팀이 담당이거나 시작한 기관이 없습니다.');
  assert.strictEqual(acts(mt), 'scope-dept:부서 작업 보기');
  const ms = pb.emptyModel(0, 0, { scope: 'team', teamResolved: false });
  assert.strictEqual(ms.text, '내가 담당하거나 시작한 기관이 없습니다.');
  assert.strictEqual(acts(ms), 'scope-dept:부서 작업 보기');
  assert.strictEqual(pb.emptyModel(0, 0, { scope: 'team', teamResolved: true }).text, pb.T.emptyTeam, '결재선이 있으면 팀 문구');
  assert.strictEqual(pb.emptyModel(0, 0, { scope: 'dept', teamResolved: false }).text, pb.T.emptyDept, '부서는 team_resolved와 무관');
  const md = pb.emptyModel(0, 0, { scope: 'dept' });
  assert.strictEqual(md.text, '부서에 제안 사전준비를 시작한 기관이 없습니다. 목표/관심 기관 설정에서 목표 기관을 고르고 [제안 사전준비]를 누르면 여기에 나타납니다.');
  assert.strictEqual(acts(md), 'map:목표/관심 기관 설정 열기');
  assert.strictEqual(pb.emptyModel(5, 2, { scope: 'team' }), null);
  assert.strictEqual(pb.emptyModel(5, 0, { scope: 'team' }), null, '검색어가 없으면 표를 그린다');
  // 범위 안 검색 0건: 받침에 맞춰 과/와, 단추는 검색어만 지움
  const q1 = pb.emptyModel(5, 0, { q: ' 청주 ', scope: 'team' });
  assert.deepStrictEqual(q1, { kind: 'query', text: '조건에 맞는 기관이 없습니다.', actions: [] });   // 해제 단추 없음(사용자 12-15)
  assert.strictEqual(pb.emptyModel(5, 0, { q: '진주', scope: 'dept' }).text, '조건에 맞는 기관이 없습니다.');
  // 빈 표 A안: 표 머리는 두고 tbody 에 한 줄 + 단추 한 개(colspan = 이름 칸 + 열 수)
  const eh = pb.tableHtml({ columns: COLUMNS, groups: GROUPS, marks: MARKS, rows: [], today: '2026-11-23', pending: {}, failed: {}, emptyText: q1.text, emptyActionHtml: '' });
  assert.ok(/<tbody><tr class="tb-empty"><td colspan="\d+">/.test(eh) && eh.indexOf('조건에 맞는 기관이 없습니다.') > 0 && eh.indexOf('clearq') < 0 && eh.indexOf('<thead>') > 0);
  assert.ok(pb.T.emptyMine.indexOf('[제안 사전준비]') > 0 && pb.T.emptyMine.indexOf('[제안 확정]') < 0 && /나타납니다\.$/.test(pb.T.emptyMine) && pb.T.openMap === '목표/관심 기관 설정 열기' && pb.T.emptyMine.indexOf('목표/관심 기관 설정에서') > 0 && pb.T.emptyMine.indexOf('지역별 공고현황') < 0);
  assert.strictEqual(pb.T.all, '전체', 'headModel이 쓰는 T.all은 남긴다');
});

// ── 오류·성공 문구 ──
test('saveError: 409 원인별(STALE_CHECK·STATE_CHANGED·NOT_MANUAL)·403·400·연결 실패·401·404', function () {
  const c = { inst: '청주시', col: 'PT' };
  assert.strictEqual(pb.saveError(409, 'STALE_CHECK', c), '청주시 › PT: 다른 사람이 먼저 바꿨습니다. [새로 고침]으로 지금 값을 본 뒤 다시 고르세요.');
  assert.strictEqual(pb.saveError(409, 'STATE_CHANGED', c), '청주시의 진행 상태가 바뀌어 지금은 체크할 수 없습니다. [새로 고침]으로 확인하세요.');
  assert.strictEqual(pb.saveError(409, 'NOT_MANUAL', { inst: '청주시', col: '기관 정보 분석' }), '기관 정보 분석은 시스템이 채우는 칸이라 직접 바꿀 수 없습니다.');
  assert.strictEqual(pb.saveError(409, 'NOT_MANUAL', { inst: '청주시', col: '준비' }), '준비는 시스템이 채우는 칸이라 직접 바꿀 수 없습니다.');
  assert.strictEqual(pb.saveError(409, 'WHATEVER', c), pb.T.err400);
  // 위원회 승인안이 있어 막힘(qa 12-05 P2-2): 새로 고침 안내 대신 풀 방법, 서버 문구는 쓰지 않는다
  const se = '비대상으로 바꾸지 못했습니다. 이 위원회에 승인안 항목이 있습니다. 기관 상세에서 항목을 지운 뒤 다시 고르세요.';
  assert.strictEqual(pb.saveError(409, 'SHEETS_EXIST', c), se);
  assert.strictEqual(pb.saveError(409, 'SHEETS_EXIST', { inst: '청주시', col: 'PT', msg: '서버 문구' }), se);
  assert.strictEqual(pb.saveError(403, '', c), '청주시의 담당 영업만 체크할 수 있습니다. 담당이 바뀌었다면 [새로 고침]을 누르세요.');
  assert.strictEqual(pb.saveError(400, 'BAD_MARK', c), '저장하지 못했습니다. 화면을 새로 고친 뒤 다시 고르세요.');
  assert.strictEqual(pb.saveError(0, '', c), '연결이 끊겨 저장하지 못했습니다. 연결을 확인하고 다시 고르세요.');
  assert.strictEqual(pb.saveError(undefined, '', c), pb.T.errNet);
  assert.strictEqual(pb.saveError(500, '', c), pb.T.errNet);
  assert.strictEqual(pb.saveError(503, '', c), pb.T.errNet);
  assert.strictEqual(pb.saveError(401, '', c), prep.T.login);
  assert.ok(pb.saveError(404, '', c).indexOf('[새로 고침]') > 0);
  assert.strictEqual(pb.saveError(422, '', c), pb.T.err400);
  // 서버 업무 코드(PrepService.confirm·PrepBoardService.save): 서버 문구 우선, 없으면 기본 업무 문구
  assert.strictEqual(pb.saveError(409, 'REOPEN_BLOCKED', c), '같은 목표 건에 진행 중인 새 제안 건이 있어 결과를 되돌릴 수 없습니다. 그 건을 먼저 정리하세요.');
  assert.strictEqual(pb.saveError(409, 'REOPEN_BLOCKED', { inst: '청주시', col: 'PT', msg: '서버 문구' }), '서버 문구');
  assert.ok(pb.saveError(409, 'PREP_ALREADY_ACTIVE', c).indexOf('[새로 고침]') > 0);
  assert.ok(pb.saveError(422, 'PII_BLOCKED', c).indexOf('개인정보') >= 0 && pb.saveError(422, 'PII_BLOCKED', c) !== pb.T.err400);
  assert.ok(pb.saveError(400, 'BAD_TARGET_NO', c).indexOf('목표 번호') >= 0);
  assert.ok(pb.saveError(400, 'ITEM_INVALID', c).indexOf('목표 번호') >= 0);
  assert.strictEqual(pb.saveError(400, 'ITEM_INVALID', { inst: '청주시', col: 'PT', msg: '목표 번호는 숫자입니다.' }), '목표 번호는 숫자입니다.');
  // 쓰지 않는 말
  ['STALE', 'rev', '체크 저장 오류', '확인 중'].forEach(function (w) {
    [409, 403, 400, 500].forEach(function (s) { assert.ok(pb.saveError(s, 'STALE_CHECK', c).indexOf(w) < 0, w); });
  });
});

test('saveOk: 조사(을/를, 로/으로)를 받침에 맞춘다', function () {
  assert.strictEqual(pb.saveOk('이사회 › 사무국', '완료'), '이사회 › 사무국을 완료로 저장했습니다.');
  assert.strictEqual(pb.saveOk('PT', '진행'), 'PT을 진행으로 저장했습니다.');   // 한글이 아닌 끝 글자는 첫째 값(을) — prep.josa 규칙
  assert.strictEqual(pb.saveOk('결과발표', '비대상'), '결과발표를 비대상으로 저장했습니다.');
  assert.strictEqual(pb.saveOk('우선협상', '시작 전'), '우선협상을 시작 전으로 저장했습니다.');
  assert.strictEqual(pb.ro('완료'), '로'); assert.strictEqual(pb.ro('서울'), '로'); assert.strictEqual(pb.ro('진행'), '으로'); assert.strictEqual(pb.ro(''), '로');
});

test('forbidden: 권한 없음 문구(디자이너 등)', function () {
  assert.strictEqual(pb.T.forbidden('디자이너'), '이 화면은 영업부서만 볼 수 있습니다. 지금 계정(디자이너)으로는 볼 수 없습니다.');
  assert.ok(pb.T.forbidden('').indexOf('소속 없음') > 0);
});

// ── 키보드 ──
test('nextPos: 화살표·Home·End·Ctrl+Home/End는 표 안에 머문다', function () {
  const p = { r: 1, c: 2 };
  assert.deepStrictEqual(pb.nextPos(p, 'ArrowLeft', false, 3, 27), { r: 1, c: 1 });
  assert.deepStrictEqual(pb.nextPos(p, 'ArrowRight', false, 3, 27), { r: 1, c: 3 });
  assert.deepStrictEqual(pb.nextPos(p, 'ArrowUp', false, 3, 27), { r: 0, c: 2 });
  assert.deepStrictEqual(pb.nextPos(p, 'ArrowDown', false, 3, 27), { r: 2, c: 2 });
  assert.deepStrictEqual(pb.nextPos({ r: 2, c: 2 }, 'ArrowDown', false, 3, 27), { r: 2, c: 2 });
  assert.deepStrictEqual(pb.nextPos({ r: 0, c: 0 }, 'ArrowLeft', false, 3, 27), { r: 0, c: 0 });
  assert.deepStrictEqual(pb.nextPos({ r: 0, c: 27 }, 'ArrowRight', false, 3, 27), { r: 0, c: 27 });
  assert.deepStrictEqual(pb.nextPos(p, 'Home', false, 3, 27), { r: 1, c: 0 });
  assert.deepStrictEqual(pb.nextPos(p, 'End', false, 3, 27), { r: 1, c: 27 });
  assert.deepStrictEqual(pb.nextPos(p, 'Home', true, 3, 27), { r: 0, c: 0 });
  assert.deepStrictEqual(pb.nextPos(p, 'End', true, 3, 27), { r: 2, c: 27 });
  assert.strictEqual(pb.nextPos(p, 'a', false, 3, 27), null);
  assert.strictEqual(pb.nextPos(p, 'Enter', false, 3, 27), null);
  assert.deepStrictEqual(pb.nextPos({ r: 0, c: 0 }, 'ArrowDown', false, 0, 27), { r: 0, c: 0 });
});

test('markByKey: 1~4 → 완료·진행·대상 아님·시작 전', function () {
  assert.deepStrictEqual(['1', '2', '3', '4'].map(function (k) { return pb.markByKey(k); }), ['DONE', 'IN_PROGRESS', 'NA', 'NONE']);
  assert.strictEqual(pb.markByKey('5'), ''); assert.strictEqual(pb.markByKey('0'), ''); assert.strictEqual(pb.markByKey('Enter'), '');
  assert.strictEqual(pb.markByKey('2', ['NONE', 'DONE']), 'DONE');
});

// ── 정보 줄·메뉴 ──
test('infoParts: 이름 칸·손 칸·빈 칸·자동·공고·바꿀 수 없는 행', function () {
  const flat = function (p) { return p.parts.map(function (x) { return (x.l ? x.l + '=' : '') + x.v; }).join('|'); };
  const r = row({ bid_expected_date: '2027-03-10', current_banks: [{ bank_name: '국민은행' }, { bank_name: '' }, { bank_name: '신한은행' }] });
  const name = pb.infoParts(r, null, null, MARKS);
  assert.strictEqual(flat(name), '청주시|상태=사전준비 중|입찰 예정일(추정)=2027-03-10|현재 금고=국민은행, 신한은행');
  assert.strictEqual(name.tail, '');
  assert.strictEqual(pb.infoParts(row({ can_view: false }), null, null, MARKS).tail, pb.T.infoNoView);
  const done = pb.infoParts(r, infoOf('BOARD_SECRETARIAT'), { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, MARKS);
  assert.strictEqual(flat(done), '칸=이사회 › 사무국|표시=완료|체크한 날=2026-11-20|체크한 사람=1대리');
  assert.strictEqual(done.tail, '');
  assert.strictEqual(pb.infoParts(row({ can_check: false }), infoOf('PT'), { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, MARKS).tail, '체크는 이 기관의 담당 영업만 합니다.');
  const none = pb.infoParts(r, infoOf('PT'), { mark_cd: 'NONE' }, MARKS);
  assert.strictEqual(flat(none), '칸=PT|표시=시작 전');
  assert.strictEqual(none.tail, '— 아직 체크하지 않았습니다.');
  const auto = pb.infoParts(r, infoOf('INST_ANALYSIS'), { mark_cd: 'DONE', marked_on: '2026-11-18' }, MARKS);
  assert.strictEqual(flat(auto), '칸=기관 정보 분석|표시=완료|기록한 날=2026-11-18');
  assert.strictEqual(auto.tail, '— 사전준비 과제에서 시스템이 채웁니다.');
  assert.strictEqual(pb.infoParts(r, infoOf('PROPOSAL'), { mark_cd: 'IN_PROGRESS' }, MARKS).tail, '— 디자이너 작업 결과로 시스템이 채웁니다.');
  const nt = pb.infoParts(r, infoOf('NOTICE_CHECK'), { notice_status_name: '공고 진행 중' }, MARKS);
  assert.strictEqual(flat(nt), '칸=입찰공고확인|공고 상태=공고 진행 중');
  assert.strictEqual(nt.tail, '— 공고 판정에서 가져옵니다.');
});

test('infoText: 칸 말풍선 한 줄 — 상태·예정일·금고·체크한 사람·못 하는 이유, 서버 값은 title에서 이스케이프', function () {
  const r = row({ bid_expected_date: '2027-03-10', current_banks: [{ bank_name: '국민은행' }, { bank_name: '신한은행' }] });
  assert.strictEqual(pb.infoText(r, null, null, MARKS), '청주시 · 상태 사전준비 중 · 입찰 예정일(추정) 2027-03-10 · 현재 금고 국민은행, 신한은행');
  assert.ok(pb.infoText(row({ can_view: false }), null, null, MARKS).indexOf(pb.T.infoNoView) > 0);
  const done = pb.infoText(row({ can_check: false }), infoOf('PT'), { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, MARKS);
  assert.ok(done.indexOf('체크한 사람 1대리') > 0 && done.indexOf('체크한 날 2026-11-20') > 0 && done.indexOf('체크는 이 기관의 담당 영업만 합니다.') > 0, done);
  assert.ok(pb.infoText(r, infoOf('PT'), { mark_cd: 'NONE' }, MARKS).indexOf('아직 체크하지 않았습니다.') > 0);
  // 칸 마크업: 담당 아닌 사람(읽기 전용 칸)도 title에 체크한 사람 이름이 있다(규칙 21행). 이름·칸에도 title.
  const info = infoOf('PT');
  const td = pb.cellHtml({ info: info, row: row({ can_check: false }), cell: { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, marks: MARKS, today: '2026-12-01', r: 0, c: 1 });
  assert.ok(/ title="[^"]*체크한 사람 1대리[^"]*"/.test(td), td);
  const th = pb.rowHtml({ row: r, infos: [info], marks: MARKS, today: '2026-12-01', r: 0 });
  assert.ok(/<th scope="row"[^>]* title="청주시 · 상태 사전준비 중 · 입찰 예정일\(추정\) 2027-03-10 · 현재 금고 국민은행, 신한은행"/.test(th), th);
  const evil = pb.cellHtml({ info: info, row: row(), cell: { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '"><i>' }, marks: MARKS, today: '2026-12-01', r: 0, c: 1 });
  assert.ok(evil.indexOf('<i>') < 0 && evil.indexOf('&lt;i&gt;') > 0);
  // aria-label에는 이미 있던 내용만 — 말풍선 문장을 낭독에 덧붙이지 않는다
  assert.ok(td.indexOf('aria-label="' + pb.cellAria(row({ can_check: false }), info, { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, MARKS, '2026-12-01') + '"') > 0);
});

test('현황 표 아래 범례: #pb-info 없음, 범례는 표 상자 뒤, 머리말 \'표시\', 소스에 paintInfo 없음', function () {
  assert.ok(HTML.indexOf('id="pb-info"') < 0 && HTML.indexOf('#pb-info') < 0, '기관 상태정보 줄 삭제');
  assert.ok(SRC.indexOf('paintInfo') < 0 && SRC.indexOf('infoHtml') < 0 && SRC.indexOf('infoStart') < 0);
  const iScroll = HTML.indexOf('id="pb-scroll"'), iLegend = HTML.indexOf('id="pb-legend"');
  assert.ok(iScroll > 0 && iLegend > iScroll, '범례는 #pb-scroll 뒤');
  assert.ok(pb.legendHtml().indexOf('<span class="pb-lh">표시</span>') === 0);
  assert.ok(/\.pb-legend \.pb-lh \{[^}]*color:var\(--fg\);[^}]*font-weight:700;/.test(HTML));
});

test('menuHtml: 4가지 값(키 1~4)·현재 값 aria-checked·마지막 체크 줄', function () {
  const r = row();
  const h = pb.menuHtml(r, infoOf('BOARD_SECRETARIAT'), { mark_cd: 'IN_PROGRESS', marked_on: '2026-11-20', by_name: '1대리' }, MARKS);
  assert.ok(h.indexOf('<b>이사회 › 사무국 — 청주시</b>마지막 체크 2026-11-20 1대리') > 0);
  assert.strictEqual((h.match(/role="menuitemradio"/g) || []).length, 4);
  assert.deepStrictEqual((h.match(/data-mk="[A-Z_]+"/g) || []), ['data-mk="DONE"', 'data-mk="IN_PROGRESS"', 'data-mk="NA"', 'data-mk="NONE"']);
  assert.ok(/aria-checked="true"[^>]*data-mk="IN_PROGRESS"/.test(h) && (h.match(/aria-checked="true"/g) || []).length === 1);
  assert.ok(h.indexOf('<span class="kk">1</span>') > 0 && h.indexOf('<span class="kk">4</span>') > 0);
  assert.ok(h.indexOf('시작 전(빈칸)') > 0);
  assert.ok(pb.menuHtml(r, infoOf('PT'), { mark_cd: 'NONE' }, MARKS).indexOf('아직 체크하지 않았습니다.') > 0);
  const evil = pb.menuHtml(row({ institution_name: '<u>' }), infoOf('PT'), {}, MARKS);
  assert.ok(evil.indexOf('<u>') < 0);
});

test('legendHtml: 완료·진행·대상 아님·시작 전 + 자동·날짜 안내(글자 아이콘 없음)', function () {
  const l = pb.legendHtml();
  ['완료', '진행', '비대상', '시작 전', '진행 — 날짜가 있으면 \'12-15 ', '없으면 \'예정 ', '임박 — 날짜 3일 안', '지남 — 날짜가 지났는데 완료 전'].forEach(function (s) { assert.ok(l.indexOf(s) > 0, s); });
  assert.ok(l.indexOf('금리 승인') < 0, '표에 없는 RATE_PRE 열 안내는 없다(사용자 12-11)');
  assert.ok(l.indexOf('△') < 0 && l.indexOf('자동') < 0);
  assert.ok(l.indexOf('<i class="sw s-d"></i>') > 0 && l.indexOf('<i class="sw s-p"></i>') > 0 && l.indexOf('<i class="sw"></i>시작 전') > 0);
  assert.strictEqual((l.match(/<svg /g) || []).length, 8);
});

// ── 개설 승인 전 줄(NEXT 102) ──
test('preOpen: CONFIRMED·OPEN_PENDING만 참, 끝난 줄·다른 상태·빈 값은 거짓', function () {
  assert.strictEqual(pb.preOpen(row({ state_cd: 'CONFIRMED', can_check: false })), true);
  assert.strictEqual(pb.preOpen(row({ state_cd: 'OPEN_PENDING', can_check: false })), true);
  assert.strictEqual(pb.preOpen(row({ state_cd: 'CONFIRMED', ended: true })), false);
  assert.strictEqual(pb.preOpen(row({ state_cd: 'IN_PROGRESS' })), false);
  assert.strictEqual(pb.preOpen(row({ state_cd: undefined })), false);
  assert.strictEqual(pb.preOpen(null), false);
});

test('개설 전 손 칸: cellModel.pre·aria 꼬리·info 꼬리·is-pre — AUTO·NOTICE·다른 줄에는 없다', function () {
  const pre = row({ state_cd: 'OPEN_PENDING', can_check: false, is_mine: false, assignee_names: [] });
  assert.strictEqual(pb.cellModel(infoOf('PT'), pre, { mark_cd: 'NONE' }, '').pre, true);
  assert.strictEqual(pb.cellModel(infoOf('PT'), pre, { mark_cd: 'NONE' }, '').button, false);
  assert.strictEqual(pb.cellModel(infoOf('INST_ANALYSIS'), pre, {}, '').pre, false);
  assert.strictEqual(pb.cellModel(infoOf('NOTICE_CHECK'), pre, {}, '').pre, false);
  assert.strictEqual(pb.cellModel(infoOf('PT'), row({ can_check: false }), {}, '').pre, false);
  assert.strictEqual(pb.cellAria(pre, infoOf('PT'), { mark_cd: 'NONE' }, MARKS, ''), '청주시 PT: 시작 전, 개설 승인 뒤 담당 영업이 체크');
  assert.strictEqual(pb.cellAria(pre, infoOf('PT'), { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, MARKS, ''),
    '청주시 PT: 완료, 2026-11-20 1대리 체크, 개설 승인 뒤 담당 영업이 체크');
  assert.ok(pb.cellAria(pre, infoOf('PROFIT'), { mark_cd: 'DONE' }, MARKS, '').indexOf('개설 승인 뒤') < 0, 'AUTO 칸 꼬리 없음');
  assert.ok(pb.cellAria(pre, infoOf('NOTICE_CHECK'), {}, MARKS, '').indexOf('개설 승인 뒤') < 0, 'NOTICE 칸 꼬리 없음');
  assert.ok(pb.cellAria(row({ can_check: false }), infoOf('PT'), { mark_cd: 'NONE' }, MARKS, '').indexOf('개설 승인 뒤') < 0, '다른 담당 줄은 그대로(P3 미적용)');
  assert.strictEqual(pb.infoParts(pre, infoOf('PT'), { mark_cd: 'NONE' }, MARKS).tail, '— 아직 체크하지 않았습니다. 개설 승인 뒤 정해지는 담당 영업이 체크합니다.');
  assert.strictEqual(pb.infoParts(pre, infoOf('PT'), { mark_cd: 'DONE', marked_on: '2026-11-20', by_name: '1대리' }, MARKS).tail, pb.T.infoPre);
  assert.strictEqual(pb.infoParts(pre, infoOf('PROFIT'), { mark_cd: 'DONE' }, MARKS).tail, '— ' + pb.T.infoAuto, 'AUTO 꼬리 그대로');
  const h = pb.cellHtml({ info: infoOf('PT'), row: pre, cell: { mark_cd: 'NONE' }, marks: MARKS, today: '', r: 0, c: 14 });
  assert.ok(/class="[^"]*\bis-pre\b/.test(h) && h.indexOf('aria-readonly="true"') > 0 && h.indexOf('<button') < 0);
  const hAuto = pb.cellHtml({ info: infoOf('PROFIT'), row: pre, cell: {}, marks: MARKS, today: '', r: 0, c: 3 });
  assert.ok(hAuto.indexOf('is-pre') < 0);
  const hOther = pb.cellHtml({ info: infoOf('PT'), row: row({ can_check: false }), cell: {}, marks: MARKS, today: '', r: 0, c: 14 });
  assert.ok(hOther.indexOf('is-pre') < 0);
});

test('rowHtml 칩: 개설 전 → \'개설 전\', 끝난 줄이 우선, \'내 담당\' 칩은 없다(12-11)', function () {
  const a = pb.rowHtml({ row: row({ state_cd: 'CONFIRMED', can_check: false, is_mine: true }), infos: infos, marks: MARKS, today: '', r: 0 });
  assert.ok(a.indexOf('>개설 전</span>') > 0 && a.indexOf('>내 담당</span>') < 0);
  const b = pb.rowHtml({ row: row({ state_cd: 'CONFIRMED', ended: true, state_name: '확정 취소', is_mine: false }), infos: infos, marks: MARKS, today: '', r: 0 });
  assert.ok(b.indexOf('>확정 취소</span>') > 0 && b.indexOf('개설 전') < 0);
  assert.strictEqual((a.match(/class="[^"]*\bis-pre\b/g) || []).length, 23, '손 칸 23개에만 빗금');
});

// ── NEXT 125 S3a: 28칸(제안서 제출)·결과발표 선정·탈락(WON·LOST)·columns[].marks·result_recheck ──
const COLUMNS28 = COLUMNS.slice(0, 13).concat([col('PROPOSAL_SUBMIT', '제안서 제출')]).concat(COLUMNS.slice(13)).map(function (c) {
  return Object.assign({}, c, { marks: c.col_cd === 'RESULT' ? ['WON', 'LOST', 'NA', 'NONE'] : ['DONE', 'IN_PROGRESS', 'NA', 'NONE'] });
});
const RES_MARKS = [{ mark_cd: 'WON', symbol: null, name: '선정' }, { mark_cd: 'LOST', symbol: null, name: '탈락' },
                   { mark_cd: 'NA', symbol: '-', name: '비대상' }, { mark_cd: 'NONE', symbol: '', name: '시작 전' }];
const infos28 = pb.colInfos(COLUMNS28, GROUPS);
function info28(cd) { return infos28.filter(function (i) { return i.cd === cd; })[0]; }
function menuOrder(h) { return (h.match(/data-mk="([A-Z_]+)"/g) || []).map(function (s) { return s.replace(/data-mk="|"/g, ''); }); }

test('S3a 값 이름: WON=선정·LOST=탈락, 글자는 symbol이 null이면 이름, 있으면 symbol, 그 밖 값은 글자 없음', function () {
  assert.strictEqual(pb.markName(MARKS, 'WON'), '선정');
  assert.strictEqual(pb.markName(MARKS, 'LOST'), '탈락');
  const merged = pb.mergeResultMarks(MARKS, RES_MARKS);
  assert.deepStrictEqual(merged.map(function (m) { return m.mark_cd; }), ['DONE', 'IN_PROGRESS', 'NA', 'NONE', 'WON', 'LOST'], 'NA·NONE은 겹치지 않는다');
  assert.strictEqual(pb.mergeResultMarks(MARKS, undefined), MARKS, 'result_marks가 없으면(옛 서버) 그대로');
  assert.strictEqual(pb.markText(merged, 'WON'), '선정');
  assert.strictEqual(pb.markText(merged, 'LOST'), '탈락');
  assert.strictEqual(pb.markText(merged.concat([{ mark_cd: 'WON', symbol: 'O' }]).slice(0, 5), 'WON'), '선정');
  assert.strictEqual(pb.markText([{ mark_cd: 'WON', symbol: 'O', name: '선정' }], 'WON'), 'O');
  assert.strictEqual(pb.markText(merged, 'DONE'), '');
});

test('S3a 28칸: colInfos가 columns[].marks를 싣고, 표의 칸 수·colgroup·aria-colcount가 칸 수를 따른다', function () {
  assert.strictEqual(COLUMNS28.length, 28);
  assert.deepStrictEqual(info28('RESULT').marks, ['WON', 'LOST', 'NA', 'NONE']);
  assert.deepStrictEqual(info28('PT').marks, ['DONE', 'IN_PROGRESS', 'NA', 'NONE']);
  assert.deepStrictEqual(infoOf('RESULT').marks, [], '옛 서버(marks 없음)는 빈 목록');
  assert.deepStrictEqual(pb.colInfos([Object.assign(col('X', 'x'), { marks: ['WON', 'EVIL', 5] })], {})[0].marks, ['WON'], '모르는 값은 버린다');
  const rows = [row({ bid_case_id: 'B1' }), row({ bid_case_id: 'B2', ended: true })];
  const h = pb.tableHtml({ columns: COLUMNS28, groups: GROUPS, marks: pb.mergeResultMarks(MARKS, RES_MARKS), rows: rows, today: '2026-11-23', pending: {}, failed: {} });
  assert.strictEqual((h.match(/<td /g) || []).length, 2 * 28);
  assert.strictEqual((h.match(/<col /g) || []).length, 29);
  assert.ok(h.indexOf('aria-colcount="29"') > 0 && h.indexOf('aria-rowcount="4"') > 0);
  assert.ok(h.indexOf('data-col="PROPOSAL_SUBMIT"') > 0 && h.indexOf('>제안서 제출</th>') > 0, '새 칸은 머리와 몸통에 있다');
  assert.ok(/<th [^>]*rowspan="2"[^>]*>제안서 제출<\/th>/.test(h), '묶음 없는 칸은 rowspan 2');
});

test('S3a 체크 메뉴: RESULT는 columns[].marks(선정·탈락·대상 아님·시작 전), 다른 칸은 기존 4개, marks가 없는 옛 서버는 기존 4개', function () {
  const merged = pb.mergeResultMarks(MARKS, RES_MARKS);
  const r = row();
  const res = pb.menuHtml(r, info28('RESULT'), { mark_cd: 'NONE' }, merged);
  assert.deepStrictEqual(menuOrder(res), ['WON', 'LOST', 'NA', 'NONE']);
  assert.ok(res.indexOf('<span>선정</span>') > 0 && res.indexOf('<span>탈락</span>') > 0 && res.indexOf('시작 전(빈칸)') > 0);
  assert.ok(res.indexOf('<span>발표 대기</span>') > 0 && res.indexOf('비대상') < 0, 'RESULT의 NA는 발표 대기, 비대상 글자 없음');
  assert.ok(pb.menuHtml(r, info28('PT'), { mark_cd: 'NONE' }, merged).indexOf('<span>비대상</span>') > 0, '다른 칸은 비대상 그대로');
  assert.strictEqual(pb.markNameAt(merged, 'NA', 'RESULT'), '발표 대기');
  assert.strictEqual(pb.markNameAt(merged, 'NA', 'PT'), '비대상');
  assert.ok(pb.infoParts(r, info28('RESULT'), { mark_cd: 'NA' }, merged).parts.some(function (p) { return p.l === '표시' && p.v === '발표 대기'; }));
  assert.deepStrictEqual(menuOrder(pb.menuHtml(r, info28('PT'), { mark_cd: 'NONE' }, merged)), ['DONE', 'IN_PROGRESS', 'NA', 'NONE']);
  assert.deepStrictEqual(menuOrder(pb.menuHtml(r, infoOf('RESULT'), { mark_cd: 'NONE' }, MARKS)), ['DONE', 'IN_PROGRESS', 'NA', 'NONE'], '옛 서버 RESULT');
  assert.deepStrictEqual(menuOrder(pb.menuHtml(r, infoOf('RESULT'), { mark_cd: 'NONE' }, merged)), ['DONE', 'IN_PROGRESS', 'NA', 'NONE'], 'info.marks가 없으면 WON·LOST는 쓰지 않는다');
  assert.deepStrictEqual(menuOrder(pb.menuHtml(r, infoOf('RESULT'), { mark_cd: 'NONE' }, undefined)), ['DONE', 'IN_PROGRESS', 'NA', 'NONE']);
  assert.ok(pb.menuHtml(r, info28('RESULT'), { mark_cd: 'WON' }, merged).indexOf('aria-checked="true" tabindex="-1" data-mk="WON"') > 0, '현재 값 표시');
});

test('S3a 결과발표 칸: 선정·탈락은 글리프 대신 이름 글자(색만으로 구분하지 않음)', function () {
  const merged = pb.mergeResultMarks(MARKS, RES_MARKS);
  const won = pb.cellHtml({ info: info28('RESULT'), row: row(), cell: { mark_cd: 'WON', marked_on: '2026-11-22', by_name: '1대리' }, marks: merged, today: '2026-11-23', r: 0, c: 15 });
  assert.ok(/<span class="pb-tx pb-won">선정<\/span>/.test(won) && won.indexOf('<svg') < 0 && won.indexOf('pb-d') < 0);
  assert.ok(won.indexOf('aria-label="청주시 결과발표: 선정, 2026-11-22 1대리 체크"') > 0);
  const lost = pb.cellHtml({ info: info28('RESULT'), row: row({ can_check: false }), cell: { mark_cd: 'LOST' }, marks: merged, today: '', r: 0, c: 15 });
  assert.ok(/<span class="pb-tx pb-lost">탈락<\/span>/.test(lost) && lost.indexOf('aria-readonly="true"') > 0);
  assert.strictEqual(pb.cellModel(info28('RESULT'), row(), { mark_cd: 'WON' }, '').mark, 'WON', '모르는 값이 아니다');
  assert.strictEqual(pb.cellModel(info28('RESULT'), row(), { mark_cd: 'WON' }, '').tint, '');
  const evil = pb.cellHtml({ info: info28('RESULT'), row: row(), cell: { mark_cd: 'WON' }, marks: [{ mark_cd: 'WON', symbol: '<img src=x onerror=1>', name: '선정' }], today: '', r: 0, c: 1 });
  assert.ok(evil.indexOf('<img') < 0 && evil.indexOf('&lt;img') > 0);
  assert.strictEqual(pb.infoParts(row(), info28('RESULT'), { mark_cd: 'LOST', marked_on: '2026-11-22' }, merged).parts[1].v, '탈락');
});

test('S3a result_recheck: 옛 완료·진행이 남은 결과발표 칸에만 \'다시 고르기\'(글자·title·aria·info), 다른 칸·다른 값·recheck=false는 없다', function () {
  const merged = pb.mergeResultMarks(MARKS, RES_MARKS);
  const rc = row({ result_recheck: true });
  const m = pb.cellModel(info28('RESULT'), rc, { mark_cd: 'DONE', marked_on: '2026-11-10' }, '2026-11-23');
  assert.strictEqual(m.recheck, true);
  assert.strictEqual(m.tint, '', '완료처럼 색칠하지 않는다');
  assert.strictEqual(m.glyph, 'prog');
  const h = pb.cellHtml({ info: info28('RESULT'), row: rc, cell: { mark_cd: 'IN_PROGRESS', marked_on: '2026-11-10', by_name: '1대리' }, marks: merged, today: '2026-11-23', r: 0, c: 15 });
  assert.ok(h.indexOf('<span class="pb-rc">추가확인</span>') > 0);
  assert.ok(/ title="[^"]*추가 확인 필요 — 선정·탈락을 골라 주세요[^"]*"/.test(h));
  assert.ok(h.indexOf('data-mk=') < 0 || h.indexOf('data-mk="IN_PROGRESS"') < 0, '칸 색(data-mk) 없음');
  assert.ok(/aria-label="청주시 결과발표: 진행, [^"]*추가 확인 필요 — 선정·탈락을 골라 주세요"/.test(h));
  const ro = pb.cellHtml({ info: info28('RESULT'), row: row({ result_recheck: true, can_check: false }), cell: { mark_cd: 'DONE' }, marks: merged, today: '', r: 0, c: 15 });
  assert.ok(ro.indexOf('>추가확인<') > 0 && / title="[^"]*추가 확인 필요 — 선정·탈락을 골라 주세요[^"]*"/.test(ro) && ro.indexOf('<button') < 0, '읽기 전용 칸에도 알림');
  assert.ok(pb.infoParts(rc, info28('RESULT'), { mark_cd: 'DONE' }, merged).parts.some(function (p) { return p.l === '안내' && p.v === '추가 확인 필요 — 선정·탈락을 골라 주세요'; }));
  // 없어야 하는 경우
  assert.strictEqual(pb.cellModel(info28('RESULT'), row({ result_recheck: false }), { mark_cd: 'DONE' }, '').recheck, false);
  assert.strictEqual(pb.cellModel(info28('RESULT'), row(), { mark_cd: 'DONE' }, '').recheck, false, '키가 없는 옛 서버');
  assert.strictEqual(pb.cellModel(info28('RESULT'), rc, { mark_cd: 'WON' }, '').recheck, false, '이미 다시 골랐으면 없다');
  assert.strictEqual(pb.cellModel(info28('RESULT'), rc, { mark_cd: 'NONE' }, '').recheck, false);
  // 끝난 건은 띄우지 않고 옛 값(글리프)과 날짜만 남긴다(사용자 11-27 '가'안)
  const re = row({ result_recheck: true, ended: true });
  const em = pb.cellModel(info28('RESULT'), re, { mark_cd: 'DONE', marked_on: '2026-11-10' }, '2026-11-23');
  assert.strictEqual(em.recheck, false);
  assert.strictEqual(em.glyph, 'done');
  assert.strictEqual(em.tint, '');
  const eh = pb.cellHtml({ info: info28('RESULT'), row: re, cell: { mark_cd: 'DONE', marked_on: '2026-11-10' }, marks: merged, today: '2026-11-23', r: 0, c: 15 });
  assert.ok(eh.indexOf('pb-rc') < 0 && eh.indexOf('추가확인') < 0 && eh.indexOf('title="추가 확인') < 0 && eh.indexOf('추가 확인 필요') < 0);
  assert.ok(eh.indexOf('pb-d') < 0, '결과발표 아래 저장한 날 없음');
  assert.ok(pb.cellAria(re, info28('RESULT'), { mark_cd: 'DONE' }, merged, '').indexOf('추가 확인 필요') < 0);
  assert.ok(!pb.infoParts(re, info28('RESULT'), { mark_cd: 'DONE' }, merged).parts.some(function (p) { return p.l === '안내' && p.v.indexOf('추가 확인') >= 0; }));
  assert.strictEqual(pb.cellModel(info28('PT'), rc, { mark_cd: 'DONE' }, '').recheck, false, '다른 칸은 해당 없음');
  assert.ok(pb.cellHtml({ info: info28('PT'), row: rc, cell: { mark_cd: 'DONE' }, marks: merged, today: '', r: 0, c: 1 }).indexOf('추가확인') < 0);
  assert.ok(pb.cellAria(row(), info28('RESULT'), { mark_cd: 'DONE' }, merged, '').indexOf('추가 확인 필요') < 0);
});

test('표 위 읽기 전용 안내 삭제: #pb-ro·문구·함수 없음(사용자 12-14, 화면 본문 안내 금지)', function () {
  assert.ok(HTML.indexOf('pb-ro') < 0, 'index.html에 pb-ro 없음');
  assert.ok(SRC.indexOf('pb-ro') < 0 && SRC.indexOf('roText') < 0 && SRC.indexOf('readOnlyAll') < 0 && SRC.indexOf('preOnly') < 0);
  assert.ok(pb.T.readOnly === undefined && pb.T.readOnlyPre === undefined);
  assert.ok(pb.roText === undefined && pb.readOnlyAll === undefined && pb.preOnly === undefined);
  assert.ok(SRC.indexOf('담당한 기관이 없습니다. 체크는') < 0 && SRC.indexOf('체크할 칸이 없습니다') < 0);
});

test('legendHtml(hasPre): 개설 전 줄이 있을 때만 빗금 견본 + 문구, 인자 없으면 기존과 같다', function () {
  const on = pb.legendHtml(true);
  assert.ok(on.indexOf('<i class="sw-pre"></i>개설 승인 전 — 담당이 정해지면 체크합니다') > 0);
  assert.strictEqual(pb.legendHtml(false), pb.legendHtml());
  assert.ok(pb.legendHtml().indexOf('sw-pre') < 0);
  assert.strictEqual((on.match(/<svg /g) || []).length, 8);
});

test('index.html·소스: .pb-t td.is-pre·.sw-pre 규칙(새 hex 없음), 범례를 JS가 매번 채운다', function () {
  const pre = '.pb-t td.is-pre > .pb-in, .pb-t td.is-pre > .pb-mk {';
  const prog = '.pb-t td[data-mk="IN_PROGRESS"] > .pb-in, .pb-t td[data-mk="IN_PROGRESS"] > .pb-mk {';
  assert.ok(HTML.indexOf(pre) > 0 && HTML.indexOf(prog) > 0 && HTML.indexOf('.pb-legend .sw-pre {') > 0);
  // is-pre 규칙은 값 칸 색(data-mk) 규칙보다 뒤에 있어야 빗금(image)이 shorthand에 지워지지 않는다
  assert.ok(HTML.indexOf(pre) > HTML.indexOf(prog));
  assert.ok(SRC.indexOf('pb.legendHtml(!!(B.data') > 0);
});

// ── 정적 검사 ──
test('소스 규칙: 저장소·자동 새로고침·confirm·외부 주소·새 hex 없음, 화면·버튼 이름과 API 주소', function () {
  assert.ok(!/localStorage|sessionStorage|indexedDB|document\.cookie/.test(SRC), '저장소를 쓰지 않는다');
  assert.ok(!/setInterval|setTimeout|requestAnimationFrame/.test(SRC), '자동 새로고침 없음(main 결정 6)');
  assert.ok(!/\bconfirm\(/.test(SRC) && !/https?:\/\//.test(SRC));
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(SRC), '새 hex 금지');
  assert.ok(SRC.indexOf('검증됨') < 0);
  assert.ok(!/innerHTML\s*=\s*[^;]*\be\.(message|detail)/.test(SRC));
  assert.ok(SRC.indexOf("pb.SCREEN = 'prep_dashboard'") > 0);
  assert.ok(SRC.indexOf("ui(finish ? pb.FIN_BUTTON : 'dash_check')") > 0 && SRC.indexOf('function ui(button) { return { screen: pb.SCREEN, button: button }; }') > 0);
  assert.ok(/load\(x\.reload \? 'refresh' : 'open'/.test(SRC) && /load\('refresh'\)/.test(SRC));
  assert.ok(SRC.indexOf("hooks.req('GET', pb.boardUrl(B.view === 'IT' ? '' : B.scope, B.ended), undefined, ui(button))") > 0);   // 전산 짧은 표는 scope를 보내지 않는다(12-15)
  assert.ok(!/B\.who|el\('pb-who'\)|WHO_MINE|whoOptions/.test(SRC), '담당자 거르기 없음');
  assert.strictEqual((SRC.match(/\.is_mine/g) || []).length, 0, 'is_mine은 화면에서 쓰지 않는다(범위는 서버가 거른다)');
  assert.ok(SRC.indexOf("'/prep/board-checks/'") > 0 && /'PUT', '\/bidcases\//.test(SRC));
  assert.ok(/mark_cd: mark, base_rev: base/.test(SRC), '본문은 mark_cd·base_rev만(날짜·사람은 서버가 정한다)');
  assert.ok(!/done_date/.test(SRC));
});

test('소스 규칙: 서버 값을 넣는 마크업은 모두 esc를 거친다(원시 보간 없음)', function () {
  // innerHTML·outerHTML 대입 줄: 허용된 조립 함수(pb.*Html·stateBox·옵션)만
  SRC.split('\n').forEach(function (line, i) {
    if (!/\.(innerHTML|outerHTML)\s*=/.test(line)) return;
    assert.ok(/pb\.(tableHtml|cellHtml|menuHtml|countHtml|legendHtml|notifyBandHtml|scopeWarnHtml|skeletonHtml)|stateBox\(|esc\(o\.(value|label)\)|= ''/.test(line), 'L' + (i + 1) + ': ' + line.trim());
  });
  assert.ok(!/\$\{/.test(SRC), '템플릿 문자열 보간 없음');
});

test('prep.js 연결: 표가 있을 때만 전환(boardOn), 상세 열기는 prep_dashboard, 뒤로 가기·계정 변경 정리', function () {
  assert.ok(PREP_SRC.indexOf("function boardOn() { return !!(root.prepboard && root.prepboard.show && el('pp-board')); }") > 0);
  assert.ok(PREP_SRC.indexOf("req('GET', base(id), undefined, ui(S.fromBoard ? 'prep_dashboard' : 'prep_detail', 'open'))") > 0);
  assert.ok(PREP_SRC.indexOf("case 'back': if (boardOn()) backToBoard(); return;") > 0);
  assert.ok(PREP_SRC.indexOf("root.prepboard.show(boardHooks(), { reload: true, focusBid: bid })") > 0);
  assert.ok(PREP_SRC.indexOf("if (boardOn() && S.view === 'board') { root.prepboard.show(boardHooks()); return; }") > 0);
  assert.strictEqual((PREP_SRC.match(/root\.prepboard\.reset\(\)/g) || []).length, 2, '계정이 바뀌는 두 곳에서 표를 비운다');
  assert.ok(PREP_SRC.indexOf("bk.textContent = '← 제안 준비 현황으로'") > 0 && PREP_SRC.indexOf("bk.setAttribute('data-act', 'back')") > 0);
  // 옛 목록 화면의 id와 배선은 그대로(표가 없을 때의 화면)
  ['pp-list', 'pp-tabs', 'pp-q', 'pp-items', 'pp-count'].forEach(function (id) { assert.ok(PREP_SRC.indexOf("'" + id + "'") > 0, id); });
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(PREP_SRC));
});

test('prep.openCase·상세 요청 화면 이름: 표에서 연 상세만 prep_dashboard', function () {
  assert.strictEqual(typeof prep.openCase, 'function');
  assert.ok(PREP_SRC.indexOf("S.view = 'case'; S.fromBoard = true;") > 0);   // 표에서 연 상세
  assert.ok(/S\.fromBoard = false;\s*S\.pendingCase = true;/.test(PREP_SRC));   // 지도·현황판이 연 상세는 prep_detail
});

// ── index.html (main이 마크업·script·CSS를 넣은 뒤부터 켜진다) ──
test('index.html: 표 마크업·script 순서·CSS 규칙(들어간 경우에만)', function () {
  if (HTML.indexOf('id="pp-board"') < 0 && HTML.indexOf('js/prepboard.js') < 0) return;
  ['pp-board', 'pb-title', 'pb-scope', 'pb-q', 'pb-ended', 'pb-count', 'pb-at', 'pb-refresh', 'pb-legend', 'pb-err', 'pb-scroll', 'pb-live'].forEach(function (id) {
    assert.ok(HTML.indexOf('id="' + id + '"') > 0, id);
  });
  ['pp-root', 'pp-gate', 'pp-wrap', 'pp-list', 'pp-pane', 'pp-case', 'pp-modal'].forEach(function (id) { assert.ok(HTML.indexOf('id="' + id + '"') > 0, id); });
  const at = function (s) { return HTML.indexOf('<script src="js/' + s + '"></script>'); };
  assert.ok(at('prepboard.js') > at('prep.js') && at('prepboard.js') < at('app.js'), 'prepboard.js는 prep.js 뒤, app.js 앞');
  assert.ok(/role="alert"/.test(HTML.slice(HTML.indexOf('id="pb-err"') - 60, HTML.indexOf('id="pb-err"') + 60)));
  assert.ok(/role="status"/.test(HTML.slice(HTML.indexOf('id="pb-live"') - 60, HTML.indexOf('id="pb-live"') + 60)));
  const a = HTML.indexOf('#pp-board {'), b = HTML.indexOf('.pb-back {');
  assert.ok(a > 0 && b > a, 'pb CSS 블록');
  const css = HTML.slice(a, b + 200);
  // 사용자 12-08 A4 예외: 새 hex는 #pp-board 변수 규칙과 #tab-soon:has 규칙 두 곳에만
  const bare = css.replace(/\/\*[\s\S]*?\*\//g, '');
  const vars = bare.match(/#pp-board \{ --pb-line:[^}]*\}/);
  assert.ok(vars, '색 변수 규칙');
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(bare.replace(vars[0], '')), '새 hex 금지(변수 규칙 밖)');
  assert.ok(HTML.indexOf('#tab-soon:has(> #pp-root:not([style*="none"]) > #pp-board:not([hidden])) { background:#eef1f5; }') > 0);
  (css.match(/font-size:\s*(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)/)[1]) >= 12, m); });
  // 바깥 그림자는 예외 목록만: 카드 · 눌린 범위 단추 · 검색칸 포커스 · 고정 머리
  assert.deepStrictEqual(bare.match(/box-shadow:\s*0\s[^;]*;/g), [
    'box-shadow:0 1px 2px rgba(30,33,36,.05), 0 10px 28px -14px rgba(30,33,36,.22);',
    'box-shadow:0 0 0 1px var(--pb-hline), 0 1px 2px rgba(30,33,36,.14);',
    'box-shadow:0 0 0 1px var(--accent-color), 0 0 0 4px color-mix(in srgb, var(--accent-color) 18%, transparent);',
    'box-shadow:0 6px 10px -8px rgba(30,33,36,.25);']);
  assert.ok(!/\.wf-badge\s*\{|#pp-root\s*\{|\.tabs[ .]/.test(bare), '공용 배지·#pp-root·탭은 건드리지 않는다');
});

test('조회 범위 세그먼트 마크업: 그룹 이름·단추 3개·aria-pressed·안내 줄, 담당자 select 없음, #pb-q는 그 뒤', function () {
  const i = HTML.indexOf('<div class="pb-scope"');
  assert.ok(i > 0, '세그먼트 있음');
  const g = HTML.slice(i, HTML.indexOf('</div>', i));
  assert.ok(g.indexOf('id="pb-scope"') > 0 && g.indexOf('role="group"') > 0 && g.indexOf('aria-label="조회 범위"') > 0 && g.indexOf('aria-describedby') < 0);
  assert.deepStrictEqual(g.match(/<button type="button" class="pb-sc" data-scope="(mine|team|dept)" aria-pressed="(true|false)">[^<]+<\/button>/g), [
    '<button type="button" class="pb-sc" data-scope="mine" aria-pressed="true">내 작업</button>',
    '<button type="button" class="pb-sc" data-scope="team" aria-pressed="false">팀 작업</button>',
    '<button type="button" class="pb-sc" data-scope="dept" aria-pressed="false">부서 작업</button>']);
  assert.ok(HTML.indexOf('id="pb-q"') > HTML.indexOf('id="pb-scope"'), '검색은 범위 뒤');
  assert.ok(HTML.indexOf('id="pb-who"') < 0 && HTML.indexOf('담당자 <select') < 0);
  assert.ok(/\.pb-sc\[aria-pressed="true"\] \{[^}]*font-weight:700;/.test(HTML) && /\.pb-sc:focus-visible \{/.test(HTML) && /\.pb-scope \{ display:inline-flex; \}/.test(HTML));
  // JS 문구와 마크업이 같은 말
  ['scopeMine', 'scopeTeam', 'scopeDept'].forEach(function (k) { assert.ok(g.indexOf('>' + pb.T[k] + '<') > 0, k); });
});

// ── DOM 모의: 계정 전환(reset) 회귀 (qa 11-23 P2-1·P3-1) ──
const ENV = (function () {
  const L = {};
  const sec = { addEventListener: function (t, f) { L[t] = f; }, setAttribute: function () {} };
  const box = { innerHTML: '', scrollLeft: 0, scrollTop: 0, querySelectorAll: function () { return []; } };
  const menu = { style: {}, innerHTML: '', listeners: {}, setAttribute: function () {}, contains: function () { return false; },
    querySelectorAll: function () { return []; }, addEventListener: function (t, f) { this.listeners[t] = f; } };
  const doc = { getElementById: function (id) { return id === 'pp-board' ? sec : id === 'pb-scroll' ? box : null; },
    createElement: function () { return menu; }, body: { appendChild: function () {}, contains: function () { return true; } },
    addEventListener: function () {} };
  return { L: L, box: box, menu: menu, doc: doc };
})();
function withDom(fn) {
  return async function () {
    globalThis.document = ENV.doc;
    globalThis.window = { innerHeight: 800, innerWidth: 1200 };
    try { pb.reset(); ENV.box.innerHTML = ''; ENV.menu.style.display = 'none'; await fn(); }
    finally { delete globalThis.document; delete globalThis.window; }
  };
}
function flush() { return new Promise(function (r) { setImmediate(r); }); }
function boardData(name) {
  return { columns: COLUMNS, groups: GROUPS, marks: MARKS, today: '2026-11-23', rows: [row({ institution_name: name })] };
}
function deferredHooks() {
  const pend = [];
  return { pend: pend, roleLabel: '영업', openCase: function () {}, openMap: function () {},
    req: function () { return new Promise(function (res) { pend.push(res); }); } };
}

test('T8 reset: 요청 A 진행 중 계정 전환 → 요청 B가 먼저 오고 A가 늦게 와도 화면은 B 응답', withDom(async function () {
  const hA = deferredHooks(), hB = deferredHooks();
  pb.show(hA, {});
  pb.reset();
  pb.show(hB, {});
  hB.pend[0](boardData('충주시'));
  await flush();
  hA.pend[0](boardData('청주시'));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('충주시') >= 0, 'B 응답이 보인다');
  assert.ok(ENV.box.innerHTML.indexOf('청주시') < 0, '옛 계정 응답은 버린다');
}));

test('T9 reset: 칸 메뉴가 열린 채 계정 전환 → 메뉴는 숨겨진다', withDom(async function () {
  const h = deferredHooks();
  pb.show(h, {});
  h.pend[0](boardData('청주시'));
  await flush();
  const tr = { getAttribute: function (k) { return k === 'data-bid' ? 'B1' : null; } };
  const td = { parentNode: tr, getAttribute: function (k) { return k === 'data-col' ? 'PT' : null; } };
  const btn = { classList: { contains: function (c) { return c === 'pb-mk'; } }, getAttribute: function () { return null; },
    setAttribute: function () {}, contains: function () { return false; }, focus: function () {},
    getBoundingClientRect: function () { return { left: 0, top: 0, bottom: 10 }; },
    closest: function (s) { return s === 'td' ? td : s === 'button' ? btn : null; } };
  ENV.L.click({ target: btn });
  assert.strictEqual(ENV.menu.style.display, '', '메뉴가 열렸다');
  pb.reset();
  assert.strictEqual(ENV.menu.style.display, 'none', 'reset 뒤 메뉴가 숨겨진다');
}));

// ── 조회 범위 동작(DOM 모의) ──
function recHooks() {
  const h = { calls: [], pend: [], roleLabel: '영업', openCase: function () {}, openMap: function () {} };
  h.req = function (method, url) { h.calls.push(url); return new Promise(function (res, rej) { h.pend.push({ res: res, rej: rej }); }); };
  return h;
}
function btnOf(attrs) {   // 칸이 아닌 일반 단추(범위 칩·빈 표 단추)
  const b = { classList: { contains: function () { return false; } }, id: attrs.id || '',
    getAttribute: function (k) { return has(attrs, k) ? attrs[k] : null; }, closest: function (s) { return s === 'button' ? b : null; } };
  return b;
}
function has(o, k) { return Object.prototype.hasOwnProperty.call(o, k); }
function scopeData(scope, names, extra) {
  return Object.assign({ columns: COLUMNS, groups: GROUPS, marks: MARKS, today: '2026-11-24', scope: scope, scope_default: 'mine', team_resolved: true,
    rows: names.map(function (n, i) { return row({ bid_case_id: 'B' + i, institution_name: n, is_mine: i === 0 }); }) }, extra || {});
}
// 범위 묶음·안내 줄·알림 칸을 흉내 낸다(기본 ENV에는 없다)
function withScopeEls(fn) {
  return withDom(async function () {
    const pressed = {};
    const chips = ['mine', 'team', 'dept'].map(function (s) {
      pressed[s] = 'true';
      return { getAttribute: function (k) { return k === 'data-scope' ? s : null; }, setAttribute: function (k, v) { if (k === 'aria-pressed') pressed[s] = v; } };
    });
    const els = { 'pb-scope': { querySelectorAll: function () { return chips; } }, 'pb-live': { textContent: '' }, 'pb-err': { textContent: '' } };
    const orig = ENV.doc.getElementById;
    ENV.doc.getElementById = function (id) { return has(els, id) ? els[id] : orig(id); };
    try { await fn({ pressed: pressed, live: els['pb-live'], err: els['pb-err'] }); }
    finally { ENV.doc.getElementById = orig; }
  });
}

test('범위 요청: 첫 요청은 scope 없이, 칩을 바꾸면 scope가 붙고 새로 고침·끝난 건 포함에도 유지, 계정 전환 뒤에는 다시 scope 없이', withDom(async function () {
  const h = recHooks();
  pb.show(h, {});
  assert.deepStrictEqual(h.calls, ['/prep-board']);
  h.pend[0].res(scopeData('team', ['청주시']));
  await flush();
  ENV.L.click({ target: btnOf({ 'data-scope': 'mine' }) });
  assert.strictEqual(h.calls[1], '/prep-board?scope=mine');
  h.pend[1].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.click({ target: btnOf({ id: 'pb-refresh' }) });
  assert.strictEqual(h.calls[2], '/prep-board?scope=mine');
  h.pend[2].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.change({ target: { id: 'pb-ended', checked: true } });
  assert.strictEqual(h.calls[3], '/prep-board?scope=mine&include_ended=true');
  h.pend[3].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.click({ target: btnOf({ 'data-scope': 'mine' }) });   // 이미 눌린 범위를 또 눌러도 다시 부르지 않는다
  assert.strictEqual(h.calls.length, 4);
  ENV.L.click({ target: btnOf({ 'data-scope': 'bad' }) });    // 모르는 값은 무시
  assert.strictEqual(h.calls.length, 4);
  pb.reset();
  const h2 = recHooks();
  pb.show(h2, {});
  assert.deepStrictEqual(h2.calls, ['/prep-board'], '계정 전환 뒤 범위는 새 응답으로 정해진다');
}));

test('범위 칩: 응답 scope가 눌림·안내 줄을 정하고, 칩을 누르면 바로 눌리고 로딩, 서버가 준 줄은 is_mine과 무관하게 모두 보인다', withScopeEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('team', ['청주시', '진주시'], { team_resolved: false }));
  await flush();
  assert.deepStrictEqual([e.pressed.mine, e.pressed.team, e.pressed.dept], ['false', 'true', 'false']);
  assert.ok(ENV.box.innerHTML.indexOf('청주시') >= 0 && ENV.box.innerHTML.indexOf('진주시') >= 0, 'is_mine=false 줄도 그대로');
  ENV.L.click({ target: btnOf({ 'data-scope': 'mine' }) });
  assert.deepStrictEqual([e.pressed.mine, e.pressed.team, e.pressed.dept], ['true', 'false', 'false'], '누르자마자 눌린 모양');
  assert.ok(ENV.box.innerHTML.indexOf('sk-rows') >= 0, '표 자리에 스켈레톤');
  h.pend[1].res(scopeData('mine', ['청주시']));
  await flush();
  assert.strictEqual(e.live.textContent, '내 작업, 기관 1곳');
  ENV.L.click({ target: btnOf({ 'data-scope': 'dept' }) });
  h.pend[2].res(scopeData('dept', ['청주시', '진주시', '서울시']));
  await flush();
  assert.strictEqual(e.live.textContent, '부서 작업, 기관 3곳');
}));

test('범위 칩: 불러오기 실패는 칩 상태를 유지하고 [다시 시도]가 같은 범위로 다시 부른다', withScopeEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.click({ target: btnOf({ 'data-scope': 'team' }) });
  h.pend[1].rej({ status: 500 });
  await flush();
  assert.strictEqual(e.pressed.team, 'true');
  assert.ok(ENV.box.innerHTML.indexOf(pb.T.loadErr) >= 0 && ENV.box.innerHTML.indexOf('data-pb="retry"') > 0);
  assert.strictEqual(e.live.textContent, '', '실패는 개수 알림을 하지 않는다');
  ENV.L.click({ target: btnOf({ 'data-pb': 'retry' }) });
  assert.strictEqual(h.calls[2], '/prep-board?scope=team');
}));

test('빈 결과: 범위별 문구·단추가 그려지고, 단추로 범위를 바꾸며, 검색 0건은 검색어만 지운다', withScopeEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('mine', []));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf(pb.T.emptyMine.slice(0, 12)) >= 0);
  assert.ok(ENV.box.innerHTML.indexOf('data-pb="map"') > 0 && ENV.box.innerHTML.indexOf('data-pb="scope-team"') > 0 && ENV.box.innerHTML.indexOf('팀 작업 보기') > 0);
  ENV.L.click({ target: btnOf({ 'data-pb': 'scope-team' }) });
  assert.strictEqual(h.calls[1], '/prep-board?scope=team');
  assert.strictEqual(e.pressed.team, 'true');
  h.pend[1].res(scopeData('team', []));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('우리 팀이 담당이거나 시작한 기관이 없습니다.') >= 0 && ENV.box.innerHTML.indexOf('data-pb="scope-dept"') > 0 && ENV.box.innerHTML.indexOf('부서 작업 보기') > 0 && ENV.box.innerHTML.indexOf('data-pb="scope-mine"') < 0 && ENV.box.innerHTML.indexOf('data-pb="map"') < 0);
  ENV.L.click({ target: btnOf({ 'data-pb': 'scope-dept' }) });
  assert.strictEqual(h.calls[2], '/prep-board?scope=dept', '빈 팀 작업의 단추는 부서 범위로 다시 조회');
  assert.strictEqual(e.pressed.dept, 'true');
  h.pend[2].res(scopeData('dept', []));
  await flush();
  ENV.L.click({ target: btnOf({ 'data-scope': 'mine' }) });
  h.pend[3].res(scopeData('mine', ['청주시']));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('청주시') >= 0);
  ENV.L.input({ target: { id: 'pb-q', value: '강남' } });
  assert.ok(ENV.box.innerHTML.indexOf('조건에 맞는 기관이 없습니다.') > 0 && ENV.box.innerHTML.indexOf('class="tb-empty"') > 0 && ENV.box.innerHTML.indexOf('<table') >= 0, '검색 0건: 표 안 한 줄 상태 문구(빈 표 A안)');
  assert.ok(ENV.box.innerHTML.indexOf('data-pb="clearq"') < 0 && ENV.box.innerHTML.indexOf('검색 지우기') < 0, '빈 줄에 해제 단추 없음');
  ENV.L.input({ target: { id: 'pb-q', value: '' } });
  assert.ok(ENV.box.innerHTML.indexOf('청주시') >= 0, '검색어를 비우면 표가 돌아온다');
  assert.strictEqual(e.pressed.mine, 'true', '범위는 그대로');
  assert.strictEqual(h.calls.length, 4, '검색어를 비워도 다시 부르지 않는다');
}));

// ── 범위 전환 경합(qa 11-24 P3-1·시험 공백) ──
function markBtnOf(bid, cd) {   // 칸 단추(T9와 같은 모의)
  const tr = { getAttribute: function (k) { return k === 'data-bid' ? bid : null; } };
  const td = { parentNode: tr, getAttribute: function (k) { return k === 'data-col' ? cd : null; } };
  const btn = { classList: { contains: function (c) { return c === 'pb-mk'; } }, getAttribute: function () { return null; },
    setAttribute: function () {}, contains: function () { return false; }, focus: function () {},
    getBoundingClientRect: function () { return { left: 0, top: 0, bottom: 10 }; },
    closest: function (s) { return s === 'td' ? td : s === 'button' ? btn : null; } };
  return btn;
}

test('범위 경합(a): 범위를 A→B로 연달아 눌러 B 응답이 먼저 오고 A가 늦게 와도 B 기준을 유지', withScopeEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.click({ target: btnOf({ 'data-scope': 'dept' }) });   // A
  ENV.L.click({ target: btnOf({ 'data-scope': 'team' }) });   // B
  assert.deepStrictEqual(h.calls.slice(1), ['/prep-board?scope=dept', '/prep-board?scope=team']);
  h.pend[2].res(scopeData('team', ['충주시']));
  await flush();
  h.pend[1].res(scopeData('dept', ['진주시']));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('충주시') >= 0 && ENV.box.innerHTML.indexOf('진주시') < 0, 'B 응답이 남는다');
  assert.deepStrictEqual([e.pressed.mine, e.pressed.team, e.pressed.dept], ['false', 'true', 'false']);
  assert.strictEqual(e.live.textContent, '팀 작업, 기관 1곳');
}));

test('범위 경합(b): 범위 전환 중 reset 뒤 옛 응답은 무시하고, 새 첫 요청은 scope 없이', withScopeEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.click({ target: btnOf({ 'data-scope': 'team' }) });
  pb.reset();
  const h2 = recHooks();
  pb.show(h2, {});
  assert.deepStrictEqual(h2.calls, ['/prep-board']);
  h.pend[1].res(scopeData('team', ['옛계정시']));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('옛계정시') < 0, '옛 응답은 버린다');
  h2.pend[0].res(scopeData('mine', ['새계정시']));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('새계정시') >= 0 && ENV.box.innerHTML.indexOf('옛계정시') < 0);
  assert.strictEqual(e.pressed.mine, 'true');
}));

test('범위 경합(c): 저장 응답 대기 중 [팀 작업]을 눌러 표가 비었을 때 저장 성공이 와도 오류 없이 끝난다', withScopeEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.click({ target: markBtnOf('B0', 'PT') });
  assert.ok(ENV.menu.style.display === '', '메뉴가 열렸다');
  ENV.menu.listeners.click({ target: { closest: function () { return { getAttribute: function () { return 'DONE'; } }; } } });
  assert.strictEqual(h.calls[1], '/bidcases/B0/prep/board-checks/PT', 'PUT 대기');
  ENV.L.click({ target: btnOf({ 'data-scope': 'team' }) });
  assert.strictEqual(h.calls[2], '/prep-board?scope=team');
  h.pend[1].res({ saved: true, cell: { mark_cd: 'DONE', rev_no: 1 } });
  await flush();
  assert.strictEqual(e.err.textContent, '', '저장 실패 문구가 뜨지 않는다');
  assert.strictEqual(e.live.textContent, '', '표를 비운 동안은 저장 알림도 하지 않는다');
  h.pend[2].res(scopeData('team', ['청주시']));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('청주시') >= 0, '새 목록 응답이 표를 다시 그린다');
  assert.strictEqual(e.err.textContent, '');
}));

test('범위 경합(c2): 저장 실패 응답도 표가 비어 있으면 실패 문구 없이 끝난다', withScopeEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('mine', ['청주시']));
  await flush();
  ENV.L.click({ target: markBtnOf('B0', 'PT') });
  ENV.menu.listeners.click({ target: { closest: function () { return { getAttribute: function () { return 'DONE'; } }; } } });
  ENV.L.click({ target: btnOf({ 'data-scope': 'team' }) });
  h.pend[1].rej({ status: 500 });
  await flush();
  assert.strictEqual(e.err.textContent, '');
}));

test('상세 복귀(d): pb.show(h, {reload:true}) → 요청 1회, 이전 범위(scope=dept)를 유지', withScopeEls(async function () {
  const h = recHooks();
  pb.show(h, {});
  h.pend[0].res(scopeData('dept', ['청주시']));
  await flush();
  pb.leave();
  const n = h.calls.length;
  pb.show(h, { reload: true });
  assert.strictEqual(h.calls.length, n + 1, '요청 1회');
  assert.strictEqual(h.calls[n], '/prep-board?scope=dept');
}));

// qa P3-7 — 표에서 상세를 열 때 숨은 왼쪽 목록(GET /preps)을 부르지 않는다. 옛 화면(refresh)은 그대로.
test('enterCase(P3-7): 표에서 연 상세는 /preps 목록을 부르지 않는다, 옛 화면 refresh는 loadList 유지', function () {
  const a = PREP_SRC.indexOf('function enterCase(bid, name, bd) {');
  const b = PREP_SRC.indexOf('function backToBoard()');
  assert.ok(a > 0 && b > a, 'enterCase 범위');
  const body = PREP_SRC.slice(a, b);
  assert.ok(/if \(!boardOn\(\)\) loadList\(\);/.test(body), '표가 없을 때만 목록을 부른다');
  assert.ok(!/(^|[^!\w.])loadList\(\)/m.test(body.replace(/if \(!boardOn\(\)\) loadList\(\);/, '')), '조건 없이 loadList를 부르지 않는다');
  assert.ok(body.indexOf("S.view = 'case'; S.fromBoard = true;") > 0, '시작 상태 그대로');
  assert.ok(body.indexOf('showView();') < body.indexOf('loadDetail(S.selected, { popup: true })'), '상세는 그대로 연다');
  const r = PREP_SRC.slice(PREP_SRC.indexOf('function refresh() {'), PREP_SRC.indexOf('// ── 쓰기 공통'));
  assert.ok(/paintList\(\);\s*loadList\(\);/.test(r), '옛 화면 refresh의 목록 호출 유지');
});

// qa P3-a·P3-b — 이름은 표가 넘기고(제목·모달), 표에서 연 상세는 쓰기 뒤에도 /preps를 부르지 않는다.
test('P3-b 동작: 이름 버튼 클릭 → hooks.openCase(bid, 기관 이름, 그 줄·값 이름표·조회 범위)', withDom(async function () {
  const calls = [];
  const h = deferredHooks();
  let extra = null;
  h.openCase = function (bid, name, bd) { calls.push([bid, name]); extra = bd; };
  pb.show(h, {});
  h.pend[0](boardData('청주시'));
  await flush();
  const tr = { getAttribute: function (k) { return k === 'data-bid' ? 'B1' : null; } };
  const btn = { classList: { contains: function () { return false; } }, id: '',
    getAttribute: function (k) { return k === 'data-pb' ? 'open' : null; },
    closest: function (s) { return s === 'button' ? btn : s === 'tr' ? tr : null; } };
  ENV.L.click({ target: btn });
  assert.deepStrictEqual(calls, [['B1', '청주시']]);
  assert.ok(extra && extra.row && extra.row.bid_case_id === 'B1' && Array.isArray(extra.marks) && typeof extra.scope === 'string', '상세가 표를 다시 받지 않게 그 줄을 넘긴다');
}));

test('P3-a 소스: reloadList는 표에서 연 상세(fromBoard)에서 목록을 생략, handleError·doAct는 reloadList, refresh는 loadList 유지', function () {
  assert.ok(/function reloadList\(\) \{ if \(!S\.fromBoard\) loadList\(\); \}/.test(PREP_SRC), 'reloadList 정의');
  const h = PREP_SRC.slice(PREP_SRC.indexOf('function handleError('), PREP_SRC.indexOf('function doAct('));
  const d = PREP_SRC.slice(PREP_SRC.indexOf('function doAct('), PREP_SRC.indexOf('function curTasks()') > PREP_SRC.indexOf('function doAct(') ? PREP_SRC.indexOf('function curTasks()') : PREP_SRC.indexOf('function doAct(') + 900);
  assert.ok(h.length > 0 && /reloadList\(\);/.test(h), 'handleError는 reloadList');
  assert.ok(!/(^|[^!\w.])loadList\(\)/m.test(h), 'handleError에 맨 loadList() 없음');
  const d2 = PREP_SRC.slice(PREP_SRC.indexOf('function doAct('), PREP_SRC.indexOf('function doAct(') + 1100);
  assert.ok(/invalidateCache\(\);\s*loadDetail\(id\);\s*reloadList\(\);/.test(d2), 'doAct는 reloadList');
  assert.ok(d.length > 0);
  const r = PREP_SRC.slice(PREP_SRC.indexOf('function refresh() {'), PREP_SRC.indexOf('// ── 쓰기 공통'));
  assert.ok(/paintList\(\);\s*loadList\(\);/.test(r), 'refresh의 목록 호출 유지');
});

test('P3-b 소스: enterCase(bid, name, bd)가 이름을 보관, caseName()이 제목·모달에 쓰인다', function () {
  assert.ok(/function enterCase\(bid, name, bd\) \{/.test(PREP_SRC), 'enterCase 인자');
  assert.ok(/S\.boardName = typeof name === 'string' \? name : '';/.test(PREP_SRC), '이름 보관');
  assert.ok(/function caseName\(\) \{ const row = rowOf\(S\.selected\); return row \? row\.name : S\.boardName; \}/.test(PREP_SRC), 'caseName 정의');
  const p = PREP_SRC.slice(PREP_SRC.indexOf('function paintCase()'), PREP_SRC.indexOf('box.innerHTML = prep.caseHtml('));
  assert.strictEqual((p.match(/esc\(caseName\(\)\)/g) || []).length, 2, '로딩·오류 제목 2곳');
  assert.ok(p.indexOf("esc(row ? row.name : '')") < 0, '옛 제목 식 없음');
  assert.ok(/name: str\(v\.institution_name\) \|\| caseName\(\)/.test(PREP_SRC), 'modalInfo');
  assert.ok(/name: caseName\(\) \}\)/.test(PREP_SRC), 'maybeNobid');
});

test('P3-b 소스: boardName은 freshState에서 시작하고 toBoardState·openCase에서 비운다', function () {
  assert.ok(/pendingCase: false, boardName: ''/.test(PREP_SRC), 'freshState');
  const t = PREP_SRC.slice(PREP_SRC.indexOf('function toBoardState()'), PREP_SRC.indexOf('function boardHooks()'));
  assert.ok(t.indexOf("S.boardName = '';") > 0, 'toBoardState');
  const o = PREP_SRC.slice(PREP_SRC.indexOf('S.pendingCase = true;'), PREP_SRC.indexOf('S.pendingCase = true;') + 80);
  assert.ok(/S\.pendingCase = true;\s*S\.boardName = '';/.test(o), 'openCase');
});

// ── 2단계: 날짜·임박·지남(사용자 12-08) ──
function dc(state, date, tbd) { return { state: state, date: date || null, tbd: !!tbd }; }
function prepOf(o) {
  return Object.assign({ known: true, due_internal: '2026-12-10', due_internal_tbd: false, proposal: { state: 'NONE' }, docs: { state: 'NONE' },
    appr: { state: 'NONE' }, submit: { state: 'NONE' }, pt: { time: null }, due_cells: {} }, o || {});
}
function dueHtml(info, r, cell) { return pb.cellHtml({ info: info, row: r, cell: cell, marks: MARKS, today: '2026-12-08', r: 0, c: 1 }); }

test('2단계 행사 칸: 날짜 △·임박·지남, 완료는 색 없음, 시작 전은 빈칸, 다른 해는 해 줄', function () {
  const fin = infoOf('FIN_COMMITTEE');
  const at = function (d, o) { return row(Object.assign({ can_check: false, proposal_prep: prepOf({ due_cells: { FIN_COMMITTEE: d } }) }, o || {})); };
  const prog = { mark_cd: 'IN_PROGRESS' };
  const far = dueHtml(fin, at(dc('PROGRESS', '2026-12-18')), prog);
  assert.ok(far.indexOf('<span class="pb-dt">12-18</span><svg class="pb-g prog"') > 0 && far.indexOf('data-mk="IN_PROGRESS"') > 0 && far.indexOf('예정<svg') < 0);
  const soon = dueHtml(fin, at(dc('DUE_SOON', '2026-12-10')), prog);
  assert.ok(soon.indexOf('data-due="soon"') > 0 && soon.indexOf('<span class="pb-r1 pb-flag"><svg class="pb-g soon"') > 0 && soon.indexOf('<span class="pb-dt">12-10</span>') > 0 && soon.indexOf('data-mk=') < 0);
  const late = dueHtml(fin, at(dc('OVERDUE', '2026-12-05')), { mark_cd: 'NONE' });
  assert.ok(late.indexOf('data-due="late"') > 0 && late.indexOf('>지남</span>') > 0);
  const done = dueHtml(fin, at(dc('OVERDUE', '2026-12-02')), { mark_cd: 'DONE' });
  assert.ok(done.indexOf('data-due=') < 0 && done.indexOf('<span class="pb-dt">12-02</span><svg class="pb-g done"') > 0);
  assert.ok(dueHtml(fin, at(dc('PROGRESS', '2026-12-18')), { mark_cd: 'NONE' }).indexOf('<span class="pb-in"></span>') > 0);
  const next = dueHtml(fin, at(dc('PROGRESS', '2027-01-05')), prog);
  assert.ok(next.indexOf('<span class="pb-lb">27년 개최일</span><span class="pb-r1"><span class="pb-dt">01-05</span>') > 0 && next.indexOf('2027년</span>') < 0);
  // 이름 한 줄 + 날짜·표시 한 줄, 임박은 임박/이름/날짜(사용자 12-08 안 A)
  const NAME = '<span class="pb-lb">개최일</span>';
  assert.ok(far.indexOf(NAME + '<span class="pb-r1"><span class="pb-dt">12-18</span>') > 0);
  assert.ok(soon.indexOf('</span>' + NAME + '<span class="pb-dt">12-10</span>') > 0);
  assert.ok(done.indexOf(NAME + '<span class="pb-r1"><span class="pb-dt">12-02</span>') > 0);
  const na = dueHtml(fin, at(dc('NA')), prog);
  assert.ok(na.indexOf('pb-g na') > 0 && na.indexOf('pb-dt') < 0 && na.indexOf('data-mk=') < 0);
  const tbd = dueHtml(fin, at(dc('NONE', null, true)), prog);
  assert.ok(tbd.indexOf('<span class="pb-plan">예정<svg') > 0);
  assert.strictEqual(pb.cellAria(at(dc('NONE', null, true)), fin, prog, MARKS, ''), '청주시 가격결정위원회: 진행, 개최일 미정');
});

test('2단계 PT: 지남 세 줄(시각), 낭독은 날짜 이름과 완료 전', function () {
  const r = row({ proposal_prep: prepOf({ pt: { time: '14:00' }, due_cells: { PT: dc('OVERDUE', '2026-12-05') } }) });
  const h = dueHtml(infoOf('PT'), r, { mark_cd: 'IN_PROGRESS' });
  assert.ok(h.indexOf('class="pb-mk three four"') > 0 && h.indexOf('<span class="pb-lb">일시</span><span class="pb-dt">12-05</span><span class="pb-lb">14:00</span>') > 0);
  assert.strictEqual(pb.cellAria(r, infoOf('PT'), { mark_cd: 'IN_PROGRESS' }, MARKS, ''), '청주시 PT: 지남, 일시 2026-12-05 14:00, 완료 전');
});

test('2단계 이사회: 개최일 칸은 준법 오른쪽(colspan 4), 세 칸은 날짜 없이, 상태는 가장 급한 것', function () {
  const cols = pb.viewColumns(COLUMNS);
  assert.strictEqual(COLUMNS.length, 27, '원본은 바꾸지 않는다');
  assert.strictEqual(cols.length, 28);
  assert.strictEqual(cols[8].col_cd, 'BOARD_DATE');
  assert.strictEqual(cols[7].col_cd, 'BOARD_COMPLIANCE');
  assert.strictEqual(pb.viewColumns(cols).length, 28);
  assert.deepStrictEqual(pb.viewColumns([col('PT', 'PT')]).length, 1);
  assert.strictEqual(pb.headModel(cols, GROUPS).top.filter(function (t) { return t.group === 'BOARD'; })[0].span, 4);
  const table = pb.tableHtml({ columns: cols, groups: GROUPS, marks: MARKS, rows: [row({ state_cd: 'CONFIRMED', can_check: false })], today: '2026-12-08', pending: {}, failed: {} });
  assert.strictEqual((table.match(/<td /g) || []).length, 28);
  assert.ok(table.indexOf('aria-colcount="29"') > 0);
  assert.strictEqual((table.match(/is-pre/g) || []).length, 23, '개최일 칸에는 빗금이 없다');

  const info = pb.colInfos(cols, GROUPS)[8];
  const make = function (a, b, c, o) {
    return row(Object.assign({ proposal_prep: prepOf({ due_cells: { BOARD_SECRETARIAT: a, BOARD_AUDIT: b, BOARD_COMPLIANCE: c } }) }, o || {}));
  };
  const d = '2026-12-10';
  const mixed = make(dc('DUE_SOON', d), dc('OVERDUE', d), dc('DONE', d));
  assert.strictEqual(pb.dueView(info, mixed, null).state, 'OVERDUE');
  const soon = make(dc('DUE_SOON', d), dc('DONE', d), dc('NA'));
  const h = dueHtml(info, soon, undefined);
  assert.ok(h.indexOf('aria-readonly="true"') > 0 && h.indexOf('<button') < 0 && h.indexOf('data-due="soon"') > 0 && h.indexOf('>12-10</span>') > 0);
  assert.ok(h.indexOf('<span class="pb-lb">') < 0, '개최일 열 칸에는 이름 줄이 없다');
  assert.strictEqual(pb.cellAria(soon, info, undefined, MARKS, ''), '청주시 이사회 › 개최일: 임박, 이사회 개최일 2026-12-10');
  assert.ok(dueHtml(info, make(dc('DONE', d), dc('DONE', d), dc('NA')), undefined).indexOf('<span class="pb-dt">12-10</span><svg class="pb-g done"') > 0);
  assert.ok(dueHtml(info, make(dc('NA'), dc('NA'), dc('NA')), undefined).indexOf('pb-g na') > 0);

  const three = dueHtml(infoOf('BOARD_AUDIT'), make(dc('OVERDUE', d), dc('OVERDUE', d), dc('OVERDUE', d)), { mark_cd: 'IN_PROGRESS' });
  assert.ok(three.indexOf('data-due="late"') > 0 && three.indexOf('pb-g late') > 0 && three.indexOf('pb-dt') < 0);

  // qa 12-08 P2-1: 서버 PROGRESS(날짜 있고 여유)라도 손 표시 '진행'이 없으면 날짜만
  const far = '2026-12-18';
  const idle = make(dc('PROGRESS', far), dc('PROGRESS', far), dc('PROGRESS', far));
  const ih = dueHtml(info, idle, undefined);
  assert.ok(ih.indexOf('<span class="pb-dt">12-18</span>') > 0 && ih.indexOf('<svg') < 0 && ih.indexOf('data-mk=') < 0 && ih.indexOf('예정') < 0, ih);
  assert.strictEqual(pb.cellAria(idle, info, undefined, MARKS, ''), '청주시 이사회 › 개최일: 시작 전, 이사회 개최일 2026-12-18');
  const going = make(dc('PROGRESS', far), dc('PROGRESS', far), dc('PROGRESS', far), { cells: { BOARD_AUDIT: { mark_cd: 'IN_PROGRESS' } } });
  const gh = dueHtml(info, going, undefined);
  assert.ok(gh.indexOf('<span class="pb-dt">12-18</span><svg class="pb-g prog"') > 0 && gh.indexOf('data-mk="IN_PROGRESS"') > 0, gh);
  assert.strictEqual(pb.cellAria(going, info, undefined, MARKS, ''), '청주시 이사회 › 개최일: 진행, 이사회 개최일 2026-12-18');
  const empty = make(dc('NONE'), dc('NONE'), dc('NONE'));
  assert.strictEqual(pb.cellAria(empty, info, undefined, MARKS, ''), '청주시 이사회 › 개최일: 시작 전');
});

test('이사회 개최일 칸: board_stage 진행·완료·키 없음', function () {
  const info = pb.colInfos(pb.viewColumns(COLUMNS), GROUPS)[8];
  const mk = function (stage, a) {
    const due = { due_cells: { BOARD_SECRETARIAT: dc(a || 'NONE'), BOARD_AUDIT: dc(a || 'NONE'), BOARD_COMPLIANCE: dc(a || 'NONE') } };
    return row({ proposal_prep: prepOf(stage === undefined ? due : Object.assign({ board_stage: stage }, due)) });
  };
  const open = mk({ state: 'OPEN', hold_cd: 'TARGET' });
  assert.strictEqual(pb.dueView(info, open, undefined).prog, true);
  assert.ok(pb.cellAria(open, info, undefined, MARKS, '').indexOf('청주시 이사회 › 개최일: 진행') === 0);
  assert.ok(dueHtml(info, open, undefined).indexOf('예정') > 0);
  const done = mk({ state: 'DONE', hold_cd: 'TARGET' });
  assert.strictEqual(pb.dueView(info, done, undefined).state, 'DONE');
  assert.strictEqual(pb.dueView(info, done, undefined).prog, false);
  const none = mk(undefined);
  assert.strictEqual(pb.dueView(info, none, undefined).prog, false);
  assert.strictEqual(pb.dueView(info, none, undefined).state, 'NONE');
  assert.strictEqual(pb.dueView(info, mk({ state: 'OPEN', hold_cd: 'TARGET' }, 'OVERDUE'), undefined).state, 'OVERDUE');
});

test('2단계 제안서 쪽: 마감일 두 줄, 완료·비대상은 색 없음, 상세를 못 여는 줄은 날짜 없음, 품의는 칠하지 않음', function () {
  const sd = infoOf('SUBMIT_DOCS');
  const cell = { mark_cd: 'NONE', docs_listed: 5, docs_required: 3, docs_ready: 1 };
  const r = row({ proposal_prep: prepOf({ docs: { state: 'DUE_SOON' }, appr: { state: 'OVERDUE' } }) });
  const h = dueHtml(sd, r, cell);
  assert.ok(h.indexOf('pb-flag">임박<span class="pb-n">1/3</span></span><span class="pb-lb">마감일</span><span class="pb-dt">12-10</span>') > 0);
  assert.ok(h.indexOf('class="pb-mk three"') > 0 && h.indexOf('data-due="soon"') > 0);
  assert.strictEqual(pb.cellAria(r, sd, cell, MARKS, ''), '청주시 제출서류: 임박, 내부 마감일 2026-12-10, 필수 서류 3개 중 1개 준비됨');
  assert.ok(dueHtml(sd, r, { mark_cd: 'DONE' }).indexOf('data-due=') < 0);
  assert.ok(dueHtml(sd, r, { mark_cd: 'NA' }).indexOf('마감일</span>') < 0);
  const hidden = row({ can_view: false, can_check: false, proposal_prep: prepOf({ due_internal: null, docs: { state: 'OVERDUE' } }) });
  const hh = dueHtml(sd, hidden, { mark_cd: 'NONE' });
  assert.ok(hh.indexOf('data-due="late"') > 0 && hh.indexOf('<span class="pb-lb">') < 0 && hh.indexOf('미입력') < 0);
  const tbd = row({ proposal_prep: prepOf({ due_internal: null, due_internal_tbd: true, proposal: { state: 'PROGRESS' } }) });
  assert.ok(dueHtml(infoOf('PROPOSAL'), tbd, { mark_cd: 'IN_PROGRESS' }).indexOf('<span class="pb-lb">미정</span>') > 0);
  ['SUBMIT_MONITOR', 'SUBMIT_PROPERTY'].forEach(function (cd) {
    assert.ok(dueHtml(infoOf(cd), r, { mark_cd: 'NONE' }).indexOf('data-due=') < 0, cd);
  });
  const going = row({ proposal_prep: prepOf({ docs: { state: 'PROGRESS' }, proposal: { state: 'PROGRESS' } }) });
  assert.ok(dueHtml(infoOf('PROPOSAL'), going, { mark_cd: 'IN_PROGRESS' }).indexOf('<span class="pb-lb">마감일</span><span class="pb-r1"><span class="pb-dt">12-10</span><svg class="pb-g prog"') > 0);
  assert.ok(dueHtml(sd, going, cell).indexOf('<span class="pb-r1"><span class="pb-lb">마감일</span><span class="pb-n">1/3</span></span><span class="pb-r1"><span class="pb-dt">12-10</span>') > 0);
});

test('제출서류 시작 전(손 표시 없음·준비 0): 빈칸, 낭독은 \'시작 전\', 임박·지남 경고는 그대로(사용자 12-08)', function () {
  const sd = infoOf('SUBMIT_DOCS');
  const idle = { mark_cd: 'NONE', docs_listed: 5, docs_required: 3, docs_ready: 0 };
  const at = function (state) { return row({ proposal_prep: prepOf({ docs: { state: state } }) }); };
  [idle, { mark_cd: 'NONE', docs_listed: 0, docs_required: 0, docs_ready: 0 }, { mark_cd: 'NONE' }].forEach(function (c) {
    const h = dueHtml(sd, at('PROGRESS'), c);
    assert.ok(/<button [^>]*><\/button>/.test(h), h);
    assert.ok(h.indexOf('data-mk=') < 0 && h.indexOf('data-due=') < 0);
  });
  const aria = pb.cellAria(at('PROGRESS'), sd, idle, MARKS, '');
  assert.strictEqual(aria, '청주시 제출서류: 시작 전, 내부 마감일 2026-12-10, 필수 서류 3개 중 0개 준비됨');
  assert.ok(pb.infoText(at('PROGRESS'), sd, idle, MARKS).indexOf('진행') < 0);
  [['DUE_SOON', 'soon', '임박'], ['OVERDUE', 'late', '지남']].forEach(function (x) {
    const h = dueHtml(sd, at(x[0]), idle);
    assert.ok(h.indexOf('data-due="' + x[1] + '"') > 0 && h.indexOf('pb-flag">' + x[2]) > 0, h);
    assert.ok(h.indexOf('<span class="pb-lb">마감일</span><span class="pb-dt">12-10</span>') > 0, h);
    assert.ok(pb.cellAria(at(x[0]), sd, idle, MARKS, '').indexOf('제출서류: ' + x[2] + ',') > 0);
  });
  // 서류를 1개 이상 준비했거나 손 표시가 있으면 지금 동작
  [{ mark_cd: 'NONE', docs_listed: 5, docs_required: 3, docs_ready: 1 }, { mark_cd: 'IN_PROGRESS', docs_listed: 5, docs_required: 3, docs_ready: 0 }].forEach(function (c) {
    const h = dueHtml(sd, at('PROGRESS'), c);
    assert.ok(h.indexOf('pb-g prog') > 0 && h.indexOf('data-mk="IN_PROGRESS"') > 0 && h.indexOf('마감일</span>') > 0, h);
    assert.ok(pb.cellAria(at('PROGRESS'), sd, c, MARKS, '').indexOf('제출서류: 진행,') > 0);
  });
  // 다른 열은 그대로
  const r = row({ proposal_prep: prepOf({ proposal: { state: 'PROGRESS' } }) });
  assert.ok(dueHtml(infoOf('PROPOSAL'), r, { mark_cd: 'NONE' }).indexOf('pb-g prog') > 0);
});

test('제출 칸 날짜는 기관 공식 마감일: 진행·임박·지남·완료·취소 대기, 없으면 날짜·색 없음', function () {
  const si = pb.colInfos([col('PROPOSAL_SUBMIT', '제안서 제출', null, 'AUTO')], {})[0];
  const at = function (s, o) { return row(Object.assign({ proposal_prep: prepOf({ due_internal: '2026-12-10', submit: s }) }, o || {})); };
  const prog = { mark_cd: 'IN_PROGRESS' }, done = { mark_cd: 'DONE' };
  const far = dueHtml(si, at({ state: 'PROGRESS', due_notice: '2026-12-24' }), prog);
  assert.ok(far.indexOf('<span class="pb-lb">마감일</span><span class="pb-r1"><span class="pb-dt">12-24</span><svg class="pb-g prog"') > 0 && far.indexOf('data-mk="IN_PROGRESS"') > 0);
  assert.ok(far.indexOf('12-10') < 0 && far.indexOf('내부 마감') < 0);
  const lateRow = at({ state: 'OVERDUE', due_notice: '2026-12-04' });
  const late = dueHtml(si, lateRow, prog);
  assert.ok(late.indexOf('data-due="late"') > 0 && late.indexOf('>지남</span><span class="pb-lb">마감일</span><span class="pb-dt">12-04</span>') > 0);
  assert.strictEqual(pb.cellAria(lateRow, si, prog, MARKS, ''), '청주시 제안서 제출: 지남, 기관 마감일 2026-12-04, 완료 전, 시스템이 채움');
  const sent = { state: 'DONE', due_notice: '2026-12-20', submitted_on: '2026-12-18' };
  const ok = dueHtml(si, at(sent), done);
  assert.ok(ok.indexOf('<span class="pb-lb">마감일</span><span class="pb-dt">12-20</span><span class="pb-r1"><span class="pb-lb">(12-18 제출)</span><svg class="pb-g done"') > 0);
  assert.ok(ok.indexOf('data-mk="DONE"') > 0 && ok.indexOf('data-due=') < 0);
  const wait = dueHtml(si, at(sent), { mark_cd: 'DONE', submit_status: 'REOPEN_PENDING' });
  assert.ok(wait.indexOf('pb-in three four') > 0 && wait.indexOf('(12-18 제출)') > 0 && wait.indexOf('<span class="pb-wait">취소 대기</span>') > 0);
  const none = dueHtml(si, at({ state: 'PROGRESS', due_notice: null }), prog);
  assert.ok(none.indexOf('pb-dt') < 0 && none.indexOf('pb-lb') < 0 && none.indexOf('data-due=') < 0 && none.indexOf('pb-g prog') > 0);
  assert.strictEqual(pb.cellAria(at({ state: 'PROGRESS' }), si, prog, MARKS, ''), '청주시 제안서 제출: 진행, 시스템이 채움');
});

test('2단계 제출 칸: 목록에는 \'취소 대기\'만, \'팀장 확인 대기\'는 말풍선·낭독에만', function () {
  const si = pb.colInfos([col('PROPOSAL_SUBMIT', '제안서 제출', null, 'AUTO')], {})[0];
  const r = row({ proposal_prep: prepOf({ submit: { state: 'DONE', due_notice: '2026-12-20', submitted_on: '2026-12-18' } }) });
  const cell = { mark_cd: 'DONE', submit_status: 'REOPEN_PENDING' };
  assert.ok(dueHtml(si, r, cell).indexOf('<span class="pb-wait">취소 대기</span>') > 0);
  assert.strictEqual(pb.cellAria(r, si, cell, MARKS, ''), '청주시 제안서 제출: 완료, 취소 대기, 기관 마감일 2026-12-20, 제출일 2026-12-18, 시스템이 채움');
  // qa 12-08 P3-4: 제출일이 있으면 기록한 날을 또 읽지 않고, 없으면 그대로 읽는다
  const marked = { mark_cd: 'DONE', marked_on: '2026-12-18' };
  assert.strictEqual(pb.cellAria(r, si, marked, MARKS, ''), '청주시 제안서 제출: 완료, 기관 마감일 2026-12-20, 제출일 2026-12-18, 시스템이 채움');
  assert.strictEqual(pb.cellAria(row(), si, marked, MARKS, ''), '청주시 제안서 제출: 완료, 2026-12-18, 시스템이 채움');
  const p = dueHtml(si, row({ proposal_prep: prepOf({ submit: { state: 'PROGRESS' } }) }), { mark_cd: 'IN_PROGRESS', submit_status: 'PENDING' });
  assert.ok(p.slice(p.indexOf('<span class="pb-in')).indexOf('대기') < 0);
  assert.ok(/ title="[^"]*팀장 확인 대기/.test(p));
});

test('올해가 아닌 날짜: 모든 날짜 칸이 \'YY년 이름\' + \'MM-DD\', 임박·지남에도 해와 PT 시각이 남는다(12-08)', function () {
  const has2 = function (h, s) { assert.ok(h.indexOf(s) > 0, s + ' :: ' + h); };
  const dt = '<span class="pb-dt">12-30</span>';
  const lb = function (s) { return '<span class="pb-lb">' + s + '</span>'; };
  // 칸 글자(말풍선·aria 속성 제외)에는 네 자리 해·YY-MM-DD가 없다
  const clean = function (h) { const body = h.replace(/ (title|aria-label)="[^"]*"/g, ''); assert.ok(!/20\d\d|\d\d-\d\d-\d\d/.test(body), body); };

  // PT: 지남·임박 네 줄(표시·YY년 일시·날짜·시각)
  [['OVERDUE', '지남'], ['DUE_SOON', '임박']].forEach(function (x) {
    const r = row({ proposal_prep: prepOf({ pt: { time: '14:00' }, due_cells: { PT: dc(x[0], '2025-12-30') } }) });
    const h = dueHtml(infoOf('PT'), r, { mark_cd: 'IN_PROGRESS' });
    has2(h, x[1] + '</span>' + lb('25년 일시') + dt + lb('14:00'));
    has2(h, 'class="pb-mk three four"');
    clean(h);
  });
  // 행사 칸(날짜)·완료
  const cer = row({ proposal_prep: prepOf({ due_cells: { CEREMONY: dc('DONE', '2025-12-30') } }) });
  const ch = dueHtml(infoOf('CEREMONY'), cer, { mark_cd: 'DONE' });
  has2(ch, lb('25년 날짜') + '<span class="pb-r1">' + dt);
  clean(ch);

  // 이사회 개최일 열: 'YY년' / 'MM-DD'
  const cols = pb.viewColumns(COLUMNS);
  const info = pb.colInfos(cols, GROUPS)[8];
  [['OVERDUE', '지남</span>'], ['DONE', '']].forEach(function (x) {
    const d = dc(x[0], '2025-12-30');
    const h = dueHtml(info, row({ proposal_prep: prepOf({ due_cells: { BOARD_SECRETARIAT: d, BOARD_AUDIT: d, BOARD_COMPLIANCE: d } }) }), undefined);
    has2(h, x[1] + lb('25년'));
    has2(h, dt);
    clean(h);
  });

  // 제안서 쪽 내부 마감일: 진행·지남
  const sd = infoOf('SUBMIT_DOCS');
  const cell = { mark_cd: 'IN_PROGRESS', docs_listed: 5, docs_required: 3, docs_ready: 1 };
  ['PROGRESS', 'OVERDUE'].forEach(function (state) {
    const h = dueHtml(sd, row({ proposal_prep: prepOf({ due_internal: '2025-12-30', docs: { state: state } }) }), cell);
    has2(h, lb('25년 마감일'));
    has2(h, dt);
    clean(h);
  });

  // 제출 칸: 마감일 해는 이름 줄, 제출일은 늘 MM-DD(전체 날짜는 낭독·말풍선)
  const si = pb.colInfos([col('PROPOSAL_SUBMIT', '제안서 제출', null, 'AUTO')], {})[0];
  const sent = row({ proposal_prep: prepOf({ submit: { state: 'DONE', due_notice: '2025-12-30', submitted_on: '2025-12-28' } }) });
  const ok = dueHtml(si, sent, { mark_cd: 'DONE' });
  has2(ok, lb('25년 마감일') + dt + '<span class="pb-r1">' + lb('(12-28 제출)'));
  has2(ok, '제출일 2025-12-28');
  clean(ok);
  const late = dueHtml(si, row({ proposal_prep: prepOf({ submit: { state: 'OVERDUE', due_notice: '2025-12-30' } }) }), { mark_cd: 'IN_PROGRESS' });
  has2(late, '지남</span>' + lb('25년 마감일') + dt);
  clean(late);
});

test('2단계 저장 직후: applyMark가 그 칸의 날짜 상태를 다시 정하고 이전 값을 돌려준다', function () {
  const r = row({ cells: { PT: { mark_cd: 'IN_PROGRESS' } }, proposal_prep: prepOf({ due_cells: { PT: dc('OVERDUE', '2026-12-05') } }) });
  const prev = pb.applyMark(r, 'PT', 'DONE', '2026-12-08', 3);
  assert.strictEqual(prev.state, 'OVERDUE');
  assert.strictEqual(r.proposal_prep.due_cells.PT.state, 'DONE');
  r.cells.PT = { mark_cd: 'DONE' };
  pb.applyMark(r, 'PT', 'NONE', '2026-12-08', 3);
  assert.strictEqual(r.proposal_prep.due_cells.PT.state, 'OVERDUE');
  assert.strictEqual(pb.applyMark(row(), 'PT', 'DONE', '2026-12-08', 3), null);
});

test('2단계 CSS·배선: 임박·지남 타일은 background-color(빗금 유지), 열 끼우기는 normalize에서', function () {
  assert.ok(/td\[data-due="soon"\] > \.pb-mk \{ background-color:var\(--pb-soon\); \}/.test(HTML));
  assert.ok(/td\[data-due="late"\] > \.pb-mk \{ background-color:var\(--red\); color:var\(--panel\); \}/.test(HTML));
  assert.ok(/col\.c-dl \{ width:104px; \}/.test(HTML));
  assert.ok(/#pp-board \{ --pb-line:#c3cad2;/.test(HTML), '열 테두리 한 단계 진하게');
  assert.ok(/\.pb-t td \{[^}]*border-right:1px solid var\(--pb-line\);/.test(HTML));
  assert.ok(HTML.indexOf('pb-hk') < 0);
  assert.ok(pb.legendHtml().indexOf('머리에 적힌') < 0 && pb.legendHtml().indexOf('기관 공식 마감일') > 0);
  assert.ok(/td\[data-due="soon"\] \.pb-lb \{ color:var\(--fg\); \}/.test(HTML), '노랑 칸 작은 글자 대비');
  assert.ok(/td\[data-due="late"\] \.pb-wait \{ color:var\(--panel\); \}/.test(HTML), '붉은 칸 취소 대기 글자');
  assert.ok(SRC.indexOf('pb.viewColumns(Array.isArray(x.columns)') > 0);
  assert.ok(pb.legendHtml(false, 5).indexOf('임박 — 날짜 5일 안') > 0);
});

test('현황표는 이전 서버 응답에도 금리승인 열만 표시한다', function () {
  const shown = pb.viewColumns([col('FIN_COMMITTEE', '가격결정위원회'), RATE_COL, col('BIZ_COMMITTEE', '출연금심의위원회')]);
  assert.deepStrictEqual(shown.map(function (c) { return [c.col_cd, c.label]; }), [
    ['FIN_COMMITTEE', '금리승인'], ['BIZ_COMMITTEE', '출연금심의위원회'],
  ]);
});

// ── 전산 짧은 표(view:'IT', 12-15 NEXT 200) ──
// 서버 stages 4칸(PrepBoardItView, 12-15 계약): PREP_PLAN·PREP_WRITE·PREP_APPR·PT. 줄은 stages{코드:{state_cd}} — 날짜 없음.
const IT_COLS = [
  { stage_cd: 'PREP_PLAN', no: 1, label: '담당자 및 마감일정' },
  { stage_cd: 'PREP_WRITE', no: 2, label: '제안서 및 서류' },
  { stage_cd: 'PREP_APPR', no: 3, label: '제안서 품의' },
  { stage_cd: 'PT', no: 4, label: '제안발표' },
];
function itRow(o) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '청주시', bid_subject_name: '2금고', bid_title: '2027년 금고 지정 공고', state_cd: 'IN_PROGRESS',
    state_name: '사전준비 중', ended: false, proposal_due: '2026-12-20', proposal_due_tbd: false, notice_due: '2027-01-10', proposal_state: 'PROGRESS',
    stages: { PREP_PLAN: { state_cd: 'DONE' }, PREP_WRITE: { state_cd: 'IN_PROGRESS' }, PREP_APPR: { state_cd: 'NONE' }, PT: { state_cd: 'NA' } },
    it_assignee_names: null, is_mine: true, can_view: true }, o || {});
}
function itData(rows, extra) {
  return Object.assign({ view: 'IT', scope: 'mine', scope_default: 'mine', team_resolved: true, today: '2026-12-15', stages: IT_COLS, truncated: false, rows: rows }, extra || {});
}
const IT_X = pb.itColumns(IT_COLS);
const IT_INFOS = pb.itInfos(IT_X.columns);

test('IT 열 정의: stages 4칸을 그대로(순서·번호·이름), 묶음 이름표는 없다', function () {
  assert.deepStrictEqual(IT_X.columns.map(function (c) { return c.col_cd; }), ['PREP_PLAN', 'PREP_WRITE', 'PREP_APPR', 'PT']);
  assert.deepStrictEqual(IT_X.groups, {});
  assert.deepStrictEqual(IT_INFOS.map(function (i) { return i.no; }), [1, 2, 3, 4]);
  assert.strictEqual(IT_INFOS[2].label, '제안서 품의');
  assert.ok(pb.isIt({ view: 'IT' }) && !pb.isIt({ view: 'SALES' }) && !pb.isIt(null) && !pb.isIt({}));
  assert.deepStrictEqual(pb.itColumns(null), { columns: [], groups: {} });
  assert.deepStrictEqual(pb.itColumns([{ stage_cd: 'PT', label: 'x' }]).columns.map(function (c) { return c.no; }), [1], '번호가 없으면 순서');
});

test('IT 머리: 열 이름(추진 단계)·묶음 \'제안서 작성\' colspan 4 아래에 번호 1~4 + 이름 4칸, 고정 열은 rowspan 2', function () {
  const h = pb.itHeadHtml(IT_X.columns);
  assert.ok(h.indexOf('colspan="4"') > 0 && h.indexOf('>제안서 작성</th>') > 0);
  assert.ok(h.indexOf('>추진 단계</th>') > 0 && h.indexOf('>단계</th>') < 0 && h.indexOf('>공고 마감</th>') > 0 && h.indexOf('제안서<br>작성기한') > 0);
  ['담당자 및 마감일정', '제안서 및 서류', '제안서 품의', '제안발표'].forEach(function (l, k) { assert.ok(h.indexOf('<span class="no">' + (k + 1) + '</span>' + l + '</th>') > 0, l); });
  assert.strictEqual((h.match(/rowspan="2"/g) || []).length, 5, '기관·공고명·작성기한·공고 마감·추진 단계');
  assert.ok(pb.itHeadHtml([], {}).indexOf('colspan') < 0, '칸을 모르면 묶음 머리 없이 고정 열만');
});

test('IT 날짜 칸: 임박·지남은 글자와 data-due, 끝난 줄은 칠하지 않음, 없으면 미입력·미정, 다른 해는 YY년 줄', function () {
  assert.deepStrictEqual(pb.itDueView('2026-12-17', false, 'DUE_SOON', false, '2026-12-15'), { date: '2026-12-17', tbd: false, level: 'soon', year: '' });
  assert.strictEqual(pb.itDueView('2026-12-10', false, 'OVERDUE', false, '2026-12-15').level, 'late');
  assert.strictEqual(pb.itDueView('2026-12-10', false, 'OVERDUE', true, '2026-12-15').level, '', '끝난 건은 지남을 칠하지 않는다');
  assert.strictEqual(pb.itDueView('2027-01-10', false, 'PROGRESS', false, '2026-12-15').year, '27년');
  const r = pb.itRowHtml({ row: itRow({ proposal_due: '2026-12-17', proposal_state: 'DUE_SOON' }), infos: IT_INFOS, today: '2026-12-15', r: 0 });
  assert.ok(r.indexOf('data-due="soon"') > 0 && r.indexOf('임박') > 0 && r.indexOf('>12-17<') > 0 && r.indexOf('제안서 작성기한: 2026-12-17, 임박') > 0);
  assert.ok(r.indexOf('>27년<') > 0 && r.indexOf('>01-10<') > 0, '공고 마감은 다른 해라 YY년');
  const none = pb.itRowHtml({ row: itRow({ proposal_due: null, proposal_due_tbd: true, notice_due: null }), infos: [], today: '2026-12-15', r: 0 });
  assert.ok(none.indexOf('>미정<') > 0 && none.indexOf('>—<') > 0 && none.indexOf('미입력') < 0 && none.indexOf('data-due') < 0, 'IT 표 빈 값은 —');
  assert.ok(/class="pb-it-s"[^>]*><span class="pb-lb">—<\/span><\/td>/.test(pb.itRowHtml({ row: itRow({ state_name: '' }), infos: [], today: '2026-12-15', r: 0 })), '단계 없음도 —');
  assert.ok(pb.truncWarnHtml(true).indexOf('앞쪽 일부만 보입니다') > 0 && pb.truncWarnHtml(true).indexOf('gd-band') < 0 && pb.truncWarnHtml(false) === '' && pb.truncWarnHtml(undefined) === '', 'truncated 회색 안내');
  assert.ok(/B\.view === 'IT' \? pb\.truncWarnHtml\(B\.data\.truncated\)/.test(fs.readFileSync(path.join(__dirname, '..', 'js', 'prepboard.js'), 'utf8')), 'paintWarn 배선');
  const late = pb.itRowHtml({ row: itRow({ proposal_due: '2026-12-10', proposal_state: 'OVERDUE' }), infos: [], today: '2026-12-15', r: 0 });
  assert.ok(late.indexOf('data-due="late"') > 0 && late.indexOf('지남') > 0);
  const ended = pb.itRowHtml({ row: itRow({ ended: true, state_name: '확정 취소', proposal_state: 'OVERDUE', proposal_due: '2026-12-10' }), infos: [], today: '2026-12-15', r: 0 });
  assert.ok(ended.indexOf('data-due') < 0 && ended.indexOf('class="is-ended"') > 0 && ended.indexOf('pb-chip') > 0);
});

test('IT 단계 칸: 영업 표와 같은 .pb-in·글리프·바탕, 손 단추·칸 메뉴 없음(aria-readonly), 날짜 없음, 비대상(글리프)과 값 없음(—)이 다르다', function () {
  const infos = IT_INFOS;
  const tr = pb.itRowHtml({ row: itRow(), infos: infos, today: '2026-12-15', r: 2 });
  assert.ok(tr.indexOf('<table') < 0 && (tr.match(/data-col="(PREP_PLAN|PREP_WRITE|PREP_APPR|PT)"/g) || []).length === 4);
  assert.ok(tr.indexOf('pb-mk') < 0 && tr.indexOf('aria-haspopup') < 0 && tr.indexOf('role="gridcell" aria-readonly="true"') > 0);
  assert.ok(tr.indexOf('data-col="PREP_PLAN" data-mk="DONE"') > 0 && tr.indexOf('data-col="PREP_WRITE" data-mk="IN_PROGRESS"') > 0);
  assert.ok(tr.indexOf('data-col="PT" data-mk') < 0 && tr.indexOf('data-col="PREP_APPR" data-mk') < 0, '비대상·시작 전은 바탕 없음');
  assert.ok(tr.indexOf('class="pb-g done"') > 0 && tr.indexOf('class="pb-g prog"') > 0 && tr.indexOf('class="pb-g na"') > 0);
  assert.ok(tr.indexOf('청주시 1 담당자 및 마감일정: 완료') > 0 && tr.indexOf('청주시 3 제안서 품의: 시작 전') > 0 && tr.indexOf('청주시 4 제안발표: 비대상') > 0);
  const apprCell = tr.split('data-col="PREP_APPR"')[1].split('</td>')[0];
  assert.ok(apprCell.indexOf('<svg') < 0 && apprCell.indexOf('pb-lb') < 0, '시작 전은 빈 바탕(글리프·글자 없음)');
  assert.ok(/>\d{2}-\d{2}</.test(tr.split('data-col="PREP_PLAN"')[1]) === false, '칸 안에는 날짜를 적지 않는다');
  assert.ok(tr.indexOf('data-r="2" data-c="0"') > 0 && tr.indexOf('data-r="2" data-c="5"') > 0 && tr.indexOf('data-r="2" data-c="8"') > 0 && tr.indexOf('data-r="2" data-c="9"') < 0, '키보드 위치: 이름 0, 고정 열 1~4, 서버 칸 5~8');
  const ended = pb.itRowHtml({ row: itRow({ ended: true }), infos: infos, today: '2026-12-15', r: 0 });
  assert.ok(ended.indexOf('data-mk') < 0, '끝난 줄은 칸 색 없음');
  assert.ok(pb.itCellHtml({ info: infos[0], row: itRow({ stages: { PREP_PLAN: { state_cd: 'WON' } } }), r: 0, c: 5 }).indexOf('data-mk') < 0, '모르는 값은 시작 전');
  const miss = pb.itCellHtml({ info: infos[1], row: itRow({ stages: {} }), r: 0, c: 6 });
  assert.ok(miss.indexOf('<span class="pb-lb">—</span>') > 0 && miss.indexOf('1: 없음') < 0 && miss.indexOf('2 제안서 및 서류: 없음') > 0 && miss.indexOf('<svg') < 0 && miss.indexOf('data-mk') < 0, '값 없음은 —(비대상 글리프와 다름)');
  assert.ok(pb.itCellHtml({ info: infos[1], row: itRow({ stages: null }), r: 0, c: 6 }).indexOf('없음') > 0, 'stages 자체가 없어도 깨지지 않는다');
});

test('IT 기관 칸: can_view이면 링크 단추, 아니면 글자(.pb-nm-t)와 말풍선, 전산팀장은 작은 글자로 담당 이름(null이면 생략), 칩은 끝난 건만', function () {
  const infos = IT_INFOS;
  const on =pb.itRowHtml({ row: itRow(), infos: infos, today: '2026-12-15', r: 0 });
  assert.ok(on.indexOf('<button type="button" class="pb-nm" data-pb="open"') > 0 && on.indexOf('pb-nm-t') < 0 && on.indexOf('pb-asg') < 0 && on.indexOf('pb-chip') < 0);
  const off = pb.itRowHtml({ row: itRow({ can_view: false, it_assignee_names: ['김하나', '이<둘>'] }), infos: infos, today: '2026-12-15', r: 0 });
  assert.ok(off.indexOf('<span class="pb-nm-t">청주시</span>') > 0 && off.indexOf('data-pb="open"') < 0 && off.indexOf('title="' + pb.T.itNoView + '"') > 0);
  assert.ok(off.indexOf('<span class="pb-lb pb-asg">김하나, 이&lt;둘&gt;</span>') > 0, '담당 이름은 이스케이프');
  assert.strictEqual(pb.itNames(['  ', '가', null, '나']), '가, 나');
  assert.strictEqual(pb.itNames('한 사람'), '한 사람');
  assert.strictEqual(pb.itNames(null) + pb.itNames(undefined) + pb.itNames(5), '');
});

test('IT 공고명 칸: 공고 전이면 칩 \'아직 입찰 공고 전\' + 입찰 대상, 있으면 제목(말풍선에 전체)', function () {
  const infos = [];
  const pre = pb.itRowHtml({ row: itRow({ bid_title: null }), infos: infos, today: '2026-12-15', r: 0 });
  assert.ok(pre.indexOf('pb-it-none">아직 입찰 공고 전<') > 0 && pre.indexOf('<span class="pb-lb">2금고</span>') > 0 && pre.indexOf('pb-it-t') < 0);
  const has1 = pb.itRowHtml({ row: itRow(), infos: infos, today: '2026-12-15', r: 0 });
  assert.ok(has1.indexOf('<span class="pb-it-t">2027년 금고 지정 공고</span>') > 0 && has1.indexOf('title="2금고 · 2027년 금고 지정 공고"') > 0 && has1.indexOf('아직 입찰 공고 전') < 0);
  assert.ok(has1.indexOf('class="pb-it-s"') > 0 && has1.indexOf('>사전준비 중</td>') > 0);
});

test('IT 표·빈 표·스켈레톤: 0건은 tr.tb-empty 한 줄(팀원·팀장 문구), 검색 0건은 기존 문구, 스켈레톤은 머리 진짜 + 5줄(서버 칸은 막대 없음)', function () {
  assert.strictEqual(pb.itEmptyText(0, 0, { scope: 'mine' }), '나에게 배정된 제안서 작성 건이 없습니다.');
  assert.strictEqual(pb.itEmptyText(0, 0, { scope: 'team' }), '팀에 배정된 제안서 작성 건이 없습니다.');
  assert.strictEqual(pb.itEmptyText(0, 0, { scope: 'dept' }), '팀에 배정된 제안서 작성 건이 없습니다.');
  assert.strictEqual(pb.itEmptyText(3, 0, { q: '강남', scope: 'mine' }), '조건에 맞는 기관이 없습니다.');
  assert.strictEqual(pb.itEmptyText(3, 3, { q: '', scope: 'mine' }), '');
  const em = pb.tableHtml({ view: 'IT', columns: IT_X.columns, groups: IT_X.groups, rows: [], today: '2026-12-15', emptyText: pb.T.itEmptyMine });
  assert.ok(em.indexOf('class="tb-empty"') > 0 && em.indexOf(pb.T.itEmptyMine) > 0 && em.indexOf('colspan="9"') > 0 && em.indexOf('<thead>') > 0 && em.indexOf('data-pb="') < 0, '단추 없음, 머리는 그대로');
  const t = pb.tableHtml({ view: 'IT', columns: IT_X.columns, groups: IT_X.groups, rows: [itRow(), itRow({ bid_case_id: 'B2' })], today: '2026-12-15' });
  assert.ok(t.indexOf('role="grid" aria-readonly="true"') > 0 && t.indexOf('aria-colcount="9"') > 0 && t.indexOf('aria-rowcount="4"') > 0 && (t.match(/<tr data-bid=/g) || []).length === 2);
  assert.ok(t.indexOf('pb-t pb-it') > 0 && (t.match(/<col /g) || []).length === 9 && t.indexOf('<span class="no">4</span>제안발표') > 0);
  const sk = pb.skeletonHtml({ view: 'IT', columns: IT_X.columns, groups: IT_X.groups }, 5);
  assert.ok(sk.indexOf('>제안서 작성</th>') > 0 && sk.indexOf('>추진 단계</th>') > 0, '머리는 진짜 글자');
  assert.strictEqual((sk.match(/<tr class="sk-row">/g) || []).length, 5);
  const one = sk.split('<tr class="sk-row">')[1];
  assert.strictEqual((one.match(/<td/g) || []).length, 8, '고정 4칸 + 단계 4칸(격자선만 있는 빈 칸)');
  assert.ok(one.indexOf('sk-chip') > 0 && (one.match(/sk-line/g) || []).length === 4, '막대는 기관·공고명·날짜 둘뿐, 단계 칸에는 없다');
  assert.ok(sk.indexOf('<span class="no">1</span>담당자 및 마감일정') > 0 && sk.indexOf('colspan="4"') > 0, '스켈레톤 머리도 번호 1~4');
  const first = pb.skeletonHtml({ view: 'IT', columns: [] }, 5);
  assert.ok(first.indexOf('>추진 단계</th>') > 0 && first.indexOf('colspan') < 0);
  assert.ok(pb.skeletonHtml({ columns: COLUMNS, groups: GROUPS }, 5).indexOf('pb-it') < 0, '영업 표 스켈레톤은 그대로');
});

test('IT 범위 이름표: 내 배정 건 / 팀원 배정 건 포함, 팀 범위를 못 정했으면 내 배정 건', function () {
  assert.strictEqual(pb.itRangeText('mine', true), '내 배정 건');
  assert.strictEqual(pb.itRangeText('team', true), '팀원 배정 건 포함');
  assert.strictEqual(pb.itRangeText('dept', true), '팀원 배정 건 포함');
  assert.strictEqual(pb.itRangeText('team', false), '내 배정 건');
  assert.strictEqual(pb.itRangeText('', true), '내 배정 건');
});

test('IT 범례: 완료·진행·임박·지남·시작 전·비대상만 — 빗금(개설 전)·탈락 마침·이사회 설명은 숨김, 영업 범례는 그대로', function () {
  const it = pb.legendHtml(true, 3, true, true);
  assert.ok(it.indexOf('sw-pre') < 0 && it.indexOf('s-f') < 0 && it.indexOf('pb-lnote') < 0 && it.indexOf('이사회') < 0);
  ['완료', '진행', '임박', '지남', '시작 전', '비대상'].forEach(function (w) { assert.ok(it.indexOf(w) > 0, w); });
  const sales = pb.legendHtml(true, 3, true);
  assert.ok(sales.indexOf('sw-pre') > 0 && sales.indexOf('s-f') > 0 && sales.indexOf('pb-lnote') > 0);
});

function withItEls(fn) {
  return withDom(async function () {
    const mk = function () { return { hidden: false, textContent: '', innerHTML: '', checked: false, setAttribute: function () {}, removeAttribute: function () {}, querySelectorAll: function () { return []; } }; };
    const els = { 'pb-scope': mk(), 'pb-hint': mk(), 'pb-range': mk(), 'pb-range-v': mk(), 'pb-live': mk(), 'pb-err': mk(), 'pb-legend': mk(), 'pb-count': mk() };
    els['pb-range'].hidden = true;
    const orig = ENV.doc.getElementById;
    ENV.doc.getElementById = function (id) { return has(els, id) ? els[id] : orig(id); };
    try { await fn(els); } finally { ENV.doc.getElementById = orig; }
  });
}

test('IT 화면 배선: scope 없이 요청, [내/팀/부서 작업]·안내 숨김, 범위 이름표 표시, 새로 고침·끝난 건도 scope 없음, 계정 전환 뒤 원래대로', withItEls(async function (e) {
  const h = recHooks();
  pb.show(h, {});
  assert.deepStrictEqual(h.calls, ['/prep-board']);
  h.pend[0].res(itData([itRow(), itRow({ bid_case_id: 'B2', institution_name: '진주시', can_view: false, it_assignee_names: ['김하나'] })], { scope: 'team' }));
  await flush();
  assert.strictEqual(e['pb-scope'].hidden, true);
  assert.strictEqual(e['pb-hint'].hidden, true);
  assert.strictEqual(e['pb-range'].hidden, false);
  assert.strictEqual(e['pb-range-v'].textContent, '팀원 배정 건 포함');
  assert.ok(ENV.box.innerHTML.indexOf('pb-t pb-it') > 0 && ENV.box.innerHTML.indexOf('청주시') > 0 && ENV.box.innerHTML.indexOf('pb-nm-t">진주시') > 0 && ENV.box.innerHTML.indexOf('pb-mk') < 0);
  assert.strictEqual(e['pb-legend'].innerHTML.indexOf('pb-lnote'), -1);
  ENV.L.click({ target: btnOf({ id: 'pb-refresh' }) });
  assert.strictEqual(h.calls[1], '/prep-board', '새로 고침도 scope를 보내지 않는다');
  h.pend[1].res(itData([itRow()], { scope: 'team' }));
  await flush();
  ENV.L.change({ target: { id: 'pb-ended', checked: true } });
  assert.strictEqual(h.calls[2], '/prep-board?include_ended=true');
  h.pend[2].res(itData([itRow()], { scope: 'team' }));
  await flush();
  ENV.L.click({ target: btnOf({ 'data-scope': 'dept' }) });
  assert.strictEqual(h.calls.length, 3, '숨은 범위 단추가 어떻게든 눌려도 전산 표는 범위를 바꿔 다시 부르지 않는다');
  pb.reset();
  assert.strictEqual(e['pb-scope'].hidden, false);
  assert.strictEqual(e['pb-range'].hidden, true);
}));

test('IT 0건·키보드·상세: 팀원·팀장 문구, 끝 칸은 고정 4열 + 서버 칸, 이름 링크는 줄 모양을 넘기지 않고 열고 can_view=false는 안 열린다', withItEls(async function (e) {
  const opened = [];
  const h = recHooks();
  h.openCase = function (bid, name, bd) { opened.push([bid, name, bd]); };
  pb.show(h, {});
  h.pend[0].res(itData([], { scope: 'mine' }));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('class="tb-empty"') > 0 && ENV.box.innerHTML.indexOf('나에게 배정된 제안서 작성 건이 없습니다.') > 0);
  ENV.L.click({ target: btnOf({ id: 'pb-refresh' }) });
  h.pend[1].res(itData([], { scope: 'team' }));
  await flush();
  assert.ok(ENV.box.innerHTML.indexOf('팀에 배정된 제안서 작성 건이 없습니다.') > 0);
  ENV.L.click({ target: btnOf({ id: 'pb-refresh' }) });
  h.pend[2].res(itData([itRow(), itRow({ bid_case_id: 'B2', institution_name: '진주시', can_view: false })], { scope: 'team' }));
  await flush();
  const tr = { getAttribute: function (k) { return k === 'data-bid' ? 'B1' : null; } };
  const nm = { classList: { contains: function () { return false; } }, id: '', getAttribute: function (k) { return k === 'data-pb' ? 'open' : null; }, closest: function (s) { return s === 'button' ? nm : s === 'tr' ? tr : null; } };
  ENV.L.click({ target: nm });
  assert.deepStrictEqual(opened, [['B1', '청주시', null]]);
  const tr2 = { getAttribute: function (k) { return k === 'data-bid' ? 'B2' : null; } };
  const nm2 = { classList: { contains: function () { return false; } }, id: '', getAttribute: function (k) { return k === 'data-pb' ? 'open' : null; }, closest: function (s) { return s === 'button' ? nm2 : s === 'tr' ? tr2 : null; } };
  ENV.L.click({ target: nm2 });
  assert.strictEqual(opened.length, 1, 'can_view=false 줄은 열리지 않는다');
  assert.strictEqual(pb.nextPos({ r: 0, c: 4 }, 'End', false, 2, 8).c, 8, '끝 칸 = 고정 4열 + 단계 4칸');
  assert.ok(SRC.indexOf('rows.length, colCount())') > 0 && SRC.indexOf("B.data.view === 'IT' ? 4 : 0") > 0, '키보드 끝 칸 수는 IT면 고정 4열을 더한다');
}));

test('IT 소스 규칙: scope를 보내지 않고, 손 체크 PUT은 IT 줄에서 만들지 않으며, 새 hex·is_mine·보간 없음', function () {
  assert.ok(SRC.indexOf("B.view === 'IT' ? '' : B.scope") > 0);
  const it = SRC.slice(SRC.indexOf('// ── 전산 짧은 표(응답 view'), SRC.indexOf('// 칸 메뉴 마크업(규격 6-5)'));
  assert.ok(it.length > 1000 && !/hooks\.req|\.is_mine|\bPUT\b|pb-mk|aria-haspopup/.test(it), '전산 표 마크업에는 요청·손 단추가 없다');
  assert.ok(HTML.indexOf('id="pb-range"') > 0 && HTML.indexOf('id="pb-range-v"') > 0 && /<span class="pb-range" id="pb-range" hidden>/.test(HTML));
  assert.ok(HTML.indexOf('> 끝난 건도 보기</label>') > 0 && HTML.indexOf('취소·중단한 건도 보기') < 0, '영업·전산이 같은 상자 문구');
  assert.ok(/\.pb-scope\[hidden\], #pb-hint\[hidden\], #pp-board \.pb-range\[hidden\] \{ display:none; \}/.test(HTML));
  assert.ok(/\.pb-t\.pb-it \{ width:100%; min-width:1092px; \}/.test(HTML) && !/col\.c-it-n \{ min-width/.test(HTML), '최소 폭 1092 = 208+220+192+120+88×4, 듣지 않는 col min-width는 없앴다');
  assert.ok(/\.pb-t thead th \.no \{/.test(HTML), '단계 번호 모양');
});
