package com.kbstar.kgi.ggreport.web.domain;

/**
 * 기관 아카이브 검색(121)이 읽는 담당자 메모 한 줄 — BID_PREP_CMT_MEMO(091) + 건(기관)·승인안 이름·작성자 팀.
 * 사번(ACTOR_EMP_NO)은 조인에만 쓰고 읽지 않는다. 지운 승인안·옛 개정의 세트에 붙은 메모는 SQL 이 읽지 않는다(security H-1).
 */
public class ArchiveMemoRow {
    private String bidCaseId;
    private String stepCd;
    private int setNo;
    private int memoNo;
    private String memoText;
    private String actorName;
    private String savedAt;
    private String institutionId;
    private String institutionName;
    private String authorTeam;
    private String setName;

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
    public String getActorName() { return actorName; }
    public void setActorName(String v) { this.actorName = v; }
    public String getSavedAt() { return savedAt; }
    public void setSavedAt(String v) { this.savedAt = v; }
    public String getInstitutionId() { return institutionId; }
    public void setInstitutionId(String v) { this.institutionId = v; }
    public String getInstitutionName() { return institutionName; }
    public void setInstitutionName(String v) { this.institutionName = v; }
    public String getAuthorTeam() { return authorTeam; }
    public void setAuthorTeam(String v) { this.authorTeam = v; }
    public String getSetName() { return setName; }
    public void setSetName(String v) { this.setName = v; }
}
