package com.kbstar.kgi.ggreport.web.domain;

/** 전산·디자이너 배정·해제 이력 1행({@code BID_IT_ASSIGN_LOG}) — 제안팀 기록 화면용. */
public class ProposalTeamLogRow {
    private String actionCd;
    private String targetEmpNo;
    private String targetName;
    private String actorEmpNo;
    private String actorName;
    private int empVerified;
    private String causeCd;
    private Long reqId;
    private String loggedAt;

    public String getActionCd() { return actionCd; }
    public void setActionCd(String v) { this.actionCd = v; }
    public String getTargetEmpNo() { return targetEmpNo; }
    public void setTargetEmpNo(String v) { this.targetEmpNo = v; }
    public String getTargetName() { return targetName; }
    public void setTargetName(String v) { this.targetName = v; }
    public String getActorEmpNo() { return actorEmpNo; }
    public void setActorEmpNo(String v) { this.actorEmpNo = v; }
    public String getActorName() { return actorName; }
    public void setActorName(String v) { this.actorName = v; }
    public int getEmpVerified() { return empVerified; }
    public void setEmpVerified(int v) { this.empVerified = v; }
    public String getCauseCd() { return causeCd; }
    public void setCauseCd(String v) { this.causeCd = v; }
    public Long getReqId() { return reqId; }
    public void setReqId(Long v) { this.reqId = v; }
    public String getLoggedAt() { return loggedAt; }
    public void setLoggedAt(String v) { this.loggedAt = v; }
}
