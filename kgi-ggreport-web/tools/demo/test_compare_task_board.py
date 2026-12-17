import unittest
from compare_task_board import compare, validate_base


class CompareTaskBoardTest(unittest.TestCase):
    def test_exact_case_identity_and_public_team_types(self):
        prep = {"rows": [{"bid_case_id": "new", "institution_id": "public"},
                         {"bid_case_id": "edu", "institution_id": "school"},
                         {"bid_case_id": "no-task", "institution_id": "enterprise"}]}
        board = {"demo_scope": True, "items": [
            {"bid_case_id": "old", "institution_id": "public"},
            {"bid_case_id": "new", "institution_id": "public"},
            {"bid_case_id": "edu", "institution_id": "school"}]}
        institutions = [{"institution_id": "public", "type": "공공기관"},
                        {"institution_id": "school", "type": "교육청"},
                        {"institution_id": "enterprise", "type": "지방공기업"}]
        result = compare(prep, board, institutions)
        self.assertEqual([r["bid_case_id"] for r in result["keep"]], ["new", "edu"])
        self.assertEqual(result["outside_demo_scope"][0]["bid_case_id"], "old")
        self.assertEqual(result["dashboard_without_listed_task"][0]["bid_case_id"], "no-task")

    def test_unknown_kind_and_institution_mismatch_are_not_kept(self):
        prep = {"rows": [{"bid_case_id": "one", "institution_id": "unknown"}]}
        for inst in ["unknown", "wrong"]:
            result = compare(prep, {"items": [{"bid_case_id": "one", "institution_id": inst}]}, [])
            self.assertEqual(result["keep"], [])
            self.assertEqual(len(result["outside_demo_scope"]), 1)

    def test_failure_payload_is_not_silently_interpreted_as_empty(self):
        with self.assertRaises(ValueError):
            compare({"detail": "denied"}, {"items": []}, [])

    def test_local_server_only(self):
        self.assertEqual(validate_base("http://localhost:8080/"), "http://localhost:8080")
        for url in ["https://localhost:8080", "http://localhost.example:8080", "http://user@localhost:8080",
                    "http://127.0.0.1:8080/path", "http://127.0.0.1:8080?target=other", "http://10.0.0.1:8080", "http://localhost:0"]:
            with self.assertRaises(ValueError):
                validate_base(url)


if __name__ == "__main__":
    unittest.main()
