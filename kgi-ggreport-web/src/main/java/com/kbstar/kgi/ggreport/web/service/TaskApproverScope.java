package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.stereotype.Component;

/**
 * 팀 작업 1차 결재(팀장)의 건 범위 — security F6(12-11). TaskCommandService.approve 의 역할 검사 뒤에 본다(반려 포함).
 * <ul>
 *   <li>영업팀장(영업 작업·디자이너 1차) = {@link BoardAccess#inOrgReach} — 승인 취소(mayReopen)와 같은 선. 꺼짐이면 통과, 관심 건은 ♥ 주인·활성 담당만.</li>
 *   <li>전산팀장 = 꺼짐이면 통과(옛 규칙). 켜짐이면 그 건 활성 IT 배정자, 또는 작업 담당(사번, 또는 전체 활성 중 유일한 이름)이 내 팀원(reach.itPeople) —
 *       작업함 '우리 팀'(TaskBoardService.teamVisible)과 같은 선. BROKEN·소속 없음은 itPeople 이 비어 막힌다(fail-closed).</li>
 *   <li>예산팀장 = 12-08 폐지 팀 — 조직표에 범위가 없어 지금 동작 그대로(통과).</li>
 *   <li>영업부장(최종·팀장 담당 1차) = 여기서 보지 않는다 — approve 의 legacyHead(security H1) 그대로.</li>
 * </ul>
 * ⚠️ 결재자 신원은 X-Emp-No 자기신고다 — 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Component
public class TaskApproverScope {

    private static final String SALES_LEAD = Teams.leadOf(Teams.DESIGNER_HOME_TEAM);   // 영업팀장

    private final BoardAccess board;
    private final OrgScope org;
    private final ItAssignMapper items;
    private final SysUserMapper users;

    public TaskApproverScope(BoardAccess board, OrgScope org, ItAssignMapper items, SysUserMapper users) {
        this.board = board;
        this.org = org;
        this.items = items;
        this.users = users;
    }

    /** needRole = approve 가 정한 결재 역할. 영업부장은 호출하지 않는다(legacyHead 가 본다). */
    public boolean inScope(SysUser approver, Task task, String needRole) {
        if (approver == null || task == null || needRole == null) {
            return false;
        }
        if (SALES_LEAD.equals(needRole)) {
            return board.inOrgReach(approver, task.getBidCaseId());
        }
        if (OrgScope.IT_LEAD_ROLE.equals(needRole)) {
            return itLeadReaches(approver, task);
        }
        return true;
    }

    boolean itLeadReaches(SysUser me, Task task) {
        OrgScope.Reach r = org.reach(me);
        if (r.mode == OrgScope.Mode.OFF) {
            return true;
        }
        String bid = task.getBidCaseId();
        boolean okBid = bid != null && !bid.isEmpty() && bid.length() <= 64;
        if (okBid) {
            Boolean w = board.watchDecide(me.getEmpNo(), bid);   // 관심 건 — inOrgReach 와 같은 처리
            if (w != null) {
                return w.booleanValue();
            }
        }
        if (r.itPeople.isEmpty()) {
            return false;
        }
        if (okBid) {
            for (String e : items.selectActiveEmps(bid)) {
                if (r.itPeople.contains(e)) {
                    return true;
                }
            }
        }
        String a = task.getAssignee() == null ? "" : task.getAssignee().trim();
        if (a.isEmpty()) {
            return false;
        }
        if (r.itPeople.contains(a)) {
            return true;
        }
        SysUser only = null;
        int n = 0;
        for (SysUser u : users.selectByName(a)) {   // TeamTaskGate·DocCheckService 와 같은 '전체 활성 중 유일한 이름' 기준
            if ("ACTIVE".equals(u.getStatus())) {
                n++;
                only = u;
            }
        }
        return n == 1 && r.itPeople.contains(only.getEmpNo());
    }
}
