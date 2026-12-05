package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_CMT_MEMO(091) — 세트별 담당자 메모(쌓기만). */
public class PrepCmtMemo {
    private String bidCaseId;
    private String stepCd;
    private int setNo;
    private int memoNo;
    private String memoText;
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
    public int getMemoNo() { return memoNo; }
    public void setMemoNo(int v) { this.memoNo = v; }
    public String getMemoText() { return memoText; }
    public void setMemoText(String v) { this.memoText = v; }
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
