import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from resume_demo_history import Journal, Stop, Workflow
from compare_task_board import validate_base


class FakeAPI:
    def __init__(self):
        self.calls=[]; self.assigned=False; self.pending=None; self.status={'it':'작성중','sales':'작성중'}
        self.files={}; self.plans={}; self.docs=[]; self.propfile=False; self.submitted=False; self.subdate=None; self.cancel=False; self.contract=False
    def call(self, method, path, actor, body=None, **kw):
        self.calls.append((method,path,actor,body))
        if method=='GET':
            if path.startswith('/prep-board'):return {'rows':[{'bid_case_id':'demo1','cells':{'CEREMONY':{'rev_no':2}}}]}
            if path.endswith('/proposal-assignees'): return {'assignees':[{'emp_no':'4482971'}] if self.assigned else [],'pending':[]}
            if path.startswith('/tasks?'): return [{'task_id':x,'bid_case_id':'demo1','team':'전산' if x=='it' else '영업','status':self.status[x]} for x in ['it','sales'] if ('전산' in __import__('urllib.parse',fromlist=['unquote']).unquote(path))==(x=='it')]
            if '/files/' in path: return self.files[path.split('/')[2]].read_bytes()
            if path.endswith('/files'): return [{'name':self.files[path.split('/')[2]].name}] if path.split('/')[2] in self.files else []
            if path.endswith('/plan-dates'): return {'steps':[{'step_cd':x,'plan_date':self.plans.get(x),'rev_no':0} for x in ['PROPOSAL','FINAL_SUBMIT_DUE']]}
            if path.endswith('/submit-docs'): return {'items':self.docs}
            if path.endswith('/history'): return {'events':['SUBMIT_DATE_SET']} if self.subdate else {}
            if path.startswith('/case-history/'): return {'bid_case_id':'demo1'}
            if path.endswith('/prep'): return {'state_cd':'CANCELLED' if self.cancel else 'WRITING','case_status':'STOPPED' if self.cancel else 'CONTRACTED' if self.contract else 'ACTIVE','prop_appr_count':int(self.propfile),'proposal_submit':{'status':'SUBMITTED' if self.submitted else 'NONE','can_submit':True,'submitted_on':self.subdate,'submitted_rev':0}}
        if path.endswith('/proposal-assignees/requests'): return {'req_id':11}
        if path=='/approval-requests/11/decide': self.assigned=True
        elif path=='/approval-requests/22/decide': self.submitted=True
        elif path.endswith('/files'): self.files[path.split('/')[2]]=kw['upload']
        elif path.startswith('/tasks/'):
            task=path.split('/')[2]
            if path.endswith('/submit'): self.status[task]='1차완료'
            else: self.status[task]='최종완료' if actor=='2674805' else '2차완료'
        elif '/plan-dates/' in path:self.plans[path.split('/')[-1]]=body['plan_date']
        elif path.endswith('/submit-docs/items'): self.docs=[{'item_id':3,'name':'로컬 시연 제출서류','checked':False,'rev_no':1}]
        elif path.endswith('/check'):self.docs[0]['checked']=True
        elif path.endswith('/attachments'):self.propfile=True
        elif path.endswith('/proposal-submit'):return {'req_id':22}
        elif path.endswith('/submitted-on'):self.subdate=body['submitted_on']
        elif path.endswith('/cancel'):self.cancel=True
        elif path.endswith('/board-checks/CEREMONY'):
            assert kw.get('screen')=='prep_dashboard' and kw.get('button')=='dash_check'
            assert body=={'mark_cd':'DONE','base_rev':2}
            self.contract=True
        else: raise AssertionError((method,path))
        return {}


class ResumeTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.file=Path(self.tmp.name)/'sample.pdf';self.file.write_bytes(b'%PDF-demo')
        self.a=SimpleNamespace(sales='1655734',it='4482971',lead='5640327',head='2674805',it_lead='6295038',apply=True,sales_file=self.file,it_file=self.file,proposal_file=self.file,due='2026-12-31',submitted_on='2026-12-17',terminal='withdraw')
        self.j=Journal(Path(self.tmp.name)/'journal.json',{'cases':['demo1']})
    def test_full_normal_api_flow_and_repeat_no_writes(self):
        api=FakeAPI();w=Workflow(api,self.a,self.j)
        self.assertIn('완료',w.run_case('demo1'))
        self.assertTrue(api.submitted and api.subdate and api.cancel)
        approvals=[(p,a) for m,p,a,b in api.calls if p.endswith('/decide')]
        self.assertEqual(approvals,[('/approval-requests/11/decide','6295038'),('/approval-requests/22/decide','5640327')])
        before=len([c for c in api.calls if c[0]!='GET'])
        self.assertIn('보존',w.run_case('demo1'))
        self.assertEqual(before,len([c for c in api.calls if c[0]!='GET']))
    def test_contracted_uses_normal_current_revision_and_no_withdrawal(self):
        api=FakeAPI();self.a.terminal='contracted'
        Workflow(api,self.a,self.j).run_case('demo1')
        self.assertTrue(api.contract);self.assertFalse(api.cancel)

    def test_dry_run_only_gets(self):
        api=FakeAPI();self.a.apply=False
        self.assertIn('4482971',Workflow(api,self.a,None).run_case('demo1'))
        self.assertTrue(all(c[0]=='GET' for c in api.calls))
    def test_uncertain_request_not_replayed(self):
        calls=[]
        def failure():calls.append(1);raise Stop('HTTP 409')
        with self.assertRaisesRegex(Stop,'409'):self.j.change('one',failure)
        with self.assertRaises(Stop):self.j.change('one',lambda:calls.append(2),lambda:False)
        self.assertEqual(calls,[1])
    def test_server_proof_required_before_skipping_journal(self):
        self.j.change('one',lambda:{'req_id':1,'secret_body':'never retained'})
        self.assertNotIn('secret_body',self.j.path.read_text())
        self.assertEqual(self.j.change('one',lambda:self.fail(),lambda:True),{'req_id':1})
        with self.assertRaises(Stop):self.j.change('one',lambda:self.fail(),lambda:False)
    def test_wrong_server_identity_and_nonlocal_base_rejected(self):
        with self.assertRaises(Stop):Journal(self.j.path,{'cases':['different']})
        for host in ['http://example.com','http://localhost.evil:3000','http://user:pass@localhost:3000','https://localhost:3000']:
            with self.assertRaises(ValueError):validate_base(host)
    def test_existing_foreign_pending_not_approved(self):
        api=FakeAPI();old=api.call
        def call(m,p,a,b=None,**kw):
            if p.endswith('/proposal-assignees') and m=='GET':return {'assignees':[],'pending':[{'emp_no':'4482971','req_id':88}]}
            return old(m,p,a,b,**kw)
        api.call=call
        with self.assertRaisesRegex(Stop,'다른 실행'):Workflow(api,self.a,self.j).run_case('demo1')
        self.assertTrue(all(c[0]=='GET' for c in api.calls))


class CliGuardTests(unittest.TestCase):
    def test_cli_terminal_case_retained_and_only_reads_including_ended(self):
        from unittest.mock import patch
        import resume_demo_history as runner
        with tempfile.TemporaryDirectory() as folder:
            sample=Path(folder)/'file.pdf';sample.write_bytes(b'%PDF')
            class API:
                base='http://localhost:8080'
                calls=[]
                def call(self,method,path,actor,*args,**kwargs):
                    self.calls.append((method,path))
                    if path.startswith('/tasks/board'):return {'demo_scope':True}
                    if path.startswith('/prep-board'):
                        if 'include_ended=true' not in path:return {'rows':[]}
                        return {'rows':[{'bid_case_id':'done1','institution_id':'public1'}]}
                    if path=='/institutions':return [{'institution_id':'public1','type':'공공기관'}]
                    if path.endswith('/prep'):return {'state_cd':'CANCELLED','case_status':'STOPPED'}
                    if path.startswith('/case-history/'):return {'bid_case_id':'done1'}
                    raise AssertionError(path)
            api=API()
            args=['--case','done1','--sales','1655734','--lead','5640327','--head','2674805','--it','4482971','--it-lead','6295038','--sales-file',str(sample),'--it-file',str(sample),'--proposal-file',str(sample),'--journal',folder+'/journal.json']
            with patch.object(runner,'Client',return_value=api),patch.object(runner,'selected_file',return_value=sample):
                self.assertEqual(runner.main(args),0)
                self.assertTrue(all(method=='GET' for method,path in api.calls))
                self.assertFalse(Path(folder+'/journal.json').exists())
                self.assertEqual(runner.main([x if x!='done1' else 'foreign1' for x in args]),1)
                self.assertTrue(all(method=='GET' for method,path in api.calls))
