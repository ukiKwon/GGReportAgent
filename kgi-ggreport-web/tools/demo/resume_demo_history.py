#!/usr/bin/env python3
"""Explicit local demo workflow through normal APIs. Defaults to read-only planning."""
import argparse
import hashlib
import json
import re
import sys
import uuid
from datetime import date, timedelta
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import quote
from urllib.request import Request, build_opener, ProxyHandler
from compare_task_board import NoRedirect, validate_base

REPO = Path(__file__).resolve().parents[3]
SAMPLES = REPO / 'docs/samples/senario'
ACTORS = {'1655734','3918264','5640327','5047192','2674805','4482971','6295038','6513840','8892046'}
TERMINAL = {'CANCELLED','CONTRACTED','DROPPED','STOPPED','UNCONFIRMED','UNSIGNED'}


class Stop(RuntimeError):
    pass


class Client:
    def __init__(self, base):
        self.base = validate_base(base)
        self.opener = build_opener(ProxyHandler({}), NoRedirect())

    def call(self, method, path, actor, body=None, upload=None, fields=None, button='refresh', raw=False, screen='prep_detail'):
        raw_mode = raw
        headers = {'X-Emp-No': actor, 'X-User-Id': actor,
                   'X-Screen-Id': screen, 'X-Button-Id': button}
        data = None
        if upload:
            boundary = 'demo' + uuid.uuid4().hex
            parts = []
            for k, v in (fields or {}).items():
                parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode())
            parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{upload.name}"\r\nContent-Type: application/octet-stream\r\n\r\n'.encode())
            data = b''.join(parts) + upload.read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
            headers['Content-Type'] = 'multipart/form-data; boundary=' + boundary
        elif body is not None:
            data = json.dumps(body).encode()
            headers['Content-Type'] = 'application/json'
        try:
            with self.opener.open(Request(self.base + path, data=data, headers=headers, method=method), timeout=30) as response:
                raw = response.read()
                return raw if raw_mode else (json.loads(raw) if raw else {})
        except HTTPError as exc:
            raise Stop(f'{method} {path}: HTTP {exc.code}; 재조회 후 업무 상태를 확인하세요. 자동 재시도하지 않습니다.') from None


class Journal:
    def __init__(self, path, identity):
        self.path = Path(path).resolve()
        if REPO == self.path or REPO in self.path.parents:
            raise Stop('journal은 Git 저장소 밖에 두세요')
        self.data = json.loads(self.path.read_text()) if self.path.exists() else {'identity': identity, 'steps': {}}
        if self.data['identity'] != identity:
            raise Stop('journal의 서버·건·역할·파일이 이번 실행과 다릅니다')
        self.save()

    def save(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix('.tmp')
        tmp.write_text(json.dumps(self.data, ensure_ascii=False, indent=2), encoding='utf-8')
        tmp.replace(self.path)

    def change(self, key, operation, proof=None):
        old = self.data['steps'].get(key)
        if old:
            if proof and proof():
                return old.get('result', {})
            # Never replay an acknowledged write solely because local metadata says done.
            raise Stop(key + ': 이전 요청이 존재합니다. 서버에서 완료 여부를 확정하지 못해 중단합니다.')
        self.data['steps'][key] = {'state': 'inflight'}
        self.save()
        result = operation()
        # Only API identifiers are retained, never document/response bodies.
        metadata = {k: result[k] for k in ('req_id','task_id','item_id','attach_id') if isinstance(result, dict) and k in result}
        self.data['steps'][key] = {'state': 'acknowledged', 'result': metadata}
        self.save()
        return result


def selected_file(value, extension):
    p = Path(value).resolve()
    if SAMPLES.resolve() not in p.parents or p.suffix.lower() != extension or not p.is_file():
        raise Stop('업로드는 저장소 docs/samples/senario 아래 지정 형식의 실제 샘플만 허용합니다')
    content = p.read_bytes()
    if (extension == '.pdf' and not content.startswith(b'%PDF-')) or (extension == '.docx' and not content.startswith(b'PK')):
        raise Stop('샘플 파일 형식이 올바르지 않습니다')
    if any(c in p.name for c in '\r\n"'):
        raise Stop('파일 이름에 허용하지 않는 문자가 있습니다')
    return p


class Workflow:
    def __init__(self, api, args, journal):
        self.api, self.a, self.journal = api, args, journal

    def get(self, path, actor=None):
        return self.api.call('GET', path, actor or self.a.sales)

    def mutate(self, key, method, path, actor, body=None, proof=None, **kw):
        return self.journal.change(key, lambda: self.api.call(method, path, actor, body, **kw), proof)

    def finish_task(self, bid, task, actor, approvals, sample):
        task_id = task['task_id']
        path = '/tasks/' + quote(task_id, safe='')
        # The authoritative current list is re-read before every transition.
        def status():
            rows = self.get('/tasks?team=' + quote(task['team']), actor)
            matches = [r for r in rows if r['task_id'] == task_id and r['bid_case_id'] == bid]
            if len(matches) != 1:
                raise Stop('작업 재조회 결과가 하나가 아닙니다')
            return matches[0]['status']
        if status() in {'2차완료','최종완료'}:
            if task['team'] != '영업' or status() == '최종완료':
                return
        if status() not in {'작성중','대기','1차완료','2차완료','최종완료'}:
            raise Stop('지원하지 않는 작업 상태: ' + status())
        if status() in {'작성중','대기'}:
            files = self.get(path + '/files', actor)
            # Existing attachments are preserved; do not replace unknown files.
            present = any(x.get('name') == sample.name for x in files) if isinstance(files, list) else False
            def file_proof():
                entries = self.get(path+'/files', actor)
                if not any(x.get('name')==sample.name for x in entries): return False
                content = self.api.call('GET',path+'/files/'+quote(sample.name,safe=''),actor,raw=True)
                if hashlib.sha256(content).digest()!=hashlib.sha256(sample.read_bytes()).digest():
                    raise Stop('같은 이름의 서버 파일 내용이 샘플과 다릅니다. 덮어쓰지 않습니다.')
                return True
            if present: file_proof()
            if not present:
                self.mutate(bid+':'+task_id+':upload', 'POST', path+'/files', actor, upload=sample,
                            proof=file_proof)
            self.mutate(bid+':'+task_id+':submit', 'POST', path+'/submit', actor, {},
                        proof=lambda: status() in {'1차완료','2차완료','최종완료'})
        if status() == '1차완료':
            self.mutate(bid+':'+task_id+':lead', 'POST', path+'/approve', approvals[0], {'approved': True},
                        proof=lambda: status() in {'2차완료','최종완료'})
        if task['team'] == '영업' and status() == '2차완료':
            self.mutate(bid+':'+task_id+':head', 'POST', path+'/approve', approvals[1], {'approved': True},
                        proof=lambda: status() == '최종완료')

    def run_case(self, bid):
        root = '/bidcases/' + quote(bid, safe='')
        prep = root + '/prep'
        view = self.get(prep)
        state = view.get('state_cd') or (view.get('prep') or {}).get('state_cd')
        if state in TERMINAL or view.get('case_status') in TERMINAL:
            try:
                self.get('/case-history/work/' + quote(bid, safe=''))
                return '기존 종료 건 보존·이력 확인'
            except Stop as exc:
                if 'HTTP 404' in str(exc): return '기존 종료 건 보존·읽기 전용 확인(보관 이력 없음)'
                raise
        if state not in {'IN_PROGRESS','WRITABLE','WRITING'}:
            raise Stop('지원하지 않는 제안 준비 상태: ' + str(state))
        if not self.a.apply:
            return '계획: 전산 담당 '+self.a.it+' → 전산팀장 '+self.a.it_lead+' 결재; 영업 '+self.a.sales+' → 팀장 '+self.a.lead+' → 부장 '+self.a.head+'; 샘플 파일·제출서류·제안 결재·제출일'+('·철회 종료' if self.a.terminal=='withdraw' else '·협약 완료' if self.a.terminal=='contracted' else '')
        assignment = self.get(root+'/proposal-assignees')
        # Server owns whether the given explicit employee is an eligible assignee.
        assignees = assignment.get('assignees', [])
        if not any(x.get('emp_no') == self.a.it for x in assignees):
            pending = [x for x in assignment.get('pending', []) if x.get('emp_no') == self.a.it]
            if pending:
                req_id = pending[0]['req_id']
                owned=self.journal.data['steps'].get(bid+':assign',{}).get('result',{}).get('req_id')
                if req_id != owned: raise Stop('다른 실행의 배정 결재 요청은 자동 승인하지 않습니다')
            else:
                result = self.mutate(bid+':assign', 'POST', root+'/proposal-assignees/requests', self.a.sales, {'emp_no': self.a.it})
                req_id = result.get('req_id')
                if not req_id:
                    raise Stop('전산 담당 배정 요청 번호가 없습니다')
            self.mutate(bid+':assign-approve', 'POST', '/approval-requests/'+str(req_id)+'/decide', self.a.it_lead,
                        {'decision':'APPROVE','comment':'로컬 시연 자료 검토'},
                        proof=lambda: any(x.get('emp_no')==self.a.it for x in self.get(root+'/proposal-assignees').get('assignees', [])))
        for team, actor, approvers, sample in [('전산',self.a.it,[self.a.it_lead],self.a.it_file),('영업',self.a.sales,[self.a.lead,self.a.head],self.a.sales_file)]:
            rows = self.get('/tasks?team='+quote(team), actor)
            tasks = [r for r in rows if r.get('bid_case_id') == bid]
            if len(tasks) != 1:
                raise Stop('팀별 작업이 하나가 아닙니다; 작업을 임의 생성하지 않습니다')
            self.finish_task(bid, tasks[0], actor, approvers, sample)
        for step in ['PROPOSAL','FINAL_SUBMIT_DUE']:
            plans = self.get(prep+'/plan-dates')
            match = [p for p in plans.get('steps',[]) if p.get('step_cd')==step]
            if len(match)!=1:
                raise Stop('계획 날짜 응답을 확인할 수 없습니다')
            if not match[0].get('plan_date'):
                self.mutate(bid+':plan:'+step,'PUT',prep+'/plan-dates/'+step,self.a.sales,
                            {'plan_date':self.a.due,'base_rev':match[0].get('rev_no',0)})
        docs = self.get(prep+'/submit-docs')
        item = [r for r in docs.get('items',[]) if r.get('name')=='로컬 시연 제출서류']
        if not item:
            self.mutate(bid+':doc-add','POST',prep+'/submit-docs/items',self.a.sales,{'lines':'로컬 시연 제출서류','kind_cd':'REQ'})
            item = [r for r in self.get(prep+'/submit-docs').get('items',[]) if r.get('name')=='로컬 시연 제출서류']
        if len(item)!=1:
            raise Stop('시연 제출서류를 유일하게 확인할 수 없습니다')
        d=item[0]
        if not d.get('checked') and d.get('checked_yn') != 1:
            self.mutate(bid+':doc-check','PUT',prep+'/submit-docs/items/'+str(d['item_id'])+'/check',self.a.sales,
                        {'checked':True,'base_rev':d.get('rev_no',1)},
                        proof=lambda: any(x.get('item_id')==d['item_id'] and (x.get('checked') or x.get('checked_yn')==1) for x in self.get(prep+'/submit-docs').get('items',[])))
        view = self.get(prep)
        if not view.get('prop_appr_count'):
            self.mutate(bid+':prop-file','POST',prep+'/attachments',self.a.sales,upload=self.a.proposal_file,fields={'task_cd':'PROP_APPR'},
                        proof=lambda: bool(self.get(prep).get('prop_appr_count')))
        submit = self.get(prep).get('proposal_submit') or {}
        if submit.get('status') != 'SUBMITTED':
            req = submit.get('pending_req_id')
            if req and req != self.journal.data['steps'].get(bid+':proposal-submit',{}).get('result',{}).get('req_id'):
                raise Stop('다른 실행의 제안 제출 결재는 자동 승인하지 않습니다')
            if not req:
                if not submit.get('can_submit'):
                    raise Stop('제안 제출 선행 조건 미충족: '+str(submit.get('submit_block')))
                req = self.mutate(bid+':proposal-submit','POST',prep+'/proposal-submit',self.a.sales,{},button='proposal_submit').get('req_id')
            if not req:
                raise Stop('제안 제출 결재 번호가 없습니다')
            self.mutate(bid+':proposal-approve','POST','/approval-requests/'+str(req)+'/decide',self.a.lead,{'decision':'APPROVE','comment':'로컬 시연 제안 검토'},
                        proof=lambda: self.get(prep).get('proposal_submit',{}).get('status')=='SUBMITTED')
        submit=self.get(prep).get('proposal_submit') or {}
        if not submit.get('submitted_on'):
            self.mutate(bid+':submitted-on','PUT',prep+'/proposal-submit/submitted-on',self.a.sales,
                        {'submitted_on':self.a.submitted_on,'base_rev':submit.get('submitted_rev',0)},button='submitted_on_set',
                        proof=lambda: bool(self.get(prep).get('proposal_submit',{}).get('submitted_on')))
        history=self.get(prep+'/history')
        if 'SUBMIT_DATE_SET' not in json.dumps(history):
            raise Stop('제출일 저장 이력을 확인할 수 없습니다')
        if self.a.terminal=='contracted':
            rows=self.get('/prep-board?scope=mine&include_ended=true').get('rows',[])
            matches=[r for r in rows if r.get('bid_case_id')==bid]
            if len(matches)!=1: raise Stop('협약 완료 표시의 현재 개정을 확인할 수 없습니다')
            cell=matches[0].get('cells',{}).get('CEREMONY')
            if not isinstance(cell,dict) or 'rev_no' not in cell: raise Stop('협약식 칸의 현재 개정이 없습니다')
            self.mutate(bid+':contracted','PUT',prep+'/board-checks/CEREMONY',self.a.sales,
                        {'mark_cd':'DONE','base_rev':cell['rev_no']},screen='prep_dashboard',button='dash_check',
                        proof=lambda:self.get(prep).get('case_status')=='CONTRACTED')
            if self.get(prep).get('case_status')!='CONTRACTED': raise Stop('협약 완료 상태를 확인할 수 없습니다')
            self.get('/case-history/work/'+quote(bid,safe=''))
        if self.a.terminal=='withdraw':
            self.mutate(bid+':withdraw','POST',prep+'/cancel',self.a.lead,
                        {'reason':'로컬 시연 제안 철회 종료','stop_kind':'SUBMIT_END','end_reason_cd':'WITHDRAW'})
            self.get('/case-history/work/'+quote(bid,safe=''))
        return '정상 API 제출 이력 확인 완료'


def main(argv=None):
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--base',default='http://localhost:8080')
    p.add_argument('--case',action='append',required=True)
    for name in ['sales','lead','head','it','it-lead']: p.add_argument('--'+name,required=True)
    for name in ['sales-file','it-file','proposal-file']: p.add_argument('--'+name,required=True)
    p.add_argument('--journal',required=True)
    p.add_argument('--due',default=(date.today()+timedelta(days=10)).isoformat())
    p.add_argument('--submitted-on',default=date.today().isoformat())
    p.add_argument('--terminal',choices=['none','withdraw','contracted'],default='none')
    p.add_argument('--apply',action='store_true')
    a=p.parse_args(argv)
    try:
        for field in ['sales','lead','head','it','it_lead']:
            if getattr(a,field) not in ACTORS: raise Stop('등록된 가상 시연 계정만 사용하세요: '+field)
        if len({a.sales,a.lead,a.head,a.it,a.it_lead}) != 5: raise Stop('담당·결재 역할은 서로 다른 계정이어야 합니다')
        if len(set(a.case))!=len(a.case) or any(not re.fullmatch(r'[A-Za-z0-9_-]{1,64}',x) for x in a.case): raise Stop('건 번호가 잘못됐거나 중복됩니다')
        for field in ['due','submitted_on']: date.fromisoformat(getattr(a,field))
        a.sales_file=selected_file(a.sales_file,'.pdf'); a.it_file=selected_file(a.it_file,'.pdf'); a.proposal_file=selected_file(a.proposal_file,'.docx')
        api=Client(a.base)
        board=api.call('GET','/tasks/board?scope=team',a.sales)
        if board.get('demo_scope') is not True: raise Stop('서버의 해당 계정 demo_scope=true 확인이 필요합니다')
        prep_rows=api.call('GET','/prep-board?scope=mine&include_ended=true',a.sales).get('rows',[])
        institutions=api.call('GET','/institutions',a.sales)
        kinds={x['institution_id']:x.get('type') for x in institutions}
        allowed={r['bid_case_id'] for r in prep_rows if kinds.get(r.get('institution_id')) in {'공공기관','교육청','지방공기업','공기업'}}
        if not set(a.case).issubset(allowed): raise Stop('지정 건은 해당 시연 계정의 현재 공공 소관 제안 준비 목록에 있어야 합니다')
        identity={'base':api.base,'cases':a.case,'actors':[a.sales,a.lead,a.head,a.it,a.it_lead],
                  'due':a.due,'submitted_on':a.submitted_on,
                  'files':[hashlib.sha256(x.read_bytes()).hexdigest() for x in [a.sales_file,a.it_file,a.proposal_file]],'terminal':a.terminal}
        journal=Journal(a.journal,identity) if a.apply else None
        w=Workflow(api,a,journal)
        for bid in a.case: print(bid+': '+w.run_case(bid))
        return 0
    except (Stop,ValueError,OSError) as exc:
        print('중단: '+str(exc),file=sys.stderr); return 1

if __name__=='__main__': sys.exit(main())
