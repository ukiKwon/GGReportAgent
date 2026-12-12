package com.kbstar.kgi.ggreport.web.service;

/**
 * 공고(NOTICE) 첨부가 저장됐고 개인정보 검사를 통과했다는 알림(12-12) — 커밋 뒤 PrepSubmitImportService 가 받아 제출서류 후보를 미리 읽어 둔다.
 * 건 번호·첨부 번호만 담는다(파일 이름·본문 없음).
 */
public final class NoticeStored {
    private final String bidCaseId;
    private final Long attachId;

    public NoticeStored(String bidCaseId, Long attachId) {
        this.bidCaseId = bidCaseId;
        this.attachId = attachId;
    }

    public String getBidCaseId() { return bidCaseId; }
    public Long getAttachId() { return attachId; }
}
