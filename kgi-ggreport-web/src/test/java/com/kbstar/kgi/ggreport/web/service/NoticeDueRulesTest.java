package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidCase;
import com.kbstar.kgi.ggreport.web.domain.NoticeDueRow;
import com.kbstar.kgi.ggreport.web.domain.NoticeDueTag;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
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
        assertTrue(NoticeDueRules.recordSettles(rec("DELAYED", "2026-11-29"), today));   // NEXT 171 — 다음 확인일과 무관, 지연은 늘 해결
        assertTrue(NoticeDueRules.recordSettles(rec("DELAYED", null), today));
        assertFalse(NoticeDueRules.recordSettles(rec("MYSTERY", null), today));
        assertFalse(NoticeDueRules.recordSettles(null, today));
    }

    // ── 12-16 공고 기간(담당 시작일) 겹침 ──────────────

    private static Map<String, Object> recP(String status, String start, boolean tbd) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("status_cd", status);
        m.put("notice_start_date", start);
        m.put("notice_start_tbd", tbd);
        return m;
    }

    @Test
    public void 담당_예정일은_자료_예정일보다_앞서고_근거는_record() {
        String today = "2026-12-16";
        assertArrayEquals(new String[]{"2026-12-17", "record"},
                NoticeDueRules.expected(recP("DELAYED", "2026-12-17", false), today, bid("2026-11-20", null), null, null, null, null));
        assertArrayEquals(new String[]{"2026-12-15", "record"},
                NoticeDueRules.expected(recP("DELAYED", "2026-12-15", false), today, bid("2026-11-20", null), null, null, null, null));
    }

    @Test
    public void 확정_공고일이면_공고가_남은_것이라_null_미정이면_추정을_가려_null() {
        String today = "2026-12-16";
        assertNull(NoticeDueRules.expected(recP("IN_PROGRESS", "2026-12-15", false), today, bid("2026-11-20", null), "2026-10-01", 0, null, null));
        assertNull("공고 종료 + 지난 날짜도 확정 공고일", NoticeDueRules.expected(recP("CLOSED", "2026-12-01", false), today, bid("2026-11-20", null), null, null, null, null));
        assertNull(NoticeDueRules.expected(recP("DELAYED", null, true), today, null, "2026-10-01", 0, null, null));
        // 비움이면 기존 순서 그대로
        assertArrayEquals(new String[]{"2026-10-01", "institution"},
                NoticeDueRules.expected(recP("DELAYED", null, false), today, null, "2026-10-01", 0, null, null));
        assertArrayEquals(new String[]{"2026-10-01", "institution"}, NoticeDueRules.expected(null, today, null, "2026-10-01", 0, null, null));
    }

    @Test
    public void 지연_기록은_지난_담당_예정일이면_다시_미처리_나머지는_그대로_해결() {
        String today = "2026-12-16";
        assertFalse("DELAYED + 어제", NoticeDueRules.recordSettles(recP("DELAYED", "2026-12-15", false), today));
        assertTrue("DELAYED + 오늘", NoticeDueRules.recordSettles(recP("DELAYED", "2026-12-16", false), today));
        assertTrue("DELAYED + 미래", NoticeDueRules.recordSettles(recP("DELAYED", "2026-12-17", false), today));
        assertTrue("DELAYED + 미정", NoticeDueRules.recordSettles(recP("DELAYED", null, true), today));
        assertTrue("DELAYED + 날짜 없음", NoticeDueRules.recordSettles(recP("DELAYED", null, false), today));
        assertTrue("CLOSED + 어제", NoticeDueRules.recordSettles(recP("CLOSED", "2026-12-15", false), today));
        assertTrue("NO_BID + 어제", NoticeDueRules.recordSettles(recP("NO_BID", "2026-12-15", false), today));
        assertTrue("IN_PROGRESS + 내일", NoticeDueRules.recordSettles(recP("IN_PROGRESS", "2026-12-17", false), today));
    }

    // ── tagOf (NoticeDueService) — 수의계약 예외 판정 입력 ──────────────

    private static NoticeDueRow row(String bc, String inst) {
        NoticeDueRow r = new NoticeDueRow();
        r.setBidCaseId(bc);
        r.setInstitutionId(inst);
        return r;
    }

    private static NoticeDueTag tag(String inst, String bc, String tagCd, String subj) {
        NoticeDueTag t = new NoticeDueTag();
        t.setInstitutionId(inst);
        t.setBidCaseId(bc);
        t.setTagCd(tagCd);
        t.setBidSubjectCd(subj);
        return t;
    }

    @Test
    public void tagOf_이어진_목표가_이어지지_않은_목표보다_우선() {
        List<NoticeDueTag> tags = Arrays.asList(
                tag("nowon", null, "NEW_PRIVATE", "MAIN_BANK"),
                tag("nowon", "bc-1", "RETAIN", "MAIN_BANK"));
        assertEquals("RETAIN", NoticeDueService.tagOf(tags, row("bc-1", "nowon")));
    }

    @Test
    public void tagOf_이어지지_않은_금고_목표가_1개면_그_구분_2개면_null() {
        NoticeDueRow r = row("bc-1", "nowon");
        assertEquals("NEW", NoticeDueService.tagOf(Arrays.asList(tag("nowon", null, "NEW", "MAIN_BANK")), r));
        assertEquals("NEW", NoticeDueService.tagOf(Arrays.asList(tag("nowon", null, "NEW", null)), r));   // 옛 행(구분 없음)은 금고로 봄
        assertNull(NoticeDueService.tagOf(Arrays.asList(
                tag("nowon", null, "NEW", "MAIN_BANK"), tag("nowon", null, "RETAIN_PRIVATE", "MAIN_BANK")), r));
        assertNull(NoticeDueService.tagOf(Collections.<NoticeDueTag>emptyList(), r));
    }

    @Test
    public void tagOf_금고가_아니거나_다른_기관_또는_다른_건에_이어진_목표는_무시() {
        NoticeDueRow r = row("bc-1", "nowon");
        assertNull(NoticeDueService.tagOf(Arrays.asList(tag("nowon", null, "NEW_PRIVATE", "FUND_MGMT")), r));
        assertNull(NoticeDueService.tagOf(Arrays.asList(tag("dobong", null, "NEW_PRIVATE", "MAIN_BANK")), r));
        assertNull(NoticeDueService.tagOf(Arrays.asList(tag("nowon", "bc-2", "NEW_PRIVATE", "MAIN_BANK")), r));
        // 금고 아닌 이어지지 않은 목표가 섞여도 금고 1개는 그대로 그 구분
        assertEquals("NEW", NoticeDueService.tagOf(Arrays.asList(
                tag("nowon", null, "NEW_PRIVATE", "CORP_CARD"), tag("nowon", null, "NEW", "MAIN_BANK")), r));
    }

    @Test
    public void tagOf_수의계약_두_구분은_모두_제외_판정_일반은_아님() {
        NoticeDueRow r = row("bc-1", "nowon");
        assertTrue(BidTargetRules.tagPrivate(NoticeDueService.tagOf(Arrays.asList(tag("nowon", "bc-1", "RETAIN_PRIVATE", "MAIN_BANK")), r)));
        assertTrue(BidTargetRules.tagPrivate(NoticeDueService.tagOf(Arrays.asList(tag("nowon", "bc-1", "NEW_PRIVATE", "MAIN_BANK")), r)));
        assertFalse(BidTargetRules.tagPrivate(NoticeDueService.tagOf(Arrays.asList(tag("nowon", "bc-1", "RETAIN", "MAIN_BANK")), r)));
        assertFalse(BidTargetRules.tagPrivate(null));   // 미정은 예외 없음 = 알림 대상
    }

    @Test
    public void 쪽지_본문은_근거별_문구와_담당_규칙을_따른다() {
        NoticeDueService.Due d = new NoticeDueService.Due();
        d.row = row("bc-1", "nowon");
        d.row.setInstitutionName("노원구");
        d.due = "2026-11-20";
        d.assignees = new java.util.ArrayList<PrepBoardRef>();
        d.basis = "cycle";
        assertEquals("[예상 공고일 확인] '노원구'의 예상 공고일(2026-11-20, 주기 추정)이 지났습니다. 담당: 미정."
                + " 공고가 났는지 입찰 공고 현황이나 [영업 추진 준비 › 대시보드]에서 확인해 주세요.", NoticeDueService.body(d));
        d.basis = "institution";
        assertTrue(NoticeDueService.body(d).contains("(2026-11-20, 협약 종료일로 추정)"));
        d.basis = "bid_case";
        assertTrue(NoticeDueService.body(d).contains("(2026-11-20)이 지났습니다"));
        for (String n : new String[]{"가", "나", "다", "라"}) {
            PrepBoardRef a = new PrepBoardRef();
            a.setName(n);
            d.assignees.add(a);
        }
        assertTrue(NoticeDueService.body(d).contains("담당: 가·나 외 2명."));
        assertFalse(NoticeDueService.body(d).contains("—"));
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
