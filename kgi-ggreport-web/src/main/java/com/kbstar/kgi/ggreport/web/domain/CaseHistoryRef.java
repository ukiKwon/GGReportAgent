package com.kbstar.kgi.ggreport.web.domain;

/** 184 이력 화면 묶음 조회용 — 질의마다 쓰는 칸만 채워진다(나머지 null). 사번은 응답에 싣지 않는다(서비스가 이름만 낸다). */
public class CaseHistoryRef {
    private String bidCaseId;
    private String empNo;
    private String name;
    private int activeYn;
    private String assignedAt;
    private String orgUnitCd;
    private String eventCd;
    private String loggedAt;
    private String reason;
    private String stopKindCd;
    private String endReasonCd;
    private String team;
    private String status;

    public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
    public String getEmpNo() { return empNo; } public void setEmpNo(String v) { empNo = v; }
    public String getName() { return name; } public void setName(String v) { name = v; }
    public int getActiveYn() { return activeYn; } public void setActiveYn(int v) { activeYn = v; }
    public String getAssignedAt() { return assignedAt; } public void setAssignedAt(String v) { assignedAt = v; }
    public String getOrgUnitCd() { return orgUnitCd; } public void setOrgUnitCd(String v) { orgUnitCd = v; }
    public String getEventCd() { return eventCd; } public void setEventCd(String v) { eventCd = v; }
    public String getLoggedAt() { return loggedAt; } public void setLoggedAt(String v) { loggedAt = v; }
    public String getReason() { return reason; } public void setReason(String v) { reason = v; }
    public String getStopKindCd() { return stopKindCd; } public void setStopKindCd(String v) { stopKindCd = v; }
    public String getEndReasonCd() { return endReasonCd; } public void setEndReasonCd(String v) { endReasonCd = v; }
    public String getTeam() { return team; } public void setTeam(String v) { team = v; }
    public String getStatus() { return status; } public void setStatus(String v) { status = v; }
}
