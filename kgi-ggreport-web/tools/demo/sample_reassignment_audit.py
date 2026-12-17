"""Read-only MySQL audit of five event-schedule samples; never changes DB state."""
import argparse
import json
import re
import subprocess
from pathlib import Path

SAMPLES = (
    ('sample-evs-01', 'seongbuk', '성북', '3361829', 'T_SALES_LOCAL'),
    ('sample-evs-10', 'nowon', '노원', '7742059', 'T_SALES_LOCAL'),
    ('sample-evs-05', 'songpa', '송파', '3361829', 'T_SALES_LOCAL'),
    ('sample-evs-19', 'sample-evs-mirae', '미래여성병원', '6942815', 'T_BIZ_HOSP'),
    ('sample-evs-23', 'sample-evs-dongyang', '동양미래대학교', '2537194', 'T_BIZ_UNIV'),
)


def audit_sql():
    ids = ','.join("'" + x[0] + "'" for x in SAMPLES)
    return f"""SET TRANSACTION READ ONLY;
START TRANSACTION WITH CONSISTENT SNAPSHOT;
SELECT c.BID_CASE_ID,c.INSTITUTION_ID,c.SOURCE_SLUG,c.TITLE,i.NAME_KO,i.TYPE,p.STATE_CD,p.ORIGIN_CD,
       g.GROUP_VER,g.PENDING_REQ_ID,d.DEPT_CD
FROM BID_CASES c JOIN INSTITUTIONS i ON i.INSTITUTION_ID=c.INSTITUTION_ID
LEFT JOIN BID_PREP p ON p.BID_CASE_ID=c.BID_CASE_ID
LEFT JOIN BID_ASSIGN_CASE g ON g.BID_CASE_ID=c.BID_CASE_ID
LEFT JOIN BID_CASE_DEPT d ON d.BID_CASE_ID=c.BID_CASE_ID
WHERE c.BID_CASE_ID IN ({ids}) ORDER BY c.BID_CASE_ID;
SELECT a.BID_CASE_ID,a.EMP_NO,a.ACTIVE_YN,u.NAME,u.ORG_UNIT_CD FROM BID_ASSIGNMENT a
JOIN USERS u ON u.EMP_NO=a.EMP_NO WHERE a.BID_CASE_ID IN ({ids}) ORDER BY a.BID_CASE_ID,a.EMP_NO;
SELECT TASK_ID,BID_CASE_ID,TEAM,STATUS,ASSIGNEE,APPROVER,FINAL_APPROVER FROM TASKS
WHERE BID_CASE_ID IN ({ids}) ORDER BY BID_CASE_ID,TASK_ID;
SELECT b.INSTITUTION_ID,b.TARGET_NO,b.REV_NO,b.ACTION_CD,b.KIND_CD,b.OWNER_EMP_NO,b.BID_CASE_ID
FROM INST_BID_TARGET b WHERE b.BID_CASE_ID IN ({ids}) AND NOT EXISTS
(SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO AND n.REV_NO>b.REV_NO)
ORDER BY b.BID_CASE_ID,b.TARGET_NO;
SELECT EMP_NO,NAME,ROLE,STATUS,ORG_UNIT_CD,APPROVER_EMP_NO FROM USERS
WHERE EMP_NO IN ('2189346','5934710','3361829','7742059','6942815','2537194','2674805','3918264') ORDER BY EMP_NO;
SELECT c.BID_CASE_ID,
 (SELECT COUNT(*) FROM BOARD_MATERIAL m WHERE m.BID_CASE_ID=c.BID_CASE_ID) AS MATERIAL_COUNT,
 (SELECT COUNT(*) FROM BID_PREP_ATTACH a WHERE a.BID_CASE_ID=c.BID_CASE_ID) AS ATTACH_COUNT,
 (SELECT COUNT(*) FROM BID_ASSIGN_LOG l WHERE l.BID_CASE_ID=c.BID_CASE_ID) AS ASSIGN_AUDIT_COUNT,
 (SELECT COUNT(*) FROM APPROVAL_REQUEST r WHERE r.STATUS='PENDING' AND r.PAYLOAD LIKE CONCAT('%',c.BID_CASE_ID,'%')) AS POSSIBLE_PENDING_APPROVALS
FROM BID_CASES c WHERE c.BID_CASE_ID IN ({ids}) ORDER BY c.BID_CASE_ID;
SELECT CODE_GROUP,CODE,ENABLED FROM COMMON_CODE WHERE CODE_GROUP='ORG_MODE';
COMMIT;
"""


def l02_sql():
    # Reuse authoritative precheck verbatim; do not duplicate L02 business predicates.
    module = Path(__file__).resolve().parents[2]
    return (module / 'src/main/resources/db/mysql/ops/org_precheck.sql').read_text(encoding='utf-8')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mysql', default='mysql', help='mysql executable or local wrapper; never shell evaluated')
    parser.add_argument('--host', default='localhost', choices=['localhost', '127.0.0.1', '::1'])
    parser.add_argument('--db', default='ggreportdb')
    parser.add_argument('--user', default='root')
    parser.add_argument('--out', required=True, help='local untracked output directory')
    parser.add_argument('--run-read-only', action='store_true')
    args = parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9_]+', args.db):
        parser.error('invalid database name')
    out = Path(args.out).resolve()
    repo = Path(__file__).resolve().parents[3]
    if out == repo or repo in out.parents:
        parser.error('output must be outside the Git checkout')
    out.mkdir(parents=True, exist_ok=False)
    sql = audit_sql()
    (out / 'sample-current.sql').write_text(sql, encoding='utf-8')
    (out / 'l02-precheck.sql').write_text(l02_sql(), encoding='utf-8')
    (out / 'proposed-mapping.json').write_text(json.dumps(SAMPLES, ensure_ascii=False, indent=2), encoding='utf-8')
    if args.run_read_only:
        command = [args.mysql, '--host=' + args.host, '--user=' + args.user, '--database=' + args.db,
                   '--default-character-set=utf8mb4', '--batch']
        for name, query in [('sample-current', sql), ('l02-precheck', l02_sql())]:
            result = subprocess.run(command, input=query, text=True, capture_output=True)
            (out / (name + '.tsv')).write_text(result.stdout, encoding='utf-8')
            if result.returncode:
                raise SystemExit('Read-only audit failed; inspect local output and client configuration. No mutation attempted.')
    print('Read-only audit prepared at ' + str(out))


if __name__ == '__main__':
    main()
