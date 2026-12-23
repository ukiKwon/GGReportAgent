package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.BidAssignCase;
import com.kbstar.kgi.ggreport.web.domain.BidAssignLogView;
import com.kbstar.kgi.ggreport.web.domain.BidAssignMine;
import com.kbstar.kgi.ggreport.web.domain.BidAssigneeView;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ApprovalRequestMapper;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.BoardMaterialMapper;
import com.kbstar.kgi.ggreport.web.mapper.PermChangeLogMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.MenuPerms;
import com.kbstar.kgi.ggreport.web.support.LegacyFlowSwitch;
import com.kbstar.kgi.ggreport.web.support.Ranks;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 입찰 건 담당자 배정(019) — S2-a: 최초 배정·조회·이력·내 담당 건·쓰기 판정 / S2-b: 담당자 변경 결재(ASSIGNEE_CHANGE).
 *
 * <p>규칙(사용자 확정 2026-11-10): 담당자는 한 건에 1~10명, 영업팀·영업팀장만 지정 가능(영업부장·디자이너·타 팀 불가).
 * 최초 배정은 영업팀장만 하고(관리자·영업부장 403) 자기 자신을 넣어도 된다(이력에 표시). 열람은 영업팀 전원
 * (영업팀·영업팀장·영업부장 — 관리자·디자이너 403).
 *
 * <p>담당자 변경 신청: 상신자는 현 활성 담당자 또는 영업팀장. 결재자는 영업팀장 — 단, 영업팀장이 상신자이거나
 * 현 담당자이거나 추가 대상이면 영업부장. 결재자는 상신자의 결재 체인에서 처음 만나는 활성 해당 역할자이고, 체인에 없으면
 * 그 역할 활성이 정확히 1명일 때만 정한다(아니면 400 APPROVER_NOT_RESOLVED). 대결 승인 불가(ApprovalTypes.NO_PROXY).
 * 건당 진행 중 변경 1건(PENDING_REQ_ID 낙관적 선점). 승인은 한 트랜잭션: GROUP_VER 확인+증가 → 행 갱신 → 이력.
 *
 * <p>⚠️ 호출자 사번은 X-Emp-No 자기신고일 수 있다({@link Actor}). 이 역할 검사는 <b>업무 규칙(실수 방지)</b>이지
 * 사칭 방지가 아니다. 이력의 {@code emp_verified} 는 "앞단 인증 주체였나"의 사실만 적는다.
 * 모든 쓰기는 한 트랜잭션이라 중간 실패 시 머리·배정·이력이 함께 되돌아간다.
 */
@Service
public class BidAssignmentService {

    public static final int MIN_ASSIGNEES = 1;
    public static final int MAX_ASSIGNEES = 10;

    static final String MEMBER_ROLE = Teams.DESIGNER_HOME_TEAM + Teams.TEAM_SUFFIX;   // 영업팀
    static final String LEAD_ROLE = Teams.leadOf(Teams.DESIGNER_HOME_TEAM);            // 영업팀장
    static final String HEAD_ROLE = Teams.FINAL_APPROVER;                              // 영업부장

    static final String ACTION_ASSIGN = "ASSIGN";
    static final String ACTION_ADD = "ADD";
    static final String ACTION_RELEASE = "RELEASE";
    static final String ACTION_HANDOVER = "HANDOVER";   // 020 (insertHandoverLog 가 SQL 에 직접 쓴다 — 코드값 문서용)
    static final String SELF_REASON = "팀장 자기 포함 배정";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger LOG = LoggerFactory.getLogger(BidAssignmentService.class);

    private final BidAssignmentMapper mapper;
    private final SysUserMapper users;
    private final ApprovalRequestMapper requests;
    private final BoardMaterialMapper materials;
    private final LegacyFlowSwitch legacy;
    private final PrepMapper prepMapper;
    private final OrgScope org;
    private final WatchGate watch;   // 140 C2 — 관심 기관 건 열람 관문(범위 판정보다 먼저)
    private final PrepSubmitLedger submitLedger;   // 12-07 — 담당 해제 시 대기 중인 제출 확인 요청 자동 취소(M5). 매퍼만 쓰는 장부라 순환 없음
    private final ProposalTeamTaskSync taskSync;   // 12-08 — 담당이 바뀌면 영업 작업(TASKS) 담당 칸을 맞춘다. 매퍼만 쓰는 컴포넌트라 순환 없음
    private final PermChangeLogMapper changeLog;   // NEXT 232 j — 같은 팀 즉시형 판정에서 최근 결재선·역할·소속 변경을 본다(읽기만)

    public BidAssignmentService(BidAssignmentMapper mapper, SysUserMapper users, ApprovalRequestMapper requests,
                                BoardMaterialMapper materials, LegacyFlowSwitch legacy, PrepMapper prepMapper,
                                OrgScope org, WatchGate watch, PrepSubmitLedger submitLedger, ProposalTeamTaskSync taskSync,
                                PermChangeLogMapper changeLog) {
        this.changeLog = changeLog;
        this.taskSync = taskSync;
        this.submitLedger = submitLedger;
        this.watch = watch;
        this.mapper = mapper;
        this.users = users;
        this.requests = requests;
        this.materials = materials;
        this.legacy = legacy;
        this.prepMapper = prepMapper;
        this.org = org;
    }

    /** 조직 열람 범위(조직 개편 U2) — 꺼짐이면 옛 규칙과 같은 값(부장 = 전체). */
    public OrgScope.Reach reach(SysUser me) {
        return org.reach(me);
    }

    public boolean orgEnabled() {
        return org.enabled();
    }

    Map<String, String> caseDepts() {
        return org.caseDepts();
    }

    String caseDept(String bid) {
        return org.caseDept(bid);
    }

    /**
     * 그 사번이 그 입찰 건의 <b>현재</b> 담당자인가 — 쓰기 판정의 단일 자리. 배정 테이블({@code ACTIVE_YN=1})만 본다.
     * 해제되면 다음 요청부터 false 다. 관리자 예외 없음. USERS ACTIVE 확인은 호출하는 쪽(020 BoardAccess)이 더한다.
     */
    @Transactional(readOnly = true)
    public boolean isActiveAssignee(String bidCaseId, String empNo) {
        if (bidCaseId == null || bidCaseId.isEmpty() || !MenuPerms.isEmpNo(empNo)) {
            return false;
        }
        return mapper.countActive(bidCaseId, empNo) > 0;
    }

    /**
     * 140 C2 — 관심 기관 건 열람 관문(WatchGate.decide) 위임. null = 관심 건 아님(기존 규칙), TRUE/FALSE = ♥ 주인·활성 담당 여부.
     * 생성자를 더 늘리지 않고 이미 주입된 이 서비스로 다른 서비스(PrepAttachService 등)가 관문을 쓰게 하는 자리.
     */
    public Boolean watchDecide(String empNo, BidPrep p) {
        return watch.decide(empNo, p);
    }

    /** 배정 조회 — 영업팀 전원. 아직 배정 전이면 {@code assigned=false}, 담당자 빈 배열. */
    @Transactional(readOnly = true)
    public Map<String, Object> view(String bidCaseId, SysUser me) {
        requireSalesTeamOrExec(me);
        requireBidCase(bidCaseId);
        requireInOrg(me, bidCaseId, org.reach(me));   // Q3 — 켜짐: 활성 담당 본인 아니면 건 부서가 내 범위, 밖은 404
        BidAssignCase head = mapper.selectCase(bidCaseId);
        List<BidAssigneeView> rows = mapper.selectActiveAssignees(bidCaseId);
        boolean assigned = head != null && !rows.isEmpty();
        boolean isAssignee = containsEmp(rows, me.getEmpNo());
        boolean lead = LEAD_ROLE.equals(roleOf(me));
        Map<String, Object> pending = assigned ? pendingChange(head) : null;
        Map<String, Object> viewer = new LinkedHashMap<>();
        viewer.put("is_assignee", isAssignee);
        viewer.put("can_assign", lead && !assigned);
        viewer.put("can_request_change", assigned && (isAssignee || (lead && activeInTeam(bidCaseId, me))) && pending == null);   // 팀장은 자기 팀 건만(11-27)
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bidCaseId);
        m.put("assigned", assigned);
        m.put("group_ver", head == null ? 0 : head.getGroupVer());
        m.put("assignees", assigneeMaps(rows));
        m.put("pending_change", pending);
        m.put("viewer", viewer);
        return m;
    }

    /**
     * 최초 배정 — 영업팀장만. 이미 배정된 건은 409 {@code ASSIGNED_ALREADY}.
     * 옛 흐름 스위치({@link LegacyFlowSwitch})가 닫히면 이 경로는 막힌다(403 {@code LEGACY_CLOSED}) —
     * 최초 배정은 '제안 확정 → 개설 신청 → 개설 승인'(NEXT 70)이 {@link #assignInitial} 로만 한다(security B2).
     */
    @Transactional
    public Map<String, Object> create(String bidCaseId, List<String> empNos, SysUser me, Actor actor) {
        if (!LEAD_ROLE.equals(roleOf(me))) {
            throw new ApiException(403, "최초 배정은 영업팀장만 할 수 있습니다.");
        }
        if (bidCaseId != null && !bidCaseId.isEmpty() && bidCaseId.length() <= 64
                && prepMapper.countActivePrepByCase(bidCaseId) > 0) {   // 스위치와 무관 — 사전준비 건은 개설 승인만이 배정한다(NEXT 70 qa P2-3)
            throw coded(409, "PREP_CASE", "제안 사전준비가 진행 중인 입찰 건입니다. 담당자는 개설 신청으로 지정하세요.");
        }
        if (!legacy.isOpen()) {
            throw coded(403, "LEGACY_CLOSED", "최초 배정은 제안 확정·개설 신청 흐름으로만 할 수 있습니다.");
        }
        List<String> targets = validateTargets(empNos);
        requireBidCase(bidCaseId);
        if (mapper.selectCase(bidCaseId) != null) {
            throw alreadyAssigned();
        }
        int verified = actor != null && actor.isVerified() ? 1 : 0;
        return assignInitial(bidCaseId, targets, me.getEmpNo(), verified, null);
    }

    /**
     * 최초 배정의 핵심 — 머리 행·배정 행·ASSIGN 이력을 한 트랜잭션으로 쓴다. 호출자가 대상 검증(validateTargets)과 권한을 끝낸 뒤 부른다.
     * {@code byEmp} 는 배정을 확정한 사람(팀장 직접 배정이면 그 팀장, 개설 승인이면 승인자), {@code reqId} 는 개설 결재 요청 번호(직접 배정이면 null).
     * 이미 머리 행이 있으면 409 {@code ASSIGNED_ALREADY}.
     */
    @Transactional
    public Map<String, Object> assignInitial(String bidCaseId, List<String> targets, String byEmp, int verified, Long reqId) {
        if (mapper.selectCase(bidCaseId) != null) {
            throw alreadyAssigned();
        }
        String now = Times.nowIso();
        try {
            mapper.insertCase(bidCaseId, byEmp, now);
        } catch (DuplicateKeyException e) {   // 동시 최초 배정 — 한쪽만 성공
            throw alreadyAssigned();
        }
        for (String emp : targets) {
            mapper.insertAssignment(bidCaseId, emp, byEmp, now);
            String reason = emp.equals(byEmp) ? SELF_REASON : null;
            mapper.insertLog(bidCaseId, ACTION_ASSIGN, emp, reqId, reason, byEmp, verified, now);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bid_case_id", bidCaseId);
        m.put("group_ver", 1);
        m.put("assignees", assigneeMaps(mapper.selectActiveAssignees(bidCaseId)));
        return m;
    }

    /** 배정·변경 이력(오래된 순) — 영업팀 전원. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(String bidCaseId, SysUser me) {
        requireSalesTeamOrExec(me);
        requireBidCase(bidCaseId);
        OrgScope.Reach reach = org.reach(me);
        requireInOrg(me, bidCaseId, reach);
        // '작성본 인계'(HANDOVER) 행은 그 건에 이사회 자료가 있었다는 사실과 인수자 이름을 드러낸다(security 하-3, 사용자 확정 2026-11-10).
        // 그 건의 현재 담당자·이 건 팀의 영업팀장·영업부장에게만 보이고 그 외에게는 응답에서 뺀다. 다른 행은 그대로. 호출자 활성 여부는 컨트롤러가 이미 확인했다.
        String myRole = roleOf(me);
        boolean seesHandover = watch.decide(me.getEmpNo(), bidCaseId) != null
                ? isActiveAssignee(bidCaseId, me.getEmpNo())   // 140 C2 — 관심 건(여기 오면 ♥ 주인·담당뿐)은 부장·팀장 자격을 보지 않는다
                : (HEAD_ROLE.equals(myRole) || reach.headLike()) || isActiveAssignee(bidCaseId, me.getEmpNo())
                || (LEAD_ROLE.equals(myRole) && leadsCaseOrAssignTeam(me, bidCaseId));   // 팀장은 자기 팀 건만(사용자 11-27)
        List<Map<String, Object>> out = new ArrayList<>();
        for (BidAssignLogView l : mapper.selectLog(bidCaseId)) {
            if (!seesHandover && ACTION_HANDOVER.equals(l.getActionCd())) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action_cd", l.getActionCd());
            m.put("action_name", l.getActionName());
            m.put("target_emp_no", l.getTargetEmpNo());
            m.put("target_name", l.getTargetName());
            m.put("req_id", l.getReqId());
            m.put("reason", l.getReason());
            m.put("actor_emp_no", l.getActorEmpNo());
            m.put("actor_name", l.getActorName());
            m.put("from_emp_no", l.getFromEmpNo());           // HANDOVER 만 값이 있다(해제된 사람)
            m.put("from_name", l.getFromName());
            m.put("emp_verified", l.getEmpVerified() == 1);   // false = 자기신고(위조 가능)
            m.put("logged_at", l.getLoggedAt());
            out.add(m);
        }
        return out;
    }

    /** 내가 현재 담당인 입찰 건 — 자기 사번만(파라미터로 남의 사번을 받지 않는다). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> mine(String empNo) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BidAssignMine r : mapper.selectMine(empNo)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("bid_case_id", r.getBidCaseId());
            m.put("assigned_at", r.getAssignedAt());
            out.add(m);
        }
        return out;
    }

    /** 담당자 후보 — 열람자 규칙은 배정 조회와 같다(영업팀·영업팀장·영업부장, 그 외 403). 본인 포함, 이름순. 영업팀·영업팀장은 같은 팀만(11-27). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> candidates(SysUser me) {
        requireSalesTeam(me);
        // 사용자 11-27 — 영업팀·영업팀장에게는 같은 팀만(팀을 못 정하면 빈 목록, 넓히지 않음). 영업부장은 지정 권한이 없어 전원(보기만).
        boolean head = HEAD_ROLE.equals(roleOf(me));
        OrgScope.Reach r = head ? org.reach(me) : null;
        boolean all = head && r.all();
        Set<String> team = !head ? salesTeamEmpNos(me) : all ? null : r.deptPeople;   // 켜짐 부장 = 자기 부서(보기만)
        List<Map<String, Object>> out = new ArrayList<>();
        for (SysUser u : mapper.selectCandidates(MEMBER_ROLE, LEAD_ROLE)) {
            if (!all && (team == null || !team.contains(u.getEmpNo()))) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("emp_no", u.getEmpNo());
            m.put("name", u.getName());
            m.put("position_title", u.getPositionTitle());
            m.put("role", roleOf(u));
            out.add(m);
        }
        return out;
    }

    /** 결재 요청 제목 — {@code 담당자 변경 — 기관명}. 기관을 못 찾으면 bid_case_id 를 쓴다. */
    public String changeTitle(String bidCaseId) {
        String name = mapper.selectInstitutionName(bidCaseId);
        return "담당자 변경 — " + (name == null || name.trim().isEmpty() ? bidCaseId : name.trim());
    }

    // ── 담당자 변경 결재 (S2-b) ────────────────────────────────────────

    /** 검증을 통과한 변경 신청 계획 — 결재선(approver)까지 서버가 정한다. */
    public static final class ChangePlan {
        private final String bidCaseId;
        private final int groupVer;
        private final Long staleReqId;
        private final List<String> add;
        private final List<String> remove;
        private final SysUser approver;

        ChangePlan(String bidCaseId, int groupVer, Long staleReqId, List<String> add, List<String> remove,
                   SysUser approver) {
            this.bidCaseId = bidCaseId;
            this.groupVer = groupVer;
            this.staleReqId = staleReqId;
            this.add = add;
            this.remove = remove;
            this.approver = approver;
        }

        public String getBidCaseId() { return bidCaseId; }
        public int getGroupVer() { return groupVer; }
        public Long getStaleReqId() { return staleReqId; }
        public List<String> getAdd() { return add; }
        public List<String> getRemove() { return remove; }
        public SysUser getApprover() { return approver; }
    }

    /**
     * 변경 신청 검증 + 결재자 계산(쓰기 없음). 순서: 입찰 건(404) → 상신 자격(403) → 배정 전(409 NOT_ASSIGNED) →
     * 입력(400) → 결과 인원(400 NO_ASSIGNEE_LEFT·TOO_MANY_ASSIGNEES) → 진행 중 신청(409 CHANGE_PENDING) →
     * 결재자(400 APPROVER_NOT_RESOLVED). 오류 문구에 사번·이름을 싣지 않는다.
     */
    public ChangePlan planChange(String bidCaseId, List<String> addIn, List<String> removeIn, SysUser me) {
        return planChange(bidCaseId, addIn, removeIn, me, true);
    }

    /** 지금 활성 담당자의 사번 목록(권한 판정용 — 화면 응답에 그대로 싣지 않는다). */
    List<String> activeEmpNos(String bidCaseId) {
        List<String> out = new ArrayList<>();
        if (bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64) {
            return out;
        }
        for (BidAssigneeView v : mapper.selectActiveAssignees(bidCaseId)) {
            out.add(v.getEmpNo());
        }
        return out;
    }

    /** withApprover=false 면 결재자를 정하지 않는다(결재 없는 변경 — 검증은 같다, ChangePlan.approver 는 null). */
    private ChangePlan planChange(String bidCaseId, List<String> addIn, List<String> removeIn, SysUser me,
                                  boolean withApprover) {
        boolean lead = LEAD_ROLE.equals(roleOf(me));
        if (!lead && !MEMBER_ROLE.equals(roleOf(me))) {   // 영업팀·영업팀장 외(디자이너·관리자·영업부장 등)는 건 존재 여부와 무관하게 403
            throw new ApiException(403, "담당자 변경은 현재 담당자 또는 영업팀장만 신청할 수 있습니다.");
        }
        requireBidCase(bidCaseId);
        BidAssignCase head = mapper.selectCase(bidCaseId);
        List<BidAssigneeView> cur = head == null ? new ArrayList<BidAssigneeView>() : mapper.selectActiveAssignees(bidCaseId);
        // 팀장 자격은 자기 팀 건만(사용자 11-27). 담당이 아직 없는 건은 아래 409 NOT_ASSIGNED 가 그대로 나도록 통과시킨다.
        // 140 C2b D5 — 관심 건은 ♥ 주인도 담당 변경을 할 수 있다(주인이 담당자가 아니어도). 목표 건 규칙은 그대로.
        boolean watchOwner = watch.isOwner(me.getEmpNo(), prepMapper.selectPrep(bidCaseId));
        if (!watchOwner && !containsEmp(cur, me.getEmpNo()) && !(lead && (cur.isEmpty() || activeInTeam(bidCaseId, me)))) {
            throw new ApiException(403, "담당자 변경은 현재 담당자 또는 이 건 팀의 영업팀장만 신청할 수 있습니다.");
        }
        if (head == null || cur.isEmpty()) {
            throw coded(409, "NOT_ASSIGNED", "아직 담당자가 배정되지 않은 입찰 건입니다. 먼저 최초 배정을 하세요.");
        }
        List<String> add = normalize(addIn);
        List<String> remove = normalize(removeIn);
        if (add.isEmpty() && remove.isEmpty()) {
            throw new ApiException(400, "추가하거나 해제할 담당자를 하나 이상 지정하세요.");
        }
        for (String e : add) {
            if (remove.contains(e)) {
                throw new ApiException(400, "같은 사용자를 추가와 해제에 함께 지정할 수 없습니다.");
            }
        }
        Set<String> active = new LinkedHashSet<>();
        for (BidAssigneeView r : cur) {
            active.add(r.getEmpNo());
        }
        for (String e : remove) {
            if (!active.contains(e)) {
                throw new ApiException(400, "현재 담당자가 아닌 사용자를 해제할 수 없습니다.");
            }
        }
        boolean leadInvolved = lead;
        for (String e : add) {
            if (active.contains(e)) {
                throw new ApiException(400, "이미 담당자인 사용자를 추가할 수 없습니다.");
            }
            if (LEAD_ROLE.equals(roleOf(requireAssignable(e)))) {
                leadInvolved = true;
            }
        }
        for (String e : active) {   // 해제 대상 포함 — 현 담당자 중 영업팀장이 있으면 부장 결재
            SysUser u = users.selectByEmpNo(e);
            if (u != null && LEAD_ROLE.equals(roleOf(u))) {
                leadInvolved = true;
            }
        }
        if (!add.isEmpty()) {   // 사용자 11-27 — 새로 넣는 사람은 지금 담당들의 팀 안에서만(기존 다른 팀 담당은 그대로·빼기는 막지 않음)
            requireSameTeam(teamOfAssignees(active), add);
        }
        checkResultSize(active.size() - remove.size() + add.size());
        if (add.isEmpty() && !hasUsableRemaining(active, remove)) {
            throw coded(409, "NO_HANDOVER_TARGET",
                    "남는 담당자가 모두 비활성입니다. 활성 담당자를 추가해 신청하세요.");
        }
        Long stale = null;
        if (head.getPendingReqId() != null) {
            ApprovalRequest pr = requests.selectById(head.getPendingReqId());
            if (pr != null && "PENDING".equals(pr.getStatus())) {
                throw changePending();
            }
            stale = head.getPendingReqId();   // 끝난(반려·취소) 요청의 낡은 선점 — 새 신청이 교체한다
        }
        SysUser approver = withApprover ? resolveApprover(me, leadInvolved) : null;
        return new ChangePlan(bidCaseId, head.getGroupVer(), stale, add, remove, approver);
    }

    /**
     * 결재 없는 담당자 변경(사용자 결정 2026-11-25 — 승인 대신 쪽지함 알림, 알림은 호출자 {@link PrepService} 가 보낸다).
     * 바꿀 수 있는 사람·입력 검증은 변경 신청({@link #planChange})과 같다: 현재 담당자 또는 영업팀장, 결과 1~10명, 팀장 승인 대기 중인 변경 신청이 있으면 409.
     * 순서: 검증(쓰기 없음) → 사전준비 행 잠금(중단된 건 409) → GROUP_VER 확인·증가(동시 변경이면 409) → 해제·추가·이력(REQ_ID 없음) → 작성본 인계 기록.
     * 반환: added·removed·remaining(사번 목록 — 알림 대상 계산용, 응답에 그대로 싣지 않는다).
     */
    @Transactional
    public Map<String, List<String>> changeDirect(String bidCaseId, List<String> addIn, List<String> removeIn, String reason,
                                                  SysUser me, Actor actor, BoardUiIds.Ui ui) {
        ChangePlan plan = planChange(bidCaseId, addIn, removeIn, me, false);
        if (PrepService.CANCELLED.equals(prepMapper.selectStateForUpdate(bidCaseId))) {
            throw coded(409, "PREP_CANCELLED", "중단된 건이라 담당자를 바꿀 수 없습니다.");
        }
        String d = me.getEmpNo();
        String now = Times.nowIso();
        if (mapper.bumpVersionDirect(bidCaseId, plan.getGroupVer(), plan.getStaleReqId(), d, now) != 1) {
            throw groupVerChanged();
        }
        int verified = actor != null && actor.isVerified() ? 1 : 0;
        for (String e : plan.getRemove()) {
            if (mapper.updateRelease(bidCaseId, e, d, now) != 1) {
                throw groupVerChanged();
            }
            mapper.insertLog(bidCaseId, ACTION_RELEASE, e, null, reason, d, verified, now);
        }
        for (String e : plan.getAdd()) {
            if (mapper.updateReactivate(bidCaseId, e, d, now) == 0) {
                mapper.insertAssignment(bidCaseId, e, d, now);
            }
            mapper.insertLog(bidCaseId, ACTION_ADD, e, null, reason, d, verified, now);
        }
        handoverMaterials(bidCaseId, plan.getRemove(), plan.getAdd(), null, d, verified, now);
        taskSync.onTeamChanged(bidCaseId, ProposalTeamTaskSync.SALES_TEAM, plan.getRemove(), plan.getAdd(), actor, ui);
        cancelPendingSubmit(bidCaseId, me, actor, ui);
        List<String> remaining = new ArrayList<>();
        for (BidAssigneeView v : mapper.selectActiveAssignees(bidCaseId)) {
            remaining.add(v.getEmpNo());
        }
        Map<String, List<String>> out = new LinkedHashMap<>();
        out.put("added", plan.getAdd());
        out.put("removed", plan.getRemove());
        out.put("remaining", remaining);
        return out;
    }

    /** 신청 요청 행을 만든 뒤 호출 — 입찰 건당 진행 중 신청 1건(낙관적). 0행이면 409 이고 호출한 트랜잭션이 롤백된다. */
    @Transactional
    public void claimPending(ChangePlan plan, Long reqId) {
        if (mapper.claimPending(plan.getBidCaseId(), plan.getGroupVer(), reqId, plan.getStaleReqId()) != 1) {
            throw changePending();
        }
    }

    /** 취소된 변경 신청이 잡고 있던 선점을 푼다. 다른 요청이 선점 중이면 아무것도 바꾸지 않는다(0행). */
    @Transactional
    public void releasePending(ApprovalRequest r) {
        String bid = readPayload(r.getPayload()).path("bid_case_id").asText("");
        if (!bid.isEmpty()) {
            mapper.releasePending(bid, r.getReqId());
        }
    }

    /**
     * 최종 승인 후처리(같은 트랜잭션 — 예외를 던지면 승인까지 되돌아간다). 반환값은 결재 요청의 결과 메모다.
     * 첫 문장(bumpVersion)이 GROUP_VER·선점 확인과 잠금을 겸한다.
     */
    @Transactional
    public String applyChange(ApprovalRequest r, SysUser decider, Actor actor, BoardUiIds.Ui ui) {
        JsonNode p = readPayload(r.getPayload());
        String bid = p.path("bid_case_id").asText("");
        int ver = p.path("group_ver").asInt(-1);
        List<String> add = textList(p.path("add_emp_nos"));
        List<String> remove = textList(p.path("remove_emp_nos"));
        String reason = p.path("reason").asText("");
        if (reason.isEmpty() || reason.length() > 200) {
            reason = null;
        }
        // N1(security 11-11): 첫 문장 — 사전준비 행을 FOR UPDATE 로 읽는다. 중단(CANCELLED)된 건의 담당자 변경은 승인째 되돌린다(중단과 동시 승인 경합 차단:
        // 중단의 상태 전이가 같은 행을 잠그므로 어느 쪽이 먼저든 여기서 최신 상태를 본다). 사전준비 행이 없는 옛 건(null)은 그대로 진행한다.
        if (!bid.isEmpty() && PrepService.CANCELLED.equals(prepMapper.selectStateForUpdate(bid))) {
            throw coded(409, "PREP_CANCELLED", "중단된 건이라 담당자 변경을 승인할 수 없습니다. 반려하거나 취소하세요.");
        }
        String d = decider.getEmpNo();
        String dRole = roleOf(decider);
        if ((!LEAD_ROLE.equals(dRole) && !HEAD_ROLE.equals(dRole)) || add.contains(d) || remove.contains(d)) {
            throw new ApiException(403, "이 담당자 변경을 승인할 수 없습니다.");   // 승인자=수혜자 방어(security 26)
        }
        String now = Times.nowIso();
        if (bid.isEmpty() || ver < 1 || mapper.bumpVersion(bid, ver, r.getReqId(), d, now) != 1) {
            throw groupVerChanged();
        }
        // bumpVersion(MyBatis 쓰기)이 1차 캐시를 비웠으므로 아래 읽기는 최신이다.
        Set<String> active = new LinkedHashSet<>();
        for (BidAssigneeView v : mapper.selectActiveAssignees(bid)) {
            active.add(v.getEmpNo());
        }
        if (active.contains(d)) {
            throw new ApiException(403, "이 담당자 변경을 승인할 수 없습니다.");
        }
        for (String e : remove) {
            if (!active.contains(e)) {
                throw groupVerChanged();
            }
        }
        SysUser requester = users.selectByEmpNo(r.getRequesterEmpNo());
        boolean leadInvolved = requester == null || LEAD_ROLE.equals(roleOf(requester));   // 알 수 없으면 보수적으로 부장만
        for (String e : active) {   // 현 담당자(해제 대상 포함) 중 영업팀장
            SysUser u = users.selectByEmpNo(e);
            if (u != null && LEAD_ROLE.equals(roleOf(u))) {
                leadInvolved = true;
            }
        }
        for (String e : add) {
            if (active.contains(e)) {
                throw groupVerChanged();
            }
            if (LEAD_ROLE.equals(roleOf(requireAssignable(e)))) {   // 상신 뒤 비활성·역할 변경 재검사
                leadInvolved = true;
            }
        }
        if (!add.isEmpty()) {   // 승인 시점 재검사(security 11-27 하-1) — 신청 뒤 대상의 결재선이 바뀌어 다른 팀 사람이 되면 승인째 되돌린다. 오류에 사번·이름 없음
            Set<String> baseTeam = teamOfAssignees(active);
            if (baseTeam == null || !baseTeam.containsAll(add)) {
                throw coded(409, ASSIGNEE_TEAM_CHANGED, TEAM_CHANGED_MSG);
            }
        }
        if (leadInvolved && !HEAD_ROLE.equals(dRole)) {   // 팀장 관련 건은 영업부장만 승인(결재선이 어긋나도 마지막에 한 번 더 막는다)
            throw coded(409, "APPROVER_ROLE_MISMATCH",
                    "영업팀장이 관련된 담당자 변경은 영업부장만 승인할 수 있습니다. 반려하거나 취소하고 다시 신청하세요.");
        }
        checkResultSize(active.size() - remove.size() + add.size());
        if (add.isEmpty() && !hasUsableRemaining(active, remove)) {   // 자료 유무와 무관 — Q-2026-11-10-01 답 ⓐ: 이어받을 담당자가 모두 비활성이면 승인을 막는다
            throw coded(409, "NO_HANDOVER_TARGET",
                    "남는 담당자가 모두 비활성이라 승인할 수 없습니다. 반려한 뒤 신청자가 활성 담당자를 추가해 다시 신청하세요.");
        }
        int verified = actor != null && actor.isVerified() ? 1 : 0;
        for (String e : remove) {
            if (mapper.updateRelease(bid, e, d, now) != 1) {
                throw groupVerChanged();
            }
            mapper.insertLog(bid, ACTION_RELEASE, e, r.getReqId(), reason, d, verified, now);
        }
        for (String e : add) {
            if (mapper.updateReactivate(bid, e, d, now) == 0) {
                mapper.insertAssignment(bid, e, d, now);
            }
            mapper.insertLog(bid, ACTION_ADD, e, r.getReqId(), reason, d, verified, now);
        }
        handoverMaterials(bid, remove, add, r.getReqId(), d, verified, now);
        taskSync.onTeamChanged(bid, ProposalTeamTaskSync.SALES_TEAM, remove, add, actor, ui);
        cancelPendingSubmit(bid, decider, actor, ui);
        return "담당자 변경 반영: 추가 " + add.size() + "명, 해제 " + remove.size() + "명";
    }

    /**
     * 020 — 담당에서 빠지는 사람이 만들었거나 마지막으로 저장한 이사회 자료가 있으면, 새로 추가된 담당자 전원에게 인계한 사실을
     * 변경 이력(BID_ASSIGN_LOG HANDOVER: 해제된 사람→받은 사람 쌍마다 1행)과 자료 이력(BOARD_MATERIAL_LOG)에 남긴다. 자료는 입찰 건 소속이라
     * 값·버전은 그대로이고, 현재 담당자 전원이 이어서 쓴다(작성 책임자 칸 없음). 추가가 없으면 남은 담당자 중 쓸 수 있는 사람 전원이 받는 사람이다.
     * 받는 사람은 USERS ACTIVE ∧ 영업 계열이어야 한다(security P1) — 한 명도 없으면 409 NO_HANDOVER_TARGET 으로 승인째 되돌린다.
     * 배정 이력에는 자료 번호를 남기지 않는다(존재 은닉, security P2). 같은 트랜잭션이라 하나라도 실패하면 승인까지 되돌아간다.
     */
    private void handoverMaterials(String bid, List<String> remove, List<String> add, Long reqId, String decider,
                                   int verified, String now) {
        if (remove.isEmpty()) {
            return;
        }
        Map<Long, String> fromOf = new LinkedHashMap<>();   // 자료 번호 → 해제된 사람(여러 명이면 먼저 걸린 사람)
        for (String from : remove) {
            for (Long mid : materials.selectInvolvedIds(bid, from)) {   // FOR UPDATE — 같은 건의 자료 생성과 직렬화
                if (!fromOf.containsKey(mid)) {
                    fromOf.put(mid, from);
                }
            }
        }
        if (fromOf.isEmpty()) {
            return;
        }
        List<String> to = new ArrayList<>(add);   // add 는 applyChange 의 requireAssignable 이 이미 ACTIVE·영업 계열로 검사했다
        if (to.isEmpty()) {
            for (BidAssigneeView v : mapper.selectActiveAssignees(bid)) {
                SysUser u = users.selectByEmpNo(v.getEmpNo());
                boolean ok = u != null && "ACTIVE".equals(u.getStatus())
                        && (MEMBER_ROLE.equals(roleOf(u)) || LEAD_ROLE.equals(roleOf(u)));
                if (ok && !to.contains(v.getEmpNo())) {
                    to.add(v.getEmpNo());
                }
            }
        }
        if (to.isEmpty()) {
            throw coded(409, "NO_HANDOVER_TARGET",
                    "작성본을 넘겨받을 사용 중인 담당자가 없습니다. 담당자를 추가해 다시 신청하세요.");
        }
        Set<String> pairs = new LinkedHashSet<>();
        for (Map.Entry<Long, String> e : fromOf.entrySet()) {
            for (String t : to) {
                materials.insertLog(e.getKey(), "HANDOVER", null, null, null, null, null, e.getValue(), t, reqId, null,
                        decider, verified, now);
                if (pairs.add(e.getValue() + ">" + t)) {
                    mapper.insertHandoverLog(bid, t, e.getValue(), reqId, decider, verified, now);
                }
            }
        }
    }

    /** 그 입찰 건의 현재 활성 담당자 중 영업팀장이 있으면 true(자료 제출은 이 경우 영업부장 결재). */
    @Transactional(readOnly = true)
    boolean anyActiveLead(String bidCaseId) {
        for (BidAssigneeView v : mapper.selectActiveAssignees(bidCaseId)) {
            SysUser u = users.selectByEmpNo(v.getEmpNo());
            if (u != null && LEAD_ROLE.equals(roleOf(u))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 담당이 바뀐 뒤(건 행 잠금 안) — 요청자가 더는 활성 담당이 아닌 '제안서 제출 팀장 확인'(PREP_LEAD_CHECK) 대기 요청을 자동 취소한다(security M5, 사용자 12-07).
     * 잠금 순서 = 건 → 결재 행. 쪽지 없음. 이사회 자료 제출(021)은 여기서 다루지 않는다(기존과 같다).
     */
    public void cancelPendingSubmit(String bidCaseId, SysUser by, Actor actor, BoardUiIds.Ui ui) {
        submitLedger.cancelForGoneRequesters(bidCaseId, by, actor, ui);
    }

    // ── 내부 ───────────────────────────────────────────────────────────

    private static String roleOf(SysUser u) {
        return u.getRole() == null ? "" : u.getRole().trim();
    }

    private static boolean containsEmp(List<BidAssigneeView> rows, String emp) {
        for (BidAssigneeView r : rows) {
            if (r.getEmpNo().equals(emp)) {
                return true;
            }
        }
        return false;
    }

    /** 영업팀 전원(영업팀·영업팀장·영업부장). 디자이너·관리자(전산팀 등)는 403. */
    private static void requireSalesTeam(SysUser me) {
        String role = roleOf(me);
        if (!MEMBER_ROLE.equals(role) && !LEAD_ROLE.equals(role) && !HEAD_ROLE.equals(role)) {
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
    }

    /** 대표·본부장은 영업 계열이 아니어도 읽기 전용으로 본다(조직 개편 Q1). 범위는 requireInOrg 가 좁힌다. */
    private void requireSalesTeamOrExec(SysUser me) {
        if (OrgScope.isCeo(me) || (OrgScope.isExecHead(me) && org.enabled())) {   // 본부장은 켜짐일 때만(꺼짐은 옛 규칙 = 403)
            return;
        }
        requireSalesTeam(me);
    }

    private void requireInOrg(SysUser me, String bid, OrgScope.Reach r) {
        Boolean w = watch.decide(me.getEmpNo(), bid);   // 140 C2(security F5) — 관심 건은 ♥ 주인·활성 담당만(대표·전체 범위보다 먼저), 밖은 404
        if (w != null) {
            if (!w.booleanValue()) {
                throw ApiException.notFound("bid case not found");
            }
            return;
        }
        if (r.all() || r.deptCds == null || isActiveAssignee(bid, me.getEmpNo())) {
            return;
        }
        if (!inReachCase(bid, r)) {
            throw ApiException.notFound("bid case not found");
        }
    }

    private void requireBidCase(String bidCaseId) {
        if (bidCaseId == null || bidCaseId.isEmpty() || mapper.countBidCase(bidCaseId) == 0) {
            throw ApiException.notFound("bid case not found");   // BidCaseQueryService 와 같은 문구
        }
    }

    /** 사번 형식·중복·인원 수·ACTIVE·역할을 검사한다. 사번 값은 오류 문구에 싣지 않는다. */
    List<String> validateTargets(List<String> empNos) {
        if (empNos == null || empNos.size() < MIN_ASSIGNEES || empNos.size() > MAX_ASSIGNEES) {
            throw new ApiException(400, "담당자는 " + MIN_ASSIGNEES + "명 이상 " + MAX_ASSIGNEES + "명 이하로 지정하세요.");
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : empNos) {
            String e = raw == null ? null : raw.trim();
            if (!MenuPerms.isEmpNo(e)) {
                throw new ApiException(400, "사번(숫자 7자리) 형식이 아닌 값이 있습니다.");
            }
            if (!seen.add(e)) {
                throw new ApiException(400, "같은 사번이 중복되어 있습니다.");
            }
        }
        for (String e : seen) {
            requireAssignable(e);
        }
        return new ArrayList<>(seen);
    }

    /** 담당자가 될 수 있는 사용자(ACTIVE, 영업팀·영업팀장 — 영업부장·디자이너·타 팀 불가)인지 확인하고 돌려준다. */
    SysUser requireAssignable(String e) {
        SysUser u = users.selectByEmpNo(e);
        if (u == null || !"ACTIVE".equals(u.getStatus())) {
            throw new ApiException(400, "등록되지 않았거나 사용 중이 아닌 사용자가 있습니다.");
        }
        String role = roleOf(u);
        if (HEAD_ROLE.equals(role)) {
            throw new ApiException(400, "영업부장은 담당자로 지정할 수 없습니다.");
        }
        if (!MEMBER_ROLE.equals(role) && !LEAD_ROLE.equals(role)) {
            throw new ApiException(400, "담당자는 영업팀·영업팀장 사용자만 지정할 수 있습니다.");
        }
        return u;
    }

    /** 변경 신청의 사번 목록 정리 — null 은 빈 목록, 형식·중복·개수 검사(인원 수 상한은 한 번에 10명). */
    private static List<String> normalize(List<String> in) {
        List<String> out = new ArrayList<>();
        if (in == null) {
            return out;
        }
        if (in.size() > MAX_ASSIGNEES) {
            throw new ApiException(400, "한 번에 지정할 수 있는 인원은 " + MAX_ASSIGNEES + "명까지입니다.");
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : in) {
            String e = raw == null ? null : raw.trim();
            if (!MenuPerms.isEmpNo(e)) {
                throw new ApiException(400, "사번(숫자 7자리) 형식이 아닌 값이 있습니다.");
            }
            if (!seen.add(e)) {
                throw new ApiException(400, "같은 사번이 중복되어 있습니다.");
            }
        }
        out.addAll(seen);
        return out;
    }

    /** 현재 활성 담당자에서 해제 대상을 뺀 사람 중 USERS ACTIVE ∧ 영업팀원·영업팀장이 한 명이라도 있으면 true(Q-2026-11-10-01). */
    private boolean hasUsableRemaining(Set<String> active, List<String> remove) {
        for (String e : active) {
            if (remove.contains(e)) {
                continue;
            }
            SysUser u = users.selectByEmpNo(e);
            if (u != null && "ACTIVE".equals(u.getStatus())
                    && (MEMBER_ROLE.equals(roleOf(u)) || LEAD_ROLE.equals(roleOf(u)))) {
                return true;
            }
        }
        return false;
    }

    private static void checkResultSize(int result) {
        if (result < MIN_ASSIGNEES) {
            throw coded(400, "NO_ASSIGNEE_LEFT", "변경 후 담당자가 한 명도 남지 않습니다. 담당자는 최소 1명이어야 합니다.");
        }
        if (result > MAX_ASSIGNEES) {
            throw coded(400, "TOO_MANY_ASSIGNEES", "변경 후 담당자가 " + MAX_ASSIGNEES + "명을 넘습니다.");
        }
    }

    /**
     * 결재자 해석. 상신자 결재 체인({@link ApproverRules#chain})에서 처음 만나는 <b>활성</b> 해당 역할자 →
     * 없으면 그 역할 활성이 <b>정확히 1명</b>일 때만 그 사람 → 아니면 400. 어느 경우든 상신자보다 직급이 엄격히
     * 높아야 한다({@link Ranks#mayApprove}). 시드에는 영업팀장·영업부장이 각 2명이라 체인이 없으면 정해지지 않는다.
     */
    SysUser resolveApprover(SysUser requester, boolean headApproves) {
        String role = headApproves ? HEAD_ROLE : LEAD_ROLE;
        List<SysUser> all = users.selectAll();
        Map<String, SysUser> byEmp = new HashMap<>();
        for (SysUser u : all) {
            byEmp.put(u.getEmpNo(), u);
        }
        boolean on = org.enabled();   // 켜짐이면 결재자는 상신자의 팀 단위(팀장)·부서(부장)에 들어야 한다
        SysUser found = null;
        for (SysUser u : ApproverRules.chain(requester, byEmp)) {
            if (ApproverRules.active(u) && role.equals(roleOf(u)) && (!on || fitsLine(requester, u, headApproves))) {
                found = u;
                break;
            }
        }
        if (found == null) {
            List<SysUser> same = new ArrayList<>();
            for (SysUser u : all) {
                if (ApproverRules.active(u) && role.equals(roleOf(u)) && (!on || fitsLine(requester, u, headApproves))) {
                    same.add(u);
                }
            }
            if (same.size() == 1) {
                found = same.get(0);
            }
        }
        if (found == null || !Ranks.mayApprove(requester, found) || (on && !fitsLine(requester, found, headApproves))) {
            throw coded(400, "APPROVER_NOT_RESOLVED",
                    "결재자를 정할 수 없습니다 — 시스템 관리자에게 상위 결재자 지정을 요청하세요.");
        }
        return found;
    }

    private static boolean fitsLine(SysUser req, SysUser a, boolean head) {
        return head ? ApproverRules.headOfDept(req, a) : ApproverRules.sameTeamUnit(req, a);
    }

    /**
     * 신청자와 같은 팀 영업팀장(사용자 11-23, Q-2026-11-20-01 '같은 팀 팀장만'). USERS 에 팀 칸이 없어 결재선으로 판정한다.
     * 결재선의 첫 영업팀장이 비활성·직급 불일치이거나 결재선에 영업팀장이 없으면 null(다른 팀장으로 넘기지 않음, fail-closed).
     * 신청자의 결재자가 자동(AUTO) 지정이면 null — 자동은 역할로만 다시 계산돼 팀을 보장하지 못한다(사용자 11-23 밤 ⓐ '수동 지정만 인정', security 11-23 중).
     */
    SysUser sameTeamLead(SysUser requester) {
        if (requester.getApproverManual() != 1) {
            return null;
        }
        List<SysUser> all = users.selectAll();
        Map<String, SysUser> byEmp = new HashMap<>();
        for (SysUser u : all) {
            byEmp.put(u.getEmpNo(), u);
        }
        SysUser line = ApproverRules.firstInChain(requester, byEmp, LEAD_ROLE);
        if (line != null) {
            return ApproverRules.active(line) && Ranks.mayApprove(requester, line)
                    && (!org.enabled() || ApproverRules.sameTeamUnit(requester, line)) ? line : null;
        }
        return null;   // 결재선에 영업팀장이 없으면 정하지 않는다 — 관리자가 결재자(팀장)를 지정(security 11-23 중: '유일한 활성 팀장' 대체는 다른 팀 팀장으로 넘어감)
    }

    /** 결재선 기준 소속 영업팀장 — 구조만 본다(활성·직급 무관: 열람 묶음 판정이지 결재 권한이 아님). 결재자가 자동(AUTO) 지정이면 null(sameTeamLead 와 같은 이유). */
    static SysUser structuralLead(SysUser u, Map<String, SysUser> byEmp) {
        if (u.getApproverManual() != 1) {
            return null;
        }
        return ApproverRules.firstInChain(u, byEmp, LEAD_ROLE);
    }

    static final String ASSIGNEE_OTHER_TEAM = "ASSIGNEE_OTHER_TEAM";
    static final String TEAM_NOT_RESOLVED = "TEAM_NOT_RESOLVED";
    static final String OTHER_TEAM_MSG = "다른 팀 직원이나 소속 팀(상위 결재자 팀장)이 정해지지 않은 직원은 담당자로 지정할 수 없습니다. 그 직원이 오른쪽 위 '설정'에서 결재선을 지정하면 고를 수 있습니다.";
    static final String TEAM_NOT_RESOLVED_MSG = "이 건이 어느 팀 건인지 정할 수 없어 담당자를 지정하지 못했습니다. 화면 오른쪽 위 '설정'에서 결재선(상위 결재자)을 지정한 뒤 다시 해 주세요.";
    static final String ASSIGNEE_TEAM_CHANGED = "ASSIGNEE_TEAM_CHANGED";
    static final String TEAM_CHANGED_MSG = "신청 뒤 담당자의 소속 팀이 바뀌어 승인할 수 없습니다. 반려하거나 취소하고 다시 신청하세요.";

    /** 사전준비 시작의 기준 팀 = 확정자의 팀(시작하는 사람은 확정자 본인 또는 그 같은 팀 팀장이라 팀이 같다, 사용자 11-27). 못 정하면 null. */
    Set<String> teamOfConfirmer(String confirmerEmpNo) {
        SysUser u = confirmerEmpNo == null ? null : users.selectByEmpNo(confirmerEmpNo);
        return u == null ? null : salesTeamEmpNos(u);
    }

    /** 담당자 변경의 기준 팀 = 지금 활성 담당들의 팀을 합친 것(건은 담당자의 팀 — 기존 혼합 건도 새 팀은 못 끌어들인다). 한 명도 못 정하면 null. */
    Set<String> teamOfAssignees(java.util.Collection<String> empNos) {
        OrgScope.Ctx ctx = org.ctx();
        Map<String, SysUser> byEmp = ctx.byEmp;
        Set<String> out = null;
        for (String e : empNos) {
            SysUser u = byEmp.get(e);
            Set<String> t = u == null ? null : OrgScope.team(u, ctx);
            if (t != null) {
                if (out == null) {
                    out = new HashSet<>();
                }
                out.addAll(t);
            }
        }
        return out;
    }

    /**
     * 다른 팀 담당 지정 금지(사용자 11-27 '다른 팀 사람을 담당자로 지정하는 건 막아'). 기준 팀을 못 정하면 409 TEAM_NOT_RESOLVED,
     * 기준 팀 밖(팀 미지정 포함)이 하나라도 있으면 400 ASSIGNEE_OTHER_TEAM. 오류에 사번·이름·인원을 싣지 않는다.
     */
    void requireSameTeam(Set<String> base, java.util.Collection<String> targets) {
        if (base == null || base.isEmpty()) {
            throw coded(409, TEAM_NOT_RESOLVED, TEAM_NOT_RESOLVED_MSG);
        }
        for (String e : targets) {
            if (!base.contains(e)) {
                throw coded(400, ASSIGNEE_OTHER_TEAM, OTHER_TEAM_MSG);
            }
        }
    }

    /** 인계 행 공개용 — 사전준비 행이 있으면 leadsCaseTeam, 옛 직접 배정 건이면 활성 담당의 팀. */
    boolean leadsCaseOrAssignTeam(SysUser me, String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : prepMapper.selectPrep(bidCaseId);
        return p != null ? leadsCaseTeam(me, p) : activeInTeam(bidCaseId, me);
    }

    /**
     * 184 — 이력(끝난 목표 건) 읽기 전용 열람. 목표 건 ∧ 끝난 종류(CaseHistoryService.endedStatus — 협약 완료·탈락·중단·협약 무산,
     * 개설 전이라도 [제안 준비 중단](CANCEL)으로 닫은 건은 중단, 확정만 되돌린 UNCONFIRM 은 제외) ∧ 활성 영업팀·영업팀장 ∧
     * 조직 범위 안(inReach — 깨짐은 닫힘) ∧ (영업팀장 + 조직 켜짐 = 자기 부서 끝난 건 전부 / 그 밖 = 같은 팀, caseInSet — 팀을 못 정하면 false).
     * 조직 꺼짐에서는 영업팀장도 같은 팀 판정으로 내려간다(security S1 — 꺼짐은 부서 제한이 없어 모든 팀장이 전사 건을 읽게 되므로).
     * 근거 docs/화면규칙/제안 준비이력.md 16·17·18행, 기관 상세 18행. 읽기 판정 전용 — 쓰기·결재 판정에 쓰지 말 것. ⚠️ X-Emp-No 자기신고 위의 업무 규칙.
     */
    public boolean historyReadable(SysUser me, BidPrep p) {
        return historyReadable(me, p, null);
    }

    /** hp = 목록 한 번 동안 미리 읽은 입력(null 이면 건마다 읽는다). 판정 규칙은 이 함수 하나 — hp 는 입력만 바꾼다(184 ①). */
    public boolean historyReadable(SysUser me, BidPrep p, HistoryProbe hp) {
        if (me == null || p == null || !WatchGate.isGoal(p) || !ApproverRules.active(me)) {
            return false;
        }
        if (hp != null && !hp.isFor(me)) {
            hp = null;   // 다른 사람 꾸러미는 쓰지 않는다 — 처음부터 읽는다(넓히지 않게)
        }
        String r = roleOf(me);
        boolean lead = LEAD_ROLE.equals(r);
        if (!lead && !MEMBER_ROLE.equals(r)) {
            return false;
        }
        if (!endedGoal(p, hp)) {
            return false;
        }
        OrgScope.Reach rc = hp != null ? hp.reach(me) : org.reach(me);
        if (!inReach(p, rc, hp != null ? hp.caseDepts : null)) {
            return false;
        }
        if (lead && rc != null && rc.deptCds != null) {
            return true;   // 조직 켜짐 영업팀장 = 자기 부서 끝난 건 전부(규칙 17행)
        }
        Set<String> team = hp != null ? hp.team(me) : salesTeamEmpNos(me);
        return team != null && caseInSet(p, team);
    }

    /** 목표 건이 끝난 종류인가(CaseHistoryService.endedStatus ≠ null) — historyReadable 과 ProposalAccess.historyAssignee 가 같이 쓴다(한 자리). */
    public boolean endedGoal(BidPrep p) {
        return endedGoal(p, null);
    }

    boolean endedGoal(BidPrep p, HistoryProbe hp) {
        if (p == null || !WatchGate.isGoal(p)) {
            return false;
        }
        Map<String, String> marks;
        if (hp != null) {
            marks = hp.marksOf(p.getBidCaseId());
        } else {
            marks = new HashMap<String, String>();
            for (com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck c : prepMapper.selectStageMarksOf(p.getBidCaseId())) {
                marks.put(c.getColCd(), c.getMarkCd());
            }
        }
        String lastCancel = null;
        if (PrepService.CANCELLED.equals(p.getStateCd()) && p.getOpenedAt() == null) {   // 개설 전 종료 — CANCEL(중단)인지 UNCONFIRM(확정 취소)인지 마지막 종료 사건으로 가른다
            for (com.kbstar.kgi.ggreport.web.domain.BidPrepLogView l : prepMapper.selectLog(p.getBidCaseId())) {
                if ("CANCELLED".equals(l.getToState())) {
                    lastCancel = l.getEventCd();
                }
            }
        }
        return CaseHistoryService.endedStatus(p.getStateCd(), p.getOpenedAt(), marks, lastCancel) != null;
    }

    /**
     * 184 ① — 목록 한 번(요청 하나·사람 하나) 동안 historyReadable 입력을 한 번만 읽는 꾸러미. 필드·캐시에 두지 말 것.
     * marks = 끝남 판정 칸 현재 값(selectStageMarks 1회 — selectStageMarksOf 와 같은 칸·같은 최신 조건, 호출한 쪽이 이미 읽었으면 그 맵),
     * reach·caseDepts = 호출한 쪽이 이미 계산한 값, team = 처음 필요할 때 1회.
     */
    public static final class HistoryProbe {
        private final BidAssignmentService svc;
        private final String empNo;
        private final OrgScope.Reach reach;
        final Map<String, String> caseDepts;
        private Map<String, Map<String, String>> marks;
        private Set<String> team;
        private boolean teamDone;

        private HistoryProbe(BidAssignmentService svc, SysUser me, OrgScope.Reach reach, Map<String, String> caseDepts,
                             Map<String, Map<String, com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck>> pre) {
            this.svc = svc;
            this.empNo = me == null ? null : me.getEmpNo();
            this.reach = reach;
            this.caseDepts = caseDepts;
            if (pre != null) {
                Map<String, Map<String, String>> m = new HashMap<String, Map<String, String>>();
                for (Map.Entry<String, Map<String, com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck>> e : pre.entrySet()) {
                    Map<String, String> x = new HashMap<String, String>();
                    for (Map.Entry<String, com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck> c : e.getValue().entrySet()) {
                        x.put(c.getKey(), c.getValue().getMarkCd());
                    }
                    m.put(e.getKey(), x);
                }
                this.marks = m;
            }
        }

        boolean isFor(SysUser me) {
            return me != null && empNo != null && empNo.equals(me.getEmpNo());
        }

        Map<String, String> marksOf(String bid) {
            if (marks == null) {
                Map<String, Map<String, String>> m = new HashMap<String, Map<String, String>>();
                for (com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck c : svc.prepMapper.selectStageMarks()) {
                    Map<String, String> x = m.get(c.getBidCaseId());
                    if (x == null) {
                        x = new HashMap<String, String>();
                        m.put(c.getBidCaseId(), x);
                    }
                    x.put(c.getColCd(), c.getMarkCd());
                }
                marks = m;
            }
            Map<String, String> x = marks.get(bid);
            return x == null ? new HashMap<String, String>() : x;
        }

        OrgScope.Reach reach(SysUser me) {
            return reach != null ? reach : svc.org.reach(me);
        }

        Set<String> team(SysUser me) {
            if (!teamDone) {
                team = svc.salesTeamEmpNos(me);
                teamDone = true;
            }
            return team;
        }
    }

    /** 목록 한 번용 꾸러미 — reach·caseDepts 는 그 목록이 이미 계산한 값을 넘긴다(null 이면 꾸러미가 처음 필요할 때 읽는다). */
    public HistoryProbe historyProbe(SysUser me, OrgScope.Reach reach, Map<String, String> caseDepts) {
        return new HistoryProbe(this, me, reach, caseDepts, null);
    }

    /** 위와 같되, 호출한 목록이 이미 읽은 단계 체크 맵(건 → 칸 → 체크)을 넘겨 전체 표 읽기를 한 번 더 하지 않는다. */
    public HistoryProbe historyProbe(SysUser me, OrgScope.Reach reach, Map<String, String> caseDepts,
                                     Map<String, Map<String, com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck>> stageMarks) {
        return new HistoryProbe(this, me, reach, caseDepts, stageMarks);
    }

    /** 184-2 — 건 번호로 historyReadable(이사회 자료처럼 사전준비 행을 따로 읽지 않는 경로). 번호가 이상하거나 행이 없으면 false. */
    public boolean historyReadableCase(SysUser me, String bidCaseId) {
        if (bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64) {
            return false;
        }
        BidPrep p = prepMapper.selectPrep(bidCaseId);
        return p != null && historyReadable(me, p);
    }

    /**
     * 그 사전준비 건이 영업팀장 me 의 팀 건인가 — 열람 판정 전용(쓰기·결재 권한 아님, 사용자 11-27 '팀장은 본인 팀의 모든 건',
     * '다른 팀 사람을 담당자로 지정했다면 다른 팀에서만'). 건의 팀 = 담당자의 팀. 팀 = {@link #salesTeamEmpNos}(결재선 구조 — /prep-board team 과 같은 함수).
     * 진행 중 = 활성 담당 / 확정됨·시작 전 확정 취소 = 확정자 / 개설 대기 = 확정자·개설 신청자(승인자 = 신청자의 같은 팀 팀장이라 승인 판단 열람 유지, 11-11)
     * / 시작 뒤 중단 = 옛 담당. 모르는 상태·영업팀장 아님은 false. 결재자가 자동 지정인 팀원은 어느 팀장의 팀에도 들지 않는다(fail-closed, 부장은 본다).
     * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지 아님).
     */
    boolean leadsCaseTeam(SysUser me, BidPrep p) {
        if (me == null || p == null || !LEAD_ROLE.equals(roleOf(me))) {
            return false;
        }
        Set<String> team = salesTeamEmpNos(me);
        return team != null && caseInSet(p, team);
    }

    /**
     * 사전준비 건이 사번 묶음 team 의 건인가 — leadsCaseTeam 의 몸통(팀·부서 사람 묶음 어느 쪽에나 쓴다).
     * CANCELLED·개설 뒤 분기만 묶음 단위 count 1회(L7).
     */
    boolean caseInSet(BidPrep p, Set<String> team) {
        if (p == null || team == null) {
            return false;
        }
        String st = p.getStateCd();
        String bid = p.getBidCaseId();
        if (PrepService.CONFIRMED.equals(st)) {
            return p.getConfirmedBy() != null && team.contains(p.getConfirmedBy());
        }
        if (PrepService.OPEN_PENDING.equals(st)) {
            if (p.getConfirmedBy() != null && team.contains(p.getConfirmedBy())) {
                return true;
            }
            ApprovalRequest r = p.getOpenReqId() == null ? null : requests.selectById(p.getOpenReqId());
            return r != null && r.getRequesterEmpNo() != null && team.contains(r.getRequesterEmpNo());
        }
        if (PrepService.CANCELLED.equals(st)) {
            if (p.getOpenedAt() == null) {
                return beforeOpenInSet(p, team);
            }
            return org.countEverAssignedAny(bid, team) > 0;   // 묶음 단위 1회 질의(옛 담당이 한 명이라도 묶음에 있는가)
        }
        if (PrepService.TASK_STATES.contains(st)) {
            return activeInTeam(bid, team);
        }
        return false;
    }

    /** 184 S8 — 개설 전에 닫은 건(CANCELLED·OPENED_AT 없음)의 팀 = 확정자. caseInSet 과 CaseHistoryService.visible 이 같이 쓴다(한 자리). 옛 배정 행은 보지 않는다. */
    static boolean beforeOpenInSet(BidPrep p, Set<String> team) {
        return p != null && team != null && p.getConfirmedBy() != null && team.contains(p.getConfirmedBy());
    }

    /**
     * 사전준비 건이 r 의 부서 안인가(Q3·Q6). r==null(목·옛)·deptCds==null(꺼짐·대표) = true.
     * 건 부서 기록(BID_CASE_DEPT)이 우선이고, 기록이 없을 때만 부서 사람 기준으로 대체한다(이행 전 건).
     * caseDepts 가 null 이면 건마다 조회한다(목록은 한 번 읽은 맵을 넘긴다).
     */
    boolean inReach(BidPrep p, OrgScope.Reach r, Map<String, String> caseDepts) {
        if (p != null && !WatchGate.isGoal(p)) {
            return false;   // 140 C2 — 관심 건은 부서 범위에 들지 않는다(꺼짐·대표 포함). ♥ 주인·담당 본인은 WatchGate 로 따로 본다
        }
        if (r == null || r.deptCds == null) {
            return true;
        }
        String d = caseDepts != null ? caseDepts.get(p.getBidCaseId()) : org.caseDept(p.getBidCaseId());
        if (d != null) {
            return r.deptCds.contains(d);
        }
        return r.deptPeople != null && !r.deptPeople.isEmpty() && caseInSet(p, r.deptPeople);
    }

    boolean inReach(BidPrep p, OrgScope.Reach r) {
        return inReach(p, r, null);
    }

    /** 입찰 건 번호로 판정(사전준비 행이 없을 수 있음 — 이사회 자료·회의록·디자인 검토). */
    public boolean inReachCase(String bid, OrgScope.Reach r) {
        if (bid != null && !bid.isEmpty() && bid.length() <= 64 && !WatchGate.isGoal(prepMapper.selectPrep(bid))) {
            return false;   // 140 C2 — 관심 건은 부서 범위에 들지 않는다(꺼짐·대표 포함). 본인·담당자는 WatchGate 로 따로 본다
        }
        if (r == null || r.deptCds == null) {
            return true;
        }
        if (bid == null || bid.isEmpty() || bid.length() > 64) {
            return false;
        }
        String d = org.caseDept(bid);
        if (d != null) {
            return r.deptCds.contains(d);
        }
        if (r.deptPeople == null || r.deptPeople.isEmpty()) {
            return false;
        }
        BidPrep p = prepMapper.selectPrep(bid);
        if (p != null) {
            return caseInSet(p, r.deptPeople);
        }
        return activeInTeam(bid, r.deptPeople) || org.countEverAssignedAny(bid, r.deptPeople) > 0;
    }

    /** 부장·본부장·대표의 건 단위 읽기(읽기 전용 — 쓰기·결재 판정에 쓰지 말 것). */
    public boolean reachesCase(SysUser me, String bid) {
        if (watch.decide(me.getEmpNo(), bid) != null) {
            return false;   // 140 C2 — 관심 건은 대표·부장·본부장 범위 읽기에서 빠진다(본인·담당자는 WatchGate 가 따로 통과시킨다)
        }
        OrgScope.Reach r = org.reach(me);
        return r.all() || (r.headLike() && inReachCase(bid, r));
    }

    /**
     * 그 입찰 건의 자기 팀 영업팀장인가 — 이사회 자료 읽기·회의록 기본 열람·디자인 검토·영업 작업 1차 결재용(사용자 11-27).
     * 활성 담당이 있으면 그 담당의 팀, 모두 풀렸으면(끝난 건) 배정 이력 전체의 팀. 사전준비 행 유무와 무관.
     * 팀은 지금의 결재선 구조로 계산한다(당시 팀 기록 없음). 영업팀장 아님·팀 미정·건 없음은 false.
     */
    boolean leadsAssignedTeam(SysUser me, String bidCaseId) {
        if (me == null || !LEAD_ROLE.equals(roleOf(me)) || bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64) {
            return false;
        }
        Set<String> team = salesTeamEmpNos(me);
        if (team == null) {
            return false;
        }
        List<BidAssigneeView> act = mapper.selectActiveAssignees(bidCaseId);
        if (!act.isEmpty()) {
            for (BidAssigneeView v : act) {
                if (team.contains(v.getEmpNo())) {
                    return true;
                }
            }
            return false;
        }
        for (String e : team) {
            if (prepMapper.countEverAssigned(bidCaseId, e) > 0) {
                return true;
            }
        }
        return false;
    }

    /** 담당자(영업팀원·영업팀장)의 자기 팀 영업팀장 사번 — 영업 작업 1차 결재용. 건 번호가 없는 작업은 '담당자의 sameTeamLead'. 못 정하면 null(fail-closed). */
    SysUser teamLeadOfEmp(String empNo) {
        SysUser u = empNo == null ? null : users.selectByEmpNo(empNo);
        if (u == null) {
            return null;
        }
        if (LEAD_ROLE.equals(roleOf(u))) {
            return ApproverRules.active(u) ? u : null;
        }
        return sameTeamLead(u);
    }

    /** 이사회 자료 같은 팀 열람(11-27) — 그 건의 활성 담당 중 한 명이라도 me 의 팀에 드는가. 팀을 못 정하면 false(넓히지 않음). */
    boolean activeInTeam(String bidCaseId, SysUser me) {
        Set<String> team = me == null ? null : salesTeamEmpNos(me);
        return team != null && activeInTeam(bidCaseId, team);
    }

    private boolean activeInTeam(String bidCaseId, Set<String> team) {
        if (bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64) {
            return false;
        }
        for (BidAssigneeView v : mapper.selectActiveAssignees(bidCaseId)) {
            if (team.contains(v.getEmpNo())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 대시보드 '팀 작업'(NEXT 102 scope=team)의 팀 사번. 영업팀장 = 나 + 구조상 팀장이 나인 영업팀원.
     * 영업팀원 = 내 구조상 팀장 + 그 팀장 아래 영업팀원 + 나. 팀장을 못 정하거나 영업팀·영업팀장이 아니면 null(호출한 쪽이 '나 혼자'로 좁힌다 — 넓히지 않음).
     * 비활성 사용자도 담는다 — 옛 담당의 건도 팀 건으로 본다. 단 영업팀원의 구조상 팀장이 비활성이면 null(그 팀원의 팀을 정하지 않는다 — 현직 팀장 묶음에는 안 들어간다).
     */
    Set<String> salesTeamEmpNos(SysUser me) {
        String r = roleOf(me);
        if (!LEAD_ROLE.equals(r) && !MEMBER_ROLE.equals(r)) {
            return null;
        }
        return OrgScope.team(me, org.ctx());   // 꺼짐 = 결재선 구조(legacyTeam), 켜짐 = 같은 영업 팀 단위
    }

    /**
     * 사용자 12-22 — 목표 건 담당자 변경을 결재 없이 바로 하는 '같은 팀' 판정. 요청자 팀(OrgScope.team: 꺼짐=결재선 구조, 켜짐=같은 영업 팀 단위)을
     * 정할 수 있고 지금 활성 담당 전원·더할 사람 전원이 그 안이면 그 팀, 아니면 null(→ 결재형). 뺄 사람은 planChange 가 '지금 담당'으로 막는다.
     * 쓰기 없음, 넓히지 않음. 사번 형식 오류는 여기서 판정하지 않고(null) 결재형 경로의 기존 400 에 맡긴다.
     */
    Set<String> teamDirectScope(SysUser me, String bidCaseId, List<String> addIn) {
        Set<String> t = me == null ? null : salesTeamEmpNos(me);
        if (t == null || !t.contains(me.getEmpNo())) {
            return null;
        }
        List<String> cur = activeEmpNos(bidCaseId);
        if (cur.isEmpty() || !t.containsAll(cur)) {
            return null;
        }
        if (lineChangedSince(me, cur, bidCaseId)) {
            return null;   // NEXT 232 j — 마지막 담당 변경 뒤 결재선·역할·소속이 바뀐 사람이 끼면 종전 결재형
        }
        try {
            return t.containsAll(normalize(addIn)) ? t : null;
        } catch (ApiException e) {
            return null;
        }
    }

    /** viewer 용 — 더할 사람은 후보(=내 팀)에서만 고르므로 담당 전원 기준으로 미리 정해진다. */
    boolean teamDirect(SysUser me, String bidCaseId) {
        return teamDirectScope(me, bidCaseId, null) != null;
    }

    /** 팀을 정하는 기록(결재선·결재 방식·자동 해제·역할·소속 단위) — PERM_CHANGE_LOG ITEM 값. */
    static final List<String> LINE_ITEMS = Arrays.asList(
            "user:APPROVER", "user:APPROVER_MODE", "user:APPROVER_RELEASED", "user:ROLE", "user:ORG_UNIT");

    /**
     * 이 건의 마지막 담당 변경(BID_ASSIGN_CASE.UPDATED_AT) 이후, 요청자·지금 담당자와 (영업팀원이면) 그 결재 체인의 첫 영업팀장까지의
     * 결재선·역할·소속이 바뀌었는가. 기준 시각을 못 읽거나 파싱·조회가 실패하면 true(fail-closed → 결재형). 쓰기 없음.
     * 기준 시각은 Java 에서 UTC iso 로 정규화해 비교한다(PERM_CHANGE_LOG 는 Times.nowIso 로만 쓴다).
     */
    boolean lineChangedSince(SysUser me, List<String> cur, String bidCaseId) {
        BidAssignCase head = mapper.selectCase(bidCaseId);
        String raw = head == null ? null : head.getUpdatedAt();
        if (raw == null) {
            return true;
        }
        String since;
        try {
            since = Times.iso(OffsetDateTime.parse(raw).toInstant());
        } catch (RuntimeException e) {
            return true;
        }
        try {
            Map<String, SysUser> byEmp = org.ctx().byEmp;
            Set<String> who = new LinkedHashSet<>();
            who.add(me.getEmpNo());
            who.addAll(cur);
            for (String e : new ArrayList<>(who)) {
                SysUser u = byEmp.get(e);
                if (u == null || !MEMBER_ROLE.equals(roleOf(u))) {
                    continue;   // 영업팀장의 팀은 자기 자신이 기준 — 체인을 볼 필요 없음
                }
                for (SysUser s : ApproverRules.chain(u, byEmp)) {
                    who.add(s.getEmpNo());
                    if (LEAD_ROLE.equals(roleOf(s))) {
                        break;
                    }
                }
            }
            return changeLog.countSince(who, LINE_ITEMS, since) > 0;
        } catch (RuntimeException e) {
            LOG.warn("결재선 변경 기록 확인 실패 — 결재형으로 처리 ({})", e.getClass().getSimpleName());
            return true;
        }
    }

    /** 그 팀의 활성 영업팀장 사번(쪽지용 — 응답에 싣지 않음). */
    List<String> activeLeadsOf(Set<String> team) {
        List<String> out = new ArrayList<>();
        for (String e : team) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null && ApproverRules.active(u) && LEAD_ROLE.equals(roleOf(u))) {
                out.add(e);
            }
        }
        return out;
    }

    /** 꺼짐(ENFORCE 0)의 옛 팀 판정 — 결재선 구조. OrgScope.team 이 꺼짐일 때 부른다. 사람 목록을 한 번 읽고 여러 사람의 팀을 셀 때도 쓴다. */
    static Set<String> legacyTeam(SysUser me, List<SysUser> all, Map<String, SysUser> byEmp) {
        String r = roleOf(me);
        if (!LEAD_ROLE.equals(r) && !MEMBER_ROLE.equals(r)) {
            return null;
        }
        String leadEmp;
        if (LEAD_ROLE.equals(r)) {
            leadEmp = me.getEmpNo();
        } else {
            SysUser l = structuralLead(me, byEmp);
            if (l != null && !ApproverRules.active(l)) {
                l = null;   // 내 팀장이 비활성이면 팀을 정하지 않는다 — 퇴직·잠금 팀장 칸에 옛 팀원이 남아 팀 묶음을 넓히는 것을 막음(security 11-24)
            }
            leadEmp = l == null ? null : l.getEmpNo();
        }
        if (leadEmp == null) {
            return null;
        }
        Set<String> out = new HashSet<>();
        out.add(leadEmp);
        out.add(me.getEmpNo());
        for (SysUser u : all) {
            if (!MEMBER_ROLE.equals(roleOf(u))) {
                continue;
            }
            SysUser l = structuralLead(u, byEmp);
            if (l != null && leadEmp.equals(l.getEmpNo())) {
                out.add(u.getEmpNo());
            }
        }
        return out;
    }

    /** 진행 중인 변경 신청(없거나 끝났으면 null) — {@code PENDING_REQ_ID} 가 가리키는 요청이 PENDING 일 때만. */
    private Map<String, Object> pendingChange(BidAssignCase head) {
        if (head == null || head.getPendingReqId() == null) {
            return null;
        }
        ApprovalRequest r = requests.selectById(head.getPendingReqId());
        if (r == null || !"PENDING".equals(r.getStatus())) {
            return null;
        }
        JsonNode p = readPayload(r.getPayload());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("req_id", r.getReqId());
        m.put("add_emp_nos", textList(p.path("add_emp_nos")));
        m.put("remove_emp_nos", textList(p.path("remove_emp_nos")));
        m.put("add_people", people(textList(p.path("add_emp_nos"))));
        m.put("remove_people", people(textList(p.path("remove_emp_nos"))));
        m.put("requested_by", r.getRequesterEmpNo());
        SysUser requester = users.selectByEmpNo(r.getRequesterEmpNo());
        m.put("requested_by_name", requester == null ? null : requester.getName());
        return m;
    }

    /** 사번 목록 → [{emp_no,name}]. USERS 에 없으면 name 은 null. 읽기만 한다. */
    private List<Map<String, Object>> people(List<String> empNos) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String e : empNos) {
            SysUser u = users.selectByEmpNo(e);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("emp_no", e);
            m.put("name", u == null ? null : u.getName());
            out.add(m);
        }
        return out;
    }

    private static JsonNode readPayload(String s) {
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

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }

    private static ApiException alreadyAssigned() {
        return coded(409, "ASSIGNED_ALREADY", "이미 담당자가 배정된 입찰 건입니다. 변경은 담당자 변경 신청으로 하세요.");
    }

    private static ApiException changePending() {
        return coded(409, "CHANGE_PENDING", "이 입찰 건에는 진행 중인 담당자 변경 신청이 있습니다. 끝난 뒤 다시 신청하세요.");
    }

    private static ApiException groupVerChanged() {
        return coded(409, "GROUP_VER_CHANGED",
                "담당자 구성이 신청 이후 바뀌어 승인할 수 없습니다. 반려하거나 취소하고 다시 신청하세요.");
    }

    private static List<Map<String, Object>> assigneeMaps(List<BidAssigneeView> rows) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BidAssigneeView r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("emp_no", r.getEmpNo());
            m.put("name", r.getName());
            m.put("position_title", r.getPositionTitle());
            m.put("assigned_at", r.getAssignedAt());
            out.add(m);
        }
        return out;
    }
}
