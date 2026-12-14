package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BoardMaterial;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtRow;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtSet;
import com.kbstar.kgi.ggreport.web.domain.PrepStage;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepStageIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepCmtMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepStageMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * [단계 4] 구획 끝점 3개 추가 — mat-check(이사회 자료 확인) · 위원회 result(결과) · done([다음] 완료). 모두 같은 관문·개정·STALE_STAGE·같은 값 saved:false 규칙이다.
 * mat-check: 이사회·TARGET 일 때만, 자료가 그 건의 '현재 자료'(PrepMeetingDates.currentMaterial)이고 snap 이 현재 버전일 때만(다른 건 자료 400 BAD_MATERIAL, 낡은 snap 409 STALE_MATERIAL).
 * result: 위원회·TARGET 일 때만, PASSED|REJECTED(빈 값이면 결과 지움), 날짜를 받지 않는다(사용자 12-05 — 개최일은 구획 1 plan 에만 있고 결과 저장은 plan 을 덮어쓰지 않는다),
 * 의안번호는 이사회 의결과 같은 검사(30자·제어문자 400·개인정보 422). done: TARGET·필수 구획이 모두 끝났을 때만(아니면 409 SECTIONS_OPEN), DONE_SRC=NEXT.
 * 상세 응답용 {@link #stagesView} 는 이름만 싣고 사번은 싣지 않는다(security L3).
 *
 * [단계 3a] 5·6·7단계(재무·사업 위원회·이사회) 개최 여부 고르기(NEXT 143 단계 3a, 079 BID_PREP_STAGE). 한 줄 = 그 단계의 완전한 현재 모습 한 개정(추가 전용).
 * 순서: {@link PrepWriteGate#open}(403 → BID_PREP 잠금 → 상태 409 → 끝난 건 409) → 단계 404·본문 400 → 개정 409 STALE_STAGE → 같은 값 saved:false(STAGE_SAME) →
 * C1(이사회 비대상 진입·이탈은 IN_PROGRESS 만, 409 PLAN_LOCKED) → 바꾸기 규칙 → INSERT(PK 중복도 409) + STAGE_HOLD 감사(같은 트랜잭션).
 * 바꾸기 규칙: →NON_TARGET 은 이사회 자료가 결재 중·확정이면 막고(BOARD_DOC_IN_FLIGHT·DONE, 작성 중 자료는 보관하고 통과 — 12-15), 위원회는 결과가 있으면 막는다(COMMITTEE_RESULT_SET) / NON_TARGET→TARGET 은 늘 가능 /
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
    private final PrepCmtMapper sheets;   // 091 위원회 승인안(읽기만 — 쓰기는 PrepCmtSheetService)

    public PrepStageService(PrepWriteGate gate, PrepStageMapper stages, PrepBoardMapper boardMarks, PrepMapper preps,
                            PrepMeetingDates meetings, PrepAudit audit, PrepCmtMapper sheets) {
        this.gate = gate; this.stages = stages; this.boardMarks = boardMarks; this.preps = preps;
        this.meetings = meetings; this.audit = audit; this.sheets = sheets;
    }

    /** 감사 TASK_CD(ST_ + 단계) — 컨트롤러용. 세 단계가 아니면 null(원문을 저장하지 않는다). */
    public static String taskTag(String stepRaw) {
        String step = PrepSteps.byCode(stepRaw);
        return step != null && PrepSteps.isHoldStep(step) ? "ST_" + step : null;
    }

    @Transactional
    public Map<String, Object> hold(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.byCode(stepRaw);
        if (step == null || !PrepSteps.isHoldStep(step)) { throw ApiException.notFound("stage step not found"); }   // 12-06 — 금리 승인도 위원회와 같은 3값
        String to = in == null ? null : in.getHoldCd();
        if (to == null || !HOLDS.contains(to)) { throw coded(400, "BAD_VALUE", "hold_cd 가 올바르지 않습니다."); }
        Integer base = in.getBaseRev();
        if (base == null || base.intValue() < 0) { throw coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }

        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base.intValue()) { throw stale(); }
        PrepSteps.StageIn sin = stageIn(bidCaseId, step, cur, g.marks);
        PrepSteps.Hold from = PrepSteps.hold(sin);
        boolean rate = PrepSteps.RATE_PRE.equals(step);
        // 금리 승인은 '고른 값(기록)'끼리 비교한다(12-04 와 같다) — 추정 '대상 아님'을 명시로 고르면 기록을 남기고, 기록 없음에 '확인 필요'는 같은 값
        String fromCd = rate ? chosenHold(cur) : from.cd;
        String taskCd = "ST_" + step;
        if (fromCd.equals(to)) {   // 같은 값 — 저장하지 않는다
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, taskCd, actor, ui);
            return out(bidCaseId, step, false, from.cd, curRev, cur);
        }
        PrepWriteGate.requireHoldChangeAllowed(step, g.state, PrepSteps.H_NON_TARGET.equals(to) || PrepSteps.H_NON_TARGET.equals(from.cd));
        boolean doneMarked = cur != null ? cur.getDoneYn() == 1 : from.legacyDone;
        if (PrepSteps.H_NON_TARGET.equals(to)) { requireNoRecordsForNonTarget(bidCaseId, step, cur); }
        boolean records = rate   // 금리 승인: 승인일은 막지 않고(위원회 개최일과 같다) 완료 표시·옛 완료·승인안만 막는다
                ? doneMarked || PrepSteps.ratePreLegacyDone(sin) || hasSheets(bidCaseId, step)
                : doneMarked || hasRecord(cur) || hasSheets(bidCaseId, step);
        if (PrepSteps.H_UNKNOWN.equals(to) && records) {
            throw coded(409, "HAS_RECORDS", "결과·승인안·자료 확인·완료 기록이 있어 '아직 모름'으로 되돌릴 수 없습니다.");
        }
        PrepStage n = new PrepStage();   // 기준(현재 개정 또는 추정값)의 구획 기록을 그대로 이어받는다 — 이번 개정은 개최 여부만 바꾼다
        n.setBidCaseId(bidCaseId); n.setStepCd(step); n.setRevNo(curRev + 1); n.setChangeCd(CHANGE_HOLD); n.setHoldCd(to);
        if (cur != null) {
            n.setMatId(cur.getMatId()); n.setMatSnapNo(cur.getMatSnapNo()); n.setResultCd(cur.getResultCd()); n.setAgendaNo(cur.getAgendaNo());
            n.setDoneYn(cur.getDoneYn()); n.setDoneSrc(cur.getDoneSrc());
            n.setFactDate(cur.getFactDate());   // 087 — 금리 승인 승인일을 이어받는다(위원회·이사회는 늘 NULL)
            n.setConsultationCd(cur.getConsultationCd());
            if (rate) { keepRateResult(n, sin); }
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

    public static final String ACT_CONSULTATION = "STAGE_CONSULT";

    @Transactional
    public Map<String, Object> saveConsultation(SysUser me, Actor actor, BoardUiIds.Ui ui, String bid, String step, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bid);
        if (!PrepSteps.FIN_COMMITTEE.equals(step)) { throw ApiException.notFound("stage step not found"); }
        String choice = in == null ? null : in.getConsultationCd();
        if (!"LEAD_DEPT".equals(choice) && !"PRICE_COMMITTEE".equals(choice) && !"SUB_ALCO".equals(choice)) {
            throw coded(400, "BAD_VALUE", "협의대상을 선택해 주세요.");
        }
        int base = baseOf(in);
        PrepStage cur = stages.selectCurrentOne(bid, step);
        int rev = cur == null ? 0 : cur.getRevNo();
        if (rev != base) { throw stale(); }
        PrepSteps.Hold hold = PrepSteps.hold(stageIn(bid, step, cur, g.marks));
        if (cur != null && choice.equals(cur.getConsultationCd())) {
            audit.record(bid, ACT_SAME, "OK", g.state, taskTag(step), actor, ui);
            return out(bid, step, false, hold.cd, rev, cur);
        }
        PrepStage next = follow(bid, step, cur, hold, "CONSULT", me, actor, ui);
        next.setConsultationCd(choice);
        insert(next);
        audit.record(bid, ACT_CONSULTATION, "OK", g.state, taskTag(step), actor, ui);
        return out(bid, step, true, hold.cd, next.getRevNo(), next);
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
        if (cm.getCurSnap() < 1) {   // 12-11 (10)-5 — 저장본이 없으면(버전 0) 확인할 숫자가 없다
            throw coded(409, "MATERIAL_NOT_SAVED", "저장한 이사회 자료가 없어 확인할 수 없습니다. 이사회 자료 작성 화면에서 먼저 저장하세요.");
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

    /**
     * PUT …/stages/{FIN_COMMITTEE|BIZ_COMMITTEE}/result — 위원회 결과(빈 값이면 지움). 사용자 12-05: 날짜를 받지 않는다 —
     * 개최일은 구획 1(BID_PREP_PLAN)에만 있고, 결과 저장은 plan 을 덮어쓰지 않는다(meeting_date·plan_base_rev 는 읽지 않는다). 개최일이 미정·없음이어도 저장한다.
     */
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
        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base) { throw stale(); }
        PrepSteps.StageIn sin = stageIn(bidCaseId, step, cur, g.marks);
        PrepSteps.Hold from = PrepSteps.hold(sin);
        requireTarget(from);
        String taskCd = "ST_" + step;
        String curRes = cur == null || cur.getResultCd() == null || cur.getResultCd().isEmpty() ? null : cur.getResultCd();
        if (Objects.equals(curRes, clear ? null : rc) && Objects.equals(cur == null ? null : cur.getAgendaNo(), agenda)) {
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, taskCd, actor, ui);
            return outWithStage(bidCaseId, step, false, cur, g, curRev);
        }
        PrepStage n = follow(bidCaseId, step, cur, from, CHANGE_RESULT, me, actor, ui);
        n.setResultCd(clear ? null : rc); n.setAgendaNo(agenda);
        insert(n);
        audit.record(bidCaseId, ACT_RESULT, "OK", g.state, taskCd, actor, ui);
        return outWithStage(bidCaseId, step, true, n, g, n.getRevNo());
    }

    /** POST …/stages/{step}/done — [다음] 완료. TARGET 이고 필수 구획이 모두 끝났을 때만(아니면 409 SECTIONS_OPEN). */
    @Transactional
    public Map<String, Object> done(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.byCode(stepRaw);
        if (step == null || !PrepSteps.isHoldStep(step)) { throw ApiException.notFound("stage step not found"); }   // 12-06 — 금리 승인도 [다음] 완료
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
        if (PrepSteps.RATE_PRE.equals(step)) { keepRateResult(n, sin); }
        insert(n);
        audit.record(bidCaseId, ACT_DONE, "OK", g.state, taskCd, actor, ui);
        return outWithStage(bidCaseId, step, true, n, g, n.getRevNo());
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
            n.setFactDate(cur.getFactDate());   // 087 — 금리 승인 승인일을 이어받는다(위원회·이사회는 늘 NULL)
            n.setConsultationCd(cur.getConsultationCd());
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
        if (PrepSteps.RATE_PRE.equals(step)) { return rateOut(bid, saved, row, rev); }   // 12-06 — 금리 승인은 개최일(plan) 대신 승인일·승인 문서 모양
        Map<String, Object> m = out(bid, step, saved, row == null ? null : row.getHoldCd(), rev, row);
        PrepMeetingDates.Meeting mt = meetings.resolve(Collections.singletonList(bid)).get(bid).get(step);
        PrepStage fresh = stages.selectCurrentOne(bid, step);
        m.put("hold_cd", fresh == null ? PrepSteps.hold(stageIn(bid, step, null, g.marks)).cd : fresh.getHoldCd());
        m.put("stage", stageView(bid, step, fresh, g.marks, mt, true, true));
        return m;
    }

    /** 상세 응답용 — 세 단계의 판정·구획·개최일. 이름만 싣고 사번은 싣지 않는다(security L3). 읽기만 한다. */
    public Map<String, Object> stagesView(String bid, String caseState, String confirmedAt, boolean assignee, boolean leadMemo) {
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bid)) { marks.put(k.getColCd(), k.getMarkCd()); }
        return stagesView(bid, caseState, confirmedAt, assignee, leadMemo, marks);
    }

    /** 184 ① — 목록이 끝남 판정 칸(PROPOSAL_SUBMIT·RESULT·CEREMONY·AGREE_LEGAL 현재 값)을 이미 읽었으면 그 맵을 넘겨 건마다 질의하지 않는다. */
    public Map<String, Object> stagesView(String bid, String caseState, String confirmedAt, boolean assignee, boolean leadMemo,
                                          Map<String, String> marks) {
        boolean open = PrepBoardService.CHECK_STATES.contains(caseState) && !PrepStage5.isFinal(marks);
        boolean canEdit = assignee && open;
        boolean canMemo = (assignee || leadMemo) && open;   // 12-06 — 위원회 승인안 메모는 활성 담당자 + 그 건을 읽는 자기 팀 영업팀장
        Map<String, PrepMeetingDates.Meeting> mt = meetings.resolve(Collections.singletonList(bid)).get(bid);
        Map<String, PrepStage> curs = new HashMap<String, PrepStage>();
        for (PrepStage s : stages.selectCurrentOf(bid)) { curs.put(s.getStepCd(), s); }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (String step : PrepSteps.MEETING_STEPS) {
            out.put(step, stageView(bid, step, curs.get(step), marks, mt.get(step), canEdit, canMemo));
        }
        out.put(PrepSteps.RATE_PRE, rateView(bid, confirmedAt, canEdit, canMemo));   // NEXT 145 — 12-06 위원회와 같은 틀(승인안·메모 포함)
        return out;
    }

    private Map<String, Object> stageView(String bid, String step, PrepStage cur, Map<String, String> marks, PrepMeetingDates.Meeting mt, boolean canEdit, boolean canMemo) {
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
        if (PrepSteps.FIN_COMMITTEE.equals(step)) {
            m.put("consultation_cd", cur == null ? null : cur.getConsultationCd());
        }
        if (PrepSteps.BOARD.equals(step)) {
            m.put("mat_check_stale", PrepSteps.matCheckStale(sin));
            Map<String, Object> mc = new LinkedHashMap<String, Object>();
            mc.put("material_id", cur == null ? null : cur.getMatId()); mc.put("snap_no", cur == null ? null : cur.getMatSnapNo());
            m.put("mat_check", mc);
        } else {
            Map<String, Object> rs = new LinkedHashMap<String, Object>();
            rs.put("result_cd", cur == null ? null : cur.getResultCd()); rs.put("agenda_no", cur == null ? null : cur.getAgendaNo());
            m.put("result", rs);
            String kind = PrepCmtSheet.kindOf(step);   // 사용자 12-05 — 구획 2 승인안(지운 세트 제외, 이름만·사번 없음)
            m.put("sheet_kind", kind);
            m.put("sheets", PrepCmtSheet.view(kind, sheets.selectCurrentSets(bid, step), sheets.selectCurrentRows(bid, step), sheets.selectMemos(bid, step)));
            m.put("can_memo", canMemo);   // 12-06 — 담당자 또는 자기 팀 영업팀장. 표 저장·삭제·결과·개최일은 can_edit(담당자만)
        }
        m.put("can_edit", canEdit);
        String[] block = PrepSteps.H_NON_TARGET.equals(h.cd) ? null : nonTargetBlock(bid, step, cur);
        m.put("block_non_target", block == null ? null : block[0]);   // 대상 아님으로 못 바꾸는 이유 코드(없으면 null)
        m.put("by_name", cur == null ? null : cur.getActorName());
        m.put("saved_at", cur == null ? null : cur.getSavedAt());
        return m;
    }

    // ---- NEXT 145: 제시 금리 승인(영업관리부) RATE_PRE — 12-06 사용자: 가격결정위원회와 같은 구성 ----
    // 결재가 아니다 — 담당 영업의 자기 기록(self_reported). 상태 3값은 hold 끝점(위원회와 같다), 구획 1 승인일자는 approved-on(087 FACT_DATE),
    // 구획 2 금리 승인안은 091 표(STEP_CD 'RATE_PRE' — 가결위 승인안과 값을 서로 가져오지 않는다, 12-05), 구획 3·4 는 첨부(RATE_DOC·RATE_PRE), 완료는 done([다음]).
    // 12-04 의 PUT …/approval 은 없앴다 — 화면이 부르지 않았고, 남기면 승인안·[다음]·SHEETS_EXIST·HAS_RECORDS 를 건너뛰는 두 번째 쓰기 길이 된다.
    // 그 끝점이 쓴 개정(CHANGE_CD RATE·RESULT_CD APPROVED)은 PrepSteps.ratePreLegacyDone 으로만 읽고, 새 개정은 그 자격이 있을 때만 RESULT_CD 를 이어받는다(keepRateResult).
    // C1(IN_PROGRESS 로 묶기)은 적용하지 않는다: 결재 근거·T5·제출 선행조건이 아니다(security 답 3).
    // 승인안 생성의 PLAN_REQUIRED(개최일자 선행)는 금리 승인에 적용하지 않는다(사용자 12-06) — 대상만 골라 있으면 승인일 없이도 승인안을 만든다.
    public static final String RATE_TASK = "ST_" + PrepSteps.RATE_PRE;
    public static final String ACT_DATE = "STAGE_DATE";
    static final String CHANGE_DATE = "DATE";

    /**
     * 새 개정이 옛 RESULT_CD(APPROVED)를 이어받는 것은 쓰기 직전 판정(sin)이 '옛 완료'일 때만(security 12-06 (a)). 아니면 null — 자격을 한 번 잃으면 다시 얻지 못한다.
     * sin 은 쓰기 직전(현재 개정) 기준이다.
     */
    private static void keepRateResult(PrepStage n, PrepSteps.StageIn sin) {
        if (!PrepSteps.ratePreLegacyDone(sin)) { n.setResultCd(null); }
    }

    /**
     * PUT …/stages/RATE_PRE/approved-on — 구획 1 승인일자(사용자 12-06 Q1: 실제 승인을 받은 날, '미정' 없음). 빈 문자열이면 지운다.
     * 순서: 관문(403 → BID_PREP 잠금 → 409 STATE_CHANGED → 409 CASE_CLOSED) → 단계 404 → 본문 400(BAD_DATE 형식) → 409 STALE_STAGE →
     * 대상 409(STAGE_NON_TARGET·HOLD_UNKNOWN) → 같은 값 saved:false(STAGE_SAME, 범위 검사 없음) → 범위 400(오늘 KST ~ 366일 전) → INSERT + STAGE_DATE 감사(같은 트랜잭션).
     * 감사·접근 이력에 날짜를 싣지 않는다.
     */
    @Transactional
    public Map<String, Object> saveApprovedOn(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepStageIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = PrepSteps.byCode(stepRaw);
        if (!PrepSteps.RATE_PRE.equals(step)) { throw ApiException.notFound("stage step not found"); }
        if (in == null || in.getApprovedOn() == null) { throw coded(400, "BAD_DATE", "승인일을 입력하세요."); }
        String raw = in.getApprovedOn().trim();
        LocalDate day = raw.isEmpty() ? null : parseDay(raw);   // 형식만 먼저 — 범위(366일)는 같은 값 판정 뒤(저장된 옛 값 재전송 허용)
        String date = day == null ? null : day.toString();
        int base = baseOf(in);
        PrepStage cur = stages.selectCurrentOne(bidCaseId, step);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base) { throw stale(); }
        PrepSteps.StageIn sin = stageIn(bidCaseId, step, cur, g.marks);
        PrepSteps.Hold from = PrepSteps.hold(sin);
        requireTarget(from);
        if (Objects.equals(blankToNull(cur == null ? null : cur.getFactDate()), date)) {
            audit.record(bidCaseId, ACT_SAME, "OK", g.state, RATE_TASK, actor, ui);
            return rateOut(bidCaseId, false, cur, curRev);
        }
        if (day != null) { checkRange(day); }
        PrepStage n = follow(bidCaseId, step, cur, from, CHANGE_DATE, me, actor, ui);
        n.setFactDate(date);
        keepRateResult(n, sin);
        insert(n);
        audit.record(bidCaseId, ACT_DATE, "OK", g.state, RATE_TASK, actor, ui);
        return rateOut(bidCaseId, true, n, n.getRevNo());
    }

    /** 승인일 — 엄격한 yyyy-MM-dd, 오늘(KST)보다 뒤 불가, 오늘−366일보다 앞 불가. 입력값을 메시지에 되풀이하지 않는다. */
    static String approvedOn(String raw) {
        LocalDate d = parseDay(raw);
        checkRange(d);
        return d.toString();
    }

    /** 승인일 형식만 검사(범위는 {@link #checkRange}). */
    private static LocalDate parseDay(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) { throw coded(400, "BAD_DATE", "승인일을 입력하세요."); }
        LocalDate d;
        try {
            if (!s.matches("\\d{4}-\\d{2}-\\d{2}")) { throw new DateTimeParseException("x", s, 0); }
            d = LocalDate.parse(s);   // STRICT — 2026-02-30 거부
        } catch (DateTimeParseException e) {
            throw coded(400, "BAD_DATE", "승인일은 yyyy-MM-dd 형식으로 적어야 합니다.");
        }
        return d;
    }

    private static void checkRange(LocalDate d) {
        LocalDate today = LocalDate.parse(Times.todayKst());
        if (d.isAfter(today)) { throw coded(400, "BAD_DATE", "승인일은 오늘보다 뒤일 수 없습니다."); }
        if (d.isBefore(today.minusDays(366))) { throw coded(400, "BAD_DATE", "승인일은 1년 전부터 오늘까지만 적을 수 있습니다."); }
    }

    private static String blankToNull(String v) { return v == null || v.isEmpty() ? null : v; }

    /** 기록된 개최 여부(없거나 비면 UNKNOWN) — 금리 승인 hold 의 같은 값 판정용(추정은 보지 않는다). */
    private static String chosenHold(PrepStage cur) {
        String c = cur == null ? null : cur.getHoldCd();
        return c == null || c.isEmpty() ? PrepSteps.H_UNKNOWN : c;
    }

    /** 끝점 응답 — out + 저장 뒤 모습(stage). 담당자 경로 전용(can_edit·can_memo true). 사번은 싣지 않는다. */
    private Map<String, Object> rateOut(String bid, boolean saved, PrepStage row, int rev) {
        BidPrep p = preps.selectPrep(bid);   // 건 잠금 뒤의 읽기
        Map<String, Object> stage = rateView(bid, p == null ? null : p.getConfirmedAt(), true, true);
        Map<String, Object> m = out(bid, PrepSteps.RATE_PRE, saved, (String) stage.get("hold_cd"), rev, row);
        m.put("stage", stage);
        return m;
    }

    /** 상세·끝점용 — 건 하나 단일 읽기(승인안 세트·행·메모 포함). */
    private Map<String, Object> rateView(String bid, String confirmedAt, boolean canEdit, boolean canMemo) {
        PrepStage cur = stages.selectCurrentOne(bid, PrepSteps.RATE_PRE);
        List<PrepCmtSet> sets = sheets.selectCurrentSets(bid, PrepSteps.RATE_PRE);
        List<PrepCmtRow> rows = sheets.selectCurrentRows(bid, PrepSteps.RATE_PRE);
        PrepSteps.StageIn in = rateInOne(bid, cur, confirmedAt, sets, rows);
        List<Map<String, Object>> view = PrepCmtSheet.view(PrepCmtSheet.RATE, sets, rows, sheets.selectMemos(bid, PrepSteps.RATE_PRE));
        String[] block = rateBlock(in.docCount, PrepCmtSheet.liveCount(sets));
        return rateDetail(in, canEdit, canMemo, view, block == null ? null : block[0]);
    }

    /** 판정 입력(건 하나) — 추정 입력(이사회 3칸·BOARD 개정·이사회 자료 요약·문서 수) + 승인안 두 표시. */
    private PrepSteps.StageIn rateInOne(String bid, PrepStage cur, String confirmedAt, List<PrepCmtSet> sets, List<PrepCmtRow> rows) {
        Map<String, PrepBoardCheck> cells = new HashMap<String, PrepBoardCheck>();
        for (String c : PrepSteps.SUBS.get(PrepSteps.BOARD)) {
            PrepBoardCheck k = boardMarks.selectCurrentOne(bid, c);
            if (k != null) { cells.put(c, k); }
        }
        List<PrepCaseAgg> ms = preps.selectBoardMatSummary(bid);
        PrepSteps.StageIn in = rateIn(cur, confirmedAt, stages.selectCurrentOne(bid, PrepSteps.BOARD),
                cells, ms.isEmpty() ? null : ms.get(0), preps.countValidAttachByTask(bid, PrepAttachService.KIND_RATE_PRE),
                preps.countValidAttachByTask(bid, PrepAttachService.KIND_RATE_DOC));
        in.sheetEver = sets != null && !sets.isEmpty();
        in.sheetReady = PrepCmtSheet.ready(PrepCmtSheet.RATE, rows);
        return in;
    }

    /** 현황 표용(12-08) — [다음] 완료 표시가 남은 세 단계("건|단계", 대상인 개정만). 질의 1회. 색 판정에만 쓴다. */
    public Set<String> doneMeetingStages() {
        Set<String> out = new HashSet<String>();
        for (PrepStage s : stages.selectCurrentAll()) {
            if (PrepSteps.isStageStep(s.getStepCd()) && PrepSteps.H_TARGET.equals(s.getHoldCd()) && s.getDoneYn() == 1) {
                out.add(s.getBidCaseId() + "|" + s.getStepCd());
            }
        }
        return out;
    }

    /** 현황 표용(시나리오 ⑮) — 위원회 두 단계의 현재 개정 개최 여부("건|단계" → HOLD_CD). 개정이 없으면 항목 없음. 질의 1회. */
    public Map<String, String> committeeHolds() {
        Map<String, String> out = new HashMap<String, String>();
        for (PrepStage s : stages.selectCurrentAll()) {
            if (PrepSteps.FIN_COMMITTEE.equals(s.getStepCd()) || PrepSteps.BIZ_COMMITTEE.equals(s.getStepCd())) {
                out.put(s.getBidCaseId() + "|" + s.getStepCd(), s.getHoldCd());
            }
        }
        return out;
    }

    /** 현황 표용 — 건마다 금리 승인 칸. 질의 5회(단계 현재 개정 전부·이사회 자료 요약·승인 문서 수·담당자 파일 수·승인안 표시). checks = 표가 이미 읽은 칸 현재 값(이사회 3칸·저장 시각). */
    public Map<String, Map<String, Object>> rateCells(List<BidPrep> rows, Map<String, Map<String, PrepBoardCheck>> checks) {
        Map<String, Map<String, Object>> out = new HashMap<String, Map<String, Object>>();
        if (rows == null || rows.isEmpty()) { return out; }
        Set<String> ids = new HashSet<String>();
        for (BidPrep p : rows) { ids.add(p.getBidCaseId()); }
        Map<String, PrepStage> rate = new HashMap<String, PrepStage>();
        Map<String, PrepStage> board = new HashMap<String, PrepStage>();
        for (PrepStage s : stages.selectCurrentAll()) {
            if (!ids.contains(s.getBidCaseId())) { continue; }
            if (PrepSteps.RATE_PRE.equals(s.getStepCd())) { rate.put(s.getBidCaseId(), s); }
            else if (PrepSteps.BOARD.equals(s.getStepCd())) { board.put(s.getBidCaseId(), s); }
        }
        Map<String, PrepCaseAgg> mats = new HashMap<String, PrepCaseAgg>();
        for (PrepCaseAgg a : preps.selectBoardMatSummary(null)) { mats.put(a.getBidCaseId(), a); }
        Map<String, Integer> docs = new HashMap<String, Integer>();
        for (PrepCaseAgg a : preps.selectValidAttachCountsByTask(PrepAttachService.KIND_RATE_PRE)) { docs.put(a.getBidCaseId(), Integer.valueOf(a.getCnt())); }
        Map<String, Integer> extra = new HashMap<String, Integer>();
        for (PrepCaseAgg a : preps.selectValidAttachCountsByTask(PrepAttachService.KIND_RATE_DOC)) { extra.put(a.getBidCaseId(), Integer.valueOf(a.getCnt())); }
        Map<String, PrepCaseAgg> flags = new HashMap<String, PrepCaseAgg>();
        for (PrepCaseAgg a : sheets.selectRateSheetFlags(PrepSteps.RATE_PRE)) { flags.put(a.getBidCaseId(), a); }
        for (BidPrep p : rows) {
            String bid = p.getBidCaseId();
            PrepSteps.StageIn in = rateIn(rate.get(bid), p.getConfirmedAt(), board.get(bid), checks == null ? null : checks.get(bid),
                    mats.get(bid), docs.containsKey(bid) ? docs.get(bid).intValue() : 0, extra.containsKey(bid) ? extra.get(bid).intValue() : 0);
            PrepCaseAgg f = flags.get(bid);
            in.sheetEver = f != null && f.getCnt() > 0;
            in.sheetReady = f != null && f.getSubCnt() > 0;
            out.put(bid, rateCell(in));
        }
        return out;
    }

    /** 판정 입력 조립(순수) — 담당자 파일 수 없이(0). */
    static PrepSteps.StageIn rateIn(PrepStage rate, String confirmedAt, PrepStage board, Map<String, PrepBoardCheck> cells, PrepCaseAgg mat, int docs) {
        return rateIn(rate, confirmedAt, board, cells, mat, docs, 0);
    }

    /**
     * 판정 입력 조립(순수). 이사회 판정 시각 = 이사회 3칸 저장 시각·BOARD 개정 저장 시각·(확정 자료가 있으면) 확정 시각 중 가장 늦은 것 — 하나라도 모르면 null.
     * docs = 승인 문서(RATE_PRE, 구획 4) 수, extraDocs = 담당자 파일(RATE_DOC, 구획 3) 수 — 추정 판정에만 더하고 구획 4 doc_count·rateBlock 은 docs 만 센다(security 12-06).
     * 승인안 표시(sheetReady·sheetEver)는 호출자가 채운다.
     */
    static PrepSteps.StageIn rateIn(PrepStage rate, String confirmedAt, PrepStage board, Map<String, PrepBoardCheck> cells, PrepCaseAgg mat, int docs, int extraDocs) {
        PrepSteps.StageIn in = new PrepSteps.StageIn(PrepSteps.RATE_PRE);
        in.rev = rate;
        in.confirmedAt = confirmedAt;
        in.docCount = docs;
        in.docExtra = extraDocs;
        Map<String, String> marks = new HashMap<String, String>();
        List<String> times = new ArrayList<String>();
        for (String c : PrepSteps.SUBS.get(PrepSteps.BOARD)) {
            PrepBoardCheck k = cells == null ? null : cells.get(c);
            if (k != null) { marks.put(c, k.getMarkCd()); times.add(k.getSavedAt()); }
        }
        boolean t5 = mat != null && mat.getSubCnt() > 0;
        if (board != null) { times.add(board.getSavedAt()); }
        if (t5) { times.add(mat.getLastAt()); }
        in.boardState = PrepSteps.boardStateForRatePre(board, marks, t5, mat != null && mat.getCnt() > 0);
        in.boardClosedAt = PrepSteps.latestIso(times);
        return in;
    }

    /** 금리 승인을 대상 아님으로 못 바꾸는 이유 {코드, 문구} — 승인 문서(구획 4)가 먼저, 그다음 지우지 않은 승인안. 없으면 null. 담당자 파일(RATE_DOC)은 막지 않는다(위원회 FIN_DOC 과 같다). */
    static String[] rateBlock(int docs, int liveSheets) {
        if (docs > 0) { return new String[]{"RATE_DOC_EXISTS", "승인 문서가 있어 대상 아님으로 바꿀 수 없습니다. 문서를 무효로 한 뒤 바꾸세요."}; }
        if (liveSheets > 0) { return new String[]{"SHEETS_EXIST", "승인안이 있어 대상 아님으로 바꿀 수 없습니다. 승인안을 삭제한 뒤 바꾸세요."}; }
        return null;
    }

    /** 상세 stages.RATE_PRE(12-06 — 위원회와 같은 틀 + 승인일·문서 수). 사번 없음. self_reported=true: 담당 자기 기록이고 시스템이 영업관리부 승인을 확인하지 않았다(security 답 1). */
    static Map<String, Object> rateDetail(PrepSteps.StageIn in, boolean canEdit, boolean canMemo, List<Map<String, Object>> sheetsView, String block) {
        PrepStage cur = in.rev;
        PrepSteps.Hold h = PrepSteps.hold(in);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("hold_cd", h.cd);
        m.put("hold_inferred", PrepSteps.ratePreInferred(in));
        m.put("rev", cur == null ? 0 : cur.getRevNo());
        m.put("state", PrepSteps.state(in));
        Map<String, Object> sec = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Boolean> e : PrepSteps.sections(in).entrySet()) { sec.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue()); }
        m.put("sections", sec);
        m.put("done", (cur != null && cur.getDoneYn() == 1) || PrepSteps.ratePreLegacyDone(in));
        m.put("done_stale", PrepSteps.doneStale(in));
        m.put("approved_on", cur != null && PrepSteps.H_TARGET.equals(cur.getHoldCd()) ? blankToNull(cur.getFactDate()) : null);
        m.put("doc_count", in.docCount);
        m.put("self_reported", true);
        m.put("sheet_kind", PrepCmtSheet.RATE);
        m.put("sheets", sheetsView == null ? Collections.<Map<String, Object>>emptyList() : sheetsView);
        m.put("can_memo", canMemo);
        m.put("can_edit", canEdit);
        m.put("block_non_target", PrepSteps.H_NON_TARGET.equals(h.cd) ? null : block);
        m.put("by_name", cur == null ? null : cur.getActorName());
        m.put("saved_at", cur == null ? null : cur.getSavedAt());
        return m;
    }

    /** 현황 표 칸 — 키 4개만(state·hold_cd·inferred·approved_on). 승인일은 입력 완료일 때만(사용자 12-04 칸 둘째 줄). 이름·문서 수·파일명은 싣지 않는다(영업부서 전원 열람). */
    static Map<String, Object> rateCell(PrepSteps.StageIn in) {
        String state = PrepSteps.state(in);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("state", state);
        m.put("hold_cd", PrepSteps.hold(in).cd);
        m.put("inferred", PrepSteps.ratePreInferred(in));
        m.put("approved_on", PrepSteps.DONE.equals(state) && in.rev != null ? in.rev.getFactDate() : null);
        return m;
    }

    /** 일괄 읽기에 없는 줄(시험 목 등)의 기본 칸 — 확인 필요. */
    static Map<String, Object> rateCellUnknown() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("state", PrepSteps.OPEN); m.put("hold_cd", PrepSteps.H_UNKNOWN); m.put("inferred", false); m.put("approved_on", null);
        return m;
    }

    // ---- 사용자 12-05: 위원회 승인안(091) — PrepCmtSheetService 가 관문(gate.open) 뒤 같은 트랜잭션에서 부른다.
    //      public 으로 둔다: 다른 빈이 프록시를 거쳐 부르므로 package-private 이면 프록시 필드가 비어 NPE 위험.

    /** 승인안 쓰기 전제 — 그 단계 개최 여부가 TARGET(아니면 409 STAGE_NON_TARGET / HOLD_UNKNOWN). */
    public void requireCmtTarget(String bid, String step, Map<String, String> marks) {
        PrepStage cur = stages.selectCurrentOne(bid, step);
        requireTarget(PrepSteps.hold(stageIn(bid, step, cur, marks)));
    }

    /**
     * 승인안 생성 전제(qa P3-2, 팀 결정 12-05) — 그 위원회의 구획 1 개최일자가 저장돼 있어야 한다(날짜 또는 '미정' plan).
     * 화면은 개최일자를 저장하기 전에는 구획 2 를 숨기므로, API 로 먼저 만든 보이지 않는 승인안이 대상 아님·아직 모름 전환을 막지 않게 한다.
     * 없으면 409 PLAN_REQUIRED. 호출자가 BID_PREP 잠금 안에서 부른다.
     */
    public void requireCmtPlan(String bid, String step) {
        if (PrepSteps.RATE_PRE.equals(step)) { return; }   // 사용자 12-06 — 금리 승인은 승인일 없이도 승인안을 만든다(대상 선택만 필요). 위원회는 그대로
        PrepMeetingDates.Meeting mt = meetings.resolveOne(bid, step, false);
        if (mt.date == null && !mt.tbd) {
            throw coded(409, "PLAN_REQUIRED", "먼저 개최일자(날짜 또는 미정)를 저장한 뒤 승인안을 만드세요.");
        }
    }

    /** 승인안 쓰기 뒤 그 단계의 상세 모습(stage). 관문을 지났으니 can_edit=true. 사번 없음. */
    public Map<String, Object> stageAfterWrite(String bid, String step, Map<String, String> marks) {
        return stageAfterWrite(bid, step, marks, true);
    }

    /** 메모 끝점용 — 팀장(담당자 아님)이 쓴 뒤에는 can_edit=false, can_memo=true. */
    public Map<String, Object> stageAfterWrite(String bid, String step, Map<String, String> marks, boolean canEdit) {
        if (PrepSteps.RATE_PRE.equals(step)) {   // 12-06 — 금리 승인 승인안 쓰기 뒤 모습(팀장 메모 뒤 can_edit=false)
            BidPrep p = preps.selectPrep(bid);
            return rateView(bid, p == null ? null : p.getConfirmedAt(), canEdit, true);
        }
        PrepMeetingDates.Meeting mt = meetings.resolve(Collections.singletonList(bid)).get(bid).get(step);
        return stageView(bid, step, stages.selectCurrentOne(bid, step), marks, mt, canEdit, true);
    }

    /**
     * 현황판 칸 저장(PrepBoardService)용 — 위원회 단계에 지우지 않은 승인안이 있는가(security 12-05: 추정 TARGET 에서 만든 승인안을
     * 현황판 칸 NA·미표시로 우회해 대상 아님으로 만드는 것을 막는다). 위원회가 아니면 false. 호출자가 BID_PREP 잠금 안에서 부른다.
     */
    public boolean hasLiveSheets(String bid, String step) {
        return hasSheets(bid, step);
    }

    private boolean hasSheets(String bid, String step) {
        return PrepCmtSheet.kindOf(step) != null && PrepCmtSheet.liveCount(sheets.selectCurrentSets(bid, step)) > 0;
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
        if (PrepSteps.RATE_PRE.equals(step)) {   // 건 잠금 뒤 — 올리기와 줄을 선다. 옛 APPROVED 가 COMMITTEE_RESULT_SET 으로 막히지 않게 맨 앞
            return rateBlock(preps.countValidAttachByTask(bid, PrepAttachService.KIND_RATE_PRE), PrepCmtSheet.liveCount(sheets.selectCurrentSets(bid, step)));
        }
        if (PrepSteps.BOARD.equals(step)) {
            BoardMaterial m = meetings.currentMaterial(bid, false);   // 현재 자료(최신 연도·최신 id) 상태가 먼저
            boolean unsaved = m != null && m.getCurSnap() < 1
                    && (BoardMaterialService.PREP.equals(m.getStatusCd()) || BoardMaterialService.DRAFT.equals(m.getStatusCd()));   // 12-11 (10)-5 — 저장본 없는 빈 자료는 막지 않는다
            if (m != null && !unsaved) {
                String st = m.getStatusCd();
                // 12-15 사용자 — 작성 중(PREP/DRAFT) 자료·개최일은 지우지 않고 보관한다(대상으로 되돌리면 그대로 이어진다). 결재 중·확정은 계속 막는다
                boolean keptDraft = BoardMaterialService.PREP.equals(st) || BoardMaterialService.DRAFT.equals(st);
                if (!keptDraft) {
                    return new String[]{"BOARD_DOC_IN_FLIGHT", "결재 중이거나 확정된 이사회 자료가 있어 대상 아님으로 바꿀 수 없습니다."};
                }
            }
            if (preps.countBoardConfirmed(bid) > 0) {   // 현재 자료는 없는데 옛 연도 확정 자료로 T5 가 완료인 경우
                return new String[]{"BOARD_DOC_DONE", "이사회 자료가 확정되어 대상 아님으로 바꿀 수 없습니다."};
            }
        } else if (hasResult(cur)) {
            return new String[]{"COMMITTEE_RESULT_SET", "위원회 결과가 등록되어 대상 아님으로 바꿀 수 없습니다."};
        } else if (hasSheets(bid, step)) {   // 사용자 12-05 — 승인안이 있으면 대상 아님으로 숨기지 않는다
            return new String[]{"SHEETS_EXIST", "승인안이 있어 대상 아님으로 바꿀 수 없습니다. 승인안을 삭제한 뒤 바꾸세요."};
        }
        return null;
    }

    /** 판정 입력 — DB 읽기만(건 잠금 뒤라 최신). 손 칸 mark 는 단계 칸(위원회)·이사회 3칸, T5 는 확정 자료 수로 추정한다(PrepService 판정과 같은 근거). */
    private PrepSteps.StageIn stageIn(String bid, String step, PrepStage cur, Map<String, String> caseMarks) {
        if (PrepSteps.RATE_PRE.equals(step)) {   // 12-06 — 추정 입력(확정·이사회 판정·문서) + 승인안. 손 칸·개최일은 쓰지 않는다
            BidPrep p = preps.selectPrep(bid);
            return rateInOne(bid, cur, p == null ? null : p.getConfirmedAt(),
                    sheets.selectCurrentSets(bid, step), sheets.selectCurrentRows(bid, step));
        }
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
        String kind = PrepCmtSheet.kindOf(step);   // 사용자 12-05 — 승인안 완료 판정 입력 + 옛 완료 유지 판정(한 번이라도 만들었는가, 지운 것 포함)
        if (kind != null) {
            in.sheetReady = PrepCmtSheet.ready(kind, sheets.selectCurrentRows(bid, step));
            in.sheetEver = !sheets.selectCurrentSets(bid, step).isEmpty();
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
