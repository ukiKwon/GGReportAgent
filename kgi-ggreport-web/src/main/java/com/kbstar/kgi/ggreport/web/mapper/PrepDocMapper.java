package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.BankContractCode;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocImport;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocItem;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocSrc;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * BID_PREP_DOC_ITEM (069·075·076) — 11단계 제출서류 체크리스트(NEXT 133, 사용자 11-29). BID_PREP_DOC_LINK(070)는 더 읽지 않는다(행은 남긴다). 행을 지우지 않는다 — 삭제는 VALID_YN=0.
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

    /** 항목 수정(이름·구분·해당 없음 사유·부수·비고·위치) — REV_NO=baseRev 이고 살아 있을 때만, REV_NO+1. naReasonCd 는 서비스가 계산한 최종값(NA 가 아니면 null). 0행이면 낡은 판(409 STALE). */
    int updateItem(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId, @Param("baseRev") int baseRev,
                   @Param("name") String name, @Param("kindCd") String kindCd, @Param("naReasonCd") String naReasonCd,
                   @Param("copies") Integer copies, @Param("copiesText") String copiesText, @Param("memo") String memo,
                   @Param("sortNo") int sortNo, @Param("uncheck") boolean uncheck,
                   @Param("emp") String emp, @Param("verified") int verified, @Param("now") String now);

    /** 위치만 바꾼다(다른 항목의 REV_NO 는 올리지 않는다). */
    int updateSort(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId, @Param("sortNo") int sortNo);

    /** 미사용으로(unused=1)·준비 서류로 올리기(0) — REV_NO=baseRev 이고 살아 있을 때만, REV_NO+1. 위치·묶음·체크값은 그대로. 0행이면 낡은 판(409 STALE). */
    int updateUnused(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId, @Param("baseRev") int baseRev,
                     @Param("unused") int unused, @Param("emp") String emp, @Param("verified") int verified, @Param("now") String now);

    /** 준비됨 체크·해제 — REV_NO=baseRev 이고 살아 있을 때만, REV_NO+1. CHECKED_BY/AT/VERIFIED 는 바꾼 사람. 0행이면 낡은 판(409 STALE). */
    int updateCheck(@Param("bidCaseId") String bidCaseId, @Param("itemId") Long itemId, @Param("baseRev") int baseRev,
                    @Param("checked") int checked, @Param("emp") String emp, @Param("verified") int verified, @Param("now") String now);

    /** 현황 표용 — 건마다 살아 있는 항목 수·필수 수·필수 중 체크된 수(서비스 isReady 와 같은 식, 전체 건 한 번에). 항목이 없는 건은 행이 없다. */
    List<PrepDocCount> selectDocCounts();

    /** selectDocCounts 의 건 하나 판(같은 SQL + 건 조건). 항목이 없으면 null. */
    PrepDocCount selectDocCount(@Param("bidCaseId") String bidCaseId);

    /** 고를 수 있는 코드(ENABLED=1) — SORT_NO, CODE 순. 해당 없음 사유 고르기 목록(na_reasons). */
    List<BankContractCode> selectCodes(@Param("group") String group);

    /** 그룹의 모든 코드(꺼진 것 포함) — 저장된 사유의 표시명(na_reason_name)용. */
    List<BankContractCode> selectCodeNames(@Param("group") String group);

    /** ENABLED=1 인 코드면 1 — 새로 고르는 사유 검사. */
    int countEnabledCode(@Param("group") String group, @Param("code") String code);

    // ── 공고에서 가져오기(083, NEXT 133 2차) — BID_PREP_DOC_IMPORT·BID_PREP_DOC_SRC 는 INSERT·SELECT 만(고치거나 지우지 않는다) ──

    /** 살아 있는 항목 수(일반 읽기, 잠금 없음) — AUTO 가져오기가 필요한지 보는 용도. */
    int countLiveItems(@Param("bidCaseId") String bidCaseId);

    /** 성공(OK)한 가져오기 수. */
    int countOkRuns(@Param("bidCaseId") String bidCaseId);

    /** 그 건의 가장 최근 가져오기 — 없으면 null. */
    BidPrepDocImport selectLastRun(@Param("bidCaseId") String bidCaseId);

    /** 그 건의 가져오기 전체를 RUN_ID 내림차순으로 FOR UPDATE(건 잠금 뒤 base_run_id 대조용 최신 읽기). */
    List<BidPrepDocImport> selectRunsForUpdate(@Param("bidCaseId") String bidCaseId);

    /** 가져오기 기록 — 생성된 번호가 {@code r.runId} 로 채워진다. */
    int insertRun(BidPrepDocImport r);

    /** 원문 줄('L')·안내('N') 한 행. text 는 개인정보 검사를 통과한 글 또는 NULL. */
    int insertSrc(@Param("runId") long runId, @Param("seq") int seq, @Param("kind") String kind, @Param("line") Integer line,
                  @Param("page") Integer page, @Param("role") String role, @Param("text") String text, @Param("itemId") Long itemId);

    /** 가장 최근 성공(OK) 가져오기의 안내('N', 개인정보로 보인 것은 뺀다) — SEQ_NO 순. */
    List<BidPrepDocSrc> selectLatestOkNotes(@Param("bidCaseId") String bidCaseId);

    /**
     * 그 건·그 회의 원문 줄('L') — SEQ_NO 순. 그 회에 L 줄이 없으면(같은 첨부를 다시 가져와 추가 0 이라 L 을 다시 쓰지 않은 회)
     * 같은 첨부를 읽은 앞선 회 중 L 줄이 있는 가장 최근 회의 것. 다른 건의 회는 보이지 않는다.
     */
    List<BidPrepDocSrc> selectSrcLines(@Param("bidCaseId") String bidCaseId, @Param("runId") long runId);
}
