package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.MenuOrderHead;
import com.kbstar.kgi.ggreport.web.domain.MenuOrderItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** {@code MENU_ORDER}·{@code MENU_ORDER_HEAD}(074). 양쪽 방언 같은 문장(ANSI). 쓰기는 {@link #lockRev} 가 먼저다(같은 트랜잭션). */
@Mapper
public interface MenuOrderMapper {

    /** 전 묶음의 저장된 순서(묶음·순번 순). */
    List<MenuOrderItem> selectAllItems();

    /** 전 묶음의 판 번호. */
    List<MenuOrderHead> selectAllHeads();

    /** 한 묶음의 저장된 항목 id(순번 순). */
    List<String> selectItemIds(@Param("groupId") String groupId);

    /** 머리 행을 잠그고 REV 를 읽는다. 행이 없으면 null(저장한 적 없음 = 0). */
    Integer lockRev(@Param("groupId") String groupId);

    int deleteItems(@Param("groupId") String groupId);

    int insertItem(@Param("groupId") String groupId, @Param("itemId") String itemId, @Param("sortNo") int sortNo);

    /** 첫 저장 — PK 중복(동시 첫 저장)은 호출부가 409 로 바꾼다. */
    int insertHead(@Param("groupId") String groupId, @Param("rev") int rev,
                   @Param("updatedAt") String updatedAt, @Param("updatedBy") String updatedBy);

    int bumpHead(@Param("groupId") String groupId, @Param("updatedAt") String updatedAt, @Param("updatedBy") String updatedBy);
}
