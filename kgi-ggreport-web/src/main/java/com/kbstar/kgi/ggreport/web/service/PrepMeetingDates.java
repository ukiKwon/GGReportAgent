package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BoardMaterial;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.PrepStage;
import com.kbstar.kgi.ggreport.web.mapper.PrepStageMapper;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.BoardMaterialMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 5·6·7단계(재무위원회·사업위원회·이사회) 개최일의 단일 출처(NEXT 143 단계 2). 세 단계의 개최일은 모두 BID_PREP_PLAN(EVENT)에 쓰고,
 * 읽는 곳은 이 서비스의 {@link #resolve} 하나다(상세·현황·오늘 할 일이 모두 이 값을 부른다).
 * BOARD_MATERIAL.MEETING_DATE 는 이사회 자료 화면·회의록·목록 필터용 <b>사본</b>이다 — 쓰는 길은 plan 저장(BOARD)·자료 화면 일정 저장·결과 저장 셋뿐이고
 * 모두 같은 트랜잭션에서 plan 개정과 사본을 함께 쓴다. 사본은 '현재 자료'(최신 연도·최신 id)에서만 plan 을 바꾼다(security P1-b).
 * 읽기 규칙: ① 개최 여부가 명시 개정으로 NON_TARGET 이면 날짜 없음(resolve 만 — 쓰기 경로용 resolveOne 은 저장된 값 그대로, NEXT 143 단계 3a)
 * ② plan 개정이 있으면 그 값(날짜 | 미정 | 지움) ③ 개정이 없을 때 이사회에 한해 최신 연도·최신 자료의 MEETING_DATE(그 줄이 비었으면 null).
 * 쓰기 호출자는 BID_PREP 행 잠금(PrepMapper.selectStateForUpdate)을 먼저 잡는다. 잠금 순서: BID_PREP → BID_ASSIGN_CASE → BOARD_MATERIAL.
 */
@Service
public class PrepMeetingDates {
    /** 한 단계의 개최일 — date(없으면 null), tbd(미정 체크), rev(plan 개정 번호, 개정 없으면 0), fromMaterial(옛 자료 날짜로 대신한 값). */
    public static final class Meeting {
        public final String date;
        public final boolean tbd;
        public final int rev;
        public final boolean fromMaterial;
        public final PrepPlanDate row;   // plan 현재 줄(없으면 null)
        public final boolean nonTarget;  // 개최 여부가 NON_TARGET(명시 개정) — resolve 가 날짜를 내지 않는다(date null·tbd false)
        Meeting(String date, boolean tbd, int rev, boolean fromMaterial, PrepPlanDate row) {
            this(date, tbd, rev, fromMaterial, row, false);
        }
        Meeting(String date, boolean tbd, int rev, boolean fromMaterial, PrepPlanDate row, boolean nonTarget) {
            this.date = date; this.tbd = tbd; this.rev = rev; this.fromMaterial = fromMaterial; this.row = row; this.nonTarget = nonTarget;
        }
    }

    private final PrepPlanMapper plans;
    private final BoardMaterialMapper materials;
    private final PrepStageMapper stages;   // 개최 여부(079) — NON_TARGET 이면 resolve 가 날짜를 내지 않는다

    public PrepMeetingDates(PrepPlanMapper plans, BoardMaterialMapper materials, PrepStageMapper stages) {
        this.plans = plans; this.materials = materials; this.stages = stages;
    }

    /** 건마다 세 단계(FIN_COMMITTEE·BIZ_COMMITTEE·BOARD)의 개최일. 값이 없어도 항목은 있다(date null·tbd false). */
    public Map<String, Map<String, Meeting>> resolve(Collection<String> bidCaseIds) {
        Set<String> ids = new HashSet<String>(bidCaseIds);
        Map<String, Map<String, PrepPlanDate>> cur = new HashMap<String, Map<String, PrepPlanDate>>();
        Map<String, String> copy = new HashMap<String, String>();   // 건 → 현재 자료의 MEETING_DATE(자료가 없으면 항목 없음)
        Set<String> nonTarget = new HashSet<String>();                // "건|단계" — 개최 여부가 명시 개정으로 NON_TARGET(개정이 없는 추정값은 읽기 규칙에 쓰지 않는다)
        if (ids.size() == 1) {
            String bid = ids.iterator().next();
            for (PrepStage s : stages.selectCurrentOf(bid)) { if (PrepStageService.isExplicitNonTarget(s)) { nonTarget.add(s.getBidCaseId() + "|" + s.getStepCd()); } }
            for (PrepPlanDate d : plans.selectCurrentOf(bid)) { put(cur, d); }
            List<BoardMaterial> ms = plans.selectMaterialsOf(bid, false);
            if (!ms.isEmpty()) { copy.put(bid, ms.get(0).getMeetingDate()); }
        } else if (!ids.isEmpty()) {
            for (PrepStage s : stages.selectCurrentAll()) {
                if (ids.contains(s.getBidCaseId()) && PrepStageService.isExplicitNonTarget(s)) { nonTarget.add(s.getBidCaseId() + "|" + s.getStepCd()); }
            }
            for (PrepPlanDate d : plans.selectCurrentAll()) { if (ids.contains(d.getBidCaseId())) { put(cur, d); } }
            for (PrepPlanDate d : plans.selectBoardMeetings()) {   // 건마다 첫 줄 = 최신 연도·최신 자료
                if (ids.contains(d.getBidCaseId()) && !copy.containsKey(d.getBidCaseId())) { copy.put(d.getBidCaseId(), d.getPlanDate()); }
            }
        }
        Map<String, Map<String, Meeting>> out = new LinkedHashMap<String, Map<String, Meeting>>();
        for (String bid : bidCaseIds) {
            Map<String, PrepPlanDate> rows = cur.get(bid);
            Map<String, Meeting> m = new LinkedHashMap<String, Meeting>();
            for (String step : PrepSteps.MEETING_STEPS) {
                PrepPlanDate r = rows == null ? null : rows.get(step);
                m.put(step, nonTarget.contains(bid + "|" + step)
                        ? new Meeting(null, false, r == null ? 0 : r.getRevNo(), false, r, true)   // 대상 아님 — 날짜를 내지 않는다(오늘 할 일·달력에서 빠짐). rev 는 plan 개정 그대로
                        : meetingOf(r, step, copy.get(bid)));
            }
            out.put(bid, m);
        }
        return out;
    }

    /** 한 건·한 단계. lock=true 면 잠금 읽기(이사회 자료 경로 — 잠금 앞의 일반 SELECT 때문에 최신 커밋 값을 읽어야 한다). */
    public Meeting resolveOne(String bid, String step, boolean lock) {
        PrepPlanDate r = lock ? plans.selectCurrentOneLocked(bid, step) : plans.selectCurrentOne(bid, step);
        String copy = null;
        if (r == null && PrepSteps.BOARD.equals(step)) {
            List<BoardMaterial> ms = plans.selectMaterialsOf(bid, lock);
            copy = ms.isEmpty() ? null : ms.get(0).getMeetingDate();
        }
        return meetingOf(r, step, copy);
    }

    private static Meeting meetingOf(PrepPlanDate r, String step, String boardCopy) {
        if (r != null) { return new Meeting(r.getPlanDate(), r.getDateTbdYn() == 1, r.getRevNo(), false, r); }
        if (PrepSteps.BOARD.equals(step) && boardCopy != null) { return new Meeting(boardCopy, false, 0, true, null); }
        return new Meeting(null, false, 0, false, null);
    }

    private static void put(Map<String, Map<String, PrepPlanDate>> cur, PrepPlanDate d) {
        Map<String, PrepPlanDate> m = cur.get(d.getBidCaseId());
        if (m == null) { m = new HashMap<String, PrepPlanDate>(); cur.put(d.getBidCaseId(), m); }
        m.put(d.getStepCd(), d);
    }

    /**
     * 이 건·단계의 개최 여부가 명시 개정으로 NON_TARGET 인가(쓰기 경로 검사용). lock=true 면 잠금 읽기(이사회 자료 경로 — 잠금 앞의 일반 SELECT 때문에 최신 커밋 값을 읽어야 한다).
     * 개정이 없으면 false — 추정값(옛 칸 대상 아님)은 쓰기를 막는 근거로 쓰지 않는다(기존 동작 불변).
     */
    public boolean isNonTarget(String bid, String step, boolean lock) {
        return PrepStageService.isExplicitNonTarget(lock ? stages.selectCurrentOneLocked(bid, step) : stages.selectCurrentOne(bid, step));
    }

    /** 위원회(재무·사업) 단계에 결과(RESULT_CD)가 등록돼 있는가 — 결과가 있으면 plan 개최일 PUT 은 409 RESULT_SET(날짜는 결과 저장에서 고친다, NEXT 143 단계 4). */
    public boolean hasCommitteeResult(String bid, String step) {
        return !PrepSteps.BOARD.equals(step) && PrepStageService.hasResult(stages.selectCurrentOne(bid, step));
    }

    /** 이 건의 현재 이사회 자료(최신 연도·최신 id) — 없으면 null. 쓰기 경로용 잠금 읽기. */
    public BoardMaterial currentMaterial(String bid, boolean lock) {
        List<BoardMaterial> ms = plans.selectMaterialsOf(bid, lock);
        return ms.isEmpty() ? null : ms.get(0);
    }

    /**
     * 12-15 사용자 — 현재 이사회 자료가 결재 중(SUBMITTED)이면 개최일·시작 시간을 바꿀 수 없다(409 BOARD_DOC_IN_FLIGHT).
     * 회수·반려로 PREP/DRAFT 가 되면 다시 고칠 수 있다. 호출자는 건 행 잠금 뒤에 부른다(날짜 PUT·시각 PUT·자료 일정 등록 세 곳 공통).
     */
    void requireBoardNotInFlight(String bid, boolean lock) {
        BoardMaterial c = currentMaterial(bid, lock);
        if (c != null && BoardMaterialService.SUBMITTED.equals(c.getStatusCd())) {
            throw coded(409, "BOARD_DOC_IN_FLIGHT", "이사회 자료가 결재 중이라 개최일·시간을 바꿀 수 없습니다. 결재를 회수한 뒤 고치세요.");
        }
    }

    /** 이 자료가 그 건의 '현재 자료'인가(resolve 가 쓰는 최신 연도·최신 id 와 같은 규칙). */
    public boolean isCurrentMaterial(String bid, Long materialId, boolean lock) {
        BoardMaterial c = currentMaterial(bid, lock);
        return c != null && c.getMaterialId() != null && c.getMaterialId().equals(materialId);
    }

    /** 새 plan 개정을 더한다(PK 중복 = 409 STALE_PLAN). 호출자가 BID_PREP 잠금과 같은 값 판정·base_rev 확인을 끝낸 뒤 부른다. */
    PrepPlanDate append(String bid, String step, int curRev, String date, boolean tbd, String prevDate,
                        SysUser me, Actor actor, BoardUiIds.Ui ui) {
        PrepPlanDate p = new PrepPlanDate();
        p.setBidCaseId(bid); p.setStepCd(step); p.setRevNo(curRev + 1); p.setKindCd(PrepSteps.planKind(step));
        p.setPlanDate(date); p.setDateTbdYn(tbd ? 1 : 0); p.setPrevPlanDate(prevDate);
        p.setActorEmpNo(me.getEmpNo()); p.setActorName(PrepBoardService.actorName(me));
        p.setEmpVerified(BoardMaterialService.verified(actor));
        p.setScreenId(ui.getScreen()); p.setButtonId(ui.getButton()); p.setUiValid(ui.isValid() ? 1 : 0);
        p.setSavedAt(Times.nowIso());
        try { plans.insertPlan(p); } catch (DuplicateKeyException e) { throw stale(); }
        return p;
    }

    /**
     * plan(BOARD) 개정에 맞춰 '현재 자료'의 사본을 같은 값으로 맞추고 MEETING 이력을 남긴다 — 결과(가결·부결)가 있으면 건드리지 않는다(UPDATE 조건).
     * 이미 같은 값이면 쓰지 않는다. 미정·지움은 사본을 비운다. 자료가 없으면 아무 일도 없다.
     */
    void syncCopy(String bid, String date, SysUser me, Actor actor) {
        BoardMaterial c = currentMaterial(bid, true);
        if (c == null || java.util.Objects.equals(c.getMeetingDate(), date)) { return; }
        if (BoardMaterialService.PASSED.equals(c.getResultCd()) || BoardMaterialService.REJECTED.equals(c.getResultCd())) { return; }
        String now = Times.nowIso();
        if (materials.updateMeetingDate(c.getMaterialId(), date, me.getEmpNo(), now) == 1) {
            materials.insertLog(c.getMaterialId(), "MEETING", null, null, c.getResultCd(), c.getResultCd(), date, null, null, null, null,
                    me.getEmpNo(), BoardMaterialService.verified(actor), now);
        }
    }

    /** 이사회 자료 경로(setMeetingDate·changeResult)가 '현재 자료'일 때 plan(BOARD)에 같은 날짜를 쓴다. 같은 날짜면 개정을 더하지 않는다. */
    void writeBoardFromMaterial(String bid, String date, SysUser me, Actor actor, BoardUiIds.Ui ui) {
        Meeting m = resolveOne(bid, PrepSteps.BOARD, true);
        if (!m.tbd && date.equals(m.date)) { return; }   // 같은 값(옛 자료 날짜로 대신한 값 포함) — 개정을 더하지 않는다
        append(bid, PrepSteps.BOARD, m.rev, date, false, m.date, me, actor, ui);
    }

    /** 자료 경로가 plan base_rev 를 보냈으면 낡은지 확인(409 STALE_PLAN) — 다른 사람이 막 고친 날짜를 조용히 덮지 않는다. */
    void checkPlanBase(String bid, Integer planBaseRev) {
        if (planBaseRev == null) { return; }
        Meeting m = resolveOne(bid, PrepSteps.BOARD, true);
        if (m.rev != planBaseRev.intValue()) { throw stale(); }
    }

    static ApiException stale() { return coded(409, "STALE_PLAN", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요."); }

    static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code); d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
