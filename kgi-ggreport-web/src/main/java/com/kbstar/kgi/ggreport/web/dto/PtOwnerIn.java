package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** PT 담당자 추가 {@code {"emp_nos":[…]}} · 빼기 {@code {"emp_no":"…"}}. 추가자·시각은 받지 않는다(서버가 채운다). 모르는 키 무시. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PtOwnerIn {
    private List<String> empNos;
    private String empNo;
    public List<String> getEmpNos() { return empNos; }
    public void setEmpNos(List<String> v) { empNos = v; }
    public String getEmpNo() { return empNo; }
    public void setEmpNo(String v) { empNo = v; }
}
