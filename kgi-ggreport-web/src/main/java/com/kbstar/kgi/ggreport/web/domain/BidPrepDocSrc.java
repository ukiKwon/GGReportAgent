package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_DOC_SRC 한 행(083) — 가져오기 1회의 원문 줄('L')·안내('N'). 개인정보로 보인 줄은 ROLE_CD=PII·LINE_TEXT=NULL. */
public class BidPrepDocSrc {

    private Long runId;
    private int seqNo;
    private String rowKind;     // L | N
    private Integer srcLine;
    private Integer srcPage;
    private String roleCd;
    private String lineText;
    private Long itemId;

    public Long getRunId() { return runId; }
    public void setRunId(Long v) { this.runId = v; }
    public int getSeqNo() { return seqNo; }
    public void setSeqNo(int v) { this.seqNo = v; }
    public String getRowKind() { return rowKind; }
    public void setRowKind(String v) { this.rowKind = v; }
    public Integer getSrcLine() { return srcLine; }
    public void setSrcLine(Integer v) { this.srcLine = v; }
    public Integer getSrcPage() { return srcPage; }
    public void setSrcPage(Integer v) { this.srcPage = v; }
    public String getRoleCd() { return roleCd; }
    public void setRoleCd(String v) { this.roleCd = v; }
    public String getLineText() { return lineText; }
    public void setLineText(String v) { this.lineText = v; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long v) { this.itemId = v; }
}
