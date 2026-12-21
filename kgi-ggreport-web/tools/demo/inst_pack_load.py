#!/usr/bin/env python3
"""기관 자료 묶음 14곳(tools/demo/inst_pack/*.json)을 서버 API 로 적재하는 도구. 표준 라이브러리만(python 3.8+). 실행: py -3 inst_pack_load.py

기본은 dry-run(읽기 GET 만 — 기관별로 찾은 GOAL 건·넣을 건수·이미 있는 건수 표). --execute 일 때만 쓴다.
  --only nps,smrt     기관 선택(파일 이름 = short)
  --kinds memos,events,minutes,contracts,plan   종류 선택(기본 전부)
  --selftest          서버·DB 없이 자료 검사와 순수 함수 검사

적재 종류와 서버 API(전부 정식 업무 API, DB 직접 쓰기 없음 · 사번 X-Emp-No 자기신고는 archive_demo_load.py 와 같은 방식):
  memos      POST /bidcases/{건}/prep/stages/{단계}/sheets/{세트}/memos (세트가 없으면 POST .../sheets 로 이름만 가진 세트를 만든다)
  events     PUT  /bidcases/{건}/events/{FIN_COMMITTEE|BIZ_COMMITTEE|BOARD|PT} (시각·장소·참석·메모·날짜, 이사회 메모 = BOARD 행사 메모)
  minutes    POST /board-materials/{자료}/minutes/preview -> /minutes (자료가 없으면 POST /board-materials 로 시작)
  contracts  POST /institutions/{기관}/bank-contracts (은행 협약 = INST_BANK_CONTRACT)
  plan       POST /institutions/{기관}/plans/import (CSV 25열, 관리자 사번 --admin 필요)
멱등: 다시 돌려도 중복이 생기지 않는다(메모 본문·협약 기관+기간+은행·회의록 제목+날짜·사업계획 문서명·일정 값이 같으면 건너뜀).
표시 문구가 없는 자료라 purge(삭제)는 만들지 않았다(inst_pack/README.md 사용법 절).
오류는 기관·종류·HTTP 코드(서버 코드)만 찍는다. 사번·비밀값은 찍지 않는다.
"""
from __future__ import annotations

import argparse
import csv
import datetime
import io
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from archive_demo_load import (Api, Stop, CHECK_STATES, STEP_LABEL, build_summary, build_transcript,  # noqa: E402
                               err_code, find_cases, match_inst, parse_kv, pick_case)

PACK_DIR = HERE / "inst_pack"
SHORTS = ("nps", "smrt", "koroad", "nrf", "nmdi", "reb", "komer", "kidp", "gh", "sen", "ictr", "saku", "gmr", "kidi")
KINDS = ("events", "contracts", "plan", "minutes", "memos")   # 적용 순서(일정이 먼저 — 개최일이 있어야 메모 선행 조건이 줄어든다)
DEFAULT_SALES = "1655734"   # 대리 Z (archive_demo_load.py 와 같은 기본값)
DEFAULT_LEAD = "5640327"    # 팀장 C
EVENT_CD = {"FIN": "FIN_COMMITTEE", "BIZ": "BIZ_COMMITTEE", "BOARD": "BOARD", "PT": "PT"}
ATTEND = ("UNSET", "ATTEND", "ABSENT", "PENDING")
MEMO_STEPS = ("FIN_COMMITTEE", "BIZ_COMMITTEE", "RATE_PRE")
ROLES = ("영업", "팀장")
SPEAKERS = ("의장", "간사", "이사 갑", "이사 을", "이사 병")
FORBIDDEN_WORDS = ("시연", "(가상)", "가상 일자", "[시연")   # 자료 본문에 쓰지 않는 표시 문구(README '표시 문구 금지')
BANK_ALIAS = {   # 자료의 은행 이름 -> 코드표(039) 코드. 서버 코드표에 있는 코드만 실제로 쓴다
    "NH농협은행": "B01", "농협은행": "B01", "KB국민은행": "B02", "국민은행": "B02", "신한은행": "B03", "우리은행": "B04",
    "하나은행": "B05", "IBK기업은행": "B06", "기업은행": "B06", "수협은행": "B13", "iM뱅크": "B12", "아이엠뱅크": "B12",
}
PLAN_HEADERS = ["기관ID", "문서명", "원천종류", "대상기간시작", "대상기간끝", "출처URL", "확인일", "수집자", "문서쪽범위", "문서비고",
                "분야번호", "분야명", "사업번호", "상위사업번호", "사업명", "내용", "예산상태", "예산금액", "예산단위", "연차예산",
                "원문쪽", "확인상태", "진행상태", "이행률", "비고"]
PLAN_COLLECTOR = "inst-pack/1"
PLAN_URL_DEFAULT = "https://example.com/"   # 출처URL 은 서버 필수 칸 — 자리표시(--plan-url 로 바꾼다)


def _utf8():
    for s in (sys.stdout, sys.stderr):
        try:
            s.reconfigure(encoding="utf-8")
        except Exception:
            pass


def ecode(st, body) -> str:
    """오류 요약 = HTTP 코드 + 서버 코드(없으면 생략). 본문·메시지는 찍지 않는다."""
    if st == 0:
        return "연결 실패"
    return ("HTTP %s %s" % (st, err_code(body))).strip()


# ───────────────────────── 순수 함수(--selftest 대상) ─────────────────────────

def load_pack(short: str) -> dict:
    return json.loads((PACK_DIR / ("%s.json" % short)).read_text(encoding="utf-8"))


def cp(s: str) -> int:
    return len(s)


def map_rank(rank, allowed):
    """자료의 임시 순위 MAIN·SINGLE -> 서버 순위. 지자체·교육청(FIRST 허용) = MAIN→FIRST, 그 밖 = NONE(순위 없음). (코드, 건너뜀 이유)"""
    allowed = set(allowed or [])
    if rank == "MAIN":
        got = "FIRST" if "FIRST" in allowed else "NONE"
    elif rank == "SINGLE":
        got = "SINGLE" if "SINGLE" in allowed else "NONE"
    else:
        got = rank
    if allowed and got not in allowed:
        return None, "이 기관 종류에 쓸 수 없는 순위(%s)" % rank
    return got, None


def map_bank(name, banks):
    """은행 이름 -> (코드, 건너뜀 이유). banks = 서버 코드표 [{code,name}] 또는 None(코드 존재 검사 생략)."""
    n = (name or "").strip()
    if not n or n.startswith("불명") or n.startswith("미정"):
        return None, "은행 불명(협약 줄을 만들 수 없음)"
    if n.startswith("단독 응찰"):
        return None, "약정이 아니라 공고 구간(단독 응찰 유찰)"
    code = None
    for b in banks or []:
        if (b.get("name") or "").strip() == n:
            code = b.get("code")
            break
    code = code or BANK_ALIAS.get(n)
    if not code:
        return None, "코드표에 없는 은행"
    if banks and code not in {b.get("code") for b in banks}:
        return None, "서버 코드표에 없는 은행 코드"
    return code, None


def contract_note(line, account_prefix=None) -> str:
    """비고(100자) = [태그] [회계] 근거 / 당행 결과. 잘라야 하면 근거를 줄이고 당행 결과는 남긴다."""
    base = (line.get("note") or "").strip()
    tag = (line.get("tag") or "").strip()
    head = ""
    if tag and tag not in base:
        head += tag + " "
    if account_prefix:
        head += "[%s] " % account_prefix
    tail = ""
    res = (line.get("our_result") or "").strip()
    if res and res not in base:
        tail = " / 당행 %s" % res
    room = 100 - cp(head) - cp(tail)
    if cp(base) > room:
        base = base[:max(room - 1, 0)].rstrip() + "…"
    return (head + base + tail).strip()[:100]


def map_source(line):
    """(src_kind, src_url, src_no, 바꿈 설명). 근거가 하나도 없으면 STAFF(담당자 확인)로 내린다."""
    kind = (line.get("src_kind") or "").strip()
    url = (line.get("src_url") or "").strip() or None
    no = (line.get("src_no") or "").strip() or None
    changed = None
    if kind == "LINK" and not url:
        kind, changed = ("DOC_NO", "LINK->DOC_NO") if no else ("STAFF", "LINK->STAFF")
    elif kind == "DOC_NO" and not no:
        kind, changed = ("LINK", "DOC_NO->LINK") if url else ("STAFF", "DOC_NO->STAFF")
    elif kind in ("PRESS", "") and not url and not no:
        kind, changed = "STAFF", "근거 없음->STAFF"
    return kind, url, no, changed


def contract_body(line, ranks, accounts, banks):
    """자료 한 줄 -> (요청 본문 또는 None, 건너뜀 이유, 바꿈 설명 목록). ranks = 서버가 이 기관에 허용한 순위 코드들, accounts = 회계 칸 허용 여부."""
    notes = []
    bank, why = map_bank(line.get("bank_name"), banks)
    if why:
        return None, why, notes
    rank, why = map_rank(line.get("rank_cd"), ranks)
    if why:
        return None, why, notes
    body = {"rank_cd": rank, "bank_cd": bank, "term_from": line.get("term_from") or None, "term_to": line.get("term_to")}
    if not body["term_to"]:
        return None, "약정 끝일 없음", notes
    kind, url, no, changed = map_source(line)
    if changed:
        notes.append("출처 %s" % changed)
    body.update({"src_kind": kind, "src_url": url, "src_no": no})
    acct = (line.get("account") or "").strip()
    prefix = None
    if acct:
        if accounts:
            body.update({"account_cd": "ETC", "account_etc": acct})
        else:
            prefix = acct   # 공공기관은 회계 칸이 없다 — 비고 머리에 적는다
    body["note"] = contract_note(line, prefix)
    return {k: v for k, v in body.items() if v is not None}, None, notes


def contract_key(rank_unused, term_from, term_to, bank_cd):
    return (term_from or "", term_to or "", bank_cd or "")


def contract_exists(body, current_lines) -> bool:
    k = contract_key(None, body.get("term_from"), body.get("term_to"), body.get("bank_cd"))
    for ln in current_lines or []:
        if contract_key(None, ln.get("term_from"), ln.get("term_to"), ln.get("bank_cd")) == k:
            return True
    return False


def map_depts(hints, options):
    """부서 이름 힌트 -> (코드 목록, 못 찾은 힌트). options = [{dept_cd, dept_name}]. 정확히 같은 이름 우선, 없으면 포함 관계 첫 항목."""
    cds, missing = [], []
    for h in hints or []:
        hit = next((o for o in options if (o.get("dept_name") or "").strip() == h), None)
        if hit is None:
            hit = next((o for o in options if h and (h in (o.get("dept_name") or "") or (o.get("dept_name") or "") in h and o.get("dept_name"))), None)
        if hit is None:
            missing.append(h)
        elif hit["dept_cd"] not in cds:
            cds.append(hit["dept_cd"])
    return cds, missing


def event_desired(pack_ev, board_memo, options):
    """자료의 행사 한 건 -> (PUT 본문 기본 값 dict, 경고 목록). 이사회 행사에는 board_memo 가 메모로 들어간다."""
    warns = []
    cds, missing = map_depts(pack_ev.get("dept_hint"), options)
    if missing:
        warns.append("부서 못 찾음 %d" % len(missing))
    dept = pack_ev.get("attend_dept") or "UNSET"
    if dept == "ATTEND" and not cds:
        dept = "UNSET"
        warns.append("참석 부서 없음 -> 부장 칸 UNSET")
    if dept != "ATTEND":
        cds = []
    memo = None
    if pack_ev.get("event") == "BOARD" and board_memo:
        memo = board_memo.get("memo_text")
    elif pack_ev.get("note"):
        memo = pack_ev.get("note")
    return {"plan_date": pack_ev["date"], "start_time": pack_ev.get("start_time") or None, "place": pack_ev.get("place") or None,
            "attend_ceo": pack_ev.get("attend_ceo") or "UNSET", "attend_exec_head": pack_ev.get("attend_exec") or "UNSET",
            "attend_dept_head": dept, "attend_dept_cds": cds, "memo": memo}, warns


def event_same(row, d) -> bool:
    """서버가 돌려준 행사 행과 원하는 값이 같은가(같으면 PUT 생략)."""
    if not row:
        return False
    def n(v):
        return v if v not in ("", None) else None
    for k in ("plan_date", "start_time", "place", "attend_ceo", "attend_exec_head", "attend_dept_head", "memo"):
        if n(row.get(k)) != n(d.get(k)):
            return False
    return set(row.get("attend_dept_cds") or []) == set(d.get("attend_dept_cds") or [])


def event_body(d, base_rev, plan_base_rev):
    b = dict(d)
    b.update({"base_rev": base_rev or 0, "plan_base_rev": plan_base_rev or 0, "tbd": False})
    return b


def minutes_exists(items, title, date) -> bool:
    return any(isinstance(x, dict) and x.get("title") == title and x.get("meeting_date") == date for x in items or [])


def plan_period(items):
    """사업 period 'YYYY-MM-DD~YYYY-MM-DD' 합집합 -> (시작 연도, 끝 연도)."""
    ys = []
    for it in items:
        for part in str(it.get("period") or "").split("~"):
            m = re.match(r"(\d{4})", part.strip())
            if m:
                ys.append(int(m.group(1)))
    return (min(ys), max(ys)) if ys else (None, None)


def build_plan_csv(inst_id, plan, today, url, collector=PLAN_COLLECTOR) -> str:
    """서버 import CSV(PlanCsv 25열, UTF-8). 예산상태 UNVERIFIED(확인안됨), 예산금액 비움, budget_note 는 비고 칸."""
    y0, y1 = plan_period(plan["items"])
    if y0 is None:
        y0 = y1 = int(plan.get("year") or today.year)
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator="\n")
    w.writerow(PLAN_HEADERS)
    for i, it in enumerate(plan["items"], 1):
        r = {h: "" for h in PLAN_HEADERS}
        r.update({"기관ID": inst_id, "문서명": plan["title"], "원천종류": "OTHER", "대상기간시작": str(y0), "대상기간끝": str(y1),
                  "출처URL": url, "확인일": today.isoformat(), "수집자": collector, "사업번호": "P-%02d" % i, "사업명": it["name"],
                  "예산상태": "UNVERIFIED", "비고": it.get("budget_note") or ""})
        w.writerow([r[h] for h in PLAN_HEADERS])
    return buf.getvalue()


def plan_file_name(inst_id, today) -> str:
    return "%s_%s_plan.csv" % (inst_id, today.strftime("%Y%m%d"))


def plan_titles(detail) -> list:
    return [d.get("title") for d in (detail or {}).get("docs") or []]


def validate_pack(p: dict) -> list:
    errs = []
    w = "[%s]" % p.get("short")
    if p.get("version") != 2:
        errs.append(w + " version 2 아님")
    if not (p.get("institution_id") or p.get("name_ko")):
        errs.append(w + " 기관 식별 없음")
    for k in ("memos", "minutes", "events", "bank_contracts", "plan"):
        if k not in p:
            errs.append("%s %s 없음" % (w, k))
    for i, m in enumerate(p.get("memos", []), 1):
        if m.get("step") not in MEMO_STEPS or m.get("actor_role") not in ROLES or not m.get("set_name"):
            errs.append("%s 메모 %d 형식" % (w, i))
        if not (0 < cp(m.get("memo_text", "")) <= 500):
            errs.append("%s 메모 %d 길이" % (w, i))
    for k, mm in [("board_memo", p.get("board_memo"))]:
        if mm and cp(mm.get("memo_text", "")) > 500:
            errs.append("%s board_memo 500자 초과" % w)
    for mn in p.get("minutes", []):
        try:
            datetime.date.fromisoformat(mn["meeting_date"])
        except Exception:
            errs.append("%s 회의록 날짜 형식" % w)
        for sp, t in mn.get("items", []):
            if sp not in SPEAKERS or not t or cp(t) > 500:
                errs.append("%s 회의록 발언 형식" % w)
                break
        for kind, t in mn.get("summary", []):
            if kind not in ("TOPIC", "TODO") or cp(t) > 1000:
                errs.append("%s 회의록 요약 형식" % w)
                break
    for e in p.get("events", []):
        if e.get("event") not in EVENT_CD or not re.fullmatch(r"\d{4}-\d{2}-\d{2}", e.get("date", "")):
            errs.append("%s 행사 형식" % w)
        for k in ("attend_ceo", "attend_exec", "attend_dept"):
            if e.get(k) not in ATTEND:
                errs.append("%s 행사 %s 값" % (w, k))
    for ln in p.get("bank_contracts", []):
        if not ln.get("term_to") or ln.get("src_kind") not in ("LINK", "DOC_NO", "PRESS", "STAFF"):
            errs.append("%s 협약 줄 형식" % w)
    # 표시 문구 금지 — 적재되는 칸만 검사(문서용 칸 story_frame 등은 제외)
    texts = [m.get("memo_text", "") for m in p.get("memos", [])] + [(p.get("board_memo") or {}).get("memo_text", "")]
    for mn in p.get("minutes", []):
        texts += [mn.get("title", "")] + [t for _s, t in mn.get("items", [])] + [t for _k, t in mn.get("summary", [])]
    for ln in p.get("bank_contracts", []):
        texts.append(ln.get("note", ""))
    texts += [p.get("plan", {}).get("title", "")] + [i.get("name", "") + i.get("budget_note", "") for i in p.get("plan", {}).get("items", [])]
    for t in texts:
        for bad in FORBIDDEN_WORDS:
            if bad in t:
                errs.append("%s 표시 문구 '%s' 포함" % (w, bad))
    return errs


def selftest() -> int:
    errs = []
    packs = []
    for s in SHORTS:
        try:
            p = load_pack(s)
        except Exception as e:   # noqa: BLE001
            errs.append("[%s] 읽기 실패: %s" % (s, type(e).__name__))
            continue
        p["short"] = s
        packs.append(p)
        errs += validate_pack(p)
    today = datetime.date(2026, 12, 20)
    n_contract = n_skip = 0
    for p in packs:
        # 사업계획 CSV: 25열, 6개 사업, 파일 이름·수집자 규칙
        inst = p.get("institution_id") or "nm-test000001"
        rows = list(csv.reader(io.StringIO(build_plan_csv(inst, p["plan"], today, PLAN_URL_DEFAULT))))
        if len(rows) != 1 + len(p["plan"]["items"]) or any(len(r) != 25 for r in rows):
            errs.append("[%s] 사업계획 CSV 열·행 수" % p["short"])
        if not re.fullmatch(r"[A-Za-z0-9-]{1,64}_\d{8}_plan\.csv", plan_file_name(inst, today)):
            errs.append("[%s] 사업계획 파일 이름" % p["short"])
        if not re.fullmatch(r"[A-Za-z][A-Za-z0-9._-]{0,39}(/[0-9][0-9A-Za-z.]{0,15})?", PLAN_COLLECTOR):
            errs.append("수집자 형식")
        for r in rows[1:]:
            if any(c[:1] in "=+-@" for c in (r[1], r[14], r[15], r[24]) if c):
                errs.append("[%s] CSV 수식 시작 문자" % p["short"])
        # 협약: 공공기관 허용 순위 NONE/JOINT, 교육청 FIRST/SECOND/SINGLE 로 둘 다 돌려 본다
        for ranks, accts in ((["NONE", "JOINT"], False), (["FIRST", "SECOND", "SINGLE"], True)):
            for ln in p["bank_contracts"]:
                b, why, _n = contract_body(ln, ranks, accts, None)
                if b:
                    n_contract += 1
                    if cp(b["note"]) > 100:
                        errs.append("[%s] 협약 비고 100자 초과" % p["short"])
                    if b["src_kind"] != "STAFF" and not (b.get("src_url") or b.get("src_no")):
                        errs.append("[%s] 협약 출처 없음" % p["short"])
                    if b["rank_cd"] not in ranks:
                        errs.append("[%s] 협약 순위 매핑" % p["short"])
                else:
                    n_skip += 1
        for e in p["events"]:
            d, _w = event_desired(e, p.get("board_memo"), [{"dept_cd": "D1", "dept_name": "공공기관영업부"}, {"dept_cd": "D2", "dept_name": "영업관리부"}])
            if d["attend_dept_head"] == "ATTEND" and not d["attend_dept_cds"]:
                errs.append("[%s] 부장 참석인데 부서 없음" % p["short"])
    # 개별 규칙
    try:
        assert map_rank("MAIN", ["NONE", "JOINT"]) == ("NONE", None)
        assert map_rank("MAIN", ["FIRST", "SECOND", "SINGLE"]) == ("FIRST", None)
        assert map_rank("SINGLE", ["FIRST", "SECOND", "SINGLE"]) == ("SINGLE", None)
        assert map_rank("SINGLE", ["NONE", "JOINT"]) == ("NONE", None)
        banks = [{"code": "B02", "name": "KB국민은행"}, {"code": "B01", "name": "NH농협은행"}, {"code": "B12", "name": "iM뱅크(구 대구은행)"}]
        assert map_bank("KB국민은행", banks) == ("B02", None)
        assert map_bank("농협은행", banks) == ("B01", None)
        assert map_bank("iM뱅크", banks) == ("B12", None) or map_bank("iM뱅크", banks)[0] == "B12"
        assert map_bank("신한은행", banks)[0] is None            # 코드표에 신한이 없으면 건너뜀
        assert map_bank("불명", None)[0] is None and map_bank("미정(재공고 평가 중)", None)[0] is None
        assert map_bank("단독 응찰(KB국민은행)", None)[0] is None
        assert map_source({"src_kind": "PRESS", "src_url": "", "src_no": ""})[0] == "STAFF"
        assert map_source({"src_kind": "PRESS", "src_url": "https://a.b/c", "src_no": ""})[0] == "PRESS"
        assert map_source({"src_kind": "LINK", "src_url": "", "src_no": "X1"})[0] == "DOC_NO"
        long_line = {"note": "가" * 150, "tag": "[AI 추정]", "our_result": "미참여"}
        nt = contract_note(long_line, "원화")
        assert cp(nt) <= 100 and nt.startswith("[AI 추정] [원화]") and nt.endswith("당행 미참여"), "비고 자르기"
        body = {"term_from": "2023-03-12", "term_to": "2026-03-11", "bank_cd": "B04"}
        assert contract_exists(body, [{"term_from": "2023-03-12", "term_to": "2026-03-11", "bank_cd": "B04"}])
        assert not contract_exists(body, [{"term_from": "2023-03-12", "term_to": "2026-03-11", "bank_cd": "B01"}])
        assert map_depts(["영업관리", "없는부서"], [{"dept_cd": "D2", "dept_name": "영업관리부"}]) == (["D2"], ["없는부서"])
        d, _w = event_desired({"event": "BOARD", "date": "2026-12-09", "start_time": "15:00", "place": "p", "attend_dept": "ATTEND",
                               "dept_hint": []}, {"memo_text": "m"}, [])
        assert d["attend_dept_head"] == "UNSET" and d["memo"] == "m" and d["attend_dept_cds"] == [], "부서 없으면 UNSET"
        assert event_same({"plan_date": "2026-12-09", "start_time": "15:00", "place": "p", "attend_ceo": "UNSET", "attend_exec_head": "UNSET",
                           "attend_dept_head": "UNSET", "attend_dept_cds": [], "memo": "m"}, d)
        assert not event_same(None, d)
        assert event_body(d, None, None)["base_rev"] == 0
        assert minutes_exists([{"title": "t", "meeting_date": "2026-01-01"}], "t", "2026-01-01")
        assert not minutes_exists([{"title": "t", "meeting_date": "2026-01-02"}], "t", "2026-01-01")
        assert plan_period([{"period": "2026-03-01~2027-02-28"}, {"period": "2026-01-01~2026-12-31"}]) == (2026, 2027)
        assert plan_titles({"docs": [{"title": "a"}]}) == ["a"]
        tx = build_transcript([("의장", "a"), ("이사 갑", "b")])
        assert tx.startswith("참석자 1 / 00:00\na\n\n참석자 3 / 00:30\nb")
    except AssertionError as e:
        errs.append("순수 함수: %s" % (e or "규칙 위반"))
    if errs:
        print("selftest 실패 %d건:" % len(errs))
        for e in errs:
            print("  - " + e)
        return 1
    print("selftest 통과: 기관 %d곳, 메모 %d건, 회의록 %d회기, 행사 %d건, 협약 줄 %d(변환 %d·건너뜀 %d, 두 기관 종류로 시험), 사업 %d개"
          % (len(packs), sum(len(p["memos"]) for p in packs), sum(len(p["minutes"]) for p in packs), sum(len(p["events"]) for p in packs),
             sum(len(p["bank_contracts"]) for p in packs), n_contract, n_skip, sum(len(p["plan"]["items"]) for p in packs)))
    return 0


# ───────────────────────── 서버 읽기(계획) ─────────────────────────

class Ctx:
    def __init__(self, api, a):
        self.api, self.a = api, a
        self.insts = None
        self.today = a.today or datetime.date.today()
        self.ev_cache = {}
        self.sales_of = parse_kv(a.sales_of, "--sales-of")
        self.lead_of = parse_kv(a.lead_of, "--lead-of")


def find_inst(ctx, pack):
    if ctx.insts is None:
        st, b = ctx.api.call("GET", "/institutions", ctx.a.sales, screen="bid_board", button="refresh")
        if st != 200 or not isinstance(b, list):
            raise Stop("기관 목록을 읽지 못했습니다: " + ecode(st, b))
        ctx.insts = b
    iid = (pack.get("institution_id") or "").strip()
    if iid:
        hit = [i for i in ctx.insts if str(i.get("institution_id", "")).lower() == iid.lower()]
        if len(hit) == 1:
            return hit[0], None
    rec, why = match_inst(ctx.insts, pack["name_ko"])
    return rec, why


def read_events(ctx, actor, center: str):
    """center(yyyy-MM-dd) 앞뒤 180일의 행사 목록 — (rows, dept_options). 같은 창은 한 번만 읽는다."""
    d = datetime.date.fromisoformat(center)
    f, t = (d - datetime.timedelta(days=180)).isoformat(), (d + datetime.timedelta(days=180)).isoformat()
    key = (actor, f, t)
    if key not in ctx.ev_cache:
        st, b = ctx.api.call("GET", "/event-schedules?from=%s&to=%s" % (f, t), actor, screen="event_sched", button="refresh")
        ok = st == 200 and isinstance(b, dict)
        ctx.ev_cache[key] = ((b.get("rows") or [], b.get("dept_options") or []) if ok else (None, None))
    return ctx.ev_cache[key]


def survey(ctx, short, pack):
    """기관 한 곳의 할 일 목록을 서버를 읽어 만든다(쓰기 없음). 반환 dict: head, skipped, ops{kind: [op]}."""
    a, api = ctx.a, ctx.api
    out = {"short": short, "name": pack["name_ko"], "ops": {k: [] for k in KINDS}, "skip": None, "case": None}
    rec, why = find_inst(ctx, pack)
    if rec is None:
        out["skip"] = "기관 찾지 못함(%s)" % why
        return out
    inst_id = rec["institution_id"]
    out["inst_id"] = inst_id
    rows = find_cases(api, a.sales, [inst_id]).get(inst_id) or []
    if not rows:
        out["skip"] = "건 없음(GOAL 입찰 건이 없음 — 건을 새로 만들지 않음)"
        return out
    row = pick_case(rows)
    bid = row["bid_case_id"]
    out["case"] = bid
    st, asg = api.call("GET", "/bidcases/%s/assignments" % bid, a.sales, screen="prep_detail", button="open")
    emps = [x.get("emp_no") for x in (asg.get("assignees") or [])] if st == 200 and isinstance(asg, dict) else []
    sales = ctx.sales_of.get(short) or (a.sales if a.sales in emps else (emps[0] if emps else None))
    if not sales:
        out["skip"] = "활성 담당자를 못 찾음(배정 조회 HTTP %s)" % st
        return out
    out.update({"sales": sales, "lead": ctx.lead_of.get(sales) or a.lead, "inst_id": inst_id})
    st, view = api.call("GET", "/bidcases/%s/prep" % bid, sales, screen="prep_detail", button="open")
    if st != 200 or not isinstance(view, dict):
        out["skip"] = "상세를 읽지 못함(%s)" % ecode(st, view)
        return out
    out["view"] = view
    kinds = set(a.kinds)
    if "events" in kinds:
        survey_events(ctx, pack, out)
    if "contracts" in kinds:
        survey_contracts(ctx, pack, out)
    if "plan" in kinds:
        survey_plan(ctx, pack, out)
    if "minutes" in kinds:
        survey_minutes(ctx, pack, out)
    if "memos" in kinds:
        survey_memos(ctx, pack, out)
    return out


def survey_events(ctx, pack, out):
    ops = out["ops"]["events"]
    for e in pack["events"]:
        ev = EVENT_CD[e["event"]]
        rows, opts = read_events(ctx, out["sales"], e["date"])
        if rows is None:
            ops.append({"state": "ERROR", "label": ev, "why": "행사 목록을 읽지 못함"})
            continue
        d, warns = event_desired(e, pack.get("board_memo"), opts)
        row = next((r for r in rows if r.get("bid_case_id") == out["case"] and r.get("event_cd") == ev), None)
        state = "EXISTS" if event_same(row, d) else "NEW"
        ops.append({"state": state, "label": ev, "ev": ev, "d": d, "row": row, "warns": warns})


def survey_contracts(ctx, pack, out):
    ops = out["ops"]["contracts"]
    if not pack["bank_contracts"]:
        return
    st, cur = ctx.api.call("GET", "/institutions/%s/bank-contracts" % out["inst_id"], ctx.a.sales, screen="institution_edit", button="open")
    if st != 200 or not isinstance(cur, dict):
        ops.append({"state": "ERROR", "label": "협약", "why": ecode(st, cur)})
        return
    codes = cur.get("codes") or {}
    ranks = [x["code"] for x in codes.get("ranks") or []]
    accounts = bool(codes.get("accounts"))
    banks = codes.get("banks") or []
    for ln in pack["bank_contracts"]:
        body, why, notes = contract_body(ln, ranks, accounts, banks)
        label = "%s~%s" % (ln.get("term_from") or "?", ln.get("term_to"))
        if body is None:
            ops.append({"state": "SKIP", "label": label, "why": why})
        elif contract_exists(body, cur.get("lines")):
            ops.append({"state": "EXISTS", "label": label})
        else:
            ops.append({"state": "NEW", "label": label, "body": body, "notes": notes})


def survey_plan(ctx, pack, out):
    ops = out["ops"]["plan"]
    plan = pack.get("plan")
    if not plan or not plan.get("items"):
        return
    st, det = ctx.api.call("GET", "/institutions/%s/plans" % out["inst_id"], ctx.a.sales, screen="plan_import", button="open")
    if st != 200 or not isinstance(det, dict):
        ops.append({"state": "ERROR", "label": plan["title"], "why": ecode(st, det)})
        return
    titles = plan_titles(det)
    if plan["title"] in titles:
        ops.append({"state": "EXISTS", "label": plan["title"]})
    elif titles and not ctx.a.plan_overwrite:
        ops.append({"state": "SKIP", "label": plan["title"],
                    "why": "이 기관에 이미 다른 사업계획 문서 %d건 — 새 판이 대체하므로 --plan-overwrite 가 있어야 올림" % len(titles)})
    elif not ctx.a.admin:
        ops.append({"state": "SKIP", "label": plan["title"], "why": "관리자 사번(--admin) 없음"})
    else:
        ops.append({"state": "NEW", "label": plan["title"], "plan": plan})


def survey_minutes(ctx, pack, out):
    ops = out["ops"]["minutes"]
    if not pack["minutes"]:
        return
    sales = out["sales"]
    st, ofc = ctx.api.call("GET", "/board-materials/of-case?bid_case_id=%s" % out["case"], sales, screen="board_write", button="minutes_list")
    mid = ofc.get("material_id") if st == 200 and isinstance(ofc, dict) else None
    out["material_id"] = mid
    items = []
    if mid is not None:
        st, lst = ctx.api.call("GET", "/board-materials/%s/minutes" % mid, sales, screen="board_write", button="minutes_list")
        items = lst.get("items") or [] if st == 200 and isinstance(lst, dict) else []
    for mn in pack["minutes"]:
        label = "%s %s" % (mn["meeting_date"], mn["title"][:20])
        ops.append({"state": "EXISTS" if minutes_exists(items, mn["title"], mn["meeting_date"]) else "NEW", "label": label, "mn": mn,
                    "no_material": mid is None})


def survey_memos(ctx, pack, out):
    ops = out["ops"]["memos"]
    view, a = out["view"], ctx.a
    cstate, cstatus = view.get("state_cd"), view.get("case_status")
    closed = (cstatus is not None and cstatus != "ACTIVE") or cstate not in CHECK_STATES
    stages = view.get("stages") or {}
    event_steps = {op["ev"] for op in out["ops"]["events"] if op.get("ev")}
    steps = []
    for m in pack["memos"]:
        if m["step"] not in steps:
            steps.append(m["step"])
    for step in steps:
        sp = {"state": "NEW", "label": STEP_LABEL[step], "step": step, "set_name": None, "set_no": None, "memos": [], "hold": None, "plan": None}
        sv = stages.get(step) if isinstance(stages.get(step), dict) else None
        mine = [m for m in pack["memos"] if m["step"] == step]
        sp["set_name"] = mine[0]["set_name"]
        if closed:
            sp.update(state="BLOCK", why="끝난 건 또는 쓰기 불가 상태(%s/%s)" % (cstatus, cstate))
        elif sv is None:
            sp.update(state="BLOCK", why="상세 응답에 단계 정보 없음")
        else:
            if sv.get("hold_cd") != "TARGET":
                sp["hold"] = {"rev": sv.get("rev", 0)}
            if step != "RATE_PRE":
                mt = sv.get("meeting") or {}
                if not mt.get("date") and not mt.get("tbd") and step not in event_steps:
                    sp["plan"] = {"rev": mt.get("rev", 0)}
            have = next((s for s in sv.get("sheets") or [] if s.get("set_name") == sp["set_name"]), None)
            if have:
                sp["set_no"] = have.get("set_no")
            existing = {x.get("text") for x in (have or {}).get("memos") or []}
            for m in mine:
                sp["memos"].append({"text": m["memo_text"], "role": m["actor_role"], "done": m["memo_text"] in existing})
            if (sp["hold"] or sp["plan"]) and not a.prepare_stages:
                sp.update(state="BLOCK", why="선행 필요(개최 여부 대상 또는 개최일 미정 저장) — 대시보드에 영향이 있으니 확인 후 --prepare-stages")
            elif all(x["done"] for x in sp["memos"]):
                sp["state"] = "EXISTS"
        ops.append(sp)


# ───────────────────────── 표 출력 ─────────────────────────

def count(ops, state):
    return sum(1 for o in ops if o["state"] == state)


def memo_counts(ops):
    new = ex = blocked = 0
    for sp in ops:
        if sp["state"] == "BLOCK":
            blocked += len(sp.get("memos") or []) or 0
            continue
        new += sum(1 for m in sp["memos"] if not m["done"])
        ex += sum(1 for m in sp["memos"] if m["done"])
    return new, ex, blocked


def cell(ops, state_new="NEW"):
    return "새 %d / 있음 %d / 건너뜀·막힘 %d" % (count(ops, "NEW"), count(ops, "EXISTS"), count(ops, "SKIP") + count(ops, "BLOCK") + count(ops, "ERROR"))


def print_table(results, a):
    print("계획(%s) — 서버 %s, 종류 %s" % ("쓰기 실행" if a.execute else "dry-run, 읽기만 했음", a.base, ",".join(a.kinds)))
    for r in results:
        head = "[%s] %s" % (r["short"], r["name"])
        if r.get("skip"):
            print("\n%s  -> 건너뜀: %s" % (head, r["skip"]))
            continue
        print("\n%s  건 %s" % (head, r["case"]))
        for k, label in (("events", "일정"), ("contracts", "은행 협약"), ("plan", "사업계획"), ("minutes", "회의록")):
            ops = r["ops"][k]
            if ops:
                print("   - %s: %s" % (label, cell(ops)))
                for o in ops:
                    if o["state"] in ("SKIP", "ERROR"):
                        print("       · %s: %s" % (o["label"], o.get("why")))
                    for w in o.get("warns") or o.get("notes") or []:
                        print("       · %s: %s" % (o["label"], w))
                    if o.get("no_material") and o["state"] == "NEW":
                        print("       · 이사회 자료가 없어 실행 때 새로 시작합니다(%s)" % o["label"])
        mo = r["ops"]["memos"]
        if mo:
            n, e, b = memo_counts(mo)
            print("   - 메모: 새 %d / 있음 %d / 막힘 %d" % (n, e, b))
            for sp in mo:
                if sp["state"] == "BLOCK":
                    print("       · %s: 막힘 — %s" % (sp["label"], sp["why"]))
    tot = {k: [0, 0, 0] for k in KINDS}
    for r in results:
        for k in KINDS:
            if k == "memos":
                n, e, b = memo_counts(r["ops"][k])
            else:
                n, e, b = count(r["ops"][k], "NEW"), count(r["ops"][k], "EXISTS"), count(r["ops"][k], "SKIP") + count(r["ops"][k], "ERROR")
            tot[k][0] += n
            tot[k][1] += e
            tot[k][2] += b
    names = {"memos": "메모", "events": "일정", "minutes": "회의록", "contracts": "협약", "plan": "사업계획"}
    print("\n합계(새/있음/건너뜀·막힘): " + ", ".join("%s %d/%d/%d" % (names[k], *tot[k]) for k in KINDS if k in a.kinds)
          + " · 건 없음 등으로 건너뛴 기관 %d곳" % sum(1 for r in results if r.get("skip")))


# ───────────────────────── 쓰기 ─────────────────────────

def apply_events(ctx, r):
    api = ctx.api
    sales, bid = r["sales"], r["case"]
    fails = 0
    for op in r["ops"]["events"]:
        if op["state"] != "NEW":
            continue
        ev, d, row = op["ev"], op["d"], op.get("row") or {}
        base, pbase = row.get("base_rev") or 0, row.get("plan_base_rev") or 0
        st, resp = api.call("PUT", "/bidcases/%s/events/%s" % (bid, ev), sales, event_body(d, base, pbase), "event_sched", "edit_save")
        if st == 409 and err_code(resp) == "FIRST_DATE_ELSEWHERE" and ev == "PT":
            # PT 첫 날짜는 기관 상세 끝점으로 먼저(서버 규칙) — 그다음 같은 날짜로 참석·메모를 저장한다
            body = {"start_time": d["start_time"], "place": d["place"], "plan_date": d["plan_date"], "tbd": False,
                    "base_rev": base, "plan_base_rev": pbase}
            st, resp = api.call("PUT", "/bidcases/%s/prep/presentation" % bid, sales, body, "prep_detail", "pt_save")
            if st < 300 and isinstance(resp, dict):
                e2 = resp.get("event") or {}
                st, resp = api.call("PUT", "/bidcases/%s/events/%s" % (bid, ev), sales,
                                    event_body(d, e2.get("base_rev"), e2.get("plan_base_rev")), "event_sched", "edit_save")
        if st >= 300:
            print("     실패 일정 %s: %s" % (ev, ecode(st, resp)))
            fails += 1
        else:
            print("     일정 %s 저장" % ev)
    return fails


def apply_contracts(ctx, r):
    fails = 0
    for op in r["ops"]["contracts"]:
        if op["state"] != "NEW":
            continue
        path = "/institutions/%s/bank-contracts" % r["inst_id"]
        st, resp = ctx.api.call("POST", path, r["sales"], op["body"], "institution_edit", "save_bank_contract")
        if st == 409 and err_code(resp) == "DUP_RANK":   # 같은 순위 기간 겹침 — 자료가 그렇게 정해져 있어 알고 저장한다
            st, resp = ctx.api.call("POST", path, r["sales"], dict(op["body"], confirm_overlap=True), "institution_edit", "save_bank_contract")
        if st >= 300:
            print("     실패 협약 %s: %s" % (op["label"], ecode(st, resp)))
            fails += 1
        else:
            print("     협약 %s 저장" % op["label"])
    return fails


def multipart_file(api, method, path, actor, name, filename, text, screen, button):
    return api.call(method, path, actor, None, screen, button, [(name, text, filename, "text/csv; charset=utf-8")])


def apply_plan(ctx, r):
    fails = 0
    for op in r["ops"]["plan"]:
        if op["state"] != "NEW":
            continue
        text = build_plan_csv(r["inst_id"], op["plan"], ctx.today, ctx.a.plan_url)
        st, resp = multipart_file(ctx.api, "POST", "/institutions/%s/plans/import" % r["inst_id"], ctx.a.admin, "file",
                                  plan_file_name(r["inst_id"], ctx.today), text, "plan_import", "plan_upload")
        if st >= 300:
            print("     실패 사업계획: %s" % ecode(st, resp))
            fails += 1
        else:
            print("     사업계획 %d개 올림" % len(op["plan"]["items"]))
    return fails


def ensure_material(ctx, r, mn):
    """이사회 자료 번호. 없으면 POST /board-materials(건·연도)로 시작한다 — 회의록 2회기가 모두 이 자료 한 건에 붙는다."""
    if r.get("material_id") is not None:
        return r["material_id"], None
    year = max(int(m["meeting_date"][:4]) for m in load_pack(r["short"])["minutes"])
    st, resp = ctx.api.call("POST", "/board-materials", r["sales"], {"bid_case_id": r["case"], "year": year}, "board_list", "create")
    if st == 409 and isinstance(resp, dict) and err_code(resp) == "ALREADY_EXISTS":
        mid = (resp.get("detail") or resp).get("material_id")
    elif st < 300 and isinstance(resp, dict):
        mid = resp.get("material_id")
    else:
        return None, "이사회 자료 시작: " + ecode(st, resp)
    r["material_id"] = mid
    return mid, None


def apply_minutes(ctx, r):
    fails = 0
    api = ctx.api
    for op in r["ops"]["minutes"]:
        if op["state"] != "NEW":
            continue
        mn = op["mn"]
        mid, err = ensure_material(ctx, r, mn)
        if err or mid is None:
            print("     실패 회의록 %s: %s" % (op["label"], err or "자료 번호 없음"))
            fails += 1
            continue
        transcript, summary = build_transcript(mn["items"]), build_summary(mn["summary"])
        base_opt = {"meeting_date": mn["meeting_date"], "title": mn["title"]}

        def parts(opt):
            return [("transcript", transcript, "transcript.txt", "text/plain; charset=utf-8"),
                    ("summary", summary, "summary.txt", "text/plain; charset=utf-8"),
                    ("options", json.dumps(opt, ensure_ascii=False), "options.json", "application/json")]
        st, pv = api.call("POST", "/board-materials/%s/minutes/preview" % mid, r["sales"], None, "board_minutes_upload", "minutes_preview", parts(base_opt))
        if st != 200 or not isinstance(pv, dict):
            print("     실패 회의록 %s 미리보기: %s" % (op["label"], ecode(st, pv)))
            fails += 1
            continue
        got = [t.get("text") for t in pv.get("transcript") or []]
        if got != [t for _s, t in mn["items"]]:
            print("     실패 회의록 %s: 서버 가림 규칙이 발언 본문을 바꿔 올리지 않음" % op["label"])
            fails += 1
            continue
        opt = dict(base_opt, rules_ack=True, preview_digest=pv.get("preview_digest"))
        st, resp = api.call("POST", "/board-materials/%s/minutes" % mid, r["sales"], None, "board_minutes_upload", "minutes_upload", parts(opt))
        if st == 409 and err_code(resp) == "ALREADY_UPLOADED":
            print("     회의록 %s 이미 있음" % op["label"])
        elif st >= 300:
            print("     실패 회의록 %s 등록: %s" % (op["label"], ecode(st, resp)))
            fails += 1
        else:
            print("     회의록 %s 올림" % op["label"])
    return fails


def apply_memos(ctx, r):
    api, fails = ctx.api, 0
    bid, sales, lead = r["case"], r["sales"], r["lead"]
    for sp in r["ops"]["memos"]:
        if sp["state"] != "NEW":
            continue
        step = sp["step"]
        # 일정을 먼저 저장했으므로 선행 조건(개최 여부·개최일)을 다시 읽어 판단한다
        st, v = api.call("GET", "/bidcases/%s/prep" % bid, sales, screen="prep_detail", button="open")
        sv = ((v or {}).get("stages") or {}).get(step) if st == 200 and isinstance(v, dict) else None
        if not isinstance(sv, dict):
            print("     실패 메모 %s: 단계 정보를 읽지 못함" % sp["label"])
            fails += 1
            continue
        if sv.get("hold_cd") != "TARGET":
            st, resp = api.call("PUT", "/bidcases/%s/prep/stages/%s/hold" % (bid, step), sales,
                                {"hold_cd": "TARGET", "base_rev": sv.get("rev", 0)}, "prep_detail", "hold_target")
            if st >= 300:
                print("     실패 메모 %s 개최 여부: %s" % (sp["label"], ecode(st, resp)))
                fails += 1
                continue
        mt = sv.get("meeting") or {}
        if step != "RATE_PRE" and not mt.get("date") and not mt.get("tbd"):
            st, pl = api.call("GET", "/bidcases/%s/prep/plan-dates" % bid, sales, screen="prep_detail", button="plan_open")
            cur = next((x for x in (pl.get("steps") or []) if x.get("step_cd") == step), {}) if st == 200 and isinstance(pl, dict) else {}
            st, resp = api.call("PUT", "/bidcases/%s/prep/plan-dates/%s" % (bid, step), sales,
                                {"tbd": True, "base_rev": cur.get("rev_no", mt.get("rev", 0))}, "prep_detail", "plan_set")
            if st >= 300:
                print("     실패 메모 %s 개최일: %s" % (sp["label"], ecode(st, resp)))
                fails += 1
                continue
        have = next((s for s in sv.get("sheets") or [] if s.get("set_name") == sp["set_name"]), None)
        set_no = have.get("set_no") if have else None
        existing = {x.get("text") for x in (have or {}).get("memos") or []}
        if set_no is None:
            st, resp = api.call("POST", "/bidcases/%s/prep/stages/%s/sheets" % (bid, step), sales,
                                {"set_name": sp["set_name"], "rows": []}, "prep_detail", "sheet_save")
            if st >= 300 or not isinstance(resp, dict) or resp.get("set_no") is None:
                print("     실패 메모 %s 세트 만들기: %s" % (sp["label"], ecode(st, resp)))
                fails += 1
                continue
            set_no = resp["set_no"]
        posted = 0
        for m in sp["memos"]:
            if m["done"] or m["text"] in existing:
                continue
            actor = sales if m["role"] == "영업" else lead
            st, resp = api.call("POST", "/bidcases/%s/prep/stages/%s/sheets/%s/memos" % (bid, step, set_no), actor,
                                {"text": m["text"]}, "prep_detail", "sheet_memo_add")
            if st >= 300:
                print("     실패 메모 %s(%s): %s" % (sp["label"], m["role"], ecode(st, resp)))
                fails += 1
                break
            posted += 1
        print("     메모 %s %d건 올림" % (sp["label"], posted))
    return fails


APPLY = {"events": apply_events, "contracts": apply_contracts, "plan": apply_plan, "minutes": apply_minutes, "memos": apply_memos}


# ───────────────────────── main ─────────────────────────

def run(a) -> int:
    only = [s.strip() for s in a.only.split(",")] if a.only else list(SHORTS)
    bad = [s for s in only if s not in SHORTS]
    if bad:
        raise Stop("모르는 기관 이름: %s (가능: %s)" % (", ".join(bad), ",".join(SHORTS)))
    a.kinds = [k for k in KINDS if (not a.kinds_arg or k in a.kinds_arg.split(","))]
    api = Api(a.base)
    ctx = Ctx(api, a)
    for who, emp in (("영업", a.sales), ("팀장", a.lead)) + ((("관리자", a.admin),) if a.admin else ()):
        st, org = api.call("GET", "/me/org", emp, screen="bid_board", button="refresh")
        if st != 200:
            raise Stop("%s 계정을 쓸 수 없습니다(%s) — 사번 등록·활성과 서버 기동을 확인." % (who, ecode(st, org)))
        print("%s 계정 확인됨" % who)
    results = []
    for s in only:
        p = load_pack(s)
        errs = validate_pack(dict(p, short=s))
        if errs:
            raise Stop("자료 검사 실패(--selftest 로 보세요): %s" % errs[0])
        results.append(survey(ctx, s, p))
    print_table(results, a)
    if not a.execute:
        print("\ndry-run: 여기까지 읽기만 했습니다. 적재하려면 DB 백업 뒤 --execute.")
        return 0
    fails = 0
    print("\n적재 시작")
    for r in results:
        if r.get("skip"):
            continue
        print("\n[%s] %s" % (r["short"], r["name"]))
        for k in a.kinds:
            fails += APPLY[k](ctx, r)
    print("\n끝났습니다. 실패 %d건. 다시 돌리면 이미 들어간 것은 '있음'으로 건너뜁니다." % fails)
    return 1 if fails else 0


def main(argv=None):
    _utf8()
    argv = list(sys.argv[1:] if argv is None else argv)
    if "--selftest" in argv:
        return selftest()
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--base", default="http://localhost:8080", help="localhost 서버만")
    ap.add_argument("--only", help="기관 선택(쉼표): " + ",".join(SHORTS))
    ap.add_argument("--kinds", dest="kinds_arg", help="종류 선택(쉼표): " + ",".join(KINDS))
    ap.add_argument("--execute", action="store_true", help="실제로 쓴다(없으면 dry-run)")
    ap.add_argument("--sales", default=DEFAULT_SALES, help="영업(담당자) 기본 사번")
    ap.add_argument("--lead", default=DEFAULT_LEAD, help="팀장 기본 사번")
    ap.add_argument("--admin", help="관리자 사번(사업계획 import 에만 필요)")
    ap.add_argument("--sales-of", action="append", default=[], help="기관이름(short)=영업 담당 사번")
    ap.add_argument("--lead-of", action="append", default=[], help="영업 사번=팀장 사번")
    ap.add_argument("--prepare-stages", action="store_true", help="개최 여부가 대상이 아니면 대상으로, 개최일이 없으면 '미정'으로 바꾼다(대시보드 영향)")
    ap.add_argument("--plan-overwrite", action="store_true", help="이미 다른 사업계획 문서가 있어도 새 판으로 올린다(기존 판은 최신 판에서 빠진다)")
    ap.add_argument("--plan-url", default=PLAN_URL_DEFAULT, help="사업계획 출처URL 자리표시(서버 필수 칸)")
    ap.add_argument("--today", type=datetime.date.fromisoformat, default=None, help="확인일·파일 이름 날짜(기본 오늘)")
    a = ap.parse_args(argv)
    try:
        return run(a)
    except (Stop, ValueError, OSError) as exc:
        print("중단: %s" % exc, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
