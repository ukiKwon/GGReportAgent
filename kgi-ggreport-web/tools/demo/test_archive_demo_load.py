"""archive_demo_load.py 단위 시험 — 서버·DB 없이 자료 JSON 과 순수 함수만 본다.
실행: python -m unittest discover -s kgi-ggreport-web/tools/demo -p "test_archive_demo_load.py"   (또는 python archive_demo_load.py --selftest)
"""
import copy
import unittest

import archive_demo_load as L


class DataTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = L.load_json(L.DATA_FILE)
        cls.tpl = L.load_json(L.ANSWERS_TEMPLATE)

    def test_data_passes(self):
        self.assertEqual(L.validate_data(self.data), [])

    def test_answers_template_passes(self):
        self.assertEqual(L.validate_answers(self.tpl, self.data), [])

    def test_counts(self):
        self.assertEqual(len(self.data["memos"]), 80)
        self.assertEqual(len(self.data["minutes"]), 4)

    def test_no_display_marker_anywhere_and_short(self):
        texts = list(self.data["set_names"].values())
        for m in self.data["memos"]:
            texts.append(m["text"])
            self.assertLessEqual(len(m["text"]), 500)
        for mn in self.data["minutes"]:
            texts.append(mn["title"])
            texts += [t for _sp, t in mn["items"]]
            texts += [t for _k, t in mn["summary"]]
        for it in self.tpl["items"]:
            texts.append(it["question"])
            for s in it["sentences"]:
                texts.append(s["text"])
                texts += [c["contains"] for c in s["cites"]]
        for t in texts:
            self.assertEqual(L.forbidden_hits(t), [], t)
            self.assertFalse(t.startswith("["), t)
        self.assertNotIn("marker", self.data)

    def test_roles_are_sales_or_lead_only(self):
        self.assertEqual({m["role"] for m in self.data["memos"]}, {"영업", "팀장"})

    def test_validation_catches_breakage(self):
        bad = copy.deepcopy(self.data)
        bad["memos"][0]["text"] = "(가상 일자 10-06) " + bad["memos"][0]["text"]
        self.assertTrue(any("표시 문구 금지" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["memos"][0]["text"] = bad["memos"][0]["text"].replace("0.20%p", "0.20%p(가상)", 1)
        self.assertTrue(any("표시 문구 금지" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["set_names"]["FIN_COMMITTEE"] = "[시연 가상] 금리 승인안"
        self.assertTrue(any("set_names" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["minutes"][0]["items"][1][1] = "시연 중입니다 " + bad["minutes"][0]["items"][1][1]
        self.assertTrue(any("표시 문구 금지" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["memos"][1]["role"] = "부장"
        self.assertTrue(any("영업·팀장만" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["memos"][2]["text"] = "나" * 501
        self.assertTrue(any("1~500자" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["minutes"][0]["items"][0][0] = "부장 A"
        self.assertTrue(any("화자는" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["minutes"][0]["meeting_date"] = "2999-01-01"
        self.assertTrue(any("회의일" in e for e in L.validate_data(bad)))

    def test_answers_validation_catches_missing_quote(self):
        bad = copy.deepcopy(self.tpl)
        bad["items"][0]["sentences"][0]["cites"][0]["contains"] = "데이터에 없는 문구입니다 정말로"
        self.assertTrue(any("못 찾는다" in e for e in L.validate_answers(bad, self.data)))
        bad = copy.deepcopy(self.tpl)
        bad["items"][0]["sentences"][0]["text"] += "(가상)"
        self.assertTrue(any("표시 문구 금지" in e for e in L.validate_answers(bad, self.data)))


class PureFunctionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = L.load_json(L.DATA_FILE)
        cls.tpl = L.load_json(L.ANSWERS_TEMPLATE)

    def test_localhost_guard(self):
        L.assert_local_host("localhost")
        with self.assertRaises(L.Stop):
            L.assert_local_host("db.example.com")
        with self.assertRaises(ValueError):
            L.Api("http://10.1.2.3:8080")

    def test_transcript_shape(self):
        tx = L.build_transcript(self.data["minutes"][0]["items"])
        self.assertTrue(tx.startswith("참석자 1 / 00:00\n지금부터"))
        self.assertEqual(tx.count(" / "), 20)

    def test_fill_answers(self):
        ids = {i["name"]: "X%d" % n for n, i in enumerate(self.data["institutions"]) if i.get("name")}
        obj, missing = L.fill_answers(self.tpl, ids)
        self.assertEqual(missing, set())
        self.assertNotIn("<", str(obj))
        ids.pop("한국부동산원")
        obj, missing = L.fill_answers(self.tpl, ids)
        self.assertEqual(missing, {"한국부동산원"})

    def test_purge_sql_scope_is_ledger_only(self):
        lg = L.sample_ledger()
        d = L.purge_delete_sql(lg)
        self.assertNotIn("LIKE", d)
        self.assertNotIn(L.LEGACY_MARKER, d)
        self.assertIn("JOIN TMP_LEDGER_MEMO l ON", d)
        self.assertNotIn("BOARD_MINUTES_ACT", d)
        self.assertNotIn("DELETE", L.purge_counts_sql(lg))

    def test_purge_fail_closed_without_ledger(self):
        for bad in (L.empty_ledger(), None, {"version": 9}, {"version": 1, "sets": [], "memos": "x", "minutes": []}):
            with self.assertRaises(L.Stop):
                L.purge_delete_sql(bad)
            with self.assertRaises(L.Stop):
                L.purge_counts_sql(bad)

    def test_ledger_rejects_unsafe_values(self):
        lg = L.sample_ledger()
        lg["sets"][0]["bid"] = "x'; DROP TABLE T;--"
        with self.assertRaises(L.Stop):
            L.parse_ledger(lg)
        lg = L.sample_ledger()
        lg["minutes"][0]["id"] = "7 OR 1=1"
        with self.assertRaises(L.Stop):
            L.parse_ledger(lg)

    def test_ledger_class_saves_and_dedupes(self):
        import tempfile, pathlib
        with tempfile.TemporaryDirectory() as td:
            p = pathlib.Path(td) / "led.json"
            g = L.Ledger(p)
            g.add_set("B1", "FIN_COMMITTEE", 2, "이름")
            g.add_memo("B1", "FIN_COMMITTEE", 2, 5, "본문")
            g.add_memo("B1", "FIN_COMMITTEE", 2, 5, "본문")
            g.add_memo("B1", "FIN_COMMITTEE", 2, None, "다른 본문")
            g.add_minutes(9, "제목")
            g2 = L.Ledger(p)
            self.assertEqual(len(g2.data["memos"]), 2)
            self.assertEqual(g2.data["sets"][0]["set_no"], 2)
            self.assertEqual(g2.data["minutes"], [{"id": 9, "title": "제목"}])

    def test_legacy_purge_still_available(self):
        self.assertIn("LIKE '[시연 가상]%'", L.legacy_delete_sql())
        self.assertNotIn("DELETE", L.legacy_counts_sql())

    def test_purge_removes_speaker_rows(self):
        self.assertIn("DELETE x FROM BOARD_MINUTES_SPEAKER x JOIN TMP_DEMO_MIN", L.purge_delete_sql(L.sample_ledger()))

    def test_numbers_treat_dates_as_one_chunk(self):
        # 서버 ArchiveText.numbers 와 같은 기준 — 날짜 속 30 이 '30억' 근거가 되지 않는다
        self.assertEqual(sorted(L.numbers_of("(11-30) 합계 28억")), ["28", "D11-30"])
        self.assertNotIn("30", L.numbers_of("2026-11-30 한도 28억"))
        self.assertEqual(sorted(L.numbers_of("한도 1,000 과 2.35")), ["1000", "2.35"])

    def test_answer_with_date_number_not_grounded(self):
        bad = copy.deepcopy(self.tpl)
        # 첫 문장의 '28억' 을 인용 본문에 없는 숫자로 바꾸면 검사에 걸린다(모순 쌍 28억↔30억 문안 자체는 통과해야 한다)
        self.assertEqual(L.validate_answers(bad, self.data), [])
        bad["items"][0]["sentences"][0]["text"] = bad["items"][0]["sentences"][0]["text"].replace("28억", "29억")
        self.assertTrue(any("숫자" in e for e in L.validate_answers(bad, self.data)))

    def test_match_inst(self):
        insts = [{"institution_id": "1", "name_ko": "성북구"}, {"institution_id": "2", "name_ko": "성북구시설관리공단"},
                 {"institution_id": "3", "name_ko": "마포구청"}, {"institution_id": "4", "name_ko": "마포구시설공단"}]
        self.assertEqual(L.match_inst(insts, "성북구")[0]["institution_id"], "1")
        self.assertIsNone(L.match_inst(insts, "마포구")[0])
        self.assertIsNone(L.match_inst(insts, "없는구")[0])


if __name__ == "__main__":
    unittest.main()
