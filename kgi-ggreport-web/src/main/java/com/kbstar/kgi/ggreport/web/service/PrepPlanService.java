package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BoardMaterial;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepPlanIn;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 단계 목표일·고비 예정일(NEXT 129 ①, 077). 쓰기 규칙은 PrepBoardService.save 와 같다(NEXT 70):
 * ⓪ 영업 밖 403(DB 없음) → ① 건 행 FOR UPDATE(첫 문장) → ② 건 없음·비담당 403(같은 응답) → ③ 단계 형식·존재 404 →
 * ④ 적을 수 없는 단계 409 NOT_PLANNABLE(START·제출 마감) → 세 단계(재무·사업 위원회·이사회)는 화면·버튼 400 UI_ID_REQUIRED, tbd 는 세 단계만 400 →
 * ⑤ 날짜·base_rev 400 → ⑥ 상태 409 STATE_CHANGED → 끝난 건 409 CASE_CLOSED → 대상 아님 단계 409 STAGE_NON_TARGET → 이사회 결과가 있으면 409 RESULT_SET →
 * ⑦ 개정 409 STALE_PLAN → ⑧ 같은 값(날짜·미정 모두)이면 저장 없이 SCHED_SAME → ⑨ INSERT(PK 중복도 409) + SCHED_SET 감사(같은 트랜잭션).
 * 이사회는 개정을 쓰면 현재 이사회 자료의 날짜 사본도 같은 트랜잭션에서 맞춘다(PrepMeetingDates, NEXT 143 단계 2).
 * 감사·접근 이력에 날짜 값·이름을 넣지 않는다. ⚠️ 사번은 X-Emp-No 자기신고 — 담당 검사는 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class PrepPlanService {
    public static final String ACT_SET = "SCHED_SET", ACT_SAME = "SCHED_SAME", ACT_VIEW = "SCHED_VIEW";
    static final int HISTORY_CAP = 100;
    private static final String DENY = "이 입찰 건의 담당자만 날짜를 적을 수 있습니다.";
    private static final String NOTICE_DUE_DENY = "기관영업부 또는 기관사업부 소속의 이 건 영업 담당자만 공고 마감일을 수정할 수 있습니다.";

    private final PrepMapper preps;
    private final PrepPlanMapper mapper;
    private final PrepService prep;
    private final BidAssignmentService assignments;
    private final PrepAudit audit;
    private final PrepMeetingDates meetings;
    private final ExtCheckMapper extChecks;
    private final PrepLeadLock leadLock;
    private final PrepLostFinishService lostFinish;   // 12-14 — 탈락 마무리 건의 협약 일자 저장 차단
    private final NoticeRoundService rounds;   // 12-16 공고 상태 기록 담당 마감(읽기만)

    public PrepPlanService(PrepMapper preps, PrepPlanMapper mapper, PrepService prep, BidAssignmentService assignments, PrepAudit audit,
                           PrepMeetingDates meetings, ExtCheckMapper extChecks, PrepLeadLock leadLock, PrepLostFinishService lostFinish,
                           NoticeRoundService rounds) {
        this.rounds = rounds;
        this.lostFinish = lostFinish;
        this.preps = preps; this.mapper = mapper; this.prep = prep; this.assignments = assignments; this.audit = audit;
        this.meetings = meetings;
        this.extChecks = extChecks;
        this.leadLock = leadLock;
    }

    /** 감사 TASK_CD(TG_·EV_ + 단계) — 컨트롤러용. 모르는 단계·적을 수 없는 단계는 null(원문을 저장하지 않는다). PrepSteps 가 패키지 전용이라 여기서 연다. */
    public static String taskTag(String stepRaw) {
        String step = planStep(stepRaw);
        String kind = PrepSteps.planKind(step);
        return step == null ? null : PrepSteps.auditTask(kind == null ? PrepSteps.TARGET : kind, step);
    }

    private static String planStep(String raw) {
        return PrepSteps.FINAL_SUBMIT_DUE.equals(raw) ? raw : PrepSteps.byCode(raw);
    }

    private String subjectOf(BidPrep bid) {
        BidPrep s = preps.selectBidSubject(bid.getBidCaseId());
        return s == null ? null : s.getBidSubjectCd();
    }

    /** 금고 건의 공고 자료 마감(참고 표시용), 그 밖은 null. */
    private String noticeDue(BidPrep bid, String subject) {
        if (subject != null && !BidSubjects.MAIN_BANK.equals(subject)) { return null; }
        return PrepBoardService.noticeDeadline(extChecks.selectLatestNoticeDeadlineOf(bid.getInstitutionId()));
    }

    /** 금고 건의 공고 상태 기록 담당 마감(참고 표시용) — 진행 중 건만, 그 밖은 null(12-16). */
    private String recordDue(BidPrep bid, String subject) {
        if (subject != null && !BidSubjects.MAIN_BANK.equals(subject)) { return null; }
        return SubmitDue.recordFor(bid.getStateCd(), rounds.recordEndOf(bid.getInstitutionId()));
    }

    /** 공식 제출 마감 — 수기(FINAL_SUBMIT_DUE) → 기록 → 공고 자료(금고), 그 밖은 수기만(SubmitDue 한 곳, 12-16). */
    private SubmitDue effectiveDue(BidPrep bid, PrepPlanDate manual) {
        String subj = subjectOf(bid);
        return SubmitDue.officialOf(subj, noticeDue(bid, subj), recordDue(bid, subj), manual == null ? null : CalendarService.day(manual.getPlanDate()));
    }

    private static boolean noticeDueSales(SysUser user) {
        String dept = OrgScope.deptOf(user);
        return BoardAccess.isSalesLine(user) && ("D_INST_SALES".equals(dept) || "D_INST_BIZ".equals(dept));
    }

    private boolean isClosed(String bidCaseId) {
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bidCaseId)) { marks.put(k.getColCd(), k.getMarkCd()); }
        return PrepStage5.isFinal(marks);
    }

    @Transactional
    public Map<String, Object> save(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepPlanIn in) {
        boolean finalDue = PrepSteps.FINAL_SUBMIT_DUE.equals(stepRaw);
        if (finalDue && !noticeDueSales(me)) { throw new ApiException(403, NOTICE_DUE_DENY); }
        if (!PrepBoardService.canList(me)) { throw new ApiException(403, DENY); }
        boolean wellFormed = bidCaseId != null && bidCaseId.matches("[A-Za-z0-9._-]{1,64}");
        String state = wellFormed ? preps.selectStateForUpdate(bidCaseId) : null;   // 이 트랜잭션의 첫 문장 — 앞에 일반 SELECT 를 넣지 말 것
        if (state == null || !assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) { throw new ApiException(403, DENY); }
        String step = planStep(stepRaw);
        if (step == null) { throw ApiException.notFound("plan step not found"); }
        String kind = PrepSteps.planKind(step);
        if (kind == null) { throw coded(409, "NOT_PLANNABLE", "이 단계는 날짜를 적지 않습니다."); }
        boolean stage = PrepSteps.isStageStep(step);   // 재무·사업 위원회·이사회 — 미정 허용, 화면·버튼 필수, 끝난 건·결과 뒤 잠금
        if (stage && (ui == null || !ui.isValid())) {   // security P1-d — 이사회 자료 사본까지 쓰므로 자기신고 화면·버튼이 유효해야 한다
            throw coded(400, "UI_ID_REQUIRED", "화면 식별 정보(X-Screen-Id·X-Button-Id)가 필요합니다.");
        }
        boolean tbd = in != null && Boolean.TRUE.equals(in.getTbd());
        if (tbd && !stage) { throw coded(400, "TBD_NOT_ALLOWED", "이 단계는 미정을 고를 수 없습니다."); }
        String date = parseDate(in == null ? null : in.getPlanDate());
        // 12-16 security 상-2 — 제안서 공고 마감일은 비울 수 있다(= 직접 입력을 지우고 공고·기록 값으로 돌아가기). 비우면 새 개정(plan_date NULL, prev 기록) + SCHED_SET 감사
        if (tbd && date != null) { throw coded(400, "BAD_VALUE", "미정이면 날짜를 비워야 합니다."); }
        Integer base = in == null ? null : in.getBaseRev();
        if (base == null || base.intValue() < 0) { throw coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }
        if (!PrepBoardService.CHECK_STATES.contains(state)) {
            throw coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        if ("CEREMONY".equals(step) && lostFinish.isFinished(bidCaseId)) {   // 12-14 — 건 행 잠금 뒤. 같은 값 저장도 막는다
            throw coded(409, "LOST_FINISHED", PrepLostFinishService.CEREMONY_BLOCKED_MSG);
        }
        if (isClosed(bidCaseId)) { throw coded(409, "CASE_CLOSED", "끝난 건은 날짜를 고칠 수 없습니다."); }
        boolean dateExcept = PrepLeadLock.DATE_EXCEPT_STEPS.contains(step);
        if (!dateExcept && PrepLeadLock.SECTION_STEPS.contains(step)) { leadLock.require(bidCaseId); }   // 12-11 ⑬ⓑ — 작성기한(PROPOSAL) 포함 1·2구간 목표일 잠금
        // 12-16 QD — 기관 상세 직접 입력이 공고 상태 기록·공고 자료보다 우선한다. 공고가 있어도 막지 않는다(NOTICE_DUE_EXISTS 폐지).
        if (date != null && "PROPOSAL".equals(step)) {   // 12-14 — 제안서 작성기한은 공식 제출 마감(수기 → 기록 → 공고, 12-16)보다 엄격히 앞서야 한다. 값이 실제로 바뀔 때만 검사(같은 값 재저장·비우기는 통과). 수기 공고 마감(FINAL_SUBMIT_DUE) 저장은 막지 않는다 — 공고 사실 입력이고 결재자 잠금 중엔 작성기한을 당길 수 없다. 날짜 값은 메시지에 싣지 않는다
            PrepPlanDate pc = mapper.selectCurrentOne(bidCaseId, "PROPOSAL");
            String curProposal = pc == null ? null : pc.getPlanDate();
            if (!date.equals(curProposal)) {
                SubmitDue eff = effectiveDue(preps.selectPrep(bidCaseId), mapper.selectCurrentOne(bidCaseId, PrepSteps.FINAL_SUBMIT_DUE));
                String official = eff == null ? null : eff.date;
                if (official != null && date.compareTo(official) >= 0) {
                    throw coded(400, "DUE_AFTER_OFFICIAL", "제안서 작성기한은 공고 마감일보다 앞선 날짜여야 합니다.");
                }
            }
        }
        if (stage && meetings.isNonTarget(bidCaseId, step, false)) {   // NEXT 143 단계 3a — 대상 아님으로 고른 단계는 날짜를 적지 않는다(다시 '대상'으로 바꾼 뒤)
            throw coded(409, "STAGE_NON_TARGET", "대상 아님으로 정한 단계라 날짜를 적을 수 없습니다.");
        }
        if (PrepSteps.BOARD.equals(step)) {   // 이사회 결과(가결·부결)가 있으면 개최일은 결과 저장에서 고친다(BoardMaterialService 와 같은 규칙)
            BoardMaterial cm = meetings.currentMaterial(bidCaseId, false);
            if (cm != null && (BoardMaterialService.PASSED.equals(cm.getResultCd()) || BoardMaterialService.REJECTED.equals(cm.getResultCd()))) {
                throw coded(409, "RESULT_SET", "의결 결과가 등록된 자료입니다. 개최일은 결과 등록에서 고치세요.");
            }
            meetings.requireBoardNotInFlight(bidCaseId, false);   // 12-15 — 결재 중이면 개최일 잠금(같은 값 저장도 막는다)
        }
        // 위원회 결과에는 날짜가 없다(사용자 12-05) — 결과가 있어도 개최일은 여기(구획 1)에서 고친다. 이사회 RESULT_SET 은 위 분기 그대로.
        PrepPlanDate cur = mapper.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base.intValue()) { throw stale(); }
        String curDate = cur == null ? null : cur.getPlanDate();
        boolean curTbd = cur != null && cur.getDateTbdYn() == 1;
        if (cur == null && stage) {   // 개정이 없으면 읽는 값(이사회는 옛 자료 날짜)이 지금 값이다 — 그 값을 지우는 저장이 '같음'이 되지 않게
            PrepMeetingDates.Meeting eff = meetings.resolveOne(bidCaseId, step, false);
            curDate = eff.date;
        }
        boolean same = (curDate == null ? date == null : curDate.equals(date)) && curTbd == tbd;   // security P1-c — 미정 0↔1 도 변경
        PrepPlanDate saved = cur;
        if (!same) {
            saved = meetings.append(bidCaseId, step, curRev, date, tbd, curDate, me, actor, ui);
            if (PrepSteps.BOARD.equals(step)) { meetings.syncCopy(bidCaseId, date, me, actor); }
            if (dateExcept) { leadLock.notifyDateChange(bidCaseId, step, me); }   // 잠긴 동안의 변경만 결재자에게 쪽지(값 없음)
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
        Map<String, PrepMeetingDates.Meeting> mt = meetings.resolve(Collections.singletonList(bidCaseId)).get(bidCaseId);   // 세 단계 개최일의 단일 읽기
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        for (String s : PrepSteps.ORDER) {
            String kind = PrepSteps.planKind(s);
            if (kind == null) { continue; }
            Map<String, Object> st = planOf(cur.get(s), s, kind);
            PrepMeetingDates.Meeting m = mt.get(s);
            if (m != null) { st.put("plan_date", m.date); st.put("tbd", m.tbd); }   // 이사회는 개정이 없으면 옛 자료 날짜(rev_no 는 0 그대로)
            steps.add(st);
        }
        List<Map<String, Object>> hist = new ArrayList<Map<String, Object>>();
        List<PrepPlanDate> all = mapper.selectHistory(bidCaseId);
        for (PrepPlanDate d : all.subList(0, Math.min(HISTORY_CAP, all.size()))) {
            Map<String, Object> h = new LinkedHashMap<String, Object>();
            h.put("step_cd", d.getStepCd()); h.put("kind_cd", d.getKindCd()); h.put("rev_no", d.getRevNo());
            h.put("prev_plan_date", d.getPrevPlanDate()); h.put("plan_date", d.getPlanDate()); h.put("tbd", d.getDateTbdYn() == 1);
            h.put("by_name", d.getActorName()); h.put("saved_at", d.getSavedAt());
            h.put("screen_id", d.getScreenId()); h.put("button_id", d.getButtonId());
            h.put("emp_verified", d.getEmpVerified() == 1);   // false = 자기신고
            hist.add(h);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bidCaseId);
        out.put("state_cd", p.getStateCd());
        boolean canEdit = PrepBoardService.CHECK_STATES.contains(p.getStateCd())
                && assignments.isActiveAssignee(bidCaseId, me.getEmpNo());
        out.put("can_edit", canEdit);   // 화면 단추 표시용 — 서버 판정은 save 가 다시 한다
        Map<String, Object> finalDue = planOf(cur.get(PrepSteps.FINAL_SUBMIT_DUE), PrepSteps.FINAL_SUBMIT_DUE, PrepSteps.TARGET);
        String subj = subjectOf(p);
        String noticeDate = noticeDue(p, subj), recordDate = recordDue(p, subj);
        PrepPlanDate fm = cur.get(PrepSteps.FINAL_SUBMIT_DUE);
        String manualDay = fm == null ? null : CalendarService.day(fm.getPlanDate());
        SubmitDue eff = SubmitDue.officialOf(subj, noticeDate, recordDate, manualDay);
        finalDue.put("notice_date", noticeDate);                          // 공고 자료(참고)
        finalDue.put("record_date", recordDate);                          // 공고 상태 기록 담당 값(참고, 12-16)
        finalDue.put("effective_date", eff == null ? null : eff.date);    // 판정에 쓰는 값
        finalDue.put("effective_basis", eff == null ? null : eff.basis);  // manual|record|notice|null
        // 직접 입력(또는 기록)이 공고 자료와 다르면 true — 화면이 '공고 자료와 다름'을 보인다(security 12-16 상-2)
        finalDue.put("differs_from_notice", eff != null && noticeDate != null && !noticeDate.equals(eff.date));
        PrepPlanDate pm = cur.get("PROPOSAL");
        String proposalDay = pm == null ? null : CalendarService.day(pm.getPlanDate());
        finalDue.put("proposal_not_before_due", eff != null && proposalDay != null && proposalDay.compareTo(eff.date) >= 0);   // 작성기한 ≥ 실효 마감 경고(security 하-2)
        boolean finalEdit = canEdit && noticeDueSales(me) && !isClosed(bidCaseId);   // 12-16 QD — 공고가 있어도 직접 입력 가능
        finalDue.put("can_edit", finalEdit);
        finalDue.put("can_clear", finalEdit && manualDay != null);   // 직접 입력이 있을 때만 '공고 값으로 돌아가기'
        out.put("final_submit_due", finalDue);
        out.put("board_meeting_date", mt.get(PrepSteps.BOARD).date);   // 옛 키 유지 — 이제 plan 의 이사회 개최일(개정 없으면 옛 자료 날짜)
        out.put("steps", steps);
        out.put("history", hist);
        out.put("history_truncated", all.size() > HISTORY_CAP);
        return out;
    }

    private static Map<String, Object> planOf(PrepPlanDate d, String step, String kind) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("step_cd", step); m.put("kind_cd", kind);
        m.put("plan_date", d == null ? null : d.getPlanDate());
        m.put("tbd", d != null && d.getDateTbdYn() == 1);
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
