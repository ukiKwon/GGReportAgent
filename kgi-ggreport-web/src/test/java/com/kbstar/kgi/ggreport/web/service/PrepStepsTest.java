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
        assertNull(PrepSteps.planKind("PROPOSAL_SUBMIT"));
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD", "PT", "CEREMONY"}) { assertEquals(s, "EVENT", PrepSteps.planKind(s)); }   // 143 단계 2: 이사회도 plan EVENT
        assertEquals("TARGET", PrepSteps.planKind("PROFIT"));
        assertEquals("TARGET", PrepSteps.planKind("RESULT"));
        assertEquals("EVENT", PrepSteps.dateKind("BOARD"));
        assertEquals("PLAN", PrepSteps.MILESTONES.get("BOARD"));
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

    // ---- NEXT 143 단계 1 — 5·6·7단계 개최 여부·구획·상태(기록 없음 = 기존 건 사실 추정). 순수 함수만. ----

    private static PrepSteps.StageIn in(String step, Map<String, String> marks, Map<String, PrepSteps.Task> tasks) {
        PrepSteps.StageIn x = new PrepSteps.StageIn(step);
        x.marks = marks;
        x.tasks = tasks;
        return x;
    }

    private static com.kbstar.kgi.ggreport.web.domain.PrepStage rev(String hold, int doneYn, String doneSrc) {
        com.kbstar.kgi.ggreport.web.domain.PrepStage r = new com.kbstar.kgi.ggreport.web.domain.PrepStage();
        r.setHoldCd(hold);
        r.setDoneYn(doneYn);
        r.setDoneSrc(doneSrc);
        return r;
    }

    @Test
    public void 위원회_기록_없음_손_칸_DONE은_대상_완료_LEGACY() {
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE"}) {
            PrepSteps.StageIn x = in(s, marks(s, "DONE"), tasks());
            PrepSteps.Hold h = PrepSteps.hold(x);
            assertEquals(s, "TARGET", h.cd);
            assertEquals(s, true, h.legacyDone);
            assertEquals(s, "DONE", PrepSteps.state(x));
            assertEquals(s, false, PrepSteps.doneStale(x));
        }
    }

    @Test
    public void 위원회_기록_없음_NA는_비대상_진행은_대상_그_밖은_UNKNOWN_OPEN() {
        assertEquals("NON_TARGET", PrepSteps.hold(in("FIN_COMMITTEE", marks("FIN_COMMITTEE", "NA"), tasks())).cd);
        assertEquals("NA", PrepSteps.state(in("FIN_COMMITTEE", marks("FIN_COMMITTEE", "NA"), tasks())));
        PrepSteps.StageIn ip = in("BIZ_COMMITTEE", marks("BIZ_COMMITTEE", "IN_PROGRESS"), tasks());
        assertEquals("TARGET", PrepSteps.hold(ip).cd);
        assertEquals(false, PrepSteps.hold(ip).legacyDone);
        assertEquals("OPEN", PrepSteps.state(ip));
        for (String m : new String[]{"NONE", "WON", "LOST"}) {
            PrepSteps.StageIn x = in("FIN_COMMITTEE", marks("FIN_COMMITTEE", m), tasks());
            assertEquals(m, "UNKNOWN", PrepSteps.hold(x).cd);
            assertEquals(m, "OPEN", PrepSteps.state(x));
        }
        PrepSteps.StageIn none = in("FIN_COMMITTEE", marks(), tasks());   // 아무 기록 없음
        assertEquals("UNKNOWN", PrepSteps.hold(none).cd);
        assertEquals("OPEN", PrepSteps.state(none));
    }

    @Test
    public void 이사회_기록_없음_세_칸_모두_NA이고_자료_없음은_비대상() {
        Map<String, String> na = marks("BOARD_SECRETARIAT", "NA", "BOARD_AUDIT", "NA", "BOARD_COMPLIANCE", "NA");
        PrepSteps.StageIn x = in("BOARD", na, tasks());
        assertEquals("NON_TARGET", PrepSteps.hold(x).cd);
        assertEquals("NA", PrepSteps.state(x));
        x.matExists = true;   // 자료가 있으면 대상으로 본다
        assertEquals("TARGET", PrepSteps.hold(x).cd);
    }

    @Test
    public void 이사회_기록_없음_옛_DONE은_대상_완료_LEGACY_칸_하나라도_있으면_대상_아무것도_없으면_UNKNOWN() {
        Map<String, String> done = marks("BOARD_SECRETARIAT", "DONE", "BOARD_AUDIT", "DONE", "BOARD_COMPLIANCE", "NA");
        PrepSteps.StageIn d = in("BOARD", done, tasks("T5", "REQUIRED", "DONE"));
        assertEquals("TARGET", PrepSteps.hold(d).cd);
        assertEquals(true, PrepSteps.hold(d).legacyDone);
        assertEquals("DONE", PrepSteps.state(d));
        PrepSteps.StageIn partial = in("BOARD", marks("BOARD_AUDIT", "DONE"), tasks());
        assertEquals("TARGET", PrepSteps.hold(partial).cd);
        assertEquals(false, PrepSteps.hold(partial).legacyDone);
        assertEquals("OPEN", PrepSteps.state(partial));
        PrepSteps.StageIn blank = in("BOARD", marks(), tasks());
        assertEquals("UNKNOWN", PrepSteps.hold(blank).cd);
        assertEquals("OPEN", PrepSteps.state(blank));
    }

    @Test
    public void 옛_완료_LEGACY는_개정이_있어도_구획이_비어_있어도_사라지지_않는다() {
        PrepSteps.StageIn x = in("FIN_COMMITTEE", marks(), tasks());
        x.rev = rev("TARGET", 1, "LEGACY");   // 첫 쓰기가 추정값(옛 완료)을 기준으로 만든 개정
        assertEquals("TARGET", PrepSteps.hold(x).cd);
        assertEquals("DONE", PrepSteps.state(x));
        assertEquals(false, PrepSteps.doneStale(x));
        assertEquals(false, PrepSteps.sections(x).get("RESULT"));   // 구획은 비어 있어도 완료가 유지된다
    }

    @Test
    public void 개정이_있으면_개정_값이_추정보다_먼저다() {
        PrepSteps.StageIn x = in("FIN_COMMITTEE", marks("FIN_COMMITTEE", "DONE"), tasks());
        x.rev = rev("NON_TARGET", 0, null);
        assertEquals("NON_TARGET", PrepSteps.hold(x).cd);
        assertEquals("NA", PrepSteps.state(x));
        x.rev = rev("UNKNOWN", 0, null);
        assertEquals("OPEN", PrepSteps.state(x));
    }

    @Test
    public void 새_완료는_필수_구획이_모두_끝나야_DONE_되돌리면_OPEN과_done_stale() {
        PrepSteps.StageIn x = in("FIN_COMMITTEE", marks(), tasks());
        com.kbstar.kgi.ggreport.web.domain.PrepStage r = rev("TARGET", 1, "NEXT");
        x.rev = r;
        assertEquals("OPEN", PrepSteps.state(x));            // 날짜·결과 없음
        assertEquals(true, PrepSteps.doneStale(x));
        x.planTbd = true;                                    // 미정도 개최일자 구획은 끝난 것
        r.setResultCd("PASSED");
        assertEquals("DONE", PrepSteps.state(x));
        assertEquals(false, PrepSteps.doneStale(x));
        r.setResultCd(null);                                 // 결과를 지우면 다시 열림
        assertEquals("OPEN", PrepSteps.state(x));
        assertEquals(true, PrepSteps.doneStale(x));
    }

    @Test
    public void 이사회_구획2_확인은_자료와_버전이_같을_때만_끝_버전이_바뀌면_stale() {
        PrepSteps.StageIn x = in("BOARD", marks(), tasks());
        x.matExists = true;
        x.matId = Long.valueOf(7L);
        x.matSnapNo = Integer.valueOf(2);
        com.kbstar.kgi.ggreport.web.domain.PrepStage r = rev("TARGET", 0, null);
        r.setMatId(Long.valueOf(7L));
        r.setMatSnapNo(Integer.valueOf(2));
        x.rev = r;
        assertEquals(true, PrepSteps.sections(x).get("MAT_CHECK"));
        assertEquals(false, PrepSteps.matCheckStale(x));
        x.matSnapNo = Integer.valueOf(3);
        assertEquals(false, PrepSteps.sections(x).get("MAT_CHECK"));
        assertEquals(true, PrepSteps.matCheckStale(x));
        x.rev = rev("TARGET", 0, null);                      // 확인 없음 — stale 아님
        assertEquals(false, PrepSteps.matCheckStale(x));
    }

    @Test
    public void 이사회_구획5_결과와_구획6_세_칸() {
        Map<String, String> m = marks("BOARD_SECRETARIAT", "DONE", "BOARD_AUDIT", "NA", "BOARD_COMPLIANCE", "NONE");
        PrepSteps.StageIn x = in("BOARD", m, tasks());
        x.rev = rev("TARGET", 0, null);
        assertEquals(false, PrepSteps.sections(x).get("CELLS"));
        m.put("BOARD_COMPLIANCE", "DONE");
        assertEquals(true, PrepSteps.sections(x).get("CELLS"));
        assertEquals(false, PrepSteps.sections(x).get("RESULT"));
        x.matResult = "REJECTED";
        assertEquals(true, PrepSteps.sections(x).get("RESULT"));
        x.matResult = "SCHEDULED";
        assertEquals(false, PrepSteps.sections(x).get("RESULT"));
        assertEquals(false, PrepSteps.sections(x).get("DATE"));
        x.planDate = "2027-03-10";
        assertEquals(true, PrepSteps.sections(x).get("DATE"));
    }

    @Test
    public void 기존_state_4인자_동작은_그대로다() {
        assertEquals("DONE", st("FIN_COMMITTEE", marks("FIN_COMMITTEE", "DONE"), tasks()));
        assertEquals("NA", st("FIN_COMMITTEE", marks("FIN_COMMITTEE", "NA"), tasks()));
        assertEquals("OPEN", st("BOARD", marks(), tasks()));
    }

    // ---- NEXT 145 서버 3b — 제시 금리 승인 RATE_PRE(ORDER 밖 기록 단계). 순수 함수만. ----

    private static final String OLD = "2026-11-01T00:00:00.000000+00:00";    // RATE_PRE_SINCE 이전
    private static final String NEW = "2026-12-05T00:00:00.000000+00:00";    // RATE_PRE_SINCE 이후

    /** 이사회가 닫힌(DONE) 옛 건 — 추정 4조건을 모두 만족하는 기준 입력. */
    private static PrepSteps.StageIn rate(com.kbstar.kgi.ggreport.web.domain.PrepStage rev) {
        PrepSteps.StageIn x = new PrepSteps.StageIn(PrepSteps.RATE_PRE);
        x.rev = rev;
        x.confirmedAt = OLD;
        x.boardState = PrepSteps.DONE;
        x.boardClosedAt = OLD;
        return x;
    }

    private static com.kbstar.kgi.ggreport.web.domain.PrepStage rateRev(String hold, String result, String factDate) {
        com.kbstar.kgi.ggreport.web.domain.PrepStage r = rev(hold, 0, null);
        r.setResultCd(result);
        r.setFactDate(factDate);
        return r;
    }

    @Test
    public void RATE_PRE는_ORDER_밖_기록_단계다() {
        org.junit.Assert.assertFalse(PrepSteps.ORDER.contains(PrepSteps.RATE_PRE));
        org.junit.Assert.assertNull(PrepSteps.byCode(PrepSteps.RATE_PRE));
        org.junit.Assert.assertNull(PrepSteps.FALLBACK.get(PrepSteps.RATE_PRE));
        org.junit.Assert.assertTrue(PrepSteps.isRecordStep(PrepSteps.RATE_PRE));
        org.junit.Assert.assertFalse(PrepSteps.isStageStep(PrepSteps.RATE_PRE));
        org.junit.Assert.assertTrue(PrepSteps.isRecordStep("BOARD"));
        assertEquals("OPEN", st(PrepSteps.RATE_PRE, marks(), tasks()));
    }

    @Test
    public void RATE_PRE_추정은_4조건을_모두_만족할_때만_대상_아님이다() {
        PrepSteps.StageIn x = rate(null);   // 기록 없음 + BOARD DONE + 확정·이사회 닫힘 모두 SINCE 이전
        assertEquals(true, PrepSteps.ratePreInferred(x));
        assertEquals("NON_TARGET", PrepSteps.hold(x).cd);
        assertEquals("NA", PrepSteps.state(x));
        x.boardState = PrepSteps.NA;
        assertEquals("BOARD 가 대상 아님으로 닫혀도 추정", "NA", PrepSteps.state(x));
    }

    @Test
    public void RATE_PRE_추정_조건_가_명시_체크가_있으면_추정하지_않는다() {
        PrepSteps.StageIn t = rate(rateRev("TARGET", "APPROVED", "2026-11-20"));
        assertEquals(false, PrepSteps.ratePreInferred(t));
        assertEquals("TARGET", PrepSteps.hold(t).cd);
        PrepSteps.StageIn n = rate(rateRev("NON_TARGET", null, null));
        assertEquals(false, PrepSteps.ratePreInferred(n));
        assertEquals("NON_TARGET", PrepSteps.hold(n).cd);   // 명시 대상 아님(추정 아님)
    }

    @Test
    public void RATE_PRE_추정_조건_나_BOARD가_열려_있으면_추정하지_않는다() {
        PrepSteps.StageIn x = rate(null);
        x.boardState = PrepSteps.OPEN;
        assertEquals(false, PrepSteps.ratePreInferred(x));
        assertEquals("UNKNOWN", PrepSteps.hold(x).cd);
        assertEquals("OPEN", PrepSteps.state(x));
        x.boardState = null;
        assertEquals(false, PrepSteps.ratePreInferred(x));
    }

    @Test
    public void RATE_PRE_추정_조건_다_제안_확정이_SINCE_이후거나_모르면_추정하지_않는다() {
        PrepSteps.StageIn x = rate(null);
        x.confirmedAt = NEW;
        assertEquals(false, PrepSteps.ratePreInferred(x));
        assertEquals("OPEN", PrepSteps.state(x));
        x.confirmedAt = null;
        assertEquals(false, PrepSteps.ratePreInferred(x));
        x.confirmedAt = PrepSteps.RATE_PRE_SINCE;   // 같은 시각 = 이전이 아니다
        assertEquals(false, PrepSteps.ratePreInferred(x));
    }

    @Test
    public void RATE_PRE_추정_조건_라_배포_전_확정이어도_이사회가_배포_뒤에_닫혔거나_증명할_수_없으면_추정하지_않는다() {
        PrepSteps.StageIn x = rate(null);   // 확정은 배포 전(OLD)
        x.boardClosedAt = NEW;              // 이사회 판정은 배포 뒤
        assertEquals(false, PrepSteps.ratePreInferred(x));
        assertEquals("UNKNOWN", PrepSteps.hold(x).cd);
        assertEquals("OPEN", PrepSteps.state(x));
        x.boardClosedAt = null;             // 증명 시각이 없다 — 안전한 쪽
        assertEquals(false, PrepSteps.ratePreInferred(x));
        x.boardClosedAt = "";
        assertEquals(false, PrepSteps.ratePreInferred(x));
    }

    @Test
    public void RATE_PRE_승인_받음은_승인일과_문서가_있어야_DONE이다() {
        PrepSteps.StageIn x = rate(rateRev("TARGET", "APPROVED", "2026-11-20"));
        x.docCount = 1;
        assertEquals("DONE", PrepSteps.state(x));
        assertEquals(Arrays.asList("RESULT", "DATE", "DOC"), new java.util.ArrayList<String>(PrepSteps.sections(x).keySet()));
        x.docCount = 0;   // 문서 없음 → OPEN
        assertEquals("OPEN", PrepSteps.state(x));
        assertEquals(false, PrepSteps.sections(x).get("DOC"));
        assertEquals(true, PrepSteps.sections(x).get("RESULT"));
        assertEquals(true, PrepSteps.sections(x).get("DATE"));
        PrepSteps.StageIn noDate = rate(rateRev("TARGET", "APPROVED", null));
        noDate.docCount = 2;
        assertEquals("승인일이 없으면 OPEN", "OPEN", PrepSteps.state(noDate));
        assertEquals(false, PrepSteps.sections(noDate).get("DATE"));
        assertEquals("완료 표시를 쓰지 않아 done_stale 이 없다", false, PrepSteps.doneStale(x));
    }

    @Test
    public void RATE_PRE_승인_받음에서_대상_아님으로_바꿀_수_있고_UNKNOWN으로_되돌리면_다시_추정한다() {
        PrepSteps.StageIn approved = rate(rateRev("TARGET", "APPROVED", "2026-11-20"));
        approved.docCount = 1;
        assertEquals("DONE", PrepSteps.state(approved));
        PrepSteps.StageIn nt = rate(rateRev("NON_TARGET", null, null));   // 새 개정 — 승인 받음 이력은 앞 개정에 남는다
        nt.docCount = 1;                                                  // 올린 문서는 그대로 남는다
        assertEquals("NA", PrepSteps.state(nt));
        PrepSteps.StageIn back = rate(rateRev("UNKNOWN", null, null));    // 되돌림 — 조건을 만족하는 옛 건은 다시 추정
        assertEquals(true, PrepSteps.ratePreInferred(back));
        assertEquals("NA", PrepSteps.state(back));
        back.confirmedAt = NEW;                                           // 새 건은 '확인 필요'
        assertEquals(false, PrepSteps.ratePreInferred(back));
        assertEquals("OPEN", PrepSteps.state(back));
    }
}
