// 12-16: [제안 준비 시작] 이름 통일 + 실패 안내(노랑) + 목표 지정 불가 태그(goal_scope / in_team_scope).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const dash = require('../js/dashboard.js');
const logic = require('../js/logic.js');

const ROOT = path.join(__dirname, '..');
const D = fs.readFileSync(path.join(ROOT, 'js', 'dashboard.js'), 'utf8').replace(/\r\n/g, '\n');
const CSS = fs.readFileSync(path.join(ROOT, 'index.html'), 'utf8');
const TODAY = new Date('2026-12-16T00:00:00');
const mk = function (type) { return { name: '한국수치모델개발원', institutionId: 'I9', region: '11', type: type, contractEnd: logic.localDateStr(new Date(2027, 2, 1)), confirmed: true }; };
const REC = mk('공공기관'), REC_MUNI = mk('지자체');
const IT = dash.itemForRec(REC_MUNI, TODAY);
const SCOPE = { restricted: true, team_cd: 'PUB', team_name: '공공기관팀', allowed_types: ['공공기관'], blocked_types: ['지자체'] };
function data(o) { return Object.assign({ year: 2026, can_edit: true, goal_change_mode: 'APPROVAL', items: [], watch_items: [], pending_goal_items: [] }, o || {}); }
const ids = function (a) { return a.map(function (i) { return { institution_id: i }; }); };

test('goalScopeOk: restricted 가 아니면 제한 없음, restricted 이고 blocked_types 에 있으면(옛 이름은 접어서) false', function () {
  [undefined, null, {}, { goal_scope: null }, { goal_scope: { restricted: false, blocked_types: ['지자체'] } }, { goal_scope: { restricted: true } }, { goal_scope: { restricted: true, blocked_types: null } }].forEach(function (d) { assert.strictEqual(dash.goalScopeOk(REC_MUNI, d), true); });
  assert.strictEqual(dash.goalScopeOk(REC, { goal_scope: SCOPE }), true);
  assert.strictEqual(dash.goalScopeOk(REC_MUNI, { goal_scope: SCOPE }), false);
  assert.strictEqual(dash.goalScopeOk(mk('공기업'), { goal_scope: { restricted: true, blocked_types: ['공공기관'] } }), false);   // 공기업 → 공공기관으로 접힘
  assert.strictEqual(dash.goalScopeOk(mk('공기업'), { goal_scope: SCOPE }), true);
  assert.strictEqual(dash.goalScopeOk(mk('대학병원'), { goal_scope: { restricted: true, blocked_types: ['병원'] } }), false);
  assert.strictEqual(dash.goalScopeOk(REC_MUNI, { goal_scope: { restricted: true, blocked_types: [] } }), true);
  assert.strictEqual(dash.goalScopeOk({}, { goal_scope: SCOPE }), true);                     // rec.type 없음 → 화면은 막지 않음
  assert.strictEqual(dash.goalScopeOk(null, { goal_scope: SCOPE }), true);
});

test('goalBtnModel: 범위 밖 + 아직 목표 아님, 또는 목표인데 in_team_scope === false 일 때만 noScope', function () {
  assert.deepStrictEqual(dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE }) }), { goal: 'add', watch: 'add', canGoal: true, mode: 'APPROVAL', noScope: true });
  assert.deepStrictEqual(dash.goalBtnModel(REC, { data: data({ goal_scope: SCOPE }) }), { goal: 'add', watch: 'add', canGoal: true, mode: 'APPROVAL' });
  assert.deepStrictEqual(dash.goalBtnModel(REC_MUNI, { data: data() }), { goal: 'add', watch: 'add', canGoal: true, mode: 'APPROVAL' });   // 옛 서버(goal_scope 없음)
  assert.strictEqual(dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE, items: ids(['I9']) }) }).noScope, undefined);          // 이미 목표(in_team_scope 없음) → 칩 그대로
  const off = dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE, items: [{ institution_id: 'I9', in_team_scope: false }] }) });
  assert.strictEqual(off.goal, 'on'); assert.strictEqual(off.noScope, true);
  assert.strictEqual(dash.goalBtnModel(REC_MUNI, { data: data({ items: [{ institution_id: 'I9', in_team_scope: true }] }) }).noScope, undefined);
  assert.strictEqual(dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE, pending_goal_items: ids(['I9']) }) }).noScope, undefined);
  assert.strictEqual(dash.goalBtnModel(REC_MUNI, { data: null }), null);
});

test('goalBtnHtml: noScope → [목표 지정 불가] 태그(칩·[목표 기관 +] 대신), 관심은 그대로', function () {
  const m = dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE }) });
  const h = dash.goalBtnHtml(IT, m, { idp: 'db-gb-' });
  assert.ok(h.indexOf('class="db-gb-b db-gb-no" id="db-gb-goal" data-gb="goalno" aria-disabled="true"') > 0 && h.indexOf('>목표 지정 불가</button>') > 0);
  assert.ok(h.indexOf('목표 기관 +') < 0 && h.indexOf('>관심 기관 +</button>') > 0 && h.indexOf('data-gb="watch"') > 0);
  const on = dash.goalBtnHtml(IT, dash.goalBtnModel(REC_MUNI, { data: data({ items: [{ institution_id: 'I9', in_team_scope: false }] }) }), { idp: 'db-gb-' });
  assert.ok(on.indexOf('db-goalchip') < 0 && on.indexOf('>목표 지정 불가</button>') > 0);   // 이미 목표여도 다른 팀 소관이면 칩 대신 태그
  const inScope = dash.goalBtnHtml(IT, dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE, items: ids(['I9']) }) }), { idp: 'db-gb-' });
  assert.ok(inScope.indexOf('db-goalchip') > 0 && inScope.indexOf('목표 지정 불가') < 0);
  assert.ok(dash.goalBtnHtml(IT, m, { idp: 'db-gb-', noGoal: true }).indexOf('목표 지정 불가') < 0);   // 개원 확인 필요 기관은 목표 단추 자체가 없다
});

test('단추 이름 통일: 진행 중(open)도 시작 전(start)도 [제안 준비 시작], [사전준비 열기] 단추는 없다', function () {
  assert.strictEqual(dash.START_LABEL, '제안 준비 시작');
  const op = dash.actHtml(IT, { act: 'open' }), po = dash.actParts(IT, { act: 'open' }), st = dash.actHtml(IT, { act: 'start' });
  assert.ok(op.indexOf('id="db-open">제안 준비 시작</button>') > 0 && po.main.indexOf('id="db-open">제안 준비 시작</button>') >= 0);
  assert.ok(st.indexOf('id="db-start"') > 0 && st.indexOf('>제안 준비 시작</button>') > 0 && st.indexOf('제안 사전준비 시작') < 0);
  [op, po.main, st].forEach(function (s) { assert.ok(s.indexOf('사전준비 열기') < 0); });
  assert.ok(D.indexOf('사전준비 열기</button>') < 0);
});

test('hintHtml/startHint: 노란 안내 마크업은 esc, 이유 + 대신 할 일, 없으면 빈 글', function () {
  assert.strictEqual(dash.hintHtml(null), '');
  assert.strictEqual(dash.hintHtml({ msg: '' }), '');
  const h = dash.hintHtml({ msg: 'a<b', tips: ['x&y', '', 'z'] }, 'db-warn');
  assert.ok(h.indexOf('<div class="db-warn" id="db-warn" role="alert"><p class="db-warn-m"><span class="db-warn-i" aria-hidden="true">!</span><span class="sr-only">안 됨: </span>a&lt;b</p>') === 0 && h.indexOf('<li>x&amp;y</li><li>z</li>') > 0 && h.indexOf('<li></li>') < 0);
  const nv = dash.startHint('noview', { names: ['대리 A'] });
  assert.ok(nv.msg.indexOf('대리 A 담당으로') === 0 && nv.tips.join('|').indexOf('대리 A에게') >= 0 && nv.tips.join('|').indexOf('영업팀장') > 0);
  assert.ok(dash.startHint('noview', {}).msg.indexOf('다른 담당자') === 0);
  assert.ok(dash.startHint('open').tips[0].indexOf('[영업추진 준비 › 제안 준비 › 대시보드]') >= 0);
  assert.ok(dash.startHint('settings').tips[0].indexOf('[목표/관심 기관 설정]') >= 0);
  assert.ok(dash.startHint('fail', { msg: '서버 문구', status: 403 }).tips[0].indexOf('권한') >= 0);
  assert.ok(dash.startHint('fail', { msg: '서버 문구', status: 500 }).tips[0].indexOf('[제안 준비 시작]') >= 0);
  const g = dash.startHint('goalno', { rec: REC_MUNI, scope: SCOPE, watchOn: false });
  assert.ok(g.msg.indexOf('다른 팀 소관') > 0 && g.msg.indexOf('공공기관팀에서는 목표 기관으로 지정할 수 없습니다') > 0 && g.tips[0].indexOf('[관심 기관 +]') >= 0 && g.tips[1].indexOf('영업팀장') >= 0);
  assert.strictEqual(dash.startHint('goalno', { rec: REC_MUNI, scope: SCOPE, watchOn: true }).tips.length, 1);   // 이미 관심이면 [관심 기관 +] 안내는 뺀다
  const al = dash.startHint('goalno', { rec: REC_MUNI, scope: SCOPE, already: true });
  assert.ok(al.msg.indexOf('이미 목표로 등록돼 있으나 다른 팀 소관이라') > 0 && al.msg.indexOf('지정·변경할 수 없습니다') > 0);
});

test('팀 미배정(restricted + allowed_types 빈 배열): 종류와 무관하게 목표 지정 불가, 안내 문구는 다른 팀 소관과 분기', function () {
  const NOTEAM = { restricted: true, team_cd: '', team_name: '', allowed_types: [], blocked_types: [] };
  [REC, REC_MUNI, mk(''), {}].forEach(function (r) { assert.strictEqual(dash.goalScopeOk(r, { goal_scope: NOTEAM }), false); });
  assert.strictEqual(dash.goalScopeOk(REC, { goal_scope: { restricted: false, allowed_types: [] } }), true);   // 제한 없음이면 빈 배열이어도 통과
  assert.strictEqual(dash.goalScopeOk(REC, { goal_scope: { restricted: true, allowed_types: ['공공기관'], blocked_types: [] } }), true);
  assert.strictEqual(dash.goalBtnModel(REC, { data: data({ goal_scope: NOTEAM }) }).noScope, true);
  const h = dash.startHint('goalno', { rec: REC, scope: NOTEAM });
  assert.strictEqual(h.msg, '소속 팀이 지정되지 않아 목표 기관을 지정할 수 없습니다.');
  assert.deepStrictEqual(h.tips, ['관리자에게 팀 배정을 요청하세요.']);
  assert.ok(dash.startHint('goalno', { rec: REC_MUNI, scope: SCOPE }).msg.indexOf('다른 팀 소관') > 0);   // 다른 팀 소관 문구는 그대로
});

test('hintHtml: role="alert"는 처음 그릴 때만, 다시 그려도 반복 낭독 없음 + 아이콘·안 됨 글자', function () {
  const hint = { msg: '안내', tips: [] };
  const a = dash.hintHtml(hint, 'x'), b = dash.hintHtml(hint, 'x');
  assert.ok(a.indexOf('role="alert"') > 0 && b.indexOf('role="alert"') < 0);
  assert.ok(b.indexOf('<span class="db-warn-i" aria-hidden="true">!</span><span class="sr-only">안 됨: </span>안내') > 0);
  assert.ok(dash.hintHtml({ msg: '안내' }, 'x').indexOf('role="alert"') > 0);   // 새 안내 객체는 다시 낭독
});

test('문구: 진행 중 건 이유·등록 안 된 기관·연결 실패 팁', function () {
  assert.ok(dash.actParts(IT, { act: 'open' }).why === '이미 진행 중인 건이 있습니다. 누르면 그 건을 엽니다.');
  assert.ok(dash.startHint('noid').msg.indexOf('시스템에 등록되지 않은 기관') === 0);
  assert.deepStrictEqual(dash.startHint('offline').tips, ['잠시 뒤 다시 누르세요. 계속되면 개발부서에 알려 주세요.']);
});

test('안내 자리: 상세 칸은 단추 줄 바로 위(act)·머리 아래(head), 팝업은 note, 안내가 없으면 기존 마크업 그대로', function () {
  const hint = { where: 'act', msg: 'm', tips: ['t'] };
  const a = dash.paneHtml(IT, { act: 'open', today: TODAY, hint: hint });
  assert.ok(a.indexOf('<div class="db-act"><div class="db-warn"') > 0 && a.indexOf('class="db-warn"') > a.indexOf('<div class="db-act">') && a.indexOf('class="db-warn"') < a.indexOf('id="db-open"'));
  const hd = dash.paneHtml(IT, { act: 'open', today: TODAY, hint: { where: 'head', msg: 'm' } });
  assert.ok(hd.indexOf('class="db-warn"') < hd.indexOf('<div class="db-act">') && hd.split('class="db-warn"').length === 2);   // 하나만(본문 쪽)
  assert.ok(dash.paneHtml(IT, { act: 'open', today: TODAY }).indexOf('db-warn') < 0);
  const p = dash.popupHtml(IT, { act: 'open', today: TODAY, hint: hint });
  assert.ok(p.note.indexOf('<div class="db-warn" id="dm-warn"') === 0 && p.note.indexOf('이미 진행 중인 건이 있습니다. 누르면 그 건을 엽니다.') > p.note.indexOf('</div>') && p.bar.indexOf('db-warn') < 0 && p.body.indexOf('db-warn') < 0);
  assert.ok(dash.popupHtml(IT, { act: 'none', today: TODAY, nameId: 'dm-name' }).note.indexOf('db-warn') < 0);   // 안내가 없으면 노란 박스는 없다(기존 '합니다' 문구는 그대로)
});

test('CSS: .db-warn는 기존 노랑 강조 규칙(32% 틴트 + 주황 2px), 새 hex 없음, 태그는 aria-disabled 주황 규칙 뒤', function () {
  const rule = (CSS.match(/^\s*\.db-warn \{[^}]*\}/m) || [''])[0];
  assert.ok(rule.indexOf('color-mix(in srgb, var(--bk-kb) 32%, var(--panel))') > 0 && rule.indexOf('2px solid var(--orange)') > 0 && rule.indexOf('color:var(--fg)') > 0 && !/#[0-9a-fA-F]{3,6}\b/.test(rule));
  assert.ok(CSS.indexOf('.dm-note > .db-warn {') > 0 && CSS.indexOf('.db-pane-body > .db-warn {') > 0);
  assert.ok(CSS.indexOf('.db-gb-b.db-gb-no {') > CSS.indexOf('.db-gb-b[aria-disabled="true"] {'));
});

test('배선(소스): 실패는 노란 안내로, gbClick은 goalno를 aria-disabled 검사보다 먼저, 선택을 바꾸면 안내를 지운다', function () {
  assert.ok(D.indexOf('flash(prepNoViewMsg(') < 0 && D.indexOf('dmFlash(prepNoViewMsg(') < 0);
  assert.ok(D.indexOf("case 'db-open': { const it = findItem(st.sel); const p = it && activeFor(it.rec); st.hint = null; if (!goPrep(p)) paneHint(") > 0);
  assert.ok(D.indexOf("case 'db-open': { const p = dmActives(m); m.hint = null; if (p && goPrep(p)) dash.closeDetail(false); else dmHint(m,") > 0);
  assert.ok(D.indexOf("if (kind === 'goalno')") > 0 && D.indexOf("if (kind === 'goalno')") < D.indexOf("btn.getAttribute('aria-disabled') === 'true'"));
  assert.ok(/st\.sel = key; st\.confirm = false; st\.hint = null;/.test(D));
  assert.ok(D.indexOf('hint: st.hint') > 0 && D.indexOf('hint: m.hint || null') > 0);
  assert.ok(D.indexOf("dash.startHint('fail', { msg: f.msg, status: x.r.status })") > 0 && D.indexOf("dash.startHint('offline')") > 0);
});
