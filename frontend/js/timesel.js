(function (root) {
  'use strict';
  // 시작 시각 입력(24시 기준): 시(00~23)·분 select 둘. type=time 은 한국어 Windows 에서 오전/오후로 보일 수 있어 쓰지 않는다(사용자 12-14).
  // 값은 'HH:mm'(서버 TIME 정규식 ([01][0-9]|2[0-3]):[0-5][0-9] 과 같음). 둘 다 비면 '' = 시간 없음. 행사 일정 수정 창(eventsched)과 기관 상세 4단계 발표·협약식(preptask)이 같이 쓴다.
  const timeSel = {};
  const RE = /^([01]\d|2[0-3]):([0-5]\d)$/;
  timeSel.MINUTES = ['00', '10', '20', '30', '40', '50'];
  timeSel.parts = function (v) { const m = RE.exec(String(v == null ? '' : v).trim()); return m ? { h: m[1], m: m[2] } : { h: '', m: '' }; };
  // 시·분 값 → 보낼 값. 둘 다 비면 ''. 하나만 있으면 '시:' / ':분' 그대로 둬서 검사가 막는다.
  timeSel.join = function (h, m) { return (h || m) ? (h || '') + ':' + (m || '') : ''; };
  // id = 묶음 id(시·분 select 는 id-h·id-m). o = { label: 읽는 이름 앞부분(기본 '시작 시각'), labelledby: 보이는 글 id(선택), attr: select 둘에 붙일 속성 문자열(예: ' disabled') }
  timeSel.html = function (id, value, o) {
    const op = o || {}, p = timeSel.parts(value), a = op.attr || '', lb = op.label || '시작 시각';
    const two = function (n) { return (n < 10 ? '0' : '') + n; };
    let hs = '<option value="">시</option>', ms = '<option value="">분</option>';
    for (let h = 0; h < 24; h++) hs += '<option value="' + two(h) + '"' + (two(h) === p.h ? ' selected' : '') + '>' + two(h) + '</option>';
    const mins = timeSel.MINUTES.slice();
    if (p.m && mins.indexOf(p.m) < 0) { mins.push(p.m); mins.sort(); }   // 기존 값의 분이 목록에 없으면 그 값도 옵션으로(잃지 않게)
    mins.forEach(function (m) { ms += '<option value="' + m + '"' + (m === p.m ? ' selected' : '') + '>' + m + '</option>'; });
    return '<span class="tsel" id="' + id + '" role="group"' + (op.labelledby ? ' aria-labelledby="' + op.labelledby + '"' : ' aria-label="' + lb + '"') + '>' +
      '<select id="' + id + '-h" aria-label="' + lb + ' 시"' + a + '>' + hs + '</select><span aria-hidden="true">:</span>' +
      '<select id="' + id + '-m" aria-label="' + lb + ' 분"' + a + '>' + ms + '</select></span>';
  };
  // 화면에서 읽기. find(id) = 요소 또는 null.
  timeSel.read = function (find, id) {
    const h = find(id + '-h'), m = find(id + '-m');
    return timeSel.join(h ? h.value : '', m ? m.value : '');
  };
  // 이벤트 대상이 이 묶음의 select 인가
  timeSel.isPart = function (target, id) { return !!target && (target.id === id + '-h' || target.id === id + '-m'); };

  if (typeof module !== 'undefined' && module.exports) module.exports = timeSel;
  else root.timeSel = timeSel;
})(typeof self !== 'undefined' ? self : this);
