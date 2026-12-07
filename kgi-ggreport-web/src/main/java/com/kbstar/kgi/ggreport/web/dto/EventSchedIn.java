package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 행사 일정 한 건 저장(NEXT 151 ②) — 통째 바꾸기: 보낸 값이 그대로 새 개정이 된다(null = 비움/설정 안 됨). 전역 SNAKE_CASE.
 * 예정 날짜(plan_date)는 받지 않는다 — BID_PREP_PLAN 정본, 기관 상세에서 고친다(보내도 무시). 사람·화면·시각은 서버가 정한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class EventSchedIn {
    private String startTime;          // start_time: HH:mm, null·"" = 비움
    private String place;              // place: 1~100자, null·"" = 비움
    private String attendCeo;          // attend_ceo: UNSET/ATTEND/ABSENT, null = UNSET
    private String attendExecHead;     // attend_exec_head
    private String attendDeptHead;     // attend_dept_head
    private List<String> attendDeptCds; // attend_dept_cds: ATTEND 일 때만 1~10개(dept_options 의 dept_cd)
    private String memo;               // memo: 500자 이하, 줄바꿈 허용
    private Integer baseRev;           // base_rev: 화면이 본 개정(처음이면 0)

    public String getStartTime() { return startTime; }
    public void setStartTime(String v) { this.startTime = v; }
    public String getPlace() { return place; }
    public void setPlace(String v) { this.place = v; }
    public String getAttendCeo() { return attendCeo; }
    public void setAttendCeo(String v) { this.attendCeo = v; }
    public String getAttendExecHead() { return attendExecHead; }
    public void setAttendExecHead(String v) { this.attendExecHead = v; }
    public String getAttendDeptHead() { return attendDeptHead; }
    public void setAttendDeptHead(String v) { this.attendDeptHead = v; }
    public List<String> getAttendDeptCds() { return attendDeptCds; }
    public void setAttendDeptCds(List<String> v) { this.attendDeptCds = v; }
    public String getMemo() { return memo; }
    public void setMemo(String v) { this.memo = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { this.baseRev = v; }
}
