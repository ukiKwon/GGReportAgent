package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.domain.TaskSummary;
import com.kbstar.kgi.ggreport.web.dto.TaskContext;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 사용자 12-11 (10)-2 — 디자이너 작업 요청 쪽지. 영업·전산 작업이 팀장 승인될 때마다(다른 쪽을 기다리지 않음) 그 건의 담당 디자이너(BID_IT_ASSIGNMENT 활성 DS, ACTIVE 디자이너)에게 사번으로 1통.
 * 디자이너 작업이 없거나 대기·작성중이 아니면(의견·결재 중·최종완료) 보내지 않는다. 디자이너 제출 조건(TaskCommandService.requireTeamsDone — 영업 승인)은 바꾸지 않는다.
 * 늦게 배정된 디자이너에게는 배정 반영 때 이미 승인된 파트를 한 번 알린다(팀 결정 — 배정 전 승인을 놓치지 않게). 부르는 쪽 트랜잭션. 매퍼·쪽지 서비스만 써서 순환이 없다.
 * 본문에 사번·사유를 싣지 않는다. ⚠️ 결재자 신원은 X-Emp-No 자기신고 위의 업무 규칙이다.
 */
@Component
public class DesignerCallNotifier {

    static final String TAG = "[디자인 작업 요청]";
    static final List<String> CALL_TEAMS = Collections.unmodifiableList(Arrays.asList(ProposalTeamTaskSync.SALES_TEAM, ProposalTeamTaskSync.IT_TEAM));
    static final String SALES_FIRST = " [디자인 작업 완료]는 영업 작업이 승인된 뒤에 할 수 있습니다.";

    private final TaskMapper tasks;
    private final ItAssignMapper items;
    private final SysUserMapper users;
    private final NotificationCommandService notes;

    public DesignerCallNotifier(TaskMapper tasks, ItAssignMapper items, SysUserMapper users, NotificationCommandService notes) {
        this.tasks = tasks;
        this.items = items;
        this.users = users;
        this.notes = notes;
    }

    /** 영업·전산 작업 승인 직후. 반환 = 보낸 쪽지 수. */
    public int onPartApproved(String bid, String team, TaskContext ctx) {
        if (bid == null || ctx == null || !CALL_TEAMS.contains(team)) {
            return 0;
        }
        String did = workingDesignerTask(bid);
        if (did == null) {
            return 0;
        }
        boolean salesDone = ProposalTeamTaskSync.SALES_TEAM.equals(team) || approved(bid).contains(ProposalTeamTaskSync.SALES_TEAM);
        String body = TAG + " '" + name(ctx) + "' 건의 " + team + " 작업이 팀장 승인되었습니다. 작업함에서 작업물을 확인하고 디자인 작업을 진행해 주세요."
                + (salesDone ? "" : SALES_FIRST);
        int n = 0;
        for (String emp : designers(bid)) {
            send(emp, did, ctx, body);
            n++;
        }
        return n;
    }

    /** 디자이너 제안팀 배정 반영 직후(ProposalAssignService.activate) — 이미 승인된 파트가 있으면 그 사람에게 1통. */
    public int onDesignerAssigned(String bid, String emp) {
        if (bid == null || emp == null) {
            return 0;
        }
        String did = workingDesignerTask(bid);
        if (did == null || !activeDesigner(emp)) {
            return 0;
        }
        List<String> done = approved(bid);
        TaskContext ctx = done.isEmpty() ? null : tasks.selectContext(did);
        if (ctx == null) {
            return 0;
        }
        String body = TAG + " '" + name(ctx) + "' 건의 " + String.join("·", done) + " 작업이 이미 팀장 승인되었습니다. 작업함에서 작업물을 확인하고 디자인 작업을 진행해 주세요."
                + (done.contains(ProposalTeamTaskSync.SALES_TEAM) ? "" : SALES_FIRST);
        send(emp, did, ctx, body);
        return 1;
    }

    private String workingDesignerTask(String bid) {
        String did = tasks.selectTaskIdByTeam(bid, Teams.DESIGNER_TEAM);
        Task d = did == null ? null : tasks.selectById(did);
        return d != null && Teams.isWorking(d.getStatus()) ? did : null;
    }

    /** 2차완료인 파트 — CALL_TEAMS 순서(영업·전산). */
    private List<String> approved(String bid) {
        Set<String> ok = new HashSet<String>();
        for (TaskSummary s : tasks.selectSummaries(bid)) {
            if (Teams.APPROVED_STATUS.equals(s.getStatus())) {
                ok.add(s.getTeam());
            }
        }
        List<String> out = new ArrayList<String>();
        for (String t : CALL_TEAMS) {
            if (ok.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private List<String> designers(String bid) {
        List<String> out = new ArrayList<String>();
        for (String e : items.selectActiveEmpsAll(bid)) {
            if (ProposalAccess.KIND_DS.equals(items.selectActiveKind(bid, e)) && activeDesigner(e)) {
                out.add(e);
            }
        }
        return out;
    }

    private boolean activeDesigner(String emp) {
        SysUser u = users.selectByEmpNo(emp);
        return u != null && "ACTIVE".equals(u.getStatus()) && u.getRole() != null && Teams.DESIGNER_TEAM.equals(u.getRole().trim());
    }

    private void send(String emp, String designerTaskId, TaskContext ctx, String body) {
        notes.create(emp, "쪽지", body, ctx.getInstitutionId(), designerTaskId, null, ctx.getStage(), NotificationCommandService.SYSTEM_SENDER);
    }

    private static String name(TaskContext ctx) {
        return ctx.getInstitutionName() == null ? "" : ctx.getInstitutionName();
    }
}
