'use strict';
// 12-13 밤: 사유·의견 칸 아래 '개인정보를 적지 마세요' 안내를 화면의 모든 창에서 지운다(사용자 결정 ⓐ).
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const prep = require('../js/prep.js');
const tc = require('../js/tchange.js');

const JS_DIR = path.join(__dirname, '..', 'js');

test('1 frontend/js 어디에도 개인정보 경고 안내 문장이 남지 않는다(오류 응답 문구 제외)', function () {
  const left = [];
  fs.readdirSync(JS_DIR).filter(function (f) { return /\.js$/.test(f); }).forEach(function (f) {
    fs.readFileSync(path.join(JS_DIR, f), 'utf8').split('\n').forEach(function (line, i) {
      if (line.indexOf('서류 이름에는 개인정보를 적지 않습니다') >= 0) return;   // preptask 오류 응답(안내 줄 아님)
      if (/개인정보[^.\n]{0,30}적지 마세요|주민등록번호[^.\n]{0,20}적지 마세요/.test(line)) left.push(f + ':' + (i + 1));
    });
  });
  assert.deepStrictEqual(left, []);
});

test('2 제안 준비 창(개설·변경·확정 취소·파일 삭제·중단)에 개인정보 안내가 없고 동작 안내는 남는다', function () {
  ['open', 'unconfirm', 'void', 'abort'].forEach(function (k) {
    const b = prep.modalBodyHtml({ kind: k, reason: '', sel: [], candState: 'ok', cands: [] }, {});
    assert.ok(b.indexOf('개인정보') < 0, k);
    if (k !== 'void') assert.ok(b.indexOf('pp-rhint') < 0, k);   // 파일 삭제만 '(사유 없음)' 안내 줄이 남는다
  });
  const chg = prep.modalBodyHtml({ kind: 'open', change: true, locked: false, reason: '', sel: [], candState: 'ok', cands: [] }, {});
  assert.ok(chg.indexOf('개인정보') < 0 && chg.indexOf('id="pp-reason"') > 0);
  const vd = prep.modalBodyHtml({ kind: 'void', reason: '' }, {});
  assert.ok(vd.indexOf('비워 두면 &#39;(사유 없음)&#39;으로 기록됩니다.') > 0 && vd.indexOf('개인정보') < 0);
});

test('3 메모 창(결재 없이 저장)은 기록 안내만 남는다', function () {
  const h = tc.memoDialogHtml({ regionName: '서울', name: '종로구청', memo: '' });
  assert.ok(h.indexOf('결재 없이 바로 저장됩니다. 고친 사람·시각은 기록에 남습니다.') > 0 && h.indexOf('개인정보') < 0);
});
