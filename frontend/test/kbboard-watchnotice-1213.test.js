'use strict';
// 12-13 버그: 관심 탭 빈 상태 [입찰 공고 현황으로](#hb-watch-notice, class hb-tag)가 hb-tag 분기에서 처리되지 않아 눌러도 아무 일 없었다.
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');

const code = fs.readFileSync(path.join(__dirname, '..', 'js', 'kbboard.js'), 'utf8');

test('hb-tag 분기 안에서 hb-watch-notice 가 openNotice 를 부른다', function () {
  const start = code.indexOf("if (btn.classList.contains('hb-tag')) {");
  assert.ok(start > 0, 'hb-tag 분기를 찾지 못함');
  const end = code.indexOf('return;', start);
  const branch = code.slice(start, end);
  assert.ok(/btn\.id === 'hb-watch-notice'\)\s*openNotice\(''\)/.test(branch), 'hb-tag 분기 안에 hb-watch-notice -> openNotice 처리가 없다');
});

test('빈 상태 단추는 hb-tag 클래스에 id hb-watch-notice 로 그려진다', function () {
  assert.ok(/class="hb-tag" id="hb-watch-notice"/.test(code));
});
