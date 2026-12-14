package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.TodayPin;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** USER_TODAY_PIN(111) — 모든 문장이 EMP_NO = 호출자 사번으로만 읽고 쓴다(남의 별을 읽는 문장 없음). */
@Mapper
public interface TodayPinMapper {

    /** 내 별 — PINNED_AT, BID_CASE_ID 오름차순(먼저 단 것이 위). */
    List<TodayPin> selectByEmp(@Param("empNo") String empNo);

    int insertPin(@Param("empNo") String empNo, @Param("bid") String bid, @Param("slot") int slot, @Param("at") String at);

    int deletePin(@Param("empNo") String empNo, @Param("bid") String bid);

    /** 정리용 — 목록이 비어 있으면 부르지 않는다. */
    int deletePins(@Param("empNo") String empNo, @Param("bids") List<String> bids);
}
