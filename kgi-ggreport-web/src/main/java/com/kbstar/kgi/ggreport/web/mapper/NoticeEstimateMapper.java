package com.kbstar.kgi.ggreport.web.mapper;
import com.kbstar.kgi.ggreport.web.domain.*;
import org.apache.ibatis.annotations.Mapper;
import java.util.List;
@Mapper public interface NoticeEstimateMapper {
 List<NoticeObservation> selectObservations();
 List<NoticeEstimate> selectEstimates();
 int insertObservation(NoticeObservation row);
 int insertEstimate(NoticeEstimate row);
}
