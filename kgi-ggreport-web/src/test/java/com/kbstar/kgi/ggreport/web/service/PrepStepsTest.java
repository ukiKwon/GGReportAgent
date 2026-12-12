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
        Map<String, String> na3 = marks("BOARD_SECRETARIAT", "NA", "BOARD_AUDIT", "NA", "BOARD_MONITOR", "NA", "BOARD_COMPLIANCE", "NA");
        assertEquals("OPEN", st("BOARD", na3, tasks("T5", "REQUIRED", "TODO")));
        assertEquals("NA", st("BOARD", na3, tasks("T5", "REQUIRED", "NOT_APPLICABLE")));
        assertEquals("DONE", st("BOARD", na3, tasks("T5", "REQUIRED", "DONE")));
        Map<String, String> done3 = marks("BOARD_SECRETARIAT", "DONE", "BOARD_AUDIT", "DONE", "BOARD_MONITOR", "DONE", "BOARD_COMPLIANCE", "DONE");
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

    private static Map<String, String> allOpen() {
        Map<String, String> m = new HashMap<String, String>();
        for (String s : PrepSteps.ORDER) { m.put(s, PrepSteps.OPEN); }
        return m;
    }

    @Test
    public void 상세_진행률은_분모가_늘_16이고_전부_열림이면_0이다() {
        int[] p = PrepSteps.detailProgress(allOpen(), false, false, false, false);
        assertEquals(0, p[0]);
        assertEquals(16, p[1]);
        assertEquals(Integer.valueOf(0), PrepSteps.pct(p[0], p[1]));
    }

    @Test
    public void 상세_진행률은_대상_아님도_끝난_단계로_센다() {
        Map<String, String> m = allOpen();
        for (String s : new String[]{"START", "NOTICE_CHECK", "INST_ANALYSIS", "PROFIT"}) { m.put(s, "DONE"); }
        m.put("FIN_COMMITTEE", "NA"); m.put("BIZ_COMMITTEE", "NA");   // 사전준비 7 중 6 끝남(이사회 열림)
        m.put("PRESENT_DOC", "NA");                                  // 폐지 칸 — 16단계에 없다
        int[] p = PrepSteps.detailProgress(m, false, false, false, false);
        assertEquals(6, p[0]);
        assertEquals(16, p[1]);
    }

    @Test
    public void 상세_진행률의_PT는_사실이거나_옛_칸이_끝_또는_대상_아님이다() {
        Map<String, String> m = allOpen();
        assertEquals(0, PrepSteps.detailProgress(m, false, false, false, false)[0]);
        assertEquals(1, PrepSteps.detailProgress(m, false, false, false, true)[0]);
        m.put("PT", "NA");
        assertEquals(1, PrepSteps.detailProgress(m, false, false, false, false)[0]);
        m.put("PT", "DONE");
        assertEquals(1, PrepSteps.detailProgress(m, false, false, false, false)[0]);
        assertEquals(1, PrepSteps.detailProgress(m, false, false, false, true)[0]);   // 둘 다여도 한 단계
    }

    @Test
    public void 상세_진행률의_협약서는_협약서와_협약체결품의가_모두_끝나야_한다() {
        Map<String, String> m = allOpen();
        m.put("AGREE_LEGAL", "DONE");
        assertEquals(0, PrepSteps.detailProgress(m, false, false, false, false)[0]);
        m.put("CONTRACT_APPR", "NA");
        assertEquals(1, PrepSteps.detailProgress(m, false, false, false, false)[0]);
        m.put("AGREE_LEGAL", "OPEN"); m.put("CONTRACT_APPR", "DONE");
        assertEquals(0, PrepSteps.detailProgress(m, false, false, false, false)[0]);
        // 제안서 작성 사실 3개가 각각 한 단계씩
        assertEquals(3, PrepSteps.detailProgress(m, true, true, true, false)[0]);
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
    public void 지금_단계는_뒤_구간이_시작됐으면_그_구간의_첫_미완료_칸이다() {
        Map<String, String> all = new HashMap<String, String>();
        for (String s : PrepSteps.ORDER) { all.put(s, PrepSteps.OPEN); }
        all.put("START", "DONE");
        assertEquals("NOTICE_CHECK", PrepSteps.currentStep(all, false));
        assertEquals("PROPOSAL", PrepSteps.currentStep(all, true));
        all.put("RESULT", "DONE");
        assertEquals("PRIORITY_NEGO", PrepSteps.currentStep(all, false));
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
        Map<String, String> na = marks("BOARD_SECRETARIAT", "NA", "BOARD_AUDIT", "NA", "BOARD_MONITOR", "NA", "BOARD_COMPLIANCE", "NA");
        PrepSteps.StageIn x = in("BOARD", na, tasks());
        assertEquals("NON_TARGET", PrepSteps.hold(x).cd);
        assertEquals("NA", PrepSteps.state(x));
        x.matExists = true;   // 자료가 있으면 대상으로 본다
        assertEquals("TARGET", PrepSteps.hold(x).cd);
    }

    @Test
    public void 이사회_기록_없음_옛_DONE은_대상_완료_LEGACY_칸_하나라도_있으면_대상_아무것도_없으면_UNKNOWN() {
        Map<String, String> done = marks("BOARD_SECRETARIAT", "DONE", "BOARD_AUDIT", "DONE", "BOARD_MONITOR", "DONE", "BOARD_COMPLIANCE", "NA");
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
        assertEquals(false, PrepSteps.sections(x).get("SHEET"));   // 구획은 비어 있어도 완료가 유지된다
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
    public void 위원회_완료는_개최일_미정_아님과_승인안_결과는_선택() {   // 사용자 12-05 — 두 위원회 같은 규칙
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE"}) {
            PrepSteps.StageIn x = in(s, marks(), tasks());
            com.kbstar.kgi.ggreport.web.domain.PrepStage r = rev("TARGET", 1, "NEXT");
            x.rev = r;
            assertEquals(s, Arrays.asList("DATE", "SHEET"), new java.util.ArrayList<String>(PrepSteps.sections(x).keySet()));
            assertEquals(s, "OPEN", PrepSteps.state(x));
            assertEquals(s, true, PrepSteps.doneStale(x));
            x.planTbd = true; x.sheetReady = true; x.sheetEver = true;
            assertEquals(s + " 미정은 개최일로 치지 않는다", "OPEN", PrepSteps.state(x));
            x.planTbd = false; x.planDate = "2027-03-10";
            assertEquals(s + " 결과 없이도 완료", "DONE", PrepSteps.state(x));
            assertEquals(s, false, PrepSteps.doneStale(x));
            x.sheetReady = false;   // 승인안을 만들었다가 지움(sheetEver 는 true 그대로) — 옛 기준 완료 유지에 해당하지 않는다
            r.setResultCd("PASSED");
            assertEquals(s + " 결과는 완료 조건이 아니다", "OPEN", PrepSteps.state(x));
            assertEquals(s, true, PrepSteps.doneStale(x));
        }
    }

    @Test
    public void 위원회_옛_완료_유지는_승인안을_만든_적이_없고_옛_기준을_만족할_때만() {   // 팀 결정 12-05·security 3번
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE"}) {
            PrepSteps.StageIn x = in(s, marks(), tasks());
            com.kbstar.kgi.ggreport.web.domain.PrepStage r = rev("TARGET", 1, "NEXT");   // 옛 규칙(개최일 + 결과)으로 [다음]을 누른 건
            r.setResultCd("PASSED");
            x.rev = r;
            x.planDate = "2027-03-10";
            assertEquals(s + " 승인안 없이도 옛 완료 유지", "DONE", PrepSteps.state(x));
            assertEquals(s, false, PrepSteps.doneStale(x));
            assertEquals(s + " 새 구획은 여전히 열려 있다", false, PrepSteps.sections(x).get("SHEET"));
            x.planDate = null; x.planTbd = true;
            assertEquals(s + " 옛 기준은 미정도 개최일로 쳤다", "DONE", PrepSteps.state(x));
            r.setResultCd(null);
            assertEquals(s + " 옛 기준도 못 채우면 열림", "OPEN", PrepSteps.state(x));
            assertEquals(s, true, PrepSteps.doneStale(x));
            r.setResultCd("REJECTED");
            x.sheetEver = true;   // 승인안을 한 번이라도 만들면 새 규칙만
            assertEquals(s + " 승인안을 만든 뒤에는 새 규칙", "OPEN", PrepSteps.state(x));
            assertEquals(s, true, PrepSteps.doneStale(x));
            x.sheetEver = false;
            r.setDoneYn(0);   // 완료 표시가 없으면 옛 기준을 채워도 완료가 아니다
            assertEquals(s, "OPEN", PrepSteps.state(x));
            assertEquals(s, false, PrepSteps.doneStale(x));
        }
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
        Map<String, String> m = marks("BOARD_SECRETARIAT", "DONE", "BOARD_AUDIT", "NA", "BOARD_MONITOR", "NA", "BOARD_COMPLIANCE", "NONE");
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

    // ---- NEXT 145 3b 금리 승인 RATE_PRE ----
    private static final String OLD = "2026-11-01T01:00:00.000000+00:00";

    private static PrepSteps.StageIn rate(com.kbstar.kgi.ggreport.web.domain.PrepStage r, String boardState, String confirmedAt, String closedAt, int docs) {
        PrepSteps.StageIn x = new PrepSteps.StageIn("RATE_PRE");
        x.rev = r; x.boardState = boardState; x.confirmedAt = confirmedAt; x.boardClosedAt = closedAt; x.docCount = docs;
        return x;
    }

    private static com.kbstar.kgi.ggreport.web.domain.PrepStage approved(String date) {
        com.kbstar.kgi.ggreport.web.domain.PrepStage r = rev("TARGET", 0, null);
        r.setResultCd("APPROVED"); r.setFactDate(date);
        return r;
    }

    @Test
    public void 종료된_별도_금리_승인_단계는_진행_순서에서_제외하고_기존_코드를_해석한다() {
        assertEquals(-1, PrepSteps.ORDER.indexOf("RATE_PRE"));
        assertEquals("RATE_PRE", PrepSteps.byCode("RATE_PRE"));
        assertEquals("TARGET", PrepSteps.planKind("RATE_PRE"));
        assertEquals(Arrays.asList("BOARD", "PROPOSAL_SUBMIT"), PrepSteps.fallback("RATE_PRE"));
        assertEquals(false, PrepSteps.isStageStep("RATE_PRE"));
        assertEquals(true, PrepSteps.isHoldStep("RATE_PRE"));   // 12-06 — hold·done 끝점은 받는다(개최일 plan 용 isStageStep 은 그대로)
        assertEquals("OPEN", st("RATE_PRE", marks("RATE_PRE", "DONE"), tasks()));   // 옛 4인자는 손 칸을 보지 않는다
    }

    @Test
    public void 금리_승인_추정은_확정과_이사회_판정이_모두_구현일_전이고_이사회가_닫혔을_때만() {
        PrepSteps.StageIn x = rate(null, "NA", OLD, OLD, 0);
        assertEquals("NON_TARGET", PrepSteps.hold(x).cd);
        assertEquals(true, PrepSteps.ratePreInferred(x));
        assertEquals("NA", PrepSteps.state(x));
        assertEquals("NA", PrepSteps.state(rate(null, "DONE", OLD, OLD, 0)));
        String now = com.kbstar.kgi.ggreport.web.support.Times.nowIso();
        assertEquals("P1-1 이사회 판정이 새로우면", "OPEN", PrepSteps.state(rate(null, "NA", OLD, now, 0)));
        assertEquals("확정이 새로우면", "OPEN", PrepSteps.state(rate(null, "NA", now, OLD, 0)));
        assertEquals("이사회 열림", "OPEN", PrepSteps.state(rate(null, "OPEN", OLD, OLD, 0)));
        assertEquals("판정 시각 모름", "OPEN", PrepSteps.state(rate(null, "NA", OLD, null, 0)));
        assertEquals("문서가 있으면 추정하지 않는다", "OPEN", PrepSteps.state(rate(null, "NA", OLD, OLD, 1)));
        assertEquals("UNKNOWN", PrepSteps.hold(rate(null, "NA", OLD, now, 0)).cd);
    }

    @Test
    public void 금리_승인은_승인일과_승인안과_다음으로_끝나고_옛_완료는_승인안이_없을_때만_남는다() {
        PrepSteps.StageIn x = rate(rev("TARGET", 0, null), "NA", OLD, OLD, 0);
        assertEquals("TARGET", PrepSteps.hold(x).cd);
        assertEquals(false, PrepSteps.ratePreInferred(x));
        assertEquals(Arrays.asList("DATE", "SHEET"), new java.util.ArrayList<String>(PrepSteps.sections(x).keySet()));
        assertEquals("OPEN", PrepSteps.state(x));
        x.rev.setFactDate("2026-12-05"); x.sheetReady = true;
        assertEquals("구획이 다 끝나도 [다음] 전에는 열림", "OPEN", PrepSteps.state(x));
        x.rev.setDoneYn(1); x.rev.setDoneSrc("NEXT");
        assertEquals("DONE", PrepSteps.state(x));
        assertEquals(false, PrepSteps.doneStale(x));
        x.sheetReady = false;
        assertEquals("OPEN", PrepSteps.state(x));
        assertEquals(true, PrepSteps.doneStale(x));
        PrepSteps.StageIn old = rate(approved("2026-11-20"), "NA", OLD, OLD, 1);   // 12-04 방식으로 끝난 건
        assertEquals(true, PrepSteps.ratePreLegacyDone(old));
        assertEquals("DONE", PrepSteps.state(old));
        assertEquals(false, PrepSteps.doneStale(old));
        old.docCount = 0;
        assertEquals("문서가 없으면 옛 기준도 아님", "OPEN", PrepSteps.state(old));
        old.docCount = 1; old.sheetEver = true;
        assertEquals("승인안을 한 번 만들면 새 규칙만", "OPEN", PrepSteps.state(old));
        x.rev = rev("UNKNOWN", 0, null); x.docCount = 0;                   // 되돌림 — 12-04 추정 그대로
        assertEquals("NA", PrepSteps.state(x));
        assertEquals(true, PrepSteps.ratePreInferred(x));
        x.docExtra = 1;                                                    // security 12-06 — 담당자 파일(RATE_DOC)도 추정을 막는다
        assertEquals(false, PrepSteps.ratePreInferred(x));
        assertEquals("OPEN", PrepSteps.state(x));
        x.docExtra = 0;
        x.rev = rev("NON_TARGET", 0, null);
        assertEquals("NA", PrepSteps.state(x));
        assertEquals(false, PrepSteps.ratePreInferred(x));
    }

    @Test
    public void 구현일은_KST_자정이고_비교는_시각_기준이다() {
        java.time.Instant since = PrepSteps.RATE_PRE_SINCE;
        assertEquals(true, PrepSteps.beforeSince(com.kbstar.kgi.ggreport.web.support.Times.iso(since.minusSeconds(1))));
        assertEquals(false, PrepSteps.beforeSince(com.kbstar.kgi.ggreport.web.support.Times.iso(since)));
        String kst = since.atOffset(java.time.ZoneOffset.ofHours(9)).toString();
        assertEquals(true, kst.startsWith(PrepSteps.RATE_PRE_SINCE_KST + "T00:00"));
        assertEquals(false, PrepSteps.beforeSince(kst));
        assertEquals(false, PrepSteps.beforeSince("2026-11-01 10:00:00"));   // 오프셋 없는 값은 모름 → 추정 안 함
        assertEquals(false, PrepSteps.beforeSince(null));
    }

    @Test
    public void 가장_늦은_시각은_오프셋을_맞춰_고르고_하나라도_모르면_null() {
        assertEquals("2026-11-02T00:30:00+09:00",
                PrepSteps.latestIso(Arrays.asList("2026-11-01T10:00:00.000000+00:00", "2026-11-02T00:30:00+09:00")));
        assertNull(PrepSteps.latestIso(Arrays.asList(OLD, null)));
        assertNull(PrepSteps.latestIso(Arrays.asList(OLD, "x")));
        assertNull(PrepSteps.latestIso(java.util.Collections.<String>emptyList()));
    }

    @Test
    public void 금리_승인용_이사회_판정은_보수적이다() {
        Map<String, String> na = marks("BOARD_SECRETARIAT", "NA", "BOARD_AUDIT", "NA", "BOARD_MONITOR", "NA", "BOARD_COMPLIANCE", "NA");
        assertEquals("NA", PrepSteps.boardStateForRatePre(null, na, false, false));
        assertEquals("OPEN", PrepSteps.boardStateForRatePre(null, na, false, true));    // 자료가 있으면 대상(옛 완료 아님)
        Map<String, String> done = marks("BOARD_SECRETARIAT", "DONE", "BOARD_AUDIT", "DONE", "BOARD_MONITOR", "DONE", "BOARD_COMPLIANCE", "NA");
        assertEquals("DONE", PrepSteps.boardStateForRatePre(null, done, true, true));
        assertEquals("OPEN", PrepSteps.boardStateForRatePre(null, done, false, false));
        assertEquals("NA", PrepSteps.boardStateForRatePre(rev("NON_TARGET", 0, null), done, true, true));
        assertEquals("DONE", PrepSteps.boardStateForRatePre(rev("TARGET", 1, "LEGACY"), marks(), false, false));
        assertEquals("OPEN", PrepSteps.boardStateForRatePre(rev("TARGET", 1, "NEXT"), marks(), false, false));   // 구획을 보지 않으므로 닫힘이라 하지 않는다
        assertEquals("OPEN", PrepSteps.boardStateForRatePre(rev("UNKNOWN", 0, null), na, false, false));
    }

    @Test
    public void 금리_승인을_건너뛴_옛_건은_지금_할_단계가_뒤로_가지_않는다() {
        Map<String, String> all = new HashMap<String, String>();
        for (String s : PrepSteps.ORDER) { all.put(s, PrepSteps.DONE); }
        all.put("RATE_PRE", PrepSteps.OPEN);
        all.put("PT", PrepSteps.OPEN);
        assertEquals("PT", PrepSteps.firstOpen(all));
    }
}
