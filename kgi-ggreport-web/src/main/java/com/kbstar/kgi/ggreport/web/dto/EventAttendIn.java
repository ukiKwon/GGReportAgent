package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 대표·본부장 '내 참석' 저장(사용자 12-08) — 칸은 서버가 직위로 정한다. 다른 키(place·memo·attend_ceo 등)는 읽지 않는다(보내도 무시). 전역 SNAKE_CASE.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class EventAttendIn {
    private String attend;     // attend: UNSET / ATTEND / ABSENT / PENDING(대기) (필수)
    private Integer baseRev;   // base_rev: 화면이 본 개정(처음이면 0)

    public String getAttend() { return attend; }
    public void setAttend(String v) { this.attend = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { this.baseRev = v; }
}
