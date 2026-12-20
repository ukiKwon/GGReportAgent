// 행사 일정 관리(NEXT 151 ②, 2026-12-07): 순수 계산부·마크업·검증 + 서버 계약(화면·버튼 ID) 대조 + 연결 소스 단언.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const es = require('../js/eventsched.js');
const eh = require('../js/exechome.js');
const nav = require('../js/nav.js');
const router = require('../js/router.js');

const ROOT = path.join(__dirname, '..');
const read = function (p) { return fs.readFileSync(path.join(ROOT, p), 'utf8'); };
const APP = read('js/app.js'), HTML = read('index.html'), SRC = read('js/eventsched.js');
const TODAY = '2026-12-07';   // 월요일

function ev(o) {
  return Object.assign({ bid_case_id: 'B1', institution_id: 'I1', institution_name: '다라시', assignee_names: ['김영희'], event_cd: 'BOARD', plan_date: '2026-12-10', tbd: false,
    start_time: null, place: null, attend_ceo: 'UNSET', attend_exec_head: 'UNSET', attend_dept_head: 'UNSET', attend_dept_names: [], attend_dept_cds: [], memo: null,
    modified_on: null, base_rev: 0, can_edit: true, remind: null, event_status: 'SCHEDULED', case_status: 'ACTIVE', in_scope: true }, o);
}
const R1 = ev({});
const R2 = ev({ bid_case_id: 'B2', institution_name: '마바구', event_cd: 'PT', plan_date: '2026-12-12', start_time: '14:00', place: '본점 3층', attend_ceo: 'ATTEND', attend_exec_head: 'ABSENT',
  attend_dept_head: 'ATTEND', attend_dept_names: ['지자체영업부', 'IT개발부', '재무부'], attend_dept_cds: ['D1', 'D2', 'D3'], modified_on: '2026-12-05', base_rev: 2, memo: '메모' });
const R3 = ev({ bid_case_id: 'B3', institution_name: '자차군', event_cd: 'FIN_COMMITTEE', plan_date: '2026-12-03', event_status: 'PAST', can_edit: false });
const R4 = ev({ bid_case_id: 'B4', institution_name: '파하군', event_cd: 'CEREMONY', plan_date: null, event_status: 'UNSET' });
const R5 = ev({ bid_case_id: 'B5', institution_name: '범위 밖', in_scope: false, can_edit: false, assignee_names: [], institution_id: null, plan_date: '2026-12-11',
  attend_dept_head: 'ATTEND', attend_dept_names: ['지자체영업부'] });
const DATA = { today: TODAY, from: '2026-11-06', to: '2027-04-06', scope: { all: false, dept_names: ['지자체영업부'] }, truncated: false,
  dept_options: [{ dept_cd: 'D1', dept_name: '지자체영업부' }, { dept_cd: 'D2', dept_name: 'IT개발부' }, { dept_cd: 'D3', dept_name: '재무부' }], rows: [R1, R2, R3, R4, R5] };

test('상수: 항목 id 는 nav·router 와 같고, 화면·버튼 이름은 서버 ExecHomeUiIds 와 같다', function () {
  assert.strictEqual(es.ID, nav.EXEC_EVENTS_ID);
  assert.strictEqual(router.nameOf(es.ID), 'event-table');
  assert.strictEqual(router.resolve('event-manage', function () { return true; }), 'event-table', '옛 주소는 통합 화면으로');
  assert.deepStrictEqual(router.parse('#/event-manage'), { name: 'event-manage' });
  const j = fs.readFileSync(path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'ExecHomeUiIds.java'), 'utf8');
  assert.ok(j.indexOf('S_EVSCHED = "' + es.SCREEN + '"') > 0);
  Object.keys(es.BTN).forEach(function (k) { assert.ok(j.indexOf('"' + es.BTN[k] + '"') > 0, k); });
  assert.ok(j.indexOf('EVSCHED_LIST + "|" + S_EVSCHED') > 0 && j.indexOf('EVSCHED_SAVE + "|" + S_EVSCHED') > 0);
});

test('엑셀(xlsx): 서버 주소·파라미터 조립, 파일 이름, 단추·내려받기 연결', function () {
  assert.strictEqual(es.BTN.excel, 'excel_down');
  assert.strictEqual(es.xlsxQuery({ kind: 'all', pastEx: false, mine: false, dir: 'asc' }, false, '', ''), '/event-schedules/xlsx?kind=all&dir=asc');
  assert.strictEqual(es.xlsxQuery({ kind: 'PT', pastEx: true, mine: true, dir: 'desc' }, true, '2026-12-01', '2026-12-31'),
    '/event-schedules/xlsx?from=2026-12-01&to=2026-12-31&kind=PT&past_ex=1&mine=1&dir=desc');
  assert.ok(es.xlsxQuery({ kind: 'all', mine: true, dir: 'asc' }, false, '', '').indexOf('mine') < 0, '보는 사람이 아니면 mine 없음');
  assert.ok(es.xlsxQuery({ kind: 'all', dir: 'asc' }, true, '2026-12-01', '').indexOf('from=') < 0, '기간은 둘 다 있을 때만');
  assert.ok(es.xlsxQuery({ kind: 'x;drop', dir: 'zz' }, false, '', '').indexOf('kind=all&dir=asc') > 0, '모르는 값은 기본값');
  assert.strictEqual(es.xlsxName("attachment; filename=\"x.xlsx\"; filename*=UTF-8''%EC%A3%BC%EC%9A%94%EC%9D%BC%EC%A0%95_2026-12-12.xlsx", TODAY), '주요일정_2026-12-12.xlsx');
  assert.strictEqual(es.xlsxName('', TODAY), '주요일정_2026-12-07.xlsx');
  assert.strictEqual(es.xlsxName("attachment; filename*=UTF-8''%E0%A4%A", TODAY), '주요일정_2026-12-07.xlsx', '깨진 이름은 기본 이름');
  assert.strictEqual(typeof es.csvText, 'undefined');
  const h = es.bodyHtml({ kind: 'all', pastEx: true }, DATA, TODAY);
  assert.ok(h.indexOf('<button type="button" data-evs-act="xlsx">엑셀 내려받기</button>') > 0);
  assert.ok(SRC.indexOf('root.exporter._download(name, blob') > 0 && SRC.indexOf('xlsxBusy') > 0);
});

test('PT 행사 이름은 제안발표(PT) (기관 상세 4단계 이름과 같게, 서버 코드 값 PT 는 그대로)', function () {
  assert.strictEqual(eh.EVENT_LABEL.PT, '제안발표(PT)');
  assert.strictEqual(eh.STEP_LABEL.PT, '제안발표(PT)');
  const h = es.bodyHtml({ kind: 'all', pastEx: true }, DATA, TODAY);
  assert.ok(h.indexOf('제안발표(PT)') > 0 && h.indexOf('data-evs-ev="PT"') > 0);
  assert.ok(h.indexOf('data-evs-kind="PT"') > 0);
  assert.ok(/<td class="eh-nw">제안발표\(PT\)<\/td>/.test(h), '행사 칸은 줄바꿈 없이');
});

test('칸 값: 참석 글자·부장 부서 줄임(외 n)·수정일자 날짜만·고칠 수 있는 행', function () {
  assert.strictEqual(es.attendText('UNSET'), '-'); assert.strictEqual(es.attendText('PENDING'), '대기'); assert.strictEqual(es.attendText('ATTEND'), '참석'); assert.strictEqual(es.attendText('ABSENT'), '불참'); assert.strictEqual(es.attendText('?'), '—');
  assert.deepStrictEqual(es.deptCell(R2), { text: '지자체영업부 외 2', full: '지자체영업부, IT개발부, 재무부' });
  assert.deepStrictEqual(es.deptCell(ev({ attend_dept_head: 'ATTEND', attend_dept_names: ['재무부'] })), { text: '재무부', full: '재무부' });
  assert.deepStrictEqual(es.deptCell(ev({ attend_dept_head: 'ATTEND' })), { text: '참석', full: '' });
  assert.deepStrictEqual(es.deptCell(ev({ attend_dept_head: 'ABSENT' })), { text: '불참', full: '' });
  assert.deepStrictEqual(es.deptCell(R1), { text: '-', full: '' });
  assert.strictEqual(es.modifiedText('2026-12-05'), '2026-12-05'); assert.strictEqual(es.modifiedText('2026-12-05T10:11:12+09:00'), '2026-12-05');
  assert.strictEqual(es.modifiedText(null), '—'); assert.strictEqual(es.modifiedText('어제'), '—');
  assert.strictEqual(es.isEditable(R1), true); assert.strictEqual(es.isEditable(R3), false); assert.strictEqual(es.isEditable(R5), false);
  // 누가 고치는지만 알린다. 담당 영업 이름(없으면 생략)
  assert.strictEqual(es.noEditReason(R3), '이 행사는 담당 영업(김영희)·그 팀 영업팀장·영업부장이 고칩니다.');
  assert.strictEqual(es.noEditReason(R5), '이 행사는 담당 영업·그 팀 영업팀장·영업부장이 고칩니다.');
});

test('12-08 통합: 보기만 꼬리표 없음, 고칠 수 없는 줄은 Tab 대상 아님, 요약 단추·내 참석만 거르기는 대상 계정만', function () {
  assert.ok(es.isExecCtx({ role: '임원', master: false }) && !es.isExecCtx({ role: '임원', master: true }) && !es.isExecCtx({ role: '영업부장' }) && !es.isExecCtx(null));
  const h = es.bodyHtml({ kind: 'all', pastEx: false }, DATA, TODAY);
  assert.ok(h.indexOf('보기만') < 0 && h.indexOf('수정 불가') < 0);
  assert.ok(h.indexOf('<tr class="evs-plain" data-evs-case="B3" data-evs-ev="FIN_COMMITTEE">') > 0);
  assert.ok(h.indexOf('data-evs-sum') < 0 && h.indexOf('id="evs-mine"') < 0, '영업팀원·팀장');
  const v = es.bodyHtml({ kind: 'all', pastEx: false, viewer: true }, DATA, TODAY);
  assert.ok(v.indexOf('data-evs-sum="B1"') > 0 && v.indexOf('data-evs-sum="B5"') < 0 && v.indexOf('id="evs-mine"') > 0);
});

test('참석 행사만 보기(대표 계정): my_attend 가 ATTEND 인 1건만 남고 대기·불참·미선택은 숨는다', function () {
  const rows = ['ATTEND', 'ABSENT', 'PENDING', 'UNSET'].map(function (c, i) { return ev({ bid_case_id: 'M' + i, attend_field: 'CEO', attend_ceo: c, my_attend: c }); });
  const h = es.bodyHtml({ kind: 'all', pastEx: true, viewer: true, mine: true }, { rows: rows }, TODAY);
  assert.ok(h.indexOf('data-evs-case="M0"') > 0 && h.indexOf('data-evs-case="M1"') < 0 && h.indexOf('data-evs-case="M2"') < 0 && h.indexOf('data-evs-case="M3"') < 0);
  assert.ok(h.indexOf('id="evs-mine" checked> 참석 행사만 보기') > 0 && h.indexOf('건 숨김') < 0 && h.indexOf('행사 1건') > 0);
});

test('PENDING(대기) 보존: 표·부장 칸·수정 창·저장 본문에서 UNSET 으로 바뀌지 않고, 선택지에 - 는 없다', function () {
  const row = ev({ attend_ceo: 'PENDING', attend_exec_head: 'UNSET', attend_dept_head: 'PENDING' });
  assert.deepStrictEqual(es.deptCell(row), { text: '대기', full: '' });
  assert.ok(es.bodyHtml({ kind: 'all', pastEx: true }, { rows: [row] }, TODAY).indexOf('<span class="eh-wait">대기</span>') > 0);
  const p = es.editHtml(row, DATA.dept_options, TODAY);
  assert.ok(/data-evs-att="ceo" data-v="PENDING" aria-pressed="true"/.test(p) && /data-evs-att="dept" data-v="PENDING" aria-pressed="true"/.test(p));
  assert.ok(p.indexOf('data-v="UNSET"') < 0 && p.indexOf('설정 안 함') < 0);
  assert.ok(!/data-evs-att="exec"[^>]*aria-pressed="true"/.test(p), '원래 UNSET 이면 아무것도 눌려 있지 않다');
  const b = es.formToBody({ date: '2026-12-10', ceo: 'PENDING', exec: 'UNSET', dept: 'PENDING' }, row).body;
  assert.deepStrictEqual([b.attend_ceo, b.attend_exec_head, b.attend_dept_head], ['PENDING', 'UNSET', 'PENDING']);
});

test('대표·본부장 내 칸: 고칠 수 있는 줄만 값+연필 단추, 작은 창은 세 선택지, 미선택이면 [저장] 비활성', function () {
  const row = ev({ attend_field: 'CEO', can_edit_my_attend: true, can_edit: false });
  const h = es.bodyHtml({ kind: 'all', pastEx: true, viewer: true }, { rows: [row] }, TODAY);
  assert.ok(h.indexOf('class="att-b1" data-evs-own="B1" data-evs-ev="BOARD"') > 0 && h.split('data-evs-own=').length === 2 && h.indexOf('▾') < 0);
  assert.ok(es.bodyHtml({ kind: 'all', pastEx: true }, { rows: [ev({ attend_field: 'CEO', can_edit_my_attend: false })] }, TODAY).indexOf('data-evs-own') < 0);
  const p = es.ownHtml(row);
  assert.strictEqual(p.split('data-evs-pick=').length, 4);
  assert.ok(p.indexOf('aria-pressed="true"') < 0 && p.indexOf('id="evs-own-save" class="dlg-go" disabled') > 0);
  ['기관', '행사', '날짜', '시간', '장소'].forEach(function (t) { assert.ok(p.indexOf('<dt>' + t + '</dt>') > 0, t); });
  const q = es.ownHtml(ev({ attend_field: 'EXEC_HEAD', attend_exec_head: 'PENDING' }));
  assert.ok(q.indexOf('data-evs-pick="PENDING" aria-pressed="true"') > 0 && q.indexOf('class="dlg-go">') > 0);
});

test('12-12 부장 내 부서 칸: 고칠 수 있는 줄만 부장 칸 단추(부서 이름 유지), 작은 창은 참석·불참 둘, 대기면 [저장] 비활성', function () {
  const row = ev({ attend_field: 'DEPT_HEAD', can_edit_my_attend: true, can_edit: false, attend_dept_head: 'ATTEND', attend_dept_names: ['지자체영업부'], my_attend: 'ATTEND' });
  const h = es.bodyHtml({ kind: 'all', pastEx: true, viewer: true }, { rows: [row] }, TODAY);
  const at = h.indexOf('data-evs-own="B1"');
  assert.ok(at > 0 && h.split('data-evs-own=').length === 2);
  assert.ok(h.indexOf('지자체영업부', at) > at && h.indexOf('</button>', at) > h.indexOf('지자체영업부', at), '단추 안에 부서 이름');
  assert.ok(h.indexOf('<th scope="col" class="evs-mine">부장</th>') > 0);
  assert.ok(h.indexOf('부장 칸을 누르면 참석을 고르는 창이 열립니다.') > 0);
  const off = es.bodyHtml({ kind: 'all', pastEx: true, viewer: true }, { rows: [ev({ attend_field: 'DEPT_HEAD', can_edit_my_attend: false, attend_dept_head: 'ATTEND', attend_dept_names: ['재무부'] })] }, TODAY);
  assert.ok(off.indexOf('data-evs-own') < 0 && off.indexOf('재무부') > 0);
  const p = es.ownHtml(row);
  assert.strictEqual(p.split('data-evs-pick=').length, 3);
  assert.ok(p.indexOf('data-evs-pick="PENDING"') < 0 && p.indexOf('data-evs-pick="ATTEND" aria-pressed="true"') > 0 && p.indexOf('부장 참석(내 부서)') > 0);
  assert.ok(p.indexOf('목록에서 사라지고') < 0, '범위 안 줄에는 범위 밖 안내 없음');
  const w = es.ownHtml(ev({ attend_field: 'DEPT_HEAD', my_attend: 'PENDING', in_scope: false }));
  assert.ok(w.indexOf('aria-pressed="true"') < 0 && w.indexOf('id="evs-own-save" class="dlg-go" disabled') > 0);
  assert.ok(w.indexOf('담당 범위 밖') < 0 && w.indexOf('목록에서 사라지고') < 0, '범위 밖 줄이어도 안내 문장 없음(12-13: 빠져도 목록에 남는다)');
  assert.ok(SRC.indexOf('es.ownChoices(row.attend_field).indexOf(attend) < 0') > 0, '저장 전 선택지 대조');
});

test('조회 기간: 빈 값·역순·366일 초과는 안내, 처음 조회는 파라미터 없음, 칸에는 응답 from·to', function () {
  assert.ok(es.rangeError('', '2026-12-31') && es.rangeError('2026-12-31', '2026-12-01') && es.rangeError('2026-01-01', '2027-01-03'));
  assert.strictEqual(es.rangeError('2026-01-01', '2027-01-02'), '');
  assert.strictEqual(es.listUrl(null), '/event-schedules');
  assert.strictEqual(es.listUrl({ from: '2026-01-01', to: '2026-02-01' }), '/event-schedules?from=2026-01-01&to=2026-02-01');
  const h = es.bodyHtml({ kind: 'all', pastEx: true }, DATA, TODAY);
  assert.ok(h.indexOf('id="evs-from" aria-label="시작일" value="2026-11-06"') > 0 && h.indexOf('id="evs-to" aria-label="종료일" value="2027-04-06"') > 0);
});

test('표 마크업: 열 이름(고치기·마지막 변경 없음)·행 더블클릭용 속성·미기입·부장 칸 title·범위 밖 줄은 누를 수 없음', function () {
  const h = es.bodyHtml({ kind: 'all', pastEx: false }, DATA, TODAY);
  ['날짜', '시간', '행사', '기관', '장소', '참석', '대표', '본부장', '부장', '수정일자'].forEach(function (t) { assert.ok(h.indexOf('>' + t + '<') > 0, t); });
  assert.ok(h.indexOf('고치기') < 0 && h.indexOf('마지막 변경') < 0);
  assert.ok(h.indexOf('colspan="3"') > 0);
  assert.ok(h.indexOf('data-evs-case="B1" data-evs-ev="BOARD" tabindex="0" aria-keyshortcuts="Enter"') > 0);
  assert.ok(h.indexOf('class="rs-chip none">미기입<') > 0, '시각·장소가 비면 미기입');
  assert.ok(h.indexOf('class="rs-chip none">확인 필요<') > 0 && h.indexOf('class="rs-chip none">미정<') < 0 && h.indexOf('날짜 없음') < 0, '날짜 없는 행은 확인 필요');
  const tbdH = es.bodyHtml({ kind: 'all', pastEx: true }, { rows: [ev({ plan_date: null, tbd: true })] }, TODAY);
  assert.ok(tbdH.indexOf('class="rs-chip none">확인 필요<') > 0 && tbdH.indexOf('class="rs-chip none">미정<') < 0, '미정 체크한 행사도 확인 필요');
  assert.ok(h.indexOf('title="지자체영업부, IT개발부, 재무부" aria-label="참석 부서 지자체영업부, IT개발부, 재무부"') > 0, '여러 부서는 전체를 title·aria-label 로');
  assert.ok(h.indexOf('지자체영업부 외 2') > 0 && h.indexOf('2026-12-05') > 0);
  assert.ok(h.indexOf('지남') > 0, '지난 행사를 포함하면 날짜 칸에 지남');
  assert.ok(/<tr class="evs-plain" data-evs-case="B3"[^>]*>/.test(h) && !/data-evs-case="B3"[^>]*tabindex/.test(h), '고칠 수 없는 행');
  assert.ok(/<tr class="evs-out[^"]*">/.test(h) && h.indexOf('data-evs-case="B5"') < 0, '범위 밖 줄은 열 수 있는 속성이 없다');
  assert.ok(h.indexOf('행을 더블클릭하거나 행에서 Enter') > 0);
  assert.ok(h.indexOf('<button type="button" data-evs-case') < 0, '고치기 단추 없음');
});

test('거르기: 지난 행사 제외(기본)·종류 단추·빈 표 9열 1행·거르기 지우기', function () {
  const h = es.bodyHtml({ kind: 'all', pastEx: true }, DATA, TODAY);
  assert.ok(h.indexOf('id="evs-pastex" checked') > 0 && h.indexOf('건 숨김') < 0);
  assert.ok(h.indexOf('data-evs-case="B3"') < 0, '지난 행사 숨김');
  assert.ok(h.indexOf('행사 4건') > 0);
  const only = es.bodyHtml({ kind: 'PT', pastEx: true }, DATA, TODAY);
  assert.ok(only.indexOf('data-evs-case="B2"') > 0 && only.indexOf('data-evs-case="B1"') < 0 && only.indexOf('aria-pressed="true"') > 0);
  const none = es.bodyHtml({ kind: 'BIZ_COMMITTEE', pastEx: true }, DATA, TODAY);
  assert.ok(none.indexOf('<thead>') > 0 && none.indexOf('class="tb-empty') > 0 && none.indexOf('<td colspan="10">') > 0 && none.indexOf('data-evs-act="clear"') < 0 && none.indexOf('거르기 지우기') < 0, '0건 줄은 문구만 — 거르기 지우기 단추 없음(사용자 12-14)');
  assert.ok(none.indexOf('고른 조건에 맞는 행사가 없습니다.') > 0 && none.indexOf('tb-empty-note') < 0, '문구는 빈 줄 안');
  const plain = es.bodyHtml({ kind: 'all', pastEx: false }, { rows: [], scope: null }, TODAY);
  assert.ok(plain.indexOf('class="tb-empty') > 0 && plain.indexOf('data-evs-act="clear"') < 0, '거르기가 없으면 풀기 단추도 없다');
  assert.ok(es.bodyHtml({ kind: 'all', pastEx: true }, Object.assign({}, DATA, { truncated: true }), TODAY).indexOf('행사가 많아 일부만 보입니다') > 0);
});

test('이스케이프: 장소·기관·메모의 태그는 글자로만(보안 N8), null 글자 없음', function () {
  const evil = ev({ institution_name: '<img src=x onerror=1>', place: '<img src=x onerror=1>', memo: '"><script>x</script>', start_time: '<b>9</b>', assignee_names: ['<i>'] });
  const h = es.bodyHtml({ kind: 'all', pastEx: true }, { rows: [evil], scope: null }, TODAY);
  assert.ok(h.indexOf('<img') < 0 && h.indexOf('<script') < 0 && h.indexOf('<b>9') < 0 && h.indexOf('<i>') < 0);
  assert.ok(h.indexOf('&lt;img src=x onerror=1&gt;') > 0, '장소가 글자로 보인다');
  const pop = es.editHtml(evil, [], TODAY);
  assert.ok(pop.indexOf('<img') < 0 && pop.indexOf('<script') < 0 && pop.indexOf('<b>9') < 0);
  const nul = es.bodyHtml({ kind: 'all', pastEx: true }, { rows: [ev({ institution_name: null, place: null })], scope: null }, TODAY);
  assert.ok(nul.indexOf('null') < 0 && nul.indexOf('undefined') < 0);
  const odd = es.bodyHtml({ kind: 'all', pastEx: true }, { rows: [ev({ bid_case_id: '"><x', institution_name: '이상' })], scope: null }, TODAY);
  assert.ok(odd.indexOf('data-evs-case') < 0, '모양이 틀린 건 번호는 열 수 있는 행으로 만들지 않는다');
});

test('수정 팝업 마크업: 예정 날짜 칸·시각·[취소][저장] 순서·세 값 단추·부서 체크·메모', function () {
  const p = es.editHtml(R2, DATA.dept_options, TODAY);
  assert.ok(p.indexOf('날짜는 기관 상세에서 고칩니다.') < 0 && p.indexOf('<label class="evs-fl" for="evs-date">예정 날짜</label>') > 0);
  assert.ok(p.indexOf('<input type="date" id="evs-date" value="2026-12-12">') > 0);
  assert.ok(p.indexOf('id="evs-tbd"') < 0, 'PT 는 미정 체크가 없다');
  assert.ok(p.indexOf('id="evs-date"') < p.indexOf('id="evs-time"'));
  assert.ok(p.indexOf('id="evs-time"') > 0 && p.indexOf('<option value="14" selected>14</option>') > 0 && p.indexOf('<option value="00" selected>00</option>') > 0 && p.indexOf('id="evs-place"') > 0 && p.indexOf('maxlength="100"') > 0);
  assert.ok(p.indexOf('id="evs-time"') < p.indexOf('id="evs-cancel"'), '첫 입력 칸이 [취소]보다 앞');
  assert.ok(p.indexOf('id="evs-cancel"') < p.indexOf('id="evs-save"'), '[취소][저장] 순서');
  assert.ok(/data-evs-att="ceo" data-v="ATTEND" aria-pressed="true"/.test(p) && /data-evs-att="exec" data-v="ABSENT" aria-pressed="true"/.test(p) && /data-evs-att="dept" data-v="ATTEND" aria-pressed="true"/.test(p));
  assert.ok(/data-evs-att="ceo" data-v="PENDING" aria-pressed="false"/.test(p) && p.indexOf('data-v="UNSET"') < 0);
  assert.ok(p.indexOf('name="evs-dept" value="D1" checked') > 0 && p.indexOf('name="evs-dept" value="D3" checked') > 0 && p.indexOf('disabled') < 0);
  assert.ok(p.indexOf('id="evs-memo"') > 0 && p.indexOf('maxlength="500"') > 0 && p.indexOf('>메모</textarea>') > 0);
  const q = es.editHtml(R1, DATA.dept_options, TODAY);
  assert.ok(q.indexOf('name="evs-dept" value="D1" disabled') > 0, '부장이 참석이 아니면 부서 체크는 잠긴다');
  assert.ok(q.indexOf('role="dialog"') > 0 && q.indexOf('aria-modal="true"') > 0 && q.indexOf('aria-labelledby="evs-edit-t"') > 0);
  // 10: 연도 포함 날짜, 11: 자리표시, 4: 부서 안내(부장 참석 아니면 보임, 참석이면 hidden)
  assert.ok(p.indexOf('placeholder="예: 14:30"') < 0 && p.indexOf('type="time"') < 0 && p.indexOf('aria-label="시작 시각 시"') > 0 && p.indexOf('aria-label="시작 시각 분"') > 0);
  assert.ok(/id="evs-dept-hint">부장 참석을 고르면 부서를 고를 수 있습니다/.test(q) && /id="evs-dept-hint" hidden>/.test(p));
});

test('시작 시각 시·분 select(12-14): 24시 00~23, 분 10분 단위 + 기존 값의 분 보존, 빈 값 허용, HH:mm 형식', function () {
  const h = es.timeSelectHtml('');
  assert.ok(h.indexOf('<option value="">시</option>') > 0 && h.indexOf('<option value="">분</option>') > 0 && h.indexOf('selected') < 0);
  assert.strictEqual((h.match(/<option value="\d\d"/g) || []).length, 24 + 6);
  assert.ok(h.indexOf('<option value="23">23</option>') > 0 && h.indexOf('<option value="24"') < 0);
  const k = es.timeSelectHtml('09:15');
  assert.ok(k.indexOf('<option value="09" selected>09</option>') > 0 && k.indexOf('<option value="15" selected>15</option>') > 0, '목록에 없는 분도 옵션으로 보존');
  assert.deepStrictEqual(es.timeParts('9:5'), { h: '', m: '' });
  assert.deepStrictEqual(es.timeParts('23:50'), { h: '23', m: '50' });
  assert.ok(es.timeSelectHtml('14:30', ' disabled').match(/disabled/g).length === 2);
  // 보내는 값: 시·분을 이은 HH:mm 이 서버 TIME 정규식(00:00~23:59)과 같은 틀로 검사된다
  const base = { date: '', tbd: true, dateBad: false, place: '', ceo: 'UNSET', exec: 'UNSET', dept: 'UNSET', depts: [], memo: '' };
  const ok = es.formToBody(Object.assign({}, base, { time: '14:30' }), ev({ event_cd: 'CEREMONY' }));
  assert.ok(ok.ok && ok.body.start_time === '14:30');
  const none = es.formToBody(Object.assign({}, base, { time: '' }), ev({ event_cd: 'CEREMONY' }));
  assert.ok(none.ok && none.body.start_time === null, '시·분이 모두 비면 시간 없음');
  const half = es.formToBody(Object.assign({}, base, { time: '14:' }), ev({ event_cd: 'CEREMONY' }));
  assert.ok(!half.ok && half.errors.time === es.TIME_MSG, '시만 고르면 오류');
  assert.strictEqual(es.formToBody(Object.assign({}, base, { time: ':30' }), ev({ event_cd: 'CEREMONY' })).errors.time, es.TIME_MSG, '분만 고르면 오류');
  const mo = es.timeSelectHtml('09:15').match(/<option value="\d\d"[^>]*>\d\d<\/option>/g).map(function (s) { return s.replace(/<[^>]*>/g, ''); }).slice(24);
  assert.deepStrictEqual(mo, ['00', '10', '15', '20', '30', '40', '50'], '분 옵션 순서(기존 값 포함)');
  assert.ok(/\.tsel \.dlg-ferr \{[^}]*order:\s*9/.test(fs.readFileSync(require('path').join(__dirname, '..', 'index.html'), 'utf8')), '오류 줄은 시·분 아래(order:9)');
});

test('시각 오류 표시(P2): 빈 select 에 invalid, 오류 문장은 두 select 모두 describedby, 해제는 어느 쪽 change 든 둘 다', function () {
  assert.ok(/n = !hh\.value \? hh : \(mm && !mm\.value \? mm : hh\)/.test(SRC), '시 비면 시, 시 찼고 분 비면 분, 둘 다 찼으면 시(focusField 와 같은 순서)');
  assert.ok(/other\.setAttribute\('aria-describedby', root\.dlg\.mergeDescribedBy\(other\.getAttribute\('aria-describedby'\), n\.dataset\.dlgErr\)\)/.test(SRC), '다른 쪽 select 도 오류 문장을 describedby 로');
  assert.ok(/\[hh, mm\]\.forEach\(function \(s\) \{[^]*?addEventListener\('change', function \(\) \{ clearTimeError\(ov\); \}\)/.test(SRC), '시·분 어느 쪽 change 든 둘 다 해제');
});

test('탈락 마무리 협약식 줄(lost_finished): 수정 창의 입력·저장이 모두 disabled·aria-disabled·title, 다른 행은 그대로, 409 LOST_FINISHED는 서버 글(12-14)', function () {
  const lost = ev({ event_cd: 'CEREMONY', lost_finished: true, attend_dept_head: 'ATTEND', attend_dept_cds: ['D1'], attend_dept_names: ['지자체영업부'] });
  const p = es.editHtml(lost, DATA.dept_options, TODAY);
  assert.ok(/id="evs-date"[^>]*disabled aria-disabled="true" title="탈락으로 마침"/.test(p));
  assert.ok(/id="evs-time-h"[^>]*disabled aria-disabled="true"/.test(p) && /id="evs-time-m"[^>]*disabled aria-disabled="true"/.test(p) && /id="evs-place"[^>]*disabled/.test(p) && /id="evs-memo"[^>]*disabled/.test(p));
  assert.ok(/id="evs-save" class="dlg-go" disabled aria-disabled="true" title="탈락으로 마침"/.test(p));
  assert.ok(/data-evs-att="ceo" data-v="ATTEND" aria-pressed="[a-z]+" disabled/.test(p) && /name="evs-dept" value="D1" checked disabled/.test(p));
  assert.ok(/id="evs-cancel"(?![^>]*disabled)/.test(p), '[취소]는 열려 있다');
  assert.strictEqual(es.dateDisabled(lost, false), true);
  const normal = es.editHtml(ev({ event_cd: 'CEREMONY' }), DATA.dept_options, TODAY);
  assert.ok(normal.indexOf('탈락으로 마침') < 0 && /id="evs-save" class="dlg-go">/.test(normal), '탈락 마무리가 아닌 협약식은 그대로');
  assert.ok(es.editHtml(ev({ lost_finished: false }), DATA.dept_options, TODAY).indexOf('탈락으로 마침') < 0);
  assert.strictEqual(es.conflictMsg('LOST_FINISHED', '서버 글입니다.'), '서버 글입니다.');
  assert.strictEqual(es.conflictMsg('LOST_FINISHED', ''), es.LOST_MSG);
  assert.strictEqual(es.conflictMsg('STALE_EVENT', '서버 글'), es.STALE_MSG);
});

test('6: 부서 목록에 없는 저장된 부서는 체크한 채 (사용 안 함)으로 남는다 — 이름은 개수가 같을 때만 쓴다', function () {
  const same = ev({ attend_dept_head: 'ATTEND', attend_dept_cds: ['D1', 'OLD'], attend_dept_names: ['지자체영업부', '옛부서'] });
  const p = es.editHtml(same, DATA.dept_options, TODAY);
  assert.ok(p.indexOf('name="evs-dept" value="OLD" checked> 옛부서 (사용 안 함)') > 0);
  assert.ok(p.indexOf('name="evs-dept" value="D1" checked') > 0);
  const fewer = ev({ attend_dept_head: 'ATTEND', attend_dept_cds: ['D1', 'OLD'], attend_dept_names: ['지자체영업부'] });
  assert.ok(es.editHtml(fewer, DATA.dept_options, TODAY).indexOf('value="OLD" checked> OLD (사용 안 함)') > 0, '이름이 어긋나면 코드를 보인다');
  const bad = ev({ attend_dept_head: 'ATTEND', attend_dept_cds: ['"><x'], attend_dept_names: [] });
  assert.ok(es.editHtml(bad, DATA.dept_options, TODAY).indexOf('<x') < 0, '모양이 틀린 코드는 그리지 않는다');
  assert.strictEqual(es.formToBody({ date: '2026-12-10', time: '', dept: 'ATTEND', depts: ['D1', 'OLD'] }, same).body.attend_dept_cds.join(','), 'D1,OLD', '그대로 저장 본문에 실린다');
});

test('입력 검증·PUT 본문: 통째로 보내고 base_rev 포함, 시각·장소·메모·부서 규칙', function () {
  const f = { date: '2026-12-12', time: ' 14:30 ',place: ' 본점 ', ceo: 'ATTEND', exec: 'UNSET', dept: 'ATTEND', depts: ['D1', 'D2'], memo: ' 안내\r\n둘째 ' };
  const v = es.formToBody(f, R2);
  assert.strictEqual(v.ok, true);
  assert.deepStrictEqual(v.body, { start_time: '14:30', place: '본점', attend_ceo: 'ATTEND', attend_exec_head: 'UNSET', attend_dept_head: 'ATTEND', attend_dept_cds: ['D1', 'D2'], memo: '안내\n둘째', base_rev: 2, plan_date: '2026-12-12', tbd: false, plan_base_rev: 0 });
  const empty = es.formToBody({ date: '2026-12-10', time: '',place: '', ceo: 'x', exec: '', dept: 'ABSENT', depts: ['D1'], memo: '' }, R1);
  assert.deepStrictEqual(empty.body, { start_time: null, place: null, attend_ceo: 'UNSET', attend_exec_head: 'UNSET', attend_dept_head: 'ABSENT', attend_dept_cds: [], memo: null, base_rev: 0, plan_date: '2026-12-10', tbd: false, plan_base_rev: 0 });
  assert.ok(es.formToBody({ time: '24:00', dept: 'UNSET' }, R1).errors.time);
  assert.ok(es.formToBody({ time: '9:5', dept: 'UNSET' }, R1).errors.time);
  assert.ok(es.formToBody({ time: '', place: 'a\nb', dept: 'UNSET' }, R1).errors.place);
  assert.ok(es.formToBody({ time: '', place: new Array(102).join('가'), dept: 'UNSET' }, R1).errors.place);
  assert.ok(es.formToBody({ time: '', memo: new Array(502).join('가'), dept: 'UNSET' }, R1).errors.memo);
  assert.ok(es.formToBody({ time: '', dept: 'ATTEND', depts: [] }, R1).errors.dept);
  assert.strictEqual(es.formToBody({ date: '2026-12-10', time: '', dept: 'ATTEND', depts: ['D1'] }, R1).ok, true);
  assert.strictEqual(es.formToBody({ date: '2026-12-10', time: '23:59',place: new Array(101).join('가'), dept: 'UNSET' }, R1).ok, true, '100자는 통과');
});

test('예정 날짜 본문: 날짜 없는 행은 세 키 없음·있는 행은 늘 보냄·지우면 오류·미정은 null', function () {
  const keys = ['plan_date', 'tbd', 'plan_base_rev'];
  const none = es.formToBody({ date: '', tbd: false, place: '본점', dept: 'UNSET' }, ev({ event_cd: 'RATE_PRE', plan_date: null, plan_base_rev: 0 }));
  assert.strictEqual(none.ok, true);
  keys.forEach(function (k) { assert.ok(!(k in none.body), k); });
  const has = ev({ plan_base_rev: 3 });
  const same = es.formToBody({ date: '2026-12-10', tbd: false, time: '10:00', dept: 'UNSET' }, has).body;
  assert.deepStrictEqual([same.plan_date, same.tbd, same.plan_base_rev], ['2026-12-10', false, 3]);
  assert.strictEqual(es.formToBody({ date: '', tbd: false, dept: 'UNSET' }, has).errors.date, es.DATE_REQ_MSG);
  const tbd = es.formToBody({ date: '', tbd: true, dept: 'UNSET' }, has).body;
  assert.deepStrictEqual([tbd.plan_date, tbd.tbd, tbd.plan_base_rev], [null, true, 3]);
  assert.strictEqual(es.formToBody({ date: '', tbd: false, dept: 'UNSET' }, ev({ plan_date: null, tbd: true })).errors.date, es.DATE_REQ_MSG, '미정을 풀고 비우면 오류');
  assert.strictEqual(es.formToBody({ date: '', dateBad: true, dept: 'UNSET' }, ev({ plan_date: null })).errors.date, es.DATE_REQ_MSG, '적다 만 날짜는 조용히 버리지 않는다');
});

test('예정 날짜 본문: 날짜 없는 위원회 행에서 미정만 체크하면 세 키를 보낸다', function () {
  const v = es.formToBody({ date: '', tbd: true, dept: 'UNSET' }, ev({ event_cd: 'FIN_COMMITTEE', plan_date: null }));
  assert.strictEqual(v.ok, true);
  assert.deepStrictEqual([v.body.plan_date, v.body.tbd, v.body.plan_base_rev], [null, true, 0]);
});

test('날짜 저장 뒤 안내: 새 날짜가 조회 기간의 첫날·끝날이면 기간 밖이 아니다', function () {
  const v = { from: '2026-11-06', to: '2027-04-06', today: TODAY, pastEx: false };
  [v.from, v.to].forEach(function (d) { assert.strictEqual(es.dateSavedNote('가', { plan_date: d }, v).keep, false, d); });
});

test('can_edit_date=false: 날짜·미정은 처음 값을 보이며 꺼지고 세 키를 보내지 않는다', function () {
  const row = ev({ can_edit_date: false, plan_base_rev: 2 });
  const p = es.editHtml(row, DATA.dept_options, TODAY);
  assert.ok(p.indexOf('<input type="date" id="evs-date" value="2026-12-10" disabled>') > 0);
  assert.ok(p.indexOf('id="evs-tbd" aria-label="예정 날짜 미정" disabled>') > 0);
  assert.strictEqual(es.dateDisabled(row, false), true, '미정 해제가 켜지 않는다');
  assert.strictEqual(es.dateDisabled(R1, false), false); assert.strictEqual(es.dateDisabled(R1, true), true);
  const body = es.formToBody({ date: '2026-12-10', tbd: false, place: '본점', dept: 'UNSET' }, row).body;
  ['plan_date', 'tbd', 'plan_base_rev'].forEach(function (k) { assert.ok(!(k in body), k); });
  assert.strictEqual(body.place, '본점');
  const t = es.editHtml(ev({ plan_date: null, tbd: true }), [], TODAY);
  assert.ok(t.indexOf('<input type="date" id="evs-date" value="" disabled>') > 0 && t.indexOf('aria-label="예정 날짜 미정" checked> 미정') > 0);
});

test('날짜 거부·충돌 문구: 이사회 담당 아님·결과 등록은 팝업에, STALE_PLAN·첫 날짜는 다시 불러오기', function () {
  const row = ev({ plan_date: '2026-12-20' });
  const a = es.dateBlockMsg(403, 'BOARD_DATE_ASSIGNEE_ONLY', row);
  assert.ok(a.indexOf('담당 영업(김영희)만') > 0 && a.indexOf('처음 값 2026-12-20(일)로 되돌리면') > 0);
  assert.ok(es.dateBlockMsg(403, 'BOARD_DATE_ASSIGNEE_ONLY', ev({ assignee_names: [], plan_date: null, tbd: true })).indexOf('담당 영업만 바꿀 수 있습니다. 날짜를 처음 값 미정으로') > 0);
  assert.ok(es.dateBlockMsg(409, 'RESULT_SET', row).indexOf('의결 결과가 등록되어') > 0);
  assert.strictEqual(es.dateBlockMsg(403, '', row), ''); assert.strictEqual(es.dateBlockMsg(409, 'STALE_PLAN', row), '');
  assert.strictEqual(es.conflictMsg('STALE_PLAN', '서버글'), es.STALE_PLAN_MSG);
  assert.strictEqual(es.conflictMsg('FIRST_DATE_ELSEWHERE', ''), es.FIRST_DATE_MSG);
  assert.strictEqual(es.conflictMsg('STALE_EVENT', '서버글'), es.STALE_MSG);
  assert.strictEqual(es.conflictMsg('CASE_CLOSED', '끝난 건'), '끝난 건');
  ['BAD_DATE', 'DATE_REQUIRED', 'TBD_NOT_ALLOWED'].forEach(function (c) { assert.strictEqual(es.fieldOfCode(c), 'date', c); });
  assert.strictEqual(es.fieldMsg('DATE_REQUIRED', '서버글'), es.DATE_REQ_MSG);
  assert.strictEqual(es.fieldMsg('BAD_DATE', '서버글'), '서버글'); assert.strictEqual(es.fieldMsg('BAD_DATE', ''), es.BAD_DATE_MSG);
});

test('날짜 저장 뒤 안내·응답 합치기·PT/협약식 0건 문구', function () {
  const v = { from: '2026-11-06', to: '2027-04-06', today: TODAY, pastEx: true };
  assert.deepStrictEqual(es.dateSavedNote('가 이사회', { plan_date: '2026-12-27' }, v), { text: '가 이사회 일정을 저장했습니다. 예정 날짜를 12월 27일(일)로 바꿨습니다.', keep: false });
  assert.ok(es.dateSavedNote('가', { plan_date: null, tbd: true }, v).text.indexOf('미정으로') > 0);
  const out = es.dateSavedNote('가', { plan_date: '2027-05-05' }, v);
  assert.ok(out.keep && out.text.indexOf('조회 기간(2026-11-06 ~ 2027-04-06) 밖의 날짜(2027-05-05)로 옮겨') > 0);
  const past = es.dateSavedNote('가', { plan_date: '2026-12-01' }, v);
  assert.ok(past.keep && past.text.indexOf('지난 날') > 0);
  assert.strictEqual(es.dateSavedNote('가', { plan_date: '2026-12-01' }, Object.assign({}, v, { pastEx: false })).keep, false);
  const merged = es.applySaved(R1, { plan_date: null, tbd: true, plan_base_rev: 4 }, true);
  assert.deepStrictEqual([merged.plan_date, merged.tbd, merged.plan_base_rev], [null, true, 4]);
  const empty = function (kind) { return es.bodyHtml({ kind: kind, pastEx: true }, { rows: [] }, TODAY); };
  assert.ok(empty('PT').indexOf('날짜가 정해진 제안발표(PT)가 없습니다.') > 0);
  assert.ok(empty('CEREMONY').indexOf('날짜가 정해진 협약식이 없습니다.') > 0);
  assert.ok(empty('BOARD').indexOf('고른 조건에 맞는 행사가 없습니다.') > 0);
});

test('서버 오류 코드 → 칸, 저장 응답 합치기(입력 불변)', function () {
  assert.strictEqual(es.fieldOfCode('BAD_TIME'), 'time'); assert.strictEqual(es.fieldOfCode('BAD_PLACE'), 'place'); assert.strictEqual(es.fieldOfCode('BAD_MEMO'), 'memo');
  assert.strictEqual(es.fieldOfCode('BAD_ATTEND'), 'dept'); assert.strictEqual(es.fieldOfCode('BAD_DEPT'), 'dept'); assert.strictEqual(es.fieldOfCode('BAD_VALUE'), 'generic'); assert.strictEqual(es.fieldOfCode(''), 'generic');
  const out = es.applySaved(R1, { base_rev: 1, start_time: '10:00', place: '본점', attend_ceo: 'ATTEND', attend_exec_head: 'UNSET', attend_dept_head: 'UNSET', attend_dept_cds: [], attend_dept_names: [], memo: null, modified_on: '2026-12-07', bid_case_id: 'HACK' });
  assert.strictEqual(out.base_rev, 1); assert.strictEqual(out.start_time, '10:00'); assert.strictEqual(out.modified_on, '2026-12-07'); assert.strictEqual(out.bid_case_id, 'B1');
  assert.strictEqual(R1.base_rev, 0); assert.strictEqual(R1.start_time, null);
  assert.strictEqual(es.applySaved(R1, null).place, null);
  // 9: 바뀐 내용이 없거나(saved:false) 수정일이 null 이면 기존 수정일을 지킨다
  const had = ev({ modified_on: '2026-12-05' });
  assert.strictEqual(es.applySaved(had, { base_rev: 3, modified_on: null }, true).modified_on, '2026-12-05');
  assert.strictEqual(es.applySaved(had, { base_rev: 3, modified_on: '2026-12-07' }, false).modified_on, '2026-12-05');
  assert.strictEqual(es.applySaved(had, { base_rev: 3, modified_on: '2026-12-07' }, true).modified_on, '2026-12-07');
  assert.strictEqual(es.applySaved(had, { base_rev: 3, modified_on: '2026-12-07' }).modified_on, '2026-12-07');
});

test('오류 마크업: 403·401 은 일반 안내, 그 밖은 사유 + [다시 불러오기], 서버 글은 쓰지 않음', function () {
  assert.ok(es.errorHtml({ code: 403 }).indexOf('볼 수 있습니다') > 0 && es.errorHtml({ code: 403 }).indexOf('data-evs-act') < 0);
  assert.ok(es.errorHtml({ code: 401 }).indexOf('로그인한 뒤') > 0);
  const e500 = es.errorHtml({ code: 500, message: '<b>서버글</b>' });
  assert.ok(e500.indexOf('서버 오류(500)입니다') > 0 && e500.indexOf('data-evs-act="retry"') > 0 && e500.indexOf('서버글') < 0);
  assert.ok(es.errorHtml({ code: 0 }).indexOf('서버에 연결되지 않았습니다') > 0);
  assert.ok(es.errorHtml({ code: 200, parse: true }).indexOf('서버 응답을 읽지 못했습니다') > 0 && es.errorHtml({ code: 200, parse: true }).indexOf('오류 200') < 0);
  assert.strictEqual(es.STALE_MSG, '일정을 저장하지 못했습니다. 다른 사람이 먼저 이 행사를 고쳤습니다. 새로 불러온 목록에서 다시 고치세요.');
  assert.strictEqual(es.SAVE_FAIL_MSG, '일정을 저장하지 못했습니다. 서버에 연결되지 않았습니다. 잠시 뒤 [저장]을 다시 누르세요.');
  assert.strictEqual(es.UNAUTH_MSG, '일정을 저장하지 못했습니다. 로그인이 끝났습니다. 다시 로그인한 뒤 고치세요.');
  assert.strictEqual(es.FORBID_MSG, '일정을 저장하지 못했습니다. 이 행사를 고칠 권한이 없습니다. 담당 영업·그 팀 영업팀장·그 부서 영업부장에게 고쳐 달라고 하세요.');
  assert.strictEqual(es.TIME_MSG, '시작 시각의 시와 분을 모두 고르세요.');
  assert.strictEqual(es.formToBody({ time: '24:00', dept: 'UNSET' }, R1).errors.time, es.TIME_MSG);
});

test('7: 저장 중에는 닫기를 막고(Esc·바깥 클릭·[취소]) [저장] 은 저장 중…·aria-busy, 오류로 닫힌 뒤 행으로 포커스, 404 는 다시 불러옴', function () {
  assert.ok(/root\.dlg\.requestClose = guard/.test(SRC) && /if \(o === ov && cur\.saving\) return;/.test(SRC), 'requestClose 를 저장 동안만 감싼다');
  assert.ok(/root\.dlg\.requestClose === guard\) root\.dlg\.requestClose = origClose/.test(SRC), '응답 때 되돌린다');
  assert.ok(SRC.indexOf("sv.textContent = '저장 중…'") > 0 && SRC.indexOf("sv.setAttribute('aria-busy', 'true')") > 0 && SRC.indexOf("sv.textContent = '저장'") > 0);
  assert.ok(/r\.code === 404\) \{[\s\S]{0,200}load\(es\.BTN\.refresh(, \{ quiet: true \})?\)/.test(SRC), '404 는 목록을 다시 불러온다');
  assert.ok(/pendingFocus = \{ bid: cur\.bid, ev: cur\.ev \}/.test(SRC) && SRC.indexOf('restoreFocus();') > 0);
  assert.ok(/input\[name="evs-dept"\]:not\(:disabled\)/.test(SRC), '부서 오류는 첫 쓸 수 있는 체크박스로 포커스');
  assert.ok(/es\.applySaved\(x, r\.data\.event, r\.data\.saved\)/.test(SRC));
});

test('조용한 새로고침: 저장 뒤에만 quiet, 표를 지우지 않고(g.data·view 유지) 계정·seq 가드와 포커스 복원은 그대로', function () {
  assert.ok(/function load\(button, opts\)/.test(SRC), 'load 가 opts 를 받는다');
  assert.ok(/const quiet = !!\(opts && opts\.quiet\) && !!G && G\.who === whoNow\(\) && !!G\.data && S\.view === 'ok';/.test(SRC), '같은 계정·표가 떠 있을 때만 quiet');
  assert.ok(/if \(!quiet\) \{ g\.data = null; S\.view = 'loading'; S\.err = null; paint\(\); \}/.test(SRC), 'quiet 이면 지우지도 로딩 표시도 하지 않는다');
  assert.ok(/if \(my !== seq \|\| !host \|\| g !== G\) return;/.test(SRC), 'seq·계정 가드 유지');
  assert.ok(/paint\(\);\s*restoreFocus\(\);/.test(SRC), '표 교체 뒤 포커스 복원');
  const q = SRC.match(/load\(es\.BTN\.refresh, \{ quiet: true \}\)/g) || [];
  assert.strictEqual(q.length, 5, '저장 직후 5곳(내 참석 reload·수정 저장 4곳)만 quiet');
  assert.ok(/id === 'evs-refresh'\) \{ load\(es\.BTN\.refresh\); return; \}/.test(SRC) && /act === 'retry'\) \{ load\(es\.BTN\.refresh\); return; \}/.test(SRC), '수동 새로 고침·다시 불러오기는 로딩 표시 유지');
  assert.ok(/load\(es\.BTN\.tab\)/.test(SRC), '탭 열기는 로딩 표시 유지');
});

test('eventsched.js 소스: alert·confirm 없음, 서버 글을 innerHTML 로 쓰지 않음, 저장은 PUT + 화면·버튼 머리글, 공통 창(dlg) 사용', function () {
  assert.ok(!/\balert\s*\(/.test(SRC) && !/\bconfirm\s*\(/.test(SRC));
  assert.ok(!/innerHTML\s*=\s*[^;]*\.(message|detail)/.test(SRC));
  assert.ok(SRC.indexOf("'X-Screen-Id'") > 0 && SRC.indexOf("'X-Button-Id'") > 0);
  assert.ok(SRC.indexOf("'/event-schedules'") > 0 && SRC.indexOf("send('PUT'") > 0 && SRC.indexOf("'/bidcases/'") > 0);
  assert.ok(SRC.indexOf('root.dlg.open(ov') > 0 && SRC.indexOf('isDirty') > 0 && SRC.indexOf('root.dlg.line') > 0);
  assert.ok(SRC.indexOf('Malgun') < 0);
  assert.ok(/e\.key !== 'Enter'/.test(SRC) && /addEventListener\('dblclick'/.test(SRC), '더블클릭·Enter 로 열기');
});

test('app.js·index.html 연결: showSoon 분기·해제·계정 변경·resetScreens, #evs-root 한 개, 스크립트 순서, CSS 블록 규칙', function () {
  assert.ok(APP.indexOf('root.nav.EXEC_EVENTS_ID') > 0 && APP.indexOf("document.getElementById('evs-root')") > 0 && APP.indexOf('root.eventsched.mount(evsEl)') > 0);
  assert.ok(/if \(tab !== 'soon' && root\.eventsched && root\.eventsched\.unmount\) root\.eventsched\.unmount\(\);/.test(APP));
  assert.ok(APP.indexOf('root.eventsched.onProfileChange()') > 0);
  assert.ok(/root\.eventsched && root\.eventsched\.unmount\) root\.eventsched\.unmount\(\);[^\n]*\n\s*if \(root\.exechome && root\.exechome\.unmount\)/.test(APP), 'resetScreens: exechome 줄과 clearSelection 인접은 그대로');
  assert.ok(/<div id="evs-root" style="display:none;"><\/div>/.test(HTML));
  assert.strictEqual(HTML.split('id="evs-root"').length, 2);
  const at = function (s) { return HTML.indexOf('<script src="js/' + s + '"></script>'); };
  assert.strictEqual(HTML.split('<script src="js/eventsched.js"></script>').length, 2);
  assert.ok(at('eventsched.js') > at('exechome.js') && at('eventsched.js') < at('admin.js') && at('eventsched.js') < at('app.js'));
  const a = HTML.indexOf('/* 행사 일정 관리 시작'), b = HTML.indexOf('/* 행사 일정 관리 끝 */');
  assert.ok(a > 0 && b > a && a > HTML.indexOf('/* 임원 시작화면 끝 */'));
  const css = HTML.slice(a, b).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(css), '새 hex 금지(토큰만)');
  (css.match(/font-size:\s*(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)/)[1]) >= 13, '13px 미만 금지 ' + m); });
  (css.match(/font:[^;}]*?(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)px/)[1]) >= 13, '13px 미만 금지 ' + m); });
  assert.ok(/\.evs-nm\s*\{[^}]*word-break:\s*keep-all/.test(css) && /\.evs-depts \.eh-ck:has\(input:disabled\)\s*\{[^}]*color:\s*var\(--muted\)/.test(css));
  assert.ok(/\.eh-who\s*\{[^}]*word-break:\s*keep-all/.test(HTML) && /\.eh-tt thead tr \+ tr th\s*\{[^}]*font-size:\s*14px/.test(HTML));
  assert.ok(/\.eh-yes\s*\{[^}]*font-weight:\s*700/.test(HTML) && /\.eh-abs\s*\{[^}]*font-weight:\s*400[^}]*var\(--muted\)/.test(HTML));
  assert.ok(HTML.slice(a, b).indexOf('최소 14px(보조 글 13px, DESIGN 83행 ③)') > 0);
  assert.ok(!/background:\s*var\(--accent-color\)\s*[;}]/.test(css) && !/box-shadow/.test(css) && !/border-radius\s*:\s*[^;}]*\b(50%|[3-9]px)/.test(css));
  assert.ok(!/Malgun|Consolas/.test(css));
});
