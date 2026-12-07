package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ItAssignIn;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * IT 건 배정과 읽기 전용 '제안서 작성' 보기(조직 개편 U4, 사용자 12-03 Q1·Q2, security S5).
 *
 * <p>배정: 그 건의 <b>활성 영업 담당자</b>(영업팀·영업팀장)만 IT 직원(부서·팀 무관)을 붙이고 뗀다. IT 직원 = 활성 ∧ 역할 전산팀·전산팀장
 * ∧ (켜짐이면) 소속 기능 IT. 배정하면 그 IT 직원과 그 팀의 IT 팀장에게 쪽지를 보낸다(부르는 쪽 트랜잭션에 얹힘).
 * 열람: 배정된 IT 직원 + IT 팀장(자기 팀원의 건)·IT 부장(자기 부서)·본부장(열람 부서가 IT 부서) — 근거를 감사 TASK_CD 에 남긴다.
 * 보이는 것은 제안서 작성 단계(이름으로 부름) 6개의 진행 표시·날짜뿐이다(목표일 없음, Q2).
 *
 * <p>열람은 <b>요청마다 처음부터</b> 판정한다(S5): 호출자 ACTIVE · 건 상태 ∈ CHECK_STATES · 배정 행 활성 ∧ 그 사람이 지금도 ACTIVE·IT 역할·IT 소속.
 * 자동 해제({@link #releaseAllFor}): 잠금·퇴직·역할 변경·소속 변경 때 활성 배정을 같은 트랜잭션에서 풀고 원인(CAUSE_CD)과 감사(IT_RELEASE)를 남긴다.
 * ⚠️ 사번은 X-Emp-No 자기신고다 — 이 판정은 업무 규칙이지 사칭 방지가 아니다. 꺼짐(ENFORCE 0)이면 소속 기능 확인 없이 역할만 본다.
 */
@Service
public class ItAssignService {

    public static final String ACT_ASSIGN = "IT_ASSIGN", ACT_RELEASE = "IT_RELEASE", ACT_VIEW = "IT_VIEW";
    public static final String CAUSE_MANUAL = "MANUAL", CAUSE_LOCKED = "USER_LOCKED", CAUSE_RETIRED = "USER_RETIRED",
            CAUSE_ROLE = "ROLE_CHANGE", CAUSE_ORG = "ORG_CHANGE";
    public static final int MAX_IT_ASSIGNEES = 10;

    private static final String BID_PATTERN = "[A-Za-z0-9._-]{1,64}";
    private static final String NONE = "NONE", IN_PROGRESS = "IN_PROGRESS", DONE = "DONE", NA = "NA";

    /** 제안서 작성 6단계(이름순서 고정) — 단계 코드와 그 안의 칸. 제안서제출품의는 칸이 둘이라 합계 7칸. */
    private static final String[][] STEPS = {
            {"PROPOSAL", "PROPOSAL"},
            {"PRESENT_DOC", "PRESENT_DOC"},
            {"SUBMIT_DOCS", "SUBMIT_DOCS"},
            {"SUBMIT_APPR", "SUBMIT_MONITOR", "SUBMIT_PROPERTY"},
            {"PROPOSAL_SUBMIT", "PROPOSAL_SUBMIT"},
            {"PT", "PT"}};
    private static final Map<String, String> MARK_NAMES;

    static {
        Map<String, String> n = new LinkedHashMap<String, String>();
        n.put(DONE, "완료");
        n.put(IN_PROGRESS, "진행");
        n.put(NA, "대상 아님");
        n.put(NONE, "시작 전");
        MARK_NAMES = Collections.unmodifiableMap(n);
    }

    private final ItAssignMapper mapper;
    private final SysUserMapper users;
    private final BidAssignmentService assignments;
    private final PrepMapper prepMapper;
    private final OrgScope org;
    private final PrepAudit audit;
    private final NotificationCommandService notes;
    private final PrepSubmitLedger submitLedger;
    private final ProposalAssignService proposals;   // 092 — 해제·자동 해제·연쇄는 이 서비스가 맡는다(건 선잠금·열람 요청 연쇄 포함)

    public ItAssignService(ItAssignMapper mapper, SysUserMapper users, BidAssignmentService assignments, PrepMapper prepMapper,
                           OrgScope org, PrepAudit audit, NotificationCommandService notes, ProposalAssignService proposals,
                           PrepSubmitLedger submitLedger) {
        this.submitLedger = submitLedger;   // 매퍼만 쓰는 장부 — 순환 없음
        this.mapper = mapper;
        this.users = users;
        this.assignments = assignments;
        this.prepMapper = prepMapper;
        this.org = org;
        this.audit = audit;
        this.notes = notes;
        this.proposals = proposals;
    }

    // ── 배정 조회·배정·해제(담당 영업만) ─────────────────────────────────

    /** GET — 이 건의 IT 배정 현황 + 붙일 수 있는 IT 직원 후보. 활성 영업 담당자만(그 외 403, 건이 없거나 끝난 건 404). */
    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me, String bid) {
        requireSalesRole(me);
        BidPrep p = openCase(bid);
        if (p == null) {
            throw ApiException.notFound("bid case not found");
        }
        requireSalesAssignee(me, bid);
        OrgScope.Mode mode = org.mode();
        Map<String, Object> out = assigneeMap(bid);
        out.put("can_assign", mode != OrgScope.Mode.BROKEN);
        List<String> have = mapper.selectActiveEmps(bid);
        List<Map<String, Object>> cand = new ArrayList<Map<String, Object>>();
        List<SysUser> all = new ArrayList<SysUser>(users.selectAll());
        Collections.sort(all, new Comparator<SysUser>() {
            @Override
            public int compare(SysUser a, SysUser b) {
                String x = a.getName() == null ? "" : a.getName();
                String y = b.getName() == null ? "" : b.getName();
                int c = x.compareTo(y);
                return c != 0 ? c : a.getEmpNo().compareTo(b.getEmpNo());
            }
        });
        for (SysUser u : all) {
            if (mode != OrgScope.Mode.BROKEN && isAssignable(u, mode != OrgScope.Mode.OFF) && !have.contains(u.getEmpNo())) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("emp_no", u.getEmpNo());
                m.put("name", u.getName());
                m.put("org_label", u.getOrgLabel());
                m.put("role", roleOf(u));
                cand.add(m);
            }
        }
        out.put("candidates", cand);
        return out;
    }

    /**
     * POST — <b>닫힘</b>(092, 사용자 12-07): 제안서 담당자 배정은 결재를 거친다. 영업 역할 403 이후 409 USE_ASSIGN_REQUEST 로 새 끝점
     * {@code POST /bidcases/{id}/proposal-assignees/requests} 를 안내한다(DB 문장 없음).
     */
    @Transactional
    public Map<String, Object> assign(SysUser me, String bid, ItAssignIn in, Actor actor, BoardUiIds.Ui ui) {
        requireSalesRole(me);
        throw coded(409, "USE_ASSIGN_REQUEST", "제안서 담당자는 결재 요청으로 배정합니다. 배정 요청 기능을 쓰세요.");
    }

    /**
     * DELETE — 092 부터 {@link ProposalAssignService#release} 로 위임한다(개설 팀 또는 대상의 현재 팀장, 건 선잠금, 열람 허가·요청 연쇄).
     * 관계없는 호출자·활성 행 없음은 404.
     */
    @Transactional
    public Map<String, Object> release(SysUser me, String bid, String empNo, Actor actor, BoardUiIds.Ui ui) {
        return proposals.release(me, bid, empNo, actor, ui);
    }

    // ── 자동 해제(잠금·퇴직·역할 변경·소속 변경, S5) — 092 부터 ProposalAssignService 로 위임 ──────

    /**
     * 그 사람의 활성 배정(IT·DS)을 모두 푼다 + 그 사람이 대상·요청자·결재자인 진행 중 요청을 취소한다. 부르는 쪽 트랜잭션에 참여한다(계정 변경이
     * 되돌아가면 해제도 되돌아간다). 건마다 번호 오름차순으로 건을 잠근 뒤 처리한다. 구현은 {@link ProposalAssignService#releaseAllFor}.
     */
    @Transactional
    public int releaseAllFor(String empNo, String cause, Actor actor, BoardUiIds.Ui ui) {
        return proposals.releaseAllFor(empNo, cause, actor, ui);
    }

    /** 역할이 바뀐 사용자 — 바뀐 역할이 배정 종류에 맞지 않으면 풀고 연쇄 취소한다(역할이 그대로면 아무것도 하지 않는다). */
    @Transactional
    public void onRoleChange(String empNo, String oldRole, String newRole, Actor actor, BoardUiIds.Ui ui) {
        proposals.onRoleChange(empNo, oldRole, newRole, actor, ui);
    }

    /** 소속이 바뀐 사용자 — IT 역할이 IT 가 아닌 단위로(또는 소속 없음으로) 옮기면 푼다. */
    @Transactional
    public void onOrgChange(SysUser before, boolean newUnitIsIt, Actor actor, BoardUiIds.Ui ui) {
        proposals.onOrgChange(before, newUnitIsIt, actor, ui);
    }

    // ── 읽기 전용 '제안서 작성' 보기 ─────────────────────────────────────

    /**
     * GET proposal-view. 요청마다 처음부터 판정한다 — 호출자 ACTIVE(컨트롤러) · 건 있음·목표(GOAL) 건·상태 ∈ CHECK_STATES ·
     * 활성 IT 배정이 있고 그 사람이 지금도 ACTIVE·IT 역할·(켜짐이면) IT 소속 · 열람 근거가 있을 것. 하나라도 어긋나면 404(존재 은닉).
     * 감사 IT_VIEW(TASK_CD=열람 근거)를 응답을 만들기 전에 쓴다 — 실패하면 예외(500)라 데이터가 나가지 않는다.
     * BROKEN(켜짐인데 사용 중 부서 0)은 fail-closed 로 전원 404.
     */
    @Transactional
    public Map<String, Object> proposalView(SysUser me, String bid, Actor actor, BoardUiIds.Ui ui) {
        BidPrep p = openCase(bid);
        if (p == null) {
            throw ApiException.notFound("bid case not found");
        }
        OrgScope.Mode mode = org.mode();
        if (mode == OrgScope.Mode.BROKEN) {
            throw ApiException.notFound("bid case not found");
        }
        boolean on = mode != OrgScope.Mode.OFF;
        List<SysUser> act = activeIt(bid, on);
        String basis = null;
        if (OrgScope.isItRole(me) && (!on || OrgScope.FN_IT.equals(me.getOrgFuncCd())) && containsEmp(act, me.getEmpNo())) {
            basis = OrgScope.B_IT_ASSIGNEE;
        } else {
            OrgScope.Reach r = org.reach(me);
            if (r.itBasis != null && anyIn(act, r.itPeople)) {
                basis = r.itBasis;
            }
        }
        if (basis == null) {
            throw ApiException.notFound("bid case not found");
        }
        audit.record(bid, ACT_VIEW, "OK", p.getStateCd(), basis, actor, ui);

        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        for (PrepBoardCheck c : mapper.selectChecks(bid)) {
            ck.put(c.getColCd(), c);
        }
        boolean designFinal = mapper.countDesignFinal(bid, Teams.DESIGNER_TEAM, Teams.FINAL_STATUS) > 0;
        boolean submitPending = submitLedger.pendingOf(bid) != null;
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        for (String[] s : STEPS) {
            Map<String, Object> st = new LinkedHashMap<String, Object>();
            st.put("step_cd", s[0]);
            st.put("label", stepLabel(s[0]));
            List<Map<String, Object>> cells = new ArrayList<Map<String, Object>>();
            for (int i = 1; i < s.length; i++) {
                cells.add(cell(s[i], ck.get(s[i]), p, designFinal, submitPending));
            }
            st.put("cells", cells);
            steps.add(st);
        }
        List<String> salesNames = new ArrayList<String>();
        for (String e : assignments.activeEmpNos(bid)) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null && u.getName() != null) {
                salesNames.add(u.getName());
            }
        }
        List<Map<String, Object>> its = new ArrayList<Map<String, Object>>();
        for (SysUser u : act) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("name", u.getName());
            m.put("org_label", u.getOrgLabel());
            its.add(m);
        }
        Map<String, Object> viewer = new LinkedHashMap<String, Object>();
        viewer.put("basis", basis);
        viewer.put("can_edit", false);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("institution_name", p.getInstitutionName());
        out.put("bid_subject_name", BidSubjects.label(p));
        out.put("bid_title", BidSubjects.blankToNull(p.getBidTitle()));
        out.put("state_cd", p.getStateCd());
        out.put("state_name", PrepService.boardStateName(p));
        out.put("sales_names", salesNames);
        out.put("it_assignees", its);
        out.put("steps", steps);
        out.put("viewer", viewer);
        return out;
    }

    /**
     * GET /me/it-cases — 내가 proposal-view 를 열 수 있는 건 목록(시작 화면 '제안서 작성 배정'). 열람 규칙은 {@link #proposalView}와 같고
     * 건마다 처음부터 다시 판정한다(건 GOAL·상태 ∈ CHECK_STATES·활성 배정 + 그 사람의 ACTIVE·IT 역할·IT 소속·열람 근거). BROKEN 이면 빈 목록.
     * IT·본부장 계열이 아닌 역할은 빈 목록(200). 정렬 assigned_at 내림차순(근거가 된 사람들 중 가장 최근 배정 시각). 사번·이름은 싣지 않는다.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> myCases(SysUser me) {
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        OrgScope.Mode mode = org.mode();
        if (mode != OrgScope.Mode.BROKEN) {
            boolean on = mode != OrgScope.Mode.OFF;
            boolean asItMember = OrgScope.isItRole(me) && (!on || OrgScope.FN_IT.equals(me.getOrgFuncCd()));
            OrgScope.Reach r = org.reach(me);
            for (String bid : mapper.selectActiveGoalCaseIds()) {
                BidPrep p = openCase(bid);
                if (p == null) {
                    continue;
                }
                List<SysUser> act = activeIt(bid, on);
                String basis = null;
                Set<String> who = new LinkedHashSet<String>();
                if (asItMember && containsEmp(act, me.getEmpNo())) {
                    basis = OrgScope.B_IT_ASSIGNEE;
                    who.add(me.getEmpNo());
                } else if (r.itBasis != null && r.itPeople != null && !r.itPeople.isEmpty()) {
                    for (SysUser u : act) {
                        if (r.itPeople.contains(u.getEmpNo())) {
                            who.add(u.getEmpNo());
                        }
                    }
                    if (!who.isEmpty()) {
                        basis = r.itBasis;
                    }
                }
                if (basis == null) {
                    continue;
                }
                String at = null;
                for (String e : who) {
                    String a = mapper.selectAssignedAt(bid, e);
                    if (a != null && (at == null || a.compareTo(at) > 0)) {
                        at = a;
                    }
                }
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("bid_case_id", bid);
                m.put("institution_name", p.getInstitutionName());
                m.put("state_name", PrepService.boardStateName(p));
                m.put("basis", basis);
                m.put("assigned_at", at);
                items.add(m);
            }
            Collections.sort(items, new Comparator<Map<String, Object>>() {
                @Override
                public int compare(Map<String, Object> a, Map<String, Object> b) {
                    String x = (String) a.get("assigned_at"), y = (String) b.get("assigned_at");
                    x = x == null ? "" : x;
                    y = y == null ? "" : y;
                    int c = y.compareTo(x);   // 최신 먼저
                    return c != 0 ? c : ((String) a.get("bid_case_id")).compareTo((String) b.get("bid_case_id"));
                }
            });
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", items);
        return out;
    }

    // ── 내부 ───────────────────────────────────────────────────────────

    private static String stepLabel(String stepCd) {
        String g = PrepBoardColumns.GROUPS.get(stepCd);   // 묶음 머리(제안서제출품의)
        if (g != null) {
            return g;
        }
        PrepBoardColumns.Col c = PrepBoardColumns.byCode(stepCd);
        return c == null ? stepCd : c.label;
    }

    /** 칸 하나 — 제안서(PROPOSAL)는 디자이너 작업 최종완료로 자동, 나머지는 담당 영업의 체크(없으면 시작 전). 날짜는 시작 전이면 null. */
    private static Map<String, Object> cell(String colCd, PrepBoardCheck c, BidPrep p, boolean designFinal, boolean submitPending) {
        String mark;
        String date = null;
        if ("PROPOSAL".equals(colCd)) {
            mark = designFinal ? DONE : PrepService.WRITING.equals(p.getStateCd()) ? IN_PROGRESS : NONE;
        } else if (PrepSubmitLedger.COL.equals(colCd)) {
            // 제안서 제출 칸 — PrepSubmitService.status 읽기 규칙(DONE 만 완료, 진행은 결재 중 요청이 있을 때만, 그 밖은 시작 전)
            String st = PrepSubmitService.status(PrepSubmitLedger.markOf(c), submitPending);
            mark = PrepSubmitService.S_SUBMITTED.equals(st) ? DONE : PrepSubmitService.S_PENDING.equals(st) ? IN_PROGRESS : NONE;
            date = NONE.equals(mark) || c == null ? null : c.getMarkDate();
        } else {
            mark = c == null || c.getMarkCd() == null ? NONE : c.getMarkCd();
            date = c == null || NONE.equals(mark) ? null : c.getMarkDate();
        }
        PrepBoardColumns.Col col = PrepBoardColumns.byCode(colCd);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("col_cd", colCd);
        m.put("label", col == null ? colCd : col.label);
        m.put("mark_cd", mark);
        m.put("mark_name", MARK_NAMES.containsKey(mark) ? MARK_NAMES.get(mark) : mark);
        m.put("mark_date", date);
        return m;
    }

    /** 활성 IT 배정 중 지금도 ACTIVE ∧ IT 역할 ∧ (켜짐이면) IT 소속인 사람. */
    private List<SysUser> activeIt(String bid, boolean on) {
        List<SysUser> out = new ArrayList<SysUser>();
        for (String e : mapper.selectActiveEmps(bid)) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null && isAssignable(u, on)) {
                out.add(u);
            }
        }
        return out;
    }

    /** IT 직원으로 붙일 수 있는/열람 근거가 되는 사람 — ACTIVE ∧ 전산팀·전산팀장 ∧ (켜짐이면) 소속 기능 IT. */
    private static boolean isAssignable(SysUser u, boolean on) {
        return u != null && "ACTIVE".equals(u.getStatus()) && OrgScope.isItRole(u) && (!on || OrgScope.FN_IT.equals(u.getOrgFuncCd()));
    }

    private Map<String, Object> assigneeMap(String bid) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (String e : mapper.selectActiveEmps(bid)) {
            SysUser u = users.selectByEmpNo(e);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("emp_no", e);
            m.put("name", u == null ? null : u.getName());
            m.put("org_label", u == null ? null : u.getOrgLabel());
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("assignees", rows);
        return out;
    }

    /** 건이 있고 목표(GOAL) 건이면 머리, 아니면 null(관심 건·없는 건 — 존재 은닉). 상태는 보지 않는다. */
    private BidPrep headOf(String bid) {
        if (bid == null || !bid.matches(BID_PATTERN)) {
            return null;
        }
        BidPrep p = mapper.selectCaseHead(bid);
        return p == null || !WatchGate.isGoal(p) ? null : p;
    }

    /** headOf + 상태 ∈ CHECK_STATES(끝난·시작 전 건은 null). */
    private BidPrep openCase(String bid) {
        BidPrep p = headOf(bid);
        return p == null || !PrepBoardService.CHECK_STATES.contains(p.getStateCd()) ? null : p;
    }

    private static void requireSalesRole(SysUser me) {
        String r = roleOf(me);
        if (!BidAssignmentService.MEMBER_ROLE.equals(r) && !BidAssignmentService.LEAD_ROLE.equals(r)) {
            throw new ApiException(403, "IT 담당자는 이 건의 담당 영업만 지정할 수 있습니다.");
        }
    }

    private void requireSalesAssignee(SysUser me, String bid) {
        if (!assignments.isActiveAssignee(bid, me.getEmpNo())) {
            throw new ApiException(403, "IT 담당자는 이 건의 담당 영업만 지정할 수 있습니다.");
        }
    }

    private static boolean containsEmp(List<SysUser> rows, String emp) {
        for (SysUser u : rows) {
            if (u.getEmpNo().equals(emp)) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyIn(List<SysUser> rows, Set<String> emps) {
        if (emps == null || emps.isEmpty()) {
            return false;
        }
        for (SysUser u : rows) {
            if (emps.contains(u.getEmpNo())) {
                return true;
            }
        }
        return false;
    }

    private static String roleOf(SysUser u) {
        return u.getRole() == null ? "" : u.getRole().trim();
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
