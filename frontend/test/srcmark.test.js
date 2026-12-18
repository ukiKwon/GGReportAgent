const test = require('node:test'); const assert = require('node:assert');
const sm = require('../js/srcmark.js');
test('textHtml: 새·옛 표시 → 두 태그, 나머지 esc', function () {
  assert.strictEqual(sm.textHtml('2026 회차 [검색 추정] 국민은행 수성(기사 2026-11-04)'),
    '2026 회차 <span class="tg tg-news">뉴스 검색</span> 국민은행 수성(기사 2026-11-04)');
  assert.ok(sm.textHtml('[AI 추정·뉴스 기사] 약정 2027~2030').startsWith('<span class="tg tg-ai">AI 추정</span>'));
  assert.ok(sm.textHtml('[뉴스 검색] a').indexOf('tg-news') > 0 && sm.textHtml('[뉴스 기사] a').indexOf('tg-news') > 0);
  assert.ok(sm.textHtml('<b>x</b> [AI 추정]').indexOf('<b>') < 0);
});
test('textHtml: 태그 있는 글의 주소만 복사 단추, 끝 구두점 제외, 태그 없는 글은 그대로', function () {
  const h = sm.textHtml('[뉴스 기사] 현 약정 — 아시아투데이 https://www.asiatoday.co.kr/kn/view.php?key=1&a=2. 차기 없음');
  assert.ok(h.indexOf('data-copy-url="https://www.asiatoday.co.kr/kn/view.php?key=1&amp;a=2"') > 0);
  assert.ok(h.indexOf('title="https://www.asiatoday.co.kr/kn/view.php?key=1&amp;a=2"') > 0);
  assert.ok(h.indexOf('>asiatoday.co.kr</button>. 차기 없음') > 0);
  assert.ok(sm.textHtml('공고 https://a.kr/x').indexOf('<button') < 0);
  assert.ok(sm.textHtml('[뉴스 검색] https://a.kr/x', { copy: false }).indexOf('<button') < 0);
  assert.ok(sm.textHtml('[뉴스 검색] https://a.kr/"onmouseover="x').indexOf('"onmouseover="') < 0);
  assert.ok(sm.textHtml('[뉴스 검색] javascript:alert(1)').indexOf('<button') < 0);
});
test('textHtml: 괄호로 감싼 주소는 끝 ")"를 글자로 남기고, 주소 안 "(" 짝 ")"는 주소에 둔다', function () {
  const h = sm.textHtml('[뉴스 검색] (https://a.kr/x)');
  assert.ok(h.indexOf('data-copy-url="https://a.kr/x"') > 0);
  assert.ok(h.endsWith('</button>)'));
  const w = sm.textHtml('[뉴스 검색] https://a.kr/w(1)');
  assert.ok(w.indexOf('data-copy-url="https://a.kr/w(1)"') > 0);
});
test('copyText: 보안 컨텍스트 writeText → 거절·비보안 execCommand → 둘 다 실패 ok:false', async function () {
  let wrote = null; const nav = { clipboard: { writeText: function (t) { wrote = t; return Promise.resolve(); } } };
  const doc = function (ok) { return { body: { appendChild: function () {}, removeChild: function () {} },
    createElement: function () { return { setAttribute: function () {}, style: {}, select: function () {} }; }, execCommand: function () { return ok; } }; };
  assert.deepStrictEqual(await sm.copyText('U', { navigator: nav, document: doc(true), isSecureContext: true }), { ok: true, via: 'clipboard' });
  assert.strictEqual(wrote, 'U'); wrote = null;
  assert.deepStrictEqual(await sm.copyText('U', { navigator: nav, document: doc(true), isSecureContext: false }), { ok: true, via: 'exec' });
  assert.strictEqual(wrote, null);
  const bad = { clipboard: { writeText: function () { return Promise.reject(new Error('x')); } } };
  assert.strictEqual((await sm.copyText('U', { navigator: bad, document: doc(true), isSecureContext: true })).via, 'exec');
  assert.strictEqual((await sm.copyText('U', { navigator: bad, document: doc(false), isSecureContext: true })).ok, false);
  assert.strictEqual((await sm.copyText('U', {})).ok, false);
});
test('onCopyClick: 성공이면 단추 글이 복사됨으로 1500ms, 단추 밖 클릭은 무시', async function () {
  const attrs = { 'data-copy-url': 'https://a.kr/x' }, cls = new Set(); let timer = null, inserted = null;
  const b = { textContent: 'a.kr', getAttribute: function (k) { return attrs[k] || null; }, setAttribute: function (k, v) { attrs[k] = v; }, removeAttribute: function (k) { delete attrs[k]; },
    classList: { add: function (c) { cls.add(c); }, remove: function (c) { cls.delete(c); } }, parentNode: { insertBefore: function (n) { inserted = n; } }, nextSibling: null };
  const ev = { target: { closest: function () { return b; } }, preventDefault: function () {} };
  const live = { textContent: '' };
  const env = { navigator: { clipboard: { writeText: function () { return Promise.resolve(); } } }, isSecureContext: true, setTimeout: function (f, ms) { timer = { f: f, ms: ms }; },
    document: { body: {}, getElementById: function () { return live; } } };
  assert.strictEqual(sm.onCopyClick(ev, env), true); await new Promise(function (r) { setImmediate(r); });
  assert.strictEqual(b.textContent, '복사됨'); assert.ok(cls.has('is-copied')); assert.strictEqual(timer.ms, 1500);
  timer.f(); assert.strictEqual(b.textContent, 'a.kr'); assert.ok(!cls.has('is-copied'));
  assert.strictEqual(sm.onCopyClick({ target: { closest: function () { return null; } }, preventDefault: function () {} }, env), false);
  assert.strictEqual(inserted, null);
});
