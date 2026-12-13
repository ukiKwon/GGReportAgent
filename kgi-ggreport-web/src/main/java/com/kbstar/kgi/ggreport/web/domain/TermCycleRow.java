package com.kbstar.kgi.ggreport.web.domain;

/** INST_TERM_CYCLE(106) 한 행 — 추가 전용. */
public class TermCycleRow {
    private String institutionId; private int revNo; private String actionCd;
    private Integer termYears; private Integer prevTermYears; private Integer estYears; private String reason;
    private String editorEmpNo; private String editorName; private int empVerified;
    private String screenId; private String buttonId; private int uiValid; private String savedAt;
    public String getInstitutionId() { return institutionId; } public void setInstitutionId(String v) { institutionId = v; }
    public int getRevNo() { return revNo; } public void setRevNo(int v) { revNo = v; }
    public String getActionCd() { return actionCd; } public void setActionCd(String v) { actionCd = v; }
    public Integer getTermYears() { return termYears; } public void setTermYears(Integer v) { termYears = v; }
    public Integer getPrevTermYears() { return prevTermYears; } public void setPrevTermYears(Integer v) { prevTermYears = v; }
    public Integer getEstYears() { return estYears; } public void setEstYears(Integer v) { estYears = v; }
    public String getReason() { return reason; } public void setReason(String v) { reason = v; }
    public String getEditorEmpNo() { return editorEmpNo; } public void setEditorEmpNo(String v) { editorEmpNo = v; }
    public String getEditorName() { return editorName; } public void setEditorName(String v) { editorName = v; }
    public int getEmpVerified() { return empVerified; } public void setEmpVerified(int v) { empVerified = v; }
    public String getScreenId() { return screenId; } public void setScreenId(String v) { screenId = v; }
    public String getButtonId() { return buttonId; } public void setButtonId(String v) { buttonId = v; }
    public int getUiValid() { return uiValid; } public void setUiValid(int v) { uiValid = v; }
    public String getSavedAt() { return savedAt; } public void setSavedAt(String v) { savedAt = v; }
}
