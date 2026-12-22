"""bootstrap_demo.py 단위 시험 — 서버·DB 없음. 실행: python -m unittest discover -s kgi-ggreport-web/tools/demo -p "test_bootstrap_demo.py" """
import copy
import json
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import bootstrap_demo as bd   # noqa: E402
import seed_demo_progress as sdp   # noqa: E402
import inst_pack_load as ipl   # noqa: E402

BASE = json.loads((HERE / "demo_baseline.json").read_text(encoding="utf-8"))
G, F = "1655734", "4826153"


def case(name, cid="C1", origin="GOAL", **kw):
    c = {"name": name, "cid": cid, "origin": origin, "origin_emp": "", "state": "OPEN", "confirmed_by": G, "year": "2026",
         "opened": True, "active": {G}, "all": {G}, "result": "", "ceremony": "", "agree": "", "submit": "", "pt": "",
         "submit_date": "", "has_task": True, "attach": {"NOTICE", "T3"}}
    c.update(kw)
    return c


def data_with(cases=(), tgts=(), insts=()):
    return {"meta": {"db": "ggreportdb", "host": "h", "version_comment": "MySQL Community", "migration": "123",
                     "l01": 1, "lead": 1, "unit": 1},
            "accounts": {}, "cases": list(cases), "tgts": list(tgts), "insts": set(insts), "nps": [], "cnt": {}}


class BaselineFile(unittest.TestCase):
    def test_valid(self):
        self.assertEqual(bd.validate_baseline(BASE), [])

    def test_matches_seed_tool(self):
        self.assertEqual({i["name"] for i in BASE["demo10"]}, set(sdp.DEMO10))
        for i in BASE["demo10"]:
            self.assertIn(i["pack"], ipl.SHORTS)

    def test_stage_tables(self):
        for i in BASE["demo10"]:
            if i["stage"] in ("P8", "P9"):
                self.assertIn(i["name"], sdp.SUBMIT_PLAN)
            if i["stage"] == "P9":
                self.assertIn(i["name"], sdp.AFTER_PLAN)
            if i["group"] == "join":
                self.assertIn(i["name"], sdp.COMMITTEE_VALUES)
        for f in BASE["fix_dates"]:
            self.assertEqual(f["submit_day"], sdp.SUBMIT_PLAN[f["name"]]["submitted_on"])

    def test_koroad_is_p9_contracted(self):
        k = [i for i in BASE["demo10"] if i["name"] == "한국도로교통공단"][0]
        self.assertEqual((k["stage"], k["end"]), ("P9", "contracted"))

    def test_bad_values(self):
        def errs(mut):
            b = copy.deepcopy(BASE)
            mut(b)
            return bd.validate_baseline(b)
        self.assertTrue(errs(lambda b: b["demo10"][0].update(name="국민'연금")))
        self.assertTrue(errs(lambda b: b["watch"]["items"].append({"name": "auto:3"})))
        self.assertTrue(errs(lambda b: b["history"]["items"].append({"name": "가나", "kind": "contracted"})))
        self.assertTrue(errs(lambda b: b["demo10"].pop()))
        self.assertTrue(errs(lambda b: b["watch"]["items"].append({"name": "국민연금공단"})))
        self.assertTrue(errs(lambda b: b["watch"]["items"].append({"name": "사립학교교직원연금공단"})))   # goal_extra 와 겹침
        self.assertTrue(errs(lambda b: b["demo10"][8].update(db_name="국민'연금")))


class Judging(unittest.TestCase):
    def test_end_kind(self):
        self.assertEqual(bd.end_kind(case("a", result="LOST")), "lost")
        self.assertEqual(bd.end_kind(case("a", ceremony="DONE")), "contracted")
        self.assertEqual(bd.end_kind(case("a", state="CANCELLED", result="WON")), "void_contract")
        self.assertEqual(bd.end_kind(case("a", state="CANCELLED", opened=True)), "stop")
        self.assertIsNone(bd.end_kind(case("a")))

    def test_demo10_missing(self):
        res = bd.judge(BASE, data_with())
        d = [r for r in res["items"] if r["group"] == "demo10"]
        self.assertTrue(all(r["status"] == "없음" and "create" in r["needs"] for r in d))

    def test_other_owner(self):
        c = case("국민연금공단", active={"9999999"}, all={"9999999"})
        res = bd.judge(BASE, data_with([c]))
        r = [x for x in res["items"] if x["name"] == "국민연금공단"][0]
        self.assertEqual(r["status"], "다름")
        self.assertTrue(r["blocked"])
        self.assertTrue(any(x["name"] == "국민연금공단" for x in res["residual"]))

    def test_two_cases_leaves_residual(self):
        cs = [case("국민연금공단", "C1"), case("국민연금공단", "C2")]
        res = bd.judge(BASE, data_with(cs))
        r = [x for x in res["items"] if x["name"] == "국민연금공단"][0]
        self.assertTrue(r["blocked"])
        self.assertEqual(len([x for x in res["residual"] if x["kind"] == "R2"]), 1)

    def test_end_mismatch(self):
        c = case("인천교통공사", result="WON", submit="DONE", submit_date="2026-10-27")   # 기준은 lost
        c["state"] = "OPEN"
        res = bd.judge(BASE, data_with([c]))
        r = [x for x in res["items"] if x["name"] == "인천교통공사"][0]
        self.assertEqual(r["status"], "다름")
        self.assertIn("end", r["needs"])

    def test_history_goal_left(self):
        b = copy.deepcopy(BASE)
        b["history"]["items"] = [{"name": "가나공단", "kind": "lost"}]
        c = case("가나공단", result="LOST", active=set(), all={F})
        t = {"name": "가나공단", "kind": "GOAL", "watch_emp": "", "editor": ""}
        r = [x for x in bd.judge(b, data_with([c], [t]))["items"] if x["name"] == "가나공단"][0]
        self.assertIn("untarget", r["needs"])

    def test_residual_watch_outside(self):
        t = {"name": "엉뚱기관", "kind": "WATCH", "watch_emp": G, "editor": ""}
        res = bd.judge(BASE, data_with([], [t]))
        self.assertEqual([r["kind"] for r in res["residual"]], ["R3"])

    def test_pending_flags_problem(self):
        b = copy.deepcopy(BASE)
        b["history"]["status"] = "PENDING"
        res = bd.judge(b, data_with())
        self.assertTrue(res["pending"])
        self.assertTrue(bd.has_problem(res))

    def test_baseline_status_fixed_and_unused(self):
        self.assertEqual(BASE["watch"]["status"], "FIXED")
        self.assertEqual(BASE["history"]["status"], "UNUSED")
        self.assertEqual([i["name"] for i in BASE["watch"]["items"]], ["국토연구원", "근로복지공단본부"])
        self.assertEqual([i["name"] for i in BASE["goal_extra"]], ["사립학교교직원연금공단"])
        res = bd.judge(BASE, data_with())
        self.assertEqual(res["pending"], [])
        self.assertEqual(res["unused"], [("history", "UNUSED")])

    def test_unused_history_does_not_force_exit_1(self):
        # 모든 기준이 맞고 잔여 0이면 history 가 UNUSED 여도 문제 없음
        res = {"items": [{"status": "맞음"}], "residual": [], "pending": bd.unfixed_groups(BASE)}
        self.assertFalse(bd.has_problem(res))
        b = copy.deepcopy(BASE)
        b["history"]["status"] = "PENDING"
        self.assertEqual(bd.unfixed_groups(b), [("history", "PENDING")])

    def test_db_name_alias_matches_and_not_residual(self):
        dn = "재단법인경기도시장상권진흥원"
        self.assertIn(dn, bd.all_names(BASE))
        self.assertNotIn("경기도시장상권진흥원", bd.all_names(BASE))
        c = case(dn, "GMR1", pt="NA")
        t = {"name": dn, "kind": "GOAL", "watch_emp": "", "editor": ""}
        res = bd.judge(BASE, data_with([c], [t]))
        r = [x for x in res["items"] if x["group"] == "demo10" and x["name"] == "경기도시장상권진흥원"][0]
        self.assertEqual(r["status"], "맞음", r["notes"])
        self.assertFalse([x for x in res["residual"] if x["name"] == dn])

    def test_goal_extra_not_residual(self):
        n = "사립학교교직원연금공단"
        c = case(n, "SAKU1")
        t = {"name": n, "kind": "GOAL", "watch_emp": "", "editor": ""}
        res = bd.judge(BASE, data_with([c], [t], [n]))
        g = [x for x in res["items"] if x["group"] == "goal_extra"][0]
        self.assertEqual(g["status"], "맞음")
        self.assertFalse([x for x in res["residual"] if x["name"] == n])
        self.assertFalse([x for x in res["items"] if x["group"] == "watch" and x["name"] == n])

    def test_ended_cases_attach_exempt(self):
        for name, kw in (("한국도로교통공단", dict(result="WON", ceremony="DONE", submit_date="2026-10-20")),
                         ("서울교통공사", dict(result="WON", ceremony="DONE", submit_date="2026-07-09")),
                         ("인천교통공사", dict(result="LOST", submit_date="2026-10-27"))):
            c = case(name, "E-" + name, submit="DONE", attach=set(), **kw)
            res = bd.judge(BASE, data_with([c]))
            r = [x for x in res["items"] if x["group"] == "demo10" and x["name"] == name][0]
            self.assertNotIn("attach", r["needs"], name)
            self.assertFalse(any("첨부" in n for n in r["notes"]), (name, r["notes"]))
        # 면제가 아닌 기관(국민연금공단)은 첨부 빠짐을 계속 잡는다
        c = case("국민연금공단", attach=set())
        r = [x for x in bd.judge(BASE, data_with([c]))["items"] if x["group"] == "demo10" and x["name"] == "국민연금공단"][0]
        self.assertIn("attach", r["needs"])

    def test_fix_dates(self):
        c = case("한국도로교통공단", submit="DONE", submit_date="2026-10-01", ceremony="DONE", pt="NA")
        res = bd.judge(BASE, data_with([c]))
        r = [x for x in res["items"] if x["group"] == "fix_dates" and x["name"] == "한국도로교통공단"][0]
        self.assertIn("fix_dates", r["needs"])


class Planning(unittest.TestCase):
    def test_history_only_missing_no_auto(self):
        b = copy.deepcopy(BASE)
        names = ["기관%d" % i for i in range(10)]
        b["history"]["items"] = [{"name": n, "kind": "lost"} for n in names]
        cases = [case(n, "H%d" % i, result="LOST", active=set(), all={F}) for i, n in enumerate(names[:7])]
        plan = bd.plan_load(b, bd.judge(b, data_with(cases)))
        cmd = [c for t, cs in plan["steps"] for c in cs if "--history-inst" in c][0]
        self.assertIn("기관7:lost,기관8:lost,기관9:lost", cmd)
        self.assertNotIn("기관0", cmd)
        self.assertNotIn("auto", cmd)

    def test_all_good_has_no_history_step(self):
        b = copy.deepcopy(BASE)
        b["history"]["items"] = [{"name": "가나", "kind": "lost"}]
        c = case("가나", result="LOST", active=set(), all={F})
        plan = bd.plan_load(b, bd.judge(b, data_with([c])))
        self.assertFalse([1 for t, cs in plan["steps"] for x in cs if "--history-inst" in x])

    def test_blocked_institution_in_manual_only(self):
        c = case("국민연금공단", active={"9999999"}, all={"9999999"})
        plan = bd.plan_load(BASE, bd.judge(BASE, data_with([c])))
        self.assertTrue(any("국민연금공단" in m for m in plan["manual"]))
        for t, cs in plan["steps"]:
            for x in cs:
                if "--inst" in x:
                    self.assertNotIn("국민연금공단", x)


class SqlAndGuards(unittest.TestCase):
    def test_build_sql_has_no_write(self):
        self.assertFalse(bd.sql_has_write(bd.build_sql(BASE)))
        self.assertTrue(bd.sql_has_write("  " + "DEL" + "ETE FROM USERS;"))

    def test_source_has_no_write_words(self):
        src = (HERE / "bootstrap_demo.py").read_text(encoding="utf-8")
        for w in ("INS" + "ERT", "UPD" + "ATE", "DEL" + "ETE"):
            self.assertNotIn(w, src)

    def test_rewrite_verify(self):
        text = "x\n" + bd.EMPS_LINE + "\ny\n"
        self.assertEqual(bd.rewrite_verify(text, False).count("SET @emps = '';"), 1)
        self.assertEqual(bd.rewrite_verify(text, True), text)
        with self.assertRaises(bd.Stop):
            bd.rewrite_verify("nothing", True)
        real = (HERE / "seed_verify_demo.sql").read_text(encoding="utf-8")
        self.assertEqual(real.count(bd.EMPS_LINE), 1)

    def test_guards(self):
        class A:
            host, db = "localhost", "ggreportdb_prod"
        with self.assertRaises(bd.Stop):
            bd.assert_args(A)
        A.host, A.db = "10.0.0.5", "ggreportdb"
        with self.assertRaises(bd.Stop):
            bd.assert_args(A)
        d = data_with()
        d["meta"]["l01"] = 0
        with self.assertRaises(bd.Stop):
            bd.check_guard(d)
        bd.check_guard(data_with())

    def test_parse_rows(self):
        rows = bd.parse_rows("META\tggreportdb\th\tMySQL\t123\t1\t1\t1\nINST\t가나\n")
        d = bd.build_data(rows)
        self.assertEqual(d["meta"]["migration"], "123")
        self.assertEqual(d["insts"], {"가나"})


class Diff(unittest.TestCase):
    def test_diff(self):
        s = bd.snapshot(bd.judge(BASE, data_with()))
        self.assertEqual(bd.diff_snapshots(s, copy.deepcopy(s)), [])
        s2 = copy.deepcopy(s)
        s2["cnt"]["BID_PREP"] = 1
        self.assertEqual(len(bd.diff_snapshots(s, s2)), 1)

    def test_cmd_diff_exit(self):
        s = bd.snapshot(bd.judge(BASE, data_with()))
        with tempfile.TemporaryDirectory() as d:
            p1, p2 = Path(d) / "a.json", Path(d) / "b.json"
            p1.write_text(json.dumps(s), encoding="utf-8")
            p2.write_text(json.dumps(s), encoding="utf-8")
            self.assertEqual(bd.main(["diff", str(p1), str(p2)]), 0)


if __name__ == "__main__":
    unittest.main()
