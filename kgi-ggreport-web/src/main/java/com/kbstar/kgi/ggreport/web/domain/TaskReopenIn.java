package com.kbstar.kgi.ggreport.web.domain;

/** 영업 작업 [승인 취소] 입력(12-08). 사유는 필수 — 검사(500자·제어문자·개인정보)는 서비스가 한다. 사유는 담당자 쪽지에만 실리고 감사에는 남지 않는다. */
public class TaskReopenIn {

    private String reason;

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}
