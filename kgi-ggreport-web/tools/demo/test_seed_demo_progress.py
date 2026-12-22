"""seed_demo_progress.py --end 단위 시험 — 서버 없이 Api 를 가짜로 바꿔 호출 기록만 본다.
실행: python -m unittest discover -s kgi-ggreport-web/tools/demo -p "test_seed_demo_progress.py"
"""
import contextlib
import io
import unittest

import seed_demo_progress as S

INSTS = [{"institution_id": "I1", "name_ko": "한국부동산원", "type": "PUBLIC"},
         {"institution_id": "I2", "name_ko": "한국전력공사", "type": "PUBLIC"},
         {"institution_id": "I3", "name_ko": "국민연금공단", "type": "PUBLIC"}]
ITEMS = [{"institution_id": "I1", "bid_case_id": "B1", "case_status": "ACTIVE"},
         {"institution_id": "I2", "bid_case_id": "B2", "case_status": "DROPPED"},
         {"institution_id": "I3"}]   # 목표만 있고 건 없음
CALLS = []
FILES = []          # (경로, 올린 파일 이름)
RESP = {}           # (메서드, 경로) → (상태, 본문) — 기본 응답을 덮어쓴다
EXTRA_INSTS = []    # 기관 목록에 더할 기관


class FakeApi:
    def __init__(self, base, emp, extra=None):
        self.base, self.emp = base, emp

    def call(self, method, path, body=None, screen="bid_board", button="refresh", files=None, more=None):
        CALLS.append((self.emp, method, path, body, screen, button))
        if files is not None:
            FILES.append((path, files[0]))
        if (method, path) in RESP:
            return RESP[(method, path)]
        if path == "/me/org":
            return 200, {"name": "시험"}
        if path == "/bid-targets":
            return 200, {"can_edit": True, "goal_change_mode": "DIRECT", "items": ITEMS}
        if path == "/institutions":
            return 200, INSTS + EXTRA_INSTS
        return 200, {}


def run(*args, resp=None, extra_insts=None):
    CALLS.clear()
    FILES.clear()
    RESP.clear()
    RESP.update(resp or {})
    EXTRA_INSTS[:] = extra_insts or []
    orig = S.Api
    S.Api = FakeApi
    out = io.StringIO()
    try:
        with contextlib.redirect_stdout(out):
            code = S.main(list(args))
    finally:
        S.Api = orig
    writes = [c for c in CALLS if c[1] != "GET"]
    return code, out.getvalue(), writes


NAMES = "한국부동산원,한국전력공사,국민연금공단"


class EndTest(unittest.TestCase):
    def test_dry_run_makes_no_write_call(self):
        for kind in ("lost", "contracted", "stop"):
            code, out, writes = run("--inst", NAMES, "--end", kind, "--dry-run")
            self.assertEqual(code, 0)
            self.assertEqual(writes, [], kind)
            self.assertIn("한국부동산원 (건 B1)", out)

    def test_skips_ended_and_missing_case(self):
        _code, out, writes = run("--inst", NAMES, "--end", "lost", "--yes")
        self.assertIn("한국전력공사: 진행 중이 아님", out)
        self.assertIn("국민연금공단: 진행 건 없음", out)
        self.assertEqual([w[2] for w in writes], ["/bidcases/B1/prep/board-checks/RESULT"])
        self.assertEqual(writes[0][3], {"mark_cd": "LOST", "base_rev": 0})

    def test_stop_uses_lead_and_cancel_prep_button(self):
        _code, _out, writes = run("--inst", "한국부동산원", "--end", "stop", "--yes")
        self.assertEqual(len(writes), 1)
        emp, method, path, body, screen, button = writes[0]
        self.assertEqual((emp, method, path, screen, button),
                         (S.DEFAULT_LEAD, "POST", "/bidcases/B1/prep/cancel", "prep_detail", "cancel_prep"))
        self.assertTrue(body["reason"])

    def test_contracted_marks_ceremony_done(self):
        _code, _out, writes = run("--inst", "한국부동산원", "--end", "contracted", "--yes")
        self.assertEqual(writes[0][2], "/bidcases/B1/prep/board-checks/CEREMONY")
        self.assertEqual(writes[0][3]["mark_cd"], "DONE")

    def test_nothing_to_end_when_all_skipped(self):
        code, out, writes = run("--inst", "한국전력공사", "--end", "stop", "--yes")
        self.assertEqual(code, 0)
        self.assertEqual(writes, [])
        self.assertIn("끝낼 건이 없습니다", out)


class RemoteGuardTest(unittest.TestCase):
    def test_end_on_remote_host_aborts_without_calls(self):
        for base in ("http://10.1.2.3:8080", "http://example.internal"):
            code, out, writes = run("--base", base, "--inst", NAMES, "--end", "lost", "--yes")
            self.assertNotEqual(code, 0, base)
            self.assertEqual(writes, [], base)
            self.assertEqual(CALLS, [], base)
            self.assertIn("--allow-remote", out)

    def test_end_on_remote_host_allowed_with_flag(self):
        code, _out, writes = run("--base", "http://10.1.2.3:8080", "--inst", "한국부동산원", "--end", "lost", "--yes", "--allow-remote")
        self.assertEqual(code, 0)
        self.assertEqual(len(writes), 1)

    def test_p7_write_on_remote_host_aborts_without_calls(self):
        code, out, writes = run("--base", "http://10.1.2.3:8080", "--inst", "한국부동산원", "--yes")
        self.assertEqual(code, 2)
        self.assertEqual(writes, [])
        self.assertEqual(CALLS, [])
        self.assertIn("--allow-remote", out)

    def test_end_on_localhost_needs_no_flag(self):
        for base in ("http://localhost:8080", "http://127.0.0.1:8080"):
            code, _out, writes = run("--base", base, "--inst", "한국부동산원", "--end", "lost", "--yes")
            self.assertEqual(code, 0, base)
            self.assertEqual(len(writes), 1, base)


class ParseAndPlanTest(unittest.TestCase):
    """12-22 시연 확장 — 순수 함수(서버 없음)."""

    def test_parse_history(self):
        fixed, auto = S.parse_history("가나공사:lost, 다라공사 ,auto:3,마바공사:STOP,auto:2")
        self.assertEqual(fixed, [("가나공사", "lost"), ("다라공사", None), ("마바공사", "stop")])
        self.assertEqual(auto, 5)

    def test_parse_history_rejects_bad_forms(self):
        for bad in ("가나공사:폐지", "auto:x", "auto:0", "auto:99", ":lost"):
            with self.assertRaises(ValueError, msg=bad):
                S.parse_history(bad)

    def test_assign_kinds_cycles_blanks_by_position(self):
        got = S.assign_kinds([("a", None), ("b", "stop"), ("c", None), ("d", None)])
        self.assertEqual(got, [("a", "lost"), ("b", "stop"), ("c", "lost"), ("d", "stop")])
        kinds = [k for _n, k in S.assign_kinds([(str(i), None) for i in range(12)])]
        self.assertEqual({k: kinds.count(k) for k in S.HIST_KINDS}, {"lost": 6, "contracted": 0, "stop": 6})   # 협약 완료는 목표 제외가 안 돼 자동 배정에서 뺀다
        self.assertEqual(S.assign_kinds([("a", "contracted")]), [("a", "contracted")])   # 직접 적으면 그대로

    def test_pick_auto_skips_used_demo10_and_blocked_types(self):
        insts = [{"institution_id": "A", "name_ko": "나공사", "type": "PUBLIC"},
                 {"institution_id": "B", "name_ko": "가공사", "type": "PUBLIC"},
                 {"institution_id": "C", "name_ko": "국민연금공단", "type": "PUBLIC"},   # 시연 10곳
                 {"institution_id": "D", "name_ko": "다시청", "type": "LOCAL"},         # 팀 소관 아님
                 {"institution_id": "E", "name_ko": "라공사", "type": "PUBLIC"}]        # 이미 목표 목록에 있음
        bt = {"items": [{"institution_id": "E"}],
              "goal_scope": {"restricted": True, "allowed_types": ["PUBLIC"], "blocked_types": ["LOCAL"]}}
        got = S.pick_auto(insts, bt, S.DEMO10, 5)
        self.assertEqual([g["name"] for g in got], ["가공사", "나공사"])   # 이름순, 5곳 요청이지만 2곳뿐
        self.assertEqual([g["name"] for g in S.pick_auto(insts, bt, S.DEMO10, 1)], ["가공사"])

    def test_pick_auto_skip_ids_drops_institutions_with_active_prep(self):
        insts = [{"institution_id": "A", "name_ko": "가공사", "type": "PUBLIC"},
                 {"institution_id": "B", "name_ko": "나공사", "type": "PUBLIC"},
                 {"institution_id": "C", "name_ko": "다공사", "type": "PUBLIC"}]
        bt = {"items": []}
        self.assertEqual([g["name"] for g in S.pick_auto(insts, bt, [], 2)], ["가공사", "나공사"])
        got = S.pick_auto(insts, bt, [], 2, skip_ids={"A"})   # 가공사에 진행 중인 준비 건 — 다음 후보로 채움
        self.assertEqual([g["name"] for g in got], ["나공사", "다공사"])

    def test_is_prep_active_conflict_matches_409_message(self):
        self.assertTrue(S.is_prep_active_conflict(S.why(409, {"code": "PREP_ALREADY_ACTIVE", "message": "이미 진행 중"})))
        self.assertFalse(S.is_prep_active_conflict(S.why(409, {"code": "ALREADY_GOAL"})))
        self.assertFalse(S.is_prep_active_conflict(None))

    def test_attach_plan_skips_have_non_target_pt_and_locked(self):
        todo, skip = S.attach_plan(["NOTICE", "FIN_DOC", "BIZ_DOC", "PT_DOC", "AGREE_DOC", "PROP_APPR"],
                                   have={"NOTICE"}, holds={"FIN_COMMITTEE": "NON_TARGET", "BIZ_COMMITTEE": "TARGET"},
                                   pt_na=True, locked=True)
        self.assertEqual(todo, ["AGREE_DOC"])   # 제출 결재 뒤에는 PT·협약 자료만 열려 있다(PrepLeadLock.OPEN_ATTACH_KINDS)
        self.assertEqual(dict(skip), {"NOTICE": "이미 있음", "FIN_DOC": "단계가 '대상 아님'", "BIZ_DOC": "제출 결재 뒤라 잠김",
                                      "PT_DOC": "PT 가 '대상 아님'", "PROP_APPR": "제출 결재 뒤라 잠김"})

    def test_attach_blob_renames_and_reads_sample(self):
        name, data = S.attach_blob("NOTICE", "국민연금 공단")
        self.assertEqual(name, "입찰공고문_국민연금_공단.pdf")
        self.assertTrue(data.startswith(b"%PDF"))
        self.assertIsNone(S.attach_blob("RATE_PRE", "x"))   # 샘플이 없는 종류

    def test_every_attach_kind_has_sample_or_is_t3(self):
        for k in S.ATTACH_ALL:
            if k != "T3":
                self.assertIn(k, S.ATTACH_SAMPLES, k)
                self.assertTrue((S.SAMPLE_DIR / S.ATTACH_SAMPLES[k][0] / S.ATTACH_SAMPLES[k][1]).is_file(), k)


class ModeTest(unittest.TestCase):
    def test_modes_are_exclusive(self):
        code, out, writes = run("--watch", "가공사", "--end", "lost", "--yes")
        self.assertEqual(code, 2)
        self.assertEqual(CALLS, [])
        self.assertIn("한 번에 하나", out)

    def test_bad_attach_kinds_or_history_exit_before_any_call(self):
        for args in (["--attach-fill", "--attach-kinds", "NOPE"], ["--attach-kinds", "NOTICE"],
                     ["--history-inst", "가공사:폐지"], ["--history-inst", ","]):
            code, _out, writes = run(*args)
            self.assertEqual(code, 2, args)
            self.assertEqual(CALLS, [], args)

    def test_watch_dry_run_skips_demo10_and_existing_goals_without_writes(self):
        extra = [{"institution_id": "I4", "name_ko": "한국철도공사", "type": "PUBLIC"}]
        code, out, writes = run("--watch", "한국철도공사,국민연금공단,한국전력공사,없는기관", "--dry-run", extra_insts=extra)
        self.assertEqual(code, 0)
        self.assertEqual(writes, [])
        self.assertIn("국민연금공단: 시연 10곳과 겹침", out)
        self.assertIn("한국전력공사: 목표 목록에 이미 있음", out)
        self.assertIn("DB에 없어 건너뜀: 없는기관", out)
        self.assertIn("한국철도공사(PUBLIC) → ♥ 켬 + 관심 준비 건", out)

    def test_watch_run_begins_watch_prep_then_advances_to_profit_and_attaches(self):
        extra = [{"institution_id": "I4", "name_ko": "한국철도공사", "type": "PUBLIC"}]
        resp = {("POST", "/preps/watch/begin"): (201, {"bid_case_id": "W1", "started": True}),
                ("GET", "/bidcases/W1/prep/attachments"): (200, []),
                ("POST", "/bidcases/W1/prep/attachments"): (201, {"attach_id": 5})}
        code, out, writes = run("--watch", "한국철도공사", "--yes", extra_insts=extra, resp=resp)
        self.assertEqual(code, 0)
        begin = [w for w in writes if w[2] == "/preps/watch/begin"]
        self.assertEqual(len(begin), 1)
        self.assertEqual(begin[0][0], S.DEFAULT_EMP)
        self.assertEqual(begin[0][3], {"institution_id": "I4"})
        self.assertEqual((begin[0][4], begin[0][5]), ("bid_board", "watch_prep"))   # PrepUiIds.forWatchConfirm 이 받는 화면·버튼
        self.assertIn("/bidcases/W1/prep/tasks/T3/confirmed-file", [w[2] for w in writes])
        names = [n for p, n in FILES if p == "/bidcases/W1/prep/attachments"]
        self.assertIn("수익성분석표_한국철도공사.xlsx", names)   # 샘플 xlsx 를 이름만 바꿔
        self.assertIn("입찰공고문_한국철도공사.pdf", names)
        self.assertIn("RFP붙임_평가기준표_한국철도공사.docx", names)
        self.assertIn("만들어짐", out)
        self.assertNotIn("/bidcases/W1/prep/start", [w[2] for w in writes])   # begin 이 이미 담당·진행 중으로 시작한다

    def test_watch_begin_failure_is_reported_and_stops_that_institution(self):
        extra = [{"institution_id": "I4", "name_ko": "한국철도공사", "type": "PUBLIC"}]
        resp = {("POST", "/preps/watch/begin"): (409, {"detail": {"code": "ALREADY_GOAL", "message": "올해 목표"}})}
        code, out, writes = run("--watch", "한국철도공사", "--yes", extra_insts=extra, resp=resp)
        self.assertEqual(code, 0)
        self.assertIn("관심 건 만들기 실패: HTTP 409 ALREADY_GOAL", out)
        self.assertEqual(len(writes), 1)

    def test_history_dry_run_lists_kinds_and_warns_under_10(self):
        extra = [{"institution_id": "I4", "name_ko": "한국철도공사", "type": "PUBLIC"},
                 {"institution_id": "I5", "name_ko": "가나다공사", "type": "PUBLIC"},
                 {"institution_id": "I6", "name_ko": "나다라공사", "type": "PUBLIC"}]
        code, out, writes = run("--history-inst", "한국전력공사:lost,한국철도공사,국민연금공단:stop,auto:2", "--dry-run", extra_insts=extra)
        self.assertEqual(code, 0)
        self.assertEqual(writes, [])
        self.assertIn(f"이력용 계정 {S.DEFAULT_HISTORY_EMP}", out)
        self.assertIn("국민연금공단: 시연 10곳과 겹침", out)
        self.assertIn("한국철도공사(PUBLIC) → 목표→사전준비→분석·수익성→전산 배정(작업함)→첨부→중단", out)   # 종류 생략 → 순번대로(탈락·중단만)
        self.assertIn("가나다공사(PUBLIC) → 목표→사전준비→분석·수익성→전산 배정(작업함)→첨부→탈락", out)
        self.assertIn("나다라공사(PUBLIC) → 목표→사전준비→분석·수익성→전산 배정(작업함)→첨부→중단", out)
        self.assertNotIn("협약 완료", out)
        self.assertIn("주의: 4곳", out)

    def test_history_emp_must_differ_from_demo_account(self):
        code, out, writes = run("--history-inst", "한국전력공사", "--history-emp", S.DEFAULT_EMP, "--yes")
        self.assertEqual(code, 2)
        self.assertEqual(CALLS, [])

    def test_history_run_uses_history_account_for_everything_then_ends_case(self):
        resp = {("GET", "/bid-targets"): (200, {"can_edit": True, "goal_change_mode": "DIRECT", "year": 2026, "items": []}),
                ("GET", "/bid-targets?year=2026"): (200, {"items": [{"institution_id": "I2", "target_no": 3}]}),
                ("POST", "/preps"): (201, {"bid_case_id": "H1"}),
                ("POST", "/bidcases/H1/prep/attachments"): (201, {"attach_id": 5}),
                ("GET", "/bidcases/H1/prep/attachments"): (200, []),
                ("POST", "/bidcases/H1/proposal-assignees/requests"): (200, {"mode": "DIRECT"}),
                ("GET", "/tasks?team=%EC%98%81%EC%97%85"): (200, [{"bid_case_id": "H1", "task_id": "T1", "status": "대기"}])}
        code, out, writes = run("--history-inst", "한국전력공사:lost", "--yes", resp=resp)
        self.assertEqual(code, 0)
        self.assertNotIn(S.DEFAULT_EMP, {w[0] for w in writes})   # 시연자(대리 G)로는 한 줄도 쓰지 않는다(팀장 중단·부장 목표 제외는 따로 씀)
        self.assertIn(S.DEFAULT_HISTORY_EMP, {w[0] for w in writes})
        paths = [w[2] for w in writes]
        self.assertEqual(paths[0], "/bid-targets/changes")
        for p in ("/preps", "/bidcases/H1/prep/start", "/bidcases/H1/proposal-assignees/requests"):
            self.assertIn(p, paths)
        self.assertLess(paths.index("/bidcases/H1/proposal-assignees/requests"), paths.index("/bidcases/H1/prep/board-checks/RESULT"))
        self.assertEqual(paths[-2], "/bidcases/H1/prep/board-checks/RESULT")   # 첨부·작업함 작업 뒤에 끝냄
        self.assertEqual(writes[-2][3], {"mark_cd": "LOST", "base_rev": 0})
        self.assertEqual((writes[-1][0], writes[-1][2]), (S.DEFAULT_LEAD, "/bidcases/H1/prep/cancel"))   # 이어서 팀장 중단 처리(준비 상태 CANCELLED)
        names = [n for p, n in FILES]
        for n in ("입찰공고문_한국전력공사.pdf", "금리승인_안건자료_한국전력공사.pdf", "출연금심의_안건자료_한국전력공사.pdf",
                  "이사회_추가자료_한국전력공사.docx", "수익성분석표_한국전력공사.xlsx"):
            self.assertIn(n, names)
        self.assertIn("끝남(탈락)", out)

    def test_history_stop_is_done_by_team_lead(self):
        resp = {("GET", "/bid-targets"): (200, {"can_edit": True, "goal_change_mode": "DIRECT", "year": 2026, "items": []}),
                ("GET", "/bid-targets?year=2026"): (200, {"items": [{"institution_id": "I2", "target_no": 3}]}),
                ("POST", "/preps"): (201, {"bid_case_id": "H1"}),
                ("POST", "/bidcases/H1/prep/attachments"): (201, {"attach_id": 5}),
                ("GET", "/bidcases/H1/prep/attachments"): (200, []),
                ("POST", "/bidcases/H1/proposal-assignees/requests"): (200, {"mode": "DIRECT"}),
                ("GET", "/tasks?team=%EC%98%81%EC%97%85"): (200, [{"bid_case_id": "H1", "task_id": "T1", "status": "대기"}])}
        _code, _out, writes = run("--history-inst", "한국전력공사:stop", "--yes", resp=resp)
        emp, method, path, body, screen, button = writes[-1]
        self.assertEqual((emp, method, path, screen, button), (S.DEFAULT_LEAD, "POST", "/bidcases/H1/prep/cancel", "prep_detail", "cancel_prep"))

    def test_history_stops_before_ending_when_a_step_fails(self):
        resp = {("GET", "/bid-targets"): (200, {"can_edit": True, "goal_change_mode": "DIRECT", "year": 2026, "items": []}),
                ("GET", "/bid-targets?year=2026"): (200, {"items": [{"institution_id": "I2", "target_no": 3}]}),
                ("POST", "/preps"): (201, {"bid_case_id": "H1"}),
                ("POST", "/bidcases/H1/prep/attachments"): (201, {"attach_id": 5}),
                ("POST", "/bidcases/H1/proposal-assignees/requests"): (409, {"detail": {"code": "NOT_ALLOWED", "message": "x"}})}
        code, out, writes = run("--history-inst", "한국전력공사:lost", "--yes", resp=resp)
        self.assertEqual(code, 0)
        self.assertNotIn("/bidcases/H1/prep/board-checks/RESULT", [w[2] for w in writes])
        self.assertIn("전산 담당 배정", out)
        self.assertIn("끝내지 않음", out)

    def test_history_run_untargets_goal_after_end_with_head_account(self):
        resp = {("GET", "/bid-targets"): (200, {"can_edit": True, "goal_change_mode": "DIRECT", "year": 2026, "items": []}),
                ("GET", "/bid-targets?year=2026"): (200, {"items": [{"institution_id": "I2", "target_no": 3, "rev_no": 1,
                                                                     "kind_cd": "GOAL", "action_cd": "SAVE"}]}),
                ("POST", "/preps"): (201, {"bid_case_id": "H1"}),
                ("POST", "/bidcases/H1/prep/attachments"): (201, {"attach_id": 5}),
                ("GET", "/bidcases/H1/prep/attachments"): (200, []),
                ("POST", "/bidcases/H1/proposal-assignees/requests"): (200, {"mode": "DIRECT"}),
                ("GET", "/tasks?team=%EC%98%81%EC%97%85"): (200, [{"bid_case_id": "H1", "task_id": "T1", "status": "대기"}])}
        _code, out, writes = run("--history-inst", "한국전력공사:lost", "--yes", resp=resp)
        emp, method, path, body, screen, button = writes[-1]
        self.assertEqual((emp, method, path), (S.DEFAULT_HEAD, "POST", "/institutions/I2/bid-targets/3/cancel"))
        self.assertEqual(body, {"base_rev_no": 1, "cancel_reason_cd": "ETC", "cancel_reason_etc": S.UNTARGET_REASON[1]})
        self.assertEqual((writes[-2][0], writes[-2][2]), (S.DEFAULT_LEAD, "/bidcases/H1/prep/cancel"))   # 목표 제외 직전 팀장 중단 처리
        self.assertEqual(writes[-3][2], "/bidcases/H1/prep/board-checks/RESULT")   # 끝낸 뒤에 뺀다
        self.assertIn("끝남(탈락) (건 H1) · 중단 처리 · 목표 제외함", out)

    def test_untarget_goal_is_idempotent_when_goal_already_gone(self):
        api = FakeApi("http://localhost:8080", "1")
        CALLS.clear()
        RESP.clear()
        RESP[("GET", "/bid-targets?year=2026")] = (200, {"items": [{"institution_id": "I2", "kind_cd": "GOAL", "action_cd": "CANCEL", "target_no": 3, "rev_no": 2}]})
        ok, msg = S.untarget_goal(FakeApi("http://localhost:8080", "H"), api, "I2", 2026)
        self.assertTrue(ok)
        self.assertIn("목표 이미 없음", msg)
        self.assertEqual([c for c in CALLS if c[1] != "GET"], [])

    def test_history_untarget_dry_run_lists_without_writes_and_run_cancels(self):
        items = [{"institution_id": "I2", "institution_name": "한국전력공사", "target_no": 3, "rev_no": 1, "kind_cd": "GOAL",
                  "action_cd": "SAVE", "bid_case_id": "H1", "case_status": "DROPPED"},
                 {"institution_id": "I1", "institution_name": "한국부동산원", "target_no": 4, "rev_no": 1, "kind_cd": "GOAL",
                  "action_cd": "SAVE", "bid_case_id": "B1", "case_status": "ACTIVE"},    # 진행 중 — 손대지 않음
                 {"institution_id": "I3", "institution_name": "국민연금공단", "target_no": 5, "rev_no": 1, "kind_cd": "GOAL",
                  "action_cd": "SAVE", "bid_case_id": "G9", "case_status": "DROPPED"}]   # 내 건 아님(대리 G 담당) — 손대지 않음
        resp = {("GET", "/prep-board?include_ended=1"): (200, {"rows": [{"bid_case_id": "H1", "is_mine": True}, {"bid_case_id": "G9", "is_mine": False}]}),
                ("GET", "/bid-targets?year=2026"): (200, {"items": items}),
                ("GET", "/bid-targets"): (200, {"can_edit": True, "goal_change_mode": "DIRECT", "year": 2026, "items": items})}
        code, out, writes = run("--history-untarget", "--dry-run", resp=resp)
        self.assertEqual((code, writes), (0, []))
        self.assertIn("1곳", out)
        self.assertIn("한국전력공사", out)
        self.assertIn("중단 처리 후 목표 제외", out)
        self.assertNotIn("한국부동산원 (건", out)
        code, out, writes = run("--history-untarget", "--yes", resp=resp)
        self.assertEqual([(w[0], w[2]) for w in writes],
                         [(S.DEFAULT_LEAD, "/bidcases/H1/prep/cancel"), (S.DEFAULT_HEAD, "/institutions/I2/bid-targets/3/cancel")])
        self.assertIn("한국전력공사: 중단 처리 · 목표 제외함", out)

    def test_history_untarget_contracted_kept_and_already_stopped_goes_straight_to_untarget(self):
        def row(inst, no, bid, st):
            return {"institution_id": inst, "institution_name": "기관" + inst, "target_no": no, "rev_no": 1, "kind_cd": "GOAL",
                    "action_cd": "SAVE", "bid_case_id": bid, "case_status": st}
        items = [row("I1", 3, "H1", "CONTRACTED"), row("I2", 4, "H2", "STOPPED"), row("I3", 5, "H3", "CANCELLED")]
        resp = {("GET", "/prep-board?include_ended=1"): (200, {"rows": [{"bid_case_id": b, "is_mine": True} for b in ("H1", "H2", "H3")]}),
                ("GET", "/bid-targets?year=2026"): (200, {"items": items}),
                ("GET", "/bid-targets"): (200, {"can_edit": True, "goal_change_mode": "DIRECT", "year": 2026, "items": items})}
        code, out, writes = run("--history-untarget", "--yes", resp=resp)
        self.assertEqual(code, 0)
        self.assertEqual([(w[0], w[2]) for w in writes],
                         [(S.DEFAULT_HEAD, "/institutions/I2/bid-targets/4/cancel"), (S.DEFAULT_HEAD, "/institutions/I3/bid-targets/5/cancel")])   # 중단 호출 없이 바로 제외
        self.assertIn("기관I1: 협약 완료 건이라 목표 제외 불가 — 남음", out)

    def test_history_contracted_explicit_warns_and_does_not_cancel_or_untarget(self):
        resp = {("GET", "/bid-targets"): (200, {"can_edit": True, "goal_change_mode": "DIRECT", "year": 2026, "items": []}),
                ("GET", "/bid-targets?year=2026"): (200, {"items": [{"institution_id": "I2", "target_no": 3, "rev_no": 1,
                                                                     "kind_cd": "GOAL", "action_cd": "SAVE"}]}),
                ("POST", "/preps"): (201, {"bid_case_id": "H1"}),
                ("POST", "/bidcases/H1/prep/attachments"): (201, {"attach_id": 5}),
                ("GET", "/bidcases/H1/prep/attachments"): (200, []),
                ("POST", "/bidcases/H1/proposal-assignees/requests"): (200, {"mode": "DIRECT"}),
                ("GET", "/tasks?team=%EC%98%81%EC%97%85"): (200, [{"bid_case_id": "H1", "task_id": "T1", "status": "대기"}])}
        _code, out, writes = run("--history-inst", "한국전력공사:contracted", "--yes", resp=resp)
        self.assertIn("협약 완료 건은 목표에서 뺄 수 없어 목표 화면에 남습니다", out)
        paths = [w[2] for w in writes]
        self.assertNotIn("/bidcases/H1/prep/cancel", paths)
        self.assertFalse(any(p.endswith("/cancel") for p in paths))
        self.assertIn("끝남(협약 완료)", out)

    def test_attach_fill_dry_run_reads_only_and_plans_blank_kinds(self):
        resp = {("GET", "/bidcases/B1/prep/attachments"): (200, [{"task_cd": "NOTICE", "valid": True}, {"task_cd": "T4", "valid": False}])}
        code, out, writes = run("--attach-fill", "--inst", "한국부동산원", "--dry-run", resp=resp)
        self.assertEqual(code, 0)
        self.assertEqual(writes, [])
        self.assertIn("올릴 예정: T3, T4, FIN_DOC", out)   # NOTICE 는 이미 있어 빠지고, 무효 처리된 T4 는 다시 올린다
        self.assertIn("NOTICE(이미 있음)", out)

    def test_attach_fill_defaults_to_demo10_names(self):
        code, out, writes = run("--attach-fill", "--dry-run")
        self.assertEqual(code, 0)
        self.assertIn("한국부동산원", out)
        self.assertIn("진행 건 없음", out)   # 가짜 기관 목록에는 10곳 중 일부만 있고 건이 없는 곳은 건너뜀

    def test_attach_fill_uploads_only_requested_kinds(self):
        resp = {("GET", "/bidcases/B1/prep/attachments"): (200, []),
                ("POST", "/bidcases/B1/prep/attachments"): (201, {"attach_id": 7})}
        code, out, writes = run("--attach-fill", "--inst", "한국부동산원", "--attach-kinds", "notice,biz_doc", "--yes", resp=resp)
        self.assertEqual(code, 0)
        self.assertEqual([b["task_cd"] for _e, _m, _p, b, _s, _b in writes], ["NOTICE", "BIZ_DOC"])
        self.assertEqual([n for _p, n in FILES], ["입찰공고문_한국부동산원.pdf", "출연금심의_안건자료_한국부동산원.pdf"])

    def test_attach_fill_treats_non_target_409_as_not_applicable(self):
        resp = {("GET", "/bidcases/B1/prep/attachments"): (200, []),
                ("POST", "/bidcases/B1/prep/attachments"): (409, {"detail": {"code": "STAGE_NON_TARGET", "message": "x"}})}
        code, out, _writes = run("--attach-fill", "--inst", "한국부동산원", "--attach-kinds", "FIN_DOC", "--yes", resp=resp)
        self.assertEqual(code, 0)
        self.assertIn("FIN_DOC 건너뜀(STAGE_NON_TARGET)", out)
        self.assertNotIn("! ", out)


class T3NameTest(unittest.TestCase):
    def test_t3_upload_renames_sample_by_institution(self):
        CALLS.clear()
        FILES.clear()
        RESP.clear()
        RESP[("POST", "/bidcases/B9/prep/attachments")] = (201, {"attach_id": 3})
        orig = S.Api
        S.Api = FakeApi
        try:
            api = FakeApi("http://localhost:8080", "1655734")
            ok, _msg = S.run_op(api, "t3", {"bid": "B9", "name": "서울 교통공사", "profit_file": str(S.SAMPLE_XLSX)})
        finally:
            S.Api = orig
        self.assertTrue(ok)
        self.assertEqual(FILES, [("/bidcases/B9/prep/attachments", "수익성분석표_서울_교통공사.xlsx")])


class SummaryHeadTest(unittest.TestCase):
    P = "/bidcases/B1/prep/forms/INST_SUMMARY"

    def _api(self, confirms):
        calls = []
        seq = list(confirms)

        class Api2:
            emp = "1"

            def call(self, method, path, body=None, screen="x", button="y", files=None, more=None):
                calls.append((method, path, screen, button))
                if method == "GET":
                    return 200, {"confirmed": False, "cur_ver": 1}
                if path.endswith("/confirm"):
                    return seq.pop(0)
                if path.endswith("/heads"):
                    return 201, {"state": "CURRENT"}
                return 200, {"cur_ver": 2}
        return Api2(), calls

    def test_empty_head_name_is_filled_once_and_confirmed(self):
        miss = (409, {"detail": {"code": "FORM_INCOMPLETE", "message": "x", "missing_keys": ["head_name"]}})
        api, calls = self._api([miss, (200, {})])
        ok, msg, skip = S.run_summary(api, "B1", "I1")
        self.assertEqual((ok, skip), (True, False))
        self.assertIn("필수 칸 시연값으로 채움: head_name", msg)
        heads = [c for c in calls if c[1] == "/institutions/I1/heads"]
        self.assertEqual(heads, [("POST", "/institutions/I1/heads", "head_card", "head_add")])
        self.assertEqual(len([c for c in calls if c[1].endswith("/confirm")]), 2)

    def test_no_head_call_when_confirm_succeeds_or_other_keys_missing(self):
        api, calls = self._api([(200, {})])
        self.assertEqual(S.run_summary(api, "B1", "I1"), (True, "ok", False))
        self.assertFalse([c for c in calls if c[1].endswith("/heads")])
        other = (409, {"detail": {"code": "FORM_INCOMPLETE", "missing_keys": ["bid_kind"]}})
        api, calls = self._api([other])
        ok, msg, _ = S.run_summary(api, "B1", "I1")
        self.assertFalse(ok)
        self.assertIn("칸=bid_kind", msg)
        self.assertFalse([c for c in calls if c[1].endswith("/heads")])


class DemoScheduleRuleTest(unittest.TestCase):
    """12-22 사용자 요건 — PT 는 공고 마감일과 같은 주(월~일) 안, 선정 건은 협약 시작일 앞에 협약·사후 관리가 순차로 끝남(완료일 ≤ 12-22)."""
    TODAY = "2026-12-22"
    SQL = S.Path(S.__file__).resolve().parent / "seed_fix_check_dates.sql"
    ORDER = (["RESULT", "PRIORITY_NEGO", "AGREE_LEGAL"]
             + ["CONTRACT_AUDIT", "CONTRACT_MONITOR", "CONTRACT_STRATEGY", "CONTRACT_PROPERTY", "CONTRACT_LEGAL", "CONTRACT_BRANCH"]
             + ["ATM", "KB_CARD", "IT_BUILD", "VIP", "RATE_APPROVAL"] + ["CEREMONY"])

    @staticmethod
    def _week(day):
        d = S.date.fromisoformat(day)
        return d.isocalendar()[:2]   # (연, 주 번호) — 월요일 시작

    def _sql_days(self, inst):
        """칸 날짜 표에서 그 기관의 (칸, 칸값, 날짜) 목록."""
        import re
        text = self.SQL.read_text(encoding="utf-8")
        return [(c, m, d) for n, c, m, d in re.findall(r"\('([^']+)',\s*'(\w+)',\s*'([^']+)',\s*'(\d{4}-\d\d-\d\d)'\)", text) if n == inst]

    def test_pt_is_in_same_week_as_notice_due(self):
        for name in ("한국도로교통공단", "사립학교교직원연금공단", "서울교통공사"):
            sp = S.SUBMIT_PLAN[name]
            ev = S.pack_event(name, "PT")
            self.assertIsNotNone(ev, name)
            self.assertEqual(self._week(ev["date"]), self._week(sp["notice_due"]), f"{name} PT {ev['date']} / 공고 마감 {sp['notice_due']}")
            self.assertGreaterEqual(ev["date"], sp["submitted_on"], name)

    def test_koroad_pt_and_saku_pt_values(self):
        self.assertEqual(S.pack_event("한국도로교통공단", "PT")["date"], "2026-10-22")
        self.assertEqual(S.pack_event("사립학교교직원연금공단", "PT")["date"], "2026-12-24")

    def test_koroad_has_contract_plan_and_valid_dates(self):
        self.assertEqual(S.AFTER_PLAN["한국도로교통공단"][-1], ("CEREMONY", "DONE"))   # 협약식이 맨 마지막
        self.assertEqual([c for c, _m in S.AFTER_PLAN["한국도로교통공단"]], self.ORDER)
        self.assertEqual(S.after_date_errors("한국도로교통공단", self.TODAY), [])

    def test_koroad_after_dates_are_sequential_and_before_contract_start(self):
        days = self._sql_days("한국도로교통공단")
        done = {}
        for c, m, d in days:
            if m in ("*", "DONE"):
                done[c] = d
        prev = S.SUBMIT_PLAN["한국도로교통공단"]["submitted_on"]
        pt = done["PT"]
        self.assertEqual(pt, S.pack_event("한국도로교통공단", "PT")["date"])
        prev = pt
        for col in self.ORDER:
            self.assertIn(col, done, col)
            self.assertGreaterEqual(done[col], prev, f"{col} {done[col]} 가 앞 칸({prev})보다 이름")
            prev = done[col]
        self.assertLessEqual(max(done.values()), self.TODAY)
        self.assertLess(done["CEREMONY"], "2027-01-13")
        # 협약식은 사후 관리 5칸보다 뒤(맨 마지막)
        self.assertGreater(done["CEREMONY"], max(done[c] for c in ("ATM", "KB_CARD", "IT_BUILD", "VIP", "RATE_APPROVAL")))
        # seed AFTER_DATES 와 SQL 날짜가 같다
        for step, day in S.AFTER_DATES["한국도로교통공단"]:
            self.assertEqual(done[step], day, step)

    def test_koroad_pack_contract_is_selected_by_our_bank(self):
        import json
        p = json.loads((S.PACK_DIR / "koroad.json").read_text(encoding="utf-8"))
        last = p["bank_contracts"][-1]
        self.assertEqual((last["bank_name"], last["our_result"]), ("KB국민은행", "선정"))
        self.assertTrue(str(last["note"]).count("2027-01-13") >= 1)
        self.assertNotIn("나라장터 미등록", json.dumps(p, ensure_ascii=False))


if __name__ == "__main__":
    unittest.main()
