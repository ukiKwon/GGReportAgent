package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.CaseHistoryRef;
import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.CaseHistoryMapper;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * NEXT 184 — 이력 화면(제안 준비이력·제안서 작업이력) 서버. 끝난 목표 건만(협약 완료·탈락·중단·협약 무산 = PrepStage5 CONTRACTED·DROPPED·STOPPED·UNSIGNED),
 * 읽기 전용(쓰기 끝점 없음). 개설 전 확정 취소(UNCONFIRM)·진행 중·관심 건은 싣지 않는다(관심 건 이력은 DB 097 뒤, NEXT 159 1a).
 * 개설 전이라도 사유를 적고 [제안 준비 중단](CANCEL)으로 닫은 건은 '중단'으로 싣는다(기획 12-14) — 마지막 종료 사건 종류로 가른다.
 * 보는 사람: 영업팀 = 같은 팀, 영업팀장 = 같은 팀(조직 켜짐일 때 scope=dept 면 자기 부서), 영업부장·본부장·대표 = 조직 범위,
 * 전산·디자이너 = [제안서 작업] 탭만·같은 팀 누구든 배정받았던 건(BID_IT_ASSIGNMENT 행, 종류 = 지금 역할, 조직 켜짐 = 같은 소속 단위·IT 부장은 하위 팀 포함, 꺼짐 = 본인만), 그 밖 403.
 * 조직 꺼짐에서는 영업팀장도 team 만(dept 요청 403 SCOPE_DENIED) — 꺼짐은 부서 제한이 없어 전사 건이 열리기 때문(security S1).
 * 열 거르기(연도·기관명·입찰 대상·결과·팀)는 화면이 응답 안에서 한다 — 서버는 열람 범위만(ROW_MAX 상한, 넘으면 truncated).
 * 감사(컨트롤러): 목록 HIST_LIST + 실린 건마다 HIST_LIST_ROW, 상세 HIST_WORK_VIEW, 내려받기 HIST_WORK_DOWNLOAD.
 * 팀 판정은 BidAssignmentService.caseInSet 과 같은 기준(끝난 취소 건 = 배정 이력, 활성 상태 = 활성 담당) — 한쪽을 바꾸면 같이.
 * ⚠️ 사번은 X-Emp-No 자기신고 — 역할·팀 판정은 업무 규칙(실수 방지)이지 사칭 방지가 아니다. 팀은 지금 조직으로 계산한다(확정 때 고정은 DB 097 뒤).
 */
@Service
public class CaseHistoryService {

    private static final Logger LOG = LoggerFactory.getLogger(CaseHistoryService.class);
    public static final String TAB_PREP = "prep", TAB_WORK = "work";
    public static final String SCOPE_TEAM = "team", SCOPE_DEPT = "dept", SCOPE_ASSIGNED = "assigned";
    public static final String ACT_LIST = "HIST_LIST", ACT_LIST_ROW = "HIST_LIST_ROW",
            ACT_WORK_VIEW = "HIST_WORK_VIEW", ACT_WORK_DOWNLOAD = "HIST_WORK_DOWNLOAD", ACT_WORK_DETAIL = "HIST_WORK_DETAIL";
    static final String V_MEMBER = "MEMBER", V_LEAD = "LEAD", V_HEAD = "HEAD", V_EXT = "EXT";
    static final String EV_CANCEL = "CANCEL";
    static final int ROW_MAX = 2000;
    private static final String BID_PATTERN = "[A-Za-z0-9._-]{1,64}";
    private static final List<String> TABS = Arrays.asList(TAB_PREP, TAB_WORK);
    private static final List<String> SCOPES = Arrays.asList(SCOPE_TEAM, SCOPE_DEPT, SCOPE_ASSIGNED);
    static final Map<String, String> RESULT_NAMES;
    static {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put(PrepStage5.ST_CONTRACTED, "협약 완료");
        m.put(PrepStage5.ST_DROPPED, "탈락");
        m.put(PrepStage5.ST_STOPPED, "중단");
        m.put(PrepStage5.ST_UNSIGNED, "협약 무산");
        RESULT_NAMES = Collections.unmodifiableMap(m);
    }

    private final PrepMapper preps;
    private final CaseHistoryMapper mapper;
    private final ItAssignMapper heads;
    private final BidAssignmentService assignments;
    private final OrgScope org;
    private final PrepService prep;
    private final ProposalCheckService files;
    private final PrepAudit audit;
    private final TaskBoardService board;
    private final DocCheckService docCheck;

    public CaseHistoryService(PrepMapper preps, CaseHistoryMapper mapper, ItAssignMapper heads, BidAssignmentService assignments,
                              OrgScope org, PrepService prep, ProposalCheckService files, PrepAudit audit,
                              TaskBoardService board, DocCheckService docCheck) {
        this.preps = preps; this.mapper = mapper; this.heads = heads; this.assignments = assignments;
        this.org = org; this.prep = prep; this.files = files; this.audit = audit;
        this.board = board; this.docCheck = docCheck;
    }

    static List<String> workTeams() {
        return Arrays.asList(ProposalTeamTaskSync.SALES_TEAM, ProposalTeamTaskSync.IT_TEAM, Teams.DESIGNER_TEAM);
    }

    /** 끝난 종류(CONTRACTED·DROPPED·STOPPED·UNSIGNED) 또는 null — 마지막 종료 사건을 모를 때(개설 전 종료는 제외). 순수. */
    public static String endedStatus(String state, String openedAt, Map<String, String> marks) {
        return endedStatus(state, openedAt, marks, null);
    }

    /**
     * lastCancelEvent = 마지막 'CANCELLED 로 간' 이력의 EVENT_CD(없으면 null). 개설 전 종료(PrepStage5 UNCONFIRMED)는
     * CANCEL(제안 준비 중단)이면 STOPPED, 그 밖(UNCONFIRM 확정 취소)은 null. BidAssignmentService.historyReadable 도 이것을 쓴다(한 자리). 순수.
     */
    public static String endedStatus(String state, String openedAt, Map<String, String> marks, String lastCancelEvent) {
        String s = PrepStage5.status(state, openedAt, marks == null ? Collections.<String, String>emptyMap() : marks);
        if (PrepStage5.ST_UNCONFIRMED.equals(s)) {
            return EV_CANCEL.equals(lastCancelEvent) ? PrepStage5.ST_STOPPED : null;
        }
        return RESULT_NAMES.containsKey(s) ? s : null;
    }

    static String viewerOf(SysUser me) {
        String r = me == null || me.getRole() == null ? "" : me.getRole().trim();
        if (BidAssignmentService.MEMBER_ROLE.equals(r)) { return V_MEMBER; }
        if (BidAssignmentService.LEAD_ROLE.equals(r)) { return V_LEAD; }
        if (BidAssignmentService.HEAD_ROLE.equals(r) || OrgScope.isCeo(me) || OrgScope.isExecHead(me)) { return V_HEAD; }
        if (ProposalAccess.isProposalRole(me)) { return V_EXT; }
        return null;   // 재무·관리자·그 밖 — 403
    }

    /** 순서: 400(값) → 403(전산·디자이너의 prep). 입력값을 메시지에 되풀이하지 않는다. */
    static String resolveTab(String v, String raw) {
        if (raw == null) { return V_EXT.equals(v) ? TAB_WORK : TAB_PREP; }
        if (!TABS.contains(raw)) { throw coded(400, "BAD_TAB", "이력 종류는 제안 준비이력·제안서 작업이력 중 하나여야 합니다."); }
        if (V_EXT.equals(v) && TAB_PREP.equals(raw)) { throw new ApiException(403, "이 기능을 쓸 권한이 없습니다."); }
        return raw;
    }

    /** orgOn = 조직 켜짐(영업팀장이 부서 전체를 볼 수 있는 조건). 꺼짐·깨짐이면 영업팀장도 team 만. */
    static String resolveScope(String v, String raw, boolean orgOn) {
        if (V_EXT.equals(v)) {
            if (raw != null) { throw coded(400, "BAD_SCOPE", "이 화면에서는 조회 범위를 고르지 않습니다."); }
            return SCOPE_ASSIGNED;
        }
        if (raw != null && !SCOPE_TEAM.equals(raw) && !SCOPE_DEPT.equals(raw)) {
            throw coded(400, "BAD_SCOPE", "조회 범위는 내 팀·부서 전체 중 하나여야 합니다.");
        }
        if (V_HEAD.equals(v)) { return SCOPE_DEPT; }                        // 부서장·본부장·대표 = 부서(team 도 dept, 대시보드 D52)
        if (V_LEAD.equals(v) && orgOn) { return raw == null ? SCOPE_TEAM : raw; }   // 팀장 처음 = 내 팀(규칙 17행)
        if (SCOPE_DEPT.equals(raw)) { throw coded(403, "SCOPE_DENIED", "부서 전체는 영업팀장·부서장만 볼 수 있습니다."); }
        return SCOPE_TEAM;
    }

    static List<String> scopeOptions(String v, boolean orgOn) {
        if (V_EXT.equals(v)) { return Collections.singletonList(SCOPE_ASSIGNED); }
        if (V_HEAD.equals(v)) { return Collections.singletonList(SCOPE_DEPT); }
        return V_LEAD.equals(v) && orgOn ? Arrays.asList(SCOPE_TEAM, SCOPE_DEPT) : Collections.singletonList(SCOPE_TEAM);
    }

    /** 감사 TASK_CD — 둘 다 허용 값일 때만(입력 원문을 싣지 않는다). 예: PREP_TEAM, WORK_ASSIGNED. */
    public static String auditTag(String tab, String scope) {
        return tab != null && scope != null && TABS.contains(tab) && SCOPES.contains(scope)
                ? (tab + "_" + scope).toUpperCase(Locale.ROOT) : null;
    }

    /** 목록 감사용 — 실린 행 전부의 {건 번호, 상태}(사용자가 본 표 기준, 규칙 37행). */
    public static List<String[]> auditRows(Map<String, Object> out) {
        List<String[]> res = new ArrayList<String[]>();
        Object rows = out == null ? null : out.get("rows");
        if (!(rows instanceof List)) { return res; }
        for (Object o : (List<?>) rows) {
            if (!(o instanceof Map)) { continue; }
            Object bid = ((Map<?, ?>) o).get("bid_case_id"), st = ((Map<?, ?>) o).get("state_cd");
            if (bid instanceof String && st instanceof String) { res.add(new String[]{(String) bid, (String) st}); }
        }
        return res;
    }

    // ── 목록 ──────────────────────────────────────────────────────────
    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me, String tabRaw, String scopeRaw) {
        String v = viewerOf(me);
        if (v == null) { throw new ApiException(403, "이 기능을 쓸 권한이 없습니다."); }
        OrgScope.Reach reach = assignments.reach(me);
        boolean orgOn = reach != null && reach.deptCds != null;
        String tab = resolveTab(v, tabRaw);
        String scope = resolveScope(v, scopeRaw, orgOn);
        boolean sales = !V_EXT.equals(v);
        Map<String, String> caseDepts = orgOn ? assignments.caseDepts() : null;
        Set<String> team = null;
        boolean teamResolved = true;
        if (SCOPE_TEAM.equals(scope)) {
            team = assignments.salesTeamEmpNos(me);
            teamResolved = team != null;   // 팀을 못 정하면 넓히지도 '나 혼자'로 좁히지도 않고 0건(규칙 18행)
        }
        Set<String> extCases = V_EXT.equals(v) ? extCases(me) : Collections.<String>emptySet();
        Map<String, OrgUnit> units = org.mode() == OrgScope.Mode.ON ? unitIndex() : null;   // 꺼짐·깨짐 = 팀 이름 없음
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        if (teamResolved) {
            Map<String, Map<String, PrepBoardCheck>> marks = markIndex(preps.selectStageMarks());
            Map<String, CaseHistoryRef> stops = new HashMap<String, CaseHistoryRef>();
            for (CaseHistoryRef r : mapper.selectLastCancelLogs()) { stops.put(r.getBidCaseId(), r); }
            Map<String, List<CaseHistoryRef>> asg = group(mapper.selectSalesAssignments());
            Map<String, List<CaseHistoryRef>> work = group(mapper.selectProposalTasks(workTeams()));
            for (BidPrep p : preps.selectList()) {   // GOAL 만(관심 건은 097 뒤)
                if (!WatchGate.isGoal(p)) { continue; }
                String bid = p.getBidCaseId();
                Map<String, PrepBoardCheck> ck = marks.containsKey(bid) ? marks.get(bid) : Collections.<String, PrepBoardCheck>emptyMap();
                CaseHistoryRef stop = stops.get(bid);
                String status = endedStatus(p.getStateCd(), p.getOpenedAt(), markCds(ck), stop == null ? null : stop.getEventCd());
                if (status == null) { continue; }
                List<CaseHistoryRef> ws = work.get(bid);
                if (TAB_WORK.equals(tab) && (ws == null || ws.isEmpty())) { continue; }
                List<CaseHistoryRef> people = casePeople(p, asg.get(bid));
                if (!visible(v, scope, p, people, team, reach, caseDepts, extCases)) { continue; }
                rows.add(row(p, status, ck, stop, people, ws, tab, sales, units));
            }
        }
        Collections.sort(rows, ROW_ORDER);
        boolean truncated = rows.size() > ROW_MAX;
        if (truncated) { rows = new ArrayList<Map<String, Object>>(rows.subList(0, ROW_MAX)); }
        if (TAB_WORK.equals(tab)) { addFinal(rows); }   // 파일 목록·확정 시각은 실린 행만
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("tab", tab);
        out.put("tabs", V_EXT.equals(v) ? Collections.singletonList(TAB_WORK) : TABS);
        out.put("scope", scope);
        out.put("scope_default", resolveScope(v, null, orgOn));
        out.put("scope_options", scopeOptions(v, orgOn));
        out.put("team_resolved", teamResolved);
        out.put("result_options", resultOptions());
        out.put("years", years(rows));
        out.put("teams", SCOPE_DEPT.equals(scope) ? teamFacet(rows) : Collections.<Map<String, Object>>emptyList());
        out.put("truncated", truncated);
        out.put("rows", rows);
        return out;
    }

    /**
     * 기관 아카이브(121) '제안 준비 이력' 판정(사용자 12-21) — [제안 준비이력] 탭 목록(list)과 같은 판정·같은 열람 범위에서 이 기관 건이 1건 이상인가.
     * 범위는 이 사람에게 허락된 가장 넓은 것(팀장·조직 켜짐 = 부서, 부서장 이상 = 조직, 그 밖 = 팀). 탭을 못 보는 사람(전산·디자이너 = 403, 재무·관리자)은 false.
     * 예외를 던지지 않는다(호출자 응답을 '이력 없음' 하나로 — 권한 밖 이력의 존재를 드러내지 않게). ROW_MAX 를 넘어 잘린 목록 밖 기관은 false(한계).
     */
    public boolean hasPrepHistory(SysUser me, String institutionId) {   // @Transactional 없음 — prepHistory 와 같은 이유(security L-1)
        return HIST_ENDED.equals(prepHistory(me, institutionId));
    }

    /** 아카이브 이력 확인 3값(사용자 12-21 Q1) — 끝난 건 이력 있음 / 진행 중 목표 건만 있음 / 없음(권한 밖·역할 제외 포함). */
    public static final String HIST_ENDED = "ENDED", HIST_IN_PROGRESS = "IN_PROGRESS", HIST_NONE = "NONE";
    /** 진행 중 판정에서 열람 판정을 해 보는 활성 건 수 상한(security L-2). */
    static final int ACTIVE_CHECK_MAX = 20;

    /** 제안서 작업 역할(전산·디자이너)인가 — 메모·회의록 답이 없는 사람(사용자 12-21). 아카이브가 이력 확인·설정과 관계없이 서버 규칙으로 쓴다(security M-1). */
    static boolean isExt(SysUser me) {
        return V_EXT.equals(viewerOf(me));
    }

    /** 아카이브가 메모·회의록을 읽지 않는 사람(NEXT 226, 화면규칙 아카이브 30행) — 전산·디자이너(V_EXT) + 제안 준비이력 탭을 못 보는 사람(재무·관리자·그 밖, viewerOf==null).
     *  이력 확인 스위치·질문 모양과 관계없이 서버 규칙. ⚠️ 역할은 X-Emp-No 자기신고 계정의 값이다 — 실수 방지이지 사칭 방지가 아니다. */
    static boolean noPrepRecords(SysUser me) {
        String v = viewerOf(me);
        return v == null || V_EXT.equals(v);
    }

    /**
     * ① 끝난 건 = {@link #hasPrepHistory} 와 같은 목록 판정(제안 준비이력 화면과 같은 범위) → ENDED.
     * ② 아니면 그 기관의 진행 중 목표 건(PrepMapper.selectActiveCaseIdsByInstitution — 기존 문장, ORIGIN_CD=GOAL·활성 상태 목록 재사용, 새 SQL 없음) 중
     * 보는 사람이 볼 수 있는 건(PrepService.canSeeCase — 기존 열람 판정)이 있으면 IN_PROGRESS. ③ 그 밖 NONE.
     * 전산·디자이너(V_EXT)·재무·관리자는 NONE(메모·회의록 답 없음, 사용자 12-21 Q2). 예외를 던지지 않는다.
     * 트랜잭션을 걸지 않는다(security L-1) — 안쪽 {@code prep.canSeeCase}(@Transactional)가 예외를 던져도 바깥 트랜잭션이 rollback-only 로 번져
     * {@code UnexpectedRollbackException}(500)이 되지 않게, 각 호출이 자기 트랜잭션에서 끝나고 예외는 아래 catch 에서 NONE 이 된다.
     */
    public String prepHistory(SysUser me, String institutionId) {
        String v = viewerOf(me);
        if (v == null || V_EXT.equals(v) || institutionId == null) {
            return HIST_NONE;
        }
        try {
            if (endedHistory(me, v, institutionId)) {
                return HIST_ENDED;
            }
            int checked = 0;
            for (String bid : preps.selectActiveCaseIdsByInstitution(institutionId)) {
                if (++checked > ACTIVE_CHECK_MAX) {
                    break;   // security L-2 — 권한 밖 활성 건 수에 비례해 느려지지 않게 상한(상한 밖의 건은 보지 않은 것으로 = NONE 쪽)
                }
                if (bid != null && prep.canSeeCase(me, bid)) {
                    return HIST_IN_PROGRESS;
                }
            }
        } catch (RuntimeException e) {
            return HIST_NONE;   // 어떤 실패도 '이력 없음' 하나로
        }
        return HIST_NONE;
    }

    private boolean endedHistory(SysUser me, String v, String institutionId) {
        try {
            OrgScope.Reach reach = assignments.reach(me);
            boolean orgOn = reach != null && reach.deptCds != null;
            String scope = V_LEAD.equals(v) && orgOn ? SCOPE_DEPT : null;   // 그 밖은 resolveScope 기본(부서장 = dept, 팀원·꺼짐 팀장 = team)
            Object rows = list(me, TAB_PREP, scope).get("rows");
            if (rows instanceof List) {
                for (Object o : (List<?>) rows) {
                    if (o instanceof Map && institutionId.equals(((Map<?, ?>) o).get("institution_id"))) {
                        return true;
                    }
                }
            }
        } catch (RuntimeException e) {
            return false;   // 어떤 실패도 '이력 없음' 하나로
        }
        return false;
    }

    /** 끝난 취소 건 = 배정 이력 전체, 활성 상태(협약 완료·팀장 종료 전 탈락) = 활성 담당 — caseInSet 과 같은 기준. */
    static List<CaseHistoryRef> casePeople(BidPrep p, List<CaseHistoryRef> all) {
        if (all == null) { return Collections.emptyList(); }
        boolean cancelled = PrepService.CANCELLED.equals(p.getStateCd());
        List<CaseHistoryRef> out = new ArrayList<CaseHistoryRef>();
        for (CaseHistoryRef r : all) { if (cancelled || r.getActiveYn() == 1) { out.add(r); } }
        return out;
    }

    private boolean visible(String v, String scope, BidPrep p, List<CaseHistoryRef> people, Set<String> team,
                            OrgScope.Reach reach, Map<String, String> caseDepts, Set<String> extCases) {
        if (V_EXT.equals(v)) { return extCases.contains(p.getBidCaseId()); }
        if (!assignments.inReach(p, reach, caseDepts)) { return false; }   // 켜짐: 건 부서 ∈ 내 부서(깨짐은 빈 집합 → 닫힘)
        if (!SCOPE_TEAM.equals(scope)) { return true; }
        if (team == null) { return false; }
        if (PrepService.CANCELLED.equals(p.getStateCd()) && p.getOpenedAt() == null) {
            return BidAssignmentService.beforeOpenInSet(p, team);   // 184 S8 — 상세(caseInSet)와 같은 함수: 개설 전에 닫은 건은 확정자만(옛 배정 행은 보지 않는다)
        }
        for (CaseHistoryRef r : people) { if (team.contains(r.getEmpNo())) { return true; } }
        return false;
    }

    private Set<String> extCases(SysUser me) {
        return extCases(me, ProposalAccess.kindOfRole(me));
    }

    /**
     * kind = 호출자가 한 번 계산한 kindOfRole(me) — 열람 판정과 자기 팀(myTeam)이 같은 값을 쓴다(security R2).
     * 12-14 b안 — 같은 팀(ProposalAccess.historyTeam: 켜짐 = 같은 소속 단위·같은 종류(IT 부장은 하위 팀 포함), 꺼짐 = 본인만, 깨짐·비활성 = 없음) 누구든 배정됐던 건.
     * ProposalAccess.historyAssignee 와 같은 함수·같은 조건 — 한쪽만 바꾸지 말 것(시험 H29·H31).
     */
    private Set<String> extCases(SysUser me, String kind) {
        Set<String> peers = ProposalAccess.historyTeam(me, kind, org.ctx());
        if (peers.isEmpty()) {
            return Collections.emptySet();   // fail-closed
        }
        return new HashSet<String>(mapper.selectEverProposalCasesOf(new ArrayList<String>(peers), kind));
    }

    /** 감사 구분(S2) — ASSIGNED = 본인 배정 행 있음, TEAM = 동료 행만. 사번은 싣지 않는다. 호출 전에 열람 판정을 통과한 뒤에만 부른다. */
    private String assignedTag(SysUser me, String bid) {
        String kind = ProposalAccess.kindOfRole(me);
        if (kind == null || me.getEmpNo() == null) { return "TEAM"; }
        return mapper.countEverProposalOf(bid, Collections.singletonList(me.getEmpNo()), kind) > 0 ? "ASSIGNED" : "TEAM";
    }

    private Map<String, Object> row(BidPrep p, String status, Map<String, PrepBoardCheck> ck, CaseHistoryRef stop,
                                    List<CaseHistoryRef> people, List<CaseHistoryRef> ws, String tab, boolean sales,
                                    Map<String, OrgUnit> units) {
        String bid = p.getBidCaseId();
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("bid_case_id", bid);
        m.put("institution_id", p.getInstitutionId());
        m.put("institution_name", p.getInstitutionName());
        m.put("kind_cd", WatchGate.GOAL);   // 구분 — 관심 건은 097 뒤
        m.put("bid_subject_cd", p.getBidSubjectCd());
        m.put("bid_subject_name", BidSubjects.label(p));
        m.put("bid_title", BidSubjects.blankToNull(p.getBidTitle()));
        m.put("state_cd", p.getStateCd());
        String confirmedOn = PrepBoardService.kstDate(p.getConfirmedAt());
        m.put("year", confirmedOn == null ? null : Integer.valueOf(confirmedOn.substring(0, 4)));   // 제안 확정 연도(KST) — 협약 성과와 같은 기준
        m.put("result_cd", status);
        m.put("result_name", RESULT_NAMES.get(status));
        m.put("ended_on", endedOn(p, status, ck, stop));
        // 사유는 중단·협약 무산처럼 닫은 이력이 있는 건만(협약 완료·종료 전 탈락은 stop 이 없어 null). 전산·디자이너에게는 숨긴다
        boolean showReason = sales && TAB_PREP.equals(tab) && stop != null;
        m.put("stop_kind", showReason ? stop.getStopKindCd() : null);
        m.put("end_reason_cd", showReason ? stop.getEndReasonCd() : null);
        m.put("end_reason_name", showReason ? PrepService.END_REASON_NAMES.get(stop.getEndReasonCd()) : null);
        m.put("reason", showReason ? stop.getReason() : null);
        OrgUnit u = teamUnit(people, units);
        m.put("team_cd", u == null ? null : u.getUnitCd());
        m.put("team_name", u == null ? null : u.getUnitName());
        m.put("team_enabled", u == null ? null : Boolean.valueOf(u.getEnabled() == 1));   // false 면 화면이 '(사용 중지)'(규칙 29행)
        List<String> names = new ArrayList<String>();
        if (sales) { for (CaseHistoryRef r : people) { if (r.getName() != null && !names.contains(r.getName())) { names.add(r.getName()); } } }
        m.put("assignee_names", names);   // 전산·디자이너에게는 빈 목록(옛 제안서 확인과 같은 기준)
        m.put("can_view_detail", sales);  // [제안 준비] 탭 줄 → 기관 상세 전체(1·2·3구간 읽기 전용) — 영업 계열만(뜻 그대로)
        // 12-14 [제안서 작업이력 보기](PREP_WRITE 단계) — 작업 탭 행이면 참. 전산·디자이너 행 = extCases ∧ 작업 있음 ∧ 끝남 = ProposalAccess.historyAssignee 범위(H29 '참 ⇒ 상세 200')
        m.put("can_view_work_stage", TAB_WORK.equals(tab));
        if (TAB_WORK.equals(tab)) {
            List<Map<String, Object>> ts = new ArrayList<Map<String, Object>>();
            if (ws != null) {
                for (CaseHistoryRef w : ws) {
                    Map<String, Object> t = new LinkedHashMap<String, Object>();
                    t.put("team", w.getTeam());
                    t.put("status", w.getStatus());
                    ts.add(t);
                }
            }
            m.put("work_teams", ts);
            m.put("final_files", null);   // addFinal 이 채운다(읽기 실패면 null — 표 전체 500 금지)
            m.put("final_on", null);
        }
        return m;
    }

    private void addFinal(List<Map<String, Object>> rows) {
        for (Map<String, Object> m : rows) {
            String bid = (String) m.get("bid_case_id");
            try {
                m.put("final_files", files.historyFinalFiles(bid, false));   // 이름·상태만(목록에는 내려받기 주소 없음)
                m.put("final_on", PrepBoardService.kstDate(preps.selectProposalFinalAt(bid)));   // NEXT 196 R3 — 영업 확정 건도 값
            } catch (RuntimeException e) {
                LOG.warn("이력 확정본을 읽지 못했다(목록은 그대로): cause={}", e.getClass().getSimpleName());   // 파일 이름·경로를 싣지 않는다
            }
        }
    }

    static String endedOn(BidPrep p, String status, Map<String, PrepBoardCheck> ck, CaseHistoryRef stop) {
        if (PrepService.CANCELLED.equals(p.getStateCd())) {
            return PrepBoardService.kstDate(stop != null ? stop.getLoggedAt() : p.getUpdatedAt());
        }
        if (PrepStage5.ST_CONTRACTED.equals(status)) {
            PrepBoardCheck c = ck.get("CEREMONY");
            if (c != null && "DONE".equals(c.getMarkCd())) { return c.getMarkDate(); }
            PrepBoardCheck a = ck.get("AGREE_LEGAL");
            return a == null ? null : a.getMarkDate();
        }
        PrepBoardCheck r = ck.get("RESULT");   // 탈락(건은 아직 활성 — 팀장 [탈락 건 종료] 전) = 탈락을 고른 날
        return r == null ? null : r.getMarkDate();
    }

    static OrgUnit teamUnit(List<CaseHistoryRef> people, Map<String, OrgUnit> units) {
        if (units == null) { return null; }
        for (CaseHistoryRef r : people) {
            OrgUnit u = r.getOrgUnitCd() == null ? null : units.get(r.getOrgUnitCd());
            if (u != null && OrgScope.LV_TEAM.equals(u.getUnitLevel())) { return u; }
        }
        return null;
    }

    static final Comparator<Map<String, Object>> ROW_ORDER = new Comparator<Map<String, Object>>() {
        @Override
        public int compare(Map<String, Object> a, Map<String, Object> b) {
            String x = (String) a.get("ended_on"), y = (String) b.get("ended_on");
            if (x == null ? y != null : y == null) { return x == null ? 1 : -1; }   // 끝난 날 없으면 맨 뒤
            int c = x == null ? 0 : y.compareTo(x);                                   // 최근 순
            return c != 0 ? c : ((String) b.get("bid_case_id")).compareTo((String) a.get("bid_case_id"));
        }
    };

    // ── [제안서 작업] 상세·내려받기 ─────────────────────────────────────
    @Transactional
    public Map<String, Object> workDetail(SysUser me, String bid, Actor actor, BoardUiIds.Ui ui) {
        String v = viewerOf(me);
        if (v == null) { throw new ApiException(403, "이 기능을 쓸 권한이 없습니다."); }
        BidPrep p = requireWorkCase(me, v, bid);
        boolean sales = !V_EXT.equals(v);
        boolean links = sales && actor.isVerified() && Objects.equals(me.getEmpNo(), actor.getEmpNo());
        Map<String, PrepBoardCheck> ck = markIndex(preps.selectStageMarksOf(bid)).get(bid);
        if (ck == null) { ck = Collections.emptyMap(); }
        CaseHistoryRef stop = PrepService.CANCELLED.equals(p.getStateCd()) ? mapper.selectLastCancelLog(bid) : null;
        String status = endedStatus(p.getStateCd(), p.getOpenedAt(), markCds(ck), stop == null ? null : stop.getEventCd());
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("institution_id", p.getInstitutionId());
        out.put("institution_name", p.getInstitutionName());
        out.put("bid_subject_name", BidSubjects.label(p));
        out.put("bid_title", BidSubjects.blankToNull(p.getBidTitle()));
        out.put("result_cd", status);
        out.put("result_name", RESULT_NAMES.get(status));
        out.put("ended_on", endedOn(p, status, ck, stop));
        out.put("read_only", true);
        out.put("teams", files.historyTeams(bid, sales, links));
        out.put("final_files", files.historyFinalFiles(bid, links));
        out.put("final_on", PrepBoardService.kstDate(preps.selectProposalFinalAt(bid)));   // NEXT 196 R3 — 영업 확정 건도 값
        audit.record(bid, ACT_WORK_VIEW, "OK", p.getStateCd(), sales ? null : assignedTag(me, bid), actor, ui);
        return out;
    }

    /**
     * [상세 확인] — 팀별 진행·결재 상태·결과물·점검 결과·작업 메모(읽기 전용). 팝업(workDetail)과 같은 열람 판정(requireWorkCase)을 그대로 쓴다.
     * 순서(security R1): viewerOf(null → 403) → requireWorkCase(404 은닉) → 그 뒤에만 파일·점검·작업함 조회. 성공 감사는 모든 읽기가 끝난 뒤 이 트랜잭션 안에서.
     * 영업 계열은 세 팀 모두 own=true, 전산·디자이너는 자기 팀만 own — 다른 팀의 담당 이름·결재자 이름·점검 결과·작업 메모는 아예 읽지 않는다(R3).
     * 응답은 화이트리스트로 새로 조립한다: task_id·me·turn·sha256·contexts·결재 사유·사번 없음, depts 안에 내려받기 주소 없음(R4·R6).
     * ⚠️ 자기 팀 = 지금 역할(kindOfRole)이고, 그 값 하나로 extCases 판정과 myTeam 을 모두 정한다(R2).
     */
    @Transactional
    public Map<String, Object> workCaseDetail(SysUser me, String bid, Actor actor, BoardUiIds.Ui ui) {
        String v = viewerOf(me);
        if (v == null) { throw new ApiException(403, "이 기능을 쓸 권한이 없습니다."); }
        boolean sales = !V_EXT.equals(v);
        String kind = sales ? null : ProposalAccess.kindOfRole(me);   // R2 — 한 번만
        BidPrep p = requireWorkCase(me, v, bid, kind);                // R1 — 이 줄 뒤에만 읽는다
        String myTeam = ProposalAccess.KIND_IT.equals(kind) ? ProposalTeamTaskSync.IT_TEAM
                : ProposalAccess.KIND_DS.equals(kind) ? Teams.DESIGNER_TEAM : null;
        boolean links = sales && actor.isVerified() && Objects.equals(me.getEmpNo(), actor.getEmpNo());
        Map<String, PrepBoardCheck> ck = markIndex(preps.selectStageMarksOf(bid)).get(bid);
        if (ck == null) { ck = Collections.emptyMap(); }
        CaseHistoryRef stop = PrepService.CANCELLED.equals(p.getStateCd()) ? mapper.selectLastCancelLog(bid) : null;
        String status = endedStatus(p.getStateCd(), p.getOpenedAt(), markCds(ck), stop == null ? null : stop.getEventCd());
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("institution_id", p.getInstitutionId());
        out.put("institution_name", p.getInstitutionName());
        out.put("bid_subject_name", BidSubjects.label(p));
        out.put("bid_title", BidSubjects.blankToNull(p.getBidTitle()));
        out.put("result_cd", status);
        out.put("result_name", RESULT_NAMES.get(status));
        out.put("ended_on", endedOn(p, status, ck, stop));
        out.put("read_only", true);
        out.put("viewer", sales ? "SALES" : "ASSIGNED");
        out.put("my_team", myTeam);
        out.put("final_files", files.historyFinalFiles(bid, links));
        out.put("final_on", PrepBoardService.kstDate(preps.selectProposalFinalAt(bid)));   // NEXT 196 R3 — 영업 확정 건도 값
        TaskBoardService.HistorySnap snap = board.historySnapshot(bid);
        out.put("final_submit", sales ? snap.finalSubmit : maskedApproval(snap.finalSubmit));
        List<Map<String, Object>> depts = new ArrayList<Map<String, Object>>();
        for (String team : TaskBoardService.DEPTS) {
            boolean own = sales || team.equals(myTeam);
            Map<String, Object> sd = snap.depts.get(team);
            String taskId = snap.taskIds.get(team);
            Map<String, Object> d = new LinkedHashMap<String, Object>();
            d.put("team", team);
            d.put("status", sd.get("stage_cd"));
            d.put("stage_cd", sd.get("stage_cd"));
            d.put("own", own);
            d.put("people", own ? sd.get("people") : Collections.<Map<String, Object>>emptyList());
            @SuppressWarnings("unchecked")
            Map<String, Object> approval = (Map<String, Object>) sd.get("approval");
            d.put("approval", own ? approval : maskedApproval(approval));
            List<Map<String, Object>> fl = files.historyTaskFiles(bid, team, taskId, snap.statuses.get(team), own);
            d.put("files", fl == null ? Collections.<Map<String, Object>>emptyList() : fl);
            Map<String, Object> check = null;
            String checkState = null;
            String memo = null;
            if (own) {   // R3 — 다른 팀은 점검·메모를 읽지 않는다
                memo = files.historyMemo(bid, taskId);
                if (fl != null && taskId != null) {
                    Set<String> names = new HashSet<String>();
                    for (Map<String, Object> f : fl) { names.add((String) f.get("name")); }
                    try {
                        check = docCheck.historyChecks(taskId, names);
                    } catch (RuntimeException e) {
                        LOG.warn("이력 상세 점검 결과를 읽지 못했다(그 팀만 낮춤): cause={}", e.getClass().getSimpleName());   // 파일명·경로를 싣지 않는다
                        check = null;
                        checkState = "UNAVAILABLE";
                    }
                }
            }
            d.put("check", check);
            d.put("check_state", checkState);
            d.put("memo", memo);
            depts.add(d);
        }
        out.put("depts", depts);
        PrepService.scrubEmpNos(out);   // 앞으로 키가 늘 때를 막는 장치
        audit.record(bid, ACT_WORK_DETAIL, "OK", p.getStateCd(), sales ? "SALES" : assignedTag(me, bid), actor, ui);
        return out;
    }

    /** 결재 이름만 가린 복사 — 상태·시각·역할은 그대로, 이름(by_name)만 null. */
    private static Map<String, Object> maskedApproval(Map<String, Object> a) {
        if (a == null) { return null; }
        Map<String, Object> m = new LinkedHashMap<String, Object>(a);
        m.put("by_name", null);
        return m;
    }

    /** 내려받기 준비 결과 — 파일 경로 + 행위 직전 건 상태(감사용). OK 감사는 컨트롤러가 파일을 연 뒤에 남긴다(security C3, 184). */
    public static final class Fetch {
        private final Path path;
        private final String stateCd;
        public Fetch(Path path, String stateCd) { this.path = path; this.stateCd = stateCd; }
        public Path getPath() { return path; }
        public String getStateCd() { return stateCd; }
    }

    @Transactional(readOnly = true)
    public Fetch download(SysUser me, String bid, String name, Actor actor, BoardUiIds.Ui ui) {
        String v = viewerOf(me);
        // 파일 본체는 배포가 준 검증된 신원 + 영업 계열만. 전산·디자이너는 이름·상태만(규칙 34행)
        if (v == null || V_EXT.equals(v) || !actor.isVerified() || !Objects.equals(me.getEmpNo(), actor.getEmpNo())) { throw notFound(); }
        BidPrep p = requireWorkCase(me, v, bid);
        Path f = files.historyFinalFile(bid, name);
        if (f == null) { throw ApiException.notFound("proposal file not found"); }
        return new Fetch(f, p.getStateCd());
    }

    /** 없는 건·끝나지 않은 건·작업 없는 건·못 보는 건은 모두 같은 404(존재 은닉). 영업 계열 = 기관 상세와 같은 규칙(canSeeCase), 전산·디자이너 = 같은 팀 누구든 배정받았던 건. */
    private BidPrep requireWorkCase(SysUser me, String v, String bid) {
        return requireWorkCase(me, v, bid, V_EXT.equals(v) ? ProposalAccess.kindOfRole(me) : null);
    }

    private BidPrep requireWorkCase(SysUser me, String v, String bid, String kind) {
        BidPrep p = bid != null && bid.matches(BID_PATTERN) ? heads.selectCaseHead(bid) : null;   // GOAL 만
        if (p == null || !WatchGate.isGoal(p)) { throw notFound(); }
        CaseHistoryRef stop = PrepService.CANCELLED.equals(p.getStateCd()) ? mapper.selectLastCancelLog(bid) : null;
        Map<String, PrepBoardCheck> ck = markIndex(preps.selectStageMarksOf(bid)).get(bid);
        if (endedStatus(p.getStateCd(), p.getOpenedAt(), markCds(ck), stop == null ? null : stop.getEventCd()) == null) { throw notFound(); }
        if (mapper.countProposalTasks(bid, workTeams()) == 0) { throw notFound(); }
        boolean ok = V_EXT.equals(v) ? extCases(me, kind).contains(bid) : prep.canSeeCase(me, bid);
        if (!ok) { throw notFound(); }
        return p;
    }

    // ── 도우미 ──────────────────────────────────────────────────────────
    private static Map<String, Map<String, PrepBoardCheck>> markIndex(List<PrepBoardCheck> l) {
        Map<String, Map<String, PrepBoardCheck>> m = new HashMap<String, Map<String, PrepBoardCheck>>();
        for (PrepBoardCheck c : l) {
            Map<String, PrepBoardCheck> x = m.get(c.getBidCaseId());
            if (x == null) { x = new HashMap<String, PrepBoardCheck>(); m.put(c.getBidCaseId(), x); }
            x.put(c.getColCd(), c);
        }
        return m;
    }

    private static Map<String, String> markCds(Map<String, PrepBoardCheck> ck) {
        Map<String, String> m = new HashMap<String, String>();
        if (ck != null) { for (Map.Entry<String, PrepBoardCheck> e : ck.entrySet()) { m.put(e.getKey(), e.getValue().getMarkCd()); } }
        return m;
    }

    private static Map<String, List<CaseHistoryRef>> group(List<CaseHistoryRef> l) {
        Map<String, List<CaseHistoryRef>> m = new HashMap<String, List<CaseHistoryRef>>();
        for (CaseHistoryRef r : l) {
            List<CaseHistoryRef> x = m.get(r.getBidCaseId());
            if (x == null) { x = new ArrayList<CaseHistoryRef>(); m.put(r.getBidCaseId(), x); }
            x.add(r);
        }
        return m;
    }

    private Map<String, OrgUnit> unitIndex() {
        Map<String, OrgUnit> m = new HashMap<String, OrgUnit>();
        for (OrgUnit u : mapper.selectAllUnits()) { m.put(u.getUnitCd(), u); }
        return m;
    }

    private static List<Map<String, Object>> resultOptions() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        for (Map.Entry<String, String> e : RESULT_NAMES.entrySet()) {
            Map<String, Object> o = new LinkedHashMap<String, Object>();
            o.put("result_cd", e.getKey());
            o.put("result_name", e.getValue());
            l.add(o);
        }
        return l;
    }

    private static List<Integer> years(List<Map<String, Object>> rows) {
        TreeSet<Integer> s = new TreeSet<Integer>(Collections.<Integer>reverseOrder());
        for (Map<String, Object> r : rows) { if (r.get("year") instanceof Integer) { s.add((Integer) r.get("year")); } }
        return new ArrayList<Integer>(s);
    }

    private static List<Map<String, Object>> teamFacet(List<Map<String, Object>> rows) {
        Map<String, Map<String, Object>> m = new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> r : rows) {
            Object cd = r.get("team_cd");
            if (cd instanceof String && !m.containsKey(cd)) {
                Map<String, Object> t = new LinkedHashMap<String, Object>();
                t.put("team_cd", cd);
                t.put("team_name", r.get("team_name"));
                t.put("enabled", r.get("team_enabled"));
                m.put((String) cd, t);
            }
        }
        return new ArrayList<Map<String, Object>>(m.values());
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }

    private static ApiException notFound() {
        return ApiException.notFound("bid case not found");
    }
}
