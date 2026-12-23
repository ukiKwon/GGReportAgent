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
  archive.BTN = Object.freeze({ ask: 'ask', preset: 'preset', cite: 'cite_open', histList: 'history_list', histOpen: 'history_open', histHide: 'history_hide', newChat: 'new_chat' });
  archive.QUESTION_MAX = 300;   // 서버 BAD_QUESTION 경계(1~300자)
  archive.NOT_FOUND_TEXT = '기록에서 찾지 못했습니다.';
  archive.HIDDEN_TEXT = '찾을 수 없습니다. 기록이 없거나 지금 열 수 없는 기록입니다.';   // 권한 밖·없음·기능 꺼짐 모두 같은 문구(없는 것처럼)

  const KIND_LABEL = { MEMO: '담당자 메모', MINUTES: '이사회 회의록', SELECTION: '선정 현황', PLAN: '사업계획', ATTEND: '주요 일정·참석 현황' };
  archive.KIND_LABEL = Object.freeze(KIND_LABEL);
  // 단계 이름표(서버 stage_cd) — exechome.STEP_LABEL 과 같은 말. 모르는 코드는 보이지 않는다(지어내지 않는다).
  const STAGE_LABEL = { START: '담당자 지정', NOTICE_CHECK: '입찰공고확인', INST_ANALYSIS: '기관 정보 분석', PROFIT: '수익성분석', FIN_COMMITTEE: '금리승인',
    RATE_PRE: '금리 승인', BIZ_COMMITTEE: '출연금심의위원회', BOARD: '이사회', PROPOSAL: '제안서', PRESENT_DOC: '발표자료', SUBMIT_DOCS: '제출서류',
    SUBMIT_APPR: '제안서 품의', PROPOSAL_SUBMIT: '제안서 제출', PT: '제안발표(PT)', RESULT: '결과발표', PRIORITY_NEGO: '우선협상', AGREE_LEGAL: '협약서',
    CONTRACT_APPR: '협약체결품의', AFTER_CARE: '사후 관리', CEREMONY: '협약식' };
  // AI 답이 실패해 발췌로 대신한 이유 → 상단 띠 문구(굵은 말 + 설명). DEMO_HIDDEN 등은 알리지 않는다(없는 코드).
  // LLM_OFF(운영이 AI 를 일부러 꺼 둔 상태)만 주황 없는 기본 띠(plain) — 늘 꺼진 상태를 고장처럼 보이게 하지 않는다(사용자 12-21 R5-OFF=B).
  const NO_AI = { head: 'AI 답 없음', text: 'AI 답을 받지 못해 기록 발췌로 답했습니다.' };
  const AI_STATUS = {
    LLM_OFF: { head: 'AI 꺼짐', text: 'AI 답 기능이 꺼져 있어 기록 발췌로 답했습니다.', plain: true },
    LLM_UNREACHABLE: NO_AI,
    LLM_MODEL_MISSING: NO_AI,
    LLM_MODEL_DENIED: NO_AI,
    LLM_BUSY: { head: 'AI 답 대기', text: '다른 요청을 처리하는 중이라 기록 발췌로 답했습니다. 잠시 뒤 다시 물어보세요.' },
    LLM_TIMEOUT: { head: 'AI 답 시간 초과', text: 'AI 답이 늦어 기록에서 그대로 옮긴 답을 보여 드립니다. 잠시 뒤 같은 질문을 다시 해 보세요.' },
    LLM_ERROR: { head: 'AI 연결 오류', text: '기록 발췌로 답했습니다. 계속되면 관리자에게 알려 주세요.' },
    UNGROUNDED: { head: 'AI 답 보류', text: 'AI 답 문장을 기록에서 확인하지 못해 기록 발췌로 답했습니다.' }
  };

  const has = function (o, k) { return Object.prototype.hasOwnProperty.call(o, k); };
  // 공용 부품(태그·클릭 복사 단추) — 브라우저는 전역, node 시험은 require.
  function sm() {
    if (root.srcmark) return root.srcmark;
    try { return typeof require === 'function' ? require('./srcmark.js') : null; } catch (e) { return null; }
  }
  function safeUrl(u) {
    const lg = root.logic || (function () { try { return typeof require === 'function' ? require('./logic.js') : null; } catch (e) { return null; } })();
    return lg && lg.safeHttpUrl ? lg.safeHttpUrl(u) : null;
  }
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
    if (!st || st.sending || st.aiBusy) return false;   // aiBusy: AI 가 답을 쓰는 동안(폴링 중)은 새 질문을 보내지 않는다
    const n = str(st.text).trim().length;
    return n >= 1 && n <= archive.QUESTION_MAX;
  };

  // 요청 본문. 기관·종류·기간은 서버가 질문 문장에서 읽는다(사용자 12-20 — 거르기 칸 없음) — 질문과 예시 질문 번호만 싣는다.
  archive.buildBody = function (f) {
    const x = f || {};
    const b = { question: str(x.question).trim() };
    if (x.presetId) b.preset_id = String(x.presetId);
    // 직전 턴의 질의 id(follow_of) — 서버가 30분 안이면 이어받는다. 후보 단추로 골랐을 때만 기관 id 도 싣는다.
    if (x.followOf) {
      b.follow_of = String(x.followOf);
      if (x.followInstitutionId) b.follow_institution_id = String(x.followInstitutionId);
    }
    return b;
  };

  // 마지막 턴의 query_id(모든 모드·다시 연 턴 포함). 답이 아직 없거나 대화가 비었으면(예시 질문 단추·[새 대화] 직후 포함) ''.
  archive.followOf = function (turns) {
    const list = Array.isArray(turns) ? turns : [];
    const last = list[list.length - 1];
    if (!last || !last.resp) return '';
    return str(last.resp.query_id);
  };
  // 서버 최소 질문 간격(2초) — 되물음 응답 직후의 단추 클릭은 남은 시간만큼 늦춰 보낸다(ms, 0 이상).
  archive.CLARIFY_GAP_MS = 2000;
  archive.clarifyDelay = function (doneAt, now) {
    if (!(doneAt > 0)) return 0;
    return Math.max(0, Math.min(archive.CLARIFY_GAP_MS, archive.CLARIFY_GAP_MS - (now - doneAt)));
  };
  archive.CLARIFY_MAX = 5;
  archive.CLARIFY_LIVE = '어느 기관인지 되물었습니다';
  archive.CLARIFY_LIVE_NONE = '기관 이름을 적어 주세요';
  archive.CLARIFY_TEXT = '어느 기관인가요?';
  archive.CLARIFY_LABEL = '기록이 있는 기관';
  archive.CLARIFY_HINT = '목록에 없으면 아래 칸에 기관 이름을 적어 주세요';
  // 입력칸 예시 글 — 기본은 index.html 의 placeholder 와 같아야 한다. 되묻는 동안(마지막 턴이 이 화면에서 받은 CLARIFY)만 교체한다(R3·R6).
  archive.PLACEHOLDER = '예: 작년 국민연금공단 금고 은행 (Enter 전송, Shift+Enter 줄바꿈)';
  archive.CLARIFY_PLACEHOLDER = '기관 이름을 적어 주세요 (예: 국민연금공단)';
  archive.placeholderFor = function (turns, off) {
    const list = Array.isArray(turns) ? turns : [];
    const last = list[list.length - 1];
    const clarify = !off && last && !last.reopened && last.resp && last.resp.answer && last.resp.answer.mode === 'CLARIFY';
    return clarify ? archive.CLARIFY_PLACEHOLDER : archive.PLACEHOLDER;
  };
  function candRows(resp) {
    const c = resp && resp.clarify && Array.isArray(resp.clarify.candidates) ? resp.clarify.candidates : [];
    return c.filter(function (x) { return x && x.institution_id && str(x.institution_name).trim(); }).slice(0, archive.CLARIFY_MAX);
  }
  // 후보 기관 단추 — 이름은 esc. 기존 예시 질문 단추 모양(ar-pre)을 쓰고 ar-pick 으로 구분한다. 되묻는 턴이 끝난 뒤(noPick)에는 그리지 않는다. 후보가 1곳이어도 단추, 0곳이면 없음.
  archive.candidatesHtml = function (resp, noPick) {
    if (noPick) return '';
    const rows = candRows(resp);
    if (!rows.length) return '';
    return '<div class="ar-pk" role="group" aria-label="기관 고르기"><span class="ar-pl">' + esc(archive.CLARIFY_LABEL) + '</span>' + rows.map(function (x) {
      return '<button type="button" class="ar-pre ar-pick" data-inst="' + esc(x.institution_id) + '" data-name="' + esc(x.institution_name) + '">' + esc(x.institution_name) + '</button>';
    }).join('') + '</div><p class="ar-ph">' + esc(archive.CLARIFY_HINT) + '</p>';
  };
  // 이어받음·만료 안내 — 질문 말풍선 아래 오른쪽 줄(서버 문장 그대로, esc). 질문 글은 바꾸지 않는다.
  archive.EXPIRED_TEXT = '앞 대화가 30분이 지나 새 질문으로 찾았습니다.';
  archive.followNoteHtml = function (resp) {
    const r = resp || {};
    const out = [];
    if (r.follow_status === 'EXPIRED') out.push(archive.EXPIRED_TEXT);
    // 후보 단추로 고른 경우(CLARIFY_PICK)는 이 줄을 그리지 않는다 — 해석 한 줄이 같은 사실을 말한다.
    const pick = r.inherited && typeof r.inherited === 'object' && r.inherited.kind === 'CLARIFY_PICK';
    const m = r.inherited && typeof r.inherited === 'object' && !pick ? str(r.inherited.message).trim() : '';
    if (m) out.push(m);
    return out.map(function (t) { return '<p class="ar-fw">' + esc(t) + '</p>'; }).join('');
  };
  // 질문에서 읽은 게 아니라 앞 질문에서 이어받은 조건 이름표 — 후보 단추로 고른 기관(CLARIFY_PICK)은 사용자가 방금 고른 것이라 제외.
  archive.inheritedDims = function (resp) {
    const h = resp && resp.inherited;
    if (!h || typeof h !== 'object' || h.kind !== 'CONTEXT' || !Array.isArray(h.dims)) return [];
    const map = { institution: '기관', kinds: '종류', period: '기간' };
    return h.dims.map(function (d) { return has(map, d) ? map[d] : ''; }).filter(Boolean);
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
  const AI_BASIS = ', AI 추정 근거';   // [AI 추정] 기록을 인용한 칩의 title·aria-label 끝(칩 안에는 태그를 넣지 않는다 — 파랑 위 파랑)
  // withInst: 답 출처가 여러 기관이거나 질문에서 기관을 못 읽었을 때 메모·회의록 칩 글 앞에 기관 이름을 붙인다(작성자는 title 로).
  archive.chipLabel = function (c, withInst) {
    const x = c || {};
    const k = x.kind;
    if (k === 'SELECTION' || k === 'ATTEND') return archive.kindLabel(k) + ' · ' + str(x.date);   // 선정 현황의 출처 종류(author)는 칩 글이 아니라 title 로
    if (k === 'PLAN') return archive.kindLabel(k) + ' · ' + (str(x.label).trim() ? clip(x.label, 14) : str(x.date));
    if (withInst && str(x.institution_name)) return str(x.institution_name) + ' · ' + archive.kindLabel(k) + ' · ' + str(x.date);
    return archive.kindLabel(k) + ' · ' + str(x.date) + (x.author ? ' · ' + str(x.author) : '');
  };
  archive.chipTitle = function (c, withInst) {
    const x = c || {};
    const parts = [x.label, x.institution_name, archive.stageLabel(x.stage_cd), x.team, x.kind === 'SELECTION' || (withInst && x.kind !== 'PLAN' && x.kind !== 'ATTEND') ? x.author : ''].map(str).filter(Boolean);
    return (parts.length ? parts.join(' · ') + ' — ' : '') + '눌러서 원문 보기' + (x.ai_estimate ? AI_BASIS : '');
  };
  // 이 답에서 기관 이름을 칩에 붙일지: 출처 기관이 2종 이상이거나 질문에서 기관을 읽지 못한 경우.
  function instNone(it) {
    if (!it || typeof it !== 'object' || Array.isArray(it)) return false;
    const src = it.source && typeof it.source === 'object' ? it.source : {};
    return !(src.institution && src.institution !== 'NONE' && Array.isArray(it.institutions) && it.institutions.length);
  }
  archive.chipsWithInst = function (resp) {
    const r = resp || {};
    const ids = Object.create(null);
    (Array.isArray(r.citations) ? r.citations : []).forEach(function (c) { if (c && c.institution_id != null) ids[String(c.institution_id)] = 1; });
    return Object.keys(ids).length >= 2 || instNone(r.intent);
  };
  // short: 표·인용 안 칩 — 글자는 '원문'(어느 기록인지는 같은 줄의 날짜·출처가 말한다), 낭독 이름에는 기록 이름을 붙인다.
  function chipHtml(c, queryId, openRid, withInst, short) {
    const on = openRid && str(c.id) === openRid ? ' on' : '';
    const label = short ? '원문' : archive.chipLabel(c, withInst);
    const aria = short ? archive.chipLabel(c, withInst) + ' 원문 보기' + (c.ai_estimate ? AI_BASIS : '') : (c.ai_estimate ? archive.chipLabel(c, withInst) + AI_BASIS : '');
    return '<button type="button" class="ar-chip' + on + '" data-rid="' + esc(c.id) + '" data-qid="' + esc(queryId) + '" title="' + esc(archive.chipTitle(c, withInst)) + '"' +
      (aria ? ' aria-label="' + esc(aria) + '"' : '') +
      ' aria-controls="ar-side" aria-expanded="' + (on ? 'true' : 'false') + '">' + esc(label) + '</button>';
  }

  // '바뀐 이유' 틀 — 서버가 format 과 sections 를 함께 낸 답만. 아니면 지금처럼 sentences 로 그린다.
  function isChangeReason(a) {
    return !!a && a.format === 'CHANGE_REASON' && Array.isArray(a.sections) && a.sections.length > 0;
  }
  archive.isChangeReason = isChangeReason;

  // 답 머리 이름표(문장 아님). 발췌 → '기록 발췌', AI 답 → 'AI 요약'(모델명은 title). 미리 만든 예시 답(DEMO)·못 찾음은 두지 않는다(null).
  archive.modeTag = function (resp) {
    const a = (resp && resp.answer) || {};
    if (a.mode === 'CLARIFY') return null;   // 되물음에는 이름표가 없다
    if (isChangeReason(a)) return null;      // 바뀐 이유 답은 '기록 발췌' 이름표를 두지 않는다(절 제목이 이름표 몫)
    if (!(Array.isArray(a.sentences) && a.sentences.length)) return null;
    if (a.mode === 'LLM') return { text: 'AI 요약', aria: 'AI가 기록을 요약한 답, 출처를 눌러 원문을 확인하세요', title: str(a.model) };
    if (a.mode === 'EXTRACT') return { text: '기록 발췌', aria: '기록에서 그대로 옮긴 답', title: '' };
    return null;
  };
  // 서버가 보낸 해석 문장(템플릿 글, 화면이 짓지 않는다). 없으면 ''.
  function interpOf(resp) {
    const a = (resp && resp.answer) || {};
    return typeof a.interpretation === 'string' ? a.interpretation.trim() : '';
  }
  // 이름표 줄 — 이름표·[AI 추정] 태그 오른쪽에 해석 줄(.ar-rd)을 이어 붙인다. 태그가 없으면 해석 줄이 맨 앞. 둘 다 없으면 ''.
  function modeTagHtml(resp) {
    const m = archive.modeTag(resp);
    const rd = interpOf(resp);
    if (!m && !rd) return '';
    const a = (resp && resp.answer) || {};
    const mk = sm();
    let head = '';
    if (m) {
      const est = a.mode === 'LLM' && a.ai_estimate_inputs === true ? ' ' + (mk ? mk.tagHtml('ai') : '<span class="tg tg-ai">AI 추정</span>') : '';   // 입력 중 [AI 추정] 기록이 섞였다
      head = '<span class="tg tg-mode" aria-label="' + esc(m.aria) + '"' + (m.title ? ' title="' + esc(m.title) + '"' : '') + '>' + esc(m.text) + '</span>' + est;
    }
    return '<p class="ar-mh">' + head + (rd ? (head ? ' ' : '') + '<span class="ar-rd">' + esc(rd) + '</span>' : '') + '</p>';
  }
  // 진행 중인 제안이 있는 기관 알림(서버 문장) — 해석 줄과 별도 줄.
  function noticeHtml(resp) {
    const a = (resp && resp.answer) || {};
    const n = typeof a.notice === 'string' ? a.notice.trim() : '';
    return n ? '<p class="ar-nt"><span class="ar-ntk">알림</span> ' + esc(n) + '</p>' : '';   // '알림' 글자로 색만 보고 알아야 하지 않게
  }

  // 상단 띠 — AI 가 켜졌는데 실패해 발췌로 대신한 답(LLM_BUSY·TIMEOUT·ERROR·UNGROUNDED)과 AI 를 못 쓴 답(LLM_OFF·UNREACHABLE·MODEL_MISSING·MODEL_DENIED). 그 밖은 null.
  archive.aiStatus = function (code) {
    const c = str(code);
    return has(AI_STATUS, c) ? AI_STATUS[c] : null;
  };
  archive.aiStatusHtml = function (code) {
    const s = archive.aiStatus(code);
    return s ? '<b>' + esc(s.head) + '</b> — ' + esc(s.text) : '';
  };

  // ── 질문 해석 칩 ─────────────────────────────────────────────────────
  // 서버가 질문에서 읽은 조건(intent). 누르는 부품이 아니다. source 가 NONE 인 차원은 그리지 않고, 0건이어도 보인다.
  // 반환: [{ k, plain, html, title }] — 칩 마크업과 낭독 문장이 같은 목록을 쓴다.
  // carried: 앞 질문에서 이어받은 차원 이름표(['기관','기간',…]) — 해당 칩 끝에 '(앞 질문)' 꼬리표.
  // clarify: 되묻는 단계(아직 찾기 전) — 기관 '(찾지 못함)' 대신 '(정하지 못함)'으로 보인다.
  // skipInst: 기관 칩을 그리지 않는다(종류·기간 등만). 옛 호출 intentHtml(it, true)도 같은 뜻으로 받는다.
  function intentItems(it, carried, clarify, skipInst) {
    if (!it || typeof it !== 'object') return [];
    const src = it.source && typeof it.source === 'object' ? it.source : {};
    const out = [];
    const insts = (Array.isArray(it.institutions) ? it.institutions : []).map(function (x) { return str(x && x.institution_name); }).filter(Boolean);
    const kinds = (Array.isArray(it.kinds) ? it.kinds : []).map(function (k) { return archive.kindLabel(k); });
    const own = function (s) { return s === 'FILTER' ? '직접 고른 조건' : ''; };
    const unmatched = str(it.unmatched_institution).trim();
    if (skipInst) { /* 기관 칩 없음 */ }
    else if (src.institution && src.institution !== 'NONE' && insts.length) out.push({ k: '기관', plain: insts.join(', '), html: esc(insts.join(', ')), title: own(src.institution) });
    else if (clarify && (unmatched || (it.source && typeof it.source === 'object'))) out.push({ k: '기관', plain: (unmatched ? unmatched + ' ' : '') + '(정하지 못함)', html: (unmatched ? esc(unmatched) + ' ' : '') + '<span class="x">(정하지 못함)</span>', title: '' });
    else if (unmatched) out.push({ k: '기관', plain: unmatched + ' (찾지 못함)', html: esc(unmatched) + ' <span class="x">(찾지 못함)</span>', title: '' });
    else if (it.source && typeof it.source === 'object') out.push({ k: '기관', plain: '전체', html: '<span class="x">전체</span>', title: '' });   // 기관을 못 읽었으면 전체에서 찾았다고 알린다
    if (it.kinds_relaxed) {
      out.push({ k: '종류', plain: '전체 (' + kinds.join(', ') + '에는 없음)', html: '전체 <span class="x">(' + esc(kinds.join(', ')) + '에는 없음)</span>', title: '' });
    } else if (src.kinds && src.kinds !== 'NONE' && kinds.length) {
      out.push({ k: '종류', plain: kinds.join(', '), html: esc(kinds.join(', ')), title: own(src.kinds) });
    }
    if (src.period && src.period !== 'NONE' && (it.date_from || it.date_to)) {
      const range = str(it.date_from) + ' ~ ' + str(it.date_to);
      const label = str(it.period_label);
      out.push({ k: '기간', plain: label || range, html: label ? esc(label) : '<span class="d">' + esc(range) + '</span>', title: own(src.period) || range });
    }
    if (it.browse) out.push({ k: '정렬', plain: '최근 순', html: '최근 순', title: '' });
    // 서버 응답의 it.terms(낱말)는 화면에 그리지 않는다(2026-12-21 사용자 결정) — 낱말 칩과 그 '(찾지 못함)' 꼬리 없음.
    const cr = Array.isArray(carried) ? carried : [];
    out.forEach(function (i) {
      if (cr.indexOf(i.k) < 0) return;
      i.plain += ' (앞 질문)';
      i.html += ' <span class="x">(앞 질문)</span>';
      i.title = '앞 질문에서 이어받은 조건';
    });
    return out;
  }
  archive.intentHtml = function (it, carried, clarify) {
    const items = intentItems(it, carried === true ? [] : carried, clarify === true, carried === true);
    if (!items.length) return '';
    return '<ul class="ar-it" aria-label="질문을 알아들은 조건">' + items.map(function (i) {
      return '<li' + (i.title ? ' title="' + esc(i.title) + '"' : '') + '><span class="k">' + esc(i.k) + '</span> ' + i.html + '</li>';
    }).join('') + '</ul>';
  };

  // 권한을 통과한 기록만 센 값이다. 권한 밖 기록의 수는 어디에도 없다.
  archive.countsText = function (resp) {
    if (resp && resp.answer && (resp.answer.mode === 'CLARIFY' || resp.answer.mode === 'NO_HISTORY')) return '';   // 되물음·이력 없음에는 건수 줄이 없다
    const c = resp && resp.counts;
    if (!c || typeof c.records !== 'number' || c.records <= 0 || !(Number(c.matched) > 0)) return '';   // 0건이면 '찾지 못했습니다' 아래에 건수 줄을 겹치지 않는다
    let t;
    if (resp.intent && resp.intent.browse) {
      let shown = Number(c.shown);
      if (!(shown >= 0) || c.shown == null) {   // 서버가 shown 을 안 보내면 답에 실린 출처 수
        const ids = Object.create(null);
        ((resp.answer && resp.answer.sentences) || []).forEach(function (s) { (Array.isArray(s && s.cite_ids) ? s.cite_ids : []).forEach(function (id) { ids[String(id)] = 1; }); });
        shown = Object.keys(ids).length;
      }
      t = '최근 순 ' + shown + '건 (전체 ' + (Number(c.matched) || 0) + '건)';
    } else if (c.shown != null && Number(c.shown) >= 0 && Number(c.shown) !== Number(c.matched)) {
      t = '기록 ' + (Number(c.matched) || 0) + '건 중 ' + Number(c.shown) + '건을 보여 드립니다.';
    } else {
      t = '기록 ' + c.records + '건 중 ' + (Number(c.matched) || 0) + '건에서 찾았습니다.';
    }
    if (resp.truncated) t += ' 찾은 기록이 많아 앞의 일부만 썼습니다.';
    return t;
  };

  // 화면 낭독기용 한 줄(숨은 상태 줄). 답 본문은 읽히지 않으므로 도착 사실과 출처 수만 알린다.
  archive.liveText = function (resp) {
    const r = resp || {};
    const a = r.answer || {};
    if (a.mode === 'CLARIFY') {
      const n = candRows(r).length;
      return n ? archive.CLARIFY_LIVE + ', 후보 ' + n + '곳' : archive.CLARIFY_LIVE_NONE;
    }
    if (a.mode === 'NO_HISTORY') return str(a.message).trim() || archive.NO_HISTORY_TEXT;
    const rd = interpOf(r);   // 해석 줄이 있으면 '조건 …' 꼬리 대신 그 문장을 읽는다
    const cond = intentItems(r.intent).map(function (i) { return i.k + ' ' + i.plain; }).join(', ');
    const tail = rd ? '. ' + rd : cond ? ', 조건 ' + cond : '';
    if (isChangeReason(a)) return '답이 도착했습니다, 출처 ' + crCiteIds(a).length + '개' + tail;
    if (!(Array.isArray(a.sentences) && a.sentences.length)) return '기록에서 찾지 못했습니다' + (tail || '.');
    const ids = Object.create(null);
    a.sentences.forEach(function (s) { (Array.isArray(s && s.cite_ids) ? s.cite_ids : []).forEach(function (id) { ids[String(id)] = 1; }); });
    return '답이 도착했습니다, 출처 ' + Object.keys(ids).length + '개' + tail;
  };
  archive.NO_HISTORY_TEXT = '제안 준비 이력을 찾지 못했습니다.';

  // 답 문장 본문 — 서버 글은 모두 esc 를 거친다(srcmark.textHtml). 옛 [AI 추정] 계열 표시는 파란 태그로, 주소는 글자 그대로(copy:false).
  // 근거가 [AI 추정]인 문장(ai_estimate)은 맨 앞에 태그 하나. 본문에 이미 태그가 있으면 더하지 않는다(한 문장에 태그 하나).
  function sentenceHtml(s) {
    const m = sm();
    const text = s && s.text;
    const body = m ? m.textHtml(text, { copy: false }) : esc(text);
    const lead = s && s.ai_estimate && body.indexOf('tg-ai') < 0 ? (m ? m.tagHtml('ai') : '<span class="tg tg-ai">AI 추정</span>') + ' ' : '';
    return lead + body;
  }

  // ── 바뀐 이유 답(format CHANGE_REASON) ────────────────────────────────
  // 절 목록 → 절 제목(h4) + 줄(SUMMARY 문장·QUOTE 인용·NOTE 보조 문단) 또는 근거 표.
  // 근거는 날짜순 세로 흐름(.cr-tl, 시안 B안)이 본문이고, 같은 기록의 표(.cr-tbl)는 details 로 접어 둔다. 행이 없으면 표(머리줄 + 빈 행 1줄)만.
  function crCiteIds(a) {
    const ids = Object.create(null);
    const add = function (v) { (Array.isArray(v) ? v : []).forEach(function (id) { ids[String(id)] = 1; }); };
    (Array.isArray(a && a.sections) ? a.sections : []).forEach(function (sec) {
      ((sec && sec.lines) || []).forEach(function (l) { add(l && l.cite_ids); });
      ((sec && sec.table && sec.table.rows) || []).forEach(function (rw) { add(rw && rw.cite_ids); });
    });
    return Object.keys(ids);
  }
  function crChips(ids, byId, queryId, openRid, withInst, short) {
    const seen = Object.create(null);
    let out = '';
    (Array.isArray(ids) ? ids : []).forEach(function (id) {
      const k = String(id);
      const c = byId[k];
      if (!c || seen[k]) return;
      seen[k] = 1;
      out += chipHtml(c, queryId, openRid, withInst, short);
    });
    return out;
  }
  // '출처 · 소제목' → 출처 + 작은 글 소제목.
  function crSrc(v) {
    const t = str(v);
    const i = t.indexOf(' · ');
    return i < 0 ? esc(t) : esc(t.slice(0, i)) + '<small>' + esc(t.slice(i + 3)) + '</small>';
  }
  function crLinesHtml(lines, ctx) {
    let html = '';
    let qs = '';
    const flush = function () {
      if (qs) html += '<p class="cr-rk">기록된 사유</p><ul class="cr-qs" aria-label="기록된 사유">' + qs + '</ul>';
      qs = '';
    };
    (Array.isArray(lines) ? lines : []).forEach(function (l) {
      if (!l || typeof l !== 'object') return;
      const chips = crChips(l.cite_ids, ctx.byId, ctx.qid, ctx.openRid, ctx.withInst, l.type === 'QUOTE');
      if (l.type === 'QUOTE') {
        const m = /^\((\d{4}-\d{2}-\d{2})\)\s*/.exec(str(l.text));
        const date = m ? m[1] : '';
        const body = m ? str(l.text).slice(m[0].length) : str(l.text);
        qs += '<li class="cr-qi">' + (date ? '<time class="cr-d" datetime="' + esc(date) + '">' + esc(date) + '</time>' : '<span class="cr-d"></span>') +
          '<blockquote class="cr-q"><q>' + esc(body) + '</q>' + (chips ? ' ' + chips : '') + '</blockquote></li>';
        return;
      }
      flush();
      if (l.type === 'NOTE') { html += '<p class="cr-note">' + esc(l.text) + '</p>'; return; }
      const mdl = str(l.model).trim();   // 폴링으로 끼운 AI 요약 줄만 모델명을 가진다(서버 동기 줄은 없음 → title 없음, 기존 그대로)
      const tag = l.ai_generated ? '<span class="tg tg-mode" aria-label="AI가 기록을 요약한 문장, 출처를 눌러 원문을 확인하세요"' + (mdl ? ' title="' + esc(mdl) + '"' : '') + '>AI 요약</span>' : '';
      html += '<p class="cr-sum">' + tag + sentenceHtml(l) + (chips ? ' <span class="ar-chips">' + chips + '</span>' : '') + '</p>' +
        (typeof l.ai_wait_ms === 'number' ? archive.aiPendingHtml(l.ai_wait_ms) : '');   // 대기 줄은 요약 줄 바로 아래(기존 .ar-aiw)
    });
    flush();
    return html;
  }
  // 값 문자열 앞의 갈래 낱말(신청·승인·본안·참고안)은 보조 글자색(.q)으로, 숫자는 그대로. ', ' 로 이어진 조각마다 따로 떼고, 못 떼면 조각 통째로.
  function crVal(v) {
    return str(v).split(/,\s+/).map(function (seg) {
      const m = /^(신청|승인|본안|참고안)\s+(\S[\s\S]*)$/.exec(seg);
      return m ? '<span class="q">' + esc(m[1]) + '</span> ' + esc(m[2]) : esc(seg);
    }).join(', ');
  }
  // 바뀐 행 표식 글자 — 서버가 준 change_label 만 쓴다(없거나 null 이면 표식·강조 없음).
  function crLabel(r) { return r && typeof r.change_label === 'string' ? r.change_label.trim() : ''; }
  function crTableHtml(t, ctx) {
    const tb = t && typeof t === 'object' ? t : {};
    const cols = Array.isArray(tb.columns) ? tb.columns : [];
    const label = function (key, dflt) {
      const c = cols.filter(function (x) { return x && x.key === key; })[0];
      const lb = c && str(c.label).trim() ? str(c.label).trim() : dflt;
      return key === 'excerpt' && lb === '내용' ? '내용 발췌' : lb;
    };
    const rows = (Array.isArray(tb.rows) ? tb.rows : []).filter(function (r) { return r && typeof r === 'object'; });
    const caption = str(tb.caption).trim() || (rows.length ? '근거 기록 ' + rows.length + '건, 오래된 날짜부터. 굵은 줄이 값이 바뀐 기록입니다.' : '근거 기록 0건');
    const head = '<thead><tr><th scope="col">' + esc(label('date', '날짜')) + '</th><th scope="col">' + esc(label('src', '출처')) + '</th><th scope="col">' + esc(label('value', '값')) +
      '</th><th scope="col">' + esc(label('excerpt', '내용 발췌')) + '</th><th scope="col">원문</th></tr></thead>';
    let body;
    if (!rows.length) {
      body = '<tbody><tr class="tb-empty"><td colspan="5">' + esc(str(tb.empty_text).trim() || '이 기관의 근거 기록이 없습니다.') + '</td></tr></tbody>';
      return '<table class="cr-tbl"><caption>' + esc(caption) + '</caption>' + head + body + '</table>';
    }
    body = '<tbody>' + rows.map(function (r) {
      const c = r.cells && typeof r.cells === 'object' ? r.cells : {};
      const mk = crLabel(r);
      const chg = !!mk;
      const chips = crChips(r.cite_ids, ctx.byId, ctx.qid, ctx.openRid, ctx.withInst, true);
      return '<tr' + (chg ? ' class="is-chg"' : '') + '><th scope="row">' + esc(c.date) + '</th><td class="c-src">' + crSrc(c.src) + '</td>' +
        '<td class="c-v"><span class="vl">' + crVal(c.value) + '</span>' + (chg ? '<span class="cr-mk">' + esc(mk) + '</span>' : '') + '</td>' +
        '<td class="c-x">' + esc(c.excerpt) + '</td><td class="c-c">' + chips + '</td></tr>';
    }).join('') + '</tbody>';
    const tl = '<ol class="cr-tl" aria-label="' + esc(caption) + '">' + rows.map(function (r) {
      const c = r.cells && typeof r.cells === 'object' ? r.cells : {};
      const mk = crLabel(r);
      const chg = !!mk;
      const chips = crChips(r.cite_ids, ctx.byId, ctx.qid, ctx.openRid, ctx.withInst, true);
      return '<li class="cr-ti' + (chg ? ' is-chg' : '') + '"><span class="cr-dot" aria-hidden="true"></span><time class="cr-d" datetime="' + esc(c.date) + '">' + esc(c.date) + '</time>' +
        '<div class="cr-tb"><span class="cr-tv">' + (chg ? '<b>' + crVal(c.value) + '</b> <span class="cr-mk">' + esc(mk) + '</span>' : crVal(c.value)) + '</span>' +
        '<span class="cr-ts">' + esc(c.src) + '</span><span class="cr-tx">' + esc(c.excerpt) + '</span></div><span class="cr-tc">' + chips + '</span></li>';
    }).join('') + '</ol>';
    // B안: 날짜순 흐름이 본문, 같은 근거 표는 접어 둔다.
    return tl + '<details class="cr-fold"><summary>같은 기록을 표로 보기 (' + rows.length + '건)</summary><table class="cr-tbl"><caption>' + esc(caption) + '</caption>' + head + body + '</table></details>';
  }
  archive.changeReasonHtml = function (resp, openRid) {
    const r = resp || {};
    const a = r.answer || {};
    const byId = Object.create(null);
    (Array.isArray(r.citations) ? r.citations : []).forEach(function (c) { if (c && c.cite_id != null) byId[String(c.cite_id)] = c; });
    const ctx = { byId: byId, qid: r.query_id, openRid: openRid || '', withInst: archive.chipsWithInst(r) };
    return a.sections.map(function (sec) {
      if (!sec || typeof sec !== 'object') return '';
      const inner = sec.table ? crTableHtml(sec.table, ctx) : crLinesHtml(sec.lines, ctx);
      return '<section class="cr-sec"><h4 class="cr-h">' + esc(sec.title) + '</h4>' + inner + '</section>';
    }).join('');
  };

  // 답 한 덩이(문장 + 문장 끝 출처 칩 + 안내 줄). openRid = 지금 오른쪽 패널에 열려 있는 기록 id(칩 강조).
  archive.answerHtml = function (resp, openRid, noPick) {
    const r = resp || {};
    const a = r.answer || {};
    if (a.mode === 'CLARIFY') {
      // 첫 줄은 답해야 하는 물음이라 본문 색(.ar-cl). 사유(reason_text, 서버 글·사용자 낱말 포함 → esc)는 그 아래 흐린 줄.
      const why = r.clarify && typeof r.clarify.reason_text === 'string' ? r.clarify.reason_text.trim() : '';
      return '<p class="ar-cl">' + esc(a.message || archive.CLARIFY_TEXT) + '</p>' + (why ? '<p class="ar-rs">' + esc(why) + '</p>' : '') + archive.candidatesHtml(r, noPick);
    }
    if (a.mode === 'NO_HISTORY') return '<p class="ar-nf">' + esc(a.message || archive.NO_HISTORY_TEXT) + '</p>';   // 이름표·건수·해석·출처 칩 없음
    if (isChangeReason(a)) {
      const cr = archive.changeReasonHtml(r, openRid);
      const cnt0 = archive.countsText(r);
      return modeTagHtml(r) + noticeHtml(r) + cr + (cnt0 ? '<p class="ar-cnt">' + esc(cnt0) + '</p>' : '');
    }
    const byId = Object.create(null);
    (Array.isArray(r.citations) ? r.citations : []).forEach(function (c) { if (c && c.cite_id != null) byId[String(c.cite_id)] = c; });
    const sents = Array.isArray(a.sentences) ? a.sentences : [];
    const withInst = archive.chipsWithInst(r);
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
          chips += chipHtml(c, r.query_id, openRid || '', withInst);
        });
        return '<p class="ar-sent">' + sentenceHtml(s) + (chips ? ' <span class="ar-chips">' + chips + '</span>' : '') + '</p>';
      }).join('');
    }
    const cnt = archive.countsText(r);
    if (cnt) html += '<p class="ar-cnt">' + esc(cnt) + '</p>';
    return modeTagHtml(r) + noticeHtml(r) + html;
  };

  // ── 내 질문 기록 ────────────────────────────────────────────────────
  archive.historyRows = function (items) {
    return (Array.isArray(items) ? items : []).filter(function (i) { return i && i.query_id; }).map(function (i) {
      return { id: String(i.query_id), question: clip(i.question, 48), full: str(i.question), date: archive.kstDate(i.created_at), mode: str(i.mode) };
    });
  };
  // 'YYYY-MM-DD' 의 요일 한 글자. 문자열을 직접 풀어 UTC 로 계산해 시간대 영향이 없다. 형식·날짜가 틀리면 ''.
  archive.weekdayKo = function (s) {
    const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(typeof s === 'string' ? s : '');
    if (!m) return '';
    const y = +m[1], mo = +m[2], d = +m[3];
    const dt = new Date(Date.UTC(y, mo - 1, d));
    if (dt.getUTCFullYear() !== y || dt.getUTCMonth() !== mo - 1 || dt.getUTCDate() !== d) return '';
    return '일월화수목금토'.charAt(dt.getUTCDay());
  };
  // 질문 지우기 실패 문구(401·403 은 공통 문구, 그 밖은 짧은 한 줄)
  archive.hideErrorText = function (status) {
    if (status === 401 || status === 403) return archive.errorText(status, '', 'history');
    return '질문을 지우지 못했습니다. 잠시 뒤 다시 시도하세요.';
  };
  archive.histHtml = function (rows, activeId, state, sending) {
    let list;
    const off = state === 'off';   // 기능이 꺼져 있음(404) — 목록 자리는 비우고 [새 대화]는 막는다(안내 문구는 가운데 한 곳에만)
    if (off) list = '';
    else if (state === 'error') list = '<p class="ar-none">질문 기록을 불러오지 못했습니다.</p><button type="button" class="ar-retry" data-act="reload-hist">다시 불러오기</button>';
    else if (state === 'loading' && !(rows && rows.length)) list = '<p class="ar-none">불러오는 중…</p>';
    else if (!rows || !rows.length) list = '';   // 비어 있어도 '아직 질문이 없습니다' 문구는 보이지 않는다(12-22 사용자)
    else {
      // 날짜별 묶음: 최신 날짜가 위, 같은 날은 들어온 순서 유지, 날짜 없는 항목은 맨 아래 '날짜 없음'.
      const groups = [];
      const byDate = Object.create(null);
      rows.forEach(function (r) {
        const k = r.date || '';
        if (!byDate[k]) { byDate[k] = { date: k, rows: [] }; groups.push(byDate[k]); }
        byDate[k].rows.push(r);
      });
      groups.sort(function (a, b) {
        if (!a.date) return b.date ? 1 : 0;
        if (!b.date) return -1;
        return a.date < b.date ? 1 : (a.date > b.date ? -1 : 0);
      });
      list = groups.map(function (g) {
        const wd = archive.weekdayKo(g.date);
        return '<h4 class="ar-hdt">' + esc(g.date ? g.date + (wd ? ' (' + wd + ')' : '') : '날짜 없음') + '</h4><ul class="ar-hl">' + g.rows.map(function (r) {
          const on = activeId && r.id === activeId;
          return '<li class="ar-hli"><button type="button" class="ar-hi' + (on ? ' on' : '') + '" data-qid="' + esc(r.id) + '" title="' + esc(r.full) + '"' + (on ? ' aria-current="true"' : '') + '>' +
            '<span class="ar-hq">' + esc(r.question) + '</span></button>' +
            '<button type="button" class="ar-hx" data-hide="' + esc(r.id) + '" aria-label="이 질문을 내 기록에서 지우기" title="지우기"' + (sending ? ' disabled' : '') + '>✕</button></li>';
        }).join('') + '</ul>';
      }).join('');
    }
    return '<div class="ar-hh"><h3>내 질문 기록</h3><button type="button" class="ar-new" data-act="new"' + (off ? ' disabled' : '') + '>새 대화</button></div>' + list;
  };

  archive.presetsHtml = function (items) {
    const rows = (Array.isArray(items) ? items : []).filter(function (p) { return p && (p.preset_id || p.local) && p.question; });
    if (!rows.length) return '';
    return '<span class="ar-pl">대표 질문</span>' + rows.map(function (p) {
      return '<button type="button" class="ar-pre" data-pid="' + esc(p.preset_id || '') + '" data-q="' + esc(p.question) + '">' + esc(p.question) + '</button>';
    }).join('');
  };
  // 서버 대표 질문이 비었거나 실패했을 때 화면에 내장한 기본 대표 질문(번호 없음 — 서버로 preset_id 를 보내지 않는다).
  archive.FALLBACK_PRESETS = ['작년 국민연금공단 금고 은행', '국민연금공단 12월 9일 이사회 회의록', '국민연금공단 가산금리 바뀐 거지?', '국민연금공단 금고 배점표', '한국연구재단 올해 사업계획']
    .map(function (q) { return { local: true, question: q }; });

  // ── 오른쪽 패널 ─────────────────────────────────────────────────────
  // 기관 상세로 가는 길. 모르는 모양이면 null(단추를 그리지 않는다).
  archive.detailTarget = function (l) {
    if (!l || typeof l !== 'object') return null;
    if (l.screen === 'prep_detail' && l.bid_case_id) return { type: 'prep', bid: String(l.bid_case_id), step: str(l.step_cd) };
    if (l.screen === 'board_minutes' && l.minutes_id != null && l.minutes_id !== '') return { type: 'board', minutes: String(l.minutes_id) };
    if (l.screen === 'event_schedule' && l.bid_case_id && l.event_cd) return { type: 'event', bid: String(l.bid_case_id), ev: String(l.event_cd) };
    return null;
  };

  // dir 가 빈 글이면(사업계획) 앞/뒤 표시·날짜 없이 항목명만.
  function nbItem(dir, n) {
    const x = n || {};
    if (!dir) return '<li><span class="ar-nbt">' + esc(clip(x.label || x.item_label || x.text, 80)) + '</span></li>';
    return '<li><span class="ar-dir">' + dir + '</span> <span class="ar-d">' + esc(x.date) + '</span>' + (x.author ? ' ' + esc(x.author) : '') +
      '<span class="ar-nbt">' + esc(clip(x.text, 80)) + '</span></li>';
  }
  archive.panelHtml = function (d, terms, group) {
    const x = d || {};
    const rec = x.record || {};
    const who = [rec.author, rec.team].map(str).filter(Boolean).join(' · ');
    const stage = archive.stageLabel(x.stage_cd);
    const url = safeUrl(x.source_url);
    // 종류별 이름표. 출처 주소 줄만 따로 조립한 HTML(복사 단추)이고, 나머지 값은 모두 esc 를 거친다.
    let rows;
    if (x.kind === 'SELECTION') rows = [['기관', x.institution_name], ['약정', x.item_label], ['시작일', rec.date], ['출처', rec.author]];
    else if (x.kind === 'PLAN') rows = [['기관', x.institution_name], ['항목', x.item_label], ['확인일', rec.date]];
    else if (x.kind === 'ATTEND') rows = [['기관', x.institution_name], ['일자', rec.date], ['단계', stage]];
    else rows = [['기관', x.institution_name], ['작성일', rec.date], ['작성자', who], ['단계', stage], ['항목', x.item_label]];
    rows = rows.filter(function (r) { return str(r[1]).trim() !== ''; });
    const m = sm();
    const urlRow = url && m ? '<div><dt>출처 주소</dt><dd>' + m.srcBtnHtml(url, m.hostOf(url)) + '</dd></div>' : '';   // 링크(<a>)가 아니라 클릭 복사 단추
    // 선정 현황의 앞은 더 나중 약정이다 → 다음/이전 약정. 사업계획은 순서에 뜻이 없어 표시 없음.
    const dirB = x.kind === 'PLAN' ? '' : x.kind === 'SELECTION' ? '다음 약정' : '앞';
    const dirA = x.kind === 'PLAN' ? '' : x.kind === 'SELECTION' ? '이전 약정' : '뒤';
    const before = (Array.isArray(x.before) ? x.before : []).map(function (n) { return nbItem(dirB, n); });
    const after = (Array.isArray(x.after) ? x.after : []).map(function (n) { return nbItem(dirA, n); });
    const target = archive.detailTarget(x.detail_link);
    const nbTitle = { MINUTES: '같은 회의록의 앞뒤 기록', SELECTION: '같은 기관의 다른 약정', PLAN: '같은 사업계획의 다른 항목', ATTEND: '같은 건의 다른 행사' }[x.kind] || '같은 항목의 앞뒤 기록';
    const aiTag = x.ai_estimate ? (m ? m.tagHtml('ai') : '<span class="tg tg-ai">AI 추정</span>') : '';
    // 같은 회의록에서 인용한 기록 묶음(group) — 머리 글은 묶음 칩과 같고, 인용 기록 목록(.ar-gi 단추)을 원문 아래에 둔다.
    const grp = x.kind === 'MINUTES' && Array.isArray(group) && group.length ? group : null;
    const head = grp ? archive.groupLabel({ institution_name: x.institution_name, date: rec.date })
      : archive.chipLabel({ kind: x.kind, date: rec.date, label: x.item_label, author: rec.author });
    const curId = str(rec.id || x.id);
    const grpHtml = grp && grp.length > 1 ? '<section class="ar-nb ar-grp" aria-label="이 답에서 인용한 같은 회의록 기록"><h4>같은 회의록 기록 ' + grp.length + '건</h4><ul class="ar-nbl">' +
      grp.map(function (g) {
        const w = /^MINI~/.test(str(g.id)) ? '회의 정리' : str(g.author);
        return '<li><button type="button" class="ar-gi" data-act="grp" data-rid="' + esc(g.id) + '"' + (str(g.id) === curId ? ' aria-current="true"' : '') + '>' +
          (w ? '<b>' + esc(w) + '</b> ' : '') + esc(clip(g.snippet, 80)) + '</button></li>';
      }).join('') + '</ul></section>' : '';
    return '<div class="ar-sh"><div class="ar-st"><h3 id="ar-side-h" tabindex="-1">' + esc(head) + '</h3>' + aiTag + '</div>' +
      '<button type="button" class="ar-x" data-act="close">닫기</button></div>' +
      (x.confidential ? '<p class="ar-conf">열람이 제한된 기록입니다. 볼 수 있는 사람에게만 보입니다.</p>' : '') +
      '<dl class="ar-kv">' + rows.map(function (r) { return '<div><dt>' + esc(r[0]) + '</dt><dd>' + esc(r[1]) + '</dd></div>'; }).join('') + urlRow + '</dl>' +
      '<blockquote class="ar-quote">' + archive.highlight(esc(rec.text), terms) + '</blockquote>' + grpHtml +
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
  let waitTimer = 0; // 질문을 보낸 동안 1초마다 대기 문구를 갱신하는 타이머(setInterval)
  archive.SLOW_MS = 3000;
  archive.LONG_MS = 10000;
  archive.WAIT_TEXT = '기록을 찾는 중…';
  archive.SLOW_TEXT = '답을 만드는 중…';
  // 경과 시간(ms)에 맞는 대기 문구: 3초 미만 / 10초 미만 / 이상은 초를 센다.
  // aiOn: AI 켜짐 여부 — false(앞선 답이 AI 꺼짐 LLM_OFF)면 AI가 쓰는 게 아니므로 10초 넘어도 '기록을 찾는 중… n초'. true·모름(null)은 AI 문구.
  archive.waitText = function (ms, aiOn) {
    const n = Number(ms) || 0;
    if (n < archive.SLOW_MS) return archive.WAIT_TEXT;
    if (n < archive.LONG_MS) return archive.SLOW_TEXT;
    const sec = Math.floor(n / 1000);
    if (aiOn === false) return '기록을 찾는 중… ' + sec + '초';
    return 'AI가 답을 쓰는 중… ' + sec + '초';
  };
  // 답 한 건에서 AI 켜짐 여부를 읽는다: LLM 답·AI 실패 발췌=켜짐(true), LLM_OFF 발췌=꺼짐(false), 그 밖(DEMO 등)은 모름(null).
  archive.aiOnOf = function (answer) {
    const a = answer || {};
    if (a.mode === 'LLM') return true;
    if (a.mode === 'EXTRACT' && str(a.fallback_cd) === 'LLM_OFF') return false;
    if (a.mode === 'EXTRACT' && archive.aiStatus(a.fallback_cd)) return true;
    return null;
  };
  function clearWait() { if (waitTimer) { clearInterval(waitTimer); waitTimer = 0; } }

  // ── 발췌 먼저, AI 문장 나중(12-22) ────────────────────────────────────
  // 서버가 answer.ai_pending=true 로 첫 응답(발췌)을 주면, 같은 카드 안에 대기 줄을 두고 answer.ai_poll 을 2초마다 GET 한다.
  archive.AI_POLL_MS = 2000;
  archive.AI_POLL_MAX_MS = 130000;   // 서버 AI 마감 60초(상한 120초) + 여유. 넘으면 조용히 그만둔다
  archive.AI_TICK_MS = 1000;
  archive.AI_DONE_LIVE = 'AI 요약이 도착했습니다';
  archive.AI_POLL_RE = /^\/archive\/answers\/[A-Za-z0-9_-]+\/ai$/;   // 서버가 준 주소라도 이 모양만 부른다
  // 대기 줄 글: 10초 전에는 초 없이, 10초부터는 기존 waitText 의 'AI가 답을 쓰는 중… n초'.
  archive.aiWaitText = function (ms) {
    const n = Number(ms) || 0;
    return n < archive.LONG_MS ? 'AI가 답을 쓰는 중…' : archive.waitText(n, true);
  };
  archive.aiPendingHtml = function (ms) {
    return '<p class="ar-aiw" aria-busy="true">' + esc(archive.aiWaitText(ms)) + '</p>';
  };
  // 변경 이유 답 resp 에서 sections REASON 의 첫 SUMMARY 줄만 patch 로 덮은 복사본. 원본은 건드리지 않는다.
  // 변경 이유 답이 아니거나 그런 줄이 없으면 null(호출쪽이 예전 방식 — 답 끝 대기 줄 — 으로 돌아간다).
  archive.crMarkSummary = function (resp, patch) {
    const a = (resp && resp.answer) || {};
    if (!isChangeReason(a)) return null;
    let hit = false;
    const secs = a.sections.map(function (sec) {
      if (hit || !sec || sec.key !== 'REASON' || !Array.isArray(sec.lines)) return sec;
      const lines = sec.lines.map(function (l) {
        if (hit || !l || l.type !== 'SUMMARY') return l;
        hit = true;
        return Object.assign({}, l, patch);
      });
      return hit ? Object.assign({}, sec, { lines: lines }) : sec;
    });
    return hit ? Object.assign({}, resp, { answer: Object.assign({}, a, { sections: secs }) }) : null;
  };
  // 한 턴의 답 HTML — 변경 이유 답이면 AI 요약 치환·대기 줄을 SUMMARY 줄에 붙이고, 아니면 기존 모양(답 + 끝 대기 줄).
  archive.aiTurnAnswerHtml = function (t, openRid, noPick) {
    let r = t.resp;
    let inline = false;
    if (t.aiSum) {
      const m = archive.crMarkSummary(r, { text: t.aiSum.text, cite_ids: t.aiSum.cite_ids, ai_generated: true, ai_estimate: t.aiSum.ai_estimate, model: t.aiSum.model });
      if (m) r = m;
    } else if (t.aiPending) {
      const m = archive.crMarkSummary(r, { ai_wait_ms: Date.now() - (t.aiAt || Date.now()) });
      if (m) { r = m; inline = true; }
    }
    return archive.answerHtml(r, openRid, noPick) + (t.aiPending && !inline ? archive.aiPendingHtml(Date.now() - (t.aiAt || Date.now())) : '');
  };
  // 폴링 DONE 응답의 ai({sentences, model, ai_estimate_inputs})를 LLM 답 모양으로 바꿔 기존 answerHtml 에 태운다.
  // 해석·알림·건수·되물음은 발췌 쪽에 이미 있으므로 이 블록에서는 뺀다(이름표 + 문장 + 출처 칩만).
  archive.aiAddHtml = function (resp, add, openRid) {
    if (!add || !Array.isArray(add.sentences) || !add.sentences.length) return '';
    const r = resp || {};
    const a = Object.assign({}, r.answer, { mode: 'LLM', format: null, sections: null, sentences: add.sentences, model: str(add.model),
      ai_estimate_inputs: add.ai_estimate_inputs === true, interpretation: null, notice: null, message: null, fallback_cd: null });
    return '<div class="ar-ai">' + archive.answerHtml(Object.assign({}, r, { answer: a, counts: null }), openRid || '', true) + '</div>';
  };

  // ── 3단 답(2026-12-22 사용자: 1. 요약 내용 / 2. 상세 내용 / 3. 출처, 출처는 항상 마지막 문단) ──────────────
  // 요약 규칙문 한 줄 — 서버 글이 아니라 citations(종류·날짜)·counts 로 화면이 짓는다. AI 요약이 아직 없을 때·AI 가 꺼졌을 때 쓴다.
  archive.summaryRuleText = function (resp) {
    const r = resp || {};
    const cites = (Array.isArray(r.citations) ? r.citations : []).filter(function (c) { return c && typeof c === 'object'; });
    const shown = r.counts && Number(r.counts.shown) > 0 ? Number(r.counts.shown) : cites.length;
    const kinds = [];
    const insts = [];
    let from = '';
    let to = '';
    cites.forEach(function (c) {
      const k = archive.kindLabel(c.kind);
      if (kinds.indexOf(k) < 0) kinds.push(k);
      const n = str(c.institution_name).trim();
      if (n && insts.indexOf(n) < 0) insts.push(n);
      const d = str(c.date).slice(0, 10);
      if (/^\d{4}-\d{2}-\d{2}$/.test(d)) { if (!from || d < from) from = d; if (!to || d > to) to = d; }
    });
    const who = insts.length === 1 ? insts[0] + ' ' : '';   // 기관이 여럿이면 기관 이름은 생략
    const what = kinds.length ? kinds.join('·') + ' ' : '기록 ';
    const range = from ? '(' + (from === to ? from : from + ' ~ ' + to) + ')' : '';
    return shown > 0 ? who + what + shown + '건을 찾았습니다' + range + '.' : '기록에서 찾은 내용입니다.';
  };
  // 3. 출처 — 한 문단. cite_id 기준 중복 제거(crChips), 칩은 단추(data-rid)라 눌러 오른쪽 패널을 연다. 출처가 없어도 제목과 한 줄은 둔다.
  // 같은 회의록(MINU~/MINI~ id 의 minutes_id)에서 나온 인용은 칩 하나(사용자 12-22: '이사회 회의록_기관명_날짜'). 그 밖은 cite 마다 칩 하나.
  archive.citeGroupKey = function (c) {
    const m = /^MIN[UI]~(\d{1,9})~\d{1,9}$/.exec(str(c && c.id));
    return c && c.kind === 'MINUTES' && m ? 'M' + m[1] : 'C' + str(c && c.cite_id);
  };
  archive.groupLabel = function (c) {
    const n = str(c && c.institution_name).trim();
    return archive.kindLabel('MINUTES') + (n ? '_' + n : '') + '_' + str(c && c.date);
  };
  function groupChipHtml(list, queryId, openRid) {
    const c = list[0];
    const on = openRid && list.some(function (x) { return str(x.id) === openRid; }) ? ' on' : '';
    const label = archive.groupLabel(c);
    return '<button type="button" class="ar-chip' + on + '" data-rid="' + esc(c.id) + '" data-grp="' + esc(archive.citeGroupKey(c)) + '" data-qid="' + esc(queryId) +
      '" title="' + esc(label + ' — 이 답에서 인용한 기록 ' + list.length + '건, 눌러서 원문 보기') + '" aria-controls="ar-side" aria-expanded="' + (on ? 'true' : 'false') + '">' + esc(label) + '</button>';
  }
  archive.sourcesHtml = function (ids, byId, queryId, openRid, withInst) {
    const seen = Object.create(null), by = Object.create(null), order = [];
    (Array.isArray(ids) ? ids : []).forEach(function (id) {
      const k = String(id), c = (byId || {})[k];
      if (!c || seen[k]) return;
      seen[k] = 1;
      const g = archive.citeGroupKey(c);
      if (!by[g]) { by[g] = []; order.push(g); }
      by[g].push(c);
    });
    const chips = order.map(function (g) {
      return g.charAt(0) === 'M' ? groupChipHtml(by[g], queryId, openRid || '') : chipHtml(by[g][0], queryId, openRid || '', !!withInst, false);
    }).join('');
    return '<h4 class="ar-s3h">3. 출처</h4>' +
      (chips ? '<p class="ar-chips ar-s3src">' + chips + '</p>' : '<p class="ar-nf ar-s3src">연결된 출처가 없습니다.</p>');
  };
  // 2. 상세 내용(AI 주제별 정리) — details[{text,cite_ids,ai_estimate,topic,who}]. 주제는 첫 등장 순서, 주제 없음은 '그 밖의 내용'으로 맨 끝.
  // 칩은 두지 않는다(출처는 3 에 모은다). 모든 값은 esc 를 거친다(text 는 sentenceHtml).
  archive.detailHtml = function (det) {
    const list = (Array.isArray(det) ? det : []).filter(function (d) { return d && typeof d === 'object'; });
    const order = [], by = Object.create(null);
    let rest = [];
    list.forEach(function (d) {
      const t = str(d.topic).trim();
      if (!t) { rest.push(d); return; }
      if (!by[t]) { by[t] = []; order.push(t); }
      by[t].push(d);
    });
    const item = function (d) {
      const who = str(d.who).trim();
      return '<li>' + (who ? '<b class="ar-who">' + esc(who) + '</b> ' : '') + sentenceHtml(d) + '</li>';
    };
    let out = order.map(function (t) { return '<h5 class="ar-dth">' + esc(t) + '</h5><ul class="ar-dtl">' + by[t].map(item).join('') + '</ul>'; }).join('');
    if (rest.length) out += '<h5 class="ar-dth">그 밖의 내용</h5><ul class="ar-dtl">' + rest.map(item).join('') + '</ul>';
    return out;
  };
  // 한 턴의 답 — 일반 답(EXTRACT·LLM, 문장 1개 이상)은 3단, 변경 이유 답은 기존 절 + 끝에 3. 출처,
  // 되물음·이력 없음·문장 0개(못 찾음)는 기존 출력 그대로. ctx = { openRid, noPick, aiAdd, aiSum, aiPendingMs(대기 중이면 경과 ms, 아니면 null) }.
  archive.answerHtml3 = function (resp, ctx) {
    const r = resp || {};
    const a = r.answer || {};
    const c = ctx || {};
    const openRid = c.openRid || '';
    const pend = typeof c.aiPendingMs === 'number' ? c.aiPendingMs : null;
    const legacy = function () {
      return (c.aiAdd ? archive.aiAddHtml(r, c.aiAdd, openRid) : '') +
        archive.aiTurnAnswerHtml({ resp: r, aiSum: c.aiSum || null, aiPending: pend !== null, aiAt: pend !== null ? Date.now() - pend : 0 }, openRid, !!c.noPick);
    };
    const byId = Object.create(null);
    (Array.isArray(r.citations) ? r.citations : []).forEach(function (x) { if (x && x.cite_id != null) byId[String(x.cite_id)] = x; });
    const withInst = archive.chipsWithInst(r);
    if (a.mode === 'CLARIFY' || a.mode === 'NO_HISTORY') return legacy();
    if (isChangeReason(a)) {
      const ids = crCiteIds(a).concat(c.aiSum && Array.isArray(c.aiSum.cite_ids) ? c.aiSum.cite_ids : []);
      return '<div class="ar-s3 ar-s3cr">' + legacy() + archive.sourcesHtml(ids, byId, r.query_id, openRid, withInst) + '</div>';
    }
    const sents = Array.isArray(a.sentences) ? a.sentences : [];
    if (!sents.length) return legacy();

    const addSents = c.aiAdd && Array.isArray(c.aiAdd.sentences) && c.aiAdd.sentences.length ? c.aiAdd.sentences : null;
    const syncLlm = a.mode === 'LLM' && !addSents;
    const aiSents = addSents || (syncLlm ? sents : null);
    const idsOf = function (list, into) {
      list.forEach(function (s) { (Array.isArray(s && s.cite_ids) ? s.cite_ids : []).forEach(function (id) { into.push(id); }); });
      return into;
    };
    // 1. 요약
    let sum;
    if (aiSents) {
      const tagResp = Object.assign({}, r, { answer: Object.assign({}, a, { mode: 'LLM', format: null, sections: null, sentences: aiSents, interpretation: null,
        model: addSents ? str(c.aiAdd.model) : a.model, ai_estimate_inputs: addSents ? c.aiAdd.ai_estimate_inputs === true : a.ai_estimate_inputs }) });
      sum = modeTagHtml(tagResp) + aiSents.map(function (s) { return '<p class="ar-sent">' + sentenceHtml(s) + '</p>'; }).join('');
    } else {
      sum = '<p class="ar-s3b">' + esc(archive.summaryRuleText(r)) + '</p>';
    }
    const cnt = archive.countsText(r);
    sum += (cnt ? '<p class="ar-cnt">' + esc(cnt) + '</p>' : '') + (!aiSents && pend !== null ? archive.aiPendingHtml(pend) : '') +
      noticeHtml(r).replace('class="ar-nt"', 'class="ar-nt ar-nts"');   // 알림은 요약 맨 아래 작은 줄
    // 2. 상세 — 해석 줄은 상세 머리. 문장 끝 칩은 두지 않는다(출처는 3 에 모은다).
    let head;
    if (a.mode === 'LLM') {
      const rd = interpOf(r);
      head = rd ? '<p class="ar-mh"><span class="ar-rd">' + esc(rd) + '</span></p>' : '';
    } else {
      head = modeTagHtml(r);
    }
    let body;
    if (syncLlm) {   // 문장이 AI 요약이라 요약에 들어갔다 — 상세는 근거 기록의 발췌
      body = Object.keys(byId).map(function (k) { return byId[k]; }).filter(function (x) { return str(x.snippet).trim(); }).map(function (x) {
        return '<p class="ar-sent"><b>' + esc(archive.kindLabel(x.kind) + ' · ' + str(x.date)) + '</b> ' + esc(x.snippet) + '</p>';
      }).join('');
    } else {
      body = sents.map(function (s) { return '<p class="ar-sent">' + sentenceHtml(s) + '</p>'; }).join('');
    }
    const ids = idsOf(sents, []);
    if (addSents) idsOf(addSents, ids);
    // AI 주제별 정리(details)가 오면 상세는 주제별 소제목+발언자로, 기존 발췌는 접어 둔다. 상세를 기다리는 중이면 대기 줄.
    const det = addSents && Array.isArray(c.aiAdd.details) && c.aiAdd.details.length ? c.aiAdd.details : null;
    if (det) {
      idsOf(det, ids);
      const dTag = '<p class="ar-mh"><span class="tg tg-mode" aria-label="AI가 기록을 주제별로 정리한 글, 출처를 눌러 원문을 확인하세요"' +
        (str(c.aiAdd.model) ? ' title="' + esc(str(c.aiAdd.model)) + '"' : '') + '>AI 정리</span></p>';
      const rd2 = interpOf(r);
      head = dTag + (rd2 ? '<p class="ar-mh"><span class="ar-rd">' + esc(rd2) + '</span></p>' : '');
      body = archive.detailHtml(det) + '<details class="ar-raw"><summary>기록 발췌 보기</summary>' + body + '</details>';
    } else if (typeof c.detailWaitMs === 'number') {
      body = archive.aiPendingHtml(c.detailWaitMs) + body;
    }
    return '<div class="ar-s3"><h4 class="ar-s3h">1. 요약 내용</h4>' + sum + '<h4 class="ar-s3h">2. 상세 내용</h4>' + head + body +
      archive.sourcesHtml(ids, byId, r.query_id, openRid, withInst) + '</div>';
  };
  let aiSeq = 0, aiPollTimer = 0, aiTickTimer = 0;
  // 폴링·대기 줄을 모두 거둔다(새 질문·새 대화·질문 기록 열기·화면 이동·계정 전환·끝났을 때). 늦게 온 응답은 aiSeq 로 버려진다.
  function stopAi() {
    aiSeq += 1;
    if (aiPollTimer) { clearTimeout(aiPollTimer); aiPollTimer = 0; }
    if (aiTickTimer) { clearInterval(aiTickTimer); aiTickTimer = 0; }
    if (S) S.turns.forEach(function (t) { t.aiPending = false; });
    syncSend();   // 잠금(aiBusy)은 aiPending 에서 나오므로 여기서 풀리고, 보내기 단추를 다시 그린다
  }
  // AI 가 답을 쓰는 중(대기 줄이 떠 있는 동안 = 폴링 중)인가. 새 질문을 막는 잠금이다.
  function aiBusy(st) { return !!(st && st.turns && st.turns.some(function (t) { return t.aiPending === true; })); }
  function startAi(st, turn) {
    const a = (turn.resp && turn.resp.answer) || {};
    const url = str(a.ai_poll);
    if (a.ai_pending !== true || !archive.AI_POLL_RE.test(url)) return;
    stopAi();
    const my = aiSeq;
    turn.aiPending = true; turn.aiAt = Date.now();
    aiTickTimer = setInterval(function () {
      if (S !== st || my !== aiSeq || !turn.aiPending) return;
      const log = el('ar-log');
      const w = log && log.querySelector ? log.querySelector('.ar-aiw') : null;
      if (w) w.textContent = archive.aiWaitText(Date.now() - turn.aiAt);   // 글자만 바꾼다 — aria-live 없음
    }, archive.AI_TICK_MS);
    function again() { aiPollTimer = setTimeout(step, archive.AI_POLL_MS); }
    function step() {
      aiPollTimer = 0;
      if (S !== st || my !== aiSeq) return;
      if (Date.now() - turn.aiAt >= archive.AI_POLL_MAX_MS) { stopAi(); paintLog(); return; }   // 한도: 조용히 대기 줄만 내린다
      api('GET', url, archive.BTN.ask).then(function (r) {
        if (S !== st || my !== aiSeq) return;
        const d = r.ok && r.data && typeof r.data === 'object' ? r.data : null;
        if (d && d.status === 'PENDING') { again(); return; }
        if (d && d.status === 'DONE' && d.ai && d.ai.kind === 'SUMMARY') {
          // 변경 이유 틀의 요약 한 줄 — 답 아래에 덧붙이지 않고 SUMMARY 줄을 바꿔 끼운다(sentences 에도 같은 줄이 있어 kind 로 먼저 가른다).
          stopAi();
          const sm = d.ai.summary;
          if (sm && typeof sm.text === 'string' && sm.text.trim() && archive.crMarkSummary(turn.resp, {})) {
            turn.aiSum = { text: sm.text, cite_ids: Array.isArray(sm.cite_ids) ? sm.cite_ids : [], ai_estimate: sm.ai_estimate === true, model: str(d.ai.model) };
            st.aiOn = true;
            paintLog(); live(archive.AI_DONE_LIVE);
          } else {
            paintLog();   // 모양이 어긋나면 서버 요약 그대로, 대기 줄만 내린다
          }
          return;
        }
        if (d && d.status === 'DONE' && d.ai && Array.isArray(d.ai.sentences) && d.ai.sentences.length) {
          const first = !turn.aiAdd;
          turn.aiAdd = { sentences: d.ai.sentences, model: d.ai.model, ai_estimate_inputs: d.ai.ai_estimate_inputs,
            details: Array.isArray(d.ai.details) && d.ai.details.length ? d.ai.details : null };
          st.aiOn = true;
          if (d.detail_status === 'PENDING') {   // 요약 먼저 보이고 상세는 계속 기다린다(stopAi 를 부르지 않아 aiSeq·폴링·대기 줄·입력 잠금 유지)
            turn.detailWait = true; paintLog(); if (first) live(archive.AI_DONE_LIVE); again(); return;
          }
          stopAi();   // DONE·FAILED·상태 없음: 폴링 종료·대기 줄 제거(FAILED 여도 요약은 위에서 이미 담겨 유지)
          turn.detailWait = false;
          paintLog();
          if (first) live(archive.AI_DONE_LIVE); else if (turn.aiAdd.details) live('AI 주제별 정리가 도착했습니다');
          return;
        }
        if (d && d.status === 'FAILED') {
          stopAi();
          if (archive.aiStatus(d.fallback_cd)) st.aiCode = str(d.fallback_cd);   // 모르는 코드면 띠 없이 발췌만
          paintLog(); paintAiBand();
          return;
        }
        if (r.status === 0 || r.status === 429 || r.status >= 500) { again(); return; }   // 일시 오류는 한도까지 다시
        stopAi(); paintLog();   // 404(없음·만료·꺼짐)·401·403·모르는 응답: 조용히 표시만 내린다
      });
    }
    again();
  }
  function el(id) { return typeof document !== 'undefined' ? document.getElementById(id) : null; }
  function whoNow() { try { return String((root.store.loadSession() || {}).emp || ''); } catch (e) { return ''; } }
  function serverOk() { try { return !!(root.store && root.store.isServerMode()) && !!whoNow(); } catch (e) { return false; } }
  function freshState(who) {
    return { who: who, turns: [], sending: false, qid: '', side: null, opener: null, rid: '', hist: [], histState: 'idle', presets: [], presetId: '', aiCode: '', aiOn: null, grp: '', sideQid: '',
      off: false, offHist: false, offPre: false };   // off: 질문 기록·예시 질문 중 한쪽이라도 404(기능 꺼짐)면 true — 화면 전체를 '쓸 수 없음' 한 상태로
  }
  // 상단 #ch-msg 는 화면 단위 오류(서버 미연결·화면 권한)에만 쓴다. 오류가 뜨면 AI 상태 띠는 숨긴다(띠는 한 번에 하나, 오류가 먼저).
  function msg(text, isErr) {
    if (root.dlg && root.dlg.line) root.dlg.line(el('ch-msg'), text, !!isErr);
    if (text && isErr) paintAiBand(true);
  }
  // AI 상태 띠 #ar-aiband — 가장 최근 [묻기] 답이 AI 실패로 발췌가 된 경우에만(S.aiCode). 닫기 단추 없음.
  // 다음 [묻기]·[새 대화]·질문 기록 열기·출처 기록 열기·화면 이동·계정 전환 때 거둔다.
  function paintAiBand(forceHide) {
    const b = el('ar-aiband');
    if (!b) return;
    const html = !forceHide && S ? archive.aiStatusHtml(S.aiCode) : '';
    let t = b.querySelector ? b.querySelector('.gd-t') : null;
    if (!t && html && typeof document !== 'undefined' && b.appendChild) {   // 계정 전환으로 비워졌어도 다시 만든다
      t = document.createElement('span');
      t.className = 'gd-t';
      b.appendChild(t);
    }
    if (t) t.innerHTML = html;
    const s = html ? archive.aiStatus(S.aiCode) : null;
    if (b.classList && b.classList.toggle) b.classList.toggle('is-warn', !(s && s.plain));   // LLM_OFF 만 주황 없는 기본 띠
    b.hidden = !html;
  }
  // 입력칸 예시 글 — 되묻는 동안만 '기관 이름을 적어 주세요', 그 밖에는 기본 예시.
  function paintPlaceholder() {
    const i = el('ar-input');
    if (i && S) i.placeholder = archive.placeholderFor(S.turns, S.off);
  }
  function clearAiBand() { if (S) S.aiCode = ''; paintAiBand(); }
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

  function paintHist() { const h = el('ar-hist'); if (h && S) h.innerHTML = archive.histHtml(S.hist, S.qid, S.off ? 'off' : S.histState, !!S.sending); }
  function paintPresets() {
    const p = el('ar-presets');
    if (!p || !S) return;
    const srv = archive.presetsHtml(S.presets);
    const html = S.off ? '' : (srv || archive.presetsHtml(archive.FALLBACK_PRESETS));
    p.innerHTML = html;
    p.hidden = !html || S.turns.length > 0;   // 예시 질문은 대화가 비어 있을 때만(새 대화에서 다시 보인다)
  }
  function paintLog() {
    const log = el('ar-log');
    if (!log || !S) return;
    paintPresets();
    paintPlaceholder();
    if (S.off) {   // 기능 꺼짐: 대화는 상태에 남겨 두되(복귀하면 이어 보인다) 안내 문단 자리에 한 문구만
      log.innerHTML = '<p class="ar-empty">' + esc(archive.UNAVAILABLE_TEXT) + '</p>';
      return;
    }
    if (!S.turns.length) {
      log.innerHTML = '';   // 빈 대화는 문구 없이 — 위쪽 '대표 질문' 단추가 기본 화면이다
      return;
    }
    const lastIdx = S.turns.length - 1;
    log.innerHTML = S.turns.map(function (t, i) {
      return '<div class="ar-q">' + esc(t.q) + '</div>' + (t.resp ? archive.followNoteHtml(t.resp) + archive.intentHtml(t.resp.intent, archive.inheritedDims(t.resp), !!(t.resp.answer && t.resp.answer.mode === 'CLARIFY')) : '') +
        (t.resp ? '<div class="ar-a">' + archive.answerHtml3(t.resp, { openRid: S.rid, noPick: i !== lastIdx || !!t.reopened, aiAdd: t.aiAdd, aiSum: t.aiSum,
          aiPendingMs: t.aiPending ? Date.now() - (t.aiAt || Date.now()) : null,
          detailWaitMs: t.aiPending && t.detailWait ? Date.now() - (t.aiAt || Date.now()) : null }) + '</div>' : '<div class="ar-a ar-wait" aria-busy="true">' + esc(archive.waitText(Date.now() - (t.at || Date.now()), S.aiOn)) + '</div>');
    }).join('');
    log.scrollTop = log.scrollHeight;
    // 새 답이 길어도 머리가 보이게 마지막 답 칸을 화면 안으로(움직임 줄이기 설정이면 즉시).
    const answers = log.querySelectorAll ? log.querySelectorAll('.ar-a') : [];
    const lastA = answers.length ? answers[answers.length - 1] : null;
    if (lastA && typeof lastA.scrollIntoView === 'function' && !lastA.classList.contains('ar-wait')) {
      let reduce = false;
      try { reduce = !!(root.matchMedia && root.matchMedia('(prefers-reduced-motion: reduce)').matches); } catch (e) { reduce = false; }
      lastA.scrollIntoView({ block: 'nearest', behavior: reduce ? 'auto' : 'smooth' });
    }
  }
  function paintSide() {
    const app = el('ar-app'), side = el('ar-side');
    if (!app || !side || !S) return;
    const sd = S.side;
    app.classList.toggle('has-side', !!sd);
    side.hidden = !sd;
    if (!sd) { side.innerHTML = ''; return; }
    side.innerHTML = sd.state === 'ok' ? archive.panelHtml(sd.d, sd.terms, sd.group) : archive.panelStateHtml(sd.state, sd.text);
  }
  function markChips() {
    const log = el('ar-log');
    if (!log || !S) return;
    Array.prototype.forEach.call(log.querySelectorAll('.ar-chip'), function (c) {
      const g = c.getAttribute('data-grp');
      const on = !!S.side && (g ? g === S.grp : c.getAttribute('data-rid') === S.rid);
      c.classList.toggle('on', on);
      c.setAttribute('aria-expanded', on ? 'true' : 'false');
    });
  }
  function syncSend() {
    const b = el('ar-send'), i = el('ar-input');
    const off = !!(S && S.off);
    if (i) i.disabled = off;
    if (b && i) b.disabled = off || !archive.canAsk({ text: i.value, sending: !!(S && S.sending), aiBusy: aiBusy(S) });
  }
  // 질문 기록·예시 질문의 404 를 합쳐 '쓸 수 없음'을 정한다(한쪽이라도 404면 켜짐, 둘 다 404가 아니면 정상 복귀). 바뀌었으면 화면 전체를 다시 그리고 true.
  // 500·네트워크 오류(status 0)는 404 가 아니므로 여기서 켜지지 않는다 — 기존 '불러오지 못했습니다'+다시 불러오기 그대로.
  function settleOff(st) {
    const off = !!(st.offHist || st.offPre);
    if (off === st.off) return false;
    st.off = off;
    if (off) { st.aiCode = ''; paintAiBand(); }   // 쓸 수 없음이 되면 AI 띠를 거둔다(본문 '쓸 수 없습니다'와 겹쳐 보이지 않게, R6)
    paintLog(); paintHist(); syncSend();   // paintLog 가 되묻기 예시 글도 되돌린다
    return true;
  }
  function loadHist() {
    if (!S || !serverOk()) return Promise.resolve();
    const st = S;
    st.histState = 'loading';
    paintHist();
    return api('GET', '/archive/queries', archive.BTN.histList).then(function (r) {
      if (S !== st) return;
      st.offHist = r.status === 404;
      if (r.ok && r.data && Array.isArray(r.data.items)) { st.hist = archive.historyRows(r.data.items); st.histState = 'ok'; } else { st.histState = 'error'; }
      if (!settleOff(st)) paintHist();
    });
  }
  function loadPresets(button) {
    if (!S || !serverOk()) return Promise.resolve();
    const st = S;
    if (st.preLoading) return st.preLoading;   // 응답 전에 mount·새 대화가 겹쳐도 같은 요청을 쓴다(중복 호출 → 429 방지)
    st.preLoading = api('GET', '/archive/presets', button).then(function (r) {
      st.preLoading = null;
      if (S !== st) return;
      st.offPre = r.status === 404;
      st.presets = r.ok && r.data && Array.isArray(r.data.items) ? r.data.items : [];
      if (!settleOff(st)) paintPresets();
    });
    return st.preLoading;
  }

  function closeSide() {
    if (!S) return;
    const opener = S.opener;
    recSeq += 1;
    S.side = null; S.rid = ''; S.grp = ''; S.sideQid = ''; S.opener = null;
    paintSide(); markChips();
    if (opener && opener.isConnected && opener.focus) opener.focus();
  }

  function openRecord(rid, qid, opener, grp) {
    if (!S || !rid) return;
    const st = S, my = ++recSeq;
    const turn = S.turns.filter(function (t) { return t.resp && str(t.resp.query_id) === qid; })[0];
    const terms = turn ? archive.terms(turn.q) : [];
    // 같은 회의록 묶음 칩에서 열었으면 그 답이 인용한 같은 회의록 기록 목록(응답 citations 에 이미 있는 값만)
    const group = grp && grp.charAt(0) === 'M' && turn && turn.resp && Array.isArray(turn.resp.citations)
      ? turn.resp.citations.filter(function (c) { return c && archive.citeGroupKey(c) === grp; }) : [];
    S.rid = rid; S.grp = grp || ''; S.sideQid = qid || ''; S.opener = opener || null;
    S.side = { state: 'loading', text: '' };
    paintSide(); markChips();
    msg('', false); clearAiBand();
    api('GET', '/archive/records/' + encodeURIComponent(rid) + (qid ? '?query_id=' + encodeURIComponent(qid) : ''), archive.BTN.cite).then(function (r) {
      if (S !== st || my !== recSeq) return;
      if (r.ok && r.data && r.data.record) st.side = { state: 'ok', d: r.data, terms: terms, group: group };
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
    else if (t.type === 'event') ok = !!(root.app && root.app.openNavItem && root.nav && root.app.openNavItem(root.nav.EXEC_EVENTS_ID));
    else ok = !!(root.app && root.app.openNavItem && root.nav && root.app.openNavItem(root.nav.BOARD_ID));
    if (!ok) msg('기관 상세를 열 권한이 없습니다.', true);
  }

  // pick: 후보 기관 단추로 되물음에 답할 때 { id, name } — 질문은 기관 이름, 입력칸은 건드리지 않는다.
  function ask(button, pick) {
    if (!S || S.sending || S.off || aiBusy(S)) return;   // AI 가 답을 쓰는 동안(폴링 중)에는 새 질문을 보내지 않는다 — [새 대화]만 끊을 수 있다
    const input = el('ar-input');
    const q = pick ? str(pick.name).trim() : input.value.trim();
    if (!archive.canAsk({ text: q, sending: S.sending, aiBusy: false })) { syncSend(); return; }
    if (!serverOk()) { msg(archive.errorText(0, ''), true); return; }
    // 같은 브라우저 다른 탭에서 사번이 바뀌었으면(mount 는 탭을 옮길 때만 돈다) 앞 사번의 대화를 비우고 follow_of 없이 보낸다 — 아니면 매번 404 로 막힌다.
    if (S.who !== whoNow()) {
      S = freshState(whoNow());
      recSeq += 1; seq += 1; clearWait();
      paintLog(); paintHist(); paintPresets(); paintSide(); paintAiBand();
      loadHist();
      loadPresets(archive.BTN.newChat);
    }
    msg('', false); fmsg(''); live(''); clearAiBand();
    stopAi();   // 새 질문: 앞 답의 AI 폴링·대기 줄을 거둔다(앞 답은 발췌만 남는다)
    const st = S, my = ++seq;
    const isPreset = button === archive.BTN.preset;
    const prev = S.turns[S.turns.length - 1];
    const followOf = isPreset ? '' : archive.followOf(S.turns);   // 직전 턴의 query_id(모든 모드·다시 연 턴 포함). 예시 질문 단추·[새 대화] 직후엔 없다
    const body = archive.buildBody({ question: q, presetId: isPreset ? S.presetId : '', followOf: followOf, followInstitutionId: pick && followOf ? pick.id : '' });
    const delay = pick && followOf && prev ? archive.clarifyDelay(prev.doneAt, Date.now()) : 0;
    const turn = { q: q, resp: null, at: Date.now() };
    S.turns.push(turn);
    S.sending = true;
    if (!pick) input.value = '';
    if (S.side) { recSeq += 1; S.side = null; S.rid = ''; S.opener = null; paintSide(); }
    paintLog(); paintHist(); syncSend();
    if (pick && input && input.focus) input.focus();   // 눌린 후보 단추는 paintLog 로 사라진다 — 포커스를 입력칸으로(새 대화와 같은 방식)
    clearWait();
    waitTimer = setInterval(function () {
      if (S !== st || my !== seq || turn.resp) { clearWait(); return; }
      const w = el('ar-log') && el('ar-log').querySelector ? el('ar-log').querySelector('.ar-wait') : null;
      if (w) w.textContent = archive.waitText(Date.now() - turn.at, st.aiOn);   // 글자만 바꾼다 — aria-live 는 없다
    }, 1000);
    function send() {
      if (S !== st || my !== seq) return;   // 기다리는 사이 [새 대화]·화면 해제로 무효가 됐으면 보내지 않는다
      api('POST', '/archive/search', button, body).then(onDone);
    }
    if (delay > 0) setTimeout(send, delay); else send();
    function onDone(r) {
      if (S !== st) return;
      if (my !== seq) return;   // [새 대화]·화면 해제로 무효가 된 옛 응답은 sending·화면을 건드리지 않는다(sending 은 마지막 요청만 쥔다)
      clearWait();
      st.sending = false;
      if (r.ok && r.data && r.data.answer) {
        turn.resp = r.data;
        turn.doneAt = Date.now();
        // 후보 단추로 고른 경우(CLARIFY_PICK)만 말풍선을 실제로 찾은 질문(기관 이름 + 직전 질문)으로 바꾼다. 이어받은 후속 질문(CONTEXT)은 사용자가 쓴 글 그대로.
        if (r.data.inherited && r.data.inherited.kind === 'CLARIFY_PICK' && str(r.data.question).trim()) turn.q = str(r.data.question).trim();
        st.qid = str(r.data.query_id);
        const a = r.data.answer || {};
        st.aiCode = a.mode === 'EXTRACT' && archive.aiStatus(a.fallback_cd) ? str(a.fallback_cd) : '';   // 가장 최근 답만
        const on = archive.aiOnOf(a);
        if (on !== null) st.aiOn = on;   // 모르는 답(DEMO 등)은 앞서 안 값을 지키고, 새 대화에서도 유지한다
        startAi(st, turn);               // ai_pending 이면 대기 줄 + 폴링(아니면 아무 일 없음)
        paintLog(); paintHist(); syncSend(); paintAiBand();
        live(archive.liveText(r.data));
        loadHist();
      } else {
        st.turns.splice(st.turns.indexOf(turn), 1);   // 낙관적으로 그린 질문을 되돌린다
        paintLog(); paintHist();
        if (!pick && !input.value) input.value = q;   // 쓰던 글을 입력칸에 되돌린다(단추로 고른 기관 이름은 입력칸에 넣지 않는다)
        report(r.status, archive.errCode(r.data), 'search');
        syncSend();
      }
    }
  }

  function openQuery(qid) {
    if (!S || !qid || S.sending || S.off) return;
    const st = S, my = ++seq;
    clearWait(); stopAi();
    msg('', false); fmsg(''); live(''); clearAiBand();
    api('GET', '/archive/queries/' + encodeURIComponent(qid), archive.BTN.histOpen).then(function (r) {
      if (S !== st || my !== seq) return;
      if (!(r.ok && r.data && r.data.answer)) { report(r.status, archive.errCode(r.data), 'history'); return; }
      st.turns = [{ q: str(r.data.question), resp: r.data, reopened: true }];   // reopened: 다시 연 되물음은 후속 질문으로 잇지 않는다(follow 끊김)
      st.qid = str(r.data.query_id || qid);
      if (st.side) { recSeq += 1; st.side = null; st.rid = ''; st.opener = null; paintSide(); }
      paintLog(); paintHist(); syncSend();
    });
  }

  function newChat() {
    if (!S || S.off) return;
    seq += 1; recSeq += 1; clearWait(); stopAi();
    S.turns = []; S.qid = ''; S.sending = false; S.side = null; S.rid = ''; S.opener = null; S.presetId = ''; S.aiCode = '';
    const i = el('ar-input'); if (i) i.value = '';
    msg('', false); fmsg(''); live('');
    paintAiBand(); paintSide(); paintLog(); paintHist(); syncSend();
    loadPresets(archive.BTN.newChat);
    if (i && i.focus) i.focus();
  }

  // 내 질문 기록에서 한 줄 지우기(숨김). 200·404(이미 없음)면 목록에서 뺀다 — 현재 대화였으면 [새 대화]와 같이 비운다.
  let hiding = false;
  function hideQuery(qid) {
    if (!S || !qid || S.sending || S.off || hiding) return;
    const st = S;
    // 공통 확인 창(dlg.confirm). 창이 없으면(옛 환경) 묻지 않고 진행한다. 창이 떠 있는 동안 또 눌러도 겹치지 않게 hiding 으로 막는다.
    if (root.dlg && root.dlg.confirm) {
      hiding = true;
      root.dlg.confirm({ title: '질문 지우기', text: '이 질문을 내 기록에서 지울까요?', go: '지우기', cancel: '취소', danger: true }).then(function (yes) {
        hiding = false;
        if (!yes || S !== st) return;
        doHide(st, qid);
      });
      return;
    }
    doHide(st, qid);
  }
  function doHide(st, qid) {
    if (hiding) return;
    hiding = true;
    fmsg('');
    api('POST', '/archive/queries/' + encodeURIComponent(qid) + '/hide', archive.BTN.histHide).then(function (r) {
      hiding = false;
      if (S !== st) return;
      if (r.status === 200 || r.status === 404) {
        const cur = st.qid === qid || st.turns.some(function (t) { return t && t.resp && t.resp.query_id === qid; });
        st.hist = st.hist.filter(function (h) { return h.id !== qid; });
        if (cur) newChat(); else paintHist();
      } else {
        fmsg(archive.hideErrorText(r.status));
      }
    });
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
        const g = chip.getAttribute('data-grp') || '';
        if (S && S.side && (g ? S.grp === g : S.rid === chip.getAttribute('data-rid'))) closeSide();   // 같은 칩을 다시 누르면 닫는다
        else openRecord(chip.getAttribute('data-rid'), chip.getAttribute('data-qid') || '', chip, g);
        return;
      }
      const hx = t.closest('.ar-hx');
      if (hx) { if (e.stopPropagation) e.stopPropagation(); hideQuery(hx.getAttribute('data-hide')); return; }
      const hi = t.closest('.ar-hi');
      if (hi) { openQuery(hi.getAttribute('data-qid')); return; }
      const pick = t.closest('.ar-pick');
      if (pick) {
        if (S && !S.sending && !aiBusy(S)) ask(archive.BTN.ask, { id: pick.getAttribute('data-inst') || '', name: pick.getAttribute('data-name') || '' });
        return;
      }
      const pre = t.closest('.ar-pre');
      if (pre && S && !S.sending && !aiBusy(S)) {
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
      else if (a === 'grp' && S && S.side) openRecord(act.getAttribute('data-rid'), S.sideQid || '', S.opener, S.grp);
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
      recSeq += 1; seq += 1; stopAi();
      fmsg(''); live('');
    }
    wire();
    paintLog(); paintHist(); paintPresets(); paintSide(); syncSend(); paintAiBand();
    if (!serverOk()) { msg('서버에 연결된 상태에서만 쓸 수 있습니다.', true); return; }
    msg('', false);
    loadHist();
    if (isNew || !S.presets.length) loadPresets(archive.BTN.newChat);
  };
  // 다른 탭으로 옮길 때: 날아가는 요청·패널 열기만 무효로 만들고 대화·패널·DOM 은 그대로 둔다(돌아오면 이어 보인다).
  // 사람이 바뀌었으면 mount 의 전환 감지가 폐기한다. 로그아웃·계정 전환은 forget 이 비운다.
  archive.unmount = function () {
    seq += 1; recSeq += 1; clearWait(); stopAi();
    if (!S) return;
    // 무효가 된 요청은 sending·'찾는 중' 줄·'불러오는 중' 패널을 풀어 주지 못하므로 여기서 거둔다(돌아와 멈춘 채로 보이지 않게).
    S.sending = false;
    S.aiCode = ''; paintAiBand();   // 화면을 떠나면 띠를 거둔다
    S.turns = S.turns.filter(function (t) { return !!t.resp; });
    if (S.side && S.side.state === 'loading') { S.side = null; S.rid = ''; S.opener = null; }
  };
  // 로그아웃·계정 전환: 앞 사람의 질문·답·패널을 상태와 숨은 DOM 에서 모두 거두고, 날아가는 요청·패널 열기는 무효로 만든다.
  archive.forget = function () {
    seq += 1; recSeq += 1; clearWait(); stopAi();
    S = null;
    paintAiBand();
    ['ar-log', 'ar-side', 'ar-hist', 'ar-presets'].forEach(function (id) { const n = el(id); if (n) n.innerHTML = ''; });
    const side = el('ar-side'); if (side) side.hidden = true;
    const app = el('ar-app'); if (app && app.classList) app.classList.remove('has-side');
    const i = el('ar-input'); if (i) { i.value = ''; i.disabled = false; i.placeholder = archive.PLACEHOLDER; }
    const b = el('ar-send'); if (b) b.disabled = true;
    fmsg(''); live('');
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = archive;
  else root.archive = archive;
})(typeof self !== 'undefined' ? self : this);
