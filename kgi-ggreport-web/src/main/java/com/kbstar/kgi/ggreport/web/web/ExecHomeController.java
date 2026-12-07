package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.ExecHomeService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.ExecHomeUiIds;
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
 * NEXT 147 커밋 ① — 대표·본부장·영업부장 시작화면 읽기(GET 만). 감사(BID_PREP_ACT): 요약 EXEC_HOME_LIST / EXEC_EVENTS_LIST(건 NONE, TASK_CD SCOPE_{kind})
 * + 실린 결재 끝난 건(AUDIT_ROW_STATES)마다 EXEC_HOME_ROW / EXEC_EVENTS_ROW — 누가·어느 화면·어느 버튼(security F8).
 * 성공 감사가 실패하면 ERROR 줄을 남기고 500(데이터 안 나감). 거부·실패 줄은 따로 커밋.
 * 접근 이력 DETAIL 에는 줄 수·감사 수·응답 시간·코드만(쿼리값·이름·날짜 없음). 응답은 no-store.
 *
 * ⚠️ 이 컨트롤러에 @Transactional 을 붙이지 말 것(PrepBoardController 32-34 관례 — 실패 감사 줄이 서비스 롤백과 따로 커밋돼야 한다).
 * ⚠️ X-Emp-No·X-Screen-Id·X-Button-Id 는 자기신고다.
 */
@RestController
public class ExecHomeController {

    private static final Logger LOG = LoggerFactory.getLogger(ExecHomeController.class);
    private static final String NO_CASE = "NONE";

    private final ExecHomeService svc;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public ExecHomeController(ExecHomeService svc, PrepAudit audit, MenuGuard guard) {
        this.svc = svc;
        this.audit = audit;
        this.guard = guard;
    }

    @GetMapping("/exec-home/cases")
    public ResponseEntity<Map<String, Object>> cases(HttpServletRequest req) {
        return serve(req, ExecHomeService.ACT_CASES, ExecHomeService.ACT_CASES_ROW, ExecHomeUiIds.CASES, "exec-home cases",
                new Load() { public ExecHomeService.Result run(SysUser me) { return svc.cases(me); } });
    }

    @GetMapping("/exec-home/events")
    public ResponseEntity<Map<String, Object>> events(@RequestParam(name = "from", required = false) final String from,
                                                      @RequestParam(name = "to", required = false) final String to,
                                                      HttpServletRequest req) {
        return serve(req, ExecHomeService.ACT_EVENTS, ExecHomeService.ACT_EVENTS_ROW, ExecHomeUiIds.EVENTS, "exec-home events",
                new Load() { public ExecHomeService.Result run(SysUser me) { return svc.events(me, from, to); } });
    }

    private interface Load {
        ExecHomeService.Result run(SysUser me);
    }

    private ResponseEntity<Map<String, Object>> serve(HttpServletRequest req, String act, String rowAct, String endpoint, String label, Load load) {
        SysUser me;
        try {
            me = guard.requireActiveUser(req);   // security (a)·F7 — 첫 문장
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail(act, "DENIED", null, Actor.of(req), ExecHomeUiIds.of(req, endpoint)); }   // 401 은 ACCESS_LOG 에만
            throw e;
        }
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, endpoint);
        long t0 = System.nanoTime();
        ExecHomeService.Result r;
        try {
            r = load.run(me);
        } catch (ApiException e) {
            fail(act, PrepAudit.outcomeOf(e.getStatus()), null, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("임원 시작화면 읽기 실패(응답 500): code={} cause={}", act, e.getClass().getSimpleName());
            fail(act, "ERROR", null, actor, ui);
            throw e;
        }
        try {
            audit.recordList(act, rowAct, r.audited, r.scopeTag, actor, ui);
        } catch (RuntimeException e) {
            LOG.error("임원 시작화면 감사를 남기지 못했다(응답 500): code={} cause={}", act, e.getClass().getSimpleName());
            fail(act, "ERROR", r.scopeTag, actor, ui);
            throw e;
        }
        long ms = (System.nanoTime() - t0) / 1000000L;
        req.setAttribute(AccessLogInterceptor.DETAIL, label + " rows=" + r.rowCount() + " audited=" + r.audited.size() + " ms=" + ms + " code=" + act);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(r.body);
    }

    /** 실패 시도 — 따로 커밋. 기록 실패가 원래 응답을 덮지 않는다(예외 종류만 로그). */
    private void fail(String action, String outcome, String tag, Actor actor, BoardUiIds.Ui ui) {
        try {
            audit.record(NO_CASE, action, outcome, NO_CASE, tag, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("임원 시작화면 실패 감사를 남기지 못했다: action={} outcome={} cause={}", action, outcome, ex.getClass().getSimpleName());
        }
    }
}
