package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BoardMaterial;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepStage;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepRateIn;
import com.kbstar.kgi.ggreport.web.dto.PrepStageIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepStageMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * [단계 4] 구획 끝점 3개 추가 — mat-check(이사회 자료 확인) · 위원회 result(결과) · done([다음] 완료). 모두 같은 관문·개정·STALE_STAGE·같은 값 saved:false 규칙이다.
 * mat-check: 이사회·TARGET 일 때만, 자료가 그 건의 '현재 자료'(PrepMeetingDates.currentMaterial)이고 snap 이 현재 버전일 때만(다른 건 자료 400 BAD_MATERIAL, 낡은 snap 409 STALE_MATERIAL).
 * result: 위원회·TARGET 일 때만, PASSED|REJECTED(빈 값이면 결과 지움), 개최일 필수(plan 개최일 또는 meeting_date — 미정·없음은 400 MEETING_DATE_REQUIRED), 의안번호는 이사회 의결과 같은 검사
 * (30자·제어문자 400·개인정보 422), 날짜가 plan 과 다르면 plan 개정도 같은 트랜잭션에서 더한다. done: TARGET·필수 구획이 모두 끝났을 때만(아니면 409 SECTIONS_OPEN), DONE_SRC=NEXT.
 * 상세 응답용 {@link #stagesView} 는 이름만 싣고 사번은 싣지 않는다(security L3).
 *
 * [단계 3a] 5·6·7단계(재무·사업 위원회·이사회) 개최 여부 고르기(NEXT 143 단계 3a, 079 BID_PREP_STAGE). 한 줄 = 그 단계의 완전한 현재 모습 한 개정(추가 전용).
 * 순서: {@link PrepWriteGate#open}(403 → BID_PREP 잠금 → 상태 409 → 끝난 건 409) → 단계 404·본문 400 → 개정 409 STALE_STAGE → 같은 값 saved:false(STAGE_SAME) →
 * C1(이사회 비대상 진입·이탈은 IN_PROGRESS 만, 409 PLAN_LOCKED) → 바꾸기 규칙 → INSERT(PK 중복도 409) + STAGE_HOLD 감사(같은 트랜잭션).
 * 바꾸기 규칙: →NON_TARGET 은 이사회 자료가 있으면 막고(BOARD_DOC_*), 위원회는 결과가 있으면 막는다(COMMITTEE_RESULT_SET) / NON_TARGET→TARGET 은 늘 가능 /
 * →UNKNOWN 은 결과·확인·완료가 없을 때만(HAS_RECORDS). 개정이 없으면 추정값(PrepSteps.hold)을 기준으로 새 개정을 만들어 옛 완료(LEGACY)가 사라지지 않게 한다.
 * 감사·접근 이력·응답에 사번·이름을 싣지 않는다. ⚠️ 사번·화면·버튼은 자기신고다.
 */
@Service
public class PrepStageService {
    public static final String ACT_HOLD = "STAGE_HOLD", ACT_SAME = "STAGE_SAME";
    public static final String ACT_MATCHK = "STAGE_MATCHK", ACT_RESULT = "STAGE_RESULT", ACT_DONE = "STAGE_DONE";
    static final String CHANGE_HOLD = "HOLD", CHANGE_MATCHK = "MAT_CHECK", CHANGE_RESULT = "RESULT", CHANGE_DONE = "DONE";
    private static final List<String> HOLDS = Collections.unmodifiableList(Arrays.asList(
            PrepSteps.H_TARGET, PrepSteps.H_NON_TARGET, PrepSteps.H_UNKNOWN));

    private final PrepWriteGate gate;
    private final PrepStageMapper stages;
    private final PrepBoardMapper boardMarks;
    private final PrepMapper preps;
    private final PrepMeetingDates meetings;
    private final PrepAudit audit;

    public PrepStageService(PrepWriteGate gate, PrepStageMapper stages, PrepBoardMapper boardMarks, PrepMapper preps,
                            PrepMeetingDates meetings, PrepAudit audit) {
        this.gate = gate; this.stages = stages; this.boardMarks = boardMarks; this.preps = preps;
        this.meetings = meetings; this.audit = audit;
    }

    /** 감사 TASK_CD(ST_ + 단계) — 컨트롤러용. 세 단계가 아니면 null(원문을 저장하지 않는다). */
    public static String taskTag(String stepRaw) {
        String step = PrepSteps.byCode(stepRaw);
        return step != null && PrepSteps.isStageStep(step) ? "ST_" + step : null;
    }

    @Transactional
    public Map<String, Object> hold(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.byCode(stepRaw);
        if (step == null || !PrepSteps.isStageStep(step)) { throw ApiException.notFound("stage step not found"); }
        String to = in == null ? null : in.getHoldCd();
        if (to == null || !HOLDS.contains(to)) { throw coded(400, "BAD_VALUE", "hold_cd 가 올바르지 않습니다."); }
        Integer base = in.getBaseRev();
        if (base == null || base.intValue() < 0) { throw coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }

        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base.intValue()) { throw stale(); }
        PrepSteps.StageIn sin = stageIn(bidCaseId, step, cur, g.marks);
        PrepSteps.Hold from = PrepSteps.hold(sin);
        String taskCd = "ST_" + step;
        if (from.cd.equals(to)) {   // 같은 값(추정값 포함) — 저장하지 않는다
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, taskCd, actor, ui);
            return out(bidCaseId, step, false, from.cd, curRev, cur);
        }
        PrepWriteGate.requireHoldChangeAllowed(step, g.state, PrepSteps.H_NON_TARGET.equals(to) || PrepSteps.H_NON_TARGET.equals(from.cd));
        boolean doneMarked = cur != null ? cur.getDoneYn() == 1 : from.legacyDone;
        if (PrepSteps.H_NON_TARGET.equals(to)) { requireNoRecordsForNonTarget(bidCaseId, step, cur); }
        if (PrepSteps.H_UNKNOWN.equals(to) && (doneMarked || hasRecord(cur))) {
            throw coded(409, "HAS_RECORDS", "결과·자료 확인·완료 기록이 있어 '아직 모름'으로 되돌릴 수 없습니다.");
        }
        PrepStage n = new PrepStage();   // 기준(현재 개정 또는 추정값)의 구획 기록을 그대로 이어받는다 — 이번 개정은 개최 여부만 바꾼다
        n.setBidCaseId(bidCaseId); n.setStepCd(step); n.setRevNo(curRev + 1); n.setChangeCd(CHANGE_HOLD); n.setHoldCd(to);
        if (cur != null) {
            n.setMatId(cur.getMatId()); n.setMatSnapNo(cur.getMatSnapNo()); n.setResultCd(cur.getResultCd()); n.setAgendaNo(cur.getAgendaNo());
            n.setDoneYn(cur.getDoneYn()); n.setDoneSrc(cur.getDoneSrc());
        } else {
            n.setDoneYn(from.legacyDone ? 1 : 0); n.setDoneSrc(from.legacyDone ? PrepSteps.DONE_LEGACY : null);
        }
        n.setActorEmpNo(me.getEmpNo()); n.setActorName(PrepBoardService.actorName(me));
        n.setEmpVerified(BoardMaterialService.verified(actor));
        n.setScreenId(ui.getScreen()); n.setButtonId(ui.getButton()); n.setUiValid(ui.isValid() ? 1 : 0);
        n.setSavedAt(Times.nowIso());
        try { stages.insertStage(n); } catch (DuplicateKeyException e) { throw stale(); }
        audit.record(bidCaseId, ACT_HOLD, "OK", g.state, taskCd, actor, ui);
        return out(bidCaseId, step, true, to, n.getRevNo(), n);
    }

    // ---- 단계 4: 구획 끝점 ----

    /** PUT …/stages/BOARD/mat-check — 이사회 구획 2 [확인]. */
    @Transactional
    public Map<String, Object> matCheck(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.byCode(stepRaw);
        if (!PrepSteps.BOARD.equals(step)) { throw ApiException.notFound("stage step not found"); }
        if (in == null || in.getMaterialId() == null || in.getSnapNo() == null) {
            throw coded(400, "BAD_VALUE", "material_id·snap_no 가 필요합니다.");
        }
        int base = baseOf(in);
        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base) { throw stale(); }
        PrepSteps.StageIn sin = stageIn(bidCaseId, step, cur, g.marks);
        PrepSteps.Hold from = PrepSteps.hold(sin);
        requireTarget(from);
        BoardMaterial cm = meetings.currentMaterial(bidCaseId, true);   // 잠금 읽기 — BID_PREP → BOARD_MATERIAL 순서(자료 경로와 같은 순서)
        if (cm == null || cm.getMaterialId() == null || !cm.getMaterialId().equals(in.getMaterialId())) {
            throw coded(400, "BAD_MATERIAL", "이 입찰 건의 현재 이사회 자료가 아닙니다.");
        }
        if (in.getSnapNo().intValue() != cm.getCurSnap()) {
            throw coded(409, "STALE_MATERIAL", "자료가 그 사이 바뀌었습니다. 새로 고친 뒤 다시 확인하세요.");
        }
        String taskCd = "ST_" + step;
        if (cur != null && cur.getMatId() != null && cur.getMatId().equals(in.getMaterialId())
                && cur.getMatSnapNo() != null && cur.getMatSnapNo().equals(in.getSnapNo())) {   // 같은 값 — 저장하지 않는다
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, taskCd, actor, ui);
            return outWithStage(bidCaseId, step, false, cur, g, curRev);
        }
        PrepStage n = follow(bidCaseId, step, cur, from, CHANGE_MATCHK, me, actor, ui);
        n.setMatId(in.getMaterialId()); n.setMatSnapNo(in.getSnapNo());
        insert(n);
        audit.record(bidCaseId, ACT_MATCHK, "OK", g.state, taskCd, actor, ui);
        return outWithStage(bidCaseId, step, true, n, g, n.getRevNo());
    }

    /** PUT …/stages/{FIN_COMMITTEE|BIZ_COMMITTEE}/result — 위원회 결과(빈 값이면 지움). 날짜가 plan 과 다르면 plan 개정도 같은 트랜잭션에서. */
    @Transactional
    public Map<String, Object> result(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.byCode(stepRaw);
        if (!PrepSteps.FIN_COMMITTEE.equals(step) && !PrepSteps.BIZ_COMMITTEE.equals(step)) { throw ApiException.notFound("stage step not found"); }
        if (in == null) { throw coded(400, "BAD_VALUE", "요청 본문이 필요합니다."); }
        int base = baseOf(in);
        String rc = in.getResultCd() == null ? "" : in.getResultCd();
        boolean clear = rc.trim().isEmpty();
        if (!clear && !"PASSED".equals(rc) && !"REJECTED".equals(rc)) { throw coded(400, "BAD_VALUE", "result_cd 가 올바르지 않습니다."); }   // 소문자·SCHEDULED 는 400, 입력값을 되풀이하지 않는다
        String agenda = null;
        String rawAgenda = in.getAgendaNo();
        if (rawAgenda != null && !rawAgenda.trim().isEmpty()) {
            if (clear) { throw coded(400, "AGENDA_NO_NOT_ALLOWED", "의안번호는 결과를 등록할 때만 입력할 수 있습니다."); }
            if (rawAgenda.indexOf('\n') >= 0 || rawAgenda.indexOf('\r') >= 0) { throw coded(400, "BAD_VALUE", "의안번호에 쓸 수 없는 문자가 있습니다."); }
            agenda = BoardMaterialService.checkedText(rawAgenda, BoardMaterialService.MAX_AGENDA_NO, "의안번호", false);   // 30자·제어문자 400, 개인정보 모양 422(068 이사회와 같은 규칙)
        }
        String reqDate = clear ? null : PrepPlanService.parseDate(in.getMeetingDate());
        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base) { throw stale(); }
        PrepMeetingDates.Meeting pm = meetings.resolveOne(bidCaseId, step, false);   // BID_PREP 잠금 안 — plan 쓰기도 같은 잠금이라 일반 읽기로 충분
        if (in.getPlanBaseRev() != null && pm.rev != in.getPlanBaseRev().intValue()) { throw PrepMeetingDates.stale(); }
        PrepSteps.StageIn sin = stageIn(bidCaseId, step, cur, g.marks);
        PrepSteps.Hold from = PrepSteps.hold(sin);
        requireTarget(from);
        String date = null;
        if (!clear) {
            date = reqDate != null ? reqDate : pm.date;   // 미정이면 pm.date 가 null
            if (date == null) { throw coded(400, "MEETING_DATE_REQUIRED", "개최일을 입력하세요. 개최일이 미정이면 결과를 저장할 수 없습니다."); }
        }
        String taskCd = "ST_" + step;
        boolean planChange = !clear && (pm.tbd || !date.equals(pm.date));
        String curRes = cur == null || cur.getResultCd() == null || cur.getResultCd().isEmpty() ? null : cur.getResultCd();
        boolean sameStage = Objects.equals(curRes, clear ? null : rc) && Objects.equals(cur == null ? null : cur.getAgendaNo(), agenda);
        if (sameStage && !planChange) {
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, taskCd, actor, ui);
            return outWithStage(bidCaseId, step, false, cur, g, curRev);
        }
        if (planChange) { meetings.append(bidCaseId, step, pm.rev, date, false, pm.date, me, actor, ui); }
        PrepStage saved = cur;
        int rev = curRev;
        if (!sameStage) {
            PrepStage n = follow(bidCaseId, step, cur, from, CHANGE_RESULT, me, actor, ui);
            n.setResultCd(clear ? null : rc); n.setAgendaNo(agenda);
            insert(n);
            saved = n; rev = n.getRevNo();
        }
        audit.record(bidCaseId, ACT_RESULT, "OK", g.state, taskCd, actor, ui);
        return outWithStage(bidCaseId, step, true, saved, g, rev);
    }

    /** POST …/stages/{step}/done — [다음] 완료. TARGET 이고 필수 구획이 모두 끝났을 때만(아니면 409 SECTIONS_OPEN). */
    @Transactional
    public Map<String, Object> done(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.byCode(stepRaw);
        if (step == null || !PrepSteps.isStageStep(step)) { throw ApiException.notFound("stage step not found"); }
        int base = baseOf(in);
        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base) { throw stale(); }
        PrepSteps.StageIn sin = stageIn(bidCaseId, step, cur, g.marks);
        PrepSteps.Hold from = PrepSteps.hold(sin);
        requireTarget(from);
        String taskCd = "ST_" + step;
        if (PrepSteps.DONE.equals(PrepSteps.state(sin))) {   // 이미 끝난 단계(옛 완료 포함) — 같은 값
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, taskCd, actor, ui);
            return outWithStage(bidCaseId, step, false, cur, g, curRev);
        }
        List<String> open = new ArrayList<String>();
        for (Map.Entry<String, Boolean> e : PrepSteps.sections(sin).entrySet()) {
            if (!e.getValue().booleanValue()) { open.add(e.getKey().toLowerCase(Locale.ROOT)); }
        }
        if (!open.isEmpty()) {
            Map<String, Object> d = new LinkedHashMap<String, Object>();
            d.put("code", "SECTIONS_OPEN"); d.put("message", "끝나지 않은 구획이 있어 다음으로 넘어갈 수 없습니다."); d.put("open_sections", open);
            throw ApiException.withDetail(409, d);
        }
        PrepStage n = follow(bidCaseId, step, cur, from, CHANGE_DONE, me, actor, ui);
        n.setDoneYn(1); n.setDoneSrc(PrepSteps.DONE_NEXT);
        insert(n);
        audit.record(bidCaseId, ACT_DONE, "OK", g.state, taskCd, actor, ui);
        return outWithStage(bidCaseId, step, true, n, g, n.getRevNo());
    }

    // ---- NEXT 145 서버 3b: 제시 금리 승인(영업관리부) RATE_PRE ----

    static final String CHANGE_RATE = "RATE";
    public static final String TASK_RATE_PRE = "ST_RATE_PRE";
    private static final List<String> RATE_CHOICES = Collections.unmodifiableList(Arrays.asList("APPROVED", "NON_TARGET", "UNKNOWN"));

    /**
     * PUT …/stages/RATE_PRE/approval — '승인 받음 / 대상 아님 / 확인 필요(되돌림)' + 승인일. 결재가 아니라 담당 영업의 <b>자기 진술</b> 기록이다(응답 self_reported:true).
     * 관문은 3a·4단계와 같다(담당 403 → 상태 409 → 끝난 건 409 CASE_CLOSED). <b>C1(IN_PROGRESS 로 묶기)은 적용하지 않는다</b> — RATE_PRE 는 결재 payload·T5 필수·claimPlan 선행조건이 아니다.
     * 이 단계가 결재·제출 선행조건이 되면 C1 을 다시 적용해야 한다(security 12-04).
     * 입력: choice 3값 밖 400 BAD_VALUE / APPROVED 인데 승인일 없음·형식 오류·범위 밖(오늘 KST 기준 미래 불가, 오늘-366일 하한) 400 BAD_DATE / NON_TARGET·UNKNOWN 에 승인일이 있으면 400 BAD_VALUE.
     * 오류 메시지에 입력값을 되풀이하지 않는다. base_rev 가 낡으면 409 STALE_STAGE, 같은 값이면 saved:false(STAGE_SAME), 아니면 개정을 더한다(추가 전용 — '승인 받음'→'대상 아님'도 막지 않고, 이전 개정은 이력으로 남는다).
     * 같은 값: APPROVED 는 현재 개정이 (TARGET·APPROVED·같은 승인일) / NON_TARGET 은 현재 개정이 명시 NON_TARGET / UNKNOWN 은 기록이 없거나 현재 개정이 UNKNOWN(추정 '대상 아님'인 건에 UNKNOWN 을 보내도 같은 값).
     * 감사: ST_RATE_PRE·STAGE_HOLD/STAGE_SAME — 승인일·파일명·본문은 싣지 않는다. 응답에 사번을 싣지 않는다.
     */
    @Transactional
    public Map<String, Object> approval(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, PrepRateIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.RATE_PRE;
        String choice = in == null ? null : in.getChoice();
        if (choice == null || !RATE_CHOICES.contains(choice)) { throw coded(400, "BAD_VALUE", "choice 가 올바르지 않습니다."); }   // 소문자·모르는 값 400, 입력값을 되풀이하지 않는다
        boolean hasDate = in.getApprovedOn() != null && !in.getApprovedOn().trim().isEmpty();
        String date = null;
        if ("APPROVED".equals(choice)) {
            if (!hasDate) { throw coded(400, "BAD_DATE", "승인일을 입력하세요."); }
            date = ratePreDate(in.getApprovedOn());
        } else if (hasDate) {
            throw coded(400, "BAD_VALUE", "승인일은 '승인 받음'일 때만 입력할 수 있습니다.");
        }
        Integer base = in.getBaseRev();
        if (base == null || base.intValue() < 0) { throw coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }

        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base.intValue()) { throw stale(); }
        String curHold = cur == null ? null : cur.getHoldCd();
        boolean same;
        if ("APPROVED".equals(choice)) {
            same = PrepSteps.H_TARGET.equals(curHold) && PrepSteps.R_APPROVED.equals(cur.getResultCd()) && date.equals(cur.getFactDate());
        } else if ("NON_TARGET".equals(choice)) {
            same = PrepSteps.H_NON_TARGET.equals(curHold);
        } else {
            same = !PrepSteps.H_TARGET.equals(curHold) && !PrepSteps.H_NON_TARGET.equals(curHold);   // 기록 없음 또는 UNKNOWN
        }
        if (same) {   // 저장하지 않는다
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, TASK_RATE_PRE, actor, ui);
            return rateOut(bidCaseId, false, g);
        }
        String to = "APPROVED".equals(choice) ? PrepSteps.H_TARGET : "NON_TARGET".equals(choice) ? PrepSteps.H_NON_TARGET : PrepSteps.H_UNKNOWN;
        PrepStage n = follow(bidCaseId, step, cur, new PrepSteps.Hold(to, false), CHANGE_RATE, me, actor, ui);
        n.setMatId(null); n.setMatSnapNo(null); n.setAgendaNo(null); n.setDoneYn(0); n.setDoneSrc(null);   // 이 단계는 자료 확인·의안번호·[다음] 완료를 쓰지 않는다
        n.setResultCd("APPROVED".equals(choice) ? PrepSteps.R_APPROVED : null);
        n.setFactDate(date);
        insert(n);
        audit.record(bidCaseId, ACT_HOLD, "OK", g.state, TASK_RATE_PRE, actor, ui);
        return rateOut(bidCaseId, true, g);
    }

    /** 승인일 — 엄격한 yyyy-MM-dd(2026-02-30 400), 오늘(KST, Times.todayKst) 기준 미래 불가·오늘-366일 하한. UTC 날짜로 비교하지 않는다(한국 오전 9시 전 오늘 날짜가 거절되는 것을 막는다). */
    static String ratePreDate(String raw) {
        String d = PrepPlanService.parseDate(raw);   // 형식·범위(-366일 ~ +3년) 400 BAD_DATE, 입력값 되풀이 없음
        if (d == null) { throw coded(400, "BAD_DATE", "승인일을 입력하세요."); }
        LocalDate day = LocalDate.parse(d);
        LocalDate today = LocalDate.parse(Times.todayKst());
        if (day.isAfter(today)) { throw coded(400, "BAD_DATE", "승인일은 오늘보다 뒤일 수 없습니다."); }
        if (day.isBefore(today.minusDays(366))) { throw coded(400, "BAD_DATE", "승인일은 1년 전까지만 적을 수 있습니다."); }
        return d;
    }

    /** 끝점 응답 — 저장 뒤 현재 모습. 사번 없음, self_reported:true(담당의 자기 진술이지 영업관리부 승인을 시스템이 확인한 것이 아니다). */
    private Map<String, Object> rateOut(String bid, boolean saved, PrepWriteGate.Opened g) {
        PrepStage fresh = stages.selectCurrentOne(bid, PrepSteps.RATE_PRE);
        Map<String, Object> v = ratePreView(bid, fresh, g.marks, true);
        Map<String, Object> m = out(bid, PrepSteps.RATE_PRE, saved, (String) v.get("hold_cd"), fresh == null ? 0 : fresh.getRevNo(), fresh);
        m.put("approved_on", v.get("approved_on"));
        m.put("by_name", v.get("by_name"));
        m.put("self_reported", Boolean.TRUE);
        m.put("stage", v);
        return m;
    }

    /** 상세 응답 stages.RATE_PRE — 사번 없음. hold_inferred=true 면 기록이 없거나 되돌려서 이사회를 이미 지난 옛 건으로 '대상 아님'을 추정한 값(저장 안 함). */
    private Map<String, Object> ratePreView(String bid, PrepStage cur, Map<String, String> marks, boolean canEdit) {
        PrepSteps.StageIn sin = ratePreIn(bid, cur, marks);
        PrepSteps.Hold h = PrepSteps.hold(sin);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("hold_cd", h.cd);
        m.put("hold_inferred", PrepSteps.ratePreInferred(sin));
        m.put("rev", cur == null ? 0 : cur.getRevNo());
        m.put("state", PrepSteps.state(sin));
        Map<String, Object> sec = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Boolean> e : PrepSteps.sections(sin).entrySet()) { sec.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue()); }
        m.put("sections", sec);
        m.put("approved_on", cur != null && PrepSteps.H_TARGET.equals(cur.getHoldCd()) ? cur.getFactDate() : null);
        m.put("doc_count", sin.docCount);
        m.put("by_name", cur == null ? null : cur.getActorName());
        m.put("saved_at", cur == null ? null : cur.getSavedAt());
        m.put("can_edit", canEdit);
        m.put("self_reported", Boolean.TRUE);
        return m;
    }

    /**
     * RATE_PRE 판정 입력 — DB 읽기만. 추정에 필요한 값(제안 확정 시각·BOARD 판정·BOARD 가 닫힌 시각)은 <b>명시 체크가 없고 제안 확정이 RATE_PRE_SINCE 이전일 때만</b> 읽는다(새 건·체크한 건은 BOARD 를 읽지 않는다).
     * BOARD 가 닫힌 시각 = BOARD 현재 개정의 SAVED_AT · 이사회 부서별 확인 3칸의 SAVED_AT · 이사회 자료 결과 등록·확정 로그 시각 중 <b>가장 늦은 것</b>(security P1-1 — 하나라도 SINCE 이후면 추정하지 않는다). 하나도 없으면 null.
     */
    private PrepSteps.StageIn ratePreIn(String bid, PrepStage cur, Map<String, String> caseMarks) {
        PrepSteps.StageIn in = new PrepSteps.StageIn(PrepSteps.RATE_PRE);
        in.rev = cur;
        in.docCount = preps.countValidAttachByTask(bid, PrepAttachService.KIND_RATE_PRE);
        boolean noChoice = cur == null || !(PrepSteps.H_TARGET.equals(cur.getHoldCd()) || PrepSteps.H_NON_TARGET.equals(cur.getHoldCd()));
        if (!noChoice) { return in; }
        BidPrep p = preps.selectPrep(bid);
        in.confirmedAt = p == null ? null : p.getConfirmedAt();
        if (in.confirmedAt == null || in.confirmedAt.compareTo(PrepSteps.RATE_PRE_SINCE) >= 0) { return in; }   // 새 건 — 추정 대상이 아니다(BOARD 를 읽지 않는다)
        PrepStage bcur = stages.selectCurrentOne(bid, PrepSteps.BOARD);
        in.boardState = PrepSteps.state(stageIn(bid, PrepSteps.BOARD, bcur, caseMarks));
        String latest = bcur == null ? null : bcur.getSavedAt();
        for (String col : PrepSteps.SUBS.get(PrepSteps.BOARD)) {
            PrepBoardCheck k = boardMarks.selectCurrentOne(bid, col);
            latest = later(latest, k == null ? null : k.getSavedAt());
        }
        in.boardClosedAt = later(latest, stages.selectBoardClosedAt(bid));
        return in;
    }

    private static String later(String a, String b) {
        if (a == null || a.isEmpty()) { return b == null || b.isEmpty() ? null : b; }
        return b != null && b.compareTo(a) > 0 ? b : a;
    }

    private static int baseOf(PrepStageIn in) {
        Integer b = in == null ? null : in.getBaseRev();
        if (b == null || b.intValue() < 0) { throw coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }
        return b.intValue();
    }

    /** 구획 끝점은 개최 여부가 TARGET 일 때만 — 대상 아님 409 STAGE_NON_TARGET, 아직 모름 409 HOLD_UNKNOWN. */
    private static void requireTarget(PrepSteps.Hold h) {
        if (PrepSteps.H_NON_TARGET.equals(h.cd)) { throw coded(409, "STAGE_NON_TARGET", "대상 아님으로 정한 단계입니다."); }
        if (!PrepSteps.H_TARGET.equals(h.cd)) { throw coded(409, "HOLD_UNKNOWN", "먼저 이 단계를 개최하는지 골라 주세요."); }
    }

    /** 새 개정 — 기준(현재 개정 또는 추정값)의 기록을 그대로 이어받고 이번 끝점이 바꾸는 칸만 호출자가 덮어쓴다. */
    private PrepStage follow(String bid, String step, PrepStage cur, PrepSteps.Hold from, String change, SysUser me, Actor actor, BoardUiIds.Ui ui) {
        PrepStage n = new PrepStage();
        n.setBidCaseId(bid); n.setStepCd(step); n.setRevNo((cur == null ? 0 : cur.getRevNo()) + 1); n.setChangeCd(change); n.setHoldCd(from.cd);
        if (cur != null) {
            n.setMatId(cur.getMatId()); n.setMatSnapNo(cur.getMatSnapNo()); n.setResultCd(cur.getResultCd()); n.setAgendaNo(cur.getAgendaNo());
            n.setDoneYn(cur.getDoneYn()); n.setDoneSrc(cur.getDoneSrc());
        } else {
            n.setDoneYn(from.legacyDone ? 1 : 0); n.setDoneSrc(from.legacyDone ? PrepSteps.DONE_LEGACY : null);
        }
        n.setActorEmpNo(me.getEmpNo()); n.setActorName(PrepBoardService.actorName(me));
        n.setEmpVerified(BoardMaterialService.verified(actor));
        n.setScreenId(ui.getScreen()); n.setButtonId(ui.getButton()); n.setUiValid(ui.isValid() ? 1 : 0);
        n.setSavedAt(Times.nowIso());
        return n;
    }

    private void insert(PrepStage n) {
        try { stages.insertStage(n); } catch (DuplicateKeyException e) { throw stale(); }
    }

    /** 끝점 응답 — 3a 의 out + 저장 뒤 그 단계의 상세 모습(stage). 사번은 싣지 않는다. */
    private Map<String, Object> outWithStage(String bid, String step, boolean saved, PrepStage row, PrepWriteGate.Opened g, int rev) {
        Map<String, Object> m = out(bid, step, saved, row == null ? null : row.getHoldCd(), rev, row);
        PrepMeetingDates.Meeting mt = meetings.resolve(Collections.singletonList(bid)).get(bid).get(step);
        PrepStage fresh = stages.selectCurrentOne(bid, step);
        m.put("hold_cd", fresh == null ? PrepSteps.hold(stageIn(bid, step, null, g.marks)).cd : fresh.getHoldCd());
        m.put("stage", stageView(bid, step, fresh, g.marks, mt, true));
        return m;
    }

    /** 상세 응답용 — 세 단계의 판정·구획·개최일. 이름만 싣고 사번은 싣지 않는다(security L3). 읽기만 한다. */
    public Map<String, Object> stagesView(String bid, String caseState, boolean assignee) {
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bid)) { marks.put(k.getColCd(), k.getMarkCd()); }
        boolean canEdit = assignee && PrepBoardService.CHECK_STATES.contains(caseState) && !PrepStage5.isFinal(marks);
        Map<String, PrepMeetingDates.Meeting> mt = meetings.resolve(Collections.singletonList(bid)).get(bid);
        Map<String, PrepStage> curs = new HashMap<String, PrepStage>();
        for (PrepStage s : stages.selectCurrentOf(bid)) { curs.put(s.getStepCd(), s); }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (String step : PrepSteps.MEETING_STEPS) {
            out.put(step, stageView(bid, step, curs.get(step), marks, mt.get(step), canEdit));
        }
        out.put(PrepSteps.RATE_PRE, ratePreView(bid, curs.get(PrepSteps.RATE_PRE), marks, canEdit));   // NEXT 145 — ORDER 밖 기록 단계(사번 없음, self_reported)
        return out;
    }

    private Map<String, Object> stageView(String bid, String step, PrepStage cur, Map<String, String> marks, PrepMeetingDates.Meeting mt, boolean canEdit) {
        PrepSteps.StageIn sin = stageIn(bid, step, cur, marks);
        PrepSteps.Hold h = PrepSteps.hold(sin);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("hold_cd", h.cd);
        m.put("hold_inferred", cur == null);   // true = 기록이 없어 옛 칸으로 추정한 값
        m.put("rev", cur == null ? 0 : cur.getRevNo());
        m.put("state", PrepSteps.state(sin));
        Map<String, Object> sec = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Boolean> e : PrepSteps.sections(sin).entrySet()) { sec.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue()); }
        m.put("sections", sec);
        m.put("done", cur != null ? cur.getDoneYn() == 1 : h.legacyDone);
        m.put("done_stale", PrepSteps.doneStale(sin));
        Map<String, Object> meeting = new LinkedHashMap<String, Object>();
        meeting.put("date", mt == null ? null : mt.date); meeting.put("tbd", mt != null && mt.tbd); meeting.put("rev", mt == null ? 0 : mt.rev);
        m.put("meeting", meeting);
        if (PrepSteps.BOARD.equals(step)) {
            m.put("mat_check_stale", PrepSteps.matCheckStale(sin));
            Map<String, Object> mc = new LinkedHashMap<String, Object>();
            mc.put("material_id", cur == null ? null : cur.getMatId()); mc.put("snap_no", cur == null ? null : cur.getMatSnapNo());
            m.put("mat_check", mc);
        } else {
            Map<String, Object> rs = new LinkedHashMap<String, Object>();
            rs.put("result_cd", cur == null ? null : cur.getResultCd()); rs.put("agenda_no", cur == null ? null : cur.getAgendaNo());
            m.put("result", rs);
        }
        m.put("can_edit", canEdit);
        String[] block = PrepSteps.H_NON_TARGET.equals(h.cd) ? null : nonTargetBlock(bid, step, cur);
        m.put("block_non_target", block == null ? null : block[0]);   // 대상 아님으로 못 바꾸는 이유 코드(없으면 null)
        m.put("by_name", cur == null ? null : cur.getActorName());
        m.put("saved_at", cur == null ? null : cur.getSavedAt());
        return m;
    }

    private static boolean hasRecord(PrepStage r) {
        return r != null && (hasResult(r) || r.getMatId() != null);
    }

    /** 위원회 결과(RESULT_CD)가 있는가 — 결과 끝점은 단계 4 라 지금은 늘 없다(판정 함수만 먼저 연결). */
    static boolean hasResult(PrepStage r) {
        return r != null && r.getResultCd() != null && !r.getResultCd().isEmpty();
    }

    private void requireNoRecordsForNonTarget(String bid, String step, PrepStage cur) {
        String[] b = nonTargetBlock(bid, step, cur);
        if (b != null) { throw coded(409, b[0], b[1]); }
    }

    /** 대상 아님으로 바꾸는 것을 막는 이유 {코드, 문구} — 막을 것이 없으면 null(상세의 block_non_target 도 이 코드를 쓴다). */
    private String[] nonTargetBlock(String bid, String step, PrepStage cur) {
        if (PrepSteps.BOARD.equals(step)) {
            BoardMaterial m = meetings.currentMaterial(bid, false);   // 현재 자료(최신 연도·최신 id) 상태가 먼저
            if (m != null) {
                String st = m.getStatusCd();
                if (BoardMaterialService.PREP.equals(st) || BoardMaterialService.DRAFT.equals(st)) {
                    return new String[]{"BOARD_DOC_DRAFT", "작성 중인 이사회 자료가 있습니다. 자료를 정리한 뒤 바꾸세요."};
                }
                return new String[]{"BOARD_DOC_IN_FLIGHT", "결재 중이거나 확정된 이사회 자료가 있어 대상 아님으로 바꿀 수 없습니다."};
            }
            if (preps.countBoardConfirmed(bid) > 0) {   // 현재 자료는 없는데 옛 연도 확정 자료로 T5 가 완료인 경우
                return new String[]{"BOARD_DOC_DONE", "이사회 자료가 확정되어 대상 아님으로 바꿀 수 없습니다."};
            }
        } else if (hasResult(cur)) {
            return new String[]{"COMMITTEE_RESULT_SET", "위원회 결과가 등록되어 대상 아님으로 바꿀 수 없습니다."};
        }
        return null;
    }

    /** 판정 입력 — DB 읽기만(건 잠금 뒤라 최신). 손 칸 mark 는 단계 칸(위원회)·이사회 3칸, T5 는 확정 자료 수로 추정한다(PrepService 판정과 같은 근거). */
    private PrepSteps.StageIn stageIn(String bid, String step, PrepStage cur, Map<String, String> caseMarks) {
        PrepSteps.StageIn in = new PrepSteps.StageIn(step);
        in.rev = cur;
        Map<String, String> marks = new HashMap<String, String>(caseMarks);
        List<String> cols = PrepSteps.BOARD.equals(step) ? PrepSteps.SUBS.get(PrepSteps.BOARD) : Collections.singletonList(step);
        for (String c : cols) {
            PrepBoardCheck k = boardMarks.selectCurrentOne(bid, c);
            if (k != null) { marks.put(c, k.getMarkCd()); }
        }
        in.marks = marks;
        PrepMeetingDates.Meeting mt = meetings.resolveOne(bid, step, false);   // 개최일 단일 읽기 — 구획 '개최일자' 판정(날짜 또는 미정)
        in.planDate = mt.date; in.planTbd = mt.tbd;
        if (PrepSteps.BOARD.equals(step)) {
            BoardMaterial m = meetings.currentMaterial(bid, false);
            in.matExists = m != null;
            if (m != null) { in.matId = m.getMaterialId(); in.matSnapNo = Integer.valueOf(m.getCurSnap()); in.matResult = m.getResultCd(); }
            Map<String, PrepSteps.Task> tasks = new HashMap<String, PrepSteps.Task>();
            tasks.put("T5", new PrepSteps.Task("REQUIRED", preps.countBoardConfirmed(bid) > 0 ? "DONE" : "TODO"));
            in.tasks = tasks;
        }
        return in;
    }

    private static Map<String, Object> out(String bid, String step, boolean saved, String holdCd, int rev, PrepStage row) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("bid_case_id", bid);
        m.put("step_cd", step);
        m.put("saved", saved);
        m.put("hold_cd", holdCd);
        m.put("rev_no", rev);
        m.put("saved_at", row == null ? null : row.getSavedAt());
        return m;   // 사번·이름은 싣지 않는다(security L3)
    }

    /** 새 호출자용 — 이 건의 세 단계 HOLD 가 명시 개정으로 NON_TARGET 인가(개정이 없으면 false — 기존 동작을 바꾸지 않는다). */
    static boolean isExplicitNonTarget(PrepStage r) {
        return r != null && PrepSteps.H_NON_TARGET.equals(r.getHoldCd());
    }

    private static ApiException stale() { return coded(409, "STALE_STAGE", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요."); }

    private static ApiException coded(int status, String code, String message) { return PrepWriteGate.coded(status, code, message); }
}
