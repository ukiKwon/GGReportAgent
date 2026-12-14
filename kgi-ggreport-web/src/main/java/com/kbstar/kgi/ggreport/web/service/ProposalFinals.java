package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.domain.TaskSummary;
import com.kbstar.kgi.ggreport.web.mapper.DesignReviewMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/**
 * NEXT 196 — 제안서 확정본(최종본) 담당 판정 한 자리(사용자 12-14 밤3 Q1 ⓐ·Q2·추가 답 B ⓐ, security F1).
 * 확정본 = 디자이너 배정(BID_IT_ASSIGNMENT KIND_CD='DS' 활성)이 있으면 디자이너 작업, 없으면 담당 영업 작업. 둘 다 영업팀장 → 건 부서 부장 결재 끝(최종완료).
 * 디자이너 본이 검토 중(1차·2차완료)이면 배정이 풀려도 그 본을 먼저 끝낸다 — 단 'DS 배정이 있었던 건'에만(F1: 배정 없이 연 본은 담당을 빼앗지 못한다).
 * 새 흐름(사전준비 목표 건)에만 쓴다. 매퍼만 쓴다(서비스 순환 없음). ⚠️ X-Emp-No 자기신고 위의 업무 규칙(사칭 방지 아님).
 */
@Component
public class ProposalFinals {

    public static final String OWNER_SALES = "SALES", OWNER_DESIGNER = "DESIGNER";
    public static final String SALES_TEAM = Teams.DESIGNER_HOME_TEAM;   // 영업
    public static final String BLOCK_IN_REVIEW = "SALES_FINAL_IN_REVIEW";
    public static final String CONFIRMED_CD = "PROPOSAL_FINAL_CONFIRMED";
    /** security F1 — 배정 없는 건의 디자인 작업. ⚠️ 잠정 코드(기획 확정 대기) — 바꾸면 이 상수와 화면 분기만 고친다. */
    public static final String NOT_ASSIGNED_CD = "DESIGNER_NOT_ASSIGNED";

    private final TaskMapper tasks;
    private final ItAssignMapper items;
    private final PrepMapper preps;
    private final DesignReviewMapper locks;

    public ProposalFinals(TaskMapper tasks, ItAssignMapper items, PrepMapper preps, DesignReviewMapper locks) {
        this.tasks = tasks;
        this.items = items;
        this.preps = preps;
        this.locks = locks;
    }

    /** 순수 판정 — 영업·디자이너 상태(없으면 null), 활성 DS 수, DS 배정 이력 수(해제 포함). */
    public static String owner(String salesStatus, String designerStatus, int activeDesigners, int everDesigners) {
        if (Teams.FINAL_STATUS.equals(salesStatus)) {
            return OWNER_SALES;
        }
        if (Teams.FINAL_STATUS.equals(designerStatus)) {
            return OWNER_DESIGNER;
        }
        if (activeDesigners > 0) {
            return OWNER_DESIGNER;
        }
        if (everDesigners > 0 && (Teams.SUBMITTED_STATUS.equals(designerStatus) || Teams.APPROVED_STATUS.equals(designerStatus))) {
            return OWNER_DESIGNER;
        }
        return OWNER_SALES;
    }

    /** 목록 표시용 — 이력 수를 모를 때(옛 4번 규칙). 배포 전 확인 SQL ②③이 0이면 4인자 판과 같다. */
    public static String owner(String salesStatus, String designerStatus, int activeDesigners) {
        return owner(salesStatus, designerStatus, activeDesigners, 1);
    }

    public static boolean isFinalTask(String team, String status) {
        return Teams.FINAL_STATUS.equals(status) && (Teams.DESIGNER_TEAM.equals(team) || SALES_TEAM.equals(team));
    }

    public static boolean confirmed(ItAssignMapper items, String bid) {
        return items.countDesignFinal(bid, Teams.DESIGNER_TEAM, Teams.FINAL_STATUS) > 0
                || items.countDesignFinal(bid, SALES_TEAM, Teams.FINAL_STATUS) > 0;
    }

    public static Set<String> confirmedCases(PrepBoardMapper board) {
        Set<String> out = new HashSet<String>(board.selectDesignFinalCases(Teams.DESIGNER_TEAM, Teams.FINAL_STATUS));
        out.addAll(board.selectDesignFinalCases(SALES_TEAM, Teams.FINAL_STATUS));
        return out;
    }

    public boolean prepGoal(String bid) {
        if (bid == null || !bid.matches("[A-Za-z0-9._-]{1,64}")) {
            return false;
        }
        BidPrep p = preps.selectPrep(bid);
        return p != null && WatchGate.isGoal(p);
    }

    public String ownerOf(String bid) {
        String s = null, d = null;
        for (TaskSummary t : tasks.selectSummaries(bid)) {
            if (SALES_TEAM.equals(t.getTeam())) {
                s = t.getStatus();
            } else if (Teams.DESIGNER_TEAM.equals(t.getTeam())) {
                d = t.getStatus();
            }
        }
        return owner(s, d, items.countActiveKind(bid, ProposalAccess.KIND_DS), items.countEverKind(bid, ProposalAccess.KIND_DS));
    }

    public String ownerCdOf(String bid) {
        return prepGoal(bid) ? ownerOf(bid) : null;
    }

    public boolean salesConfirmed(String bid) {
        String sid = bid == null ? null : tasks.selectTaskIdByTeam(bid, SALES_TEAM);
        Task t = sid == null ? null : tasks.selectById(sid);
        return t != null && Teams.FINAL_STATUS.equals(t.getStatus());
    }

    /** F1 — 새 흐름 건의 디자인 작업(열기·완료·결재 승인)을 막는 사유. 건 행 잠금 뒤에 부른다. null = 진행 가능. */
    public String designerWorkBlock(String bid) {
        if (salesConfirmed(bid)) {
            return CONFIRMED_CD;
        }
        return OWNER_DESIGNER.equals(ownerOf(bid)) ? null : NOT_ASSIGNED_CD;
    }

    /**
     * security N1 — 새 흐름 건의 디자인 작업은 그 건의 활성 디자이너 배정자 본인만(작업함·기관 상세의 '배정된 건만' 규칙). 아니면 NOT_ASSIGNED_CD, 통과면 null.
     * 옛 흐름·관심 건은 호출하지 않는다(호출부가 prepGoal 로 거른다).
     */
    public String designerSelfBlock(String bid, String empNo) {
        return empNo != null && ProposalAccess.KIND_DS.equals(items.selectActiveKind(bid, empNo)) ? null : NOT_ASSIGNED_CD;
    }

    /** B ⓐ — 디자이너를 더할 수 없는 사유(영업 최종본 결재 중). lock=true 는 건 행을 잡은 뒤에만(건 → 영업 작업). */
    public String designerAddBlock(String bid, boolean lock) {
        String sid = tasks.selectTaskIdByTeam(bid, SALES_TEAM);
        String s = null;
        if (sid != null) {
            if (lock) {
                s = locks.lockTask(sid);
            } else {
                Task t = tasks.selectById(sid);
                s = t == null ? null : t.getStatus();
            }
        }
        String did = tasks.selectTaskIdByTeam(bid, Teams.DESIGNER_TEAM);
        Task d = did == null ? null : tasks.selectById(did);
        String own = owner(s, d == null ? null : d.getStatus(),
                items.countActiveKind(bid, ProposalAccess.KIND_DS), items.countEverKind(bid, ProposalAccess.KIND_DS));
        if (Teams.FINAL_STATUS.equals(s) || !OWNER_SALES.equals(own)) {
            return null;
        }
        return Teams.SUBMITTED_STATUS.equals(s) || Teams.APPROVED_STATUS.equals(s) ? BLOCK_IN_REVIEW : null;
    }

    public static ApiException refused(String code) {
        String msg;
        if (BLOCK_IN_REVIEW.equals(code)) {
            msg = "담당 영업의 제안서 최종본이 결재 중입니다. 결재가 끝나거나 [승인 취소]·반려로 돌아온 뒤에 디자이너를 배정할 수 있습니다.";
        } else if (NOT_ASSIGNED_CD.equals(code)) {
            msg = "이 건에는 디자이너 배정이 없어 디자인 작업을 진행할 수 없습니다. 제안서 담당자 배정을 확인해 주세요.";
        } else {
            msg = "담당 영업의 제안서 확정본이 이미 최종 결재를 마친 건이라 디자인 작업을 진행할 수 없습니다.";
        }
        return DesignReviewService.coded(409, code, msg);
    }
}
