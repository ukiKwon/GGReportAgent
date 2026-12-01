package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** BID_PREP_PLAN(077) — INSERT·조회만(추가 전용, UPDATE·DELETE 문장 없음). 이사회 날짜는 BOARD_MATERIAL 읽기만. */
@Mapper
public interface PrepPlanMapper {
    List<PrepPlanDate> selectCurrentAll();
    List<PrepPlanDate> selectCurrentOf(@Param("bidCaseId") String bidCaseId);
    PrepPlanDate selectCurrentOne(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    List<PrepPlanDate> selectHistory(@Param("bidCaseId") String bidCaseId);
    List<PrepPlanDate> selectBoardMeetings();   // 건마다 최신 연도·최신 자료가 맨 앞(서비스가 건별 첫 줄만)
    int insertPlan(PrepPlanDate p);
}
