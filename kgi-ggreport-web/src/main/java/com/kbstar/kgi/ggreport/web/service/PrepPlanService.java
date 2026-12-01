package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepPlanIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 단계 목표일·고비 예정일(NEXT 129 ①, 077). 쓰기 규칙은 PrepBoardService.save 와 같다(NEXT 70):
 * ⓪ 영업 밖 403(DB 없음) → ① 건 행 FOR UPDATE(첫 문장) → ② 건 없음·비담당 403(같은 응답) → ③ 단계 형식·존재 404 →
 * ④ 적을 수 없는 단계 409(BOARD_DATE_ELSEWHERE·NOT_PLANNABLE) → ⑤ 날짜·base_rev 400 → ⑥ 상태 409 STATE_CHANGED →
 * ⑦ 개정 409 STALE_PLAN → ⑧ 같은 값이면 저장 없이 SCHED_SAME → ⑨ INSERT(PK 중복도 409) + SCHED_SET 감사(같은 트랜잭션).
 * 감사·접근 이력에 날짜 값·이름을 넣지 않는다. ⚠️ 사번은 X-Emp-No 자기신고 — 담당 검사는 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class PrepPlanService {
    public static final String ACT_SET = "SCHED_SET", ACT_SAME = "SCHED_SAME", ACT_VIEW = "SCHED_VIEW";
    static final int HISTORY_CAP = 100;
    private static final String DENY = "이 입찰 건의 담당자만 날짜를 적을 수 있습니다.";

    private final PrepMapper preps;
    private final PrepPlanMapper mapper;
    private final PrepService prep;
    private final BidAssignmentService assignments;
    private final PrepAudit audit;

    public PrepPlanService(PrepMapper preps, PrepPlanMapper mapper, PrepService prep, BidAssignmentService assignments, PrepAudit audit) {
        this.preps = preps; this.mapper = mapper; this.prep = prep; this.assignments = assignments; this.audit = audit;
    }

    /** 감사 TASK_CD(TG_·EV_ + 단계) — 컨트롤러용. 모르는 단계·적을 수 없는 단계는 null(원문을 저장하지 않는다). PrepSteps 가 패키지 전용이라 여기서 연다. */
    public static String taskTag(String stepRaw) {
        String step = PrepSteps.byCode(stepRaw);
        String kind = PrepSteps.planKind(step);
        return step == null ? null : PrepSteps.auditTask(kind == null ? PrepSteps.TARGET : kind, step);
    }

    @Transactional
    public Map<String, Object> save(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepPlanIn in) {
        if (!PrepBoardService.canList(me)) { throw new ApiException(403, DENY); }
        boolean wellFormed = bidCaseId != null && bidCaseId.matches("[A-Za-z0-9._-]{1,64}");
        String state = wellFormed ? preps.selectStateForUpdate(bidCaseId) : null;   // 이 트랜잭션의 첫 문장 — 앞에 일반 SELECT 를 넣지 말 것
        if (state == null || !assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) { throw new ApiException(403, DENY); }
        String step = PrepSteps.byCode(stepRaw);
        if (step == null) { throw ApiException.notFound("plan step not found"); }
        String kind = PrepSteps.planKind(step);
        if (kind == null) {
            throw PrepSteps.BOARD.equals(step)
                    ? coded(409, "BOARD_DATE_ELSEWHERE", "이사회 날짜는 이사회 단계의 일정 칸에서 적습니다.")
                    : coded(409, "NOT_PLANNABLE", "이 단계는 날짜를 적지 않습니다.");
        }
        String date = parseDate(in == null ? null : in.getPlanDate());
        Integer base = in == null ? null : in.getBaseRev();
        if (base == null || base.intValue() < 0) { throw coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }
        if (!PrepBoardService.CHECK_STATES.contains(state)) {
            throw coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        PrepPlanDate cur = mapper.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base.intValue()) { throw stale(); }
        String curDate = cur == null ? null : cur.getPlanDate();
        boolean same = curDate == null ? date == null : curDate.equals(date);
        PrepPlanDate saved = cur;
        if (!same) {
            PrepPlanDate p = new PrepPlanDate();
            p.setBidCaseId(bidCaseId); p.setStepCd(step); p.setRevNo(curRev + 1); p.setKindCd(kind);
            p.setPlanDate(date); p.setPrevPlanDate(curDate);
            p.setActorEmpNo(me.getEmpNo()); p.setActorName(PrepBoardService.actorName(me));
            p.setEmpVerified(BoardMaterialService.verified(actor));
            p.setScreenId(ui.getScreen()); p.setButtonId(ui.getButton()); p.setUiValid(ui.isValid() ? 1 : 0);
            p.setSavedAt(Times.nowIso());
            try { mapper.insertPlan(p); } catch (DuplicateKeyException e) { throw stale(); }
            saved = p;
        }
        audit.record(bidCaseId, same ? ACT_SAME : ACT_SET, "OK", state, PrepSteps.auditTask(kind, step), actor, ui);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bidCaseId);
        out.put("step_cd", step);
        out.put("kind_cd", kind);
        out.put("saved", !same);
        out.put("plan", planOf(saved, step, kind));
        return out;
    }

    /** 상세 읽기 — 상세를 볼 수 있는 사람(canSee)만, 아니면 404(존재 은닉). 단계별 현재 값 + 이사회 날짜(읽기 전용) + 이력 최근 100줄. */
    @Transactional(readOnly = true)
    public Map<String, Object> view(SysUser me, String bidCaseId) {
        BidPrep p = bidCaseId == null || !bidCaseId.matches("[A-Za-z0-9._-]{1,64}") ? null : preps.selectPrep(bidCaseId);
        if (p == null || !prep.boardCanSee(me, p)) { throw ApiException.notFound("prep not found"); }
        Map<String, PrepPlanDate> cur = new HashMap<String, PrepPlanDate>();
        for (PrepPlanDate d : mapper.selectCurrentOf(bidCaseId)) { cur.put(d.getStepCd(), d); }
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        for (String s : PrepSteps.ORDER) {
            String kind = PrepSteps.planKind(s);
            if (kind != null) { steps.add(planOf(cur.get(s), s, kind)); }
        }
        List<Map<String, Object>> hist = new ArrayList<Map<String, Object>>();
        List<PrepPlanDate> all = mapper.selectHistory(bidCaseId);
        for (PrepPlanDate d : all.subList(0, Math.min(HISTORY_CAP, all.size()))) {
            Map<String, Object> h = new LinkedHashMap<String, Object>();
            h.put("step_cd", d.getStepCd()); h.put("kind_cd", d.getKindCd()); h.put("rev_no", d.getRevNo());
            h.put("prev_plan_date", d.getPrevPlanDate()); h.put("plan_date", d.getPlanDate());
            h.put("by_name", d.getActorName()); h.put("saved_at", d.getSavedAt());
            h.put("screen_id", d.getScreenId()); h.put("button_id", d.getButtonId());
            h.put("emp_verified", d.getEmpVerified() == 1);   // false = 자기신고
            hist.add(h);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bidCaseId);
        out.put("state_cd", p.getStateCd());
        out.put("can_edit", PrepBoardService.CHECK_STATES.contains(p.getStateCd())
                && assignments.isActiveAssignee(bidCaseId, me.getEmpNo()));   // 화면 단추 표시용 — 서버 판정은 save 가 다시 한다
        out.put("board_meeting_date", boardDate(bidCaseId));
        out.put("steps", steps);
        out.put("history", hist);
        out.put("history_truncated", all.size() > HISTORY_CAP);
        return out;
    }

    String boardDate(String bid) {   // 최신 연도·최신 자료 한 건의 날짜(그 줄이 비었으면 null — 옛 연도로 내려가지 않는다)
        for (PrepPlanDate d : mapper.selectBoardMeetings()) { if (bid.equals(d.getBidCaseId())) { return d.getPlanDate(); } }
        return null;
    }

    private static Map<String, Object> planOf(PrepPlanDate d, String step, String kind) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("step_cd", step); m.put("kind_cd", kind);
        m.put("plan_date", d == null ? null : d.getPlanDate());
        m.put("rev_no", d == null ? 0 : d.getRevNo());
        m.put("by_name", d == null ? null : d.getActorName());
        m.put("saved_at", d == null ? null : d.getSavedAt());
        m.put("emp_verified", d != null && d.getEmpVerified() == 1);
        return m;
    }

    /** null·빈 값 = 지움. 엄격한 yyyy-MM-dd, 오늘-366일 ~ 오늘+3년. 입력값을 메시지에 되풀이하지 않는다. */
    static String parseDate(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) { return null; }
        LocalDate d;
        try {
            if (!s.matches("\\d{4}-\\d{2}-\\d{2}")) { throw new DateTimeParseException("x", s, 0); }
            d = LocalDate.parse(s);   // ISO_LOCAL_DATE = STRICT (2026-02-30 거부)
        } catch (DateTimeParseException e) {
            throw coded(400, "BAD_DATE", "날짜는 yyyy-MM-dd 형식으로 적어야 합니다.");
        }
        LocalDate today = LocalDate.parse(Times.todayKst());
        if (d.isBefore(today.minusDays(366)) || d.isAfter(today.plusYears(3))) {
            throw coded(400, "BAD_DATE", "날짜는 1년 전부터 3년 뒤까지 적을 수 있습니다.");
        }
        return d.toString();
    }

    private static ApiException stale() { return coded(409, "STALE_PLAN", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요."); }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code); d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
