import unittest

from collector.heads.load_heads import _career_value, _item_body, _needs_resync, career_item


class CareerItemTest(unittest.TestCase):
    def test_range_with_month(self):
        self.assertEqual(career_item("민선 7기 마포구청장(2018.07~2022.06)"),
                         {"value": "민선 7기 마포구청장", "from": "2018-07", "to": "2022-06"})

    def test_range_years(self):
        self.assertEqual(career_item("제15대 군포시장(2018~2022)"),
                         {"value": "제15대 군포시장", "from": "2018", "to": "2022"})

    def test_open_end_current(self):
        self.assertEqual(career_item("부산 서구청장(2018~)", "구청장"),
                         {"value": "부산 서구청장", "from": "2018", "current": True})

    def test_open_end_not_current(self):
        r = career_item("부산 서구청장(2018~)", "시장")
        self.assertEqual(r, {"value": "부산 서구청장", "from": "2018"})
        self.assertNotIn("current", r)
        self.assertNotIn("to", r)

    def test_unknown_kept_verbatim(self):
        for t in ("거제시장(2025 재보궐)", "서울특별시의회 의원(2022년 명예퇴직)",
                  "부산시의원(제6·7대)", "종로구의회 의원"):
            self.assertEqual(career_item(t), {"value": t, "period_unknown": True})

    def test_invalid_not_unpacked(self):
        for t in ("X(2022~2018)", "X(1800~1900)", "X(2018.13~2019)"):
            self.assertEqual(career_item(t), {"value": t, "period_unknown": True})

    def test_dict_values(self):
        d = {"value": "A", "from": "2010"}
        self.assertEqual(_career_value(d, ""), d)
        self.assertEqual(_career_value({"value": "A"}, ""), {"value": "A", "period_unknown": True})

    def test_item_body_sends_period_unknown(self):
        b = _item_body(1, "CAREER", {"value": "A", "period_unknown": True}, "s")
        self.assertTrue(b["period_unknown"])

    def test_resync_targets_only_import_without_from(self):
        t = "민선 7기 마포구청장(2018.07~2022.06)"
        self.assertTrue(_needs_resync({"origin": "IMPORT", "value": t}))
        self.assertFalse(_needs_resync({"origin": "MANUAL", "value": t}))
        self.assertFalse(_needs_resync({"origin": "IMPORT", "value": t, "from": "2018-07"}))
        self.assertFalse(_needs_resync({"origin": "IMPORT", "value": "종로구의회 의원"}))
        self.assertFalse(_needs_resync({"origin": "IMPORT", "value": "거제시장(2025 재보궐)"}))


if __name__ == "__main__":
    unittest.main()
