package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidAssigneeView;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.ProposalTeamMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Ids;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.web.Actor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 제안팀(영업 BID_ASSIGNMENT · 전산/디자이너 BID_IT_ASSIGNMENT)과 팀 작업 담당 칸(TASKS.ASSIGNEE)을 맞춘다(12-08).
 * ① 바뀐 직후(건 잠금 안): 빠진 사람이 담당 칸이면 — 같은 부서에 한 명만 들어오면 그 사람, 아니면 비움(다음 쓰기에서 선점). 상태는 그대로.
 * ② 쓰기 관문: 호출자가 그 부서 제안팀이고 담당 칸 글자가 지금 제안팀 누구와도 맞지 않으면(낡음) 호출자에게 넘긴다.
 * ③ 제안서 담당자 배정 반영 때 영업·그 종류 작업 행이 없으면 만든다(178, 디자이너는 12-11 결함 ②).
 * 예산 작업은 제안팀이 없어 다루지 않는다. 매퍼만 써서 서비스 순환이 없다. ⚠️ X-Emp-No 자기신고 위의 업무 규칙.
 */
@Component
public class ProposalTeamTaskSync {

    public static final String ACT_TASK_SYNC = "TASK_SYNC", ACT_TASK_TAKEOVER = "TASK_TAKEOVER";
    public static final String SALES_TEAM = Teams.DESIGNER_HOME_TEAM;   // 영업
    public static final String IT_TEAM = "전산";

    private final TaskMapper tasks;
    private final SysUserMapper users;
    private final ItAssignMapper items;
    private final BidAssignmentMapper sales;
    private final ProposalTeamMapper mapper;
    private final PrepMapper prepMapper;
    private final PrepAudit audit;

    public ProposalTeamTaskSync(TaskMapper tasks, SysUserMapper users, ItAssignMapper items, BidAssignmentMapper sales,
                                ProposalTeamMapper mapper, PrepMapper prepMapper, PrepAudit audit) {
        this.tasks = tasks;
        this.users = users;
        this.items = items;
        this.sales = sales;
        this.mapper = mapper;
        this.prepMapper = prepMapper;
        this.audit = audit;
    }

    /** 제안서 담당 종류(IT/DS) → TASKS.TEAM. */
    public static String taskTeamOfKind(String kind) {
        return ProposalAccess.KIND_DS.equals(kind) ? Teams.DESIGNER_TEAM : IT_TEAM;
    }

    /**
     * ③ 디자이너 제안팀 배정이 반영되는 순간(ProposalAssignService.activate — 실제 승인·시연 건너뛰기·팀장 직접·제안팀 변경이 모두 이 한 곳)
     * 그 건에 디자이너 작업(TASKS 행)이 없으면 만든다(12-11 시나리오 결함 ② — 작업함에 디자이너 줄이 없어 확정본·[제안 준비완료]가 막혔다).
     * 조건: 사전준비 행이 있고 목표 건이며 개설 뒤 끝나기 전(PrepService.writeOpen). 상태 '대기', 담당 칸은 비운다(전산 작업과 같은 선점 규칙).
     * 이미 있으면(동시 생성의 UK_TASKS_CASE_TEAM 포함) 아무것도 하지 않는다. 반환 = 새로 만든 작업 ID, 아니면 null. 부르는 쪽 트랜잭션.
     */
    public String ensureDesignerTask(String bid) {
        if (bid == null) {
            return null;
        }
        BidPrep p = prepMapper.selectPrep(bid);
        if (p == null || !WatchGate.isGoal(p) || !PrepService.writeOpen(p.getStateCd())) {
            return null;
        }
        return ensureTeamTask(bid, Teams.DESIGNER_TEAM);
    }

    /** 178 — 작업함 작업이 처음 생긴 때의 이력 이벤트(상태는 바꾸지 않는다). 이름은 PrepMapper.selectLog CASE 가 낸다(105 코드 행이 없어도). */
    public static final String EV_WRITE_START_ASSIGN = "WRITE_START_ASSIGN";

    /**
     * 178(사용자 12-12·12-13) — 작업함 작업이 생기는 유일한 때 = 제안서 담당자(IT/DS) 배정이 반영되는 순간(ProposalAssignService.activate:
     * 실제 승인·시연 건너뛰기·팀장 직접·제안팀 변경/교체). 그 건에 영업 작업과 그 종류의 작업(IT→전산, DS→디자이너)이 없으면 만든다.
     * 영업 작업을 이번에 처음 만들었으면 이력 1줄 WRITE_START_ASSIGN(상태 그대로, REQ_ID = 배정 결재 번호·LEAD_SELF 는 NULL).
     * 조건: 목표 건·개설 뒤 끝나기 전(writeOpen). 관심 건에는 만들지 않는다(fail-closed). 상태 '대기', 담당 칸 비움(첫 쓰기가 선점).
     * 부르는 쪽 트랜잭션·건 잠금 안. 반환 = 새로 만든 작업 ID.
     */
    public List<String> ensureProposalTasks(String bid, String kind, Long reqId, String actorEmp, int verified, String now) {
        List<String> made = new ArrayList<String>();
        if (bid == null || !(ProposalAccess.KIND_IT.equals(kind) || ProposalAccess.KIND_DS.equals(kind))) {
            return made;
        }
        BidPrep p = prepMapper.selectPrep(bid);
        if (p == null || !WatchGate.isGoal(p) || !PrepService.writeOpen(p.getStateCd())) {
            return made;
        }
        String sales = ensureTeamTask(bid, SALES_TEAM);
        if (sales != null) {
            made.add(sales);
        }
        String own = ensureTeamTask(bid, taskTeamOfKind(kind));
        if (own != null) {
            made.add(own);
        }
        if (sales != null) {
            prepMapper.insertLog(bid, EV_WRITE_START_ASSIGN, p.getStateCd(), p.getStateCd(), null, reqId, null, actorEmp, verified, now);
        }
        return made;
    }

    /** 그 팀 작업이 없으면 만든다(UK_TASKS_CASE_TEAM 동시 생성은 남의 것을 그대로 둔다). 반환 = 새 작업 ID, 아니면 null. */
    private String ensureTeamTask(String bid, String team) {
        if (tasks.selectTaskIdByTeam(bid, team) != null) {
            return null;
        }
        String id = Ids.task();
        try {
            tasks.insert(id, bid, team);
        } catch (DuplicateKeyException e) {   // 같은 건 동시 반영(UK) — 남이 만들었으면 그대로, 작업 ID 충돌이면 그대로 올린다
            if (tasks.selectTaskIdByTeam(bid, team) != null) {
                return null;
            }
            throw e;
        }
        return id;
    }

    /** ① 변경 반영 직후 — 부르는 쪽 트랜잭션. removed 가 비면 아무것도 하지 않는다. */
    public void onTeamChanged(String bid, String taskTeam, List<String> removed, List<String> added, Actor actor, BoardUiIds.Ui ui) {
        if (bid == null || removed == null || removed.isEmpty()) {
            return;
        }
        String taskId = tasks.selectTaskIdByTeam(bid, taskTeam);
        Task t = taskId == null ? null : tasks.selectById(taskId);
        String a = t == null ? null : trim(t.getAssignee());
        if (a == null) {
            return;
        }
        boolean hit = false;
        for (String e : removed) {
            if (matches(a, e)) {
                hit = true;
                break;
            }
        }
        if (!hit) {
            return;
        }
        String next = added != null && added.size() == 1 ? claimKey(added.get(0)) : null;
        if (mapper.updateTaskAssigneeIf(taskId, t.getAssignee(), next) == 1) {
            audit.record(bid, ACT_TASK_SYNC, "OK", stateOf(bid), next == null ? "CLEARED" : "HANDED", actor,
                    ui == null ? BoardUiIds.unknown() : ui);
        }
    }

    /** ② 쓰기 관문 — 넘겼으면 새 담당 값, 아니면 null(호출자가 원래 403 을 그대로 던진다). */
    public String takeoverIfStale(SysUser me, String taskId, Actor actor) {
        Task t = taskId == null ? null : tasks.selectById(taskId);
        if (me == null || t == null || !ApproverRules.active(me)) {
            return null;
        }
        String a = trim(t.getAssignee());
        if (a == null) {
            return null;   // 미배정은 기존 선점 규칙
        }
        List<String> members = membersOf(t.getBidCaseId(), t.getTeam());
        if (members == null || !members.contains(me.getEmpNo())) {
            return null;
        }
        for (String m : members) {
            if (matches(a, m)) {
                return null;   // 지금 담당이 제안팀에 있다 — 남의 작업(403 유지)
            }
        }
        String key = claimKey(me.getEmpNo());
        if (key == null || mapper.updateTaskAssigneeIf(taskId, t.getAssignee(), key) != 1) {
            return null;
        }
        audit.record(t.getBidCaseId(), ACT_TASK_TAKEOVER, "OK", stateOf(t.getBidCaseId()), null, actor, BoardUiIds.unknown());
        return key;
    }

    /** 그 작업 팀의 지금 제안팀 사번. null = 제안팀 개념이 없는 팀(예산 등). */
    public List<String> membersOf(String bid, String team) {
        if (bid == null || team == null) {
            return null;
        }
        List<String> out = new ArrayList<String>();
        if (SALES_TEAM.equals(team)) {
            for (BidAssigneeView v : sales.selectActiveAssignees(bid)) {
                out.add(v.getEmpNo());
            }
            return out;
        }
        String kind = Teams.DESIGNER_TEAM.equals(team) ? ProposalAccess.KIND_DS : IT_TEAM.equals(team) ? ProposalAccess.KIND_IT : null;
        if (kind == null) {
            return null;
        }
        for (String e : items.selectActiveEmpsAll(bid)) {
            if (kind.equals(items.selectActiveKind(bid, e))) {
                out.add(e);
            }
        }
        return out;
    }

    private boolean matches(String assignee, String emp) {
        if (assignee.equals(emp)) {
            return true;
        }
        SysUser u = users.selectByEmpNo(emp);
        return u != null && assignee.equals(trim(u.getName()));
    }

    /** 담당 칸 값 — 이름이 전체 ACTIVE 중 하나면 이름(TeamTaskGate·DesignReviewService 둘 다 본인으로 읽음), 아니면 사번. */
    private String claimKey(String emp) {
        SysUser u = emp == null ? null : users.selectByEmpNo(emp);
        if (u == null) {
            return null;
        }
        String name = trim(u.getName());
        if (name == null) {
            return emp;
        }
        int n = 0;
        for (SysUser x : users.selectByName(name)) {
            if ("ACTIVE".equals(x.getStatus())) {
                n++;
            }
        }
        return n == 1 ? name : emp;
    }

    private String stateOf(String bid) {
        BidPrep p = prepMapper.selectPrep(bid);
        return p == null || p.getStateCd() == null ? "NONE" : p.getStateCd();
    }

    private static String trim(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }
}
