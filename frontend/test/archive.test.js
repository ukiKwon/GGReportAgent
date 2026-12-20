// 기관 아카이브 검색(12-18, js/archive.js) — 순수 함수 + 연결 소스 단언(index.html·app.js·nav.js).
// 규칙집: docs/화면규칙/기관 아카이브 검색.md. 서버 계약: ArchiveController(/archive/*), 화면 X-Screen-Id archive + 버튼 6종.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const archive = require('../js/archive.js');

const ROOT = path.join(__dirname, '..');
const read = function (p) { return fs.readFileSync(path.join(ROOT, p), 'utf8'); };
const HTML = read('index.html');
const SRC = read('js/archive.js');

const CITE = { cite_id: 'c1', kind: 'MEMO', id: 'MEMO~bc-1~FIN_COMMITTEE~1~3', date: '2026-11-03', at: '2026-11-02T15:00:00.000Z', author: '과장 A', team: '영업팀',
  snippet: '금리 우대 폭 협의', institution_id: 'I1', institution_name: '서울특별시교육청', stage_cd: 'FIN_COMMITTEE' };
const MIN = { cite_id: 'c2', kind: 'MINUTES', id: 'MINU~7~12', date: '2026-11-10', at: '2026-11-10T01:00:00.000Z', author: '이사 갑', team: null,
  snippet: '30억(가상)', institution_id: 'I1', institution_name: '서울특별시교육청', stage_cd: 'BOARD' };
function resp(o) {
  return Object.assign({ query_id: 'aq-1', demo: false,
    answer: { mode: 'EXTRACT', sentences: [{ text: '금리 우대 폭을 협의했습니다.', cite_ids: ['c1'] }, { text: '이사회에서 30억(가상)이 언급됐습니다.', cite_ids: ['c2', 'c2'] }], message: null, fallback_cd: null, model: null },
    citations: [CITE, MIN], counts: { records: 12, matched: 2 }, truncated: false }, o || {});
}

// ── 계약 ──────────────────────────────────────────────────────────────
test('화면·버튼 식별자: 서버 ArchiveUiIds 허용 목록과 1:1(시험이 서버 소스와 대조)', function () {
  const java = fs.readFileSync(path.join(ROOT, '..', 'kgi-ggreport-web', 'src', 'main', 'java', 'com', 'kbstar', 'kgi', 'ggreport', 'web', 'support', 'ArchiveUiIds.java'), 'utf8');
  const btns = (java.match(/BUTTONS[\s\S]*?\)\)\);/)[0].match(/"([a-z_]+)"/g) || []).map(function (s) { return s.replace(/"/g, ''); });
  assert.deepStrictEqual(Object.keys(archive.BTN).map(function (k) { return archive.BTN[k]; }).sort(), btns.sort());
  assert.strictEqual(archive.SCREEN, 'archive');
  assert.ok(Object.isFrozen(archive.BTN));
});

test('headers: 화면·버튼 + (본문이 있을 때만) JSON. 사번은 app.js 덮개가 붙인다', function () {
  assert.deepStrictEqual(archive.headers('ask', true), { 'X-Screen-Id': 'archive', 'X-Button-Id': 'ask', 'Content-Type': 'application/json' });
  assert.deepStrictEqual(archive.headers('history_list', false), { 'X-Screen-Id': 'archive', 'X-Button-Id': 'history_list' });
});

test('buildBody: 비어 있는 거르기는 싣지 않고, 종류는 하나만 골랐을 때만 kinds 로', function () {
  assert.deepStrictEqual(archive.buildBody({ question: '  금리는?  ' }), { question: '금리는?' });
  assert.deepStrictEqual(archive.buildBody({ question: 'q', presetId: 'Q1', institutionId: 'I1', kind: 'MINUTES', dateFrom: '2026-01-01', dateTo: '2026-12-31' }),
    { question: 'q', preset_id: 'Q1', institution_id: 'I1', kinds: ['MINUTES'], date_from: '2026-01-01', date_to: '2026-12-31' });
  assert.strictEqual(archive.buildBody({ question: 'q', kind: '' }).kinds, undefined);
  assert.strictEqual(archive.buildBody({ question: 'q', kind: 'X' }).kinds, undefined);   // 모르는 종류는 보내지 않는다
  assert.deepStrictEqual(archive.buildBody(null), { question: '' });
});

test('canAsk: 1~300자, 전송 중에는 못 보낸다', function () {
  assert.strictEqual(archive.canAsk({ text: '질문' }), true);
  assert.strictEqual(archive.canAsk({ text: '   ' }), false);
  assert.strictEqual(archive.canAsk({ text: 'a'.repeat(300) }), true);
  assert.strictEqual(archive.canAsk({ text: 'a'.repeat(301) }), false);
  assert.strictEqual(archive.canAsk({ text: '질문', sending: true }), false);
  assert.strictEqual(archive.canAsk(null), false);
});

test('filterError·filtersFrom', function () {
  assert.strictEqual(archive.filterError({ from: '2026-02-01', to: '2026-01-01' }) !== '', true);
  assert.strictEqual(archive.filterError({ from: '2026-01-01', to: '2026-02-01' }), '');
  assert.strictEqual(archive.filterError({ from: '2026-01-01' }), '');
  assert.deepStrictEqual(archive.filtersFrom({ institution_id: 'I1', kinds: ['MEMO'], date_from: '2026-01-01', date_to: null }), { inst: 'I1', kind: 'MEMO', from: '2026-01-01', to: '' });
  assert.deepStrictEqual(archive.filtersFrom({ kinds: ['MEMO', 'MINUTES'] }), { inst: '', kind: '', from: '', to: '' });
  assert.deepStrictEqual(archive.filtersFrom(null), { inst: '', kind: '', from: '', to: '' });
});

test('errorText: 상태 코드를 싣지 않고, 404(권한 밖·없음·꺼짐)는 한 문구라 있는 기록을 드러내지 않는다', function () {
  [0, 400, 401, 403, 404, 429, 500].forEach(function (s) {
    const t = archive.errorText(s, '');
    assert.ok(t && !/\d{3}/.test(t), String(s) + ' ' + t);
  });
  assert.strictEqual(archive.errorText(404, ''), archive.errorText(404, 'ANYTHING'));
  assert.strictEqual(archive.errorText(404, ''), archive.HIDDEN_TEXT);
  assert.notStrictEqual(archive.errorText(403, 'VERIFIED_REQUIRED'), archive.errorText(403, ''));
  assert.ok(archive.errorText(400, 'BAD_QUESTION').indexOf('300') >= 0);
  assert.notStrictEqual(archive.errorText(400, 'BAD_FILTER'), archive.errorText(400, 'BAD_QUESTION'));
  assert.ok(archive.errorText(429, '').indexOf('입력칸') >= 0);   // 쓰던 글을 되돌려 놓는다고 알린다
  // 문맥별 404: 기록 열기만 '없는 것처럼' 문구, 질문 전송·질문 기록 불러오기는 기능을 못 쓴다고 알린다
  assert.strictEqual(archive.errorText(404, '', 'record'), archive.HIDDEN_TEXT);
  assert.strictEqual(archive.errorText(404, '', 'search'), '지금은 기관 아카이브 검색을 쓸 수 없습니다. 관리자에게 문의하세요.');
  assert.strictEqual(archive.errorText(404, 'X', 'history'), archive.errorText(404, '', 'search'));
  assert.strictEqual(archive.errorText(429, '', 'search'), archive.errorText(429, ''));
  assert.strictEqual(archive.errCode({ detail: { code: 'BAD_FILTER' } }), 'BAD_FILTER');
  assert.strictEqual(archive.errCode({ detail: '문자열' }), '');
  assert.strictEqual(archive.errCode(null), '');
});

test('kstDate: UTC 시각은 한국 날짜로, 날짜만·시간대 없는 값은 그대로', function () {
  assert.strictEqual(archive.kstDate('2026-11-02T15:00:00.000Z'), '2026-11-03');
  assert.strictEqual(archive.kstDate('2026-11-03'), '2026-11-03');
  assert.strictEqual(archive.kstDate('2026-11-03 10:00:00'), '2026-11-03');
  assert.strictEqual(archive.kstDate(''), '');
  assert.strictEqual(archive.kstDate(null), '');
});

// ── 이스케이프·강조 ───────────────────────────────────────────────────
test('terms: 2자 미만 제외·끝 조사 한 벌 더·중복 없음', function () {
  assert.deepStrictEqual(archive.terms('금리를 가'), ['금리를', '금리']);
  assert.deepStrictEqual(archive.terms('금리 금리 출연금'), ['출연금', '금리']);
  assert.deepStrictEqual(archive.terms(''), []);
  assert.deepStrictEqual(archive.terms('__proto__ constructor').indexOf('constructor') >= 0, true);   // 프로토타입 키에 속지 않는다
});

test('highlight: 이스케이프된 문자열의 낱말만 <mark>, 엔티티 안쪽은 건드리지 않는다', function () {
  assert.strictEqual(archive.highlight('금리 우대 폭', ['금리']), '<mark>금리</mark> 우대 폭');
  assert.strictEqual(archive.highlight('&lt;태그&gt; lt', ['lt']), '&lt;태그&gt; <mark>lt</mark>');
  assert.strictEqual(archive.highlight('a.c abc', ['a.c']), '<mark>a.c</mark> abc');   // 정규식 메타문자는 글자로
  assert.strictEqual(archive.highlight('원문', []), '원문');
  assert.strictEqual(archive.highlight('원문', null), '원문');
});

// ── 답 ────────────────────────────────────────────────────────────────
test('answerHtml: 문장마다 출처 칩(같은 출처는 한 번), 칩에 기록 id·질의 id가 실린다', function () {
  const h = archive.answerHtml(resp());
  assert.strictEqual((h.match(/class="ar-sent"/g) || []).length, 2);
  assert.strictEqual((h.match(/class="ar-chip"/g) || []).length, 2);   // 2번 문장의 c2 중복은 한 번
  assert.ok(h.indexOf('data-rid="MEMO~bc-1~FIN_COMMITTEE~1~3"') > 0 && h.indexOf('data-qid="aq-1"') > 0);
  assert.ok(h.indexOf('담당자 메모 · 2026-11-03 · 과장 A') > 0);
  assert.ok(h.indexOf('이사회 회의록 · 2026-11-10 · 이사 갑') > 0);
  assert.ok(h.indexOf('기록 12건 중 2건에서 찾았습니다.') > 0 && h.indexOf('볼 수 있는') < 0);
  assert.ok(h.indexOf('<table') < 0);
});

test('answerHtml: 답 문장·작성자·기관 이름·기록 id 는 모두 이스케이프된다(원문 태그가 살아 있지 않다)', function () {
  const evil = '<script>alert(1)</script>';
  const r = resp({ answer: { mode: 'EXTRACT', sentences: [{ text: evil + '<img src=x onerror=alert(2)>', cite_ids: ['c1'] }], message: null },
    citations: [Object.assign({}, CITE, { author: '"><b>x</b>', id: 'a"onmouseover="x', institution_name: evil })] });
  const h = archive.answerHtml(r);
  assert.ok(h.indexOf('<script') < 0 && h.indexOf('<img') < 0 && h.indexOf('<b>') < 0);
  assert.ok(h.indexOf('&lt;script&gt;') >= 0);
  assert.ok(h.indexOf('data-rid="a&quot;onmouseover=&quot;x"') > 0);
});

test('answerHtml: 출처를 못 찾은 칩 id 는 그리지 않고, 문장 글은 그대로 둔다', function () {
  const h = archive.answerHtml(resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '문장', cite_ids: ['zzz'] }] } }));
  assert.ok(h.indexOf('ar-chip') < 0 && h.indexOf('문장') > 0);
  assert.ok(archive.answerHtml(resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '문장' }] } })).indexOf('ar-chip') < 0);
});

test('answerHtml: 열려 있는 기록의 칩은 on·aria-expanded(패널 ar-side 를 가리킨다)', function () {
  const h = archive.answerHtml(resp(), CITE.id);
  assert.ok(/class="ar-chip on"[^>]*aria-controls="ar-side" aria-expanded="true"/.test(h));
  assert.strictEqual((h.match(/aria-expanded="false"/g) || []).length, 1);
  assert.ok(h.indexOf('aria-pressed') < 0);
});

test('liveText: 답 본문 대신 도착 사실과 출처 수만 알린다', function () {
  assert.strictEqual(archive.liveText(resp()), '답이 도착했습니다, 출처 2개');   // c2 중복은 한 번
  assert.strictEqual(archive.liveText({ answer: { sentences: [] } }), '기록에서 찾지 못했습니다.');
  assert.strictEqual(archive.liveText(null), '기록에서 찾지 못했습니다.');
});

test('answerHtml: 못 찾으면 서버 문구(이스케이프)·없으면 기본 문구, 칩 없음', function () {
  const nf = archive.answerHtml({ query_id: 'q', answer: { mode: 'NOT_FOUND', sentences: [], message: '기록에서 찾지 못했습니다.' }, citations: [], counts: { records: 3, matched: 0 } });
  assert.ok(nf.indexOf('기록에서 찾지 못했습니다.') > 0 && nf.indexOf('ar-chip') < 0 && nf.indexOf('ar-nf') > 0);
  assert.ok(archive.answerHtml({ answer: { mode: 'NOT_FOUND', sentences: [], message: '<i>x</i>' } }).indexOf('<i>') < 0);
  assert.ok(archive.answerHtml({ answer: { mode: 'NOT_FOUND', sentences: [] } }).indexOf(archive.NOT_FOUND_TEXT) > 0);
  assert.ok(archive.answerHtml(null).indexOf(archive.NOT_FOUND_TEXT) > 0);
});

test('noteOf: LLM 답은 \'AI 생성 — 출처를 확인하세요\', 발췌는 발췌임을, 시연 예시 답은 따로 쓰지 않는다(상단 띠가 알린다)', function () {
  const llm = archive.noteOf(resp({ answer: { mode: 'LLM', sentences: [{ text: 'a', cite_ids: ['c1'] }], model: 'gemma' } }));
  assert.strictEqual(llm.cls, 'ai');
  assert.ok(llm.text.indexOf('AI 생성 — 출처를 확인하세요') === 0 && llm.text.indexOf('gemma') > 0);
  assert.ok(archive.answerHtml(resp({ answer: { mode: 'LLM', sentences: [{ text: 'a', cite_ids: ['c1'] }], model: 'gemma' } })).indexOf('AI 생성') > 0);
  assert.strictEqual(archive.noteOf(resp()).cls, 'ex');
  assert.strictEqual(archive.noteOf(resp()).text, '기록에서 그대로 옮긴 문장입니다.');
  assert.strictEqual(archive.noteOf(resp({ answer: { mode: 'EXTRACT', sentences: [{ text: 'a' }], fallback_cd: 'LLM_ERROR' } })).text,
    '기록에서 그대로 옮긴 문장입니다. AI 답을 받지 못해 발췌로 대신했습니다.');
  assert.strictEqual(archive.noteOf(resp({ demo: true, answer: { mode: 'DEMO', sentences: [{ text: 'a', cite_ids: ['c1'] }] } })), null);
  assert.strictEqual(archive.noteOf({ answer: { mode: 'NOT_FOUND', sentences: [] } }), null);
  assert.ok(archive.noteOf(resp({ answer: { mode: 'EXTRACT', sentences: [{ text: 'a' }], fallback_cd: 'LLM_TIMEOUT' } })).text.indexOf('발췌로 대신') > 0);
  assert.ok(archive.noteOf(resp({ answer: { mode: 'EXTRACT', sentences: [{ text: 'a' }], fallback_cd: 'LLM_OFF' } })).text.indexOf('발췌로 대신') < 0);
  assert.ok(archive.noteOf(resp({ answer: { mode: 'EXTRACT', sentences: [{ text: 'a' }], fallback_cd: 'DEMO_HIDDEN' } })).text.indexOf('발췌로 대신') < 0);   // 예시 답이 숨겨진 이유는 알리지 않는다
});

test('countsText: 권한을 통과한 기록 수만, 잘렸으면 알린다', function () {
  assert.strictEqual(archive.countsText(resp()), '기록 12건 중 2건에서 찾았습니다.');
  assert.ok(archive.countsText(resp({ truncated: true })).indexOf('일부만') > 0);
  assert.ok(archive.countsText(resp({ truncated: true })).endsWith('찾은 기록이 많아 앞의 일부만 썼습니다.'));
  assert.strictEqual(archive.countsText({}), '');
});

// ── 질문 기록·예시 질문 ───────────────────────────────────────────────
test('historyRows·histHtml: 질문은 이스케이프·길면 자르고, 열린 질문 표시, 빈 목록 안내', function () {
  const rows = archive.historyRows([{ query_id: 'aq-1', question: '<b>' + '가'.repeat(80) + '</b>', created_at: '2026-11-02T15:00:00Z', mode: 'DEMO' }, { question: 'id 없음' }, null]);
  assert.strictEqual(rows.length, 1);
  assert.strictEqual(rows[0].date, '2026-11-03');
  assert.ok(rows[0].question.length <= 49 && rows[0].question.endsWith('…'));
  const h = archive.histHtml(rows, 'aq-1', 'ok');
  assert.ok(h.indexOf('<b>') < 0 && h.indexOf('&lt;b&gt;') > 0);
  assert.ok(/class="ar-hi on"[^>]*aria-current="true"/.test(h));
  assert.ok(h.indexOf('data-act="new"') > 0 && h.indexOf('새 대화') > 0);
  assert.ok(archive.histHtml([], '', 'ok').indexOf('아직 질문이 없습니다') > 0);
  assert.ok(archive.histHtml([], '', 'error').indexOf('불러오지 못했습니다') > 0);
  assert.ok(archive.histHtml([], '', 'error').indexOf('data-act="reload-hist"') > 0 && archive.histHtml([], '', 'error').indexOf('다시 불러오기') > 0);
  assert.ok(archive.histHtml([], '', 'ok').indexOf('reload-hist') < 0);
  assert.deepStrictEqual(archive.historyRows(null), []);
});

test('presetsHtml: 예시 질문 단추(이스케이프), 없으면 빈 글', function () {
  const h = archive.presetsHtml([{ preset_id: 'Q1', question: '"><script>x</script>' }, { preset_id: '', question: '버림' }]);
  assert.strictEqual((h.match(/class="ar-pre"/g) || []).length, 1);
  assert.ok(h.indexOf('<script') < 0 && h.indexOf('data-pid="Q1"') > 0);
  assert.strictEqual(archive.presetsHtml([]), '');
  assert.strictEqual(archive.presetsHtml(null), '');
});

// ── 오른쪽 패널 ───────────────────────────────────────────────────────
const REC = { id: CITE.id, kind: 'MEMO', institution_id: 'I1', institution_name: '서울특별시교육청', bid_case_id: 'bc-1', stage_cd: 'FIN_COMMITTEE', item_label: '위원회 승인안', confidential: false,
  record: { id: CITE.id, text: '[시연 가상] 금리 우대 폭 협의 <b>끝</b>', date: '2026-11-03', at: '2026-11-02T15:00:00.000Z', author: '과장 A', team: '영업팀' },
  before: [{ id: 'b1', text: '앞 메모', date: '2026-11-01', author: '대리 B', team: '영업팀' }], after: [{ id: 'a1', text: '뒤 메모 ' + '가'.repeat(120), date: '2026-11-05', author: '대리 B', team: '영업팀' }],
  detail_link: { screen: 'prep_detail', bid_case_id: 'bc-1', step_cd: 'FIN_COMMITTEE' } };

test('panelHtml: 원문 + 작성일·작성자·단계 + 앞뒤 기록 + [기관 상세에서 보기]·[닫기]', function () {
  const h = archive.panelHtml(REC, []);
  assert.ok(h.indexOf('담당자 메모 · 2026-11-03') > 0);
  assert.ok(h.indexOf('<dt>작성자</dt><dd>과장 A · 영업팀</dd>') > 0);
  assert.ok(h.indexOf('<dt>단계</dt><dd>금리승인</dd>') > 0);
  assert.ok(h.indexOf('같은 항목의 앞뒤 기록') > 0 && h.indexOf('앞 메모') > 0 && h.indexOf('뒤 메모') > 0);
  assert.ok(h.indexOf('기관 상세에서 보기') > 0 && h.indexOf('data-act="detail"') > 0 && h.indexOf('data-act="close"') > 0);
  assert.ok(h.indexOf('…') > 0, '긴 이웃 기록은 잘린다');
  assert.ok(h.indexOf('열람이 제한된') < 0);
  assert.ok(h.indexOf('<table') < 0);
});

test('panelHtml: 원문의 태그는 살아 있지 않고, 강조는 이스케이프 뒤에 얹힌다', function () {
  const h = archive.panelHtml(REC, ['금리']);
  assert.ok(h.indexOf('<b>끝</b>') < 0 && h.indexOf('&lt;b&gt;끝&lt;/b&gt;') > 0);
  assert.ok(h.indexOf('<mark>금리</mark>') > 0);
  const evil = archive.panelHtml(Object.assign({}, REC, { institution_name: '<img src=x onerror=1>', item_label: '"><script>', record: Object.assign({}, REC.record, { author: '<i>x</i>' }) }), ['lt']);
  assert.ok(evil.indexOf('<img') < 0 && evil.indexOf('<script') < 0 && evil.indexOf('<i>') < 0);
});

test('panelHtml: 회의록은 앞뒤 발언 제목·열람 제한 표시, 연결이 없으면 [기관 상세에서 보기]를 그리지 않는다', function () {
  const h = archive.panelHtml(Object.assign({}, REC, { kind: 'MINUTES', confidential: true, detail_link: null, before: [], after: [], stage_cd: 'BOARD' }), []);
  assert.ok(h.indexOf('이사회 회의록 · 2026-11-03') > 0 && h.indexOf('같은 회의록의 앞뒤 기록') > 0);
  assert.ok(h.indexOf('열람이 제한된 기록') > 0);
  assert.ok(h.indexOf('앞뒤 기록이 없습니다') > 0);
  assert.ok(h.indexOf('data-act="detail"') < 0);
  assert.ok(h.indexOf('<dt>단계</dt><dd>이사회</dd>') > 0);
});

test('panelHtml: 모르는 단계 코드·빈 값은 줄 자체를 그리지 않는다(지어내지 않는다)', function () {
  const h = archive.panelHtml(Object.assign({}, REC, { stage_cd: 'ZZ_UNKNOWN', item_label: '' }), []);
  assert.ok(h.indexOf('<dt>단계</dt>') < 0 && h.indexOf('<dt>항목</dt>') < 0 && h.indexOf('ZZ_UNKNOWN') < 0);
});

test('detailTarget: 제안 준비 상세 / 이사회 회의록 / 그 밖은 null', function () {
  assert.deepStrictEqual(archive.detailTarget({ screen: 'prep_detail', bid_case_id: 'bc-1', step_cd: 'PT' }), { type: 'prep', bid: 'bc-1', step: 'PT' });
  assert.deepStrictEqual(archive.detailTarget({ screen: 'board_minutes', minutes_id: 7 }), { type: 'board', minutes: '7' });
  [null, undefined, {}, { screen: 'prep_detail' }, { screen: 'board_minutes' }, { screen: 'evil', bid_case_id: 'x' }, 'x'].forEach(function (l) { assert.strictEqual(archive.detailTarget(l), null, JSON.stringify(l)); });
});

test('panelStateHtml: 불러오는 중·오류 문구(이스케이프)', function () {
  assert.ok(archive.panelStateHtml('loading', '').indexOf('불러오는 중') > 0);
  const e = archive.panelStateHtml('err', '<b>x</b>');
  assert.ok(e.indexOf('<b>') < 0 && e.indexOf('data-act="close"') > 0);
});

test('kindLabel·stageLabel: 모르는 값에 속지 않는다', function () {
  assert.strictEqual(archive.kindLabel('MEMO'), '담당자 메모');
  assert.strictEqual(archive.kindLabel('MINUTES'), '이사회 회의록');
  assert.strictEqual(archive.kindLabel('__proto__'), '기록');
  assert.strictEqual(archive.kindLabel(undefined), '기록');
  assert.strictEqual(archive.stageLabel('constructor'), '');
  assert.strictEqual(archive.stageLabel('BOARD'), '이사회');
});

// ── 연결(소스 단언) ──────────────────────────────────────────────────
test('index.html: 3단 틀(질문 기록·대화·패널)과 상태 줄이 있고 시연 띠는 없으며, 옛 대화·지식 화면은 읽지 않는다', function () {
  ['id="tab-chat" class="tab-view"', 'id="ar-app" class="ar-app"', 'id="ar-hist"', 'id="ar-filters"', 'id="ar-log"', 'id="ar-presets"', 'id="ar-form"', 'id="ar-input"', 'id="ar-send"', 'id="ar-side"'].forEach(function (s) {
    assert.ok(HTML.indexOf(s) > 0, s);
  });
  assert.match(HTML, /<p id="ch-msg" class="st-line st-pad" role="status"><\/p>/);   // 공통 상태 줄(popup-native·app.js ACCOUNT_NOTICE_IDS 가 쓴다)
  assert.ok(HTML.indexOf('ar-band') < 0 && HTML.indexOf('시연용 가상 기록입니다') < 0, '시연 띠 없음(사용자 12-20)');
  assert.ok(SRC.indexOf('ar-band') < 0 && SRC.indexOf('BAND_TEXT') < 0 && SRC.indexOf('paintBand') < 0 && SRC.indexOf('시연용 가상') < 0 && SRC.indexOf('(가상)') < 0, 'archive.js 에 띠·(가상) 표시 코드 없음');
  assert.match(HTML, /<aside id="ar-side"[^>]*hidden><\/aside>/);                      // 패널은 칩을 눌렀을 때만
  assert.ok(HTML.indexOf('id="tab-knowledge"') < 0 && HTML.indexOf('id="kn-results"') < 0);
  assert.ok(HTML.indexOf('<script src="js/chat.js"></script>') < 0 && HTML.indexOf('<script src="js/knowledge.js"></script>') < 0);
  assert.ok(HTML.indexOf('<script src="js/archive.js"></script>') > HTML.indexOf('<script src="js/dlg.js"></script>'));
  assert.ok(HTML.indexOf('<script src="js/archive.js"></script>') < HTML.indexOf('<script src="js/app.js"></script>'));
  assert.match(HTML, /id="tab-btn-chat" style="display:none;">기관 아카이브 검색<\/button>/);
});

test('index.html: 새 CSS(.ar-)는 새 hex 색 없이 토큰·color-mix 만 쓰고, 이력 화면의 ch- 접두사를 건드리지 않는다', function () {
  const a = HTML.indexOf('기관 아카이브 검색(12-18, 시안 A)');
  const b = HTML.indexOf('#tab-designer.active');
  assert.ok(a > 0 && b > a);
  const css = HTML.slice(a, b);
  assert.ok(css.indexOf('.ar-app') > 0 && css.indexOf('.ar-chip') > 0);
  assert.strictEqual((css.match(/(?<![\w-])#[0-9a-fA-F]{3,8}(?![\w-])/g) || []).length, 0, '새 hex 금지');
  assert.ok(!/\.ch-|#ch-(?!msg)/.test(css), 'ch- 접두사는 이력 화면 것');
  assert.ok(/\.ar-chip:focus-visible/.test(css), '키보드 초점이 보인다');
  assert.ok(/\.ar-side\[hidden\]/.test(css) && /@media \(max-width:900px\)/.test(css));
  // 질문 기록 줄바꿈·2줄 자르기, 중간 폭 패널, 거르기 칸 폭 고정, 32px 단추, 머리글 초점 링
  assert.ok(/\.ar-hi \{ white-space:normal;/.test(css) && /-webkit-line-clamp:2/.test(css) && /\.ar-hq \{[^}]*overflow-wrap:anywhere/.test(css));
  assert.ok(/@media \(min-width:901px\) and \(max-width:1440px\)/.test(css) && /\.ar-app\.has-side \.ar-hist \{ visibility:hidden;/.test(css));
  assert.ok(/#ar-inst \{ width:200px;/.test(css) && /#ar-kind \{ width:116px;/.test(css) && /width:136px/.test(css));
  assert.ok(/\.ar-new, \.ar-x, \.ar-go, \.ar-retry \{ min-height:32px;/.test(css) && /\.ar-pre \{ min-height:32px;/.test(css));
  assert.ok(/\.ar-sh h3:focus-visible/.test(css) && /\.ar-formmsg \{[^}]*color:var\(--red\)/.test(css));
});

test('index.html·app.js: 전송 오류 줄(ar-formmsg)은 입력칸 위, 대화 로그는 aria-live 없이 숨은 상태 줄(ar-live)이 알리고, 둘 다 계정 전환 때 비운다', function () {
  assert.match(HTML, /<p id="ar-formmsg" class="ar-formmsg" role="alert" hidden><\/p>/);
  assert.ok(HTML.indexOf('id="ar-formmsg"') < HTML.indexOf('id="ar-form"'));
  assert.match(HTML, /<div id="ar-log" class="ar-log" role="region"[^>]*><\/div>/);
  assert.ok(!/id="ar-log"[^>]*aria-live/.test(HTML));
  assert.match(HTML, /<p id="ar-live" class="sr-only" role="status"><\/p>/);
  const app = read('js/app.js');
  assert.ok(app.indexOf("'ar-live'") > 0 && app.indexOf("'ar-formmsg'") > 0);
});

test('archive.js: 전송·기록 오류는 입력칸 위 줄, 화면 권한(403)만 상단, 예시 질문은 빈 대화에서만', function () {
  const code = SRC.replace(/\/\/.*$/gm, '');
  assert.ok(code.indexOf("report(r.status, archive.errCode(r.data), 'search')") > 0);
  assert.ok(code.indexOf("report(r.status, archive.errCode(r.data), 'history')") > 0);
  assert.ok(/status === 403\) msg\(t, true\); else fmsg\(t\)/.test(code));
  assert.ok(code.indexOf('fmsg(fe)') > 0, '기간 오류는 입력칸 위');
  assert.ok(code.indexOf('p.hidden = !html || S.turns.length > 0') > 0);
  assert.ok(code.indexOf("'기관 상세를 열 권한이 없습니다.'") > 0);
  assert.ok(code.indexOf("else if (a === 'reload-hist') loadHist()") > 0);
});

test('archive.js: 옛 응답은 sending 을 덮어쓰지 않고(F11), unmount 는 상태·숨은 DOM·진행 중 요청을 거둔다(F12)', function () {
  const code = SRC.replace(/\/\/.*$/gm, '');
  // F11: 순번이 다른 응답은 st.sending=false 보다 먼저 버려진다
  const ask = code.slice(code.indexOf("api('POST', '/archive/search'"));
  const iSeq = ask.indexOf('if (my !== seq) return;');
  const iSend = ask.indexOf('st.sending = false;');
  assert.ok(iSeq > 0 && iSend > iSeq, '무효 응답은 sending 을 건드리기 전에 반환');
  assert.ok(/function newChat\(\) \{[^]*?seq \+= 1;[^]*?S\.sending = false;/.test(code), '[새 대화]는 순번을 올려 진행 중 요청을 무효로 한다');
  // F12: unmount(탭 이동) 본문 — 요청만 무효화하고 대화·패널·DOM 은 지킨다
  const a = code.indexOf('archive.unmount = function');
  const un = code.slice(a, code.indexOf('};', a));
  assert.ok(/seq \+= 1; recSeq \+= 1;/.test(un), '요청 무효화');
  assert.ok(!/S = null;/.test(un), 'unmount 는 상태를 버리지 않는다(탭만 옮겨도 대화가 남는다)');
  assert.ok(!/innerHTML/.test(un) && !/side\.hidden/.test(un) && !/\.value = ''/.test(un), 'unmount 는 DOM 을 비우지 않는다');
  assert.ok(/S\.sending = false;/.test(un) && /state === 'loading'/.test(un), '무효가 된 요청이 남긴 sending·찾는 중·불러오는 중 상태는 거둔다');
  // forget(로그아웃·계정 전환) — 앞 사람의 상태와 숨은 DOM·진행 중 요청을 모두 거둔다
  const f = code.indexOf('archive.forget = function');
  assert.ok(f > a, 'forget 이 있다');
  const fg = code.slice(f, code.indexOf('};', f));
  assert.ok(/seq \+= 1; recSeq \+= 1;/.test(fg) && /S = null;/.test(fg), '요청 무효화 + 상태 초기화');
  ['ar-log', 'ar-side', 'ar-input'].forEach(function (id) { assert.ok(fg.indexOf(id) > 0, id + ' 를 비운다'); });
  assert.ok(fg.indexOf('side.hidden = true') > 0 && fg.indexOf("remove('has-side')") > 0, '패널을 닫는다');
  assert.ok(fg.indexOf('ar-band') < 0 && fg.indexOf('fmsg(') > 0 && fg.indexOf('live(') > 0, '오류·live 를 비운다(띠는 없다)');
});

test('app.js: 로그아웃·계정 전환(resetScreens)은 archive.forget 을 부른다', function () {
  const app = read('js/app.js');
  const r = app.slice(app.indexOf('app.resetScreens = function'));
  assert.ok(/root\.archive && root\.archive\.forget\) root\.archive\.forget\(\);/.test(r.slice(0, r.indexOf('\n  };'))), 'resetScreens 에서 forget 호출');
});

test('app.js: chat 탭은 archive 모듈이 mount/unmount 하고, 옛 chat·knowledge 모듈은 더 부르지 않는다', function () {
  const app = read('js/app.js');
  assert.ok(/\['chat', root\.archive\]/.test(app));
  assert.ok(app.indexOf('root.knowledge') < 0 && app.indexOf('root.chat') < 0);
  assert.ok(app.indexOf("'ch-msg'") > 0);
});

test('archive.js: innerHTML 은 esc 를 거친 조립 함수에서만, confirm/alert·표(table)·CDN 없음, 상태 줄은 dlg.line', function () {
  const code = SRC.replace(/\/\/.*$/gm, '');
  assert.doesNotMatch(code, /(?<![\w$.])(alert|confirm)\(|window\.(alert|confirm)\(/);
  assert.ok(code.indexOf('<table') < 0 && code.indexOf('http://') < 0 && code.indexOf('https://') < 0);
  assert.ok(code.indexOf('root.dlg.line(') > 0);
  assert.ok(code.indexOf('X-Screen-Id') > 0 && code.indexOf("'archive'") > 0);
  assert.ok(code.indexOf('highlight(esc(rec.text), terms)') > 0, '강조는 이스케이프 뒤에');
  assert.ok(code.indexOf('esc(s && s.text)') > 0 && code.indexOf('esc(r.question)') > 0 && code.indexOf('esc(t.q)') > 0);
  assert.doesNotMatch(code, /'[^']*\(' \+ (r|res)\.status \+ '\)'/, '화면 문구에 상태 코드를 싣지 않는다');
});

test('nav.js: 공통 도구 › 검색·AI 에는 기관 아카이브 검색 하나(chat 키, 준비중 아님)와 준비중 키워드 조회뿐', function () {
  const nav = require('../js/nav.js');
  const tools = nav.CATEGORIES.filter(function (c) { return c.id === 'tools'; })[0];
  const s = tools.items.filter(function (i) { return i.sub === '검색·AI'; });
  assert.deepStrictEqual(s.map(function (i) { return i.label; }), ['기관 아카이브 검색', '사내 업무 키워드 조회']);
  assert.strictEqual(s[0].key, 'chat');
  assert.ok(!s[0].pending && !s[0].tag);
  assert.ok(!tools.items.some(function (i) { return i.key === 'knowledge' || i.label === 'AI 대화' || i.label === '지식 검색'; }));
});
