package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 12-15 — 제안서 작성 4단계 서버 판정(Prep4Stages) 단위 시험. DB 없음. */
public class Prep4StagesTest {

    private static PrepDocCount docs(int total, int ready) {
        PrepDocCount c = new PrepDocCount();
        ReflectionTestUtils.setField(c, "reqTotal", total);
        ReflectionTestUtils.setField(c, "reqReady", ready);
        return c;
    }

    private static EventSched ev(String time, String place) {
        EventSched e = new EventSched();
        ReflectionTestUtils.setField(e, "startTime", time);
        ReflectionTestUtils.setField(e, "place", place);
        return e;
    }

    @Test
    public void ids와_이름이_고정이다() {
        assertEquals(Arrays.asList("PREP_PLAN", "PREP_WRITE", "PREP_APPR", "PT"), Prep4Stages.IDS);
        assertEquals("담당자 및 마감일정", Prep4Stages.LABEL.get("PREP_PLAN"));
        assertEquals("제안서 및 서류", Prep4Stages.LABEL.get("PREP_WRITE"));
        assertEquals("제안서 품의", Prep4Stages.LABEL.get("PREP_APPR"));
        assertEquals("제안발표(PT)", Prep4Stages.LABEL.get("PT"));
    }

    @Test
    public void 일단계_기한과_공고마감일_둘다면_DONE_하나나_배정이면_IN_PROGRESS_없으면_NONE() {
        assertEquals("DONE", Prep4Stages.plan("2026-12-20", "2026-12-28", 0));   // 배정은 조건 아님
        assertEquals("DONE", Prep4Stages.plan("2026-12-20", "2026-12-28", 2));
        assertEquals("IN_PROGRESS", Prep4Stages.plan("2026-12-20", null, 0));    // 작성기한만
        assertEquals("IN_PROGRESS", Prep4Stages.plan("2026-12-20", null, 2));
        assertEquals("IN_PROGRESS", Prep4Stages.plan(null, "2026-12-28", 0));    // 공고 마감일만
        assertEquals("IN_PROGRESS", Prep4Stages.plan(null, null, 1));            // 배정만
        assertEquals("NONE", Prep4Stages.plan(null, null, 0));
    }

    @Test
    public void 이단계_확정본만_진행_필수_0개는_서류_미완_둘_다면_DONE() {
        assertEquals("IN_PROGRESS", Prep4Stages.write(true, null));
        assertEquals("IN_PROGRESS", Prep4Stages.write(true, docs(0, 0)));    // 필수 0개 = 서류 미완
        assertEquals("IN_PROGRESS", Prep4Stages.write(true, docs(3, 2)));
        assertEquals("IN_PROGRESS", Prep4Stages.write(false, docs(2, 2)));   // 서류만 완료
        assertEquals("DONE", Prep4Stages.write(true, docs(2, 2)));
        assertEquals("NONE", Prep4Stages.write(false, docs(0, 0)));
        assertEquals("NONE", Prep4Stages.write(false, null));
        assertFalse(Prep4Stages.writeOk(true, docs(0, 0)));
        assertTrue(Prep4Stages.writeOk(true, docs(1, 1)));
    }

    @Test
    public void 삼단계_0건_NONE_1건_DONE() {
        assertEquals("NONE", Prep4Stages.appr(null));
        assertEquals("NONE", Prep4Stages.appr(Integer.valueOf(0)));
        assertEquals("DONE", Prep4Stages.appr(Integer.valueOf(1)));
    }

    @Test
    public void 사단계_날짜_시각_장소가_모두_있으면_DONE_빠지면_NONE() {
        assertEquals("DONE", Prep4Stages.pt("2026-12-20", ev("14:00", "본점 회의실"), null));
        assertEquals("NONE", Prep4Stages.pt("2026-12-20", ev("14:00", " "), null));      // 장소 빠짐
        assertEquals("NONE", Prep4Stages.pt("2026-12-20", ev(null, "본점"), null));
        assertEquals("NONE", Prep4Stages.pt(null, ev("14:00", "본점"), null));          // 날짜 빠짐
        assertEquals("NONE", Prep4Stages.pt("2026-12-20", null, null));
    }

    @Test
    public void 사단계_PT_칸_값이_완료와_대상_아님을_정한다() {
        assertEquals("DONE", Prep4Stages.pt(null, null, "DONE"));
        assertEquals("DONE", Prep4Stages.pt("2026-12-20", ev("14:00", "본점"), "NA"));   // 완료가 대상 아님보다 앞선다
        assertEquals("NA", Prep4Stages.pt(null, null, "NA"));
        assertEquals("NONE", Prep4Stages.pt(null, null, "NONE"));
    }
}
