// Intro presentation contracts: script sequence, safe synthetic screens, and motion fallbacks.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const landing = require('../js/landing.js');
const read = p => fs.readFileSync(path.join(__dirname, '..', p), 'utf8');
const html = read('index.html'), src = read('js/landing.js');
const a = html.indexOf('<div id="landing-view" hidden>'), b = html.indexOf('<script src="js/landing.js"></script>');
const markup = html.slice(a, b);
const styleAt = html.indexOf('<style id="ld-style">');
const css = html.slice(styleAt, html.indexOf('</style>', styleAt));
const stories = [...markup.matchAll(/<article class="ld-story" id="([^"]+)"/g)].map(m => m[1]);

test('session privacy: only account or guest skips public introduction, malformed storage remains safe', () => {
  const st = value => ({ getItem: () => value });
  assert.equal(landing.hasSession(st('{"mode":"account"}')), true);
  assert.equal(landing.hasSession(st('{"mode":"guest"}')), true);
  for (const value of [null, '', '{', 'null', '{"mode":"wrong"}']) assert.equal(landing.hasSession(st(value)), false);
  assert.equal(landing.hasSession(null), false);
  assert.equal(landing.hasSession({ getItem() { throw Error('denied'); } }), false);
  assert.ok(read('js/store.js').includes("SESSION_KEY = '" + landing.SESSION_KEY + "'"));
});

test('route contract: intro and in-page anchors remain distinct from authenticated routes', () => {
  for (const hash of ['', '#', '#/', '#/intro', '#ld-visual', '#ld-future', null]) assert.equal(landing.wantsIntro(hash), true);
  for (const hash of ['#/login', '#/proposal-prep', '#/admin']) assert.equal(landing.wantsIntro(hash), false);
  assert.ok(src.includes('landing.wantsIntro(root.location && root.location.hash)'));
  assert.ok(src.includes('landing.show = show; landing.hide = hide;'));
  assert.ok(src.includes("byId('ld-open')"));
});

test('one visible scene wins, including tall mapping screens and registration-order ties', () => {
  assert.equal(landing.visibleRatio(false, 100, 100, 100), 0);
  assert.equal(landing.visibleRatio(true, 400, 1600, 800), .5);
  assert.equal(landing.visibleRatio(true, 1200, 1600, 800), 1);
  const first = { ratio: .65, min: .3 }, tie = { ratio: .65, min: .3 }, hidden = { ratio: .1, min: .3 };
  assert.equal(landing.pickUnit([hidden, first, tie]), first);
  assert.equal(landing.pickUnit([hidden]), null);
});

test('navigation nearest section follows presentation position rather than entry event order', () => {
  const rects = [{ top: 0, bottom: 100 }, { top: 100, bottom: 300 }, { top: 340, bottom: 500 }];
  assert.equal(landing.currentGroup(rects, 200), 1);
  assert.equal(landing.currentGroup(rects, 330), 2);
  assert.equal(landing.currentGroup(rects, 310), 1);
  assert.equal(landing.currentGroup([], 10), -1);
});

test('script order: goals then visualization, automation, systematization and forward plans', () => {
  assert.ok(a > 0 && b > a && b < html.indexOf('<div id="login-view"'));
  assert.deepEqual(stories, ['scene-notice', 'scene-progress', 'scene-institution', 'scene-boardmap', 'scene-sharing', 'scene-coedit']);
  const sections = ['ld-hero', 'ld-visual', 'ld-auto', 'ld-system', 'ld-future'].map(id => markup.indexOf('id="' + id + '"'));
  for (let i = 1; i < sections.length; i++) assert.ok(sections[i] > sections[i - 1]);
  assert.ok(markup.includes('기관영업 업무프로세스<br>AX 추진경과'));
  assert.ok(markup.includes('>앞으로는</h2>'));
  assert.ok(!markup.includes('AI·자동화로 달라질 일') && !markup.includes('>업무 흐름</a>'));
});

test('comparison uses screen fragments on both sides and avoids protected live content', () => {
  assert.equal((markup.match(/class="ld-pane ld-before"/g) || []).length, 5);
  assert.equal((markup.match(/class="ld-pane ld-after"/g) || []).length, 5);
  assert.ok(markup.includes('기존 · 표마다 숫자를 옮겨 적기') && markup.includes('개선 · 엑셀을 올리면 정해진 칸에 반영'));
  assert.ok(markup.includes('화면 속 기관·자료·수치는 모두 가상입니다.'));
  assert.ok(!/<(?:iframe|form|input)\b/.test(markup));
  assert.ok(!/(?:src|href)="https?:/.test(markup));
  assert.ok(!/fetch\(|XMLHttpRequest|sendBeacon|localStorage\.(?:setItem|removeItem)/.test(src));
});

test('future distinguishes planned profit dashboard from implemented archive LLM chat', () => {
  const future = markup.slice(markup.indexOf('id="ld-future"'));
  assert.ok(future.includes('추진계획 · 화면 구성 예시'));
  assert.ok(future.includes('구현 기능 · 그룹 확대 계획'));
  assert.ok(future.includes('<b>LLM 채팅 서비스</b>'));
  assert.ok(future.includes('내년 1분기 내 오픈을 목표로'));
  assert.ok(future.includes('수익성 관리 화면은 추진계획입니다.'));
  assert.ok(future.includes('기관 A 협의 메모 · 이사회 회의록'));
  assert.ok(future.includes('1. 요약 내용') && future.includes('2. 상세 내용') && future.includes('3. 출처'));
  assert.ok(future.includes('0.13%p에서 0.12%p'));
  assert.ok(future.includes('이어 묻기'));
});

test('scope accuracy: current automation is board materials, coedit depends on editor environment', () => {
  assert.ok(markup.includes('현재 이사회 자료 연동 기능입니다.'));
  assert.ok(markup.includes('모든 협의체 자료가 자동 작성되는 것은 아닙니다.'));
  assert.ok(markup.includes('공동 편집 환경이 연결된 경우 사용할 수 있습니다.'));
  assert.ok(markup.includes('공동 수정하기'));
  assert.ok(!markup.includes('저장 완료') && !markup.includes('모든 문서 자동'));
});

test('each animation has an explicit replay control and static final-state markup', () => {
  const figures = [...markup.matchAll(/<figure[^>]*data-scene="([^"]+)"[^>]*data-step="end"/g)].map(m => m[1]);
  assert.deepEqual(figures, Object.keys(landing.TIMELINES));
  for (const scene of figures) assert.ok(markup.includes('data-replay="' + scene + '"'));
  assert.equal((markup.match(/data-replay=/g) || []).length, figures.length);
  assert.ok(markup.includes('id="ld-motion"'));
  assert.ok(src.includes("btn.setAttribute('aria-pressed'"));
  assert.ok(src.includes('prefers-reduced-motion: reduce'));
  assert.ok(src.includes('var reduced = mq.matches, playing = !reduced'));
  assert.ok(css.includes('@media(prefers-reduced-motion:reduce)'));
  assert.ok(!src.includes('resetLoop') && !src.includes('setInterval'));
});

test('scene tokens are defined and finish after their actual transitions', () => {
  const figures = [...markup.matchAll(/<figure[^>]*data-scene="([^"]+)"[\s\S]*?<\/figure>/g)];
  for (const [figure, scene] of figures) {
    const steps = landing.TIMELINES[scene].steps;
    assert.equal(steps.at(-1)[1], 'end');
    for (let i = 1; i < steps.length; i++) assert.ok(steps[i][0] >= steps[i - 1][0], scene);
    for (const match of figure.matchAll(/data-(?:hl|in|out|fade)="([^"]+)"/g)) {
      for (const token of match[1].split(' ')) assert.ok(steps.some(step => step[1] === token), scene + ':' + token);
    }
  }
});

test('mapping keeps eleven source-target flights and the original three groups of 32 destination values', () => {
  const board = markup.slice(markup.indexOf('id="scene-boardmap"'), markup.indexOf('</article>', markup.indexOf('id="scene-boardmap"')));
  const tokens = [...board.matchAll(/<span class="bx-tok"[^>]*>/g)].map(m => m[0]);
  assert.equal(tokens.length, 11);
  for (const token of tokens) {
    const from = /data-fly-from="\.bx-src\[data-f=(\w+)\]"/.exec(token)[1];
    assert.equal(/data-fly-to="\.bx-to\[data-f=(\w+)\]"/.exec(token)[1], from);
    assert.ok(new RegExp('bx-src[^>]*data-f="' + from + '"').test(board));
    assert.ok(new RegExp('bx-to[^>]*data-f="' + from + '"').test(board));
  }
  assert.deepEqual(['A', 'C', 'D'].map(g => (board.match(new RegExp('data-out="l' + g + '"', 'g')) || []).length), [4, 24, 4]);
  const at = Object.fromEntries(landing.TIMELINES.boardmap.steps.map(step => [step[1], step[0]]));
  for (const group of ['A', 'C', 'D']) assert.ok(at['r' + group] < at['m' + group] && at['m' + group] < at['l' + group]);
  assert.ok(at.lA < at.rC && at.lC < at.rD && at.lD < at.done && at.done < at.end);
});

test('value flights use measured positions, not resolution-specific travel distances', () => {
  assert.deepEqual(landing.flightVars({ left: 100, top: 50, width: 40, height: 22 }, { left: 300, top: 200, width: 44, height: 29 }, { left: 10, top: 20 }),
    { fx: 90, fy: 30, fw: 40, fh: 22, dx: 200, dy: 150, tw: 44, th: 29 });
  assert.ok(src.includes('measureFlights(u.fig)'));
  assert.ok(src.includes('stage.scrollLeft') && src.includes('stage.scrollTop'));
  assert.ok(css.includes('[style*="--dx"]'));
});

test('public intro IDs and local navigation are complete; no hidden clickable mock controls', () => {
  for (const match of markup.matchAll(/ id="([^"]+)"/g)) assert.equal(html.split(' id="' + match[1] + '"').length, 2, match[1]);
  for (const match of markup.matchAll(/href="#([^"]+)"/g)) assert.ok(markup.includes('id="' + match[1] + '"'), match[1]);
  assert.equal((markup.match(/<section\b/g) || []).length, (markup.match(/<\/section>/g) || []).length);
  assert.equal((markup.match(/<article\b/g) || []).length, (markup.match(/<\/article>/g) || []).length);
  assert.ok(!/<div[^>]*aria-hidden="true"[^>]*>[\s\S]*?<button/.test(markup.split('<figcaption')[0]));
});

test('hide/pause clears scene timers, observers and visibility listeners and preserves login inert lifecycle', () => {
  const cleanup = src.slice(src.indexOf('function stopMotion'), src.indexOf('function setBehind'));
  assert.ok(cleanup.includes('stop(u)') && cleanup.includes('observer.disconnect()') && cleanup.includes('resizeObserver.disconnect()'));
  assert.ok(cleanup.includes("removeEventListener('visibilitychange'"));
  assert.ok(cleanup.includes('cancelAnimationFrame(raf)'));
  assert.ok(src.includes('u.timers.forEach(clearTimeout)'));
  assert.ok(src.includes('!running || !playing || doc.hidden'));
  assert.ok(src.includes("lv.setAttribute('inert', '')") && src.includes("lv.removeAttribute('inert')"));
});
