package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.ApprovalStep;
import com.kbstar.kgi.ggreport.web.domain.BidAssignCase;
import com.kbstar.kgi.ggreport.web.domain.BidAssigneeView;
import com.kbstar.kgi.ggreport.web.domain.BidCase;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.BidPrepLogView;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.BidTarget;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.docout.InstSummaryTpl;
import com.kbstar.kgi.ggreport.web.domain.PrepForm;
import com.kbstar.kgi.ggreport.web.mapper.PrepFormMapper;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.dto.TaskFileEntry;
import com.kbstar.kgi.ggreport.web.mapper.ApprovalRequestMapper;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.BidCaseMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepStageMapper;
import com.kbstar.kgi.ggreport.web.mapper.PtOwnerMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApprovalTypes;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.PrepWatchSwitch;
import com.kbstar.kgi.ggreport.web.support.Ranks;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.support.Pii;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 제안서 사전준비(NEXT 70, 024) — 제안 확정 → 사전준비 시작(담당자 지정, 결재 없음 — 11-25. 옛 개설 신청·승인은 남은 건만) → 과제 체크 → 사전준비 승인 → 작성하기.
 *
 * <p>상태 7개: CONFIRMED(확정됨) · OPEN_PENDING(개설 대기) · IN_PROGRESS(진행) · APPROVAL_PENDING(사전준비 승인 중) ·
 * WRITABLE(작성 가능) · WRITING(작성 중) · CANCELLED(확정 취소·중단). '사전준비 승인 가능'은 저장하지 않고 필수 과제 완료로 파생한다.
 * 상태 전이는 전부 조건부 UPDATE 이고 0행이면 409 {@code STATE_CHANGED} 다. 신원은 컨트롤러가 {@code MenuGuard.requireActiveUser} 로 정한다.
 *
 * <p>개설 대기 동안 지명자는 결재 payload 에만 있다 — BID_ASSIGNMENT 는 개설 승인 때 처음 쓴다(지명자는 승인 전 권한 없음, security A4).
 * 담당자 판정은 {@link BidAssignmentService#isActiveAssignee} 하나다. 상세·이력은 담당자·영업부장(과 CONFIRMED 의 영업팀 전원, OPEN_PENDING 의 신청자,
 * 개설 전 CANCELLED 의 확정자·영업팀장, 개설 뒤 중단 건의 영업팀장·옛 담당자 — 읽기 전용)에게만 보이고 나머지는 존재하지 않는 건과 같은 404 다. 쓰기(체크 등)의 비담당은 403 이다.
 *
 * <p>⚠️ 사번은 X-Emp-No 자기신고일 수 있다 — 이 역할 검사는 업무 규칙(실수 방지)이지 사칭 방지가 아니다. 이력의 {@code emp_verified} 는 사실만 적는다.
 * 오류 문구에 사번·이름·값을 싣지 않는다.
 */
@Service
public class PrepService {

    public static final String CONFIRMED = "CONFIRMED";
    public static final String OPEN_PENDING = "OPEN_PENDING";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String APPROVAL_PENDING = "APPROVAL_PENDING";
    public static final String WRITABLE = "WRITABLE";
    public static final String WRITING = "WRITING";
    public static final String CANCELLED = "CANCELLED";

    /** 과제 행이 있고 담당자가 체크할 수 있는 상태. */
    static final Set<String> TASK_STATES = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList(IN_PROGRESS, APPROVAL_PENDING, WRITABLE, WRITING)));

    /** 12-11 사용자(병행) — 제안서 작성 구간이 열린 상태 = 개설 뒤 끝나기 전(TASK_STATES). 사전준비 승인 없이 열린다. WRITING 만 보던 곳이 이것을 본다. */
    public static boolean writeOpen(String state) {
        return state != null && TASK_STATES.contains(state);
    }

    private static final String ABORT_RELEASE_REASON = "중단으로 담당 해제";
    private static final String CODE_PATTERN = "[A-Z0-9_]{1,20}";   // 과제 코드 형식 — BID_PREP_ACT.TASK_CD(20) 길이와 맞춘다

    private static final String JUDGE_MANUAL = "MANUAL";
    private static final String KIND_REQUIRED = "REQUIRED";
    private static final String KIND_CONDITIONAL = "CONDITIONAL";

    /** 제안 확정 조건(NEXT 114, 사용자 11-25 0시) — 오류 코드·문구. 문구에 기관명·사번·연도 값을 싣지 않는다. */
    static final String NOT_GOAL_TARGET = "NOT_GOAL_TARGET";
    static final String GOAL_CHANGE_PENDING = "GOAL_CHANGE_PENDING";
    private static final String NOT_GOAL_MSG = "올해 목표 기관만 제안 확정할 수 있습니다. 먼저 이 기관을 올해 목표 기관으로 넣어 주세요(결재가 끝나면 입찰 현황판에서 확정할 수 있습니다).";
    private static final String GOAL_PENDING_MSG = "이 기관은 목표 기관 결재가 진행 중입니다. 결재가 끝난 뒤 입찰 현황판에서 제안 확정해 주세요.";
    /** 사전준비 시작(prep/start)용 문구 — 제안 확정 문구와 분리. */
    private static final String START_NOT_GOAL_MSG = "올해 목표 기관만 사전준비를 시작할 수 있습니다. 먼저 이 기관을 올해 목표 기관으로 넣어 주세요(결재가 끝나면 시작할 수 있습니다).";
    private static final String START_GOAL_PENDING_MSG = "이 기관은 목표 기관 결재가 진행 중입니다. 결재가 끝난 뒤 사전준비를 시작해 주세요.";

    // NEXT 125 S3b — 제안 확정에 목표 건 연결.
    static final int TARGET_NO_MAX = 999999;
    static final String LINK_EXPLICIT = "EXPLICIT", LINK_AUTO = "AUTO", LINK_NONE = "NONE";
    private static final String TITLE_MSG = "공고명은 200자 이내로 적어 주세요.";
    private static final Set<String> ABORTABLE = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(IN_PROGRESS, WRITABLE, WRITING)));

    /** 사전준비 시작(결재 없는 담당자 지정, 사용자 11-25 NEXT 114) — 이력 이벤트·감사 행위 코드(062 코드표 '사전준비 시작'). */
    static final String OPEN_START = "OPEN_START";
    /** 시작 알림 쪽지 종류 — 결재가 아니므로 '결재알림'과 다른 종류(결재 쪽지 끄기 스위치의 영향을 받지 않는다). */
    static final String KIND_START_NOTICE = "사전준비알림";
    private static final String NOTIFY_TARGET_MSG = "알림을 받을 영업팀장을 찾지 못했습니다. 결재선(팀장) 지정을 확인하세요.";

    private static final Map<String, String> STATE_NAMES = stateNames();

    /** 결재 요청에 묶인 사유 — 그 요청의 신청자·영업팀장·영업부장만(사용자 결정 2026-11-11 개설 신청 규칙을 사전준비 승인으로 넓힘, NEXT 70). */
    private static final Set<String> REQ_REASON_EVENTS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("OPEN_REJECT", "OPEN_WITHDRAW", "PLAN_REJECT", "PLAN_WITHDRAW")));
    /** 요청 없이 쓴 사유(확정 취소·중단) — 쓴 사람·(확정 취소면) 그 확정의 확정자·영업팀장·영업부장만(NEXT 70). */
    private static final Set<String> ACT_REASON_EVENTS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("UNCONFIRM", "CANCEL", "FORM_UNCONFIRM")));   // FORM_UNCONFIRM = 기관 정보 요약 확정 취소(049), 같은 공개 범위(사용자 11-19)
    /** 11단계 제출서류 이력(071·075, NEXT 133) — 사유(서류 이름·바뀐 칸)는 영업부장·영업팀장·그 건의 현재·옛 담당자만(security 11-29 C2). PUBLIC 에 넣지 않는다.
     *  DOC_LINK·DOC_UNLINK 는 1차에 쌓였을 수 있는 옛 이력용으로 남긴다. */
    private static final Set<String> DOC_REASON_EVENTS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("DOC_ADD", "DOC_EDIT", "DOC_DEL", "DOC_LINK", "DOC_UNLINK", "DOC_CHECK", "DOC_UNCHECK", "DOC_IMPORT", "DOC_UNUSE", "DOC_RESTORE")));
    /** 이력을 볼 수 있는 사람 모두에게 사유를 보이는 이벤트 — 허용 목록(security 11-15: 새 이벤트가 생겨도 사유가 새지 않게 fail-closed). */
    private static final Set<String> PUBLIC_REASON_EVENTS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("ATTACH_VOID")));

    private static Map<String, String> stateNames() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(CONFIRMED, "확정됨");
        m.put(OPEN_PENDING, "개설 대기");
        m.put(IN_PROGRESS, "사전준비 중");
        m.put(APPROVAL_PENDING, "사전준비 승인 중");
        m.put(WRITABLE, "작성 가능");
        m.put(WRITING, "작성 중");
        m.put(CANCELLED, "확정 취소");
        return Collections.unmodifiableMap(m);
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger LOG = LoggerFactory.getLogger(PrepService.class);

    private final PrepMapper mapper;
    private final BidAssignmentService assignments;
    private final BidAssignmentMapper assignMapper;
    private final SysUserMapper users;
    private final ApprovalRequestMapper requests;
    private final BidCaseMapper bidCases;
    private final BidCaseCommandService commands;
    private final ApprovalDeputyService deputies;
    private final NotificationCommandService notes;
    private final PrepOpenApprovalSwitch openApproval;
    private final PrepAudit audit;
    private final BidTargetSettings targetSettings;   // NEXT 125 S3b — multi-subject 스위치(target_no 필수 여부)
    private final TargetLinkService links;            // NEXT 125 S3b — 목표 건 ↔ 제안 건 연결(기관 잠금 안에서 부른다)
    private final BidTargetService targetSvc;         // NEXT 125 S3b — 입찰 대상 코드 사용 여부(codeCheck)
    private final OrgScope org;                       // 조직 개편 U1 — 건의 부서 기록(쓰기 전용)
    private final WatchGate watch;                    // 140 C2 — 관심 기관 건 열람 관문(모든 열람 판정의 맨 앞)
    private final PrepStageMapper stages;             // 143 단계 3a — 이사회 개최 여부(079). 읽기만(T5 NOT_APPLICABLE 판정)
    private final PrepWatchSwitch watchSwitch;        // 140 C2b — 관심 기관 제안 준비(확정·시작) 스위치(기본 켜짐)
    private final PrepStageService stageSvc;          // 143 단계 4 — 상세 응답 stages(5·6·7단계 판정·구획, 읽기만)
    private final ProposalAccess proposalAccess;      // 150 4단계 — 상세·이력 PREP 열람 허가 판정(읽기만)
    private final TaskFileService taskFiles;          // NEXT 148 2차 — 제안서 확정본(디자이너 최종본) 파일 목록(읽기만)
    private final EventSchedReader eventSched;        // a4 — 4단계 '제안발표(PT)' 일시·장소(읽기만, 권한 판정 없음 — detail 이 열람 확인 뒤 부른다)
    private final PrepSubmitService submits;          // 12-07 — 제안서 [제출] 팀장 확인: 상세 proposal_submit·목록 제출 칸 읽기 규칙·중단 가드
    private final PrepFormMapper forms;               // 12-11 (10)-6 — T1 완료 체크는 기관 정보 요약 확정 판이 있어야(읽기만)
    private final PrepLeadLock leadLock;              // 12-11 ⑬ⓑ — [제안 준비완료] 결재 뒤 과제 체크·확정본·기획승인·작성 시작 잠금
    private final PrepLostFinishService lostFinish;   // 12-13 — 결과발표 탈락 마무리(108) 상세 읽기
    private final PtOwnerMapper ptOwners;             // 12-20 — PT 담당자 목록(읽기만, 권한 판정에 쓰지 않는다)
    private final PtOwnerService ptOwnerSvc;          // 12-20 — [+ 담당자 추가] 표시 판정(쓰기 규칙과 같은 한 곳)
    /** 123 첨부 판 이력 스위치 — 없으면(시험 구성 등) 꺼진 것으로 본다. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.kbstar.kgi.ggreport.web.config.AppProperties appProps;

    public PrepService(PrepMapper mapper, BidAssignmentService assignments, BidAssignmentMapper assignMapper,
                       SysUserMapper users, ApprovalRequestMapper requests, BidCaseMapper bidCases,
                       BidCaseCommandService commands, ApprovalDeputyService deputies,
                       NotificationCommandService notes, PrepOpenApprovalSwitch openApproval, PrepAudit audit,
                       BidTargetSettings targetSettings, TargetLinkService links, BidTargetService targetSvc,
                       OrgScope org, WatchGate watch, PrepStageMapper stages, PrepWatchSwitch watchSwitch, PrepStageService stageSvc,
                       ProposalAccess proposalAccess, TaskFileService taskFiles, EventSchedReader eventSched,
                       PrepSubmitService submits, PrepFormMapper forms, PrepLeadLock leadLock,
                       PrepLostFinishService lostFinish, PtOwnerMapper ptOwners, PtOwnerService ptOwnerSvc) {
        this.ptOwners = ptOwners;
        this.ptOwnerSvc = ptOwnerSvc;
        this.lostFinish = lostFinish;
        this.leadLock = leadLock;
        this.forms = forms;
        this.submits = submits;
        this.eventSched = eventSched;
        this.taskFiles = taskFiles;
        this.proposalAccess = proposalAccess;
        this.stageSvc = stageSvc;
        this.watchSwitch = watchSwitch;
        this.stages = stages;
        this.watch = watch;
        this.org = org;
        this.targetSettings = targetSettings;
        this.links = links;
        this.targetSvc = targetSvc;
        this.deputies = deputies;
        this.notes = notes;
        this.openApproval = openApproval;
        this.audit = audit;
        this.mapper = mapper;
        this.assignments = assignments;
        this.assignMapper = assignMapper;
        this.users = users;
        this.requests = requests;
        this.bidCases = bidCases;
        this.commands = commands;
    }

    // ── 목록·상세·이력 ────────────────────────────────────────────────────

    /**
     * 목록(1) — 영업팀·영업팀장·영업부장·디자이너(목록 보기만, 사용자 결정 2026-11-17 — 입찰 현황판 진행 단계).
     * 기관명·상태·진척 n/m·담당자 이름만(과제별 내용·체크한 사람·사유는 주지 않는다).
     * 팀 결정(2026-11-17): canSee 의 '담당자면 열람'은 그대로 둔다 — 디자이너가 그 건의 담당자로 지정됐다면 상세를 보는 것이 '제안서 작업 확인' 원칙과 맞다.
     * 담당이 아닌 디자이너는 can_view=false·상세 404 다.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(SysUser me) {
        if (!isSales(me) && !isHead(me) && !isDesigner(me)) {
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
        return rows(me, mapper.selectList(), false);
    }

    /**
     * 목록 행 만들기 — 목표 목록(watchMode=false, 목표 건만)과 관심 기관 목록(watchMode=true, 관심 건만·canSee 통과분만)이 같은 키·값을 쓴다(NEXT 140 C2b).
     * 관심 모드는 조직 범위(U2) 거름을 타지 않는다 — 관심 건은 ♥ 주인·활성 담당만 보며 WatchGate 가 canSee 맨 앞에서 정한다.
     */
    private List<Map<String, Object>> rows(SysUser me, List<BidPrep> src, boolean watchMode) {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, Map<String, PrepBoardCheck>> stage = new HashMap<>();   // 띠 칸 판정 입력 — 목록 1회(NEXT 120 ①)
        for (PrepBoardCheck k : mapper.selectStageMarks()) {
            Map<String, PrepBoardCheck> b = stage.get(k.getBidCaseId());
            if (b == null) { b = new HashMap<>(); stage.put(k.getBidCaseId(), b); }
            b.put(k.getColCd(), k);
        }
        Map<String, Integer> targetOf = targetIndex(mapper.selectLinkedTargets());   // NEXT 125 S3b
        Set<String> pendingSubmit = submits.pendingByCase();   // 12-07 — 제출 칸 읽기 규칙(진행 = 결재 중일 때만), 질의 1회
        Set<String> reopenPendingSubmit = submits.reopenPendingByCase();   // 12-08 — 확정 취소 대기 표기, 질의 1회
        Map<String, Map<String, String>> phaseMarks = new HashMap<>();   // 12-11 추진 단계 전용 칸 — 목록 1회
        for (PrepBoardCheck k : mapper.selectPhaseMarks()) {
            phaseMarks.computeIfAbsent(k.getBidCaseId(), x -> new HashMap<String, String>()).put(k.getColCd(), k.getMarkCd());
        }
        OrgScope.Reach reach = assignments.reach(me);   // 조직 개편 U2 — 꺼짐이면 deptCds=null(거르지 않음)
        boolean filter = reach != null && reach.deptCds != null;
        Map<String, String> caseDepts = filter ? assignments.caseDepts() : null;
        BidAssignmentService.HistoryProbe hp = assignments.historyProbe(me, reach, caseDepts, stage);   // 184 ① — 끝남 판정 입력을 목록당 1회(stage = 위에서 이미 읽은 단계 체크)
        for (BidPrep p : src) {
            if (WatchGate.isGoal(p) == watchMode) {
                continue;   // 140 C2 — 목표 목록은 관심 건을, 관심 목록은 목표 건을 뺀다(selectList·selectWatchList 도 각자 거르므로 이중 방어)
            }
            if (watchMode && !canSee(me, p, reach, true, hp)) {
                continue;   // 140 C2b — 관심 건: ♥ 주인·활성 담당만(SQL 이 이미 거르고 서비스가 이중 방어)
            }
            if (!watchMode && filter && !assignments.isActiveAssignee(p.getBidCaseId(), me.getEmpNo())
                    && !assignments.inReach(p, reach, caseDepts)) {
                continue;   // 켜짐: 내 부서 건 + 내 담당 건만(Q3, security M2)
            }
            Eval ev = evaluate(p, mapper.selectTasks(p.getBidCaseId()));
            List<String> names = new ArrayList<>();
            for (BidAssigneeView v : assignMapper.selectActiveAssignees(p.getBidCaseId())) {
                names.add(v.getName());
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("bid_case_id", p.getBidCaseId());
            m.put("institution_id", p.getInstitutionId());
            m.put("institution_name", p.getInstitutionName());
            m.put("bid_subject_cd", p.getBidSubjectCd());          // NEXT 125 1단계 — 입찰 대상(064)
            m.put("bid_subject_name", BidSubjects.label(p));
            m.put("bid_title", BidSubjects.blankToNull(p.getBidTitle()));       // 공고명(BID_CASES.TITLE) — 없으면 null
            m.put("state_cd", p.getStateCd());
            m.put("state_name", stateName(p));
            m.put("progress", progress(ev));
            m.put("assignee_names", names);
            m.put("can_view", canSee(me, p, reach, true, hp));   // false 면 상세가 404 — 화면이 행을 눌러도 열리지 않는 표시를 한다
            String due = p.getContractEnd();
            m.put("bid_expected_date", due == null || due.trim().isEmpty() ? null : due.trim());   // 기관의 입찰예상일(정렬용)
            // NEXT 120 ①·125 S3a — 띠 칸·건 상태(이름 없음 — 목록 규칙 유지). 근거는 상태 + 4칸 체크뿐, 추정 없음.
            Map<String, PrepBoardCheck> sc = stage.containsKey(p.getBidCaseId()) ? stage.get(p.getBidCaseId()) : Collections.<String, PrepBoardCheck>emptyMap();
            Map<String, String> mk = new HashMap<>();
            for (Map.Entry<String, PrepBoardCheck> e : sc.entrySet()) { mk.put(e.getKey(), e.getValue().getMarkCd()); }
            m.put("opened_at", p.getOpenedAt());                                     // 시작 뒤 중단 판정(null = 시작 전)
            String cd = PrepBoardService.kstDate(p.getConfirmedAt());
            m.put("case_year", cd == null ? null : Integer.valueOf(cd.substring(0, 4)));   // 건 연도 = 확정 KST 연도(Q-20-24)
            m.put("bid_rank_cd", p.getBidRankCd());                                  // 065 — 건의 금고 순위(null = 미정·해당 없음)
            m.put("bid_rank_name", p.getBidRankName());
            Map<String, Object> mv = new LinkedHashMap<>();
            mv.put("submit", submitMarkView(sc.get("PROPOSAL_SUBMIT"), pendingSubmit.contains(p.getBidCaseId()), reopenPendingSubmit.contains(p.getBidCaseId())));
            mv.put("result", markView(sc.get("RESULT")));
            mv.put("ceremony", markView(sc.get("CEREMONY")));
            mv.put("agree_legal", markView(sc.get("AGREE_LEGAL")));
            m.put("marks", mv);                                                      // 각 {mark_cd, marked_on} — 기록 없음은 NONE·null
            String[] st5 = PrepStage5.of(p.getStateCd(), p.getOpenedAt(), mk);
            m.put("stage5_cd", st5[0]);                                              // BEFORE|PREP|SUBMITTED|CONTRACT_PLANNED|CONTRACT_DONE|ENDED
            m.put("end_kind", st5[1]);                                               // ENDED 일 때 DROP|STOP|UNCONFIRMED, 아니면 null
            String caseSt = PrepStage5.status(p.getStateCd(), p.getOpenedAt(), mk);
            m.put("case_status", caseSt);   // ACTIVE|DROPPED|CONTRACTED|STOPPED|UNCONFIRMED
            m.put("stage_name", PrepStage5.label(p.getStateCd(), caseSt, st5[0]));   // 12-14 표시 보조(null 이면 화면이 state_name)
            String rc = PrepStage5.resultCd(mk.get("RESULT"));
            m.put("result_cd", rc);                                                  // WON|LOST|UNDECIDED|null
            m.put("result_recheck", PrepStage5.R_UNDECIDED.equals(rc));              // 옛 '완료' — 담당이 선정/탈락을 다시 고름
            Map<String, String> pm = new HashMap<>(mk);
            if (phaseMarks.containsKey(p.getBidCaseId())) { pm.putAll(phaseMarks.get(p.getBidCaseId())); }
            String[] ph = PrepPhase.of(p.getStateCd(), pm, pendingSubmit.contains(p.getBidCaseId()));
            m.put("phase_cd", ph[0]);                                                // 12-11 추진 단계 5값(중단 건은 null)
            m.put("phase_sub_cd", ph[1]);                                            // PT_DONE|NOT_CONTRACTED|null
            m.put("target_no", targetOf.get(p.getBidCaseId()));                     // NEXT 125 S3b — 명시 연결된 살아 있는 목표 건 번호(null = 연결 없음·옛 건)
            if (watchMode) {   // 140 C2b — 관심 전용 칸(목표 목록 응답 모양은 그대로)
                m.put("origin_cd", "WATCH");
                m.put("is_owner", watch.isOwner(me.getEmpNo(), p));
                m.put("convert", watchConvert(me, p));   // 주인에게만 값(자기 ♥ 번호뿐). 화면이 공고 판정 뒤 '목표로 올리시겠습니까?'에 쓴다(Q-16)
            }
            out.add(m);
        }
        return out;
    }

    /** 띠 칸 입력 한 칸 → {mark_cd, marked_on}. 기록 없음은 NONE·null, 시작 전(NONE)은 날짜를 내지 않는다(현황판 칸과 같은 규칙). */
    private static Map<String, Object> markView(PrepBoardCheck c) {
        Map<String, Object> m = new LinkedHashMap<>();
        String mark = c == null ? "NONE" : c.getMarkCd();
        m.put("mark_cd", mark);
        m.put("marked_on", c == null || "NONE".equals(mark) ? null : c.getMarkDate());
        return m;
    }

    /** 제안서 제출 칸 — 읽기 규칙 하나(PrepSubmitService.status): 완료만 제출, 진행은 결재 중 요청이 있을 때만, 그 밖은 시작 전(날짜 없음). */
    private static Map<String, Object> submitMarkView(PrepBoardCheck c, boolean pending, boolean reopenPending) {
        String st = PrepSubmitService.status(c == null ? null : c.getMarkCd(), pending);
        boolean done = PrepSubmitService.S_SUBMITTED.equals(st);
        boolean prog = PrepSubmitService.S_PENDING.equals(st);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mark_cd", done ? "DONE" : prog ? "IN_PROGRESS" : "NONE");
        m.put("marked_on", done || (prog && c != null && "IN_PROGRESS".equals(c.getMarkCd())) ? c.getMarkDate() : null);
        boolean reo = done && reopenPending;   // 12-08 — mark_cd 는 DONE 그대로, 새 키만 더한다
        m.put("submit_status", PrepSubmitService.cellStatus(st, reo));   // NONE|PENDING|SUBMITTED|REOPEN_PENDING
        m.put("reopen_pending", reo);
        m.put("status_label", reo ? PrepSubmitService.REOPEN_PENDING_LABEL : null);
        return m;
    }

    /**
     * 상세(6) — 담당자·영업부장(과 CONFIRMED·CANCELLED 의 확정자·영업팀장). 그 밖은 404(건이 없는 것과 같은 응답). 읽을 때 사실 판정을 다시 맞춘다.
     * 150 4단계 1구간 허가 = view_basis PROPOSAL_GRANT_PREP(2구간 값 비움). 시나리오 ③ A1 = 활성 제안서 담당 view_basis PROPOSAL_ASSIGNEE(1구간 값 비움, 모든 단추 false, 사번 가림).
     */
    @Transactional
    public Map<String, Object> detail(SysUser me, String bidCaseId) {
        Seen s = visibleOrPrepGrant(me, bidCaseId, true);
        BidPrep p = s.p;
        List<BidPrepTask> tasks = mapper.selectTasks(bidCaseId);
        if (TASK_STATES.contains(p.getStateCd())) {
            tasks = syncFacts(p, tasks);
        }
        Map<String, Object> out = view(me, p, tasks);
        if (s.grant || s.proposal) {   // 12-13 security F1 — 끝난 건 종류는 1구간 열람자에게만(허가 열람·제안서 담당은 키를 두고 값만 비운다)
            out.put("case_status", null);
            out.put("stage_name", null);   // 12-14 — 건 진행 단계도 같은 열람 범위(1구간)만
            out.put("end_kind", null);
        }
        // NEXT 148 2차 — 제안서 확정본(디자이너 최종본, 영업부장 최종 결재 끝) 자동 연계. 허가로 연 상세는 1구간 밖이라 빈 배열. 사번 키 없음.
        String[] pfState = { "ok" };
        out.put("proposal_final", s.grant ? Collections.<Map<String, Object>>emptyList() : proposalFinal(bidCaseId, pfState));
        out.put("proposal_final_state", s.grant ? null : pfState[0]);   // "ok"|"unknown"(파일 목록 읽기 실패) — 허가 열람은 null
        out.put("proposal_final_owner_cd", s.grant ? null : submits.finalOwnerOf(bidCaseId));   // NEXT 196 — 확정본 담당(SALES|DESIGNER), 새 흐름 아니면 null. 사번 없음
        // 1구간 준비 판정용 숫자·날짜(이름·사번 없음). 허가 열람은 2구간 값이라 null.
        out.put("proposal_assignee_count", s.grant ? null : Integer.valueOf(mapper.countActiveItAssign(bidCaseId)));
        out.put("prop_appr_count", s.grant ? null : Integer.valueOf(mapper.countValidAttachByTask(bidCaseId, "PROP_APPR")));
        out.put("proposal_due", s.grant ? null : mapper.selectProposalPlanDate(bidCaseId));
        // 12-07 — [제출] 팀장 확인 상태·기관 제출일·버튼 판정. 허가 열람은 2구간 값이라 통째 null(반려 상태·사유 키 없음 — 사유는 쪽지)
        out.put("proposal_submit", s.grant ? null : submits.viewOf(me, p));
        // a4 — 4단계 '제안발표(PT)' 일시·장소 {date, start_time, place}(없으면 각 null). 허가 열람은 2구간 값이라 통째 null. 읽기 실패는 상세를 500 으로 만들지 않고 state=unknown.
        Map<String, Object> pres = null;
        String presState = null;
        if (!s.grant) {
            presState = "ok";
            try {
                pres = eventSched.presentation(bidCaseId);
            } catch (RuntimeException e) {
                LOG.warn("presentation read failed type={}", e.getClass().getSimpleName());   // 값·사번은 싣지 않는다
                presState = "unknown";
            }
        }
        out.put("presentation", pres);
        out.put("presentation_state", presState);   // "ok"|"unknown"(행사 표 읽기 실패) — 허가 열람은 null
        // 12-11 — 일시·장소 입력 칸을 그릴지(서버 판정: 담당 영업·그 팀 영업팀장·그 부서 영업부장). 파일 단추는 viewer.can_upload(활성 담당 기준)를 따로 본다.
        out.put("can_edit_presentation", !s.grant && !s.proposal && presentationEditable(me, p));
        // 12-11 협약식 일시·장소 {date, start_time, place, base_rev, plan_base_rev}. 3구간 값이라 허가 열람·제안서 담당에게는 통째 null.
        Map<String, Object> cer = null;
        String cerState = null;
        if (!s.grant && !s.proposal) {
            cerState = "ok";
            try {
                cer = eventSched.ceremony(bidCaseId);
            } catch (RuntimeException e) {
                LOG.warn("ceremony read failed type={}", e.getClass().getSimpleName());   // 값·사번은 싣지 않는다
                cerState = "unknown";
            }
        }
        out.put("ceremony", cer);
        out.put("ceremony_state", cerState);
        out.put("can_edit_ceremony", !s.grant && !s.proposal && presentationEditable(me, p));
        // 12-11 발표 자료 개수(선택 자료 — 완료 조건 아님). 허가 열람은 2구간 값이라 null.
        out.put("pt_doc_count", s.grant ? null : Integer.valueOf(mapper.countValidAttachByTask(bidCaseId, "PT_DOC")));
        out.put("pt_script_count", s.grant ? null : Integer.valueOf(mapper.countValidAttachByTask(bidCaseId, "PT_SCRIPT")));
        // 12-20 PT 담당자 — 2구간 값(허가 열람 null). 읽기 실패는 상세를 500 으로 만들지 않고 state=unknown(122 미적용 대비)
        List<Map<String, Object>> pto = null;
        String ptoState = null;
        if (!s.grant) {
            ptoState = "ok";
            try {
                pto = new ArrayList<Map<String, Object>>();
                for (PrepBoardRef r : ptOwners.selectActiveOf(bidCaseId)) {
                    SysUser ou = users.selectByEmpNo(r.getEmpNo());
                    Map<String, Object> m = new LinkedHashMap<String, Object>();
                    m.put("emp_no", r.getEmpNo());   // 허가·제안서 담당·이력 경로는 아래 scrubEmpNos 가 비운다
                    m.put("name", r.getName());
                    m.put("org_label", ou == null ? null : ou.getOrgLabel());
                    pto.add(m);
                }
            } catch (RuntimeException e) {
                LOG.warn("pt owners read failed type={}", e.getClass().getSimpleName());   // 값·사번은 싣지 않는다
                pto = null;
                ptoState = "unknown";
            }
        }
        out.put("pt_owners", pto);
        out.put("pt_owners_state", ptoState);   // "ok"|"unknown" — 허가 열람은 null
        out.put("can_edit_pt_owners", !s.grant && !s.proposal && ptOwnerEditable(me, p));
        // 12-11 협약 자료(선택) 개수 — 3구간 값이라 허가 열람·제안서 담당은 null
        out.put("agree_doc_count", s.grant || s.proposal ? null : Integer.valueOf(mapper.countValidAttachByTask(bidCaseId, "AGREE_DOC")));
        if (s.proposal) {   // 시나리오 ③ A1 — 제안서 담당: 2구간만. 1구간 키는 두고 값만 비운다(3구간 값은 상세에 없다). 읽기 전용, 사번 가림
            hideSection1(out);
            if (s.extHistory || s.itLead) {
                hideNamesForReadOnlyProposal(out);   // 12-14·12-15 — 팀 이름만, 영업 담당·결재자 이름 없음, 확정본 내려받기 단서(task_id) 없음
            }
            scrubEmpNos(out);
            out.put("view_basis", s.extHistory ? VIEW_PROPOSAL_HISTORY : s.itLead ? VIEW_PROPOSAL_TEAM : VIEW_PROPOSAL);
        }
        if (s.grant) {   // 150 4단계 — 허가로 연 상세: 읽기 전용(viewer.* 는 활성 영업 담당 기준이라 모두 false), 사번 가림
            out.put("open_request", null);   // 지명자 사번·직위·신청 의견 — 1구간 열람 범위 밖(볼 수 없는 사람에게 null 을 주는 기존 모양과 같다)
            scrubEmpNos(out);
            out.put("view_basis", VIEW_GRANT_PREP);
        }
        if (s.history) {   // 184 S5 — 이력 경로로만 연 상세: 읽기 전용(viewer.* 는 활성 담당 기준이라 모두 false), 사번 가림, 값은 1구간·2구간 그대로
            scrubEmpNos(out);
            out.put("view_basis", VIEW_HISTORY);
        }
        return out;
    }

    /** 일시·장소 저장 권한 판정(EventScheduleService.save 와 같은 canEdit). 끝난 건·대상 아님은 저장 시 409 로 알린다. */
    private boolean presentationEditable(SysUser me, BidPrep p) {
        if (!WatchGate.isGoal(p) || !PrepBoardService.CHECK_STATES.contains(p.getStateCd())) { return false; }
        OrgScope.Reach reach = assignments.reach(me);
        Set<String> active = new HashSet<>();
        for (BidAssigneeView a : assignMapper.selectActiveAssignees(p.getBidCaseId())) { active.add(a.getEmpNo()); }
        return EventSchedules.canEdit(me, reach, assignments.inReach(p, reach, null), active);
    }

    /** 12-20 PT 담당자 [+ 담당자 추가]를 그릴지 — 서버 쓰기 규칙(PtOwnerService)과 같은 판정: 담당 영업·진행 중·끝난 건 아님·PT 가 대상 아님이 아님. */
    private boolean ptOwnerEditable(SysUser me, BidPrep p) {
        return ptOwnerSvc.editableNow(me, p);
    }

    /**
     * 제안서 확정본 목록 — 확정본(디자이너 또는 담당 영업 최종완료) 작업 폴더의 파일. 최종완료 작업이 없거나 파일을 못 읽으면 빈 목록(상세 전체를 500 으로 만들지 않는다).
     * 내려받기는 기존 /tasks/{task_id}/files/{name}. 결재자는 TASKS.FINAL_APPROVER 표시 이름(사번 아님) —
     * 값이 사번이면 사용자 이름으로 바꾸고(모르는 사번은 null), 옛 이름 값은 그대로 낸다(displayNameOf).
     */
    private List<Map<String, Object>> proposalFinal(String bidCaseId, String[] state) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Object> t = mapper.selectFinalTaskOf(bidCaseId, Teams.DESIGNER_TEAM);   // NEXT 196 — 디자이너 최종본, 없으면 담당 영업 최종본
        if (t == null) {
            t = mapper.selectFinalTaskOf(bidCaseId, ProposalFinals.SALES_TEAM);
        }
        if (t == null) {
            return rows;
        }
        String taskId = mapCell(t, "TASK_ID");
        if (taskId == null) {
            return rows;
        }
        String approver = displayNameOf(mapCell(t, "FINAL_APPROVER"));
        String at = mapper.selectProposalFinalAt(bidCaseId);
        List<TaskFileEntry> files;
        try {
            files = taskFiles.listing(taskId);
        } catch (RuntimeException e) {
            LOG.warn("proposal-final listing failed type={}", e.getClass().getSimpleName());   // 파일 이름·본문은 싣지 않는다
            state[0] = "unknown";
            return rows;
        }
        for (TaskFileEntry f : files) {
            String name = f.getName();
            int dot = name == null ? -1 : name.lastIndexOf('.');
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("kind", dot < 0 ? "" : name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT));
            m.put("approved_at", at);
            m.put("approver_name", approver);
            m.put("task_id", taskId);
            rows.add(m);
        }
        return rows;
    }

    /** 맵 결과의 칸 — 방언에 따라 열 이름 대소문자가 다르다(MySQL 은 쓴 그대로, Oracle 은 대문자). */
    private static String mapCell(Map<String, Object> row, String key) {
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (key.equalsIgnoreCase(e.getKey())) {
                return e.getValue() == null ? null : String.valueOf(e.getValue());
            }
        }
        return null;
    }

    /** 이력(16) — 상세와 같은 열람 규칙. 사유 칸은 {@link #canSeeReason} 으로 가린다(가리는 것은 응답뿐, BID_PREP_LOG 원본은 그대로). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(SysUser me, String bidCaseId) {
        return historyView(me, bidCaseId).getRows();
    }

    /** 이력(16) + 허가 여부 — 판정은 여기서 한 번. 허가 경로면 actor_emp_no 를 가린다(사유는 canSeeReason 이 이미 가림). */
    @Transactional(readOnly = true)
    public HistoryView historyView(SysUser me, String bidCaseId) {
        Seen s = visibleOrPrepGrant(me, bidCaseId);
        List<Map<String, Object>> out = new ArrayList<>();
        String cycleConfirmer = null;   // 바로 앞 CONFIRM 의 행위자 — 그 확정을 취소한 UNCONFIRM 의 당사자(LOG_ID 오름차순이라 먼저 잡힌다)
        String formConfirmer = null;    // 바로 앞 FORM_CONFIRM 의 행위자 — 그 양식 확정을 취소한 FORM_UNCONFIRM 의 당사자
        // 그 건의 현재·옛 담당자 — 확정 취소·중단 사유를 본다(사용자 답 2026-11-15 ⓐ 보여 주기, Q-2026-11-15-05)
        boolean caseAssignee = assignments.isActiveAssignee(bidCaseId, me.getEmpNo())
                || mapper.countEverAssigned(bidCaseId, me.getEmpNo()) > 0
                || s.history;   // 184 — 이력 열람자도 중단·확정 취소·제출서류 사유를 본다(제안 준비이력.md 16행). 결재 요청 사유(OPEN_·PLAN_ 반려)는 canSeeReason 그대로
        for (BidPrepLogView l : mapper.selectLog(bidCaseId)) {
            if ("CONFIRM".equals(l.getEventCd())) {
                cycleConfirmer = l.getActorEmpNo();
            } else if ("FORM_CONFIRM".equals(l.getEventCd())) {
                formConfirmer = l.getActorEmpNo();
            }
            if (s.grant && PrepSubmitService.isSubmitEvent(l.getEventCd())) {
                continue;   // security M3 — 1구간 허가 열람자에게 2구간(제출 확인·기관 제출일) 줄을 내지 않는다
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("event_cd", l.getEventCd());
            m.put("event_name", l.getEventName());
            m.put("from_state", l.getFromState());
            m.put("to_state", l.getToState());
            m.put("task_cd", l.getTaskCd());
            m.put("req_id", l.getReqId());
            boolean reasonVisible = canSeeReason(me, l, cycleConfirmer, formConfirmer, caseAssignee);   // 사유와 같은 조건으로 사유 종류도 가린다(security F4)
            m.put("reason", reasonVisible ? l.getReason() : null);
            m.put("stop_kind", s.grant ? null : l.getStopKindCd());          // CANCEL 줄만(107 이후), 옛 줄 null. 허가 열람은 null(security F2)
            m.put("end_reason_cd", !s.grant && reasonVisible ? l.getEndReasonCd() : null);   // SUBMIT_END 만 WITHDRAW|BID_VOID|ETC
            m.put("end_reason_name", !s.grant && reasonVisible ? END_REASON_NAMES.get(l.getEndReasonCd()) : null);
            m.put("actor_emp_no", l.getActorEmpNo());
            m.put("actor_name", l.getActorName());
            m.put("emp_verified", l.getEmpVerified() == 1);   // false = 자기신고(위조 가능)
            m.put("logged_at", l.getLoggedAt());
            out.add(m);
        }
        if (s.grant || s.history) {   // 184 S5 — 이력 경로로만 연 이력도 행위자 사번을 가린다(허가 열람 B-1과 같은 방식)
            scrubEmpNos(out);
        }
        return new HistoryView(out, s.grant, s.history);
    }

    // ── 제안 확정·취소·중단 ───────────────────────────────────────────────

    /**
     * 제안 확정(2) — 영업팀·영업팀장. 기관 행 FOR UPDATE 잠금 안에서 판정·쓰기(건이 없으면 새로 만든다).
     * NEXT 125 S3b(사용자 11-26 '목표 = 입찰 건'): target_no 로 고른 목표 건 기준으로 판정하고({@link TargetLinkService#requireGoalForConfirm}),
     * 같은 트랜잭션에서 그 목표 건에 이 건을 잇는다(목표 새 REV — 누가·화면·버튼이 행에 남는다). 스위치(multi-subject) 켜짐이면 target_no 필수.
     * 스위치 꺼짐 = 옛 모습: 기관당 진행 중 1건(탈락·협약 완료로 끝난 건은 세지 않음, 사용자 11-26 ①), target_no 가 없으면 금고 목표·기관 단위 결재 판정({@link #requireGoalTarget}) + 자동 연결.
     * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지 아님). 오류 문구에 기관·번호·입력값을 싣지 않는다.
     */
    @Transactional
    public Map<String, Object> confirm(SysUser me, Actor actor, PrepIn.Confirm in, BoardUiIds.Ui ui) {
        requireSales(me);
        String inst = in == null || in.getInstitutionId() == null ? "" : in.getInstitutionId().trim();
        if (inst.isEmpty() || inst.length() > 64) {
            throw new ApiException(400, "기관을 선택하세요.");
        }
        Integer tno = parseTargetNo(in.getTargetNo());
        String title = BankContractRules.text(in.getBidTitle(), 200, TITLE_MSG);   // 선택 — 제어·서식 문자 400(오류에 원문 없음)
        screenTitle(title);                                                        // security C3 — 개인정보 422 PII_BLOCKED(종류·개수만)
        if (mapper.lockInstitution(inst) == null) {
            throw ApiException.notFound("institution not found");
        }
        // ⚠️ 순서 주의: 기관 행 잠금(위) 뒤에 읽는다 — 이 위쪽에 다른 SELECT 를 끼우지 않는다(MySQL RR 첫 일관 읽기, qa P3-8).
        boolean multi = targetSettings.isMultiSubject();
        if (!multi && activeBlockingCount(inst) > 0) {
            throw alreadyActive();   // 꺼짐 = 기관당 진행 중 1건(옛 모습). 탈락·협약 완료 건은 세지 않는다(재공고 확정)
        }
        int thisYear = LocalDate.parse(Times.todayKst()).getYear();
        BidTarget goal = null;
        if (tno == null) {
            if (multi) {
                throw coded(400, "TARGET_REQUIRED", "목표 건을 골라 제안 확정을 해 주세요.");   // security ⑤
            }
            requireGoalTarget(inst);   // 옛 경로(꺼짐) — 금고 목표·기관 단위 결재 중 판정(NEXT 114)
        } else {
            goal = links.requireGoalForConfirm(inst, tno.intValue(), thisYear);   // 올해·그 건 결재 중 아님·진행 중 건 없음(명시·추정)·협약 완료 아님
            BidTargetKeys.requireSubjectAllowed(subjectOf(goal), true, multi);     // security C2 — 꺼짐에서 금고 밖 목표로 확정 못 함(400)
            if (!targetSvc.codeCheck().enabled(BidSubjects.GROUP, subjectOf(goal))) {
                throw coded(409, "ITEM_INVALID", "이 목표 건의 입찰 대상은 지금 쓸 수 없습니다.");   // security C2 — 코드표에서 꺼진 대상
            }
            if (multi) {
                requireNoUnlinkedActive(inst, subjectOf(goal));
            }
        }
        String subject = goal == null ? BidSubjects.MAIN_BANK : subjectOf(goal);
        String subjectEtc = goal == null ? null : goal.getBidSubjectEtc();
        String bid = in.getBidCaseId() == null ? "" : in.getBidCaseId().trim();
        String now = Times.nowIso();
        boolean revived = false;
        if (!bid.isEmpty()) {
            BidCase bc = bid.length() > 64 ? null : bidCases.selectById(bid);
            if (bc == null || !inst.equals(bc.getInstitutionId())) {
                throw ApiException.notFound("bid case not found");
            }
            BidPrep old = mapper.selectPrep(bid);
            if (old != null && !WatchGate.isGoal(old)) {
                throw ApiException.notFound("bid case not found");   // 140 C2b — 관심 건은 목표 확정 대상이 아니다(존재 은닉: 없는 건과 같은 404)
            }
            if (old != null) {
                if (!CANCELLED.equals(old.getStateCd())) {
                    throw coded(409, "PREP_ALREADY_ACTIVE", "이 입찰 건은 이미 제안 확정이 되어 있습니다.");
                }
                if (old.getOpenedAt() != null) {   // 개설 뒤 중단된 건 — 새 건으로만 다시 확정한다(사용자 결정 2026-11-11)
                    throw coded(409, "PREP_ABORTED", "중단된 건은 다시 확정할 수 없습니다. 기관만 지정해 새 건으로 확정하세요.");
                }
                requireNoAssignHead(bid);
                requireCaseSubject(bid, subject, subjectEtc, actor, ui);   // 되살리기 전에(가드가 '준비 전'을 본다) — 옛 경로도 늘(security M1)
                reviveCase(bid, me, actor, now);
                org.stampCaseDept(bid, me, OrgScope.BASIS_REVIVE, now);   // 개설 전 취소 건 되살리기 = 다시 만든 것(Q6)
                revived = true;
            } else {
                requireNoAssignHead(bid);
                requireCaseSubject(bid, subject, subjectEtc, actor, ui);
            }
        } else {
            String back = findRevivable(inst, goal);   // 대상·순위가 맞고 다른 목표 건에 이어지지 않은 개설 전 취소 건(qa P1-1)
            if (back != null) {
                bid = back;
                reviveCase(bid, me, actor, now);
                org.stampCaseDept(bid, me, OrgScope.BASIS_REVIVE, now);   // 되살리기 = 다시 만든 것(Q6)
                revived = true;
            } else {
                bid = commands.create(inst).getBidCaseId();
                if (!BidSubjects.MAIN_BANK.equals(subject) && mapper.updateCaseSubject(bid, subject, subjectEtc) != 1) {
                    throw new IllegalStateException("new bid case subject not set");   // 방금 만든 건(기본 MAIN_BANK) — 정상 경로에선 오지 않는다(500)
                }
            }
        }
        if (title != null && mapper.updateCaseTitleIfBlank(bid, title) == 1) {   // 비어 있을 때만 — 반입 공고명을 덮지 않는다
            audit.record(bid, "CASE_TITLE", "OK", CONFIRMED, null, actor, ui);   // 손으로 쓴 공고명의 입력자(security C3) — 같은 트랜잭션
        }
        if (!revived) {
            try {
                mapper.insertPrep(bid, inst, CONFIRMED, me.getEmpNo(), now, "GOAL", null);   // 078 출처 — 목표 기관 경로
            } catch (DuplicateKeyException e) {
                throw alreadyActive();
            }
            org.stampCaseDept(bid, me, OrgScope.BASIS_CREATOR, now);   // 건의 부서 = 확정자의 영업 부서, 고정(Q6)
            log(bid, "CONFIRM", null, CONFIRMED, null, null, null, me, actor);
        }
        String linkKind = LINK_NONE;
        if (goal != null) {
            links.link(goal, bid, mapper.selectBidSubject(bid).getBidRankCd(), actor, ui);   // 409 RANK_MISMATCH·CASE_LINKED·(미정→순위면) DUP_TARGET·SLOT_PENDING
            linkKind = LINK_EXPLICIT;
        } else if (links.autoLink(inst, bid, thisYear, actor, ui)) {   // 꺼짐 전용(켜짐이면 false) — 올해 금고 목표 건이 딱 하나일 때만
            linkKind = LINK_AUTO;
        }
        if (!LINK_NONE.equals(linkKind)) {
            audit.record(bid, "TARGET_LINK", "OK", CONFIRMED, linkKind, actor, ui);   // 자동/명시 구분(security ⑤) — 같은 트랜잭션, 실패하면 확정 전체가 되돌아간다
        }
        BidTarget linked = LINK_NONE.equals(linkKind) ? null : links.goalOfCase(inst, bid);
        BidPrep cs = mapper.selectBidSubject(bid);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bid);
        m.put("state_cd", CONFIRMED);
        m.put("revived", revived);
        m.put("target_no", linked == null ? null : Integer.valueOf(linked.getTargetNo()));
        m.put("link", linkKind);                                                        // EXPLICIT | AUTO | NONE
        m.put("bid_title", cs == null ? null : BidSubjects.blankToNull(cs.getBidTitle()));
        return m;
    }

    /** target_no 입력 — 없으면 null, 정수 1~999999 만(문자열·소수는 400 BAD_TARGET_NO). 오류에 입력 원문을 싣지 않는다. */
    private static Integer parseTargetNo(Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Integer || raw instanceof Long)) {
            throw coded(400, "BAD_TARGET_NO", "목표 건을 다시 골라 주세요.");
        }
        long v = ((Number) raw).longValue();
        if (v < 1 || v > TARGET_NO_MAX) {
            throw coded(400, "BAD_TARGET_NO", "목표 건을 다시 골라 주세요.");
        }
        return Integer.valueOf((int) v);
    }

    /** 손으로 쓴 공고명의 개인정보 검사(security C3) — Pii.scan 만(전화번호·정당 금칙은 공고번호 오탐 때문에 넣지 않는다). 422 PII_BLOCKED, 종류·개수만. */
    private static void screenTitle(String title) {
        if (title == null) {
            return;
        }
        Map<String, Integer> count = new LinkedHashMap<>();
        for (Pii.Finding f : Pii.scan(title)) {
            Integer n = count.get(f.getKind());
            count.put(f.getKind(), n == null ? 1 : n + 1);
        }
        if (count.isEmpty()) {
            return;
        }
        List<Map<String, Object>> kinds = new ArrayList<>();
        for (Map.Entry<String, Integer> e : count.entrySet()) {
            Map<String, Object> k = new LinkedHashMap<>();
            k.put("kind", e.getKey());
            k.put("count", e.getValue());
            kinds.add(k);
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "PII_BLOCKED");
        d.put("message", "개인정보로 보이는 값이 있어 저장하지 않았습니다. 해당 부분을 지우고 다시 입력해 주세요.");
        d.put("kinds", kinds);
        throw ApiException.withDetail(422, d);
    }

    /**
     * 제안 확정 조건(NEXT 114, 사용자 11-25 0시) — 결재가 끝난 올해 목표 기관만. 기관 잠금 안에서 부른다.
     * 살아 있는 올해 목표(현황판 목표 줄과 같은 판정, 자동 이월·옮기기 포함)가 있으면 그 기관에 목표 변경 결재가 하나라도 진행 중일 때 409 GOAL_CHANGE_PENDING
     * (빼기·연도 바꾸기가 걸려 있을 수 있다). 없으면 올해 목표로 만드는 결재(넣기·관심→목표·연도 바꾸기)가 진행 중일 때 409 GOAL_CHANGE_PENDING,
     * 그 밖은 409 NOT_GOAL_TARGET. 이미 확정된 건(목표 밖 '준비 중')은 건드리지 않는다(소급 없음).
     * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지 아님).
     */
    private void requireGoalTarget(String inst) {
        String blocked = goalStatus(inst, BidSubjects.MAIN_BANK);   // 옛 경로 — 금고 목표만(S3b: 입찰 대상으로 좁힘)
        if (GOAL_CHANGE_PENDING.equals(blocked)) {
            throw coded(409, GOAL_CHANGE_PENDING, GOAL_PENDING_MSG);
        }
        if (blocked != null) {
            throw coded(409, NOT_GOAL_TARGET, NOT_GOAL_MSG);
        }
    }

    /** 기관 단위 판정(옛 경로·이어지지 않은 옛 건) — null=통과, NOT_GOAL_TARGET, GOAL_CHANGE_PENDING. subject = 입찰 대상. */
    private String goalStatus(String inst, String subject) {
        int year = LocalDate.parse(Times.todayKst()).getYear();
        if (mapper.countGoalForYear(inst, year, subject) > 0) {
            return mapper.countTargetPending(inst) > 0 ? GOAL_CHANGE_PENDING : null;
        }
        return mapper.countPendingGoalForYear(inst, year, subject) > 0 ? GOAL_CHANGE_PENDING : NOT_GOAL_TARGET;
    }

    /**
     * 사전준비 시작의 목표 조건 — null=통과, NOT_GOAL_TARGET, GOAL_CHANGE_PENDING. start(기관 잠금 안)와 상세 viewer 가 같이 쓴다.
     * 이 건에 이어진 목표 건이 있으면 그 건 기준(올해·그 건 결재 중 아님, qa P1-2). 없는 옛 건만 기관 판정(대상 = 이 건의 대상).
     */
    private String startGoalStatus(BidPrep p) {
        int year = LocalDate.parse(Times.todayKst()).getYear();
        BidTarget g = links.goalOfCase(p.getInstitutionId(), p.getBidCaseId());
        if (g != null) {
            if (g.getTargetYear() == null || g.getTargetYear().intValue() != year) {
                return NOT_GOAL_TARGET;
            }
            return mapper.countPendingOfTarget(p.getInstitutionId(), g.getTargetNo()) > 0 ? GOAL_CHANGE_PENDING : null;
        }
        return goalStatus(p.getInstitutionId(), subjectOf(p.getBidCaseId()));
    }

    // ── 관심 기관(♥) 제안 준비(NEXT 140 C2b) ───────────────────────────────

    /** 관심 건 제출 칸 409 문구(Q-13, 추가 설계 12-04 0010 3절). 상단 [목표 기관 설정] 단추는 프런트 C4 몫 — 그 전에는 안내만 간다. */
    static final String WATCH_NEEDS_GOAL_MSG = "제안서 제출부터는 목표 기관 건으로 기록합니다. 화면 위 [목표 기관 설정]을 눌러 팀장 결재를 올려 주세요.";
    static final String ALREADY_GOAL_MSG = "이 기관은 올해 목표 기관입니다. 제안 준비 현황(기관 상세)에서 이어 가세요.";
    static final String WATCH_NEEDS_GOAL_OTHER_MSG = "제안서 제출부터는 목표 기관 건으로 기록합니다. ♥를 켠 담당자가 화면 위 [목표 기관 설정]으로 요청해야 합니다.";

    /**
     * 관심 기관(♥)에서 제안 확정 — 늘 새 건(기존 건을 되살리거나 연결하지 않는다: TASKS·자료·회의록이 붙은 건에 관심 행을 잇지 않는다, security C2b).
     * 목표 통계 밖(ORIGIN_CD=WATCH, ORIGIN_EMP_NO=확정자). ♥ 에 이 건을 잇는 새 REV 를 같은 트랜잭션에서 쓴다.
     * 순서: 역할(403) → 입력(400) → 스위치(409 WATCH_PREP_OFF) → 기관 잠금(404, 첫 DB 문장) → 내 ♥ 없음(409 NOT_WATCHING)
     * → 올해 금고 목표 '확정'(409 ALREADY_GOAL) → 이미 진행 중인 관심 건(409 PREP_ALREADY_ACTIVE) → 쓰기.
     * 목표 결재 대기(누구의 것이든)는 막지 않는다(사용자 12-04 밤 — 140 C3'-1). ⚠️ 대기 중인 내 ♥ TO_GOAL 은 이 REV 때문에 승인 시 ITEM_CHANGED — C3'-2(E3) 전에는 스위치를 풀지 않는다.
     * ⚠️ X-Emp-No 자기신고 위의 업무 규칙. 오류 문구에 기관·번호·사번을 싣지 않는다.
     */
    @Transactional
    public Map<String, Object> confirmFromWatch(SysUser me, Actor actor, PrepIn.WatchConfirm in, BoardUiIds.Ui ui) {
        requireSales(me);
        String[] v = watchInput(in);
        String inst = v[0], title = v[1];
        if (!watchSwitch.isOn()) {
            throw coded(409, "WATCH_PREP_OFF", "지금은 관심 기관에서 제안 준비를 시작할 수 없습니다.");
        }
        if (mapper.lockInstitution(inst) == null) {
            throw ApiException.notFound("institution not found");   // 첫 DB 문장(confirm 의 qa P3-8 과 같다)
        }
        int year = LocalDate.parse(Times.todayKst()).getYear();
        BidTarget w = links.myLiveWatch(inst, me.getEmpNo());
        if (w == null) {
            throw coded(409, "NOT_WATCHING", "관심 기관(♥)으로 둔 기관에서만 시작할 수 있습니다.");
        }
        if (mapper.countGoalForYear(inst, year, BidSubjects.MAIN_BANK) > 0 && targetSvc.goalBlocksWatchPrep(inst, year, me)) {   // 12-16 — 내 팀이 설정한 목표(또는 내 팀 없음)만 막는다
            throw coded(409, "ALREADY_GOAL", ALREADY_GOAL_MSG);
        }
        // 140 C3'-2 K11: ♥ 연결은 '내 관심 출처 진행 중 건'일 때만 의미(begin 과 같은 판정). 그 밖은 새 건으로 연결을 옮긴다
        if (myLiveWatchCase(me, w) != null) {
            throw coded(409, "PREP_ALREADY_ACTIVE", "이 관심 기관에는 이미 진행 중인 제안 준비가 있습니다.");
        }
        boolean relinked = w.getBidCaseId() != null;
        String bid = createWatchCase(me, actor, inst, title, w, ui);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bid);
        m.put("state_cd", CONFIRMED);
        m.put("origin_cd", "WATCH");
        m.put("relinked", relinked);
        return m;
    }

    /** 140 C3'-2 K11·S8 — ♥ 에 이어진 건이 '내가 만든 관심 출처 + 활성 상태'면 그 건, 아니면 null(목표 건·남의 건·끝난 건·없는 건). */
    private BidPrep myLiveWatchCase(SysUser me, BidTarget w) {
        if (w.getBidCaseId() == null) return null;
        BidPrep old = mapper.selectPrep(w.getBidCaseId());
        return old != null && PrepNobidService.ACTIVE_STATES.contains(old.getStateCd()) && "WATCH".equals(old.getOriginCd())
                && me.getEmpNo().equals(old.getOriginEmpNo()) ? old : null;
    }

    /** 관심 기관 제안 준비 입력 — {기관 id, 공고명(없으면 null)}. DB 를 읽지 않는다(잠금이 첫 DB 문장이어야 하므로). 기관 id 형식도 여기서 판정(security R3). */
    private String[] watchInput(PrepIn.WatchConfirm in) {
        if (in == null) {
            throw new ApiException(400, "기관을 선택하세요.");
        }
        if (in.getBidCaseId() != null || in.getTargetNo() != null) {
            throw new ApiException(400, "관심 기관 제안 확정에는 기관만 보냅니다.");
        }
        String inst = in.getInstitutionId() == null ? "" : in.getInstitutionId().trim();
        if (inst.isEmpty() || inst.length() > 64 || !InstitutionHeadService.validInstId(inst)) {
            throw new ApiException(400, "기관을 선택하세요.");
        }
        String title = BankContractRules.text(in.getBidTitle(), 200, TITLE_MSG);
        screenTitle(title);
        return new String[]{inst, title};
    }

    /** 관심 출처 새 건 + ♥ 연결 REV. 부른 쪽이 기관 잠금을 잡았다. */
    private String createWatchCase(SysUser me, Actor actor, String inst, String title, BidTarget w, BoardUiIds.Ui ui) {
        String bid = commands.create(inst).getBidCaseId();
        if (title != null && mapper.updateCaseTitleIfBlank(bid, title) == 1) {
            audit.record(bid, "CASE_TITLE", "OK", CONFIRMED, null, actor, ui);   // 손으로 쓴 공고명의 입력자(security C3) — 같은 트랜잭션
        }
        String now = Times.nowIso();
        mapper.insertPrep(bid, inst, CONFIRMED, me.getEmpNo(), now, "WATCH", me.getEmpNo());   // 078 — 관심 출처·주인(=확정자)
        org.stampCaseDept(bid, me, OrgScope.BASIS_CREATOR, now);   // 144 U1 — 확정자 부서(목표 경로와 같다)
        log(bid, "CONFIRM", null, CONFIRMED, null, null, null, me, actor);
        links.linkWatch(w, bid, actor, ui);   // ♥ 에 이 건을 잇는 새 REV(다른 칸 그대로)
        return bid;
    }

    /**
     * 140 C3'-1(사용자 12-04 밤·12-06) — [제안 사전준비] 확인: 내 ♥ 가 없으면 켜고(결재 없음) 관심 출처 제안 준비 건을 만든다. 한 트랜잭션(중간 실패 시 ♥ 도 남지 않음).
     * 멱등: 내 ♥ 에 이어진 진행 중 관심 건(내가 만든 관심 출처)이 있으면 그 건을 돌려준다(existing=true, 쓰기 없음) — 올해 목표가 된 뒤에도(security S5a·R4).
     * 12-11 ① — 새 건과 '확정됨'에 멈춘 내 관심 건은 같은 트랜잭션에서 start() 까지 한다(started=true, 담당 = 나). 위 '쓰기 없음'은 이미 시작한 건에만 해당한다.
     * 순서: 역할 403 → 입력 400(형식 밖 기관 id 포함) → 스위치 409 WATCH_PREP_OFF → 기관 잠금 404(첫 DB 문장) → 기존 건 200
     * → 올해 금고 목표 확정 409 ALREADY_GOAL → ♥ 켬(409 CHANGE_PENDING·LIMIT) → 새 건(409 LIMIT).
     * 목표 결재 대기는 막지 않고 goal_request_pending·goal_request_mine 으로만 알린다(요청자 사번 없음). ⚠️ X-Emp-No 자기신고 위의 업무 규칙.
     */
    @Transactional
    public Map<String, Object> beginFromWatch(SysUser me, Actor actor, PrepIn.WatchConfirm in, BoardUiIds.Ui ui) {
        requireSales(me);
        String[] v = watchInput(in);
        String inst = v[0], title = v[1];
        if (!watchSwitch.isOn()) {
            throw coded(409, "WATCH_PREP_OFF", "지금은 관심 기관에서 제안 준비를 시작할 수 없습니다.");
        }
        if (mapper.lockInstitution(inst) == null) {
            throw ApiException.notFound("institution not found");   // 첫 DB 문장 — 같은 요청 두 번은 여기서 줄 선다
        }
        BidTarget w = links.myLiveWatch(inst, me.getEmpNo());
        BidPrep old = w == null ? null : myLiveWatchCase(me, w);   // R4·S8: 내가 만든 관심 출처 활성 건만(confirmFromWatch 와 같은 판정)
        if (old != null) {
            boolean started = false;
            if (CONFIRMED.equals(old.getStateCd())) {   // 12-11 ① — 이전에 만들어 '확정됨'에 멈춘 내 관심 건은 같은 확인으로 이어서 시작한다
                start(me, actor, old.getBidCaseId(), null, ui);
                started = true;
            }
            return beginOut(old.getBidCaseId(), started ? IN_PROGRESS : old.getStateCd(), old.getOriginCd(), true, false,
                    links.goalRequest(inst, me.getEmpNo()), false, started);
        }
        int year = LocalDate.parse(Times.todayKst()).getYear();
        if (mapper.countGoalForYear(inst, year, BidSubjects.MAIN_BANK) > 0 && targetSvc.goalBlocksWatchPrep(inst, year, me)) {   // 12-16 — 내 팀이 설정한 목표(또는 내 팀 없음)만 막는다
            throw coded(409, "ALREADY_GOAL", ALREADY_GOAL_MSG);
        }
        boolean created = false;
        boolean relinked = w != null && w.getBidCaseId() != null;   // ♥ 에 다른(끝난·목표·남의) 건이 이어져 있었다 — 새 건으로 옮긴다
        if (w == null) {
            links.ensureMyWatch(inst, actor, ui);
            w = links.myLiveWatch(inst, me.getEmpNo());
            if (w == null) {
                throw new IllegalStateException("watch not created");   // 500 일반 문구 — 판정 불일치 방어
            }
            created = true;
        }
        String bid = createWatchCase(me, actor, inst, title, w, ui);
        // 사용자 12-11 (10)-1 — 관심 건은 확인 한 번으로 ♥ 주인 혼자 담당·진행 중. 담당·이력·작업·쪽지·OPEN_START 감사는 start() 그대로(같은 트랜잭션 — 하나라도 실패하면 ♥·건까지 되돌아간다)
        start(me, actor, bid, null, ui);
        return beginOut(bid, IN_PROGRESS, "WATCH", false, created, links.goalRequest(inst, me.getEmpNo()), relinked, true);
    }

    private static Map<String, Object> beginOut(String bid, String state, String origin, boolean existing, boolean watchCreated, boolean[] gr, boolean relinked, boolean started) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bid);
        m.put("state_cd", state);
        m.put("origin_cd", origin);
        m.put("existing", existing);
        m.put("watch_created", watchCreated);
        m.put("relinked", relinked);            // 140 C3'-2 — 새 건이 ♥ 의 옛 연결(다른 건)을 옮겨 받았다
        m.put("started", started);              // 12-11 ① — 이 요청으로 사전준비가 시작됐다(담당 = 나)
        m.put("goal_request_pending", gr[0]);   // 이 기관에 결재 중인 목표 기관 설정이 있다
        m.put("goal_request_mine", gr[1]);      // 그 결재를 내가 올렸다(요청자 사번은 싣지 않는다)
        return m;
    }

    /** 내가 볼 수 있는 관심 기관 제안 준비 — 목표 목록과 분리, 어떤 숫자에도 더하지 않는다. 주인·활성 담당 조건은 SQL(selectWatchList), canSee 는 이중 방어. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> watchList(SysUser me) {
        if (!isSales(me) && !isHead(me) && !isDesigner(me)) {
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
        return rows(me, mapper.selectWatchList(me.getEmpNo()), true);
    }

    /** 관심 건 제출 칸 409 의 본문(Q-13) — PrepBoardService.save 가 부른다. convert 는 ♥ 주인에게만. */
    ApiException watchNeedsGoal(SysUser me, BidPrep p) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "WATCH_NEEDS_GOAL");
        d.put("message", watch.isOwner(me.getEmpNo(), p) ? WATCH_NEEDS_GOAL_MSG : WATCH_NEEDS_GOAL_OTHER_MSG);
        d.put("convert", watchConvert(me, p));
        return ApiException.withDetail(409, d);
    }

    /** ♥ 주인에게만 전환 요청 값(자기 ♥ 의 번호뿐 — 남의 기록 없음). 그 밖·연결 없음이면 null. */
    Map<String, Object> watchConvert(SysUser me, BidPrep p) {
        if (!watch.isOwner(me.getEmpNo(), p)) {
            return null;
        }
        BidTarget w = links.watchOfCase(p.getInstitutionId(), p.getBidCaseId());
        if (w == null) {
            return null;
        }
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("institution_id", w.getInstitutionId());
        c.put("target_no", w.getTargetNo());
        c.put("base_rev_no", w.getRevNo());
        c.put("op_cd", "TO_GOAL");
        return c;
    }

    /** 시작 막힘 — 목표 건은 기존 판정(startGoalStatus), 관심 건은 스위치·♥ 연결. start 와 상세 viewer 가 같이 쓴다. null = 통과. */
    private String startBlocked(BidPrep p) {
        if (WatchGate.isGoal(p)) {
            return startGoalStatus(p);
        }
        if (!watchSwitch.isOn()) {
            return "WATCH_PREP_OFF";
        }
        return links.watchOfCase(p.getInstitutionId(), p.getBidCaseId()) == null ? "WATCH_GONE" : null;
    }

    private static String startBlockedMsg(String code) {
        if (GOAL_CHANGE_PENDING.equals(code)) {
            return START_GOAL_PENDING_MSG;
        }
        if ("WATCH_PREP_OFF".equals(code)) {
            return "지금은 관심 기관 제안 준비를 시작할 수 없습니다.";
        }
        if ("WATCH_GONE".equals(code)) {
            return "관심 기관(♥) 표시가 꺼져 시작할 수 없습니다.";
        }
        return START_NOT_GOAL_MSG;
    }

    /** F8 — 옛 직접 배정의 머리 행이 있는 건은 확정할 수 없다(개설 승인이 영구 409 가 된다). */
    private void requireNoAssignHead(String bid) {
        if (assignMapper.selectCase(bid) != null) {
            throw coded(409, "ASSIGNED_ALREADY", "이미 담당자 배정 이력이 있는 입찰 건이라 제안 확정으로 진행할 수 없습니다.");
        }
    }

    /**
     * 되살릴 개설 전 확정 취소 건 — 배정 이력 없음 + 다른 목표 건에 이어지지 않음 + 입찰 대상 같음(기타는 이름까지) + 금고 순위가 어긋나지 않음(qa P1-1).
     * 옛 경로(goal == null)는 금고·순위 미정 건만(자동 연결이 순위 어긋남으로 막히지 않게). 없으면 null.
     */
    private String findRevivable(String inst, BidTarget goal) {
        String subj = goal == null ? BidSubjects.MAIN_BANK : subjectOf(goal);
        Set<String> taken = links.linkedElsewhere(inst, goal == null ? 0 : goal.getTargetNo());
        for (String c : mapper.selectRevivable(inst)) {
            if (assignMapper.selectCase(c) != null || taken.contains(c)) {
                continue;
            }
            BidPrep s = mapper.selectBidSubject(c);
            String cs = s == null || s.getBidSubjectCd() == null ? BidSubjects.MAIN_BANK : s.getBidSubjectCd();
            if (!subj.equals(cs)) {
                continue;
            }
            if (goal != null && BidSubjects.ETC.equals(subj)
                    && !BidTargetKeys.etcKey(s.getBidSubjectEtc()).equals(BidTargetKeys.etcKey(goal.getBidSubjectEtc()))) {
                continue;
            }
            String rank = s == null ? null : s.getBidRankCd();
            if (goal == null ? rank != null : (goal.getAimRankCd() != null && rank != null && !goal.getAimRankCd().equals(rank))) {
                continue;
            }
            return c;
        }
        return null;
    }

    /** 지정·되살리는 건의 대상이 목표 건과 다르면 — 반입 기본값이고 준비 전이면 한 번 바로잡고(가드 UPDATE), 아니면 409 SUBJECT_MISMATCH. */
    private void requireCaseSubject(String bid, String subject, String etc, Actor actor, BoardUiIds.Ui ui) {
        BidPrep s = mapper.selectBidSubject(bid);
        String cs = s == null || s.getBidSubjectCd() == null ? BidSubjects.MAIN_BANK : s.getBidSubjectCd();
        boolean same = subject.equals(cs) && (!BidSubjects.ETC.equals(cs)
                || BidTargetKeys.etcKey(s.getBidSubjectEtc()).equals(BidTargetKeys.etcKey(etc)));
        if (same) {
            return;
        }
        if (mapper.updateCaseSubject(bid, subject, etc) != 1) {
            throw coded(409, "SUBJECT_MISMATCH", "공고의 입찰 대상이 목표 건과 다릅니다.");
        }
        audit.record(bid, "CASE_SUBJECT", "OK", CONFIRMED, null, actor, ui);   // 건의 입찰 대상을 바꾼 사람(security C3) — 같은 트랜잭션
    }

    /** 스위치 켬 — 같은 입찰 대상에 '목표 건과 이어지지 않은' 진행 중 건(옛 확정)이 있으면 409(1·2금고로 나눈 뒤 추정이 갈려 같은 공고를 두 번 확정하지 않게). */
    private void requireNoUnlinkedActive(String inst, String subject) {
        for (String c : mapper.selectActiveCaseIdsByInstitution(inst)) {
            if (PrepStage5.isFinal(stageMarks(c)) || links.goalOfCase(inst, c) != null) {
                continue;
            }
            if (subject.equals(subjectOf(c))) {
                throw coded(409, "UNLINKED_ACTIVE", "목표 건과 이어지지 않은 진행 중 제안 건이 있습니다. 입찰 현황판에서 [연결 확인]을 하거나, 끝난 건이면 제안 준비에서 중단해 주세요.");
            }
        }
    }

    /** 기관의 '진행 중(막는 활성)' 건 수 — 상태 6종이면서 탈락·협약 완료가 아님(PrepStage5, 사용자 11-26 ①). */
    private int activeBlockingCount(String inst) {
        int n = 0;
        for (String c : mapper.selectActiveCaseIdsByInstitution(inst)) {
            if (!PrepStage5.isFinal(stageMarks(c))) {
                n++;
            }
        }
        return n;
    }

    private Map<String, String> stageMarks(String bid) {
        Map<String, String> m = new HashMap<>();
        for (PrepBoardCheck k : mapper.selectStageMarksOf(bid)) {
            m.put(k.getColCd(), k.getMarkCd());
        }
        return m;
    }

    private String subjectOf(String bid) {
        BidPrep s = mapper.selectBidSubject(bid);
        return s == null || s.getBidSubjectCd() == null ? BidSubjects.MAIN_BANK : s.getBidSubjectCd();
    }

    private static String subjectOf(BidTarget t) {
        return t.getBidSubjectCd() == null ? BidSubjects.MAIN_BANK : t.getBidSubjectCd();
    }

    /** 입찰 없음 알림(PrepNobidService)은 금고 건에만 — 125 Q3 답 전 권장값. */
    boolean mainSubjectCase(String bid) {
        return BidSubjects.MAIN_BANK.equals(subjectOf(bid));
    }

    /** 건 번호 → 명시 연결된 살아 있는 목표 건 번호(NEXT 125 S3b). 목록·현황판이 같이 쓴다. */
    static Map<String, Integer> targetIndex(List<BidTarget> linked) {
        Map<String, Integer> m = new HashMap<>();
        for (BidTarget t : linked) {
            m.put(t.getBidCaseId(), Integer.valueOf(t.getTargetNo()));
        }
        return m;
    }

    /** CANCELLED(개설 전) → CONFIRMED. 같은 BID_CASE 를 되살리고 이력(CONFIRM, CANCELLED→CONFIRMED)을 남긴다. */
    private void reviveCase(String bid, SysUser me, Actor actor, String now) {
        if (mapper.revive(bid, me.getEmpNo(), now) != 1) {
            throw alreadyActive();
        }
        log(bid, "CONFIRM", CANCELLED, CONFIRMED, null, null, null, me, actor);
    }

    /**
     * 확정 취소(3) — 확정한 사람 또는 그 팀의 영업팀장, CONFIRMED 에서만. 개설 대기면 409 OPEN_PENDING(먼저 회수). 사유 1~200자.
     * NEXT 125 S3b: 잠금 순서 = 건 → 기관(start 와 같다). 상태가 맞지 않으면 기관을 잠그기 전에 끝낸다(확정·되살리기와 엇갈리지 않게).
     * 확정 취소는 늘 목표 건 연결을 푼다(되살릴 때 다른 목표 건과 엇갈리지 않게, security ①) — 같은 트랜잭션의 목표 새 REV.
     */
    @Transactional
    public Map<String, Object> unconfirm(SysUser me, Actor actor, String bidCaseId, PrepIn.Reason in, BoardUiIds.Ui ui) {
        requireSales(me);
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.lockPrep(bidCaseId);   // 첫 DB 문장 = 건 잠금
        if (p == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!WatchGate.isGoal(p) && !watch.isOwner(me.getEmpNo(), p)) {
            throw ApiException.notFound("prep not found");   // 140 C2b D5 — 관심 건의 확정 취소는 ♥ 주인만, 남에게는 존재 은닉
        }
        if (OPEN_PENDING.equals(p.getStateCd())) {
            throw coded(409, "OPEN_PENDING", "개설 신청이 진행 중입니다. 먼저 신청을 회수하세요.");
        }
        if (!CONFIRMED.equals(p.getStateCd())) {
            throw stateChanged();
        }
        if (mapper.lockInstitution(p.getInstitutionId()) == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!hasUnconfirmAuthority(me, p, ownTeamLead(me, p))) {   // 팀장은 자기 팀 건만(사용자 11-27) — 확정됨 건의 팀 = 확정자의 팀
            throw new ApiException(403, "확정한 사람 또는 그 팀의 영업팀장만 확정을 취소할 수 있습니다.");
        }
        String reason = BoardMaterialService.checkedText(in == null ? null : in.getReason(), 200, "사유", true);
        requireTransit(mapper.transit(bidCaseId, CONFIRMED, CANCELLED, me.getEmpNo(), Times.nowIso()));
        log(bidCaseId, "UNCONFIRM", CONFIRMED, CANCELLED, null, null, reason, me, actor);
        if (links.unlinkOnEnd(p.getInstitutionId(), bidCaseId, actor, ui) > 0) {
            audit.record(bidCaseId, "TARGET_UNLINK", "OK", CONFIRMED, null, actor, ui);   // 감사 대칭(security) — 같은 트랜잭션
        }
        return stateOut(bidCaseId, CANCELLED);
    }

    /**
     * 중단(미참여) — 개설 뒤(IN_PROGRESS·WRITABLE·WRITING) 이 건 팀의 영업팀장만(11-27), 사유 필수, 결재 없음(사용자 결정 2026-11-10). 사전준비 승인 중이면 409 PLAN_PENDING.
     * 활성 담당 배정은 전부 해제한다(ACTIVE_YN=0, RELEASED_BY/AT, 배정 이력 RELEASE 행 — 쓰기 권한 회수, 사용자 결정 2026-11-11). 행은 지우지 않는다.
     * 대기 중이던 담당자 변경 신청은 GROUP_VER 증가로 무효가 된다(승인하면 409 GROUP_VER_CHANGED). 과제 행·작업(TASKS)은 그대로 둔다(기록 보존).
     * TODO: 작성 중(WRITING)에 만든 세 팀 작업·이사회 제출 대기 신청의 정리는 후속.
     * 12-13: 단추 종류(PrepStage5.stopKind) — 협약 완료면 409 CASE_CONTRACTED, 본문 stop_kind(선택)가 다르면 409 STOP_KIND_CHANGED, SUBMIT_END 는 end_reason_cd 필수(그 밖은 오면 400).
     * NEXT 125 S3b: 잠금 순서 = 건 → 기관(중단할 수 없는 상태면 기관을 잠그지 않는다). 탈락·협약 완료로 끝나지 않은 건만 목표 건 연결을 푼다
     * (끝난 건은 연결을 남겨 성과 근거·GOAL_CONTRACTED 를 지킨다. 개설 뒤 중단 건은 되살릴 수 없어 엇갈리지 않는다).
     */
    @Transactional
    public Map<String, Object> abort(SysUser me, Actor actor, String bidCaseId, PrepIn.Reason in, BoardUiIds.Ui ui) {
        boolean wellFormed = bidCaseId != null && !bidCaseId.isEmpty() && bidCaseId.length() <= 64;
        BidPrep lk;
        if (!isLead(me)) {
            // 140 C2b D5 — 관심 건은 ♥ 주인이 중단한다(팀장은 그 건을 못 본다, Q-15·17). 건 잠금이 첫 DB 문장이다.
            // 목표 건·남의 건·없는 건은 지금처럼 같은 403(존재를 구분하지 않는다).
            lk = isSales(me) && wellFormed ? mapper.lockPrep(bidCaseId) : null;
            if (lk == null || !watch.isOwner(me.getEmpNo(), lk)) {
                throw new ApiException(403, "중단은 영업팀장만 할 수 있습니다.");
            }
        } else {
            lk = wellFormed ? mapper.lockPrep(bidCaseId) : null;   // 첫 DB 문장 = 건 잠금(건 → 기관)
        }
        if (lk != null && ABORTABLE.contains(lk.getStateCd()) && mapper.lockInstitution(lk.getInstitutionId()) == null) {
            throw ApiException.notFound("prep not found");
        }   // 중단할 수 없는 상태면 기관을 잠그지 않는다 — 아래 판정이 그대로 404·403·409 를 낸다(되살리기와 엇갈리지 않게)
        BidPrep p = visible(me, bidCaseId);   // 다른 팀 진행 중 건은 없는 건과 같은 404(열람 규칙 11-27)
        if (WatchGate.isGoal(p) ? !assignments.leadsCaseTeam(me, p) : !watch.isOwner(me.getEmpNo(), p)) {   // 사용자 11-27 — 중단은 이 건 팀의 영업팀장만(확정됨처럼 볼 수는 있는 건은 403). 관심 건은 ♥ 주인만(140 C2b)
            throw new ApiException(403, "중단은 이 건 팀의 영업팀장만 할 수 있습니다.");
        }
        if (APPROVAL_PENDING.equals(p.getStateCd())) {
            throw coded(409, "PLAN_PENDING", "사전준비 승인 요청이 진행 중입니다. 먼저 회수하거나 반려된 뒤 중단하세요.");
        }
        if (submits.hasPendingLocked(bidCaseId)) {   // 잠금 읽기(건 행은 위에서 잠겼다) — security M5 ① — 결재 중 제출 확인이 고아로 남지 않게
            throw coded(409, "SUBMIT_PENDING", "제안서 제출 팀장 확인이 진행 중입니다. 먼저 요청을 취소하거나 결과가 난 뒤 중단하세요.");
        }
        if (submits.hasReopenPendingLocked(bidCaseId)) {   // 확정 취소 결재가 고아로 남지 않게(SUBMIT_PENDING 과 같은 이유)
            throw coded(409, "REOPEN_PENDING", "확정 취소 결재가 진행 중입니다. 먼저 요청을 취소하거나 결과가 난 뒤 중단하세요.");
        }
        if (!IN_PROGRESS.equals(p.getStateCd()) && !WRITABLE.equals(p.getStateCd()) && !WRITING.equals(p.getStateCd())) {
            throw stateChanged();
        }
        // 12-13 Q1~Q3 — 단추 종류는 잠근 건의 손 체크로 다시 판정한다(viewer.stop_kind 와 같은 함수). 결과·협약 칸 저장은 건 행 잠금을
        // 먼저 잡고(PrepBoardService C1), 제출 칸은 위에서 결재 중을 막았으므로 이 사이에 바뀌지 않는다.
        Map<String, String> marks = stageMarks(bidCaseId);
        String stopKind = PrepStage5.stopKind(p.getStateCd(), marks);
        if (PrepStage5.SK_NONE.equals(stopKind)) {   // Q2ⓐ — 협약 완료 건은 단추를 숨기고 서버도 거절
            throw coded(409, "CASE_CONTRACTED", "협약까지 끝난 건은 중단하지 않습니다.");
        }
        requireSameStopKind(in == null ? null : in.getStopKind(), stopKind);
        String endReason = endReasonOf(stopKind, in == null ? null : in.getEndReasonCd());
        String reason = BoardMaterialService.checkedText(in == null ? null : in.getReason(), 200, "사유", true);
        String now = Times.nowIso();
        requireTransit(mapper.transit(bidCaseId, p.getStateCd(), CANCELLED, me.getEmpNo(), now));
        int verified = BoardMaterialService.verified(actor);
        mapper.insertStopLog(bidCaseId, p.getStateCd(), reason, stopKind, endReason, me.getEmpNo(), verified, now);
        // N1(security 11-11): 해제는 조건부 UPDATE 한 문장이다(읽은 뒤 사람별로 풀지 않는다 — 동시 담당자 추가를 놓치지 않게). 이력은 그 문장이
        // 방금 해제한 행(RELEASED_BY·RELEASED_AT 이 이번 것)을 같은 트랜잭션에서 다시 읽어 남긴다. 위 상태 전이가 BID_PREP 행을 잠가 두었으므로
        // 동시 담당자 변경 승인(applyChange)은 이 뒤 PREP_CANCELLED 409 로 끝난다.
        if (assignMapper.updateReleaseAll(bidCaseId, me.getEmpNo(), now) > 0) {
            for (BidAssigneeView v : assignMapper.selectReleasedAt(bidCaseId, me.getEmpNo(), now)) {
                assignMapper.insertLog(bidCaseId, BidAssignmentService.ACTION_RELEASE, v.getEmpNo(), null,
                        ABORT_RELEASE_REASON, me.getEmpNo(), verified, now);
            }
        }
        mapper.bumpAssignVersion(bidCaseId, me.getEmpNo(), now);
        if (!PrepStage5.keepsLinkOnStop(marks) && links.unlinkOnEnd(p.getInstitutionId(), bidCaseId, actor, ui) > 0) {   // 협약 무산도 연결 유지(12-13)
            audit.record(bidCaseId, "TARGET_UNLINK", "OK", p.getStateCd(), null, actor, ui);   // 감사 대칭(security) — 같은 트랜잭션
        }
        return stateOut(bidCaseId, CANCELLED);
    }

    /** 기관 제출일 적기(12-07) — PrepSubmitService 로 넘긴다. PrepController 생성자를 늘리지 않으려는 위임(시험이 컨트롤러를 직접 만든다). */
    public Map<String, Object> submittedOn(SysUser me, Actor actor, String bidCaseId, PrepIn.SubmitDate in, BoardUiIds.Ui ui) {
        return submits.setSubmittedOn(me, actor, bidCaseId, in, ui);
    }

    // ── 개설 신청·승인(BID_OPEN) ─────────────────────────────────────────

    /** 검증을 통과한 개설 신청 계획 — 결재자까지 서버가 정한다. */
    public static final class OpenPlan {
        private final String bidCaseId;
        private final String institutionName;
        private final List<String> nominees;
        private final String comment;
        private final SysUser approver;

        OpenPlan(String bidCaseId, String institutionName, List<String> nominees, String comment, SysUser approver) {
            this.bidCaseId = bidCaseId;
            this.institutionName = institutionName;
            this.nominees = nominees;
            this.comment = comment;
            this.approver = approver;
        }

        public String getBidCaseId() { return bidCaseId; }
        public String getInstitutionName() { return institutionName; }
        public List<String> getNominees() { return nominees; }
        public String getComment() { return comment; }
        public SysUser getApprover() { return approver; }
    }

    /**
     * 개설 신청 검증 + 결재자 계산(쓰기 없음). 순서: 자격(403, 영업팀·영업팀장) → 건(404) → 상태(409 OPEN_PENDING·STATE_CHANGED) →
     * 지명(400: 1~10명·활성·영업팀/영업팀장만·영업부장 불가·중복) → 의견(400/422) → 결재자(400 APPROVER_NOT_RESOLVED).
     * 신청자나 지명자 중 영업팀장이 있으면 영업부장이 결재한다(019 규칙 재사용).
     */
    @Transactional(readOnly = true)
    public OpenPlan planOpen(String bidCaseId, List<String> empNos, String comment, SysUser me) {
        return planOpen(bidCaseId, empNos, comment, null, me);
    }

    /** approverPick: 화면이 보낸 승인할 팀장 사번(선택) — 서버가 정한 사람과 다르면 400 APPROVER_INVALID(다른 팀 팀장 선택 우회 차단). */
    @Transactional(readOnly = true)
    public OpenPlan planOpen(String bidCaseId, List<String> empNos, String comment, String approverPick, SysUser me) {
        requireSales(me);   // 역할 검사가 건 조회(404)보다 먼저 — 없는 건과 있는 건을 403 으로 구분하지 못하게(security F4)
        if (!openApproval.isOn()) {   // 사용자 11-25(NEXT 114): 새 개설 신청 없음 — 이미 올라간 건의 결재·회수는 그대로(applyOpen·afterOpenEnded)
            throw coded(409, "OPEN_APPROVAL_CLOSED", "개설 신청(팀장 결재)은 없어졌습니다. 담당자를 지정하면 바로 사전준비가 시작됩니다.");
        }
        BidPrep p = require(bidCaseId);
        watch.requireNoWatchApproval(p);   // 140 C2 D3 — 관심 건은 개설 결재를 올리지 않는다
        if (OPEN_PENDING.equals(p.getStateCd())) {
            throw coded(409, "OPEN_PENDING", "이미 개설 신청이 진행 중입니다.");
        }
        if (!CONFIRMED.equals(p.getStateCd())) {
            throw stateChanged();
        }
        List<String> targets = assignments.validateTargets(empNos);
        assignments.requireSameTeam(assignments.teamOfConfirmer(p.getConfirmedBy()), targets);   // 확정자의 팀만(사용자 11-27, security 하-2) — 스위치를 켜도 다른 팀 지명 우회 없음
        String note = BoardMaterialService.checkedText(comment, 200, "의견", false);
        boolean leadInvolved = isLead(me);
        for (String e : targets) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null && isLead(u)) {
                leadInvolved = true;
            }
        }
        // 팀장 관련 건은 영업부장(기존 규칙), 아니면 신청자와 같은 팀 영업팀장만(사용자 11-23 Q-2026-11-20-01) — 다른 팀 팀장으로 넘기지 않는다.
        SysUser approver = leadInvolved ? assignments.resolveApprover(me, true) : assignments.sameTeamLead(me);
        if (approver == null) {
            throw coded(400, "APPROVER_NOT_RESOLVED", "같은 팀 영업팀장을 정할 수 없습니다 — 시스템 관리자에게 상위 결재자(팀장) 지정을 요청하세요.");
        }
        String pick = approverPick == null ? "" : approverPick.trim();
        if (!pick.isEmpty() && !pick.equals(approver.getEmpNo())) {   // 다른 팀 팀장 선택 우회 차단(security 11-19 발견 2)
            throw coded(400, "APPROVER_INVALID", "승인할 팀장이 바뀌었습니다. 화면을 새로 고친 뒤 다시 신청하세요.");
        }
        return new OpenPlan(bidCaseId, mapper.selectInstitutionNameByBid(bidCaseId), targets, note, approver);
    }

    /** 결재 요청 행을 만든 뒤 호출 — CONFIRMED → OPEN_PENDING 조건부 전이와 요청 번호 기록. 0행이면 409(호출 트랜잭션이 롤백). */
    @Transactional
    public void claimOpen(OpenPlan plan, Long reqId, SysUser me, Actor actor) {
        if (mapper.transitOpenReq(plan.getBidCaseId(), CONFIRMED, OPEN_PENDING, reqId, me.getEmpNo(), Times.nowIso()) != 1) {
            throw coded(409, "OPEN_PENDING", "이미 개설 신청이 진행 중이거나 상태가 바뀌었습니다.");
        }
        log(plan.getBidCaseId(), "OPEN_SUBMIT", CONFIRMED, OPEN_PENDING, null, reqId, null, me, actor);
    }

    // ── 사전준비 시작(결재 없는 담당자 지정, 사용자 11-25 NEXT 114) ─────────────

    /**
     * 사전준비 시작 — CONFIRMED → IN_PROGRESS. 결재 없이 확정한 사람(또는 확정자의 같은 팀 영업팀장)이 담당자 1~10명을 정하면 바로 시작하고,
     * 확정자의 같은 팀 영업팀장에게 알림 쪽지를 보낸다(시작한 사람·확정자·지명자에 팀장이 있으면 영업부장에게도 — 옛 결재자 규칙과 같은 대상).
     * 순서: 역할(403) → 스위치(409) → 건 잠금(404) → 상태(409 OPEN_PENDING·STATE_CHANGED) → 권한(403 확정자·확정자의 같은 팀 팀장) → 기관 잠금 →
     * 목표 조건(409 NOT_GOAL_TARGET·GOAL_CHANGE_PENDING — 소급하지 않은 목표 밖 옛 확정 건이 결재 없이 시작되지 않게) → 지명(400) → 의견(400/422)
     * → 알림 받을 사람(409 NOTIFY_TARGET_NOT_RESOLVED, fail-closed — 결재를 대신하는 감독 장치가 소리 없이 빠지지 않게)
     * → 같은 팀(400 ASSIGNEE_OTHER_TEAM·409 TEAM_NOT_RESOLVED, 확정자의 팀만 — 사용자 11-27)
     * → 전이·배정·과제·이력·알림·성공 감사 줄(한 트랜잭션, 하나라도 실패하면 모두 되돌아간다).
     * ⚠️ 첫 DB 읽기는 잠금 읽기(lockPrep)다 — 이 위에 일반 SELECT 를 끼우지 않는다(MySQL RR 첫 일관 읽기, confirm 의 qa P3-8 과 같은 이유).
     * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지 아님). 오류 문구에 사번·이름·기관명을 싣지 않는다.
     * 성공 감사 줄(BID_PREP_ACT OK)은 여기서 같은 트랜잭션으로 쓴다(PrepAudit 16–17 선례) — 컨트롤러는 실패 줄만 남긴다.
     */
    @Transactional
    public Map<String, Object> start(SysUser me, Actor actor, String bidCaseId, PrepIn.Open in, BoardUiIds.Ui ui) {
        requireSales(me);
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.lockPrep(bidCaseId);
        if (openApproval.isOn() && WatchGate.isGoal(p)) {   // p == null 도 isGoal — 지금과 같은 409. 관심 건은 개설 결재가 없다(140 C2b D3)
            throw coded(409, "OPEN_APPROVAL_ON", "지금은 개설 신청(팀장 결재)으로 사전준비를 시작합니다.");
        }
        if (p == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!WatchGate.isGoal(p) && !watch.insider(me.getEmpNo(), p)) {
            throw ApiException.notFound("prep not found");   // 140 C2b — 관심 건은 ♥ 주인·활성 담당만 안다(존재 은닉, 상태·권한 판정보다 먼저)
        }
        if (OPEN_PENDING.equals(p.getStateCd())) {
            throw coded(409, "OPEN_PENDING", "개설 신청(결재)이 진행 중입니다. 결재가 끝나거나 회수된 뒤 다시 하세요.");
        }
        if (!CONFIRMED.equals(p.getStateCd())) {
            throw stateChanged();   // 상태가 맞지 않으면 기관을 잠그기 전에 끝낸다(잠금 순서 BID_PREP→INSTITUTIONS 가 되살리기와 엇갈리지 않게)
        }
        if (!hasStartAuthority(me, p)) {
            throw new ApiException(403, "확정한 사람 또는 그 팀의 영업팀장만 사전준비를 시작할 수 있습니다.");
        }
        if (mapper.lockInstitution(p.getInstitutionId()) == null) {
            throw ApiException.notFound("prep not found");
        }
        String blocked = startBlocked(p);   // 목표 건 = 기존 판정(NEXT 125 S3b, qa P1-2), 관심 건 = 스위치·♥ 연결(140 C2b)
        if (blocked != null) {
            throw coded(409, blocked, startBlockedMsg(blocked));
        }
        boolean watchCase = !WatchGate.isGoal(p);
        List<String> targets = watchCase ? watchSoloTargets(me, in == null ? null : in.getEmpNos())   // 12-11 — 관심 건은 주인 혼자(emp_nos 생략 가능)
                : assignments.validateTargets(in == null ? null : in.getEmpNos());
        String note = BoardMaterialService.checkedText(in == null ? null : in.getComment(), 200, "의견", false);
        Set<String> notifyTo = watchCase ? watchNotifyTargets(me, targets) : startNotifyTargets(me, p, targets);   // 목표 건은 못 정하면 409(쓰기 전). 관심 건은 담당자에게만(D4)
        assignments.requireSameTeam(assignments.teamOfConfirmer(p.getConfirmedBy()), targets);   // 확정자의 팀만(사용자 11-27) — 400 ASSIGNEE_OTHER_TEAM·409 TEAM_NOT_RESOLVED, 쓰기 전
        String now = Times.nowIso();
        requireTransit(mapper.markStarted(bidCaseId, me.getEmpNo(), now));
        int verified = BoardMaterialService.verified(actor);
        assignments.assignInitial(bidCaseId, targets, me.getEmpNo(), verified, null);   // 머리 행이 이미 있으면 409 ASSIGNED_ALREADY(롤백)
        for (BidPrepTask def : mapper.selectEnabledDefs()) {
            mapper.insertTask(bidCaseId, def);
        }
        // 178 — 작업함 작업은 제안서 담당자 배정 반영 때(ProposalTeamTaskSync.ensureProposalTasks). 개설 때 만들지 않는다
        log(bidCaseId, OPEN_START, CONFIRMED, IN_PROGRESS, null, null, note, me, actor);   // 의견은 사유 칸 — 공개 범위는 canSeeReason(팀장·부장)
        sendStartNotice(me, bidCaseId, targets, notifyTo, watchCase);
        audit.record(bidCaseId, OPEN_START, "OK", CONFIRMED, null, actor, ui);   // 같은 트랜잭션 — 감사 줄이 실패하면 시작 전체가 되돌아간다(500)
        Map<String, Object> out = stateOut(bidCaseId, IN_PROGRESS);
        out.put("assignee_count", targets.size());
        out.put("notified_count", notifyTo.size());
        out.put("can_view", canSee(me, mapper.selectPrep(bidCaseId)));   // 같은 트랜잭션의 새 상태·배정으로 판정 — 시작한 영업팀원이 담당이 아니면 false(11-27)
        return out;
    }

    /**
     * 시작 알림을 받을 사람 — 확정자의 같은 팀 영업팀장(수동 지정 결재선의 같은 팀 팀장만, 다른 팀 팀장으로 넘기지 않음)
     * + 시작한 사람·확정자·지명자 중 영업팀장이 있으면 영업부장(옛 결재자 규칙). 시작한 본인은 뺀다.
     * 하나도 못 정하면 409 NOTIFY_TARGET_NOT_RESOLVED(사번·이름을 싣지 않는다).
     */
    private Set<String> startNotifyTargets(SysUser me, BidPrep p, List<String> targets) {
        SysUser confirmer = p.getConfirmedBy() == null ? null : users.selectByEmpNo(p.getConfirmedBy());
        boolean leadInvolved = isLead(me) || (confirmer != null && isLead(confirmer));
        for (String e : targets) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null && isLead(u)) {
                leadInvolved = true;
            }
        }
        Set<String> to = new LinkedHashSet<>();
        if (confirmer != null && !isLead(confirmer)) {
            SysUser lead = assignments.sameTeamLead(confirmer);
            if (lead != null) {
                to.add(lead.getEmpNo());
            }
        }
        if (leadInvolved) {
            try {
                to.add(assignments.resolveApprover(me, true).getEmpNo());
            } catch (ApiException e) {
                // 영업부장을 정하지 못하면 그 몫만 건너뛴다 — 아래에서 받을 사람이 하나도 없을 때만 막는다
            }
        }
        to.remove(me.getEmpNo());
        if (to.isEmpty()) {
            throw coded(409, "NOTIFY_TARGET_NOT_RESOLVED", NOTIFY_TARGET_MSG);
        }
        return to;
    }

    /**
     * 담당자 변경 공통 관문(사용자 12-08) — 목표 건 결재형({@link ApprovalRequestService#submitPrepAssigneeChange})과 관심 건 즉시형({@link #changeAssignees})이 같이 쓴다.
     * 순서·응답은 11-25 그대로: 영업 역할 아님 403 → 사전준비 행 잠금·열람(못 보면 404) → 기획 승인 대기 409 PLAN_PENDING → 상태 409 →
     * 지금 담당자가 아니면 목표 건은 이 건의 영업팀장(security 11-25 F1), 관심 건은 ♥ 주인(140 C2b D5)만, 아니면 403. 반환 = 잠근 사전준비 행.
     */
    @Transactional
    public BidPrep lockForAssigneeChange(SysUser me, String bidCaseId) {
        requireSales(me);
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.lockPrep(bidCaseId);
        if (p == null || !canSee(me, p)) {
            throw ApiException.notFound("prep not found");
        }
        String before = p.getStateCd();
        if (APPROVAL_PENDING.equals(before)) {
            throw coded(409, "PLAN_PENDING", "기획 승인을 기다리는 중에는 담당자를 바꿀 수 없습니다. 승인이 끝나거나 요청을 회수한 뒤 다시 하세요.");
        }
        if (!IN_PROGRESS.equals(before) && !WRITABLE.equals(before) && !WRITING.equals(before)) {
            throw stateChanged();
        }
        List<String> current = assignments.activeEmpNos(bidCaseId);
        if (!current.contains(me.getEmpNo())) {
            boolean allowed = WatchGate.isGoal(p) ? isLead(me) && isCaseLead(me, p, current) : watch.isOwner(me.getEmpNo(), p);   // 관심 건은 ♥ 주인(140 C2b D5)
            if (!allowed) {
                throw new ApiException(403, "담당자 변경은 지금 담당자 또는 이 건의 영업팀장만 할 수 있습니다.");
            }
        }
        return p;
    }

    /**
     * 영업 담당 변경이 결재 승인으로 반영됐을 때(사용자 12-08) — 들어온 사람·빠진 사람에게 쪽지(처리한 본인 제외).
     * 기관명과 지정·해제만 싣는다(사유·다른 사람 사번·이름 없음). 승인과 같은 트랜잭션.
     */
    @Transactional
    public void notifyAssigneeApplied(String bidCaseId, List<String> added, List<String> removed, SysUser decider) {
        notifyAssigneeApplied(bidCaseId, added, removed, decider, false);
    }

    /** auto = 시연 건너뛰기 반영(NEXT 172 P1) — 본문 끝에 '(시연 자동 승인)'. 보낸 사람은 그대로 결재자(12-11 사용자 결정). */
    @Transactional
    public void notifyAssigneeApplied(String bidCaseId, List<String> added, List<String> removed, SysUser decider, boolean auto) {
        String tail = auto ? " (" + TargetChangeService.AUTO_LABEL + ")" : "";
        String name = mapper.selectInstitutionNameByBid(bidCaseId);
        String inst = name == null ? "" : name;
        for (String emp : added) {
            if (!emp.equals(decider.getEmpNo())) {
                notes.create(emp, KIND_START_NOTICE, "[담당자 지정] '" + inst + "' 건의 영업 담당으로 지정되었습니다." + tail,
                        null, null, null, null, decider.getName());
            }
        }
        for (String emp : removed) {
            if (!emp.equals(decider.getEmpNo())) {
                notes.create(emp, KIND_START_NOTICE, "[담당자 해제] '" + inst + "' 건의 영업 담당에서 해제되었습니다." + tail,
                        null, null, null, null, decider.getName());
            }
        }
    }

    /** 이 사람이 지금 이 건 상세를 볼 수 있나 — 담당자 변경 응답의 can_view(스스로 빠졌으면 false, 11-27). */
    public boolean canViewPrep(SysUser me, String bidCaseId) {
        BidPrep p = bidCaseId == null ? null : mapper.selectPrep(bidCaseId);
        return p != null && canSee(me, p);
    }

    /**
     * 관심 건(♥) 담당자 변경 — 결재 없이 바로 반영하고 쪽지함으로 알린다(11-25 규칙. 관심 건은 결재를 올리지 않는다, 140 C2 D3).
     * 목표 건은 12-08부터 팀장 결재라 여기 오면 409 USE_ASSIGNEE_APPROVAL(방어 — 컨트롤러는 결재 서비스로 보낸다).
     * 받는 사람: 새로 들어온 사람·빠진 사람·남은 담당자(바꾼 본인 제외, 팀장·부장에게는 보내지 않는다 — 140 C2b D4). 쪽지에는 인원 수만.
     * 성공 감사 줄은 같은 트랜잭션(security 11-25 F2).
     */
    @Transactional
    public Map<String, Object> changeAssignees(SysUser me, Actor actor, String bidCaseId, PrepIn.AssigneeChange in, BoardUiIds.Ui ui) {
        BidPrep p = lockForAssigneeChange(me, bidCaseId);
        if (WatchGate.isGoal(p)) {
            throw coded(409, "USE_ASSIGNEE_APPROVAL", "목표 건의 담당자 변경은 팀장 결재로 합니다. 화면을 새로 고친 뒤 다시 하세요.");
        }
        return directBody(p, me, actor, bidCaseId, in, ui, false);
    }

    /** 사용자 12-22 — 목표 건 같은 팀 즉시 변경. 판정은 호출자(ApprovalRequestService)가 잠금 뒤에 했다. 관문은 다시 지난다(재진입 잠금). */
    @Transactional
    public Map<String, Object> changeAssigneesGoalTeam(SysUser me, Actor actor, String bidCaseId, PrepIn.AssigneeChange in, BoardUiIds.Ui ui) {
        BidPrep p = lockForAssigneeChange(me, bidCaseId);
        if (!WatchGate.isGoal(p)) {
            throw stateChanged();
        }
        return directBody(p, me, actor, bidCaseId, in, ui, true);
    }

    private Map<String, Object> directBody(BidPrep p, SysUser me, Actor actor, String bidCaseId, PrepIn.AssigneeChange in, BoardUiIds.Ui ui, boolean goalTeam) {
        String before = p.getStateCd();
        String reason = BoardMaterialService.checkedText(in == null ? null : in.getReason(), 200, "변경 사유", true);
        if (!Pii.scan(reason).isEmpty()) {
            throw new ApiException(422, "사유에 개인정보로 보이는 값이 있습니다. 지우고 다시 입력하세요.");   // 검출값은 싣지 않는다
        }
        if (!goalTeam) {
            requireWatchSoloChange(p, in);   // 12-11 ②③ — 쓰기 전 400(관심 건만: 목표 건 같은 팀 즉시형에는 부르지 않는다)
        }
        Map<String, List<String>> r = assignments.changeDirect(bidCaseId, in == null ? null : in.getAddEmpNos(),
                in == null ? null : in.getRemoveEmpNos(), reason, me, actor, ui);
        List<String> added = r.get("added");
        List<String> removed = r.get("removed");
        List<String> remaining = r.get("remaining");
        Set<String> to = new LinkedHashSet<>();
        to.addAll(added);
        to.addAll(removed);
        to.addAll(remaining);
        if (goalTeam) {   // 결재를 없앤 대신 이 팀 영업팀장도 안다(12-22)
            Set<String> team = assignments.salesTeamEmpNos(me);
            if (team != null) {
                to.addAll(assignments.activeLeadsOf(team));
            }
        }
        to.remove(me.getEmpNo());
        String inst = mapper.selectInstitutionNameByBid(bidCaseId);
        String body = "[담당자 변경] " + me.getName() + "님이 '" + (inst == null ? "" : inst) + "' 담당자를 바꿨습니다(추가 "
                + added.size() + "명, 해제 " + removed.size() + "명, 현재 " + remaining.size() + "명). [영업 추진 준비 › 대시보드]에서 확인하세요.";
        for (String emp : to) {
            notes.create(emp, KIND_START_NOTICE, body, null, null, null, null, me.getName());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mode", "DIRECT");
        out.put("bid_case_id", bidCaseId);
        out.put("added_count", added.size());
        out.put("removed_count", removed.size());
        out.put("assignee_count", remaining.size());
        out.put("notified_count", to.size());
        out.put("can_view", canViewPrep(me, bidCaseId));   // 스스로 빠졌거나 담당이 모두 다른 팀이 되면 상세는 더 못 본다(11-27)
        audit.record(bidCaseId, "ASSIGNEE_CHANGE", "OK", before, goalTeam ? "DIRECT_TEAM" : null, actor, ui);   // 같은 트랜잭션 — 감사 줄이 실패하면 변경 전체가 되돌아간다
        return out;
    }

    /** 이 건에 진행 중(PENDING)인 담당자 변경 결재 번호 — 끝난(반려·취소·승인) 요청의 낡은 선점이면 null. */
    private Long pendingAssigneeChange(String bid) {
        BidAssignCase c = assignMapper.selectCase(bid);
        Long id = c == null ? null : c.getPendingReqId();
        if (id == null) {
            return null;
        }
        ApprovalRequest r = requests.selectById(id);
        return r != null && "PENDING".equals(r.getStatus()) ? id : null;
    }

    /** 이 건의 팀장인가 — 확정자 또는 지금 담당자 중 누군가의 같은 팀 영업팀장이 나(사전준비 시작 권한과 같은 결재선 기준). */
    private boolean isCaseLead(SysUser me, BidPrep p, List<String> current) {
        if (hasStartAuthority(me, p)) {
            return true;
        }
        for (String e : current) {
            SysUser u = users.selectByEmpNo(e);
            if (u == null || isLead(u)) {
                continue;
            }
            SysUser lead = assignments.sameTeamLead(u);
            if (lead != null && lead.getEmpNo().equals(me.getEmpNo())) {
                return true;
            }
        }
        return false;
    }

    /** 140 C2b D4 — 관심 건 시작 알림은 지정 담당자에게만(시작한 본인 제외, 팀장·부장 없음). 받을 사람이 없어도 막지 않는다(혼자 담당). */
    private static Set<String> watchNotifyTargets(SysUser me, List<String> targets) {
        Set<String> to = new LinkedHashSet<>(targets);
        to.remove(me.getEmpNo());
        return to;
    }

    private void sendStartNotice(SysUser me, String bid, List<String> targets, Set<String> to, boolean watchCase) {
        String inst = mapper.selectInstitutionNameByBid(bid);
        String body = watchCase
                ? "[관심 기관 제안 준비 시작] " + me.getName() + "님이 '" + (inst == null ? "" : inst)
                        + "' 제안 사전준비를 시작했습니다(담당자 " + targets.size() + "명). 제안 준비의 '관심 기관' 묶음에서 확인하세요."
                : "[사전준비 시작] " + me.getName() + "님이 '" + (inst == null ? "" : inst)
                        + "' 제안 사전준비를 시작했습니다(담당자 " + targets.size() + "명). [영업 추진 준비 › 대시보드]에서 확인하세요.";
        for (String emp : to) {
            notes.create(emp, KIND_START_NOTICE, body, null, null, null, null, me.getName());   // institution_id 를 싣지 않는다(타임라인에 섞이지 않게)
        }
    }

    /**
     * 사전준비 시작 권한(상태 무관, security 11-25 ①) — 영업팀·영업팀장 중 확정한 사람 본인, 또는 확정자의 같은 팀 영업팀장
     * (sameTeamLead(확정자) 가 나). 다른 팀 팀장·영업부장·디자이너는 없다. 확정자가 영업팀장이면 본인만(다른 팀장 불가).
     */
    boolean hasStartAuthority(SysUser me, BidPrep p) {
        if (!isSales(me)) {
            return false;
        }
        if (!WatchGate.isGoal(p)) {
            return me.getEmpNo().equals(p.getOriginEmpNo());   // 140 C2b D5 — 관심 건은 ♥ 주인만 시작한다(팀장 대행 없음)
        }
        if (me.getEmpNo().equals(p.getConfirmedBy())) {
            return true;
        }
        if (!isLead(me) || p.getConfirmedBy() == null) {
            return false;
        }
        SysUser confirmer = users.selectByEmpNo(p.getConfirmedBy());
        if (confirmer == null || isLead(confirmer)) {
            return false;
        }
        SysUser lead = assignments.sameTeamLead(confirmer);
        return lead != null && lead.getEmpNo().equals(me.getEmpNo());
    }

    /** 개설 신청이 반려·회수로 끝났을 때 — OPEN_PENDING(그 요청)이면 CONFIRMED 로 되돌린다. 이미 다른 상태면 아무것도 하지 않는다. */
    @Transactional
    public void afterOpenEnded(Long reqId, String bidCaseId, String event, String reason, SysUser by, int verified) {
        if (bidCaseId == null || bidCaseId.isEmpty()) {
            return;
        }
        String now = Times.nowIso();
        if (mapper.endOpen(bidCaseId, reqId, by.getEmpNo(), now) == 1) {
            mapper.insertLog(bidCaseId, event, OPEN_PENDING, CONFIRMED, null, reqId, clip(reason), by.getEmpNo(), verified, now);
        }
    }

    /**
     * 개설 승인 후처리(같은 트랜잭션 — 예외를 던지면 승인까지 되돌아간다). 승인자는 영업팀장·영업부장이고 지명자가 아니어야 하며,
     * 팀장이 관련된 건(신청자·지명자 중 영업팀장)은 영업부장만 승인한다. 지명자는 이때 처음 담당자로 배정된다(assignInitial).
     */
    @Transactional
    public String applyOpen(ApprovalRequest r, SysUser decider, Actor actor) {
        JsonNode p = readJson(r.getPayload());
        String bid = p.path("bid_case_id").asText("");
        List<String> nominees = textList(p.path("nominee_emp_nos"));
        String d = decider.getEmpNo();
        String principal = stepApprover(r);
        SysUser requester = users.selectByEmpNo(r.getRequesterEmpNo());
        // 결재 단계 결재자가 아니면 대결 — 팀장이 등록한 같은 팀 수석차장만(사용자 11-23 밤, eligibility 와 같은 판정을 다시 본다)
        boolean viaDeputy = principal != null && !principal.equals(d);
        boolean allowed = viaDeputy ? mayDeputizeOpen(r, requester, decider, principal) : (isLead(decider) || isHead(decider));
        if (!allowed || nominees.contains(d)) {
            throw new ApiException(403, "이 개설 신청을 승인할 수 없습니다.");   // 승인자=지명자 방어(security A)
        }
        BidPrep prep = bid.isEmpty() ? null : mapper.selectPrep(bid);
        if (prep == null || !OPEN_PENDING.equals(prep.getStateCd())
                || prep.getOpenReqId() == null || prep.getOpenReqId().longValue() != r.getReqId().longValue()) {
            throw stateChanged();
        }
        List<String> targets;
        try {
            targets = assignments.validateTargets(nominees);   // 상신 뒤 비활성·역할 변경 재검사
        } catch (ApiException e) {
            throw coded(409, "NOMINEE_CHANGED", "지명한 담당자의 상태가 신청 이후 바뀌어 승인할 수 없습니다. 반려하거나 회수하고 다시 신청하세요.");
        }
        Set<String> confirmerTeam = assignments.teamOfConfirmer(prep.getConfirmedBy());   // 승인 시점 재검사(security 11-27 하-2) — 신청 뒤 결재선이 바뀌어 다른 팀이 되면 승인째 되돌린다
        if (confirmerTeam == null || !confirmerTeam.containsAll(targets)) {
            throw coded(409, BidAssignmentService.ASSIGNEE_TEAM_CHANGED, BidAssignmentService.TEAM_CHANGED_MSG);
        }
        boolean leadInvolved = requester == null || isLead(requester);   // 알 수 없으면 보수적으로 부장만
        for (String e : targets) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null && isLead(u)) {
                leadInvolved = true;
            }
        }
        if (leadInvolved && !isHead(decider)) {
            throw coded(409, "APPROVER_ROLE_MISMATCH",
                    "영업팀장이 관련된 개설 신청은 영업부장만 승인할 수 있습니다. 반려하거나 회수하고 다시 신청하세요.");
        }
        if (!isHead(decider)) {   // 영업팀장(또는 그 대결 수석차장)이 승인할 때 — 결재 단계 팀장이 지금도 신청자의 같은 팀 팀장이어야 한다(Q-2026-11-20-01)
            SysUser own = assignments.sameTeamLead(requester);   // leadInvolved=false 이므로 requester 는 null 아님
            if (own == null || principal == null || !own.getEmpNo().equals(principal)) {
                throw coded(409, "APPROVER_TEAM_MISMATCH",
                        "신청 이후 신청자의 팀장(결재선)이 바뀌어 승인할 수 없습니다. 반려하거나, 신청자가 회수한 뒤 다시 신청하세요.");
            }
        }
        String now = Times.nowIso();
        requireTransit(mapper.markOpened(bid, r.getReqId(), d, now));
        int verified = BoardMaterialService.verified(actor);
        assignments.assignInitial(bid, targets, d, verified, r.getReqId());
        for (BidPrepTask def : mapper.selectEnabledDefs()) {
            mapper.insertTask(bid, def);
        }
        // 178 — 작업함 작업은 제안서 담당자 배정 반영 때(ProposalTeamTaskSync.ensureProposalTasks). 개설 때 만들지 않는다
        mapper.insertLog(bid, "OPEN_APPROVE", OPEN_PENDING, IN_PROGRESS, null, r.getReqId(), null, d, verified, now);
        notifyAssigneeApplied(bid, targets, Collections.<String>emptyList(), decider);   // 12-11 사용자 — 결재로 확정된 담당자 본인에게 지정 쪽지 1통(같은 트랜잭션 — 실패하면 승인째 롤백). 승인자는 지명자일 수 없다(위 403)
        return "개설 승인: 담당자 " + targets.size() + "명 배정";
    }

    /**
     * 개설 신청(BID_OPEN) 대결 자격 — 대결 불가 유형 중 이것만 좁게 연다(사용자 11-23 밤: 팀장이 대결 지정 화면에서 미리 등록한
     * 같은 팀 수석차장, 기간 안). 결재함·결재·알림·승인 후처리가 모두 이 한 곳을 부른다. 모두 만족해야 true(모르면 false):
     * ① 대결자 활성·영업팀(ROLE)·직급 ≥ 수석차장 ② 대결자 ≠ 신청자·원 결재자·지명자 ③ 오늘 유효한 대결 지정(원 결재자 → 대결자, 원 결재자 본인이 등록)
     * ④ 원 결재자 == 신청자의 같은 팀 영업팀장(sameTeamLead — 직급 방향은 원 결재자 기준이라 신청자가 수석차장이어도 된다)
     * ⑤ 대결자의 같은 팀 영업팀장도 원 결재자(다른 팀 수석차장 차단).
     */
    public boolean mayDeputizeOpen(ApprovalRequest r, SysUser requester, SysUser deputy, String principalEmp) {
        if (r == null || requester == null || deputy == null || principalEmp == null
                || !ApprovalTypes.LEAD_DEPUTY_ONLY.contains(r.getReqType())) {
            return false;
        }
        String d = deputy.getEmpNo();
        if (!"ACTIVE".equals(deputy.getStatus()) || !BidAssignmentService.MEMBER_ROLE.equals(roleOf(deputy))
                || Ranks.of(deputy) < Ranks.SENIOR_DEPUTY_MIN
                || d.equals(requester.getEmpNo()) || d.equals(principalEmp)
                || textList(readJson(r.getPayload()).path("nominee_emp_nos")).contains(d)) {
            return false;
        }
        if (!deputies.selfRegisteredPrincipalsOf(d, Times.todayKst()).contains(principalEmp)) {   // 팀장 본인이 등록한 지정만(security 11-24)
            return false;
        }
        SysUser lead = assignments.sameTeamLead(requester);
        SysUser mine = assignments.sameTeamLead(deputy);
        return lead != null && mine != null && principalEmp.equals(lead.getEmpNo()) && principalEmp.equals(mine.getEmpNo());
    }

    /** 지금 결재 단계의 결재자 사번(없으면 null). */
    private String stepApprover(ApprovalRequest r) {
        for (ApprovalStep s : requests.selectSteps(r.getReqId())) {
            if (s.getStepNo() == r.getCurrentStep()) {
                return s.getApproverEmpNo();
            }
        }
        return null;
    }

    // ── 과제 체크 ────────────────────────────────────────────────────────

    /** 과제 체크·해제(7) — 그 건의 활성 담당자만(영업부장은 읽기 전용 403). 직접 체크(MANUAL) 과제만. */
    @Transactional
    public Map<String, Object> setTask(SysUser me, Actor actor, String bidCaseId, String taskCd, boolean check) {
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {   // 담당 검사가 건·과제 조회(404)보다 먼저(security F4)
            throw new ApiException(403, "이 입찰 건의 담당자만 변경할 수 있습니다.");
        }
        if (taskCd == null || !taskCd.matches(CODE_PATTERN)) {   // 형식 밖 코드는 없는 과제와 같은 404(security F5)
            throw ApiException.notFound("prep task not found");
        }
        BidPrep p = require(bidCaseId);
        if (!TASK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
        leadLock.require(bidCaseId);   // 12-11 ⑬ⓑ
        List<BidPrepTask> tasks = syncFacts(p, mapper.selectTasks(bidCaseId));
        BidPrepTask t = find(tasks, taskCd);
        if (t == null) {
            throw ApiException.notFound("prep task not found");
        }
        if (!JUDGE_MANUAL.equals(t.getJudgeCd())) {
            throw coded(409, "NOT_MANUAL", "자동으로 판정되는 과제라 직접 체크할 수 없습니다.");
        }
        String state = evaluate(p, tasks).state.get(t.getTaskCd());
        if (check) {
            if (t.getDoneYn() == 1) {
                throw stateChanged();
            }
            if (!"TODO".equals(state) || t.getPrecondKey() != null) {   // 체크 전제 판정기는 아직 서버에 없다 — 모르는 전제는 막는다(fail-closed)
                throw coded(409, "TASK_NOT_AVAILABLE", "지금은 체크할 수 없는 과제입니다(잠김·준비중·해당 없음·전제 미충족).");
            }
            if (InstSummaryTpl.TASK_CD.equals(t.getTaskCd())) {   // 12-11 (10)-6 — 요약은 확정해야 완료. 이미 완료인 옛 자료·[완료 취소]는 건드리지 않는다
                PrepForm f = forms.selectForm(bidCaseId, InstSummaryTpl.FORM_CD);
                if (f == null || f.getConfirmedVer() == null) {
                    throw coded(409, "SUMMARY_NOT_CONFIRMED", "요약을 확정해야 완료로 표시할 수 있습니다.");
                }
            }
        } else if (t.getDoneYn() != 1) {
            throw stateChanged();
        }
        String now = Times.nowIso();
        if (mapper.updateTaskDone(bidCaseId, t.getTaskCd(), check ? 1 : 0, check ? 0 : 1, me.getEmpNo(), now) != 1) {
            throw stateChanged();
        }
        log(bidCaseId, check ? "TASK_CHECK" : "TASK_UNCHECK", p.getStateCd(), p.getStateCd(), t.getTaskCd(), null, null, me, actor);
        return view(me, mapper.selectPrep(bidCaseId), mapper.selectTasks(bidCaseId));
    }

    // ── T3 확정본 지정(025) ──────────────────────────────────────────────

    /**
     * T3 확정본 지정(8) — 그 건의 활성 담당자, 과제 행이 있는 상태. 같은 건·T3·무효 아님인 첨부만(아니면 409 ATTACH_NOT_ELIGIBLE).
     * 첨부는 저장 전에 검사를 통과한 것뿐이라 별도 검사 표시는 없다(UNCHECKED 도 지정할 수 있다). 지정 시점 SHA256 을 과제 행에 저장하고
     * 이력 T3_SET(이후·이전 첨부 번호)을 남긴다. 같은 첨부를 다시 지정하면 아무것도 바꾸지 않는다. 완료 여부는 사실 판정이 곧바로 맞춘다.
     */
    @Transactional
    public Map<String, Object> setConfirmedFile(SysUser me, Actor actor, String bidCaseId, PrepIn.Attach in) {
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 확정본을 지정할 수 있습니다.");
        }
        require(bidCaseId);
        Long attachId = in == null ? null : in.getAttachId();
        if (attachId == null || attachId.longValue() < 1) {
            throw coded(400, "BAD_VALUE", "attach_id가 필요합니다.");
        }
        String state = lockedTaskState(bidCaseId);
        BidPrepAttach a = mapper.selectAttach(bidCaseId, attachId);
        if (a == null || a.getValidYn() != 1 || !"T3".equals(a.getTaskCd())) {
            throw coded(409, "ATTACH_NOT_ELIGIBLE", "확정본으로 지정할 수 없는 첨부입니다(이 건의 T3 첨부이면서 무효가 아니어야 합니다).");
        }
        if (appProps != null && appProps.isPrepRevEnabled()) {   // 123 — 확정본은 최신 판만
            BidPrepAttach r = mapper.selectAttachRevForUpdate(bidCaseId, attachId);   // 건 잠금 뒤 잠금 읽기
            if (r == null || r.getSupersededYn() == 1) {
                throw coded(409, "ATTACH_NOT_ELIGIBLE", "확정본으로 지정할 수 없는 첨부입니다(최신 판이어야 합니다).");
            }
        }
        BidPrepTask t = find(mapper.selectTasks(bidCaseId), "T3");
        if (t == null) {
            throw ApiException.notFound("prep task not found");
        }
        Long prev = t.getRefAttachId();
        if (prev == null || !prev.equals(attachId)) {
            String now = Times.nowIso();
            requireTransit(mapper.setTaskRef(bidCaseId, "T3", attachId, a.getSha256(), me.getEmpNo(), now));
            mapper.insertLogAttach(bidCaseId, "T3_SET", state, state, "T3", attachId, prev, null, me.getEmpNo(),
                    BoardMaterialService.verified(actor), now);
        }
        return afterT3Change(me, bidCaseId);
    }

    /** T3 확정본 해제(8) — 지정이 있을 때만(없으면 409 STATE_CHANGED). 이력 T3_CLEAR(이전 첨부 번호). T3 는 곧바로 미완료로 맞춘다. */
    @Transactional
    public Map<String, Object> clearConfirmedFile(SysUser me, Actor actor, String bidCaseId) {
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 확정본 지정을 해제할 수 있습니다.");
        }
        require(bidCaseId);
        String state = lockedTaskState(bidCaseId);
        BidPrepTask t = find(mapper.selectTasks(bidCaseId), "T3");
        if (t == null) {
            throw ApiException.notFound("prep task not found");
        }
        Long prev = t.getRefAttachId();
        if (prev == null) {
            throw stateChanged();
        }
        requireTransit(mapper.clearTaskRef(bidCaseId, "T3"));
        mapper.insertLogAttach(bidCaseId, "T3_CLEAR", state, state, "T3", null, prev, null, me.getEmpNo(),
                BoardMaterialService.verified(actor), Times.nowIso());
        return afterT3Change(me, bidCaseId);
    }

    /** 건 행을 FOR UPDATE 로 잠그고 과제 행이 있는 상태인지 확인한다(아니면 409). 현재 상태를 돌려준다. */
    private String lockedTaskState(String bidCaseId) {
        String state = mapper.selectStateForUpdate(bidCaseId);
        if (state == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!TASK_STATES.contains(state)) {
            throw stateChanged();
        }
        leadLock.require(bidCaseId);   // 12-11 ⑬ⓑ — T3 지정·해제 전용
        return state;
    }

    private Map<String, Object> afterT3Change(SysUser me, String bidCaseId) {
        BidPrep cur = mapper.selectPrep(bidCaseId);
        List<BidPrepTask> tasks = syncFacts(cur, mapper.selectTasks(bidCaseId));
        return view(me, cur, tasks);
    }

    // ── 사전준비 승인(PREP_APPROVAL) ──────────────────────────────────────────

    /** 검증을 통과한 사전준비 승인 상신 계획 — 결재자는 영업부장 고정. */
    public static final class PlanPlan {
        private final String bidCaseId;
        private final String institutionName;
        private final SysUser approver;

        PlanPlan(String bidCaseId, String institutionName, SysUser approver) {
            this.bidCaseId = bidCaseId;
            this.institutionName = institutionName;
            this.approver = approver;
        }

        public String getBidCaseId() { return bidCaseId; }
        public String getInstitutionName() { return institutionName; }
        public SysUser getApprover() { return approver; }
    }

    /** 사전준비 승인 상신 검증(13) — 활성 담당자, IN_PROGRESS, 필수 과제 완료(서버 재판정, 아니면 409 NOT_READY + 미완료 과제 코드). */
    @Transactional
    public PlanPlan planPlanApproval(String bidCaseId, SysUser me) {
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 사전준비 승인을 요청할 수 있습니다.");
        }
        BidPrep p = require(bidCaseId);
        watch.requireNoWatchApproval(p);   // 140 C2 D3 — 관심 건은 기획승인 결재를 올리지 않는다(사용자 답 뒤 C2c 에서 바꾼다)
        if (!IN_PROGRESS.equals(p.getStateCd())) {
            throw stateChanged();
        }
        leadLock.require(bidCaseId);   // 12-11 ⑬ⓑ — 규칙 298
        Eval ev = evaluate(p, syncFacts(p, mapper.selectTasks(bidCaseId)));
        if (!ev.ready) {
            throw notReady(ev);
        }
        SysUser approver = assignments.resolveApprover(me, true);
        return new PlanPlan(bidCaseId, mapper.selectInstitutionNameByBid(bidCaseId), approver);
    }

    /** 결재 요청 행을 만든 뒤 호출 — IN_PROGRESS → APPROVAL_PENDING 조건부 전이와 요청 번호 기록. */
    @Transactional
    public void claimPlan(PlanPlan plan, Long reqId, SysUser me, Actor actor) {
        if (mapper.transitPlanReq(plan.getBidCaseId(), IN_PROGRESS, APPROVAL_PENDING, reqId, me.getEmpNo(), Times.nowIso()) != 1) {
            throw stateChanged();
        }
        log(plan.getBidCaseId(), "PLAN_SUBMIT", IN_PROGRESS, APPROVAL_PENDING, null, reqId, null, me, actor);
    }

    /** 사전준비 승인이 반려·회수로 끝났을 때 — APPROVAL_PENDING(그 요청)이면 IN_PROGRESS 로 되돌린다. */
    @Transactional
    public void afterPlanEnded(Long reqId, String bidCaseId, String event, String reason, SysUser by, int verified) {
        if (bidCaseId == null || bidCaseId.isEmpty()) {
            return;
        }
        String now = Times.nowIso();
        if (mapper.endPlan(bidCaseId, reqId, by.getEmpNo(), now) == 1) {
            mapper.insertLog(bidCaseId, event, APPROVAL_PENDING, IN_PROGRESS, null, reqId, clip(reason), by.getEmpNo(), verified, now);
        }
    }

    /**
     * 사전준비 승인 승인 후처리(같은 트랜잭션). 영업부장만. 필수 과제를 다시 판정해 미완료면 409 NOT_READY(승인째 되돌아간다).
     * 승인 = 승인 기록 + 작성 시작(WRITING 전이, 12-07; 작업 생성은 178 부터 하지 않는다)이다. 오케스트레이터 5번 게이트(초안을 검토하고 쓰기 단계로 넘어오는 승인)는 다른 승인이라
     * 여기서 resume 하지 않는다(사용자 결정 2026-11-11, qa P2-1) — 그 게이트는 기존 /checkpoint 로 따로 승인한다.
     */
    @Transactional
    public String applyPlanApproval(ApprovalRequest r, SysUser decider, Actor actor) {
        if (!isHead(decider)) {
            throw new ApiException(403, "이 사전준비 승인을 처리할 수 없습니다.");
        }
        String bid = readJson(r.getPayload()).path("bid_case_id").asText("");
        BidPrep p = bid.isEmpty() ? null : mapper.selectPrep(bid);
        if (p == null || !APPROVAL_PENDING.equals(p.getStateCd())
                || p.getPlanReqId() == null || p.getPlanReqId().longValue() != r.getReqId().longValue()) {
            throw stateChanged();
        }
        leadLock.require(bid);   // 12-11 ⑬ⓑ — 승인만 막는다(반려는 그대로)
        Eval ev = evaluate(p, syncFacts(p, mapper.selectTasks(bid)));
        if (!ev.ready) {
            throw notReady(ev);
        }
        String now = Times.nowIso();
        int verified = BoardMaterialService.verified(actor);
        requireTransit(mapper.approvePlan(bid, r.getReqId(), decider.getEmpNo(), now));
        mapper.insertLog(bid, "PLAN_APPROVE", APPROVAL_PENDING, WRITABLE, null, r.getReqId(), null,
                decider.getEmpNo(), verified, now);
        // 12-07 사용자 — 승인 즉시 작성 시작: WRITABLE→WRITING + 세 팀 작업. 같은 트랜잭션이라 실패하면 승인째 롤백.
        // 자동 시작 표지 = WRITE_START 행의 REQ_ID(수동 작성하기는 NULL), 행위자 = 승인자. WRITE_BY 도 승인자.
        requireTransit(mapper.markWriting(bid, decider.getEmpNo(), now));
        // 178 — 작업은 만들지 않는다(제안서 담당자 배정 반영 때 생긴다). 이 전이·이력은 옛 대기 요청 호환으로 남긴다
        mapper.insertLog(bid, "WRITE_START", WRITABLE, WRITING, null, r.getReqId(), null,
                decider.getEmpNo(), verified, now);
        return "사전준비 승인 반영 — 제안서 작성 시작";
    }

    // ── 제안서 작성하기 ──────────────────────────────────────────────────

    /**
     * 제안서 작성하기(15) — 활성 담당자, WRITABLE → WRITING 조건부 전이와 같은 트랜잭션에서 세 팀 작업 생성.
     * 전이 UPDATE 가 행 잠금이라 동시 호출은 한쪽만 통과한다(재호출 409). createTasksForBidCase 는 이미 있는 팀을 건너뛴다(멱등).
     */
    @Transactional
    public Map<String, Object> startWriting(SysUser me, Actor actor, String bidCaseId) {
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 제안서 작성을 시작할 수 있습니다.");
        }
        BidPrep p = require(bidCaseId);
        if (!WRITABLE.equals(p.getStateCd())) {
            throw stateChanged();
        }
        leadLock.require(bidCaseId);   // 12-11 ⑬ⓑ — 규칙 298
        Eval ev = evaluate(p, syncFacts(p, mapper.selectTasks(bidCaseId)));   // 작성 가능 뒤 필수 과제가 풀렸으면 다시 막는다(qa P2-2)
        if (!ev.ready) {
            throw notReady(ev);
        }
        requireTransit(mapper.markWriting(bidCaseId, me.getEmpNo(), Times.nowIso()));
        log(bidCaseId, "WRITE_START", WRITABLE, WRITING, null, null, null, me, actor);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bidCaseId);
        m.put("state_cd", WRITING);
        m.put("created_tasks", 0);   // 178 — 작업은 제안서 담당자 배정 반영 때 생긴다(응답 모양 유지)
        if (!WatchGate.isGoal(p)) {
            m.put("tasks_deferred", true);   // 140 C2 F1 — 세 팀 작업은 목표 전환 때 만든다(키는 관심 건에만 — 목표 건 응답 모양 그대로)
        }
        return m;
    }

    // ── 도우미(컨트롤러 감사용) ──────────────────────────────────────────

    /** 감사용 — 행위 직전 건 상태. 건이 없으면 NONE. */
    @Transactional(readOnly = true)
    public String stateOf(String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        return p == null ? "NONE" : p.getStateCd();
    }

    /** 상세와 같은 열람 규칙으로 건을 돌려준다(없거나 못 보면 404) — 입찰 없음 알림(PrepNobidService)이 같은 규칙을 쓰려고 연다. */
    @Transactional(readOnly = true)
    public BidPrep requireVisible(SysUser me, String bidCaseId) {
        return visible(me, bidCaseId);
    }

    /** 열람 가능 여부만(예외 없음) — 호출자 트랜잭션을 rollback-only 로 만들지 않는다. 없는 건·못 보는 건 모두 false. */
    @Transactional(readOnly = true)
    public boolean canSeeCase(SysUser me, String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        return p != null && canSee(me, p);
    }

    /** 140 C2 F5 — 관심(비GOAL) 건이고 이 사번이 ♥ 주인·활성 담당이 아니면 true(BidCaseController.detail 이 404 로 숨긴다). 관심 건이 아니면 false. */
    @Transactional(readOnly = true)
    public boolean watchHidden(String empNo, String bidCaseId) {
        return Boolean.FALSE.equals(watch.decide(empNo, bidCaseId));
    }

    // ── 내부: 열람·판정 ──────────────────────────────────────────────────

    private BidPrep require(String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        if (p == null) {
            throw ApiException.notFound("prep not found");
        }
        return p;
    }

    /** 열람 가능한 건만 돌려준다 — 없는 건과 열람 불가는 같은 404(존재 은닉). */
    private BidPrep visible(SysUser me, String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        if (p == null || !canSee(me, p)) {
            throw ApiException.notFound("prep not found");
        }
        return p;
    }

    /** 허가로 연 상세의 표시값(view_basis) — 컨트롤러가 감사·입찰 없음 처리에 쓴다. */
    public static final String VIEW_GRANT_PREP = "PROPOSAL_GRANT_PREP";

    /** 시나리오 ③ A1(12-11) — 활성 제안서 담당(전산·디자이너)이 상세를 2구간만 읽을 때의 표시값. ProposalAccess.B_PROPOSAL_ASSIGNEE 와 같은 글자. */
    public static final String VIEW_PROPOSAL = "PROPOSAL_ASSIGNEE";

    /** 184 — 끝난 건 이력 열람(같은 팀 영업·영업팀장)으로만 연 상세·이력의 표시값. 감사 TASK_CD 는 컨트롤러가 VIEW_HISTORY 로 남긴다. */
    public static final String VIEW_HISTORY = "CASE_HISTORY";

    /** 12-14 — 끝난 건 같은 팀 옛 제안서 담당(ProposalAccess.historyAssignee)으로만 연 상세: 2구간만·이름 가림·읽기 전용. */
    public static final String VIEW_PROPOSAL_HISTORY = "PROPOSAL_HISTORY";

    /** 12-15 — 전산팀장이 팀원의 진행 중 IT 배정 건(ProposalAccess.itLeadViewer)을 연 상세: 2구간만·이름 가림·읽기 전용. */
    public static final String VIEW_PROPOSAL_TEAM = "PROPOSAL_TEAM";

    /** 열람 판정 결과 — 건 + 어떤 근거로 통과했는가(한 번만 판정). 둘 다 false = canSee. */
    private static final class Seen {
        final BidPrep p;
        final boolean grant;      // 150 4단계 1구간 허가로 통과 — 2구간 값을 비운다
        final boolean proposal;   // 시나리오 ③ A1 — 제안서 담당으로만 통과 — 1구간 값을 비운다(상세만, 이력은 404)
        final boolean history;    // 184 — 끝난 건 이력 열람(historyReadable)으로만 통과 — 읽기 전용, 사번 가림, 감사 TASK_CD VIEW_HISTORY
        final boolean extHistory; // 12-14 — proposal=true 와 함께만 참: 끝난 건 같은 팀 옛 제안서 담당(이름 가림)
        Seen(BidPrep p, boolean grant, boolean proposal) { this(p, grant, proposal, false, false); }
        Seen(BidPrep p, boolean grant, boolean proposal, boolean history) { this(p, grant, proposal, history, false); }
        final boolean itLead;     // 12-15 — proposal=true 와 함께만 참: 전산팀장이 팀원의 진행 중 건을 읽음(이름 가림)
        Seen(BidPrep p, boolean grant, boolean proposal, boolean history, boolean extHistory) {
            this(p, grant, proposal, history, extHistory, false);
        }
        Seen(BidPrep p, boolean grant, boolean proposal, boolean history, boolean extHistory, boolean itLead) {
            this.p = p; this.grant = grant; this.proposal = proposal; this.history = history; this.extHistory = extHistory;
            this.itLead = itLead;
        }
    }

    /** 이력용: canSee ∨ 1구간 허가. 제안서 담당만으로는 404(사유·행위자 줄이 1구간 정보라서). */
    private Seen visibleOrPrepGrant(SysUser me, String bidCaseId) {
        return visibleOrPrepGrant(me, bidCaseId, false);
    }

    /**
     * 상세·이력만: canSee → 제안서 담당자의 1구간(PREP) 열람 허가 → (allowProposal 이면) 활성 제안서 담당(2구간 읽기). 대본 Word·입찰 없음(requireVisible)·
     * 대시보드(boardCanSee)·첨부·계획일은 각자 판정 그대로. 없거나 못 보면 404. proposalAssignee 는 요청마다 처음부터(활성·목표 건·진행 상태·조직 깨짐 아님·종류=역할).
     */
    private Seen visibleOrPrepGrant(SysUser me, String bidCaseId, boolean allowProposal) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        if (p != null) {
            OrgScope.Reach reach = assignments.reach(me);
            if (canSee(me, p, reach, false)) {
                return new Seen(p, false, false);
            }
            if (assignments.historyReadable(me, p)) {   // 184 — 이력 경로로만 열린 건(다른 열람 근거가 없다): 읽기 전용·사번 가림·감사 구분
                return new Seen(p, false, false, true);
            }
            if (proposalAccess.viewGrant(me, p, ProposalAccess.SEC_PREP)) {
                return new Seen(p, true, false);
            }
            if (allowProposal && proposalAccess.proposalAssignee(me, p)) {
                return new Seen(p, false, true);
            }
            if (allowProposal && proposalAccess.historyAssignee(me, p)) {   // 12-14 — 같은 팀 옛 제안서 담당: s.proposal 가림 + 이름 가림. 상세만(/history 는 allowProposal=false → 404 그대로)
                return new Seen(p, false, true, false, true);
            }
            if (allowProposal && proposalAccess.itLeadViewer(me, p)) {   // 12-15 전산팀장 — 팀원 진행 중 건: s.proposal 가림 + 이름 가림, 읽기만. 이력 경로(allowProposal=false)는 404 그대로
                return new Seen(p, false, true, false, false, true);
            }
        }
        throw ApiException.notFound("prep not found");
    }

    /**
     * 허가 열람 응답의 사번 가리기(security 12-07 B-1) — 키가 emp_no 이거나 _emp_no 로 끝나면 값만 null(키 유지, 이름은 둔다). 안쪽 Map·List 까지 내려간다.
     * emp_nos·*_emp_nos(사번 배열)는 빈 목록으로 바꾼다(184 ③). 키 이름 규칙이라 새 칸이 생겨도 따라간다. ⚠️ 사번은 X-Emp-No 자기신고 식별자이기도 하다 — 노출 최소화 목적.
     */
    @SuppressWarnings("unchecked")
    static void scrubEmpNos(Object node) {
        if (node instanceof Map) {
            for (Map.Entry<String, Object> e : ((Map<String, Object>) node).entrySet()) {
                String k = e.getKey();
                if ("emp_no".equals(k) || (k != null && k.endsWith("_emp_no"))) {
                    e.setValue(null);
                } else if ("emp_nos".equals(k) || (k != null && k.endsWith("_emp_nos"))) {
                    e.setValue(e.getValue() instanceof java.util.Collection ? new ArrayList<Object>() : null);   // 184 ③ — 사번 배열은 빈 목록(키·배열 모양 유지)
                } else {
                    scrubEmpNos(e.getValue());
                }
            }
        } else if (node instanceof List) {
            for (Object o : (List<Object>) node) {
                scrubEmpNos(o);
            }
        }
    }

    /** 12-14 — 같은 팀 옛 제안서 담당 상세의 사람 이름·내려받기 단서를 비운다(키는 두고 값만). ⚠️ 응답 가리기 — 새 이름 칸이 생기면 여기에 더한다(H40 그물). */
    @SuppressWarnings("unchecked")
    private static void hideNamesForReadOnlyProposal(Map<String, Object> out) {
        out.put("assignees", new ArrayList<Map<String, Object>>());
        out.put("pt_owners", new ArrayList<Map<String, Object>>());   // 12-20 — 같은 팀 옛 제안서·전산팀장 읽기 경로는 이름 없음
        out.put("pt_owners_state", null);                             // security F4 — 상태 표시도 비운다
        Object pf = out.get("proposal_final");
        if (pf instanceof List) {
            for (Object o : (List<Object>) pf) {
                if (o instanceof Map) {
                    ((Map<String, Object>) o).put("approver_name", null);
                    ((Map<String, Object>) o).put("task_id", null);
                }
            }
        }
        Object lf = out.get("lost_finish");
        if (lf instanceof Map) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>((Map<String, Object>) lf);   // 원본이 불변일 수 있어 복사본으로 바꾼다
            copy.put("by_name", null);
            copy.put("can_finish", Boolean.FALSE);
            out.put("lost_finish", copy);
        }
        Object ps = out.get("proposal_submit");
        if (ps instanceof Map) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>((Map<String, Object>) ps);
            for (Map.Entry<String, Object> e : copy.entrySet()) {
                if (e.getValue() instanceof Boolean) {
                    e.setValue(Boolean.FALSE);
                } else if (e.getKey().endsWith("_req_id")) {
                    e.setValue(null);
                }
            }
            out.put("proposal_submit", copy);
        }
    }

    /**
     * 시나리오 ③ A1 — 제안서 담당 상세에서 1구간(사전준비) 값을 비운다. 키는 남기고 값만 비우며(프런트가 키 부재로 깨지지 않게), viewer 의 참·거짓은 모두 false,
     * 결재 번호·막힘 사유는 null. 2구간 키(proposal_*·presentation*·pt_*)는 건드리지 않는다. ⚠️ 응답 가리기다 — 원본 표는 그대로.
     */
    @SuppressWarnings("unchecked")
    private static void hideSection1(Map<String, Object> out) {
        out.put("tasks", Collections.<Map<String, Object>>emptyList());
        out.put("progress", null);
        out.put("plan_approval_ready", false);
        out.put("board_result", null);
        out.put("board_result_name", null);
        out.put("confirmed_by", null);
        out.put("confirmed_at", null);
        out.put("open_request", null);
        out.put("past_open_requests", null);
        out.put("plan_request", null);
        out.put("stages", new LinkedHashMap<String, Object>());
        Object v = out.get("viewer");
        if (v instanceof Map) {
            for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
                if (e.getValue() instanceof Boolean) {
                    e.setValue(Boolean.FALSE);
                } else if ("start_blocked_reason".equals(e.getKey()) || "assignee_change_pending_req_id".equals(e.getKey())) {
                    e.setValue(null);
                }
            }
        }
    }

    /** 이력 + 허가 여부(한 호출에서 판정 — security B-2). */
    public static final class HistoryView {
        private final List<Map<String, Object>> rows;
        private final boolean grant;
        private final boolean history;
        HistoryView(List<Map<String, Object>> rows, boolean grant) { this(rows, grant, false); }
        HistoryView(List<Map<String, Object>> rows, boolean grant, boolean history) { this.rows = rows; this.grant = grant; this.history = history; }
        public List<Map<String, Object>> getRows() { return rows; }
        public boolean isGrant() { return grant; }
        public boolean isHistory() { return history; }
    }

    private boolean canSee(SysUser me, BidPrep p) {
        return canSee(me, p, assignments.reach(me));
    }

    private boolean canSee(SysUser me, BidPrep p, OrgScope.Reach reach) {
        return canSee(me, p, reach, true);
    }

    /**
     * reach null = 목·옛 규칙. 부장·본부장 열람은 모든 상태 읽기 전용(11-11), 켜짐이면 자기(지정) 부서 건만(12-03 Q3·Q6).
     * 꺼짐이면 영업부장 = 전체(reach.all()), 영업팀장·확정됨 규칙도 옛 그대로(deptCds=null → inDept=true).
     */
    private boolean canSee(SysUser me, BidPrep p, OrgScope.Reach reach, boolean withHistory) {
        return canSee(me, p, reach, withHistory, null);
    }

    /** hp = 목록 한 번의 historyReadable 입력 꾸러미(null = 건마다 읽기). 판정 규칙은 같다(184 ①). */
    private boolean canSee(SysUser me, BidPrep p, OrgScope.Reach reach, boolean withHistory, BidAssignmentService.HistoryProbe hp) {
        Boolean w = watch.decide(me.getEmpNo(), p);   // 140 C2(security F5) — 관심 건은 ♥ 주인·활성 담당만. 대표·부장·본부장·CONFIRMED·팀장 분기보다 먼저
        if (w != null) {
            return w.booleanValue();
        }
        if (reach == null ? isHead(me) : reach.all()) {   // 영업부장(꺼짐)·대표는 모든 상태의 상세·이력을 읽기 전용으로 본다(사용자 결정 2026-11-11)
            return true;
        }
        if (reach != null && reach.headLike() && assignments.inReach(p, reach)) {
            return true;   // 켜짐 부장·본부장 = 자기(지정) 부서 건
        }
        if (assignments.isActiveAssignee(p.getBidCaseId(), me.getEmpNo())) {
            return true;
        }
        if (!isSales(me)) {
            return false;
        }
        boolean inDept = reach == null || assignments.inReach(p, reach);
        if (CONFIRMED.equals(p.getStateCd())) {   // 확정됨 — 같은 부서 영업(팀장 포함)이 읽는다(사용자 결정 2026-11-11, 11-27 에도 유지, 12-03 Q3: 켜짐은 부서로 좁힘)
            return inDept || me.getEmpNo().equals(p.getConfirmedBy());
        }
        // 영업팀장 = 자기 팀 건 모두(사용자 11-27 — 11-11 '전 팀'을 좁힘). 건의 팀 = 담당자의 팀, 시작 전은 확정자·개설 신청자(승인자 열람 유지)
        if (isLead(me) && inDept && assignments.leadsCaseTeam(me, p)) {
            return true;
        }
        if (OPEN_PENDING.equals(p.getStateCd())) {   // 개설 대기 — 신청자는 읽기 전용으로 본다(신청 회수 버튼용)
            return isOpenRequester(me, p);
        }
        boolean cancelled = CANCELLED.equals(p.getStateCd());
        boolean beforeOpen = cancelled && p.getOpenedAt() == null;   // 개설 전 확정 취소
        if (beforeOpen) {
            return me.getEmpNo().equals(p.getConfirmedBy())
                    || (withHistory && assignments.historyReadable(me, p, hp));   // 184 — 개설 전 [제안 준비 중단]으로 닫은 건은 이력(중단)이라 같은 팀 영업도 읽기 전용(확정 취소 UNCONFIRM 은 historyReadable 이 false)
        }
        if (cancelled) {   // 개설 뒤 중단 건 — 읽기 전용: 자기 팀 영업팀장(부장은 위에서 통과)과 옛 담당자(사용자 결정 2026-11-11, 11-27)
            return mapper.countEverAssigned(p.getBidCaseId(), me.getEmpNo()) > 0
                    || (withHistory && assignments.historyReadable(me, p, hp));   // 184 — 끝난 건은 같은 팀 영업(팀장은 조직 켜짐일 때 자기 부서)도 읽기 전용(제안 준비이력.md 16·17행)
        }
        return withHistory && assignments.historyReadable(me, p, hp);   // 184 — 상태는 활성인 협약 완료·탈락 건도 같은 규칙(진행 중 건은 false 그대로)
    }

    /** 끝난(반려·회수) 결재 요청(개설 신청·사전준비 승인)의 상세·사유를 볼 수 있는가 — 영업팀장·영업부장, 또는 그 신청을 올린 사람. */
    private boolean canSeePastOpen(SysUser me, Long reqId) {
        if (isHead(me) || isLead(me)) {
            return true;
        }
        if (reqId == null) {
            return false;
        }
        ApprovalRequest r = requests.selectById(reqId);
        return r != null && me.getEmpNo().equals(r.getRequesterEmpNo());
    }

    /**
     * 이력 사유 열람 — 결정의 당사자·영업팀장·영업부장만. 확정 취소·중단 사유는 그 건의 현재·옛 담당자도 본다(사용자 답 11-15 ⓐ).
     * 공개 목록(ATTACH_VOID)만 열람자 모두에게, 그 밖 새 이벤트는 팀장·부장만.
     */
    private boolean canSeeReason(SysUser me, BidPrepLogView l, String cycleConfirmer, String formConfirmer, boolean caseAssignee) {
        String ev = l.getEventCd();
        if (PUBLIC_REASON_EVENTS.contains(ev) || l.getReason() == null) {
            return true;
        }
        if (REQ_REASON_EVENTS.contains(ev)) {
            return canSeePastOpen(me, l.getReqId());
        }
        if (DOC_REASON_EVENTS.contains(ev)) {
            return isHead(me) || isLead(me) || caseAssignee;   // 제출서류 이력(C2) — ACT_REASON_EVENTS 앞 줄과 같은 범위
        }
        if (ACT_REASON_EVENTS.contains(ev)) {
            if (isHead(me) || isLead(me) || caseAssignee) {
                return true;
            }
            String e = me.getEmpNo();
            return e.equals(l.getActorEmpNo()) || ("UNCONFIRM".equals(ev) && e.equals(cycleConfirmer))
                    || ("FORM_UNCONFIRM".equals(ev) && e.equals(formConfirmer));
        }
        return isHead(me) || isLead(me);
    }

    /** 개설 대기 건의 대기 중 신청(BID_OPEN)을 올린 사람인가. */
    private boolean isOpenRequester(SysUser me, BidPrep p) {
        if (!OPEN_PENDING.equals(p.getStateCd()) || p.getOpenReqId() == null) {
            return false;
        }
        ApprovalRequest r = requests.selectById(p.getOpenReqId());
        return r != null && "PENDING".equals(r.getStatus()) && me.getEmpNo().equals(r.getRequesterEmpNo());
    }

    /** 결재함 BID_OPEN 카드용 — payload 의 지명자(nominee_emp_nos)를 사번·이름·직위로 풀어 준다. 모르는 사번은 건너뛴다. */
    public List<Map<String, Object>> nomineesOf(String payloadJson) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String e : textList(readJson(payloadJson).path("nominee_emp_nos"))) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null) {
                Map<String, Object> n = new LinkedHashMap<>();
                n.put("emp_no", u.getEmpNo());
                n.put("name", u.getName());
                n.put("position", u.getPositionTitle());
                out.add(n);
            }
        }
        return out;
    }

    /** 사실 판정(T3·T4·T5)을 다시 맞춘다 — 달라졌으면 조건부 UPDATE + AUTO_DONE/AUTO_UNDONE 이력(행위자 NULL=시스템). */
    private List<BidPrepTask> syncFacts(BidPrep p, List<BidPrepTask> tasks) {
        String now = Times.nowIso();
        boolean changed = false;
        for (BidPrepTask t : tasks) {
            if (!"FACT".equals(t.getJudgeCd()) || t.getReadyYn() == 0) {
                continue;
            }
            boolean fact = judgeFact(p, t);
            if (fact != (t.getDoneYn() == 1)
                    && mapper.updateTaskDone(p.getBidCaseId(), t.getTaskCd(), fact ? 1 : 0, t.getDoneYn(), null, now) == 1) {
                mapper.insertLog(p.getBidCaseId(), fact ? "AUTO_DONE" : "AUTO_UNDONE", p.getStateCd(), p.getStateCd(),
                        t.getTaskCd(), null, null, null, 0, now);
                changed = true;
            }
        }
        return changed ? mapper.selectTasks(p.getBidCaseId()) : tasks;
    }

    /**
     * FACT 판정기. 모르는 키는 false(미완료). T3 는 확정본 지정(REF_ATTACH_ID)이 있고 그 첨부가 이 건의 T3 첨부이며 무효가 아니고
     * 지정 때 저장한 해시와 같을 때만 완료다(025). T4 는 무효가 아닌 T4 첨부가 하나라도 있으면 완료다(과제가 준비중인 동안은 판정하지 않는다).
     */
    private boolean judgeFact(BidPrep p, BidPrepTask t) {
        String key = t.getFactKey();
        if ("T3_FILE".equals(key)) {
            if (t.getRefAttachId() == null) {
                return false;
            }
            BidPrepAttach a = mapper.selectAttach(p.getBidCaseId(), t.getRefAttachId());
            return a != null && a.getValidYn() == 1 && "T3".equals(a.getTaskCd())
                    && (t.getRefSha256() == null || t.getRefSha256().equals(a.getSha256()));
        }
        if ("RFP_ATTACH".equals(key)) {
            return mapper.countValidAttachByTask(p.getBidCaseId(), "T4") > 0;
        }
        if ("BOARD_CONFIRMED".equals(key)) {
            return mapper.countBoardConfirmed(p.getBidCaseId()) > 0;
        }
        return false;
    }

    private boolean condApplies(BidPrep p, BidPrepTask t) {
        if ("RFP_REGISTERED".equals(t.getCondKey())) {
            String path = mapper.selectRfpPath(p.getInstitutionId());
            return path != null && !path.trim().isEmpty();
        }
        return false;
    }

    /** 과제 상태 계산 결과 — 저장된 DONE_YN 으로 계산한다(쓰기 없음). */
    private static final class Eval {
        final Map<String, String> state = new LinkedHashMap<>();   // 과제 코드 → LOCKED|TODO|DONE|NOT_APPLICABLE|PREPARING
        final Map<String, String> lockedBy = new HashMap<>();
        final List<String> missing = new ArrayList<>();            // 사전준비 승인에 필요한데 끝나지 않은 과제
        int done;
        int total;
        boolean ready;
    }

    /** 이사회 개최 여부가 명시 개정으로 NON_TARGET 인가(읽기 전용 — T5 NOT_APPLICABLE 판정). */
    private boolean boardNonTarget(BidPrep p) {
        return PrepStageService.isExplicitNonTarget(stages.selectCurrentOne(p.getBidCaseId(), PrepSteps.BOARD));
    }

    private Eval evaluate(BidPrep p, List<BidPrepTask> tasks) {
        Eval ev = new Eval();
        Map<String, Boolean> eff = new HashMap<>();
        for (BidPrepTask t : tasks) {   // SORT_NO 순 — 선행 과제는 앞에 온다
            String cd = t.getTaskCd();
            String st;
            if (t.getReadyYn() == 0) {
                st = "PREPARING";
                eff.put(cd, Boolean.FALSE);
            } else if (KIND_CONDITIONAL.equals(t.getKindCd()) && !condApplies(p, t)) {
                st = "NOT_APPLICABLE";
                eff.put(cd, Boolean.TRUE);
            } else if ("T5".equals(cd) && t.getDoneYn() == 0 && boardNonTarget(p)) {
                // 143 단계 3a(M5) — 이사회를 '대상 아님'으로 정했고 T5 가 아직 안 끝났으면 해당 없음. 완료 사실이 있으면 완료가 이긴다(위 DONE 분기).
                // 명시 개정이 있을 때만 — 개정이 없는 건은 기존 판정 그대로. 이 분기가 evaluate 의 유일한 이사회 보정이다.
                st = "NOT_APPLICABLE";
                eff.put(cd, Boolean.TRUE);
            } else {
                String pre = t.getPrereqCd();
                boolean preOk = pre == null || !eff.containsKey(pre) || eff.get(pre).booleanValue();
                if (!preOk) {
                    st = "LOCKED";
                    ev.lockedBy.put(cd, pre);
                    eff.put(cd, Boolean.FALSE);
                } else if (t.getDoneYn() == 1) {
                    st = "DONE";
                    eff.put(cd, Boolean.TRUE);
                } else {
                    st = "TODO";
                    eff.put(cd, Boolean.FALSE);
                }
            }
            ev.state.put(cd, st);
            if ("PREPARING".equals(st) || "NOT_APPLICABLE".equals(st)) {
                continue;
            }
            ev.total++;
            if ("DONE".equals(st)) {
                ev.done++;
            } else if (KIND_REQUIRED.equals(t.getKindCd()) || KIND_CONDITIONAL.equals(t.getKindCd())) {
                ev.missing.add(cd);
            }
        }
        ev.ready = !tasks.isEmpty() && ev.missing.isEmpty();
        return ev;
    }

    private static Map<String, Object> progress(Eval ev) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("done", ev.done);
        m.put("total", ev.total);
        return m;
    }

    private Map<String, Object> view(SysUser me, BidPrep p, List<BidPrepTask> tasks) {
        Eval ev = evaluate(p, tasks);
        String bid = p.getBidCaseId();
        boolean assignee = assignments.isActiveAssignee(bid, me.getEmpNo());
        boolean head = isHead(me);
        boolean taskState = TASK_STATES.contains(p.getStateCd());
        List<BidPrepLogView> logs = mapper.selectLog(bid);
        int confirmVerified = 0;
        for (BidPrepLogView l : logs) {
            if ("CONFIRM".equals(l.getEventCd())) {
                confirmVerified = l.getEmpVerified();
                break;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bid);
        m.put("institution_id", p.getInstitutionId());
        m.put("institution_name", mapper.selectInstitutionNameByBid(bid));
        BidPrep subject = mapper.selectBidSubject(bid);   // NEXT 125 1단계 — 입찰 대상(064)·공고명. 건 행이 없으면 모두 null
        m.put("bid_subject_cd", subject == null ? null : subject.getBidSubjectCd());
        m.put("bid_subject_name", BidSubjects.label(subject));
        m.put("bid_title", subject == null ? null : BidSubjects.blankToNull(subject.getBidTitle()));
        m.put("state_cd", p.getStateCd());
        m.put("state_name", stateName(p));
        Map<String, String> caseMarks = stageMarks(bid);   // 12-13 — 끝난 건 종류·중단 단추 종류 판정(손 체크 4칸)
        String caseSt = PrepStage5.status(p.getStateCd(), p.getOpenedAt(), caseMarks);
        String[] caseStage = PrepStage5.of(p.getStateCd(), p.getOpenedAt(), caseMarks);
        m.put("case_status", caseSt);   // ACTIVE|DROPPED|CONTRACTED|STOPPED|UNCONFIRMED|UNSIGNED
        m.put("stage_name", PrepStage5.label(p.getStateCd(), caseSt, caseStage[0]));   // 12-14 표시 보조(null 이면 화면이 state_name)
        m.put("end_kind", caseStage[1]);       // DROP|STOP|UNCONFIRMED|UNSIGNED|null
        m.put("origin_cd", WatchGate.isGoal(p) ? "GOAL" : "WATCH");   // 140 C2b — 상세의 '관심 기관 · 통계 밖' 표시용
        m.put("confirmed_by", person(p.getConfirmedBy()));
        m.put("confirmed_at", p.getConfirmedAt());
        m.put("emp_verified", confirmVerified);
        m.put("progress", progress(ev));
        m.put("plan_approval_ready", ev.ready);
        String boardResult = null;   // T5 는 의결 결과와 상관없이 확정(CONFIRMED)이면 완료 — 부결이면 꼬리표만 붙인다(사용자 결정 2026-11-11)
        for (String rc : mapper.selectBoardResults(bid)) {
            if (rc != null && !rc.trim().isEmpty()) {
                boardResult = rc.trim();
                break;
            }
        }
        m.put("board_result", boardResult);   // SCHEDULED|PASSED|REJECTED|null
        m.put("board_result_name", boardResultName(boardResult));
        m.put("rewriting", false);   // TODO: T5 확정 뒤 재작성 꼬리표(020 상태 파생)는 후속
        List<Map<String, Object>> as = new ArrayList<>();
        for (BidAssigneeView v : assignMapper.selectActiveAssignees(bid)) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("emp_no", v.getEmpNo());
            a.put("name", v.getName());
            as.add(a);
        }
        m.put("assignees", as);
        List<Map<String, Object>> tv = new ArrayList<>();
        for (BidPrepTask t : tasks) {
            String st = ev.state.get(t.getTaskCd());
            boolean manual = JUDGE_MANUAL.equals(t.getJudgeCd());
            boolean canCheck = assignee && taskState && manual && "TODO".equals(st) && t.getPrecondKey() == null;
            boolean canUncheck = assignee && taskState && manual && "DONE".equals(st);
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("task_cd", t.getTaskCd());
            x.put("name", t.getTaskName());
            x.put("kind_cd", t.getKindCd());
            x.put("judge_cd", t.getJudgeCd());
            x.put("state", st);
            x.put("locked_by", ev.lockedBy.get(t.getTaskCd()));
            x.put("done_by", t.getDoneYn() == 1 && t.getDoneBy() != null ? person(t.getDoneBy()) : null);   // null + DONE = 시스템 판정
            x.put("done_at", t.getDoneYn() == 1 ? t.getDoneAt() : null);
            x.put("confirmed_attach_id", t.getRefAttachId());
            x.put("stale_basis", false);   // TODO: T3 확정본이 바뀐 뒤 T5 기준 경고는 첨부(71) 이후
            x.put("can_check", canCheck);
            x.put("can_uncheck", canUncheck);
            x.put("disabled_reason", canCheck || canUncheck ? null : disabledReason(st, manual, assignee, taskState, t));
            x.put("done_rule", doneRule(t.getTaskCd()));
            tv.add(x);
        }
        m.put("tasks", tv);
        // 반려·회수로 끝난 지난 개설 신청의 지명자·의견은 신청자·영업팀장·영업부장에게만 — 그 밖에는 past_open_requests 요약만(사용자 결정 2026-11-11)
        ApprovalRequest lastOpen = p.getOpenReqId() == null ? null : requests.selectById(p.getOpenReqId());
        boolean lastEnded = lastOpen != null && ("REJECTED".equals(lastOpen.getStatus()) || "CANCELLED".equals(lastOpen.getStatus()));
        m.put("open_request", lastEnded && !canSeePastOpen(me, lastOpen.getReqId()) ? null : requestOf(p.getOpenReqId(), true));
        int pastCount = 0;
        String pastLast = null;
        for (BidPrepLogView l : logs) {
            if ("OPEN_REJECT".equals(l.getEventCd())) {
                pastCount++;
                pastLast = "REJECTED";
            } else if ("OPEN_WITHDRAW".equals(l.getEventCd())) {
                pastCount++;
                pastLast = "WITHDRAWN";
            }
        }
        Map<String, Object> past = null;
        if (pastCount > 0) {
            past = new LinkedHashMap<>();
            past.put("count", pastCount);
            past.put("last_status", pastLast);
        }
        m.put("past_open_requests", past);   // null = 지난 신청 없음
        m.put("plan_request", requestOf(p.getPlanReqId(), false));
        boolean openRequester = isOpenRequester(me, p);
        Map<String, Object> viewer = new LinkedHashMap<>();
        viewer.put("is_assignee", assignee);
        viewer.put("is_head", head);
        viewer.put("can_confirm", false);   // 이미 확정된 건이다
        boolean teamLead = ownTeamLead(me, p);   // 팀장 자격 행위는 자기 팀 건만(사용자 11-27)
        viewer.put("can_unconfirm", canUnconfirm(me, p, teamLead));   // 입찰 없음 알림(PrepNobidService)과 같은 함수(security 11-19 중-1)
        boolean goal = WatchGate.isGoal(p);   // 140 C2b — 관심 건은 개설 결재·기획승인 결재 단추가 없다(D3, C2c 에서 바뀐다)
        viewer.put("can_request_open", goal && CONFIRMED.equals(p.getStateCd()) && isSales(me) && openApproval.isOn());   // 옛 흐름(스위치 켬)만
        boolean startBase = CONFIRMED.equals(p.getStateCd()) && (!goal || !openApproval.isOn()) && hasStartAuthority(me, p);   // 사용자 11-25
        String startBlocked = startBase ? startBlocked(p) : null;   // 상태·스위치·권한은 맞는데 목표(관심은 스위치·♥ 연결) 조건만 막을 때만 값
        viewer.put("can_start_prep", startBase && startBlocked == null);
        viewer.put("start_blocked_reason", startBlocked);   // NOT_GOAL_TARGET | GOAL_CHANGE_PENDING | WATCH_PREP_OFF | WATCH_GONE | null
        viewer.put("can_withdraw_open", openRequester);
        viewer.put("can_request_plan_approval", goal && assignee && IN_PROGRESS.equals(p.getStateCd()) && ev.ready);   // 관심 건은 C2c 전까지 결재가 막혀 있다
        viewer.put("can_start_writing", assignee && WRITABLE.equals(p.getStateCd()) && ev.ready);
        boolean watchOwner = watch.isOwner(me.getEmpNo(), p);
        // 12-13 Q1~Q3 — 단추 종류·비활성 이유는 서버가 정한다(state_cd + 손 체크). 권한 없으면 NONE(단추 없음 — 단계도 알리지 않는다).
        boolean stopAuth = goal ? hasCancelAuthority(me, teamLead) : watchOwner;   // 관심 건은 ♥ 주인(D5)
        String stopKind = stopAuth ? PrepStage5.stopKind(p.getStateCd(), caseMarks) : PrepStage5.SK_NONE;
        String stopBlocked = PrepStage5.SK_NONE.equals(stopKind) ? null
                : stopBlocked(p.getStateCd(), submits.hasPending(bid), submits.hasReopenPending(bid));
        viewer.put("stop_kind", stopKind);                  // PREP_STOP|SUBMIT_END|WON_UNSIGNED|LOST_END|NONE
        viewer.put("cancel_blocked_reason", stopBlocked);   // PLAN_PENDING|SUBMIT_PENDING|REOPEN_PENDING|null — abort() 409 코드와 같은 값
        viewer.put("can_cancel", !PrepStage5.SK_NONE.equals(stopKind) && stopBlocked == null);   // = 지금 abort 가 받는가
        viewer.put("is_watch_owner", watchOwner);   // 140 C2b — 화면이 '관심 기관 · 통계 밖'·[중단] 안내에 쓴다
        String goalReq = goal ? null : watch.goalRequestOf(me.getEmpNo(), p);
        viewer.put("goal_request", goalReq);                                                      // 179 — 관심 건만 NONE|MINE|OTHER, 목표 건 null
        viewer.put("can_request_goal", !goal && watchOwner && WatchGate.GR_NONE.equals(goalReq));   // 팝업 [목표 기관 결재 요청] 활성 여부
        viewer.put("goal_change_mode", goal ? null : watch.goalChangeModeOf(me.getEmpNo()));          // 관심 건만 DIRECT|APPROVAL — 팝업 단추 글자, 목표 건 null
        viewer.put("watch_case", !goal);                                    // 12-11 — 관심 건이면 담당자 고르기를 잠근다
        viewer.put("assignee_locked", !goal);                               // true = 시작은 주인 혼자, 담당자 변경은 '주인 다시 넣기·다른 담당 빼기'만
        viewer.put("can_owner_rejoin", !goal && watchOwner && !assignee && ABORTABLE.contains(p.getStateCd()));   // 12-11 이전에 시작돼 주인이 담당이 아닌 건 — [내가 다시 맡기]
        viewer.put("can_upload", assignee && taskState);   // 첨부 올리기(71) — 활성 담당자, 과제 행이 있는 상태
        boolean teamDirect = goal && assignments.teamDirect(me, bid);                              // 12-22 — 목표 건도 같은 팀이면 결재 없이 바로
        viewer.put("assignee_change_mode", goal && !teamDirect ? "APPROVAL" : "DIRECT");          // 12-08 — 목표 건 다른 팀 섞임·팀 불명은 팀장 결재, 관심 건·같은 팀은 즉시
        viewer.put("assignee_change_skip_available", goal && !teamDirect && targetSettings.isApprovalSkip());    // 시연 '결재 건너뛰기' 체크 상자를 보일지
        viewer.put("assignee_change_pending_req_id", goal ? pendingAssigneeChange(bid) : null);   // 진행 중 담당자 변경 결재 번호(없으면 null)
        m.put("viewer", viewer);
        m.put("lost_finish", lostFinish.view(bid, goal && assignee && PrepBoardService.CHECK_STATES.contains(p.getStateCd())));   // 12-13 {finished, finished_on, by_name, can_finish}
        m.put("lost_finish_cols", PrepLostFinishService.COLS);
        Map<String, Object> stv = stageSvc.stagesView(bid, p.getStateCd(), p.getConfirmedAt(), assignee, !assignee && leadMemoReader(me, p));   // 143 단계 4 + 145 3b — FIN_COMMITTEE·BIZ_COMMITTEE·BOARD·RATE_PRE (사번 없음)
        mergeStageTimes(stv, bid);   // 12-14 개최 시작 시각
        m.put("stages", stv);
        return m;
    }

    /** 12-14 상세 단계 응답의 meeting 에 start_time·event_rev 를 합친다(목록·홈은 stagesView 만 써서 N+1 없음). 읽기 실패 시 키 없음 = 화면이 시각 칸을 숨김. */
    @SuppressWarnings("unchecked")
    private void mergeStageTimes(Map<String, Object> stv, String bid) {
        Map<String, Map<String, Object>> tm;
        try {
            tm = eventSched.stageTimes(bid);
        } catch (RuntimeException e) {
            LOG.warn("stage time read failed type={}", e.getClass().getSimpleName());
            return;
        }
        for (Map.Entry<String, Map<String, Object>> e : tm.entrySet()) {
            Object st = stv.get(e.getKey());
            Object mt = st instanceof Map ? ((Map<String, Object>) st).get("meeting") : null;
            if (mt instanceof Map) { ((Map<String, Object>) mt).putAll(e.getValue()); }
        }
    }

    private static String disabledReason(String st, boolean manual, boolean assignee, boolean taskState, BidPrepTask t) {
        if ("PREPARING".equals(st)) {
            return "준비 중인 과제입니다.";
        }
        if ("NOT_APPLICABLE".equals(st)) {
            return "해당 없는 과제입니다.";
        }
        if ("LOCKED".equals(st)) {
            return "선행 과제가 끝나야 합니다.";
        }
        if (!manual) {
            return "자동으로 판정되는 과제입니다.";
        }
        if (!assignee) {
            return "담당자만 체크할 수 있습니다.";
        }
        if (!taskState) {
            return "지금 상태에서는 변경할 수 없습니다.";
        }
        if (t.getPrecondKey() != null) {
            return "이 과제는 아직 직접 체크할 수 없습니다. 선행 확인이 끝난 뒤 다시 시도하세요.";
        }
        return null;
    }

    /** 과제별 완료 조건 문구(화면 안내용). 모르는 과제 코드는 null. */
    private static String doneRule(String taskCd) {
        if ("T1".equals(taskCd) || "T2".equals(taskCd)) {
            return "다 마쳤으면 [완료로 표시]를 누르세요.";
        }
        if ("T3".equals(taskCd)) {
            return "수익성 분석표를 올리고 확정본으로 지정하면 완료됩니다.";
        }
        if ("T4".equals(taskCd)) {
            return "RFP 붙임서류를 1개 이상 올리면 완료됩니다.";
        }
        if ("T5".equals(taskCd)) {
            return "이사회 자료가 확정되면 완료됩니다(부결이어도 완료).";
        }
        if ("T6".equals(taskCd)) {
            return "대본을 마치면 [완료로 표시]를 누르세요.";
        }
        return null;
    }

    /** 결재 요청 요약 — 번호·상태·신청자·신청 시각. 개설 신청(open)이면 지명자(이름·직위)와 의견도 싣는다. */
    private Map<String, Object> requestOf(Long reqId, boolean open) {
        if (reqId == null) {
            return null;
        }
        ApprovalRequest r = requests.selectById(reqId);
        if (r == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("req_id", r.getReqId());
        m.put("status", r.getStatus());
        m.put("requester", person(r.getRequesterEmpNo()));
        m.put("requested_at", r.getCreatedAt());
        if (open) {
            m.put("nominees", nomineesOf(r.getPayload()));
            JsonNode c = readJson(r.getPayload()).path("comment");
            m.put("comment", c.isMissingNode() || c.isNull() || c.asText().isEmpty() ? null : c.asText());
        }
        return m;
    }

    /** 사번 또는 옛 이름 값 → 표시 이름. 빈값 null, 사용자가 있으면 그 이름, 사번 모양(7자리 숫자)인데 모르면 null(사번을 내보내지 않는다), 그 밖은 그대로. */
    private String displayNameOf(String v) {
        if (v == null || v.trim().isEmpty()) {
            return null;
        }
        String s = v.trim();
        SysUser u = users.selectByEmpNo(s);
        if (u != null && u.getName() != null && !u.getName().trim().isEmpty()) {
            return u.getName();
        }
        if (s.matches("[0-9]{7}")) {
            return null;
        }
        return v;
    }

    private Map<String, Object> person(String emp) {
        if (emp == null) {
            return null;
        }
        SysUser u = users.selectByEmpNo(emp);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("emp_no", emp);
        m.put("name", u == null ? null : u.getName());
        return m;
    }

    /** 020 BOARD_RESULT 코드 이름(화면 꼬리표용). 모르는 코드는 코드 그대로. */
    private static String boardResultName(String code) {
        if (code == null) {
            return null;
        }
        if ("PASSED".equals(code)) {
            return "가결";
        }
        if ("REJECTED".equals(code)) {
            return "부결";
        }
        if ("SCHEDULED".equals(code)) {
            return "의결 예정";
        }
        return code;
    }

    private static String stateName(BidPrep p) {
        if (CANCELLED.equals(p.getStateCd())) {   // 한 상태 코드, 두 표시명 — 개설 전은 확정 취소, 개설 뒤는 중단(qa P3-3)
            return p.getOpenedAt() == null ? "확정 취소" : "중단(미참여)";
        }
        if (IN_PROGRESS.equals(p.getStateCd())) {   // 024 시드 이름('진행(사전준비 중)')은 다시 실행할 수 없어 표시만 여기서 바꾼다
            return STATE_NAMES.get(IN_PROGRESS);
        }
        if (p.getStateName() != null) {
            return p.getStateName();
        }
        String n = STATE_NAMES.get(p.getStateCd());
        return n == null ? p.getStateCd() : n;
    }

    private Map<String, Object> stateOut(String bid, String state) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bid);
        m.put("state_cd", state);
        return m;
    }

    private static BidPrepTask find(List<BidPrepTask> tasks, String cd) {
        for (BidPrepTask t : tasks) {
            if (t.getTaskCd().equals(cd)) {
                return t;
            }
        }
        return null;
    }

    private void log(String bid, String event, String from, String to, String task, Long reqId, String reason,
                     SysUser by, Actor actor) {
        mapper.insertLog(bid, event, from, to, task, reqId, reason, by.getEmpNo(), BoardMaterialService.verified(actor),
                Times.nowIso());
    }

    // ── 내부: 역할·오류 ──────────────────────────────────────────────────

    private static String roleOf(SysUser u) {
        return u.getRole() == null ? "" : u.getRole().trim();
    }

    private static boolean isLead(SysUser u) {
        return BidAssignmentService.LEAD_ROLE.equals(roleOf(u));
    }

    private static boolean isHead(SysUser u) {
        return BidAssignmentService.HEAD_ROLE.equals(roleOf(u));
    }

    /** 영업팀·영업팀장. */
    private static boolean isSales(SysUser u) {
        return BidAssignmentService.MEMBER_ROLE.equals(roleOf(u)) || isLead(u);
    }

    /** 디자이너 — 목록 보기만(쓰기·담당이 아닌 건의 상세는 다른 규칙이 그대로 막는다). 디자이너 팀장 역할은 따로 없고 영업팀장이 받는다(Teams.leadOf). */
    private static boolean isDesigner(SysUser u) {
        return Teams.DESIGNER_TEAM.equals(roleOf(u));
    }

    private static void requireSales(SysUser me) {
        if (!isSales(me)) {
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
    }

    // ── 판정 함수(같은 패키지 재사용: PrepNobidService) ──────────────────────
    // 주의: 여기의 isSales = 영업팀·영업팀장, isLead = 영업팀장만이다. HeadRules.isSales/isLead(부장 포함)와 뜻이 다르다 — 섞지 않는다(security 11-19 중-1).

    /**
     * 팀장 자격 입력 — 영업팀장이고 그 건이 자기 팀 건인가(사용자 11-27 '팀장은 자기 팀에 대해서만 중단·확정 취소').
     * 아래 판정 함수는 이 값을 받아 순수 함수로 남는다(PrepServiceRulesTest).
     */
    boolean ownTeamLead(SysUser me, BidPrep p) {
        return WatchGate.isGoal(p) && isLead(me) && assignments.leadsCaseTeam(me, p);   // 140 C2 — 관심 건에는 '그 건 팀장' 자격이 없다
    }

    /**
     * 위원회 승인안 메모(사용자 12-06 '팀장님도 담당자 메모를') — 활성 담당자가 아니어도 이 건 팀의 영업팀장이 상세를 읽을 수 있으면 메모만 쓴다.
     * 새 규칙 없이 기존 판정 두 개의 곱이다: 팀장 자격({@link #ownTeamLead}) + 상세 열람({@link #canSee}). 부장·일반 영업·디자이너·타 팀 팀장은 false.
     * PrepWriteGate 가 BID_PREP 잠금 뒤에 부른다. ⚠️ 사번은 자기신고다.
     */
    boolean leadMemoReader(SysUser me, String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        return p != null && leadMemoReader(me, p);
    }

    boolean leadMemoReader(SysUser me, BidPrep p) {
        return isLead(me) && ownTeamLead(me, p) && canSee(me, p);
    }

    /** 확정 취소 권한(상태 무관) — 영업팀·영업팀장 중 확정한 사람, 또는 그 건 팀의 영업팀장(teamLead). 영업부장·디자이너는 없다. */
    static boolean hasUnconfirmAuthority(SysUser me, BidPrep p, boolean teamLead) {
        return isSales(me) && (me.getEmpNo().equals(p.getConfirmedBy()) || (isLead(me) && teamLead));
    }

    /** viewer.can_unconfirm — CONFIRMED 에서 확정 취소 권한이 있을 때. unconfirm() 의 서버 판정과 같은 식. */
    static boolean canUnconfirm(SysUser me, BidPrep p, boolean teamLead) {
        return CONFIRMED.equals(p.getStateCd()) && hasUnconfirmAuthority(me, p, teamLead);
    }

    /** 중단 권한(상태 무관) — 그 건 팀의 영업팀장만(11-27). */
    static boolean hasCancelAuthority(SysUser me, boolean teamLead) {
        return isLead(me) && teamLead;
    }

    /** viewer.can_cancel — 개설 뒤(IN_PROGRESS·WRITABLE·WRITING) 그 건 팀의 영업팀장. abort() 의 서버 판정과 같은 식. */
    static boolean canCancel(SysUser me, BidPrep p, boolean teamLead) {
        String st = p.getStateCd();
        return hasCancelAuthority(me, teamLead) && (IN_PROGRESS.equals(st) || WRITABLE.equals(st) || WRITING.equals(st));
    }

    /** 중단 단추 비활성 이유 — abort() 의 409 순서·코드와 같다(PLAN_PENDING → SUBMIT_PENDING → REOPEN_PENDING). */
    static String stopBlocked(String state, boolean submitPending, boolean reopenPending) {
        if (APPROVAL_PENDING.equals(state)) return "PLAN_PENDING";
        if (submitPending) return "SUBMIT_PENDING";
        if (reopenPending) return "REOPEN_PENDING";
        return null;
    }

    /** 12-13 Q3ⓒ — 제출 뒤 결과 전(SUBMIT_END)에 끝낼 때 고르는 사유 종류(닫힌 목록). 이력 응답의 표시 이름. */
    static final Map<String, String> END_REASON_NAMES = endReasonNames();

    private static Map<String, String> endReasonNames() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("WITHDRAW", "제안 철회");
        m.put("BID_VOID", "입찰 무산");
        m.put("ETC", "기타");
        return Collections.unmodifiableMap(m);
    }

    /** SUBMIT_END 는 필수·목록 안, 그 밖 종류는 비어 있어야 한다(오면 400 — 낡은 화면이 다른 종류로 기록하지 않게). 오류에 입력값을 싣지 않는다. */
    static String endReasonOf(String stopKind, String raw) {
        String v = raw == null ? null : raw.trim();
        if (v != null && v.isEmpty()) v = null;
        if (PrepStage5.SK_SUBMIT_END.equals(stopKind)) {
            if (v == null || !END_REASON_NAMES.containsKey(v)) {
                throw coded(400, "BAD_END_REASON", "끝내는 사유 종류(제안 철회·입찰 무산·기타)를 골라 주세요.");
            }
            return v;
        }
        if (v != null) throw coded(400, "BAD_END_REASON", "이 단계에서는 사유 종류를 고르지 않습니다.");
        return null;
    }

    /** 본문 stop_kind(선택 — 옛 화면·입찰 없음 창은 안 보냄). 모르는 값 400, 서버 판정과 다르면 409(화면을 연 뒤 결과가 바뀜). */
    static void requireSameStopKind(String raw, String serverKind) {
        String v = raw == null ? null : raw.trim();
        if (v == null || v.isEmpty()) return;
        if (!PrepStage5.STOP_KINDS.contains(v)) throw coded(400, "BAD_STOP_KIND", "단추 종류 값이 올바르지 않습니다.");
        if (!v.equals(serverKind)) throw coded(409, "STOP_KIND_CHANGED", "건의 단계가 바뀌었습니다. 화면을 새로 고친 뒤 다시 시도하세요.");
    }

    /** 영업팀·영업팀장·영업부장(디자이너 제외). */
    static boolean isSalesOrHead(SysUser me) {
        return isSales(me) || isHead(me);
    }

    /** 영업부장(이 파일의 isHead — HeadRules 와 섞지 않는다). */
    static boolean isHeadRole(SysUser me) {
        return isHead(me);
    }

    /** 이력 사유 칸(200자) 맞춤 — 결재 의견은 500자까지 받으므로 잘라 쓴다. 비면 null. */
    private static String clip(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static void requireTransit(int rows) {
        if (rows != 1) {
            throw stateChanged();
        }
    }

    private static JsonNode readJson(String s) {
        try {
            return JSON.readTree(s == null ? "{}" : s);
        } catch (IOException e) {
            throw new ApiException(500, "요청 내용을 읽을 수 없습니다.");
        }
    }

    private static List<String> textList(JsonNode arr) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : arr) {
            out.add(n.asText());
        }
        return out;
    }

    private static ApiException notReady(Eval ev) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "NOT_READY");
        d.put("message", "필수 과제가 모두 끝나지 않았습니다.");
        d.put("missing", new ArrayList<>(ev.missing));
        return ApiException.withDetail(409, d);
    }

    private static ApiException stateChanged() {
        return coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
    }

    private static ApiException alreadyActive() {
        return coded(409, "PREP_ALREADY_ACTIVE", "이 기관에는 이미 진행 중인 제안 건이 있습니다.");
    }

    static final String WATCH_SOLO_MSG = "관심 기관 건은 ♥를 켠 사람 혼자 준비합니다. 다른 담당자는 목표 기관으로 옮긴 뒤 지정할 수 있습니다.";
    static final String WATCH_OWNER_FIXED_MSG = "관심 기관 건은 ♥를 켠 사람이 늘 담당입니다. 이 사람은 담당에서 뺄 수 없습니다.";

    /**
     * 사용자 12-11 ①③ — 관심 건 시작 담당 = ♥ 주인 한 명. 비우면 주인, 주인 말고 다른 사번이 하나라도 있으면 400 WATCH_SOLO_ASSIGNEE(쓰기 전, 사번은 싣지 않는다).
     * 여기 오는 me 는 hasStartAuthority 를 통과한 주인이다(관심 건은 주인만 시작).
     */
    private List<String> watchSoloTargets(SysUser me, List<String> empNos) {
        if (empNos != null) {
            for (String raw : empNos) {
                String e = raw == null ? null : raw.trim();
                if (!me.getEmpNo().equals(e)) {
                    throw coded(400, "WATCH_SOLO_ASSIGNEE", WATCH_SOLO_MSG);
                }
            }
        }
        assignments.requireAssignable(me.getEmpNo());   // ACTIVE·영업팀/영업팀장(400, 쓰기 전)
        List<String> out = new ArrayList<>();
        out.add(me.getEmpNo());
        return out;
    }

    /**
     * 사용자 12-11 ②③ — 관심 건 담당자 변경: 주인 말고는 추가할 수 없고(400 WATCH_SOLO_ASSIGNEE), 주인은 뺄 수 없다(400 WATCH_OWNER_FIXED).
     * 주인 자신을 다시 넣기(기존 건 복귀)와 다른 담당 빼기는 허용 — 기존 다른 담당 행은 지우지 않는다.
     */
    private static void requireWatchSoloChange(BidPrep p, PrepIn.AssigneeChange in) {
        String owner = p.getOriginEmpNo();
        if (in == null) {
            return;
        }
        if (in.getRemoveEmpNos() != null) {
            for (String raw : in.getRemoveEmpNos()) {
                if (raw != null && raw.trim().equals(owner)) {
                    throw coded(400, "WATCH_OWNER_FIXED", WATCH_OWNER_FIXED_MSG);
                }
            }
        }
        if (in.getAddEmpNos() != null) {
            for (String raw : in.getAddEmpNos()) {
                String e = raw == null ? null : raw.trim();
                if (owner == null || !owner.equals(e)) {
                    throw coded(400, "WATCH_SOLO_ASSIGNEE", WATCH_SOLO_MSG);
                }
            }
        }
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }

    // ── 대시보드(PrepBoardService, NEXT 102) 전용 읽기 창 — 판정·열람 규칙을 복제하지 않으려고 연다. 쓰기 없음. ──

    /** 저장된 DONE_YN 기준 과제 상태(LOCKED|TODO|DONE|NOT_APPLICABLE|PREPARING). 사실 판정을 다시 맞추지 않는다(list 와 같음). */
    Map<String, String> boardTaskStates(BidPrep p, List<BidPrepTask> tasks) {
        return new LinkedHashMap<>(evaluate(p, tasks).state);
    }

    /**
     * 상세 열람 규칙(canSee) 그대로 — 대시보드 행의 can_view(행을 눌러 상세가 열리는가). 대시보드 열람 자체는 PrepBoardService 가 정한다.
     * 쓰기 권한 판정에 쓰지 말 것 — "볼 수 있다"만 뜻한다(security 11-23 F5).
     */
    boolean boardCanSee(SysUser me, BidPrep p) {
        return canSee(me, p);
    }

    /** reach 를 한 번 계산해 목록에서 재사용(행마다 reach 를 다시 읽지 않는다). reach null = 옛 규칙. */
    boolean boardCanSee(SysUser me, BidPrep p, OrgScope.Reach reach) {
        return canSee(me, p, reach);
    }

    /** 184 ① — 대시보드 목록용: reach·끝남 판정 입력을 목록당 한 번 읽어 넘긴다. */
    boolean boardCanSee(SysUser me, BidPrep p, OrgScope.Reach reach, BidAssignmentService.HistoryProbe hp) {
        return canSee(me, p, reach, true, hp);
    }

    /** 상태 표시명(개설 전 확정 취소 / 개설 뒤 중단 구분 포함). */
    static String boardStateName(BidPrep p) {
        return stateName(p);
    }
}
