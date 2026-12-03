package com.kbstar.kgi.ggreport.web.domain;

/** BID_PREP_DOC_IMPORT 한 행(083) — 제출서류 '공고에서 가져오기' 1회. 고치지 않는다(INSERT 만). RUN_BY 는 응답에 싣지 않는다. */
public class BidPrepDocImport {

    private Long runId;
    private String bidCaseId;
    private String triggerCd;      // AUTO | MANUAL
    private String resultCd;       // OK · NO_NOTICE · PII_UNCHECKED · NO_TEXT_PDF · NO_SECTION · READ_FAILED
    private Long attachId;
    private Long noticeMaxId;
    private int filesTried;
    private int addedCnt;
    private int skipSameCnt;
    private int skipLimitCnt;
    private int noteCnt;
    private String runBy;
    private String runAt;
    private int runVerified;       // 0 = 사번 자기신고

    public Long getRunId() { return runId; }
    public void setRunId(Long v) { this.runId = v; }
    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public String getTriggerCd() { return triggerCd; }
    public void setTriggerCd(String v) { this.triggerCd = v; }
    public String getResultCd() { return resultCd; }
    public void setResultCd(String v) { this.resultCd = v; }
    public Long getAttachId() { return attachId; }
    public void setAttachId(Long v) { this.attachId = v; }
    public Long getNoticeMaxId() { return noticeMaxId; }
    public void setNoticeMaxId(Long v) { this.noticeMaxId = v; }
    public int getFilesTried() { return filesTried; }
    public void setFilesTried(int v) { this.filesTried = v; }
    public int getAddedCnt() { return addedCnt; }
    public void setAddedCnt(int v) { this.addedCnt = v; }
    public int getSkipSameCnt() { return skipSameCnt; }
    public void setSkipSameCnt(int v) { this.skipSameCnt = v; }
    public int getSkipLimitCnt() { return skipLimitCnt; }
    public void setSkipLimitCnt(int v) { this.skipLimitCnt = v; }
    public int getNoteCnt() { return noteCnt; }
    public void setNoteCnt(int v) { this.noteCnt = v; }
    public String getRunBy() { return runBy; }
    public void setRunBy(String v) { this.runBy = v; }
    public String getRunAt() { return runAt; }
    public void setRunAt(String v) { this.runAt = v; }
    public int getRunVerified() { return runVerified; }
    public void setRunVerified(int v) { this.runVerified = v; }
}
