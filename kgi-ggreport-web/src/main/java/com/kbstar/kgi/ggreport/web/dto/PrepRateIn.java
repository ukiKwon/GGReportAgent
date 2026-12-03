package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 제시 금리 승인(RATE_PRE, NEXT 145) — 고른 값·승인일·화면이 본 개정 번호만 받는다. 사람·화면·시각은 서버가 정한다. 모르는 키는 무시. 전역 SNAKE_CASE 에 의존(approved_on·base_rev). */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrepRateIn {
    private String choice;       // choice: APPROVED | NON_TARGET | UNKNOWN (대소문자 구분 — 소문자는 400)
    private String approvedOn;   // approved_on: yyyy-MM-dd — APPROVED 일 때만(필수), 그 밖에는 없어야 한다
    private Integer baseRev;     // base_rev: 화면이 본 RATE_PRE 개정 번호(기록이 없으면 0)

    public String getChoice() { return choice; }
    public void setChoice(String v) { this.choice = v; }
    public String getApprovedOn() { return approvedOn; }
    public void setApprovedOn(String v) { this.approvedOn = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { this.baseRev = v; }
}
