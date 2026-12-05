package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_CMT_SET(091) 한 개정 — 위원회 승인안 세트(금리·금액). 추가 전용. */
public class PrepCmtSet {
    private String bidCaseId;
    private String stepCd;
    private int setNo;
    private int revNo;
    private String changeCd;
    private String setName;
    private int deletedYn;
    private int rowCnt;
    private String actorEmpNo;
    private String actorName;
    private int empVerified;
    private String screenId;
    private String buttonId;
    private int uiValid;
    private String savedAt;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public String getStepCd() { return stepCd; }
    public void setStepCd(String v) { this.stepCd = v; }
    public int getSetNo() { return setNo; }
    public void setSetNo(int v) { this.setNo = v; }
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { this.revNo = v; }
    public String getChangeCd() { return changeCd; }
    public void setChangeCd(String v) { this.changeCd = v; }
    public String getSetName() { return setName; }
    public void setSetName(String v) { this.setName = v; }
    public int getDeletedYn() { return deletedYn; }
    public void setDeletedYn(int v) { this.deletedYn = v; }
    public int getRowCnt() { return rowCnt; }
    public void setRowCnt(int v) { this.rowCnt = v; }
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
