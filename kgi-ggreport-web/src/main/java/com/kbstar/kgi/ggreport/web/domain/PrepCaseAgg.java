package com.kbstar.kgi.ggreport.web.domain;

/** 건별 집계 한 줄(NEXT 145 3b) — 이사회 자료 요약(cnt=자료 수, subCnt=확정 수, lastAt=확정 시각 최댓값) 또는 첨부 수(cnt). 사람·파일 정보 없음. */
public class PrepCaseAgg {
    private String bidCaseId;
    private int cnt;
    private int subCnt;
    private String lastAt;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public int getCnt() { return cnt; }
    public void setCnt(int v) { this.cnt = v; }
    public int getSubCnt() { return subCnt; }
    public void setSubCnt(int v) { this.subCnt = v; }
    public String getLastAt() { return lastAt; }
    public void setLastAt(String v) { this.lastAt = v; }
}
