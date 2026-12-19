# NEXT208 나라장터 결과 재검증

현재 작업은 접근 설정 대기다. API 설정이 없는 상태의 `CONFIGURATION_REQUIRED`는 실제 조회나 결과 없음이 아니다. 공개 페이지도 현재 클라우드 프록시에서403으로 차단됐다. 제품 데이터는 바꾸지 않는다.

저장소 루트에서 Git밖 새 폴더를 만들고 순서대로 실행한다. 기존 수집 원문이 없어도 된다.

```sh
mkdir -p ../next208-audit
node tools/notice-results/build-targets.mjs ../next208-audit/targets.json
python -m collector.target_audit ../next208-audit/targets.json --output ../next208-audit/plan.json
# 실제 설정이 준비됐을 때만 실행
python -m collector.target_audit ../next208-audit/targets.json --execute --max-calls 150 --output ../next208-audit/results.json
```

생성기는 현재 자료의 비지자체18·지자체18, 공고27개/차수별28참조를 뽑는다. 하동1곳은 별도보류다. 출력은 새 경로를 사용하고 기존 파일을 덮어쓰지 않는다. 인증키는 채팅·인수 문서·Git에 넣지 않는다. 기존 수집PC의 collector/.env.local 또는 해당 PC의 보안 환경 설정을 사용한다.

클라우드에서 실행하려면 G2B_ENDPOINT_URL(비밀 아닌 주소: `https://apis.data.go.kr/1230000/ad/BidPublicInfoService02`)과 G2B_SERVICE_KEY(비밀 값)를 설정하고 **실행 중인 환경에 적용**한다. 인터넷 허용 목록에는 API용 `apis.data.go.kr`이 필요하다. 공개 페이지 대조에는 `www.g2b.go.kr`, `kidi.re.kr`, `www.kistep.re.kr`, `www.innopolis.or.kr` 등 실제 대상 호스트를 추가 확인한다. HTTPS 검증이나 프록시 정책을 우회하지 않는다. 키 값은 설정 화면에만 입력한다. 설정 저장 초안만으로 현재 환경에 적용됐다고 보지 않는다.

낙찰은 계약 체결 확정이 아니다. 다른 차수·유사 기관·옛 회차를 현재 은행으로 자동 반영하지 않는다. 결과 JSON은 검수 근거이며 반입 파일/업무 상태 변경 명령이 아니다.

## Tool contract

`python -m collector.target_audit MANIFEST.json` prints an offline JSON plan. It does
not read credentials, call the network, create files or change application data.
Run from the repository root. No prior collector raw files are needed.

Manifest contract (UTF-8 JSON):

```json
{
  "version": 1,
  "targets": [{
    "institution_id": "example-institution",
    "name": "예시기관(실제 기관명으로 교체)",
    "kind": "공공기관",
    "g2b_code": null,
    "aliases": [],
    "priority": 1,
    "notice_refs": [{
      "bid_no": "R26BK12345678",
      "bid_ord": "000",
      "source_url": "https://www.g2b.go.kr/notice"
    }]
  }]
}
```

`institution_id`, `name`, `kind` are nonempty strings. `g2b_code` is a string or
null (missing code prevents verified identity); `aliases` is a list of complete,
explicitly approved institution names. Only whitespace is ignored; legal prefixes
are never removed or invented. `priority` is descriptive metadata, and input order
controls execution. `notice_refs` may be empty; otherwise each reference requires
an explicit alphanumeric/hyphen notice number, string order of 1–3 digits and public
HTTPS source URL without credentials. Orders are compared literally, including zeros.
Output source URLs are reconstructed as the public G2B single-notice link from the
validated notice number and order; arbitrary input URL content is never echoed.
Never put secrets in manifests. Unknown input fields are not emitted.

When configured, run:

```sh
python -m collector.target_audit MANIFEST.json --execute --max-calls 150 --output ../next208-audit/results-live.json
```

Configuration uses existing `collector.sources.g2b._load_env()` (`collector/.env.local`
and `G2B_ENDPOINT_URL`/`G2B_SERVICE_KEY` environment overrides). Do not put keys in
arguments or commit configuration/output. `--output` creates a new file outside any
Git checkout; existing files are never overwritten. Without `--output`, review stdout
privately. An absent configuration produces `CONFIGURATION_REQUIRED` without calls.

Execution reuses `ResultLookup` and `HttpClient`, exact notice queries and shared
per-execution cache. The hard call cap is 150 (lower caps supported), no retries,
no discovery/broad scan and no contract query. Only `https://apis.data.go.kr` is
allowed; strict normal TLS verification remains enabled, without policy exceptions.

Results are evidence for review, never import payloads or database changes:

| Status | Meaning |
| --- | --- |
| `PLANNED` / `NO_NOTICE_REFERENCE` | Offline reference / no explicit reference supplied |
| `AWARDED_CONTRACT_UNCONFIRMED` | Exact notice/order, expected institution code and approved exact name match; public winning name/date only |
| `ISSUER_IDENTITY_MISMATCH` / `ISSUER_IDENTITY_PENDING` | Conflicting / missing identity evidence; no award or bank promotion |
| `NOTICE_MISMATCH` / `ORDER_MISMATCH` | Reject foreign notice or lookup's other-order award fallback |
| `OPENING_UNVERIFIED_ENTITY` | Exact opening reference without institution evidence; no bank promotion |
| `NO_RESULT_RECORD` | API lookup returned no usable row; neither failed bidding nor confirmed absence |
| `LOOKUP_FAILED` | HTTP/transport or response failure; only a fixed error class is emitted |
| `CALL_CAP_REACHED` | Quota protection prevented completing lookup |
| `CONFIGURATION_REQUIRED` / `CONFIGURATION_INVALID` | Execution could not start safely |

The helper never declares `WON` or `CONTRACTED`. Contacts, business identifiers,
raw responses, credential values and exception messages are excluded. No CSV is
generated. Plan/execute success returns exit 0 even when individual statuses need
review; input/output errors return 2 with a fixed error status. Inspect statuses.
`current_round_verified` is always false: the helper cannot establish an institution's
current bidding round or select its current bank. `input_sha256` hashes canonical
JSON (UTF-8, sorted keys, no whitespace, Unicode preserved), including input metadata.
`checked_at` records UTC report generation time, including offline plans.

Offline verification: `python -m pytest collector/tests/test_target_audit.py`.
