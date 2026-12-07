package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.EventRemind;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** BID_EVENT_SCHED·BID_EVENT_REMIND(094) — INSERT·조회만(추가 전용, UPDATE·DELETE 문장 없음). */
@Mapper
public interface EventScheduleMapper {
    List<EventSched> selectCurrentAll();
    EventSched selectCurrentOne(@Param("bidCaseId") String bidCaseId, @Param("eventCd") String eventCd);
    /** 상세 이력(화면 미노출 — 운영 조회·시험용). */
    List<EventSched> selectHistory(@Param("bidCaseId") String bidCaseId);
    int insertSched(EventSched s);
    List<EventRemind> selectRemindsSince(@Param("fromDate") String fromDate);
    int countRemind(@Param("bidCaseId") String bidCaseId, @Param("eventCd") String eventCd,
                    @Param("eventDate") String eventDate, @Param("stageCd") String stageCd);
    int insertRemind(EventRemind r);
}
