package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.ProposalReq;
import com.kbstar.kgi.ggreport.web.domain.ProposalTeamLogRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 제안팀 구성·배정(12-08) — 전산/디자이너 배정 이력 읽기·진행 중 변경 요청·TASKS 담당 조건부 갱신. */
@Mapper
public interface ProposalTeamMapper {
    /** BID_IT_ASSIGN_LOG 중 배정·해제 줄만(IT_/DS_ ASSIGN·RELEASE), 오래된 순. */
    List<ProposalTeamLogRow> selectMemberLog(@Param("bidCaseId") String bidCaseId);

    /** 그 건·그 종류(TEAM_IT/TEAM_DS)의 진행 중 변경 요청(열린 키 때문에 많아야 1건). */
    ProposalReq selectPendingTeamReq(@Param("bidCaseId") String bidCaseId, @Param("kindCd") String kindCd);

    /** 담당 글자가 from 일 때만 to 로(NULL = 비움). 0 = 그 사이 바뀜. */
    int updateTaskAssigneeIf(@Param("taskId") String taskId, @Param("fromAssignee") String fromAssignee,
                             @Param("toAssignee") String toAssignee);
}
