package com.kbstar.kgi.ggreport.web.mapper;
import org.apache.ibatis.annotations.*;
@Mapper
public interface NoticeDigestMapper {
    int insertClaim(@Param("scope") String scope, @Param("week") String week, @Param("now") String now,
                    @Param("recipients") int recipients, @Param("items") int items);
}
