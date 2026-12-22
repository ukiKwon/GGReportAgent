package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.ArchiveAct;
import com.kbstar.kgi.ggreport.web.domain.ArchiveCite;
import com.kbstar.kgi.ggreport.web.domain.ArchiveContractRow;
import com.kbstar.kgi.ggreport.web.domain.ArchiveMemoRow;
import com.kbstar.kgi.ggreport.web.domain.ArchivePlanRow;
import com.kbstar.kgi.ggreport.web.domain.ArchiveQuery;
import com.kbstar.kgi.ggreport.web.domain.BoardMinutes;
import com.kbstar.kgi.ggreport.web.domain.InstNameRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.RowBounds;

import java.util.List;

/**
 * 기관 아카이브 검색(121) — 읽기 대상(담당자 메모·회의록 머리)과 ARCHIVE_QUERY · _CITE · ACT. 양쪽 방언에서 같은 문장이다(databaseId 분기 없음).
 * 메모는 지운 승인안·옛 개정의 세트에 붙은 것을 읽지 않는다(security H-1 — PrepCmtSheet.view 와 같은 범위). 사번은 조인·비교에만 쓰고 읽지 않는다.
 * ARCHIVE_ACT·_CITE 는 지우는 문장이 없다(추가 전용). 페이징은 RowBounds.
 */
@Mapper
public interface ArchiveMapper {

    /** 최근 메모부터. 거르기는 기관·저장 시각 구간(UTC ISO 문자열 비교, toAt 은 미포함). 건 열람 권한은 서비스가 건마다 판정한다. */
    List<ArchiveMemoRow> selectMemos(@Param("instId") String instId, @Param("fromAt") String fromAt, @Param("toAt") String toAt,
                                     RowBounds rows);

    /** 한 승인안(세트)의 메모 전부 — 메모 번호 오름차순. 지운 세트면 빈 목록. */
    List<ArchiveMemoRow> selectSetMemos(@Param("bid") String bid, @Param("step") String step, @Param("setNo") int setNo,
                                        RowBounds rows);

    /**
     * 회의록 머리 후보 — BoardMinutesService.list 와 같은 사전 거름(부장급이 아니면 등록자·개인 공개·자기 팀 건만, security L-1).
     * 행마다 BoardMinutesAccess.decide 가 다시 거른다. 삭제된 건 제외.
     */
    List<BoardMinutes> selectMinutesHeads(@Param("empNo") String empNo, @Param("viewAll") boolean viewAll,
                                          @Param("teamEmps") List<String> teamEmps,
                                          @Param("uploaderSince") String uploaderSince, @Param("today") String today,
                                          @Param("instId") String instId,
                                          @Param("fromDate") String fromDate, @Param("toDate") String toDate,
                                          RowBounds rows);

    /** 질문 속 기관 이름을 찾는 사전 재료(DocCheckMapper.selectInstitutionRows 와 같은 문장). */
    List<InstNameRow> selectInstitutionNames();

    /** 은행 코드 표(COMMON_CODE BANK)의 이름 — AI 답의 은행 이름 대조 사전(security F-1). 이름만, 사용자 정보 없음. */
    List<String> selectBankNames();

    /**
     * 금고 약정 — 살아 있는 줄(ACTION_CD='SAVE' 이면서 최신 개정, BankContractMapper.selectLatestValid 와 같은 판정). 편집자 사번은 읽지 않는다.
     * 열람 권한(map 메뉴)은 서비스가 판정한다.
     */
    List<ArchiveContractRow> selectContracts(@Param("instId") String instId, @Param("contractNo") Integer contractNo, RowBounds rows);

    /** 사업계획 항목 — 기관별 최신 반입분만(InstitutionPlanMapper.selectLatestDocs 와 같은 판정). 열람 권한(map 메뉴)은 서비스가 판정한다. */
    List<ArchivePlanRow> selectPlanItems(@Param("instId") String instId, @Param("itemId") Long itemId, @Param("docId") Long docId,
                                         RowBounds rows);

    int insertQuery(ArchiveQuery q);

    /** 발췌로 저장된 질의에 AI 결과를 한 번만 반영한다(이미 반영됐으면 0행). */
    int updateQueryAi(@Param("queryId") String queryId, @Param("mode") String mode,
                      @Param("fallbackCd") String fallbackCd, @Param("modelName") String modelName);

    int insertCite(ArchiveCite c);

    int insertAct(ArchiveAct a);

    /** 내 질문(최근 순). 사번은 WHERE 에만 쓴다. */
    List<ArchiveQuery> selectMyQueries(@Param("empNo") String empNo, RowBounds rows);

    /** 내 최근 질문의 기관 id(최근 순, 중복 포함) — 되물음 후보 순서용. 사번은 WHERE 에만 쓴다. */
    List<String> selectMyRecentInstIds(@Param("empNo") String empNo, RowBounds rows);

    ArchiveQuery selectQuery(@Param("queryId") String queryId);

    /** 이 질의가 이 사번 것인가(패널의 query_id 연결용). */
    int countMyQuery(@Param("queryId") String queryId, @Param("empNo") String empNo);

    /** 내가 '내 목록에서 숨김'한 질의인가 — ARCHIVE_ACT HIDE·OK 행(추가 전용 감사 행이 곧 표시). 사번은 WHERE 에만. */
    int countMyHidden(@Param("queryId") String queryId, @Param("empNo") String empNo);
}
