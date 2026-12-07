package com.kbstar.kgi.ggreport.web.domain;

/** BID_EVENT_SCHED(094) 한 줄 — 행사 시각·장소·참석·메모의 개정(추가만). 날짜는 BID_PREP_PLAN 이 정본이라 여기 없다. */
public class EventSched {
    private String bidCaseId;
    private String eventCd;
    private int revNo;
    private String startTime;
    private String place;
    private String attendCeoCd;
    private String attendExecCd;
    private String attendDeptCd;
    private String attendDeptCds;
    private String memo;
    private String changedCd;
    private String actorEmpNo;
    private String actorName;
    private int empVerified;
    private String screenId;
    private String buttonId;
    private int uiValid;
    private String savedAt;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public String getEventCd() { return eventCd; }
    public void setEventCd(String v) { this.eventCd = v; }
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { this.revNo = v; }
    public String getStartTime() { return startTime; }
    public void setStartTime(String v) { this.startTime = v; }
    public String getPlace() { return place; }
    public void setPlace(String v) { this.place = v; }
    public String getAttendCeoCd() { return attendCeoCd; }
    public void setAttendCeoCd(String v) { this.attendCeoCd = v; }
    public String getAttendExecCd() { return attendExecCd; }
    public void setAttendExecCd(String v) { this.attendExecCd = v; }
    public String getAttendDeptCd() { return attendDeptCd; }
    public void setAttendDeptCd(String v) { this.attendDeptCd = v; }
    public String getAttendDeptCds() { return attendDeptCds; }
    public void setAttendDeptCds(String v) { this.attendDeptCds = v; }
    public String getMemo() { return memo; }
    public void setMemo(String v) { this.memo = v; }
    public String getChangedCd() { return changedCd; }
    public void setChangedCd(String v) { this.changedCd = v; }
    public String getActorEmpNo() { return actorEmpNo; }
    public void setActorEmpNo(String v) { this.actorEmpNo = v; }
    public String getActorName() { return actorName; }
    public void setActorName(String v) { this.actorName = v; }
    public int getEmpVerified() { return empVerified; }
    public void setEmpVerified(int v) { this.empVerified = v; }
    public String getScreenId() { return screenId; }
    public void setScreenId(String v) { this.screenId = v; }
    public String getButtonId() { return buttonId; }
    public void setButtonId(String v) { this.buttonId = v; }
    public int getUiValid() { return uiValid; }
    public void setUiValid(int v) { this.uiValid = v; }
    public String getSavedAt() { return savedAt; }
    public void setSavedAt(String v) { this.savedAt = v; }
}
