package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 단계 개최 여부(NEXT 143 단계 3a) — 고른 값과 화면이 본 개정 번호만 받는다. 사람·화면·시각은 서버가 정한다. 모르는 키는 무시. 전역 SNAKE_CASE 에 의존(hold_cd·base_rev). */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrepStageIn {
    private String holdCd;     // hold_cd: TARGET | NON_TARGET | UNKNOWN
    private Integer baseRev;   // base_rev: 화면이 본 그 단계의 개정 번호(기록이 없으면 0)

    // 단계 4 — mat-check(material_id·snap_no)·위원회 result(result_cd·agenda_no·meeting_date·plan_base_rev). done 은 base_rev 만.
    private Long materialId;      // material_id
    private Integer snapNo;       // snap_no
    private String resultCd;      // result_cd: PASSED | REJECTED | 빈 값(결과 지움)
    private String agendaNo;      // agenda_no
    private String meetingDate;   // meeting_date(yyyy-MM-dd, 선택 — 없으면 plan 개최일)
    private Integer planBaseRev;  // plan_base_rev
    // NEXT 145 3b — approval: choice(APPROVED|NON_TARGET|UNKNOWN)·approved_on(yyyy-MM-dd, APPROVED 일 때만)·base_rev
    private String choice;        // choice
    private String approvedOn;    // approved_on
    private String consultationCd;

    public String getChoice() { return choice; }
    public void setChoice(String v) { this.choice = v; }
    public String getConsultationCd() { return consultationCd; }
    public void setConsultationCd(String v) { consultationCd = v; }
    public String getApprovedOn() { return approvedOn; }
    public void setApprovedOn(String v) { this.approvedOn = v; }

    public Long getMaterialId() { return materialId; }
    public void setMaterialId(Long v) { this.materialId = v; }
    public Integer getSnapNo() { return snapNo; }
    public void setSnapNo(Integer v) { this.snapNo = v; }
    public String getResultCd() { return resultCd; }
    public void setResultCd(String v) { this.resultCd = v; }
    public String getAgendaNo() { return agendaNo; }
    public void setAgendaNo(String v) { this.agendaNo = v; }
    public String getMeetingDate() { return meetingDate; }
    public void setMeetingDate(String v) { this.meetingDate = v; }
    public Integer getPlanBaseRev() { return planBaseRev; }
    public void setPlanBaseRev(Integer v) { this.planBaseRev = v; }

    public String getHoldCd() { return holdCd; }
    public void setHoldCd(String v) { this.holdCd = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { this.baseRev = v; }
}
