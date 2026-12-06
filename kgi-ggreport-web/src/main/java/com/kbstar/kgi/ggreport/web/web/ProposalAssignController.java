package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ProposalReqIn;
import com.kbstar.kgi.ggreport.web.service.ApprovalRequestService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.ProposalAssignService;
import com.kbstar.kgi.ggreport.web.service.ProposalWorkspaceService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.ItAssignUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 제안서 담당자 배정(결재형)·구간 열람 요청(092, 사용자 12-07) — 1단계 끝점. 경로는 {@code /bidcases/{id}/…}.
 *
 * <ul>
 *   <li>{@code GET /bidcases/{id}/proposal-assignees} — 현황 + 후보(개설 팀 전부, 대표·본부장은 현황만, 그 밖 404)</li>
 *   <li>{@code POST /bidcases/{id}/proposal-assignees/requests} {@code {"emp_no", "reason"?, "skip_approval"?}} — 배정 요청, 201 {@code mode: APPROVAL|AUTO|DIRECT}</li>
 *   <li>{@code DELETE /bidcases/{id}/proposal-assignees/{empNo}} — 해제(개설 팀 또는 대상의 현재 팀장)</li>
 *   <li>{@code POST /bidcases/{id}/view-requests} {@code {"section_cd": "PREP|AFTER", "reason"?, "skip_approval"?}} — 구간 열람 요청, 201</li>
 * </ul>
 * 호출자 확인은 {@link MenuGuard#requireActiveUser}(401/403 DENIED). 서비스의 403 은 DENIED 로, 실패(400·403·404·409)는 사전준비 감사에 남긴다
 * (본문·이름·사번·사유는 남기지 않는다). 접근 이력 DETAIL 에도 사번·사유를 넣지 않는다. ItAssignController 와 같은 틀이다.
 * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다 — 사칭 방지가 아니다.
 */
@RestController
public class ProposalAssignController {

    private static final Logger LOG = LoggerFactory.getLogger(ProposalAssignController.class);

    private final ProposalAssignService service;
    private final ApprovalRequestService approvals;
    private final ProposalWorkspaceService workspace;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public ProposalAssignController(ProposalAssignService service, ApprovalRequestService approvals, ProposalWorkspaceService workspace,
                                    PrepAudit audit, MenuGuard guard) {
        this.service = service;
        this.approvals = approvals;
        this.workspace = workspace;
        this.audit = audit;
        this.guard = guard;
    }

    /** 2단계 — 로그인 사용자의 구간 권한. 관계없는 호출자·관심 건의 바깥 사람은 404. */
    @GetMapping("/bidcases/{bidCaseId}/access")
    public Map<String, Object> access(@PathVariable String bidCaseId, HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireActiveUser(req);
        res.setHeader("Cache-Control", "no-store");
        Map<String, Object> out = run(req, bidCaseId, ProposalWorkspaceService.ACT_ACCESS, ItAssignUiIds.forView(req),
                () -> workspace.access(me, bidCaseId));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal case=" + bidCaseId + " code=" + ProposalWorkspaceService.ACT_ACCESS);
        return out;
    }

    /** 2단계 — 제안서 담당자의 작업 공간(구간 허용 목록만). 감사 PW_VIEW 는 서비스가 응답 전에 쓴다. */
    @GetMapping("/bidcases/{bidCaseId}/proposal-workspace")
    public Map<String, Object> proposalWorkspace(@PathVariable String bidCaseId, HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireActiveUser(req);
        res.setHeader("Cache-Control", "no-store");
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ItAssignUiIds.forView(req);
        Map<String, Object> out = run(req, bidCaseId, ProposalWorkspaceService.ACT_WORKSPACE, ui,
                () -> workspace.workspace(me, bidCaseId, actor, ui));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal case=" + bidCaseId + " code=" + ProposalWorkspaceService.ACT_WORKSPACE);
        return out;
    }

    /** 2단계 — 내가 제안서 담당자인 건 목록. 담당이 없으면 빈 목록(200). 기존 /me/it-cases 는 그대로 둔다. */
    @GetMapping("/me/proposal-cases")
    public Map<String, Object> myProposalCases(HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireActiveUser(req);
        res.setHeader("Cache-Control", "no-store");
        Map<String, Object> out = run(req, null, ProposalWorkspaceService.ACT_CASES, ItAssignUiIds.forList(req), () -> workspace.myCases(me));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal cases n=" + ((List<?>) out.get("items")).size());
        return out;
    }

    @GetMapping("/bidcases/{bidCaseId}/proposal-assignees")
    public Map<String, Object> list(@PathVariable String bidCaseId, HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        return run(req, bidCaseId, ProposalAssignService.ACT_LIST,
                ItAssignUiIds.forAssign(req, ItAssignUiIds.BUTTON_PROPOSAL_REQUEST), () -> service.list(me, bidCaseId));
    }

    @PostMapping("/bidcases/{bidCaseId}/proposal-assignees/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> requestAssign(@PathVariable String bidCaseId, @RequestBody(required = false) ProposalReqIn body,
                                             HttpServletRequest req) {
        guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ItAssignUiIds.forAssign(req, ItAssignUiIds.BUTTON_PROPOSAL_REQUEST);
        Map<String, Object> out = run(req, bidCaseId, ProposalAssignService.ACT_REQUEST, ui,
                () -> approvals.submitProposalAssign(bidCaseId, body, actor, ui));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal case=" + bidCaseId + " code=" + ProposalAssignService.ACT_REQUEST);
        return out;
    }

    @DeleteMapping("/bidcases/{bidCaseId}/proposal-assignees/{empNo}")
    public Map<String, Object> release(@PathVariable String bidCaseId, @PathVariable String empNo, HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ItAssignUiIds.forAssign(req, ItAssignUiIds.BUTTON_PROPOSAL_RELEASE);
        Map<String, Object> out = run(req, bidCaseId, "PA_RELEASE", ui, () -> service.release(me, bidCaseId, empNo, actor, ui));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal case=" + bidCaseId + " code=PA_RELEASE");
        return out;
    }

    @PostMapping("/bidcases/{bidCaseId}/view-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> requestView(@PathVariable String bidCaseId, @RequestBody(required = false) ProposalReqIn body,
                                           HttpServletRequest req) {
        guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ItAssignUiIds.forAssign(req, ItAssignUiIds.BUTTON_VIEW_REQUEST);
        Map<String, Object> out = run(req, bidCaseId, ProposalAssignService.ACT_VIEW_REQUEST, ui,
                () -> approvals.submitCaseView(bidCaseId, body, actor, ui));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal case=" + bidCaseId + " code=" + ProposalAssignService.ACT_VIEW_REQUEST);
        return out;
    }

    /**
     * 서비스의 실패를 감사에 남기고(403 은 DENIED 접근 이력도) 같은 예외를 다시 던진다. 감사 쓰기 자체가 실패해도 원래 응답은 바꾸지 않는다.
     * 성공의 감사는 서비스가 같은 트랜잭션에서 쓴다.
     */
    private <T> T run(HttpServletRequest req, String bid, String action, BoardUiIds.Ui ui, Supplier<T> call) {
        try {
            return call.get();
        } catch (ApiException e) {
            int st = e.getStatus();
            try {
                audit.record(bid != null && bid.matches("[A-Za-z0-9._-]{1,64}") ? bid : "NONE", action,
                        PrepAudit.outcomeOf(st), "NONE", null, Actor.of(req), ui);
            } catch (RuntimeException ex) {
                LOG.warn("proposal audit write failed: action={} status={} cause={}", action, st, ex.getClass().getSimpleName());
            }
            if (st == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        }
    }
}
