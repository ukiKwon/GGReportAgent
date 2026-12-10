package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.TaskBoardFacts;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskBoardMapper;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 작업함 목록 표(사용자 12-11 A안) — GET /tasks/board. 행 = 내 파트(영업·전산·디자이너)의 팀 작업 1건.
 *
 * <p><b>범위</b>(사용자 12-11 · 팀 결정 = security ⓐ): 내 업무(mine) = 담당 칸이 나이거나 제안팀 활성 배정이 나인 건.
 * 우리 팀 업무(team) = 내 업무 ∪ 다음 — 영업·디자이너: 건 부서 ∈ 내 부서(reach.deptCds, 꺼짐이면 제한 없음 — 쓰기 관문 TeamTaskGate·디자인 ready 와 같은 선),
 * 전산팀장: 그 건 활성 IT 배정자 ∈ 내 팀원(reach.itPeople), 전산팀원: 없음(내 배정 건만). 조직표 BROKEN·관심(비GOAL) 건은 내 업무만(fail-closed).
 *
 * <p><b>질의 수</b>(security F3): 사용자 1 + 행 1 + reach 1회(OrgScope.reach) + 건 부서 1회(켜짐) + (전산팀장) 배정 묶음 + 건 500개 묶음마다 5.
 * 건 부서 기록이 없는 옛 건만 inReachCase 로 건별 판정하고, 한 요청에 {@link #FALLBACK_MAX} 건을 넘으면 false.
 *
 * <p>응답에 사번·담당 칸 원문을 싣지 않는다(이름 + me). 다른 부서 칩의 task_id 는 싣지 않는다(security F2 — 작업 읽기 끝점에 신원 검사가 없다).
 * ⚠️ me·범위 판정은 X-Emp-No 자기신고 위의 업무 규칙이다 — 사칭 방지가 아니다.
 */
@Service
@Transactional(readOnly = true)
public class TaskBoardService {

    public static final String SCOPE_MINE = "mine", SCOPE_TEAM = "team";
    static final List<String> DEPTS = Collections.unmodifiableList(Arrays.asList(
            ProposalTeamTaskSync.SALES_TEAM, ProposalTeamTaskSync.IT_TEAM, Teams.DESIGNER_TEAM));
    static final List<String> FINAL_EVENTS = Collections.unmodifiableList(Arrays.asList(
            PrepSubmitService.EV_SUBMIT, PrepSubmitService.EV_APPROVE, PrepSubmitService.EV_REJECT,
            PrepSubmitService.EV_WITHDRAW, PrepSubmitService.EV_CANCEL, PrepSubmitService.EV_REOPEN_APPROVE));
    private static final int CHUNK = 500;          // Oracle IN 목록 1000 상한
    static final int FALLBACK_MAX = 200;           // 건 부서 기록 없는 옛 건의 건별 판정 상한(security F3 — 반복 호출 부하)
    static final String K_APPROVAL = "APPROVAL", K_DESIGN = "DESIGN_CHECK", K_FINAL = "FINAL_SUBMIT";

    private final TaskBoardMapper mapper;
    private final SysUserMapper users;
    private final OrgScope org;
    private final BidAssignmentService assignments;

    public TaskBoardService(TaskBoardMapper mapper, SysUserMapper users, OrgScope org, BidAssignmentService assignments) {
        this.mapper = mapper;
        this.users = users;
        this.org = org;
        this.assignments = assignments;
    }

    public Map<String, Object> board(SysUser me, String scope) {
        String team = teamOf(me);
        Directory dir = new Directory(users.selectAll());
        List<TaskBoardFacts.Row> rows = team == null ? Collections.<TaskBoardFacts.Row>emptyList()
                : mapper.selectRows(team, dir.keysOf(me), me.getEmpNo(),
                        ProposalTeamTaskSync.SALES_TEAM.equals(team), kindOf(team));
        OrgScope.Reach reach = rows.isEmpty() ? null : org.reach(me);   // 한 요청에 1회
        boolean on = reach != null && reach.mode != OrgScope.Mode.OFF;
        Map<String, String> caseDepts = on ? org.caseDepts() : Collections.<String, String>emptyMap();
        Map<String, Set<String>> itTeam = reach != null && ProposalTeamTaskSync.IT_TEAM.equals(team) && !reach.itPeople.isEmpty()
                ? itAssignees(rows) : Collections.<String, Set<String>>emptyMap();
        int[] fallback = {0};
        List<TaskBoardFacts.Row> mine = new ArrayList<TaskBoardFacts.Row>();
        List<TaskBoardFacts.Row> teamRows = new ArrayList<TaskBoardFacts.Row>();
        for (TaskBoardFacts.Row r : rows) {
            boolean m = r.getIsMine() == 1;
            if (m) {
                mine.add(r);
            }
            if (m || teamVisible(team, r, reach, caseDepts, itTeam, fallback)) {
                teamRows.add(r);
            }
        }
        List<TaskBoardFacts.Row> pick = SCOPE_TEAM.equals(scope) ? teamRows : mine;
        Facts f = load(pick);
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (TaskBoardFacts.Row r : pick) {
            items.add(item(me, team, r, f, dir, caseDepts));
        }
        Collections.sort(items, new Comparator<Map<String, Object>>() {   // 마감 가까운 순, 마감 없음은 뒤(안정 정렬 — 같으면 SEQ_NO 순 유지)
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                String x = (String) a.get("bid_date"), y = (String) b.get("bid_date");
                if (x == null || y == null) {
                    return x == null ? (y == null ? 0 : 1) : -1;
                }
                return x.compareTo(y);
            }
        });
        Map<String, Object> counts = new LinkedHashMap<String, Object>();
        counts.put("mine", mine.size());
        counts.put("team", teamRows.size());
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("scope", SCOPE_TEAM.equals(scope) ? SCOPE_TEAM : SCOPE_MINE);
        out.put("team", team);
        out.put("counts", counts);
        out.put("items", items);
        return out;
    }

    /** 작업함 파트 — 쓰는 역할만(영업팀·영업팀장·전산팀·전산팀장·디자이너). 영업부장·임원·예산(은퇴)·모르는 역할은 null(빈 목록). */
    static String teamOf(SysUser me) {
        String r = me == null || me.getRole() == null ? "" : me.getRole().trim();
        if (Teams.DESIGNER_TEAM.equals(r)) {
            return Teams.DESIGNER_TEAM;
        }
        for (String t : new String[]{ProposalTeamTaskSync.SALES_TEAM, ProposalTeamTaskSync.IT_TEAM}) {
            if (r.equals(t + Teams.TEAM_SUFFIX) || r.equals(Teams.leadOf(t))) {
                return t;
            }
        }
        return null;
    }

    private static String kindOf(String team) {
        return Teams.DESIGNER_TEAM.equals(team) ? ProposalAccess.KIND_DS
                : ProposalTeamTaskSync.IT_TEAM.equals(team) ? ProposalAccess.KIND_IT : null;
    }

    private static String teamOfKind(String kind) {
        if ("SALES".equals(kind)) {
            return ProposalTeamTaskSync.SALES_TEAM;
        }
        return ProposalAccess.KIND_DS.equals(kind) ? Teams.DESIGNER_TEAM
                : ProposalAccess.KIND_IT.equals(kind) ? ProposalTeamTaskSync.IT_TEAM : null;
    }

    /** '우리 팀' 판정(내 업무가 아닌 행). 위 클래스 주석의 범위 규칙 그대로 — 모르면 false. */
    private boolean teamVisible(String team, TaskBoardFacts.Row r, OrgScope.Reach reach, Map<String, String> caseDepts,
                                Map<String, Set<String>> itTeam, int[] fallback) {
        if (reach == null || reach.mode == OrgScope.Mode.BROKEN || r.getGoalCase() != 1) {
            return false;   // 조직표 고장·관심 건 — 내 업무만(fail-closed)
        }
        String bid = r.getBidCaseId();
        if (ProposalTeamTaskSync.IT_TEAM.equals(team)) {
            Set<String> its = itTeam.get(bid);
            if (its != null) {
                for (String e : its) {
                    if (reach.itPeople.contains(e)) {
                        return true;
                    }
                }
            }
            return false;   // 전산팀원(itPeople 비어 있음)은 여기서 늘 false
        }
        if (reach.deptCds == null) {
            return true;    // 꺼짐(옛 규칙) — 쓰기 관문 inOrgReach 도 true
        }
        if (reach.deptCds.isEmpty()) {
            return false;
        }
        String d = caseDepts.get(bid);
        if (d != null) {
            return reach.deptCds.contains(d);
        }
        if (fallback[0]++ >= FALLBACK_MAX) {
            return false;
        }
        return assignments.inReachCase(bid, reach);   // 건 부서 기록 없는 옛 건만 — 쓰기 관문과 같은 판정(사람 기준 대체)
    }

    /** 내 업무가 아닌 행의 건마다 활성 IT 배정자(전산팀장 범위 판정용). */
    private Map<String, Set<String>> itAssignees(List<TaskBoardFacts.Row> rows) {
        List<String> bids = new ArrayList<String>();
        for (TaskBoardFacts.Row r : rows) {
            if (r.getIsMine() != 1) {
                bids.add(r.getBidCaseId());
            }
        }
        bids = new ArrayList<String>(new LinkedHashSet<String>(bids));
        Map<String, Set<String>> out = new HashMap<String, Set<String>>();
        for (int i = 0; i < bids.size(); i += CHUNK) {
            for (TaskBoardFacts.Member m : mapper.selectMembers(bids.subList(i, Math.min(bids.size(), i + CHUNK)))) {
                if (!ProposalAccess.KIND_IT.equals(m.getKindCd())) {
                    continue;
                }
                Set<String> s = out.get(m.getBidCaseId());
                if (s == null) {
                    s = new HashSet<String>();
                    out.put(m.getBidCaseId(), s);
                }
                s.add(m.getEmpNo());
            }
        }
        return out;
    }

    // ── 일괄 읽기 ──────────────────────────────────────────────────────

    static final class Facts {
        final Map<String, Map<String, TaskBoardFacts.DeptTask>> tasks = new HashMap<String, Map<String, TaskBoardFacts.DeptTask>>();
        final Map<String, Map<String, List<TaskBoardFacts.Member>>> members = new HashMap<String, Map<String, List<TaskBoardFacts.Member>>>();
        final Map<String, TaskBoardFacts.Round> rounds = new HashMap<String, TaskBoardFacts.Round>();
        final Map<String, List<String>> leads = new HashMap<String, List<String>>();
        final Map<String, TaskBoardFacts.FinalFact> finals = new HashMap<String, TaskBoardFacts.FinalFact>();
    }

    private Facts load(List<TaskBoardFacts.Row> rows) {
        Facts f = new Facts();
        List<String> bids = new ArrayList<String>(new LinkedHashSet<String>(bidsOf(rows)));
        for (int i = 0; i < bids.size(); i += CHUNK) {
            List<String> part = bids.subList(i, Math.min(bids.size(), i + CHUNK));
            for (TaskBoardFacts.DeptTask t : mapper.selectDeptTasks(part, DEPTS)) {
                bucket(f.tasks, t.getBidCaseId()).put(t.getTeam(), t);
            }
            for (TaskBoardFacts.Member m : mapper.selectMembers(part)) {
                String team = teamOfKind(m.getKindCd());
                if (team != null) {
                    Map<String, List<TaskBoardFacts.Member>> byTeam = f.members.get(m.getBidCaseId());
                    if (byTeam == null) {
                        byTeam = new HashMap<String, List<TaskBoardFacts.Member>>();
                        f.members.put(m.getBidCaseId(), byTeam);
                    }
                    List<TaskBoardFacts.Member> l = byTeam.get(team);
                    if (l == null) {
                        l = new ArrayList<TaskBoardFacts.Member>();
                        byTeam.put(team, l);
                    }
                    l.add(m);
                }
            }
            for (TaskBoardFacts.Round r : mapper.selectLatestRounds(part)) {
                f.rounds.put(r.getTaskId(), r);
            }
            for (TaskBoardFacts.Recip c : mapper.selectOpenRoundLeads(part)) {
                List<String> l = f.leads.get(c.getTaskId());
                if (l == null) {
                    l = new ArrayList<String>();
                    f.leads.put(c.getTaskId(), l);
                }
                l.add(c.getEmpNo());
            }
            for (TaskBoardFacts.FinalFact x : mapper.selectFinalSubmit(part, FINAL_EVENTS)) {
                TaskBoardFacts.FinalFact prev = f.finals.get(x.getBidCaseId());   // 처리 전 단계가 여럿이면 가장 앞 단계
                if (prev == null || (x.getStepNo() != null && (prev.getStepNo() == null || x.getStepNo() < prev.getStepNo()))) {
                    f.finals.put(x.getBidCaseId(), x);
                }
            }
        }
        for (Map<String, List<TaskBoardFacts.Member>> byTeam : f.members.values()) {
            for (List<TaskBoardFacts.Member> l : byTeam.values()) {
                Collections.sort(l, new Comparator<TaskBoardFacts.Member>() {
                    @Override
                    public int compare(TaskBoardFacts.Member a, TaskBoardFacts.Member b) {
                        int c = nz(a.getAssignedAt()).compareTo(nz(b.getAssignedAt()));
                        return c != 0 ? c : nz(a.getEmpNo()).compareTo(nz(b.getEmpNo()));
                    }
                });
            }
        }
        return f;
    }

    private static List<String> bidsOf(List<TaskBoardFacts.Row> rows) {
        List<String> out = new ArrayList<String>();
        for (TaskBoardFacts.Row r : rows) {
            out.add(r.getBidCaseId());
        }
        return out;
    }

    private static Map<String, TaskBoardFacts.DeptTask> bucket(Map<String, Map<String, TaskBoardFacts.DeptTask>> m, String k) {
        Map<String, TaskBoardFacts.DeptTask> v = m.get(k);
        if (v == null) {
            v = new HashMap<String, TaskBoardFacts.DeptTask>();
            m.put(k, v);
        }
        return v;
    }

    // ── 한 줄 ──────────────────────────────────────────────────────────

    private Map<String, Object> item(SysUser me, String team, TaskBoardFacts.Row r, Facts f, Directory dir, Map<String, String> caseDepts) {
        String bid = r.getBidCaseId();
        Map<String, TaskBoardFacts.DeptTask> tasks = f.tasks.containsKey(bid) ? f.tasks.get(bid)
                : Collections.<String, TaskBoardFacts.DeptTask>emptyMap();
        Map<String, List<TaskBoardFacts.Member>> members = f.members.containsKey(bid) ? f.members.get(bid)
                : Collections.<String, List<TaskBoardFacts.Member>>emptyMap();
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("task_id", r.getTaskId());
        m.put("bid_case_id", bid);
        m.put("institution_id", r.getInstitutionId());
        m.put("institution_name", r.getInstitutionName());
        m.put("stage", r.getStage());
        m.put("bid_date", r.getBidDate());
        m.put("schedule_confidence", r.getScheduleConfidence());
        m.put("is_mine", r.getIsMine() == 1);
        List<Map<String, Object>> depts = new ArrayList<Map<String, Object>>();
        for (String d : DEPTS) {
            TaskBoardFacts.DeptTask t = tasks.get(d);
            boolean minePart = d.equals(team);
            Map<String, Object> dm = new LinkedHashMap<String, Object>();
            dm.put("team", d);
            dm.put("task_id", minePart && t != null ? t.getTaskId() : null);   // security F2 — 다른 부서 작업 ID 는 내보내지 않는다
            dm.put("status", t == null ? null : t.getStatus());
            dm.put("stage_cd", stageCd(d, t == null ? null : t.getStatus()));
            dm.put("mine_part", minePart);
            dm.put("people", people(me, members.get(d), t, dir));
            depts.add(dm);
        }
        m.put("depts", depts);
        TaskBoardFacts.DeptTask my = tasks.get(team);
        if (my == null) {   // 행은 TASKS 에서 왔다 — 방어(두 읽기 사이 삭제)
            my = new TaskBoardFacts.DeptTask();
            my.setStatus(r.getStatus());
            my.setTeam(team);
        }
        Map<String, Object> approval = Teams.DESIGNER_TEAM.equals(team)
                ? designCheck(my, f.rounds.get(r.getTaskId()), f.leads.get(r.getTaskId()), dir)
                : teamApproval(team, my, dir, bid, caseDepts);
        Map<String, Object> fin = finalSubmit(f.finals.get(bid), dir);
        m.put("my_approval", approval);
        m.put("final_submit", fin);
        String[] t = turn(team, my, tasks, (String) fin.get("state"), (String) approval.get("state"));
        m.put("turn", t[0]);
        m.put("wait_on", t[1]);
        m.put("todo", t[2]);
        return m;
    }

    static String stageCd(String team, String status) {
        if (status == null) {
            return "NONE";
        }
        if ("대기".equals(status)) {
            return "REQUESTED";
        }
        if (Teams.isWorking(status)) {
            return "WORKING";
        }
        if (Teams.SUBMITTED_STATUS.equals(status)) {
            return "SUBMITTED";
        }
        if (Teams.APPROVED_STATUS.equals(status)) {
            return Teams.DESIGNER_TEAM.equals(team) ? "SUBMITTED" : "APPROVED";   // 디자이너 2차완료 = 영업부장 결재 전
        }
        return Teams.FINAL_STATUS.equals(status) ? "APPROVED" : "UNKNOWN";
    }

    /** 제안팀 활성 담당(배정 순). 없으면 담당 칸 한 사람. 이름을 못 정하면 싣지 않는다(원문·사번 비노출). */
    private static List<Map<String, Object>> people(SysUser me, List<TaskBoardFacts.Member> ms, TaskBoardFacts.DeptTask t, Directory dir) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (ms != null && !ms.isEmpty()) {
            for (TaskBoardFacts.Member x : ms) {
                String n = dir.name(x.getEmpNo());
                if (n != null) {
                    out.add(person(n, x.getEmpNo().equals(me.getEmpNo())));
                }
            }
            return out;
        }
        String raw = t == null ? null : trim(t.getAssignee());
        String n = dir.display(raw);
        if (n != null) {
            out.add(person(n, dir.isMeRaw(me, raw)));
        }
        return out;
    }

    private static Map<String, Object> person(String name, boolean me) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("name", name);
        p.put("me", me);
        return p;
    }

    /** 영업·전산 '내 결재'. 대기 결재자 이름은 정해질 때만(한 명) — 아니면 역할만. */
    private Map<String, Object> teamApproval(String team, TaskBoardFacts.DeptTask t, Directory dir, String bid, Map<String, String> caseDepts) {
        String st = t.getStatus();
        String code = t.getLastDecisionCd();
        if (Teams.SUBMITTED_STATUS.equals(st)) {
            String role = TaskCommandService.isLeadOwned(dir.all, team, t.getAssignee()) ? Teams.FINAL_APPROVER : Teams.leadOf(team);
            return approval(K_APPROVAL, "PENDING", expectedLead(role, bid, caseDepts, dir), role, null);
        }
        if (Teams.APPROVED_STATUS.equals(st)) {
            boolean rec = TaskCommandService.D_APPROVED.equals(code);
            return approval(K_APPROVAL, "APPROVED", rec ? dir.name(t.getLastDecidedBy()) : dir.display(t.getApprover()), null,
                    rec ? t.getLastDecidedAt() : null);
        }
        if (Teams.isWorking(st) && (TaskCommandService.D_REJECTED.equals(code) || TaskCommandService.D_REOPENED.equals(code))) {
            return approval(K_APPROVAL, code, dir.name(t.getLastDecidedBy()), null, t.getLastDecidedAt());
        }
        return approval(K_APPROVAL, "NONE", null, null, null);
    }

    /** 디자이너 '확인 요청' — 회차(051)가 정본, 부장 돌려보내기는 098. */
    private static Map<String, Object> designCheck(TaskBoardFacts.DeptTask t, TaskBoardFacts.Round r, List<String> leads, Directory dir) {
        String st = t.getStatus();
        String close = r == null ? null : r.getCloseCd();
        String leadRole = Teams.leadOf(Teams.DESIGNER_TEAM);
        if (Teams.SUBMITTED_STATUS.equals(st)) {
            return approval(K_DESIGN, "PENDING", dir.uniqueWithRole(leads, leadRole), leadRole, r == null ? null : r.getOpenedAt());
        }
        if (Teams.APPROVED_STATUS.equals(st) || Teams.FINAL_STATUS.equals(st)) {
            boolean fwd = DesignReviewService.CLOSE_FORWARD.equals(close);
            return approval(K_DESIGN, "APPROVED", fwd ? dir.name(r.getClosedBy()) : dir.display(t.getApprover()), null,
                    fwd ? r.getClosedAt() : null);
        }
        if (Teams.isWorking(st)) {
            if (DesignReviewService.CLOSE_LEAD_RETURN.equals(close)) {
                return approval(K_DESIGN, "REJECTED", dir.name(r.getClosedBy()), null, r.getClosedAt());
            }
            if (DesignReviewService.CLOSE_FORWARD.equals(close)) {   // 부장 돌려보내기(2차완료→작성중) — 회차는 FORWARD 로 닫힌 채
                boolean rec = TaskCommandService.D_REJECTED.equals(t.getLastDecisionCd());
                return approval(K_DESIGN, "REJECTED", rec ? dir.name(t.getLastDecidedBy()) : dir.display(t.getFinalApprover()),
                        rec ? null : Teams.FINAL_APPROVER, rec ? t.getLastDecidedAt() : null);
            }
        }
        return approval(K_DESIGN, "NONE", null, null, null);   // REVISE(디자이너가 스스로 회수)·회차 없음
    }

    private static Map<String, Object> finalSubmit(TaskBoardFacts.FinalFact x, Directory dir) {
        if (x != null) {
            String ev = x.getEventCd();
            if (PrepSubmitService.EV_SUBMIT.equals(ev) && "PENDING".equals(x.getReqStatus())) {
                return approval(K_FINAL, "PENDING", dir.name(x.getPendingApprover()), null, x.getLoggedAt());
            }
            if (PrepSubmitService.EV_APPROVE.equals(ev)) {
                return approval(K_FINAL, "APPROVED", dir.name(x.getActorEmpNo()), null, x.getLoggedAt());
            }
            if (PrepSubmitService.EV_REJECT.equals(ev)) {
                return approval(K_FINAL, "REJECTED", dir.name(x.getActorEmpNo()), null, x.getLoggedAt());
            }
        }
        return approval(K_FINAL, "NONE", null, null, null);   // 올리기 전·회수·자동 취소·확정 취소 승인 뒤
    }

    private static Map<String, Object> approval(String kind, String state, String byName, String byRole, String at) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("kind", kind);
        a.put("state", state);
        a.put("by_name", byName);
        a.put("by_role", byRole);
        a.put("at", at);
        return a;
    }

    /** 결재할 사람 예상 — 그 역할 활성 사용자가 한 명일 때만(영업팀장은 조직 켜짐이면 건 부서 팀장 중 한 명). 결재 권한 판정이 아니다. */
    private static String expectedLead(String role, String bid, Map<String, String> caseDepts, Directory dir) {
        String dept = caseDepts.get(bid);
        boolean byDept = !caseDepts.isEmpty() && Teams.leadOf(ProposalTeamTaskSync.SALES_TEAM).equals(role);
        if (byDept && dept == null) {
            return null;
        }
        String found = null;
        for (SysUser u : dir.all) {
            if (!"ACTIVE".equals(u.getStatus()) || !role.equals(trim(u.getRole()))
                    || (byDept && !dept.equals(u.getOrgDeptCd()))) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = trim(u.getName());
        }
        return found;
    }

    /** {turn, wait_on, todo} — 그 행 파트 기준 초안(기획 확정 전). '내 차례' 표시는 화면이 is_mine 과 함께 판단한다. */
    static String[] turn(String team, TaskBoardFacts.DeptTask my, Map<String, TaskBoardFacts.DeptTask> tasks, String fin, String mine) {
        String st = my.getStatus();
        if (Teams.isWorking(st)) {
            if (Teams.DESIGNER_TEAM.equals(team)) {
                TaskBoardFacts.DeptTask s = tasks.get(ProposalTeamTaskSync.SALES_TEAM);
                if (s == null || !Teams.APPROVED_STATUS.equals(s.getStatus())) {
                    return new String[]{"WAITING", "SALES_APPROVAL", null};   // TaskCommandService.requireTeamsDone 과 같은 선
                }
            }
            boolean fix = "REJECTED".equals(mine) || "REOPENED".equals(mine);
            return new String[]{"MINE", null, fix ? "FIX" : "WRITE"};
        }
        if (Teams.SUBMITTED_STATUS.equals(st)) {
            return new String[]{"WAITING", "MY_APPROVAL", null};
        }
        if (Teams.DESIGNER_TEAM.equals(team) && Teams.APPROVED_STATUS.equals(st)) {
            return new String[]{"WAITING", "FINAL_APPROVAL", null};
        }
        if ("APPROVED".equals(fin)) {
            return new String[]{"DONE", null, null};
        }
        if ("PENDING".equals(fin)) {
            return new String[]{"WAITING", "FINAL_SUBMIT", null};
        }
        if (ProposalTeamTaskSync.SALES_TEAM.equals(team)) {
            TaskBoardFacts.DeptTask d = tasks.get(Teams.DESIGNER_TEAM);
            return d != null && Teams.FINAL_STATUS.equals(d.getStatus())
                    ? new String[]{"MINE", null, "SUBMIT_FINAL"} : new String[]{"WAITING", "DESIGN", null};
        }
        return new String[]{"WAITING", "FINAL_SUBMIT", null};
    }

    // ── 사람 이름표 ────────────────────────────────────────────────────

    static final class Directory {
        final List<SysUser> all;
        private final Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        private final Map<String, Integer> activeNames = new HashMap<String, Integer>();

        Directory(List<SysUser> all) {
            this.all = all == null ? Collections.<SysUser>emptyList() : all;
            for (SysUser u : this.all) {
                if (u.getEmpNo() != null) {
                    byEmp.put(u.getEmpNo().trim(), u);
                }
                String n = trim(u.getName());
                if (n != null && "ACTIVE".equals(u.getStatus())) {
                    Integer c = activeNames.get(n);
                    activeNames.put(n, c == null ? 1 : c + 1);
                }
            }
        }

        String name(String emp) {
            SysUser u = emp == null ? null : byEmp.get(emp.trim());
            return u == null ? null : trim(u.getName());
        }

        /** 담당·결재 칸 원문(이름 또는 사번) → 이름. 사번이면 그 이름, 활성 중 하나뿐인 이름이면 그대로, 아니면 null(원문 비노출). */
        String display(String raw) {
            String a = trim(raw);
            if (a == null) {
                return null;
            }
            String n = name(a);
            if (n != null) {
                return n;
            }
            Integer c = activeNames.get(a);
            return c != null && c == 1 ? a : null;
        }

        List<String> keysOf(SysUser me) {
            List<String> k = new ArrayList<String>();
            k.add(me.getEmpNo());
            String n = trim(me.getName());
            Integer c = n == null ? null : activeNames.get(n);
            if (c != null && c == 1) {
                k.add(n);
            }
            return k;
        }

        boolean isMeRaw(SysUser me, String raw) {
            return raw != null && keysOf(me).contains(raw);
        }

        String uniqueWithRole(List<String> emps, String role) {
            String found = null;
            if (emps != null) {
                for (String e : emps) {
                    SysUser u = byEmp.get(e);
                    if (u != null && "ACTIVE".equals(u.getStatus()) && role.equals(trim(u.getRole()))) {
                        if (found != null) {
                            return null;
                        }
                        found = trim(u.getName());
                    }
                }
            }
            return found;
        }
    }

    private static String trim(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
