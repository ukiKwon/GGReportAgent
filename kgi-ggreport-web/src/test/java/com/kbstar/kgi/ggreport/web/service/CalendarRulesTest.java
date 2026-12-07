package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * NEXT 152 — 머리 띠 [주요 일정] 달력(CalendarService)의 순수 규칙(스프링·DB 없음): 달 격자, 달·범위 값 검증, 역할 판정 순서, 엄격한 날짜.
 * 등장인물은 모두 가상이다.
 */
public class CalendarRulesTest {

    private static SysUser user(String role, String grade, String position) {
        SysUser u = new SysUser();
        u.setEmpNo("0000000");
        u.setRole(role);
        u.setApprovalGrade(grade);
        u.setPositionTitle(position);
        u.setStatus("ACTIVE");
        return u;
    }

    private static String codeOf(ApiException e) {
        assertEquals(400, e.getStatus());
        Object d = e.getDetailObject();
        assertTrue(String.valueOf(d), d instanceof Map);
        return String.valueOf(((Map<?, ?>) d).get("code"));
    }

    @Test
    public void 달_격자는_일요일부터_토요일까지() {
        assertArrayEquals(new String[]{"2026-12", "2026-11-29", "2027-01-02"}, CalendarService.monthRange("2026-12", "2026-01-15"));
        assertArrayEquals(new String[]{"2026-02", "2026-02-01", "2026-02-28"}, CalendarService.monthRange("2026-02", "2026-12-07"));   // 일요일 시작·4주
        assertArrayEquals(new String[]{"2026-12", "2026-11-29", "2027-01-02"}, CalendarService.monthRange(null, "2026-12-07"));
    }

    @Test
    public void 달_형식이_틀리면_400_BAD_MONTH이고_입력을_되풀이하지_않는다() {
        for (String bad : new String[]{"2026-13", "2026-1", "26-12", "2026-12-01", " 2026-12", "1999-12", "2026-00", ""}) {
            try {
                CalendarService.monthRange(bad, "2026-12-07");
                fail("통과하면 안 된다: [" + bad + "]");
            } catch (ApiException e) {
                assertEquals("BAD_MONTH", codeOf(e));
                String message = String.valueOf(((Map<?, ?>) e.getDetailObject()).get("message"));
                if (!bad.isEmpty()) { assertFalse("입력을 되풀이했다: " + message, message.contains(bad)); }
            }
        }
    }

    @Test
    public void 범위값은_mine_team만() {
        assertNull(CalendarService.scopeOf(null));
        assertEquals("team", CalendarService.scopeOf("team"));
        assertEquals("mine", CalendarService.scopeOf("mine"));
        for (String bad : new String[]{"TEAM", "dept", ""}) {
            try {
                CalendarService.scopeOf(bad);
                fail("통과하면 안 된다: [" + bad + "]");
            } catch (ApiException e) {
                assertEquals("BAD_SCOPE", codeOf(e));
            }
        }
    }

    @Test
    public void 역할_판정_순서() {
        assertEquals(CalendarService.K_REACH, CalendarService.kindOf(user("임원", "EXECUTIVE", "대표"), false));
        assertEquals(CalendarService.K_REACH, CalendarService.kindOf(user("임원", "DEPT_HEAD", "본부장"), false));
        assertEquals(CalendarService.K_REACH, CalendarService.kindOf(user("영업부장", "DEPT_HEAD", "부장"), false));
        assertEquals(CalendarService.K_SALES, CalendarService.kindOf(user("영업팀장", "TEAM_LEAD", "팀장"), false));
        assertEquals(CalendarService.K_SALES, CalendarService.kindOf(user("영업팀", "NONE", "사원"), false));
        assertEquals("영업 직원은 admin 이어도 영업 범위를 유지한다", CalendarService.K_SALES, CalendarService.kindOf(user("영업팀", "NONE", "사원"), true));
        assertEquals("대표·본부장 조합이 아닌 임원은 admin 이어도 닫힘", CalendarService.K_NONE, CalendarService.kindOf(user("임원", "DEPT_HEAD", "부장"), true));
        assertEquals(CalendarService.K_ADMIN, CalendarService.kindOf(user("전산팀", "NONE", "대리"), true));
        assertEquals(CalendarService.K_ADMIN, CalendarService.kindOf(user("전산팀장", "TEAM_LEAD", "과장"), true));
        assertEquals("전산팀이 관리자가 아니면 제안서 담당자 규칙", CalendarService.K_PROP, CalendarService.kindOf(user("전산팀", "NONE", "대리"), false));
        assertEquals(CalendarService.K_PROP, CalendarService.kindOf(user("디자이너", "NONE", "사원"), false));
        assertEquals("security M2 — 디자이너는 관리자 메뉴가 켜져도 관리자가 아니다", CalendarService.K_PROP, CalendarService.kindOf(user("디자이너", "NONE", "사원"), true));
        assertEquals(CalendarService.K_FIN, CalendarService.kindOf(user("예산팀", "NONE", "대리"), false));
        assertEquals(CalendarService.K_FIN, CalendarService.kindOf(user("예산팀장", "TEAM_LEAD", "과장"), false));
        assertEquals("security M2 — 예산팀은 관리자 메뉴가 켜져도 재무", CalendarService.K_FIN, CalendarService.kindOf(user("예산팀", "NONE", "대리"), true));
        assertEquals(CalendarService.K_NONE, CalendarService.kindOf(user("사업팀", "NONE", "사원"), false));
        assertEquals("security M2 — 사업팀은 관리자 메뉴가 켜져도 닫힘", CalendarService.K_NONE, CalendarService.kindOf(user("사업팀", "NONE", "사원"), true));
        assertEquals(CalendarService.K_NONE, CalendarService.kindOf(null, true));
    }

    @Test
    public void 날짜는_엄격() {
        assertEquals("2026-12-07", CalendarService.day("2026-12-07"));
        assertEquals("2026-12-07", CalendarService.day(" 2026-12-07 "));
        assertNull(CalendarService.day("2026-02-30"));
        assertNull(CalendarService.day("2027"));
        assertNull(CalendarService.day(null));
    }

    @Test
    public void 시험용_줄_상한의_기본값은_ITEM_CAP() {
        assertEquals(CalendarService.ITEM_CAP, CalendarService.itemCap);
    }
}
