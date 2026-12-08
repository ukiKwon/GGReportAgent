package com.kbstar.kgi.ggreport.web.domain;

/** 제출서류 집계(NEXT 133) — 건 하나의 살아 있는 항목 수·필수 수·필수 중 준비된 수. 선택·해당 없음 수는 목록 응답(서비스)이 따로 센다. */
public class PrepDocCount {

    private String bidCaseId;
    private int listed;
    private int reqTotal;
    private int reqReady;
    private String reqDoneAt;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public int getListed() { return listed; }
    public void setListed(int v) { this.listed = v; }
    public int getReqTotal() { return reqTotal; }
    public void setReqTotal(int v) { this.reqTotal = v; }
    public int getReqReady() { return reqReady; }
    public void setReqReady(int v) { this.reqReady = v; }
    public String getReqDoneAt() { return reqDoneAt; }
    public void setReqDoneAt(String v) { this.reqDoneAt = v; }
}
