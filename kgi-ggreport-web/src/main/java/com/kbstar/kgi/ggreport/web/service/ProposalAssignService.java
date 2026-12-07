package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.ApprovalStep;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.ProposalReq;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ProposalReqIn;
import com.kbstar.kgi.ggreport.web.mapper.ApprovalRequestMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.ProposalReqMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApprovalTypes;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.MenuPerms;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 제안서 담당자 배정(결재형)·구간 열람 요청 — 1단계 골격(092, 사용자 12-07 최종). 배정·해제·자동 해제·연쇄는 이 서비스 한 곳이고,
 * 결재 요청 행(APPROVAL_REQUEST·STEP)을 만드는 상신은 {@link ApprovalRequestService}(순환 방지)가 이 서비스의 plan·claim·apply 를 부른다.
 *
 * <p>규칙 요약
 * <ul>
 *   <li>배정 요청자 = 개설 팀({@link ProposalAccess#openingTeam}). 대상 = 전산팀원·전산팀장·디자이너. 결재자 = {@link ProposalAccess#targetLead}
 *       (요청자 = 결재자면 결재 없이 LEAD_SELF 즉시 반영). 열람 요청자 = 그 건 활성 제안서 담당자 본인, 결재자 = 그 건 영업팀장, 구간별(PREP·AFTER).</li>
 *   <li>관심(♥) 건은 요청·배정 모두 막는다: ♥ 내부자 409 WATCH_APPROVAL_BLOCKED, 그 밖 404. 관계없는 호출자는 404(존재 은닉).</li>
 *   <li>건 잠금: 모든 쓰기 경로의 첫 DB 문장 = {@code selectStateForUpdate(bid)}(여러 건이면 번호 오름차순). 승인·반려·취소는 ApprovalRequestService 가 먼저 잠근다.</li>
 *   <li>건너뛰기(시연): BidTargetSettings 의 같은 스위치. 처리자(ACTED_BY) = 요청자, 의견 = 고정 문구, 감사 EMP_VERIFIED 기록, 쪽지 없음. 직접 반영(LEAD_SELF)에는 400.</li>
 *   <li>감사·쪽지·제목에 사유·사번을 넣지 않는다(사유는 결재 요청 payload 에만).</li>
 * </ul>
 * ⚠️ 사번은 X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class ProposalAssignService {

    public static final String ACT_LIST = "PA_LIST", ACT_REQUEST = "PA_REQUEST", ACT_VIEW_REQUEST = "PV_REQUEST",
            ACT_CLOSE = "PA_CLOSE", ACT_VIEW_CLOSE = "PV_CLOSE", ACT_VIEW_GRANT = "VIEW_GRANT", ACT_VIEW_REVOKE = "VIEW_REVOKE";
    public static final String CAUSE_APPROVAL = "APPROVAL", CAUSE_DEMO_SKIP = "DEMO_SKIP", CAUSE_LEAD_SELF = "LEAD_SELF",
            CAUSE_MANUAL = "MANUAL", CAUSE_TARGET_LEAD = "TARGET_LEAD", CAUSE_ASSIGN_GONE = "ASSIGN_GONE",
            CAUSE_REJECT = "REJECT", CAUSE_CANCEL = "CANCEL", CAUSE_APPROVER_GONE = "APPROVER_GONE",
            CAUSE_REQUESTER_GONE = "REQUESTER_GONE";
    static final String RK_IT = "ASSIGN_IT", RK_DS = "ASSIGN_DS", RK_VIEW = "VIEW";
    public static final int MAX_ASSIGNEES = 10;

    private static final String BID_PATTERN = "[A-Za-z0-9._-]{1,64}";
    private static final int REASON_MAX = 200;

    private final ItAssignMapper items;
    private final ProposalReqMapper reqs;
    private final ApprovalRequestMapper approvalReqs;
    private final SysUserMapper users;
    private final PrepMapper prepMapper;
    private final OrgScope org;
    private final WatchGate watch;
    private final ProposalAccess access;
    private final BidAssignmentService assignments;
    private final BidTargetSettings settings;
    private final PrepAudit audit;
    private final NotificationCommandService notes;

    public ProposalAssignService(ItAssignMapper items, ProposalReqMapper reqs, ApprovalRequestMapper approvalReqs, SysUserMapper users,
                                 PrepMapper prepMapper, OrgScope org, WatchGate watch, ProposalAccess access,
                                 BidAssignmentService assignments, BidTargetSettings settings, PrepAudit audit,
                                 NotificationCommandService notes) {
        this.items = items;
        this.reqs = reqs;
        this.approvalReqs = approvalReqs;
        this.users = users;
        this.prepMapper = prepMapper;
        this.org = org;
        this.watch = watch;
        this.access = access;
        this.assignments = assignments;
        this.settings = settings;
        this.audit = audit;
        this.notes = notes;
    }

    /** 상신 계획 — 검증을 모두 마친 요청 한 건(ApprovalRequestService 가 결재 행을 만들 때 읽는다). */
    public static final class Plan {
        private final String bid;
        private final BidPrep head;
        private final String state;
        private final SysUser subject;
        private final String reqKind;
        private final String section;
        private final SysUser approver;
        private final boolean direct;
        private final String reason;
        private final String openKey;

        Plan(String bid, BidPrep head, String state, SysUser subject, String reqKind, String section, SysUser approver,
             boolean direct, String reason, String openKey) {
            this.bid = bid;
            this.head = head;
            this.state = state;
            this.subject = subject;
            this.reqKind = reqKind;
            this.section = section;
            this.approver = approver;
            this.direct = direct;
            this.reason = reason;
            this.openKey = openKey;
        }

        public String getBidCaseId() { return bid; }
        public SysUser getApprover() { return approver; }
        public boolean isDirect() { return direct; }
        boolean isAssign() { return !RK_VIEW.equals(reqKind); }
        String assignKind() { return RK_DS.equals(reqKind) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT; }

        public String getReqType() { return isAssign() ? ApprovalTypes.PROPOSAL_ASSIGN : ApprovalTypes.CASE_VIEW; }

        /** 제목 — 기관명 + 유형(+구간)만. 사유·사번 없음. */
        public String getTitle() {
            String inst = head.getInstitutionName() == null ? "" : head.getInstitutionName();
            return isAssign() ? "[제안서 담당 배정] " + inst : "[열람 요청] " + inst + " · " + sectionLabel(section);
        }

        /** 결재 요청 payload — 사번 없음. 사유는 여기에만 둔다. */
        public Map<String, Object> getPayload() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("bid_case_id", bid);
            m.put("kind_cd", reqKind);
            if (section != null) {
                m.put("section_cd", section);
            }
            if (reason != null) {
                m.put("reason", reason);
            }
            return m;
        }
    }

    private static String sectionLabel(String section) {
        return ProposalAccess.SEC_PREP.equals(section) ? "제안 사전준비" : "협약 및 사후 관리";
    }

    // ── 잠금·스위치 ─────────────────────────────────────────────────────

    /** 시연 건너뛰기 스위치가 꺼졌는데 체크값이 오면 403 APPROVAL_SKIP_OFF — 설정만 본다(DB 문장 아님). */
    public void requireSkipOn() {
        if (!settings.isApprovalSkip()) {
            throw coded(403, "APPROVAL_SKIP_OFF", "결재 건너뛰기는 이 서버에서 쓸 수 없습니다. 체크를 풀고 결재 요청으로 보내 주세요.");
        }
    }

    /** 첫 DB 문장 — 건 행 FOR UPDATE. 형식이 틀리거나 건이 없으면 404, 있으면 그 상태. */
    public String lockCase(String bid) {
        if (!validBid(bid)) {
            throw ApiException.notFound("bid case not found");
        }
        String state = prepMapper.selectStateForUpdate(bid);
        if (state == null) {
            throw ApiException.notFound("bid case not found");
        }
        return state;
    }

    /** 결재 요청이 가리키는 건을 잠근다(승인·반려·취소 — 연쇄 취소·해제와 직렬화). 이 유형의 요청 행이 없으면(직접 반영) 아무것도 하지 않는다. */
    public void lockCaseOf(Long reqId) {
        ProposalReq pr = reqId == null ? null : reqs.selectByReq(reqId);
        if (pr != null) {
            prepMapper.selectStateForUpdate(pr.getBidCaseId());
        }
    }

    // ── 조회(GET proposal-assignees) ─────────────────────────────────────

    /**
     * 이 건의 제안서 담당자 현황 + 요청 가능한 후보. 개설 팀은 전부, 대표·본부장(읽기 범위 안)은 현황만, 그 밖(관심 건 포함)은 404.
     * 후보·can_request 는 건 상태가 진행 중이고 조직 설정이 정상일 때만.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me, String bid) {
        BidPrep head = validBid(bid) ? items.selectCaseHead(bid) : null;   // 목표(GOAL) 건만 — 관심 건·없는 건은 null
        if (head == null) {
            throw ApiException.notFound("bid case not found");
        }
        boolean opening = access.openingTeam(me, head);
        if (!opening && !assignments.reachesCase(me, bid)) {
            throw ApiException.notFound("bid case not found");
        }
        OrgScope.Mode mode = org.mode();
        boolean on = mode != OrgScope.Mode.OFF;
        boolean open = PrepBoardService.CHECK_STATES.contains(head.getStateCd()) && mode != OrgScope.Mode.BROKEN;
        Map<String, Object> out = assigneeMap(bid);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> assigneeRows = (List<Map<String, Object>>) out.get("assignees");
        for (Map<String, Object> a : assigneeRows) {   // 해제 가능 = 개설 팀 또는 대상의 현재 팀장 — release() 와 같은 판정(서버가 계산)
            a.put("can_release", canRelease(me, opening, (String) a.get("emp_no")));
        }
        List<String> have = items.selectActiveEmpsAll(bid);
        List<Map<String, Object>> pending = new ArrayList<Map<String, Object>>();
        Set<String> pendingSubjects = new TreeSet<String>();
        for (ProposalReq pr : reqs.selectPendingAssigns(bid)) {
            pendingSubjects.add(pr.getSubjectEmpNo());
            SysUser s = users.selectByEmpNo(pr.getSubjectEmpNo());
            SysUser a = users.selectByEmpNo(pr.getApproverEmpNo());
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("req_id", pr.getReqId());
            m.put("emp_no", pr.getSubjectEmpNo());   // 이 응답은 개설 팀·대표·본부장만 받는다. 접근 이력·쪽지·감사에는 사번을 넣지 않는다
            m.put("can_release", me.getEmpNo().equals(pr.getRequesterEmpNo()) && ApproverRules.active(me));   // 요청 취소 = 요청자 본인만(ApprovalRequestService.cancel 의 팀 내부 규칙)
            m.put("subject_name", s == null ? null : s.getName());
            m.put("kind_cd", RK_DS.equals(pr.getKindCd()) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT);
            m.put("approver_name", a == null ? null : a.getName());
            pending.add(m);
        }
        out.put("pending", pending);
        List<Map<String, Object>> cand = new ArrayList<Map<String, Object>>();
        if (opening && open) {
            List<SysUser> all = new ArrayList<SysUser>(users.selectAll());
            Collections.sort(all, new Comparator<SysUser>() {
                @Override
                public int compare(SysUser a, SysUser b) {
                    String x = a.getName() == null ? "" : a.getName();
                    String y = b.getName() == null ? "" : b.getName();
                    int c = x.compareTo(y);
                    return c != 0 ? c : a.getEmpNo().compareTo(b.getEmpNo());
                }
            });
            for (SysUser u : all) {
                if (ProposalAccess.proposalMember(u, on) && !have.contains(u.getEmpNo()) && !pendingSubjects.contains(u.getEmpNo())) {
                    SysUser lead = access.targetLead(u);
                    Map<String, Object> m = new LinkedHashMap<String, Object>();
                    m.put("emp_no", u.getEmpNo());
                    m.put("name", u.getName());
                    m.put("kind_cd", ProposalAccess.kindOfRole(u));
                    m.put("approver_name", lead == null ? null : lead.getName());
                    m.put("approver_resolved", lead != null);
                    cand.add(m);
                }
            }
        }
        out.put("candidates", cand);
        out.put("can_request", opening && open);
        out.put("approval_skip_available", settings.isApprovalSkip());
        out.put("max_assignees", MAX_ASSIGNEES);
        return out;
    }

    /** release() 의 권한 판정과 같은 규칙(DB 쓰기 없음) — 개설 팀이면 true, 아니면 대상의 현재 팀장 본인일 때 true. */
    private boolean canRelease(SysUser me, boolean opening, String empNo) {
        if (opening) {
            return true;
        }
        SysUser target = empNo == null ? null : users.selectByEmpNo(empNo);
        SysUser lead = target == null ? null : access.targetLead(target);
        return lead != null && lead.getEmpNo().equals(me.getEmpNo()) && ApproverRules.active(me);
    }

    // ── 상신 계획(검증) ─────────────────────────────────────────────────

    /**
     * 배정 요청 검증 — 잠금(lockCase) 뒤에 부른다. 순서: 건 없음·관심 건(내부자 409 / 그 밖 404)·비개설 팀 404 → 상태 409 STATE_CHANGED → 조직 깨짐 409 →
     * 입력 400(형식·NOT_PROPOSAL_MEMBER) → 이미 배정 409 ASSIGNED_ALREADY → 상한 400 → 진행 중 요청 409 PROPOSAL_REQ_PENDING →
     * 결재자 400 APPROVER_NOT_RESOLVED → 직접 반영(LEAD_SELF)에 skip 이면 400 APPROVAL_SKIP_NOT_NEEDED → 사유 400·422.
     */
    @Transactional
    public Plan planAssign(SysUser me, String bid, String state, ProposalReqIn in, boolean skip) {
        BidPrep head = goalHeadOrHide(me, bid);
        if (!access.openingTeam(me, head)) {
            throw ApiException.notFound("bid case not found");
        }
        requireOpenState(state);
        OrgScope.Mode mode = org.mode();
        if (mode == OrgScope.Mode.BROKEN) {
            throw coded(409, "ORG_BROKEN", "조직 설정이 올바르지 않아 지금은 제안서 담당자를 붙일 수 없습니다. 시스템 관리자에게 알려 주세요.");
        }
        String emp = in == null || in.getEmpNo() == null ? null : in.getEmpNo().trim();
        if (!MenuPerms.isEmpNo(emp)) {
            throw new ApiException(400, "사번(숫자 7자리) 형식이 아닙니다.");
        }
        SysUser target = users.selectByEmpNo(emp);
        if (!ProposalAccess.proposalMember(target, mode != OrgScope.Mode.OFF)) {
            throw coded(400, "NOT_PROPOSAL_MEMBER", "제안서 담당자는 사용 중인 전산팀·전산팀장(IT 소속)·디자이너만 지정할 수 있습니다.");
        }
        List<String> have = items.selectActiveEmpsAll(bid);
        if (have.contains(emp)) {
            throw coded(409, "ASSIGNED_ALREADY", "이미 이 건에 배정된 제안서 담당자입니다.");
        }
        if (have.size() >= MAX_ASSIGNEES) {
            throw coded(400, "TOO_MANY_PROPOSAL_ASSIGNEES", "제안서 담당자는 한 건에 " + MAX_ASSIGNEES + "명까지 지정할 수 있습니다.");
        }
        String openKey = bid + "|A|" + emp;
        if (reqs.countOpenKey(openKey) > 0) {
            throw pendingConflict(false);
        }
        SysUser approver = access.targetLead(target);
        if (approver == null) {
            throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        boolean direct = approver.getEmpNo().equals(me.getEmpNo());
        if (skip && direct) {
            throw coded(400, "APPROVAL_SKIP_NOT_NEEDED", "결재 없이 바로 반영되는 요청입니다. 체크를 풀고 다시 보내 주세요.");
        }
        String reason = BoardMaterialService.checkedText(in.getReason(), REASON_MAX, "사유", false);
        String rk = ProposalAccess.KIND_DS.equals(ProposalAccess.kindOfRole(target)) ? RK_DS : RK_IT;
        return new Plan(bid, head, state, target, rk, null, approver, direct, reason, openKey);
    }

    /**
     * 구간 열람 요청 검증 — 잠금 뒤에 부른다. 순서: 건 없음·관심 건(내부자 409 / 그 밖 404)·그 건 활성 제안서 담당자 아님 404 → 구간 400 → 상태 409 →
     * 조직 깨짐 409 → 이미 요청·허가 409 VIEW_REQ_OPEN → 결재자 400 APPROVER_NOT_RESOLVED → 사유 400·422.
     */
    @Transactional
    public Plan planView(SysUser me, String bid, String state, ProposalReqIn in, boolean skip) {
        BidPrep head = goalHeadOrHide(me, bid);
        String section = in == null || in.getSectionCd() == null ? null : in.getSectionCd().trim();
        if (!ProposalAccess.SEC_PREP.equals(section) && !ProposalAccess.SEC_AFTER.equals(section)) {
            if (!access.proposalAssignee(me, head)) {
                throw ApiException.notFound("bid case not found");   // 담당자도 아닌 사람에게 입력 오류로 존재를 알리지 않는다
            }
            throw coded(400, "BAD_SECTION", "열람 구간은 PREP(제안 사전준비) 또는 AFTER(협약 및 사후 관리)여야 합니다.");
        }
        if (!access.proposalAssignee(me, head)) {
            throw ApiException.notFound("bid case not found");
        }
        requireOpenState(state);
        if (org.mode() == OrgScope.Mode.BROKEN) {
            throw coded(409, "ORG_BROKEN", "조직 설정이 올바르지 않아 지금은 열람을 요청할 수 없습니다. 시스템 관리자에게 알려 주세요.");
        }
        String openKey = bid + (ProposalAccess.SEC_PREP.equals(section) ? "|VP|" : "|VA|") + me.getEmpNo();
        if (reqs.countOpenKey(openKey) > 0) {
            throw pendingConflict(true);
        }
        SysUser approver = access.caseLead(head, me.getEmpNo());
        if (approver == null || approver.getEmpNo().equals(me.getEmpNo())) {
            throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        String reason = BoardMaterialService.checkedText(in.getReason(), REASON_MAX, "사유", false);
        return new Plan(bid, head, state, me, RK_VIEW, section, approver, false, reason, openKey);
    }

    /** 관심 건이면 내부자 409 WATCH_APPROVAL_BLOCKED·그 밖 404, 없는 건 404, 목표 건이면 머리(기관명 포함). */
    private BidPrep goalHeadOrHide(SysUser me, String bid) {
        BidPrep any = prepMapper.selectPrep(bid);
        if (any == null) {
            throw ApiException.notFound("bid case not found");
        }
        if (!WatchGate.isGoal(any)) {
            if (watch.insider(me.getEmpNo(), any)) {
                watch.requireNoWatchApproval(any);
            }
            throw ApiException.notFound("bid case not found");
        }
        BidPrep head = items.selectCaseHead(bid);
        if (head == null) {
            throw ApiException.notFound("bid case not found");
        }
        return head;
    }

    private static void requireOpenState(String state) {
        if (state == null || !PrepBoardService.CHECK_STATES.contains(state)) {
            throw coded(409, "STATE_CHANGED", "이 건은 지금 제안서 담당자를 붙이거나 열람을 요청할 수 있는 상태가 아닙니다.");
        }
    }

    private static ApiException pendingConflict(boolean view) {
        return view ? coded(409, "VIEW_REQ_OPEN", "이 구간은 이미 열람을 요청했거나 허가받았습니다.")
                : coded(409, "PROPOSAL_REQ_PENDING", "같은 사람에 대한 배정 요청이 이미 결재 중입니다.");
    }

    // ── 요청 기록·반영 ──────────────────────────────────────────────────

    /** 결재 요청 행을 만든 직후 — 요청 상태 행(열린 키 선점, 중복이면 409 로 트랜잭션째 롤백) + 요청 로그 + 감사. */
    @Transactional
    public void claim(Plan plan, Long reqId, SysUser me, Actor actor, BoardUiIds.Ui ui, String now) {
        try {
            reqs.insert(reqId, plan.bid, plan.reqKind, plan.section, plan.subject.getEmpNo(), me.getEmpNo(),
                    plan.approver.getEmpNo(), plan.openKey, now);
        } catch (DuplicateKeyException e) {   // 동시 요청 — 한쪽만 성공
            throw pendingConflict(!plan.isAssign());
        }
        String action = plan.isAssign() ? ACT_REQUEST : ACT_VIEW_REQUEST;
        log(plan.bid, action, plan.subject.getEmpNo(), actor, actorEmp(actor, me.getEmpNo()), ui, CAUSE_MANUAL, reqId, now);
        audit.record(plan.bid, action, "OK", plan.state, null, actor, ui);
    }

    /** LEAD_SELF — 요청자가 곧 결재자(대상의 팀장). 결재 행 없이 즉시 반영한다(원인 LEAD_SELF, 대상에게 쪽지). */
    @Transactional
    public void applyDirect(Plan plan, SysUser me, Actor actor, BoardUiIds.Ui ui) {
        String now = Times.nowIso();
        String by = actorEmp(actor, me.getEmpNo());
        String kind = plan.assignKind();
        activate(plan.bid, plan.subject.getEmpNo(), kind, me.getEmpNo(), now, null);
        log(plan.bid, kind + "_ASSIGN", plan.subject.getEmpNo(), actor, by, ui, CAUSE_LEAD_SELF, null, now);
        audit.record(plan.bid, kind + "_ASSIGN", "OK", plan.state, CAUSE_LEAD_SELF, actor, ui);
        notifyAssigned(plan.head, me, plan.subject, kind);
    }

    /**
     * 시연 자동 승인 — 요청 직후 같은 트랜잭션(결재 단계는 호출 쪽이 APPROVED·ACTED_BY=결재자로 처리). 원인 DEMO_SKIP, 쪽지 없음.
     * 사용자 12-07 — 이력 행위자·감사 행위자 = 그 건의 결재자(plan.approver, 자기신고 확인 아님 → EMP_VERIFIED=0). 누른 사람(요청자)은 요청 이력(claim)·접근 이력에 남는다.
     * 배정 행의 ASSIGNED_BY 는 일반 승인과 같이 요청자. 결재자 사번이 Actor 형식이 아니면 400 APPROVER_NOT_RESOLVED(전체 롤백).
     * 반환 = 요청 결과 메모(사번 없음).
     */
    @Transactional
    public String applyAuto(Plan plan, Long reqId, SysUser me, Actor asRequester, BoardUiIds.Ui ui) {
        SysUser approver = plan.approver;
        Actor actor = approver == null ? Actor.anonymous() : Actor.claimed(approver.getEmpNo());   // verified=false
        if (!actor.isKnown()) {   // 방어 — planAssign·planView 가 먼저 400 을 낸다. 요청자 이름으로 대신 남기지 않는다
            throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        String now = Times.nowIso();
        String by = actor.getEmpNo();
        if (plan.isAssign()) {
            String kind = plan.assignKind();
            activate(plan.bid, plan.subject.getEmpNo(), kind, me.getEmpNo(), now, reqId);
            requireOne(reqs.closePending(reqId, "APPROVED", CAUSE_DEMO_SKIP, now));
            log(plan.bid, kind + "_ASSIGN", plan.subject.getEmpNo(), actor, by, ui, CAUSE_DEMO_SKIP, reqId, now);
            audit.record(plan.bid, kind + "_ASSIGN", "OK", plan.state, CAUSE_DEMO_SKIP, actor, ui);
            return "담당 배정 반영(시연 자동 승인)";
        }
        requireOne(reqs.approveView(reqId, CAUSE_DEMO_SKIP, now));
        log(plan.bid, ACT_VIEW_GRANT, plan.subject.getEmpNo(), actor, by, ui, CAUSE_DEMO_SKIP, reqId, now);
        audit.record(plan.bid, ACT_VIEW_GRANT, "OK", plan.state, CAUSE_DEMO_SKIP, actor, ui);
        return "열람 허가 반영(시연 자동 승인)";
    }

    /**
     * 최종 승인 반영 — decide 가 건을 먼저 잠근 뒤 부른다. 상태·결재자·대상·요청자·상한을 다시 확인하고(어긋나면 409 — 승인째 롤백),
     * 배정이면 활성 행을 만들고(ASSIGNED_BY = 요청자, REQ_ID) 열람이면 허가(APPROVED, 열린 키 유지)로 바꾼다. 반환 = 결과 메모.
     */
    @Transactional
    public String applyConsent(ApprovalRequest r, SysUser decider, Actor actor, BoardUiIds.Ui ui) {
        ProposalReq pr = reqs.selectByReq(r.getReqId());
        if (pr == null || !"PENDING".equals(pr.getStatusCd())) {
            throw new ApiException(409, "이미 처리된 요청입니다.");
        }
        String bid = pr.getBidCaseId();
        BidPrep head = items.selectCaseHead(bid);
        if (head == null || !PrepBoardService.CHECK_STATES.contains(head.getStateCd())) {
            throw coded(409, "STATE_CHANGED", "이 건은 지금 반영할 수 있는 상태가 아닙니다. 반려하고 다시 요청해 주세요.");
        }
        OrgScope.Mode mode = org.mode();
        if (mode == OrgScope.Mode.BROKEN) {
            throw coded(409, "ORG_BROKEN", "조직 설정이 올바르지 않아 지금은 반영할 수 없습니다. 시스템 관리자에게 알려 주세요.");
        }
        boolean on = mode != OrgScope.Mode.OFF;
        SysUser subject = users.selectByEmpNo(pr.getSubjectEmpNo());
        SysUser requester = users.selectByEmpNo(pr.getRequesterEmpNo());
        if (!decider.getEmpNo().equals(pr.getApproverEmpNo())) {
            throw approverChanged();
        }
        String now = Times.nowIso();
        String by = actorEmp(actor, decider.getEmpNo());
        if (RK_VIEW.equals(pr.getKindCd())) {
            if (subject == null || !access.proposalAssignee(subject, head)) {
                throw coded(409, "TARGET_CHANGED", "요청한 사람이 더는 이 건의 제안서 담당자가 아닙니다. 반려해 주세요.");
            }
            SysUser lead = access.caseLead(head, subject.getEmpNo());
            if (lead == null || !lead.getEmpNo().equals(decider.getEmpNo())) {
                throw approverChanged();
            }
            requireOne(reqs.approveView(r.getReqId(), CAUSE_APPROVAL, now));
            log(bid, ACT_VIEW_GRANT, subject.getEmpNo(), actor, by, ui, CAUSE_APPROVAL, r.getReqId(), now);
            audit.record(bid, ACT_VIEW_GRANT, "OK", head.getStateCd(), CAUSE_APPROVAL, actor, ui);
            return "열람 허가 반영";
        }
        String kind = RK_DS.equals(pr.getKindCd()) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT;
        if (subject == null || !ProposalAccess.proposalMember(subject, on) || !kind.equals(ProposalAccess.kindOfRole(subject))) {
            throw coded(409, "TARGET_CHANGED", "배정 대상의 역할·소속이 바뀌어 반영할 수 없습니다. 반려하고 다시 요청해 주세요.");
        }
        SysUser lead = access.targetLead(subject);
        if (lead == null || !lead.getEmpNo().equals(decider.getEmpNo())) {
            throw approverChanged();
        }
        if (requester == null || !access.openingTeam(requester, head)) {
            throw coded(409, "REQUESTER_CHANGED", "요청한 사람이 더는 이 건의 개설 팀이 아닙니다. 반려해 주세요.");
        }
        List<String> have = items.selectActiveEmpsAll(bid);
        if (have.contains(subject.getEmpNo())) {
            throw coded(409, "ASSIGNED_ALREADY", "이미 이 건에 배정된 제안서 담당자입니다.");
        }
        if (have.size() >= MAX_ASSIGNEES) {
            throw coded(400, "TOO_MANY_PROPOSAL_ASSIGNEES", "제안서 담당자는 한 건에 " + MAX_ASSIGNEES + "명까지 지정할 수 있습니다.");
        }
        activate(bid, subject.getEmpNo(), kind, requester.getEmpNo(), now, r.getReqId());
        requireOne(reqs.closePending(r.getReqId(), "APPROVED", CAUSE_APPROVAL, now));
        log(bid, kind + "_ASSIGN", subject.getEmpNo(), actor, by, ui, CAUSE_APPROVAL, r.getReqId(), now);
        audit.record(bid, kind + "_ASSIGN", "OK", head.getStateCd(), CAUSE_APPROVAL, actor, ui);
        notifyAssigned(head, requester, subject, kind);
        return "담당 배정 반영";
    }

    /** 반려·취소로 요청이 끝났을 때(decide·cancel 이 요청 상태를 바꾼 뒤) — 요청 행을 닫고(열린 키 비움) 로그·감사를 남긴다. */
    @Transactional
    public void afterEnded(Long reqId, String statusCd, String cause, SysUser acter, Actor actor, BoardUiIds.Ui ui) {
        ProposalReq pr = reqId == null ? null : reqs.selectByReq(reqId);
        if (pr == null) {
            return;
        }
        String now = Times.nowIso();
        if (reqs.closePending(reqId, statusCd, cause, now) == 1) {
            String action = RK_VIEW.equals(pr.getKindCd()) ? ACT_VIEW_CLOSE : ACT_CLOSE;
            log(pr.getBidCaseId(), action, pr.getSubjectEmpNo(), actor, actorEmp(actor, acter.getEmpNo()), ui, cause, reqId, now);
            audit.record(pr.getBidCaseId(), action, "OK", stateOf(pr.getBidCaseId()), cause, actor, ui);
        }
    }

    /** 카드용 요약(사번 없음) — 종류·구간·대상 이름·상태. 요청 행이 없으면 null. */
    @Transactional(readOnly = true)
    public Map<String, Object> viewOf(Long reqId) {
        ProposalReq pr = reqId == null ? null : reqs.selectByReq(reqId);
        if (pr == null) {
            return null;
        }
        SysUser s = users.selectByEmpNo(pr.getSubjectEmpNo());
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("kind_cd", pr.getKindCd());
        m.put("section_cd", pr.getSectionCd());
        m.put("subject_name", s == null ? null : s.getName());
        m.put("status_cd", pr.getStatusCd());
        return m;
    }

    /** 시연 자동 승인으로 끝난 요청인가(카드의 auto_approved). */
    @Transactional(readOnly = true)
    public boolean autoApproved(Long reqId) {
        ProposalReq pr = reqId == null ? null : reqs.selectByReq(reqId);
        return pr != null && CAUSE_DEMO_SKIP.equals(pr.getCloseCauseCd());
    }

    // ── 해제(수동) ──────────────────────────────────────────────────────

    /**
     * DELETE — 개설 팀이나 <b>대상의 현재 팀장</b>(해제 시점에 다시 해석)이 뗀다. 순서(첫 DB 문장 = 건 잠금): 형식·건·활성 배정 없음·권한 없음은 모두 404(존재 은닉).
     * 해제하면 그 사람의 열람 허가는 거둬지고(REVOKED) 진행 중 열람 요청은 취소된다. 해제된 본인에게만 쪽지(자기 해제 제외).
     */
    @Transactional
    public Map<String, Object> release(SysUser me, String bid, String empNo, Actor actor, BoardUiIds.Ui ui) {
        if (!validBid(bid) || !MenuPerms.isEmpNo(empNo)) {
            throw ApiException.notFound("assignment not found");
        }
        if (prepMapper.selectStateForUpdate(bid) == null) {   // 첫 DB 문장
            throw ApiException.notFound("assignment not found");
        }
        BidPrep head = items.selectCaseHead(bid);
        String kind = items.selectActiveKind(bid, empNo);
        SysUser target = users.selectByEmpNo(empNo);
        if (head == null || kind == null || target == null) {
            throw ApiException.notFound("assignment not found");
        }
        boolean opening = access.openingTeam(me, head);
        if (!opening) {
            SysUser lead = access.targetLead(target);
            if (lead == null || !lead.getEmpNo().equals(me.getEmpNo()) || !ApproverRules.active(me)) {
                throw ApiException.notFound("assignment not found");
            }
        }
        String now = Times.nowIso();
        String by = actorEmp(actor, me.getEmpNo());
        if (items.release(bid, empNo, by, now) != 1) {
            throw ApiException.notFound("assignment not found");
        }
        String cause = opening ? CAUSE_MANUAL : CAUSE_TARGET_LEAD;
        log(bid, kind + "_RELEASE", empNo, actor, by, ui, cause, null, now);
        audit.record(bid, kind + "_RELEASE", "OK", head.getStateCd(), cause, actor, ui);
        cascadeOnRelease(bid, empNo, now, actor, by, ui);
        if (!empNo.equals(me.getEmpNo())) {
            String inst = head.getInstitutionName() == null ? "" : head.getInstitutionName();
            String body = ProposalAccess.KIND_DS.equals(kind)
                    ? "[" + inst + "] 건의 디자이너 담당 지정이 해제되었습니다. 이 건의 제안서 작성 진행은 더 이상 보이지 않습니다."
                    : "[" + inst + "] 건의 IT 담당 지정이 해제되었습니다. 이 건의 제안서 작성 진행은 더 이상 보이지 않습니다.";
            notes.create(empNo, PrepService.KIND_START_NOTICE, body, null, null, null, null, me.getName());
        }
        return assigneeMap(bid);
    }

    // ── 자동 해제·연쇄(잠금·퇴직·역할 변경·소속 변경) ─────────────────────

    /**
     * 그 사람의 활성 배정을 모두 풀고 그 사람이 대상·요청자·결재자인 진행 중 요청을 취소한다(원인: 호출자가 준 cause; 요청자·결재자 쪽은
     * REQUESTER_GONE·APPROVER_GONE). 부르는 쪽 트랜잭션에 참여한다. 건마다 번호 오름차순으로 잠근 뒤 처리한다. 반환 = 푼 배정 수.
     */
    @Transactional
    public int releaseAllFor(String empNo, String cause, Actor actor, BoardUiIds.Ui ui) {
        return sweep(empNo, cause, null, actor, ui);
    }

    /**
     * 역할이 바뀐 사용자 — 바뀐 역할이 배정 종류(IT/DS)에 맞지 않으면 배정을 풀고(ROLE_CHANGE), 그 사람이 결재자인 진행 중 요청은 모두 취소(APPROVER_GONE),
     * 요청자인 배정 요청은 영업팀·영업팀장이 아니게 되면 취소(REQUESTER_GONE). 역할이 그대로면 아무것도 하지 않는다.
     */
    @Transactional
    public void onRoleChange(String empNo, String oldRole, String newRole, Actor actor, BoardUiIds.Ui ui) {
        String o = oldRole == null ? "" : oldRole.trim();
        String n = newRole == null ? "" : newRole.trim();
        if (!o.equals(n)) {
            sweep(empNo, "ROLE_CHANGE", n, actor, ui);
        }
    }

    /** 소속이 바뀐 사용자 — IT 역할이 IT 가 아닌 단위로(또는 소속 없음으로) 옮기면 모두 푼다(ORG_CHANGE). */
    @Transactional
    public void onOrgChange(SysUser before, boolean newUnitIsIt, Actor actor, BoardUiIds.Ui ui) {
        if (before != null && OrgScope.isItRole(before) && !newUnitIsIt) {
            sweep(before.getEmpNo(), "ORG_CHANGE", null, actor, ui);
        }
    }

    /** newRole == null 이면 전부(잠금·퇴직·소속), 아니면 역할 변경 판정. */
    private int sweep(String empNo, String cause, String newRole, Actor actor, BoardUiIds.Ui ui) {
        if (!MenuPerms.isEmpNo(empNo)) {
            return 0;
        }
        Set<String> bids = new TreeSet<String>(items.selectActiveCasesOfAny(empNo));   // 정렬 = 잠금 순서(교착 방지)
        bids.addAll(reqs.selectPendingCasesOf(empNo));
        String now = Times.nowIso();
        String by = actorEmp(actor, empNo);
        int released = 0;
        for (String bid : bids) {
            prepMapper.selectStateForUpdate(bid);   // 건 잠금 — 건이 없어도(null) 계속한다
            String kind = items.selectActiveKind(bid, empNo);
            if (kind != null && (newRole == null || !ProposalAccess.roleFitsKind(newRole, kind))) {
                if (items.release(bid, empNo, by, now) == 1) {
                    log(bid, kind + "_RELEASE", empNo, actor, by, ui, cause, null, now);
                    audit.record(bid, kind + "_RELEASE", "OK", stateOf(bid), cause, actor, ui);
                    cascadeOnRelease(bid, empNo, now, actor, by, ui);
                    released++;
                }
            }
            for (ProposalReq pr : reqs.selectPendingInvolving(bid, empNo)) {   // 연쇄 뒤 다시 읽는다
                String c = null;
                boolean assign = !RK_VIEW.equals(pr.getKindCd());
                if (empNo.equals(pr.getSubjectEmpNo())
                        && (newRole == null ? true : assign && !ProposalAccess.roleFitsKind(newRole, RK_DS.equals(pr.getKindCd()) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT))) {
                    c = cause;
                } else if (assign && empNo.equals(pr.getRequesterEmpNo()) && (newRole == null || !isSalesRole(newRole))) {
                    c = CAUSE_REQUESTER_GONE;
                } else if (empNo.equals(pr.getApproverEmpNo())) {
                    c = CAUSE_APPROVER_GONE;
                }
                if (c != null) {
                    cancelPending(pr, c, now, actor, by, ui);
                }
            }
        }
        return released;
    }

    private static boolean isSalesRole(String role) {
        String r = role == null ? "" : role.trim();
        return BidAssignmentService.MEMBER_ROLE.equals(r) || BidAssignmentService.LEAD_ROLE.equals(r);
    }

    /** 배정이 풀린 사람의 열람 허가를 거두고(REVOKED) 진행 중 열람 요청을 취소한다(ASSIGN_GONE). */
    private void cascadeOnRelease(String bid, String emp, String now, Actor actor, String by, BoardUiIds.Ui ui) {
        for (ProposalReq pr : reqs.selectApprovedViews(bid, emp)) {
            if (reqs.revokeApproved(pr.getReqId(), CAUSE_ASSIGN_GONE, now) == 1) {
                log(bid, ACT_VIEW_REVOKE, emp, actor, by, ui, CAUSE_ASSIGN_GONE, pr.getReqId(), now);
                audit.record(bid, ACT_VIEW_REVOKE, "OK", stateOf(bid), CAUSE_ASSIGN_GONE, actor, ui);
            }
        }
        for (ProposalReq pr : reqs.selectPendingInvolving(bid, emp)) {
            if (RK_VIEW.equals(pr.getKindCd()) && emp.equals(pr.getSubjectEmpNo())) {
                cancelPending(pr, CAUSE_ASSIGN_GONE, now, actor, by, ui);
            }
        }
    }

    /** 진행 중 요청 하나를 시스템이 취소한다 — 요청 행 닫기 + 결재 요청·단계 CANCELLED/SKIPPED + 로그·감사. 이미 닫혔으면 아무것도 하지 않는다. */
    private void cancelPending(ProposalReq pr, String cause, String now, Actor actor, String by, BoardUiIds.Ui ui) {
        if (reqs.closePending(pr.getReqId(), "CANCELLED", cause, now) != 1) {
            return;
        }
        ApprovalRequest ar = approvalReqs.selectById(pr.getReqId());
        if (ar != null) {
            for (ApprovalStep s : approvalReqs.selectSteps(pr.getReqId())) {
                if ("PENDING".equals(s.getStatus())) {
                    approvalReqs.updateStep(s.getStepId(), "SKIPPED", null, 0, null, now);
                }
            }
            approvalReqs.updateRequest(pr.getReqId(), "CANCELLED", ar.getCurrentStep(), "자동 취소", now);
        }
        String action = RK_VIEW.equals(pr.getKindCd()) ? ACT_VIEW_CLOSE : ACT_CLOSE;
        log(pr.getBidCaseId(), action, pr.getSubjectEmpNo(), actor, by, ui, cause, pr.getReqId(), now);
        audit.record(pr.getBidCaseId(), action, "OK", stateOf(pr.getBidCaseId()), cause, actor, ui);
    }

    // ── 내부 ───────────────────────────────────────────────────────────

    /** 활성 행을 만든다 — 해제된 행이 있으면 다시 켜고(종류·요청 번호도 새로), 없으면 넣는다. 이미 활성이면 409 ASSIGNED_ALREADY. */
    private void activate(String bid, String emp, String kind, String assignedBy, String now, Long reqId) {
        if (items.reactivate(bid, emp, kind, assignedBy, now, reqId) == 0) {
            try {
                items.insertAssign(bid, emp, kind, assignedBy, now, reqId);
            } catch (DuplicateKeyException e) {
                throw coded(409, "ASSIGNED_ALREADY", "이미 이 건에 배정된 제안서 담당자입니다.");
            }
        }
    }

    private void notifyAssigned(BidPrep head, SysUser requester, SysUser target, String kind) {
        String inst = head.getInstitutionName() == null ? "" : head.getInstitutionName();
        String body = ProposalAccess.KIND_DS.equals(kind)
                ? "[디자이너 배정] " + requester.getName() + "님이 '" + inst + "' 건의 제안서 작성 담당 디자이너로 " + target.getName()
                        + "님을 지정했습니다. [시작 화면 › 결재·확인 대기]에서 확인하세요."
                : "[IT 배정] " + requester.getName() + "님이 '" + inst + "' 건의 제안서 작성 담당 IT로 " + target.getName()
                        + "님을 지정했습니다. [시작 화면 › 결재·확인 대기 › 제안서 작성 배정]에서 확인하세요.";
        notes.create(target.getEmpNo(), PrepService.KIND_START_NOTICE, body, null, null, null, null, requester.getName());
    }

    private Map<String, Object> assigneeMap(String bid) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (String e : items.selectActiveEmpsAll(bid)) {
            SysUser u = users.selectByEmpNo(e);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("emp_no", e);
            m.put("name", u == null ? null : u.getName());
            m.put("org_label", u == null ? null : u.getOrgLabel());
            m.put("kind_cd", items.selectActiveKind(bid, e));
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("assignees", rows);
        return out;
    }

    private String stateOf(String bid) {
        BidPrep p = prepMapper.selectPrep(bid);
        return p == null || p.getStateCd() == null ? "NONE" : p.getStateCd();
    }

    private void log(String bid, String action, String target, Actor actor, String by, BoardUiIds.Ui ui, String cause, Long reqId, String now) {
        items.insertLog(bid, action, target, by, actor != null && actor.isVerified() ? 1 : 0,
                ui.getScreen(), ui.getButton(), ui.isValid() ? 1 : 0, cause, reqId, now);
    }

    /** 행위자 사번 — 시스템 경로(사번 없음)는 fallback(대상 본인)으로 채워 NOT NULL 칸을 지킨다. */
    private static String actorEmp(Actor actor, String fallback) {
        return actor != null && actor.isKnown() ? actor.getEmpNo() : fallback;
    }

    private static boolean validBid(String bid) {
        return bid != null && bid.matches(BID_PATTERN);
    }

    /** 상태 전이 문장이 정확히 1행이 아니면 그 사이 다른 처리가 먼저 끝난 것 — 409 로 트랜잭션째 되돌린다. */
    private static void requireOne(int rows) {
        if (rows != 1) {
            throw new ApiException(409, "이미 처리된 요청입니다.");
        }
    }

    private static ApiException approverChanged() {
        return coded(409, "APPROVER_CHANGED", "결재자가 바뀌어 이 요청은 승인할 수 없습니다. 요청자가 취소하고 다시 요청해 주세요.");
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
