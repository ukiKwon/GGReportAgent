package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.ApprovalStep;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BoardMaterial;
import com.kbstar.kgi.ggreport.web.domain.PermChange;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ApprovalIn;
import com.kbstar.kgi.ggreport.web.dto.BoardMaterialIn;
import com.kbstar.kgi.ggreport.web.dto.MenuDefinition;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.dto.ProposalReqIn;
import com.kbstar.kgi.ggreport.web.dto.ProposalTeamIn;
import com.kbstar.kgi.ggreport.web.dto.SysAdminIn;
import com.kbstar.kgi.ggreport.web.dto.TargetChangeIn;
import com.kbstar.kgi.ggreport.web.mapper.ApprovalRequestMapper;
import com.kbstar.kgi.ggreport.web.mapper.PermChangeLogMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApprovalTypes;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.MenuPerms;
import com.kbstar.kgi.ggreport.web.support.Menus;
import com.kbstar.kgi.ggreport.web.support.Pii;
import com.kbstar.kgi.ggreport.web.support.Ranks;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 결재 요청 — 상신·결재·반려·취소. 지금 상신할 수 있는 유형은 <b>권한 신청</b>({@link ApprovalTypes#PERM_REQUEST}).
 *
 * <p>결재선은 상신 때 <b>스냅샷</b>으로 고정한다(상위 결재자가 나중에 바뀌어도 진행 중인 건은 안 바뀐다).
 * 단계 처리 자격: 지정된 결재자 본인, 또는 그 결재자의 <b>유효한 대결자</b>. 결재자 본인은
 * {@link Ranks#mayApprove}(상신자보다 직급이 엄격히 높아야 함 — 같은 직급 불가), 대결자는
 * {@link Ranks#mayDecide}(상신자보다 낮지만 않으면 됨 — 같은 직급 가능)를 통과해야 하고, 본인 요청은
 * 결재할 수 없다. 관리자 확인(ADMIN) 단계는 이 규칙과 무관하다. 반려는 의견이 필수다. 마지막 단계가 승인되면 유형별 후처리를 같은 트랜잭션에서 실행한다 —
 * 후처리가 실패하면 승인도 되돌아간다(승인됐는데 반영이 안 된 상태를 남기지 않는다).
 *
 * <p>⚠️ 호출자는 {@link CallerService} 가 확인한다. 사번은 앞단 인증이 없으면 자기신고다.
 */
@Service
public class ApprovalRequestService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalRequestService.class);

    private final ApprovalRequestMapper requests;
    private final SysUserMapper users;
    private final CallerService callers;
    private final PermissionService permissions;
    private final ApprovalDeputyService deputies;
    private final PermChangeLogMapper changeLog;
    private final NotificationCommandService notes;
    private final BidAssignmentService assignments;
    private final BoardMaterialService materials;
    private final PrepService prep;
    private final PrepAudit prepAudit;
    private final TargetChangeService targetChanges;
    private final OrgScope org;   // 조직 개편 U2 — 결재선 끝(Q5)·부장 범위(headCovers)
    private final WatchGate watch;   // 140 C2 D3 — 관심 기관 건은 결재를 올리지 않는다(409 WATCH_APPROVAL_BLOCKED)
    private final ProposalAssignService proposals;   // 092 — 제안서 담당자 배정·구간 열람 요청(동의형 CONSENT 유형)
    private final PrepSubmitService submits;   // 12-07 — 제안서 [제출] 영업팀장 확인(PREP_LEAD_CHECK)

    /** 쪽지 종류 — 결재자에게 가는 알림 / 상신자에게 가는 결과. 쪽지함이 둘 다 결재함으로 이어 준다. */
    public static final String KIND_ALERT = "결재알림";
    public static final String KIND_RESULT = "결재결과";
    public static final String LINK_INBOX = "approvals:inbox";
    public static final String LINK_MINE = "approvals:mine";

    public ApprovalRequestService(ApprovalRequestMapper requests, SysUserMapper users, CallerService callers,
                                  PermissionService permissions, ApprovalDeputyService deputies,
                                  PermChangeLogMapper changeLog, NotificationCommandService notes,
                                  BidAssignmentService assignments, BoardMaterialService materials,
                                  PrepService prep, PrepAudit prepAudit, TargetChangeService targetChanges,
                                  OrgScope org, WatchGate watch, ProposalAssignService proposals, PrepSubmitService submits) {
        this.submits = submits;
        this.proposals = proposals;
        this.watch = watch;
        this.org = org;
        this.targetChanges = targetChanges;
        this.prep = prep;
        this.prepAudit = prepAudit;
        this.requests = requests;
        this.users = users;
        this.callers = callers;
        this.permissions = permissions;
        this.deputies = deputies;
        this.changeLog = changeLog;
        this.notes = notes;
        this.assignments = assignments;
        this.materials = materials;
    }

    public List<Map<String, Object>> types() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ApprovalTypes.Type t : ApprovalTypes.ALL) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", t.getKey());
            m.put("label", t.getLabel());
            m.put("submittable", t.isSubmittable());
            m.put("line", t.getLine());
            out.add(m);
        }
        return out;
    }

    // ── 상신 ───────────────────────────────────────────────────────────

    /**
     * 담당자 변경 신청(019 S2-b). 검증·결재자 계산은 {@link BidAssignmentService#planChange}가 하고(결재선은 서버가 정한다 —
     * 본문의 결재자·상신자는 받지 않는다), 여기서는 요청·결재선 행을 만들고 입찰 건에 진행 중 신청을 선점한다.
     * 선점 실패(409)는 이 트랜잭션이 롤백해 요청 행도 남지 않는다.
     */
    @Transactional
    public Map<String, Object> submitAssigneeChange(ApprovalIn.AssigneeChange in, Actor actor) {
        SysUser me = callers.require(actor);
        AssigneeDraft d = assigneeChangeDraft(in, me, false);
        notifyStep(d.r, d.s, me);
        return view(requests.selectById(d.r.getReqId()), me);
    }

    /** 담당자 변경 요청 행 묶음(쪽지 전). */
    private static final class AssigneeDraft {
        final ApprovalRequest r;
        final ApprovalStep s;
        final BidAssignmentService.ChangePlan plan;

        AssigneeDraft(ApprovalRequest r, ApprovalStep s, BidAssignmentService.ChangePlan plan) {
            this.r = r;
            this.s = s;
            this.plan = plan;
        }
    }

    /** 기존 submitAssigneeChange 몸통 — 검증·결재선은 planChange, 요청·결재선 행 생성, 선점. auto 면 제목 머리에 시연 자동 승인 표시. */
    private AssigneeDraft assigneeChangeDraft(ApprovalIn.AssigneeChange in, SysUser me, boolean auto) {
        String reason = in.getReason() == null ? "" : in.getReason().trim();
        if (reason.isEmpty() || reason.length() > 200) {
            throw new ApiException(400, "변경 사유를 1~200자로 입력하세요.");
        }
        if (!Pii.scan(reason).isEmpty()) {
            throw new ApiException(422, "사유에 개인정보로 보이는 값이 있습니다. 지우고 다시 입력하세요.");   // 검출값은 싣지 않는다
        }
        String bid = in.getBidCaseId() == null ? "" : in.getBidCaseId().trim();
        if (bid.isEmpty() || bid.length() > 64) {
            throw new ApiException(400, "입찰 건을 지정하세요.");
        }
        submits.lockCase(bid);   // NEXT 172 — 요청 행·배정 머리보다 건 먼저(이미 잠근 호출자는 재진입). 형식 밖이면 null — planChange 가 400·404
        BidAssignmentService.ChangePlan plan =
                assignments.planChange(bid, in.getAddEmpNos(), in.getRemoveEmpNos(), me);
        watch.requireNoWatchApproval(plan.getBidCaseId());   // 140 C2 D3 — 요청 행을 만들기 전
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bid_case_id", plan.getBidCaseId());
        payload.put("group_ver", plan.getGroupVer());
        payload.put("add_emp_nos", plan.getAdd());
        payload.put("remove_emp_nos", plan.getRemove());
        payload.put("reason", reason);
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.ASSIGNEE_CHANGE);
        r.setRequesterEmpNo(me.getEmpNo());
        String title = assignments.changeTitle(plan.getBidCaseId());
        r.setTitle(auto ? TargetChangeService.AUTO_TITLE_PREFIX + title : title);
        r.setPayload(write(payload));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.getApprover().getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        assignments.claimPending(plan, r.getReqId());
        return new AssigneeDraft(r, s, plan);
    }

    /**
     * 이사회 자료 제출(020). 검증·결재자 계산은 materials.planSubmit 이 하고(결재선은 서버가 정한다 — 본문의 결재자·상신자는 받지 않는다),
     * 여기서는 요청·결재선 행을 만들고 자료를 SUBMITTED 로 선점한다. 선점 실패(409)는 이 트랜잭션이 롤백해 요청 행도 남지 않는다.
     */
    @Transactional
    public Map<String, Object> submitBoardMaterial(String materialId, Integer snapNo, Actor actor) {
        SysUser me = callers.require(actor);
        BoardMaterialService.SubmitPlan plan = materials.planSubmit(materialId, me, snapNo);
        watch.requireNoWatchApproval(plan.getMaterial().getBidCaseId());   // 140 C2 D3 — 요청 행을 만들기 전
        BoardMaterial m = plan.getMaterial();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("material_id", m.getMaterialId());
        payload.put("snap_no", m.getCurSnap());
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.BOARD_SUBMIT);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle("이사회 자료 제출 — " + (m.getInstitutionName() == null ? "" : m.getInstitutionName()) + " " + m.getBoardYear());
        r.setPayload(write(payload));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.getApprover().getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        materials.claimSubmit(plan, r.getReqId(), me, actor);
        notifyStep(r, s, me);
        return view(requests.selectById(r.getReqId()), me);
    }

    /**
     * 사전준비 개설 신청(NEXT 70, BID_OPEN). 검증·결재자 계산은 prep.planOpen 이 하고(결재선은 서버가 정한다 — 본문의 결재자·상신자는 받지 않는다),
     * 여기서는 요청·결재선 행을 만들고 건을 OPEN_PENDING 으로 선점한다. 지명자는 payload 에만 둔다(승인 전에는 배정·권한 없음).
     * 선점 실패(409)는 이 트랜잭션이 롤백해 요청 행도 남지 않는다.
     */
    @Transactional
    public Map<String, Object> submitBidOpen(String bidCaseId, PrepIn.Open in, Actor actor) {
        SysUser me = callers.require(actor);
        PrepService.OpenPlan plan = prep.planOpen(bidCaseId, in == null ? null : in.getEmpNos(),
                in == null ? null : in.getComment(), in == null ? null : in.getApproverEmpNo(), me);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bid_case_id", plan.getBidCaseId());
        payload.put("nominee_emp_nos", plan.getNominees());
        if (plan.getComment() != null) {
            payload.put("comment", plan.getComment());
        }
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.BID_OPEN);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle("사전준비 개설 신청 — " + nameOrEmpty(plan.getInstitutionName()));
        r.setPayload(write(payload));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.getApprover().getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        prep.claimOpen(plan, r.getReqId(), me, actor);
        notifyStep(r, s, me);
        return view(requests.selectById(r.getReqId()), me);
    }

    /** 사전준비 승인 상신(NEXT 70, PREP_APPROVAL) — 결재자는 영업부장 고정. 필수 과제 완료는 prep.planPlanApproval 이 서버에서 다시 판정한다. */
    @Transactional
    public Map<String, Object> submitPrepApproval(String bidCaseId, Actor actor) {
        SysUser me = callers.require(actor);
        PrepService.PlanPlan plan = prep.planPlanApproval(bidCaseId, me);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bid_case_id", plan.getBidCaseId());
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.PREP_APPROVAL);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle("사전준비 승인 — " + nameOrEmpty(plan.getInstitutionName()));
        r.setPayload(write(payload));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.getApprover().getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        prep.claimPlan(plan, r.getReqId(), me, actor);
        notifyStep(r, s, me);
        return view(requests.selectById(r.getReqId()), me);
    }

    /**
     * 목표 기관 변경(NEXT 105, TARGET_CHANGE) — 일괄 1~20. ⚠️ 첫 DB 문장 = 기관 행 잠금(S2 규칙) — callers.require 보다 먼저.
     * 영업부장(또는 결재 스위치 끔)이면 결재 없이 바로 반영(mode=DIRECT), 아니면 결재 요청(mode=APPROVAL).
     */
    @Transactional
    public Map<String, Object> submitTargetChange(TargetChangeIn in, Actor actor, BoardUiIds.Ui ui) {
        boolean skip = in != null && Boolean.TRUE.equals(in.getSkipApproval());
        if (skip) targetChanges.requireSkipOn();   // NEXT 140 — 설정만 보는 검사(DB 문장 아님) → 첫 DB 문장은 여전히 아래 잠금
        targetChanges.lockAll(in);
        SysUser me = callers.require(actor);
        boolean direct = targetChanges.direct(me);
        if (skip) targetChanges.requireSkippable(in, direct);   // 400 APPROVAL_SKIP_NOT_NEEDED | APPROVAL_SKIP_OPS
        TargetChangeService.Plan plan = targetChanges.plan(in, direct, me.getEmpNo(), skip);
        if (direct || plan.isValueOnly()) {   // NEXT 114 — 구분·메모만이면 역할과 무관하게 결재 없이(이력은 행 REV). skip 이면 여기 오지 않는다(위 검사)
            if (direct && !plan.isValueOnly()) targetChanges.requireDirectScope(plan, me);   // U2c — 켜짐: 내 부서 기관만(꺼짐은 즉시 통과)
            return targetChanges.applyDirect(plan, actor, ui,
                    direct ? TargetChangeService.DIRECT_ROLE : TargetChangeService.DIRECT_VALUE_EDIT);
        }
        targetChanges.prepare(plan, me);   // 결재자 해석 — 미지정이면 400 APPROVER_NOT_RESOLVED(건너뛰기도 같다)
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.TARGET_CHANGE);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle(skip ? TargetChangeService.AUTO_TITLE_PREFIX + plan.getTitle() : plan.getTitle());
        r.setPayload(plan.getPayload());
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.getApprover().getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        targetChanges.claim(plan, r.getReqId(), me, actor, ui, r.getCreatedAt());
        if (skip) {
            // 사용자 12-07 — 시연 자동 승인은 '그 건의 실제 결재자가 승인한 것'으로 남긴다: 처리자(ACTED_BY)·승인 감사 행위자·목표 행 수정자 = prepare 가 정한 결재자
            // (팀원→영업팀장, 영업팀장→영업부장). 꼬리표 = 제목 머리·단계 의견 AUTO_COMMENT·감사 근거 DEMO_SKIP(EMP_VERIFIED=0). 누른 사람 = SUBMIT 감사 행·접근 이력.
            // 사용자 12-11 — 쪽지는 실제 승인과 같다(결재결과·관심 건 전환). 보낸 사람 = 대신 처리된 결재자
            String now = Times.nowIso();
            requireOne(requests.updateStep(s.getStepId(), "APPROVED", plan.getApprover().getEmpNo(), 0, TargetChangeService.AUTO_COMMENT, now));
            Map<String, Object> done = targetChanges.applyAuto(plan, r.getReqId(), me, actor, ui);
            requireOne(requests.updateRequest(r.getReqId(), "APPROVED", 1, TargetChangeService.autoNote(plan.size()), now));
            notifyAutoResult(r, me, plan.getApprover());
            Map<String, Object> auto = new LinkedHashMap<>();
            auto.put("mode", "AUTO");
            auto.put("approval_skip", true);
            auto.put("applied", done.get("applied"));
            auto.put("items", done.get("items"));
            auto.put("request", view(requests.selectById(r.getReqId()), me));
            return auto;
        }
        notifyStep(r, s, me);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mode", "APPROVAL");
        out.put("request", view(requests.selectById(r.getReqId()), me));
        return out;
    }

    /**
     * 제안서 담당자 배정 요청(092, PROPOSAL_ASSIGN) — 개설 팀이 전산팀원·전산팀장·디자이너를 붙인다. ⚠️ 첫 DB 문장 = 건 행 잠금(lockCase).
     * 결재자는 서버가 정한다(본문의 결재자는 받지 않는다 — {@link ProposalAccess#targetLead}). 요청자 = 결재자(대상의 팀장)면 결재 없이 즉시 반영(mode=DIRECT, LEAD_SELF),
     * skip_approval + 스위치 켜짐이면 시연 자동 승인(mode=AUTO, 처리자 = 결재자(12-07), 쪽지는 실제 승인과 같다(12-11)), 그 밖은 결재 요청(mode=APPROVAL).
     */
    @Transactional
    public Map<String, Object> submitProposalAssign(String bidCaseId, ProposalReqIn in, Actor actor, BoardUiIds.Ui ui) {
        boolean skip = in != null && Boolean.TRUE.equals(in.getSkipApproval());
        if (skip) proposals.requireSkipOn();   // 설정만 보는 검사(DB 문장 아님) → 첫 DB 문장은 여전히 아래 잠금
        String state = proposals.lockCase(bidCaseId);
        SysUser me = callers.require(actor);
        return proposalAssignLocked(bidCaseId, state, in, me, actor, ui, skip);
    }

    /** 건을 잠근 뒤의 배정 요청 몸통 — submitProposalAssign·submitTeamChange(처음 배정)가 같이 쓴다. */
    private Map<String, Object> proposalAssignLocked(String bidCaseId, String state, ProposalReqIn in, SysUser me, Actor actor,
                                                     BoardUiIds.Ui ui, boolean skip) {
        ProposalAssignService.Plan plan = proposals.planAssign(me, bidCaseId, state, in, skip);
        if (plan.isDirect()) {
            proposals.applyDirect(plan, me, actor, ui);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("mode", "DIRECT");
            out.put("bid_case_id", bidCaseId);
            out.put("req_id", null);
            return out;
        }
        return submitConsent(plan, me, actor, ui, skip);
    }

    /**
     * 제안팀 담당 변경(사용자 12-08) — 부서 하나씩. SALES = 기존 담당자 변경 결재(ASSIGNEE_CHANGE, 결재선 그대로) + 건너뛰기.
     * IT·DS = 그 부서 담당이 없으면 처음 배정(기존 PROPOSAL_ASSIGN·개설 팀 권한 그대로), 있으면 같은 부서 담당·팀장 → 그 부서 팀장(PROPOSAL_TEAM_CHANGE).
     * 건너뛰기 = 기존 시연 스위치·같은 방식(처리자 = 결재자, EMP_VERIFIED=0, 쪽지는 실제 승인과 같다(12-11)). ⚠️ IT·DS 첫 DB 문장 = 건 행 잠금.
     */
    @Transactional
    public Map<String, Object> submitTeamChange(String bidCaseId, ProposalTeamIn in, Actor actor, BoardUiIds.Ui ui) {
        boolean skip = in != null && Boolean.TRUE.equals(in.getSkipApproval());
        if (skip) proposals.requireSkipOn();
        String dept = in == null || in.getDeptCd() == null ? "" : in.getDeptCd().trim();
        Map<String, Object> out;
        if (ProposalAssignService.DEPT_SALES.equals(dept)) {
            out = submitSalesTeamChange(bidCaseId, in, actor, ui, skip);
        } else {
            String state = proposals.lockCase(bidCaseId);
            SysUser me = callers.require(actor);
            ProposalAssignService.TeamPlan plan = proposals.planTeamChange(me, bidCaseId, state, in, skip);
            if (plan.isInitial()) {
                ProposalReqIn one = new ProposalReqIn();
                one.setEmpNo(plan.getAdd().get(0));
                one.setReason(in.getReason());
                one.setSkipApproval(skip);
                out = proposalAssignLocked(bidCaseId, state, one, me, actor, ui, skip);
            } else if (plan.isDirect()) {
                proposals.applyTeamDirect(plan, me, actor, ui);
                out = new LinkedHashMap<>();
                out.put("mode", "DIRECT");
                out.put("bid_case_id", bidCaseId);
                out.put("req_id", null);
            } else {
                out = submitTeamConsent(plan, me, actor, ui, skip);
            }
        }
        out.put("dept_cd", dept);
        return out;
    }

    private Map<String, Object> submitSalesTeamChange(String bidCaseId, ProposalTeamIn in, Actor actor, BoardUiIds.Ui ui, boolean skip) {
        SysUser me = callers.require(actor);
        ApprovalIn.AssigneeChange a = new ApprovalIn.AssigneeChange();
        a.setBidCaseId(bidCaseId);
        a.setAddEmpNos(in.getAddEmpNos());
        a.setRemoveEmpNos(in.getRemoveEmpNos());
        a.setReason(in.getReason());
        return salesChangeAfterDraft(assigneeChangeDraft(a, me, skip), me, ui, skip, bidCaseId);
    }

    /**
     * 사전준비 상세의 담당자 변경(POST /bidcases/{id}/prep/assignees/change, 사용자 12-08 — 11-25 '결재 없는 변경'을 대신한다).
     * 목표 건 = 기존 담당자 변경 결재(ASSIGNEE_CHANGE, 결재선 그대로: 팀원 → 그 팀 영업팀장, 영업팀장이 관련되면 영업부장) + skip_approval·시연 스위치면
     * 같은 트랜잭션 자동 승인(처리자·반영 행위자 = 결재자, EMP_VERIFIED=0 — 12-07 규칙, 쪽지는 실제 승인과 같다(12-11)). 관심 건(♥) = 결재를 올리지 않는다(140 C2 D3) →
     * 11-25 즉시 변경(skip 이면 400 APPROVAL_SKIP_NOT_NEEDED). 처음 지정(사전준비 시작·개설)은 이 경로가 아니다(담당이 없으면 409 NOT_ASSIGNED).
     * 사용자 12-22 — 목표 건도 요청자 팀 안에 지금 담당·더할 사람 전원이 있으면(같은 팀) 결재 없이 바로 반영하고 쪽지로 알린다(응답 mode DIRECT,
     * skip 은 무시, 감사 TASK_CD DIRECT_TEAM). 다른 팀 담당이 섞였거나 팀을 정할 수 없으면 종전 결재형.
     * 순서: skip 스위치 403 → 관문(403·404·409) → 사유 400·422 → planChange(400·409) → 요청·결재선 행. 성공 감사 = BID_PREP_ACT ASSIGNEE_CHANGE OK
     * (TASK_CD APPROVAL_REQ | DEMO_SKIP | DIRECT_TEAM, 행위자 = 누른 사람)를 같은 트랜잭션에서. 실패 줄은 PrepController.
     */
    @Transactional
    public Map<String, Object> submitPrepAssigneeChange(SysUser me, Actor actor, String bidCaseId, PrepIn.AssigneeChange in, BoardUiIds.Ui ui) {
        boolean skip = in != null && Boolean.TRUE.equals(in.getSkipApproval());
        if (skip) proposals.requireSkipOn();   // 403 APPROVAL_SKIP_OFF — 설정만 본다
        BidPrep p = prep.lockForAssigneeChange(me, bidCaseId);
        if (!WatchGate.isGoal(p)) {
            if (skip) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("code", "APPROVAL_SKIP_NOT_NEEDED");
                d.put("message", "관심 건의 담당자 변경은 결재 없이 바로 반영됩니다. 체크를 풀고 다시 보내 주세요.");
                throw ApiException.withDetail(400, d);
            }
            return prep.changeAssignees(me, actor, bidCaseId, in, ui);
        }
        // 사용자 12-22 — 같은 팀(요청자 팀 안에 지금 담당·더할 사람 전원)이면 결재 없이 바로 반영 + 쪽지. skip 은 무시(스위치 403 은 위에서 이미 봤다).
        submits.lockCase(bidCaseId);   // 결재형(assigneeChangeDraft)과 같은 잠금 순서 — 이미 잠근 호출자는 재진입
        if (assignments.teamDirectScope(me, bidCaseId, in == null ? null : in.getAddEmpNos()) != null) {
            return prep.changeAssigneesGoalTeam(me, actor, bidCaseId, in, ui);
        }
        ApprovalIn.AssigneeChange a = new ApprovalIn.AssigneeChange();
        a.setBidCaseId(bidCaseId);
        a.setAddEmpNos(in == null ? null : in.getAddEmpNos());
        a.setRemoveEmpNos(in == null ? null : in.getRemoveEmpNos());
        a.setReason(in == null ? null : in.getReason());
        AssigneeDraft d = assigneeChangeDraft(a, me, skip);
        Map<String, Object> out = salesChangeAfterDraft(d, me, ui, skip, bidCaseId);
        if (skip) {
            out.put("added_count", d.plan.getAdd().size());
            out.put("removed_count", d.plan.getRemove().size());
            out.put("assignee_count", assignments.activeEmpNos(bidCaseId).size());
        }
        out.put("can_view", prep.canViewPrep(me, bidCaseId));
        prepAudit.record(bidCaseId, "ASSIGNEE_CHANGE", "OK", p.getStateCd(), skip ? "DEMO_SKIP" : "APPROVAL_REQ", actor, ui);
        return out;
    }

    /** 담당자 변경 결재 행을 만든 뒤 — skip 이면 같은 트랜잭션에서 승인·반영(12-07 규칙), 아니면 결재자에게 알림. 제안팀 화면·사전준비 상세 공용. */
    private Map<String, Object> salesChangeAfterDraft(AssigneeDraft d, SysUser me, BoardUiIds.Ui ui, boolean skip, String bidCaseId) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (skip) {
            // 12-07 — 처리자(ACTED_BY)·반영 행위자 = planChange 가 정한 결재자(영업팀장 / 팀장 관련이면 영업부장), EMP_VERIFIED=0.
            // 사용자 12-11 — 쪽지는 실제 승인(applyApproved)과 같다: 들어온·빠진 사람(결재자 본인 제외, 보낸 사람 = 결재자) + 요청자 결재결과
            SysUser approver = d.plan.getApprover();
            String now = Times.nowIso();
            requireOne(requests.updateStep(d.s.getStepId(), "APPROVED", approver.getEmpNo(), 0, TargetChangeService.AUTO_COMMENT, now));
            ApprovalRequest cur = requests.selectById(d.r.getReqId());
            String note = assignments.applyChange(cur, approver, Actor.claimed(approver.getEmpNo()), ui);
            JsonNode p = read(cur.getPayload());
            prep.notifyAssigneeApplied(p.path("bid_case_id").asText(""), textsOf(p.path("add_emp_nos")),
                    textsOf(p.path("remove_emp_nos")), approver, true);   // NEXT 172 P1 — 시연 표시
            requireOne(requests.updateRequest(d.r.getReqId(), "APPROVED", 1, TargetChangeService.AUTO_LABEL + " — " + note, now));
            notifyAutoResult(cur, me, approver);
            out.put("mode", "AUTO");
        } else {
            notifyStep(d.r, d.s, me);
            out.put("mode", "APPROVAL");
        }
        out.put("bid_case_id", bidCaseId);
        out.put("req_id", d.r.getReqId());
        out.put("request", view(requests.selectById(d.r.getReqId()), me));
        return out;
    }

    /** 제안팀 변경 결재 한 건 — submitConsent 와 같은 틀(요청·결재선 행 + 요청 상태 행, skip 이면 같은 트랜잭션에서 승인). */
    private Map<String, Object> submitTeamConsent(ProposalAssignService.TeamPlan plan, SysUser me, Actor actor, BoardUiIds.Ui ui, boolean skip) {
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.PROPOSAL_TEAM_CHANGE);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle(plan.getTitle());
        r.setPayload(write(plan.getPayload()));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.getApprover().getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        proposals.claimTeam(plan, r.getReqId(), me, actor, ui, r.getCreatedAt());
        Map<String, Object> out = new LinkedHashMap<>();
        if (skip) {
            String now = Times.nowIso();
            requireOne(requests.updateStep(s.getStepId(), "APPROVED", plan.getApprover().getEmpNo(), 0, TargetChangeService.AUTO_COMMENT, now));
            String note = proposals.applyTeamAuto(plan, r.getReqId(), me, ui);   // 12-11 — 해제·배정 쪽지 포함(실제 승인과 같다)
            requireOne(requests.updateRequest(r.getReqId(), "APPROVED", 1, note, now));
            notifyAutoResult(r, me, plan.getApprover());
            out.put("mode", "AUTO");
        } else {
            notifyStep(r, s, me);
            out.put("mode", "APPROVAL");
        }
        out.put("bid_case_id", plan.getBidCaseId());
        out.put("req_id", r.getReqId());
        out.put("request", view(requests.selectById(r.getReqId()), me));
        return out;
    }

    /**
     * 구간 열람 요청(092, CASE_VIEW) — 그 건 활성 제안서 담당자 본인이 구간(PREP·AFTER)별로 영업팀장에게 요청한다. 결재자 = 그 건 영업팀장(서버가 정한다).
     * 건너뛰기는 배정과 같은 스위치(사용자 12-07)로 허용한다. 승인 = 그 구간 읽기 허가(감사 VIEW_GRANT).
     */
    @Transactional
    public Map<String, Object> submitCaseView(String bidCaseId, ProposalReqIn in, Actor actor, BoardUiIds.Ui ui) {
        boolean skip = in != null && Boolean.TRUE.equals(in.getSkipApproval());
        if (skip) proposals.requireSkipOn();
        String state = proposals.lockCase(bidCaseId);
        SysUser me = callers.require(actor);
        ProposalAssignService.Plan plan = proposals.planView(me, bidCaseId, state, in, skip);
        return submitConsent(plan, me, actor, ui, skip);
    }

    /** 동의형 요청 한 건을 만든다 — 요청·결재선(지정 결재자 한 단계) 행 + 요청 상태 행. skip 이면 같은 트랜잭션에서 승인(처리자 = 결재자, 의견 = 고정 문구, 쪽지는 실제 승인과 같다(12-11)). */
    private Map<String, Object> submitConsent(ProposalAssignService.Plan plan, SysUser me, Actor actor, BoardUiIds.Ui ui, boolean skip) {
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(plan.getReqType());
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle(plan.getTitle());   // 기관명 + 유형(+구간)만 — 사유·사번 없음
        r.setPayload(write(plan.getPayload()));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.getApprover().getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        proposals.claim(plan, r.getReqId(), me, actor, ui, r.getCreatedAt());
        Map<String, Object> out = new LinkedHashMap<>();
        if (skip) {
            String now = Times.nowIso();
            // 사용자 12-07 — 처리자(ACTED_BY) = 그 건의 실제 결재자(plan.approver). 누른 사람 = 요청 이력(PA_REQUEST/PV_REQUEST)·접근 이력
            requireOne(requests.updateStep(s.getStepId(), "APPROVED", plan.getApprover().getEmpNo(), 0, TargetChangeService.AUTO_COMMENT, now));
            String note = proposals.applyAuto(plan, r.getReqId(), me, actor, ui);   // 12-11 — 배정이면 대상에게 배정 쪽지(실제 승인과 같다)
            requireOne(requests.updateRequest(r.getReqId(), "APPROVED", 1, note, now));
            notifyAutoResult(r, me, plan.getApprover());
            out.put("mode", "AUTO");
        } else {
            notifyStep(r, s, me);
            out.put("mode", "APPROVAL");
        }
        out.put("bid_case_id", plan.getBidCaseId());
        out.put("req_id", r.getReqId());
        out.put("request", view(requests.selectById(r.getReqId()), me));
        return out;
    }

    /**
     * 제안서 [제출](사용자 12-07, PREP_LEAD_CHECK) — 활성 담당 영업 → 같은 팀 영업팀장(팀장 관련이면 영업부장). ⚠️ 첫 DB 문장 = 건 행 잠금(lockCase).
     * payload 는 DB 원값 건 번호(L2)와 진행 행 개정(check_rev, M5 ③)만. skip + 스위치 켜짐이면 같은 트랜잭션에서 시연 자동 승인(처리자 = 결재자, 쪽지는 실제 승인과 같다(12-11), M4).
     */
    @Transactional
    public Map<String, Object> submitProposalSubmit(String bidCaseId, PrepIn.SubmitReq in, Actor actor, BoardUiIds.Ui ui) {
        boolean skip = in != null && Boolean.TRUE.equals(in.getSkipApproval());
        if (skip) submits.requireSkipOn();   // 설정만 보는 검사(DB 문장 아님)
        BidPrep p = submits.lockCase(bidCaseId);
        SysUser me = callers.require(actor);
        SysUser approver = submits.plan(me, p, ui);   // p 가 null 이면 여기서 403
        String bid = p.getBidCaseId();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bid_case_id", bid);
        payload.put("check_rev", submits.nextCheckRev(bid));
        String title = submits.titleOf(bid);
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.PREP_LEAD_CHECK);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle(skip ? TargetChangeService.AUTO_TITLE_PREFIX + title : title);
        r.setPayload(write(payload));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", approver.getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        submits.claim(p, r.getReqId(), me, actor, ui);
        boolean auto = false;
        if (skip) {
            String now = Times.nowIso();
            requireOne(requests.updateStep(s.getStepId(), "APPROVED", approver.getEmpNo(), 0, TargetChangeService.AUTO_COMMENT, now));
            String note = submits.apply(r, approver, actor, ui, true);
            requireOne(requests.updateRequest(r.getReqId(), "APPROVED", 1, note, now));
            notifyAutoResult(r, me, approver);   // 12-11
            auto = true;
        } else {
            notifyStep(r, s, me);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("req_id", r.getReqId());
        out.put("status", auto ? PrepSubmitService.S_SUBMITTED : PrepSubmitService.S_PENDING);
        out.put("auto_approved", auto);
        return out;
    }

    /**
     * 확정 취소(사용자 12-07, PREP_LEAD_REOPEN) — 승인된 [제출]을 되돌리는 결재. 결재선은 [제출]과 같다. ⚠️ 첫 DB 문장 = 건 행 잠금(lockCase).
     * payload = bid_case_id(DB 원값)·check_rev(지금 DONE 행 개정)·section_cd·reason. skip + 스위치 켜짐이면 같은 트랜잭션에서 시연 자동 승인(쪽지는 실제 승인과 같다, 12-11).
     */
    @Transactional
    public Map<String, Object> submitProposalReopen(String bidCaseId, PrepIn.ReopenReq in, Actor actor, BoardUiIds.Ui ui) {
        boolean skip = in != null && Boolean.TRUE.equals(in.getSkipApproval());
        if (skip) submits.requireSkipOn();   // 설정만 보는 검사(DB 문장 아님)
        BidPrep p = submits.lockCase(bidCaseId);
        SysUser me = callers.require(actor);
        PrepSubmitService.ReopenPlan plan = submits.planReopen(me, p, in, ui);   // p 가 null 이면 여기서 403
        String bid = p.getBidCaseId();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bid_case_id", bid);
        payload.put("check_rev", plan.checkRev);
        payload.put("section_cd", plan.sectionCd);
        payload.put("reason", plan.reason);
        String title = submits.reopenTitleOf(bid);
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.PREP_LEAD_REOPEN);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle(skip ? TargetChangeService.AUTO_TITLE_PREFIX + title : title);
        r.setPayload(write(payload));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        ApprovalStep s = step(1, "LINE", plan.approver.getEmpNo());
        s.setReqId(r.getReqId());
        requests.insertStep(s);
        submits.claimReopen(p, r.getReqId(), me, actor, ui);
        boolean auto = false;
        if (skip) {
            String now = Times.nowIso();
            requireOne(requests.updateStep(s.getStepId(), "APPROVED", plan.approver.getEmpNo(), 0, TargetChangeService.AUTO_COMMENT, now));
            String note = submits.applyReopen(r, plan.approver, actor, ui, true);
            requireOne(requests.updateRequest(r.getReqId(), "APPROVED", 1, note, now));
            notifyAutoResult(r, me, plan.approver);   // 12-11
            auto = true;
        } else {
            notifyStep(r, s, me);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("req_id", r.getReqId());
        out.put("status", auto ? PrepSubmitService.R_DONE : PrepSubmitService.R_PENDING);
        out.put("auto_approved", auto);
        return out;
    }

    /** 회수 — 담당자 누구나, 결재 전(PENDING)일 때만. 요청은 CANCELLED, 자료는 DRAFT. */
    @Transactional
    public Map<String, Object> withdrawBoardSubmit(String materialId, Actor actor) {
        SysUser me = callers.require(actor);
        materials.lockCaseForApproval(materialId);   // NEXT 172 — 결재 행보다 건 먼저
        Long reqId = materials.planWithdraw(materialId, me);
        ApprovalRequest r = require(reqId);
        if (!"PENDING".equals(r.getStatus())) {
            throw new ApiException(409, "이미 처리된 요청입니다.");
        }
        String now = Times.nowIso();
        skipRest(requests.selectSteps(reqId), null, now);
        requireOne(requests.updateRequest(reqId, "CANCELLED", r.getCurrentStep(), "담당자가 회수", now));
        materials.afterSubmitEnded(reqId, materialId, "WITHDRAW", me.getEmpNo(), actor != null && actor.isVerified() ? 1 : 0);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("material_id", Long.valueOf(materialId));
        m.put("status_cd", "DRAFT");
        return m;
    }

    /**
     * 재작성 요구 — 영업부장. 결재 중(SUBMITTED)이면 그 결재 요청을 REJECTED(사유 기록)로 끝내고, 확정(CONFIRMED)이면 요청이 없다.
     * 어느 쪽이든 자료는 DRAFT 로 돌아가고 결과·개최일·확정 정보가 해제된다.
     */
    @Transactional
    public Map<String, Object> reworkBoardMaterial(String materialId, BoardMaterialIn.Rework in, Actor actor) {
        SysUser me = callers.require(actor);
        BoardMaterialService.ReworkPlan plan = materials.planRework(materialId, me, in);
        materials.lockForRework(plan);   // NEXT 172 F2 — 건 → 배정 머리 → 구간 잠금 409, 그다음 결재 행
        Long reqId = materials.reworkReqId(plan);
        if (reqId != null) {
            ApprovalRequest r = require(reqId);
            if (!"PENDING".equals(r.getStatus())) {
                throw new ApiException(409, "이미 처리된 요청입니다.");
            }
            String now = Times.nowIso();
            List<ApprovalStep> steps = requests.selectSteps(reqId);
            ApprovalStep cur = current(steps, r);
            requireOne(requests.updateStep(cur.getStepId(), "REJECTED", me.getEmpNo(), 0, plan.getReason(), now));
            skipRest(steps, cur, now);
            requireOne(requests.updateRequest(reqId, "REJECTED", r.getCurrentStep(), "영업부장 재작성 요구", now));
            notifyResult(r, users.selectByEmpNo(r.getRequesterEmpNo()), me, "영업부장이 재작성을 요구했습니다 — 사유: " + plan.getReason());
        }
        return materials.applyRework(plan, me, actor);
    }

    @Transactional
    public Map<String, Object> submitPerm(ApprovalIn.PermRequest in, Actor actor) {
        SysUser me = callers.require(actor);
        String reason = in.getReason() == null ? "" : in.getReason().trim();
        if (reason.isEmpty() || reason.length() > 200) {
            throw new ApiException(400, "신청 사유를 1~200자로 입력하세요.");
        }
        List<SysAdminIn.Perm> changes = in.getChanges();
        if (changes == null || changes.isEmpty() || changes.size() > Menus.MENUS.size()) {
            throw new ApiException(400, "신청할 메뉴 권한을 하나 이상 고르세요.");
        }
        // 상신 시점 본인 유효 권한 스냅샷 — 결재 카드의 '바뀌기 전 값'. 서버가 만든 값만 쓴다(요청 본문의 before 는 무시).
        // before 는 표시용이다 — 승인 반영(applyApproved)은 신청값 다섯 키(menu/view/write/edit/approve)만 읽는다.
        Map<String, PermissionService.Row> nowPerms = new java.util.HashMap<>();
        for (PermissionService.Row row : permissions.effective(me.getEmpNo())) {
            nowPerms.put(row.getMenuKey(), row);
        }
        boolean needsAdmin = false;
        List<Map<String, Object>> payloadChanges = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (SysAdminIn.Perm c : changes) {
            if (!knownMenu(c.getMenu()) || !seen.add(c.getMenu())) {
                throw new ApiException(400, "알 수 없거나 중복된 메뉴입니다: " + c.getMenu());
            }
            if (c.isApprove() && !MenuPerms.isApprovable(c.getMenu())) {
                throw new ApiException(400, "이 메뉴에는 결재 기능이 없어 결재 권한을 신청할 수 없습니다: " + c.getMenu());
            }
            if (Menus.ADMIN_MENU.equals(c.getMenu()) || c.isApprove()) {
                needsAdmin = true;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("menu", c.getMenu());
            m.put("view", c.isView());
            m.put("write", c.isWrite());
            m.put("edit", c.isEdit());
            m.put("approve", c.isApprove());
            PermissionService.Row cur = nowPerms.get(c.getMenu());
            if (cur != null) {
                Map<String, Object> before = new LinkedHashMap<>();
                before.put("view", cur.isView());
                before.put("write", cur.isWrite());
                before.put("edit", cur.isEdit());
                before.put("approve", cur.isApprove());
                m.put("before", before);
            }
            payloadChanges.add(m);
        }
        List<ApprovalStep> steps = new ArrayList<>();
        SysUser line = lineApprover(me);
        boolean adminByLine = false;
        if (line != null) {
            steps.add(step(steps.size() + 1, "LINE", line.getEmpNo()));
            // 전산팀 결재선에서 상위 결재자(전산팀장)가 이미 시스템 관리자면 관리자 확인을 그 결재로 갈음한다
            // (2026-11-16 사용자 결정: 전산팀원 권한 신청은 전산팀장 결재로 끝, 범위는 전산팀만 ⓑ). 상신 시점 스냅샷이고,
            // 결재 시점에도 결재하는 사람이 관리자여야 한다(eligibility — 관리자가 아닌 대결자가 혼자 최종 승인하지 못하게).
            if (needsAdmin && (IT_TEAM + Teams.TEAM_SUFFIX).equals(me.getRole()) && Teams.leadOf(IT_TEAM).equals(line.getRole())
                    && permissions.canAdmin(line.getEmpNo())) {
                needsAdmin = false;
                adminByLine = true;
            }
        } else {
            needsAdmin = true;      // 최상위(대표급)는 올릴 곳이 없어 관리자 확인으로 갈음한다
        }
        if (needsAdmin) {
            steps.add(step(steps.size() + 1, "ADMIN", null));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reason", reason);
        payload.put("changes", payloadChanges);
        if (adminByLine) {
            payload.put("admin_by_line", Boolean.TRUE);   // 서버만 쓴다 — 요청 DTO(ApprovalIn.PermRequest)에는 이 키가 없다
        }
        ApprovalRequest r = new ApprovalRequest();
        r.setReqType(ApprovalTypes.PERM_REQUEST);
        r.setRequesterEmpNo(me.getEmpNo());
        r.setTitle("권한 신청 — " + changes.size() + "개 메뉴");
        r.setPayload(write(payload));
        r.setStatus("PENDING");
        r.setCurrentStep(1);
        r.setCreatedAt(Times.nowIso());
        requests.insert(r);
        for (ApprovalStep s : steps) {
            s.setReqId(r.getReqId());
            requests.insertStep(s);
        }
        notifyStep(r, steps.get(0), me);
        return view(requests.selectById(r.getReqId()), me);
    }

    // ── 결재 ───────────────────────────────────────────────────────────

    @Transactional
    public Map<String, Object> decide(Long id, ApprovalIn.Decision in, Actor actor) {
        return decide(id, in, actor, BoardUiIds.unknown());
    }

    /**
     * prepUi: 사전준비 결재(BID_OPEN·PREP_APPROVAL)의 승인·반려를 BID_PREP_ACT 에 남길 화면·버튼(컨트롤러가 PrepUiIds 로 거른 값).
     * 그 한 줄은 이 트랜잭션 안에서 쓴다 — 후처리가 실패해 결재가 되돌아가면 감사 줄도 함께 되돌아간다. 다른 유형에는 쓰지 않는다.
     */
    @Transactional
    public Map<String, Object> decide(Long id, ApprovalIn.Decision in, Actor actor, BoardUiIds.Ui prepUi) {
        SysUser me = callers.require(actor);
        ApprovalRequest r = require(id);
        r = lockCaseFirst(id, r);   // NEXT 172 — 상태 판정·updateStep 보다 먼저(092·12-07 의 두 분기를 포함)
        if (!"PENDING".equals(r.getStatus())) {
            throw new ApiException(409, "이미 처리된 요청입니다.");
        }
        boolean approve ="APPROVE".equals(in.getDecision());
        if (!approve && !"REJECT".equals(in.getDecision())) {
            throw new ApiException(400, "decision 은 APPROVE 또는 REJECT 여야 합니다.");
        }
        String comment = in.getComment() == null ? "" : in.getComment().trim();
        if (comment.length() > 500) {
            throw new ApiException(400, "의견은 500자 이내로 입력하세요.");
        }
        if (!approve && comment.isEmpty()) {
            throw new ApiException(400, "반려할 때는 의견을 적어야 합니다.");
        }
        if (ApprovalTypes.BOARD_SUBMIT.equals(r.getReqType())) {   // 이사회 자료 제출 결재 의견: 제어문자 400·개인정보 422(security S2). 다른 유형은 기존 동작 유지
            String checked = BoardMaterialService.checkedText(comment, 500, "의견", !approve);
            comment = checked == null ? "" : checked;
        } else if (ApprovalTypes.isPrep(r.getReqType()) || ApprovalTypes.TARGET_CHANGE.equals(r.getReqType())
                || ApprovalTypes.CONSENT.contains(r.getReqType())) {   // 사전준비·목표 변경·제안서 담당자(092) 결재 의견도 같은 규칙(제어문자 400·개인정보 422)
            String checked = BoardMaterialService.checkedText(comment, 500, "의견", !approve);
            comment = checked == null ? "" : checked;
        }
        List<ApprovalStep> steps = requests.selectSteps(id);
        ApprovalStep cur = current(steps, r);
        SysUser requester = users.selectByEmpNo(r.getRequesterEmpNo());
        String how = eligibility(me, requester, cur, r);
        if (how == null && !approve && ApprovalTypes.TARGET_CHANGE.equals(r.getReqType())
                && headOverride(me, requester)) {
            how = "HEAD";   // 사용자 11-20 ③ — 결재선 밖 영업부장의 반려(승인은 결재선만)
        }
        if (how == null) {
            throw new ApiException(403, "이 요청을 결재할 수 없습니다 — 결재자(또는 유효한 대결자)가 아니거나, "
                    + "직급이 맞지 않거나(결재자는 상신자보다 높아야 하고 대결자는 상신자보다 낮으면 안 됩니다), 본인의 요청입니다.");
        }
        String prepBid = ApprovalTypes.isPrep(r.getReqType()) ? readPayloadBid(r) : "";
        String prepBefore = prepBid.isEmpty() ? null : prep.stateOf(prepBid);   // 감사용 — 행위 직전 건 상태
        String now = Times.nowIso();
        requireOne(requests.updateStep(cur.getStepId(), approve ? "APPROVED" : "REJECTED", me.getEmpNo(),
                "DEPUTY".equals(how) ? 1 : 0, comment.isEmpty() ? null : comment, now));
        if (!approve) {
            skipRest(steps, cur, now);
            requireOne(requests.updateRequest(id, "REJECTED", r.getCurrentStep(), "반려", now));
            if (ApprovalTypes.BOARD_SUBMIT.equals(r.getReqType())) {
                materials.afterSubmitEnded(id, readPayloadMaterialId(r), "REJECT", me.getEmpNo(),
                        actor != null && actor.isVerified() ? 1 : 0);
            }
            if (ApprovalTypes.BID_OPEN.equals(r.getReqType())) {
                prep.afterOpenEnded(id, readPayloadBid(r), "OPEN_REJECT", comment, me, actor != null && actor.isVerified() ? 1 : 0);
            } else if (ApprovalTypes.PREP_APPROVAL.equals(r.getReqType())) {
                prep.afterPlanEnded(id, readPayloadBid(r), "PLAN_REJECT", comment, me, actor != null && actor.isVerified() ? 1 : 0);
            } else if (ApprovalTypes.PREP_LEAD_CHECK.equals(r.getReqType())) {
                submits.afterEnded(r, PrepSubmitService.EV_REJECT, me, actor, prepUi);   // 반려 사유는 아래 쪽지로만(이력에 싣지 않는다)
            } else if (ApprovalTypes.PREP_LEAD_REOPEN.equals(r.getReqType())) {
                submits.afterEnded(r, PrepSubmitService.EV_REOPEN_REJECT, me, actor, prepUi);   // DONE 유지, 이력만
            }
            boolean consent = ApprovalTypes.CONSENT.contains(r.getReqType());
            if (consent) {
                proposals.afterEnded(id, "REJECTED", ProposalAssignService.CAUSE_REJECT, me, actor, prepUi);   // 요청 행 닫기·열린 키 비움
            }
            // 제안서 담당자 유형(092)은 쪽지에 반려 사유를 싣지 않는다(사유는 결재 카드·payload 에만)
            notifyResult(r, requester, me, "반려되었습니다" + (comment.isEmpty() || consent ? "" : " — 사유: " + comment));
        } else if (cur.getStepNo() < steps.size()) {
            requireOne(requests.updateRequest(id, "PENDING", cur.getStepNo() + 1, null, null));
            for (ApprovalStep s : steps) {
                if (s.getStepNo() == cur.getStepNo() + 1) {
                    notifyStep(r, s, requester);          // 다음 결재자(와 그 대결자)에게
                }
            }
        } else {
            String note = applyApproved(r, me, actor, prepUi);
            requireOne(requests.updateRequest(id, "APPROVED", cur.getStepNo(), note, now));   // 0행이면 후처리째 롤백
            notifyResult(r, requester, me, "승인되어 반영되었습니다");
        }
        if (ApprovalTypes.TARGET_CHANGE.equals(r.getReqType()) && (!approve || cur.getStepNo() >= steps.size())) {
            targetChanges.recordAct(id, approve ? TargetChangeService.ACT_APPROVE : TargetChangeService.ACT_REJECT,
                    "HEAD".equals(how) ? TargetChangeService.BASIS_HEAD : TargetChangeService.BASIS_LINE, me, actor, prepUi);
        }
        auditPrep(r, prepBid, approve ? "APPROVE" : "REJECT", prepBefore, actor, prepUi);
        return view(requests.selectById(id), me);
    }

    @Transactional
    public Map<String, Object> cancel(Long id, Actor actor) {
        return cancel(id, actor, BoardUiIds.unknown());
    }

    /** prepUi: decide 와 같다 — 사전준비 결재 회수(OPEN_WITHDRAW·PLAN_WITHDRAW)를 같은 트랜잭션에서 BID_PREP_ACT 에 남긴다. */
    @Transactional
    public Map<String, Object> cancel(Long id, Actor actor, BoardUiIds.Ui prepUi) {
        SysUser me = callers.require(actor);
        ApprovalRequest r = require(id);
        r = lockCaseFirst(id, r);   // NEXT 172 — decide 와 같다: 건 선잠금 뒤 다시 읽는다
        boolean own =r.getRequesterEmpNo().equals(me.getEmpNo());
        boolean target = ApprovalTypes.TARGET_CHANGE.equals(r.getReqType());
        boolean headCancel = !own && target && headOverride(me, users.selectByEmpNo(r.getRequesterEmpNo()));   // 사용자 11-20 ③
        if (!own && !headCancel && ApprovalTypes.isTeamInternal(r.getReqType())) {   // S7
            throw new ApiException(403, target ? "이 요청은 신청자 본인이나 영업부장만 취소할 수 있습니다."
                    : "이 요청은 신청자 본인만 취소할 수 있습니다.");   // 관리자도 불가(영업팀 내부 정보, 2026-11-10 사용자 결정)
        }
        if (!own && !headCancel && !permissions.canAdmin(me.getEmpNo())) {
            throw new ApiException(403, "상신자 본인 또는 관리자만 취소할 수 있습니다.");
        }
        if (!"PENDING".equals(r.getStatus())) {
            throw new ApiException(409, "이미 처리된 요청입니다.");
        }
        if (ApprovalTypes.BOARD_SUBMIT.equals(r.getReqType())) {
            materials.planWithdraw(readPayloadMaterialId(r), me);   // 현재 담당자만 취소 가능(담당에서 빠진 신청자는 403/404), 이미 SUBMITTED 가 아니면 409
        }
        String prepBid = ApprovalTypes.isPrep(r.getReqType()) ? readPayloadBid(r) : "";
        String prepBefore = prepBid.isEmpty() ? null : prep.stateOf(prepBid);   // 감사용 — 행위 직전 건 상태
        String now = Times.nowIso();
        skipRest(requests.selectSteps(id), null, now);
        requireOne(requests.updateRequest(id, "CANCELLED", r.getCurrentStep(),
                own ? "상신자가 취소" : headCancel ? "영업부장이 취소" : "관리자가 취소", now));
        if (!own && !headCancel) {   // 관리자 취소는 취소자 사번·검증 여부·화면·버튼을 남긴다(RESULT_NOTE 에는 사번이 없다, security S9)
            changeLog.insert(PermChangeRows.of(actor, prepUi, r.getRequesterEmpNo(), "approval:CANCEL",
                    "PENDING", "#" + r.getReqId(), now));
        }
        if (target) {
            targetChanges.recordAct(id, TargetChangeService.ACT_CANCEL,
                    own ? TargetChangeService.BASIS_REQUESTER : TargetChangeService.BASIS_HEAD, me, actor, prepUi);
        }
        if (ApprovalTypes.ASSIGNEE_CHANGE.equals(r.getReqType())) {
            assignments.releasePending(r);          // 그 요청이 잡고 있던 선점만 푼다(다른 요청의 선점은 그대로)
        }
        if (ApprovalTypes.CONSENT.contains(r.getReqType())) {
            proposals.afterEnded(id, "CANCELLED", ProposalAssignService.CAUSE_CANCEL, me, actor, prepUi);   // 요청 행 닫기·열린 키 비움(요청자 본인만 도달 — isTeamInternal)
        }
        if (ApprovalTypes.BOARD_SUBMIT.equals(r.getReqType())) {
            materials.afterSubmitEnded(id, readPayloadMaterialId(r), "WITHDRAW", me.getEmpNo(),
                    actor != null && actor.isVerified() ? 1 : 0);   // 신청자 본인 취소 = 회수와 같다
        }
        if (ApprovalTypes.BID_OPEN.equals(r.getReqType())) {
            prep.afterOpenEnded(id, readPayloadBid(r), "OPEN_WITHDRAW", null, me, actor != null && actor.isVerified() ? 1 : 0);
        } else if (ApprovalTypes.PREP_APPROVAL.equals(r.getReqType())) {
            prep.afterPlanEnded(id, readPayloadBid(r), "PLAN_WITHDRAW", null, me, actor != null && actor.isVerified() ? 1 : 0);
        } else if (ApprovalTypes.PREP_LEAD_CHECK.equals(r.getReqType())) {
            submits.afterEnded(r, PrepSubmitService.EV_WITHDRAW, me, actor, prepUi);   // 요청자 본인만 도달(isTeamInternal)
        } else if (ApprovalTypes.PREP_LEAD_REOPEN.equals(r.getReqType())) {
            submits.afterEnded(r, PrepSubmitService.EV_REOPEN_WITHDRAW, me, actor, prepUi);   // DONE 유지, 이력만
        }
        if (!own) {      // 남이 취소했을 때만 알린다
            notifyResult(r, users.selectByEmpNo(r.getRequesterEmpNo()), me, headCancel ? "영업부장이 취소했습니다" : "관리자가 취소했습니다");
        }
        auditPrep(r, prepBid, "WITHDRAW", prepBefore, actor, prepUi);
        return view(requests.selectById(id), me);
    }

    // ── 쪽지 알림 ─────────────────────────────────────────────────────

    /**
     * 이 단계의 결재자에게 개인 쪽지를 보낸다. 받는 사람은 사번으로 지정한다(이름은 겹칠 수 있다).
     * <ul>
     *   <li>LINE 단계: 결재자 + 그날 유효한 대결자(방향 규칙을 통과하는 사람만 — 결재할 수 없는 사람에게는 보내지 않는다)</li>
     *   <li>ADMIN 단계: 시스템 관리자 전원(활성, 상신자 본인 제외)</li>
     * </ul>
     */
    private void notifyStep(ApprovalRequest r, ApprovalStep step, SysUser requester) {
        if (!notes.approvalRequestEnabled()) {
            return;   // 결재자에게 가는 '결재알림'만 끈다(결재함 머리 띠로 대체). '결재결과'·감사는 그대로.
        }
        List<String> to = new ArrayList<>();
        Map<String, String> viaDeputy = new LinkedHashMap<>();     // 대결자 사번 → 대신하는 결재자 이름
        if ("ADMIN".equals(step.getKind())) {
            for (SysUser u : users.selectAll()) {
                if ("ACTIVE".equals(u.getStatus()) && !u.getEmpNo().equals(requester.getEmpNo())
                        && permissions.canAdmin(u.getEmpNo())) {
                    to.add(u.getEmpNo());
                }
            }
        } else {
            to.add(step.getApproverEmpNo());
            SysUser principal = users.selectByEmpNo(step.getApproverEmpNo());
            boolean leadDeputyOnly = ApprovalTypes.LEAD_DEPUTY_ONLY.contains(r.getReqType());   // 개설 신청: 자격 있는 수석차장 대결자에게만
            List<String> deps = ApprovalTypes.NO_PROXY.contains(r.getReqType()) && !leadDeputyOnly
                    ? new ArrayList<String>() : deputies.deputiesOf(step.getApproverEmpNo(), Times.todayKst());
            for (String dep : deps) {
                SysUser d = users.selectByEmpNo(dep);
                if (d != null && "ACTIVE".equals(d.getStatus()) && !dep.equals(requester.getEmpNo()) && !to.contains(dep)
                        && (leadDeputyOnly ? prep.mayDeputizeOpen(r, requester, d, step.getApproverEmpNo())
                                : Ranks.mayDecide(requester, d)
                                        && (!adminByLine(r) || permissions.canAdmin(dep)))) {   // 관리자 확인을 갈음한 건은 관리자 대결자만
                    to.add(dep);
                    viaDeputy.put(dep, principal == null ? "" : principal.getName());
                }
            }
        }
        String who = requester.getName() + (requester.getPositionTitle() == null ? "" : "(" + requester.getPositionTitle() + ")");
        for (String emp : to) {
            String body = "[결재 요청] " + who + "님이 '" + r.getTitle() + "' 요청을 올렸습니다. 결재함에서 확인하세요."
                    + (viaDeputy.containsKey(emp) ? " (" + viaDeputy.get(emp) + "님의 대결자로 받았습니다)" : "");
            notes.create(emp, KIND_ALERT, body, null, null, LINK_INBOX, step.getStepNo(), requester.getName());
        }
    }

    /** 결과(승인·반려·취소)를 상신자에게 개인 쪽지로 알린다. */
    private void notifyResult(ApprovalRequest r, SysUser requester, SysUser actor, String what) {
        if (requester == null) {
            return;
        }
        notes.create(requester.getEmpNo(), KIND_RESULT, "[결재 결과] '" + r.getTitle() + "' 요청이 " + what + ".",
                null, null, LINK_MINE, null, actor.getName());
    }

    /**
     * 사용자 12-11 — 시연 자동 승인도 실제 승인과 같은 '결재결과' 쪽지를 요청자에게 보낸다. 보낸 사람 = 대신 처리된 결재자(ACTED_BY 와 같다).
     * 팀장이 직접 승인한 것으로 읽히지 않게 시연 표시를 남긴다 — 제목 머리에 이미 있으면 그대로, 없으면(동의형) 끝에 붙인다.
     */
    private void notifyAutoResult(ApprovalRequest r, SysUser requester, SysUser approver) {
        String t = r.getTitle();
        boolean marked = t != null && t.startsWith(TargetChangeService.AUTO_TITLE_PREFIX);
        notifyResult(r, requester, approver,
                "승인되어 반영되었습니다" + (marked ? "" : "(" + TargetChangeService.AUTO_LABEL + ")"));
    }

    // ── 조회 ───────────────────────────────────────────────────────────

    /**
     * 내 권한 현황 — 권한 신청 화면이 "지금 무엇을 갖고 있는지"를 보여 주는 데 쓴다.
     * {@code /sysadmin/perms/{emp}} 는 관리자 전용이라 일반 사용자는 못 부른다. 이쪽은 <b>호출자 본인 것만</b> 준다
     * (사번을 받지 않는다 — 다른 사람의 권한을 볼 길이 없다).
     * {@code can_approve} : 결재함의 결재 권한이 있는지 — 화면이 '받은 결재' 안내를 고르는 데 쓴다.
     * {@code rank_can_approve} : 직급상 팀장 이상인가({@link Ranks#isApproverRank}) — 메뉴 권한(can_approve)과
     * 별개이며 그 값을 바꾸지 않는다. 실제 승인 허용은 여전히 {@link Ranks#mayApprove}·{@link Ranks#mayDecide}·eligibility 가 정한다.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> myPerms(Actor actor) {
        SysUser me = callers.require(actor);
        List<PermissionService.Row> rows = permissions.effective(me.getEmpNo());
        boolean canApprove = false;
        for (PermissionService.Row r : rows) {
            if ("approvals".equals(r.getMenuKey()) && r.isApprove()) {
                canApprove = true;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("emp_no", me.getEmpNo());
        m.put("name", me.getName());
        m.put("role", me.getRole());
        m.put("position_title", me.getPositionTitle());
        // 지금 상신하면 첫 번째로 받는 상위 결재자(지정·자동 모두 반영). 결재자가 잘못 지정돼(직급이 같거나 낮음·
        // 비활성) 있어도 내 권한 화면 전체가 400으로 깨지지 않게 상위 결재자만 비운다 — 상신 때는 여전히 막힌다.
        SysUser line;
        try {
            line = lineApprover(me);
        } catch (ApiException e) {
            line = null;
        }
        m.put("approver_emp_no", line == null ? null : line.getEmpNo());
        m.put("approver_name", line == null ? null : line.getName());
        m.put("can_approve", canApprove);
        m.put("rank_can_approve", Ranks.isApproverRank(me));
        m.put("menus", rows);
        return m;
    }

    /** {@code box}: mine(내가 올린 것) · inbox(내가 결재할 것, 대결 포함) · all(관리자 전용, 담당자 변경 제외, 최근 200건). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String box, Actor actor) {
        SysUser me = callers.require(actor);
        List<ApprovalRequest> rows = new ArrayList<>();
        if ("mine".equals(box)) {
            rows = requests.selectByRequester(me.getEmpNo());
        } else if ("inbox".equals(box)) {
            for (ApprovalRequest r : requests.selectPending()) {
                SysUser q = users.selectByEmpNo(r.getRequesterEmpNo());
                if (eligibility(me, q, current(requests.selectSteps(r.getReqId()), r), r) != null
                        || (ApprovalTypes.TARGET_CHANGE.equals(r.getReqType()) && headOverride(me, q))) {
                    rows.add(r);   // 영업부장은 결재선 밖 목표 변경 요청도 받은 결재함에서 본다(반려·취소용)
                }
            }
        } else if ("all".equals(box)) {
            if (!permissions.canAdmin(me.getEmpNo())) {
                throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
            }
            rows = new ArrayList<>();
            for (ApprovalRequest x : requests.selectAll()) {
                if (!ApprovalTypes.isTeamInternal(x.getReqType())) {   // 영업팀 내부 정보 — 관리자 전체 목록에서 제외(mine·inbox 는 유지, S7)
                    rows.add(x);
                }
            }
            if (rows.size() > 200) {
                rows = rows.subList(0, 200);
            }
        } else {
            throw new ApiException(400, "box 는 mine · inbox · all 중 하나여야 합니다.");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (ApprovalRequest r : rows) {
            out.add(view(r, me));
        }
        return out;
    }

    // ── 내부 ───────────────────────────────────────────────────────────

    private ApprovalRequest require(Long id) {
        ApprovalRequest r = id == null ? null : requests.selectById(id);
        if (r == null) {
            throw new ApiException(404, "결재 요청을 찾을 수 없습니다.");
        }
        return r;
    }

    /**
     * NEXT 172 — 결재 행위의 건 선잠금. 잠금 순서 하나: 건(BID_PREP) → 배정 머리(BID_ASSIGN_CASE) → 결재 행 → 자료·작업 행.
     * 결재 행(updateStep·skipRest·updateRequest)을 건드리기 전에 부르고, 잠갔으면 요청을 다시 읽어 돌려준다. 건이 없는 유형(PERM_REQUEST·TARGET_CHANGE)은 그대로.
     */
    private ApprovalRequest lockCaseFirst(Long id, ApprovalRequest r) {
        String t = r.getReqType();
        if (ApprovalTypes.CONSENT.contains(t)) {
            proposals.lockCaseOf(id);                                   // 092
        } else if (ApprovalTypes.isPrep(t) || ApprovalTypes.ASSIGNEE_CHANGE.equals(t)) {
            submits.lockCaseOf(r);                                      // LEAD 2종 + BID_OPEN·PREP_APPROVAL(F3) + 담당자 변경
        } else if (ApprovalTypes.BOARD_SUBMIT.equals(t)) {
            materials.lockCaseForApproval(readPayloadMaterialId(r));    // 자료의 건 → 배정 머리
        } else {
            return r;
        }
        return require(id);
    }

    private static ApprovalStep step(int no, String kind, String approver) {
        ApprovalStep s = new ApprovalStep();
        s.setStepNo(no);
        s.setKind(kind);
        s.setApproverEmpNo(approver);
        s.setStatus("PENDING");
        return s;
    }

    private static ApprovalStep current(List<ApprovalStep> steps, ApprovalRequest r) {
        for (ApprovalStep s : steps) {
            if (s.getStepNo() == r.getCurrentStep()) {
                return s;
            }
        }
        throw new ApiException(500, "결재 단계 정보가 맞지 않습니다.");
    }

    /** 상신자의 상위 결재자(활성·상신자보다 엄격히 높은 직급). 최상위(대표급)면 null, 정해지지 않았으면 400. */
    private SysUser lineApprover(SysUser requester) {
        if (org.enabled() && ApproverRules.isLineTop(requester)) {
            return null;   // Q5 — 켜짐: 부장·임원 상신은 상위 결재 없이(결재는 부장에서 끝)
        }
        String emp = requester.getApproverEmpNo();
        if (emp == null) {
            if (ApproverRules.level(requester) >= 3) {
                return null;
            }
            throw new ApiException(400, "상위 결재자가 정해지지 않았습니다 — 시스템 관리자에게 지정을 요청하세요.");
        }
        SysUser a = users.selectByEmpNo(emp);
        if (a == null || !"ACTIVE".equals(a.getStatus())) {
            throw new ApiException(400, "상위 결재자가 사용 중이 아닙니다 — 시스템 관리자에게 재지정을 요청하세요.");
        }
        if (Teams.EXEC_ROLE.equals(a.getRole() == null ? "" : a.getRole().trim())) {
            throw new ApiException(400, "지정된 상위 결재자는 결재하지 않는 계정(임원)입니다 — 시스템 관리자에게 재지정을 요청하세요.");
        }
        if (!Ranks.mayApprove(requester, a)) {
            throw new ApiException(400, "결재자는 상신자보다 직급이 높아야 합니다 — 지정된 상위 결재자의 직급이 같거나 낮습니다. "
                    + "시스템 관리자에게 재지정을 요청하세요.");
        }
        return a;
    }

    /**
     * 이 사람이 이 단계를 처리할 수 있는가. {@code "SELF"}(결재자 본인·관리자 확인) · {@code "DEPUTY"}(대결) ·
     * {@code null}(불가). 결재자 본인은 상신자보다 직급이 엄격히 높아야 하고({@link Ranks#mayApprove}),
     * 대결자는 같은 직급까지 허용한다({@link Ranks#mayDecide}).
     */
    private String eligibility(SysUser me, SysUser requester, ApprovalStep step, ApprovalRequest r) {
        String reqType = r.getReqType();
        if (me.getEmpNo().equals(requester.getEmpNo())) {
            return null;
        }
        if (Teams.EXEC_ROLE.equals(me.getRole() == null ? "" : me.getRole().trim())) {
            return null;   // 임원은 결재·대결 불가(Q5, M8) — 스위치와 무관
        }
        if ("ADMIN".equals(step.getKind())) {
            return permissions.canAdmin(me.getEmpNo()) ? "SELF" : null;
        }
        if (ApprovalTypes.CONSENT.contains(reqType)) {   // 092 동의형 — 직급·대결·관리자 규칙 없이 지정 결재자 본인만(요청자·임원 거부는 위에서 이미 걸렀다)
            return me.getEmpNo().equals(step.getApproverEmpNo()) ? "SELF" : null;
        }
        String how;
        if (me.getEmpNo().equals(step.getApproverEmpNo())) {
            how = Ranks.mayApprove(requester, me) ? "SELF" : null;
        } else if (ApprovalTypes.LEAD_DEPUTY_ONLY.contains(reqType)) {   // 개설 신청: 팀장이 등록한 같은 팀 수석차장만(사용자 11-23 밤) — 직급은 원 결재자 기준
            how = prep.mayDeputizeOpen(r, requester, me, step.getApproverEmpNo()) ? "DEPUTY" : null;
        } else if (ApprovalTypes.NO_PROXY.contains(reqType)) {      // 담당자 변경 등은 결재자 본인만(대결 불가)
            how = null;
        } else {
            how = Ranks.mayDecide(requester, me)
                    && deputies.principalsOf(me.getEmpNo(), Times.todayKst()).contains(step.getApproverEmpNo())
                    ? "DEPUTY" : null;
        }
        // 관리자 확인을 상위 결재자 결재로 갈음한 권한 신청: 결재하는 사람(본인·대결자)이 지금도 관리자여야 한다.
        if (how != null && adminByLine(r) && !permissions.canAdmin(me.getEmpNo())) {
            return null;
        }
        return how;
    }

    /** 결재선 밖 부장 반려·취소·결재함 노출 — 켜짐이면 자기 부서 요청자만(security H1). 꺼짐은 옛 규칙 그대로. */
    private boolean headOverride(SysUser me, SysUser requester) {
        return TargetChangeService.headOverride(me, requester) && org.headCovers(me, requester);
    }

    private static final String IT_TEAM = "전산";

    private static List<String> textsOf(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            out.add(n.asText());
        }
        return out;
    }

    /** 상신 때 전산팀장이 관리자여서 ADMIN 단계를 붙이지 않은 권한 신청인가(payload 는 서버가 만든 값만 담는다). */
    private static boolean adminByLine(ApprovalRequest r) {
        return ApprovalTypes.PERM_REQUEST.equals(r.getReqType())
                && read(r.getPayload()).path("admin_by_line").asBoolean(false);
    }

    /** 상태 전이 문장이 정확히 1행이 아니면 그 사이 다른 결재·취소가 먼저 끝난 것 — 409 로 끝내 트랜잭션 전체를 되돌린다. */
    private static void requireOne(int rows) {
        if (rows != 1) {
            throw new ApiException(409, "이미 처리된 요청입니다.");
        }
    }

    private void skipRest(List<ApprovalStep> steps, ApprovalStep after, String now) {
        for (ApprovalStep s : steps) {
            if ("PENDING".equals(s.getStatus()) && (after == null || s.getStepNo() > after.getStepNo())) {
                requests.updateStep(s.getStepId(), "SKIPPED", null, 0, null, now);   // 0행이어도 무시 — 요청 갱신(requireOne)이 판정한다
            }
        }
    }

    /** 최종 승인 후처리. 권한 신청이면 신청한 사용자의 권한을 반영하고 변경 이력에 요청 번호를 남긴다. */
    private String applyApproved(ApprovalRequest r, SysUser decider, Actor actor, BoardUiIds.Ui prepUi) {
        if (ApprovalTypes.ASSIGNEE_CHANGE.equals(r.getReqType())) {
            String note = assignments.applyChange(r, decider, actor, prepUi);
            // 사용자 12-08 — 결재 승인으로 반영되면 들어온 사람·빠진 사람에게 알린다. 시연 건너뛰기(salesChangeAfterDraft)도 같은 쪽지를 보낸다(12-11, 12-07 '쪽지 없음' 폐기)
            JsonNode p = read(r.getPayload());
            prep.notifyAssigneeApplied(p.path("bid_case_id").asText(""), textsOf(p.path("add_emp_nos")),
                    textsOf(p.path("remove_emp_nos")), decider);
            return note;
        }
        if (ApprovalTypes.BOARD_SUBMIT.equals(r.getReqType())) {
            return materials.applyConfirm(r, decider, actor);
        }
        if (ApprovalTypes.BID_OPEN.equals(r.getReqType())) {
            return prep.applyOpen(r, decider, actor);
        }
        if (ApprovalTypes.PREP_APPROVAL.equals(r.getReqType())) {
            return prep.applyPlanApproval(r, decider, actor);
        }
        if (ApprovalTypes.PREP_LEAD_CHECK.equals(r.getReqType())) {
            return submits.apply(r, decider, actor, prepUi, false);   // 12-07 — 역할·담당·상태·빠진 과정 재확인 후 제출 완료(어긋나면 승인째 롤백)
        }
        if (ApprovalTypes.PREP_LEAD_REOPEN.equals(r.getReqType())) {
            return submits.applyReopen(r, decider, actor, prepUi, false);   // 12-07 — 역할·담당·상태·개정 재확인 후 제출 확인 해제(어긋나면 승인째 롤백)
        }
        if (ApprovalTypes.TARGET_CHANGE.equals(r.getReqType())) {
            return targetChanges.apply(r, decider, actor, prepUi);   // 반영 행 화면·버튼 = 결재 화면(PrepUiIds), 수정자 = 결재자
        }
        if (ApprovalTypes.PROPOSAL_TEAM_CHANGE.equals(r.getReqType())) {
            return proposals.applyTeamConsent(r, decider, actor, prepUi);   // 12-08 — 구성·결재자 재확인 뒤 해제·추가·TASKS 맞추기(어긋나면 409 로 승인째 롤백)
        }
        if (ApprovalTypes.CONSENT.contains(r.getReqType())) {
            return proposals.applyConsent(r, decider, actor, prepUi);   // 092 — 상태·결재자·대상·요청자·상한 재확인 후 배정 반영 / 열람 허가(어긋나면 409 로 승인째 롤백)
        }
        if (!ApprovalTypes.PERM_REQUEST.equals(r.getReqType())) {
            return null;
        }
        JsonNode payload = read(r.getPayload());
        List<SysAdminIn.Perm> changes = new ArrayList<>();
        for (JsonNode c : payload.path("changes")) {
            SysAdminIn.Perm p = new SysAdminIn.Perm();
            p.setMenu(c.path("menu").asText());
            p.setView(c.path("view").asBoolean());
            p.setWrite(c.path("write").asBoolean());
            p.setEdit(c.path("edit").asBoolean());
            p.setApprove(c.path("approve").asBoolean());
            changes.add(p);
        }
        // 증적: 실제 결재자(actor — 검증 여부 포함)·화면·버튼을 그대로 넘긴다(security 하-2). 결재자≠상신자는 eligibility 가 보장(SelfChange 에 걸리지 않음).
        int saved = permissions.save(r.getRequesterEmpNo(), changes, actor, prepUi);
        changeLog.insert(PermChangeRows.of(actor, prepUi, r.getRequesterEmpNo(), "approval:REQUEST",
                null, "#" + r.getReqId(), Times.nowIso()));
        return "권한 반영: " + saved + "개 메뉴";
    }

    /** 결재 요청 payload 의 material_id(문자열). 없거나 숫자가 아니면 빈 문자열(→ 후처리가 409). */
    private String readPayloadMaterialId(ApprovalRequest r) {
        return read(r.getPayload()).path("material_id").asText("");
    }

    /** 사전준비 결재 요청 payload 의 bid_case_id. 없으면 빈 문자열(후크가 아무것도 하지 않는다). */
    private String readPayloadBid(ApprovalRequest r) {
        return read(r.getPayload()).path("bid_case_id").asText("");
    }

    /** 사전준비 결재의 성공 줄(OK) — 호출 트랜잭션 안에서 쓴다(REQUIRES_NEW 아님). bid 가 비면(사전준비 아님) 아무것도 하지 않는다. 의견·사유는 기록하지 않는다. */
    private void auditPrep(ApprovalRequest r, String bid, String verb, String before, Actor actor, BoardUiIds.Ui ui) {
        if (bid == null || bid.isEmpty()) {
            return;
        }
        String action = PrepAudit.approvalAction(r.getReqType(), verb);
        try {
            prepAudit.record(bid, action, "OK", before, null, actor, ui == null ? BoardUiIds.unknown() : ui);
        } catch (RuntimeException e) {
            // 결재와 같은 트랜잭션이라 예외가 올라가면 결재도 되돌아간다(의도) — 로그만 더한다(사번·메시지·스택 없음).
            String key = bid.matches("[A-Za-z0-9._-]{1,64}") ? bid : "NONE";
            LOG.error("사전준비 성공 감사를 남기지 못했다(응답 500, 결재 롤백): action={} case={} cause={}",
                    action, key, e.getClass().getSimpleName());
            throw e;
        }
    }

    /** 감사용 — 사전준비 결재 요청이 가리키는 건과 지금 상태. */
    public static final class PrepRef {
        private final String reqType;
        private final String bidCaseId;
        private final String stateCd;

        PrepRef(String reqType, String bidCaseId, String stateCd) {
            this.reqType = reqType;
            this.bidCaseId = bidCaseId;
            this.stateCd = stateCd;
        }

        public String getReqType() { return reqType; }
        public String getBidCaseId() { return bidCaseId; }
        public String getStateCd() { return stateCd; }
    }

    /**
     * 컨트롤러의 실패 감사용 — 결재 요청이 사전준비 유형(BID_OPEN·PREP_APPROVAL)이면 그 건과 지금 상태, 아니면(없음·다른 유형·payload 불량) null.
     * 응답에는 쓰지 않는다. 서비스 트랜잭션이 롤백된 뒤 부르므로 상태는 행위 직전 값이다.
     */
    @Transactional(readOnly = true)
    public PrepRef prepRefOf(Long id) {
        ApprovalRequest r = id == null ? null : requests.selectById(id);
        if (r == null || !ApprovalTypes.isPrep(r.getReqType())) {
            return null;
        }
        String bid;
        try {
            bid = readPayloadBid(r);
        } catch (ApiException e) {
            return null;   // 감사 조회가 원래 오류를 덮지 않게
        }
        return bid.isEmpty() ? null : new PrepRef(r.getReqType(), bid, prep.stateOf(bid));
    }

    private static String nameOrEmpty(String s) {
        return s == null ? "" : s;
    }

    private static boolean knownMenu(String key) {
        for (MenuDefinition m : Menus.MENUS) {
            if (m.getKey().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private static String write(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (IOException e) {
            throw new ApiException(500, "요청 내용을 저장할 수 없습니다.");
        }
    }

    private static JsonNode read(String s) {
        try {
            return JSON.readTree(s == null ? "{}" : s);
        } catch (IOException e) {
            throw new ApiException(500, "요청 내용을 읽을 수 없습니다.");
        }
    }

    /** 담당자 변경 요청의 추가·해제 대상 — 사번·이름·직위만. */
    private List<Map<String, Object>> peopleOf(JsonNode payload) {
        List<Map<String, Object>> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String key : new String[]{"add_emp_nos", "remove_emp_nos"}) {
            for (JsonNode n : payload.path(key)) {
                String emp = n.asText();
                SysUser u = seen.add(emp) ? users.selectByEmpNo(emp) : null;
                if (u != null) {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("emp_no", u.getEmpNo());
                    p.put("name", u.getName());
                    p.put("position_title", u.getPositionTitle());
                    out.add(p);
                }
            }
        }
        return out;
    }

    private String nameOf(String emp) {
        SysUser u = emp == null ? null : users.selectByEmpNo(emp);
        return u == null ? null : u.getName();
    }

    private Map<String, Object> view(ApprovalRequest r, SysUser me) {
        Map<String, Object> m = new LinkedHashMap<>();
        SysUser requester = users.selectByEmpNo(r.getRequesterEmpNo());
        ApprovalTypes.Type type = ApprovalTypes.find(r.getReqType());
        List<ApprovalStep> steps = requests.selectSteps(r.getReqId());
        m.put("req_id", r.getReqId());
        m.put("req_type", r.getReqType());
        m.put("type_label", type == null ? r.getReqType() : type.getLabel());
        m.put("title", r.getTitle());
        m.put("status", r.getStatus());
        m.put("current_step", r.getCurrentStep());
        m.put("requester_emp_no", r.getRequesterEmpNo());
        m.put("requester_name", requester == null ? null : requester.getName());
        m.put("requester_position", requester == null ? null : requester.getPositionTitle());
        m.put("created_at", r.getCreatedAt());
        m.put("decided_at", r.getDecidedAt());
        m.put("result_note", r.getResultNote());
        m.put("payload", read(r.getPayload()));
        if (ApprovalTypes.ASSIGNEE_CHANGE.equals(r.getReqType()) || ApprovalTypes.PROPOSAL_TEAM_CHANGE.equals(r.getReqType())) {
            m.put("people", peopleOf(read(r.getPayload())));   // 카드가 사번 대신 이름·직위를 보이게(담당 변경 두 유형만)
        } else if (ApprovalTypes.BID_OPEN.equals(r.getReqType())) {
            m.put("nominees", prep.nomineesOf(r.getPayload()));   // 개설 신청 카드: 지명자 이름·직위(의견은 payload.comment)
        }
        boolean auto = false;
        if (ApprovalTypes.TARGET_CHANGE.equals(r.getReqType())) {
            // 140 C3'-2 K9 — '관심 건이 함께 넘어옴' 안내는 결재 신청자 본인·결재 중일 때만(결재자·부장 결재함·끝난 뒤에는 null)
            boolean ownPending = me != null && me.getEmpNo() != null && me.getEmpNo().equals(r.getRequesterEmpNo()) && "PENDING".equals(r.getStatus());
            m.put("target_items", targetChanges.itemsOf(r.getReqId(), ownPending));   // 기관·동작·이전→이후(사번 없음). 사유 = payload.reason
            auto = "APPROVED".equals(r.getStatus()) && targetChanges.autoApproved(r.getReqId());
            m.put("auto_approved", auto);   // NEXT 140 — 이 유형에만 키를 싣는다(다른 유형 응답 모양 그대로)
        } else if (ApprovalTypes.CONSENT.contains(r.getReqType())) {
            m.put("proposal_req", proposals.viewOf(r.getReqId()));   // 092 — 종류·구간·대상 이름·상태(사번 없음)
            auto = "APPROVED".equals(r.getStatus()) && proposals.autoApproved(r.getReqId());
            m.put("auto_approved", auto);
        } else if (ApprovalTypes.LEAD.contains(r.getReqType())) {
            auto = "APPROVED".equals(r.getStatus()) && PrepSubmitService.autoApproved(r);   // 제목 머리(서버만 씀)
            m.put("auto_approved", auto);
        }
        List<Map<String, Object>> sv = new ArrayList<>();
        for (ApprovalStep s : steps) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("step_no", s.getStepNo());
            x.put("kind", s.getKind());
            x.put("approver_emp_no", s.getApproverEmpNo());
            String an = "ADMIN".equals(s.getKind()) ? "시스템 관리자" : nameOf(s.getApproverEmpNo());
            boolean autoStep = auto && "APPROVED".equals(s.getStatus());
            x.put("approver_name", autoStep ? (an == null ? "" : an) + " · " + TargetChangeService.AUTO_LABEL : an);   // 옛 화면 칩에서도 '팀장 승인'으로 읽히지 않게
            if (autoStep) x.put("auto_approved", true);
            x.put("status", s.getStatus());
            x.put("acted_by", s.getActedBy());
            x.put("acted_by_name", nameOf(s.getActedBy()));
            x.put("acted_as_deputy", s.getActedAsDeputy() == 1);
            x.put("comment", s.getCommentText());
            x.put("acted_at", s.getActedAt());
            sv.add(x);
        }
        m.put("steps", sv);
        boolean pending = "PENDING".equals(r.getStatus());
        String how = pending && requester != null
                ? eligibility(me, requester, current(steps, r), r) : null;
        m.put("can_decide", how != null && (!ApprovalTypes.LEAD.contains(r.getReqType()) || submits.mayDecide(me, r)));   // L4 — 승인 가능(역할 판정 포함)
        m.put("can_reject", how != null);   // 서버는 결재선 자격(eligibility)만 있으면 반려를 허용한다(승인과 달리 mayDecide 를 보지 않는다) — 반려 단추는 이 키로
        m.put("acting_as_deputy", "DEPUTY".equals(how));
        boolean teamInternal = ApprovalTypes.isTeamInternal(r.getReqType());   // S7
        boolean head = pending && ApprovalTypes.TARGET_CHANGE.equals(r.getReqType()) && headOverride(me, requester);
        m.put("can_cancel", pending && (r.getRequesterEmpNo().equals(me.getEmpNo()) || head
                || (!teamInternal && permissions.canAdmin(me.getEmpNo()))));
        m.put("can_head_reject", head && how == null);   // 결재선 밖 영업부장 — 반려만(승인 불가)
        return m;
    }
}
