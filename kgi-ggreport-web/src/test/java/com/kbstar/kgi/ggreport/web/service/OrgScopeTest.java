package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    // ── 12-14 이력 범위(ProposalAccess.historyTeam) — 184 U1~U8 + S1(IT 부장 하위 팀) ──────────────

    private static OrgScope.Ctx ctxOf(OrgScope.Mode mode, List<SysUser> all, Map<String, OrgUnit> units) {
        return new OrgScope.Ctx(mode, all, units);
    }

    private static Set<String> setOf(String... x) {
        return new HashSet<String>(Arrays.asList(x));
    }

    private static Set<String> histTeam(SysUser me, String kind, OrgScope.Ctx c) {
        return ProposalAccess.historyTeam(me, kind, c);
    }

    @Test
    public void U1_켜짐_디자이너는_같은_단위의_디자이너만_묶인다() {
        SysUser d2 = user("8470252", "디자이너", "NONE", "사원", "T_SALES_LOCAL");
        SysUser d2inactive = user("8470253", "디자이너", "NONE", "사원", "T_SALES_LOCAL", "INACTIVE");   // U8 — 비활성도 포함(옛 담당의 건)
        SysUser d3 = user("8470254", "디자이너", "NONE", "사원", "T_BIZ_COURT");
        List<SysUser> all = everyone();
        all.addAll(Arrays.asList(d2, d2inactive, d3));
        Set<String> t = histTeam(DESIGNER_A, ProposalAccess.KIND_DS, ctxOf(OrgScope.Mode.ON, all, units()));
        assertEquals(setOf(DESIGNER_A.getEmpNo(), "8470252", "8470253"), t);   // d3(다른 단위)·MEMBER_A(영업팀, 종류 다름) 없음
    }

    @Test
    public void U2_켜짐_전산팀원과_전산팀장은_같은_팀_단위끼리_묶이고_형제_팀은_빠진다() {
        OrgScope.Ctx c = ctxOf(OrgScope.Mode.ON, everyone(), units());
        Set<String> expect = setOf(IT_MEMBER.getEmpNo(), IT_LEAD_TEAM.getEmpNo());
        assertEquals(expect, histTeam(IT_MEMBER, ProposalAccess.KIND_IT, c));
        assertEquals(expect, histTeam(IT_LEAD_TEAM, ProposalAccess.KIND_IT, c));   // 팀장도 TEAM 단위 — 하위 팀 개념 없음
        assertFalse(histTeam(IT_MEMBER, ProposalAccess.KIND_IT, c).contains(IT_MEMBER_2.getEmpNo()));
    }

    @Test
    public void U3_S1_IT_부장은_산하_팀_전산_사람까지_조건_밖_부서_직원은_같은_단위만() {
        OrgScope.Ctx c = ctxOf(OrgScope.Mode.ON, everyone(), units());
        Set<String> head = histTeam(IT_HEAD, ProposalAccess.KIND_IT, c);
        assertEquals(setOf(IT_HEAD.getEmpNo(), IT_LEAD_TEAM.getEmpNo(), IT_MEMBER.getEmpNo(), IT_MEMBER_2.getEmpNo()), head);   // 영업·디자이너 없음
        // DEPT 소속 일반 전산팀원(부장 아님) = 정확히 같은 단위(부장·자기)만 — 산하 팀 사람은 안 본다
        SysUser deptMember = user("9100001", "전산팀", "NONE", "대리", IT);
        List<SysUser> all = everyone();
        all.add(deptMember);
        assertEquals(setOf("9100001", IT_HEAD.getEmpNo()),
                histTeam(deptMember, ProposalAccess.KIND_IT, ctxOf(OrgScope.Mode.ON, all, units())));
        // DEPT 소속이지만 팀장급(단계 1)인 전산팀장 — 부장 판정(단계 ≥ 2) 미달이라 같은 단위만
        SysUser deptLead = user("9100002", "전산팀장", "TEAM_LEAD", "팀장", IT);
        all.add(deptLead);
        Set<String> lead = histTeam(deptLead, ProposalAccess.KIND_IT, ctxOf(OrgScope.Mode.ON, all, units()));
        assertTrue(lead.contains("9100002") && lead.contains(IT_HEAD.getEmpNo()) && lead.contains("9100001"));
        assertFalse(lead.contains(IT_MEMBER.getEmpNo()) || lead.contains(IT_MEMBER_2.getEmpNo()));
    }

    @Test
    public void S1_사용_중지_하위_단위의_사람은_부장_묶음에서_빠진다() {
        Map<String, OrgUnit> u = units();
        u.remove("T_IT_COURT");   // 켜짐 ctx 는 사용 중 단위만 싣는다 — 중지 = 없음
        Set<String> head = histTeam(IT_HEAD, ProposalAccess.KIND_IT, ctxOf(OrgScope.Mode.ON, everyone(), u));
        assertTrue(head.contains(IT_MEMBER.getEmpNo()));
        assertFalse(head.contains(IT_MEMBER_2.getEmpNo()));
        // 형제 팀 사람이 팀 단위 전산팀원에게 보이지 않음은 U2 가 본다
    }

    @Test
    public void U4_꺼짐은_본인만이다() {
        OrgScope.Ctx c = ctxOf(OrgScope.Mode.OFF, everyone(), null);
        assertEquals(setOf(DESIGNER_A.getEmpNo()), histTeam(DESIGNER_A, ProposalAccess.KIND_DS, c));
        assertEquals(setOf(IT_MEMBER.getEmpNo()), histTeam(IT_MEMBER, ProposalAccess.KIND_IT, c));
        assertEquals(setOf(IT_HEAD.getEmpNo()), histTeam(IT_HEAD, ProposalAccess.KIND_IT, c));   // 꺼짐에서는 IT 부장도 하위 팀을 넓히지 않는다
    }

    @Test
    public void U5_깨짐_비활성_종류_불일치_null_입력은_빈_집합이다() {
        OrgScope.Ctx broken = ctxOf(OrgScope.Mode.BROKEN, everyone(), Collections.<String, OrgUnit>emptyMap());
        assertTrue(histTeam(DESIGNER_A, ProposalAccess.KIND_DS, broken).isEmpty());
        OrgScope.Ctx on = ctxOf(OrgScope.Mode.ON, everyone(), units());
        SysUser gone = user("8470259", "디자이너", "NONE", "사원", "T_SALES_LOCAL", "INACTIVE");
        assertTrue(histTeam(gone, ProposalAccess.KIND_DS, on).isEmpty());
        assertTrue("종류 불일치", histTeam(DESIGNER_A, ProposalAccess.KIND_IT, on).isEmpty());
        assertTrue("kind null", histTeam(DESIGNER_A, null, on).isEmpty());
        assertTrue("ctx null", histTeam(DESIGNER_A, ProposalAccess.KIND_DS, null).isEmpty());
        assertTrue("me null", histTeam(null, ProposalAccess.KIND_DS, on).isEmpty());
        assertTrue("영업 역할", histTeam(MEMBER_A, ProposalAccess.KIND_DS, on).isEmpty());
    }

    @Test
    public void U6_켜짐인데_단위가_없거나_사용_중지면_본인만이다() {
        SysUser noUnit = user("8470260", "디자이너", "NONE", "사원", null);
        assertEquals(setOf("8470260"), histTeam(noUnit, ProposalAccess.KIND_DS, ctxOf(OrgScope.Mode.ON, everyone(), units())));
        SysUser stopped = user("8470261", "디자이너", "NONE", "사원", "T_BIZ_COURT");
        Map<String, OrgUnit> u = units();
        u.remove("T_BIZ_COURT");   // 사용 중지 단위 — ctx 에 없음
        List<SysUser> all = everyone();
        all.add(stopped);
        all.add(user("8470262", "디자이너", "NONE", "사원", "T_BIZ_COURT"));
        assertEquals(setOf("8470261"), histTeam(stopped, ProposalAccess.KIND_DS, ctxOf(OrgScope.Mode.ON, all, u)));
        // GROUP 수준 단위(TEAM·DEPT 아님)도 본인만
        SysUser grp = user("8470263", "디자이너", "NONE", "사원", "GRP_INST");
        List<SysUser> all2 = everyone();
        all2.add(grp);
        all2.add(user("8470264", "디자이너", "NONE", "사원", "GRP_INST"));
        assertEquals(setOf("8470263"), histTeam(grp, ProposalAccess.KIND_DS, ctxOf(OrgScope.Mode.ON, all2, units())));
    }

    @Test
    public void U7_켜짐인데_전산_역할이_영업_단위에_있으면_빈_집합이다() {
        SysUser wrong = user("9100003", "전산팀", "NONE", "대리", "T_SALES_LOCAL");   // proposalMember 아님(소속 기능 SALES)
        List<SysUser> all = everyone();
        all.add(wrong);
        assertTrue(histTeam(wrong, ProposalAccess.KIND_IT, ctxOf(OrgScope.Mode.ON, all, units())).isEmpty());
    }

    @Test
    public void U9_인원이_상한을_넘으면_본인만이다() {
        List<SysUser> all = everyone();
        for (int i = 0; i < ProposalAccess.HISTORY_PEER_MAX; i++) {
            all.add(user(String.format("84%05d", i), "디자이너", "NONE", "사원", "T_SALES_LOCAL"));
        }
        assertEquals(setOf(DESIGNER_A.getEmpNo()), histTeam(DESIGNER_A, ProposalAccess.KIND_DS, ctxOf(OrgScope.Mode.ON, all, units())));
    }
}
