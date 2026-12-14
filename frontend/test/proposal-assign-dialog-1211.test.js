'use strict';
// 작성 담당자 배정 — 좌우 두 목록 창(사용자 12-11, 시안 2026-12-11_작성담당자배정_검색_시안B2).
// 12-11 최신 결정: 같은 업무의 다른 사람은 몇 명이든 허용, 같은 사람을 또 넣으려 할 때만 '이미 추가되었습니다.'(붉은 글씨).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pa = require('../js/proposalaccess.js');

const ROOT = path.join(__dirname, '..');
function src(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n'); }
const PREP_SRC = src('js/prep.js');
const HTML = src('index.html');

function cand(emp, name, kind, dept, org, lead, resolved) {
  return { emp_no: emp, name: name, kind_cd: kind, dept_cd: dept ? 'D' + dept : '', dept_name: dept, org_label: org, approver_name: lead, approver_resolved: resolved !== false };
}
const ASG = {
  assignees: [{ emp_no: 'E1', name: '김전산', org_label: '전산부 IT기획팀', kind_cd: 'IT' }],
  pending: [{ req_id: 'R5', subject_name: '박정보', kind_cd: 'IT', approver_name: '오부장' }],
  candidates: [cand('E1', '김전산', 'IT', '전산부', '전산부 IT기획팀', '박정보'), cand('E2', '박정보', 'IT', '전산부', '전산부 IT기획팀', '오부장'),
    cand('E3', '이디자', 'DS', '마케팅부', '마케팅부 디자인팀', '한결재'), cand('E4', '최무결', 'DS', '마케팅부', '마케팅부 디자인팀', '', false),
    cand('E5', '정신규', 'IT', '전산부', '전산부 IT개발팀', '오부장'), cand('E7', '박신규', 'IT', '전산부', '전산부 IT개발팀', '오부장'),
    cand('E6', '한디자', 'DS', '', '', '한결재')],
  can_request: true, approval_skip_available: false, max_assignees: 10 };
function dd(o) { return pa.parseAssignees(Object.assign({}, ASG, o || {})); }
function add(o) { return Object.assign(pa.newAdd(), o || {}); }
function ids(rows) { return rows.map(function (r) { return r.c.emp_no; }); }

test('후보 응답의 부서(dept_cd·dept_name)를 읽고, 없으면 빈 값', function () {
  const d = dd();
  assert.strictEqual(d.candidates[2].dept_name, '마케팅부');
  assert.strictEqual(d.candidates[2].dept_cd, 'D마케팅부');
  assert.strictEqual(pa.parseAssignees({ assignees: [], candidates: [{ emp_no: 'X', name: 'x' }] }).candidates[0].dept_name, '');
});

test('왼쪽 목록: 배정된 사람만 빠지고 오른쪽 명단에 있는 사람은 남는다(added), 부서·이름으로만 거른다(대기·승인자 없음은 꺼진 줄)', function () {
  const d = dd();
  assert.deepStrictEqual(ids(pa.leftRows(d, add())), ['E2', 'E3', 'E4', 'E5', 'E7', 'E6']);   // E1 배정됨 제외
  assert.strictEqual(pa.leftRows(d, add())[0].off, 'wait');
  assert.strictEqual(pa.leftRows(d, add())[2].off, 'nolead');
  assert.deepStrictEqual(ids(pa.leftRows(d, add({ dept: '마케팅부' }))), ['E3', 'E4']);
  assert.deepStrictEqual(ids(pa.leftRows(d, add({ dept: pa.DEPT_NONE }))), ['E6'], '소속 정보 없음');
  assert.deepStrictEqual(ids(pa.leftRows(d, add({ q: ' 신규 ' }))), ['E5', 'E7']);
  assert.deepStrictEqual(ids(pa.leftRows(d, add({ q: '신규', dept: '마케팅부' }))), []);
  const rows = pa.leftRows(d, add({ right: ['E5'] }));
  assert.deepStrictEqual(ids(rows), ['E2', 'E3', 'E4', 'E5', 'E7', 'E6'], '오른쪽으로 옮긴 사람도 왼쪽에 남는다');
  assert.deepStrictEqual(rows.map(function (r) { return r.added; }), [false, false, false, true, false, false]);
  assert.deepStrictEqual(pa.deptList(d), { names: ['마케팅부', '전산부'], none: true });
});

test('[추가]·[제외]: 체크한 새 사람만 화면 순서로 오른쪽 맨 아래에, 체크는 풀린다. 같은 업무 인원은 막지 않는다', function () {
  const d = dd();
  const a = add({ lsel: ['E7', 'E5', 'E2', 'E4'] });   // E2(대기)·E4(승인자 없음)는 꺼진 줄이라 옮겨지지 않는다
  assert.deepStrictEqual(pa.pickedLeft(d, a), ['E5', 'E7']);
  assert.strictEqual(pa.moveRight(d, a), 2);
  assert.deepStrictEqual(a.right, ['E5', 'E7'], '같은 업무(전산) 2명도 그대로');
  assert.deepStrictEqual(a.lsel, []);
  assert.strictEqual(a.err, '');
  assert.deepStrictEqual(ids(pa.rightRows(d, a)), ['E5', 'E7']);
  a.rsel = ['E5'];
  pa.moveLeft(a);
  assert.deepStrictEqual(a.right, ['E7']);
  assert.deepStrictEqual(a.rsel, []);
  assert.ok(pa.leftRows(d, a).some(function (r) { return r.c.emp_no === 'E5' && !r.added; }), '제외하면 왼쪽 줄의 추가됨 표시가 사라진다');
});

test('같은 사람을 또 넣으려 하면 옮기지 않고 \'이미 추가되었습니다.\', 새 사람은 함께 옮긴다', function () {
  const d = dd();
  const a1 = add({ right: ['E5'], lsel: ['E5'] });
  assert.strictEqual(pa.moveRight(d, a1), 0);
  assert.deepStrictEqual(a1.right, ['E5'], '중복으로 늘지 않는다');
  assert.strictEqual(a1.err, '이미 추가되었습니다.');
  assert.deepStrictEqual(a1.lsel, []);
  const a2 = add({ right: ['E5'], lsel: ['E5', 'E7'] });
  assert.strictEqual(pa.moveRight(d, a2), 1);
  assert.deepStrictEqual(a2.right, ['E5', 'E7'], '새 사람은 함께 옮긴다');
  assert.strictEqual(a2.err, '이미 추가되었습니다.');
  const a3 = add({ right: ['E5'], lsel: ['E7'] });
  pa.moveRight(d, a3);
  assert.strictEqual(a3.err, '', '새 사람만이면 오류 없음');
});

test('한 건 상한(max − 배정 − 오른쪽)을 넘는 만큼은 옮기지 않고 안내를 남긴다', function () {
  const d = dd({ max_assignees: 3 });   // 배정 1명 → 더 고를 수 있는 사람 2명
  const a = add({ lsel: ['E3', 'E5', 'E7'] });
  assert.strictEqual(pa.moveRight(d, a), 2);
  assert.deepStrictEqual(a.right, ['E3', 'E5']);
  assert.strictEqual(a.err, '한 건에 3명까지 고를 수 있습니다.');
});

test('창 마크업: 제목·두 칸·단추 이름, 겹침 경고 없음, 작성 담당자라는 말 없음, 오류 줄은 붉은 글씨', function () {
  const d = dd();
  const h = pa.addDialogHtml(d, add({ right: ['E5', 'E7'] }));
  assert.ok(h.indexOf('role="dialog"') > 0 && h.indexOf('aria-modal="true"') > 0 && h.indexOf('>담당자 추가</h3>') > 0);
  assert.ok(h.indexOf('검색 결과') > 0 && h.indexOf('배정 요청 명단') > 0 && h.indexOf('aria-label="담당자 찾기"') > 0);
  assert.ok(/<option value="" selected>전체 부서<\/option><option value="마케팅부">마케팅부<\/option><option value="전산부">전산부<\/option><option value="__none__">소속 정보 없음<\/option>/.test(h));
  assert.ok(/id="pa-x-add" data-act="pa-x-add" disabled>추가<\/button>/.test(h) && /id="pa-x-rm" data-act="pa-x-rm" disabled>제외<\/button>/.test(h));
  assert.ok(h.indexOf('오른쪽으로') < 0 && h.indexOf('왼쪽으로') < 0, '단추 이름은 추가·제외');
  assert.ok(h.indexOf('pa-alert') < 0 && h.indexOf('겹침') < 0, '같은 업무 겹침 경고 없음');
  assert.ok(h.indexOf('작성 담당자') < 0, '작성 담당자는 상자 제목에만');
  assert.ok(/id="pa-asg-go" data-act="pa-asg-req">배정 요청 \(2명\)<\/button>/.test(h), '같은 업무 2명이어도 요청 단추는 켜져 있다');
  assert.ok(h.indexOf('data-act="pa-x-rpick" data-emp="E5"') > 0 && h.indexOf('data-act="pa-x-lpick" data-emp="E5"') > 0, '옮긴 사람은 왼쪽에도 남는다(체크 가능)');
  assert.ok(h.indexOf('class="pa-gray pa-xadded">추가됨<') > 0, '왼쪽 줄에 회색 추가됨 표시');
  assert.ok(h.indexOf('<p class="pa-err" id="pa-x-err" role="alert"></p>') > 0);
  const er = pa.addDialogHtml(d, add({ err: '이미 추가되었습니다.' }));
  assert.ok(er.indexOf('id="pa-x-err" role="alert">이미 추가되었습니다.</p>') > 0);
  assert.ok(/\.pa-err \{[^}]*color:var\(--red\)/.test(HTML), '.pa-err는 붉은 글씨(var(--red))');
});

test('단추 강조: 왼쪽 체크가 있으면 [추가]가, 오른쪽 체크가 있으면 [제외]가 켜지고 강조 클래스가 붙는다', function () {
  const d = dd();
  const on = pa.addDialogHtml(d, add({ lsel: ['E5'], right: ['E7'], rsel: ['E7'] }));
  assert.ok(/class="pa-xb pa-xb-add is-on" id="pa-x-add" data-act="pa-x-add">추가/.test(on));
  assert.ok(/class="pa-xb pa-xb-rm is-on" id="pa-x-rm" data-act="pa-x-rm">제외/.test(on));
  assert.ok(/data-act="pa-x-lpick" data-emp="E5" aria-label="정신규 선택" checked/.test(on) && /data-act="pa-x-rpick" data-emp="E7" aria-label="박신규 선택" checked/.test(on));
  const off = pa.addDialogHtml(d, add());
  assert.ok(off.indexOf('class="pa-xb pa-xb-add is-on"') < 0);
  assert.ok(/id="pa-asg-go"[^>]*disabled/.test(off), '명단이 비면 [배정 요청] 꺼짐');
  assert.ok(HTML.indexOf('.pa-xb-add.is-on { color:#fff; background:var(--accent-color)') > 0 && HTML.indexOf('.pa-xb-rm.is-on { color:#fff; background:var(--red)') > 0, 'CSS: 추가=포인트색, 제외=빨강');
});

test('왼쪽 목록 빈 상태: 검색 결과 없음(한 문장, 해제 단추 없음)·후보 없음, 모두 옮겨도 왼쪽은 그대로, 꺼진 줄 이유 표시, 이스케이프', function () {
  const d = dd();
  const none = pa.leftColHtml(d, add({ q: '<i>김</i>' }));
  assert.ok(none.indexOf('&#39;&lt;i&gt;김&lt;/i&gt;&#39; 검색 결과가 없습니다.') > 0 && none.indexOf('data-act="pa-x-clear"') < 0 && none.indexOf('pa-note') < 0 && none.indexOf('검색 지우기') < 0);
  const moved = pa.leftColHtml(d, add({ right: ['E2', 'E3', 'E4', 'E5', 'E7', 'E6'] }));
  assert.ok(moved.indexOf('모두 오른쪽으로 옮겼습니다.') < 0 && moved.indexOf('data-act="pa-x-lpick" data-emp="E5"') > 0, '모두 옮겨도 왼쪽 목록은 남는다');
  assert.ok(pa.leftColHtml(dd({ candidates: [] }), add()).indexOf('지정할 수 있는 후보가 없습니다.') > 0);
  const h = pa.leftColHtml(d, add());
  assert.ok(/data-emp="E2" aria-label="박정보 선택" disabled/.test(h) && h.indexOf('>대기 중<') > 0);
  assert.ok(/data-emp="E4"[^>]*disabled/.test(h) && h.indexOf('승인할 사람 없음') > 0);
  assert.ok(h.indexOf('<td>—</td><td>한디자</td>') > 0, '소속 없음 —');
  assert.ok(pa.rightColHtml(d, add()).indexOf('왼쪽에서 고른 뒤 [추가]를 누르세요.') > 0);
});

test('[건너뛰기] 체크는 창 안에: 켜져 있으면 바로 배정 문구', function () {
  const d = dd({ approval_skip_available: true });
  assert.ok(pa.addDialogHtml(d, add({ skip: true })).indexOf('data-act="pa-skip" checked') > 0);
  assert.ok(pa.addDialogHtml(d, add({ skip: true })).indexOf('바로 배정됩니다.') > 0);
  assert.ok(pa.addDialogHtml(dd(), add()).indexOf('pa-skip') < 0);
});

test('닫기 규칙: 오른쪽 명단이 있으면 확인 창, 비면 바로 닫기. 확인 창 문구·버튼 순서', function () {
  assert.strictEqual(pa.cancelAction(add({ right: ['E5'] })), 'confirm');
  assert.strictEqual(pa.cancelAction(add({ lsel: ['E5'] })), 'close', '왼쪽 체크만 있으면 묻지 않는다');
  assert.strictEqual(pa.cancelAction(add()), 'close');
  const h = pa.addConfirmHtml();
  assert.ok(h.indexOf('담당자 추가를 저장하지 않고 닫습니다.') > 0 && h.indexOf('role="alertdialog"') > 0);
  assert.ok(h.indexOf('id="pa-x-discard" data-act="pa-x-discard">확인<') > 0 && h.indexOf('id="pa-x-keep" data-act="pa-x-keep">취소<') > h.indexOf('pa-x-discard'), '[확인] [취소] 순서');
  assert.ok(h.indexOf('confirm(') < 0);
});

test('상자: 후보 표 대신 [+ 담당자 추가], 꺼진 경우(후보 없음·한도·권한 없음)', function () {
  const on = pa.parseAccess({ access: { basis: 'SALES_ASSIGNEE', sections: { prep: 'WRITE', proposal: 'WRITE', after: 'WRITE' }, view_requests: null, proposal_assign: { enabled: true, reason: '' } } });
  const box = function (d) { return pa.assignBoxHtml(on, { assign: { id: 'B1', state: 'ok', d: d } }); };
  assert.ok(/id="pa-asg-open" data-act="pa-add-open" aria-haspopup="dialog">\+ 담당자 추가<\/button>/.test(box(dd())));
  const none = box(dd({ candidates: [] }));
  assert.ok(/id="pa-asg-open"[^>]*disabled/.test(none) && none.indexOf('지정할 수 있는 후보가 없습니다.') > 0);
  assert.ok(box(dd({ can_request: false })).indexOf('pa-asg-open') < 0);
  const ten = [];
  for (let i = 0; i < 10; i += 1) ten.push({ emp_no: 'X' + i, name: 'n' + i, org_label: '', kind_cd: 'IT' });
  assert.ok(box(dd({ assignees: ten })).indexOf('pa-asg-open') < 0, '한도에 닿으면 단추 없음');
  assert.ok(box(dd()).indexOf('작성 담당자 배정') > 0);
});

// ── 컨트롤러(가짜 DOM) ──
function harness(reqFn) {
  const els = {}, flashes = [], focus = { id: '' };
  const el = function (id) {
    return els[id] = els[id] || { id: id, style: {}, innerHTML: '', value: '', disabled: false, textContent: '', checked: false,
      classList: { s: {}, toggle: function (c, on) { this.s[c] = !!on; }, contains: function (c) { return !!this.s[c]; } }, focus: function () { focus.id = id; } };
  };
  const S = { selected: 'B1', nextAsk: false, nextBusy: false, askKind: '', refocus: '',
    pa: { assign: { id: 'B1', state: 'ok', d: dd() }, sel: [], skip: false, relAsk: '', busy: false, err: '', dlg: null } };
  const calls = [];
  const env = { S: function () { return S; }, ui: function (s, b) { return { screen: s, button: b }; }, doc: { getElementById: el, activeElement: null, body: { contains: function () { return false; } } },
    repaint: function () {}, reload: function () {}, flash: function (t) { flashes.push(t); }, err: function () {},
    req: function (m, u, b) { calls.push([m, u, b]); return reqFn ? reqFn(m, u, b) : Promise.resolve(m === 'GET' ? ASG : { mode: 'REQUEST' }); } };
  return { c: pa.ctl(env), S: S, els: els, el: el, flashes: flashes, focus: focus, calls: calls };
}
const pick = function (emp, on) { return { getAttribute: function () { return emp; }, checked: on !== false }; };
async function tick() { for (let i = 0; i < 8; i += 1) await new Promise(function (r) { setImmediate(r); }); }

test('컨트롤러: 열기 → 체크 → [추가] → 두 목록·단추 갱신(왼쪽엔 남고 추가됨 표시), 포커스는 이름 검색 칸', function () {
  const h = harness();
  h.c.onAct('pa-add-open', {});
  assert.strictEqual(h.S.nextAsk, true); assert.strictEqual(h.S.askKind, 'pa');
  assert.ok(h.els['pp-modal'].innerHTML.indexOf('담당자 추가') > 0);
  assert.strictEqual(h.focus.id, 'pa-x-q');
  assert.strictEqual(h.els['pa-x-add'].disabled, true);
  h.c.onChange('pa-x-lpick', pick('E5'));
  assert.strictEqual(h.els['pa-x-add'].disabled, false);
  assert.strictEqual(h.els['pa-x-add'].classList.contains('is-on'), true);
  h.c.onAct('pa-x-add', {});
  assert.deepStrictEqual(h.S.pa.add.right, ['E5']);
  assert.ok(h.els['pa-xr'].innerHTML.indexOf('정신규') > 0);
  assert.ok(h.els['pa-xl'].innerHTML.indexOf('정신규') > 0 && h.els['pa-xl'].innerHTML.indexOf('추가됨') > 0, '왼쪽에도 남고 추가됨 표시');
  assert.strictEqual(h.els['pa-x-add'].disabled, true);
  assert.strictEqual(h.els['pa-x-add'].classList.contains('is-on'), false);
  assert.strictEqual(h.els['pa-asg-go'].disabled, false);
  assert.strictEqual(h.els['pa-asg-go'].textContent, '배정 요청 (1명)');
  assert.strictEqual(h.els['pa-x-err'].textContent, '');
  h.c.onChange('pa-x-rpick', pick('E5'));
  assert.strictEqual(h.els['pa-x-rm'].disabled, false);
  assert.strictEqual(h.els['pa-x-rm'].classList.contains('is-on'), true);
  h.c.onInput('pa-x-q', { value: '박' });
  assert.deepStrictEqual(h.S.pa.add.right, ['E5'], '검색을 바꿔도 오른쪽 명단은 그대로');
  assert.ok(h.els['pa-xl'].innerHTML.indexOf('박신규') > 0 && h.els['pa-xl'].innerHTML.indexOf('이디자') < 0);
  h.c.onChange('pa-x-dept', { value: '마케팅부' });
  assert.ok(h.els['pa-xl'].innerHTML.indexOf('검색 결과가 없습니다') > 0, '부서+이름 둘 다 걸림');
  h.c.onInput('pa-x-q', { value: '' }); h.c.onChange('pa-x-dept', { value: '' });
  assert.strictEqual(h.S.pa.add.q, ''); assert.strictEqual(h.S.pa.add.dept, '');
});

test('컨트롤러: 이미 오른쪽에 있는 사람을 또 [추가]하면 붉은 줄에 \'이미 추가되었습니다.\', 새 사람은 함께 옮긴다', function () {
  const h = harness();
  h.c.onAct('pa-add-open', {});
  h.c.onChange('pa-x-lpick', pick('E5')); h.c.onAct('pa-x-add', {});
  h.c.onChange('pa-x-lpick', pick('E5'));
  h.c.onAct('pa-x-add', {});
  assert.deepStrictEqual(h.S.pa.add.right, ['E5']);
  assert.strictEqual(h.els['pa-x-err'].textContent, '이미 추가되었습니다.');
  h.c.onChange('pa-x-lpick', pick('E5')); h.c.onChange('pa-x-lpick', pick('E7'));   // 체크를 바꾸면 오류 줄이 지워진다
  assert.strictEqual(h.S.pa.add.err, '');
  h.c.onAct('pa-x-add', {});
  assert.deepStrictEqual(h.S.pa.add.right, ['E5', 'E7']);
  assert.strictEqual(h.els['pa-x-err'].textContent, '이미 추가되었습니다.');
});

test('컨트롤러: 명단이 있으면 [취소]·Esc가 확인 창, [취소]로 돌아가면 상태 유지, [확인]이면 닫는다. 명단이 비면 바로 닫는다', function () {
  const h = harness();
  h.c.onAct('pa-add-open', {});
  h.c.onChange('pa-x-lpick', pick('E5')); h.c.onAct('pa-x-add', {});
  h.c.onAct('pa-x-cancel', {});
  assert.strictEqual(h.S.pa.add.confirm, true); assert.strictEqual(h.S.nextAsk, true);
  assert.ok(h.els['pp-modal'].innerHTML.indexOf('담당자 추가를 저장하지 않고 닫습니다.') > 0);
  assert.strictEqual(h.focus.id, 'pa-x-keep');
  assert.strictEqual(h.c.beforeClose(), true, '확인 창에서 Esc = 창으로 돌아가기');
  assert.strictEqual(h.S.pa.add.confirm, false);
  assert.ok(h.els['pp-modal'].innerHTML.indexOf('id="pa-xr"') > 0 && h.els['pp-modal'].innerHTML.indexOf('정신규') > 0);
  assert.deepStrictEqual(h.S.pa.add.right, ['E5']);
  assert.strictEqual(h.c.beforeClose(), true, '명단이 있는 채 Esc = 확인 창');
  assert.strictEqual(h.S.pa.add.confirm, true);
  h.c.onAct('pa-x-keep', {});
  assert.strictEqual(h.S.pa.add.confirm, false);
  h.c.onAct('pa-x-cancel', {}); h.c.onAct('pa-x-discard', {});
  assert.strictEqual(h.S.nextAsk, false); assert.strictEqual(h.S.pa.add, null); assert.strictEqual(h.els['pp-modal'].innerHTML, '');
  h.c.onAct('pa-add-open', {});
  assert.strictEqual(h.c.beforeClose(), false, '명단이 비면 Esc는 그냥 닫는다(닫기는 prep.closeNextAsk가 한다)');
  const h2 = harness();
  h2.c.onAct('pa-add-open', {});
  h2.c.onAct('pa-add-open', {});   // 이미 열려 있으면 무시
  h2.c.onAct('pa-x-cancel', {});   // 명단이 비어 있으면 확인 없이 바로 닫는다
  assert.strictEqual(h2.S.nextAsk, false);
  assert.strictEqual(h2.S.pa.add, null);
});

test('컨트롤러: [배정 요청]은 오른쪽 명단을 차례로 보내고(같은 업무 2명 허용) 성공하면 창을 닫는다', async function () {
  const h = harness();
  h.c.onAct('pa-add-open', {});
  h.c.onChange('pa-x-lpick', pick('E5')); h.c.onChange('pa-x-lpick', pick('E7')); h.c.onAct('pa-x-add', {});
  h.c.onAct('pa-asg-req', {});
  await tick();
  const posts = h.calls.filter(function (x) { return x[0] === 'POST'; });
  assert.deepStrictEqual(posts.map(function (x) { return x[2]; }), [{ emp_no: 'E5' }, { emp_no: 'E7' }]);
  assert.deepStrictEqual(h.flashes, ['2명의 배정 결재 요청을 올렸습니다.']);
  assert.strictEqual(h.S.nextAsk, false); assert.strictEqual(h.S.nextBusy, false); assert.strictEqual(h.S.pa.add, null);
  assert.strictEqual(h.S.refocus, '#pa-assign');
});

test('컨트롤러: 일부만 실패하면 창을 열어 둔 채 실패한 사람부터 오른쪽에 남기고 서버 문구를 보인다', async function () {
  const h = harness(function (m, u, b) {
    if (m === 'GET') return Promise.resolve(ASG);
    if (b.emp_no === 'E7') return Promise.reject(Object.assign(new Error('x'), { status: 409, detail: { code: 'ASSIGNED_ALREADY' } }));
    return Promise.resolve({ mode: 'REQUEST' });
  });
  h.c.onAct('pa-add-open', {});
  h.c.onChange('pa-x-lpick', pick('E5')); h.c.onChange('pa-x-lpick', pick('E7')); h.c.onAct('pa-x-add', {});
  h.c.onAct('pa-asg-req', {});
  await tick();
  assert.strictEqual(h.S.nextAsk, true); assert.strictEqual(h.S.nextBusy, false);
  assert.deepStrictEqual(h.S.pa.add.right, ['E7']);
  assert.strictEqual(h.S.pa.add.err, '박신규: 이미 제안서 담당자로 배정된 사람입니다.');
  assert.strictEqual(h.els['pa-x-err'].textContent, '박신규: 이미 제안서 담당자로 배정된 사람입니다.');
  assert.deepStrictEqual(h.flashes, ['1명의 배정 결재 요청을 올렸습니다.']);
});

test('배선(정적): prep.js 입력 위임·Esc 확인 창·Tab 가두기(select), CSS', function () {
  assert.ok(/data-act'\) \|\| ''\)\) \{ if \(PA\(\) && PA\(\)\.onInput\)/.test(PREP_SRC), 'onInput이 pa- 입력을 넘긴다');
  assert.ok(PREP_SRC.indexOf("if (S.askKind === 'pa' && PA() && PA().beforeClose && PA().beforeClose()) return;") > 0, 'closeNextAsk가 확인 창을 거친다');
  assert.ok(PREP_SRC.indexOf("'button, input, textarea, select, a[href]'") > 0, 'Tab 가두기에 부서 select 포함');
  ['.pa-xfer', '.pa-xcol', '.pa-xscroll', '.pa-find', '.pa-xdlg', '.pa-tbl tr.is-added'].forEach(function (c) { assert.ok(HTML.indexOf(c) > 0, c); });
  const own = fs.readFileSync(path.join(ROOT, 'js', 'proposalaccess.js'), 'utf8');
  assert.ok(own.indexOf('window.confirm') < 0 && own.indexOf(' confirm(') < 0);
  assert.ok(own.indexOf('DEPT_FILLED') < 0 && own.indexOf('DEPT_INITIAL_PENDING') < 0, '서버에서 폐지된 코드 문구는 넣지 않는다');
});
