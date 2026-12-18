package com.kbstar.kgi.ggreport.web.domain;

/** ARCHIVE_QUERY_CITE 한 행(121) — 인용(발췌)이 사용자에게 나간 한 순간. 본문은 담지 않는다. */
public class ArchiveCite {
    private String queryId;
    private int citeNo;
    private String kindCd;
    private String refKey;
    private String shownCd;
    private String shownAt;

    public String getQueryId() { return queryId; }
    public void setQueryId(String v) { this.queryId = v; }
    public int getCiteNo() { return citeNo; }
    public void setCiteNo(int v) { this.citeNo = v; }
    public String getKindCd() { return kindCd; }
    public void setKindCd(String v) { this.kindCd = v; }
    public String getRefKey() { return refKey; }
    public void setRefKey(String v) { this.refKey = v; }
    public String getShownCd() { return shownCd; }
    public void setShownCd(String v) { this.shownCd = v; }
    public String getShownAt() { return shownAt; }
    public void setShownAt(String v) { this.shownAt = v; }
}
