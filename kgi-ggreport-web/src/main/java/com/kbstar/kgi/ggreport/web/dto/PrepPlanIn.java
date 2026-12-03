package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 단계 날짜(NEXT 129 ①) — 날짜와 화면이 본 개정 번호만 받는다. 종류(TARGET/EVENT)·사람·화면·시각은 서버가 정한다. 모르는 키는 무시. 전역 SNAKE_CASE 에 의존(plan_date·base_rev). */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrepPlanIn {
    private String planDate;   // plan_date: YYYY-MM-DD, null·"" = 지움
    private Integer baseRev;   // base_rev: 화면이 본 그 단계 개정 번호(처음이면 0)

    private Boolean tbd;      // tbd: 개최일 '미정' 체크 — 재무·사업 위원회·이사회 세 단계만(그 밖은 400). true 이면 plan_date 는 비운다

    public Boolean getTbd() { return tbd; }
    public void setTbd(Boolean v) { this.tbd = v; }
    public String getPlanDate() { return planDate; }
    public void setPlanDate(String v) { this.planDate = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { this.baseRev = v; }
}
