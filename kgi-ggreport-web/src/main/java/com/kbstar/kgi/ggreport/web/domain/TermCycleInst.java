package com.kbstar.kgi.ggreport.web.domain;

/** 협약 주기 저장 때 잠그는 기관 참조(ID·기관 자료 TERM). */
public class TermCycleInst {
    private String institutionId; private Integer term;
    public String getInstitutionId() { return institutionId; } public void setInstitutionId(String v) { institutionId = v; }
    public Integer getTerm() { return term; } public void setTerm(Integer v) { term = v; }
}
