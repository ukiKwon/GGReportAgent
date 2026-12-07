package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.ApprovalStep;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ApprovalRequestMapper;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.ApprovalTypes;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 제안서 [제출] 팀장 확인(PREP_LEAD_CHECK)의 장부 — 매퍼만 쓴다(서비스 의존 없음: BidAssignmentService 가 주입해도 순환이 없다).
 * 확인 칸(BID_PREP_CHECK PROPOSAL_SUBMIT)·기관 제출일 가짜 칸(SUBMIT_DATE, DB 변경 없음 — PrepBoardColumns 에 없어 현황판 PUT 은 404)·진행 중 요청 찾기·
 * 담당 해제 자동 취소(M5). 추가 전용 INSERT 만(054 권한 SELECT·INSERT). ⚠️ 사번은 X-Emp-No 자기신고일 수 있다.
 */
@Component
public class PrepSubmitLedger {

    public static final String COL = "PROPOSAL_SUBMIT";
    public static final String DATE_COL = "SUBMIT_DATE";
    public static final String TASK = "CK_PROPOSAL_SUBMIT";
    public static final String EV_CANCEL = "LEAD_CHECK_CANCEL";
    public static final String REOPEN_TASK = "CK_PROPOSAL_REOPEN";
    public static final String EV_REOPEN_CANCEL = "LEAD_REOPEN_CANCEL";
    static final String GONE_NOTE = "담당 해제로 자동 취소";
    private static final String ID = "[A-Za-z0-9._-]{1,64}";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final PrepMapper preps;
    private final PrepBoardMapper checks;
    private final ApprovalRequestMapper requests;
    private final BidAssignmentMapper assigns;
    private final PrepAudit audit;

    public PrepSubmitLedger(PrepMapper preps, PrepBoardMapper checks, ApprovalRequestMapper requests,
                            BidAssignmentMapper assigns, PrepAudit audit) {
        this.preps = preps;
        this.checks = checks;
        this.requests = requests;
        this.assigns = assigns;
        this.audit = audit;
    }

    /** 제안서 제출 칸의 현재 개정(없으면 null). */
    public PrepBoardCheck current(String bid) {
        return checks.selectCurrentOne(bid, COL);
    }

    /** 기관 제출일 가짜 칸의 현재 개정(없으면 null). MARK_DATE = 기관에 실제 낸 날. */
    public PrepBoardCheck currentDate(String bid) {
        return checks.selectCurrentOne(bid, DATE_COL);
    }

    public static String markOf(PrepBoardCheck c) {
        return c == null ? PrepBoardService.NONE : c.getMarkCd();
    }

    /** 새 개정 한 줄(cur 의 REV+1). PK 중복이면 409 STALE_CHECK — 잠금을 지나친 동시 쓰기의 마지막 방어선. */
    public PrepBoardCheck write(String bid, String col, PrepBoardCheck cur, String mark, String markDate,
                                String actorEmp, String actorName, int verified, BoardUiIds.Ui ui) {
        BoardUiIds.Ui u = ui == null ? BoardUiIds.unknown() : ui;
        PrepBoardCheck c = new PrepBoardCheck();
        c.setBidCaseId(bid);
        c.setColCd(col);
        c.setRevNo(cur == null ? 1 : cur.getRevNo() + 1);
        c.setMarkCd(mark);
        c.setPrevMarkCd(cur == null ? null : cur.getMarkCd());
        c.setMarkDate(markDate);
        c.setActorEmpNo(actorEmp);
        c.setActorName(actorName);
        c.setEmpVerified(verified);
        c.setScreenId(u.getScreen());
        c.setButtonId(u.getButton());
        c.setUiValid(u.isValid() ? 1 : 0);
        c.setSavedAt(Times.nowIso());
        try {
            checks.insertCheck(c);
        } catch (DuplicateKeyException e) {
            throw stale();
        }
        return c;
    }

    /** 그 건의 진행 중 확인 요청(건당 최대 1 — SUBMIT_PENDING 으로 막는다). payload 의 건 번호는 서버가 DB 원값으로 쓴 것(L2). */
    public ApprovalRequest pendingOf(String bid) {
        if (bid == null) {
            return null;
        }
        for (ApprovalRequest r : requests.selectPendingByType(ApprovalTypes.PREP_LEAD_CHECK)) {
            if (bid.equals(payloadBid(r))) {
                return r;
            }
        }
        return null;
    }

    /** 그 건의 진행 중 확정 취소 요청(건당 최대 1 — REOPEN_PENDING 으로 막는다). */
    public ApprovalRequest reopenPendingOf(String bid) {
        if (bid == null) {
            return null;
        }
        for (ApprovalRequest r : requests.selectPendingByType(ApprovalTypes.PREP_LEAD_REOPEN)) {
            if (bid.equals(payloadBid(r))) {
                return r;
            }
        }
        return null;
    }

    /** 잠금 읽기(현재 읽기)로 그 건의 진행 중 요청이 있는지 본다 — 호출자가 건 행을 먼저 잠근 뒤(중단 abort) 쓴다. 낡은 스냅샷을 건너뛴다. */
    public boolean hasPendingLocked(String bid, String type) {
        if (bid == null) {
            return false;
        }
        for (ApprovalRequest r : requests.selectPendingByTypeForUpdate(type)) {
            if (bid.equals(payloadBid(r))) {
                return true;
            }
        }
        return false;
    }

    /** 진행 중 확인 요청이 있는 건 번호 — 목록·현황표 일괄용(질의 1회). */
    public Set<String> pendingCases() {
        return pendingCases(ApprovalTypes.PREP_LEAD_CHECK);
    }

    /** 진행 중 확정 취소 요청이 있는 건 번호 — 목록·현황표 일괄용(질의 1회). */
    public Set<String> reopenPendingCases() {
        return pendingCases(ApprovalTypes.PREP_LEAD_REOPEN);
    }

    private Set<String> pendingCases(String type) {
        Set<String> out = new HashSet<String>();
        for (ApprovalRequest r : requests.selectPendingByType(type)) {
            String b = payloadBid(r);
            if (!b.isEmpty()) {
                out.add(b);
            }
        }
        return out;
    }

    /**
     * M5 — 배정이 바뀐 뒤(호출자가 건 행을 이미 잠갔다: changeDirect·applyChange) 요청자가 더는 활성 담당이 아닌 진행 중 요청을 닫는다.
     * 단계 SKIPPED → 요청 CANCELLED(0행이면 건너뜀) → 칸이 진행이면 시작 전 행 → 이력·감사. 쪽지는 보내지 않는다. 잠금 순서 = 건 → 결재 행.
     */
    public int cancelForGoneRequesters(String bid, SysUser by, Actor actor, BoardUiIds.Ui uiIn) {
        if (bid == null || !bid.matches(ID) || by == null) {
            return 0;
        }
        BoardUiIds.Ui ui = uiIn == null ? BoardUiIds.unknown() : uiIn;
        int n = 0;
        int verified = BoardMaterialService.verified(actor);
        String now = Times.nowIso();
        for (String type : new String[] {ApprovalTypes.PREP_LEAD_CHECK, ApprovalTypes.PREP_LEAD_REOPEN}) {
            boolean check = ApprovalTypes.PREP_LEAD_CHECK.equals(type);
            // 잠금 읽기: 호출 트랜잭션이 이미 스냅샷을 잡았어도 다른 트랜잭션이 방금 커밋한 대기 요청을 놓치지 않는다(상신 쪽도 건 행을 먼저 잠그므로 직렬화된다).
            for (ApprovalRequest r : requests.selectPendingByTypeForUpdate(type)) {
                if (!bid.equals(payloadBid(r)) || assigns.countActive(bid, r.getRequesterEmpNo()) > 0) {
                    continue;
                }
                for (ApprovalStep s : requests.selectSteps(r.getReqId())) {
                    if ("PENDING".equals(s.getStatus())) {
                        requests.updateStep(s.getStepId(), "SKIPPED", null, 0, null, now);
                    }
                }
                if (requests.updateRequest(r.getReqId(), "CANCELLED", r.getCurrentStep(), GONE_NOTE, now) != 1) {
                    continue;
                }
                if (check) {   // 확정 취소는 칸을 건드리지 않는다(DONE 유지 — 제출은 여전히 유효)
                    PrepBoardCheck cur = current(bid);
                    if (PrepBoardService.IN_PROGRESS.equals(markOf(cur))) {
                        write(bid, COL, cur, PrepBoardService.NONE, Times.todayKst(), by.getEmpNo(), PrepBoardService.actorName(by),
                                verified, ui);
                    }
                }
                String ev = check ? EV_CANCEL : EV_REOPEN_CANCEL;
                BidPrep p = preps.selectPrep(bid);
                String st = p == null ? null : p.getStateCd();
                preps.insertLog(bid, ev, st, st, COL, r.getReqId(), null, by.getEmpNo(), verified, now);
                audit.record(bid, ev, "OK", st, check ? TASK : REOPEN_TASK, actor, ui);
                n++;
            }
        }
        return n;
    }

    /** payload 의 bid_case_id — 형식 밖이거나 읽을 수 없으면 빈 문자열. */
    public static String payloadBid(ApprovalRequest r) {
        String b = read(r == null ? null : r.getPayload()).path("bid_case_id").asText("");
        return b.matches(ID) ? b : "";
    }

    /** payload 의 check_rev — 상신 때 쓴 진행 행 개정 번호(M5 ③). 없으면 0. */
    public static int payloadRev(ApprovalRequest r) {
        return read(r == null ? null : r.getPayload()).path("check_rev").asInt(0);
    }

    private static JsonNode read(String s) {
        try {
            return JSON.readTree(s == null ? "{}" : s);
        } catch (IOException e) {
            return JSON.createObjectNode();
        }
    }

    private static ApiException stale() {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", "STALE_CHECK");
        d.put("message", "그 사이 다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요.");
        return ApiException.withDetail(409, d);
    }
}
