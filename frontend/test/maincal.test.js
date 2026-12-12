'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const mc = require('../js/maincal.js');
const eh = require('../js/exechome.js');

const ROOT = path.join(__dirname, '..');
const read = function (p) { return fs.readFileSync(path.join(ROOT, p), 'utf8'); };
const SRC = read('js/maincal.js'), HTML = read('index.html'), APP = read('js/app.js'), EH = read('js/exechome.js');

function data(o) {
  return Object.assign({ as_of: '2026-12-07T09:00:00+09:00', today: '2026-12-07', month: '2026-12', from: '2026-11-29', to: '2027-01-02',
    view: { cd: 'TEAM', scope: 'mine', scope_options: ['mine', 'team'], dept_names: [], event_cds: ['BOARD', 'PT'], deadlines: true, section_limited: false },
    truncated: false,
    events: [
      { bid_case_id: 'B1', institution_name: '영천시청', event_cd: 'PT', plan_date: '2026-12-10', start_time: '14:00', place: '본점 3층', event_status: 'SCHEDULED', case_status: 'ACTIVE' },
      { bid_case_id: 'B2', institution_name: '공주시청', event_cd: 'BOARD', plan_date: '2026-12-10', start_time: null, place: null, event_status: 'SCHEDULED', case_status: 'ACTIVE' },
      { bid_case_id: 'B3', institution_name: '도봉구청', event_cd: 'CEREMONY', plan_date: '2026-12-10', start_time: '09:00', place: '대회의실', event_status: 'SCHEDULED', case_status: 'ACTIVE' },
      { bid_case_id: 'B4', institution_name: '취소건', event_cd: 'BOARD', plan_date: '2026-12-11', start_time: null, place: null, event_status: 'CANCELLED', case_status: 'ACTIVE' }],
    deadlines: [
      { bid_case_id: 'B1', institution_name: '영천시청', submit_deadline: { date: '2026-12-08', basis: 'NOTICE', done: false }, case_status: 'ACTIVE' },
      { bid_case_id: 'B9', institution_name: '떨어진건', submit_deadline: { date: '2026-12-09', basis: 'NOTICE', done: false }, case_status: 'DROPPED' }] }, o);
}

test('상수: 화면·버튼 id 는 서버 CalendarUiIds 와 같다', function () {
  const j = fs.readFileSync(path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'CalendarUiIds.java'), 'utf8');
  assert.ok(j.indexOf('S_CAL = "' + mc.SCREEN + '"') > 0);
  Object.keys(mc.BTN).forEach(function (k) { assert.ok(j.indexOf('"' + mc.BTN[k] + '"') > 0, k); });
  assert.strictEqual(Object.keys(mc.BTN).length, 7);
});

test('요청 주소: month 필수, scope 는 mine·team 일 때만, 달 이동', function () {
  assert.strictEqual(mc.url('2026-12', null), '/me/calendar?month=2026-12');
  assert.strictEqual(mc.url('2026-12', 'team'), '/me/calendar?month=2026-12&scope=team');
  assert.strictEqual(mc.url('2026-12', 'mine'), '/me/calendar?month=2026-12&scope=mine');
  assert.strictEqual(mc.url('2026-12', 'x&y'), '/me/calendar?month=2026-12', '모르는 범위는 보내지 않는다');
  assert.strictEqual(mc.shiftMonth('2026-12', 1), '2027-01'); assert.strictEqual(mc.shiftMonth('2026-01', -1), '2025-12'); assert.strictEqual(mc.shiftMonth('2026-05', 0), '2026-05');
  assert.strictEqual(mc.shiftMonth('bad', 1), ''); assert.strictEqual(mc.monthKey('2026-13'), '');
  assert.strictEqual(mc.titleOf('2026-12'), '주요 일정 · 2026년 12월');
});

test('범위 줄: view.cd 별 문구, NONE·SELF 는 줄 없이 빈 달력 + 안내', function () {
  const L = function (v) { return mc.scopeLine(v); };
  assert.strictEqual(L({ cd: 'ALL' }), '일정 범위: 전체');
  assert.strictEqual(L({ cd: 'DEPT', dept_names: ['지자체영업부'] }), '일정 범위: 지자체영업부');
  assert.strictEqual(L({ cd: 'MULTI', dept_names: ['기관영업부', '기관IT개발부'] }), '일정 범위: 기관영업부, 기관IT개발부');
  assert.strictEqual(L({ cd: 'TEAM' }), '일정 범위: 우리 팀');
  assert.strictEqual(L({ cd: 'MINE' }), '일정 범위: 내 담당');
  assert.strictEqual(L({ cd: 'ADMIN' }), '일정 범위: 전체');
  assert.strictEqual(L({ cd: 'FINANCE' }), '일정 범위: 금리승인·이사회');
  assert.strictEqual(L({ cd: 'ASSIGNED' }), '일정 범위: 배정된 건');
  assert.strictEqual(L({ cd: 'NONE' }), ''); assert.strictEqual(L({ cd: 'SELF' }), ''); assert.strictEqual(L(null), '');
  const empty = mc.gridHtml({ data: data({ view: { cd: 'NONE', scope: null, scope_options: [] }, events: [], deadlines: [] }), sel: '', openDays: {} });
  assert.ok(empty.indexOf('볼 수 있는 일정이 없습니다.') > 0 && empty.indexOf('<table class="eh-cal') >= 0, '빈 달력 + 안내');
  assert.ok(mc.scopeHtml(data({ view: { cd: 'NONE', scope_options: [] } })) === '');
  assert.ok(mc.gridHtml({ data: data(), sel: '', openDays: {} }).indexOf('볼 수 있는 일정이 없습니다.') < 0);
});

test('범위 전환·보조 글: scope_options 가 있을 때만, aria-pressed, 배정 건·잘림 안내', function () {
  const h = mc.scopeHtml(data());
  assert.ok(h.indexOf('일정 범위: 우리 팀') > 0 && /data-mc-scope="mine" aria-pressed="true">내 담당/.test(h) && /data-mc-scope="team" aria-pressed="false">팀 일정/.test(h));
  assert.ok(/data-mc-scope="team" aria-pressed="true"/.test(mc.scopeHtml(data({ view: { cd: 'TEAM', scope: 'team', scope_options: ['mine', 'team'] } }))));
  assert.ok(mc.scopeHtml(data({ view: { cd: 'ALL', scope: null, scope_options: [] } })).indexOf('data-mc-scope') < 0);
  assert.ok(mc.footHtml(data()).indexOf('배정된 건은') < 0 && mc.footHtml(data()).indexOf('일부만') < 0);
  const f = mc.footHtml(data({ truncated: true, view: { cd: 'ASSIGNED', section_limited: true, scope_options: [] } }));
  assert.ok(f.indexOf('배정된 건은 제안발표·제출 마감만 보입니다.') > 0 && f.indexOf('일정이 많아 일부만 보입니다.') > 0);
});

test('항목: 취소·떨어진 건 제외, 날짜·시각 순, 행사 이름은 제안발표(PT)', function () {
  const it = mc.items(data());
  assert.strictEqual(it.length, 4);   // 행사 3 + 마감 1 (취소 행사 1·떨어진 건 마감 1 제외)
  assert.strictEqual(it[0].date, '2026-12-08');
  assert.strictEqual(it[0].due, true); assert.strictEqual(it[0].done, false);
  assert.deepStrictEqual(it.slice(1).map(function (x) { return x.label; }), ['협약식', '제안발표(PT)', '이사회']);   // 09:00 → 14:00 → 시각 없음 맨 뒤
  assert.ok(it.every(function (x) { return x.label !== '취소건' && x.name !== '떨어진건' && x.name !== '취소건'; }));
  assert.strictEqual(eh.EVENT_LABEL.PT, '제안발표(PT)');
});

test('격자: 서버 from~to, 오늘 칸, 하루 3건부터 +n건(누르면 펼침), 칩 속성', function () {
  const h = mc.gridHtml({ data: data(), sel: '', openDays: {} });
  assert.ok(h.indexOf('aria-current="date"') > 0 && h.indexOf('오늘') > 0);
  assert.strictEqual((h.match(/<tr>/g) || []).length, 1 + 5, '머리 + 11-29~01-02 다섯 주');
  assert.ok(h.indexOf('data-eh-more="2026-12-10"') > 0 && h.indexOf('+1건') > 0 && h.indexOf('aria-expanded="false"') > 0, '12-10 은 3건 → 2건 + +1건');
  assert.ok(/data-mc-i="\d+"/.test(h) && h.indexOf('data-eh-case') < 0, '칩은 maincal 속성(기관 요약 창 링크 없음)');
  const open = mc.gridHtml({ data: data(), sel: '', openDays: { '2026-12-10': true } });
  assert.ok(open.indexOf('>접기<') > 0 && open.indexOf('aria-expanded="true"') > 0 && open.indexOf('+1건') < 0);
  const one = mc.items(data())[0];
  const sel = mc.gridHtml({ data: data(), sel: one.key, openDays: {} });
  assert.ok(/aria-pressed="true"/.test(sel) && sel.indexOf(' sel"') > 0);
});

test('요약: 기관·행사·날짜, 시각·장소는 값이 있을 때만(null 이면 줄 자체가 없다, 미기입 아님)', function () {
  const it = mc.items(data());
  const pt = it.filter(function (x) { return x.label === '제안발표(PT)'; })[0], bd = it.filter(function (x) { return x.label === '이사회'; })[0], due = it[0];
  const a = mc.summaryHtml(pt);
  assert.ok(a.indexOf('영천시청') > 0 && a.indexOf('제안발표(PT)') > 0 && a.indexOf('2026-12-10 (목)') > 0 && a.indexOf('<dt>시각</dt><dd>14:00</dd>') > 0 && a.indexOf('<dt>장소</dt><dd>본점 3층</dd>') > 0);
  const b = mc.summaryHtml(bd);
  assert.ok(b.indexOf('<dt>시각</dt>') < 0 && b.indexOf('<dt>장소</dt>') < 0 && b.indexOf('미기입') < 0, 'null 시각·장소는 줄을 그리지 않는다');
  assert.ok(mc.summaryHtml(due).indexOf('<dt>시각</dt>') < 0 && mc.summaryHtml(due).indexOf('제출 마감') > 0);
  assert.strictEqual(mc.summaryHtml(null), '');
});

test('범위 밖(in_scope=false): 클릭·키보드 연결 없음, place null 은 글자로 안 나옴, 같은 기관 다른 행사는 둘 다 보임', function () {
  const out = function (cd, o) { return Object.assign({ bid_case_id: null, institution_name: '남의기관', event_cd: cd, plan_date: '2026-12-15', start_time: '10:00', place: null, event_status: 'SCHEDULED', in_scope: false }, o); };
  const d = data({ events: [out('PT'), out('BOARD', { start_time: null }), out('PT', { institution_name: '다른기관', plan_date: '2026-12-16' }),
    { bid_case_id: 'B1', institution_name: '영천시청', event_cd: 'PT', plan_date: '2026-12-17', start_time: null, place: '본점', event_status: 'SCHEDULED', in_scope: true }],
    deadlines: [{ bid_case_id: null, institution_name: '남의기관', submit_deadline: { date: '2026-12-18', done: false }, case_status: 'ACTIVE', in_scope: false }] });
  const it = mc.items(d);
  assert.strictEqual(it.length, 5, '같은 기관 PT·이사회 둘 다 + 다른 기관 + 범위 안 1 + 마감 1');
  assert.strictEqual(it.filter(function (x) { return x.name === '남의기관' && x.date === '2026-12-15'; }).length, 2);
  assert.ok(it.filter(function (x) { return x.out; }).every(function (x) { return x.caseId === '' && x.place === ''; }));
  assert.strictEqual(new Set(it.map(function (x) { return x.key; })).size, 5, '범위 밖 키는 기관명+행사+날짜로 구분');
  const dup = mc.items(data({ events: [out('PT'), out('PT')], deadlines: [] }));
  assert.strictEqual(dup.length, 1, '같은 기관·행사·날짜는 한 번만');
  const h = mc.gridHtml({ data: d, sel: '', openDays: {} });
  assert.ok(h.indexOf('남의기관') > 0 && h.indexOf('다른기관') > 0, '범위 밖 줄도 보인다');
  assert.strictEqual((h.match(/data-mc-i="/g) || []).length, 1, '누를 수 있는 칩은 범위 안 1건뿐');
  assert.ok(h.indexOf('data-eh-case') < 0 && h.indexOf('null') < 0 && h.indexOf('tabindex') < 0);
  assert.strictEqual((h.match(/class="eh-ev[^"]*evs-out/g) || []).length, 4, '범위 밖 줄 4건은 evs-out 클래스');
  assert.ok(HTML.indexOf('.eh-ev.evs-out { color:var(--muted); }') > 0);
  const o = it.filter(function (x) { return x.out; })[0];
  assert.ok(mc.summaryHtml(o).indexOf('<dt>장소</dt>') < 0 && mc.summaryHtml(o).indexOf('null') < 0);
});

test('오류 문구: 400 BAD_* 는 서버 글 그대로(이스케이프), 403·401, 그 밖은 사유 + [다시 불러오기]', function () {
  assert.ok(mc.errorHtml({ code: 400, dcode: 'BAD_MONTH', message: '조회할 달은 yyyy-MM 형식(2000~2099년)으로 보내 주세요.' }).indexOf('조회할 달은 yyyy-MM 형식(2000~2099년)으로 보내 주세요.') > 0);
  assert.ok(mc.errorHtml({ code: 400, dcode: 'BAD_SCOPE', message: '<b>x</b>' }).indexOf('<b>') < 0);
  assert.ok(mc.errorHtml({ code: 403 }).indexOf('권한이 없습니다') > 0 && mc.errorHtml({ code: 401 }).indexOf('로그인한 뒤') > 0);
  const e = mc.errorHtml({ code: 500, message: '<i>서버글</i>' });
  assert.ok(e.indexOf('주요 일정을 불러오지 못했습니다. 서버 오류(500)입니다. [다시 불러오기]를 누르세요.') > 0 && e.indexOf('data-mc-act="retry"') > 0 && e.indexOf('서버글') < 0);
  assert.ok(mc.errorHtml({ code: 0 }).indexOf('서버에 연결되지 않았습니다') > 0 && mc.errorHtml({ code: 200, parse: true }).indexOf('서버 응답을 읽지 못했습니다') > 0);
});

test('XSS: 기관·행사·장소·시각의 태그는 글자로만', function () {
  const evil = data({ events: [{ bid_case_id: 'X1', institution_name: '<img src=x onerror=1>', event_cd: '<script>', plan_date: '2026-12-10', start_time: '<b>9</b>', place: '"><script>x</script>', event_status: 'SCHEDULED' }], deadlines: [],
    view: { cd: 'DEPT', dept_names: ['<u>부</u>'], scope_options: [] } });
  const all = mc.gridHtml({ data: evil, sel: '', openDays: {} }) + mc.summaryHtml(mc.items(evil)[0]) + mc.scopeHtml(evil);
  assert.ok(all.indexOf('<img') < 0 && all.indexOf('<script') < 0 && all.indexOf('<b>9') < 0 && all.indexOf('<u>') < 0);
  assert.ok(mc.summaryHtml(mc.items(evil)[0]).indexOf('&lt;b&gt;9&lt;/b&gt;') > 0);
});

test('창 마크업: 제목·이전/이번/다음 달·닫기, 시안 전용 띠 없음', function () {
  const o = mc.overlayHtml('2026-12');
  assert.ok(o.indexOf('주요 일정 · 2026년 12월') > 0 && o.indexOf('data-mc-nav="-1">이전 달') > 0 && o.indexOf('data-mc-nav="0">이번 달') > 0 && o.indexOf('data-mc-nav="1">다음 달') > 0 && o.indexOf('data-mc-close>닫기') > 0);
  assert.ok(o.indexOf('role="dialog"') > 0 && o.indexOf('aria-modal="true"') > 0 && o.indexOf('aria-labelledby="mc-t"') > 0 && o.indexOf('시안') < 0);
});

test('maincal.js 소스: alert·confirm 없음, 서버 글을 innerHTML 로 직접 쓰지 않음, 헤더, seq 대조·닫기 때 비움, 공통 창(dlg)', function () {
  assert.ok(!/\balert\s*\(/.test(SRC) && !/\bconfirm\s*\(/.test(SRC));
  assert.ok(!/innerHTML\s*=\s*[^;]*\.(message|detail)/.test(SRC));
  assert.ok(SRC.indexOf("'X-Screen-Id'") > 0 && SRC.indexOf("'X-Button-Id'") > 0 && SRC.indexOf("'/me/calendar") > 0);
  assert.ok(/if \(C !== cur \|\| my !== seq\) return;/.test(SRC), '늦은 응답은 버린다');
  assert.ok(/mc\.reset = function \(\) \{ seq \+= 1;/.test(SRC) && /C\.after = null; root\.dlg\.close/.test(SRC), '닫을 때 이어 부를 함수를 버리고 seq 를 올린다');
  assert.ok(SRC.indexOf('root.dlg.open(ov') > 0 && SRC.indexOf("restoreFallback") > 0 && SRC.indexOf("getElementById('btn-cal')") > 0);
  assert.ok(/if \(typeof after === 'function'\) after\(\);/.test(SRC), '경과 팝업은 창이 닫힌 뒤');
  assert.ok(SRC.indexOf('Malgun') < 0);
});

test('머리 띠 단추: 결재함보다 앞, 글자만(title·aria-label·아이콘·배지 없음), 모든 사용자(손님은 숨김)', function () {
  const m = /<button id="btn-cal"[^>]*>([^<]*)<\/button>/.exec(HTML);
  assert.ok(m && m[1] === '주요 일정', '글자만');
  assert.ok(!/title=|aria-label=|<svg|badge/.test(m[0]), 'title·보조 설명 문구·아이콘·배지 없음');
  assert.ok(HTML.indexOf('id="btn-cal"') < HTML.indexOf('id="btn-appr"') && HTML.indexOf('id="btn-cal"') > HTML.indexOf('<div id="user-area">'), '제일 왼쪽(결재함 앞)');
  assert.ok(!/id="btn-cal"[^>]*style="display:none/.test(HTML), '역할에 따라 숨기지 않는다');
  assert.ok(/body\.is-guest #btn-cal \{ display:none !important; \}/.test(HTML));
  assert.strictEqual(HTML.split('id="btn-cal"').length, 2);
});

test('index.html·app.js 연결: 스크립트 순서, CSS 블록 규칙, 닫기·계정 전환, 단추 연결', function () {
  const at = function (s) { return HTML.indexOf('<script src="js/' + s + '"></script>'); };
  assert.ok(at('maincal.js') > at('exechome.js') && at('maincal.js') < at('admin.js') && at('maincal.js') < at('app.js'));
  assert.strictEqual(HTML.split('<script src="js/maincal.js"></script>').length, 2);
  const a = HTML.indexOf('/* 주요 일정 시작'), b = HTML.indexOf('/* 주요 일정 끝 */');
  assert.ok(a > 0 && b > a && a > HTML.indexOf('/* 행사 일정 관리 끝 */'), '행사 일정 관리 블록 아래');
  const css = HTML.slice(a, b).replace(/\/\*[\s\S]*?\*\//g, '');
  assert.ok(!/#[0-9a-fA-F]{3,8}\b/.test(css), '새 hex 금지(토큰만)');
  (css.match(/font-size:\s*(\d+)px/g) || []).forEach(function (m) { assert.ok(Number(m.match(/(\d+)/)[1]) >= 13, '13px 미만 금지 ' + m); });
  assert.ok(!/box-shadow/.test(css) && !/Malgun|Consolas/.test(css) && !/border-radius\s*:\s*[^;}]*\b(50%|[3-9]px)/.test(css));
  assert.ok(/min\(960px, calc\(100vw - 32px\)\)/.test(css), '폭 960px 안팎, 1280px 에서 넘침 없음');
  assert.ok(/root\.maincal && root\.maincal\.reset\) root\.maincal\.reset\(\);/.test(APP) && APP.indexOf('root.maincal.reset()') < APP.indexOf('root.dlg.closeAll()'), 'resetScreens: closeAll 앞에서 비움');
  assert.ok(APP.indexOf('root.maincal.onProfileChange()') > 0 && APP.indexOf('root.maincal.wire()') > 0);
  assert.ok(APP.indexOf("['btn-notify', 'btn-cal']") > 0);
});

test('기관별 일정 화면의 [일정표 보기]·펼침 달력은 없고, 2주 팝업의 [일정표 보기]는 maincal 로 간다', function () {
  assert.ok(EH.indexOf('eh-cal-btn') < 0 && EH.indexOf('calOpen') < 0 && EH.indexOf('id="eh-cal"') < 0);
  assert.ok(EH.indexOf('id="eh-pop-cal">일정표 보기') > 0, '팝업 단추는 남는다');
  assert.ok(EH.indexOf("button: 'cal_from_popup'") > 0 && EH.indexOf('after: after') > 0);
  assert.strictEqual(mc.BTN.fromPopup, 'cal_from_popup');
});
