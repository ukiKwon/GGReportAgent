package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * 팀 작업 읽기(GET /tasks/{id}·/files·/files/{name}·/handoff) 범위 — security F2(12-11). 작업함 목록(TaskBoardService, 060765f3)과 같은 선을 <b>건 단위</b>로 본다
 * — 이관 패키지가 같은 건 다른 파트의 본문·첨부 task_id 를 싣기 때문(건 안의 작업 하나를 볼 수 있으면 그 건의 작업을 본다).
 * <p>CASE = ① 내 업무: 그 건 어느 작업의 담당(사번, 또는 전체 활성 중 유일한 이름) · 그 건 활성 영업 배정 · 활성 제안팀 배정(종류 = 지금 역할)
 * ② 우리 팀: 그 건에 내 파트 작업이 있고 영업·디자이너는 건 부서 ∈ 내 부서(inReachCase — 꺼짐 제한 없음, 관심 건 false), 전산팀장은 활성 IT 배정자 ∈ 내 팀원, 전산팀원은 없음
 * ③ 결재자: 그 건 작업의 팀장 역할 ∧ TaskApproverScope 범위 안, 또는 옛 흐름 부장(legacyHead) ∧ 디자이너·팀장 담당 작업이 있음
 * ④ 읽기 전용(영업부장·임원): reachesCase(대표·꺼짐 영업부장 = 전부, 부서장 = 자기 부서, 본부장 = 지정 영업 부서).
 * IT_ONLY = 본부장의 IT 근거만(활성 IT 배정자 ∈ 지정 IT 부서 사람) — 전산 작업만, 이관 패키지는 안 된다. BROKEN 은 ①③ 만.
 * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다 — 사칭 방지가 아니다.
 */
@Service
@Transactional(readOnly = true)
public class TaskReadAccess {

    public enum Level { NONE, IT_ONLY, CASE }

    private final TaskMapper tasks;
    private final SysUserMapper users;
    private final OrgScope org;
    private final BoardAccess board;
    private final BidAssignmentService assignments;
    private final ItAssignMapper items;
    private final TaskApproverScope approvers;

    public TaskReadAccess(TaskMapper tasks, SysUserMapper users, OrgScope org, BoardAccess board,
                          BidAssignmentService assignments, ItAssignMapper items, TaskApproverScope approvers) {
        this.tasks = tasks;
        this.users = users;
        this.org = org;
        this.board = board;
        this.assignments = assignments;
        this.items = items;
        this.approvers = approvers;
    }

    public Level level(SysUser me, Task t) {
        if (me == null || t == null || !"ACTIVE".equals(me.getStatus())) {
            return Level.NONE;
        }
        String bid = okBid(t.getBidCaseId());
        List<Task> all = bid == null ? Collections.singletonList(t) : tasks.selectByBidCase(bid);
        if (all.isEmpty()) {
            all = Collections.singletonList(t);
        }
        if (mine(me, bid, all) || teamOrApprover(me, bid, all)) {
            return Level.CASE;
        }
        return viewer(me, bid);
    }

    /** wholeCase = 이관 패키지처럼 같은 건 다른 파트 본문을 싣는 읽기. */
    public static boolean allows(Level lv, Task t, boolean wholeCase) {
        if (lv == Level.CASE) {
            return true;
        }
        return lv == Level.IT_ONLY && !wholeCase && ProposalTeamTaskSync.IT_TEAM.equals(t.getTeam());
    }

    private boolean mine(SysUser me, String bid, List<Task> all) {
        String name = trim(me.getName());
        boolean unique = name != null && activeNamed(name) == 1;
        for (Task x : all) {
            String a = trim(x.getAssignee());
            if (a != null && (a.equals(me.getEmpNo()) || (unique && a.equals(name)))) {
                return true;
            }
        }
        if (bid == null) {
            return false;
        }
        if (assignments.isActiveAssignee(bid, me.getEmpNo())) {
            return true;
        }
        String kind = items.selectActiveKind(bid, me.getEmpNo());
        return kind != null && kind.equals(ProposalAccess.kindOfRole(me));
    }

    private boolean teamOrApprover(SysUser me, String bid, List<Task> all) {
        String role = trim(me.getRole());
        if (role == null) {
            return false;
        }
        String part = TaskBoardService.teamOf(me);
        Boolean partOk = null;
        List<SysUser> everyone = null;
        for (Task x : all) {
            String team = x.getTeam();
            if (part != null && part.equals(team) && bid != null) {
                if (partOk == null) {
                    partOk = partVisible(me, part, bid);
                }
                if (partOk) {
                    return true;
                }
            }
            if (!Teams.AUTHORING_TEAMS.contains(team) && !Teams.DESIGNER_TEAM.equals(team)) {
                continue;   // 에이전트 단계 — leadOf 가 영업부장을 돌려주므로 결재자 판정에 넣지 않는다
            }
            String lead = Teams.leadOf(team);
            if (role.equals(lead) && approvers.inScope(me, x, lead)) {
                return true;
            }
            if (Teams.FINAL_APPROVER.equals(role)) {
                if (everyone == null) {
                    everyone = users.selectAll();
                }
                if ((Teams.DESIGNER_TEAM.equals(team) || TaskCommandService.isLeadOwned(everyone, team, x.getAssignee()))
                        && org.legacyHead(me)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean partVisible(SysUser me, String part, String bid) {
        OrgScope.Reach r = org.reach(me);
        if (r.mode == OrgScope.Mode.BROKEN) {
            return false;
        }
        if (ProposalTeamTaskSync.IT_TEAM.equals(part)) {
            return board.watchDecide(me.getEmpNo(), bid) == null && anyIn(items.selectActiveEmps(bid), r.itPeople);
        }
        return assignments.inReachCase(bid, r);   // TaskBoardService.inDeptReach 와 같은 선(꺼짐 true, 관심 건 false)
    }

    private Level viewer(SysUser me, String bid) {
        String role = trim(me.getRole());
        if (role == null || !TaskBoardService.VIEWER_ROLES.contains(role) || bid == null) {
            return Level.NONE;
        }
        OrgScope.Reach r = org.reach(me);
        if (r.mode == OrgScope.Mode.BROKEN || !r.headLike()) {
            return Level.NONE;
        }
        if (assignments.reachesCase(me, bid)) {
            return Level.CASE;
        }
        if (!r.itPeople.isEmpty() && board.watchDecide(me.getEmpNo(), bid) == null
                && anyIn(items.selectActiveEmps(bid), r.itPeople)) {
            return Level.IT_ONLY;
        }
        return Level.NONE;
    }

    private int activeNamed(String name) {
        int n = 0;
        for (SysUser u : users.selectByName(name)) {
            if ("ACTIVE".equals(u.getStatus())) {
                n++;
            }
        }
        return n;
    }

    private static boolean anyIn(Collection<String> a, Collection<String> b) {
        if (a == null || b == null) {
            return false;
        }
        for (String x : a) {
            if (b.contains(x)) {
                return true;
            }
        }
        return false;
    }

    private static String okBid(String bid) {
        return bid == null || bid.isEmpty() || bid.length() > 64 ? null : bid;
    }

    private static String trim(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }
}
