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
    /** empNos 는 비어 있지 않게 부른다(ProposalAccess.historyTeam — 빈 집합이면 호출하지 않는다). */
    List<String> selectEverProposalCasesOf(@Param("empNos") List<String> empNos, @Param("kindCd") String kindCd);
    int countEverProposalOf(@Param("bidCaseId") String bidCaseId, @Param("empNos") List<String> empNos, @Param("kindCd") String kindCd);
    List<OrgUnit> selectAllUnits();
}
