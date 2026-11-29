package com.kbstar.kgi.ggreport.web.domain;

/** 살아 있는 금고 목표의 구분 한 줄(NEXT 120 ⑥, 수의계약 예외 판정). NoticeDueMapper.selectGoalTags 결과. */
public class NoticeDueTag {
    private String institutionId;
    private String bidCaseId;
    private String tagCd;
    private String bidSubjectCd;

    public String getInstitutionId() { return institutionId; } public void setInstitutionId(String v) { institutionId = v; }
    public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
    public String getTagCd() { return tagCd; } public void setTagCd(String v) { tagCd = v; }
    public String getBidSubjectCd() { return bidSubjectCd; } public void setBidSubjectCd(String v) { bidSubjectCd = v; }
}
