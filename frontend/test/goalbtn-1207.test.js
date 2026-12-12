// 입찰 공고 현황 기관 이름 옆 [목표 기관 +]·[관심 기관 +] (사용자 12-07): 네 상태, 목표·관심 독립, 역할별 노출, 지도 팝업 미번짐, 결재 창 재사용.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const dash = require('../js/dashboard.js');
const logic = require('../js/logic.js');
const tc = require('../js/tchange.js');

const J = function (f) { return fs.readFileSync(path.join(__dirname, '..', 'js', f), 'utf8'); };
const D = J('dashboard.js');
const TODAY = new Date('2026-12-07T00:00:00');
const REC = { name: '가람시청', institutionId: 'I1', region: '11', type: '지자체', contractEnd: logic.localDateStr(new Date(2027, 2, 1)), confirmed: true };
const IT = dash.itemForRec(REC, TODAY);

function data(o) {   // 서버 GET /bid-targets 모양(쓰기 자격 + 결재 방식)
  return Object.assign({ year: 2026, can_edit: true, goal_change_mode: 'APPROVAL', items: [], watch_items: [], pending_goal_items: [] }, o || {});
}
const ids = function (a) { return a.map(function (i) { return { institution_id: i }; }); };

test('네 상태: 없음 → 둘 다 +, 팀 목표 → 목표 ✔, 결재 대기 → 회색 비활성, 내 ♥ → 관심 ✔', function () {
  assert.deepStrictEqual(dash.goalBtnModel(REC, { data: data() }), { goal: 'add', watch: 'add', canGoal: true, mode: 'APPROVAL' });
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ items: ids(['I1']) }) }).goal, 'on');
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ pending_goal_items: ids(['I1']) }) }).goal, 'pending');
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ watch_items: ids(['I1']) }) }).watch, 'on');
  assert.strictEqual(dash.goalBtnModel({ institutionId: 'ZZ' }, { data: data({ items: ids(['I1']), pending_goal_items: ids(['I1']), watch_items: ids(['I1']) }) }).goal, 'add');   // 다른 기관은 영향 없음
  const add = dash.goalBtnHtml(IT, dash.goalBtnModel(REC, { data: data() }), { idp: 'db-gb-' });
  assert.ok(add.indexOf('>목표 기관 +</button>') > 0 && add.indexOf('>관심 기관 +</button>') > 0);
  assert.ok(add.indexOf('aria-label="가람시청 목표 기관 +"') > 0 && add.indexOf('aria-label="가람시청 관심 기관 +"') > 0);   // 버튼 이름에 기관 이름
  const on = dash.goalBtnHtml(IT, dash.goalBtnModel(REC, { data: data({ items: ids(['I1']), watch_items: ids(['I1']) }) }), { idp: 'db-gb-' });
  assert.ok(on.indexOf('class="db-goalchip"') > 0 && on.indexOf('목표<span class="sr-only"> 기관입니다</span>') > 0 && on.indexOf('목표 기관 +') < 0);
  assert.ok(on.indexOf('class="db-gb-b on" id="db-gb-watch"') > 0 && on.indexOf('관심</button>') > 0 && on.indexOf('관심 기관 +') < 0);
  const pend = dash.goalBtnHtml(IT, dash.goalBtnModel(REC, { data: data({ pending_goal_items: ids(['I1']) }) }), { idp: 'db-gb-' });
  assert.ok(pend.indexOf('aria-disabled="true"') > 0 && pend.indexOf('>목표 결재 중</button>') > 0 && pend.indexOf('aria-haspopup') < 0);
});

test('이미 목표인 줄의 EDIT 결재 대기는 대기로 세지 않는다(목표 ✔가 먼저)', function () {
  const m = dash.goalBtnModel(REC, { data: data({ items: ids(['I1']), pending_goal_items: [{ institution_id: 'I1', target_year: 2026 }] }) });
  assert.strictEqual(m.goal, 'on');
});

test('목표와 관심은 별개: 팀 목표 기관에서도 내 [관심 기관 +]를 누를 수 있고 둘 다 ✔일 수 있다(교차 확인 창 없음)', function () {
  const g = dash.goalBtnModel(REC, { data: data({ items: ids(['I1']) }), watch: false });
  assert.strictEqual(g.goal, 'on'); assert.strictEqual(g.watch, 'add');
  const both = dash.goalBtnModel(REC, { data: data({ items: ids(['I1']) }), watch: true });
  assert.strictEqual(both.goal, 'on'); assert.strictEqual(both.watch, 'on');
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ watch_items: ids(['I1']) }), watch: false }).watch, 'add');   // 지도와 같은 내 ♥ 목록(render.watch)이 있으면 그것이 먼저
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ watch_items: ids(['I1']) }), watch: null }).watch, 'on');   // 모르면 응답의 watch_items
  const h = dash.goalBtnHtml(IT, g, { idp: 'db-gb-' });
  assert.ok(h.indexOf('관심 기관 +') > 0 && h.indexOf('class="db-goalchip"') > 0);
  const tw = D.slice(D.indexOf('function gbToggleWatch('), D.indexOf('function gbOpenAdd('));
  assert.ok(tw.length > 200 && tw.indexOf('goalSt') < 0 && tw.indexOf('btnData') < 0);   // 관심 켜기·끄기는 팀 목표 자료를 보지 않는다(내 ♥ 목록만)
});

test('역할별 노출: 쓰기 자격(can_edit·결재 방식)이 없으면 [관심 기관 +]만, 응답이 없으면 둘 다 없다', function () {
  const ro = dash.goalBtnModel(REC, { data: data({ can_edit: false, goal_change_mode: undefined }) });   // 전산팀·디자이너: can_edit 아님
  assert.strictEqual(ro.canGoal, false);
  const h = dash.goalBtnHtml(IT, ro, { idp: 'db-gb-' });
  assert.ok(h.indexOf('data-gb="goal"') < 0 && h.indexOf('data-gb="watch"') > 0);
  const roOn = dash.goalBtnHtml(IT, dash.goalBtnModel(REC, { data: data({ can_edit: false, items: ids(['I1']) }) }), { idp: 'db-gb-' });
  assert.ok(roOn.indexOf('data-gb="goal"') < 0);   // 읽기 역할에는 목표 상태도 그리지 않는다(관심만)
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ goal_change_mode: 'NONE' }) }).canGoal, false);   // 모르는 방식은 막는다(tc.modeOf)
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ goal_change_mode: 'DIRECT' }) }).mode, 'DIRECT');   // 영업부장: 바로 반영
  assert.strictEqual(dash.goalBtnModel(REC, { data: null }), null);
  assert.deepStrictEqual(dash.goalBtnModel({}, { data: data() }), { goal: 'add', watch: 'add', canGoal: true, mode: 'APPROVAL' });   // id 없는 기관도 단추는 보인다(누르면 '서버에 등록되지 않은 기관' 안내)
  assert.strictEqual(dash.goalBtnHtml(IT, null, {}), '');
  assert.ok(D.indexOf('if (!rec || !serverMode() || !hasEmp()) return null;') > 0);   // 로컬 모드는 단추 없음
});

test('이름은 esc로 이스케이프, id 앞머리는 상세 칸·팝업이 다르다', function () {
  const bad = Object.assign({}, IT, { name: '<b>"기관"</b>' });
  const h = dash.goalBtnHtml(bad, dash.goalBtnModel(REC, { data: data() }), { idp: 'dm-gb-' });
  assert.ok(h.indexOf('<b>') < 0 && h.indexOf('&lt;b&gt;') > 0 && h.indexOf('id="dm-gb-goal"') > 0 && h.indexOf('id="dm-gb-watch"') > 0);
});

test('paneParts·popupHtml: gbHtml을 준 호출에만 이름 옆(머리)에 붙고, 안 주면(지도 팝업) 번지지 않는다', function () {
  const gb = dash.goalBtnHtml(IT, dash.goalBtnModel(REC, { data: data() }), { idp: 'db-gb-' });
  const pane = dash.paneHtml(IT, { act: 'none', today: TODAY, gbHtml: gb });
  assert.ok(pane.indexOf('<div class="db-head has-gb"><h2') >= 0 && pane.indexOf('class="db-gb"') > pane.indexOf('</h2>'));
  assert.ok(pane.indexOf('<div class="db-act">') > pane.indexOf('class="db-gb"'));   // 하단 .db-act 단추 줄은 그대로(머리에만 붙는다)
  const plain = dash.paneHtml(IT, { act: 'none', today: TODAY });
  assert.ok(plain.indexOf('db-gb') < 0 && plain.indexOf('<div class="db-head"><h2') >= 0);
  const map = dash.popupHtml(IT, { act: 'none', today: TODAY, nameId: 'dm-name' });   // 지도 팝업: gbHtml 없음
  assert.ok(map.bar.indexOf('db-gb') < 0 && map.body.indexOf('db-gb') < 0);
  const notice = dash.popupHtml(IT, { act: 'none', today: TODAY, nameId: 'dm-name', gbHtml: dash.goalBtnHtml(IT, dash.goalBtnModel(REC, { data: data() }), { idp: 'dm-gb-' }) });
  assert.ok(notice.bar.indexOf('has-gb') > 0 && notice.bar.indexOf('id="dm-gb-watch"') > notice.bar.indexOf('id="dm-name"') && notice.bar.indexOf('id="dm-gb-watch"') < notice.bar.indexOf('id="dm-close"'));
  assert.ok(notice.body.indexOf('db-gb') < 0);   // 본문(.db-pane-body)에는 두지 않는다 — 머리 한 곳
});

test('배선: 지도 팝업은 goalBtn을 안 넘기고 미처리 기관 팝업(overdue)만 넘긴다, 단추 눌림은 상세 칸·팝업이 data-gb로 받는다', function () {
  assert.ok(J('overdue.js').indexOf('goalBtn: true') > 0);
  assert.ok(J('render.js').indexOf('goalBtn') < 0 && J('kbboard.js').indexOf('goalBtn') < 0 && J('portal.js').indexOf('goalBtn') < 0 && J('results.js').indexOf('goalBtn') < 0);
  assert.ok(D.indexOf('goalBtn: !!(opts && opts.goalBtn)') > 0);
  assert.ok(D.indexOf("gbHtml: m.goalBtn ? gbMarkup(m.it, 'dm-gb-') : ''") > 0);   // 지도 팝업에는 빈 값
  assert.ok(D.indexOf("gbHtml: gbMarkup(it, 'db-gb-')") > 0);
  assert.ok(/if \(btn\.getAttribute\('data-gb'\)\) \{ gbClick\(btn, gbEnvPane\(\)\); return; \}/.test(D));
  assert.ok(/if \(btn\.getAttribute\('data-gb'\)\) \{ if \(m\.goalBtn\) gbClick\(btn, gbEnvPop\(m\)\); return; \}/.test(D));
  assert.ok(D.indexOf("btn.getAttribute('aria-disabled') === 'true'") > 0);   // 결재 대기 단추는 눌러도 일이 없다
  // 관심: 지도 ♥와 같은 render.toggleWatch(결재 없음), 처리 뒤 자료를 다시 받아 그리고 포커스를 같은 단추로
  assert.ok(D.indexOf('R.toggleWatch(rec, null)') > 0 && D.indexOf("gbFocus(env, 'watch')") > 0 && D.indexOf("gbFocus(env, 'goal')") > 0);
  assert.ok(D.indexOf('env.flash(x.o.message, true)') > 0);   // 막힘(결재 중·제안 준비 중 등)은 render.toggleWatch의 기존 문장
});

test('[목표 기관 +]는 결재 요청 창(tchange ADD)을 재사용한다: 구분 비움(확인 필요)·올해·팀장 결재 문구·건너뛰기 체크 칸은 서버 신호일 때만', function () {
  assert.ok(D.indexOf("tc.addItem(1, { id: id, name: rec.name || '', regionName: dash.regionName(rec.region), year: year, tag: '', tagName: '확인 필요', memo: '' })") > 0);
  assert.ok(D.indexOf("fetch('/bid-targets/changes'") > 0 && D.indexOf("'X-Button-Id': so.skip ? tc.BTN.skip : tc.BTN.change") > 0);
  const item = tc.addItem(1, { id: 'I1', name: '가람시청', regionName: '서울', year: 2026, tag: '', tagName: '확인 필요', memo: '' });
  const appr = tc.dialogHtml({ mode: 'APPROVAL', items: [item], reason: '', role: '영업팀', skipAvail: false, skip: false }, { years: [2026], tags: [], reasons: [], terms: {} });
  assert.ok(appr.indexOf('영업팀장이 결재합니다.') > 0 && appr.indexOf('id="tc-reason"') > 0 && appr.indexOf('목표 기관 변경 결재 요청 — 1곳') > 0);
  assert.ok(appr.indexOf('2026</span> 목표 · 확인 필요') > 0 && appr.indexOf('tc-skipbox') < 0);
  const withSkip = tc.dialogHtml({ mode: 'APPROVAL', items: [item], reason: '', role: '영업팀', skipAvail: true, skip: false }, { years: [2026], tags: [], reasons: [], terms: {} });
  assert.ok(withSkip.indexOf('tc-skipbox') > 0);
  assert.strictEqual(tc.skipAvail(data({ approval_skip_available: true })), true);
  assert.strictEqual(tc.skipAvail(data({ approval_skip_available: 'true' })), false);
  const body = tc.buildBody([item], { mode: 'APPROVAL', reason: '올해 노릴 곳입니다', skip: false });
  assert.deepStrictEqual(body, { reason: '올해 노릴 곳입니다', items: [{ institution_id: 'I1', op_cd: 'ADD', target_year: 2026, memo: null }] });   // 구분 키 없음 = 서버 NULL('-', 확인 필요)
  assert.strictEqual(tc.validate([item], { mode: 'APPROVAL', reason: '' }).ok, false);   // 사유 없이는 못 올린다
  assert.strictEqual(tc.validate([item], { mode: 'APPROVAL', reason: '사유' }).ok, true);
  const direct = tc.buildBody([item], { mode: 'DIRECT', reason: '' });   // 영업부장: 사유 없이 바로 반영
  assert.strictEqual(direct.reason, undefined);
  assert.strictEqual(tc.validate([item], { mode: 'DIRECT', reason: '' }).ok, true);
  assert.strictEqual(tc.resultOf({ mode: 'APPROVAL' }, 1, 'approval').mode, 'APPROVAL');
});

test('접근성·자료: 창은 dlg.js가 연다(포커스 가둠·Esc), 닫으면 단추로 돌아온다, 서버 모드가 아니면 자료를 비운다, 계정이 바뀌면 단추 자료도 비운다', function () {
  assert.ok(D.indexOf('dl.open(ov, {') > 0 && D.indexOf('restoreFallback') > 0 && D.indexOf('opener.focus()') > 0);
  assert.ok(D.indexOf('document.body.appendChild(ov);') > 0);
  assert.ok(/function gbOwnLoad\(\) \{\s*if \(!serverMode\(\) \|\| !hasEmp\(\)\) \{ btnX\.seq \+= 1; btnX\.data = null;/.test(D));
  assert.ok(/stWho = w;\s*dash\.clearGoals\(\);[^\n]*\n\s*btnX\.seq \+= 1; btnX\.data = null;/.test(D));
  assert.strictEqual(dash.goalBtnModel(REC, {}), null);
  const css = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(css.indexOf('.db-head.has-gb { flex-wrap:wrap;') > 0 && css.indexOf('.dm-bar .db-head.has-gb { flex-wrap:nowrap; }') > 0);   // 상세 칸은 줄바꿈, 팝업 머리는 한 줄
  assert.ok(css.indexOf('.db-gb-b[aria-disabled="true"]') > 0);
});

test('12-07 보정: 이전 칸(관심 기관), 팝업 문구·단추 글자(부장 DIRECT = 목표에 넣기), 모든 기관 단추, 상태 색', function () {
  const item = tc.addItem(1, { id: 'I1', name: '가람시청', regionName: '서울', year: 2026, tag: '', tagName: '확인 필요', memo: '' });
  assert.ok(tc.beforeHtml(item).indexOf('목표·관심 아님') >= 0);
  item.add.wasWatch = true;
  assert.ok(tc.beforeHtml(item).indexOf('관심 기관(목표 아님)') >= 0);
  const ctx = { years: [2026], tags: [], reasons: [], terms: {} };
  const dr = tc.dialogHtml({ mode: 'DIRECT', items: [item], role: '영업부장', goText: '목표에 넣기', noHint: true }, ctx);
  assert.ok(dr.indexOf('id="tc-go" class="dlg-go">목표에 넣기</button>') > 0);
  assert.ok(dr.indexOf('영업부장은 결재 없이 바로 반영합니다') < 0 && dr.indexOf('class="dlg-hint"') < 0);
  const plain = tc.dialogHtml({ mode: 'DIRECT', items: [item], role: '영업부장' }, ctx);   // 다른 호출자는 그대로
  assert.ok(plain.indexOf('>바로 반영</button>') > 0 && plain.indexOf('영업부장은 결재 없이 바로 반영합니다') > 0);
  const ap = tc.dialogHtml({ mode: 'APPROVAL', items: [item], role: '영업팀' }, ctx);   // 팀원·팀장: 결재 요청
  assert.ok(ap.indexOf('>결재 요청</button>') > 0);
  assert.ok(D.indexOf("const gm0 = gbModel(rec); if ((gm0 && gm0.watch === 'on') || env.wasWatch === true) item.add.wasWatch = true;") > 0);   // NEXT 179: 관심 건 팝업에서 온 경우도 '이전'은 관심 기관
  assert.ok(D.indexOf("mode === 'DIRECT' ? '목표에 넣기' : ''") > 0 && D.indexOf('goText: goText, noHint: mode === \'DIRECT\'') > 0);
  assert.ok(D.indexOf('(goText || tc.GO_TEXT[d.mode])') > 0 && D.indexOf('목표에 넣었습니다.') > 0);
  // 개원 확인 필요 기관: 관심만. 단추 마크업 조각은 모든 기관에 붙는다
  const m = dash.goalBtnModel(REC, { data: data() });
  const oc = dash.goalBtnHtml(IT, m, { idp: 'db-gb-', noGoal: true });
  assert.ok(oc.indexOf('data-gb="goal"') < 0 && oc.indexOf('data-gb="watch"') > 0);
  assert.ok(D.indexOf('noGoal: ie.isOpenCheck(it.rec)') > 0);
  const pane = dash.paneHtml(Object.assign({}, IT, { rec: Object.assign({}, REC, { openCheckNeeded: true, opStatus: '개원 예정' }) }), { act: 'none', today: TODAY, gbHtml: oc });
  assert.ok(pane.indexOf('db-gb') > 0);
  // id 없는 기관도 단추
  const noid = dash.goalBtnHtml(IT, dash.goalBtnModel({ name: '무등록' }, { data: data() }), { idp: 'db-gb-' });
  assert.ok(noid.indexOf('data-gb="goal"') > 0 && noid.indexOf('data-gb="watch"') > 0);
  // 색
  const css = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(css.indexOf('.db-gb-b.on { background:color-mix(in srgb, var(--bk-kb) 24%') > 0);
  assert.ok(css.indexOf('.db-gb .db-goalchip {') > 0 && css.indexOf('.db-gb-b[aria-disabled="true"] { color:var(--orange)') > 0);
});
