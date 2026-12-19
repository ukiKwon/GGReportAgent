// 국민은행이 현 금고(1·2금고 합산)인 지자체 — 행안부 「2026년 지방자치단체 금고지정 현황」(2026.1.1. 기준,
// 지방재정365 통합자료실 xlsx)에서 금고은행이 '국민은행'인 회계를 모두 뽑았다(NEXT 77·14, 2026-11-11 9f).
// slot: 일반회계를 맡으면 1(1금고·주금고), 일반회계 밖 회계만 맡으면 2(2금고·부금고 — 특별회계·기금 일부).
// 현 약정 기준이다. 2026 회차 결과로 2027년부터 바뀌는 곳은 next에 적었다(기사·공고 원문, 입찰 현황판 행의 '회차 소식' 줄 — kbboard.js).
// key = logic.instKey(region|name). 이전 판(11-11 오전, 기사 문장 6곳)은 모두 이 표로 재확인됐다.
// 72 약정 기록(DB)이 생기면 이 파일을 대체한다.
(function (root) {
  const SRC = '행정안전부 지방재정365 2026 금고지정 현황(2026.1.1. 기준)';
  root.KB_VERIFIED = [
    // ── 1금고(일반회계) ──
    { key: '11|광진구청', name: '광진구청', slot: 1, src_date: '2026-01-01',
      quote: SRC + ': 일반회계·기타특별(2)·기금(14) 국민은행, 약정 2023-01-01~2026-12-31', next: '2026 회차 [뉴스 검색] 국민은행 수성(기사 2026-11-04) · 지정 공고 2026-11-03 · [AI 추정] 약정 2027-01-01~2030-12-31(KB 발표 2026-11-25)' },
    { key: '11|동대문구청', name: '동대문구청', slot: 1, src_date: '2026-01-01',
      quote: SRC + ': 일반회계·기타특별(3)·기금(15) 국민은행, 약정 2023-01-01~2026-12-31', next: 'KB국민 재선정 · 약정 2027-01-01~2030-12-31(2026-10-21 체결)' },
    { key: '11|도봉구청', name: '도봉구청', slot: 1, src_date: '2026-01-01',
      quote: SRC + ': 일반회계·기타특별(4)·기금(17) 국민은행, 약정 2023-01-01~2026-12-31', next: '2026 회차 [뉴스 검색] 국민은행 수성(기사 2026-11-04)' },
    { key: '11|노원구청', name: '노원구청', slot: 1, src_date: '2026-01-01',
      quote: SRC + ': 일반회계·기타특별(6)·기금(15) 국민은행, 약정 2023-01-01~2026-12-31', next: '2026 회차 [뉴스 검색] 국민은행 수성(기사 2026-11-04)' },
    { key: '11|동작구청', name: '동작구청', slot: 1, src_date: '2026-01-01',
      quote: SRC + ': 일반회계·기타특별(3)·기금(18) 국민은행, 약정 2023-01-01~2026-12-31', next: '2026 회차 국민은행 수성 · 결과 공고 2026-11-05 · [AI 추정] 약정 2027-01-01~2030-12-31(KB 발표 2026-11-25, 경기신문 2026-11-30)' },
    // ── 2금고(일부 회계) ──
    { key: '26|부산광역시', name: '부산광역시', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별·공기업특별 국민은행(일반회계는 부산은행), 약정 2025-01-01~2028-12-31' },
    { key: '26|부산 동구청', name: '부산 동구청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별·기금2 국민은행(일반회계는 부산은행), 약정 2023-01-01~2026-12-31', next: '부금고 국민은행 유지 · 약정 2027-01-01~2030-12-31(지정 공고 제2026-936호, 2026-10-30)' },
    { key: '26|연제구청', name: '연제구청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별2·기금2 국민은행, 약정 2024-01-01~2027-12-31' },
    { key: '26|사상구청', name: '사상구청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별2·기금2 국민은행, 약정 2025-01-01~2028-12-31' },
    { key: '46|광주 남구청', name: '광주 남구청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별(3)·기금(11) 국민은행(일반회계는 광주은행), 약정 2026-01-01~2029-12-31' },
    { key: '46|광주 북구청', name: '광주 북구청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기금(9) 국민은행(일반회계는 광주은행), 약정 2026-01-01~2029-12-31' },
    { key: '41|구리시청', name: '구리시청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별·공기업특별 국민은행(일반회계는 농협), 약정 2026-01-01~2029-12-31' },
    { key: '41|하남시청', name: '하남시청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별(6)·공기업특별(2)·기금(13) 국민은행(일반회계는 농협), 약정 2023-01-01~2026-12-31' },
    { key: '43|청주시청', name: '청주시청', slot: 2, src_date: '2026-01-01', leaves: '2027',   // leaves: 화면에 '2027년부터 다른 은행' — 아래 next 문장이 근거
      quote: SRC + ': 기금2 국민은행, 약정 2023-01-01~2026-12-31', next: '2027~2030은 1금고 농협·2금고 신한(기사 2026-09-30) — 국민은행 빠짐' },
    { key: '47|의성군청', name: '의성군청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기금 국민은행, 약정 2025-01-01~2028-12-31' },
    { key: '47|울진군청', name: '울진군청', slot: 2, src_date: '2026-01-01',
      quote: SRC + ': 기타특별·공기업특별·기금 국민은행, 약정 2026-01-01~2028-12-31' }
  ];
  // 2027년부터 국민은행이 맡기로 선정된 기관 — 지금 은행은 아니라 현재 목록(KB_VERIFIED)과 겹치지 않게 따로 둔다(사용자 11-16, 입찰 현황판 '2027년부터 국민은행' 묶음).
  // 값은 각 기관 sources(institutions.js·institutions_nonmuni.js)에 적힌 것만. term은 원문에 약정 기간이 있을 때만(강북·영등포는 비움).
  // now = 2026년 지금 금고 은행(sources '현 금고'·더게티뉴스 11-04 표 '기존 은행', data-auditor 11-16 대조). 전북대병원은 저장소에 근거가 없어 비움.
  root.KB_NEXT = [
    { key: '11|중랑구청', name: '중랑구청', from: '2027', now: '우리은행', term: '2027~2030', src_date: '2026-11-04',
      url: 'https://www.ngetnews.com/news/articleView.html?idxno=555569', quote: '국민은행 선정(우리은행에서 이동), 약정 2027~2030' },
    { key: '11|강북구청', name: '강북구청', from: '2027', now: '신한은행', term: '2027~2030', src_date: '2026-11-04',
      url: 'https://www.ngetnews.com/news/articleView.html?idxno=555569', quote: '국민은행 신규(지정 결과 공고 제2026-1493호, 2026-10-13) · [AI 추정] 약정 2027~2030(KB 11곳 일괄 발표 2026-11-25)' },
    { key: '11|영등포구청', name: '영등포구청', from: '2027', now: '우리은행', term: '2027~2030', src_date: '2026-11-04',
      url: 'https://www.ngetnews.com/news/articleView.html?idxno=555569', quote: '국민은행 선정(우리은행에서 이동, 지정 결과 공고 제2026-2038호, 2026-10-29) · [AI 추정] 약정 2027~2030(KB 11곳 일괄 발표 2026-11-25)' },
    { key: '11|성북구청', name: '성북구청', from: '2027', now: '우리은행', term: '2027~2030', src_date: '2026-11-25',
      url: 'https://www.hankyung.com/article/202611259374i', quote: '[AI 추정] 국민은행 신규 선정(우리은행에서 이동), 약정 2027~2030 — 계획 공고 제2026-1393호(2026-08-27) 원문, 결과 공고일 미확인' },
    { key: '11|송파구청', name: '송파구청', from: '2027', now: '우리은행', term: '2027~2030', src_date: '2026-10-06',
      url: 'https://www.hankyung.com/article/2026100662561', quote: '국민은행 선정(우리은행에서 이동), 약정 2027~2030' },
    { key: '11|강동구청', name: '강동구청', from: '2027', now: '우리은행', term: '2027~2030', src_date: '2026-11-04',
      url: 'https://www.ngetnews.com/news/articleView.html?idxno=555569', quote: '국민은행 선정(우리은행에서 이동), 약정 2027~2030' },
    { key: '45|전북대학교병원', name: '전북대학교병원', from: '2027', term: '2027~2031', src_date: '2026-09-16',
      url: 'https://www.jjan.kr/article/20260928500503', quote: '우선협상대상자 국민은행(2026-09-16), 약정 2027~2031(5년) — 본계약 미확인(2026-09-28 기사 기준, 이후 보도 못 찾음)' }
  ];
  // NEXT 210: 사실별 출처. 현 금고·현 약정 통계와 차기 선정·차기 계획기간을 섞지 않는다.
  // 공고 제목/목록 확인은 선정 은행 또는 계약 체결의 공식 확인을 뜻하지 않는다.
  const fact = function (kind, evidence, reference) { return { kind: kind, evidence: evidence, reference: reference || '' }; };
  const unknown = function () { return fact('UNKNOWN', '이 사실을 확인한 근거가 기존 자료에 명시되지 않음'); };
  const news = function (evidence, reference) { return fact('NEWS_SEARCH', evidence, reference); };
  const ai = function (evidence, reference) { return fact('AI_ESTIMATE', evidence, reference); };
  const official = function (evidence, reference) { return fact('OFFICIAL_NOTICE', evidence, reference); };
  const GETNEWS = 'https://www.ngetnews.com/news/articleView.html?idxno=555569';
  const NEXT_FACTS = {
    '11|광진구청': {
      next_bank: news('국민은행 수성은 2026-11-04 기사 근거', GETNEWS),
      next_period: ai('차기 약정기간은 [AI 추정] 표기된 KB 발표 2026-11-25 근거', 'KB 발표 2026-11-25'),
      notice: official('지정 공고 제2026-1409호(2026-11-03)는 eminwon 목록 확인; 은행·기간 원문 확인과 별개', 'https://gwangjin.eminwon.seoul.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do')
    },
    '11|동대문구청': {
      next_bank: news('KB국민 재선정·2026-10-21 체결은 기존 자료에 기사 근거로 기록', '동대문구 재선정·약정 체결 보도(2026-10-21)'),
      next_period: news('차기 2027-01-01~2030-12-31은 기존 자료에 기사 근거로 기록; 체결 문구만으로 공식 승격하지 않음', '동대문구 재선정·약정 체결 보도(2026-10-21)'),
      notice: official('지정 공고 제2026-1459호(2026-10-01)는 eminwon 목록 확인', 'https://eminwon.ddm.go.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do')
    },
    '11|도봉구청': {
      next_bank: news('국민은행 수성은 2026-11-04 기사 근거', GETNEWS),
      next_period: news('차기 2027~2030은 기존 자료의 선정 보도 근거', GETNEWS)
    },
    '11|노원구청': {
      next_bank: news('국민은행 수성은 2026-11-04 기사 근거', GETNEWS),
      next_period: news('차기 2027~2030은 기존 자료의 회차 종료 기사 근거', GETNEWS)
    },
    '11|동작구청': {
      next_bank: news('국민은행 수성은 회차 소식의 보도 근거; 결과 공고 자료에는 선정 은행 미확인으로 기록', 'KB 발표 2026-11-25, 경기신문 2026-11-30'),
      next_period: ai('차기 약정기간은 [AI 추정] 표기된 보도 근거', 'KB 발표 2026-11-25, 경기신문 2026-11-30'),
      notice: official('결과 공고 제2026-1809호(2026-11-05)는 eminwon 목록 확인; 선정 은행 미확인', 'https://dongjak.eminwon.seoul.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do')
    },
    '26|부산 동구청': {
      next_bank: official('지정 공고 제2026-936호 원문·첨부 hwpx에서 부금고 국민은행 확인', 'https://eminwon.bsdonggu.go.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do'),
      next_period: official('지정 공고 원문·첨부 hwpx의 차기 약정 2027-01-01~2030-12-31; 계약 체결 여부와 별개', 'https://eminwon.bsdonggu.go.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do'),
      notice: official('지정 공고 제2026-936호(2026-10-30) 원문·첨부 hwpx 확인', 'https://eminwon.bsdonggu.go.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do')
    },
    '43|청주시청': {
      next_bank: news('차기 1금고 농협·2금고 신한은 2026-09-30 보도; 결과 공고 원문 미확인', 'https://v.daum.net/v/20260930185458286'),
      next_period: news('차기 2027~2030은 2026-09-30 보도', 'https://v.daum.net/v/20260930185458286')
    }
  };
  root.KB_VERIFIED.forEach(function (entry) {
    entry.provenance = Object.assign({
      current_bank: fact('OFFICIAL_STATISTICS', entry.quote, SRC),
      current_period: fact('OFFICIAL_STATISTICS', entry.quote, SRC),
      next_bank: unknown(), next_period: unknown(), notice: unknown()
    }, NEXT_FACTS[entry.key] || {});
  });
  root.KB_NEXT.forEach(function (entry) {
    const inferred = entry.key === '11|성북구청';
    entry.provenance = {
      current_bank: unknown(), current_period: unknown(),
      next_bank: inferred ? ai('국민은행 신규 선정은 기존 [AI 추정] 표기; 결과 공고일 미확인', entry.url) :
        news(entry.key === '45|전북대학교병원' ? '우선협상대상자 국민은행은 기사 근거; 본계약 미확인' : '국민은행 선정은 기존 기사 근거; 공고 목록과 은행 선정 확인은 별개', entry.url),
      next_period: /11\|(강북구청|영등포구청)/.test(entry.key) ? ai('차기 약정기간은 기존 [AI 추정] 표기된 KB 11곳 일괄 발표 근거', 'KB 11곳 일괄 발표 2026-11-25') :
        news('차기 기간은 기존 기사 근거; 체결 확인을 뜻하지 않음', entry.url),
      notice: unknown()
    };
    if (entry.key === '11|성북구청') {
      entry.provenance.current_bank = official('2022 지정 공고 원문에서 현 우리은행 확인', 'https://www.sb.go.kr/www/selectEminwonView.do?key=6977&notAncmtMgtNo=31393');
      entry.provenance.current_period = official('2022 지정 공고 원문 현 약정 2023-01-01~2026-12-31', 'https://www.sb.go.kr/www/selectEminwonView.do?key=6977&notAncmtMgtNo=31393');
      entry.provenance.next_period = official('2026 계획 공고 원문의 계획 약정기간 2027-01-01~2030-12-31; 선정 은행·계약 체결을 증명하지 않음', 'https://www.sb.go.kr/www/selectEminwonView.do?key=6977&notAncmtMgtNo=44442&notAncmtSeCode=');
      entry.provenance.notice = official('계획 공고 제2026-1393호(2026-08-27) 원문 확인; 결과 공고일 미확인', 'https://www.sb.go.kr/www/selectEminwonView.do?key=6977&notAncmtMgtNo=44442&notAncmtSeCode=');
    }
    if (entry.key === '11|강북구청') entry.provenance.notice = official('지정 결과 공고 제2026-1493호(2026-10-13)는 eminwon 목록 확인; 국민 신규는 기사 근거', 'https://eminwon.gangbuk.go.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do');
    if (entry.key === '11|영등포구청') entry.provenance.notice = official('지정 결과 공고 제2026-2038호(2026-10-29)는 eminwon 목록 확인; 국민 선정은 기사 근거', 'https://eminwon.ydp.go.kr/emwp/gov/mogaha/ntis/web/ofr/action/OfrAction.do');
    if (entry.key === '45|전북대학교병원') entry.provenance.notice = official('나라장터 1차 공고일 2026-08-24(R26BK01692842); 우선협상·본계약 확인과 별개', 'https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=R26BK01692842&bidPbancOrd=000');
  });
  if (typeof module !== 'undefined' && module.exports) module.exports = root.KB_VERIFIED;
})(typeof window !== 'undefined' ? window : globalThis);
