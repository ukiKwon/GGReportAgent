package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 단계 개최 여부(NEXT 143 단계 3a) — 고른 값과 화면이 본 개정 번호만 받는다. 사람·화면·시각은 서버가 정한다. 모르는 키는 무시. 전역 SNAKE_CASE 에 의존(hold_cd·base_rev). */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrepStageIn {
    private String holdCd;     // hold_cd: TARGET | NON_TARGET | UNKNOWN
    private Integer baseRev;   // base_rev: 화면이 본 그 단계의 개정 번호(기록이 없으면 0)

    public String getHoldCd() { return holdCd; }
    public void setHoldCd(String v) { this.holdCd = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { this.baseRev = v; }
}
