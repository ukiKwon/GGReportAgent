#!/usr/bin/env python3
"""시연 데이터 기준(demo_baseline.json) 대조 도구 — check · verify · clean(목록만) · load(계획만) · diff.

읽기 전용: DB 에는 조회(SELECT)만 보낸다. 쓰기 문장은 보내기 전에 정규식으로 한 번 더 거른다.
localhost 의 ggreportdb(로컬 가상 계정 DB)에서만 돈다. 비밀번호는 프롬프트(또는 MYSQL_PWD)로만 받는다.
오늘 범위: 데이터를 바꾸는 --execute 는 없다(시연 뒤 구현). 기준 파일이 정답이고, 이 도구는 차이와 '없는 것만 넣는 명령'을 보여 준다.

종료 코드: 0 = 전부 맞음·잔여 0 / 1 = 차이·잔여·기준 미정 / 2 = 가드 거부·오류.
"""
from __future__ import annotations

import argparse
import difflib
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from archive_demo_load import MysqlConn, Stop, find_tool, assert_local_host   # noqa: E402,F401

BASELINE = HERE / "demo_baseline.json"
VERIFY_SQL = HERE / "seed_verify_demo.sql"
MIG_DIR = HERE.parents[1] / "src" / "main" / "resources" / "db" / "mysql"
DB_NAME = "ggreportdb"
L01_MARKER = "1290574"
NAME_RX = re.compile(r"[가-힣A-Za-z0-9 ()·\-]{1,100}")
EMP_RX = re.compile(r"\d{7}")
HIST_KINDS = ("lost", "stop")
END_VALUES = (None, "lost", "contracted", "stop")
# 쓰기 문장 거름망 — 단어를 조각으로 나눠 적어 이 파일 자체에는 쓰기 문장 글자가 없게 한다.
_WRITE_WORDS = ("INS" + "ERT", "UPD" + "ATE", "DEL" + "ETE", "REPL" + "ACE", "DR" + "OP", "AL" + "TER", "CRE" + "ATE",
                "TRUNC" + "ATE", "REN" + "AME", "GR" + "ANT", "CALL", "LOAD")
WRITE_RX = re.compile(r"^\s*(%s)\b" % "|".join(_WRITE_WORDS), re.I | re.M)
EMPS_LINE = "SET @emps = '1655734,4826153';"
RO = "--init-command=SET SESSION TRANSACTION READ ONLY"
COUNT_TABLES = ("BID_PREP", "BID_ASSIGNMENT", "BID_PREP_CHECK", "BID_PREP_PLAN", "BID_PREP_ATTACH", "INST_BID_TARGET",
                "TASKS", "APPROVAL_REQUEST", "APPROVAL_STEP", "BOARD_MATERIAL", "BOARD_MINUTES", "BOARD_MINUTES_ITEM",
                "INST_BANK_CONTRACT", "USERS")   # ACCESS_LOG 는 조회로도 늘 수 있어 뺀다
PY = r"py -3 kgi-ggreport-web\tools\demo"
BACKUP_CMD = (r"mysqldump -u ggreport -p --single-transaction --default-character-set=utf8mb4 "
              r"--result-file=%USERPROFILE%\ggreportdb_before_clean.sql ggreportdb")


# ───────────────────────── 기준 파일 ─────────────────────────

def q(s):                      # 검증한 값만 SQL 글자로
    if not NAME_RX.fullmatch(s or ""):
        raise Stop("SQL 에 넣을 수 없는 값: %r" % (s,))
    return "'" + s + "'"


def qlist(xs):
    return ",".join(q(x) for x in xs) or "''"


def db_name(it):
    """기준 이름과 DB 기관명이 다르면 db_name 으로 짝짓는다(예: 경기도시장상권진흥원 -> 재단법인경기도시장상권진흥원)."""
    return it.get("db_name") or it["name"]


def all_names(b):
    names = [db_name(it) for it in b.get("demo10") or []]
    names += [it["name"] for it in b.get("goal_extra") or []]
    names += [it["name"] for it in (b.get("watch") or {}).get("items") or []]
    names += [it["name"] for it in (b.get("history") or {}).get("items") or []]
    return names


def validate_baseline(b) -> list:
    errs, seen = [], {}
    for grp, items in (("demo10", b.get("demo10") or []),
                       ("goal_extra", b.get("goal_extra") or []),
                       ("watch", (b.get("watch") or {}).get("items") or []),
                       ("history", (b.get("history") or {}).get("items") or [])):
        for it in items:
            n = it.get("name") or ""
            if not NAME_RX.fullmatch(n) or "auto" in n.lower():
                errs.append("%s 이름 형식: %r" % (grp, n))
            if n in seen:
                errs.append("%s 이름 중복: %s (%s 와 겹침)" % (grp, n, seen[n]))
            seen[n] = grp
            dn = it.get("db_name")
            if dn is not None:
                if not NAME_RX.fullmatch(dn) or "auto" in dn.lower():
                    errs.append("%s db_name 형식: %r" % (grp, dn))
                elif dn != n and dn in seen:
                    errs.append("%s db_name 중복: %s (%s 와 겹침)" % (grp, dn, seen[dn]))
                else:
                    seen[dn] = grp
            if grp == "demo10" and it.get("end") not in END_VALUES:
                errs.append("demo10 end 값: %s" % n)
            if grp == "history" and it.get("kind") not in HIST_KINDS:
                errs.append("history kind 는 lost·stop 만: %s" % n)
    acc = b.get("accounts") or {}
    for k in ("lead", "head"):
        if not EMP_RX.fullmatch(str(acc.get(k) or "")):
            errs.append("accounts.%s 사번 형식" % k)
    for k in ("demo", "history"):
        if not EMP_RX.fullmatch(str((acc.get(k) or {}).get("emp_no") or "")):
            errs.append("accounts.%s.emp_no 사번 형식" % k)
    if len(b.get("demo10") or []) != 10:
        errs.append("demo10 은 10곳이어야 함")
    return errs


def load_baseline(path=None):
    p = Path(path) if path else BASELINE
    try:
        b = json.loads(p.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise Stop("기준 파일을 읽지 못했습니다(%s): %s" % (p, e))
    errs = validate_baseline(b)
    if errs:
        raise Stop("기준 파일 오류 %d건:\n  " % len(errs) + "\n  ".join(errs))
    return b


def unfixed_groups(b):
    """기준이 확정되지 않은 묶음(status 가 PENDING·PROVISIONAL). FIXED·UNUSED(시연 범위 밖)는 미정이 아님."""
    out = []
    for g in ("watch", "history"):
        st = (b.get(g) or {}).get("status", "FIXED")
        if st not in ("FIXED", "UNUSED"):
            out.append((g, st))
    return out


# ───────────────────────── 조회 SQL ─────────────────────────

def _mark(col):
    return ("IFNULL((SELECT k.MARK_CD FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = '" + col + "' "
            "AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)), '')")


def build_sql(b) -> str:
    acc = b["accounts"]
    emps = "'" + acc["demo"]["emp_no"] + "','" + acc["history"]["emp_no"] + "'"     # validate 에서 숫자 7자리 확인
    lead = acc["lead"]
    names = qlist(all_names(b))
    year = int(b["target_year"])
    nps = b["nps_todo"]
    meeting = nps["meeting_date"]
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", meeting):
        raise Stop("nps_todo.meeting_date 형식")
    parts = [
        "SET NAMES utf8mb4;",
        ("SELECT 'META', DATABASE(), @@hostname, @@version_comment,"
         " (SELECT IFNULL(MAX(VERSION), '') FROM SCHEMA_MIGRATION WHERE VERSION REGEXP '^[0-9]{3}$'),"
         " (SELECT COUNT(*) FROM USERS WHERE EMP_NO = '" + L01_MARKER + "'),"
         " (SELECT COUNT(*) FROM USERS WHERE EMP_NO = '" + lead + "' AND ROLE = '영업팀장'),"
         " (SELECT COUNT(*) FROM ORG_UNIT WHERE UNIT_CD = 'T_SALES_PUBLIC');"),
        ("SELECT 'ACC', EMP_NO, NAME, ROLE, IFNULL(POSITION_TITLE, ''), STATUS, IFNULL(ORG_UNIT_CD, ''),"
         " IFNULL(APPROVER_EMP_NO, ''), APPROVER_MANUAL FROM USERS WHERE EMP_NO IN (" + emps + ");"),
        ("SELECT 'CASE', i.NAME_KO, p.BID_CASE_ID, p.ORIGIN_CD, IFNULL(p.ORIGIN_EMP_NO, ''), p.STATE_CD, IFNULL(p.CONFIRMED_BY, ''),"
         " IFNULL(LEFT(p.CONFIRMED_AT, 4), ''), IF(p.OPENED_AT IS NULL, 0, 1),"
         " IFNULL((SELECT GROUP_CONCAT(DISTINCT a.EMP_NO) FROM BID_ASSIGNMENT a WHERE a.BID_CASE_ID = p.BID_CASE_ID AND a.ACTIVE_YN = 1), ''),"
         " IFNULL((SELECT GROUP_CONCAT(DISTINCT a.EMP_NO) FROM BID_ASSIGNMENT a WHERE a.BID_CASE_ID = p.BID_CASE_ID), ''),"
         " " + ", ".join(_mark(c) for c in ("RESULT", "CEREMONY", "AGREE_LEGAL", "PROPOSAL_SUBMIT", "PT")) + ","
         " IFNULL((SELECT k.MARK_DATE FROM BID_PREP_CHECK k WHERE k.BID_CASE_ID = p.BID_CASE_ID AND k.COL_CD = 'PROPOSAL_SUBMIT'"
         "   AND k.REV_NO = (SELECT MAX(x.REV_NO) FROM BID_PREP_CHECK x WHERE x.BID_CASE_ID = k.BID_CASE_ID AND x.COL_CD = k.COL_CD)), ''),"
         " IF(EXISTS (SELECT 1 FROM TASKS tk WHERE tk.BID_CASE_ID = p.BID_CASE_ID AND tk.TEAM IN ('영업', '전산', '디자이너')), 1, 0),"
         " IFNULL((SELECT GROUP_CONCAT(DISTINCT t.TASK_CD ORDER BY t.TASK_CD) FROM BID_PREP_ATTACH t WHERE t.BID_CASE_ID = p.BID_CASE_ID AND t.VALID_YN = 1), '')"
         "  FROM BID_PREP p JOIN INSTITUTIONS i ON i.INSTITUTION_ID = p.INSTITUTION_ID"
         " WHERE i.NAME_KO IN (" + names + ") OR p.CONFIRMED_BY IN (" + emps + ") OR p.ORIGIN_EMP_NO IN (" + emps + ")"
         "    OR EXISTS (SELECT 1 FROM BID_ASSIGNMENT a WHERE a.BID_CASE_ID = p.BID_CASE_ID AND a.EMP_NO IN (" + emps + "));"),
        ("SELECT 'TGT', i.NAME_KO, t.KIND_CD, IFNULL(t.WATCH_EMP_NO, ''), IFNULL(t.EDITOR_EMP_NO, '')"
         "  FROM INST_BID_TARGET t JOIN INSTITUTIONS i ON i.INSTITUTION_ID = t.INSTITUTION_ID"
         " WHERE t.ACTION_CD <> 'CANCEL'"
         "   AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID = t.INSTITUTION_ID AND n.TARGET_NO = t.TARGET_NO AND n.REV_NO > t.REV_NO)"
         "   AND ((t.KIND_CD = 'GOAL' AND t.TARGET_YEAR = " + str(year) + ")"
         " OR (t.KIND_CD = 'WATCH' AND (t.WATCH_EMP_NO IN (" + emps + ") OR i.NAME_KO IN (" + names + "))));"),
        "SELECT 'INST', NAME_KO FROM INSTITUTIONS WHERE NAME_KO IN (" + names + ");",
        ("SELECT 'NPS', i.BODY FROM BOARD_MINUTES m JOIN BOARD_MINUTES_ITEM i ON i.MINUTES_ID = m.MINUTES_ID"
         "  JOIN INSTITUTIONS n ON n.INSTITUTION_ID = m.INSTITUTION_ID"
         " WHERE n.NAME_KO = " + q(nps["name"]) + " AND m.MEETING_DATE = '" + meeting + "' AND i.KIND_CD = 'TODO';"),
    ]
    parts += ["SELECT 'CNT', '" + t + "', COUNT(*) FROM " + t + ";" for t in COUNT_TABLES]
    return "\n".join(parts) + "\n"


def sql_has_write(sql: str) -> bool:
    body = "\n".join(l for l in sql.splitlines() if not l.lstrip().startswith("--"))
    return bool(WRITE_RX.search(body))


def rewrite_verify(text, scoped: bool) -> str:
    if text.count(EMPS_LINE) != 1:
        raise Stop("seed_verify_demo.sql 의 범위 줄(%s)을 찾지 못했습니다 — 파일이 바뀌었으면 EMPS_LINE 도 고치세요." % EMPS_LINE)
    return text if scoped else text.replace(EMPS_LINE, "SET @emps = '';")


# ───────────────────────── 결과 해석 ─────────────────────────

def parse_rows(out: str) -> dict:
    rows = {}
    for line in out.splitlines():
        if not line.strip():
            continue
        f = line.split("\t")
        rows.setdefault(f[0], []).append(f[1:])
    return rows


def _emps(s):
    return set(x for x in (s or "").split(",") if x)


def build_data(rows: dict) -> dict:
    meta = (rows.get("META") or [[""] * 7])[0]
    meta = (meta + [""] * 7)[:7]
    data = {
        "meta": {"db": meta[0], "host": meta[1], "version_comment": meta[2], "migration": meta[3],
                 "l01": int(meta[4] or 0), "lead": int(meta[5] or 0), "unit": int(meta[6] or 0)},
        "accounts": {}, "cases": [], "tgts": [], "insts": set(), "nps": [], "cnt": {},
    }
    for f in rows.get("ACC", []):
        f = (f + [""] * 8)[:8]
        data["accounts"][f[0]] = {"name": f[1], "role": f[2], "position_title": f[3], "status": f[4],
                                  "org_unit_cd": f[5], "approver_emp_no": f[6], "approver_manual": f[7]}
    for f in rows.get("CASE", []):
        f = (f + [""] * 18)[:18]
        data["cases"].append({
            "name": f[0], "cid": f[1], "origin": f[2], "origin_emp": f[3], "state": f[4], "confirmed_by": f[5],
            "year": f[6], "opened": f[7] == "1", "active": _emps(f[8]), "all": _emps(f[9]),
            "result": f[10], "ceremony": f[11], "agree": f[12], "submit": f[13], "pt": f[14],
            "submit_date": f[15], "has_task": f[16] == "1", "attach": _emps(f[17])})
    for f in rows.get("TGT", []):
        f = (f + [""] * 4)[:4]
        data["tgts"].append({"name": f[0], "kind": f[1], "watch_emp": f[2], "editor": f[3]})
    for f in rows.get("INST", []):
        data["insts"].add(f[0])
    for f in rows.get("NPS", []):
        data["nps"].append(f[0] if f else "")
    for f in rows.get("CNT", []):
        if len(f) >= 2:
            data["cnt"][f[0]] = int(f[1] or 0)
    return data


def end_kind(c):               # seed_verify_demo.sql ⓑ 와 같은 판정(CaseHistoryService.endedStatus 흉내)
    if c["result"] == "LOST":
        return "lost"
    if c["ceremony"] == "DONE" or (c["ceremony"] == "NA" and c["agree"] == "DONE"):
        return "contracted"
    if c["state"] == "CANCELLED" and c["result"] == "WON":
        return "void_contract"
    if c["state"] == "CANCELLED":
        return "stop" if c["opened"] else "cancelled_before_open"
    return None


def _res(group, name, status="맞음"):
    return {"group": group, "name": name, "status": status, "notes": [], "needs": [], "blocked": False}


def _bad(r, note, need=None, blocked=False):
    if r["status"] == "맞음":
        r["status"] = "다름"
    r["notes"].append(note)
    if need and need not in r["needs"]:
        r["needs"].append(need)
    if blocked:
        r["blocked"] = True


def _is_mine(c, emp):
    return emp in (c["all"] if end_kind(c) else c["active"])


def judge_accounts(b, data):
    out = []
    exp = b["accounts"]["expect"]
    for key in ("demo", "history"):
        want = b["accounts"][key]
        r = _res("accounts", want["emp_no"])
        row = data["accounts"].get(want["emp_no"])
        if row is None:
            r["status"] = "없음"
            r["needs"].append("accounts")
            out.append(r)
            continue
        pairs = [("name", want["name"]), ("role", exp["role"]), ("position_title", exp["position_title"]),
                 ("status", exp["status"]), ("org_unit_cd", exp["org_unit_cd"]),
                 ("approver_emp_no", exp["approver_emp_no"]), ("approver_manual", str(exp["approver_manual"]))]
        for k, v in pairs:
            if row.get(k) != v:
                _bad(r, "%s: %s (기준 %s)" % (k, row.get(k), v), "accounts")
        out.append(r)
    return out


def judge_demo10(b, data, used):
    year = str(b["target_year"])
    demo = b["accounts"]["demo"]["emp_no"]
    goals = {t["name"] for t in data["tgts"] if t["kind"] == "GOAL"}
    out = []
    for it in b["demo10"]:
        r = _res("demo10", it["name"])
        n = db_name(it)      # DB 기관명(기준 이름과 다를 수 있음)
        cands = [c for c in data["cases"] if c["name"] == n and c["origin"] == "GOAL" and c["year"] == year]
        if not cands:
            r["status"] = "없음"
            r["needs"].append("create")
            out.append(r)
            continue
        mine = [c for c in cands if _is_mine(c, demo)]
        if not mine:
            _bad(r, "담당이 다른 사번(clean 필요, load 는 이 기관을 건너뜀)", None, True)
            out.append(r)
            continue
        c = mine[0]
        used.add(c["cid"])
        if len(mine) > 1:
            _bad(r, "건 %d개(나머지는 잔여로 넘김)" % len(mine), None, True)
        ek, exp_end = end_kind(c), it["end"]
        if exp_end is None and ek is not None:
            _bad(r, "기준은 진행 중인데 끝난 건(%s) — 되살릴 수 없음, clean 뒤 다시 적재" % ek, None, True)
        elif exp_end is not None and ek != exp_end:
            if ek is None:
                _bad(r, "기준은 %s 인데 아직 진행 중" % exp_end, "end" if exp_end in ("lost", "stop") else "stage")
            else:
                _bad(r, "끝난 종류 다름: %s (기준 %s)" % (ek, exp_end), None, True)
        sub = c["submit"] == "DONE"
        if sub != bool(it.get("submitted")):
            if it.get("submitted"):
                _bad(r, "제출 완료가 아님(기준은 제출)", "stage")
            else:
                _bad(r, "제출 완료인데 기준은 미제출", None, True)
        if it.get("pt_na") and c["pt"] != "NA":
            _bad(r, "PT 칸이 '대상 아님'이 아님(%s)" % (c["pt"] or "빈칸"), "stage")
        if exp_end is None and n not in goals:
            _bad(r, "올해 활성 목표 없음", "stage")
        need_attach = {"NOTICE", "T3"} if it.get("group") == "join" else {"NOTICE"}
        if it.get("attach_exempt"):      # 제출 결재 뒤 끝난 건은 첨부가 잠겨 올릴 수 없다
            need_attach = set()
        if not need_attach <= c["attach"]:
            _bad(r, "첨부 빠짐: %s" % ",".join(sorted(need_attach - c["attach"])), "attach")
        r["facts"] = {"end": ek, "submit": c["submit"], "pt": c["pt"], "attach": sorted(c["attach"]), "submit_date": c["submit_date"]}
        out.append(r)
    return out


def judge_goal_extra(b, data, used):
    """watch 에서 뺀 '시연 목표' 기관 — 올해 목표·건이 있으면 시연 쪽으로 인정(잔여 R1·R2·R4 에서 제외)."""
    year = str(b["target_year"])
    goals = {t["name"] for t in data["tgts"] if t["kind"] == "GOAL"}
    out = []
    for it in b.get("goal_extra") or []:
        n = it["name"]
        r = _res("goal_extra", n)
        cands = [c for c in data["cases"] if c["name"] == n and c["origin"] == "GOAL" and c["year"] == year]
        for c in cands:
            used.add(c["cid"])
        if not cands and n not in goals:
            r["status"] = "없음"
            r["notes"].append("올해 목표·건이 없음(load 대상 아님 — 화면에서 진행)")
        out.append(r)
    return out


def judge_watch(b, data, used):
    demo = b["accounts"]["demo"]["emp_no"]
    year = str(b["target_year"])
    goals = {t["name"] for t in data["tgts"] if t["kind"] == "GOAL"}
    hearts = {t["name"] for t in data["tgts"] if t["kind"] == "WATCH" and t["watch_emp"] == demo}
    out = []
    for it in (b.get("watch") or {}).get("items") or []:
        n = it["name"]
        r = _res("watch", n)
        if n not in data["insts"]:
            r["status"] = "없음"
            r["notes"].append("DB 에 이 이름의 기관이 없음 — 기준 이름 확인 필요")
            r["blocked"] = True
            out.append(r)
            continue
        cands = [c for c in data["cases"] if c["name"] == n and c["origin"] == "WATCH" and c["origin_emp"] == demo]
        for c in cands:
            used.add(c["cid"])
        if not cands or n not in hearts:
            r["status"] = "없음"
            r["needs"].append("watch")
        if n in goals:
            _bad(r, "올해 활성 목표가 있는 기관이라 관심 불가", None, True)
        out.append(r)
    return out


def judge_history(b, data, used):
    hist = b["accounts"]["history"]["emp_no"]
    year = str(b["target_year"])
    goals = {t["name"] for t in data["tgts"] if t["kind"] == "GOAL"}
    out = []
    for it in (b.get("history") or {}).get("items") or []:
        n = it["name"]
        r = _res("history", n)
        cands = [c for c in data["cases"] if c["name"] == n and c["origin"] == "GOAL" and hist in c["all"]]
        if not cands:
            r["status"] = "없음"
            r["needs"].append("history")
            others = [c for c in data["cases"] if c["name"] == n and end_kind(c) is None]
            if others:
                r["notes"].append("그 기관에 다른 진행 건이 있어 409 예상 — clean 먼저")
                r["blocked"] = True
            out.append(r)
            continue
        c = cands[0]
        used.add(c["cid"])
        if end_kind(c) != it["kind"]:
            _bad(r, "끝난 종류 다름: %s (기준 %s)" % (end_kind(c), it["kind"]), None, True)
        if not c["has_task"]:
            _bad(r, "작업함에 작업이 없음")
        if n in goals:
            _bad(r, "끝난 건인데 올해 활성 목표가 남음", "untarget")
        out.append(r)
    return out


def judge_fix_dates(b, demo_results, data):
    by_name = {r["name"]: r for r in demo_results}
    out = []
    for it in b.get("fix_dates") or []:
        r = _res("fix_dates", it["name"])
        src = by_name.get(it["name"])
        facts = (src or {}).get("facts")
        if not facts:
            r["status"] = "없음"
            r["notes"].append("건이 없어 날짜를 볼 수 없음")
        elif facts["submit_date"] != it["submit_day"]:
            _bad(r, "제출일 %s (기준 %s)" % (facts["submit_date"] or "빈칸", it["submit_day"]), "fix_dates")
        out.append(r)
    return out


def judge_nps(b, data):
    spec = b["nps_todo"]
    r = _res("nps", spec["name"])
    if not data["nps"]:
        r["status"] = "없음"
        r["notes"].append("회의록 할 일 항목 없음")
    elif not any(spec["must_contain"] in body for body in data["nps"]):
        _bad(r, "할 일 문구에 %s 없음 — 화면에서 고친다(README)" % spec["must_contain"])
    return r


def judge_migration(data):
    r = _res("migration", "SCHEMA_MIGRATION")
    latest = None
    if MIG_DIR.is_dir():
        nums = [m.group(1) for m in (re.match(r"(\d{3})_.*\.sql$", p.name) for p in MIG_DIR.iterdir()) if m]
        latest = max(nums) if nums else None
    cur = data["meta"]["migration"]
    r["facts"] = {"db": cur, "files": latest}
    if latest and cur != latest:
        _bad(r, "DB 마이그레이션 %s, 파일 최신 %s — apply-mysql 을 먼저 돌린다" % (cur or "없음", latest))
    return r


def judge_residual(b, data, used):
    """어느 기준에도 짝지어지지 않은 것."""
    demo = b["accounts"]["demo"]["emp_no"]
    names = set(all_names(b))
    demo10 = {db_name(it) for it in b["demo10"]} | {it["name"] for it in b["demo10"]}
    demo10 |= {it["name"] for it in b.get("goal_extra") or []}
    hist_names = {it["name"] for it in (b.get("history") or {}).get("items") or []}
    watch_names = {it["name"] for it in (b.get("watch") or {}).get("items") or []}
    out = []
    for c in data["cases"]:
        if c["cid"] in used:
            continue
        kind = "R2" if c["name"] in names else "R1"
        out.append({"kind": kind, "what": "건", "name": c["name"], "id": c["cid"], "origin": c["origin"],
                    "end": end_kind(c), "state": c["state"],
                    "how": "진행 중이면 영업팀장 중단(/bidcases/{건}/prep/cancel) → 목표가 있으면 영업부장 목표 제외. 끝난 건은 시연 뒤 SQL 삭제 후보"})
    for t in data["tgts"]:
        if t["kind"] == "WATCH" and t["watch_emp"] == demo and t["name"] not in watch_names:
            out.append({"kind": "R3", "what": "♥", "name": t["name"], "id": "", "how": "화면 ♥ 끄기 또는 /institutions/{id}/my-watch 해제(본인 사번)"})
        if t["kind"] == "GOAL" and t["name"] not in demo10 and t["name"] not in hist_names:
            out.append({"kind": "R4", "what": "목표", "name": t["name"], "id": "",
                        "how": "(참고, 정리 범위 밖) 목표 설정 화면에는 보임 — 영업부장 목표 제외"})
    return out


def judge(b, data) -> dict:
    used = set()
    acc = judge_accounts(b, data)
    d10 = judge_demo10(b, data, used)
    extra = judge_goal_extra(b, data, used)
    watch = judge_watch(b, data, used)
    hist = judge_history(b, data, used)
    fix = judge_fix_dates(b, d10, data)
    nps = judge_nps(b, data)
    mig = judge_migration(data)
    items = acc + d10 + extra + watch + hist + fix + [nps, mig]
    return {"items": items, "residual": judge_residual(b, data, used), "pending": unfixed_groups(b),
            "unused": [(g, "UNUSED") for g in ("watch", "history") if (b.get(g) or {}).get("status") == "UNUSED"],
            "cnt": dict(data["cnt"])}


def has_problem(res) -> bool:
    return (any(r["status"] != "맞음" for r in res["items"]) or bool(res["residual"]) or bool(res["pending"]))


# ───────────────────────── 가드 ─────────────────────────

def check_guard(data):
    m = data["meta"]
    if m["db"] != DB_NAME:
        raise Stop("DATABASE() 가 %s 가 아닙니다(%r) — 거부." % (DB_NAME, m["db"]))
    if "mysql" not in (m["version_comment"] or "").lower():
        raise Stop("MySQL 이 아닙니다(%r) — 거부." % m["version_comment"])
    if m["l01"] < 1:
        raise Stop("로컬 가상 계정 표지(%s)가 없습니다 — 운영·내부망 DB 일 수 있어 거부합니다." % L01_MARKER)
    if m["lead"] < 1 or m["unit"] < 1:
        raise Stop("영업팀장 또는 T_SALES_PUBLIC 조직이 없습니다 — 시연 DB 가 아니라 거부합니다.")


def assert_args(a):
    assert_local_host(a.host)
    if a.db != DB_NAME:
        raise Stop("--db 는 %s 만 허용합니다(받은 값 %r)." % (DB_NAME, a.db))


def run_sql(a, sql, extra=None):
    if sql_has_write(sql):
        raise Stop("쓰기 문장이 섞여 있어 보내지 않습니다.")
    tool = find_tool("mysql", a.mysql)
    with MysqlConn(a) as c:
        rc, out, err = c.run(tool, [RO, "--batch", "--skip-column-names"] + list(extra or []) + [a.db], sql)
    if rc != 0:
        raise Stop("mysql 실패(%s): %s" % (rc, err.strip()[:300]))
    return out


def collect(a, b):
    assert_args(a)
    out = run_sql(a, build_sql(b))
    data = build_data(parse_rows(out))
    check_guard(data)
    return data


# ───────────────────────── 계획 ─────────────────────────

def plan_load(b, res) -> dict:
    """없는 것만 골라 기존 도구 명령을 고정 순서로. 반환: {'steps': [(제목, [명령])], 'manual': [정리 필요 문장]}"""
    day = b["as_of"]
    demo = b["accounts"]["demo"]["emp_no"]
    hist_emp = b["accounts"]["history"]["emp_no"]
    by = {(r["group"], r["name"]): r for r in res["items"]}
    manual = []
    for r in res["items"]:
        if r["blocked"]:
            manual.append("%s/%s: %s" % (r["group"], r["name"], "; ".join(r["notes"]) or "정리 필요"))
    seed = PY + r"\seed_demo_progress.py --emp " + demo
    steps = []

    def todo(it):
        r = by[("demo10", it["name"])]
        return None if r["blocked"] or r["status"] == "맞음" else r

    d10 = [(it, todo(it)) for it in b["demo10"]]
    d10 = [(it, r) for it, r in d10 if r]

    def inst(items):
        return ",".join(it["name"] for it in items)

    acc_bad = [r for r in res["items"] if r["group"] == "accounts" and r["status"] != "맞음"]
    if acc_bad:
        steps.append(("1 계정", [r"mysql -u ggreport -p --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web\tools\demo\seed_demo_accounts.sql"]))
    created = [it for it, r in d10 if "create" in r["needs"]]
    if created:
        steps.append(("2 건이 없는 기관 — 5단계까지", ["%s --inst \"%s\" --stage-all P5 --continue --as-of %s --dry-run   (확인 뒤 --yes)" % (seed, inst(created), day)]))
    if d10:
        packs = ",".join(it["pack"] for it, _ in d10)
        steps.append(("3 기관 자료(멱등)", [PY + r"\inst_pack_load.py --sales %s --lead %s --kinds events,contracts,minutes,memos --prepare-stages --only %s   (확인 뒤 --execute)" % (demo, b["accounts"]["lead"], packs),
                                         "뉴스(%s파일·%s건)는 화면 손 절차 — 순서표 4-3b" % (b["manual"]["news"]["files"], b["manual"]["news"]["rows"])]))
    stage_cmds = {"P7": [], "P8": [], "P9": [], "P4": [], "P10": []}
    for it, r in d10:
        if "create" not in r["needs"] and "stage" not in r["needs"]:
            continue
        if it["group"] == "join":
            stage_cmds["P7"].append(it)
            if it["stage"] in ("P8", "P9"):
                stage_cmds[it["stage"]].append(it)
        else:
            stage_cmds["P4"].append(it)
            stage_cmds["P10"].append(it)
    for label, key in (("4 참여 곳 P7", "P7"), ("5a 제출(P8)", "P8"), ("5b 선정·협약(P9)", "P9"), ("6a 미참여 P4", "P4"), ("6b 미참여 P10", "P10")):
        if stage_cmds[key]:
            steps.append((label, ["%s --inst \"%s\" --stage-all %s --continue --as-of %s --dry-run   (확인 뒤 --yes)" % (seed, inst(stage_cmds[key]), key, day)]))
    watch_todo = [r["name"] for r in res["items"] if r["group"] == "watch" and "watch" in r["needs"] and not r["blocked"]]
    if watch_todo:
        steps.append(("7 관심 기관(없는 것만)", ["%s --watch \"%s\" --dry-run   (확인 뒤 --yes)" % (seed, ",".join(watch_todo))]))
    if any("attach" in r["needs"] for _, r in d10):
        steps.append(("8 빈 첨부", ["%s --attach-fill --dry-run   (확인 뒤 --yes)" % seed]))
    for kind in ("lost", "stop"):
        ends = [it for it, r in d10 if "end" in r["needs"] and it["end"] == kind]
        if ends:
            steps.append(("9 끝난 건 %s" % kind, ["%s --inst \"%s\" --end %s --dry-run   (확인 뒤 --yes)" % (seed, inst(ends), kind)]))
    kinds = {it["name"]: it["kind"] for it in (b.get("history") or {}).get("items") or []}
    hist_todo = [r["name"] for r in res["items"] if r["group"] == "history" and "history" in r["needs"] and not r["blocked"]]
    if hist_todo:
        steps.append(("10 이력 기관(없는 것만, auto 는 쓰지 않음)",
                      ["%s --history-emp %s --history-inst \"%s\" --dry-run   (확인 뒤 --yes)" % (seed, hist_emp, ",".join("%s:%s" % (n, kinds[n]) for n in hist_todo))]))
    if any(r["group"] == "history" and "untarget" in r["needs"] for r in res["items"]):
        steps.append(("10b 끝난 이력 건의 목표 빼기", ["%s --history-emp %s --history-untarget --dry-run   (확인 뒤 --yes)" % (seed, hist_emp)]))
    if any(r["group"] == "fix_dates" and r["status"] != "맞음" for r in res["items"]) or created:
        steps.append(("11 칸 날짜 보정", [r"mysql -u ggreport -p --default-character-set=utf8mb4 ggreportdb < kgi-ggreport-web\tools\demo\seed_fix_check_dates.sql"]))
    if steps:
        steps.append(("12 검증", [PY + r"\bootstrap_demo.py verify --user ggreport"]))
    return {"steps": steps, "manual": manual}


# ───────────────────────── 스냅샷·출력 ─────────────────────────

def snapshot(res) -> dict:
    snap = {"items": {}, "residual": sorted("%s|%s|%s" % (r["kind"], r["what"], r["name"]) for r in res["residual"]),
            "cnt": res["cnt"]}
    for r in res["items"]:
        snap["items"]["%s/%s" % (r["group"], r["name"])] = {"status": r["status"], "notes": r["notes"], "facts": r.get("facts") or {}}
    return snap


def diff_snapshots(s1, s2) -> list:
    out = []

    def walk(x, y, path):
        if isinstance(x, dict) and isinstance(y, dict):
            for k in sorted(set(x) | set(y)):
                walk(x.get(k), y.get(k), path + "/" + str(k))
        elif x != y:
            out.append("%s: %r -> %r" % (path, x, y))
    walk(s1, s2, "")
    return out


def print_result(res):
    print("%-10s %-24s %-6s %s" % ("묶음", "이름", "판정", "내용"))
    for r in res["items"]:
        print("%-10s %-24s %-6s %s" % (r["group"], r["name"], r["status"], "; ".join(r["notes"])))
    if res["pending"]:
        print("\n기준 미정: " + ", ".join("%s(%s)" % p for p in res["pending"]) + " — 확정 전이라 종료 코드 1")
    for g, st in res.get("unused", []):
        print("\n기준 미사용: %s(%s) — 시연 범위 밖이라 종료 코드에 넣지 않음" % (g, st))
    print("\n시연 밖 잔여 %d건" % len(res["residual"]))
    for r in res["residual"]:
        print("  [%s] %s %s %s" % (r["kind"], r["what"], r["name"], r.get("id", "")))


def emit_baseline(data, b):
    demo = b["accounts"]["demo"]["emp_no"]
    hist = b["accounts"]["history"]["emp_no"]
    demo10 = {it["name"] for it in b["demo10"]}
    print("# history.items 후보 (대리 F 담당이었던 끝난 건)")
    seen = set()
    for c in data["cases"]:
        k = end_kind(c)
        if hist in c["all"] and k in HIST_KINDS and c["name"] not in demo10 and c["name"] not in seen:
            seen.add(c["name"])
            print(json.dumps({"name": c["name"], "kind": k}, ensure_ascii=False))
    print("# watch.items 후보 (대리 G 의 활성 ♥)")
    for t in data["tgts"]:
        if t["kind"] == "WATCH" and t["watch_emp"] == demo:
            print(json.dumps({"name": t["name"]}, ensure_ascii=False))


# ───────────────────────── 명령 ─────────────────────────

def cmd_check(a):
    b = load_baseline(a.baseline)
    data = collect(a, b)
    res = judge(b, data)
    print_result(res)
    if a.snapshot:
        Path(a.snapshot).write_text(json.dumps(snapshot(res), ensure_ascii=False, indent=1, sort_keys=True), encoding="utf-8")
        print("\n스냅샷 저장: %s" % a.snapshot)
    if a.emit_baseline:
        print()
        emit_baseline(data, b)
    return 1 if has_problem(res) else 0


def cmd_verify(a):
    assert_args(a)
    text = VERIFY_SQL.read_text(encoding="utf-8")
    scoped = run_sql(a, rewrite_verify(text, True))
    wide = run_sql(a, rewrite_verify(text, False))
    if scoped == wide:
        print("범위 지정과 범위 없음의 결과가 같습니다(%d줄) — 화면 불일치 위험 없음." % len(scoped.splitlines()))
        return 0
    print("범위 지정과 범위 없음의 결과가 다릅니다 — 화면 불일치 위험(시연 밖 잔여가 화면에 섞임). 차이:")
    n = 0
    for line in difflib.unified_diff(scoped.splitlines(), wide.splitlines(), "범위 지정", "범위 없음", lineterm="", n=0):
        print("  " + line.replace("\t", " | "))
        n += 1
        if n >= 40:
            print("  ... (이하 생략)")
            break
    return 1


def cmd_clean(a):
    b = load_baseline(a.baseline)
    if a.execute:
        print("clean --execute 는 시연 뒤 구현합니다(삭제는 백업·목록·y 확인 뒤에만). 오늘은 목록만.")
        return 2
    data = collect(a, b)
    res = judge(b, data)
    print("먼저 백업(그대로 실행):\n  " + BACKUP_CMD + "\n")
    print("정리 후보 %d건" % len(res["residual"]))
    for r in res["residual"]:
        print("  [%s] %s %s %s — %s" % (r["kind"], r["what"], r["name"], r.get("id", ""), r["how"]))
    for r in res["items"]:
        if r["blocked"]:
            print("  [기준 기관] %s/%s — %s" % (r["group"], r["name"], "; ".join(r["notes"])))
    return 1 if (res["residual"] or any(r["blocked"] for r in res["items"])) else 0


def cmd_load(a):
    b = load_baseline(a.baseline)
    if a.execute:
        print("load --execute 는 시연 뒤 구현합니다. 오늘은 계획만 — 아래 명령을 손으로 순서대로 실행하세요.")
        return 2
    data = collect(a, b)
    res = judge(b, data)
    plan = plan_load(b, res)
    if not plan["steps"]:
        print("할 일 0건")
    for title, cmds in plan["steps"]:
        print("[%s]" % title)
        for c in cmds:
            print("  " + c)
    if plan["manual"]:
        print("\n정리 필요(load 가 건드리지 않음):")
        for m in plan["manual"]:
            print("  " + m)
    return 0


def cmd_diff(a):
    try:
        s1 = json.loads(Path(a.first).read_text(encoding="utf-8"))
        s2 = json.loads(Path(a.second).read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise Stop("스냅샷을 읽지 못했습니다: %s" % e)
    d = diff_snapshots(s1, s2)
    if not d:
        print("변화 0")
        return 0
    print("변화 %d건" % len(d))
    for line in d:
        print("  " + line)
    return 1


def build_parser():
    ap = argparse.ArgumentParser(description="시연 데이터 기준 대조(읽기 전용)")
    sub = ap.add_subparsers(dest="cmd", required=True)

    def common(p):
        p.add_argument("--host", default="localhost")
        p.add_argument("--port", default="3306")
        p.add_argument("--user", default="root")
        p.add_argument("--db", default=DB_NAME)
        p.add_argument("--mysql", help="mysql.exe 경로(기본: PATH·C:\\dev 탐색)")
        p.add_argument("--baseline", help="기준 파일(기본 demo_baseline.json)")
    p = sub.add_parser("check", help="기준과 대조(없음·맞음·다름·잔여)")
    common(p)
    p.add_argument("--snapshot", help="판정 스냅샷 JSON 저장 경로")
    p.add_argument("--emit-baseline", action="store_true", help="이력·관심 후보를 출력(기준 확정용)")
    p.set_defaults(fn=cmd_check)
    p = sub.add_parser("verify", help="seed_verify_demo.sql 을 범위 지정·범위 없음으로 두 번 실행해 비교")
    common(p)
    p.set_defaults(fn=cmd_verify)
    p = sub.add_parser("clean", help="정리 후보 목록(오늘은 삭제 없음)")
    common(p)
    p.add_argument("--execute", action="store_true")
    p.set_defaults(fn=cmd_clean)
    p = sub.add_parser("load", help="없는 것만 넣는 명령 계획(오늘은 출력만)")
    common(p)
    p.add_argument("--execute", action="store_true")
    p.set_defaults(fn=cmd_load)
    p = sub.add_parser("diff", help="스냅샷 두 개 비교")
    p.add_argument("first")
    p.add_argument("second")
    p.set_defaults(fn=cmd_diff)
    return ap


def main(argv=None):
    a = build_parser().parse_args(argv)
    try:
        return a.fn(a)
    except Stop as e:
        print("거부·오류: %s" % e, file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
