package com.kbstar.kgi.ggreport.web.domain;

/** BID_EVENT_REMIND(094) 한 줄 — 미기입 안내 쪽지를 (건·행사·예정일·D7/D3)마다 한 번 보냈다는 기록. */
public class EventRemind {
    private String bidCaseId;
    private String eventCd;
    private String eventDate;
    private String stageCd;
    private int sentCount;
    private String sentAt;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public String getEventCd() { return eventCd; }
    public void setEventCd(String v) { this.eventCd = v; }
    public String getEventDate() { return eventDate; }
    public void setEventDate(String v) { this.eventDate = v; }
    public String getStageCd() { return stageCd; }
    public void setStageCd(String v) { this.stageCd = v; }
    public int getSentCount() { return sentCount; }
    public void setSentCount(int v) { this.sentCount = v; }
    public String getSentAt() { return sentAt; }
    public void setSentAt(String v) { this.sentAt = v; }
}
