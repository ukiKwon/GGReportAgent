package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidAssigneeView;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PtOwnerIn;
import com.kbstar.kgi.ggreport.web.mapper.BidAssignmentMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PtOwnerMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 12-20 사용자 — 기관 상세 4단계 PT 의 '담당자 추가'(선택, 결재 없음, 쪽지 없음). 이 값은 주요 일정 '비고'에 보인다.
 * 바꾸는 사람 = 그 건의 활성 담당(BID_ASSIGNMENT).
 * 고를 수 있는 사람(후보) = 기존 '담당자 추가' 후보 규칙의 합집합 ∧ ACTIVE ∧ 임원 아님 ∧ 부장급 아님(ApproverRules.level &lt; 2 — 영업부장·전산 부장 모두 제외,
 *   부장은 주요 일정 '부장' 칸에 따로 보인다) ∧ '마스터' 운영 계정 아님(설정 ggreport.pt-owner.exclude-emp-nos, 기본 8203417 — 서버에 마스터 표지 칸이 없고 프런트 로그인 목록만 사번으로 묶는다).
 *   관리자 메뉴 보유 여부는 보지 않는다(12-20 밤 사용자: 전산팀원은 갈 수 있다).
 *   후보 역할이 아닌 관리자 전용 계정은 역할 때문에 빠진다(security F1):
 *   영업팀·영업팀장(BidAssignmentController 후보와 같은 역할) ∪ 전산팀·전산팀장(ItAssignService.isAssignable 과 같은 조건 — ProposalAccess.proposalMember 의 IT 분기와 동일)
 *   ∪ 디자이너(proposalMember 의 DS 분기). 기존 후보 화면이 같은 사람들에게 이미 보여 주는 범위를 넘지 않는다(전 직원 아님).
 * 순서: ① 건 행 FOR UPDATE(첫 문장) → ② 건 없음·관심 건·권한 밖 403 → ③ 화면·버튼 400 UI_ID_REQUIRED → ④ 값 400 →
 * ⑤ 409 STATE_CHANGED·CASE_CLOSED·STAGE_NON_TARGET → ⑥ 대상 400 BAD_TARGET·상한 409 TOO_MANY / 빼기 404 → ⑦ 쓰기 + 로그 + 감사(같은 트랜잭션).
 * 팀장 확인 잠금(PrepLeadLock)의 예외 — 행사 일정과 같다. 감사·로그·접근 이력에 이름을 싣지 않는다.
 * ⚠️ X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다. 이 표의 행은 어떤 열람·쓰기 권한도 주지 않는다.
 */
@Service
public class PtOwnerService {

    public static final String ACT_VIEW = "PT_OWNER_VIEW", ACT_ADD = "PT_OWNER_ADD", ACT_DEL = "PT_OWNER_DEL", ACT_SAME = "PT_OWNER_SAME";
    /** 사용자 12-20 '그 기관에 담당자로 등록된 사람'. false 로 바꾸면 행사 일정과 같은 canEdit(그 팀 영업팀장·그 부서 영업부장 포함) — 분기는 mayEdit 한 곳. */
    public static final boolean ASSIGNEE_ONLY_RULE = true;
    public static final int MAX_OWNERS = 10;
    static final String DENY = "PT 담당자는 이 건의 담당 영업만 바꿀 수 있습니다.";
    static final String TASK = EventSchedules.auditTask(EventSchedules.PT);   // EVS_PT
    private static final String BID_RE = "[A-Za-z0-9._-]{1,64}", EMP_RE = "[0-9A-Za-z]{1,7}";

    private final PrepMapper preps;
    private final PrepBoardMapper board;
    private final BidAssignmentMapper assignMapper;
    private final BidAssignmentService assignments;
    private final PtOwnerMapper mapper;
    private final SysUserMapper users;
    private final PrepAudit audit;
    private final PermissionService permissions;
    private final OrgScope org;
    /** 후보에서 뺄 운영 계정 사번 — 설정 ggreport.pt-owner.exclude-emp-nos(쉼표 구분, 기본 = 시드 '마스터' 8203417). */
    private final Set<String> excludedEmpNos;

    public PtOwnerService(PrepMapper preps, PrepBoardMapper board, BidAssignmentMapper assignMapper, BidAssignmentService assignments,
                          PtOwnerMapper mapper, SysUserMapper users, PrepAudit audit, PermissionService permissions, OrgScope org,
                          @Value("${ggreport.pt-owner.exclude-emp-nos:8203417}") String excludeEmpNos) {
        this.preps = preps; this.board = board; this.assignMapper = assignMapper; this.assignments = assignments;
        this.mapper = mapper; this.users = users; this.audit = audit; this.permissions = permissions; this.org = org;
        Set<String> ex = new HashSet<String>();
        if (excludeEmpNos != null) {
            for (String s : excludeEmpNos.split(",")) { if (!s.trim().isEmpty()) { ex.add(s.trim()); } }
        }
        this.excludedEmpNos = Collections.unmodifiableSet(ex);
    }

    /** 담당만(규칙 켜짐) — ACTIVE·임원 아님·그 건 활성 담당. */
    static boolean assigneeMay(SysUser me, Set<String> active) {
        return me != null && "ACTIVE".equals(me.getStatus()) && !OrgScope.isExecRole(me) && active.contains(me.getEmpNo());
    }

    boolean mayEdit(SysUser me, BidPrep p, Set<String> active) {
        if (ASSIGNEE_ONLY_RULE) { return assigneeMay(me, active); }
        OrgScope.Reach reach = assignments.reach(me);
        return EventSchedules.canEdit(me, reach, assignments.inReach(p, reach, null), active);
    }

    /**
     * 기관 상세가 [+ 담당자 추가]를 그릴지(can_edit_pt_owners) — 서버 쓰기 규칙과 같은 판정:
     * 목표 건 ∧ 진행 상태 ∧ 끝난 건 아님 ∧ PT 가 '대상 아님'이 아님 ∧ 바꿀 수 있는 사람.
     */
    @Transactional(readOnly = true)
    public boolean editableNow(SysUser me, BidPrep p) {
        if (me == null || p == null || !WatchGate.isGoal(p) || !PrepBoardService.CHECK_STATES.contains(p.getStateCd())) { return false; }
        String bid = p.getBidCaseId();
        if (!mayEdit(me, p, active(bid))) { return false; }
        return openProblem(bid, p.getStateCd()) == null;
    }

    /** 후보 기본 조건(순수) — 제외 사번 없이 보는 짧은 형태(단위 시험·기본값). */
    static boolean baseEligible(SysUser u, boolean orgOn) {
        return baseEligible(u, orgOn, Collections.<String>emptySet());
    }

    /**
     * 후보 기본 조건(순수) — ACTIVE ∧ 임원 아님 ∧ 부장급 아님(ApproverRules.level &lt; 2) ∧ 운영 계정(excluded) 아님
     * ∧ (영업팀·영업팀장 ∨ 전산(IT)·디자이너 배정 대상). 관리자 메뉴 여부는 보지 않는다.
     */
    static boolean baseEligible(SysUser u, boolean orgOn, Set<String> excluded) {
        if (u == null || !ApproverRules.active(u) || OrgScope.isExecRole(u)) { return false; }
        if (ApproverRules.level(u) >= 2) { return false; }   // 12-20 밤 사용자: 부장은 모두 제외(영업부장·전산 부장 — 주요 일정 '부장' 칸에 따로 표시)
        if (u.getEmpNo() != null && excluded.contains(u.getEmpNo().trim())) { return false; }   // 12-20 밤 사용자: '마스터' 운영 계정 제외
        String r = u.getRole() == null ? "" : u.getRole().trim();
        boolean sales = BidAssignmentService.MEMBER_ROLE.equals(r) || BidAssignmentService.LEAD_ROLE.equals(r);   // BidAssignmentController /assignment-candidates 와 같은 역할
        return sales || ProposalAccess.proposalMember(u, orgOn);   // 전산(ItAssignService.isAssignable 과 같은 조건)·디자이너(ProposalAssignService 후보)
    }

    /** 12-20 밤 사용자 결정 — 전산팀·전산팀장도 후보(관리자 메뉴 여부와 무관). 후보 역할이 아닌 계정(관리자 전용 등)은 baseEligible 에서 빠진다(security F1). */
    private boolean eligible(SysUser u, boolean orgOn) {
        return baseEligible(u, orgOn, excludedEmpNos);
    }

    /** GET — 담당자 추가 창용(현재 명단 + 후보). 고칠 수 있는 사람만(그 밖 403). 건이 없어도 403(존재 은닉, 행사 일정과 같다). */
    @Transactional(readOnly = true)
    public Map<String, Object> view(SysUser me, String bid) {
        BidPrep p = bid != null && bid.matches(BID_RE) ? preps.selectPrep(bid) : null;
        if (p == null || !WatchGate.isGoal(p) || !mayEdit(me, p, active(bid))) { throw new ApiException(403, DENY); }
        Map<String, Object> out = ownersView(bid);
        Set<String> have = new HashSet<String>();
        for (PrepBoardRef r : mapper.selectActiveOf(bid)) { have.add(r.getEmpNo()); }
        boolean on = org.mode() != OrgScope.Mode.OFF;
        List<SysUser> all = new ArrayList<SysUser>(users.selectAll());
        Collections.sort(all, new Comparator<SysUser>() {
            @Override public int compare(SysUser a, SysUser b) {
                String x = a.getName() == null ? "" : a.getName(), y = b.getName() == null ? "" : b.getName();
                int c = x.compareTo(y);
                return c != 0 ? c : a.getEmpNo().compareTo(b.getEmpNo());
            }
        });
        List<Map<String, Object>> cand = new ArrayList<Map<String, Object>>();
        for (SysUser u : all) {
            if (have.contains(u.getEmpNo()) || !eligible(u, on)) { continue; }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("emp_no", u.getEmpNo());
            m.put("name", u.getName());
            m.put("org_label", u.getOrgLabel());
            cand.add(m);
        }
        out.put("candidates", cand);
        out.put("max", MAX_OWNERS);
        out.put("can_edit", true);
        return out;
    }

    @Transactional
    public Map<String, Object> add(SysUser me, Actor actor, BoardUiIds.Ui ui, String bid, PtOwnerIn in) {
        String state = lockAndAuthorize(me, bid, ui);
        Set<String> want = new LinkedHashSet<String>();
        if (in == null || in.getEmpNos() == null || in.getEmpNos().isEmpty() || in.getEmpNos().size() > MAX_OWNERS) {
            throw EventSchedules.coded(400, "BAD_VALUE", "추가할 담당자를 1명 이상 " + MAX_OWNERS + "명 이하로 고르세요.");
        }
        for (String e : in.getEmpNos()) {
            String v = e == null ? "" : e.trim();
            if (!v.matches(EMP_RE)) { throw EventSchedules.coded(400, "BAD_VALUE", "담당자 값을 확인해 주세요."); }
            want.add(v);
        }
        requireOpen(bid, state);
        Set<String> have = new LinkedHashSet<String>();
        for (PrepBoardRef r : mapper.selectActiveOf(bid)) { have.add(r.getEmpNo()); }
        boolean on = org.mode() != OrgScope.Mode.OFF;
        List<String> adds = new ArrayList<String>();
        for (String e : want) {
            if (have.contains(e)) { continue; }
            if (!eligible(users.selectByEmpNo(e), on)) {
                throw EventSchedules.coded(400, "BAD_TARGET", "고를 수 없는 직원이 있습니다. 창을 다시 연 뒤 골라 주세요.");
            }
            adds.add(e);
        }
        if (have.size() + adds.size() > MAX_OWNERS) {
            throw EventSchedules.coded(409, "TOO_MANY", "PT 담당자는 한 건에 최대 " + MAX_OWNERS + "명입니다.");
        }
        String now = Times.nowIso();
        for (String e : adds) {
            if (mapper.reactivate(bid, e, me.getEmpNo(), now) == 0) { mapper.insertOwner(bid, e, me.getEmpNo(), now); }
            log(bid, ACT_ADD, e, me, actor, ui, now);
        }
        audit.record(bid, adds.isEmpty() ? ACT_SAME : ACT_ADD, "OK", state, TASK, actor, ui);
        Map<String, Object> out = ownersView(bid);
        out.put("added", adds.size());
        return out;
    }

    @Transactional
    public Map<String, Object> remove(SysUser me, Actor actor, BoardUiIds.Ui ui, String bid, PtOwnerIn in) {
        String state = lockAndAuthorize(me, bid, ui);
        String t = in == null || in.getEmpNo() == null ? "" : in.getEmpNo().trim();
        if (!t.matches(EMP_RE)) { throw EventSchedules.coded(400, "BAD_VALUE", "뺄 담당자를 확인해 주세요."); }
        requireOpen(bid, state);
        String now = Times.nowIso();
        if (mapper.deactivate(bid, t, me.getEmpNo(), now) == 0) { throw ApiException.notFound("pt owner not found"); }
        log(bid, ACT_DEL, t, me, actor, ui, now);
        audit.record(bid, ACT_DEL, "OK", state, TASK, actor, ui);
        return ownersView(bid);
    }

    // ── 내부 ──
    /** ① 건 행 잠금(첫 문장) → ② 403 → ③ 400 UI. 돌려주는 값 = 잠근 뒤 상태. */
    private String lockAndAuthorize(SysUser me, String bid, BoardUiIds.Ui ui) {
        String state = bid != null && bid.matches(BID_RE) ? preps.selectStateForUpdate(bid) : null;   // 이 트랜잭션의 첫 문장
        if (state == null) { throw new ApiException(403, DENY); }
        BidPrep p = preps.selectPrep(bid);
        if (p == null || !WatchGate.isGoal(p) || !mayEdit(me, p, active(bid))) { throw new ApiException(403, DENY); }
        if (ui == null || !ui.isValid()) {
            throw EventSchedules.coded(400, "UI_ID_REQUIRED", "화면 식별 정보(X-Screen-Id·X-Button-Id)가 필요합니다.");
        }
        return state;
    }

    /** 진행 중 건·끝나지 않음·PT 대상 — 행사 일정 저장(EventScheduleService.saveInternal)과 같은 409. */
    private void requireOpen(String bid, String state) {
        ApiException e = openProblem(bid, state);
        if (e != null) { throw e; }
    }

    /** 쓸 수 있는 건이면 null, 아니면 409. */
    private ApiException openProblem(String bid, String state) {
        if (!PrepBoardService.CHECK_STATES.contains(state)) {
            return EventSchedules.coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
        }
        Map<String, String> marks = new HashMap<String, String>();
        for (PrepBoardCheck k : preps.selectStageMarksOf(bid)) { marks.put(k.getColCd(), k.getMarkCd()); }
        if (PrepStage5.isFinal(marks)) { return EventSchedules.coded(409, "CASE_CLOSED", "끝난 건은 PT 담당자를 바꿀 수 없습니다."); }
        PrepBoardCheck pt = board.selectCurrentOne(bid, EventSchedules.PT);
        if (EventSchedules.nonTargetMark(EventSchedules.PT, pt == null ? null : pt.getMarkCd())) {
            return EventSchedules.coded(409, "STAGE_NON_TARGET", "대상 아님으로 정한 단계라 PT 담당자를 둘 수 없습니다.");
        }
        return null;
    }

    private Set<String> active(String bid) {
        Set<String> s = new HashSet<String>();
        if (bid == null || !bid.matches(BID_RE)) { return s; }
        for (BidAssigneeView a : assignMapper.selectActiveAssignees(bid)) { s.add(a.getEmpNo()); }
        return s;
    }

    private Map<String, Object> ownersView(String bid) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (PrepBoardRef r : mapper.selectActiveOf(bid)) {
            SysUser u = users.selectByEmpNo(r.getEmpNo());
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("emp_no", r.getEmpNo());
            m.put("name", r.getName());
            m.put("org_label", u == null ? null : u.getOrgLabel());
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("owners", rows);
        return out;
    }

    private void log(String bid, String action, String target, SysUser me, Actor actor, BoardUiIds.Ui ui, String now) {
        mapper.insertLog(bid, action, target, me.getEmpNo(), BoardMaterialService.verified(actor),
                ui.getScreen(), ui.getButton(), ui.isValid() ? 1 : 0, now);
    }
}
