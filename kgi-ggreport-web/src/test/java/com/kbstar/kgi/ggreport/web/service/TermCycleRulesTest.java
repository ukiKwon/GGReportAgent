package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.kbstar.kgi.ggreport.web.domain.BankContract;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** 협약 주기(NEXT 171) 순수 규칙 — 회차 읽기·예측·쓸 주기 결정·입력 검사. DB 없음. */
public class TermCycleRulesTest {

    private static BankContract line(String rank, String from, String to) {
        BankContract c = new BankContract();
        c.setRankCd(rank);
        c.setTermFrom(from);
        c.setTermTo(to);
        return c;
    }

    private static List<BankContract> lines(BankContract... cs) {
        List<BankContract> l = new ArrayList<BankContract>();
        for (BankContract c : cs) {
            l.add(c);
        }
        return l;
    }

    private static void assertBad(Runnable r, String field) {
        try {
            r.run();
        } catch (ApiException e) {
            assertEquals(400, e.getStatus());
            assertEquals(field, ((Map<?, ?>) e.getDetailObject()).get("field"));
            return;
        }
        fail("400 이 아니다: " + field);
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s);
        }
        return b.toString();
    }

    @Test
    public void 회차는_약정_기간을_개월로_센다() {
        assertEquals(48, TermCycleRules.round("2015", "2018").months);
        assertEquals(48, TermCycleRules.round("2019-03-15", "2023-03-14").months);
    }

    @Test
    public void 읽을_수_없거나_비정상_기간은_회차가_아니다() {
        assertNull(TermCycleRules.round("2020", "2020-03"));      // 3개월
        assertNull(TermCycleRules.round("2000", "2030"));         // 31년
        assertNull(TermCycleRules.round("2026-02-30", "2027"));   // 없는 날짜
        assertNull(TermCycleRules.round(null, "2026"));
        assertNull(TermCycleRules.round("2022", "2020"));         // 끝이 시작보다 앞
    }

    @Test
    public void 예측은_첫_순위_묶음_회차_평균을_년으로_반올림한다() {
        TermCycleRules.Estimate e = TermCycleRules.estimate(lines(
                line("FIRST", "2010", "2013"), line("FIRST", "2014", "2017"), line("FIRST", "2018", "2020")));
        assertEquals(4, e.years);
        assertEquals(3.7, e.avgYears, 0.0001);
        assertEquals("first", e.rankGroup);
        assertEquals(3, e.rounds.size());
    }

    @Test
    public void 첫_묶음이_비면_다음_순위_묶음으로_내려간다() {
        assertEquals("second", TermCycleRules.estimate(lines(line("SECOND", "2018", "2021"))).rankGroup);
        TermCycleRules.Estimate e = TermCycleRules.estimate(lines(line("FIRST", null, "2020"), line("SECOND", "2018", "2021")));
        assertEquals("second", e.rankGroup);
    }

    @Test
    public void 같은_기간의_공동_지정은_한_회차로_센다() {
        TermCycleRules.Estimate e = TermCycleRules.estimate(lines(line("JOINT", "2018", "2021"), line("JOINT", "2018", "2021")));
        assertEquals(1, e.rounds.size());
        assertEquals("other", e.rankGroup);
        assertEquals(4, e.years);
    }

    @Test
    public void 평균이_3점5년이면_올림() {
        assertEquals(4, TermCycleRules.estimate(lines(line("FIRST", "2020-01-01", "2023-06-30"))).years);
    }

    @Test
    public void 쓸_회차가_없으면_예측은_null() {
        assertNull(TermCycleRules.estimate(null));
        assertNull(TermCycleRules.estimate(new ArrayList<BankContract>()));
        assertNull(TermCycleRules.estimate(lines(line("FIRST", "2020", "2020-02"), line("FIRST", null, null))));
    }

    @Test
    public void 쓸_주기는_직접_값_예측_기관_자료_순이다() {
        TermCycleRules.Estimate est = TermCycleRules.estimate(lines(line("FIRST", "2018", "2021")));   // 4년
        TermCycleRules.Effective a = TermCycleRules.resolve(5, est, 3);
        assertEquals(Integer.valueOf(5), a.years);
        assertEquals("manual", a.source);
        TermCycleRules.Effective b = TermCycleRules.resolve(null, est, 3);
        assertEquals(Integer.valueOf(4), b.years);
        assertTrue(b.estimated());
        TermCycleRules.Effective c = TermCycleRules.resolve(null, null, 3);
        assertEquals(Integer.valueOf(3), c.years);
        assertEquals("record", c.source);
        assertFalse(c.estimated());
        assertNull(TermCycleRules.resolve(null, null, 0).years);
        assertEquals("none", TermCycleRules.resolve(null, null, 99).source);
        assertFalse(TermCycleRules.resolve(5, est, 3).estimated());
    }

    @Test
    public void 년수는_1에서_10_정수만() {
        assertEquals(1, TermCycleRules.years(1));
        assertEquals(10, TermCycleRules.years(10));
        assertBad(new Runnable() { public void run() { TermCycleRules.years(0); } }, "term_years");
        assertBad(new Runnable() { public void run() { TermCycleRules.years(11); } }, "term_years");
        assertBad(new Runnable() { public void run() { TermCycleRules.years((Integer) null); } }, "term_years");
        assertBad(new Runnable() { public void run() { TermCycleRules.years((JsonNode) null); } }, "term_years");
        assertEquals(5, TermCycleRules.years(JsonNodeFactory.instance.numberNode(5)));
        assertBad(new Runnable() { public void run() { TermCycleRules.years(JsonNodeFactory.instance.numberNode(3.9)); } }, "term_years");
        assertBad(new Runnable() { public void run() { TermCycleRules.years(JsonNodeFactory.instance.textNode("5")); } }, "term_years");
        assertBad(new Runnable() { public void run() { TermCycleRules.years(JsonNodeFactory.instance.nullNode()); } }, "term_years");
        assertBad(new Runnable() { public void run() { TermCycleRules.years(JsonNodeFactory.instance.numberNode(5000000000L)); } }, "term_years");
    }

    @Test
    public void 근거에_유선전화가_있으면_거부() {
        assertBad(new Runnable() { public void run() { TermCycleRules.reason("문의 02-1234-5678", true); } }, "reason");
        assertBad(new Runnable() { public void run() { TermCycleRules.reason("문의 031 123 4567", true); } }, "reason");
    }

    @Test
    public void 근거는_필수이고_한_줄_100자_개인정보_없음() {
        assertBad(new Runnable() { public void run() { TermCycleRules.reason("", true); } }, "reason");
        assertNull(TermCycleRules.reason("  ", false));
        assertBad(new Runnable() { public void run() { TermCycleRules.reason(repeat("가", 101), true); } }, "reason");
        assertEquals(100, TermCycleRules.reason(repeat("가", 100), true).length());
        assertBad(new Runnable() { public void run() { TermCycleRules.reason("a\nb", true); } }, "reason");
        assertBad(new Runnable() { public void run() { TermCycleRules.reason("a" + new String(Character.toChars(0x200B)) + "b", true); } }, "reason");
        assertBad(new Runnable() { public void run() { TermCycleRules.reason("담당 010-1234-5678", true); } }, "reason");
        assertBad(new Runnable() { public void run() { TermCycleRules.reason("홍길동 주무관 통화", true); } }, "reason");
        assertEquals("재정과 통화 확인", TermCycleRules.reason("재정과 통화 확인", true));
        assertEquals("제2026-10호 공고문", TermCycleRules.reason("제2026-10호 공고문", true));
    }
}
