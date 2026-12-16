package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.BankContract;
import com.kbstar.kgi.ggreport.web.domain.BankContractCode;
import com.kbstar.kgi.ggreport.web.domain.BankContractInst;
import com.kbstar.kgi.ggreport.web.domain.BidTarget;
import com.kbstar.kgi.ggreport.web.domain.BidTerm;
import com.kbstar.kgi.ggreport.web.domain.BidTargetReqAct;
import com.kbstar.kgi.ggreport.web.domain.BidTargetReqItem;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.GoalSetter;
import com.kbstar.kgi.ggreport.web.domain.NoticeRoundView;
import com.kbstar.kgi.ggreport.web.domain.TargetCaseRef;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.RowBounds;
import java.util.List;

/** INST_BID_TARGET(043) + 금고 약정(039) 읽기 전용 요약. 목표 표는 INSERT 만 — 수정·삭제 문장은 일부러 없다. */
@Mapper
public interface BidTargetMapper {
    BankContractInst lockInstitution(@Param("institutionId") String institutionId);
    BankContractInst selectInstitution(@Param("institutionId") String institutionId);
    List<BidTarget> selectActiveByInst(@Param("institutionId") String institutionId);
    BidTarget selectLatestTarget(@Param("institutionId") String institutionId, @Param("targetNo") int targetNo);
    int selectMaxTargetNo(@Param("institutionId") String institutionId);
    /** 140 C3'-2 E3 — 결재 요청 때 본 REV(승인 재검사가 '연결만 바뀜'을 가린다). */
    BidTarget selectTargetRev(@Param("institutionId") String institutionId, @Param("targetNo") int targetNo, @Param("revNo") int revNo);
    /** 140 C3'-2 S3 — 스냅샷 행 수. 표는 INSERT 전용이라 잠금 읽기 행 수와 같으면 스냅샷이 최신이다. */
    int countTargetRows(@Param("institutionId") String institutionId);
    /** 140 C3'-2 S3 — 잠금 읽기(행 수만 쓴다). 기관 잠금 뒤에서만. */
    List<Integer> lockTargetRows(@Param("institutionId") String institutionId);
    int insertRow(BidTarget row);
    List<BidTarget> selectActiveByYear(@Param("year") int year);
    /** 12-16 — 설정 팀·부서(institutionId null = 그 해 전체). */
    List<GoalSetter> selectGoalSetters(@Param("year") int year, @Param("institutionId") String institutionId);
    /** 12-16 — 소관 팀 코드들의 팀·부모 부서 이름(GoalSetter 의 teamCd·teamName·deptName 만 채움). teamCds 는 비어 있으면 안 된다. */
    List<GoalSetter> selectTeamInfos(@Param("teamCds") List<String> teamCds);
    /** 061 — 남의 관심 기록(WATCH_EMP_NO 가 empNo 가 아닌 WATCH 행)은 SQL 에서 걸러 한도(RowBounds)가 목표 이력을 못 밀어내게 한다. */
    List<BidTarget> selectHistory(@Param("institutionId") String institutionId, @Param("empNo") String empNo, RowBounds rb);
    /** 그 해 살아 있는 목표 기관들의 039 최신 유효 줄. */
    List<BankContract> selectContractsForYear(@Param("year") int year);
    List<BankContract> selectContractsOf(@Param("institutionId") String institutionId);
    List<BankContract> selectContractsAll(RowBounds rb);
    List<BankContractCode> selectCodes(@Param("group") String group);
    int countEnabledCode(@Param("group") String group, @Param("code") String code);
    /** 044·061 — 그 사람의 살아 있는 관심 기록(기관명 순). */
    List<BidTarget> selectActiveWatch(@Param("empNo") String empNo);
    /** 044·061 — 그 사람 관심 기관들의 039 최신 유효 줄. */
    List<BankContract> selectContractsForWatch(@Param("empNo") String empNo);
    /** 044 — 그 기관의 마지막 공고 회차 + 최신 판정 + 지금 LAST_BID(정상이면 0~1행). 입찰 종료 판정용, 읽기만. */
    List<NoticeRoundView> selectNoticeLast(@Param("institutionId") String institutionId);
    /** 044 — 그 해 살아 있는 목표 기관마다 위와 같은 한 줄. */
    List<NoticeRoundView> selectNoticeLastForYear(@Param("year") int year);

    // ---- 056 목표 기관 변경 결재·자동 이월 ----
    /** 뺀 기록 포함, 그 기관 모든 기록의 최신 행. */
    List<BidTarget> selectLatestByInst(@Param("institutionId") String institutionId);
    /** 목표 연도가 fromYear~toYear 인 살아 있는 목표가 있는 기관들의 모든 기록 최신 행(이월 후보). */
    List<BidTarget> selectLatestForCarry(@Param("fromYear") int fromYear, @Param("toYear") int toYear);
    /** 위와 같은 기관들의 039 최신 유효 줄. */
    List<BankContract> selectContractsForCarry(@Param("fromYear") int fromYear, @Param("toYear") int toYear);
    // INST_BID_TERM — RFP 협약 개시일(추가 전용)
    BidTerm selectLatestTerm(@Param("institutionId") String institutionId, @Param("year") int year);
    /** 그 기관 연도별 최신(지운 것 포함). */
    List<BidTerm> selectTermsOf(@Param("institutionId") String institutionId);
    /** 그 해 최신(목록용, 지운 것 포함). */
    List<BidTerm> selectTermsForYear(@Param("year") int year);
    List<BidTerm> selectTermsForCarry(@Param("fromYear") int fromYear, @Param("toYear") int toYear);
    int insertTerm(BidTerm row);
    String selectInstitutionName(@Param("institutionId") String institutionId);
    /** 그 기관에 결재 중(PENDING) 항목 수. */
    int countPendingByInst(@Param("institutionId") String institutionId);
    List<BidTargetReqItem> selectPendingItems();
    List<BidTargetReqItem> selectPendingItemsByInst(@Param("institutionId") String institutionId);
    /** NEXT 125 — 그 목표 건에 결재 중(PENDING)인 항목 수(건 단위 잠금). */
    int countPendingByTarget(@Param("institutionId") String institutionId, @Param("targetNo") int targetNo);
    /** NEXT 125 — 그 해 살아 있는 목표 기관들의 모든 제안 건(대상·순위·제목 포함, 읽기만). */
    List<TargetCaseRef> selectCasesForYear(@Param("year") int year);
    List<TargetCaseRef> selectCasesOfInst(@Param("institutionId") String institutionId);
    /** NEXT 125 — BID_CASES 금고 순위 NULL → 값(이미 값이 있으면 0행). */
    int updateCaseRankIfNull(@Param("bidCaseId") String bidCaseId, @Param("rank") String rank);
    /** NEXT 125 — 기관별 최신 '찾은 공고'(EXT_CHECK, 제목·공고일·마감만). */
    List<ExtCheck> selectLatestNotices();
    int countMoveRows(@Param("institutionId") String institutionId, @Param("targetNo") int targetNo);
    List<BidTargetReqItem> selectReqItems(@Param("reqId") Long reqId);
    int insertReqItem(BidTargetReqItem item);
    int insertReqAct(BidTargetReqAct act);
    int countReqAct(@Param("reqId") Long reqId, @Param("actCd") String actCd, @Param("basis") String basis);   // NEXT 140
}
