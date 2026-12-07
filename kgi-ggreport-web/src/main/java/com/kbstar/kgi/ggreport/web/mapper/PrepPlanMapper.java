package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** BID_PREP_PLAN(077) — INSERT·조회만(추가 전용, UPDATE·DELETE 문장 없음). 이사회 날짜는 BOARD_MATERIAL 읽기만. */
@Mapper
public interface PrepPlanMapper {
    List<PrepPlanDate> selectCurrentAll();
    /** 12-08 148 S2 — 현황 표용: 목표 여부와 상관없이 지정 단계의 현재 값 전부(내부 마감·행사 날짜). */
    List<PrepPlanDate> selectCurrentBySteps(@Param("steps") List<String> steps);
    List<PrepPlanDate> selectCurrentOf(@Param("bidCaseId") String bidCaseId);
    PrepPlanDate selectCurrentOne(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    List<PrepPlanDate> selectHistory(@Param("bidCaseId") String bidCaseId);
    List<PrepPlanDate> selectBoardMeetings();   // 건마다 최신 연도·최신 자료가 맨 앞(서비스가 건별 첫 줄만)
    /** 한 건의 이사회 자료(최신 연도·최신 id 가 맨 앞) — 현재 자료 판정용. 이사회 날짜 사본(MEETING_DATE)을 읽는다. */
    List<com.kbstar.kgi.ggreport.web.domain.BoardMaterial> selectMaterialsOf(@Param("bidCaseId") String bidCaseId, @Param("lock") boolean lock);
    PrepPlanDate selectCurrentOneLocked(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    int insertPlan(PrepPlanDate p);
}
