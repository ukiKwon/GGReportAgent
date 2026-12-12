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
    /**
     * 호출 전 반드시 PrepMapper.selectStateForUpdate(건 행 FOR UPDATE)를 그 트랜잭션의 첫 문장으로 부를 것(security S3).
     * 부장 '내 부서' 병합(saveMyAttend)이 최신 개정을 기준으로 안전한 것은 이 쓰기 경로가 모두 같은 잠금을 먼저 잡기 때문이다. 지금 호출처는 save·saveMyAttend 둘뿐.
     */
    int insertSched(EventSched s);
    List<EventRemind> selectRemindsSince(@Param("fromDate") String fromDate);
    int countRemind(@Param("bidCaseId") String bidCaseId, @Param("eventCd") String eventCd,
                    @Param("eventDate") String eventDate, @Param("stageCd") String stageCd);
    int insertRemind(EventRemind r);
}
