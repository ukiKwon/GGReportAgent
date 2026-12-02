package com.kbstar.kgi.ggreport.web.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;

/** 사용자 1행({@code USERS}). 이름이 {@code User} 가 아닌 것은 Spring Security 등과의 혼동을 피하려는 것이다. */
public class SysUser {

    private String empNo;
    private String name;
    private String role;
    private String positionTitle;
    private String approvalGrade;
    /** 상위 결재자 사번. NULL = 최상위이거나 아직 정해지지 않음(상태는 서비스가 판정). */
    private String approverEmpNo;
    /** 0 = 팀·직위로 자동 결정, 1 = 관리자가 지정. */
    private int approverManual;
    private String status;
    private int failedLogins;
    private String lastLoginAt;
    private String createdAt;
    private String updatedAt;
    /** 소속 단위 코드(080 USERS.ORG_UNIT_CD). NULL = 미지정. */
    private String orgUnitCd;
    /** 아래는 조회 JOIN 이 채우는 읽기 전용 값(사용 중인 단위만, 폐기 단위면 NULL). */
    private String orgLevel;        // GROUP·DEPT·TEAM
    private String orgUnitName;
    private String orgParentName;
    private String orgDeptCd;       // TEAM 이면 상위 부서, DEPT 면 자기, 그 밖 NULL
    private String orgFuncCd;       // SALES·IT

    public String getEmpNo() { return empNo; }
    public void setEmpNo(String empNo) { this.empNo = empNo; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public String getPositionTitle() { return positionTitle; }
    public void setPositionTitle(String positionTitle) { this.positionTitle = positionTitle; }

    public String getApprovalGrade() { return approvalGrade; }
    public void setApprovalGrade(String approvalGrade) { this.approvalGrade = approvalGrade; }

    public String getApproverEmpNo() { return approverEmpNo; }
    public void setApproverEmpNo(String approverEmpNo) { this.approverEmpNo = approverEmpNo; }
    public int getApproverManual() { return approverManual; }
    public void setApproverManual(int approverManual) { this.approverManual = approverManual; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public int getFailedLogins() { return failedLogins; }
    public void setFailedLogins(int failedLogins) { this.failedLogins = failedLogins; }

    public String getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(String lastLoginAt) { this.lastLoginAt = lastLoginAt; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    // 조직 개편 U1 — 응답 변화 0: SysUserView(extends SysUser)가 JSON 으로 나가므로 getter 는 모두 @JsonIgnore.
    // 화면에 싣는 것은 U2b/U3 가 SysUserView 에 명시적으로 복사해 낸다.
    @JsonIgnore public String getOrgUnitCd() { return orgUnitCd; }
    public void setOrgUnitCd(String orgUnitCd) { this.orgUnitCd = orgUnitCd; }
    @JsonIgnore public String getOrgLevel() { return orgLevel; }
    public void setOrgLevel(String orgLevel) { this.orgLevel = orgLevel; }
    @JsonIgnore public String getOrgUnitName() { return orgUnitName; }
    public void setOrgUnitName(String orgUnitName) { this.orgUnitName = orgUnitName; }
    @JsonIgnore public String getOrgParentName() { return orgParentName; }
    public void setOrgParentName(String orgParentName) { this.orgParentName = orgParentName; }
    @JsonIgnore public String getOrgDeptCd() { return orgDeptCd; }
    public void setOrgDeptCd(String orgDeptCd) { this.orgDeptCd = orgDeptCd; }
    @JsonIgnore public String getOrgFuncCd() { return orgFuncCd; }
    public void setOrgFuncCd(String orgFuncCd) { this.orgFuncCd = orgFuncCd; }

    /** 화면 표기 '부서 팀'(이름이 겹쳐 늘 부서를 붙인다, 12-02). */
    @JsonIgnore
    public String getOrgLabel() {
        if (orgUnitName == null) { return null; }
        return "TEAM".equals(orgLevel) && orgParentName != null ? orgParentName + " " + orgUnitName : orgUnitName;
    }
}
