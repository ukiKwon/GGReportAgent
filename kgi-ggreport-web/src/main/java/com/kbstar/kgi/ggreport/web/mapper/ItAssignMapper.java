package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * IT 건 배정 {@code BID_IT_ASSIGNMENT} · {@code BID_IT_ASSIGN_LOG}(082) + 제안서 작성 읽기 전용 화면용 조회(조직 개편 U4).
 * 배정 행은 해제해도 지우지 않는다(ACTIVE_YN=0). 로그 표는 INSERT·조회만(추가 전용 — UPDATE·DELETE 문장은 일부러 없다).
 */
@Mapper
public interface ItAssignMapper {

    /** 건 머리(기관명·입찰 대상·공고명·상태 이름) — 관심(비GOAL) 건도 돌려주므로 호출자가 originCd 를 본다. 없으면 null. */
    BidPrep selectCaseHead(@Param("bidCaseId") String bidCaseId);

    /** 지금 활성인 <b>IT 종류(KIND_CD=IT)</b> 배정 사번(배정 시각순). 디자이너(DS)는 싣지 않는다 — 옛 IT 화면·열람 판정용. */
    List<String> selectActiveEmps(@Param("bidCaseId") String bidCaseId);

    /** 지금 활성인 배정 사번 전부(IT·DS, 배정 시각순) — 092 제안서 담당자 판정·상한. */
    List<String> selectActiveEmpsAll(@Param("bidCaseId") String bidCaseId);

    /** 그 건·그 사람의 활성 배정 종류(IT/DS, 없으면 null). */
    String selectActiveKind(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo);

    /** 그 건·그 사람의 활성 배정을 올린 사람(ASSIGNED_BY, 없으면 null) — 열람 요청 결재자(영업팀장) 해석 보조. */
    String selectAssignedBy(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo);

    /** 그 사람이 지금 활성으로 배정된 IT 종류 건 번호. */
    List<String> selectActiveCasesOf(@Param("empNo") String empNo);

    /** 그 사람이 지금 활성으로 배정된 건 번호(IT·DS 모두) — 자동 해제용. */
    List<String> selectActiveCasesOfAny(@Param("empNo") String empNo);

    /** 활성 IT 배정이 하나라도 있는 목표(GOAL) 건 번호(번호순) — /me/it-cases 의 후보. */
    List<String> selectActiveGoalCaseIds();

    /** 그 건·그 사람의 활성 IT 배정 시각(없으면 null). */
    String selectAssignedAt(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo);

    /** kindCd: IT / DS. reqId: 반영한 결재 요청 번호(LEAD_SELF 직접 반영은 null). */
    int insertAssign(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo, @Param("kindCd") String kindCd,
                     @Param("by") String by, @Param("now") String now, @Param("reqId") Long reqId);

    /** 해제된 행(ACTIVE_YN=0)을 다시 켠다(종류·요청 번호도 새로 쓴다). 이미 활성이거나 행이 없으면 0. */
    int reactivate(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo, @Param("kindCd") String kindCd,
                   @Param("by") String by, @Param("now") String now, @Param("reqId") Long reqId);

    /** 활성 행만 해제한다(WHERE ACTIVE_YN=1). 이미 해제됐으면 0. */
    int release(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo,
                @Param("by") String by, @Param("now") String now);

    int insertLog(@Param("bidCaseId") String bidCaseId, @Param("actionCd") String actionCd,
                  @Param("targetEmpNo") String targetEmpNo, @Param("actorEmpNo") String actorEmpNo,
                  @Param("verified") int verified, @Param("screenId") String screenId,
                  @Param("buttonId") String buttonId, @Param("uiValid") int uiValid,
                  @Param("causeCd") String causeCd, @Param("reqId") Long reqId, @Param("now") String now);

    /** 그 건의 칸별 현재(최신 개정) 체크 값. 목표일(BID_PREP_PLAN)은 읽지 않는다. */
    List<PrepBoardCheck> selectChecks(@Param("bidCaseId") String bidCaseId);

    /** 그 건·그 사람의 활성 배정 시각(IT·DS 모두, 없으면 null) — /me/proposal-cases. */
    String selectAssignedAtAny(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo);

    /**
     * 092 제안서 작업 공간 전용 — 주어진 칸(허용 목록)만의 현재 체크 값. 행위자·사번·이름 열은 읽지 않는다(BID_CASE_ID, COL_CD, REV_NO, MARK_CD, MARK_DATE 만).
     * cols 는 비어 있으면 안 된다(호출자가 거른다).
     */
    List<PrepBoardCheck> selectChecksOfCols(@Param("bidCaseId") String bidCaseId, @Param("cols") List<String> cols);

    /** 092 제안서 작업 공간 전용 — 주어진 단계(허용 목록)만의 현재 계획일(STEP_CD, KIND_CD, PLAN_DATE, DATE_TBD_YN 만). steps 는 비어 있으면 안 된다. */
    List<PrepPlanDate> selectPlansOfSteps(@Param("bidCaseId") String bidCaseId, @Param("steps") List<String> steps);

    /** 디자이너 작업 최종완료 수('제안서' 자동 칸 판정). */
    int countDesignFinal(@Param("bidCaseId") String bidCaseId, @Param("team") String team, @Param("status") String status);

    /** NEXT 196 — 그 건의 활성 배정 중 그 종류(IT/DS) 수. */
    int countActiveKind(@Param("bidCaseId") String bidCaseId, @Param("kind") String kind);

    /** NEXT 196 F1 — 그 종류 배정 이력 수(해제 포함, 해제는 ACTIVE_YN=0 으로 남는다). */
    int countEverKind(@Param("bidCaseId") String bidCaseId, @Param("kind") String kind);

    /** NEXT 200 — 이 사람들 중 누군가가 지금 활성으로 배정된 그 종류(IT/DS)의 목표(GOAL) 건 번호(번호순). empNos 는 비어 있지 않게(500 이하) 부른다. 사람 열은 읽지 않는다. */
    List<String> selectActiveGoalCasesOfEmps(@Param("kindCd") String kindCd, @Param("empNos") List<String> empNos);
}
