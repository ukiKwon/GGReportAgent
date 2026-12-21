package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidTarget;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.BidPrepLogView;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * PREP_TASK_DEF · BID_PREP · BID_PREP_TASK · BID_PREP_LOG · BID_PREP_ACT (024) · BID_PREP_ATTACH (025).
 * 상태 전이는 전부 조건부 UPDATE 다 — 0행이면 그 사이 다른 처리가 먼저 끝난 것이다(서비스가 409 STATE_CHANGED).
 */
@Mapper
public interface PrepMapper {

    // ── 건 ──────────────────────────────────────────────────────────────

    BidPrep selectPrep(@Param("bidCaseId") String bidCaseId);

    /** 목록용 — 기관명·상태명을 채운다. 최근 확정 순. */
    List<BidPrep> selectList();

    /** 078 — 관심 기관(♥) 제안 준비 건 목록(ORIGIN_CD = 'WATCH', 목표 통계 밖). 140 C2 — 주인·활성 담당 조건을 SQL 에 둔다(서비스 canSee 는 이중 방어). 아직 쓰는 곳 없음(C2b). */
    List<BidPrep> selectWatchList(@Param("empNo") String empNo);

    /** NEXT 120 ①·125 — 띠 칸·건 상태 판정 입력: 제안서 제출·결과발표·협약식·협약서 4칸의 현재 값(전체 건, 칸마다 최대 REV). PrepStage5 가 쓴다. */
    List<PrepBoardCheck> selectStageMarks();

    /** 12-11 추진 단계 — 기관 제출일(SUBMIT_DATE)·PT 체크의 현재 값. 끝남 판정(selectStageMarks)과 분리한다. PrepPhase 만 쓴다. */
    List<PrepBoardCheck> selectPhaseMarks();

    /** 디자이너 작업이 최종완료인 행(TASK_ID·FINAL_APPROVER 키의 맵, 없으면 null) — 제안서 확정본 자동 연계(읽기만). */
    java.util.Map<String, Object> selectDesignFinalTask(@Param("bidCaseId") String bidCaseId);

    /** 디자이너 최종 결재(DSN_FINAL·OK) 중 가장 늦은 기록 시각. 기록이 없으면 null. */
    String selectDesignFinalAt(@Param("bidCaseId") String bidCaseId);

    /** NEXT 196 — 그 팀의 최종완료 작업(TASK_ID·FINAL_APPROVER, 없으면 null). */
    java.util.Map<String, Object> selectFinalTaskOf(@Param("bidCaseId") String bidCaseId, @Param("team") String team);

    /** NEXT 196·security R3 — 확정본 결재 시각(디자이너 DSN_FINAL 또는 영업 TASK_FINAL·TEAM_SALES 최신 OK). 확정본은 한 건에 하나. */
    String selectProposalFinalAt(@Param("bidCaseId") String bidCaseId);

    /** selectStageMarks 의 건 하나 판. */
    List<PrepBoardCheck> selectStageMarksOf(@Param("bidCaseId") String bidCaseId);

    /** selectStageMarksOf 의 FOR UPDATE 판 — 건 잠금 뒤 끝난 건 판정(RATE_PRE 올리기·무효)에 쓴다. */
    List<PrepBoardCheck> selectStageMarksOfForUpdate(@Param("bidCaseId") String bidCaseId);

    /** 기관 행 잠금(기관당 활성 건 1개를 직렬화). 기관이 없으면 null. */
    String lockInstitution(@Param("institutionId") String institutionId);

    /** 그 기관의 활성(CONFIRMED~WRITING) 건 수. */
    int countActiveByInstitution(@Param("institutionId") String institutionId);

    /** 그 기관의 활성(CONFIRMED~WRITING) 건 상태 코드 — 최근 갱신 순. 공고 상태 기록(037)의 '공고 종료' 확인용(상태 목록은 countActiveByInstitution 과 같다). */
    List<String> selectActiveStatesByInstitution(@Param("institutionId") String institutionId);

    /** 11-27 — 그 기관의 활성(CONFIRMED~WRITING) 건 번호(BID_CASE_ID). 목표 제외·관심 이동 차단(PREP_ACTIVE)용, 상태 목록은 countActiveByInstitution 과 같다. */
    List<String> selectActiveCaseIdsByInstitution(@Param("institutionId") String institutionId);

    /** NEXT 114 — 그 해 살아 있는 목표 기록 수(최신 REV 가 CANCEL 아님, KIND_CD='GOAL'). 제안 확정 조건 — 기관 잠금 뒤에 부른다. */
    int countGoalForYear(@Param("institutionId") String institutionId, @Param("year") int year, @Param("subject") String subject);

    /** NEXT 114 — 그 기관에 결재 중(PENDING)인 목표 변경 항목 수(동작 무관). BidTargetMapper.countPendingByInst 와 같은 문장. */
    int countTargetPending(@Param("institutionId") String institutionId);

    /** NEXT 114 — 그 해 목표가 되려고 결재 중인 항목 수(ADD·TO_GOAL·EDIT 중 TO_YEAR = year). BidTargetService.pendingGoalItems 와 같은 판정. */
    int countPendingGoalForYear(@Param("institutionId") String institutionId, @Param("year") int year, @Param("subject") String subject);

    /** NEXT 125 S3b — 그 목표 건의 결재 중 항목 수(시작 판정, 건 단위). */
    int countPendingOfTarget(@Param("institutionId") String institutionId, @Param("targetNo") int targetNo);

    /** NEXT 125 S3b — 명시 연결된 살아 있는 목표 건(기관·번호·연도·건). */
    List<BidTarget> selectLinkedTargets();

    /** NEXT 125 S3b — 금고(MAIN_BANK) 건만의 활성 상태(최근 갱신 순). */
    List<String> selectActiveMainStatesByInstitution(@Param("institutionId") String institutionId);

    /** NEXT 125 S3b — 건의 입찰 대상 한 번 바로잡기(가드 — 0행이면 바꾸지 않음). */
    int updateCaseSubject(@Param("bidCaseId") String bidCaseId, @Param("subject") String subject, @Param("etc") String etc);

    /** NEXT 125 S3b — 공고명, 비어 있을 때만. */
    int updateCaseTitleIfBlank(@Param("bidCaseId") String bidCaseId, @Param("title") String title);

    /** 078 — 출처(GOAL|WATCH)·관심 주인 사번(WATCH 일 때만, GOAL 은 null)을 늘 명시한다. */
    int insertPrep(@Param("bidCaseId") String bidCaseId, @Param("institutionId") String institutionId,
                   @Param("stateCd") String stateCd, @Param("by") String by, @Param("now") String now,
                   @Param("originCd") String originCd, @Param("originEmpNo") String originEmpNo);

    int transit(@Param("bidCaseId") String bidCaseId, @Param("fromState") String fromState,
                @Param("toState") String toState, @Param("by") String by, @Param("now") String now);

    /** 개설 신청: 상태 전이와 OPEN_REQ_ID 기록을 한 문장으로. */
    int transitOpenReq(@Param("bidCaseId") String bidCaseId, @Param("fromState") String fromState,
                       @Param("toState") String toState, @Param("reqId") Long reqId,
                       @Param("by") String by, @Param("now") String now);

    /** 기획승인 요청: 상태 전이와 PLAN_REQ_ID 기록을 한 문장으로. */
    int transitPlanReq(@Param("bidCaseId") String bidCaseId, @Param("fromState") String fromState,
                       @Param("toState") String toState, @Param("reqId") Long reqId,
                       @Param("by") String by, @Param("now") String now);

    /** OPEN_PENDING ∧ OPEN_REQ_ID=reqId → IN_PROGRESS(개설 승인). */
    int markOpened(@Param("bidCaseId") String bidCaseId, @Param("reqId") Long reqId,
                   @Param("by") String by, @Param("now") String now);

    /** 사전준비 시작용 건 잠금(FOR UPDATE) — 트랜잭션의 첫 읽기로 쓴다(뒤의 일관 읽기가 잠금 뒤 최신 값을 보게). 없으면 null. */
    BidPrep lockPrep(@Param("bidCaseId") String bidCaseId);

    /** CONFIRMED → IN_PROGRESS(사전준비 시작, 결재 없음 — 사용자 11-25). OPENED_BY/AT 을 채운다(재확정 차단·끝난 건 범위 판정이 쓴다). */
    int markStarted(@Param("bidCaseId") String bidCaseId, @Param("by") String by, @Param("now") String now);

    /** OPEN_PENDING ∧ OPEN_REQ_ID=reqId → CONFIRMED(개설 반려·회수). */
    int endOpen(@Param("bidCaseId") String bidCaseId, @Param("reqId") Long reqId,
                @Param("by") String by, @Param("now") String now);

    /** APPROVAL_PENDING ∧ PLAN_REQ_ID=reqId → WRITABLE(기획승인). */
    int approvePlan(@Param("bidCaseId") String bidCaseId, @Param("reqId") Long reqId,
                    @Param("by") String by, @Param("now") String now);

    /** APPROVAL_PENDING ∧ PLAN_REQ_ID=reqId → IN_PROGRESS(기획 반려·회수). */
    int endPlan(@Param("bidCaseId") String bidCaseId, @Param("reqId") Long reqId,
                @Param("by") String by, @Param("now") String now);

    /** WRITABLE → WRITING 과 작성 시작자 기록. 재호출은 0행. */
    int markWriting(@Param("bidCaseId") String bidCaseId, @Param("by") String by, @Param("now") String now);

    /** 개설 전 확정 취소(CANCELLED ∧ OPENED_AT 없음) → CONFIRMED 되살림. 확정자·확정 시각을 새로 기록하고 낡은 요청 번호를 비운다. 0행이면 그 사이 바뀐 것. */
    int revive(@Param("bidCaseId") String bidCaseId, @Param("by") String by, @Param("now") String now);

    /** 그 기관의 개설 전 확정 취소 건(되살릴 수 있는 건) 번호 — 최근 순. */
    List<String> selectRevivable(@Param("institutionId") String institutionId);

    /** 활성(CONFIRMED~WRITING) 사전준비 행이 있는 건이면 1 — 옛 직접 배정 차단용(BidAssignmentService). */
    int countActivePrepByCase(@Param("bidCaseId") String bidCaseId);

    /** 그 사번이 그 건의 담당자였던 적이 있으면(해제됐어도) 1 — 중단 건 읽기 전용 열람 판정. */
    int countEverAssigned(@Param("bidCaseId") String bidCaseId, @Param("empNo") String empNo);

    /** 중단 시 대기 중이던 담당자 변경 신청을 무효로 만든다 — GROUP_VER 증가와 PENDING 비움. 머리 행이 없으면 0행. */
    int bumpAssignVersion(@Param("bidCaseId") String bidCaseId, @Param("by") String by, @Param("now") String now);

    /** 그 건의 확정(CONFIRMED) 이사회 자료 결과 코드(없으면 null 요소) — 최근 자료 먼저. 부결 꼬리표용. */
    List<String> selectBoardResults(@Param("bidCaseId") String bidCaseId);

    // ── 과제 ────────────────────────────────────────────────────────────

    List<BidPrepTask> selectTasks(@Param("bidCaseId") String bidCaseId);

    /** 개설 승인이 복사할 ENABLED 과제 정의(DONE_YN=0). */
    List<BidPrepTask> selectEnabledDefs();

    /** 정의 한 행을 건별 진행 행으로 복사(스냅샷). DONE_YN=0. */
    int insertTask(@Param("bidCaseId") String bidCaseId, @Param("t") BidPrepTask t);

    /** DONE_YN 이 expect 일 때만 done 으로 바꾼다(체크·해제·자동 판정). by 가 null 이면 시스템. */
    int updateTaskDone(@Param("bidCaseId") String bidCaseId, @Param("taskCd") String taskCd,
                       @Param("done") int done, @Param("expect") int expect,
                       @Param("by") String by, @Param("now") String now);

    /** T5 판정 — 그 건에 확정(CONFIRMED)된 이사회 자료 수(020 BOARD_MATERIAL, 읽기 전용). */
    int countBoardConfirmed(@Param("bidCaseId") String bidCaseId);

    /** RFP_REGISTERED 조건 — 기관의 공고문 경로(없으면 null/빈 값). */
    String selectRfpPath(@Param("institutionId") String institutionId);

    String selectInstitutionNameByBid(@Param("bidCaseId") String bidCaseId);

    /** 입찰 대상(064)·공고명 — BID_CASE_ID·BID_SUBJECT_*·BID_TITLE 만 채운 BidPrep. 건이 없으면 null. NEXT 125. */
    BidPrep selectBidSubject(@Param("bidCaseId") String bidCaseId);

    /** 140 C3'-2 — 관심 건 → 목표 건(한 방향·가드). 0행이면 이미 목표이거나 없음. */
    int promoteOrigin(@Param("bidCaseId") String bidCaseId, @Param("by") String by, @Param("now") String now);

    /** 140 C3'-2 S1 — 요청자의 진행 중 관심 건 수(일반 읽기, 스위치 꺼짐 가드용). states = PrepNobidService.ACTIVE_STATES */
    int countLiveWatchCases(@Param("institutionId") String institutionId, @Param("empNo") String empNo,
                            @Param("states") Collection<String> states);

    /** 140 C3'-2 S3·A2 — 그 기관의 모든 건(번호·상태·출처·주인·입찰 대상 코드) 잠금 읽기. 기관 잠금 안에서만. */
    List<BidPrep> lockCasesOfInstitution(@Param("institutionId") String institutionId);

    // ── 이력·감사 ───────────────────────────────────────────────────────

    int insertLog(@Param("bidCaseId") String bidCaseId, @Param("eventCd") String eventCd,
                  @Param("fromState") String fromState, @Param("toState") String toState,
                  @Param("taskCd") String taskCd, @Param("reqId") Long reqId, @Param("reason") String reason,
                  @Param("actorEmpNo") String actorEmpNo, @Param("verified") int verified,
                  @Param("now") String now);

    /** 12-13 — 중단(CANCEL) 이력. STOP_KIND_CD·END_REASON_CD(107). TO_STATE 는 CANCELLED 고정. */
    int insertStopLog(@Param("bidCaseId") String bidCaseId, @Param("fromState") String fromState, @Param("reason") String reason,
                      @Param("stopKind") String stopKind, @Param("endReason") String endReason,
                      @Param("actorEmpNo") String actorEmpNo, @Param("verified") int verified, @Param("now") String now);

    List<BidPrepLogView> selectLog(@Param("bidCaseId") String bidCaseId);

    int insertAct(@Param("bidCaseId") String bidCaseId, @Param("actionCd") String actionCd,
                  @Param("outcome") String outcome, @Param("stateCd") String stateCd,
                  @Param("taskCd") String taskCd, @Param("attachId") Long attachId,
                  @Param("actorEmpNo") String actorEmpNo,
                  @Param("verified") int verified, @Param("screenId") String screenId,
                  @Param("buttonId") String buttonId, @Param("uiValid") int uiValid, @Param("now") String now);

    /** 첨부·T3 확정본 이력(ATTACH_ADD·ATTACH_VOID·T3_SET·T3_CLEAR) — 첨부 번호 칸이 있는 insertLog. 파일명·값은 넣지 않는다. */
    int insertLogAttach(@Param("bidCaseId") String bidCaseId, @Param("eventCd") String eventCd,
                        @Param("fromState") String fromState, @Param("toState") String toState,
                        @Param("taskCd") String taskCd, @Param("attachId") Long attachId,
                        @Param("fromAttachId") Long fromAttachId, @Param("reason") String reason,
                        @Param("actorEmpNo") String actorEmpNo, @Param("verified") int verified,
                        @Param("now") String now);

    // ── 첨부 원본(025) ──────────────────────────────────────────────────

    /**
     * 건 행을 FOR UPDATE 로 읽어 상태를 돌려준다(없으면 null). 첨부 올리기·무효 처리·T3 확정본 지정을 한 건 안에서 직렬화한다.
     * 로컬 캐시를 비우는 읽기라 그 뒤의 건수·합계 조회는 최신이다.
     */
    String selectStateForUpdate(@Param("bidCaseId") String bidCaseId);

    /** 첨부 한 행 — 건 번호가 다르면 null(다른 건 첨부를 번호로 찍어도 안 보인다). */
    BidPrepAttach selectAttach(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId);

    /** 그 건의 첨부(무효 포함) — 번호순. */
    List<BidPrepAttach> selectAttachList(@Param("bidCaseId") String bidCaseId);

    /** 그 건에 저장된 첨부 수(무효 포함 — 파일은 물리 삭제하지 않으므로 저장 한도는 전체를 센다). */
    int countAttach(@Param("bidCaseId") String bidCaseId);

    /** 그 건에 저장된 첨부 크기 합(무효 포함). */
    long sumAttachBytes(@Param("bidCaseId") String bidCaseId);

    /** 그 건의 그 과제에서 무효가 아닌 첨부 수 — T4(RFP_ATTACH) 판정. */
    int countValidAttachByTask(@Param("bidCaseId") String bidCaseId, @Param("taskCd") String taskCd);

    /** 상세용 숫자 — ItAssignMapper.selectActiveEmpsAll 과 같은 조건(ACTIVE_YN=1)을 센다. 사번·이름 없음. */
    int countActiveItAssign(@Param("bidCaseId") String bidCaseId);

    /** 제안서 단계(PROPOSAL)의 현재 계획일. 없으면 null. */
    String selectProposalPlanDate(@Param("bidCaseId") String bidCaseId);

    /** NEXT 145 — 그 과제의 무효 아닌 첨부 수, 건별(현황 표 일괄 읽기). cnt 만 채운다. */
    List<PrepCaseAgg> selectValidAttachCountsByTask(@Param("taskCd") String taskCd);

    /** NEXT 145 — 이사회 자료 요약, 건별(bidCaseId 가 null 이면 전 건): cnt=자료 수, subCnt=CONFIRMED 수, lastAt=CONFIRMED 자료의 CONFIRMED_AT 최댓값. */
    List<PrepCaseAgg> selectBoardMatSummary(@Param("bidCaseId") String bidCaseId);

    /** 그 첨부가 이 건의 어떤 과제에서 확정본으로 지정돼 있으면 1 이상. */
    int countRefUse(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId);

    /** 첨부 행 추가 — 생성된 번호가 {@code a.attachId} 로 채워진다. */
    int insertAttach(BidPrepAttach a);

    // ── 판 이력·문서 확정본(123) — 스위치(ggreport.prep-rev-enabled)가 켜졌을 때만 부른다. 새 칸을 읽으므로 123 없이는 실패한다 ──
    BidPrepAttach selectAttachRev(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId);
    /** selectAttachRev 의 잠금 읽기 판(FOR UPDATE) — 건 잠금 뒤 판정용. */
    BidPrepAttach selectAttachRevForUpdate(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId);
    /** countRefUse 의 잠금 읽기 판 — 그 첨부를 확정본으로 가진 과제 행을 FOR UPDATE 로 읽어 과제 코드 목록을 돌려준다(개수 = size()). */
    List<String> selectRefUseForUpdate(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId);
    /** 목록용 — 옛 판(SUPERSEDED_YN=1)은 뺀다. */
    List<BidPrepAttach> selectAttachListRev(@Param("bidCaseId") String bidCaseId);
    /** 문서(첫 판 번호 rootId)의 최신 판 — FOR UPDATE·캐시 비움(건 잠금 뒤에 부른다). */
    BidPrepAttach selectLatestRev(@Param("bidCaseId") String bidCaseId, @Param("rootId") Long rootId);
    /** 판 이력 — 새 판 먼저. */
    List<BidPrepAttach> selectRevisions(@Param("bidCaseId") String bidCaseId, @Param("rootId") Long rootId);
    /** 그 건·그 종류의 지정된 확정 문서(없으면 null) — FOR UPDATE, 건 잠금 뒤에만 부른다. */
    BidPrepAttach selectConfirmedDoc(@Param("bidCaseId") String bidCaseId, @Param("taskCd") String taskCd);
    int insertAttachRev(BidPrepAttach a);
    int supersedeAttach(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId);
    int setDocConfirmed(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId,
                        @Param("by") String by, @Param("now") String now);
    int clearDocConfirmed(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId);

    /** 무효 처리(VALID_YN 1→0). 이미 무효면 0행. */
    int voidAttach(@Param("bidCaseId") String bidCaseId, @Param("attachId") Long attachId,
                   @Param("by") String by, @Param("now") String now);

    /** T3 확정본 지정(참조·해시·지정자·시각). 과제 행이 없으면 0행. */
    int setTaskRef(@Param("bidCaseId") String bidCaseId, @Param("taskCd") String taskCd,
                   @Param("attachId") Long attachId, @Param("sha256") String sha256,
                   @Param("by") String by, @Param("now") String now);

    /** T3 확정본 해제 — 참조가 있을 때만 비운다(없으면 0행). */
    int clearTaskRef(@Param("bidCaseId") String bidCaseId, @Param("taskCd") String taskCd);
}
