package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.ApprovalStep;
import com.kbstar.kgi.ggreport.web.domain.BidAssignCase;
import com.kbstar.kgi.ggreport.web.domain.BidAssignLogView;
import com.kbstar.kgi.ggreport.web.domain.BidAssigneeView;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.ProposalReq;
import com.kbstar.kgi.ggreport.web.domain.ProposalTeamLogRow;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ApprovalRequestMapper;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.mapper.ProposalReqMapper;
import com.kbstar.kgi.ggreport.web.mapper.ProposalTeamMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 제안팀 구성·배정 화면(사용자 12-08) — 건별 영업·전산·디자이너 담당·배정 기록 읽기(비고는 화면에서 비워 둔다 — 서버 기능 없음). 변경 요청은 ApprovalRequestService.submitTeamChange.
 * 열람 = ProposalAccess.canSeeTeam(그 밖·관심 건 404). 응답에 사유는 싣지 않는다(결재 payload 에만). ⚠️ X-Emp-No 자기신고 위의 업무 규칙.
 */
@Service
public class ProposalTeamService {

    public static final String ACT_LIST = "PT_LIST", ACT_VIEW = "PT_VIEW", ACT_HISTORY = "PT_HISTORY", ACT_CHANGE = "PT_CHANGE";
    private static final String BID_PATTERN = "[A-Za-z0-9._-]{1,64}";

    private final ItAssignMapper items;
    private final BidAssignmentMapper sales;
    private final PrepMapper prepMapper;
    private final SysUserMapper users;
    private final ProposalReqMapper reqs;
    private final ApprovalRequestMapper approvalReqs;
    private final ProposalTeamMapper mapper;
    private final ExtCheckMapper extChecks;
    private final ProposalAccess access;
    private final BidAssignmentService assignments;
    private final OrgScope org;
    private final BidTargetSettings settings;
    private final PrepPlanMapper plans;   // 수기 공고 마감일 읽기만
    private final NoticeRoundService rounds;   // 12-16 공고 상태 기록 담당 마감(제출 마감 병합)

    public ProposalTeamService(ItAssignMapper items, BidAssignmentMapper sales, PrepMapper prepMapper, SysUserMapper users,
                               ProposalReqMapper reqs, ApprovalRequestMapper approvalReqs, ProposalTeamMapper mapper,
                               ExtCheckMapper extChecks, ProposalAccess access, BidAssignmentService assignments, OrgScope org,
                               BidTargetSettings settings, PrepPlanMapper plans, NoticeRoundService rounds) {
        this.rounds = rounds;
        this.plans = plans;
        this.items = items;
        this.sales = sales;
        this.prepMapper = prepMapper;
        this.users = users;
        this.reqs = reqs;
        this.approvalReqs = approvalReqs;
        this.mapper = mapper;
        this.extChecks = extChecks;
        this.access = access;
        this.assignments = assignments;
        this.org = org;
        this.settings = settings;
    }

    // ── GET /proposal-teams ──
    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me) {
        Map<String, String> due = noticeDeadlines();
        Map<String, String> record = rounds.recordEndByInstitution();
        Map<String, String> manual = SubmitDue.manualByCase(plans);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (BidPrep p : prepMapper.selectList()) {   // 목표(GOAL) 건만
            if (!PrepBoardService.CHECK_STATES.contains(p.getStateCd()) || !access.canSeeTeam(me, p)) {
                continue;
            }
            String bid = p.getBidCaseId();
            List<String> s = salesEmps(bid);
            List<String> all = items.selectActiveEmpsAll(bid);
            List<String> it = kindEmps(bid, all, ProposalAccess.KIND_IT);
            List<String> ds = kindEmps(bid, all, ProposalAccess.KIND_DS);
            List<String> vacant = new ArrayList<String>();
            if (s.isEmpty()) {
                vacant.add(ProposalAssignService.DEPT_SALES);
            }
            if (it.isEmpty()) {
                vacant.add(ProposalAssignService.DEPT_IT);
            }
            if (ds.isEmpty()) {
                vacant.add(ProposalAssignService.DEPT_DS);
            }
            List<String> pend = new ArrayList<String>();
            if (salesPending(bid) != null) {
                pend.add(ProposalAssignService.DEPT_SALES);
            }
            if (mapper.selectPendingTeamReq(bid, ProposalAssignService.RK_TEAM_IT) != null
                    || !pendingAssigns(bid, ProposalAccess.KIND_IT, me).isEmpty()) {
                pend.add(ProposalAssignService.DEPT_IT);
            }
            if (mapper.selectPendingTeamReq(bid, ProposalAssignService.RK_TEAM_DS) != null
                    || !pendingAssigns(bid, ProposalAccess.KIND_DS, me).isEmpty()) {
                pend.add(ProposalAssignService.DEPT_DS);
            }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("bid_case_id", bid);
            m.put("institution_id", p.getInstitutionId());
            m.put("institution_name", p.getInstitutionName());
            m.put("bid_title", p.getBidTitle());
            SubmitDue sd = SubmitDue.of(p.getBidSubjectCd(), p.getInstitutionId() == null ? null : due.get(p.getInstitutionId()),
                    p.getInstitutionId() == null ? null : SubmitDue.recordFor(p.getStateCd(), record.get(p.getInstitutionId())), manual.get(bid));
            m.put("proposal_due_date", sd == null ? null : sd.date);
            m.put("state_name", PrepService.boardStateName(p));
            m.put("sales", people(s));
            m.put("it", people(it));
            m.put("ds", people(ds));
            m.put("vacant_depts", vacant);
            m.put("pending_depts", pend);
            m.put("mine", s.contains(me.getEmpNo()) || all.contains(me.getEmpNo()));
            rows.add(m);
        }
        Collections.sort(rows, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                String x = (String) a.get("proposal_due_date");
                String y = (String) b.get("proposal_due_date");
                if (x == null && y != null) {
                    return 1;
                }
                if (x != null && y == null) {
                    return -1;
                }
                int c = x == null ? 0 : x.compareTo(y);
                if (c != 0) {
                    return c;
                }
                String n1 = (String) a.get("institution_name");
                String n2 = (String) b.get("institution_name");
                c = (n1 == null ? "" : n1).compareTo(n2 == null ? "" : n2);
                return c != 0 ? c : ((String) a.get("bid_case_id")).compareTo((String) b.get("bid_case_id"));
            }
        });
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", rows);
        return out;
    }

    // ── GET /bidcases/{id}/proposal-team ──
    @Transactional(readOnly = true)
    public Map<String, Object> detail(SysUser me, String bid) {
        BidPrep head = headOrHide(me, bid);
        OrgScope.Mode mode = org.mode();
        boolean open = PrepBoardService.CHECK_STATES.contains(head.getStateCd()) && mode != OrgScope.Mode.BROKEN;
        boolean on = mode != OrgScope.Mode.OFF;
        List<String> all = items.selectActiveEmpsAll(bid);
        Map<String, String> due = noticeDeadlines();
        Map<String, String> record = rounds.recordEndByInstitution();
        Map<String, String> manual = SubmitDue.manualByCase(plans);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("institution_id", head.getInstitutionId());
        out.put("institution_name", head.getInstitutionName());
        out.put("bid_title", head.getBidTitle());
        out.put("state_name", PrepService.boardStateName(head));
        SubmitDue sd = SubmitDue.of(head.getBidSubjectCd(), head.getInstitutionId() == null ? null : due.get(head.getInstitutionId()),
                head.getInstitutionId() == null ? null : SubmitDue.recordFor(head.getStateCd(), record.get(head.getInstitutionId())), manual.get(bid));
        out.put("proposal_due_date", sd == null ? null : sd.date);
        out.put("open", open);
        List<Map<String, Object>> depts = new ArrayList<Map<String, Object>>();
        depts.add(salesDept(me, head, open));
        depts.add(memberDept(me, head, ProposalAccess.KIND_IT, all, open, on));
        depts.add(memberDept(me, head, ProposalAccess.KIND_DS, all, open, on));
        out.put("depts", depts);
        out.put("approval_skip_available", settings.isApprovalSkip());
        out.put("max_assignees", ProposalAssignService.MAX_ASSIGNEES);
        return out;
    }

    private Map<String, Object> salesDept(SysUser me, BidPrep head, boolean open) {
        String bid = head.getBidCaseId();
        List<Map<String, Object>> members = new ArrayList<Map<String, Object>>();
        for (BidAssigneeView v : sales.selectActiveAssignees(bid)) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("emp_no", v.getEmpNo());
            m.put("name", v.getName());
            m.put("position_title", v.getPositionTitle());
            members.add(m);
        }
        Map<String, Object> pending = salesPending(bid);
        if (pending != null) {
            pending = pendingView(pending, me);
        }
        boolean can = open && !members.isEmpty() && access.openingTeam(me, head) && pending == null;
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("dept_cd", ProposalAssignService.DEPT_SALES);
        d.put("label", "영업부서");
        d.put("members", members);
        d.put("change_mode", members.isEmpty() ? "VIA_OPEN" : "APPROVAL");
        d.put("can_change", can);
        d.put("approver_name", null);
        d.put("approver_rule", "영업팀장(영업팀장이 관련되면 영업부장)");
        d.put("pending", pending);
        d.put("pending_assigns", Collections.emptyList());
        d.put("candidates", can ? assignments.candidates(me) : Collections.emptyList());
        return d;
    }

    private Map<String, Object> memberDept(SysUser me, BidPrep head, String kind, List<String> all, boolean open, boolean on) {
        String bid = head.getBidCaseId();
        List<String> mem = kindEmps(bid, all, kind);
        ProposalReq pr = mapper.selectPendingTeamReq(bid,
                ProposalAccess.KIND_DS.equals(kind) ? ProposalAssignService.RK_TEAM_DS : ProposalAssignService.RK_TEAM_IT);
        Map<String, Object> pending = pr == null ? null : pendingOf(pr, me);
        List<Map<String, Object>> pa = pendingAssigns(bid, kind, me);
        Set<String> pendSubj = new HashSet<String>();
        for (Map<String, Object> x : pa) {
            pendSubj.add((String) x.remove("_subject"));
        }
        String mode;
        boolean can;
        SysUser lead = null;
        if (mem.isEmpty()) {
            mode = "INITIAL";
            can = open && access.openingTeam(me, head);
        } else {
            lead = open ? access.teamUnitLead(me, kind, mem) : null;
            can = lead != null;
            mode = lead != null && lead.getEmpNo().equals(me.getEmpNo()) ? "DIRECT" : "APPROVAL";
        }
        List<Map<String, Object>> cand = new ArrayList<Map<String, Object>>();
        if (can && pending == null) {
            for (SysUser u : users.selectAll()) {
                if (!ProposalAccess.proposalMember(u, on) || !kind.equals(ProposalAccess.kindOfRole(u))
                        || all.contains(u.getEmpNo()) || pendSubj.contains(u.getEmpNo())) {
                    continue;
                }
                SysUser ap;
                if (lead == null) {
                    ap = access.targetLead(u);   // 처음 배정 — 대상의 팀장(기존 규칙)
                } else if (u.getEmpNo().equals(lead.getEmpNo())) {
                    ap = access.targetLead(lead);   // 팀장 본인을 넣으면 그 위
                } else {
                    SysUser l = access.targetLead(u);
                    if (l == null || !l.getEmpNo().equals(lead.getEmpNo())) {
                        continue;   // 같은 팀만
                    }
                    ap = lead;
                }
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("emp_no", u.getEmpNo());
                m.put("name", u.getName());
                m.put("position_title", u.getPositionTitle());
                m.put("approver_name", ap == null ? null : ap.getName());
                m.put("approver_resolved", ap != null);
                cand.add(m);
            }
            Collections.sort(cand, new Comparator<Map<String, Object>>() {
                @Override
                public int compare(Map<String, Object> a, Map<String, Object> b) {
                    String x = (String) a.get("name");
                    String y = (String) b.get("name");
                    int c = (x == null ? "" : x).compareTo(y == null ? "" : y);
                    return c != 0 ? c : ((String) a.get("emp_no")).compareTo((String) b.get("emp_no"));
                }
            });
        }
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("dept_cd", ProposalAccess.KIND_DS.equals(kind) ? ProposalAssignService.DEPT_DS : ProposalAssignService.DEPT_IT);
        d.put("label", ProposalAccess.KIND_DS.equals(kind) ? "디자이너" : "개발부서");
        d.put("members", people(mem));
        d.put("change_mode", mode);
        d.put("can_change", can && pending == null);
        d.put("approver_name", lead == null ? null : lead.getName());
        d.put("approver_rule", mem.isEmpty() ? "대상의 팀장(전산팀장은 그 위 부장, 디자이너는 소속 영업팀장)" : "그 부서 팀장(팀장이 바뀌는 대상이면 그 위)");
        d.put("pending", pending);
        d.put("pending_assigns", pa);
        d.put("candidates", cand);
        return d;
    }

    // ── GET /bidcases/{id}/proposal-team/history ──
    @Transactional(readOnly = true)
    public Map<String, Object> history(SysUser me, String bid) {
        headOrHide(me, bid);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        Map<Long, Boolean> autoCache = new HashMap<Long, Boolean>();
        for (BidAssignLogView l : sales.selectLog(bid)) {
            String a = l.getActionCd();
            if (!"ASSIGN".equals(a) && !"ADD".equals(a) && !"RELEASE".equals(a)) {
                continue;   // 인계(HANDOVER) 등은 싣지 않는다(존재 은닉 규칙 그대로)
            }
            String via = "ASSIGN".equals(a) ? "INITIAL" : l.getReqId() == null ? "DIRECT" : autoTitled(l.getReqId(), autoCache) ? "DEMO_SKIP" : "APPROVAL";
            rows.add(hist(l.getLoggedAt(), l.getActorName(), ProposalAssignService.DEPT_SALES, "RELEASE".equals(a) ? "REMOVE" : "ADD",
                    l.getTargetName(), via, l.getEmpVerified() == 1));
        }
        for (ProposalTeamLogRow l : mapper.selectMemberLog(bid)) {
            String a = l.getActionCd();
            rows.add(hist(l.getLoggedAt(), l.getActorName(), a.startsWith("DS_") ? ProposalAssignService.DEPT_DS : ProposalAssignService.DEPT_IT,
                    a.endsWith("_RELEASE") ? "REMOVE" : "ADD", l.getTargetName(), l.getCauseCd() == null ? "MANUAL" : l.getCauseCd(),
                    l.getEmpVerified() == 1));
        }
        Collections.sort(rows, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                String x = (String) a.get("at");
                String y = (String) b.get("at");
                return (y == null ? "" : y).compareTo(x == null ? "" : x);
            }
        });
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("items", rows);
        return out;
    }

    // ── 내부 ──
    private BidPrep headOrHide(SysUser me, String bid) {
        BidPrep head = bid != null && bid.matches(BID_PATTERN) ? items.selectCaseHead(bid) : null;   // GOAL 만
        if (head == null || !access.canSeeTeam(me, head)) {
            throw ApiException.notFound("bid case not found");
        }
        return head;
    }

    /** 영업 진행 중 변경(ASSIGNEE_CHANGE) — 내부 표식 맵(_req), 없으면 null. 응답에 싣기 전에 pendingView 로 바꾼다. */
    private Map<String, Object> salesPending(String bid) {
        BidAssignCase c = sales.selectCase(bid);
        if (c == null || c.getPendingReqId() == null) {
            return null;
        }
        ApprovalRequest ar = approvalReqs.selectById(c.getPendingReqId());
        if (ar == null || !"PENDING".equals(ar.getStatus())) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("_req", ar);
        return m;
    }

    private Map<String, Object> pendingView(Map<String, Object> raw, SysUser me) {
        ApprovalRequest ar = (ApprovalRequest) raw.get("_req");
        List<ApprovalStep> steps = approvalReqs.selectSteps(ar.getReqId());
        String approverEmp = steps.isEmpty() ? null : steps.get(0).getApproverEmpNo();
        return pend(ar.getReqId(), ar.getRequesterEmpNo(), approverEmp, ar.getCreatedAt(), me);
    }

    private Map<String, Object> pendingOf(ProposalReq pr, SysUser me) {
        return pend(pr.getReqId(), pr.getRequesterEmpNo(), pr.getApproverEmpNo(), pr.getCreatedAt(), me);
    }

    private Map<String, Object> pend(Long reqId, String requester, String approver, String at, SysUser me) {
        SysUser rq = requester == null ? null : users.selectByEmpNo(requester);
        SysUser ap = approver == null ? null : users.selectByEmpNo(approver);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("req_id", reqId);
        m.put("requester_name", rq == null ? null : rq.getName());
        m.put("approver_name", ap == null ? null : ap.getName());
        m.put("created_at", at);
        m.put("can_cancel", me.getEmpNo().equals(requester));   // 취소 = 요청자 본인만(기존 cancel 규칙)
        return m;
    }

    /** 진행 중 처음 배정(PROPOSAL_ASSIGN) 중 그 종류. 내부 키 _subject 는 호출자가 떼어 낸다. */
    private List<Map<String, Object>> pendingAssigns(String bid, String kind, SysUser me) {
        String rk = ProposalAccess.KIND_DS.equals(kind) ? ProposalAssignService.RK_DS : ProposalAssignService.RK_IT;
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (ProposalReq pr : reqs.selectPendingAssigns(bid)) {
            if (!rk.equals(pr.getKindCd())) {
                continue;
            }
            SysUser s = users.selectByEmpNo(pr.getSubjectEmpNo());
            Map<String, Object> m = pendingOf(pr, me);
            m.put("subject_name", s == null ? null : s.getName());
            m.put("_subject", pr.getSubjectEmpNo());
            out.add(m);
        }
        return out;
    }

    private boolean autoTitled(Long reqId, Map<Long, Boolean> cache) {
        Boolean b = cache.get(reqId);
        if (b == null) {
            ApprovalRequest r = approvalReqs.selectById(reqId);
            b = r != null && r.getTitle() != null && r.getTitle().startsWith(TargetChangeService.AUTO_TITLE_PREFIX);
            cache.put(reqId, b);
        }
        return b;
    }

    private static Map<String, Object> hist(String at, String actorName, String dept, String action, String targetName, String via, boolean verified) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("at", at);
        m.put("actor_name", actorName);
        m.put("dept_cd", dept);
        m.put("action_cd", action);
        m.put("target_name", targetName);
        m.put("via_cd", via);
        m.put("emp_verified", verified);   // false = 자기신고(위조 가능)
        return m;
    }

    private List<String> salesEmps(String bid) {
        List<String> out = new ArrayList<String>();
        for (BidAssigneeView v : sales.selectActiveAssignees(bid)) {
            out.add(v.getEmpNo());
        }
        return out;
    }

    private List<String> kindEmps(String bid, List<String> all, String kind) {
        List<String> out = new ArrayList<String>();
        for (String e : all) {
            if (kind.equals(items.selectActiveKind(bid, e))) {
                out.add(e);
            }
        }
        return out;
    }

    private List<Map<String, Object>> people(List<String> emps) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (String e : emps) {
            SysUser u = users.selectByEmpNo(e);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("emp_no", e);
            m.put("name", u == null ? null : u.getName());
            out.add(m);
        }
        return out;
    }

    /** 공고 제출 마감일 — ProposalWorkspaceService.noticeDeadlines 와 같은 원천·같은 엄격 검사(형식 밖 값은 버린다). */
    private Map<String, String> noticeDeadlines() {
        Map<String, String> m = new HashMap<String, String>();
        for (ExtCheck c : extChecks.selectLatestNoticeDeadlines()) {
            String d = c.getDeadlineAt() == null ? "" : c.getDeadlineAt().trim();
            if (c.getInstitutionId() == null || d.isEmpty()) {
                continue;
            }
            try {
                m.put(c.getInstitutionId(), LocalDate.parse(d).toString());
            } catch (DateTimeParseException e) {
                // 형식 밖 — 버린다
            }
        }
        return m;
    }
}
