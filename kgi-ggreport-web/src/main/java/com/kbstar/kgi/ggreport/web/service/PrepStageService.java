package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BoardMaterial;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepStage;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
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

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 5·6·7단계(재무·사업 위원회·이사회) 개최 여부 고르기(NEXT 143 단계 3a, 079 BID_PREP_STAGE). 한 줄 = 그 단계의 완전한 현재 모습 한 개정(추가 전용).
 * 순서: {@link PrepWriteGate#open}(403 → BID_PREP 잠금 → 상태 409 → 끝난 건 409) → 단계 404·본문 400 → 개정 409 STALE_STAGE → 같은 값 saved:false(STAGE_SAME) →
 * C1(이사회 비대상 진입·이탈은 IN_PROGRESS 만, 409 PLAN_LOCKED) → 바꾸기 규칙 → INSERT(PK 중복도 409) + STAGE_HOLD 감사(같은 트랜잭션).
 * 바꾸기 규칙: →NON_TARGET 은 이사회 자료가 있으면 막고(BOARD_DOC_*), 위원회는 결과가 있으면 막는다(COMMITTEE_RESULT_SET) / NON_TARGET→TARGET 은 늘 가능 /
 * →UNKNOWN 은 결과·확인·완료가 없을 때만(HAS_RECORDS). 개정이 없으면 추정값(PrepSteps.hold)을 기준으로 새 개정을 만들어 옛 완료(LEGACY)가 사라지지 않게 한다.
 * 감사·접근 이력·응답에 사번·이름을 싣지 않는다. ⚠️ 사번·화면·버튼은 자기신고다.
 */
@Service
public class PrepStageService {
    public static final String ACT_HOLD = "STAGE_HOLD", ACT_SAME = "STAGE_SAME";
    static final String CHANGE_HOLD = "HOLD";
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

    private static boolean hasRecord(PrepStage r) {
        return r != null && (hasResult(r) || r.getMatId() != null);
    }

    /** 위원회 결과(RESULT_CD)가 있는가 — 결과 끝점은 단계 4 라 지금은 늘 없다(판정 함수만 먼저 연결). */
    static boolean hasResult(PrepStage r) {
        return r != null && r.getResultCd() != null && !r.getResultCd().isEmpty();
    }

    private void requireNoRecordsForNonTarget(String bid, String step, PrepStage cur) {
        if (PrepSteps.BOARD.equals(step)) {
            BoardMaterial m = meetings.currentMaterial(bid, false);   // 현재 자료(최신 연도·최신 id) 상태가 먼저
            if (m != null) {
                String st = m.getStatusCd();
                if (BoardMaterialService.PREP.equals(st) || BoardMaterialService.DRAFT.equals(st)) {
                    throw coded(409, "BOARD_DOC_DRAFT", "작성 중인 이사회 자료가 있습니다. 자료를 정리한 뒤 바꾸세요.");
                }
                throw coded(409, "BOARD_DOC_IN_FLIGHT", "결재 중이거나 확정된 이사회 자료가 있어 대상 아님으로 바꿀 수 없습니다.");
            }
            if (preps.countBoardConfirmed(bid) > 0) {   // 현재 자료는 없는데 옛 연도 확정 자료로 T5 가 완료인 경우
                throw coded(409, "BOARD_DOC_DONE", "이사회 자료가 확정되어 대상 아님으로 바꿀 수 없습니다.");
            }
        } else if (hasResult(cur)) {
            throw coded(409, "COMMITTEE_RESULT_SET", "위원회 결과가 등록되어 대상 아님으로 바꿀 수 없습니다.");
        }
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
        if (PrepSteps.BOARD.equals(step)) {
            BoardMaterial m = meetings.currentMaterial(bid, false);
            in.matExists = m != null;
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
