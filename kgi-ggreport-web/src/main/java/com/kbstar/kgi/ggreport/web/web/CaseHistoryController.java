package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.CaseHistoryService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.CaseHistoryUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.Map;

/**
 * NEXT 184 이력 화면. 감사(BID_PREP_ACT): 목록 HIST_LIST(건 NONE, TASK_CD = 탭_범위) + 실린 건마다 HIST_LIST_ROW(같은 LOGGED_AT),
 * [제안서 작업] 상세 HIST_WORK_VIEW·내려받기 HIST_WORK_DOWNLOAD(상세 성공 줄은 서비스 트랜잭션, 내려받기 성공 줄은 파일을 연 뒤 여기서 — 184 C3, 실패 줄은 여기서 따로 커밋).
 * 접근 이력 DETAIL 에는 줄 수·정규화한 탭_범위(PREP_TEAM 등)·건 번호만(쿼리값·이름·사유·파일명 없음). ⚠️ X-Emp-No·X-Screen-Id·X-Button-Id 는 자기신고다.
 * 이 컨트롤러에 @Transactional 을 붙이지 말 것 — 실패 감사 줄이 롤백에 휩쓸린다(PrepBoardController 와 같은 이유).
 */
@RestController
public class CaseHistoryController {

    private static final Logger LOG = LoggerFactory.getLogger(CaseHistoryController.class);
    private static final String NO_CASE = "NONE";

    private final CaseHistoryService history;
    private final PrepService prep;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public CaseHistoryController(CaseHistoryService history, PrepService prep, PrepAudit audit, MenuGuard guard) {
        this.history = history; this.prep = prep; this.audit = audit; this.guard = guard;
    }

    @GetMapping("/case-history")
    public ResponseEntity<Map<String, Object>> list(@RequestParam(name = "tab", required = false) String tab,
                                                    @RequestParam(name = "scope", required = false) String scope,
                                                    HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = CaseHistoryUiIds.of(req);
        String tag = CaseHistoryService.auditTag(tab, scope);   // 허용 값일 때만
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail(NO_CASE, CaseHistoryService.ACT_LIST, "DENIED", NO_CASE, tag, actor, ui); }
            throw e;
        }
        Map<String, Object> out;
        try {
            out = history.list(me, tab, scope);
        } catch (ApiException e) {
            fail(NO_CASE, CaseHistoryService.ACT_LIST, PrepAudit.outcomeOf(e.getStatus()), NO_CASE, tag, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            fail(NO_CASE, CaseHistoryService.ACT_LIST, "ERROR", NO_CASE, tag, actor, ui);
            throw e;
        }
        List<String[]> seen = CaseHistoryService.auditRows(out);
        String applied = CaseHistoryService.auditTag((String) out.get("tab"), (String) out.get("scope"));
        try {
            audit.recordList(CaseHistoryService.ACT_LIST, CaseHistoryService.ACT_LIST_ROW, seen, applied, actor, ui);
        } catch (RuntimeException e) {
            LOG.error("이력 목록 감사를 남기지 못했다(응답 500): cause={}", e.getClass().getSimpleName());
            fail(NO_CASE, CaseHistoryService.ACT_LIST, "ERROR", NO_CASE, applied, actor, ui);
            throw e;
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "case-history rows=" + seen.size() + (applied == null ? "" : " tag=" + applied));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(out);
    }

    @GetMapping("/case-history/work/{bidCaseId}")
    public ResponseEntity<Map<String, Object>> work(@PathVariable String bidCaseId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = CaseHistoryUiIds.of(req);
        String bid = caseKey(bidCaseId);
        SysUser me = user(req, bid, CaseHistoryService.ACT_WORK_VIEW, actor, ui);
        Map<String, Object> out;
        try {
            out = history.workDetail(me, bidCaseId, actor, ui);
        } catch (ApiException e) {
            fail(bid, CaseHistoryService.ACT_WORK_VIEW, PrepAudit.outcomeOf(e.getStatus()), null, null, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            fail(bid, CaseHistoryService.ACT_WORK_VIEW, "ERROR", null, null, actor, ui);
            throw e;
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "case-history work case=" + bid);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(out);
    }

    /** [상세 확인] — 팀별 진행·결재 상태·결과물·점검 결과·작업 메모. GET 하나뿐(쓰기 없음). 접근 이력에는 건 번호만. */
    @GetMapping("/case-history/work/{bidCaseId}/detail")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable String bidCaseId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = CaseHistoryUiIds.of(req);
        String bid = caseKey(bidCaseId);
        SysUser me = user(req, bid, CaseHistoryService.ACT_WORK_DETAIL, actor, ui);
        Map<String, Object> out;
        try {
            out = history.workCaseDetail(me, bidCaseId, actor, ui);
        } catch (ApiException e) {
            fail(bid, CaseHistoryService.ACT_WORK_DETAIL, PrepAudit.outcomeOf(e.getStatus()), null, null, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            fail(bid, CaseHistoryService.ACT_WORK_DETAIL, "ERROR", null, null, actor, ui);
            throw e;
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "case-history detail case=" + bid);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(out);
    }

    @GetMapping("/case-history/work/{bidCaseId}/download")
    public ResponseEntity<InputStreamResource> download(@PathVariable String bidCaseId, @RequestParam String name,
                                                        HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = CaseHistoryUiIds.of(req);
        String bid = caseKey(bidCaseId);
        SysUser me = user(req, bid, CaseHistoryService.ACT_WORK_DOWNLOAD, actor, ui);
        CaseHistoryService.Fetch got;
        try {
            got = history.download(me, bidCaseId, name, actor, ui);
        } catch (ApiException e) {
            fail(bid, CaseHistoryService.ACT_WORK_DOWNLOAD, PrepAudit.outcomeOf(e.getStatus()), null, null, actor, ui);
            throw e;
        } catch (RuntimeException e) {
            fail(bid, CaseHistoryService.ACT_WORK_DOWNLOAD, "ERROR", null, null, actor, ui);
            throw e;
        }
        InputStream in;
        try {
            in = Files.newInputStream(got.getPath(), LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException e) {
            fail(bid, CaseHistoryService.ACT_WORK_DOWNLOAD, "HIDDEN", got.getStateCd(), null, actor, ui);
            throw ApiException.notFound("proposal file not found");
        } catch (IOException e) {
            fail(bid, CaseHistoryService.ACT_WORK_DOWNLOAD, "ERROR", got.getStateCd(), null, actor, ui);
            throw new ApiException(500, "proposal files unavailable");
        }
        try {
            audit.record(bid, CaseHistoryService.ACT_WORK_DOWNLOAD, "OK", got.getStateCd(), null, actor, ui);   // C3 — 파일을 연 뒤에만 OK. 응답 전이라 실패하면 500, 파일은 나가지 않는다
        } catch (RuntimeException e) {
            try { in.close(); } catch (IOException ignore) { /* 닫기 실패는 무시 */ }
            LOG.error("이력 내려받기 감사를 남기지 못했다(응답 500): cause={}", e.getClass().getSimpleName());
            fail(bid, CaseHistoryService.ACT_WORK_DOWNLOAD, "ERROR", got.getStateCd(), null, actor, ui);
            throw e;
        }
        InputStreamResource file = new InputStreamResource(in);
        req.setAttribute(AccessLogInterceptor.DETAIL, "case-history download case=" + bid);   // 파일명은 싣지 않는다
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .body(file);
    }

    private SysUser user(HttpServletRequest req, String bid, String act, Actor actor, BoardUiIds.Ui ui) {
        try {
            return guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail(bid, act, "DENIED", null, null, actor, ui); }
            throw e;
        }
    }

    private void fail(String bid, String action, String outcome, String before, String tag, Actor actor, BoardUiIds.Ui ui) {
        try {
            String st = before != null ? before : NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bid);
            audit.record(bid, action, outcome, st, tag, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("이력 실패 감사를 남기지 못했다: action={} outcome={} cause={}", action, outcome, ex.getClass().getSimpleName());
        }
    }

    private static String caseKey(String bid) {
        String b = bid == null ? "" : bid.trim();
        return b.matches("[A-Za-z0-9._-]{1,64}") ? b : NO_CASE;
    }
}
