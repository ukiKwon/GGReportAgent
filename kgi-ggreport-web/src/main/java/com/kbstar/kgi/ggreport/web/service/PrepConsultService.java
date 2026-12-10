package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepConsult;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepConsultIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepConsultMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** 가격결정위원회 개최일자 구획의 협의대상. 날짜와 별개로 추가 전용 기록. */
@Service
public class PrepConsultService {
    public static final String ACT_SET = "CONSULT_SET", ACT_SAME = "CONSULT_SAME", ACT_VIEW = "CONSULT_VIEW";
    public static final String TASK = "EV_FIN_COMMITTEE";
    private static final String DENY = "이 입찰 건의 담당자만 협의대상을 적을 수 있습니다.";
    private final PrepMapper preps;
    private final PrepConsultMapper mapper;
    private final PrepService prep;
    private final BidAssignmentService assignments;
    private final PrepMeetingDates meetings;
    private final PrepAudit audit;

    public PrepConsultService(PrepMapper preps, PrepConsultMapper mapper, PrepService prep,
                              BidAssignmentService assignments, PrepMeetingDates meetings, PrepAudit audit) {
        this.preps = preps; this.mapper = mapper; this.prep = prep;
        this.assignments = assignments; this.meetings = meetings; this.audit = audit;
    }

    @Transactional
    public Map<String, Object> save(SysUser me, Actor actor, BoardUiIds.Ui ui, String bid, PrepConsultIn in) {
        if (!PrepBoardService.canList(me)) throw new ApiException(403, DENY);
        String state = validCase(bid) ? preps.selectStateForUpdate(bid) : null; // 첫 SQL: 건 잠금
        if (state == null || !assignments.isActiveAssignee(bid, me.getEmpNo())) throw new ApiException(403, DENY);
        if (ui == null || !ui.isValid()) throw coded(400, "UI_ID_REQUIRED", "화면 식별 정보가 필요합니다.");
        Integer base = in == null ? null : in.getBaseRev();
        if (base == null || base < 0) throw coded(400, "BAD_VALUE", "base_rev가 필요합니다.");
        String target = in == null ? null : trimmed(in.getConsultTargetCd());
        if (target != null && !("DEPT".equals(target) || "PRICE_COMMITTEE".equals(target) || "SUB_ALCO".equals(target))) {
            throw coded(400, "BAD_CONSULT_TARGET", "협의대상을 다시 골라 주세요.");
        }
        String memo = in == null ? null : BoardMaterialService.checkedText(in.getDeptMemo(), 500, "주무부서 메모", false);
        if (!"DEPT".equals(target) && memo != null) throw coded(400, "MEMO_NOT_ALLOWED", "주무부서를 고른 뒤 메모를 적어 주세요.");
        if (!PrepBoardService.CHECK_STATES.contains(state)) throw coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bid)) marks.put(k.getColCd(), k.getMarkCd());
        if (PrepStage5.isFinal(marks)) throw coded(409, "CASE_CLOSED", "끝난 건은 협의대상을 고칠 수 없습니다.");
        if (meetings.isNonTarget(bid, "FIN_COMMITTEE", false)) throw coded(409, "STAGE_NON_TARGET", "비대상인 단계라 저장하지 않았습니다.");
        PrepConsult current = mapper.selectCurrent(bid);
        int rev = current == null ? 0 : current.getRevNo();
        if (rev != base) throw coded(409, "STALE_CONSULT", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요.");
        boolean same = eq(target, current == null ? null : current.getConsultTargetCd())
                && eq(memo, current == null ? null : current.getDeptMemo());
        PrepConsult saved = current;
        if (!same) {
            saved = new PrepConsult();
            saved.setBidCaseId(bid); saved.setRevNo(rev + 1);
            saved.setConsultTargetCd(target); saved.setDeptMemo(memo);
            saved.setActorEmpNo(me.getEmpNo()); saved.setActorName(PrepBoardService.actorName(me));
            saved.setEmpVerified(BoardMaterialService.verified(actor));
            saved.setScreenId(ui.getScreen()); saved.setButtonId(ui.getButton()); saved.setUiValid(1);
            saved.setSavedAt(Times.nowIso());
            try { mapper.insertConsult(saved); } catch (DuplicateKeyException e) { throw coded(409, "STALE_CONSULT", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요."); }
        }
        audit.record(bid, same ? ACT_SAME : ACT_SET, "OK", state, TASK, actor, ui);
        Map<String, Object> out = value(saved);
        out.put("saved", !same);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> view(SysUser me, String bid) {
        BidPrep p = validCase(bid) ? preps.selectPrep(bid) : null;
        if (p == null || !prep.boardCanSee(me, p)) throw ApiException.notFound("prep not found");
        Map<String, Object> out = value(mapper.selectCurrent(bid));
        out.put("bid_case_id", bid);
        out.put("state_cd", p.getStateCd());
        out.put("can_edit", PrepBoardService.CHECK_STATES.contains(p.getStateCd())
                && assignments.isActiveAssignee(bid, me.getEmpNo()));
        return out;
    }

    private static Map<String, Object> value(PrepConsult row) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("consult_target_cd", row == null ? null : row.getConsultTargetCd());
        out.put("dept_memo", row == null ? null : row.getDeptMemo());
        out.put("rev_no", row == null ? 0 : row.getRevNo());
        return out;
    }

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }
    private static String trimmed(String raw) { return raw == null || raw.trim().isEmpty() ? null : raw.trim(); }
    private static boolean validCase(String bid) { return bid != null && bid.matches("[A-Za-z0-9._-]{1,64}"); }
    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> detail = new LinkedHashMap<String, Object>();
        detail.put("code", code); detail.put("message", message);
        return ApiException.withDetail(status, detail);
    }
}
