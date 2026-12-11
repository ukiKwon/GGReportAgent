package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 5·6·7단계 쓰기 공통 관문(NEXT 143 단계 3a, 설계 3-4·security C1·C2·L7). 호출자는 반드시 트랜잭션 안에서 {@link #open} 을 <b>첫 DB 접근</b>으로 부른다.
 * 순서: ① 영업 밖 403(DB 없음) → ② BID_PREP 행 FOR UPDATE(첫 문장) → ③ 건 없음·활성 담당 아님 403(같은 응답) → ④ 상태가 CHECK_STATES 밖이면 409 STATE_CHANGED →
 * ⑤ 끝난 건(탈락·협약 완료)이면 409 CASE_CLOSED(security C2 — 읽기만). UI 헤더 400 UI_ID_REQUIRED(C3)는 컨트롤러가 이 관문 <b>앞에서</b> 낸다.
 * 이사회 비대상 변경의 C1(승인 중 결재 근거가 바뀌는 것 차단)은 {@link #requireHoldChangeAllowed} 로 건 상태가 IN_PROGRESS 일 때만 허용한다.
 * 잠금 순서: BID_PREP → BID_ASSIGN_CASE → BOARD_MATERIAL — 이 관문은 BID_PREP 만 잡는다. ⚠️ 사번은 X-Emp-No 자기신고 — 담당 검사는 업무 규칙이지 사칭 방지가 아니다.
 */
@Component
public class PrepWriteGate {
    static final String DENY = "이 입찰 건의 담당자만 바꿀 수 있습니다.";
    /** 메모 끝점(extra 있음) 전용 403 문구 — 모든 거절 사유에 같은 문구(담당 여부를 가르지 않는다). */
    static final String MEMO_DENY = "이 입찰 건의 담당자·팀장만 쓸 수 있습니다.";

    /** 관문을 통과한 건의 잠근 상태와 끝난 건 판정에 쓴 4칸 mark(추정 판정에 다시 쓴다). */
    static final class Opened {
        final String state;
        final Map<String, String> marks;
        final boolean assignee;   // true = 활성 담당자. false = extra(메모 끝점의 팀장)로 통과
        Opened(String state, Map<String, String> marks, boolean assignee) { this.state = state; this.marks = marks; this.assignee = assignee; }
    }

    private final PrepMapper preps;
    private final BidAssignmentService assignments;

    private final PrepLeadLock leadLock;

    public PrepWriteGate(PrepMapper preps, BidAssignmentService assignments, PrepLeadLock leadLock) {
        this.preps = preps; this.assignments = assignments; this.leadLock = leadLock;
    }

    /** 활성 담당자가 아닌 사람에게 한 가지 행위(메모)만 허용하는 추가 판정(사용자 12-06 '팀장도 담당자 메모') — PrepService 의 열람 판정을 그대로 쓴다. */
    interface ExtraWriter {
        boolean allowed(SysUser me, String bidCaseId);
    }

    Opened open(SysUser me, String bidCaseId) {
        return open(me, bidCaseId, null);
    }

    /**
     * 같은 관문에 '활성 담당자 또는 extra 가 허용한 사람'을 통과시킨다(extra 는 BID_PREP 잠금 뒤에 부른다). 그 밖은 담당 아님과 같은 403.
     * 메모 끝점만 쓴다 — 나머지 쓰기는 {@link #open(SysUser, String)} 그대로 활성 담당자만.
     */
    Opened open(SysUser me, String bidCaseId, ExtraWriter extra) {
        String deny = extra != null ? MEMO_DENY : DENY;
        if (!PrepBoardService.canList(me)) { throw new ApiException(403, deny); }
        boolean wellFormed = bidCaseId != null && bidCaseId.matches("[A-Za-z0-9._-]{1,64}");
        String state = wellFormed ? preps.selectStateForUpdate(bidCaseId) : null;   // 이 트랜잭션의 첫 문장 — 앞에 일반 SELECT 를 넣지 말 것
        boolean assignee = state != null && assignments.isActiveAssignee(bidCaseId, me.getEmpNo());
        if (state == null || !(assignee || (extra != null && extra.allowed(me, bidCaseId)))) {
            throw new ApiException(403, deny);
        }
        if (!PrepBoardService.CHECK_STATES.contains(state)) {
            throw coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bidCaseId)) { marks.put(k.getColCd(), k.getMarkCd()); }
        if (PrepStage5.isFinal(marks)) { throw coded(409, "CASE_CLOSED", "끝난 건은 고칠 수 없습니다."); }
        if (extra == null) { leadLock.require(bidCaseId); }   // 12-11 ⑬ⓑ — 1구간 단계는 결재를 올린 때부터 잠김. 담당자 메모(extra)는 예외
        return new Opened(state, marks, assignee);
    }

    /** C1 — 이사회가 비대상으로 들어가거나 나오는 변경은 건 상태가 IN_PROGRESS 일 때만(결재 중·승인 뒤에는 결재 근거가 바뀌지 않게). 위원회는 해당 없음. */
    static void requireHoldChangeAllowed(String step, String caseState, boolean touchesNonTarget) {
        if (PrepSteps.BOARD.equals(step) && touchesNonTarget && !PrepService.IN_PROGRESS.equals(caseState)) {
            throw coded(409, "PLAN_LOCKED", "승인 요청 이후에는 이사회 대상 여부를 바꿀 수 없습니다.");
        }
    }

    static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code); d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
