package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_CONSULT 한 개정. 날짜 기록과 독립인 협의대상 선택. */
public class PrepConsult {
    private String bidCaseId, consultTargetCd, deptMemo, actorEmpNo, actorName, screenId, buttonId, savedAt;
    private int revNo, empVerified, uiValid;

    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { bidCaseId = v; }
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { revNo = v; }
    public String getConsultTargetCd() { return consultTargetCd; }
    public void setConsultTargetCd(String v) { consultTargetCd = v; }
    public String getDeptMemo() { return deptMemo; }
    public void setDeptMemo(String v) { deptMemo = v; }
    public String getActorEmpNo() { return actorEmpNo; }
    public void setActorEmpNo(String v) { actorEmpNo = v; }
    public String getActorName() { return actorName; }
    public void setActorName(String v) { actorName = v; }
    public int getEmpVerified() { return empVerified; }
    public void setEmpVerified(int v) { empVerified = v; }
    public String getScreenId() { return screenId; }
    public void setScreenId(String v) { screenId = v; }
    public String getButtonId() { return buttonId; }
    public void setButtonId(String v) { buttonId = v; }
    public int getUiValid() { return uiValid; }
    public void setUiValid(int v) { uiValid = v; }
    public String getSavedAt() { return savedAt; }
    public void setSavedAt(String v) { savedAt = v; }
}
