package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.CaseHistoryMapper;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * NEXT 200(사용자 12-15) — 전산(전산팀·전산팀장)의 제안 준비 현황 '짧은 표'. 영업 표(PrepBoardService.list)와 응답을 나누지 않고 공유하지도 않는다:
 * 줄·칸은 이 클래스가 허용 목록으로 하나씩 put 한다 — 영업 표에 새 키가 생겨도 여기에는 나오지 않는다(fail-closed, 키 집합은 시험이 고정).
 * 범위: 전산팀 = 본인의 활성 IT 배정 건. 전산팀장 = ProposalAccess.historyTeam(켜짐: 같은 단위 전산 사람, IT 부장은 직속 하위 팀까지 / 꺼짐: 본인만)의 활성 IT 배정 건.
 * 깨짐(BROKEN)·소속 기능 불일치 = 빈 표. '지정' = BID_IT_ASSIGNMENT ACTIVE_YN=1(결재 승인·결재 생략 반영 뒤에만 생긴다 — 대기 요청은 PROPOSAL_REQ 에만).
 * 끝난 건(include_ended): 그 사람들이 IT 로 배정됐던(해제 포함) 목표 건 중 끝난 종류(assignments.endedGoal) ∧ 3팀 작업(TASKS) 있음
 * — 12-14 b안(ProposalAccess.historyAssignee · 이력 목록)과 같은 선(security F1). 진행 중인데 배정이 풀린 건은 싣지 않는다.
 * 후보는 진행 중 건을 먼저 모은 뒤 끝난 건으로 채워 자른다(진행 중 건이 끝난 건에 밀리지 않는다 — security ③).
 * 싣는 값: 기관·입찰 대상·공고명·단계(상태)·제안서 작성기한(내부 마감 PROPOSAL)·공고 마감(SubmitDue)·2구간 칸 값·날짜.
 * 전산팀장 응답의 진행 중 줄에만 it_assignee_names(그 건 활성 IT 배정 중 범위 집합에 든 사람의 이름 — 사번 없음, 이름은 OrgScope.Ctx 에서). 그 밖은 키만 있고 null.
 * 싣지 않는 값: 1·3구간 칸·날짜, 사번(영업·전산 모두), 영업 담당 이름, 현 금고 은행, 결과(case_status·result_cd), 칸 개정 번호.
 * can_view = ProposalAccess.accessOf(me,p,false) != null 과 같은 판정 — 목록이 상세 열람을 넓히지 않는다.
 * 쓰기 관문(PrepBoardService.canList — save·PrepWriteGate·PrepPlanService)은 일부러 건드리지 않는다.
 * ⚠️ 사번은 X-Emp-No 자기신고 — 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Service
public class PrepBoardItView {

    public static final String VIEW_IT = "IT";
    static final String TAG_MINE = "SCOPE_IT_MINE", TAG_TEAM = "SCOPE_IT_TEAM";   // 감사 요약 줄 TASK_CD(20자 안)
    /** 후보 건 상한 — 넘으면 진행 중 먼저, 그다음 끝난 건을 건 번호순으로 채워 자르고 truncated=true(넓히지 않는다). */
    static final int CASE_MAX = 500;
    private static final String NONE = "NONE";
    private static final String DENY = "이 기능을 쓸 권한이 없습니다.";
    /** 2구간(제안서 작성) 칸 — SHOWN 중 secOf == PROPOSAL. ProposalWorkspaceService.block 과 같은 허용 목록·같은 값 규칙(시험 IT9 가 대조). */
    static final List<PrepBoardColumns.Col> SEC2_COLS;
    static final List<String> SEC2_CDS;

    static {
        List<PrepBoardColumns.Col> cols = new ArrayList<PrepBoardColumns.Col>();
        List<String> cds = new ArrayList<String>();
        for (PrepBoardColumns.Col c : PrepBoardColumns.SHOWN) {
            if (ProposalAccess.secOf(c.cd) == ProposalAccess.Sec.PROPOSAL) {
                cols.add(c);
                cds.add(c.cd);
            }
        }
        SEC2_COLS = Collections.unmodifiableList(cols);
        SEC2_CDS = Collections.unmodifiableList(cds);
    }

    private final ItAssignMapper items;
    private final CaseHistoryMapper history;
    private final ProposalAccess access;
    private final OrgScope org;
    private final BidAssignmentService assignments;
    private final ExtCheckMapper extChecks;
    private final PrepPlanMapper plans;
    @Value("${ggreport.prep-board.due-soon-days:3}")
    private int dueSoonDays = 3;

    public PrepBoardItView(ItAssignMapper items, CaseHistoryMapper history, ProposalAccess access, OrgScope org,
                           BidAssignmentService assignments, ExtCheckMapper extChecks, PrepPlanMapper plans) {
        this.items = items;
        this.history = history;
        this.access = access;
        this.org = org;
        this.assignments = assignments;
        this.extChecks = extChecks;
        this.plans = plans;
    }

    /** 목록 관문(읽기 전용) — 활성 전산팀·전산팀장. 쓰기 관문(canList)과 일부러 따로 둔다. DB 없음. */
    public static boolean canListIt(SysUser u) {
        return u != null && OrgScope.isItRole(u) && ApproverRules.active(u);
    }

    public static String auditTag(String scope) {
        if (PrepBoardService.SCOPE_MINE.equals(scope)) { return TAG_MINE; }
        if (PrepBoardService.SCOPE_TEAM.equals(scope)) { return TAG_TEAM; }
        return null;
    }

    private static boolean isLead(SysUser u) {
        return u.getRole() != null && OrgScope.IT_LEAD_ROLE.equals(u.getRole().trim());
    }

    /** 범위 사번 — 빈 집합이면 아무 건도 없다. 전산팀 = {나}(소속 기능 불일치면 빈), 전산팀장 = historyTeam. BROKEN = 빈. */
    static Set<String> people(SysUser me, OrgScope.Ctx c) {
        if (me == null || me.getEmpNo() == null || c == null || c.mode == OrgScope.Mode.BROKEN) {
            return Collections.emptySet();
        }
        if (isLead(me)) {
            return ProposalAccess.historyTeam(me, ProposalAccess.KIND_IT, c);
        }
        return ProposalAccess.proposalMember(me, c.mode != OrgScope.Mode.OFF)
                ? Collections.singleton(me.getEmpNo()) : Collections.<String>emptySet();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me, boolean includeEnded, String scopeRaw) {
        if (!canListIt(me)) {
            throw new ApiException(403, DENY);
        }
        if (scopeRaw != null && !PrepBoardService.SCOPES.contains(scopeRaw)) {   // 형식만 본다(영업과 같은 400) — 값은 무시하고 역할로 고정
            throw coded(400, "BAD_SCOPE", "조회 범위는 내 작업·팀 작업·부서 작업 중 하나여야 합니다.");
        }
        boolean lead = isLead(me);
        String scope = lead ? PrepBoardService.SCOPE_TEAM : PrepBoardService.SCOPE_MINE;
        OrgScope.Ctx ctx = org.ctx();
        Set<String> peopleSet = people(me, ctx);
        List<String> people = new ArrayList<String>(peopleSet);
        Set<String> active = new HashSet<String>();
        List<String> activeIds = new ArrayList<String>();
        Set<String> endedOnly = new TreeSet<String>();
        Set<String> mineActive = new HashSet<String>();
        Set<String> mineEver = new HashSet<String>();
        if (!people.isEmpty()) {
            activeIds.addAll(items.selectActiveGoalCasesOfEmps(ProposalAccess.KIND_IT, people));   // 번호순
            active.addAll(activeIds);
            mineActive.addAll(items.selectActiveCasesOf(me.getEmpNo()));
            if (includeEnded) {
                endedOnly.addAll(history.selectEverProposalCasesOf(people, ProposalAccess.KIND_IT));
                endedOnly.removeAll(active);
                mineEver.addAll(history.selectEverProposalCasesOf(Collections.singletonList(me.getEmpNo()), ProposalAccess.KIND_IT));
            }
        }
        boolean truncated = activeIds.size() + endedOnly.size() > CASE_MAX;
        List<String> ids = new ArrayList<String>(activeIds.size() > CASE_MAX ? activeIds.subList(0, CASE_MAX) : activeIds);   // 진행 중 먼저
        for (String e : endedOnly) {
            if (ids.size() >= CASE_MAX) { break; }
            ids.add(e);
        }
        String today = Times.todayKst();
        int soon = Math.max(0, Math.min(30, dueSoonDays));
        Map<String, String> notice = null;
        Map<String, String> manual = null;
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (String bid : ids) {
            BidPrep p = items.selectCaseHead(bid);   // 목표(GOAL) 건만 — 관심 건은 null
            if (p == null) { continue; }
            boolean ended = assignments.endedGoal(p);
            if (ended ? !includeEnded
                    : !(active.contains(bid) && PrepBoardService.CHECK_STATES.contains(p.getStateCd()))) {
                continue;   // 진행 중 = 지금 배정 ∧ 진행 상태만(모르는 상태·시작 전은 싣지 않는다)
            }
            if (ended && history.countProposalTasks(bid, CaseHistoryService.workTeams()) < 1) {
                continue;   // b안(historyAssignee·이력 목록)과 같은 선 — 3팀 작업이 없던 끝난 건은 싣지 않는다(security F1)
            }
            if (notice == null) {
                notice = noticeDeadlines();
                manual = SubmitDue.manualByCase(plans);
            }
            boolean canView = access.proposalAssignee(me, p) || (ended && access.historyAssignee(me, p));
            List<String> names = lead && !ended ? itNames(bid, peopleSet, ctx) : null;
            rows.add(row(p, ended, canView, ended ? mineEver.contains(bid) : mineActive.contains(bid), names, notice, manual, today, soon));
        }
        Collections.sort(rows, ROW_ORDER);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("view", VIEW_IT);
        out.put("scope", scope);
        out.put("scope_default", scope);
        // 전산팀장이 팀을 실제로 풀어 냈을 때만 true(F4) — 꺼짐·깨짐·단위 조건 밖·인원 상한 초과는 본인만이라 false. 전산팀원은 팀 개념이 없다 = true
        out.put("team_resolved", !lead || ProposalAccess.historyTeamResolved(me, ProposalAccess.KIND_IT, ctx));
        out.put("today", today);
        out.put("proposal_cols", colsOut());
        out.put("truncated", truncated);
        out.put("rows", rows);
        return out;
    }

    /** Q-b — 그 건 활성 IT 배정 중 범위 집합에 든 사람의 이름만(사번 없음). 질의는 사번만 읽고 이름은 Ctx 사용자 목록에서 찾는다. */
    private List<String> itNames(String bid, Set<String> peopleSet, OrgScope.Ctx ctx) {
        List<String> names = new ArrayList<String>();
        for (String emp : items.selectActiveEmps(bid)) {
            if (!peopleSet.contains(emp)) { continue; }
            SysUser u = ctx.byEmp.get(emp);
            if (u != null && u.getName() != null && !u.getName().trim().isEmpty()) { names.add(u.getName().trim()); }
        }
        return names;
    }

    private Map<String, Object> row(BidPrep p, boolean ended, boolean canView, boolean mine, List<String> itNames,
                                    Map<String, String> notice, Map<String, String> manual, String today, int soon) {
        String bid = p.getBidCaseId();
        PrepPlanDate dp = null;
        for (PrepPlanDate d : items.selectPlansOfSteps(bid, Collections.singletonList("PROPOSAL"))) {
            if ("PROPOSAL".equals(d.getStepCd())) { dp = d; }
        }
        String due = dp == null ? null : CalendarService.day(dp.getPlanDate());
        boolean designFinal = ProposalFinals.confirmed(items, bid);
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        for (PrepBoardCheck c : items.selectChecksOfCols(bid, SEC2_CDS)) {   // 행위자·이름 열을 읽지 않는 질의
            if (ProposalAccess.secOf(c.getColCd()) == ProposalAccess.Sec.PROPOSAL) { ck.put(c.getColCd(), c); }
        }
        Map<String, Object> cells = new LinkedHashMap<String, Object>();
        for (PrepBoardColumns.Col c : SEC2_COLS) {
            String mark;
            String date = null;
            if ("PROPOSAL".equals(c.cd)) {
                mark = designFinal ? "DONE" : PrepService.writeOpen(p.getStateCd()) ? "IN_PROGRESS" : NONE;
            } else {
                PrepBoardCheck r = ck.get(c.cd);
                mark = r == null || r.getMarkCd() == null ? NONE : r.getMarkCd();
                date = r == null || NONE.equals(mark) ? null : r.getMarkDate();
            }
            Map<String, Object> cell = new LinkedHashMap<String, Object>();
            cell.put("mark_cd", mark);
            cell.put("marked_on", date);
            cells.put(c.cd, cell);
        }
        SubmitDue sd = SubmitDue.of(p.getBidSubjectCd(), p.getInstitutionId() == null ? null : notice.get(p.getInstitutionId()), manual.get(bid));
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("bid_case_id", bid);
        m.put("institution_id", p.getInstitutionId());
        m.put("institution_name", p.getInstitutionName());
        m.put("bid_subject_name", BidSubjects.label(p));
        m.put("bid_title", BidSubjects.blankToNull(p.getBidTitle()));
        m.put("state_cd", p.getStateCd());
        m.put("state_name", PrepService.boardStateName(p));
        m.put("ended", ended);
        m.put("proposal_due", due);
        m.put("proposal_due_tbd", due == null && dp != null && dp.getDateTbdYn() == 1);
        m.put("notice_due", sd == null ? null : sd.date);
        m.put("proposal_state", PrepBoardService.cellState(designFinal, !ended && PrepService.writeOpen(p.getStateCd()), due, today, soon));
        m.put("cells", cells);
        m.put("it_assignee_names", itNames);   // 전산팀장 진행 중 줄만 값, 그 밖은 늘 null(키는 항상 있다)
        m.put("is_mine", mine);
        m.put("can_view", canView);
        return m;
    }

    /** 진행 중 먼저 → 제안서 작성기한 오름차순(없으면 뒤) → 공고 마감 → 기관 이름 → 건 번호. */
    static final Comparator<Map<String, Object>> ROW_ORDER = new Comparator<Map<String, Object>>() {
        @Override
        public int compare(Map<String, Object> a, Map<String, Object> b) {
            int c = Boolean.compare(Boolean.TRUE.equals(a.get("ended")), Boolean.TRUE.equals(b.get("ended")));
            if (c != 0) { return c; }
            c = nullsLast((String) a.get("proposal_due"), (String) b.get("proposal_due"));
            if (c != 0) { return c; }
            c = nullsLast((String) a.get("notice_due"), (String) b.get("notice_due"));
            if (c != 0) { return c; }
            c = nullsLast((String) a.get("institution_name"), (String) b.get("institution_name"));
            return c != 0 ? c : ((String) a.get("bid_case_id")).compareTo((String) b.get("bid_case_id"));
        }
    };

    private static int nullsLast(String a, String b) {
        if (a == null) { return b == null ? 0 : 1; }
        if (b == null) { return -1; }
        return a.compareTo(b);
    }

    private static List<Map<String, Object>> colsOut() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        for (PrepBoardColumns.Col c : SEC2_COLS) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("col_cd", c.cd);
            m.put("label", c.label);
            m.put("group_cd", c.group);
            m.put("group_label", c.group == null ? null : PrepBoardColumns.GROUPS.get(c.group));
            l.add(m);
        }
        return l;
    }

    /** 기관 → 공고 제출 마감일 — PrepBoardService.noticeDeadline 과 같은 엄격 검사(형식 밖은 버린다). */
    private Map<String, String> noticeDeadlines() {
        Map<String, String> m = new HashMap<String, String>();
        for (ExtCheck c : extChecks.selectLatestNoticeDeadlines()) {
            String d = PrepBoardService.noticeDeadline(c);
            if (c.getInstitutionId() != null && d != null) { m.put(c.getInstitutionId(), d); }
        }
        return m;
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
