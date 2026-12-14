package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 행사 일정 한 건 저장(NEXT 151 ②) — 통째 바꾸기: 보낸 값이 그대로 새 개정이 된다(null = 비움/설정 안 됨). 전역 SNAKE_CASE.
 * 예정 날짜는 plan_base_rev 를 보낼 때만 바꾼다(정본 BID_PREP_PLAN — 기관 상세 plan-dates 와 같은 개정). plan_base_rev 가 없으면 plan_date·tbd 는 무시(옛 화면 호환).
 * plan_base_rev 를 보내면 plan_date 가 있거나 tbd=true 여야 한다(날짜 지우기는 이 화면에서 불가 — 400 DATE_REQUIRED). 사람·화면·시각은 서버가 정한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class EventSchedIn {
    private String startTime;          // start_time: HH:mm, null·"" = 비움
    private String place;              // place: 1~100자, null·"" = 비움
    private String attendCeo;          // attend_ceo: UNSET/ATTEND/ABSENT/PENDING(대기), null = UNSET (아래 두 칸도 같은 값)
    private String attendExecHead;     // attend_exec_head
    private String attendDeptHead;     // attend_dept_head
    private List<String> attendDeptCds; // attend_dept_cds: ATTEND 일 때만 1~10개(dept_options 의 dept_cd)
    private String memo;               // memo: 500자 이하, 줄바꿈 허용
    private Integer baseRev;           // base_rev: 화면이 본 개정(처음이면 0)
    private String planDate;           // plan_date: yyyy-MM-dd (plan_base_rev 있을 때만, 비우면 DATE_REQUIRED — tbd 가 아니면)
    private Boolean tbd;               // tbd: 미정 — 위원회 2·이사회만 (plan_base_rev 있을 때만)
    private Integer planBaseRev;       // plan_base_rev: 화면이 본 plan 개정(없으면 0). null = 날짜를 건드리지 않음

    public static final int UNKNOWN_KEYS_MAX = 50;
    private final Set<String> unknownKeys = new LinkedHashSet<>();   // 모르는 키 이름만(날짜 오입력 감지용, 값은 보관하지 않는다)
    private boolean unknownOverflow;                                  // 상한 초과 — 검증에서 400

    @JsonAnySetter
    public void putUnknown(String key, Object value) {
        if (key == null) { return; }
        if (unknownKeys.size() >= UNKNOWN_KEYS_MAX && !unknownKeys.contains(key)) { unknownOverflow = true; return; }
        unknownKeys.add(key);
    }
    @JsonIgnore
    public Set<String> getUnknownKeys() { return unknownKeys; }
    @JsonIgnore
    public boolean isUnknownOverflow() { return unknownOverflow; }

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
    public String getPlanDate() { return planDate; }
    public void setPlanDate(String v) { this.planDate = v; }
    public Boolean getTbd() { return tbd; }
    public void setTbd(Boolean v) { this.tbd = v; }
    public Integer getPlanBaseRev() { return planBaseRev; }
    public void setPlanBaseRev(Integer v) { this.planBaseRev = v; }
}
