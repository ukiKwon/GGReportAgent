package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidCase;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.domain.TaskApprovalIn;
import com.kbstar.kgi.ggreport.web.domain.TaskDraftIn;
import com.kbstar.kgi.ggreport.web.dto.TaskContext;
import com.kbstar.kgi.ggreport.web.mapper.BidCaseMapper;
import com.kbstar.kgi.ggreport.web.mapper.NotificationMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 팀 작업 결재 흐름 — 임시저장 · 제출 · 결재. Python {@code routers/tasks.py} +
 * {@code task_repository.py}. 골든 {@code 15}~{@code 23}.
 *
 * <p><b>결재 라인</b>(사용자 확정): 팀원 → 그 팀의 팀장. 디자이너만 한 단 더 간다
 * (디자이너 → 영업팀장 → 영업부장). 그래서 팀 작업의 종점은 {@code 2차완료} 다.
 * 디자이너 없는 사전준비 목표 건의 영업 작업도 영업팀장 → 건 부서 부장(NEXT 196).
 *
 * <p><b>선점 관행</b>: 미배정({@code ASSIGNEE IS NULL}) 작업은 <b>먼저 손댄 사람이</b>
 * 담당이 된다(오케스트레이터가 만든 작업은 담당이 비어 있다). 남의 것이면 403.
 */
@Service
public class TaskCommandService {

    private static final Logger LOG = LoggerFactory.getLogger(TaskCommandService.class);

    /** 098 TASKS.LAST_DECISION_CD — 작업함 목록 표(TaskBoardService)가 읽는다. 덮어쓰는 표시용이고 감사는 BID_PREP_ACT. */
    public static final String D_APPROVED = "APPROVED", D_REJECTED = "REJECTED", D_REOPENED = "REOPENED";

    private final TaskMapper tasks;
    private final NotificationMapper notificationMapper;
    private final NotificationCommandService notifications;
    private final SysUserMapper users;
    private final DesignReviewService design;
    private final OrgScope org;   // 조직 개편 U2 — 옛 흐름 부장 결재는 담당 부서 부장만
    private final BoardAccess board;            // 12-08 승인 취소 — 영업팀장의 건 조직 범위
    private final PrepSubmitService submits;    // 12-08 승인 취소 — 건 행 잠금·제출 확인 가드
    private final PrepMapper preps;
    private final PrepAudit audit;
    private final BidCaseMapper bidCases;
    private final TaskApproverScope approverScope;   // security F6(12-11) — 팀장 결재의 건 범위
    private final DesignerCallNotifier designerCall;   // 12-11 (10)-2 — 영업·전산 승인마다 담당 디자이너에게 작업 요청 쪽지
    private final ProposalFinals finals;   // NEXT 196 — 제안서 확정본 담당 판정
    static final String NOT_IN_SCOPE = "이 작업을 결재할 수 있는 범위가 아닙니다.";

    public TaskCommandService(TaskMapper tasks, NotificationMapper notificationMapper,
                              NotificationCommandService notifications, SysUserMapper users,
                              DesignReviewService design, OrgScope org, BoardAccess board,
                              PrepSubmitService submits, PrepMapper preps, PrepAudit audit, BidCaseMapper bidCases,
                              TaskApproverScope approverScope, DesignerCallNotifier designerCall,
                              ProposalFinals finals) {
        this.finals = finals;
        this.designerCall = designerCall;
        this.approverScope = approverScope;
        this.board = board;
        this.submits = submits;
        this.preps = preps;
        this.audit = audit;
        this.bidCases = bidCases;
        this.org = org;
        this.users = users;
        this.design = design;
        this.tasks = tasks;
        this.notificationMapper = notificationMapper;
        this.notifications = notifications;
    }

    /**
     * 임시저장 — 골든 {@code 15}·{@code 18}·{@code 21}.
     *
     * <p><b>기록을 남기지 않는다.</b> {@code POST /tasks/{id}/upload} 를 재사용하지 않는
     * 이유가 그것이다 — 그쪽은 호출마다 '업로드 즉시검사' agent 메시지를 남기는데,
     * 임시저장을 누를 때마다 로그가 쌓이면 작업 로그가 못 읽을 것이 된다.
     *
     * <p>첫 임시저장이 담당을 선점하고 상태를 {@code 대기 → 작성중} 으로 올린다.
     */
    @Transactional
    public Task patchDraft(String taskId, TaskDraftIn body, String userId) {
        String actor = actor(body.getBy(), userId);
        // 첫 DB 문장 = TASKS 행 잠금(12-08) — 결재·승인 취소와 직렬화해 승인이 끝난 뒤에 본문이 바뀌지 않게 한다.
        if (design.lockTask(taskId) == null) {
            throw ApiException.notFound("task not found");
        }
        TaskContext ctx = requireContext(taskId);
        requireOwner(ctx.getAssignee(), actor, "only the assignee can modify this task");
        // 디자이너 작업은 의견을 받는 중이거나 확정된 뒤에는 본문을 못 고친다(security L5). 담당 본인 확인은 컨트롤러(DesignGate)가 이미 했다.
        if (Teams.DESIGNER_TEAM.equals(ctx.getTeam()) && !Teams.isWorking(ctx.getStatus())) {
            throw DesignReviewService.coded(409, "TASK_LOCKED", "의견을 받는 중이거나 확정된 작업은 수정할 수 없습니다. 먼저 [다시 수정]을 눌러 주세요.");
        }
        if (Teams.isSubmitLocked(ctx.getTeam(), ctx.getStatus())) {   // 12-11 ⑬ⓐ — 제출(1차완료)·승인 뒤
            throw submitLocked(ctx.getTeam(), ctx.getStatus(), "수정할");
        }

        tasks.claimAssigneeIfUnset(taskId, actor);
        tasks.updateDraftContent(taskId, body.getContent());
        return tasks.selectById(taskId);
    }

    /**
     * 제출 — 골든 {@code 16}·{@code 19}·{@code 22}.
     *
     * <p>제출은 <b>알림까지가 한 동작</b>이다. 예전에는 상태만 바꾸고 아무에게도 알리지
     * 않았는데, 그건 "제출해도 아무 일이 일어나지 않는다"는 뜻이었다. 결재 라인대로
     * 그 팀 팀장에게 {@code 결재요청} 을 보낸다.
     *
     * <p>⚠️ 디자이너 작업은 3팀이 모두 {@code 2차완료} 여야 제출할 수 있고, 제출 시
     * 3팀에도 쪽지가 간다. 그 분기는 <b>디자이너 작업이 생기는 단계</b>(오케스트레이터)와
     * 함께 온다 — 지금 만드는 건 팀 작업 3건뿐이라 여기서는 해당 사항이 없다.
     */
    @Transactional
    public Task submit(String taskId, String by, String userId) {
        String actor = actor(by, userId);
        Task task = requireTask(taskId);
        if (Teams.DESIGNER_TEAM.equals(task.getTeam())) {
            // 디자이너 작업의 제출은 디자인 검토 흐름(DesignReviewService.complete — 회차 열기, 사람별 쪽지)이 한다. TaskController 가 위임하므로 여기까지 오지 않는다.
            throw DesignReviewService.coded(409, "USE_DESIGN_FLOW", "디자이너 작업은 [디자인 작업 완료]로 제출합니다.");
        }
        if (!actor.equals(task.getAssignee())) {
            throw new ApiException(403, "only the assignee can submit");
        }
        if (!Teams.isWorking(task.getStatus())) {
            throw new ApiException(409, "task not in a submittable state");
        }
        requireTeamsDone(task);

        tasks.updateStatus(taskId, Teams.SUBMITTED_STATUS);

        TaskContext ctx = requireContext(taskId);
        for (String recipient : submitRecipients(ctx.getTeam(), isLeadOwned(task))) {
            notifications.create(recipient, "결재요청",
                    ctx.getInstitutionName() + " " + ctx.getTeam()
                            + " 작업물 제출 — 결재를 부탁드립니다.",
                    ctx.getInstitutionId(), taskId, null, ctx.getStage(), null);
        }
        return tasks.selectById(taskId);
    }

    /**
     * 결재 — 골든 {@code 17}·{@code 20}·{@code 23}.
     *
     * <p>⚠️ <b>결재자 선점은 단계마다 따로 본다.</b> 한 칸으로 합치면 1차를 본
     * 영업팀장이 최종 결재까지 잠가버려 영업부장이 403 을 받는다.
     *
     * <p>반려({@code approved=false})는 두 단계 모두 {@code 작성중} 으로 되돌리고
     * 담당자에게 사유를 알린다 — 예전에는 조용히 되돌리기만 해서 아무도 몰랐다.
     *
     * <p>결재 + 디자이너 작업이면 디자인 검토 훅(회차 닫기·DSN_* 감사·사번 쪽지)까지(051). {@code empActor}·{@code ui} 는 감사용 자기신고 값이다.
     * 진입점은 이것 하나다(security F4 — 옛 4·6인자 판은 지웠다).
     *
     * <p>bidHint = 컨트롤러가 트랜잭션 밖에서 읽은 건 번호. 잠금 순서 ① 건 행(BID_PREP, 있으면) → ② 작업 행 —
     * 배정 반영(ProposalAssignService)·승인 취소(reopen)·디자인 열기/완료와 같다(security R4). 새 흐름 건인데 bidHint 가 없으면 409 STATE_CHANGED(fail-closed).
     * 디자이너 없는 목표 건의 영업 작업은 영업팀장 → 건 부서 부장(사용자 12-14 밤3 Q1 ⓐ).
     *
     * <p>상태 전이는 조건부 갱신이라 그 사이 상태가 바뀌었으면 409 {@code STATE_CHANGED}. 디자이너 작업의 쪽지는 sender '시스템', 디자이너 앞은 사번으로 보낸다(M3·M4).
     * ⚠️ 결재자 신원은 X-Emp-No 자기신고다.
     */
    @Transactional
    public Task approve(String taskId, String bidHint, TaskApprovalIn body, String userId, SysUser approver,
                        Actor empActor, BoardUiIds.Ui ui) {
        if (bidHint != null) {
            submits.lockCase(bidHint);                          // ① 건 행(옛 흐름 건·형식 밖이면 null)
        }
        if (design.lockTask(taskId) == null) {                  // ② 작업 행
            throw ApiException.notFound("task not found");
        }
        String actor = (body.getBy() == null || body.getBy().trim().isEmpty())
                && (userId == null || userId.trim().isEmpty())
                ? approver.getName() : actor(body.getBy(), userId);   // 저장되는 표시명(골든 17·20·23 호환)
        Task task = requireTask(taskId);
        String bid = task.getBidCaseId();
        boolean prepGoal = finals.prepGoal(bid);
        boolean locked = bidHint != null && bidHint.matches("[A-Za-z0-9._-]{1,64}");   // lockCase 가 실제로 잠갔는가(형식 밖이면 건너뜀)
        if ((prepGoal && !locked) || (bidHint != null && !bidHint.equals(bid))) {
            throw DesignReviewService.stateChanged();           // F4·N3 — 새 흐름 건은 건 행 잠금 없이 결재하지 않는다
        }
        BidPrep prep = requireNotCancelled(bid);   // 12-11 — 중단된 건은 결재도 막는다(security). 감사 STATE_CD 용으로 받아 둔다
        boolean designer = Teams.DESIGNER_TEAM.equals(task.getTeam());

        // 담당자가 그 작업의 팀장 본인이면 1차 결재는 영업부장이 한다(사용자 확정 2026-11-10).
        Step s = stepOf(task, prepGoal, users.selectAll());
        boolean oneShot = s.leadOwned && s.salesOwned;          // 팀장 담당 영업 최종본 — 부장 1회로 확정
        // 결재 역할: 최종 단계(또는 팀장 담당)는 영업부장, 그 밖은 그 팀의 팀장(디자이너 1차는 영업팀장).
        String needRole = s.head() ? Teams.FINAL_APPROVER : Teams.leadOf(task.getTeam());
        if (!needRole.equals(approver.getRole() == null ? null : approver.getRole().trim())) {
            throw new ApiException(403, "이 작업을 결재할 수 있는 역할이 아닙니다.");
        }
        if (Teams.FINAL_APPROVER.equals(needRole) && !finalHeadOk(approver, bid, prepGoal, null, null)) {
            throw new ApiException(403, "이 작업을 결재할 수 있는 역할이 아닙니다.");   // 새 흐름 = 건 부서 부장, 옛 흐름 = legacyHead(security H1) — 꺼짐은 통과
        }
        // security F6(12-11) — 팀장 결재(승인·반려)는 건이 내 조직 범위 안일 때만. 꺼짐이면 지금 동작 그대로. 403 은 컨트롤러가 DENIED 로 남긴다.
        if (!Teams.FINAL_APPROVER.equals(needRole) && !approverScope.inScope(approver, task, needRole)) {
            throw new ApiException(403, NOT_IN_SCOPE);
        }
        // 본인 작업 결재 금지 — 담당자는 자유 문자열(이름·사번)이라 셋 다 비교한다.
        String assignee = task.getAssignee();
        if (assignee != null && (assignee.equals(approver.getEmpNo())
                || assignee.equals(approver.getName()) || assignee.equals(actor))) {
            throw new ApiException(403, "본인이 담당한 작업은 결재할 수 없습니다.");
        }
        // 선점 잠금(held) 비교는 두지 않는다 — 역할 검사가 이미 "같은 역할만"을 보장하고,
        // 같은 역할의 다른 사람이 이어받아도 된다(사용자 확정 2026-11-10). claim*IfUnset 은 처음 값을 유지한다.
        if (!s.finalStage && !Teams.SUBMITTED_STATUS.equals(task.getStatus())) {
            throw new ApiException(409, "task not submitted yet");
        }
        if (designer && prepGoal && body.isApproved()) {        // F1 — 확정본은 한 건에 하나, 배정 없이 연 본은 올리지 않는다(반려는 허용)
            String block = finals.designerWorkBlock(bid);
            if (block != null) {
                throw ProposalFinals.refused(block);
            }
        }

        // 디자이너 최종 단계 돌려보내기는 사유가 필수다(새 규칙, 400 REASON_REQUIRED · 500자 · 개인정보 의심 422). 상태를 바꾸기 전에 검사한다.
        // 영업팀장 1차 반려(디자이너 작업)도 같은 검사를 하되 빈 사유는 허용한다(security N3).
        String designReason;
        if (designer && !body.isApproved()) {
            designReason = s.finalStage ? design.requireReturnReason(body.getComment())
                    : design.optionalReturnReason(body.getComment());
        } else if (s.salesFinal && !body.isApproved()) {
            designReason = design.requireReturnReason(body.getComment());   // 영업 최종본 돌려보내기 — 사유 필수(500자·개인정보 422)
        } else {
            designReason = trimOrNull(body.getComment());
        }

        boolean toFinal = s.finalStage || oneShot;
        if (s.finalStage) {
            tasks.claimFinalApproverIfUnset(taskId, actor);
        } else {
            tasks.claimApproverIfUnset(taskId, actor);
            if (oneShot) {
                tasks.claimFinalApproverIfUnset(taskId, actor);
            }
        }
        if (tasks.updateStatusIf(taskId, task.getStatus(), approvedStatus(body.isApproved(), toFinal)) == 0) {
            throw DesignReviewService.stateChanged();   // 그 사이 다른 요청이 상태를 바꿨다(조건부 갱신)
        }
        // 098 — 반려하면 상태가 '작성중'으로 돌아가 목록에서 구별할 수 없다. 결정한 사람 = 서버가 고른 USERS 행의 사번(X-Emp-No 자기신고 기준).
        tasks.updateLastDecision(taskId, body.isApproved() ? D_APPROVED : D_REJECTED, approver.getEmpNo(), Times.nowIso());
        // security F5(12-11) — 영업·전산(·예산) 팀 작업 결재의 덧붙이기 감사. 디자이너 작업은 design.onApprove 가 DSN_* 로 남긴다. 사유·이름 없음.
        String teamCd = DesignReviewService.teamTaskCd(task.getTeam());
        if (!designer && teamCd != null) {
            String act = body.isApproved() ? (toFinal ? A_TASK_FINAL : A_TASK_APPROVE) : (s.salesFinal ? A_TASK_RETURN : A_TASK_REJECT);
            audit.record(bid == null ? "NONE" : bid, act, "OK", stateOf(prep), teamCd, empActor, ui);
        }

        TaskContext ctx = requireContext(taskId);
        if (designer) {
            // 회차 닫기·감사·반려 사유 쪽지(디자이너 앞 사번, sender '시스템')는 디자인 검토 서비스가 한다.
            design.onApprove(task, ctx, s.finalStage, body.isApproved(), designReason, approver, empActor, ui);
        }
        // 담당이 없는(미배정) 작업은 보낼 상대가 없으므로 조용히 넘어간다 —
        // 반려 자체는 유효하다.
        if (!designer && !body.isApproved() && task.getAssignee() != null) {
            String reason = body.getComment() == null || body.getComment().trim().isEmpty()
                    ? "(사유 없음)" : body.getComment().trim();
            notifications.create(task.getAssignee(), "쪽지",
                    ctx.getInstitutionName() + " " + ctx.getTeam()
                            + " 작업물이 반려되었습니다 — " + reason,
                    ctx.getInstitutionId(), taskId, null, ctx.getStage(), actor);
        }
        // 영업팀장이 디자이너 최종본을 승인하면 **그 승인이 곧 상신**이다(사용자 확정).
        // 별도의 상신 버튼을 두면 승인해 놓고 안 올리는 상태가 생긴다.
        if (body.isApproved() && !s.finalStage && designer) {
            notifications.create(Teams.FINAL_APPROVER, "결재요청",
                    ctx.getInstitutionName() + " 디자이너 최종본 상신 — 최종 결재를 부탁드립니다.",
                    ctx.getInstitutionId(), taskId, null, ctx.getStage(), NotificationCommandService.SYSTEM_SENDER);
        }
        if (body.isApproved() && !toFinal && s.salesOwned) {   // NEXT 196 — 영업팀장 승인이 곧 상신(디자이너와 같은 규칙)
            notifications.create(Teams.FINAL_APPROVER, "결재요청",
                    ctx.getInstitutionName() + " 영업 최종본 상신 — 최종 결재를 부탁드립니다.",
                    ctx.getInstitutionId(), taskId, null, ctx.getStage(), NotificationCommandService.SYSTEM_SENDER);
        }
        // 사용자 12-11 (10)-2 — 영업·전산 작업이 팀장 승인될 때마다(다른 쪽을 기다리지 않음) 담당 디자이너에게 작업 요청 쪽지. 제출 조건(requireTeamsDone)은 그대로.
        if (body.isApproved() && !designer && !s.salesFinal && !oneShot) {   // 영업 최종본 확정(부장 단계·팀장 담당 한 번 확정)은 디자이너 호출 대상이 아니다
            designerCall.onPartApproved(bid, task.getTeam(), ctx);
        }
        return tasks.selectById(taskId);
    }

    /** 결재 단계 — approve·결재함(HeadView)이 같은 판정을 쓴다(security F2). */
    static final class Step {
        final boolean salesOwned, salesFinal, finalStage, leadOwned;

        Step(boolean salesOwned, boolean salesFinal, boolean finalStage, boolean leadOwned) {
            this.salesOwned = salesOwned;
            this.salesFinal = salesFinal;
            this.finalStage = finalStage;
            this.leadOwned = leadOwned;
        }

        boolean head() {
            return finalStage || leadOwned;
        }
    }

    private Step stepOf(Task task, boolean prepGoal, List<SysUser> all) {
        boolean salesOwned = prepGoal && ProposalFinals.SALES_TEAM.equals(task.getTeam())
                && ProposalFinals.OWNER_SALES.equals(finals.ownerOf(task.getBidCaseId()));
        boolean salesFinal = salesOwned && Teams.APPROVED_STATUS.equals(task.getStatus());
        boolean finalStage = isFinalStage(task) || salesFinal;
        boolean leadOwned = !finalStage && isLeadOwned(all, task.getTeam(), task.getAssignee());
        return new Step(salesOwned, salesFinal, finalStage, leadOwned);
    }

    /**
     * 부장 결재 자격 — 새 흐름은 건 부서(BID_CASE_DEPT, 없으면 사람 기준 대체)의 부장, 옛 흐름은 legacyHead. 꺼짐=통과, BROKEN=닫힘.
     * m0·r0 는 목록이 요청당 한 번 계산해 넘긴다(F5). null 이면 여기서 계산.
     */
    private boolean finalHeadOk(SysUser approver, String bid, boolean prepGoal, OrgScope.Mode m0, OrgScope.Reach r0) {
        if (approver == null || !"ACTIVE".equals(approver.getStatus()) || !Teams.FINAL_APPROVER.equals(roleOf(approver))) {
            return false;
        }
        if (!prepGoal) {
            return org.legacyHead(approver);
        }
        OrgScope.Mode m = m0 != null ? m0 : org.mode();
        if (m == OrgScope.Mode.OFF) {
            return true;
        }
        if (m == OrgScope.Mode.BROKEN) {
            return false;
        }
        return r0 != null ? board.inOrgReach(approver, bid, r0) : board.inOrgReach(approver, bid);
    }

    /** 결재함 카드 판정 결과 — LEGACY = 옛 흐름(기존 결재함 규칙 그대로), NONE = 싣지 않음, FIRST = 팀장 담당 1차, FINAL = 최종. */
    public enum HeadCard { LEGACY, NONE, FIRST, FINAL }

    /** NEXT 196 F2·F5·F6 — 부장 결재함 판정기. 요청당 한 번 만든다(모드·범위·USERS 1회). approve 와 같은 stepOf·designerWorkBlock·finalHeadOk 를 쓴다. 읽기만. */
    public final class HeadView {
        private final SysUser me;
        private final OrgScope.Mode mode;
        private final OrgScope.Reach reach;
        private final List<SysUser> all;

        HeadView(SysUser me, OrgScope.Mode mode, OrgScope.Reach reach, List<SysUser> all) {
            this.me = me;
            this.mode = mode;
            this.reach = reach;
            this.all = all;
        }

        public HeadCard decide(String taskId) {
            Task t = taskId == null ? null : tasks.selectById(taskId);
            if (t == null || t.getBidCaseId() == null) {
                return HeadCard.LEGACY;
            }
            String bid = t.getBidCaseId();
            BidPrep p = preps.selectPrep(bid);
            if (p == null || !WatchGate.isGoal(p)) {
                return HeadCard.LEGACY;                          // 옛 흐름·관심 건 — 기존 규칙(legacyHead)
            }
            if (PrepService.CANCELLED.equals(p.getStateCd())) {
                return HeadCard.NONE;                            // F6 — approve 도 409 PREP_CANCELLED
            }
            Step s = stepOf(t, true, all);
            if (!s.head() || (!s.finalStage && !Teams.SUBMITTED_STATUS.equals(t.getStatus()))) {
                return HeadCard.NONE;
            }
            String a = t.getAssignee();
            if (a != null && (a.equals(me.getEmpNo()) || a.equals(me.getName()))) {
                return HeadCard.NONE;
            }
            if (Teams.DESIGNER_TEAM.equals(t.getTeam()) && finals.designerWorkBlock(bid) != null) {
                return HeadCard.NONE;
            }
            if (!finalHeadOk(me, bid, true, mode, reach)) {
                return HeadCard.NONE;
            }
            return s.finalStage ? HeadCard.FINAL : HeadCard.FIRST;
        }
    }

    @Transactional(readOnly = true)
    public HeadView headView(SysUser me) {
        return new HeadView(me, org.mode(), board.reachOf(me), users.selectAll());
    }

    private BidPrep requireNotCancelled(String bidCaseId) {
        BidPrep p = bidCaseId == null ? null : preps.selectPrep(bidCaseId);
        if (p != null && PrepService.CANCELLED.equals(p.getStateCd())) {
            throw cancelled();
        }
        return p;
    }

    private static ApiException cancelled() {
        return DesignReviewService.coded(409, "PREP_CANCELLED", "확정이 취소되거나 중단된 건이라 작업을 처리할 수 없습니다.");
    }

    /**
     * 지금 이 결재가 <b>영업부장의 최종 결재</b>인가. 디자이너 최종본만 2단으로
     * 올라간다 — 팀 작업은 팀장 승인({@code 2차완료})이 종점이다.
     */
    private boolean isFinalStage(Task task) {
        return Teams.DESIGNER_TEAM.equals(task.getTeam())
                && Teams.APPROVED_STATUS.equals(task.getStatus());
    }

    private String approvedStatus(boolean approved, boolean finalStage) {
        if (!approved) {
            // 반려는 두 단계 모두 '작성중'으로 되돌린다 — 결국 담당자가 다시 손봐야 하고,
            // 중간 상태를 하나 더 만들면 '누가 다음에 무엇을 하나'가 흐려진다.
            return "작성중";
        }
        return finalStage ? Teams.FINAL_STATUS : Teams.APPROVED_STATUS;
    }

    /** 제출을 결재할 사람. 팀 작업은 그 팀 팀장, <b>디자이너 작업도 영업팀장</b>이다. */
    private List<String> submitRecipients(String team, boolean leadOwned) {
        List<String> out = new ArrayList<String>();
        out.add(leadOwned ? Teams.FINAL_APPROVER : Teams.leadOf(team));
        return out;
    }

    /** 담당자가 그 작업 팀의 팀장 본인인가 — USERS 의 활성 팀장 행과 사번 또는 이름이 같을 때. */
    private boolean isLeadOwned(Task task) {
        return isLeadOwned(users.selectAll(), task.getTeam(), task.getAssignee());
    }

    /** 이름 중복이면 더 높은 결재(영업부장)로 올라간다(안전한 방향). */
    public static boolean isLeadOwned(List<SysUser> all, String team, String assignee) {
        if (assignee == null || assignee.trim().isEmpty()) {
            return false;
        }
        String leadRole = Teams.leadOf(team);
        for (SysUser u : all) {
            if (!"ACTIVE".equals(u.getStatus()) || u.getRole() == null
                    || !leadRole.equals(u.getRole().trim())) {
                continue;
            }
            if (assignee.equals(u.getEmpNo()) || assignee.equals(u.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 디자이너 제출은 담당 영업 작업이 <b>{@code 2차완료}</b>(영업팀장 승인)인 뒤라야 한다(사용자 12-08 — 디자이너는 영업 확정본으로 작업한다.
     * 재무(예산)·전산 승인은 기다리지 않는다. 그 전 규칙은 3팀 모두 2차완료).
     *
     * <p><b>디자이너에게만 건다</b> — 작성 팀에 걸면 서로를 기다리다 아무도 제출하지 못한다.
     * 알림은 영업·전산 각각 승인 때 간다(12-11, DesignerCallNotifier). 제출 조건은 영업 승인 그대로.
     */
    private void requireTeamsDone(Task task) {
        if (!Teams.DESIGNER_TEAM.equals(task.getTeam())) {
            return;
        }
        List<String> pending = new ArrayList<String>();
        for (com.kbstar.kgi.ggreport.web.domain.TaskSummary other
                : tasks.selectSummaries(task.getBidCaseId())) {
            if (!Teams.DESIGN_PREREQ_TEAMS.contains(other.getTeam())) {
                continue;
            }
            if (!Teams.APPROVED_STATUS.equals(other.getStatus())) {
                pending.add(other.getTeam());
            }
        }
        if (!pending.isEmpty()) {
            throw new ApiException(409, "아직 승인되지 않은 팀이 있습니다: "
                    + String.join(", ", pending)
                    + " — 영업팀장 결재가 끝난 뒤에 제출할 수 있습니다");
        }
    }

    /**
     * 이 요청을 실제로 한 사람. <b>본문의 {@code by} 가 헤더를 이긴다.</b>
     *
     * <p>{@code X-User-Id} 에는 ASCII 만 실을 수 있어서 한글 이름은 본문으로 온다.
     * 이걸 안 보면 담당자 이름이 한글인 작업은 API 로 아무것도 못 한다 —
     * 데모의 '최 디자이너'가 자기 작업에 파일 하나 못 올리고 403 을 받았다.
     */
    private static String actor(String by, String userId) {
        String trimmed = by == null ? "" : by.trim();
        return trimmed.isEmpty() ? userId : trimmed;
    }

    /** 미배정이면 먼저 손댄 사람이 맡고, 남의 것이면 403(업로드와 같은 선점 관행). */
    private static void requireOwner(String assignee, String actor, String detail) {
        if (assignee != null && !assignee.equals(actor)) {
            throw new ApiException(403, detail);
        }
    }

    private static String trimOrNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    // ── 승인 취소(사용자 12-08) ─────────────────────────────────────────────

    /** BID_PREP_ACT.ACTION_CD — 'TASK_' 접두어(팀 작업 결재 보강용 예약, DesignReviewService 주석)의 첫 사용. TASK_CD = DesignReviewService.teamTaskCd(team). */
    public static final String A_TASK_REOPEN = "TASK_REOPEN";
    /** security F5(12-11) — 팀 작업(영업·전산·예산) 결재 성공의 덧붙이기 감사. TASK_CD = DesignReviewService.teamTaskCd. 사유·이름 없음. */
    public static final String A_TASK_APPROVE = "TASK_APPROVE", A_TASK_REJECT = "TASK_REJECT";
    /** NEXT 196 — 영업 최종본 부장 결재(확정)·돌려보내기 감사. TASK_CD = TEAM_SALES. 사유·이름 없음. */
    public static final String A_TASK_FINAL = "TASK_FINAL", A_TASK_RETURN = "TASK_RETURN";
    /** BidCaseCommandService.FINALIZED_STAGE 와 같은 값 — 옛 흐름 최종 확정 때 기관 단계. */
    private static final int FINALIZED_STAGE = 7;
    private static final String REOPENED_STATUS = "작성중";

    /**
     * [승인 취소] — 영업·전산 작업 2차완료 → 작성중. 결재 판정과 같다: 담당이 그 팀 팀장 본인이면 영업부장(finalHeadOk — 새 흐름은 건 부서 부장), 그 밖은 그 팀의 팀장 + 범위(영업은 건 조직 범위, 전산은 approve 와 같은 TaskApproverScope).
     * 본인 담당 작업은 불가. 사유 필수(500자·제어문자 400·개인정보 의심 422).
     *
     * <p>잠금 순서: 건 행(BID_PREP, 있으면) → 대상 TASKS 행 → 디자이너 TASKS 행(있으면). 건 행은 제출 확인·담당 변경과, 작업 행은 결재·임시저장·[디자인 작업 완료]와 같은 잠금이다.
     * bidCaseId 는 컨트롤러가 트랜잭션 밖에서 읽어 넘긴다 — 첫 DB 문장이 잠금이어야 MySQL 스냅숏이 잠금 뒤에 잡힌다.
     *
     * <p>검사 순서: 404 → 409 REOPEN_NOT_SUPPORTED(영업·전산 외) → 403(결재자 아님·조직 밖·본인) → 409 PREP_CANCELLED(중단된 건) → 409 NOT_APPROVED → 409 SUBMIT_PENDING·ALREADY_SUBMITTED·CASE_CLOSED·CASE_FINALIZED
     * → 409 DESIGN_IN_PROGRESS·DESIGN_FINALIZED → 400 REASON_REQUIRED·BAD_VALUE / 422 PII_DETECTED → 조건부 갱신(0행이면 409 STATE_CHANGED).
     * 성공: 담당에게 사유 쪽지, 진행 중 디자이너에게 사번 쪽지(사유 없음), BID_PREP_ACT TASK_REOPEN OK(사유·이름 없음). ⚠️ 결재자 신원은 X-Emp-No 자기신고다.
     */
    @Transactional
    public Map<String, Object> reopen(String taskId, String bidCaseId, String rawReason, SysUser me,
                                      Actor empActor, BoardUiIds.Ui ui) {
        BidPrep prep = submits.lockCase(bidCaseId);           // ① 건 행(옛 흐름 건이면 null)
        String status = design.lockTask(taskId);             // ② 대상(영업·전산) TASKS 행
        if (status == null) {
            throw ApiException.notFound("task not found");
        }
        Task task = requireTask(taskId);
        if (!bidCaseId.equals(task.getBidCaseId())) {
            throw DesignReviewService.stateChanged();
        }
        TaskContext ctx = requireContext(taskId);
        String block = reopenBlock(task, status, me, prep, ctx.getStage(), true);
        boolean refusedFirst = "NOT_SUPPORTED".equals(block) || "NOT_ALLOWED".equals(block);   // NEXT 172 — 지원 밖·결재자 아님이 중단 409 보다 먼저
        if (!refusedFirst && prep != null && PrepService.CANCELLED.equals(prep.getStateCd())) {   // 12-11 — 중단된 건은 되돌리기도 막는다(security)
            throw cancelled();
        }
        String designerId = null;
        String designerStatus = null;
        if (block == null) {
            designerId = tasks.selectTaskIdByTeam(bidCaseId, Teams.DESIGNER_TEAM);
            designerStatus = designerId == null ? null : design.lockTask(designerId);   // ③ 디자이너 TASKS 행
            block = designBlock(designerStatus);
        }
        if (block != null) {
            throw reopenRefused(block);
        }
        String reason = design.requireReturnReason(rawReason);
        if (tasks.updateStatusIf(taskId, Teams.APPROVED_STATUS, REOPENED_STATUS) == 0) {
            throw DesignReviewService.stateChanged();
        }
        tasks.updateLastDecision(taskId, D_REOPENED, me.getEmpNo(), Times.nowIso());   // 098
        String who = Teams.FINAL_APPROVER.equals(roleOf(me)) ? Teams.FINAL_APPROVER : Teams.leadOf(task.getTeam());
        if (task.getAssignee() != null) {
            notifications.create(task.getAssignee(), "쪽지",
                    ctx.getInstitutionName() + " " + task.getTeam() + " 작업물의 승인을 " + who + "이 취소했습니다. 다시 작성중입니다 — " + reason,
                    ctx.getInstitutionId(), taskId, null, ctx.getStage(), NotificationCommandService.SYSTEM_SENDER);
        }
        boolean designerNotified = false;
        if (designerId != null && designerStatus != null) {   // designBlock 을 통과했으니 대기·작성중이다
            Task d = tasks.selectById(designerId);
            designerNotified = design.notifyPartReopened(designerId, d == null ? null : d.getAssignee(), ctx, task.getTeam());
        }
        audit.record(bidCaseId, A_TASK_REOPEN, "OK", stateOf(prep), teamCdOf(task.getTeam()), empActor, ui);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("task_id", taskId);
        m.put("status", REOPENED_STATUS);
        m.put("designer_notified", designerNotified);
        return m;
    }

    /** 작업함 판단 재료 — 잠금 없는 읽기. locked/lock_code 는 사람과 무관, can_reopen/reopen_block 은 호출자 기준. */
    @Transactional(readOnly = true)
    public Map<String, Object> approvalState(String taskId, SysUser me) {
        Task task = requireTask(taskId);
        TaskContext ctx = requireContext(taskId);
        String status = task.getStatus();
        String lockCode = lockCodeOf(task.getTeam(), status);
        String block = reopenBlock(task, status, me, preps.selectPrep(task.getBidCaseId()), ctx.getStage(), false);
        if (block == null) {
            String did = tasks.selectTaskIdByTeam(task.getBidCaseId(), Teams.DESIGNER_TEAM);
            Task d = did == null ? null : tasks.selectById(did);
            block = designBlock(d == null ? null : d.getStatus());
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("task_id", taskId);
        m.put("team", task.getTeam());
        m.put("status", status);
        m.put("locked", lockCode != null);
        m.put("lock_code", lockCode);
        m.put("can_reopen", block == null);
        m.put("reopen_block", block);
        return m;
    }

    /** 실패 시도 감사 — 컨트롤러가 서비스 트랜잭션 밖에서 부른다(따로 커밋). 사유·이름은 남기지 않는다. 기록 실패는 원래 응답을 덮지 않는다. */
    public void auditReopenFailure(String taskId, int httpStatus, Actor empActor, BoardUiIds.Ui ui) {
        try {
            Task t = taskId == null ? null : tasks.selectById(taskId);
            String bid = t == null ? "NONE" : t.getBidCaseId();
            audit.record(bid, A_TASK_REOPEN, PrepAudit.outcomeOf(httpStatus),
                    stateOf(t == null ? null : preps.selectPrep(bid)), teamCdOf(t == null ? null : t.getTeam()), empActor, ui);
        } catch (RuntimeException e) {
            LOG.warn("task reopen failure audit failed type={}", e.getClass().getSimpleName());
        }
    }

    /** 감사 TASK_CD — 영업·전산은 TEAM_SALES·TEAM_IT, 모르면 TEAM_SALES(12-08 기록과 호환). */
    private static String teamCdOf(String team) {
        String cd = DesignReviewService.teamTaskCd(team);
        return cd == null ? DesignReviewService.TEAM_SALES : cd;
    }

    /** 파일·임시저장 잠금 사유 — DESIGN_REVIEW(디자이너 의견·결재·확정) / SUBMITTED(영업·전산 1차완료) / APPROVED(2차완료) / null. */
    public static String lockCodeOf(String team, String status) {
        if (Teams.DESIGNER_TEAM.equals(team) && !Teams.isWorking(status)) {
            return "DESIGN_REVIEW";
        }
        if (!Teams.isSubmitLocked(team, status)) {
            return null;
        }
        return Teams.SUBMITTED_STATUS.equals(status) ? "SUBMITTED" : "APPROVED";
    }

    /**
     * 제출·승인 뒤 잠금의 409(12-11 ⑬ⓐ) — TaskFileService·DocCheckService 가 같이 쓴다.
     * 문구는 12-11 사용자 확정: 1차완료(제출 요청)면 "제출 요청된…", 그 밖(2차완료 등)은 "승인된…". verb 는 호출부 호환용으로 받지만 문구에는 쓰지 않는다.
     */
    static ApiException submitLocked(String team, String status, String verb) {
        String msg = Teams.SUBMITTED_STATUS.equals(status)
                ? "제출 요청된 제안서는 작업물 수정을 할 수 없습니다."
                : "승인된 제안서는 작업물을 수정할 수 없습니다.";
        return DesignReviewService.coded(409, "TASK_LOCKED", msg);
    }

    private String reopenBlock(Task task, String status, SysUser me, BidPrep prep, Integer stage, boolean locked) {
        if (!Teams.REOPEN_TEAMS.contains(task.getTeam())) {
            return "NOT_SUPPORTED";
        }
        if (!mayReopen(task, me)) {
            return "NOT_ALLOWED";
        }
        if (!Teams.APPROVED_STATUS.equals(status)) {
            return "NOT_APPROVED";
        }
        String bid = task.getBidCaseId();
        if (prep != null) {
            String b = submits.taskReopenBlock(bid, locked);
            if (b != null) {
                return b;
            }
        }
        BidCase bc = bidCases.selectById(bid);
        if (bc != null && bc.getFinalizedAt() != null && stage != null && stage.intValue() >= FINALIZED_STAGE) {
            return "CASE_FINALIZED";   // 옛 흐름 최종 확정(반려도 FINALIZED_AT 을 찍어서 기관 단계 7 과 함께 본다)
        }
        return null;
    }

    /** 디자이너 작업 — 없거나 대기·작성중이면 null, 1차완료·2차완료면 DESIGN_IN_PROGRESS, 최종완료면 DESIGN_FINALIZED. */
    private static String designBlock(String designerStatus) {
        if (designerStatus == null || Teams.isWorking(designerStatus)) {
            return null;
        }
        return Teams.FINAL_STATUS.equals(designerStatus) ? "DESIGN_FINALIZED" : "DESIGN_IN_PROGRESS";
    }

    /** approve 와 같은 결재자 판정 + 팀장 범위: 영업은 건 조직 범위(BoardAccess.inOrgReach — 꺼짐이면 통과), 전산은 approve 의 F6 범위(approverScope). */
    private boolean mayReopen(Task task, SysUser me) {
        if (me == null || !"ACTIVE".equals(me.getStatus())) {
            return false;
        }
        String need = isLeadOwned(task) ? Teams.FINAL_APPROVER : Teams.leadOf(task.getTeam());
        if (!need.equals(roleOf(me))) {
            return false;
        }
        boolean scoped = Teams.FINAL_APPROVER.equals(need)
                ? finalHeadOk(me, task.getBidCaseId(), finals.prepGoal(task.getBidCaseId()), null, null)   // NEXT 196 F3 — 결재한 부장과 같은 판정
                : Teams.APPROVAL_LOCK_TEAM.equals(task.getTeam()) ? board.inOrgReach(me, task.getBidCaseId())   // 영업 — 12-08 그대로
                : approverScope.inScope(me, task, need);                                                        // 전산 — approve 와 같은 F6 범위
        if (!scoped) {
            return false;
        }
        String a = task.getAssignee();
        return a == null || (!a.equals(me.getEmpNo()) && !a.equals(me.getName()));
    }

    private static ApiException reopenRefused(String block) {
        switch (block) {
            case "NOT_ALLOWED":
                return new ApiException(403, "이 작업의 잠금을 해제할 수 있는 결재자가 아닙니다.");
            case "NOT_SUPPORTED":
                return DesignReviewService.coded(409, "REOPEN_NOT_SUPPORTED", "영업·전산 작업만 잠금을 해제할 수 있습니다.");
            case "NOT_APPROVED":
                return DesignReviewService.coded(409, "NOT_APPROVED", "승인이 끝난(2차완료) 작업만 잠금을 해제할 수 있습니다.");
            case "SUBMIT_PENDING":
                return DesignReviewService.coded(409, "SUBMIT_PENDING", "제안서 제출 확인을 기다리는 건이라 잠금을 해제할 수 없습니다.");
            case "ALREADY_SUBMITTED":
                return DesignReviewService.coded(409, "ALREADY_SUBMITTED", "제안서 제출이 확정된 건이라 잠금을 해제할 수 없습니다. 먼저 제출 확정 취소를 요청해 주세요.");
            case "CASE_CLOSED":
                return DesignReviewService.coded(409, "CASE_CLOSED", "결과가 정해진(끝난) 건이라 잠금을 해제할 수 없습니다.");
            case "CASE_FINALIZED":
                return DesignReviewService.coded(409, "CASE_FINALIZED", "최종 확정된 건이라 잠금을 해제할 수 없습니다.");
            case "DESIGN_IN_PROGRESS":
                return DesignReviewService.coded(409, "DESIGN_IN_PROGRESS", "디자이너 작업이 의견을 받는 중이거나 영업부장 결재 중입니다. 디자이너 작업이 작성중으로 돌아간 뒤 잠금을 해제할 수 있습니다.");
            case "DESIGN_FINALIZED":
                return DesignReviewService.coded(409, "DESIGN_FINALIZED", "디자이너 최종본이 확정된 건이라 잠금을 해제할 수 없습니다.");
            default:
                return DesignReviewService.stateChanged();
        }
    }

    private static String stateOf(BidPrep p) {
        return p == null || p.getStateCd() == null ? "NONE" : p.getStateCd();
    }

    private static String roleOf(SysUser u) {
        return u == null || u.getRole() == null ? "" : u.getRole().trim();
    }

    private Task requireTask(String taskId) {
        Task task = tasks.selectById(taskId);
        if (task == null) {
            throw ApiException.notFound("task not found");
        }
        return task;
    }

    private TaskContext requireContext(String taskId) {
        TaskContext ctx = tasks.selectContext(taskId);
        if (ctx == null) {
            throw ApiException.notFound("task not found");
        }
        return ctx;
    }
}
