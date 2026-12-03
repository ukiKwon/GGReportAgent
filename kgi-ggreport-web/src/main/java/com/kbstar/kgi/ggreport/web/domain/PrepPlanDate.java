package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_PLAN(077) 한 줄 — 단계 목표일·고비 예정일(NEXT 129 ①). 이사회 날짜 조회도 이 타입을 쓴다(PLAN_DATE 별칭). */
public class PrepPlanDate {
    private String bidCaseId;
    private String stepCd;
    private int revNo;
    private String kindCd;
    private String planDate;
    private String prevPlanDate;
    private String actorEmpNo;
    private String actorName;
    private int empVerified;
    private String screenId;
    private String buttonId;
    private int uiValid;
    private String savedAt;
    private int dateTbdYn;   // 079: 개최일 '미정' 체크 — PLAN_DATE NULL + 1 = 미정, NULL + 0 = 지움

    public int getDateTbdYn() { return dateTbdYn; }
    public void setDateTbdYn(int v) { this.dateTbdYn = v; }
    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public String getStepCd() { return stepCd; }
    public void setStepCd(String v) { this.stepCd = v; }
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { this.revNo = v; }
    public String getKindCd() { return kindCd; }
    public void setKindCd(String v) { this.kindCd = v; }
    public String getPlanDate() { return planDate; }
    public void setPlanDate(String v) { this.planDate = v; }
    public String getPrevPlanDate() { return prevPlanDate; }
    public void setPrevPlanDate(String v) { this.prevPlanDate = v; }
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
