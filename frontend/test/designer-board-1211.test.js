const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const dg = require('../js/designer.js');
const DG = fs.readFileSync(path.join(__dirname, '..', 'js', 'designer.js'), 'utf8');
const TODAY = new Date('2027-03-06T00:00:00');

function item(over) {
  return Object.assign({
    task_id: 't-s', bid_case_id: 'b1', institution_id: 'i1', institution_name: '다라시', stage: 6,
    bid_date: '2027-03-09', schedule_confidence: '확정', is_mine: true,
    depts: [
      { team: '영업', task_id: 't-s', status: '작성중', stage_cd: 'WORKING', mine_part: true, people: [{ name: '정영업', me: true }] },
      { team: '전산', task_id: null, status: '2차완료', stage_cd: 'APPROVED', mine_part: false, people: [{ name: '홍길동', me: false }] },
      { team: '디자이너', task_id: null, status: '대기', stage_cd: 'REQUESTED', mine_part: false, people: [] },
    ],
    my_approval: { kind: 'APPROVAL', state: 'REJECTED', by_name: '한팀장', by_role: null, at: null },
    final_submit: { kind: 'FINAL_SUBMIT', state: 'NONE', by_name: null, by_role: null, at: null },
    turn: 'MINE', wait_on: null, todo: 'FIX',
  }, over || {});
}
const PAYLOAD = { scope: 'mine', team: '영업', counts: { mine: 1, team: 9 }, items: [item()] };

test('boardUrl: scope 는 mine|team 둘뿐(그 밖은 mine)', function () {
  assert.strictEqual(dg.boardUrl('team'), '/tasks/board?scope=team');
  assert.strictEqual(dg.boardUrl('mine'), '/tasks/board?scope=mine');
  assert.strictEqual(dg.boardUrl('x&y'), '/tasks/board?scope=mine');
  assert.strictEqual(dg.boardUrl(undefined), '/tasks/board?scope=mine');
});

test('boardTasks: 내 파트 칸의 상태·팀을 옛 목록 모양으로(자세히·제출 가드용)', function () {
  const t = dg.boardTasks(PAYLOAD)[0];
  assert.deepStrictEqual([t.task_id, t.team, t.status, t.institution_name, t.is_mine], ['t-s', '영업', '작성중', '다라시', true]);
  assert.deepStrictEqual(dg.boardTasks(null), []);
  assert.strictEqual(dg.boardTasks({ team: '영업', items: [{ task_id: 'x', depts: [] }] })[0].status, null);
});

test('12-12 읽기 전용 작업함: bid_case_id 를 넘기고, read_only 면 내 업무 단추가 없고, 영업부장·임원만 열람 역할', function () {
  assert.strictEqual(dg.boardTasks(PAYLOAD)[0].bid_case_id, 'b1');
  const ro = dg.boardHtml(Object.assign({}, PAYLOAD, { read_only: true }), 'team', TODAY, null);
  // 12-12 design 6-3: 범위가 하나뿐이면 단추 묶음 대신 글 한 줄
  assert.ok(ro.indexOf('data-scope=') < 0 && ro.indexOf('tb-seg') < 0);
  assert.ok(ro.indexOf('<p class="tb-scopeline">보는 범위: 볼 수 있는 부서 전체 · 읽기 전용</p>') > 0);
  assert.ok(dg.boardHtml(Object.assign({}, PAYLOAD, { read_only: true }), 'mine', TODAY, null).indexOf('data-scope=') < 0);
  const rw = dg.boardHtml(PAYLOAD, 'mine', TODAY, null);
  assert.ok(rw.indexOf('data-scope="mine"') > 0 && rw.indexOf('data-scope="team"') > 0);
  assert.strictEqual(dg.isViewerRole('임원'), true);
  assert.strictEqual(dg.isViewerRole('영업부장'), true);
  assert.strictEqual(dg.isViewerRole('영업팀'), false);
  assert.strictEqual(dg.isViewerRole('전산팀'), false);
  assert.ok(DG.indexOf('openCaseDirect(bid)') > 0);
  assert.ok(fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8').indexOf('id="dg-open-case"') > 0);
});

test('12-12 읽기 전용 건 자세히: 안내 한 줄·잠금 배너 우선, 쓰기 경로(삭제·다시 점검·체크칸) 숨김, 기관 상세 보기는 보통 단추', function () {
  const html = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.strictEqual(dg.READONLY_NOTE, '읽기 전용 — 업로드·제출은 담당자가 합니다');
  assert.match(html, /<div id="dg-ro-note" class="gd-band" role="note" hidden><\/div>/);
  assert.match(html, /<button type="button" id="dg-open-case" hidden>기관 상세 보기<\/button>/);   // link-btn 아님
  assert.match(html, /\.dg-open-row \{ margin:6px 0 10px; \}/);
  assert.strictEqual(dg.OPEN_CASE_FAIL, '이 건의 기관 상세를 열 권한이 없습니다.');
  assert.match(DG, /ro\.hidden = !\(readOnly && !\(locked && !loading\)\)/);   // 잠금 배너와 겹치면 배너만
  assert.match(DG, /locked: doccheck\.isLocked\(task\), readOnly: readOnly/);
  assert.match(DG, /if \(!v\.readOnly && doccheck\.canRecheck\(d\)\)/);           // 펼침 칸 [다시 점검]
  assert.match(DG, /if \(b\.retry && !v\.readOnly\)/);                               // 줄 [다시 점검]
  assert.match(DG, /const can = !v\.locked && !v\.readOnly && doccheck\.canAck\(d\)/);   // 의도한 언급 체크칸
  const had = global.document;
  global.document = { createElement: function () { return { dataset: {}, children: [], setAttribute: function () {}, appendChild: function (n) { this.children.push(n); } }; } };
  try {
    function rmCount(view) {
      const rows = [];
      dg.renderFiles({ appendChild: function (n) { rows.push(n); } }, [{ name: 'a.pptx', size: 10, uploaded_at: '2026-12-12T00:00:00' }], view, '');
      return rows.filter(function (r) { return r.className === 'dg-file'; })[0].children.filter(function (c) { return c.className === 'dg-rm'; }).length;
    }
    assert.strictEqual(rmCount({ readOnly: true }), 0);
    assert.strictEqual(rmCount({ locked: false }), 1);
    assert.strictEqual(rmCount({ noRemove: true }), 0);
  } finally { global.document = had; }
});

test('12-12 계정이 바뀌면 작업함의 범위·읽기 전용·고른 건을 비운다(qa F7)', function () {
  assert.match(DG, /designer\.onProfileChange = function/);
  assert.match(DG, /scope = 'mine'; readOnly = false; board = null; tasks = \[\]; selectedId = null;/);
  assert.match(DG, /resetForAccount\(\);/);
  assert.match(fs.readFileSync(path.join(__dirname, '..', 'js', 'app.js'), 'utf8'), /root\.designer\.onProfileChange\(\)/);
});

test('stageChip: 단계 코드별 칩, 작업 없음은 글자만, 모르는 상태는 원문', function () {
  assert.deepStrictEqual(dg.stageChip({ stage_cd: 'REQUESTED' }).text, '요청받음');
  assert.strictEqual(dg.stageChip({ stage_cd: 'WORKING' }).text, '작업 중');
  assert.strictEqual(dg.stageChip({ stage_cd: 'SUBMITTED' }).text, '제출됨');
  assert.strictEqual(dg.stageChip({ stage_cd: 'APPROVED' }).text, '승인완료');
  assert.strictEqual(dg.stageChip({ stage_cd: 'NONE' }).cls, 'none');
  assert.strictEqual(dg.stageChip(null).text, '작업 없음');
  assert.strictEqual(dg.stageChip({ stage_cd: 'UNKNOWN', status: '뭔가' }).text, '뭔가');
  assert.strictEqual(dg.stageChip({ stage_cd: 'constructor' }).text, '상태 미상');
});

test('approvalLine: 내 결재·확인 요청·최종 제출 문구, 모르는 값은 요청 전', function () {
  assert.deepStrictEqual(
    [dg.approvalLine({ kind: 'APPROVAL', state: 'REJECTED', by_name: '한팀장' }).label, dg.approvalLine({ kind: 'APPROVAL', state: 'REJECTED', by_name: '한팀장' }).text],
    ['내 결재', '반려']);
  assert.strictEqual(dg.approvalLine({ kind: 'DESIGN_CHECK', state: 'REJECTED' }).text, '다시 수정');
  assert.strictEqual(dg.approvalLine({ kind: 'DESIGN_CHECK', state: 'PENDING' }).text, '확인 중');
  assert.strictEqual(dg.approvalLine({ kind: 'DESIGN_CHECK', state: 'APPROVED' }).text, '확인함');
  assert.strictEqual(dg.approvalLine({ kind: 'APPROVAL', state: 'PENDING', by_role: '영업팀장' }).who, '영업팀장');
  assert.strictEqual(dg.approvalLine({ kind: 'FINAL_SUBMIT', state: 'NONE' }).text, '요청 전');
  assert.strictEqual(dg.approvalLine({ kind: 'APPROVAL', state: 'constructor' }).text, '요청 전');
  assert.strictEqual(dg.approvalLine(null).text, '요청 전');
});

test('turnLine: 내 차례는 turn=MINE 이고 내 업무일 때만', function () {
  assert.deepStrictEqual(dg.turnLine(item(), '영업'), { mine: true, head: '내 차례', note: '반려 사유를 보고 고쳐 다시 제출' });
  const other = dg.turnLine(item({ is_mine: false, todo: 'WRITE' }), '영업');
  assert.deepStrictEqual([other.mine, other.head, other.note], [false, '담당자 차례', '작성해서 제출']);
  assert.strictEqual(dg.turnLine(item({ todo: 'FIX' }), '디자이너').note, '다시 수정 의견을 보고 확정본 다시 업로드');
});

test('turnLine: 기다리는 중·끝남', function () {
  const w = dg.turnLine(item({ turn: 'WAITING', wait_on: 'MY_APPROVAL', todo: null, my_approval: { kind: 'APPROVAL', state: 'PENDING', by_name: '한팀장' } }), '영업');
  assert.deepStrictEqual([w.mine, w.head, w.note], [false, '기다리는 중', '한팀장 결재 대기']);
  assert.strictEqual(dg.turnLine(item({ turn: 'WAITING', wait_on: 'MY_APPROVAL', my_approval: { kind: 'DESIGN_CHECK', state: 'PENDING', by_role: '영업팀장' } }), '디자이너').note, '영업팀장 확인 대기');
  assert.strictEqual(dg.turnLine(item({ turn: 'WAITING', wait_on: 'FINAL_SUBMIT', final_submit: { kind: 'FINAL_SUBMIT', state: 'PENDING', by_name: '한팀장' } }), '영업').note, '최종 제출 결재 (한팀장)');
  assert.strictEqual(dg.turnLine(item({ turn: 'WAITING', wait_on: 'SALES_APPROVAL' }), '디자이너').note, '영업부서 승인을 기다림');
  assert.strictEqual(dg.turnLine(item({ turn: 'DONE' }), '영업').head, '끝남');
  assert.strictEqual(dg.turnLine(item({ turn: '???', wait_on: 'constructor' }), '영업').head, '기다리는 중');
});

test('boardHtml: 열 7개, 열기 열·내 상태 필터 없음, 범위 토글과 건수', function () {
  const h = dg.boardHtml(PAYLOAD, 'mine', TODAY, null);
  assert.strictEqual((h.match(/<th scope="col"/g) || []).length, 7);
  assert.doesNotMatch(h, /열기|내 상태/);
  assert.match(h, /data-scope="mine" aria-pressed="true">내 업무<span class="tb-n">1<\/span>/);
  assert.match(h, /data-scope="team" aria-pressed="false">우리 팀 업무<span class="tb-n">9<\/span>/);
  assert.match(dg.boardHtml(PAYLOAD, 'team', TODAY, null), /data-scope="team" aria-pressed="true"/);
});

test('시연 범위 안내는 서버가 허용한 우리 팀 목록에서만 보인다', function () {
  const payload = Object.assign({}, PAYLOAD, { demo_scope: true });
  assert.match(dg.boardHtml(payload, 'team', TODAY, null), /시연 범위: 내 제안 준비 현황의 공공기관팀 건/);
  assert.doesNotMatch(dg.boardHtml(payload, 'mine', TODAY, null), /시연 범위:/);
  assert.doesNotMatch(dg.boardHtml(PAYLOAD, 'team', TODAY, null), /시연 범위:/);
  assert.doesNotMatch(dg.boardHtml(Object.assign({}, PAYLOAD, { demo_scope: 'true' }), 'team', TODAY, null), /시연 범위:/);
});

test('boardHtml: 내 파트 열, 담당 이름(나·담당 없음), 마감, 결재 두 줄, 작업 상태 설명', function () {
  const h = dg.boardHtml(PAYLOAD, 'mine', TODAY, null);
  assert.match(h, /<th scope="col" class="me">영업부서<span class="tb-me-tag">내 파트<\/span><\/th>/);
  assert.match(h, /<td class="me"><span class="tb-dc">[\s\S]*?정영업<span class="sr-only"> \(나\)<\/span>/);
  assert.match(h, /<span class="tb-pn vac">담당 없음<\/span>/);
  assert.match(h, /<span class="tb-due">[\s\S]*?D-3/);
  assert.match(h, /<dt>내 결재<\/dt><dd><span class="tb-chip rej">[\s\S]*?반려<\/span><span class="tb-who">한팀장/);
  assert.match(h, /<dt>최종 제출<\/dt><dd><span class="tb-none">요청 전<\/span>/);
  assert.match(h, /<span class="tb-turn mine">내 차례<\/span><span class="tb-desc">반려 사유를 보고 고쳐 다시 제출<\/span>/);
});

test('boardHtml: 줄은 task_id 로 열리고(버튼 + 줄), 고른 줄은 on·aria-current', function () {
  const h = dg.boardHtml(PAYLOAD, 'mine', TODAY, null);
  assert.match(h, /<tr class="tb-row" data-id="t-s"><th scope="row"><button type="button" class="tb-open" data-id="t-s">다라시<\/button>/);
  const on = dg.boardHtml(PAYLOAD, 'mine', TODAY, 't-s');
  assert.match(on, /<tr class="tb-row on" data-id="t-s">/);
  assert.match(on, /class="tb-open" data-id="t-s" aria-current="true"/);
});

test('boardHtml: 사용자 글은 이스케이프', function () {
  const bad = item({ institution_name: '<img src=x onerror=1>', task_id: 'a"b',
    depts: [{ team: '영업', status: '작성중', stage_cd: 'WORKING', mine_part: true, people: [{ name: '<b>x</b>', me: false }] }],
    my_approval: { kind: 'APPROVAL', state: 'PENDING', by_name: '<i>y</i>' } });
  const h = dg.boardHtml({ team: '영업', counts: { mine: 1, team: 1 }, items: [bad] }, 'mine', TODAY, null);
  assert.doesNotMatch(h, /<img|<b>x|<i>y/);
  assert.match(h, /&lt;img/);
  assert.match(h, /data-id="a&quot;b"/);
});

test('boardHtml: 비면 머리줄과 빈 행 1줄(colspan 7, 문구) + 안내, 범위별 문구', function () {
  const h = dg.boardHtml({ team: '영업', counts: { mine: 0, team: 0 }, items: [] }, 'mine', TODAY, null);
  assert.strictEqual((h.match(/<th scope="col"/g) || []).length, 7);
  const row = h.slice(h.indexOf('<tr class="tb-empty">'), h.indexOf('</tr>', h.indexOf('<tr class="tb-empty">')));
  assert.strictEqual((row.match(/<td/g) || []).length, 1);
  assert.ok(row.indexOf('<td colspan="7">') >= 0 && row.indexOf('배정받은 작업이 없습니다.') > 0 && row.indexOf('—') < 0);
  assert.ok(h.indexOf('tb-note') < 0);
  assert.match(dg.boardHtml({ team: '영업', counts: {}, items: [] }, 'team', TODAY, null), /우리 팀에 배정된 작업이 없습니다\./);
  assert.match(dg.boardHtml({ team: null, counts: {}, items: [] }, 'mine', TODAY, null), /이 계정에는 맡는 작업이 없습니다\./);
  assert.doesNotThrow(function () { dg.boardHtml(null, 'mine', TODAY, null); });
});

test('boardHtml 빈 상태: 표 아래 문장(tb-note)은 없다 — 빈 줄 문구 한 번만(디자이너 12-14 P2)', function () {
  const h = dg.boardHtml({ team: '영업', counts: { mine: 0, team: 0 }, items: [] }, 'mine', TODAY, null);
  assert.ok(h.indexOf('tb-note') < 0 && h.indexOf('gd-foot') < 0);
  assert.strictEqual((h.match(/배정받은/g) || []).length, 1);
  const ro = dg.boardHtml({ team: '영업', counts: {}, items: [], read_only: true }, 'team', TODAY, null);
  assert.ok(ro.indexOf('보이는 범위에 작업이 없습니다.') > 0 && ro.indexOf('tb-note') < 0);
});

test('renderBoard: 컨테이너에 표를 넣는다', function () {
  const box = {};
  dg.renderBoard(box, PAYLOAD, 'mine', TODAY, null);
  assert.match(box.innerHTML, /<table class="tb">/);
});

test('배선(정적): /tasks/board 로 바뀌고 옛 /tasks?team= 호출은 없다', function () {
  assert.doesNotMatch(DG, /\/tasks\?team=/);
  assert.match(DG, /skel\.get\(designer\.boardUrl\(asked\)\)/);
  assert.match(DG, /if \(asked !== scope\) return;/);
  assert.doesNotMatch(DG, /dg-item|renderList/);
});
