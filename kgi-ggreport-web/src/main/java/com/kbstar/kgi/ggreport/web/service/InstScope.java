package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 조직 개편 U2c(사용자 12-04 '권장안대로') — 기관 단위 화면의 부서 범위. 기관에는 부서가 없으므로 '그 기관 건들의 부서'로 판정한다.
 * 기관의 부서 = 그 기관 목표(GOAL) 건마다 BID_CASE_DEPT, 기록 없는 건은 옛 기관 워크플로 담당 부서(WORKFLOW_OWNER=1).
 * 관심(♥, 비GOAL) 건은 기관의 부서가 되지 않는다(078 과 같은 규칙). 건이 하나도 없는 기관 = 공용(누구나).
 * 건은 있는데 부서를 알 수 없으면(기록 없음 + 담당 부서 없음) 공용이 아니라 '아무 부서도 아님'(표식 "?") — security S1.
 * 꺼짐(ENFORCE 0)이면 모든 판정이 '제한 없음'(대표 아닌 임원만 예외, security M1/S6). 전산·예산 계열은 켜짐에서도 거르지 않는다(U2c 열린 질문 Q1).
 * ⚠️ 사번은 X-Emp-No 자기신고다 — 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Service
public class InstScope {

    /** 건은 있는데 부서를 모를 때 기관 집합에 넣는 표식 — 어느 부서 코드와도 일치하지 않는다. */
    static final String UNKNOWN_DEPT = "?";

    private final OrgScope org;
    private final OrgUnitMapper units;
    private final SysUserMapper users;
    private final BidAssignmentService assignments;
    private final WatchGate watch;

    public InstScope(OrgScope org, OrgUnitMapper units, SysUserMapper users, BidAssignmentService assignments, WatchGate watch) {
        this.org = org;
        this.units = units;
        this.users = users;
        this.assignments = assignments;
        this.watch = watch;
    }

    /** 기관 → 보임 판정기(한 요청에서 1회 조회). */
    public static final class Filter {
        private final Map<String, Set<String>> claims;
        private final Set<String> mine;
        private final boolean broken;

        Filter(Map<String, Set<String>> claims, Set<String> mine, boolean broken) {
            this.claims = claims;
            this.mine = mine;
            this.broken = broken;
        }

        /** 건이 없는 기관(공용)이거나 그 기관의 부서가 내 범위와 겹치면 true. BROKEN 이면 공용 기관도 숨긴다. */
        public boolean visible(String inst) {
            Set<String> c = claims.get(inst);
            if (c == null || c.isEmpty()) {
                return !broken;
            }
            return overlaps(c, mine);
        }
    }

    public boolean on() {
        return org.enabled();
    }

    /** 전산·예산 계열(팀원·팀장) — 옛 기관 워크플로에서 부서를 가로질러 작업한다. */
    static boolean supportRole(SysUser u) {
        String r = u == null || u.getRole() == null ? "" : u.getRole().trim();
        for (String t : Teams.AUTHORING_TEAMS.subList(1, Teams.AUTHORING_TEAMS.size())) {   // 전산·예산
            if (r.equals(t + Teams.TEAM_SUFFIX) || r.equals(Teams.leadOf(t))) {
                return true;
            }
        }
        return false;
    }

    /** null = 거르지 않음(꺼짐·대표·켜짐의 전산·예산 계열). 빈 집합 = 어느 부서도 아님(BROKEN·소속 없음·비활성·꺼짐의 대표 아닌 임원). */
    Set<String> scopeDepts(SysUser me) {
        OrgScope.Mode m = org.mode();
        if (m == OrgScope.Mode.OFF) {
            // security S6 — OrgScope M1 규칙과 같게: 꺼짐에서도 대표 아닌 임원(본부장 포함)은 '제한 없음'이 되지 않는다
            if (me != null && OrgScope.isExecRole(me) && !OrgScope.isCeo(me)) {
                return Collections.<String>emptySet();
            }
            return null;
        }
        if (me == null) {
            return Collections.<String>emptySet();
        }
        if (m == OrgScope.Mode.ON && supportRole(me)) {
            return null;
        }
        return org.reach(me).deptCds;
    }

    /** inst == null 이면 전 기관. 기록 없는 건은 옛 워크플로 담당 부서로 세고, 그 부서도 없으면 표식 "?" 로 센다. */
    Map<String, Set<String>> claims(String inst) {
        Set<String> owner = org.workflowOwnerDepts();
        Map<String, Set<String>> out = new HashMap<String, Set<String>>();
        for (Map<String, Object> row : units.selectInstCaseDepts(inst)) {
            Object i = row.get("INSTITUTION_ID");
            if (i == null) {
                continue;
            }
            Set<String> s = out.get(i.toString());
            if (s == null) {
                s = new HashSet<String>();
                out.put(i.toString(), s);
            }
            Object d = row.get("DEPT_CD");
            if (d != null) {
                s.add(d.toString());
            } else if (owner.isEmpty()) {
                s.add(UNKNOWN_DEPT);   // S1 — 건은 있는데 부서를 모름 = 공용이 아니라 아무 부서도 아님
            } else {
                s.addAll(owner);
            }
        }
        return out;
    }

    /** 워크플로 현황(/workflow/overview) — null 이면 거르지 않는다. */
    @Transactional(readOnly = true)
    public Filter institutionFilter(SysUser me) {
        Set<String> mine = scopeDepts(me);
        if (mine == null) {
            return null;
        }
        return new Filter(claims(null), mine, org.mode() == OrgScope.Mode.BROKEN);
    }

    /**
     * 건 상세(/bidcases/{id}) — 켜짐이면 활성 담당 본인, 관심 건은 ♥ 주인·담당만, 그 밖은 건 부서가 내 범위일 때만.
     * 기록 없는 건은 사람 기준 대체(inReachCase) → 그래도 아니면 옛 워크플로 담당 부서.
     */
    @Transactional(readOnly = true)
    public boolean caseVisible(String empNo, String bid) {
        SysUser me = empNo == null ? null : users.selectByEmpNo(empNo);
        Set<String> mine = scopeDepts(me);
        if (mine == null) {
            return true;
        }
        if (me == null || bid == null || bid.isEmpty() || bid.length() > 64) {
            return false;
        }
        if (assignments.isActiveAssignee(bid, me.getEmpNo())) {
            return true;
        }
        Boolean w = watch.decide(me.getEmpNo(), bid);
        if (w != null) {
            return w.booleanValue();
        }
        String d = org.caseDept(bid);
        if (d != null) {
            return mine.contains(d);
        }
        if (assignments.inReachCase(bid, org.reach(me))) {
            return true;
        }
        return overlaps(org.workflowOwnerDepts(), mine);
    }

    /**
     * 목표 바로 반영(결재 없음)의 기관 범위. ownerEmps = 그 기관 지금 목표의 주 담당 사번(영업 부서가 맡은 근거로 더한다).
     * BROKEN 은 불가(fail-closed). 기관의 부서가 비었으면 공용(누구나). 부서를 모르는 건만 있으면("?") 불가.
     */
    @Transactional(readOnly = true)
    public boolean mayDirect(SysUser me, String inst, Collection<String> ownerEmps) {
        OrgScope.Mode m = org.mode();
        if (m == OrgScope.Mode.OFF) {
            return true;
        }
        if (m == OrgScope.Mode.BROKEN || me == null) {
            return false;
        }
        Set<String> mine = org.reach(me).deptCds;
        if (mine == null) {
            return true;
        }
        Set<String> c = new HashSet<String>();
        Set<String> s = claims(inst).get(inst);
        if (s != null) {
            c.addAll(s);
        }
        for (String e : ownerEmps) {
            String d = OrgScope.deptOf(users.selectByEmpNo(e));
            if (d != null) {
                c.add(d);
            }
        }
        return c.isEmpty() || overlaps(c, mine);
    }

    static boolean overlaps(Set<String> a, Set<String> b) {
        for (String x : a) {
            if (b.contains(x)) {
                return true;
            }
        }
        return false;
    }
}
