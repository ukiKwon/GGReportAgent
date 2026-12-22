#!/usr/bin/env python3
"""임원 시연용 '기관별 일정' 진행 건 만들기 — 서버 HTTP API 만 쓴다(DB 직접 INSERT 없음, 표준 라이브러리만).

사용: python seed_demo_progress.py [--base http://localhost:8080] [--emp 1655734] [--dry-run] [--yes]
      [--inst "이름1,이름2,..."] [--stage-all P5] [--viewer 부장사번] [--profit-file 파일.xlsx] [--header "이름: 값"]
      [--continue]   (이미 진행 건이 있는 기관을 건너뛰지 않고 PLAN 단계까지 이어서 진행 — 이미 된 단계는 건너뜀)
      [--as-of 2026-12-23] [--dates "기관이름:FIN=YYYY-MM-DD,BIZ=YYYY-MM-DD,BOARD=YYYY-MM-DD"]   (P6·P7 개최일 기준·지정)

12-22 시연 확장(한 번에 하나의 방식만 — --end·--watch·--history-inst·--attach-fill 중 하나):
  --watch "기관,기관"                  관심(♥) 기관 + 관심 준비 건(POST /preps/watch/begin) → 공고확인·기관분석·수익성 확정·샘플 첨부(--emp 계정)
  --history-inst "기관:종류,...,auto:N"  같은 팀 다른 계정(--history-emp)이 목표 → 사전준비 → 전산 담당 배정(작업함 작업) → 샘플 첨부 → 끝냄
                                       종류 lost(탈락)·contracted(협약 완료)·stop(중단, 영업팀장 --lead), 생략하면 순서대로 돌려 가며 배정
  --attach-fill [--attach-kinds "NOTICE,T3,..."]  --inst 기관(기본 시연 10곳)의 진행 건에 단계별 샘플 첨부(이미 있는 종류·대상 아님 단계는 건너뜀)

흐름(정상 업무 API 그대로): 목표 기관 지정(POST /bid-targets/changes) → 제안 확정(POST /preps) → 사전준비 시작(.../prep/start)
 → 공고 확인(PUT .../board-checks/NOTICE_CHECK) → 기관 분석 T1·T2(POST .../tasks/{T1|T2}/check)
 → 수익성 분석표 올리고 확정본 지정(POST .../attachments, PUT .../tasks/T3/confirmed-file)
 → 위원회 2개 '대상 아님'(PUT .../stages/{FIN_COMMITTEE|BIZ_COMMITTEE}/hold).
 P6·P7(위원회·이사회를 실제 값으로): 단계마다 대상(hold TARGET) → 개최일(이미 있으면 그대로, 없으면 --dates·inst_pack 일정) →
 승인안 값(PUT/POST .../stages/{단계}/sheets — inst_pack 이 만든 같은 이름 세트에 값만 채운다) → 결과 가결(.../result) → [다음](.../done).
 개최일이 --as-of(기본 시연일 2026-12-23)보다 뒤면 완료하지 않고 진행 중으로 둔다. 출연금심의는 금리승인 완료 뒤에만 완료한다.
 승인 값은 COMMITTEE_VALUES 표의 기관만(inst_pack 메모와 같은 값) — 표에 없는 기관(위원회를 열지 않은 미참여 기관)은 멈추고 알린다.
 P7 은 이사회 자료도 API 흐름 그대로 만든다(board_fill): 자료 만들기(POST /board-materials) → 양식 표 값 저장(.../snapshots,
 출연금·예비비·수익성 표 — COMMITTEE_VALUES 와 같은 출연금, 금리는 버전 메모) → 제출(.../submit) → 결재선 결재자(기본 영업팀장 --lead)가
 실제 승인 API(POST /approval-requests/{id}/decide)로 승인 → 확정. 그 뒤 board_done 이 가결·자료 확인·4칸·[다음]을 채운다.
 이사회 개최일이 --as-of 보다 뒤면 자료 확정까지만 하고 이사회는 완료하지 않는다. 결재 건너뛰기 설정은 쓰지 않는다(이 결재에는 없다).
- 계정은 사번 X-Emp-No 자기신고만 쓴다(비밀번호·토큰 없음). 앞단 인증이 있는 서버면 --header 로 넘긴다.
- 목표 지정에 팀장 결재가 필요한 계정(팀원)은 시연 자동 승인 설정(ggreport.bid-target.approval-skip.enabled=true)이 켜져 있을 때만 진행한다.
- 이미 그 기관에 진행 건(bid_case_id)이 있으면 새로 만들지 않고 현재 단계만 출력한다(멱등).
- 쓰기 전에 만들 목록을 보여 주고 --yes 가 없으면 확인을 묻는다. --dry-run 은 읽기(GET)만 한다.
- 끝난 건은 --end lost|contracted|stop|void 로만 만든다(--inst 기관의 이미 있는 진행 건을 탈락·협약 완료·중단·입찰 무산으로.
  stop·void 는 영업팀장 --lead 사번, 결재 없음. void 는 제출을 마친 건만). 메모·회의록 적재를 먼저 끝낸 뒤 쓴다.
- P8~P10(12-21, --stage-all 로만): 제안서 작성 4단계(공고 마감일·작성기한 → 전산 담당 배정 결재 → 영업 작업 파일·제출·팀장·부장 결재로
  확정본 → 필수 제출서류·준비 체크 → 품의 자료·제출품의 2칸 → PT 일시·장소 또는 대상 아님) → [제출] → 결재선 결재자 실제 승인 → 기관 제출일.
  P9 는 그 뒤 결과·협약 칸(AFTER_PLAN). P10 은 미참여 건의 PT '대상 아님'만. 날짜는 기관 표 SUBMIT_PLAN(작성기한 < 공고 마감, 작성기한 ≤ 제출일 ≤ 공고 마감).
  계정: --it 전산 담당 · --it-lead 전산팀장 · --lead 영업팀장 · --head 영업부장. 결재 건너뛰기 설정은 쓰지 않는다.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.error
import urllib.request
import uuid
from datetime import date
from pathlib import Path
from urllib.parse import quote, urlsplit

DEFAULT_EMP = "1655734"
REPO = Path(__file__).resolve().parents[3]
SAMPLE_XLSX = REPO / "docs" / "samples" / "수익성분석표_샘플_가짜값.xlsx"
# 이 이름들(부분 일치)을 DB 기관에서 찾는다. 없으면 건너뛴다. 앞쪽부터 만들 건 수(PLAN)만큼 쓴다.
DEFAULT_NAMES = ["한국수치모델개발원", "한국전력공사", "국민연금공단", "한국철도공사", "서울교통공사", "서울주택도시공사",
                 "한국도로공사", "서울특별시교육청", "마포구", "종로구"]
PINNED = {"한국수치모델개발원": "P3"}   # 이 기관은 '4단계 수익성 확정'(샘플 수익성 분석표가 이 기관 것)

# 단계 목록(순서대로 쌓는다). 진행률 분모는 16 고정(기관 상세 16단계).
OPS = ["confirm", "start", "notice", "summary", "t1", "t2", "t3", "fin_na", "biz_na",
       "fin_done", "biz_done", "board_open", "board_fill", "board_done",
       "w_dates", "w_final", "w_docs", "w_appr", "w_pt", "w_submit", "w_after", "pt_na"]
_PRE4 = ["confirm", "start", "notice", "summary", "t1", "t2", "t3"]
# P8~P10(12-21): 제안서 작성 4단계(담당자 및 마감일정·제안서 및 서류·제안서 품의·제안발표) → 제출 완료 → 협약 및 사후 관리.
_P7 = _PRE4 + ["fin_done", "biz_done", "board_open", "board_fill", "board_done"]
_WRITE = ["w_dates", "w_final", "w_docs", "w_appr", "w_pt", "w_submit"]
PLAN = [
    ("P1", "1단계 진행 중(목표 지정·제안 확정, 시작 전)", ["confirm"], "0/16"),
    ("P5", "2단계 진행 중(담당자 지정 완료)", ["confirm", "start"], "1/16"),
    ("P2", "3단계 완료(기관 정보 분석까지)", ["confirm", "start", "notice", "summary", "t1", "t2"], "3/16"),
    ("P3", "4단계 완료(수익성 확정)", ["confirm", "start", "notice", "summary", "t1", "t2", "t3"], "4/16"),
    ("P4", "7단계 진행 중(이사회 준비 — 금리승인·출연금 대상 아님)",
     ["confirm", "start", "notice", "summary", "t1", "t2", "t3", "fin_na", "biz_na"], "6/16"),
    # P6·P7 은 --stage-all 로만 쓴다(기본 배정 순서에는 넣지 않는다 — 기존 P1~P5 배정이 바뀌지 않게). 승인 값 표(COMMITTEE_VALUES)의 기관만.
    ("P6", "5·6단계 완료(금리승인·출연금심의 실제 값)·7단계 이사회 대상·개최일", _PRE4 + ["fin_done", "biz_done", "board_open"], "6/16"),
    ("P7", "7단계 이사회 완료(이사회 자료 작성·제출·결재 승인 → 가결·완료, 개최일이 기준일 뒤면 자료 확정까지)",
     _PRE4 + ["fin_done", "biz_done", "board_open", "board_fill", "board_done"], "7/16"),
    # P8~P10 도 --stage-all 로만. 날짜·값은 기관 표(SUBMIT_PLAN·AFTER_PLAN)의 기관만 — 표에 없는 기관은 2번 묶음에서 멈춘다.
    ("P8", "제안서 작성 1~4단계 완료·제출 완료(팀장 사내 확인 결재 승인·기관 제출일), 결과 미등록", _P7 + _WRITE, "제안서 작성 4/4"),
    ("P9", "P8 + 결과발표·협약 및 사후 관리(AFTER_PLAN 표 값 — 서울교통공사는 협약 완료)", _P7 + _WRITE + ["w_after"], "제안서 작성 4/4 + 협약"),
    ("P10", "미참여 건 — 제안발표(PT) '대상 아님'만(다른 단계는 건드리지 않음)", ["pt_na"], "변화 없음(PT 대상 아님)"),
]
STAGE_ALL_ONLY = ("P6", "P7", "P8", "P9", "P10")
UNSUPPORTED = [
    ("제출 완료(표 밖 기관)", "P8·P9 는 기관 표 SUBMIT_PLAN 에 날짜(작성기한·공고 마감·제출일)가 있는 기관만 만든다 — 그 밖은 화면에서 진행"),
    ("탈락·종료", "기본 실행은 만들지 않는다 — 이미 있는 건을 끝내려면 --end lost|contracted|stop (메모·회의록 적재를 먼저 끝낸 뒤, 끝난 건은 메모를 못 쓴다)"),
]
# --end 종류 → (칸 또는 중단, 값). 중단은 결재 없이 영업팀장 한 번의 호출(POST .../prep/cancel, 버튼 cancel_prep).
END_CHECK = {"lost": ("RESULT", "LOST"), "contracted": ("CEREMONY", "DONE")}
END_LABEL = {"lost": "탈락", "contracted": "협약 완료", "stop": "중단", "void": "입찰 무산(유찰)"}
DEFAULT_LEAD = "5640327"
STOP_REASON = "공고 미참여, 차기 대비"
# --end void: 제출한 뒤 유찰로 끝난 건(팀장, 결재 없음 — POST .../prep/cancel, stop_kind SUBMIT_END·end_reason_cd BID_VOID '입찰 무산').
VOID_REASON = "입찰 무산(유찰), 결과 공고 기준"
VOID_BODY = {"stop_kind": "SUBMIT_END", "end_reason_cd": "BID_VOID"}
LABEL = {"confirm": "제안 확정", "start": "사전준비 시작(담당자 지정)", "notice": "2단계 공고 확인 완료",
         "summary": "3단계 기관 요약 작성·확정", "t1": "3단계 과제1 완료",
         "t2": "3단계 과제2 완료", "t3": "4단계 수익성 분석표 올림·확정본 지정", "fin_na": "5단계 금리승인 대상 아님",
         "biz_na": "6단계 출연금심의 대상 아님", "fin_done": "5단계 금리승인(대상·개최일·승인안·가결·완료)",
         "biz_done": "6단계 출연금심의(대상·개최일·승인안·가결·완료)", "board_open": "7단계 이사회 대상·개최일",
         "board_fill": "7단계 이사회 자료 작성·제출·결재 승인(확정)",
         "board_done": "7단계 이사회 완료(가결·자료 확인·4칸·완료)",
         "w_dates": "제안서 작성 1 담당자 및 마감일정(공고 마감일·작성기한)",
         "w_final": "제안서 작성 2 제안서 확정본(전산 담당 배정 결재 → 영업 작업 제출·팀장·부장 결재)",
         "w_docs": "제안서 작성 2 제출서류 목록·준비 체크",
         "w_appr": "제안서 작성 3 제안서 품의 자료·제출품의 2칸",
         "w_pt": "제안서 작성 4 제안발표(PT) 일시·장소 또는 대상 아님",
         "w_submit": "제안서 제출(팀장 사내 확인 결재 승인·기관 제출일)",
         "w_after": "협약 및 사후 관리(목표일·협약식 날짜 → 결과발표·우선협상·협약서·품의·사후 관리·협약식 — AFTER_PLAN 표)",
         "pt_na": "제안발표(PT) 대상 아님",
         "it_assign": "제안서 전산 담당 배정(결재 승인) → 작업함 작업 생성",
         "attach_fill": "단계별 샘플 첨부"}

# ── 5·6·7단계(위원회·이사회) 실제 값 — P6·P7 ─────────────────────────
# 승인 값은 inst_pack/<기관>.json 메모·이사회 메모에 적힌 위원회 결과와 같게 둔다(가산금리 %p, 출연금 억원).
# 표에 없는 기관은 위원회를 열지 않은(미참여) 기관이거나 값 근거가 없는 기관이라 진행하지 않는다.
# 기준금리(A)는 근거 자료가 없어 한 값으로 둔다 — 바꾸려면 BASE_RATE 만 고친다.
BASE_RATE = "2.50"
RATE_KIND, RATE_NOTE = "공금예금(요구불)", "가산금리는 위원회 승인값"
COMMITTEE_VALUES = {
    "국민연금공단": {"rate": "0.12", "amounts": [("협력사업비(3년 합계, 연 15억 균등)", "45")]},
    "한국도로교통공단": {"rate": "0.17", "amounts": [("협력사업비", "18"), ("교통안전 캠페인 공동사업", "2")]},
    "한국연구재단": {"rate": "0.15", "amounts": [("협력사업비(연구자 지원 프로그램 포함)", "22")]},
    "서울교통공사": {"rate": "0.11", "amounts": [("협력사업비(4년 합계, 연 10억 균등)", "40")]},
    "인천교통공사": {"rate": "0.16", "amounts": [("협력사업비", "15")]},
}
SHEET_NAME = {"FIN_COMMITTEE": "금리 승인안", "BIZ_COMMITTEE": "출연금 승인안"}   # inst_pack 메모 세트와 같은 이름
OP_STEP = {"fin_done": "FIN_COMMITTEE", "biz_done": "BIZ_COMMITTEE"}
BOARD_CELLS = ("BOARD_SECRETARIAT", "BOARD_AUDIT", "BOARD_MONITOR", "BOARD_COMPLIANCE")
STAGE_OPS = ("fin_done", "biz_done", "board_open", "board_fill", "board_done")
DEMO_DAY = "2026-12-23"
PACK_DIR = Path(__file__).resolve().parent / "inst_pack"
EV_STEP = {"FIN": "FIN_COMMITTEE", "BIZ": "BIZ_COMMITTEE", "BOARD": "BOARD"}
DATE_KEY = {"FIN": "FIN_COMMITTEE", "BIZ": "BIZ_COMMITTEE", "BOARD": "BOARD"}
_PACK_CACHE: dict = {}


def _utf8() -> None:
    for s in (sys.stdout, sys.stderr):
        try:
            s.reconfigure(encoding="utf-8")
        except Exception:
            pass


class Api:
    def __init__(self, base: str, emp: str, extra=None):
        self.base, self.emp, self.extra = base.rstrip("/"), emp, dict(extra or {})

    def call(self, method, path, body=None, screen="bid_board", button="refresh", files=None, more=None):
        """(상태코드, dict). 연결 실패는 (0, {}). more = 이 호출에만 더할 머리글(작업함 X-User-Id 등)."""
        headers = {"X-Emp-No": self.emp, "X-Screen-Id": screen, "X-Button-Id": button, **self.extra, **(more or {})}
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


# ── 기관 요약 양식(T1 완료의 전제: 양식 INST_SUMMARY 확정) ─────────────────
# 서버: GET/POST/PUT /bidcases/{bid}/prep/forms/INST_SUMMARY[/prefill|/draft|/confirm], 화면 prep_form,
# 버튼 form_prefill·form_save·form_confirm(허용 목록 밖이면 400 UI_ID_REQUIRED). 모든 쓰기 본문에 base_ver(직전에 본 판 번호).
# 순서: 원본에서 사실 칸(기관명·기관장 등) 채움(prefill) → 필수 편집 칸 저장(draft) → 확정(confirm).
# 필수 편집 칸은 bid_kind(공고명)·overview(추진 배경 목록). 나머지는 보기 좋게 채운다. 값은 모두 가상의 기관 설명이다.
SUMMARY_FIELDS = {
    "bid_kind": {"val": "금고 지정 입찰(일반회계·특별회계 통합 운영)", "note": ""},
    "head_title": {"val": "기관장", "note": ""},
    "budget": {"val": "연 약 1조 2천억 원 규모", "note": ""},
    "staff": {"val": "약 1,200명", "note": ""},
    "supervisor": {"val": "관할 주무 부처", "note": ""},
    "address": {"val": "서울특별시 중구 소재 본사", "note": ""},
    "org_note": {"val": "본부 5개 부서와 지역 지사 체제로 운영하며 재무 부서가 자금 운용을 총괄", "note": ""},
}
SUMMARY_LISTS = {
    "overview": ["현 금고 약정 기간이 만료되어 차기 금고 지정 입찰 공고 예정",
                 "예산 규모 확대에 따라 자금 관리 안정성과 수익성 요구가 높아짐",
                 "디지털 수납·자금 관리 서비스 고도화 요구 증가"],
    "competition": ["타 시중은행이 전담 인력과 우대 금리를 앞세워 제안 준비 중",
                    "수납 편의와 시스템 연계 역량을 중점 제안"],
    "effect": ["안정적 공공 자금 예수금 확보", "수납·지급 업무 연계를 통한 거래 기반 확대"],
}


DEMO_HEAD_NAME = "기관장(시연 입력)"   # 기관 정보에 기관장 이름이 없을 때만 넣는 가상 표시값


def _missing_keys(r2) -> list:
    """FORM_INCOMPLETE(missing_keys)·FORM_STALE(stale_keys)의 칸 목록."""
    if not isinstance(r2, dict):
        return []
    det = r2.get("detail") if isinstance(r2.get("detail"), dict) else r2
    return list(det.get("missing_keys") or det.get("stale_keys") or [])


def _fill_head_name(api: Api, inst_id) -> bool:
    """기관장 이름(head_name 의 원본)이 없는 기관에 시연용 기관장을 등록한다. 서버: POST /institutions/{id}/heads
    (영업 역할, 현 기관장이 없으면 바로 확정 201). 이미 값이 있는 기관에는 부르지 않는다(호출자가 FORM_INCOMPLETE 일 때만 부름)."""
    body = {"name": DEMO_HEAD_NAME, "position": "기관장",
            "source": {"kind": "OTHER", "title": "시연 입력", "url": "https://example.com/demo",
                       "checked_on": date.today().isoformat()}}
    st, _r = api.call("POST", f"/institutions/{inst_id}/heads", body, "head_card", "head_add")
    return st == 201


def run_summary(api: Api, bid: str, inst_id=None):
    """(성공 여부, 설명, 이미 확정 여부). 확정돼 있으면 아무것도 쓰지 않는다.
    확정이 FORM_INCOMPLETE(head_name 비어 있음)로 막히면 inst_id 가 있을 때 시연 기관장을 등록하고 한 번 더 채워 확정한다."""
    path = f"/bidcases/{bid}/prep/forms/INST_SUMMARY"
    st, v = api.call("GET", path, None, "prep_form", "form_open")
    if st != 200 or not isinstance(v, dict):
        return False, "양식 조회 실패: " + why(st, v), False
    if v.get("confirmed"):
        return True, "이미 확정됨", True
    ver = v.get("cur_ver") or 0
    filled = False
    for _round in (1, 2):
        st, r = api.call("POST", path + "/prefill", {"base_ver": ver}, "prep_form", "form_prefill")
        if st >= 300 or not isinstance(r, dict):
            return False, "원본 채우기 실패: " + why(st, r), False
        body = {"base_ver": r.get("cur_ver") or 0, "fields": SUMMARY_FIELDS, "lists": SUMMARY_LISTS}
        st, r = api.call("PUT", path + "/draft", body, "prep_form", "form_save")
        if st >= 300 or not isinstance(r, dict):
            return False, "저장 실패: " + why(st, r), False
        ver = r.get("cur_ver") or 0
        st, r2 = api.call("POST", path + "/confirm", {"base_ver": ver}, "prep_form", "form_confirm")
        if st < 300:
            return True, "필수 칸 시연값으로 채움: head_name" if filled else "ok", False
        keys = _missing_keys(r2)
        if _round == 1 and inst_id and st == 409 and "head_name" in keys and "FORM_INCOMPLETE" in why(st, r2):
            if not _fill_head_name(api, inst_id):
                return False, "확정 실패: " + why(st, r2) + " 칸=head_name (시연 기관장 등록도 실패)", False
            filled = True
            continue   # 원본이 바뀌었으니 prefill 부터 다시
        extra = " 칸=" + ",".join(str(k) for k in keys)[:80] if keys else ""
        return False, "확정 실패: " + why(st, r2) + extra, False
    return False, "확정 실패", False


# ── 5·6·7단계(위원회·이사회) — P6·P7 ─────────────────────────────────
# 서버(PrepStageController·PrepPlanController·PrepCmtSheetService·BoardMaterialController): 모든 쓰기는 활성 담당자(--emp)만,
# 화면 prep_detail + 끝점마다 정해진 버튼(hold_target·plan_set·sheet_save·result_save·stage_next·mat_check·dash_check), 본문 base_rev = 화면이 본 개정.
# 위원회 [다음] 완료 조건 = 개최일(날짜, '미정'은 아님) + 승인안 값(금리: A·B 모두 적힌 줄, 출연금: 금액 줄). 결과 등록은 선택이지만 가결로 남긴다.
# 이사회 [다음] 완료 조건 = 개최일 + 확정 자료 확인(mat-check) + 자료 의결 결과(가결) + 이사회 4칸 모두 완료.

def pack_dates(name):
    """inst_pack/<기관>.json 의 일정(events) 중 위원회·이사회 날짜 {단계: 날짜}. 이름이 같은 파일이 없으면 {}. 읽기만 한다."""
    if name in _PACK_CACHE:
        return _PACK_CACHE[name]
    out = {}
    for f in sorted(PACK_DIR.glob("*.json")) if PACK_DIR.is_dir() else []:
        try:
            p = json.loads(f.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if isinstance(p, dict) and (p.get("name_ko") or "").strip() == (name or "").strip():
            for e in p.get("events") or []:
                if isinstance(e, dict) and e.get("event") in EV_STEP and e.get("date"):
                    out[EV_STEP[e["event"]]] = e["date"]
            break
    _PACK_CACHE[name] = out
    return out


def values_for(name):
    if not name:
        return None
    if name in COMMITTEE_VALUES:
        return COMMITTEE_VALUES[name]
    return next((v for k, v in COMMITTEE_VALUES.items() if k in name), None)


def stage_of(api: Api, bid: str, step: str):
    """(그 단계 상세 dict 또는 None, 상세 전체 dict). GET .../prep 의 stages.{단계}."""
    st, d = api.call("GET", f"/bidcases/{bid}/prep", None, "prep_detail", "refresh")
    if st != 200 or not isinstance(d, dict):
        return None, {}
    s = (d.get("stages") or {}).get(step)
    return (s if isinstance(s, dict) else None), d


def stage_state(api: Api, bid: str, step: str):
    s, _ = stage_of(api, bid, step)
    return (s or {}).get("state")


def set_plan_date(api: Api, bid: str, step: str, day: str):
    """개최일 저장(PUT .../plan-dates/{단계}, prep_detail/plan_set). base_rev 는 GET .../plan-dates 의 그 단계 rev_no."""
    st, pl = api.call("GET", f"/bidcases/{bid}/prep/plan-dates", None, "prep_detail", "plan_open")
    if st != 200 or not isinstance(pl, dict):
        return False, "개최일 읽기 실패: " + why(st, pl)
    cur = next((x for x in pl.get("steps") or [] if isinstance(x, dict) and x.get("step_cd") == step), {})
    st, r = api.call("PUT", f"/bidcases/{bid}/prep/plan-dates/{step}",
                     {"plan_date": day, "tbd": False, "base_rev": cur.get("rev_no") or 0}, "prep_detail", "plan_set")
    return st < 300, (why(st, r) if st >= 300 else "ok")


def ensure_target(api: Api, bid: str, step: str, sv: dict):
    """(성공, 설명, 새로 함). 개최 여부가 TARGET 이 아니면 대상으로 바꾼다(대상 아님 → 대상은 늘 가능, 이사회는 건 상태 IN_PROGRESS 일 때만)."""
    if sv.get("hold_cd") == "TARGET":
        return True, "ok", False
    st, r = api.call("PUT", f"/bidcases/{bid}/prep/stages/{step}/hold", {"hold_cd": "TARGET", "base_rev": sv.get("rev") or 0},
                     "prep_detail", "hold_target")
    return st < 300, ("개최 여부(대상) 저장 실패: " + why(st, r)) if st >= 300 else "ok", st < 300


def ensure_date(api: Api, ctx: dict, step: str, sv: dict):
    """(날짜 또는 None, 설명, 새로 함). 이미 날짜가 있으면 그대로 쓴다(--dates 로 다른 날을 지정했을 때만 바꾼다).
    없으면 --dates → inst_pack 일정 순으로 찾는다. inst_pack 이 일정(행사)을 먼저 적재했다면 개최일은 이미 있다."""
    mt = sv.get("meeting") or {}
    cur = (mt.get("date") or "")[:10] or None   # 날짜 부분만 비교·판정에 쓴다
    want = (ctx.get("dates") or {}).get(step) or (None if cur else pack_dates(ctx.get("name")).get(step))
    if want and want != cur:
        ok, msg = set_plan_date(api, ctx["bid"], step, want)
        if not ok:
            return None, "개최일 저장 실패: " + msg, False
        return want, "ok", True
    if cur:
        return cur, "ok", False
    return None, "개최일이 없음 — inst_pack 일정 적재 또는 --dates 로 지정", False


def sheet_ready(kind_rate: bool, sh: dict) -> bool:
    for r in sh.get("rows") or []:
        if kind_rate and r.get("base_rate") and r.get("add_rate"):
            return True
        if not kind_rate and r.get("amount"):
            return True
    return False


def ensure_sheet(api: Api, bid: str, step: str, sv: dict, vals: dict):
    """(성공, 설명, 새로 함). inst_pack 이 만든 같은 이름 세트가 있으면 그 세트에 값을 채우고(PUT), 없으면 새로 만든다(POST).
    이미 값이 있는 세트(누가 화면에서 적은 값)는 덮어쓰지 않는다."""
    rate = step == "FIN_COMMITTEE"
    sets = [s for s in sv.get("sheets") or [] if isinstance(s, dict)]
    if any(sheet_ready(rate, s) for s in sets):
        return True, "승인안 값 이미 있음", False
    if rate:
        rows = [{"kind": RATE_KIND, "base_rate": BASE_RATE, "add_rate": vals["rate"], "note": RATE_NOTE}]
    else:
        rows = [{"kind": k, "amount": a} for k, a in vals["amounts"]]
    name = SHEET_NAME[step]
    have = next((s for s in sets if s.get("set_name") == name), None)
    base = f"/bidcases/{bid}/prep/stages/{step}/sheets"
    if have:
        seen = max([m.get("memo_no") or 0 for m in have.get("memos") or [] if isinstance(m, dict)] or [0])
        st, r = api.call("PUT", f"{base}/{have.get('set_no')}",
                         {"set_name": name, "rows": rows, "base_rev": have.get("rev") or 1, "seen_memo_no": int(seen)},
                         "prep_detail", "sheet_save")
    else:
        st, r = api.call("POST", base, {"set_name": name, "rows": rows}, "prep_detail", "sheet_save")
    return st < 300, ("승인안 저장 실패: " + why(st, r)) if st >= 300 else "ok", st < 300


def run_committee(api: Api, ctx: dict, op: str):
    """fin_done·biz_done — (성공, 설명, 건너뜀). 순서: 대상 → 개최일 → 승인안 값 → (개최일 ≤ 기준일일 때만) 가결 → [다음]."""
    step = OP_STEP[op]
    bid = ctx["bid"]
    vals = values_for(ctx.get("name"))
    if not vals:
        return False, "승인 값 표(COMMITTEE_VALUES)에 없는 기관 — 위원회를 열지 않은(미참여) 기관일 수 있어 진행하지 않음", False
    sv, _ = stage_of(api, bid, step)
    if sv is None:
        return False, "단계 정보를 읽지 못함", False
    if sv.get("state") == "DONE":
        return True, "이미 완료", True
    did = []
    ok, msg, new = ensure_target(api, bid, step, sv)
    if not ok:
        return False, msg, False
    if new:
        did.append("대상")
        sv, _ = stage_of(api, bid, step)
    day, msg, new = ensure_date(api, ctx, step, sv or {})
    if not day:
        return False, msg, False
    if new:
        did.append("개최일 " + day)
        sv, _ = stage_of(api, bid, step)
    ok, msg, new = ensure_sheet(api, bid, step, sv or {}, vals)
    if not ok:
        return False, msg, False
    if new:
        did.append("승인안 값")
    as_of = ctx.get("as_of") or DEMO_DAY
    if day > as_of:   # 아직 열리지 않은 위원회 — 진행 중(예정)으로 둔다
        return True, ", ".join(did + [f"개최일 {day} 이 기준일 {as_of} 뒤라 진행 중으로 둠"]), not did
    if step == "BIZ_COMMITTEE" and stage_state(api, bid, "FIN_COMMITTEE") not in ("DONE", "NA"):
        warn = " — 주의: 개최일이 기준일 이전인데 미완료라 일정 위반으로 보일 수 있음" if day < as_of else ""
        return True, ", ".join(did + ["금리승인이 끝나지 않아 완료하지 않음" + warn]), not did
    sv, _ = stage_of(api, bid, step)
    if not ((sv or {}).get("result") or {}).get("result_cd"):
        st, r = api.call("PUT", f"/bidcases/{bid}/prep/stages/{step}/result", {"result_cd": "PASSED", "base_rev": (sv or {}).get("rev") or 0},
                         "prep_detail", "result_save")
        if st >= 300:
            return False, "결과(가결) 저장 실패: " + why(st, r), False
        did.append("가결")
        sv, _ = stage_of(api, bid, step)
    st, r = api.call("POST", f"/bidcases/{bid}/prep/stages/{step}/done", {"base_rev": (sv or {}).get("rev") or 0}, "prep_detail", "stage_next")
    if st >= 300:
        det = r.get("detail") if isinstance(r, dict) and isinstance(r.get("detail"), dict) else (r if isinstance(r, dict) else {})
        extra = (" 구획=" + ",".join(det.get("open_sections") or [])) if det.get("open_sections") else ""
        return False, "완료([다음]) 실패: " + why(st, r) + extra, False
    did.append("완료")
    return True, ", ".join(did), False


def run_board_open(api: Api, ctx: dict):
    """board_open — 이사회 대상·개최일만. 개최일이 기준일 이전인데 이사회가 끝나지 않았으면 경고를 붙인다(일정 위반으로 보일 수 있음)."""
    bid = ctx["bid"]
    sv, _ = stage_of(api, bid, "BOARD")
    if sv is None:
        return False, "단계 정보를 읽지 못함", False
    if sv.get("state") == "DONE":
        return True, "이미 완료", True
    did = []
    ok, msg, new = ensure_target(api, bid, "BOARD", sv)
    if not ok:
        return False, msg, False
    if new:
        did.append("대상")
        sv, _ = stage_of(api, bid, "BOARD")
    day, msg, new = ensure_date(api, ctx, "BOARD", sv or {})
    if not day:
        return False, msg, False
    if new:
        did.append("개최일 " + day)
    as_of = ctx.get("as_of") or DEMO_DAY
    if day < as_of:
        did.append(f"주의: 이사회 개최일 {day} 이 기준일 {as_of} 이전인데 이사회가 끝나지 않음 — P7(자료 작성·결재 승인·완료) 필요")
    return True, ", ".join(did) or "이미 대상·개최일 있음", not [d for d in did if not d.startswith("주의")]


# ── 7단계 이사회 자료(board_fill) ─────────────────────────────────────
# 서버(BoardMaterialController·BoardMaterialService·ApprovalLineController): 만들기·저장·제출은 담당자(--emp)만, 화면·버튼 식별자 필수
# (board_list/create, board_write/save_version, board_write/submit). 저장 검증은 엑셀 연결(mapped) 칸 = 숫자(정수 13·소수 2자리),
# 칸 100자, 개인정보 거부, 양식에 있는 표·칸만. 승인은 결재선 결재자가 POST /approval-requests/{id}/decide(approvals_inbox/approve).
# 값(억원): 출연금 = COMMITTEE_VALUES 금액 합, 예비비 = 출연금의 10%, 전산 = max(2, 출연금의 8%). 기간 = 금액 이름의 'N년 합계'(없으면 4년).
# 협력사업비는 사업초기~(기간-1)년차에 균등 분납, 예비비는 1~기간년차 균등. 수익·비용은 연 출연 부담의 2배 규모 수익 구조로 만든 값이다.
BOARD_TAX = 0.264          # 표 C-5 '법인세(26.4%)'와 같은 율
BOARD_DISCOUNT = 1.033     # 현재가치 할인(연 3.3%)
BOARD_GROW = (1.00, 1.03, 1.06, 1.08)
BOARD_SUBMIT = "BOARD_SUBMIT"
BOARD_COMMENT = "검토 완료"


def _r2(x: float) -> float:
    v = round(x + 0.0, 2)
    return 0.0 if abs(v) < 0.005 else v


def _num(x: float) -> str:
    return f"{_r2(x):.2f}"


def _irr(flows):
    def npv(r):
        return sum(v / (1 + r) ** i for i, v in enumerate(flows))
    lo, hi = -0.9, 5.0
    if npv(lo) * npv(hi) > 0:
        return None
    for _ in range(200):
        mid = (lo + hi) / 2
        if npv(lo) * npv(mid) <= 0:
            hi = mid
        else:
            lo = mid
    return (lo + hi) / 2


def board_model(vals: dict) -> dict:
    """이사회 자료 표 값(억원). 열 = [사업초기, 1~4년차]. 모든 합·차는 반올림한 값으로 계산해 표끼리 맞는다."""
    amounts = [(k, float(a)) for k, a in vals["amounts"]]
    dsum = _r2(sum(a for _, a in amounts))
    years = 4
    for k, _ in amounts:
        mt = re.search(r"(\d)년 합계", k)
        if mt:
            years = max(1, min(4, int(mt.group(1))))
    res = _r2(dsum * 0.1)
    it = round(max(2.0, dsum * 0.08), 1)
    kk = (dsum + res) / years * 2.0
    don = [0.0] * 5
    rsv = [0.0] * 5
    pay = [t for t in range(0, years)]                 # 협력사업비 분납 열(사업초기~기간-1)
    for t in pay:
        don[t] = _r2(dsum / years)
    don[pay[0]] = _r2(dsum - sum(don[t] for t in pay[1:]))
    for t in range(1, years + 1):
        rsv[t] = _r2(res / years)
    rsv[years] = _r2(res - sum(rsv[t] for t in range(1, years)))
    rows = {k: [0.0] * 5 for k in ("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l")}
    rows["h"][0] = _r2(kk * 0.05)
    rows["k"][0] = _r2(it * 0.6)
    for t in range(1, years + 1):
        g = BOARD_GROW[t - 1]
        for key, w in (("a", 0.46), ("b", 0.18), ("c", 0.14), ("d", 0.05), ("e", 0.09), ("f", 0.05), ("g", 0.03),
                       ("h", 0.20), ("j", 0.04), ("l", 0.05)):
            rows[key][t] = _r2(kk * w * g)
        rows["i"][t] = _r2(kk * 0.06)
        rows["k"][t] = _r2(it * 0.4 / years)
    rows["k"][years] = _r2(it - sum(rows["k"][t] for t in range(0, years)))
    col = lambda f: [_r2(f(t)) for t in range(5)]
    s1 = col(lambda t: rows["a"][t] + rows["b"][t] + rows["c"][t] + rows["d"][t])
    s2 = col(lambda t: rows["e"][t])
    s3 = col(lambda t: rows["f"][t] + rows["g"][t])
    rev = col(lambda t: s1[t] + s2[t] + s3[t])
    s4 = col(lambda t: rows["h"][t] + rows["i"][t] + rows["j"][t])
    s5 = col(lambda t: rows["k"][t] + rows["l"][t])
    cost = col(lambda t: s4[t] + s5[t])
    op = col(lambda t: rev[t] - cost[t])
    pre = col(lambda t: op[t] - don[t] - rsv[t])
    tax = col(lambda t: max(pre[t], 0) * BOARD_TAX)
    aft = col(lambda t: pre[t] - tax[t])
    npv = col(lambda t: aft[t] / BOARD_DISCOUNT ** t)
    pv = lambda xs: col(lambda t: xs[t] / BOARD_DISCOUNT ** t)
    rev_pv, cost_pv = pv(rev), pv(cost)
    op_pv = col(lambda t: rev_pv[t] - cost_pv[t])
    dr_pv = pv([don[t] + rsv[t] for t in range(5)])
    unrec, cum = [], 0.0
    for t in range(5):
        cum += op_pv[t] - dr_pv[t]
        unrec.append(_r2(max(0.0, -cum)))
    tot = lambda xs: _r2(sum(xs))
    withsum = lambda xs: list(xs) + [tot(xs)]
    c5 = [rows["a"], rows["b"], rows["c"], rows["d"], s1, rows["e"], s2, rows["f"], rows["g"], s3, rev,
          rows["h"], rows["i"], rows["j"], s4, rows["k"], rows["l"], s5, cost, op, don, rsv, pre, tax, aft]
    c2 = [rev, cost, op, col(lambda t: don[t] + rsv[t]), pre, tax, aft, npv]
    c3 = [rev_pv, cost_pv, op_pv, dr_pv]
    pre_pv = _r2(tot(op_pv) - tot(dr_pv))
    net_pv = tot(npv)
    # 투자적정성: 회수기간(명목 세후 누적이 0 이상이 되는 해, 직선 보간)·NPV·IRR
    payback, run = None, 0.0
    for t in range(5):
        prev = run
        run += aft[t]
        if t > 0 and prev < 0 <= run and aft[t] > 0:
            payback = (t - 1) + (-prev) / aft[t]
            break
    irr = _irr(aft)
    return {
        "inst_total": [dsum, res, it, _r2(dsum + res + it)],
        "b_nom": [tot(rev), tot(cost), tot(op), _r2(dsum + res), tot(pre), tot(tax), tot(aft)], "b_nom_sub": res,
        "b_pv": [tot(rev_pv), tot(cost_pv), tot(op_pv), tot(dr_pv), pre_pv, _r2(pre_pv - net_pv), net_pv],
        "b_pv_sub": tot(pv(rsv)),
        "c2": [withsum(r) for r in c2],
        "c3": [withsum(r) for r in c3] + [list(unrec) + [0.0]],
        "c5": [withsum(r) for r in c5],
        "c4": {"payback": None if payback is None else round(payback, 1), "npv": net_pv,
               "irr": None if irr is None else round(irr * 100, 1)},
        "years": years, "donation": dsum,
    }


def board_note(vals: dict, model: dict) -> str:
    return (f"협력사업비 {model['donation']:g}억원({model['years']}년), 공금예금 가산금리 {vals['rate']}%p"
            f"(기준금리 {BASE_RATE}%) — 금리승인·출연금심의 승인값 반영")[:200]


def _mapped_cells(row):
    return [c for c in row if isinstance(c, dict) and c.get("mapped") and c.get("key")]


def _row_label(row) -> str:
    return " ".join(str(c.get("text") or "") for c in row if isinstance(c, dict) and not c.get("mapped") and not c.get("header"))


def _fill_grid(rows, grid, width):
    """값 행(연결 칸이 있는 행)이 grid 줄 수와 같고 행마다 연결 칸이 width 개일 때만 순서대로 채운다. 아니면 None."""
    data = [r for r in rows if _mapped_cells(r)]
    if len(data) != len(grid) or any(len(_mapped_cells(r)) != width for r in data):
        return None
    cells = {}
    for r, vals in zip(data, grid):
        for c, v in zip(_mapped_cells(r), vals):
            cells[c["key"]] = _num(v)
    return cells


def board_tables(form: dict, model: dict, inst_name: str):
    """양식 구조(GET /board-materials/{id} 의 form)에 맞춰 저장 본문 tables 를 만든다. (tables, 모양이 달라 비운 표 ref 목록)."""
    out, skipped = [], []
    for t in form.get("tables") or []:
        if not isinstance(t, dict):
            continue
        ref = t.get("ref") or t.get("id")
        rows = [r for r in t.get("rows") or [] if isinstance(r, list)]
        cells = None
        if ref == "A":
            cells, nums = {}, 0
            tot = model["inst_total"]
            for r in rows:
                for c in r:
                    if isinstance(c, dict) and c.get("input") and not c.get("mapped") and not c.get("header") \
                            and c.get("key") and (c.get("rowspan") or 1) >= 2:
                        cells[c["key"]] = (inst_name or "")[:100]   # 기관명(여러 줄을 묶은 직접 입력 칸)
                m = _mapped_cells(r)
                if len(m) != 1:
                    continue
                lab = _row_label(r)
                v = tot[3] if "합계" in lab else tot[0] if "출연" in lab else tot[1] if "예비" in lab else tot[2] if "전산" in lab else None
                if v is not None:
                    cells[m[0]["key"]] = _num(v)
                    nums += 1
            if not nums:
                cells = None
        elif ref == "B":
            cells = {}
            for r in rows:
                m = _mapped_cells(r)
                lab = _row_label(r)
                key = "b_nom" if "명목" in lab else "b_pv" if "현재" in lab else None
                if not key or len(m) != 7:
                    continue
                for c, v in zip(m, model[key]):
                    cells[c["key"]] = _num(v)
                    if c.get("paren") and c.get("sub_key"):
                        cells[c["sub_key"]] = _num(model[key + "_sub"])
            cells = cells or None
        elif ref == "C-2":
            cells = _fill_grid(rows, model["c2"], 6)
        elif ref == "C-3":
            cells = _fill_grid(rows, model["c3"], 6)
        elif ref == "C-5":
            cells = _fill_grid(rows, model["c5"], 6)
        elif ref == "C-4":
            cells = {}
            c4 = model["c4"]
            for r in rows:
                m = _mapped_cells(r)
                if not m:
                    continue
                lab = _row_label(r)
                v = c4["payback"] if "회수" in lab else c4["npv"] if ("NPV" in lab or "순현재" in lab) else \
                    c4["irr"] if ("IRR" in lab or "내부수익" in lab) else None
                if v is not None:
                    cells[m[0]["key"]] = f"{v:.1f}" if "NPV" not in lab and "순현재" not in lab else _num(v)
            cells = cells or None
        else:
            skipped.append(str(ref))
            continue
        if cells:
            out.append({"ref": ref, "cells": cells})
        else:
            skipped.append(str(ref))
    return out, skipped


def _snap_has_donation(m: dict, model: dict) -> bool:
    """현재 버전의 표 A 출연금 칸이 이미 이 값이면 True(다시 저장하지 않는다)."""
    snap = m.get("snapshot") if isinstance(m.get("snapshot"), dict) else {}
    form = m.get("form") if isinstance(m.get("form"), dict) else {}
    key = None
    for t in form.get("tables") or []:
        if isinstance(t, dict) and (t.get("ref") or t.get("id")) == "A":
            for r in t.get("rows") or []:
                mc = _mapped_cells(r) if isinstance(r, list) else []
                lab = _row_label(r) if isinstance(r, list) else ""
                if len(mc) == 1 and "출연" in lab and "합계" not in lab:
                    key = mc[0]["key"]
                    break
    if not key:
        return False
    for t in snap.get("tables") or []:
        if isinstance(t, dict) and t.get("ref") == "A":
            try:
                return abs(float(str((t.get("cells") or {}).get(key) or "x").replace(",", "")) - model["donation"]) < 0.005
            except ValueError:
                return False
    return False


def run_board_fill(api: Api, ctx: dict):
    """board_fill — (성공, 설명, 건너뜀). 이사회 자료가 없으면 만들고, 작성 중(PREP·DRAFT)이면 값 저장(출연금이 이미 같으면 그대로) → 제출,
    결재 중(SUBMITTED)이면 그 요청을, 결재선 결재자(보통 --lead 영업팀장)가 실제 승인 API 로 승인한다. 확정(CONFIRMED)이면 건너뛴다."""
    bid = ctx["bid"]
    vals = values_for(ctx.get("name"))
    if not vals:
        return False, "승인 값 표(COMMITTEE_VALUES)에 없는 기관 — 이사회 자료 값을 만들지 않음", False
    sv, _ = stage_of(api, bid, "BOARD")
    if sv is None:
        return False, "단계 정보를 읽지 못함", False
    if sv.get("state") == "DONE":
        return True, "이미 완료", True
    if sv.get("hold_cd") != "TARGET":
        return False, "이사회가 대상이 아님(board_open 먼저)", False
    did = []
    st, oc = api.call("GET", f"/board-materials/of-case?bid_case_id={bid}", None, "prep_detail", "board_view")
    if st != 200 or not isinstance(oc, dict):
        return False, "이사회 자료 찾기 실패: " + why(st, oc), False
    mid = oc.get("material_id")
    if mid is None:
        year = int((ctx.get("as_of") or DEMO_DAY)[:4])
        st, r = api.call("POST", "/board-materials", {"bid_case_id": bid, "year": year}, "board_list", "create")
        det = (r.get("detail") if isinstance(r.get("detail"), dict) else r) if isinstance(r, dict) else {}
        if st == 409 and det.get("material_id") is not None:
            mid = det.get("material_id")
        elif st >= 300 or not isinstance(r, dict) or r.get("material_id") is None:
            return False, "이사회 자료 만들기 실패: " + why(st, r), False
        else:
            mid = r.get("material_id")
            did.append("자료 만듦")
    st, m = api.call("GET", f"/board-materials/{mid}", None, "prep_detail", "board_view")
    if st != 200 or not isinstance(m, dict):
        return False, "이사회 자료 읽기 실패: " + why(st, m), False
    status = m.get("status_cd")
    if status == "CONFIRMED":
        return True, "이미 확정", not did
    req = None
    if status in ("PREP", "DRAFT"):
        model = board_model(vals)
        if not _snap_has_donation(m, model):
            tables, skipped = board_tables(m.get("form") or {}, model, ctx.get("name") or "")
            if not tables:
                return False, "양식에서 채울 표를 찾지 못함(양식 모양이 기본과 다름)", False
            body = {"base_snap_no": int(m.get("current_snap") or 0), "note": board_note(vals, model), "tables": tables}
            st, r = api.call("POST", f"/board-materials/{mid}/snapshots", body, "board_write", "save_version")
            if st >= 300:
                det = (r.get("detail") if isinstance(r.get("detail"), dict) else r) if isinstance(r, dict) else {}
                where = ",".join(f"{c.get('ref')}.{c.get('key')}" for c in det.get("cells") or [] if isinstance(c, dict))[:120]
                return False, "이사회 자료 값 저장 실패: " + why(st, r) + (f" 칸={where}" if where else ""), False
            did.append("값 저장" + (f"(양식 모양이 달라 비운 표: {','.join(skipped)})" if skipped else ""))
            st, m = api.call("GET", f"/board-materials/{mid}", None, "prep_detail", "board_view")
            if st != 200 or not isinstance(m, dict):
                return False, "이사회 자료 다시 읽기 실패: " + why(st, m), False
        st, req = api.call("POST", f"/board-materials/{mid}/submit", {"snap_no": int(m.get("current_snap") or 0)},
                           "board_write", "submit")
        if st >= 300 or not isinstance(req, dict) or req.get("req_id") is None:
            return False, ", ".join(did + ["제출 실패: " + why(st, req)]), False
        did.append("제출")
    elif status == "SUBMITTED":
        st, mine = api.call("GET", "/approval-requests?box=mine", None, "approvals_mine", "refresh")
        items = mine.get("items") if st == 200 and isinstance(mine, dict) else None
        req = next((x for x in items or [] if isinstance(x, dict) and x.get("req_type") == BOARD_SUBMIT
                    and x.get("status") == "PENDING"
                    and str((x.get("payload") or {}).get("material_id")) == str(mid)), None)
        if req is None:
            return False, "결재 중인데 이 계정이 올린 제출 요청을 찾지 못함(다른 담당자가 제출했으면 그 사번으로 --emp)", False
    else:
        return False, f"이사회 자료 상태를 알 수 없음({status})", False
    approver = next((s.get("approver_emp_no") for s in req.get("steps") or []
                     if isinstance(s, dict) and s.get("status") == "PENDING"), None)
    lead = ctx.get("lead") or DEFAULT_LEAD
    who = approver or lead
    mk = ctx.get("mk_api")
    if mk is None:
        return False, ", ".join(did + ["승인 계정을 만들 수 없음"]), False
    st, r = mk(who).call("POST", f"/approval-requests/{req.get('req_id')}/decide",
                         {"decision": "APPROVE", "comment": BOARD_COMMENT}, "approvals_inbox", "approve")
    if st >= 300:
        return False, ", ".join(did + [f"결재 승인({who}) 실패: " + why(st, r)]), False
    did.append(f"결재 승인({who}" + ("" if who == lead else f" — 결재선 결재자, --lead {lead} 와 다름") + ")")
    return True, ", ".join(did), False


def run_board_done(api: Api, ctx: dict):
    """board_done — 이사회 자료가 결재로 확정(CONFIRMED)된 뒤에만: 자료 의결 결과 가결 → 자료 확인(mat-check) → 4칸 완료 → [다음].
    이사회 개최일이 --as-of 보다 뒤면 완료하지 않는다(자료 확정까지). 자료가 없거나 확정 전이면 멈춘다(board_fill 먼저)."""
    bid = ctx["bid"]
    sv, _ = stage_of(api, bid, "BOARD")
    if sv is None:
        return False, "단계 정보를 읽지 못함", False
    if sv.get("state") == "DONE":
        return True, "이미 완료", True
    day = ((sv.get("meeting") or {}).get("date") or "")[:10]
    as_of = ctx.get("as_of") or DEMO_DAY
    if day and day > as_of:
        return True, f"이사회 개최일 {day} 이 기준일 {as_of} 뒤라 완료하지 않음(자료 확정까지)", True
    for s in ("FIN_COMMITTEE", "BIZ_COMMITTEE"):
        if stage_state(api, bid, s) not in ("DONE", "NA"):
            return False, "금리승인·출연금심의가 끝나지 않아 이사회를 완료하지 않음", False
    if sv.get("hold_cd") != "TARGET":
        return False, "이사회가 대상이 아님(board_open 먼저)", False
    st, oc = api.call("GET", f"/board-materials/of-case?bid_case_id={bid}", None, "prep_detail", "board_view")
    mid = oc.get("material_id") if st == 200 and isinstance(oc, dict) else None
    if mid is None:
        return False, "이사회 자료가 없음 — 화면 '이사회 자료 작성'에서 값 저장·제출 → 영업팀장 결재 승인 뒤 다시 실행", False
    st, m = api.call("GET", f"/board-materials/{mid}", None, "prep_detail", "board_view")
    if st != 200 or not isinstance(m, dict):
        return False, "이사회 자료 읽기 실패: " + why(st, m), False
    if m.get("status_cd") != "CONFIRMED":
        return False, (f"이사회 자료가 아직 확정 전(상태 {m.get('status_name') or m.get('status_cd')}) — 화면에서 값 저장·제출 → "
                       "영업팀장 결재 승인 뒤 다시 실행"), False
    did = []
    if m.get("result_cd") not in ("PASSED", "REJECTED"):
        st, r = api.call("POST", f"/board-materials/{mid}/result", {"result": "PASSED"}, "board_write", "result_save")
        if st >= 300:
            return False, "이사회 의결 결과(가결) 저장 실패: " + why(st, r), False
        did.append("가결")
        st, m = api.call("GET", f"/board-materials/{mid}", None, "prep_detail", "board_view")
        m = m if isinstance(m, dict) else {}
    sv, _ = stage_of(api, bid, "BOARD")
    if not ((sv or {}).get("sections") or {}).get("mat_check"):
        st, r = api.call("PUT", f"/bidcases/{bid}/prep/stages/BOARD/mat-check",
                         {"material_id": mid, "snap_no": m.get("current_snap"), "base_rev": (sv or {}).get("rev") or 0},
                         "prep_detail", "mat_check")
        if st >= 300:
            return False, "이사회 자료 확인 실패: " + why(st, r), False
        did.append("자료 확인")
    st, pb = api.call("GET", "/prep-board?include_ended=1", None, "prep_dashboard", "refresh")
    row = next((x for x in (pb.get("rows") or []) if isinstance(x, dict) and x.get("bid_case_id") == bid), None) \
        if st == 200 and isinstance(pb, dict) else None
    cells = (row or {}).get("cells") or {}
    for col in BOARD_CELLS:
        c = cells.get(col) if isinstance(cells.get(col), dict) else {}
        if c.get("mark_cd") in ("DONE", "NA"):
            continue
        st, r = api.call("PUT", f"/bidcases/{bid}/prep/board-checks/{col}", {"mark_cd": "DONE", "base_rev": c.get("rev_no") or 0},
                         "prep_detail", "dash_check")
        if st >= 300:
            return False, f"이사회 칸 {col} 완료 실패: " + why(st, r), False
        did.append(col)
    sv, _ = stage_of(api, bid, "BOARD")
    st, r = api.call("POST", f"/bidcases/{bid}/prep/stages/BOARD/done", {"base_rev": (sv or {}).get("rev") or 0}, "prep_detail", "stage_next")
    if st >= 300:
        det = r.get("detail") if isinstance(r, dict) and isinstance(r.get("detail"), dict) else (r if isinstance(r, dict) else {})
        extra = (" 구획=" + ",".join(det.get("open_sections") or [])) if det.get("open_sections") else ""
        return False, "이사회 완료([다음]) 실패: " + why(st, r) + extra, False
    did.append("완료")
    return True, ", ".join(did), False


def run_stage_op(api: Api, op: str, ctx: dict):
    """(성공, 설명, 건너뜀). 상태를 먼저 읽어 이미 된 것은 쓰지 않는다 — 처음 실행·--continue 모두 같은 함수."""
    if not ctx.get("bid"):
        return False, "건 번호 없음", False
    if op in OP_STEP:
        return run_committee(api, ctx, op)
    if op == "board_open":
        return run_board_open(api, ctx)
    if op == "board_fill":
        return run_board_fill(api, ctx)
    return run_board_done(api, ctx)


# ── P8~P10: 제안서 작성 4단계·제출·협약 및 사후 관리(12-21) ─────────────────
# 서버 판정(Prep4Stages·PrepBoardService.proposalPrep·PrepSubmitService.missing)과 같은 재료를 정상 API 로만 채운다:
#  1 담당자 및 마감일정 = 작성기한(plan-dates PROPOSAL) ∧ 공고 마감일(plan-dates FINAL_SUBMIT_DUE, 직접 입력이 공고 자료보다 우선).
#    서버 규칙: 작성기한 < 공고 마감일(DUE_AFTER_OFFICIAL), 날짜는 오늘-366일~오늘+3년.
#  2 제안서 및 서류 = 제안서 확정본(영업 작업 최종완료 — 전산 담당 배정 결재가 반영돼야 작업이 생긴다, 팀장 1차 → 건 부서 부장 최종) ∧ 필수 제출서류 모두 준비.
#  3 제안서 품의 = 품의 자료(첨부 PROP_APPR) 1건 이상.   4 제안발표(PT) = 날짜·시각·장소 모두, 또는 PT 칸 '대상 아님'.
#  제출 = POST .../proposal-submit → 결재선 결재자(보통 영업팀장)가 실제 승인 API 로 승인 → 기관 제출일(오늘 이후 불가).
#  결재를 올린 뒤에는 1·2구간(작성기한·서류·제출품의 칸)이 잠기므로 순서를 바꾸지 않는다. 결과·협약 칸(3번 묶음)은 협약식 완료(CEREMONY=DONE)가 되면
#  건이 '협약 완료'로 끝나 날짜(plan-dates)를 더 못 고치므로(409 CASE_CLOSED) — 목표일·협약식 날짜(AFTER_DATES)를 먼저, 협약식 칸을 맨 마지막에 둔다.
#  칸 완료 날짜(MARK_DATE)는 서버가 저장한 날(KST 오늘)로만 남는다(입력 없음) — 과거 날짜로 보이게 하려면 seed_fix_check_dates.sql. 결재 건너뛰기 설정은 쓰지 않는다.
SAMPLE_DIR = REPO / "docs" / "samples" / "senario"
SALES_FILE = SAMPLE_DIR / "08_작업함_영업_제안서자료" / "영업파트_제안서자료.pdf"
IT_FILE = SAMPLE_DIR / "09_작업함_전산_제안서자료" / "전산파트_제안서자료.pdf"
APPR_FILE = SAMPLE_DIR / "07_제안서품의" / "제안서_품의서.docx"
DEFAULT_IT, DEFAULT_IT_LEAD, DEFAULT_HEAD = "4482971", "6295038", "2674805"   # 전산 담당·전산팀장·영업부장(resume_demo_history 와 같은 시연 계정)
TEAM_SALES, TEAM_IT = "영업", "전산"
GOAL_SALES, GOAL_IT = "최종완료", "2차완료"
DOC_LINES = ["입찰참가신청서", "사업자등록증 사본", "법인 인감증명서", "제안서(정본·사본)", "청렴계약 이행 서약서"]   # 지어낸 일반 서류 목록
# 기관별 제안서 작성·제출 날짜. 공고 마감은 공고문(corpus/rfp/시연11곳)·inst_pack 메모 값, 작성기한·제출일은 내부 일정(지어도 됨, 화면규칙 122행).
# 지켜야 할 것: 작성기한 < 공고 마감, 작성기한 ≤ 제출일 ≤ 공고 마감, 제출일 ≤ 오늘. pt=True 면 inst_pack 의 PT 일정(날짜·시각·장소), False 면 PT '대상 아님'.
SUBMIT_PLAN = {
    "한국도로교통공단": {"due": "2026-10-17", "notice_due": "2026-10-20", "submitted_on": "2026-10-20", "pt": True},     # 재공고 접수 10-16~10-20, PT 10-22(마감 주 10-19~10-25 안, 발표 완료)
    "인천교통공사": {"due": "2026-10-27", "notice_due": "2026-10-28", "submitted_on": "2026-10-27", "pt": False},       # 접수 10-27~10-28, PT 일정 없음
    "서울교통공사": {"due": "2026-07-08", "notice_due": "2026-07-09", "submitted_on": "2026-07-09", "pt": True},       # 공고 마감은 근거 없음(지어냄), PT 07-10·우선협상 07-15
    "사립학교교직원연금공단": {"due": "2026-12-17", "notice_due": "2026-12-21", "submitted_on": "2026-12-18", "pt": True},   # 재공고 마감 12-21, PT 12-24(마감 주 12-21~12-27 안)
}
# 3번 묶음(협약 및 사후 관리) — 칸 순서대로 빈틈 없이. 협약 완료(CEREMONY=DONE)는 건을 끝내므로 반드시 맨 마지막에 둔다.
# 서울교통공사: 국민은행 선정 확인(사용자 12-21) → 우선협상(07-15 선정)·협약서·협약체결품의 6칸·사후 관리 5칸·협약식 모두 완료.
_CONTRACT_DONE = ([("RESULT", "WON"), ("PRIORITY_NEGO", "DONE"), ("AGREE_LEGAL", "DONE")]
                  + [(c, "DONE") for c in ("CONTRACT_AUDIT", "CONTRACT_MONITOR", "CONTRACT_STRATEGY", "CONTRACT_PROPERTY",
                                           "CONTRACT_LEGAL", "CONTRACT_BRANCH")]
                  + [(c, "DONE") for c in ("ATM", "KB_CARD", "IT_BUILD", "VIP", "RATE_APPROVAL")]
                  + [("CEREMONY", "DONE")])
AFTER_PLAN = {
    "서울교통공사": _CONTRACT_DONE,
    "한국도로교통공단": _CONTRACT_DONE,   # 당행(KB국민은행) 선정 가정(사용자 12-22) — 시연 데이터의 가정 일정, 실제값 아님
}
# 3번 묶음 날짜(plan-dates — 우선협상·협약서 = 목표일, 협약식 = 일정). 협약식 완료 전에만 쓸 수 있다(끝난 건 409 CASE_CLOSED).
# 지켜야 할 것: 제출일 ≤ 우선협상 ≤ 협약서 ≤ 협약식 ≤ 오늘. 우선협상 07-15 는 보도 근거, 협약서·협약식 날짜는 내부 일정(지어냄 —
# inst_pack smrt.json 이사회 메모 '본계약 재승인 12월 예정'에 맞춰 12월). seed_fix_check_dates.sql 의 칸 날짜와 같은 값.
AFTER_DATES = {
    "서울교통공사": [("PRIORITY_NEGO", "2026-07-15"), ("AGREE_LEGAL", "2026-12-11"), ("CEREMONY", "2026-12-18")],
    # 도로교통: 선정·우선협상 10-29 → 협약서 11-12 → (협약체결품의 11-16·사후 관리 11-20 은 SQL 칸 날짜) → 협약식 11-24 < 협약 시작 2027-01-13
    "한국도로교통공단": [("PRIORITY_NEGO", "2026-10-29"), ("AGREE_LEGAL", "2026-11-12"), ("CEREMONY", "2026-11-24")],
}
# 협약체결품의 11-16·사후 관리 11-20 은 seed_fix_check_dates.sql 칸 날짜 표에만 있다(시험이 SQL 을 읽어 순서를 검사).


def after_date_errors(name, today=None) -> list:
    """AFTER_DATES 한 기관의 날짜 규칙 위반 목록(빈 목록 = 통과). 표에 없으면 []."""
    rows = _table(AFTER_DATES, name) or []
    today = today or date.today().isoformat()
    sp = _table(SUBMIT_PLAN, name) or {}
    errs, prev = [], sp.get("submitted_on") or ""
    for col, day in rows:
        try:
            date.fromisoformat(day)
        except (TypeError, ValueError):
            return [f"{col} 날짜 형식(YYYY-MM-DD)이 아님"]
        if day < prev:
            errs.append(f"{col} {day} 가 앞 단계({prev})보다 이름")
        if day > today:
            errs.append(f"{col} {day} 가 오늘 뒤")
        prev = day
    return errs
_PACK_RAW: dict = {}


def _table(tbl, name):
    if not name:
        return None
    if name in tbl:
        return tbl[name]
    return next((v for k, v in tbl.items() if k in name), None)


def plan_errors(sp, today=None) -> list:
    """SUBMIT_PLAN 한 줄의 날짜 규칙 위반 목록(빈 목록 = 통과)."""
    today = today or date.today().isoformat()
    errs = []
    try:
        for k in ("due", "notice_due", "submitted_on"):
            date.fromisoformat(sp[k])
    except (KeyError, TypeError, ValueError):
        return ["날짜 형식(YYYY-MM-DD)이 아님"]
    if not sp["due"] < sp["notice_due"]:
        errs.append("작성기한이 공고 마감보다 앞서야 함")
    if not sp["due"] <= sp["submitted_on"] <= sp["notice_due"]:
        errs.append("작성기한 ≤ 제출일 ≤ 공고 마감이 아님")
    if sp["submitted_on"] > today:
        errs.append("제출일이 오늘 뒤(서버가 막음)")
    return errs


def pack_event(name, ev):
    """inst_pack/<기관>.json 의 events 중 그 행사(PT 등) 한 건 또는 None. 읽기만."""
    if name not in _PACK_RAW:
        _PACK_RAW[name] = None
        for f in sorted(PACK_DIR.glob("*.json")) if PACK_DIR.is_dir() else []:
            try:
                p = json.loads(f.read_text(encoding="utf-8"))
            except (OSError, ValueError):
                continue
            if isinstance(p, dict) and (p.get("name_ko") or "").strip() == (name or "").strip():
                _PACK_RAW[name] = p
                break
    p = _PACK_RAW.get(name) or {}
    return next((e for e in p.get("events") or [] if isinstance(e, dict) and e.get("event") == ev and e.get("date")), None)


def sample(path: Path, fallback: str):
    """(파일 이름, 바이트). 샘플이 없으면 최소 PDF 를 만든다."""
    if path.is_file():
        return path.name, path.read_bytes()
    return fallback, pdf_bytes()


# ── 12-22 시연 확장 — 관심(♥) 건 · 같은 팀 다른 계정 이력 건 · 단계별 샘플 첨부 ─────────────
# 모두 정상 업무 API 만 쓴다(DB 직접 쓰기 없음). 첨부는 서버가 저장하므로 저장 경로·해시를 이 도구가 만들지 않는다.
# 샘플은 docs/samples/senario(내용은 가짜, 기관 이름이 '한국수치모델개발원'으로 적혀 있음) — 올릴 때 파일 이름만 '<종류>_<기관>' 으로 바꾼다.
DEMO10 = ["국민연금공단", "한국도로교통공단", "한국연구재단", "서울교통공사", "인천교통공사",
          "한국부동산원", "해양환경공단", "한국디자인진흥원", "경기도시장상권진흥원", "한국섬진흥원"]   # 시험안내 12-21 시연 10곳(참여 5 + 미참여 5)
PACK_EXTRA = ["경기주택도시공사", "사립학교교직원연금공단", "서울특별시교육청", "한국수치모델개발원"]       # inst_pack 의 나머지 4곳 — 자동 선택에서 뺀다
DEFAULT_HISTORY_EMP = "4826153"   # 공공기관팀 '대리 F'(src/test/resources/db-local/mysql/L05). 다른 후보: 5934710·2189346 — README 의 SELECT 로 확인
HIST_KINDS = ("lost", "contracted", "stop")
AUTO_KINDS = ("lost", "stop")   # 종류를 안 적었을 때 돌려 쓰는 것 — 협약 완료는 팀장 중단이 409 CASE_CONTRACTED 라 목표 제외가 안 되어 뺀다
CONTRACTED_KEEP = "협약 완료 건이라 목표 제외 불가 — 남음"
HIST_OPS = ["confirm", "start", "notice", "summary", "t1", "t2", "t3", "it_assign", "attach_fill"]
WATCH_OPS = ["notice", "summary", "t1", "t2", "t3", "attach_fill"]   # 관심 건은 제출 칸부터 목표 건만 — 4단계(수익성 확정)까지
WATCH_ATTACH = ("NOTICE", "T4")
HIST_ATTACH = ("NOTICE", "FIN_DOC", "BIZ_DOC", "BOARD_ADD")
ATTACH_ALL = ("NOTICE", "T3", "T4", "FIN_DOC", "FIN_RES", "BIZ_DOC", "BIZ_RES", "BOARD_ADD", "BOARD_RES",
              "PROP_APPR", "PT_DOC", "PT_SCRIPT", "AGREE_DOC")
ATTACH_SAMPLES = {   # 종류 → (senario 하위 폴더, 파일, 올릴 때 이름 앞부분)
    "NOTICE": ("01_기관상세_2단계_입찰공고확인", "붙임 1. 입찰공고문_한국수치모델개발원 주거래은행(금고) 선정_최종.pdf", "입찰공고문"),
    "T4": ("03_기관상세_RFP붙임서류", "RFP붙임서류_2_평가기준표.docx", "RFP붙임_평가기준표"),
    "FIN_DOC": ("04_기관상세_5단계_금리승인", "금리승인_안건자료.pdf", "금리승인_안건자료"),
    "FIN_RES": ("04_기관상세_5단계_금리승인", "금리승인_결과문서.pdf", "금리승인_결과문서"),
    "BIZ_DOC": ("05_기관상세_6단계_출연금심의위원회", "출연금심의_안건자료.pdf", "출연금심의_안건자료"),
    "BIZ_RES": ("05_기관상세_6단계_출연금심의위원회", "출연금심의_결과문서.pdf", "출연금심의_결과문서"),
    "BOARD_ADD": ("06_기관상세_7단계_이사회", "이사회_추가자료.docx", "이사회_추가자료"),
    "BOARD_RES": ("06_기관상세_7단계_이사회", "이사회_결과문서.pdf", "이사회_결과문서"),
    "PROP_APPR": ("07_제안서품의", "제안서_품의서.docx", "제안서_품의서"),
    "PT_DOC": ("11_제안발표PT", "발표용_제안서.pdf", "발표용_제안서"),
    "PT_SCRIPT": ("11_제안발표PT", "발표_스크립트.docx", "발표_스크립트"),
    "AGREE_DOC": ("12_협약_자료", "협약서_초안.pdf", "협약서_초안"),
}
ATTACH_STEP = {"FIN_DOC": "FIN_COMMITTEE", "FIN_RES": "FIN_COMMITTEE", "BIZ_DOC": "BIZ_COMMITTEE", "BIZ_RES": "BIZ_COMMITTEE",
               "BOARD_ADD": "BOARD", "BOARD_RES": "BOARD"}
ATTACH_LOCK_OK = ("PT_DOC", "PT_SCRIPT", "AGREE_DOC")   # 제출 결재를 올린 뒤에도 올릴 수 있는 종류(PrepLeadLock.OPEN_ATTACH_KINDS)
SOFT_CODES = ("STAGE_NON_TARGET", "CASE_CLOSED", "LEAD_LOCKED", "STATE_CHANGED", "ATTACH_LIMIT")   # 이 409 는 '이 건엔 해당 없음' — 실패로 세지 않는다


def _safe_name(s) -> str:
    return re.sub(r'[\\/:*?"<>|\s]+', "_", (s or "").strip()) or "기관"


def attach_blob(kind: str, inst_name):
    """(올릴 파일 이름, 바이트) 또는 None(샘플이 없고 PDF 도 아닐 때). 이름 = '<종류 이름>_<기관>.<확장자>'."""
    spec = ATTACH_SAMPLES.get(kind)
    if not spec:
        return None
    folder, fname, label = spec
    p = SAMPLE_DIR / folder / fname
    ext = Path(fname).suffix.lower()
    name = f"{label}_{_safe_name(inst_name)}{ext}"
    if p.is_file():
        return name, p.read_bytes()
    return (name, pdf_bytes()) if ext == ".pdf" else None


def attach_plan(kinds, have, holds, pt_na=False, locked=False):
    """(올릴 종류 목록, [(종류, 건너뛴 이유)]). 순수 — have=이미 유효한 첨부 종류, holds={단계: hold_cd}, pt_na=PT 칸 대상 아님, locked=제출 결재 뒤."""
    todo, skip = [], []
    for k in kinds:
        if k in have:
            skip.append((k, "이미 있음"))
        elif holds.get(ATTACH_STEP.get(k)) == "NON_TARGET":
            skip.append((k, "단계가 '대상 아님'"))
        elif k in ("PT_DOC", "PT_SCRIPT") and pt_na:
            skip.append((k, "PT 가 '대상 아님'"))
        elif locked and k not in ATTACH_LOCK_OK:
            skip.append((k, "제출 결재 뒤라 잠김"))
        else:
            todo.append(k)
    return todo, skip


def run_attach_fill(api: Api, ctx: dict, kinds=None, dry=False):
    """(성공, 설명, 새로 한 것 없음). 이 건의 첨부 목록을 읽어 빈 종류에만 샘플을 올린다(이미 유효한 첨부가 있으면 건너뜀).
    T3 는 확정본 지정까지(op t3 와 같다). 409 STAGE_NON_TARGET·CASE_CLOSED·LEAD_LOCKED·STATE_CHANGED 는 해당 없음으로 보고 넘어간다."""
    bid = ctx.get("bid")
    if not bid:
        return False, "건 번호 없음", False
    kinds = tuple(kinds or ctx.get("attach_kinds") or ATTACH_ALL)
    st, rows = api.call("GET", f"/bidcases/{bid}/prep/attachments", None, "prep_detail", "refresh")
    if st != 200 or not isinstance(rows, list):
        return False, "첨부 목록 읽기 실패: " + why(st, rows), False
    have = {r.get("task_cd") for r in rows if isinstance(r, dict) and r.get("valid")}
    holds = {}
    for step in sorted({ATTACH_STEP[k] for k in kinds if k in ATTACH_STEP}):
        sv, _ = stage_of(api, bid, step)
        holds[step] = (sv or {}).get("hold_cd")
    locked = _submit_status(prep_view(api, bid)) != "NONE"
    pt_na = False
    if any(k in ("PT_DOC", "PT_SCRIPT") for k in kinds):
        pt_na = (((board_row(api, bid) or {}).get("cells") or {}).get("PT") or {}).get("mark_cd") == "NA"
    todo, skip = attach_plan([k for k in kinds if k != "T3"], have, holds, pt_na, locked)
    t3 = "T3" in kinds and "T3" not in have
    if dry:
        plan = (["T3"] if t3 else []) + todo
        return True, "올릴 예정: " + (", ".join(plan) or "없음") + ((" / 건너뜀: " + ", ".join(f"{k}({w})" for k, w in skip)) if skip else ""), not plan
    did, soft, fail = [], [(f"{k} {w}") for k, w in skip], []
    if t3:
        ok, msg = run_op(api, "t3", ctx)
        if ok:
            did.append("T3")
        else:
            fail.append("T3: " + msg)
    for k in todo:
        blob = attach_blob(k, ctx.get("name"))
        if blob is None:
            soft.append(f"{k} 샘플 파일 없음")
            continue
        name, data = blob
        st, r = api.call("POST", f"/bidcases/{bid}/prep/attachments", {"task_cd": k}, "prep_detail", "attach_upload", files=(name, data))
        if st < 300:
            did.append(k)
            continue
        code = _det(r).get("code") or ""
        if st == 409 and code in SOFT_CODES:
            soft.append(f"{k} 건너뜀({code})")
        else:
            fail.append(f"{k}: {why(st, r)}")
    parts = []
    if did:
        parts.append("올림 " + ",".join(did))
    if soft:
        parts.append("건너뜀 " + "; ".join(soft))
    if fail:
        parts.append("실패 " + "; ".join(fail))
    return not fail, " / ".join(parts) or "올릴 것 없음", not did


def pick_by_names(names, insts):
    """(고른 기관 목록, DB 에 없는 이름). 이름은 정확 일치 → 부분 일치 순."""
    picked, missing = [], []
    for n in names:
        rec = find_inst(insts, n)
        if rec is None:
            missing.append(n)
        elif all(p["id"] != rec["institution_id"] for p in picked):
            picked.append({"id": rec["institution_id"], "name": rec.get("name_ko"), "type": rec.get("type"), "key": n})
    return picked, missing


def parse_history(spec):
    """--history-inst "이름:종류,이름,auto:N" → ([(이름, 종류 또는 None)], auto 개수). 종류는 HIST_KINDS. 형식 밖은 ValueError."""
    fixed, auto = [], 0
    for part in (spec or "").split(","):
        part = part.strip()
        if not part:
            continue
        name, _, kind = part.partition(":")
        name, kind = name.strip(), kind.strip().lower()
        if name.lower() == "auto":
            if not kind.isdigit() or not 1 <= int(kind) <= 40:
                raise ValueError(part)
            auto += int(kind)
            continue
        if not name or (kind and kind not in HIST_KINDS):
            raise ValueError(part)
        fixed.append((name, kind or None))
    return fixed, auto


def assign_kinds(items):
    """[(이름, 종류 또는 None)] → 종류가 빈 곳을 lost→stop 순으로 돌려 채운다(전체 순번 기준, 협약 완료는 직접 적을 때만)."""
    return [(n, k or AUTO_KINDS[i % len(AUTO_KINDS)]) for i, (n, k) in enumerate(items)]


def is_prep_active_conflict(msg) -> bool:
    """제안 확정 실패 메시지가 '이미 진행 중인 준비 건이 있는 기관'(409 PREP_ALREADY_ACTIVE)인지."""
    return "PREP_ALREADY_ACTIVE" in (msg or "")


def pick_auto(insts, bt, exclude, n, skip_ids=()):
    """이력용 기관 자동 선택 — 이름순, 이 계정 팀이 목표로 지정할 수 있는 종류, 이미 목표 목록에 있거나 exclude(이름 일치·부분 일치)인 곳은 뺀다.
    skip_ids: 이미 진행 중인 준비 건(관심 건·다른 팀원·옛 건)이 있어 제안 확정이 막힌 기관 id — 뺀다."""
    used = {i.get("institution_id") for i in (bt.get("items") or [])} | set(skip_ids)
    out = []
    for rec in sorted(insts, key=lambda r: r.get("name_ko") or ""):
        nm = (rec.get("name_ko") or "").strip()
        if len(out) >= n:
            break
        if not nm or rec.get("institution_id") in used or not type_ok(bt, rec.get("type")):
            continue
        if any(e and (e == nm or e in nm) for e in exclude):
            continue
        out.append({"id": rec["institution_id"], "name": nm, "type": rec.get("type"), "key": nm})
    return out


def goal_mode(bt):
    """(결재 건너뛰기 사용 여부, 중단 사유). main 과 같은 판정."""
    mode, skip_on = bt.get("goal_change_mode"), bool(bt.get("approval_skip_on"))
    if not bt.get("can_edit") or mode is None:
        return None, "이 계정은 목표 기관을 지정할 권한이 없습니다(영업 계열·기관 수정 권한 필요)."
    if mode == "APPROVAL":
        if not skip_on:
            return None, ("이 계정의 목표 지정은 팀장 결재가 필요합니다. 서버 config/application.properties 에 "
                          "ggreport.bid-target.approval-skip.enabled=true 를 넣고 재기동하세요(운영·내부망 DB 에서는 기동 거부됨).")
        return True, None
    return False, None


def set_goal(api: Api, inst_id: str, use_skip: bool, year):
    """목표 기관 지정(POST /bid-targets/changes) → (target_no, 실패 사유). main 의 목표 지정과 같은 본문."""
    body = {"reason": "시연 준비", "items": [{"institution_id": inst_id, "op_cd": "ADD", "target_year": int(year)}]}
    if use_skip:
        body["skip_approval"] = True
    st, r = api.call("POST", "/bid-targets/changes", body, "bid_board", "submit_target_change_skip" if use_skip else "submit_target_change")
    if st >= 300:
        return None, "목표 지정 실패: " + why(st, r)
    if isinstance(r, dict) and r.get("mode") == "APPROVAL":
        return None, "목표 지정이 결재 대기로 올라감 — 팀장 승인 후 다시 실행"
    st, bt2 = api.call("GET", f"/bid-targets?year={int(year)}", None, "bid_board", "refresh")
    row = next((i for i in (bt2.get("items") or []) if i.get("institution_id") == inst_id), None) if st == 200 and isinstance(bt2, dict) else None
    if not row:
        return None, "목표 지정 뒤 목록에서 찾지 못함(목표 연도 확인)"
    return row.get("target_no"), None


UNTARGET_REASON = ("ETC", "제안 종료(이력용 건)")   # TARGET_CANCEL_REASON: WRONG·DUP 은 '잘못 넣음'이라 쓰지 않고, DROPPED 는 '포기'라 의미가 다르다 → ETC 직접 입력(50자 이내)


def find_goal_row(api: Api, inst_id: str, year):
    """GET /bid-targets?year= 에서 그 기관의 활성 올해 목표(GOAL) 행. 없으면 None."""
    st, bt2 = api.call("GET", f"/bid-targets?year={int(year)}", None, "bid_board", "refresh")
    if st != 200 or not isinstance(bt2, dict):
        return None
    for i in bt2.get("items") or []:
        if (i.get("institution_id") == inst_id and i.get("kind_cd") == "GOAL" and i.get("action_cd") != "CANCEL"
                and i.get("target_no") is not None and i.get("rev_no") is not None):
            return i
    return None


def untarget_goal(head, api: Api, inst_id: str, year):
    """끝난 이력 건의 올해 목표를 '목표 제외'(POST /institutions/{id}/bid-targets/{no}/cancel)로 뺀다 → (성공, 설명).
    이 길은 결재 없이 바로 반영되는 계정(영업부장 --head, 또는 결재 스위치가 꺼진 서버의 영업 계열)만 된다 —
    결재 건너뛰기(skip_approval)는 서버가 ADD·TO_GOAL 만 받아 CANCEL 에는 쓸 수 없다. 멱등: 이미 없으면 건너뜀."""
    row = find_goal_row(api, inst_id, year)
    if row is None:
        return True, "목표 이미 없음 — 건너뜀"
    body = {"base_rev_no": row["rev_no"], "cancel_reason_cd": UNTARGET_REASON[0], "cancel_reason_etc": UNTARGET_REASON[1]}
    st, r = head.call("POST", f"/institutions/{inst_id}/bid-targets/{row['target_no']}/cancel", body, "bid_board", "cancel_bid_target")
    if st >= 300:
        return False, "목표 제외 실패(" + why(st, r) + ") — 결재 없이 바로 되는 계정(영업부장 --head)·제안 준비 끝난 상태 확인"
    return True, "목표 제외함"


def history_untarget(a, extra) -> int:
    """--history-untarget: --history-emp 담당의 끝난 이력 건 중 올해 활성 목표가 남은 기관의 목표를 뺀다(이미 돌린 PC 정리). --dry-run 은 읽기만."""
    emp = a.history_emp or DEFAULT_HISTORY_EMP
    if emp == a.emp:
        print(f"중단: --history-emp({emp}) 가 시연자({a.emp})와 같습니다 — 시연자의 목표를 뺄 수 있어 막습니다.")
        return 2
    api = Api(a.base, emp, extra)
    info, stop = preflight(api)
    if stop:
        print("중단:", stop)
        return 1
    year = info["bt"].get("year") or date.today().year
    st, pb = api.call("GET", "/prep-board?include_ended=1", None, "prep_dashboard", "refresh")
    if st != 200 or not isinstance(pb, dict):
        print("중단: 제안 준비 현황을 읽지 못했습니다:", why(st, pb))
        return 1
    mine = {x.get("bid_case_id") for x in (pb.get("rows") or []) if isinstance(x, dict) and x.get("is_mine")}
    st, bt2 = api.call("GET", f"/bid-targets?year={int(year)}", None, "bid_board", "refresh")
    if st != 200 or not isinstance(bt2, dict):
        print("중단: 목표 목록을 읽지 못했습니다:", why(st, bt2))
        return 1
    plan = [i for i in (bt2.get("items") or [])
            if i.get("kind_cd") == "GOAL" and i.get("action_cd") != "CANCEL" and i.get("bid_case_id") in mine
            and i.get("case_status") not in (None, "ACTIVE")]
    print(f"이력용 계정 {emp} 담당 끝난 건 중 {year}년 활성 목표가 남은 기관: {len(plan)}곳")
    for i in plan:
        if i.get("case_status") == "CONTRACTED":
            print(f"  - {i.get('institution_name') or i.get('institution_id')} (건 {i.get('bid_case_id')}, 상태 CONTRACTED) → {CONTRACTED_KEEP}")
            continue
        pre = "중단 처리 후 " if i.get("case_status") == "DROPPED" else ""   # 이미 중단(STOPPED·UNCONFIRMED·CANCELLED)된 건은 바로 목표 제외
        print(f"  - {i.get('institution_name') or i.get('institution_id')} (건 {i.get('bid_case_id')}, 상태 {i.get('case_status')}) → {pre}목표 제외")
    if not plan:
        return 0
    if a.dry_run:
        print("\n--dry-run: 여기까지 읽기만 했습니다.")
        return 0
    if not a.yes and input(f"\n위 {len(plan)}곳의 올해 목표를 뺍니다(영업부장 {a.head} 계정). 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
        print("취소했습니다.")
        return 0
    head = Api(a.base, a.head, extra)
    lead = Api(a.base, a.lead, extra)
    print("\n결과:")
    for i in plan:
        pre = ""
        if i.get("case_status") == "CONTRACTED":   # 협약 완료 건은 중단 409 CASE_CONTRACTED — 안내만
            print(f"  - {i.get('institution_name') or i.get('institution_id')}: {CONTRACTED_KEEP}")
            continue
        if i.get("case_status") == "DROPPED":   # 준비 상태가 진행 중으로 남은 건 — 팀장 중단 처리 먼저(이미 중단된 건은 바로 제외)
            cst, cr = cancel_active(lead, i["bid_case_id"])
            if cst >= 300:
                print(f"  - {i.get('institution_name') or i.get('institution_id')}: 중단 처리 실패({why(cst, cr)}) — 목표 제외 안 함")
                continue
            pre = "중단 처리 · "
        ok, msg = untarget_goal(head, api, i["institution_id"], year)
        print(f"  - {i.get('institution_name') or i.get('institution_id')}: {pre}{msg}")
    print("되돌리기: 화면 '목표 기관 설정'에서 다시 추가(새 목표 번호).")
    return 0


def cancel_active(lead, bid: str):
    """영업팀장(lead)으로 준비 건 중단(POST /prep/cancel) — (상태코드, 본문). 탈락·협약 완료 건의 준비 상태를 CANCELLED 로 만든다."""
    return lead.call("POST", f"/bidcases/{bid}/prep/cancel", {"reason": STOP_REASON}, "prep_detail", "cancel_prep")


def end_call(api: Api, lead, kind: str, bid: str):
    """--end 한 건의 쓰기 호출 — (상태코드, 본문). stop·void 는 영업팀장(lead) 한 번, lost·contracted 는 담당자 칸 저장."""
    if kind == "stop":
        return lead.call("POST", f"/bidcases/{bid}/prep/cancel", {"reason": STOP_REASON}, "prep_detail", "cancel_prep")
    if kind == "void":   # 제출을 마친 건만(서버 판정 SUBMIT_END) — 아니면 409 STOP_KIND_CHANGED 로 멈춘다
        return lead.call("POST", f"/bidcases/{bid}/prep/cancel", dict(VOID_BODY, reason=VOID_REASON), "prep_detail", "cancel_prep")
    col, mark = END_CHECK[kind]
    return api.call("PUT", f"/bidcases/{bid}/prep/board-checks/{col}", {"mark_cd": mark, "base_rev": 0}, "prep_detail", "dash_check")


def watch_cases(api: Api, a, bt, insts, extra) -> int:
    """--watch: 관심(♥) 기관 + 관심 준비 건 — POST /preps/watch/begin(♥ 가 없으면 켜고, 새 건을 만들어 바로 담당·진행 중으로 시작)
    → 공고 확인·기관 분석·수익성 확정(WATCH_OPS) + 샘플 첨부(공고 원본·RFP 붙임). 관심 건은 제안서 제출 칸부터 목표 건만 기록할 수 있어 4단계에서 멈춘다.
    ♥ 만 있고 준비 건이 없으면 제안 준비 현황에 기관이 빠지므로 두 가지를 함께 만든다. 이미 올해 목표인 기관은 서버가 409 ALREADY_GOAL 로 막는다."""
    names = [n.strip() for n in a.watch.split(",") if n.strip()]
    picked, missing = pick_by_names(names, insts)
    if missing:
        print("DB에 없어 건너뜀:", ", ".join(missing))
    cur = {i.get("institution_id"): i for i in (bt.get("items") or [])}
    plan = []
    for it in picked:
        if any(d == it["name"] for d in DEMO10):
            print(f"  - {it['name']}: 시연 10곳과 겹침 — 건너뜀(관심 기관은 10곳과 다른 곳으로)")
        elif cur.get(it["id"]):
            print(f"  - {it['name']}: 목표 목록에 이미 있음 — 건너뜀(올해 목표 기관은 관심 건으로 만들 수 없음)")
        else:
            plan.append(it)
    if not plan:
        print("만들 관심 기관이 없습니다.")
        return 1
    print(f"\n만들 목록(관심 ♥ + 관심 준비 건, 담당 {api.emp}):")
    for it in plan:
        print(f"  - {it['name']}({it['type']}) → ♥ 켬 + 관심 준비 건 → " + " · ".join(LABEL[o] for o in WATCH_OPS))
    if a.dry_run:
        print("\n--dry-run: 여기까지 읽기만 했습니다.")
        return 0
    if not a.yes and input("\n위 내용으로 만듭니다. 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
        print("취소했습니다.")
        return 0
    mk_api = lambda emp: Api(a.base, emp, extra)
    result = []
    for it in plan:
        st, r = api.call("POST", "/preps/watch/begin", {"institution_id": it["id"]}, "bid_board", "watch_prep")
        bid = r.get("bid_case_id") if st < 300 and isinstance(r, dict) else None
        if not bid:
            result.append((it["name"], "관심 건 만들기 실패: " + why(st, r)))
            continue
        ctx = {"inst": it["id"], "name": it["name"], "bid": bid, "profit_file": a.profit_file, "as_of": a.as_of,
               "lead": a.lead, "mk_api": mk_api, "it": a.it, "it_lead": a.it_lead, "head": a.head, "attach_kinds": WATCH_ATTACH}
        fail = None
        for op in WATCH_OPS:
            ok, msg, _skip = run_op_cont(api, op, ctx)
            if not ok:
                fail = f"{LABEL[op]} 에서 멈춤: {msg}"
                break
        result.append((it["name"], (fail or "만들어짐") + f" ({'새로 만듦' if st == 201 else '이미 있던 관심 건'}, 건 {bid})"))
    print("\n결과:")
    for n, m in result:
        print(f"  - {n}: {m}")
    st, w = api.call("GET", "/my-watch", None, "bid_board", "refresh")
    if st == 200 and isinstance(w, dict):
        print(f"\n내 관심 기관 수(GET /my-watch): {w.get('n')}")
    print("\n되돌리기: 관심 건은 화면 '제안 준비 중단', ♥ 는 지도·공고 화면에서 끔. DB 를 직접 지우지 않는다.")
    return 0


def history_cases(a, extra, fixed, auto_n) -> int:
    """--history-inst: 같은 팀 다른 계정(--history-emp)으로 이력용 끝난 건을 만든다 — 목표 지정 → 제안 확정 → 사전준비 → 공고 확인·기관 분석·수익성 확정
    → 전산 담당 배정 결재 승인(작업함 작업이 생겨야 제안서 작업이력에 나온다) → 샘플 첨부 → 끝냄(탈락 lost·협약 완료 contracted·중단 stop).
    이 계정의 건은 대리 G 의 '내 작업'에 섞이지 않는다(담당이 다름). 끝낸 뒤에는 첨부를 올릴 수 없는 상태가 있어 첨부를 먼저 한다."""
    emp = a.history_emp or DEFAULT_HISTORY_EMP
    if emp == a.emp:
        print(f"중단: --history-emp({emp}) 가 시연자({a.emp})와 같습니다 — 이력용 건이 시연자의 제안 준비 현황에 섞입니다.")
        return 2
    api = Api(a.base, emp, extra)
    info, stop = preflight(api)
    if stop:
        print("중단:", stop)
        return 1
    bt, insts, me = info["bt"], info["insts"], info["org"]
    print(f"이력용 계정 {emp}: {me.get('name') or '?'} {me.get('position_title') or ''} / 소속 {me.get('org_label') or me.get('org_unit_cd') or '?'}")
    st, g = Api(a.base, a.emp, extra).call("GET", "/me/org", None, "bid_board", "refresh")
    if st in (401, 403):
        print(f"주의: 시연자 {a.emp} 가 '사용할 수 없는 계정'({why(st, g)}) — README '시연PC에 계정이 없으면' 먼저.")
    elif st == 200 and isinstance(g, dict) and g.get("org_unit_cd") and me.get("org_unit_cd") and g.get("org_unit_cd") != me.get("org_unit_cd"):
        print(f"중단: 이력용 계정({me.get('org_unit_cd')})이 시연자({g.get('org_unit_cd')})와 같은 팀이 아닙니다 — 같은 공공기관팀 계정을 --history-emp 로.")
        return 1
    use_skip, err = goal_mode(bt)
    if err:
        print("중단:", err)
        return 1
    print(f"목표 지정 방식: {'시연 자동 승인(결재 건너뛰기)' if use_skip else '바로 반영'}")
    cur = {i.get("institution_id"): i for i in (bt.get("items") or [])}
    picked, missing = pick_by_names([n for n, _k in fixed], insts)
    kind_of = {n: k for n, k in fixed}
    items, spare, auto_ids = [], [], set()
    for it in picked:
        if not type_ok(bt, it["type"]):
            print(f"  - {it['name']}({it['type']}): 이 계정 팀이 목표로 지정할 수 없는 종류 — 건너뜀")
        elif any(d == it["name"] for d in DEMO10):
            print(f"  - {it['name']}: 시연 10곳과 겹침 — 건너뜀(이력은 10곳과 다른 기관으로)")
        else:
            items.append((it, kind_of.get(it["key"])))
    if missing:
        print("DB에 없어 건너뜀:", ", ".join(missing))
    if auto_n:
        taken = set(DEMO10) | set(PACK_EXTRA) | {it["name"] for it, _k in items}
        auto = pick_auto(insts, bt, sorted(taken), auto_n)
        if len(auto) < auto_n:
            print(f"주의: 자동 선택이 {len(auto)}곳뿐입니다(요청 {auto_n}) — 기관 이름을 직접 더하세요.")
        auto_ids = {it["id"] for it in auto}
        items += [(it, None) for it in auto]
        # 목표 목록에 안 보이는 진행 건(관심 건·다른 팀원)은 미리 알 수 없다 — 실행 중 409 PREP_ALREADY_ACTIVE 를 받으면 예비 후보로 바꾼다
        spare = pick_auto(insts, bt, sorted(taken), auto_n + 20)[len(auto):]
    if not items:
        print("만들 기관이 없습니다.")
        return 1
    kinds = assign_kinds([(it["name"], k) for it, k in items])
    items = [(it, k) for (it, _), (_n, k) in zip(items, kinds)]
    if any(k == "contracted" for _it, k in items):
        print("경고: 협약 완료 건은 목표에서 뺄 수 없어 목표 화면에 남습니다.")
    print(f"\n만들 목록(이력용 끝난 건 {len(items)}곳, 담당 {emp}, 중단은 영업팀장 {a.lead}):")
    for it, k in items:
        ex = cur.get(it["id"])
        mark = f"  [이미 있음 — {ex.get('case_status') or '목표만'}]" if ex else ""
        print(f"  - {it['name']}({it['type']}) → 목표→사전준비→분석·수익성→전산 배정(작업함)→첨부→{END_LABEL[k]}{mark}")
    if auto_ids:
        print(f"참고: 자동 선택 기관에 이미 진행 중인 준비 건이 있으면(409 PREP_ALREADY_ACTIVE) 실행 중 그 기관을 버리고 예비 후보 {len(spare)}곳에서 대신 채웁니다 — 목표 목록에 이미 있는 기관은 처음부터 뺐습니다.")
    if len(items) < 10:
        print(f"주의: {len(items)}곳 — 제안 준비이력·제안서 작업이력 10곳 이상을 채우려면 모자랍니다(대리 G 의 끝난 건과 합쳐 센다).")
    if a.dry_run:
        print("\n--dry-run: 여기까지 읽기만 했습니다.")
        return 0
    if not a.yes and input("\n위 내용으로 만듭니다(끝난 건은 되살릴 수 없음). 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
        print("취소했습니다.")
        return 0
    year = bt.get("year") or date.today().year
    mk_api = lambda e: Api(a.base, e, extra)
    lead = Api(a.base, a.lead, extra)
    head_api = Api(a.base, a.head, extra)   # 목표 제외는 결재 없이 바로 되는 계정(영업부장)만
    result = []
    queue = list(items)
    while queue:
        it, kind = queue.pop(0)
        ex = cur.get(it["id"])
        ctx = {"inst": it["id"], "multi": bool(bt.get("multi_subject")), "profit_file": a.profit_file, "name": it["name"],
               "as_of": a.as_of, "lead": a.lead, "mk_api": mk_api, "it": a.it, "it_lead": a.it_lead, "head": a.head,
               "attach_kinds": HIST_ATTACH + (("AGREE_DOC",) if kind == "contracted" else ())}
        ops, cont = HIST_OPS, False
        if ex and ex.get("bid_case_id"):
            if ex.get("case_status") != "ACTIVE":
                result.append((it["name"], f"이미 끝난 건(현재 {ex.get('case_status')}) — 건너뜀"))
                continue
            if not a.cont:
                result.append((it["name"], "이미 진행 중인 건이 있음 — --continue 로 이어서 진행"))
                continue
            ctx["bid"], ctx["target_no"], ops, cont = ex["bid_case_id"], ex.get("target_no"), HIST_OPS[1:], True
        elif ex:
            ctx["target_no"] = ex.get("target_no")   # 목표는 있는데 제안 건이 없음 — 목표 지정은 건너뛴다
        else:
            tno, why_ = set_goal(api, it["id"], use_skip, year)
            if why_:
                result.append((it["name"], why_))
                continue
            ctx["target_no"] = tno
        fail = None
        for op in ops:
            if cont:
                ok, msg, _skip = run_op_cont(api, op, ctx)
            else:
                ok, msg = run_op(api, op, ctx)
            if not ok:
                fail = f"{LABEL[op]} 에서 멈춤: {msg}"
                if op == "confirm" and is_prep_active_conflict(msg) and it["id"] in auto_ids:
                    nxt = spare.pop(0) if spare else None   # 이미 진행 중인 건이 있는 기관 — 버리고 다음 후보로(종류는 그대로 이어받음)
                    result.append((it["name"], "이미 진행 중인 준비 건이 있어 건너뜀(409 PREP_ALREADY_ACTIVE)"
                                   + (f" → 대신 {nxt['name']}" if nxt else " — 예비 후보도 없음")))
                    if nxt:
                        auto_ids.add(nxt["id"])
                        queue.append((nxt, kind))
                    fail = "SKIP"
                break
        if fail == "SKIP":
            continue
        if fail:
            result.append((it["name"], fail + f" (건 {ctx.get('bid')}) — 끝내지 않음"))
            continue
        st, r = end_call(api, lead, kind, ctx["bid"])
        note = ""
        if st < 300 and kind == "contracted":   # 협약 완료 건은 팀장 중단이 409 CASE_CONTRACTED — 목표 제외 불가(실패 아님, 안내)
            note = " · " + CONTRACTED_KEEP
        elif st < 300:   # 끝난 건의 목표는 자동으로 풀리지 않아 '목표 기관 설정' 화면에 남는다 — 바로 뺀다(실패해도 끝난 건은 유지)
            if kind == "lost":   # 결과 칸만 저장하면 준비 상태가 진행 중으로 남아 목표 제외가 409 PREP_ACTIVE — 팀장 중단 처리로 CANCELLED (화면 결과 표시는 탈락·협약 완료가 먼저라 그대로 보임)
                cst, cr = cancel_active(lead, ctx["bid"])
                if cst >= 300:
                    result.append((it["name"], f"끝남({END_LABEL[kind]}) (건 {ctx['bid']}) · 중단 처리 실패: " + why(cst, cr) + " — 목표 제외 못 함(--history-untarget 로 재시도)"))
                    continue
                note = " · 중단 처리"
            _ok, msg = untarget_goal(head_api, api, it["id"], year)
            note += " · " + msg
        result.append((it["name"], (f"끝남({END_LABEL[kind]})" if st < 300 else f"{END_LABEL[kind]} 처리 실패: " + why(st, r)) + f" (건 {ctx['bid']})" + note))
    print("\n결과:")
    for n, m in result:
        print(f"  - {n}: {m}")
    done = sum(1 for _n, m in result if m.startswith("끝남"))
    print(f"\n끝난 건 {done}/{len(items)}곳. 확인: seed_verify_demo.sql ⓑ(제안 준비이력·제안서 작업이력 대상 건수).")
    print("되돌리기: 끝난 건은 되살릴 수 없다 — 시작 전 백업 복원.")
    return 0


def attach_cases(api: Api, a, bt, picked, kinds) -> int:
    """--attach-fill: --inst 기관(기본 시연 10곳)의 이미 있는 건에 단계별 샘플 첨부. 새 건·단계는 만들지 않는다(첨부만)."""
    cur = {i.get("institution_id"): i for i in (bt.get("items") or [])}
    plan = []
    for it in picked:
        ex = cur.get(it["id"])
        bid = ex.get("bid_case_id") if ex else None
        if not bid:
            print(f"  - {it['name']}: 진행 건 없음 — 건너뜀")
            continue
        plan.append((it, bid, ex.get("case_status")))
    if not plan:
        print("첨부를 채울 건이 없습니다.")
        return 0
    print(f"\n첨부 종류: {', '.join(kinds)}  (담당 {api.emp} 로 올림 — 담당이 아니면 403)")
    for it, bid, cs in plan:
        print(f"  - {it['name']} (건 {bid}, {cs})")
    if not a.dry_run and not a.yes and input("\n위 건에 빈 칸만 샘플 첨부를 올립니다(이미 있는 종류는 건너뜀). 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
        print("취소했습니다.")
        return 0
    result = []
    for it, bid, cs in plan:
        ctx = {"bid": bid, "name": it["name"], "profit_file": a.profit_file, "inst": it["id"]}
        ok, msg, _ = run_attach_fill(api, ctx, kinds, dry=a.dry_run)
        result.append((it["name"], cs, ("" if ok else "! ") + msg))
    print("\n결과" + (" — --dry-run: 읽기만 했습니다(올릴 계획)" if a.dry_run else "") + ":")
    for n, cs, m in result:
        print(f"  - {n} [{cs}]: {m}")
    return 0


def _det(r) -> dict:
    if not isinstance(r, dict):
        return {}
    return r.get("detail") if isinstance(r.get("detail"), dict) else r


def prep_view(api: Api, bid: str):
    st, v = api.call("GET", f"/bidcases/{bid}/prep", None, "prep_detail", "refresh")
    return v if st == 200 and isinstance(v, dict) else None


def board_row(api: Api, bid: str):
    st, pb = api.call("GET", "/prep-board?include_ended=1", None, "prep_dashboard", "refresh")
    if st != 200 or not isinstance(pb, dict):
        return None
    return next((x for x in (pb.get("rows") or []) if isinstance(x, dict) and x.get("bid_case_id") == bid), None)


def set_check(api: Api, bid: str, col: str, mark: str):
    """(성공, 설명, 새로 함). 현황 표 칸 값이 이미 mark 면 쓰지 않는다."""
    row = board_row(api, bid)
    if row is None:
        return False, "현황 표에서 이 건을 찾지 못함", False
    c = (row.get("cells") or {}).get(col)
    c = c if isinstance(c, dict) else {}
    if c.get("mark_cd") == mark:
        return True, "ok", False
    st, r = api.call("PUT", f"/bidcases/{bid}/prep/board-checks/{col}", {"mark_cd": mark, "base_rev": c.get("rev_no") or 0},
                     "prep_detail", "dash_check")
    if st >= 300:
        return False, f"칸 {col}={mark} 저장 실패: " + why(st, r), False
    return True, "ok", True


def _xu(emp):
    return {"X-User-Id": emp}   # 작업함 끝점은 X-User-Id 필수(신원은 서버가 X-Emp-No 로 정한다)


def team_task(api: Api, team: str, bid: str):
    st, rows = api.call("GET", "/tasks?team=" + quote(team), None, "tasks", "refresh", more=_xu(api.emp))
    if st != 200 or not isinstance(rows, list):
        return None, f"{team} 작업 목록 읽기 실패: " + why(st, rows)
    m = [r for r in rows if isinstance(r, dict) and r.get("bid_case_id") == bid]
    if len(m) != 1:
        return None, f"{team} 작업이 {len(m)}건 — 전산 담당 배정이 반영돼야 작업이 생긴다"
    return m[0], "ok"


def finish_task(ctx: dict, bid: str, team: str, emp: str, approvers: list, smp):
    """(성공, 설명). 작업함 작업을 정상 흐름으로 목표 상태까지 — 파일(같은 이름이 없을 때만) → 제출 → 팀장 1차 → (영업) 부장 최종.
    이미 목표 상태면 아무것도 쓰지 않는다. 결재는 approvers 사번이 실제 결재 API(POST /tasks/{id}/approve)로 한다."""
    mk = ctx["mk_api"]
    me = mk(emp)
    goal = GOAL_SALES if len(approvers) > 1 else GOAL_IT
    did = []
    for _ in range(6):
        t, msg = team_task(me, team, bid)
        if t is None:
            return False, msg
        s = t.get("status")
        path = "/tasks/" + quote(str(t.get("task_id")), safe="")
        if s == goal or s == GOAL_SALES:
            return True, ", ".join(did) or ("이미 " + s)
        if s in ("대기", "작성중"):
            name, blob = smp
            st, files = me.call("GET", path + "/files", None, "tasks", "refresh", more=_xu(emp))
            have = st == 200 and isinstance(files, list) and any(isinstance(f, dict) and f.get("name") == name for f in files)
            if not have:
                st, r = me.call("POST", path + "/files", {}, "tasks", "upload", files=(name, blob), more=_xu(emp))
                if st >= 300:
                    return False, f"{team} 작업 파일 올리기 실패: " + why(st, r)
                did.append(f"{team} 파일")
            st, r = me.call("POST", path + "/submit", {}, "tasks", "submit", more=_xu(emp))
            if st >= 300:
                return False, ", ".join(did + [f"{team} 작업 제출 실패: " + why(st, r)])
            did.append(f"{team} 제출")
        elif s in ("1차완료", "2차완료") and not (s == "2차완료" and len(approvers) < 2):
            who = approvers[0] if s == "1차완료" else approvers[1]
            st, r = mk(who).call("POST", path + "/approve", {"approved": True, "comment": BOARD_COMMENT}, "approvals_inbox", "approve")
            if st >= 300:
                return False, ", ".join(did + [f"{team} 작업 결재({who}) 실패: " + why(st, r)])
            did.append(f"{team} 결재({who})")
        else:
            return False, ", ".join(did + [f"{team} 작업 상태를 이어 갈 수 없음({s})"])
    return False, ", ".join(did + [f"{team} 작업이 {goal}에 이르지 못함"])


def ensure_it_assign(api: Api, ctx: dict, bid: str):
    """(성공, 설명). 전산 담당(--it) 배정 — 없으면 요청(POST .../proposal-assignees/requests) → 결재선 결재자(보통 --it-lead) 실제 승인."""
    it = ctx.get("it") or DEFAULT_IT
    st, v = api.call("GET", f"/bidcases/{bid}/proposal-assignees", None, "prep_detail", "proposal_assign")
    if st != 200 or not isinstance(v, dict):
        return False, "제안서 담당자 읽기 실패: " + why(st, v)
    if any(isinstance(x, dict) and x.get("emp_no") == it for x in v.get("assignees") or []):
        return True, ""
    who = ctx.get("it_lead") or DEFAULT_IT_LEAD
    did = []
    pend = next((x for x in v.get("pending") or [] if isinstance(x, dict) and x.get("emp_no") == it), None)
    if pend:
        req = pend.get("req_id")
    else:
        st, r = api.call("POST", f"/bidcases/{bid}/proposal-assignees/requests", {"emp_no": it, "reason": "제안서 전산 담당"},
                         "prep_detail", "proposal_assign")
        if st >= 300 or not isinstance(r, dict):
            return False, "전산 담당 배정 요청 실패: " + why(st, r)
        if r.get("mode") in ("DIRECT", "AUTO"):
            return True, "전산 담당 배정(바로 반영)"
        req = r.get("req_id")
        steps = (r.get("request") or {}).get("steps") if isinstance(r.get("request"), dict) else None
        who = next((x.get("approver_emp_no") for x in steps or [] if isinstance(x, dict) and x.get("status") == "PENDING"), None) or who
        did.append("전산 담당 배정 요청")
    if req is None:
        return False, ", ".join(did + ["배정 결재 번호가 없음"])
    st, r = ctx["mk_api"](who).call("POST", f"/approval-requests/{req}/decide", {"decision": "APPROVE", "comment": BOARD_COMMENT},
                                    "approvals_inbox", "approve")
    if st >= 300:
        return False, ", ".join(did + [f"배정 결재 승인({who}) 실패: " + why(st, r)])
    return True, ", ".join(did + [f"배정 승인({who})"])


def run_w_dates(api: Api, ctx: dict, sp: dict):
    """1단계 — 공고 마감일(직접 입력) 먼저, 그다음 작성기한(서버가 '작성기한 < 공고 마감'을 본다). 같은 값이면 쓰지 않는다."""
    bid = ctx["bid"]
    did = []
    for step, want in ((PLAN_FINAL_DUE, sp["notice_due"]), ("PROPOSAL", sp["due"])):
        st, pl = api.call("GET", f"/bidcases/{bid}/prep/plan-dates", None, "prep_detail", "plan_open")
        if st != 200 or not isinstance(pl, dict):
            return False, "날짜 읽기 실패: " + why(st, pl), False
        if step == PLAN_FINAL_DUE:
            cur = pl.get("final_submit_due") or {}
            have = (cur.get("effective_date") or "")[:10]
        else:
            cur = next((x for x in pl.get("steps") or [] if isinstance(x, dict) and x.get("step_cd") == step), {})
            have = (cur.get("plan_date") or "")[:10]
        if have == want:
            continue
        st, r = api.call("PUT", f"/bidcases/{bid}/prep/plan-dates/{step}", {"plan_date": want, "tbd": False, "base_rev": cur.get("rev_no") or 0},
                         "prep_detail", "plan_set")
        if st >= 300:
            return False, ", ".join(did + [("공고 마감일" if step == PLAN_FINAL_DUE else "작성기한") + " 저장 실패: " + why(st, r)]), False
        did.append(("공고 마감일 " if step == PLAN_FINAL_DUE else "작성기한 ") + want)
    return True, ", ".join(did) or "이미 있음", not did


PLAN_FINAL_DUE = "FINAL_SUBMIT_DUE"


def _submit_status(v) -> str:
    return ((v or {}).get("proposal_submit") or {}).get("status") or "NONE"


def run_w_final(api: Api, ctx: dict):
    """2단계 확정본 — 전산 담당 배정 → 영업 작업(담당 영업 = --emp) 최종완료 → 전산 작업 2차완료(판정과 무관, 실패는 알림만)."""
    bid = ctx["bid"]
    v = prep_view(api, bid)
    if v is None:
        return False, "상세를 읽지 못함", False
    if v.get("proposal_final_owner_cd") == "DESIGNER":
        return False, "디자이너가 배정된 건 — 확정본이 디자이너 최종본 흐름이라 이 도구로 만들지 않음", False
    t, _ = team_task(api, TEAM_SALES, bid)
    if t and t.get("status") == GOAL_SALES:
        return True, "이미 확정본(영업 최종완료)", True
    did = []
    ok, msg = ensure_it_assign(api, ctx, bid)
    if not ok:
        return False, msg, False
    if msg:
        did.append(msg)
    ok, msg = finish_task(ctx, bid, TEAM_SALES, api.emp, [ctx.get("lead") or DEFAULT_LEAD, ctx.get("head") or DEFAULT_HEAD],
                          sample(SALES_FILE, "sales_proposal_demo.pdf"))
    if not ok:
        return False, ", ".join(did + [msg]), False
    did.append(msg)
    it = ctx.get("it") or DEFAULT_IT
    ok, msg = finish_task(ctx, bid, TEAM_IT, it, [ctx.get("it_lead") or DEFAULT_IT_LEAD], sample(IT_FILE, "it_proposal_demo.pdf"))
    did.append(msg if ok else "주의: 전산 작업은 끝내지 못함(제안서 작성 판정과 무관) — " + msg)
    return True, ", ".join(did), False


def run_w_docs(api: Api, ctx: dict):
    """2단계 서류 — 필수 서류가 없으면 DOC_LINES 를 필수로 더하고, 준비 안 된 필수 서류를 모두 체크. 그다음 현황 칸 제출서류 완료."""
    bid = ctx["bid"]
    if _submit_status(prep_view(api, bid)) != "NONE":
        return True, "제출 결재를 올린 뒤라 그대로 둠", True
    base = f"/bidcases/{bid}/prep/submit-docs"
    did = []

    def items():
        st, d = api.call("GET", base, None, "prep_detail", "sd_open")
        return [x for x in (d.get("items") or []) if isinstance(x, dict) and not x.get("unused")] \
            if st == 200 and isinstance(d, dict) else None
    cur = items()
    if cur is None:
        return False, "제출서류 목록 읽기 실패", False
    if not any(x.get("kind_cd") == "REQ" for x in cur):
        st, r = api.call("POST", base + "/items", {"lines": "\n".join(DOC_LINES), "kind_cd": "REQ"}, "prep_detail", "sd_add")
        if st >= 300:
            return False, "제출서류 더하기 실패: " + why(st, r), False
        did.append(f"필수 서류 {len(DOC_LINES)}건")
        cur = items() or []
    n = 0
    for x in cur:
        if x.get("kind_cd") != "REQ" or x.get("checked"):
            continue
        st, r = api.call("PUT", f"{base}/items/{x.get('item_id')}/check", {"checked": True, "base_rev": x.get("rev_no") or 0},
                         "prep_detail", "sd_check")
        if st >= 300:
            return False, ", ".join(did + ["서류 준비 체크 실패: " + why(st, r)]), False
        n += 1
    if n:
        did.append(f"준비 체크 {n}건")
    ok, msg, new = set_check(api, bid, "SUBMIT_DOCS", "DONE")
    if not ok:
        return False, ", ".join(did + [msg]), False
    if new:
        did.append("제출서류 칸")
    return True, ", ".join(did) or "이미 준비됨", not did


def run_w_appr(api: Api, ctx: dict):
    """3단계 — 품의 자료(PROP_APPR) 1건이 없으면 올리고, 제안서제출품의 2칸(감시·재산상이익) 완료."""
    bid = ctx["bid"]
    v = prep_view(api, bid)
    if v is None:
        return False, "상세를 읽지 못함", False
    if _submit_status(v) != "NONE":
        return True, "제출 결재를 올린 뒤라 그대로 둠", True
    did = []
    if not (v.get("prop_appr_count") or 0):
        name, blob = sample(APPR_FILE, "proposal_approval_demo.pdf")
        st, r = api.call("POST", f"/bidcases/{bid}/prep/attachments", {"task_cd": "PROP_APPR"}, "prep_detail", "attach_upload",
                         files=(name, blob))
        if st >= 300:
            return False, "품의 자료 올리기 실패: " + why(st, r), False
        did.append("품의 자료")
    for col in ("SUBMIT_MONITOR", "SUBMIT_PROPERTY"):
        ok, msg, new = set_check(api, bid, col, "DONE")
        if not ok:
            return False, ", ".join(did + [msg]), False
        if new:
            did.append(col)
    return True, ", ".join(did) or "이미 있음", not did


def _pt_mark_if_past(api: Api, ctx: dict, bid: str, pt_date, base_msg: str, existed: bool):
    """PT 날짜가 기준일(--as-of, 기본 시연일) 이전이면 발표를 마친 것으로 PT 칸을 완료(DONE)로 체크한다. 아니면 예정으로 둔다(칸을 건드리지 않음).
    (성공, 설명, 아무것도 새로 하지 않음) — existed 는 일시·장소가 이미 저장돼 있었는지."""
    as_of = ctx.get("as_of") or DEMO_DAY
    if not pt_date or str(pt_date)[:10] > as_of:
        return True, base_msg, existed
    ok, msg, new = set_check(api, bid, "PT", "DONE")
    if not ok:
        return False, "PT 완료 체크 실패: " + msg, False
    return True, base_msg + (" · PT 완료(발표함) 체크" if new else " · PT 칸 이미 완료"), existed and not new


def run_w_pt(api: Api, ctx: dict, sp: dict, want_na=None):
    """4단계 — sp['pt'] 가 True 면 inst_pack PT 일정(날짜·시각·장소)을 PUT .../prep/presentation, 아니면 PT 칸 '대상 아님'.
    이미 날짜·시각·장소가 다 있거나 칸이 완료·대상 아님이면 쓰지 않는다."""
    bid = ctx["bid"]
    v = prep_view(api, bid)
    if v is None:
        return False, "상세를 읽지 못함", False
    pres = v.get("presentation") if isinstance(v.get("presentation"), dict) else {}
    if pres.get("date") and pres.get("start_time") and pres.get("place"):
        if (not sp.get("pt")) if want_na is None else want_na:
            return True, "이미 일시·장소 있음", True
        return _pt_mark_if_past(api, ctx, bid, pres.get("date"), "이미 일시·장소 있음", True)
    row = board_row(api, bid)
    mark = (((row or {}).get("cells") or {}).get("PT") or {}).get("mark_cd")
    if mark in ("DONE", "NA"):
        return True, "이미 PT 칸 " + mark, True
    na = (not sp.get("pt")) if want_na is None else want_na
    if na:
        if pres.get("date") or pres.get("start_time") or pres.get("place"):
            return True, "PT 일정이 일부 있어 '대상 아님'으로 바꾸지 않음(화면에서 확인)", True
        ok, msg, new = set_check(api, bid, "PT", "NA")
        return ok, ("PT 대상 아님" if ok else msg), ok and not new
    ev = pack_event(ctx.get("name"), "PT")
    if not ev or not ev.get("start_time") or not ev.get("place"):
        return False, "inst_pack 에 PT 일정(날짜·시각·장소)이 없음", False
    body = {"plan_date": ev["date"], "start_time": ev["start_time"], "place": ev["place"], "tbd": False,
            "base_rev": pres.get("base_rev") or 0, "plan_base_rev": pres.get("plan_base_rev") or 0}
    st, r = api.call("PUT", f"/bidcases/{bid}/prep/presentation", body, "prep_detail", "pt_save")
    if st >= 300:
        return False, "PT 일시·장소 저장 실패: " + why(st, r), False
    return _pt_mark_if_past(api, ctx, bid, ev["date"], f"PT {ev['date']} {ev['start_time']} {ev['place']}", False)


def _approver_of(api: Api, req_id):
    st, mine = api.call("GET", "/approval-requests?box=mine", None, "approvals_mine", "refresh")
    items = mine.get("items") if st == 200 and isinstance(mine, dict) else None
    req = next((x for x in items or [] if isinstance(x, dict) and str(x.get("req_id")) == str(req_id)), None)
    return next((s.get("approver_emp_no") for s in (req or {}).get("steps") or []
                 if isinstance(s, dict) and s.get("status") == "PENDING"), None)


def run_w_submit(api: Api, ctx: dict, sp: dict):
    """제출 — [제출](팀장 사내 확인 결재 요청) → 결재선 결재자 실제 승인 → 기관 제출일(sp['submitted_on']). 이미 된 단계는 건너뛴다."""
    bid = ctx["bid"]
    v = prep_view(api, bid)
    if v is None:
        return False, "상세를 읽지 못함", False
    ps = v.get("proposal_submit") or {}
    status = ps.get("status") or "NONE"
    did, req = [], ps.get("pending_req_id")
    if status == "NONE":
        if not ps.get("can_submit"):
            return False, f"제출할 수 없음(사유 {ps.get('submit_block')})", False
        st, r = api.call("POST", f"/bidcases/{bid}/prep/proposal-submit", {}, "prep_detail", "proposal_submit")
        if st >= 300 or not isinstance(r, dict):
            miss = ",".join(str(m.get("label") or m.get("code")) for m in _det(r).get("missing") or [] if isinstance(m, dict))
            return False, "제출 요청 실패: " + why(st, r) + (f" 빠진 과정={miss}" if miss else ""), False
        did.append("제출 요청")
        req = r.get("req_id")
        status = "SUBMITTED" if r.get("auto_approved") else "PENDING"
    if status == "PENDING":
        if req is None:
            return False, ", ".join(did + ["결재 번호를 찾지 못함"]), False
        who = _approver_of(api, req) or ctx.get("lead") or DEFAULT_LEAD
        st, r = ctx["mk_api"](who).call("POST", f"/approval-requests/{req}/decide", {"decision": "APPROVE", "comment": BOARD_COMMENT},
                                        "approvals_inbox", "approve")
        if st >= 300:
            return False, ", ".join(did + [f"팀장 사내 확인 승인({who}) 실패: " + why(st, r)]), False
        did.append(f"팀장 사내 확인 승인({who})")
    v = prep_view(api, bid) or {}
    ps = v.get("proposal_submit") or {}
    if ps.get("status") != "SUBMITTED":
        return False, ", ".join(did + [f"제출 상태가 {ps.get('status')}"]), False
    if (ps.get("submitted_on") or "")[:10] != sp["submitted_on"]:
        st, r = api.call("PUT", f"/bidcases/{bid}/prep/proposal-submit/submitted-on",
                         {"submitted_on": sp["submitted_on"], "base_rev": ps.get("submitted_rev") or 0}, "prep_detail", "submitted_on_set")
        if st >= 300:
            return False, ", ".join(did + ["기관 제출일 저장 실패: " + why(st, r)]), False
        did.append("기관 제출일 " + sp["submitted_on"])
    return True, ", ".join(did) or "이미 제출 완료", not did


def run_after_dates(api: Api, ctx: dict):
    """(성공, 설명 목록). AFTER_DATES 의 우선협상·협약서 목표일, 협약식 일정을 plan-dates 로(같은 값이면 쓰지 않음).
    이미 협약식 완료(건 끝남)면 날짜를 못 고치므로(409 CASE_CLOSED) 건너뛴다."""
    bid = ctx["bid"]
    rows = _table(AFTER_DATES, ctx.get("name")) or []
    if not rows:
        return True, []
    row = board_row(api, bid)
    if ((((row or {}).get("cells") or {}).get("CEREMONY") or {}).get("mark_cd")) == "DONE":
        return True, []
    did = []
    for step, want in rows:
        st, pl = api.call("GET", f"/bidcases/{bid}/prep/plan-dates", None, "prep_detail", "plan_open")
        if st != 200 or not isinstance(pl, dict):
            return False, did + ["날짜 읽기 실패: " + why(st, pl)]
        cur = next((x for x in pl.get("steps") or [] if isinstance(x, dict) and x.get("step_cd") == step), {})
        if (cur.get("plan_date") or "")[:10] == want:
            continue
        st, r = api.call("PUT", f"/bidcases/{bid}/prep/plan-dates/{step}", {"plan_date": want, "tbd": False, "base_rev": cur.get("rev_no") or 0},
                         "prep_detail", "plan_set")
        if st >= 300:
            return False, did + [f"{step} 날짜 저장 실패: " + why(st, r)]
        did.append(f"{step} 날짜 {want}")
    return True, did


def run_w_after(api: Api, ctx: dict):
    """3번 묶음 — (날짜 먼저) AFTER_PLAN 의 칸 값을 순서대로(이미 같으면 그대로, '진행'으로 저장된 칸은 '완료'로 새 개정). 제출이 끝난 건에만.
    협약식(CEREMONY=DONE)이 맨 마지막 — 그 뒤 건은 '협약 완료'로 끝난다(칸 저장은 계속 되지만 날짜는 못 고친다)."""
    bid = ctx["bid"]
    plan = _table(AFTER_PLAN, ctx.get("name"))
    if not plan:
        return False, "협약 표(AFTER_PLAN)에 없는 기관 — 결과·협약 칸을 쓰지 않음", False
    errs = after_date_errors(ctx.get("name"))
    if errs:
        return False, "협약 날짜 표(AFTER_DATES) 오류: " + ", ".join(errs), False
    if _submit_status(prep_view(api, bid)) != "SUBMITTED":
        return False, "제안서 제출이 끝나지 않아 결과·협약 칸을 쓰지 않음", False
    ok, did = run_after_dates(api, ctx)
    if not ok:
        return False, ", ".join(did), False
    for col, mark in plan:
        ok, msg, new = set_check(api, bid, col, mark)
        if not ok:
            return False, ", ".join(did + [msg]), False
        if new:
            did.append(f"{col}={mark}")
    return True, ", ".join(did) or "이미 있음", not did


def run_pt_na(api: Api, ctx: dict):
    """P10 — 미참여 건: PT 칸 '대상 아님'만. 공식 제출 마감이 지났는데 진행 중이면 제출 칸이 '지남'으로 보이므로 알린다(--end stop 필요)."""
    ok, msg, skip = run_w_pt(api, ctx, {"pt": False}, want_na=True)
    row = board_row(api, ctx["bid"]) or {}
    sub = ((row.get("proposal_prep") or {}).get("submit") or {})
    if sub.get("state") == "OVERDUE":
        msg += " — 주의: 제출 칸이 '지남'(공식 마감 경과·미제출)으로 보임, 미참여면 --end stop 으로 끝낼 것"
    return ok, msg, skip


def run_write_op(api: Api, op: str, ctx: dict):
    """P8~P10 단계 — (성공, 설명, 건너뜀). 상태를 먼저 읽어 이미 된 것은 쓰지 않는다(처음 실행·--continue 같은 함수)."""
    if not ctx.get("bid"):
        return False, "건 번호 없음", False
    if op == "pt_na":
        return run_pt_na(api, ctx)
    if op == "w_after":
        return run_w_after(api, ctx)
    sp = _table(SUBMIT_PLAN, ctx.get("name"))
    if not sp:
        return False, "제출 계획 표(SUBMIT_PLAN)에 없는 기관 — 공고 마감·제출일 근거가 없어 제안서 작성 단계를 만들지 않음", False
    errs = plan_errors(sp)
    if errs:
        return False, "제출 계획 표 날짜 오류: " + ", ".join(errs), False
    if op == "w_dates":
        return run_w_dates(api, ctx, sp)
    if op == "w_final":
        return run_w_final(api, ctx)
    if op == "w_docs":
        return run_w_docs(api, ctx)
    if op == "w_appr":
        return run_w_appr(api, ctx)
    if op == "w_pt":
        return run_w_pt(api, ctx, sp)
    return run_w_submit(api, ctx, sp)


WRITE_OPS = ("w_dates", "w_final", "w_docs", "w_appr", "w_pt", "w_submit", "w_after", "pt_na")


def parse_dates(items):
    """--dates "기관:FIN=YYYY-MM-DD,BIZ=...,BOARD=..." (여러 번) → {기관: {단계: 날짜}}. 형식 밖은 ValueError."""
    out = {}
    for it in items or []:
        name, _, rest = it.partition(":")
        name = name.strip()
        if not name or not rest.strip():
            raise ValueError(it)
        d = {}
        for part in rest.split(","):
            k, _, v = part.partition("=")
            k, v = k.strip().upper(), v.strip()
            if k not in DATE_KEY or not re.fullmatch(r"\d{4}-\d{2}-\d{2}", v):
                raise ValueError(it)
            date.fromisoformat(v)
            d[DATE_KEY[k]] = v
        out[name] = d
    return out


def dates_of(dates, it):
    return dates.get(it.get("name")) or dates.get(it.get("key")) or {}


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
    if op == "summary":
        ok, msg, _ = run_summary(api, bid, ctx.get("inst"))
        return ok, msg
    if op in ("t1", "t2"):
        st, r = api.call("POST", f"{base}/tasks/{op.upper()}/check", {}, "prep_detail", "check")
        return st < 300, why(st, r) if st >= 300 else "ok"
    if op == "t3":
        pf = ctx.get("profit_file")
        if pf and Path(pf).is_file():
            # 같은 샘플 xlsx(잘 읽히는 값)를 이름만 '수익성분석표_<기관>' 으로 바꿔 올린다(내용·확장자 그대로)
            suffix = Path(pf).suffix.lower()
            name = f"수익성분석표_{_safe_name(ctx.get('name'))}{suffix}" if ctx.get("name") else "profit_demo" + suffix
            blob = Path(pf).read_bytes()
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
    if op == "it_assign":   # 전산 담당 배정 결재 승인 → 작업함 작업(TASKS)이 생겨야 제안서 작업이력에 나온다
        ok, msg = ensure_it_assign(api, ctx, bid)
        if not ok:
            return False, msg
        t, tmsg = team_task(api, TEAM_SALES, bid)
        if t is None:
            return False, "작업함 영업 작업이 생기지 않음: " + tmsg
        return True, msg or "ok"
    if op == "attach_fill":
        ok, msg, _ = run_attach_fill(api, ctx)
        return ok, msg
    if op in STAGE_OPS:
        ok, msg, _ = run_stage_op(api, op, ctx)
        return ok, msg
    if op in WRITE_OPS:
        ok, msg, _ = run_write_op(api, op, ctx)
        return ok, msg
    return False, "알 수 없는 단계"


# --continue 용 '이미 됨' 응답 코드(서버: 칸·단계 재저장은 STALE_CHECK/STALE_STAGE, 과제·시작 재호출은 STATE_CHANGED — 모두 409)
ALREADY_CODES = ("STALE_CHECK", "STALE_STAGE", "STATE_CHANGED", "ALREADY", "DONE", "CHECKED")


def _locked_as_done(api: Api, op: str, ctx: dict, res):
    """--continue: 제출이 끝난 건은 서버가 작성 내용을 잠가(409 LEAD_LOCKED) 사전준비·제안서 작성 앞단 op 가 실패한다.
    그 경우만 '이미 됨(잠금)'으로 건너뛴다. 제출 완료(w_submit 과 같은 기준 SUBMITTED)를 확인했을 때만, w_after 는 제외(실패 그대로)."""
    ok, msg, skip = res
    if ok or op == "w_after" or "LEAD_LOCKED" not in (msg or ""):
        return res
    if _submit_status(prep_view(api, ctx.get("bid"))) != "SUBMITTED":
        return res
    return True, "이미 됨(제출 완료로 잠금: " + msg + ")", True


def run_op_cont(api: Api, op: str, ctx: dict):
    """--continue: (성공 여부, 설명, 건너뜀 여부). 현재 상태(GET .../prep)로 먼저 거르고, 확인이 안 되면 실행해 보고
    '이미 됨' 409 는 통과시킨다. 그 외 실패는 run_op 와 같이 (False, 사유, False)."""
    bid = ctx.get("bid")
    st, d = api.call("GET", f"/bidcases/{bid}/prep", None, "prep_detail", "refresh")
    d = d if st == 200 and isinstance(d, dict) else {}
    state_cd = d.get("state_cd")
    tasks = {t.get("task_cd"): t for t in (d.get("tasks") or []) if isinstance(t, dict)}
    if op == "start":
        if state_cd == "OPEN_PENDING":
            return False, "개설 신청(결재)이 진행 중이라 시작할 수 없음", False
        if state_cd and state_cd != "CONFIRMED":
            return True, f"이미 시작됨(상태 {state_cd})", True
        if d.get("assignees"):
            return True, "담당자가 이미 지정됨", True
    elif op == "summary":
        ok, msg, skip = run_summary(api, bid, ctx.get("inst"))   # 확정돼 있으면 건너뜀, 409 류는 실패로 그대로 보고(확정 취소 건 등)
        return ok, msg, skip
    elif op in STAGE_OPS:
        # 상태를 읽어 이미 된 구획은 건너뛴다. 409 류는 그대로 실패로 보고(다시 묻지 않는다). 단 제출 완료 건의 LEAD_LOCKED 는 '이미 됨(잠금)'
        return _locked_as_done(api, op, ctx, run_stage_op(api, op, ctx))
    elif op in WRITE_OPS:
        return _locked_as_done(api, op, ctx, run_write_op(api, op, ctx))   # P8~P10 — 같은 방식(상태를 읽어 이미 된 것은 건너뜀)
    elif op in ("t1", "t2", "t3"):
        t = tasks.get(op.upper())
        if t and (t.get("state") == "DONE" or (op == "t3" and t.get("confirmed_attach_id"))):
            return True, "이미 완료", True
    ok, msg = run_op(api, op, ctx)
    if not ok and op != "t3" and msg.startswith("HTTP 409") and any(c in msg for c in ALREADY_CODES):
        return True, "이미 됨(" + msg + ")", True
    return _locked_as_done(api, op, ctx, (ok, msg, False))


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
    lead_end = a.end in ("stop", "void")   # 중단·입찰 무산은 영업팀장 한 번의 호출(결재 없음)
    who = f"영업팀장 {a.lead}" if lead_end else f"담당자 {api.emp}"
    print("\n끝낼 목록(" + END_LABEL[a.end] + ", " + who + "):")
    for n, b in plan:
        print(f"  - {n} (건 {b})")
    if a.dry_run:
        print("\n--dry-run: 읽기만 했습니다(쓰기 호출 없음).")
        return 0
    if not a.yes and input("\n위 건을 끝냅니다(끝난 건은 메모·승인안을 더 쓸 수 없음). 진행할까요? (y/N) ").strip().lower() not in ("y", "yes"):
        print("취소했습니다.")
        return 0
    lead = Api(a.base, a.lead, extra) if lead_end else None
    for name, bid in plan:
        st, r = end_call(api, lead, a.end, bid)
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
                    help="--inst 의 모든 기관에 이 PLAN 단계(P1~P10 중 하나)를 적용(PINNED 무시). 없으면 앞 기관부터 PLAN(P1~P5) 하나씩. "
                         "P6~P10 은 이 옵션으로만 쓴다(P8 제출 완료·P9 제출+협약 진행·P10 미참여 PT 대상 아님)")
    ap.add_argument("--as-of", default=DEMO_DAY,
                    help="P6·P7 기준일(기본 시연일 %s). 개최일이 이 날보다 뒤인 위원회는 완료하지 않고 진행 중으로 둔다" % DEMO_DAY)
    ap.add_argument("--dates", action="append", default=[],
                    help='P6·P7 개최일 지정 "기관이름:FIN=YYYY-MM-DD,BIZ=YYYY-MM-DD,BOARD=YYYY-MM-DD"(여러 번, 일부만 가능). '
                         "없으면 서버에 있는 개최일 → inst_pack 일정 순. 지정하면 서버 값과 달라도 바꾼다")
    ap.add_argument("--end", choices=["lost", "contracted", "stop", "void"],
                    help="--inst 기관의 이미 있는 진행 건을 이 종류(탈락·협약 완료·중단·입찰 무산)로 끝낸다. 새 건은 만들지 않음. "
                         "void 는 제출을 마친 건만(유찰, 팀장). 메모·회의록 적재 뒤에 쓴다")
    ap.add_argument("--it", default=DEFAULT_IT, help="P8·P9 제안서 전산 담당 사번(배정 요청 대상, 전산 작업 담당)")
    ap.add_argument("--it-lead", default=DEFAULT_IT_LEAD, help="P8·P9 전산 담당 배정 결재·전산 작업 결재 사번(결재선 결재자가 다르면 그 사람)")
    ap.add_argument("--head", default=DEFAULT_HEAD, help="P8·P9 영업 작업(제안서 확정본) 최종 결재 영업부장 사번")
    ap.add_argument("--lead", default=DEFAULT_LEAD,
                    help="영업팀장 사번 — --end stop(중단은 팀장만)과 P7 이사회 자료 결재 승인(결재선 결재자가 다르면 그 결재자로 승인하고 알린다)")
    ap.add_argument("--viewer", help="진행률을 읽어 볼 영업부장·임원 사번(읽기 전용, 선택)")
    ap.add_argument("--profit-file", default=str(SAMPLE_XLSX) if SAMPLE_XLSX.is_file() else "", help="4단계에 올릴 수익성 분석표(xlsx·pdf)")
    ap.add_argument("--header", action="append", default=[], help='앞단 인증용 추가 머리글 "이름: 값"(여러 번 가능)')
    ap.add_argument("--continue", dest="cont", action="store_true",
                    help="이미 진행 건이 있는 기관을 건너뛰지 않고 PLAN 단계까지 이어서 진행(이미 된 단계는 건너뜀, 제안 확정은 다시 하지 않음)")
    ap.add_argument("--allow-remote", action="store_true", help="쓰기 실행(--dry-run 아님, --end 포함)을 localhost 가 아닌 --base 에도 허용(시연 PC 서버가 확실할 때만)")
    ap.add_argument("--watch", help='관심(♥) 기관 이름들 "기관,기관" — ♥ 를 켜고 관심 준비 건을 4단계(수익성 확정)까지 + 샘플 첨부. --emp 계정으로. 시연 10곳·올해 목표 기관은 건너뜀')
    ap.add_argument("--history-inst", help='이력용 끝난 건 기관 "기관:종류,기관,auto:N"(종류 lost·contracted·stop, 생략하면 돌려 가며). --history-emp 계정이 만든다')
    ap.add_argument("--history-emp", default="", help="이력용 건을 만들 같은 팀(공공기관팀) 다른 계정 사번(기본 %s, 대리 G 와 달라야 함)" % DEFAULT_HISTORY_EMP)
    ap.add_argument("--history-untarget", action="store_true",
                    help="--history-emp 담당의 끝난 이력 건 중 올해 활성 목표가 남은 기관의 목표를 '목표 제외'로 뺀다(이미 돌린 PC 정리, --head 영업부장 계정으로 결재 없이). --dry-run 지원")
    ap.add_argument("--attach-fill", action="store_true", help="--inst 기관(기본 시연 10곳)의 이미 있는 건에 단계별 샘플 첨부(빈 종류만)")
    ap.add_argument("--attach-kinds", help="--attach-fill 종류 쉼표 목록(기본 전부: %s)" % ",".join(ATTACH_ALL))
    a = ap.parse_args(argv)
    try:
        date.fromisoformat(a.as_of)
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", a.as_of):
            raise ValueError(a.as_of)
        dates = parse_dates(a.dates)
    except ValueError:
        print('중단: --as-of 는 YYYY-MM-DD, --dates 는 "기관이름:FIN=YYYY-MM-DD,BIZ=YYYY-MM-DD,BOARD=YYYY-MM-DD" 형식입니다.')
        return 2
    modes = [m for m, on in (("--end", a.end), ("--watch", a.watch), ("--history-inst", a.history_inst), ("--history-untarget", a.history_untarget), ("--attach-fill", a.attach_fill)) if on]
    if len(modes) > 1:
        print(f"중단: {', '.join(modes)} 는 한 번에 하나만 쓸 수 있습니다(따로 나눠 실행).")
        return 2
    attach_kinds = ATTACH_ALL
    if a.attach_kinds:
        attach_kinds = tuple(k.strip().upper() for k in a.attach_kinds.split(",") if k.strip())
        if not a.attach_fill or not attach_kinds or any(k not in ATTACH_ALL for k in attach_kinds):
            print("중단: --attach-kinds 는 --attach-fill 과 함께, 값은 " + ",".join(ATTACH_ALL) + " 중에서 고르세요.")
            return 2
    hist = ([], 0)
    if a.history_inst:
        try:
            hist = parse_history(a.history_inst)
        except ValueError:
            print('중단: --history-inst 는 "기관:lost|contracted|stop" 또는 "기관" 또는 "auto:개수"(쉼표로 여러 개) 형식입니다.')
            return 2
        if not hist[0] and not hist[1]:
            print("중단: --history-inst 에 기관이 없습니다.")
            return 2
    extra = {}
    for h in a.header:
        k, _, v = h.partition(":")
        if k.strip() and v.strip():
            extra[k.strip()] = v.strip()
    host = (urlsplit(a.base).hostname or "").lower()
    if host not in ("localhost", "127.0.0.1", "::1"):
        if not a.dry_run and not a.allow_remote:
            print(f"중단: 쓰기 동작(--dry-run 아님)인데 --base 가 로컬이 아닙니다({host}). 시연 PC 서버가 확실하면 --allow-remote 를 붙이세요.")
            return 2
        print(f"주의: --base 가 로컬이 아닙니다({host}) — 시연 PC 서버가 맞는지 확인하세요.")
    if a.history_untarget:
        return history_untarget(a, extra)
    if a.history_inst:   # 다른 계정(--history-emp)으로 따로 준비 — 시연자 계정의 목표·현황에는 손대지 않는다
        return history_cases(a, extra, hist[0], hist[1])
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

    if a.watch:
        return watch_cases(api, a, bt, insts, extra)

    # 기관 고르기(이름 → DB)
    names = [n.strip() for n in a.inst.split(",") if n.strip()] if a.inst else (DEMO10 if a.attach_fill else DEFAULT_NAMES)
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
    if a.attach_fill:
        return attach_cases(api, a, bt, picked, attach_kinds)

    # 건 배정(고정 기관 먼저, 나머지는 PLAN 순서)
    plans = {p[0]: p for p in PLAN}
    todo, free = [], [p for p in PLAN if p[0] not in STAGE_ALL_ONLY]   # P6·P7 은 --stage-all 로만(기본 배정 P1~P5 그대로)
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
        has = bool(ex and ex.get("bid_case_id"))
        mark = ("  [이어서 진행]" if a.cont else "  [이미 진행 건 있음 — 건너뜀]") if has else ""
        print(f"  - {it['name']}({it['type']}) → {p[1]} [{p[3]}]{mark}")
        if p[0] in ("P8", "P9"):   # 제안서 작성·제출 날짜와 협약 값 근거를 미리 보인다(읽기만)
            sp = _table(SUBMIT_PLAN, it["name"])
            if not sp:
                print("      ! 제출 계획 표(SUBMIT_PLAN)에 없음 — 제안서 작성 1단계에서 멈춤")
            else:
                errs = plan_errors(sp)
                pt = pack_event(it["name"], "PT") if sp.get("pt") else None
                print(f"      작성기한 {sp['due']} · 공고 마감 {sp['notice_due']} · 기관 제출일 {sp['submitted_on']} · PT "
                      + (f"{pt['date']} {pt.get('start_time')} {pt.get('place')}" if pt else ("대상 아님" if not sp.get("pt") else "inst_pack 에 없음(멈춤)"))
                      + (" ! 날짜 오류: " + ", ".join(errs) if errs else ""))
                print(f"      전산 담당 {a.it}(배정 결재 {a.it_lead}) / 확정본 결재 팀장 {a.lead} → 부장 {a.head} / 제출 확인 결재 {a.lead}(결재선 결재자가 다르면 그 사람)")
            if p[0] == "P9":
                ap_ = _table(AFTER_PLAN, it["name"])
                print("      협약 및 사후 관리: " + (", ".join(f"{c}={m}" for c, m in ap_) if ap_ else "! 협약 표(AFTER_PLAN)에 없음 — 마지막 단계에서 멈춤"))
                ad_ = _table(AFTER_DATES, it["name"])
                if ad_:
                    ae_ = after_date_errors(it["name"])
                    print("      협약 날짜: " + ", ".join(f"{c} {d}" for c, d in ad_) + (" ! 날짜 오류: " + ", ".join(ae_) if ae_ else ""))
        if p[0] in ("P6", "P7", "P8", "P9"):   # 위원회 값·개최일 근거를 미리 보인다(읽기만)
            if not values_for(it["name"]):
                print("      ! 승인 값 표에 없음 — 위원회를 열지 않은(미참여) 기관일 수 있어 5단계에서 멈춤")
            pd = dict(pack_dates(it["name"]), **dates_of(dates, it))
            print("      개최일 후보(우선순위 --dates > 서버에 이미 있는 값 > inst_pack 일정): " + (", ".join(f"{k}={v}" for k, v in pd.items()) or "없음")
                  + f" / 기준일 {a.as_of}")
            vv = values_for(it["name"])
            if p[0] == "P7" and vv:
                bm = board_model(vv)
                c4 = bm["c4"]
                print(f"      이사회 자료 값(억원): 출연금 {bm['inst_total'][0]:g}·예비비 {bm['inst_total'][1]:g}·전산 {bm['inst_total'][2]:g}"
                      f" / 회수기간 {c4['payback']}년·NPV {c4['npv']}·IRR {c4['irr']}% / 결재 승인 {a.lead}(결재선 결재자가 다르면 그 사람)")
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
    mk_api = lambda emp: Api(a.base, emp, extra)   # P7 이사회 자료 결재 승인용(결재선 결재자 사번)
    for it, p in todo:
        ex = cur.get(it["id"])
        if ex and ex.get("bid_case_id") and a.cont:
            if ex.get("case_status") != "ACTIVE":
                result.append((it["name"], p[1], f"진행 중이 아님(현재 {ex.get('case_status')}) — 이어가지 않음 (건 {ex.get('bid_case_id')})"))
                continue
            ctx = {"inst": it["id"], "multi": bool(bt.get("multi_subject")), "profit_file": a.profit_file,
                   "bid": ex["bid_case_id"], "target_no": ex.get("target_no"),
                   "name": it["name"], "as_of": a.as_of, "dates": dates_of(dates, it), "lead": a.lead, "mk_api": mk_api,
                   "it": a.it, "it_lead": a.it_lead, "head": a.head}
            did, skipped, fail = [], [], None
            for op in p[2]:
                if op == "confirm":
                    continue
                ok, msg, skip = run_op_cont(api, op, ctx)
                if not ok:
                    fail = f"{LABEL[op]} 에서 멈춤: {msg}"
                    break
                (skipped if skip else did).append(LABEL[op])
            tail = f" [이어서 진행 — 새로 함: {', '.join(did) or '없음'} / 이미 됨: {', '.join(skipped) or '없음'}] (건 {ctx['bid']})"
            result.append((it["name"], p[1], (fail or "이어서 진행됨") + tail))
            continue
        if ex and ex.get("bid_case_id"):
            result.append((it["name"], p[1], f"이미 있음 — 현재 {ex.get('case_status')} / 추진 {ex.get('phase_cd')} (건 {ex.get('bid_case_id')})"))
            continue
        if "confirm" not in p[2]:   # P10 처럼 이미 있는 건에만 쓰는 단계 — 목표 지정·새 건을 만들지 않는다
            result.append((it["name"], p[1], "진행 건이 없어 건너뜀(이 단계는 새 건을 만들지 않음)"))
            continue
        ctx = {"inst": it["id"], "multi": bool(bt.get("multi_subject")), "profit_file": a.profit_file,
               "name": it["name"], "as_of": a.as_of, "dates": dates_of(dates, it), "lead": a.lead, "mk_api": mk_api,
               "it": a.it, "it_lead": a.it_lead, "head": a.head}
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
