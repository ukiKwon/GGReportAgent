package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.service.CoeditService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 문서 서버(OnlyOffice) → 이 앱 끝점 2개. X-Emp-No 가 없다 — 서명 링크(?t=)·JWT 로만 통과(CoeditService).
 * 접근 이력: 쿼리(토큰)는 원래 남지 않는다. DETAIL 은 "coedit file|cb <상태> [code]" 만. 감사(BID_PREP_ACT): COEDIT_FILE·COEDIT_SAVE,
 * 사번은 토큰/콜백이 알려 준 자기신고 값(EMP_VERIFIED 0), 화면·단추 UNKNOWN. 콜백 응답은 OnlyOffice 규격 {"error":0|1}.
 * 토큰·url·본문은 로그에 남기지 않는다.
 */
@RestController
public class CoeditController {
    private static final Logger LOG = LoggerFactory.getLogger(CoeditController.class);
    private final CoeditService coedit;
    private final PrepAudit audit;
    private final PrepService prep;

    public CoeditController(CoeditService coedit, PrepAudit audit, PrepService prep) {
        this.coedit = coedit;
        this.audit = audit;
        this.prep = prep;
    }

    @GetMapping("/coedit/file/{attachId}")
    public ResponseEntity<byte[]> file(@PathVariable String attachId, @RequestParam(name = "t", required = false) String t,
                                       HttpServletRequest req) {
        CoeditService.FileOut f;
        try {
            f = coedit.file(attachId, t);
        } catch (ApiException e) {
            req.setAttribute(AccessLogInterceptor.DETAIL, "coedit file " + e.getStatus() + codeOf(e));
            throw e;
        }
        record(f.bid, "COEDIT_FILE", "OK", f.task, f.attachId, f.emp);
        req.setAttribute(AccessLogInterceptor.DETAIL, "coedit file 200 case=" + f.bid + " attach=" + f.attachId);
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        h.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + enc(f.name));
        h.set(HttpHeaders.CACHE_CONTROL, "no-store");
        return new ResponseEntity<>(f.bytes, h, HttpStatus.OK);
    }

    @PostMapping("/coedit/callback/{attachId}")
    public ResponseEntity<Map<String, Object>> callback(@PathVariable String attachId, @RequestParam(name = "t", required = false) String t,
                                                        @RequestBody(required = false) String body, HttpServletRequest req) {
        Map<String, Object> res = new LinkedHashMap<>();
        CoeditService.CbOut out;
        try {
            out = coedit.callback(attachId, t, req.getHeader(HttpHeaders.AUTHORIZATION), body);
        } catch (ApiException e) {   // 꺼짐 404·링크 403 — 건을 모르므로 감사 없음(접근 이력에만)
            req.setAttribute(AccessLogInterceptor.DETAIL, "coedit cb " + e.getStatus() + codeOf(e));
            res.put("error", 1);
            return new ResponseEntity<>(res, HttpStatus.valueOf(e.getStatus()));
        }
        if (out.error != null) {
            int st = out.error.getStatus();
            String outcome = st >= 500 ? "ERROR" : PrepAudit.outcomeOf(st);
            record(out.bid, "COEDIT_SAVE", outcome, out.task, out.attachId, out.emp);
            LOG.warn("coedit callback failed status={}{} case={} attach={}", st, codeOf(out.error), out.bid, out.attachId);   // 토큰·url·본문 없음
            req.setAttribute(AccessLogInterceptor.DETAIL, "coedit cb " + st + codeOf(out.error) + " case=" + out.bid);
            res.put("error", 1);
            return new ResponseEntity<>(res, HttpStatus.OK);
        }
        if (out.status == 2 || out.status == 6) {
            record(out.bid, "COEDIT_SAVE", "OK", out.task, out.newAttachId, out.emp);
            req.setAttribute(AccessLogInterceptor.DETAIL, "coedit cb 200 s=" + out.status + " case=" + out.bid
                    + " attach=" + out.newAttachId + (out.forced ? " forced" : "") + (out.duplicate ? " dup" : ""));
        } else {
            req.setAttribute(AccessLogInterceptor.DETAIL, "coedit cb 200 s=" + out.status);
        }
        res.put("error", 0);
        return new ResponseEntity<>(res, HttpStatus.OK);
    }

    /** 감사 실패는 응답을 바꾸지 않는다(새 판은 이미 커밋됨 — 문서 서버가 재전송해도 같은 내용은 건너뛴다). */
    private void record(String bid, String action, String outcome, String task, Long attachId, String emp) {
        try {
            audit.record(bid, action, outcome, prep.stateOf(bid), task, attachId, Actor.claimed(emp), BoardUiIds.unknown());
        } catch (RuntimeException e) {
            LOG.error("coedit 감사를 남기지 못했다: action={} outcome={} cause={}", action, outcome, e.getClass().getSimpleName());
        }
    }

    private static String codeOf(ApiException e) {
        Object d = e.getDetailObject();
        Object c = d instanceof Map ? ((Map<?, ?>) d).get("code") : null;
        return c instanceof String && ((String) c).matches("[A-Z_]{1,40}") ? " " + c : "";
    }

    private static String enc(String name) {
        try {
            return URLEncoder.encode(name == null ? "file" : name, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return "file";
        }
    }
}
