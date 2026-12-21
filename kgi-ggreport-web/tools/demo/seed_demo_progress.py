#!/usr/bin/env python3
"""임원 시연용 '기관별 일정' 진행 건 만들기 — 서버 HTTP API 만 쓴다(DB 직접 INSERT 없음, 표준 라이브러리만).

사용: python seed_demo_progress.py [--base http://localhost:8080] [--emp 1655734] [--dry-run] [--yes]
      [--inst "이름1,이름2,..."] [--stage-all P5] [--viewer 부장사번] [--profit-file 파일.xlsx] [--header "이름: 값"]
      [--continue]   (이미 진행 건이 있는 기관을 건너뛰지 않고 PLAN 단계까지 이어서 진행 — 이미 된 단계는 건너뜀)

흐름(정상 업무 API 그대로): 목표 기관 지정(POST /bid-targets/changes) → 제안 확정(POST /preps) → 사전준비 시작(.../prep/start)
 → 공고 확인(PUT .../board-checks/NOTICE_CHECK) → 기관 분석 T1·T2(POST .../tasks/{T1|T2}/check)
 → 수익성 분석표 올리고 확정본 지정(POST .../attachments, PUT .../tasks/T3/confirmed-file)
 → 위원회 2개 '대상 아님'(PUT .../stages/{FIN_COMMITTEE|BIZ_COMMITTEE}/hold).
- 계정은 사번 X-Emp-No 자기신고만 쓴다(비밀번호·토큰 없음). 앞단 인증이 있는 서버면 --header 로 넘긴다.
- 목표 지정에 팀장 결재가 필요한 계정(팀원)은 시연 자동 승인 설정(ggreport.bid-target.approval-skip.enabled=true)이 켜져 있을 때만 진행한다.
- 이미 그 기관에 진행 건(bid_case_id)이 있으면 새로 만들지 않고 현재 단계만 출력한다(멱등).
- 쓰기 전에 만들 목록을 보여 주고 --yes 가 없으면 확인을 묻는다. --dry-run 은 읽기(GET)만 한다.
- 제출 완료는 이 도구가 만들지 않는다(사유는 실행 때 출력). 끝난 건은 --end lost|contracted|stop 으로만 만든다(--inst 기관의
  이미 있는 진행 건을 탈락·협약 완료·중단으로. stop 은 영업팀장 --lead 사번, 결재 없음). 메모·회의록 적재를 먼저 끝낸 뒤 쓴다.
"""

from __future__ import annotations

import argparse
import json
import sys
import urllib.error
import urllib.request
import uuid
from datetime import date
from pathlib import Path
from urllib.parse import urlsplit

DEFAULT_EMP = "1655734"
REPO = Path(__file__).resolve().parents[3]
SAMPLE_XLSX = REPO / "docs" / "samples" / "수익성분석표_샘플_가짜값.xlsx"
# 이 이름들(부분 일치)을 DB 기관에서 찾는다. 없으면 건너뛴다. 앞쪽부터 만들 건 수(PLAN)만큼 쓴다.
DEFAULT_NAMES = ["한국수치모델개발원", "한국전력공사", "국민연금공단", "한국철도공사", "서울교통공사", "서울주택도시공사",
                 "한국도로공사", "서울특별시교육청", "마포구", "종로구"]
PINNED = {"한국수치모델개발원": "P3"}   # 이 기관은 '4단계 수익성 확정'(샘플 수익성 분석표가 이 기관 것)

# 단계 목록(순서대로 쌓는다). 진행률 분모는 16 고정(기관 상세 16단계).
OPS = ["confirm", "start", "notice", "t1", "t2", "t3", "fin_na", "biz_na"]
PLAN = [
    ("P1", "1단계 진행 중(목표 지정·제안 확정, 시작 전)", ["confirm"], "0/16"),
    ("P5", "2단계 진행 중(담당자 지정 완료)", ["confirm", "start"], "1/16"),
    ("P2", "3단계 완료(기관 정보 분석까지)", ["confirm", "start", "notice", "t1", "t2"], "3/16"),
    ("P3", "4단계 완료(수익성 확정)", ["confirm", "start", "notice", "t1", "t2", "t3"], "4/16"),
    ("P4", "7단계 진행 중(이사회 준비 — 금리승인·출연금 대상 아님)",
     ["confirm", "start", "notice", "t1", "t2", "t3", "fin_na", "biz_na"], "6/16"),
]
UNSUPPORTED = [
    ("제출 완료", "제안서 4단계(작성기한·확정본·품의·서류)와 팀장 사내 제출 확인 결재·이사회 자료 확정이 이어져야 해 API 만으로 안전하게 만들 수 없다 — 화면에서 진행"),
    ("탈락·종료", "기본 실행은 만들지 않는다 — 이미 있는 건을 끝내려면 --end lost|contracted|stop (메모·회의록 적재를 먼저 끝낸 뒤, 끝난 건은 메모를 못 쓴다)"),
]
# --end 종류 → (칸 또는 중단, 값). 중단은 결재 없이 영업팀장 한 번의 호출(POST .../prep/cancel, 버튼 cancel_prep).
END_CHECK = {"lost": ("RESULT", "LOST"), "contracted": ("CEREMONY", "DONE")}
END_LABEL = {"lost": "탈락", "contracted": "협약 완료", "stop": "중단"}
DEFAULT_LEAD = "5640327"
STOP_REASON = "공고 미참여, 차기 대비"
LABEL = {"confirm": "제안 확정", "start": "사전준비 시작(담당자 지정)", "notice": "2단계 공고 확인 완료", "t1": "3단계 과제1 완료",
         "t2": "3단계 과제2 완료", "t3": "4단계 수익성 분석표 올림·확정본 지정", "fin_na": "5단계 금리승인 대상 아님",
         "biz_na": "6단계 출연금심의 대상 아님"}


def _utf8() -> None:
    for s in (sys.stdout, sys.stderr):
        try:
            s.reconfigure(encoding="utf-8")
        except Exception:
            pass


class Api:
    def __init__(self, base: str, emp: str, extra=None):
        self.base, self.emp, self.extra = base.rstrip("/"), emp, dict(extra or {})

    def call(self, method, path, body=None, screen="bid_board", button="refresh", files=None):
        """(상태코드, dict). 연결 실패는 (0, {})."""
        headers = {"X-Emp-No": self.emp, "X-Screen-Id": screen, "X-Button-Id": button, **self.extra}
        data = None
        if files is not None:
            boundary = uuid.uuid4().hex
            parts = [f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode("utf-8")
                     for k, v in (body or {}).items()]
            name, blob = files
            parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
                         "Content-Type: application/octet-stream\r\n\r\n".encode("utf-8") + blob + b"\r\n")
            parts.append(f"--{boundary}--\r\n".encode("utf-8"))
            data = b"".join(parts)
            headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
        elif body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"
        req = urllib.request.Request(self.base + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                raw = r.read().decode("utf-8") or "{}"
                return r.status, _json(raw)
        except urllib.error.HTTPError as e:
            return e.code, _json(e.read().decode("utf-8", "replace") or "{}")
        except (urllib.error.URLError, OSError):
            return 0, {}


def _json(raw):
    try:
        v = json.loads(raw)
        return v if isinstance(v, (dict, list)) else {}
    except ValueError:
        return {}


def why(status, body) -> str:
    """실패 이유 한 줄(코드·메시지만, 길이 제한)."""
    if status == 0:
        return "서버에 연결하지 못함"
    d = body if isinstance(body, dict) else {}
    det = d.get("detail") if isinstance(d.get("detail"), dict) else d
    code = det.get("code") or d.get("code") or ""
    msg = det.get("message") or d.get("message") or (d.get("detail") if isinstance(d.get("detail"), str) else "") or ""
    return f"HTTP {status} {code} {str(msg)[:120]}".strip()


def pdf_bytes() -> bytes:
    return (b"%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n"
            b"3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 200]>>endobj\ntrailer<</Root 1 0 R/Size 4>>\n%%EOF\n")


# ── 단계별 실행 ─────────────────────────────────────────────────────

def run_op(api: Api, op: str, ctx: dict):
    """(성공 여부, 설명). ctx = {inst, target_no, multi, bid, profit_file}."""
    bid = ctx.get("bid")
    base = f"/bidcases/{bid}/prep"
    if op == "confirm":
        body = {"institution_id": ctx["inst"]}
        if ctx.get("multi") and ctx.get("target_no") is not None:
            body["target_no"] = ctx["target_no"]
        st, r = api.call("POST", "/preps", body, "bid_board", "confirm")
        if st >= 300 or not r.get("bid_case_id"):
            return False, why(st, r)
        ctx["bid"] = r["bid_case_id"]
        return True, ctx["bid"]
    if op == "start":
        st, r = api.call("POST", base + "/start", {"emp_nos": [api.emp], "comment": "시연 준비"}, "prep_detail", "open_start")
        if st == 409 and (r.get("code") == "OPEN_APPROVAL_ON" or "OPEN_APPROVAL_ON" in json.dumps(r)):
            return False, "개설 결재 스위치(ggreport.prep.open-approval.enabled)가 켜져 있어 이 도구로 시작할 수 없음"
        return st < 300, why(st, r) if st >= 300 else "ok"
    if op == "notice":
        st, r = api.call("PUT", f"/bidcases/{bid}/prep/board-checks/NOTICE_CHECK", {"mark_cd": "DONE", "base_rev": 0},
                         "prep_detail", "notice_confirm")
        return st < 300, why(st, r) if st >= 300 else "ok"
    if op in ("t1", "t2"):
        st, r = api.call("POST", f"{base}/tasks/{op.upper()}/check", {}, "prep_detail", "check")
        return st < 300, why(st, r) if st >= 300 else "ok"
    if op == "t3":
        pf = ctx.get("profit_file")
        if pf and Path(pf).is_file():
            name, blob = "profit_demo" + Path(pf).suffix.lower(), Path(pf).read_bytes()
        else:
            name, blob = "profit_demo.pdf", pdf_bytes()
        st, r = api.call("POST", base + "/attachments", {"task_cd": "T3"}, "prep_detail", "attach_upload", files=(name, blob))
        aid = r.get("attach_id") if isinstance(r, dict) else None
        if st >= 300 or not aid:
            return False, "첨부 올리기 실패: " + why(st, r)
        st, r = api.call("PUT", base + "/tasks/T3/confirmed-file", {"attach_id": aid}, "prep_detail", "t3_set")
        return st < 300, why(st, r) if st >= 300 else "ok"
    if op in ("fin_na", "biz_na"):
        step = "FIN_COMMITTEE" if op == "fin_na" else "BIZ_COMMITTEE"
        st, r = api.call("PUT", f"{base}/stages/{step}/hold", {"hold_cd": "NON_TARGET", "base_rev": 0}, "prep_detail", "hold_non_target")
        return st < 300, why(st, r) if st >= 300 else "ok"
    return False, "알 수 없는 단계"


# ── 준비(읽기) ──────────────────────────────────────────────────────

def preflight(api: Api):
    """서버·계정·목표 화면 정보 확인. (info dict, 중단 사유 or None)."""
    st, org = api.call("GET", "/me/org", None, "bid_board", "refresh")
    if st == 0:
        return None, "서버에 연결하지 못했습니다(--base 확인, 서버 기동 여부)."
    if st in (401, 403):
        return None, f"계정 {api.emp} 를 쓸 수 없습니다({why(st, org)}) — 사번이 등록·활성인지 확인."
    st, bt = api.call("GET", "/bid-targets", None, "bid_board", "refresh")
    if st != 200:
        return None, "목표 기관 정보를 읽지 못했습니다: " + why(st, bt)
    st, insts = api.call("GET", "/institutions", None, "bid_board", "refresh")
    if st != 200 or not isinstance(insts, list):
        return None, "기관 목록을 읽지 못했습니다: " + why(st, insts)
    return {"org": org, "bt": bt, "insts": insts}, None


def find_inst(insts, name):
    exact = [i for i in insts if (i.get("name_ko") or "").strip() == name]
    part = [i for i in insts if name in (i.get("name_ko") or "")]
    return (exact or part or [None])[0]


def type_ok(bt, typ) -> bool:
    gs = bt.get("goal_scope") or {}
    if not gs.get("restricted"):
        return True
    return (typ or "") in (gs.get("allowed_types") or []) or (typ or "") not in (gs.get("blocked_types") or [])


def end_cases(api: Api, a, bt, picked, extra) -> int:
    """--end: 이미 있는 진행 건을 끝낸다(새 건은 만들지 않음). 읽기 → 목록 → 확인 → 쓰기.
    진행 건 없음·이미 끝난 건(case_status 가 ACTIVE 가 아님)은 건너뛴다. --dry-run 은 쓰기 호출 0."""
    cur = {i.get("institution_id"): i for i in (bt.get("items") or [])}
    plan = []
    for it in picked:
        ex = cur.get(it["id"])
        bid = ex.get("bid_case_id") if ex else None
        if not bid:
            print(f"  - {it['name']}: 진행 건 없음 — 건너뜀")
            continue
        if ex.get("case_status") != "ACTIVE":
            print(f"  - {it['name']}: 진행 중이 아님(현재 {ex.get('case_status')}) — 건너뜀")
            continue
        plan.append((it["name"], bid))
    if not plan:
        print("끝낼 건이 없습니다.")
        return 0
    who = f"영업팀장 {a.lead}" if a.end == "stop" else f"담당자 {api.emp}"
    print("\n끝낼 목록(" + END_LABEL[a.end] + ", " + who + "):")
    for n, b in plan:
        print(f"  - {n} (건 {b})")
    if a.dry_run:
        print("\n--dry-run: 읽기만 했습니다(쓰기 호출 없음).")
        return 0
    if not a.yes and input("\n위 건을 끝냅니다(끝난 건은 메모·승인안을 더 쓸 수 없음). 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
        print("취소했습니다.")
        return 0
    lead = Api(a.base, a.lead, extra) if a.end == "stop" else None
    for name, bid in plan:
        if a.end == "stop":
            st, r = lead.call("POST", f"/bidcases/{bid}/prep/cancel", {"reason": STOP_REASON}, "prep_detail", "cancel_prep")
        else:
            col, mark = END_CHECK[a.end]
            st, r = api.call("PUT", f"/bidcases/{bid}/prep/board-checks/{col}", {"mark_cd": mark, "base_rev": 0}, "prep_detail", "dash_check")
        print(f"  - {name}: " + ("끝남(" + END_LABEL[a.end] + ")" if st < 300 else why(st, r)))
    print("\n되돌리기: 시작 전 백업 복원(archive_demo_load.py backup). 결과·협약 칸은 화면에서 바꿀 수 있으나 중단은 팀장 흐름이 얽힘.")
    return 0


def main(argv=None) -> int:
    _utf8()
    ap = argparse.ArgumentParser(description="임원 시연용 진행 건 만들기(서버 API 만)")
    ap.add_argument("--base", default="http://localhost:8080")
    ap.add_argument("--emp", default=DEFAULT_EMP)
    ap.add_argument("--dry-run", action="store_true", help="읽기만 하고 만들 목록만 출력")
    ap.add_argument("--yes", action="store_true", help="확인 질문 없이 진행")
    ap.add_argument("--inst", help="쉼표로 구분한 기관 이름(기본 목록 대신)")
    ap.add_argument("--stage-all", metavar="PLAN", choices=[p[0] for p in PLAN],
                    help="--inst 의 모든 기관에 이 PLAN 단계(P1~P5 중 하나)를 적용(PINNED 무시). 없으면 앞 기관부터 PLAN 하나씩")
    ap.add_argument("--end", choices=["lost", "contracted", "stop"],
                    help="--inst 기관의 이미 있는 진행 건을 이 종류(탈락·협약 완료·중단)로 끝낸다. 새 건은 만들지 않음. 메모·회의록 적재 뒤에 쓴다")
    ap.add_argument("--lead", default=DEFAULT_LEAD, help="--end stop 일 때 영업팀장 사번(중단은 팀장만)")
    ap.add_argument("--viewer", help="진행률을 읽어 볼 영업부장·임원 사번(읽기 전용, 선택)")
    ap.add_argument("--profit-file", default=str(SAMPLE_XLSX) if SAMPLE_XLSX.is_file() else "", help="4단계에 올릴 수익성 분석표(xlsx·pdf)")
    ap.add_argument("--header", action="append", default=[], help='앞단 인증용 추가 머리글 "이름: 값"(여러 번 가능)')
    ap.add_argument("--allow-remote", action="store_true", help="--end(쓰기)를 localhost 가 아닌 --base 에도 허용(시연 PC 서버가 확실할 때만)")
    a = ap.parse_args(argv)
    extra = {}
    for h in a.header:
        k, _, v = h.partition(":")
        if k.strip() and v.strip():
            extra[k.strip()] = v.strip()
    host = (urlsplit(a.base).hostname or "").lower()
    if host not in ("localhost", "127.0.0.1", "::1"):
        if a.end and not a.allow_remote:
            print(f"중단: --end 는 쓰기 동작인데 --base 가 로컬이 아닙니다({host}). 시연 PC 서버가 확실하면 --allow-remote 를 붙이세요.")
            return 2
        print(f"주의: --base 가 로컬이 아닙니다({host}) — 시연 PC 서버가 맞는지 확인하세요.")
    api = Api(a.base, a.emp, extra)

    info, stop = preflight(api)
    if stop:
        print("중단:", stop)
        return 1
    bt, insts = info["bt"], info["insts"]
    me = info["org"]
    print(f"계정 {a.emp}: {me.get('name') or '?'} {me.get('position_title') or ''} / 소속 {me.get('org_label') or me.get('org_unit_cd') or '?'}")
    mode = bt.get("goal_change_mode")
    skip_on = bool(bt.get("approval_skip_on"))
    if not bt.get("can_edit") or mode is None:
        print("중단: 이 계정은 목표 기관을 지정할 권한이 없습니다(영업 계열·기관 수정 권한 필요).")
        return 1
    use_skip = False
    if mode == "APPROVAL":
        if not skip_on:
            print("중단: 이 계정의 목표 지정은 팀장 결재가 필요합니다. 필요 설정 — 서버 config/application.properties 에")
            print("      ggreport.bid-target.approval-skip.enabled=true 를 넣고 서버를 재기동하세요(운영·내부망 DB 에서는 기동 거부됨).")
            return 1
        use_skip = True
    print(f"목표 지정 방식: {'시연 자동 승인(결재 건너뛰기)' if use_skip else '바로 반영'} / 결재 건너뛰기 설정 {'켜짐' if skip_on else '꺼짐'}")

    # 기관 고르기(이름 → DB)
    names = [n.strip() for n in a.inst.split(",") if n.strip()] if a.inst else DEFAULT_NAMES
    picked, missing, blocked = [], [], []
    for n in names:
        rec = find_inst(insts, n)
        if rec is None:
            missing.append(n)
        elif not type_ok(bt, rec.get("type")):
            blocked.append(f"{rec.get('name_ko')}({rec.get('type')})")
        elif all(p["id"] != rec["institution_id"] for p in picked):
            picked.append({"id": rec["institution_id"], "name": rec.get("name_ko"), "type": rec.get("type"), "key": n})
    if missing:
        print("DB에 없어 건너뜀:", ", ".join(missing))
    if blocked:
        print("이 계정 팀이 목표로 지정할 수 없는 종류라 건너뜀:", ", ".join(blocked))

    if a.end:
        return end_cases(api, a, bt, picked, extra)

    # 건 배정(고정 기관 먼저, 나머지는 PLAN 순서)
    plans = {p[0]: p for p in PLAN}
    todo, free = [], list(PLAN)
    if a.stage_all:
        todo = [(it, plans[a.stage_all]) for it in picked]
        free = []
    else:
        for it in list(picked):
            pk = next((v for k, v in PINNED.items() if k in (it["name"] or "") or k == it["key"]), None)
            if pk and pk in [p[0] for p in free]:
                todo.append((it, plans[pk]))
                free = [p for p in free if p[0] != pk]
                picked.remove(it)
        for it in picked:
            if free:
                todo.append((it, free.pop(0)))
    left = [p[1] for p in free]
    if left:
        print("기관이 모자라 만들지 못하는 건:", " / ".join(left))
    if not todo:
        print("만들 기관이 없습니다.")
        return 1

    cur = {i.get("institution_id"): i for i in (bt.get("items") or [])}
    print("\n만들 목록(기관 → 목표 단계, 진행률):")
    for it, p in todo:
        ex = cur.get(it["id"])
        mark = "  [이미 진행 건 있음 — 건너뜀]" if ex and ex.get("bid_case_id") else ""
        print(f"  - {it['name']}({it['type']}) → {p[1]} [{p[3]}]{mark}")
    for k, why_ in UNSUPPORTED:
        print(f"  x {k}: 만들지 않음 — {why_}")
    if a.dry_run:
        print("\n--dry-run: 여기까지 읽기만 했습니다.")
        return 0
    if not a.yes:
        if input("\n위 내용으로 만듭니다. 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
            print("취소했습니다.")
            return 0

    year = bt.get("year") or date.today().year
    result = []
    for it, p in todo:
        ex = cur.get(it["id"])
        if ex and ex.get("bid_case_id"):
            result.append((it["name"], p[1], f"이미 있음 — 현재 {ex.get('case_status')} / 추진 {ex.get('phase_cd')} (건 {ex.get('bid_case_id')})"))
            continue
        ctx = {"inst": it["id"], "multi": bool(bt.get("multi_subject")), "profit_file": a.profit_file}
        if ex:   # 목표는 있는데 제안 건이 없음 — 목표 지정은 건너뛴다
            ctx["target_no"] = ex.get("target_no")
        else:
            body = {"reason": "시연 준비", "items": [{"institution_id": it["id"], "op_cd": "ADD", "target_year": int(year)}]}
            if use_skip:
                body["skip_approval"] = True
            st, r = api.call("POST", "/bid-targets/changes", body, "bid_board",
                             "submit_target_change_skip" if use_skip else "submit_target_change")
            if st >= 300:
                result.append((it["name"], p[1], "목표 지정 실패: " + why(st, r)))
                continue
            if r.get("mode") == "APPROVAL":
                result.append((it["name"], p[1], "목표 지정이 결재 대기로 올라감 — 팀장 승인 후 다시 실행"))
                continue
            st, bt2 = api.call("GET", f"/bid-targets?year={int(year)}", None, "bid_board", "refresh")
            row = next((i for i in (bt2.get("items") or []) if i.get("institution_id") == it["id"]), None) if st == 200 else None
            if not row:
                result.append((it["name"], p[1], "목표 지정 뒤 목록에서 찾지 못함(목표 연도 확인)"))
                continue
            ctx["target_no"] = row.get("target_no")
        done, fail = [], None
        for op in p[2]:
            ok, msg = run_op(api, op, ctx)
            if not ok:
                fail = f"{LABEL[op]} 에서 멈춤: {msg}"
                break
            done.append(op)
        result.append((it["name"], p[1], ("만들어짐" if not fail else fail) + f" (건 {ctx.get('bid')})"))

    print("\n결과:")
    for n, s, m in result:
        print(f"  - {n}: {s} → {m}")
    if a.viewer:
        v = Api(a.base, a.viewer, extra)
        st, d = v.call("GET", "/exec-home/cases", None, "exec_home", "refresh")
        if st == 200:
            names_ = {it["name"] for it, _ in todo}
            print(f"\n기관별 일정(보는 사람 {a.viewer}):")
            for row in d.get("rows") or []:
                if row.get("institution_name") in names_:
                    print(f"  - {row.get('institution_name')}: {row.get('steps_done')}/{row.get('steps_applicable')} ({row.get('pct')}%)")
        else:
            print(f"\n기관별 일정 읽기 실패(--viewer {a.viewer}): {why(st, d)}")
    print("\n되돌리기: 화면 '제안 준비 중단'(팀장 결재) 또는 목표 기관 제외. DB 를 직접 지우지 않는다 — README 참고.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
