package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.dto.ProposalTeamIn;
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

import java.io.IOException;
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
 *   <li>건너뛰기(시연): BidTargetSettings 의 같은 스위치. 처리자(ACTED_BY) = 요청자, 의견 = 고정 문구, 감사 EMP_VERIFIED 기록, 쪽지는 실제 승인과 같다(12-11). 직접 반영(LEAD_SELF)에는 400.</li>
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
    static final String RK_TEAM_IT = "TEAM_IT", RK_TEAM_DS = "TEAM_DS";
    public static final String ACT_TEAM_REQUEST = "PT_REQUEST";
    public static final String DEPT_SALES = "SALES", DEPT_IT = "IT", DEPT_DS = "DS";

    static boolean isTeamKind(String rk) { return RK_TEAM_IT.equals(rk) || RK_TEAM_DS.equals(rk); }
    static String kindOfTeamReq(String rk) { return RK_TEAM_DS.equals(rk) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT; }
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
    private final ProposalTeamTaskSync taskSync;   // 12-08 — 담당이 바뀌면 TASKS 담당 칸을 맞춘다(쓰기 관문 403 방지)
    private final DesignerCallNotifier designerCall;   // 12-11 (10)-2 — 늦게 배정된 디자이너에게 이미 승인된 파트 알림
    private final ProposalFinals finals;               // NEXT 196 B ⓐ — 영업 최종본 결재 중에는 디자이너 배정을 막는다
    private static final ObjectMapper JSON = new ObjectMapper();

    public ProposalAssignService(ItAssignMapper items, ProposalReqMapper reqs, ApprovalRequestMapper approvalReqs, SysUserMapper users,
                                 PrepMapper prepMapper, OrgScope org, WatchGate watch, ProposalAccess access,
                                 BidAssignmentService assignments, BidTargetSettings settings, PrepAudit audit,
                                 NotificationCommandService notes, ProposalTeamTaskSync taskSync, DesignerCallNotifier designerCall,
                                 ProposalFinals finals) {
        this.finals = finals;
        this.designerCall = designerCall;
        this.taskSync = taskSync;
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
        Set<String> filledKinds = new TreeSet<String>();   // 담당이 있거나 배정이 결재 중인 부서 — vacant_kinds(안내용)만 계산한다. 12-11 사용자: 같은 부서 여러 명 허용 → 후보는 거르지 않는다
        for (String e : have) {
            String k = items.selectActiveKind(bid, e);
            if (k != null) {
                filledKinds.add(k);
            }
        }
        for (ProposalReq pr : reqs.selectPendingAssigns(bid)) {
            pendingSubjects.add(pr.getSubjectEmpNo());
            filledKinds.add(RK_DS.equals(pr.getKindCd()) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT);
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
                    m.put("org_label", u.getOrgLabel());          // 12-11 — 화면 검색·표기용(부서 + 팀). 소속 미지정이면 null
                    m.put("dept_cd", u.getOrgDeptCd());           // ORG_UNIT 부서 코드(TEAM 이면 상위 부서). kind_cd(IT/DS)와 다른 값 체계
                    m.put("dept_name", deptNameOf(u));
                    m.put("approver_name", lead == null ? null : lead.getName());
                    m.put("approver_resolved", lead != null);
                    cand.add(m);
                }
            }
        }
        out.put("candidates", cand);
        List<String> vacant = new ArrayList<String>();
        for (String k : new String[]{ProposalAccess.KIND_IT, ProposalAccess.KIND_DS}) {
            if (!filledKinds.contains(k)) {
                vacant.add(k);
            }
        }
        out.put("vacant_kinds", vacant);   // 담당도 결재 중 요청도 없는 부서(IT·DS) — 안내용. 12-11 부터 배정 가능 여부와 무관(키는 계약 유지)
        out.put("designer_block_cd", opening && open ? finals.designerAddBlock(bid, false) : null);   // NEXT 196 — SALES_FINAL_IN_REVIEW|null(화면이 디자이너 추가를 잠근다). 읽기 전용이라 잠그지 않는다
        out.put("can_request", opening && open);
        out.put("approval_skip_available", settings.isApprovalSkip());
        out.put("max_assignees", MAX_ASSIGNEES);
        return out;
    }

    /** 후보 표기용 부서 이름 — TEAM 이면 상위 부서 이름, DEPT 이면 자기 이름, 그 밖·미지정·폐기 부서는 null(dept_cd 와 같이 비는 경우를 맞춘다). */
    private static String deptNameOf(SysUser u) {
        if (u.getOrgDeptCd() == null) {
            return null;
        }
        return "TEAM".equals(u.getOrgLevel()) ? u.getOrgParentName() : "DEPT".equals(u.getOrgLevel()) ? u.getOrgUnitName() : null;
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
     * 입력 400(형식·NOT_PROPOSAL_MEMBER) → 이미 배정 409 ASSIGNED_ALREADY → 상한 400(활성 + 다른 사람의 결재 중 배정 요청) → 진행 중 요청 409 PROPOSAL_REQ_PENDING →
     * (12-11 사용자 — 같은 부서에 몇 명이든 막지 않는다. 12-08 DEPT_FILLED·DEPT_INITIAL_PENDING 폐지)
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
        String kind = ProposalAccess.KIND_DS.equals(ProposalAccess.kindOfRole(target)) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT;
        if (ProposalAccess.KIND_DS.equals(kind)) {   // NEXT 196 B ⓐ — 영업 최종본 결재 중이면 디자이너 배정을 막는다(건 잠금 뒤 영업 작업 행 잠금 읽기)
            String block = finals.designerAddBlock(bid, true);
            if (block != null) {
                throw ProposalFinals.refused(block);
            }
        }
        int pendingOthers = 0;   // 12-11 — 부서 제한이 풀려 결재 중 요청이 여럿 쌓일 수 있다. 승인 때 상한에 걸리지 않게 요청 때 함께 센다(같은 사람은 아래 열린 키가 답한다)
        for (ProposalReq pr : reqs.selectPendingAssigns(bid)) {
            if (!emp.equals(pr.getSubjectEmpNo())) {
                pendingOthers++;
            }
        }
        if (have.size() + pendingOthers >= MAX_ASSIGNEES) {
            throw coded(400, "TOO_MANY_PROPOSAL_ASSIGNEES", "제안서 담당자는 한 건에 " + MAX_ASSIGNEES + "명까지 지정할 수 있습니다(결재 중인 요청 포함).");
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
        String rk = ProposalAccess.KIND_DS.equals(kind) ? RK_DS : RK_IT;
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

    /** 관심 건이면 내부자 409 WATCH_GOAL_REQUIRED·그 밖 404, 없는 건 404, 목표 건이면 머리(기관명 포함). */
    private BidPrep goalHeadOrHide(SysUser me, String bid) {
        BidPrep any = prepMapper.selectPrep(bid);
        if (any == null) {
            throw ApiException.notFound("bid case not found");
        }
        if (!WatchGate.isGoal(any)) {
            watch.requireGoal(me.getEmpNo(), any);   // 179 — 안쪽 사람이면 409 WATCH_GOAL_REQUIRED(+goal_request), 바깥 사람은 requireGoal 이 404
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
        activate(plan.bid, plan.subject.getEmpNo(), kind, me.getEmpNo(), now, null, by, actor);
        log(plan.bid, kind + "_ASSIGN", plan.subject.getEmpNo(), actor, by, ui, CAUSE_LEAD_SELF, null, now);
        audit.record(plan.bid, kind + "_ASSIGN", "OK", plan.state, CAUSE_LEAD_SELF, actor, ui);
        notifyAssigned(plan.head, me, plan.subject, kind);
    }

    /**
     * 시연 자동 승인 — 요청 직후 같은 트랜잭션(결재 단계는 호출 쪽이 APPROVED·ACTED_BY=결재자로 처리). 원인 DEMO_SKIP.
     * 사용자 12-11 — 쪽지는 실제 승인(applyConsent)과 같다: 배정이면 대상에게 배정 쪽지(보낸 사람 = 요청자). 결재결과는 호출 쪽.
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
            activate(plan.bid, plan.subject.getEmpNo(), kind, me.getEmpNo(), now, reqId, by, actor);
            requireOne(reqs.closePending(reqId, "APPROVED", CAUSE_DEMO_SKIP, now));
            log(plan.bid, kind + "_ASSIGN", plan.subject.getEmpNo(), actor, by, ui, CAUSE_DEMO_SKIP, reqId, now);
            audit.record(plan.bid, kind + "_ASSIGN", "OK", plan.state, CAUSE_DEMO_SKIP, actor, ui);
            notifyAssigned(plan.head, me, plan.subject, kind);   // 12-11 — applyConsent 와 같다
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
        if (ProposalAccess.KIND_DS.equals(kind)) {   // NEXT 196 B ⓐ — 승인 시점에 다시 본다. 막히면 409 로 승인째 되돌아가므로 결재자는 반려한다
            String block = finals.designerAddBlock(bid, true);
            if (block != null) {
                throw ProposalFinals.refused(block);
            }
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
        if (have.size() >= MAX_ASSIGNEES) {   // 12-11 — 부서 막기(DEPT_FILLED) 폐지. 같은 사람·상한만 다시 본다(건 잠금 아래)
            throw coded(400, "TOO_MANY_PROPOSAL_ASSIGNEES", "제안서 담당자는 한 건에 " + MAX_ASSIGNEES + "명까지 지정할 수 있습니다.");
        }
        activate(bid, subject.getEmpNo(), kind, requester.getEmpNo(), now, r.getReqId(), by, actor);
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

    // ── 제안팀 담당 변경(12-08) ──────────────────────────────────────────

    /** 검증을 마친 전산·디자이너 변경 한 건. initial = 그 부서 담당이 없어 기존 배정 요청(PROPOSAL_ASSIGN)으로 넘길 것. */
    public static final class TeamPlan {
        private final String bid;
        private final BidPrep head;
        private final String state;
        private final String kind;
        private final List<String> add;
        private final List<String> remove;
        private final SysUser approver;
        private final boolean direct;
        private final boolean initial;
        private final String reason;
        private final String openKey;

        TeamPlan(String bid, BidPrep head, String state, String kind, List<String> add, List<String> remove, SysUser approver,
                 boolean direct, boolean initial, String reason, String openKey) {
            this.bid = bid;
            this.head = head;
            this.state = state;
            this.kind = kind;
            this.add = add;
            this.remove = remove;
            this.approver = approver;
            this.direct = direct;
            this.initial = initial;
            this.reason = reason;
            this.openKey = openKey;
        }

        public String getBidCaseId() { return bid; }
        public SysUser getApprover() { return approver; }
        public boolean isDirect() { return direct; }
        public boolean isInitial() { return initial; }
        public List<String> getAdd() { return add; }
        public List<String> getRemove() { return remove; }
        String reqKind() { return ProposalAccess.KIND_DS.equals(kind) ? RK_TEAM_DS : RK_TEAM_IT; }

        /** 제목 — 기관명 + 부서만(사번·사유 없음). */
        public String getTitle() {
            String inst = head.getInstitutionName() == null ? "" : head.getInstitutionName();
            return "[제안팀 담당 변경] " + inst + " · " + (ProposalAccess.KIND_DS.equals(kind) ? "디자이너" : "개발부서");
        }

        /** 결재 payload — 반영에 필요한 사번 목록(ASSIGNEE_CHANGE 와 같은 관례)·사유. */
        public Map<String, Object> getPayload() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("bid_case_id", bid);
            m.put("dept_cd", ProposalAccess.KIND_DS.equals(kind) ? DEPT_DS : DEPT_IT);
            m.put("add_emp_nos", add);
            m.put("remove_emp_nos", remove);
            if (reason != null) {
                m.put("reason", reason);
            }
            return m;
        }
    }

    /**
     * 변경 검증 — lockCase 뒤에 부른다. 순서: 건 없음·관심(내부자 409 / 그 밖 404)·볼 수 없음 404 → 부서 400 → 상태 409 → 조직 깨짐 409 → 입력 400 →
     * (그 부서 담당 0명) 처음 배정: 개설 팀 아님 403 INITIAL_BY_OPENING_TEAM · 한 명 아님 400 INITIAL_ONE →
     * (1명 이상) checkTeam(403 SAME_DEPT_ONLY · 400 · 409) → 진행 중 409 TEAM_CHANGE_PENDING → 직접 반영에 skip 400 → 사유(결재면 필수) 400·422.
     */
    @Transactional
    public TeamPlan planTeamChange(SysUser me, String bid, String state, ProposalTeamIn in, boolean skip) {
        BidPrep head = goalHeadOrHide(me, bid);
        if (!access.canSeeTeam(me, head)) {
            throw ApiException.notFound("bid case not found");
        }
        String dept = in == null || in.getDeptCd() == null ? "" : in.getDeptCd().trim();
        String kind = DEPT_IT.equals(dept) ? ProposalAccess.KIND_IT : DEPT_DS.equals(dept) ? ProposalAccess.KIND_DS : null;
        if (kind == null) {
            throw coded(400, "BAD_DEPT", "부서는 SALES·IT·DS 중 하나여야 합니다.");
        }
        requireOpenState(state);
        OrgScope.Mode mode = org.mode();
        if (mode == OrgScope.Mode.BROKEN) {
            throw coded(409, "ORG_BROKEN", "조직 설정이 올바르지 않아 지금은 담당을 바꿀 수 없습니다. 시스템 관리자에게 알려 주세요.");
        }
        List<String> add = empList(in.getAddEmpNos());
        List<String> remove = empList(in.getRemoveEmpNos());
        if (add.isEmpty() && remove.isEmpty()) {
            throw coded(400, "NO_CHANGE", "넣거나 뺄 사람을 한 명 이상 지정하세요.");
        }
        for (String e : add) {
            if (remove.contains(e)) {
                throw coded(400, "BOTH_ADD_REMOVE", "같은 사람을 넣기와 빼기에 함께 지정할 수 없습니다.");
            }
        }
        List<String> all = items.selectActiveEmpsAll(bid);
        List<String> members = membersOfKind(bid, all, kind);
        if (ProposalAccess.KIND_DS.equals(kind) && !add.isEmpty()) {   // NEXT 196 B ⓐ — 처음 배정(initial)·변경 두 길 모두 덮는다
            String block = finals.designerAddBlock(bid, true);
            if (block != null) {
                throw ProposalFinals.refused(block);
            }
        }
        if (members.isEmpty()) {
            if (!access.openingTeam(me, head)) {
                throw coded(403, "INITIAL_BY_OPENING_TEAM", "처음 배정은 이 건의 담당 영업이나 그 팀 영업팀장이 요청합니다.");
            }
            if (!remove.isEmpty() || add.size() != 1) {
                throw coded(400, "INITIAL_ONE", "처음 배정은 한 사람씩 요청합니다.");
            }
            return new TeamPlan(bid, head, state, kind, add, remove, null, false, true, null, null);
        }
        SysUser approver = checkTeam(me, bid, kind, members, all, add, remove, mode != OrgScope.Mode.OFF);
        String openKey = bid + "|T|" + kind;
        if (reqs.countOpenKey(openKey) > 0) {
            throw coded(409, "TEAM_CHANGE_PENDING", "이 부서의 담당 변경 요청이 이미 결재 중입니다.");
        }
        boolean direct = approver.getEmpNo().equals(me.getEmpNo());
        if (skip && direct) {
            throw coded(400, "APPROVAL_SKIP_NOT_NEEDED", "결재 없이 바로 반영되는 요청입니다. 체크를 풀고 다시 보내 주세요.");
        }
        String reason = BoardMaterialService.checkedText(in.getReason(), REASON_MAX, "사유", !direct);
        return new TeamPlan(bid, head, state, kind, add, remove, approver, direct, false, reason, openKey);
    }

    /**
     * 같은 부서 변경 검사 — 요청 때·승인 때 같은 함수. 반환 = 결재자(요청자 본인이면 직접 반영).
     * 부서 팀장 L = ProposalAccess.teamUnitLead. 넣고 빼는 사람(L 본인 제외)은 모두 targetLead == L 이어야 한다(빠지는 비활성 사용자는 예외).
     * L 본인이 대상이면 결재자 = targetLead(L)(그 위).
     */
    private SysUser checkTeam(SysUser requester, String bid, String kind, List<String> members, List<String> all,
                              List<String> add, List<String> remove, boolean orgOn) {
        boolean isMember = members.contains(requester.getEmpNo()) && kind.equals(ProposalAccess.kindOfRole(requester));
        SysUser lead = access.teamUnitLead(requester, kind, members);
        if (lead == null) {
            if (isMember) {
                throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
            }
            throw coded(403, "SAME_DEPT_ONLY", "담당 변경은 같은 부서의 이 건 담당자나 그 팀장만 요청할 수 있습니다.");
        }
        for (String e : remove) {
            if (!members.contains(e)) {
                throw coded(400, "NOT_MEMBER", "이 부서의 지금 담당이 아닌 사람은 뺄 수 없습니다.");
            }
        }
        for (String e : add) {
            if (all.contains(e)) {
                throw coded(409, "ASSIGNED_ALREADY", "이미 이 건에 배정된 제안서 담당자입니다.");
            }
            SysUser u = users.selectByEmpNo(e);
            if (!ProposalAccess.proposalMember(u, orgOn) || !kind.equals(ProposalAccess.kindOfRole(u))) {
                throw coded(400, "NOT_PROPOSAL_MEMBER", "이 부서 담당으로 넣을 수 없는 사람입니다(사용 중인 같은 부서 직원만).");
            }
            if (reqs.countOpenKey(bid + "|A|" + e) > 0) {
                throw pendingConflict(false);
            }
        }
        boolean leadInvolved = false;
        List<String> subjects = new ArrayList<String>(add);
        subjects.addAll(remove);
        for (String s : subjects) {
            if (s.equals(lead.getEmpNo())) {
                leadInvolved = true;
                continue;
            }
            SysUser u = users.selectByEmpNo(s);
            if (remove.contains(s) && (u == null || !ApproverRules.active(u))) {
                continue;   // 빠지는 비활성 사용자는 팀 검사 없이
            }
            SysUser l = u == null ? null : access.targetLead(u);
            if (l == null || !l.getEmpNo().equals(lead.getEmpNo())) {
                throw coded(400, "OTHER_UNIT", "다른 팀 사람은 넣거나 뺄 수 없습니다 — 그 사람의 팀장에게 요청해 주세요.");
            }
        }
        if (members.size() - remove.size() + add.size() < 1) {
            throw coded(400, "NO_ASSIGNEE_LEFT", "변경 뒤 이 부서 담당이 한 명 이상 남아야 합니다. 모두 빼려면 [해제]를 쓰세요.");
        }
        if (all.size() - remove.size() + add.size() > MAX_ASSIGNEES) {
            throw coded(400, "TOO_MANY_PROPOSAL_ASSIGNEES", "제안서 담당자는 한 건에 " + MAX_ASSIGNEES + "명까지 지정할 수 있습니다.");
        }
        SysUser approver = leadInvolved ? access.targetLead(lead) : lead;
        if (approver == null) {
            throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        return approver;
    }

    /** 결재 요청 행을 만든 직후 — 요청 상태 행(SUBJECT = 요청자, 열린 키 bid|T|종류 선점) + 로그·감사. */
    @Transactional
    public void claimTeam(TeamPlan plan, Long reqId, SysUser me, Actor actor, BoardUiIds.Ui ui, String now) {
        try {
            reqs.insert(reqId, plan.bid, plan.reqKind(), null, me.getEmpNo(), me.getEmpNo(), plan.approver.getEmpNo(), plan.openKey, now);
        } catch (DuplicateKeyException e) {
            throw coded(409, "TEAM_CHANGE_PENDING", "이 부서의 담당 변경 요청이 이미 결재 중입니다.");
        }
        log(plan.bid, ACT_TEAM_REQUEST, me.getEmpNo(), actor, actorEmp(actor, me.getEmpNo()), ui, CAUSE_MANUAL, reqId, now);
        audit.record(plan.bid, ACT_TEAM_REQUEST, "OK", plan.state, null, actor, ui);
    }

    /** 요청자 = 부서 팀장 — 결재 행 없이 반영(원인 LEAD_SELF, 쪽지 보냄). */
    @Transactional
    public void applyTeamDirect(TeamPlan plan, SysUser me, Actor actor, BoardUiIds.Ui ui) {
        applyTeam(plan.bid, plan.head, plan.kind, plan.add, plan.remove, me.getEmpNo(), actor, actorEmp(actor, me.getEmpNo()), ui,
                CAUSE_LEAD_SELF, null, me, true);
    }

    /** 시연 자동 승인 — 행위자 = 그 부서 팀장(결재자, EMP_VERIFIED=0), 원인 DEMO_SKIP. 누른 사람은 요청 로그(claimTeam)·접근 이력에 남는다.
     *  사용자 12-11 — 쪽지는 실제 승인과 같다(보낸 사람 = 요청자, 처리한 결재자 본인만 제외). */
    @Transactional
    public String applyTeamAuto(TeamPlan plan, Long reqId, SysUser me, BoardUiIds.Ui ui) {
        Actor actor = Actor.claimed(plan.approver.getEmpNo());
        if (!actor.isKnown()) {
            throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        applyTeam(plan.bid, plan.head, plan.kind, plan.add, plan.remove, me.getEmpNo(), actor, actor.getEmpNo(), ui,
                CAUSE_DEMO_SKIP, reqId, me, true);
        requireOne(reqs.closePending(reqId, "APPROVED", CAUSE_DEMO_SKIP, Times.nowIso()));
        return "제안팀 변경 반영(시연 자동 승인)";
    }

    /** 최종 승인 반영 — decide 가 건을 먼저 잠근 뒤. 상태·결재자·요청자·구성을 checkTeam 으로 다시 확인(어긋나면 409 — 승인째 롤백). */
    @Transactional
    public String applyTeamConsent(ApprovalRequest r, SysUser decider, Actor actor, BoardUiIds.Ui ui) {
        ProposalReq pr = reqs.selectByReq(r.getReqId());
        if (pr == null || !"PENDING".equals(pr.getStatusCd()) || !isTeamKind(pr.getKindCd())) {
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
        if (!decider.getEmpNo().equals(pr.getApproverEmpNo())) {
            throw approverChanged();
        }
        SysUser requester = users.selectByEmpNo(pr.getRequesterEmpNo());
        if (requester == null || !ApproverRules.active(requester)) {
            throw coded(409, "REQUESTER_CHANGED", "요청한 사람이 더는 이 부서 담당·팀장이 아닙니다. 반려해 주세요.");
        }
        JsonNode p = readJson(r.getPayload());
        List<String> add = textList(p.path("add_emp_nos"));
        List<String> remove = textList(p.path("remove_emp_nos"));
        String kind = kindOfTeamReq(pr.getKindCd());
        if (ProposalAccess.KIND_DS.equals(kind) && !add.isEmpty()) {   // NEXT 196 B ⓐ — 승인 시점에 다시 본다
            String block = finals.designerAddBlock(bid, true);
            if (block != null) {
                throw ProposalFinals.refused(block);
            }
        }
        List<String> all = items.selectActiveEmpsAll(bid);
        List<String> members = membersOfKind(bid, all, kind);
        SysUser approver;
        try {
            approver = checkTeam(requester, bid, kind, members, all, add, remove, mode != OrgScope.Mode.OFF);
        } catch (ApiException e) {
            throw coded(409, "TEAM_CHANGED", "요청 뒤 담당·팀 구성이 바뀌어 반영할 수 없습니다. 반려하고 다시 요청해 주세요.");
        }
        if (!approver.getEmpNo().equals(decider.getEmpNo())) {
            throw approverChanged();
        }
        applyTeam(bid, head, kind, add, remove, requester.getEmpNo(), actor, actorEmp(actor, decider.getEmpNo()), ui,
                CAUSE_APPROVAL, r.getReqId(), requester, true);
        requireOne(reqs.closePending(r.getReqId(), "APPROVED", CAUSE_APPROVAL, Times.nowIso()));
        return "제안팀 변경 반영: 추가 " + add.size() + "명, 해제 " + remove.size() + "명";
    }

    /** 해제 먼저 → 추가 → TASKS 담당 칸 맞추기. 한 트랜잭션(부르는 쪽). */
    private void applyTeam(String bid, BidPrep head, String kind, List<String> add, List<String> remove, String assignedBy,
                           Actor actor, String by, BoardUiIds.Ui ui, String cause, Long reqId, SysUser notifier, boolean notify) {
        String now = Times.nowIso();
        String inst = head.getInstitutionName() == null ? "" : head.getInstitutionName();
        for (String e : remove) {
            if (items.release(bid, e, by, now) != 1) {
                throw coded(409, "TEAM_CHANGED", "요청 뒤 담당·팀 구성이 바뀌어 반영할 수 없습니다. 반려하고 다시 요청해 주세요.");
            }
            log(bid, kind + "_RELEASE", e, actor, by, ui, cause, reqId, now);
            audit.record(bid, kind + "_RELEASE", "OK", head.getStateCd(), cause, actor, ui);
            cascadeOnRelease(bid, e, now, actor, by, ui);
            if (notify && !e.equals(by)) {   // 사용자 12-08 — 처리한 본인만 뺀다(승인 반영이면 요청자가 스스로 빠져도 받는다)
                notes.create(e, PrepService.KIND_START_NOTICE, "[" + inst + "] 건의 " + (ProposalAccess.KIND_DS.equals(kind) ? "디자이너" : "IT")
                        + " 담당에서 빠졌습니다. 이 건의 제안서 작성 진행은 더 이상 보이지 않습니다.", null, null, null, null, notifier.getName());
            }
        }
        for (String e : add) {
            activate(bid, e, kind, assignedBy, now, reqId, by, actor);
            log(bid, kind + "_ASSIGN", e, actor, by, ui, cause, reqId, now);
            audit.record(bid, kind + "_ASSIGN", "OK", head.getStateCd(), cause, actor, ui);
            if (notify && !e.equals(by)) {
                SysUser t = users.selectByEmpNo(e);
                if (t != null) {
                    notifyAssigned(head, notifier, t, kind);
                }
            }
        }
        taskSync.onTeamChanged(bid, ProposalTeamTaskSync.taskTeamOfKind(kind), remove, add, actor, ui);
    }

    private List<String> membersOfKind(String bid, List<String> all, String kind) {
        List<String> out = new ArrayList<String>();
        for (String e : all) {
            if (kind.equals(items.selectActiveKind(bid, e))) {
                out.add(e);
            }
        }
        return out;
    }

    /** 사번 목록 정규화 — 형식 400, 중복 제거, 10명 상한 400. */
    private static List<String> empList(List<String> in) {
        List<String> out = new ArrayList<String>();
        if (in == null) {
            return out;
        }
        for (String raw : in) {
            String e = raw == null ? null : raw.trim();
            if (!MenuPerms.isEmpNo(e)) {
                throw new ApiException(400, "사번(숫자 7자리) 형식이 아닙니다.");
            }
            if (!out.contains(e)) {
                out.add(e);
            }
        }
        if (out.size() > MAX_ASSIGNEES) {
            throw coded(400, "TOO_MANY_PROPOSAL_ASSIGNEES", "한 번에 " + MAX_ASSIGNEES + "명까지 지정할 수 있습니다.");
        }
        return out;
    }

    private static JsonNode readJson(String payload) {
        try {
            return JSON.readTree(payload == null ? "{}" : payload);
        } catch (IOException e) {
            throw new ApiException(409, "이미 처리된 요청입니다.");
        }
    }

    private static List<String> textList(JsonNode n) {
        List<String> out = new ArrayList<String>();
        for (JsonNode x : n) {
            out.add(x.asText());
        }
        return out;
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
        taskSync.onTeamChanged(bid, ProposalTeamTaskSync.taskTeamOfKind(kind), Collections.singletonList(empNo),
                Collections.<String>emptyList(), actor, ui);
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
                    taskSync.onTeamChanged(bid, ProposalTeamTaskSync.taskTeamOfKind(kind), Collections.singletonList(empNo),
                            Collections.<String>emptyList(), actor, ui);
                    released++;
                }
            }
            for (ProposalReq pr : reqs.selectPendingInvolving(bid, empNo)) {   // 연쇄 뒤 다시 읽는다
                String c = null;
                if (isTeamKind(pr.getKindCd())) {   // 12-08 제안팀 변경 — 요청자(= SUBJECT)가 떠나거나 자격 역할이 아니게 되면 취소. 대상(payload)은 승인 때 다시 본다
                    String tk = kindOfTeamReq(pr.getKindCd());
                    boolean stays = newRole != null && (ProposalAccess.roleFitsKind(newRole, tk)
                            || (ProposalAccess.KIND_DS.equals(tk) && BidAssignmentService.LEAD_ROLE.equals(newRole.trim())));
                    if (empNo.equals(pr.getRequesterEmpNo()) && !stays) {
                        c = CAUSE_REQUESTER_GONE;
                    } else if (empNo.equals(pr.getApproverEmpNo())) {
                        c = CAUSE_APPROVER_GONE;
                    }
                } else {
                    boolean assign = !RK_VIEW.equals(pr.getKindCd());
                    if (empNo.equals(pr.getSubjectEmpNo())
                            && (newRole == null ? true : assign && !ProposalAccess.roleFitsKind(newRole, RK_DS.equals(pr.getKindCd()) ? ProposalAccess.KIND_DS : ProposalAccess.KIND_IT))) {
                        c = cause;
                    } else if (assign && empNo.equals(pr.getRequesterEmpNo()) && (newRole == null || !isSalesRole(newRole))) {
                        c = CAUSE_REQUESTER_GONE;
                    } else if (empNo.equals(pr.getApproverEmpNo())) {
                        c = CAUSE_APPROVER_GONE;
                    }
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
    private void activate(String bid, String emp, String kind, String assignedBy, String now, Long reqId, String by, Actor actor) {
        if (items.reactivate(bid, emp, kind, assignedBy, now, reqId) == 0) {
            try {
                items.insertAssign(bid, emp, kind, assignedBy, now, reqId);
            } catch (DuplicateKeyException e) {
                throw coded(409, "ASSIGNED_ALREADY", "이미 이 건에 배정된 제안서 담당자입니다.");
            }
        }
        // 178 — 작업함 작업 생성 = 배정 반영(승인·시연 건너뛰기·팀장 직접·제안팀 변경이 모두 여기를 지난다). 같은 트랜잭션: 실패하면 승인째 롤백.
        // 이력 행위자 = 각 경로가 이미 정한 by(결재 경로는 결재자, 시연 건너뛰기는 결재자·verified=0)
        taskSync.ensureProposalTasks(bid, kind, reqId, by, actor != null && actor.isVerified() ? 1 : 0, now);
        if (ProposalAccess.KIND_DS.equals(kind)) {
            designerCall.onDesignerAssigned(bid, emp);   // 12-11 (10)-2 — 배정 전에 이미 승인된 파트가 있으면 그 디자이너에게 한 번 알린다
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
