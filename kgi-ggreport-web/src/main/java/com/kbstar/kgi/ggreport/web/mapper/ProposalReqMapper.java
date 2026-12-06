package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.ProposalReq;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 제안서 담당자 배정·구간 열람 요청 {@code BID_PROPOSAL_REQ}(092). 요청 한 건 = 결재 요청 한 건(REQ_ID 공유).
 * 행은 지우지 않는다(상태만 바뀐다). 사유·본문은 이 표에 없다. ANSI 문장, 동적 SQL 없음.
 */
@Mapper
public interface ProposalReqMapper {

    int insert(@Param("reqId") Long reqId, @Param("bidCaseId") String bidCaseId, @Param("kindCd") String kindCd,
               @Param("sectionCd") String sectionCd, @Param("subjectEmpNo") String subjectEmpNo,
               @Param("requesterEmpNo") String requesterEmpNo, @Param("approverEmpNo") String approverEmpNo,
               @Param("openKey") String openKey, @Param("createdAt") String createdAt);

    ProposalReq selectByReq(@Param("reqId") Long reqId);

    /** 그 열린 키(PENDING 배정·PENDING/APPROVED 열람)를 쥔 행 수 — 0 이면 비어 있다. */
    int countOpenKey(@Param("openKey") String openKey);

    /** 그 건에서 그 사람이 대상·요청자·결재자인 진행 중(PENDING) 요청(요청 번호순). */
    List<ProposalReq> selectPendingInvolving(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo);

    /** 그 사람이 대상·요청자·결재자인 진행 중 요청이 걸린 건 번호(중복 없음, 번호순). */
    List<String> selectPendingCasesOf(@Param("empNo") String empNo);

    /** 그 건에서 그 사람이 받은 허가(VIEW ∧ APPROVED) 행. */
    List<ProposalReq> selectApprovedViews(@Param("bidCaseId") String bidCaseId, @Param("subjectEmpNo") String subjectEmpNo);

    /** 그 구간 허가 수(VIEW ∧ APPROVED ∧ 그 구간). */
    int countApprovedView(@Param("bidCaseId") String bidCaseId, @Param("subjectEmpNo") String subjectEmpNo,
                          @Param("sectionCd") String sectionCd);

    /** 그 건의 진행 중 배정 요청(대상 목록용 — 후보에서 '대기 중' 표시). */
    List<ProposalReq> selectPendingAssigns(@Param("bidCaseId") String bidCaseId);

    /** 진행 중(PENDING) 행만 닫는다 — 열린 키를 비운다. 0행이면 이미 닫힌 것. */
    int closePending(@Param("reqId") Long reqId, @Param("statusCd") String statusCd,
                     @Param("causeCd") String causeCd, @Param("closedAt") String closedAt);

    /** 열람 허가(PENDING → APPROVED) — 열린 키는 허가 동안 유지한다. */
    int approveView(@Param("reqId") Long reqId, @Param("causeCd") String causeCd, @Param("closedAt") String closedAt);

    /** 허가(APPROVED) 행을 거둔다(→ REVOKED) — 열린 키를 비워 다시 요청할 수 있게 한다. */
    int revokeApproved(@Param("reqId") Long reqId, @Param("causeCd") String causeCd, @Param("closedAt") String closedAt);
}
