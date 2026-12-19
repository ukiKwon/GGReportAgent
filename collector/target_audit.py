"""Read-only, explicit-notice G2B results audit. No importable application writes."""
from __future__ import annotations

import argparse
import datetime
import hashlib
import json
import re
from pathlib import Path
from urllib.parse import quote, urlsplit

from collector.httpclient import HttpClient, FetchError, error_kind
from collector.sources.base import SourceError
from collector.sources.g2b import _load_env
from collector.sources.g2b_results import ResultLookup, CapReached

REPO_ROOT = Path(__file__).resolve().parents[1]


def _name(value):
    return re.sub(r"\s+", "", value or "")


def validate_manifest(doc):
    """Fail closed; aliases are complete approved names, never implicit expansions."""
    if not isinstance(doc, dict) or doc.get("version") != 1 or not isinstance(doc.get("targets"), list):
        raise ValueError("INVALID_MANIFEST")
    for target in doc["targets"]:
        if not isinstance(target, dict):
            raise ValueError("INVALID_TARGET")
        for field in ("institution_id", "name", "kind"):
            if not isinstance(target.get(field), str) or not target[field].strip():
                raise ValueError("INVALID_TARGET")
        if target.get("g2b_code") is not None and not isinstance(target["g2b_code"], str):
            raise ValueError("INVALID_CODE")
        if not isinstance(target.get("aliases"), list) or any(not isinstance(a, str) or not a.strip() for a in target["aliases"]):
            raise ValueError("INVALID_ALIASES")
        if not isinstance(target.get("notice_refs"), list):
            raise ValueError("INVALID_NOTICE_REFS")
        for ref in target["notice_refs"]:
            if not isinstance(ref, dict) or not re.fullmatch(r"[A-Za-z0-9-]{1,40}", str(ref.get("bid_no", ""))):
                raise ValueError("INVALID_NOTICE_NUMBER")
            if not isinstance(ref.get("bid_ord"), str) or not re.fullmatch(r"\d{1,3}", ref["bid_ord"]):
                raise ValueError("EXPLICIT_ORDER_REQUIRED")
            if not isinstance(ref.get("source_url"), str):
                raise ValueError("INVALID_SOURCE_URL")
            parsed = urlsplit(ref["source_url"])
            if parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password:
                raise ValueError("INVALID_SOURCE_URL")
    return doc


def classify(target, ref, result):
    """Never treat result presence, name similarity or an opening as a bank decision."""
    award, opening = result.get("award"), result.get("opening")
    row = award or opening
    if not row:
        return {"status": "NO_RESULT_RECORD"}
    if str(row.get("bidNtceNo")) != ref["bid_no"]:
        return {"status": "NOTICE_MISMATCH"}
    if str(row.get("bidNtceOrd")) != ref["bid_ord"]:
        return {"status": "ORDER_MISMATCH"}
    if not award:
        return {"status": "OPENING_UNVERIFIED_ENTITY", "identity": "identity_pending"}
    aliases = {_name(target["name"]), *(_name(a) for a in target["aliases"])}
    name, code, expected = award.get("dminsttNm"), award.get("dminsttCd"), target.get("g2b_code")
    if (name and _name(name) not in aliases) or (expected and code and code != expected):
        return {"status": "ISSUER_IDENTITY_MISMATCH", "identity": "mismatch"}
    if not name or not code or not expected:
        return {"status": "ISSUER_IDENTITY_PENDING", "identity": "identity_pending"}
    if not award.get("bidwinnrNm"):
        return {"status": "NO_RESULT_RECORD"}
    # Minimal public award evidence only. Never expose contacts or free-form response text.
    return {"status": "AWARDED_CONTRACT_UNCONFIRMED", "identity": "verified",
            "matched_notice": {"bid_no": row["bidNtceNo"], "bid_ord": row["bidNtceOrd"]},
            "issuer": {"name": name, "g2b_code": code},
            "award": {k: award[k] for k in ("bidwinnrNm", "fnlSucsfDate") if k in award}}


class _AuditHttp:
    def __init__(self, http, key):
        self.http, self.failure, self._key = http, None, key

    def get(self, url, verify=True):
        self.failure = None
        try:
            data, charset = self.http.get(url, verify=True)
            # Redact complete echoes before ResultLookup truncates allowlisted fields.
            try:
                doc = json.loads(data.decode("utf-8"))
            except (ValueError, UnicodeError):
                return data, charset
            return json.dumps(_redact(doc, self._key), ensure_ascii=False).encode("utf-8"), charset
        except FetchError as exc:
            self.failure = error_kind(exc)
            raise


def _redact(value, key):
    if isinstance(value, str):
        for secret in (key, quote(key, safe="")):
            value = value.replace(secret, "[REDACTED]")
        return value
    if isinstance(value, dict):
        return {k: _redact(v, key) for k, v in value.items()}
    if isinstance(value, list):
        return [_redact(v, key) for v in value]
    return value


def audit(manifest, *, execute=False, env=None, http=None, max_calls=150):
    validate_manifest(manifest)
    if isinstance(max_calls, bool) or not isinstance(max_calls, int) or not 1 <= max_calls <= 150:
        raise ValueError("INVALID_CALL_CAP")
    digest = hashlib.sha256(json.dumps(manifest, ensure_ascii=False, sort_keys=True,
                                      separators=(",", ":")).encode("utf-8")).hexdigest()
    report = {"version": 1, "input_sha256": digest,
              "checked_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
              "mode": "execute" if execute else "plan", "max_calls": max_calls,
              "calls": 0, "results": []}
    # Offline planning does not read credentials or instantiate an HTTP client.
    key, lookup, transport, setup = "", None, None, None
    if execute:
        config = _load_env() if env is None else env
        endpoint, key = config.get("G2B_ENDPOINT_URL", ""), config.get("G2B_SERVICE_KEY", "")
        if not endpoint or not key:
            setup = "CONFIGURATION_REQUIRED"
        else:
            transport = _AuditHttp(http if http is not None else HttpClient(), key)
            try:
                lookup = ResultLookup(transport, endpoint, key, max_calls=max_calls)
            except (SourceError, ValueError):
                setup = "CONFIGURATION_INVALID"
    for target in manifest["targets"]:
        refs = target["notice_refs"] or [None]
        for ref in refs:
            entry = {"institution_id": target["institution_id"], "name": target["name"],
                     "current_round_verified": False}
            if ref is None:
                entry["status"] = "NO_NOTICE_REFERENCE"
            else:
                entry.update(bid_no=ref["bid_no"], bid_ord=ref["bid_ord"],
                             source_url="https://www.g2b.go.kr/link/PNPE027_01/single/"
                             f"?bidPbancNo={quote(ref['bid_no'], safe='')}&bidPbancOrd={ref['bid_ord']}")
                if not execute:
                    entry["status"] = "PLANNED"
                elif setup:
                    entry["status"] = setup
                else:
                    try:
                        entry.update(classify(target, ref, lookup.lookup(ref["bid_no"], ref["bid_ord"])))
                    except CapReached:
                        entry["status"] = "CALL_CAP_REACHED"
                    except SourceError:
                        entry.update(status="LOOKUP_FAILED", error_class=transport.failure or "response")
            report["results"].append(entry)
    report["calls"] = lookup.calls if lookup else 0
    # A misbehaving upstream must not echo our credential through even allowlisted fields.
    if key:
        report = _redact(report, key)
    return report


def _outside_git(path):
    resolved = path.resolve()
    if resolved == REPO_ROOT or REPO_ROOT in resolved.parents:
        return False
    # Managed runtimes may contain empty read-only .git sentinels at /tmp or /workspace.
    # A checkout has a Git directory with HEAD, or a worktree .git pointer file.
    return not any((parent / ".git").is_file() or (parent / ".git" / "HEAD").exists()
                   for parent in (resolved, *resolved.parents))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--execute", action="store_true")
    parser.add_argument("--max-calls", type=int, default=150)
    parser.add_argument("--output", type=Path, help="New JSON file outside any Git checkout; default stdout")
    args = parser.parse_args(argv)
    try:
        if args.output and not _outside_git(args.output):
            raise ValueError("OUTPUT_MUST_BE_OUTSIDE_GIT")
        manifest = json.loads(args.manifest.read_text(encoding="utf-8"))
        result = audit(manifest, execute=args.execute, max_calls=args.max_calls)
        rendered = json.dumps(result, ensure_ascii=False, indent=2) + "\n"
        if args.output:
            with args.output.open("x", encoding="utf-8") as stream:
                stream.write(rendered)
        else:
            print(rendered, end="")
        return 0
    except (OSError, ValueError, TypeError, KeyError):
        # Do not interpolate exception messages, paths or configuration values.
        print(json.dumps({"status": "AUDIT_INPUT_OR_OUTPUT_ERROR"}))
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
