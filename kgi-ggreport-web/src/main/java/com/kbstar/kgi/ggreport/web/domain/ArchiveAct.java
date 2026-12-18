package com.kbstar.kgi.ggreport.web.domain;

/** ARCHIVE_ACT 한 행(121) — 행위 감사(추가 전용). 질문 글·본문을 담지 않는다. 사번·화면·버튼은 자기신고 값이다. */
public class ArchiveAct {
    private Long actId;
    private String queryId;
    private String kindCd;
    private String refKey;
    private String actionCd;
    private String outcome;
    private String actorEmpNo;
    private int empVerified;
    private String screenId;
    private String buttonId;
    private int uiValid;
    private String loggedAt;

    public Long getActId() { return actId; }
    public void setActId(Long v) { this.actId = v; }
    public String getQueryId() { return queryId; }
    public void setQueryId(String v) { this.queryId = v; }
    public String getKindCd() { return kindCd; }
    public void setKindCd(String v) { this.kindCd = v; }
    public String getRefKey() { return refKey; }
    public void setRefKey(String v) { this.refKey = v; }
    public String getActionCd() { return actionCd; }
    public void setActionCd(String v) { this.actionCd = v; }
    public String getOutcome() { return outcome; }
    public void setOutcome(String v) { this.outcome = v; }
    public String getActorEmpNo() { return actorEmpNo; }
    public void setActorEmpNo(String v) { this.actorEmpNo = v; }
    public int getEmpVerified() { return empVerified; }
    public void setEmpVerified(int v) { this.empVerified = v; }
    public String getScreenId() { return screenId; }
    public void setScreenId(String v) { this.screenId = v; }
    public String getButtonId() { return buttonId; }
    public void setButtonId(String v) { this.buttonId = v; }
    public int getUiValid() { return uiValid; }
    public void setUiValid(int v) { this.uiValid = v; }
    public String getLoggedAt() { return loggedAt; }
    public void setLoggedAt(String v) { this.loggedAt = v; }
}
