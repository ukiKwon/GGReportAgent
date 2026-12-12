package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.BidTargetMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Component;

import com.kbstar.kgi.ggreport.web.support.Times;

import java.time.LocalDate;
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

    private final BidTargetMapper targets;
    private final BidTargetSettings targetSettings;

    private final SysUserMapper users;

    public WatchGate(PrepMapper preps, BidAssignmentMapper assignments, BidTargetMapper targets, BidTargetSettings targetSettings,
                     SysUserMapper users) {
        this.users = users;
        this.preps = preps;
        this.assignments = assignments;
        this.targets = targets;
        this.targetSettings = targetSettings;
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

    /** 179 — 관심 건 제출·배정 시도 전용 코드와 목표 결재 대기 상태. */
    public static final String GOAL_REQUIRED = "WATCH_GOAL_REQUIRED";
    public static final String GR_NONE = "NONE", GR_MINE = "MINE", GR_OTHER = "OTHER";
    private static final String GOAL_REQUIRED_MSG = "관심 기관 건입니다. 먼저 목표 기관 결재를 받아야 합니다.";

    /**
     * 179(사용자 12-12·12-13) — 관심 건이면 안쪽 사람(♥ 주인·활성 담당)에게 409 {code: WATCH_GOAL_REQUIRED, message, goal_request: NONE|MINE|OTHER,
     * can_request_goal}, 바깥 사람은 404(관심 건이 있다는 사실도 알리지 않는다 — security F2, 호출자 확인에 기대지 않는다).
     * 목표 건이면 통과. 사번·결재 번호·이름은 싣지 않는다(기관에 목표 결재가 진행 중인지는 BidTargetService pending_goal_items 와 같은 공개 범위).
     */
    public void requireGoal(String empNo, BidPrep p) {
        if (isGoal(p)) {
            return;
        }
        if (!insider(empNo, p)) {
            throw ApiException.notFound("bid case not found");
        }
        String gr = goalRequestOf(empNo, p);
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", GOAL_REQUIRED);
        d.put("message", GOAL_REQUIRED_MSG);
        d.put("goal_request", gr);
        d.put("can_request_goal", GR_NONE.equals(gr) && isOwner(empNo, p));   // 관심→목표 전환은 ♥ 주인의 결재만 이 건을 옮긴다(PrepOriginService.carryFor)
        d.put("goal_change_mode", goalChangeModeOf(empNo));
        throw ApiException.withDetail(409, d);
    }

    /** 그 사람이 목표 기관 전환을 바로 반영하나(DIRECT) 결재로 올리나(APPROVAL) — BidTargetService.directGoal 과 같은 규칙. 사번을 못 찾으면 APPROVAL. */
    public String goalChangeModeOf(String empNo) {
        SysUser u = empNo == null ? null : users.selectByEmpNo(empNo);
        return BidTargetService.directGoal(u, targetSettings.isApprovalRequired()) ? "DIRECT" : "APPROVAL";
    }

    /**
     * 관심 건의 목표 결재 대기 상태 — 실제 목표 결재 요청 API 가 막는 규칙(BidTargetService.requireNoGoalRequest: 같은 기관·같은 연도·같은 입찰 대상(금고 칸)에
     * 결재 중인 목표 기관 설정(ADD·TO_GOAL, 결과가 이 칸인 EDIT) 하나, 요청자 무관, GOAL_REQUEST_PENDING)과 같은 판정이다 — 없음/내 요청/남의 요청. 목표 건이면 null. 잠금 없음(안내용).
     * 관심 건에는 목표 연도가 없어(주인이 결재 때 고른다) 기준 연도는 올해(KST)다 — 다른 연도를 고르면 서버가 그 연도로 다시 판정한다.
     */
    public String goalRequestOf(String empNo, BidPrep p) {
        if (isGoal(p) || p.getInstitutionId() == null) {
            return null;
        }
        boolean multi = targetSettings.isMultiSubject();
        Integer thisYear = Integer.valueOf(LocalDate.parse(Times.todayKst()).getYear());
        boolean[] g = BidTargetService.goalRequestOf(targets.selectPendingItemsByInst(p.getInstitutionId()), empNo,
                p.getBidSubjectCd(), null, p.getBidRankCd(), thisYear, multi, true);
        if (!g[0]) {
            return GR_NONE;
        }
        return g[1] ? GR_MINE : GR_OTHER;
    }

    public void requireNoWatchApproval(String bidCaseId) {
        requireNoWatchApproval(bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : preps.selectPrep(bidCaseId));
    }
}
