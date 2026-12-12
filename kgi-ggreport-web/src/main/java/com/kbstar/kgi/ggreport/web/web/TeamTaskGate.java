package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.service.BoardAccess;
import com.kbstar.kgi.ggreport.web.service.DesignReviewService;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.service.ProposalTeamTaskSync;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.stereotype.Component;

import javax.servlet.http.HttpServletRequest;

/**
 * 팀 작업(TASKS) 쓰기 문지기 — 임시저장·파일 올리기·지우기·제출(security 12-08). 읽기는 다루지 않는다.
 * <ul>
 *   <li>없는 작업 = 404(신원 검사보다 먼저 — 예전 계약 그대로)</li>
 *   <li>디자이너 작업 = {@link DesignGate#designerWriteActor} 그대로(M2)</li>
 *   <li>영업·전산·예산 = 등록된 활성 사용자(401·403) ∧ 역할이 그 팀의 팀원·팀장 ∧ (영업만) 건이 내 조직 범위 안({@link BoardAccess#inOrgReach})
 *       ∧ 미배정이면 선점 / 배정됐으면 담당 본인(사번 일치, 또는 전체 활성 사용자 중 이름이 나 하나 — DocCheckService 와 같은 기준)</li>
 * </ul>
 * 통과하면 담당 비교·선점에 쓸 <b>서버가 정한 문자열</b>을 돌려준다 — 요청의 by·X-User-Id 는 쓰지 않는다.
 * 403 은 접근 이력에 DENIED(고정 문구). ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다 — 사칭 방지가 아니다.
 */
@Component
public class TeamTaskGate {

    static final String NOT_OWNER = "이 작업을 고칠 수 있는 담당자가 아닙니다.";

    private final TaskMapper tasks;
    private final SysUserMapper users;
    private final MenuGuard guard;
    private final DesignGate designGate;
    private final BoardAccess board;
    private final ProposalTeamTaskSync teamSync;

    private final PrepMapper preps;

    public TeamTaskGate(TaskMapper tasks, SysUserMapper users, MenuGuard guard, DesignGate designGate, BoardAccess board,
                        ProposalTeamTaskSync teamSync, PrepMapper preps) {
        this.preps = preps;
        this.teamSync = teamSync;
        this.tasks = tasks;
        this.users = users;
        this.guard = guard;
        this.designGate = designGate;
        this.board = board;
    }

    public String writeActor(HttpServletRequest req, String taskId) {
        Task t = tasks.selectById(taskId);
        if (t == null) {
            throw ApiException.notFound("task not found");
        }
        // 12-11 — 중단된 건의 작업은 쓰기 불가(security). BID_PREP 행이 없는 옛 건은 영향 없다. 선례: DesignReviewService.open
        BidPrep prep = t.getBidCaseId() == null ? null : preps.selectPrep(t.getBidCaseId());
        if (prep != null && PrepService.CANCELLED.equals(prep.getStateCd())) {
            java.util.Map<String, Object> d = new java.util.LinkedHashMap<String, Object>();
            d.put("code", "PREP_CANCELLED");
            d.put("message", "확정이 취소되거나 중단된 건이라 작업을 고칠 수 없습니다.");
            throw ApiException.withDetail(409, d);
        }
        if (Teams.DESIGNER_TEAM.equals(t.getTeam())) {
            String forced = designGate.designerWriteActor(req, taskId);
            if (forced == null) {
                throw DesignReviewService.stateChanged();   // 두 읽기 사이 팀이 바뀐 경우(방어)
            }
            return forced;
        }
        SysUser me = guard.requireActiveUser(req);
        try {
            return ownerKey(me, t);
        } catch (ApiException e) {
            // 12-08 — 제안팀에서 빠진 사람이 담당 칸에 남은 경우만 인수. 역할·영업 조직 범위 검사는 인수에도 그대로 건다
            if (e.getStatus() == 403 && Teams.AUTHORING_TEAMS.contains(t.getTeam()) && isWriterOf(me, t.getTeam())
                    && (!Teams.DESIGNER_HOME_TEAM.equals(t.getTeam()) || board.inOrgReach(me, t.getBidCaseId()))) {
                String took = teamSync.takeoverIfStale(me, taskId, Actor.of(req));
                if (took != null) {
                    return took;
                }
            }
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        }
    }

    String ownerKey(SysUser me, Task t) {
        String team = t.getTeam();
        if (!Teams.AUTHORING_TEAMS.contains(team) || !isWriterOf(me, team)) {
            throw notOwner();
        }
        // 조직 범위는 영업만 — 조직표(OrgScope)에 전산·예산 팀원의 건 범위가 없다(켜짐이면 빈 집합이라 전원 막힌다). 받는 사람 계산(DesignReviewService.recipients)과 같은 선.
        if (Teams.DESIGNER_HOME_TEAM.equals(team) && !board.inOrgReach(me, t.getBidCaseId())) {
            throw notOwner();
        }
        String name = trimOrNull(me.getName());
        boolean uniqueName = name != null && activeNamed(name) == 1;
        String a = trimOrNull(t.getAssignee());
        if (a == null) {
            // 178 F1(security) — 빈 담당 칸 선점은 그 건의 제안팀(영업 = 활성 담당 영업, 전산 = 활성 IT 배정자)만. 사전준비 행이 없는 옛 건·제안팀 개념이 없는 팀(예산)은 기존 규칙
            if (t.getBidCaseId() != null && preps.selectPrep(t.getBidCaseId()) != null) {
                java.util.List<String> members = teamSync.membersOf(t.getBidCaseId(), team);
                if (members != null && !members.contains(me.getEmpNo())) {
                    throw notOwner();
                }
            }
            return uniqueName ? name : me.getEmpNo();   // 선점 값 — 이름이 유일하면 이름(화면·골든 호환), 아니면 사번
        }
        if (a.equals(me.getEmpNo()) || (uniqueName && a.equals(name))) {
            return t.getAssignee();   // 서비스가 원문 그대로 equals 비교한다
        }
        throw notOwner();
    }

    /** 그 팀의 팀원·팀장만 — 영업부장(teamOf=영업)·다른 팀·디자이너·임원은 아니다. */
    static boolean isWriterOf(SysUser me, String team) {
        String r = me.getRole() == null ? "" : me.getRole().trim();
        return r.equals(team + Teams.TEAM_SUFFIX) || r.equals(Teams.leadOf(team));
    }

    /**
     * 전체(팀 무관) ACTIVE 중 그 이름인 사람 수 — 점검 표시(DocCheckService)와 같은 기준이고, 이름으로 가는 쪽지가
     * 타 팀 동명이인에게 보이지 않게 한다. 세션 캐시를 쓰지 않는 조회.
     */
    private int activeNamed(String name) {
        int n = 0;
        for (SysUser u : users.selectByName(name)) {
            if ("ACTIVE".equals(u.getStatus())) {
                n++;
            }
        }
        return n;
    }

    private static ApiException notOwner() {
        return new ApiException(403, NOT_OWNER);
    }

    private static String trimOrNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }
}
