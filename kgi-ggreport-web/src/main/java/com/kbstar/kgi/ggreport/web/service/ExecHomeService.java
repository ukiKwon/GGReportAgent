package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.mapper.PtOwnerMapper;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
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
 * NEXT 147·151 — 대표·본부장·영업부장 시작화면 읽기 2개(기관별 진행 / 행사표) + 행사 일정 관리 목록(manageEvents). <b>읽기만</b>: 쓰기·쪽지 훑기 없음(security F9).
 * 범위 = OrgScope.reach 그대로(넓히지 않음) + 목표 건만 + 중단·확정 취소 제외. 진행 건은 목표 건마다 1줄.
 * ② — 시각·장소·참석(세 값)·수정일자는 BID_EVENT_SCHED(094) 현재 개정. 행사표(임원)에는 메모·사번을 싣지 않는다(security (c)).
 *   영업부장은 '내 부서가 참석으로 적힌 행사'를 범위 밖 줄(in_scope=false, 기관명·행사·일시·장소·참석만)로 더 본다(security F6, 켜짐·DEPT 일 때만).
 *   12-13 — 부장(영업·IT)·본부장은 대표와 같은 행사 줄을 받는다(sharedEventViewer, BROKEN 제외). 범위 밖 줄은 칸 제한 그대로.
 *   관리 목록은 영업 계열(+임원 보기만) — 내가 담당인 건은 범위와 무관하게 싣고(쓰기 후보 역할만 — security N1), 메모는 고칠 수 있는 사람에게만(F11).
 * ⚠️ 사번은 X-Emp-No 자기신고 — 범위 판정은 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class ExecHomeService {

    private static final Logger LOG = LoggerFactory.getLogger(ExecHomeService.class);
    public static final String ACT_CASES = "EXEC_HOME_LIST";
    public static final String ACT_CASES_ROW = "EXEC_HOME_ROW";
    public static final String ACT_EVENTS = "EXEC_EVENTS_LIST";
    public static final String ACT_EVENTS_ROW = "EXEC_EVENTS_ROW";
    /** 12-13 부장·본부장 공유 목록의 감사 요약 TASK_CD(12자, 20자 안) — 실제 받은 줄이 자기 범위보다 넓다는 표시. */
    static final String SCOPE_SHARED = "SCOPE_SHARED";
    static final int CASE_CAP = 100;
    /** 시험용으로 낮출 수 있는 건 상한(같은 패키지의 시험만 바꾸고 끝나면 CASE_CAP 으로 되돌린다). 운영 코드는 바꾸지 않는다. */
    static volatile int caseCap = CASE_CAP;
    static final String DENY = "이 화면을 볼 권한이 없습니다.";
    static final String BASIS_NOTICE = "notice", BASIS_EXPIRY = "expiry";
    private static final String LV_DEPT = "DEPT";

    /** 응답 본문 + 감사할 건({건 번호, 상태}) + 요약 줄 TASK_CD(SCOPE_{kind}). */
    public static final class Result {
        public final Map<String, Object> body;
        public final List<String[]> audited;
        public final String scopeTag;

        Result(Map<String, Object> body, List<String[]> audited, String scopeTag) {
            this.body = body;
            this.audited = audited;
            this.scopeTag = scopeTag;
        }

        public int rowCount() {
            Object r = body.get("rows");
            return r instanceof List ? ((List<?>) r).size() : 0;
        }
    }

    /** 건 하나의 판정 모음(두 API 공통). */
    static final class Snap {
        final BidPrep p;
        final Map<String, String> states;
        final String caseStatus;
        final List<String> names;
        final Map<String, String> marks;
        final Map<String, String> dates = new HashMap<String, String>();
        final Set<String> tbd = new HashSet<String>();
        final Map<String, String> holds = new HashMap<String, String>();
        final Set<String> emps = new HashSet<String>();                  // 활성 담당 사번(응답에 싣지 않는다 — canEdit 판정용)
        final Map<String, String> planSaved = new HashMap<String, String>();   // 행사 → plan 현재 개정 저장 시각(수정일자)
        final Map<String, Integer> planRev = new HashMap<String, Integer>();   // 행사 → plan 현재 개정 번호(없으면 0 — 이사회 옛 자료 날짜도 0)
        boolean proposalDue;   // 제안서 작성기한(PROPOSAL)이 적혀 있음

        Snap(BidPrep p, Map<String, String> states, String caseStatus, List<String> names, Map<String, String> marks) {
            this.p = p;
            this.states = states;
            this.caseStatus = caseStatus;
            this.names = names;
            this.marks = marks;
        }

        /** 대상 아님(NA) 단계를 뺀 행사 날짜. */
        Map<String, String> liveDates() {
            Map<String, String> m = new HashMap<String, String>();
            for (Map.Entry<String, String> e : dates.entrySet()) {
                if (!PrepSteps.NA.equals(states.get(e.getKey()))) { m.put(e.getKey(), e.getValue()); }
            }
            return m;
        }
    }

    private static final class Pick {
        final List<BidPrep> cases;
        final boolean truncated;
        final Set<String> extra;   // 범위(inReach) 밖인데 extra 로 실린 건
        Pick(List<BidPrep> cases, boolean truncated, Set<String> extra) { this.cases = cases; this.truncated = truncated; this.extra = extra; }
    }

    /**
     * 진행률(16단계) 의 제안서 작성 4단계 사실 — 건마다 묻지 않고 한 번에 읽는다. 질의 하나가 실패하면 그 사실만 빈 값(= 끝나지 않음)으로 두고 500 을 내지 않는다.
     * 확정본(ProposalFinals — 디자이너 또는 담당 영업 최종완료) 작업 유무로 근사한다(상세는 그 폴더의 파일 1개 이상 — 폴더가 비면 어긋날 수 있다).
     */
    static final class Facts {
        Set<String> designFinal = Collections.emptySet();
        Map<String, PrepDocCount> docs = Collections.emptyMap();
        Map<String, Integer> appr = Collections.emptyMap();
        Map<String, EventSched> sched = Collections.emptyMap();

        boolean writeOk(String bid) {
            return Prep4Stages.writeOk(designFinal.contains(bid), docs.get(bid));   // 판정 본문은 Prep4Stages 한 곳(12-15)
        }

        boolean apprOk(String bid) {
            return Prep4Stages.apprOk(appr.get(bid));
        }

        /** 발표 날짜(plan)·시각·장소가 모두 있다. */
        boolean ptOk(String bid, String ptDate) {
            return Prep4Stages.ptOk(ptDate, sched.get(EventSchedReader.key(bid, EventSchedules.PT)));
        }
    }

    private Facts facts() {
        Facts f = new Facts();
        try {
            f.designFinal = ProposalFinals.confirmedCases(board);   // NEXT 196
        } catch (RuntimeException e) {
            LOG.warn("진행률: 확정본 사실을 읽지 못했다(그 사실만 끝나지 않음으로 센다): cause={}", e.getClass().getSimpleName());
        }
        try {
            Map<String, PrepDocCount> m = new HashMap<String, PrepDocCount>();
            for (PrepDocCount c : docMapper.selectDocCounts()) { m.put(c.getBidCaseId(), c); }
            f.docs = m;
        } catch (RuntimeException e) {
            LOG.warn("진행률: 제출서류 사실을 읽지 못했다(그 사실만 끝나지 않음으로 센다): cause={}", e.getClass().getSimpleName());
        }
        try {
            Map<String, Integer> m = new HashMap<String, Integer>();
            for (PrepCaseAgg a : preps.selectValidAttachCountsByTask("PROP_APPR")) { m.put(a.getBidCaseId(), Integer.valueOf(a.getCnt())); }
            f.appr = m;
        } catch (RuntimeException e) {
            LOG.warn("진행률: 품의 자료 사실을 읽지 못했다(그 사실만 끝나지 않음으로 센다): cause={}", e.getClass().getSimpleName());
        }
        try {
            f.sched = reader.currentAll();
        } catch (RuntimeException e) {
            LOG.warn("진행률: 발표 시각·장소 사실을 읽지 못했다(그 사실만 끝나지 않음으로 센다): cause={}", e.getClass().getSimpleName());
        }
        return f;
    }

    private final PrepMapper preps;
    private final PrepBoardMapper board;
    private final PrepPlanMapper plans;
    private final ExtCheckMapper extChecks;
    private final OrgUnitMapper units;
    private final PrepService prep;
    private final PrepStageService stageSvc;
    private final BidAssignmentService assignments;
    private final EventSchedReader reader;
    private final ItAssignMapper itItems;
    private final PrepDocMapper docMapper;
    private final PrepLostFinishService lostFinish;   // 12-14 — 주요 일정 협약식 줄의 lost_finished
    private final NoticeRoundService rounds;   // 12-16 공고 상태 기록 담당 마감(제출 마감 병합)
    private final PtOwnerMapper ptOwners;      // 12-20 PT 담당자 이름('비고') — 읽기만, 권한 판정에 쓰지 않는다

    public ExecHomeService(PrepMapper preps, PrepBoardMapper board, PrepPlanMapper plans, ExtCheckMapper extChecks,
                           OrgUnitMapper units, PrepService prep, PrepStageService stageSvc, BidAssignmentService assignments,
                           EventSchedReader reader, ItAssignMapper itItems, PrepDocMapper docMapper, PrepLostFinishService lostFinish,
                           NoticeRoundService rounds, PtOwnerMapper ptOwners) {
        this.ptOwners = ptOwners;
        this.rounds = rounds;
        this.lostFinish = lostFinish;
        this.itItems = itItems;
        this.docMapper = docMapper;
        this.preps = preps;
        this.board = board;
        this.plans = plans;
        this.extChecks = extChecks;
        this.units = units;
        this.prep = prep;
        this.stageSvc = stageSvc;
        this.assignments = assignments;
        this.reader = reader;
    }

    // ── 기관별 진행 ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Result cases(SysUser me) {
        requireViewer(me);
        String today = Times.todayKst();
        OrgScope.Reach reach = assignments.reach(me);
        Map<String, Map<String, String>> marks = marksByCase();
        Pick pick = pick(reach, marks, Collections.<String>emptySet(), false);   // 기관별 일정은 넓히지 않는다
        List<Snap> snaps = snaps(pick.cases, marks);
        Map<String, String> notice = noticeDeadlines();
        Map<String, String> record = rounds.recordEndByInstitution();
        Map<String, String> manual = SubmitDue.manualByCase(plans);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        List<String[]> audited = new ArrayList<String[]>();
        Facts facts = facts();   // 진행률 16단계 기준의 제안서 작성 4단계 사실 — 질의 4회(건마다 묻지 않는다)
        for (Snap s : snaps) {
            BidPrep p = s.p;
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("bid_case_id", p.getBidCaseId());
            m.put("institution_id", p.getInstitutionId());
            m.put("institution_name", p.getInstitutionName());
            m.put("bid_subject_name", BidSubjects.label(p));
            m.put("assignee_names", s.names);
            boolean propStarted = s.proposalDue;   // 제안서 1단계 완료 = 작성기한만(12-15 사용자: 작성 담당자 배정은 선택)
            m.put("step_cd", PrepSteps.currentStep(s.states, propStarted));   // 없으면 null
            // 12-12 — 기관 상세와 같은 16단계 기준(대상 아님도 끝난 단계, 분모 16 고정). 키 이름은 그대로.
            int[] g = PrepSteps.detailProgress(s.states, propStarted, facts.writeOk(p.getBidCaseId()),
                    facts.apprOk(p.getBidCaseId()), facts.ptOk(p.getBidCaseId(), s.dates.get(EventSchedules.PT)));
            m.put("steps_done", g[0]);
            m.put("steps_applicable", g[1]);
            m.put("pct", PrepSteps.pct(g[0], g[1]));
            String[] nx = PrepStage5.ST_DROPPED.equals(s.caseStatus) ? null : EventSchedules.nextEvent(s.liveDates(), today);
            Map<String, Object> next = null;
            if (nx != null) {
                next = new LinkedHashMap<String, Object>();
                next.put("event_cd", nx[0]);
                next.put("date", nx[1]);
            }
            m.put("next_event", next);
            SubmitDue sd = SubmitDue.of(p.getBidSubjectCd(), notice.get(p.getInstitutionId()),
                    SubmitDue.recordFor(p.getStateCd(), record.get(p.getInstitutionId())), manual.get(p.getBidCaseId()));
            String exp = p.getContractEnd() == null || p.getContractEnd().trim().isEmpty() ? null : p.getContractEnd().trim();
            Map<String, Object> due = new LinkedHashMap<String, Object>();
            due.put("date", sd != null ? sd.date : exp);
            due.put("basis", sd != null ? sd.basis : exp != null ? BASIS_EXPIRY : null);
            due.put("done", "DONE".equals(s.marks.get(PrepSteps.PROPOSAL_SUBMIT)));
            m.put("submit_deadline", due);
            m.put("case_status", s.caseStatus);
            m.put("completed", EventSchedules.completed(s.caseStatus));
            rows.add(m);
            if (PrepBoardService.AUDIT_ROW_STATES.contains(p.getStateCd())) {
                audited.add(new String[]{p.getBidCaseId(), p.getStateCd()});
            }
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("as_of", Times.nowIso());
        out.put("today", today);
        out.put("scope", scopeOf(reach));
        out.put("truncated", pick.truncated);
        out.put("rows", rows);
        return new Result(out, audited, scopeTag(reach));
    }

    // ── 행사표(임원) · 행사 일정 관리(영업) ───────────────────────────

    @Transactional(readOnly = true)
    public Result events(SysUser me, String fromRaw, String toRaw) {
        requireViewer(me);   // 403 이 400 보다 먼저
        return buildEvents(me, fromRaw, toRaw, false);
    }

    /**
     * '행사별 일정' 통합 목록(NEXT 151 ②, 사용자 12-08) — 영업팀원·팀장·부장·대표·본부장 한 API. 그 밖 403.
     * 줄 = 범위 ∪ 부장의 '내 부서 참석' 행사(칸 제한 줄, in_scope=false) ∪ 내가 담당인 건(쓰기 후보 역할만 — N1).
     * 줄마다 can_edit(통째 저장)·can_edit_date·attend_field·can_edit_my_attend(대표·본부장 내 칸)·my_attend·modified_on.
     */
    @Transactional(readOnly = true)
    public Result manageEvents(SysUser me, String fromRaw, String toRaw) {
        if (!EventSchedules.manageViewer(me)) { throw new ApiException(403, DENY); }
        return buildEvents(me, fromRaw, toRaw, true);
    }

    private Result buildEvents(SysUser me, String fromRaw, String toRaw, boolean manage) {
        String today = Times.todayKst();
        String[] range = EventSchedules.range(fromRaw, toRaw, today);
        OrgScope.Reach reach = assignments.reach(me);
        Map<String, Map<String, String>> marks = marksByCase();
        Map<String, EventSched> sched = reader.currentAll();
        List<OrgUnit> enabled = units.selectEnabled();
        Map<String, String> unitNames = new HashMap<String, String>();
        Set<String> deptUnits = new HashSet<String>();
        for (OrgUnit u : enabled) {
            unitNames.put(u.getUnitCd(), u.getUnitName());
            if (LV_DEPT.equals(u.getUnitLevel())) { deptUnits.add(u.getUnitCd()); }
        }
        String myDept = myDept(me, reach);
        boolean shared = EventSchedules.sharedEventViewer(me, reach);   // 12-13 부장·본부장 = 대표와 같은 목록(범위 밖 줄은 칸 제한)
        String myField = EventSchedules.myAttendField(me);   // 12-08 대표 CEO · 본부장 EXEC_HEAD · 12-12 영업부장 DEPT_HEAD · 그 밖 null(서버 직위 판정)
        boolean deptHead = EventSchedules.FIELD_DEPT_HEAD.equals(myField);
        boolean myDeptOk = myDept != null && deptUnits.contains(myDept);   // saveMyAttend 와 같은 판정(사용 중인 DEPT 단위)
        // N1(security 12-07): 남은 배정 건 경로는 쓰기 후보 역할(영업팀·팀장·부장)에게만 — 본부장·대표는 범위 밖 남은 배정 건을 보지 않는다.
        Set<String> mine = manage && EventSchedules.mayWriteRole(me) ? myAssigned(me) : Collections.<String>emptySet();
        Set<String> extra = new HashSet<String>(attendExtra(me, reach, myDept, sched));   // 12-08 통합: 관리 목록에도 부장 참석 줄
        extra.addAll(mine);
        // security F1(12-13): 조직 꺼짐(deptCds==null)이면 inReach 가 모두 true — 쓰기 후보 역할·대표가 아닌 공유 열람자(IT 부장·본부장)는 모든 건을 칸 제한으로(fail-closed)
        boolean closed = shared && reach.deptCds == null && !EventSchedules.mayWriteRole(me) && !OrgScope.isCeo(me);
        Pick pick = pick(reach, marks, extra, shared, closed);
        List<Snap> snaps = snaps(pick.cases, marks);
        Map<String, List<String>> ptNames = ptOwnerNames(pick.cases);   // 12-20 '비고' — 실패면 null(그 칸만 비움)
        Map<String, Set<String>> reminds = manage ? reader.remindsSince(range[0]) : Collections.<String, Set<String>>emptyMap();
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        List<String[]> audited = new ArrayList<String[]>();
        Set<String> seen = new HashSet<String>();
        Set<String> lostFinishedIds = manage ? lostFinish.finishedCaseIds() : Collections.<String>emptySet();
        for (Snap s : snaps) {
            BidPrep p = s.p;
            String bid = p.getBidCaseId();
            boolean outside = pick.extra.contains(bid);
            boolean limited = outside && !mine.contains(bid);                       // 범위 밖 참석 줄(F6) — 내가 담당인 건은 칸 제한 없음
            boolean mayEdit = manage && EventSchedules.canEdit(me, reach, !outside, s.emps);
            boolean caseOpen = PrepBoardService.CHECK_STATES.contains(p.getStateCd()) && !PrepStage5.isFinal(s.marks);
            boolean editableNow = mayEdit && caseOpen;
            for (String ev : EventSchedules.EVENTS) {
                if (PrepSteps.NA.equals(s.states.get(ev)) || EventSchedules.nonTargetMark(ev, s.marks.get(ev))) { continue; }
                String date = s.dates.get(ev);
                boolean tbd = s.tbd.contains(ev);
                if (date == null) {
                    if (!EventSchedules.undatedVisible(ev, s.holds.get(ev), tbd)) { continue; }
                } else if (date.compareTo(range[0]) < 0 || date.compareTo(range[1]) > 0) {
                    continue;
                }
                EventSched es = sched.get(EventSchedReader.key(bid, ev));
                String ceo = attendOf(es == null ? null : es.getAttendCeoCd());
                String exec = attendOf(es == null ? null : es.getAttendExecCd());
                String dept = attendOf(es == null ? null : es.getAttendDeptCd());
                List<String> deptCds = es == null ? Collections.<String>emptyList() : EventSchedules.splitCds(es.getAttendDeptCds());
                if (limited && !shared && (myDept == null || !EventSchedules.ATTEND.equals(dept) || !deptCds.contains(myDept))) { continue; }
                String st = EventSchedules.eventStatus(date, tbd, today, s.caseStatus);
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("bid_case_id", bid);
                m.put("institution_id", limited ? null : p.getInstitutionId());
                m.put("institution_name", p.getInstitutionName());
                m.put("assignee_names", limited ? Collections.<String>emptyList() : s.names);
                // 12-20 PT 줄 '비고' = PT 담당자 이름. 칸 제한 줄·다른 행사는 빈 목록(담당 이름과 같은 가림)
                m.put("pt_owner_names", limited || ptNames == null || !EventSchedules.PT.equals(ev) || !ptNames.containsKey(bid)
                        ? Collections.<String>emptyList() : ptNames.get(bid));
                m.put("event_cd", ev);
                m.put("plan_date", date);
                m.put("tbd", tbd);
                m.put("start_time", es == null ? null : es.getStartTime());
                m.put("place", es == null ? null : es.getPlace());
                m.put("attendees_state", EventSchedules.ATTEND_UNSET);                  // ① 호환 — 폐기 예정(사용자 12-07: 개인별 참석자 없음)
                m.put("attendees", Collections.<Map<String, Object>>emptyList());       // ① 호환 — 폐기 예정
                m.put("attend_ceo", ceo);
                m.put("attend_exec_head", exec);
                m.put("attend_dept_head", dept);
                m.put("attend_dept_names", namesOf(deptCds, unitNames));
                m.put("my_attend", EventSchedules.myAttend(me, ceo, exec, dept, deptCds, myDept));
                m.put("modified_on", EventSchedules.modifiedOn(es == null ? null : es.getSavedAt(), s.planSaved.get(ev)));
                m.put("event_status", st);
                m.put("remind", manage && !limited ? remindOf(reminds, bid, ev, date) : null);
                m.put("case_status", s.caseStatus);
                m.put("in_scope", !limited);
                if (manage) {
                    // 칸 제한 줄(limited)에는 저장용 개정 번호·부서 코드를 싣지 않는다(security 12-08)
                    m.put("base_rev", limited ? null : (es == null ? 0 : es.getRevNo()));
                    m.put("plan_base_rev", limited ? null : (s.planRev.containsKey(ev) ? s.planRev.get(ev).intValue() : 0));   // ④ 날짜 저장 낙관적 잠금
                    m.put("attend_dept_cds", limited ? Collections.<String>emptyList() : deptCds);
                    m.put("memo", mayEdit && es != null ? es.getMemo() : null);   // F11 — 고칠 수 있는 사람에게만
                    m.put("can_edit", editableNow);
                    m.put("can_edit_date", editableNow && !EventScheduleService.boardDateDenied(ev, me, s.emps));   // 이사회 날짜는 담당만(S1)
                    m.put("lost_finished", EventSchedules.CEREMONY.equals(ev) && lostFinishedIds.contains(bid));   // 12-14 — 탈락 마무리 건의 협약식 줄(저장은 409 LOST_FINISHED)
                    m.put("attend_field", myField);   // 12-08 — 내 참석 칸(CEO·EXEC_HEAD·DEPT_HEAD·null)
                    // 사용자 12-08 — 끝난 건·지난 행사도 내 참석은 고친다(saveMyAttend 와 같은 판정: 상태·대상 아님)
                    // 12-12 부장 = 통째 저장 범위(mayEdit, 끝난 건 여부 무관) 또는 범위 밖이지만 내 부서가 참석 목록에 있는 줄(빼기)
                    boolean ownOk = deptHead
                            ? myDeptOk && (mayEdit || shared || EventSchedules.deptAttendListed(reach, myDept, dept, deptCds))
                            : myField != null && (!outside || shared);   // 12-13 본부장도 보이는 모든 행사에서 내 칸
                    m.put("can_edit_my_attend", ownOk && PrepBoardService.CHECK_STATES.contains(p.getStateCd()));
                }
                rows.add(m);
                if (seen.add(bid) && PrepBoardService.AUDIT_ROW_STATES.contains(p.getStateCd())) {
                    audited.add(new String[]{bid, p.getStateCd()});
                }
            }
        }
        Collections.sort(rows, EVENT_ORDER);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("as_of", Times.nowIso());
        out.put("today", today);
        out.put("from", range[0]);
        out.put("to", range[1]);
        out.put("scope", scopeOf(reach));
        out.put("truncated", pick.truncated);
        if (manage) { out.put("dept_options", deptOptions(enabled)); }
        if (manage) { out.put("shared_view", shared); }   // 12-13 — 화면 표시용(값 없음)
        out.put("pt_owner_state", ptNames == null ? "unknown" : "ok");   // 12-20
        out.put("rows", rows);
        return new Result(out, audited, shared && reach.kind != OrgScope.Kind.ALL ? SCOPE_SHARED : scopeTag(reach));
    }

    /** 건별 활성 PT 담당자 이름(추가 순) — 한 번 읽는다. 읽기 실패(122 미적용 등)는 null(목록은 뜨고 비고만 빈다). */
    private Map<String, List<String>> ptOwnerNames(List<BidPrep> cases) {
        Set<String> ids = new HashSet<String>();
        for (BidPrep p : cases) { ids.add(p.getBidCaseId()); }
        Map<String, List<String>> out = new HashMap<String, List<String>>();
        if (ids.isEmpty()) { return out; }
        try {
            for (PrepBoardRef r : ptOwners.selectActiveAll()) {
                if (!ids.contains(r.getBidCaseId()) || r.getName() == null) { continue; }
                List<String> l = out.get(r.getBidCaseId());
                if (l == null) { l = new ArrayList<String>(); out.put(r.getBidCaseId(), l); }
                l.add(r.getName());
            }
        } catch (RuntimeException e) {
            LOG.warn("주요 일정: PT 담당자를 읽지 못했다(비고만 비움): cause={}", e.getClass().getSimpleName());
            return null;
        }
        return out;
    }

    /** 날짜 오름차순(없음은 맨 뒤) → 기관 이름 → 행사 순서. 화면이 다시 정렬할 수 있다. */
    static final Comparator<Map<String, Object>> EVENT_ORDER = new Comparator<Map<String, Object>>() {
        @Override
        public int compare(Map<String, Object> a, Map<String, Object> b) {
            String da = (String) a.get("plan_date"), db = (String) b.get("plan_date");
            if (da == null && db != null) { return 1; }
            if (da != null && db == null) { return -1; }
            if (da != null) {
                int c = da.compareTo(db);
                if (c != 0) { return c; }
            }
            int c = String.valueOf(a.get("institution_name")).compareTo(String.valueOf(b.get("institution_name")));
            if (c != 0) { return c; }
            return EventSchedules.EVENTS.indexOf(a.get("event_cd")) - EventSchedules.EVENTS.indexOf(b.get("event_cd"));
        }
    };

    // ── 공통 ───────────────────────────────────────────────────────

    private static void requireViewer(SysUser me) {
        if (!EventSchedules.execViewer(me)) { throw new ApiException(403, DENY); }
    }

    private static String attendOf(String v) { return v == null ? EventSchedules.ATTEND_UNSET : v; }

    /** 영업부장의 부서 — 켜짐 DEPT 범위의 그 부서, 아니면 사람의 소속(꺼짐 ALL — 추측: 영업부장은 DEPT 단위에 소속, L01_org_users.sql:15·27). 그 밖 null. */
    static String myDept(SysUser me, OrgScope.Reach reach) {
        if (!EventSchedules.deptHeadRole(me)) { return null; }
        if (reach != null && reach.kind == OrgScope.Kind.DEPT && reach.deptCds != null && reach.deptCds.size() == 1) {
            return reach.deptCds.iterator().next();
        }
        return me.getOrgUnitCd();
    }

    /** 영업부장(켜짐·DEPT)의 범위 밖 참석 건 — 부장 칸 ATTEND 이고 내 부서가 목록에 있는 행사의 건. 그 밖 빈 집합(F6: 목표 건 거르기는 pick 이 먼저 한다). */
    private static Set<String> attendExtra(SysUser me, OrgScope.Reach reach, String myDept, Map<String, EventSched> sched) {
        if (myDept == null || reach == null || reach.kind != OrgScope.Kind.DEPT || reach.mode != OrgScope.Mode.ON) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<String>();
        for (EventSched s : sched.values()) {
            if (EventSchedules.isEventStep(s.getEventCd())   // 숨긴 옛 행사(RATE_PRE) 기록은 범위를 넓히지 않는다
                    && EventSchedules.ATTEND.equals(s.getAttendDeptCd()) &&EventSchedules.splitCds(s.getAttendDeptCds()).contains(myDept)) {
                out.add(s.getBidCaseId());
            }
        }
        return out;
    }

    /** 내가 활성 담당인 건 — 관리 목록은 범위(BROKEN 등)와 무관하게 내 건을 싣는다(쓰기 후보 역할만 부른다 — N1). */
    private Set<String> myAssigned(SysUser me) {
        Set<String> out = new HashSet<String>();
        for (PrepBoardRef a : board.selectActiveAssignees()) {
            if (me.getEmpNo().equals(a.getEmpNo())) { out.add(a.getBidCaseId()); }
        }
        return out;
    }

    private static List<String> namesOf(List<String> cds, Map<String, String> unitNames) {
        List<String> out = new ArrayList<String>();
        for (String c : cds) {
            String n = unitNames.get(c);
            if (n != null) { out.add(n); }   // 사용 중이 아닌 부서는 이름을 내지 않는다
        }
        return out;
    }

    private static Map<String, Object> remindOf(Map<String, Set<String>> reminds, String bid, String ev, String date) {
        if (date == null) { return null; }
        Set<String> st = reminds.get(EventSchedReader.key(bid, ev) + "|" + date);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("d7_sent", st != null && st.contains(EventSchedules.REMIND_D7));
        m.put("d3_sent", st != null && st.contains(EventSchedules.REMIND_D3));
        return m;
    }

    private static List<Map<String, Object>> deptOptions(List<OrgUnit> enabled) {
        List<OrgUnit> ds = new ArrayList<OrgUnit>();
        for (OrgUnit u : enabled) {
            if (LV_DEPT.equals(u.getUnitLevel())) { ds.add(u); }
        }
        Collections.sort(ds, new Comparator<OrgUnit>() {
            @Override
            public int compare(OrgUnit a, OrgUnit b) { return a.getSortNo() - b.getSortNo(); }
        });
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (OrgUnit u : ds) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("dept_cd", u.getUnitCd());
            m.put("dept_name", u.getUnitName());
            out.add(m);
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

    /** 범위 안 목표 건 + extra(범위 밖이어도 실을 건). CANCELLED 제외, 진행 건은 목표 건마다 최근 1건. CASE_CAP 을 넘으면 잘라 truncated. */
    /** all=true(12-13 부장·본부장 공유 목록)면 범위 밖 목표 건도 전부 extra 로 싣는다 — 대표와 같은 줄 집합·같은 CASE_CAP. */
    private Pick pick(OrgScope.Reach reach, Map<String, Map<String, String>> marks, Set<String> extra, boolean all) {
        return pick(reach, marks, extra, all, false);
    }

    /** failClosed=true(security F1): 범위 판정을 건너뛰고 모든 건을 범위 밖(칸 제한)으로 친다. */
    private Pick pick(OrgScope.Reach reach, Map<String, Map<String, String>> marks, Set<String> extra, boolean all, boolean failClosed) {
        Map<String, String> caseDepts = reach.deptCds == null ? null : assignments.caseDepts();
        Map<String, Integer> targetOf = PrepService.targetIndex(preps.selectLinkedTargets());
        Set<String> activeKeys = new HashSet<String>();
        List<BidPrep> inList = new ArrayList<BidPrep>();
        List<BidPrep> exList = new ArrayList<BidPrep>();
        boolean truncated = false;
        final int cap = caseCap;
        for (BidPrep p : preps.selectList()) {   // CONFIRMED_AT DESC, GOAL 만(PrepMapper.xml:27)
            if (!WatchGate.isGoal(p) || PrepService.CANCELLED.equals(p.getStateCd())) { continue; }   // F6 — 목표 건 거르기가 extra 보다 먼저
            Map<String, String> mk = marks.containsKey(p.getBidCaseId()) ? marks.get(p.getBidCaseId()) : Collections.<String, String>emptyMap();
            if (!PrepStage5.isFinal(mk) && !activeKeys.add(PrepBoardService.rowKey(p, targetOf))) { continue; }
            boolean in = !failClosed && assignments.inReach(p, reach, caseDepts);
            boolean ex = !in && (all || extra.contains(p.getBidCaseId()));
            if (!in && !ex) { continue; }
            if (in) {
                if (inList.size() >= cap) { truncated = true; break; }   // 범위 안 건이 상한을 넘으면 잘린다(범위 밖 건은 자리가 없다)
                inList.add(p);
            } else {
                exList.add(p);
            }
        }
        // security F6(12-13): 범위 안 건을 먼저 담고 CASE_CAP 은 남는 자리만큼 범위 밖 건에 적용 — 자기 부서 건이 범위 밖 건에 밀리지 않는다
        Set<String> extraIn = new HashSet<String>();
        List<BidPrep> out = new ArrayList<BidPrep>(inList);
        for (BidPrep p : exList) {
            if (out.size() >= cap) { truncated = true; break; }
            out.add(p);
            extraIn.add(p.getBidCaseId());
        }
        return new Pick(out, truncated, extraIn);
    }

    private List<Snap> snaps(List<BidPrep> cases, Map<String, Map<String, String>> marks) {
        Set<String> ids = new HashSet<String>();
        for (BidPrep p : cases) { ids.add(p.getBidCaseId()); }
        Map<String, List<BidPrepTask>> tasks = new HashMap<String, List<BidPrepTask>>();
        if (!ids.isEmpty()) {
            for (BidPrepTask t : board.selectAllTasks()) {
                if (!ids.contains(t.getBidCaseId())) { continue; }
                List<BidPrepTask> l = tasks.get(t.getBidCaseId());
                if (l == null) { l = new ArrayList<BidPrepTask>(); tasks.put(t.getBidCaseId(), l); }
                l.add(t);
            }
        }
        Map<String, List<String>> names = new HashMap<String, List<String>>();
        Map<String, Set<String>> emps = new HashMap<String, Set<String>>();
        Map<String, Map<String, PrepPlanDate>> planOf = new HashMap<String, Map<String, PrepPlanDate>>();
        if (!ids.isEmpty()) {
            for (PrepBoardRef a : board.selectActiveAssignees()) {
                if (!ids.contains(a.getBidCaseId())) { continue; }
                Set<String> es = emps.get(a.getBidCaseId());
                if (es == null) { es = new HashSet<String>(); emps.put(a.getBidCaseId(), es); }
                if (a.getEmpNo() != null) { es.add(a.getEmpNo()); }
                if (a.getName() == null) { continue; }
                List<String> l = names.get(a.getBidCaseId());
                if (l == null) { l = new ArrayList<String>(); names.put(a.getBidCaseId(), l); }
                l.add(a.getName());
            }
            for (PrepPlanDate d : plans.selectCurrentAll()) {
                if (!ids.contains(d.getBidCaseId())) { continue; }
                Map<String, PrepPlanDate> m = planOf.get(d.getBidCaseId());
                if (m == null) { m = new HashMap<String, PrepPlanDate>(); planOf.put(d.getBidCaseId(), m); }
                m.put(d.getStepCd(), d);
            }
        }
        List<Snap> out = new ArrayList<Snap>();
        for (BidPrep p : cases) {
            String bid = p.getBidCaseId();
            Map<String, String> mk = marks.containsKey(bid) ? marks.get(bid) : Collections.<String, String>emptyMap();
            List<BidPrepTask> ts = tasks.containsKey(bid) ? tasks.get(bid) : Collections.<BidPrepTask>emptyList();
            Map<String, String> tst = ts.isEmpty() ? Collections.<String, String>emptyMap() : prep.boardTaskStates(p, ts);
            Map<String, PrepSteps.Task> tk = new HashMap<String, PrepSteps.Task>();
            for (BidPrepTask t : ts) {
                String st = tst.get(t.getTaskCd());
                if (st != null) { tk.put(t.getTaskCd(), new PrepSteps.Task(t.getKindCd(), st)); }
            }
            Map<String, String> states = new LinkedHashMap<String, String>(PrepSteps.states(p.getStateCd(), mk, tk));
            Snap s = new Snap(p, states, PrepStage5.status(p.getStateCd(), p.getOpenedAt(), mk),
                    names.containsKey(bid) ? names.get(bid) : Collections.<String>emptyList(), mk);
            if (emps.containsKey(bid)) { s.emps.addAll(emps.get(bid)); }
            Map<String, Object> sv = stageSvc.stagesView(bid, p.getStateCd(), p.getConfirmedAt(), false, false);   // 읽기만(상세와 같은 판정)
            for (String step : EventSchedules.STAGE_EVENTS) {
                Object o = sv.get(step);
                if (!(o instanceof Map)) { continue; }
                Map<?, ?> v = (Map<?, ?>) o;
                Object st = v.get("state");
                if (st instanceof String) { states.put(step, (String) st); }
                Object h = v.get("hold_cd");
                if (h instanceof String) { s.holds.put(step, (String) h); }
                Object mt = v.get("meeting");   // 위원회·이사회만 — 대상 아님이면 date null(PrepMeetingDates.resolve)
                if (mt instanceof Map) {
                    Object d = ((Map<?, ?>) mt).get("date");
                    String y = EventSchedules.ymd(d == null ? null : String.valueOf(d));
                    if (y != null) { s.dates.put(step, y); }
                    if (Boolean.TRUE.equals(((Map<?, ?>) mt).get("tbd"))) { s.tbd.add(step); }
                }
            }
            Map<String, PrepPlanDate> pl = planOf.containsKey(bid) ? planOf.get(bid) : Collections.<String, PrepPlanDate>emptyMap();
            for (String step : new String[]{EventSchedules.PT, EventSchedules.CEREMONY}) {   // PT·협약식 = EVENT
                PrepPlanDate d = pl.get(step);
                String y = d == null ? null : EventSchedules.ymd(d.getPlanDate());
                if (y != null) { s.dates.put(step, y); }
            }
            PrepPlanDate pp = pl.get("PROPOSAL");
            s.proposalDue = pp != null && pp.getPlanDate() != null;
            for (String ev : EventSchedules.EVENTS) {
                PrepPlanDate d = pl.get(ev);
                if (d != null && d.getSavedAt() != null) { s.planSaved.put(ev, d.getSavedAt()); }
                if (d != null) { s.planRev.put(ev, Integer.valueOf(d.getRevNo())); }
            }
            out.add(s);
        }
        return out;
    }

    private Map<String, Object> scopeOf(OrgScope.Reach r) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("kind", r.kind.name());
        m.put("all", r.deptCds == null);
        List<String> deptNames = new ArrayList<String>();
        if (r.deptCds != null && !r.deptCds.isEmpty()) {
            for (OrgUnit u : units.selectEnabled()) {
                if (r.deptCds.contains(u.getUnitCd())) { deptNames.add(u.getUnitName()); }
            }
        }
        m.put("dept_names", deptNames);
        return m;
    }

    static String scopeTag(OrgScope.Reach r) {
        return "SCOPE_" + r.kind.name();   // 최대 11자(SCOPE_MULTI) — TASK_CD 20자 안
    }

    /** 기관 → 공고 제출 마감일(PrepBoardService.noticeDeadlines 와 같은 규칙 — 그 메서드가 private 이라 복제). 형식이 틀린 값은 버린다. */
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
}
