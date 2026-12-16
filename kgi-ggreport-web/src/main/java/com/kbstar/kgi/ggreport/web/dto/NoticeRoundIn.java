package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 공고 상태 기록 저장 본문. 처리자 칸은 일부러 없다 — 서버가 Actor 로 채운다(본문에 와도 무시). */
public class NoticeRoundIn {

    @JsonProperty("round_seq")
    private Integer roundSeq;      // 화면이 본 열린 회차(없으면 null)
    @JsonProperty("base_rev_no")
    private Integer baseRevNo;     // 화면이 본 최신 REV(없으면 0)
    @JsonProperty("status_cd")
    private String statusCd;
    private String opinion;
    @JsonProperty("next_check_date")   // NEXT 171 — 더 쓰지 않는다. 옛 화면 캐시가 보내도 400 이 나지 않게 받기만 하고 무시한다.
    private String nextCheckDate;
    private Snapshot snapshot;
    @JsonProperty("notice_period")   // 12-16 — 없으면(null) 직전 기록 값을 잇는다(옛 화면). 있으면 그 값이 전체 값이다({} = 지움, 일부 키만 = 빠진 키는 지움)
    private Period noticePeriod;

    public Period getNoticePeriod() { return noticePeriod; }
    public void setNoticePeriod(Period v) { this.noticePeriod = v; }

    public Integer getRoundSeq() { return roundSeq; }
    public void setRoundSeq(Integer v) { this.roundSeq = v; }

    public Integer getBaseRevNo() { return baseRevNo; }
    public void setBaseRevNo(Integer v) { this.baseRevNo = v; }

    public String getStatusCd() { return statusCd; }
    public void setStatusCd(String v) { this.statusCd = v; }

    public String getOpinion() { return opinion; }
    public void setOpinion(String v) { this.opinion = v; }

    public String getNextCheckDate() { return nextCheckDate; }
    public void setNextCheckDate(String v) { this.nextCheckDate = v; }

    public Snapshot getSnapshot() { return snapshot; }
    public void setSnapshot(Snapshot v) { this.snapshot = v; }

    /** 공고 기간 — 시작 = 공고 게시일(또는 공고 예정일), 마감 = 제안서 접수 마감일(사용자 12-16). 각 날짜 또는 미정(*_tbd=true, 날짜는 비움), 둘 다 비우면 입력 없음. */
    public static class Period {
        @JsonProperty("start_date")
        private String startDate;
        @JsonProperty("start_tbd")
        private Boolean startTbd;
        @JsonProperty("end_date")
        private String endDate;
        @JsonProperty("end_tbd")
        private Boolean endTbd;

        public String getStartDate() { return startDate; }
        public void setStartDate(String v) { this.startDate = v; }

        public Boolean getStartTbd() { return startTbd; }
        public void setStartTbd(Boolean v) { this.startTbd = v; }

        public String getEndDate() { return endDate; }
        public void setEndDate(String v) { this.endDate = v; }

        public Boolean getEndTbd() { return endTbd; }
        public void setEndTbd(Boolean v) { this.endTbd = v; }
    }

    /** 저장 때 화면이 계산한 값(참고용). due_basis = notice|cycle|expiry(logic.effectiveBid), auto_kind = before|receiving|deadline_unknown|deadline_passed|overdue. */
    public static class Snapshot {
        @JsonProperty("due_date")
        private String dueDate;
        @JsonProperty("due_basis")
        private String dueBasis;
        @JsonProperty("due_confirmed")
        private Boolean dueConfirmed;
        @JsonProperty("auto_kind")
        private String autoKind;
        @JsonProperty("auto_days")
        private Integer autoDays;

        public String getDueDate() { return dueDate; }
        public void setDueDate(String v) { this.dueDate = v; }

        public String getDueBasis() { return dueBasis; }
        public void setDueBasis(String v) { this.dueBasis = v; }

        public Boolean getDueConfirmed() { return dueConfirmed; }
        public void setDueConfirmed(Boolean v) { this.dueConfirmed = v; }

        public String getAutoKind() { return autoKind; }
        public void setAutoKind(String v) { this.autoKind = v; }

        public Integer getAutoDays() { return autoDays; }
        public void setAutoDays(Integer v) { this.autoDays = v; }
    }
}
