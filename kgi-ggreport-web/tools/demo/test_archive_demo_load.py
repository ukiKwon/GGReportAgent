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

    def test_every_body_starts_with_marker_and_is_short(self):
        for m in self.data["memos"]:
            self.assertTrue(m["text"].startswith(L.MARKER))
            self.assertLessEqual(len(m["text"]), 500)
        for mn in self.data["minutes"]:
            self.assertTrue(mn["title"].startswith(L.MARKER))
            for _sp, t in mn["items"]:
                self.assertTrue(t.startswith(L.MARKER))
            for _k, t in mn["summary"]:
                self.assertTrue(t.startswith(L.MARKER))

    def test_roles_are_sales_or_lead_only(self):
        self.assertEqual({m["role"] for m in self.data["memos"]}, {"영업", "팀장"})

    def test_validation_catches_breakage(self):
        bad = copy.deepcopy(self.data)
        bad["memos"][0]["text"] = bad["memos"][0]["text"].replace(L.MARKER, "", 1)
        self.assertTrue(any("로 시작하지 않는다" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["memos"][1]["role"] = "부장"
        self.assertTrue(any("영업·팀장만" in e for e in L.validate_data(bad)))
        bad = copy.deepcopy(self.data)
        bad["memos"][2]["text"] = L.MARKER + " " + "가" * 500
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
        self.assertTrue(tx.startswith("참석자 1 / 00:00\n[시연 가상] 지금부터"))
        self.assertEqual(tx.count(" / "), 20)

    def test_fill_answers(self):
        ids = {i["name"]: "X%d" % n for n, i in enumerate(self.data["institutions"]) if i.get("name")}
        obj, missing = L.fill_answers(self.tpl, ids)
        self.assertEqual(missing, set())
        self.assertNotIn("<", str(obj))
        ids.pop("한국부동산원")
        obj, missing = L.fill_answers(self.tpl, ids)
        self.assertEqual(missing, {"한국부동산원"})

    def test_purge_sql_scope(self):
        d = L.purge_delete_sql()
        self.assertIn("LIKE '[시연 가상]%'", d)
        self.assertNotIn("BOARD_MINUTES_ACT", d)
        self.assertNotIn("DELETE", L.purge_counts_sql())

    def test_purge_removes_speaker_rows(self):
        self.assertIn("DELETE x FROM BOARD_MINUTES_SPEAKER x JOIN TMP_DEMO_MIN", L.purge_delete_sql())

    def test_numbers_treat_dates_as_one_chunk(self):
        # 서버 ArchiveText.numbers 와 같은 기준 — 날짜 속 30 이 '30억' 근거가 되지 않는다
        self.assertEqual(sorted(L.numbers_of("(가상 일자 11-30) 합계 28억")), ["28", "D11-30"])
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
