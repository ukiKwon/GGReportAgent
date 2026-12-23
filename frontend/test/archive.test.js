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
  assert.strictEqual(archive.BTN.histHide, 'history_hide');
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

test('aiStatus: AI 실패 4종 + AI 못 씀 4종만 상단 띠 문구, DEMO_HIDDEN·빈 값은 띠 없음, LLM_OFF 만 주황 없는 띠(plain)', function () {
  assert.strictEqual(archive.aiStatus('LLM_BUSY').head, 'AI 답 대기');
  assert.strictEqual(archive.aiStatus('LLM_TIMEOUT').head, 'AI 답 시간 초과');
  assert.strictEqual(archive.aiStatus('LLM_TIMEOUT').text, 'AI 답이 늦어 기록에서 그대로 옮긴 답을 보여 드립니다. 잠시 뒤 같은 질문을 다시 해 보세요.');
  assert.strictEqual(archive.aiStatus('LLM_ERROR').head, 'AI 연결 오류');
  assert.strictEqual(archive.aiStatus('UNGROUNDED').head, 'AI 답 보류');
  ['LLM_UNREACHABLE', 'LLM_MODEL_MISSING', 'LLM_MODEL_DENIED'].forEach(function (c) {
    assert.strictEqual(archive.aiStatusHtml(c), '<b>AI 답 없음</b> — AI 답을 받지 못해 기록 발췌로 답했습니다.', c);
    assert.ok(archive.aiStatusHtml(c).indexOf('관리자') < 0, '관리자 문의 문구 없음');
  });
  assert.strictEqual(archive.aiStatusHtml('LLM_OFF'), '<b>AI 꺼짐</b> — AI 답 기능이 꺼져 있어 기록 발췌로 답했습니다.');
  assert.ok(archive.aiStatusHtml('LLM_OFF').indexOf('받지 못해') < 0 && archive.aiStatusHtml('LLM_OFF').indexOf('관리자') < 0);
  assert.strictEqual(archive.aiStatus('LLM_OFF').plain, true);
  ['LLM_UNREACHABLE', 'LLM_MODEL_MISSING', 'LLM_MODEL_DENIED', 'LLM_BUSY', 'LLM_TIMEOUT', 'LLM_ERROR', 'UNGROUNDED'].forEach(function (c) { assert.ok(!archive.aiStatus(c).plain, c); });
  ['DEMO_HIDDEN', '', null, undefined, '__proto__', 'constructor'].forEach(function (c) { assert.strictEqual(archive.aiStatus(c), null, String(c)); });
  assert.strictEqual(archive.aiStatusHtml('DEMO_HIDDEN'), '');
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
  assert.ok(/'<div class="ar-q">' \+ esc\(t\.q\) \+ '<\/div>' \+ \(t\.resp \? (?:archive\.followNoteHtml\(t\.resp\) \+ )?archive\.intentHtml\(t\.resp\.intent(?:, archive\.inheritedDims\(t\.resp\)(?:, !!\(t\.resp\.answer && t\.resp\.answer\.mode === 'CLARIFY'\))?)?\) : ''\) \+/.test(code));
  assert.ok(archive.answerHtml({ answer: { mode: 'NOT_FOUND', sentences: [] }, intent: INTENT }).indexOf('ar-it') < 0, '답 덩이 안에는 칩이 없다(중복 방지)');
});

test('intentHtml: 되물음 턴(skipInst)에는 기관 칩이 없고 종류·기간 칩만, paintLog 는 CLARIFY 에서 clarify 를 켠다', function () {
  const h = archive.intentHtml(INTENT, true);
  assert.ok(h.indexOf('<span class="k">기관</span>') < 0);
  assert.ok(h.indexOf('<span class="k">종류</span>') > 0 && h.indexOf('<span class="k">기간</span>') > 0);
  assert.ok(archive.intentHtml(INTENT).indexOf('<span class="k">기관</span>') > 0, '기본은 기관 칩 있음');
  assert.ok(archive.intentHtml({ institutions: [], kinds: [], source: { institution: 'NONE' } }, true) === '', '남는 칩이 없으면 빈 문자열');
  assert.ok(/inheritedDims\(t\.resp\), !!\(t\.resp\.answer && t\.resp\.answer\.mode === 'CLARIFY'\)\)/.test(SRC.replace(/\/\/.*$/gm, '')));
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

test('intentHtml·liveText: 서버가 intent.terms 를 보내도 낱말 칩·낭독이 없다(12-21 결정), 기관 칩은 그대로, 칩이 없으면 줄도 없다', function () {
  const base = { institutions: INTENT.institutions, source: { institution: 'QUESTION' } };
  const it = Object.assign({}, base, { terms: [{ word: '주차장', hit: false }, { word: '금리', hit: true }, { word: '<b>x', hit: false }] });
  const h = archive.intentHtml(it);
  assert.ok(h.indexOf('낱말') < 0 && h.indexOf('주차장') < 0 && h.indexOf('금리') < 0 && h.indexOf('x</') < 0 && h.indexOf('&lt;b&gt;x') < 0);
  assert.ok(h.indexOf('<span class="k">기관</span>') > 0, '기관 칩은 유지');
  assert.strictEqual(h, archive.intentHtml(base), 'terms 유무와 무관');
  const lt = archive.liveText(resp({ intent: it }));
  assert.ok(lt.indexOf('낱말') < 0 && lt.indexOf('주차장') < 0);
  // 칩이 하나도 없으면 줄 자체가 없다
  assert.strictEqual(archive.intentHtml({ terms: [{ word: '주차장', hit: false }] }), '');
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
  assert.strictEqual(archive.kindLabel('ATTEND'), '주요 일정·참석 현황');
  assert.strictEqual(archive.chipLabel(SEL), '선정 현황 · 2026-11-24');   // 출처 종류(author)는 칩 글에서 빠진다
  assert.strictEqual(archive.chipLabel({ kind: 'PLAN', label: '가'.repeat(20), date: '2026-10-01' }), '사업계획 · ' + '가'.repeat(14) + '…');   // 항목 이름은 14자까지
  assert.strictEqual(archive.chipLabel({ kind: 'PLAN', label: '짧은 항목', date: '2026-10-01' }), '사업계획 · 짧은 항목');
  assert.strictEqual(archive.chipLabel({ kind: 'ATTEND', date: '2026-12-01' }), '주요 일정·참석 현황 · 2026-12-01');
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
  assert.ok(archive.histHtml([], '', 'ok').indexOf('아직 질문이 없습니다') < 0);
  assert.ok(archive.histHtml([], '', 'error').indexOf('불러오지 못했습니다') > 0);
  assert.ok(archive.histHtml([], '', 'error').indexOf('data-act="reload-hist"') > 0 && archive.histHtml([], '', 'error').indexOf('다시 불러오기') > 0);
  assert.ok(archive.histHtml([], '', 'ok').indexOf('reload-hist') < 0);
  assert.deepStrictEqual(archive.historyRows(null), []);
  assert.ok(h.indexOf('class="ar-hd"') < 0 && h.indexOf('<h4 class="ar-hdt">2026-11-03 (화)</h4>') >= 0);
});

test('histHtml: 날짜 머리줄로 묶기 — 최신 날짜 위, 같은 날 순서 유지, 날짜 없음은 맨 아래, 머리줄은 단추 아님', function () {
  const rows = [
    { id: 'a', question: 'A', full: 'A', date: '2026-12-20' },
    { id: 'b', question: 'B', full: 'B', date: '' },
    { id: 'c', question: 'C', full: 'C', date: '2026-12-22' },
    { id: 'd', question: 'D', full: 'D', date: '2026-12-20' }
  ];
  const h = archive.histHtml(rows, '', 'ok');
  const heads = h.match(/<h4 class="ar-hdt">[^<]*<\/h4>/g);
  assert.deepStrictEqual(heads, ['<h4 class="ar-hdt">2026-12-22 (화)</h4>', '<h4 class="ar-hdt">2026-12-20 (일)</h4>', '<h4 class="ar-hdt">날짜 없음</h4>']);
  assert.strictEqual((h.match(/<ul class="ar-hl">/g) || []).length, 3);
  assert.ok(h.indexOf('data-qid="a"') < h.indexOf('data-qid="d"'));
  assert.ok(h.indexOf('data-qid="c"') < h.indexOf('data-qid="a"') && h.indexOf('data-qid="d"') < h.indexOf('data-qid="b"'));
  assert.ok(h.indexOf('<button type="button" class="ar-hdt') < 0);
});

test('presetsHtml: 예시 질문 단추(이스케이프), 없으면 빈 글', function () {
  const h = archive.presetsHtml([{ preset_id: 'Q1', question: '"><script>x</script>' }, { preset_id: '', question: '버림' }]);
  assert.strictEqual((h.match(/class="ar-pre"/g) || []).length, 1);
  assert.ok(h.indexOf('<script') < 0 && h.indexOf('data-pid="Q1"') > 0);
  assert.strictEqual(archive.presetsHtml([]), '');
  assert.strictEqual(archive.presetsHtml(null), '');
});

test('weekdayKo: 날짜 문자열을 직접 풀어 요일 한 글자, 잘못된 값은 빈 글', function () {
  assert.strictEqual(archive.weekdayKo('2026-12-22'), '화');
  assert.strictEqual(archive.weekdayKo('2026-12-20'), '일');
  assert.strictEqual(archive.weekdayKo('2026-12-26'), '토');
  ['', '2026-13-01', '2026-02-30', '2026/12/22', '12-22', null, undefined, 20261222].forEach(function (v) { assert.strictEqual(archive.weekdayKo(v), ''); });
});

test('대표 질문 폴백: 서버 질문이 비면 내장 5개(번호 없음), 서버 질문이 있으면 그것만', function () {
  assert.strictEqual(archive.FALLBACK_PRESETS.length, 5);
  const h = archive.presetsHtml(archive.FALLBACK_PRESETS);
  assert.strictEqual((h.match(/class="ar-pre"/g) || []).length, 5);
  assert.ok(h.indexOf('대표 질문') > 0 && h.indexOf('data-pid=""') > 0 && h.indexOf('국민연금공단 12월 9일 이사회 회의록') > 0);
  const qs = archive.FALLBACK_PRESETS.map(function (p) { return p.question; });
  assert.deepStrictEqual(qs, ['작년 국민연금공단 금고 은행', '국민연금공단 12월 9일 이사회 회의록', '국민연금공단 가산금리 바뀐 거지?', '국민연금공단 금고 배점표', '한국연구재단 올해 사업계획']);
  assert.strictEqual(new Set(qs).size, qs.length, '중복 없음');
});

test('대표 질문 화면: 서버 presets 실패·빈 목록이어도 내장 대표 질문이 빈 대화 위에 보이고, 꺼짐이면 숨김', async function () {
  for (const bad of [{ status: 500, data: null }, { status: 200, data: { items: [] } }]) {
    const s = loadScreen({ [Q]: HIST_OK, [P]: bad });
    s.ar.mount(); await flush();
    assert.strictEqual(s.els['ar-presets'].hidden, false);
    assert.ok(s.els['ar-presets'].innerHTML.indexOf('작년 국민연금공단 금고 은행') >= 0);
    assert.strictEqual(s.els['ar-log'].innerHTML, '');
  }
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
  assert.deepStrictEqual(archive.detailTarget({ screen: 'event_schedule', bid_case_id: 'bc-1', event_cd: 'PT' }), { type: 'event', bid: 'bc-1', ev: 'PT' });
  assert.strictEqual(archive.detailTarget({ screen: 'event_schedule', bid_case_id: 'bc-1' }), null);
  assert.strictEqual(archive.detailTarget({ screen: 'event_schedule', event_cd: 'PT' }), null);
  [null, undefined, {}, { screen: 'prep_detail' }, { screen: 'board_minutes' }, { screen: 'event_schedule' }, { screen: 'evil', bid_case_id: 'x' }, 'x'].forEach(function (l) { assert.strictEqual(archive.detailTarget(l), null, JSON.stringify(l)); });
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
  assert.ok(/\.ar-new, \.ar-x, \.ar-go, \.ar-retry \{ min-height:34px;/.test(css) && /\.ar-pre \{ min-height:34px;/.test(css));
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
  assert.ok(SRC.indexOf('아직 질문이 없습니다') < 0 || SRC.replace(/\/\/.*$/gm, '').indexOf('아직 질문이 없습니다') < 0);
  assert.ok(SRC.indexOf('기관의 지난 이력을 물어보세요') < 0 && HTML.indexOf('placeholder="기관의 지난 이력을 물어보세요') < 0);
  assert.ok(HTML.indexOf('placeholder="예: 작년 국민연금공단 금고 은행 (Enter 전송, Shift+Enter 줄바꿈)"') > 0);
  assert.strictEqual(archive.PLACEHOLDER, '예: 작년 국민연금공단 금고 은행 (Enter 전송, Shift+Enter 줄바꿈)');   // HTML 과 한 글자도 다르지 않다
  assert.ok(HTML.indexOf('금고 선정 결과 (Enter') < 0);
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
  // 표 예외(사용자 12-21 결정): '바뀐 이유' 답의 근거 표는 crTableHtml 조립 함수 안에서만 허용한다. 다른 곳의 <table 은 계속 금지.
  // 함수 구간: 'function crTableHtml(' 부터 2칸 들여쓰기로 시작하는 다음 최상위 문장 직전까지(인덱스로 자른다 — 파일이 CRLF 라 줄 끝 정규식이 맞지 않는다).
  // 다음 2칸 문장은 'function' 이 아니라 'archive.changeReasonHtml = …'(486행)이라 [A-Za-z] 로 찾는다. 'function ' 으로 찾으면 뒤 archive.* 함수들까지 삼킨다.
  const fStart = code.indexOf('function crTableHtml(');
  const fEnd = fStart < 0 ? -1 : code.slice(fStart + 1).search(/\n  [A-Za-z]/);
  const fnSrc = fStart < 0 || fEnd < 0 ? '' : code.slice(fStart, fStart + 1 + fEnd);
  assert.ok(fnSrc.indexOf('<table') > 0, 'crTableHtml 안에 표 조립');
  assert.ok(code.replace(fnSrc, '').indexOf('<table') < 0 && code.indexOf('http://') < 0 && code.indexOf('https://') < 0);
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
  assert.ok(/aiCode: '', aiOn: null,/.test(SRC));
  assert.ok(/const on = archive\.aiOnOf\(a\);\s*if \(on !== null\) st\.aiOn = on;/.test(SRC));
  assert.ok(/archive\.waitText\(Date\.now\(\) - \(t\.at \|\| Date\.now\(\)\), S\.aiOn\)/.test(SRC));
  assert.ok(!/function newChat\(\) \{[\s\S]*?S\.aiOn = [\s\S]*?\n  \}/.test(SRC), '새 대화는 AI 켜짐 여부를 잊지 않는다');
});

test('후보 기관 단추로 물으면 paintLog 뒤 입력칸으로 focus', function () {
  assert.ok(/paintLog\(\); (paintHist\(\); )?syncSend\(\);\s*if \(pick && input && input\.focus\) input\.focus\(\);[^\n]*\s*clearWait\(\);/.test(SRC));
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
  assert.ok(h.indexOf('어느 기관인가요?') >= 0 && h.indexOf('class="ar-cl"') >= 0 && h.indexOf('class="ar-nf"') < 0, '첫 줄은 흐린 글이 아니라 본문 색');
  assert.ok(h.indexOf('<span class="ar-pl">기록이 있는 기관</span>') > 0 && h.indexOf('aria-label="기관 고르기"') > 0);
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
  assert.strictEqual(archive.liveText(CLR), '어느 기관인지 되물었습니다, 후보 2곳');
  assert.strictEqual(archive.aiStatus('CLARIFY'), null);
});

test('followOf: 마지막 턴의 query_id(모든 모드·다시 연 턴 포함), 답이 없거나 대화가 비면 \'\'', function () {
  assert.strictEqual(archive.followOf([{ q: 'a', resp: CLR }]), 'Q9');
  assert.strictEqual(archive.followOf([{ q: 'a', resp: CLR }, { q: 'b', resp: { query_id: 'Q10', answer: { mode: 'EXTRACT', sentences: [] } } }]), 'Q10');
  assert.strictEqual(archive.followOf([{ q: 'a', resp: { query_id: 'Q11', answer: { mode: 'NO_HISTORY' } } }]), 'Q11');
  assert.strictEqual(archive.followOf([{ q: 'a', resp: CLR, reopened: true }]), 'Q9');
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
  assert.ok(/if \(r\.data\.inherited && r\.data\.inherited\.kind === 'CLARIFY_PICK' && str\(r\.data\.question\)\.trim\(\)\) turn\.q = str\(r\.data\.question\)\.trim\(\)/.test(SRC), '말풍선 덮어쓰기는 후보 단추(CLARIFY_PICK)일 때만');
  assert.ok(/archive\.clarifyDelay\(prev\.doneAt, Date\.now\(\)\)/.test(SRC) && /if \(delay > 0\) setTimeout\(send, delay\)/.test(SRC));
  assert.ok(/reopened: true/.test(SRC));   // 질문 기록 열기
  assert.ok(/function newChat\(\) \{[\s\S]*?S\.turns = \[\]/.test(SRC));   // 새 대화는 턴을 비워 follow 대상이 없다
  assert.ok(!/clarify_pick/.test(SRC), '서버 버튼 id 를 새로 만들지 않는다');
  assert.ok(/\.ar-pk \{ display:flex;/.test(HTML));
});

// ── 12-21 기능 꺼짐(404) = 화면 전체 '쓸 수 없음' 한 상태 ──
// archive.js 를 가짜 화면(document)·fetch·store 가 든 vm 에서 읽어 mount 를 실제로 돌린다(모듈 root 가 접근 불가라서).
const vm = require('node:vm');
const flush = function () { return new Promise(function (r) { setImmediate(r); }); };
function loadScreen(routes) {
  const els = {};
  ['ar-app', 'ar-hist', 'ar-log', 'ar-presets', 'ar-input', 'ar-send', 'ar-side', 'ar-form', 'ar-aiband', 'ar-formmsg', 'ar-live', 'ch-msg'].forEach(function (id) {
    els[id] = { innerHTML: '', value: '', disabled: false, hidden: false, textContent: '', dataset: {}, scrollTop: 0, scrollHeight: 0,
      classList: { toggle: function () {}, remove: function () {} }, addEventListener: function () {}, focus: function () {}, setAttribute: function () {} };
  });
  const handlers = {};
  els['ar-form'].addEventListener = function (t, fn) { handlers[t] = fn; };
  const appHandlers = {};
  els['ar-app'].addEventListener = function (t, fn) { appHandlers[t] = fn; };
  const calls = [];
  const env = { routes: routes, emp: 'E1' };
  const fakeFetch = function (url, init) {
    calls.push({ url: url, method: init && init.method, body: init && init.body ? JSON.parse(init.body) : null });
    let rt = env.routes[(init && init.method) + ' ' + url] || { status: 200, data: { items: [] } };
    if (typeof rt === 'function') rt = rt(init);   // 순서대로 다른 답을 주는 길
    if (rt.reject) return Promise.reject(new Error('net'));
    return Promise.resolve({ ok: rt.status >= 200 && rt.status < 300, status: rt.status, json: function () { return Promise.resolve(rt.data); } });
  };
  const root = { store: { loadSession: function () { return { emp: env.emp }; }, isServerMode: function () { return true; } },
    dlg: { confirm: function (o) { env.confirmed = (env.confirmed || 0) + 1; env.confirmOpts = o; return Promise.resolve(env.confirm !== false); } } };   // 공통 확인 창 가짜(true/false 로 풀리는 Promise)
  const ctx = vm.createContext({ self: root, document: { getElementById: function (id) { return els[id] || null; } }, fetch: fakeFetch, setInterval: setInterval, clearInterval: clearInterval, setTimeout: setTimeout, clearTimeout: clearTimeout });
  vm.runInContext(SRC, ctx);
  return { ar: root.archive, els: els, calls: calls, env: env, handlers: handlers, appHandlers: appHandlers };
}
// [새 대화] 단추를 누른 것처럼 app 의 click 위임 핸들러를 부른다.
function clickNew(s) {
  const act = { getAttribute: function () { return 'new'; } };
  s.appHandlers.click({ target: { closest: function (sel) { return sel === '[data-act]' ? act : null; } } });
}
const Q = 'GET /archive/queries', P = 'GET /archive/presets';
const HIST_OK = { status: 200, data: { items: [{ query_id: 'Q1', question: '지난 질문', created_at: '2026-12-01' }] } };
const PRE_OK = { status: 200, data: { items: [{ preset_id: 'p1', question: '작년 선정 결과' }] } };

test('쓸 수 없음: 질문 기록·예시 질문이 404 면 화면 전체가 한 상태 — 안내 자리에 UNAVAILABLE_TEXT, 입력·묻기·새 대화 비활성, 다시 불러오기·예시 줄 숨김', async function () {
  const s = loadScreen({ [Q]: { status: 404, data: null }, [P]: { status: 404, data: null } });
  s.ar.mount(); await flush();
  assert.ok(s.els['ar-log'].innerHTML.indexOf(archive.UNAVAILABLE_TEXT) >= 0);
  assert.ok(s.els['ar-log'].innerHTML.indexOf('아직 질문이 없습니다.') < 0);
  assert.strictEqual(s.els['ar-input'].disabled, true);
  assert.strictEqual(s.els['ar-send'].disabled, true);
  assert.match(s.els['ar-hist'].innerHTML, /data-act="new" disabled/);
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('reload-hist') < 0 && s.els['ar-hist'].innerHTML.indexOf('불러오지 못했습니다') < 0);
  assert.strictEqual(s.els['ar-presets'].hidden, true);
});

test('쓸 수 없음: 한쪽만 404 여도(기록은 200, 예시만 404) 쓸 수 없음, 질문은 서버로 보내지 않는다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: { status: 404, data: null } });
  s.ar.mount(); await flush();
  assert.ok(s.els['ar-log'].innerHTML.indexOf(archive.UNAVAILABLE_TEXT) >= 0);
  assert.strictEqual(s.els['ar-input'].disabled, true);
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') >= 0 || s.els['ar-hist'].innerHTML.indexOf('disabled') > 0);
  s.els['ar-input'].value = '질문입니다';   // 비활성이어도 제출 이벤트가 들어오는 경우를 막는다
  s.handlers.submit({ preventDefault: function () {} }); await flush();
  assert.ok(!s.calls.some(function (c) { return c.method === 'POST'; }), 'off 에서는 POST 를 보내지 않는다');
});

test('오류 구분: 500·네트워크 오류는 쓸 수 없음이 아니라 \'불러오지 못했습니다\'+다시 불러오기, 입력칸은 그대로 쓴다', async function () {
  for (const bad of [{ status: 500, data: null }, { reject: true }]) {
    const s = loadScreen({ [Q]: bad, [P]: PRE_OK });
    s.ar.mount(); await flush();
    assert.ok(s.els['ar-hist'].innerHTML.indexOf('질문 기록을 불러오지 못했습니다.') >= 0 && s.els['ar-hist'].innerHTML.indexOf('data-act="reload-hist"') >= 0);
    assert.ok(s.els['ar-log'].innerHTML.indexOf(archive.UNAVAILABLE_TEXT) < 0);
    assert.ok(s.els['ar-log'].innerHTML.indexOf('아직 질문이 없습니다.') < 0);
    assert.strictEqual(s.els['ar-input'].disabled, false);
    assert.ok(s.els['ar-hist'].innerHTML.indexOf('data-act="new" disabled') < 0);
  }
});

test('정상(200): 질문 기록·예시 질문이 보이고 입력칸이 켜져 있다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK });
  s.ar.mount(); await flush();
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') >= 0 && s.els['ar-hist'].innerHTML.indexOf('reload-hist') < 0);
  assert.ok(s.els['ar-presets'].innerHTML.indexOf('작년 선정 결과') >= 0 && s.els['ar-presets'].hidden === false);
  assert.ok(s.els['ar-presets'].innerHTML.indexOf('대표 질문') >= 0);
  assert.ok(s.els['ar-log'].innerHTML.indexOf('아직 질문이 없습니다.') < 0);
  assert.strictEqual(s.els['ar-input'].disabled, false);
});

test('예시 질문 중복 호출 방지(P3-3): 응답 전에 mount 를 두 번 불러도 GET /archive/presets 는 한 번만 나간다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK });
  s.ar.mount(); s.ar.mount(); await flush();
  const n = function () { return s.calls.filter(function (c) { return c.method === 'GET' && c.url === '/archive/presets'; }).length; };
  assert.strictEqual(n(), 1);
  assert.ok(s.els['ar-presets'].innerHTML.indexOf('작년 선정 결과') >= 0);
  s.ar.unmount(); s.ar.mount(); await flush();   // 이미 받아 둔 뒤의 재마운트는 다시 부르지 않는다(기존 동작)
  assert.strictEqual(n(), 1);
});

test('예시 질문 429 뒤 재시도(P3-3): 첫 응답이 429 면 다음 mount 에서 다시 불러 예시가 보인다', async function () {
  let k = 0;
  const s = loadScreen({ [Q]: HIST_OK, [P]: function () { k += 1; return k === 1 ? { status: 429, data: null } : PRE_OK; } });
  const n = function () { return s.calls.filter(function (c) { return c.method === 'GET' && c.url === '/archive/presets'; }).length; };
  s.ar.mount(); await flush();
  assert.strictEqual(n(), 1);
  s.ar.unmount(); s.ar.mount(); await flush();
  assert.strictEqual(n(), 2);
  assert.ok(s.els['ar-presets'].innerHTML.indexOf('작년 선정 결과') >= 0);
});

test('예시 질문 중복 호출 방지(P3-3): 첫 응답 전에 [새 대화]를 눌러도 GET /archive/presets 는 한 번만 나간다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK });
  let click = null;
  s.els['ar-app'].addEventListener = function (t, fn) { if (t === 'click') click = fn; };   // 클릭 배선을 붙잡는다
  s.ar.mount();
  assert.ok(click, '클릭 배선이 있어야 한다');
  const target = { closest: function (sel) { return sel === '[data-act]' ? { getAttribute: function () { return 'new'; } } : null; } };
  click({ target: target });   // 응답이 오기 전에 [새 대화]
  await flush();
  const n = s.calls.filter(function (c) { return c.method === 'GET' && c.url === '/archive/presets'; }).length;
  assert.strictEqual(n, 1);
});

test('예시 질문(P3-3): 응답 전에 사번이 바뀌어 mount 하면 새 사번으로 다시 불러 2회, 오류 없이 예시가 보인다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK });
  s.ar.mount();
  s.env.emp = 'E2';
  s.ar.mount(); await flush();
  const n = s.calls.filter(function (c) { return c.method === 'GET' && c.url === '/archive/presets'; }).length;
  assert.strictEqual(n, 2);
  assert.ok(s.els['ar-presets'].innerHTML.indexOf('작년 선정 결과') >= 0);
});

test('쓸 수 없음 → 복귀: 탭을 옮겼다 돌아와(재마운트) 둘 다 200 이면 정상 화면으로 돌아온다', async function () {
  const s = loadScreen({ [Q]: { status: 404, data: null }, [P]: { status: 404, data: null } });
  s.ar.mount(); await flush();
  assert.strictEqual(s.els['ar-input'].disabled, true);
  s.ar.unmount();
  s.env.routes = { [Q]: HIST_OK, [P]: PRE_OK };
  s.ar.mount(); await flush();
  assert.strictEqual(s.els['ar-input'].disabled, false);
  assert.ok(s.els['ar-log'].innerHTML.indexOf(archive.UNAVAILABLE_TEXT) < 0 && s.els['ar-log'].innerHTML.indexOf('아직 질문이 없습니다.') < 0);
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('data-act="new" disabled') < 0);
  assert.ok(s.els['ar-presets'].innerHTML.indexOf('작년 선정 결과') >= 0);
});

test('사번 바뀜(L-4): 다른 탭에서 사번이 바뀐 뒤 질문하면 앞 사번의 follow_of 를 싣지 않고 대화를 비운다', async function () {
  const A = { status: 200, data: { query_id: 'QA1', question: '첫 질문', answer: { mode: 'EXTRACT', text: '답', sentences: [] }, sources: [] } };
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, 'POST /archive/search': A });
  s.ar.mount(); await flush();
  s.els['ar-input'].value = '첫 질문';
  s.handlers.submit({ preventDefault: function () {} }); await flush(); await flush();
  const posts = function () { return s.calls.filter(function (c) { return c.method === 'POST'; }); };
  assert.strictEqual(posts().length, 1);
  assert.ok(!('follow_of' in posts()[0].body), '첫 질문엔 follow_of 없음');
  s.env.emp = 'E2';   // 다른 탭에서 사번이 바뀜 — 이 탭은 mount 를 다시 거치지 않았다
  s.els['ar-input'].value = '둘째 질문';
  s.handlers.submit({ preventDefault: function () {} }); await flush(); await flush();
  assert.strictEqual(posts().length, 2);
  assert.strictEqual(posts()[1].body.question, '둘째 질문');
  assert.ok(!('follow_of' in posts()[1].body), '사번이 바뀐 뒤엔 follow_of 를 보내지 않는다');
});

// ── 12-22 내 질문 기록 ✕ 삭제(hide) ──
test('histHtml: 질문 단추의 형제로 ✕ 삭제 단추(data-hide·aria-label·title), 단추 안에 단추 없음, id 는 이스케이프, 전송 중엔 disabled', function () {
  const rows = [{ id: 'a"<b', question: '질문', full: '질문', date: '2026-12-01' }];
  const h = archive.histHtml(rows, '', 'ok');
  assert.match(h, /<\/button><button type="button" class="ar-hx" data-hide="a&quot;&lt;b" aria-label="이 질문을 내 기록에서 지우기" title="지우기">✕<\/button><\/li>/);
  assert.ok(!/<button[^>]*class="ar-hi[^>]*>(?:(?!<\/button>)[\s\S])*<button/.test(h), '단추 안에 단추 금지');
  assert.ok(h.indexOf('class="ar-hx"') > 0 && !/class="ar-hx"[^>]*disabled/.test(h));
  assert.match(archive.histHtml(rows, '', 'ok', true), /class="ar-hx"[^>]*disabled>✕/);
});
function clickHide(s, qid) {
  const hx = { getAttribute: function () { return qid; } };
  let stopped = false;
  s.appHandlers.click({ stopPropagation: function () { stopped = true; }, target: { closest: function (sel) { return sel === '.ar-hx' ? hx : null; } } });
  return function () { return stopped; };
}
const HIST2 = { status: 200, data: { items: [{ query_id: 'Q1', question: '지난 질문', created_at: '2026-12-01' }, { query_id: 'Q2', question: '다른 질문', created_at: '2026-12-01' }] } };
const HIDE1 = 'POST /archive/queries/Q1/hide';
const hides = function (s) { return s.calls.filter(function (c) { return c.method === 'POST' && /\/hide$/.test(c.url); }); };

test('✕ 삭제: confirm 뒤 hide 를 부르고 목록에서 그 줄만 뺀다(질문 열기로 번지지 않음)', async function () {
  const s = loadScreen({ [Q]: HIST2, [P]: PRE_OK, [HIDE1]: { status: 200, data: { query_id: 'Q1', hidden: true } } });
  s.ar.mount(); await flush();
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') >= 0);
  const stopped = clickHide(s, 'Q1'); await flush();
  assert.strictEqual(stopped(), true);
  assert.strictEqual(s.env.confirmed, 1);
  assert.strictEqual(hides(s).length, 1);
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') < 0 && s.els['ar-hist'].innerHTML.indexOf('다른 질문') >= 0);
  assert.ok(!s.calls.some(function (c) { return c.method === 'GET' && /\/archive\/queries\/Q1$/.test(c.url); }), '질문 열기 호출 없음');
});

test('✕ 삭제: confirm 을 취소하면 호출하지 않고 목록 그대로', async function () {
  const s = loadScreen({ [Q]: HIST2, [P]: PRE_OK, [HIDE1]: { status: 200, data: {} } });
  s.ar.mount(); await flush();
  s.env.confirm = false;
  clickHide(s, 'Q1'); await flush();
  assert.strictEqual(hides(s).length, 0);
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') >= 0);
});

test('✕ 삭제: 404(이미 없음)도 목록에서 뺀다', async function () {
  const s = loadScreen({ [Q]: HIST2, [P]: PRE_OK, [HIDE1]: { status: 404, data: null } });
  s.ar.mount(); await flush();
  clickHide(s, 'Q1'); await flush();
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') < 0);
});

test('✕ 삭제: 500 이면 목록을 유지하고 오류 문구를 입력칸 위 줄에 띄운다', async function () {
  const s = loadScreen({ [Q]: HIST2, [P]: PRE_OK, [HIDE1]: { status: 500, data: null } });
  s.ar.mount(); await flush();
  clickHide(s, 'Q1'); await flush();
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') >= 0);
  assert.strictEqual(s.els['ar-formmsg'].textContent, archive.hideErrorText(500));
  assert.ok(s.els['ar-formmsg'].textContent.indexOf('지우지 못했습니다') >= 0);
  assert.strictEqual(s.els['ar-formmsg'].hidden, false);
});

test('✕ 삭제: 지금 열린 대화를 지우면 [새 대화]처럼 초기화 — 대화 비움, 대표 질문 다시 보임', async function () {
  const OPEN = { status: 200, data: { query_id: 'Q1', question: '지난 질문', answer: { mode: 'EXTRACT', text: '답', sentences: [] }, citations: [] } };
  const s = loadScreen({ [Q]: HIST2, [P]: PRE_OK, 'GET /archive/queries/Q1': OPEN, [HIDE1]: { status: 200, data: { query_id: 'Q1', hidden: true } } });
  s.ar.mount(); await flush();
  const hi = { getAttribute: function () { return 'Q1'; } };
  s.appHandlers.click({ target: { closest: function (sel) { return sel === '.ar-hi' ? hi : null; } } }); await flush();
  assert.strictEqual(s.els['ar-presets'].hidden, true, '대화가 열려 있으면 대표 질문은 숨김');
  clickHide(s, 'Q1'); await flush(); await flush();
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('지난 질문') < 0);
  assert.strictEqual(s.els['ar-presets'].hidden, false);
  assert.ok(s.els['ar-hist'].innerHTML.indexOf('aria-current') < 0);
});

test('histHtml: off 상태는 [새 대화]만 막고 목록·다시 불러오기를 그리지 않는다', function () {
  const h = archive.histHtml([], '', 'off');
  assert.match(h, /data-act="new" disabled/);
  assert.ok(h.indexOf('ar-none') < 0 && h.indexOf('reload-hist') < 0);
  assert.ok(archive.histHtml([], '', 'error').indexOf('reload-hist') > 0 && archive.histHtml([], '', 'error').indexOf(' disabled') < 0);
});

// ── 12-21 멀티턴(해석 줄·이어받기·이력 없음·되묻기 사유·AI 띠) ──
const INTERP = '‘작년’을 2025년에 시작한 약정으로 이해하고, 국민연금공단의 금고 은행을 찾았습니다.';
function withAnswer(o) { return resp({ answer: Object.assign({}, resp().answer, o) }); }

test('해석 줄(R1): 이름표 오른쪽 같은 줄(p.ar-mh 하나)에 .ar-rd, 서버 글은 esc, 태그가 없으면 줄의 맨 앞, 없으면 안 그린다', function () {
  const h = archive.answerHtml(withAnswer({ interpretation: INTERP }));
  assert.ok(h.indexOf('<p class="ar-mh"><span class="tg tg-mode"') === 0);
  assert.ok(h.indexOf('>기록 발췌</span> <span class="ar-rd">' + INTERP + '</span></p>') > 0);
  assert.strictEqual((h.match(/class="ar-mh"/g) || []).length, 1, '새 줄을 만들지 않는다');
  const x = archive.answerHtml(withAnswer({ interpretation: '<b>x</b>를 찾았습니다.' }));
  assert.ok(x.indexOf('<b>x') < 0 && x.indexOf('&lt;b&gt;x&lt;/b&gt;') > 0);
  const nf = archive.answerHtml({ answer: { mode: 'NOT_FOUND', sentences: [], message: '기록에서 찾지 못했습니다.', interpretation: '‘작년’을 2025년에 시작한 약정으로 이해하고 찾아봤습니다.' } });
  assert.ok(nf.indexOf('<p class="ar-mh"><span class="ar-rd">‘작년’') === 0 && nf.indexOf('tg-mode') < 0);
  assert.ok(archive.answerHtml(resp()).indexOf('ar-rd') < 0);
  assert.ok(archive.answerHtml(withAnswer({ interpretation: '   ' })).indexOf('ar-rd') < 0);
  assert.ok(archive.answerHtml(withAnswer({ interpretation: 7 })).indexOf('ar-rd') < 0, '글이 아니면 그리지 않는다');
  ['CLARIFY', 'NO_HISTORY'].forEach(function (m) {
    assert.ok(archive.answerHtml({ answer: { mode: m, sentences: [], interpretation: INTERP, message: 'm' }, clarify: { candidates: [] } }).indexOf('ar-rd') < 0, m);
  });
  assert.ok(SRC.replace(/\/\/.*$/gm, '').indexOf('이해하고') < 0, '화면이 해석 문장을 짓지 않는다(서버 글만)');
});

test('진행 중 알림(notice): 해석 줄과 별도 줄(p.ar-nt), esc, 없으면 없음', function () {
  const h = archive.answerHtml(withAnswer({ interpretation: INTERP, notice: '국민연금공단은 진행 중인 제안이 있습니다.' }));
  assert.ok(h.indexOf('</span></p><p class="ar-nt"><span class="ar-ntk">알림</span> 국민연금공단은 진행 중인 제안이 있습니다.</p>') > 0, '해석 줄 바로 아래 + 앞에 \'알림\' 글자');
  assert.ok(/\.ar-a \.ar-nt \{[^}]*border-left:3px solid var\(--orange\)[^}]*padding:6px 10px|\.ar-a \.ar-nt \{[^}]*padding:6px 10px[^}]*border-left:3px solid var\(--orange\)/.test(HTML), '경고 토큰·왼쪽 3px·여백 6px 10px');
  assert.ok(/\.ar-a \.ar-nt \{[^}]*font-size:16px[^}]*font-weight:600/.test(HTML));
  assert.ok(archive.answerHtml(withAnswer({ notice: '<i>n</i>' })).indexOf('<i>n') < 0);
  assert.ok(archive.answerHtml(resp()).indexOf('ar-nt') < 0);
  assert.ok(archive.answerHtml(withAnswer({ notice: null })).indexOf('ar-nt') < 0);
});

test('liveText: 해석 줄이 있으면 \'조건 …\' 꼬리 대신 그 문장을 읽고, 이력 없음은 그 문장, 되물음은 후보 수(0곳이면 기관 이름 안내)', function () {
  const r = withAnswer({ interpretation: INTERP });
  r.intent = INTENT;
  assert.strictEqual(archive.liveText(r), '답이 도착했습니다, 출처 2개. ' + INTERP);
  assert.ok(archive.liveText(resp({ intent: INTENT })).indexOf(', 조건 ') > 0);
  assert.strictEqual(archive.liveText({ answer: { mode: 'NOT_FOUND', sentences: [], interpretation: INTERP } }), '기록에서 찾지 못했습니다. ' + INTERP);
  const nh = { answer: { mode: 'NO_HISTORY', sentences: [], message: '국민연금공단의 제안 준비 이력을 찾지 못했습니다.' } };
  assert.strictEqual(archive.liveText(nh), '국민연금공단의 제안 준비 이력을 찾지 못했습니다.');
  assert.strictEqual(archive.liveText({ answer: { mode: 'CLARIFY', sentences: [] }, clarify: { candidates: [] } }), '기관 이름을 적어 주세요');
  assert.strictEqual(archive.liveText({ answer: { mode: 'CLARIFY', sentences: [] }, clarify: { candidates: [{ institution_id: 'I1', institution_name: 'A' }] } }), '어느 기관인지 되물었습니다, 후보 1곳');
});

test('NO_HISTORY(R4): 서버 문장을 .ar-nf 한 줄로(esc), 이름표·해석 줄·건수·출처 칩 없음, 낭독 있음', function () {
  const nh = { query_id: 'aq-n', answer: { mode: 'NO_HISTORY', sentences: [], message: '<b>국민연금공단</b>의 제안 준비 이력을 찾지 못했습니다.' }, citations: [CITE], counts: { records: 5, matched: 2 }, intent: INTENT };
  const h = archive.answerHtml(nh, '', false);
  assert.ok(h.indexOf('<p class="ar-nf">&lt;b&gt;국민연금공단&lt;/b&gt;의 제안 준비 이력을 찾지 못했습니다.</p>') === 0 && h.length === h.indexOf('</p>') + 4);
  assert.ok(h.indexOf('ar-chip') < 0 && h.indexOf('ar-mh') < 0 && h.indexOf('ar-cnt') < 0 && h.indexOf('<button') < 0);
  assert.strictEqual(archive.countsText(nh), '');
  assert.strictEqual(archive.modeTag(nh), null);
  assert.ok(archive.answerHtml({ answer: { mode: 'NO_HISTORY' } }).indexOf('제안 준비 이력을 찾지 못했습니다.') > 0, '문장이 없으면 기본 문구');
  assert.ok(archive.intentHtml(INTENT).indexOf('기관') > 0, '조건 칩(기관)은 그대로 보인다');
});

test('되묻기(R3): 사유 서버 글은 esc, 후보 1곳이어도 단추, 0곳이면 단추·이름표 없이 첫 줄만(+사유), 마지막이 아닌 턴은 단추 숨김', function () {
  const one = { answer: { mode: 'CLARIFY', message: '어느 기관인가요?', sentences: [] }, clarify: { reason: 'UNMATCHED_INSTITUTION', reason_text: "'<i>가나</i>'와 같은 이름의 기관을 찾지 못했습니다.", candidates: [{ institution_id: 'I1', institution_name: '국민연금공단' }] } };
  const h = archive.answerHtml(one, '', false);
  assert.strictEqual((h.match(/class="ar-pre ar-pick"/g) || []).length, 1);
  assert.ok(h.indexOf('<i>가나') < 0 && h.indexOf('&lt;i&gt;가나&lt;/i&gt;') > h.indexOf('<p class="ar-rs">'));
  assert.ok(h.indexOf('class="ar-cl"') < h.indexOf('class="ar-rs"') && h.indexOf('class="ar-rs"') < h.indexOf('class="ar-pk"'), '첫 줄 → 사유 → 단추');
  const zero = { answer: one.answer, clarify: { reason: 'NO_INSTITUTION', reason_text: '질문에 기관이 없어 어느 기관 기록을 찾을지 정하지 못했습니다.', candidates: [] } };
  const z = archive.answerHtml(zero, '', false);
  assert.ok(z.indexOf('어느 기관인가요?') >= 0 && z.indexOf('<button') < 0 && z.indexOf('ar-pl') < 0 && z.indexOf('ar-pk') < 0);
  assert.ok(archive.answerHtml(one, '', true).indexOf('ar-pick') < 0);
  assert.ok(h.indexOf('</div><p class="ar-ph">목록에 없으면 아래 칸에 기관 이름을 적어 주세요</p>') > h.indexOf('ar-pick'), '후보 단추 뒤 보조 문장');
  assert.ok(archive.answerHtml(one, '', true).indexOf('ar-ph') < 0 && z.indexOf('ar-ph') < 0, '단추가 없으면 보조 문장도 없다');
  assert.ok(/\.ar-a \.ar-ph \{[^}]*font-size:15px[^}]*color:var\(--muted\)/.test(HTML));
  // 되묻는 단계 칩: '(찾지 못함)' 없이, 기관은 '(정하지 못함)', 낱말 칩은 없다
  const cit = { institutions: [], unmatched_institution: '', source: { institution: 'NONE' }, terms: [{ word: '가산금리', hit: false }] };
  const ch = archive.intentHtml(cit, [], true);
  assert.ok(ch.indexOf('찾지 못함') < 0 && ch.indexOf('전체') < 0 && ch.indexOf('<span class="x">(정하지 못함)</span>') > 0 && ch.indexOf('낱말') < 0 && ch.indexOf('가산금리') < 0);
  assert.ok(archive.intentHtml(cit, []).indexOf('낱말') < 0 && archive.intentHtml(cit, []).indexOf('가산금리') < 0 && archive.intentHtml(cit, []).indexOf('<span class="x">전체</span>') > 0, '되묻기가 아니면 기관 전체 칩만');
  assert.ok(archive.intentHtml({ institutions: [], unmatched_institution: '가나', source: { institution: 'NONE' } }, [], true).indexOf('가나 <span class="x">(정하지 못함)</span>') > 0);
  assert.ok(archive.answerHtml({ answer: one.answer, clarify: { candidates: [] } }, '', false).indexOf('ar-rs') < 0, 'reason_text 없으면 줄도 없다');
});

test('이어받음(R2): inherited.message 와 EXPIRED 는 질문 아래 줄(esc), 칩 꼬리표 \'(앞 질문)\'은 CONTEXT 로 이어받은 차원에만', function () {
  const ctx = { inherited: { kind: 'CONTEXT', dims: ['institution', 'period', 'terms'], message: '앞 질문의 국민연금공단, 2025년을 이어서 <b>찾았습니다</b>.' } };
  const f = archive.followNoteHtml(ctx);
  assert.ok(f.indexOf('<p class="ar-fw">앞 질문의 국민연금공단, 2025년을 이어서 &lt;b&gt;찾았습니다&lt;/b&gt;.</p>') === 0 && f.indexOf('<b>') < 0);
  assert.strictEqual(archive.followNoteHtml({ follow_status: 'EXPIRED' }), '<p class="ar-fw">앞 대화가 30분이 지나 새 질문으로 찾았습니다.</p>');
  assert.strictEqual(archive.EXPIRED_TEXT.indexOf('앞 대화가 30분이 지나 새 질문으로 찾았습니다'), 0);
  assert.strictEqual(archive.followNoteHtml({ follow_status: 'INHERITED' }), '');
  assert.strictEqual(archive.followNoteHtml({ follow_status: 'NONE' }), '');
  assert.strictEqual(archive.followNoteHtml(null), '');
  assert.deepStrictEqual(archive.inheritedDims(ctx), ['기관', '기간']);   // terms 는 칩이 없다
  assert.deepStrictEqual(archive.inheritedDims({ inherited: { kind: 'CLARIFY_PICK', dims: ['institution'] } }), [], '단추로 고른 기관은 이어받은 게 아니다');
  assert.deepStrictEqual(archive.inheritedDims(null), []);
  const it = Object.assign({}, INTENT, { browse: false });
  const c = archive.intentHtml(it, ['기관', '기간']);
  assert.ok(c.indexOf('한국부동산원 <span class="x">(앞 질문)</span>') > 0 && c.indexOf('작년(2025) <span class="x">(앞 질문)</span>') > 0);
  assert.ok(c.indexOf('<li title="앞 질문에서 이어받은 조건"><span class="k">기관</span>') > 0);
  assert.ok(c.indexOf('선정 현황 <span') < 0, '이어받지 않은 종류에는 꼬리표가 없다');
  assert.ok(archive.intentHtml(it).indexOf('앞 질문') < 0);
  assert.strictEqual(archive.followNoteHtml({ follow_status: 'INHERITED', inherited: { kind: 'CLARIFY_PICK', dims: ['institution'], message: '앞 질문을 광진구 기준으로 이어서 찾았습니다.' } }), '', '후보로 고른 경우 카드 밖 문장은 없다(해석 한 줄이 대신)');
});

test('입력칸 예시 글(R3·R6): 되묻는 동안(이 화면에서 받은 마지막 CLARIFY)만 교체, 그 밖·쓸 수 없음·다시 연 기록은 기본', function () {
  assert.strictEqual(archive.placeholderFor([], false), archive.PLACEHOLDER);
  assert.strictEqual(archive.placeholderFor([{ q: 'a', resp: CLR }], false), archive.CLARIFY_PLACEHOLDER);
  assert.strictEqual(archive.CLARIFY_PLACEHOLDER, '기관 이름을 적어 주세요 (예: 국민연금공단)');
  assert.strictEqual(archive.placeholderFor([{ q: 'a', resp: CLR }], true), archive.PLACEHOLDER);
  assert.strictEqual(archive.placeholderFor([{ q: 'a', resp: CLR, reopened: true }], false), archive.PLACEHOLDER);
  assert.strictEqual(archive.placeholderFor([{ q: 'a', resp: CLR }, { q: 'b', resp: resp() }], false), archive.PLACEHOLDER);
  assert.strictEqual(archive.placeholderFor([{ q: 'a', resp: null }], false), archive.PLACEHOLDER);
});

const SRCNC = SRC.replace(/\/\/.*$/gm, '');
test('멀티턴 배선(소스): 예시 질문 단추는 follow_of 를 보내지 않고, 사번이 바뀌면 대화를 비우고, 쓸 수 없음이 되면 AI 띠를 거둔다', function () {
  assert.ok(/followOf = isPreset \? '' : archive\.followOf\(S\.turns\)/.test(SRCNC));
  assert.ok(/followInstitutionId: pick && followOf \? pick\.id : ''/.test(SRCNC), '기관 id 는 후보 단추 + follow_of 일 때만');
  assert.ok(/S\.who !== who[\s\S]*?S = freshState\(who\)/.test(SRCNC) && /function freshState\(who\) \{\s*return \{ who: who, turns: \[\]/.test(SRCNC));
  assert.ok(/if \(off\) \{ st\.aiCode = ''; paintAiBand\(\); \}/.test(SRCNC));
  assert.ok(/b\.classList\.toggle\('is-warn', !\(s && s\.plain\)\)/.test(SRCNC));
  assert.ok(/i\.placeholder = archive\.PLACEHOLDER/.test(SRCNC), 'forget 도 기본 예시로');
  assert.ok(HTML.indexOf('.ar-a .ar-rd {') > 0 && HTML.indexOf('.ar-fw {') > 0 && HTML.indexOf('.ar-a .ar-nt {') > 0);
});

const POSTK = 'POST /archive/search';
function ansR(o) {
  return Object.assign({ query_id: 'aq-1', answer: { mode: 'EXTRACT', sentences: [{ text: '답입니다.', cite_ids: [] }], interpretation: null, notice: null, fallback_cd: null },
    citations: [], counts: { records: 3, matched: 2 }, intent: { source: {} } }, o || {});
}
async function sendQ(s, text) {
  s.els['ar-input'].value = text;
  s.handlers.submit({ preventDefault: function () {} });
  await flush(); await flush();
}
function posts(s) { return s.calls.filter(function (c) { return c.method === 'POST'; }); }

test('멀티턴 흐름: 첫 질문은 follow_of 없음 → 다음 질문은 직전 query_id → 이어받은 후속은 사용자 글 그대로·칩 꼬리표 → 되물음 → 단추 아닌 직접 입력은 실제 질문으로 교체', async function () {
  const q = [
    ansR({ query_id: 'aq-1' }),
    ansR({ query_id: 'aq-2', question: '국민연금공단 2025년 회의록은', follow_of: 'aq-1', follow_status: 'INHERITED',
      inherited: { kind: 'CONTEXT', dims: ['institution', 'period'], message: '앞 질문의 국민연금공단, 2025년을 이어서 찾았습니다.' },
      intent: { institutions: [{ institution_id: 'I1', institution_name: '국민연금공단' }], kinds: [], date_from: '2025-01-01', date_to: '2025-12-31', period_label: '2025년', source: { institution: 'QUESTION', period: 'QUESTION' } } }),
    ansR({ query_id: 'aq-3', answer: { mode: 'CLARIFY', message: '어느 기관인가요?', sentences: [] }, clarify: { need: 'INSTITUTION', reason: 'NO_INSTITUTION', reason_text: '질문에 기관이 없어 어느 기관 기록을 찾을지 정하지 못했습니다.', candidates: [] } }),
    ansR({ query_id: 'aq-4', question: '국민연금공단 금고 약정', follow_of: 'aq-3', follow_status: 'INHERITED', inherited: { kind: 'CLARIFY_PICK', dims: ['institution'], message: '앞 질문을 국민연금공단 기준으로 이어서 찾았습니다.' } }),
    ansR({ query_id: 'aq-5', follow_status: 'EXPIRED' })
  ];
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: q.shift() }; } });
  s.ar.mount(); await flush();
  assert.strictEqual(s.els['ar-input'].placeholder, archive.PLACEHOLDER);
  await sendQ(s, '작년 금고 은행');
  assert.strictEqual(posts(s)[0].body.follow_of, undefined, '첫 질문엔 없다');
  await sendQ(s, '그럼 회의록은');
  assert.strictEqual(posts(s)[1].body.follow_of, 'aq-1', 'EXTRACT 턴 뒤에도 보낸다(모든 모드)');
  let log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('그럼 회의록은') >= 0 && log.indexOf('국민연금공단 2025년 회의록은') < 0, 'CONTEXT 는 사용자 말풍선 원문 유지');
  assert.ok(log.indexOf('<p class="ar-fw">앞 질문의 국민연금공단, 2025년을 이어서 찾았습니다.</p>') >= 0);
  assert.ok(log.indexOf('국민연금공단 <span class="x">(앞 질문)</span>') >= 0 && log.indexOf('2025년 <span class="x">(앞 질문)</span>') >= 0);
  await sendQ(s, '금고 약정');
  assert.strictEqual(posts(s)[2].body.follow_of, 'aq-2');
  assert.strictEqual(s.els['ar-input'].placeholder, archive.CLARIFY_PLACEHOLDER, '되묻는 동안 예시 글');
  log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('어느 기관인가요?') >= 0 && log.indexOf('ar-rs') >= 0 && log.indexOf('<button') < 0);
  assert.match(s.els['ar-live'].textContent, /^기관 이름을 적어 주세요$/);
  await sendQ(s, '국민연금공단');
  assert.strictEqual(posts(s)[3].body.follow_of, 'aq-3');
  assert.strictEqual(posts(s)[3].body.follow_institution_id, undefined, '직접 입력은 기관 id 없이');
  log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('국민연금공단 금고 약정') >= 0, 'CLARIFY_PICK 은 실제 질문으로 교체');
  assert.ok(log.indexOf('기준으로 이어서 찾았습니다') < 0, 'CLARIFY_PICK 의 카드 밖 문장은 없다');
  assert.strictEqual(s.els['ar-input'].placeholder, archive.PLACEHOLDER, '되묻기가 끝나면 기본 예시로');
  await sendQ(s, '다시 질문');
  assert.strictEqual(posts(s)[4].body.follow_of, 'aq-4');
  assert.ok(s.els['ar-log'].innerHTML.indexOf(archive.EXPIRED_TEXT) >= 0);
});

test('사번이 바뀌면 대화를 비운다: 새 사번의 첫 질문에는 follow_of 가 없다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: ansR() }; } });
  s.ar.mount(); await flush();
  await sendQ(s, '작년 금고 은행');
  assert.ok(s.els['ar-log'].innerHTML.indexOf('작년 금고 은행') >= 0);
  s.env.emp = 'E2';
  s.ar.unmount(); s.ar.mount(); await flush();
  assert.ok(s.els['ar-log'].innerHTML.indexOf('작년 금고 은행') < 0 && s.els['ar-log'].innerHTML === '');
  await sendQ(s, '새 사번 질문');
  assert.strictEqual(posts(s)[1].body.follow_of, undefined);
});

test('AI 띠: LLM_OFF 만 주황(is-warn) 없는 띠, UNREACHABLE 등은 주황, 쓸 수 없음이 되면 띠를 거둔다(R6)', async function () {
  let code = 'LLM_OFF';
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: ansR({ answer: { mode: 'EXTRACT', sentences: [{ text: 'a', cite_ids: [] }], fallback_cd: code } }) }; } });
  let warn = null;
  s.els['ar-aiband'].classList.toggle = function (c, on) { if (c === 'is-warn') warn = on; };
  s.ar.mount(); await flush();
  await sendQ(s, '질문 하나');
  assert.strictEqual(s.els['ar-aiband'].hidden, false);
  assert.strictEqual(warn, false, 'LLM_OFF 는 주황 없음');
  code = 'LLM_UNREACHABLE';
  await sendQ(s, '질문 둘');
  assert.strictEqual(s.els['ar-aiband'].hidden, false);
  assert.strictEqual(warn, true);
  s.env.routes[Q] = { status: 404, data: null };
  s.ar.mount(); await flush();
  assert.ok(s.els['ar-log'].innerHTML.indexOf(archive.UNAVAILABLE_TEXT) >= 0);
  assert.strictEqual(s.els['ar-aiband'].hidden, true, '쓸 수 없음에서는 AI 띠가 없다');
});

test('쓸 수 없음이 되면 되묻기 예시 글도 기본으로 되돌린다(R6)', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: ansR({ answer: { mode: 'CLARIFY', message: '어느 기관인가요?', sentences: [] }, clarify: { candidates: [] } }) }; } });
  s.ar.mount(); await flush();
  await sendQ(s, '작년 금고');
  assert.strictEqual(s.els['ar-input'].placeholder, archive.CLARIFY_PLACEHOLDER);
  s.env.routes[Q] = { status: 404, data: null };
  s.ar.mount(); await flush();
  assert.strictEqual(s.els['ar-input'].placeholder, archive.PLACEHOLDER);
});

// ── 바뀐 이유 답(format CHANGE_REASON, 시안 A안: 표 중심) ─────────────────────
function crResp(o) {
  const row = function (date, value, excerpt, ids, changed) { return { cells: { date: date, src: '담당자 메모 · 금리 승인안', value: value, excerpt: excerpt }, cite_ids: ids, changed: changed, change_label: changed ? '본안 바뀜' : null }; };
  return Object.assign({ query_id: 'aq-cr', demo: false,
    answer: { mode: 'EXTRACT', format: 'CHANGE_REASON', message: null, sentences: [{ text: '옛 문장', cite_ids: ['c1'] }],
      sections: [
        { key: 'REASON', title: '바뀐 이유', lines: [
          { type: 'SUMMARY', text: '가산금리 값은 0.13%p에서 0.12%p로 바뀌었습니다.', cite_ids: ['c1', 'c2'], ai_generated: false, ai_estimate: false },
          { type: 'QUOTE', text: '(2026-12-05) 검토 의견 <b>견적</b> 언급', cite_ids: ['c1'], ai_generated: false, ai_estimate: false },
          { type: 'NOTE', text: '사유 문장은 기록에 없습니다.', cite_ids: [], ai_generated: false, ai_estimate: false }] },
        { key: 'EVIDENCE', title: '근거', table: { columns: [{ key: 'date', label: '날짜' }, { key: 'src', label: '출처' }, { key: 'value', label: '값' }, { key: 'excerpt', label: '내용' }], rows: [
          row('2026-11-20', '0.13%p', '신청 <i>x</i>', ['c1'], false),
          row('2026-12-11', '0.13 → 0.12%p', '절충안으로 바꿈', ['c2'], true)] } }] },
    citations: [CITE, MIN], counts: { records: 12, matched: 2 }, truncated: false }, o || {});
}

test('바뀐 이유: format+sections 가 있으면 절(h4)·요약+칩·기록된 사유 인용·근거 표로 그린다, sentences 문장은 그리지 않는다', function () {
  const h = archive.answerHtml(crResp());
  assert.ok(h.indexOf('<h4 class="cr-h">바뀐 이유</h4>') >= 0 && h.indexOf('<h4 class="cr-h">근거</h4>') >= 0);
  assert.ok(h.indexOf('class="cr-sum"') >= 0 && h.indexOf('0.13%p에서 0.12%p로') >= 0);
  assert.ok(h.indexOf('>' + archive.chipLabel(CITE, false) + '</button>') >= 0, '요약 문장 칩은 기록 이름표');
  assert.ok(h.indexOf('<p class="cr-rk">기록된 사유</p>') >= 0);
  assert.ok(h.indexOf('<time class="cr-d" datetime="2026-12-05">2026-12-05</time><blockquote class="cr-q">') >= 0, '날짜가 인용 앞');
  assert.ok(h.indexOf('옛 문장') < 0 && h.indexOf('ar-sent') < 0);
  assert.ok(h.indexOf('<caption>') > 0 && h.indexOf('<th scope="col">날짜</th>') > 0 && h.indexOf('<th scope="row">2026-11-20</th>') > 0);
});

test('바뀐 이유: changed 행만 is-chg + 글자 표식 \'본안 바뀜\', 표·인용 안 칩 글자는 \'원문\'(낭독 이름에 기록 이름)', function () {
  const h = archive.answerHtml(crResp());
  const table = h.slice(h.indexOf('<table'), h.indexOf('</table>'));
  assert.strictEqual((table.match(/class="is-chg"/g) || []).length, 1);
  assert.strictEqual((table.match(/본안 바뀜/g) || []).length, 1);
  assert.ok(table.indexOf('<td class="c-v"><span class="vl">0.13 → 0.12%p</span><span class="cr-mk">본안 바뀜</span>') > 0);
  assert.ok(table.indexOf('<td class="c-c"><button') > 0 && table.indexOf('>원문</button>') > 0);
  assert.ok(table.indexOf('aria-label="' + archive.chipLabel(MIN, false) + ' 원문 보기"') > 0);
  assert.ok(table.indexOf('담당자 메모<small>금리 승인안</small>') > 0, '출처 · 소제목 은 소제목을 작은 글로');
  assert.ok(h.indexOf('data-rid="' + CITE.id + '"') > 0 && h.indexOf('data-qid="aq-cr"') > 0, '칩은 기존 칩과 같은 data 속성(클릭 → 오른쪽 패널)');
});

test('바뀐 이유: 표식 글자는 change_label 그대로, changed 만 true 이고 label 이 없으면 표식·강조 없음, 머리 \'내용\' 은 \'내용 발췌\'', function () {
  const r = crResp();
  const rows = r.answer.sections[1].table.rows;
  rows[1].change_label = '참고안 바뀜';
  rows[0].changed = true; rows[0].change_label = null;
  const h = archive.answerHtml(r);
  assert.strictEqual((h.match(/class="is-chg"/g) || []).length, 1);
  assert.ok(h.indexOf('참고안 바뀜') > 0 && h.indexOf('본안 바뀜') < 0);
  assert.strictEqual((h.match(/<li class="cr-ti is-chg">/g) || []).length, 1);
  assert.ok(h.indexOf('<th scope="col">내용 발췌</th>') > 0 && h.indexOf('<th scope="col">내용</th>') < 0);
  const n = crResp(); n.answer.sections[1].table.caption = '근거 기록 2건, 굵은 줄이 본안이 바뀐 기록입니다.';
  assert.ok(archive.answerHtml(n).indexOf('<caption>근거 기록 2건, 굵은 줄이 본안이 바뀐 기록입니다.</caption>') > 0);
  assert.ok(archive.answerHtml(crResp()).indexOf('값이 바뀐 기록입니다.') > 0);
});

test('바뀐 이유: 값 앞의 갈래 낱말(신청·승인·본안·참고안)은 .q 로 떼고 숫자는 그대로, 못 떼면 통째로(이스케이프 유지)', function () {
  const r = crResp();
  const rows = r.answer.sections[1].table.rows;
  rows[0].cells.value = '본안 0.13%p, 참고안 0.11%p';
  rows[1].cells.value = '<b>신청</b> 1,000';
  const h = archive.answerHtml(r);
  assert.ok(h.indexOf('<span class="q">본안</span> 0.13%p, <span class="q">참고안</span> 0.11%p') > 0);
  assert.ok(h.indexOf('&lt;b&gt;신청&lt;/b&gt; 1,000') > 0 && h.indexOf('<b>신청</b>') < 0);
  assert.ok(/\.cr-tbl \.c-v \.q \{/.test(HTML));
});

test('countsText: 찾은 수와 보여 준 수가 다르면 \'기록 N건 중 M건을 보여 드립니다.\', 같으면 기존 문구', function () {
  assert.strictEqual(archive.countsText(resp({ counts: { records: 12, matched: 5, shown: 3 } })), '기록 5건 중 3건을 보여 드립니다.');
  assert.strictEqual(archive.countsText(resp({ counts: { records: 12, matched: 2, shown: 2 } })), '기록 12건 중 2건에서 찾았습니다.');
});

test('바뀐 이유: NOTE 줄은 보조 글자 문단, 모든 글은 이스케이프', function () {
  const h = archive.answerHtml(crResp());
  assert.ok(h.indexOf('<p class="cr-note">사유 문장은 기록에 없습니다.</p>') > 0);
  assert.ok(h.indexOf('<b>견적</b>') < 0 && h.indexOf('&lt;b&gt;견적&lt;/b&gt;') > 0);
  assert.ok(h.indexOf('<i>x</i>') < 0 && h.indexOf('&lt;i&gt;x&lt;/i&gt;') > 0);
  const x = crResp(); x.answer.sections[0].title = '<u>제목</u>';
  assert.ok(archive.answerHtml(x).indexOf('<u>') < 0);
});

test('바뀐 이유(B안): 날짜순 흐름(.cr-tl)이 본문, 같은 기록 표는 details 접힘(열린 채로 오지 않는다)', function () {
  const h = archive.answerHtml(crResp());
  assert.ok(h.indexOf('<ol class="cr-tl"') > 0 && h.indexOf('cr-wrap') < 0 && h.indexOf('cr-narrow') < 0);
  assert.strictEqual((h.match(/<li class="cr-ti/g) || []).length, 2);
  assert.ok(h.indexOf('<li class="cr-ti is-chg">') > 0 && h.indexOf('<b>0.13 → 0.12%p</b> <span class="cr-mk">본안 바뀜</span>') > 0);
  assert.ok(h.indexOf('<details class="cr-fold"><summary>같은 기록을 표로 보기 (2건)</summary><table') > 0);
  assert.ok(h.indexOf('<ol') < h.indexOf('<details') && h.indexOf('<details open') < 0);
  assert.ok(HTML.indexOf('@container cr') < 0 && /\.cr-fold\[open\]/.test(HTML));
  assert.ok(/\.cr-tbl tr\.is-chg > th \{[^}]*3px/.test(HTML) && /\.ar-a \.cr-h \{/.test(HTML));
});

test('바뀐 이유: 근거 행이 없으면 머리줄 + 빈 행 1줄(tb-empty), 값 없는 NOTE 도 그대로', function () {
  const r = crResp(); r.answer.sections[1].table.rows = [];
  const h = archive.answerHtml(r);
  assert.ok(h.indexOf('<thead>') > 0 && h.indexOf('<tr class="tb-empty"><td colspan="5">') > 0);
  assert.ok(h.indexOf('cr-tl') < 0 && h.indexOf('<details') < 0, '빈 표에는 흐름·접힘이 없다');
});

test('바뀐 이유: \'기록 발췌\' 이름표는 이 유형에서 뺀다(해석 줄은 유지), 이전 유형은 그대로', function () {
  const r = crResp(); r.answer.interpretation = '가산금리 변화로 이해했습니다.';
  assert.strictEqual(archive.modeTag(r), null);
  const h = archive.answerHtml(r);
  assert.ok(h.indexOf('기록 발췌') < 0 && h.indexOf('가산금리 변화로 이해했습니다.') > 0);
  assert.ok(archive.answerHtml(resp()).indexOf('기록 발췌') > 0, '일반 발췌 답은 이름표 유지');
});

test('바뀐 이유: format 이 다르거나 sections 가 비면 지금처럼 sentences 로 그린다', function () {
  const r1 = crResp(); r1.answer.sections = [];
  const h1 = archive.answerHtml(r1);
  assert.ok(h1.indexOf('ar-sent') > 0 && h1.indexOf('cr-sec') < 0);
  const r2 = crResp(); r2.answer.format = null;
  assert.ok(archive.answerHtml(r2).indexOf('cr-sec') < 0);
  assert.strictEqual(archive.isChangeReason(crResp().answer), true);
  assert.strictEqual(archive.isChangeReason({ format: 'CHANGE_REASON' }), false);
});

test('바뀐 이유: 낭독 한 줄은 sections 의 출처 수, 다시 연 답(reopened)도 같은 렌더(answerHtml 하나를 쓴다)', function () {
  assert.ok(archive.liveText(crResp()).indexOf('출처 2개') > 0);
  assert.ok(/archive\.answerHtml3\(t\.resp, \{ openRid: S\.rid, noPick: i !== lastIdx \|\| !!t\.reopened,/.test(SRC) && /return archive\.answerHtml\(r, openRid, noPick\)/.test(SRC), 'paintLog 가 reopened 답에도 같은 렌더(answerHtml3 → aiTurnAnswerHtml → answerHtml 경유)');
});

// ── 12-22 3단 답: 1. 요약 내용 / 2. 상세 내용 / 3. 출처(항상 마지막 문단) ──
function s3parts(h) {
  const i1 = h.indexOf('1. 요약 내용'), i2 = h.indexOf('2. 상세 내용'), i3 = h.indexOf('3. 출처');
  return { i1: i1, i2: i2, i3: i3, sum: h.slice(i1, i2), det: h.slice(i2, i3), src: h.slice(i3) };
}
function cnt(h, s) { return h.split(s).length - 1; }

test('3단: 일반 발췌 답은 1. 요약 내용 → 2. 상세 내용(칩 없음) → 3. 출처(칩 단추, 마지막)', function () {
  const h = archive.answerHtml3(resp(), {});
  const p = s3parts(h);
  assert.ok(p.i1 >= 0 && p.i1 < p.i2 && p.i2 < p.i3);
  assert.ok(p.det.indexOf('ar-chip') < 0 && p.det.indexOf('data-rid') < 0, '상세에는 항목별 칩이 없다');
  assert.ok(p.det.indexOf('금리 우대 폭을 협의했습니다.') > 0 && p.det.indexOf('기록 발췌') > 0);
  assert.strictEqual(cnt(p.src, 'data-rid="' + CITE.id + '"'), 1);
  assert.strictEqual(cnt(p.src, 'data-rid="' + MIN.id + '"'), 1);
  assert.ok(p.src.indexOf('<button type="button" class="ar-chip') > 0);
  assert.strictEqual(cnt(h, '<h4'), 3);
  assert.ok(/<\/p><\/div>$/.test(h) && p.src.indexOf('ar-sent') < 0 && p.src.indexOf('ar-cnt') < 0, '출처가 마지막 문단');
});

test('3단: 같은 cite_id 가 여러 문장에 있어도 출처 칩은 한 번(cite_id 기준 중복 제거)', function () {
  const r = resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '가', cite_ids: ['c1'] }, { text: '나', cite_ids: ['c1', 'c1'] }, { text: '다', cite_ids: ['c1'] }] } });
  const p = s3parts(archive.answerHtml3(r, {}));
  assert.strictEqual(cnt(p.src, '<button type="button" class="ar-chip'), 1);
});

test('3단: AI 대기 줄은 요약 안(상세 앞), 3. 출처 뒤에는 없다', function () {
  const h = archive.answerHtml3(resp(), { aiPendingMs: 12400 });
  const p = s3parts(h);
  assert.ok(p.sum.indexOf('ar-aiw') > 0 && p.sum.indexOf('AI가 답을 쓰는 중… 12초') > 0);
  assert.ok(p.det.indexOf('ar-aiw') < 0 && p.src.indexOf('ar-aiw') < 0);
});

test('3단: AI 문장(aiAdd)이 도착하면 요약이 AI 문장+이름표, 출처는 발췌·AI 합집합, 없는 cite_id 는 버린다', function () {
  const add = { sentences: [{ text: 'AI 요약 문장입니다.', cite_ids: ['c1', 'c9'] }], model: 'm1', ai_estimate_inputs: false };
  const h = archive.answerHtml3(resp(), { aiAdd: add });
  const p = s3parts(h);
  assert.ok(p.sum.indexOf('AI 요약 문장입니다.') > 0 && p.sum.indexOf('>AI 요약<') > 0 && p.sum.indexOf('title="m1"') > 0);
  assert.ok(p.sum.indexOf('이 사실을 찾았습니다') < 0 && p.sum.indexOf('건을 찾았습니다') < 0, '규칙문은 AI 문장으로 교체된다');
  assert.ok(p.det.indexOf('금리 우대 폭을 협의했습니다.') > 0);
  assert.strictEqual(cnt(p.src, '<button type="button" class="ar-chip'), 2);
  assert.strictEqual(cnt(p.src, 'data-rid="' + CITE.id + '"'), 1);
  assert.strictEqual(cnt(p.src, 'data-rid="' + MIN.id + '"'), 1);
});

test('3단: 규칙 요약 — 기관·종류·건수·날짜 범위 한 줄, 둘째 줄은 건수 줄(최근 순 N건 (전체 M건)), 알림은 요약 맨 아래 작은 줄, 해석 줄은 상세 머리', function () {
  const r = resp({ intent: { browse: true }, counts: { records: 12, matched: 11, shown: 8 },
    answer: Object.assign({}, resp().answer, { interpretation: '교육청 이사회 기록으로 이해하고 찾았습니다.', notice: '서울특별시교육청은 진행 중인 제안이 있습니다.' }) });
  const line = archive.summaryRuleText(r);
  assert.ok(line.indexOf('서울특별시교육청') === 0 && line.indexOf('8건을 찾았습니다') > 0 && line.indexOf('(2026-11-03 ~ 2026-11-10)') > 0 && line.indexOf(archive.kindLabel('MEMO')) > 0, line);
  const p = s3parts(archive.answerHtml3(r, {}));
  assert.ok(p.sum.indexOf('최근 순 8건 (전체 11건)') > 0);
  assert.ok(p.sum.indexOf('ar-nts') > p.sum.indexOf('ar-cnt') && p.sum.indexOf('진행 중인 제안이 있습니다') > 0, '알림은 요약 맨 아래');
  assert.ok(p.det.indexOf('이해하고 찾았습니다') > 0 && p.sum.indexOf('이해하고 찾았습니다') < 0, '해석 줄은 상세 머리');
});

test('3단: 되물음·이력 없음·문장 0개(못 찾음)는 3단을 적용하지 않고 기존 출력 그대로', function () {
  const cl = { query_id: 'aq-c', answer: { mode: 'CLARIFY', message: '어느 기관인가요?' }, citations: [], counts: { records: 0, matched: 0 } };
  const nh = { query_id: 'aq-n', answer: { mode: 'NO_HISTORY', message: null }, citations: [] };
  const nf = resp({ answer: { mode: 'NOT_FOUND', sentences: [], message: null }, citations: [], counts: { records: 12, matched: 0 } });
  [cl, nh, nf].forEach(function (r) {
    const h = archive.answerHtml3(r, { openRid: '', noPick: false });
    assert.strictEqual(h, archive.answerHtml(r, '', false));
    assert.ok(h.indexOf('3. 출처') < 0 && h.indexOf('ar-s3') < 0);
  });
});

test('3단: 변경 이유 답은 기존 절(바뀐 이유·근거)을 유지하고 끝에 3. 출처 칩 문단만 덧붙인다', function () {
  const h = archive.answerHtml3(crResp(), {});
  const at = h.lastIndexOf('<h4 class="ar-s3h">3. 출처</h4>');
  assert.ok(h.indexOf('<h4 class="cr-h">바뀐 이유</h4>') >= 0 && h.indexOf('<h4 class="cr-h">근거</h4>') >= 0);
  assert.ok(at > h.indexOf('<h4 class="cr-h">근거</h4>') && h.indexOf('1. 요약 내용') < 0);
  const src = h.slice(at);
  assert.strictEqual(cnt(src, 'data-rid="' + CITE.id + '"'), 1);
  assert.strictEqual(cnt(src, 'data-rid="' + MIN.id + '"'), 1);
  assert.ok(src.indexOf('class="ar-chip') > 0 && /<\/p><\/div>$/.test(h));
});

test('3단: 문장·AI 문장·발췌의 < & 는 esc 를 거친다', function () {
  const r = resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '<script>x</script> & 가', cite_ids: ['c1'] }] } });
  const h = archive.answerHtml3(r, { aiAdd: { sentences: [{ text: '<img src=x onerror=1>', cite_ids: ['c1'] }], model: '<m>' } });
  assert.ok(h.indexOf('<script>') < 0 && h.indexOf('<img') < 0 && h.indexOf('title="<m>"') < 0);
  assert.ok(h.indexOf('&lt;script&gt;') > 0 && h.indexOf('&lt;img') > 0);
  const llm = resp({ answer: { mode: 'LLM', sentences: [{ text: 'AI <b>', cite_ids: ['c1'] }], model: 'm' }, citations: [Object.assign({}, CITE, { snippet: '<u>발췌</u>' })] });
  const h2 = archive.answerHtml3(llm, {});
  assert.ok(h2.indexOf('<u>') < 0 && h2.indexOf('&lt;u&gt;발췌') > 0 && h2.indexOf('AI <b>') < 0);
});

// ── 12-22 같은 회의록 출처 칩 합치기 ──
const MIN2 = Object.assign({}, MIN, { cite_id: 'c3', id: 'MINI~7~3', author: null, snippet: '결정: 금리 협의' });
const MIN8 = Object.assign({}, MIN, { cite_id: 'c4', id: 'MINU~8~1', date: '2026-12-09', snippet: '다른 회의' });
function minResp(cites, ids) {
  return resp({ answer: { mode: 'EXTRACT', sentences: [{ text: '가', cite_ids: ids }], message: null }, citations: cites });
}

test('출처 합치기: 같은 회의록(MINU~7~12·MINI~7~3)은 칩 1개, 글 이사회 회의록_기관명_날짜, 메모 칩은 따로', function () {
  const h = archive.answerHtml3(minResp([CITE, MIN, MIN2], ['c1', 'c2', 'c3']), {});
  const src = s3parts(h).src;
  assert.strictEqual(cnt(src, '<button type="button" class="ar-chip'), 2);
  assert.ok(src.indexOf('>' + archive.kindLabel('MINUTES') + '_서울특별시교육청_2026-11-10</button>') > 0);
  assert.ok(src.indexOf('data-grp="M7"') > 0 && src.indexOf('data-rid="MINU~7~12"') > 0 && src.indexOf('data-rid="MINI~7~3"') < 0);
  assert.strictEqual(cnt(src, 'data-rid="' + CITE.id + '"'), 1);
});

test('출처 합치기: 회의록이 둘이면 칩 2개, id 형식이 틀리면 cite 마다 1개, 기관 이름이 비면 이름 없이', function () {
  const src = s3parts(archive.answerHtml3(minResp([MIN, MIN8], ['c2', 'c4']), {})).src;
  assert.strictEqual(cnt(src, 'data-grp="M'), 2);
  const bad = Object.assign({}, MIN, { cite_id: 'c5', id: 'MINU~x' });
  const bad2 = Object.assign({}, MIN, { cite_id: 'c6', id: 'MINU~y' });
  const s2 = s3parts(archive.answerHtml3(minResp([bad, bad2], ['c5', 'c6']), {})).src;
  assert.strictEqual(cnt(s2, '<button type="button" class="ar-chip'), 2);
  assert.strictEqual(cnt(s2, 'data-grp='), 0);
  assert.strictEqual(archive.groupLabel({ institution_name: '', date: '2026-11-10' }), archive.kindLabel('MINUTES') + '_2026-11-10');
});

test('패널: group 이 있으면 같은 회의록 기록 N건 목록(data-act="grp"), 현재 기록 aria-current, 값은 esc, group 이 없으면 기존 출력', function () {
  const rec = Object.assign({}, REC, { kind: 'MINUTES', id: 'MINU~7~12', record: Object.assign({}, REC.record, { id: 'MINU~7~12' }) });
  const g2 = Object.assign({}, MIN2, { snippet: '<img src=x onerror=1>' });
  const h = archive.panelHtml(rec, [], [MIN, g2]);
  assert.strictEqual(cnt(h, 'data-act="grp"'), 2);
  assert.ok(h.indexOf('같은 회의록 기록 2건') > 0 && h.indexOf('aria-current="true"') > 0);
  assert.ok(h.indexOf('<img') < 0 && h.indexOf('&lt;img') > 0);
  assert.ok(h.indexOf('>' + archive.kindLabel('MINUTES') + '_서울특별시교육청_') > 0);
  assert.strictEqual(archive.panelHtml(rec, []), archive.panelHtml(rec, [], []));
  assert.ok(archive.panelHtml(rec, []).indexOf('data-act="grp"') < 0);
});

// ── 12-22 상세 내용 AI 주제별 정리 ──
const DET = [
  { text: '금리 인하를 요청했습니다.', cite_ids: ['c2'], ai_estimate: false, topic: '금리 본안', who: '간사' },
  { text: '출연금 규모를 <b>우려</b>했습니다.', cite_ids: ['c3'], ai_estimate: true, topic: '', who: '' },
  { text: '추가 협의가 필요합니다.', cite_ids: ['c2'], ai_estimate: false, topic: '금리 본안', who: '이사 1' }
];

test('상세 AI 정리: 주제 소제목·발언자 굵게·그 밖의 내용(맨 끝), 발췌는 접어 두고, 상세에 칩 없음, 출처에 details cite 포함', function () {
  const add = { sentences: [{ text: 'AI 요약 문장입니다.', cite_ids: ['c1'] }], model: 'm1', details: DET };
  const h = archive.answerHtml3(minResp([CITE, MIN, MIN8], ['c1']), { aiAdd: add });
  const p = s3parts(h);
  assert.ok(p.det.indexOf('<h5 class="ar-dth">금리 본안</h5>') > 0 && cnt(p.det, 'class="ar-dth"') === 2);
  assert.ok(p.det.indexOf('<b class="ar-who">간사</b>') > 0 && p.det.indexOf('<b class="ar-who">이사 1</b>') > 0);
  assert.ok(p.det.indexOf('그 밖의 내용') > p.det.indexOf('금리 본안'), '주제 없음은 맨 끝');
  assert.ok(p.det.indexOf('<details class="ar-raw"><summary>기록 발췌 보기</summary>') > 0 && p.det.indexOf('</details>') > p.det.indexOf('기록 발췌 보기') + 20, '접은 안에 기존 본문');
  assert.ok(p.det.indexOf('AI 정리') > 0);
  assert.ok(p.det.indexOf('<b>우려') < 0 && p.det.indexOf('&lt;b&gt;우려') > 0, 'esc');
  assert.ok(p.det.indexOf('data-rid') < 0 && p.det.indexOf('<button') < 0);
  assert.ok(p.src.indexOf('data-grp="M7"') > 0, 'details 의 c2 가 출처에 들어온다');
  assert.strictEqual(archive.detailHtml(null), '');
});

test('상세 AI 정리: details 없이 detailWaitMs 만 있으면 대기 줄은 상세 안(요약에는 없음), details 가 없으면 기존 발췌 그대로', function () {
  const add = { sentences: [{ text: 'AI 요약 문장입니다.', cite_ids: ['c1'] }], model: 'm1' };
  const p = s3parts(archive.answerHtml3(resp(), { aiAdd: add, detailWaitMs: 12400 }));
  assert.ok(p.det.indexOf('ar-aiw') > 0 && p.det.indexOf('AI가 답을 쓰는 중… 12초') > 0 && p.sum.indexOf('ar-aiw') < 0);
  const q = s3parts(archive.answerHtml3(resp(), { aiAdd: add }));
  assert.ok(q.det.indexOf('ar-raw') < 0 && q.det.indexOf('ar-aiw') < 0 && q.det.indexOf('금리 우대 폭을 협의했습니다.') > 0);
});

test('연결 소스: startAi 는 detail_status PENDING 이면 again() 으로 폴링을 잇고, 칩 클릭은 data-grp 를 쓴다', function () {
  assert.ok(/d\.detail_status === 'PENDING'[\s\S]{0,300}again\(\); return;\s*\}\s*stopAi\(\);/.test(SRC), 'PENDING 분기(again) 뒤에 stopAi');
  const bi = SRC.indexOf("d.status === 'DONE' && d.ai && Array.isArray(d.ai.sentences)");
  const pi = SRC.indexOf("d.detail_status === 'PENDING'", bi);
  assert.ok(bi > 0 && pi > bi && SRC.slice(bi, pi).indexOf('stopAi()') < 0, 'PENDING 확인 전에는 stopAi 를 부르지 않는다');
  assert.ok(SRC.indexOf("chip.getAttribute('data-grp')") > 0 && SRC.indexOf("a === 'grp'") > 0);
  assert.ok(/\.ar-chip\[data-grp\]/.test(HTML) && /\.ar-dth/.test(HTML) && /\.ar-gi\b/.test(HTML));
});

// ── 12-22 발췌 먼저, AI 문장 나중(폴링) ──
const sleep = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };
async function waitFor(cond, ms) {
  const end = Date.now() + (ms || 2000);
  while (Date.now() < end) { if (cond()) return; await sleep(10); }
  assert.fail('waitFor 시간 초과(' + (ms || 2000) + 'ms): ' + String(cond));
}
const AIP = '/archive/answers/aq-1/ai';
const GETAI = 'GET ' + AIP;
function pendResp(o) {
  return ansR(Object.assign({ citations: [{ cite_id: 'c1', id: 'R1', kind: 'MEMO', date: '2026-01-02', author: '김' }],
    answer: { mode: 'EXTRACT', sentences: [{ text: '발췌 문장', cite_ids: ['c1'] }], interpretation: null, notice: null, fallback_cd: null, ai_pending: true, ai_poll: AIP } }, o || {}));
}
function aiGets(s) { return s.calls.filter(function (c) { return c.method === 'GET' && c.url === AIP; }).length; }

test('AI 폴링 순수부: 대기 글(10초 전 초 없음, 이후 n초)·aiAddHtml 은 이름표+문장+칩, 서버 글 esc, 빈 문장이면 빈 글', function () {
  assert.strictEqual(archive.aiWaitText(0), 'AI가 답을 쓰는 중…');
  assert.strictEqual(archive.aiWaitText(9999), 'AI가 답을 쓰는 중…');
  assert.strictEqual(archive.aiWaitText(12400), 'AI가 답을 쓰는 중… 12초');
  assert.match(archive.aiPendingHtml(0), /^<p class="ar-aiw" aria-busy="true">AI가 답을 쓰는 중…<\/p>$/);
  assert.strictEqual(archive.AI_POLL_MS, 2000);
  assert.strictEqual(archive.AI_POLL_MAX_MS, 130000);
  const r = pendResp();
  const h = archive.aiAddHtml(r, { sentences: [{ text: '<b>요약</b>', cite_ids: ['c1'], ai_estimate: false }], model: 'm1' }, '');
  assert.ok(h.indexOf('>AI 요약<') > 0 && h.indexOf('title="m1"') > 0);
  assert.ok(h.indexOf('&lt;b&gt;요약&lt;/b&gt;') > 0 && h.indexOf('<b>요약') < 0);
  assert.ok(h.indexOf('data-rid="R1"') > 0, 'cite_ids 는 첫 응답 citations 의 칩과 같다');
  assert.ok(h.indexOf('ar-cnt') < 0 && h.indexOf('기록 발췌') < 0);
  assert.strictEqual(archive.aiAddHtml(r, { sentences: [] }, ''), '');
  assert.strictEqual(archive.aiAddHtml(r, null, ''), '');
});

test('AI 폴링 DONE: 발췌를 먼저 그리고 대기 줄이 보이다가, DONE 이면 [AI 요약]이 발췌 위에 붙고 대기 줄이 사라진다', async function () {
  let k = 0;
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; },
    [GETAI]: function () { k += 1; return k < 3 ? { status: 200, data: { status: 'PENDING', elapsed_ms: 100, fallback_cd: null, ai: null } }
      : { status: 200, data: { status: 'DONE', elapsed_ms: 900, fallback_cd: null, ai: { sentences: [{ text: 'AI 문장입니다.', cite_ids: ['c1'], ai_estimate: false }], model: 'm1', ai_estimate_inputs: false } } }; } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '기준금리 확정');
  let log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('발췌 문장') >= 0 && log.indexOf('기록 발췌') >= 0, '발췌 답이 먼저');
  assert.ok(log.indexOf('<p class="ar-aiw" aria-busy="true">AI가 답을 쓰는 중…</p>') > log.indexOf('1. 요약 내용') && log.indexOf('ar-aiw') < log.indexOf('3. 출처'), '3단: 대기 줄은 요약 안, 출처 앞');
  assert.ok(log.indexOf('AI 요약') < 0);
  await waitFor(function () { return s.els['ar-log'].innerHTML.indexOf('AI 문장입니다.') >= 0; });
  await sleep(50);
  log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('AI 문장입니다.') >= 0 && log.indexOf('>AI 요약<') >= 0);
  assert.ok(log.indexOf('AI 문장입니다.') < log.indexOf('발췌 문장'), 'AI 문장이 발췌 위');
  assert.ok(log.indexOf('ar-aiw') < 0, '대기 줄은 내려간다');
  assert.strictEqual(aiGets(s), 3, 'DONE 에서 폴링이 멈춘다');
  assert.strictEqual(s.els['ar-live'].textContent, archive.AI_DONE_LIVE);
  s.ar.unmount();
});

test('AI 폴링 요약 DONE + 상세 PENDING: 요약 먼저 보이고 대기 줄·폴링이 이어지다가, 두 번째 응답에서 상세가 오고 대기 줄이 내려간다', async function () {
  let k = 0;
  const sumAi = { sentences: [{ text: 'AI 요약 문장입니다.', cite_ids: ['c1'], ai_estimate: false }], model: 'm1', ai_estimate_inputs: false };
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; },
    [GETAI]: function () { k += 1; return k < 2 ? { status: 200, data: { status: 'DONE', detail_status: 'PENDING', elapsed_ms: 100, fallback_cd: null, ai: sumAi } }
      : { status: 200, data: { status: 'DONE', detail_status: 'DONE', elapsed_ms: 900, fallback_cd: null, ai: Object.assign({}, sumAi, { details: DET }) } }; } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '기준금리 확정');
  await waitFor(function () { return s.els['ar-log'].innerHTML.indexOf('AI 요약 문장입니다.') >= 0; });
  const mid = s.els['ar-log'].innerHTML;
  if (k < 2) assert.ok(mid.indexOf('ar-aiw') >= 0, '상세를 기다리는 동안 대기 줄 유지');
  await waitFor(function () { return s.els['ar-log'].innerHTML.indexOf('금리 인하를 요청했습니다.') >= 0; });
  await sleep(50);
  const log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('ar-aiw') < 0, '상세가 오면 대기 줄이 내려간다');
  assert.strictEqual(aiGets(s), 2, '두 번째 응답에서 폴링이 멈춘다(첫 응답에서 끊기지 않음)');
  s.ar.unmount();
});

test('AI 폴링 FAILED: 기존 AI 상태 띠(fallback_cd)를 보이고 발췌만 남는다, 대기 줄은 내려간다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; },
    [GETAI]: { status: 200, data: { status: 'FAILED', elapsed_ms: 60000, fallback_cd: 'LLM_TIMEOUT', ai: null } } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '기준금리 확정');
  assert.strictEqual(s.els['ar-aiband'].hidden, true, '대기 중에는 띠 없음');
  await waitFor(function () { return s.els['ar-aiband'].hidden === false; });
  await sleep(50);
  const log = s.els['ar-log'].innerHTML;
  assert.strictEqual(s.els['ar-aiband'].hidden, false);
  assert.ok(log.indexOf('발췌 문장') >= 0 && log.indexOf('ar-aiw') < 0 && log.indexOf('AI 요약') < 0);
  assert.strictEqual(aiGets(s), 1);
  s.ar.unmount();
});

test('AI 폴링 404: 조용히 표시만 내린다 — 오류 줄·띠 없음, 발췌는 그대로, 더 부르지 않는다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; }, [GETAI]: { status: 404, data: null } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '기준금리 확정');
  await waitFor(function () { return aiGets(s) >= 1 && s.els['ar-log'].innerHTML.indexOf('ar-aiw') < 0; });
  await sleep(50);
  const log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('발췌 문장') >= 0 && log.indexOf('ar-aiw') < 0 && log.indexOf('AI 요약') < 0);
  assert.strictEqual(s.els['ar-aiband'].hidden, true);
  assert.strictEqual(s.els['ar-formmsg'].hidden, true);
  assert.strictEqual(s.els['ch-msg'].textContent, '');
  assert.strictEqual(aiGets(s), 1);
  s.ar.unmount();
});

test('AI 폴링 중 [새 대화] 뒤 새 질문: 이전 폴링은 멈추고 이전 답에 AI 문장이 붙지 않는다', async function () {
  let n = 0;
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { n += 1; return { status: 200, data: n === 1 ? pendResp() : ansR({ query_id: 'aq-2' }) }; },
    [GETAI]: { status: 200, data: { status: 'PENDING', elapsed_ms: 1, fallback_cd: null, ai: null } } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '첫 질문');
  await waitFor(function () { return aiGets(s) >= 2; });
  assert.ok(aiGets(s) >= 2, '첫 답은 폴링 중');
  clickNew(s);   // 폴링 중에는 바로 새 질문을 못 보낸다 — [새 대화]가 폴링을 끊는다
  await flush();
  await sendQ(s, '둘째 질문');
  const after = aiGets(s);
  s.env.routes[GETAI] = { status: 200, data: { status: 'DONE', elapsed_ms: 9, fallback_cd: null, ai: { sentences: [{ text: '늦은 AI', cite_ids: ['c1'] }], model: 'm' } } };
  await sleep(60);
  assert.strictEqual(aiGets(s), after, '새 질문 뒤 폴링이 더 나가지 않는다');
  const log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('늦은 AI') < 0 && log.indexOf('ar-aiw') < 0 && log.indexOf('AI 요약') < 0);
  s.ar.unmount();
});

test('AI 폴링 한도: AI_POLL_MAX_MS 가 지나면 조용히 멈춘다(기본 130초)', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; },
    [GETAI]: { status: 200, data: { status: 'PENDING', elapsed_ms: 1, fallback_cd: null, ai: null } } });
  s.ar.AI_POLL_MS = 5; s.ar.AI_POLL_MAX_MS = 100;
  s.ar.mount(); await flush();
  await sendQ(s, '기준금리 확정');
  await waitFor(function () { return aiGets(s) >= 1 && s.els['ar-log'].innerHTML.indexOf('ar-aiw') < 0; });
  await sleep(50);
  const n = aiGets(s);
  assert.ok(n >= 1 && n <= 40, '한도 안에서만 부른다: ' + n);
  await sleep(50);
  assert.strictEqual(aiGets(s), n, '한도 뒤에는 더 부르지 않는다');
  const log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('발췌 문장') >= 0 && log.indexOf('ar-aiw') < 0);
  assert.strictEqual(s.els['ar-aiband'].hidden, true);
  s.ar.unmount();
});

test('AI 폴링 중 화면 이동(unmount)·ai_pending 아님: 폴링을 시작하지 않거나 멈춘다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; },
    [GETAI]: { status: 200, data: { status: 'PENDING', elapsed_ms: 1, fallback_cd: null, ai: null } } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '기준금리 확정');
  await waitFor(function () { return aiGets(s) >= 2; });
  s.ar.unmount();
  const n = aiGets(s);
  await sleep(40);
  assert.strictEqual(aiGets(s), n, 'unmount 뒤 폴링 없음');
  s.ar.mount(); await flush();
  assert.ok(s.els['ar-log'].innerHTML.indexOf('ar-aiw') < 0, '돌아와도 멈춘 대기 줄이 남지 않는다');
  const s2 = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: ansR() }; } });
  s2.ar.mount(); await flush();
  await sendQ(s2, '질문');
  assert.strictEqual(s2.calls.filter(function (c) { return c.url.indexOf('/answers/') >= 0; }).length, 0, 'ai_pending 이 없으면 폴링 없음');
  s.ar.unmount(); s2.ar.unmount();
});

// ── AI 가 쓰는 동안 새 질문 잠금(12-22, planner QA P2-1 ⓐ) ──
const PEND = { status: 200, data: { status: 'PENDING', elapsed_ms: 1, fallback_cd: null, ai: null } };
function lockScreen(getAi) {
  return loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; }, [GETAI]: getAi });
}
// 풀린 뒤 보낼 수 있는지: 입력 → 보내기 단추 켜짐 → 제출하면 POST 가 하나 더 나간다.
function typeIn(s, text) {
  s.els['ar-input'].value = text;
  s.appHandlers.input({ target: { id: 'ar-input' } });   // 입력 이벤트 → syncSend
}
async function assertCanSendAgain(s, label) {
  typeIn(s, '다음 질문');
  assert.strictEqual(s.els['ar-send'].disabled, false, label + ': 보내기 단추 활성');
  const before = posts(s).length;
  await sendQ(s, '다음 질문');
  assert.strictEqual(posts(s).length, before + 1, label + ': 다시 보낼 수 있다');
}

test('AI 쓰는 중 잠금: 폴링 중에는 ask(제출)가 fetch 를 내지 않고 보내기 단추가 꺼진다', async function () {
  const s = lockScreen(PEND);
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '첫 질문');
  await waitFor(function () { return aiGets(s) >= 1; });
  assert.ok(s.els['ar-log'].innerHTML.indexOf('ar-aiw') >= 0, '대기 줄이 떠 있다');
  typeIn(s, '둘째 질문');
  assert.strictEqual(s.els['ar-send'].disabled, true, '글이 있어도 보내기 단추 비활성');
  const n = posts(s).length, g = s.calls.length;
  s.handlers.submit({ preventDefault: function () {} });
  await flush(); await flush();
  assert.strictEqual(posts(s).length, n, 'POST 없음');
  assert.strictEqual(s.els['ar-input'].value, '둘째 질문', '쓰던 글은 그대로');
  assert.ok(s.calls.slice(g).every(function (c) { return c.method === 'GET' && c.url === AIP; }), '폴링 말고는 fetch 없음');
  s.ar.unmount();
});

test('AI 쓰는 중 잠금 해제: DONE 뒤에는 다시 보낼 수 있다(보내기 단추도 켜진다)', async function () {
  let k = 0;
  const s = lockScreen(function () { k += 1; return k < 2 ? PEND : { status: 200, data: { status: 'DONE', elapsed_ms: 9, fallback_cd: null,
    ai: { sentences: [{ text: 'AI 문장입니다.', cite_ids: ['c1'], ai_estimate: false }], model: 'm1', ai_estimate_inputs: false } } }; });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '첫 질문');
  assert.strictEqual(s.els['ar-send'].disabled, true);
  await waitFor(function () { return s.els['ar-log'].innerHTML.indexOf('AI 문장입니다.') >= 0; });
  await assertCanSendAgain(s, 'DONE');
  s.ar.unmount();
});

test('AI 쓰는 중 잠금 해제: FAILED 뒤에도 풀린다', async function () {
  const s = lockScreen({ status: 200, data: { status: 'FAILED', elapsed_ms: 60000, fallback_cd: 'LLM_TIMEOUT', ai: null } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '첫 질문');
  await waitFor(function () { return s.els['ar-aiband'].hidden === false; });
  await assertCanSendAgain(s, 'FAILED');
  s.ar.unmount();
});

test('AI 쓰는 중 잠금 해제: 폴링 한도를 넘겨도 풀린다', async function () {
  const s = lockScreen(PEND);
  s.ar.AI_POLL_MS = 5; s.ar.AI_POLL_MAX_MS = 100;
  s.ar.mount(); await flush();
  await sendQ(s, '첫 질문');
  assert.strictEqual(s.els['ar-send'].disabled, true);
  await waitFor(function () { return aiGets(s) >= 1 && s.els['ar-log'].innerHTML.indexOf('ar-aiw') < 0; });
  await assertCanSendAgain(s, '한도');
  s.ar.unmount();
});

test('AI 쓰는 중 잠금 해제: 404 뒤에도 풀린다', async function () {
  const s = lockScreen({ status: 404, data: null });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '첫 질문');
  await waitFor(function () { return aiGets(s) >= 1 && s.els['ar-log'].innerHTML.indexOf('ar-aiw') < 0; });
  await assertCanSendAgain(s, '404');
  s.ar.unmount();
});

test('AI 쓰는 중 잠금: [새 대화]는 폴링을 끊고 잠금을 풀어 첫 질문을 보낼 수 있다', async function () {
  const s = lockScreen(PEND);
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '첫 질문');
  await waitFor(function () { return aiGets(s) >= 1; });
  assert.strictEqual(s.els['ar-send'].disabled, true);
  clickNew(s);
  await flush();
  const n = aiGets(s);
  await sleep(30);
  assert.strictEqual(aiGets(s), n, '폴링이 끊겼다');
  await assertCanSendAgain(s, '새 대화');
  s.ar.unmount();
});

// ── 변경 이유 답 폴링(12-22): SUMMARY 줄 치환 ──
function crPend() {
  const b = crResp({ query_id: 'aq-1' });
  b.answer = Object.assign({}, b.answer, { ai_pending: true, ai_poll: AIP, fallback_cd: null });
  b.intent = { source: {} };
  return b;
}
const SUM_TXT = '가산금리는 0.13%p에서 협의 끝에 0.12%p로 바뀌었습니다.';

test('변경 이유 폴링 순수부: crMarkSummary 는 첫 SUMMARY 줄만 덮고 원본은 그대로, 변경 이유가 아니면 null', function () {
  const r = crResp();
  const m = archive.crMarkSummary(r, { text: '새', ai_generated: true });
  assert.strictEqual(m.answer.sections[0].lines[0].text, '새');
  assert.strictEqual(m.answer.sections[0].lines[1].text, r.answer.sections[0].lines[1].text, '인용 줄은 그대로');
  assert.ok(r.answer.sections[0].lines[0].text.indexOf('0.13%p에서 0.12%p') >= 0, '원본 불변');
  assert.strictEqual(archive.crMarkSummary(ansR(), { text: 'x' }), null);
  assert.ok(archive.answerHtml(m).indexOf('>AI 요약<') > 0);
});

test('변경 이유 폴링 대기: 대기 줄이 SUMMARY 줄 바로 아래(표 위)에 있고 답 끝에는 없다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: crPend() }; },
    [GETAI]: { status: 200, data: { status: 'PENDING', elapsed_ms: 1, fallback_cd: null, ai: null } } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '가산금리 왜 바뀌었어');
  const log = s.els['ar-log'].innerHTML;
  const w = log.indexOf('<p class="ar-aiw" aria-busy="true">');
  assert.ok(w > log.indexOf('class="cr-sum"') && w < log.indexOf('<h4 class="cr-h">근거</h4>'), 'SUMMARY 줄과 근거 절 사이');
  assert.strictEqual((log.match(/ar-aiw/g) || []).length, 1);
  assert.ok(log.indexOf('>AI 요약<') < 0, '대기 중 줄은 서버 문장, AI 표시 없음');
  s.ar.unmount();
});

test('변경 이유 폴링 DONE SUMMARY: 첫 SUMMARY 줄을 AI 문장·칩으로 바꾸고 AI 표시(모델명·AI 추정)를 켠다, 답 위에 덧붙이지 않는다', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: crPend() }; },
    [GETAI]: { status: 200, data: { status: 'DONE', elapsed_ms: 900, fallback_cd: null,
      ai: { kind: 'SUMMARY', summary: { text: SUM_TXT, cite_ids: ['c2'], ai_estimate: true }, sentences: [{ text: SUM_TXT, cite_ids: ['c2'], ai_estimate: true }], model: 'm1', ai_estimate_inputs: false } } } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '가산금리 왜 바뀌었어');
  await waitFor(function () { return s.els['ar-log'].innerHTML.indexOf(SUM_TXT) >= 0; });
  const log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('0.13%p에서 0.12%p로 바뀌었습니다.') < 0, '서버 요약 문장은 사라진다');
  assert.strictEqual((log.match(new RegExp(SUM_TXT.replace(/[.%]/g, '\\$&'), 'g')) || []).length, 1, '한 번만(덧붙이지 않음)');
  assert.ok(log.indexOf('class="ar-ai"') < 0, 'aiAddHtml 블록 없음');
  assert.ok(/<p class="cr-sum"><span class="tg tg-mode"[^>]*title="m1"[^>]*>AI 요약<\/span>/.test(log), '모델명 title');
  assert.ok(log.indexOf('tg-ai') > 0, 'AI 추정 태그');
  assert.ok(log.indexOf('ar-aiw') < 0 && log.indexOf('<h4 class="cr-h">근거</h4>') > 0, '대기 줄은 내려가고 표는 그대로');
  assert.strictEqual(s.els['ar-live'].textContent, archive.AI_DONE_LIVE);
  assert.strictEqual(aiGets(s), 1);
  s.ar.unmount();
});

test('변경 이유 폴링 FAILED: 서버 요약 그대로 + 기존 띠, AI 표시·대기 줄 없음', async function () {
  const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: crPend() }; },
    [GETAI]: { status: 200, data: { status: 'FAILED', elapsed_ms: 60000, fallback_cd: 'UNGROUNDED', ai: null } } });
  s.ar.AI_POLL_MS = 5;
  s.ar.mount(); await flush();
  await sendQ(s, '가산금리 왜 바뀌었어');
  await waitFor(function () { return s.els['ar-aiband'].hidden === false; });
  const log = s.els['ar-log'].innerHTML;
  assert.ok(log.indexOf('0.13%p에서 0.12%p로 바뀌었습니다.') >= 0);
  assert.ok(log.indexOf('ar-aiw') < 0 && log.indexOf('>AI 요약<') < 0);
  s.ar.unmount();
});

test('일반 답 kind=SENTENCES(또는 kind 없음)는 지금처럼 aiAddHtml 로 답 위에 붙는다', async function () {
  const done = function (kind) {
    const ai = { sentences: [{ text: 'AI 문장입니다.', cite_ids: ['c1'], ai_estimate: false }], model: 'm1', ai_estimate_inputs: false };
    if (kind) ai.kind = kind;
    return { status: 200, data: { status: 'DONE', elapsed_ms: 900, fallback_cd: null, ai: ai } };
  };
  for (const kind of ['SENTENCES', '']) {
    const s = loadScreen({ [Q]: HIST_OK, [P]: PRE_OK, [POSTK]: function () { return { status: 200, data: pendResp() }; }, [GETAI]: done(kind) });
    s.ar.AI_POLL_MS = 5;
    s.ar.mount(); await flush();
    await sendQ(s, '기준금리 확정');
    await waitFor(function () { return s.els['ar-log'].innerHTML.indexOf('AI 문장입니다.') >= 0; });
    const log = s.els['ar-log'].innerHTML;
    assert.ok(log.indexOf('1. 요약 내용') >= 0 && log.indexOf('1. 요약 내용') < log.indexOf('AI 문장입니다.') && log.indexOf('AI 문장입니다.') < log.indexOf('2. 상세 내용') &&
      log.indexOf('2. 상세 내용') < log.indexOf('발췌 문장'), '[' + kind + '] 일반 답은 3단 — AI 문장이 요약에, 발췌는 상세에');
    s.ar.unmount();
  }
});
