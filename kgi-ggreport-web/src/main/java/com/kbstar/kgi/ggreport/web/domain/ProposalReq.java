package com.kbstar.kgi.ggreport.web.domain;

/** 제안서 담당자 배정·구간 열람 요청 1행({@code BID_PROPOSAL_REQ}, 092). 사유·본문은 없다(사유는 결재 요청 payload 에만). */
public class ProposalReq {
    private Long reqId;
    private String bidCaseId;
    private String kindCd;
    private String sectionCd;
    private String subjectEmpNo;
    private String requesterEmpNo;
    private String approverEmpNo;
    private String statusCd;
    private String openKey;
    private String createdAt;
    private String closedAt;
    private String closeCauseCd;

    public Long getReqId() { return reqId; }
    public void setReqId(Long reqId) { this.reqId = reqId; }
    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String bidCaseId) { this.bidCaseId = bidCaseId; }
    public String getKindCd() { return kindCd; }
    public void setKindCd(String kindCd) { this.kindCd = kindCd; }
    public String getSectionCd() { return sectionCd; }
    public void setSectionCd(String sectionCd) { this.sectionCd = sectionCd; }
    public String getSubjectEmpNo() { return subjectEmpNo; }
    public void setSubjectEmpNo(String subjectEmpNo) { this.subjectEmpNo = subjectEmpNo; }
    public String getRequesterEmpNo() { return requesterEmpNo; }
    public void setRequesterEmpNo(String requesterEmpNo) { this.requesterEmpNo = requesterEmpNo; }
    public String getApproverEmpNo() { return approverEmpNo; }
    public void setApproverEmpNo(String approverEmpNo) { this.approverEmpNo = approverEmpNo; }
    public String getStatusCd() { return statusCd; }
    public void setStatusCd(String statusCd) { this.statusCd = statusCd; }
    public String getOpenKey() { return openKey; }
    public void setOpenKey(String openKey) { this.openKey = openKey; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public String getClosedAt() { return closedAt; }
    public void setClosedAt(String closedAt) { this.closedAt = closedAt; }
    public String getCloseCauseCd() { return closeCauseCd; }
    public void setCloseCauseCd(String closeCauseCd) { this.closeCauseCd = closeCauseCd; }
}
