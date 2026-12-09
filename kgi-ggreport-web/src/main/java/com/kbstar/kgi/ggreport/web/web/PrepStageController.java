package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepCmtSheetIn;
import com.kbstar.kgi.ggreport.web.dto.PrepStageIn;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepCmtSheetService;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.service.PrepStageService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 5·6·7단계(재무·사업 위원회·이사회) 개최 여부 고르기(NEXT 143 단계 3a) — PUT …/prep/stages/{step}/hold. PrepController 와 분리해 그 생성자 시험을 건드리지 않는다.
 * 순서: 로그인 → <b>UI 헤더 400 UI_ID_REQUIRED(관문 앞, 감사 INVALID 1줄·표 0행 — security C3)</b> → 서비스(관문·규칙). 감사(BID_PREP_ACT): STAGE_HOLD·STAGE_SAME, TASK_CD = ST_ + 단계.
 * ⚠️ @Transactional 금지 — PrepPlanController 와 같은 이유(건 행 잠금 뒤 첫 SELECT 가 읽기 시점, 실패 감사는 따로 커밋). 응답은 no-store, 사번을 싣지 않는다.
 * ⚠️ 사번·화면·버튼은 자기신고다.
 */
@RestController
public class PrepStageController {
    private static final Logger LOG = LoggerFactory.getLogger(PrepStageController.class);
    private static final String NO_CASE = "NONE";

    private final PrepStageService stages;
    private final PrepCmtSheetService sheets;
    private final PrepService prep;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public PrepStageController(PrepStageService stages, PrepCmtSheetService sheets, PrepService prep, PrepAudit audit, MenuGuard guard) {
        this.stages = stages; this.sheets = sheets; this.prep = prep; this.audit = audit; this.guard = guard;
    }

    @PutMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/hold")
    public ResponseEntity<Map<String, Object>> hold(@PathVariable String bidCaseId, @PathVariable String stepCd,
                                                    @RequestBody(required = false) PrepStageIn body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forStageHold(req);
        String bid = caseKey(bidCaseId);
        String task = PrepStageService.taskTag(stepCd);   // 모르는 단계는 NULL(원문 저장 안 함)
        SysUser me;
        try { me = guard.requireActiveUser(req); }
        catch (ApiException e) { if (e.getStatus() == 403) { fail(bid, PrepStageService.ACT_HOLD, "DENIED", null, task, actor, ui); } throw e; }
        if (!ui.isValid()) {   // C3 — 관문(잠금·DB 쓰기) 앞에서 거절. 표에는 아무것도 쓰지 않는다
            fail(bid, PrepStageService.ACT_HOLD, "INVALID", null, task, actor, ui);
            Map<String, Object> d = new LinkedHashMap<String, Object>();
            d.put("code", "UI_ID_REQUIRED"); d.put("message", "화면 식별 정보(X-Screen-Id·X-Button-Id)가 필요합니다.");
            throw ApiException.withDetail(400, d);
        }
        String before;
        try { before = NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bidCaseId); }
        catch (RuntimeException e) { fail(bid, PrepStageService.ACT_HOLD, "ERROR", NO_CASE, task, actor, ui); throw e; }
        Map<String, Object> out;
        try { out = stages.hold(me, actor, ui, bidCaseId, stepCd, body); }
        catch (ApiException e) {
            if (e.getStatus() != 401) { fail(bid, PrepStageService.ACT_HOLD, PrepAudit.outcomeOf(e.getStatus()), before, task, actor, ui); }
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("단계 개최 여부 저장 실패(응답 500): case={} cause={}", bid, e.getClass().getSimpleName());
            fail(bid, PrepStageService.ACT_HOLD, "ERROR", before, task, actor, ui);
            throw e;
        }
        boolean saved = Boolean.TRUE.equals(out.get("saved"));
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " state=" + before
                + " code=" + (saved ? PrepStageService.ACT_HOLD : PrepStageService.ACT_SAME) + " step=" + (task == null ? "-" : task));
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(out);
    }

    /** 서비스 호출 한 개(사람·화면·버튼은 컨트롤러가 정해 넘긴다). */
    private interface Call {
        Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) throws ApiException;
    }

    /** 단계 4 — 이사회 자료 확인(구획 2). 버튼 mat_check. */
    @PutMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/mat-check")
    public ResponseEntity<Map<String, Object>> matCheck(@PathVariable String bidCaseId, @PathVariable String stepCd,
                                                        @RequestBody(required = false) final PrepStageIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd;
        return section(req, bidCaseId, stepCd, PrepStageService.ACT_MATCHK, PrepUiIds.forStageButton(req, PrepUiIds.MAT_CHECK), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return stages.matCheck(me, actor, ui, bid0, step0, body); }
        });
    }

    /** 단계 4 — 위원회 결과(빈 값이면 지움). 버튼 result_save. */
    @PutMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/result")
    public ResponseEntity<Map<String, Object>> result(@PathVariable String bidCaseId, @PathVariable String stepCd,
                                                      @RequestBody(required = false) final PrepStageIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd;
        return section(req, bidCaseId, stepCd, PrepStageService.ACT_RESULT, PrepUiIds.forStageButton(req, PrepUiIds.RESULT_SAVE), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return stages.result(me, actor, ui, bid0, step0, body); }
        });
    }

    /** 단계 4 — [다음] 완료. 버튼 stage_next. */
    @PostMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/done")
    public ResponseEntity<Map<String, Object>> done(@PathVariable String bidCaseId, @PathVariable String stepCd,
                                                    @RequestBody(required = false) final PrepStageIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd;
        return section(req, bidCaseId, stepCd, PrepStageService.ACT_DONE, PrepUiIds.forStageButton(req, PrepUiIds.STAGE_NEXT), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return stages.done(me, actor, ui, bid0, step0, body); }
        });
    }

    /**
     * 12-06 — 금리 승인 구획 1 승인일자(087 FACT_DATE, 실제 받은 날·'미정' 없음, 빈 값이면 지움). 버튼 rate_date_save. 감사 STAGE_DATE(같은 값이면 STAGE_SAME), TASK_CD ST_RATE_PRE.
     * 접근 이력·감사에 날짜를 싣지 않는다. 12-04 의 PUT …/approval 은 없앴다(화면 미사용 — 승인안·[다음]을 건너뛰는 쓰기 길을 남기지 않는다).
     */
    @PutMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/approved-on")
    public ResponseEntity<Map<String, Object>> approvedOn(@PathVariable String bidCaseId, @PathVariable String stepCd,
                                                          @RequestBody(required = false) final PrepStageIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd;
        return section(req, bidCaseId, stepCd, PrepStageService.ACT_DATE, PrepUiIds.forStageButton(req, PrepUiIds.RATE_DATE_SAVE), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return stages.saveApprovedOn(me, actor, ui, bid0, step0, body); }
        });
    }

    @PutMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/consultation")
    public ResponseEntity<Map<String, Object>> consultation(@PathVariable String bidCaseId, @PathVariable String stepCd,
            @RequestBody(required = false) final PrepStageIn body, HttpServletRequest req) {
        return section(req, bidCaseId, stepCd, PrepStageService.ACT_CONSULTATION,
                PrepUiIds.forStageButton(req, "consultation_save"),
                (me, actor, ui) -> stages.saveConsultation(me, actor, ui, bidCaseId, stepCd, body));
    }

    // ---- 사용자 12-05 — 위원회 구획 2 승인안(091). section() 그대로: 로그인 → UI 헤더 400(관문 앞) → 서비스. 접근 이력·감사에 본문 값을 싣지 않는다. ----

    /** 새 승인안(첫 [저장]). 버튼 sheet_save. 감사 SHEET_ADD. */
    @PostMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/sheets")
    public ResponseEntity<Map<String, Object>> sheetAdd(@PathVariable String bidCaseId, @PathVariable String stepCd,
                                                        @RequestBody(required = false) final PrepCmtSheetIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd;
        return section(req, bidCaseId, stepCd, PrepCmtSheetService.ACT_ADD, PrepUiIds.forStageButton(req, PrepUiIds.SHEET_SAVE), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return sheets.create(me, actor, ui, bid0, step0, body); }
        });
    }

    /** 승인안 저장(이름 + 행 전체 교체). 버튼 sheet_save. 감사 SHEET_SAVE(같은 값이면 STAGE_SAME). */
    @PutMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/sheets/{setNo}")
    public ResponseEntity<Map<String, Object>> sheetSave(@PathVariable String bidCaseId, @PathVariable String stepCd, @PathVariable String setNo,
                                                         @RequestBody(required = false) final PrepCmtSheetIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd, no0 = setNo;
        return section(req, bidCaseId, stepCd, PrepCmtSheetService.ACT_SAVE, PrepUiIds.forStageButton(req, PrepUiIds.SHEET_SAVE), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return sheets.save(me, actor, ui, bid0, step0, no0, body); }
        });
    }

    /** 승인안 삭제(소프트). 버튼 sheet_del. 감사 SHEET_DEL. */
    @PostMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/sheets/{setNo}/delete")
    public ResponseEntity<Map<String, Object>> sheetDelete(@PathVariable String bidCaseId, @PathVariable String stepCd, @PathVariable String setNo,
                                                           @RequestBody(required = false) final PrepCmtSheetIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd, no0 = setNo;
        return section(req, bidCaseId, stepCd, PrepCmtSheetService.ACT_DEL, PrepUiIds.forStageButton(req, PrepUiIds.SHEET_DEL), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return sheets.delete(me, actor, ui, bid0, step0, no0, body); }
        });
    }

    /** 담당자 메모. 버튼 sheet_memo_add. 감사 SHEET_MEMO_ADD. 메모 글은 접근 이력·감사에 싣지 않는다. */
    @PostMapping("/bidcases/{bidCaseId}/prep/stages/{stepCd}/sheets/{setNo}/memos")
    public ResponseEntity<Map<String, Object>> sheetMemo(@PathVariable String bidCaseId, @PathVariable String stepCd, @PathVariable String setNo,
                                                         @RequestBody(required = false) final PrepCmtSheetIn body, HttpServletRequest req) {
        final String bid0 = bidCaseId, step0 = stepCd, no0 = setNo;
        return section(req, bidCaseId, stepCd, PrepCmtSheetService.ACT_MEMO, PrepUiIds.forStageButton(req, PrepUiIds.SHEET_MEMO_ADD), new Call() {
            public Map<String, Object> run(SysUser me, Actor actor, BoardUiIds.Ui ui) { return sheets.memo(me, actor, ui, bid0, step0, no0, body); }
        });
    }

    /** hold 와 같은 순서 — 로그인 → UI 헤더 400(관문 앞, 감사 INVALID·표 0행) → 서비스. 실패 감사는 따로 커밋, 응답은 no-store. */
    private ResponseEntity<Map<String, Object>> section(HttpServletRequest req, String bidCaseId, String stepCd, String action, BoardUiIds.Ui ui, Call call) {
        Actor actor = Actor.of(req);
        String bid = caseKey(bidCaseId);
        String task = PrepStageService.taskTag(stepCd);
        SysUser me;
        try { me = guard.requireActiveUser(req); }
        catch (ApiException e) { if (e.getStatus() == 403) { fail(bid, action, "DENIED", null, task, actor, ui); } throw e; }
        if (!ui.isValid()) {
            fail(bid, action, "INVALID", null, task, actor, ui);
            Map<String, Object> d = new LinkedHashMap<String, Object>();
            d.put("code", "UI_ID_REQUIRED"); d.put("message", "화면 식별 정보(X-Screen-Id·X-Button-Id)가 필요합니다.");
            throw ApiException.withDetail(400, d);
        }
        String before;
        try { before = NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bidCaseId); }
        catch (RuntimeException e) { fail(bid, action, "ERROR", NO_CASE, task, actor, ui); throw e; }
        Map<String, Object> out;
        try { out = call.run(me, actor, ui); }
        catch (ApiException e) {
            if (e.getStatus() != 401) { fail(bid, action, PrepAudit.outcomeOf(e.getStatus()), before, task, actor, ui); }
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("단계 구획 저장 실패(응답 500): case={} action={} cause={}", bid, action, e.getClass().getSimpleName());
            fail(bid, action, "ERROR", before, task, actor, ui);
            throw e;
        }
        boolean saved = Boolean.TRUE.equals(out.get("saved"));
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " state=" + before
                + " code=" + (saved ? action : PrepStageService.ACT_SAME) + " step=" + (task == null ? "-" : task));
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
            LOG.warn("단계 개최 여부 실패 감사를 남기지 못했다: action={} outcome={} cause={}", action, outcome, ex.getClass().getSimpleName());
        }
    }

    private static String caseKey(String b0) {
        String b = b0 == null ? "" : b0.trim();
        return b.matches("[A-Za-z0-9._-]{1,64}") ? b : NO_CASE;
    }
}
