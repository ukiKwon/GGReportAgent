package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.CalendarService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.CalendarUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

/**
 * NEXT 152 — 머리 띠 [주요 일정] 달력 읽기(GET 만, 모든 활성 사용자). 감사(BID_PREP_ACT): 요약 MAIN_CAL_LIST(건 NONE, TASK_CD CAL_{보기})
 * + 실린 결재 끝난 건(AUDIT_ROW_STATES)마다 MAIN_CAL_ROW — 누가·어느 화면·어느 버튼. 성공 감사가 실패하면 ERROR 줄을 남기고 500(데이터 안 나감).
 * 접근 이력 DETAIL 에는 줄 수·감사 수·응답 시간·보기 코드만(달·범위 쿼리값·이름·날짜 없음). 응답은 no-store.
 * ⚠️ @Transactional 금지(실패 감사 줄이 따로 커밋돼야 한다, ExecHomeController 관례). ⚠️ X-Emp-No·X-Screen-Id·X-Button-Id 는 자기신고다.
 */
@RestController
public class CalendarController {

    private static final Logger LOG = LoggerFactory.getLogger(CalendarController.class);
    private static final String NO_CASE = "NONE";

    private final CalendarService svc;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public CalendarController(CalendarService svc, PrepAudit audit, MenuGuard guard) {
        this.svc = svc;
        this.audit = audit;
        this.guard = guard;
    }

    @GetMapping("/me/calendar")
    public ResponseEntity<Map<String, Object>> calendar(@RequestParam(name = "month", required = false) String month,
                                                        @RequestParam(name = "scope", required = false) String scope,
                                                        HttpServletRequest req) {
        BoardUiIds.Ui ui = CalendarUiIds.of(req);
        SysUser me;
        try {
            me = guard.requireActiveUser(req);   // 첫 문장
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail("DENIED", null, Actor.of(req), ui); }   // 401 은 ACCESS_LOG 에만
            throw e;
        }
        Actor actor = Actor.of(req);
        long t0 = System.nanoTime();
        CalendarService.Result r;
        try {
            r = svc.load(me, month, scope);
        } catch (ApiException e) {
            fail(PrepAudit.outcomeOf(e.getStatus()), null, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("주요 일정 읽기 실패(응답 500): cause={}", e.getClass().getSimpleName());
            fail("ERROR", null, actor, ui);
            throw e;
        }
        try {
            audit.recordList(CalendarService.ACT_LIST, CalendarService.ACT_ROW, r.audited, r.scopeTag, actor, ui);
        } catch (RuntimeException e) {
            LOG.error("주요 일정 감사를 남기지 못했다(응답 500): cause={}", e.getClass().getSimpleName());
            fail("ERROR", r.scopeTag, actor, ui);
            throw e;
        }
        long ms = (System.nanoTime() - t0) / 1000000L;
        req.setAttribute(AccessLogInterceptor.DETAIL, "main-cal events=" + r.events + " deadlines=" + r.deadlines
                + " audited=" + r.audited.size() + " ms=" + ms + " view=" + r.scopeTag + " code=" + CalendarService.ACT_LIST);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(r.body);
    }

    private void fail(String outcome, String tag, Actor actor, BoardUiIds.Ui ui) {
        try {
            audit.record(NO_CASE, CalendarService.ACT_LIST, outcome, NO_CASE, tag, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("주요 일정 실패 감사를 남기지 못했다: outcome={} cause={}", outcome, ex.getClass().getSimpleName());
        }
    }
}
