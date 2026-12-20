'use strict';
// PT 담당자 추가 + 주요 일정 '비고' 열(사용자 12-20, design-reviewer 2026-12-20_2137 ①②④⑥, 서버 계약 backend-dev 2026-12-20_2131_af53e5ec 6절)
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const pt = require('../js/preptask.js');
const pa = require('../js/proposalaccess.js');
const eh = require('../js/exechome.js');
const es = require('../js/eventsched.js');

const ROOT = path.join(__dirname, '..');
function src(rel) { return fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n'); }
const HTML = src('index.html'), PREP = src('js/prep.js'), PA = src('js/proposalaccess.js');
const TODAY = '2026-12-07';

function view(over) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '가람시', state_cd: 'IN_PROGRESS', state_name: '', progress: { done: 1, total: 3 },
    assignees: [{ emp_no: '1', name: '1대리' }], tasks: [], open_request: null, viewer: { is_assignee: true, is_head: false, can_upload: true },
    can_edit_presentation: true, presentation: { date: '2026-12-22', start_time: '14:00', place: '본관', base_rev: 1, plan_base_rev: 1 } }, over || {});
}
const OWNERS = [{ emp_no: 'E1', name: '홍길동', org_label: '기관영업1팀' }, { emp_no: 'E2', name: '김철수', org_label: '' }];
const EDIT = function (o) { return view(Object.assign({ pt_owners: OWNERS, pt_owners_state: 'ok', can_edit_pt_owners: true }, o || {})); };

test('PT 담당자 구획: 고칠 수 있으면 소속·이름·[빼기] 표와 [+ 담당자 추가]·상태 줄·오류 줄, 위치는 일시·장소 아래 발표 자료 위', function () {
  const h = pt.p4PtHtml(EDIT(), {});
  assert.ok(h.indexOf('id="pto-sec"') > 0 && h.indexOf('PT 담당자 (선택)') > 0);
  assert.ok(h.indexOf('id="pto-sec"') > h.indexOf('id="pt-sec"') && h.indexOf('id="pto-sec"') < h.indexOf('발표용 제안서 (선택)'), '일시·장소 → PT 담당자 → 발표 자료');
  assert.ok(h.indexOf('<span class="m">2</span> / 10명') > 0, 'n / 10명');
  assert.ok(h.indexOf('<caption class="sr-only">PT 담당자</caption>') > 0 && h.indexOf('<span class="sr-only">동작</span>') > 0);
  assert.ok(h.indexOf('<td>기관영업1팀</td><td>홍길동</td>') > 0 && h.indexOf('<td>—</td><td>김철수</td>') > 0, '소속 없으면 —');
  assert.ok(h.indexOf('data-act="pto-del" data-emp="E1" aria-label="홍길동 빼기">빼기<') > 0 && h.indexOf('pa-danger') < 0, '확인 창·빨강 없이 바로');
  assert.ok(h.indexOf('id="pto-open" data-act="pto-open" aria-haspopup="dialog">+ 담당자 추가<') > 0);
  assert.ok(h.indexOf('id="pto-st" aria-live="polite"></span>') > 0 && h.indexOf('<p class="pa-err" id="pto-err" role="alert"></p>') > 0);
  assert.ok(h.indexOf('pa-pri" data-act="pto-open"') < 0, '채운 주단추 아님');
});

test('PT 담당자 구획: 한도·상태·오류 문장은 본문에 미리 쓰지 않는다(누를 때만), 10명이면 aria-disabled로 남긴다', function () {
  const ten = []; for (let i = 0; i < 10; i += 1) ten.push({ emp_no: 'E' + i, name: '사원' + i, org_label: '팀' });
  const h = pt.p4PtHtml(EDIT({ pt_owners: ten }), {});
  assert.ok(/id="pto-open" data-act="pto-open" aria-haspopup="dialog" aria-disabled="true">/.test(h));
  assert.ok(h.indexOf('최대 10명입니다') < 0 && h.indexOf('먼저 한 명을 빼세요') < 0, '미리 안내 문장 없음');
  assert.ok(pt.T.p4.ptoFull === 'PT 담당자는 한 건에 최대 10명입니다. 먼저 한 명을 빼세요.');
  const m = pt.p4PtHtml(EDIT(), { pto: { st: '2명을 PT 담당자로 추가했습니다.', err: '<b>x</b>' } });
  assert.ok(m.indexOf('aria-live="polite">2명을 PT 담당자로 추가했습니다.</span>') > 0 && m.indexOf('role="alert">&lt;b&gt;x&lt;/b&gt;</p>') > 0 && m.indexOf('<b>x</b>') < 0);
});

test('PT 담당자 구획: 0명은 빈 줄 한 줄(단추 없음), 읽기만이면 동작 열·단추·상태 줄 없음, 이름은 esc', function () {
  const none = pt.p4PtHtml(EDIT({ pt_owners: [] }), {});
  assert.ok(none.indexOf('class="tb-empty"') > 0 && none.indexOf('PT 담당자가 없습니다.') > 0 && none.indexOf('colspan="3"') > 0);
  assert.ok(none.indexOf('id="pto-open"') > 0, '[+ 담당자 추가]는 늘 표 아래');
  const ro = pt.p4PtHtml(EDIT({ can_edit_pt_owners: false }), {});
  assert.ok(ro.indexOf('<td>홍길동</td>') > 0 && ro.indexOf('data-act="pto-del"') < 0 && ro.indexOf('id="pto-open"') < 0 && ro.indexOf('id="pto-st"') < 0 && ro.indexOf('>동작<') < 0);
  assert.ok(pt.p4PtHtml(EDIT({ pt_owners: [], can_edit_pt_owners: false }), {}).indexOf('colspan="2"') > 0);
  const evil = pt.p4PtHtml(EDIT({ pt_owners: [{ emp_no: 'E1', name: '<img src=x onerror=1>', org_label: '"><script>x</script>' }] }), {});
  assert.ok(evil.indexOf('<img') < 0 && evil.indexOf('<script') < 0 && evil.indexOf('&lt;img') > 0);
  const masked = pt.p4PtHtml(EDIT({ pt_owners: [{ emp_no: '', name: '홍길동', org_label: '팀' }] }), {});
  assert.ok(masked.indexOf('data-act="pto-del"') < 0, '사번이 가려지면 빼기 단추를 그리지 않는다');
});

test('PT 담당자 구획: 허가 열람(null)·키 없음·개시 전은 그리지 않고, unknown은 빈 표가 아니라 상태 줄', function () {
  assert.strictEqual(pt.p4PtOwnersHtml(view({ pt_owners: null }), {}), '');
  assert.strictEqual(pt.p4PtOwnersHtml(view({}), {}), '');
  assert.strictEqual(pt.p4PtOwnersHtml(EDIT({ state_cd: 'CONFIRMED' }), {}), '');
  const un = pt.p4PtOwnersHtml(view({ pt_owners: null, pt_owners_state: 'unknown' }), {});
  assert.ok(un.indexOf('PT 담당자를 불러오지 못했습니다.') > 0 && un.indexOf('tb-empty') < 0 && un.indexOf('pto-open') < 0 && un.indexOf('PT 담당자가 없습니다.') < 0);
});

test('PT 담당자 오류 문구·동작(④)', function () {
  const E = pt.T.p4.ptoErr, f = pt.ptoErr;
  assert.deepStrictEqual([f(400, 'BAD_TARGET', 'add').text, f(400, 'BAD_TARGET', 'add').to, f(400, 'BAD_TARGET', 'add').refetch], [E.badTarget, 'dlg', true]);
  assert.deepStrictEqual([f(409, 'TOO_MANY', 'add').text, f(409, 'TOO_MANY', 'add').to], [E.tooMany, 'dlg']);
  ['STATE_CHANGED', 'CASE_CLOSED', 'STAGE_NON_TARGET'].forEach(function (c) { const r = f(409, c, 'add'); assert.deepStrictEqual([r.to, r.reload], ['sec', true], c); });
  assert.strictEqual(f(409, 'CASE_CLOSED', 'del').text, E.closed);
  assert.strictEqual(f(409, 'STAGE_NON_TARGET', 'del').text, E.nonTarget);
  assert.strictEqual(f(403, '', 'add').text, 'PT 담당자는 이 건의 담당 영업만 바꿀 수 있습니다.');
  const gone = f(404, '', 'del');
  assert.deepStrictEqual([gone.text, gone.note, gone.reload], ['이미 빠진 담당자입니다. 명단을 새로 읽었습니다.', true, true], '404 빼기는 오류색 없음');
  assert.strictEqual(f(400, 'BAD_VALUE', 'add').text, E.badValue);
  assert.strictEqual(f(400, 'UI_ID_REQUIRED', 'del').text, '화면을 새로 고친 뒤 다시 시도하세요.');
  assert.strictEqual(f(0, '', 'add').text, E.net);
  assert.strictEqual(f(500, '', 'del').to, 'sec');
  assert.deepStrictEqual([f(500, '', 'open').text, f(403, '', 'open').text, f(403, '', 'open').reload], [E.openFail, E.perm, false]);
  assert.strictEqual(pt.T.p4.ptoAdded(3), '3명을 PT 담당자로 추가했습니다.');
  assert.strictEqual(pt.T.p4.ptoRemoved('홍길동'), '홍길동 님을 PT 담당자에서 뺐습니다.');
  assert.strictEqual(pt.T.p4.ptoSame, '고른 직원은 이미 PT 담당자입니다.');
});

const LIST = { bid_case_id: 'B1', max: 10,
  owners: [{ emp_no: 'E1', name: '홍길동', org_label: '기관영업1팀' }],
  candidates: [{ emp_no: 'E2', name: '김철수', org_label: '지자체팀' }, { emp_no: 'E3', name: '이영희', org_label: '지자체팀' }, { emp_no: 'E4', name: '박민수', org_label: null }] };

test('PT 담당자 창: 같은 좌우 두 목록, 열 3개(체크·소속·이름), 결재·건너뛰기·구분 없음, 확정 단추 이름 [PT 담당자로 추가 (n명)]', function () {
  const d = pa.parsePtOwners(LIST);
  assert.strictEqual(d.max, 10);
  assert.strictEqual(d.assignees.length, 1);
  assert.strictEqual(pa.parsePtOwners({ owners: [] }), null);
  const a = Object.assign(pa.newAdd('pt'), { right: ['E2', 'E3'] });
  const h = pa.addDialogHtml(d, a);
  assert.ok(h.indexOf('>PT 담당자 추가</h3>') > 0 && h.indexOf('추가할 명단') > 0 && h.indexOf('배정 요청') < 0 && h.indexOf('검색 결과') > 0);
  assert.ok(h.indexOf('결재') < 0 && h.indexOf('pa-skip') < 0 && h.indexOf('승인할 사람') < 0 && h.indexOf('>구분<') < 0 && h.indexOf('pa-chip') < 0, '결재·건너뛰기·구분 없음');
  assert.ok((h.match(/<th>/g) || []).length === 4, '표 둘 × (소속·이름)');
  assert.ok(/id="pa-asg-go" data-act="pto-add">PT 담당자로 추가 \(2명\)<\/button>/.test(h) && h.indexOf('data-act="pa-asg-req"') < 0);
  assert.ok(/id="pa-x-add" data-act="pa-x-add" disabled>추가<\/button>/.test(h), '옮기기 [추가]와 이름이 다르다');
  assert.ok(/id="pa-asg-go"[^>]*disabled/.test(pa.addDialogHtml(d, pa.newAdd('pt'))), '0명이면 확정 단추 꺼짐');
  assert.ok(h.indexOf('data-emp="E1"') < 0, '이미 담당자인 사람은 후보에 없다');
  assert.ok(pa.addDialogHtml(d, pa.newAdd()).indexOf('pa-skip') < 0 && pa.addDialogHtml(pa.parseAssignees({ assignees: [], candidates: [] }), pa.newAdd()).indexOf('배정 요청') > 0, '제안서 담당자 창은 그대로');
});

test('PT 담당자 창: 후보 0명·빈 오른쪽은 colspan 3, 한도 안내는 창 오류 줄에', function () {
  const d = pa.parsePtOwners(Object.assign({}, LIST, { candidates: [] }));
  const l = pa.leftColHtml(d, pa.newAdd('pt'));
  assert.ok(l.indexOf('고를 수 있는 직원이 없습니다.') > 0 && l.indexOf('colspan="3"') > 0);
  assert.ok(pa.rightColHtml(d, pa.newAdd('pt')).indexOf('colspan="3"') > 0);
  const full = pa.parsePtOwners({ owners: [{ emp_no: 'E1', name: 'a' }], candidates: LIST.candidates, max: 3 });
  const a = pa.newAdd('pt'); a.lsel = ['E2', 'E3', 'E4'];
  assert.strictEqual(pa.moveRight(full, a), 2, '3 − 1 = 2명까지');
  assert.strictEqual(a.err, 'PT 담당자는 한 건에 최대 3명입니다. 지금 2명까지 더 고를 수 있습니다.', 'm = 누른 때 더 고를 수 있던 인원');
});

test('PT 담당자 창: 닫기 확인 문구, 주소·본문(사번은 경로가 아니라 본문)', function () {
  const h = pa.addConfirmHtml('pt');
  assert.ok(h.indexOf('PT 담당자 추가를 저장하지 않고 닫습니다.') > 0 && h.indexOf('role="alertdialog"') > 0);
  assert.ok(pa.addConfirmHtml().indexOf('PT 담당자') < 0);
  assert.strictEqual(pa.ptOwnersUrl('B 1'), '/bidcases/B%201/prep/pt-owners');
  assert.strictEqual(pa.ptOwnersRemoveUrl('B1'), '/bidcases/B1/prep/pt-owners/remove');
  assert.deepStrictEqual(pa.ptAddBody(['E2', 'E3']), { emp_nos: ['E2', 'E3'] });
  assert.deepStrictEqual(pa.ptDelBody('E1'), { emp_no: 'E1' });
  assert.deepStrictEqual(pa.PTO_UI, { open: 'pt_owner_open', add: 'pt_owner_add', del: 'pt_owner_del' });
});

test('PT 담당자 연결 소스: prep.js 라우팅·상태 초기화·모델, 화면 prep_detail + 버튼 3종, innerHTML에 원문 이름 없음', function () {
  assert.ok(PREP.indexOf("act.indexOf('pto-') === 0") > 0 && PREP.indexOf('PA().onPtAct(act, t)') > 0);
  assert.ok(PREP.indexOf('S.pto = null') > 0 && PREP.indexOf('model.pto = ') > 0);
  assert.ok(PA.indexOf("pa.UI.screen, pa.PTO_UI.open") > 0 && PA.indexOf("pa.UI.screen, pa.PTO_UI.add") > 0 && PA.indexOf("pa.UI.screen, pa.PTO_UI.del") > 0);
  assert.strictEqual(pa.UI.screen, 'prep_detail');
  assert.ok(PA.indexOf('setTimeout(function () {') > 0 && PA.indexOf('}, 8000)') > 0, '성공 문장은 8초 뒤 접는다');
  assert.ok(PA.indexOf("kind !== 'pt'") > 0, '창이 열린 동안 제안서 담당자 목록 갱신이 PT 명단을 덮지 않는다');
  assert.ok(src('js/preptask.js').indexOf('pt.p4PtOwnersHtml(v, x)') > 0);
});

test('PT 담당자 구획 QA 보정(P2-1): 읽기 전용이 돼도 오류 문장은 구획 아래 role=alert 줄로 남는다', function () {
  const ro = pt.p4PtHtml(EDIT({ can_edit_pt_owners: false }), { pto: { err: '이 건의 담당 영업만 바꿀 수 있습니다.' } });
  assert.ok(ro.indexOf('<p class="pa-err" id="pto-err" role="alert">이 건의 담당 영업만 바꿀 수 있습니다.</p>') > 0, '읽기 전용에서도 오류 줄');
  assert.ok(ro.indexOf('<span class="m">2</span>명</span>') > 0 && ro.indexOf('/ 10명') < 0, '읽기 전용 머리는 n명만(/ 10 없음)');
  assert.ok(ro.indexOf('id="pto-open"') < 0 && ro.indexOf('id="pto-st"') < 0 && ro.indexOf('data-act="pto-del"') < 0, '단추·상태 줄은 여전히 없음');
  assert.ok(ro.indexOf('id="pto-err"') > ro.indexOf('</table>'), '표 아래');
  assert.ok(pt.p4PtHtml(EDIT({ can_edit_pt_owners: false }), {}).indexOf('id="pto-err"') < 0, '문장이 없으면 줄도 없다');
  assert.ok(pt.p4PtHtml(EDIT({ can_edit_pt_owners: false }), { pto: { err: '<b>x</b>' } }).indexOf('<b>x</b>') < 0, 'esc');
});

test('PT 담당자 구획 QA 보정(P3-1): 이름 없는 담당자도 줄·인원에 세고 빼기 단추를 그린다', function () {
  const o = pt.ptoInfoOf(view({ pt_owners: [{ emp_no: 'E1', name: null, org_label: '팀' }, { emp_no: 'E2', name: '김철수' }], pt_owners_state: 'ok' }));
  assert.strictEqual(o.list.length, 2);
  assert.strictEqual(o.list[0].name, '(이름 없음)');
  const h = pt.p4PtHtml(EDIT({ pt_owners: [{ emp_no: 'E1', name: null, org_label: '팀' }, { emp_no: 'E2', name: '김철수', org_label: '' }] }), {});
  assert.ok(h.indexOf('<span class="m">2</span> / 10명') > 0, '인원에 센다');
  assert.ok(h.indexOf('<td>팀</td><td>(이름 없음)</td>') > 0);
  assert.ok(h.indexOf('data-act="pto-del" data-emp="E1" aria-label="(이름 없음) 빼기">') > 0, '사번이 있으면 빼기 단추');
  const ten = []; for (let i = 0; i < 10; i += 1) ten.push({ emp_no: 'E' + i, name: i ? '사원' + i : null, org_label: '팀' });
  assert.ok(/id="pto-open" data-act="pto-open" aria-haspopup="dialog" aria-disabled="true">/.test(pt.p4PtHtml(EDIT({ pt_owners: ten }), {})), '이름 없는 1명도 세어 10명이면 한도');
});

test('PT 담당자 구획 QA 보정(P3-2): S.pto.busy를 추가·빼기 요청 동안 켜고 끝나면 끈다, 켜진 동안 다시 그려도 표시 유지', function () {
  assert.ok(pt.p4PtHtml(EDIT(), { pto: { busy: true } }).indexOf('id="pto-open" data-act="pto-open" aria-haspopup="dialog" aria-disabled="true" aria-busy="true">') > 0);
  assert.ok(pt.p4PtHtml(EDIT(), { pto: { busy: false } }).indexOf('aria-busy') < 0);
  assert.ok(PA.indexOf('const po = ptoState(id);') > 0 && (PA.match(/po\.busy = true/g) || []).length === 2, '추가·빼기 시작에서 켠다');
  assert.ok((PA.match(/po\.busy = false;/g) || []).length === 4, '추가·빼기의 성공·실패 모두에서 끈다(창 전환 가드보다 먼저)');
});

// ── 주요 일정 '비고' 열 ──
const PTROW = function (o) {
  return Object.assign({ bid_case_id: 'B2', institution_id: 'I2', institution_name: '마바구', assignee_names: ['김영업'], event_cd: 'PT', plan_date: '2026-12-12', tbd: false, start_time: '14:00', place: '본점',
    attend_ceo: 'UNSET', attend_exec_head: 'UNSET', attend_dept_head: 'UNSET', attend_dept_names: [], attend_dept_cds: [], memo: null, modified_on: null, base_rev: 0,
    can_edit: true, event_status: 'SCHEDULED', case_status: 'ACTIVE', in_scope: true, pt_owner_names: ['홍길동', '김철수'] }, o || {});
};
const OTHER = PTROW({ bid_case_id: 'B3', event_cd: 'BOARD', pt_owner_names: [] });

test('비고 칸(행사 일정 관리): PT 줄만 이름 + 외 n(전체는 title·sr-only), 머리·colgroup·aria-label', function () {
  const h = es.bodyHtml({ kind: 'all', pastEx: true }, { rows: [PTROW(), OTHER], pt_owner_state: 'ok' }, TODAY);
  assert.strictEqual((h.match(/<th scope="col" rowspan="2">비고<\/th>/g) || []).length, 1, '비고 머리 1개');
  assert.ok(h.indexOf('<span class="eh-rmk" title="홍길동, 김철수" aria-hidden="true">홍길동 <span class="eh-more">외 1</span></span><span class="sr-only">PT 담당자 홍길동, 김철수</span>') > 0);
  assert.ok(h.indexOf('비고(제안발표 PT 담당자)') > 0);
  assert.ok(h.indexOf('<colgroup><col style="width:9%"><col style="width:6%"><col style="width:13.5%"><col style="width:14.5%"><col style="width:10%"><col style="width:8.5%"><col style="width:8.5%"><col style="width:10.5%"><col style="width:10.5%"><col style="width:9%"></colgroup>') > 0);
  assert.strictEqual((h.match(/<td class="evs-rmk"><\/td>/g) || []).length, 1, '다른 행사 줄은 빈 칸(— 도 미기입도 없음)');
  assert.strictEqual((h.match(/class="evs-rmk"/g) || []).length, 2, '줄마다 비고 칸 하나');
});

test('비고 칸: 1명이면 title 없음, 0명·칸 제한 줄은 빈 칸, unknown이면 PT 줄만 확인 불가, 이스케이프', function () {
  const one = eh.ptRemarkCell(PTROW({ pt_owner_names: ['홍길동'] }), 'ok');
  assert.strictEqual(one, '<td class="evs-rmk"><span class="eh-rmk" aria-hidden="true">홍길동</span><span class="sr-only">PT 담당자 홍길동</span></td>');
  assert.strictEqual(eh.ptRemarkCell(PTROW({ pt_owner_names: [] }), 'ok'), '<td class="evs-rmk"></td>');
  assert.strictEqual(eh.ptRemarkCell(PTROW({ pt_owner_names: undefined }), 'ok'), '<td class="evs-rmk"></td>');
  assert.strictEqual(eh.ptRemarkCell(PTROW({ event_cd: 'BOARD' }), 'ok'), '<td class="evs-rmk"></td>', 'PT가 아닌 줄은 이름이 와도 비운다');
  assert.ok(eh.ptRemarkCell(PTROW({ pt_owner_names: [] }), 'unknown').indexOf('확인 불가') > 0);
  assert.strictEqual(eh.ptRemarkCell(PTROW({ event_cd: 'BOARD' }), 'unknown'), '<td class="evs-rmk"></td>', 'PT 줄에만 확인 불가');
  const evil = eh.ptRemarkCell(PTROW({ pt_owner_names: ['<img src=x onerror=1>', '"><b>'] }), 'ok');
  assert.ok(evil.indexOf('<img') < 0 && evil.indexOf('<b>') < 0 && evil.indexOf('&lt;img') > 0);
});

test('비고 칸(임원 시작화면): 머리·colgroup·colspan 9, 로딩 스켈레톤도 같은 열 수', function () {
  const v = { kind: 'all', mine: null, pastEx: false, evDir: 'asc' };
  const h = eh.eventsBodyHtml(v, { rows: [PTROW({ plan_date: '2026-12-12' })], pt_owner_state: 'ok' }, TODAY);
  assert.strictEqual((h.match(/<th scope="col" rowspan="2">비고<\/th>/g) || []).length, 1);
  assert.ok(h.indexOf('<colgroup><col style="width:10%"><col style="width:7%"><col style="width:14%"><col style="width:16.5%"><col style="width:15.5%"><col style="width:8%"><col style="width:8%"><col style="width:12%"><col style="width:9%"></colgroup>') > 0);
  assert.ok(h.indexOf('PT 담당자 홍길동, 김철수') > 0 && h.indexOf('홍길동 <span class="eh-more">외 1</span>') > 0);
  assert.ok(eh.eventsBodyHtml(v, { rows: [], scope: null }, TODAY).indexOf('<td colspan="9">') > 0);
  const un = eh.eventsBodyHtml(v, { rows: [PTROW()], pt_owner_state: 'unknown' }, TODAY);
  assert.ok(un.indexOf('확인 불가') > 0);
  const l = eh.eventsLoadingHtml();
  assert.ok(l.indexOf('<th scope="col" rowspan="2">비고</th>') > 0 && (l.match(/<col style=/g) || []).length === 9);
  const firstRow = l.slice(l.indexOf('class="sk-row"'), l.indexOf('</tr>', l.indexOf('class="sk-row"')));
  assert.strictEqual((firstRow.match(/<td/g) || []).length + (firstRow.match(/<th/g) || []).length, 9, '스켈레톤 열 9개');
});

test('비고 CSS 2줄(새 색·새 변수 없음)', function () {
  assert.ok(/\.rs-tt\.eh-tt td\.evs-rmk \{ word-break:keep-all; \}/.test(HTML));
  assert.ok(/\.eh-more \{ display:inline-block; \}/.test(HTML));
});
