// 협약 주기(NEXT 171, 12-13): 표시 한 줄·'AI 추측' 태그·변경 창 검사·요청·응답 해석·배선.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const tc = require('../js/termcycle.js');
const dash = require('../js/dashboard.js');

const ROOT = path.join(__dirname, '..');
const read = p => fs.readFileSync(path.join(ROOT, p), 'utf8');
const TODAY = new Date('2026-12-13T00:00:00');
const EST = { institution_id: 'i1', term_years: 4, source: 'estimate', is_estimated: true, rev_no: 0, manual: null, record_term: 3, can_edit: true, history: [], history_truncated: false,
  estimate: { term_years: 4, avg_years: 4, round_count: 2, rank_group: 'first', rounds: [{ term_from: '2015', term_to: '2018', years: 4 }, { term_from: '2019', term_to: '2022', years: 4 }] } };
const MAN = Object.assign({}, EST, { term_years: 5, source: 'manual', is_estimated: false, rev_no: 1,
  manual: { term_years: 5, reason: '제2026-10호 <b>공고문</b>', editor_name: '1대리', emp_verified: false, saved_at: '2026-12-13T09:10:00+09:00' },
  history: [{ rev_no: 1, action_cd: 'SAVE', term_years: 5, prev_term_years: null, est_years: 4, reason: '제2026-10호 공고문', editor_name: '1대리', emp_verified: false, saved_at: '2026-12-13T09:10:00+09:00' }] });
const okRes = (status, body) => Promise.resolve({ ok: status < 400, status: status, json: () => Promise.resolve(body) });

test('T1 valueHtml: 예측 = n년 + AI 추측 칩(말풍선에 회차·평균), 직접 = 태그 없이 직접 입력·이름·날짜, 기관 자료 = 값만, 없음 = 미확인', () => {
  const e = tc.valueHtml(EST);
  assert.ok(e.startsWith('<span class="v">4년</span> <span class="pt-chip est ai" title="금고 약정 회차: 2015 ~ 2018 4년, 2019 ~ 2022 4년 · 평균 4년">AI 추측<span class="sr-only">, '));
  assert.ok(!e.includes('1회 기준'));
  const one = tc.valueHtml(Object.assign({}, EST, { estimate: Object.assign({}, EST.estimate, { round_count: 1, rounds: [EST.estimate.rounds[0]] }) }));
  assert.ok(one.includes('<span class="db-why">1회 기준</span>') && one.includes('title="금고 약정 회차: 2015 ~ 2018 4년 · 평균 4년 · 1회 기준"'));
  const m = tc.valueHtml(MAN);
  assert.ok(m.includes('<span class="v">5년</span>') && m.includes('직접 입력 · 1대리 <span class="v">2026-12-13</span>') && !m.includes('AI 추측</span>'));
  assert.ok(m.includes('&lt;b&gt;공고문&lt;/b&gt;') && !m.includes('<b>공고문') && m.includes('지금 예측 4년(AI 추측)'));   // 근거는 이스케이프, 말풍선에 예측 참고
  assert.strictEqual(tc.valueHtml({ term_years: 3, source: 'record', is_estimated: false }), '<span class="v">3년</span>');
  assert.strictEqual(tc.valueHtml({ term_years: null, source: 'none', is_estimated: false }), '<span class="pop-unk">미확인</span>');
  assert.ok(tc.rowHtml(EST).startsWith('<dt>협약 주기</dt><dd><span class="v">'));
});

test('T2 check: 년 1~10 정수·근거 필수 100자, 본문은 term_years·reason·base_rev_no', () => {
  assert.deepStrictEqual(tc.check({ years: '', reason: '' }).need, ['협약 주기(년)', '근거']);
  ['0', '11', '4.5', 'abc', '-1', '100'].forEach(y => {
    const c = tc.check({ years: y, reason: '근거' });
    assert.deepStrictEqual([c.errors.length, c.errors[0].ids, c.errors[0].msg, c.body], [1, ['ie-tc-years'], '협약 주기는 1~10년 사이의 정수로 적으세요.', null], y);
  });
  const long = tc.check({ years: '5', reason: 'ㄱ'.repeat(101) });
  assert.deepStrictEqual([long.errors[0].ids, long.errors[0].msg], [['ie-tc-reason'], '근거는 100자까지 적을 수 있습니다(지금 101자).']);
  assert.deepStrictEqual(tc.check({ years: ' 5 ', reason: ' 제2026-10호 ' }, { baseRev: 2 }).body, { term_years: 5, reason: '제2026-10호', base_rev_no: 2 });
  assert.strictEqual(tc.check({ years: '10', reason: 'ㄱ'.repeat(100) }).body.term_years, 10);
});

test('T3 formOf·sameForm·formHtml: 직접 값이 있으면 채우고 [되돌리기]를 둔다, 없으면 비우고 되돌리기가 없다', () => {
  assert.deepStrictEqual(tc.formOf(MAN), { years: '5', reason: '제2026-10호 <b>공고문</b>' });
  assert.deepStrictEqual(tc.formOf(EST), { years: '', reason: '' });
  assert.ok(tc.sameForm({ years: ' 5', reason: 'a ' }, { years: '5', reason: 'a' }));
  const h = tc.formHtml(MAN);
  assert.ok(h.includes('value="5"') && h.includes('&lt;b&gt;') && h.includes('id="ie-tc-reset"') && h.includes('id="ie-tc-save" disabled') && h.includes('aria-required="true"'));
  assert.ok(!tc.formHtml(EST).includes('ie-tc-reset'));
});

test('T4 outcome: 201·200·409·400·그 밖', () => {
  assert.strictEqual(tc.outcome({ status: 201, body: { saved: true } }, 'save').kind, 'saved');
  assert.deepStrictEqual(tc.outcome({ status: 200, body: { saved: false, code: 'NO_CHANGE' } }, 'save'), { kind: 'nochange', msg: '바뀐 내용이 없어 저장하지 않았습니다.' });
  const st = tc.outcome({ status: 409, body: { detail: { code: 'STALE', message: '다른 사람이 먼저 고쳤습니다. 최신 값을 확인하고 다시 저장하세요.' } } }, 'save');
  assert.deepStrictEqual([st.kind, st.code, st.msg], ['stale', 'STALE', '다른 사람이 먼저 고쳤습니다. 최신 값을 확인하고 다시 저장하세요.']);
  assert.strictEqual(tc.outcome({ status: 409, body: { detail: { code: 'NO_MANUAL', message: '직접 고친 협약 주기가 없습니다. 화면을 새로 불러오세요.' } } }, 'reset').code, 'NO_MANUAL');
  assert.strictEqual(tc.outcome({ status: 409, body: null }, 'save').msg, '최신 값을 불러왔습니다. 확인한 뒤 다시 저장하세요.');
  const f = tc.outcome({ status: 400, body: { detail: { field: 'term_years', message: '협약 주기는 1~10년 사이의 정수로 적으세요.' } } }, 'save');
  assert.deepStrictEqual([f.kind, f.ids, f.msg], ['field', ['ie-tc-years'], '협약 주기는 1~10년 사이의 정수로 적으세요.']);
  assert.deepStrictEqual(tc.outcome({ status: 400, body: { detail: { field: 'reason', message: 'x' } } }, 'save').ids, ['ie-tc-reason']);
  assert.deepStrictEqual(tc.outcome({ status: 400, body: { detail: { field: 'reason', message: 'x' } } }, 'reset').ids, ['ie-tc-rs-why']);
  assert.strictEqual(tc.outcome({ status: 403, body: null }, 'save').kind, 'error');
  assert.strictEqual(tc.outcome({ status: 0, body: null }, 'save').kind, 'error');
});

test('T5 요청: GET 한 번만, POST 경로·머리글·본문, 기관이 바뀌면 다시, 서버 모드가 아니면 null', async () => {
  const calls = [];
  tc.env.store = { isServerMode: () => false, loadSession: () => ({ emp: 'e1' }) };
  tc.env.fetch = () => okRes(200, EST);
  tc.reset();
  assert.strictEqual(tc.view('i1'), null);
  tc.env.store = { isServerMode: () => true, loadSession: () => ({ emp: 'e1' }) };
  tc.env.fetch = (u, o) => { calls.push({ u: u, o: o }); return okRes(o ? 201 : 200, EST); };
  tc.reset();
  let fired = 0; const off = tc.onChange(() => { fired += 1; });
  assert.strictEqual(tc.view('i1').st, 'loading');
  await new Promise(r => setTimeout(r, 0));
  const v = tc.view('i1');
  assert.deepStrictEqual([v.st, v.data.term_years, calls.length, fired], ['ok', 4, 1, 1]);   // 두 번째 view는 다시 받지 않는다
  assert.strictEqual(calls[0].u, '/institutions/i1/term-cycle');
  await tc.save('i1', { term_years: 5, reason: '근거', base_rev_no: 0 });
  await tc.resetToEstimate('i1', { base_rev_no: 1 });
  assert.deepStrictEqual([calls[1].u, calls[1].o.method, calls[1].o.headers['X-Screen-Id'], calls[1].o.headers['X-Button-Id']], ['/institutions/i1/term-cycle', 'POST', 'institution_edit', 'save_term_cycle']);
  assert.deepStrictEqual(JSON.parse(calls[1].o.body), { term_years: 5, reason: '근거', base_rev_no: 0 });
  assert.deepStrictEqual([calls[2].u, calls[2].o.headers['X-Button-Id']], ['/institutions/i1/term-cycle/reset', 'reset_term_cycle']);
  tc.view('i2'); await new Promise(r => setTimeout(r, 0));
  assert.strictEqual(calls[3].u, '/institutions/i2/term-cycle');
  off(); tc.env.store = null; tc.env.fetch = null; tc.reset();
});

test('T6 머리글 이름은 서버 InstUiIds와 같다', () => {
  const java = fs.readFileSync(path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'InstUiIds.java'), 'utf8');
  [tc.SCREEN, tc.BTN.save, tc.BTN.reset].forEach(id => assert.ok(java.indexOf('"' + id + '"') > 0, id));
});

test('T7 상세 기관 정보: 협약 주기 줄이 약정 기간 뒤에 오고, 서버 값이 오면 \'(n년)\'(기관 자료값)은 빠진다. 응답이 없으면 지금 모양 그대로', () => {
  const rec = { name: '가시', type: '지자체', region: '11', contractEnd: '2027-06-30', confirmed: false, lastBid: '2022-12-01', term: 3 };
  const it = dash.itemForRec(rec, TODAY);
  const none = dash.paneHtml(it, { act: 'none', today: TODAY });
  assert.ok(none.includes('(3년)') && !none.includes('협약 주기'));
  const off = dash.paneHtml(it, { act: 'none', today: TODAY, term: { st: 'loading', code: 0, data: null } });
  assert.ok(off.includes('(3년)') && !off.includes('협약 주기'));
  const h = dash.paneHtml(it, { act: 'none', today: TODAY, term: { st: 'ok', code: 0, data: EST } });
  assert.ok(h.includes('<dt>협약 주기</dt><dd><span class="v">4년</span> <span class="pt-chip est ai"') && !h.includes('(3년)'));
  assert.ok(h.indexOf('<dt>약정 기간</dt>') < h.indexOf('<dt>협약 주기</dt>') && h.indexOf('<dt>협약 주기</dt>') < h.indexOf('<dt>지난 금고 선정일</dt>'));
  const m = dash.paneHtml(it, { act: 'none', today: TODAY, term: { st: 'ok', code: 0, data: MAN } });
  assert.ok(m.includes('직접 입력 · 1대리') && !m.includes('AI 추측</span>'));
});

test('T9 지연 관문: 접수 중(마감일 있음) 공고 + 지연 기록 → delayed 아님, 마감일 미확인·공고 없음·접수 마감 지남 + 지연 → delayed', () => {
  const day = n => { const d = new Date(TODAY); d.setDate(d.getDate() + n); return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0'); };
  const mk = (days, extra) => Object.assign({ name: '가', type: '지자체', region: '11', institutionId: 'I1', confirmed: true, contractEnd: day(days) }, extra || {});
  const snap = { today: day(0), byId: { I1: { institution_id: 'I1', status_cd: 'DELAYED' } } };
  const gate = r => dash.proposeGate(r, { today: TODAY, snap: snap });
  const g1 = gate(mk(-3, { receiveTo: day(5) }));
  assert.notStrictEqual(g1, 'delayed');
  assert.strictEqual(g1, 'confirm');
  assert.strictEqual(gate(mk(40)), 'delayed');
  assert.strictEqual(gate(mk(-9, { receiveTo: day(-1) })), 'delayed');
  assert.strictEqual(gate(mk(-10)), 'delayed');   // 마감일 미확인(공고 후 10일)
  assert.strictEqual(gate(mk(-31)), 'delayed');   // 마감일 미확인(공고 후 31일)
});

test('T10 기관 정보 수정: 협약 주기 묶음이 있으면 옛 입찰주기 칸이 없고, 없으면 그대로 있다. 숨긴 칸은 저장 본문에 안 실린다', () => {
  const ie = require('../js/instedit.js');
  const rec = { name: '가', type: '지자체', region: '11', term: 3 };
  const hid = ie.basicHtml(rec, { server: true, hideTerm: true });
  assert.ok(!hid.includes('data-f="term"') && !hid.includes('입찰주기') && hid.includes('data-f="name"'));
  assert.ok(ie.basicHtml(rec, { server: true }).includes('data-f="term"'));
  const base = ie.basicValues(rec), vals = Object.assign({}, base); delete vals.term; vals.lat = '37.5';
  assert.ok(!('term' in ie.basicPatch(base, vals)));
});

test('T8 배선: script 순서·alert/confirm 없음·instedit/dashboard 연결·CSS 새 hex 없음', () => {
  const html = read('index.html');
  const at = s => html.indexOf('<script src="js/' + s + '"></script>');
  assert.ok(at('termcycle.js') > at('instedit.js') && at('termcycle.js') > at('errtext.js') && at('termcycle.js') < at('dashboard.js'));
  const src = read('js/termcycle.js');
  assert.ok(!/\balert\(/.test(src) && !/\bconfirm\(/.test(src) && !/#[0-9a-fA-F]{3,6}\b/.test(src));
  assert.ok(/role="alert"/.test(src) && /role="status"/.test(src) && /aria-invalid/.test(src) && /aria-required/.test(src));
  const ie = read('js/instedit.js'), db = read('js/dashboard.js');
  assert.ok(/S\.termCtl/.test(ie) && /root\.termcycle\.groupHtml\(\)/.test(ie) && /out\.push\('협약 주기'\)/.test(ie));
  assert.ok(/termView\(it\.rec\)/.test(db) && /termView\(m\.rec\)/.test(db) && /offTerm/.test(db));
  const css = html.slice(html.indexOf('/* 협약 주기(NEXT 171)'), html.indexOf('/* 기관 편집 창 끝 */'));
  assert.ok(css.length > 100 && !/#[0-9a-fA-F]{3,6}\b/.test(css) && /\.pt-chip\.est\.ai/.test(css));
});
