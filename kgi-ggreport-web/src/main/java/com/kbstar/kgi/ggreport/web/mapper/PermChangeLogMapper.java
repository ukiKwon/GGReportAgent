package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PermChange;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** {@code PERM_CHANGE_LOG}. 추가 전용. */
@Mapper
public interface PermChangeLogMapper {

    int insert(PermChange change);

    /** {@code targetEmpNo} 가 null 이면 전체. 최신순 상위 {@code limit} 건(상한은 서비스가 건다). */
    List<PermChange> recent(@Param("targetEmpNo") String targetEmpNo, @Param("limit") int limit);

    /** 대상 사번들에 대해 since(포함, UTC iso) 이후 items 변경 줄 수 — 같은 팀 즉시형 판정용(NEXT 232 j). targets·items 는 비지 않게 호출한다. */
    int countSince(@Param("targets") java.util.Collection<String> targets,
                   @Param("items") java.util.Collection<String> items, @Param("since") String since);
}
