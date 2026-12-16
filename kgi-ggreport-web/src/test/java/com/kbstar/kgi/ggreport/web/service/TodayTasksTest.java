package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import org.junit.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * NEXT 186 — '오늘 할 일' 규칙(순수 함수). DB 없음. 16단계 끝남 판정은 PrepSteps.detailProgress 와 대조한다(둘이 어긋나면 이 시험이 깨진다).
 * 모든 인물·기관·날짜는 가상이다.
 */
public class TodayTasksTest {

    private static Map<String, String> st(String... kv) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) { m.put(kv[i], kv[i + 1]); }
        return m;
    }

    @Test
    public void 단계는_기관_상세_16단계_순서다() {
        assertEquals(Arrays.asList("START", "NOTICE_CHECK", "INST_ANALYSIS", "PROFIT", "FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD",
                "PREP_PLAN", "PREP_WRITE", "PREP_APPR", "PT", "RESULT", "PRIORITY_NEGO", "AGREE_LEGAL", "AFTER_CARE", "CEREMONY"), TodayTasks.PHASES);
        assertEquals(16, TodayTasks.PHASES.size());
        assertEquals(2, TodayTasks.stepNo("NOTICE_CHECK"));
        assertFalse(TodayTasks.PHASES.contains("RATE_PRE"));
    }

    @Test
    public void 끝남_판정은_detailProgress_와_같다() {
        String[] keys = {"START", "NOTICE_CHECK", "INST_ANALYSIS", "PROFIT", "FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD", "RESULT",
                "PRIORITY_NEGO", "AFTER_CARE", "CEREMONY", "AGREE_LEGAL", "CONTRACT_APPR", "PT"};
        String[] vals = {"DONE", "NA", "OPEN", null};
        Random rnd = new Random(186L);
        for (int n = 0; n < 400; n++) {
            Map<String, String> m = new HashMap<String, String>();
            for (String k : keys) {
                String v = vals[rnd.nextInt(vals.length)];
                if (v != null) { m.put(k, v); }
            }
            boolean a = rnd.nextBoolean(), b = rnd.nextBoolean(), c = rnd.nextBoolean(), d = rnd.nextBoolean();
            int[] g = PrepSteps.detailProgress(m, a, b, c, d);
            int closed = 0;
            for (Boolean x : TodayTasks.closed(m, a, b, c, d).values()) { if (x.booleanValue()) { closed++; } }
            assertEquals("끝난 수 " + m + a + b + c + d, g[0], closed);
            assertEquals(16, g[1]);
            assertEquals(16, TodayTasks.closed(m, a, b, c, d).size());
        }
    }

    @Test
    public void 안_끝난_첫_단계를_고른다_대상_아님은_건너뛴다() {
        Map<String, String> m = st("START", "DONE", "NOTICE_CHECK", "DONE", "INST_ANALYSIS", "NA");
        String first = TodayTasks.firstOpen(TodayTasks.closed(m, false, false, false, false));
        assertEquals("PROFIT", first);
    }

    @Test
    public void 전부_끝나면_단계가_없다() {
        Map<String, String> m = new HashMap<String, String>();
        for (String s : TodayTasks.PHASES) { m.put(s, "DONE"); }
        m.put("CONTRACT_APPR", "DONE");
        assertNull(TodayTasks.firstOpen(TodayTasks.closed(m, true, true, true, true)));
    }

    // ── 날짜·다음 할 일 ──────────────────────────────────────────────

    @Test
    public void 예상_공고일이_단계_날짜다_추정_여부를_싣는다() {
        TodayTasks.In in = new TodayTasks.In();
        in.noticeExpected = "2026-12-01";
        in.noticeEstimated = true;
        TodayTasks.Pick p = TodayTasks.dateOf("NOTICE_CHECK", in);
        assertEquals("2026-12-01", p.date);
        assertEquals("NOTICE_EXPECTED", p.source);
        assertTrue(p.estimated);
        assertEquals("CALL_INSTITUTION", TodayTasks.nextCd("NOTICE_CHECK", p));
        in.noticeEstimated = false;
        assertFalse(TodayTasks.dateOf("NOTICE_CHECK", in).estimated);
    }

    @Test
    public void 자기_날짜_없으면_다른_고비_날짜를_빌린다() {
        TodayTasks.In in = new TodayTasks.In();
        in.meeting.put("BIZ_COMMITTEE", "2026-12-20");
        in.meeting.put("BOARD", "2026-12-28");
        TodayTasks.Pick p = TodayTasks.dateOf("PROFIT", in);
        assertEquals("2026-12-20", p.date);
        assertEquals("MILESTONE", p.source);
        assertEquals("BIZ_COMMITTEE", p.ms);
        assertEquals("DO_STEP", TodayTasks.nextCd("PROFIT", p));
    }

    @Test
    public void 날짜가_아무것도_없으면_지어내지_않는다() {
        TodayTasks.In in = new TodayTasks.In();
        TodayTasks.Pick p = TodayTasks.dateOf("PROFIT", in);
        assertNull(p.date);
        assertNull(p.source);
        assertEquals("SET_TARGET_DATE", TodayTasks.nextCd("PROFIT", p));
        assertNull(TodayTasks.days(LocalDate.parse("2026-12-14"), p.date));
    }

    @Test
    public void 위원회는_이사회_날짜를_빌리고_행사_날짜_입력을_안내한다() {
        TodayTasks.In in = new TodayTasks.In();
        in.meeting.put("BOARD", "2026-12-28");
        TodayTasks.Pick p = TodayTasks.dateOf("FIN_COMMITTEE", in);
        assertEquals("2026-12-28", p.date);
        assertEquals("MILESTONE", p.source);
        assertEquals("BOARD", p.ms);
        assertEquals("SET_EVENT_DATE", TodayTasks.nextCd("FIN_COMMITTEE", p));
    }

    @Test
    public void 이사회_미정이면_날짜_없음_미정_표시() {
        TodayTasks.In in = new TodayTasks.In();
        in.tbd.add("BOARD");
        TodayTasks.Pick p = TodayTasks.dateOf("BOARD", in);
        assertNull(p.date);
        assertTrue(p.tbd);
        assertEquals("SET_BOARD_DATE", TodayTasks.nextCd("BOARD", p));
    }

    @Test
    public void 제안서_계획_단계는_공식_제출_마감을_쓴다() {
        TodayTasks.In in = new TodayTasks.In();
        in.officialDue = "2026-12-30";
        TodayTasks.Pick p = TodayTasks.dateOf("PREP_PLAN", in);
        assertEquals("2026-12-30", p.date);
        assertEquals("SUBMIT_DUE", p.source);   // 화면이 이름만 쓰는 값(MILESTONE '기준' 꼴 아님)
        assertEquals("PROPOSAL_SUBMIT", p.ms);
        assertEquals("SET_PROPOSAL_PLAN", TodayTasks.nextCd("PREP_PLAN", p));
    }

    @Test
    public void 작성기한이_없어_공고마감일로_대신하면_세_단계_모두_MILESTONE이_아니다() {
        TodayTasks.In in = new TodayTasks.In();
        in.officialDue = "2026-12-30";
        for (String ph : new String[]{"PREP_PLAN", "PREP_WRITE", "PREP_APPR"}) {
            TodayTasks.Pick p = TodayTasks.dateOf(ph, in);
            assertEquals(ph, "SUBMIT_DUE", p.source);
            assertEquals(ph, "PROPOSAL_SUBMIT", p.ms);
        }
    }

    @Test
    public void 품의_등록됐고_제출_확인_전이면_서류_단계도_작성기한_대신_공고마감일() {
        TodayTasks.In in = new TodayTasks.In();
        in.apprOk = true;
        in.internalDue = "2026-12-22";
        in.officialDue = "2026-12-30";
        TodayTasks.Pick p = TodayTasks.dateOf("PREP_WRITE", in);
        assertEquals("2026-12-30", p.date);
        assertEquals("PROPOSAL_SUBMIT", p.ms);
        TodayTasks.Pick w = TodayTasks.withSubmitDue("PREP_WRITE", p, in);
        assertEquals("2026-12-30", w.date);
        assertEquals("PROPOSAL_SUBMIT", w.ms);
        in.submitted = true;   // 확인 뒤에는 작성기한을 그대로 쓴다
        TodayTasks.Pick q = TodayTasks.dateOf("PREP_WRITE", in);
        assertEquals("2026-12-22", q.date);
        assertEquals("PROPOSAL", q.ms);
    }

    @Test
    public void 품의_등록_뒤_PT가_끝났어도_미제출이면_공고마감일이고_다음_할_일은_팀장_확인_요청() {
        TodayTasks.In in = new TodayTasks.In();
        in.apprOk = true;
        in.officialDue = "2026-12-30";
        in.plan.put("CEREMONY", "2027-01-10");
        TodayTasks.Pick base = TodayTasks.dateOf("RESULT", in);   // 결과발표가 첫 미완료
        TodayTasks.Pick p = TodayTasks.withSubmitDue("RESULT", base, in);
        assertEquals("2026-12-30", p.date);
        assertEquals("SUBMIT_DUE", p.source);
        assertEquals("PROPOSAL_SUBMIT", p.ms);
        assertEquals("REQUEST_SUBMIT_CONFIRM", TodayTasks.nextCd("RESULT", base, in));
        in.submitted = true;   // 제출 확인 뒤에는 기존대로
        assertEquals("MILESTONE", TodayTasks.withSubmitDue("RESULT", base, in).source);
        assertEquals("DO_STEP", TodayTasks.nextCd("RESULT", base, in));
    }

    @Test
    public void 제안서_계획_단계는_작성기한이_있으면_작성기한을_우선한다() {
        TodayTasks.In in = new TodayTasks.In();
        in.internalDue = "2026-12-22";
        in.officialDue = "2026-12-30";
        TodayTasks.Pick p = TodayTasks.dateOf("PREP_PLAN", in);
        assertEquals("2026-12-22", p.date);
        assertEquals("PROPOSAL", p.ms);
        assertEquals("SET_PROPOSAL_PLAN", TodayTasks.nextCd("PREP_PLAN", p));
    }

    @Test
    public void 서류_단계는_내부_마감이_있으면_그것을_쓴다() {
        TodayTasks.In in = new TodayTasks.In();
        in.internalDue = "2026-12-22";
        in.officialDue = "2026-12-30";
        TodayTasks.Pick p = TodayTasks.dateOf("PREP_WRITE", in);
        assertEquals("2026-12-22", p.date);
        assertEquals("OWN", p.source);
        assertEquals("PROPOSAL", p.ms);
        assertEquals("DO_STEP", TodayTasks.nextCd("PREP_WRITE", p));
    }

    @Test
    public void 결과_단계는_협약식_날짜를_빌리고_협약서는_협약체결품의_날짜도_본다() {
        TodayTasks.In in = new TodayTasks.In();
        in.plan.put("CEREMONY", "2027-01-10");
        TodayTasks.Pick r = TodayTasks.dateOf("RESULT", in);
        assertEquals("MILESTONE", r.source);
        assertEquals("CEREMONY", r.ms);
        in.plan.put("CONTRACT_APPR", "2026-12-31");
        TodayTasks.Pick a = TodayTasks.dateOf("AGREE_LEGAL", in);
        assertEquals("OWN", a.source);
        assertEquals("2026-12-31", a.date);
    }

    @Test
    public void 제안발표_날짜가_없으면_행사_날짜_입력을_안내한다() {
        TodayTasks.Pick p = TodayTasks.dateOf("PT", new TodayTasks.In());
        assertNull(p.date);
        assertEquals("SET_EVENT_DATE", TodayTasks.nextCd("PT", p));
    }

    // ── 제출 마감(기획 186 ② 답 전 기본 ⓐ) ──────────────────────────────

    @Test
    public void 제출_확인_전이고_마감이_더_이르면_마감을_고른다() {
        TodayTasks.In in = new TodayTasks.In();
        in.meeting.put("BOARD", "2026-12-28");
        in.officialDue = "2026-12-17";
        TodayTasks.Pick base = TodayTasks.dateOf("BOARD", in);
        TodayTasks.Pick p = TodayTasks.withSubmitDue("BOARD", base, in);
        assertEquals("2026-12-17", p.date);
        assertEquals("SUBMIT_DUE", p.source);
        assertEquals("PROPOSAL_SUBMIT", p.ms);
        assertEquals("DO_STEP", TodayTasks.nextCd("BOARD", base));   // 다음 할 일은 단계 자신 기준
    }

    @Test
    public void 단계_날짜가_더_이르거나_같으면_단계_날짜를_둔다() {
        TodayTasks.In in = new TodayTasks.In();
        in.meeting.put("BOARD", "2026-12-20");
        in.officialDue = "2026-12-25";
        TodayTasks.Pick base = TodayTasks.dateOf("BOARD", in);
        assertEquals("OWN", TodayTasks.withSubmitDue("BOARD", base, in).source);
        in.officialDue = "2026-12-20";
        assertEquals("OWN", TodayTasks.withSubmitDue("BOARD", base, in).source);
    }

    @Test
    public void 단계_날짜가_없으면_마감이_그_줄의_날짜가_된다() {
        TodayTasks.In in = new TodayTasks.In();
        in.officialDue = "2026-12-30";
        TodayTasks.Pick base = TodayTasks.dateOf("PROFIT", in);
        TodayTasks.Pick p = TodayTasks.withSubmitDue("PROFIT", base, in);
        assertEquals("2026-12-30", p.date);
        assertEquals("SUBMIT_DUE", p.source);
        assertEquals("SET_TARGET_DATE", TodayTasks.nextCd("PROFIT", base));
    }

    @Test
    public void 제출_확인이_끝났으면_마감은_고르지_않는다() {
        TodayTasks.In in = new TodayTasks.In();
        in.officialDue = "2026-12-17";
        in.submitted = true;
        TodayTasks.Pick base = TodayTasks.dateOf("PROFIT", in);
        assertNull(TodayTasks.withSubmitDue("PROFIT", base, in).date);
    }

    @Test
    public void 제안발표_뒤_단계와_추정_공고일_줄은_마감으로_바꾸지_않는다() {
        TodayTasks.In in = new TodayTasks.In();
        in.officialDue = "2026-12-17";
        in.plan.put("CEREMONY", "2027-01-10");
        TodayTasks.Pick r = TodayTasks.dateOf("RESULT", in);
        assertEquals("MILESTONE", TodayTasks.withSubmitDue("RESULT", r, in).source);
        TodayTasks.In n = new TodayTasks.In();
        n.officialDue = "2026-12-01";
        n.noticeExpected = "2026-12-10";
        TodayTasks.Pick e = TodayTasks.dateOf("NOTICE_CHECK", n);
        assertEquals("NOTICE_EXPECTED", TodayTasks.withSubmitDue("NOTICE_CHECK", e, n).source);
    }

    // ── 제출 줄 표기 세 상태(사용자 12-14 A) ───────────────────────────

    @Test
    public void 품의_등록_전에는_작성기한과_단계_날짜_중_이른_날이고_작성기한이_없으면_공고마감일() {
        TodayTasks.In in = new TodayTasks.In();
        in.internalDue = "2026-12-20";
        in.officialDue = "2026-12-30";
        in.meeting.put("BOARD", "2026-12-28");
        TodayTasks.Pick p = TodayTasks.withSubmitDue("BOARD", TodayTasks.dateOf("BOARD", in), in);
        assertEquals("2026-12-20", p.date);
        assertEquals("SUBMIT_DUE", p.source);
        assertEquals("PROPOSAL", p.ms);   // 작성기한
        in.internalDue = null;
        TodayTasks.Pick q = TodayTasks.withSubmitDue("BOARD", TodayTasks.dateOf("BOARD", in), in);
        assertEquals("2026-12-28", q.date);   // 이사회 날짜가 공고마감보다 이름
        in.meeting.put("BOARD", "2027-01-05");
        TodayTasks.Pick r = TodayTasks.withSubmitDue("BOARD", TodayTasks.dateOf("BOARD", in), in);
        assertEquals("2026-12-30", r.date);
        assertEquals("SUBMIT_DUE", r.source);
        assertEquals("PROPOSAL_SUBMIT", r.ms);   // 공고마감
    }

    @Test
    public void 품의_등록_뒤_확인_전에는_공고마감일이고_PT가_이르면_PT_다음_할_일은_팀장_확인_요청() {
        TodayTasks.In in = new TodayTasks.In();
        in.apprOk = true;
        in.internalDue = "2026-12-20";   // 등록 뒤에는 작성기한을 빌리지 않는다
        in.officialDue = "2026-12-30";
        in.plan.put("PT", "2027-01-05");
        TodayTasks.Pick base = TodayTasks.dateOf("PT", in);
        TodayTasks.Pick p = TodayTasks.withSubmitDue("PT", base, in);
        assertEquals("2026-12-30", p.date);
        assertEquals("SUBMIT_DUE", p.source);
        assertEquals("PROPOSAL_SUBMIT", p.ms);
        assertEquals("REQUEST_SUBMIT_CONFIRM", TodayTasks.nextCd("PT", base, in));
        in.plan.put("PT", "2026-12-25");
        TodayTasks.Pick e = TodayTasks.withSubmitDue("PT", TodayTasks.dateOf("PT", in), in);
        assertEquals("2026-12-25", e.date);
        assertEquals("PT", e.ms);
    }

    @Test
    public void 팀장_확인_뒤에는_마감을_빌리지_않고_단계_날짜를_쓴다() {
        TodayTasks.In in = new TodayTasks.In();
        in.apprOk = true;
        in.submitted = true;
        in.officialDue = "2026-12-17";
        in.plan.put("PT", "2027-01-05");
        TodayTasks.Pick base = TodayTasks.dateOf("PT", in);
        TodayTasks.Pick p = TodayTasks.withSubmitDue("PT", base, in);
        assertEquals("2027-01-05", p.date);
        assertEquals("OWN", p.source);
        assertEquals("DO_STEP", TodayTasks.nextCd("PT", base, in));
    }

    // ── 정렬 ────────────────────────────────────────────────────────

    private static Map<String, Object> row(Long days, String ms, String inst, String bid) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("days", days);
        m.put("date_ms", ms);
        m.put("institution_name", inst);
        m.put("bid_case_id", bid);
        return m;
    }

    @Test
    public void 지난_일이_먼저_오늘_다음_D_n_날짜_없음은_맨_뒤() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        Long[] ds = {null, Long.valueOf(2), Long.valueOf(-1), Long.valueOf(0), Long.valueOf(-3)};
        for (int i = 0; i < ds.length; i++) { l.add(row(ds[i], null, "가", "b" + i)); }
        Collections.sort(l, TodayTasks.ORDER);
        List<Object> got = new ArrayList<Object>();
        for (Map<String, Object> m : l) { got.add(m.get("days")); }
        assertEquals(Arrays.<Object>asList(Long.valueOf(-3), Long.valueOf(-1), Long.valueOf(0), Long.valueOf(2), null), got);
    }

    @Test
    public void 같은_날이면_단계_번호_순_다음_기관_이름_건_번호() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        String[] ms = {"CEREMONY", "BOARD", "PT", "PROPOSAL_SUBMIT", null, "FIN_COMMITTEE"};
        for (int i = 0; i < ms.length; i++) { l.add(row(Long.valueOf(1), ms[i], "가", "b" + i)); }
        Collections.sort(l, TodayTasks.ORDER);
        List<Object> got = new ArrayList<Object>();
        for (Map<String, Object> m : l) { got.add(m.get("date_ms")); }
        // 위원회 5 · 이사회 7 · 공고마감 10 · PT 11 · 협약식 16 · 번호 없음 맨 뒤
        assertEquals(Arrays.<Object>asList("FIN_COMMITTEE", "BOARD", "PROPOSAL_SUBMIT", "PT", "CEREMONY", null), got);
        List<Map<String, Object>> t = new ArrayList<Map<String, Object>>();
        t.add(row(Long.valueOf(1), "PT", "나", "b2"));
        t.add(row(Long.valueOf(1), "PT", "가", "b9"));
        t.add(row(Long.valueOf(1), "PT", "가", "b1"));
        Collections.sort(t, TodayTasks.ORDER);
        assertEquals("b1", t.get(0).get("bid_case_id"));
        assertEquals("b9", t.get(1).get("bid_case_id"));
        assertEquals("b2", t.get(2).get("bid_case_id"));
    }

    @Test
    public void 같은_날_위원회가_이사회보다_앞() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        l.add(row(Long.valueOf(3), "BOARD", "가", "b1"));
        l.add(row(Long.valueOf(3), "BIZ_COMMITTEE", "가", "b2"));
        l.add(row(Long.valueOf(3), "FIN_COMMITTEE", "가", "b3"));
        Collections.sort(l, TodayTasks.ORDER);
        assertEquals("BOARD", l.get(2).get("date_ms"));
        assertEquals("b3", l.get(0).get("bid_case_id"));   // 금리승인위(5) → 출연금심의(6) → 이사회(7)
        assertEquals("b2", l.get(1).get("bid_case_id"));
    }

    @Test
    public void 같은_날_확정_날짜가_추정_날짜보다_앞() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        Map<String, Object> est = row(Long.valueOf(2), null, "가", "b1");
        est.put("date_estimated", Boolean.TRUE);
        Map<String, Object> fix = row(Long.valueOf(2), null, "나", "b2");
        fix.put("date_estimated", Boolean.FALSE);
        l.add(est);
        l.add(fix);
        Collections.sort(l, TodayTasks.ORDER);
        assertEquals("b2", l.get(0).get("bid_case_id"));
        assertEquals("b1", l.get(1).get("bid_case_id"));
    }

    @Test
    public void 많이_지난_일이_덜_지난_일보다_앞_고비보다_날짜가_먼저() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        l.add(row(Long.valueOf(-1), "PROPOSAL_SUBMIT", "가", "b1"));
        l.add(row(Long.valueOf(-5), "CEREMONY", "가", "b2"));
        Collections.sort(l, TodayTasks.ORDER);
        assertEquals("b2", l.get(0).get("bid_case_id"));
    }

    @Test
    public void 디자이너_전산_줄도_같은_순서_날짜_없음_맨_뒤() {
        // 디자이너·전산 줄은 step_no·date_estimated 키가 없고 date_ms 는 PROPOSAL_SUBMIT·PT·null 뿐 — 같은 ORDER 를 쓴다(공고마감 10 < PT 11)
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        l.add(row(null, null, "가", "b0"));
        l.add(row(Long.valueOf(4), "PT", "가", "b1"));
        l.add(row(Long.valueOf(4), "PROPOSAL_SUBMIT", "나", "b2"));
        l.add(row(Long.valueOf(-2), "PT", "다", "b3"));
        Collections.sort(l, TodayTasks.ORDER);
        assertEquals("b3", l.get(0).get("bid_case_id"));
        assertEquals("b2", l.get(1).get("bid_case_id"));
        assertEquals("b1", l.get(2).get("bid_case_id"));
        assertEquals("b0", l.get(3).get("bid_case_id"));
    }

    private static Map<String, Object> stepRow(Long days, int stepNo, String ms, String bid) {
        Map<String, Object> m = row(days, ms, "가", bid);
        m.put("step_no", Integer.valueOf(stepNo));
        return m;
    }

    @Test
    public void 같은_날_사전준비_단계가_제안서_작성_단계보다_제안서_작성이_협약_단계보다_앞() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        l.add(stepRow(Long.valueOf(0), TodayTasks.stepNo("AFTER_CARE"), null, "b4"));
        l.add(stepRow(Long.valueOf(0), TodayTasks.stepNo(TodayTasks.PREP_WRITE), "PROPOSAL", "b3"));
        l.add(stepRow(Long.valueOf(0), TodayTasks.stepNo("PROFIT"), null, "b1"));
        l.add(stepRow(Long.valueOf(0), TodayTasks.stepNo(TodayTasks.PT), "PT", "b2"));
        Collections.sort(l, TodayTasks.ORDER);
        assertEquals("b1", l.get(0).get("bid_case_id"));
        assertEquals("b3", l.get(1).get("bid_case_id"));
        assertEquals("b2", l.get(2).get("bid_case_id"));
        assertEquals("b4", l.get(3).get("bid_case_id"));
    }

    @Test
    public void step_no_없는_줄은_date_ms_로_대체_번호를_받아_영업_줄과_섞여_정렬() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        l.add(row(Long.valueOf(2), "PT", "가", "d_pt"));                               // 대체 11
        l.add(stepRow(Long.valueOf(2), TodayTasks.stepNo("INST_ANALYSIS"), null, "s3"));   // 3
        l.add(row(Long.valueOf(2), "PROPOSAL", "가", "d_write"));                       // 대체 9
        l.add(stepRow(Long.valueOf(2), TodayTasks.stepNo("AGREE_LEGAL"), null, "s14"));    // 14
        l.add(row(Long.valueOf(2), "PROPOSAL_SUBMIT", "가", "d_sub"));                  // 대체 10
        Collections.sort(l, TodayTasks.ORDER);
        List<Object> got = new ArrayList<Object>();
        for (Map<String, Object> m : l) { got.add(m.get("bid_case_id")); }
        assertEquals(Arrays.<Object>asList("s3", "d_write", "d_sub", "d_pt", "s14"), got);
    }

    // ── 서비스 정적 규칙 ─────────────────────────────────────────────

    private static BidPrep prep(String subject, String inst, String bid) {
        BidPrep p = new BidPrep();
        p.setBidSubjectCd(subject);
        p.setInstitutionId(inst);
        p.setBidCaseId(bid);
        return p;
    }

    @Test
    public void 공식_마감은_현황_표_규칙이다_금고만_공고_마감을_쓴다() {
        Map<String, String> notice = new HashMap<String, String>();
        notice.put("i1", "2026-12-20");
        Map<String, String> record = new HashMap<String, String>();
        Map<String, String> manual = new HashMap<String, String>();
        assertEquals("2026-12-20", TodayTaskService.officialDue(prep(BidSubjects.MAIN_BANK, "i1", "b1"), notice, record, manual));
        assertEquals("2026-12-20", TodayTaskService.officialDue(prep(null, "i1", "b1"), notice, record, manual));
        assertNull("비금고 + 공고 + 수기 없음 = 없음(SubmitDue.of 와 다르다)", TodayTaskService.officialDue(prep("OTHER", "i1", "b1"), notice, record, manual));
        manual.put("b1", "2026-12-24");
        assertEquals("2026-12-24", TodayTaskService.officialDue(prep("OTHER", "i1", "b1"), notice, record, manual));
    }

    @Test
    public void 공식_마감_순서는_금고_수기_기록_공고이고_기록은_진행_중_금고_건에만_붙는다() {   // 12-16 순서가 뒤집혔다(수기가 공고보다 앞)
        Map<String, String> notice = new HashMap<String, String>();
        notice.put("i1", "2026-12-20");
        Map<String, String> record = new HashMap<String, String>();
        record.put("i1", "2026-12-22");
        Map<String, String> manual = new HashMap<String, String>();
        BidPrep main = prep(BidSubjects.MAIN_BANK, "i1", "b1");
        main.setStateCd("IN_PROGRESS");
        assertEquals("기록 > 공고", "2026-12-22", TodayTaskService.officialDue(main, notice, record, manual));
        manual.put("b1", "2026-12-24");
        assertEquals("수기 > 기록 > 공고", "2026-12-24", TodayTaskService.officialDue(main, notice, record, manual));
        manual.clear();
        BidPrep ended = prep(BidSubjects.MAIN_BANK, "i1", "b1");
        ended.setStateCd("CANCELLED");
        assertEquals("끝난 건에는 기록 마감이 붙지 않는다", "2026-12-20", TodayTaskService.officialDue(ended, notice, record, manual));
        BidPrep other = prep("OTHER", "i1", "b1");
        other.setStateCd("IN_PROGRESS");
        assertNull("비금고에는 기록·공고 모두 안 붙는다", TodayTaskService.officialDue(other, notice, record, manual));
    }

    private static SysUser user(String emp, String role) {
        SysUser u = new SysUser();
        u.setEmpNo(emp);
        u.setRole(role);
        u.setStatus("ACTIVE");
        return u;
    }

    @Test
    public void 역할별_보기() {
        assertEquals("MEMBER", TodayTaskService.viewOf(user("1000001", BidAssignmentService.MEMBER_ROLE)));
        assertEquals("LEAD", TodayTaskService.viewOf(user("1000002", BidAssignmentService.LEAD_ROLE)));
        assertEquals("DESIGNER", TodayTaskService.viewOf(user("1000003", com.kbstar.kgi.ggreport.web.support.Teams.DESIGNER_TEAM)));
        assertEquals("IT", TodayTaskService.viewOf(user("1000004", OrgScope.IT_MEMBER_ROLE)));
        assertEquals("IT", TodayTaskService.viewOf(user("1000005", OrgScope.IT_LEAD_ROLE)));
        assertEquals("NONE", TodayTaskService.viewOf(user("1000006", "영업부장")));
        assertEquals("NONE", TodayTaskService.viewOf(user("1000007", "예산팀")));
        assertEquals("NONE", TodayTaskService.viewOf(null));
    }

    @Test
    public void 켜짐_모드_팀은_나와_영업팀_역할만_남긴다() {
        SysUser me = user("1000002", BidAssignmentService.LEAD_ROLE);
        SysUser mate = user("1000001", BidAssignmentService.MEMBER_ROLE);
        SysUser other = user("1000009", BidAssignmentService.LEAD_ROLE);
        Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        for (SysUser u : new SysUser[]{me, mate, other}) { byEmp.put(u.getEmpNo(), u); }
        Set<String> team = new HashSet<String>(Arrays.asList("1000002", "1000001", "1000009", "1000555"));
        Set<String> out = TodayTaskService.salesOnly(team, me, byEmp);
        assertEquals(new HashSet<String>(Arrays.asList("1000002", "1000001")), out);
    }

    @Test
    public void 자동_결재자라_빠진_팀원_수는_결재선이_나를_가리키는_활성_영업팀원만_센다() {
        SysUser lead = user("1000002", BidAssignmentService.LEAD_ROLE);
        SysUser auto = user("1000001", BidAssignmentService.MEMBER_ROLE);
        auto.setApproverEmpNo("1000002");
        auto.setApproverManual(0);
        SysUser manual = user("1000003", BidAssignmentService.MEMBER_ROLE);
        manual.setApproverEmpNo("1000002");
        manual.setApproverManual(1);
        SysUser gone = user("1000004", BidAssignmentService.MEMBER_ROLE);
        gone.setApproverEmpNo("1000002");
        gone.setApproverManual(0);
        gone.setStatus("LOCKED");
        SysUser otherAuto = user("1000005", BidAssignmentService.MEMBER_ROLE);
        otherAuto.setApproverEmpNo("1000009");
        otherAuto.setApproverManual(0);
        SysUser otherLead = user("1000009", BidAssignmentService.LEAD_ROLE);
        List<SysUser> all = Arrays.asList(lead, auto, manual, gone, otherAuto, otherLead);
        Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        for (SysUser u : all) { byEmp.put(u.getEmpNo(), u); }
        assertEquals(1, TodayTaskService.autoApproverExcluded(lead, all, byEmp));
        assertEquals(1, TodayTaskService.autoApproverExcluded(otherLead, all, byEmp));
    }
}
