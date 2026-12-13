package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.dto.TermCycleIn;
import com.kbstar.kgi.ggreport.web.service.TermCycleService;
import com.kbstar.kgi.ggreport.web.support.InstUiIds;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 협약 주기(106, NEXT 171). 조회 = map 조회 권한, 고침·되돌리기 = 기관 레코드 수정 권한 AND 영업 계열(PUT /institutions 와 같은 문지기).
 * 401/403 은 DENIED(본문·쿼리값 없음). 접근 이력 DETAIL 에는 REV·사유 코드만(근거 글·년수 금지).
 * ⚠️ 사번은 X-Emp-No 자기신고일 수 있다 — 앞단 인증 전에는 권한 검사도 보안 경계가 아니다.
 */
@RestController
public class TermCycleController {

    static final String VIEW_MENU = "map";   // 메뉴 키 8개 동결 — BankContractController 와 같은 map
    private static final Pattern CODE = Pattern.compile("[A-Z_]{1,40}");

    private final TermCycleService terms;
    private final MenuGuard guard;

    public TermCycleController(TermCycleService terms, MenuGuard guard) {
        this.terms = terms;
        this.guard = guard;
    }

    @GetMapping("/term-cycles")
    public Map<String, Object> summary(HttpServletRequest req) {
        guard.require(req, VIEW_MENU);
        Map<String, Object> out = terms.summary();
        req.setAttribute(AccessLogInterceptor.DETAIL, "term-cycle summary n=" + ((List<?>) out.get("items")).size());
        return out;
    }

    @GetMapping("/institutions/{institutionId}/term-cycle")
    public Map<String, Object> detail(@PathVariable String institutionId, HttpServletRequest req) {
        Actor actor = guard.require(req, VIEW_MENU);
        Map<String, Object> out = terms.detail(institutionId, actor.getEmpNo());
        req.setAttribute(AccessLogInterceptor.DETAIL, "term-cycle detail rev=" + out.get("rev_no"));
        return out;
    }

    @PostMapping("/institutions/{institutionId}/term-cycle")
    public ResponseEntity<Map<String, Object>> save(@PathVariable String institutionId,
                                                    @RequestBody(required = false) TermCycleIn body, HttpServletRequest req) {
        Actor actor = guard.requireInstitutionEditSales(req);
        Map<String, Object> out;
        try {
            out = terms.save(institutionId, body, actor, InstUiIds.termCycle(req, InstUiIds.BTN_SAVE_TERM_CYCLE));
        } catch (ApiException e) {
            req.setAttribute(AccessLogInterceptor.DETAIL, failDetail("save", e));
            throw e;
        }
        boolean saved = Boolean.TRUE.equals(out.get("saved"));
        req.setAttribute(AccessLogInterceptor.DETAIL, saved ? "term-cycle save rev=" + out.get("rev_no") : "term-cycle save no-change");
        return ResponseEntity.status(saved ? HttpStatus.CREATED : HttpStatus.OK).body(out);
    }

    @PostMapping("/institutions/{institutionId}/term-cycle/reset")
    public ResponseEntity<Map<String, Object>> reset(@PathVariable String institutionId,
                                                     @RequestBody(required = false) TermCycleIn body, HttpServletRequest req) {
        Actor actor = guard.requireInstitutionEditSales(req);
        Map<String, Object> out;
        try {
            out = terms.reset(institutionId, body, actor, InstUiIds.termCycle(req, InstUiIds.BTN_RESET_TERM_CYCLE));
        } catch (ApiException e) {
            req.setAttribute(AccessLogInterceptor.DETAIL, failDetail("reset", e));
            throw e;
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "term-cycle reset rev=" + out.get("rev_no"));
        return ResponseEntity.status(HttpStatus.CREATED).body(out);
    }

    private static String failDetail(String op, ApiException e) {
        String code = null;
        Object d = e.getDetailObject();
        if (d instanceof Map) {
            Object c = ((Map<?, ?>) d).get("code");
            if (c instanceof String && CODE.matcher((String) c).matches()) {
                code = (String) c;
            }
        }
        return "term-cycle " + op + " " + e.getStatus() + (code == null ? "" : " " + code);
    }
}
