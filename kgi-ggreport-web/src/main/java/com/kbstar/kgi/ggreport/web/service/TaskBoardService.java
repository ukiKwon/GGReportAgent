package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.TaskBoardFacts;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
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
 * <p><b>읽기 전용</b>(사용자 12-11): 영업부장·임원은 파트가 없다(teamOf=null) — 행 = 건 1개, 범위는 OrgScope.reach(headLike) =
 * BidAssignmentService.reachesCase 와 같은 선. 부서장 = 건 부서 ∈ 자기 부서, 본부장 = 지정 영업 부서 건(건 전체) ∪ 활성 IT 배정자 ∈ 지정 IT 부서 사람(전산 칩만),
 * 대표·꺼짐의 영업부장 = 목표 건 전부. BROKEN·대표/본부장 아닌 임원은 빈 목록(fail-closed). 쓰기·결재 권한은 늘리지 않는다(TeamTaskGate·approvals 그대로).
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
    /** 작업함을 메뉴 없이 읽기 전용으로 여는 역할(사용자 12-11). 범위는 reach 가 정하고, 범위가 없으면 빈 목록. */
    public static final Set<String> VIEWER_ROLES = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList(Teams.FINAL_APPROVER, Teams.EXEC_ROLE)));

    private final TaskBoardMapper mapper;
    private final SysUserMapper users;
    private final OrgScope org;
    private final BidAssignmentService assignments;

    private final DemoTaskBoardScope demoScope;
    private final ExtCheckMapper extChecks;
    private final PrepPlanMapper plans;
    private final ProposalFinals finals;   // NEXT 196 — 이력 스냅샷의 목표 건 판정
    private final NoticeRoundService noticeRounds;   // 12-16 공고 상태 기록 담당 마감(제출 마감 병합)

    public TaskBoardService(TaskBoardMapper mapper, SysUserMapper users, OrgScope org, BidAssignmentService assignments,
                            ExtCheckMapper extChecks, PrepPlanMapper plans, ProposalFinals finals, NoticeRoundService noticeRounds, DemoTaskBoardScope demoScope) {
        this.demoScope = demoScope;
        this.noticeRounds = noticeRounds;
        this.finals = finals;
        this.extChecks = extChecks;
        this.plans = plans;
        this.mapper = mapper;
        this.users = users;
        this.org = org;
        this.assignments = assignments;
    }

    public Map<String, Object> board(SysUser me, String scope) {
        String team = teamOf(me);
        if (team == null) {
            return viewBoard(me, scope);
        }
        String s = SCOPE_TEAM.equals(scope) ? SCOPE_TEAM : SCOPE_MINE;
        Directory dir = new Directory(users.selectAll());
        List<TaskBoardFacts.Row> rows = mapper.selectRows(team, dir.keysOf(me), me.getEmpNo(),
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
        teamRows = demoScope.filter(me, teamRows);
        List<TaskBoardFacts.Row> pick = SCOPE_TEAM.equals(s) ? teamRows : mine;
        Facts f = load(pick);
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (TaskBoardFacts.Row r : pick) {
            items.add(item(me, team, r, f, dir, caseDepts, null));
        }
        Map<String,Object> out = finish(s, team, false, mine.size(), teamRows.size(), items);
        out.put("demo_scope", demoScope.applies(me) && SCOPE_TEAM.equals(s));
        return out;
    }

    /** 읽기 전용 행 — anchor 행·그 행 파트·건 전체가 범위인가(false = 본부장의 IT 근거만 → 전산 칩만). */
    static final class View {
        final TaskBoardFacts.Row row;
        final String team;
        final boolean whole;

        View(TaskBoardFacts.Row row, String team, boolean whole) {
            this.row = row;
            this.team = team;
            this.whole = whole;
        }
    }

    /** 읽기 전용 작업함(클래스 주석 '읽기 전용'). 내 업무는 늘 0 — 이 역할은 담당·배정이 없다. scope 미지정이면 team(범위 없음이면 mine). */
    private Map<String, Object> viewBoard(SysUser me, String scope) {
        OrgScope.Reach reach = org.reach(me);
        boolean viewer = reach.mode != OrgScope.Mode.BROKEN && reach.headLike();   // BROKEN = fail-closed
        String s = scope == null ? (viewer ? SCOPE_TEAM : SCOPE_MINE) : scope;
        List<View> rows = new ArrayList<View>();
        Map<String, String> caseDepts = Collections.emptyMap();
        if (viewer) {
            Map<String, Map<String, TaskBoardFacts.Row>> byBid = new LinkedHashMap<String, Map<String, TaskBoardFacts.Row>>();
            List<TaskBoardFacts.Row> itRows = new ArrayList<TaskBoardFacts.Row>();
            for (TaskBoardFacts.Row r : mapper.selectViewRows(DEPTS)) {
                if (r.getGoalCase() != 1) {
                    continue;   // 방어(SQL 이 이미 뺀다)
                }
                Map<String, TaskBoardFacts.Row> parts = byBid.get(r.getBidCaseId());
                if (parts == null) {
                    parts = new HashMap<String, TaskBoardFacts.Row>();
                    byBid.put(r.getBidCaseId(), parts);
                }
                if (!parts.containsKey(r.getTeam())) {
                    parts.put(r.getTeam(), r);
                    if (ProposalTeamTaskSync.IT_TEAM.equals(r.getTeam())) {
                        itRows.add(r);
                    }
                }
            }
            caseDepts = reach.on() ? org.caseDepts() : Collections.<String, String>emptyMap();
            Map<String, Set<String>> its = !reach.all() && !reach.itPeople.isEmpty() && !itRows.isEmpty()
                    ? itAssignees(itRows) : Collections.<String, Set<String>>emptyMap();
            int[] fallback = {0};
            for (Map.Entry<String, Map<String, TaskBoardFacts.Row>> e : byBid.entrySet()) {
                String bid = e.getKey();
                Map<String, TaskBoardFacts.Row> parts = e.getValue();
                if (reach.all() || inDeptReach(bid, reach, caseDepts, fallback)) {
                    for (String d : DEPTS) {   // anchor = 영업 > 전산 > 디자이너 중 있는 것
                        if (parts.containsKey(d)) {
                            rows.add(new View(parts.get(d), d, true));
                            break;
                        }
                    }
                } else if (parts.containsKey(ProposalTeamTaskSync.IT_TEAM) && anyIn(its.get(bid), reach.itPeople)) {
                    rows.add(new View(parts.get(ProposalTeamTaskSync.IT_TEAM), ProposalTeamTaskSync.IT_TEAM, false));
                }
            }
        }
        List<View> pick = SCOPE_TEAM.equals(s) ? rows : Collections.<View>emptyList();
        List<TaskBoardFacts.Row> pr = new ArrayList<TaskBoardFacts.Row>();
        for (View v : pick) {
            pr.add(v.row);
        }
        Facts f = load(pr);
        Directory dir = new Directory(users.selectAll());
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (View v : pick) {
            items.add(item(me, v.team, v.row, f, dir, caseDepts, v));
        }
        return finish(s, null, true, 0, rows.size(), items);
    }

    private static boolean anyIn(Set<String> a, Set<String> b) {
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

    private static Map<String, Object> finish(String s, String team, boolean readOnly, int mineN, int teamN, List<Map<String, Object>> items) {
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
        counts.put("mine", mineN);
        counts.put("team", teamN);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("scope", s);
        out.put("team", team);
        out.put("read_only", readOnly);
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
        return inDeptReach(bid, reach, caseDepts, fallback);
    }

    /** 건 부서 ∈ reach.deptCds(null = 제한 없음). 기록 없는 옛 건만 inReachCase(요청당 FALLBACK_MAX). 쓰기 관문 inOrgReach·reachesCase 와 같은 선. */
    private boolean inDeptReach(String bid, OrgScope.Reach reach, Map<String, String> caseDepts, int[] fallback) {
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
        final Map<String, String> notice = new HashMap<String, String>();   // 기관 → 공고 마감
        final Map<String, String> manual = new HashMap<String, String>();   // 건 → 수기 공고 마감
        final Map<String, String> record = new HashMap<String, String>();   // 기관 → 공고 상태 기록 담당 마감(12-16, 진행 중 금고 건에만 붙는다)
    }

    private Facts load(List<TaskBoardFacts.Row> rows) {
        return load(rows, true);
    }

    /** withDue=false 면 공고 마감·수기 마감(전 기관 읽기)을 건너뛴다 — 이력 상세는 마감이 필요 없다(security F11). */
    private Facts load(List<TaskBoardFacts.Row> rows, boolean withDue) {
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
        if (withDue && !bids.isEmpty()) {
            for (ExtCheck c : extChecks.selectLatestNoticeDeadlines()) {
                String d = PrepBoardService.noticeDeadline(c);
                if (c.getInstitutionId() != null && d != null) { f.notice.put(c.getInstitutionId(), d); }
            }
            f.manual.putAll(SubmitDue.manualByCase(plans));
            f.record.putAll(noticeRounds.recordEndByInstitution());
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

    private Map<String, Object> item(SysUser me, String team, TaskBoardFacts.Row r, Facts f, Directory dir,
                                     Map<String, String> caseDepts, View v) {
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
        SubmitDue sd = SubmitDue.of(r.getBidSubjectCd(), f.notice.get(r.getInstitutionId()),
                SubmitDue.recordFor(r.getPrepStateCd(), f.record.get(r.getInstitutionId())), f.manual.get(bid));
        m.put("bid_date", sd != null ? sd.date : r.getBidDate());                       // '제출 마감' 칸·정렬
        m.put("schedule_confidence", sd != null ? "확정" : r.getScheduleConfidence());   // 화면의 '?'(예상일) 표시 제거
        m.put("due_basis", sd == null ? null : sd.basis);   // NEXT 172 P3 — notice(공고)|record(공고 상태 기록 담당 마감, 12-16)|manual(담당자 수기)|null. '확정'은 그대로, 출처는 이 키로
        m.put("is_mine", r.getIsMine() == 1);
        m.put("row_team", team);
        List<Map<String, Object>> depts = new ArrayList<Map<String, Object>>();
        boolean salesOwner = r.getPrepGoal() == 1 && salesOwnerOf(tasks, members);   // NEXT 196 — 사전준비 목표 건만, 디자이너 없는 건이면 영업 작업이 확정본(옛 흐름·관심 건은 옛 판정)
        for (String d : DEPTS) {
            TaskBoardFacts.DeptTask t = tasks.get(d);
            boolean inScope = v == null || v.whole || d.equals(v.team);
            boolean minePart = v == null && d.equals(team);
            Map<String, Object> dm = new LinkedHashMap<String, Object>();
            dm.put("team", d);
            // security F2 — 쓰는 역할은 내 파트만, 읽기 전용은 범위 안 칩만 작업 ID(작업 읽기 끝점에 신원 검사가 없다 — 범위 밖 ID 는 내보내지 않는다)
            dm.put("task_id", t != null && (minePart || (v != null && inScope)) ? t.getTaskId() : null);
            dm.put("status", t == null || !inScope ? null : t.getStatus());
            dm.put("stage_cd", inScope ? stageCd(d, t == null ? null : t.getStatus(), salesOwner) : null);
            dm.put("mine_part", minePart);
            dm.put("in_scope", inScope);
            dm.put("people", inScope ? people(me, members.get(d), t, dir) : Collections.<Map<String, Object>>emptyList());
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
        Map<String, Object> fin = v != null && !v.whole ? null : finalSubmit(f.finals.get(bid), dir);   // IT 근거만이면 영업 쪽 제출 상태는 싣지 않는다
        m.put("my_approval", approval);
        m.put("final_submit", fin);
        String[] t = turn(team, my, tasks, fin == null ? null : (String) fin.get("state"), (String) approval.get("state"), salesOwner);
        m.put("turn", t[0]);
        m.put("wait_on", t[1]);
        m.put("todo", t[2]);
        return m;
    }

    /**
     * 이력 상세(CaseHistoryService)용 건 하나의 팀별 진행 — item() 을 재사용하지 않고 화이트리스트로 새로 조립한다(security R4).
     * 싣는 키: stage_cd · people(이름만, me 없음) · approval(kind·state·by_name·by_role·at). task_id·me·turn·todo·in_scope·mine_part·사유·사번 없음.
     * taskIds·statuses 는 호출자(서버 안)가 파일·점검·메모를 읽을 때만 쓰는 내부 값 — 응답에 싣지 않는다.
     * ⚠️ people 은 활성 배정(없으면 담당 칸)에서 정한다 — 배정이 풀린 중단 건은 빈 목록일 수 있다(원문·사번은 내보내지 않는다).
     * 열람 판정(requireWorkCase)은 호출자가 먼저 끝낸다.
     */
    static final class HistorySnap {
        final Map<String, Map<String, Object>> depts = new LinkedHashMap<String, Map<String, Object>>();
        final Map<String, String> taskIds = new HashMap<String, String>();
        final Map<String, String> statuses = new HashMap<String, String>();
        Map<String, Object> finalSubmit;
    }

    HistorySnap historySnapshot(String bid) {
        TaskBoardFacts.Row row = new TaskBoardFacts.Row();
        row.setBidCaseId(bid);
        Facts f = load(Collections.singletonList(row), false);
        Directory dir = new Directory(users.selectAll());
        Map<String, TaskBoardFacts.DeptTask> tasks = f.tasks.containsKey(bid) ? f.tasks.get(bid)
                : Collections.<String, TaskBoardFacts.DeptTask>emptyMap();
        Map<String, List<TaskBoardFacts.Member>> members = f.members.containsKey(bid) ? f.members.get(bid)
                : Collections.<String, List<TaskBoardFacts.Member>>emptyMap();
        HistorySnap s = new HistorySnap();
        boolean salesOwner = finals.prepGoal(bid) && salesOwnerOf(tasks, members);   // NEXT 196 — 목표 건만
        for (String d : DEPTS) {
            TaskBoardFacts.DeptTask t = tasks.get(d);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("stage_cd", stageCd(d, t == null ? null : t.getStatus(), salesOwner));
            m.put("people", names(members.get(d), t, dir));
            Map<String, Object> approval;
            if (t == null) {
                approval = approval(Teams.DESIGNER_TEAM.equals(d) ? K_DESIGN : K_APPROVAL, "NONE", null, null, null);
            } else if (Teams.DESIGNER_TEAM.equals(d)) {
                approval = designCheck(t, f.rounds.get(t.getTaskId()), f.leads.get(t.getTaskId()), dir);
            } else {
                approval = teamApproval(d, t, dir, bid, Collections.<String, String>emptyMap());
            }
            m.put("approval", approval);
            s.depts.put(d, m);
            if (t != null) {
                s.taskIds.put(d, t.getTaskId());
                s.statuses.put(d, t.getStatus());
            }
        }
        s.finalSubmit = finalSubmit(f.finals.get(bid), dir);
        return s;
    }

    /** people() 의 이름만 판 — me 를 쓰지 않는다(null me 로 NPE 나지 않게, security R8·F6). */
    private static List<Map<String, Object>> names(List<TaskBoardFacts.Member> ms, TaskBoardFacts.DeptTask t, Directory dir) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (ms != null && !ms.isEmpty()) {
            for (TaskBoardFacts.Member x : ms) {
                String n = dir.name(x.getEmpNo());
                if (n != null) {
                    out.add(nameOnly(n));
                }
            }
            return out;
        }
        String n = dir.display(t == null ? null : trim(t.getAssignee()));
        if (n != null) {
            out.add(nameOnly(n));
        }
        return out;
    }

    private static Map<String, Object> nameOnly(String name) {
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("name", name);
        return p;
    }

    /** NEXT 196 — 디자이너 없는 건(영업 작업이 확정본)인가. 3인자 표시용 판정(이력 수를 모른다). */
    private static boolean salesOwnerOf(Map<String, TaskBoardFacts.DeptTask> tasks, Map<String, List<TaskBoardFacts.Member>> members) {
        TaskBoardFacts.DeptTask st0 = tasks.get(ProposalTeamTaskSync.SALES_TEAM), dt0 = tasks.get(Teams.DESIGNER_TEAM);
        List<TaskBoardFacts.Member> ds0 = members.get(Teams.DESIGNER_TEAM);
        return ProposalFinals.OWNER_SALES.equals(ProposalFinals.owner(st0 == null ? null : st0.getStatus(),
                dt0 == null ? null : dt0.getStatus(), ds0 == null ? 0 : ds0.size()));
    }

    static String stageCd(String team, String status) {
        return stageCd(team, status, false);
    }

    /** salesFinalOwner = 디자이너 없는 건(NEXT 196) — 영업 2차완료는 부장 최종 결재 전이라 SUBMITTED. */
    static String stageCd(String team, String status, boolean salesFinalOwner) {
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
            boolean headPending = Teams.DESIGNER_TEAM.equals(team)
                    || (salesFinalOwner && ProposalTeamTaskSync.SALES_TEAM.equals(team));
            return headPending ? "SUBMITTED" : "APPROVED";   // 디자이너·영업 최종본 2차완료 = 영업부장 결재 전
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
        if (Teams.APPROVED_STATUS.equals(st) || Teams.FINAL_STATUS.equals(st)) {   // NEXT 196 — 영업 최종본 최종완료도 승인됨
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
        return turn(team, my, tasks, fin, mine, false);
    }

    static String[] turn(String team, TaskBoardFacts.DeptTask my, Map<String, TaskBoardFacts.DeptTask> tasks, String fin, String mine,
                         boolean salesOwner) {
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
        if (salesOwner && ProposalTeamTaskSync.SALES_TEAM.equals(team) && Teams.APPROVED_STATUS.equals(st)) {
            return new String[]{"WAITING", "FINAL_APPROVAL", null};   // NEXT 196 — 영업 최종본 부장 결재 대기
        }
        if ("APPROVED".equals(fin)) {
            return new String[]{"DONE", null, null};
        }
        if ("PENDING".equals(fin)) {
            return new String[]{"WAITING", "FINAL_SUBMIT", null};
        }
        if (ProposalTeamTaskSync.SALES_TEAM.equals(team)) {
            TaskBoardFacts.DeptTask d = tasks.get(Teams.DESIGNER_TEAM);
            boolean confirmed = Teams.FINAL_STATUS.equals(st) || (d != null && Teams.FINAL_STATUS.equals(d.getStatus()));   // NEXT 196 — 영업 최종본 확정도 제출 가능
            return confirmed ? new String[]{"MINE", null, "SUBMIT_FINAL"} : new String[]{"WAITING", "DESIGN", null};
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
