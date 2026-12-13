package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 제안서 사전준비(NEXT 70) API 입력. 상신자·역할·결재자·상태 값은 받지 않는다(서버가 Actor·USERS·BID_PREP 로 정한다) —
 * 모르는 키는 무시한다.
 */
public class PrepIn {

    private PrepIn() {
    }

    /** {@code POST /preps} — 제안 확정. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Confirm {
        private String institutionId;
        private String bidCaseId;   // 선택 — 공고 반입으로 이미 생긴(사전준비 행이 없는) 건에 붙일 때
        // NEXT 125 S3b — 이을 목표 건 번호(INST_BID_TARGET.TARGET_NO). Object 로 받아 서비스가 정수만 허용한다(Jackson 이 1.5 를 1 로 깎지 않게).
        // 스위치(multi-subject) 켜짐이면 필수. 공고명(선택 1~200자)은 건의 TITLE 이 비어 있을 때만 채운다.
        private Object targetNo;
        private String bidTitle;

        public Object getTargetNo() { return targetNo; }
        public void setTargetNo(Object v) { this.targetNo = v; }
        public String getBidTitle() { return bidTitle; }
        public void setBidTitle(String v) { this.bidTitle = v; }
        public String getInstitutionId() { return institutionId; }
        public void setInstitutionId(String v) { this.institutionId = v; }
        public String getBidCaseId() { return bidCaseId; }
        public void setBidCaseId(String v) { this.bidCaseId = v; }
    }

    /**
     * {@code POST /preps/watch} — 관심 기관(♥)에서 제안 확정(NEXT 140 C2b). 기관·공고명만 받는다(♥ 는 서버가 호출자 사번으로 찾는다).
     * bid_case_id·target_no 가 오면 서비스가 400 — 관심 확정은 늘 새 건이다.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WatchConfirm {
        private String institutionId;
        private String bidTitle;
        private String bidCaseId;
        private Object targetNo;

        public String getInstitutionId() { return institutionId; }
        public void setInstitutionId(String v) { this.institutionId = v; }
        public String getBidTitle() { return bidTitle; }
        public void setBidTitle(String v) { this.bidTitle = v; }
        public String getBidCaseId() { return bidCaseId; }
        public void setBidCaseId(String v) { this.bidCaseId = v; }
        public Object getTargetNo() { return targetNo; }
        public void setTargetNo(Object v) { this.targetNo = v; }
    }

    /** {@code POST /bidcases/{id}/prep/assignees/change} — 담당자 변경(더할 사람·뺄 사람·사유). 12-08: 목표 건은 팀장 결재, skip_approval = 시연 결재 건너뛰기(스위치 켜짐만). 관심 건은 즉시. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AssigneeChange {
        private List<String> addEmpNos = new ArrayList<>();
        private List<String> removeEmpNos = new ArrayList<>();
        private String reason;
        private Boolean skipApproval;

        public Boolean getSkipApproval() { return skipApproval; }
        public void setSkipApproval(Boolean v) { this.skipApproval = v; }
        public List<String> getAddEmpNos() { return addEmpNos; }
        public void setAddEmpNos(List<String> v) { this.addEmpNos = v; }
        public List<String> getRemoveEmpNos() { return removeEmpNos; }
        public void setRemoveEmpNos(List<String> v) { this.removeEmpNos = v; }
        public String getReason() { return reason; }
        public void setReason(String v) { this.reason = v; }
    }

    /** 확정 취소·중단 — 사유 필수. 중단만: stop_kind(선택, 화면이 본 단추 종류)·end_reason_cd(SUBMIT_END 필수). 확정 취소는 두 칸을 무시한다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Reason {
        private String reason;
        private String stopKind;
        private String endReasonCd;

        public String getReason() { return reason; }
        public void setReason(String v) { this.reason = v; }
        public String getStopKind() { return stopKind; }
        public void setStopKind(String v) { this.stopKind = v; }
        public String getEndReasonCd() { return endReasonCd; }
        public void setEndReasonCd(String v) { this.endReasonCd = v; }
    }

    /** {@code PUT /bidcases/{id}/prep/tasks/T3/confirmed-file} — 확정본으로 지정할 첨부 번호(025). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Attach {
        private Long attachId;

        public Long getAttachId() { return attachId; }
        public void setAttachId(Long v) { this.attachId = v; }
    }

    /** {@code POST /bidcases/{id}/prep/open-requests} — 개설 신청(담당자 지명 1~10명). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Open {
        private List<String> empNos = new ArrayList<>();
        private String comment;

        public List<String> getEmpNos() { return empNos; }
        public void setEmpNos(List<String> v) { this.empNos = v; }
        public String getComment() { return comment; }
        public void setComment(String v) { this.comment = v; }
        private String approverEmpNo;   // approver_emp_no — 화면이 보여 준 승인할 팀장(선택). 서버가 정한 사람과 다르면 400(Q-2026-11-20-01)
        public String getApproverEmpNo() { return approverEmpNo; }
        public void setApproverEmpNo(String v) { this.approverEmpNo = v; }
    }

    /** {@code POST /bidcases/{id}/prep/nobid-ack} — 입찰 없음 알림 [계속 작성]. 화면이 본 회차·판정 번호(최신 확인용)만 받는다. 저장 값은 서버가 다시 읽는다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class NobidAck {
        private Integer roundSeq;
        private Integer revNo;

        public Integer getRoundSeq() { return roundSeq; }
        public void setRoundSeq(Integer v) { this.roundSeq = v; }
        public Integer getRevNo() { return revNo; }
        public void setRevNo(Integer v) { this.revNo = v; }
    }

    // ── 11단계 제출서류(NEXT 133) — 전역 SNAKE_CASE(kind_cd·base_rev·item_ids·attach_id). 부수(copies)는 Object 로 받아 서비스가 정수만 허용한다
    //    (Jackson 이 3.5 를 3 으로 깎지 않게). 작성자·사번·상태·시각은 받지 않는다(서버가 정한다).

    /** {@code POST …/prep/submit-docs/items} — 서류 이름 여러 줄(줄바꿈으로 나눔) + 같은 구분·부수·비고. 해당 없음(NA)이면 na_reason_cd 필수(076). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DocAdd {
        private String lines;
        private String kindCd;
        private Object copies;
        private String memo;
        private String naReasonCd;   // 076 — kind_cd=NA 이면 필수(PREP_DOC_NA_REASON 코드), 아니면 비우거나 보내지 않는다
        private String copiesText;   // 083 — 부수 원문(100자). 보내면 copies 정수는 쓰지 않는다
        private String groupName;    // 083 — 묶음 이름(100자)
        public String getNaReasonCd() { return naReasonCd; }
        public void setNaReasonCd(String v) { this.naReasonCd = v; }
        public String getCopiesText() { return copiesText; }
        public void setCopiesText(String v) { this.copiesText = v; }
        public String getGroupName() { return groupName; }
        public void setGroupName(String v) { this.groupName = v; }

        public String getLines() { return lines; }
        public void setLines(String v) { this.lines = v; }
        public String getKindCd() { return kindCd; }
        public void setKindCd(String v) { this.kindCd = v; }
        public Object getCopies() { return copies; }
        public void setCopies(Object v) { this.copies = v; }
        public String getMemo() { return memo; }
        public void setMemo(String v) { this.memo = v; }
    }

    /** {@code PUT …/prep/submit-docs/items/{itemId}} — 이름·구분·부수·비고·위치(1..N) 수정. baseRev 는 화면이 본 항목 판 번호. 해당 없음(NA)이면 na_reason_cd 필수(076). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DocEdit {
        private Integer baseRev;
        private String name;
        private String kindCd;
        private Object copies;
        private String memo;
        private Integer position;
        private String naReasonCd;   // 076 — kind_cd=NA 이면 필수(PREP_DOC_NA_REASON 코드), 아니면 비우거나 보내지 않는다
        private String copiesText;   // 083 — 부수 원문(100자). 보내면 copies 정수는 쓰지 않는다(묶음·서식은 이 창에서 바꾸지 않는다)
        public String getNaReasonCd() { return naReasonCd; }
        public void setNaReasonCd(String v) { this.naReasonCd = v; }
        public String getCopiesText() { return copiesText; }
        public void setCopiesText(String v) { this.copiesText = v; }

        public Integer getBaseRev() { return baseRev; }
        public void setBaseRev(Integer v) { this.baseRev = v; }
        public String getName() { return name; }
        public void setName(String v) { this.name = v; }
        public String getKindCd() { return kindCd; }
        public void setKindCd(String v) { this.kindCd = v; }
        public Object getCopies() { return copies; }
        public void setCopies(Object v) { this.copies = v; }
        public String getMemo() { return memo; }
        public void setMemo(String v) { this.memo = v; }
        public Integer getPosition() { return position; }
        public void setPosition(Integer v) { this.position = v; }
    }

    /** {@code POST …/prep/submit-docs/items/{itemId}/unuse|restore} — 미사용으로·되돌리기 본문(대상 항목의 판 번호). 예전 삭제 본문 이름을 그대로 쓴다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DocDelete {
        private Integer baseRev;

        public Integer getBaseRev() { return baseRev; }
        public void setBaseRev(Integer v) { this.baseRev = v; }
    }

    /**
     * {@code POST …/prep/submit-docs/import} — trigger SELECTED(후보 보기에서 고른 것만 반영) | AUTO(받아도 읽지도 넣지도 않는다 — 옛 화면 호환, 12-12 자동 가져오기 중단).
     * base_run_id = 화면이 본 import.base_run_id(정수 ≥ 0). Object 로 받아 서비스가 정수만 허용한다("1" 문자열은 400).
     * SELECTED 는 attach_id·list_key·candidates(cand_no 정수 배열)를 함께 보낸다 — 서류 이름은 받지 않는다(모르는 키 무시). 정수 검증은 서비스(Object 로 받음).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DocImport {
        private String trigger;
        private Object baseRunId;
        private Object attachId;
        private String listKey;
        private List<Object> candidates;

        public Object getAttachId() { return attachId; }
        public void setAttachId(Object v) { this.attachId = v; }
        public String getListKey() { return listKey; }
        public void setListKey(String v) { this.listKey = v; }
        public List<Object> getCandidates() { return candidates; }
        public void setCandidates(List<Object> v) { this.candidates = v; }

        public String getTrigger() { return trigger; }
        public void setTrigger(String v) { this.trigger = v; }
        public Object getBaseRunId() { return baseRunId; }
        public void setBaseRunId(Object v) { this.baseRunId = v; }
    }

    /** {@code PUT …/prep/submit-docs/items/{itemId}/check} — 준비됨 체크·해제(사용자 11-29). checked 는 Object 로 받아 서비스가 JSON 불리언만 허용한다("true"·1 은 400). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DocCheck {
        private Integer baseRev;
        private Object checked;

        public Integer getBaseRev() { return baseRev; }
        public void setBaseRev(Integer v) { this.baseRev = v; }
        public Object getChecked() { return checked; }
        public void setChecked(Object v) { this.checked = v; }
    }

    /** {@code POST …/prep/proposal-submit} — 제안서 [제출]. skip_approval 은 시연 스위치 켜짐일 때만(꺼짐이면 403 APPROVAL_SKIP_OFF). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SubmitReq {
        private Boolean skipApproval;

        public Boolean getSkipApproval() { return skipApproval; }
        public void setSkipApproval(Boolean v) { this.skipApproval = v; }
    }

    /** {@code PUT …/prep/proposal-submit/submitted-on} — 기관 제출일(yyyy-MM-dd, 오늘 이후 불가) + base_rev. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SubmitDate {
        private String submittedOn;
        private Integer baseRev;

        public String getSubmittedOn() { return submittedOn; }
        public void setSubmittedOn(String v) { this.submittedOn = v; }
        public Integer getBaseRev() { return baseRev; }
        public void setBaseRev(Integer v) { this.baseRev = v; }
    }

    /** {@code POST …/prep/proposal-submit/reopen} — 확정 취소. section_cd = 누른 구간(PREP|PROPOSAL, 기록용 — 해제는 두 구간 함께), reason 1~200자, skip_approval 은 시연 스위치 켜짐일 때만. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ReopenReq {
        private String sectionCd;
        private String reason;
        private Boolean skipApproval;

        public String getSectionCd() { return sectionCd; }
        public void setSectionCd(String v) { this.sectionCd = v; }
        public String getReason() { return reason; }
        public void setReason(String v) { this.reason = v; }
        public Boolean getSkipApproval() { return skipApproval; }
        public void setSkipApproval(Boolean v) { this.skipApproval = v; }
    }
}
