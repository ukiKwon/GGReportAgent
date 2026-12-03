package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_DOC_ITEM 한 행(069) — 11단계 제출서류 항목. 삭제는 VALID_YN=0(행을 지우지 않는다). 체크 칸은 075, 해당 없음 사유 칸은 076. */
public class BidPrepDocItem {

    private Long itemId;
    private String bidCaseId;
    private int sortNo;
    private String docName;
    private String kindCd;
    private Integer copies;
    private String memo;
    private String srcCd = "MANUAL";
    private String srcNote;
    private int validYn = 1;
    private int revNo = 1;
    private String createdBy;
    private String createdAt;
    private int createdVerified;
    private String updatedBy;
    private String updatedAt;
    private int updatedVerified;
    private String deletedBy;
    private String deletedAt;
    private int checkedYn;          // 075 — 1 = 준비됨 체크
    private String checkedBy;       // 마지막으로 체크 상태를 바꾼 사람(해제 포함)
    private String checkedAt;
    private int checkedVerified;    // 0 = 사번 자기신고
    private String naReasonCd;      // 076 — KIND_CD=NA 일 때 COMMON_CODE(PREP_DOC_NA_REASON). 그 밖은 NULL. 076 이전 NA 행은 NULL(사유 미입력)

    // 083 — 공고에서 가져오기(NEXT 133 2차). 수기 항목은 모두 NULL(부수는 COPIES 정수).
    private String copiesText;      // 부수 원문('전체본 및 요약본 각 12부, USB 1부'). 있으면 COPIES 는 NULL
    private String formNote;        // 서식('붙임 4호')
    private String groupName;       // 묶음 이름
    private Long srcAttachId;       // 출처 공고 첨부
    private Integer srcPage;        // pdf 쪽(그 밖 NULL)
    private Integer srcLine;        // 원문 줄 번호
    private Long srcRunId;          // 가져오기 번호(BID_PREP_DOC_IMPORT.RUN_ID)

    // 084 — 미사용(NEXT 133 2차). 1 = 미사용 서류(VALID_YN 은 그대로 1, 집계·n/m 에서만 뺀다)
    private int unusedYn;
    private String unusedBy;
    private String unusedAt;
    private int unusedVerified;

    public int getUnusedYn() { return unusedYn; }
    public void setUnusedYn(int v) { this.unusedYn = v; }
    public String getUnusedBy() { return unusedBy; }
    public void setUnusedBy(String v) { this.unusedBy = v; }
    public String getUnusedAt() { return unusedAt; }
    public void setUnusedAt(String v) { this.unusedAt = v; }
    public int getUnusedVerified() { return unusedVerified; }
    public void setUnusedVerified(int v) { this.unusedVerified = v; }

    public String getCopiesText() { return copiesText; }
    public void setCopiesText(String v) { this.copiesText = v; }
    public String getFormNote() { return formNote; }
    public void setFormNote(String v) { this.formNote = v; }
    public String getGroupName() { return groupName; }
    public void setGroupName(String v) { this.groupName = v; }
    public Long getSrcAttachId() { return srcAttachId; }
    public void setSrcAttachId(Long v) { this.srcAttachId = v; }
    public Integer getSrcPage() { return srcPage; }
    public void setSrcPage(Integer v) { this.srcPage = v; }
    public Integer getSrcLine() { return srcLine; }
    public void setSrcLine(Integer v) { this.srcLine = v; }
    public Long getSrcRunId() { return srcRunId; }
    public void setSrcRunId(Long v) { this.srcRunId = v; }

    public String getNaReasonCd() { return naReasonCd; }
    public void setNaReasonCd(String v) { this.naReasonCd = v; }

    public int getCheckedYn() { return checkedYn; }
    public void setCheckedYn(int v) { this.checkedYn = v; }
    public String getCheckedBy() { return checkedBy; }
    public void setCheckedBy(String v) { this.checkedBy = v; }
    public String getCheckedAt() { return checkedAt; }
    public void setCheckedAt(String v) { this.checkedAt = v; }
    public int getCheckedVerified() { return checkedVerified; }
    public void setCheckedVerified(int v) { this.checkedVerified = v; }

    public Long getItemId() { return itemId; }
    public void setItemId(Long v) { this.itemId = v; }
    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public int getSortNo() { return sortNo; }
    public void setSortNo(int v) { this.sortNo = v; }
    public String getDocName() { return docName; }
    public void setDocName(String v) { this.docName = v; }
    public String getKindCd() { return kindCd; }
    public void setKindCd(String v) { this.kindCd = v; }
    public Integer getCopies() { return copies; }
    public void setCopies(Integer v) { this.copies = v; }
    public String getMemo() { return memo; }
    public void setMemo(String v) { this.memo = v; }
    public String getSrcCd() { return srcCd; }
    public void setSrcCd(String v) { this.srcCd = v; }
    public String getSrcNote() { return srcNote; }
    public void setSrcNote(String v) { this.srcNote = v; }
    public int getValidYn() { return validYn; }
    public void setValidYn(int v) { this.validYn = v; }
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { this.revNo = v; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String v) { this.createdBy = v; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String v) { this.createdAt = v; }
    public int getCreatedVerified() { return createdVerified; }
    public void setCreatedVerified(int v) { this.createdVerified = v; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String v) { this.updatedBy = v; }
    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String v) { this.updatedAt = v; }
    public int getUpdatedVerified() { return updatedVerified; }
    public void setUpdatedVerified(int v) { this.updatedVerified = v; }
    public String getDeletedBy() { return deletedBy; }
    public void setDeletedBy(String v) { this.deletedBy = v; }
    public String getDeletedAt() { return deletedAt; }
    public void setDeletedAt(String v) { this.deletedAt = v; }
}
