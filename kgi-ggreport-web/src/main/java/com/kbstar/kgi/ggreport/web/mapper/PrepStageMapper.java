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
    /** 전 건의 현재 개정(여러 건 읽기용 — 호출자가 건 번호로 거른다). */
    List<PrepStage> selectCurrentAll();
    /** 잠금 읽기 — 이사회 자료 경로는 잠금 앞의 일반 SELECT 때문에 최신 커밋 값을 FOR UPDATE 로 읽는다(selectCurrentOneLocked 와 같은 이유). */
    PrepStage selectCurrentOneLocked(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    List<PrepStage> selectHistory(@Param("bidCaseId") String bidCaseId);
    int insertStage(PrepStage s);
    /** NEXT 145 — 이 건 이사회 자료의 결과 등록·확정 로그(BOARD_MATERIAL_LOG EVENT_CD RESULT·CONFIRM) 중 가장 늦은 시각(없으면 null). RATE_PRE '대상 아님' 추정이 이사회가 닫힌 시각을 증명하는 데 쓴다. */
    String selectBoardClosedAt(@Param("bidCaseId") String bidCaseId);
}
