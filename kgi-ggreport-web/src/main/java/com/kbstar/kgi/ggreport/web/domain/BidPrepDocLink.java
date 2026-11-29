package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_DOC_LINK 한 행(070) — 제출서류 항목과 첨부의 짝. 풀면 VALID_YN=0(행을 지우지 않는다). */
public class BidPrepDocLink {

    private Long linkId;
    private String bidCaseId;
    private Long itemId;
    private Long attachId;
    private int validYn = 1;
    private String linkedBy;
    private String linkedAt;
    private int linkedVerified;
    private String unlinkedBy;
    private String unlinkedAt;

    public Long getLinkId() { return linkId; }
    public void setLinkId(Long v) { this.linkId = v; }
    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long v) { this.itemId = v; }
    public Long getAttachId() { return attachId; }
    public void setAttachId(Long v) { this.attachId = v; }
    public int getValidYn() { return validYn; }
    public void setValidYn(int v) { this.validYn = v; }
    public String getLinkedBy() { return linkedBy; }
    public void setLinkedBy(String v) { this.linkedBy = v; }
    public String getLinkedAt() { return linkedAt; }
    public void setLinkedAt(String v) { this.linkedAt = v; }
    public int getLinkedVerified() { return linkedVerified; }
    public void setLinkedVerified(int v) { this.linkedVerified = v; }
    public String getUnlinkedBy() { return unlinkedBy; }
    public void setUnlinkedBy(String v) { this.unlinkedBy = v; }
    public String getUnlinkedAt() { return unlinkedAt; }
    public void setUnlinkedAt(String v) { this.unlinkedAt = v; }
}
