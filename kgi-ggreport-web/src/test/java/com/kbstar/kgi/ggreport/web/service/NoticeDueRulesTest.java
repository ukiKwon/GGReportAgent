package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidCase;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** NEXT 120 ⑥ — 예상 공고일 지남 규칙(순수 로직). 화면 logic.effectiveBid·recordView 와 같은 순서·규칙. */
public class NoticeDueRulesTest {

    private static BidCase bid(String expected, String confirmed) {
        BidCase b = new BidCase();
        b.setExpectedDate(expected);
        b.setConfirmedDate(confirmed);
        return b;
    }

    private static Map<String, Object> rec(String status, String next) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("status_cd", status);
        m.put("next_check_date", next);
        return m;
    }

    @Test
    public void 확정_공고일이_있으면_공고가_남은_것이라_대상_아님() {
        assertNull(NoticeDueRules.expected(bid("2026-11-20", "2026-11-25"), "2026-10-01", 0, "2023-01-01", 3));
    }

    @Test
    public void 예상일은_T가_붙은_ISO_값도_앞_10자리로_읽는다() {
        assertArrayEquals(new String[]{"2026-11-20", "bid_case"},
                NoticeDueRules.expected(bid("2026-11-20T09:00:00+09:00", null), null, null, null, null));
    }

    @Test
    public void 기관_종료일은_확인됨이면_대상_아님_추정이면_institution() {
        assertNull(NoticeDueRules.expected(null, "2026-10-01", 1, null, null));
        assertArrayEquals(new String[]{"2026-10-01", "institution"}, NoticeDueRules.expected(null, "2026-10-01", 0, null, null));
        assertArrayEquals(new String[]{"2026-10-01", "institution"}, NoticeDueRules.expected(bid(null, null), "2026-10-01", null, null, null));
    }

    @Test
    public void 마지막_입찰에_주기를_더한_값은_cycle() {
        assertArrayEquals(new String[]{"2026-03-05", "cycle"}, NoticeDueRules.expected(null, null, null, "2023-03-05", 3));
        assertNull(NoticeDueRules.expected(null, null, null, "2023-03-05", 0));
        assertNull(NoticeDueRules.expected(null, null, null, "2023-03-05", 99));
        assertNull(NoticeDueRules.expected(null, null, null, "2023-03-05", null));
    }

    @Test
    public void 형식이_틀린_날짜는_없는_것으로_본다() {
        assertNull(NoticeDueRules.expected(bid("내일쯤", null), "미정", 0, "모름", 3));
        assertNull(NoticeDueRules.ymd("2026-13-45"));
        assertNull(NoticeDueRules.ymd(""));
        assertNull(NoticeDueRules.ymd(null));
    }

    @Test
    public void 공고_상태_기록이_확인을_대신하는지() {
        String today = "2026-11-29";
        assertTrue(NoticeDueRules.recordSettles(rec("IN_PROGRESS", null), today));
        assertTrue(NoticeDueRules.recordSettles(rec("CLOSED", null), today));
        assertTrue(NoticeDueRules.recordSettles(rec("NO_BID", null), today));
        assertTrue(NoticeDueRules.recordSettles(rec("DELAYED", "2026-11-30"), today));
        assertFalse(NoticeDueRules.recordSettles(rec("DELAYED", "2026-11-29"), today));   // 그날이 되면 다시 미처리
        assertFalse(NoticeDueRules.recordSettles(rec("DELAYED", null), today));
        assertFalse(NoticeDueRules.recordSettles(rec("MYSTERY", null), today));
        assertFalse(NoticeDueRules.recordSettles(null, today));
    }

    @Test
    public void 쪽지_아이디는_건과_예상일로_정해지고_40자_접두가_다르다() {
        String a = NoticeDueRules.noteId("bc-1", "2026-11-20");
        assertEquals(a, NoticeDueRules.noteId("bc-1", "2026-11-20"));
        assertNotEquals(a, NoticeDueRules.noteId("bc-1", "2026-11-21"));
        assertNotEquals(a, NoticeDueRules.noteId("bc-2", "2026-11-20"));
        assertEquals(40, a.length());
        assertTrue(a.startsWith("ntf-due-"));
        assertTrue(a.matches("ntf-due-[0-9a-f]{32}"));
    }
}
