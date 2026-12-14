package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.EventAttendIn;
import com.kbstar.kgi.ggreport.web.dto.EventSchedIn;
import com.kbstar.kgi.ggreport.web.service.EventRemindService;
import com.kbstar.kgi.ggreport.web.service.EventSchedXlsx;
import com.kbstar.kgi.ggreport.web.service.EventScheduleService;
import com.kbstar.kgi.ggreport.web.service.ExecHomeService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepPlanService;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.ExecHomeUiIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Map;

/**
 * NEXT 151 ② — 행사 일정 관리. GET /event-schedules(목록) · PUT /bidcases/{id}/events/{eventCd}(한 건 저장). · PUT /bidcases/{id}/events/{eventCd}/my-attend(대표·본부장 내 참석, 12-08)
 * 감사(BID_PREP_ACT): 목록 EVSCHED_LIST(요약, TASK_CD SCOPE_*) + 결재 끝난 건마다 EVSCHED_ROW, 저장 EVSCHED_SET·EVSCHED_SAME(TASK_CD EVS_+행사).
 * 접근 이력 DETAIL 에는 줄 수·코드·건 번호·행사 코드만(시각·장소·메모·이름 없음). 응답은 no-store. 목록 GET 뒤에 미기입 쪽지 훑기를 한 번 돌릴 수 있다(스위치·gap).
 * ⚠️ @Transactional 금지(PrepPlanController 관례 — 실패 감사는 따로 커밋). ⚠️ 사번·화면·버튼은 자기신고다.
 */
@RestController
public class EventScheduleController {

    private static final Logger LOG = LoggerFactory.getLogger(EventScheduleController.class);
    private static final String NO_CASE = "NONE";

    private final ExecHomeService home;
    private final EventScheduleService svc;
    private final EventRemindService remind;
    private final PrepService prep;
    private final PrepAudit audit;
    private final MenuGuard guard;

    public EventScheduleController(ExecHomeService home, EventScheduleService svc, EventRemindService remind,
                                   PrepService prep, PrepAudit audit, MenuGuard guard) {
        this.home = home;
        this.svc = svc;
        this.remind = remind;
        this.prep = prep;
        this.audit = audit;
        this.guard = guard;
    }

    @GetMapping("/event-schedules")
    public ResponseEntity<Map<String, Object>> list(@RequestParam(name = "from", required = false) String from,
                                                    @RequestParam(name = "to", required = false) String to,
                                                    HttpServletRequest req) {
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, ExecHomeUiIds.EVSCHED_LIST);
        SysUser me;
        try {
            me = guard.requireActiveUser(req);   // F7 — 첫 문장
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail(NO_CASE, EventScheduleService.ACT_LIST, "DENIED", NO_CASE, null, Actor.of(req), ui); }
            throw e;
        }
        Actor actor = Actor.of(req);
        long t0 = System.nanoTime();
        ExecHomeService.Result r;
        try {
            r = home.manageEvents(me, from, to);
        } catch (ApiException e) {
            fail(NO_CASE, EventScheduleService.ACT_LIST, PrepAudit.outcomeOf(e.getStatus()), NO_CASE, null, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("행사 일정 목록 실패(응답 500): cause={}", e.getClass().getSimpleName());
            fail(NO_CASE, EventScheduleService.ACT_LIST, "ERROR", NO_CASE, null, actor, ui);
            throw e;
        }
        try {
            audit.recordList(EventScheduleService.ACT_LIST, EventScheduleService.ACT_LIST_ROW, r.audited, r.scopeTag, actor, ui);
        } catch (RuntimeException e) {
            LOG.error("행사 일정 목록 감사를 남기지 못했다(응답 500): cause={}", e.getClass().getSimpleName());
            fail(NO_CASE, EventScheduleService.ACT_LIST, "ERROR", NO_CASE, r.scopeTag, actor, ui);
            throw e;
        }
        Integer swept = null;
        try {
            if (remind.sweepGate()) { swept = remind.sweepNow(); }
        } catch (RuntimeException e) {   // 쪽지 실패가 화면을 막지 않는다 — 내용은 로그에 남기지 않는다
            LOG.warn("event-remind sweep fail {}", e.getClass().getSimpleName());
        }
        long ms = (System.nanoTime() - t0) / 1000000L;
        req.setAttribute(AccessLogInterceptor.DETAIL, "event-sched list rows=" + r.rowCount() + " audited=" + r.audited.size()
                + " ms=" + ms + (swept == null ? "" : " sweep_sent=" + swept) + " code=" + EventScheduleService.ACT_LIST);
        return noStore(r.body);
    }

    /**
     * 12-12 주요일정 엑셀(xlsx) 내려받기 — 목록과 같은 권한·보는 범위(manageEvents)로 화면과 같은 줄·순서의 보고용 일정표를 만든다.
     * 쿼리: from·to(yyyy-MM-dd, 목록과 같은 규칙) · kind(all|FIN_COMMITTEE|BIZ_COMMITTEE|BOARD|PT|CEREMONY) · past_ex(1|0) · mine(1|0) · dir(asc|desc).
     * 감사·접근 이력은 목록(EVSCHED_LIST)과 같은 틀(버튼 excel_down) — 값·이름은 싣지 않는다. 쪽지 훑기는 돌리지 않는다. 메모는 파일에 없다.
     */
    @GetMapping("/event-schedules/xlsx")
    public ResponseEntity<byte[]> xlsx(@RequestParam(name = "from", required = false) String from,
                                       @RequestParam(name = "to", required = false) String to,
                                       @RequestParam(name = "kind", required = false) String kind,
                                       @RequestParam(name = "past_ex", required = false) String pastEx,
                                       @RequestParam(name = "mine", required = false) String mine,
                                       @RequestParam(name = "dir", required = false) String dir,
                                       HttpServletRequest req) {
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, ExecHomeUiIds.EVSCHED_LIST);
        SysUser me;
        try {
            me = guard.requireActiveUser(req);   // F7 — 첫 문장
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail(NO_CASE, EventScheduleService.ACT_LIST, "DENIED", NO_CASE, null, Actor.of(req), ui); }
            throw e;
        }
        Actor actor = Actor.of(req);
        EventSchedXlsx.Opt opt = new EventSchedXlsx.Opt();
        opt.kind = kind == null || kind.trim().isEmpty() ? "all" : kind.trim();
        if (!EventSchedXlsx.validKind(opt.kind)) { throw ApiException.badRequest("kind 값을 확인해 주세요."); }
        opt.pastEx = flag(pastEx);
        opt.mine = flag(mine);
        String d = dir == null ? "asc" : dir.trim();
        if (!"asc".equals(d) && !"desc".equals(d)) { throw ApiException.badRequest("dir 값을 확인해 주세요."); }
        opt.desc = "desc".equals(d);
        long t0 = System.nanoTime();
        ExecHomeService.Result r;
        try {
            r = home.manageEvents(me, from, to);
        } catch (ApiException e) {
            fail(NO_CASE, EventScheduleService.ACT_LIST, PrepAudit.outcomeOf(e.getStatus()), NO_CASE, null, actor, ui);
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("행사 일정 엑셀 실패(응답 500): cause={}", e.getClass().getSimpleName());
            fail(NO_CASE, EventScheduleService.ACT_LIST, "ERROR", NO_CASE, null, actor, ui);
            throw e;
        }
        try {
            audit.recordList(EventScheduleService.ACT_LIST, EventScheduleService.ACT_LIST_ROW, r.audited, r.scopeTag, actor, ui);
        } catch (RuntimeException e) {
            LOG.error("행사 일정 엑셀 감사를 남기지 못했다(응답 500): cause={}", e.getClass().getSimpleName());
            fail(NO_CASE, EventScheduleService.ACT_LIST, "ERROR", NO_CASE, r.scopeTag, actor, ui);
            throw e;
        }
        byte[] bytes;
        try {
            bytes = EventSchedXlsx.build(r.body, opt);
        } catch (IOException | RuntimeException e) {
            LOG.error("행사 일정 엑셀 만들기 실패(응답 500): cause={}", e.getClass().getSimpleName());
            throw new ApiException(500, "엑셀 파일을 만들지 못했습니다.");
        }
        String today = String.valueOf(r.body.get("today"));
        String day = today.matches("\\d{4}-\\d{2}-\\d{2}") ? today : "download";
        String name = "주요일정_" + day + ".xlsx";
        String encoded;
        try {
            encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        long ms = (System.nanoTime() - t0) / 1000000L;
        req.setAttribute(AccessLogInterceptor.DETAIL, "event-sched xlsx rows=" + r.rowCount() + " audited=" + r.audited.size()
                + " ms=" + ms + " code=" + EventScheduleService.ACT_LIST);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.CONTENT_TYPE, EventSchedXlsx.MIME)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"events_" + day + ".xlsx\"; filename*=UTF-8''" + encoded)
                .body(bytes);
    }

    private static boolean flag(String v) {
        String s = v == null ? "" : v.trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s);
    }

    @PutMapping("/bidcases/{bidCaseId}/events/{eventCd}")
    public ResponseEntity<Map<String, Object>> save(@PathVariable String bidCaseId, @PathVariable String eventCd,
                                                    @RequestBody(required = false) EventSchedIn body, HttpServletRequest req) {
        return doSave(bidCaseId, eventCd, body, req, false, false);
    }

    /**
     * 12-14 기관 상세 금리승인·출연금심의위원회·이사회 개최 시작 시각 저장 — 화면·버튼은 prep_detail/stage_time_save 만 유효.
     * start_time·base_rev 만 쓴다(장소·참석·메모·날짜는 그대로). 세 단계가 아니면 404, 활성 담당이 아니면 403.
     */
    @PutMapping("/bidcases/{bidCaseId}/prep/stage-events/{eventCd}/time")
    public ResponseEntity<Map<String, Object>> saveStageTime(@PathVariable String bidCaseId, @PathVariable String eventCd,
                                                             @RequestBody(required = false) EventSchedIn body, HttpServletRequest req) {
        return doSave(bidCaseId, eventCd, body, req, true, true);
    }

    /**
     * 12-11 기관 상세 4단계 제안발표(PT) 일시·장소 저장 — 행사별 일정과 같은 값(BID_PREP_PLAN PT + BID_EVENT_SCHED PT)을 쓴다.
     * 참석·메모는 그대로 둔다(본문의 참석·메모는 무시). 화면·버튼은 prep_detail/pt_save 만 유효. start_time·place 는 항상 둘 다 보낸다.
     */
    @PutMapping("/bidcases/{bidCaseId}/prep/presentation")
    public ResponseEntity<Map<String, Object>> savePresentation(@PathVariable String bidCaseId,
                                                                @RequestBody(required = false) EventSchedIn body, HttpServletRequest req) {
        return doSave(bidCaseId, EventScheduleService.PT_EVENT, body, req, true, false);
    }

    /** 12-11 기관 상세 협약식 일시·장소 저장 — 위 PT 와 같은 계약. 화면·버튼은 prep_detail/ceremony_save 만 유효. */
    @PutMapping("/bidcases/{bidCaseId}/prep/ceremony")
    public ResponseEntity<Map<String, Object>> saveCeremony(@PathVariable String bidCaseId,
                                                            @RequestBody(required = false) EventSchedIn body, HttpServletRequest req) {
        return doSave(bidCaseId, EventScheduleService.CEREMONY_EVENT, body, req, true, false);
    }

    private ResponseEntity<Map<String, Object>> doSave(String bidCaseId, String eventCd, EventSchedIn body, HttpServletRequest req, boolean detail, boolean stage) {
        Actor actor = Actor.of(req);
        boolean ceremony = detail && !stage && EventScheduleService.CEREMONY_EVENT.equals(eventCd);   // 기관 상세의 두 끝점(PT·협약식) 구분
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, !detail ? ExecHomeUiIds.EVSCHED_SAVE : stage ? ExecHomeUiIds.STAGE_TIME_SAVE
                : ceremony ? ExecHomeUiIds.CEREMONY_SAVE : ExecHomeUiIds.PT_SAVE);
        String bid = caseKey(bidCaseId);
        String task = EventScheduleService.taskTag(eventCd);   // 모르는 행사는 NULL(원문 저장 안 함)
        // 날짜를 보낸 요청(plan_base_rev 있음)이면 실패도 SCHED_SET(기관 상세 plan-dates 와 같은 코드·TASK 태그)로 한 줄 더 남긴다(security S3)
        // 모르는 행사 코드(task == null)는 SCHED_SET 줄을 남기지 않는다(qa P3-3). 시각 전용(stage)은 날짜를 안 쓰므로 남기지 않는다.
        String dateTask = !stage && task != null && body != null && body.getPlanBaseRev() != null ? PrepPlanService.taskTag(eventCd) : null;
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) { failSave(bid, "DENIED", null, task, dateTask, actor, ui); }
            throw e;
        }
        String before;
        try {
            before = NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bidCaseId);
        } catch (RuntimeException e) {
            failSave(bid, "ERROR", NO_CASE, task, dateTask, actor, ui);
            throw e;
        }
        Map<String, Object> out;
        try {
            out = !detail ? svc.save(me, actor, ui, bidCaseId, eventCd, body)
                    : stage ? svc.saveStageTime(me, actor, ui, bidCaseId, eventCd, body)
                    : ceremony ? svc.saveCeremony(me, actor, ui, bidCaseId, body) : svc.savePresentation(me, actor, ui, bidCaseId, body);
        } catch (ApiException e) {
            if (e.getStatus() != 401) { failSave(bid, PrepAudit.outcomeOf(e.getStatus()), before, task, dateTask, actor, ui); }
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("행사 일정 저장 실패(응답 500): case={} cause={}", bid, e.getClass().getSimpleName());
            failSave(bid, "ERROR", before, task, dateTask, actor, ui);
            throw e;
        }
        boolean saved = Boolean.TRUE.equals(out.get("saved"));
        boolean dateOnly = Boolean.TRUE.equals(out.get("date_saved")) && !Boolean.TRUE.equals(out.get("fields_saved"));
        String code = dateOnly ? PrepPlanService.ACT_SET : saved ? EventScheduleService.ACT_SET : EventScheduleService.ACT_SAME;   // 날짜만 저장됐으면 SCHED_SET
        req.setAttribute(AccessLogInterceptor.DETAIL, (!detail ? "event-sched case=" : stage ? "stage-time-save case=" : ceremony ?"ceremony-save case=" : "pt-save case=") + bid + " state=" + before
                + " code=" + code + " ev=" + (task == null ? "-" : task)
                + " date=" + (Boolean.TRUE.equals(out.get("date_saved")) ? 1 : 0));   // 날짜 값은 싣지 않는다
        return noStore(out);
    }

    /** 12-08 — 대표·본부장 '내 참석' 한 칸 저장. 감사 EVSCHED_ATTEND·EVSCHED_ATTEND_SAME(실패는 EVSCHED_ATTEND + 결과 코드). 접근 이력에 값 없음. */
    @PutMapping("/bidcases/{bidCaseId}/events/{eventCd}/my-attend")
    public ResponseEntity<Map<String, Object>> saveMyAttend(@PathVariable String bidCaseId, @PathVariable String eventCd,
                                                            @RequestBody(required = false) EventAttendIn body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ExecHomeUiIds.of(req, ExecHomeUiIds.EVSCHED_ATTEND);
        String bid = caseKey(bidCaseId);
        String task = EventScheduleService.taskTag(eventCd);
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) { fail(bid, EventScheduleService.ACT_ATTEND, "DENIED", null, task, actor, ui); }
            throw e;
        }
        String before;
        try {
            before = NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bidCaseId);
        } catch (RuntimeException e) {
            fail(bid, EventScheduleService.ACT_ATTEND, "ERROR", NO_CASE, task, actor, ui);
            throw e;
        }
        Map<String, Object> out;
        try {
            out = svc.saveMyAttend(me, actor, ui, bidCaseId, eventCd, body);
        } catch (ApiException e) {
            if (e.getStatus() != 401) { fail(bid, EventScheduleService.ACT_ATTEND, PrepAudit.outcomeOf(e.getStatus()), before, task, actor, ui); }
            if (e.getStatus() == 403) { throw guard.denied(req, e); }
            throw e;
        } catch (RuntimeException e) {
            LOG.error("내 참석 저장 실패(응답 500): case={} cause={}", bid, e.getClass().getSimpleName());
            fail(bid, EventScheduleService.ACT_ATTEND, "ERROR", before, task, actor, ui);
            throw e;
        }
        String code = Boolean.TRUE.equals(out.get("saved")) ? EventScheduleService.ACT_ATTEND : EventScheduleService.ACT_ATTEND_SAME;
        req.setAttribute(AccessLogInterceptor.DETAIL, "event-attend case=" + bid + " state=" + before
                + " code=" + code + " ev=" + (task == null ? "-" : task));   // 참석 값은 싣지 않는다
        return noStore(out);
    }

    /** 저장 실패 감사 —EVSCHED_SET 한 줄 + 날짜 요청이면 SCHED_SET 한 줄(값은 싣지 않는다). */
    private void failSave(String bid, String outcome, String before, String task, String dateTask, Actor actor, BoardUiIds.Ui ui) {
        fail(bid, EventScheduleService.ACT_SET, outcome, before, task, actor, ui);
        if (dateTask != null) { fail(bid, PrepPlanService.ACT_SET, outcome, before, dateTask, actor, ui); }
    }

    private static ResponseEntity<Map<String, Object>> noStore(Map<String, Object> out) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(out);
    }

    private void fail(String bid, String action, String outcome, String before, String task, Actor actor, BoardUiIds.Ui ui) {
        try {
            String st = before != null ? before : NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bid);
            audit.record(bid, action, outcome, st, task, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("행사 일정 실패 감사를 남기지 못했다: action={} outcome={} cause={}", action, outcome, ex.getClass().getSimpleName());
        }
    }

    private static String caseKey(String b0) {
        String b = b0 == null ? "" : b0.trim();
        return b.matches("[A-Za-z0-9._-]{1,64}") ? b : NO_CASE;
    }
}
