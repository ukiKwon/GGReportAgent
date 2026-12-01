package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepPlanIn;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepPlanService;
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

/**
 * 단계 목표일·고비 예정일(NEXT 129 ①, 077) — PUT 저장(담당 영업만)·GET 상세 읽기. 감사(BID_PREP_ACT): SCHED_SET·SCHED_SAME·SCHED_VIEW,
 * TASK_CD TG_·EV_ + 단계. 날짜 값·이름은 감사·접근 이력에 넣지 않는다. 응답은 사람마다 다르므로 no-store(security S4).
 * ⚠️ @Transactional 금지 — PrepBoardController.check 와 같은 이유(건 행 잠금 뒤 첫 SELECT 가 읽기 시점, 실패 감사는 따로 커밋).
 * ⚠️ 사번·화면·버튼은 자기신고다.
 */
@RestController
public class PrepPlanController {
    private static final Logger LOG = LoggerFactory.getLogger(PrepPlanController.class);
    private static final String NO_CASE = "NONE";

    private final PrepPlanService plans;
    private final PrepService prep;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public PrepPlanController(PrepPlanService plans, PrepService prep, PrepAudit audit, MenuGuard guard) {
        this.plans = plans; this.prep = prep; this.audit = audit; this.guard = guard;
    }

    @PutMapping("/bidcases/{bidCaseId}/prep/plan-dates/{stepCd}")
    public ResponseEntity<Map<String, Object>> save(@PathVariable String bidCaseId, @PathVariable String stepCd,
                                                    @RequestBody(required = false) PrepPlanIn body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forPlan(req, PrepUiIds.PLAN_SET);
        String bid = caseKey(bidCaseId);
        String task = PrepPlanService.taskTag(stepCd);   // 모르는 단계는 NULL(원문 저장 안 함)
        SysUser me;
        try { me = guard.requireActiveUser(req); }
        catch (ApiException e) { if (e.getStatus() == 403) { fail(bid, PrepPlanService.ACT_SET, "DENIED", null, task, actor, ui); } throw e; }
        String before;
        try { before = NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bidCaseId); }
        catch (RuntimeException e) { fail(bid, PrepPlanService.ACT_SET, "ERROR", NO_CASE, task, actor, ui); throw e; }
        Map<String, Object> out;
        try { out = plans.save(me, actor, ui, bidCaseId, stepCd, body); }
        catch (ApiException e) {
            if (e.getStatus() != 401) { fail(bid, PrepPlanService.ACT_SET, PrepAudit.outcomeOf(e.getStatus()), before, task, actor, ui); }
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("단계 날짜 저장 실패(응답 500): case={} cause={}", bid, e.getClass().getSimpleName());
            fail(bid, PrepPlanService.ACT_SET, "ERROR", before, task, actor, ui);
            throw e;
        }
        boolean saved = Boolean.TRUE.equals(out.get("saved"));
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " state=" + before
                + " code=" + (saved ? PrepPlanService.ACT_SET : PrepPlanService.ACT_SAME) + " step=" + (task == null ? "-" : task));
        return noStore(out);
    }

    @GetMapping("/bidcases/{bidCaseId}/prep/plan-dates")
    public ResponseEntity<Map<String, Object>> view(@PathVariable String bidCaseId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forPlan(req, PrepUiIds.PLAN_OPEN);
        String bid = caseKey(bidCaseId);
        SysUser me;
        try { me = guard.requireActiveUser(req); }
        catch (ApiException e) { if (e.getStatus() == 403) { fail(bid, PrepPlanService.ACT_VIEW, "DENIED", null, null, actor, ui); } throw e; }
        Map<String, Object> out;
        try { out = plans.view(me, bidCaseId); }
        catch (ApiException e) { fail(bid, PrepPlanService.ACT_VIEW, PrepAudit.outcomeOf(e.getStatus()), null, null, actor, ui); throw e; }
        try { audit.record(bid, PrepPlanService.ACT_VIEW, "OK", (String) out.get("state_cd"), null, actor, ui); }
        catch (RuntimeException e) { fail(bid, PrepPlanService.ACT_VIEW, "ERROR", null, null, actor, ui); throw e; }   // 성공 줄 실패 = 500(NEXT 70)
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " code=" + PrepPlanService.ACT_VIEW);
        return noStore(out);
    }

    private static ResponseEntity<Map<String, Object>> noStore(Map<String, Object> out) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(out);
    }

    /** 실패 시도 — 따로 커밋. 기록 실패가 원래 응답을 덮지 않는다(예외 종류만 로그). */
    private void fail(String bid, String action, String outcome, String before, String task, Actor actor, BoardUiIds.Ui ui) {
        try {
            String st = before != null ? before : NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bid);
            audit.record(bid, action, outcome, st, task, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("단계 날짜 실패 감사를 남기지 못했다: action={} outcome={} cause={}", action, outcome, ex.getClass().getSimpleName());
        }
    }

    private static String caseKey(String b0) {
        String b = b0 == null ? "" : b0.trim();
        return b.matches("[A-Za-z0-9._-]{1,64}") ? b : NO_CASE;
    }
}
