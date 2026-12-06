package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 제안서 담당자 배정 요청({@code POST /bidcases/{id}/proposal-assignees/requests}) · 구간 열람 요청({@code POST /bidcases/{id}/view-requests}) 본문.
 * 배정: {@code {"emp_no": "…", "reason": "…(선택, 200자)", "skip_approval": false}}. 열람: {@code {"section_cd": "PREP|AFTER", "reason", "skip_approval"}}.
 * 요청자·결재자·역할·시각은 받지 않는다(서버가 Actor·USERS 로 채운다). 모르는 키는 무시한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ProposalReqIn {

    private String empNo;
    private String sectionCd;
    private String reason;
    private Boolean skipApproval;

    public String getEmpNo() { return empNo; }
    public void setEmpNo(String empNo) { this.empNo = empNo; }
    public String getSectionCd() { return sectionCd; }
    public void setSectionCd(String sectionCd) { this.sectionCd = sectionCd; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Boolean getSkipApproval() { return skipApproval; }
    public void setSkipApproval(Boolean skipApproval) { this.skipApproval = skipApproval; }
}
