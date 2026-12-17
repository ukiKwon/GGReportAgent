package com.kbstar.kgi.ggreport.web.dto;

/** 작업함 목록 표의 질의 결과 행들 — 응답 DTO 가 아니다(TaskBoardService 가 snake_case Map 으로 바꿔 내보낸다). */
public final class TaskBoardFacts {
    private TaskBoardFacts() { }

    public static class Row {
        private String taskId, team, status, bidCaseId, institutionId, institutionName, institutionType, bidDate, scheduleConfidence;
        private int stage, isMine, goalCase; private long seqNo;
        public String getTaskId() { return taskId; } public void setTaskId(String v) { taskId = v; }
        public String getTeam() { return team; } public void setTeam(String v) { team = v; }
        public String getStatus() { return status; } public void setStatus(String v) { status = v; }
        public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
        public String getInstitutionId() { return institutionId; } public void setInstitutionId(String v) { institutionId = v; }
        public String getInstitutionName() { return institutionName; } public void setInstitutionName(String v) { institutionName = v; }
        public String getInstitutionType(){return institutionType;} public void setInstitutionType(String v){institutionType=v;}
        public String getBidDate() { return bidDate; } public void setBidDate(String v) { bidDate = v; }
        public String getScheduleConfidence() { return scheduleConfidence; } public void setScheduleConfidence(String v) { scheduleConfidence = v; }
        private String bidSubjectCd;
        public String getBidSubjectCd() { return bidSubjectCd; } public void setBidSubjectCd(String v) { bidSubjectCd = v; }
        public int getStage() { return stage; } public void setStage(int v) { stage = v; }
        public int getIsMine() { return isMine; } public void setIsMine(int v) { isMine = v; }
        /** 1 = 목표 건 또는 사전준비 행 없음, 0 = 관심(비GOAL) 건 — 우리 팀 범위에서 빠진다(WatchGate 와 같은 fail-closed). */
        public int getGoalCase() { return goalCase; } public void setGoalCase(int v) { goalCase = v; }
        /** 1 = 사전준비 행이 있고 ORIGIN_CD='GOAL'(새 흐름), 0 = 옛 흐름(행 없음)·관심 건. */
        private int prepGoal;
        public int getPrepGoal() { return prepGoal; } public void setPrepGoal(int v) { prepGoal = v; }
        /** 사전준비 행의 상태(없으면 null) — 12-16 기록 마감을 진행 중 건에만 붙이는 판정(SubmitDue.recordFor). */
        private String prepStateCd;
        public String getPrepStateCd() { return prepStateCd; } public void setPrepStateCd(String v) { prepStateCd = v; }
        public long getSeqNo() { return seqNo; } public void setSeqNo(long v) { seqNo = v; }
    }

    public static class DeptTask {
        private String taskId, bidCaseId, team, status, assignee, approver, finalApprover, lastDecisionCd, lastDecidedBy, lastDecidedAt;
        public String getTaskId() { return taskId; } public void setTaskId(String v) { taskId = v; }
        public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
        public String getTeam() { return team; } public void setTeam(String v) { team = v; }
        public String getStatus() { return status; } public void setStatus(String v) { status = v; }
        public String getAssignee() { return assignee; } public void setAssignee(String v) { assignee = v; }
        public String getApprover() { return approver; } public void setApprover(String v) { approver = v; }
        public String getFinalApprover() { return finalApprover; } public void setFinalApprover(String v) { finalApprover = v; }
        public String getLastDecisionCd() { return lastDecisionCd; } public void setLastDecisionCd(String v) { lastDecisionCd = v; }
        public String getLastDecidedBy() { return lastDecidedBy; } public void setLastDecidedBy(String v) { lastDecidedBy = v; }
        public String getLastDecidedAt() { return lastDecidedAt; } public void setLastDecidedAt(String v) { lastDecidedAt = v; }
    }

    public static class Member {
        private String bidCaseId, kindCd, empNo, assignedAt;
        public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
        public String getKindCd() { return kindCd == null ? null : kindCd.trim(); } public void setKindCd(String v) { kindCd = v; }
        public String getEmpNo() { return empNo; } public void setEmpNo(String v) { empNo = v; }
        public String getAssignedAt() { return assignedAt; } public void setAssignedAt(String v) { assignedAt = v; }
    }

    public static class Round {
        private String taskId, bidCaseId, openedAt, closedAt, closeCd, closedBy; private int roundNo;
        public String getTaskId() { return taskId; } public void setTaskId(String v) { taskId = v; }
        public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
        public String getOpenedAt() { return openedAt; } public void setOpenedAt(String v) { openedAt = v; }
        public String getClosedAt() { return closedAt; } public void setClosedAt(String v) { closedAt = v; }
        public String getCloseCd() { return closeCd; } public void setCloseCd(String v) { closeCd = v; }
        public String getClosedBy() { return closedBy; } public void setClosedBy(String v) { closedBy = v; }
        public int getRoundNo() { return roundNo; } public void setRoundNo(int v) { roundNo = v; }
    }

    public static class Recip {
        private String taskId, empNo;
        public String getTaskId() { return taskId; } public void setTaskId(String v) { taskId = v; }
        public String getEmpNo() { return empNo; } public void setEmpNo(String v) { empNo = v; }
    }

    public static class FinalFact {
        private String bidCaseId, eventCd, actorEmpNo, loggedAt, reqStatus, pendingApprover; private Integer stepNo;
        public String getBidCaseId() { return bidCaseId; } public void setBidCaseId(String v) { bidCaseId = v; }
        public String getEventCd() { return eventCd; } public void setEventCd(String v) { eventCd = v; }
        public String getActorEmpNo() { return actorEmpNo; } public void setActorEmpNo(String v) { actorEmpNo = v; }
        public String getLoggedAt() { return loggedAt; } public void setLoggedAt(String v) { loggedAt = v; }
        public String getReqStatus() { return reqStatus; } public void setReqStatus(String v) { reqStatus = v; }
        public String getPendingApprover() { return pendingApprover; } public void setPendingApprover(String v) { pendingApprover = v; }
        public Integer getStepNo() { return stepNo; } public void setStepNo(Integer v) { stepNo = v; }
    }
}
