package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * {@code POST /bidcases/{id}/it-assignees} 본문 — {@code {"emp_no": "4482971"}}.
 * 배정자·역할·시각은 받지 않는다(서버가 Actor·USERS 로 채운다). 모르는 키는 무시한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItAssignIn {

    private String empNo;

    public String getEmpNo() { return empNo; }
    public void setEmpNo(String empNo) { this.empNo = empNo; }
}
