package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_STAGE(079) 한 개정 — 위원회 2개·이사회의 개최 여부·구획 기록(NEXT 143). 추가 전용. */
public class PrepStage {
    private String bidCaseId;
    private String stepCd;
    private int revNo;
    private String changeCd;
    private String holdCd;
    private Long matId;
    private Integer matSnapNo;
    private String resultCd;
    private String agendaNo;
    private int doneYn;
    private String doneSrc;
    private String factDate;   // 087 — RATE_PRE 승인일(yyyy-MM-dd), 그 밖 NULL
    private String consultationCd;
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
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { this.revNo = v; }
    public String getChangeCd() { return changeCd; }
    public void setChangeCd(String v) { this.changeCd = v; }
    public String getHoldCd() { return holdCd; }
    public void setHoldCd(String v) { this.holdCd = v; }
    public Long getMatId() { return matId; }
    public void setMatId(Long v) { this.matId = v; }
    public Integer getMatSnapNo() { return matSnapNo; }
    public void setMatSnapNo(Integer v) { this.matSnapNo = v; }
    public String getResultCd() { return resultCd; }
    public void setResultCd(String v) { this.resultCd = v; }
    public String getAgendaNo() { return agendaNo; }
    public void setAgendaNo(String v) { this.agendaNo = v; }
    public int getDoneYn() { return doneYn; }
    public void setDoneYn(int v) { this.doneYn = v; }
    public String getDoneSrc() { return doneSrc; }
    public void setDoneSrc(String v) { this.doneSrc = v; }
    public String getConsultationCd() { return consultationCd; }
    public void setConsultationCd(String v) { consultationCd = v; }
    public String getFactDate() { return factDate; }
    public void setFactDate(String v) { this.factDate = v; }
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
