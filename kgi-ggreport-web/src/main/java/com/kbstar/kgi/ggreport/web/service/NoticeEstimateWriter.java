package com.kbstar.kgi.ggreport.web.service;
import com.kbstar.kgi.ggreport.web.domain.NoticeEstimate;
import com.kbstar.kgi.ggreport.web.mapper.NoticeEstimateMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service public class NoticeEstimateWriter {
 private final NoticeEstimateMapper mapper;
 public NoticeEstimateWriter(NoticeEstimateMapper mapper){this.mapper=mapper;}
 @Transactional(propagation=Propagation.REQUIRES_NEW) public void insert(NoticeEstimate e){mapper.insertEstimate(e);}
}
