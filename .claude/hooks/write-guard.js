// write-guard.js — PreToolUse(Edit|Write|NotebookEdit) 경로 가드. 쓰기용 에이전트(-write)만 검사한다.
// 메인 세션과 읽기 전용 에이전트(Edit·Write가 없음)는 그대로 통과한다.
// 쓰기용 에이전트로 판정된 뒤에는 실패 시 거부(fail closed): 경로 없음, 저장소 밖, 허용 목록 밖, 모르는 에이전트.
// 단, 입력 JSON 자체를 해석하지 못하면 누가 부른 것인지 알 수 없으므로 통과시킨다(메인 작업을 막지 않기 위해 — 의도된 동작).
// 거부는 exit 2 + stderr(에이전트에게 보인다). 근거: security 2026-11-02 사후 검토 중-1, handoff/agents/README.md.
const path = require('path');

const ALLOW = {
  // 역할 정의(.claude/agents/frontend-dev-write.md)와 같은 범위: frontend/data/·vendor/·geo/ 등은 제외
  'frontend-dev-write': [/^frontend\/index\.html$/, /^frontend\/js\/[^/]+\.js$/, /^frontend\/test\/[^/]+\.js$/],
  'backend-dev-write': [/^kgi-ggreport-web\//]
};
// 허용 목록 안이어도 막는다: 비밀번호 설정, 다음 훅·커밋 때 실행되는 경로.
const DENY = [
  /^\.claude\//, /^\.git\//, /^agent-dashboard\//,
  /(^|\/)config\/application\.properties$/, /(^|\/)\.mylogin\.cnf$/
];

function deny(msg) {
  process.stderr.write('write-guard: ' + msg + '\n');
  process.exit(2);
}

let raw = '';
process.stdin.on('data', (d) => { raw += d; });
process.stdin.on('end', () => {
  let p;
  try { p = JSON.parse(raw); } catch (e) { process.exit(0); }   // 메인 여부를 알 수 없으면 막지 않는다(아래에서 -write만 판정)
  const agent = String(p.agent_type || '');
  // 플러그인 에이전트(`<plugin>:<name>`)는 대부분 모든 도구를 갖지만 이 저장소에서는 검토 용도로만 쓴다 → 쓰기 금지(2026-11-02)
  if (agent.includes(':')) deny('플러그인 에이전트는 파일을 쓸 수 없습니다(검토 전용): ' + agent);
  if (!agent.endsWith('-write')) process.exit(0);
  const rules = ALLOW[agent];
  if (!rules) deny('등록되지 않은 쓰기 에이전트: ' + agent);
  const ti = p.tool_input || {};
  const target = ti.file_path || ti.notebook_path;
  if (!target) deny('대상 경로가 없습니다');
  const root = process.env.CLAUDE_PROJECT_DIR || p.cwd || process.cwd();
  // Windows(NTFS)는 대소문자를 구분하지 않고 끝 점·공백을 버리며 ':'는 ADS 별칭이다 → 소문자로 비교하고 별칭은 거부(security PUSH-GATE 2026-11-02 중)
  const rel = path.relative(path.resolve(root), path.resolve(root, target)).split(path.sep).join('/').toLowerCase();
  if (!rel || rel.startsWith('..') || path.isAbsolute(rel)) deny('저장소 밖 경로: ' + target);
  if (/:|[. ](\/|$)/.test(rel)) deny('허용하지 않는 경로 표기: ' + target);
  if (DENY.some((re) => re.test(rel))) deny('쓰기 금지 경로: ' + rel);
  if (!rules.some((re) => re.test(rel))) deny(agent + '의 허용 경로 밖: ' + rel);
  // 이미 커밋된 DB 마이그레이션(NNN_*.sql)은 고치지 못한다 — 바뀌면 apply-mysql이 체크섬 불일치로 전체 적용을 멈춘다(018·026·045·013 재발, 2026-12-04).
  // 새 번호 파일 추가는 허용. git 판정이 실패하면 막는다(fail closed).
  if (/^kgi-ggreport-web\/src\/main\/resources\/db\/(mysql|oracle)\/\d{3}_[^/]+\.sql$/.test(rel)) {
    // Windows는 대소문자·8.3 짧은 이름이 같은 파일로 가므로 실제 경로 표기로 바꿔 git에 묻는다(qa P2-4). 아직 없는 파일(새 번호)은 원래 표기 그대로.
    let abs = path.resolve(root, target);
    try { abs = require('fs').realpathSync.native(abs); } catch (e) { /* 새 파일 */ }
    let rootReal = path.resolve(root);
    try { rootReal = require('fs').realpathSync.native(rootReal); } catch (e) { /* 그대로 */ }
    const relOrig = path.relative(rootReal, abs).split(path.sep).join('/');
    let committed = true;
    try {
      const out = require('child_process').execFileSync('git', ['ls-tree', '--name-only', 'HEAD', '--', relOrig], { cwd: path.resolve(root), encoding: 'utf8' });
      committed = out.trim() !== '';
    } catch (e) { deny('커밋 여부를 확인하지 못해 막습니다: ' + rel); }
    if (committed) deny('이미 커밋된 DB 마이그레이션은 고칠 수 없습니다(apply-mysql 체크섬 불일치) — 새 번호 파일로 추가하세요: ' + rel);
  }
  process.exit(0);
});
