// Presentation-only intro (#/intro). Screens are synthetic, never business API clients.
// The final state is the markup default; JS adds one visible scene at a time.
(function (root) {
  'use strict';
  var landing = {}, SESSION_KEY = 'tbd.session';
  var TIMELINES = {
    notice: { steps: [[250, 'sort'], [1450, 'select'], [2050, 'detail'], [3200, 'end']] },
    progress: { steps: [[350, 'a'], [950, 'b'], [1500, 'c'], [2100, 'mark'], [2500, 'status'], [3600, 'end']] },
    institution: { steps: [[200, 'collect'], [750, 'notice'], [1450, 'profile'], [2150, 'context'], [2850, 'download'], [3900, 'end']] },
    boardmap: { steps: [[0, 'ptr'], [120, 'p1'], [800, 'pr1'], [950, 'up'], [1350, 'pend'],
      [1600, 'rA'], [2380, 'mA'], [3300, 'lA'], [3600, 'rC'], [4540, 'mC'], [5600, 'lC'],
      [5900, 'rD'], [6840, 'mD'], [7900, 'lD'], [8200, 'done'], [9000, 'end']] },
    sharing: { steps: [[250, 'select'], [800, 'record1'], [1600, 'record2'], [2400, 'record3'], [3500, 'end']] },
    coedit: { steps: [[350, 'join'], [1300, 'typing'], [2200, 'comment'], [3000, 'revision'], [4100, 'end']] },
    archive: { steps: [[800, 'answer'], [1800, 'source'], [2900, 'follow'], [4100, 'end']] }
  };
  landing.SESSION_KEY = SESSION_KEY;
  landing.TIMELINES = TIMELINES;
  landing.hasSession = function (storage) {
    try { var s = JSON.parse(storage.getItem(SESSION_KEY)); return !!s && (s.mode === 'account' || s.mode === 'guest'); }
    catch (_) { return false; }
  };
  landing.wantsIntro = function (hash) {
    var h = String(hash || '');
    return h.charAt(0) !== '#' || h.charAt(1) !== '/' || h === '#/' || h === '#/intro';
  };
  landing.visibleRatio = function (intersects, shown, boxH, viewH) {
    return intersects ? Math.min(1, shown / (Math.min(boxH, viewH) || 1)) : 0;
  };
  landing.pickUnit = function (units) {
    var best = null;
    units.forEach(function (u) { if (u.ratio >= u.min && (!best || u.ratio > best.ratio)) best = u; });
    return best;
  };
  landing.currentGroup = function (rects, line) {
    var best = -1, distance = Infinity;
    rects.forEach(function (r, i) {
      var d = line < r.top ? r.top - line : (line > r.bottom ? line - r.bottom : 0);
      if (d < distance) { distance = d; best = i; }
    });
    return best;
  };
  landing.flightVars = function (a, b, s) {
    return { fx: a.left - s.left, fy: a.top - s.top, fw: a.width, fh: a.height,
      dx: b.left - a.left, dy: b.top - a.top, tw: b.width, th: b.height };
  };
  if (typeof module !== 'undefined' && module.exports) { module.exports = landing; return; }
  var doc = root.document, view = doc && doc.getElementById('landing-view');
  if (!view) return;
  root.landing = landing;
  var mq = root.matchMedia ? root.matchMedia('(prefers-reduced-motion: reduce)') : { matches: false };
  var reduced = mq.matches, playing = !reduced, running = false, current = null;
  var units = [], observer = null, resizeObserver = null, raf = 0;
  var ATTRS = ['hl', 'in', 'out', 'fade'];
  function byId(id) { return doc.getElementById(id); }
  function $$(selector, el) { return Array.prototype.slice.call((el || view).querySelectorAll(selector)); }
  function snap(fig, state) {
    fig.classList.add('ld-snap');
    fig.setAttribute('data-step', state); fig.setAttribute('data-on', '');
    ATTRS.forEach(function (a) { $$('.ld-' + a + '-on', fig).forEach(function (el) { el.classList.remove('ld-' + a + '-on'); }); });
    void fig.offsetWidth;
    fig.classList.remove('ld-snap');
  }
  function apply(fig, token) {
    fig.setAttribute('data-on', ((fig.getAttribute('data-on') || '') + ' ' + token).trim());
    ATTRS.forEach(function (a) { $$('[data-' + a + '~="' + token + '"]', fig).forEach(function (el) { el.classList.add('ld-' + a + '-on'); }); });
  }
  function rectOf(list) {
    var a = list[0].getBoundingClientRect(), b = list[list.length - 1].getBoundingClientRect();
    return { left: a.left, top: a.top, width: b.right - a.left, height: a.height };
  }
  function measureFlights(fig) {
    var tokens = $$('[data-fly-from]', fig), stage = tokens.length && fig.querySelector('.ld-mock-body');
    if (!stage) return;
    var sr = stage.getBoundingClientRect(), s = { left: sr.left - stage.scrollLeft, top: sr.top - stage.scrollTop };
    tokens.forEach(function (t) {
      var from = $$(t.getAttribute('data-fly-from'), fig), to = $$(t.getAttribute('data-fly-to'), fig);
      if (!from.length || !to.length || !from[0].getBoundingClientRect().width) return;
      var v = landing.flightVars(rectOf(from), rectOf(to), s);
      Object.keys(v).forEach(function (k) { t.style.setProperty('--' + k, v[k] + 'px'); });
    });
  }
  function clearUnit(u) { u.timers.forEach(clearTimeout); u.timers = []; }
  function stop(u) { clearUnit(u); snap(u.fig, 'end'); }
  function start(u) {
    clearUnit(u); snap(u.fig, 'play'); measureFlights(u.fig);
    TIMELINES[u.name].steps.forEach(function (step) {
      var timer = setTimeout(function () {
        u.timers = u.timers.filter(function (t) { return t !== timer; });
        if (step[1] === 'end') snap(u.fig, 'end'); else apply(u.fig, step[1]);
      }, step[0]);
      u.timers.push(timer);
    });
  }
  function evaluate() {
    if (!running || !playing || doc.hidden) { units.forEach(stop); current = null; return; }
    var best = landing.pickUnit(units);
    if (best === current) return;
    if (current) stop(current);
    current = best;
    if (current) start(current);
  }
  var topLinks = $$('.ld-top-nav a');
  var sections = topLinks.map(function (a) { return byId(a.getAttribute('href').slice(1)); });
  function updateNavigation() {
    raf = 0;
    if (!running) return;
    var bounds = view.getBoundingClientRect(), line = bounds.top + Math.min(view.clientHeight * .38, 260);
    var index = landing.currentGroup(sections.map(function (s) { var r = s.getBoundingClientRect(); return { top: r.top, bottom: r.bottom }; }), line);
    topLinks.forEach(function (a, i) { if (i === index) a.setAttribute('aria-current', 'location'); else a.removeAttribute('aria-current'); });
    if (!observer) {
      units.forEach(function (u) {
        var r = u.fig.getBoundingClientRect(), shown = Math.max(0, Math.min(r.bottom, bounds.bottom) - Math.max(r.top, bounds.top));
        u.ratio = landing.visibleRatio(shown > 0, shown, r.height, view.clientHeight);
      });
      evaluate();
    }
  }
  function onScroll() { if (!raf && running) raf = requestAnimationFrame(updateNavigation); }
  function onResize() { if (current) measureFlights(current.fig); onScroll(); }
  function startMotion() {
    if (running) return;
    running = true;
    if (playing) view.classList.add('ld-anim');
    if ('IntersectionObserver' in root) {
      observer = new root.IntersectionObserver(function (entries) {
        entries.forEach(function (e) {
          var u = units.filter(function (candidate) { return candidate.fig === e.target; })[0];
          if (u) u.ratio = landing.visibleRatio(e.isIntersecting, e.intersectionRect.height, e.boundingClientRect.height, view.clientHeight);
        });
        evaluate();
      }, { root: view, threshold: [0, .15, .3, .4, .5, .65, .8, 1] });
      units.forEach(function (u) { observer.observe(u.fig); });
    }
    if (root.ResizeObserver) { resizeObserver = new root.ResizeObserver(onResize); resizeObserver.observe(view); }
    view.addEventListener('scroll', onScroll, { passive: true });
    root.addEventListener('resize', onResize);
    doc.addEventListener('visibilitychange', evaluate);
    if (doc.fonts && doc.fonts.ready) doc.fonts.ready.then(function () { if (running) onResize(); });
    updateNavigation(); evaluate();
  }
  function stopMotion() {
    running = false;
    units.forEach(function (u) { stop(u); u.ratio = 0; }); current = null;
    if (observer) observer.disconnect(); observer = null;
    if (resizeObserver) resizeObserver.disconnect(); resizeObserver = null;
    view.removeEventListener('scroll', onScroll);
    root.removeEventListener('resize', onResize); doc.removeEventListener('visibilitychange', evaluate);
    if (raf) cancelAnimationFrame(raf); raf = 0;
  }
  function setBehind(on) {
    var lv = byId('login-view'); if (!lv) return;
    if (on) lv.setAttribute('inert', ''); else lv.removeAttribute('inert');
  }
  function show(opts) {
    view.hidden = false; setBehind(true); view.scrollTop = 0;
    try { startMotion(); } catch (e) { stopMotion(); view.classList.remove('ld-anim'); if (root.console) root.console.warn('[landing] 움직임 시작 실패', e); }
    var main = byId('ld-main'); if (opts && opts.focus && main) main.focus({ preventScroll: true });
  }
  function hide() { if (view.hidden) return; stopMotion(); view.hidden = true; setBehind(false); }
  function goLogin() {
    hide(); var lv = byId('login-view'); if (!lv || lv.classList.contains('hidden')) return;
    var hero = root.loginHero; if (hero && hero.isMounted && hero.isMounted()) { hero.destroy(); hero.mount(); }
    var id = byId('login-id'); if (id) id.focus();
  }
  landing.show = show; landing.hide = hide;
  $$('[data-go="login"]').forEach(function (button) { button.addEventListener('click', goLogin); });
  $$('[data-scene]').forEach(function (fig) {
    var name = fig.getAttribute('data-scene');
    if (TIMELINES[name]) units.push({ fig: fig, name: name, ratio: 0, min: .3, timers: [] });
  });
  var btn = byId('ld-motion');
  function renderButton() {
    if (!btn) return;
    btn.querySelector('.ld-motion-t').textContent = playing ? '움직임 멈춤' : '움직임 재생';
    btn.setAttribute('aria-pressed', String(!playing));
  }
  if (btn) {
    btn.hidden = false; renderButton();
    btn.addEventListener('click', function () { playing = !playing; if (playing) view.classList.add('ld-anim'); renderButton(); evaluate(); });
  }
  $$('[data-replay]').forEach(function (button) {
    button.addEventListener('click', function () {
      var u = units.filter(function (candidate) { return candidate.name === button.getAttribute('data-replay'); })[0];
      if (!u || !running) return;
      units.forEach(stop); current = u;
      // A deliberate replay is allowed even when the system requests reduced motion.
      playing = true; view.classList.add('ld-anim'); renderButton(); start(u);
    });
  });
  view.addEventListener('click', function (ev) {
    var a = ev.target.closest && ev.target.closest('a[href^="#"]');
    if (!a || !view.contains(a)) return;
    var target = byId(a.getAttribute('href').slice(1)); if (!target) return;
    ev.preventDefault(); target.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth', block: 'start' });
    var focus = target.matches('main,h1,h2,h3,h4') ? target : target.querySelector('h1,h2,h3,h4');
    if (focus) { if (!focus.hasAttribute('tabindex')) focus.setAttribute('tabindex', '-1'); focus.focus({ preventScroll: true }); }
    onScroll();
  });
  function motionPreferenceChanged(ev) {
    reduced = ev.matches;
    if (reduced) { playing = false; renderButton(); evaluate(); }
  }
  if (mq.addEventListener) mq.addEventListener('change', motionPreferenceChanged);
  else if (mq.addListener) mq.addListener(motionPreferenceChanged);
  function storage() { try { return root.localStorage; } catch (_) { return null; } }
  if (!landing.hasSession(storage()) && landing.wantsIntro(root.location && root.location.hash)) show();
  function afterDom() {
    if (!view.hidden) setBehind(true);
    var open = byId('ld-open');
    if (open) { open.parentNode.hidden = false; open.addEventListener('click', function () { show({ focus: true }); }); }
    var lv = byId('login-view');
    if (lv && root.MutationObserver) new root.MutationObserver(function () { if (lv.classList.contains('hidden')) hide(); })
      .observe(lv, { attributes: true, attributeFilter: ['class'] });
  }
  if (doc.readyState === 'loading') doc.addEventListener('DOMContentLoaded', afterDom); else afterDom();
})(typeof window !== 'undefined' ? window : globalThis);
