package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 조직(부서·팀) 열람 범위의 단일 자리(조직 개편 사용자 12-02, 12-03 Q1~Q6).
 *
 * <p>모드: OFF = ENFORCE 0 → 옛 규칙 그대로(시험 DB 의 기본). ON = ENFORCE 1 ∧ 사용 중 DEPT ≥ 1.
 * BROKEN = ENFORCE 1 ∧ 사용 중 DEPT 0 → 전원 자기 자신만(대표 포함, security S3 fail-closed).
 * 대표 = ACTIVE ∧ 역할 임원 ∧ EXECUTIVE ∧ 직위 정확히 '대표'(S4). 본부장 = ACTIVE ∧ 임원 ∧ DEPT_HEAD ∧ '본부장'.
 * 건의 부서 = BID_CASE_DEPT(확정 때 고정, Q6). 기록 없는 건만 사람 기준으로 대체한다(이행 전 건).
 *
 * <p>⚠️ 사번은 X-Emp-No 자기신고다 — 이 판정은 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Service
public class OrgScope implements SmartInitializingSingleton {

    public enum Mode { OFF, ON, BROKEN }

    public enum Kind { NONE, SELF, TEAM, DEPT, MULTI, ALL }

    public static final String CEO_POSITION = "대표", EXEC_HEAD_POSITION = "본부장";

    static final String LV_DEPT = "DEPT", LV_TEAM = "TEAM", FN_SALES = "SALES", FN_IT = "IT";
    static final String IT_TEAM = "전산";   // Teams.AUTHORING_TEAMS.get(1)
    static final String IT_MEMBER_ROLE = IT_TEAM + Teams.TEAM_SUFFIX, IT_LEAD_ROLE = Teams.leadOf(IT_TEAM);

    /** 건 부서 기록 근거 — 확정자(CREATOR) · 개설 전 취소 건 되살리기(REVIVE, 새로 만든 것과 같다). 백필 값은 ops SQL 이 넣는다. */
    public static final String BASIS_CREATOR = "CREATOR", BASIS_REVIVE = "REVIVE";

    /** 열람 근거 — 감사 TASK_CD(20자)에 남길 값(U4 가 쓴다). */
    public static final String B_CEO = "ORG_CEO", B_EXEC = "ORG_EXEC_SCOPE", B_HEAD = "ORG_DEPT_HEAD",
            B_IT_ASSIGNEE = "IT_ASSIGNEE", B_IT_LEAD = "IT_LEAD_TEAM", B_IT_HEAD = "IT_HEAD_DEPT", B_IT_EXEC = "IT_EXEC_SCOPE";

    private static final Set<String> EMPTY = Collections.emptySet();

    /** 한 사람의 열람 범위 판정 결과. */
    public static final class Reach {
        public final Kind kind;
        public final Mode mode;
        /** 영업팀·영업팀장의 팀 사번(나 포함). 못 정하면 null. */
        public final Set<String> team;
        /** 볼 수 있는 영업 부서 — null = 부서 제한 없음(OFF·대표), 빈 집합 = 어느 부서도 아님. */
        public final Set<String> deptCds;
        /** 그 부서들의 사람(기록 없는 건의 대체 판정·후보·목록 SQL). deptCds 가 null 이면 null. */
        public final Set<String> deptPeople;
        /** 이 사람이 '제안서 작성'을 볼 근거가 되는 IT 사번(U4). */
        public final Set<String> itPeople;
        public final String viewBasis, itBasis;

        Reach(Kind k, Mode m, Set<String> t, Set<String> d, Set<String> dp, Set<String> it, String vb, String ib) {
            kind = k;
            mode = m;
            team = ro(t);
            deptCds = ro(d);
            deptPeople = ro(dp);
            itPeople = it == null ? EMPTY : ro(it);
            viewBasis = vb;
            itBasis = ib;
        }

        public boolean all() { return kind == Kind.ALL; }

        /** 부장 화면(읽기 전용) — 쓰기·결재 판정에 쓰지 말 것. */
        public boolean headLike() { return kind == Kind.DEPT || kind == Kind.MULTI || kind == Kind.ALL; }

        public boolean on() { return mode != Mode.OFF; }

        private static Set<String> ro(Set<String> s) { return s == null ? null : Collections.unmodifiableSet(s); }
    }

    /** 한 번 읽은 사람·단위 묶음(여러 사람의 판정을 한 번에 셀 때). */
    public static final class Ctx {
        final Mode mode;
        final List<SysUser> all;
        final Map<String, SysUser> byEmp;
        final Map<String, OrgUnit> unit;

        Ctx(Mode mode, List<SysUser> all, Map<String, OrgUnit> unit) {
            this.mode = mode;
            this.all = all;
            this.unit = unit;
            this.byEmp = new HashMap<String, SysUser>();
            for (SysUser u : all) {
                byEmp.put(u.getEmpNo(), u);
            }
        }
    }

    private final OrgUnitMapper units;
    private final SysUserMapper users;

    public OrgScope(OrgUnitMapper units, SysUserMapper users) {
        this.units = units;
        this.users = users;
    }

    /**
     * 기동 점검 — 080 의 표가 없으면(서버를 DB 보다 먼저 올린 경우) 전 화면이 500 이 되므로 명확한 문구로 기동을 멈춘다.
     * 모든 싱글톤(스크립트 초기화 포함)이 만들어진 뒤에 돈다.
     */
    @Override
    public void afterSingletonsInstantiated() {
        try {
            units.probeTables();
        } catch (RuntimeException e) {
            throw new IllegalStateException("조직 개편 표(ORG_UNIT·USER_ORG_SCOPE·BID_CASE_DEPT)가 없습니다 — DB 080~082 를 먼저 적용한 뒤 서버를 올리세요.", e);
        }
    }

    @Transactional(readOnly = true)
    public Mode mode() {
        if (units.countEnforce() == 0) {
            return Mode.OFF;
        }
        return units.countEnabledDepts() > 0 ? Mode.ON : Mode.BROKEN;
    }

    /** 소속 분기(결재자 계산·IT 기능 확인)를 쓰는가 — BROKEN 도 '켜짐'(소속을 못 읽어 NONE·SELF 로 닫힌다). */
    public boolean enabled() {
        return mode() != Mode.OFF;
    }

    @Transactional(readOnly = true)
    public Ctx ctx() {
        Mode m = mode();
        Map<String, OrgUnit> map = null;
        if (m == Mode.ON) {
            map = new HashMap<String, OrgUnit>();
            for (OrgUnit u : units.selectEnabled()) {
                map.put(u.getUnitCd(), u);
            }
        } else if (m == Mode.BROKEN) {
            map = Collections.emptyMap();
        }
        return new Ctx(m, users.selectAll(), map);
    }

    public static boolean isCeo(SysUser u) {
        return u != null && "ACTIVE".equals(u.getStatus()) && Teams.EXEC_ROLE.equals(role(u))
                && "EXECUTIVE".equals(u.getApprovalGrade()) && CEO_POSITION.equals(u.getPositionTitle());
    }

    public static boolean isExecHead(SysUser u) {
        return u != null && "ACTIVE".equals(u.getStatus()) && Teams.EXEC_ROLE.equals(role(u))
                && "DEPT_HEAD".equals(u.getApprovalGrade()) && EXEC_HEAD_POSITION.equals(u.getPositionTitle());
    }

    public static boolean isExecRole(SysUser u) {
        return u != null && Teams.EXEC_ROLE.equals(role(u));
    }

    public static boolean isItRole(SysUser u) {
        String r = u == null ? "" : role(u);
        return IT_MEMBER_ROLE.equals(r) || IT_LEAD_ROLE.equals(r);
    }

    @Transactional(readOnly = true)
    public Reach reach(SysUser me) {
        if (me == null) {
            return new Reach(Kind.NONE, Mode.OFF, null, EMPTY, EMPTY, EMPTY, null, null);
        }
        Ctx c = ctx();
        List<String> scopes = c.mode == Mode.ON && isExecHead(me) ? units.selectScopes(me.getEmpNo()) : Collections.<String>emptyList();
        return reach(me, c, scopes);
    }

    /** 순수 판정 — OrgScopeTest 가 표로 본다. */
    static Reach reach(SysUser me, Ctx c, List<String> scopes) {
        Mode m = c.mode;
        if (!"ACTIVE".equals(me.getStatus())) {   // 꺼짐이면 부서 제한 없음(null) — 옛 규칙의 판정이 그대로 가도록(호출자는 보통 활성 사용자만 부른다)
            return new Reach(Kind.NONE, m, null, m == Mode.OFF ? null : EMPTY, m == Mode.OFF ? null : EMPTY, EMPTY, null, null);
        }
        if (m == Mode.BROKEN) {
            return self(m);
        }
        if (isCeo(me)) {
            return new Reach(Kind.ALL, m, null, null, null, EMPTY, B_CEO, null);
        }
        String r = role(me);
        boolean lead = BidAssignmentService.LEAD_ROLE.equals(r), member = BidAssignmentService.MEMBER_ROLE.equals(r);
        boolean head = BidAssignmentService.HEAD_ROLE.equals(r);
        if (m == Mode.OFF) {   // 옛 규칙 그대로
            if (head) {
                return new Reach(Kind.ALL, m, null, null, null, EMPTY, B_HEAD, null);
            }
            if (lead || member) {
                Set<String> t = BidAssignmentService.legacyTeam(me, c.all, c.byEmp);
                return new Reach(lead && t != null ? Kind.TEAM : Kind.SELF, m, t, null, null, EMPTY, null, null);
            }
            if (IT_LEAD_ROLE.equals(r)) {
                return new Reach(Kind.SELF, m, null, null, null, legacyItTeam(me, c), null, B_IT_LEAD);
            }
            if (Teams.EXEC_ROLE.equals(r)) {   // security M1 — 대표 아닌 임원(본부장 포함)은 꺼짐에서도 '제한 없음(null)'이 되면 안 된다: 빈 집합 = 본인 건만
                return new Reach(Kind.SELF, m, null, EMPTY, EMPTY, EMPTY, null, null);
            }
            return new Reach(Kind.SELF, m, null, null, null, EMPTY, null, null);
        }
        if (isExecHead(me)) {   // 본부장 — 지정 부서만(Q1·12-02: 기관영업부 + 기관IT개발부)
            Set<String> d = new HashSet<String>(), dp = new HashSet<String>(), it = new HashSet<String>();
            for (String cd : scopes) {
                OrgUnit u = c.unit.get(cd);
                if (u == null || !LV_DEPT.equals(u.getUnitLevel())) {
                    continue;
                }
                if (FN_SALES.equals(u.getFuncCd())) {
                    d.add(cd);
                    dp.addAll(deptMembers(cd, c));
                } else if (FN_IT.equals(u.getFuncCd())) {
                    it.addAll(itMembers(cd, c));
                }
            }
            if (d.isEmpty() && it.isEmpty()) {
                return self(m);
            }
            dp.add(me.getEmpNo());
            return new Reach(Kind.MULTI, m, null, d, dp, it, d.isEmpty() ? null : B_EXEC, it.isEmpty() ? null : B_IT_EXEC);
        }
        if (Teams.EXEC_ROLE.equals(r)) {
            return self(m);   // 임원인데 대표·본부장 조합이 아님(S4) — 넓히지 않음
        }
        OrgUnit mine = me.getOrgUnitCd() == null ? null : c.unit.get(me.getOrgUnitCd());
        if (mine == null) {
            return self(m);
        }
        boolean sales = FN_SALES.equals(mine.getFuncCd());
        if (head) {
            if (!sales || !LV_DEPT.equals(mine.getUnitLevel())) {
                return self(m);
            }
            Set<String> dp = deptMembers(mine.getUnitCd(), c);
            dp.add(me.getEmpNo());
            return new Reach(Kind.DEPT, m, null, Collections.singleton(mine.getUnitCd()), dp, EMPTY, B_HEAD, null);
        }
        if (lead || member) {
            Set<String> t = team(me, c);
            if (t == null) {
                return self(m);
            }
            Set<String> dp = deptMembers(mine.getParentCd(), c);
            dp.add(me.getEmpNo());
            return new Reach(lead ? Kind.TEAM : Kind.SELF, m, t, Collections.singleton(mine.getParentCd()), dp, EMPTY, null, null);
        }
        if (Teams.DESIGNER_TEAM.equals(r) && sales) {   // 디자이너 — 목록(/preps) 거르기용 부서만
            String dc = LV_DEPT.equals(mine.getUnitLevel()) ? mine.getUnitCd() : mine.getParentCd();
            return new Reach(Kind.SELF, m, null, Collections.singleton(dc), deptMembers(dc, c), EMPTY, null, null);
        }
        if (IT_LEAD_ROLE.equals(r) && FN_IT.equals(mine.getFuncCd())) {   // Q1: IT 팀장 = 자기 팀원 건, IT 부장 = 자기 부서
            if (LV_TEAM.equals(mine.getUnitLevel())) {
                return new Reach(Kind.SELF, m, null, EMPTY, EMPTY, itMembers(mine.getUnitCd(), c), null, B_IT_LEAD);
            }
            if (isItHead(me, mine)) {
                return new Reach(Kind.SELF, m, null, EMPTY, EMPTY, itMembers(mine.getUnitCd(), c), null, B_IT_HEAD);
            }
        }
        return self(m);
    }

    /**
     * IT 부장 판정 한 자리(B_IT_HEAD) — 전산팀장 역할 ∧ 소속 단위가 IT 기능 부서(DEPT) ∧ 부장급(ApproverRules.level ≥ 2).
     * reach 와 ProposalAccess.historyTeam(이력 범위)이 같이 쓴다 — 한쪽만 바꾸지 말 것. 활성 여부는 호출자가 본다.
     */
    static boolean isItHead(SysUser me, OrgUnit mine) {
        return me != null && mine != null && IT_LEAD_ROLE.equals(role(me)) && FN_IT.equals(mine.getFuncCd())
                && LV_DEPT.equals(mine.getUnitLevel()) && ApproverRules.level(me) >= 2;
    }

    /** ON·BROKEN 의 자기 자신만 — 부서 거르기는 '어느 부서도 아님'. */
    private static Reach self(Mode m) {
        return new Reach(Kind.SELF, m, null, m == Mode.OFF ? null : EMPTY, m == Mode.OFF ? null : EMPTY, EMPTY, null, null);
    }

    /** 영업팀·영업팀장의 팀(나 포함) — salesTeamEmpNos 의 새 몸통. OFF = 결재선 구조, ON = 같은 영업 TEAM, BROKEN = null. */
    public static Set<String> team(SysUser me, Ctx c) {
        String r = role(me);
        if (!BidAssignmentService.LEAD_ROLE.equals(r) && !BidAssignmentService.MEMBER_ROLE.equals(r)) {
            return null;
        }
        if (c.mode == Mode.OFF) {
            return BidAssignmentService.legacyTeam(me, c.all, c.byEmp);
        }
        OrgUnit u = me.getOrgUnitCd() == null || c.unit == null ? null : c.unit.get(me.getOrgUnitCd());
        if (u == null || !LV_TEAM.equals(u.getUnitLevel()) || !FN_SALES.equals(u.getFuncCd())) {
            return null;
        }
        Set<String> t = new HashSet<String>();
        for (SysUser x : c.all) {
            String xr = role(x);
            if (u.getUnitCd().equals(x.getOrgUnitCd())
                    && (BidAssignmentService.MEMBER_ROLE.equals(xr) || BidAssignmentService.LEAD_ROLE.equals(xr))) {
                t.add(x.getEmpNo());
            }
        }
        t.add(me.getEmpNo());
        return t;
    }

    /** 부서 사람(그 부서 또는 그 아래 팀, 비활성 포함 — 옛 건). SysUserMapper 가 ORG_DEPT_CD 를 풀어 준다. */
    static Set<String> deptMembers(String deptCd, Ctx c) {
        Set<String> out = new HashSet<String>();
        if (deptCd == null) {
            return out;
        }
        for (SysUser u : c.all) {
            if (deptCd.equals(u.getOrgDeptCd())) {
                out.add(u.getEmpNo());
            }
        }
        return out;
    }

    /** 그 단위(TEAM 이면 그 팀, DEPT 면 부서 전체)의 IT 역할 사람. */
    static Set<String> itMembers(String unitCd, Ctx c) {
        Set<String> out = new HashSet<String>();
        for (SysUser u : c.all) {
            OrgUnit x = u.getOrgUnitCd() == null ? null : c.unit.get(u.getOrgUnitCd());
            if (x != null && isItRole(u) && (unitCd.equals(x.getUnitCd()) || unitCd.equals(x.getParentCd()))) {
                out.add(u.getEmpNo());
            }
        }
        return out;
    }

    /** OFF — 결재선(수동 지정)의 첫 전산팀장이 me 인 전산팀원 + me. */
    static Set<String> legacyItTeam(SysUser me, Ctx c) {
        Set<String> out = new HashSet<String>();
        out.add(me.getEmpNo());
        for (SysUser u : c.all) {
            if (!IT_MEMBER_ROLE.equals(role(u)) || u.getApproverManual() != 1) {
                continue;
            }
            SysUser l = ApproverRules.firstInChain(u, c.byEmp, IT_LEAD_ROLE);
            if (l != null && me.getEmpNo().equals(l.getEmpNo())) {
                out.add(u.getEmpNo());
            }
        }
        return out;
    }

    /** 옛 기관 워크플로(/approvals 부장 몫·게이트·최종 확정·참여 3단·작업 최종 결재)의 부장인가(security H1). */
    @Transactional(readOnly = true)
    public boolean legacyHead(SysUser u) {
        if (u == null || !"ACTIVE".equals(u.getStatus()) || !BidAssignmentService.HEAD_ROLE.equals(role(u))) {
            return false;
        }
        Mode m = mode();
        if (m == Mode.OFF) {
            return true;
        }
        if (m == Mode.BROKEN || u.getOrgUnitCd() == null) {
            return false;
        }
        OrgUnit d = units.selectEnabledOne(u.getOrgUnitCd());
        return d != null && LV_DEPT.equals(d.getUnitLevel()) && d.getWorkflowOwner() == 1;
    }

    /** 부장(대표)이 요청자를 맡는가 — 목표 변경 결재선 밖 반려·취소(headOverride, security H1). OFF = 옛 규칙(true). */
    @Transactional(readOnly = true)
    public boolean headCovers(SysUser head, SysUser requester) {
        if (mode() == Mode.OFF) {
            return true;
        }
        Reach r = reach(head);
        if (r.all()) {
            return true;
        }
        return r.headLike() && r.deptCds != null && requester != null && requester.getOrgDeptCd() != null
                && r.deptCds.contains(requester.getOrgDeptCd());
    }

    /** 옛 기관 워크플로 담당 부서(사용 중 DEPT ∧ WORKFLOW_OWNER=1) — 건 부서 기록이 없는 옛 건의 부서로 본다(U2c). ON 이 아니면 빈 집합. */
    @Transactional(readOnly = true)
    public Set<String> workflowOwnerDepts() {
        if (mode() != Mode.ON) {
            return EMPTY;
        }
        Set<String> out = new HashSet<String>();
        for (OrgUnit u : units.selectEnabled()) {
            if (LV_DEPT.equals(u.getUnitLevel()) && u.getWorkflowOwner() == 1) {
                out.add(u.getUnitCd());
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public String caseDept(String bid) {
        return bid == null ? null : units.selectCaseDept(bid);
    }

    /** 건 번호 → 건의 부서(목록에서 1회 조회). */
    @Transactional(readOnly = true)
    public Map<String, String> caseDepts() {
        Map<String, String> out = new HashMap<String, String>();
        for (Map<String, Object> row : units.selectCaseDepts()) {
            Object b = row.get("BID_CASE_ID");
            Object d = row.get("DEPT_CD");
            if (b != null && d != null) {
                out.put(b.toString(), d.toString());
            }
        }
        return out;
    }

    int countEverAssignedAny(String bid, Collection<String> emps) {
        return emps.isEmpty() ? 0 : units.countEverAssignedAny(bid, emps);
    }

    static String role(SysUser u) {
        return u.getRole() == null ? "" : u.getRole().trim();
    }

    /** 확정자의 영업 부서(TEAM 이면 상위, DEPT 면 자기). 소속이 없거나 영업이 아니면 null — 런북 점검 P4 가 잡아 백필한다. */
    public static String deptOf(SysUser u) {
        return u != null && FN_SALES.equals(u.getOrgFuncCd()) ? u.getOrgDeptCd() : null;
    }

    /**
     * 건의 부서를 기록한다(Q6) — 확정 때 고정, 사람이 부서를 옮겨도 바뀌지 않는다.
     * 확정자에게 영업 부서가 없으면 기록하지 않는다. 이미 있으면 되살리기(REVIVE)일 때만 다시 찍는다.
     * 호출 쪽은 기관 행 잠금 안(lockInstitution)이라 먼저 SELECT 하고 INSERT 해도 경합이 없다.
     */
    @Transactional
    public void stampCaseDept(String bid, SysUser creator, String basis, String now) {
        String d = deptOf(creator);
        if (d == null) {
            if (BASIS_REVIVE.equals(basis)) {
                units.deleteCaseDept(bid);   // 소속 없는 사람이 되살리면 옛 부서를 남기지 않는다 — 운영 점검 P4(건 부서 없음)가 잡는다
            }
            return;
        }
        if (units.selectCaseDept(bid) == null) {
            units.insertCaseDept(bid, d, basis, creator.getEmpNo(), now);
            return;
        }
        if (BASIS_REVIVE.equals(basis)) {
            units.updateCaseDept(bid, d, basis, creator.getEmpNo(), now);
        }
    }
}
