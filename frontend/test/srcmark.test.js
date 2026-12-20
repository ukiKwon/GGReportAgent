const test = require('node:test'); const assert = require('node:assert');
const sm = require('../js/srcmark.js');
test('textHtml: 새·옛 표시 → 모두 [AI 추정] 하나(12-20), 나머지 esc', function () {
  assert.strictEqual(sm.textHtml('2026 회차 [검색 추정] 국민은행 수성(기사 2026-11-04)'),
    '2026 회차 <span class="tg tg-ai">AI 추정</span> 국민은행 수성(기사 2026-11-04)');
  assert.ok(sm.textHtml('[AI 추정·뉴스 기사] 약정 2027~2030').startsWith('<span class="tg tg-ai">AI 추정</span>'));
  ['뉴스 검색', '뉴스 기사', '검색 추정', 'AI 추정·뉴스 기사', 'AI 추측', 'AI 추정'].forEach(function (t) {
    const h = sm.textHtml('[' + t + '] a');
    assert.strictEqual(h, '<span class="tg tg-ai">AI 추정</span> a', t);
    assert.ok(h.indexOf('tg-news') < 0);
  });
  assert.strictEqual(sm.TAGS.news, undefined);
  assert.ok(sm.tagHtml('news').indexOf('tg-ai') > 0);
  assert.ok(sm.textHtml('<b>x</b> [AI 추정]').indexOf('<b>') < 0);
});
test('textHtml: 칩이 바로 이어지면 하나만, 사이에 글이 있으면 각각', function () {
  assert.strictEqual(sm.textHtml('[뉴스 검색] [AI 추정] 국민은행'), '<span class="tg tg-ai">AI 추정</span> 국민은행');
  assert.strictEqual(sm.textHtml('[뉴스 검색][AI 추정·뉴스 기사] x'), '<span class="tg tg-ai">AI 추정</span> x');
  assert.strictEqual((sm.textHtml('[뉴스 검색] 수성 · [AI 추정] 약정').match(/class="tg tg-ai"/g) || []).length, 2);
});
test('plainText: 옛 토큰 → [AI 추정], 바로 이어진 것은 하나로, 글 사이의 것은 각각', function () {
  assert.strictEqual(sm.plainText('[뉴스 검색] 국민은행 수성'), '[AI 추정] 국민은행 수성');
  assert.strictEqual(sm.plainText('[AI 추정] · [뉴스 검색] 근거'), '[AI 추정] 근거');
  assert.strictEqual(sm.plainText('[검색 추정] 가 [뉴스 기사] 나'), '[AI 추정] 가 [AI 추정] 나');
  assert.strictEqual(sm.plainText(null), '');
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
function mkBtn(attrs, cls, onInsert) {
  return { textContent: 'a.kr', getAttribute: function (k) { return attrs[k] || null; }, setAttribute: function (k, v) { attrs[k] = v; }, removeAttribute: function (k) { delete attrs[k]; },
    classList: { add: function (c) { cls.add(c); }, remove: function (c) { cls.delete(c); } }, parentNode: { insertBefore: function (n) { onInsert(n); } }, nextSibling: null, focus: function () {} };
}
test('onCopyClick: 성공이면 toast(role=status 영역)에 알림 3000ms, 단추 글은 그대로, 단추 밖 클릭은 무시', async function () {
  const attrs = { 'data-copy-url': 'https://a.kr/x' }, cls = new Set(); let timer = null, inserted = null;
  const b = mkBtn(attrs, cls, function (n) { inserted = n; });
  const ev = { target: { closest: function () { return b; } }, preventDefault: function () {} };
  const toast = { textContent: '', className: 'src-toast' };
  const env = { navigator: { clipboard: { writeText: function () { return Promise.resolve(); } } }, isSecureContext: true, setTimeout: function (f, ms) { timer = { f: f, ms: ms }; },
    document: { body: {}, getElementById: function () { return toast; } } };
  assert.strictEqual(sm.onCopyClick(ev, env), true); await new Promise(function (r) { setImmediate(r); });
  assert.strictEqual(toast.textContent, '주소를 복사했습니다. 인터넷 PC 주소창에 붙여 넣으세요'); assert.ok(/\bis-on\b/.test(toast.className));
  assert.strictEqual(b.textContent, 'a.kr'); assert.ok(cls.has('is-copied')); assert.strictEqual(timer.ms, 3000);
  timer.f(); assert.strictEqual(toast.textContent, ''); assert.ok(!/\bis-on\b/.test(toast.className)); assert.ok(!cls.has('is-copied'));
  assert.strictEqual(sm.onCopyClick({ target: { closest: function () { return null; } }, preventDefault: function () {} }, env), false);
  assert.strictEqual(inserted, null);
});
test('onCopyClick: 복사가 막히면 toast로 안내하고 선택 입력칸 폴백은 유지', async function () {
  const attrs = { 'data-copy-url': 'https://a.kr/x' }, cls = new Set(); let timer = null, inserted = null;
  const b = mkBtn(attrs, cls, function (n) { inserted = n; });
  const ev = { target: { closest: function () { return b; } }, preventDefault: function () {} };
  const toast = { textContent: '', className: 'src-toast' };
  const inp = { setAttribute: function () {}, addEventListener: function () {}, focus: function () {}, select: function () {} };
  const env = { navigator: {}, isSecureContext: true, setTimeout: function (f, ms) { timer = { f: f, ms: ms }; },
    document: { body: {}, getElementById: function () { return toast; }, createElement: function () { return inp; } } };   // execCommand 없음 → 둘 다 실패
  assert.strictEqual(sm.onCopyClick(ev, env), true); await new Promise(function (r) { setImmediate(r); });
  assert.ok(toast.textContent.indexOf('자동 복사가 막혔습니다') === 0 && /\bis-on\b/.test(toast.className));
  assert.strictEqual(inserted, inp); assert.strictEqual(inp.value, 'https://a.kr/x'); assert.strictEqual(timer.ms, 6000);
  timer.f(); assert.ok(!/\bis-on\b/.test(toast.className));
});
test('srcBtnHtml: 복사 단추(aria-label=보이는 글+", 주소 복사", 주소는 title만), 글은 esc, labelHtml 은 그대로', function () {
  const h = sm.srcBtnHtml('https://a.kr/x?a=1&b=2', '<i>출처</i>');
  assert.ok(h.indexOf('data-copy-url="https://a.kr/x?a=1&amp;b=2"') > 0 && h.indexOf('title="https://a.kr/x?a=1&amp;b=2"') > 0 && h.indexOf('aria-label="&lt;i&gt;출처&lt;/i&gt;, 주소 복사"') > 0);
  assert.ok(sm.srcBtnHtml('https://a.kr/x', '출처 주소 복사').indexOf('aria-label="출처 주소 복사"') > 0);
  assert.ok(h.indexOf('>&lt;i&gt;출처&lt;/i&gt;</button>') > 0 && h.indexOf('<a ') < 0);
  assert.ok(sm.srcBtnHtml('https://a.kr/x', 'T', '<span class="n">T</span>').indexOf('><span class="n">T</span></button>') > 0);
  assert.ok(sm.copyBtnHtml('https://a.kr/x').indexOf('aria-label="a.kr, 주소 복사"') > 0);
});
test('toast 마크업: index.html에 role=status 영역과 하단 중앙 CSS, 새 hex 없음', function () {
  const html = require('fs').readFileSync(require('path').join(__dirname, '..', 'index.html'), 'utf8');
  assert.ok(/<div id="src-toast" class="src-toast" role="status" aria-live="polite"/.test(html));
  const m = /\.src-toast \{([^}]*)\}/.exec(html);
  assert.ok(m && /position:fixed/.test(m[1]) && /left:50%/.test(m[1]) && !/#[0-9a-fA-F]{3,8}\b/.test(m[1]));
});
