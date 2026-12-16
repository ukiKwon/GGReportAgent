package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** 공식 제출 마감 병합(12-16) — 금고: 수기 → 기록 → 공고 / 금고 외: of 는 수기 → 공고, official 은 수기만. DB 없음. */
public class SubmitDueTest {

    private static final String M = BidSubjects.MAIN_BANK, OTHER = "FUND_MGMT";

    @Test
    public void 금고_건은_수기_기록_공고_순서() {
        SubmitDue all = SubmitDue.of(M, "2026-12-20", "2026-12-22", "2026-12-24");
        assertEquals("2026-12-24", all.date);
        assertEquals("manual", all.basis);
        SubmitDue rec = SubmitDue.of(M, "2026-12-20", "2026-12-22", null);
        assertEquals("2026-12-22", rec.date);
        assertEquals("record", rec.basis);
        SubmitDue notice = SubmitDue.of(M, "2026-12-20", null, null);
        assertEquals("2026-12-20", notice.date);
        assertEquals("notice", notice.basis);
        assertNull(SubmitDue.of(M, null, null, null));
        assertEquals("건 상태 없는 옛 건(null)도 금고", "record", SubmitDue.of(null, null, "2026-12-22", null).basis);
    }

    @Test
    public void 금고가_아니면_of는_수기_공고_기록은_안_쓴다() {
        assertEquals("notice", SubmitDue.of(OTHER, "2026-12-20", "2026-12-22", null).basis);
        assertEquals("manual", SubmitDue.of(OTHER, "2026-12-20", "2026-12-22", "2026-12-24").basis);
        assertNull(SubmitDue.of(OTHER, null, "2026-12-22", null));
    }

    @Test
    public void official은_금고_밖에서_수기만() {
        assertNull(SubmitDue.official(OTHER, "2026-12-20", "2026-12-22", null));
        assertEquals("2026-12-24", SubmitDue.official(OTHER, "2026-12-20", "2026-12-22", "2026-12-24"));
        assertEquals("2026-12-24", SubmitDue.official(M, "2026-12-20", "2026-12-22", "2026-12-24"));
        assertEquals("2026-12-22", SubmitDue.official(M, "2026-12-20", "2026-12-22", null));
        assertEquals("2026-12-20", SubmitDue.official(M, "2026-12-20", null, null));
        assertNull(SubmitDue.official(M, null, null, null));
        assertEquals("record", SubmitDue.officialOf(M, null, "2026-12-22", null).basis);
        assertNull(SubmitDue.officialOf(OTHER, "2026-12-20", "2026-12-22", null));
    }

    @Test
    public void 기록_마감은_진행_중_상태의_건에만_붙는다() {
        assertEquals("2026-12-22", SubmitDue.recordFor("IN_PROGRESS", "2026-12-22"));
        assertEquals("2026-12-22", SubmitDue.recordFor("WRITING", "2026-12-22"));
        assertNull(SubmitDue.recordFor("CANCELLED", "2026-12-22"));
        assertNull(SubmitDue.recordFor("CONFIRMED", "2026-12-22"));   // 시작 전
        assertNull(SubmitDue.recordFor(null, "2026-12-22"));
        assertNull(SubmitDue.recordFor("IN_PROGRESS", null));
    }
}
