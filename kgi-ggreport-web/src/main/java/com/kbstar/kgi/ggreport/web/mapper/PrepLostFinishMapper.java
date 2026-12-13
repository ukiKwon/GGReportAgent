package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PrepLostFinish;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 108 — INSERT·조회만(추가 전용, UPDATE·DELETE 문장은 일부러 없다). 유효 = 결과발표 현재 개정이 LOST 이고 그 개정에 마무리 줄이 있음. */
@Mapper
public interface PrepLostFinishMapper {
    PrepLostFinish selectValidOne(@Param("bidCaseId") String bidCaseId);
    List<String> selectValidCaseIds();
    int countForRev(@Param("bidCaseId") String bidCaseId, @Param("revNo") int revNo);
    int insertFinish(PrepLostFinish f);
}
