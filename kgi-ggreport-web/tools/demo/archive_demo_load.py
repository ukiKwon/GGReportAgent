#!/usr/bin/env python3
"""'기관 아카이브 검색' 시연 데이터(메모 80건·이사회 회의록 4회기)를 서버 API 로 적재·삭제하는 도구. 표준 라이브러리만(python 3.8+).

명령(기본은 읽기만 하는 계획 출력):
  load     계획 출력(읽기 GET 만). --apply --backup-done 을 주면 실제로 적재한다. --dry-run 은 --apply 가 있어도 쓰지 않는다.
  answers  적재 뒤 기관 ID 를 예시 답 틀(archive_demo_answers.template.json)의 <기관이름> 자리에 채워 demo 파일로 쓴다.
  backup   적재 전 DB 백업(mysqldump, localhost 만).
  purge    적재 때 남긴 기록(.archive_demo_loaded.json)에 있는 메모·승인안 세트·회의록만 지운다(번호 없는 SQL, 먼저 개수만 출력,
           --yes 없으면 삭제하지 않음). 기록이 없으면 아무것도 지우지 않는다. 자료 본문에는 어떤 표시도 붙지 않으므로 본문으로는 가리지 않는다.
           --purge-legacy-marker: 옛 판('[시연 가상]' 접두)으로 적재한 것만 표시값으로 지우는 1회용 옵션(역시 개수 먼저, --yes 필요).
  --selftest  데이터 JSON(형식·표시 문구 금지·500자 이하·작성 역할 영업/팀장만·예시 답 인용)과 순수 함수를 검사한다(서버·DB 불필요).

적재는 정상 업무 API 만 쓴다(DB 직접 INSERT 없음): 메모 POST .../prep/stages/{단계}/sheets/{세트}/memos,
회의록 POST /board-materials/{자료}/minutes/preview → /minutes. 기록 시각은 서버가 적는 실제 입력 시각 그대로다.
서버·DB 는 localhost 만 허용한다(원격·운영 거부). 사번 X-Emp-No 자기신고 — 비밀번호·토큰은 이 도구가 다루지 않는다(DB 비밀번호는 mysql 임시 옵션 파일로만).
"""
from __future__ import annotations

import argparse
import datetime
import getpass
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import uuid
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, build_opener, ProxyHandler

# PYTHONSAFEPATH/-P 설정이면 스크립트 폴더가 sys.path 에 없어 형제 모듈 import 가 실패한다 — 먼저 넣는다.
_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

from compare_task_board import NoRedirect, validate_base  # noqa: E402

HERE = Path(__file__).resolve().parent
WEB = HERE.parents[1]            # kgi-ggreport-web
REPO = HERE.parents[2]           # 저장소 루트
DATA_FILE = HERE / "archive_demo_data.json"
ANSWERS_TEMPLATE = HERE / "archive_demo_answers.template.json"
ANSWERS_NAME = "archive-demo-answers.demo.json"
ANSWERS_OUT = WEB / "src" / "main" / "resources" / ANSWERS_NAME
ANSWERS_TARGET = WEB / "target" / "classes" / ANSWERS_NAME

DATASET = "archive_demo_v2"
LEDGER_FILE = HERE / ".archive_demo_loaded.json"   # 적재 기록(루트 .gitignore 대상) — purge 는 이 기록과 대조해서만 지운다
LEGACY_MARKER = "[시연 가상]"                       # 옛 판 적재분 정리(--purge-legacy-marker)에만 쓴다. 새 자료에는 쓰지 않는다
FORBIDDEN_WORDS = ("시연", "(가상)", "가상 일자")    # 자료 본문·제목·세트 이름에 쓰지 않는 표시 문구
LOCAL_HOSTS = {"localhost", "127.0.0.1", "::1"}
MEMO_STEPS = ("FIN_COMMITTEE", "BIZ_COMMITTEE", "RATE_PRE")
STEP_LABEL = {"FIN_COMMITTEE": "금리승인", "BIZ_COMMITTEE": "출연금심의", "RATE_PRE": "제시 금리 승인"}
CHECK_STATES = {"IN_PROGRESS", "APPROVAL_PENDING", "WRITABLE", "WRITING"}   # PrepBoardService.CHECK_STATES
ROLES = ("영업", "팀장")
SPEAKER_NO = {"의장": 1, "간사": 2, "이사 갑": 3, "이사 을": 4, "이사 병": 5}
EXPECT_MEMOS = {"A": 12, "B": 10, "C": 9, "D": 6, "E": 10, "F": 9, "G": 9, "H": 6, "I": 5, "J": 4}
MAX_MEMO = 500
MAX_ITEM = 1000
NUM_RX = re.compile(r"\d[\d,]*(?:\.\d+)?")
# 서버 ArchiveText.DATE_LIKE 와 같은 기준 — 날짜 모양(yyyy-MM-dd·MM-dd)은 한 덩어리로 다룬다(날짜 속 30 이 '30억' 근거가 되지 않게)
DATE_RX = re.compile(r"(?<![\d.\-])(?:\d{4}-)?\d{2}-\d{2}(?![\d\-])")
DEFAULT_SALES = "1655734"     # 대리 Z
DEFAULT_LEAD = "5640327"      # 팀장 C


class Stop(RuntimeError):
    pass


def _utf8() -> None:
    for s in (sys.stdout, sys.stderr):
        try:
            s.reconfigure(encoding="utf-8")
        except Exception:
            pass


# ───────────────────────── 데이터 검사(서버·DB 없이) ─────────────────────────

def load_json(path: Path):
    return json.loads(path.read_text(encoding="utf-8"))


def _cp(s: str) -> int:
    return len(s)   # python 문자열 길이 = 코드포인트 수(서버도 코드포인트로 센다)


def forbidden_hits(s: str) -> list:
    """본문에 들어 있는 금지 표시 문구 목록(없으면 빈 목록)."""
    return [w for w in FORBIDDEN_WORDS if w in (s or "")]


def record_texts(data: dict, code: str):
    """그 기관의 (kind, 본문) 목록 — 예시 답의 인용 찾기와 같은 범위(메모 본문·회의록 발언·요약 항목)."""
    out = []
    for m in data["memos"]:
        if m["inst"] == code:
            out.append(("MEMO", m["text"]))
    for mn in data["minutes"]:
        if mn["inst"] == code:
            for _sp, t in mn["items"]:
                out.append(("MINUTES", t))
            for _k, t in mn["summary"]:
                out.append(("MINUTES", t))
    return out


def numbers_of(s: str) -> list:
    """서버 ArchiveText.numbers 와 같은 기준의 숫자 항목 — 날짜 모양은 'D'+날짜 한 항목, 나머지는 쉼표를 뺀 숫자."""
    out = ["D" + d for d in DATE_RX.findall(s)]
    rest = DATE_RX.sub(" ", s)
    out += [n.replace(",", "") for n in NUM_RX.findall(rest)]
    return out


def validate_data(data: dict, today: str = None) -> list:
    """오류 문자열 목록(빈 목록 = 통과)."""
    errs = []
    today = today or datetime.date.today().isoformat()
    if data.get("version") != 1:
        errs.append("version 은 1 이어야 한다")
    if data.get("dataset") != DATASET:
        errs.append("dataset 이 '%s' 가 아니다" % DATASET)
    if "marker" in data:
        errs.append("marker 키는 쓰지 않는다(자료에 표시를 붙이지 않는다)")
    insts = {i["code"]: i for i in data.get("institutions", [])}
    if sorted(insts) != sorted(EXPECT_MEMOS):
        errs.append("기관 코드는 A~J 10개여야 한다: %s" % sorted(insts))
    names = [i.get("name") for i in insts.values() if i.get("name")]
    if len(names) != len(set(names)):
        errs.append("기관 이름이 겹친다")
    # 세트 이름
    sn = data.get("set_names", {})
    for step in MEMO_STEPS:
        v = sn.get(step)
        if not v or _cp(v) > 30:
            errs.append("set_names[%s] 는 1~30자여야 한다" % step)
        elif forbidden_hits(v) or v.startswith(LEGACY_MARKER):
            errs.append("set_names[%s]: 표시 문구 금지 %s" % (step, forbidden_hits(v)))
    # 메모
    memos = data.get("memos", [])
    if len(memos) != 80:
        errs.append("메모는 80건이어야 한다(지금 %d)" % len(memos))
    by_inst = {}
    for m in memos:
        where = "메모 %s-%s" % (m.get("inst"), m.get("order"))
        if m.get("inst") not in insts:
            errs.append(where + ": 모르는 기관 코드")
            continue
        by_inst.setdefault(m["inst"], []).append(m)
        t = m.get("text", "")
        if forbidden_hits(t):
            errs.append(where + ": 표시 문구 금지 %s" % forbidden_hits(t))
        if not (0 < _cp(t) <= MAX_MEMO):
            errs.append(where + ": 본문은 1~%d자(지금 %d자)" % (MAX_MEMO, _cp(t)))
        if m.get("role") not in ROLES:
            errs.append(where + ": 작성 역할은 영업·팀장만(지금 %r)" % m.get("role"))
        if m.get("step") not in MEMO_STEPS:
            errs.append(where + ": 단계는 %s 중 하나" % (MEMO_STEPS,))
        if "\r" in t or "\n" in t:
            errs.append(where + ": 줄바꿈이 들어 있다")
    for code, want in EXPECT_MEMOS.items():
        rows = by_inst.get(code, [])
        if len(rows) != want:
            errs.append("기관 %s 메모는 %d건이어야 한다(지금 %d)" % (code, want, len(rows)))
        orders = [r["order"] for r in rows]
        if orders != list(range(1, len(rows) + 1)):
            errs.append("기관 %s 메모 순서가 1부터 빠짐없이 이어지지 않는다" % code)
        seen_steps = []
        for r in rows:
            if not seen_steps or seen_steps[-1] != r["step"]:
                if r["step"] in seen_steps:
                    errs.append("기관 %s: 단계 %s 메모가 끊겨서 두 번 나온다" % (code, r["step"]))
                seen_steps.append(r["step"])
    # 승인안 칸 채우기
    memo_at = {(m["inst"], m["order"]): m for m in memos}
    for f in data.get("sheet_fill", []):
        where = "sheet_fill %s %s" % (f.get("inst"), f.get("step"))
        m = memo_at.get((f.get("inst"), f.get("from_order")))
        if not m:
            errs.append(where + ": from_order 메모가 없다")
            continue
        if m["step"] != f["step"]:
            errs.append(where + ": from_order 메모의 단계가 다르다")
        if ("add_rate" in f) == ("amount" in f):
            errs.append(where + ": add_rate 와 amount 중 하나만")
            continue
        if "add_rate" in f:
            if f["step"] == "BIZ_COMMITTEE":
                errs.append(where + ": 출연금 단계에 add_rate")
            if not re.search(r"(?<![\d.])%s(?![\d])" % re.escape(f["add_rate"]), m["text"]):
                errs.append(where + ": 메모 본문에 금리 %s 가 없다" % f["add_rate"])
        else:
            if f["step"] != "BIZ_COMMITTEE":
                errs.append(where + ": 금리 단계에 amount")
            if not re.search(r"(?<![\d.])%s억" % re.escape(f["amount"]), m["text"]):
                errs.append(where + ": 메모 본문에 %s억 이 없다" % f["amount"])
    keys = [(f["inst"], f["step"]) for f in data.get("sheet_fill", [])]
    if len(keys) != len(set(keys)):
        errs.append("sheet_fill 에 같은 (기관, 단계)가 두 번 있다")
    # 회의록
    mins = data.get("minutes", [])
    if [m.get("id") for m in mins] != ["M1", "M2", "M3", "M4"]:
        errs.append("회의록은 M1~M4 4회기여야 한다")
    for mn in mins:
        where = "회의록 %s" % mn.get("id")
        if mn.get("inst") not in insts:
            errs.append(where + ": 모르는 기관 코드")
        title = mn.get("title", "")
        if not (0 < _cp(title) <= 100):
            errs.append(where + ": 제목은 1~100자")
        if forbidden_hits(title):
            errs.append(where + ": 제목에 표시 문구 금지 %s" % forbidden_hits(title))
        d = mn.get("meeting_date", "")
        try:
            dd = datetime.date.fromisoformat(d)
            if d > today or dd < datetime.date(2000, 1, 1):
                errs.append(where + ": 회의일은 2000-01-01~오늘(서버 규칙) — %s" % d)
        except ValueError:
            errs.append(where + ": 회의일 형식(yyyy-MM-dd)")
        items = mn.get("items", [])
        if len(items) != 20:
            errs.append(where + ": 발언은 20줄이어야 한다(지금 %d)" % len(items))
        for n, it in enumerate(items, 1):
            if len(it) != 2 or it[0] not in SPEAKER_NO:
                errs.append("%s 순번 %d: 화자는 %s 만" % (where, n, "·".join(SPEAKER_NO)))
                continue
            t = it[1]
            if not (0 < _cp(t) <= MAX_MEMO):
                errs.append("%s 순번 %d: 길이(1~%d자) 위반" % (where, n, MAX_MEMO))
            if forbidden_hits(t):
                errs.append("%s 순번 %d: 표시 문구 금지 %s" % (where, n, forbidden_hits(t)))
            if "\n" in t or "\r" in t or re.search(r"/\s*\d{1,3}:[0-5]\d\s*$", t):
                errs.append("%s 순번 %d: 줄바꿈이거나 머리줄처럼 읽히는 끝맺음" % (where, n))
        summ = mn.get("summary", [])
        if not summ:
            errs.append(where + ": 요약 항목이 없다")
        for n, (kind, t) in enumerate(summ, 1):
            if kind not in ("TOPIC", "TODO"):
                errs.append("%s 요약 %d: 종류는 TOPIC·TODO" % (where, n))
            if not (0 < _cp(t) <= MAX_ITEM):
                errs.append("%s 요약 %d: 길이(1~%d자)" % (where, n, MAX_ITEM))
            if forbidden_hits(t):
                errs.append("%s 요약 %d: 표시 문구 금지 %s" % (where, n, forbidden_hits(t)))
    return errs


def validate_answers(ans: dict, data: dict, filled: bool = False) -> list:
    """예시 답 틀(<기관이름> 자리 포함, filled=False)·채운 파일(filled=True) 검사. 서버 ArchiveDemoAnswers 의 형식 규칙 + 데이터 속 인용 존재·숫자."""
    errs = []
    if ans.get("version") != 1:
        errs.append("answers.version 은 1")
    items = ans.get("items")
    if not isinstance(items, list) or len(items) > 20:
        errs.append("answers.items 는 20개 이하 목록")
        return errs
    name_to_code = {i["name"]: i["code"] for i in data["institutions"] if i.get("name")}
    ids = set()
    for it in items:
        pid = it.get("preset_id", "")
        w = "답 %s" % pid
        if not re.fullmatch(r"Q[0-9]{1,2}", pid):
            errs.append(w + ": preset_id 형식(Q+숫자 1~2자리)")
        if pid in ids:
            errs.append(w + ": preset_id 중복")
        ids.add(pid)
        if not it.get("question"):
            errs.append(w + ": question 없음")
        elif forbidden_hits(it["question"]):
            errs.append(w + ": question 에 표시 문구 금지 %s" % forbidden_hits(it["question"]))
        sents = it.get("sentences", [])
        if not 1 <= len(sents) <= 5:
            errs.append(w + ": 문장은 1~5개")
        for si, s in enumerate(sents, 1):
            ww = "%s 문장%d" % (w, si)
            text = s.get("text", "")
            if not text or _cp(text) > 300:
                errs.append(ww + ": 본문 1~300자")
            if forbidden_hits(text):
                errs.append(ww + ": 본문에 표시 문구 금지 %s" % forbidden_hits(text))
            cites = s.get("cites", [])
            if not 1 <= len(cites) <= 3:
                errs.append(ww + ": 인용은 1~3개")
            union_nums = set()
            for c in cites:
                if c.get("kind") not in ("MEMO", "MINUTES"):
                    errs.append(ww + ": kind 는 MEMO·MINUTES")
                cont = c.get("contains", "")
                if not 8 <= _cp(cont) <= 100:
                    errs.append(ww + ": contains 는 8~100자")
                if forbidden_hits(cont):
                    errs.append(ww + ": contains 에 표시 문구 금지 %s" % forbidden_hits(cont))
                iid = c.get("institution_id")
                code = None
                if iid is not None:
                    m = re.fullmatch(r"<([^<>]+)>", iid)
                    if m:
                        if filled:
                            errs.append(ww + ": <…> 자리가 남아 있다")
                        code = name_to_code.get(m.group(1))
                        if code is None:
                            errs.append(ww + ": <%s> 는 데이터의 기관 이름이 아니다" % m.group(1))
                    elif not re.fullmatch(r"[A-Za-z0-9_-]{1,64}", iid):
                        errs.append(ww + ": institution_id 형식")
                if code:   # 이 기관 기록에서 contains 를 가진 첫 기록(같은 kind)을 찾는다
                    hit = next((t for k, t in record_texts(data, code) if k == c.get("kind") and cont in t), None)
                    if hit is None:
                        errs.append("%s: 인용 문구를 그 기관 %s 기록에서 못 찾는다: %s" % (ww, c.get("kind"), cont))
                    else:
                        union_nums |= set(numbers_of(hit))
            # 서버 grounded 와 같은 기준의 검사: 문장 속 숫자(날짜는 한 덩어리)는 인용한 기록 본문의 숫자 집합 안에 그대로 있어야 한다
            bad = [n for n in numbers_of(text) if n not in union_nums]
            if bad and union_nums:
                errs.append("%s: 문장의 숫자 %s 가 인용 기록 본문에 없다" % (ww, bad))
    return errs


def selftest() -> int:
    data = load_json(DATA_FILE)
    tpl = load_json(ANSWERS_TEMPLATE)
    errs = validate_data(data) + validate_answers(tpl, data)
    # 순수 함수 몇 개도 같이 돈다
    for fn in (_check_transcript, _check_localhost, _check_fill_answers, _check_purge_sql):
        try:
            fn(data, tpl)
        except AssertionError as e:
            errs.append("%s: %s" % (fn.__name__, e))
    if errs:
        print("selftest 실패 %d건:" % len(errs))
        for e in errs:
            print("  - " + e)
        return 1
    n_min = sum(len(m["items"]) for m in data["minutes"])
    print("selftest 통과: 메모 %d건, 회의록 %d회기(발언 %d줄), 승인안 칸 %d, 예시 답 %d개"
          % (len(data["memos"]), len(data["minutes"]), n_min, len(data["sheet_fill"]), len(tpl["items"])))
    return 0


# ───────────────────────── 순수 함수(시험 대상) ─────────────────────────

def assert_local_host(host: str) -> None:
    if (host or "").strip().lower() not in LOCAL_HOSTS:
        raise Stop("이 도구는 localhost 의 서버·DB 에만 실행합니다(받은 호스트: %r). 원격·운영은 거부합니다." % host)


def fmt_time(sec: int) -> str:
    return "%02d:%02d" % (sec // 60, sec % 60)


def build_transcript(items) -> str:
    """원문(클로바 노트 텍스트) — '참석자 N / MM:SS' 머리줄 + 본문 한 줄, 발언 사이는 빈 줄. 본문은 그대로."""
    parts = []
    for i, (sp, text) in enumerate(items):
        parts.append("참석자 %d / %s\n%s" % (SPEAKER_NO[sp], fmt_time(30 * i), text))
    return "\n\n".join(parts) + "\n"


def build_summary(summary) -> str:
    """맞춤 요약 — '주요 주제'·'다음 할 일' 소제목 아래 '- ' 항목."""
    topics = [t for k, t in summary if k == "TOPIC"]
    todos = [t for k, t in summary if k == "TODO"]
    out = []
    if topics:
        out.append("주요 주제\n" + "\n".join("- " + t for t in topics))
    if todos:
        out.append("다음 할 일\n" + "\n".join("- " + t for t in todos))
    return "\n\n".join(out) + "\n"


def fill_answers(tpl: dict, id_by_name: dict):
    """<기관이름> → 기관 ID. 못 찾는 기관은 institution_id 키를 지운다(기관을 가리지 않는 답). (새 객체, 못 찾은 이름 집합)."""
    obj = json.loads(json.dumps(tpl))
    missing = set()
    for it in obj["items"]:
        for s in it["sentences"]:
            for c in s["cites"]:
                m = re.fullmatch(r"<([^<>]+)>", c.get("institution_id") or "")
                if not m:
                    continue
                iid = id_by_name.get(m.group(1))
                if iid:
                    c["institution_id"] = iid
                else:
                    missing.add(m.group(1))
                    del c["institution_id"]
    return obj, missing


# ── 적재 기록(ledger) — 자료 본문에는 표시를 붙이지 않으므로, 우리가 만든 것은 번호로만 안다 ──

ID_RX = re.compile(r"[A-Za-z0-9_-]{1,64}")


def _is_id(v) -> bool:
    return isinstance(v, str) and ID_RX.fullmatch(v) is not None


def _is_num(v) -> bool:
    return isinstance(v, int) and not isinstance(v, bool) and 0 < v < 2 ** 31


def empty_ledger() -> dict:
    return {"version": 1, "sets": [], "memos": [], "minutes": []}


def parse_ledger(obj) -> dict:
    """기록 JSON 을 엄격히 검사한다. 모양이 조금이라도 다르면 Stop — SQL 에 넣을 값이므로 형식이 맞는 것만 통과."""
    if not isinstance(obj, dict) or obj.get("version") != 1:
        raise Stop("적재 기록의 형식이 맞지 않습니다(version) — 아무것도 지우지 않습니다.")
    for k in ("sets", "memos", "minutes"):
        if not isinstance(obj.get(k), list):
            raise Stop("적재 기록의 '%s' 가 목록이 아닙니다 — 아무것도 지우지 않습니다." % k)
    for s in obj["sets"]:
        if not (isinstance(s, dict) and _is_id(s.get("bid")) and _is_id(s.get("step")) and _is_num(s.get("set_no"))
                and isinstance(s.get("name"), str) and 0 < len(s["name"]) <= 30):
            raise Stop("적재 기록의 세트 항목이 맞지 않습니다: %r" % (s,))
    for m in obj["memos"]:
        if not (isinstance(m, dict) and _is_id(m.get("bid")) and _is_id(m.get("step")) and _is_num(m.get("set_no"))
                and (m.get("memo_no") is None or _is_num(m.get("memo_no")))
                and isinstance(m.get("text"), str) and 0 < len(m["text"]) <= MAX_MEMO and "\x00" not in m["text"]):
            raise Stop("적재 기록의 메모 항목이 맞지 않습니다: %r" % (m,))
    for n in obj["minutes"]:
        if not (isinstance(n, dict) and _is_num(n.get("id")) and isinstance(n.get("title"), str)
                and 0 < len(n["title"]) <= 100 and "\x00" not in n["title"]):
            raise Stop("적재 기록의 회의록 항목이 맞지 않습니다: %r" % (n,))
    return obj


def ledger_is_empty(ledger: dict) -> bool:
    return not (ledger["sets"] or ledger["memos"] or ledger["minutes"])


class Ledger:
    """적재 기록 — 이 도구가 서버 API 로 실제로 만든 세트·메모·회의록의 번호. 항목을 더할 때마다 바로 저장한다."""

    def __init__(self, path: Path):
        self.path = Path(path).resolve()
        self.data = parse_ledger(json.loads(self.path.read_text(encoding="utf-8"))) if self.path.exists() else empty_ledger()

    def save(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(self.data, ensure_ascii=False, indent=1), encoding="utf-8")
        tmp.replace(self.path)

    def add_set(self, bid, step, set_no, name):
        e = {"bid": bid, "step": step, "set_no": set_no, "name": name}
        if e not in self.data["sets"]:
            self.data["sets"].append(e)
            self.save()

    def add_memo(self, bid, step, set_no, memo_no, text):
        e = {"bid": bid, "step": step, "set_no": set_no, "memo_no": memo_no if _is_num(memo_no) else None, "text": text}
        if e not in self.data["memos"]:
            self.data["memos"].append(e)
            self.save()

    def add_minutes(self, minutes_id, title):
        e = {"id": minutes_id, "title": title}
        if _is_num(minutes_id) and e not in self.data["minutes"]:
            self.data["minutes"].append(e)
            self.save()


def sql_str(s: str) -> str:
    return "'" + s.replace("\\", "\\\\").replace("'", "''") + "'"


BIN = " COLLATE utf8mb4_bin"


def _key_eq(l: str, m: str) -> str:
    """(기관 건, 단계, 세트 번호) 일치 — 기록 쪽 문자열 칸에만 bin 정렬을 지정해 정렬 규칙 충돌을 피한다."""
    return "%s.BID_CASE_ID%s=%s.BID_CASE_ID AND %s.STEP_CD%s=%s.STEP_CD AND %s.SET_NO=%s.SET_NO" % (l, BIN, m, l, BIN, m, l, m)


def _memo_eq(l: str, m: str) -> str:
    return (_key_eq(l, m) + " AND (%s.MEMO_NO IS NULL OR %s.MEMO_NO=%s.MEMO_NO) AND %s.MEMO_TEXT%s=%s.MEMO_TEXT" % (l, l, m, l, BIN, m))


def ledger_prelude(ledger: dict) -> str:
    """기록 → 임시 표. 기록이 비면 Stop(아무것도 지우지 않는다)."""
    ledger = parse_ledger(ledger)
    if ledger_is_empty(ledger):
        raise Stop("적재 기록이 비어 있어 지울 대상이 없습니다 — 아무것도 지우지 않습니다.")
    out = ["SET NAMES utf8mb4;\n"]
    out.append("CREATE TEMPORARY TABLE TMP_LEDGER_SET (BID_CASE_ID VARCHAR(64) NOT NULL, STEP_CD VARCHAR(20) NOT NULL, "
               "SET_NO INT NOT NULL, SET_NAME VARCHAR(30) NOT NULL) DEFAULT CHARSET=utf8mb4;\n")
    out.append("CREATE TEMPORARY TABLE TMP_LEDGER_MEMO (BID_CASE_ID VARCHAR(64) NOT NULL, STEP_CD VARCHAR(20) NOT NULL, "
               "SET_NO INT NOT NULL, MEMO_NO INT NULL, MEMO_TEXT VARCHAR(500) NOT NULL) DEFAULT CHARSET=utf8mb4;\n")
    out.append("CREATE TEMPORARY TABLE TMP_LEDGER_MIN (MINUTES_ID BIGINT NOT NULL, TITLE VARCHAR(100) NOT NULL) DEFAULT CHARSET=utf8mb4;\n")
    if ledger["sets"]:
        out.append("INSERT INTO TMP_LEDGER_SET VALUES " + ",".join(
            "(%s,%s,%d,%s)" % (sql_str(s["bid"]), sql_str(s["step"]), s["set_no"], sql_str(s["name"])) for s in ledger["sets"]) + ";\n")
    if ledger["memos"]:
        out.append("INSERT INTO TMP_LEDGER_MEMO VALUES " + ",".join(
            "(%s,%s,%d,%s,%s)" % (sql_str(m["bid"]), sql_str(m["step"]), m["set_no"],
                                  "NULL" if m["memo_no"] is None else str(m["memo_no"]), sql_str(m["text"])) for m in ledger["memos"]) + ";\n")
    if ledger["minutes"]:
        out.append("INSERT INTO TMP_LEDGER_MIN VALUES " + ",".join(
            "(%d,%s)" % (n["id"], sql_str(n["title"])) for n in ledger["minutes"]) + ";\n")
    # 삭제할 세트 = 기록한 세트 중 이름이 그대로이고, 기록에 없는 메모가 하나도 들어 있지 않은 세트
    out.append(
        "CREATE TEMPORARY TABLE TMP_DEMO_SET AS SELECT s.BID_CASE_ID, s.STEP_CD, s.SET_NO FROM TMP_LEDGER_SET s "
        "WHERE EXISTS (SELECT 1 FROM BID_PREP_CMT_SET x WHERE " + _key_eq("s", "x") + " AND s.SET_NAME" + BIN + "=x.SET_NAME) "
        "AND NOT EXISTS (SELECT 1 FROM BID_PREP_CMT_MEMO m WHERE " + _key_eq("s", "m") +
        " AND NOT EXISTS (SELECT 1 FROM TMP_LEDGER_MEMO l WHERE " + _memo_eq("l", "m") + "));\n")
    out.append("CREATE TEMPORARY TABLE TMP_DEMO_MIN AS SELECT b.MINUTES_ID FROM BOARD_MINUTES b "
               "JOIN TMP_LEDGER_MIN l ON l.MINUTES_ID=b.MINUTES_ID AND l.TITLE" + BIN + "=b.TITLE;\n")
    return "".join(out)


def purge_counts_sql(ledger: dict) -> str:
    j_set = "JOIN TMP_DEMO_SET t ON " + _key_eq("t", "r")
    return ledger_prelude(ledger) + (
        "SELECT '삭제 대상 메모(기록과 번호·본문이 같은 것)', COUNT(*) FROM BID_PREP_CMT_MEMO m JOIN TMP_LEDGER_MEMO l ON " + _memo_eq("l", "m") + ";\n"
        "SELECT '기록에는 있으나 DB 에서 못 찾은 메모(이미 지워졌거나 번호가 다름)', COUNT(*) FROM TMP_LEDGER_MEMO l WHERE NOT EXISTS "
        "(SELECT 1 FROM BID_PREP_CMT_MEMO m WHERE " + _memo_eq("l", "m") + ");\n"
        "SELECT '삭제 대상 승인안 세트', COUNT(*) FROM TMP_DEMO_SET;\n"
        "SELECT '삭제 대상 승인안 행(개정 포함)', COUNT(*) FROM BID_PREP_CMT_ROW r " + j_set + ";\n"
        "SELECT '삭제 대상 회의록', COUNT(*) FROM TMP_DEMO_MIN;\n"
        "SELECT '삭제 대상 회의록 발언', COUNT(*) FROM BOARD_MINUTES_UTTER u JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=u.MINUTES_ID;\n"
        "SELECT '삭제 대상 회의록 요약 항목', COUNT(*) FROM BOARD_MINUTES_ITEM i JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=i.MINUTES_ID;\n"
        "SELECT '남김: 기록한 세트 중 기록에 없는 메모가 든 세트', (SELECT COUNT(*) FROM TMP_LEDGER_SET) - (SELECT COUNT(*) FROM TMP_DEMO_SET);\n"
        "SELECT '손대지 않음: 기록에 없는 메모', COUNT(*) FROM BID_PREP_CMT_MEMO m WHERE NOT EXISTS "
        "(SELECT 1 FROM TMP_LEDGER_MEMO l WHERE " + _memo_eq("l", "m") + ");\n"
        "SELECT '손대지 않음: 기록에 없는 회의록', COUNT(*) FROM BOARD_MINUTES WHERE MINUTES_ID NOT IN (SELECT MINUTES_ID FROM TMP_DEMO_MIN);\n"
        "SELECT '예: 삭제될 메모 앞 40자', LEFT(m.MEMO_TEXT, 40) FROM BID_PREP_CMT_MEMO m JOIN TMP_LEDGER_MEMO l ON " + _memo_eq("l", "m") + " LIMIT 3;\n"
        "SELECT '예: 삭제될 회의록 제목', b.TITLE FROM BOARD_MINUTES b WHERE b.MINUTES_ID IN (SELECT MINUTES_ID FROM TMP_DEMO_MIN) LIMIT 4;\n"
    )


def purge_delete_sql(ledger: dict) -> str:
    """한 번에 한 트랜잭션. 감사 기록 표(BOARD_MINUTES_LOG·ACT, 승인안 감사)는 지우지 않는다. 기록에 있는 것만 지운다."""
    return ledger_prelude(ledger) + (
        "START TRANSACTION;\n"
        "DELETE r FROM BID_PREP_CMT_ROW r JOIN TMP_DEMO_SET t ON " + _key_eq("t", "r") + ";\n"
        "DELETE m FROM BID_PREP_CMT_MEMO m JOIN TMP_LEDGER_MEMO l ON " + _memo_eq("l", "m") + ";\n"
        "DELETE s FROM BID_PREP_CMT_SET s JOIN TMP_DEMO_SET t ON " + _key_eq("t", "s") + ";\n"
        + "".join("DELETE x FROM %s x JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=x.MINUTES_ID;\n" % tb for tb in
                  ("BOARD_MINUTES_UTTER", "BOARD_MINUTES_SEG", "BOARD_MINUTES_ITEM", "BOARD_MINUTES_SCOPE", "BOARD_MINUTES_REV",
                   "BOARD_MINUTES_SPEAKER")) +
        "DELETE b FROM BOARD_MINUTES b JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=b.MINUTES_ID;\n"
        "COMMIT;\n"
    )


# ── 옛 판 정리(1회용): 옛 자료는 본문이 '[시연 가상]' 으로 시작했다. 그 표시값으로만 가려 지운다 ──

def _like(col: str) -> str:
    return "%s LIKE '%s%%'" % (col, LEGACY_MARKER)


def _not_like(col: str) -> str:
    return "%s NOT LIKE '%s%%'" % (col, LEGACY_MARKER)


def purge_prelude() -> str:
    """(옛 판) 삭제 대상 임시 표 — 세트(이름이 옛 표시이고 옛 표시 아닌 메모가 없는 세트)·회의록(제목과 모든 발언이 옛 표시)."""
    return (
        "SET NAMES utf8mb4;\n"
        "CREATE TEMPORARY TABLE TMP_DEMO_SET AS SELECT DISTINCT s.BID_CASE_ID, s.STEP_CD, s.SET_NO FROM BID_PREP_CMT_SET s "
        "WHERE " + _like("s.SET_NAME") + " AND NOT EXISTS (SELECT 1 FROM BID_PREP_CMT_MEMO m WHERE m.BID_CASE_ID=s.BID_CASE_ID "
        "AND m.STEP_CD=s.STEP_CD AND m.SET_NO=s.SET_NO AND " + _not_like("m.MEMO_TEXT") + ");\n"
        "CREATE TEMPORARY TABLE TMP_DEMO_MIN AS SELECT b.MINUTES_ID FROM BOARD_MINUTES b WHERE " + _like("b.TITLE") +
        " AND NOT EXISTS (SELECT 1 FROM BOARD_MINUTES_UTTER u WHERE u.MINUTES_ID=b.MINUTES_ID AND " + _not_like("u.BODY") + ");\n"
    )


def legacy_counts_sql() -> str:
    j_set = "JOIN TMP_DEMO_SET t ON t.BID_CASE_ID=%s.BID_CASE_ID AND t.STEP_CD=%s.STEP_CD AND t.SET_NO=%s.SET_NO"
    return purge_prelude() + (
        "SELECT '삭제 대상 메모(본문이 시연 표시로 시작)', COUNT(*) FROM BID_PREP_CMT_MEMO WHERE " + _like("MEMO_TEXT") + ";\n"
        "SELECT '삭제 대상 승인안 세트', COUNT(*) FROM TMP_DEMO_SET;\n"
        "SELECT '삭제 대상 승인안 행(개정 포함)', COUNT(*) FROM BID_PREP_CMT_ROW r " + (j_set % ("r", "r", "r")) + ";\n"
        "SELECT '삭제 대상 회의록', COUNT(*) FROM TMP_DEMO_MIN;\n"
        "SELECT '삭제 대상 회의록 발언', COUNT(*) FROM BOARD_MINUTES_UTTER u JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=u.MINUTES_ID;\n"
        "SELECT '삭제 대상 회의록 요약 항목', COUNT(*) FROM BOARD_MINUTES_ITEM i JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=i.MINUTES_ID;\n"
        "SELECT '남김: 제목만 시연 표시인 회의록(발언에 시연 표시 없는 글 있음)', COUNT(*) FROM BOARD_MINUTES WHERE " + _like("TITLE") +
        " AND MINUTES_ID NOT IN (SELECT MINUTES_ID FROM TMP_DEMO_MIN);\n"
        "SELECT '남김: 이름만 시연 표시인 세트(시연 아닌 메모 있음)', COUNT(DISTINCT CONCAT(BID_CASE_ID,'|',STEP_CD,'|',SET_NO)) "
        "FROM BID_PREP_CMT_SET s WHERE " + _like("s.SET_NAME") + " AND NOT EXISTS (SELECT 1 FROM TMP_DEMO_SET t WHERE t.BID_CASE_ID=s.BID_CASE_ID "
        "AND t.STEP_CD=s.STEP_CD AND t.SET_NO=s.SET_NO);\n"
        "SELECT '손대지 않음: 시연 표시 없는 메모', COUNT(*) FROM BID_PREP_CMT_MEMO WHERE " + _not_like("MEMO_TEXT") + ";\n"
        "SELECT '손대지 않음: 시연 표시 없는 회의록', COUNT(*) FROM BOARD_MINUTES WHERE " + _not_like("TITLE") + ";\n"
        "SELECT '예: 삭제될 메모 앞 40자', LEFT(MEMO_TEXT, 40) FROM BID_PREP_CMT_MEMO WHERE " + _like("MEMO_TEXT") + " LIMIT 3;\n"
        "SELECT '예: 삭제될 회의록 제목', TITLE FROM BOARD_MINUTES b WHERE b.MINUTES_ID IN (SELECT MINUTES_ID FROM TMP_DEMO_MIN) LIMIT 4;\n"
    )


def legacy_delete_sql() -> str:
    """(옛 판) 한 번에 한 트랜잭션. 감사 기록 표(BOARD_MINUTES_LOG·ACT, 승인안 감사)는 지우지 않는다."""
    return purge_prelude() + (
        "START TRANSACTION;\n"
        "DELETE r FROM BID_PREP_CMT_ROW r JOIN TMP_DEMO_SET t ON t.BID_CASE_ID=r.BID_CASE_ID AND t.STEP_CD=r.STEP_CD AND t.SET_NO=r.SET_NO;\n"
        "DELETE FROM BID_PREP_CMT_MEMO WHERE " + _like("MEMO_TEXT") + ";\n"
        "DELETE s FROM BID_PREP_CMT_SET s JOIN TMP_DEMO_SET t ON t.BID_CASE_ID=s.BID_CASE_ID AND t.STEP_CD=s.STEP_CD AND t.SET_NO=s.SET_NO;\n"
        + "".join("DELETE x FROM %s x JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=x.MINUTES_ID;\n" % tb for tb in
                  ("BOARD_MINUTES_UTTER", "BOARD_MINUTES_SEG", "BOARD_MINUTES_ITEM", "BOARD_MINUTES_SCOPE", "BOARD_MINUTES_REV",
                   "BOARD_MINUTES_SPEAKER")) +
        "DELETE b FROM BOARD_MINUTES b JOIN TMP_DEMO_MIN t ON t.MINUTES_ID=b.MINUTES_ID;\n"
        "COMMIT;\n"
    )


def _check_transcript(data, tpl):
    tx = build_transcript([("의장", "a"), ("이사 갑", "b")])
    assert tx == "참석자 1 / 00:00\na\n\n참석자 3 / 00:30\nb\n", "원문 모양이 다르다"
    sm = build_summary([("TOPIC", "x"), ("TODO", "y")])
    assert sm == "주요 주제\n- x\n\n다음 할 일\n- y\n", "요약 모양이 다르다"
    for mn in data["minutes"]:   # 모든 발언이 본문 그대로 들어가고, 시각이 늘어난다
        tx = build_transcript(mn["items"])
        for _sp, t in mn["items"]:
            assert t in tx.split("\n"), "발언 본문이 한 줄로 들어가지 않는다"


def _check_localhost(data, tpl):
    assert_local_host("localhost")
    assert_local_host("127.0.0.1")
    for bad in ("10.0.0.5", "db.example.com", "", None):
        try:
            assert_local_host(bad)
        except Stop:
            continue
        raise AssertionError("원격 호스트 %r 를 막지 않았다" % (bad,))
    try:
        validate_base("http://example.com:8080")
    except ValueError:
        return
    raise AssertionError("원격 --base 를 막지 않았다")


def _check_fill_answers(data, tpl):
    names = {i["name"]: "ID_%d" % n for n, i in enumerate(data["institutions"]) if i.get("name")}
    obj, missing = fill_answers(tpl, names)
    assert not missing, "채우지 못한 이름: %s" % missing
    assert "<" not in json.dumps(obj, ensure_ascii=False), "<…> 가 남았다"
    errs = validate_answers(obj, data, filled=True)
    assert not errs, "채운 답 검사 실패: %s" % errs[:2]
    names.pop("국민연금공단")
    obj, missing = fill_answers(tpl, names)
    assert missing == {"국민연금공단"}, "못 찾은 기관을 보고하지 않는다"
    q2 = [it for it in obj["items"] if it["preset_id"] == "Q2"][0]
    assert all("institution_id" not in c for s in q2["sentences"] for c in s["cites"]), "못 찾은 기관의 키를 지우지 않았다"


def sample_ledger() -> dict:
    lg = empty_ledger()
    lg["sets"].append({"bid": "B1", "step": "FIN_COMMITTEE", "set_no": 3, "name": "금리 승인안 사례 묶음"})
    lg["memos"].append({"bid": "B1", "step": "FIN_COMMITTEE", "set_no": 3, "memo_no": 1, "text": "it's a 'test' \\ memo"})
    lg["memos"].append({"bid": "B1", "step": "FIN_COMMITTEE", "set_no": 3, "memo_no": None, "text": "번호 모르는 메모"})
    lg["minutes"].append({"id": 7, "title": "이사회 회의록"})
    return lg


def _check_purge_sql(data, tpl):
    lg = sample_ledger()
    d = purge_delete_sql(lg)
    c = purge_counts_sql(lg)
    assert LEGACY_MARKER not in d and LEGACY_MARKER not in c, "새 purge 가 표시 문구로 가린다"
    assert " LIKE " not in d and " LIKE " not in c, "새 purge 에 본문 LIKE 조건이 있다"
    for tb in ("BOARD_MINUTES_LOG", "BOARD_MINUTES_ACT", "ARCHIVE_QUERY"):
        assert tb not in d, "감사·질의 기록 표 %s 를 지우려 한다" % tb
    assert "DELETE m FROM BID_PREP_CMT_MEMO m JOIN TMP_LEDGER_MEMO l ON" in d, "메모는 기록과 조인해서만 지워야 한다"
    assert "'it''s a ''test'' \\\\ memo'" in d, "SQL 문자열 이스케이프가 다르다"
    assert "START TRANSACTION" in d and d.rstrip().endswith("COMMIT;"), "트랜잭션이 아니다"
    assert "DELETE" not in c, "개수 세기 SQL 에 DELETE 가 있다"
    for bad in (empty_ledger(), None, {"version": 2}):   # 기록이 없거나 비면 SQL 을 아예 만들지 않는다(fail-closed)
        try:
            purge_delete_sql(bad)
        except Stop:
            continue
        raise AssertionError("빈·깨진 기록으로 삭제 SQL 이 만들어졌다: %r" % (bad,))
    broken = sample_ledger()
    broken["memos"][0]["bid"] = "B1'; DROP TABLE X; --"
    try:
        purge_delete_sql(broken)
    except Stop:
        pass
    else:
        raise AssertionError("형식이 맞지 않는 기록 값을 막지 않았다")
    ld, lc = legacy_delete_sql(), legacy_counts_sql()
    assert ld.count(LEGACY_MARKER) >= 3 and lc.count(LEGACY_MARKER) >= 3, "옛 판 정리 조건에 옛 표시가 없다"
    assert "DELETE FROM BID_PREP_CMT_MEMO WHERE MEMO_TEXT LIKE '[시연 가상]%'" in ld, "옛 판 메모 삭제 조건이 다르다"
    assert "DELETE" not in lc, "옛 판 개수 세기 SQL 에 DELETE 가 있다"


# ───────────────────────── HTTP ─────────────────────────

def why(status, body) -> str:
    if status == 0:
        return "서버에 연결하지 못함(주소·기동 여부 확인)"
    d = body if isinstance(body, dict) else {}
    det = d.get("detail") if isinstance(d.get("detail"), dict) else d
    code = det.get("code") or d.get("code") or ""
    msg = det.get("message") or d.get("message") or (d.get("detail") if isinstance(d.get("detail"), str) else "") or ""
    return ("HTTP %s %s %s" % (status, code, str(msg)[:140])).strip()


def err_code(body) -> str:
    d = body if isinstance(body, dict) else {}
    det = d.get("detail") if isinstance(d.get("detail"), dict) else d
    return str(det.get("code") or d.get("code") or "")


def _json(raw):
    try:
        v = json.loads(raw)
        return v if isinstance(v, (dict, list)) else {}
    except ValueError:
        return {}


class Api:
    def __init__(self, base):
        self.base = validate_base(base)   # localhost 만
        self.opener = build_opener(ProxyHandler({}), NoRedirect())

    def call(self, method, path, actor, body=None, screen="prep_detail", button="refresh", parts=None):
        """(상태코드, JSON). 연결 실패는 (0, {}). parts = [(이름, 문자열, 파일명 또는 None, 타입)]."""
        headers = {"X-Emp-No": actor, "X-User-Id": actor, "X-Screen-Id": screen, "X-Button-Id": button}
        data = None
        if parts is not None:
            boundary = "demo" + uuid.uuid4().hex
            chunks = []
            for name, value, filename, ctype in parts:
                disp = 'form-data; name="%s"' % name + ('; filename="%s"' % filename if filename else "")
                chunks.append(("--%s\r\nContent-Disposition: %s\r\nContent-Type: %s\r\n\r\n" % (boundary, disp, ctype)).encode("utf-8")
                              + value.encode("utf-8") + b"\r\n")
            chunks.append(("--%s--\r\n" % boundary).encode("utf-8"))
            data = b"".join(chunks)
            headers["Content-Type"] = "multipart/form-data; boundary=" + boundary
        elif body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"
        req = Request(self.base + path, data=data, method=method, headers=headers)
        try:
            with self.opener.open(req, timeout=60) as r:
                return r.status, _json(r.read().decode("utf-8", "replace") or "{}")
        except HTTPError as e:
            return e.code, _json(e.read().decode("utf-8", "replace") or "{}")
        except (URLError, OSError, ValueError):
            return 0, {}


class Journal:
    """적용 기록(저장소 밖). 본문은 남기지 않고 키·상태·시각·번호만. 서버 상태가 정본이라 다시 돌릴 때는 서버를 읽어 이어 간다."""

    def __init__(self, path: Path, identity: dict):
        p = Path(path).resolve()
        if REPO == p or REPO in p.parents:
            raise Stop("journal 은 Git 저장소 밖에 두세요: %s" % p)
        self.path = p
        self.data = json.loads(p.read_text(encoding="utf-8")) if p.exists() else {"identity": identity, "steps": {}}
        if self.data.get("identity") != identity:
            raise Stop("journal(%s)의 서버·자료 지문이 이번 실행과 다릅니다 — 다른 PC/자료 판이면 새 --journal 을 쓰세요." % p)
        self.save()

    def save(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(self.data, ensure_ascii=False, indent=1), encoding="utf-8")
        tmp.replace(self.path)

    def mark(self, key, state, **meta):
        self.data["steps"][key] = dict(state=state, at=datetime.datetime.now().isoformat(timespec="seconds"), **meta)
        self.save()


# ───────────────────────── 기관·건 찾기 ─────────────────────────

def match_inst(insts, name):
    """(기관 dict, None) 또는 (None, 이유). 정확히 같은 이름 우선, 부분 일치는 하나일 때만."""
    exact = [i for i in insts if (i.get("name_ko") or "").strip() == name]
    if len(exact) == 1:
        return exact[0], None
    if len(exact) > 1:
        return None, "같은 이름의 기관이 %d곳" % len(exact)
    part = [i for i in insts if name in (i.get("name_ko") or "")]
    if len(part) == 1:
        return part[0], None
    if not part:
        return None, "DB 기관 목록에 없음"
    return None, "이름이 겹치는 기관 %d곳(%s…) — 정확한 이름을 --inst-map 으로" % (len(part), ", ".join((p.get("name_ko") or "") for p in part[:3]))


def parse_kv(items, what):
    out = {}
    for s in items or []:
        k, sep, v = s.partition("=")
        if not sep or not k.strip() or not v.strip():
            raise Stop("%s 는 '이름=값' 형식입니다: %r" % (what, s))
        out[k.strip()] = v.strip()
    return out


def find_cases(api, actor, inst_ids):
    """기관 ID → 제안 사전준비 건 목록. 내 건 → 팀 → 부서 범위 순으로 찾고 다 찾으면 멈춘다(끝난 건 포함)."""
    rows = {}
    for scope in ("mine", "team", "dept"):
        st, b = api.call("GET", "/prep-board?scope=%s&include_ended=true" % scope, actor, screen="prep_detail", button="refresh")
        if st == 200 and isinstance(b, dict):
            for r in b.get("rows") or []:
                rows.setdefault(r.get("institution_id"), {})[r.get("bid_case_id")] = r
        if all(i in rows for i in inst_ids):
            break
    return {k: list(v.values()) for k, v in rows.items()}


def pick_case(rows):
    active = [r for r in rows if r.get("case_status") == "ACTIVE"]
    return (active or rows)[0]


# ───────────────────────── 계획 만들기(읽기만) ─────────────────────────

def build_plan(api, data, a):
    """계획 객체 목록과 건너뜀 목록. 읽기(GET)만 한다."""
    insts_st = api.call("GET", "/institutions", a.sales, screen="bid_board", button="refresh")
    if insts_st[0] != 200 or not isinstance(insts_st[1], list):
        raise Stop("기관 목록을 읽지 못했습니다: " + why(*insts_st))
    insts = insts_st[1]
    inst_map = parse_kv(a.inst_map, "--inst-map")
    sales_of = parse_kv(a.sales_of, "--sales-of")
    lead_of = parse_kv(a.lead_of, "--lead-of")
    skipped, resolved = [], {}
    for i in data["institutions"]:
        name = inst_map.get(i["code"]) or i.get("name")
        if not name:
            skipped.append((i["code"], i.get("name_hint") or "?", "기관 이름 미지정 — --inst-map %s=기관이름" % i["code"]))
            continue
        rec, why_ = match_inst(insts, name)
        if rec is None:
            skipped.append((i["code"], name, why_))
        else:
            resolved[i["code"]] = (rec["institution_id"], rec.get("name_ko") or name)
    found = find_cases(api, a.sales, [v[0] for v in resolved.values()])
    memos_by = {}
    for m in data["memos"]:
        memos_by.setdefault(m["inst"], []).append(m)
    fills = {(f["inst"], f["step"]): f for f in data["sheet_fill"]}
    mins_by = {m["inst"]: m for m in data["minutes"]}
    plans = []
    for i in data["institutions"]:
        code = i["code"]
        if code not in resolved:
            continue
        inst_id, inst_name = resolved[code]
        rows = found.get(inst_id) or []
        if not rows:
            skipped.append((code, inst_name, "제안 사전준비 건이 없음(승인안·메모를 쓸 곳이 없다) — seed_demo_progress.py --inst \"%s\" 등으로 건을 먼저 만든다" % inst_name))
            continue
        row = pick_case(rows)
        bid = row["bid_case_id"]
        cp = {"code": code, "name": inst_name, "inst_id": inst_id, "bid": bid, "notes": [], "steps": [], "minutes": None}
        st, asg = api.call("GET", "/bidcases/%s/assignments" % bid, a.sales, screen="prep_detail", button="open")
        emps = [x.get("emp_no") for x in (asg.get("assignees") or [])] if st == 200 and isinstance(asg, dict) else []
        sales = sales_of.get(code) or (a.sales if a.sales in emps else (emps[0] if emps else None))
        if not sales:
            skipped.append((code, inst_name, "활성 담당자를 못 찾음(배정 조회 %s) — --sales-of %s=사번" % (st, code)))
            continue
        lead = lead_of.get(sales) or a.lead
        cp["sales"], cp["lead"] = sales, lead
        if sales != a.sales and sales not in lead_of:
            cp["notes"].append("담당자 %s(자동 발견). 팀장은 기본값 %s 로 가정 — 다르면 --lead-of %s=팀장사번" % (sales, lead, sales))
        st, view = api.call("GET", "/bidcases/%s/prep" % bid, sales, screen="prep_detail", button="open")
        if st != 200 or not isinstance(view, dict):
            skipped.append((code, inst_name, "담당자 %s 로 상세를 못 읽음: %s" % (sales, why(st, view))))
            continue
        cstate, cstatus = view.get("state_cd"), view.get("case_status") or row.get("case_status")
        closed = cstatus != "ACTIVE" or cstate not in CHECK_STATES
        cp["case_state"] = "%s/%s" % (cstatus, cstate)
        stages = view.get("stages") or {}
        steps_here = []
        for m in sorted(memos_by.get(code, []), key=lambda x: x["order"]):
            if m["step"] not in steps_here:
                steps_here.append(m["step"])
        for step in steps_here:
            sp = {"step": step, "blocked": None, "hold": None, "plan": None, "set_no": None, "set_name": data["set_names"][step],
                  "memos": [], "fill": None}
            sv = stages.get(step) if isinstance(stages.get(step), dict) else None
            if closed:
                sp["blocked"] = ("끝난 건(%s) — 서버가 메모·승인안 쓰기를 거절함(409 CASE_CLOSED, PrepWriteGate). 대안: 회의록만 올린다" % cp["case_state"]
                                 if cstatus != "ACTIVE" else "건 상태 %s 는 쓰기 허용 상태가 아님(409 STATE_CHANGED)" % cstate)
            elif sv is None:
                sp["blocked"] = "상세 응답에 %s 단계 정보가 없음" % step
            else:
                hold = sv.get("hold_cd")
                if hold != "TARGET":
                    sp["hold"] = {"cur": hold, "rev": sv.get("rev", 0), "need": True}
                if step != "RATE_PRE":
                    mt = sv.get("meeting") or {}
                    if not mt.get("date") and not mt.get("tbd"):
                        sp["plan"] = {"need": True}
                    sp["meeting_rev"] = mt.get("rev", 0)
                sheets = sv.get("sheets") or []
                have = next((s for s in sheets if s.get("set_name") == sp["set_name"]), None)
                if have:
                    sp["set_no"] = have.get("set_no")
                existing = {x.get("text") for x in (have or {}).get("memos") or []}
                if (sp["hold"] or sp["plan"]) and not a.prepare_stages:
                    need = []
                    if sp["hold"]:
                        need.append("개최 여부 %s → 대상(TARGET)" % sp["hold"]["cur"])
                    if sp["plan"]:
                        need.append("개최일자 '미정' 저장")
                    sp["blocked"] = "준비 필요(%s) — 대시보드 구간·진행률에 영향이 있으니 확인 후 --prepare-stages 로 허용" % " + ".join(need)
                for m in sorted((x for x in memos_by[code] if x["step"] == step), key=lambda x: x["order"]):
                    sp["memos"].append({"order": m["order"], "role": m["role"], "text": m["text"], "done": m["text"] in existing})
                f = fills.get((code, step))
                if f and a.fill_sheets:
                    sp["fill"] = f
            cp["steps"].append(sp)
        # 회의록
        mn = mins_by.get(code)
        if mn:
            mp = {"id": mn["id"], "title": mn["title"], "blocked": None, "exists": False, "material_id": None}
            st, ofc = api.call("GET", "/board-materials/of-case?bid_case_id=%s" % bid, sales, screen="board_write", button="minutes_list")
            mid = ofc.get("material_id") if st == 200 and isinstance(ofc, dict) else None
            if mid is None:
                mp["blocked"] = "이 건의 이사회 자료가 아직 없음(조회 %s) — 화면 '이사회 자료 작성'에서 자료를 시작한 뒤 다시" % st
            else:
                mp["material_id"] = mid
                st, lst = api.call("GET", "/board-materials/%s/minutes" % mid, sales, screen="board_write", button="minutes_list")
                items = lst.get("items") if st == 200 and isinstance(lst, dict) else None
                mp["exists"] = bool(items) and any(mn["title"] in [str(v) for v in x.values()] for x in items if isinstance(x, dict))
            cp["minutes"] = mp
        plans.append(cp)
    return plans, skipped


def print_plan(plans, skipped, a):
    print("계획(읽기만 했음) — 서버 %s, 영업 기본 %s, 팀장 기본 %s" % (a.base, a.sales, a.lead))
    tot_memo = tot_min = tot_fill = tot_blocked = 0
    for cp in plans:
        print("\n[%s] %s  건 %s  담당 %s 팀장 %s  상태 %s" % (cp["code"], cp["name"], cp["bid"], cp["sales"], cp["lead"], cp.get("case_state")))
        for n in cp["notes"]:
            print("   · " + n)
        for sp in cp["steps"]:
            todo = [m for m in sp["memos"] if not m["done"]]
            head = "   - %s: 메모 %d건 중 새로 %d건(영업 %d·팀장 %d)" % (STEP_LABEL[sp["step"]], len(sp["memos"]), len(todo),
                                                                  sum(1 for m in todo if m["role"] == "영업"), sum(1 for m in todo if m["role"] == "팀장"))
            if sp["blocked"]:
                print("   - %s: 막힘 — %s" % (STEP_LABEL[sp["step"]], sp["blocked"]))
                tot_blocked += 1
                continue
            print(head)
            if sp["hold"]:
                print("       선행: 개최 여부 %s → 대상" % sp["hold"]["cur"])
            if sp["plan"]:
                print("       선행: 개최일자 '미정' 저장")
            print("       승인안 세트: %s" % ("있음(번호 %s)" % sp["set_no"] if sp["set_no"] else "새로 만듦 '%s'" % sp["set_name"]))
            if sp["fill"]:
                v = sp["fill"].get("add_rate") or sp["fill"].get("amount")
                print("       표 칸 채우기: %s %s%s (메모 %d 기준)" % ("가산금리" if "add_rate" in sp["fill"] else "출연금 합계(억원)", v,
                                                              " — 승인 전 승인안 값" if sp["fill"].get("pending") else "", sp["fill"]["from_order"]))
                tot_fill += 1
            tot_memo += len(todo)
        mp = cp["minutes"]
        if mp:
            if mp["blocked"]:
                print("   - 회의록 %s: 막힘 — %s" % (mp["id"], mp["blocked"]))
            elif mp["exists"]:
                print("   - 회의록 %s: 이미 올라와 있음(제목 같음) — 건너뜀" % mp["id"])
            else:
                print("   - 회의록 %s: 새로 올림(자료 %s, 미리보기→등록)" % (mp["id"], mp["material_id"]))
                tot_min += 1
    if skipped:
        print("\n건너뜀(적재하지 않음):")
        for code, name, why_ in skipped:
            print("  - [%s] %s: %s" % (code, name, why_))
    print("\n합계: 새 메모 %d건, 칸 채우기 %d곳, 새 회의록 %d회기, 막힌 단계 %d, 건너뛴 기관 %d" % (tot_memo, tot_fill, tot_min, tot_blocked, len(skipped)))


# ───────────────────────── 적용 ─────────────────────────

def _get_stage(api, actor, bid, step):
    st, v = api.call("GET", "/bidcases/%s/prep" % bid, actor, screen="prep_detail", button="open")
    sv = ((v or {}).get("stages") or {}).get(step) if st == 200 and isinstance(v, dict) else None
    return sv if isinstance(sv, dict) else None


def apply_step(api, cp, sp, a, journal, ledger):
    bid, sales, lead, step = cp["bid"], cp["sales"], cp["lead"], sp["step"]
    log = []
    key = "%s:%s" % (bid, step)

    def fail(msg):
        journal.mark(key, "failed", msg=msg[:200])
        return False, log + ["    실패: " + msg]

    if sp["hold"]:
        st, r = api.call("PUT", "/bidcases/%s/prep/stages/%s/hold" % (bid, step), sales,
                         {"hold_cd": "TARGET", "base_rev": sp["hold"]["rev"]}, "prep_detail", "hold_target")
        if st >= 300:
            return fail("개최 여부 변경: " + why(st, r))
        log.append("    개최 여부 → 대상")
        journal.mark(key + ":hold", "acknowledged")
    if sp["plan"]:
        st, pl = api.call("GET", "/bidcases/%s/prep/plan-dates" % bid, sales, screen="prep_detail", button="plan_open")
        cur = next((x for x in (pl.get("steps") or []) if x.get("step_cd") == step), {}) if st == 200 and isinstance(pl, dict) else {}
        st, r = api.call("PUT", "/bidcases/%s/prep/plan-dates/%s" % (bid, step), sales,
                         {"tbd": True, "base_rev": cur.get("rev_no", sp.get("meeting_rev", 0))}, "prep_detail", "plan_set")
        if st >= 300:
            return fail("개최일자 '미정' 저장: " + why(st, r))
        log.append("    개최일자 → 미정")
        journal.mark(key + ":plan", "acknowledged")
    set_no = sp["set_no"]
    if set_no is None:
        st, r = api.call("POST", "/bidcases/%s/prep/stages/%s/sheets" % (bid, step), sales,
                         {"set_name": sp["set_name"], "rows": []}, "prep_detail", "sheet_save")
        if st >= 300 or not isinstance(r, dict) or r.get("set_no") is None:
            return fail("승인안 세트 만들기: " + why(st, r))
        set_no = r["set_no"]
        ledger.add_set(bid, step, set_no, sp["set_name"])   # 우리가 만든 세트만 기록한다
        log.append("    승인안 세트 %s 만듦" % set_no)
        journal.mark(key + ":set", "acknowledged", set_no=set_no)
    posted = 0
    for m in sp["memos"]:
        if m["done"]:
            continue
        actor = sales if m["role"] == "영업" else lead
        st, r = api.call("POST", "/bidcases/%s/prep/stages/%s/sheets/%s/memos" % (bid, step, set_no), actor,
                         {"text": m["text"]}, "prep_detail", "sheet_memo_add")
        if st >= 300:
            return fail("메모 %d(%s %s): %s" % (m["order"], m["role"], actor, why(st, r)))
        posted += 1
        ledger.add_memo(bid, step, set_no, (r or {}).get("memo_no"), m["text"])
        journal.mark("%s:memo%d" % (key, m["order"]), "acknowledged", memo_no=(r or {}).get("memo_no"))
    log.append("    메모 %d건 올림" % posted)
    if sp["fill"]:
        sv = _get_stage(api, sales, bid, step)
        sh = next((s for s in (sv or {}).get("sheets") or [] if s.get("set_no") == set_no), None)
        if not sh:
            return fail("칸 채우기: 세트를 다시 읽지 못함")
        f = sp["fill"]
        if "add_rate" in f:
            rows = [{"kind": "확정", "add_rate": f["add_rate"], "note": "메모 %d 기준" % f["from_order"]}]
        else:
            rows = [{"kind": "합계", "amount": f["amount"]}]
        seen = max([x.get("memo_no", 0) for x in sh.get("memos") or []] or [0])
        st, r = api.call("PUT", "/bidcases/%s/prep/stages/%s/sheets/%s" % (bid, step, set_no), sales,
                         {"set_name": sp["set_name"], "rows": rows, "base_rev": sh.get("rev"), "seen_memo_no": seen}, "prep_detail", "sheet_save")
        if st >= 300:
            return fail("표 칸 채우기: " + why(st, r))
        log.append("    표 칸 채움(%s)" % (f.get("add_rate") or f.get("amount")))
        journal.mark(key + ":fill", "acknowledged")
    return True, log


def apply_minutes(api, cp, mp, data, a, journal, ledger):
    mn = next(m for m in data["minutes"] if m["id"] == mp["id"])
    sales, mid = cp["sales"], mp["material_id"]
    transcript = build_transcript(mn["items"])
    summary = build_summary(mn["summary"])
    base_opt = {"meeting_date": mn["meeting_date"], "title": mn["title"]}
    edits_part = []
    if a.approx_labels:
        labels = {"1": "위원장", "2": "담당자", "3": "이사 1", "4": "이사 2", "5": "이사 3"}
        edits_part = [("edits", json.dumps({"speaker_labels": labels}, ensure_ascii=False), "edits.json", "application/json")]

    def parts(opt):
        return [("transcript", transcript, "transcript.txt", "text/plain; charset=utf-8"),
                ("summary", summary, "summary.txt", "text/plain; charset=utf-8"),
                ("options", json.dumps(opt, ensure_ascii=False), "options.json", "application/json")] + edits_part

    st, pv = api.call("POST", "/board-materials/%s/minutes/preview" % mid, sales, None, "board_minutes_upload", "minutes_preview", parts(base_opt))
    if st != 200 or not isinstance(pv, dict):
        return False, "미리보기: " + why(st, pv)
    got = [t.get("text") for t in pv.get("transcript") or []]
    want = [t for _sp, t in mn["items"]]
    if got != want:
        diff = [i + 1 for i in range(max(len(got), len(want))) if (got[i] if i < len(got) else None) != (want[i] if i < len(want) else None)]
        return False, "서버 가림 규칙이 본문을 바꿈(순번 %s) — 올리지 않음. masked=%s warnings=%s" % (diff[:8], pv.get("masked"), pv.get("warnings"))
    opt = dict(base_opt, rules_ack=True, preview_digest=pv.get("preview_digest"))
    if pv.get("edits_digest"):
        opt["edits_digest"] = pv["edits_digest"]
    st, r = api.call("POST", "/board-materials/%s/minutes" % mid, sales, None, "board_minutes_upload", "minutes_upload", parts(opt))
    if st == 409 and err_code(r) == "ALREADY_UPLOADED":
        return True, "이미 같은 내용이 올라와 있음 — 건너뜀"
    if st >= 300 or not isinstance(r, dict):
        return False, "등록: " + why(st, r)
    journal.mark("%s:minutes:%s" % (cp["bid"], mp["id"]), "acknowledged", minutes_id=r.get("minutes_id"))
    if _is_num(r.get("minutes_id")):
        ledger.add_minutes(r["minutes_id"], mn["title"])
    else:
        print("    경고: 응답에 회의록 번호가 없어 적재 기록에 못 남김 — purge 가 이 회의록을 지우지 못한다")
    return True, "올림(회의록 %s, 발언 %s줄, 가림 %s)" % (r.get("minutes_id"), (r.get("stats") or {}).get("utter_cnt"), r.get("masked"))


def cmd_load(a):
    data = load_json(DATA_FILE)
    errs = validate_data(data)
    if errs:
        raise Stop("자료 파일 검사 실패 %d건(--selftest 로 보세요): %s" % (len(errs), errs[0]))
    api = Api(a.base)
    for who, emp in (("영업", a.sales), ("팀장", a.lead)):
        st, org = api.call("GET", "/me/org", emp, screen="bid_board", button="refresh")
        if st != 200:
            raise Stop("%s 계정 %s 를 쓸 수 없습니다(%s) — 사번이 등록·활성인지, 서버가 떠 있는지 확인." % (who, emp, why(st, org)))
        print("%s 계정 %s: %s %s / %s" % (who, emp, org.get("name") or "?", org.get("position_title") or "", org.get("org_label") or "?"))
    plans, skipped = build_plan(api, data, a)
    print_plan(plans, skipped, a)
    if not a.apply or a.dry_run:
        print("\n%s: 여기까지 읽기만 했습니다. 적재하려면 DB 백업 뒤 --apply --backup-done." % ("--dry-run" if a.dry_run else "계획 출력"))
        return 0
    if not a.backup_done:
        raise Stop("적재 전 DB 백업을 확인하세요(backup 명령) — 했으면 --backup-done 을 함께 주세요.")
    if not a.yes and input("\n위 계획대로 적재합니다. 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
        print("취소했습니다.")
        return 0
    ident = {"base": api.base, "data": hashlib.sha256(DATA_FILE.read_bytes()).hexdigest()}
    journal = Journal(Path(a.journal), ident)
    ledger = Ledger(Path(a.ledger))
    print("\n적재 시작(journal %s, 적재 기록 %s)" % (journal.path, ledger.path))
    fails = 0
    for cp in plans:
        print("\n[%s] %s" % (cp["code"], cp["name"]))
        for sp in cp["steps"]:
            if sp["blocked"]:
                print("  - %s: 건너뜀(%s)" % (STEP_LABEL[sp["step"]], sp["blocked"]))
                continue
            print("  - %s" % STEP_LABEL[sp["step"]])
            ok, log = apply_step(api, cp, sp, a, journal, ledger)
            for line in log:
                print(line)
            fails += 0 if ok else 1
        mp = cp["minutes"]
        if mp and not mp["blocked"] and not mp["exists"]:
            ok, msg = apply_minutes(api, cp, mp, data, a, journal, ledger)
            print("  - 회의록 %s: %s" % (mp["id"], msg))
            fails += 0 if ok else 1
        elif mp:
            print("  - 회의록 %s: 건너뜀(%s)" % (mp["id"], mp["blocked"] or "이미 있음"))
    print("\n끝났습니다. 실패 %d건. 다음: answers 명령으로 예시 답 파일을 만든다(README)." % fails)
    return 1 if fails else 0


# ───────────────────────── answers ─────────────────────────

def cmd_answers(a):
    data = load_json(DATA_FILE)
    tpl = load_json(ANSWERS_TEMPLATE)
    errs = validate_answers(tpl, data)
    if errs:
        raise Stop("예시 답 틀 검사 실패: %s" % errs[0])
    names = sorted({m.group(1) for m in re.finditer(r"<([^<>]+)>", json.dumps(tpl, ensure_ascii=False))})
    id_by_name = parse_kv(a.map_id, "--map-id")
    todo = [n for n in names if n not in id_by_name]
    if todo:
        api = Api(a.base)
        st, insts = api.call("GET", "/institutions", a.sales, screen="bid_board", button="refresh")
        if st != 200 or not isinstance(insts, list):
            raise Stop("기관 목록을 읽지 못했습니다: %s (서버를 띄우거나 --map-id 이름=ID 로 직접 지정)" % why(st, insts))
        for n in todo:
            rec, why_ = match_inst(insts, n)
            if rec:
                id_by_name[n] = rec["institution_id"]
            else:
                print("  기관 ID 를 못 찾음: %s (%s) — 이 기관 인용의 institution_id 키를 지운다" % (n, why_))
    obj, missing = fill_answers(tpl, id_by_name)
    errs = validate_answers(obj, data, filled=True)
    if errs:
        raise Stop("채운 파일 검사 실패: %s" % errs[0])
    text = json.dumps(obj, ensure_ascii=False, indent=1) + "\n"
    ANSWERS_OUT.write_text(text, encoding="utf-8")
    print("썼습니다: %s (%d개 답, 기관 ID %d곳 채움, 못 찾음 %d곳)" % (ANSWERS_OUT, len(obj["items"]), len(names) - len(missing), len(missing)))
    if ANSWERS_TARGET.parent.is_dir():
        shutil.copyfile(ANSWERS_OUT, ANSWERS_TARGET)
        print("복사했습니다: %s (mvn clean 하면 사라지니 그때는 이 명령을 다시)" % ANSWERS_TARGET)
    try:
        ignored = subprocess.run(["git", "check-ignore", "-q", str(ANSWERS_OUT)], cwd=str(REPO), capture_output=True).returncode
    except OSError:
        ignored = 0   # git 이 없으면 경고를 건너뛴다
    if ignored == 1:
        print("⚠ 이 파일은 git 이 무시하지 않습니다 — 이 PC 의 기관 ID 가 든 파일이라 커밋하면 안 됩니다. .gitignore 에 kgi-ggreport-web/src/main/resources/%s 를 더하세요." % ANSWERS_NAME)
    print("서버 설정(config/application.properties, 3개 + 재기동):\n  ggreport.archive.enabled=true\n  ggreport.archive.demo-answers=true\n  ggreport.archive.demo-file=classpath:%s" % ANSWERS_NAME)
    return 0


# ───────────────────────── mysql: backup / purge ─────────────────────────

def find_tool(name, explicit):
    if explicit:
        p = Path(explicit)
        if p.is_file():
            return str(p)
        raise Stop("지정한 %s 를 찾지 못함: %s" % (name, explicit))
    w = shutil.which(name)
    if w:
        return w
    for pat in (r"C:\dev\mysql*\bin\%s.exe" % name, r"C:\dev\mysql*\*\bin\%s.exe" % name,
                r"C:\Program Files\MySQL\MySQL Server *\bin\%s.exe" % name):
        hits = sorted(glob.glob(pat))
        if hits:
            return hits[-1]
    raise Stop("%s 를 PATH 에서 못 찾았습니다 — --%s \"C:\\경로\\%s.exe\" 로 알려 주세요(README §5-2: PATH 에서 JDK bin 이 mysql 보다 앞이어야 DLL 오류가 없다)." % (name, name, name))


class MysqlConn:
    def __init__(self, a):
        assert_local_host(a.host)
        if re.search(r"prod|stg|real|oper", a.db or "", re.I):
            raise Stop("DB 이름 %r 이 운영·스테이징처럼 보여 거부합니다." % a.db)
        self.host, self.port, self.user, self.db = a.host, a.port, a.user, a.db
        self.pwd = os.environ.get("MYSQL_PWD")
        if self.pwd is None:
            self.pwd = getpass.getpass("DB 비밀번호(%s@%s, 비어 있으면 엔터): " % (self.user, self.host))
        self.cnf = None

    def __enter__(self):
        fd, path = tempfile.mkstemp(prefix="archive-demo-", suffix=".cnf")
        esc = self.pwd.replace("\\", "\\\\").replace('"', '\\"')
        txt = "[client]\nhost=%s\nport=%s\nuser=%s\n" % (self.host, self.port, self.user) + ('password="%s"\n' % esc if self.pwd else "")
        os.write(fd, txt.encode("utf-8"))
        os.close(fd)
        self.cnf = path
        return self

    def __exit__(self, *exc):
        if self.cnf:
            try:
                os.remove(self.cnf)
            except OSError:
                print("경고: 임시 옵션 파일을 지우지 못했습니다 — 직접 지우세요: %s" % self.cnf)
        return False

    def env(self):
        e = dict(os.environ)
        e.pop("MYSQL_PWD", None)
        return e

    def run(self, tool, extra, sql=None, out_file=None):
        cmd = [tool, "--defaults-extra-file=%s" % self.cnf, "--default-character-set=utf8mb4"] + extra
        r = subprocess.run(cmd, input=sql.encode("utf-8") if sql is not None else None, capture_output=True, env=self.env(), timeout=900)
        return r.returncode, r.stdout.decode("utf-8", "replace"), r.stderr.decode("utf-8", "replace")


def cmd_backup(a):
    tool = find_tool("mysqldump", a.mysqldump)
    out = Path(a.out) if a.out else Path.home() / ("ggreportdb_backup_%s.sql" % datetime.datetime.now().strftime("%Y%m%d_%H%M%S"))
    out = out.resolve()
    if REPO == out or REPO in out.parents:
        raise Stop("백업 파일은 Git 저장소 밖에 두세요: %s" % out)
    with MysqlConn(a) as c:
        rc, _o, err = c.run(tool, ["--single-transaction", "--routines", "--result-file=%s" % out, a.db])
    if rc != 0:
        raise Stop("mysqldump 실패(%s): %s" % (rc, err.strip()[:300]))
    print("백업했습니다: %s (%d바이트). 되돌리기: mysql --default-character-set=utf8mb4 %s < 파일 (README)" % (out, out.stat().st_size, a.db))
    return 0


def cmd_purge(a):
    if a.purge_legacy_marker:
        counts_sql, delete_sql = legacy_counts_sql(), legacy_delete_sql()
        print("옛 판 정리: 본문이 '%s' 로 시작하는 옛 적재분을 표시값으로 가립니다(적재 기록은 쓰지 않음)." % LEGACY_MARKER)
    else:
        lp = Path(a.ledger)
        if not lp.is_file():
            print("적재 기록(%s)이 없어 아무것도 지우지 않습니다. 옛 판('%s' 접두)으로 적재한 것을 지우려면 --purge-legacy-marker." % (lp, LEGACY_MARKER))
            return 0
        ledger = parse_ledger(json.loads(lp.read_text(encoding="utf-8")))
        if ledger_is_empty(ledger):
            print("적재 기록(%s)이 비어 있어 아무것도 지우지 않습니다." % lp)
            return 0
        print("적재 기록 %s: 세트 %d·메모 %d·회의록 %d건을 기준으로 가립니다." % (lp, len(ledger["sets"]), len(ledger["memos"]), len(ledger["minutes"])))
        counts_sql, delete_sql = purge_counts_sql(ledger), purge_delete_sql(ledger)
    tool = find_tool("mysql", a.mysql)
    with MysqlConn(a) as c:
        rc, out, err = c.run(tool, ["--batch", "--skip-column-names", a.db], counts_sql)
        if rc != 0:
            raise Stop("개수 확인 실패(%s): %s" % (rc, err.strip()[:300]))
        print("삭제 전 확인(SELECT 만 실행함, DB %s@%s):" % (a.db, a.host))
        for line in out.splitlines():
            if line.strip():
                print("  " + line.replace("\t", " : "))
        if not a.yes:
            print("\n--yes 가 없어 삭제하지 않았습니다. 위 개수가 맞으면 같은 명령에 --yes 를 붙이세요.")
            return 0
        rc, _o, err = c.run(tool, [a.db], delete_sql)
        if rc != 0:
            raise Stop("삭제 실패(%s) — 한 트랜잭션이라 일부만 지워지지는 않았을 것이나 개수 확인을 다시 하세요: %s" % (rc, err.strip()[:300]))
        rc, out2, _e = c.run(tool, ["--batch", "--skip-column-names", a.db], counts_sql)
        print("\n삭제했습니다. 남은 개수(삭제 대상 항목은 0이어야 함):")
        for line in out2.splitlines():
            if line.strip() and line.startswith("삭제 대상"):
                print("  " + line.replace("\t", " : "))
    if not a.purge_legacy_marker:
        print("지운 뒤에는 적재 기록 %s 와 journal 을 직접 지우거나 옮겨 두세요(남겨 두면 다음 purge 가 이미 없는 번호를 다시 찾는다)." % a.ledger)
    print("API 적재 기록(journal)은 필요하면 직접 지우세요(다시 적재할 때 새 파일을 쓰면 된다).")
    return 0


# ───────────────────────── main ─────────────────────────

def main(argv=None):
    _utf8()
    argv = list(sys.argv[1:] if argv is None else argv)
    if "--selftest" in argv:
        return selftest()
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)

    def common_api(p):
        p.add_argument("--base", default="http://localhost:8080", help="localhost 서버만")
        p.add_argument("--sales", default=DEFAULT_SALES, help="영업(담당자) 기본 사번 — 대리 Z")
        p.add_argument("--lead", default=DEFAULT_LEAD, help="팀장 기본 사번 — 팀장 C")

    def common_db(p):
        p.add_argument("--host", default="localhost", help="localhost 만")
        p.add_argument("--port", default="3306")
        p.add_argument("--user", default="root")
        p.add_argument("--db", default="ggreportdb")

    p = sub.add_parser("load", help="계획 출력, --apply 로 적재")
    common_api(p)
    p.add_argument("--apply", action="store_true", help="실제로 적재(없으면 읽기만)")
    p.add_argument("--dry-run", action="store_true", help="읽기만(--apply 가 있어도 쓰지 않음)")
    p.add_argument("--backup-done", action="store_true", help="적재 전 DB 백업을 했음을 확인")
    p.add_argument("--yes", action="store_true", help="확인 질문 생략")
    p.add_argument("--journal", default=str(Path.home() / ".ggreport_archive_demo_journal.json"), help="적용 기록(저장소 밖)")
    p.add_argument("--ledger", default=str(LEDGER_FILE), help="적재 기록(만든 세트·메모·회의록 번호, purge 의 유일한 근거)")
    p.add_argument("--inst-map", action="append", default=[], help="기관 코드=DB 기관 이름 (예: J=○○구). J 는 필수")
    p.add_argument("--sales-of", action="append", default=[], help="기관 코드=영업 담당 사번")
    p.add_argument("--lead-of", action="append", default=[], help="영업 사번=팀장 사번")
    p.add_argument("--prepare-stages", action="store_true", help="개최 여부가 대상이 아니면 대상으로, 개최일자 없으면 '미정'으로 바꾼다(대시보드 영향)")
    p.add_argument("--no-fill", dest="fill_sheets", action="store_false", help="승인안 표 칸 채우기 생략")
    p.add_argument("--approx-labels", action="store_true", help="화자 라벨을 서버 어휘의 근사값(위원장·담당자·이사 1~3)으로 붙인다")
    p.set_defaults(func=cmd_load, fill_sheets=True)

    p = sub.add_parser("answers", help="기관 ID 를 채워 예시 답 demo 파일 쓰기")
    common_api(p)
    p.add_argument("--map-id", action="append", default=[], help="기관이름=기관ID 직접 지정(서버를 안 읽음)")
    p.set_defaults(func=cmd_answers)

    p = sub.add_parser("backup", help="적재 전 DB 백업(mysqldump)")
    common_db(p)
    p.add_argument("--mysqldump", help="mysqldump 실행 파일")
    p.add_argument("--out", help="백업 파일(저장소 밖). 기본: 홈 폴더")
    p.set_defaults(func=cmd_backup)

    p = sub.add_parser("purge", help="적재 기록에 있는 메모·승인안 세트·회의록 삭제(기록이 없으면 아무것도 안 지움)")
    common_db(p)
    p.add_argument("--mysql", help="mysql 실행 파일")
    p.add_argument("--ledger", default=str(LEDGER_FILE), help="적재 기록 파일")
    p.add_argument("--purge-legacy-marker", action="store_true",
                   help="1회용: 옛 판('[시연 가상]' 접두)으로 적재한 것을 표시값으로 지운다(적재 기록 불필요, --yes 가 없으면 개수만)")
    p.add_argument("--yes", action="store_true", help="개수 확인 뒤 실제 삭제")
    p.set_defaults(func=cmd_purge)

    a = ap.parse_args(argv)
    try:
        return a.func(a)
    except (Stop, ValueError, OSError, subprocess.TimeoutExpired) as exc:
        print("중단: %s" % exc, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
