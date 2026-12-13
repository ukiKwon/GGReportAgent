package com.kbstar.kgi.ggreport.web.domain;

/** 108 BID_PREP_LOST_FINISH 한 줄 — 결과발표 탈락 마무리(추가 전용). */
public class PrepLostFinish {
    private String bidCaseId;
    private int resultRevNo;
    private String actorEmpNo;
    private String actorName;
    private int empVerified;
    private String screenId;
    private String buttonId;
    private int uiValid;
    private int notifiedCnt;
    private String finishedAt;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public int getResultRevNo() { return resultRevNo; }
    public void setResultRevNo(int v) { this.resultRevNo = v; }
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
    public int getNotifiedCnt() { return notifiedCnt; }
    public void setNotifiedCnt(int v) { this.notifiedCnt = v; }
    public String getFinishedAt() { return finishedAt; }
    public void setFinishedAt(String v) { this.finishedAt = v; }
}
