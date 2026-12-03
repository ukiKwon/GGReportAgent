package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ItAssignIn;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.MenuPerms;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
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

    public ItAssignService(ItAssignMapper mapper, SysUserMapper users, BidAssignmentService assignments, PrepMapper prepMapper,
                           OrgScope org, PrepAudit audit, NotificationCommandService notes) {
        this.mapper = mapper;
        this.users = users;
        this.assignments = assignments;
        this.prepMapper = prepMapper;
        this.org = org;
        this.audit = audit;
        this.notes = notes;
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
     * POST — 담당 영업이 IT 직원 한 명을 붙인다. 순서: 영업 역할 403 → 건 없음·관심 건 404 → 비담당 403 → 사전준비 행 잠금·상태 409 STATE_CHANGED →
     * 입력 400(형식·NOT_IT_MEMBER) → 이미 배정 409 IT_ASSIGNED_ALREADY → 상한 400 TOO_MANY_IT_ASSIGNEES. 쓰기·로그·감사·쪽지는 한 트랜잭션.
     */
    @Transactional
    public Map<String, Object> assign(SysUser me, String bid, ItAssignIn in, Actor actor, BoardUiIds.Ui ui) {
        requireSalesRole(me);
        BidPrep head = headOf(bid);
        if (head == null) {
            throw ApiException.notFound("bid case not found");
        }
        requireSalesAssignee(me, bid);
        String state = prepMapper.selectStateForUpdate(bid);   // 첫 쓰기 전 잠금 — 중단·종료와 동시 배정을 직렬화
        if (state == null || !PrepBoardService.CHECK_STATES.contains(state)) {
            throw coded(409, "STATE_CHANGED", "이 건은 지금 IT 담당자를 붙일 수 있는 상태가 아닙니다.");
        }
        OrgScope.Mode mode = org.mode();
        if (mode == OrgScope.Mode.BROKEN) {
            throw coded(409, "ORG_BROKEN", "조직 설정이 올바르지 않아 지금은 IT 담당자를 붙일 수 없습니다. 시스템 관리자에게 알려 주세요.");
        }
        boolean on = mode != OrgScope.Mode.OFF;
        String emp = in == null || in.getEmpNo() == null ? null : in.getEmpNo().trim();
        if (!MenuPerms.isEmpNo(emp)) {
            throw new ApiException(400, "사번(숫자 7자리) 형식이 아닙니다.");
        }
        SysUser target = users.selectByEmpNo(emp);
        if (target == null || !isAssignable(target, on)) {
            throw coded(400, "NOT_IT_MEMBER", "IT 담당자는 사용 중인 IT 소속 직원만 지정할 수 있습니다.");
        }
        List<String> have = mapper.selectActiveEmps(bid);
        if (have.contains(emp)) {
            throw coded(409, "IT_ASSIGNED_ALREADY", "이미 이 건에 배정된 IT 담당자입니다.");
        }
        if (have.size() >= MAX_IT_ASSIGNEES) {
            throw coded(400, "TOO_MANY_IT_ASSIGNEES", "IT 담당자는 한 건에 " + MAX_IT_ASSIGNEES + "명까지 지정할 수 있습니다.");
        }
        String now = Times.nowIso();
        String by = actorEmp(actor, me.getEmpNo());
        if (mapper.reactivate(bid, emp, by, now) == 0) {
            try {
                mapper.insertAssign(bid, emp, by, now);
            } catch (DuplicateKeyException e) {   // 동시 배정 — 한쪽만 성공
                throw coded(409, "IT_ASSIGNED_ALREADY", "이미 이 건에 배정된 IT 담당자입니다.");
            }
        }
        log(bid, ACT_ASSIGN, emp, actor, by, ui, CAUSE_MANUAL, now);
        audit.record(bid, ACT_ASSIGN, "OK", state, null, actor, ui);
        Set<String> to = new LinkedHashSet<String>();
        to.add(emp);
        to.addAll(leadsOf(target, on));
        to.remove(me.getEmpNo());
        String inst = head.getInstitutionName() == null ? "" : head.getInstitutionName();
        String body = "[IT 배정] " + me.getName() + "님이 '" + inst + "' 건의 제안서 작성 담당 IT로 " + target.getName()
                + "님을 지정했습니다. [시작 화면 › 결재·확인 대기 › 제안서 작성 배정]에서 확인하세요.";
        for (String r : to) {
            notes.create(r, PrepService.KIND_START_NOTICE, body, null, null, null, null, me.getName());
        }
        Map<String, Object> out = assigneeMap(bid);
        out.put("notified_count", to.size());
        return out;
    }

    /** DELETE — 담당 영업이 IT 직원 한 명을 뗀다. 활성 행이 없으면 404. 해제하면 그 사람의 다음 요청부터 열람이 닫힌다. */
    @Transactional
    public Map<String, Object> release(SysUser me, String bid, String empNo, Actor actor, BoardUiIds.Ui ui) {
        requireSalesRole(me);
        BidPrep head = headOf(bid);
        if (head == null) {
            throw ApiException.notFound("bid case not found");
        }
        requireSalesAssignee(me, bid);
        if (!MenuPerms.isEmpNo(empNo)) {
            throw ApiException.notFound("assignment not found");
        }
        String now = Times.nowIso();
        String by = actorEmp(actor, me.getEmpNo());
        if (mapper.release(bid, empNo, by, now) != 1) {
            throw ApiException.notFound("assignment not found");
        }
        log(bid, ACT_RELEASE, empNo, actor, by, ui, CAUSE_MANUAL, now);
        audit.record(bid, ACT_RELEASE, "OK", head.getStateCd(), CAUSE_MANUAL, actor, ui);
        // 해제된 IT 직원 본인에게만 쪽지(팀장 제외). 자동 해제 경로(releaseAllFor)는 보내지 않는다. 같은 트랜잭션.
        SysUser released = users.selectByEmpNo(empNo);
        if (released != null && !empNo.equals(me.getEmpNo())) {
            String inst = head.getInstitutionName() == null ? "" : head.getInstitutionName();
            String body = "[" + inst + "] 건의 IT 담당 지정이 해제되었습니다. 이 건의 제안서 작성 진행은 더 이상 보이지 않습니다.";
            notes.create(empNo, PrepService.KIND_START_NOTICE, body, null, null, null, null, me.getName());
        }
        return assigneeMap(bid);
    }

    // ── 자동 해제(잠금·퇴직·역할 변경·소속 변경, S5) ───────────────────

    /**
     * 그 사람의 활성 IT 배정을 모두 푼다. 부르는 쪽 트랜잭션에 참여한다(계정 변경이 되돌아가면 해제도 되돌아간다).
     * 배정마다 BID_IT_ASSIGN_LOG(IT_RELEASE, CAUSE_CD) + 사전준비 감사(IT_RELEASE, TASK_CD=원인). 풀 배정이 없으면 아무것도 하지 않는다.
     */
    @Transactional
    public int releaseAllFor(String empNo, String cause, Actor actor, BoardUiIds.Ui ui) {
        if (!MenuPerms.isEmpNo(empNo)) {
            return 0;
        }
        String now = Times.nowIso();
        String by = actorEmp(actor, empNo);
        int n = 0;
        for (String bid : mapper.selectActiveCasesOf(empNo)) {
            if (mapper.release(bid, empNo, by, now) != 1) {
                continue;
            }
            log(bid, ACT_RELEASE, empNo, actor, by, ui, cause, now);
            BidPrep p = prepMapper.selectPrep(bid);
            audit.record(bid, ACT_RELEASE, "OK", p == null ? NONE : p.getStateCd(), cause, actor, ui);
            n++;
        }
        return n;
    }

    /** 역할이 바뀐 사용자 — IT 역할에서 IT 가 아닌 역할로 가면 풀고, 그대로 IT 이면 아무것도 하지 않는다. */
    @Transactional
    public void onRoleChange(String empNo, String oldRole, String newRole, Actor actor, BoardUiIds.Ui ui) {
        if (isItRoleName(oldRole) && !isItRoleName(newRole)) {
            releaseAllFor(empNo, CAUSE_ROLE, actor, ui);
        }
    }

    /** 소속이 바뀐 사용자 — IT 역할이 IT 가 아닌 단위로(또는 소속 없음으로) 옮기면 푼다. */
    @Transactional
    public void onOrgChange(SysUser before, boolean newUnitIsIt, Actor actor, BoardUiIds.Ui ui) {
        if (before != null && OrgScope.isItRole(before) && !newUnitIsIt) {
            releaseAllFor(before.getEmpNo(), CAUSE_ORG, actor, ui);
        }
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
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        for (String[] s : STEPS) {
            Map<String, Object> st = new LinkedHashMap<String, Object>();
            st.put("step_cd", s[0]);
            st.put("label", stepLabel(s[0]));
            List<Map<String, Object>> cells = new ArrayList<Map<String, Object>>();
            for (int i = 1; i < s.length; i++) {
                cells.add(cell(s[i], ck.get(s[i]), p, designFinal));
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
    private static Map<String, Object> cell(String colCd, PrepBoardCheck c, BidPrep p, boolean designFinal) {
        String mark;
        String date = null;
        if ("PROPOSAL".equals(colCd)) {
            mark = designFinal ? DONE : PrepService.WRITING.equals(p.getStateCd()) ? IN_PROGRESS : NONE;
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

    private static boolean isItRoleName(String role) {
        String r = role == null ? "" : role.trim();
        return OrgScope.IT_MEMBER_ROLE.equals(r) || OrgScope.IT_LEAD_ROLE.equals(r);
    }

    /** 배정된 IT 직원의 팀 IT 팀장 — 켜짐: 같은 소속 단위의 활성 전산팀장, 꺼짐: 수동 결재선의 첫 전산팀장. */
    private Set<String> leadsOf(SysUser a, boolean on) {
        Set<String> out = new LinkedHashSet<String>();
        List<SysUser> all = users.selectAll();
        if (on) {
            for (SysUser u : all) {
                if (ApproverRules.active(u) && OrgScope.IT_LEAD_ROLE.equals(roleOf(u)) && a.getOrgUnitCd() != null
                        && a.getOrgUnitCd().equals(u.getOrgUnitCd())) {
                    out.add(u.getEmpNo());
                }
            }
        } else if (a.getApproverManual() == 1) {
            Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
            for (SysUser u : all) {
                byEmp.put(u.getEmpNo(), u);
            }
            SysUser l = ApproverRules.firstInChain(a, byEmp, OrgScope.IT_LEAD_ROLE);
            if (l != null && ApproverRules.active(l)) {
                out.add(l.getEmpNo());
            }
        }
        return out;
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

    private void log(String bid, String action, String target, Actor actor, String by, BoardUiIds.Ui ui, String cause, String now) {
        mapper.insertLog(bid, action, target, by, actor != null && actor.isVerified() ? 1 : 0,
                ui.getScreen(), ui.getButton(), ui.isValid() ? 1 : 0, cause, now);
    }

    /** 행위자 사번 — 시스템 경로(사번 없음)는 fallback(대상 본인)으로 채워 NOT NULL 칸을 지킨다. */
    private static String actorEmp(Actor actor, String fallback) {
        return actor != null && actor.isKnown() ? actor.getEmpNo() : fallback;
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
