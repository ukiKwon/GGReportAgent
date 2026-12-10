package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.dto.TaskBoardFacts;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 작업함 목록 표(GET /tasks/board) — 읽기만. bids 는 호출부가 500개 이하로 나눠 넘긴다(Oracle IN 1000 상한). 빈 목록이면 부르지 않는다. */
@Mapper
public interface TaskBoardMapper {
    List<TaskBoardFacts.Row> selectRows(@Param("team") String team, @Param("myKeys") List<String> myKeys,
                                        @Param("empNo") String empNo, @Param("salesMember") boolean salesMember,
                                        @Param("kindCd") String kindCd);
    /** 읽기 전용 작업함 — 세 파트 작업 전부(목표 건·중단 아님). IS_MINE 은 0 고정. */
    List<TaskBoardFacts.Row> selectViewRows(@Param("teams") List<String> teams);
    List<TaskBoardFacts.DeptTask> selectDeptTasks(@Param("bids") List<String> bids, @Param("teams") List<String> teams);
    List<TaskBoardFacts.Member> selectMembers(@Param("bids") List<String> bids);
    List<TaskBoardFacts.Round> selectLatestRounds(@Param("bids") List<String> bids);
    List<TaskBoardFacts.Recip> selectOpenRoundLeads(@Param("bids") List<String> bids);
    List<TaskBoardFacts.FinalFact> selectFinalSubmit(@Param("bids") List<String> bids, @Param("events") List<String> events);
}
