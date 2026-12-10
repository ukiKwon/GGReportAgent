package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PrepConsult;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PrepConsultMapper {
    PrepConsult selectCurrent(@Param("bidCaseId") String bidCaseId);
    int insertConsult(PrepConsult row);
}
