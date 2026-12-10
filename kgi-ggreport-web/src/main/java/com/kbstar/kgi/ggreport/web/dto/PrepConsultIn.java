package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 협의대상 한 건 저장. 사번·감사 값은 요청에서 받지 않는다. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrepConsultIn {
    private String consultTargetCd, deptMemo;
    private Integer baseRev;

    public String getConsultTargetCd() { return consultTargetCd; }
    public void setConsultTargetCd(String v) { consultTargetCd = v; }
    public String getDeptMemo() { return deptMemo; }
    public void setDeptMemo(String v) { deptMemo = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { baseRev = v; }
}
