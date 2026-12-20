package com.kbstar.kgi.ggreport.web.domain;

/** 기관 아카이브 검색(121)이 읽는 금고 약정(039) 한 줄 — 살아 있는 줄(SAVE · 최신 개정)만. 편집자 사번·이름은 읽지 않는다. */
public class ArchiveContractRow {
    private String institutionId;
    private String institutionName;
    private Integer contractNo;
    private Integer revNo;
    private String rankCd;
    private String rankName;
    private String bankName;
    private String termFrom;
    private String termTo;
    private String srcKind;
    private String srcKindName;
    private String srcUrl;
    private String srcNo;
    private String checkedDate;
    private String note;
    private String savedAt;

    public String getInstitutionId() { return institutionId; }
    public void setInstitutionId(String v) { institutionId = v; }
    public String getInstitutionName() { return institutionName; }
    public void setInstitutionName(String v) { institutionName = v; }
    public Integer getContractNo() { return contractNo; }
    public void setContractNo(Integer v) { contractNo = v; }
    public Integer getRevNo() { return revNo; }
    public void setRevNo(Integer v) { revNo = v; }
    public String getRankCd() { return rankCd; }
    public void setRankCd(String v) { rankCd = v; }
    public String getRankName() { return rankName; }
    public void setRankName(String v) { rankName = v; }
    public String getBankName() { return bankName; }
    public void setBankName(String v) { bankName = v; }
    public String getTermFrom() { return termFrom; }
    public void setTermFrom(String v) { termFrom = v; }
    public String getTermTo() { return termTo; }
    public void setTermTo(String v) { termTo = v; }
    public String getSrcKind() { return srcKind; }
    public void setSrcKind(String v) { srcKind = v; }
    public String getSrcKindName() { return srcKindName; }
    public void setSrcKindName(String v) { srcKindName = v; }
    public String getSrcUrl() { return srcUrl; }
    public void setSrcUrl(String v) { srcUrl = v; }
    public String getSrcNo() { return srcNo; }
    public void setSrcNo(String v) { srcNo = v; }
    public String getCheckedDate() { return checkedDate; }
    public void setCheckedDate(String v) { checkedDate = v; }
    public String getNote() { return note; }
    public void setNote(String v) { note = v; }
    public String getSavedAt() { return savedAt; }
    public void setSavedAt(String v) { savedAt = v; }
}
