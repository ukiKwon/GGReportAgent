package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.CaseHistoryRef;
import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 184 이력 화면 — 읽기 전용 묶음 조회. 쓰기 문장은 일부러 없다. */
@Mapper
public interface CaseHistoryMapper {
    List<CaseHistoryRef> selectLastCancelLogs();
    CaseHistoryRef selectLastCancelLog(@Param("bidCaseId") String bidCaseId);
    List<CaseHistoryRef> selectSalesAssignments();
    List<CaseHistoryRef> selectProposalTasks(@Param("teams") List<String> teams);
    int countProposalTasks(@Param("bidCaseId") String bidCaseId, @Param("teams") List<String> teams);
    List<String> selectEverProposalCases(@Param("empNo") String empNo, @Param("kindCd") String kindCd);
    int countEverProposal(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo, @Param("kindCd") String kindCd);
    List<OrgUnit> selectAllUnits();
}
