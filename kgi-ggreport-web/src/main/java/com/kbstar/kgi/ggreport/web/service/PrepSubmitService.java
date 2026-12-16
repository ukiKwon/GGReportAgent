package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApprovalTypes;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 제안서 [제출] = 영업팀장 확인 결재(PREP_LEAD_CHECK, 사용자 12-07)와 기관 제출일. 결재 요청·단계 행은 ApprovalRequestService 가 만들고 이 서비스는
 * 판정(plan·missing)·확인 칸 쓰기·승인 반영(apply)·종료 후크·상세 계약(proposal_submit)을 맡는다. PrepService·ApprovalRequestService 에 기대지 않는다(순환 없음).
 * 상태 읽기 규칙 하나: DONE 만 제출, 진행은 결재 중 요청이 있을 때만, 그 밖(대상 아님·옛 진행·NONE)은 시작 전.
 * 오류 문구에 사번·이름·값을 싣지 않는다. ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지 아님).
 */
@Service
public class PrepSubmitService {

    public static final String TASK = PrepSubmitLedger.TASK;
    public static final String DATE_TASK = "CK_SUBMIT_DATE";
    public static final String EV_SUBMIT = "LEAD_CHECK_SUBMIT";
    public static final String EV_APPROVE = "LEAD_CHECK_APPROVE";
    public static final String EV_REJECT = "LEAD_CHECK_REJECT";
    public static final String EV_WITHDRAW = "LEAD_CHECK_WITHDRAW";
    public static final String EV_CANCEL = PrepSubmitLedger.EV_CANCEL;
    public static final String EV_DATE = "SUBMIT_DATE_SET";
    public static final String S_NONE = "NONE", S_PENDING = "PENDING", S_SUBMITTED = "SUBMITTED";
    public static final String REOPEN_TASK = PrepSubmitLedger.REOPEN_TASK;
    public static final String EV_REOPEN_SUBMIT = "LEAD_REOPEN_SUBMIT";
    public static final String EV_REOPEN_APPROVE = "LEAD_REOPEN_APPROVE";
    public static final String EV_REOPEN_REJECT = "LEAD_REOPEN_REJECT";
    public static final String EV_REOPEN_WITHDRAW = "LEAD_REOPEN_WITHDRAW";
    public static final String EV_REOPEN_CANCEL = PrepSubmitLedger.EV_REOPEN_CANCEL;
    /** 확정 취소 상신 응답 status — 결재 대기 / 시연 자동 승인으로 바로 풀림. 상세 status 값(NONE·PENDING·SUBMITTED)은 바꾸지 않는다. */
    public static final String R_PENDING = "REOPEN_PENDING", R_DONE = "REOPENED";
    private static final String REOPEN_NOT_ALLOWED = "이 건의 담당 영업만 확정 취소를 요청할 수 있습니다.";
    private static final int REASON_MAX = 200;

    private static final String ID = "[A-Za-z0-9._-]{1,64}";
    private static final String DAY = "\\d{4}-\\d{2}-\\d{2}";
    private static final String NOT_ALLOWED = "이 건의 담당 영업만 제안서를 제출할 수 있습니다.";
    private static final String DATE_NOT_ALLOWED = "이 건의 담당 영업만 기관 제출일을 적을 수 있습니다.";

    private final PrepMapper preps;
    private final PrepDocMapper docs;
    private final ItAssignMapper items;
    private final BidAssignmentService assignments;
    private final WatchGate watch;
    private final PrepAudit audit;
    private final BidTargetSettings settings;
    private final SysUserMapper users;
    private final PrepSubmitLedger ledger;
    private final ProposalFinals finals;
    private final ExtCheckMapper extChecks;
    private final PrepPlanMapper plans;
    private final NoticeRoundService rounds;   // 12-16 공고 상태 기록 담당 마감(제출 마감 병합)

    public PrepSubmitService(PrepMapper preps, PrepDocMapper docs, ItAssignMapper items, BidAssignmentService assignments,
                             WatchGate watch, PrepAudit audit, BidTargetSettings settings, SysUserMapper users,
                             PrepSubmitLedger ledger, ProposalFinals finals, ExtCheckMapper extChecks, PrepPlanMapper plans,
                             NoticeRoundService rounds) {
        this.rounds = rounds;
        this.extChecks = extChecks;
        this.plans = plans;
        this.finals = finals;
        this.preps = preps;
        this.docs = docs;
        this.items = items;
        this.assignments = assignments;
        this.watch = watch;
        this.audit = audit;
        this.settings = settings;
        this.users = users;
        this.ledger = ledger;
    }

    /** 시연 건너뛰기 스위치 — 설정만 본다(DB 문장 아님). */
    public void requireSkipOn() {
        if (!settings.isApprovalSkip()) {
            throw coded(403, "APPROVAL_SKIP_OFF", "결재 건너뛰기는 이 서버에서 쓸 수 없습니다. 체크를 풀고 결재 요청으로 보내 주세요.");
        }
    }

    /** 트랜잭션의 첫 DB 문장 = 건 행 잠금. 형식 밖·없는 건이면 null(호출자가 남의 건과 같은 403 — M2). */
    public BidPrep lockCase(String bidCaseId) {
        return bidCaseId != null && bidCaseId.matches(ID) ? preps.lockPrep(bidCaseId) : null;
    }

    /** 결재 행위(decide·cancel) 선잠금 — payload 의 건 행. 없으면 null. */
    public BidPrep lockCaseOf(ApprovalRequest r) {
        String bid = PrepSubmitLedger.payloadBid(r);
        return bid.isEmpty() ? null : preps.lockPrep(bid);
    }

    private boolean mayWrite(SysUser me, BidPrep p) {
        return p != null && me != null && !OrgScope.isExecRole(me) && BoardAccess.isSalesLine(me)
                && assignments.isActiveAssignee(p.getBidCaseId(), me.getEmpNo());
    }

    /**
     * 상신 판정(잠금 뒤). 순서: 403(없음·남의 건·임원·영업 밖 — 같은 문구) → 400 UI_ID_REQUIRED → 409 WATCH_GOAL_REQUIRED → 409 STATE_CHANGED →
     * 409 CASE_CLOSED → 409 SUBMIT_PENDING | ALREADY_SUBMITTED → 409 SUBMIT_INCOMPLETE(missing) → 결재자(400 APPROVER_NOT_RESOLVED).
     */
    public SysUser plan(SysUser me, BidPrep p, BoardUiIds.Ui ui) {
        if (!mayWrite(me, p)) {
            throw new ApiException(403, NOT_ALLOWED);
        }
        if (ui == null || !ui.isValid()) {
            throw uiRequired();
        }
        watch.requireGoal(me.getEmpNo(), p);   // 179 — 관심 건이면 전용 코드(검사 순서: 관심 건 → 상태 → 빠진 과정)
        if (!PrepBoardService.CHECK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
        String bid = p.getBidCaseId();
        if (PrepStage5.isFinal(marksOf(preps.selectStageMarksOfForUpdate(bid)))) {
            throw closed();
        }
        String st = status(PrepSubmitLedger.markOf(ledger.current(bid)), ledger.pendingOf(bid) != null);
        if (S_PENDING.equals(st)) {
            throw coded(409, "SUBMIT_PENDING", "영업팀장 확인을 기다리는 중입니다.");
        }
        if (S_SUBMITTED.equals(st)) {
            throw coded(409, "ALREADY_SUBMITTED", "이미 제출한 건입니다.");
        }
        List<Map<String, Object>> miss = missing(bid, p.getStateCd());
        if (!miss.isEmpty()) {
            throw incomplete(miss);
        }
        boolean leadInvolved = BidAssignmentService.LEAD_ROLE.equals(BoardAccess.role(me)) || assignments.anyActiveLead(bid);
        SysUser approver = leadInvolved ? assignments.resolveApprover(me, true) : assignments.sameTeamLead(me);
        if (approver == null) {
            throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        return approver;
    }

    /** NEXT 196 — 상세 proposal_final_owner_cd('SALES'|'DESIGNER'|null). 읽기만. */
    public String finalOwnerOf(String bid) {
        return finals.ownerCdOf(bid);
    }

    /** 빠진 과정 — 순서 고정(화면이 이 순서로 붉은 상자에 나열). detail 은 값이 있을 때만. */
    public List<Map<String, Object>> missing(String bid, String state) {
        List<Map<String, Object>> m = new ArrayList<Map<String, Object>>();
        // 12-11 병행 — 사전준비 승인(WRITE_NOT_STARTED)은 더 묻지 않는다. 상태 정합은 plan 의 CHECK_STATES 검사가 맡는다.
        // NEXT 196(사용자 12-14 밤3 Q2) — 전산·디자이너 배정은 필수가 아니다: '제안서 담당자 배정' 항목을 뺐다.
        String due = preps.selectProposalPlanDate(bid);
        if (due == null || due.trim().isEmpty()) {
            m.add(item("PROPOSAL_DUE", "제안서 작성기한", null));
        }
        if (officialDue(bid) == null) {   // 12-15 사용자 — 공고 마감일 필수(현황 표 제출 칸과 같은 선)
            m.add(item("FINAL_SUBMIT_DUE", "제안서 공고 마감일", null));
        }
        if (!ProposalFinals.confirmed(items, bid)) {   // NEXT 196 — 디자이너 배정 건은 디자이너 최종본, 아니면 담당 영업 최종본(둘 다 영업팀장 → 건 부서 부장 결재 끝)
            m.add(item("PROPOSAL_FINAL", "제안서 확정본(최종 결재 완료)", null));
        }
        PrepDocCount dc = docs.selectDocCount(bid);
        int total = dc == null ? 0 : dc.getReqTotal();
        int ready = dc == null ? 0 : dc.getReqReady();
        if (total < 1) {
            m.add(item("SUBMIT_DOCS", "구비서류 준비", "필수 서류 목록이 없습니다"));
        } else if (ready < total) {
            m.add(item("SUBMIT_DOCS", "구비서류 준비", "필수 " + total + "건 중 " + ready + "건 준비"));
        }
        if (preps.countValidAttachByTask(bid, "PROP_APPR") < 1) {
            m.add(item("PROP_APPR", "제안서 품의 자료", null));
        }
        return m;
    }

    /** 상신 때 쓸 진행 행 개정 번호(payload check_rev). 잠금 안에서 부른다. */
    public int nextCheckRev(String bid) {
        PrepBoardCheck c = ledger.current(bid);
        return c == null ? 1 : c.getRevNo() + 1;
    }

    /** 결재 제목 — 기관 이름만(사유·사번 없음). */
    public String titleOf(String bid) {
        String n = preps.selectInstitutionNameByBid(bid);
        String t = "제안서 제출 확인 — " + (n == null ? "" : n.trim());
        return t.length() > 180 ? t.substring(0, 180) : t;
    }

    /** 확정 취소 상신 판정 결과(잠금 안에서만 만든다). */
    public static final class ReopenPlan {
        public final SysUser approver;
        public final int checkRev;
        public final String sectionCd;
        public final String reason;

        ReopenPlan(SysUser approver, int checkRev, String sectionCd, String reason) {
            this.approver = approver;
            this.checkRev = checkRev;
            this.sectionCd = sectionCd;
            this.reason = reason;
        }
    }

    /**
     * 확정 취소 상신 판정(건 잠금 뒤). 순서: 403(없음·남의 건·임원·영업 밖 — 같은 문구) → 400 UI_ID_REQUIRED → 400 BAD_VALUE(section_cd) →
     * 400/422 사유(checkedText) → 409 WATCH_APPROVAL_BLOCKED → 409 STATE_CHANGED → 409 CASE_CLOSED → 409 NOT_SUBMITTED → 409 REOPEN_PENDING →
     * 결재자(400 APPROVER_NOT_RESOLVED, 결재선은 [제출]과 같다).
     */
    public ReopenPlan planReopen(SysUser me, BidPrep p, PrepIn.ReopenReq in, BoardUiIds.Ui ui) {
        if (!mayWrite(me, p)) {
            throw new ApiException(403, REOPEN_NOT_ALLOWED);
        }
        if (ui == null || !ui.isValid()) {
            throw uiRequired();
        }
        String sec = in == null || in.getSectionCd() == null ? "" : in.getSectionCd().trim();
        if (!"PREP".equals(sec) && !"PROPOSAL".equals(sec)) {
            throw coded(400, "BAD_VALUE", "section_cd는 PREP 또는 PROPOSAL이어야 합니다.");
        }
        String raw = in.getReason() == null ? "" : in.getReason().trim();
        if (raw.isEmpty()) {
            throw coded(400, "REASON_REQUIRED", "확정 취소 사유를 적어 주세요.");
        }
        String reason = BoardMaterialService.checkedText(raw, REASON_MAX, "사유", true);   // 길이·제어문자 400, 개인정보 422
        watch.requireNoWatchApproval(p);
        if (!PrepBoardService.CHECK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
        String bid = p.getBidCaseId();
        if (PrepStage5.isFinal(marksOf(preps.selectStageMarksOfForUpdate(bid)))) {
            throw coded(409, "CASE_CLOSED", "결과가 정해진(끝난) 건이라 확정 취소할 수 없습니다.");
        }
        PrepBoardCheck cur = ledger.current(bid);
        if (!PrepBoardService.DONE.equals(PrepSubmitLedger.markOf(cur))) {
            throw coded(409, "NOT_SUBMITTED", "영업팀장 확인이 끝난 건만 확정 취소를 요청할 수 있습니다.");
        }
        if (ledger.reopenPendingOf(bid) != null) {
            throw coded(409, "REOPEN_PENDING", "확정 취소 결재가 진행 중입니다.");
        }
        boolean leadInvolved = BidAssignmentService.LEAD_ROLE.equals(BoardAccess.role(me)) || assignments.anyActiveLead(bid);
        SysUser approver = leadInvolved ? assignments.resolveApprover(me, true) : assignments.sameTeamLead(me);
        if (approver == null) {
            throw coded(400, "APPROVER_NOT_RESOLVED", "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        return new ReopenPlan(approver, cur.getRevNo(), sec, reason);
    }

    public String reopenTitleOf(String bid) {
        String n = preps.selectInstitutionNameByBid(bid);
        String t = "확정 취소(제출 확인 해제) — " + (n == null ? "" : n.trim());
        return t.length() > 180 ? t.substring(0, 180) : t;
    }

    /** 요청·단계 행을 만든 뒤 — 칸은 그대로(DONE, 잠금 유지), 이력·성공 감사만(사유는 싣지 않는다 — payload·결재 카드에만). */
    public void claimReopen(BidPrep p, Long reqId, SysUser me, Actor actor, BoardUiIds.Ui ui) {
        String bid = p.getBidCaseId();
        int v = BoardMaterialService.verified(actor);
        preps.insertLog(bid, EV_REOPEN_SUBMIT, p.getStateCd(), p.getStateCd(), PrepSubmitLedger.COL, reqId, null, me.getEmpNo(), v, Times.nowIso());
        audit.record(bid, EV_REOPEN_SUBMIT, "OK", p.getStateCd(), REOPEN_TASK, actor, ui);
    }

    /**
     * 확정 취소 승인 반영(같은 트랜잭션 — 예외면 승인째 롤백). 역할·담당 판정은 apply 와 같다. 확인 칸이 DONE 이고 개정이 payload check_rev 와
     * 같아야 한다(아니면 409 STATE_CHANGED). 새 개정 NONE 행 → 상세 status NONE → [제출]로 다시 팀장 확인. 기관 제출일 가짜 칸은 건드리지 않는다(가정 A4).
     */
    public String applyReopen(ApprovalRequest r, SysUser decider, Actor actor, BoardUiIds.Ui ui, boolean auto) {
        BidPrep p = lockCaseOf(r);
        if (p == null) {
            throw stateChanged();
        }
        watch.requireNoWatchApproval(p);
        String bid = p.getBidCaseId();
        if (!auto) {
            String dRole = BoardAccess.role(decider);
            boolean head = BidAssignmentService.HEAD_ROLE.equals(dRole);
            if ((!head && !BidAssignmentService.LEAD_ROLE.equals(dRole)) || assignments.isActiveAssignee(bid, decider.getEmpNo())) {
                throw new ApiException(403, "이 확정 취소를 승인할 수 없습니다.");
            }
            if (leadInvolved(r, bid) && !head) {
                throw coded(409, "APPROVER_ROLE_MISMATCH",
                        "영업팀장이 관련된 확정 취소는 영업부장만 승인할 수 있습니다. 반려하거나 요청을 취소한 뒤 다시 올리세요.");
            }
        }
        if (!assignments.isActiveAssignee(bid, r.getRequesterEmpNo())) {
            throw coded(409, "REQUESTER_GONE", "요청한 담당자가 담당에서 빠져 승인할 수 없습니다. 반려하세요.");
        }
        if (!PrepBoardService.CHECK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
        PrepBoardCheck cur = null;
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOfForUpdate(bid)) {
            marks.put(k.getColCd(), k.getMarkCd());
            if (PrepSubmitLedger.COL.equals(k.getColCd())) {
                cur = k;
            }
        }
        if (PrepStage5.isFinal(marks)) {
            throw coded(409, "CASE_CLOSED", "결과가 정해진(끝난) 건이라 확정 취소할 수 없습니다.");
        }
        int rev = PrepSubmitLedger.payloadRev(r);
        if (cur == null || !PrepBoardService.DONE.equals(cur.getMarkCd()) || rev <= 0 || cur.getRevNo() != rev) {
            throw stateChanged();
        }
        int v = auto ? 0 : BoardMaterialService.verified(actor);
        ledger.write(bid, PrepSubmitLedger.COL, cur, PrepBoardService.NONE, Times.todayKst(), decider.getEmpNo(),
                PrepBoardService.actorName(decider), v, ui);
        preps.insertLog(bid, EV_REOPEN_APPROVE, p.getStateCd(), p.getStateCd(), PrepSubmitLedger.COL, r.getReqId(),
                auto ? TargetChangeService.AUTO_LABEL : null, decider.getEmpNo(), v, Times.nowIso());
        if (auto) {
            audit.record(bid, EV_REOPEN_APPROVE, "OK", p.getStateCd(), ProposalAssignService.CAUSE_DEMO_SKIP,
                    Actor.claimed(decider.getEmpNo()), ui);
        }
        return auto ? "시연 자동 승인 — 확정 취소" : "확정 취소 — 제출 확인 해제";
    }

    /** 요청·단계 행을 만든 뒤 같은 트랜잭션에서 — 진행 행 + 이력 + 성공 감사(요청자 OK, 건너뛰기여도 OK — M4 ③). */
    public void claim(BidPrep p, Long reqId, SysUser me, Actor actor, BoardUiIds.Ui ui) {
        String bid = p.getBidCaseId();
        int v = BoardMaterialService.verified(actor);
        ledger.write(bid, PrepSubmitLedger.COL, ledger.current(bid), PrepBoardService.IN_PROGRESS, Times.todayKst(),
                me.getEmpNo(), PrepBoardService.actorName(me), v, ui);
        preps.insertLog(bid, EV_SUBMIT, p.getStateCd(), p.getStateCd(), PrepSubmitLedger.COL, reqId, null, me.getEmpNo(), v, Times.nowIso());
        audit.record(bid, EV_SUBMIT, "OK", p.getStateCd(), TASK, actor, ui);
    }

    /**
     * 승인 반영(같은 트랜잭션 — 예외면 승인째 롤백). auto=false: 결재자 역할·비담당(403)·팀장 관련이면 부장만(409 APPROVER_ROLE_MISMATCH),
     * 감사는 decide 의 auditPrep 이 쓴다(여기서 쓰지 않는다). auto=true(시연): 처리자 = 결재자, EMP_VERIFIED=0, 감사 OK/DEMO_SKIP(M4).
     * 확인 행·끝남 판정은 잠금 읽기(selectStageMarksOfForUpdate — M6 완화), 진행 행 개정이 payload check_rev 와 다르면 409(M5 ③).
     */
    public String apply(ApprovalRequest r, SysUser decider, Actor actor, BoardUiIds.Ui ui, boolean auto) {
        BidPrep p = lockCaseOf(r);
        if (p == null) {
            throw stateChanged();
        }
        watch.requireNoWatchApproval(p);   // 상신 뒤 관심 건(WATCH)으로 바뀌었으면 승인째 되돌린다(409 WATCH_APPROVAL_BLOCKED)
        String bid = p.getBidCaseId();
        if (!auto) {
            String dRole = BoardAccess.role(decider);
            boolean head = BidAssignmentService.HEAD_ROLE.equals(dRole);
            if ((!head && !BidAssignmentService.LEAD_ROLE.equals(dRole)) || assignments.isActiveAssignee(bid, decider.getEmpNo())) {
                throw new ApiException(403, "이 제안서 제출 확인을 승인할 수 없습니다.");
            }
            if (leadInvolved(r, bid) && !head) {
                throw coded(409, "APPROVER_ROLE_MISMATCH",
                        "영업팀장이 관련된 제출 확인은 영업부장만 승인할 수 있습니다. 반려하거나 요청을 취소한 뒤 다시 올리세요.");
            }
        }
        if (!assignments.isActiveAssignee(bid, r.getRequesterEmpNo())) {
            throw coded(409, "REQUESTER_GONE", "요청한 담당자가 담당에서 빠져 승인할 수 없습니다. 반려하세요.");
        }
        if (!PrepBoardService.CHECK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
        PrepBoardCheck cur = null;
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOfForUpdate(bid)) {
            marks.put(k.getColCd(), k.getMarkCd());
            if (PrepSubmitLedger.COL.equals(k.getColCd())) {
                cur = k;
            }
        }
        if (PrepStage5.isFinal(marks)) {
            throw closed();
        }
        int rev = PrepSubmitLedger.payloadRev(r);
        if (cur == null || !PrepBoardService.IN_PROGRESS.equals(cur.getMarkCd()) || (rev > 0 && cur.getRevNo() != rev)) {
            throw stateChanged();
        }
        List<Map<String, Object>> miss = missing(bid, p.getStateCd());
        if (!miss.isEmpty()) {
            throw incomplete(miss);
        }
        int v = auto ? 0 : BoardMaterialService.verified(actor);
        ledger.write(bid, PrepSubmitLedger.COL, cur, PrepBoardService.DONE, Times.todayKst(), decider.getEmpNo(),
                PrepBoardService.actorName(decider), v, ui);
        preps.insertLog(bid, EV_APPROVE, p.getStateCd(), p.getStateCd(), PrepSubmitLedger.COL, r.getReqId(),
                auto ? TargetChangeService.AUTO_LABEL : null, decider.getEmpNo(), v, Times.nowIso());
        if (auto) {
            audit.record(bid, EV_APPROVE, "OK", p.getStateCd(), ProposalAssignService.CAUSE_DEMO_SKIP,
                    Actor.claimed(decider.getEmpNo()), ui);
        }
        return auto ? "시연 자동 승인 — 제안서 제출 확인" : "제안서 제출 확인";
    }

    /** 반려·취소 후크 — 진행 행이 이 요청의 것이면 시작 전 행, 그리고 이력(사유 없음 — 반려 사유는 결재 의견·쪽지로만). 감사는 decide·cancel 의 auditPrep. */
    public void afterEnded(ApprovalRequest r, String event, SysUser me, Actor actor, BoardUiIds.Ui ui) {
        BidPrep p = lockCaseOf(r);
        if (p == null) {
            return;
        }
        String bid = p.getBidCaseId();
        int v = BoardMaterialService.verified(actor);
        PrepBoardCheck cur = ledger.current(bid);
        int rev = PrepSubmitLedger.payloadRev(r);
        if (ApprovalTypes.PREP_LEAD_CHECK.equals(r.getReqType())
                && PrepBoardService.IN_PROGRESS.equals(PrepSubmitLedger.markOf(cur)) && (rev <= 0 || cur.getRevNo() == rev)) {
            ledger.write(bid, PrepSubmitLedger.COL, cur, PrepBoardService.NONE, Times.todayKst(), me.getEmpNo(),
                    PrepBoardService.actorName(me), v, ui);
        }
        preps.insertLog(bid, event, p.getStateCd(), p.getStateCd(), PrepSubmitLedger.COL, r.getReqId(), null, me.getEmpNo(), v, Times.nowIso());
    }

    /** L4 — 결재함 can_decide 를 apply 의 역할 판정과 맞춘다(눌러서 403·409 가 나지 않게). eligibility 와 AND 로 쓴다. */
    public boolean mayDecide(SysUser me, ApprovalRequest r) {
        if (me == null) {
            return false;
        }
        String bid = PrepSubmitLedger.payloadBid(r);
        String role = BoardAccess.role(me);
        boolean head = BidAssignmentService.HEAD_ROLE.equals(role);
        if ((!head && !BidAssignmentService.LEAD_ROLE.equals(role)) || bid.isEmpty() || assignments.isActiveAssignee(bid, me.getEmpNo())) {
            return false;
        }
        return head || !leadInvolved(r, bid);
    }

    private boolean leadInvolved(ApprovalRequest r, String bid) {
        SysUser requester = users.selectByEmpNo(r.getRequesterEmpNo());
        return requester == null || BidAssignmentService.LEAD_ROLE.equals(BoardAccess.role(requester)) || assignments.anyActiveLead(bid);
    }

    /** 시연 자동 승인 여부 — 제목 머리(서버만 쓰는 값, 건너뛰기 경로에서만 붙는다). */
    public static boolean autoApproved(ApprovalRequest r) {
        return r != null && r.getTitle() != null && r.getTitle().startsWith(TargetChangeService.AUTO_TITLE_PREFIX);
    }

    /** 상세 proposal_submit(허가 열람은 호출자가 null). 키 순서 고정. 반려 상태·사유 키는 없다(사유는 쪽지로만). */
    public Map<String, Object> viewOf(SysUser me, BidPrep p) {
        String bid = p.getBidCaseId();
        PrepBoardCheck cur = ledger.current(bid);
        ApprovalRequest pend = ledger.pendingOf(bid);
        String st = status(PrepSubmitLedger.markOf(cur), pend != null);
        boolean submitted = S_SUBMITTED.equals(st);
        PrepBoardCheck date = submitted ? ledger.currentDate(bid) : null;
        boolean writer = mayWrite(me, p);
        boolean goal = WatchGate.isGoal(p);
        boolean openState = PrepBoardService.CHECK_STATES.contains(p.getStateCd());
        String block = null;
        if (!writer) {
            block = "NOT_ASSIGNEE";
        } else if (!goal) {
            block = "WATCH_CASE";
        } else if (!openState) {
            block = "STATE";
        } else if (S_PENDING.equals(st)) {
            block = "SUBMIT_PENDING";
        } else if (submitted) {
            block = "ALREADY_SUBMITTED";
        } else if (PrepStage5.isFinal(marksOf(preps.selectStageMarksOf(bid)))) {
            block = "CASE_CLOSED";
        }
        boolean canSubmit = block == null;
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("status", st);
        m.put("approved_on", submitted ? cur.getMarkDate() : null);
        m.put("submitted_on", date == null ? null : date.getMarkDate());
        m.put("submitted_rev", date == null ? 0 : date.getRevNo());
        m.put("pending_req_id", pend == null ? null : pend.getReqId());
        m.put("can_submit", canSubmit);
        m.put("can_cancel", pend != null && me != null && me.getEmpNo() != null && me.getEmpNo().equals(pend.getRequesterEmpNo()));
        m.put("can_set_submitted_on", submitted && writer && goal && openState);
        m.put("submit_block", block);
        m.put("approval_skip_available", canSubmit && settings.isApprovalSkip());
        ApprovalRequest reo = submitted ? ledger.reopenPendingOf(bid) : null;
        boolean canReopen = submitted && reo == null && writer && goal && openState
                && !PrepStage5.isFinal(marksOf(preps.selectStageMarksOf(bid)));
        m.put("reopen_pending_req_id", reo == null ? null : reo.getReqId());
        m.put("can_reopen", canReopen);
        m.put("can_cancel_reopen", reo != null && me != null && me.getEmpNo() != null && me.getEmpNo().equals(reo.getRequesterEmpNo()));
        m.put("reopen_skip_available", canReopen && settings.isApprovalSkip());
        String lockReason = PrepLeadLock.reasonFrom(st, reo != null);   // 12-11 — 결재를 올린 때(PENDING)부터 1·2구간 잠금. 서버 차단은 PrepLeadLock.require
        m.put("lead_locked", lockReason != null);
        m.put("lead_lock_reason", lockReason);   // CHECK_PENDING | CHECKED | REOPEN_PENDING | null
        m.put("lead_lock_editable", lockReason == null ? new ArrayList<String>() : new ArrayList<String>(PrepLeadLock.EDITABLE_WHEN_LOCKED));
        return m;
    }

    public boolean hasPending(String bid) {
        return ledger.pendingOf(bid) != null;
    }

    public boolean hasReopenPending(String bid) {
        return ledger.reopenPendingOf(bid) != null;
    }

    /** 건 행을 이미 잠근 호출자(중단)용 — 잠금 읽기로 대기 확인 요청이 있는지 본다. */
    public boolean hasPendingLocked(String bid) {
        return ledger.hasPendingLocked(bid, ApprovalTypes.PREP_LEAD_CHECK);
    }

    /** 건 행을 이미 잠근 호출자(중단)용 — 잠금 읽기로 대기 확정 취소 요청이 있는지 본다. */
    public boolean hasReopenPendingLocked(String bid) {
        return ledger.hasPendingLocked(bid, ApprovalTypes.PREP_LEAD_REOPEN);
    }

    /** 승인 취소 가드(taskReopenBlock)용 판정 — 확인 유효(DONE)면 잠김. 확정 취소 대기 중에도 DONE 이라 잠김(사용자 D). 1·2구간 쓰기 차단은 PrepLeadLock. */
    public boolean isLeadLocked(String bid) {
        return PrepBoardService.DONE.equals(PrepSubmitLedger.markOf(ledger.current(bid)));
    }

    /**
     * 영업·전산 작업 [승인 취소](12-08·12-11) 가드 —제안서 제출 확인이 결재 중(SUBMIT_PENDING)·확인 끝(ALREADY_SUBMITTED, 확정 취소 대기 포함)·
     * 결과 확정(CASE_CLOSED)이면 그 코드, 아니면 null. locked=true 는 건 행을 이미 잠근 호출자(잠금 읽기), false 는 화면 플래그용 읽기.
     */
    public String taskReopenBlock(String bid, boolean locked) {
        boolean pending = locked ? ledger.hasPendingLocked(bid, ApprovalTypes.PREP_LEAD_CHECK) : ledger.pendingOf(bid) != null;
        if (pending) {
            return "SUBMIT_PENDING";
        }
        if (isLeadLocked(bid)) {
            return "ALREADY_SUBMITTED";
        }
        List<PrepBoardCheck> marks = locked ? preps.selectStageMarksOfForUpdate(bid) : preps.selectStageMarksOf(bid);
        if (PrepStage5.isFinal(marksOf(marks))) {
            return "CASE_CLOSED";
        }
        return null;
    }

    public Set<String> pendingByCase() {
        return ledger.pendingCases();
    }

    /** 확정 취소 결재 대기 중인 건 번호(질의 1회) — 현황판·목록 제출 칸의 '취소 대기' 표기용. */
    public Set<String> reopenPendingByCase() {
        return ledger.reopenPendingCases();
    }

    /**
     * 제출 칸 표기 상태(새 키 submit_status) — 기존 status 4값에 REOPEN_PENDING 추가. 확정 취소 대기는 mark_cd 가 DONE 그대로이므로
     * SUBMITTED 일 때만 REOPEN_PENDING 으로 바뀐다(옛 키·값 의미 불변).
     */
    public static String cellStatus(String status, boolean reopenPending) {
        return S_SUBMITTED.equals(status) && reopenPending ? R_PENDING : status;
    }

    public static final String REOPEN_PENDING_LABEL = "취소 대기";

    /** 읽기 규칙 하나 — DONE = SUBMITTED, 결재 중 요청이 있으면 PENDING, 그 밖 NONE(옛 진행·대상 아님 포함). */
    public static String status(String mark, boolean pending) {
        if (PrepBoardService.DONE.equals(mark)) {
            return S_SUBMITTED;
        }
        return pending ? S_PENDING : S_NONE;
    }

    /** 허가 열람 이력에서 뺄 사건(M3). */
    public static boolean isSubmitEvent(String ev) {
        return ev != null && (ev.startsWith("LEAD_CHECK_") || ev.startsWith("LEAD_REOPEN_") || EV_DATE.equals(ev));
    }

    /**
     * 기관 제출일 적기(사용자 12-07) — 승인 뒤(SUBMITTED)에만, 활성 담당 영업. 순서: 잠금 → 403 → 400 UI → 409 관심 → 409 상태 → 409 NOT_SUBMITTED →
     * 400 BAD_DATE(형식·미래) → 400 BAD_VALUE(base_rev) → 409 STALE_CHECK → 같은 값이면 저장 없이 → 새 개정 + 이력(값 없음) + 감사 OK(값 없음).
     */
    @Transactional
    public Map<String, Object> setSubmittedOn(SysUser me, Actor actor, String bidCaseId, PrepIn.SubmitDate in, BoardUiIds.Ui ui) {
        BidPrep p = lockCase(bidCaseId);
        if (!mayWrite(me, p)) {
            throw new ApiException(403, DATE_NOT_ALLOWED);
        }
        if (ui == null || !ui.isValid()) {
            throw uiRequired();
        }
        watch.requireNoWatchApproval(p);
        if (!PrepBoardService.CHECK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
        String bid = p.getBidCaseId();
        if (!PrepBoardService.DONE.equals(PrepSubmitLedger.markOf(ledger.current(bid)))) {
            throw coded(409, "NOT_SUBMITTED", "영업팀장 확인이 끝난 뒤에 기관 제출일을 적을 수 있습니다.");
        }
        String day = parseDay(in == null ? null : in.getSubmittedOn());
        if (day == null) {
            throw coded(400, "BAD_DATE", "기관 제출일을 yyyy-MM-dd 형식으로 적어 주세요.");
        }
        if (day.compareTo(Times.todayKst()) > 0) {
            throw coded(400, "BAD_DATE", "기관 제출일은 오늘 이후로 적을 수 없습니다.");
        }
        Integer base = in.getBaseRev();
        if (base == null || base.intValue() < 0) {
            throw coded(400, "BAD_VALUE", "base_rev가 필요합니다.");
        }
        PrepBoardCheck cur = ledger.currentDate(bid);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base.intValue()) {
            throw coded(409, "STALE_CHECK", "그 사이 다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        boolean same = cur != null && day.equals(cur.getMarkDate());
        PrepBoardCheck saved = cur;
        int v = BoardMaterialService.verified(actor);
        if (!same) {
            saved = ledger.write(bid, PrepSubmitLedger.DATE_COL, cur, PrepBoardService.DONE, day, me.getEmpNo(),
                    PrepBoardService.actorName(me), v, ui);
            preps.insertLog(bid, EV_DATE, p.getStateCd(), p.getStateCd(), PrepSubmitLedger.DATE_COL, null, null, me.getEmpNo(), v, Times.nowIso());
        }
        audit.record(bid, EV_DATE, "OK", p.getStateCd(), DATE_TASK, actor, ui);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("submitted_on", saved.getMarkDate());
        out.put("submitted_rev", saved.getRevNo());
        out.put("saved", !same);
        return out;
    }

    // ── 내부 ─────────────────────────────────────────────────────────

    private static String parseDay(String s) {
        if (s == null || !s.trim().matches(DAY)) {
            return null;
        }
        try {
            String d = LocalDate.parse(s.trim()).toString();
            return d.equals(s.trim()) ? d : null;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 공고 마감일 — 금고 건은 수기 FINAL_SUBMIT_DUE → 공고 상태 기록 담당 마감 → 입찰공고 확인값, 그 밖은 수기만(12-16). 값은 응답·메시지에 싣지 않는다. */
    private String officialDue(String bid) {
        BidPrep s = preps.selectBidSubject(bid);
        String subject = s == null ? null : s.getBidSubjectCd();
        String notice = null, record = null;
        if (subject == null || BidSubjects.MAIN_BANK.equals(subject)) {
            BidPrep p = preps.selectPrep(bid);
            notice = p == null || p.getInstitutionId() == null ? null
                    : PrepBoardService.noticeDeadline(extChecks.selectLatestNoticeDeadlineOf(p.getInstitutionId()));
            record = p == null ? null : SubmitDue.recordFor(p.getStateCd(), rounds.recordEndOf(p.getInstitutionId()));
        }
        PrepPlanDate fc = plans.selectCurrentOne(bid, PrepSteps.FINAL_SUBMIT_DUE);
        return SubmitDue.official(subject, notice, record, fc == null ? null : CalendarService.day(fc.getPlanDate()));
    }

    private static Map<String, String> marksOf(List<PrepBoardCheck> rows) {
        Map<String, String> m = new HashMap<String, String>();
        for (PrepBoardCheck k : rows) {
            m.put(k.getColCd(), k.getMarkCd());
        }
        return m;
    }

    private static Map<String, Object> item(String code, String label, String detail) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("label", label);
        if (detail != null) {
            m.put("detail", detail);
        }
        return m;
    }

    static ApiException incomplete(List<Map<String, Object>> miss) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", "SUBMIT_INCOMPLETE");
        d.put("message", "빠진 과정이 있어 제출할 수 없습니다.");
        d.put("missing", miss);
        return ApiException.withDetail(409, d);
    }

    private static ApiException uiRequired() {
        return coded(400, "UI_ID_REQUIRED", "화면 정보가 올바르지 않습니다. 화면을 새로 고친 뒤 다시 눌러 주세요.");
    }

    private static ApiException stateChanged() {
        return coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
    }

    private static ApiException closed() {
        return coded(409, "CASE_CLOSED", "결과가 정해진(끝난) 건이라 제출할 수 없습니다.");
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
