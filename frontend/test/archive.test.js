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

test('buildBody: 질문과 예시 질문 번호만 싣는다(기관·종류·기간은 서버가 질문에서 읽는다 — 거르기 칸 없음)', function () {
  assert.deepStrictEqual(archive.buildBody({ question: '  금리는?  ' }), { question: '금리는?' });
  assert.deepStrictEqual(archive.buildBody({ question: 'q', presetId: 'Q1' }), { question: 'q', preset_id: 'Q1' });
  // 옛 거르기 값이 들어와도 싣지 않는다
  assert.deepStrictEqual(archive.buildBody({ question: 'q', institutionId: 'I1', kind: 'MINUTES', dateFrom: '2026-01-01', dateTo: '2026-12-31' }), { question: 'q' });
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

test('거르기 칸 삭제: 거르기 함수·BAD_FILTER 문구·칸 마크업이 없다', function () {
  assert.strictEqual(archive.filterError, undefined);
  assert.strictEqual(archive.filtersFrom, undefined);
  assert.strictEqual(archive.noteOf, undefined);
  assert.strictEqual(archive.errorText(400, 'BAD_FILTER'), archive.errorText(400, 'XYZ'));   // 일반 문구로 떨어진다
  ['ar-filters', 'id="ar-inst"', 'id="ar-kind"', 'id="ar-from"', 'id="ar-to"', '#ar-inst', '#ar-kind'].forEach(function (s) {
    assert.ok(HTML.indexOf(s) < 0 && SRC.indexOf(s) < 0, s);
  });
  ['readFilters', 'paintFilters', 'BAD_FILTER'].forEach(function (s) { assert.ok(SRC.indexOf(s) < 0, s); });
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

test('modeTag: 발췌는 [기록 발췌], AI 답은 [AI 요약](모델명은 title), 시연 예시 답·못 찾음은 이름표 없음 — 안내 문장은 답 아래에 없다', function () {
  const llm = resp({ answer: { mode: 'LLM', sentences: [{ text: 'a', cite_ids: ['c1'] }], model: 'gemma' } });
  assert.strictEqual(archive.modeTag(llm).text, 'AI 요약');
  assert.strictEqual(archive.modeTag(llm).title, 'gemma');
  assert.ok(archive.modeTag(llm).aria.indexOf('AI가 기록을 요약한 답') === 0);
  const hl = archive.answerHtml(llm);
  assert.ok(hl.indexOf('<p class="ar-mh"><span class="tg tg-mode"') === 0 && hl.indexOf('>AI 요약</span>') > 0 && hl.indexOf('title="gemma"') > 0);
  const he = archive.answerHtml(resp());
  assert.ok(he.indexOf('<p class="ar-mh"><span class="tg tg-mode" aria-label="기록에서 그대로 옮긴 답">기록 발췌</span></p>') === 0);
  assert.strictEqual(archive.modeTag(resp({ demo: true, answer: { mode: 'DEMO', sentences: [{ text: 'a', cite_ids: ['c1'] }] } })), null);
  assert.strictEqual(archive.modeTag({ answer: { mode: 'NOT_FOUND', sentences: [] } }), null);
  assert.strictEqual(archive.modeTag(null), null);
  assert.ok(archive.answerHtml({ answer: { mode: 'NOT_FOUND', sentences: [] } }).indexOf('ar-mh') < 0);
  ['그대로 옮긴 문장입니다', 'AI 생성', '대신했습니다', 'ar-note'].forEach(function (s) { assert.ok(he.indexOf(s) < 0 && hl.indexOf(s) < 0 && SRC.indexOf(s) < 0, s); });
});

test('aiStatus: AI 실패 4종만 상단 주의 띠 문구, LLM_OFF·DEMO_HIDDEN·빈 값은 띠 없음', function () {
  assert.strictEqual(archive.aiStatus('LLM_BUSY').head, 'AI 답 대기');
  assert.strictEqual(archive.aiStatus('LLM_TIMEOUT').head, 'AI 답 시간 초과');
  assert.strictEqual(archive.aiStatus('LLM_ERROR').head, 'AI 연결 오류');
  assert.strictEqual(archive.aiStatus('UNGROUNDED').head, 'AI 답 보류');
  ['LLM_OFF', 'DEMO_HIDDEN', '', null, undefined, '__proto__', 'constructor'].forEach(function (c) { assert.strictEqual(archive.aiStatus(c), null, String(c)); });
  assert.strictEqual(archive.aiStatusHtml('LLM_OFF'), '');
  const h = archive.aiStatusHtml('LLM_ERROR');
  assert.ok(h.indexOf('<b>AI 연결 오류</b> — 기록 발췌로 답했습니다.') === 0 && h.indexOf('관리자에게 알려 주세요') > 0);
  assert.ok(archive.aiStatusHtml('LLM_BUSY').indexOf('잠시 뒤 다시 물어보세요') > 0);
});

// ── 질문 해석 칩 ─────────────────────────────────────────────────────
const INTENT = { institutions: [{ institution_id: 'g2b-1', institution_name: '한국부동산원' }], kinds: ['SELECTION'], date_from: '2025-01-01', date_to: '2025-12-31', period_label: '작년(2025)',
  source: { institution: 'QUESTION', kinds: 'QUESTION', period: 'QUESTION' }, kinds_relaxed: false, browse: true };

test('intentHtml: 기관 → 종류 → 기간 → 정렬 순서의 칩, 누르는 단추가 아니라 목록(ul>li)', function () {
  const h = archive.intentHtml(INTENT);
  assert.ok(h.indexOf('<ul class="ar-it" aria-label="질문을 알아들은 조건">') === 0);
  const order = ['<span class="k">기관</span> 한국부동산원', '<span class="k">종류</span> 선정 현황', '<li title="2025-01-01 ~ 2025-12-31"><span class="k">기간</span> 작년(2025)</li>', '<span class="k">정렬</span> 최근 순'].map(function (s) { return h.indexOf(s); });
  assert.ok(order.every(function (i) { return i > 0; }) && order.slice().sort(function (a, b) { return a - b; }).join() === order.join(), order.join());
  assert.strictEqual((h.match(/<li/g) || []).length, 4);
  assert.ok(h.indexOf('<button') < 0);
});

test('intentHtml: 기관 외에 source 가 NONE 인 차원은 그리지 않고, 기관을 못 읽었으면 \'기관 전체\'(흐린 글)만 남는다', function () {
  const none = archive.intentHtml({ institutions: INTENT.institutions, kinds: ['MEMO'], date_from: '2025-01-01', date_to: '2025-12-31', source: { institution: 'NONE', kinds: 'NONE', period: 'NONE' }, kinds_relaxed: false, browse: false });
  assert.strictEqual(none, '<ul class="ar-it" aria-label="질문을 알아들은 조건"><li><span class="k">기관</span> <span class="x">전체</span></li></ul>');
  const only = archive.intentHtml({ institutions: [], kinds: [], source: { institution: 'NONE', kinds: 'NONE', period: 'NONE' }, browse: true });
  assert.strictEqual((only.match(/<li/g) || []).length, 2);
  assert.ok(only.indexOf('기관</span> <span class="x">전체</span>') > 0 && only.indexOf('기관') < only.indexOf('정렬') && only.indexOf('기간') < 0);
  [null, undefined, 'x', 3, [], {}].forEach(function (v) { assert.strictEqual(archive.intentHtml(v), '', String(v)); });
});

test('intentHtml: 종류를 넓혔으면 \'전체\' + 흐린 \'…에는 없음\', 0건 응답에도 칩이 그려진다', function () {
  const rl = { institutions: INTENT.institutions, kinds: ['SELECTION'], source: { institution: 'QUESTION', kinds: 'QUESTION', period: 'NONE' }, kinds_relaxed: true, browse: false };
  const h = archive.intentHtml(rl);
  assert.ok(h.indexOf('<span class="k">종류</span> 전체 <span class="x">(선정 현황에는 없음)</span>') > 0);
  // 칩은 답 덩이 밖(질문 말풍선 바로 아래)에서 답 내용과 상관없이 그려진다 — 0건(NOT_FOUND)이어도 intent 가 있으면 보인다
  const code = SRC.replace(/\/\/.*$/gm, '');
  assert.ok(/'<div class="ar-q">' \+ esc\(t\.q\) \+ '<\/div>' \+ \(t\.resp \? archive\.intentHtml\(t\.resp\.intent, clar\) : ''\) \+/.test(code));
  assert.ok(archive.answerHtml({ answer: { mode: 'NOT_FOUND', sentences: [] }, intent: INTENT }).indexOf('ar-it') < 0, '답 덩이 안에는 칩이 없다(중복 방지)');
});

test('intentHtml: 되물음 턴(skipInst)에는 기관 칩이 없고 종류·기간 칩만, paintLog 는 CLARIFY 에서 skipInst 를 켠다', function () {
  const h = archive.intentHtml(INTENT, true);
  assert.ok(h.indexOf('<span class="k">기관</span>') < 0);
  assert.ok(h.indexOf('<span class="k">종류</span>') > 0 && h.indexOf('<span class="k">기간</span>') > 0);
  assert.ok(archive.intentHtml(INTENT).indexOf('<span class="k">기관</span>') > 0, '기본은 기관 칩 있음');
  assert.ok(archive.intentHtml({ institutions: [], kinds: [], source: { institution: 'NONE' } }, true) === '', '남는 칩이 없으면 빈 문자열');
  assert.ok(/mode === 'CLARIFY'\);\s*return '<div class="ar-q">'/.test(SRC.replace(/\/\/.*$/gm, '')));
});

test('paintAiBand: .gd-t 가 없으면 다시 만들고 글이 비면 hidden, paintLog 는 마지막 .ar-a 를 nearest 로 보이게(reduced-motion 이면 auto)', function () {
  const code = SRC.replace(/\/\/.*$/gm, '');
  assert.ok(/if \(!t && html && typeof document !== 'undefined' && b\.appendChild\)[\s\S]*?className = 'gd-t'/.test(code));
  assert.ok(/b\.hidden = !html;/.test(code));
  assert.ok(/scrollIntoView\(\{ block: 'nearest', behavior: reduce \? 'auto' : 'smooth' \}\)/.test(code));
  assert.ok(/prefers-reduced-motion: reduce/.test(code));
  assert.ok(/log\.scrollTop = log\.scrollHeight;[\s\S]*?scrollIntoView/.test(code), '기존 scrollTop 유지');
});

test('intentHtml: 기간 이름이 없으면 날짜를 mono 로, 직접 고른 조건(FILTER)은 title 로 알리고, 모든 글은 이스케이프', function () {
  const f = archive.intentHtml({ institutions: [], kinds: [], date_from: '2026-01-01', date_to: '2026-03-31', source: { institution: 'NONE', kinds: 'NONE', period: 'FILTER' } });
  assert.ok(f.indexOf('<span class="d">2026-01-01 ~ 2026-03-31</span>') > 0 && f.indexOf('title="직접 고른 조건"') > 0);
  const evil = archive.intentHtml({ institutions: [{ institution_name: '<img src=x onerror=1>' }, { institution_name: '"><b>y</b>' }], kinds: ['__proto__'], period_label: '<i>', date_from: '2025-01-01',
    source: { institution: 'QUESTION', kinds: 'QUESTION', period: 'QUESTION' } });
  assert.ok(evil.indexOf('<img') < 0 && evil.indexOf('<b>') < 0 && evil.indexOf('<i>') < 0 && evil.indexOf('&lt;img') > 0);
  assert.ok(evil.indexOf('<span class="k">종류</span> 기록</li>') > 0, '모르는 종류는 지어내지 않고 \'기록\'');
  assert.ok(/기관<\/span> [^<]*&lt;img[^<]*, &quot;&gt;&lt;b&gt;y/.test(evil), '기관이 여럿이면 쉼표로 잇는다');
});

test('liveText: 알아들은 조건을 덧붙인다(0건도), 조건이 없으면 예전 문장', function () {
  assert.strictEqual(archive.liveText(resp({ intent: INTENT })), '답이 도착했습니다, 출처 2개, 조건 기관 한국부동산원, 종류 선정 현황, 기간 작년(2025), 정렬 최근 순');
  assert.strictEqual(archive.liveText({ intent: INTENT, answer: { sentences: [] } }), '기록에서 찾지 못했습니다, 조건 기관 한국부동산원, 종류 선정 현황, 기간 작년(2025), 정렬 최근 순');
  assert.strictEqual(archive.liveText(resp({ intent: { kinds_relaxed: true, kinds: ['PLAN'], institutions: [], source: { kinds: 'QUESTION' } } })), '답이 도착했습니다, 출처 2개, 조건 기관 전체, 종류 전체 (사업계획에는 없음)');
  assert.strictEqual(archive.liveText(resp({ intent: { institutions: [], unmatched_institution: '도로교통공단', source: { institution: 'NONE' }, browse: false } })), '답이 도착했습니다, 출처 2개, 조건 기관 도로교통공단 (찾지 못함)');
});

test('intentHtml: 서버가 못 찾은 기관 이름(unmatched_institution)을 보내면 \'기관 ○○ 찾지 못함\' 칩(이스케이프), 기관이 잡혔으면 그 기관이 먼저', function () {
  const h = archive.intentHtml({ institutions: [], unmatched_institution: '도로교통공단', source: { institution: 'NONE', kinds: 'QUESTION' }, kinds: ['MEMO'] });
  assert.ok(h.indexOf('<span class="k">기관</span> 도로교통공단 <span class="x">(찾지 못함)</span>') > 0 && h.indexOf('전체</span>') < 0);
  const evil = archive.intentHtml({ institutions: [], unmatched_institution: '<img src=x>', source: { institution: 'NONE' } });
  assert.ok(evil.indexOf('<img') < 0 && evil.indexOf('&lt;img') > 0);
  assert.ok(archive.intentHtml({ institutions: INTENT.institutions, unmatched_institution: '무시', source: { institution: 'QUESTION' } }).indexOf('찾지 못함') < 0);
});

test('intentHtml·liveText: intent.terms 의 hit=false 낱말만 줄 끝에 \'찾지 못함\' 칩(이스케이프), hit=true·키 없음은 그리지 않는다', function () {
  const base = { institutions: INTENT.institutions, source: { institution: 'QUESTION' } };
  const it = Object.assign({}, base, { terms: [{ word: '주차장', hit: false }, { word: '금리', hit: true }, { word: '<b>x', hit: false }] });
  const h = archive.intentHtml(it);
  assert.ok(h.indexOf('<li><span class="k">낱말</span> 주차장 <span class="x">(찾지 못함)</span></li></ul>') < 0, '마지막 칩은 둘째 낱말');
  assert.ok(h.indexOf('<li><span class="k">낱말</span> 주차장 <span class="x">(찾지 못함)</span></li>') > 0);
  assert.ok(h.indexOf('금리') < 0 && h.indexOf('<b>x') < 0 && h.indexOf('&lt;b&gt;x') > 0);
  assert.ok(h.lastIndexOf('낱말') > h.indexOf('기관'), '해석 칩 줄 끝');
  assert.strictEqual(archive.intentHtml(base).indexOf('낱말'), -1);
  assert.ok(archive.liveText(resp({ intent: it })).indexOf('낱말 주차장 (찾지 못함)') > 0);
  assert.strictEqual(archive.liveText(resp({ intent: Object.assign({}, base, { terms: [{ word: '금리', hit: true }] }) })).indexOf('낱말'), -1);
});

test('modeTag 옆 [AI 추정]: mode=LLM 이고 ai_estimate_inputs=true 일 때만 파란 태그 하나', function () {
  const mk = function (mode, flag) { return resp({ answer: { mode: mode, ai_estimate_inputs: flag, sentences: [{ text: 'a', cite_ids: ['c1'] }] } }); };
  const on = archive.answerHtml(mk('LLM', true));
  assert.ok(/^<p class="ar-mh"><span class="tg tg-mode"[^>]*>AI 요약<\/span> <span class="tg tg-ai"/.test(on));
  assert.strictEqual(archive.answerHtml(mk('LLM', false)).split('</p>')[0].indexOf('tg-ai'), -1);
  assert.strictEqual(archive.answerHtml(mk('EXTRACT', true)).split('</p>')[0].indexOf('tg-ai'), -1);
});

test('대기 문구: 3초 기준 상수와 두 문구', function () {
  assert.strictEqual(archive.SLOW_MS, 3000);
  assert.strictEqual(archive.WAIT_TEXT, '기록을 찾는 중…');
  assert.strictEqual(archive.SLOW_TEXT, '답을 만드는 중…');
});

test('chipLabel·answerHtml: 출처 기관이 2종 이상이거나 기관 의도가 없으면 메모·회의록 칩 앞에 기관 이름, 작성자는 title 로', function () {
  assert.strictEqual(archive.chipLabel(CITE, true), '서울특별시교육청 · 담당자 메모 · 2026-11-03');
  assert.strictEqual(archive.chipLabel(MIN, true), '서울특별시교육청 · 이사회 회의록 · 2026-11-10');
  assert.strictEqual(archive.chipLabel(SEL, true), '선정 현황 · 2026-11-24', '선정 현황·사업계획·참석 현황은 그대로');
  assert.ok(archive.chipTitle(CITE, true).indexOf('과장 A') > 0 && archive.chipTitle(CITE).indexOf('과장 A') < 0);
  // 같은 기관 + 기관 의도 있음 → 예전 글
  assert.ok(archive.answerHtml(resp({ intent: INTENT })).indexOf('>담당자 메모 · 2026-11-03 · 과장 A</button>') > 0);
  // 기관 의도 NONE → 기관 이름
  const none = archive.answerHtml(resp({ intent: { institutions: [], source: { institution: 'NONE' } } }));
  assert.ok(none.indexOf('>서울특별시교육청 · 담당자 메모 · 2026-11-03</button>') > 0 && none.indexOf('과장 A') > 0);
  // 출처 기관이 2종 이상 → 기관 이름
  const other = Object.assign({}, MIN, { institution_id: 'I2', institution_name: '한국연구재단' });
  const two = archive.answerHtml(resp({ intent: INTENT, citations: [CITE, other] }));
  assert.ok(two.indexOf('>한국연구재단 · 이사회 회의록 · 2026-11-10</button>') > 0);
  assert.strictEqual(archive.chipsWithInst(resp()), false);
});

// ── 새 기록 종류·[AI 추정]·출처 주소 ─────────────────────────────────
const SEL = { cite_id: 'c3', kind: 'SELECTION', id: 'SELC~g2b-1~1~1', label: 'iM뱅크 2026-11-24~2029-11-23', date: '2026-11-24', author: '언론 보도', snippet: '약정',
  institution_id: 'g2b-1', institution_name: '한국부동산원', stage_cd: null, ai_estimate: true, source_url: 'https://news.example.kr/a' };

test('kindLabel·chipLabel: 선정 현황·사업계획·참석 현황 이름표(모르는 종류는 \'기록\')', function () {
  assert.strictEqual(archive.kindLabel('SELECTION'), '선정 현황');
  assert.strictEqual(archive.kindLabel('PLAN'), '사업계획');
  assert.strictEqual(archive.kindLabel('ATTEND'), '참석 현황');
  assert.strictEqual(archive.chipLabel(SEL), '선정 현황 · 2026-11-24');   // 출처 종류(author)는 칩 글에서 빠진다
  assert.strictEqual(archive.chipLabel({ kind: 'PLAN', label: '가'.repeat(20), date: '2026-10-01' }), '사업계획 · ' + '가'.repeat(14) + '…');   // 항목 이름은 14자까지
  assert.strictEqual(archive.chipLabel({ kind: 'PLAN', label: '짧은 항목', date: '2026-10-01' }), '사업계획 · 짧은 항목');
  assert.strictEqual(archive.chipLabel({ kind: 'ATTEND', date: '2026-12-01' }), '참석 현황 · 2026-12-01');
  assert.strictEqual(archive.chipLabel(CITE), '담당자 메모 · 2026-11-03 · 과장 A');
  assert.ok(archive.chipTitle(SEL).indexOf('iM뱅크 2026-11-24~2029-11-23 · 한국부동산원 · 언론 보도 — 눌러서 원문 보기') === 0);
});

test('answerHtml: [AI 추정] 근거 문장은 맨 앞에 파란 태그 하나, 칩 안에는 태그 없이 title·aria-label 끝에 \', AI 추정 근거\'', function () {
  const r = resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '금고 약정입니다.', cite_ids: ['c3'], ai_estimate: true }, { text: '다른 문장', cite_ids: ['c1'] }] }, citations: [SEL, CITE] });
  const h = archive.answerHtml(r);
  assert.strictEqual((h.match(/tg-ai/g) || []).length, 1);
  assert.ok(h.indexOf('<p class="ar-sent"><span class="tg tg-ai">AI 추정</span> 금고 약정입니다.') > 0);
  assert.ok(h.indexOf('aria-label="선정 현황 · 2026-11-24, AI 추정 근거"') > 0);
  assert.ok(h.indexOf('눌러서 원문 보기, AI 추정 근거"') > 0);
  assert.ok(/<button[^>]*class="ar-chip"[^>]*>선정 현황 · 2026-11-24<\/button>/.test(h), '칩 안에는 태그가 없다');
  assert.strictEqual((h.match(/AI 추정 근거/g) || []).length, 2, 'AI 추정이 아닌 칩에는 붙지 않는다');
});

test('answerHtml: 본문에 이미 [AI 추정] 계열 표시가 있으면 앞 태그를 더하지 않고(한 문장에 태그 하나), 문장 안 주소는 복사 단추가 아니라 글자 그대로', function () {
  const r = resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '[뉴스 검색] 기사 https://news.example.kr/a 참고', cite_ids: ['c3'], ai_estimate: true }] }, citations: [SEL] });
  const h = archive.answerHtml(r);
  assert.strictEqual((h.match(/tg-ai/g) || []).length, 1);
  assert.ok(h.indexOf('data-copy-url') < 0 && h.indexOf('https://news.example.kr/a') > 0 && h.indexOf('[뉴스 검색]') < 0);
  const evil = archive.answerHtml(resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '<script>x</script>', cite_ids: [], ai_estimate: true }] } }));
  assert.ok(evil.indexOf('<script') < 0 && evil.indexOf('&lt;script&gt;') > 0);
  assert.strictEqual((archive.answerHtml(resp()).match(/tg-ai/g) || []).length, 0, 'ai_estimate 가 아니면 태그 없음');
});

const SELREC = { id: SEL.id, kind: 'SELECTION', institution_id: 'g2b-1', institution_name: '한국부동산원', item_label: 'iM뱅크 2026-11-24~2029-11-23', confidential: false, ai_estimate: true,
  source_url: 'https://news.example.kr/a?x=1&y=2', record: { id: SEL.id, text: '한국부동산원 금고 약정', date: '2026-11-24', author: '언론 보도', team: null },
  before: [], after: [{ id: 'n1', text: '다른 약정', date: '2024-11-24', author: null, team: null }], detail_link: null };

test('panelHtml: 선정 현황은 약정·시작일·출처 이름표 + [AI 추정] 태그 + 출처 주소는 링크가 아니라 클릭 복사 단추', function () {
  const h = archive.panelHtml(SELREC, []);
  assert.ok(h.indexOf('선정 현황 · 2026-11-24') > 0);
  assert.ok(h.indexOf('<dt>약정</dt><dd>iM뱅크 2026-11-24~2029-11-23</dd>') > 0 && h.indexOf('<dt>시작일</dt><dd>2026-11-24</dd>') > 0 && h.indexOf('<dt>출처</dt><dd>언론 보도</dd>') > 0);
  assert.ok(h.indexOf('<dt>작성자</dt>') < 0 && h.indexOf('<dt>작성일</dt>') < 0);
  assert.strictEqual((h.match(/tg-ai/g) || []).length, 1);
  assert.ok(h.indexOf('<dt>출처 주소</dt><dd><button type="button" class="src-url" data-copy-url="https://news.example.kr/a?x=1&amp;y=2"') > 0);
  assert.ok(h.indexOf('>news.example.kr</button>') > 0 && h.indexOf('<a ') < 0 && h.indexOf('href') < 0);
  assert.ok(h.indexOf('같은 기관의 다른 약정') > 0 && h.indexOf('data-act="detail"') < 0);
});

test('panelHtml: 주소가 http(s)가 아니면 출처 주소 줄을 그리지 않고, 사업계획·참석 현황은 종류별 이름표·앞뒤 제목', function () {
  const bad = archive.panelHtml(Object.assign({}, SELREC, { source_url: 'javascript:alert(1)' }), []);
  assert.ok(bad.indexOf('출처 주소') < 0 && bad.indexOf('javascript') < 0 && bad.indexOf('data-copy-url') < 0);
  assert.ok(archive.panelHtml(Object.assign({}, SELREC, { source_url: null, ai_estimate: false }), []).indexOf('tg-ai') < 0);
  const plan = archive.panelHtml({ kind: 'PLAN', institution_name: '한국연구재단', item_label: '금고 운영 사업', record: { text: 't', date: '2026-10-01' }, before: [], after: [] }, []);
  assert.ok(plan.indexOf('<dt>항목</dt><dd>금고 운영 사업</dd>') > 0 && plan.indexOf('<dt>확인일</dt><dd>2026-10-01</dd>') > 0 && plan.indexOf('같은 사업계획의 다른 항목') > 0 && plan.indexOf('<h3 id="ar-side-h" tabindex="-1">사업계획 · 금고 운영 사업</h3>') > 0);
  // 패널 제목은 눌렀던 칩 글과 같다
  assert.ok(archive.panelHtml(SELREC, []).indexOf('>' + archive.chipLabel(SEL) + '</h3>') > 0);
  assert.ok(archive.panelHtml(REC, []).indexOf('>' + archive.chipLabel(CITE) + '</h3>') > 0);
  // 사업계획 앞뒤 목록은 앞/뒤·날짜 없이 항목명만, 선정 현황은 다음/이전 약정
  const pn = archive.panelHtml({ kind: 'PLAN', institution_name: 'X', item_label: '가', record: { text: 't', date: '2026-10-01' }, before: [{ text: '항목 하나', date: '2026-10-01' }], after: [{ text: '항목 둘', date: '2026-10-01' }] }, []);
  assert.ok(pn.indexOf('ar-dir') < 0 && pn.indexOf('<li><span class="ar-nbt">항목 하나</span></li>') > 0 && pn.indexOf('2026-10-01</span>') < 0);
  const sb = archive.panelHtml(Object.assign({}, SELREC, { before: [{ text: 'b', date: '2026-08-01' }] }), []);
  assert.ok(sb.indexOf('<span class="ar-dir">다음 약정</span>') > 0 && sb.indexOf('<span class="ar-dir">이전 약정</span>') > 0 && sb.indexOf('>앞<') < 0 && sb.indexOf('>뒤<') < 0);
  const att = archive.panelHtml({ kind: 'ATTEND', institution_name: '한국연구재단', stage_cd: 'PT', record: { text: 't', date: '2026-12-01' }, before: [], after: [] }, []);
  assert.ok(att.indexOf('<dt>일자</dt><dd>2026-12-01</dd>') > 0 && att.indexOf('<dt>단계</dt><dd>제안발표(PT)</dd>') > 0 && att.indexOf('같은 건의 다른 행사') > 0);
});

test('countsText: 권한을 통과한 기록 수만, 잘렸으면 알린다', function () {
  assert.strictEqual(archive.countsText(resp()), '기록 12건 중 2건에서 찾았습니다.');
  assert.ok(archive.countsText(resp({ truncated: true })).indexOf('일부만') > 0);
  assert.ok(archive.countsText(resp({ truncated: true })).endsWith('찾은 기록이 많아 앞의 일부만 썼습니다.'));
  assert.strictEqual(archive.countsText({}), '');
});

test('countsText: 0건이면 건수 줄을 그리지 않고, 최근 순(browse)은 보인 수와 전체 수를 함께', function () {
  assert.strictEqual(archive.countsText({ counts: { records: 0, matched: 0 } }), '');
  assert.ok(archive.answerHtml({ answer: { mode: 'NOT_FOUND', sentences: [] }, counts: { records: 0, matched: 0 } }).indexOf('ar-cnt') < 0);
  assert.strictEqual(archive.countsText(resp({ intent: { browse: true }, counts: { records: 60, matched: 60, shown: 3 } })), '최근 순 3건 (전체 60건)');
  assert.strictEqual(archive.countsText(resp({ intent: { browse: true } })), '최근 순 2건 (전체 2건)', 'shown 이 없으면 답에 실린 출처 수(c1·c2 = 2)');
  assert.strictEqual(archive.countsText(resp({ intent: { browse: false } })), '기록 12건 중 2건에서 찾았습니다.');
});

test('countsText: 기록이 있어도 매칭 0건이면 건수 줄을 그리지 않는다(기록 60건 중 0건 방지)', function () {
  assert.strictEqual(archive.countsText({ counts: { records: 60, matched: 0 } }), '');
  assert.strictEqual(archive.countsText(resp({ counts: { records: 60, matched: 0 } })), '');
  assert.strictEqual(archive.countsText({ counts: { records: 60 } }), '');
  assert.strictEqual(archive.countsText(resp({ counts: { records: 60, matched: 1 } })), '기록 60건 중 1건에서 찾았습니다.');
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
  ['id="tab-chat" class="tab-view"', 'id="ar-app" class="ar-app"', 'id="ar-hist"', 'id="ar-log"', 'id="ar-presets"', 'id="ar-form"', 'id="ar-input"', 'id="ar-send"', 'id="ar-side"'].forEach(function (s) {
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
  // 질문 기록 줄바꿈·2줄 자르기, 중간 폭 패널, 32px 단추, 머리글 초점 링
  assert.ok(/\.ar-hi \{ white-space:normal;/.test(css) && /-webkit-line-clamp:2/.test(css) && /\.ar-hq \{[^}]*overflow-wrap:anywhere/.test(css));
  assert.ok(/@media \(min-width:901px\) and \(max-width:1440px\)/.test(css) && /\.ar-app\.has-side \.ar-hist \{ visibility:hidden;/.test(css));
  // 해석 칩: 단추와 다르게 --line 테두리·24px·400, 줄바꿈 허용 / 모드 이름표는 .tg 뒤에 정의돼 선택자를 높였다
  assert.ok(/\.ar-it li \{[^}]*min-height:24px[^}]*font-weight:400[^}]*border:1px solid var\(--line\)[^}]*overflow-wrap:anywhere/.test(css) && /\.ar-it \{[^}]*flex-wrap:wrap/.test(css));
  assert.ok(/\.ar-a \.tg\.tg-mode \{[^}]*font-weight:400/.test(css) && /#ar-aiband \{ margin:0; \}/.test(css));
  assert.ok(!/\.ar-note/.test(css), '답 아래 안내 문장 규칙 없음');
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
  assert.ok(code.indexOf('fmsg(fe)') < 0 && code.indexOf('archive.filterError') < 0, '거르기 칸이 없어 기간 검사도 없다');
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
  assert.ok(fg.indexOf('ar-band') < 0 && fg.indexOf('fmsg(') > 0 && fg.indexOf('live(') > 0, '오류·live 를 비운다(시연 띠는 없다)');
  assert.ok(fg.indexOf('paintAiBand()') > 0, 'AI 상태 띠도 거둔다(S = null 뒤라 숨김)');
  assert.ok(/S\.aiCode = ''; paintAiBand\(\);/.test(un), '화면을 떠나면 AI 상태 띠를 거둔다');
});

test('AI 상태 띠(#ar-aiband): #ch-msg 다음·#ar-app 앞, role=status·닫기 단추 없음, 오류가 먼저, 다음 묻기·새 대화·기록 열기 때 거둔다', function () {
  assert.match(HTML, /<div id="ar-aiband" class="gd-band is-warn" role="status" hidden><span class="gd-t"><\/span><\/div>/);
  assert.ok(HTML.indexOf('id="ch-msg"') < HTML.indexOf('id="ar-aiband"') && HTML.indexOf('id="ar-aiband"') < HTML.indexOf('id="ar-app"'));
  const band = HTML.slice(HTML.indexOf('id="ar-aiband"'), HTML.indexOf('id="ar-app"'));
  assert.ok(band.indexOf('<button') < 0, '닫기 단추 없음');
  const code = SRC.replace(/\/\/.*$/gm, '');
  assert.ok(/if \(text && isErr\) paintAiBand\(true\);/.test(code), '오류가 뜨면 띠를 숨긴다(띠는 한 번에 하나)');
  const ask = code.slice(code.indexOf('function ask('), code.indexOf('function openQuery('));
  assert.ok(ask.indexOf('clearAiBand()') > 0 && /a\.mode === 'EXTRACT' && archive\.aiStatus\(a\.fallback_cd\)/.test(ask), '묻기 때 거두고, 발췌 + AI 실패 코드일 때만 세운다');
  const oq = code.slice(code.indexOf('function openQuery('), code.indexOf('function newChat('));
  assert.ok(oq.indexOf('clearAiBand()') > 0 && oq.indexOf('aiCode') < 0, '질의 기록 다시 열기에서는 띠를 세우지 않는다(지난 일)');
  assert.ok(/function newChat\(\) \{[^]*?S\.aiCode = '';[^]*?paintAiBand\(\)/.test(code));
  const orc = code.slice(code.indexOf('function openRecord('), code.indexOf('function openDetail('));
  assert.ok(orc.indexOf('clearAiBand()') > 0, '출처 기록을 열 때 거둔다');
});

test('빈 화면·입력칸 문구: 안내 문장 없이 상태 한 줄, 예시는 placeholder 에만 — \'시연\'·\'(가상)\' 표시 없음', function () {
  assert.ok(SRC.indexOf("'<p class=\"ar-empty\">아직 질문이 없습니다.</p>'") > 0);
  assert.ok(SRC.indexOf('기관의 지난 이력을 물어보세요') < 0 && HTML.indexOf('placeholder="기관의 지난 이력을 물어보세요') < 0);
  assert.ok(HTML.indexOf('placeholder="예: 작년 국민연금공단 금고 선정 결과 (Enter 전송, Shift+Enter 줄바꿈)"') > 0);
  assert.ok(SRC.indexOf('시연') < 0 && SRC.indexOf('(가상)') < 0);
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
  assert.ok(code.indexOf('m.textHtml(text, { copy: false })') > 0 && code.indexOf('esc(r.question)') > 0 && code.indexOf('esc(t.q)') > 0, '답 문장은 srcmark.textHtml(이스케이프 + 태그), 주소는 복사 단추로 만들지 않는다');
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

// ── 12-21 대기 문구(10초 이후 초 표시) ──
test('waitText: 3초 미만 기록 찾는 중, 10초 미만 답 만드는 중, 이상은 초를 센다', function () {
  assert.strictEqual(archive.LONG_MS, 10000);
  assert.strictEqual(archive.waitText(0), archive.WAIT_TEXT);
  assert.strictEqual(archive.waitText(2999), archive.WAIT_TEXT);
  assert.strictEqual(archive.waitText(3000), archive.SLOW_TEXT);
  assert.strictEqual(archive.waitText(9999), archive.SLOW_TEXT);
  assert.strictEqual(archive.waitText(10000), 'AI가 답을 쓰는 중… 10초');
  assert.strictEqual(archive.waitText(27400), 'AI가 답을 쓰는 중… 27초');
  assert.strictEqual(archive.waitText(27400, true), 'AI가 답을 쓰는 중… 27초');
  assert.strictEqual(archive.waitText(27400, null), 'AI가 답을 쓰는 중… 27초', '모르면 기존 AI 문구');
});

test('waitText: AI 꺼짐이면 10초 넘어도 AI가 쓴다고 하지 않고 기록을 찾는 중… n초', function () {
  assert.strictEqual(archive.waitText(10000, false), '기록을 찾는 중… 10초');
  assert.strictEqual(archive.waitText(27400, false), '기록을 찾는 중… 27초');
  assert.strictEqual(archive.waitText(2999, false), archive.WAIT_TEXT);   // 10초 미만은 AI 여부와 무관
  assert.strictEqual(archive.waitText(5000, false), archive.SLOW_TEXT);
});

test('aiOnOf: LLM·AI 실패 발췌=켜짐, LLM_OFF 발췌=꺼짐, 그 밖은 모름', function () {
  assert.strictEqual(archive.aiOnOf({ mode: 'LLM' }), true);
  assert.strictEqual(archive.aiOnOf({ mode: 'EXTRACT', fallback_cd: 'LLM_TIMEOUT' }), true);
  assert.strictEqual(archive.aiOnOf({ mode: 'EXTRACT', fallback_cd: 'LLM_OFF' }), false);
  assert.strictEqual(archive.aiOnOf({ mode: 'EXTRACT', fallback_cd: 'DEMO_HIDDEN' }), null);
  assert.strictEqual(archive.aiOnOf({ mode: 'CLARIFY' }), null);
  assert.strictEqual(archive.aiOnOf(null), null);
});

test('AI 켜짐 배선: 상태 aiOn 을 답에서 갱신하고(모르는 답은 유지, 새 대화는 지우지 않음) 대기 문구에 넘긴다', function () {
  assert.ok(/aiCode: '', aiOn: null \}/.test(SRC));
  assert.ok(/const on = archive\.aiOnOf\(a\);\s*if \(on !== null\) st\.aiOn = on;/.test(SRC));
  assert.ok(/archive\.waitText\(Date\.now\(\) - \(t\.at \|\| Date\.now\(\)\), S\.aiOn\)/.test(SRC));
  assert.ok(!/function newChat\(\) \{[\s\S]*?S\.aiOn = [\s\S]*?\n  \}/.test(SRC), '새 대화는 AI 켜짐 여부를 잊지 않는다');
});

test('후보 기관 단추로 물으면 paintLog 뒤 입력칸으로 focus', function () {
  assert.ok(/paintLog\(\); syncSend\(\);\s*if \(pick && input && input\.focus\) input\.focus\(\);[^\n]*\s*clearWait\(\);/.test(SRC));
});

test('대기 배선: 1초 setInterval 이 .ar-wait 글자만 바꾸고, clearWait 는 clearInterval, aria-live 는 대기 줄에 없다', function () {
  assert.ok(/waitTimer = setInterval\(function \(\) \{[\s\S]*?\.textContent = archive\.waitText\(Date\.now\(\) - turn\.at, st\.aiOn\)[\s\S]*?\}, 1000\)/.test(SRC));
  assert.ok(/function clearWait\(\) \{ if \(waitTimer\) \{ clearInterval\(waitTimer\)/.test(SRC));
  assert.ok(/class="ar-a ar-wait" aria-busy="true"/.test(SRC) && !/ar-wait[^'\n]*aria-live/.test(SRC));
});

// ── 12-21 후속 질문(CLARIFY) ──
const CLR = { query_id: 'Q9', question: '작년 금고 약정', answer: { mode: 'CLARIFY', message: '어느 기관인가요?', sentences: [] },
  clarify: { need: 'INSTITUTION', candidates: [{ institution_id: 'I1', institution_name: '한국부동산원' }, { institution_id: 'I2', institution_name: '<b>서울</b>시' }] }, counts: { records: 9, matched: 4 } };

test('buildBody: follow_of 는 있을 때만, follow_institution_id 는 follow_of 와 함께만', function () {
  assert.deepStrictEqual(archive.buildBody({ question: '한국부동산원', followOf: 'Q9', followInstitutionId: 'I1' }), { question: '한국부동산원', follow_of: 'Q9', follow_institution_id: 'I1' });
  assert.deepStrictEqual(archive.buildBody({ question: '부동산원', followOf: 'Q9' }), { question: '부동산원', follow_of: 'Q9' });
  assert.deepStrictEqual(archive.buildBody({ question: 'q', followInstitutionId: 'I1' }), { question: 'q' });
});

test('answerHtml(CLARIFY): 문구 + 후보 단추(최대 5, 이름 이스케이프, 서버 순서), 되묻는 턴이 지난 뒤(noPick)에는 문구만', function () {
  const h = archive.answerHtml(CLR, '', false);
  assert.ok(h.indexOf('어느 기관인가요?') >= 0 && h.indexOf('class="ar-nf"') >= 0);
  assert.strictEqual((h.match(/class="ar-pre ar-pick"/g) || []).length, 2);
  assert.ok(h.indexOf('data-inst="I1"') < h.indexOf('data-inst="I2"'));
  assert.ok(h.indexOf('<b>서울') < 0 && h.indexOf('&lt;b&gt;서울&lt;/b&gt;시') >= 0);
  assert.ok(h.indexOf('ar-chip') < 0 && h.indexOf('ar-mh') < 0 && h.indexOf('ar-cnt') < 0);   // 출처 칩·이름표·건수 줄 없음
  const many = { answer: CLR.answer, clarify: { candidates: [1, 2, 3, 4, 5, 6, 7].map(function (n) { return { institution_id: 'I' + n, institution_name: '기관' + n }; }) } };
  assert.strictEqual((archive.answerHtml(many, '', false).match(/ar-pick/g) || []).length, 5);
  const closed = archive.answerHtml(CLR, '', true);
  assert.ok(closed.indexOf('어느 기관인가요?') >= 0 && closed.indexOf('ar-pick') < 0);
  const reopened = archive.answerHtml({ answer: { mode: 'CLARIFY', message: '어느 기관인가요?', sentences: [] }, clarify: { candidates: [] } }, '', false);
  assert.ok(reopened.indexOf('어느 기관인가요?') >= 0 && reopened.indexOf('<button') < 0);
  assert.ok(archive.answerHtml({ answer: { mode: 'CLARIFY', sentences: [] } }, '', false).indexOf('어느 기관인가요?') >= 0);   // message 없으면 기본 문구
});

test('modeTag·countsText·liveText·aiStatus: CLARIFY 는 이름표·건수 줄·주의 띠 없이 \'어느 기관인지 되물었습니다\'만', function () {
  assert.strictEqual(archive.modeTag(CLR), null);
  assert.strictEqual(archive.countsText(CLR), '');
  assert.strictEqual(archive.liveText(CLR), '어느 기관인지 되물었습니다');
  assert.strictEqual(archive.aiStatus('CLARIFY'), null);
});

test('followOf: 마지막 턴이 이 화면에서 받은 CLARIFY 일 때만 그 query_id, 다시 연 기록·다른 모드·앞 턴은 끊긴다', function () {
  assert.strictEqual(archive.followOf([{ q: 'a', resp: CLR }]), 'Q9');
  assert.strictEqual(archive.followOf([{ q: 'a', resp: CLR }, { q: 'b', resp: { query_id: 'Q10', answer: { mode: 'EXTRACT', sentences: [] } } }]), '');
  assert.strictEqual(archive.followOf([{ q: 'a', resp: CLR, reopened: true }]), '');
  assert.strictEqual(archive.followOf([{ q: 'a', resp: null }]), '');
  assert.strictEqual(archive.followOf([]), '');
  assert.strictEqual(archive.followOf(null), '');
});

test('clarifyDelay: 되물음 응답 2초 안의 단추 클릭은 남은 시간만큼, 지났거나 모르면 0', function () {
  assert.strictEqual(archive.clarifyDelay(10000, 10000), 2000);
  assert.strictEqual(archive.clarifyDelay(10000, 11200), 800);
  assert.strictEqual(archive.clarifyDelay(10000, 12000), 0);
  assert.strictEqual(archive.clarifyDelay(10000, 15000), 0);
  assert.strictEqual(archive.clarifyDelay(0, 15000), 0);
  assert.strictEqual(archive.clarifyDelay(10000, 9000), 2000);   // 시계가 되감겨도 2초를 넘지 않는다
});

test('후속 질문 배선: 단추는 기존 ask 단추 id, follow_of 를 싣고, 응답 question 을 말풍선에, 기록 열기·새 대화는 follow 를 끊는다', function () {
  assert.ok(/ask\(archive\.BTN\.ask, \{ id: pick\.getAttribute\('data-inst'\)/.test(SRC));
  assert.ok(SRC.indexOf("t.closest('.ar-pick')") > 0 && SRC.indexOf("t.closest('.ar-pick')") < SRC.indexOf("t.closest('.ar-pre')"), '후보 단추를 예시 질문 단추보다 먼저 가른다');
  assert.ok(/followOf: followOf, followInstitutionId: pick && followOf \? pick\.id : ''/.test(SRC));
  assert.ok(/followOf = isPreset \? '' : archive\.followOf\(S\.turns\)/.test(SRC));
  assert.ok(/if \(r\.data\.follow_of && str\(r\.data\.question\)\.trim\(\)\) turn\.q = str\(r\.data\.question\)\.trim\(\)/.test(SRC));
  assert.ok(/archive\.clarifyDelay\(prev\.doneAt, Date\.now\(\)\)/.test(SRC) && /if \(delay > 0\) setTimeout\(send, delay\)/.test(SRC));
  assert.ok(/reopened: true/.test(SRC));   // 질문 기록 열기
  assert.ok(/function newChat\(\) \{[\s\S]*?S\.turns = \[\]/.test(SRC));   // 새 대화는 턴을 비워 follow 대상이 없다
  assert.ok(!/clarify_pick/.test(SRC), '서버 버튼 id 를 새로 만들지 않는다');
  assert.ok(/\.ar-pk \{ display:flex;/.test(HTML));
});
