package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PrepStage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** BID_PREP_STAGE(079) — INSERT·조회만(추가 전용, UPDATE·DELETE 문장 없음). */
@Mapper
public interface PrepStageMapper {
    List<PrepStage> selectCurrentOf(@Param("bidCaseId") String bidCaseId);
    PrepStage selectCurrentOne(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    List<PrepStage> selectHistory(@Param("bidCaseId") String bidCaseId);
    int insertStage(PrepStage s);
}
