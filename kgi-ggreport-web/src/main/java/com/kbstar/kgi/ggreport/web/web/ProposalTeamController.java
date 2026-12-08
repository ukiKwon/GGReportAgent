package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ProposalTeamIn;
import com.kbstar.kgi.ggreport.web.service.ApprovalRequestService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.ProposalTeamService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.ProposalTeamUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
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
 * 제안팀 구성·배정(사용자 12-08). 호출자 확인 = MenuGuard.requireActiveUser(401/403 DENIED). 서비스 403 은 DENIED, 실패(400·403·404·409)는 사전준비 감사(사번·사유·본문 없음).
 * 접근 이력 DETAIL 에는 건 번호·부서 코드·결과 모드·건수만. ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다 — 사칭 방지가 아니다.
 */
@RestController
public class ProposalTeamController {

    private static final Logger LOG = LoggerFactory.getLogger(ProposalTeamController.class);

    private final ProposalTeamService team;
    private final ApprovalRequestService approvals;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public ProposalTeamController(ProposalTeamService team, ApprovalRequestService approvals, PrepAudit audit, MenuGuard guard) {
        this.team = team;
        this.approvals = approvals;
        this.audit = audit;
        this.guard = guard;
    }

    @GetMapping("/proposal-teams")
    public Map<String, Object> list(HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireActiveUser(req);
        res.setHeader("Cache-Control", "no-store");
        Map<String, Object> out = run(req, null, ProposalTeamService.ACT_LIST, ProposalTeamUiIds.of(req, ProposalTeamUiIds.BUTTON_LIST),
                () -> team.list(me));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal team list n=" + ((List<?>) out.get("items")).size());
        return out;
    }

    @GetMapping("/bidcases/{bidCaseId}/proposal-team")
    public Map<String, Object> detail(@PathVariable String bidCaseId, HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireActiveUser(req);
        res.setHeader("Cache-Control", "no-store");
        Map<String, Object> out = run(req, bidCaseId, ProposalTeamService.ACT_VIEW, ProposalTeamUiIds.of(req, ProposalTeamUiIds.BUTTON_VIEW),
                () -> team.detail(me, bidCaseId));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal team case=" + bidCaseId + " code=" + ProposalTeamService.ACT_VIEW);
        return out;
    }

    @GetMapping("/bidcases/{bidCaseId}/proposal-team/history")
    public Map<String, Object> history(@PathVariable String bidCaseId, HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireActiveUser(req);
        res.setHeader("Cache-Control", "no-store");
        Map<String, Object> out = run(req, bidCaseId, ProposalTeamService.ACT_HISTORY, ProposalTeamUiIds.of(req, ProposalTeamUiIds.BUTTON_HISTORY),
                () -> team.history(me, bidCaseId));
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal team case=" + bidCaseId + " code=" + ProposalTeamService.ACT_HISTORY);
        return out;
    }

    @PostMapping("/bidcases/{bidCaseId}/proposal-team/changes")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> change(@PathVariable String bidCaseId, @RequestBody(required = false) ProposalTeamIn body, HttpServletRequest req) {
        guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ProposalTeamUiIds.of(req, ProposalTeamUiIds.BUTTON_CHANGE);
        ProposalTeamIn in = body == null ? new ProposalTeamIn() : body;
        Map<String, Object> out = run(req, bidCaseId, ProposalTeamService.ACT_CHANGE, ui,
                () -> approvals.submitTeamChange(bidCaseId, in, actor, ui));
        String dept = in.getDeptCd() == null ? "" : in.getDeptCd().trim();
        req.setAttribute(AccessLogInterceptor.DETAIL, "proposal team case=" + bidCaseId + " dept=" + (dept.matches("SALES|IT|DS") ? dept : "?")
                + " mode=" + out.get("mode"));
        return out;
    }

    /** ProposalAssignController.run 과 같은 틀 — 실패 감사(쓰기 실패해도 원래 응답 유지), 403 은 DENIED 접근 이력. */
    private <T> T run(HttpServletRequest req, String bid, String action, BoardUiIds.Ui ui, Supplier<T> call) {
        try {
            return call.get();
        } catch (ApiException e) {
            int st = e.getStatus();
            try {
                audit.record(bid != null && bid.matches("[A-Za-z0-9._-]{1,64}") ? bid : "NONE", action, PrepAudit.outcomeOf(st), "NONE", null,
                        Actor.of(req), ui);
            } catch (RuntimeException ex) {
                LOG.warn("proposal team audit write failed: action={} status={} cause={}", action, st, ex.getClass().getSimpleName());
            }
            if (st == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        }
    }
}
