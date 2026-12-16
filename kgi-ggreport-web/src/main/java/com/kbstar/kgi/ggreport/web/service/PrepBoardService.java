package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BankContractCode;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidTarget;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardBank;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepBoardIn;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 대시보드(NEXT 102) — 행 = 제안 확정 건(진행 중 건은 목표 건당 1줄, 탈락·협약 완료 건은 건마다 1줄 — NEXT 125 S3b, include_ended 면 끝난 건은 건마다 1줄 — planner 11-23 P3-6), 열 = 엑셀 체크리스트 27칸(PrepBoardColumns).
 * 이름 가림: 상세를 못 여는 끝난 건(ended·can_view=false)은 확정자·담당자·체크자 이름을 모두 싣지 않는다(planner 11-23 P3-4).
 * 칸 값은 아이콘 4값(V 완료 DONE · △ 진행 IN_PROGRESS · - 대상 아님 NA · 빈칸 시작 전 NONE, 사용자 11-20 ③). 날짜는 입력받지 않고 서버가 체크한 날(KST)을 남긴다.
 * 열람: 영업팀·영업팀장·영업부장(영업부서 전원, ⑥) — 디자이너·그 밖은 403. 체크: 그 건의 활성 담당자만(setTask 와 같은 규칙, 팀장·부장도 담당이 아니면 403).
 * 조회 범위(사용자 11-24): scope=mine|team|dept(없으면 역할 기본값, 그 밖 400) — 편의 거르기이지 열람 경계가 아니다(상세는 canSee 그대로).
 * 담당 미정(시작 전) 건은 부서 작업에 싣고, 확정한 사람이 팀 사람이면 팀 작업에도 싣는다(사용자 11-27 "팀원이 했다면 팀작업에 보이는게 맞아, 근데 팀원이 아니라면 부서작업으로") — 목록 표시만 바뀐다.
 * 입찰 예정일(⑤, 사용자 11-23): 공고가 나온 기관은 공고 제출 마감일(EXT_CHECK notice·found·DEADLINE_AT 최신 1건, 지났어도 그대로), 없으면 약정 만료일.
 * 근거는 bid_expected_basis(notice|expiry). 행 순서: 입찰 예정일 오름차순(없으면 맨 뒤) → 확정 시각 → 기관 이름.
 * 저장: 건 행 잠금 → 담당 검사(security 3·4) → … → 추가 전용 INSERT + 성공 감사(같은 트랜잭션). 감사·접근 이력에 아이콘 값·날짜·이름을 넣지 않는다.
 * ⚠️ 사번은 X-Emp-No 자기신고 — 역할·담당 검사는 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Service
public class PrepBoardService {

    private static final Logger LOG = LoggerFactory.getLogger(PrepBoardService.class);

    public static final String ACT_LIST = "DASH_LIST";
    public static final String ACT_LIST_ENDED = "DASH_LIST_ENDED";   // include_ended 를 켠 목록(security F2) — 끝난 건을 보았는지 감사에 남긴다
    public static final String ACT_CHECK = "DASH_CHECK";
    public static final String ACT_SAME = "DASH_CHECK_SAME";
    public static final String ACT_LIST_ROW = "DASH_LIST_ROW";   // 목록에 실린 결재 끝난 건마다 한 줄(planner 11-23 P3-3) — 요약 줄과 같은 LOGGED_AT
    /** 목록 감사에 건 번호를 남기는 상태 — 사전준비가 시작된 건(목표 기관 결재를 거쳐 담당이 정해진 건, 11-25 planner 0057 ①). 사용자 불변 규칙 "결재 끝난 건의 모든 행위는 누가·어느 화면·어느 버튼". */
    public static final Set<String> AUDIT_ROW_STATES = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList(PrepService.IN_PROGRESS, PrepService.APPROVAL_PENDING, PrepService.WRITABLE, PrepService.WRITING)));
    /**
     * 대시보드 손 체크 허용 상태 — 개설 승인 이후(진행·결재 대기·작성 가능·작성 중)만(NEXT 102 팀 결정 A, planner 11-23 밤).
     * 승인 전(CONFIRMED·OPEN_PENDING)은 담당 배정이 아직 없어 체크 주체가 없으므로 읽기 전용, 취소·중단도 막힌다. 허용 목록이라 모르는 상태는 409.
     * PrepService.TASK_STATES(과제 체크)와 일부러 따로 둔다 — 그쪽을 바꾸지 말 것(fa 담당).
     * 승인 전 건은 실제 흐름에서 담당 검사에서 먼저 403(D31), 담당이 남은 합성 상태는 상태 검사에서 409 STATE_CHANGED(D24).
     */
    static final Set<String> CHECK_STATES = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            PrepService.IN_PROGRESS, PrepService.APPROVAL_PENDING, PrepService.WRITABLE, PrepService.WRITING)));
    public static final String SCOPE_MINE = "mine", SCOPE_TEAM = "team", SCOPE_DEPT = "dept";
    static final List<String> SCOPES = Collections.unmodifiableList(Arrays.asList(SCOPE_MINE, SCOPE_TEAM, SCOPE_DEPT));
    /**
     * 팀 작업에 실리는 상태 — 사전준비가 시작된 건(옛 개설 승인 또는 11-25 결재 없는 시작, 사용자 11-24). 허용 목록이라 모르는 상태는 빠진다.
     * 담당 미정(시작 전) 건은 부서 작업에 싣고, 확정한 사람이 팀 사람이면 팀 작업에도 싣는다(사용자 11-27, inScope).
     * CHECK_STATES 와 값은 같지만 뜻이 달라 따로 둔다(체크 허용 ≠ 열람 범위) — 한쪽을 바꿀 때 다른 쪽을 따라 바꾸지 말 것.
     */
    static final Set<String> SCOPE_OPENED_STATES = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            PrepService.IN_PROGRESS, PrepService.APPROVAL_PENDING, PrepService.WRITABLE, PrepService.WRITING)));
    static final String BASIS_NOTICE = "notice", BASIS_EXPIRY = "expiry";
    static final String NONE = "NONE", IN_PROGRESS = "IN_PROGRESS", DONE = "DONE", NA = "NA";
    static final String MARK_GROUP = "DASH_MARK";          // 054 코드표
    private static final List<String> MARKS = Collections.unmodifiableList(Arrays.asList(DONE, IN_PROGRESS, NA, NONE));
    static final String WON = "WON", LOST = "LOST";
    /** 띠 칸·건 상태 판정에 쓰는 칸(PrepStage5 입력, PrepMapper.selectStageMarks 와 같은 목록). */
    static final List<String> STAGE_COLS = Collections.unmodifiableList(Arrays.asList("PROPOSAL_SUBMIT", "RESULT", "CEREMONY", "AGREE_LEGAL"));
    /** C1 — 끝남 표시(PrepStage5.isFinal)를 바꾸는 칸: 결과발표·협약식·협약서. 이 칸 저장은 건 → 기관 순으로 잠근다. */
    static final Set<String> STAGE_LOCK_COLS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList("RESULT", "CEREMONY", "AGREE_LEGAL")));
    /** 결과발표 칸만 받는 값(067 DASH_MARK 선정·탈락) — 옛 DONE·IN_PROGRESS 는 새로 저장하지 못하고 읽기에서만 그대로 나온다. */
    static final List<String> RESULT_MARKS = Collections.unmodifiableList(Arrays.asList(WON, LOST, NA, NONE));
    private static final Map<String, String> SYMBOLS;
    private static final Map<String, String> DEFAULT_NAMES;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    static {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put(DONE, "V"); s.put(IN_PROGRESS, "△"); s.put(NA, "-"); s.put(NONE, "");
        SYMBOLS = Collections.unmodifiableMap(s);
        Map<String, String> n = new LinkedHashMap<String, String>();
        n.put(DONE, "완료"); n.put(IN_PROGRESS, "진행"); n.put(NA, "대상 아님"); n.put(NONE, "시작 전"); n.put(WON, "선정"); n.put(LOST, "탈락");
        DEFAULT_NAMES = Collections.unmodifiableMap(n);
    }

    private final PrepMapper preps;
    private final PrepBoardMapper mapper;
    private final PrepService prep;
    private final BidAssignmentService assignments;
    private final NoticeRoundService notices;
    private final PrepAudit audit;
    private final ExtCheckMapper extChecks;
    private final PrepDocMapper docs;
    private final TargetLinkService links;   // NEXT 125 S3b C1 — 목표 건 연결 조회(결과 되돌리기 판정)
    private final PrepStageService stageSvc; // NEXT 145 3b — 금리 승인 칸(계산 칸) 일괄 읽기
    private final PrepSubmitService submits; // 12-07 — 제안서 제출 칸 = [제출] 팀장 확인 결과(결재 중 판정)
    private final PrepPlanMapper plans;      // 12-08 S2 — 내부 마감일·행사 날짜(BID_PREP_PLAN 현재 값, 모든 건)
    private final EventSchedReader events;   // 12-08 S2 — PT 시각·장소(BID_EVENT_SCHED 현재 값)
    private final PrepMeetingDates meetings; // 12-08 — 위원회·이사회 개최일 단일 읽기(대상 아님·미정·자료 날짜 보완)
    private final PrepLeadLock leadLock;     // 12-11 ⑬ⓑ — [제안 준비완료] 결재 뒤 1·2구간 칸 잠금
    private final PrepLostFinishService lostFinish;   // 12-13 — 결과발표 탈락 마무리(108)
    /** 임박 기준(일) — 내부 마감 n일 전부터 임박(사용자 12-07 결정, 기본 3). 0~30으로 자른다. */
    @Value("${ggreport.prep-board.due-soon-days:3}")
    private int dueSoonDays = 3;

    public PrepBoardService(PrepMapper preps, PrepBoardMapper mapper, PrepService prep, BidAssignmentService assignments,
                            NoticeRoundService notices, PrepAudit audit, ExtCheckMapper extChecks, PrepDocMapper docs,
                            TargetLinkService links, PrepStageService stageSvc, PrepSubmitService submits,
                            PrepPlanMapper plans, EventSchedReader events, PrepMeetingDates meetings, PrepLeadLock leadLock,
                            PrepLostFinishService lostFinish) {
        this.lostFinish = lostFinish;
        this.leadLock = leadLock;
        this.preps = preps; this.mapper = mapper; this.prep = prep; this.assignments = assignments;
        this.notices = notices; this.audit = audit; this.extChecks = extChecks; this.docs = docs; this.links = links;
        this.stageSvc = stageSvc; this.submits = submits; this.plans = plans; this.events = events; this.meetings = meetings;
    }

    /** 현황 표가 plan 에서 바로 읽는 일정 단계 — 내부 마감(PROPOSAL)·PT·협약식. 위원회·이사회는 PrepMeetingDates.resolve. */
    static final List<String> PLAN_STEPS = Collections.unmodifiableList(Arrays.asList("PROPOSAL", "PT", "CEREMONY", PrepSteps.FINAL_SUBMIT_DUE));

    /** 띠 판정 입력 — 현재 체크 값(칸 → 값). */
    private static Map<String, String> stageInput(Map<String, PrepBoardCheck> ck) {
        Map<String, String> mk = new HashMap<String, String>();
        if (ck != null) { for (String sc : STAGE_COLS) { if (ck.containsKey(sc)) { mk.put(sc, ck.get(sc).getMarkCd()); } } }
        return mk;
    }

    /** NEXT 125 S3b — 진행 중 줄 묶음 열쇠(qa P2-1: 건 단위). 이어진 목표 건이 있으면 기관#번호, 없으면 기관|대상|순위|기타 이름. */
    static String rowKey(BidPrep p, Map<String, Integer> targetOf) {
        Integer t = targetOf.get(p.getBidCaseId());
        if (t != null) { return p.getInstitutionId() + "#" + t; }
        String subj = p.getBidSubjectCd() == null ? BidSubjects.MAIN_BANK : p.getBidSubjectCd();
        return p.getInstitutionId() + "|" + subj + "|" + (p.getBidRankCd() == null ? "" : p.getBidRankCd()) + "|"
                + (BidSubjects.ETC.equals(subj) ? BidTargetKeys.etcKey(p.getBidSubjectEtc()) : "");
    }

    /**
     * 11단계 제출서류 숫자(NEXT 133, 069·070) — 건마다 한 번에. 읽기가 실패하면(표 미적용·DB 오류) null — 칸의 docs_* 세 개를 null 로 둬 현황 표 전체는 그대로 낸다
     * (0 으로 두면 근거 없는 숫자가 된다, security 11-29 C5).
     */
    private Map<String, PrepDocCount> docCounts() {
        try {
            Map<String, PrepDocCount> m = new HashMap<String, PrepDocCount>();
            for (PrepDocCount c : docs.selectDocCounts()) { m.put(c.getBidCaseId(), c); }
            return m;
        } catch (DataAccessException e) {
            LOG.warn("제출서류 숫자를 읽지 못했다(현황 표는 그대로, 숫자 칸만 비움): cause={}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** SUBMIT_DOCS 칸에 docs_listed(목록 수)·docs_required(필수 m)·docs_ready(그중 준비 n)를 더한다. counts 가 null(읽기 실패)이면 셋 다 null, 건에 목록이 없으면 0·0·0. */
    private static void putDocCounts(Map<String, Object> cell, Map<String, PrepDocCount> counts, String bid) {
        PrepDocCount c = counts == null ? null : counts.get(bid);
        cell.put("docs_listed", counts == null ? null : (Object) (c == null ? 0 : c.getListed()));
        cell.put("docs_required", counts == null ? null : (Object) (c == null ? 0 : c.getReqTotal()));
        cell.put("docs_ready", counts == null ? null : (Object) (c == null ? 0 : c.getReqReady()));
        cell.put("docs_done_on", docsDoneOn(c));
    }

    static String docsDoneOn(PrepDocCount c) {
        if (c == null || c.getReqTotal() < 1 || c.getReqReady() < c.getReqTotal()) { return null; }
        return kstDate(c.getReqDoneAt());
    }

    /** 점검 불가 사유(check_block) — null 이면 can_check. 상태 먼저, 담당 여부 나중(PUT save 는 반대로 담당 403 이 먼저지만 응답에는 상태가 더 알기 쉽다). */
    // CANCELLED·승인 전 등 상태 판정을 담당 판정보다 먼저 한다 — 이름 가림 줄(P3-4)에서 담당 여부가 새지 않게. 순서를 바꾸지 말 것.
    static String checkBlock(String stateCd, boolean mine) {
        if (!CHECK_STATES.contains(stateCd)) {
            if (PrepService.CONFIRMED.equals(stateCd) || PrepService.OPEN_PENDING.equals(stateCd)) { return "PRE_OPEN"; }
            if (PrepService.CANCELLED.equals(stateCd)) { return "ENDED"; }
            return "STATE";
        }
        return mine ? null : "NOT_MINE";
    }

    /** 만료 판정 — 날짜 풀이는 BankContractRules 한 곳(YYYY=12-31, YYYY-MM=그 달 말일). 오늘 만료는 유효, null·파싱 불가는 만료로 보아 제외. */
    static boolean expired(String termTo, LocalDate today) {
        LocalDate end = BankContractRules.endOrNull(termTo == null ? null : termTo.trim());
        return end == null || end.isBefore(today);
    }

    /** 역할 기본값(팀 결정 11-24): 영업부장 dept, 영업팀장 team, 영업팀 mine. */
    static String defaultScope(SysUser u) {
        String r = u.getRole() == null ? "" : u.getRole().trim();
        if (BidAssignmentService.HEAD_ROLE.equals(r) || Teams.EXEC_ROLE.equals(r)) { return SCOPE_DEPT; }
        if (BidAssignmentService.LEAD_ROLE.equals(r)) { return SCOPE_TEAM; }
        return SCOPE_MINE;
    }

    /** 파라미터가 없을 때만 역할 기본값. 빈 값·대소문자 다름·공백 포함은 400(입력값을 메시지에 되풀이하지 않는다). */
    static String resolveScope(SysUser u, String raw) {
        if (raw == null) { return defaultScope(u); }
        if (!SCOPES.contains(raw)) {
            throw coded(400, "BAD_SCOPE", "조회 범위는 내 작업·팀 작업·부서 작업 중 하나여야 합니다.");
        }
        return raw;
    }

    /** 감사 TASK_CD 값 — 형식이 맞을 때만 SCOPE_*, 아니면 null(입력값을 감사에 싣지 않는다). */
    public static String scopeTag(String scope) {
        return scope != null && SCOPES.contains(scope) ? "SCOPE_" + scope.toUpperCase(java.util.Locale.ROOT) : null;
    }

    /**
     * 범위 판정. active: 그 건의 활성 담당 사번, ever: 끝난 건의 배정 이력 사번, team: 팀 사번(null 이면 팀 제한 없음 — 부장의 team).
     * mine = 활성 담당 + 시작 전 건(확정됨·개설 대기, 끝난 건이면 시작 전 확정 취소)의 확정자 + 끝난 건은 옛 담당도.
     * 남이 담당을 맡은 건은 확정자의 내 작업이 아니다(사용자 11-27 Q-2026-11-27-01) — 보려면 팀·부서 작업, 열려면 담당 추가.
     * team = 사전준비 시작 뒤(SCOPE_OPENED_STATES) + 끝난 건은 시작 뒤 중단(OPENED_AT 있음) 중, 담당(끝난 건은 옛 담당)이 팀 사번에 드는 건.
     * dept(와 팀 제한 없는 부장의 team) = 시작 뒤 건 전부 + 담당 미정 건(시작 전 = 확정됨·개설 대기, 끝난 건이면 시작 전 확정 취소) —
     * 사용자 11-27 "'담당 미정'인 건은 '부서 작업'에 — 개인 것도 팀 것도 아니면 부서에 소속". 담당 미정 건은 확정한 사람이 팀 사람이면 팀 작업에도 싣고, 아니면 부서 작업에서 본다(사용자 11-27 "팀원이 했다면 팀작업에 보이는게 맞아, 근데 팀원이 아니라면 부서작업으로").
     * 모르는 상태는 어느 범위에도 싣지 않는다. 목록 거르기일 뿐 열람(canSee)은 그대로 — 못 여는 줄은 can_view=false.
     */
    static boolean inScope(String scope, BidPrep p, String meEmp, Set<String> active, Set<String> ever, Set<String> team) {
        boolean ended = PrepService.CANCELLED.equals(p.getStateCd());
        // 시작 전(=담당 미정) 판정은 활성 담당 수가 아니라 상태로 한다 — 끝난 건은 담당이 모두 풀려(중단 시 해제) 수로는 시작 전/뒤를 못 가르고,
        // 모르는 상태는 넓히지 않는다(opened 판정·checkBlock PRE_OPEN 과 짝).
        boolean preStart = ended ? p.getOpenedAt() == null
                : PrepService.CONFIRMED.equals(p.getStateCd()) || PrepService.OPEN_PENDING.equals(p.getStateCd());
        if (SCOPE_MINE.equals(scope)) {
            if (active.contains(meEmp)) { return true; }
            if (preStart) { return meEmp.equals(p.getConfirmedBy()); }
            return ended && ever.contains(meEmp);
        }
        boolean opened = ended ? p.getOpenedAt() != null : SCOPE_OPENED_STATES.contains(p.getStateCd());
        if (SCOPE_DEPT.equals(scope) || team == null) { return opened || preStart; }   // 부장의 team = dept(D52)
        // 담당 미정 건은 확정한 사람이 팀 사람이면 팀 작업에도 싣는다(opened 와 preStart 는 겹치지 않는다 — 끝난 건은 OPENED_AT 유무, 아니면 상태 집합이 다르다).
        if (preStart) { return p.getConfirmedBy() != null && team.contains(p.getConfirmedBy()); }
        if (!opened) { return false; }
        for (String e : ended ? ever : active) {
            if (team.contains(e)) { return true; }
        }
        return false;
    }

    /** 영업부서 전원 — 영업팀·영업팀장·영업부장(사용자 11-20 ⑥). */
    static boolean canList(SysUser u) {
        String r = u.getRole() == null ? "" : u.getRole().trim();
        return BidAssignmentService.MEMBER_ROLE.equals(r) || BidAssignmentService.LEAD_ROLE.equals(r)
                || BidAssignmentService.HEAD_ROLE.equals(r) || OrgScope.isCeo(u) || OrgScope.isExecHead(u);   // 대표·본부장은 읽기 전용(조직 개편 Q1)
    }

    /** 행 순서 — 입찰 예정일(공고 마감일 우선, 없으면 약정 만료일) 오름차순(없으면 맨 뒤) → 확정 시각 → 기관 이름. noticeDue: 기관 → 공고 마감일. */
    static Comparator<BidPrep> rowOrder(final Map<String, String> noticeDue) {
        return new Comparator<BidPrep>() {
            @Override
            public int compare(BidPrep a, BidPrep b) {
                int c = nullsLast(dueOf(a, noticeDue), dueOf(b, noticeDue));
                if (c != 0) { return c; }
                c = nullsLast(a.getConfirmedAt(), b.getConfirmedAt());
                if (c != 0) { return c; }
                return nullsLast(a.getInstitutionName(), b.getInstitutionName());
            }
        };
    }

    /** 공고 마감일이 없을 때의 순서(약정 만료일만) — U5 가 고정한다. */
    static final Comparator<BidPrep> ROW_ORDER = rowOrder(Collections.<String, String>emptyMap());

    static String dueOf(BidPrep p, Map<String, String> noticeDue) {
        String n = p.getInstitutionId() == null ? null : noticeDue.get(p.getInstitutionId());
        return n != null ? n : expiryOf(p);
    }

    private static String expiryOf(BidPrep p) {
        String d = p.getContractEnd();
        return d == null || d.trim().isEmpty() ? null : d.trim();
    }

    /** 기관 → 공고 제출 마감일(YYYY-MM-DD, 엄격 검사). 묶음 질의 한 번. 형식이 틀린 값은 버린다(약정 만료일로 돌아간다 — 원문을 내보내지 않는다). */
    private Map<String, String> noticeDeadlines() {
        Map<String, String> m = new HashMap<String, String>();
        for (ExtCheck c : extChecks.selectLatestNoticeDeadlines()) {
            String d = noticeDeadline(c);
            if (c.getInstitutionId() != null && d != null) { m.put(c.getInstitutionId(), d); }
        }
        return m;
    }

    static String noticeDeadline(ExtCheck check) {
        if (check == null || check.getDeadlineAt() == null) { return null; }
        try {
            return LocalDate.parse(check.getDeadlineAt().trim()).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static int nullsLast(String a, String b) {
        if (a == null) { return b == null ? 0 : 1; }
        if (b == null) { return -1; }
        return a.compareTo(b);
    }

    // ── 목록(행 × 열 한 번에) ─────────────────────────────────────────
    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me, boolean includeEnded, String scopeRaw) {
        if (!canList(me)) {
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
        String scope = resolveScope(me, scopeRaw);   // 403 다음에 400 — 영업부서 밖은 범위 값과 무관하게 403
        Map<String, List<String>> names = new HashMap<String, List<String>>();
        Set<String> mine = new HashSet<String>();   // 활성 담당(isActiveAssignee 와 같은 기준: BID_ASSIGNMENT.ACTIVE_YN=1 + 사번) — 묶음 질의로 판정
        Map<String, Set<String>> activeEmps = new HashMap<String, Set<String>>();
        for (PrepBoardRef a : mapper.selectActiveAssignees()) {
            if (a.getName() != null) { bucket(names, a.getBidCaseId()).add(a.getName()); }
            if (me.getEmpNo().equals(a.getEmpNo())) { mine.add(a.getBidCaseId()); }
            bucketSet(activeEmps, a.getBidCaseId()).add(a.getEmpNo());
        }
        Map<String, Set<String>> everEmps = new HashMap<String, Set<String>>();
        if (includeEnded && !SCOPE_DEPT.equals(scope)) {   // dept 는 사람을 보지 않는다 — 질의 생략
            for (PrepBoardRef a : mapper.selectEndedEverAssignees()) { bucketSet(everEmps, a.getBidCaseId()).add(a.getEmpNo()); }
        }
        OrgScope.Reach reach = assignments.reach(me);   // 조직 개편 U2 — 목이면 null → 옛 규칙
        boolean headLike = reach != null ? reach.headLike() : BidAssignmentService.HEAD_ROLE.equals(me.getRole() == null ? "" : me.getRole().trim());
        Map<String, String> caseDepts = reach == null || reach.deptCds == null ? null : assignments.caseDepts();
        BidAssignmentService.HistoryProbe hp = assignments.historyProbe(me, reach, caseDepts);   // 184 ① — 행마다 끝남 판정 질의를 하지 않게(목록당 1회)
        Set<String> team = null;   // null = 팀 제한 없음(dept, 부장의 team)
        boolean teamResolved = true;
        if (SCOPE_TEAM.equals(scope) && !headLike) {
            Set<String> t = assignments.salesTeamEmpNos(me);
            teamResolved = t != null;
            team = t != null ? t : Collections.singleton(me.getEmpNo());   // 팀장을 못 정하면 나 혼자로 좁힌다(넓히지 않음)
        }
        Set<String> none = Collections.<String>emptySet();
        // NEXT 125 S3b — 진행 중(막는 활성) 건은 '목표 건'마다 1줄: 열쇠 = 이어진 목표 건(기관#번호), 없으면 기관|대상|순위|기타 이름(옛 건, rowKey).
        //   selectList 는 CONFIRMED_AT DESC — 같은 열쇠에 둘이면 최근 확정 1건(범위 거르기보다 먼저 — 옛 중복이 대신 올라오지 않게).
        // 탈락·협약 완료로 끝난 건(상태는 활성)은 묶지 않고 건마다 1줄(case_status 로 구분, 사용자 11-26 ①).
        // 끝난 건(CANCELLED)은 include_ended 일 때 건마다 1줄 — 같은 기관의 옛 취소·중단 건도 열 수 있게(planner 11-23 P3-6).
        Map<String, Map<String, PrepBoardCheck>> checks = new HashMap<String, Map<String, PrepBoardCheck>>();
        for (PrepBoardCheck c : mapper.selectCurrent()) {
            Map<String, PrepBoardCheck> m = checks.get(c.getBidCaseId());
            if (m == null) { m = new HashMap<String, PrepBoardCheck>(); checks.put(c.getBidCaseId(), m); }
            m.put(c.getColCd(), c);
        }
        Map<String, Integer> targetOf = PrepService.targetIndex(preps.selectLinkedTargets());
        List<BidPrep> ordered = new ArrayList<BidPrep>();
        Set<String> activeKeys = new HashSet<String>();
        for (BidPrep p : preps.selectList()) {
            if (p.getOriginCd() != null && !WatchGate.GOAL.equals(p.getOriginCd())) {
                continue;   // 140 C2 — 관심(비GOAL) 건은 범위 목록에서도 빠진다(selectList 가 이미 GOAL 만 — 이중 방어, 열람은 canSee 의 WatchGate)
            }
            if (!PrepService.CANCELLED.equals(p.getStateCd())) {
                if (!PrepStage5.isFinal(stageInput(checks.get(p.getBidCaseId()))) && !activeKeys.add(rowKey(p, targetOf))) { continue; }
            } else if (!includeEnded) {
                continue;
            }
            String bid = p.getBidCaseId();
            if (inScope(scope, p, me.getEmpNo(), activeEmps.containsKey(bid) ? activeEmps.get(bid) : none,
                    everEmps.containsKey(bid) ? everEmps.get(bid) : none, team)
                    && (SCOPE_MINE.equals(scope) || reach == null || reach.deptCds == null || assignments.inReach(p, reach, caseDepts))) {
                ordered.add(p);   // 켜짐: 팀·부서 작업은 건 부서 ∈ 내 부서만(내 작업은 그대로, Q3)
            }
        }
        Map<String, String> noticeDue = noticeDeadlines();
        Collections.sort(ordered, rowOrder(noticeDue));
        Map<String, List<BidPrepTask>> tasks = new HashMap<String, List<BidPrepTask>>();
        for (BidPrepTask t : mapper.selectAllTasks()) { bucket(tasks, t.getBidCaseId()).add(t); }
        Map<String, String> confirmers = new HashMap<String, String>();
        for (PrepBoardRef c : mapper.selectConfirmers()) { confirmers.put(c.getBidCaseId(), c.getName()); }
        Set<String> designFinal = ProposalFinals.confirmedCases(mapper);   // NEXT 196 — 확정본(디자이너 또는 영업 최종본)
        Map<String, Map<String, Object>> notice = new HashMap<String, Map<String, Object>>();
        Object items = notices.current(me.getEmpNo()).get("items");
        if (items instanceof List) {
            for (Object o : (List<?>) items) {
                @SuppressWarnings("unchecked") Map<String, Object> n = (Map<String, Object>) o;
                notice.put(String.valueOf(n.get("institution_id")), n);
            }
        }
        Map<String, String> noticeNames = codeNames("NOTICE_STATUS");
        String today = Times.todayKst();
        Map<String, PrepDocCount> docCounts = docCounts();   // NEXT 133: 11단계 제출서류 숫자 — 질의 1회, 읽기 실패면 null(칸 숫자만 비움)
        Set<String> pendingSubmit = submits.pendingByCase();   // 12-07 — 제출 칸 진행(결재 중) 판정, 질의 1회
        Set<String> reopenPendingSubmit = submits.reopenPendingByCase();   // 12-08 — 확정 취소 대기 표기, 질의 1회
        // 12-08 S2 — 제안 준비 재료(proposal_prep): 질의 3회. 읽기 실패면 known=false 로 그 재료만 비운다(표 전체 500 금지, docCounts 와 같은 방식)
        // 질의마다 따로 읽는다 — 하나가 실패해도 나머지는 살린다. known = 일정(plans) 읽기 성공, 품의 건수 읽기 실패는 apprCnt == null(appr.count null)
        Map<String, PrepPlanDate> planOf;
        Map<String, EventSched> eventOf;
        Map<String, Integer> apprCnt;
        boolean prepKnown = true;
        try {
            planOf = planIndex(plans.selectCurrentBySteps(PLAN_STEPS));
        } catch (RuntimeException e) {
            LOG.warn("제안 준비 일정을 읽지 못했다(현황 표는 그대로): cause={}", e.getClass().getSimpleName());
            planOf = Collections.<String, PrepPlanDate>emptyMap();
            prepKnown = false;
        }
        try {
            eventOf = events.currentAll();
        } catch (RuntimeException e) {
            LOG.warn("제안 준비 행사 시각을 읽지 못했다(현황 표는 그대로): cause={}", e.getClass().getSimpleName());
            eventOf = Collections.<String, EventSched>emptyMap();
        }
        try {
            apprCnt = countIndex(preps.selectValidAttachCountsByTask("PROP_APPR"));
        } catch (RuntimeException e) {
            LOG.warn("제안 준비 품의 건수를 읽지 못했다(현황 표는 그대로): cause={}", e.getClass().getSimpleName());
            apprCnt = null;
        }
        Map<String, Map<String, PrepMeetingDates.Meeting>> meetingOf;
        try {
            List<String> ids = new ArrayList<String>();
            for (BidPrep p : ordered) { ids.add(p.getBidCaseId()); }
            meetingOf = meetings.resolve(ids);
        } catch (RuntimeException e) {
            LOG.warn("제안 준비 개최일을 읽지 못했다(현황 표는 그대로): cause={}", e.getClass().getSimpleName());
            meetingOf = Collections.<String, Map<String, PrepMeetingDates.Meeting>>emptyMap();
            prepKnown = false;
        }
        Set<String> stageDone;   // null = 읽기 실패 → 위원회·이사회 칸은 칠하지 않는다(끝난 단계를 지연으로 칠하지 않게)
        try {
            stageDone = stageSvc.doneMeetingStages();
        } catch (RuntimeException e) {
            LOG.warn("제안 준비 단계 완료를 읽지 못했다(현황 표는 그대로): cause={}", e.getClass().getSimpleName());
            stageDone = null;
        }
        Map<String, String> committeeHolds;   // 시나리오 ⑮ — 위원회 칸은 상세(단계 개정)가 정본
        try {
            committeeHolds = stageSvc.committeeHolds();
        } catch (RuntimeException e) {
            LOG.warn("위원회 개최 여부를 읽지 못했다(현황 표는 손 표시 그대로): cause={}", e.getClass().getSimpleName());
            committeeHolds = Collections.<String, String>emptyMap();
        }
        Map<String, String> committeeStates = new HashMap<String, String>();   // 시나리오 ⑮ — 위원회 칸 완료도 상세(stagesView)가 정본. "건|단계" → DONE|NA|OPEN
        Map<String, Map<String, Object>> boardStages = new HashMap<String, Map<String, Object>>();   // 12-12 — 이사회 단계 state·hold_cd(개최일 칸 진행·완료 표시용)
        try {
            for (BidPrep p : ordered) {
                Map<String, Object> sv = stageSvc.stagesView(p.getBidCaseId(), p.getStateCd(), p.getConfirmedAt(), false, false,
                        stageInput(checks.get(p.getBidCaseId())));   // 읽기만(ExecHomeService.snaps 와 같은 판정) — 끝남 판정 칸은 위에서 읽은 checks 를 넘겨 건마다 질의하지 않는다(184 ①)
                if (sv == null) { continue; }
                Map<String, Object> bs = boardStage(sv.get(PrepSteps.BOARD));
                if (bs != null) { boardStages.put(p.getBidCaseId(), bs); }
                for (String step : Arrays.asList(PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE)) {
                    Object o = sv.get(step);
                    Object s = o instanceof Map ? ((Map<?, ?>) o).get("state") : null;
                    if (s instanceof String) { committeeStates.put(p.getBidCaseId() + "|" + step, (String) s); }
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("위원회 단계 상태를 읽지 못했다(현황 표는 손 표시 그대로): cause={}", e.getClass().getSimpleName());
            committeeStates.clear();
            boardStages.clear();
        }
        int soon = Math.max(0, Math.min(30, dueSoonDays));
        Map<String, List<Map<String, Object>>> banksByInst = currentBanksByInst(LocalDate.parse(today));   // P3-8: 기관별 묶음 1회
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        Set<String> lostDone = lostFinish.finishedCaseIds();   // 12-13 질의 1회
        for (BidPrep p : ordered) {
            String bid = p.getBidCaseId();
            List<BidPrepTask> ts = tasks.containsKey(bid) ? tasks.get(bid) : Collections.<BidPrepTask>emptyList();
            Map<String, String> st = ts.isEmpty() ? Collections.<String, String>emptyMap() : prep.boardTaskStates(p, ts);
            EventSched ptEv = eventOf.get(bid + "|PT");
            Map<String, PrepBoardCheck> ck = ptFirst(bid, detailFirst(bid,
                    checks.containsKey(bid) ? checks.get(bid) : Collections.<String, PrepBoardCheck>emptyMap(), committeeHolds, committeeStates),
                    planDay(planOf, bid, "PT"), ptEv == null ? null : ptEv.getStartTime(), ptEv == null ? null : ptEv.getPlace());
            boolean ended = PrepService.CANCELLED.equals(p.getStateCd());
            boolean canView = prep.boardCanSee(me, p, reach, hp);   // reach null(조직 꺼짐)도 같은 꾸러미 — 건마다 끝남 판정 질의를 하지 않는다(184 ①)
            boolean preStartRow = PrepService.CONFIRMED.equals(p.getStateCd()) || PrepService.OPEN_PENDING.equals(p.getStateCd());
            boolean hideNames = !canView && (ended || preStartRow);   // P3-4 + security F1(11-29): 끝난 건과 시작 전(담당 미정) 줄 중 상세를 못 여는 줄은 사람 이름 3종(확정자·담당자·체크자)을 가린다 — 진행 중 줄의 담당자 이름은 표에 그대로 보인다. 사번은 원래 싣지 않는다.
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("bid_case_id", bid);
            m.put("institution_id", p.getInstitutionId());
            m.put("institution_name", p.getInstitutionName());
            m.put("bid_subject_cd", p.getBidSubjectCd());          // NEXT 125 1단계 — 줄 = 건, 입찰 대상 칸(064)
            m.put("bid_subject_name", BidSubjects.label(p));
            boolean main = BidSubjects.MAIN_BANK.equals(p.getBidSubjectCd() == null ? BidSubjects.MAIN_BANK : p.getBidSubjectCd());
            m.put("target_no", targetOf.get(bid));   // NEXT 125 S3b — 명시 연결된 목표 건 번호(null = 연결 없음)
            m.put("bid_title", BidSubjects.blankToNull(p.getBidTitle()));   // 공고명(BID_CASES.TITLE) — 없으면 null
            String due = dueOf(p, noticeDue);
            m.put("bid_expected_date", due);
            m.put("bid_expected_basis", due == null ? null : noticeDue.containsKey(p.getInstitutionId()) ? BASIS_NOTICE : BASIS_EXPIRY);
            m.put("state_cd", p.getStateCd());
            m.put("state_name", PrepService.boardStateName(p));
            m.put("ended", ended);
            m.put("confirmed_at", p.getConfirmedAt());
            m.put("confirmed_by_name", hideNames ? null : confirmers.get(bid));
            m.put("assignee_names", hideNames || !names.containsKey(bid) ? Collections.<String>emptyList() : names.get(bid));
            m.put("current_banks", main && banksByInst.containsKey(p.getInstitutionId())   // 현 금고 은행은 금고 건에만(qa P2-3)
                    ? banksByInst.get(p.getInstitutionId()) : Collections.<Map<String, Object>>emptyList());
            m.put("can_view", canView);
            m.put("is_mine", mine.contains(bid));
            String block = checkBlock(p.getStateCd(), mine.contains(bid));
            m.put("can_check", block == null);
            m.put("check_block", block);
            Map<String, Object> cells = new LinkedHashMap<String, Object>();
            for (PrepBoardColumns.Col c : PrepBoardColumns.SHOWN) {
                if (PrepBoardColumns.NOTICE.equals(c.kind)) {
                    cells.put(c.cd, noticeCell(main ? notice.get(p.getInstitutionId()) : null, noticeNames, ck.get(c.cd), hideNames));   // 수집 공고 근거는 금고 건에만(125 Q3 답 전 권장값)
                } else if (PrepSubmitLedger.COL.equals(c.cd)) {   // 12-07 — AUTO 칸 중 제출: 팀장 확인 결과(manualCell 과 같은 키)
                    cells.put(c.cd, submitCell(ck.get(c.cd), pendingSubmit.contains(bid), reopenPendingSubmit.contains(bid), hideNames));
                } else if (PrepBoardColumns.AUTO.equals(c.kind)) {
                    cells.put(c.cd, autoCell(c.cd, p, ts, st, designFinal.contains(bid)));
                } else {
                    Map<String, Object> mc = manualCell(ck.get(c.cd), hideNames);
                    if ("SUBMIT_DOCS".equals(c.cd)) { putDocCounts(mc, docCounts, bid); }   // 숫자 3개만 — 파일 이름·사람 정보 없음(영업부서 전원 열람)
                    cells.put(c.cd, mc);
                }
            }
            m.put("cells", cells);
            m.put("proposal_prep", hideNames ? null : proposalPrep(p, ck, pendingSubmit.contains(bid), reopenPendingSubmit.contains(bid),
                    main ? SubmitDue.official(p.getBidSubjectCd(), noticeDue.get(p.getInstitutionId()),
                            SubmitDue.recordFor(p.getStateCd(), NoticePeriod.endIfOpen(notice.get(p.getInstitutionId()))), null) : null,   // 12-16 기록 → 공고(수기는 proposalPrep 에서 맨 앞)
                    designFinal.contains(bid), docCounts, apprCnt, planOf, eventOf,
                    canView, prepKnown, today, soon, meetingOf.get(bid), stageDone));   // 끝난·시작 전 줄 중 상세를 못 여는 줄은 통째 null, 다른 팀 진행 줄은 PT 시각·장소만 null
            @SuppressWarnings("unchecked") Map<String, Object> ppOut = (Map<String, Object>) m.get("proposal_prep");
            if (ppOut != null) { ppOut.put("board_stage", boardStages.get(bid)); }   // 12-12 — {state, hold_cd}, 못 읽었으면 null
            Map<String, String> mk = stageInput(ck);   // 띠 판정 입력 — 현재 체크 값(칸 → 값)
            m.put("case_status", PrepStage5.status(p.getStateCd(), p.getOpenedAt(), mk));   // ACTIVE|DROPPED|CONTRACTED|STOPPED|UNCONFIRMED
            String rc = PrepStage5.resultCd(mk.get("RESULT"));
            m.put("result_cd", rc);                                                       // WON|LOST|UNDECIDED|null
            m.put("result_recheck", PrepStage5.R_UNDECIDED.equals(rc));                   // 옛 '완료' — 담당이 선정/탈락을 다시 고름
            m.put("lost_finished", lostDone.contains(bid));   // 12-13 — true 면 화면이 lost_finish_cols 칸을 '-'로(값은 그대로 실음)
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("columns", columns());
        out.put("groups", PrepBoardColumns.GROUPS);
        out.put("marks", marks());
        out.put("result_marks", resultMarks());
        out.put("lost_finish_cols", PrepLostFinishService.COLS);   // 12-13 — 탈락 마무리 뒤 '-'로 그릴 14칸
        out.put("today", today);
        out.put("due_soon_days", soon);   // 12-08 S2 — 임박 기준(서버 설정, 기본 3)
        out.put("scope", scope);
        out.put("scope_default", defaultScope(me));
        out.put("team_resolved", teamResolved);
        out.put("rows", rows);
        return out;
    }

    /** 목록 감사용 — 응답 rows 중 AUDIT_ROW_STATES 건의 {건 번호, 상태}. 실제 응답에 실린 행만 센다(사용자가 본 표 기준). */
    public static List<String[]> auditRows(Map<String, Object> out) {
        List<String[]> res = new ArrayList<String[]>();
        Object rows = out == null ? null : out.get("rows");
        if (!(rows instanceof List)) { return res; }
        for (Object o : (List<?>) rows) {
            if (!(o instanceof Map)) { continue; }
            Map<?, ?> r = (Map<?, ?>) o;
            Object bid = r.get("bid_case_id");
            Object st = r.get("state_cd");
            if (bid instanceof String && st instanceof String && AUDIT_ROW_STATES.contains(st)) {
                res.add(new String[]{(String) bid, (String) st});
            }
        }
        return res;
    }

    static Map<String, Object> autoCell(String cd, BidPrep p, List<BidPrepTask> ts, Map<String, String> st, boolean designFinal) {
        if ("INST_ANALYSIS".equals(cd)) {
            Map<String, Object> c = taskCell(ts, st, "T1");
            // 12-12 — 이 단계의 다른 과제(T2)만 끝났으면 일부 완료 = 진행(상세 group 판정과 같다). T1 완료·대상 아님은 그대로
            return NONE.equals(c.get("mark_cd")) && "DONE".equals(st.get("T2")) ? cell(IN_PROGRESS, null, "AUTO") : c;
        }
        if ("PROFIT".equals(cd)) { return taskCell(ts, st, "T3"); }
        if ("PROPOSAL".equals(cd)) {
            if (designFinal) { return cell(DONE, null, "AUTO"); }
            return cell(PrepService.writeOpen(p.getStateCd()) ? IN_PROGRESS : NONE, null, "AUTO");
        }
        return cell(NONE, null, "AUTO");
    }

    /** 과제 → 아이콘: DONE=V(완료 시각의 KST 날짜), NOT_APPLICABLE='-', 그 밖(개설 전·잠김·할 일·준비 중)=빈칸. △는 추정하지 않는다. */
    private static Map<String, Object> taskCell(List<BidPrepTask> ts, Map<String, String> st, String taskCd) {
        String s = st.get(taskCd);
        if ("DONE".equals(s)) {
            String at = null;
            for (BidPrepTask t : ts) {
                if (taskCd.equals(t.getTaskCd())) { at = kstDate(t.getDoneAt()); }
            }
            return cell(DONE, at, "AUTO");
        }
        return cell("NOT_APPLICABLE".equals(s) ? NA : NONE, null, "AUTO");
    }

    /** 공고 상태 기록(037) 값 그대로 — 읽기 전용(사용자 ②). 기록 없으면 코드 null. */
    private static Map<String, Object> noticeCell(Map<String, Object> n, Map<String, String> names, PrepBoardCheck ck, boolean hideName) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        String code = n == null ? null : (String) n.get("status_cd");
        // 담당 영업의 '확인'(사용자 11-25): 확인했으면 mark_cd DONE + 확인한 날·사람, 아니면 예전처럼 null. rev_no 는 다음 저장의 base_rev.
        boolean confirmed = ck != null && DONE.equals(ck.getMarkCd());
        m.put("mark_cd", confirmed ? DONE : null);
        m.put("rev_no", ck == null ? 0 : ck.getRevNo());
        m.put("confirmed_on", confirmed ? ck.getMarkDate() : null);
        m.put("by_name", confirmed && !hideName ? ck.getActorName() : null);
        m.put("marked_on", n == null ? null : kstDate((String) n.get("handled_at")));
        m.put("source", PrepBoardColumns.NOTICE);
        m.put("notice_status_cd", code);
        m.put("notice_status_name", code == null ? null : names.containsKey(code) ? names.get(code) : code);
        return m;
    }

    private static Map<String, Object> manualCell(PrepBoardCheck c) {
        return manualCell(c, false);
    }

    /** hideName: 상세를 못 여는 끝난 건·시작 전 줄(P3-4, F1) — 칸 값·날짜·개정 번호는 그대로, 체크한 사람 이름만 뺀다. */
    private static Map<String, Object> manualCell(PrepBoardCheck c, boolean hideName) {
        String mark = c == null ? NONE : c.getMarkCd();
        Map<String, Object> m = cell(mark, c == null || NONE.equals(mark) ? null : c.getMarkDate(), "MANUAL");
        m.put("rev_no", c == null ? 0 : c.getRevNo());
        m.put("by_name", c == null || hideName ? null : c.getActorName());   // 영업부서 전원 열람(⑥), 단 P3-4 가림
        m.put("emp_verified", c != null && c.getEmpVerified() == 1);   // false = 자기신고
        return m;
    }

    private static Map<String, Object> cell(String mark, String date, String source) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("mark_cd", mark);
        m.put("marked_on", date);
        m.put("source", source);
        return m;
    }

    /** 제안서 제출 칸(12-07) — 읽기 규칙 PrepSubmitService.status 하나. 날짜·이름은 그 값의 행일 때만(옛 진행은 시작 전·날짜 없음). */
    static Map<String, Object> submitCell(PrepBoardCheck c, boolean pending, boolean hideName) {
        return submitCell(c, pending, false, hideName);
    }

    /** reopenPending: 확정 취소 결재 대기(12-08) — mark_cd 는 DONE 그대로, 새 키 submit_status·reopen_pending·status_label 만 더한다. */
    static Map<String, Object> submitCell(PrepBoardCheck c, boolean pending, boolean reopenPending, boolean hideName) {
        String st = PrepSubmitService.status(c == null ? null : c.getMarkCd(), pending);
        boolean done = PrepSubmitService.S_SUBMITTED.equals(st);
        boolean prog = PrepSubmitService.S_PENDING.equals(st);
        boolean own = c != null && (done || (prog && IN_PROGRESS.equals(c.getMarkCd())));
        Map<String, Object> m = cell(done ? DONE : prog ? IN_PROGRESS : NONE, own ? c.getMarkDate() : null, PrepBoardColumns.AUTO);
        m.put("rev_no", c == null ? 0 : c.getRevNo());
        m.put("by_name", own && !hideName ? c.getActorName() : null);
        m.put("emp_verified", own && c.getEmpVerified() == 1);
        boolean reo = done && reopenPending;
        m.put("submit_status", PrepSubmitService.cellStatus(st, reo));   // NONE|PENDING|SUBMITTED|REOPEN_PENDING
        m.put("reopen_pending", reo);
        m.put("status_label", reo ? PrepSubmitService.REOPEN_PENDING_LABEL : null);
        return m;
    }

    /** 148 S2 — 칸 상태. 규칙은 지시서 3-1. today·due 는 YYYY-MM-DD, 파싱 실패 due 는 null 로 취급. */
    static String cellState(boolean done, boolean active, String due, String today, int soonDays) {
        if (done) { return "DONE"; }
        if (!active) { return "NONE"; }
        if (due == null) { return "PROGRESS"; }
        LocalDate d;
        LocalDate t;
        try {
            d = LocalDate.parse(due);
            t = LocalDate.parse(today);
        } catch (DateTimeParseException ex) {
            return "PROGRESS";
        }
        if (d.isBefore(t)) { return "OVERDUE"; }
        if (!d.isAfter(t.plusDays(soonDays))) { return "DUE_SOON"; }
        return "PROGRESS";
    }

    static Map<String, Object> proposalPrep(BidPrep p, Map<String, PrepBoardCheck> ck, boolean pending, boolean reopenPending,
                                            String dueNotice, boolean designFinal,
                                            Map<String, PrepDocCount> docCounts, Map<String, Integer> apprCnt,
                                            Map<String, PrepPlanDate> planOf, Map<String, EventSched> eventOf,
                                            boolean canView, boolean known, String today, int soonDays,
                                            Map<String, PrepMeetingDates.Meeting> mt, Set<String> stageDone) {
        String bid = p.getBidCaseId();
        // 결과가 난 건(탈락·협약 완료)은 진행 중이 아니다 — list() 의 case_status 와 같은 판정(PrepStage5.status)
        boolean running = PrepStage5.ST_ACTIVE.equals(PrepStage5.status(p.getStateCd(), p.getOpenedAt(), stageInput(ck)));
        boolean active = PrepService.writeOpen(p.getStateCd()) && running;
        // 12-08 — 날짜 칸(위원회·이사회·PT·협약식)은 작성 단계와 무관하게 판정한다. 끝난 건·모르는 상태는 칠하지 않는다.
        boolean alive = running && PrepStage5.OPEN_STATES.contains(p.getStateCd());
        PrepPlanDate dp = planOf.get(bid + "|PROPOSAL");
        String due = planDay(planOf, bid, "PROPOSAL");
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("known", known);
        out.put("due_internal", canView ? due : null);   // 상세를 못 여는 줄은 내부 마감·결재 건수·제출일을 비운다(상태·날짜 events 는 유지)
        out.put("due_internal_tbd", canView && due == null && dp != null && dp.getDateTbdYn() == 1);
        PrepBoardCheck sc = ck.get(PrepSubmitLedger.COL);
        String st = PrepSubmitService.status(sc == null ? null : sc.getMarkCd(), pending);
        boolean submitted = PrepSubmitService.S_SUBMITTED.equals(st);   // 확정 취소 대기도 포함 — 제출을 마친 건은 세 칸도 지남·임박 없이 DONE
        Map<String, Object> prop = new LinkedHashMap<String, Object>();
        prop.put("state", cellState(designFinal || submitted, active, due, today, soonDays));
        prop.put("done", designFinal);
        prop.put("started", active);
        out.put("proposal", prop);
        PrepDocCount dc = docCounts == null ? null : docCounts.get(bid);
        Integer total = docCounts == null ? null : Integer.valueOf(dc == null ? 0 : dc.getReqTotal());
        Integer ready = docCounts == null ? null : Integer.valueOf(dc == null ? 0 : dc.getReqReady());
        boolean docsDone = total != null && total.intValue() > 0 && ready.intValue() >= total.intValue();
        Map<String, Object> docs = new LinkedHashMap<String, Object>();
        docs.put("state", docCounts == null && !submitted ? (active ? "PROGRESS" : "NONE")
                : cellState(docsDone || submitted, active, due, today, soonDays));   // 숫자를 못 읽었으면 모름 = 칠하지 않음
        docs.put("done", docsDone);
        docs.put("ready", ready);
        docs.put("total", total);
        out.put("docs", docs);
        int cnt = apprCnt != null && apprCnt.containsKey(bid) ? apprCnt.get(bid).intValue() : 0;
        boolean apprDone = cnt > 0;
        Map<String, Object> appr = new LinkedHashMap<String, Object>();
        appr.put("state", apprCnt == null && !submitted ? (active ? "PROGRESS" : "NONE")
                : cellState(apprDone || submitted, active, due, today, soonDays));
        appr.put("done", apprDone);
        appr.put("count", apprCnt != null && canView ? Integer.valueOf(cnt) : null);
        out.put("appr", appr);
        PrepBoardCheck sd = submitted ? ck.get(PrepSubmitLedger.DATE_COL) : null;
        Map<String, Object> sub = new LinkedHashMap<String, Object>();
        String manualDue = planDay(planOf, bid, PrepSteps.FINAL_SUBMIT_DUE);
        String officialDue = manualDue != null ? manualDue : dueNotice;   // 12-16 QD — 기관 상세 직접 입력 → (dueNotice = 공고 상태 기록 → 공고 자료)
        sub.put("state", cellState(submitted, active, isoDay(officialDue), today, soonDays));   // 제출 칸만 기관 공식 제출 마감 기준(사용자 12-08), 없으면 임박·지남 없음. 세 칸은 내부 마감
        sub.put("status", PrepSubmitService.cellStatus(st, submitted && reopenPending));
        sub.put("reopen_pending", submitted && reopenPending);
        sub.put("approved_on", submitted ? sc.getMarkDate() : null);
        sub.put("submitted_on", sd == null || !canView ? null : sd.getMarkDate());
        sub.put("due_notice", officialDue);
        out.put("submit", sub);
        Map<String, Object> dueCells = new LinkedHashMap<String, Object>();
        Map<String, String> meetingDay = new HashMap<String, String>();
        for (String step : PrepSteps.MEETING_STEPS) {
            PrepMeetingDates.Meeting x = mt == null ? null : mt.get(step);
            // 상세를 못 여는 줄에는 이사회 자료에서 보완한 날짜를 싣지 않는다(지금까지 나가지 않던 값)
            String day = x == null || x.tbd || (x.fromMaterial && !canView) ? null : isoDay(x.date);
            boolean stDone = stageDone != null && stageDone.contains(bid + "|" + step);
            boolean allNa = true;
            List<String> cols = PrepSteps.BOARD.equals(step) ? PrepSteps.SUBS.get(PrepSteps.BOARD) : Collections.singletonList(step);
            for (String col : cols) {
                String mark = markOf(ck, col);
                boolean na = (x != null && x.nonTarget) || NA.equals(mark);
                allNa = allNa && na;
                dueCells.put(col, dueCell(na, DONE.equals(mark) || stDone, alive && stageDone != null,
                        day, x != null && x.tbd, today, soonDays));
            }
            meetingDay.put(step, allNa ? null : day);
        }
        for (String col : Arrays.asList("PT", "CEREMONY")) {
            String mark = markOf(ck, col);
            PrepPlanDate d = planOf.get(bid + "|" + col);
            dueCells.put(col, dueCell(NA.equals(mark), DONE.equals(mark), alive, planDay(planOf, bid, col),
                    d != null && d.getDateTbdYn() == 1, today, soonDays));
        }
        boolean ptOff = NA.equals(markOf(ck, "PT"));
        EventSched e = eventOf.get(bid + "|PT");
        Map<String, Object> pt = new LinkedHashMap<String, Object>();
        pt.put("date", ptOff ? null : planDay(planOf, bid, "PT"));
        pt.put("time", canView && !ptOff && e != null ? e.getStartTime() : null);
        pt.put("place", canView && !ptOff && e != null ? e.getPlace() : null);
        out.put("pt", pt);
        Map<String, Object> ev = new LinkedHashMap<String, Object>();
        ev.put("fin_committee", meetingDay.get(PrepSteps.FIN_COMMITTEE));
        ev.put("biz_committee", meetingDay.get(PrepSteps.BIZ_COMMITTEE));
        ev.put("board", meetingDay.get(PrepSteps.BOARD));
        ev.put("ceremony", NA.equals(markOf(ck, "CEREMONY")) ? null : planDay(planOf, bid, "CEREMONY"));
        out.put("events", ev);
        out.put("due_cells", dueCells);
        return out;
    }

    /**
     * 시나리오 ⑮ — 위원회 두 칸에 단계 개정(BID_PREP_STAGE HOLD_CD)이 있으면 상세가 정본(읽을 때만, 저장 값은 그대로).
     * NON_TARGET = 대상 아님, TARGET·UNKNOWN = 손 표시 '대상 아님'은 '시작 전'으로. 바꾼 칸은 개정 번호만 남기고 날짜·이름은 비운다(다른 값의 기록이므로).
     */
    static Map<String, PrepBoardCheck> detailFirst(String bid, Map<String, PrepBoardCheck> ck, Map<String, String> holds) {
        return detailFirst(bid, ck, holds, Collections.<String, String>emptyMap());
    }

    /** states = "건|단계" → 상세 state. DONE 이면 손 마크와 무관하게 표 칸을 완료로 읽는다(저장 값 불변, rev 보존). */
    static Map<String, PrepBoardCheck> detailFirst(String bid, Map<String, PrepBoardCheck> ck, Map<String, String> holds, Map<String, String> states) {
        Map<String, PrepBoardCheck> out = ck;
        for (String step : Arrays.asList(PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE)) {
            String key = bid + "|" + step;
            String hold = holds.get(key);
            String mark = markOf(ck, step);
            String shown;
            if (PrepSteps.DONE.equals(states.get(key))) {
                shown = DONE;   // 상세 '완료' — 손 마크가 비었거나 NA·진행이어도 표는 완료로 읽는다
            } else if (hold == null || hold.isEmpty()) {
                continue;
            } else if (PrepSteps.H_NON_TARGET.equals(hold)) {
                shown = NA;
            } else {
                String base = NA.equals(mark) ? NONE : mark;
                // 12-12 — 상세가 '개최 대상'이고 아직 끝나지 않았으면(OPEN) 손 표시가 비었거나 '대상 아님'이어도 표는 진행(상세 preptask.stageState 와 같다).
                // 손 표시 DONE·IN_PROGRESS 는 그대로(done_stale 포함 — 손 표시가 더 앞선 값).
                boolean started = PrepSteps.H_TARGET.equals(hold) && PrepSteps.OPEN.equals(states.get(key));
                shown = started && NONE.equals(base) ? IN_PROGRESS : base;
            }
            if (shown.equals(mark)) { continue; }
            PrepBoardCheck c = new PrepBoardCheck();
            c.setBidCaseId(bid);
            c.setColCd(step);
            c.setRevNo(ck.get(step) == null ? 0 : ck.get(step).getRevNo());   // 다음 저장의 base_rev
            c.setMarkCd(shown);
            if (out == ck) { out = new HashMap<String, PrepBoardCheck>(ck); }
            out.put(step, c);
        }
        return out;
    }

    /**
     * 12-12 — PT 칸은 상세(PrepSteps.detailProgress 의 ptOk)와 같은 기준. 발표 날짜·시각·장소 중 하나라도 있으면 진행, 셋 다 있으면 완료.
     * 손 표시가 더 앞선 값(DONE)이거나 '대상 아님'(NA)이면 그대로, 진행 손 표시는 셋이 다 찼을 때만 완료로 올린다. 읽을 때만 — 저장 값·개정 번호는 그대로.
     */
    static Map<String, PrepBoardCheck> ptFirst(String bid, Map<String, PrepBoardCheck> ck, String date, String time, String place) {
        String mark = markOf(ck, "PT");
        if (DONE.equals(mark) || NA.equals(mark)) { return ck; }
        boolean d = date != null && !date.trim().isEmpty(), t = time != null && !time.trim().isEmpty(), pl = place != null && !place.trim().isEmpty();
        if (!d && !t && !pl) { return ck; }
        String shown = d && t && pl ? DONE : IN_PROGRESS;
        if (shown.equals(mark)) { return ck; }
        PrepBoardCheck c = new PrepBoardCheck();
        c.setBidCaseId(bid);
        c.setColCd("PT");
        c.setRevNo(ck.get("PT") == null ? 0 : ck.get("PT").getRevNo());   // 다음 저장의 base_rev
        c.setMarkCd(shown);
        Map<String, PrepBoardCheck> out = new HashMap<String, PrepBoardCheck>(ck);
        out.put("PT", c);
        return out;
    }

    /** 12-12 — stagesView 의 이사회 항목에서 state(OPEN|DONE|NA)·hold_cd(TARGET|NON_TARGET|UNKNOWN)만 뽑는다. 없으면 null. */
    static Map<String, Object> boardStage(Object stage) {
        if (!(stage instanceof Map)) { return null; }
        Object s = ((Map<?, ?>) stage).get("state");
        Object h = ((Map<?, ?>) stage).get("hold_cd");
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("state", s instanceof String ? s : null);
        out.put("hold_cd", h instanceof String ? h : null);
        return out;
    }

    private static String markOf(Map<String, PrepBoardCheck> ck, String col) {
        PrepBoardCheck c = ck.get(col);
        return c == null ? NONE : c.getMarkCd();
    }

    /** 날짜 칸 하나 — 대상 아님이면 날짜를 숨기고 NA. 날짜가 없으면 NONE(완료는 DONE). */
    private static Map<String, Object> dueCell(boolean na, boolean done, boolean judge, String date, boolean tbd, String today, int soonDays) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("date", na ? null : date);
        m.put("tbd", !na && date == null && tbd);
        m.put("state", na ? NA : cellState(done, judge && date != null, date, today, soonDays));
        return m;
    }

    private static String planDay(Map<String, PrepPlanDate> planOf, String bid, String step) {
        PrepPlanDate d = planOf.get(bid + "|" + step);
        return isoDay(d == null ? null : d.getPlanDate());
    }

    private static String isoDay(String s) {
        if (s == null || s.length() < 10) { return null; }
        try {
            return LocalDate.parse(s.substring(0, 10)).toString();
        } catch (DateTimeParseException ex) {
            return null;   // 형식 밖 — 원문을 내보내지 않는다
        }
    }

    private static Map<String, PrepPlanDate> planIndex(List<PrepPlanDate> rows) {
        Map<String, PrepPlanDate> m = new HashMap<String, PrepPlanDate>();
        for (PrepPlanDate d : rows) { m.put(d.getBidCaseId() + "|" + d.getStepCd(), d); }
        return m;
    }

    private static Map<String, Integer> countIndex(List<PrepCaseAgg> rows) {
        Map<String, Integer> m = new HashMap<String, Integer>();
        for (PrepCaseAgg a : rows) { m.put(a.getBidCaseId(), Integer.valueOf(a.getCnt())); }
        return m;
    }

    /** 기관 → 지금 유효한(만료 안 된) 약정 줄. 질의 1회(qa P3-8 — 예전엔 행마다 selectLatestValid). 같은 기관 안 순서는 줄 번호순. */
    private Map<String, List<Map<String, Object>>> currentBanksByInst(LocalDate today) {
        Map<String, List<Map<String, Object>>> out = new HashMap<String, List<Map<String, Object>>>();
        for (PrepBoardBank c : mapper.selectLatestValidBanks()) {
            if (expired(c.getTermTo(), today)) { continue; }
            Map<String, Object> b = new LinkedHashMap<String, Object>();
            b.put("rank_cd", c.getRankCd());
            b.put("bank_name", c.getBankName());
            b.put("term_to", c.getTermTo());
            List<Map<String, Object>> l = out.get(c.getInstitutionId());
            if (l == null) { l = new ArrayList<Map<String, Object>>(); out.put(c.getInstitutionId(), l); }
            l.add(b);
        }
        return out;
    }

    // ── 손 체크 저장 ──────────────────────────────────────────────────
    /**
     * ⓪ 영업부서 밖 역할 403(canList, DB 접근 없음 — QA P3-5) → ① 건 행 잠금(형식이 맞을 때만; 결과·협약식·협약서 칸은 건 → 기관 순, 체크 가능 상태일 때만 기관 잠금, C1) → ② 건 없음·비담당 403(같은 응답) → ③ 열 형식·존재 404 → ④ 자동·공고 열 409 NOT_MANUAL →
     * ⑤ 입력 400 → ⑥ 상태 409 STATE_CHANGED → ⑦ 개정 번호 409 STALE_CHECK → ⑧ 같은 값이면 저장 없이 DASH_CHECK_SAME →
     * ⑨ INSERT(PK 중복도 409 STALE_CHECK) + 성공 감사(같은 트랜잭션).
     * 잠금을 먼저 두는 이유: 담당 해제와 줄을 세우고(security 3), MySQL REPEATABLE READ 의 읽기 시점을 잠금 뒤로 미뤄 ⑦이 실제로 걸리게 한다(security 4).
     * 이 트랜잭션의 첫 문장은 반드시 FOR UPDATE 여야 한다 — 앞에 일반 SELECT 를 넣지 말 것.
     */
    @Transactional
    public Map<String, Object> save(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String colRaw,
                                    PrepBoardIn.Check in) {
        if (!canList(me)) {   // 담당 배정이 남은 채 역할이 영업 밖으로 바뀐 사용자(QA P3-5) — DB 접근 전에 거른다(잠금 규칙과 무관). 컨트롤러가 DENIED 감사를 남긴다.
            throw new ApiException(403, "이 입찰 건의 담당자만 체크할 수 있습니다.");
        }
        boolean wellFormed = bidCaseId != null && bidCaseId.matches("[A-Za-z0-9._-]{1,64}");
        PrepBoardColumns.Col col0 = PrepBoardColumns.byCode(colRaw);   // 문자열 판정만(DB 접근 없음)
        boolean stageCol = col0 != null && STAGE_LOCK_COLS.contains(col0.cd);
        String inst = null;
        String state;
        if (wellFormed && stageCol) {
            // NEXT 125 S3b C1(사용자 11-29 ⓐ): 결과·협약 칸은 끝남 표시를 바꿀 수 있어 건 → 기관 순서로 잠근다(start 와 같은 순서). 다른 일반 SELECT 보다 먼저.
            BidPrep lk = preps.lockPrep(bidCaseId);
            state = lk == null ? null : lk.getStateCd();
            if (lk != null) {
                inst = lk.getInstitutionId();
                // 체크할 수 있는 상태일 때만 기관을 잠근다(qa P2-1) — 취소 건은 되살리기 확정과 엇갈리지 않게 기존 403·409 로 흘려보낸다
                if (CHECK_STATES.contains(state) && preps.lockInstitution(inst) == null) {
                    state = null;
                }
            }
        } else {
            state = wellFormed ? preps.selectStateForUpdate(bidCaseId) : null;
        }
        if (state == null || !assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 체크할 수 있습니다.");
        }
        PrepBoardColumns.Col col = PrepBoardColumns.byCode(colRaw);
        if (col == null) {
            throw ApiException.notFound("board column not found");
        }
        if ("RESULT".equals(col.cd) && submits.hasReopenPendingLocked(bidCaseId)) {   // 12-08 — 확정 취소 대기 중에는 결과(입찰 끝남 표시) 저장 금지. 건 행 잠금 뒤 잠금 읽기(PrepService.abort 와 같은 방식)
            throw coded(409, "REOPEN_PENDING", "확정 취소 결재가 진행 중입니다. 요청을 취소하거나 결재가 끝난 뒤 결과를 적으세요.");
        }
        BidPrep stageRow = null;   // 12-13 — 탈락 마무리의 팀장 판정에 쓴다(RESULT ∈ STAGE_COLS 이라 항상 채워진다)
        if (STAGE_COLS.contains(col.cd)) {   // 140 C2b D6 — Q-2026-12-01-13: 제출·결과·협약식·협약서 기록은 목표 건으로만(관심 건은 [목표 기관 설정] 안내)
            BidPrep o = preps.selectPrep(bidCaseId);   // 건 잠금 뒤의 읽기 — 첫 문장 규칙 유지(위 ① 잠금이 먼저)
            if (!WatchGate.isGoal(o)) {
                throw prep.watchNeedsGoal(me, o);
            }
            stageRow = o;
        }
        boolean confirmOnly = PrepBoardColumns.confirmable(col);   // 공고 칸: '확인'(DONE)·취소(NONE)만(사용자 11-25 — 확인 이력)
        if (!col.editable() && !confirmOnly) {
            throw coded(409, "NOT_MANUAL", "시스템 기록으로 채워지는 칸이라 직접 체크할 수 없습니다.");
        }
        if (PrepLeadLock.LOCKED_COLS.contains(col.cd)) {   // 12-11 ⑬ⓑ — PT·결과·협약은 열림
            leadLock.require(bidCaseId);
        }
        String mark = in == null || in.getMarkCd() == null ? "" : in.getMarkCd().trim();
        if (confirmOnly && !DONE.equals(mark) && !NONE.equals(mark)) {
            throw coded(400, "BAD_MARK", "공고 확인 칸은 확인(완료)과 확인 취소만 적을 수 있습니다.");
        }
        boolean resultCol = "RESULT".equals(col.cd);
        if (!(resultCol ? RESULT_MARKS : MARKS).contains(mark)) {   // 결과발표 칸만 선정·탈락(067), 나머지 칸은 선정·탈락 불가
            throw coded(400, "BAD_MARK", resultCol ? "결과발표 칸은 선정·탈락·대상 아님·시작 전 중 하나여야 합니다."
                    : "표시는 완료·진행·대상 아님·시작 전 중 하나여야 합니다.");
        }
        boolean finishLost = in.getFinishLost() != null && in.getFinishLost().booleanValue();
        if (finishLost && !(resultCol && LOST.equals(mark))) {   // 12-13 — 마무리는 결과발표 '탈락'과 함께만
            throw coded(400, "BAD_VALUE", "마무리는 결과발표를 탈락으로 적을 때만 할 수 있습니다.");
        }
        Integer base = in.getBaseRev();
        if (base == null || base.intValue() < 0) {
            throw coded(400, "BAD_VALUE", "base_rev가 필요합니다.");
        }
        if (!CHECK_STATES.contains(state)) {   // 승인 전·취소·중단·모르는 상태는 막는다(NEXT 102 팀 결정 A)
            throw coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        PrepBoardCheck cur = mapper.selectCurrentOne(bidCaseId, col.cd);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base.intValue()) {
            throw stale();
        }
        String curMark = cur == null ? NONE : cur.getMarkCd();
        boolean same = curMark.equals(mark);
        PrepBoardCheck saved = cur;
        if (!same && (NA.equals(mark) || NONE.equals(mark))
                && (PrepSteps.FIN_COMMITTEE.equals(col.cd) || PrepSteps.BIZ_COMMITTEE.equals(col.cd))
                && stageSvc.hasLiveSheets(bidCaseId, col.cd)) {
            // security 12-05 — 단계 개정이 없으면 개최 여부를 이 칸으로 추정한다(PrepSteps.hold). 승인안이 있는데 칸을 대상 아님·미표시로 바꾸면
            // 단계 hold 끝점의 SHEETS_EXIST·HAS_RECORDS 검사를 거치지 않고 대상 아님·아직 모름이 되므로 여기서도 막는다(건 잠금 뒤).
            throw coded(409, "SHEETS_EXIST", "승인안이 있어 대상 아님·시작 전으로 바꿀 수 없습니다. 승인안을 삭제한 뒤 바꾸세요.");
        }
        if (!same && PrepLostFinishService.COLS.contains(col.cd) && lostFinish.isFinished(bidCaseId)) {   // 12-13 — '-'로 보이는 칸에 쓰지 않는다
            throw coded(409, "LOST_FINISHED", "탈락으로 마무리한 건이라 결과발표 뒤 단계는 적지 않습니다. 결과발표를 바꾸면 다시 적을 수 있습니다.");
        }
        if (!same && stageCol) {
            requireReopenAllowed(inst, bidCaseId, col.cd, mark);
        }
        if (!same) {
            PrepBoardCheck c = new PrepBoardCheck();
            c.setBidCaseId(bidCaseId); c.setColCd(col.cd); c.setRevNo(curRev + 1);
            c.setMarkCd(mark); c.setPrevMarkCd(cur == null ? null : curMark); c.setMarkDate(Times.todayKst());
            c.setActorEmpNo(me.getEmpNo()); c.setActorName(actorName(me));
            c.setEmpVerified(BoardMaterialService.verified(actor));
            c.setScreenId(ui.getScreen()); c.setButtonId(ui.getButton()); c.setUiValid(ui.isValid() ? 1 : 0);
            c.setSavedAt(Times.nowIso());
            try {
                mapper.insertCheck(c);
            } catch (DuplicateKeyException e) {   // 잠금을 지나친 동시 저장의 마지막 방어선
                throw stale();
            }
            saved = c;
        }
        String auditCol = PrepBoardColumns.AUDIT_PREFIX + col.cd;
        audit.record(bidCaseId, same ? ACT_SAME : ACT_CHECK, "OK", state, auditCol, actor, ui);
        PrepLostFinishService.Result fin = null;
        if (resultCol) {
            // 12-13 — 탈락에서 다른 값으로 바뀌면 그 개정의 마무리는 무효(계산). 줄은 남기고 무효가 된 순간만 감사에 남긴다.
            if (!same && cur != null && LOST.equals(curMark) && lostFinish.existsForRev(bidCaseId, curRev)) {
                audit.record(bidCaseId, PrepLostFinishService.ACT_VOID, "OK", state, auditCol, actor, ui);
            }
            if (finishLost) {   // 같은 트랜잭션 — 쪽지·감사가 실패하면 탈락 저장째 되돌아간다
                fin = lostFinish.finish(me, actor, ui, stageRow, saved.getRevNo());
                audit.record(bidCaseId, fin.isSame() ? PrepLostFinishService.ACT_SAME : PrepLostFinishService.ACT_FINISH,
                        "OK", state, auditCol, actor, ui);
            }
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bidCaseId);
        out.put("col_cd", col.cd);
        out.put("saved", !same);
        out.put("cell", manualCell(saved));
        if (resultCol) {   // 결과발표 칸에만 — 다른 칸 응답은 그대로
            out.put("lost_finished", lostFinish.isFinished(bidCaseId));
            out.put("notified_count", fin == null || fin.isSame() ? null : Integer.valueOf(fin.getNotified()));
            out.put("notify_unresolved", fin != null && fin.isUnresolved());
        }
        return out;
    }

    /**
     * C1 — 저장 결과가 '끝남'(탈락·협약 완료)에서 '끝나지 않음'(탈락→선정 포함)으로 바뀌는데, 같은 기관에 '같은 목표'의 다른 진행 중 건이 있으면 409 REOPEN_BLOCKED.
     * 같은 목표 = 둘 다 연결이면 목표 번호가 같음, 한쪽이라도 연결 없으면 대상|순위|기타 이름이 같음(1금고/2금고는 다른 목표). 예외는 다른 진행 중 건이 다른 목표에 속할 때뿐.
     * 기관 잠금 안에서 부른다. 오류에 기관·번호를 싣지 않는다.
     */
    private void requireReopenAllowed(String inst, String bid, String colCd, String newMark) {
        Map<String, String> before = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bid)) { before.put(k.getColCd(), k.getMarkCd()); }
        if (!PrepStage5.isFinal(before)) {
            return;
        }
        Map<String, String> after = new HashMap<String, String>(before);
        after.put(colCd, newMark);
        if (PrepStage5.isFinal(after)) {
            return;
        }
        BidTarget mine = links.goalOfCase(inst, bid);   // 연결이 이어져 있어도 통과시키지 않는다(qa P1-1) — 같은 목표의 다른 진행 중 건이 문제
        String myKey = goalKey(mine, bid);
        for (String other : preps.selectActiveCaseIdsByInstitution(inst)) {
            if (other.equals(bid)) { continue; }
            Map<String, String> om = new HashMap<String, String>();
            for (PrepBoardCheck k : preps.selectStageMarksOf(other)) { om.put(k.getColCd(), k.getMarkCd()); }
            if (PrepStage5.isFinal(om)) { continue; }
            BidTarget theirs = links.goalOfCase(inst, other);
            boolean same = mine != null && theirs != null
                    ? mine.getTargetNo() == theirs.getTargetNo()   // 둘 다 연결됨 — 목표 번호가 같을 때만
                    : myKey.equals(goalKey(theirs, other));        // 한쪽이라도 연결 없음 — 대상|순위|기타 이름으로 비교(rowKey 와 같은 규칙)
            if (same) {
                throw coded(409, "REOPEN_BLOCKED", "같은 목표 건에 새 제안 건이 진행 중이라 결과를 되돌릴 수 없습니다.");
            }
        }
    }

    /**
     * 같은 목표 판정 열쇠 — 이어진 목표 건이 있으면 그 목표의 대상|순위|기타 이름(목표 순위가 미정이면 건의 순위), 없으면 건의 대상|순위|기타 이름.
     * 순위가 빈 옛 건은 빈 값끼리 같다. 기타(ETC)는 이름까지 본다.
     */
    private String goalKey(BidTarget goal, String bid) {
        BidPrep s = preps.selectBidSubject(bid);
        String subj = goal != null && goal.getBidSubjectCd() != null ? goal.getBidSubjectCd()
                : s == null || s.getBidSubjectCd() == null ? BidSubjects.MAIN_BANK : s.getBidSubjectCd();
        String rank = goal != null && goal.getAimRankCd() != null ? goal.getAimRankCd() : s == null ? null : s.getBidRankCd();
        String etc = goal != null && goal.getBidSubjectCd() != null ? goal.getBidSubjectEtc() : s == null ? null : s.getBidSubjectEtc();
        return subj + "|" + (rank == null ? "" : rank) + "|" + (BidSubjects.ETC.equals(subj) ? BidTargetKeys.etcKey(etc) : "");
    }

    /** Oracle 은 '' 를 NULL 로 본다(ACTOR_NAME NOT NULL → ORA-01400) — 이름이 비면 사번으로(security 5). 50자로 자른다. */
    static String actorName(SysUser me) {
        String n = me.getName() == null ? "" : me.getName().trim();
        if (n.isEmpty()) { n = me.getEmpNo(); }
        return n.length() > 50 ? n.substring(0, 50) : n;
    }

    /** UTC ISO(Times.nowIso) → 한국 날짜. 읽을 수 없으면 null(원문을 잘라 내보내지 않는다). */
    static String kstDate(String iso) {
        if (iso == null || iso.trim().isEmpty()) { return null; }
        try {
            return OffsetDateTime.parse(iso.trim()).atZoneSameInstant(KST).toLocalDate().toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private Map<String, String> codeNames(String group) {
        Map<String, String> m = new HashMap<String, String>();
        for (BankContractCode c : mapper.selectCodes(group)) { m.put(c.getCode(), c.getCodeName()); }
        return m;
    }

    private List<Map<String, Object>> marks() {   // 허용 값은 코드(MARKS)가 정본, 이름은 054 코드표(없으면 기본 이름)
        Map<String, String> names = codeNames(MARK_GROUP);
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (String k : MARKS) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("mark_cd", k);
            m.put("symbol", SYMBOLS.get(k));
            m.put("name", names.containsKey(k) ? names.get(k) : DEFAULT_NAMES.get(k));
            out.add(m);
        }
        return out;
    }

    /** 결과발표 칸 메뉴(067) — 선정·탈락·대상 아님·시작 전. 기존 marks 4개는 그대로 둔다(옛 화면·시험). 선정·탈락은 아이콘 기호가 없다(symbol null — 화면이 글자로). */
    private List<Map<String, Object>> resultMarks() {
        Map<String, String> names = codeNames(MARK_GROUP);
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (String k : RESULT_MARKS) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("mark_cd", k);
            m.put("symbol", SYMBOLS.get(k));
            m.put("name", names.containsKey(k) ? names.get(k) : DEFAULT_NAMES.get(k));
            out.add(m);
        }
        return out;
    }

    private static List<Map<String, Object>> columns() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (PrepBoardColumns.Col c : PrepBoardColumns.SHOWN) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("col_cd", c.cd); m.put("label", c.label); m.put("group", c.group);
            m.put("kind", c.kind); m.put("editable", c.editable());
            m.put("marks", "RESULT".equals(c.cd) ? RESULT_MARKS : MARKS);   // 칸이 받는 값(결과발표만 선정·탈락)
            out.add(m);
        }
        return out;
    }

    private static <T> List<T> bucket(Map<String, List<T>> m, String k) {
        List<T> l = m.get(k);
        if (l == null) { l = new ArrayList<T>(); m.put(k, l); }
        return l;
    }

    private static Set<String> bucketSet(Map<String, Set<String>> m, String k) {
        Set<String> s = m.get(k);
        if (s == null) { s = new HashSet<String>(); m.put(k, s); }
        return s;
    }

    private static ApiException stale() {
        return coded(409, "STALE_CHECK", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요.");
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
