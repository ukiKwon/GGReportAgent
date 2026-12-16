package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** 공고 상태 기록 '공고 기간'(12-16) 순수 규칙 — 시작일의 성격·마감일 읽기. DB 없음. */
public class NoticePeriodTest {

    private static final String TODAY = "2026-12-16";

    @Test
    public void 진행_중_또는_종료는_오늘_이전_날짜가_확정_공고일() {
        assertEquals("confirmed", NoticePeriod.startKind("IN_PROGRESS", TODAY, false, TODAY));
        assertEquals("confirmed", NoticePeriod.startKind("IN_PROGRESS", "2026-12-01", false, TODAY));
        assertEquals("confirmed", NoticePeriod.startKind("CLOSED", "2026-12-15", false, TODAY));   // 종료 기록의 시작일은 실제 공고일
    }

    @Test
    public void 그_밖의_날짜는_예정일_미정은_tbd_비움은_null() {
        assertEquals("expected", NoticePeriod.startKind("IN_PROGRESS", "2026-12-17", false, TODAY));   // 미래 날짜로 '진행 중'을 적으면 그날이 올 때까지 예정일
        assertEquals("expected", NoticePeriod.startKind("DELAYED", "2026-12-15", false, TODAY));
        assertEquals("expected", NoticePeriod.startKind("NO_BID", "2026-12-15", false, TODAY));
        assertEquals("tbd", NoticePeriod.startKind("DELAYED", null, true, TODAY));
        assertNull(NoticePeriod.startKind("DELAYED", null, false, TODAY));
        assertNull("없는 날짜", NoticePeriod.startKind("IN_PROGRESS", "2026-02-30", false, TODAY));
    }

    @Test
    public void 오늘이_지나면_같은_기록이_확정으로_바뀐다() {
        assertEquals("expected", NoticePeriod.startKind("IN_PROGRESS", "2026-12-20", false, "2026-12-19"));
        assertEquals("confirmed", NoticePeriod.startKind("IN_PROGRESS", "2026-12-20", false, "2026-12-20"));
    }

    @Test
    public void 항목_맵_기준과_마감일_읽기() {
        Map<String, Object> it = new HashMap<String, Object>();
        it.put("status_cd", "IN_PROGRESS");
        it.put("notice_start_date", "2026-12-10");
        it.put("notice_start_tbd", false);
        it.put("notice_end_date", "2026-12-30");
        it.put("notice_end_tbd", false);
        assertEquals("confirmed", NoticePeriod.startKind(it, TODAY));
        assertEquals("2026-12-10", NoticePeriod.startDate(it));
        assertEquals("2026-12-30", NoticePeriod.end(it));
        assertEquals("2026-12-30", NoticePeriod.endIfOpen(it));
        it.put("round_closed", true);
        assertNull("입찰 없음으로 닫힌 회차의 마감은 쓰지 않는다", NoticePeriod.endIfOpen(it));
        it.put("round_closed", false);
        it.put("notice_end_tbd", true);
        assertNull("마감 미정은 날짜가 아니다", NoticePeriod.end(it));
        assertNull(NoticePeriod.end(null));
        assertNull(NoticePeriod.startKind((Map<String, Object>) null, TODAY));
        assertNull(NoticePeriod.end("2026-12-30", 1));
        assertEquals("2026-12-30", NoticePeriod.end("2026-12-30T09:00:00+09:00", 0));
    }
}
