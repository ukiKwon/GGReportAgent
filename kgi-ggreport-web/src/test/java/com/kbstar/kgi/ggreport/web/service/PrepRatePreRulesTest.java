package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg;
import com.kbstar.kgi.ggreport.web.domain.PrepStage;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** NEXT 145 3b — 금리 승인 판정 입력 조립·현황 칸 모양·승인일 검사(DB 없음). 칸 키 4개는 영업부서 전원 열람이라 못박는다(security 답 5 + 사용자 12-04 승인일). */
public class PrepRatePreRulesTest {
    private static final String OLD = "2026-11-01T01:00:00.000000+00:00";

    private static PrepBoardCheck cell(String col, String mark, String at) {
        PrepBoardCheck k = new PrepBoardCheck(); k.setColCd(col); k.setMarkCd(mark); k.setSavedAt(at); return k;
    }

    private static Map<String, PrepBoardCheck> cells(String m1, String m2, String m3, String at) {
        Map<String, PrepBoardCheck> m = new HashMap<String, PrepBoardCheck>();
        m.put("BOARD_SECRETARIAT", cell("BOARD_SECRETARIAT", m1, at));
        m.put("BOARD_AUDIT", cell("BOARD_AUDIT", m2, at));
        m.put("BOARD_MONITOR", cell("BOARD_MONITOR", m2, at));
        m.put("BOARD_COMPLIANCE", cell("BOARD_COMPLIANCE", m3, at));
        return m;
    }

    private static PrepCaseAgg agg(int cnt, int sub, String lastAt) {
        PrepCaseAgg a = new PrepCaseAgg(); a.setCnt(cnt); a.setSubCnt(sub); a.setLastAt(lastAt); return a;
    }

    private static PrepStage approved(String date) {
        PrepStage r = new PrepStage(); r.setRevNo(1); r.setHoldCd("TARGET"); r.setResultCd("APPROVED"); r.setFactDate(date); r.setActorName("가상담당"); return r;
    }

    @Test
    public void 현황_칸은_네_키뿐이고_승인일은_입력_완료일_때만() {
        Map<String, Object> open = PrepStageService.rateCell(PrepStageService.rateIn(approved("2026-11-20"), OLD, null, null, null, 0));
        assertEquals(Arrays.asList("state", "hold_cd", "inferred", "approved_on"), new ArrayList<String>(open.keySet()));
        assertEquals("OPEN", open.get("state"));
        assertNull(open.get("approved_on"));
        Map<String, Object> done = PrepStageService.rateCell(PrepStageService.rateIn(approved("2026-11-20"), OLD, null, null, null, 1));
        assertEquals("DONE", done.get("state"));
        assertEquals("2026-11-20", done.get("approved_on"));
        assertEquals(open.keySet(), PrepStageService.rateCellUnknown().keySet());
        assertFalse(done.toString().contains("가상담당"));
    }

    @Test
    public void 이사회_판정_시각은_칸_개정_확정_자료_중_가장_늦은_시각이고_모르면_추정하지_않는다() {
        PrepSteps.StageIn in = PrepStageService.rateIn(null, OLD, null, cells("DONE", "DONE", "NA", OLD), agg(1, 1, "2026-11-20T00:00:00.000000+00:00"), 0);
        assertEquals("DONE", in.boardState);
        assertEquals("2026-11-20T00:00:00.000000+00:00", in.boardClosedAt);
        assertTrue(PrepSteps.ratePreInferred(in));
        PrepSteps.StageIn noAt = PrepStageService.rateIn(null, OLD, null, cells("DONE", "DONE", "NA", OLD), agg(1, 1, null), 0);
        assertNull(noAt.boardClosedAt);
        assertEquals("OPEN", PrepSteps.state(noAt));
        PrepStage b = new PrepStage(); b.setHoldCd("NON_TARGET"); b.setSavedAt(Times.nowIso());
        PrepSteps.StageIn newer = PrepStageService.rateIn(null, OLD, b, cells("NA", "NA", "NA", OLD), null, 0);
        assertEquals("NA", newer.boardState);
        assertFalse("P1-1 — 이사회 개정이 새로우면 추정하지 않는다", PrepSteps.ratePreInferred(newer));
        Map<String, Object> d = PrepStageService.rateDetail(PrepStageService.rateIn(null, OLD, null, cells("NA", "NA", "NA", OLD), null, 0), false, false,
                java.util.Collections.<Map<String, Object>>emptyList(), null);
        assertEquals("NON_TARGET", d.get("hold_cd"));
        assertEquals(true, d.get("hold_inferred"));
        assertEquals(true, d.get("self_reported"));
        assertNull(d.get("by_name"));
    }

    @Test
    public void 승인일은_오늘_KST부터_366일_전까지만() {
        LocalDate t = LocalDate.parse(Times.todayKst());
        assertEquals(t.toString(), PrepStageService.approvedOn(t.toString()));
        assertEquals(t.minusDays(366).toString(), PrepStageService.approvedOn(" " + t.minusDays(366) + " "));
        for (String bad : new String[]{t.plusDays(1).toString(), t.minusDays(367).toString(), "2026-02-30", "2026/12/01", "", null}) {
            try { PrepStageService.approvedOn(bad); fail(String.valueOf(bad)); }
            catch (ApiException e) { assertEquals(String.valueOf(bad), 400, e.getStatus()); }
        }
    }
}
