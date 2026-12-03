package com.kbstar.kgi.ggreport.web.dto;

import java.util.List;

/**
 * 소속 저장 입력(PUT /sysadmin/users/{emp}/org, 조직 개편 U3). 전역 SNAKE_CASE 에 의존한다(org_unit_cd·scope_unit_cds).
 * org_unit_cd 가 비어 있으면 소속을 비운다. scope_unit_cds 가 null(키 없음)이면 열람 부서는 그대로, 목록이면 그 목록으로 바꾼다.
 */
public class OrgIn {

    private String orgUnitCd;
    private List<String> scopeUnitCds;

    public String getOrgUnitCd() { return orgUnitCd; }
    public void setOrgUnitCd(String orgUnitCd) { this.orgUnitCd = orgUnitCd; }
    public List<String> getScopeUnitCds() { return scopeUnitCds; }
    public void setScopeUnitCds(List<String> scopeUnitCds) { this.scopeUnitCds = scopeUnitCds; }
}
