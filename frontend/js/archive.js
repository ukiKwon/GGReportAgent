(function (root) {
  'use strict';
  // 기관 아카이브 검색(12-18, 규칙집 docs/화면규칙/기관 아카이브 검색.md, 시안 A).
  // 옛 'AI 대화'(chat.js)와 '지식 검색'(knowledge.js)을 하나로 합친 3단 화면 — 왼쪽 내 질문 기록, 가운데 대화, 오른쪽 출처 기록 패널.
  // 서버: ArchiveController(/archive/search·presets·records/{id}·queries·queries/{id}). 화면 X-Screen-Id: archive, 버튼은 BTN 6종(서버 ArchiveUiIds와 1:1).
  // X-Emp-No 는 app.js 의 fetch 덮개가 붙인다. 볼 권한이 없는 기록은 서버가 걸러 '없는 것처럼' 돌려주므로 화면은 건수·존재를 따로 알리지 않는다(404는 한 가지 문구).
  // 순수 함수(문구·마크업 조립)와 DOM 배선을 나누고 순수부만 node --test 로 고정한다.
  // ⚠️ 서버가 준 모든 글(답 문장·발췌·메모 원문·작성자·기관 이름)은 esc() 를 먼저 거친 뒤에만 innerHTML 로 간다. 강조(<mark>)는 이스케이프 뒤에 얹는다.
  const archive = {};

  archive.SCREEN = 'archive';
  archive.BTN = Object.freeze({ ask: 'ask', preset: 'preset', cite: 'cite_open', histList: 'history_list', histOpen: 'history_open', newChat: 'new_chat' });
  archive.QUESTION_MAX = 300;   // 서버 BAD_QUESTION 경계(1~300자)
  archive.BAND_TEXT = '시연용 가상 기록입니다 · 답변은 시연 예시 답입니다';   // 규칙집 00_공통 54~55행 — 안내는 본문이 아니라 상단 띠
  archive.NOT_FOUND_TEXT = '기록에서 찾지 못했습니다.';
  archive.AI_NOTE = 'AI 생성 — 출처를 확인하세요';
  archive.HIDDEN_TEXT = '찾을 수 없습니다. 기록이 없거나 지금 열 수 없는 기록입니다.';   // 권한 밖·없음·기능 꺼짐 모두 같은 문구(없는 것처럼)

  const KIND_LABEL = { MEMO: '담당자 메모', MINUTES: '이사회 회의록' };
  archive.KIND_LABEL = Object.freeze(KIND_LABEL);
  // 단계 이름표(서버 stage_cd) — exechome.STEP_LABEL 과 같은 말. 모르는 코드는 보이지 않는다(지어내지 않는다).
  const STAGE_LABEL = { START: '담당자 지정', NOTICE_CHECK: '입찰공고확인', INST_ANALYSIS: '기관 정보 분석', PROFIT: '수익성분석', FIN_COMMITTEE: '금리승인',
    RATE_PRE: '금리 승인', BIZ_COMMITTEE: '출연금심의위원회', BOARD: '이사회', PROPOSAL: '제안서', PRESENT_DOC: '발표자료', SUBMIT_DOCS: '제출서류',
    SUBMIT_APPR: '제안서 품의', PROPOSAL_SUBMIT: '제안서 제출', PT: '제안발표(PT)', RESULT: '결과발표', PRIORITY_NEGO: '우선협상', AGREE_LEGAL: '협약서',
    CONTRACT_APPR: '협약체결품의', AFTER_CARE: '사후 관리', CEREMONY: '협약식' };
  const LLM_FAIL = ['LLM_BUSY', 'LLM_TIMEOUT', 'LLM_ERROR', 'UNGROUNDED'];   // 이 코드일 때만 '발췌로 대신했다'고 알린다(LLM_OFF·DEMO_HIDDEN 은 알리지 않는다)

  const has = function (o, k) { return Object.prototype.hasOwnProperty.call(o, k); };
  function str(v) { return v == null ? '' : String(v); }
  // 폴백이 원문을 그대로 내보내면 XSS 가 된다(chat.js·knowledge.js 와 같은 이유).
  function esc(s) {
    if (root.logic && root.logic.esc) return root.logic.esc(s);
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function clip(s, n) {
    const flat = str(s).replace(/\s+/g, ' ').trim();
    return flat.length > n ? flat.slice(0, n) + '…' : flat;
  }

  archive.kindLabel = function (k) { return has(KIND_LABEL, k) ? KIND_LABEL[k] : '기록'; };
  archive.stageLabel = function (cd) { return has(STAGE_LABEL, cd) ? STAGE_LABEL[cd] : ''; };

  archive.headers = function (button, json) {
    const h = { 'X-Screen-Id': archive.SCREEN, 'X-Button-Id': button };
    if (json) h['Content-Type'] = 'application/json';
    return h;
  };

  // 서버 시각(UTC ISO)을 한국 날짜로. 날짜만 온 값·시간대 표시가 없는 값은 그대로 앞 10자.
  archive.kstDate = function (v) {
    const s = str(v).trim();
    if (!s) return '';
    if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return s;
    if (!/(Z|[+-]\d{2}:?\d{2})$/.test(s)) return s.slice(0, 10);
    const t = Date.parse(s);
    if (isNaN(t)) return s.slice(0, 10);
    return new Date(t + 9 * 3600 * 1000).toISOString().slice(0, 10);
  };

  // ── 질문·거르기 ─────────────────────────────────────────────────────
  archive.canAsk = function (st) {
    if (!st || st.sending) return false;
    const n = str(st.text).trim().length;
    return n >= 1 && n <= archive.QUESTION_MAX;
  };

  // 요청 본문. 비어 있는 거르기는 아예 싣지 않는다(서버가 '전체'로 본다). kinds 는 하나만 골랐을 때만 싣는다.
  archive.buildBody = function (f) {
    const x = f || {};
    const b = { question: str(x.question).trim() };
    if (x.presetId) b.preset_id = String(x.presetId);
    if (x.institutionId) b.institution_id = String(x.institutionId);
    if (x.kind === 'MEMO' || x.kind === 'MINUTES') b.kinds = [x.kind];
    if (x.dateFrom) b.date_from = String(x.dateFrom);
    if (x.dateTo) b.date_to = String(x.dateTo);
    return b;
  };

  archive.filterError = function (f) {
    const x = f || {};
    if (x.from && x.to && x.from > x.to) return '시작일이 끝일보다 늦습니다. 기간을 다시 골라 주세요.';
    return '';
  };

  // 서버 거르기 응답(filters)을 화면 값으로. kinds 가 하나면 그 종류, 비거나 둘이면 전체.
  archive.filtersFrom = function (flt) {
    const x = flt || {};
    const k = Array.isArray(x.kinds) && x.kinds.length === 1 ? x.kinds[0] : '';
    return { inst: str(x.institution_id), kind: k === 'MEMO' || k === 'MINUTES' ? k : '', from: str(x.date_from), to: str(x.date_to) };
  };

  // 오류 → 화면 문구. 상태 코드는 싣지 않는다(공통 규칙). 404 는 '없음'과 '권한 밖'을 가리지 않는 한 문구.
  // ctx: 'record'(출처 기록 열기, 기본) | 'search'(질문 전송) | 'history'(질문 기록 불러오기). 404 는 record 만 '없는 것처럼' 문구, 나머지는 기능을 못 쓴다고 알린다.
  archive.UNAVAILABLE_TEXT = '지금은 기관 아카이브 검색을 쓸 수 없습니다. 관리자에게 문의하세요.';
  archive.errorText = function (status, code, ctx) {
    const c = str(code);
    if (status === 401) return '로그인이 풀렸습니다. 다시 로그인한 뒤 물어보세요.';
    if (status === 403) return c === 'VERIFIED_REQUIRED'
      ? '본인 확인이 끝난 계정만 이 기록을 볼 수 있습니다.'
      : '이 화면은 지금 쓸 수 없거나 열 권한이 없습니다.';
    if (status === 404) return ctx === 'search' || ctx === 'history' ? archive.UNAVAILABLE_TEXT : archive.HIDDEN_TEXT;
    if (status === 429) return '질문이 너무 빠릅니다. 2초쯤 뒤에 다시 보내세요. 쓰던 글은 입력칸에 두었습니다.';
    if (status === 400 && c === 'BAD_QUESTION') return '질문은 1자 이상 ' + archive.QUESTION_MAX + '자 이하로 적어 주세요.';
    if (status === 400 && c === 'BAD_FILTER') return '기관·기록 종류·기간을 확인해 주세요. 기간은 시작일이 끝일보다 앞서야 하고 5년 이내여야 합니다.';
    if (status === 0) return '서버에 연결되지 않았습니다. 잠시 뒤 다시 시도하세요.';
    return '답을 받지 못했습니다. 잠시 뒤 다시 시도하세요.';
  };
  archive.errCode = function (data) {
    const d = data && data.detail;
    return d && typeof d === 'object' ? str(d.code) : '';
  };

  // ── 강조(이스케이프 뒤에) ────────────────────────────────────────────
  // 질문에서 강조할 낱말 — 서버 순위 매기기와 같은 자르기(한글·영문·숫자·.·%), 2자 미만 제외, 끝 조사 한 글자는 떼어 한 벌 더 둔다.
  archive.terms = function (q) {
    const seen = Object.create(null);
    const out = [];
    function add(w) { const k = w.toLowerCase(); if (w.length >= 2 && !seen[k]) { seen[k] = 1; out.push(w); } }
    str(q).split(/[^가-힣A-Za-z0-9.%]+/).forEach(function (w) {
      if (!w) return;
      add(w);
      if (w.length >= 3 && /[은는이가을를에의로와과도요]$/.test(w)) add(w.slice(0, -1));
    });
    return out.sort(function (a, b) { return b.length - a.length; }).slice(0, 12);
  };

  // ⚠️ 입력은 **이미 esc 를 거친 문자열**이라는 계약(knowledge.highlight 와 같다). 엔티티(&lt; 등) 안쪽은 건드리지 않는다.
  archive.highlight = function (escapedText, terms) {
    const text = str(escapedText);
    const list = (Array.isArray(terms) ? terms : []).map(str).filter(function (t) { return t.length >= 2; })
      .map(function (t) { return t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); });
    if (!list.length) return text;
    const re = new RegExp(list.join('|'), 'gi');
    return text.split(/(&[a-zA-Z]+;|&#\d+;)/).map(function (part, i) {
      return i % 2 ? part : part.replace(re, '<mark>$&</mark>');
    }).join('');
  };

  // ── 답 ──────────────────────────────────────────────────────────────
  archive.chipLabel = function (c) {
    const x = c || {};
    return archive.kindLabel(x.kind) + ' · ' + str(x.date) + (x.author ? ' · ' + str(x.author) : '');
  };
  archive.chipTitle = function (c) {
    const x = c || {};
    const parts = [x.institution_name, archive.stageLabel(x.stage_cd), x.team].map(str).filter(Boolean);
    return (parts.length ? parts.join(' · ') + ' — ' : '') + '눌러서 원문 보기';
  };
  function chipHtml(c, queryId, openRid) {
    const on = openRid && str(c.id) === openRid ? ' on' : '';
    return '<button type="button" class="ar-chip' + on + '" data-rid="' + esc(c.id) + '" data-qid="' + esc(queryId) + '" title="' + esc(archive.chipTitle(c)) + '"' +
      ' aria-controls="ar-side" aria-expanded="' + (on ? 'true' : 'false') + '">' + esc(archive.chipLabel(c)) + '</button>';
  }

  // 답 아래 한 줄. DEMO 는 상단 띠가 알리므로 따로 쓰지 않는다. LLM 은 'AI 생성', 발췌는 '기록에서 발췌'.
  archive.noteOf = function (resp) {
    const r = resp || {};
    const a = r.answer || {};
    const has1 = Array.isArray(a.sentences) && a.sentences.length > 0;
    if (a.mode === 'LLM' && has1) return { cls: 'ai', text: archive.AI_NOTE + (a.model ? ' (' + str(a.model) + ')' : '') };
    if (a.mode === 'EXTRACT' && has1) {
      return { cls: 'ex', text: '기록에서 그대로 옮긴 문장입니다.' + (LLM_FAIL.indexOf(str(a.fallback_cd)) >= 0 ? ' AI 답을 받지 못해 발췌로 대신했습니다.' : '') };
    }
    return null;
  };

  // 권한을 통과한 기록만 센 값이다. 권한 밖 기록의 수는 어디에도 없다.
  archive.countsText = function (resp) {
    const c = resp && resp.counts;
    if (!c || typeof c.records !== 'number') return '';
    let t = '기록 ' + c.records + '건 중 ' + (Number(c.matched) || 0) + '건에서 찾았습니다.';
    if (resp.truncated) t += ' 찾은 기록이 많아 앞의 일부만 썼습니다.';
    return t;
  };

  // 화면 낭독기용 한 줄(숨은 상태 줄). 답 본문은 읽히지 않으므로 도착 사실과 출처 수만 알린다.
  archive.liveText = function (resp) {
    const r = resp || {};
    const a = r.answer || {};
    if (!(Array.isArray(a.sentences) && a.sentences.length)) return '기록에서 찾지 못했습니다.';
    const ids = Object.create(null);
    a.sentences.forEach(function (s) { (Array.isArray(s && s.cite_ids) ? s.cite_ids : []).forEach(function (id) { ids[String(id)] = 1; }); });
    return '답이 도착했습니다, 출처 ' + Object.keys(ids).length + '개';
  };

  // 답 한 덩이(문장 + 문장 끝 출처 칩 + 안내 줄). openRid = 지금 오른쪽 패널에 열려 있는 기록 id(칩 강조).
  archive.answerHtml = function (resp, openRid) {
    const r = resp || {};
    const a = r.answer || {};
    const byId = Object.create(null);
    (Array.isArray(r.citations) ? r.citations : []).forEach(function (c) { if (c && c.cite_id != null) byId[String(c.cite_id)] = c; });
    const sents = Array.isArray(a.sentences) ? a.sentences : [];
    let html;
    if (!sents.length) {
      html = '<p class="ar-nf">' + esc(a.message || archive.NOT_FOUND_TEXT) + '</p>';
    } else {
      html = sents.map(function (s) {
        const seen = Object.create(null);
        let chips = '';
        (Array.isArray(s && s.cite_ids) ? s.cite_ids : []).forEach(function (id) {
          const k = String(id);
          const c = byId[k];
          if (!c || seen[k]) return;
          seen[k] = 1;
          chips += chipHtml(c, r.query_id, openRid || '');
        });
        return '<p class="ar-sent">' + esc(s && s.text) + (chips ? ' <span class="ar-chips">' + chips + '</span>' : '') + '</p>';
      }).join('');
    }
    const note = archive.noteOf(r);
    const cnt = archive.countsText(r);
    if (note) html += '<p class="ar-note ' + note.cls + '">' + esc(note.text) + '</p>';
    if (cnt) html += '<p class="ar-cnt">' + esc(cnt) + '</p>';
    return html;
  };

  // ── 내 질문 기록 ────────────────────────────────────────────────────
  archive.historyRows = function (items) {
    return (Array.isArray(items) ? items : []).filter(function (i) { return i && i.query_id; }).map(function (i) {
      return { id: String(i.query_id), question: clip(i.question, 48), full: str(i.question), date: archive.kstDate(i.created_at), mode: str(i.mode) };
    });
  };
  archive.histHtml = function (rows, activeId, state) {
    let list;
    if (state === 'error') list = '<p class="ar-none">질문 기록을 불러오지 못했습니다.</p><button type="button" class="ar-retry" data-act="reload-hist">다시 불러오기</button>';
    else if (state === 'loading' && !(rows && rows.length)) list = '<p class="ar-none">불러오는 중…</p>';
    else if (!rows || !rows.length) list = '<p class="ar-none">아직 질문이 없습니다.</p>';
    else {
      list = '<ul class="ar-hl">' + rows.map(function (r) {
        const on = activeId && r.id === activeId;
        return '<li><button type="button" class="ar-hi' + (on ? ' on' : '') + '" data-qid="' + esc(r.id) + '" title="' + esc(r.full) + '"' + (on ? ' aria-current="true"' : '') + '>' +
          '<span class="ar-hq">' + esc(r.question) + '</span>' + (r.date ? '<span class="ar-hd">' + esc(r.date) + '</span>' : '') + '</button></li>';
      }).join('') + '</ul>';
    }
    return '<div class="ar-hh"><h3>내 질문 기록</h3><button type="button" class="ar-new" data-act="new">새 대화</button></div>' + list;
  };

  archive.presetsHtml = function (items) {
    const rows = (Array.isArray(items) ? items : []).filter(function (p) { return p && p.preset_id && p.question; });
    if (!rows.length) return '';
    return '<span class="ar-pl">예시 질문</span>' + rows.map(function (p) {
      return '<button type="button" class="ar-pre" data-pid="' + esc(p.preset_id) + '" data-q="' + esc(p.question) + '">' + esc(p.question) + '</button>';
    }).join('');
  };

  // ── 오른쪽 패널 ─────────────────────────────────────────────────────
  // 기관 상세로 가는 길. 모르는 모양이면 null(단추를 그리지 않는다).
  archive.detailTarget = function (l) {
    if (!l || typeof l !== 'object') return null;
    if (l.screen === 'prep_detail' && l.bid_case_id) return { type: 'prep', bid: String(l.bid_case_id), step: str(l.step_cd) };
    if (l.screen === 'board_minutes' && l.minutes_id != null && l.minutes_id !== '') return { type: 'board', minutes: String(l.minutes_id) };
    return null;
  };

  function nbItem(dir, n) {
    const x = n || {};
    return '<li><span class="ar-dir">' + dir + '</span> <span class="ar-d">' + esc(x.date) + '</span>' + (x.author ? ' ' + esc(x.author) : '') +
      '<span class="ar-nbt">' + esc(clip(x.text, 80)) + '</span></li>';
  }
  archive.panelHtml = function (d, terms) {
    const x = d || {};
    const rec = x.record || {};
    const rows = [['기관', x.institution_name], ['작성일', rec.date], ['작성자', [rec.author, rec.team].map(str).filter(Boolean).join(' · ')],
      ['단계', archive.stageLabel(x.stage_cd)], ['항목', x.item_label]].filter(function (r) { return str(r[1]).trim() !== ''; });
    const before = (Array.isArray(x.before) ? x.before : []).map(function (n) { return nbItem('앞', n); });
    const after = (Array.isArray(x.after) ? x.after : []).map(function (n) { return nbItem('뒤', n); });
    const target = archive.detailTarget(x.detail_link);
    const nbTitle = x.kind === 'MINUTES' ? '같은 회의록의 앞뒤 기록' : '같은 항목의 앞뒤 기록';
    return '<div class="ar-sh"><h3 id="ar-side-h" tabindex="-1">' + esc(archive.kindLabel(x.kind)) + (rec.date ? ' · ' + esc(rec.date) : '') + '</h3>' +
      '<button type="button" class="ar-x" data-act="close">닫기</button></div>' +
      (x.confidential ? '<p class="ar-conf">열람이 제한된 기록입니다. 볼 수 있는 사람에게만 보입니다.</p>' : '') +
      '<dl class="ar-kv">' + rows.map(function (r) { return '<div><dt>' + esc(r[0]) + '</dt><dd>' + esc(r[1]) + '</dd></div>'; }).join('') + '</dl>' +
      '<blockquote class="ar-quote">' + archive.highlight(esc(rec.text), terms) + '</blockquote>' +
      '<section class="ar-nb" aria-label="' + esc(nbTitle) + '"><h4>' + esc(nbTitle) + '</h4>' +
      (before.length || after.length ? '<ul class="ar-nbl">' + before.concat(after).join('') + '</ul>' : '<p class="ar-none">앞뒤 기록이 없습니다.</p>') + '</section>' +
      (target ? '<div class="ar-act"><button type="button" class="ar-go" data-act="detail">기관 상세에서 보기</button></div>' : '');
  };
  archive.panelStateHtml = function (state, text) {
    return '<div class="ar-sh"><h3 id="ar-side-h" tabindex="-1">출처 기록</h3><button type="button" class="ar-x" data-act="close">닫기</button></div>' +
      '<p class="ar-none">' + esc(state === 'loading' ? '불러오는 중…' : text) + '</p>';
  };

  // ── 배선 ────────────────────────────────────────────────────────────
  let S = null;      // 화면 상태(사람이 바뀌면 새로 만든다)
  let seq = 0;       // 겹친 질문 중 마지막 것만
  let recSeq = 0;    // 겹친 패널 열기 중 마지막 것만
  function el(id) { return typeof document !== 'undefined' ? document.getElementById(id) : null; }
  function whoNow() { try { return String((root.store.loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!whoNow(); } catch (e) { return false; } }
  function freshState(who) {
    return { who: who, screenErr: false, turns: [], sending: false, qid: '', side: null, opener: null, rid: '', hist: [], histState: 'idle', presets: [], presetId: '', demo: false, f: { inst: '', kind: '', from: '', to: '' } };
  }
  // 상단 #ch-msg 는 화면 단위 오류(서버 미연결·화면 권한)에만 쓴다. 보이는 동안 시연 띠는 숨긴다.
  function msg(text, isErr) {
    if (root.dlg && root.dlg.line) root.dlg.line(el('ch-msg'), text, !!isErr);
    if (S) { S.screenErr = !!(text && isErr); paintBand(); }
  }
  // 전송 관련 오류는 입력칸 바로 위 줄에.
  function fmsg(text) {
    const n = el('ar-formmsg');
    if (!n) return;
    n.textContent = text || '';
    n.hidden = !text;
  }
  function live(text) { const n = el('ar-live'); if (n) n.textContent = text || ''; }
  // 상태에 따라 알릴 자리를 고른다: 403(화면 권한)은 화면 단위, 그 밖은 입력칸 위.
  function report(status, code, ctx) {
    const t = archive.errorText(status, code, ctx);
    if (status === 403) msg(t, true); else fmsg(t);
  }

  function api(method, url, button, body) {
    if (typeof fetch !== 'function') return Promise.resolve({ ok: false, status: 0, data: null });
    const init = { method: method, headers: archive.headers(button, body !== undefined) };
    if (body !== undefined) init.body = JSON.stringify(body);
    return fetch(url, init).then(function (r) {
      return r.json().then(function (d) { return { ok: r.ok, status: r.status, data: d }; }, function () { return { ok: r.ok, status: r.status, data: null }; });
    }).catch(function () { return { ok: false, status: 0, data: null }; });
  }

  function paintBand() {
    const b = el('ar-band');
    if (!b) return;
    b.textContent = S && S.demo ? archive.BAND_TEXT : '';
    b.hidden = !(S && S.demo) || !!(S && S.screenErr);
  }
  function paintHist() { const h = el('ar-hist'); if (h && S) h.innerHTML = archive.histHtml(S.hist, S.qid, S.histState); }
  function paintPresets() {
    const p = el('ar-presets');
    if (!p || !S) return;
    const html = archive.presetsHtml(S.presets);
    p.innerHTML = html;
    p.hidden = !html || S.turns.length > 0;   // 예시 질문은 대화가 비어 있을 때만(새 대화에서 다시 보인다)
  }
  function paintLog() {
    const log = el('ar-log');
    if (!log || !S) return;
    paintPresets();
    if (!S.turns.length) {
      log.innerHTML = '<p class="ar-empty">기관의 지난 이력을 물어보세요. 답마다 출처 기록이 붙고, 출처를 누르면 원문을 오른쪽에서 볼 수 있습니다.</p>';
      return;
    }
    log.innerHTML = S.turns.map(function (t) {
      return '<div class="ar-q">' + esc(t.q) + '</div>' +
        (t.resp ? '<div class="ar-a">' + archive.answerHtml(t.resp, S.rid) + '</div>' : '<div class="ar-a ar-wait" aria-busy="true">기록을 찾는 중…</div>');
    }).join('');
    log.scrollTop = log.scrollHeight;
  }
  function paintSide() {
    const app = el('ar-app'), side = el('ar-side');
    if (!app || !side || !S) return;
    const sd = S.side;
    app.classList.toggle('has-side', !!sd);
    side.hidden = !sd;
    if (!sd) { side.innerHTML = ''; return; }
    side.innerHTML = sd.state === 'ok' ? archive.panelHtml(sd.d, sd.terms) : archive.panelStateHtml(sd.state, sd.text);
  }
  function markChips() {
    const log = el('ar-log');
    if (!log || !S) return;
    Array.prototype.forEach.call(log.querySelectorAll('.ar-chip'), function (c) {
      const on = !!S.side && c.getAttribute('data-rid') === S.rid;
      c.classList.toggle('on', on);
      c.setAttribute('aria-expanded', on ? 'true' : 'false');
    });
  }
  function syncSend() {
    const b = el('ar-send'), i = el('ar-input');
    if (b && i) b.disabled = !archive.canAsk({ text: i.value, sending: !!(S && S.sending) });
  }
  function readFilters() {
    if (!S) return;
    const g = function (id) { const e = el(id); return e ? e.value : ''; };
    S.f = { inst: g('ar-inst'), kind: g('ar-kind'), from: g('ar-from'), to: g('ar-to') };
  }
  function paintFilters() {
    const host = el('ar-filters');
    if (!host || !S) return;
    const rows = ((root.store && root.store.loadData && root.store.loadData()) || []).filter(function (r) { return r && r.institutionId; })
      .sort(function (a, b) { return str(a.name).localeCompare(str(b.name), 'ko'); });
    host.innerHTML =
      '<label class="ar-f">기관 <select id="ar-inst"><option value="">전체</option>' +
      rows.map(function (r) { return '<option value="' + esc(r.institutionId) + '">' + esc(r.name) + '</option>'; }).join('') + '</select></label>' +
      '<label class="ar-f">기록 종류 <select id="ar-kind"><option value="">전체</option><option value="MEMO">' + esc(KIND_LABEL.MEMO) + '</option><option value="MINUTES">' + esc(KIND_LABEL.MINUTES) + '</option></select></label>' +
      '<span class="ar-f">기간 <input type="date" id="ar-from" aria-label="시작일"> ~ <input type="date" id="ar-to" aria-label="끝일"></span>';
    el('ar-inst').value = S.f.inst;
    if (el('ar-inst').value !== S.f.inst) { el('ar-inst').value = ''; S.f.inst = ''; }   // 목록에 없는 기관(옛 질문 기록)은 전체로
    el('ar-kind').value = S.f.kind;
    el('ar-from').value = S.f.from;
    el('ar-to').value = S.f.to;
  }

  function loadHist() {
    if (!S || !serverOk()) return Promise.resolve();
    const st = S;
    st.histState = 'loading';
    paintHist();
    return api('GET', '/archive/queries', archive.BTN.histList).then(function (r) {
      if (S !== st) return;
      if (r.ok && r.data && Array.isArray(r.data.items)) { st.hist = archive.historyRows(r.data.items); st.histState = 'ok'; } else { st.histState = 'error'; }
      paintHist();
    });
  }
  function loadPresets(button) {
    if (!S || !serverOk()) return Promise.resolve();
    const st = S;
    return api('GET', '/archive/presets', button).then(function (r) {
      if (S !== st) return;
      st.presets = r.ok && r.data && Array.isArray(r.data.items) ? r.data.items : [];
      paintPresets();
    });
  }

  function closeSide() {
    if (!S) return;
    const opener = S.opener;
    recSeq += 1;
    S.side = null; S.rid = ''; S.opener = null;
    paintSide(); markChips();
    if (opener && opener.isConnected && opener.focus) opener.focus();
  }

  function openRecord(rid, qid, opener) {
    if (!S || !rid) return;
    const st = S, my = ++recSeq;
    const turn = S.turns.filter(function (t) { return t.resp && str(t.resp.query_id) === qid; })[0];
    const terms = turn ? archive.terms(turn.q) : [];
    S.rid = rid; S.opener = opener || null;
    S.side = { state: 'loading', text: '' };
    paintSide(); markChips();
    msg('', false);
    api('GET', '/archive/records/' + encodeURIComponent(rid) + (qid ? '?query_id=' + encodeURIComponent(qid) : ''), archive.BTN.cite).then(function (r) {
      if (S !== st || my !== recSeq) return;
      if (r.ok && r.data && r.data.record) st.side = { state: 'ok', d: r.data, terms: terms };
      else st.side = { state: 'err', text: archive.errorText(r.status, archive.errCode(r.data)) };
      paintSide();
      const h = el('ar-side-h');
      if (h && h.focus) h.focus();
    });
  }

  function openDetail() {
    if (!S || !S.side || S.side.state !== 'ok') return;
    const t = archive.detailTarget(S.side.d.detail_link);
    if (!t) return;
    let ok = false;
    if (t.type === 'prep') ok = !!(root.prep && root.prep.openCase && root.prep.openCase(t.bid));
    else ok = !!(root.app && root.app.openNavItem && root.nav && root.app.openNavItem(root.nav.BOARD_ID));
    if (!ok) msg('기관 상세를 열 권한이 없습니다.', true);
  }

  function ask(button) {
    if (!S || S.sending) return;
    const input = el('ar-input');
    const q = input.value.trim();
    readFilters();
    if (!archive.canAsk({ text: q, sending: S.sending })) { syncSend(); return; }
    const fe = archive.filterError(S.f);
    if (fe) { fmsg(fe); return; }
    if (!serverOk()) { msg(archive.errorText(0, ''), true); return; }
    msg('', false); fmsg(''); live('');
    const st = S, my = ++seq;
    const body = archive.buildBody({ question: q, presetId: button === archive.BTN.preset ? S.presetId : '', institutionId: S.f.inst, kind: S.f.kind, dateFrom: S.f.from, dateTo: S.f.to });
    const turn = { q: q, resp: null };
    S.turns.push(turn);
    S.sending = true;
    input.value = '';
    if (S.side) { recSeq += 1; S.side = null; S.rid = ''; S.opener = null; paintSide(); }
    paintLog(); syncSend();
    api('POST', '/archive/search', button, body).then(function (r) {
      if (S !== st) return;
      if (my !== seq) return;   // [새 대화]·화면 해제로 무효가 된 옛 응답은 sending·화면을 건드리지 않는다(sending 은 마지막 요청만 쥔다)
      st.sending = false;
      if (r.ok && r.data && r.data.answer) {
        turn.resp = r.data;
        st.qid = str(r.data.query_id);
        st.demo = !!r.data.demo;
        paintBand(); paintLog(); paintHist(); syncSend();
        live(archive.liveText(r.data));
        loadHist();
      } else {
        st.turns.splice(st.turns.indexOf(turn), 1);   // 낙관적으로 그린 질문을 되돌린다
        paintLog();
        if (!input.value) input.value = q;             // 쓰던 글을 입력칸에 되돌린다
        report(r.status, archive.errCode(r.data), 'search');
        syncSend();
      }
    });
  }

  function openQuery(qid) {
    if (!S || !qid || S.sending) return;
    const st = S, my = ++seq;
    msg('', false); fmsg(''); live('');
    api('GET', '/archive/queries/' + encodeURIComponent(qid), archive.BTN.histOpen).then(function (r) {
      if (S !== st || my !== seq) return;
      if (!(r.ok && r.data && r.data.answer)) { report(r.status, archive.errCode(r.data), 'history'); return; }
      st.turns = [{ q: str(r.data.question), resp: r.data }];
      st.qid = str(r.data.query_id || qid);
      st.demo = !!r.data.demo;
      st.f = archive.filtersFrom(r.data.filters);
      if (st.side) { recSeq += 1; st.side = null; st.rid = ''; st.opener = null; paintSide(); }
      paintFilters(); paintBand(); paintLog(); paintHist(); syncSend();
    });
  }

  function newChat() {
    if (!S) return;
    seq += 1; recSeq += 1;
    S.turns = []; S.qid = ''; S.demo = false; S.sending = false; S.side = null; S.rid = ''; S.opener = null; S.presetId = '';
    const i = el('ar-input'); if (i) i.value = '';
    msg('', false); fmsg(''); live('');
    paintSide(); paintBand(); paintLog(); paintHist(); syncSend();
    loadPresets(archive.BTN.newChat);
    if (i && i.focus) i.focus();
  }

  function wire() {
    const app = el('ar-app');
    if (!app || app.dataset.wired) return;
    app.dataset.wired = '1';
    app.addEventListener('click', function (e) {
      const t = e.target && e.target.closest ? e.target : null;
      if (!t) return;
      const chip = t.closest('.ar-chip');
      if (chip) {
        if (S && S.side && S.rid === chip.getAttribute('data-rid')) closeSide();   // 같은 칩을 다시 누르면 닫는다
        else openRecord(chip.getAttribute('data-rid'), chip.getAttribute('data-qid') || '', chip);
        return;
      }
      const hi = t.closest('.ar-hi');
      if (hi) { openQuery(hi.getAttribute('data-qid')); return; }
      const pre = t.closest('.ar-pre');
      if (pre && S && !S.sending) {
        S.presetId = pre.getAttribute('data-pid') || '';
        el('ar-input').value = pre.getAttribute('data-q') || '';
        ask(archive.BTN.preset);
        return;
      }
      const act = t.closest('[data-act]');
      if (!act) return;
      const a = act.getAttribute('data-act');
      if (a === 'new') newChat();
      else if (a === 'close') closeSide();
      else if (a === 'reload-hist') loadHist();
      else if (a === 'detail') openDetail();
    });
    app.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && S && S.side && e.target && e.target.closest && e.target.closest('#ar-side')) { closeSide(); return; }
      if (e.target && e.target.id === 'ar-input' && e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); ask(archive.BTN.ask); }   // Enter 전송 / Shift+Enter 줄바꿈
    });
    app.addEventListener('input', function (e) {
      if (e.target && e.target.id === 'ar-input') {
        if (S && S.presetId) S.presetId = '';   // 예시 질문을 고쳐 쓰면 더는 예시가 아니다
        syncSend();
      }
    });
    app.addEventListener('change', function (e) { if (e.target && /^ar-(inst|kind|from|to)$/.test(e.target.id || '')) readFilters(); });
    const form = el('ar-form');
    if (form) form.addEventListener('submit', function (e) { e.preventDefault(); ask(archive.BTN.ask); });
  }

  archive.mount = function () {
    if (typeof document === 'undefined' || !el('ar-app')) return;
    const who = whoNow();
    const isNew = !S || S.who !== who;
    if (isNew) {   // 다른 사람으로 바뀌었으면 앞 사람의 질문·답·패널을 버린다
      S = freshState(who);
      const i = el('ar-input'); if (i) i.value = '';
      recSeq += 1; seq += 1;
      fmsg(''); live('');
    }
    wire();
    paintFilters(); paintBand(); paintLog(); paintHist(); paintPresets(); paintSide(); syncSend();
    if (!serverOk()) { msg('서버에 연결된 상태에서만 쓸 수 있습니다.', true); return; }
    msg('', false);
    loadHist();
    if (isNew || !S.presets.length) loadPresets(archive.BTN.newChat);
  };
  // 다른 탭으로 옮길 때: 날아가는 요청·패널 열기만 무효로 만들고 대화·패널·DOM 은 그대로 둔다(돌아오면 이어 보인다).
  // 사람이 바뀌었으면 mount 의 전환 감지가 폐기한다. 로그아웃·계정 전환은 forget 이 비운다.
  archive.unmount = function () {
    seq += 1; recSeq += 1;
    if (!S) return;
    // 무효가 된 요청은 sending·'찾는 중' 줄·'불러오는 중' 패널을 풀어 주지 못하므로 여기서 거둔다(돌아와 멈춘 채로 보이지 않게).
    S.sending = false;
    S.turns = S.turns.filter(function (t) { return !!t.resp; });
    if (S.side && S.side.state === 'loading') { S.side = null; S.rid = ''; S.opener = null; }
  };
  // 로그아웃·계정 전환: 앞 사람의 질문·답·패널을 상태와 숨은 DOM 에서 모두 거두고, 날아가는 요청·패널 열기는 무효로 만든다.
  archive.forget = function () {
    seq += 1; recSeq += 1;
    S = null;
    ['ar-log', 'ar-side', 'ar-hist', 'ar-presets', 'ar-filters'].forEach(function (id) { const n = el(id); if (n) n.innerHTML = ''; });
    const side = el('ar-side'); if (side) side.hidden = true;
    const app = el('ar-app'); if (app && app.classList) app.classList.remove('has-side');
    const band = el('ar-band'); if (band) { band.textContent = ''; band.hidden = true; }
    const i = el('ar-input'); if (i) i.value = '';
    const b = el('ar-send'); if (b) b.disabled = true;
    fmsg(''); live('');
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = archive;
  else root.archive = archive;
})(typeof self !== 'undefined' ? self : this);
