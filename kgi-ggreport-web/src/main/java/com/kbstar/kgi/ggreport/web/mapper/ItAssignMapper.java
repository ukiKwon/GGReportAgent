package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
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

    /** 지금 활성인 IT 배정 사번(배정 시각순). */
    List<String> selectActiveEmps(@Param("bidCaseId") String bidCaseId);

    /** 그 사람이 지금 활성으로 배정된 건 번호. */
    List<String> selectActiveCasesOf(@Param("empNo") String empNo);

    /** 활성 배정이 하나라도 있는 목표(GOAL) 건 번호(번호순) — /me/it-cases 의 후보. */
    List<String> selectActiveGoalCaseIds();

    /** 그 건·그 사람의 활성 배정 시각(없으면 null). */
    String selectAssignedAt(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo);

    int insertAssign(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo,
                     @Param("by") String by, @Param("now") String now);

    /** 해제된 행(ACTIVE_YN=0)을 다시 켠다. 이미 활성이거나 행이 없으면 0. */
    int reactivate(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo,
                   @Param("by") String by, @Param("now") String now);

    /** 활성 행만 해제한다(WHERE ACTIVE_YN=1). 이미 해제됐으면 0. */
    int release(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo,
                @Param("by") String by, @Param("now") String now);

    int insertLog(@Param("bidCaseId") String bidCaseId, @Param("actionCd") String actionCd,
                  @Param("targetEmpNo") String targetEmpNo, @Param("actorEmpNo") String actorEmpNo,
                  @Param("verified") int verified, @Param("screenId") String screenId,
                  @Param("buttonId") String buttonId, @Param("uiValid") int uiValid,
                  @Param("causeCd") String causeCd, @Param("now") String now);

    /** 그 건의 칸별 현재(최신 개정) 체크 값. 목표일(BID_PREP_PLAN)은 읽지 않는다. */
    List<PrepBoardCheck> selectChecks(@Param("bidCaseId") String bidCaseId);

    /** 디자이너 작업 최종완료 수('제안서' 자동 칸 판정). */
    int countDesignFinal(@Param("bidCaseId") String bidCaseId, @Param("team") String team, @Param("status") String status);
}
