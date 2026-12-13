package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.TodayTaskService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.TodayUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

/**
 * NEXT 186 — GET /me/today-tasks. 받는 값 없음(자기 것만). 감사(BID_PREP_ACT): 요약 TODAY_LIST(건 NONE, TASK_CD VIEW_*) + 상한 전 전체 진행 건마다 TODAY_ROW.
 * 성공 감사 실패 시 ERROR 줄을 남기고 500(데이터 안 나감). 접근 이력 DETAIL 에는 보기 코드·줄 수·시간·코드만(이름·날짜·사번 없음). no-store.
 * ⚠️ @Transactional 을 붙이지 말 것(ExecHomeController 관례). ⚠️ X-Emp-No·X-Screen-Id·X-Button-Id 는 자기신고다.
 */
@RestController
public class TodayTaskController {

    private static final Logger LOG = LoggerFactory.getLogger(TodayTaskController.class);
    private static final String NO_CASE = "NONE";

    private final TodayTaskService svc;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public TodayTaskController(TodayTaskService svc, PrepAudit audit, MenuGuard guard) {
        this.svc = svc;
        this.audit = audit;
        this.guard = guard;
    }

    @GetMapping("/me/today-tasks")
    public ResponseEntity<Map<String, Object>> today(HttpServletRequest req) {
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail("DENIED", null, Actor.of(req), TodayUiIds.of(req)); }   // 401 은 ACCESS_LOG 에만
            throw e;
        }
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = TodayUiIds.of(req);
        long t0 = System.nanoTime();
        TodayTaskService.Result r;
        try {
            r = svc.load(me);
        } catch (ApiException e) {
            fail(PrepAudit.outcomeOf(e.getStatus()), null, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("오늘 할 일 읽기 실패(응답 500): cause={}", e.getClass().getSimpleName());
            fail("ERROR", null, actor, ui);
            throw e;
        }
        try {
            audit.recordList(TodayTaskService.ACT_LIST, TodayTaskService.ACT_ROW, r.audited, r.scopeTag, actor, ui);
        } catch (RuntimeException e) {
            LOG.error("오늘 할 일 감사를 남기지 못했다(응답 500): cause={}", e.getClass().getSimpleName());
            fail("ERROR", r.scopeTag, actor, ui);
            throw e;
        }
        long ms = (System.nanoTime() - t0) / 1000000L;
        req.setAttribute(AccessLogInterceptor.DETAIL, "today-tasks view=" + r.body.get("view_cd") + " rows=" + r.rowCount()
                + " total=" + r.body.get("total") + " audited=" + r.audited.size() + " ms=" + ms + " code=" + TodayTaskService.ACT_LIST);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(r.body);
    }

    private void fail(String outcome, String tag, Actor actor, BoardUiIds.Ui ui) {
        try {
            audit.record(NO_CASE, TodayTaskService.ACT_LIST, outcome, NO_CASE, tag, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("오늘 할 일 실패 감사를 남기지 못했다: outcome={} cause={}", outcome, ex.getClass().getSimpleName());
        }
    }
}
