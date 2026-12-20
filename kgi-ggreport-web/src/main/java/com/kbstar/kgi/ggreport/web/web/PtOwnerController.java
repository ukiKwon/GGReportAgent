package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PtOwnerIn;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.service.PtOwnerService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.ExecHomeUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import javax.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 12-20 PT 담당자 — GET /bidcases/{id}/prep/pt-owners(창) · POST …/pt-owners {"emp_nos":[…]}(추가) · POST …/pt-owners/remove {"emp_no":…}(빼기).
 * 사번은 경로에 넣지 않는다(접근 이력이 경로를 남긴다). 접근 이력 DETAIL = 건 번호·인원 수·코드만. 실패(400·403·404·409)는 BID_PREP_ACT 에 남기고 403 은 DENIED.
 * 창 열기 성공도 BID_PREP_ACT 에 PT_OWNER_VIEW OK 로 남긴다(security F3 — 후보 명단은 개인정보 열람).
 * ⚠️ @Transactional 금지(실패 감사는 따로 커밋). ⚠️ X-Emp-No 자기신고.
 */
@RestController
public class PtOwnerController {
    private static final Logger LOG = LoggerFactory.getLogger(PtOwnerController.class);
    private final PtOwnerService svc;
    private final PrepService prep;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public PtOwnerController(PtOwnerService svc, PrepService prep, PrepAudit audit, MenuGuard guard) {
        this.svc = svc; this.prep = prep; this.audit = audit; this.guard = guard;
    }

    @GetMapping("/bidcases/{bidCaseId}/prep/pt-owners")
    public ResponseEntity<Map<String, Object>> view(@PathVariable String bidCaseId, HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, ExecHomeUiIds.PT_OWNER_VIEW);
        Map<String, Object> out = run(req, bidCaseId, PtOwnerService.ACT_VIEW, ui, () -> svc.view(me, bidCaseId));
        String bid = key(bidCaseId);
        audit.record(bid, PtOwnerService.ACT_VIEW, "OK", prep.stateOf(bid), "EVS_PT", actor, ui);   // F3 — 성공 열람도 감사(실패하면 500, 데이터 안 나감)
        req.setAttribute(AccessLogInterceptor.DETAIL, "pt-owner view case=" + bid
                + " n=" + ((List<?>) out.get("owners")).size() + " code=" + PtOwnerService.ACT_VIEW);
        return noStore(out);
    }

    @PostMapping("/bidcases/{bidCaseId}/prep/pt-owners")
    public ResponseEntity<Map<String, Object>> add(@PathVariable String bidCaseId, @RequestBody(required = false) PtOwnerIn body,
                                                   HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, ExecHomeUiIds.PT_OWNER_ADD);
        Map<String, Object> out = run(req, bidCaseId, PtOwnerService.ACT_ADD, ui, () -> svc.add(me, actor, ui, bidCaseId, body));
        Object n = out.get("added");
        req.setAttribute(AccessLogInterceptor.DETAIL, "pt-owner add case=" + key(bidCaseId) + " n=" + n
                + " code=" + (Integer.valueOf(0).equals(n) ? PtOwnerService.ACT_SAME : PtOwnerService.ACT_ADD));
        return noStore(out);
    }

    @PostMapping("/bidcases/{bidCaseId}/prep/pt-owners/remove")
    public ResponseEntity<Map<String, Object>> remove(@PathVariable String bidCaseId, @RequestBody(required = false) PtOwnerIn body,
                                                      HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, ExecHomeUiIds.PT_OWNER_DEL);
        Map<String, Object> out = run(req, bidCaseId, PtOwnerService.ACT_DEL, ui, () -> svc.remove(me, actor, ui, bidCaseId, body));
        req.setAttribute(AccessLogInterceptor.DETAIL, "pt-owner del case=" + key(bidCaseId) + " code=" + PtOwnerService.ACT_DEL);
        return noStore(out);
    }

    private <T> T run(HttpServletRequest req, String bid0, String action, BoardUiIds.Ui ui, Supplier<T> call) {
        try {
            return call.get();
        } catch (ApiException e) {
            int st = e.getStatus();
            String bid = key(bid0);
            try {
                audit.record(bid, action, PrepAudit.outcomeOf(st), "NONE".equals(bid) ? "NONE" : prep.stateOf(bid), "EVS_PT", Actor.of(req), ui);
            } catch (RuntimeException ex) {
                LOG.warn("PT owner audit write failed: action={} status={} cause={}", action, st, ex.getClass().getSimpleName());
            }
            if (st == 403) { throw guard.denied(req, e); }
            throw e;
        }
    }

    private static String key(String b0) {
        String b = b0 == null ? "" : b0.trim();
        return b.matches("[A-Za-z0-9._-]{1,64}") ? b : "NONE";
    }

    private static ResponseEntity<Map<String, Object>> noStore(Map<String, Object> out) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").header(HttpHeaders.PRAGMA, "no-cache").body(out);
    }
}
