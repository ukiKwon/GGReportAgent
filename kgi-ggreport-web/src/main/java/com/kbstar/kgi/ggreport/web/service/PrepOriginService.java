package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidTarget;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.mapper.BidTargetMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepWatchSwitch;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import java.util.*;

/**
 * NEXT 140 C3'-2(사용자 12-04 밤) — 관심 기관 제안 준비 건 → 목표 건 전환.
 * 목표 기관 설정(ADD·TO_GOAL)이 반영될 때 '그 결재를 올린 사람(바로 반영이면 본인)'의 진행 중 관심 건 하나만 옮긴다.
 * 다른 사람의 관심 건은 관심으로 남는다. 옮길 수 없으면(올해 아님·금고 아님·진행 중인 다른 목표 건) 반영은 그대로, 옮기기만 건너뛰고 감사·알림.
 * GOAL→WATCH 로 되돌리는 길은 없다(promoteOrigin 한 방향).
 * BidTargetService 에 기대지 않는다(A3 — 순환 없음, @Lazy 쓰지 않는다): 매퍼(BidTargetMapper·PrepMapper)만 쓴다.
 * 새 ♥ 만들기(rewatchFor)는 호출자(BidTargetService.move·TargetChangeService.write)가 부른다 — keep() 은 필요 여부만 돌려준다.
 * ⚠️ 요청자·결재자는 X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지 아님).
 */
@Service
public class PrepOriginService {
    public static final String KEEP_YEAR = "WATCH_KEEP_YEAR", KEEP_SUBJECT = "WATCH_KEEP_SUBJECT", KEEP_GOAL_CASE = "WATCH_KEEP_GOALCASE";
    /** S7 — 새 ♥ 를 만들 수 없어(요청자의 목표→관심 결재 진행 중) ♥ 없이 둔 경우의 감사 행위 코드. */
    public static final String KEEP_NOHEART = "WATCH_KEEP_NOHEART";
    public static final String RETRY_MSG = "다른 작업과 동시에 처리되어 반영되지 않았을 수 있습니다. 새로 고쳐 확인한 뒤 다시 시도해 주세요.";

    private final PrepMapper preps;
    private final BidTargetMapper targets;
    private final PrepAudit audit;
    private final BidCaseCommandService commands;
    private final BidTargetSettings settings;
    private final NotificationCommandService notes;
    private final PrepWatchSwitch watchSwitch;

    public PrepOriginService(PrepMapper preps, BidTargetMapper targets, PrepAudit audit, BidCaseCommandService commands,
                             BidTargetSettings settings, NotificationCommandService notes, PrepWatchSwitch watchSwitch) {
        this.preps = preps; this.targets = targets; this.audit = audit; this.commands = commands;
        this.settings = settings; this.notes = notes; this.watchSwitch = watchSwitch;
    }

    /** 옮길 관심 건과(있으면) 옮기지 못하는 이유. keep == null 이면 옮긴다. watch = 요청자의 ♥(ADD 면 연결을 비울 대상). */
    public static final class Carry {
        public final String bid; public final BidTarget watch; public final String keep;
        Carry(String bid, BidTarget watch, String keep) { this.bid = bid; this.watch = watch; this.keep = keep; }
        public boolean ok() { return keep == null; }
    }

    /**
     * S3 — 기관 잠금 뒤: 스냅샷 행 수 ≠ 잠금 읽기 행 수면 이 트랜잭션의 일관 읽기 스냅샷이 낡았다 → 409 RETRY(다시 누르면 새 스냅샷).
     * ⚠️ INST_BID_TARGET은 INSERT 전용 — 이 검사의 전제. UPDATE를 넣으려면 REV 최댓값 비교 등으로 바꿔야 한다.
     * (시험 G23 이 매퍼에 UPDATE/DELETE INST_BID_TARGET 이 0건임을 고정한다.)
     */
    public void requireFreshTargets(String inst) {
        if (targets.countTargetRows(inst) != targets.lockTargetRows(inst).size()) throw retry();
    }

    /** 409 {code:RETRY, message}. */
    public static ApiException retry() {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", "RETRY");
        d.put("message", RETRY_MSG);
        return ApiException.withDetail(409, d);
    }

    /**
     * 반영 때 — 기관 잠금 안. S1: 스위치 꺼짐 + 요청자의 진행 중 관심 건 0이면 BID_PREP 잠금 읽기를 하지 않는다.
     * 관심 건은 잠금 읽기(승인 트랜잭션의 일관 읽기 시점이 잠금보다 이르다 — 경합 중 생긴 건을 놓치지 않게).
     */
    public Carry carryFor(String inst, String requester, BidTarget watchRow, Integer toYear, String subject, int thisYear) {
        if (requester == null) return null;
        if (!watchSwitch.isOn() && preps.countLiveWatchCases(inst, requester, PrepNobidService.ACTIVE_STATES) == 0) return null;   // S1
        requireFreshTargets(inst);   // S3 — 아래 ♥·cur 판정이 최신 스냅샷 위에서
        List<String> live = new ArrayList<String>();
        List<BidPrep> goals = new ArrayList<BidPrep>();
        for (BidPrep r : preps.lockCasesOfInstitution(inst)) {   // E12·S3ⓑ·A2 — 잠금 읽기 한 번
            if (!PrepNobidService.ACTIVE_STATES.contains(r.getStateCd())) continue;   // S8
            if ("WATCH".equals(r.getOriginCd())) {
                if (requester.equals(r.getOriginEmpNo())) live.add(r.getBidCaseId());
            } else {
                goals.add(r);   // NULL 출처 = 목표(078 fail-closed 와 같은 쪽)
            }
        }
        if (live.isEmpty()) return null;
        BidTarget w = watchRow != null ? watchRow : myWatch(inst, requester);
        String bid = w != null && w.getBidCaseId() != null && live.contains(w.getBidCaseId()) ? w.getBidCaseId()
                : live.size() == 1 ? live.get(0) : null;   // 여럿인데 ♥ 연결로 못 고르면 옮기지 않는다(방어)
        if (bid == null) return null;
        String keep = keepReason(inst, toYear, subject, thisYear, goals);
        return new Carry(bid, w != null && bid.equals(w.getBidCaseId()) ? w : null, keep);
    }

    private String keepReason(String inst, Integer toYear, String subject, int thisYear, List<BidPrep> goals) {
        return toYear == null || toYear.intValue() != thisYear ? KEEP_YEAR
                : !BidSubjects.MAIN_BANK.equals(subject == null ? BidSubjects.MAIN_BANK : subject) ? KEEP_SUBJECT
                : goalCaseActive(inst, goals) ? KEEP_GOAL_CASE : null;
    }

    /**
     * 결재 카드(요청자 본인·PENDING) 안내용 — 읽기만, 잠금 없음. 판정은 carryFor 와 같고 '승인 때 다시 판정'(미리보기).
     * 돌려주는 값: null = 옮길 관심 건 없음, [0] = "CARRIED"|"KEPT", [1] = 못 옮기는 이유 코드(옮기면 null). 건 번호는 내지 않는다.
     */
    public String[] preview(String inst, String requester, Integer toYear, String subject, int thisYear) {
        if (requester == null || preps.countLiveWatchCases(inst, requester, PrepNobidService.ACTIVE_STATES) == 0) return null;
        List<BidPrep> goals = new ArrayList<BidPrep>();
        for (String id : preps.selectActiveCaseIdsByInstitution(inst)) {   // 078 — 진행 중 목표 건만
            BidPrep g = preps.selectPrep(id);
            if (g != null) goals.add(g);
        }
        String keep = keepReason(inst, toYear, subject, thisYear, goals);
        return new String[]{keep == null ? "CARRIED" : "KEPT", keep};
    }

    /** 출처 GOAL(한 방향 가드 UPDATE)·이력(req_id)·감사(행위자 = 결재자, 결재 화면·버튼), 개설 뒤(writeOpen)면 미룬 작업. 0행이면 롤백. */
    public void promote(String bid, Long reqId, Actor actor, BoardUiIds.Ui ui) {
        String now = Times.nowIso();
        if (preps.promoteOrigin(bid, actor.getEmpNo(), now) != 1) throw new IllegalStateException("watch case not promoted");
        BidPrep p = preps.selectPrep(bid);
        preps.insertLog(bid, "WATCH_TO_GOAL", p.getStateCd(), p.getStateCd(), null, reqId, null, actor.getEmpNo(), BoardMaterialService.verified(actor), now);
        audit.record(bid, "WATCH_TO_GOAL", "OK", p.getStateCd(), null, actor, ui);
        if (PrepService.writeOpen(p.getStateCd())) commands.createTasksForBidCase(bid);   // F1 — 관심일 때 미룬 작업(12-11 병행: 개설 뒤면 만든다)
    }

    /**
     * 옮기지 못함 — 감사 1행(행위 코드에 이유). watchGone = ♥ 자체가 목표로 옮겨져 사라졌나(move·TO_GOAL).
     * 돌려주는 값 = 이 건이 기댈 새 ♥ 가 필요한가(= watchGone). 호출자가 rewatchFor 를 부르고,
     * 거기서 false(S7)면 recordKeep(bid, KEEP_NOHEART, …) 를 더한다.
     */
    public boolean keep(Carry c, boolean watchGone, Actor actor, BoardUiIds.Ui ui) {
        recordKeep(c.bid, c.keep, actor, ui);
        return watchGone;
    }

    /** 옮기지 못함 — 감사 1행(행위 코드에 이유). */
    public void recordKeep(String bid, String keep, Actor actor, BoardUiIds.Ui ui) {
        BidPrep p = preps.selectPrep(bid);
        audit.record(bid, keep, "OK", p == null ? "-" : p.getStateCd(), null, actor, ui);
    }

    /** 요청자에게 알림(바로 반영·시연 자동 승인처럼 본인이 한 일이면 보내지 않는다). 기관 id·건 번호는 싣지 않는다. */
    public void notifyOwner(String owner, String actorEmp, String bid, String keep) {
        if (owner == null || owner.equals(actorEmp)) return;
        String inst = preps.selectInstitutionNameByBid(bid);
        String name = inst == null ? "" : inst;
        String body = keep == null
                ? "[목표 기관 전환] '" + name + "' 관심 기관 제안 준비 건이 목표 기관 건으로 옮겨졌습니다. 이제 팀장·부장 목록과 통계에 함께 보입니다."
                : "[목표 기관 반영] '" + name + "'이(가) 목표 기관으로 반영되었지만, 준비 중인 관심 기관 제안 건은 관심 기관으로 계속합니다(" + keepText(keep) + ").";
        notes.create(owner, PrepService.KIND_START_NOTICE, body, null, null, null, null, null);
    }

    static String keepText(String keep) {
        if (KEEP_YEAR.equals(keep)) return "올해 목표가 아님";
        if (KEEP_SUBJECT.equals(keep)) return "금고 목표가 아님";
        return "이미 진행 중인 목표 제안 건이 있음";
    }

    private BidTarget myWatch(String inst, String emp) {
        for (BidTarget o : targets.selectActiveByInst(inst)) {
            if (!BidTargetService.ACTION_CANCEL.equals(o.getActionCd()) && BidTargetRules.KIND_WATCH.equals(BidTargetRules.kindOf(o))
                    && emp.equals(o.getWatchEmpNo())) return o;
        }
        return null;
    }

    /**
     * 이 기관에 막는 진행 중 목표 건이 있나(afa0b2a8 requirePromotable 의 판정을 '막기' 대신 '건너뛰기'로).
     * goals = lockCasesOfInstitution 의 진행 중 목표 건(입찰 대상 코드 포함 — selectBidSubject 재조회 금지, A2).
     * 한계: marks(칸 값)는 BID_PREP_BOARD_CHECK 일반 읽기라 MySQL RR 에서는 이른 스냅샷일 수 있다(요청자 본인 건의 전환·유지 판정만 영향).
     */
    private boolean goalCaseActive(String inst, List<BidPrep> goals) {
        for (BidPrep c : goals) {
            if (PrepStage5.isFinal(marks(c.getBidCaseId()))) continue;
            if (!settings.isMultiSubject()) return true;
            boolean main = c.getBidSubjectCd() == null || BidSubjects.MAIN_BANK.equals(c.getBidSubjectCd());
            if (main && !linkedToLiveGoal(inst, c.getBidCaseId())) return true;
        }
        return false;
    }

    private boolean linkedToLiveGoal(String inst, String bid) {
        for (BidTarget o : targets.selectActiveByInst(inst)) {
            if (!BidTargetService.ACTION_CANCEL.equals(o.getActionCd()) && BidTargetRules.KIND_GOAL.equals(BidTargetRules.kindOf(o)) && bid.equals(o.getBidCaseId())) return true;
        }
        return false;
    }

    private Map<String, String> marks(String bid) {
        Map<String, String> m = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bid)) m.put(k.getColCd(), k.getMarkCd());
        return m;
    }
}
