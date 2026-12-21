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


class FakeApi:
    def __init__(self, base, emp, extra=None):
        self.base, self.emp = base, emp

    def call(self, method, path, body=None, screen="bid_board", button="refresh", files=None):
        CALLS.append((self.emp, method, path, body, screen, button))
        if path == "/me/org":
            return 200, {"name": "시험"}
        if path == "/bid-targets":
            return 200, {"can_edit": True, "goal_change_mode": "DIRECT", "items": ITEMS}
        if path == "/institutions":
            return 200, INSTS
        return 200, {}


def run(*args):
    CALLS.clear()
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


if __name__ == "__main__":
    unittest.main()
