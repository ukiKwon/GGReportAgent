package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.BidPrepDocItem;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocLink;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * BID_PREP_DOC_ITEM (069) · BID_PREP_DOC_LINK (070) — 11단계 제출서류(NEXT 133). 행을 지우지 않는다 — 삭제·짝 풀기는 VALID_YN=0.
 * 쓰기 경로는 모두 BID_PREP 행 잠금(PrepMapper.selectStateForUpdate)을 먼저 잡고, 그 뒤 읽기는 {@code …ForUpdate}(최신 커밋 값을 읽는 잠금 읽기)나
 * flushCache 읽기만 쓴다(MySQL 반복 읽기 스냅샷이 옛 값을 보여 주지 않게, security 11-29 C8).
 */
@Mapper
public interface PrepDocMapper {

    /** 그 건의 살아 있는 항목 — 위치(SORT_NO, ITEM_ID) 순. 읽기용. */
    List<BidPrepDocItem> selectItems(@Param("bidCaseId") String bidCaseId);

    /** selectItems 의 잠금 읽기 판 — 쓰기 경로에서 건 잠금 뒤에 쓴다. */
    List<BidPrepDocItem> selectItemsForUpdate(@Param("bidCaseId") String bidCaseId);

    /** 항목 한 행(삭제된 것 포함) — 다른 건 항목이면 null. 잠금 전 404 판정과 '삭제된 항목' 구분용(일반 읽기). */
    BidPrepDocItem selectItem(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId);

    /** 살아 있는 항목 한 행을 FOR UPDATE 로 — 없거나 삭제됐으면 null(서류별 올리기가 돌아온 뒤 ITEM_GONE 판정). */
    BidPrepDocItem selectItemForUpdate(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId);

    /** 항목 추가 — 생성된 번호가 {@code i.itemId} 로 채워진다. */
    int insertItem(BidPrepDocItem i);

    /** 항목 수정(이름·구분·부수·비고·위치) — REV_NO=baseRev 이고 살아 있을 때만, REV_NO+1. 0행이면 낡은 판(409 STALE). */
    int updateItem(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId, @Param("baseRev") int baseRev,
                   @Param("name") String name, @Param("kindCd") String kindCd, @Param("copies") Integer copies,
                   @Param("memo") String memo, @Param("sortNo") int sortNo,
                   @Param("emp") String emp, @Param("verified") int verified, @Param("now") String now);

    /** 위치만 바꾼다(다른 항목의 REV_NO 는 올리지 않는다). */
    int updateSort(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId, @Param("sortNo") int sortNo);

    /** 항목 삭제(VALID_YN 1→0, REV_NO+1) — REV_NO=baseRev 이고 살아 있을 때만. 0행이면 낡은 판. */
    int deleteItem(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId, @Param("baseRev") int baseRev,
                   @Param("emp") String emp, @Param("now") String now);

    /** 그 건의 살아 있는 짝 — LINK_ID 순. 읽기용. */
    List<BidPrepDocLink> selectLinks(@Param("bidCaseId") String bidCaseId);

    /** selectLinks 의 잠금 읽기 판 — 쓰기 경로에서 건 잠금 뒤에 쓴다. */
    List<BidPrepDocLink> selectLinksForUpdate(@Param("bidCaseId") String bidCaseId);

    /** 짝 추가 — 생성된 번호가 {@code l.linkId} 로 채워진다. */
    int insertLink(BidPrepDocLink l);

    /** 짝 풀기(VALID_YN 1→0). 이미 풀렸으면 0행. */
    int unlink(@Param("bidCaseId") String bidCaseId, @Param("linkId") Long linkId,
               @Param("emp") String emp, @Param("now") String now);

    /** 그 첨부가 지우는 항목(exceptItemId) 말고 다른 '살아 있는 항목'에 살아 있는 짝으로 붙어 있는 수 — 서류 삭제 때 함께 삭제 판정(C1). */
    int countOtherValidLinks(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId, @Param("exceptItemId") Long exceptItemId);

    /** 현황 표용 — 건마다 살아 있는 항목 수·필수 수·필수 중 준비된 수(전체 건 한 번에). 항목이 없는 건은 행이 없다. */
    List<PrepDocCount> selectDocCounts();

    /** selectDocCounts 의 건 하나 판(같은 SQL + 건 조건). 항목이 없으면 null. */
    PrepDocCount selectDocCount(@Param("bidCaseId") String bidCaseId);
}
