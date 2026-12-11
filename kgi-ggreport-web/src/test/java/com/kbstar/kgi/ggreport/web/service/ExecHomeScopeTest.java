package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.ExecHomeUiIds;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import com.kbstar.kgi.ggreport.web.web.ExecHomeController;
import com.kbstar.kgi.ggreport.web.web.MenuGuard;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * NEXT 147 커밋 ① 순수 규칙 — 탭 대상 판정, 조회 기간 검증(security F10), 행 상태·미정 행·다음 일정, 화면·버튼 허용 목록(F8),
 * 감사 실패 500·서비스 403 의 거부 감사(@MockBean 없이 컨트롤러를 Mockito 로 세움 — PrepAuditIsolationTest 방식).
 */
public class ExecHomeScopeTest {

    private static final String TODAY = "2026-12-07";

    private static SysUser user(String role, String pos, String grade, String status) {
        SysUser u = new SysUser();
        u.setEmpNo("1000001");
        u.setRole(role);
        u.setPositionTitle(pos);
        u.setApprovalGrade(grade);
        u.setStatus(status);
        return u;
    }

    @Test
    public void 탭_대상은_대표_본부장_영업부장이고_잠긴_계정과_대표_아닌_임원은_아니다() {
        assertTrue(EventSchedules.execViewer(user("임원", "대표", "EXECUTIVE", "ACTIVE")));
        assertTrue(EventSchedules.execViewer(user("임원", "본부장", "DEPT_HEAD", "ACTIVE")));
        assertTrue(EventSchedules.execViewer(user("영업부장", "부장", "DEPT_HEAD", "ACTIVE")));
        assertFalse(EventSchedules.execViewer(user("영업부장", "부장", "DEPT_HEAD", "LOCKED")));
        assertFalse(EventSchedules.execViewer(user("임원", "전무", "EXECUTIVE", "ACTIVE")));
        assertFalse(EventSchedules.execViewer(user("임원", "대표", "DEPT_HEAD", "ACTIVE")));
        assertFalse(EventSchedules.execViewer(user("영업팀장", "팀장", "TEAM_LEAD", "ACTIVE")));
        assertFalse(EventSchedules.execViewer(user("영업팀", "대리", "NONE", "ACTIVE")));
        assertFalse(EventSchedules.execViewer(null));
    }

    @Test
    public void 기간은_기본값이_있고_엄격하게_검사하며_입력값을_되풀이하지_않는다() {
        assertArrayEquals(new String[]{"2026-11-06", "2027-04-06"}, EventSchedules.range(null, null, TODAY));
        assertArrayEquals(new String[]{"2026-01-01", "2027-01-02"}, EventSchedules.range("2026-01-01", "2027-01-02", TODAY));   // 366일
        String[][] bad = {{"2026-01-01", null}, {null, "2026-01-01"}, {"2026-12-10", "2026-12-01"}, {"2026-01-01", "2027-01-03"},
                {"2026-02-30", "2026-03-01"}, {"2026-2-1", "2026-03-01"}, {" 2026-01-01", "2026-03-01"}, {"", "2026-03-01"},
                {"2099-01-02<script>", "2099-01-03"}};
        for (String[] b : bad) {
            try {
                EventSchedules.range(b[0], b[1], TODAY);
                fail("400 이어야 한다: " + b[0] + "~" + b[1]);
            } catch (ApiException e) {
                assertEquals(400, e.getStatus());
                Map<?, ?> d = (Map<?, ?>) e.getDetailObject();
                assertEquals(EventSchedules.BAD_RANGE, d.get("code"));
                String msg = String.valueOf(d.get("message"));
                if (b[0] != null && !b[0].isEmpty()) { assertFalse(msg.contains(b[0].trim())); }
                if (b[1] != null) { assertFalse(msg.contains(b[1])); }
            }
        }
    }

    @Test
    public void 행_상태와_완료_판정() {
        assertEquals("CANCELLED", EventSchedules.eventStatus("2026-12-20", false, TODAY, "DROPPED"));
        assertEquals("CANCELLED", EventSchedules.eventStatus(null, false, TODAY, "DROPPED"));
        assertEquals("PAST", EventSchedules.eventStatus("2026-12-01", false, TODAY, "DROPPED"));
        assertEquals("TBD", EventSchedules.eventStatus(null, true, TODAY, "ACTIVE"));
        assertEquals("UNSET", EventSchedules.eventStatus(null, false, TODAY, "ACTIVE"));
        assertEquals("SCHEDULED", EventSchedules.eventStatus(TODAY, false, TODAY, "ACTIVE"));
        assertEquals("PAST", EventSchedules.eventStatus("2026-12-06", false, TODAY, "CONTRACTED"));
        assertTrue(EventSchedules.completed("DROPPED"));
        assertTrue(EventSchedules.completed("CONTRACTED"));
        assertFalse(EventSchedules.completed("ACTIVE"));
        assertFalse(EventSchedules.completed("STOPPED"));
    }

    @Test
    public void 날짜_없는_행은_대상이거나_미정일_때만_PT_협약식은_안_보인다() {
        assertFalse(EventSchedules.undatedVisible("PT", "TARGET", true));
        assertFalse(EventSchedules.undatedVisible("CEREMONY", null, false));
        assertTrue(EventSchedules.undatedVisible("FIN_COMMITTEE", "TARGET", false));
        assertTrue(EventSchedules.undatedVisible("BOARD", "UNKNOWN", true));
        assertFalse(EventSchedules.undatedVisible("BIZ_COMMITTEE", "UNKNOWN", false));
        assertTrue(EventSchedules.undatedVisible("BIZ_COMMITTEE", "TARGET", false));
    }

    @Test
    public void 다음_일정은_오늘_이후_가장_이른_행사() {
        Map<String, String> d = new HashMap<String, String>();
        d.put("BOARD", "2026-12-10");
        d.put("PT", "2026-12-09");
        d.put("FIN_COMMITTEE", "2026-12-01");
        assertArrayEquals(new String[]{"PT", "2026-12-09"}, EventSchedules.nextEvent(d, TODAY));
        d.put("RATE_PRE", TODAY);   // 숨긴 옛 행사 — 날짜가 있어도 다음 일정이 아니다(12-11 사용자)
        assertArrayEquals(new String[]{"PT", "2026-12-09"}, EventSchedules.nextEvent(d, TODAY));
        Map<String, String> past = new HashMap<String, String>();
        past.put("PT", "2026-12-01");
        assertNull(EventSchedules.nextEvent(past, TODAY));
    }

    @Test
    public void 행사_코드와_날짜_자르기() {
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD", "PT", "CEREMONY"}) {
            assertTrue(s, EventSchedules.isEventStep(s));
        }
        assertFalse(EventSchedules.isEventStep("RATE_PRE"));
        assertNull(EventSchedules.eventOf("RATE_PRE"));
        assertFalse(EventSchedules.STAGE_EVENTS.contains("RATE_PRE"));
        assertFalse(EventSchedules.LABEL.containsKey("RATE_PRE"));
        assertFalse(EventSchedules.isEventStep("RESULT"));
        assertFalse(EventSchedules.isEventStep("CK_PT"));
        assertFalse(EventSchedules.isEventStep(null));
        assertEquals("2026-12-10", EventSchedules.ymd("2026-12-10T00:00:00+09:00"));
        assertNull(EventSchedules.ymd("12/10/2026"));
        assertNull(EventSchedules.ymd(null));
    }

    @Test
    public void 화면_버튼은_끝점별_짝만_유효하다() {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.addHeader(BoardUiIds.H_SCREEN, "exec_home");
        r.addHeader(BoardUiIds.H_BUTTON, "tab_open");
        BoardUiIds.Ui ok = ExecHomeUiIds.of(r, ExecHomeUiIds.CASES);
        assertTrue(ok.isValid());
        assertEquals("tab_open", ok.getButton());
        BoardUiIds.Ui wrongEndpoint = ExecHomeUiIds.of(r, ExecHomeUiIds.EVENTS);   // exec_home 의 행사 조회는 auto_popup·summary_open 만
        assertFalse(wrongEndpoint.isValid());
        assertEquals("UNKNOWN", wrongEndpoint.getButton());
        MockHttpServletRequest x = new MockHttpServletRequest();
        x.addHeader(BoardUiIds.H_SCREEN, "prep_dashboard");
        x.addHeader(BoardUiIds.H_BUTTON, "refresh");
        BoardUiIds.Ui other = ExecHomeUiIds.of(x, ExecHomeUiIds.CASES);
        assertEquals("UNKNOWN", other.getScreen());
        assertFalse(other.isValid());
    }

    // ── 컨트롤러 감사(Mockito) ──────────────────────────────────

    private static MockHttpServletRequest req() {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.addHeader(Actor.HEADER, "1290574");
        r.addHeader(BoardUiIds.H_SCREEN, "exec_home");
        r.addHeader(BoardUiIds.H_BUTTON, "tab_open");
        return r;
    }

    @Test
    public void 성공_감사가_터지면_500으로_올라가고_ERROR_줄을_시도한다() {
        ExecHomeService svc = mock(ExecHomeService.class);
        PrepAudit audit = mock(PrepAudit.class);
        MenuGuard guard = mock(MenuGuard.class);
        SysUser me = user("임원", "대표", "EXECUTIVE", "ACTIVE");
        when(guard.requireActiveUser(any(HttpServletRequest.class))).thenReturn(me);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("rows", new ArrayList<Object>());
        List<String[]> audited = new ArrayList<String[]>();
        audited.add(new String[]{"bc-0001", "WRITING"});
        when(svc.cases(me)).thenReturn(new ExecHomeService.Result(body, audited, "SCOPE_ALL"));
        IllegalStateException boom = new IllegalStateException("db-secret");
        doThrow(boom).when(audit).recordList(any(), any(), any(), any(), any(), any());
        ExecHomeController ctl = new ExecHomeController(svc, audit, guard);
        try {
            ctl.cases(req());
            fail("감사 실패는 예외로 올라가야 한다(500)");
        } catch (IllegalStateException e) {
            assertSame(boom, e);
        }
        verify(audit).record(eq("NONE"), eq(ExecHomeService.ACT_CASES), eq("ERROR"), eq("NONE"), eq("SCOPE_ALL"),
                any(Actor.class), any(BoardUiIds.Ui.class));
    }

    @Test
    public void 서비스_403은_거부_감사와_접근_이력을_남긴다() {
        ExecHomeService svc = mock(ExecHomeService.class);
        PrepAudit audit = mock(PrepAudit.class);
        MenuGuard guard = mock(MenuGuard.class);
        SysUser me = user("영업팀", "대리", "NONE", "ACTIVE");
        when(guard.requireActiveUser(any(HttpServletRequest.class))).thenReturn(me);
        when(guard.denied(any(HttpServletRequest.class), any(ApiException.class))).thenAnswer(inv -> inv.getArgument(1));
        ApiException deny = new ApiException(403, ExecHomeService.DENY);
        when(svc.cases(me)).thenThrow(deny);
        ExecHomeController ctl = new ExecHomeController(svc, audit, guard);
        try {
            ctl.cases(req());
            fail("403 이어야 한다");
        } catch (ApiException e) {
            assertSame(deny, e);
        }
        verify(guard).denied(any(HttpServletRequest.class), eq(deny));
        verify(audit).record(eq("NONE"), eq(ExecHomeService.ACT_CASES), eq("DENIED"), eq("NONE"), eq(null),
                any(Actor.class), any(BoardUiIds.Ui.class));
    }
}
