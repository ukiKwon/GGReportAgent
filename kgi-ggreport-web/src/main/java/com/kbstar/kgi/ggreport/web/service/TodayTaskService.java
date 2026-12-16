package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * NEXT 186 — GET /me/today-tasks(시작화면 '오늘 할 일'). 읽기만(쓰기·쪽지 훑기 없음). 역할 분기:
 *  MEMBER(영업팀) = 내가 활성 담당인 건 / LEAD(영업팀장) = /prep-board team 과 같은 범위(salesTeamEmpNos·inScope·inReach) ∧ 상세 열람 가능(boardCanSee) /
 *  DESIGNER·IT = 내 제안서 배정 건(/me/proposal-cases 판정) / 그 밖 = 빈 응답(view_cd NONE).
 * 공통: 목표(GOAL) 건만 — 관심 건은 서버에서 뺀다. 사전준비 시작 뒤·결과 전(ACTIVE) 건만. 진행 건은 목표 건마다 1줄(/prep-board 와 같은 rowKey 묶음).
 * 이름: LEAD 줄에만, 같은 팀 사람 이름만(다른 팀 공동 담당 이름은 싣지 않는다). 사번은 어디에도 싣지 않는다.
 * 팀(security S3·기획 12-14): 켜짐 모드의 조직 단위 팀에서도 '나 + 영업팀(MEMBER) 역할'만 팀원으로 센다 — 같은 단위 다른 영업팀장은 이름·칩에서 뺀다(OrgScope.team 은 그대로).
 * ⚠️ 사번은 X-Emp-No 자기신고 — 범위 판정은 업무 규칙이지 사칭 방지가 아니다.
 * ⚠️ load 에 @Transactional 을 붙이지 않는다(security S7) — 안에서 부르는 다른 bean(NoticeRoundService.currentItems 등)의 @Transactional 이 예외를 던지면
 *    바깥 읽기 트랜잭션이 rollback-only 가 돼, 우리가 잡아도 커밋 때 500 이 난다(ProposalWorkspaceService.salesCanSee·EventSchedReader.currentAll 주석과 같은 함정).
 *    바깥 트랜잭션이 없으면 각 호출이 자기 트랜잭션을 쓰므로 잡은 예외가 응답을 깨지 않는다. 읽기뿐이라 일관성 손실은 이 목록에서 허용한다.
 */
@Service
public class TodayTaskService {

    private static final Logger LOG = LoggerFactory.getLogger(TodayTaskService.class);
    public static final String ACT_LIST = "TODAY_LIST", ACT_ROW = "TODAY_ROW";
    public static final String V_MEMBER = "MEMBER", V_LEAD = "LEAD", V_DESIGNER = "DESIGNER", V_IT = "IT", V_NONE = "NONE";
    static final int ITEM_CAP = 50;
    /** 시험용으로 낮출 수 있는 줄 상한(같은 패키지 시험만, 끝나면 ITEM_CAP 으로). */
    static volatile int itemCap = ITEM_CAP;

    public static final class Result {
        public final Map<String, Object> body;
        public final List<String[]> audited;
        public final String scopeTag;
        Result(Map<String, Object> body, List<String[]> audited, String scopeTag) { this.body = body; this.audited = audited; this.scopeTag = scopeTag; }
        public int rowCount() { Object r = body.get("items"); return r instanceof List ? ((List<?>) r).size() : 0; }
    }

    private static final class Line {
        final Map<String, Object> out;
        final String bid, state;
        final List<String> emps;   // LEAD 만 — 응답에 싣지 않는다
        Line(Map<String, Object> out, String bid, String state, List<String> emps) { this.out = out; this.bid = bid; this.state = state; this.emps = emps; }
        Long days() { return (Long) out.get("days"); }
    }

    private static final Comparator<Line> LINE_ORDER = new Comparator<Line>() {
        @Override public int compare(Line a, Line b) { return TodayTasks.ORDER.compare(a.out, b.out); }
    };

    private final PrepMapper preps;
    private final PrepBoardMapper board;
    private final PrepPlanMapper plans;
    private final PrepDocMapper docMapper;
    private final ExtCheckMapper extChecks;
    private final ItAssignMapper itItems;
    private final SysUserMapper users;
    private final PrepService prep;
    private final PrepStageService stageSvc;
    private final BidAssignmentService assignments;
    private final EventSchedReader reader;
    private final NoticeDueService notices;
    private final ProposalWorkspaceService workspace;
    private final TodayPinService pins;
    private final NoticeRoundService rounds;   // 12-16 공고 상태 기록 담당 마감(제출 마감 병합)

    public TodayTaskService(PrepMapper preps, PrepBoardMapper board, PrepPlanMapper plans, PrepDocMapper docMapper, ExtCheckMapper extChecks,
                            ItAssignMapper itItems, SysUserMapper users, PrepService prep, PrepStageService stageSvc, BidAssignmentService assignments,
                            EventSchedReader reader, NoticeDueService notices, ProposalWorkspaceService workspace, TodayPinService pins,
                            NoticeRoundService rounds) {
        this.rounds = rounds;
        this.pins = pins;
        this.preps = preps; this.board = board; this.plans = plans; this.docMapper = docMapper; this.extChecks = extChecks;
        this.itItems = itItems; this.users = users; this.prep = prep; this.stageSvc = stageSvc; this.assignments = assignments;
        this.reader = reader; this.notices = notices; this.workspace = workspace;
    }

    static String viewOf(SysUser me) {
        String r = me == null || me.getRole() == null ? "" : me.getRole().trim();
        if (BidAssignmentService.MEMBER_ROLE.equals(r)) { return V_MEMBER; }
        if (BidAssignmentService.LEAD_ROLE.equals(r)) { return V_LEAD; }
        if (Teams.DESIGNER_TEAM.equals(r)) { return V_DESIGNER; }
        if (OrgScope.isItRole(me)) { return V_IT; }
        return V_NONE;   // 영업부장·대표·본부장·예산·관리자 — 빈 응답(첫 화면이 다르다, 시작화면.md 53행)
    }

    public Result load(SysUser me) {   // @Transactional 없음 — 클래스 머리말 참고(S7)
        String view = viewOf(me);
        String today = Times.todayKst();
        if (V_MEMBER.equals(view) || V_LEAD.equals(view)) { return sales(me, view, today); }
        if (V_DESIGNER.equals(view) || V_IT.equals(view)) { return work(me, view, today); }
        return finish(view, today, new ArrayList<Line>(), null, Collections.<Map<String, Object>>emptyList(), null, "VIEW_NONE", null);
    }

    /** 별을 달 수 있는 건 = 지금 내 오늘 할 일 목록에 실제로 보이는 건 — load 와 같은 판정(권한·범위·활성 건) 한 곳. 별은 항상 맨 위라 줄 상한 안에 든다(fail-closed). */
    public Set<String> visibleCaseIds(SysUser me) {
        Set<String> s = new HashSet<String>();
        Object items = load(me).body.get("items");
        if (!(items instanceof List)) { return s; }
        for (Object o : (List<?>) items) {
            Object id = o instanceof Map ? ((Map<?, ?>) o).get("bid_case_id") : null;
            if (id instanceof String) { s.add((String) id); }
        }
        return s;
    }

    // ── 영업팀원·영업팀장 ───────────────────────────────────────────

    private Result sales(SysUser me, String view, String today) {
        boolean lead = V_LEAD.equals(view);
        Set<String> team = null;
        boolean teamResolved = true;
        Integer autoExcluded = null;
        if (lead) {
            List<SysUser> all = users.selectAll();
            Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
            for (SysUser u : all) { byEmp.put(u.getEmpNo(), u); }
            Set<String> t = assignments.salesTeamEmpNos(me);
            teamResolved = t != null;
            team = t != null ? salesOnly(t, me, byEmp) : Collections.singleton(me.getEmpNo());   // 팀을 못 정하면 나 혼자(넓히지 않음 — /prep-board 와 같다)
            autoExcluded = Integer.valueOf(assignments.orgEnabled() ? 0 : autoApproverExcluded(me, all, byEmp));
        }
        OrgScope.Reach reach = lead ? assignments.reach(me) : null;
        Map<String, String> caseDepts = reach != null && reach.deptCds != null ? assignments.caseDepts() : null;
        Map<String, Map<String, String>> marks = marksByCase();
        Map<String, Set<String>> active = new HashMap<String, Set<String>>();
        Map<String, String> nameOf = new HashMap<String, String>();
        for (PrepBoardRef a : board.selectActiveAssignees()) {
            if (a.getEmpNo() == null || a.getBidCaseId() == null) { continue; }
            Set<String> s = active.get(a.getBidCaseId());
            if (s == null) { s = new HashSet<String>(); active.put(a.getBidCaseId(), s); }
            s.add(a.getEmpNo());
            if (a.getName() != null) { nameOf.put(a.getEmpNo(), a.getName()); }
        }
        Map<String, Integer> targetOf = PrepService.targetIndex(preps.selectLinkedTargets());
        Set<String> keys = new HashSet<String>();
        Set<String> none = Collections.<String>emptySet();
        List<BidPrep> cases = new ArrayList<BidPrep>();
        for (BidPrep p : preps.selectList()) {   // CONFIRMED_AT DESC, GOAL 만
            if (!WatchGate.isGoal(p) || PrepService.CANCELLED.equals(p.getStateCd())) { continue; }   // 관심 건·끝난 건(협약 무산 포함) 제외 — 이중 방어
            String bid = p.getBidCaseId();
            Map<String, String> mk = marks.containsKey(bid) ? marks.get(bid) : Collections.<String, String>emptyMap();
            if (!PrepStage5.isFinal(mk) && !keys.add(PrepBoardService.rowKey(p, targetOf))) { continue; }   // /prep-board 와 같은 묶음(범위 거르기 전)
            if (!PrepBoardService.SCOPE_OPENED_STATES.contains(p.getStateCd())
                    || !PrepStage5.ST_ACTIVE.equals(PrepStage5.status(p.getStateCd(), p.getOpenedAt(), mk))) { continue; }
            Set<String> act = active.containsKey(bid) ? active.get(bid) : none;
            if (!lead) {
                if (!act.contains(me.getEmpNo())) { continue; }
            } else if (!PrepBoardService.inScope(PrepBoardService.SCOPE_TEAM, p, me.getEmpNo(), act, none, team)
                    || (caseDepts != null && !assignments.inReach(p, reach, caseDepts))
                    || !(reach == null ? prep.boardCanSee(me, p) : prep.boardCanSee(me, p, reach))) {   // 상세를 못 여는 건은 싣지 않는다(fail-closed)
                continue;
            }
            cases.add(p);
        }
        List<Line> lines = new ArrayList<Line>();
        if (!cases.isEmpty()) {
            Set<String> ids = new HashSet<String>();
            for (BidPrep p : cases) { ids.add(p.getBidCaseId()); }
            Map<String, PrepDocCount> docs = docCounts();
            ExecHomeService.Facts f = facts(docs);
            Map<String, List<BidPrepTask>> tasks = new HashMap<String, List<BidPrepTask>>();
            for (BidPrepTask t : board.selectAllTasks()) {
                if (!ids.contains(t.getBidCaseId())) { continue; }
                List<BidPrepTask> l = tasks.get(t.getBidCaseId());
                if (l == null) { l = new ArrayList<BidPrepTask>(); tasks.put(t.getBidCaseId(), l); }
                l.add(t);
            }
            Map<String, Map<String, PrepPlanDate>> planOf = new HashMap<String, Map<String, PrepPlanDate>>();
            for (PrepPlanDate d : plans.selectCurrentAll()) {   // GOAL 만(PrepPlanMapper.xml:10 — 129 '오늘 할 일'용)
                if (!ids.contains(d.getBidCaseId())) { continue; }
                Map<String, PrepPlanDate> m = planOf.get(d.getBidCaseId());
                if (m == null) { m = new HashMap<String, PrepPlanDate>(); planOf.put(d.getBidCaseId(), m); }
                m.put(d.getStepCd(), d);
            }
            Map<String, String> notice = noticeDeadlines();
            Map<String, String> manual = SubmitDue.manualByCase(plans);
            Map<String, String> record = rounds.recordEndByInstitution();
            Map<String, NoticeDueService.Due> expected = null;
            LocalDate t = LocalDate.parse(today);
            for (BidPrep p : cases) {
                String bid = p.getBidCaseId();
                Map<String, String> mk = marks.containsKey(bid) ? marks.get(bid) : Collections.<String, String>emptyMap();
                Map<String, String> st = states(p, mk, tasks.get(bid));
                TodayTasks.In in = new TodayTasks.In();
                stageFacts(p, st, in);
                Map<String, PrepPlanDate> pl = planOf.containsKey(bid) ? planOf.get(bid) : Collections.<String, PrepPlanDate>emptyMap();
                for (PrepPlanDate d : pl.values()) {
                    String y = EventSchedules.ymd(d.getPlanDate());
                    if (y != null) { in.plan.put(d.getStepCd(), y); } else if (d.getDateTbdYn() == 1) { in.tbd.add(d.getStepCd()); }
                }
                for (String ev : new String[]{TodayTasks.PT, TodayTasks.CEREMONY}) {
                    if (PrepBoardService.NA.equals(mk.get(ev))) { in.plan.remove(ev); in.tbd.remove(ev); }   // 대상 아님 행사는 날짜 없음(due_cells 와 같다)
                }
                String ptDate = in.plan.get(TodayTasks.PT);
                PrepPlanDate pp = pl.get(TodayTasks.MS_INTERNAL);
                boolean planOk = pp != null && pp.getPlanDate() != null;   // ExecHomeService.cases 의 propStarted 와 같은 판정(작성기한만 — 12-15 작성 담당자 배정은 선택)
                boolean apprOk = f.apprOk(bid);
                String phase = TodayTasks.firstOpen(TodayTasks.closed(st, planOk, f.writeOk(bid), apprOk, f.ptOk(bid, ptDate)));
                if (phase == null) { continue; }
                in.apprOk = apprOk;
                in.internalDue = in.plan.get(TodayTasks.MS_INTERNAL);
                in.officialDue = officialDue(p, notice, record, manual);
                in.submitted = PrepBoardService.DONE.equals(mk.get(PrepSubmitLedger.COL));
                if (PrepSteps.NOTICE_CHECK.equals(phase)) {
                    if (expected == null) { expected = expectedNotice(today); }   // 필요할 때만 한 번
                    NoticeDueService.Due nd = expected.get(bid);
                    if (nd != null) { in.noticeExpected = nd.due; in.noticeEstimated = nd.aiCycle; }
                }
                TodayTasks.Pick base = TodayTasks.dateOf(phase, in);
                TodayTasks.Pick pk = TodayTasks.withSubmitDue(phase, base, in);
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("bid_case_id", bid);
                m.put("institution_id", p.getInstitutionId());
                m.put("institution_name", p.getInstitutionName());
                m.put("bid_subject_name", BidSubjects.label(p));
                m.put("step_cd", phase);
                m.put("step_no", TodayTasks.stepNo(phase));
                m.put("date", pk.date);
                m.put("days", TodayTasks.days(t, pk.date));
                m.put("date_source", pk.source);
                m.put("date_ms", pk.ms);
                m.put("date_tbd", pk.tbd);
                m.put("date_estimated", pk.estimated);   // 주기 추측 예상 공고일(화면은 '추정' — 'AI' 낱말 금지)
                m.put("next_cd", TodayTasks.nextCd(phase, base, in));
                boolean w = TodayTasks.PREP_WRITE.equals(phase);
                PrepDocCount dc = docs == null ? null : docs.get(bid);
                m.put("docs_ready", w && docs != null ? Integer.valueOf(dc == null ? 0 : dc.getReqReady()) : null);   // 현황 표 putDocCounts 와 같은 값
                m.put("docs_required", w && docs != null ? Integer.valueOf(dc == null ? 0 : dc.getReqTotal()) : null);
                List<String> emps = Collections.<String>emptyList();
                if (lead) {
                    emps = teamEmps(active.get(bid), team, nameOf);
                    List<String> names = new ArrayList<String>();
                    for (String e : emps) { if (nameOf.get(e) != null) { names.add(nameOf.get(e)); } }
                    m.put("assignee_names", names);   // 같은 팀 사람만
                }
                lines.add(new Line(m, bid, p.getStateCd(), emps));
            }
        }
        Collections.sort(lines, LINE_ORDER);
        List<Map<String, Object>> members = lead ? members(lines, me.getEmpNo(), nameOf) : Collections.<Map<String, Object>>emptyList();
        String tag = lead ? (teamResolved ? "VIEW_LEAD" : "VIEW_LEAD_SELF") : "VIEW_MEMBER";
        return finish(view, today, lines, lead ? Boolean.valueOf(teamResolved) : null, members, autoExcluded, tag, me.getEmpNo());
    }

    /** 팀 사번 집합 → 나 + 영업팀(MEMBER) 역할만(S3). 사용자 목록에 없는 사번은 뺀다. */
    static Set<String> salesOnly(Set<String> team, SysUser me, Map<String, SysUser> byEmp) {
        Set<String> out = new HashSet<String>();
        out.add(me.getEmpNo());
        for (String e : team) {
            SysUser u = byEmp.get(e);
            String r = u == null || u.getRole() == null ? "" : u.getRole().trim();
            if (BidAssignmentService.MEMBER_ROLE.equals(r)) { out.add(e); }
        }
        return out;
    }

    /**
     * 꺼짐 모드에서 결재자가 자동(AUTO) 지정이라 팀에서 빠진 영업팀원 수(S4) — 결재선을 따라가면 내가 팀장인데 수동 지정이 아니어서 BidAssignmentService.structuralLead 가 null 인 활성 팀원.
     * 이름은 싣지 않는다(fail-closed 로 뺀 사람을 다시 내보내지 않음). 켜짐 모드는 조직 단위가 팀이라 해당 없음(호출한 쪽이 0).
     */
    static int autoApproverExcluded(SysUser me, List<SysUser> all, Map<String, SysUser> byEmp) {
        int n = 0;
        for (SysUser u : all) {
            String r = u.getRole() == null ? "" : u.getRole().trim();
            if (!BidAssignmentService.MEMBER_ROLE.equals(r) || !ApproverRules.active(u) || u.getApproverManual() == 1) { continue; }
            SysUser l = ApproverRules.firstInChain(u, byEmp, BidAssignmentService.LEAD_ROLE);
            if (l != null && me.getEmpNo().equals(l.getEmpNo())) { n++; }
        }
        return n;
    }

    /** ExecHomeService.snaps 591~597행과 같은 판정(과제 → 단계 상태). 바꾸면 같이 바꾼다. */
    private Map<String, String> states(BidPrep p, Map<String, String> mk, List<BidPrepTask> ts) {
        List<BidPrepTask> list = ts == null ? Collections.<BidPrepTask>emptyList() : ts;
        Map<String, String> tst = list.isEmpty() ? Collections.<String, String>emptyMap() : prep.boardTaskStates(p, list);
        Map<String, PrepSteps.Task> tk = new HashMap<String, PrepSteps.Task>();
        for (BidPrepTask t : list) {
            String s = tst.get(t.getTaskCd());
            if (s != null) { tk.put(t.getTaskCd(), new PrepSteps.Task(t.getKindCd(), s)); }
        }
        return new LinkedHashMap<String, String>(PrepSteps.states(p.getStateCd(), mk, tk));
    }

    /** 위원회·이사회 상태·개최일 — 상세(stagesView)가 정본. ExecHomeService.snaps 601~617행과 같은 호출. 미정·대상 아님이면 날짜를 넣지 않는다(due_cells 와 같다). */
    private void stageFacts(BidPrep p, Map<String, String> st, TodayTasks.In in) {
        Map<String, Object> sv = stageSvc.stagesView(p.getBidCaseId(), p.getStateCd(), p.getConfirmedAt(), false, false);
        if (sv == null) { return; }
        for (String step : PrepSteps.MEETING_STEPS) {
            Object o = sv.get(step);
            if (!(o instanceof Map)) { continue; }
            Map<?, ?> v = (Map<?, ?>) o;
            Object s = v.get("state");
            if (s instanceof String) { st.put(step, (String) s); }
            Object mt = v.get("meeting");
            if (!(mt instanceof Map) || PrepSteps.NA.equals(st.get(step))) { continue; }
            boolean tbd = Boolean.TRUE.equals(((Map<?, ?>) mt).get("tbd"));
            Object d = ((Map<?, ?>) mt).get("date");
            String y = tbd ? null : EventSchedules.ymd(d == null ? null : String.valueOf(d));
            if (y != null) { in.meeting.put(step, y); }
            if (tbd) { in.tbd.add(step); }
        }
    }

    /** 현황 표 제출 칸과 같은 규칙 — SubmitDue.official(금고 건: 수기 → 기록 → 공고, 그 밖은 수기만, 12-16). 기록 마감은 진행 중 건에만 붙는다. SubmitDue.of 와 다르다(일치 시험). */
    static String officialDue(BidPrep p, Map<String, String> notice, Map<String, String> record, Map<String, String> manual) {
        String inst = p.getInstitutionId();
        return SubmitDue.official(p.getBidSubjectCd(), inst == null ? null : notice.get(inst),
                inst == null ? null : SubmitDue.recordFor(p.getStateCd(), record.get(inst)), manual.get(p.getBidCaseId()));
    }

    /** 예상 공고일 판정(건 → 판정 한 줄: 날짜·주기 추측 여부). 읽기에 실패하면 빈 맵 — 그 줄은 자기 날짜로 간다(500 금지). */
    private Map<String, NoticeDueService.Due> expectedNotice(String today) {
        Map<String, NoticeDueService.Due> m = new HashMap<String, NoticeDueService.Due>();
        try {
            for (NoticeDueService.Due d : notices.evaluate(today)) {   // 시작화면 줄·팀장 쪽지와 같은 판정 한 곳
                if (d.row != null && d.row.getBidCaseId() != null && d.due != null) { m.put(d.row.getBidCaseId(), d); }
            }
        } catch (RuntimeException e) {
            LOG.warn("오늘 할 일: 예상 공고일 판정을 읽지 못했다(그 줄은 자기 날짜로): cause={}", e.getClass().getSimpleName());
        }
        return m;
    }

    private static List<String> teamEmps(Set<String> act, Set<String> team, final Map<String, String> nameOf) {
        List<String> out = new ArrayList<String>();
        if (act != null) { for (String e : act) { if (team.contains(e)) { out.add(e); } } }
        Collections.sort(out, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                int c = String.valueOf(nameOf.get(a)).compareTo(String.valueOf(nameOf.get(b)));
                return c != 0 ? c : a.compareTo(b);
            }
        });
        return out;
    }

    /** 팀원별 칩 — 줄이 있는 같은 팀 사람만. 지난 일 있는 사람 먼저 → 건수 많은 순 → 이름. key 는 응답 안 식별자(사번 대신). */
    private static List<Map<String, Object>> members(List<Line> lines, String meEmp, final Map<String, String> nameOf) {
        final Map<String, int[]> cnt = new HashMap<String, int[]>();
        for (Line l : lines) {
            Long d = l.days();
            for (String e : l.emps) {
                int[] c = cnt.get(e);
                if (c == null) { c = new int[2]; cnt.put(e, c); }
                c[0]++;
                if (d != null && d.longValue() < 0) { c[1]++; }
            }
        }
        List<String> emps = new ArrayList<String>(cnt.keySet());
        Collections.sort(emps, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                int[] x = cnt.get(a), y = cnt.get(b);
                int c = (x[1] > 0 ? 0 : 1) - (y[1] > 0 ? 0 : 1);
                if (c != 0) { return c; }
                if (x[0] != y[0]) { return y[0] - x[0]; }
                c = String.valueOf(nameOf.get(a)).compareTo(String.valueOf(nameOf.get(b)));
                return c != 0 ? c : a.compareTo(b);
            }
        });
        Map<String, String> keyOf = new HashMap<String, String>();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        int i = 0;
        for (String e : emps) {
            String k = "m" + (++i);
            keyOf.put(e, k);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("key", k);
            m.put("name", nameOf.get(e));
            m.put("is_me", e.equals(meEmp));
            m.put("count", cnt.get(e)[0]);
            m.put("overdue_n", cnt.get(e)[1]);
            out.add(m);
        }
        for (Line l : lines) {
            List<String> ks = new ArrayList<String>();
            for (String e : l.emps) { ks.add(keyOf.get(e)); }
            l.out.put("member_keys", ks);
        }
        return out;
    }

    // ── 디자이너·전산 ───────────────────────────────────────────────

    private Result work(SysUser me, String view, String today) {
        Object raw = workspace.myCases(me).get("items");   // 내 활성 배정 ∧ 목표 건 ∧ 진행 상태(ProposalWorkspaceService.java:217)
        List<Line> lines = new ArrayList<Line>();
        if (raw instanceof List && !((List<?>) raw).isEmpty()) {
            Map<String, Map<String, String>> marks = marksByCase();
            Map<String, String> stateOf = new HashMap<String, String>();
            for (BidPrep p : preps.selectList()) { stateOf.put(p.getBidCaseId(), p.getStateCd()); }
            Map<String, PrepPlanDate> ptPlan = new HashMap<String, PrepPlanDate>();
            Map<String, PrepPlanDate> duePlan = new HashMap<String, PrepPlanDate>();   // 제안서 작성기한(PROPOSAL) — 영업 줄이 쓰는 같은 BID_PREP_PLAN 소스
            for (PrepPlanDate d : plans.selectCurrentAll()) {
                if (TodayTasks.PT.equals(d.getStepCd())) { ptPlan.put(d.getBidCaseId(), d); }
                else if (TodayTasks.MS_INTERNAL.equals(d.getStepCd())) { duePlan.put(d.getBidCaseId(), d); }
            }
            boolean designer = V_DESIGNER.equals(view);
            // '내 작업 끝남' — 디자이너 = 그 건 확정본이 나옴(NEXT 196, ProposalFinals 한 판정), 전산 = 2차완료(Teams 117~128). 행이 없으면 끝나지 않음
            Set<String> done = designer ? ProposalFinals.confirmedCases(board)
                    : new HashSet<String>(board.selectDesignFinalCases(Teams.teamOf(me.getRole()), Teams.APPROVED_STATUS));
            LocalDate t = LocalDate.parse(today);
            for (Object o : (List<?>) raw) {
                if (!(o instanceof Map)) { continue; }
                Map<?, ?> c = (Map<?, ?>) o;
                String bid = c.get("bid_case_id") instanceof String ? (String) c.get("bid_case_id") : null;
                if (bid == null || done.contains(bid)) { continue; }
                Map<String, String> mk = marks.containsKey(bid) ? marks.get(bid) : Collections.<String, String>emptyMap();
                boolean submitted = PrepBoardService.DONE.equals(mk.get(PrepSubmitLedger.COL));
                // 제출 쪽 날짜(사용자 12-14) — 영업팀이 부여한 제안서 작성기한(PROPOSAL, date_ms=PROPOSAL) 우선, 없을 때만 공고 마감(proposal_due_date, PROPOSAL_SUBMIT). 품의 등록 여부와 무관
                PrepPlanDate dd = duePlan.get(bid);
                String own = submitted || dd == null ? null : EventSchedules.ymd(dd.getPlanDate());
                String sub = submitted ? null : own;
                String subMs = TodayTasks.MS_INTERNAL;
                if (!submitted && own == null) {
                    sub = c.get("proposal_due_date") instanceof String ? EventSchedules.ymd((String) c.get("proposal_due_date")) : null;
                    subMs = PrepSteps.PROPOSAL_SUBMIT;
                }
                PrepPlanDate pd = PrepBoardService.NA.equals(mk.get(TodayTasks.PT)) ? null : ptPlan.get(bid);
                String ptd = pd == null ? null : EventSchedules.ymd(pd.getPlanDate());
                if (ptd != null && ptd.compareTo(today) < 0) { ptd = null; }   // 지난 발표는 마감으로 보지 않는다
                if (submitted && ptd == null) { continue; }                     // 제출을 마쳤고 남은 발표도 없다 — 내 마감이 끝난 건
                String date = null, ms = null;
                if (sub != null && (ptd == null || sub.compareTo(ptd) <= 0)) { date = sub; ms = subMs; }
                else if (ptd != null) { date = ptd; ms = TodayTasks.PT; }
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("bid_case_id", bid);
                m.put("institution_id", c.get("institution_id"));
                m.put("institution_name", c.get("institution_name"));
                m.put("kind_cd", c.get("kind_cd"));
                m.put("state_name", c.get("state_name"));
                m.put("date", date);
                m.put("days", TodayTasks.days(t, date));
                m.put("date_ms", ms);
                lines.add(new Line(m, bid, stateOf.get(bid), Collections.<String>emptyList()));
            }
            Collections.sort(lines, LINE_ORDER);
        }
        return finish(view, today, lines, null, Collections.<Map<String, Object>>emptyList(), null, "VIEW_" + view, me.getEmpNo());
    }

    // ── 공통 ───────────────────────────────────────────────────────

    private Result finish(String view, String today, List<Line> lines, Boolean teamResolved, List<Map<String, Object>> members,
                          Integer autoExcluded, String tag, String pinEmp) {
        int overdue = 0, undated = 0;
        List<String[]> audited = new ArrayList<String[]>();
        for (Line l : lines) {
            Long d = l.days();
            if (d == null) { undated++; } else if (d.longValue() < 0) { overdue++; }
            // S2 — 감사는 상한 전 전체 줄에 남긴다(칩 이름·건수·total 이 상한 전 전체로 세어져 응답에 나가므로)
            if (l.state != null && PrepBoardService.AUDIT_ROW_STATES.contains(l.state)) { audited.add(new String[]{l.bid, l.state}); }
        }
        int cap = Math.max(1, itemCap);
        // 별(사용자 12-14) — 먼저 단 순으로 맨 앞, 나머지는 기존 순서(지난 마감 → 날짜 …). 순서만 바꾼다: total·overdue·undated·감사 대상은 위에서 lines 그대로 센다.
        // 줄에 없는 별(끝난·안 보이는 건)은 자연히 무시한다. 별 건은 항상 상한 안에 든다.
        List<String> pinIds = pinEmp == null ? Collections.<String>emptyList() : pins.pinsOf(pinEmp);
        Map<String, Integer> rank = new HashMap<String, Integer>();
        List<Line> top = new ArrayList<Line>();
        for (String id : pinIds) {
            for (Line l : lines) { if (l.bid.equals(id) && !rank.containsKey(id)) { top.add(l); rank.put(id, Integer.valueOf(top.size())); break; } }
        }
        List<Line> ordered = new ArrayList<Line>(top);
        for (Line l : lines) { if (!top.contains(l)) { ordered.add(l); } }   // Line 에 equals 없음 — 객체 동일성
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (Line l : ordered.subList(0, Math.min(cap, ordered.size()))) {
            boolean pinned = top.contains(l);
            l.out.put("pinned", pinned);
            l.out.put("pin_order", pinned ? rank.get(l.bid) : null);
            items.add(l.out);
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("view_cd", view);
        body.put("today", today);
        body.put("as_of", Times.nowIso());
        body.put("total", lines.size());
        body.put("overdue_n", overdue);
        body.put("undated_n", undated);
        body.put("truncated", lines.size() > cap);
        body.put("item_cap", cap);
        body.put("team_resolved", teamResolved);
        body.put("auto_approver_excluded_n", autoExcluded);   // LEAD 만(꺼짐 모드 자동 결재자라 빠진 팀원 수, 이름 없음) — 그 밖 null
        body.put("members", members);
        body.put("pin_max", TodayPinService.MAX);
        body.put("pin_n", top.size());
        body.put("items", items);
        return new Result(body, audited, tag);
    }

    private Map<String, Map<String, String>> marksByCase() {
        Map<String, Map<String, String>> out = new HashMap<String, Map<String, String>>();
        for (PrepBoardCheck c : board.selectCurrent()) {
            Map<String, String> m = out.get(c.getBidCaseId());
            if (m == null) { m = new HashMap<String, String>(); out.put(c.getBidCaseId(), m); }
            m.put(c.getColCd(), c.getMarkCd());
        }
        return out;
    }

    private Map<String, String> noticeDeadlines() {
        Map<String, String> m = new HashMap<String, String>();
        for (ExtCheck c : extChecks.selectLatestNoticeDeadlines()) {
            String d = PrepBoardService.noticeDeadline(c);   // 현황 표와 같은 엄격 검사
            if (c.getInstitutionId() != null && d != null) { m.put(c.getInstitutionId(), d); }
        }
        return m;
    }

    /** 현황 표 docCounts 와 같다 — 읽기 실패면 null(숫자 칸만 비움, 500 금지). */
    private Map<String, PrepDocCount> docCounts() {
        try {
            Map<String, PrepDocCount> m = new HashMap<String, PrepDocCount>();
            for (PrepDocCount c : docMapper.selectDocCounts()) { m.put(c.getBidCaseId(), c); }
            return m;
        } catch (RuntimeException e) {
            LOG.warn("오늘 할 일: 제출서류 숫자를 읽지 못했다: cause={}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** ExecHomeService.facts 와 같은 재료(16단계 제안서 구간 사실). 하나가 실패하면 그 사실만 끝나지 않음. */
    private ExecHomeService.Facts facts(Map<String, PrepDocCount> docs) {
        ExecHomeService.Facts f = new ExecHomeService.Facts();
        if (docs != null) { f.docs = docs; }
        try { f.designFinal = ProposalFinals.confirmedCases(board); }
        catch (RuntimeException e) { LOG.warn("오늘 할 일: 확정본 사실 읽기 실패: cause={}", e.getClass().getSimpleName()); }
        try {
            Map<String, Integer> m = new HashMap<String, Integer>();
            for (PrepCaseAgg a : preps.selectValidAttachCountsByTask("PROP_APPR")) { m.put(a.getBidCaseId(), Integer.valueOf(a.getCnt())); }
            f.appr = m;
        } catch (RuntimeException e) { LOG.warn("오늘 할 일: 품의 자료 사실 읽기 실패: cause={}", e.getClass().getSimpleName()); }
        try { f.sched = reader.currentAll(); }
        catch (RuntimeException e) { LOG.warn("오늘 할 일: 발표 시각·장소 읽기 실패: cause={}", e.getClass().getSimpleName()); }
        return f;
    }
}
