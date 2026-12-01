package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** PrepSteps(NEXT 129 ①) 순수 규칙 — 순서·적을 수 있는 단계·단계 상태·완료 %. DB 없음. */
public class PrepStepsTest {

    private static Map<String, String> marks(String... kv) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) { m.put(kv[i], kv[i + 1]); }
        return m;
    }

    private static Map<String, PrepSteps.Task> tasks(String... cdKindState) {
        Map<String, PrepSteps.Task> m = new HashMap<String, PrepSteps.Task>();
        for (int i = 0; i < cdKindState.length; i += 3) { m.put(cdKindState[i], new PrepSteps.Task(cdKindState[i + 1], cdKindState[i + 2])); }
        return m;
    }

    private static String st(String step, Map<String, String> marks, Map<String, PrepSteps.Task> tasks) {
        return PrepSteps.state(step, "IN_PROGRESS", marks, tasks);
    }

    @Test
    public void 순서는_화면_19단계와_같다() {
        assertEquals(Arrays.asList("START", "NOTICE_CHECK", "INST_ANALYSIS", "PROFIT", "FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD",
                "PROPOSAL", "PRESENT_DOC", "SUBMIT_DOCS", "SUBMIT_APPR", "PROPOSAL_SUBMIT", "PT",
                "RESULT", "PRIORITY_NEGO", "AGREE_LEGAL", "CONTRACT_APPR", "AFTER_CARE", "CEREMONY"), PrepSteps.ORDER);
    }

    @Test
    public void 적을_수_있는_단계와_종류() {
        assertNull(PrepSteps.planKind("START"));
        assertNull(PrepSteps.planKind("BOARD"));
        assertNull(PrepSteps.planKind("PROPOSAL_SUBMIT"));
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "PT", "CEREMONY"}) { assertEquals(s, "EVENT", PrepSteps.planKind(s)); }
        assertEquals("TARGET", PrepSteps.planKind("PROFIT"));
        assertEquals("TARGET", PrepSteps.planKind("RESULT"));
        assertEquals("BOARD_MATERIAL", PrepSteps.dateKind("BOARD"));
        assertEquals("NOTICE", PrepSteps.dateKind("PROPOSAL_SUBMIT"));
        assertNull(PrepSteps.dateKind("START"));
        assertEquals("EV_FIN_COMMITTEE", PrepSteps.auditTask("EVENT", "FIN_COMMITTEE"));
        assertEquals("TG_PROFIT", PrepSteps.auditTask("TARGET", "PROFIT"));
    }

    @Test
    public void byCode는_형식과_목록을_본다() {
        assertEquals("PROFIT", PrepSteps.byCode("PROFIT"));
        assertNull(PrepSteps.byCode("profit"));
        assertNull(PrepSteps.byCode("BOARD_AUDIT"));   // 묶음 안 칸
        assertNull(PrepSteps.byCode("BOARD_PREP"));
        assertNull(PrepSteps.byCode("XYZ"));
        assertNull(PrepSteps.byCode(null));
    }

    @Test
    public void 결과발표는_선정_탈락만_끝으로_친다() {
        assertEquals("OPEN", st("RESULT", marks("RESULT", "DONE"), tasks()));
        assertEquals("OPEN", st("RESULT", marks("RESULT", "IN_PROGRESS"), tasks()));
        assertEquals("DONE", st("RESULT", marks("RESULT", "WON"), tasks()));
        assertEquals("DONE", st("RESULT", marks("RESULT", "LOST"), tasks()));
        assertEquals("NA", st("RESULT", marks("RESULT", "NA"), tasks()));
    }

    @Test
    public void 입찰공고확인은_대상_아님이_없다() {
        assertEquals("OPEN", st("NOTICE_CHECK", marks("NOTICE_CHECK", "NA"), tasks()));
        assertEquals("DONE", st("NOTICE_CHECK", marks("NOTICE_CHECK", "DONE"), tasks()));
    }

    @Test
    public void 기관_정보_분석은_과제가_먼저다() {
        assertEquals("OPEN", st("INST_ANALYSIS", marks(), tasks("T1", "REQUIRED", "DONE", "T2", "REQUIRED", "TODO")));
        assertEquals("DONE", st("INST_ANALYSIS", marks(), tasks("T1", "REQUIRED", "DONE", "T2", "OPTIONAL", "TODO")));
        assertEquals("NA", st("INST_ANALYSIS", marks(), tasks("T1", "REQUIRED", "NOT_APPLICABLE", "T2", "REQUIRED", "NOT_APPLICABLE")));
        assertEquals("OPEN", st("INST_ANALYSIS", marks("INST_ANALYSIS", "NONE"), tasks("T1", "REQUIRED", "PREPARING")));
        assertEquals("DONE", st("INST_ANALYSIS", marks("INST_ANALYSIS", "DONE"), tasks()));
    }

    @Test
    public void 이사회는_자료_확정과_부서_세_칸이_모두_닫혀야_끝이다() {
        Map<String, String> na3 = marks("BOARD_SECRETARIAT", "NA", "BOARD_AUDIT", "NA", "BOARD_COMPLIANCE", "NA");
        assertEquals("OPEN", st("BOARD", na3, tasks("T5", "REQUIRED", "TODO")));
        assertEquals("NA", st("BOARD", na3, tasks("T5", "REQUIRED", "NOT_APPLICABLE")));
        assertEquals("DONE", st("BOARD", na3, tasks("T5", "REQUIRED", "DONE")));
        Map<String, String> done3 = marks("BOARD_SECRETARIAT", "DONE", "BOARD_AUDIT", "DONE", "BOARD_COMPLIANCE", "DONE");
        assertEquals("OPEN", st("BOARD", done3, tasks()));
    }

    @Test
    public void 묶음은_칸이_모두_닫히고_하나라도_완료면_완료다() {
        Map<String, String> na5 = marks("ATM", "NA", "KB_CARD", "NA", "IT_BUILD", "NA", "VIP", "NA", "RATE_APPROVAL", "NA");
        assertEquals("NA", st("AFTER_CARE", na5, tasks()));
        Map<String, String> one = new HashMap<String, String>(na5);
        one.put("ATM", "DONE");
        assertEquals("DONE", st("AFTER_CARE", one, tasks()));
        one.put("ATM", "NONE");
        assertEquals("OPEN", st("AFTER_CARE", one, tasks()));
    }

    @Test
    public void 담당자_지정은_진행_중_이상이면_끝이다() {
        assertEquals("DONE", PrepSteps.state("START", "IN_PROGRESS", marks(), tasks()));
        for (String s : new String[]{"CONFIRMED", "OPEN_PENDING", "CANCELLED", null}) {
            assertEquals(String.valueOf(s), "OPEN", PrepSteps.state("START", s, marks(), tasks()));
        }
    }

    @Test
    public void 진행률은_반올림_정수이고_해당_0이면_null이다() {
        assertEquals(Integer.valueOf(13), PrepSteps.pct(2, 16));
        assertEquals(Integer.valueOf(61), PrepSteps.pct(11, 18));
        assertEquals(Integer.valueOf(16), PrepSteps.pct(3, 19));
        assertEquals(Integer.valueOf(74), PrepSteps.pct(14, 19));
        assertEquals(Integer.valueOf(59), PrepSteps.pct(10, 17));
        assertNull(PrepSteps.pct(0, 0));
    }

    @Test
    public void 진행_집계와_처음_안_끝난_단계() {
        Map<String, String> all = new HashMap<String, String>();
        for (String s : PrepSteps.ORDER) { all.put(s, PrepSteps.OPEN); }
        all.put("START", "DONE"); all.put("NOTICE_CHECK", "DONE"); all.put("RESULT", "NA");
        int[] p = PrepSteps.progress(all);
        assertEquals(2, p[0]);
        assertEquals(1, p[1]);
        assertEquals(18, p[2]);
        assertEquals("INST_ANALYSIS", PrepSteps.firstOpen(all));
        for (String s : PrepSteps.ORDER) { all.put(s, "DONE"); }
        assertNull(PrepSteps.firstOpen(all));
    }

    @Test
    public void 날짜_대체_고비는_화면_규칙과_같다() {
        List<String> early = PrepSteps.fallback("PROFIT");
        assertEquals(Arrays.asList("FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD"), early);
        assertEquals(Arrays.asList("BOARD"), PrepSteps.fallback("FIN_COMMITTEE"));
        assertEquals(Arrays.asList("PROPOSAL_SUBMIT"), PrepSteps.fallback("SUBMIT_DOCS"));
        assertEquals(Arrays.asList("CEREMONY"), PrepSteps.fallback("AFTER_CARE"));
        assertEquals(0, PrepSteps.fallback("PT").size());
    }

    @Test
    public void 제출_마감은_읽기_전용_고비다() {
        assertEquals("NOTICE", PrepSteps.MILESTONES.get("PROPOSAL_SUBMIT"));
        assertEquals("DEADLINE", PrepSteps.msKind("PROPOSAL_SUBMIT"));
        assertEquals("MEETING", PrepSteps.msKind("PT"));
        assertEquals(Arrays.asList("FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD", "PROPOSAL_SUBMIT", "PT", "CEREMONY"),
                new java.util.ArrayList<String>(PrepSteps.MILESTONES.keySet()));
    }
}
