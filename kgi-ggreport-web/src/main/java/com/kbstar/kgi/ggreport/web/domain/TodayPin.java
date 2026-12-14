package com.kbstar.kgi.ggreport.web.domain;

/** USER_TODAY_PIN(111) 한 줄 — 사용자가 '오늘 할 일' 건에 단 별. 사번은 싣지 않는다(질의가 이미 본인 행만 고른다). */
public class TodayPin {
    private String bidCaseId;
    private int slotNo;
    private String pinnedAt;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public int getSlotNo() { return slotNo; }
    public void setSlotNo(int v) { this.slotNo = v; }
    public String getPinnedAt() { return pinnedAt; }
    public void setPinnedAt(String v) { this.pinnedAt = v; }
}
