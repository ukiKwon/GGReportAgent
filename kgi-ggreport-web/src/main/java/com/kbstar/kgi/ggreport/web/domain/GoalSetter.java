package com.kbstar.kgi.ggreport.web.domain;

/** 12-16 — 목표 건을 '목표로 만든' 사람의 팀·부서(조회 전용). 사번은 담지 않는다. teamCd 는 서버 안 비교용(응답에 싣지 않는다). */
public class GoalSetter {
    private String institutionId, bidSubjectCd, teamCd, teamName, deptName;
    private int targetNo;
    public String getInstitutionId() { return institutionId; } public void setInstitutionId(String v) { institutionId = v; }
    public int getTargetNo() { return targetNo; } public void setTargetNo(int v) { targetNo = v; }
    public String getBidSubjectCd() { return bidSubjectCd; } public void setBidSubjectCd(String v) { bidSubjectCd = v; }
    public String getTeamCd() { return teamCd; } public void setTeamCd(String v) { teamCd = v; }
    public String getTeamName() { return teamName; } public void setTeamName(String v) { teamName = v; }
    public String getDeptName() { return deptName; } public void setDeptName(String v) { deptName = v; }
    /** 팀(TEAM·사용 중)과 그 부모 부서(DEPT·사용 중)가 모두 잡혔을 때만 '안다'. */
    public boolean known() { return teamCd != null && teamName != null && deptName != null; }
}
