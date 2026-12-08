package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 제안팀 담당 변경 {@code POST /bidcases/{id}/proposal-team/changes}:
 * {@code {"dept_cd":"SALES|IT|DS","add_emp_nos":[],"remove_emp_nos":[],"reason":"…","skip_approval":false}}.
 * 요청자·결재자·역할은 받지 않는다(서버가 정한다). 모르는 키는 무시한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ProposalTeamIn {
    private String deptCd;
    private List<String> addEmpNos = new ArrayList<String>();
    private List<String> removeEmpNos = new ArrayList<String>();
    private String reason;
    private Boolean skipApproval;

    public String getDeptCd() { return deptCd; }
    public void setDeptCd(String v) { this.deptCd = v; }
    public List<String> getAddEmpNos() { return addEmpNos; }
    public void setAddEmpNos(List<String> v) { this.addEmpNos = v; }
    public List<String> getRemoveEmpNos() { return removeEmpNos; }
    public void setRemoveEmpNos(List<String> v) { this.removeEmpNos = v; }
    public String getReason() { return reason; }
    public void setReason(String v) { this.reason = v; }
    public Boolean getSkipApproval() { return skipApproval; }
    public void setSkipApproval(Boolean v) { this.skipApproval = v; }
}
