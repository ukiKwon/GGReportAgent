package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtMemo;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtRow;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtSet;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** BID_PREP_CMT_SET·ROW·MEMO(091) — INSERT·조회만(추가 전용, UPDATE·DELETE 문장 없음). 사번은 읽지 않는다(메모 작성자 비교는 SQL WHERE 에서만). */
@Mapper
public interface PrepCmtMapper {
    /** 세트마다 현재 개정(지운 세트 포함 — 호출자가 거른다). SET_NO 순. */
    List<PrepCmtSet> selectCurrentSets(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    PrepCmtSet selectCurrentSet(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd, @Param("setNo") int setNo);
    /** 지우지 않은 세트의 현재 개정 행. SET_NO·ROW_NO 순. */
    List<PrepCmtRow> selectCurrentRows(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    List<PrepCmtRow> selectRowsOf(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd,
                                  @Param("setNo") int setNo, @Param("revNo") int revNo);
    /** 메모 전부 — SET_NO 순, 그 안에서 최신 먼저. */
    List<PrepCmtMemo> selectMemos(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd);
    Integer selectMaxMemoNo(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd, @Param("setNo") int setNo);
    /**
     * 새 메모 확인(사용자 12-06) — 그 세트에서 seen 보다 번호가 크고 요청자(empNo)가 쓰지 않은 메모, 최신 먼저.
     * 사번은 WHERE 비교에만 쓰고 읽지 않는다(돌려주는 열: SET_NO·MEMO_NO·MEMO_TEXT·ACTOR_NAME·SAVED_AT).
     */
    List<PrepCmtMemo> selectUnseenMemos(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd, @Param("setNo") int setNo,
                                        @Param("seen") int seen, @Param("empNo") String empNo);
    /** 요청자(empNo)가 쓴 메모의 SET_NO·MEMO_NO 만 — 상세 memo.mine 표시용. 사번은 WHERE 비교에만 쓴다. */
    List<PrepCmtMemo> selectMyMemoKeys(@Param("bidCaseId") String bidCaseId, @Param("stepCd") String stepCd, @Param("empNo") String empNo);
    /**
     * 금리 승인 현황 표 일괄(12-06) — 건마다 CNT = 세트 수(현재 개정, 지운 세트 포함 → '한 번이라도 만들었는가'),
     * SUB_CNT = 지우지 않은 세트 중 A·B 가 모두 적힌 행이 있는 세트 수(→ PrepCmtSheet.ready 의 RATE 규칙과 같다). RATE 종류 단계에만 쓴다.
     */
    List<PrepCaseAgg> selectRateSheetFlags(@Param("stepCd") String stepCd);
    int insertSet(PrepCmtSet s);
    int insertRow(PrepCmtRow r);
    int insertMemo(PrepCmtMemo m);
}
