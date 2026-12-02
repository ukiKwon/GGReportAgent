package com.kbstar.kgi.ggreport.web.domain;

/** 조직 단위 1행({@code ORG_UNIT}, 080) — 그룹·부서·팀. 폐기는 ENABLED=0(삭제 없음). */
public class OrgUnit {

    private String unitCd;
    private String unitName;
    /** GROUP · DEPT · TEAM */
    private String unitLevel;
    private String parentCd;
    /** SALES · IT (GROUP 은 NULL) */
    private String funcCd;
    /** 1 = 옛 기관 워크플로를 맡는 부서. */
    private int workflowOwner;
    private int sortNo;
    private int enabled;

    public String getUnitCd() { return unitCd; }
    public void setUnitCd(String unitCd) { this.unitCd = unitCd; }
    public String getUnitName() { return unitName; }
    public void setUnitName(String unitName) { this.unitName = unitName; }
    public String getUnitLevel() { return unitLevel; }
    public void setUnitLevel(String unitLevel) { this.unitLevel = unitLevel; }
    public String getParentCd() { return parentCd; }
    public void setParentCd(String parentCd) { this.parentCd = parentCd; }
    public String getFuncCd() { return funcCd; }
    public void setFuncCd(String funcCd) { this.funcCd = funcCd; }
    public int getWorkflowOwner() { return workflowOwner; }
    public void setWorkflowOwner(int workflowOwner) { this.workflowOwner = workflowOwner; }
    public int getSortNo() { return sortNo; }
    public void setSortNo(int sortNo) { this.sortNo = sortNo; }
    public int getEnabled() { return enabled; }
    public void setEnabled(int enabled) { this.enabled = enabled; }

    /** 화면 표기 — 이름 그대로(팀은 상위 부서와 함께 쓸 때 호출자가 붙인다). */
    public String getLabel() { return unitName; }
}
