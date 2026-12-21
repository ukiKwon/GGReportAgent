package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.dto.PrepScriptIn;
import com.kbstar.kgi.ggreport.web.service.ApprovalRequestService;
import com.kbstar.kgi.ggreport.web.service.BoardMaterialAudit;
import com.kbstar.kgi.ggreport.web.service.PrepAttachService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepNobidService;
import com.kbstar.kgi.ggreport.web.service.PrepScriptService;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.service.PrepSubmitDocService;
import com.kbstar.kgi.ggreport.web.service.PrepSubmitImportService;
import com.kbstar.kgi.ggreport.web.service.PrepSubmitService;
import com.kbstar.kgi.ggreport.web.service.ScriptAiFields;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 제안서 사전준비(NEXT 70). 호출자 확인은 {@link MenuGuard#requireActiveUser}(401/403 DENIED, 메뉴 무관 — 영업부장은 tasks 메뉴가 꺼져 있다).
 * 사번이 확인된 403 은 BID_PREP_ACT 에도 DENIED, 사번 없는 401 은 ACCESS_LOG 에만(security 11-15 판정, ApprovalLine·BoardMaterial 과 같음).
 * 역할 검사 403 은 서비스가 던지고 여기서 DENIED 로 접근 이력에 남긴다. 접근 이력(ACCESS_LOG.DETAIL)에는 {@code prep case=… state=… code=…}
 * 만 남기고 사번 목록·사유·이름·값은 넣지 않는다. 건 단위 행위는 {@code BID_PREP_ACT} 에도 결과(OK·DENIED·HIDDEN·BLOCKED·INVALID)와 함께 남긴다.
 * 상세·이력의 비담당은 404(없는 건과 같은 응답)다. ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다 — 사칭 방지가 아니다.
 *
 * <p>개설·기획승인의 회수·승인·반려는 기존 {@code /approval-requests/{id}/cancel·decide} 를 쓴다(후크가 사전준비 상태를 맞춘다).
 * <p>입찰 없음 알림(048): 상세 응답에 {@code nobid_notice} 를 더하고(읽기 실패면 null — 상세는 그대로), [계속 작성]은 {@code POST …/prep/nobid-ack}.
 */
@RestController
public class PrepController {

    private static final Logger LOG = LoggerFactory.getLogger(PrepController.class);
    /** 건이 없을 때의 감사 칸 값 — STATE_CD 의 '건 없음'(PrepAudit·PrepService.stateOf)과 같은 표기. */
    private static final String NO_CASE = "NONE";
    /** 실패 DETAIL 의 코드 — 대문자·밑줄만(NoticeRoundController.failDetail 과 같은 틀). */
    private static final Pattern CODE = Pattern.compile("[A-Z_]{1,40}");

    private final PrepService prep;
    private final PrepAttachService attach;
    private final ApprovalRequestService approvals;
    private final PrepAudit audit;
    private final MenuGuard guard;
    private final PrepNobidService nobid;
    private final PrepScriptService script;
    private final BoardMaterialAudit boardAudit;
    private final PrepSubmitDocService submitDocs;
    private final PrepSubmitImportService importer;

    public PrepController(PrepService prep, PrepAttachService attach, ApprovalRequestService approvals,
                          PrepAudit audit, MenuGuard guard, PrepNobidService nobid, PrepScriptService script,
                          BoardMaterialAudit boardAudit, PrepSubmitDocService submitDocs, PrepSubmitImportService importer) {
        this.prep = prep;
        this.attach = attach;
        this.approvals = approvals;
        this.audit = audit;
        this.guard = guard;
        this.nobid = nobid;
        this.script = script;
        this.boardAudit = boardAudit;
        this.submitDocs = submitDocs;
        this.importer = importer;
    }

    /** 목록(1) — 기관명·상태·진척 n/m·담당자 이름만. */
    @GetMapping("/preps")
    public List<Map<String, Object>> list(HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        return denyLogged(req, () -> prep.list(me));
    }

    /** 제안 확정(2). */
    @PostMapping("/preps")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> confirm(@RequestBody PrepIn.Confirm body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forConfirm(req);   // NEXT 114 — 확정은 bid_board/confirm 만 유효(그 밖은 UNKNOWN 으로 감사)
        String key = confirmKey(body);
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) {   // 사번이 확인된 비활성·미등록만 ACT. 사번 없는 401 은 ACCESS_LOG 에만
                auditFailure(key, "CONFIRM", "DENIED", null, null, null, actor, ui);
            }
            throw e;
        }
        Map<String, Object> out;
        try {
            out = prep.confirm(me, actor, body, ui);
        } catch (ApiException e) {
            if (e.getStatus() != 401) {
                auditFailure(key, "CONFIRM", PrepAudit.outcomeOf(e.getStatus()), null, null, null, actor, ui);
            }
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            req.setAttribute(AccessLogInterceptor.DETAIL, failDetail("prep confirm", e));   // 상태·코드만(NOT_GOAL_TARGET 등) — 기관 id·본문 없음
            throw e;
        } catch (RuntimeException e) {   // DB 오류 등 — ERROR 로 남기고 그대로 던진다(전역 처리기가 500)
            auditFailure(key, "CONFIRM", "ERROR", null, null, null, actor, ui);
            throw e;
        }
        String bid = String.valueOf(out.get("bid_case_id"));
        try {
            audit.record(bid, "CONFIRM", "OK", NO_CASE, null, actor, ui);
        } catch (RuntimeException e) {
            logSuccessAuditFailure("CONFIRM", bid, e);
            throw e;
        }
        Object lk = out.get("link");   // NEXT 125 S3b — 연결 종류만(번호·기관·본문·공고명 없음)
        String link = "EXPLICIT".equals(lk) || "AUTO".equals(lk) || "NONE".equals(lk) ? (String) lk : "-";
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " state=CONFIRMED code=CONFIRM link=" + link);
        return out;
    }

    /**
     * 관심 기관(♥)에서 제안 확정(NEXT 140 C2b) — 목표 통계 밖(ORIGIN_CD=WATCH). 감사 행위 WATCH_CONFIRM(화면 map_popover|bid_notice / 버튼 watch_prep 만 유효).
     * 접근 이력 DETAIL 에는 건 번호·상태·코드만(기관 id·공고명·사번·본문 없음).
     */
    @PostMapping("/preps/watch")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> confirmWatch(@RequestBody PrepIn.WatchConfirm body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forWatchConfirm(req);
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) {
                auditFailure(NO_CASE, "WATCH_CONFIRM", "DENIED", null, null, null, actor, ui);
            }
            throw e;
        }
        Map<String, Object> out;
        try {
            out = prep.confirmFromWatch(me, actor, body, ui);
        } catch (ApiException e) {
            if (e.getStatus() != 401) {
                auditFailure(NO_CASE, "WATCH_CONFIRM", PrepAudit.outcomeOf(e.getStatus()), null, null, null, actor, ui);
            }
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            req.setAttribute(AccessLogInterceptor.DETAIL, failDetail("prep watch confirm", e));   // 상태·코드만
            throw e;
        } catch (RuntimeException e) {
            auditFailure(NO_CASE, "WATCH_CONFIRM", "ERROR", null, null, null, actor, ui);
            throw e;
        }
        String bid = String.valueOf(out.get("bid_case_id"));
        try {
            audit.record(bid, "WATCH_CONFIRM", "OK", NO_CASE, null, actor, ui);
        } catch (RuntimeException e) {
            logSuccessAuditFailure("WATCH_CONFIRM", bid, e);
            throw e;
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " state=CONFIRMED code=WATCH_CONFIRM"
                + " relinked=" + (Boolean.TRUE.equals(out.get("relinked")) ? 1 : 0));   // 기관 id·공고명·사번 없음
        return out;
    }

    /**
     * 140 C3'-1 — [제안 사전준비] 확인(관심 기관 등록 + 관심 기관 제안 준비 시작). 새 건 201, 이미 진행 중인 내 관심 건 200(쓰기 없음).
     * 감사: 새 건만 WATCH_CONFIRM(화면 map_popover|bid_notice|bid_board / 버튼 watch_prep). ♥ 를 켰으면 그 ♥ 행에도 화면·버튼이 남는다.
     * 접근 이력 DETAIL: 건 번호·코드·♥ 켬 여부만(기관 id·공고명·사번·본문 없음).
     * 12-11 ① — 새 건은 바로 진행 중(OPEN_START 감사는 서비스가 같은 트랜잭션에서).
     * 지도 메뉴 조회 권한 필요(/my-watch 와 같음, security R2). 잠금 경합 패자는 409 RETRY(security R1).
     */
    @PostMapping("/preps/watch/begin")
    public ResponseEntity<Map<String, Object>> beginWatch(@RequestBody PrepIn.WatchConfirm body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forWatchConfirm(req);
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
            guard.require(req, "map");   // /my-watch 와 같은 지도 메뉴 조회 권한
        } catch (ApiException e) {
            if (e.getStatus() == 403) {
                auditFailure(NO_CASE, "WATCH_CONFIRM", "DENIED", null, null, null, actor, ui);
            }
            throw e;
        }
        Map<String, Object> out;
        try {
            out = prep.beginFromWatch(me, actor, body, ui);
        } catch (ApiException e) {
            if (e.getStatus() != 401) {
                auditFailure(NO_CASE, "WATCH_CONFIRM", PrepAudit.outcomeOf(e.getStatus()), null, null, null, actor, ui);
            }
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            req.setAttribute(AccessLogInterceptor.DETAIL, failDetail("prep watch begin", e));   // 상태·코드만
            throw e;
        } catch (RuntimeException e) {
            if (e instanceof org.springframework.dao.PessimisticLockingFailureException) {   // 잠금 경합 패자 — 반영 여부 불명이라 다시 확인하게 한다
                auditFailure(NO_CASE, "WATCH_CONFIRM", "ERROR", null, null, null, actor, ui);
                req.setAttribute(AccessLogInterceptor.DETAIL, "prep watch begin 409 RETRY");   // 기관 id 없음
                throw e;   // 전역 handleLockLoser — 409 RETRY + X-Error-Ref
            }
            auditFailure(NO_CASE, "WATCH_CONFIRM", "ERROR", null, null, null, actor, ui);
            throw e;
        }
        String bid = String.valueOf(out.get("bid_case_id"));
        boolean existing = Boolean.TRUE.equals(out.get("existing"));
        if (!existing) {
            try {
                audit.record(bid, "WATCH_CONFIRM", "OK", NO_CASE, null, actor, ui);
            } catch (RuntimeException e) {
                logSuccessAuditFailure("WATCH_CONFIRM", bid, e);
                throw e;
            }
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " code=" + (existing ? "WATCH_EXISTING" : "WATCH_BEGIN")
                + " watch_created=" + (Boolean.TRUE.equals(out.get("watch_created")) ? 1 : 0)
                + " relinked=" + (Boolean.TRUE.equals(out.get("relinked")) ? 1 : 0)
                + " started=" + (Boolean.TRUE.equals(out.get("started")) ? 1 : 0));   // 기관 id·공고명·사번 없음
        return ResponseEntity.status(existing ? HttpStatus.OK : HttpStatus.CREATED).body(out);
    }

    /** 내가 볼 수 있는 관심 기관 제안 준비(NEXT 140 C2b) — 목표 목록·숫자와 분리. ♥ 주인·활성 담당만 본다. */
    @GetMapping("/preps/watch")
    public List<Map<String, Object>> watchList(HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        return denyLogged(req, () -> prep.watchList(me));
    }

    /** 확정 취소(3). */
    @PostMapping("/bidcases/{bidCaseId}/prep/unconfirm")
    public Map<String, Object> unconfirm(@PathVariable String bidCaseId, @RequestBody PrepIn.Reason body,
                                         HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.of(req);   // 감사와 목표 연결 해제 REV 에 같은 값(NEXT 125 S3b)
        return run(req, bidCaseId, "UNCONFIRM", null, null, ui, false, me -> prep.unconfirm(me, actor, bidCaseId, body, ui));
    }

    /** 중단(미참여) — 개설 뒤, 영업팀장만, 사유 필수, 결재 없음. */
    @PostMapping("/bidcases/{bidCaseId}/prep/cancel")
    public Map<String, Object> abort(@PathVariable String bidCaseId, @RequestBody PrepIn.Reason body,
                                     HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.of(req);   // 감사와 목표 연결 해제 REV 에 같은 값(NEXT 125 S3b)
        return run(req, bidCaseId, "CANCEL", null, null, ui, false, me -> prep.abort(me, actor, bidCaseId, body, ui));
    }

    /** 개설 신청(4, BID_OPEN 상신). 결재자는 서버가 정한다. */
    @PostMapping("/bidcases/{bidCaseId}/prep/open-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> openRequest(@PathVariable String bidCaseId, @RequestBody PrepIn.Open body,
                                           HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "OPEN_REQUEST", null, me -> approvals.submitBidOpen(bidCaseId, body, actor));
    }

    /**
     * 사전준비 시작(결재 없는 담당자 지정, 사용자 11-25 NEXT 114) — CONFIRMED → IN_PROGRESS, 팀장 알림. 감사 행위 OPEN_START(화면 prep_detail·버튼 open_start 만 유효).
     * 성공 감사 줄은 서비스가 같은 트랜잭션에서 쓴다(감사가 실패하면 시작 전체가 되돌아가 500). 여기서는 실패 줄만 남긴다.
     */
    @PostMapping("/bidcases/{bidCaseId}/prep/start")
    public Map<String, Object> start(@PathVariable String bidCaseId, @RequestBody PrepIn.Open body,
                                     HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forStart(req);
        return run(req, bidCaseId, "OPEN_START", null, null, ui, true, me -> prep.start(me, actor, bidCaseId, body, ui));
    }

    /**
     * 담당자 변경(사용자 12-08) — 목표 건은 팀장 결재(ASSIGNEE_CHANGE, skip_approval = 시연 건너뛰기), 관심 건은 11-25 즉시 변경 그대로.
     * 현재 담당자·이 건의 영업팀장(관심 건은 ♥ 주인). 감사 행위 ASSIGNEE_CHANGE(성공 줄은 서비스 같은 트랜잭션, 실패 줄은 여기). 접근 이력에는 사번·사유를 남기지 않는다.
     */
    @PostMapping("/bidcases/{bidCaseId}/prep/assignees/change")
    public Map<String, Object> changeAssignees(@PathVariable String bidCaseId, @RequestBody(required = false) PrepIn.AssigneeChange body,
                                               HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forAssigneeChange(req);   // prep_detail/assignee_change 만 유효
        // 성공 감사 줄은 서비스가 같은 트랜잭션에서 쓴다(security 11-25 F2) — 여기서는 실패 줄만 남긴다
        return run(req, bidCaseId, "ASSIGNEE_CHANGE", null, null, ui, true, me -> approvals.submitPrepAssigneeChange(me, actor, bidCaseId, body, ui));
    }

    static final String GRANT_TASK = "VIEW_GRANT_PREP";
    static final String HISTORY_TASK = "VIEW_HISTORY";   // 184 S6 — 끝난 건 이력 열람(historyReadable)으로만 연 상세·이력의 감사 TASK_CD(서버 판정 근거)
    static final String PROPOSAL_TASK = "VIEW_PROPOSAL";   // 시나리오 ③ A1 — 제안서 담당 2구간 읽기(BID_PREP_ACT.TASK_CD, 20자 안)
    static final String PROPOSAL_HISTORY_TASK = "VIEW_PROP_HISTORY";   // 12-14 — 끝난 건 같은 팀 옛 제안서 담당 2구간 읽기(TASK_CD 20자 안)
    static final String PROPOSAL_TEAM_TASK = "VIEW_PROP_TEAM";   // 12-15 — 전산팀장이 팀원의 진행 중 건을 2구간 읽기(TASK_CD 20자 안)

    /** 상세(6) — PrepView + nobid_notice(입찰 없음 알림, 048). 비담당은 404. 접근 이력 DETAIL 끝에 nobid=Y|N|-(읽기 실패) 만 붙인다. 허가 열람(150 4단계)은 nobid=G·via=grant, 감사 TASK_CD=VIEW_GRANT_PREP. 제안서 담당(시나리오 ③ A1)은 nobid=P·via=proposal, TASK_CD=VIEW_PROPOSAL. */
    @GetMapping("/bidcases/{bidCaseId}/prep")
    public Map<String, Object> detail(@PathVariable String bidCaseId, HttpServletRequest req) {
        final String[] grant = {null};
        Map<String, Object> out = run(req, bidCaseId, "VIEW", null, null, PrepUiIds.of(req), false, () -> grant[0], me -> {
            Map<String, Object> d = prep.detail(me, bidCaseId);
            Object vb = d.get("view_basis");
            if (PrepService.VIEW_GRANT_PREP.equals(vb) || PrepService.VIEW_PROPOSAL.equals(vb) || PrepService.VIEW_HISTORY.equals(vb)
                    || PrepService.VIEW_PROPOSAL_HISTORY.equals(vb) || PrepService.VIEW_PROPOSAL_TEAM.equals(vb)) {   // 허가 열람·제안서 담당·끝난 건 이력 열람·같은 팀 옛 제안서 담당 — 입찰 없음 알림은 닫힘(withNobid 를 부르지 않고 nobid_notice 를 null 로 덮는다. 이력 경로는 requireVisible 이 withHistory=true 라 404 를 던지지 않으므로 이 덮어쓰기가 닫는 유일한 자리다)
                grant[0] = PrepService.VIEW_GRANT_PREP.equals(vb) ? GRANT_TASK : PrepService.VIEW_HISTORY.equals(vb) ? HISTORY_TASK
                        : PrepService.VIEW_PROPOSAL_HISTORY.equals(vb) ? PROPOSAL_HISTORY_TASK
                        : PrepService.VIEW_PROPOSAL_TEAM.equals(vb) ? PROPOSAL_TEAM_TASK : PROPOSAL_TASK;
                Map<String, Object> c = new LinkedHashMap<String, Object>(d);
                c.put("nobid_notice", null);
                return withSubmitDocs(bidCaseId, c);   // 숫자 3개만(사번·이름 없음)
            }
            return withSubmitDocs(bidCaseId, withNobid(me, bidCaseId, d));
        });
        Object n = out.get("nobid_notice");
        String flag = GRANT_TASK.equals(grant[0]) ? "G" : PROPOSAL_TASK.equals(grant[0]) ? "P" : HISTORY_TASK.equals(grant[0]) ? "H"   // 허가·제안서 담당·이력 열람 경로 — '-'(읽기 실패)와 구분
                : PROPOSAL_HISTORY_TASK.equals(grant[0]) ? "E" : PROPOSAL_TEAM_TASK.equals(grant[0]) ? "T"
                : n instanceof Map ? (Boolean.TRUE.equals(((Map<?, ?>) n).get("applicable")) ? "Y" : "N") : "-";
        req.setAttribute(AccessLogInterceptor.DETAIL, req.getAttribute(AccessLogInterceptor.DETAIL) + " nobid=" + flag);
        return out;
    }

    /** 과제 체크(7). */
    @PostMapping("/bidcases/{bidCaseId}/prep/tasks/{taskCd}/check")
    public Map<String, Object> check(@PathVariable String bidCaseId, @PathVariable String taskCd,
                                     HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "CHECK", auditTask(taskCd), me -> prep.setTask(me, actor, bidCaseId, taskCd, true));
    }

    /** 과제 체크 해제(7). */
    @PostMapping("/bidcases/{bidCaseId}/prep/tasks/{taskCd}/uncheck")
    public Map<String, Object> uncheck(@PathVariable String bidCaseId, @PathVariable String taskCd,
                                       HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "UNCHECK", auditTask(taskCd), me -> prep.setTask(me, actor, bidCaseId, taskCd, false));
    }

    /** 기획승인 요청(13, PREP_APPROVAL 상신). 결재자는 영업부장 고정. */
    @PostMapping("/bidcases/{bidCaseId}/prep/plan-approval-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> planApprovalRequest(@PathVariable String bidCaseId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "PLAN_REQUEST", null, me -> approvals.submitPrepApproval(bidCaseId, actor));
    }

    /** 제안서 작성하기(15) — WRITABLE → WRITING 과 세 팀 작업 생성. */
    @PostMapping("/bidcases/{bidCaseId}/prep/start-writing")
    public Map<String, Object> startWriting(@PathVariable String bidCaseId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "START_WRITING", null, me -> prep.startWriting(me, actor, bidCaseId));
    }

    /** 제안서 [제출](12-07, PREP_LEAD_CHECK) — 활성 담당 영업 → 영업팀장 확인 결재. 201 {req_id,status,auto_approved}. 성공 감사는 서비스(같은 트랜잭션), 실패 줄은 run. */
    @PostMapping("/bidcases/{bidCaseId}/prep/proposal-submit")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> proposalSubmit(@PathVariable String bidCaseId, @RequestBody(required = false) PrepIn.SubmitReq body,
                                              HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forProposalSubmit(req);
        return run(req, bidCaseId, PrepSubmitService.EV_SUBMIT, PrepSubmitService.TASK, null, ui, true,
                me -> approvals.submitProposalSubmit(bidCaseId, body, actor, ui));
    }

    /** 확정 취소(12-07, PREP_LEAD_REOPEN) — 활성 담당 영업 → 영업팀장 결재. 본문 {section_cd, reason, skip_approval}. 201 {req_id,status,auto_approved}. 감사·이력에 사유를 싣지 않는다. */
    @PostMapping("/bidcases/{bidCaseId}/prep/proposal-submit/reopen")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> proposalReopen(@PathVariable String bidCaseId, @RequestBody(required = false) PrepIn.ReopenReq body,
                                              HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.PROPOSAL_REOPEN_BUTTON);
        return run(req, bidCaseId, PrepSubmitService.EV_REOPEN_SUBMIT, PrepSubmitService.REOPEN_TASK, null, ui, true,
                me -> approvals.submitProposalReopen(bidCaseId, body, actor, ui));
    }

    /** 기관 제출일 적기(12-07) — 팀장 확인 뒤, 활성 담당 영업. 본문 {submitted_on, base_rev}. 감사·이력에 날짜 값을 싣지 않는다. */
    @PutMapping("/bidcases/{bidCaseId}/prep/proposal-submit/submitted-on")
    public Map<String, Object> proposalSubmittedOn(@PathVariable String bidCaseId, @RequestBody(required = false) PrepIn.SubmitDate body,
                                                   HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.SUBMITTED_ON_BUTTON);
        return run(req, bidCaseId, PrepSubmitService.EV_DATE, PrepSubmitService.DATE_TASK, null, ui, true,
                me -> prep.submittedOn(me, actor, bidCaseId, body, ui));
    }

    /** 이력(16). */
    @GetMapping("/bidcases/{bidCaseId}/prep/history")
    public List<Map<String, Object>> history(@PathVariable String bidCaseId, HttpServletRequest req) {
        final String[] grant = {null};
        return run(req, bidCaseId, "HISTORY", null, null, PrepUiIds.of(req), false, () -> grant[0], me -> {
            PrepService.HistoryView h = prep.historyView(me, bidCaseId);   // 판정·가리기·감사 표시가 한 호출의 같은 결과(security B-2)
            if (h.isGrant()) {
                grant[0] = GRANT_TASK;
            } else if (h.isHistory()) {
                grant[0] = HISTORY_TASK;
            }
            return h.getRows();
        });
    }

    /**
     * 입찰 없음 알림 [계속 작성](048) — 업무 상태는 바꾸지 않고 PREP_NOBID_ACK 한 줄. 새로 남기면 201, 이미 있으면 200 saved=false.
     * BID_PREP_ACT 에는 run() 이 NOBID_ACK 로 성공·실패를 남긴다. 접근 이력 DETAIL: 성공 {@code nobid-notice ack inst=<기관>},
     * 실패 {@code nobid-notice ack <상태> <CODE>}(코드만 — 공고 시각·이름·본문 없음, security 11-19 하-4).
     */
    @PostMapping("/bidcases/{bidCaseId}/prep/nobid-ack")
    public ResponseEntity<Map<String, Object>> nobidAck(@PathVariable String bidCaseId,
                                                        @RequestBody(required = false) PrepIn.NobidAck body,
                                                        HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.of(req);
        Map<String, Object> out;
        try {
            out = run(req, bidCaseId, "NOBID_ACK", null, me -> nobid.ack(me, actor, bidCaseId, body, ui));
        } catch (ApiException e) {
            req.setAttribute(AccessLogInterceptor.DETAIL, nobidFailDetail(e));   // 403 은 DENIED 줄이 따로 남고 API 줄은 생략된다
            throw e;
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "nobid-notice ack inst=" + out.get("institution_id"));
        boolean saved = Boolean.TRUE.equals(out.get("saved"));
        return ResponseEntity.status(saved ? HttpStatus.CREATED : HttpStatus.OK).body(out);
    }

    /**
     * 이사회 발표 대본 Word(NEXT 113 ⑤, T6 선택 과제) — 저장 없음. 손 입력 칸(PrepScriptIn)을 받아 docx 를 돌려준다. 열람 규칙은 상세와 같고(못 보면 404),
     * BID_PREP_ACT 에 SCRIPT_DOCX(과제 T6)로 성공·실패를 남긴다(화면 prep_detail·버튼 script_docx — PrepUiIds.forScript 만 유효).
     * 확정(CONFIRMED) 이사회 자료를 읽어 만들었으면 BOARD_MATERIAL_ACT 에도 SCRIPT_DOCX 한 줄(security 11-26 상) — 서비스(읽기 전용 트랜잭션) 밖,
     * 이 호출 안에서 쓰며 실패하면 500(fail-closed, 파일 안 나감). 접근 이력 DETAIL 끝에 {@code board=<자료 번호|-> snap=<판|-> form_ver=<요약 양식 판|-> draft=Y|N}
     * (숫자·Y/N만)을 붙인다. 손 입력 본문은 감사·접근 이력에 싣지 않는다.
     * 응답 헤더 X-Script-Draft: Y(이사회 자료·요약 양식 중 확정 아닌 것이 있어 제목에 [확정 전 초안] 표시) | N.
     */
    @PostMapping("/bidcases/{bidCaseId}/prep/board-script-docx")
    public ResponseEntity<byte[]> boardScriptDocx(@PathVariable String bidCaseId,
                                                  @RequestBody(required = false) PrepScriptIn body,
                                                  HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forScript(req);                                        // prep_detail/script_docx 만 유효
        // 이사회 자료 감사 줄용 — BID_PREP_ACT 줄과 같은 판정(prep_detail/script_docx 일 때만 유효, 그 밖은 UNKNOWN·ui_valid=0)
        BoardUiIds.Ui boardUi = ui.isValid() ? BoardUiIds.of(req, BoardUiIds.ACT_SCRIPT_DOCX) : BoardUiIds.unknown();
        final AtomicReference<List<String>> aiRef = new AtomicReference<List<String>>(Collections.<String>emptyList());
        PrepScriptService.DocOut out = run(req, bidCaseId, "SCRIPT_DOCX", "T6", null, ui, false, me -> {
            aiRef.set(ScriptAiFields.parse(body == null ? null : body.getAiFields()));   // 400 BAD_VALUE(key=ai_fields) — run 이 INVALID 로 남긴다
            try {
                return script.docx(me, bidCaseId, body);
            } catch (PrepScriptService.BuildFailed e) {   // 확정 자료를 읽다 문서 만들기가 실패 — 자료 감사에도 ERROR 한 줄(BID_PREP_ACT ERROR 는 run 이 남긴다)
                if (e.isBoardConfirmed() && e.getBoardId() != null) {
                    boardScriptAuditBestEffort(e.getBoardId(), "ERROR", actor, boardUi);
                }
                throw e;
            }
        });
        // BID_PREP_ACT OK 가 남은 뒤에 자료 감사 OK 를 쓴다 — 앞 기록이 실패하면 여기까지 오지 않아 자료 감사에만 OK 가 남는 엇갈림이 없다.
        // 이 기록이 실패하면 ERROR 를 시도하고 500(파일 안 나감, fail-closed).
        if (out.isBoardConfirmed() && out.getBoardId() != null) {
            try {
                boardAudit.record(boardAudit.before(String.valueOf(out.getBoardId())), "SCRIPT_DOCX", "OK", actor, boardUi);
            } catch (RuntimeException e) {
                boardScriptAuditBestEffort(out.getBoardId(), "ERROR", actor, boardUi);
                throw e;
            }
        }
        // 'AI 초안을 넣은 칸' 기록(사용자 결정 11-27: 넣은 뒤 사람이 고쳐 써도 AI 초안을 쓴 칸으로 남긴다) — 서버는 화면이 보낸 목록을
        // 그대로 기록하고 빈 칸만 제외한다(빈 칸에는 AI 글이 들어가지 않았다). 칸 키가 곧 ACTION_CD. 실패하면 500 — 파일 안 나감(fail-closed).
        List<String> ai = aiRef.get();
        for (String k : ai) {
            String v = "intro".equals(k) ? body.getIntro() : body.getEffect();
            if (v == null || v.trim().isEmpty()) {
                continue;
            }
            try {
                audit.record(caseKey(bidCaseId), ScriptAiFields.actionOf(k), "OK", prep.stateOf(bidCaseId), "T6", actor, ui);
            } catch (RuntimeException e) {
                logSuccessAuditFailure(ScriptAiFields.actionOf(k), bidCaseId, e);
                throw e;
            }
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, req.getAttribute(AccessLogInterceptor.DETAIL)
                + " board=" + (out.getBoardId() == null ? "-" : out.getBoardId())
                + " snap=" + (out.getBoardSnap() == null ? "-" : out.getBoardSnap())
                + " form_ver=" + (out.getFormVer() == null ? "-" : out.getFormVer())
                + " draft=" + (out.isDraft() ? "Y" : "N")
                + (ai.isEmpty() ? "" : " ai=" + String.join(",", ai)));
        String safe = (out.getInstName() == null ? "" : out.getInstName()).replaceAll("[^0-9A-Za-z가-힣]", "_");
        if (safe.length() > 40) {
            safe = safe.substring(0, 40);
        }
        String file = "발표대본_" + safe + (out.isDraft() ? "_초안" : "") + "_" + Times.todayKst().replace("-", "") + ".docx";
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"));
        h.setContentLength(out.getBytes().length);
        h.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"board_script.docx\"; filename*=UTF-8''" + encodeName(file));
        h.set(HttpHeaders.CACHE_CONTROL, "no-store");
        h.set(HttpHeaders.PRAGMA, "no-cache");
        h.set("X-Content-Type-Options", "nosniff");
        h.set("X-Script-Draft", out.isDraft() ? "Y" : "N");
        return new ResponseEntity<byte[]>(out.getBytes(), h, HttpStatus.OK);
    }

    // ── T3 확정본·첨부 원본(NEXT 71, 025) ────────────────────────────────

    /** T3 확정본 지정(8) — 활성 담당자. */
    @PutMapping("/bidcases/{bidCaseId}/prep/tasks/T3/confirmed-file")
    public Map<String, Object> setConfirmedFile(@PathVariable String bidCaseId, @RequestBody PrepIn.Attach body,
                                                HttpServletRequest req) {
        Actor actor = Actor.of(req);
        Long id = body == null || body.getAttachId() == null || body.getAttachId() < 1 ? null : body.getAttachId();
        return run(req, bidCaseId, "T3_SET", "T3", id, PrepUiIds.forT3Set(req), false,   // t3_set·prep_detail/next_t3_set 만 유효
                me -> prep.setConfirmedFile(me, actor, bidCaseId, body));
    }

    /** T3 확정본 해제(8). */
    @DeleteMapping("/bidcases/{bidCaseId}/prep/tasks/T3/confirmed-file")
    public Map<String, Object> clearConfirmedFile(@PathVariable String bidCaseId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "T3_CLEAR", "T3", null, me -> prep.clearConfirmedFile(me, actor, bidCaseId));
    }

    /** 첨부 올리기(9) — multipart {@code task_cd}(T3·T4)·{@code file}. 본문 상한은 BoardWriteLimitFilter. */
    @PostMapping("/bidcases/{bidCaseId}/prep/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> uploadAttachment(@PathVariable String bidCaseId,
                                                @RequestParam(name = "task_cd", required = false) String taskCd,
                                                @RequestParam(name = "file", required = false) MultipartFile file,
                                                @RequestParam(name = "rev_of", required = false) String revOf,
                                                @RequestParam(name = "base_rev", required = false) String baseRev,
                                                @RequestParam(name = "force", required = false) String force,
                                                HttpServletRequest req) {
        Actor actor = Actor.of(req);
        if (revOf != null && !revOf.trim().isEmpty()) {   // 새 판 올리기 — 같은 끝점·같은 감사 행위(ATTACH_UPLOAD), 첨부 번호 칸에 rev_of
            return run(req, bidCaseId, "ATTACH_UPLOAD", null, PrepAttachService.parseId(revOf.trim()),
                    me -> attach.uploadRevision(me, actor, bidCaseId, revOf.trim(), baseRev, force, file));
        }
        return run(req, bidCaseId, "ATTACH_UPLOAD", auditTask(taskCd), null,
                me -> attach.upload(me, actor, bidCaseId, taskCd, file));
    }

    /** 첨부 목록(10) — 활성 담당자·영업부장. 메타만. */
    @GetMapping("/bidcases/{bidCaseId}/prep/attachments")
    public List<Map<String, Object>> listAttachments(@PathVariable String bidCaseId, HttpServletRequest req) {
        return run(req, bidCaseId, "ATTACH_LIST", null, null, me -> attach.list(me, bidCaseId));
    }

    /** 선정 평가표 옮겨 오기 — 올려 둔 공고 원본·RFP 붙임서류에서 배점 표를 글자 그대로(LLM 없음). 열람 규칙은 첨부 목록과 같다. */
    @GetMapping("/bidcases/{bidCaseId}/prep/notice-scoring")
    public Map<String, Object> noticeScoring(@PathVariable String bidCaseId,
                                             @RequestParam(name = "table", required = false) String table,
                                             HttpServletRequest req) {
        return run(req, bidCaseId, "SCORING_READ", null, null, PrepUiIds.forScoring(req), false,
                me -> attach.scoring(me, bidCaseId, table));   // prep_detail/scoring_read(NEXT 121 하-3)
    }

    /**
     * 첨부 내려받기(11) — 활성 담당자·영업부장, 그 밖은 404. 확장자 없는 숫자 id URL. 성공·거부·은닉 모두 BID_PREP_ACT 에 남긴다(응답 전).
     * 헤더: attachment + filename*(UTF-8), application/octet-stream, Cache-Control: no-store.
     */
    @GetMapping("/bidcases/{bidCaseId}/prep/attachments/{attachId}/content")
    public ResponseEntity<byte[]> downloadAttachment(@PathVariable String bidCaseId, @PathVariable String attachId,
                                                     HttpServletRequest req) {
        PrepAttachService.Download d = run(req, bidCaseId, "ATTACH_DOWNLOAD", null, PrepAttachService.parseId(attachId),
                me -> attach.download(me, bidCaseId, attachId));
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        h.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodeName(d.getName()));
        h.set(HttpHeaders.CACHE_CONTROL, "no-store");
        h.set(HttpHeaders.PRAGMA, "no-cache");
        h.set("X-Content-Type-Options", "nosniff");
        return new ResponseEntity<>(d.getBytes(), h, HttpStatus.OK);
    }

    /** 첨부 무효 처리(12) — 올린 담당자, 확정본이면 409. */
    @PostMapping("/bidcases/{bidCaseId}/prep/attachments/{attachId}/void")
    public Map<String, Object> voidAttachment(@PathVariable String bidCaseId, @PathVariable String attachId,
                                              @RequestBody(required = false) PrepIn.Reason body, HttpServletRequest req) {   // 사유 선택 — 본문 없는 요청도 허용
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "ATTACH_VOID", null, PrepAttachService.parseId(attachId),
                me -> attach.voidAttach(me, actor, bidCaseId, attachId, body));
    }

    /** 판 이력(123) — 어느 판 번호든 받는다. 옛 판 내려받기는 …/{attachId}/content 를 그대로 쓴다. */
    @GetMapping("/bidcases/{bidCaseId}/prep/attachments/{attachId}/revisions")
    public List<Map<String, Object>> attachmentRevisions(@PathVariable String bidCaseId, @PathVariable String attachId,
                                                         HttpServletRequest req) {
        return run(req, bidCaseId, "ATTACH_REVISIONS", null, PrepAttachService.parseId(attachId),
                me -> attach.revisions(me, bidCaseId, attachId));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.kbstar.kgi.ggreport.web.service.CoeditService coedit;

    /**
     * 웹에서 함께 고치기(OnlyOffice) 편집기 설정(12-22) — 열람 규칙(못 보면 404), 담당자·잠김 아님·확정본 아님이면 edit, 그 밖은 view.
     * 꺼짐 404 FEATURE_OFF, 문서 서버 안 닿음 503 COEDIT_UNAVAILABLE. 응답 config 의 url·callbackUrl 에 서명 링크가 있다 — 접근 이력에는 본문이 남지 않는다.
     */
    @GetMapping("/bidcases/{bidCaseId}/prep/attachments/{attachId}/coedit-config")
    public ResponseEntity<Map<String, Object>> coeditConfig(@PathVariable String bidCaseId, @PathVariable String attachId, HttpServletRequest req) {
        Map<String, Object> out = run(req, bidCaseId, "COEDIT_OPEN", null, PrepAttachService.parseId(attachId),
                me -> coedit.config(me, bidCaseId, attachId));
        HttpHeaders h = new HttpHeaders();
        h.set(HttpHeaders.CACHE_CONTROL, "no-store");
        return new ResponseEntity<>(out, h, HttpStatus.OK);
    }

    /** 5·6·7단계 문서 확정본 지정(123) — 활성 담당자. T3 는 기존 …/tasks/T3/confirmed-file. */
    @PutMapping("/bidcases/{bidCaseId}/prep/attachments/{attachId}/confirmed")
    public Map<String, Object> setDocConfirmed(@PathVariable String bidCaseId, @PathVariable String attachId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "DOC_CONFIRM_SET", null, PrepAttachService.parseId(attachId),
                me -> attach.setDocConfirmed(me, actor, bidCaseId, attachId));
    }

    /** 5·6·7단계 문서 확정본 해제(123) — 활성 담당자. */
    @DeleteMapping("/bidcases/{bidCaseId}/prep/attachments/{attachId}/confirmed")
    public Map<String, Object> clearDocConfirmed(@PathVariable String bidCaseId, @PathVariable String attachId, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        return run(req, bidCaseId, "DOC_CONFIRM_CLEAR", null, PrepAttachService.parseId(attachId),
                me -> attach.clearDocConfirmed(me, actor, bidCaseId, attachId));
    }

    // ── 11단계 제출서류(NEXT 133, 069·071·075 — 사용자 11-29: 파일 올리기 없는 체크리스트) ──
    // 감사 머리글은 화면 prep_detail + 끝점별 전용 버튼(PrepUiIds.forSubmitDoc — 짝이 틀리면 UNKNOWN·ui_valid=false 로 남기고 거절하지 않는다).
    // 쓰기 끝점의 성공 감사 줄은 서비스가 같은 트랜잭션에서 쓰고(okInService=true, security C6) 여기서는 실패 줄만 남긴다. 목록(읽기)은 run 이 응답 전에 남긴다.

    /** 제출서류 목록(1) — 열람: 활성 담당자·자기 팀 영업팀장·영업부장(그 밖은 404). */
    @GetMapping("/bidcases/{bidCaseId}/prep/submit-docs")
    public Map<String, Object> submitDocList(@PathVariable String bidCaseId, HttpServletRequest req) {
        Map<String, Object> out = run(req, bidCaseId, "SD_LIST", "SUBMIT", null, PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_OPEN), false,
                me -> submitDocs.list(me, bidCaseId));
        if ("PROPOSAL_ASSIGNEE".equals(out.get("view_basis")) || "PROPOSAL_HISTORY".equals(out.get("view_basis"))
                || "PROPOSAL_TEAM".equals(out.get("view_basis"))) {   // 150 — 제안서 담당자 읽기 경로 표시(사번·본문 없음)
            req.setAttribute(AccessLogInterceptor.DETAIL, req.getAttribute(AccessLogInterceptor.DETAIL) + " via=proposal");
        }
        return out;
    }

    /** 제출서류 여러 줄 추가(2) — 활성 담당자. */
    @PostMapping("/bidcases/{bidCaseId}/prep/submit-docs/items")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> submitDocAdd(@PathVariable String bidCaseId, @RequestBody(required = false) PrepIn.DocAdd body,
                                            HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_ADD);
        return run(req, bidCaseId, "SD_ITEM_ADD", "SUBMIT", null, ui, true, me -> submitDocs.addItems(me, actor, bidCaseId, body, ui));
    }

    /** 제출서류 수정·위치(3) — 활성 담당자. */
    @PutMapping("/bidcases/{bidCaseId}/prep/submit-docs/items/{itemId}")
    public Map<String, Object> submitDocEdit(@PathVariable String bidCaseId, @PathVariable String itemId,
                                             @RequestBody(required = false) PrepIn.DocEdit body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_EDIT);
        return run(req, bidCaseId, "SD_ITEM_EDIT", "SUBMIT", null, ui, true, me -> submitDocs.editItem(me, actor, bidCaseId, itemId, body, ui));
    }

    /** 제출서류 미사용으로(4, 084) — 활성 담당자. 지우기 대신(예전 …/delete 끝점은 없앴다). 본문 {base_rev}. */
    @PostMapping("/bidcases/{bidCaseId}/prep/submit-docs/items/{itemId}/unuse")
    public Map<String, Object> submitDocUnuse(@PathVariable String bidCaseId, @PathVariable String itemId,
                                              @RequestBody(required = false) PrepIn.DocDelete body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_UNUSE);
        return run(req, bidCaseId, "SD_ITEM_UNUSE", "SUBMIT", null, ui, true, me -> submitDocs.setUnused(me, actor, bidCaseId, itemId, body, true, ui));
    }

    /** 제출서류 준비 서류로 올리기(4, 084) — 활성 담당자. 미사용을 되돌린다. 본문 {base_rev}. */
    @PostMapping("/bidcases/{bidCaseId}/prep/submit-docs/items/{itemId}/restore")
    public Map<String, Object> submitDocRestore(@PathVariable String bidCaseId, @PathVariable String itemId,
                                                @RequestBody(required = false) PrepIn.DocDelete body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_RESTORE);
        return run(req, bidCaseId, "SD_ITEM_RESTORE", "SUBMIT", null, ui, true, me -> submitDocs.setUnused(me, actor, bidCaseId, itemId, body, false, ui));
    }

    /** 준비됨 체크·해제(5) — 활성 담당자. 본문 {base_rev, checked}. 성공 감사는 서비스(같은 트랜잭션), 실패 줄은 run. */
    @PutMapping("/bidcases/{bidCaseId}/prep/submit-docs/items/{itemId}/check")
    public Map<String, Object> submitDocCheck(@PathVariable String bidCaseId, @PathVariable String itemId,
                                              @RequestBody(required = false) PrepIn.DocCheck body, HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_CHECK);
        return run(req, bidCaseId, "SD_ITEM_CHECK", "SUBMIT", null, ui, true, me -> submitDocs.checkItem(me, actor, bidCaseId, itemId, body, ui));
    }

    /**
     * 공고에서 가져오기(NEXT 133 2차, 083) — 활성 담당자. 본문 {trigger: SELECTED|AUTO(무시), base_run_id, attach_id, list_key, candidates[cand_no]}. 성공 감사는 서비스(같은 트랜잭션), 실패 줄(403·404·409 BUSY/STALE_IMPORT)은 run.
     * 파일을 읽기 전에 열람 404 → 담당 403 → 상태 409 → 입력 400 을 끝낸다. 후보는 GET …/import/candidates 로 먼저 본다.
     */
    @PostMapping("/bidcases/{bidCaseId}/prep/submit-docs/import")
    public Map<String, Object> submitDocImport(@PathVariable String bidCaseId, @RequestBody(required = false) PrepIn.DocImport body,
                                               HttpServletRequest req) {
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_IMPORT);
        return run(req, bidCaseId, "SD_IMPORT", "SUBMIT", null, ui, true, me -> importer.runImport(me, actor, bidCaseId, body, ui));
    }

    /** 공고에서 읽은 후보 보기(저장 없음) — 활성 담당자. 반영은 POST …/import(trigger SELECTED). 읽기 감사(SD_CANDIDATES)는 run 이 응답 전에(본문·후보 글 없음, 첨부 번호만). */
    @GetMapping("/bidcases/{bidCaseId}/prep/submit-docs/import/candidates")
    public Map<String, Object> submitDocCandidates(@PathVariable String bidCaseId, HttpServletRequest req) {
        return run(req, bidCaseId, "SD_CANDIDATES", "SUBMIT", null, PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_CANDIDATES), false,
                me -> importer.candidates(me, bidCaseId));
    }

    /** 가져온 원문 줄(선택지 R2) — 열람 규칙은 목록과 같다(그 밖 404). 읽기 감사는 run 이 응답 전에. */
    @GetMapping("/bidcases/{bidCaseId}/prep/submit-docs/import/{runId}/lines")
    public Map<String, Object> submitDocSource(@PathVariable String bidCaseId, @PathVariable String runId, HttpServletRequest req) {
        return run(req, bidCaseId, "SD_SOURCE_READ", "SUBMIT", null, PrepUiIds.forSubmitDoc(req, PrepUiIds.SD_SOURCE), false,
                me -> submitDocs.sourceLines(me, bidCaseId, runId));
    }

    /** 이사회 자료 감사(SCRIPT_DOCX) 실패 줄 —기록이 실패해도 원래 오류를 덮지 않는다(예외 종류만 로그). */
    private void boardScriptAuditBestEffort(Long boardId, String outcome, Actor actor, BoardUiIds.Ui ui) {
        try {
            boardAudit.record(boardAudit.before(String.valueOf(boardId)), "SCRIPT_DOCX", outcome, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("이사회 자료 감사(SCRIPT_DOCX {})를 남기지 못했다: cause={}", outcome, ex.getClass().getSimpleName());
        }
    }

    /** RFC 5987 값 인코딩(filename*) — 공백은 %20, '*' 는 %2A. */
    private static String encodeName(String name) {
        try {
            return URLEncoder.encode(name, "UTF-8").replace("+", "%20").replace("*", "%2A");
        } catch (UnsupportedEncodingException never) {
            throw new IllegalStateException(never);   // UTF-8 은 모든 JRE 에 있다
        }
    }

    // ── 내부 ────────────────────────────────────────────────────────────

    /**
     * 상세에 입찰 없음 알림을 붙인다 — 별도 빈·트랜잭션이라 DB 오류(표 미적용 등)면 null 로 두고 상세는 그대로 낸다(근거 없는 단정 금지, design 11-19).
     * 서비스가 돌려준 맵은 고치지 않고 복사한다.
     */
    private Map<String, Object> withNobid(SysUser me, String bid, Map<String, Object> detail) {
        Map<String, Object> n = null;
        try {
            n = nobid.view(me, bid);
        } catch (DataAccessException e) {
            LOG.warn("입찰 없음 알림을 읽지 못했다(상세는 그대로): case={} cause={}", caseKey(bid), e.getClass().getSimpleName());
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>(detail);
        out.put("nobid_notice", n);
        return out;
    }

    /**
     * 상세에 11단계 제출서류 숫자 3개(submit_docs: listed·req_total·req_ready)를 붙인다 — 별도 빈·트랜잭션이라 DB 오류(표 미적용 등)면 null 로 두고 상세는 그대로 낸다.
     * 숫자만 싣는다(서류 이름·파일 이름 없음) — 상세 열람 규칙을 prep.detail 이 이미 통과시켰다. 서비스가 돌려준 맵은 고치지 않고 복사한다.
     */
    private Map<String, Object> withSubmitDocs(String bid, Map<String, Object> detail) {
        Map<String, Object> d = null;
        try {
            d = submitDocs.detailSummary(bid);
        } catch (DataAccessException e) {
            LOG.warn("제출서류 숫자를 읽지 못했다(상세는 그대로): case={} cause={}", caseKey(bid), e.getClass().getSimpleName());
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>(detail);
        out.put("submit_docs", d);
        return out;
    }

    private static String nobidFailDetail(ApiException e) {
        return failDetail("nobid-notice ack", e);
    }

    /** "<op> <상태> <code>" — code 는 대문자·밑줄만. 없으면 상태만. */
    private static String failDetail(String op, ApiException e) {
        String code = null;
        Object d = e.getDetailObject();
        if (d instanceof Map) {
            Object c = ((Map<?, ?>) d).get("code");
            if (c instanceof String && CODE.matcher((String) c).matches()) {
                code = (String) c;
            }
        }
        return op + " " + e.getStatus() + (code == null ? "" : " " + code);
    }

    /** 감사 칸(BID_PREP_ACT.TASK_CD, 20자)에 넣을 과제 코드 — 형식 밖(길이·문자)이면 null. 경로 변수 원문을 그대로 저장하지 않는다(security F5). */
    private static String auditTask(String taskCd) {
        return taskCd != null && taskCd.matches("[A-Z0-9_]{1,20}") ? taskCd : null;
    }

    /**
     * 건 단위 행위 공통 틀 — 활성 사용자 확인(401/403 DENIED) → 행위 직전 상태 잡기 → 실행 → BID_PREP_ACT 기록(성공·실패 모두).
     * 실패 감사가 실패해도 원래 응답을 덮지 않는다.
     * 서비스가 던진 403 은 DENIED 로 접근 이력에도 남긴다. 성공한 읽기도 응답 전에 기록한다(기록이 실패하면 500, 데이터 안 나감).
     */
    private <T> T run(HttpServletRequest req, String bid, String action, String taskCd, Function<SysUser, T> fn) {
        return run(req, bid, action, taskCd, null, fn);
    }

    /** 첨부 번호(attachId)를 아는 행위용 — 감사 표에 번호를 남긴다(파일 이름은 남기지 않는다). 올리기처럼 번호가 결과에서 나오면 결과의 attach_id 를 쓴다. */
    private <T> T run(HttpServletRequest req, String bid, String action, String taskCd, Long attachId,
                      Function<SysUser, T> fn) {
        return run(req, bid, action, taskCd, attachId, PrepUiIds.of(req), false, fn);
    }

    /**
     * 공통 본체. okInService=true 면 성공(OK) 감사 줄을 서비스가 같은 트랜잭션에서 이미 썼으므로 여기서는 쓰지 않는다(사전준비 시작 — security 11-25).
     * 실패 줄(DENIED·HIDDEN·BLOCKED·INVALID·ERROR)은 어느 경우든 여기서 따로 커밋해 남긴다. ui 는 서비스에 넘기는 것과 같은 값을 쓴다.
     */
    private <T> T run(HttpServletRequest req, String bid, String action, String taskCd, Long attachId,
                      BoardUiIds.Ui ui, boolean okInService, Function<SysUser, T> fn) {
        return run(req, bid, action, taskCd, attachId, ui, okInService, null, fn);
    }

    /** okTask — 성공 줄의 TASK_CD 를 fn 실행 뒤에 정한다(150 4단계 허가 열람 VIEW_GRANT_PREP). null 이거나 값이 null 이면 taskCd 그대로. */
    private <T> T run(HttpServletRequest req, String bid, String action, String taskCd, Long attachId,
                      BoardUiIds.Ui ui, boolean okInService, Supplier<String> okTask, Function<SysUser, T> fn) {
        Actor actor = Actor.of(req);
        String auditBid = caseKey(bid);   // 경로 원문이 형식 밖이면 NONE — 감사 칸에 자유 문구를 넣지 않는다(security 11-15)
        SysUser me;
        try {
            me = guard.requireActiveUser(req);
        } catch (ApiException e) {
            if (e.getStatus() == 403) {   // 사번이 확인된 비활성·미등록만 ACT(BoardMaterial·ApprovalLine 과 같음). 401 은 ACCESS_LOG 에만
                auditFailure(auditBid, action, "DENIED", null, taskCd, attachId, actor, ui);
            }
            throw e;
        }
        String before;
        try {
            before = prep.stateOf(bid);
        } catch (RuntimeException e) {   // 상태 조회의 DB 오류도 ERROR 로 남긴다
            auditFailure(auditBid, action, "ERROR", NO_CASE, taskCd, attachId, actor, ui);
            throw e;
        }
        T out;
        try {
            out = fn.apply(me);
        } catch (ApiException e) {
            if (e.getStatus() != 401) {
                auditFailure(auditBid, action, PrepAudit.outcomeOf(e.getStatus()), before, taskCd, attachId, actor, ui);
            }
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        } catch (RuntimeException e) {   // DB 오류 등 — ERROR 로 남기고 그대로 던진다
            auditFailure(auditBid, action, "ERROR", before, taskCd, attachId, actor, ui);
            throw e;
        }
        Long aid = attachId;
        if (aid == null && out instanceof Map) {
            Object v = ((Map<?, ?>) out).get("attach_id");
            aid = v instanceof Long ? (Long) v : null;
        }
        if (!okInService) {
            try {
                String ot = okTask == null ? null : okTask.get();
                audit.record(bid, action, "OK", before, ot != null ? ot : taskCd, aid, actor, ui);
            } catch (RuntimeException e) {
                logSuccessAuditFailure(action, bid, e);
                throw e;
            }
        }
        String via = okTask == null ? null : okTask.get();
        String viaTag = via == null ? "" : PROPOSAL_TASK.equals(via) ? " via=proposal"
                : PROPOSAL_HISTORY_TASK.equals(via) ? " via=proposal_history" : PROPOSAL_TEAM_TASK.equals(via) ? " via=proposal_team" : " via=grant";   // via=proposal 은 제출서류 목록과 같은 표시
        req.setAttribute(AccessLogInterceptor.DETAIL, "prep case=" + bid + " state=" + before + " code=" + action + viaTag);
        return out;
    }

    /** 성공 줄(OK) 감사 실패 시 ERROR 한 줄 — 호출자는 이어서 예외를 다시 던져 500(fail-closed). 건 칸은 caseKey 규칙, 예외는 클래스 이름만(사번·메시지·스택 없음). */
    private static void logSuccessAuditFailure(String action, String bid, RuntimeException e) {
        LOG.error("사전준비 성공 감사를 남기지 못했다(응답 500): action={} case={} cause={}",
                action, caseKey(bid), e.getClass().getSimpleName());
    }

    /**
     * 실패 시도를 BID_PREP_ACT 에 남긴다. before 가 null 이면(앞단 거부·확정 실패) 여기서 건 상태를 읽는다(건 없음이면 NONE).
     * 기록이 실패해도 원래 응답(403·404·409…)을 덮지 않는다 — 서버 로그에 예외 종류만(ApprovalLineController.auditPrepFailure 와 같음).
     */
    private void auditFailure(String bid, String action, String outcome, String before, String taskCd, Long attachId,
                              Actor actor, BoardUiIds.Ui ui) {
        try {
            String st = before != null ? before : NO_CASE.equals(bid) ? NO_CASE : prep.stateOf(bid);
            audit.record(bid, action, outcome, st, taskCd, attachId, actor, ui);
        } catch (RuntimeException ex) {
            LOG.warn("사전준비 실패 감사를 남기지 못했다: action={} outcome={} cause={}", action, outcome, ex.getClass().getSimpleName());
        }
    }

    /** 제안 확정 실패 줄의 건 칸 — 본문 bid_case_id 가 건 번호 형식이면 그 값, 아니면 NONE. 기관 id·자유 문구는 넣지 않는다. */
    private static String confirmKey(PrepIn.Confirm body) {
        return caseKey(body == null ? null : body.getBidCaseId());
    }

    /** 감사 칸용 건 번호 — 건 번호 형식([A-Za-z0-9._-]{1,64})이면 그 값, 아니면 NONE. */
    private static String caseKey(String bid) {
        String b = bid == null ? "" : bid.trim();
        return b.matches("[A-Za-z0-9._-]{1,64}") ? b : NO_CASE;
    }

    /** 서비스의 역할 403 을 DENIED 로 접근 이력에 남긴다(BidAssignmentController 와 같은 방식). */
    private <T> T denyLogged(HttpServletRequest req, Supplier<T> action) {
        try {
            return action.get();
        } catch (ApiException e) {
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        }
    }
}
