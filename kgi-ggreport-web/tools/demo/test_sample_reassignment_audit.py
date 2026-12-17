import unittest
from sample_reassignment_audit import SAMPLES, audit_sql, l02_sql


class SampleAuditTest(unittest.TestCase):
    def test_exact_five_cases(self):
        self.assertEqual({x[0] for x in SAMPLES}, {'sample-evs-01','sample-evs-10','sample-evs-05','sample-evs-19','sample-evs-23'})
        self.assertEqual([x[3] for x in SAMPLES], ['3361829','7742059','3361829','6942815','2537194'])

    def test_audit_is_read_only_and_bounded(self):
        sql = audit_sql()
        self.assertIn('SET TRANSACTION READ ONLY;', sql)
        self.assertNotRegex(sql, r'(?i)\b(UPDATE|INSERT|DELETE|DROP|ALTER|TRUNCATE)\b')
        for case, *_ in SAMPLES:
            self.assertIn("'"+case+"'", sql)
        self.assertIn('n.REV_NO>b.REV_NO', sql)

    def test_l02_reuses_authoritative_precheck_without_enabling_switch(self):
        sql = l02_sql()
        self.assertIn('P7_CEO_COUNT', sql)
        self.assertIn('P1_NO_UNIT', sql)
        self.assertNotRegex(sql, r'(?im)^\s*(UPDATE|INSERT|DELETE|ALTER)\b')
