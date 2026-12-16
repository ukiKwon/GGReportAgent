package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.ProposalReq;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.mapper.ProposalReqMapper;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * NEXT 152 — 머리 띠 [주요 일정] 월 달력 읽기(모든 사용자, GET /me/calendar). <b>읽기만</b>: 쓰기·쪽지 훑기 없음.
 * 내용 = 행사 5종(EventSchedules.EVENTS) + 제출 마감. 목표(GOAL) 건만, 중단(CANCELLED) 제외, 진행 건은 목표 건마다 1줄(ExecHomeService.pick 과 같은 규칙).
 * 누가 무엇을(사용자 12-07, docs/화면규칙/00_공통.md '머리 띠 [일정표] 단추'):
 *   대표 = OrgScope.reach 그대로 · 12-13 사용자: 모든 부장(영업·기관IT)·본부장 = 대표와 같은 항목 집합(EventSchedules.sharedEventViewer, BROKEN 제외),
 *   자기 범위 밖 항목은 칸 제한(in_scope=false, 건 번호·장소 null — 이름·일시만). 조직 꺼짐에서 쓰기 후보 역할도 대표도 아닌 공유 열람자는 모두 칸 제한(fail-closed) ·
 *   영업팀장 = 팀 작업 · 영업팀 = 내 작업(기본)/팀 작업(scope=team) — PrepBoardService.inScope 그대로 ·
 *   관리자 = 전산 역할(전산팀·전산팀장) ∧ PermissionService.canAdmin — 전체(보기만). 관리자 메뉴 예외만 받은 다른 역할은 관리자가 아니다(security M2) ·
 *   재무(예산팀·예산팀장) = 가격결정위원회·이사회만, 전체 기관 ·
 *   제안서 담당자(ProposalAccess.proposalAssignee) = 배정 건의 2구간(제안 발표·제출 마감) + 승인된 열람 구간의 행사.
 *   관리자가 활성 제안서 배정 줄이 있는 건은 그 건만 담당자 규칙(구간 가림)을 따른다 — 판정이 어긋나도 가린다(닫힘, security L1)(00_공통:26·28 '예외 없음').
 * 장소·시작 시각은 영업·임원 범위(REACH·SALES)와 제안 발표(PT)에만 싣는다(security L2) — 재무·관리자·제안서 담당자의 다른 행사는 날짜만.
 * OrgScope BROKEN = 영업팀·영업팀장은 내 작업만, 그 밖 0건(fail-closed).
 * 날짜는 묶음 질의(EventRemindService.evaluate 와 같은 출처) — 건마다 질의하는 것은 내 제안서 배정 건 판정뿐.
 * 응답에 사번·담당 이름·기관 번호·메모·참석을 싣지 않는다. ⚠️ 사번은 X-Emp-No 자기신고 — 범위 판정은 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class CalendarService {

    public static final String ACT_LIST = "MAIN_CAL_LIST", ACT_ROW = "MAIN_CAL_ROW";
    static final String K_REACH = "REACH", K_SALES = "SALES", K_ADMIN = "ADMIN", K_FIN = "FINANCE", K_PROP = "ASSIGNED", K_NONE = "NONE";
    static final String V_TEAM = "TEAM", V_MINE = "MINE";
    static final int ITEM_CAP = 1000;
    /**
     * 시험용으로 낮출 수 있는 줄 상한(같은 패키지의 시험만 바꾼다, 끝나면 ITEM_CAP 으로 되돌린다). 운영 코드는 바꾸지 않는다.
     * 상한에서 잘린 마지막 건도 감사에 남는지(security M1) 시험하려고 둔다.
     */
    static volatile int itemCap = ITEM_CAP;
    /** 재무부서(화면 이름) — 역할 문자열은 예산팀·예산팀장(Teams.AUTHORING_TEAMS 의 '예산'). */
    static final String BUDGET_TEAM = "예산";
    static final String FIN_MEMBER_ROLE = BUDGET_TEAM + Teams.TEAM_SUFFIX, FIN_LEAD_ROLE = Teams.leadOf(BUDGET_TEAM);
    static final List<String> FINANCE_EVENTS = Collections.unmodifiableList(Arrays.asList(PrepSteps.FIN_COMMITTEE, PrepSteps.BOARD));
    static final List<String> SCOPE_OPTIONS = Collections.unmodifiableList(Arrays.asList(PrepBoardService.SCOPE_MINE, PrepBoardService.SCOPE_TEAM));
    private static final Pattern MONTH = Pattern.compile("20[0-9]{2}-(0[1-9]|1[0-2])");
    private static final String DENY = "이 기능을 쓸 권한이 없습니다.";

    public static final class Result {
        public final Map<String, Object> body;
        public final List<String[]> audited;
        public final String scopeTag;
        public final int events, deadlines;

        Result(Map<String, Object> body, List<String[]> audited, String scopeTag, int events, int deadlines) {
            this.body = body;
            this.audited = audited;
            this.scopeTag = scopeTag;
            this.events = events;
            this.deadlines = deadlines;
        }
    }

    private final PrepMapper preps;
    private final PrepBoardMapper board;
    private final PrepPlanMapper plans;
    private final ExtCheckMapper extChecks;
    private final OrgUnitMapper units;
    private final PrepMeetingDates meetings;
    private final EventSchedReader reader;
    private final BidAssignmentService assignments;
    private final ProposalAccess access;
    private final ItAssignMapper items;
    private final ProposalReqMapper reqs;
    private final PermissionService permissions;
    private final NoticeRoundService rounds;   // 12-16 공고 상태 기록 담당 마감(제출 마감 병합)

    public CalendarService(PrepMapper preps, PrepBoardMapper board, PrepPlanMapper plans,
                           ExtCheckMapper extChecks, OrgUnitMapper units, PrepMeetingDates meetings, EventSchedReader reader,
                           BidAssignmentService assignments, ProposalAccess access, ItAssignMapper items,
                           ProposalReqMapper reqs, PermissionService permissions, NoticeRoundService rounds) {
        this.rounds = rounds;
        this.preps = preps;
        this.board = board;
        this.plans = plans;
        this.extChecks = extChecks;
        this.units = units;
        this.meetings = meetings;
        this.reader = reader;
        this.assignments = assignments;
        this.access = access;
        this.items = items;
        this.reqs = reqs;
        this.permissions = permissions;
    }

    @Transactional(readOnly = true)
    public Result load(SysUser me, String monthRaw, String scopeRaw) {
        if (me == null || !"ACTIVE".equals(me.getStatus())) { throw new ApiException(403, DENY); }   // 방어 — 컨트롤러가 requireActiveUser 를 먼저 한다
        String today = Times.todayKst();
        String[] mr = monthRange(monthRaw, today);   // 400 BAD_MONTH
        String scopeIn = scopeOf(scopeRaw);          // 400 BAD_SCOPE
        String r = role(me);
        boolean adminCandidate = OrgScope.isItRole(me);   // security M2 — 관리자 = 전산 역할 ∧ 관리자 메뉴(메뉴 예외만으로는 데이터 범위가 넓어지지 않는다)
        String kind = kindOf(me, adminCandidate && permissions.canAdmin(me.getEmpNo()));
        OrgScope.Reach reach = assignments.reach(me);
        // 12-13 사용자 — 모든 부장(영업·기관IT)과 본부장은 대표와 같은 행사·제출 마감 범위를 받는다(BROKEN 제외). 범위 밖 항목은 칸 제한(in_scope=false).
        boolean shared = EventSchedules.sharedEventViewer(me, reach);
        if (shared) { kind = K_REACH; }
        // fail-closed(ExecHomeService.buildEvents 의 closed 와 같다) — 조직 꺼짐(deptCds==null)에서 쓰기 후보 역할도 대표도 아닌 공유 열람자는 모든 항목이 칸 제한
        boolean allLimited = shared && reach.deptCds == null && !EventSchedules.mayWriteRole(me) && !OrgScope.isCeo(me);
        boolean broken = reach.mode == OrgScope.Mode.BROKEN;
        boolean closed = K_NONE.equals(kind) || (broken && !K_REACH.equals(kind) && !K_SALES.equals(kind));

        String view;
        String applied = null;
        List<String> options = Collections.emptyList();
        if (closed) {
            view = K_NONE;
        } else if (K_REACH.equals(kind)) {
            view = reach.kind.name();
        } else if (K_SALES.equals(kind)) {
            if (broken) {
                applied = PrepBoardService.SCOPE_MINE;                       // fail-closed — 팀·부서를 못 읽으면 내 건만
            } else if (BidAssignmentService.LEAD_ROLE.equals(r)) {
                applied = PrepBoardService.SCOPE_TEAM;
            } else {
                applied = scopeIn == null ? PrepBoardService.SCOPE_MINE : scopeIn;
                options = SCOPE_OPTIONS;
            }
            view = PrepBoardService.SCOPE_TEAM.equals(applied) ? V_TEAM : V_MINE;
        } else {
            view = kind;
        }

        Map<String, Map<String, String>> marks = closed ? Collections.<String, Map<String, String>>emptyMap() : marksByCase();
        List<BidPrep> cases = closed ? Collections.<BidPrep>emptyList() : candidates(marks);
        Map<String, Set<ProposalAccess.Sec>> gated = !closed && (K_ADMIN.equals(kind) || K_PROP.equals(kind))
                ? assignedSecs(me, cases, K_ADMIN.equals(kind)) : Collections.<String, Set<ProposalAccess.Sec>>emptyMap();
        Map<String, String> caseDepts = (K_REACH.equals(kind) || K_SALES.equals(kind)) && reach.deptCds != null ? assignments.caseDepts() : null;
        Map<String, Set<String>> active = K_SALES.equals(kind) && !closed ? activeByCase() : Collections.<String, Set<String>>emptyMap();
        Set<String> team = null;
        if (PrepBoardService.SCOPE_TEAM.equals(applied)) {
            Set<String> t = assignments.salesTeamEmpNos(me);
            team = t != null ? t : Collections.singleton(me.getEmpNo());   // 팀을 못 정하면 나 혼자(넓히지 않음, PrepBoardService.list 와 같다)
        }
        Set<String> none = Collections.emptySet();
        List<BidPrep> selected = new ArrayList<BidPrep>();
        Set<String> limitedBids = new HashSet<String>();   // 공유 열람자에게 칸 제한으로 실리는 건
        for (BidPrep p : cases) {
            String bid = p.getBidCaseId();
            boolean in;
            if (K_REACH.equals(kind)) {
                boolean inR = !allLimited && assignments.inReach(p, reach, caseDepts);
                in = shared || inR;
                if (shared && !inR) { limitedBids.add(bid); }
            } else if (K_SALES.equals(kind)) {
                in = PrepBoardService.inScope(applied, p, me.getEmpNo(), active.containsKey(bid) ? active.get(bid) : none, none, team)
                        && (PrepBoardService.SCOPE_MINE.equals(applied) || reach.deptCds == null || assignments.inReach(p, reach, caseDepts));
            } else if (K_PROP.equals(kind)) {
                in = gated.containsKey(bid);
            } else {
                in = true;   // ADMIN · FINANCE (BROKEN·NONE 은 closed 로 이미 빠졌다)
            }
            if (in) { selected.add(p); }
        }

        boolean finance = K_FIN.equals(kind);
        boolean wide = K_REACH.equals(kind) || K_SALES.equals(kind);   // 장소·시각을 PT 가 아닌 행사에도 싣는 보기(security L2)
        List<Map<String, Object>> events = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> deadlines = new ArrayList<Map<String, Object>>();
        List<String[]> audited = new ArrayList<String[]>();
        boolean truncated = false;
        final int cap = itemCap;
        if (!selected.isEmpty()) {
            Set<String> ids = new LinkedHashSet<String>();
            for (BidPrep p : selected) { ids.add(p.getBidCaseId()); }
            Map<String, Map<String, PrepMeetingDates.Meeting>> mt = meetings.resolve(ids);
            Map<String, Map<String, PrepPlanDate>> plan = new HashMap<String, Map<String, PrepPlanDate>>();
            for (PrepPlanDate d : plans.selectCurrentAll()) {
                if (!ids.contains(d.getBidCaseId())) { continue; }
                Map<String, PrepPlanDate> m = plan.get(d.getBidCaseId());
                if (m == null) { m = new HashMap<String, PrepPlanDate>(); plan.put(d.getBidCaseId(), m); }
                m.put(d.getStepCd(), d);
            }
            Map<String, EventSched> sched = reader.currentAll();
            Map<String, String> notice = finance ? Collections.<String, String>emptyMap() : noticeDeadlines();
            Map<String, String> record = finance ? Collections.<String, String>emptyMap() : rounds.recordEndByInstitution();
            for (BidPrep p : selected) {
                String bid = p.getBidCaseId();
                Map<String, String> mk = marks.containsKey(bid) ? marks.get(bid) : Collections.<String, String>emptyMap();
                String caseStatus = PrepStage5.status(p.getStateCd(), p.getOpenedAt(), mk);
                Set<ProposalAccess.Sec> secs = gated.get(bid);   // null = 구간 가림 없음
                boolean any = false;
                boolean limited = limitedBids.contains(bid);   // 칸 제한 — 건 번호(상세 연결)·장소를 비우고 이름·일시만(in_scope=false)
                for (String ev : EventSchedules.EVENTS) {
                    if (finance && !FINANCE_EVENTS.contains(ev)) { continue; }
                    if (secs != null && !secs.contains(ProposalAccess.secOf(ev))) { continue; }
                    String date = dateOf(ev, bid, mt, plan, mk);
                    if (date == null || date.compareTo(mr[1]) < 0 || date.compareTo(mr[2]) > 0) { continue; }
                    String st = EventSchedules.eventStatus(date, false, today, caseStatus);
                    if (EventSchedules.ST_CANCELLED.equals(st)) { continue; }
                    if (events.size() + deadlines.size() >= cap) { truncated = true; break; }   // 안쪽 반복만 끝낸다 — 이 건에 이미 실린 줄은 아래에서 감사에 든다(security M1)
                    EventSched es = sched.get(EventSchedReader.key(bid, ev));
                    boolean timePlace = wide || EventSchedules.PT.equals(ev);
                    Map<String, Object> m = new LinkedHashMap<String, Object>();
                    m.put("bid_case_id", limited ? null : bid);
                    m.put("institution_name", p.getInstitutionName());
                    m.put("event_cd", ev);
                    m.put("plan_date", date);
                    m.put("start_time", es == null || !timePlace ? null : es.getStartTime());
                    m.put("place", limited || es == null || !timePlace ? null : es.getPlace());
                    m.put("event_status", st);
                    m.put("case_status", caseStatus);
                    m.put("in_scope", !limited);
                    events.add(m);
                    any = true;
                }
                boolean dueOk = !finance && !PrepStage5.ST_DROPPED.equals(caseStatus)
                        && (secs == null || secs.contains(ProposalAccess.secOf(PrepSteps.PROPOSAL_SUBMIT)));
                if (!truncated && dueOk) {
                    Map<String, PrepPlanDate> pl = plan.get(bid);
                    PrepPlanDate md = pl == null ? null : pl.get(PrepSteps.FINAL_SUBMIT_DUE);
                    SubmitDue sd = SubmitDue.of(p.getBidSubjectCd(), notice.get(p.getInstitutionId()),
                            SubmitDue.recordFor(p.getStateCd(), record.get(p.getInstitutionId())), md == null ? null : day(md.getPlanDate()));
                    String exp = day(p.getContractEnd());
                    String date = sd != null ? sd.date : exp;
                    if (date != null && date.compareTo(mr[1]) >= 0 && date.compareTo(mr[2]) <= 0) {
                        if (events.size() + deadlines.size() >= cap) {
                            truncated = true;
                        } else {
                            Map<String, Object> due = new LinkedHashMap<String, Object>();
                            due.put("date", date);
                            due.put("basis", sd != null ? sd.basis : ExecHomeService.BASIS_EXPIRY);
                            due.put("done", PrepBoardService.DONE.equals(mk.get(PrepSteps.PROPOSAL_SUBMIT)));
                            Map<String, Object> m = new LinkedHashMap<String, Object>();
                            m.put("bid_case_id", limited ? null : bid);
                            m.put("institution_name", p.getInstitutionName());
                            m.put("submit_deadline", due);
                            m.put("case_status", caseStatus);
                            m.put("in_scope", !limited);
                            deadlines.add(m);
                            any = true;
                        }
                    }
                }
                if (any && PrepBoardService.AUDIT_ROW_STATES.contains(p.getStateCd())) {
                    audited.add(new String[]{bid, p.getStateCd()});
                }
                if (truncated) { break; }   // 실린 건은 감사에 든 뒤에 멈춘다(security M1)
            }
        }
        Collections.sort(events, ExecHomeService.EVENT_ORDER);
        Collections.sort(deadlines, DUE_ORDER);

        Map<String, Object> v = new LinkedHashMap<String, Object>();
        v.put("cd", view);
        v.put("scope", applied);
        v.put("scope_options", options);
        v.put("dept_names", K_REACH.equals(kind) && !closed ? deptNames(reach) : Collections.<String>emptyList());
        v.put("event_cds", finance ? FINANCE_EVENTS : EventSchedules.EVENTS);
        v.put("deadlines", !finance);
        v.put("section_limited", !gated.isEmpty());
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("as_of", Times.nowIso());
        out.put("today", today);
        out.put("month", mr[0]);
        out.put("from", mr[1]);
        out.put("to", mr[2]);
        out.put("view", v);
        out.put("truncated", truncated);
        out.put("events", events);
        out.put("deadlines", deadlines);
        return new Result(out, audited, "CAL_" + view, events.size(), deadlines.size());
    }

    // ── 순수 판정(CalendarRulesTest) ─────────────────────────────────

    /**
     * 판정 순서: 대표·본부장·영업부장 → 영업팀장·영업팀 → 그 밖 임원(닫음) → 관리자 → 재무 → 제안서 역할 → 그 밖.
     * admin 은 '관리자 메뉴를 볼 수 있음'이고, 관리자가 되려면 전산 역할(전산팀·전산팀장)이어야 한다(security M2) — 다른 역할의 admin 은 무시한다.
     */
    static String kindOf(SysUser me, boolean admin) {
        String r = role(me);
        if (OrgScope.isCeo(me) || OrgScope.isExecHead(me) || BidAssignmentService.HEAD_ROLE.equals(r)) { return K_REACH; }
        if (BidAssignmentService.LEAD_ROLE.equals(r) || BidAssignmentService.MEMBER_ROLE.equals(r)) { return K_SALES; }
        if (OrgScope.isExecRole(me)) { return K_NONE; }   // 대표·본부장 조합이 아닌 임원 — 넓히지 않음(OrgScope.java:235-236)
        if (admin && OrgScope.isItRole(me)) { return K_ADMIN; }
        if (FIN_MEMBER_ROLE.equals(r) || FIN_LEAD_ROLE.equals(r)) { return K_FIN; }
        if (ProposalAccess.isProposalRole(me)) { return K_PROP; }
        return K_NONE;
    }

    /** [month, from, to] — from = 그 달 1일이 든 주의 일요일, to = 말일이 든 주의 토요일(exechome.js monthWeeks 와 같다). 엄격 형식, 2000~2099. */
    static String[] monthRange(String raw, String today) {
        String mo;
        if (raw == null) {
            mo = today.substring(0, 7);
        } else {
            if (!MONTH.matcher(raw).matches()) {
                throw EventSchedules.coded(400, "BAD_MONTH", "조회할 달은 yyyy-MM 형식(2000~2099년)으로 보내 주세요.");
            }
            mo = raw;
        }
        LocalDate first = LocalDate.parse(mo + "-01");
        int dow = first.getDayOfWeek().getValue() % 7;   // 일=0 … 토=6
        LocalDate start = first.minusDays(dow);
        int weeks = (dow + first.lengthOfMonth() + 6) / 7;
        return new String[]{mo, start.toString(), start.plusDays(weeks * 7L - 1).toString()};
    }

    static String scopeOf(String raw) {
        if (raw == null) { return null; }
        if (!SCOPE_OPTIONS.contains(raw)) {
            throw EventSchedules.coded(400, "BAD_SCOPE", "보기 범위는 내 일정(mine)·팀 일정(team) 중 하나여야 합니다.");
        }
        return raw;
    }

    /** 엄격 yyyy-MM-dd(실제 날짜)일 때만 그 값, 아니면 null(원문을 내보내지 않는다). */
    static String day(String s) {
        String d = EventSchedules.ymd(s == null ? null : s.trim());
        if (d == null) { return null; }
        try {
            return LocalDate.parse(d).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static final Comparator<Map<String, Object>> DUE_ORDER = new Comparator<Map<String, Object>>() {
        @Override
        public int compare(Map<String, Object> a, Map<String, Object> b) {
            String da = String.valueOf(((Map<?, ?>) a.get("submit_deadline")).get("date"));
            String db = String.valueOf(((Map<?, ?>) b.get("submit_deadline")).get("date"));
            int c = da.compareTo(db);
            return c != 0 ? c : String.valueOf(a.get("institution_name")).compareTo(String.valueOf(b.get("institution_name")));
        }
    };

    // ── 내부 ───────────────────────────────────────────────────────

    /** 행사 날짜 — 위원회 2·이사회 = PrepMeetingDates.resolve(미정·대상 아님은 없음), PT·협약식 = plan(대시보드 칸 NA 면 없음). */
    private static String dateOf(String ev, String bid, Map<String, Map<String, PrepMeetingDates.Meeting>> mt,
                                 Map<String, Map<String, PrepPlanDate>> plan, Map<String, String> mk) {
        if (PrepSteps.MEETING_STEPS.contains(ev)) {
            Map<String, PrepMeetingDates.Meeting> m = mt.get(bid);
            PrepMeetingDates.Meeting x = m == null ? null : m.get(ev);
            return x == null || x.tbd || x.nonTarget ? null : day(x.date);
        }
        if (EventSchedules.nonTargetMark(ev, mk.get(ev))) { return null; }
        Map<String, PrepPlanDate> pl = plan.get(bid);
        PrepPlanDate d = pl == null ? null : pl.get(ev);
        return d == null ? null : day(d.getPlanDate());
    }

    /**
     * 내가 지금 제안서 담당자인 건 → 볼 구간(PROPOSAL + 승인된 열람 PREP·AFTER). 판정은 ProposalAccess.proposalAssignee 한 자리. 내 활성 배정 건만 건마다 본다.
     * adminView(관리자 보기)는 닫힘(security L1) — 활성 배정 줄만 있으면 proposalAssignee 가 어긋나도(종류·소속·상태) 그 건을 가린다.
     */
    private Map<String, Set<ProposalAccess.Sec>> assignedSecs(SysUser me, List<BidPrep> cases, boolean adminView) {
        List<String> mine = items.selectActiveCasesOfAny(me.getEmpNo());
        if (mine == null || mine.isEmpty()) { return Collections.emptyMap(); }
        Set<String> want = new HashSet<String>(mine);
        Map<String, Set<ProposalAccess.Sec>> out = new HashMap<String, Set<ProposalAccess.Sec>>();
        for (BidPrep p : cases) {
            String bid = p.getBidCaseId();
            if (!want.contains(bid)) { continue; }
            if (!adminView && !access.proposalAssignee(me, p)) { continue; }
            Set<ProposalAccess.Sec> s = EnumSet.of(ProposalAccess.Sec.PROPOSAL);
            for (ProposalReq q : reqs.selectApprovedViews(bid, me.getEmpNo())) {
                if (ProposalAccess.SEC_PREP.equals(q.getSectionCd())) { s.add(ProposalAccess.Sec.PREP); }
                else if (ProposalAccess.SEC_AFTER.equals(q.getSectionCd())) { s.add(ProposalAccess.Sec.AFTER); }
            }
            out.put(bid, s);
        }
        return out;
    }

    /** 목표·중단 아님·진행 건은 목표 건마다 최근 1건(ExecHomeService.pick 과 같은 거르기, 상한 없음 — 날짜 읽기가 묶음이라). */
    private List<BidPrep> candidates(Map<String, Map<String, String>> marks) {
        Map<String, Integer> targetOf = PrepService.targetIndex(preps.selectLinkedTargets());
        Set<String> keys = new HashSet<String>();
        List<BidPrep> out = new ArrayList<BidPrep>();
        for (BidPrep p : preps.selectList()) {
            if (!WatchGate.isGoal(p) || PrepService.CANCELLED.equals(p.getStateCd())) { continue; }
            Map<String, String> mk = marks.containsKey(p.getBidCaseId()) ? marks.get(p.getBidCaseId()) : Collections.<String, String>emptyMap();
            if (!PrepStage5.isFinal(mk) && !keys.add(PrepBoardService.rowKey(p, targetOf))) { continue; }
            out.add(p);
        }
        return out;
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

    private Map<String, Set<String>> activeByCase() {
        Map<String, Set<String>> out = new HashMap<String, Set<String>>();
        for (PrepBoardRef a : board.selectActiveAssignees()) {
            if (a.getEmpNo() == null) { continue; }
            Set<String> s = out.get(a.getBidCaseId());
            if (s == null) { s = new HashSet<String>(); out.put(a.getBidCaseId(), s); }
            s.add(a.getEmpNo());
        }
        return out;
    }

    /** 기관 → 공고 제출 마감일(엄격) — ExecHomeService.noticeDeadlines 와 같은 규칙(그쪽이 private 이라 옮겨 적음, 바꿀 때 같이). */
    private Map<String, String> noticeDeadlines() {
        Map<String, String> m = new HashMap<String, String>();
        for (ExtCheck c : extChecks.selectLatestNoticeDeadlines()) {
            String d = c.getDeadlineAt() == null ? "" : c.getDeadlineAt().trim();
            if (c.getInstitutionId() == null || d.isEmpty()) { continue; }
            try {
                m.put(c.getInstitutionId(), LocalDate.parse(d).toString());
            } catch (DateTimeParseException e) {
                // 형식 밖 — 버린다
            }
        }
        return m;
    }

    private List<String> deptNames(OrgScope.Reach r) {
        List<String> out = new ArrayList<String>();
        if (r.deptCds == null || r.deptCds.isEmpty()) { return out; }
        for (OrgUnit u : units.selectEnabled()) {
            if (r.deptCds.contains(u.getUnitCd())) { out.add(u.getUnitName()); }
        }
        return out;
    }

    private static String role(SysUser u) { return u == null || u.getRole() == null ? "" : u.getRole().trim(); }
}
