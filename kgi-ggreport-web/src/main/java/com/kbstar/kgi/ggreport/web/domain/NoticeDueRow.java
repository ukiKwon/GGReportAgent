package com.kbstar.kgi.ggreport.web.domain;

/** 예상 공고일 알림 후보 한 줄(NEXT 120 ⑥) — 진행 중 제안 건 + 기관 날짜 + 입찰 대상. NoticeDueMapper.selectCandidates 결과. */
public class NoticeDueRow {
    private String bidCaseId;
    private String institutionId;
    private String stateCd;
    private String confirmedBy;
    private String openedAt;
    private String institutionName;
    private String contractEnd;
    private Integer contractEndConfirmed;
    private String lastBid;
    private Integer term;
    private String bidSubjectCd;

    public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
    public String getInstitutionId() { return institutionId; } public void setInstitutionId(String v) { institutionId = v; }
    public String getStateCd() { return stateCd; } public void setStateCd(String v) { stateCd = v; }
    public String getConfirmedBy() { return confirmedBy; } public void setConfirmedBy(String v) { confirmedBy = v; }
    public String getOpenedAt() { return openedAt; } public void setOpenedAt(String v) { openedAt = v; }
    public String getInstitutionName() { return institutionName; } public void setInstitutionName(String v) { institutionName = v; }
    public String getContractEnd() { return contractEnd; } public void setContractEnd(String v) { contractEnd = v; }
    public Integer getContractEndConfirmed() { return contractEndConfirmed; } public void setContractEndConfirmed(Integer v) { contractEndConfirmed = v; }
    public String getLastBid() { return lastBid; } public void setLastBid(String v) { lastBid = v; }
    public Integer getTerm() { return term; } public void setTerm(Integer v) { term = v; }
    public String getBidSubjectCd() { return bidSubjectCd; } public void setBidSubjectCd(String v) { bidSubjectCd = v; }
}
