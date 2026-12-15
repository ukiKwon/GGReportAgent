package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.ProposalReq;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.CaseHistoryMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.ProposalReqMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.Ranks;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 제안서 담당자(전산팀원·전산팀장·디자이너)의 배정·열람 판정 한 자리(092, 사용자 12-07). PrepService 에 기대지 않는다(순환 방지) —
 * 사전준비 쓰기·읽기 관문(3·4단계)이 이 클래스를 부른다. 요청마다 처음부터 판정한다(캐시 없음).
 *
 * <p>결재자 해석({@link #targetLead}) — 상신 때 스냅샷, 승인 때 다시 해석해 다르면 409 APPROVER_CHANGED:
 * 전산팀원 = 대상의 전산팀장(켜짐: 같은 소속 단위의 활성 전산팀장이 정확히 1명 / 꺼짐: 결재선의 첫 활성 전산팀장),
 * <b>전산팀장 = 대상의 직속 상위 부장</b>(사용자 12-07 최종: 켜짐 = 같은 부서의 활성 IT 부서(DEPT) 부장급 전산팀장이 정확히 1명 /
 * 꺼짐 = 결재선의 첫 활성 부장급, 둘 다 상위 직급 조건 {@link Ranks#mayApprove}), 디자이너 = 소속 영업팀장({@code sameTeamLead}). 못 정하면 null.
 * ⚠️ 사번은 X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
 */
@Component
public class ProposalAccess {

    public static final String KIND_IT = "IT", KIND_DS = "DS";
    public static final String SEC_PREP = "PREP", SEC_AFTER = "AFTER";

    private final ItAssignMapper items;
    private final ProposalReqMapper reqs;
    private final SysUserMapper users;
    private final BidAssignmentService assignments;
    private final OrgScope org;
    private final WatchGate watch;
    private final BidTargetSettings settings;
    private final CaseHistoryMapper history;

    public ProposalAccess(ItAssignMapper items, ProposalReqMapper reqs, SysUserMapper users,
                          BidAssignmentService assignments, OrgScope org, WatchGate watch, BidTargetSettings settings,
                          CaseHistoryMapper history) {
        this.history = history;
        this.items = items;
        this.reqs = reqs;
        this.users = users;
        this.assignments = assignments;
        this.org = org;
        this.watch = watch;
        this.settings = settings;
    }

    // ── 구간(2단계) ─────────────────────────────────────────────────────

    /** 기관 상세의 세 구간 — PREP(사전준비, PROPOSAL 앞) · PROPOSAL(제안서 작성, PROPOSAL..PT) · AFTER(협약 및 사후관리, PT 뒤). */
    public enum Sec { PREP, PROPOSAL, AFTER }

    public static final String ACC_NONE = "NONE", ACC_READ = "READ", ACC_WRITE = "WRITE";
    public static final String B_HEAD = "HEAD", B_DEPT_HEAD = "DEPT_HEAD", B_SALES_ASSIGNEE = "SALES_ASSIGNEE",
            B_SALES_LEAD = "SALES_LEAD", B_SALES_DEPT_READ = "SALES_DEPT_READ", B_PROPOSAL_ASSIGNEE = "PROPOSAL_ASSIGNEE";
    public static final String B_PROPOSAL_HISTORY = "PROPOSAL_HISTORY";   // 12-14 끝난 건 — 같은 팀 옛 제안서 담당: 2구간 읽기만, 이름 가림
    public static final String B_PROPOSAL_TEAM = "PROPOSAL_TEAM";   // 12-15 전산팀장 — 팀원의 진행 중 IT 배정 건: 2구간 읽기만, 이름 가림

    /** 제안서 담당자 쓰기 칸·계획 단계 — 사용자 12-07: 전산·디자이너는 '제안서 작성' 구간을 읽기만(쓰기·업로드는 영업, 담당자 작업은 '제안서 작성' 메뉴). 화면 writable 표시용, 쓰기 관문 없음. */
    public static final Set<String> PROPOSAL_WRITE_COLS = Collections.emptySet();
    public static final Set<String> PROPOSAL_PLAN_STEPS = Collections.emptySet();

    /**
     * 칸·단계 코드 → 구간. PrepSteps 순서에서 계산한다(묶음 안 칸은 그 묶음의 단계 자리): PROPOSAL 앞 = PREP, PROPOSAL..PT = PROPOSAL, 그 뒤 = AFTER.
     * 모르는 코드(null·형식 밖 포함)는 null — 호출자는 거부로 읽는다. DB 없음.
     */
    public static Sec secOf(String cd) {
        if (cd == null) {
            return null;
        }
        if (PrepSteps.RATE_PRE.equals(cd)) {
            return Sec.PREP;   // 단계 목록에서 빠진 뒤에도 기존 일정은 사전준비 권한으로 본다.
        }
        int i = PrepSteps.ORDER.indexOf(cd);
        if (i < 0) {
            for (Map.Entry<String, List<String>> e : PrepSteps.SUBS.entrySet()) {
                if (e.getValue().contains(cd)) {
                    i = PrepSteps.ORDER.indexOf(e.getKey());
                    break;
                }
            }
        }
        if (i < 0) {
            return null;
        }
        if (i < PrepSteps.ORDER.indexOf("PROPOSAL")) {
            return Sec.PREP;
        }
        return i <= PrepSteps.ORDER.indexOf("PT") ? Sec.PROPOSAL : Sec.AFTER;
    }

    /**
     * 이 호출자의 구간별 권한(요청마다 처음부터). 관계없는 호출자(관심 건의 바깥 사람 포함)는 null — 호출자가 404 로 숨긴다.
     * salesCanSee = 기존 사전준비 열람 규칙(PrepService.requireVisible — 대표·본부장·영업 담당·영업팀장·같은 부서 확정 건 읽기)을 통과했는가.
     * 이 클래스는 PrepService 에 기대지 않으므로(순환 방지) 그 결과를 호출자가 넘긴다.
     * 반환: {basis, sections{prep,proposal,after}, view_requests(제안서 담당자만, 그 밖 null), proposal_assign{enabled, reason}}.
     */
    public Map<String, Object> accessOf(SysUser me, BidPrep p, boolean salesCanSee) {
        if (me == null || p == null || me.getEmpNo() == null) {
            return null;
        }
        boolean goal = WatchGate.isGoal(p);
        if (!goal && !(salesCanSee && watch.insider(me.getEmpNo(), p))) {
            return null;   // 관심(♥) 건 — ♥ 내부자만
        }
        String basis;
        String prep = ACC_NONE, proposal = ACC_NONE, after = ACC_NONE;
        Map<String, Object> viewRequests = null;
        if (salesCanSee) {
            basis = salesBasis(me, p);
            String lv = B_SALES_ASSIGNEE.equals(basis) ? ACC_WRITE : ACC_READ;
            prep = lv;
            proposal = lv;
            after = lv;
        } else if (proposalAssignee(me, p)) {
            basis = B_PROPOSAL_ASSIGNEE;
            boolean open = PrepBoardService.CHECK_STATES.contains(p.getStateCd()) && org.mode() != OrgScope.Mode.BROKEN;
            Map<String, Object> vp = viewRequest(me, p, SEC_PREP, open);
            Map<String, Object> va = viewRequest(me, p, SEC_AFTER, open);
            prep = "APPROVED".equals(vp.get("status")) ? ACC_READ : ACC_NONE;
            after = "APPROVED".equals(va.get("status")) ? ACC_READ : ACC_NONE;
            proposal = ACC_WRITE;
            viewRequests = new LinkedHashMap<String, Object>();
            viewRequests.put("prep", vp);
            viewRequests.put("after", va);
        } else if (goal && historyAssignee(me, p)) {   // 12-14 — 끝난 건 같은 팀 옛 제안서 담당: 2구간 읽기만, 열람 요청·배정 없음
            basis = B_PROPOSAL_HISTORY;
            proposal = ACC_READ;
        } else if (goal && itLeadViewer(me, p)) {   // 12-15 전산팀장 — 팀원 진행 중 건: 2구간 읽기만(열람 요청·배정 없음)
            basis = B_PROPOSAL_TEAM;
            proposal = ACC_READ;
        } else {
            return null;
        }
        Map<String, Object> sections = new LinkedHashMap<String, Object>();
        sections.put("prep", prep);
        sections.put("proposal", proposal);
        sections.put("after", after);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("basis", basis);
        out.put("sections", sections);
        out.put("view_requests", viewRequests);
        out.put("proposal_assign", proposalAssignState(me, p, goal));
        return out;
    }

    /** 영업 열람 규칙을 통과한 호출자의 근거 — 담당 영업(쓰기) > 대표·부서장(읽기) > 영업팀장 > 같은 부서 읽기. 모두 읽기 전용(담당 영업만 WRITE). */
    private String salesBasis(SysUser me, BidPrep p) {
        String r = trim(me.getRole());
        boolean sales = BidAssignmentService.MEMBER_ROLE.equals(r) || BidAssignmentService.LEAD_ROLE.equals(r);
        if (sales && ApproverRules.active(me) && assignments.isActiveAssignee(p.getBidCaseId(), me.getEmpNo())) {
            return B_SALES_ASSIGNEE;
        }
        OrgScope.Reach reach = assignments.reach(me);
        if (reach != null && reach.all()) {
            return B_HEAD;
        }
        if (reach != null && reach.headLike() && assignments.inReach(p, reach)) {
            return B_DEPT_HEAD;
        }
        if (BidAssignmentService.LEAD_ROLE.equals(r) && assignments.leadsCaseTeam(me, p)) {
            return B_SALES_LEAD;
        }
        return B_SALES_DEPT_READ;
    }

    /** 제안서 담당자의 구간 열람 요청 현황 — status NONE/PENDING/APPROVED. 사번은 싣지 않는다(결재자 이름만). */
    private Map<String, Object> viewRequest(SysUser me, BidPrep p, String section, boolean open) {
        String bid = p.getBidCaseId();
        String status = "NONE";
        Long reqId = null;
        String approverEmp = null;
        for (ProposalReq r : reqs.selectApprovedViews(bid, me.getEmpNo())) {
            if (section.equals(r.getSectionCd())) {
                status = "APPROVED";
                reqId = r.getReqId();
                approverEmp = r.getApproverEmpNo();
                break;
            }
        }
        if ("NONE".equals(status)) {
            for (ProposalReq r : reqs.selectPendingInvolving(bid, me.getEmpNo())) {
                if ("VIEW".equals(r.getKindCd()) && me.getEmpNo().equals(r.getSubjectEmpNo()) && section.equals(r.getSectionCd())) {
                    status = "PENDING";
                    reqId = r.getReqId();
                    approverEmp = r.getApproverEmpNo();
                    break;
                }
            }
        }
        SysUser approver = null;
        if (approverEmp != null) {
            approver = users.selectByEmpNo(approverEmp);
        } else if (open) {
            approver = caseLead(p, me.getEmpNo());
        }
        boolean resolved = approver != null && !approver.getEmpNo().equals(me.getEmpNo());
        boolean can = "NONE".equals(status) && open && resolved;
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("status", status);
        m.put("req_id", reqId);
        m.put("approver_name", approver == null ? null : approver.getName());
        m.put("can_request", can);
        m.put("approval_skip_available", can && settings.isApprovalSkip());
        return m;
    }

    /** 제안서 담당자 배정 요청 가능 여부 — enabled / reason(WATCH_CASE · NOT_OPENING_TEAM · STATE · null). */
    private Map<String, Object> proposalAssignState(SysUser me, BidPrep p, boolean goal) {
        String reason = null;
        if (!goal) {
            reason = "WATCH_CASE";
        } else if (!openingTeam(me, p)) {
            reason = "NOT_OPENING_TEAM";
        } else if (!PrepBoardService.CHECK_STATES.contains(p.getStateCd()) || org.mode() == OrgScope.Mode.BROKEN) {
            reason = "STATE";
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("enabled", reason == null);
        m.put("reason", reason);
        return m;
    }

    /** 역할로 본 제안서 담당 종류 — 전산팀·전산팀장 = IT, 디자이너 = DS, 그 밖 null. DB 없음. */
    public static String kindOfRole(SysUser u) {
        if (OrgScope.isItRole(u)) {
            return KIND_IT;
        }
        return u != null && Teams.DESIGNER_TEAM.equals(trim(u.getRole())) ? KIND_DS : null;
    }

    public static boolean isProposalRole(SysUser u) {
        return kindOfRole(u) != null;
    }

    static final int HISTORY_PEER_MAX = 500;   // IN 목록 상한(Oracle 1000 아래) — 넘으면 본인만(넓히지 않음)

    /**
     * 12-14 밤 2(사용자 b안) — 이력 [제안서 작업] 탭·[제안서 작업이력 보기]의 '자기 팀' 사번 묶음. 한 자리 — CaseHistoryService.extCases 와 historyAssignee 가 이것만 쓴다.
     * 빈 집합(=아무 건도 못 봄): me·사번 없음 ∨ kind null ∨ kind ≠ kindOfRole(me) ∨ ctx null ∨ BROKEN ∨ proposalMember 아님(비활성·켜짐에서 IT 인데 소속 기능 IT 아님).
     * {me}(본인만 = 옛 규칙): 꺼짐(OFF) ∨ 소속 단위 없음·사용 중지 ∨ 단위 수준이 TEAM/DEPT 아님 ∨ IT 인데 단위 기능이 IT 아님 ∨ 인원이 상한 초과.
     * 그 밖(켜짐): me + 같은 ORG_UNIT_CD(정확히 같은 단위 — 하위 팀 미포함) ∧ kindOfRole = kind 인 사람(비활성 포함 — 옛 담당의 건).
     * 예외(S1·사용자 답): IT 부장(OrgScope.isItHead — OrgScope.reach 의 B_IT_HEAD 와 같은 판정)은 같은 단위 + 직속 하위 단위의 IT 사람(OrgScope.itMembers, 사용 중 단위만).
     * 팀은 지금 조직으로 계산한다(당시 팀 기록 없음 — 팀을 옮긴 사람의 옛 건은 새 팀으로 따라간다). ⚠️ X-Emp-No 자기신고 위의 업무 규칙.
     */
    static Set<String> historyTeam(SysUser me, String kind, OrgScope.Ctx c) {
        return historyTeam0(me, kind, c, null);
    }

    /**
     * NEXT 200 F4 — historyTeam 이 '팀을 실제로 풀어 냈는가'. 켜짐 ∧ 소속 단위 유효(TEAM/DEPT, IT 면 기능 IT) ∧ 인원 상한 이내일 때만 true.
     * 꺼짐·깨짐·빈 집합·{나}로 좁혀진 경우는 false — 화면의 '팀원 배정 건 포함' 이름표를 달지 말아야 하는 경우. historyTeam 과 한 자리(같은 코드).
     */
    static boolean historyTeamResolved(SysUser me, String kind, OrgScope.Ctx c) {
        boolean[] resolved = new boolean[1];
        historyTeam0(me, kind, c, resolved);
        return resolved[0];
    }

    private static Set<String> historyTeam0(SysUser me, String kind, OrgScope.Ctx c, boolean[] resolved) {
        if (me == null || me.getEmpNo() == null || kind == null || c == null || c.mode == OrgScope.Mode.BROKEN
                || !kind.equals(kindOfRole(me)) || !proposalMember(me, c.mode != OrgScope.Mode.OFF)) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<String>();
        out.add(me.getEmpNo());
        if (c.mode != OrgScope.Mode.ON || me.getOrgUnitCd() == null || c.unit == null) {
            return out;
        }
        OrgUnit u = c.unit.get(me.getOrgUnitCd());   // 켜짐 ctx 는 사용 중 단위만 싣는다 — 사용 중지 단위면 null
        if (u == null || !(OrgScope.LV_TEAM.equals(u.getUnitLevel()) || OrgScope.LV_DEPT.equals(u.getUnitLevel()))
                || (KIND_IT.equals(kind) && !OrgScope.FN_IT.equals(u.getFuncCd()))) {
            return out;
        }
        if (KIND_IT.equals(kind) && OrgScope.isItHead(me, u)) {
            out.addAll(OrgScope.itMembers(u.getUnitCd(), c));   // IT 부장 = 부서 + 직속 하위 팀의 전산 사람
        } else {
            for (SysUser x : c.all) {
                if (x.getEmpNo() != null && u.getUnitCd().equals(x.getOrgUnitCd()) && kind.equals(kindOfRole(x))) {
                    out.add(x.getEmpNo());
                }
            }
        }
        if (out.size() > HISTORY_PEER_MAX) {
            return Collections.singleton(me.getEmpNo());
        }
        if (resolved != null) { resolved[0] = true; }
        return out;
    }

    /**
     * 12-14(사용자 b안) — [제안서 작업이력 보기]: 끝난 건의 '같은 팀'(historyTeam) 누구든 그 종류로 배정됐던 건을 전산·디자이너가 2구간만 읽기.
     * 요청마다 처음부터, 하나라도 어긋나면 false: 목표 건 ∧ historyTeam 비어 있지 않음 ∧ 그 묶음의 배정 행(ACTIVE 무관) ∧
     * 3팀 작업(TASKS) 있음 ∧ 끝난 종류(assignments.endedGoal). = CaseHistoryService extCases + requireWorkCase 범위.
     * 읽기 판정 전용 — 쓰기·결재·내려받기·1·3구간·열람 요청에 쓰지 말 것. ⚠️ X-Emp-No 자기신고 위의 업무 규칙(사칭 방지 아님).
     */
    public boolean historyAssignee(SysUser me, BidPrep p) {
        if (me == null || p == null || me.getEmpNo() == null || !WatchGate.isGoal(p)) {
            return false;
        }
        String kind = kindOfRole(me);   // 한 번만(R2)
        Set<String> peers = historyTeam(me, kind, org.ctx());
        if (peers.isEmpty()) {
            return false;
        }
        String bid = p.getBidCaseId();
        if (history.countEverProposalOf(bid, new ArrayList<String>(peers), kind) < 1) {
            return false;
        }
        if (history.countProposalTasks(bid, CaseHistoryService.workTeams()) < 1) {
            return false;
        }
        return assignments.endedGoal(p);
    }

    /**
     * 12-15 전산팀장 — 팀원(historyTeam, 본인 제외)의 진행 중 활성 IT 배정 건, 2구간 읽기만. 요청마다 처음부터·fail-closed.
     * 끝난 건(assignments.endedGoal — 손 체크 칸 기준이라 상태와 다를 수 있음)은 제외 — 목록(PrepBoardItView canView)과 같은 판정, 끝난 건은 historyAssignee 몫.
     * 호출처(정확히 5곳): accessOf(경유로 ProposalWorkspaceService /access 1곳), PrepService.visibleOrPrepGrant, PrepSubmitDocService.requireDocViewer, PrepBoardItView.
     * 읽기 전용 — 쓰기·결재·내려받기·1·3구간·열람 요청·workspace 에 쓰지 말 것. ⚠️ X-Emp-No 자기신고 위의 업무 규칙(사칭 방지 아님).
     */
    public boolean itLeadViewer(SysUser me, BidPrep p) {
        if (me == null || p == null || me.getEmpNo() == null || !ApproverRules.active(me) || !WatchGate.isGoal(p)
                || !PrepBoardService.CHECK_STATES.contains(p.getStateCd()) || !OrgScope.IT_LEAD_ROLE.equals(trim(me.getRole()))) {
            return false;
        }
        Set<String> team = historyTeam(me, KIND_IT, org.ctx());   // PrepBoardItView.people(lead) 와 같은 원천. BROKEN=빈, 꺼짐={나}
        if (team.size() < 2 || assignments.endedGoal(p)) {
            return false;
        }
        for (String emp : items.selectActiveEmps(p.getBidCaseId())) {   // ACTIVE_YN=1 ∧ KIND_CD='IT'
            if (!emp.equals(me.getEmpNo()) && team.contains(emp)) {
                return true;
            }
        }
        return false;
    }

    /** 역할 이름이 그 종류에 맞는가(역할 변경 때 배정을 유지할지 판정). */
    static boolean roleFitsKind(String role, String kind) {
        String r = role == null ? "" : role.trim();
        if (KIND_IT.equals(kind)) {
            return OrgScope.IT_MEMBER_ROLE.equals(r) || OrgScope.IT_LEAD_ROLE.equals(r);
        }
        return KIND_DS.equals(kind) && Teams.DESIGNER_TEAM.equals(r);
    }

    /** 배정 대상이 될 수 있는 사람 — ACTIVE ∧ (IT 역할 ∧ (켜짐이면 소속 기능 IT) ∨ 디자이너). */
    public static boolean proposalMember(SysUser u, boolean orgOn) {
        if (u == null || !ApproverRules.active(u)) {
            return false;
        }
        String k = kindOfRole(u);
        if (KIND_IT.equals(k)) {
            return !orgOn || OrgScope.FN_IT.equals(u.getOrgFuncCd());
        }
        return KIND_DS.equals(k);
    }

    /** 개설 팀 — ACTIVE 영업팀·영업팀장이 그 건의 활성 영업 담당이거나, 영업팀장이 그 건 팀의 팀장(leadsCaseTeam). */
    public boolean openingTeam(SysUser me, BidPrep p) {
        if (me == null || p == null || !ApproverRules.active(me)) {
            return false;
        }
        String r = trim(me.getRole());
        boolean member = BidAssignmentService.MEMBER_ROLE.equals(r);
        boolean lead = BidAssignmentService.LEAD_ROLE.equals(r);
        if (!member && !lead) {
            return false;
        }
        return assignments.isActiveAssignee(p.getBidCaseId(), me.getEmpNo()) || (lead && assignments.leadsCaseTeam(me, p));
    }

    /**
     * 요청마다 처음부터: 호출자 ACTIVE ∧ 목표(GOAL) 건 ∧ 상태 ∈ CHECK_STATES ∧ 조직 BROKEN 아님 ∧ 활성 배정 행(종류 = 지금 역할) ∧
     * (IT 면 켜짐일 때 소속 기능 IT). 하나라도 어긋나면 false(fail-closed).
     */
    public boolean proposalAssignee(SysUser me, BidPrep p) {
        if (me == null || p == null || !ApproverRules.active(me) || !WatchGate.isGoal(p)
                || !PrepBoardService.CHECK_STATES.contains(p.getStateCd())) {
            return false;
        }
        OrgScope.Mode mode = org.mode();
        if (mode == OrgScope.Mode.BROKEN) {
            return false;
        }
        String kind = items.selectActiveKind(p.getBidCaseId(), me.getEmpNo());
        return kind != null && kind.equals(kindOfRole(me)) && proposalMember(me, mode != OrgScope.Mode.OFF);
    }

    /** proposalAssignee ∧ 그 구간(PREP/AFTER)의 승인된 열람 요청이 있음. */
    public boolean viewGrant(SysUser me, BidPrep p, String section) {
        return proposalAssignee(me, p) && reqs.countApprovedView(p.getBidCaseId(), me.getEmpNo(), section) > 0;
    }

    // ── 제안팀 구성·배정(12-08) ─────────────────────────────────────────

    /**
     * 제안팀 화면 읽기 — 목표 건만(관심 건 false). 담당 영업·그 팀 영업팀장(openingTeam) · 그 건 전산·디자이너 담당(종류 = 지금 역할) ·
     * 그 담당의 팀장(targetLead) · 조직 범위 안 영업부장·본부장·대표(reachesCase). 그 밖 false — 호출자가 404 로 숨긴다. 상태는 보지 않는다(끝난 건 포함).
     */
    public boolean canSeeTeam(SysUser me, BidPrep p) {
        if (me == null || p == null || me.getEmpNo() == null || !ApproverRules.active(me) || !WatchGate.isGoal(p)) {
            return false;
        }
        String bid = p.getBidCaseId();
        if (openingTeam(me, p) || assignments.isActiveAssignee(bid, me.getEmpNo())) {
            return true;
        }
        String k = items.selectActiveKind(bid, me.getEmpNo());
        if (k != null && k.equals(kindOfRole(me))) {
            return true;
        }
        return leadOfAnyMember(me, bid) || assignments.reachesCase(me, bid);
    }

    /**
     * 그 종류(IT/DS) 변경을 요청할 수 있는 '부서 팀장' — 호출자가 그 종류의 이 건 담당이면 그 사람의 팀장(전산팀장 담당이면 본인),
     * 호출자가 그 종류 담당 누군가의 팀장이면 본인. 아니면 null. members = 그 종류의 지금 담당 사번.
     */
    public SysUser teamUnitLead(SysUser me, String kind, List<String> members) {
        if (me == null || !ApproverRules.active(me) || members == null || members.isEmpty()) {
            return null;
        }
        if (members.contains(me.getEmpNo()) && kind.equals(kindOfRole(me))) {
            if (KIND_IT.equals(kind) && OrgScope.IT_LEAD_ROLE.equals(trim(me.getRole()))) {
                return me;
            }
            return targetLead(me);
        }
        for (String e : members) {
            SysUser u = users.selectByEmpNo(e);
            SysUser l = u == null ? null : targetLead(u);
            if (l != null && l.getEmpNo().equals(me.getEmpNo())) {
                return me;
            }
        }
        return null;
    }

    /** 이 건 전산·디자이너 담당 누군가의 팀장인가(전산팀장·영업팀장만 계산 — 그 밖 역할은 바로 false). */
    private boolean leadOfAnyMember(SysUser me, String bid) {
        String r = trim(me.getRole());
        if (!OrgScope.IT_LEAD_ROLE.equals(r) && !BidAssignmentService.LEAD_ROLE.equals(r)) {
            return false;
        }
        for (String e : items.selectActiveEmpsAll(bid)) {
            SysUser u = users.selectByEmpNo(e);
            SysUser l = u == null ? null : targetLead(u);
            if (l != null && l.getEmpNo().equals(me.getEmpNo())) {
                return true;
            }
        }
        return false;
    }

    /** 배정 결재자 해석 — 해제(대상의 현재 팀장)·결재 모두 이것만 쓴다. 못 정하면 null. */
    public SysUser targetLead(SysUser target) {
        String kind = kindOfRole(target);
        SysUser lead;
        if (KIND_IT.equals(kind)) {
            lead = OrgScope.IT_LEAD_ROLE.equals(trim(target.getRole())) ? directHead(target) : itTeamLead(target);
        } else if (KIND_DS.equals(kind)) {
            lead = assignments.sameTeamLead(target);
        } else {
            lead = null;
        }
        return lead != null && ApproverRules.active(lead) && !lead.getEmpNo().equals(target.getEmpNo()) ? lead : null;
    }

    /**
     * 열람 요청 결재자 해석 — 그 건 영업팀장. 활성 영업 담당들의 팀장이 한 명이면 그 사람, 아니면 그 담당 배정을 올린 사람의 팀장.
     * 활성·영업팀장이고 그 건 팀의 팀장(leadsCaseTeam)이어야 한다 — 상신 때와 승인 때 같은 함수로 다시 해석한다. 못 정하면 null.
     */
    public SysUser caseLead(BidPrep p, String subjectEmp) {
        String bid = p.getBidCaseId();
        Set<String> leads = new LinkedHashSet<String>();
        for (String e : assignments.activeEmpNos(bid)) {
            SysUser l = assignments.teamLeadOfEmp(e);
            if (l != null) {
                leads.add(l.getEmpNo());
            }
        }
        SysUser found = null;
        if (leads.size() == 1) {
            found = users.selectByEmpNo(leads.iterator().next());
        } else {
            String by = items.selectAssignedBy(bid, subjectEmp);
            found = by == null ? null : assignments.teamLeadOfEmp(by);
        }
        return found != null && ApproverRules.active(found) && BidAssignmentService.LEAD_ROLE.equals(trim(found.getRole()))
                && assignments.leadsCaseTeam(found, p) ? found : null;
    }

    // ── 내부 ───────────────────────────────────────────────────────────

    /** 전산팀원의 전산팀장 — 켜짐: 같은 소속 단위의 활성 전산팀장이 정확히 1명, 꺼짐: 수동 결재선의 첫 전산팀장. */
    private SysUser itTeamLead(SysUser target) {
        List<SysUser> all = users.selectAll();
        if (org.enabled()) {
            if (target.getOrgUnitCd() == null) {
                return null;
            }
            SysUser found = null;
            int n = 0;
            for (SysUser u : all) {
                if (ApproverRules.active(u) && OrgScope.IT_LEAD_ROLE.equals(trim(u.getRole()))
                        && target.getOrgUnitCd().equals(u.getOrgUnitCd()) && !u.getEmpNo().equals(target.getEmpNo())) {
                    found = u;
                    n++;
                }
            }
            return n == 1 ? found : null;
        }
        if (target.getApproverManual() != 1) {
            return null;
        }
        Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        for (SysUser u : all) {
            byEmp.put(u.getEmpNo(), u);
        }
        SysUser l = ApproverRules.firstInChain(target, byEmp, OrgScope.IT_LEAD_ROLE);
        return l != null && ApproverRules.active(l) ? l : null;
    }

    /**
     * 전산팀장의 직속 상위 부장(사용자 12-07). 대상이 이미 부장급이면 '상위 부장'이 없어 null.
     * 켜짐: 활성 ∧ 전산팀장 역할 ∧ IT 기능 부서(DEPT) 소속 ∧ 부장급 ∧ 대상의 부서 부장({@code headOfDept}) 이 정확히 1명이고 상위 직급일 때.
     * 꺼짐: 대상의 결재선({@code ApproverRules.chain})에서 처음 만나는 활성 부장급(임원 제외·상위 직급).
     */
    private SysUser directHead(SysUser target) {
        if (ApproverRules.level(target) >= 2) {
            return null;
        }
        List<SysUser> all = users.selectAll();
        if (org.enabled()) {
            SysUser found = null;
            int n = 0;
            for (SysUser u : all) {
                if (ApproverRules.active(u) && OrgScope.IT_LEAD_ROLE.equals(trim(u.getRole())) && OrgScope.LV_DEPT.equals(u.getOrgLevel())
                        && OrgScope.FN_IT.equals(u.getOrgFuncCd()) && ApproverRules.level(u) >= 2
                        && ApproverRules.headOfDept(target, u) && !u.getEmpNo().equals(target.getEmpNo())) {
                    found = u;
                    n++;
                }
            }
            return n == 1 && Ranks.mayApprove(target, found) ? found : null;
        }
        Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        for (SysUser u : all) {
            byEmp.put(u.getEmpNo(), u);
        }
        for (SysUser u : ApproverRules.chain(target, byEmp)) {
            if (ApproverRules.active(u) && !Teams.EXEC_ROLE.equals(trim(u.getRole())) && ApproverRules.level(u) >= 2
                    && Ranks.mayApprove(target, u)) {
                return u;
            }
        }
        return null;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
