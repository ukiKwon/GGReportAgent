package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.ApprovalStep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ApprovalRequestMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApprovalTypes;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 12-11 ⑬ⓑ — [제안 준비완료](PREP_LEAD_CHECK) 결재를 올린 때부터 1 제안 사전준비·2 제안서 작성 쓰기를 막는 관문(NEXT 148 PrepLeadLock).
 * 잠김 = 확인 칸 DONE(확인 끝·확정 취소 결재 중) 또는 IN_PROGRESS + 결재 중 확인 요청. 풀림 = 상신 취소·반려(afterEnded → NONE)·
 * 확정 취소 승인(applyReopen → NONE)·담당 해제 자동 취소(→ NONE). 예외: 날짜·장소(금리승인·출연금심의위원회·이사회 개최, 제안 발표, 공고 마감일),
 * 4 제안 발표, 담당자 메모, 이사회 회의록, 입찰 없음 확인 기록, 기관 제출일, 전산·디자이너 배정·해제. 판정은 잠금 읽기만 쓴다(호출자 스냅숏과 무관).
 * 잠금 순서: 건(BID_PREP) → 확인 칸 → 결재 행(결재 쪽과 같다). 매퍼·장부·쪽지만 쓴다(순환 없음).
 * 불변식: 상신(claim)은 확인 칸 IN_PROGRESS 와 요청 행을 같은 트랜잭션에서 만든다 — 그래서 IN_PROGRESS 가 아니면 결재 중 요청을 찾지 않는다.
 * ⚠️ 사번은 X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
 */
@Component
public class PrepLeadLock {
    public static final String CODE = "LEAD_LOCKED";
    /** 12-11 사용자 확정 문구 — 세 잠금 사유 모두 같다. */
    static final String LOCKED_MESSAGE = "제안 준비가 완료되어 작성 내용을 수정할 수 없습니다.";
    public static final String R_CHECK_PENDING = "CHECK_PENDING", R_CHECKED = "CHECKED", R_REOPEN_PENDING = "REOPEN_PENDING";

    /** 잠그는 현황표 칸(1·2구간 손 체크). PT·결과·협약·사후 관리는 넣지 않는다. 자동 칸은 원래 409 NOT_MANUAL. */
    static final Set<String> LOCKED_COLS = set("NOTICE_CHECK", "FIN_COMMITTEE", "BIZ_COMMITTEE",
            "BOARD_SECRETARIAT", "BOARD_AUDIT", "BOARD_MONITOR", "BOARD_COMPLIANCE",
            "PRESENT_DOC", "SUBMIT_DOCS", "SUBMIT_MONITOR", "SUBMIT_PROPERTY");
    /** 잠가도 올리고 지울 수 있는 첨부 종류 — 4 제안 발표 자료와 협약 자료(협약 구간은 팀장 확인 뒤에 열린다). */
    static final Set<String> OPEN_ATTACH_KINDS = set("PT_DOC", "PT_SCRIPT", "AGREE_DOC");
    /** 1·2구간 단계(목표일 잠금 판정). PT 는 결재와 무관(규칙 292)이라 넣지 않는다. */
    static final Set<String> SECTION_STEPS = set("NOTICE_CHECK", "INST_ANALYSIS", "PROFIT", "FIN_COMMITTEE", "BIZ_COMMITTEE",
            "BOARD", "RATE_PRE", "PROPOSAL", "PRESENT_DOC", "SUBMIT_DOCS", "SUBMIT_APPR");
    /** 잠긴 동안에도 고칠 수 있는 날짜(그리고 고치면 쪽지) — 개최일 3·제안 발표·제안서 공고 마감일. */
    static final Set<String> DATE_EXCEPT_STEPS = set(PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE, PrepSteps.BOARD,
            "PT", PrepSteps.FINAL_SUBMIT_DUE);
    /** 화면 표시용 — 잠긴 동안 열려 있는 칸 코드(상세 proposal_submit.lead_lock_editable). */
    public static final List<String> EDITABLE_WHEN_LOCKED = Collections.unmodifiableList(Arrays.asList(
            "FIN_COMMITTEE_SCHEDULE", "BIZ_COMMITTEE_SCHEDULE", "BOARD_SCHEDULE", "PT", "FINAL_SUBMIT_DUE",
            "MEMO", "BOARD_MINUTES", "NOBID_ACK", "SUBMITTED_ON"));
    static final String NOTE_KIND = "쪽지";
    private static final String ID = "[A-Za-z0-9._-]{1,64}";

    private final PrepMapper preps;
    private final PrepSubmitLedger ledger;
    private final ApprovalRequestMapper requests;
    private final SysUserMapper users;
    private final NotificationCommandService notes;

    public PrepLeadLock(PrepMapper preps, PrepSubmitLedger ledger, ApprovalRequestMapper requests, SysUserMapper users,
                        NotificationCommandService notes) {
        this.preps = preps;
        this.ledger = ledger;
        this.requests = requests;
        this.users = users;
        this.notes = notes;
    }

    /** null = 열림. 트랜잭션 안에서 부른다. 건 행을 (다시) 잠근 뒤 잠금 읽기로 본다. BID_PREP 이 없는 옛 건은 열림. */
    public String reasonOf(String bid) {
        if (bid == null || !bid.matches(ID) || preps.lockPrep(bid) == null) {
            return null;
        }
        PrepBoardCheck cur = null;
        for (PrepBoardCheck k : preps.selectStageMarksOfForUpdate(bid)) {
            if (PrepSubmitLedger.COL.equals(k.getColCd())) {
                cur = k;
            }
        }
        String mark = PrepSubmitLedger.markOf(cur);
        if (PrepBoardService.DONE.equals(mark)) {
            return ledger.reopenPendingOf(bid) != null ? R_REOPEN_PENDING : R_CHECKED;   // 이유 표시용 — 잠김 여부는 DONE 이 정한다
        }
        if (PrepBoardService.IN_PROGRESS.equals(mark) && ledger.hasPendingLocked(bid, ApprovalTypes.PREP_LEAD_CHECK)) {
            return R_CHECK_PENDING;
        }
        return null;
    }

    /**
     * 표시용 판정(잠금 읽기 없음 — 읽기 전용 트랜잭션의 목록·가져오기 블록용). reasonOf 와 같은 규칙(확인 칸 DONE → 확인 끝/확정 취소 중,
     * IN_PROGRESS + 결재 중 확인 요청 → 결재 중)을 일반 읽기로 본다. 쓰기 직전 관문은 반드시 reasonOf/require(잠금 읽기)를 쓴다.
     */
    public String reasonOfView(String bid) {
        if (bid == null || !bid.matches(ID)) {
            return null;
        }
        String mark = PrepSubmitLedger.markOf(ledger.current(bid));
        if (PrepBoardService.DONE.equals(mark)) {
            return ledger.reopenPendingOf(bid) != null ? R_REOPEN_PENDING : R_CHECKED;
        }
        if (PrepBoardService.IN_PROGRESS.equals(mark) && ledger.pendingOf(bid) != null) {
            return R_CHECK_PENDING;
        }
        return null;
    }

    /** 잠겼으면 409 LEAD_LOCKED. 권한(403·404) 판정 뒤, 쓰기 전에 부른다 — 남의 건 잠금 상태를 알리지 않게. */
    public void require(String bid) {
        String r = reasonOf(bid);
        if (r != null) {
            throw locked(r);
        }
    }

    /** 화면 표시용(잠금 읽기 없음) — 상세 status·확정 취소 대기 여부에서 이유를 만든다. */
    public static String reasonFrom(String status, boolean reopenPending) {
        if (PrepSubmitService.S_PENDING.equals(status)) {
            return R_CHECK_PENDING;
        }
        if (PrepSubmitService.S_SUBMITTED.equals(status)) {
            return reopenPending ? R_REOPEN_PENDING : R_CHECKED;
        }
        return null;
    }

    /** 잠금 409. 문구는 사유와 무관하게 하나(12-11 사용자 확정). lock_reason 은 화면 이유 표시용으로 그대로 싣는다. */
    static ApiException locked(String reason) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", CODE);
        d.put("message", LOCKED_MESSAGE);
        d.put("lock_reason", reason);
        return ApiException.withDetail(409, d);
    }

    /**
     * 잠긴 동안 예외 날짜·장소를 바꿨으면 확인 결재자에게 쪽지 한 통(같은 트랜잭션 — 쪽지 실패면 저장째 되돌아간다).
     * 받는 사람: 결재 중이면 지금 단계 결재자, 확인 끝이면 그 확인을 승인한 사람. 바꾼 사람 본인·없음·비활성이면 보내지 않는다.
     * 본문 = 기관 이름·항목 이름만(날짜·장소 값·사번 없음). 돌려주는 값 = 보낸 수(0·1).
     */
    public int notifyDateChange(String bid, String step, SysUser by) {
        String label = labelOf(step);
        String reason = label == null ? null : reasonOf(bid);
        if (reason == null || by == null) {
            return 0;
        }
        String to = recipientOf(bid, reason);
        if (to == null || to.equals(by.getEmpNo())) {
            return 0;
        }
        SysUser u = users.selectByEmpNo(to);
        if (u == null || !"ACTIVE".equals(u.getStatus())) {
            return 0;
        }
        String inst = preps.selectInstitutionNameByBid(bid);
        notes.create(to, NOTE_KIND, "[일정 변경] '" + (inst == null ? "" : inst.trim()) + "' 건의 " + label
                        + " 일정이 바뀌었습니다. 제안 준비완료 결재 뒤의 변경입니다. 기관 상세에서 확인하세요.",
                null, null, null, null, by.getName());
        return 1;
    }

    static String labelOf(String step) {
        return PrepSteps.FINAL_SUBMIT_DUE.equals(step) ? "제안서 공고 마감" : EventSchedules.LABEL.get(step);   // CEREMONY 는 DATE_EXCEPT 밖
    }

    private String recipientOf(String bid, String reason) {
        if (R_CHECK_PENDING.equals(reason)) {
            ApprovalRequest r = ledger.pendingOf(bid);
            if (r == null) {
                return null;
            }
            for (ApprovalStep s : requests.selectSteps(r.getReqId())) {
                if ("PENDING".equals(s.getStatus())) {
                    return s.getApproverEmpNo();
                }
            }
            return null;
        }
        PrepBoardCheck cur = ledger.current(bid);   // DONE 행 처리자 = 승인한 사람(시연 건너뛰기도 결재자)
        return cur == null ? null : cur.getActorEmpNo();
    }

    private static Set<String> set(String... v) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(v)));
    }
}
