#!/usr/bin/env python3
"""시연 작업함과 내 제안 준비 현황 비교. GET 세 번만 사용하고 데이터는 변경하지 않는다."""
import argparse
import json
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit
from urllib.request import Request, build_opener, ProxyHandler, HTTPRedirectHandler

PUBLIC_TYPES = {"공공기관", "교육청", "지방공기업", "공기업"}


def compare(prep, board, institutions):
    if not isinstance(prep, dict) or not isinstance(prep.get("rows"), list):
        raise ValueError("제안 준비 현황 응답에 rows가 없습니다")
    if not isinstance(board, dict) or not isinstance(board.get("items"), list):
        raise ValueError("작업함 응답에 items가 없습니다")
    if not isinstance(institutions, list):
        raise ValueError("기관 목록 응답이 배열이 아닙니다")
    kinds = {r["institution_id"]: str(r.get("type") or "").strip() for r in institutions}
    targets = {r["bid_case_id"]: r for r in prep["rows"]}
    keep, exclude = [], []
    seen = set()
    for row in board["items"]:
        bid, inst = row["bid_case_id"], row["institution_id"]
        info = {"bid_case_id": bid, "institution_id": inst, "institution_name": row.get("institution_name"), "task_id": row.get("task_id")}
        target = targets.get(bid)
        if target is None:
            info["reason"] = "제안 준비 현황에 없는 건"
        elif target["institution_id"] != inst:
            info["reason"] = "같은 건 번호의 기관 정보 불일치"
        elif kinds.get(inst) not in PUBLIC_TYPES:
            info["reason"] = "공공기관팀 소관 종류가 아니거나 종류 미확인"
        else:
            keep.append(info)
            seen.add(bid)
            continue
        exclude.append(info)
    missing = [{"bid_case_id": bid, "institution_id": r["institution_id"], "institution_name": r.get("institution_name")}
               for bid, r in targets.items() if bid not in seen and kinds.get(r["institution_id"]) in PUBLIC_TYPES]
    return {"demo_scope": board.get("demo_scope") is True, "dashboard_rows": len(prep["rows"]),
            "listed_tasks": len(board["items"]), "keep": keep, "outside_demo_scope": exclude,
            "dashboard_without_listed_task": missing,
            "note": "현황에만 있는 건은 작업함 작업이 아직 없거나 기존 조회 범위에서 빠진 건입니다. 이 도구는 새 작업을 만들지 않습니다."}


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError("다른 주소로 이동하는 응답은 처리하지 않습니다")


def validate_base(value):
    url = urlsplit(value)
    if (url.scheme != "http" or url.hostname not in {"localhost", "127.0.0.1", "::1"}
            or url.username or url.password or url.path not in {"", "/"} or url.query or url.fragment):
        raise ValueError("base는 시연 PC의 http://localhost:포트 주소만 사용합니다")
    if url.port is not None and not 1 <= url.port <= 65535:
        raise ValueError("포트 범위가 올바르지 않습니다")
    return value.rstrip("/")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="http://localhost:8080")
    parser.add_argument("--emp", required=True, help="확인할 시연 계정의 7자리 사번")
    parser.add_argument("--out", help="의견·파일 본문을 제외한 비교 결과 JSON 경로")
    args = parser.parse_args(argv)
    if not re.fullmatch(r"[0-9]{7}", args.emp):
        parser.error("emp는 7자리 사번이어야 합니다")
    try:
        base = validate_base(args.base)
        opener = build_opener(ProxyHandler({}), NoRedirect())

        def get(path, screen):
            req = Request(base + path, method="GET", headers={"X-Emp-No": args.emp,
                          "X-Screen-Id": screen, "X-Button-Id": "refresh"})
            with opener.open(req, timeout=30) as response:
                return json.load(response)

        report = compare(get("/prep-board?scope=mine", "prep_board"),
                         get("/tasks/board?scope=team", "tasks"), get("/institutions", "bid_board"))
        output = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
        if args.out:
            Path(args.out).write_text(output, encoding="utf-8")
        print(output)
        return 0
    except Exception as exc:
        # 응답 본문·접속 설정을 오류 메시지로 출력하지 않는다.
        status = getattr(exc, "code", None)
        print("비교 실패: " + type(exc).__name__ + (f" (HTTP {status})" if isinstance(status, int) else ""), file=sys.stderr)
        return 1


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    raise SystemExit(main())
