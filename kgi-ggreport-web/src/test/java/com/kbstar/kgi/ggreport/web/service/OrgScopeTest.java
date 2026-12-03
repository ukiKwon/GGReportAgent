package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 조직 열람 범위 판정(OrgScope.reach)을 표로 본다 — DB 없이 사람·단위만 만들어 순수 판정만 시험한다(조직 개편 U2).
 * 가상 사번·가상 단위(081 과 같은 모양). 꺼짐(OFF)에서는 옛 규칙이 그대로임도 함께 본다.
 */
public class OrgScopeTest {

    private static final String SALES = "D_INST_SALES", BIZ = "D_INST_BIZ", IT = "D_INST_IT";

    private static OrgUnit unit(String cd, String level, String parent, String func) {
        OrgUnit u = new OrgUnit();
        u.setUnitCd(cd);
        u.setUnitName(cd);
        u.setUnitLevel(level);
        u.setParentCd(parent);
        u.setFuncCd(func);
        u.setEnabled(1);
        return u;
    }

    private static Map<String, OrgUnit> units() {
        Map<String, OrgUnit> m = new HashMap<String, OrgUnit>();
        for (OrgUnit u : Arrays.asList(
                unit("GRP_INST", "GROUP", null, null),
                unit(SALES, "DEPT", "GRP_INST", "SALES"), unit("T_SALES_LOCAL", "TEAM", SALES, "SALES"),
                unit(BIZ, "DEPT", "GRP_INST", "SALES"), unit("T_BIZ_COURT", "TEAM", BIZ, "SALES"),
                unit(IT, "DEPT", "GRP_INST", "IT"), unit("T_IT_LOCAL", "TEAM", IT, "IT"), unit("T_IT_COURT", "TEAM", IT, "IT"))) {
            m.put(u.getUnitCd(), u);
        }
        return m;
    }

    /** unitCd 의 단위 정보로 orgLevel·orgDeptCd·orgFuncCd 를 채운다(SysUserMapper JOIN 과 같은 값). */
    private static SysUser user(String emp, String role, String grade, String pos, String unitCd, String status) {
        SysUser s = new SysUser();
        s.setEmpNo(emp);
        s.setName("n" + emp);
        s.setRole(role);
        s.setApprovalGrade(grade);
        s.setPositionTitle(pos);
        s.setStatus(status);
        s.setOrgUnitCd(unitCd);
        OrgUnit o = unitCd == null ? null : units().get(unitCd);
        if (o != null) {
            s.setOrgLevel(o.getUnitLevel());
            s.setOrgFuncCd(o.getFuncCd());
            s.setOrgDeptCd("TEAM".equals(o.getUnitLevel()) ? o.getParentCd() : "DEPT".equals(o.getUnitLevel()) ? o.getUnitCd() : null);
        }
        return s;
    }

    private static SysUser user(String emp, String role, String grade, String pos, String unitCd) {
        return user(emp, role, grade, pos, unitCd, "ACTIVE");
    }

    private static final SysUser CEO = user("1290574", "임원", "EXECUTIVE", "대표", "GRP_INST");
    private static final SysUser EXEC = user("1473958", "임원", "DEPT_HEAD", "본부장", "GRP_INST");
    private static final SysUser HEAD_A = user("2674805", "영업부장", "DEPT_HEAD", "부장", SALES);
    private static final SysUser HEAD_B = user("3806152", "영업부장", "DEPT_HEAD", "부장", BIZ);
    private static final SysUser LEAD_A = user("5047192", "영업팀장", "TEAM_LEAD", "팀장", "T_SALES_LOCAL");
    private static final SysUser MEMBER_A = user("3918264", "영업팀", "NONE", "대리", "T_SALES_LOCAL");
    private static final SysUser LEAD_B = user("4159283", "영업팀장", "TEAM_LEAD", "팀장", "T_BIZ_COURT");
    private static final SysUser DESIGNER_A = user("8470251", "디자이너", "NONE", "대리", "T_SALES_LOCAL");
    private static final SysUser IT_LEAD_TEAM = user("6295038", "전산팀장", "TEAM_LEAD", "팀장", "T_IT_LOCAL");
    private static final SysUser IT_HEAD = user("6731049", "전산팀장", "DEPT_HEAD", "부장", IT);
    private static final SysUser IT_MEMBER = user("4482971", "전산팀", "NONE", "대리", "T_IT_LOCAL");
    private static final SysUser IT_MEMBER_2 = user("8892046", "전산팀", "NONE", "대리", "T_IT_COURT");

    private static List<SysUser> everyone() {
        return new ArrayList<SysUser>(Arrays.asList(CEO, EXEC, HEAD_A, HEAD_B, LEAD_A, MEMBER_A, LEAD_B, DESIGNER_A,
                IT_LEAD_TEAM, IT_HEAD, IT_MEMBER, IT_MEMBER_2));
    }

    private static OrgScope.Reach on(SysUser me, String... scopes) {
        return OrgScope.reach(me, new OrgScope.Ctx(OrgScope.Mode.ON, everyone(), units()), Arrays.asList(scopes));
    }

    private static OrgScope.Reach broken(SysUser me) {
        return OrgScope.reach(me, new OrgScope.Ctx(OrgScope.Mode.BROKEN, everyone(), Collections.<String, OrgUnit>emptyMap()),
                Collections.<String>emptyList());
    }

    private static OrgScope.Reach off(SysUser me) {
        return OrgScope.reach(me, new OrgScope.Ctx(OrgScope.Mode.OFF, everyone(), null), Collections.<String>emptyList());
    }

    // ── 대표 판정(S4) ───────────────────────────────────────────────

    @Test
    public void 대표는_임원_EXECUTIVE_직위_대표_ACTIVE_넷이_모두_맞을_때만_전체다() {
        assertTrue(OrgScope.isCeo(CEO));
        assertEquals(OrgScope.Kind.ALL, on(CEO).kind);
        assertNull(on(CEO).deptCds);   // 부서 제한 없음
        assertEquals(OrgScope.B_CEO, on(CEO).viewBasis);
        // 영업부장 + EXECUTIVE + '대표'(시험 시드형)는 대표가 아니다
        SysUser seedLike = user("1473958", "영업부장", "EXECUTIVE", "대표", null);
        assertFalse(OrgScope.isCeo(seedLike));
        assertFalse(on(seedLike).all());
        // 임원 + DEPT_HEAD + '대표'
        assertFalse(OrgScope.isCeo(user("9000001", "임원", "DEPT_HEAD", "대표", "GRP_INST")));
        // '대표이사' 같은 비슷한 직위
        assertFalse(OrgScope.isCeo(user("9000002", "임원", "EXECUTIVE", "대표이사", "GRP_INST")));
        // 잠긴 대표
        SysUser locked = user("9000003", "임원", "EXECUTIVE", "대표", "GRP_INST", "LOCKED");
        assertFalse(OrgScope.isCeo(locked));
        assertEquals(OrgScope.Kind.NONE, on(locked).kind);
    }

    @Test
    public void 본부장은_임원_DEPT_HEAD_직위_본부장이다() {
        assertTrue(OrgScope.isExecHead(EXEC));
        assertFalse(OrgScope.isExecHead(CEO));
        assertFalse(OrgScope.isExecHead(user("9000004", "임원", "EXECUTIVE", "본부장", "GRP_INST")));
        assertFalse(OrgScope.isExecHead(HEAD_A));
    }

    // ── 켜짐(ON) ────────────────────────────────────────────────────

    @Test
    public void 켜짐_영업부장은_자기_부서만_본다() {
        OrgScope.Reach a = on(HEAD_A);
        assertEquals(OrgScope.Kind.DEPT, a.kind);
        assertEquals(Collections.singleton(SALES), a.deptCds);
        assertTrue(a.deptPeople.contains("3918264"));      // 팀원
        assertTrue(a.deptPeople.contains("2674805"));      // 본인
        assertFalse(a.deptPeople.contains("4159283"));     // 다른 부서 팀장
        assertTrue(a.headLike());
        assertFalse(a.all());
        OrgScope.Reach b = on(HEAD_B);
        assertEquals(Collections.singleton(BIZ), b.deptCds);
        assertTrue(b.deptPeople.contains("4159283"));
    }

    @Test
    public void 켜짐_소속이_없는_부장은_자기_자신만() {
        SysUser noUnit = user("2674805", "영업부장", "DEPT_HEAD", "부장", null);
        OrgScope.Reach r = on(noUnit);
        assertEquals(OrgScope.Kind.SELF, r.kind);
        assertTrue(r.deptCds.isEmpty());   // 어느 부서도 아님 — 목록·열람 모두 닫힘
        assertFalse(r.headLike());
    }

    @Test
    public void 켜짐_본부장은_지정_부서만_영업부서는_deptCds_IT는_itPeople() {
        OrgScope.Reach r = on(EXEC, SALES, IT);
        assertEquals(OrgScope.Kind.MULTI, r.kind);
        assertEquals(Collections.singleton(SALES), r.deptCds);
        assertTrue(r.itPeople.contains("4482971"));
        assertTrue(r.itPeople.contains("8892046"));
        assertTrue(r.itPeople.contains("6731049"));
        assertFalse(r.itPeople.contains("3918264"));
        assertEquals(OrgScope.B_EXEC, r.viewBasis);
        assertEquals(OrgScope.B_IT_EXEC, r.itBasis);
        assertTrue(r.headLike());
        assertFalse(r.all());
    }

    @Test
    public void 켜짐_범위가_없는_본부장과_본부장_아닌_임원은_자기_자신만() {
        assertEquals(OrgScope.Kind.SELF, on(EXEC).kind);
        assertEquals(OrgScope.Kind.SELF, on(user("9000005", "임원", "NONE", "과장", "GRP_INST")).kind);   // 대표·본부장 조합이 아닌 임원 — 넓히지 않음
        assertEquals(OrgScope.Kind.SELF, on(EXEC, "NOT_A_UNIT").kind);   // 알 수 없는 열람 부서 코드는 무시
        assertEquals(OrgScope.Kind.SELF, on(EXEC, "T_SALES_LOCAL").kind);   // DEPT 가 아닌 단위는 무시
    }

    @Test
    public void 켜짐_팀장은_자기_팀과_자기_부서_팀원은_자기_팀() {
        OrgScope.Reach lead = on(LEAD_A);
        assertEquals(OrgScope.Kind.TEAM, lead.kind);
        assertTrue(lead.team.contains("3918264"));
        assertTrue(lead.team.contains("5047192"));
        assertFalse(lead.team.contains("4159283"));
        assertEquals(Collections.singleton(SALES), lead.deptCds);
        OrgScope.Reach member = on(MEMBER_A);
        assertEquals(OrgScope.Kind.SELF, member.kind);
        assertEquals(lead.team, member.team);
    }

    @Test
    public void 켜짐_디자이너는_목록_거르기용_부서만() {
        OrgScope.Reach r = on(DESIGNER_A);
        assertEquals(OrgScope.Kind.SELF, r.kind);
        assertEquals(Collections.singleton(SALES), r.deptCds);
        assertFalse(r.headLike());
    }

    @Test
    public void 켜짐_IT_팀장은_자기_팀원_IT_부장은_자기_부서() {
        OrgScope.Reach team = on(IT_LEAD_TEAM);
        assertEquals(OrgScope.B_IT_LEAD, team.itBasis);
        assertTrue(team.itPeople.contains("4482971"));
        assertFalse(team.itPeople.contains("8892046"));   // 다른 IT 팀
        OrgScope.Reach head = on(IT_HEAD);
        assertEquals(OrgScope.B_IT_HEAD, head.itBasis);
        assertTrue(head.itPeople.contains("8892046"));
        assertTrue(head.itPeople.contains("4482971"));
        assertTrue(head.deptCds.isEmpty());   // 영업 건 목록에는 영향 없음
    }

    // ── BROKEN(S3 fail-closed) ──────────────────────────────────────

    @Test
    public void BROKEN은_대표를_포함해_전원_자기_자신만이다() {
        for (SysUser u : Arrays.asList(CEO, HEAD_A, EXEC, LEAD_A)) {
            OrgScope.Reach r = broken(u);
            assertEquals(u.getEmpNo(), OrgScope.Kind.SELF, r.kind);
            assertNotNull(r.deptCds);
            assertTrue(r.deptCds.isEmpty());
            assertFalse(r.all());
        }
    }

    // ── 꺼짐(OFF) = 옛 규칙 ─────────────────────────────────────────

    @Test
    public void 꺼짐_영업부장은_전체_부서_제한_없음() {
        OrgScope.Reach r = off(HEAD_A);
        assertEquals(OrgScope.Kind.ALL, r.kind);
        assertTrue(r.all());
        assertNull(r.deptCds);
        assertNull(r.deptPeople);
        assertFalse(r.on());
    }

    @Test
    public void 꺼짐_영업팀원_팀장은_부서_제한이_없다() {
        assertNull(off(LEAD_A).deptCds);
        assertNull(off(MEMBER_A).deptCds);
        assertEquals(OrgScope.Kind.SELF, off(MEMBER_A).kind);
        assertNull(off(DESIGNER_A).deptCds);
    }

    @Test
    public void 꺼짐_본부장은_넓은_범위를_얻지_못한다() {
        OrgScope.Reach r = off(EXEC);
        assertEquals(OrgScope.Kind.SELF, r.kind);
        assertFalse(r.headLike());
    }

    @Test
    public void 꺼짐_본부장과_대표_아닌_임원은_부서_제한이_null_이_아니라_빈_집합이다_security_M1() {
        for (SysUser u : Arrays.asList(EXEC, user("9000006", "임원", "NONE", "과장", "GRP_INST"),
                user("9000007", "임원", "EXECUTIVE", "대표이사", "GRP_INST"))) {
            OrgScope.Reach r = off(u);
            assertEquals(u.getEmpNo(), OrgScope.Kind.SELF, r.kind);
            assertNotNull(u.getEmpNo(), r.deptCds);   // null = 제한 없음으로 읽히므로 안 된다
            assertTrue(r.deptCds.isEmpty());
            assertNotNull(r.deptPeople);
            assertTrue(r.deptPeople.isEmpty());
            assertFalse(r.headLike());
            assertFalse(r.all());
        }
    }

    @Test
    public void 꺼짐_대표는_전체_부서_제한_없음_옛_고정_동작() {
        OrgScope.Reach r = off(CEO);
        assertEquals(OrgScope.Kind.ALL, r.kind);
        assertTrue(r.all());
        assertNull(r.deptCds);
        assertNull(r.deptPeople);
    }

    @Test
    public void 꺼짐_임원이_아닌_역할은_옛_모양_그대로_deptCds_null() {
        assertNull(off(HEAD_A).deptCds);
        assertNull(off(IT_LEAD_TEAM).deptCds);
        assertNull(off(IT_MEMBER).deptCds);
        assertNull(off(LEAD_A).deptCds);
    }
}
