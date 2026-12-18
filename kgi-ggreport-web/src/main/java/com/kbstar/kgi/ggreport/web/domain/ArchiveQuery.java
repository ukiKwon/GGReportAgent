package com.kbstar.kgi.ggreport.web.domain;

/** ARCHIVE_QUERY 한 행(121) — 질문(개인정보 형태를 가린 글)과 답 구성(ref·순서만). 본인 것만 다시 읽는다. */
public class ArchiveQuery {
    private String queryId;
    private String empNo;
    private int empVerified;
    private String question;
    private String instFilter;     // F_INST_ID
    private String kindsFilter;    // F_KINDS
    private String fromFilter;     // F_FROM
    private String toFilter;       // F_TO
    private String answerMode;
    private String fallbackCd;
    private String answerJson;
    private int citeCnt;
    private String modelName;
    private int elapsedMs;
    private String screenId;
    private String buttonId;
    private int uiValid;
    private String createdAt;

    public String getQueryId() { return queryId; }
    public void setQueryId(String v) { this.queryId = v; }
    public String getEmpNo() { return empNo; }
    public void setEmpNo(String v) { this.empNo = v; }
    public int getEmpVerified() { return empVerified; }
    public void setEmpVerified(int v) { this.empVerified = v; }
    public String getQuestion() { return question; }
    public void setQuestion(String v) { this.question = v; }
    public String getInstFilter() { return instFilter; }
    public void setInstFilter(String v) { this.instFilter = v; }
    public String getKindsFilter() { return kindsFilter; }
    public void setKindsFilter(String v) { this.kindsFilter = v; }
    public String getFromFilter() { return fromFilter; }
    public void setFromFilter(String v) { this.fromFilter = v; }
    public String getToFilter() { return toFilter; }
    public void setToFilter(String v) { this.toFilter = v; }
    public String getAnswerMode() { return answerMode; }
    public void setAnswerMode(String v) { this.answerMode = v; }
    public String getFallbackCd() { return fallbackCd; }
    public void setFallbackCd(String v) { this.fallbackCd = v; }
    public String getAnswerJson() { return answerJson; }
    public void setAnswerJson(String v) { this.answerJson = v; }
    public int getCiteCnt() { return citeCnt; }
    public void setCiteCnt(int v) { this.citeCnt = v; }
    public String getModelName() { return modelName; }
    public void setModelName(String v) { this.modelName = v; }
    public int getElapsedMs() { return elapsedMs; }
    public void setElapsedMs(int v) { this.elapsedMs = v; }
    public String getScreenId() { return screenId; }
    public void setScreenId(String v) { this.screenId = v; }
    public String getButtonId() { return buttonId; }
    public void setButtonId(String v) { this.buttonId = v; }
    public int getUiValid() { return uiValid; }
    public void setUiValid(int v) { this.uiValid = v; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String v) { this.createdAt = v; }
}
