package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ItAssignIn;
import com.kbstar.kgi.ggreport.web.service.ItAssignService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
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
 * IT 건 배정(담당 영업이 IT 직원을 붙이고 뗀다)과 읽기 전용 '제안서 작성' 보기(조직 개편 U4). 경로는 {@code /bidcases/{id}/…}.
 *
 * <ul>
 *   <li>{@code GET /bidcases/{id}/it-assignees} — 배정 현황 + 후보(활성 영업 담당자만)</li>
 *   <li>{@code POST /bidcases/{id}/it-assignees} {@code {"emp_no": …}} — 배정, 201</li>
 *   <li>{@code DELETE /bidcases/{id}/it-assignees/{empNo}} — 해제</li>
 *   <li>{@code GET /bidcases/{id}/proposal-view} — 배정된 IT·IT 팀장·IT 부장·본부장의 읽기 전용 화면</li>
 * </ul>
 * 호출자 확인은 {@link MenuGuard#requireActiveUser}(401/403 DENIED). 서비스의 403 은 DENIED 로, 실패(400·403·404·409)는 사전준비 감사에 남긴다
 * (본문·이름·사번은 남기지 않는다). 접근 이력 DETAIL 에도 사번·이름을 넣지 않는다.
 * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다 — 사칭 방지가 아니다.
 */
@RestController
public class ItAssignController {

    private static final Logger LOG = LoggerFactory.getLogger(ItAssignController.class);

    private final ItAssignService service;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public ItAssignController(ItAssignService service, PrepAudit audit, MenuGuard guard) {
        this.service = service;
        this.audit = audit;
        this.guard = guard;
    }

    @GetMapping("/bidcases/{bidCaseId}/it-assignees")
    public Map<String, Object> list(@PathVariable String bidCaseId, HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        return run(req, bidCaseId, ItAssignService.ACT_ASSIGN, ItAssignUiIds.forAssign(req, ItAssignUiIds.BUTTON_ASSIGN),
                () -> service.list(me, bidCaseId));
    }

    @PostMapping("/bidcases/{bidCaseId}/it-assignees")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> assign(@PathVariable String bidCaseId, @RequestBody(required = false) ItAssignIn body,
                                      HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ItAssignUiIds.forAssign(req, ItAssignUiIds.BUTTON_ASSIGN);
        Map<String, Object> out = run(req, bidCaseId, ItAssignService.ACT_ASSIGN, ui,
                () -> service.assign(me, bidCaseId, body, actor, ui));
        req.setAttribute(AccessLogInterceptor.DETAIL, "it assign case=" + bidCaseId + " code=" + ItAssignService.ACT_ASSIGN);
        return out;
    }

    @DeleteMapping("/bidcases/{bidCaseId}/it-assignees/{empNo}")
    public Map<String, Object> release(@PathVariable String bidCaseId, @PathVariable String empNo, HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ItAssignUiIds.forAssign(req, ItAssignUiIds.BUTTON_RELEASE);
        Map<String, Object> out = run(req, bidCaseId, ItAssignService.ACT_RELEASE, ui,
                () -> service.release(me, bidCaseId, empNo, actor, ui));
        req.setAttribute(AccessLogInterceptor.DETAIL, "it release case=" + bidCaseId + " code=" + ItAssignService.ACT_RELEASE);
        return out;
    }

    @GetMapping("/bidcases/{bidCaseId}/proposal-view")
    public Map<String, Object> proposalView(@PathVariable String bidCaseId, HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ItAssignUiIds.forView(req);
        return run(req, bidCaseId, ItAssignService.ACT_VIEW, ui, () -> service.proposalView(me, bidCaseId, actor, ui));
    }

    /** 내가 '제안서 작성' 보기를 열 수 있는 건 목록(시작 화면). 역할 무관 로그인 사용자 — 열람 근거가 없으면 빈 목록(200). */
    @GetMapping("/me/it-cases")
    public Map<String, Object> myCases(HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireActiveUser(req);
        res.setHeader("Cache-Control", "no-store");
        Map<String, Object> out = run(req, null, ItAssignService.ACT_VIEW, ItAssignUiIds.forList(req), () -> service.myCases(me));
        req.setAttribute(AccessLogInterceptor.DETAIL, "it cases n=" + ((List<?>) out.get("items")).size());
        return out;
    }

    /**
     * 서비스의 실패를 감사에 남기고(403 은 DENIED 접근 이력도) 같은 예외를 다시 던진다. 감사 쓰기 자체가 실패해도 원래 응답은 바꾸지 않는다.
     * 성공한 읽기의 감사는 서비스가 응답 전에 쓴다(실패하면 500 — 데이터 안 나감).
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
                LOG.warn("IT audit write failed: action={} status={} cause={}", action, st, ex.getClass().getSimpleName());
            }
            if (st == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        }
    }
}
