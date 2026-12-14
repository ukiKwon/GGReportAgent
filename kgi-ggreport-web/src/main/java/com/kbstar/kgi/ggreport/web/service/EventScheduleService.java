package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidAssigneeView;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BoardMaterial;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.EventSchedIn;
import com.kbstar.kgi.ggreport.web.dto.EventAttendIn;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.EventScheduleMapper;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 행사 일정 한 건 저장(NEXT 151 ②, 094 · ④ 예정 날짜) — 시각·장소·참석(대표·본부장·부장+부서)·메모 + plan_base_rev 가 있으면 예정 날짜.
 * 날짜는 정본 BID_PREP_PLAN 에 PrepMeetingDates.append 로 쓴다(기관 상세 plan-dates 와 같은 개정·같은 사본 동기화) — 날짜만 바뀌면 BID_EVENT_SCHED 줄은 더하지 않는다.
 * 순서: ⓪ 임원·영업 밖 403(DB 없음) → ① 건 행 FOR UPDATE(첫 문장) → ② 건 없음·관심 건·권한 밖 403 → ③ 행사 코드 404 →
 * ④ 화면·버튼 400 UI_ID_REQUIRED → ⑤ 값 400 → ⑥ 상태 409 STATE_CHANGED → 끝난 건 409 CASE_CLOSED → 대상 아님 409 STAGE_NON_TARGET →
 * ⑥' 날짜가 바뀌면 이사회는 담당만 403 BOARD_DATE_ASSIGNEE_ONLY(S1) · PT·협약식 첫 날짜 409 FIRST_DATE_ELSEWHERE(S6) · 이사회 의결 결과가 있으면 409 RESULT_SET →
 * ⑦ 개정 409 STALE_EVENT → plan 개정 409 STALE_PLAN →
 * ⑧ 둘 다 같은 값이면 저장 없이 EVSCHED_SAME → ⑨ plan 개정(+이사회 사본)·SCHED_SET 감사 / 일정 INSERT(PK 중복도 409)·EVSCHED_SET 감사(같은 트랜잭션).
 * 팀장 확인 잠금(PrepLeadLock)의 예외 — 행사 일정은 잠그지 않는다(사용자 12-07·12-11). 결과 값(FACT_DATE·이사회 결과·자료)은 쓰지 않는다.
 * 상세 이력 = 개정 줄(누가·언제·화면·버튼·바뀐 칸·전후 값). 감사·접근 이력에는 값·이름을 넣지 않는다.
 * 쪽지는 없되(12-07), 잠긴 동안 일시·장소·날짜가 바뀌면 확인 결재자에게만 보낸다(12-11 — 12-07 '쪽지 없음'을 이 경우만 바꿈).
 * ⚠️ 사번은 X-Emp-No 자기신고 — 권한 검사는 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class EventScheduleService {

    public static final String ACT_SET = "EVSCHED_SET", ACT_SAME = "EVSCHED_SAME", ACT_LIST = "EVSCHED_LIST", ACT_LIST_ROW = "EVSCHED_ROW";
    /** 12-08 대표·본부장 '내 참석' 저장 감사(ACTION_CD 30자 안). */
    public static final String ACT_ATTEND = "EVSCHED_ATTEND", ACT_ATTEND_SAME = "EVSCHED_ATTEND_SAME";
    static final String DENY = "이 행사 일정을 고칠 권한이 없습니다.";
    static final String DENY_ATTEND = "이 행사의 참석 여부를 정할 권한이 없습니다.";
    private static final String LV_DEPT = "DEPT";

    /**
     * 이사회 날짜는 그 건의 활성 담당만 바꾼다(security S1 — 이사회 날짜는 자료 사본·MEETING 이력까지 쓰고, 이사회 자료 쓰기는 담당만·부장 불가가 확정 규칙).
     * 팀장·부장에게도 열려면(사용자 '나중에 변경 가능하게') 이 값을 false 로 바꾸면 끝이다 — 분기는 requireDateAllowed 한 곳뿐.
     * 시험(EventScheduleApiTest)은 이 상수를 직접 읽어 기대를 바꾼다 — 시험은 고칠 곳이 없다.
     */
    public static final boolean BOARD_DATE_ASSIGNEE_ONLY_RULE = true;
    /**
     * PT·협약식의 첫 날짜(plan 개정도 날짜도 없는 상태)는 기관 상세에서 먼저 정한다(security S6, 화면 규칙 '행에 날짜가 있어야 보임').
     * 이 화면에서 첫 날짜를 허용하려면 false 로 바꾼다 — 분기는 requireDateAllowed 한 곳뿐.
     */
    public static final boolean FIRST_DATE_ELSEWHERE_RULE = true;

    private final PrepMapper preps;
    private final BidAssignmentMapper assignMapper;
    private final BidAssignmentService assignments;
    private final EventScheduleMapper mapper;
    private final PrepBoardMapper board;
    private final PrepMeetingDates meetings;
    private final OrgUnitMapper units;
    private final PrepAudit audit;
    private final PrepLeadLock leadLock;
    private final PrepLostFinishService lostFinish;   // 12-14 — 탈락 마무리 건의 협약식 저장 차단

    public EventScheduleService(PrepMapper preps, BidAssignmentMapper assignMapper, BidAssignmentService assignments,
                                EventScheduleMapper mapper, PrepBoardMapper board, PrepMeetingDates meetings, OrgUnitMapper units, PrepAudit audit,
                                PrepLeadLock leadLock, PrepLostFinishService lostFinish) {
        this.leadLock = leadLock;
        this.lostFinish = lostFinish;
        this.preps = preps;
        this.assignMapper = assignMapper;
        this.assignments = assignments;
        this.mapper = mapper;
        this.board = board;
        this.meetings = meetings;
        this.units = units;
        this.audit = audit;
    }

    /** 감사 TASK_CD — 모르는 행사는 null(원문을 저장하지 않는다). 컨트롤러용. */
    public static String taskTag(String eventRaw) {
        String ev = EventSchedules.eventOf(eventRaw);
        return ev == null ? null : EventSchedules.auditTask(ev);
    }

    /** 12-11 기관 상세 제안발표(PT) 저장이 쓰는 행사 코드(EventSchedules 는 패키지 전용이라 컨트롤러용 공개 상수). */
    public static final String PT_EVENT = EventSchedules.PT;

    @Transactional
    public Map<String, Object> save(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String eventRaw, EventSchedIn in) {
        return saveInternal(me, actor, ui, bidCaseId, eventRaw, in, false, false);
    }

    /**
     * 12-11 기관 상세 4단계 '제안발표(PT)' 저장 — PT 고정, 참석·메모는 현재 개정 값 보존, 첫 날짜 허용(화면이 기관 상세).
     * 나머지 순서·권한·감사는 save 와 같다. 응답 event 에는 메모·참석 키를 싣지 않는다(기관 상세 계약, security 하-1).
     */
    @Transactional
    public Map<String, Object> savePresentation(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, EventSchedIn in) {
        return saveInternal(me, actor, ui, bidCaseId, EventSchedules.PT, in, true, false);
    }

    /** 12-11 기관 상세 '협약식' 저장이 쓰는 행사 코드(컨트롤러용 공개 상수). */
    public static final String CEREMONY_EVENT = EventSchedules.CEREMONY;

    /** 12-11 기관 상세 '협약식' 일시·장소 저장 — PT 와 같은 규칙(참석·메모 보존, 첫 날짜 허용, 응답에 메모·참석 없음). */
    @Transactional
    public Map<String, Object> saveCeremony(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, EventSchedIn in) {
        return saveInternal(me, actor, ui, bidCaseId, EventSchedules.CEREMONY, in, true, false);
    }

    /**
     * 12-14 기관 상세 세 단계(금리승인·출연금심의위원회·이사회) 개최 시작 시각 저장 — 시각만(날짜는 plan-dates).
     * 장소·참석·메모는 현재 개정 값 보존. 활성 담당만(403), 세 단계가 아니면 404. 이사회 결과 등록 뒤에도 서버는 허용(시각은 결과값이 아니다).
     */
    @Transactional
    public Map<String, Object> saveStageTime(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String eventRaw, EventSchedIn in) {
        return saveInternal(me, actor, ui, bidCaseId, eventRaw, in, true, true);
    }

    private Map<String, Object> saveInternal(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String eventRaw, EventSchedIn in, boolean detail, boolean stage) {
        if (!EventSchedules.mayWriteRole(me)) { throw new ApiException(403, DENY); }
        boolean wellFormed = bidCaseId != null && bidCaseId.matches("[A-Za-z0-9._-]{1,64}");
        String state = wellFormed ? preps.selectStateForUpdate(bidCaseId) : null;   // 이 트랜잭션의 첫 문장 — 앞에 일반 SELECT 를 넣지 말 것
        if (state == null) { throw new ApiException(403, DENY); }
        BidPrep p = preps.selectPrep(bidCaseId);
        if (p == null || !WatchGate.isGoal(p)) { throw new ApiException(403, DENY); }
        OrgScope.Reach reach = assignments.reach(me);
        Set<String> active = new HashSet<String>();
        for (BidAssigneeView a : assignMapper.selectActiveAssignees(bidCaseId)) { active.add(a.getEmpNo()); }
        if (!EventSchedules.canEdit(me, reach, assignments.inReach(p, reach, null), active)) { throw new ApiException(403, DENY); }
        String ev = EventSchedules.eventOf(eventRaw);
        if (ev == null) { throw ApiException.notFound("event not found"); }
        if (stage) {
            if (!EventSchedules.STAGE_EVENTS.contains(ev)) { throw ApiException.notFound("event not found"); }
            if (!active.contains(me.getEmpNo())) { throw new ApiException(403, DENY); }   // plan-dates 와 같은 범위 — 활성 담당만
        }
        if (ui == null || !ui.isValid()) {   // 결재 끝난 건의 쓰기 — 누가·어느 화면·어느 버튼(사용자 불변 규칙)
            throw EventSchedules.coded(400, "UI_ID_REQUIRED", "화면 식별 정보(X-Screen-Id·X-Button-Id)가 필요합니다.");
        }
        int baseRev = EventSchedules.requiredRevision(in);
        EventSchedules.DateIn dv = EventSchedules.validateDate(in, ev);   // plan_base_rev 없으면 날짜 그대로(옛 화면 호환)
        if (stage) { dv = EventSchedules.NO_DATE; }   // 12-14 시각 전용 — 날짜는 건드리지 않는다
        if (!PrepBoardService.CHECK_STATES.contains(state)) {
            throw EventSchedules.coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        if (EventSchedules.CEREMONY.equals(ev) && lostFinish.isFinished(bidCaseId)) {   // 12-14 — 건 행 잠금 뒤. 같은 값 저장도 막는다(입력 자체가 꺼져 있음)
            throw EventSchedules.coded(409, "LOST_FINISHED", PrepLostFinishService.CEREMONY_BLOCKED_MSG);
        }
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bidCaseId)) { marks.put(k.getColCd(), k.getMarkCd()); }
        if (PrepStage5.isFinal(marks)) { throw EventSchedules.coded(409, "CASE_CLOSED", "끝난 건은 행사 일정을 고칠 수 없습니다."); }
        requireEventTarget(bidCaseId, ev, marks);
        if (PrepSteps.BOARD.equals(ev)) { meetings.requireBoardNotInFlight(bidCaseId, false); }   // 12-15 — 결재 중이면 시각만 바꿔도 막는다(날짜 변경 여부와 무관)
        EventSched cur = mapper.selectCurrentOne(bidCaseId, ev);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != baseRev) { throw stale(); }
        if (detail) { in = EventSchedules.keepOthers(in, cur, stage); }   // validate 전에 — 참석·메모는 현재 값 유지
        Map<String, String> depts = deptNames();
        Set<String> selectableDepts = new HashSet<String>(depts.keySet());
        // 기존 개정의 비활성 부서는 유지할 수 있다. 다른 비활성 부서를 새로 지정할 수 없다.
        if (cur != null) { selectableDepts.addAll(EventSchedules.splitCds(cur.getAttendDeptCds())); }
        EventSchedules.Input v = EventSchedules.validate(in, selectableDepts);
        // 지금 날짜 — PrepPlanService.save 와 같은 값(개정이 없으면 이사회는 옛 자료 날짜, rev 0). 건 행 잠금 뒤라 일반 읽기로 충분.
        PrepMeetingDates.Meeting pm = meetings.resolveOne(bidCaseId, ev, false);
        if (stage && v.startTime != null && pm.date == null) {   // 날짜 없으면 시각 불가 — 비우기만 허용
            throw EventSchedules.coded(400, "TIME_NEEDS_DATE", "개최일자를 먼저 저장해 주세요.");
        }
        boolean dateChanged = dv.touch && !((pm.date == null ? dv.date == null : pm.date.equals(dv.date)) && pm.tbd == dv.tbd);
        if (dateChanged) {
            requireDateAllowed(ev, me, active, pm, detail);
            if (PrepSteps.BOARD.equals(ev)) {   // 실제 개최일은 결과 값 — 잠금 유지(사용자 12-07). PrepPlanService.save 와 같은 규칙
                BoardMaterial cm = meetings.currentMaterial(bidCaseId, false);
                if (cm != null && (BoardMaterialService.PASSED.equals(cm.getResultCd()) || BoardMaterialService.REJECTED.equals(cm.getResultCd()))) {
                    throw EventSchedules.coded(409, "RESULT_SET", "의결 결과가 등록된 이사회입니다. 개최일은 이사회 자료의 결과 등록에서 고치세요.");
                }
            }
        }
        if (dv.touch && pm.rev != dv.baseRev) { throw PrepMeetingDates.stale(); }   // 409 STALE_PLAN — 기관 상세에서 막 고친 날짜를 덮지 않는다
        String changed = EventSchedules.changed(cur, v);
        boolean same = changed.isEmpty();
        PrepPlanDate planRow = pm.row;
        if (dateChanged) {
            planRow = meetings.append(bidCaseId, ev, pm.rev, dv.date, dv.tbd, pm.date, me, actor, ui);   // 이력 = plan 개정 줄(전·후·누가·화면·버튼)
            if (PrepSteps.BOARD.equals(ev)) { meetings.syncCopy(bidCaseId, dv.date, me, actor); }
            audit.record(bidCaseId, PrepPlanService.ACT_SET, "OK", state, PrepPlanService.taskTag(ev), actor, ui);
        }
        EventSched saved = cur;
        if (!same) {
            EventSched n = new EventSched();
            n.setBidCaseId(bidCaseId);
            n.setEventCd(ev);
            n.setRevNo(curRev + 1);
            n.setStartTime(v.startTime);
            n.setPlace(v.place);
            n.setAttendCeoCd(v.ceo);
            n.setAttendExecCd(v.exec);
            n.setAttendDeptCd(v.dept);
            n.setAttendDeptCds(EventSchedules.joinCds(v.deptCds));
            n.setMemo(v.memo);
            n.setChangedCd(changed);
            n.setActorEmpNo(me.getEmpNo());
            n.setActorName(PrepBoardService.actorName(me));
            n.setEmpVerified(BoardMaterialService.verified(actor));
            n.setScreenId(ui.getScreen());
            n.setButtonId(ui.getButton());
            n.setUiValid(ui.isValid() ? 1 : 0);
            n.setSavedAt(Times.nowIso());
            try {
                mapper.insertSched(n);
            } catch (DuplicateKeyException e) {
                throw stale();
            }
            saved = n;
        }
        if (PrepLeadLock.DATE_EXCEPT_STEPS.contains(ev) && (dateChanged || timeOrPlace(changed))) {
            leadLock.notifyDateChange(bidCaseId, ev, me);   // 12-11 ⑬ — 잠긴 동안 일시·장소가 바뀌면 결재자에게 쪽지
        }
        if (!same || !dateChanged) {   // 날짜만 바뀌면 SCHED_SET 한 줄, 아무것도 안 바뀌면 EVSCHED_SAME
            audit.record(bidCaseId, same ? ACT_SAME : ACT_SET, "OK", state, EventSchedules.auditTask(ev), actor, ui);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bidCaseId);
        out.put("event_cd", ev);
        out.put("saved", !same || dateChanged);
        out.put("date_saved", dateChanged);
        out.put("fields_saved", !same);   // 접근 이력 code 구분용(날짜만 저장 = SCHED_SET)
        Map<String, Object> evView = viewOf(saved, depts, planRow, dateChanged ? dv.date : pm.date, dateChanged ? dv.tbd : pm.tbd);
        if (detail) {   // 기관 상세 계약 — 메모·참석(사람·활동)은 싣지 않는다
            evView.remove("memo");
            evView.remove("attend_ceo");
            evView.remove("attend_exec_head");
            evView.remove("attend_dept_head");
            evView.remove("attend_dept_cds");
            evView.remove("attend_dept_names");
        }
        out.put("event", evView);
        return out;
    }

    /** 바뀐 칸 목록에 시각·장소가 있는가(참석·메모만 바뀌면 쪽지 없음). */
    private static boolean timeOrPlace(String changed) {
        for (String c : changed.split(",")) {
            if (EventSchedules.CH_TIME.equals(c) || EventSchedules.CH_PLACE.equals(c)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 사용자 12-08 — 대표·본부장이 자기 참석 칸 하나만 저장한다(대표 → ATTEND_CEO_CD, 본부장 → ATTEND_EXEC_CD, 칸은 서버 직위 판정).
     * 사용자 12-12 — 영업부장은 부장 칸 부서 목록에 '내 부서'만 넣고 뺀다(ATTEND 더함·ABSENT 뺌, 대기 400, 다른 부서 그대로).
     *   고칠 수 있는 건 = canEdit 과 같은 범위(담당 또는 켜짐 DEPT 범위 안) ∪ 범위 밖이지만 내 부서가 이미 참석 목록에 있는 행사(빼기)
     *   ∪ (12-13) 공유 목록(sharedEventViewer)이면 모든 목표 건 — 부장·본부장 모두. 본부장의 범위 밖 줄은 base_rev 없이 저장(STALE 비교 없음).
     *   부장 저장은 base_rev 로 충돌을 보지 않는다 — 건 행 FOR UPDATE 뒤 최신 개정에서 내 원소만 바꾸므로 부장 둘이 서로 덮지 않는다(범위 밖 줄은 개정 번호를 받지 않는다 — security 12-08).
     *   security S1: ABSENT 인데 목록에 내 부서가 없으면 쓰기 없음(same, PENDING·UNSET 칸 보존). S2: ATTEND 로 넣을 myDept 는 DEPT_CD 모양 검사(어긋나면 403).
     * 새 개정 = 현재 개정의 시각·장소·남의 참석·부서·메모를 그대로 복사 + 내 칸만 바꿈. 날짜(BID_PREP_PLAN)는 건드리지 않는다.
     * 순서: ⓪ 직위 403(DB 없음) → ① 건 행 FOR UPDATE(첫 문장 — save 와 같은 잠금) → ② 건 없음·관심 건·범위 밖 403(부장: 내 부서 없음 403) → ③ 행사 404(범위 밖 부장은 403) →
     * ③' 범위 밖 부장인데 내 부서가 참석 목록에 없으면 403 → ④ 화면·버튼 400 UI_ID_REQUIRED → ⑤ 값 400 BAD_ATTEND·BAD_VALUE·BAD_DEPT →
     * ⑥ 409 STATE_CHANGED·STAGE_NON_TARGET(끝난 건·지난 행사는 허용) → ⑦ 409 STALE_EVENT(대표·본부장만 base_rev 비교) → ⑧ 같으면 EVSCHED_ATTEND_SAME / INSERT + EVSCHED_ATTEND(같은 트랜잭션).
     * 이력 = 개정 줄(CHANGED_CD ATTEND_CEO|ATTEND_EXEC|ATTEND_DEPT, 누가·화면·버튼). 감사·접근 이력에는 값을 넣지 않는다. 쪽지 없음.
     */
    @Transactional
    public Map<String, Object> saveMyAttend(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String eventRaw, EventAttendIn in) {
        String field = EventSchedules.myAttendField(me);
        if (field == null) { throw new ApiException(403, DENY_ATTEND); }
        boolean deptHead = EventSchedules.FIELD_DEPT_HEAD.equals(field);
        boolean wellFormed = bidCaseId != null && bidCaseId.matches("[A-Za-z0-9._-]{1,64}");
        String state = wellFormed ? preps.selectStateForUpdate(bidCaseId) : null;   // 이 트랜잭션의 첫 문장 — 앞에 일반 SELECT 를 넣지 말 것
        if (state == null) { throw new ApiException(403, DENY_ATTEND); }
        BidPrep p = preps.selectPrep(bidCaseId);
        if (p == null || !WatchGate.isGoal(p)) { throw new ApiException(403, DENY_ATTEND); }
        OrgScope.Reach reach = assignments.reach(me);
        String myDept = null;
        boolean scoped;
        if (deptHead) {
            myDept = ExecHomeService.myDept(me, reach);
            if (myDept == null || !deptNames().containsKey(myDept)) { throw new ApiException(403, DENY_ATTEND); }   // 사용 중인 DEPT 단위만
            Set<String> active = new HashSet<String>();
            for (BidAssigneeView a : assignMapper.selectActiveAssignees(bidCaseId)) { active.add(a.getEmpNo()); }
            scoped = EventSchedules.canEdit(me, reach, assignments.inReach(p, reach, null), active);   // 통째 저장과 같은 범위(security F2)
        } else {
            scoped = assignments.inReach(p, reach, null);   // 대표 = 전체, 본부장 = 지정 부서
            // 12-13 — 본부장은 보이는 모든 행사(공유 목록)에서 내 칸을 고친다. 범위 밖 건도 목표 건이면 통과(건 없음·관심 건은 위에서 403)
            if (!scoped && !EventSchedules.sharedEventViewer(me, reach)) { throw new ApiException(403, DENY_ATTEND); }
        }
        String ev = EventSchedules.eventOf(eventRaw);
        if (ev == null) {
            if (!scoped) { throw new ApiException(403, DENY_ATTEND); }   // 403 이 404 보다 먼저
            throw ApiException.notFound("event not found");
        }
        EventSched cur = mapper.selectCurrentOne(bidCaseId, ev);   // 건 행 잠금 뒤 — 최신 개정
        String unset = EventSchedules.ATTEND_UNSET;
        String curDept = cur == null ? unset : cur.getAttendDeptCd();
        List<String> curCds = EventSchedules.splitCds(cur == null ? null : cur.getAttendDeptCds());
        // 12-13 공유 목록의 부장·본부장은 범위 밖 행사에도 내 칸을 고친다(건 없음·관심 건 403, 취소 409, 대상 아님 409 는 그대로)
        if (!scoped && !EventSchedules.sharedEventViewer(me, reach)
                && !EventSchedules.deptAttendListed(reach, myDept, curDept, curCds)) { throw new ApiException(403, DENY_ATTEND); }
        // security F3(12-13): 공유 경로(범위 밖)는 목록에 실제로 보이는 건만 — 같은 목표의 옛 진행 건을 직접 불러 쓰는 길을 막는다(취소 건은 아래 409 가 그대로)
        if (!scoped && EventSchedules.sharedEventViewer(me, reach) && !PrepService.CANCELLED.equals(state) && !listedForShared(p)) { throw new ApiException(403, DENY_ATTEND); }
        if (ui == null || !ui.isValid()) {
            throw EventSchedules.coded(400, "UI_ID_REQUIRED", "화면 식별 정보(X-Screen-Id·X-Button-Id)가 필요합니다.");
        }
        String raw = in == null ? null : in.getAttend();
        String attend = deptHead ? EventSchedules.deptAttendRequired(raw) : EventSchedules.attendRequired(raw);
        Integer base = in == null ? null : in.getBaseRev();
        // 12-13 본부장도 범위 밖 줄은 개정 번호를 받지 않으므로(목록 base_rev null) 그 줄에서는 base_rev 없이 저장한다 — 최신 개정에서 내 칸만 바꾼다
        boolean needBase = !deptHead && scoped;
        if (needBase ? (base == null || base.intValue() < 0) : (base != null && base.intValue() < 0)) {
            throw EventSchedules.coded(400, "BAD_VALUE", "base_rev가 필요합니다.");
        }
        requireAttendOpen(bidCaseId, state, ev);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (needBase && curRev != base.intValue()) { throw stale(); }
        boolean ceo = EventSchedules.FIELD_CEO.equals(field);
        List<String> newCds = curCds;
        String newDept = curDept;
        boolean same;
        if (deptHead) {
            if (EventSchedules.ATTEND.equals(attend) && !EventSchedules.validDeptCd(myDept)) { throw new ApiException(403, DENY_ATTEND); }   // S2
            if (EventSchedules.ABSENT.equals(attend) && !curCds.contains(myDept)) {
                same = true;   // S1 — 내 부서가 없으면 쓰기 없음(PENDING·UNSET 칸을 ABSENT 로 덮지 않는다)
            } else {
                newCds = EventSchedules.mergeMyDept(curCds, myDept, attend);
                newDept = EventSchedules.deptCodeOf(newCds);
                same = newDept.equals(curDept) && new HashSet<String>(newCds).equals(new HashSet<String>(curCds));
            }
        } else {
            String before = cur == null ? unset : (ceo ? cur.getAttendCeoCd() : cur.getAttendExecCd());
            same = attend.equals(before);
        }
        EventSched saved = cur;
        if (!same) {
            EventSched n = new EventSched();
            n.setBidCaseId(bidCaseId);
            n.setEventCd(ev);
            n.setRevNo(curRev + 1);
            // ↓ 다른 칸은 현재 개정 그대로(사용자 12-08 '절대 바뀌거나 지워지지 않는다')
            n.setStartTime(cur == null ? null : cur.getStartTime());
            n.setPlace(cur == null ? null : cur.getPlace());
            String curCeo = cur == null ? unset : cur.getAttendCeoCd();
            String curExec = cur == null ? unset : cur.getAttendExecCd();
            n.setAttendCeoCd(!deptHead && ceo ? attend : curCeo);
            n.setAttendExecCd(!deptHead && !ceo ? attend : curExec);
            n.setAttendDeptCd(newDept);
            n.setAttendDeptCds(deptHead ? EventSchedules.joinCds(newCds) : (cur == null ? null : cur.getAttendDeptCds()));
            n.setMemo(cur == null ? null : cur.getMemo());
            n.setChangedCd(deptHead ? EventSchedules.CH_DEPT : (ceo ? EventSchedules.CH_CEO : EventSchedules.CH_EXEC));
            n.setActorEmpNo(me.getEmpNo());
            n.setActorName(PrepBoardService.actorName(me));
            n.setEmpVerified(BoardMaterialService.verified(actor));
            n.setScreenId(ui.getScreen());
            n.setButtonId(ui.getButton());
            n.setUiValid(1);
            n.setSavedAt(Times.nowIso());
            try {
                mapper.insertSched(n);
            } catch (DuplicateKeyException e) {
                throw stale();
            }
            saved = n;
        }
        audit.record(bidCaseId, same ? ACT_ATTEND_SAME : ACT_ATTEND, "OK", state, scoped ? EventSchedules.auditTask(ev) : EventSchedules.auditTask(ev) + "_X", actor, ui);   // security F4: 범위 밖 공유 경로는 _X 로 구분(최대 19자 ≤ 20)
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bidCaseId);
        out.put("event_cd", ev);
        out.put("saved", !same);
        out.put("attend_field", field);
        out.put("my_attend", attend);
        // 범위 밖 참석 줄에는 개정 번호를 싣지 않는다(목록과 같은 원칙 — security 12-08)
        out.put("base_rev", !scoped ? null : (saved == null ? Integer.valueOf(0) : Integer.valueOf(saved.getRevNo())));
        return out;   // 메모·장소·사번·부서 코드 없음 — 화면은 저장 뒤 목록을 다시 읽는다
    }

    /**
     * 그 건이 공유 목록(ExecHomeService.pick)에 실리는 건인가 — 목표 건·취소 아님, 끝난 건은 항상, 진행 건은 목표마다 최근 1건(PrepBoardService.rowKey 기준, pick 과 같은 거르기).
     * 건 행 잠금 뒤에 부른다. selectList 는 CONFIRMED_AT DESC 라 같은 키에서 처음 만난 진행 건이 목록의 그 건이다.
     */
    private boolean listedForShared(BidPrep target) {
        Map<String, Map<String, String>> marks = new HashMap<String, Map<String, String>>();
        for (PrepBoardCheck c : board.selectCurrent()) {
            Map<String, String> m = marks.get(c.getBidCaseId());
            if (m == null) { m = new HashMap<String, String>(); marks.put(c.getBidCaseId(), m); }
            m.put(c.getColCd(), c.getMarkCd());
        }
        Map<String, Integer> targetOf = PrepService.targetIndex(preps.selectLinkedTargets());
        Set<String> keys = new HashSet<String>();
        for (BidPrep q : preps.selectList()) {
            if (!WatchGate.isGoal(q) || PrepService.CANCELLED.equals(q.getStateCd())) { continue; }
            Map<String, String> mk = marks.containsKey(q.getBidCaseId()) ? marks.get(q.getBidCaseId()) : new HashMap<String, String>();
            if (!PrepStage5.isFinal(mk) && !keys.add(PrepBoardService.rowKey(q, targetOf))) { continue; }
            if (q.getBidCaseId().equals(target.getBidCaseId())) { return true; }
        }
        return false;
    }

    /** '내 참석' 차단 — 취소 등 상태 밖·대상 아님만(save 와 같은 판정·문구). 끝난 건·지난 행사는 나중에도 고친다(사용자 12-08). */
    private void requireAttendOpen(String bidCaseId, String state, String ev) {
        if (!PrepBoardService.CHECK_STATES.contains(state)) {
            throw EventSchedules.coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bidCaseId)) { marks.put(k.getColCd(), k.getMarkCd()); }
        requireEventTarget(bidCaseId, ev, marks);
    }

    private void requireEventTarget(String bidCaseId, String ev, Map<String, String> marks) {
        String mark = marks.get(ev);
        if (EventSchedules.PT.equals(ev)) {
            // selectStageMarksOf는 진행 종료 판단용 칼럼만 읽으므로 PT는 최신 체크를 따로 읽는다.
            PrepBoardCheck pt = board.selectCurrentOne(bidCaseId, ev);
            mark = pt == null ? null : pt.getMarkCd();
        }
        if ((EventSchedules.STAGE_EVENTS.contains(ev) && meetings.isNonTarget(bidCaseId, ev, false))
                || EventSchedules.nonTargetMark(ev, mark)) {
            throw EventSchedules.coded(409, "STAGE_NON_TARGET", "대상 아님으로 정한 단계라 행사 일정을 적을 수 없습니다.");
        }
    }

    /** 이사회 날짜 규칙(S1) 한 곳 —이사회이고 담당 전용 규칙이 켜져 있는데 내가 활성 담당이 아니면 true. 저장·목록(can_edit_date)이 함께 쓴다. */
    public static boolean boardDateDenied(String ev, SysUser me, Set<String> active) {
        return BOARD_DATE_ASSIGNEE_ONLY_RULE && PrepSteps.BOARD.equals(ev) && !active.contains(me.getEmpNo());
    }

    /**
     * 날짜를 바꿀 때만 부르는 행사별 예외 규칙 — 한곳에 모았다(상수로 한 줄에 푼다).
     * S1: 이사회는 활성 담당만(BOARD_DATE_ASSIGNEE_ONLY_RULE) → 403 BOARD_DATE_ASSIGNEE_ONLY. 나머지 5개 행사는 canEdit 그대로(팀장·부장 가능).
     * S6: PT·협약식 첫 날짜(plan 개정·날짜 없음)는 409 FIRST_DATE_ELSEWHERE(FIRST_DATE_ELSEWHERE_RULE).
     */
    private static void requireDateAllowed(String ev, SysUser me, Set<String> active, PrepMeetingDates.Meeting pm, boolean detail) {
        if (boardDateDenied(ev, me, active)) {
            throw EventSchedules.coded(403, "BOARD_DATE_ASSIGNEE_ONLY", "이사회 개최일은 담당 영업만 바꿀 수 있습니다.");
        }
        // detail = 기관 상세에서 온 PT·협약식 저장 —'다른 곳'이 바로 여기라 첫 날짜를 허용한다(12-07 canEdit 결정: 팀장·부장 포함)
        if (FIRST_DATE_ELSEWHERE_RULE && !detail && (EventSchedules.PT.equals(ev) || EventSchedules.CEREMONY.equals(ev)) && pm.row == null && pm.date == null) {
            throw EventSchedules.coded(409, "FIRST_DATE_ELSEWHERE", "날짜는 기관 상세에서 먼저 정해 주세요.");
        }
    }

    /** 저장 응답의 행사 값 — 사번·바뀐 칸·사람 이름 없음(상세 이력은 DB 에만). */
    private static Map<String, Object> viewOf(EventSched s, Map<String, String> depts, PrepPlanDate plan, String planDate, boolean tbd) {
        List<String> cds = s == null ? new ArrayList<String>() : EventSchedules.splitCds(s.getAttendDeptCds());
        List<String> names = new ArrayList<String>();
        for (String c : cds) {
            if (depts.containsKey(c)) { names.add(depts.get(c)); }
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("base_rev", s == null ? 0 : s.getRevNo());
        m.put("start_time", s == null ? null : s.getStartTime());
        m.put("place", s == null ? null : s.getPlace());
        m.put("attend_ceo", s == null ? EventSchedules.ATTEND_UNSET : s.getAttendCeoCd());
        m.put("attend_exec_head", s == null ? EventSchedules.ATTEND_UNSET : s.getAttendExecCd());
        m.put("attend_dept_head", s == null ? EventSchedules.ATTEND_UNSET : s.getAttendDeptCd());
        m.put("attend_dept_cds", cds);
        m.put("attend_dept_names", names);
        m.put("memo", s == null ? null : s.getMemo());
        m.put("plan_date", planDate);
        m.put("tbd", tbd);
        m.put("plan_base_rev", plan == null ? 0 : plan.getRevNo());
        m.put("modified_on", EventSchedules.modifiedOn(s == null ? null : s.getSavedAt(), plan == null ? null : plan.getSavedAt()));
        return m;
    }

    /** 사용 중인 부서(DEPT 단위) 코드 → 이름. 부장 참석 부서 후보(영업 밖 부서 포함 — 이관 메모). */
    private Map<String, String> deptNames() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (OrgUnit u : units.selectEnabled()) {
            if (LV_DEPT.equals(u.getUnitLevel())) { m.put(u.getUnitCd(), u.getUnitName()); }
        }
        return m;
    }

    private static ApiException stale() {
        return EventSchedules.coded(409, "STALE_EVENT", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요.");
    }
}
