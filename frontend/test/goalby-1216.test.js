// 12-16: 이미 목표인 기관의 '설정 팀' 표시 — items[].set_by_dept_name·set_by_team_name·set_by_own_team 계약.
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
const REC_MUNI = { name: '한국수치모델개발원', institutionId: 'I9', region: '11', type: '지자체', contractEnd: logic.localDateStr(new Date(2027, 2, 1)), confirmed: true };
const IT = dash.itemForRec(REC_MUNI, TODAY);
const SCOPE = { restricted: true, team_cd: 'PUB', team_name: '공공기관팀', allowed_types: ['공공기관'], blocked_types: ['지자체'] };
function data(o) { return Object.assign({ year: 2026, can_edit: true, goal_change_mode: 'APPROVAL', items: [], watch_items: [], pending_goal_items: [] }, o || {}); }
const OTHER = { institution_id: 'I9', set_by_dept_name: '영업1부', set_by_team_name: '지자체팀', set_by_own_team: false };

test('goalByOf: set_by_own_team 으로만 판정(이름 비교 없음), null 이면 in_team_scope === false 일 때만 다른 팀', function () {
  assert.strictEqual(dash.goalByOf(null), null);
  assert.strictEqual(dash.goalByOf({ set_by_own_team: true, set_by_team_name: '다른이름팀' }), null);
  assert.deepStrictEqual(dash.goalByOf(OTHER), { other: true, label: '영업1부 지자체팀' });
  assert.deepStrictEqual(dash.goalByOf({ set_by_own_team: false, set_by_dept_name: '영업1부', set_by_team_name: null }), { other: true, label: '영업1부' });
  assert.deepStrictEqual(dash.goalByOf({ set_by_own_team: false }), { other: true, label: '' });
  assert.deepStrictEqual(dash.goalByOf({ set_by_own_team: null, in_team_scope: false }), { other: true, label: '' });
  assert.deepStrictEqual(dash.goalByOf({ in_team_scope: false, set_by_team_name: '지자체팀' }), { other: true, label: '' });
  assert.strictEqual(dash.goalByOf({ set_by_own_team: null }), null);
  assert.strictEqual(dash.goalByOf({ set_by_own_team: null, in_team_scope: true }), null);
  assert.strictEqual(dash.goalByOf({ set_by_team_name: '공공기관팀' }), null);
});

test('goalBtnModel: 다른 팀 설정 목표 → goal on, noScope 없음, goalBy. 아직 목표 없는 범위 밖은 noScope 유지', function () {
  const m = dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE, items: [OTHER] }) });
  assert.strictEqual(m.goal, 'on'); assert.strictEqual(m.noScope, undefined); assert.strictEqual(m.goalBy.other, true);
  assert.strictEqual(dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE, items: [{ institution_id: 'I9', set_by_own_team: true }] }) }).goalBy, undefined);
  assert.strictEqual(dash.goalBtnModel(REC_MUNI, { data: data({ goal_scope: SCOPE }) }).noScope, true);
});

test('goalBtnHtml: 다른 팀 설정이면 칩 + 설정 팀 글씨, 우리 팀이면 없음, 라벨은 esc', function () {
  const h = dash.goalBtnHtml(IT, dash.goalBtnModel(REC_MUNI, { data: data({ items: [OTHER] }) }), { idp: 'db-gb-' });
  assert.ok(h.indexOf('db-goalchip') > 0 && h.indexOf('class="db-gb-by" id="db-gb-by">영업1부 지자체팀 설정<') > 0 && h.indexOf('목표 지정 불가') < 0);
  const own = dash.goalBtnHtml(IT, dash.goalBtnModel(REC_MUNI, { data: data({ items: [{ institution_id: 'I9', set_by_own_team: true }] }) }), { idp: 'db-gb-' });
  assert.ok(own.indexOf('db-goalchip') > 0 && own.indexOf('db-gb-by') < 0);
  const nm = dash.goalBtnHtml(IT, dash.goalBtnModel(REC_MUNI, { data: data({ items: [{ institution_id: 'I9', set_by_own_team: false }] }) }), { idp: 'db-gb-' });
  assert.ok(nm.indexOf('설정 팀 미상') > 0);
  const x = dash.goalBtnHtml(IT, dash.goalBtnModel(REC_MUNI, { data: data({ items: [{ institution_id: 'I9', set_by_own_team: false, set_by_team_name: 'a<b' }] }) }), { idp: 'db-gb-' });
  assert.ok(x.indexOf('a&lt;b 설정') > 0 && x.indexOf('a<b') < 0);
});

test('goalByNoteHtml: 관심 여부별 문구, goalBy 없으면 빈 글, db-note(노랑 아님)', function () {
  const mk = function (watch) { return dash.goalBtnModel(REC_MUNI, { data: data({ items: [OTHER], watch_items: watch ? [{ institution_id: 'I9' }] : [] }) }); };
  const a = dash.goalByNoteHtml(mk(false), 'db-gb-note');
  assert.ok(a.indexOf('class="db-note" id="db-gb-note"') > 0 && a.indexOf('영업1부 지자체팀이 목표 기관으로 설정했습니다') > 0 && a.indexOf('[관심 기관 +]으로 등록하면 제안 사전준비를 시작할 수 있습니다.') > 0 && a.indexOf('db-warn') < 0);
  assert.ok(dash.goalByNoteHtml(mk(true), 'x').indexOf('관심 기관으로 등록돼 있어 [제안 준비 시작]으로') > 0);
  assert.ok(dash.goalByNoteHtml({ goal: 'on', watch: 'add', goalBy: { other: true, label: '' } }, 'x').indexOf('다른 부서·팀이') > 0);
  assert.strictEqual(dash.goalByNoteHtml(null, 'x'), '');
  assert.strictEqual(dash.goalByNoteHtml({ goal: 'on' }, 'x'), '');
});

test('paneHtml/popupHtml 자리: 상세 칸은 .db-sub 뒤·.db-act 앞, 팝업은 note 맨 앞', function () {
  const n = '<p class="db-note">N</p>';
  const p = dash.paneHtml(IT, { act: 'open', today: TODAY, gbNoteHtml: n });
  assert.ok(p.indexOf(n) > 0 && p.indexOf(n) < p.indexOf('<div class="db-act">'));
  const pp = dash.popupHtml(IT, { act: 'open', today: TODAY, gbNoteHtml: n });
  assert.ok(pp.note.indexOf(n) === 0 && pp.bar.indexOf('db-note') < 0 && pp.body.indexOf('db-note') < 0);
  assert.ok(dash.paneHtml(IT, { act: 'open', today: TODAY }).indexOf('db-note') < 0);
});

test('배선·CSS: 다른 팀 목표는 제안 준비 현황으로 보내지 않고, 새 CSS 규칙에 hex 없음', function () {
  assert.ok(D.indexOf('&& !goalOther(it.rec)') > 0 && D.indexOf('&& !goalOther(m.rec)') > 0);
  assert.ok(D.indexOf("gbNoteHtml: gbNoteMarkup(it, 'db-gb-')") > 0 && D.indexOf("m.goalBtn ? gbNoteMarkup(") > 0);
  ['.db-note {', '.dm-note > .db-note {', '.dm-bar .db-gb-by { display:none; }', '.db-gb-by {'].forEach(function (s) { assert.ok(CSS.indexOf(s) > 0, s); });
  ['.db-note', '.db-gb-by'].forEach(function (sel) {
    const rule = (CSS.match(new RegExp('^\\s*' + sel.replace('.', '\\.') + ' \\{[^}]*\\}', 'm')) || [''])[0];
    assert.ok(rule && !/#[0-9a-fA-F]{3,6}\b/.test(rule), sel);
  });
});

test('종류로 환산한 설정 팀에는 추정 표시를 붙인다', function () {
  assert.deepStrictEqual(dash.goalByOf({ set_by_own_team: false, set_by_dept_name: '가상부서', set_by_team_name: '가상팀', set_by_basis: 'TYPE_OWNER' }),
    { other: true, label: '가상부서 가상팀 (기관 종류로 추정)' });
  assert.deepStrictEqual(dash.goalByOf({ set_by_own_team: false, set_by_dept_name: '가상부서', set_by_team_name: '가상팀', set_by_basis: 'SETTER' }),
    { other: true, label: '가상부서 가상팀' });
});
