package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * NEXT 140 C2(security F5, 사용자 12-02 Q-2026-12-01-15) — 관심 기관(♥) 제안 준비 건의 열람 관문.
 * 관심 건 = BID_PREP.ORIGIN_CD ≠ 'GOAL'(모르는 값 포함, fail-closed). ♥ 주인(ORIGIN_EMP_NO)·활성 담당자만 본다 —
 * 영업부장·본부장·대표·영업팀장·CONFIRMED 영업 전원 분기보다 <b>먼저</b> 부른다(조직 범위 OrgScope 보다도 먼저).
 * 사전준비 행이 없는 반입 건·목표 건은 null(기존 규칙).
 * ⚠️ 사번은 X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
 * 의존은 매퍼 둘뿐이다(BidAssignmentService 가 이 관문을 부르므로 서비스에 기대면 순환한다).
 */
@Component
public class WatchGate {
    public static final String GOAL = "GOAL";
    private static final String APPROVAL_BLOCKED_MSG =
            "관심 기관 건은 이 결재를 올릴 수 없습니다. 먼저 목표 기관으로 옮겨 주세요(♥를 켠 사람이 목표 기관 전환을 요청).";

    private final PrepMapper preps;
    private final BidAssignmentMapper assignments;

    public WatchGate(PrepMapper preps, BidAssignmentMapper assignments) {
        this.preps = preps;
        this.assignments = assignments;
    }

    /** 목표 건이거나 사전준비 행이 없으면 true(기존 규칙 대상). */
    public static boolean isGoal(BidPrep p) {
        return p == null || GOAL.equals(p.getOriginCd());
    }

    /** null = 관심 건 아님(기존 규칙으로), TRUE/FALSE = 관심 건 열람 가부(기존 규칙을 보지 않는다). */
    public Boolean decide(String empNo, BidPrep p) {
        return isGoal(p) ? null : Boolean.valueOf(insider(empNo, p));
    }

    public Boolean decide(String empNo, String bidCaseId) {
        if (bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64) {
            return null;
        }
        return decide(empNo, preps.selectPrep(bidCaseId));
    }

    /** 관심 건의 안쪽 사람 — ♥ 주인 또는 활성 담당자. */
    public boolean insider(String empNo, BidPrep p) {
        if (empNo == null || p == null) {
            return false;
        }
        return empNo.equals(p.getOriginEmpNo())
                || (p.getBidCaseId() != null && assignments.countActive(p.getBidCaseId(), empNo) > 0);
    }

    public boolean isOwner(String empNo, BidPrep p) {
        return empNo != null && p != null && !isGoal(p) && empNo.equals(p.getOriginEmpNo());
    }

    /** 140 C2 — 관심 건에는 결재(기획승인·이사회 자료·담당자 변경 신청·개설 신청)를 올리지 않는다(사용자 답 전 fail-closed). */
    public void requireNoWatchApproval(BidPrep p) {
        if (!isGoal(p)) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("code", "WATCH_APPROVAL_BLOCKED");
            d.put("message", APPROVAL_BLOCKED_MSG);
            throw ApiException.withDetail(409, d);
        }
    }

    public void requireNoWatchApproval(String bidCaseId) {
        requireNoWatchApproval(bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : preps.selectPrep(bidCaseId));
    }
}
