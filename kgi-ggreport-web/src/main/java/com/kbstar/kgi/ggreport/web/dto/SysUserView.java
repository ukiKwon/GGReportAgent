package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.kbstar.kgi.ggreport.web.domain.SysUser;

import java.util.ArrayList;
import java.util.List;

/**
 * 사용자 관리 화면용 — {@link SysUser} + 결재라인 해석.
 *
 * <p>{@code approverState}: {@code AUTO_OK}(자동으로 정해짐) · {@code TOP}(최상위) ·
 * {@code NEEDS}(자동 불가 — 지정 필요, 사유는 {@code approverNote}) · {@code MANUAL_OK}(지정됨) ·
 * {@code MANUAL_INVALID}(지정한 결재자가 더는 활성이 아님 — 재지정 필요).
 */
public class SysUserView extends SysUser {

    private String approverMode;
    private String approverName;
    private String approverState;
    private String approverNote;
    private List<Step> chain = new ArrayList<>();

    public static class Step {
        private final String empNo;
        private final String name;
        private final String positionTitle;
        private final String status;

        public Step(String empNo, String name, String positionTitle, String status) {
            this.empNo = empNo;
            this.name = name;
            this.positionTitle = positionTitle;
            this.status = status;
        }

        public String getEmpNo() { return empNo; }
        public String getName() { return name; }
        public String getPositionTitle() { return positionTitle; }
        public String getStatus() { return status; }
    }

    // 조직 개편 U3 — 관리 화면 전용 소속 칸. SysUser 의 org* getter 는 @JsonIgnore 가 상속되므로 다른 속성 이름(…Out)에
    // 명시적 @JsonProperty 로 낸다. 값은 OrgAdminService.decorate 가 채운다(채우지 않으면 null·빈 목록).
    private String orgUnitCdOut;
    private String orgLabelOut;
    private List<String> orgScopeOut = new ArrayList<>();
    private String orgWarningOut;

    @JsonProperty("org_unit_cd") public String getOrgUnitCdOut() { return orgUnitCdOut; }
    public void setOrgUnitCdOut(String v) { this.orgUnitCdOut = v; }
    @JsonProperty("org_label") public String getOrgLabelOut() { return orgLabelOut; }
    public void setOrgLabelOut(String v) { this.orgLabelOut = v; }
    /** 본부장의 열람 부서 코드(DEPT 단위). 그 밖은 빈 목록. */
    @JsonProperty("org_scope") public List<String> getOrgScopeOut() { return orgScopeOut; }
    public void setOrgScopeOut(List<String> v) { this.orgScopeOut = v == null ? new ArrayList<String>() : v; }
    /** ORG_ROLE_MISMATCH · EXEC_SCOPE_EMPTY · null. */
    @JsonProperty("org_warning") public String getOrgWarningOut() { return orgWarningOut; }
    public void setOrgWarningOut(String v) { this.orgWarningOut = v; }

    public String getApproverMode() { return approverMode; }
    public void setApproverMode(String approverMode) { this.approverMode = approverMode; }
    public String getApproverName() { return approverName; }
    public void setApproverName(String approverName) { this.approverName = approverName; }
    public String getApproverState() { return approverState; }
    public void setApproverState(String approverState) { this.approverState = approverState; }
    public String getApproverNote() { return approverNote; }
    public void setApproverNote(String approverNote) { this.approverNote = approverNote; }
    public List<Step> getChain() { return chain; }
    public void setChain(List<Step> chain) { this.chain = chain; }
}
