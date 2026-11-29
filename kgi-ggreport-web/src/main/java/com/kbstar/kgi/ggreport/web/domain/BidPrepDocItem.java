package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_DOC_ITEM 한 행(069) — 11단계 제출서류 항목. 삭제는 VALID_YN=0(행을 지우지 않는다). */
public class BidPrepDocItem {

    private Long itemId;
    private String bidCaseId;
    private int sortNo;
    private String docName;
    private String kindCd;
    private Integer copies;
    private String memo;
    private String srcCd = "MANUAL";
    private String srcNote;
    private int validYn = 1;
    private int revNo = 1;
    private String createdBy;
    private String createdAt;
    private int createdVerified;
    private String updatedBy;
    private String updatedAt;
    private int updatedVerified;
    private String deletedBy;
    private String deletedAt;

    public Long getItemId() { return itemId; }
    public void setItemId(Long v) { this.itemId = v; }
    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public int getSortNo() { return sortNo; }
    public void setSortNo(int v) { this.sortNo = v; }
    public String getDocName() { return docName; }
    public void setDocName(String v) { this.docName = v; }
    public String getKindCd() { return kindCd; }
    public void setKindCd(String v) { this.kindCd = v; }
    public Integer getCopies() { return copies; }
    public void setCopies(Integer v) { this.copies = v; }
    public String getMemo() { return memo; }
    public void setMemo(String v) { this.memo = v; }
    public String getSrcCd() { return srcCd; }
    public void setSrcCd(String v) { this.srcCd = v; }
    public String getSrcNote() { return srcNote; }
    public void setSrcNote(String v) { this.srcNote = v; }
    public int getValidYn() { return validYn; }
    public void setValidYn(int v) { this.validYn = v; }
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { this.revNo = v; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String v) { this.createdBy = v; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String v) { this.createdAt = v; }
    public int getCreatedVerified() { return createdVerified; }
    public void setCreatedVerified(int v) { this.createdVerified = v; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String v) { this.updatedBy = v; }
    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String v) { this.updatedAt = v; }
    public int getUpdatedVerified() { return updatedVerified; }
    public void setUpdatedVerified(int v) { this.updatedVerified = v; }
    public String getDeletedBy() { return deletedBy; }
    public void setDeletedBy(String v) { this.deletedBy = v; }
    public String getDeletedAt() { return deletedAt; }
    public void setDeletedAt(String v) { this.deletedAt = v; }
}
