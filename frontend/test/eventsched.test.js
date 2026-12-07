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
  assert.strictEqual(es.ID, nav.EVENT_MANAGE_ID);
  assert.strictEqual(router.nameOf(es.ID), 'event-manage');
  assert.strictEqual(router.idOf('event-manage'), es.ID);
  const j = fs.readFileSync(path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'ExecHomeUiIds.java'), 'utf8');
  assert.ok(j.indexOf('S_EVSCHED = "' + es.SCREEN + '"') > 0);
  Object.keys(es.BTN).forEach(function (k) { assert.ok(j.indexOf('"' + es.BTN[k] + '"') > 0, k); });
  assert.ok(j.indexOf('EVSCHED_LIST + "|" + S_EVSCHED') > 0 && j.indexOf('EVSCHED_SAVE + "|" + S_EVSCHED') > 0);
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
  assert.strictEqual(es.attendText('UNSET'), '—'); assert.strictEqual(es.attendText('ATTEND'), '참석'); assert.strictEqual(es.attendText('ABSENT'), '불참'); assert.strictEqual(es.attendText('?'), '—');
  assert.deepStrictEqual(es.deptCell(R2), { text: '지자체영업부 외 2', full: '지자체영업부, IT개발부, 재무부' });
  assert.deepStrictEqual(es.deptCell(ev({ attend_dept_head: 'ATTEND', attend_dept_names: ['재무부'] })), { text: '재무부', full: '재무부' });
  assert.deepStrictEqual(es.deptCell(ev({ attend_dept_head: 'ATTEND' })), { text: '참석', full: '' });
  assert.deepStrictEqual(es.deptCell(ev({ attend_dept_head: 'ABSENT' })), { text: '불참', full: '' });
  assert.deepStrictEqual(es.deptCell(R1), { text: '—', full: '' });
  assert.strictEqual(es.modifiedText('2026-12-05'), '2026-12-05'); assert.strictEqual(es.modifiedText('2026-12-05T10:11:12+09:00'), '2026-12-05');
  assert.strictEqual(es.modifiedText(null), '—'); assert.strictEqual(es.modifiedText('어제'), '—');
  assert.strictEqual(es.isEditable(R1), true); assert.strictEqual(es.isEditable(R3), false); assert.strictEqual(es.isEditable(R5), false);
  assert.ok(es.noEditReason(R5).indexOf('범위 밖') >= 0 && es.noEditReason(R3).indexOf('고칠 수 없습니다') >= 0);
});

test('표 마크업: 열 이름(고치기·마지막 변경 없음)·행 더블클릭용 속성·미기입·부장 칸 title·범위 밖 줄은 누를 수 없음', function () {
  const h = es.bodyHtml({ kind: 'all', pastEx: false }, DATA, TODAY);
  ['날짜', '시간', '행사', '기관', '장소', '참석', '대표', '본부장', '부장', '수정일자'].forEach(function (t) { assert.ok(h.indexOf('>' + t + '<') > 0, t); });
  assert.ok(h.indexOf('고치기') < 0 && h.indexOf('마지막 변경') < 0);
  assert.ok(h.indexOf('colspan="3"') > 0);
  assert.ok(h.indexOf('data-evs-case="B1" data-evs-ev="BOARD" tabindex="0" aria-keyshortcuts="Enter"') > 0);
  assert.ok(h.indexOf('class="rs-chip none">미기입<') > 0, '시각·장소가 비면 미기입');
  assert.ok(h.indexOf('class="rs-chip none">미정<') > 0, '날짜 없는 행사는 미정');
  assert.ok(h.indexOf('title="지자체영업부, IT개발부, 재무부" aria-label="참석 부서 지자체영업부, IT개발부, 재무부"') > 0, '여러 부서는 전체를 title·aria-label 로');
  assert.ok(h.indexOf('지자체영업부 외 2') > 0 && h.indexOf('2026-12-05') > 0);
  assert.ok(h.indexOf('지남') > 0, '지난 행사를 포함하면 날짜 칸에 지남');
  assert.ok(/<tr class="evs-row ro[^"]*" data-evs-case="B3"/.test(h) || /<tr class="evs-row past ro" data-evs-case="B3"/.test(h), '고칠 수 없는 행은 ro');
  assert.ok(/<tr class="evs-out[^"]*"><td>/.test(h) && h.indexOf('data-evs-case="B5"') < 0, '범위 밖 줄은 열 수 있는 속성이 없다');
  assert.ok(h.indexOf('행을 더블클릭하거나 행에서 Enter') > 0);
  assert.ok(h.indexOf('<button type="button" data-evs-case') < 0, '고치기 단추 없음');
});

test('거르기: 지난 행사 제외(기본)·종류 단추·빈 표 9열 1행·거르기 지우기', function () {
  const h = es.bodyHtml({ kind: 'all', pastEx: true }, DATA, TODAY);
  assert.ok(h.indexOf('id="evs-pastex" checked') > 0 && h.indexOf('지난 행사 1건 숨김') > 0);
  assert.ok(h.indexOf('data-evs-case="B3"') < 0, '지난 행사 숨김');
  assert.ok(h.indexOf('행사 4건') > 0);
  const only = es.bodyHtml({ kind: 'PT', pastEx: true }, DATA, TODAY);
  assert.ok(only.indexOf('data-evs-case="B2"') > 0 && only.indexOf('data-evs-case="B1"') < 0 && only.indexOf('aria-pressed="true"') > 0);
  const none = es.bodyHtml({ kind: 'BIZ_COMMITTEE', pastEx: true }, DATA, TODAY);
  assert.ok(none.indexOf('<thead>') > 0 && none.indexOf('class="tb-empty') > 0 && (none.match(/<td><\/td>/g) || []).length === 8 && none.indexOf('data-evs-act="clear"') > 0);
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

test('수정 팝업 마크업: 날짜 읽기 전용 안내·첫 입력 시각·[취소][저장] 순서·세 값 단추·부서 체크·메모', function () {
  const p = es.editHtml(R2, DATA.dept_options, TODAY);
  assert.ok(p.indexOf('날짜는 기관 상세에서 고칩니다.') > 0 && p.indexOf('id="evs-date"') > 0 && p.indexOf('12-12 (토)') > 0);
  assert.ok(p.indexOf('id="evs-time"') > 0 && p.indexOf('value="14:00"') > 0 && p.indexOf('id="evs-place"') > 0 && p.indexOf('maxlength="100"') > 0);
  assert.ok(p.indexOf('id="evs-time"') < p.indexOf('id="evs-cancel"'), '첫 입력 칸이 [취소]보다 앞');
  assert.ok(p.indexOf('id="evs-cancel"') < p.indexOf('id="evs-save"'), '[취소][저장] 순서');
  assert.ok(/data-evs-att="ceo" data-v="ATTEND" aria-pressed="true"/.test(p) && /data-evs-att="exec" data-v="ABSENT" aria-pressed="true"/.test(p) && /data-evs-att="dept" data-v="ATTEND" aria-pressed="true"/.test(p));
  assert.ok(/data-evs-att="ceo" data-v="UNSET" aria-pressed="false"/.test(p));
  assert.ok(p.indexOf('name="evs-dept" value="D1" checked') > 0 && p.indexOf('name="evs-dept" value="D3" checked') > 0 && p.indexOf('disabled') < 0);
  assert.ok(p.indexOf('id="evs-memo"') > 0 && p.indexOf('maxlength="500"') > 0 && p.indexOf('>메모</textarea>') > 0);
  const q = es.editHtml(R1, DATA.dept_options, TODAY);
  assert.ok(q.indexOf('name="evs-dept" value="D1" disabled') > 0, '부장이 참석이 아니면 부서 체크는 잠긴다');
  assert.ok(q.indexOf('role="dialog"') > 0 && q.indexOf('aria-modal="true"') > 0 && q.indexOf('aria-labelledby="evs-edit-t"') > 0);
});

test('입력 검증·PUT 본문: 통째로 보내고 base_rev 포함, 시각·장소·메모·부서 규칙', function () {
  const f = { time: ' 14:30 ', place: ' 본점 ', ceo: 'ATTEND', exec: 'UNSET', dept: 'ATTEND', depts: ['D1', 'D2'], memo: ' 안내\r\n둘째 ' };
  const v = es.formToBody(f, R2);
  assert.strictEqual(v.ok, true);
  assert.deepStrictEqual(v.body, { start_time: '14:30', place: '본점', attend_ceo: 'ATTEND', attend_exec_head: 'UNSET', attend_dept_head: 'ATTEND', attend_dept_cds: ['D1', 'D2'], memo: '안내\n둘째', base_rev: 2 });
  const empty = es.formToBody({ time: '', place: '', ceo: 'x', exec: '', dept: 'ABSENT', depts: ['D1'], memo: '' }, R1);
  assert.deepStrictEqual(empty.body, { start_time: null, place: null, attend_ceo: 'UNSET', attend_exec_head: 'UNSET', attend_dept_head: 'ABSENT', attend_dept_cds: [], memo: null, base_rev: 0 });
  assert.ok(es.formToBody({ time: '24:00', dept: 'UNSET' }, R1).errors.time);
  assert.ok(es.formToBody({ time: '9:5', dept: 'UNSET' }, R1).errors.time);
  assert.ok(es.formToBody({ time: '', place: 'a\nb', dept: 'UNSET' }, R1).errors.place);
  assert.ok(es.formToBody({ time: '', place: new Array(102).join('가'), dept: 'UNSET' }, R1).errors.place);
  assert.ok(es.formToBody({ time: '', memo: new Array(502).join('가'), dept: 'UNSET' }, R1).errors.memo);
  assert.ok(es.formToBody({ time: '', dept: 'ATTEND', depts: [] }, R1).errors.dept);
  assert.strictEqual(es.formToBody({ time: '', dept: 'ATTEND', depts: ['D1'] }, R1).ok, true);
  assert.strictEqual(es.formToBody({ time: '23:59', place: new Array(101).join('가'), dept: 'UNSET' }, R1).ok, true, '100자는 통과');
});

test('서버 오류 코드 → 칸, 저장 응답 합치기(입력 불변)', function () {
  assert.strictEqual(es.fieldOfCode('BAD_TIME'), 'time'); assert.strictEqual(es.fieldOfCode('BAD_PLACE'), 'place'); assert.strictEqual(es.fieldOfCode('BAD_MEMO'), 'memo');
  assert.strictEqual(es.fieldOfCode('BAD_ATTEND'), 'dept'); assert.strictEqual(es.fieldOfCode('BAD_DEPT'), 'dept'); assert.strictEqual(es.fieldOfCode('BAD_VALUE'), 'generic'); assert.strictEqual(es.fieldOfCode(''), 'generic');
  const out = es.applySaved(R1, { base_rev: 1, start_time: '10:00', place: '본점', attend_ceo: 'ATTEND', attend_exec_head: 'UNSET', attend_dept_head: 'UNSET', attend_dept_cds: [], attend_dept_names: [], memo: null, modified_on: '2026-12-07', bid_case_id: 'HACK' });
  assert.strictEqual(out.base_rev, 1); assert.strictEqual(out.start_time, '10:00'); assert.strictEqual(out.modified_on, '2026-12-07'); assert.strictEqual(out.bid_case_id, 'B1');
  assert.strictEqual(R1.base_rev, 0); assert.strictEqual(R1.start_time, null);
  assert.strictEqual(es.applySaved(R1, null).place, null);
});

test('오류 마크업: 403·401 은 일반 안내, 그 밖은 사유 + [다시 불러오기], 서버 글은 쓰지 않음', function () {
  assert.ok(es.errorHtml({ code: 403 }).indexOf('볼 수 있습니다') > 0 && es.errorHtml({ code: 403 }).indexOf('data-evs-act') < 0);
  assert.ok(es.errorHtml({ code: 401 }).indexOf('로그인한 뒤') > 0);
  const e500 = es.errorHtml({ code: 500, message: '<b>서버글</b>' });
  assert.ok(e500.indexOf('서버 오류(500)입니다') > 0 && e500.indexOf('data-evs-act="retry"') > 0 && e500.indexOf('서버글') < 0);
  assert.ok(es.errorHtml({ code: 0 }).indexOf('서버에 연결되지 않았습니다') > 0);
  assert.ok(es.errorHtml({ code: 200, parse: true }).indexOf('서버 응답을 읽지 못했습니다') > 0 && es.errorHtml({ code: 200, parse: true }).indexOf('오류 200') < 0);
  assert.ok(es.STALE_MSG === '다른 사람이 먼저 고쳤습니다. 다시 불러온 뒤 고치세요.');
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
  assert.ok(APP.indexOf('root.nav.EVENT_MANAGE_ID') > 0 && APP.indexOf("document.getElementById('evs-root')") > 0 && APP.indexOf('root.eventsched.mount(evsEl)') > 0);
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
  (css.match(/font-size:\s*(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)/)[1]) >= 12, m); });
  (css.match(/font:[^;}]*?(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)px/)[1]) >= 12, m); });
  assert.ok(!/background:\s*var\(--accent-color\)\s*[;}]/.test(css) && !/box-shadow/.test(css) && !/border-radius\s*:\s*[^;}]*\b(50%|[3-9]px)/.test(css));
  assert.ok(!/Malgun|Consolas/.test(css));
});
