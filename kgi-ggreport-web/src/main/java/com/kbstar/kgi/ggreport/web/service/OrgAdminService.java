package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.OrgIn;
import com.kbstar.kgi.ggreport.web.dto.SysUserView;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
import com.kbstar.kgi.ggreport.web.mapper.PermChangeLogMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.MenuPerms;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 조직 개편 U3 — 관리자의 소속·열람 부서 저장과 관리 화면용 조직표 조회.
 *
 * <p>입력은 서버가 다시 검증한다: 코드 형식 {@code ^[A-Z_]{1,30}$} 를 DB 조회보다 먼저 보고(security L2), 사용 중 단위인지,
 * 역할과 단위가 맞는지({@link #fits}), 열람 부서는 본부장(임원·본부장·부장급)에게만 최대 10개의 사용 중 DEPT 로 받는다.
 * 이력은 {@code user:ORG_UNIT}(전/후 코드)과 열람 부서 코드별 {@code user:ORG_SCOPE_ADD}·{@code user:ORG_SCOPE_DEL}(값 하나씩,
 * 30자 이내 — PERM_CHANGE_LOG 값 칸 200자에 안 걸린다, security L1)로 같은 트랜잭션에 남긴다.
 * ⚠️ 호출자 사번은 자기신고일 수 있다 — AdminGuard 가 앞단이다.
 */
@Service
public class OrgAdminService {

    static final Pattern CODE = Pattern.compile("^[A-Z_]{1,30}$");
    static final int MAX_SCOPES = 10;
    public static final String W_ROLE_MISMATCH = "ORG_ROLE_MISMATCH";
    public static final String W_SCOPE_EMPTY = "EXEC_SCOPE_EMPTY";

    private final OrgUnitMapper units;
    private final SysUserMapper users;
    private final PermChangeLogMapper changeLog;
    private final ApproverService approvers;
    private final OrgScope org;
    private final ItAssignService itAssign;   // U4 — 소속이 IT 가 아닌 곳으로 바뀌면 IT 배정 자동 해제(security S5)

    public OrgAdminService(OrgUnitMapper units, SysUserMapper users, PermChangeLogMapper changeLog,
                           ApproverService approvers, OrgScope org, ItAssignService itAssign) {
        this.units = units;
        this.users = users;
        this.changeLog = changeLog;
        this.approvers = approvers;
        this.org = org;
        this.itAssign = itAssign;
    }

    // ── 조회 ───────────────────────────────────────────────────────────

    /** GET /sysadmin/org-units — 사용 중 단위 전체(코드표)와 스위치 상태. */
    @Transactional(readOnly = true)
    public Map<String, Object> orgUnits() {
        List<OrgUnit> all = units.selectEnabled();
        Map<String, OrgUnit> byCd = new HashMap<String, OrgUnit>();
        for (OrgUnit u : all) {
            byCd.put(u.getUnitCd(), u);
        }
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (OrgUnit u : all) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("unit_cd", u.getUnitCd());
            m.put("unit_name", u.getUnitName());
            m.put("unit_level", u.getUnitLevel());
            m.put("parent_cd", u.getParentCd());
            m.put("func_cd", u.getFuncCd());
            m.put("enabled", u.getEnabled() == 1);
            m.put("label", labelOf(u, byCd));
            m.put("sort_no", u.getSortNo());
            m.put("workflow_owner", u.getWorkflowOwner() == 1);
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("units", rows);
        out.put("enforce", units.countEnforce() > 0);
        out.put("mode", org.mode().name());
        return out;
    }

    /** GET /me/org — 자기 소속 표시(대표는 '기관영업그룹 김대표', Q4). */
    public Map<String, Object> me(SysUser me) {
        String label = me.getOrgLabel();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("emp_no", me.getEmpNo());
        out.put("name", me.getName());
        out.put("position_title", me.getPositionTitle());
        out.put("org_unit_cd", me.getOrgUnitCd());
        out.put("org_label", label);
        out.put("display_name", label == null ? me.getName() : label + " " + me.getName());
        return out;
    }

    /** 관리 화면 사용자 응답에 소속 칸(org_unit_cd·org_label·org_scope·org_warning)을 채운다. */
    @Transactional(readOnly = true)
    public List<SysUserView> decorate(List<SysUserView> views) {
        Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        for (SysUser u : users.selectAll()) {
            byEmp.put(u.getEmpNo(), u);
        }
        for (SysUserView v : views) {
            fill(v, byEmp.get(v.getEmpNo()));
        }
        return views;
    }

    public SysUserView decorate(SysUserView view) {
        decorate(Collections.singletonList(view));
        return view;
    }

    private void fill(SysUserView v, SysUser u) {
        if (u == null) {
            return;
        }
        v.setOrgUnitCdOut(u.getOrgUnitCd());
        v.setOrgLabelOut(u.getOrgLabel());
        boolean exec = Teams.EXEC_ROLE.equals(roleOf(u));
        List<String> scopes = exec ? units.selectScopes(u.getEmpNo()) : Collections.<String>emptyList();
        v.setOrgScopeOut(new ArrayList<String>(scopes));
        v.setOrgWarningOut(warningOf(u, scopes));
    }

    private static String warningOf(SysUser u, List<String> scopes) {
        String role = roleOf(u);
        if ("ACTIVE".equals(u.getStatus()) && needsUnit(role) && !fits(role, u.getOrgLevel(), u.getOrgFuncCd())) {
            return W_ROLE_MISMATCH;
        }
        if (isHeadOfHeads(u) && scopes.isEmpty()) {
            return W_SCOPE_EMPTY;
        }
        return null;
    }

    // ── 저장 ───────────────────────────────────────────────────────────

    /** PUT /sysadmin/users/{emp}/org. 응답 {@code {user: SysUserView(소속 포함), warnings: [..]}}. */
    @Transactional
    public Map<String, Object> setOrg(String empNo, OrgIn in, Actor actor, BoardUiIds.Ui ui) {
        SysUser before = MenuPerms.isEmpNo(empNo) ? users.selectByEmpNo(empNo) : null;
        if (before == null) {
            throw new ApiException(404, "user not found");
        }
        SelfChange.refuse(actor, empNo, "본인 소속은 다른 관리자가 바꿉니다.");
        OrgIn form = in == null ? new OrgIn() : in;

        // L2 — 형식 검사가 DB 조회보다 먼저
        String unitCd = blankToNull(form.getOrgUnitCd());
        if (unitCd != null && !CODE.matcher(unitCd).matches()) {
            throw new ApiException(400, "알 수 없는 소속입니다.");
        }
        Set<String> scopes = null;
        if (form.getScopeUnitCds() != null) {
            if (form.getScopeUnitCds().size() > MAX_SCOPES) {
                throw new ApiException(400, "열람 부서는 최대 " + MAX_SCOPES + "개까지 지정할 수 있습니다.");
            }
            scopes = new LinkedHashSet<String>();
            for (String raw : form.getScopeUnitCds()) {
                String cd = blankToNull(raw);
                if (cd == null || !CODE.matcher(cd).matches()) {
                    throw new ApiException(400, "알 수 없는 열람 부서입니다.");
                }
                scopes.add(cd);
            }
        }

        OrgUnit unit = null;
        if (unitCd != null) {
            unit = units.selectEnabledOne(unitCd);
            if (unit == null) {
                throw new ApiException(400, "알 수 없는 소속입니다.");
            }
            String role = roleOf(before);
            if (!fits(role, unit.getUnitLevel(), unit.getFuncCd())) {
                throw new ApiException(400, "이 역할(" + role + ")에는 맞지 않는 소속입니다.");
            }
        }
        if (scopes != null && !scopes.isEmpty()) {
            if (!isHeadOfHeads(before)) {
                throw new ApiException(400, "열람 부서는 본부장(임원·직위 본부장·부장급)에게만 지정할 수 있습니다.");
            }
            for (String cd : scopes) {
                OrgUnit d = units.selectEnabledOne(cd);
                if (d == null || !"DEPT".equals(d.getUnitLevel())) {
                    throw new ApiException(400, "열람 부서는 사용 중인 부서(DEPT)여야 합니다.");
                }
            }
        }

        String now = Times.nowIso();
        String by = actor == null ? null : actor.getEmpNo();
        if (!same(before.getOrgUnitCd(), unitCd)) {
            units.updateUserOrg(empNo, unitCd, now);
            log(actor, ui, empNo, "user:ORG_UNIT", before.getOrgUnitCd(), unitCd, now);
            itAssign.onOrgChange(before, unit != null && "IT".equals(unit.getFuncCd()), actor, ui);   // IT 가 아닌 단위로(또는 소속 없음으로) 옮기면 푼다(ORG_CHANGE)
        }
        if (scopes != null) {
            List<String> old = units.selectScopes(empNo);
            for (String cd : old) {
                if (!scopes.contains(cd)) {
                    units.deleteScope(empNo, cd);
                    log(actor, ui, empNo, "user:ORG_SCOPE_DEL", cd, null, now);
                }
            }
            for (String cd : scopes) {
                if (!old.contains(cd)) {
                    units.insertScope(empNo, cd, now, by);
                    log(actor, ui, empNo, "user:ORG_SCOPE_ADD", null, cd, now);
                }
            }
        }
        approvers.recomputeAuto(actor, ui);

        SysUser after = users.selectByEmpNo(empNo);
        List<String> nowScopes = units.selectScopes(empNo);
        List<String> warnings = new ArrayList<String>();
        String w = warningOf(after, nowScopes);
        if (w != null) {
            warnings.add(w);
        }
        SysUserView view = null;
        for (SysUserView v : approvers.views()) {
            if (empNo.equals(v.getEmpNo())) {
                view = v;
                break;
            }
        }
        if (view != null) {
            fill(view, after);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("user", view);
        out.put("warnings", warnings);
        return out;
    }

    // ── 규칙 ───────────────────────────────────────────────────────────

    /** 소속이 반드시 있어야 하는 역할(영업 계열·전산 계열·임원). 그 밖(예산)은 소속이 없어도 경고하지 않는다. */
    static boolean needsUnit(String role) {
        return Teams.EXEC_ROLE.equals(role) || Teams.DESIGNER_TEAM.equals(role)
                || Teams.FINAL_APPROVER.equals(role) || "영업".equals(Teams.teamOf(role)) || "전산".equals(Teams.teamOf(role));
    }

    /**
     * 역할↔단위 조합(precheck P2 와 같은 표). 영업팀·영업팀장=SALES TEAM, 영업부장=SALES DEPT, 디자이너=SALES DEPT·TEAM,
     * 전산팀·전산팀장=IT DEPT·TEAM, 임원=GROUP, 예산팀·예산팀장=GROUP 이 아닌 단위. level 이 null(소속 없음)이면 false.
     */
    static boolean fits(String role, String level, String func) {
        if (Teams.EXEC_ROLE.equals(role)) {
            return "GROUP".equals(level);
        }
        if (level == null || "GROUP".equals(level)) {
            return false;
        }
        boolean deptOrTeam = "DEPT".equals(level) || "TEAM".equals(level);
        if (Teams.DESIGNER_TEAM.equals(role)) {
            return "SALES".equals(func) && deptOrTeam;
        }
        if (Teams.FINAL_APPROVER.equals(role)) {
            return "SALES".equals(func) && "DEPT".equals(level);
        }
        String team = Teams.teamOf(role);
        if ("영업".equals(team)) {
            return "SALES".equals(func) && "TEAM".equals(level);
        }
        if ("전산".equals(team)) {
            return "IT".equals(func) && deptOrTeam;
        }
        return true;
    }

    /** 열람 부서를 가질 수 있는 사람 = 본부장(임원 + 직위 본부장 + 부장급). 상태는 보지 않는다(잠긴 사람도 미리 지정 가능). */
    static boolean isHeadOfHeads(SysUser u) {
        return u != null && Teams.EXEC_ROLE.equals(roleOf(u)) && "DEPT_HEAD".equals(u.getApprovalGrade())
                && OrgScope.EXEC_HEAD_POSITION.equals(u.getPositionTitle());
    }

    private static String labelOf(OrgUnit u, Map<String, OrgUnit> byCd) {
        OrgUnit p = u.getParentCd() == null ? null : byCd.get(u.getParentCd());
        return "TEAM".equals(u.getUnitLevel()) && p != null ? p.getUnitName() + " " + u.getUnitName() : u.getUnitName();
    }

    private static String roleOf(SysUser u) {
        return u.getRole() == null ? "" : u.getRole().trim();
    }

    private static String blankToNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    private static boolean same(String a, String b) {
        return (a == null ? "" : a).equals(b == null ? "" : b);
    }

    private void log(Actor actor, BoardUiIds.Ui ui, String target, String item, String before, String after, String now) {
        changeLog.insert(PermChangeRows.of(actor, ui, target, item, before, after, now));
    }
}
