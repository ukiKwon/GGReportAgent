package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepConsultIn;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepConsultService;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

/** 가격결정위원회 개최일자 구획의 협의대상. 날짜와 독립인 조회·저장 끝점. */
@RestController
public class PrepConsultController {
    private static final Logger LOG = LoggerFactory.getLogger(PrepConsultController.class);
    private static final String NONE = "NONE";
    public static final String BUTTON_VIEW = "consult_open", BUTTON_SET = "consult_set";
    private final PrepConsultService consult;
    private final PrepService prep;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public PrepConsultController(PrepConsultService consult, PrepService prep, PrepAudit audit, MenuGuard guard) {
        this.consult = consult; this.prep = prep; this.audit = audit; this.guard = guard;
    }

    @GetMapping("/bidcases/{bidCaseId}/prep/consult")
    public ResponseEntity<Map<String, Object>> view(@PathVariable String bidCaseId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forPlan(req, BUTTON_VIEW);
        String bid = caseKey(bidCaseId);
        SysUser me;
        try { me = guard.requireActiveUser(req); }
        catch (ApiException e) { if (e.getStatus() == 403) fail(bid, PrepConsultService.ACT_VIEW, "DENIED", null, actor, ui); throw e; }
        Map<String, Object> out;
        try { out = consult.view(me, bidCaseId); }
        catch (ApiException e) { fail(bid, PrepConsultService.ACT_VIEW, PrepAudit.outcomeOf(e.getStatus()), null, actor, ui); throw e; }
        try { audit.record(bid, PrepConsultService.ACT_VIEW, "OK", (String) out.get("state_cd"), PrepConsultService.TASK, actor, ui); }
        catch (RuntimeException e) { fail(bid, PrepConsultService.ACT_VIEW, "ERROR", null, actor, ui); throw e; }
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " code=" + PrepConsultService.ACT_VIEW);
        return noStore(out);
    }

    @PutMapping("/bidcases/{bidCaseId}/prep/consult")
    public ResponseEntity<Map<String, Object>> save(@PathVariable String bidCaseId,
                                                     @RequestBody(required = false) PrepConsultIn body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forPlan(req, BUTTON_SET);
        String bid = caseKey(bidCaseId);
        SysUser me;
        try { me = guard.requireActiveUser(req); }
        catch (ApiException e) { if (e.getStatus() == 403) fail(bid, PrepConsultService.ACT_SET, "DENIED", null, actor, ui); throw e; }
        String before;
        try { before = NONE.equals(bid) ? NONE : prep.stateOf(bidCaseId); }
        catch (RuntimeException e) { fail(bid, PrepConsultService.ACT_SET, "ERROR", NONE, actor, ui); throw e; }
        Map<String, Object> out;
        try { out = consult.save(me, actor, ui, bidCaseId, body); }
        catch (ApiException e) {
            if (e.getStatus() != 401) fail(bid, PrepConsultService.ACT_SET, PrepAudit.outcomeOf(e.getStatus()), before, actor, ui);
            if (e.getStatus() == 403) throw guard.denied(req, e);
            throw e;
        } catch (RuntimeException e) {
            LOG.error("협의대상 저장 실패: case={} cause={}", bid, e.getClass().getSimpleName());
            fail(bid, PrepConsultService.ACT_SET, "ERROR", before, actor, ui);
            throw e;
        }
        boolean saved = Boolean.TRUE.equals(out.get("saved"));
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " state=" + before
                + " code=" + (saved ? PrepConsultService.ACT_SET : PrepConsultService.ACT_SAME));
        return noStore(out);
    }

    private static ResponseEntity<Map<String, Object>> noStore(Map<String, Object> out) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache").body(out);
    }

    private void fail(String bid, String action, String outcome, String before, Actor actor, BoardUiIds.Ui ui) {
        try {
            String state = before != null ? before : NONE.equals(bid) ? NONE : prep.stateOf(bid);
            audit.record(bid, action, outcome, state, PrepConsultService.TASK, actor, ui);
        } catch (RuntimeException e) {
            LOG.warn("협의대상 실패 감사 기록 실패: action={} cause={}", action, e.getClass().getSimpleName());
        }
    }

    private static String caseKey(String raw) {
        String bid = raw == null ? "" : raw.trim();
        return bid.matches("[A-Za-z0-9._-]{1,64}") ? bid : NONE;
    }
}
