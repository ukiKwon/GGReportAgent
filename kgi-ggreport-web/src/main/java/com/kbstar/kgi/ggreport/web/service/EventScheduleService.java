package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidAssigneeView;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.EventSchedIn;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.EventScheduleMapper;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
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
 * 행사 일정 한 건 저장(NEXT 151 ②, 094) — 시각·장소·참석(대표·본부장·부장+부서)·메모. 예정 날짜는 받지 않는다(BID_PREP_PLAN 정본).
 * 순서: ⓪ 임원·영업 밖 403(DB 없음) → ① 건 행 FOR UPDATE(첫 문장) → ② 건 없음 403 · 관심 건 404 · 권한(canEdit) 403 → ③ 행사 코드 404 →
 * ④ 화면·버튼 400 UI_ID_REQUIRED → ⑤ 값 400 → ⑥ 상태 409 STATE_CHANGED → 끝난 건 409 CASE_CLOSED → 대상 아님 409 STAGE_NON_TARGET →
 * ⑦ 개정 409 STALE_EVENT → ⑧ 같은 값이면 저장 없이 EVSCHED_SAME → ⑨ INSERT(PK 중복도 409) + EVSCHED_SET 감사(같은 트랜잭션).
 * 148 팀장 확인 잠금(PrepLeadLock)은 부르지 않는다 — 행사 일정은 잠금 예외(사용자 12-07). 결과 값(FACT_DATE·이사회 결과·자료)은 쓰지 않는다.
 * 상세 이력 = 개정 줄(누가·언제·화면·버튼·바뀐 칸·전후 값). 감사·접근 이력에는 값·이름을 넣지 않는다. 쪽지 없음(사용자 12-07 변경 쪽지 폐기).
 * ⚠️ 사번은 X-Emp-No 자기신고 — 권한 검사는 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class EventScheduleService {

    public static final String ACT_SET = "EVSCHED_SET", ACT_SAME = "EVSCHED_SAME", ACT_LIST = "EVSCHED_LIST", ACT_LIST_ROW = "EVSCHED_ROW";
    static final String DENY = "이 행사 일정을 고칠 권한이 없습니다.";
    private static final String LV_DEPT = "DEPT";

    private final PrepMapper preps;
    private final BidAssignmentMapper assignMapper;
    private final BidAssignmentService assignments;
    private final EventScheduleMapper mapper;
    private final PrepMeetingDates meetings;
    private final OrgUnitMapper units;
    private final PrepAudit audit;

    public EventScheduleService(PrepMapper preps, BidAssignmentMapper assignMapper, BidAssignmentService assignments,
                                EventScheduleMapper mapper, PrepMeetingDates meetings, OrgUnitMapper units, PrepAudit audit) {
        this.preps = preps;
        this.assignMapper = assignMapper;
        this.assignments = assignments;
        this.mapper = mapper;
        this.meetings = meetings;
        this.units = units;
        this.audit = audit;
    }

    /** 감사 TASK_CD — 모르는 행사는 null(원문을 저장하지 않는다). 컨트롤러용. */
    public static String taskTag(String eventRaw) {
        String ev = EventSchedules.eventOf(eventRaw);
        return ev == null ? null : EventSchedules.auditTask(ev);
    }

    @Transactional
    public Map<String, Object> save(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String eventRaw, EventSchedIn in) {
        if (!EventSchedules.mayWriteRole(me)) { throw new ApiException(403, DENY); }
        boolean wellFormed = bidCaseId != null && bidCaseId.matches("[A-Za-z0-9._-]{1,64}");
        String state = wellFormed ? preps.selectStateForUpdate(bidCaseId) : null;   // 이 트랜잭션의 첫 문장 — 앞에 일반 SELECT 를 넣지 말 것
        if (state == null) { throw new ApiException(403, DENY); }
        BidPrep p = preps.selectPrep(bidCaseId);
        if (p == null || !WatchGate.isGoal(p)) { throw ApiException.notFound("event case not found"); }   // security F6 — 관심 건은 행사가 없다
        OrgScope.Reach reach = assignments.reach(me);
        Set<String> active = new HashSet<String>();
        for (BidAssigneeView a : assignMapper.selectActiveAssignees(bidCaseId)) { active.add(a.getEmpNo()); }
        if (!EventSchedules.canEdit(me, reach, assignments.inReach(p, reach, null), active)) { throw new ApiException(403, DENY); }
        String ev = EventSchedules.eventOf(eventRaw);
        if (ev == null) { throw ApiException.notFound("event not found"); }
        if (ui == null || !ui.isValid()) {   // 결재 끝난 건의 쓰기 — 누가·어느 화면·어느 버튼(사용자 불변 규칙)
            throw EventSchedules.coded(400, "UI_ID_REQUIRED", "화면 식별 정보(X-Screen-Id·X-Button-Id)가 필요합니다.");
        }
        Map<String, String> depts = deptNames();
        EventSchedules.Input v = EventSchedules.validate(in, depts.keySet());
        if (!PrepBoardService.CHECK_STATES.contains(state)) {
            throw EventSchedules.coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bidCaseId)) { marks.put(k.getColCd(), k.getMarkCd()); }
        if (PrepStage5.isFinal(marks)) { throw EventSchedules.coded(409, "CASE_CLOSED", "끝난 건은 행사 일정을 고칠 수 없습니다."); }
        if ((EventSchedules.STAGE_EVENTS.contains(ev) && meetings.isNonTarget(bidCaseId, ev, false))
                || (EventSchedules.CEREMONY.equals(ev) && PrepBoardService.NA.equals(marks.get(EventSchedules.CEREMONY)))) {
            throw EventSchedules.coded(409, "STAGE_NON_TARGET", "대상 아님으로 정한 단계라 행사 일정을 적을 수 없습니다.");
        }
        EventSched cur = mapper.selectCurrentOne(bidCaseId, ev);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != v.baseRev) { throw stale(); }
        String changed = EventSchedules.changed(cur, v);
        boolean same = changed.isEmpty();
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
        audit.record(bidCaseId, same ? ACT_SAME : ACT_SET, "OK", state, EventSchedules.auditTask(ev), actor, ui);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bidCaseId);
        out.put("event_cd", ev);
        out.put("saved", !same);
        out.put("event", viewOf(saved, depts));
        return out;
    }

    /** 저장 응답의 행사 값 — 사번·바뀐 칸·사람 이름 없음(상세 이력은 DB 에만). */
    private static Map<String, Object> viewOf(EventSched s, Map<String, String> depts) {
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
        m.put("modified_on", s == null ? null : EventSchedules.kstDay(s.getSavedAt()));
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
