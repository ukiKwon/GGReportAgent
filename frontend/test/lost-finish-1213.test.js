'use strict';
// 결과발표 '탈락' 마무리(사용자 12-13 밤) — 규격: handoff/agents/design-reviewer/2026-12-13_2337_a793549b.md · 서버 계약: handoff/agents/backend-dev/2026-12-13_2230_a24ef6ff.md 6절.
// 목록(prepboard.js)·상세(prep.js·preptask.js)·CSS(index.html)가 같은 계약을 쓰는지 본다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pb = require('../js/prepboard.js');
const pt = require('../js/preptask.js');
const prep = require('../js/prep.js');

const ROOT = path.join(__dirname, '..');
function src(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n'); }
const PB_SRC = src('js/prepboard.js');
const PREP_SRC = src('js/prep.js');
const HTML = src('index.html');

function col(cd, label, group, kind) { return { col_cd: cd, label: label, group: group || null, kind: kind || 'MANUAL', editable: (kind || 'MANUAL') === 'MANUAL' }; }
const COLUMNS = [
  col('PT', 'PT'), col('RESULT', '결과발표'), col('PRIORITY_NEGO', '우선협상'), col('AGREE_LEGAL', '협약서'),
  col('CONTRACT_AUDIT', '감사·감시', 'CONTRACT_APPR'), col('ATM', 'ATM', 'AFTER_CARE'), col('CEREMONY', '협약식'),
];
const GROUPS = { CONTRACT_APPR: '협약체결품의', AFTER_CARE: '사후 관리' };
const MARKS = [{ mark_cd: 'DONE', symbol: 'V', name: '완료' }, { mark_cd: 'IN_PROGRESS', symbol: '△', name: '진행' },
  { mark_cd: 'NA', symbol: '-', name: '비대상' }, { mark_cd: 'NONE', symbol: '', name: '시작 전' },
  { mark_cd: 'WON', symbol: null, name: '선정' }, { mark_cd: 'LOST', symbol: null, name: '탈락' }];
const FIN14 = ['PRIORITY_NEGO', 'AGREE_LEGAL', 'CONTRACT_AUDIT', 'CONTRACT_MONITOR', 'CONTRACT_STRATEGY', 'CONTRACT_PROPERTY', 'CONTRACT_LEGAL', 'CONTRACT_BRANCH',
  'ATM', 'KB_CARD', 'IT_BUILD', 'VIP', 'RATE_APPROVAL', 'CEREMONY'];
const infos = pb.colInfos(COLUMNS, GROUPS);
function infoOf(cd) { return infos.filter(function (i) { return i.cd === cd; })[0]; }
function row(o) {
  return Object.assign({ bid_case_id: 'B0', institution_id: 'I1', institution_name: '청주시', state_cd: 'IN_PROGRESS', state_name: '사전준비 중', ended: false,
    assignee_names: ['1대리'], current_banks: [], can_view: true, can_check: true, is_mine: true, cells: {} }, o || {});
}
const FIN_ROW = row({ lost_finished: true, cells: { RESULT: { mark_cd: 'LOST', rev_no: 1 }, ATM: { mark_cd: 'DONE', rev_no: 4, marked_on: '2026-12-01' }, CEREMONY: { mark_cd: 'IN_PROGRESS', rev_no: 2 } } });

// ── ① cellModel·cellHtml: 마무리 칸 ──
test('cellModel 마무리 칸: 줄이 마무리됐고 칸이 lost_finish_cols에 있으면 \'-\'만(단추·색·날짜·서류·예정·추가확인 없음), 저장된 옛 값은 그리지 않는다', function () {
  const m = pb.cellModel(infoOf('ATM'), FIN_ROW, FIN_ROW.cells.ATM, '2026-12-13', FIN14);
  assert.strictEqual(m.fin, true);
  assert.strictEqual(m.glyph, 'na');
  assert.strictEqual(m.mark, 'NA');
  assert.strictEqual(m.button, false);
  assert.strictEqual(m.tint, '');
  assert.strictEqual(m.level, '');
  assert.strictEqual(m.due, null);
  assert.strictEqual(m.docs, null);
  assert.strictEqual(m.plan, false);
  assert.strictEqual(m.recheck, false);
  assert.strictEqual(m.pre, false);
  const ceremony = pb.cellModel(infoOf('CEREMONY'), FIN_ROW, FIN_ROW.cells.CEREMONY, '2026-12-13', FIN14);
  assert.strictEqual(ceremony.fin, true);
  assert.strictEqual(ceremony.plan, false, '진행 값이 남아 있어도 \'예정\'을 붙이지 않는다');
  // 마무리가 아니거나 칸 목록에 없으면 기존 그대로
  assert.ok(!pb.cellModel(infoOf('ATM'), row({ cells: { ATM: { mark_cd: 'DONE' } } }), { mark_cd: 'DONE' }, '2026-12-13', FIN14).fin);
  assert.ok(!pb.cellModel(infoOf('ATM'), FIN_ROW, FIN_ROW.cells.ATM, '2026-12-13').fin, '칸 목록이 없으면(옛 서버) 가리지 않는다');
  assert.ok(!pb.cellModel(infoOf('PT'), FIN_ROW, {}, '2026-12-13', FIN14).fin, '목록 밖 칸(PT)은 그대로');
  assert.ok(!pb.cellModel(infoOf('RESULT'), FIN_ROW, FIN_ROW.cells.RESULT, '2026-12-13', FIN14).fin, '결과발표 칸은 마무리 칸이 아니다');
});

test('cellHtml 마무리 칸: td.is-fin + .pb-in(단추 아님), 말풍선·aria는 \'탈락으로 마침\', 색·날짜 경고 속성 없음, 결과발표 칸은 \'제안 준비 마침\'을 덧붙인다', function () {
  const h = pb.cellHtml({ info: infoOf('ATM'), row: FIN_ROW, cell: FIN_ROW.cells.ATM, marks: MARKS, today: '2026-12-13', r: 0, c: 6, lostCols: FIN14 });
  assert.ok(h.indexOf('<td role="gridcell" aria-readonly="true" tabindex="-1" aria-label="청주시 ' + infoOf('ATM').fullLabel + ': 탈락으로 마침" title="' + infoOf('ATM').fullLabel + ' · 탈락으로 마침"') === 0, h);
  assert.ok(h.indexOf('is-fin') > 0 && h.indexOf('<span class="pb-in"><svg class="pb-g na"') > 0, h);
  assert.ok(h.indexOf('<button') < 0 && h.indexOf('data-mk=') < 0 && h.indexOf('data-due=') < 0 && h.indexOf('pb-dt') < 0, h);
  assert.strictEqual(pb.cellAria(FIN_ROW, infoOf('ATM'), FIN_ROW.cells.ATM, MARKS, '2026-12-13', FIN14), '청주시 ' + infoOf('ATM').fullLabel + ': 탈락으로 마침');
  assert.strictEqual(pb.infoText(FIN_ROW, infoOf('ATM'), FIN_ROW.cells.ATM, MARKS, FIN14), infoOf('ATM').fullLabel + ' · 탈락으로 마침');
  // 결과발표 칸: 계속 단추, 끝에 제안 준비 마침
  const r = pb.cellHtml({ info: infoOf('RESULT'), row: FIN_ROW, cell: FIN_ROW.cells.RESULT, marks: MARKS, today: '2026-12-13', r: 0, c: 2, lostCols: FIN14 });
  assert.ok(r.indexOf('<button') > 0 && r.indexOf('pb-tx pb-lost') > 0 && r.indexOf(', 제안 준비 마침"') > 0 && r.indexOf(' · 제안 준비 마침"') > 0, r);
  // 마무리 전 줄은 기존 모양 그대로
  const plain = pb.cellHtml({ info: infoOf('ATM'), row: row({ cells: { ATM: { mark_cd: 'DONE', rev_no: 1 } } }), cell: { mark_cd: 'DONE', rev_no: 1 }, marks: MARKS, today: '2026-12-13', r: 0, c: 6, lostCols: FIN14 });
  assert.ok(plain.indexOf('is-fin') < 0 && plain.indexOf('<button') > 0 && plain.indexOf('data-mk="DONE"') > 0);
});

test('범례: 마무리 줄이 있을 때만 \'탈락으로 마침\' 항목이 비대상 바로 뒤에 붙는다', function () {
  const a = pb.legendHtml(false, 3, true), b = pb.legendHtml(false, 3, false), c = pb.legendHtml();
  assert.ok(a.indexOf('<i class="sw s-f"></i>') > 0 && a.indexOf('탈락으로 마침</span>') > 0);
  assert.ok(a.indexOf('비대상</span>') < a.indexOf('탈락으로 마침'), '비대상 뒤');
  assert.ok(b.indexOf('탈락으로 마침') < 0 && c.indexOf('탈락으로 마침') < 0);
});

// ── ② 요청 본문·문구 ──
test('checkBody·needFinish: finish_lost는 마무리할 때만 싣고, 마무리 전의 결과발표 \'탈락\'만 창을 먼저 연다(옛 탈락 건 재선택 포함)', function () {
  assert.deepStrictEqual(pb.checkBody('LOST', 2, true), { mark_cd: 'LOST', base_rev: 2, finish_lost: true });
  assert.deepStrictEqual(pb.checkBody('DONE', 0, false), { mark_cd: 'DONE', base_rev: 0 });
  const old = row({ cells: { RESULT: { mark_cd: 'LOST', rev_no: 2 } } });   // 옛 탈락 건(마무리 없음)
  assert.strictEqual(pb.needFinish(old, 'RESULT', 'LOST'), true, '같은 값이어도 창이 먼저');
  assert.strictEqual(pb.needFinish(row(), 'RESULT', 'LOST'), true);
  assert.strictEqual(pb.needFinish(FIN_ROW, 'RESULT', 'LOST'), false, '이미 마무리됐으면 창 없음');
  assert.strictEqual(pb.needFinish(old, 'RESULT', 'WON'), false, '다른 값으로 바꿀 때는 추가 창 없음');
  assert.strictEqual(pb.needFinish(old, 'PT', 'LOST'), false);
  assert.deepStrictEqual(pb.FIN_ASK, { title: '안내', text: '제안 준비를 마칩니다.', go: '확인', cancel: '취소' });
});

test('saveError LOST_FINISHED·성공 문구·띠 문구가 규격 5절 그대로', function () {
  assert.strictEqual(pb.saveError(409, 'LOST_FINISHED', { inst: '청주시', col: '협약식' }), '청주시은(는) 탈락으로 제안 준비를 마쳐 협약식을(를) 적을 수 없습니다. [새로 고침]으로 최신 상태를 확인하세요.');
  assert.strictEqual(pb.saveError(409, 'LOST_FINISHED', { inst: '청주시', col: '협약식', msg: '서버 문구' }), '청주시은(는) 탈락으로 제안 준비를 마쳐 협약식을(를) 적을 수 없습니다. [새로 고침]으로 최신 상태를 확인하세요.', '고정 문구');
  assert.strictEqual(pb.finishOkText(1), '결과발표를 탈락으로 저장하고 제안 준비를 마쳤습니다. 팀장에게 쪽지를 보냈습니다.');
  assert.strictEqual(pb.finishOkText(0), '결과발표를 탈락으로 저장하고 제안 준비를 마쳤습니다.');
  assert.strictEqual(pb.finishOkText(null), '결과발표를 탈락으로 저장하고 제안 준비를 마쳤습니다.');
  const band = pb.notifyBandHtml('청주시');
  assert.ok(band.indexOf('class="gd-band is-warn"') > 0 && band.indexOf('role="status"') > 0 && band.indexOf('<b>팀장에게 알리지 못함</b>') > 0, band);
  assert.ok(band.indexOf(' — 청주시: 쪽지 받을 팀장을 찾지 못했습니다. 팀장에게 건 종료를 직접 요청하세요.') > 0, band);
  assert.ok(prep.noticeItems({ view: {}, finNotify: true })[0].text === '쪽지 받을 팀장을 찾지 못했습니다. 팀장에게 건 종료를 직접 요청하세요.', '상세 띠는 기관명 없이');
  assert.ok(pb.notifyBandHtml('<b>x</b>').indexOf('<b>x</b>') < 0, '기관명은 이스케이프');
});

// ── ③ 목록 화면 동작(DOM 모의) ──
const ENV = (function () {
  const L = {};
  const els = {};
  const sec = { addEventListener: function (t, f) { L[t] = f; }, setAttribute: function () {} };
  const box = { innerHTML: '', scrollLeft: 0, scrollTop: 0, querySelectorAll: function () { return []; } };
  const menu = { style: {}, innerHTML: '', listeners: {}, setAttribute: function () {}, contains: function () { return false; },
    querySelectorAll: function () { return []; }, addEventListener: function (t, f) { this.listeners[t] = f; } };
  const doc = { getElementById: function (id) { return id === 'pp-board' ? sec : id === 'pb-scroll' ? box : Object.prototype.hasOwnProperty.call(els, id) ? els[id] : null; },
    createElement: function () { return menu; }, body: { appendChild: function () {}, contains: function () { return true; } }, addEventListener: function () {} };
  return { L: L, els: els, box: box, menu: menu, doc: doc };
})();
function withBoard(fn) {
  return async function () {
    globalThis.document = ENV.doc;
    globalThis.window = { innerHeight: 800, innerWidth: 1200 };
    ENV.els['pb-note'] = { innerHTML: '', hidden: true };
    ENV.els['pb-live'] = { textContent: '' };
    ENV.els['pb-err'] = { textContent: '' };
    ENV.els['pb-legend'] = { innerHTML: '' };
    const asked = [];
    globalThis.dlg = { answer: true, confirm: function (o) { asked.push(o); return Promise.resolve(globalThis.dlg.answer); } };
    try { pb.reset(); ENV.box.innerHTML = ''; ENV.menu.style.display = 'none'; await fn(asked); }
    finally { delete globalThis.document; delete globalThis.window; delete globalThis.dlg; Object.keys(ENV.els).forEach(function (k) { delete ENV.els[k]; }); }
  };
}
function flush() { return new Promise(function (r) { setImmediate(r); }); }
function hooks() {
  const h = { calls: [], pend: [], roleLabel: '영업', openCase: function () {}, openMap: function () {} };
  h.req = function (method, url, body, ui) { h.calls.push({ method: method, url: url, body: body, ui: ui }); return new Promise(function (res, rej) { h.pend.push({ res: res, rej: rej }); }); };
  return h;
}
function data(rows) {
  return { columns: COLUMNS, groups: GROUPS, marks: MARKS.slice(0, 4), result_marks: MARKS.slice(4), today: '2026-12-13', scope: 'mine', team_resolved: true, lost_finish_cols: FIN14, rows: rows };
}
function markBtnOf(bid, cd) {
  const tr = { getAttribute: function (k) { return k === 'data-bid' ? bid : null; } };
  const td = { parentNode: tr, getAttribute: function (k) { return k === 'data-col' ? cd : null; } };
  const btn = { classList: { contains: function (c) { return c === 'pb-mk'; } }, getAttribute: function () { return null; },
    setAttribute: function () {}, contains: function () { return false; }, focus: function () {},
    getBoundingClientRect: function () { return { left: 0, top: 0, bottom: 10 }; },
    closest: function (s) { return s === 'td' ? td : s === 'button' ? btn : null; } };
  return btn;
}
async function pickMark(bid, cd, mark) {
  ENV.L.click({ target: markBtnOf(bid, cd) });
  ENV.menu.listeners.click({ target: { closest: function () { return { getAttribute: function () { return mark; } }; } } });
  await flush();
}

test('창 취소: [취소]·Esc·바깥이면 요청도 칸 변경도 없다 — 창은 제목 \'안내\'·[취소][확인], 저장 전에 뜬다', withBoard(async function (asked) {
  const h = hooks();
  pb.show(h, {});
  h.pend[0].res(data([row({ cells: { RESULT: { mark_cd: 'NONE', rev_no: 0 } } })]));
  await flush();
  globalThis.dlg.answer = false;
  await pickMark('B0', 'RESULT', 'LOST');
  assert.strictEqual(asked.length, 1, '창이 한 번 떴다');
  assert.deepStrictEqual(asked[0], { title: '안내', text: '제안 준비를 마칩니다.', go: '확인', cancel: '취소' });
  assert.strictEqual(h.calls.length, 1, '목록 GET 하나뿐 — PUT 없음');
  assert.strictEqual(ENV.els['pb-legend'].innerHTML.indexOf('탈락으로 마침'), -1, '칸·범례가 바뀌지 않았다');
}));

test('[확인]: PUT 한 번에 finish_lost 본문·X-Screen-Id prep_dashboard·X-Button-Id lost_finish, 14칸 \'-\'(범례)는 바로, 실패하면 되돌린다', withBoard(async function (asked) {
  const h = hooks();
  pb.show(h, {});
  h.pend[0].res(data([row({ cells: { RESULT: { mark_cd: 'NONE', rev_no: 3 } } })]));
  await flush();
  await pickMark('B0', 'RESULT', 'LOST');
  assert.strictEqual(asked.length, 1);
  assert.strictEqual(h.calls.length, 2);
  assert.strictEqual(h.calls[1].method, 'PUT');
  assert.strictEqual(h.calls[1].url, '/bidcases/B0/prep/board-checks/RESULT');
  assert.deepStrictEqual(h.calls[1].body, { mark_cd: 'LOST', base_rev: 3, finish_lost: true });
  assert.deepStrictEqual(h.calls[1].ui, { screen: 'prep_dashboard', button: 'lost_finish' });
  assert.ok(ENV.els['pb-legend'].innerHTML.indexOf('탈락으로 마침') > 0, '요청 중에 이미 마무리 모양(범례)');
  h.pend[1].rej({ status: 409, detail: { code: 'LOST_FINISHED' } });
  await flush();
  assert.ok(ENV.els['pb-err'].textContent.indexOf('탈락으로 제안 준비를 마쳐') > 0);
  assert.strictEqual(ENV.els['pb-legend'].innerHTML.indexOf('탈락으로 마침'), -1, '실패하면 마무리 모양이 되돌아간다');
}));

test('옛 탈락 건: 마무리 전 줄에서 \'탈락\'을 다시 고르면(같은 값) 창이 뜨고 [확인] 뒤 현재 base_rev로 finish_lost를 보낸다 / 이미 마무리된 줄은 창도 요청도 없다', withBoard(async function (asked) {
  const h = hooks();
  pb.show(h, {});
  h.pend[0].res(data([row({ cells: { RESULT: { mark_cd: 'LOST', rev_no: 2 } } }), row({ bid_case_id: 'B1', institution_name: '진주시', lost_finished: true, cells: { RESULT: { mark_cd: 'LOST', rev_no: 5 } } })]));
  await flush();
  await pickMark('B0', 'RESULT', 'LOST');
  assert.strictEqual(asked.length, 1, '같은 값인데도 창');
  assert.deepStrictEqual(h.calls[1].body, { mark_cd: 'LOST', base_rev: 2, finish_lost: true });
  await pickMark('B1', 'RESULT', 'LOST');
  assert.strictEqual(asked.length, 1, '마무리된 줄은 창 없음');
  assert.strictEqual(h.calls.length, 2, '마무리된 줄은 요청 없음');
}));

test('결과를 다른 값으로 바꿀 때 추가 창 없음: 마무리된 줄에서 \'선정\' → 일반 PUT(finish_lost 없음, dash_check)', withBoard(async function (asked) {
  const h = hooks();
  pb.show(h, {});
  h.pend[0].res(data([row({ lost_finished: true, cells: { RESULT: { mark_cd: 'LOST', rev_no: 5 } } })]));
  await flush();
  await pickMark('B0', 'RESULT', 'WON');
  assert.strictEqual(asked.length, 0);
  assert.deepStrictEqual(h.calls[1].body, { mark_cd: 'WON', base_rev: 5 });
  assert.strictEqual(h.calls[1].ui.button, 'dash_check');
}));

test('성공 응답: notified_count>0이면 낭독에 쪽지 문장·띠 없음, notify_unresolved면 경고 띠(#pb-note)가 뜨고 다음 저장 시작에 사라진다', withBoard(async function () {
  const h = hooks();
  pb.show(h, {});
  h.pend[0].res(data([row({ cells: { RESULT: { mark_cd: 'NONE', rev_no: 0 } } })]));
  await flush();
  const note = ENV.els['pb-note'], live = ENV.els['pb-live'];
  await pickMark('B0', 'RESULT', 'LOST');
  h.pend[1].res({ saved: true, cell: { mark_cd: 'LOST', rev_no: 1 }, lost_finished: true, notified_count: 1, notify_unresolved: false });
  await flush();
  assert.strictEqual(live.textContent, '결과발표를 탈락으로 저장하고 제안 준비를 마쳤습니다. 팀장에게 쪽지를 보냈습니다.');
  assert.strictEqual(note.hidden, true);
  // 같은 줄에서 마무리를 풀고 다시 마무리(쪽지 받을 팀장 없음)
  await pickMark('B0', 'RESULT', 'WON');
  h.pend[2].res({ saved: true, cell: { mark_cd: 'WON', rev_no: 2 }, lost_finished: false });
  await flush();
  await pickMark('B0', 'RESULT', 'LOST');
  h.pend[3].res({ saved: true, cell: { mark_cd: 'LOST', rev_no: 3 }, lost_finished: true, notified_count: 0, notify_unresolved: true });
  await flush();
  assert.strictEqual(live.textContent, '결과발표를 탈락으로 저장하고 제안 준비를 마쳤습니다.', '쪽지 문장은 없다 — 띠가 나머지를 말한다');
  assert.strictEqual(note.hidden, false);
  assert.ok(note.innerHTML.indexOf('gd-band is-warn') > 0 && note.innerHTML.indexOf('role="status"') > 0 && note.innerHTML.indexOf('<b>팀장에게 알리지 못함</b>') > 0, note.innerHTML);
  assert.ok(note.innerHTML.indexOf('청주시: 쪽지 받을 팀장을 찾지 못했습니다. 팀장에게 건 종료를 직접 요청하세요.') > 0, note.innerHTML);
  await pickMark('B0', 'RESULT', 'WON');   // 다음 칸 저장이 시작되면 띠가 사라진다
  assert.strictEqual(note.hidden, true);
  assert.strictEqual(note.innerHTML, '');
}));

test('마무리된 표 그리기: lost_finish_cols 칸은 is-fin(단추 없음), 줄에 lost_finished가 없으면 기존 그대로, 범례에 항목', withBoard(async function () {
  const h = hooks();
  pb.show(h, {});
  h.pend[0].res(data([FIN_ROW, row({ bid_case_id: 'B1', institution_name: '진주시', cells: { ATM: { mark_cd: 'DONE', rev_no: 1 } } })]));
  await flush();
  const html = ENV.box.innerHTML;
  const first = html.slice(html.indexOf('<tr data-bid="B0"'), html.indexOf('<tr data-bid="B1"'));
  const second = html.slice(html.indexOf('<tr data-bid="B1"'));
  assert.strictEqual((first.match(/is-fin/g) || []).length, 5, '이 표의 칸 중 lost_finish_cols에 든 5칸(우선협상·협약서·감사·감시·ATM·협약식)');
  assert.ok(first.indexOf('aria-label="청주시 협약식: 탈락으로 마침"') > 0, first);
  assert.ok(second.indexOf('is-fin') < 0 && second.indexOf('data-mk="DONE"') > 0);
  assert.ok(ENV.els['pb-legend'].innerHTML.indexOf('탈락으로 마침') > 0);
}));

// ── ④ 상세(preptask) ──
const FINISHED_ON = new Date().getFullYear() + '-12-13';
function detailView(over) {
  return Object.assign({ bid_case_id: 'B0', institution_name: '청주시', state_cd: 'IN_PROGRESS', state_name: '', tasks: [], assignees: [{ emp_no: '1', name: '1대리' }],
    viewer: { is_assignee: true, is_head: false }, lost_finish_cols: FIN14,
    lost_finish: { finished: true, finished_on: FINISHED_ON, by_name: '김영업', can_finish: false } }, over || {});
}
function model(v, id, extra) {
  return Object.assign({ view: v, history: [], attach: null, role: '영업팀', meEmp: '1', row: FIN_ROW, marks: MARKS, rowState: 'none',
    idx: pt.STEPS.map(function (s) { return s.id; }).indexOf(id), markBusy: {} }, extra || {});
}

test('상세 단계 상태: 마무리면 우선협상·협약서·사후 관리·협약식은 \'-\' 탈락으로 마침(숫자 없음, 끝남), 결과발표·이사회는 그대로, 마무리 전이면 기존', function () {
  const v = detailView();
  ['PRIORITY_NEGO', 'AGREE_LEGAL', 'AFTER_CARE', 'CEREMONY'].forEach(function (id) {
    const s = pt.STEPS.filter(function (x) { return x.id === id; })[0];
    const st = pt.stepState(s, v, FIN_ROW, MARKS);
    assert.deepStrictEqual([st.glyph, st.text, st.cnt, st.closed], ['na', '탈락으로 마침', '', true], id);
  });
  const stepsM = pt.stepsModel(v, FIN_ROW, MARKS, pt.STEPS.map(function (s) { return s.id; }).indexOf('CEREMONY'));
  assert.ok(stepsM.filter(function (x) { return x.id === 'AFTER_CARE'; })[0].sr === '탈락으로 마침');
  const result = pt.stepState(pt.STEPS.filter(function (x) { return x.id === 'RESULT'; })[0], v, FIN_ROW, MARKS);
  assert.strictEqual(result.text, '탈락', '결과발표는 그대로');
  const open = detailView({ lost_finish: { finished: false, can_finish: true } });
  const ceremony = pt.STEPS.filter(function (x) { return x.id === 'CEREMONY'; })[0];
  assert.notStrictEqual(pt.stepState(ceremony, open, FIN_ROW, MARKS).text, '탈락으로 마침');
});

test('상세 본문: 마무리 단계는 단추 없이 \'-\' 탈락으로 마침(마지막 체크 줄 없음, 설명 문장 없음), 협약 체결 품의 요약도 같은 말, 결과발표 마지막 줄은 제안 준비 마침', function () {
  const v = detailView();
  const nego = pt.bodyHtml(model(v, 'PRIORITY_NEGO'));
  assert.ok(nego.indexOf('<span class="ts-cell"><svg class="pb-g na"') > 0 && nego.indexOf('<span>탈락으로 마침</span>') > 0, nego);
  assert.ok(nego.indexOf('data-act="mark"') < 0 && nego.indexOf('마지막 체크') < 0 && nego.indexOf('비대상으로 표시됨') < 0, nego);
  const agree = pt.bodyHtml(model(v, 'AGREE_LEGAL'));
  assert.ok(agree.indexOf('data-act="mark"') < 0 && agree.indexOf('완료 0/6') < 0 && agree.indexOf('탈락으로 마침') > 0, agree);
  const after = pt.bodyHtml(model(v, 'AFTER_CARE'));
  assert.ok(after.indexOf('data-act="mark"') < 0 && after.indexOf('탈락으로 마침') > 0, after);
  const res = pt.bodyHtml(model(v, 'RESULT'));
  assert.ok(res.indexOf('data-act="mark"') > 0, '결과발표는 계속 단추');
  assert.ok(res.indexOf('<span class="ts-last">제안 준비 마침 · 12-13 김영업</span>') > 0, res);
  assert.strictEqual(pt.finLastLine(detailView({ lost_finish: { finished: true, finished_on: '2020-01-02', by_name: '' } })), '제안 준비 마침 · 20년 01-02');
  assert.strictEqual(pt.finLastLine(detailView({ lost_finish: { finished: true, finished_on: FINISHED_ON } })), '제안 준비 마침 · 12-13');
  // 마무리 전에는 기존 단추
  const open = pt.bodyHtml(model(detailView({ lost_finish: { finished: false, can_finish: true } }), 'PRIORITY_NEGO'));
  assert.ok(open.indexOf('data-act="mark"') > 0 && open.indexOf('탈락으로 마침') < 0);
});

test('상세 띠: finNotify면 맨 앞에 경고 띠(status), 아니면 없음 · 상세 배선은 prep.js가 같은 창·본문·커서 되돌림을 쓴다', function () {
  const items = prep.noticeItems({ view: { state_cd: 'IN_PROGRESS', viewer: { is_assignee: true } }, finNotify: true });
  assert.strictEqual(items[0].key, 'notify');
  assert.deepStrictEqual([items[0].head, items[0].tone, items[0].role], ['팀장에게 알리지 못함', 'warn', 'status']);
  const html = prep.caseNoticeHtml({ view: { state_cd: 'IN_PROGRESS', viewer: { is_assignee: true } }, finNotify: true });
  assert.ok(html.indexOf('class="gd-band is-warn"') > 0 && html.indexOf('role="status"') > 0 && html.indexOf('팀장에게 알리지 못함') > 0, html);
  assert.ok(prep.noticeItems({ view: { state_cd: 'IN_PROGRESS', viewer: { is_assignee: true } } }).every(function (x) { return x.key !== 'notify'; }));
  const a = PREP_SRC.indexOf('function onMark(cd, mark, via) {');
  const b = PREP_SRC.indexOf('제안서 작성 1단계 \'제안서 작성기한\' — GET');
  assert.ok(a > 0 && b > a);
  const f = PREP_SRC.slice(a, b);
  assert.ok(/lf\.finished !== true/.test(f) && /pbd\.askFinish\(\)/.test(f), '같은 값 검사보다 앞의 확인 창');
  assert.ok(f.indexOf('pbd.askFinish()') < f.indexOf('.mark === mark) return;'), '창이 같은 값 검사보다 먼저');
  assert.ok(/prep\.leadLockReason\(c\.v\) !== 'REOPEN_PENDING'/.test(f), '확정 취소 대기면 기존 막힘 흐름');
  assert.ok(/S\.refocus = '\[data-act="mark"\]\[data-col="RESULT"\]\[data-mk="' \+ mark \+ '"\]'/.test(f), '확인 뒤 커서를 그 단추로');
  assert.ok(/res\.notify_unresolved === true\) S\.finNotify = id/.test(f));
  assert.ok(/function clearNotices\(\) \{[^}]*S\.finNotify = ''/.test(PREP_SRC), '다음 저장·건을 떠나면 띠가 사라진다');
});

// ── ⑤ CSS·마크업·소스 규칙 ──
test('index.html: #pb-note 자리와 마무리 칸·범례 규칙(새 색 없음), 본문 안내 문장 없음', function () {
  assert.ok(/<div id="pb-err" class="ap-err" role="alert"><\/div>\s*<div id="pb-note" hidden><\/div>/.test(HTML));
  assert.ok(/#pp-board \.pb-t td\.is-fin \{ background:var\(--pb-wash\); \}/.test(HTML));
  assert.ok(/#pp-board \.pb-t tr\.is-ended td\.is-fin \{ background:var\(--pb-ended\); \}/.test(HTML));
  assert.ok(/#pp-board #pb-legend \.sw\.s-f \{ background:var\(--pb-wash\); \}/.test(HTML));
  assert.ok(/#pp-board #pb-note:empty, #pp-board #pb-note\[hidden\] \{ display:none; \}/.test(HTML));
  const css = HTML.slice(HTML.indexOf('#pp-board #pb-note { margin:0; }'), HTML.indexOf('#pp-board #pb-legend .sw.s-f'));
  assert.ok(css.indexOf('#') === css.indexOf('#pp-board') && !/#[0-9a-fA-F]{3,8}\b(?!\w)/.test(css.replace(/#pp-board|#pb-note/g, '')), '새 hex 없음');
  assert.ok(PB_SRC.indexOf('confirm(') < 0 && PREP_SRC.indexOf('askFinish') > 0, '확인 창은 공통 dlg로(confirm 호출 표기 없음)');
});
