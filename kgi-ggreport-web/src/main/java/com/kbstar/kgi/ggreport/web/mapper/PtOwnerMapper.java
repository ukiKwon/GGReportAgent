package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

/** PT 담당자(122). 행은 지우지 않는다(ACTIVE_YN=0). 로그는 INSERT·조회만. 이 표는 권한 판정에 쓰지 않는다(표시 전용). */
@Mapper
public interface PtOwnerMapper {
    List<PrepBoardRef> selectActiveOf(@Param("bidCaseId") String bidCaseId);
    List<PrepBoardRef> selectActiveAll();
    int reactivate(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo, @Param("by") String by, @Param("now") String now);
    int insertOwner(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo, @Param("by") String by, @Param("now") String now);
    int deactivate(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo, @Param("by") String by, @Param("now") String now);
    int insertLog(@Param("bidCaseId") String bidCaseId, @Param("actionCd") String actionCd, @Param("targetEmpNo") String targetEmpNo,
                  @Param("actorEmpNo") String actorEmpNo, @Param("verified") int verified, @Param("screenId") String screenId,
                  @Param("buttonId") String buttonId, @Param("uiValid") int uiValid, @Param("now") String now);
}
