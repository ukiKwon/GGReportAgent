package com.kbstar.kgi.ggreport.web.support;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 결재자 자동 결정의 조직 분기(조직 개편 U2, security S3·Q5) — DB 없이.
 * 꺼짐(orgOn=false)은 옛 결과와 같고, 켜짐에서만 소속 분기가 붙는다. 임원은 스위치와 무관하게 결재 후보에서 빠진다.
 */
public class ApproverRulesOrgTest {

    private static SysUser u(String emp, String role, String grade, String pos, String unitCd, String level, String dept) {
        SysUser s = new SysUser();
        s.setEmpNo(emp);
        s.setName("n" + emp);
        s.setRole(role);
        s.setApprovalGrade(grade);
        s.setPositionTitle(pos);
        s.setStatus("ACTIVE");
        s.setOrgUnitCd(unitCd);
        s.setOrgLevel(level);
        s.setOrgDeptCd(dept);
        return s;
    }

    private static final SysUser MEMBER_A = u("1000001", "영업팀", "NONE", "대리", "T_A", "TEAM", "D_A");
    private static final SysUser LEAD_A = u("1000002", "영업팀장", "TEAM_LEAD", "팀장", "T_A", "TEAM", "D_A");
    private static final SysUser LEAD_B = u("1000003", "영업팀장", "TEAM_LEAD", "팀장", "T_B", "TEAM", "D_B");
    private static final SysUser HEAD_A = u("1000004", "영업부장", "DEPT_HEAD", "부장", "D_A", "DEPT", "D_A");
    private static final SysUser HEAD_B = u("1000005", "영업부장", "DEPT_HEAD", "부장", "D_B", "DEPT", "D_B");
    private static final SysUser EXEC = u("1000006", "임원", "DEPT_HEAD", "본부장", "G", "GROUP", null);
    private static final SysUser CEO = u("1000007", "임원", "EXECUTIVE", "대표", "G", "GROUP", null);
    private static final SysUser DESIGNER_A = u("1000008", "디자이너", "NONE", "대리", "D_A", "DEPT", "D_A");

    private static final List<SysUser> ALL = Arrays.asList(MEMBER_A, LEAD_A, LEAD_B, HEAD_A, HEAD_B, EXEC, CEO, DESIGNER_A);

    @Test
    public void 꺼짐은_옛_결과와_같다() {
        ApproverRules.Result off = ApproverRules.resolve(MEMBER_A, ALL, false);
        ApproverRules.Result legacy = ApproverRules.resolve(MEMBER_A, ALL);
        assertEquals(legacy.getState(), off.getState());
        assertEquals(legacy.getCandidates(), off.getCandidates());
        // 꺼짐에서 팀원 → 같은 '영업' 팀의 팀장 둘(소속은 보지 않음) → 모호
        assertEquals(ApproverRules.State.AMBIGUOUS, off.getState());
        // 꺼짐에서 팀장 → 부장급 후보가 부장 둘 → 모호(임원은 후보에서 빠진다)
        assertEquals(ApproverRules.State.AMBIGUOUS, ApproverRules.resolve(LEAD_A, ALL, false).getState());
        assertFalse(ApproverRules.resolve(LEAD_A, ALL, false).getCandidates().contains("1000006"));
    }

    @Test
    public void 임원은_스위치와_무관하게_결재_후보에서_제외된다() {
        // 대표급 후보(대표 1명)뿐인 부장 → 후보 없음(대표는 결재하지 않는다)
        List<SysUser> only = Arrays.asList(HEAD_A, CEO);
        assertEquals(ApproverRules.State.NONE, ApproverRules.resolve(HEAD_A, only, false).getState());
        assertEquals(ApproverRules.State.TOP, ApproverRules.resolve(HEAD_A, only, true).getState());   // 켜짐은 부장이 끝
        // 팀장 → 부장급 후보에 본부장(임원)은 들지 않는다
        List<SysUser> withExec = Arrays.asList(LEAD_A, HEAD_A, EXEC);
        ApproverRules.Result r = ApproverRules.resolve(LEAD_A, withExec, false);
        assertEquals(ApproverRules.State.OK, r.getState());
        assertEquals("1000004", r.getEmpNo());
    }

    @Test
    public void 켜짐_부장_본부장_대표는_결재선의_끝이다() {
        assertEquals(ApproverRules.State.TOP, ApproverRules.resolve(HEAD_A, ALL, true).getState());
        assertEquals(ApproverRules.State.TOP, ApproverRules.resolve(EXEC, ALL, true).getState());
        assertEquals(ApproverRules.State.TOP, ApproverRules.resolve(CEO, ALL, true).getState());
        assertTrue(ApproverRules.isLineTop(HEAD_A));
        assertTrue(ApproverRules.isLineTop(EXEC));
        assertFalse(ApproverRules.isLineTop(LEAD_A));
    }

    @Test
    public void 켜짐_팀장은_자기_부서_부장만_다른_부서_부장이_있어도() {
        ApproverRules.Result a = ApproverRules.resolve(LEAD_A, ALL, true);
        assertEquals(ApproverRules.State.OK, a.getState());
        assertEquals("1000004", a.getEmpNo());
        ApproverRules.Result b = ApproverRules.resolve(LEAD_B, ALL, true);
        assertEquals("1000005", b.getEmpNo());
    }

    @Test
    public void 켜짐_팀원은_같은_팀_단위_팀장만() {
        ApproverRules.Result r = ApproverRules.resolve(MEMBER_A, ALL, true);
        assertEquals(ApproverRules.State.OK, r.getState());
        assertEquals("1000002", r.getEmpNo());
    }

    @Test
    public void 켜짐_소속이_없으면_후보가_없다() {
        SysUser noUnit = u("1000009", "영업팀", "NONE", "대리", null, null, null);
        assertEquals(ApproverRules.State.NONE, ApproverRules.resolve(noUnit, ALL, true).getState());
        SysUser leadNoUnit = u("1000010", "영업팀장", "TEAM_LEAD", "팀장", null, null, null);
        assertEquals(ApproverRules.State.NONE, ApproverRules.resolve(leadNoUnit, ALL, true).getState());
    }

    @Test
    public void sameTeamUnit은_DEPT_소속_디자이너면_그_부서_아래_팀장() {
        assertTrue(ApproverRules.sameTeamUnit(DESIGNER_A, LEAD_A));
        assertFalse(ApproverRules.sameTeamUnit(DESIGNER_A, LEAD_B));
        assertTrue(ApproverRules.sameTeamUnit(MEMBER_A, LEAD_A));
        assertFalse(ApproverRules.sameTeamUnit(MEMBER_A, LEAD_B));
    }

    @Test
    public void headOfDept는_상신자_부서를_모르면_거짓() {
        assertTrue(ApproverRules.headOfDept(LEAD_A, HEAD_A));
        assertFalse(ApproverRules.headOfDept(LEAD_A, HEAD_B));
        SysUser noDept = u("1000011", "영업팀장", "TEAM_LEAD", "팀장", null, null, null);
        assertFalse(ApproverRules.headOfDept(noDept, HEAD_A));
    }
}
