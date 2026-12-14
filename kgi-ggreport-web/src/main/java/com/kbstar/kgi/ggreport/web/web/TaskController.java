package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.domain.TaskActorIn;
import com.kbstar.kgi.ggreport.web.domain.TaskApprovalIn;
import com.kbstar.kgi.ggreport.web.domain.TaskDraftIn;
import com.kbstar.kgi.ggreport.web.domain.TaskDetail;
import com.kbstar.kgi.ggreport.web.domain.TaskReopenIn;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.dto.HandoffResponse;
import com.kbstar.kgi.ggreport.web.dto.TaskFileEntry;
import com.kbstar.kgi.ggreport.web.dto.TaskListRow;
import com.kbstar.kgi.ggreport.web.service.DesignReviewService;
import com.kbstar.kgi.ggreport.web.service.DocCheckService;
import com.kbstar.kgi.ggreport.web.service.HandoffService;
import com.kbstar.kgi.ggreport.web.support.DesignUiIds;
import com.kbstar.kgi.ggreport.web.support.DocCheckUiIds;
import com.kbstar.kgi.ggreport.web.service.TaskCommandService;
import com.kbstar.kgi.ggreport.web.service.TaskFileService;
import com.kbstar.kgi.ggreport.web.service.TaskQueryService;
import com.kbstar.kgi.ggreport.web.service.TaskBoardService;
import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;

/**
 * 역할별 작업 목록 — <b>기관 횡단</b>이다. 골든 {@code 26}.
 *
 * <p>{@code team} 은 필수다. {@code status} 는 여러 개 올 수 있고, 없으면 상태로
 * 거르지 않는다.
 *
 * <p>결재 흐름(임시저장·제출·결재)이 여기 있다 — 골든 {@code 15}~{@code 23}.
 * 읽기 네 끝점(상세·handoff·files·files/{name})은 {@link TaskReadGate} 가 신원·범위를 본다(security F2).
 *
 * <p>⚠️ <b>{@code X-User-Id} 헤더는 필수다</b>(빠지면 400 — 예전 계약). 단 쓰기(임시저장·파일·제출)의 신원은
 * {@link TeamTaskGate} 가 X-Emp-No 와 USERS 로 정한다 — 헤더·본문의 {@code by} 는 담당 비교·선점에 쓰지 않는다.
 */
@RestController
@RequestMapping("/tasks")
public class TaskController {

    private static final Logger LOG = LoggerFactory.getLogger(TaskController.class);

    private final TaskQueryService tasks;
    private final TaskCommandService commands;
    private final TaskFileService files;
    private final HandoffService handoffs;
    private final MenuGuard guard;
    private final DesignGate gate;
    private final DesignReviewService design;
    private final DocCheckService docChecks;
    private final TeamTaskGate writers;
    private final TaskBoardService boards;
    private final TaskReadGate readers;   // security F2(12-11) — 읽기 네 끝점

    public TaskController(TaskQueryService tasks, TaskCommandService commands,
                          TaskFileService files, HandoffService handoffs, MenuGuard guard,
                          DesignGate gate, DesignReviewService design, DocCheckService docChecks,
                          TeamTaskGate writers, TaskBoardService boards, TaskReadGate readers) {
        this.readers = readers;
        this.boards = boards;
        this.writers = writers;
        this.docChecks = docChecks;
        this.gate = gate;
        this.design = design;
        this.guard = guard;
        this.tasks = tasks;
        this.commands = commands;
        this.files = files;
        this.handoffs = handoffs;
    }

    @GetMapping
    public List<TaskListRow> list(
            @RequestParam("team") String team,
            @RequestParam(name = "status", required = false) List<String> status) {
        if (team.isEmpty()) {
            throw ApiException.badRequest("team이 비어 있습니다");
        }
        return tasks.listForTeam(team, status);
    }

    /**
     * 작업함 목록 표(사용자 12-11 A안) — 내 업무(scope=mine, 기본)·우리 팀 업무(scope=team, 조직 범위는 TaskBoardService).
     * 401/403 은 MenuGuard(tasks, 접근 이력 DENIED). 영업부장·임원은 메뉴 없이 읽기 전용으로 통과한다(사용자 12-11). /tasks?team= (골든 26)은 그대로다.
     * 접근 이력 DETAIL = 범위(고정 열거)와 줄 수만 — 이름·건 번호·쿼리 원문 없음(security F9). ⚠️ X-Emp-No 자기신고.
     */
    @GetMapping("/board")
    public Map<String, Object> board(@RequestParam(name = "scope", required = false) String scope,
                                     HttpServletRequest req, HttpServletResponse res) {
        SysUser me = guard.requireUserOrRole(req, "tasks", TaskBoardService.VIEWER_ROLES);   // 영업부장·임원 = 읽기 전용(메뉴 안 켬)
        String s = scope == null || scope.isEmpty() ? null : scope;                         // null = 역할별 기본(쓰는 역할 mine, 읽기 전용 team)
        if (s != null && !TaskBoardService.SCOPE_MINE.equals(s) && !TaskBoardService.SCOPE_TEAM.equals(s)) {
            throw ApiException.badRequest("scope 값이 올바르지 않습니다");
        }
        res.setHeader("Cache-Control", "no-store");
        Map<String, Object> out = boards.board(me, s);
        req.setAttribute(AccessLogInterceptor.DETAIL, "task board scope=" + out.get("scope") + " rows=" + ((List<?>) out.get("items")).size());
        return out;
    }

    /** 작업 상세 — 본문 + 그 작업에 달린 기록. 없으면 404. */
    @GetMapping("/{taskId}")
    public TaskDetail detail(@PathVariable String taskId, HttpServletRequest req) {
        readers.require(req, taskId, false);
        return tasks.detail(taskId);
    }

    /**
     * 이관 패키지 — 디자이너가 "무엇을 받았고 누구에게 물어야 하나"를 보는 화면의 재료.
     *
     * <p>같은 공고의 <b>다른 팀</b> 작업(본문 + 첨부 + 문의처)과 산출물
     * ({@code scoring}·{@code coverage}·{@code pptxPath})을 한 번에 싣는다.
     * 산출물 <b>본문</b>은 여기서 주지 않는다 — {@code GET /documents?path=} 가 한다.
     */
    @GetMapping("/{taskId}/handoff")
    public HandoffResponse handoff(@PathVariable String taskId, HttpServletRequest req) {
        readers.require(req, taskId, true);   // 같은 건 다른 파트 본문을 싣는다 — 본부장 IT 근거만으로는 안 된다
        return handoffs.of(taskId);
    }

    // ── 첨부(디자이너 작업물) — Task 5B.1 ────────────────────────────────
    // ⚠️ 경로 위생은 support/TaskFiles 가 끝낸다. 여기서 파일명을 다시 조립하지 말 것.

    /**
     * 업로드({@code multipart}). 폼의 {@code by} 는 받지 않는다 — 신원은 {@link TeamTaskGate} 가 정한다.
     *
     * <p>{@code 201} 이고, 같은 이름을 덮어썼으면 응답의 {@code replaced} 로 알린다 —
     * <b>조용히 덮어쓰지 않는다.</b>
     */
    @PostMapping("/{taskId}/files")
    @ResponseStatus(HttpStatus.CREATED)
    public TaskFileEntry upload(@PathVariable String taskId,
                                @RequestParam("file") MultipartFile file,
                                @RequestHeader("X-User-Id") String userId,
                                HttpServletRequest req) throws IOException {
        // 누가 올렸는지는 서버가 정한다(TeamTaskGate — 디자이너 작업은 M2 그대로). 폼의 by·X-User-Id 는 쓰지 않는다.
        String actor = writers.writeActor(req, taskId);
        return files.save(taskId, actor, file.getOriginalFilename(), file.getBytes());
    }

    @GetMapping("/{taskId}/files")
    public List<TaskFileEntry> fileList(@PathVariable String taskId, HttpServletRequest req) {
        readers.require(req, taskId, false);
        return files.listing(taskId);
    }

    /**
     * 내려받기.
     *
     * <p>⚠️ 한글 파일명은 {@code Content-Disposition} 에 그대로 실을 수 없다(헤더는
     * ASCII 다). RFC 5987 의 {@code filename*=UTF-8''…} 로 싣는다 — 이걸 빼면
     * 브라우저가 이름을 깨뜨리거나 {@code taskId} 를 파일명으로 저장한다.
     */
    @GetMapping("/{taskId}/files/{name}")
    public ResponseEntity<Resource> download(@PathVariable String taskId,
                                             @PathVariable String name, HttpServletRequest req) {
        readers.require(req, taskId, false);
        File file = files.resolve(taskId, name);
        String encoded;
        try {
            encoded = URLEncoder.encode(file.getName(), "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException never) {
            throw new IllegalStateException(never);   // UTF-8 은 항상 있다
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.length())
                .body(new FileSystemResource(file));
    }

    /** 삭제. 쿼리의 {@code by} 는 받지 않는다. */
    @DeleteMapping("/{taskId}/files/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFile(@PathVariable String taskId,
                           @PathVariable String name,
                           @RequestHeader("X-User-Id") String userId,
                           HttpServletRequest req) {
        files.remove(taskId, writers.writeActor(req, taskId), name);   // 신원은 서버가 정한다(TeamTaskGate)
    }

    /** 임시저장 — 골든 {@code 15}. 기록을 남기지 않고, 첫 저장이 담당을 선점한다. */
    @PatchMapping("/{taskId}/draft")
    public Task draft(@PathVariable String taskId,
                      @RequestBody TaskDraftIn body,
                      @RequestHeader("X-User-Id") String userId,
                      HttpServletRequest req) {
        body.setBy(writers.writeActor(req, taskId));   // 서버가 정한 신원으로 덮어쓴다 — 요청 by 무시
        return commands.patchDraft(taskId, body, userId);
    }

    /**
     * 제출 — 골든 {@code 16}. 본문은 <b>없어도 된다</b>(원본 {@code TaskActorIn | None}).
     * 본문의 {@code by} 는 와도 쓰지 않는다 — 신원은 {@link TeamTaskGate} 가 정한다.
     */
    @PostMapping("/{taskId}/submit")
    public Task submit(@PathVariable String taskId,
                       @RequestBody(required = false) TaskActorIn body,
                       @RequestHeader("X-User-Id") String userId,
                       HttpServletRequest req) {
        if (design.isDesignerTask(taskId)) {
            // 디자이너 제출은 디자인 검토 흐름의 [디자인 작업 완료]로 위임한다(회차 열기·사람별 쪽지·DSN_COMPLETE 감사). 예전 화면도 이 경로로 들어온다.
            // X-Emp-No 가 필수가 된다(401). 응답은 예전과 같은 Task 모양이다.
            final String id = taskId;
            gate.run(req, DesignReviewService.A_COMPLETE, DesignGate.key(taskId), null, (me, actor, ui) -> {
                Task t0 = design.taskOf(id);   // NEXT 196 F1 — 트랜잭션 밖에서(서비스 첫 DB 문장 = 건 행 잠금)
                return design.complete(me, actor, ui, id, t0 == null ? null : t0.getBidCaseId());
            });
            Task done = design.taskOf(taskId);
            auditOpenFindings(taskId, req);
            return done;
        }
        Task done = commands.submit(taskId, writers.writeActor(req, taskId), userId);   // 요청 by 무시
        auditOpenFindings(taskId, req);
        return done;
    }

    /** 제출이 성공한 뒤에만 — 점검에서 미확인·점검 못 함이 남았으면 DOC_CHECK_LOG 에 SUBMIT_OPEN(NEXT 106). 실패해도 제출 응답은 그대로. */
    private void auditOpenFindings(String taskId, HttpServletRequest req) {
        try {
            docChecks.recordSubmit(taskId, Actor.of(req), DocCheckUiIds.of(req));
        } catch (RuntimeException e) {
            LOG.warn("doc-check submit audit failed task={} type={}", DesignGate.key(taskId), e.getClass().getSimpleName());
        }
    }

    /** 결재 — 골든 {@code 17}. {@code approved=false} 면 반려 사유가 담당자에게 간다. */
    @PostMapping("/{taskId}/approve")
    public Task approve(@PathVariable String taskId,
                        @RequestBody TaskApprovalIn body,
                        @RequestHeader(name = "X-User-Id", required = false) String userId,
                        HttpServletRequest req) {
        // 401/403 은 MenuGuard 가(접근 이력 DENIED). 역할·본인 검사는 서비스가 결재 단계를 보고 한다.
        SysUser approver = guard.requireUser(req, "approvals");
        try {
            Task t0 = design.taskOf(taskId);   // NEXT 196 — 건 번호는 트랜잭션 밖에서 먼저 읽는다(서비스 첫 DB 문장 = 건 행 잠금, reopen 과 같은 이유)
            return commands.approve(taskId, t0 == null ? null : t0.getBidCaseId(), body, userId, approver, Actor.of(req), DesignUiIds.of(req));
        } catch (ApiException e) {
            gate.auditApproveFailure(req, taskId, body.isApproved(), e);   // 디자이너 작업이면 DSN_* 실패 감사(세 팀 작업은 S6-c)
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);   // 역할·본인결재 403 도 DENIED 로 남긴다
            }
            throw e;
        }
    }

    /**
     * 영업·전산 작업 [승인 취소](사용자 12-08·12-11) —2차완료 → 작성중. 본문 {@code {"reason":"..."}} 필수. 401/403(메뉴)은 MenuGuard(결재와 같은 approvals),
     * 결재자·건·디자이너 판정은 서비스. 실패도 BID_PREP_ACT 에 TASK_REOPEN 한 줄(사유 없음), 403 은 접근 이력 DENIED.
     * 건 번호는 트랜잭션 밖에서 먼저 읽는다 — 서비스의 첫 DB 문장이 건 행 잠금이어야 하기 때문이다.
     */
    @PostMapping("/{taskId}/reopen")
    public Map<String, Object> reopen(@PathVariable String taskId,
                                      @RequestBody(required = false) TaskReopenIn body,
                                      HttpServletRequest req) {
        SysUser me = guard.requireUser(req, "approvals");
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = DesignUiIds.of(req);
        try {
            Task t = design.taskOf(taskId);
            if (t == null) {
                throw ApiException.notFound("task not found");
            }
            return commands.reopen(taskId, t.getBidCaseId(), body == null ? null : body.getReason(), me, actor, ui);
        } catch (ApiException e) {
            commands.auditReopenFailure(taskId, e.getStatus(), actor, ui);
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        }
    }

    /** 작업함 버튼 판단 재료(12-08) — locked(파일·임시저장 잠김)·can_reopen(지금 사람이 [승인 취소] 가능). 읽기만 한다. 사번 없으면 401. */
    @GetMapping("/{taskId}/approval-state")
    public Map<String, Object> approvalState(@PathVariable String taskId, HttpServletRequest req) {
        return commands.approvalState(taskId, guard.requireActiveUser(req));
    }
}
