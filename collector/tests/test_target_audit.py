"""Offline targeted results audit: identity, provenance, quota and secret boundaries."""
import copy
import json
from urllib.parse import quote

import pytest

from collector.httpclient import FetchHttpError
from collector.target_audit import audit, classify, main

SECRET = "secret+/credential"
ENV = {"G2B_ENDPOINT_URL": "https://apis.data.go.kr/1230000", "G2B_SERVICE_KEY": SECRET}
TARGET = {"institution_id": "keit", "name": "한국산업기술기획평가원", "kind": "public",
          "g2b_code": "CODE1", "aliases": ["재단법인 한국산업기술기획평가원"], "priority": 1,
          "notice_refs": [{"bid_no": "R26BK12345678", "bid_ord": "000",
                           "source_url": "https://www.g2b.go.kr/notice?bid=R26BK12345678"}]}
ROW = {"bidNtceNo": "R26BK12345678", "bidNtceOrd": "000", "dminsttCd": "CODE1",
       "dminsttNm": "한국산업기술기획평가원", "bidwinnrNm": "가나은행", "fnlSucsfDate": "2026-12-01",
       "tel": "010-secret-contact", "opengCorpInfo": "private-bidders"}


class Api:
    def __init__(self, awards=(), openings=(), fail=False):
        self.awards, self.openings, self.fail = awards, openings, fail
        self.calls = 0

    def get(self, url, verify=True):
        assert verify is True
        assert url.startswith("https://apis.data.go.kr/1230000/as/ScsbidInfoService/")
        assert "inqryDiv=4&bidNtceNo=R26BK12345678" in url
        self.calls += 1
        if self.fail:
            raise FetchHttpError(SECRET)
        rows = self.awards if "getScsbidListSttusServc" in url else self.openings
        return json.dumps({"response": {"header": {"resultCode": "00"}, "body": {"items": rows}}}).encode(), None


def run(api, **kwargs):
    return audit({"version": 1, "targets": [copy.deepcopy(TARGET)]}, execute=True, env=ENV, http=api, **kwargs)


def status(row):
    return classify(TARGET, TARGET["notice_refs"][0], {"award": row})["status"]


def test_exact_award_minimal_evidence_without_contract_promotion():
    report = run(Api([ROW]))
    result = report["results"][0]
    assert result["status"] == "AWARDED_CONTRACT_UNCONFIRMED"
    assert result["award"] == {"bidwinnrNm": "가나은행", "fnlSucsfDate": "2026-12-01"}
    assert report["calls"] == 1
    assert result["current_round_verified"] is False
    assert result["source_url"] == "https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=R26BK12345678&bidPbancOrd=000"
    assert report["checked_at"].endswith("+00:00")
    assert "contact" not in json.dumps(report) and "private-bidders" not in json.dumps(report)


@pytest.mark.parametrize("change, expected", [
    ({"dminsttNm": "한국과학기술기획평가원"}, "ISSUER_IDENTITY_MISMATCH"),
    ({"dminsttNm": "한국산업기술기획평가원 연구소"}, "ISSUER_IDENTITY_MISMATCH"),
    ({"dminsttNm": "재단법인 한국산업기술기획평가원"}, "AWARDED_CONTRACT_UNCONFIRMED"),
    ({"dminsttNm": "한국 산업기술기획평가원"}, "AWARDED_CONTRACT_UNCONFIRMED"),
    ({"dminsttNm": "(재)한국산업기술기획평가원"}, "ISSUER_IDENTITY_MISMATCH"),
    ({"dminsttCd": "WRONG"}, "ISSUER_IDENTITY_MISMATCH"),
    ({"dminsttCd": ""}, "ISSUER_IDENTITY_PENDING"),
    ({"dminsttNm": ""}, "ISSUER_IDENTITY_PENDING"),
    ({"bidNtceNo": "OTHER"}, "NOTICE_MISMATCH"),
    ({"bidNtceOrd": "001"}, "ORDER_MISMATCH"),
])
def test_identity_and_exact_reference(change, expected):
    assert status(dict(ROW, **change)) == expected


def test_lookup_fallback_other_order_is_rejected():
    report = run(Api([dict(ROW, bidNtceOrd="001")]))
    assert report["results"][0]["status"] == "ORDER_MISMATCH"
    assert "award" not in report["results"][0]


def test_lookup_filters_wrong_number_and_opening_has_no_identity():
    assert run(Api([dict(ROW, bidNtceNo="OTHER")]))["results"][0]["status"] == "NO_RESULT_RECORD"
    report = run(Api(openings=[ROW]))
    assert report["results"][0]["status"] == "OPENING_UNVERIFIED_ENTITY"
    assert "award" not in report["results"][0]


def test_no_records_is_distinct_from_failure_and_never_leaks_exception():
    assert run(Api())["results"][0]["status"] == "NO_RESULT_RECORD"
    failed = run(Api(fail=True))
    assert failed["results"][0]["status"] == "LOOKUP_FAILED"
    assert failed["results"][0]["error_class"] == "http"
    assert SECRET not in json.dumps(failed)


def test_offline_plan_does_not_read_credentials_or_mutate(tmp_path, monkeypatch, capsys):
    def forbidden():
        raise AssertionError("Offline plan loaded credentials")
    monkeypatch.setattr("collector.target_audit._load_env", forbidden)
    manifest = tmp_path / "input.json"
    manifest.write_text(json.dumps({"version": 1, "targets": [TARGET]}))
    before = manifest.read_bytes()
    assert main([str(manifest)]) == 0
    report = json.loads(capsys.readouterr().out)
    assert report["mode"] == "plan" and report["calls"] == 0
    assert report["results"][0]["status"] == "PLANNED"
    assert manifest.read_bytes() == before and list(tmp_path.iterdir()) == [manifest]


def test_cache_and_call_cap_are_shared_across_targets():
    manifest = {"version": 1, "targets": [TARGET, TARGET]}
    api = Api([ROW])
    report = audit(manifest, execute=True, env=ENV, http=api, max_calls=1)
    assert api.calls == 1 and report["calls"] == 1
    limited = run(Api(), max_calls=1)
    assert limited["results"][0]["status"] == "CALL_CAP_REACHED"
    assert limited["calls"] == 1
    with pytest.raises(ValueError):
        run(Api(), max_calls=151)


def test_missing_config_and_invalid_host_never_call_api():
    api = Api()
    assert audit({"version": 1, "targets": [TARGET]}, execute=True, env={}, http=api)["results"][0]["status"] == "CONFIGURATION_REQUIRED"
    report = audit({"version": 1, "targets": [TARGET]}, execute=True,
                   env=dict(ENV, G2B_ENDPOINT_URL="https://example.com"), http=api)
    assert report["results"][0]["status"] == "CONFIGURATION_INVALID" and api.calls == 0
    assert SECRET not in repr(report)


def test_echoed_secret_is_redacted_and_git_output_rejected(tmp_path, capsys):
    assert SECRET not in json.dumps(run(Api([dict(ROW, bidwinnrNm=SECRET)])))
    root = tmp_path / "checkout"
    root.mkdir()
    (root / ".git").mkdir()
    (root / ".git" / "HEAD").write_text("ref: refs/heads/main\n")
    manifest = tmp_path / "input.json"
    manifest.write_text(json.dumps({"version": 1, "targets": [TARGET]}))
    assert main([str(manifest), "--output", str(root / "out.json")]) == 2
    assert not (root / "out.json").exists()
    assert "AUDIT_INPUT_OR_OUTPUT_ERROR" in capsys.readouterr().out


@pytest.mark.parametrize("encoded", [False, True])
def test_long_credential_echo_redacted_before_upstream_field_truncation(encoded):
    key = "private+/credential" * 15
    echo = quote(key, safe="") if encoded else key
    report = audit({"version": 1, "targets": [TARGET]}, execute=True,
                   env=dict(ENV, G2B_SERVICE_KEY=key),
                   http=Api([dict(ROW, bidwinnrNm="prefix " + echo)]))
    rendered = json.dumps(report)
    assert echo[:90] not in rendered
    assert report["results"][0]["award"]["bidwinnrNm"] == "prefix [REDACTED]"
