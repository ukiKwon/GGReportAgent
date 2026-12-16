package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/** 기관 종류 → 소관 팀 판정(순수 함수, DB 없음). 사용자 12-16 확정: 팀 미배정·매핑 없는 팀은 어떤 종류도 불가(fail-closed), 영업부장만 제한 없음. */
public class GoalTeamScopeTest {

    private static SysUser user(String role, String team) {
        SysUser u = new SysUser();
        u.setRole(role); u.setOrgUnitCd(team);
        if (team != null) { u.setOrgLevel("TEAM"); u.setOrgDeptCd("D_TEST"); }   // 12-16 ④ — 부서·팀이 모두 지정된 팀원(사용 중 단위·사용 중 부모 부서)
        return u;
    }

    @Test public void 단위가_부서이거나_부모_부서가_없는_팀원은_불가() {
        SysUser dept = user("영업팀", "T_SALES_PUBLIC"); dept.setOrgLevel("DEPT");
        SysUser noParent = user("영업팀", "T_SALES_PUBLIC"); noParent.setOrgDeptCd(null);
        SysUser noLevel = user("영업팀", "T_SALES_PUBLIC"); noLevel.setOrgLevel(null);   // 폐기된 팀 — 매퍼가 사용 중 단위만 읽는다
        for (SysUser u : new SysUser[]{dept, noParent, noLevel}) {
            assertNull(GoalTeamScope.validTeam(u));
            assertTrue(GoalTeamScope.noTeam(u));
            for (String t : new String[]{"지자체", "공공기관", "기타", null}) assertFalse(GoalTeamScope.mayGoal(u, t));
        }
        assertEquals("T_SALES_PUBLIC", GoalTeamScope.validTeam(user("영업팀", "T_SALES_PUBLIC")));
        assertNull(GoalTeamScope.validTeam(null));
    }

    @Test public void 공공기관팀은_공공기관_교육청_지방공기업만() {
        SysUser u = user("영업팀", "T_SALES_PUBLIC");
        assertFalse(GoalTeamScope.mayGoal(u, "지자체"));
        assertTrue(GoalTeamScope.mayGoal(u, "공공기관"));
        assertTrue(GoalTeamScope.mayGoal(u, "교육청"));
        assertTrue(GoalTeamScope.mayGoal(u, "지방공기업"));
        assertFalse(GoalTeamScope.mayGoal(u, " 지자체 "));   // trim
        assertFalse(GoalTeamScope.mayGoal(u, "법원"));
        assertFalse(GoalTeamScope.mayGoal(u, "대학"));
        assertFalse(GoalTeamScope.mayGoal(u, "병원"));
    }

    @Test public void 빈_종류와_목록_밖_종류는_공용() {
        SysUser u = user("영업팀", "T_SALES_PUBLIC");
        assertTrue(GoalTeamScope.mayGoal(u, null));
        assertTrue(GoalTeamScope.mayGoal(u, ""));
        assertTrue(GoalTeamScope.mayGoal(u, "  "));
        assertTrue(GoalTeamScope.mayGoal(u, "기타"));
    }

    @Test public void 지자체팀장은_자기_팀_종류만() {
        SysUser u = user("영업팀장", "T_SALES_LOCAL");
        assertTrue(GoalTeamScope.mayGoal(u, "지자체"));
        assertFalse(GoalTeamScope.mayGoal(u, "공공기관"));
    }

    @Test public void 영업부장은_제한_없음() {
        SysUser u = user("영업부장", "D_INST_SALES");
        assertNull(GoalTeamScope.allowedTypes(u));
        for (String t : new String[]{"지자체", "공공기관", "교육청", "지방공기업", "법원", "대학", "병원", "기타", null}) assertTrue(GoalTeamScope.mayGoal(u, t));
        assertFalse(GoalTeamScope.noTeam(u));
        assertNull(GoalTeamScope.allowedTypes(user("영업부장", null)));   // 팀이 없어도 부장은 제한 없음
    }

    @Test public void 팀_미배정과_매핑_없는_팀은_어떤_종류도_불가() {
        for (SysUser u : new SysUser[]{user("영업팀", null), user("영업팀", "  "), user("영업팀", "T_IT_LOCAL"), user("영업팀장", "T_UNKNOWN")}) {
            assertNotNull(GoalTeamScope.allowedTypes(u));
            assertTrue(GoalTeamScope.allowedTypes(u).isEmpty());
            assertTrue(GoalTeamScope.noTeam(u));
            for (String t : new String[]{"지자체", "공공기관", "교육청", "지방공기업", "법원", "대학", "병원", "기타", "", null}) assertFalse(t + "", GoalTeamScope.mayGoal(u, t));
        }
    }

    @Test public void 사용자가_없으면_막음_제한_없음이_아니다() {
        assertNotNull(GoalTeamScope.allowedTypes(null));
        assertTrue(GoalTeamScope.allowedTypes(null).isEmpty());
        assertTrue(GoalTeamScope.noTeam(null));
        for (String t : new String[]{"지자체", "공공기관", "기타", "", null}) assertFalse(t + "", GoalTeamScope.mayGoal(null, t));
    }

    @Test public void 옛_이름_유형은_표준_종류로_접어_판정() {
        SysUser pub = user("영업팀", "T_SALES_PUBLIC");
        SysUser univ = user("영업팀", "T_BIZ_UNIV");
        SysUser hosp = user("영업팀", "T_BIZ_HOSP");
        assertTrue(GoalTeamScope.mayGoal(pub, "공기업"));      // 공기업 → 공공기관
        assertFalse(GoalTeamScope.mayGoal(univ, "공기업"));
        assertTrue(GoalTeamScope.mayGoal(univ, "대학교"));     // 대학교 → 대학
        assertFalse(GoalTeamScope.mayGoal(hosp, "대학교"));
        assertTrue(GoalTeamScope.mayGoal(hosp, "대학병원"));   // 대학병원 → 병원
        assertFalse(GoalTeamScope.mayGoal(univ, "대학병원"));
        assertTrue(GoalTeamScope.mayGoal(univ, " 대학교 "));   // trim 뒤 접기
        assertFalse(GoalTeamScope.mayGoal(user("영업팀", "T_SALES_LOCAL"), "공기업"));
    }

    @Test public void 접기_표의_값은_모두_표준_종류로_접힌다() {
        for (String v : GoalTeamScope.KIND_OF_TYPE.values()) assertTrue(v, GoalTeamScope.OWNED_TYPES.contains(v));
        assertEquals("공공기관", GoalTeamScope.fold("공기업"));
        assertEquals("대학", GoalTeamScope.fold("대학교"));
        assertEquals("병원", GoalTeamScope.fold("대학병원"));
        assertEquals("기타", GoalTeamScope.fold(" 기타 "));
        assertNull(GoalTeamScope.fold("  "));
    }

    @Test public void view_제한_걸린_공공기관팀() {
        Map<String, Object> v = GoalTeamScope.view(user("영업팀", "T_SALES_PUBLIC"), true);
        assertEquals(Boolean.TRUE, v.get("restricted"));
        assertEquals("T_SALES_PUBLIC", v.get("team_cd"));
        assertEquals("공공기관팀", v.get("team_name"));
        assertEquals(Arrays.asList("공공기관", "교육청", "지방공기업"), v.get("allowed_types"));
        assertEquals(Arrays.asList("지자체", "법원", "대학", "병원"), v.get("blocked_types"));
    }

    @Test public void view_팀_미배정은_제한_걸림_전체_종류_7개_막힘() {
        Map<String, Object> v = GoalTeamScope.view(user("영업팀", null), true);
        assertEquals(Boolean.TRUE, v.get("restricted"));
        assertEquals(new ArrayList<String>(), v.get("allowed_types"));
        Set<String> blocked = new HashSet<String>((List<String>) v.get("blocked_types"));
        assertEquals(new HashSet<String>(Arrays.asList("지자체", "공공기관", "교육청", "지방공기업", "법원", "대학", "병원")), blocked);
    }

    @Test public void view_적용_안_함이면_제한_없음() {
        Map<String, Object> v = GoalTeamScope.view(user("영업팀", "T_SALES_PUBLIC"), false);
        assertEquals(Boolean.FALSE, v.get("restricted"));
        assertNull(v.get("allowed_types"));
        assertTrue(((List<?>) v.get("blocked_types")).isEmpty());
        assertEquals(Boolean.FALSE, GoalTeamScope.view(user("영업부장", null), true).get("restricted"));
    }

    @Test public void ownerTeam_종류를_소관_팀_코드로_역매핑한다() {
        assertEquals("T_SALES_LOCAL", GoalTeamScope.ownerTeam("지자체"));
        assertEquals("T_SALES_PUBLIC", GoalTeamScope.ownerTeam("공공기관"));
        assertEquals("T_SALES_PUBLIC", GoalTeamScope.ownerTeam("교육청"));
        assertEquals("T_SALES_PUBLIC", GoalTeamScope.ownerTeam("지방공기업"));
        assertEquals("T_SALES_PUBLIC", GoalTeamScope.ownerTeam("공기업"));      // 접기
        assertEquals("T_BIZ_COURT", GoalTeamScope.ownerTeam("법원"));
        assertEquals("T_BIZ_UNIV", GoalTeamScope.ownerTeam(" 대학교 "));        // trim 뒤 접기
        assertEquals("T_BIZ_HOSP", GoalTeamScope.ownerTeam("대학병원"));
        assertNull(GoalTeamScope.ownerTeam("기타"));       // 소관 표 밖
        assertNull(GoalTeamScope.ownerTeam("자치구"));
        assertNull(GoalTeamScope.ownerTeam("  "));
        assertNull(GoalTeamScope.ownerTeam(null));
    }

    @Test public void 한_종류는_한_팀에만_속하고_팀_이름표가_빠지지_않는다() {
        Set<String> seen = new HashSet<String>();
        for (List<String> l : GoalTeamScope.TEAM_TYPES.values()) for (String t : l) assertTrue("겹침: " + t, seen.add(t));
        assertEquals(GoalTeamScope.TEAM_TYPES.keySet(), GoalTeamScope.TEAM_NAMES.keySet());
        assertEquals(7, GoalTeamScope.OWNED_TYPES.size());
    }
}
