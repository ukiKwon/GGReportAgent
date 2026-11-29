package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.NoticeDueRow;
import com.kbstar.kgi.ggreport.web.domain.NoticeDueTag;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/** 예상 공고일 알림(NEXT 120 ⑥) 읽기 전용 조회 — 쓰기는 없다. */
@Mapper
public interface NoticeDueMapper {
    List<NoticeDueRow> selectCandidates();
    List<NoticeDueTag> selectGoalTags();
}
